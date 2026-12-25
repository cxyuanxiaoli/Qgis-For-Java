package org.lzz.qgis.algorithm;

import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogExecutionTest {

    private static Map<String, Object> bufferParams() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("INPUT", "in.geojson");
        params.put("OUTPUT", "out.gpkg");
        return params;
    }

    private static AlgorithmSummary summary(QgisAlgorithmServiceImpl service, String algorithmId) {
        return service.listAlgorithms().stream()
                .filter(a -> a.algorithmId().equals(algorithmId))
                .findFirst()
                .orElseThrow();
    }

    private static int totalHelpCalls(Map<String, FakeQgisRuntime> runtimes) {
        return runtimes.values().stream().mapToInt(r -> r.helpCalls.get()).sum();
    }

    private static int totalExecuteCalls(Map<String, FakeQgisRuntime> runtimes) {
        return runtimes.values().stream().mapToInt(r -> r.executeCalls.size()).sum();
    }

    @Test
    void catalogSyncBuildsAvailabilityMatrixAndLoadsHelpLazilyOnDemand() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        assertEquals(5, service.listAlgorithms().size());
        assertEquals(Set.of("native-fast", "full"), summary(service, "native:buffer").availableRuntimes());
        assertEquals(Set.of("gdal-only"), summary(service, "gdal:translate").availableRuntimes());
        assertEquals(Set.of("full", "hydrology"), summary(service, "grass:r.watershed").availableRuntimes());
        assertEquals(0, totalHelpCalls(runtimes), "listing summaries must not load help metadata");

        AlgorithmSummary bufferSummary = summary(service, "native:buffer");
        assertEquals("Buffer", bufferSummary.name());
        assertEquals(List.of("buffer", "distance"), bufferSummary.tags());
        assertEquals("https://docs.example/native:buffer", bufferSummary.helpUrl());
        assertTrue(bufferSummary.canCancel());
        assertFalse(bufferSummary.hasKnownIssues());
        assertTrue(bufferSummary.requiresMatchingCrs());

        service.execute(new ExecutionRequest("native:buffer", "native-fast", bufferParams()));
        assertEquals(1, totalHelpCalls(runtimes));

        // Default details runtime is the lexicographically first available runtime ("full").
        AlgorithmDetails buffer = service.getAlgorithm("native:buffer");
        assertEquals(2, totalHelpCalls(runtimes));
        assertEquals(1, runtimes.get("full").helpCalls.get(), "default runtime is the first sorted runtime id");
        assertEquals("native:buffer", buffer.algorithmId());
        assertEquals("Buffer", buffer.name());
        assertEquals(Set.of("native-fast", "full"), buffer.availableRuntimes());
        assertEquals(5, buffer.parameters().size());
        Map<String, ParameterDescriptor> byName = new LinkedHashMap<>();
        buffer.parameters().forEach(p -> byName.put(p.name(), p));
        assertTrue(byName.get("INPUT").required());
        assertEquals("Vector Features", byName.get("INPUT").typeName());
        assertEquals("A vector feature parameter.", byName.get("INPUT").typeDescription());
        assertFalse(byName.get("DISTANCE").required(), "parameter with a default value is not required");
        assertEquals(List.of("Round", "Flat", "Square"), byName.get("END_CAP_STYLE").enumValues());
        assertTrue(byName.get("OUTPUT").destination());
        assertEquals(1, buffer.outputs().size());

        assertEquals(List.of("regenerates_primary_key_in_some_scenarios"), buffer.documentationFlags());
        assertEquals("native", buffer.providerDetails().providerId());
        assertEquals("QGIS (native c++)", buffer.providerDetails().longName());
        assertEquals("tif", buffer.providerDetails().defaultRasterFileExtension());
        assertEquals("gpkg", buffer.providerDetails().defaultVectorFileExtension());
        assertEquals(List.of("gpkg", "geojson"), buffer.providerDetails().supportedOutputVectorExtensions());
        assertEquals(List.of("gpkg", "csv"), buffer.providerDetails().supportedOutputTableExtensions());
        assertTrue(buffer.providerDetails().supportsNonFileBasedOutput());
        assertEquals("3.44.15-Solothurn", buffer.versions().qgisVersion());
        assertEquals("3.13.3", buffer.versions().gdalVersion());
        assertEquals("9.8.1", buffer.versions().projVersion());

        // Each runtime loads its own help metadata once, then reuses the cached details.
        service.execute(new ExecutionRequest("native:buffer", "full", bufferParams()));
        service.getAlgorithm("native-fast", "native:buffer");
        service.getAlgorithm("full", "native:buffer");
        assertEquals(2, totalHelpCalls(runtimes));
    }

    @Test
    void executesOnlyOnTheExplicitlyRequestedRuntime() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        service.execute(new ExecutionRequest("native:buffer", "full", bufferParams()));
        service.execute(new ExecutionRequest("grass:r.watershed", "hydrology", Map.of()));
        service.execute(new ExecutionRequest("gdal:translate", "gdal-only", Map.of()));
        service.execute(new ExecutionRequest("native:buffer", "native-fast", bufferParams()));

        assertEquals(4, totalExecuteCalls(runtimes));
        assertEquals(1, runtimes.get("full").executeCalls.size());
        assertEquals(1, runtimes.get("hydrology").executeCalls.size());
        assertEquals(1, runtimes.get("gdal-only").executeCalls.size());
        assertEquals(1, runtimes.get("native-fast").executeCalls.size());
    }

    @Test
    void rejectsUnavailableRuntimesUnknownRuntimesAndUnknownAlgorithms() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        AlgorithmException unavailable = assertThrows(AlgorithmException.class,
                () -> service.execute(new ExecutionRequest("native:buffer", "gdal-only", bufferParams())));
        assertTrue(unavailable.getMessage().startsWith("ALGORITHM_NOT_AVAILABLE"), unavailable.getMessage());
        assertTrue(unavailable.getMessage().contains("native-fast"), unavailable.getMessage());

        AlgorithmException grassOnNative = assertThrows(AlgorithmException.class,
                () -> service.execute(new ExecutionRequest("grass:r.watershed", "native-fast", Map.of())));
        assertTrue(grassOnNative.getMessage().startsWith("ALGORITHM_NOT_AVAILABLE"), grassOnNative.getMessage());

        AlgorithmException unknownRuntime = assertThrows(AlgorithmException.class,
                () -> service.execute(new ExecutionRequest("native:buffer", "missing-runtime", bufferParams())));
        assertTrue(unknownRuntime.getMessage().startsWith("RUNTIME_NOT_FOUND"), unknownRuntime.getMessage());
        assertTrue(unknownRuntime.getMessage().contains("native-fast"), unknownRuntime.getMessage());

        AlgorithmException unknownAlgorithm = assertThrows(AlgorithmException.class,
                () -> service.execute(new ExecutionRequest("missing:algorithm", "native-fast", Map.of())));
        assertTrue(unknownAlgorithm.getMessage().startsWith("ALGORITHM_NOT_FOUND"), unknownAlgorithm.getMessage());

        assertEquals(0, totalExecuteCalls(runtimes));
        assertEquals(0, totalHelpCalls(runtimes));
    }
}
