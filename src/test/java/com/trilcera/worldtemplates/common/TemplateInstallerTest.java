package com.trilcera.worldtemplates.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class TemplateInstallerTest {

    /** Plantilla "instalada" con la version dada y un archivo marcador. */
    static Path installed(Path gameDir, String version) throws IOException {
        Path root = gameDir.resolve(TemplateInstaller.TEMPLATE_DIRECTORY).resolve("Vieja");
        LevelDatEditorTest.writeLevelDat(root, 1L, false);
        Files.writeString(root.resolve("marker-vieja"), "v");
        if (version != null) {
            Files.writeString(root.resolve(TemplateInstaller.VERSION_FILE), version);
        }
        return root;
    }

    @Test
    void ensureInstalled_upgradesOlderVersion(@TempDir Path gameDir) throws IOException {
        installed(gameDir, "1");

        TemplateInstaller.ensureInstalled(gameDir);

        Path root = TemplateInstaller.resolveTemplateRoot(gameDir);
        assertEquals(TemplateInstaller.bundledVersion(), TemplateInstaller.installedVersion(gameDir));
        assertFalse(Files.exists(root.resolve("marker-vieja")));
        assertTrue(Files.exists(gameDir.resolve(TemplateInstaller.TEMPLATE_DIRECTORY + ".old")
                .resolve("Vieja").resolve("marker-vieja")));
    }

    @Test
    void ensureInstalled_withoutVersionFileCountsAsOld(@TempDir Path gameDir) throws IOException {
        installed(gameDir, null);

        TemplateInstaller.ensureInstalled(gameDir);

        assertEquals(TemplateInstaller.bundledVersion(), TemplateInstaller.installedVersion(gameDir));
    }

    @Test
    void ensureInstalled_keepsSameVersion(@TempDir Path gameDir) throws IOException {
        Path root = installed(gameDir, Integer.toString(TemplateInstaller.bundledVersion()));

        TemplateInstaller.ensureInstalled(gameDir);

        assertTrue(Files.exists(root.resolve("marker-vieja")));
        assertFalse(Files.exists(gameDir.resolve(TemplateInstaller.TEMPLATE_DIRECTORY + ".old")));
    }
}
