package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.algorithm.descriptor.ParameterValue;
import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StructuredParameterCodecsTest {

    private static RawParameter raw(String name, String type, boolean required, Map<String, Object> rawDefinition) {
        return new RawParameter(name, type, name, required, null, List.of(), false,
                "sink".equals(type) || "fileDestination".equals(type), List.of(), Map.of(), rawDefinition, "", "");
    }

    private static FakeQgisRuntime runtimeWith(String algorithmId, RawParameter... parameters) {
        FakeQgisRuntime runtime = TestFixtures.singleRuntime();
        runtime.addAlgorithms(FakeQgisRuntime.entry(algorithmId));
        runtime.addHelp(new RawAlgorithmHelp(algorithmId, "Structured", "Test", "Structured",
                List.of(parameters), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
        return runtime;
    }

    private static Map<String, Object> run(String algorithmId, RawParameter[] parameters, Map<String, Object> inputs) {
        FakeQgisRuntime runtime = runtimeWith(algorithmId, parameters);
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtime);
        service.execute(new ExecutionRequest(algorithmId, "full", inputs));
        return runtime.executeCalls.get(0).parameters();
    }

    private static void expectInvalid(String algorithmId, RawParameter[] parameters, Map<String, Object> inputs,
                                      String prefix) {
        FakeQgisRuntime runtime = runtimeWith(algorithmId, parameters);
        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtime);
        AlgorithmException error = assertThrows(AlgorithmException.class,
                () -> service.execute(new ExecutionRequest(algorithmId, "full", inputs)));
        assertTrue(error.getMessage().startsWith(prefix), error.getMessage());
        assertTrue(runtime.executeCalls.isEmpty());
    }

    @Test
    void matrixEncodesAsFlatNumberList() {
        RawParameter table = raw("TABLE", "matrix", false, Map.of(
                "headers", List.of("Minimum", "Maximum", "Value"), "rows", 1, "fixed_number_rows", false));
        Map<String, Object> sent = run("native:matrix", new RawParameter[]{table},
                Map.of("TABLE", List.of(List.of(0, 10, 1), List.of(10, 20, 2))));
        assertEquals(List.of(0, 10, 1, 10, 20, 2), sent.get("TABLE"));

        // Flat input chunks by header count as well.
        Map<String, Object> flat = run("native:matrix", new RawParameter[]{table},
                Map.of("TABLE", List.of(0, 10, 1)));
        assertEquals(List.of(0, 10, 1), flat.get("TABLE"));

        expectInvalid("native:matrix", new RawParameter[]{table}, Map.of("TABLE", List.of(List.of(0, 10))),
                "PARAM_INVALID");
        expectInvalid("native:matrix", new RawParameter[]{table}, Map.of("TABLE", List.of()),
                "PARAM_INVALID");
    }

    @Test
    void fieldMappingsEncodeAsListOfObjects() {
        RawParameter parent = raw("INPUT", "source", true, Map.of());
        RawParameter mapping = raw("FIELDS_MAPPING", "fields_mapping", true,
                Map.of("parent_layer", "INPUT"));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("INPUT", "in.geojson");
        input.put("FIELDS_MAPPING", List.of(Map.of(
                "name", "id2", "type", 2, "expression", "\"id\"",
                "length", 10, "precision", 0, "alias", "ID")));
        Map<String, Object> sent = run("native:refactor", new RawParameter[]{parent, mapping}, input);
        List<?> mappings = (List<?>) sent.get("FIELDS_MAPPING");
        Map<?, ?> first = (Map<?, ?>) mappings.get(0);
        assertEquals("id2", first.get("name"));
        assertEquals(2, first.get("type"));
        assertEquals("\"id\"", first.get("expression"));
        assertEquals(10, first.get("length"));
        assertEquals(0, first.get("precision"));
        assertEquals("ID", first.get("alias"));

        Map<String, Object> typed = new LinkedHashMap<>();
        typed.put("INPUT", "in.geojson");
        typed.put("FIELDS_MAPPING", new ParameterValue.FieldMappingValue(List.of(
                new ParameterValue.FieldMapping("id2", 2, "\"id\"", null, null, null, null, null, null))));
        Map<String, Object> typedSent = run("native:refactor", new RawParameter[]{parent, mapping}, typed);
        assertEquals("id2", ((Map<?, ?>) ((List<?>) typedSent.get("FIELDS_MAPPING")).get(0)).get("name"));

        Map<String, Object> missingType = new LinkedHashMap<>();
        missingType.put("INPUT", "in.geojson");
        missingType.put("FIELDS_MAPPING", List.of(Map.of("name", "id2")));
        expectInvalid("native:refactor", new RawParameter[]{parent, mapping}, missingType, "PARAM_INVALID");
    }

    @Test
    void aggregatesEncoderProducesRequiredKeys() {
        RawParameter parent = raw("INPUT", "source", true, Map.of());
        RawParameter aggregates = raw("AGGREGATES", "aggregates", true, Map.of("parent_layer", "INPUT"));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("INPUT", "in.geojson");
        input.put("AGGREGATES", List.of(Map.of(
                "name", "cnt", "type", 2, "input", "id", "aggregate", "count")));
        Map<String, Object> sent = run("native:aggregate", new RawParameter[]{parent, aggregates}, input);
        Map<?, ?> entry = (Map<?, ?>) ((List<?>) sent.get("AGGREGATES")).get(0);
        assertEquals("cnt", entry.get("name"));
        assertEquals(2, entry.get("type"));
        assertEquals("id", entry.get("input"));
        assertEquals("count", entry.get("aggregate"));

        Map<String, Object> invalid = new LinkedHashMap<>();
        invalid.put("INPUT", "in.geojson");
        invalid.put("AGGREGATES", List.of(Map.of("name", "cnt", "type", 2, "input", "id")));
        expectInvalid("native:aggregate", new RawParameter[]{parent, aggregates}, invalid, "PARAM_INVALID");
    }

    @Test
    void dxfAlignedRastersTinAndVectorTilesEncodeAsObjectLists() {
        Map<String, Object> dxf = run("native:dxf", new RawParameter[]{raw("LAYERS", "dxflayers", true, Map.of())},
                Map.of("LAYERS", List.of("in.geojson")));
        assertEquals(List.of(Map.of("layer", "in.geojson")), dxf.get("LAYERS"));

        Map<String, Object> dxfMap = run("native:dxf",
                new RawParameter[]{raw("LAYERS", "dxflayers", true, Map.of())},
                Map.of("LAYERS", List.of(Map.of("layer", "in.geojson", "attributeIndex", 2))));
        assertEquals(2, ((Map<?, ?>) ((List<?>) dxfMap.get("LAYERS")).get(0)).get("attributeIndex"));

        RawParameter alignedParam = raw("LAYERS", "alignrasterlayers", true, Map.of());
        Map<String, Object> aligned = run("native:align", new RawParameter[]{alignedParam},
                Map.of("LAYERS", List.of(Map.of("inputFile", "a.tif", "outputFile", "b.tif", "rescale", true))));
        Map<?, ?> alignedEntry = (Map<?, ?>) ((List<?>) aligned.get("LAYERS")).get(0);
        assertEquals("a.tif", alignedEntry.get("inputFile"));
        assertEquals("b.tif", alignedEntry.get("outputFile"));
        assertEquals(true, alignedEntry.get("rescale"));
        expectInvalid("native:align", new RawParameter[]{alignedParam},
                Map.of("LAYERS", List.of("a.tif")), "PARAM_INVALID");

        Map<String, Object> tin = run("native:tin", new RawParameter[]{raw("SOURCE_DATA", "tininputlayers", true, Map.of())},
                Map.of("SOURCE_DATA", List.of(Map.of("source", "a.geojson", "type", 0, "attributeIndex", -1))));
        Map<?, ?> tinEntry = (Map<?, ?>) ((List<?>) tin.get("SOURCE_DATA")).get(0);
        assertEquals("a.geojson", tinEntry.get("source"));
        assertEquals(0, tinEntry.get("type"));
        assertEquals(-1, tinEntry.get("attributeIndex"));

        Map<String, Object> tiles = run("native:tiles",
                new RawParameter[]{raw("LAYERS", "vectortilewriterlayers", true, Map.of())},
                Map.of("LAYERS", List.of("in.geojson")));
        Map<?, ?> tileEntry = (Map<?, ?>) ((List<?>) tiles.get("LAYERS")).get(0);
        assertEquals("in.geojson", tileEntry.get("layer"));
        assertEquals(1, ((List<?>) tiles.get("LAYERS")).size());
    }

    @Test
    void meshDatasetGroupsAndTimeEncodeCorrectly() {
        Map<String, Object> groups = run("native:mesh",
                new RawParameter[]{raw("DATASET_GROUPS", "meshdatasetgroups", false, Map.of())},
                Map.of("DATASET_GROUPS", List.of(0, 2)));
        assertEquals(List.of(0, 2), groups.get("DATASET_GROUPS"));

        Map<String, Object> staticTime = run("native:mesh",
                new RawParameter[]{raw("DATASET_TIME", "meshdatasettime", true, Map.of())},
                Map.of("DATASET_TIME", Map.of("type", "static")));
        assertEquals(Map.of("type", "static"), staticTime.get("DATASET_TIME"));

        Map<String, Object> stepTime = run("native:mesh",
                new RawParameter[]{raw("DATASET_TIME", "meshdatasettime", true, Map.of())},
                Map.of("DATASET_TIME", Map.of("type", "dataset-time-step", "value", List.of(1, 2))));
        assertEquals(Map.of("type", "dataset-time-step", "value", List.of(1, 2)), stepTime.get("DATASET_TIME"));

        expectInvalid("native:mesh", new RawParameter[]{raw("DATASET_TIME", "meshdatasettime", true, Map.of())},
                Map.of("DATASET_TIME", Map.of("type", "dataset-time-step", "value", List.of(1))), "PARAM_INVALID");
        expectInvalid("native:mesh", new RawParameter[]{raw("DATASET_TIME", "meshdatasettime", true, Map.of())},
                Map.of("DATASET_TIME", Map.of("type", "unknown")), "PARAM_INVALID");
    }

    @Test
    void interpolationDataAndReliefColorsEncodeAsStrings() {
        Map<String, Object> idw = run("qgis:idw",
                new RawParameter[]{raw("INTERPOLATION_DATA", "idw_interpolation_data", true, Map.of())},
                Map.of("INTERPOLATION_DATA", List.of(Map.of(
                        "source", "points.geojson", "valueSource", 0, "attributeIndex", 1, "sourceType", 0))));
        assertEquals("points.geojson::~::0::~::1::~::0", idw.get("INTERPOLATION_DATA"));

        Map<String, Object> idwString = run("qgis:idw",
                new RawParameter[]{raw("INTERPOLATION_DATA", "idw_interpolation_data", true, Map.of())},
                Map.of("INTERPOLATION_DATA", "points.geojson::~::0::~::1::~::0"));
        assertEquals("points.geojson::~::0::~::1::~::0", idwString.get("INTERPOLATION_DATA"));

        expectInvalid("qgis:idw", new RawParameter[]{raw("INTERPOLATION_DATA", "idw_interpolation_data", true, Map.of())},
                Map.of("INTERPOLATION_DATA", "points.geojson::~::bad::~::1::~::0"), "PARAM_INVALID");

        RawParameter reliefParam = raw("COLORS", "relief_colors", true, Map.of());
        Map<String, Object> relief = run("qgis:relief", new RawParameter[]{reliefParam},
                Map.of("COLORS", "100,200,0,0,0;200,300,255,255,255"));
        assertEquals("100,200,0,0,0;200,300,255,255,255", relief.get("COLORS"));

        Map<String, Object> reliefList = run("qgis:relief", new RawParameter[]{reliefParam},
                Map.of("COLORS", List.of(new ParameterValue.ReliefColor(100, 200, 0, 0, 0))));
        assertEquals("100,200,0,0,0", reliefList.get("COLORS"));
        expectInvalid("qgis:relief", new RawParameter[]{reliefParam},
                Map.of("COLORS", "100,200,300,0,0"), "PARAM_INVALID");
    }

    @Test
    void staticStringEnumsEncodeAsLabelsWhileRegularEnumsEncodeAsIndexes() {
        RawParameter input = raw("INPUT", "source", true, Map.of());
        RawParameter staticEnum = raw("ENCODING", "enum", false, Map.of(
                "options", List.of("CP936", "ISO-8859-1"), "allow_multiple", false, "uses_static_strings", true));
        RawParameter regularEnum = raw("STYLE", "enum", false, Map.of(
                "options", List.of("Round", "Flat"), "allow_multiple", false, "uses_static_strings", false));
        Map<String, Object> inputMap = new LinkedHashMap<>();
        inputMap.put("INPUT", "in.geojson");
        inputMap.put("ENCODING", "ISO-8859-1");
        inputMap.put("STYLE", "Flat");
        Map<String, Object> sent = run("native:enum", new RawParameter[]{input, staticEnum, regularEnum}, inputMap);
        assertEquals("ISO-8859-1", sent.get("ENCODING"));
        assertEquals(1, sent.get("STYLE"));

        Map<String, Object> indexInput = new LinkedHashMap<>();
        indexInput.put("INPUT", "in.geojson");
        indexInput.put("ENCODING", 1);
        Map<String, Object> indexSent = run("native:enum", new RawParameter[]{input, staticEnum}, indexInput);
        assertEquals("ISO-8859-1", indexSent.get("ENCODING"), "static string enums convert indexes to labels");
    }
}
