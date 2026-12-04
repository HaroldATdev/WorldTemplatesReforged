package com.trilcera.worldtemplates.common;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class LevelDatEditorTest {

    /** level.dat minimo como el de 1.20.1: la semilla vive en Data.WorldGenSettings.seed. */
    public static Path writeLevelDat(Path dir, long seed, boolean hardcore) throws IOException {
        CompoundTag wgs = new CompoundTag();
        wgs.putLong("seed", seed);
        CompoundTag data = new CompoundTag();
        data.put("WorldGenSettings", wgs);
        data.put("Player", new CompoundTag());
        data.putString("LevelName", "Prueba");
        data.putBoolean("hardcore", hardcore);
        data.putInt("GameType", 0);
        data.putInt("Difficulty", 2);
        CompoundTag root = new CompoundTag();
        root.put("Data", data);
        Files.createDirectories(dir);
        Path dat = dir.resolve("level.dat");
        try (OutputStream out = Files.newOutputStream(dat)) {
            NbtIo.writeCompressed(root, out);
        }
        return dat;
    }

    static CompoundTag readData(Path dat) throws IOException {
        try (InputStream in = Files.newInputStream(dat)) {
            return NbtIo.readCompressed(in).getCompound("Data");
        }
    }

    @Test
    void prepare_writesWorldGenSettingsSeed(@TempDir Path tmp) throws IOException {
        Path dat = writeLevelDat(tmp, 1L, false);

        LevelDatEditor.prepare(dat, 42L, new LevelDatEditor.Mode(0, false, 2, false));

        CompoundTag data = readData(dat);
        assertEquals(42L, data.getCompound("WorldGenSettings").getLong("seed"));
        assertFalse(data.contains("Player"));
    }

    @Test
    void readMode_roundTrip(@TempDir Path tmp) throws IOException {
        Path dat = writeLevelDat(tmp, 1L, false);
        LevelDatEditor.Mode mode = new LevelDatEditor.Mode(0, true, 3, false);

        LevelDatEditor.prepare(dat, 7L, mode);

        assertEquals(mode, LevelDatEditor.readMode(dat));
    }
}
