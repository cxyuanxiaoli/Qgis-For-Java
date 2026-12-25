package org.lzz.qgis.runtime.qgisprocess;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QgisProcessEnvironmentTest {

    @TempDir
    Path tempDir;

    @Test
    void explicitOsgeo4wExecutableLoadsEnvFileAndGrassEnvironment() throws IOException {
        Path root = tempDir.resolve("OSGeo4W");
        Path appDir = root.resolve("apps").resolve("qgis-ltr");
        Path exe = appDir.resolve("bin").resolve("qgis_process.exe");
        Files.createDirectories(exe.getParent());
        Files.writeString(exe, "placeholder");
        Path grassDir = root.resolve("apps").resolve("grass").resolve("grass85");
        Files.createDirectories(grassDir.resolve("etc"));
        Path bin = root.resolve("bin");
        Files.createDirectories(bin);
        String envPath = appDir.resolve("bin") + File.pathSeparator
                + root.resolve("apps").resolve("qt5").resolve("bin");
        Files.writeString(bin.resolve("qgis-ltr-bin.env"),
                "PATH=" + envPath + "\n"
                        + "FOO=bar=baz\n"
                        + "# comment\n"
                        + "QGIS_PREFIX_PATH=" + appDir.toString().replace('/', '/') + "\n");

        QgisProcessLaunch context = QgisProcessEnvironment.discover(exe);

        assertEquals(exe.toAbsolutePath().normalize(), context.executable());
        Map<String, String> env = context.environment();
        assertEquals("bar=baz", env.get("FOO"));
        assertEquals(root.toString(), env.get("OSGEO4W_ROOT"));
        assertEquals(grassDir.toString(), env.get("GISBASE"));
        assertEquals("0", env.get("GRASS_COMPATIBILITY_TEST"));
        assertEquals(grassDir.resolve("etc").resolve("fonts.conf").toString(), env.get("FONTCONFIG_FILE"));
        assertTrue(env.get("GRASS_PYTHON").endsWith("python3.exe"), env.get("GRASS_PYTHON"));
        assertTrue(env.get("PYTHONPATH").contains(grassDir.resolve("etc").resolve("python").toString()),
                env.get("PYTHONPATH"));
        assertTrue(env.get("PYTHONPATH").contains(appDir.resolve("python").toString()),
                env.get("PYTHONPATH"));
        assertTrue(env.get("PATH").startsWith(grassDir.resolve("lib") + File.pathSeparator), env.get("PATH"));
        assertTrue(env.get("PATH").contains(appDir.resolve("bin").toString()), env.get("PATH"));
    }

    @Test
    void discoversRealExecutableInsteadOfWindowsWrapperInOsgeo4wLayout() throws IOException {
        Path root = tempDir.resolve("OSGeo4W");
        Path bin = root.resolve("bin");
        Files.createDirectories(bin);
        Files.writeString(bin.resolve("qgis_process-qgis-ltr.bat"), "@echo off\n");
        Path exe = root.resolve("apps").resolve("qgis-ltr").resolve("bin").resolve("qgis_process.exe");
        Files.createDirectories(exe.getParent());
        Files.writeString(exe, "placeholder");
        Files.writeString(bin.resolve("qgis-ltr-bin.env"), "FOO=fromenv\n");

        QgisProcessLaunch context = QgisProcessEnvironment.discover(null, null, List.of(bin), true);

        assertEquals(exe.toAbsolutePath().normalize(), context.executable());
        assertEquals("fromenv", context.environment().get("FOO"));
        assertFalse(context.executable().toString().endsWith(".bat"));
    }

    @Test
    void prefersDirectExecutableOnPath() throws IOException {
        Path bin = tempDir.resolve("custom").resolve("bin");
        Files.createDirectories(bin);
        Path direct = bin.resolve("qgis_process.exe");
        Files.writeString(direct, "placeholder");
        Files.writeString(bin.resolve("qgis_process-qgis-ltr.bat"), "@echo off\n");

        QgisProcessLaunch context = QgisProcessEnvironment.discover(null, null, List.of(bin), true);

        assertEquals(direct.toAbsolutePath().normalize(), context.executable());
        assertTrue(context.environment().isEmpty());
    }

    @Test
    void explicitWrapperScriptIsStillAcceptedAsIs() throws IOException {
        Path wrapper = tempDir.resolve("qgis_process-qgis-ltr.bat");
        Files.writeString(wrapper, "@echo off\n");

        QgisProcessLaunch context = QgisProcessEnvironment.discover(wrapper);

        assertEquals(wrapper.toAbsolutePath().normalize(), context.executable());
        assertTrue(context.environment().isEmpty());
    }

}
