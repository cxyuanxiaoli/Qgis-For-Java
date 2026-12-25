package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.ExecutionResult;
import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.lzz.qgis.runtime.api.QgisRuntime;
import org.lzz.qgis.runtime.api.RuntimeProfile;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExecutionParamsTest {

    private static final String PROFILE = "native-fast";

    private static Map<String, Object> validParams() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("INPUT", "in.geojson");
        params.put("OUTPUT", "out.gpkg");
        return params;
    }

    private static ExecutionResult executeBuffer(QgisAlgorithmServiceImpl service, Map<String, Object> params) {
        return service.execute(new ExecutionRequest("native:buffer", PROFILE, params));
    }

    private static AlgorithmSummary summary(QgisAlgorithmServiceImpl service, String algorithmId) {
        return service.listAlgorithms().stream()
                .filter(a -> a.algorithmId().equals(algorithmId))
                .findFirst()
                .orElseThrow();
    }

    private static QgisAlgorithmServiceImpl service(Map<String, FakeQgisRuntime> runtimes) {
        return new QgisAlgorithmServiceImpl(runtimes);
    }

    @Test
    void encodesParametersAndAdaptsResult() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime runtime = runtimes.get("native-fast");
        runtime.results.put("native:buffer", new RawExecutionResult("native-fast", "native:buffer", true, 0, false,
                Map.of("OUTPUT", "C:/tmp/buffered.gpkg"), "{\"results\":{}}", "", 42, null));
        QgisAlgorithmServiceImpl service = service(runtimes);

        Path input = Path.of("C:/data/in.geojson");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("INPUT", input);
        params.put("DISTANCE", 25);
        params.put("END_CAP_STYLE", "Flat");
        params.put("DISSOLVE", true);
        params.put("OUTPUT", "C:/tmp/buffered.gpkg");

        ExecutionResult result = executeBuffer(service, params);

        assertTrue(result.success());
        assertEquals("native-fast", result.runtimeId());
        assertEquals("C:/tmp/buffered.gpkg", result.outputs().get("OUTPUT"));
        assertNotNull(result.raw());
        assertNull(result.errorMessage());
        assertTrue(result.durationMs() >= 0);

        Map<String, Object> sent = runtime.executeCalls.get(0).parameters();
        assertEquals(input.toString(), sent.get("INPUT"));
        assertEquals(25, sent.get("DISTANCE"));
        assertEquals(1, sent.get("END_CAP_STYLE"), "enum labels are encoded as QGIS option indexes");
        assertEquals(true, sent.get("DISSOLVE"));
        assertEquals("C:/tmp/buffered.gpkg", sent.get("OUTPUT"));
    }

    @Test
    void rejectsMissingRequiredAndDestinationParameters() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime runtime = runtimes.get("native-fast");
        QgisAlgorithmServiceImpl service = service(runtimes);

        Map<String, Object> missingInput = new LinkedHashMap<>();
        missingInput.put("OUTPUT", "out.gpkg");
        AlgorithmException inputError = assertThrows(AlgorithmException.class,
                () -> executeBuffer(service, missingInput));
        assertTrue(inputError.getMessage().startsWith("PARAM_MISSING"), inputError.getMessage());
        assertTrue(inputError.getMessage().contains("INPUT"), inputError.getMessage());

        Map<String, Object> missingOutput = new LinkedHashMap<>();
        missingOutput.put("INPUT", "in.geojson");
        AlgorithmException outputError = assertThrows(AlgorithmException.class,
                () -> executeBuffer(service, missingOutput));
        assertTrue(outputError.getMessage().startsWith("PARAM_MISSING"), outputError.getMessage());
        assertTrue(outputError.getMessage().contains("OUTPUT"), outputError.getMessage());
        assertTrue(runtime.executeCalls.isEmpty());
    }

    @Test
    void rejectsUnknownParameters() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime runtime = runtimes.get("native-fast");
        QgisAlgorithmServiceImpl service = service(runtimes);
        Map<String, Object> params = validParams();
        params.put("NOT_A_PARAMETER", 1);

        AlgorithmException error = assertThrows(AlgorithmException.class, () -> executeBuffer(service, params));
        assertTrue(error.getMessage().startsWith("PARAM_UNKNOWN"), error.getMessage());
        assertTrue(error.getMessage().contains("NOT_A_PARAMETER"), error.getMessage());
    }

    @Test
    void validatesEnumValuesAndBooleanTypes() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime runtime = runtimes.get("native-fast");
        QgisAlgorithmServiceImpl service = service(runtimes);

        Map<String, Object> badEnum = validParams();
        badEnum.put("END_CAP_STYLE", "Triangle");
        AlgorithmException enumError = assertThrows(AlgorithmException.class,
                () -> executeBuffer(service, badEnum));
        assertTrue(enumError.getMessage().startsWith("PARAM_INVALID"), enumError.getMessage());

        Map<String, Object> badBoolean = validParams();
        badBoolean.put("DISSOLVE", "yes");
        AlgorithmException booleanError = assertThrows(AlgorithmException.class,
                () -> executeBuffer(service, badBoolean));
        assertTrue(booleanError.getMessage().startsWith("PARAM_INVALID"), booleanError.getMessage());
        assertTrue(booleanError.getMessage().contains("DISSOLVE"), booleanError.getMessage());
    }

    @Test
    void acceptsEnumIndexAndOmitsOptionalParameters() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime runtime = runtimes.get("native-fast");
        QgisAlgorithmServiceImpl service = service(runtimes);

        Map<String, Object> params = validParams();
        params.put("END_CAP_STYLE", 1);
        executeBuffer(service, params);

        Map<String, Object> sent = runtime.executeCalls.get(0).parameters();
        assertEquals(1, sent.get("END_CAP_STYLE"));
        assertFalse(sent.containsKey("DISTANCE"));
        assertFalse(sent.containsKey("DISSOLVE"));

        Map<String, Object> badIndex = validParams();
        badIndex.put("END_CAP_STYLE", 7);
        assertThrows(AlgorithmException.class, () -> executeBuffer(service, badIndex));
    }

    @Test
    void rejectsBlankProfileOrAlgorithmInRequest() {
        assertThrows(IllegalArgumentException.class,
                () -> new ExecutionRequest("native:buffer", " ", validParams()));
        assertThrows(IllegalArgumentException.class,
                () -> new ExecutionRequest(" ", "native-fast", validParams()));
    }

    @Test
    void returnsAlgorithmFailureWithoutThrowing() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime runtime = runtimes.get("native-fast");
        runtime.results.put("native:buffer", new RawExecutionResult("native-fast", "native:buffer", false, 1, false,
                Map.of(), "", "Algorithm native:buffer failed: invalid geometry", 17,
                "Algorithm native:buffer failed: invalid geometry"));
        QgisAlgorithmServiceImpl service = service(runtimes);

        ExecutionResult result = executeBuffer(service, validParams());

        assertFalse(result.success());
        assertEquals("Algorithm native:buffer failed: invalid geometry", result.errorMessage());
        assertNotNull(result.raw());
        assertEquals(1, result.raw().exitCode());
        assertTrue(result.outputs().isEmpty());
    }

    @Test
    void propagatesInfrastructureFailures() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime runtime = runtimes.get("native-fast");
        runtime.executeFailures.put("native:buffer", new ExecutionException("EXEC_TIMEOUT: boom"));
        QgisAlgorithmServiceImpl service = service(runtimes);

        ExecutionException error = assertThrows(ExecutionException.class,
                () -> executeBuffer(service, validParams()));
        assertTrue(error.getMessage().startsWith("EXEC_TIMEOUT"), error.getMessage());
    }

    @Test
    void refreshPicksUpNewAlgorithms() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        QgisAlgorithmServiceImpl service = service(runtimes);
        assertTrue(service.listAlgorithms().stream().noneMatch(a -> a.algorithmId().equals("myplugin:foo")));

        runtimes.get("full").addAlgorithms(FakeQgisRuntime.entry("myplugin:foo"));
        for (FakeQgisRuntime runtime : runtimes.values()) {
            runtime.addHelp(new RawAlgorithmHelp("myplugin:foo", "Foo", "Vector", "Foo", List.of(), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
        }
        service.refresh();

        AlgorithmSummary foo = summary(service, "myplugin:foo");
        assertEquals(Set.of("full"), foo.availableRuntimes());
        assertEquals(0, runtimes.get("full").helpCalls.get(), "help metadata is loaded only on demand");

        ExecutionResult result = service.execute(new ExecutionRequest("myplugin:foo", "full", Map.of()));
        assertTrue(result.success());
        assertEquals(1, runtimes.get("full").executeCalls.size());
    }

    @Test
    void syncToleratesOneFailingRuntime() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        runtimes.get("native-fast").failing = true;
        QgisAlgorithmServiceImpl service = service(runtimes);

        assertEquals(Set.of("full"), summary(service, "native:buffer").availableRuntimes());
        assertEquals(Set.of("full"), summary(service, "native:centroids").availableRuntimes());
    }

    @Test
    void syncFailsWhenEveryRuntimeFails() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        for (FakeQgisRuntime runtime : runtimes.values()) {
            runtime.failing = true;
        }

        ExecutionException error = assertThrows(ExecutionException.class,
                () -> new QgisAlgorithmServiceImpl(runtimes));
        assertTrue(error.getMessage().startsWith("RUNTIME_UNAVAILABLE"), error.getMessage());
    }

    @Test
    void enablePluginAndRefreshAddsNewAlgorithms() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime full = runtimes.get("full");
        QgisAlgorithmServiceImpl service = service(runtimes);
        assertTrue(service.listAlgorithms().stream().noneMatch(a -> a.algorithmId().equals("myplugin:added-by-plugin")));

        full.afterEnable = () -> {
            full.addAlgorithms(FakeQgisRuntime.entry("myplugin:added-by-plugin"));
            for (FakeQgisRuntime runtime : runtimes.values()) {
                runtime.addHelp(new RawAlgorithmHelp("myplugin:added-by-plugin", "Added", "Plugin", "Added",
                        List.of(new RawParameter("INPUT", "source", "Input", true, null, List.of(), false, false, List.of(), Map.of(), Map.of(), "", "")),
                        List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
            }
        };

        service.enablePluginAndRefresh("full", "myplugin");

        assertEquals(List.of("myplugin"), full.enabledPlugins);
        AlgorithmSummary added = summary(service, "myplugin:added-by-plugin");
        assertEquals(Set.of("full"), added.availableRuntimes());
        assertEquals(0, full.helpCalls.get(), "help metadata is loaded only on demand");

        ExecutionResult result = service.execute(
                new ExecutionRequest("myplugin:added-by-plugin", "full", Map.of("INPUT", "in.geojson")));
        assertTrue(result.success());
        assertEquals(1, full.executeCalls.size());
    }

    @Test
    void enablePluginAndRefreshRequiresPluginManagementCapability() {
        Map<String, FakeQgisRuntime> runtimes = TestFixtures.runtimes();
        FakeQgisRuntime fake = runtimes.get("native-fast");
        QgisRuntime withoutPluginManagement = new QgisRuntime() {
            @Override
            public RuntimeProfile profile() {
                return fake.profile();
            }

            @Override
            public List<org.lzz.qgis.runtime.raw.RawProviderEntry> listProviders() {
                return fake.listProviders();
            }

            @Override
            public List<RawAlgorithmEntry> listAlgorithms() {
                return fake.listAlgorithms();
            }

            @Override
            public RawAlgorithmHelp getAlgorithmHelp(String algorithmId) {
                return fake.getAlgorithmHelp(algorithmId);
            }

            @Override
            public RawExecutionResult execute(String algorithmId, Map<String, Object> parameters) {
                return fake.execute(algorithmId, parameters);
            }

            @Override
            public void close() {
            }
        };
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(withoutPluginManagement);

        AlgorithmException error = assertThrows(AlgorithmException.class,
                () -> service.enablePluginAndRefresh("native-fast", "myplugin"));
        assertTrue(error.getMessage().startsWith("PLUGIN_MANAGEMENT_UNSUPPORTED"), error.getMessage());
        assertTrue(fake.enabledPlugins.isEmpty());
    }
}
