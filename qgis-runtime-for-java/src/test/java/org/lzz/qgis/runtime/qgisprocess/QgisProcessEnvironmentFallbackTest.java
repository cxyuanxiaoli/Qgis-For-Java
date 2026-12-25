package org.lzz.qgis.runtime.qgisprocess;

import org.lzz.qgis.runtime.api.ExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QgisProcessEnvironmentFallbackTest {

    @TempDir
    Path tempDir;

    @Test
    void missingExplicitPathFallsBackToAutoDiscoveryWhenEnabled() throws IOException {
        Path bin = tempDir.resolve("fallback").resolve("bin");
        Files.createDirectories(bin);
        Path direct = bin.resolve("qgis_process.exe");
        Files.writeString(direct, "placeholder");
        Path missing = tempDir.resolve("not-installed").resolve("qgis_process.exe");

        QgisProcessLaunch context = QgisProcessEnvironment.discover(missing, null, List.of(bin), true, true);

        assertEquals(direct.toAbsolutePath().normalize(), context.executable());
    }

    @Test
    void missingExplicitPathFailsWhenAutoFallbackIsDisabled() throws IOException {
        Path bin = tempDir.resolve("fallback").resolve("bin");
        Files.createDirectories(bin);
        Files.writeString(bin.resolve("qgis_process.exe"), "placeholder");
        Path missing = tempDir.resolve("not-installed").resolve("qgis_process.exe");

        ExecutionException error = assertThrows(ExecutionException.class,
                () -> QgisProcessEnvironment.discover(missing, null, List.of(bin), true, false));
        assertTrue(error.getMessage().startsWith("ENV_NOT_FOUND"), error.getMessage());
        assertTrue(error.getMessage().contains("configured qgis_process path does not exist"), error.getMessage());
    }

    @Test
    void invalidQgisProcessPathEnvFallsBackWhenEnabledAndFailsWhenDisabled() throws IOException {
        Path bin = tempDir.resolve("fallback").resolve("bin");
        Files.createDirectories(bin);
        Path direct = bin.resolve("qgis_process.exe");
        Files.writeString(direct, "placeholder");
        String missingEnv = tempDir.resolve("missing-env").resolve("qgis_process.exe").toString();

        QgisProcessLaunch fallback = QgisProcessEnvironment.discover(null, missingEnv, List.of(bin), true, true);
        assertEquals(direct.toAbsolutePath().normalize(), fallback.executable());

        ExecutionException error = assertThrows(ExecutionException.class,
                () -> QgisProcessEnvironment.discover(null, missingEnv, List.of(bin), true, false));
        assertTrue(error.getMessage().startsWith("ENV_NOT_FOUND"), error.getMessage());
        assertTrue(error.getMessage().contains("QGIS_PROCESS_PATH"), error.getMessage());
    }
}
