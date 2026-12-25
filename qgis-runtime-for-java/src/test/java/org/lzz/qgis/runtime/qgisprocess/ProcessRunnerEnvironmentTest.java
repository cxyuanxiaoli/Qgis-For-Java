package org.lzz.qgis.runtime.qgisprocess;

import org.lzz.qgis.runtime.StubScripts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessRunnerEnvironmentTest {

    @TempDir
    Path tempDir;

    @Test
    void blocklistRemovesInheritedSensitiveVariablesBeforeApplyingOverrides() {
        ProcessBuilder builder = new ProcessBuilder("ignored-command");
        Map<String, String> inherited = builder.environment();
        inherited.put("MY_API_TOKEN", "secret");
        inherited.put("MY_PASSWORD", "secret");
        inherited.put("NORMAL_FLAG", "keep");
        inherited.put("PATH", "base-path");

        ProcessEnvironments.apply(builder, Map.of(
                "QGIS_TEST_FLAG", "hello",
                "PATH", "injected-path"), Set.of("*_TOKEN", "*_PASSWORD"));

        Map<String, String> result = builder.environment();
        assertFalse(result.containsKey("MY_API_TOKEN"));
        assertFalse(result.containsKey("MY_PASSWORD"));
        assertEquals("keep", result.get("NORMAL_FLAG"));
        assertEquals("hello", result.get("QGIS_TEST_FLAG"));
        assertTrue(result.get("PATH").startsWith("injected-path"));
        assertTrue(result.get("PATH").endsWith("base-path"));
    }

    @Test
    void appliesEnvironmentVariablesToChildProcess() throws IOException {
        Path log = tempDir.resolve("env.txt");
        Path stub = StubScripts.write(tempDir, "env-stub",
                "@echo off\necho %QGIS_TEST_FLAG% > \"" + log + "\"\n",
                "#!/bin/sh\necho \"$QGIS_TEST_FLAG\" > '" + log + "'\n");

        ProcessOutcome outcome = new ProcessRunner().run(
                List.of(stub.toString()), null, Duration.ofSeconds(10), Map.of("QGIS_TEST_FLAG", "hello"));

        assertEquals(0, outcome.exitCode());
        assertEquals("hello", Files.readString(log).trim());
    }
}
