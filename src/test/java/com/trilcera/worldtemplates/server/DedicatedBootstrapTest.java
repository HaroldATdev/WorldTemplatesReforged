package com.trilcera.worldtemplates.server;

import com.trilcera.worldtemplates.common.LevelDatEditor;
import com.trilcera.worldtemplates.common.LevelDatEditorTest;
import com.trilcera.worldtemplates.common.TemplateInstaller;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DedicatedBootstrapTest {

    static void template(Path serverDir) throws IOException {
        Path root = serverDir.resolve(TemplateInstaller.TEMPLATE_DIRECTORY).resolve("Plantilla");
        LevelDatEditorTest.writeLevelDat(root, 1L, false);
        Files.writeString(root.resolve(TemplateInstaller.VERSION_FILE),
                Integer.toString(TemplateInstaller.bundledVersion()));
        Files.writeString(root.resolve("marker-plantilla"), "t");
    }

    @Test
    void createWorldIfMissing_usesLevelNameFromProperties(@TempDir Path serverDir) throws IOException {
        template(serverDir);
        Files.writeString(serverDir.resolve("server.properties"), "motd=x\nlevel-name=trilcera\n");

        assertTrue(DedicatedBootstrap.createWorldIfMissing(serverDir));

        assertTrue(Files.exists(serverDir.resolve("trilcera").resolve("marker-plantilla")));
        assertTrue(Files.exists(serverDir.resolve("trilcera").resolve("level.dat")));
    }

    @Test
    void createWorldIfMissing_defaultsToWorld(@TempDir Path serverDir) throws IOException {
        template(serverDir);

        assertTrue(DedicatedBootstrap.createWorldIfMissing(serverDir));

        assertTrue(Files.exists(serverDir.resolve("world").resolve("level.dat")));
    }

    @Test
    void createWorldIfMissing_keepsExistingWorld(@TempDir Path serverDir) throws IOException {
        template(serverDir);
        Files.createDirectories(serverDir.resolve("world"));
        Files.writeString(serverDir.resolve("world").resolve("marker-mio"), "m");

        assertFalse(DedicatedBootstrap.createWorldIfMissing(serverDir));

        assertTrue(Files.exists(serverDir.resolve("world").resolve("marker-mio")));
        assertFalse(Files.exists(serverDir.resolve("world").resolve("marker-plantilla")));
    }

    /** El primer mundo toma de server.properties el hardcore, el modo de juego y la dificultad. */
    @Test
    void createWorldIfMissing_usesModeFromProperties(@TempDir Path serverDir) throws IOException {
        template(serverDir);
        Files.writeString(serverDir.resolve("server.properties"), "hardcore=true\ngamemode=adventure\ndifficulty=easy\n");

        assertTrue(DedicatedBootstrap.createWorldIfMissing(serverDir));

        LevelDatEditor.Mode mode = LevelDatEditor.readMode(serverDir.resolve("world").resolve("level.dat"));
        assertTrue(mode.hardcore());
        assertEquals(2, mode.gameType());
        assertEquals(3, mode.difficulty()); // hardcore siempre es dificil
    }

    @Test
    void modeFromProperties_acceptsNamesAndNumbers() {
        java.util.Properties p = new java.util.Properties();
        p.setProperty("gamemode", "1");
        p.setProperty("difficulty", "peaceful");
        LevelDatEditor.Mode mode = DedicatedBootstrap.modeFromProperties(p);
        assertFalse(mode.hardcore());
        assertEquals(1, mode.gameType());
        assertEquals(0, mode.difficulty());
        assertEquals(new LevelDatEditor.Mode(0, false, 1, false), // como Minecraft: supervivencia, facil
                DedicatedBootstrap.modeFromProperties(new java.util.Properties()));
    }
}
