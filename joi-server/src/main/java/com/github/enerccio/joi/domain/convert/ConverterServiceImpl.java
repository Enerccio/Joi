package com.github.enerccio.joi.domain.convert;

import com.github.enerccio.joi.domain.bodies.ModelCapabilities;
import com.github.enerccio.joi.domain.bodies.ModelConverter;
import com.github.enerccio.joi.domain.bodies.ModelFiles;
import com.github.enerccio.joi.domain.collections.ModelFormat;
import com.github.enerccio.joi.domain.convert.ConverterException.Reason;
import com.github.enerccio.joi.domain.convert.ConverterWorkspace.State;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.google.gson.GsonBuilder;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ConverterServiceImpl implements ConverterService, InitializingBean, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ConverterServiceImpl.class);

    private static final long MB = 1024L * 1024;
    private static final long TIMEOUT_MINUTES = 60;
    /** How long an upload whose conversion failed is kept, so that somebody else can look at it. */
    private static final Duration KEEP_FAILED = Duration.ofDays(1);
    private static final String LOG = "log.txt";
    private static final String FILES = "files.txt";
    private static final String REPORT = "report.json";
    private static final String SETTINGS = "settings.json";
    private static final String MATERIALS = "materials.json";

    @Autowired
    private Configuration configuration;

    private Path root;
    private String port;
    private long maxUploadMb = 2048;
    private long maxUnpackedMb = 8192;
    private int maxWaiting = 5;
    private int maxUploads = 10;
    private int idleMinutes = 30;
    private String blender;

    private final Map<String, ConverterWorkspace> workspaces = new ConcurrentHashMap<>();
    /** Those that wait, in their order, and the one that runs. */
    private final List<ConverterWorkspace> queue = new ArrayList<>();
    /** Folders of uploads that are still written. */
    private int uploading;
    private ExecutorService converter;
    private ScheduledExecutorService sweeper;

    @Override
    public void afterPropertiesSet() throws Exception {
        if (root == null) {
            root = configuration.getDataFolder().toPath().resolve("work").resolve("converter");
        }
        // what a server that ended left behind
        FileUtils.deleteQuietly(root.toFile());
        if (getPort() == 0) {
            return;
        }
        converter = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("converter-page").factory());
        sweeper = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("converter-page-sweeper").factory());
        sweeper.scheduleWithFixedDelay(() -> {
            try {
                sweep(Instant.now());
            } catch (RuntimeException e) {
                log.warn("The uploads of the converter page could not be cleaned up", e);
            }
        }, 1, 1, TimeUnit.MINUTES);
        log.info("The converter page, which has no login, is on port {}", getPort());
    }

    @Override
    public void destroy() {
        if (converter != null) {
            sweeper.shutdownNow();
            List.copyOf(workspaces.values()).forEach(this::delete);
            converter.shutdownNow();
        }
    }

    @Override
    public int getPort() {
        return StringUtils.isBlank(port) ? 0 : Integer.parseInt(port.strip());
    }

    @Override
    public long getMaxUpload() {
        return maxUploadMb * MB;
    }

    @Override
    public int getIdleMinutes() {
        return idleMinutes;
    }

    @Override
    public ConverterWorkspace upload(String fileName, InputStream content) throws ConverterException, IOException {
        reserve();
        ConverterWorkspace workspace = new ConverterWorkspace(root);
        try {
            Files.createDirectories(workspace.getFolder());
            if (Files.getFileStore(workspace.getFolder()).getUsableSpace() < getMaxUpload()) {
                throw new ConverterException(Reason.FULL, "the disk is nearly full");
            }
            File file = ModelFiles.uploadFile(workspace.getFolder().toFile(), fileName);
            copy(content, file);
            describe(workspace, file, fileName);
            workspace.touch();
            workspaces.put(workspace.getId(), workspace);
            return workspace;
        } catch (ConverterException | IOException | RuntimeException e) {
            FileUtils.deleteQuietly(workspace.getFolder().toFile());
            throw e;
        } finally {
            synchronized (this) {
                uploading--;
            }
        }
    }

    /** Room for one more upload: the one that failed longest ago makes it when there is none. */
    private void reserve() throws ConverterException {
        ConverterWorkspace old = null;
        synchronized (this) {
            if (workspaces.size() + uploading >= maxUploads) {
                Instant now = Instant.now();
                old = workspaces.values().stream().filter(w -> w.idleFor(Duration.ofMinutes(idleMinutes), now))
                        .min(Comparator.comparing(ConverterWorkspace::getLastActivity)).orElse(null);
                if (old == null) {
                    throw new ConverterException(Reason.FULL, "too many uploads are kept");
                }
                workspaces.remove(old.getId());
            }
            uploading++;
        }
        if (old != null) {
            delete(old);
        }
    }

    private void copy(InputStream content, File file) throws IOException, ConverterException {
        try (OutputStream out = Files.newOutputStream(file.toPath())) {
            byte[] buffer = new byte[1 << 16];
            long size = 0;
            int read;
            while ((read = content.read(buffer)) > 0) {
                size += read;
                if (size > getMaxUpload()) {
                    throw new ConverterException(Reason.TOO_LARGE, "larger than " + maxUploadMb + " MB");
                }
                out.write(buffer, 0, read);
            }
        }
    }

    private static void describe(ConverterWorkspace workspace, File file, String fileName) throws ConverterException {
        Model model = workspace.getModel();
        try {
            if (!ModelConverter.describe(model, file, fileName)) {
                throw new ConverterException(Reason.NOT_A_MODEL, "not a model: " + fileName);
            }
            // a VRM alone needs no conversion
            if (model.getFormat() == ModelFormat.VRM && model.getMainFile() == null) {
                model.setCapabilities(ModelCapabilities.read(file).toJson());
                workspace.setVrm(file);
                workspace.setState(State.DONE, null);
            } else if (model.fbxToConvert() == null) {
                throw new ConverterException(Reason.NOT_A_MODEL, "no FBX in " + fileName);
            }
        } catch (IOException e) {
            log.info("The converter page can't read an upload of {} bytes: {}", file.length(), e.getMessage());
            throw new ConverterException(Reason.UNREADABLE, "can't be read: " + fileName);
        }
        workspace.setUpload(file);
    }

    @Override
    public ConverterWorkspace find(String id) {
        ConverterWorkspace workspace = id == null ? null : workspaces.get(id);
        if (workspace != null) {
            workspace.touch();
        }
        return workspace;
    }

    @Override
    public void convert(ConverterWorkspace workspace) throws ConverterException {
        synchronized (queue) {
            if (workspace.isDeleted() || queue.contains(workspace) || workspace.getModel().fbxToConvert() == null) {
                return;
            }
            if (queue.size() > maxWaiting) {
                throw new ConverterException(Reason.QUEUE_FULL, "too many conversions wait");
            }
            queue.add(workspace);
            workspace.clearLog();
            workspace.setState(State.WAITING, null);
            workspace.conversion = converter.submit(() -> {
                try {
                    run(workspace);
                } finally {
                    done(workspace);
                }
            });
        }
    }

    private void done(ConverterWorkspace workspace) {
        List<ConverterWorkspace> waiting;
        synchronized (queue) {
            queue.remove(workspace);
            waiting = List.copyOf(queue);
        }
        if (workspace.isDeleted()) {
            FileUtils.deleteQuietly(workspace.getFolder().toFile());
        }
        // their place in the queue changed
        waiting.forEach(ConverterWorkspace::changed);
    }

    @Override
    public int ahead(ConverterWorkspace workspace) {
        synchronized (queue) {
            return Math.max(0, queue.indexOf(workspace));
        }
    }

    private void run(ConverterWorkspace workspace) {
        if (workspace.isDeleted()) {
            return;
        }
        workspace.setState(State.RUNNING, null);
        Path folder = workspace.getFolder();
        Path work = folder.resolve("work");
        File vrm = folder.resolve("model-" + UUID.randomUUID() + ".vrm").toFile();
        ModelConverter.Result result;
        String error;
        try (BufferedWriter full = Files.newBufferedWriter(folder.resolve(LOG), StandardCharsets.UTF_8)) {
            result = ModelConverter.convert(workspace.getModel(), workspace.getUpload(), work, vrm,
                    new ModelConverter.Options(blender, TIMEOUT_MINUTES, maxUnpackedMb * MB, true), line -> {
                        synchronized (full) {
                            try {
                                full.write(line);
                                full.newLine();
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        }
                        workspace.line(line);
                    });
            error = result.error();
            keep(result, folder, work);
            if (error == null) {
                ModelConverter.apply(workspace.getModel(), result, vrm);
            } else if (result.report() != null) {
                // the names of the meshes, to leave one out
                workspace.getModel().setConversionReport(result.report());
            }
        } catch (IOException | RuntimeException e) {
            log.warn("A conversion of the converter page failed", e);
            error = StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName());
        } finally {
            FileUtils.deleteQuietly(work.toFile());
        }
        if (error == null) {
            File before = workspace.getVrm();
            workspace.setVrm(vrm);
            FileUtils.deleteQuietly(before);
        } else {
            FileUtils.deleteQuietly(vrm);
        }
        workspace.setState(error == null ? State.DONE : State.FAILED, error);
    }

    /** What the report of the conversion needs of the work folder. */
    private static void keep(ModelConverter.Result result, Path folder, Path work) throws IOException {
        for (String name : List.of(REPORT, SETTINGS, MATERIALS, FILES)) {
            Files.deleteIfExists(folder.resolve(name));
        }
        if (result.report() != null) {
            Files.writeString(folder.resolve(REPORT), result.report(), StandardCharsets.UTF_8);
        }
        Files.write(folder.resolve(FILES), ModelConverter.unpackedFiles(work), StandardCharsets.UTF_8);
        for (Map.Entry<String, String> file : Map.of(ModelConverter.CONFIG, SETTINGS, MATERIALS, MATERIALS).entrySet()) {
            if (Files.isRegularFile(work.resolve(file.getKey()))) {
                Files.writeString(folder.resolve(file.getValue()),
                        ModelConverter.withoutFolder(Files.readString(work.resolve(file.getKey()), StandardCharsets.UTF_8), work), StandardCharsets.UTF_8);
            }
        }
    }

    @Override
    public File writeReport(ConverterWorkspace workspace) throws IOException {
        workspace.touch();
        Model model = workspace.getModel();
        Map<String, Object> about = new LinkedHashMap<>();
        about.put("joi", BuildInfo.current().getNamedShortText());
        about.put("state", workspace.getState().name());
        about.put("error", workspace.getError());
        about.put("file", model.getFileName());
        about.put("size", model.getFileSize());
        about.put("fbx", model.fbxToConvert());
        about.put("fbxFiles", model.getFbxFiles());
        about.put("removedToggles", model.getRemovedToggles());
        Path folder = workspace.getFolder();
        File zip = folder.resolve("conversion-report.zip").toFile();
        synchronized (workspace) {
            File written = folder.resolve("report-" + UUID.randomUUID() + ".tmp").toFile();
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(written.toPath()), StandardCharsets.UTF_8)) {
                out.putNextEntry(new ZipEntry("about.json"));
                out.write(new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(about).getBytes(StandardCharsets.UTF_8));
                for (String name : List.of(LOG, REPORT, SETTINGS, MATERIALS, FILES)) {
                    if (Files.isRegularFile(folder.resolve(name))) {
                        out.putNextEntry(new ZipEntry(name));
                        Files.copy(folder.resolve(name), out);
                    }
                }
            }
            Files.move(written.toPath(), zip.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        return zip;
    }

    @Override
    public void delete(ConverterWorkspace workspace) {
        workspaces.remove(workspace.getId());
        workspace.markDeleted();
        boolean running;
        synchronized (queue) {
            // one that waits leaves the queue now; one that runs when Blender ended
            running = workspace.getState() == State.RUNNING && queue.contains(workspace);
            if (!running) {
                queue.remove(workspace);
            }
        }
        if (workspace.conversion != null) {
            workspace.conversion.cancel(true);
        }
        if (!running) {
            FileUtils.deleteQuietly(workspace.getFolder().toFile());
        }
    }

    /** Deletes what nobody used for long enough. */
    void sweep(Instant now) {
        for (ConverterWorkspace workspace : List.copyOf(workspaces.values())) {
            Duration keep = workspace.getState() == State.FAILED ? KEEP_FAILED : Duration.ofMinutes(idleMinutes);
            if (workspace.idleFor(keep, now)) {
                delete(workspace);
            }
        }
    }

    /** The folder of the uploads, everything in it is deleted at the start; {@code work/converter} in the data folder when it is not set. */
    void setRoot(Path root) {
        this.root = root;
    }

    /** The port of the page (joi.converter.port), blank: no page. */
    public void setPort(String port) {
        this.port = port;
    }

    public void setMaxUploadMb(long maxUploadMb) {
        this.maxUploadMb = maxUploadMb;
    }

    public void setMaxUnpackedMb(long maxUnpackedMb) {
        this.maxUnpackedMb = maxUnpackedMb;
    }

    public void setMaxWaiting(int maxWaiting) {
        this.maxWaiting = maxWaiting;
    }

    public void setMaxUploads(int maxUploads) {
        this.maxUploads = maxUploads;
    }

    public void setIdleMinutes(int idleMinutes) {
        this.idleMinutes = idleMinutes;
    }

    /** The Blender to run (joi.blender), blank for the default. */
    public void setBlender(String blender) {
        this.blender = blender;
    }
}
