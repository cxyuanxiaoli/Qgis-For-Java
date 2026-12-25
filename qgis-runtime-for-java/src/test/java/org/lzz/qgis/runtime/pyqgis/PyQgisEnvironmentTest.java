package org.lzz.qgis.runtime.pyqgis;

import org.lzz.qgis.runtime.api.ExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PyQgisEnvironmentTest {

    @TempDir
    Path tempDir;

    @Test
    void explicitMissingOrNonExecutablePythonFails() throws IOException {
        Path missing = tempDir.resolve("missing-python");
        PyQgisRuntimeProperties missingProperties = PyQgisRuntimeProperties.builder()
                .python(missing)
                .profile(PyQgisProfile.of("p"))
                .build();
        ExecutionException missingError = assertThrows(ExecutionException.class,
                () -> PyQgisEnvironment.resolve(missingProperties));
        assertTrue(missingError.getMessage().startsWith("ENV_NOT_FOUND"), missingError.getMessage());

        if (!isWindows()) {
            Path nonExecutable = Files.writeString(tempDir.resolve("python3"), "stub");
            PyQgisRuntimeProperties nonExecProperties = PyQgisRuntimeProperties.builder()
                    .python(nonExecutable)
                    .profile(PyQgisProfile.of("p"))
                    .build();
            ExecutionException nonExecError = assertThrows(ExecutionException.class,
                    () -> PyQgisEnvironment.resolve(nonExecProperties));
            assertTrue(nonExecError.getMessage().startsWith("ENV_NOT_FOUND"), nonExecError.getMessage());
        }
    }

    @Test
    void explicitOsgeo4wPythonLoadsBinEnvFile() throws IOException {
        Path root = tempDir.resolve("OSGeo4W");
        Path bin = root.resolve("bin");
        Files.createDirectories(bin);
        Files.createDirectories(root.resolve("apps"));
        Path python = bin.resolve(isWindows() ? "python3.exe" : "python3");
        Files.writeString(python, "stub");
        if (!isWindows() && !python.toFile().setExecutable(true)) {
            throw new IOException("could not mark python executable");
        }
        Files.writeString(bin.resolve("qgis-ltr-bin.env"),
                "QGIS_PREFIX_PATH=" + root.resolve("apps").resolve("qgis-ltr").toString().replace('\\', '/') + "\n"
                        + "FOO=bar=baz\n");

        PyQgisRuntimeProperties properties = PyQgisRuntimeProperties.builder()
                .python(python)
                .profile(PyQgisProfile.of("p"))
                .build();
        PyQgisLaunch launch = PyQgisEnvironment.resolve(properties);

        assertEquals(python.toAbsolutePath().normalize(), launch.python());
        assertEquals("bar=baz", launch.environment().get("FOO"));
        assertTrue(launch.environment().get("QGIS_PREFIX_PATH").contains("qgis-ltr"),
                launch.environment().get("QGIS_PREFIX_PATH"));
    }

    @Test
    void explicitPythonOutsideBinLayoutHasNoDerivedEnvironment() throws IOException {
        Path python = tempDir.resolve(isWindows() ? "python.exe" : "python");
        Files.writeString(python, "stub");
        if (!isWindows() && !python.toFile().setExecutable(true)) {
            throw new IOException("could not mark python executable");
        }
        PyQgisRuntimeProperties properties = PyQgisRuntimeProperties.builder()
                .python(python)
                .profile(PyQgisProfile.of("p"))
                .build();

        PyQgisLaunch launch = PyQgisEnvironment.resolve(properties);

        assertEquals(python.toAbsolutePath().normalize(), launch.python());
        assertTrue(launch.environment().isEmpty(), launch.environment().toString());
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
