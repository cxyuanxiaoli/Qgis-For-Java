package org.lzz.gdal.runtime;


import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GdalRuntimeTest {

    @TempDir
    Path tempDir;

    private Path binDir() throws IOException {
        return Files.createDirectory(tempDir.resolve("gdal-bin"));
    }

    private static GdalRuntime runtime(Path bin, int poolSize, Duration timeout) {
        return new GdalRuntime(GdalRuntimeProperties.builder()
                .gdalBin(bin)
                .poolSize(poolSize)
                .timeout(timeout)
                .build());
    }

    @Test
    void listsOnlyGdalAndOgrTools() throws Exception {
        Path bin = binDir();
        Path log = tempDir.resolve("list-args.txt");
        GdalStubTools.loggingArgs(bin, "gdalinfo", log, "info");
        GdalStubTools.loggingArgs(bin, "gdalwarp", log, "warp");
        GdalStubTools.loggingArgs(bin, "gdal_translate", log, "translate");
        GdalStubTools.loggingArgs(bin, "ogr2ogr", log, "ogr2ogr");
        GdalStubTools.loggingArgs(bin, "nearblack", log, "nearblack");
        GdalStubTools.loggingArgs(bin, "gdal-config", log, "config");
        GdalStubTools.loggingArgs(bin, "python3", log, "python");

        try (GdalRuntime runtime = runtime(bin, 2, Duration.ofSeconds(10))) {
            assertEquals(List.of("gdal_translate", "gdalinfo", "gdalwarp", "nearblack", "ogr2ogr"),
                    runtime.listTools());
            assertEquals(bin.toAbsolutePath().normalize(), runtime.binaryDirectory());
        }
    }

    @Test
    void runsToolWithRawArgumentsAndCapturesOutput() throws Exception {
        Path bin = binDir();
        Path argsLog = tempDir.resolve("args.txt");
        GdalStubTools.loggingArgs(bin, "gdalinfo", argsLog, "GDAL 3.13.3 Iowa City");

        try (GdalRuntime runtime = runtime(bin, 2, Duration.ofSeconds(20))) {
            GdalCmdResult result = runtime.run("gdalinfo", List.of("--version", "file with space.tif"));

            assertTrue(result.success());
            assertEquals("gdalinfo", result.tool());
            assertEquals(0, result.exitCode());
            assertFalse(result.timedOut());
            assertTrue(result.stdout().contains("GDAL 3.13.3"), result.stdout());
            assertTrue(result.stderr().isEmpty(), result.stderr());
            assertTrue(result.durationMs() >= 0);

            String recorded = Files.readString(argsLog, StandardCharsets.UTF_8);
            assertTrue(recorded.contains("--version"), recorded);
            assertTrue(recorded.contains("file with space.tif"), recorded);
        }
    }

    @Test
    void nonZeroExitIsReturnedInResult() throws Exception {
        Path bin = binDir();
        GdalStubTools.failing(bin, "gdalwarp", 3, "ERROR: bad warp");

        try (GdalRuntime runtime = runtime(bin, 2, Duration.ofSeconds(20))) {
            GdalCmdResult result = runtime.run("gdalwarp", List.of("-t_srs", "EPSG:4326"));

            assertFalse(result.success());
            assertFalse(result.timedOut());
            assertEquals(3, result.exitCode());
            assertEquals("gdalwarp", result.tool());
            assertTrue(result.stderr().contains("ERROR: bad warp"), result.stderr());
        }
    }

    @Test
    void timeoutReturnsTimedOutResultAndReleasesSlot() throws Exception {
        Path bin = binDir();
        GdalStubTools.slow(bin, "gdalwarp", "late");
        GdalStubTools.loggingArgs(bin, "gdalinfo", tempDir.resolve("quick-args.txt"), "quick");

        try (GdalRuntime runtime = runtime(bin, 1, Duration.ofMillis(800))) {
            long started = System.nanoTime();
            GdalCmdResult timedOut = runtime.run("gdalwarp", List.of());
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;

            assertTrue(timedOut.timedOut());
            assertFalse(timedOut.success());
            assertEquals(-1, timedOut.exitCode());
            assertTrue(elapsedMs < 5000, "timed out command took too long: " + elapsedMs + "ms");

            GdalCmdResult quick = runtime.run("gdalinfo", List.of("--version"));
            assertTrue(quick.success(), "pool slot must be released after a timeout: " + quick.stderr());
        }
    }

    @Test
    void rejectsUnsafeOrUnknownToolNames() throws Exception {
        Path bin = binDir();
        GdalStubTools.loggingArgs(bin, "gdalinfo", tempDir.resolve("a.txt"), "ok");

        try (GdalRuntime runtime = runtime(bin, 1, Duration.ofSeconds(10))) {
            assertPrefix("PARAM_INVALID", () -> runtime.run("  ", List.of()));
            assertPrefix("PARAM_INVALID", () -> runtime.run("../gdalinfo", List.of()));
            assertPrefix("PARAM_INVALID", () -> runtime.run("notepad", List.of()));
            assertPrefix("PARAM_INVALID", () -> runtime.run("gdal-config", List.of()));
            assertPrefix("TOOL_NOT_FOUND", () -> runtime.run("gdal_translate", List.of()));
            assertPrefix("PARAM_INVALID", () -> runtime.run("gdalinfo", java.util.Arrays.asList("--version", null)));
            assertPrefix("PARAM_INVALID", () -> runtime.run("gdalinfo", new String[]{null}));
            assertTrue(runtime.run("gdalinfo", (String[]) null).success(), "null varargs should mean no arguments");
        }
    }

    @Test
    void varargsOverloadPassesArgumentsToTool() throws Exception {
        Path bin = binDir();
        Path argsLog = tempDir.resolve("varargs-args.txt");
        GdalStubTools.loggingArgs(bin, "gdalinfo", argsLog, "ok");
        try (GdalRuntime runtime = runtime(bin, 1, Duration.ofSeconds(10))) {
            GdalCmdResult result = runtime.run("gdalinfo", "--version", "in.tif");
            assertTrue(result.success(), result.stderr());
            String recorded = Files.readString(argsLog, StandardCharsets.UTF_8);
            assertTrue(recorded.contains("--version"), recorded);
            assertTrue(recorded.contains("in.tif"), recorded);
        }
    }

    @Test
    void missingConfiguredBinFailsWhenFallbackDisabled() {
        Path missing = tempDir.resolve("missing-gdal-bin");
        GdalRuntimeProperties properties = GdalRuntimeProperties.builder()
                .gdalBin(missing)
                .autoFallback(false)
                .build();
        GdalException error = assertThrows(GdalException.class, () -> new GdalRuntime(properties));
        assertTrue(error.getMessage().startsWith("ENV_NOT_FOUND"), error.getMessage());
        assertTrue(error.getMessage().contains("does not exist"), error.getMessage());
    }

    @Test
    void closeRejectsFurtherRuns() throws Exception {
        Path bin = binDir();
        GdalStubTools.loggingArgs(bin, "gdalinfo", tempDir.resolve("b.txt"), "ok");

        GdalRuntime runtime = runtime(bin, 1, Duration.ofSeconds(10));
        runtime.close();
        runtime.close();
        assertPrefix("RUNTIME_CLOSED", () -> runtime.run("gdalinfo", List.of()));
        assertTrue(runtime.listTools().contains("gdalinfo"), "listTools is configuration only and stays available");
    }

    @Test
    void propertiesValidateLimitsAndDefaults() {
        GdalRuntimeProperties defaults = GdalRuntimeProperties.defaults();
        assertTrue(defaults.autoFallback());
        assertEquals(4, defaults.poolSize());
        assertEquals(Duration.ofSeconds(120), defaults.timeout());
        assertThrows(IllegalArgumentException.class, () -> GdalRuntimeProperties.builder().poolSize(0).build());
        assertThrows(IllegalArgumentException.class, () -> GdalRuntimeProperties.builder().timeout(Duration.ZERO).build());
        assertThrows(IllegalArgumentException.class, () -> GdalRuntimeProperties.builder().timeout(null).build());
        assertThrows(IllegalArgumentException.class,
                () -> GdalRuntimeProperties.builder().timeout(Duration.ofNanos(1)).build());
    }

    @Test
    void queueTimeoutReturnsErrorWhenPoolIsBusy() throws Exception {
        Path bin = binDir();
        Path marker = tempDir.resolve("gdal-started.txt");
        GdalStubTools.write(bin, "gdalwarp",
                "@echo off\necho started > \"" + marker.toAbsolutePath() + "\"\r\nping -n 5 127.0.0.1 > nul\r\n",
                "#!/bin/sh\necho started > '" + marker.toAbsolutePath() + "'\nsleep 4\n");
        GdalRuntimeProperties properties = GdalRuntimeProperties.builder()
                .gdalBin(bin)
                .poolSize(1)
                .timeout(Duration.ofSeconds(10))
                .queueTimeout(Duration.ofMillis(150))
                .build();
        try (GdalRuntime runtime = new GdalRuntime(properties)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<GdalCmdResult> slow = executor.submit(
                        () -> runtime.run("gdalwarp", List.of()));
                long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
                while (!Files.exists(marker) && System.nanoTime() < deadline) {
                    Thread.sleep(25);
                }
                assertTrue(Files.exists(marker), "slow stub did not start");
                GdalException error = assertThrows(GdalException.class,
                        () -> runtime.run("gdalwarp", List.of()));
                assertTrue(error.getMessage().startsWith("QUEUE_TIMEOUT"), error.getMessage());
                slow.cancel(true);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    private static void assertPrefix(String prefix, org.junit.jupiter.api.function.Executable action) {
        GdalException error = assertThrows(GdalException.class, action);
        assertTrue(error.getMessage().startsWith(prefix), error.getMessage());
    }
}
