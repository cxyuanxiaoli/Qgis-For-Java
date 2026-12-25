package org.lzz.qgis.runtime.pyqgis;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit test for PyQgisRuntime using a tiny wrapper "python" executable that launches the protocol
 * compatible FakeWorkerMain, so provider exclusion and worker restart are tested without QGIS or Python.
 */
class PyQgisRuntimeTest {

    @TempDir
    Path tempDir;

    @Test
    void listAlgorithmsForwardsExcludedProvidersToWorker() throws Exception {
        Path fakePython = fakePythonLauncher(null);
        PyQgisRuntimeProperties properties = properties(fakePython);

        try (PyQgisRuntime runtime = new PyQgisRuntime(properties)) {
            List<RawAlgorithmEntry> all = runtime.listAlgorithms();
            assertEquals(2, all.size());

            List<RawAlgorithmEntry> withoutOther = runtime.listAlgorithms( Set.of("other"));
            assertEquals(1, withoutOther.size());
            assertEquals("fake:algo", withoutOther.get(0).algorithmId());
            assertEquals("fake", withoutOther.get(0).provider());
            RawAlgorithmEntry fakeEntry = withoutOther.get(0);
            assertEquals("Fake Algo", fakeEntry.name());
            assertEquals("Fake", fakeEntry.group());
            assertEquals("Fake algorithm", fakeEntry.description());
            assertEquals(List.of("fake"), fakeEntry.tags());
            assertFalse(fakeEntry.deprecated());
            assertTrue(fakeEntry.canCancel());
            assertFalse(fakeEntry.hasKnownIssues());
            assertEquals("https://docs.example/fake:algo", fakeEntry.helpUrl());
            assertFalse(fakeEntry.requiresMatchingCrs());
            RawAlgorithmEntry otherEntry = all.stream().filter(e -> e.algorithmId().equals("other:algo")).findFirst().orElseThrow();
            assertNull(otherEntry.helpUrl());

            List<RawAlgorithmEntry> withoutFake = runtime.listAlgorithms( Set.of("fake"));
            assertEquals(1, withoutFake.size());
            assertEquals("other:algo", withoutFake.get(0).algorithmId());

            assertTrue(runtime.listAlgorithms( Set.of("fake", "other")).isEmpty());
            assertEquals(2, runtime.listAlgorithms( Set.of()).size());

            ExecutionException blank = assertThrows(ExecutionException.class,
                    () -> runtime.listAlgorithms( Set.of(" ")));
            assertTrue(blank.getMessage().startsWith("PARAM_INVALID"), blank.getMessage());
        }
    }

    @Test
    void listsProvidersFromWorker() throws Exception {
        try (PyQgisRuntime runtime = new PyQgisRuntime(properties(fakePythonLauncher(null)))) {
            List<RawProviderEntry> providers = runtime.listProviders();
            assertEquals(2, providers.size());

            RawProviderEntry fake = providers.get(0);
            assertEquals("fake", fake.providerId());
            assertEquals("Fake", fake.name());
            assertEquals("Fake Provider 1.0", fake.longName());
            assertEquals("1.0", fake.version());
            assertTrue(fake.active());
            assertTrue(fake.canBeActivated());
            assertEquals(1, fake.algorithmCount());
            assertEquals("tif", fake.defaultRasterFileExtension());
            assertEquals("gpkg", fake.defaultVectorFileExtension());
            assertEquals(List.of("tif", "vrt"), fake.supportedOutputRasterExtensions());
            assertEquals(List.of("gpkg", "geojson"), fake.supportedOutputVectorExtensions());
            assertEquals(List.of("gpkg", "csv"), fake.supportedOutputTableExtensions());
            assertTrue(fake.supportsNonFileBasedOutput());

            RawProviderEntry other = providers.get(1);
            assertEquals("other", other.providerId());
            assertEquals("Other", other.name());
            assertEquals("Other Provider", other.longName());
            assertEquals(null, other.version());
            assertFalse(other.canBeActivated());
            assertEquals(1, other.algorithmCount());
            assertNull(other.defaultRasterFileExtension());
            assertTrue(other.supportedOutputRasterExtensions().isEmpty());
            assertFalse(other.supportsNonFileBasedOutput());
        }
    }

    @Test
    void parsesHelpKeepsWorkerAliveAfterAppError() throws Exception {
        PyQgisRuntimeProperties properties = properties(fakePythonLauncher(null));
        try (PyQgisRuntime runtime = new PyQgisRuntime(properties)) {
            org.lzz.qgis.runtime.raw.RawAlgorithmHelp help = runtime.getAlgorithmHelp( "fake:algo");
            assertEquals("fake:algo", help.algorithmId());
            assertEquals("Fake Algo", help.name());
            assertEquals("Fake", help.group());
            assertEquals(1, help.parameters().size());
            assertEquals("INPUT", help.parameters().get(0).name());
            assertTrue(help.parameters().get(0).required());
            assertEquals(List.of("Path to a vector layer"), help.parameters().get(0).acceptableValues());
            assertEquals("vector", help.parameters().get(0).metadata().get("kind"));
            assertEquals(List.of(5), help.parameters().get(0).rawDefinition().get("data_types"));
            assertEquals(false, help.parameters().get(0).rawDefinition().get("allow_multiple"));
            assertEquals("Vector Features", help.parameters().get(0).typeName());
            assertEquals("A vector feature parameter.", help.parameters().get(0).typeDescription());
            assertEquals(1, help.outputs().size());
            assertEquals("OUTPUT", help.outputs().get(0).name());

            assertEquals(List.of("fake", "algo"), help.tags());
            assertFalse(help.deprecated());
            assertTrue(help.canCancel());
            assertFalse(help.hasKnownIssues());
            assertEquals("https://docs.example/fake:algo", help.helpUrl());
            assertFalse(help.requiresMatchingCrs());
            assertTrue(help.documentationFlags().isEmpty());

            RawProviderEntry details = help.providerDetails();
            assertEquals("fake", details.providerId());
            assertEquals("Fake Provider 1.0", details.longName());
            assertEquals("1.0", details.version());
            assertEquals("tif", details.defaultRasterFileExtension());
            assertEquals("gpkg", details.defaultVectorFileExtension());
            assertEquals(List.of("tif", "vrt"), details.supportedOutputRasterExtensions());
            assertEquals(List.of("gpkg", "geojson"), details.supportedOutputVectorExtensions());
            assertEquals(List.of("gpkg", "csv"), details.supportedOutputTableExtensions());
            assertTrue(details.supportsNonFileBasedOutput());
            assertEquals(0, details.algorithmCount());

            assertEquals("3.44.15-Solothurn", help.versions().qgisVersion());
            assertEquals("abc123", help.versions().qgisCodeRevision());
            assertEquals("5.15.13", help.versions().qtVersion());
            assertEquals("3.12.16", help.versions().pythonVersion());
            assertEquals("3.13.3", help.versions().gdalVersion());
            assertEquals("3.15.0-CAPI-1.21.0", help.versions().geosVersion());
            assertEquals("9.8.1", help.versions().projVersion());

            ExecutionException missingAlgorithm = assertThrows(ExecutionException.class,
                    () -> runtime.execute( "missing:algo", java.util.Map.of()));
            assertTrue(missingAlgorithm.getMessage().startsWith("ALGORITHM_NOT_FOUND"), missingAlgorithm.getMessage());
            assertEquals(2, runtime.listAlgorithms().size());

            ExecutionException blankAlgorithm = assertThrows(ExecutionException.class,
                    () -> runtime.getAlgorithmHelp( " "));
            assertTrue(blankAlgorithm.getMessage().startsWith("PARAM_INVALID"), blankAlgorithm.getMessage());
        }
    }

    @Test
    void closeRejectsSubsequentOperations() throws Exception {
        PyQgisRuntime runtime = new PyQgisRuntime(properties(fakePythonLauncher(null)));
        assertEquals(2, runtime.listAlgorithms().size());
        runtime.close();
        runtime.close();
        ExecutionException listError = assertThrows(ExecutionException.class,
                () -> runtime.listAlgorithms());
        assertTrue(listError.getMessage().startsWith("RUNTIME_CLOSED"), listError.getMessage());
        ExecutionException executeError = assertThrows(ExecutionException.class,
                () -> runtime.execute( "fake:algo", java.util.Map.of()));
        assertTrue(executeError.getMessage().startsWith("RUNTIME_CLOSED"), executeError.getMessage());
    }

    @Test
    void restartReplacesIdleWorkersAndKeepsRuntimeUsable() throws Exception {
        Path launchLog = tempDir.resolve("restart-launches.log");
        PyQgisRuntimeProperties properties = properties(fakePythonLauncher(launchLog));

        try (PyQgisRuntime runtime = new PyQgisRuntime(properties)) {
            assertEquals(0, launchCount(launchLog), "workers are created lazily");

            runtime.listAlgorithms();
            runtime.listAlgorithms();
            assertEquals(1, launchCount(launchLog), "idle worker should be reused before restart");

            runtime.restart();
            assertEquals(1, launchCount(launchLog), "restart should not eagerly start workers");

            List<RawAlgorithmEntry> afterRestart = runtime.listAlgorithms();
            assertEquals(2, afterRestart.size());
            assertEquals(2, launchCount(launchLog), "next request after restart should start a fresh worker");

            runtime.listAlgorithms();
            assertEquals(2, launchCount(launchLog), "fresh worker should then be reused");
        }
    }

    @Test
    void restartTerminatesInFlightRequestsAndRuntimeStaysUsable() throws Exception {
        Path launchLog = tempDir.resolve("inflight-launches.log");
        PyQgisRuntimeProperties properties = properties(fakePythonLauncher(launchLog));

        try (PyQgisRuntime runtime = new PyQgisRuntime(properties)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> future = executor.submit(() -> runtime.execute( "fake:slow:3000", java.util.Map.of()));
                waitForLaunchCount(launchLog, 1, Duration.ofSeconds(10));
                Thread.sleep(300);

                runtime.restart();

                java.util.concurrent.ExecutionException failed = assertThrows(
                        java.util.concurrent.ExecutionException.class,
                        () -> future.get(5, TimeUnit.SECONDS));
                assertTrue(failed.getCause() instanceof ExecutionException, String.valueOf(failed.getCause()));

                List<RawAlgorithmEntry> after = runtime.listAlgorithms();
                assertFalse(after.isEmpty(), "runtime must remain usable after restart");
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void restartOnClosedRuntimeThrows() throws Exception {
        PyQgisRuntime runtime = new PyQgisRuntime(properties(fakePythonLauncher(null)));
        runtime.close();
        ExecutionException error = assertThrows(ExecutionException.class, runtime::restart);
        assertTrue(error.getMessage().startsWith("RUNTIME_CLOSED"), error.getMessage());
    }

    private static PyQgisRuntimeProperties properties(Path python) {
        return PyQgisRuntimeProperties.builder()
                .python(python)
                .profile(new PyQgisProfile("fake", "fake profile", 1, Duration.ofSeconds(10)))
                .build();
    }

    private Path fakePythonLauncher(Path launchLog) throws Exception {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        List<String> command = FakeWorkerSupport.command();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < command.size(); i++) {
            if (i > 0) {
                line.append(' ');
            }
            line.append('"').append(command.get(i)).append('"');
        }
        Path script;
        if (windows) {
            script = tempDir.resolve("fake-python.bat");
            String logLine = launchLog == null ? ""
                    : "echo start >> \"" + launchLog.toAbsolutePath().toString() + "\"\r\n";
            Files.writeString(script, "@echo off\r\n" + logLine + line + "\r\n", StandardCharsets.UTF_8);
        } else {
            script = tempDir.resolve("fake-python");
            String logLine = launchLog == null ? ""
                    : "echo start >> '" + launchLog.toAbsolutePath().toString() + "'\n";
            Files.writeString(script, "#!/bin/sh\n" + logLine + "exec " + line + "\n", StandardCharsets.UTF_8);
            if (!script.toFile().setExecutable(true)) {
                throw new IOException("could not mark fake python launcher executable: " + script);
            }
        }
        return script;
    }

    private static long launchCount(Path launchLog) throws IOException {
        if (!Files.exists(launchLog)) {
            return 0;
        }
        return Files.readAllLines(launchLog, StandardCharsets.UTF_8).stream()
                .filter(line -> !line.isBlank())
                .count();
    }

    private static void waitForLaunchCount(Path launchLog, long expected, Duration timeout)
            throws IOException, InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (launchCount(launchLog) < expected) {
            if (System.nanoTime() >= deadline) {
                throw new AssertionError("worker did not start within " + timeout + ": " + launchLog);
            }
            Thread.sleep(25);
        }
    }
}
