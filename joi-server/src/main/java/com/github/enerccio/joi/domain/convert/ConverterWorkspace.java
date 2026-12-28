package com.github.enerccio.joi.domain.convert;

import com.github.enerccio.joi.domain.bodies.ModelConverter;
import com.github.enerccio.joi.domain.model.impl.Model;
import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;

/**
 * One upload of the converter page: its temporary folder, the settings (a {@link Model} that is never stored), and how far the conversion is.
 * It is found by its random id only. {@link ConverterService} makes, converts and deletes it.
 */
public class ConverterWorkspace {

    /** How far the upload is. */
    public enum State {
        /** Not converted yet. */
        NEW,
        /** Waits for the conversions before it. */
        WAITING,
        /** Is converted now. */
        RUNNING,
        /** Has a VRM. */
        DONE,
        /** The last conversion failed. */
        FAILED;

        /** Whether a conversion waits or runs. */
        public boolean busy() {
            return this == WAITING || this == RUNNING;
        }
    }

    /** What a page is told of, in a thread that is not the page's. */
    public interface Listener {
        /** A line of the log. */
        void line(String line);

        /** The state changed. */
        void changed();
    }

    /** How many lines of the log a page shows; the report has all of them. */
    private static final int LOG_LINES = 400;

    private final String id = UUID.randomUUID().toString().replace("-", "");
    private final Path folder;
    private final Model model = new Model();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Deque<String> log = new ArrayDeque<>();
    private volatile State state = State.NEW;
    private volatile String error;
    private volatile File upload;
    private volatile File vrm;
    private volatile boolean deleted;
    private volatile Instant lastActivity = Instant.now();
    volatile Future<?> conversion;
    private File joim;

    ConverterWorkspace(Path root) {
        this.folder = root.resolve(id);
    }

    /** The random id, in the address of the page. */
    public String getId() {
        return id;
    }

    Path getFolder() {
        return folder;
    }

    /** The settings and what the VRM can do; the page changes it. */
    public Model getModel() {
        return model;
    }

    public State getState() {
        return state;
    }

    void setState(State state, String error) {
        this.error = error;
        this.state = state;
        touch();
        changed();
    }

    /** Tells the pages that show it. */
    void changed() {
        listeners.forEach(Listener::changed);
    }

    /** Why the last conversion failed, null when it did not. */
    public String getError() {
        return error;
    }

    /** The uploaded file, null before there is one. */
    public File getUpload() {
        return upload;
    }

    void setUpload(File upload) {
        this.upload = upload;
    }

    /** The VRM, null while there is none. */
    public File getVrm() {
        return vrm;
    }

    void setVrm(File vrm) {
        this.vrm = vrm;
    }

    public boolean isDeleted() {
        return deleted;
    }

    void markDeleted() {
        deleted = true;
        listeners.forEach(Listener::changed);
    }

    /** The user did something here: it is kept for longer. */
    public void touch() {
        lastActivity = Instant.now();
    }

    boolean idleFor(Duration time, Instant now) {
        return !state.busy() && lastActivity.plus(time).isBefore(now);
    }

    Instant getLastActivity() {
        return lastActivity;
    }

    void setLastActivity(Instant lastActivity) {
        this.lastActivity = lastActivity;
    }

    /** Tells the listener of changes until what it returns runs. */
    public Runnable listen(Listener listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    void line(String line) {
        synchronized (log) {
            log.addLast(line);
            while (log.size() > LOG_LINES) {
                log.removeFirst();
            }
        }
        listeners.forEach(listener -> listener.line(line));
    }

    void clearLog() {
        synchronized (log) {
            log.clear();
        }
    }

    /** The end of the log of the last conversion. */
    public List<String> getLog() {
        synchronized (log) {
            return List.copyOf(log);
        }
    }

    /** The {@code .joim} with the model as it is set now, written anew each time; the one before is deleted. */
    public synchronized File writeJoim() throws IOException {
        File current = vrm;
        if (current == null || deleted) {
            throw new IOException("there is no converted model");
        }
        touch();
        File before = joim;
        File written = folder.resolve("model-" + UUID.randomUUID() + ".joim").toFile();
        try {
            ModelConverter.writeJoim(model, current, written);
        } catch (IOException e) {
            FileUtils.deleteQuietly(written);
            throw e;
        }
        joim = written;
        // a download that still reads the old file keeps it until it ends
        FileUtils.deleteQuietly(before);
        return written;
    }
}
