package org.lzz.qgis.runtime;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.lzz.qgis.runtime.api.PluginManagementRuntime;
import org.lzz.qgis.runtime.api.QgisRuntime;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessProfile;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntimeProperties;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntime;
import org.lzz.qgis.runtime.pyqgis.PyQgisProfile;
import org.lzz.qgis.runtime.pyqgis.PyQgisRuntime;
import org.lzz.qgis.runtime.pyqgis.PyQgisRuntimeProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * End-to-end test of the embedded PyQGIS worker backend against a real QGIS installation.
 * Disabled unless QGIS_IT=true is set (except the exploratory {@code test()} helper).
 */
class PyQgisRuntimeIT {

    @TempDir
    Path tempDir;

    @Test
    void workerRuntimeMatchesQgisProcessAndExecutesAlgorithms() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv("QGIS_IT")),
                "set QGIS_IT=true to run the real QGIS integration test");

        QgisProcessRuntimeProperties processProperties = QgisProcessRuntimeProperties.builder()
                .profile(QgisProcessProfile.fullBuilder().build())
                .build();
        PyQgisRuntimeProperties workerProperties = PyQgisRuntimeProperties.builder()
                .profile(new PyQgisProfile("full", "worker full", 2, Duration.ofSeconds(120)))
                .build();

        try (QgisRuntime processRuntime = new QgisProcessRuntime(processProperties);
             PyQgisRuntime workerRuntime = new PyQgisRuntime(workerProperties)) {

            List<RawAlgorithmEntry> processAlgorithms = processRuntime.listAlgorithms();
            List<RawAlgorithmEntry> workerAlgorithms = workerRuntime.listAlgorithms();
            assertTrue(workerAlgorithms.size() > 100, "expected a full catalog, got " + workerAlgorithms.size());
            assertEquals(processAlgorithms.size(), workerAlgorithms.size());

            Map<String, RawAlgorithmEntry> processById = new LinkedHashMap<>();
            processAlgorithms.forEach(entry -> processById.put(entry.algorithmId(), entry));
            Map<String, RawAlgorithmEntry> workerById = new LinkedHashMap<>();
            workerAlgorithms.forEach(entry -> workerById.put(entry.algorithmId(), entry));
            assertEquals(processById.keySet(), workerById.keySet());
            for (String algorithmId : processById.keySet()) {
                assertEquals(processById.get(algorithmId), workerById.get(algorithmId), algorithmId);
            }

            List<RawProviderEntry> processProviders = processRuntime.listProviders();
            List<RawProviderEntry> workerProviders = workerRuntime.listProviders();
            assertFalse(processProviders.isEmpty());
            Map<String, RawProviderEntry> workerProvidersById = new LinkedHashMap<>();
            workerProviders.forEach(provider -> workerProvidersById.put(provider.providerId(), provider));
            for (RawProviderEntry expected : processProviders) {
                RawProviderEntry actual = workerProvidersById.get(expected.providerId());
                assertNotNull(actual, "worker is missing provider " + expected.providerId());
                assertEquals(expected.name(), actual.name(), expected.providerId());
                assertEquals(expected.longName(), actual.longName(), expected.providerId());
                // QGIS 3.44 exposes provider version only through qgis_process; PyQGIS has no API for it.
                assertTrue(actual.version() == null || expected.version().equals(actual.version()), expected.providerId());
                assertEquals(expected.algorithmCount(), actual.algorithmCount(), expected.providerId());
                assertTrue(actual.active(), expected.providerId());
                assertEquals(expected.canBeActivated(), actual.canBeActivated(), expected.providerId());
                assertEquals(expected.defaultRasterFileExtension(), actual.defaultRasterFileExtension(), expected.providerId());
                assertEquals(expected.defaultVectorFileExtension(), actual.defaultVectorFileExtension(), expected.providerId());
                assertEquals(expected.supportedOutputRasterExtensions(), actual.supportedOutputRasterExtensions(), expected.providerId());
                assertEquals(expected.supportedOutputVectorExtensions(), actual.supportedOutputVectorExtensions(), expected.providerId());
                assertEquals(expected.supportedOutputTableExtensions(), actual.supportedOutputTableExtensions(), expected.providerId());
                assertEquals(expected.supportsNonFileBasedOutput(), actual.supportsNonFileBasedOutput(), expected.providerId());
            }
            Set<String> processProviderIds = new java.util.HashSet<>();
            processProviders.forEach(provider -> processProviderIds.add(provider.providerId()));
            for (RawProviderEntry extra : workerProviders) {
                assertTrue(processProviderIds.contains(extra.providerId()) || "project".equals(extra.providerId()),
                        "unexpected extra worker provider: " + extra.providerId());
            }

            Set<String> excludedProviders = Set.of("grass", "qgis", "hotspotanalysis");
            List<RawAlgorithmEntry> processFiltered = processRuntime.listAlgorithms( excludedProviders);
            List<RawAlgorithmEntry> workerFiltered = workerRuntime.listAlgorithms( excludedProviders);
            List<RawAlgorithmEntry> expectedFiltered = processAlgorithms.stream()
                    .filter(entry -> !excludedProviders.contains(entry.provider()))
                    .toList();
            assertEquals(expectedFiltered, processFiltered);
            assertEquals(processFiltered, workerFiltered);
            assertTrue(processFiltered.stream().noneMatch(entry -> excludedProviders.contains(entry.provider())));
            assertFalse(processFiltered.isEmpty());

            RawAlgorithmHelp processHelp = processRuntime.getAlgorithmHelp( "native:buffer");
            RawAlgorithmHelp workerHelp = workerRuntime.getAlgorithmHelp( "native:buffer");
            assertEquals(processHelp.name(), workerHelp.name());
            assertEquals(processHelp.group(), workerHelp.group());
            assertEquals(processHelp.description(), workerHelp.description());
            Map<String, RawParameter> processParameters = new LinkedHashMap<>();
            processHelp.parameters().forEach(parameter -> processParameters.put(parameter.name(), parameter));
            Map<String, RawParameter> workerParameters = new LinkedHashMap<>();
            workerHelp.parameters().forEach(parameter -> workerParameters.put(parameter.name(), parameter));
            assertEquals(processParameters.keySet(), workerParameters.keySet());
            for (String name : processParameters.keySet()) {
                RawParameter expected = processParameters.get(name);
                RawParameter actual = workerParameters.get(name);
                // Raw constraint payloads are backend specific; core help fields must match.
                assertEquals(expected.name(), actual.name(), name);
                assertEquals(expected.type(), actual.type(), name);
                assertEquals(expected.description(), actual.description(), name);
                assertEquals(expected.required(), actual.required(), name);
                assertEquals(expected.defaultValue(), actual.defaultValue(), name);
                assertEquals(expected.enumValues(), actual.enumValues(), name);
                assertEquals(expected.advanced(), actual.advanced(), name);
                assertEquals(expected.destination(), actual.destination(), name);
                assertEquals(expected.typeName(), actual.typeName(), name);
                assertEquals(expected.typeDescription(), actual.typeDescription(), name);
            }
            assertEquals(processHelp.outputs().size(), workerHelp.outputs().size());
            assertEquals(processHelp.tags(), workerHelp.tags());
            assertEquals(processHelp.deprecated(), workerHelp.deprecated());
            assertEquals(processHelp.canCancel(), workerHelp.canCancel());
            assertEquals(processHelp.hasKnownIssues(), workerHelp.hasKnownIssues());
            assertEquals(processHelp.helpUrl(), workerHelp.helpUrl());
            assertEquals(processHelp.requiresMatchingCrs(), workerHelp.requiresMatchingCrs());
            assertEquals(processHelp.documentationFlags(), workerHelp.documentationFlags());
            assertEquals(List.of("regenerates_primary_key_in_some_scenarios"), workerHelp.documentationFlags());

            assertEquals(processHelp.providerDetails().providerId(), workerHelp.providerDetails().providerId());
            assertEquals(processHelp.providerDetails().name(), workerHelp.providerDetails().name());
            assertEquals(processHelp.providerDetails().longName(), workerHelp.providerDetails().longName());
            assertEquals(processHelp.providerDetails().version(), workerHelp.providerDetails().version());
            assertEquals(processHelp.providerDetails().algorithmCount(), workerHelp.providerDetails().algorithmCount());
            assertEquals(processHelp.providerDetails().defaultRasterFileExtension(),
                    workerHelp.providerDetails().defaultRasterFileExtension());
            assertEquals(processHelp.providerDetails().defaultVectorFileExtension(),
                    workerHelp.providerDetails().defaultVectorFileExtension());
            assertEquals(processHelp.providerDetails().supportedOutputRasterExtensions(),
                    workerHelp.providerDetails().supportedOutputRasterExtensions());
            assertEquals(processHelp.providerDetails().supportedOutputVectorExtensions(),
                    workerHelp.providerDetails().supportedOutputVectorExtensions());
            assertEquals(processHelp.providerDetails().supportedOutputTableExtensions(),
                    workerHelp.providerDetails().supportedOutputTableExtensions());
            assertEquals(processHelp.providerDetails().supportsNonFileBasedOutput(),
                    workerHelp.providerDetails().supportsNonFileBasedOutput());

            assertEquals(processHelp.versions().qgisVersion(), workerHelp.versions().qgisVersion());
            assertEquals(processHelp.versions().qtVersion(), workerHelp.versions().qtVersion());
            assertEquals(processHelp.versions().gdalVersion(), workerHelp.versions().gdalVersion());
            assertEquals(processHelp.versions().geosVersion(), workerHelp.versions().geosVersion());
            assertEquals(processHelp.versions().projVersion(), workerHelp.versions().projVersion());
            assertNotNull(workerHelp.versions().pythonVersion());

            Path input = tempDir.resolve("in.geojson");
            Path output = tempDir.resolve("out.geojson");
            Files.writeString(input, "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\","
                    + "\"properties\":{\"id\":1},\"geometry\":{\"type\":\"Polygon\","
                    + "\"coordinates\":[[[0,0],[10,0],[10,10],[0,10],[0,0]]]}}]}");
            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("INPUT", input);
            parameters.put("OUTPUT", output);

            RawExecutionResult first = workerRuntime.execute( "native:centroids", parameters);
            assertTrue(first.success(), () -> "execution failed: " + first.errorMessage());
            assertEquals("native:centroids", first.algorithmId());
            assertNotNull(first.outputs().get("OUTPUT"));
            assertTrue(Files.isRegularFile(output) && Files.size(output) > 0);

            RawExecutionResult second = workerRuntime.execute( "native:centroids", parameters);
            assertTrue(second.success(), () -> "second execution failed: " + second.errorMessage());

            workerRuntime.restart();
            List<RawAlgorithmEntry> afterRestart = workerRuntime.listAlgorithms();
            assertEquals(processAlgorithms, afterRestart);
            assertEquals(processFiltered, workerRuntime.listAlgorithms( excludedProviders));
        }
    }

    @Test
    void workerRuntimeIsIndependentFromPluginCapabilityAndQgisProcessSwitches() {
        assumeTrue("true".equalsIgnoreCase(System.getenv("QGIS_IT")),
                "set QGIS_IT=true to run the real QGIS integration test");

        PyQgisRuntimeProperties properties = PyQgisRuntimeProperties.builder()
                .profile(new PyQgisProfile("native-fast", "", 1, Duration.ofSeconds(120)))
                .build();
        try (QgisRuntime workerRuntime = new PyQgisRuntime(properties)) {
            assertFalse(workerRuntime instanceof PluginManagementRuntime);
            assertEquals("native-fast", workerRuntime.profile().id());

            ExecutionException standaloneUnavailable = assertThrows(ExecutionException.class,
                    () -> workerRuntime.execute( "native:loadlayer", Map.of()));
            assertTrue(standaloneUnavailable.getMessage().startsWith("ALGORITHM_NOT_AVAILABLE"),
                    standaloneUnavailable.getMessage());

            ExecutionException missing = assertThrows(ExecutionException.class,
                    () -> workerRuntime.execute( "native:does_not_exist", Map.of()));
            assertTrue(missing.getMessage().startsWith("ALGORITHM_NOT_FOUND"), missing.getMessage());
        }
    }

}
