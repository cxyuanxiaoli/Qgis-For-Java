package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.descriptor.StandardParameterType;
import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.ExecutionResult;
import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlgorithmConcurrencyTest {

    private static AlgorithmSummary summary(QgisAlgorithmServiceImpl service, String algorithmId) {
        return service.listAlgorithms().stream()
                .filter(algorithm -> algorithm.algorithmId().equals(algorithmId))
                .findFirst()
                .orElse(null);
    }

    private static int totalHelpCalls(Map<String, FakeQgisRuntime> runtimes) {
        return runtimes.values().stream().mapToInt(r -> r.helpCalls.get()).sum();
    }

    private static int totalExecuteCalls(Map<String, FakeQgisRuntime> runtimes) {
        return runtimes.values().stream().mapToInt(r -> r.executeCalls.size()).sum();
    }

    @Test
    void partialSyncFailureRetainsPreviousEntriesAndAvailability() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        assertEquals(Set.of("full", "hydrology"), summary(service, "grass:r.watershed").availableRuntimes());
        assertEquals(Set.of("gdal-only"), summary(service, "gdal:translate").availableRuntimes());

        runtimes.get("gdal-only").failing = true;
        runtimes.get("hydrology").failing = true;
        runtimes.get("full").addAlgorithms(FakeQgisRuntime.entry("ext:new"));
        for (FakeQgisRuntime runtime : runtimes.values()) {
            runtime.addHelp(new RawAlgorithmHelp("ext:new", "New", "Test", "New", List.of(), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
        }
        service.refresh();

        AlgorithmSummary translate = summary(service, "gdal:translate");
        assertNotNull(translate, "algorithm unique to a failed runtime must be retained");
        assertEquals(Set.of("gdal-only"), translate.availableRuntimes());

        AlgorithmSummary watershed = summary(service, "grass:r.watershed");
        assertEquals(Set.of("full", "hydrology"), watershed.availableRuntimes(),
                "successfully synced runtime plus retained failed runtime availability");

        AlgorithmSummary added = summary(service, "ext:new");
        assertNotNull(added, "algorithms from successfully synced runtimes must still be added");
        assertEquals(Set.of("full"), added.availableRuntimes());
    }

    @Test
    void refreshDuringMetadataLoadPreservesBothDetailsAndNewCatalogEntries() throws Exception {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime nativeFast = runtimes.get("native-fast");
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);
        nativeFast.helpStarted = new CountDownLatch(1);
        nativeFast.helpRelease = new CountDownLatch(1);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<ExecutionResult> execution = executor.submit(() -> service.execute(
                    new ExecutionRequest("native:centroids", "native-fast", Map.of("INPUT", "in.geojson"))));
            assertTrue(nativeFast.helpStarted.await(5, TimeUnit.SECONDS), "help call should start");
            assertFalse(execution.isDone());

            runtimes.get("full").addAlgorithms(FakeQgisRuntime.entry("ext:new"));
            for (FakeQgisRuntime runtime : runtimes.values()) {
                runtime.addHelp(new RawAlgorithmHelp("ext:new", "New", "Test", "New", List.of(), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
            }
            service.refresh();
            assertNotNull(summary(service, "ext:new"));
            assertTrue(service.listAlgorithms().stream()
                    .anyMatch(algorithm -> algorithm.algorithmId().equals("ext:new")));

            nativeFast.helpRelease.countDown();
            ExecutionResult result = execution.get(10, TimeUnit.SECONDS);
            assertTrue(result.success());

            // Details loaded during the concurrent refresh stay cached and are not lost.
            AlgorithmDetails centroids = service.getAlgorithm("native-fast", "native:centroids");
            assertEquals(Set.of("native-fast", "full"), centroids.availableRuntimes());
            assertTrue(centroids.parameters().stream().anyMatch(parameter ->
                    parameter.name().equals("INPUT")
                            && parameter.parameterType() == StandardParameterType.SOURCE));
            assertNotNull(summary(service, "ext:new"),
                    "a catalog refresh during metadata loading must not drop newly added algorithms");
            assertEquals(1, totalHelpCalls(runtimes));
        } finally {
            nativeFast.helpRelease.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentExecutionsOfSameAlgorithmLoadHelpOnlyOnce() throws Exception {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime nativeFast = runtimes.get("native-fast");
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);
        nativeFast.helpStarted = new CountDownLatch(1);
        nativeFast.helpRelease = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<ExecutionResult> first = executor.submit(() -> service.execute(
                    new ExecutionRequest("native:centroids", "native-fast", Map.of("INPUT", "in1.geojson"))));
            assertTrue(nativeFast.helpStarted.await(5, TimeUnit.SECONDS), "first help call should start");

            Future<ExecutionResult> second = executor.submit(() -> service.execute(
                    new ExecutionRequest("native:centroids", "native-fast", Map.of("INPUT", "in2.geojson"))));
            Thread.sleep(250);
            assertEquals(1, nativeFast.helpCalls.get(), "single-flight is scoped per (runtimeId, algorithmId)");
            assertFalse(second.isDone());

            nativeFast.helpRelease.countDown();
            assertTrue(first.get(10, TimeUnit.SECONDS).success());
            assertTrue(second.get(10, TimeUnit.SECONDS).success());
            assertEquals(1, nativeFast.helpCalls.get(), "same runtime and algorithm loads help only once");
            assertEquals(2, totalExecuteCalls(runtimes));

            AlgorithmDetails centroids = service.getAlgorithm("native-fast", "native:centroids");
            ParameterDescriptor input = centroids.parameters().stream()
                    .filter(parameter -> parameter.name().equals("INPUT"))
                    .findFirst()
                    .orElseThrow();
            assertTrue(input.required());
        } finally {
            nativeFast.helpRelease.countDown();
            executor.shutdownNow();
        }
    }
}
