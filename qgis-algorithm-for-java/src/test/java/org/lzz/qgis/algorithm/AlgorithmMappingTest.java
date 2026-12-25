package org.lzz.qgis.algorithm;

import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlgorithmMappingTest {

    private static int totalHelpCalls(Map<String, FakeQgisRuntime> runtimes) {
        return runtimes.values().stream().mapToInt(r -> r.helpCalls.get()).sum();
    }

    @Test
    void listAlgorithmsMapperMapsSummariesWithoutLoadingHelp() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        List<String> nativeAlgorithms = service.listAlgorithms(
                summary -> "native".equals(summary.provider()) ? summary.algorithmId() : null);

        assertEquals(List.of("native:buffer", "native:centroids"), nativeAlgorithms);
        assertEquals(0, totalHelpCalls(runtimes), "summary mapping must not load help metadata");
        assertThrows(UnsupportedOperationException.class, () -> nativeAlgorithms.add("x"));
        assertThrows(NullPointerException.class, () -> service.listAlgorithms(null));
    }

    @Test
    void summaryCarriesExtendedIndexFields() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        AlgorithmSummary buffer = service.listAlgorithms().stream()
                .filter(summary -> summary.algorithmId().equals("native:buffer"))
                .findFirst()
                .orElseThrow();

        assertEquals("https://docs.example/native:buffer", buffer.helpUrl());
        assertTrue(buffer.canCancel());
        assertFalse(buffer.hasKnownIssues());
        assertTrue(buffer.requiresMatchingCrs());
        assertEquals(Set.of("native-fast", "full"), buffer.availableRuntimes());
    }

    @Test
    void getAlgorithmMapperLoadsDetailsAndCachesPerRuntime() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        String mapped = service.getAlgorithm("native:buffer", details ->
                details.name() + "|" + details.helpUrl() + "|" + details.parameters().size()
                        + "|" + details.documentationFlags()
                        + "|" + details.providerDetails().providerId()
                        + "|" + details.providerDetails().defaultVectorFileExtension()
                        + "|" + details.versions().qgisVersion()
                        + "|" + details.parameters().get(0).typeName());
        assertEquals("Buffer|https://docs.example/native:buffer|5|[regenerates_primary_key_in_some_scenarios]"
                + "|native|gpkg|3.44.15-Solothurn|Vector Features", mapped);
        assertEquals(1, runtimes.get("full").helpCalls.get(), "default runtime is the first sorted runtime id");
        assertEquals(0, runtimes.get("native-fast").helpCalls.get());

        Integer parameterCount = service.getAlgorithm("native:buffer", details -> details.parameters().size());
        assertEquals(5, parameterCount);
        assertEquals(1, runtimes.get("full").helpCalls.get(), "cached details are reused");

        AlgorithmDetails fastDetails = service.getAlgorithm("native-fast", "native:buffer");
        assertEquals("Buffer", fastDetails.name());
        assertEquals(Set.of("native-fast", "full"), fastDetails.availableRuntimes());
        assertEquals(1, runtimes.get("native-fast").helpCalls.get(), "explicit runtime loads its own details");
    }

    @Test
    void getAlgorithmRejectsUnknownAndUnavailableTargets() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        AlgorithmException unknownAlgorithm = assertThrows(AlgorithmException.class,
                () -> service.getAlgorithm("missing:algorithm"));
        assertTrue(unknownAlgorithm.getMessage().startsWith("ALGORITHM_NOT_FOUND"), unknownAlgorithm.getMessage());

        AlgorithmException blankAlgorithm = assertThrows(AlgorithmException.class, () -> service.getAlgorithm(" "));
        assertTrue(blankAlgorithm.getMessage().startsWith("ALGORITHM_NOT_FOUND"), blankAlgorithm.getMessage());

        AlgorithmException unknownRuntime = assertThrows(AlgorithmException.class,
                () -> service.getAlgorithm("missing-runtime", "native:buffer"));
        assertTrue(unknownRuntime.getMessage().startsWith("RUNTIME_NOT_FOUND"), unknownRuntime.getMessage());

        AlgorithmException unavailable = assertThrows(AlgorithmException.class,
                () -> service.getAlgorithm("gdal-only", "native:buffer"));
        assertTrue(unavailable.getMessage().startsWith("ALGORITHM_NOT_AVAILABLE"), unavailable.getMessage());

        AlgorithmException mapperUnavailable = assertThrows(AlgorithmException.class,
                () -> service.getAlgorithm("gdal-only", "native:buffer", details -> details.name()));
        assertTrue(mapperUnavailable.getMessage().startsWith("ALGORITHM_NOT_AVAILABLE"),
                mapperUnavailable.getMessage());

        assertEquals(0, totalHelpCalls(runtimes), "failed lookups must not load help metadata");
    }

    @Test
    void mapperReturningNullIsAllowed() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        assertNull(service.getAlgorithm("native:buffer", details -> null));
        assertTrue(service.listAlgorithms(summary -> null).isEmpty());
    }

    @Test
    void refreshMetadataForcesDetailsReload() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtimes);

        assertEquals(Integer.valueOf(5), service.getAlgorithm("native:buffer", details -> details.parameters().size()));
        assertEquals(1, runtimes.get("full").helpCalls.get());

        service.refreshMetadata();
        assertEquals(Integer.valueOf(5), service.getAlgorithm("native:buffer", details -> details.parameters().size()));
        assertEquals(2, runtimes.get("full").helpCalls.get(), "details reload after refreshMetadata()");
    }
}
