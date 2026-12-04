package com.trilcera.worldtemplates.api;

import com.trilcera.worldtemplates.common.TemplateInstaller;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class WorldTemplatesApiTest {

    private static final long TEMPLATE_SEED = 1234L;

    static void writeLevelDat(Path dir, String name, long seed, boolean hardcore) throws IOException {
        CompoundTag wgs = new CompoundTag();
        wgs.putLong("seed", seed);
        CompoundTag data = new CompoundTag();
        data.put("WorldGenSettings", wgs);
        data.putString("LevelName", name);
        data.putBoolean("hardcore", hardcore);
        data.putInt("GameType", 0);
        data.putInt("Difficulty", hardcore ? 3 : 1);
        CompoundTag root = new CompoundTag();
        root.put("Data", data);
        Files.createDirectories(dir);
        try (OutputStream out = Files.newOutputStream(dir.resolve("level.dat"))) {
            NbtIo.writeCompressed(root, out);
        }
    }

    static CompoundTag data(Path world) throws IOException {
        try (InputStream in = Files.newInputStream(world.resolve("level.dat"))) {
            return NbtIo.readCompressed(in).getCompound("Data");
        }
    }

    /** gameDir con plantilla instalada y un mundo "Mi Mundo" jugado. */
    static Path setUp(Path tmp) throws IOException {
        Path template = tmp.resolve("trilcera-template");
        writeLevelDat(template, "Plantilla", TEMPLATE_SEED, false);
        Files.writeString(template.resolve(TemplateInstaller.VERSION_FILE),
                Integer.toString(TemplateInstaller.bundledVersion()));
        Files.writeString(template.resolve("marker-plantilla"), "t");
        Path world = tmp.resolve("saves").resolve("Mi Mundo");
        writeLevelDat(world, "Mi Mundo", 99L, true);
        Files.writeString(world.resolve("marker-viejo"), "v");
        return world;
    }

    @Test
    void recreateWorld_replacesWorldAndArchivesOld(@TempDir Path tmp) throws IOException {
        Path world = setUp(tmp);
        Path backups = tmp.resolve("trilcera-backups");

        Path archived = WorldTemplatesApi.recreateWorld(tmp, world, backups, 2);

        assertFalse(Files.exists(world.resolve("marker-viejo")));
        assertTrue(Files.exists(world.resolve("marker-plantilla")));
        assertTrue(Files.exists(archived.resolve("marker-viejo")));
        assertTrue(archived.startsWith(backups));
        assertFalse(Files.exists(world.resolve(TemplateInstaller.VERSION_FILE)));
        CompoundTag data = data(world);
        assertNotEquals(TEMPLATE_SEED, data.getCompound("WorldGenSettings").getLong("seed"));
        assertEquals("Mi Mundo", data.getString("LevelName"));
        assertTrue(data.getBoolean("hardcore"));
        assertEquals(3, data.getInt("Difficulty"));
    }

    @Test
    void recreateWorld_failureKeepsOldWorld(@TempDir Path tmp) throws IOException {
        Path world = setUp(tmp);
        // Un archivo donde deberia ir la carpeta de copias: falla despues de clonar la plantilla.
        Path backups = tmp.resolve("trilcera-backups");
        Files.writeString(backups, "no soy una carpeta");

        assertThrows(IOException.class, () -> WorldTemplatesApi.recreateWorld(tmp, world, backups, 2));

        assertTrue(Files.exists(world.resolve("marker-viejo")));
        try (Stream<Path> s = Files.list(world.getParent())) {
            assertTrue(s.noneMatch(p -> p.getFileName().toString().endsWith(".recreating")));
        }
    }

    @Test
    void recreateWorld_keepsOnlyNBackups(@TempDir Path tmp) throws IOException {
        Path world = setUp(tmp);
        Path backups = tmp.resolve("trilcera-backups");

        for (int i = 0; i < 3; i++) {
            WorldTemplatesApi.recreateWorld(tmp, world, backups, 2);
        }

        try (Stream<Path> s = Files.list(backups)) {
            assertEquals(2, s.count());
        }
    }
}
