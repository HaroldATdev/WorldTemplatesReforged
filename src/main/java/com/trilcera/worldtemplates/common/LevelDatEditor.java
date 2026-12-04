package com.trilcera.worldtemplates.common;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Edits a world's level.dat (GZIP-compressed NBT) for a freshly cloned world.
 * Common code: no client classes, so it also runs on a dedicated server.
 */
public final class LevelDatEditor {

    /**
     * Game settings written into level.dat.
     *
     * @param gameType      GameType id (0 survival, 1 creative, 2 adventure, 3 spectator)
     * @param hardcore      hardcore flag
     * @param difficulty    Difficulty id (0-3), or -1 to keep the value already in level.dat
     * @param allowCommands cheats
     */
    public record Mode(int gameType, boolean hardcore, int difficulty, boolean allowCommands) {
        public static final int KEEP_DIFFICULTY = -1;
    }

    private LevelDatEditor() {
    }

    /**
     * Sets the seed (Data.WorldGenSettings.seed, the one 1.20.1 reads), removes the
     * template's player and applies the mode.
     */
    public static void prepare(Path levelDat, long seed, Mode mode) throws IOException {
        CompoundTag root = read(levelDat);
        CompoundTag data = root.getCompound("Data");

        CompoundTag worldGen = data.getCompound("WorldGenSettings");
        worldGen.putLong("seed", seed);
        data.put("WorldGenSettings", worldGen);
        // Legacy keys kept for compatibility with older readers.
        data.putLong("RandomSeed", seed);

        data.remove("Player");
        data.remove("CustomBosses");

        data.putInt("GameType", mode.gameType());
        data.putBoolean("hardcore", mode.hardcore());
        if (mode.difficulty() != Mode.KEEP_DIFFICULTY) {
            data.putInt("Difficulty", mode.difficulty());
        }
        data.putBoolean("allowCommands", mode.allowCommands());

        root.put("Data", data);
        write(levelDat, root);
    }

    /** Reads the mode of an existing world, so a recreated world keeps it. */
    public static Mode readMode(Path levelDat) throws IOException {
        CompoundTag data = read(levelDat).getCompound("Data");
        return new Mode(data.getInt("GameType"), data.getBoolean("hardcore"),
                data.getInt("Difficulty"), data.getBoolean("allowCommands"));
    }

    /** Level name shown in the world list (Data.LevelName). */
    public static String readLevelName(Path levelDat) throws IOException {
        return read(levelDat).getCompound("Data").getString("LevelName");
    }

    public static void writeLevelName(Path levelDat, String name) throws IOException {
        CompoundTag root = read(levelDat);
        CompoundTag data = root.getCompound("Data");
        data.putString("LevelName", name);
        root.put("Data", data);
        write(levelDat, root);
    }

    private static CompoundTag read(Path levelDat) throws IOException {
        try (InputStream in = Files.newInputStream(levelDat)) {
            return NbtIo.readCompressed(in);
        }
    }

    private static void write(Path levelDat, CompoundTag root) throws IOException {
        try (OutputStream out = Files.newOutputStream(levelDat)) {
            NbtIo.writeCompressed(root, out);
        }
    }
}
