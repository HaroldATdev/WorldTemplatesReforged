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
