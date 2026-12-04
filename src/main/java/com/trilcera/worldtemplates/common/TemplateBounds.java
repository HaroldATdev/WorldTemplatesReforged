package com.trilcera.worldtemplates.common;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Zona del Overworld que viene de la plantilla (rectangulo de chunks), guardada en el mundo como
 * {@value #FILE_NAME}. Sirve para no empezar estructuras nuevas que se metan en ella: sus piezas dentro de la
 * plantilla nunca se generarian (esos chunks ya existen) y la estructura quedaria cortada.
 */
public record TemplateBounds(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
    public static final String FILE_NAME = "template.bounds";

    /** @return los limites del mundo, o null si no los tiene (mundo sin plantilla o de una version anterior) */
    public static TemplateBounds read(Path worldDir) {
        Path file = worldDir.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file)) {
            p.load(r);
            return new TemplateBounds(
                    Integer.parseInt(p.getProperty("minChunkX").trim()), Integer.parseInt(p.getProperty("minChunkZ").trim()),
                    Integer.parseInt(p.getProperty("maxChunkX").trim()), Integer.parseInt(p.getProperty("maxChunkZ").trim()));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Limites para un mundo: los suyos; o, si viene de la plantilla pero se creo antes de existir el archivo,
     * los de la plantilla instalada ({@code templateRoot}, puede ser null).
     */
    public static TemplateBounds forWorld(Path worldDir, Path templateRoot) {
        TemplateBounds own = read(worldDir);
        if (own != null || templateRoot == null || !Files.exists(worldDir.resolve(WorldCloner.GENERATED_MARKER))) {
            return own;
        }
        return read(templateRoot);
    }

    /** True si el rectangulo de bloques [minX..maxX] x [minZ..maxZ] toca la zona de la plantilla. */
    public boolean intersects(int minX, int minZ, int maxX, int maxZ) {
        return maxX >= minChunkX * 16 && minX <= maxChunkX * 16 + 15
                && maxZ >= minChunkZ * 16 && minZ <= maxChunkZ * 16 + 15;
    }
}
