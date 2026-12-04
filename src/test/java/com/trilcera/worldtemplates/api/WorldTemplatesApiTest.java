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

    /** El llamador escribe datos en el mundo nuevo antes del cambio (registro de renacimientos). */
    @Test
    void recreateWorld_hookWritesIntoNewWorld(@TempDir Path tmp) throws IOException {
        Path world = setUp(tmp);
        WorldTemplatesApi.recreateWorld(tmp, world, tmp.resolve("trilcera-backups"), 2,
                staging -> Files.writeString(staging.resolve("llevado.json"), "{}"));
        assertTrue(Files.exists(world.resolve("llevado.json")));
        assertTrue(Files.exists(world.resolve("marker-plantilla")));
    }

    /** Si el hook falla, el mundo viejo queda intacto. */
    @Test
    void recreateWorld_hookFailureKeepsOldWorld(@TempDir Path tmp) throws IOException {
        Path world = setUp(tmp);
        assertThrows(IOException.class, () -> WorldTemplatesApi.recreateWorld(tmp, world,
                tmp.resolve("trilcera-backups"), 2, staging -> { throw new IOException("x"); }));
        assertTrue(Files.exists(world.resolve("marker-viejo")));
    }

    /** Borrar copias viejas es lo ultimo y no debe fallar el reinicio: el mundo nuevo ya esta puesto. */
    @Test
    void recreateWorld_pruneFailureDoesNotThrow(@TempDir Path tmp) throws IOException {
        Path world = setUp(tmp);
        Path backups = tmp.resolve("trilcera-backups");
        Path old = backups.resolve("Mi Mundo-20200101-000000");
        Files.createDirectories(old);
        Path held = old.resolve("abierto.dat");
        Files.writeString(held, "x");
        Files.setLastModifiedTime(old, java.nio.file.attribute.FileTime.fromMillis(0));
        old.toFile().setWritable(false);
        held.toFile().setWritable(false);
        try (InputStream in = Files.newInputStream(held)) {
            WorldTemplatesApi.recreateWorld(tmp, world, backups, 1);
        } finally {
            held.toFile().setWritable(true);
            old.toFile().setWritable(true);
        }
        assertTrue(Files.exists(world.resolve("marker-plantilla")));
    }

    /** Las copias de "Mi Mundo-2" no son de "Mi Mundo". */
    @Test
    void recreateWorld_pruneKeepsOtherWorldsBackups(@TempDir Path tmp) throws IOException {
        Path world = setUp(tmp);
        Path backups = tmp.resolve("trilcera-backups");
        Path other = backups.resolve("Mi Mundo-2-20200101-000000");
        Files.createDirectories(other);
        Files.setLastModifiedTime(other, java.nio.file.attribute.FileTime.fromMillis(0));
        WorldTemplatesApi.recreateWorld(tmp, world, backups, 1);
        assertTrue(Files.exists(other));
    }

    /** Corte a mitad de poner el mundo nuevo: al arrancar se termina de ponerlo. */
    @Test
    void recoverInterrupted_finishesInstall(@TempDir Path tmp) throws IOException {
        Path saves = tmp.resolve("saves");
        Path world = saves.resolve("w");
        Path staging = saves.resolve(".w.recreating");
        Path archived = tmp.resolve("trilcera-backups").resolve("w-1");
        Files.createDirectories(world);
        Files.writeString(world.resolve("level.dat"), "nuevo");
        Files.createDirectories(staging.resolve("region"));
        Files.writeString(staging.resolve("region").resolve("r.mca"), "nuevo");
        Files.createDirectories(archived);
        Files.writeString(archived.resolve("level.dat"), "viejo");
        Files.writeString(saves.resolve(".w.recreating.journal"), "phase=install\narchived=" + archived.toAbsolutePath().toString().replace('\\', '/') + "\n");

        assertEquals(1, WorldTemplatesApi.recoverInterrupted(saves));
        assertEquals("nuevo", Files.readString(world.resolve("region").resolve("r.mca")));
        assertFalse(Files.exists(staging));
        assertFalse(Files.exists(saves.resolve(".w.recreating.journal")));
        assertEquals("viejo", Files.readString(archived.resolve("level.dat")));
    }

    /** Corte a mitad de archivar el mundo viejo: al arrancar se devuelve todo a su sitio. */
    @Test
    void recoverInterrupted_rollsBackArchive(@TempDir Path tmp) throws IOException {
        Path saves = tmp.resolve("saves");
        Path world = saves.resolve("w");
        Path staging = saves.resolve(".w.recreating");
        Path archived = tmp.resolve("trilcera-backups").resolve("w-1");
        Files.createDirectories(world.resolve("region"));
        Files.writeString(world.resolve("region").resolve("r.mca"), "viejo");
        Files.createDirectories(archived);
        Files.writeString(archived.resolve("level.dat"), "viejo");
        Files.createDirectories(staging);
        Files.writeString(staging.resolve("level.dat"), "nuevo");
        Files.writeString(saves.resolve(".w.recreating.journal"), "phase=archive\narchived=" + archived.toAbsolutePath().toString().replace('\\', '/') + "\n");

        assertEquals(1, WorldTemplatesApi.recoverInterrupted(saves));
        assertEquals("viejo", Files.readString(world.resolve("level.dat")));
        assertEquals("viejo", Files.readString(world.resolve("region").resolve("r.mca")));
        assertFalse(Files.exists(staging));
        assertFalse(Files.exists(archived));
        assertFalse(Files.exists(saves.resolve(".w.recreating.journal")));
    }

    /** La lista de mundos solo acepta iconos de 64x64: el de la plantilla (128x128) se reduce. */
    @Test
    void recreateWorld_iconIsResizedTo64(@TempDir Path tmp) throws IOException {
        Path world = setUp(tmp);
        java.awt.image.BufferedImage big = new java.awt.image.BufferedImage(128, 128, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        javax.imageio.ImageIO.write(big, "png", tmp.resolve("trilcera-template").resolve("icon.png").toFile());
        WorldTemplatesApi.recreateWorld(tmp, world, tmp.resolve("trilcera-backups"), 2);
        java.awt.image.BufferedImage icon = javax.imageio.ImageIO.read(world.resolve("icon.png").toFile());
        assertEquals(64, icon.getWidth());
        assertEquals(64, icon.getHeight());
    }
}
