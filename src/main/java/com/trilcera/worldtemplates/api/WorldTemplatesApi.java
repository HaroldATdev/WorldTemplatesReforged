package com.trilcera.worldtemplates.api;

import com.mojang.logging.LogUtils;
import com.trilcera.worldtemplates.common.LevelDatEditor;
import com.trilcera.worldtemplates.common.TemplateInstaller;
import com.trilcera.worldtemplates.common.WorldCloner;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Public, stable API for other mods (Trilcera Endgame). Works on client and dedicated server.
 * The world must NOT be open (call it after the server has stopped, or before it loads the world).
 */
public final class WorldTemplatesApi {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private static final String JOURNAL_SUFFIX = ".recreating.journal";

    private WorldTemplatesApi() {
    }

    /** Lets the caller write files into the new world before it replaces the old one. */
    @FunctionalInterface
    public interface StagingHook {
        void prepare(Path newWorld) throws IOException;
    }

    /** Same as {@link #recreateWorld(Path, Path, Path, int, StagingHook)} without a hook. */
    public static Path recreateWorld(Path gameDir, Path worldDir, Path backupsDir, int keepBackups) throws IOException {
        return recreateWorld(gameDir, worldDir, backupsDir, keepBackups, null);
    }

    /**
     * Archives {@code worldDir} into {@code backupsDir} and puts in its place a new world built
     * from the template (with a fresh seed). Folder name, level name, game mode, difficulty,
     * hardcore and cheats are kept from the old world. If anything fails, the old world stays
     * where it was and the exception is thrown.
     *
     * @param gameDir     folder that holds trilcera-template/ (game dir or server dir)
     * @param worldDir    world folder to replace
     * @param backupsDir  where the old world is archived
     * @param keepBackups how many archived copies of this world to keep (older ones are deleted)
     * @param hook        optional: writes into the new world before the swap; if it fails nothing changes
     * @return the archived copy of the old world. Once the new world is in place this never throws.
     */
    public static Path recreateWorld(Path gameDir, Path worldDir, Path backupsDir, int keepBackups,
                                     StagingHook hook) throws IOException {
        TemplateInstaller.ensureInstalled(gameDir);
        Path templateRoot = TemplateInstaller.resolveTemplateRoot(gameDir);

        String folderName = worldDir.getFileName().toString();
        Path oldDat = worldDir.resolve("level.dat");
        LevelDatEditor.Mode mode = LevelDatEditor.readMode(oldDat);
        String levelName = LevelDatEditor.readLevelName(oldDat);

        Path staging = worldDir.resolveSibling("." + folderName + ".recreating");
        WorldCloner.deleteRecursively(staging);
        try {
            long seed = WorldCloner.newSeed();
            WorldCloner.cloneTemplate(templateRoot, staging, seed, mode);
            if (!levelName.isEmpty()) {
                LevelDatEditor.writeLevelName(staging.resolve("level.dat"), levelName);
            }
            if (hook != null) {
                hook.prepare(staging);
            }

            Files.createDirectories(backupsDir);
            Path archived = uniqueBackup(backupsDir, folderName);
            // The world folder itself is not renamed: on Windows another mod can keep a handle on it
            // after the server stops (seen on a dedicated server), while everything inside can be moved.
            Files.createDirectories(archived);
            // The journal lets recoverInterrupted() finish or undo the swap if the process dies midway.
            Path journal = journalFor(worldDir);
            writeJournal(journal, "archive", archived);
            try {
                moveChildren(worldDir, archived);
            } catch (IOException e) {
                Files.deleteIfExists(journal);
                // moveChildren already put everything back: only the empty backup folder is left.
                try {
                    Files.deleteIfExists(archived);
                } catch (IOException ignored) {
                    // not empty: keep it rather than risk deleting world data
                }
                throw e;
            }
            writeJournal(journal, "install", archived);
            try {
                moveChildren(staging, worldDir);
            } catch (IOException e) {
                // Put the old world back so nothing is lost.
                try {
                    clearChildren(worldDir);
                    moveChildren(archived, worldDir);
                    WorldCloner.deleteRecursively(archived);
                } catch (IOException restoreError) {
                    e.addSuppressed(restoreError);
                }
                Files.deleteIfExists(journal);
                throw e;
            }
            Files.deleteIfExists(journal);
            // The new world is in place: from here on nothing may throw (the caller would think the old
            // world is still there).
            try {
                pruneBackups(backupsDir, folderName, keepBackups);
            } catch (IOException e) {
                LOGGER.warn("[Trilcera Templates] Could not delete old backups in {}", backupsDir, e);
            }
            LOGGER.info("[Trilcera Templates] Recreated world '{}' with seed {} (old world archived to {})",
                    folderName, seed, archived);
            return archived;
        } finally {
            WorldCloner.deleteRecursively(staging);
        }
    }

    /**
     * Moves every entry of {@code from} into {@code to}. If one fails, the entries already moved are put
     * back and the exception is thrown, so {@code from} is left as it was.
     */
    private static void moveChildren(Path from, Path to) throws IOException {
        List<Path> children;
        try (Stream<Path> s = Files.list(from)) {
            children = s.toList();
        }
        List<Path> moved = new java.util.ArrayList<>();
        try {
            for (Path child : children) {
                Files.move(child, to.resolve(child.getFileName().toString()));
                moved.add(child);
            }
        } catch (IOException e) {
            for (Path child : moved) {
                try {
                    Files.move(to.resolve(child.getFileName().toString()), child);
                } catch (IOException back) {
                    e.addSuppressed(back);
                }
            }
            throw e;
        }
    }

    /**
     * Finishes or undoes a recreation that was cut off (crash, power loss) in the folder {@code worldsParent}
     * (the saves folder, or the server folder). Call it before any world there is opened.
     *
     * @return how many interrupted recreations were repaired
     */
    public static int recoverInterrupted(Path worldsParent) throws IOException {
        if (!Files.isDirectory(worldsParent)) {
            return 0;
        }
        List<Path> journals;
        try (Stream<Path> s = Files.list(worldsParent)) {
            journals = s.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith(".") && n.endsWith(JOURNAL_SUFFIX);
            }).toList();
        }
        int repaired = 0;
        for (Path journal : journals) {
            String file = journal.getFileName().toString();
            String name = file.substring(1, file.length() - JOURNAL_SUFFIX.length());
            Path worldDir = worldsParent.resolve(name);
            Path staging = worldsParent.resolve("." + name + ".recreating");
            java.util.Properties props = new java.util.Properties();
            try (java.io.Reader r = Files.newBufferedReader(journal)) {
                props.load(r);
            }
            Path archived = Path.of(props.getProperty("archived", ""));
            Files.createDirectories(worldDir);
            if ("install".equals(props.getProperty("phase"))) {
                if (Files.isDirectory(staging)) {
                    moveMissing(staging, worldDir);
                }
                LOGGER.warn("[Trilcera Templates] Finished an interrupted recreation of '{}'", name);
            } else {
                if (Files.isDirectory(archived)) {
                    moveMissing(archived, worldDir);
                    try (Stream<Path> s = Files.list(archived)) {
                        if (s.findAny().isEmpty()) {
                            Files.delete(archived);
                        }
                    }
                }
                LOGGER.warn("[Trilcera Templates] Undid an interrupted recreation of '{}' (old world kept)", name);
            }
            WorldCloner.deleteRecursively(staging);
            Files.delete(journal);
            repaired++;
        }
        return repaired;
    }

    private static Path journalFor(Path worldDir) {
        return worldDir.resolveSibling("." + worldDir.getFileName() + JOURNAL_SUFFIX);
    }

    private static void writeJournal(Path journal, String phase, Path archived) throws IOException {
        java.util.Properties props = new java.util.Properties();
        props.setProperty("phase", phase);
        props.setProperty("archived", archived.toAbsolutePath().toString());
        Path tmp = journal.resolveSibling(journal.getFileName() + ".tmp");
        try (java.io.Writer w = Files.newBufferedWriter(tmp)) {
            props.store(w, null);
        }
        Files.move(tmp, journal, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
    }

    /** Moves the entries of {@code from} that {@code to} does not have yet. */
    private static void moveMissing(Path from, Path to) throws IOException {
        List<Path> children;
        try (Stream<Path> s = Files.list(from)) {
            children = s.toList();
        }
        for (Path child : children) {
            Path dest = to.resolve(child.getFileName().toString());
            if (!Files.exists(dest)) {
                Files.move(child, dest);
            }
        }
    }

    private static void clearChildren(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            for (Path child : (Iterable<Path>) s::iterator) {
                WorldCloner.deleteRecursively(child);
            }
        }
    }

    private static Path uniqueBackup(Path backupsDir, String folderName) {
        String base = folderName + "-" + LocalDateTime.now().format(STAMP);
        Path candidate = backupsDir.resolve(base);
        int n = 2;
        while (Files.exists(candidate)) {
            candidate = backupsDir.resolve(base + "-" + n++);
        }
        return candidate;
    }

    private static void pruneBackups(Path backupsDir, String folderName, int keep) throws IOException {
        List<Path> mine;
        try (Stream<Path> s = Files.list(backupsDir)) {
            java.util.regex.Pattern own = java.util.regex.Pattern.compile(
                    java.util.regex.Pattern.quote(folderName) + "-\\d{8}-\\d{6}(-\\d+)?");
            mine = s.filter(Files::isDirectory)
                    .filter(p -> own.matcher(p.getFileName().toString()).matches())
                    .sorted(Comparator.comparing(WorldTemplatesApi::modified).thenComparing(Path::toString))
                    .toList();
        }
        for (int i = 0; i < mine.size() - Math.max(keep, 1); i++) {
            WorldCloner.deleteRecursively(mine.get(i));
            LOGGER.info("[Trilcera Templates] Deleted old backup {}", mine.get(i));
        }
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }
}
