package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawOutput;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterValue;
import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.ExecutionResult;
import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParameterCodecsTest {

    private static RawParameter raw(
            String name,
            String type,
            boolean required,
            Object defaultValue,
            List<String> enumValues,
            Map<String, Object> rawDefinition) {
        return new RawParameter(name, type, name + " description", required, defaultValue, enumValues,
                false, false, List.of(), Map.of(), rawDefinition, "", "");
    }

    private static RawAlgorithmHelp typedHelp() {
        List<RawParameter> parameters = List.of(
                raw("INPUT", "source", true, null, List.of(), Map.of("data_types", List.of(5))),
                raw("RASTER", "raster", false, null, List.of(), Map.of()),
                raw("LAYERS", "multilayer", false, null, List.of(), Map.of(
                        "layer_type", 5, "min_inputs", 2)),
                raw("DISTANCE", "distance", false, 10, List.of(), Map.of(
                        "min", 0, "max", 100, "data_type", 1)),
                raw("COUNT", "number", false, null, List.of(), Map.of(
                        "min", 0, "max", 10, "data_type", 0)),
                raw("FLAG", "boolean", false, false, List.of(), Map.of()),
                raw("STYLE", "enum", false, 0, List.of("Round", "Flat", "Square"), Map.of(
                        "options", List.of("Round", "Flat", "Square"), "allow_multiple", false)),
                raw("STYLES", "enum", false, null, List.of("A", "B", "C"), Map.of(
                        "options", List.of("A", "B", "C"), "allow_multiple", true)),
                raw("EXPR", "expression", false, null, List.of(), Map.of("parent_layer", "INPUT")),
                raw("EXT", "extent", false, null, List.of(), Map.of()),
                raw("POINT", "point", false, null, List.of(), Map.of()),
                raw("CRS", "crs", false, null, List.of(), Map.of()),
                raw("COLOR", "color", false, null, List.of(), Map.of()),
                raw("RANGE", "range", false, null, List.of(), Map.of("data_type", 1)),
                raw("FIELD", "field", false, null, List.of(), Map.of("parent_layer", "INPUT")),
                raw("BANDS", "band", false, null, List.of(), Map.of(
                        "allow_multiple", true, "parent_layer", "INPUT")),
                raw("OUTPUT", "sink", true, null, List.of(), Map.of(
                        "data_type", 5, "create_by_default", true, "supports_non_file_outputs", false)));
        return new RawAlgorithmHelp("native:typed", "Typed", "Test", "Typed test", parameters,
                List.of(new RawOutput("OUTPUT", "Output", "outputVector")), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY);
    }

    private static QgisAlgorithmServiceImpl serviceWith(FakeQgisRuntime runtime, String algorithmId) {
        return new QgisAlgorithmServiceImpl(runtime);
    }

    private static FakeQgisRuntime runtimeWith(String algorithmId, RawAlgorithmHelp help) {
        FakeQgisRuntime runtime = TestFixtures.singleRuntime();
        runtime.addAlgorithms(FakeQgisRuntime.entry(algorithmId));
        runtime.addHelp(help);
        return runtime;
    }

    @Test
    void encodesSupportedParameterTypesAndTypedValues() {
        FakeQgisRuntime runtime = runtimeWith("native:typed", typedHelp());
        QgisAlgorithmServiceImpl service = serviceWith(runtime, "native:typed");

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("INPUT", Path.of("C:/data/in.geojson"));
        params.put("RASTER", "C:/data/r.tif");
        params.put("LAYERS", List.of("a.geojson", "b.geojson"));
        params.put("DISTANCE", 25);
        params.put("COUNT", "7");
        params.put("FLAG", true);
        params.put("STYLE", "Flat");
        params.put("STYLES", List.of("A", "C"));
        params.put("EXPR", "1+1");
        params.put("EXT", "0,10,0,10");
        params.put("POINT", "1.5,10.1");
        params.put("CRS", "EPSG:4326");
        params.put("COLOR", "#ff0000");
        params.put("RANGE", "0,255");
        params.put("FIELD", "name");
        params.put("BANDS", List.of(1, 2));
        params.put("OUTPUT", "C:/data/out.gpkg");

        ExecutionResult result = service.execute(new ExecutionRequest("native:typed", "full", params));
        assertTrue(result.success());

        Map<String, Object> sent = runtime.executeCalls.get(0).parameters();
        assertEquals(Path.of("C:/data/in.geojson").toString(), sent.get("INPUT"));
        assertEquals("C:/data/r.tif", sent.get("RASTER"));
        assertEquals(List.of("a.geojson", "b.geojson"), sent.get("LAYERS"));
        assertEquals(25, sent.get("DISTANCE"));
        assertEquals(7, sent.get("COUNT"));
        assertEquals(true, sent.get("FLAG"));
        assertEquals(1, sent.get("STYLE"), "enum labels encode as option indexes");
        assertEquals(List.of(0, 2), sent.get("STYLES"));
        assertEquals("1+1", sent.get("EXPR"));
        assertEquals("0,10,0,10", sent.get("EXT"));
        assertEquals("1.5,10.1", sent.get("POINT"));
        assertEquals("EPSG:4326", sent.get("CRS"));
        assertEquals("#ff0000", sent.get("COLOR"));
        assertEquals("0,255", sent.get("RANGE"));
        assertEquals("name", sent.get("FIELD"));
        assertEquals(List.of(1, 2), sent.get("BANDS"));
        assertEquals("C:/data/out.gpkg", sent.get("OUTPUT"));

        AlgorithmDetails descriptor = service.getAlgorithm("native:typed");
        Map<String, ParameterDescriptor> byName = new LinkedHashMap<>();
        descriptor.parameters().forEach(parameter -> byName.put(parameter.name(), parameter));
        assertEquals(new ParameterValue.EnumValue(List.of(new ParameterValue.EnumChoice(0, "Round"))),
                byName.get("STYLE").defaultValue());
        assertEquals(new ParameterValue.NumberValue(10), byName.get("DISTANCE").defaultValue());
    }

    @Test
    void acceptsTypedParameterValueInputs() {
        FakeQgisRuntime runtime = runtimeWith("native:typed", typedHelp());
        QgisAlgorithmServiceImpl service = serviceWith(runtime, "native:typed");

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("INPUT", new ParameterValue.LayerValue("in.geojson"));
        params.put("OUTPUT", new ParameterValue.PathValue("out.gpkg"));
        params.put("EXT", new ParameterValue.ExtentValue(1, 2, 3, 4));
        params.put("POINT", new ParameterValue.PointValue(5, 6));
        params.put("STYLE", new ParameterValue.EnumValue(List.of(new ParameterValue.EnumChoice(2, "Square"))));
        params.put("CRS", new ParameterValue.CrsValue("EPSG:3857"));
        params.put("RANGE", new ParameterValue.RangeValue(0.5, 2.5));
        params.put("FIELD", new ParameterValue.FieldValue(List.of("a")));
        params.put("BANDS", new ParameterValue.BandValue(List.of(3)));

        service.execute(new ExecutionRequest("native:typed", "full", params));

        Map<String, Object> sent = runtime.executeCalls.get(0).parameters();
        assertEquals("in.geojson", sent.get("INPUT"));
        assertEquals("out.gpkg", sent.get("OUTPUT"));
        assertEquals("1,2,3,4", sent.get("EXT"));
        assertEquals("5,6", sent.get("POINT"));
        assertEquals(2, sent.get("STYLE"));
        assertEquals("EPSG:3857", sent.get("CRS"));
        assertEquals("0.5,2.5", sent.get("RANGE"));
        assertEquals("a", sent.get("FIELD"));
        assertEquals(3, sent.get("BANDS"));
    }

    @Test
    void rejectsValueDomainViolations() {
        FakeQgisRuntime runtime = runtimeWith("native:typed", typedHelp());
        QgisAlgorithmServiceImpl service = serviceWith(runtime, "native:typed");

        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("COUNT", 1.5)));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("COUNT", 11)));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("DISTANCE", -1)));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("DISTANCE", 101)));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("STYLE", "Triangle")));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("STYLE", List.of("Round", "Flat"))));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("STYLES", List.of("A", "Z"))));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("LAYERS", List.of("only-one"))));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("FIELD", " ")));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("BANDS", List.of(0))));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("FLAG", "yes")));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("POINT", "1.0")));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("EXT", "1,2,3")));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("RANGE", "1")));
        assertPrefix("PARAM_INVALID", () -> executeTyped(service, Map.of("INPUT", 42)));
        assertTrue(runtime.executeCalls.isEmpty());
    }

    private static void executeTyped(QgisAlgorithmServiceImpl service, Map<String, Object> overrides) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("INPUT", "in.geojson");
        params.put("OUTPUT", "out.gpkg");
        params.putAll(overrides);
        service.execute(new ExecutionRequest("native:typed", "full", params));
    }

    @Test
    void validatesParameterDependencies() {
        List<RawParameter> parameters = List.of(
                raw("PARENT", "source", false, null, List.of(), Map.of()),
                raw("CHILD", "field", false, null, List.of(), Map.of("parent_layer", "PARENT")));
        FakeQgisRuntime runtime = runtimeWith("native:dep",
                new RawAlgorithmHelp("native:dep", "Dep", "Test", "Dependency test", parameters, List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
        QgisAlgorithmServiceImpl service = serviceWith(runtime, "native:dep");

        assertPrefix("PARAM_DEPENDENCY", () -> service.execute(new ExecutionRequest(
                "native:dep", "full", Map.of("CHILD", "name"))));

        service.execute(new ExecutionRequest("native:dep", "full",
                Map.of("PARENT", "in.geojson", "CHILD", "name")));
        assertEquals("name", runtime.executeCalls.get(0).parameters().get("CHILD"));
    }

    @Test
    void rejectsUnknownCustomType() {
        List<RawParameter> custom = List.of(raw("CUSTOM", "my_plugin_type", false, null, List.of(), Map.of()));
        FakeQgisRuntime customRuntime = runtimeWith("native:custom",
                new RawAlgorithmHelp("native:custom", "Custom", "Test", "Custom test", custom, List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
        QgisAlgorithmServiceImpl customService = serviceWith(customRuntime, "native:custom");
        assertPrefix("PARAM_TYPE_UNSUPPORTED", () -> customService.execute(new ExecutionRequest(
                "native:custom", "full", Map.of("CUSTOM", "raw-value"))));
    }

    private static void assertPrefix(String prefix, org.junit.jupiter.api.function.Executable action) {
        AlgorithmException error = assertThrows(AlgorithmException.class, action);
        assertTrue(error.getMessage().startsWith(prefix), error.getMessage());
    }
}
