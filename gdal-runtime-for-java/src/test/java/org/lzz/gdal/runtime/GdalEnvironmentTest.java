package org.lzz.gdal.runtime;


import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GdalEnvironmentTest {

    @TempDir
    Path tempDir;

    @Test
    void explicitMissingDirectoryFailsWhenFallbackDisabled() {
        Path missing = tempDir.resolve("missing-bin");
        GdalException error = assertThrows(GdalException.class,
                () -> GdalEnvironment.resolve(missing, false, null, List.of(), GdalStubTools.isWindows()));
        assertTrue(error.getMessage().startsWith("ENV_NOT_FOUND"), error.getMessage());
        assertTrue(error.getMessage().contains("does not exist"), error.getMessage());
    }

    @Test
    void explicitDirectoryWithoutToolsFailsWhenFallbackDisabled() throws IOException {
        Path empty = Files.createDirectory(tempDir.resolve("empty-bin"));
        GdalException error = assertThrows(GdalException.class,
                () -> GdalEnvironment.resolve(empty, false, null, List.of(), GdalStubTools.isWindows()));
        assertTrue(error.getMessage().startsWith("ENV_NOT_FOUND"), error.getMessage());
        assertTrue(error.getMessage().contains("does not contain GDAL"), error.getMessage());
    }

    @Test
    void missingExplicitDirectoryFallsBackToSearchDirectories() throws IOException {
        Path fake = tempDir.resolve("fake-bin");
        GdalStubTools.fakeGdalInfo(fake);

        GdalLaunch launch = GdalEnvironment.resolve(
                tempDir.resolve("missing-bin"), true, null, List.of(fake), GdalStubTools.isWindows());

        assertEquals(fake.toAbsolutePath().normalize(), launch.binDirectory());
        assertTrue(launch.tools().contains("gdalinfo"), launch.tools().toString());
    }

    @Test
    void invalidEnvVarFailsOrFallsBack() throws IOException {
        Path missing = tempDir.resolve("env-missing");
        GdalException error = assertThrows(GdalException.class,
                () -> GdalEnvironment.resolve(null, false, missing.toString(), List.of(), GdalStubTools.isWindows()));
        assertTrue(error.getMessage().startsWith("ENV_NOT_FOUND"), error.getMessage());

        Path fake = tempDir.resolve("fake-env-bin");
        GdalStubTools.fakeGdalInfo(fake);
        GdalLaunch launch = GdalEnvironment.resolve(
                null, true, missing.toString(), List.of(fake), GdalStubTools.isWindows());
        assertEquals(fake.toAbsolutePath().normalize(), launch.binDirectory());
    }

    @Test
    void validEnvVarDirectoryResolves() throws IOException {
        Path envBin = tempDir.resolve("env-bin");
        GdalStubTools.fakeGdalInfo(envBin);

        GdalLaunch launch = GdalEnvironment.resolve(null, false, envBin.toString(), List.of(), GdalStubTools.isWindows());

        assertEquals(envBin.toAbsolutePath().normalize(), launch.binDirectory());
        assertTrue(launch.tools().contains("gdalinfo"), launch.tools().toString());
    }

    @Test
    void derivesGdalEnvironmentForShareLayoutOutsideOsgeo4w() throws IOException {
        Path root = tempDir.resolve("conda-like");
        Path bin = root.resolve("bin");
        GdalStubTools.fakeGdalInfo(bin);
        Path gdalData = Files.createDirectories(root.resolve("share").resolve("gdal"));
        Path projData = Files.createDirectories(root.resolve("share").resolve("proj"));
        Path drivers = Files.createDirectories(root.resolve("lib").resolve("gdalplugins"));

        GdalLaunch launch = GdalEnvironment.resolve(bin, false, null, List.of(), GdalStubTools.isWindows());

        assertEquals(gdalData.toAbsolutePath().normalize().toString(), launch.environment().get("GDAL_DATA"));
        assertEquals(projData.toAbsolutePath().normalize().toString(), launch.environment().get("PROJ_DATA"));
        assertEquals(projData.toAbsolutePath().normalize().toString(), launch.environment().get("PROJ_LIB"));
        assertEquals(drivers.toAbsolutePath().normalize().toString(), launch.environment().get("GDAL_DRIVER_PATH"));
        assertTrue(launch.environment().get("PATH").contains(bin.toAbsolutePath().normalize().toString()));
    }

    @Test
    void derivesGdalEnvironmentForOsgeo4wStyleLayout() throws IOException {
        Path root = tempDir.resolve("osgeo4w");
        Path bin = root.resolve("bin");
        GdalStubTools.fakeGdalInfo(bin);
        Path gdalData = Files.createDirectories(root.resolve("apps").resolve("gdal").resolve("share").resolve("gdal"));
        Path projData = Files.createDirectories(root.resolve("share").resolve("proj"));
        Path drivers = Files.createDirectories(root.resolve("apps").resolve("gdal").resolve("lib").resolve("gdalplugins"));

        GdalLaunch launch = GdalEnvironment.resolve(bin, false, null, List.of(), GdalStubTools.isWindows());

        assertEquals(bin.toAbsolutePath().normalize(), launch.binDirectory());
        assertEquals(gdalData.toAbsolutePath().normalize().toString(), launch.environment().get("GDAL_DATA"));
        assertEquals(projData.toAbsolutePath().normalize().toString(), launch.environment().get("PROJ_DATA"));
        assertEquals(projData.toAbsolutePath().normalize().toString(), launch.environment().get("PROJ_LIB"));
        assertEquals(drivers.toAbsolutePath().normalize().toString(), launch.environment().get("GDAL_DRIVER_PATH"));
        assertEquals(root.toAbsolutePath().normalize().toString(), launch.environment().get("OSGEO4W_ROOT"));
        assertTrue(launch.environment().get("PATH").contains(bin.toAbsolutePath().normalize().toString()));
        if (GdalStubTools.isWindows()) {
            assertEquals("YES", launch.environment().get("GDAL_FILENAME_IS_UTF8"));
        }
    }
}
