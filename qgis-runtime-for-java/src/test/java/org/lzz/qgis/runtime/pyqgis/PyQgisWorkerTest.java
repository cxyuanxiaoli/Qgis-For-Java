package org.lzz.qgis.runtime.pyqgis;

import org.lzz.qgis.runtime.api.ExecutionException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class PyQgisWorkerTest {

    private static PyQgisWorker worker(Duration requestTimeout, String... args) throws Exception {
        return new PyQgisWorker(FakeWorkerSupport.command(args), Map.of(), requestTimeout, Duration.ofSeconds(10))
                .start();
    }

    private static Supplier<PyQgisWorker> workerFactory(Duration requestTimeout) {
        return () -> {
            try {
                return new PyQgisWorker(FakeWorkerSupport.command(), Map.of(), requestTimeout, Duration.ofSeconds(10));
            } catch (Exception e) {
                throw new ExecutionException("SPAWN_FAILED: " + e.getMessage(), e);
            }
        };
    }

    private static Map<String, Object> executeFields(String algorithmId) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("algorithmId", algorithmId);
        fields.put("parameters", Map.of());
        return fields;
    }

    private static void awaitCondition(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        fail(message);
    }

    @Test
    void startsHandshakesAndExecutes() throws Exception {
        try (PyQgisWorker worker = worker(Duration.ofSeconds(5))) {
            assertTrue(worker.isAlive());

            Map<String, Object> providers = worker.request("providers", Map.of());
            assertEquals(2, ((List<?>) providers.get("providers")).size());

            Map<String, Object> list = worker.request("list", Map.of());
            assertEquals(2, ((List<?>) list.get("algorithms")).size());

            Map<String, Object> filtered = worker.request("list", Map.of("excludedProviders", List.of("other")));
            List<?> filteredAlgorithms = (List<?>) filtered.get("algorithms");
            assertEquals(1, filteredAlgorithms.size());
            assertEquals("fake", ((Map<?, ?>) filteredAlgorithms.get(0)).get("provider"));

            Map<String, Object> execution = worker.request("execute", executeFields("fake:algo"));
            assertEquals(Boolean.TRUE, execution.get("success"));
            assertEquals(Map.of("OUTPUT", "fake.out"), execution.get("outputs"));
        }
    }

    @Test
    void workerErrorLeavesWorkerAlive() throws Exception {
        try (PyQgisWorker worker = worker(Duration.ofSeconds(5))) {
            ExecutionException error = assertThrows(ExecutionException.class,
                    () -> worker.request("execute", executeFields("missing:algorithm")));
            assertTrue(error.getMessage().startsWith("ALGORITHM_NOT_FOUND"), error.getMessage());
            assertTrue(worker.isAlive());
            assertEquals(Boolean.TRUE, worker.request("ping", Map.of()).get("pong"));
        }
    }

    @Test
    void timeoutKillsWorkerAndRejectsFurtherRequests() throws Exception {
        PyQgisWorker worker = worker(Duration.ofMillis(300));
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> worker.request("execute", executeFields("fake:slow:3000")));
        assertTrue(error.getMessage().startsWith("EXEC_TIMEOUT"), error.getMessage());
        assertFalse(worker.isAlive());

        ExecutionException afterTimeout = assertThrows(ExecutionException.class,
                () -> worker.request("ping", Map.of()));
        assertTrue(afterTimeout.getMessage().startsWith("WORKER_CRASHED"), afterTimeout.getMessage());
    }

    @Test
    void crashIsDetectedAsTransportFailure() throws Exception {
        PyQgisWorker worker = worker(Duration.ofSeconds(5));
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> worker.request("execute", executeFields("fake:crash")));
        assertTrue(error.getMessage().startsWith("WORKER_CRASHED"), error.getMessage());
        assertFalse(worker.isAlive());
    }

    @Test
    void fatalStartupFrameFailsStart() throws Exception {
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> worker(Duration.ofSeconds(5), "--fail-startup"));
        assertTrue(error.getMessage().startsWith("WORKER_INIT_FAILED"), error.getMessage());
    }

    @Test
    void unsupportedProtocolVersionFailsStart() throws Exception {
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> worker(Duration.ofSeconds(5), "--protocol=2"));
        assertTrue(error.getMessage().startsWith("PROTOCOL_ERROR"), error.getMessage());
        assertTrue(error.getMessage().contains("protocol"), error.getMessage());
    }

    @Test
    void interruptingRequestTerminatesWorkerAndClearsPendingFrames() throws Exception {
        PyQgisWorker worker = worker(Duration.ofSeconds(10));
        try {
            Thread caller = new Thread(() -> worker.request("execute", executeFields("fake:slow:3000")));
            caller.start();
            Thread.sleep(200);
            caller.interrupt();
            caller.join(5000);
            assertFalse(caller.isAlive(), "interrupted request thread should return");
            assertFalse(worker.isAlive(), "worker must be terminated after an interrupted request");
            ExecutionException afterInterrupt = assertThrows(ExecutionException.class,
                    () -> worker.request("ping", Map.of()));
            assertTrue(afterInterrupt.getMessage().startsWith("WORKER_CRASHED"), afterInterrupt.getMessage());
        } finally {
            worker.close();
        }
    }

    @Test
    void closedPoolRejectsNewRequests() throws Exception {
        PyQgisPool pool = new PyQgisPool(1, workerFactory(Duration.ofSeconds(5)));
        assertEquals(Boolean.TRUE, pool.request("ping", Map.of()).get("pong"));
        pool.close();
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> pool.request("ping", Map.of()));
        assertTrue(error.getMessage().startsWith("RUNTIME_CLOSED"), error.getMessage());
    }

    @Test
    void poolReplacesWorkerAfterTimeoutAndCrash() throws Exception {
        try (PyQgisPool pool = new PyQgisPool(1, workerFactory(Duration.ofMillis(300)))) {
            ExecutionException timeout = assertThrows(ExecutionException.class,
                    () -> pool.request("execute", executeFields("fake:slow:3000")));
            assertTrue(timeout.getMessage().startsWith("EXEC_TIMEOUT"), timeout.getMessage());

            Map<String, Object> afterTimeout = pool.request("ping", Map.of());
            assertEquals(Boolean.TRUE, afterTimeout.get("pong"));

            ExecutionException crash = assertThrows(ExecutionException.class,
                    () -> pool.request("execute", executeFields("fake:crash")));
            assertTrue(crash.getMessage().startsWith("WORKER_CRASHED"), crash.getMessage());

            Map<String, Object> afterCrash = pool.request("execute", executeFields("fake:algo"));
            assertEquals(Boolean.TRUE, afterCrash.get("success"));
        }
    }

    @Test
    void poolSerializesRequestsBeyondPoolSize() throws Exception {
        try (PyQgisPool pool = new PyQgisPool(1, workerFactory(Duration.ofSeconds(5)))) {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                long start = System.nanoTime();
                List<Future<Map<String, Object>>> futures = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    futures.add(executor.submit(() -> pool.request("execute", executeFields("fake:slow:400"))));
                }
                for (Future<Map<String, Object>> future : futures) {
                    assertEquals(Boolean.TRUE, future.get().get("success"));
                }
                long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                assertTrue(elapsedMs >= 700, "requests must be serialized, elapsed=" + elapsedMs + " ms");
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void poolQueueTimeoutRejectsWhenWorkerBusy() throws Exception {
        try (PyQgisPool timedPool = new PyQgisPool(1, workerFactory(Duration.ofSeconds(5)),
                Duration.ofMillis(150), null)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<Map<String, Object>> slow = executor.submit(
                        () -> timedPool.request("execute", executeFields("fake:slow:3000")));
                awaitCondition(() -> timedPool.availablePermits() == 0 && timedPool.activeCount() == 1,
                        "slow request should be holding the only worker slot");
                ExecutionException error = assertThrows(ExecutionException.class,
                        () -> timedPool.request("ping", Map.of()));
                assertTrue(error.getMessage().startsWith("QUEUE_TIMEOUT"), error.getMessage());
                slow.cancel(true);
            } finally {
                executor.shutdownNow();
            }
        }

    }

    @Test
    void poolCloseGraceWaitsForInFlightRequest() throws Exception {
        PyQgisPool pool = new PyQgisPool(1, workerFactory(Duration.ofSeconds(5)),
                null, Duration.ofSeconds(5));
        // Start the worker before submitting the in-flight request so close() exercises grace, not startup.
        pool.request("ping", Map.of());
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Map<String, Object>> slow = executor.submit(
                    () -> pool.request("execute", executeFields("fake:slow:600")));
            awaitCondition(() -> pool.activeCount() == 1, "in-flight request should be active before close()");
            pool.close();
            assertEquals(Boolean.TRUE, slow.get(5, TimeUnit.SECONDS).get("success"),
                    "close() should wait for the in-flight worker request within closeGrace");
        } finally {
            executor.shutdownNow();
            pool.close();
        }
    }
}
