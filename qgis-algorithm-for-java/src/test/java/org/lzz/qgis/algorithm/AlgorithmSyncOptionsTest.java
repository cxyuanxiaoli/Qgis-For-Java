package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlgorithmSyncOptionsTest {

    private static AlgorithmSummary descriptor(QgisAlgorithmServiceImpl service, String algorithmId) {
        return service.listAlgorithms().stream()
                .filter(algorithm -> algorithm.algorithmId().equals(algorithmId))
                .findFirst()
                .orElse(null);
    }

    private static List<FakeQgisRuntime.ListCall> allListCalls(Map<String, FakeQgisRuntime> runtimes) {
        List<FakeQgisRuntime.ListCall> calls = new ArrayList<>();
        for (FakeQgisRuntime runtime : runtimes.values()) {
            calls.addAll(runtime.listCalls);
        }
        return calls;
    }

    private static int totalHelpCalls(Map<String, FakeQgisRuntime> runtimes) {
        return runtimes.values().stream().mapToInt(r -> r.helpCalls.get()).sum();
    }

    private static int totalExecuteCalls(Map<String, FakeQgisRuntime> runtimes) {
        return runtimes.values().stream().mapToInt(r -> r.executeCalls.size()).sum();
    }

    private static void addHelpToAll(Map<String, FakeQgisRuntime> runtimes, RawAlgorithmHelp help) {
        for (FakeQgisRuntime runtime : runtimes.values()) {
            runtime.addHelp(help);
        }
    }

    private static Map<String, FakeQgisRuntime> runtimesWithExtension() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        runtimes.get("full").addAlgorithms(FakeQgisRuntime.entry("hotspot:local"));
        addHelpToAll(runtimes, new RawAlgorithmHelp("hotspot:local", "Local", "Hotspot", "Local hotspot",
                List.of(), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
        return runtimes;
    }

    @Test
    void incrementalRefreshOnlyUpdatesExtensionAlgorithms() {
        Map<String, FakeQgisRuntime> runtimes = runtimesWithExtension();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        assertEquals(Set.of("native-fast", "full"), descriptor(service, "native:buffer").availableRuntimes());
        assertEquals(Set.of("full"), descriptor(service, "hotspot:local").availableRuntimes());
        for (FakeQgisRuntime runtime : runtimes.values()) {
            runtime.listCalls.clear();
        }

        FakeQgisRuntime full = runtimes.get("full");
        full.algorithms.removeIf(entry -> entry.algorithmId().equals("native:buffer"));
        full.addAlgorithms(FakeQgisRuntime.entry("native:brandnew"));
        full.algorithms.removeIf(entry -> entry.algorithmId().equals("hotspot:local"));
        full.addAlgorithms(FakeQgisRuntime.entry("hotspot:new"));
        addHelpToAll(runtimes, new RawAlgorithmHelp("hotspot:new", "New", "Hotspot", "New hotspot",
                List.of(), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));

        service.refresh();

        assertEquals(Set.of("native-fast", "full"), descriptor(service, "native:buffer").availableRuntimes(),
                "built-in entries must stay untouched during incremental refresh");
        assertNull(descriptor(service, "native:brandnew"), "new built-in algorithms require refreshAll()");
        assertNull(descriptor(service, "hotspot:local"), "removed extension algorithms must disappear");
        assertEquals(Set.of("full"), descriptor(service, "hotspot:new").availableRuntimes());
        assertNotNull(descriptor(service, "hotspot:new"));

        assertFalse(allListCalls(runtimes).isEmpty());
        for (FakeQgisRuntime.ListCall call : allListCalls(runtimes)) {
            assertTrue(call.excludedProviders().containsAll(AlgorithmOptions.DEFAULT_BUILT_IN_PROVIDERS),
                    "extension refresh should exclude built-in providers, got " + call.excludedProviders());
            assertFalse(call.excludedProviders().contains("hotspot"));
        }

        service.refreshAll();
        assertEquals(Set.of("native-fast"), descriptor(service, "native:buffer").availableRuntimes());
        assertEquals(Set.of("full"), descriptor(service, "native:brandnew").availableRuntimes());
        assertEquals(Set.of("full"), descriptor(service, "hotspot:new").availableRuntimes());
        assertNull(descriptor(service, "hotspot:local"));
    }

    @Test
    void incrementalRefreshRetainsExtensionAlgorithmsOnFailedRuntimes() {
        Map<String, FakeQgisRuntime> runtimes = runtimesWithExtension();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);
        assertEquals(Set.of("full"), descriptor(service, "hotspot:local").availableRuntimes());

        runtimes.get("full").failing = true;
        service.refresh();

        AlgorithmSummary local = descriptor(service, "hotspot:local");
        assertNotNull(local, "extension algorithm from failed runtime must be retained");
        assertEquals(Set.of("full"), local.availableRuntimes());
        assertEquals(Set.of("native-fast", "full"), descriptor(service, "native:buffer").availableRuntimes());
    }

    @Test
    void excludedProvidersAreNotIncludedInFullOrIncrementalSync() {
        Map<String, FakeQgisRuntime> runtimes = runtimesWithExtension();
        AlgorithmOptions options = AlgorithmOptions.builder()
                .excludedProviders(Set.of("grass"))
                .build();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes, options);

        assertNull(descriptor(service, "grass:r.watershed"));
        assertNotNull(descriptor(service, "native:buffer"));
        assertEquals(options, service.options());

        for (FakeQgisRuntime.ListCall call : allListCalls(runtimes)) {
            assertTrue(call.excludedProviders().contains("grass"));
            assertFalse(call.excludedProviders().contains("native"));
        }

        for (FakeQgisRuntime runtime : runtimes.values()) {
            runtime.listCalls.clear();
        }
        service.refresh();
        for (FakeQgisRuntime.ListCall call : allListCalls(runtimes)) {
            assertTrue(call.excludedProviders().contains("grass"));
            assertTrue(call.excludedProviders().containsAll(AlgorithmOptions.DEFAULT_BUILT_IN_PROVIDERS));
        }
    }

    @Test
    void lazySyncDefersCatalogBuildUntilRefresh() {
        Map<String, FakeQgisRuntime> runtimes = runtimesWithExtension();
        AlgorithmOptions options = AlgorithmOptions.builder().lazySync(true).build();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes, options);

        assertTrue(service.listAlgorithms().isEmpty());
        assertTrue(allListCalls(runtimes).isEmpty(), "lazy sync must not list algorithms during construction");

        service.refresh();
        assertNotNull(descriptor(service, "native:buffer"));
        assertNotNull(descriptor(service, "hotspot:local"));
    }

    @Test
    void lazySyncExecuteFailsUntilCatalogIsBuilt() {
        Map<String, FakeQgisRuntime> runtimes = runtimesWithExtension();
        AlgorithmOptions options = AlgorithmOptions.builder().lazySync(true).build();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes, options);

        AlgorithmException error = assertThrows(AlgorithmException.class,
                () -> service.execute(new ExecutionRequest("native:buffer", "full", Map.of())));
        assertTrue(error.getMessage().startsWith("ALGORITHM_NOT_FOUND"), error.getMessage());
        assertEquals(0, totalExecuteCalls(runtimes));
        assertTrue(allListCalls(runtimes).isEmpty());
    }

    @Test
    void refreshMetadataClearsLoadedHelpLazily() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);
        Map<String, Object> params = Map.of("INPUT", "in.geojson", "OUTPUT", "out.gpkg");

        service.execute(new ExecutionRequest("native:buffer", "native-fast", params));
        assertEquals(1, totalHelpCalls(runtimes));
        AlgorithmDetails first = service.getAlgorithm("native-fast", "native:buffer");
        assertEquals(5, first.parameters().size());
        assertEquals(1, totalHelpCalls(runtimes), "cached details are reused");

        service.refreshMetadata();
        assertEquals(Set.of("native-fast", "full"), descriptor(service, "native:buffer").availableRuntimes(),
                "refreshing metadata must keep summaries and availability");

        AlgorithmDetails reloaded = service.getAlgorithm("native-fast", "native:buffer");
        assertEquals(5, reloaded.parameters().size());
        assertEquals(2, totalHelpCalls(runtimes), "details are reloaded after refreshMetadata()");

        service.execute(new ExecutionRequest("native:buffer", "native-fast", params));
        assertEquals(2, totalHelpCalls(runtimes), "reloaded details are cached again");
    }

    @Test
    void optionsValidateSyncParallelismAndDefaults() {
        assertThrows(IllegalArgumentException.class,
                () -> AlgorithmOptions.builder().syncParallelism(0).build());
        AlgorithmOptions defaults = AlgorithmOptions.defaults();
        assertTrue(defaults.excludedProviders().isEmpty());
        assertTrue(defaults.builtInProviders().contains("native"));
        assertTrue(defaults.builtInProviders().contains("gdal"));
        assertFalse(defaults.builtInProviders().contains("hotspotanalysis"));
        assertFalse(defaults.lazySync());
        assertEquals(2, defaults.syncParallelism());

        AlgorithmOptions custom = AlgorithmOptions.builder()
                .syncParallelism(4)
                .builtInProviders(Set.of("native"))
                .lazySync(true)
                .build();
        assertEquals(4, custom.syncParallelism());
        assertEquals(Set.of("native"), custom.builtInProviders());
        assertTrue(custom.lazySync());
    }
}
