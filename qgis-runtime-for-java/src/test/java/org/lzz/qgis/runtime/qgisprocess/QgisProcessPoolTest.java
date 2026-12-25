package org.lzz.qgis.runtime.qgisprocess;

import org.lzz.qgis.runtime.StubScripts;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QgisProcessPoolTest {

    @TempDir
    Path tempDir;

    @Test
    void runsThroughLaunchContextAndRejectsAfterClose() throws IOException {
        Path stub = StubScripts.write(tempDir, "qgis-pool",
                "@echo off\necho {}\n",
                "#!/bin/sh\necho '{}'\n");
        QgisProcessLaunch launch = QgisProcessEnvironment.discover(stub);
        QgisProcessProfile profile = QgisProcessProfile.builder("pool")
                .poolSize(1)
                .timeout(Duration.ofSeconds(10))
                .build();
        QgisProcessPool pool = new QgisProcessPool(profile, launch, new ProcessRunner());

        ProcessOutcome outcome = pool.run(List.of("list", "--json"), null);
        assertTrue(outcome.succeeded());
        assertEquals(0, outcome.exitCode());
        assertFalse(outcome.timedOut());

        pool.close();
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> pool.run(List.of("list", "--json"), null));
        assertTrue(error.getMessage().startsWith("RUNTIME_CLOSED"), error.getMessage());
    }

    @Test
    void failsToSpawnMissingExecutable() throws IOException {
        Path stub = StubScripts.write(tempDir, "qgis-pool", "@echo off\necho {}\n", "#!/bin/sh\necho '{}'\n");
        QgisProcessLaunch launch = QgisProcessEnvironment.discover(stub);
        QgisProcessProfile profile = QgisProcessProfile.builder("pool").poolSize(1).timeout(Duration.ofSeconds(5)).build();
        // Simulate a missing executable by deleting the stub after discovery.
        java.nio.file.Files.delete(stub);
        QgisProcessPool pool = new QgisProcessPool(profile, launch, new ProcessRunner());
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> pool.run(List.of("list", "--json"), null));
        assertTrue(error.getMessage().startsWith("SPAWN_FAILED"), error.getMessage());
    }

    @Test
    void queueTimeoutRejectsWhenProfileSlotIsBusy() throws Exception {
        Path marker = tempDir.resolve("started.txt");
        Path stub = StubScripts.write(tempDir, "qgis-slow",
                "@echo off\necho started > \"" + marker.toAbsolutePath() + "\"\r\nping -n 5 127.0.0.1 > nul\r\n",
                "#!/bin/sh\necho started > '" + marker.toAbsolutePath() + "'\nsleep 4\n");
        QgisProcessLaunch launch = QgisProcessEnvironment.discover(stub);
        QgisProcessProfile profile = QgisProcessProfile.builder("busy")
                .poolSize(1)
                .timeout(Duration.ofSeconds(10))
                .build();
        QgisProcessPool pool = new QgisProcessPool(profile, launch, new ProcessRunner(),
                Duration.ofMillis(150), Set.of(), null);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<ProcessOutcome> slow = executor.submit(() -> pool.run(List.of("list", "--json"), null));
            waitForFile(marker);
            ExecutionException error = assertThrows(ExecutionException.class,
                    () -> pool.run(List.of("list", "--json"), null));
            assertTrue(error.getMessage().startsWith("QUEUE_TIMEOUT"), error.getMessage());
            assertTrue(error.getMessage().contains("busy"), error.getMessage());
            slow.cancel(true);
        } finally {
            pool.close();
            executor.shutdownNow();
        }
    }

    private static void waitForFile(Path file) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!Files.exists(file)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("stub process did not start in time");
            }
            Thread.sleep(25);
        }
    }

    @Test
    void closeGraceWaitsForInFlightRequest() throws Exception {
        Path marker = tempDir.resolve("started-grace.txt");
        Path stub = StubScripts.write(tempDir, "qgis-grace",
                "@echo off\necho started > \"" + marker.toAbsolutePath() + "\"\r\nping -n 2 127.0.0.1 > nul\r\n",
                "#!/bin/sh\necho started > '" + marker.toAbsolutePath() + "'\nsleep 1\n");
        QgisProcessLaunch launch = QgisProcessEnvironment.discover(stub);
        QgisProcessProfile profile = QgisProcessProfile.builder("grace")
                .poolSize(1)
                .timeout(Duration.ofSeconds(10))
                .build();
        QgisProcessPool pool = new QgisProcessPool(profile, launch, new ProcessRunner(),
                null, Set.of(), Duration.ofSeconds(5));
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<ProcessOutcome> slow = executor.submit(() -> pool.run(List.of("list", "--json"), null));
            waitForFile(marker);
            pool.close();
            assertTrue(slow.isDone(), "close() should wait for the in-flight process within closeGrace");
            assertTrue(slow.get().succeeded());
        } finally {
            pool.close();
            executor.shutdownNow();
        }
    }
}
