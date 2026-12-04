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
            // server.properties decides game mode, difficulty and hardcore on a dedicated server.
            WorldCloner.cloneTemplate(templateRoot, staging, seed,
                    new LevelDatEditor.Mode(0, false, LevelDatEditor.Mode.KEEP_DIFFICULTY, false));
            Files.move(staging, worldDir);
            LOGGER.info("[Trilcera Templates] Created world '{}' from template with seed {}",
                    worldDir.getFileName(), seed);
            return true;
        } finally {
            WorldCloner.deleteRecursively(staging);
        }
    }

    static String levelName(Path serverDir) throws IOException {
        Path props = serverDir.resolve("server.properties");
        if (!Files.isRegularFile(props)) {
            return "world";
        }
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(props)) {
            p.load(r);
        }
        String name = p.getProperty("level-name", "world").trim();
        return name.isEmpty() ? "world" : name;
    }
}
