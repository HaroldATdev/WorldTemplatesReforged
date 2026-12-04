package com.trilcera.worldtemplates.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import com.trilcera.worldtemplates.common.LevelDatEditor;
import com.trilcera.worldtemplates.common.TemplateInstaller;
import com.trilcera.worldtemplates.common.WorldCloner;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Clones the installed Trilcera template into a fresh world under saves/.
 * Logic based on LonKraft's WorldTemplateCloner.
 */
public final class WorldTemplateCloner {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Marker file written into each generated world (LonKraft parity). */
    public static final String GENERATED_MARKER = WorldCloner.GENERATED_MARKER;

    private WorldTemplateCloner() {
    }

    /**
     * Clones the template into saves/ and returns the created world folder name.
     * Builds into a '.name.creating' staging folder and renames at the end,
     * so a failure NEVER leaves a half-created world behind (LonKraft parity
     * plus cleanup: no more accumulating "Trilcera", "Trilcera 2", ...).
     *
     * @param gameDir  the game directory (contains saves/ and trilcera-template/)
     * @param baseName base world name, e.g. "Trilcera"
     * @return the created world folder name
     */
    public static String createFreshWorld(Path gameDir, String baseName, TemplateGameMode gameMode) throws IOException {
        Path templateRoot = TemplateInstaller.resolveTemplateRoot(gameDir);

        Path savesDir = gameDir.resolve("saves");
        Files.createDirectories(savesDir);

        String worldId = findAvailableWorldId(savesDir, baseName);
        Path destination = savesDir.resolve(worldId);
        Path staging = savesDir.resolve("." + worldId + ".creating");

        // Clean leftovers from a previous interrupted attempt
        deleteRecursively(staging);

        try {
            long seed = WorldCloner.newSeed();
            WorldCloner.cloneTemplate(templateRoot, staging, seed, toMode(gameMode));

            // Guarantee the world's icon.png AS 64x64 (vanilla requirement: the
            // world list throws "Icon must be 64x64" for any other size). Vanilla
            // also keeps the icon permanently once the file exists
            // (GameRenderer.hasWorldScreenshot = true).
            Path templateIcon = templateRoot.resolve("icon.png");
            Path worldIcon = staging.resolve("icon.png");
            if (Files.isRegularFile(templateIcon)) {
                try {
                    writeWorldIcon(templateIcon, worldIcon);
                    LOGGER.info("[Trilcera Templates] Applied template icon.png (64x64) to world '{}'", worldId);
                } catch (Exception iconErr) {
                    // Non-fatal: log and fall back to plain copy (world list will
                    // reject an odd size and vanilla generates a screenshot icon).
                    LOGGER.warn("[Trilcera Templates] Could not resize world icon: {} - copying original", iconErr.getMessage());
                    Files.copy(templateIcon, worldIcon, StandardCopyOption.REPLACE_EXISTING);
                }
            } else if (!Files.isRegularFile(worldIcon)) {
                LOGGER.warn("[Trilcera Templates] Template has no icon.png at {} - vanilla will generate one", templateIcon);
            }

            // Final publish: staging -> saves/<worldId>
            deleteRecursively(destination);
            Files.move(staging, destination);

            LOGGER.info("[Trilcera Templates] Created world '{}' from template with seed {}",
                    worldId, seed);
            return worldId;
        } catch (IOException | RuntimeException e) {
            // Never leave a broken world behind
            try {
                deleteRecursively(staging);
            } catch (IOException ignored) {
            }
            throw e;
        }
    }

    private static String findAvailableWorldId(Path savesDir, String baseName) {
        if (baseName == null || baseName.isBlank()) {
            baseName = "Trilcera";
        }
        if (!Files.exists(savesDir.resolve(baseName))) {
            return baseName;
        }
        int counter = 2;
        while (Files.exists(savesDir.resolve(baseName + " " + counter))) {
            counter++;
        }
        return baseName + " " + counter;
    }

    /** Client game-mode choice -> level.dat settings (same rules as before 1.1.0). */
    static LevelDatEditor.Mode toMode(TemplateGameMode gameMode) {
        TemplateGameMode mode = gameMode != null ? gameMode : TemplateGameMode.SURVIVAL;
        // Hardcore forces Hard difficulty so the world list shows it in red.
        int difficulty = mode.isHardcore() ? 3 : LevelDatEditor.Mode.KEEP_DIFFICULTY;
        // Creative and Spectator get cheats enabled, like the vanilla create screen.
        boolean cheats = mode == TemplateGameMode.CREATIVE || mode == TemplateGameMode.SPECTATOR;
        return new LevelDatEditor.Mode(mode.gameType().getId(), mode.isHardcore(), difficulty, cheats);
    }

    /**
     * Removes ONLY our own interrupted staging folders (".<base name>*.creating").
     *
     * Safety: the previous implementation also deleted finished-looking folders
     * named "<base>" or "<base> ..." that lacked our marker. That could destroy a
     * player's own world when it happens to share the configured base name (a
     * world copied from a server, for instance, has no marker). Dot-folders are
     * never worlds, so restricting the scan to them can not touch a real save.
     * createFreshWorld() already removes its own staging folder on failure; this
     * is only a belt-and-braces sweep for folders left by a hard crash.
     *
     * @return number of staging folders removed
     */
    public static int cleanupBrokenWorlds(Path gameDir, String baseName) {
        if (baseName == null || baseName.isBlank()) {
            baseName = "Trilcera";
        }
        Path savesDir = gameDir.resolve("saves");
        if (!java.nio.file.Files.isDirectory(savesDir)) {
            return 0;
        }
        int removed = 0;
        try (java.util.stream.Stream<Path> stream = java.nio.file.Files.list(savesDir)) {
            for (Path child : (Iterable<Path>) stream::iterator) {
                String name = child.getFileName().toString();
                boolean staging = name.startsWith("." + baseName) && name.endsWith(".creating");
                if (!staging || !java.nio.file.Files.isDirectory(child)) {
                    continue;
                }
                try {
                    deleteRecursively(child);
                    LOGGER.info("[Trilcera Templates] Removed leftover staging folder '{}'", name);
                    removed++;
                } catch (IOException e) {
                    LOGGER.warn("[Trilcera Templates] Could not remove '{}': {}", name, e.getMessage());
                }
            }
        } catch (IOException e) {
            LOGGER.warn("[Trilcera Templates] Cleanup scan failed: {}", e.getMessage());
        }
        return removed;
    }

    /**
     * Copies the template icon and, if needed, resizes it to the 64x64 that
     * the vanilla world selection screen requires (pattern copied from
     * vanilla FaviconTexture: NativeImage + resizeSubRectTo + writeToFile).
     */
    private static void writeWorldIcon(Path templateIcon, Path worldIcon) throws IOException {
        try (InputStream in = Files.newInputStream(templateIcon);
             NativeImage source = NativeImage.read(in)) {
            int sw = source.getWidth();
            int sh = source.getHeight();
            if (sw == 64 && sh == 64) {
                Files.copy(templateIcon, worldIcon, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.COPY_ATTRIBUTES);
                return;
            }
            try (NativeImage resized = new NativeImage(NativeImage.Format.RGBA, 64, 64, false)) {
                source.resizeSubRectTo(0, 0, sw, sh, resized);
                resized.writeToFile(worldIcon);
            }
        }
    }

    public static void deleteRecursively(Path path) throws IOException {
        WorldCloner.deleteRecursively(path);
    }
}
