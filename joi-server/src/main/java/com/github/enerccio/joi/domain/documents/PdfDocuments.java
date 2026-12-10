package com.github.enerccio.joi.domain.documents;

import com.github.enerccio.llm.commons.domain.service.agent.VirtualEntry;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileException;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.LongSupplier;

/**
 * Her PDFs read as text ({@link VirtualFileSystem#withDocuments}): {@code read_file}, {@code grep_files} and the task's file functions
 * read a {@code .pdf} of her workspace as its text. The text is made once and kept in a cache folder of the assistant, outside her
 * workspace (it counts against none of its limits): {@code <cache>/<path of the PDF>/<size>-<modified>-<limit>.txt}, so a changed file
 * or another limit makes a new text and the old one is deleted. The PDF is copied out of the workspace as a stream into a temporary file
 * and converted page by page ({@link PdfText}): a large PDF never sits in memory. The {@link #listener} drops the text of a PDF that is
 * deleted, moved or overwritten.
 */
public final class PdfDocuments implements VirtualFileSystem.DocumentReader {

    private static final Logger log = LoggerFactory.getLogger(PdfDocuments.class);

    /** One conversion of a file at a time (her turn and a task may read the same PDF at once). */
    private static final ConcurrentMap<Path, Object> CONVERTING = new ConcurrentHashMap<>();

    private final Path cache;
    private final LongSupplier maxChars;

    /**
     * @param cache    the cache folder of the assistant
     * @param maxChars how much of a document's text is kept (the page options, read when a document is converted)
     */
    public PdfDocuments(Path cache, LongSupplier maxChars) {
        this.cache = cache.toAbsolutePath().normalize();
        this.maxChars = maxChars;
    }

    @Override
    public boolean reads(VirtualPath file) {
        return !file.isRoot() && file.getName().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    @Override
    public String text(VirtualFileSystem files, VirtualPath file) {
        VirtualEntry entry = files.stat(file);
        if (entry == null || entry.directory()) {
            throw new VirtualFileException(entry == null ? "There is no file " + file : file + " is a folder, not a file");
        }
        long limit = maxChars.getAsLong();
        Path folder = folder(file);
        Path text = folder.resolve(entry.size() + "-" + (entry.modified() == null ? 0 : entry.modified().toEpochMilli()) + "-" + limit + ".txt");
        Object lock = CONVERTING.computeIfAbsent(folder, _ -> new Object());
        synchronized (lock) {
            try {
                if (!Files.isRegularFile(text)) {
                    convert(files, file, folder, text, limit);
                }
                return Files.readString(text, StandardCharsets.UTF_8);
            } catch (IOException e) {
                log.warn("The text of {} could not be made: {}", file, e.getMessage(), e);
                throw new VirtualFileException("The text of " + file + " can't be made now", e);
            }
        }
    }

    private void convert(VirtualFileSystem files, VirtualPath file, Path folder, Path text, long limit) throws IOException {
        Files.createDirectories(folder);
        Path pdf = Files.createTempFile(folder, "pdf-", ".tmp");
        Path made = Files.createTempFile(folder, "text-", ".tmp");
        try {
            try (InputStream in = files.open(file)) {
                Files.copy(in, pdf, StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                PdfText.convert(pdf, made, limit, file.toString());
            } catch (PdfText.DocumentException e) {
                throw new VirtualFileException(e.getMessage());
            }
            // the text of an older version of the file, or of another limit, is no longer needed
            try (var old = Files.list(folder)) {
                for (Path other : old.filter(p -> p.getFileName().toString().endsWith(".txt")).toList()) {
                    Files.deleteIfExists(other);
                }
            }
            try {
                Files.move(made, text, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(made, text, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(pdf);
            Files.deleteIfExists(made);
        }
    }

    /** The cache folder of a path: its names below the cache, in lower case (her workspace's names do not differ in case only). */
    private Path folder(VirtualPath path) {
        Path folder = cache;
        for (String name : path.getSegments()) {
            folder = folder.resolve(name.toLowerCase(Locale.ROOT));
        }
        if (!folder.startsWith(cache)) {
            throw new VirtualFileException("The path is not in the workspace");
        }
        return folder;
    }

    /** Drops what is kept of a path and what is below it. */
    public void forget(VirtualPath path) {
        delete(path.isRoot() ? cache : folder(path));
    }

    /** Keeps the cache with the files: a PDF written over, moved or deleted (a folder with what is in it) loses its text. */
    public VirtualFileSystem.Listener listener() {
        return new VirtualFileSystem.Listener() {
            @Override
            public void written(VirtualPath file) {
                forget(file);
            }

            @Override
            public void moved(VirtualPath from, VirtualPath to) {
                forget(from);
                forget(to);
            }

            @Override
            public void copied(VirtualPath from, VirtualPath to) {
                forget(to);
            }

            @Override
            public void deleted(VirtualPath path) {
                forget(path);
            }

            @Override
            public void cleared() {
                delete(cache);
            }
        };
    }

    private static void delete(Path folder) {
        if (!Files.exists(folder)) {
            return;
        }
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.warn("The kept text of {} could not be deleted: {}", folder, e.getMessage());
        }
    }
}
