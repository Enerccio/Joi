package com.github.enerccio.joi.domain.service.impl;

import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * The files and folders of an assistant's workspace that are marked private (see {@code DESIGN.md} → Privacy mode, Files): only
 * a private model in privacy mode sees them, any other does not see them, nor what is below a private folder. The marks are virtual paths in a file next to
 * the workspace, {@code <uuid>.private.json}, outside what any model can name. Names that differ only in case are one name, as in
 * the workspace. As the {@link VirtualFileSystem.Listener} of a view the marks follow its changes: a move or a copy takes them
 * along (a copy of something private is private), a delete drops them, and in a private turn ({@code marking}) what is written,
 * created, moved or copied is marked. One instance per workspace, shared by its views; thread safe.
 */
public final class PrivateFiles {

    private static final Logger log = LoggerFactory.getLogger(PrivateFiles.class);
    private static final Gson GSON = new Gson();

    private final Path file;
    // the marked paths, in lower case
    private TreeSet<String> marked;

    /**
     * @param file where the marks are kept, read when first needed
     */
    public PrivateFiles(Path file) {
        this.file = file;
    }

    private static String key(VirtualPath path) {
        return path.toString().toLowerCase(Locale.ROOT);
    }

    private static boolean isAtOrBelow(String path, String folder) {
        return path.equals(folder) || path.startsWith(folder.endsWith("/") ? folder : folder + "/");
    }

    private TreeSet<String> marked() {
        if (marked == null) {
            marked = new TreeSet<>();
            if (Files.isRegularFile(file)) {
                try {
                    List<String> stored = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), new TypeToken<List<String>>() {
                    }.getType());
                    if (stored != null) {
                        stored.stream().filter(s -> s != null && !s.isBlank()).map(s -> s.toLowerCase(Locale.ROOT)).forEach(marked::add);
                    }
                } catch (IOException | RuntimeException e) {
                    // the file is the only record of the marks: unreadable, no model is shown her files until it is fixed
                    log.error("The private marks of {} can't be read: {}", file, e.getMessage(), e);
                    throw new IllegalStateException("The private marks of the workspace can't be read", e);
                }
            }
        }
        return marked;
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(new ArrayList<>(marked)), StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("The private marks of the workspace can't be written", e);
        }
    }

    /** Whether the path itself is marked (not a folder above it). */
    public synchronized boolean isMarked(VirtualPath path) {
        return marked().contains(key(path));
    }

    /** Whether the path is private: it or a folder above it is marked. */
    public synchronized boolean isPrivate(VirtualPath path) {
        for (VirtualPath at = path; at != null && !at.isRoot(); at = at.getParent()) {
            if (marked().contains(key(at))) {
                return true;
            }
        }
        return false;
    }

    /** The marked paths, in lower case, sorted. */
    public synchronized List<VirtualPath> marks() {
        return marked().stream().map(VirtualPath::parse).toList();
    }

    /** Marks the path private or takes the mark away (a folder above it may still make it private). */
    public synchronized void mark(VirtualPath path, boolean on) {
        if (path.isRoot()) {
            throw new IllegalArgumentException("The workspace itself can't be marked");
        }
        boolean changed = on ? marked().add(key(path)) : marked().remove(key(path));
        if (changed) {
            save();
        }
    }

    /** Takes every mark away. */
    public synchronized void clear() {
        if (!marked().isEmpty()) {
            marked.clear();
            save();
        }
    }

    /** The marks at or below {@code from}, moved below {@code to}; with {@code keep} the old ones stay too (a copy). */
    private boolean carry(VirtualPath from, VirtualPath to, boolean keep) {
        String source = key(from);
        String target = key(to);
        Collection<String> below = marked().stream().filter(m -> isAtOrBelow(m, source)).toList();
        if (below.isEmpty()) {
            return false;
        }
        if (!keep) {
            marked().removeAll(below);
        }
        below.forEach(m -> marked().add(target + m.substring(source.length())));
        return true;
    }

    /**
     * The listener of a view: the marks follow its changes.
     *
     * @param marking whether what is written, created, moved or copied through the view is marked (a private turn)
     */
    public VirtualFileSystem.Listener listener(boolean marking) {
        return new VirtualFileSystem.Listener() {
            @Override
            public void written(VirtualPath path) {
                if (marking) {
                    mark(path, true);
                }
            }

            @Override
            public void created(VirtualPath folder) {
                if (marking) {
                    mark(folder, true);
                }
            }

            @Override
            public void moved(VirtualPath from, VirtualPath to) {
                synchronized (PrivateFiles.this) {
                    // private through a folder above it: it stays private where it goes
                    boolean inherited = isPrivate(from) && !isMarked(from);
                    boolean changed = carry(from, to, false);
                    if ((inherited || marking) && marked().add(key(to))) {
                        changed = true;
                    }
                    if (changed) {
                        save();
                    }
                }
            }

            @Override
            public void copied(VirtualPath from, VirtualPath to) {
                synchronized (PrivateFiles.this) {
                    boolean inherited = isPrivate(from) && !isMarked(from);
                    boolean changed = carry(from, to, true);
                    if ((inherited || marking) && marked().add(key(to))) {
                        changed = true;
                    }
                    if (changed) {
                        save();
                    }
                }
            }

            @Override
            public void deleted(VirtualPath path) {
                synchronized (PrivateFiles.this) {
                    String gone = key(path);
                    if (marked().removeIf(m -> isAtOrBelow(m, gone))) {
                        save();
                    }
                }
            }

            @Override
            public void cleared() {
                clear();
            }
        };
    }
}
