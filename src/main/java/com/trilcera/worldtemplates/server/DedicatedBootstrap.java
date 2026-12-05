package com.trilcera.worldtemplates.server;

import com.mojang.logging.LogUtils;
import com.trilcera.worldtemplates.common.LevelDatEditor;
import com.trilcera.worldtemplates.common.TemplateInstaller;
import com.trilcera.worldtemplates.common.WorldCloner;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Dedicated server: if the world folder named in server.properties does not exist yet, it is
 * created from the template with a fresh seed (same as the client "Create Trilcera" button).
 * Runs from the mod constructor, before the server opens the world.
 */
public final class DedicatedBootstrap {
    private static final Logger LOGGER = LogUtils.getLogger();

    private DedicatedBootstrap() {
    }

    /** @return true if a world was created */
    public static boolean createWorldIfMissing(Path serverDir) throws IOException {
        Path worldDir = serverDir.resolve(levelName(serverDir));
        // A recreation cut off by a crash or power loss is finished or undone first.
        com.trilcera.worldtemplates.api.WorldTemplatesApi.recoverInterrupted(worldDir.toAbsolutePath().getParent());
        if (Files.exists(worldDir)) {
            return false;
        }
        TemplateInstaller.ensureInstalled(serverDir);
        Path templateRoot = TemplateInstaller.resolveTemplateRoot(serverDir);
        Path staging = worldDir.resolveSibling("." + worldDir.getFileName() + ".creating");
        WorldCloner.deleteRecursively(staging);
        try {
            long seed = WorldCloner.newSeed();
            // Minecraft only reads hardcore from server.properties when it creates level.dat itself, so the
            // world created here takes hardcore, game mode and difficulty from server.properties too.
            WorldCloner.cloneTemplate(templateRoot, staging, seed, modeFromProperties(properties(serverDir)));
            Files.move(staging, worldDir);
            LOGGER.info("[Trilcera Templates] Created world '{}' from template with seed {}",
                    worldDir.getFileName(), seed);
            return true;
        } finally {
            WorldCloner.deleteRecursively(staging);
        }
    }

    static String levelName(Path serverDir) throws IOException {
        String name = properties(serverDir).getProperty("level-name", "world").trim();
        return name.isEmpty() ? "world" : name;
    }

    static Properties properties(Path serverDir) throws IOException {
        Properties p = new Properties();
        Path props = serverDir.resolve("server.properties");
        if (Files.isRegularFile(props)) {
            try (Reader r = Files.newBufferedReader(props)) {
                p.load(r);
            }
        }
        return p;
    }

    /** gamemode / difficulty (name or number) and hardcore, with Minecraft's defaults (survival, easy). */
    static LevelDatEditor.Mode modeFromProperties(Properties p) {
        boolean hardcore = Boolean.parseBoolean(p.getProperty("hardcore", "false").trim());
        int gameType = parse(p.getProperty("gamemode"), new String[]{"survival", "creative", "adventure", "spectator"}, 0);
        int difficulty = hardcore ? 3
                : parse(p.getProperty("difficulty"), new String[]{"peaceful", "easy", "normal", "hard"}, 1);
        return new LevelDatEditor.Mode(gameType, hardcore, difficulty, false);
    }

    private static int parse(String value, String[] names, int fallback) {
        if (value == null) {
            return fallback;
        }
        String v = value.trim().toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(v) || Integer.toString(i).equals(v)) {
                return i;
            }
        }
        return fallback;
    }
}
