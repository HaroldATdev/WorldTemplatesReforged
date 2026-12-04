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

    private WorldTemplatesApi() {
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
     * @return the archived copy of the old world
     */
    public static Path recreateWorld(Path gameDir, Path worldDir, Path backupsDir, int keepBackups) throws IOException {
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

            Files.createDirectories(backupsDir);
            Path archived = uniqueBackup(backupsDir, folderName);
            Files.move(worldDir, archived);
            try {
                Files.move(staging, worldDir);
            } catch (IOException e) {
                // Put the old world back so nothing is lost.
                Files.move(archived, worldDir);
                throw e;
            }
            pruneBackups(backupsDir, folderName, keepBackups);
            LOGGER.info("[Trilcera Templates] Recreated world '{}' with seed {} (old world archived to {})",
                    folderName, seed, archived);
            return archived;
        } finally {
            WorldCloner.deleteRecursively(staging);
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
            mine = s.filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().startsWith(folderName + "-"))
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
