package com.trilcera.worldtemplates.common;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Copies the template into a world folder with a fresh seed. Common code (no client
 * classes): used by the client "Create Trilcera" button and by the server API.
 */
public final class WorldCloner {

    /** Marker file written into each generated world (LonKraft parity). */
    public static final String GENERATED_MARKER = "trilcera-template.generated";

    private static final SecureRandom SEED_RANDOM = new SecureRandom();
    private static long lastGeneratedSeed;

    private WorldCloner() {
    }

    /**
     * Copies the overworld of {@code templateRoot} into {@code destination} (which must not
     * hold a world yet), without player data, and prepares level.dat with {@code seed} and
     * {@code mode}. The caller is responsible for staging/renaming.
     */
    public static void cloneTemplate(Path templateRoot, Path destination, long seed, LevelDatEditor.Mode mode)
            throws IOException {
        if (!Files.isRegularFile(templateRoot.resolve("level.dat"))) {
            throw new IOException("Template has no level.dat: " + templateRoot);
        }
        copyOverworldOnly(templateRoot, destination);

        LevelDatEditor.prepare(destination.resolve("level.dat"), seed, mode);
        Path oldDat = destination.resolve("level.dat_old");
        if (Files.isRegularFile(oldDat)) {
            LevelDatEditor.prepare(oldDat, seed, mode);
        }
        Files.writeString(destination.resolve(GENERATED_MARKER), Long.toString(seed),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        fitIcon(destination.resolve("icon.png"));
    }

    /**
     * La lista de mundos solo acepta un icon.png de 64x64 (si no, lo descarta y no muestra icono). Se reduce
     * con java.awt (sin clases de cliente: sirve tambien en el servidor dedicado). Si falla, se deja tal cual.
     */
    static void fitIcon(Path icon) {
        if (!Files.isRegularFile(icon)) {
            return;
        }
        try {
            java.awt.image.BufferedImage src = javax.imageio.ImageIO.read(icon.toFile());
            if (src == null || (src.getWidth() == 64 && src.getHeight() == 64)) {
                return;
            }
            java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = out.createGraphics();
            try {
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(src, 0, 0, 64, 64, null);
            } finally {
                g.dispose();
            }
            javax.imageio.ImageIO.write(out, "png", icon.toFile());
        } catch (Exception | LinkageError e) {
            org.slf4j.LoggerFactory.getLogger(WorldCloner.class)
                    .warn("[Trilcera Templates] Could not resize world icon {}: {}", icon, e.toString());
        }
    }

    public static synchronized long newSeed() {
        long seed = SEED_RANDOM.nextLong();
        while (seed == 0L || seed == lastGeneratedSeed) {
            seed = SEED_RANDOM.nextLong();
        }
        lastGeneratedSeed = seed;
        return seed;
    }

    private static void copyOverworldOnly(Path source, Path destination) throws IOException {
        Files.createDirectories(destination);
        try (Stream<Path> stream = Files.walk(source)) {
            for (Path src : (Iterable<Path>) stream::iterator) {
                Path relative = source.relativize(src);
                if (relative.toString().isEmpty()) {
                    continue;
                }
                String first = relative.getNameCount() > 0 ? relative.getName(0).toString() : "";
                if (first.startsWith("DIM") || first.equals("playerdata") || first.equals("advancements")
                        || first.equals("stats") || first.equals(GENERATED_MARKER)
                        || first.equals("session.lock") || first.equals(TemplateInstaller.VERSION_FILE)) {
                    continue;
                }
                Path dest = destination.resolve(relative.toString());
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dest);
                } else {
                    Path parent = dest.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    Files.copy(src, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
    }

    public static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            for (Path p : (Iterable<Path>) stream.sorted(Comparator.reverseOrder())::iterator) {
                Files.deleteIfExists(p);
            }
        }
    }
}
