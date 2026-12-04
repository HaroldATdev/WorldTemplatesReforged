package com.trilcera.worldtemplates.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class TemplateBoundsTest {
    static Path write(Path dir) throws IOException {
        Files.writeString(dir.resolve(TemplateBounds.FILE_NAME), "minChunkX=10\nminChunkZ=-2\nmaxChunkX=12\nmaxChunkZ=3\n");
        return dir;
    }

    @Test
    void read_missingFileIsNull(@TempDir Path tmp) {
        assertNull(TemplateBounds.read(tmp));
    }

    /** Bloques de los chunks 10..12 en X (160..207) y -2..3 en Z (-32..63). */
    @Test
    void intersects_usesBlockCoordinatesOfChunks(@TempDir Path tmp) throws IOException {
        TemplateBounds b = TemplateBounds.read(write(tmp));
        assertNotNull(b);
        assertTrue(b.intersects(150, -40, 160, -32));   // toca la esquina
        assertTrue(b.intersects(170, 0, 180, 10));      // dentro
        assertFalse(b.intersects(100, 0, 159, 10));     // justo al oeste
        assertFalse(b.intersects(208, 0, 300, 10));     // justo al este
        assertFalse(b.intersects(170, 64, 180, 80));    // justo al sur
    }

    /** Mundos creados antes de existir el archivo: si vienen de la plantilla, se usan los de la plantilla instalada. */
    @Test
    void forWorld_fallsBackToTemplateForTemplateWorlds(@TempDir Path tmp) throws IOException {
        Path template = Files.createDirectories(tmp.resolve("plantilla"));
        write(template);
        Path world = Files.createDirectories(tmp.resolve("mundo"));
        assertNull(TemplateBounds.forWorld(world, template));
        Files.writeString(world.resolve(WorldCloner.GENERATED_MARKER), "1");
        assertEquals(new TemplateBounds(10, -2, 12, 3), TemplateBounds.forWorld(world, template));
    }
}
