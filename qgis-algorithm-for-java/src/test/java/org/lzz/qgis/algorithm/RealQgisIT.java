package org.lzz.qgis.algorithm;

import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterValue;
import org.lzz.qgis.algorithm.descriptor.SourceType;
import org.lzz.qgis.algorithm.descriptor.StandardParameterType;
import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.ExecutionResult;
import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.lzz.qgis.runtime.api.QgisRuntime;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessProfile;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntime;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntimeProperties;
import org.lzz.qgis.runtime.pyqgis.PyQgisProfile;
import org.lzz.qgis.runtime.pyqgis.PyQgisRuntime;
import org.lzz.qgis.runtime.pyqgis.PyQgisRuntimeProperties;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * End-to-end test against a real QGIS installation. Disabled unless QGIS_IT=true is set.
 */
class RealQgisIT {

    @Test
    void executesNativeAlgorithmThroughRealQgisProcess() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv("QGIS_IT")),
                "set QGIS_IT=true to run the real QGIS integration test");

        QgisProcessProfile nativeFast = QgisProcessProfile.nativeFastBuilder()
                .poolSize(2)
                .timeout(Duration.ofSeconds(120))
                .build();
        // A bogus explicit path must fall back to automatic discovery (autoFallback defaults to true).
        QgisProcessRuntimeProperties properties = QgisProcessRuntimeProperties.builder()
                .qgisProcess(Path.of("C:/definitely/not/installed/qgis_process.exe"))
                .profile(nativeFast)
                .build();

        try (QgisRuntime runtime = new QgisProcessRuntime(properties);
             QgisAlgorithmService service = new QgisAlgorithmServiceImpl(runtime)) {

            List<AlgorithmSummary> algorithms = service.listAlgorithms();
            assertTrue(algorithms.size() > 100, "expected a real algorithm catalog, got " + algorithms.size());
            assertFalse(algorithms.stream().anyMatch(a -> a.provider().equals("gdal")),
                    "plugins must not be loaded in the native-fast profile");

            AlgorithmSummary centroids = algorithms.stream()
                    .filter(a -> a.algorithmId().equals("native:centroids"))
                    .findFirst()
                    .orElseThrow();
            assertEquals(java.util.Set.of("native-fast"), centroids.availableRuntimes());

            Path dir = Files.createTempDirectory("qgis-java-it");
            Path input = dir.resolve("in.geojson");
            Path output = dir.resolve("out.geojson");
            Files.writeString(input, "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\","
                    + "\"properties\":{\"id\":1},\"geometry\":{\"type\":\"Polygon\","
                    + "\"coordinates\":[[[0,0],[10,0],[10,10],[0,10],[0,0]]]}}]}");

            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("INPUT", input);
            parameters.put("OUTPUT", output);

            ExecutionResult result = service.execute(new ExecutionRequest("native:centroids", "native-fast", parameters));

            assertTrue(result.success(), () -> "execution failed: " + result.errorMessage()
                    + "; raw=" + (result.raw() == null ? "null" : result.raw().stderr()));
            assertEquals("native-fast", result.runtimeId());
            assertNotNull(result.outputs().get("OUTPUT"));
            assertTrue(Files.isRegularFile(output), "expected centroid output at " + output);
            assertTrue(Files.size(output) > 0);

            AlgorithmDetails loaded = service.getAlgorithm("native:centroids");
            assertTrue(loaded.parameters().stream().anyMatch(p -> p.name().equals("INPUT") && p.required()));
            assertEquals(StandardParameterType.SOURCE,
                    loaded.parameters().stream().filter(p -> p.name().equals("INPUT")).findFirst().orElseThrow()
                            .parameterType());

            // Enum labels are accepted by the algorithm layer and encoded as QGIS option indexes.
            Path bufferOutput = dir.resolve("buffered.geojson");
            Map<String, Object> bufferParams = new LinkedHashMap<>();
            bufferParams.put("INPUT", input);
            bufferParams.put("DISTANCE", 2);
            bufferParams.put("END_CAP_STYLE", "Flat");
            bufferParams.put("OUTPUT", bufferOutput);
            ExecutionResult buffered = service.execute(
                    new ExecutionRequest("native:buffer", "native-fast", bufferParams));
            assertTrue(buffered.success(), () -> "buffer failed: " + buffered.errorMessage());
            assertTrue(Files.isRegularFile(bufferOutput) && Files.size(bufferOutput) > 0);

            AlgorithmDetails buffer = service.getAlgorithm("native:buffer");
            assertEquals("native", buffer.providerDetails().providerId());
            assertEquals("QGIS (native c++)", buffer.providerDetails().longName());
            assertEquals("tif", buffer.providerDetails().defaultRasterFileExtension());
            assertTrue(buffer.providerDetails().supportedOutputVectorExtensions().contains("gpkg"));
            assertTrue(buffer.providerDetails().supportsNonFileBasedOutput());
            assertEquals(List.of("regenerates_primary_key_in_some_scenarios"), buffer.documentationFlags());
            assertTrue(buffer.canCancel());
            assertFalse(buffer.hasKnownIssues());
            assertTrue(buffer.tags().contains("buffer"));
            assertNotNull(buffer.versions().qgisVersion());
            assertTrue(buffer.versions().projVersion().matches("\\d+(\\.\\d+)+"), buffer.versions().projVersion());
            Map<String, ParameterDescriptor> byName = new LinkedHashMap<>();
            buffer.parameters().forEach(parameter -> byName.put(parameter.name(), parameter));

            ParameterDescriptor inputParameter = byName.get("INPUT");
            assertEquals(StandardParameterType.SOURCE, inputParameter.parameterType());
            assertTrue(inputParameter.required());
            assertNotNull(inputParameter.constraints().layerFilter());
            assertFalse(inputParameter.typeName().isBlank());
            assertFalse(inputParameter.typeDescription().isBlank());

            ParameterDescriptor distanceParameter = byName.get("DISTANCE");
            assertEquals(StandardParameterType.DISTANCE, distanceParameter.parameterType());
            assertEquals(Integer.valueOf(1), distanceParameter.constraints().numeric().dataType());
            assertEquals(Integer.valueOf(49), distanceParameter.constraints().numeric().defaultUnit());
            assertNotNull(distanceParameter.constraints().numeric().max());
            assertEquals(new ParameterValue.NumberValue(10), distanceParameter.defaultValue());

            ParameterDescriptor styleParameter = byName.get("END_CAP_STYLE");
            assertEquals(StandardParameterType.ENUM, styleParameter.parameterType());
            assertEquals(List.of("Round", "Flat", "Square"), styleParameter.enumValues());
            assertEquals(new ParameterValue.EnumValue(List.of(new ParameterValue.EnumChoice(0, "Round"))),
                    styleParameter.defaultValue());

            ParameterDescriptor outputParameter = byName.get("OUTPUT");
            assertEquals(StandardParameterType.SINK, outputParameter.parameterType());
            assertTrue(outputParameter.destination());
            assertEquals(SourceType.VECTOR_POLYGON, outputParameter.constraints().destinationSpec().dataType());
            assertTrue(outputParameter.constraints().destinationSpec().supportsAppend());
        }
    }

    @Test
    void fullProfileSeesPythonPluginProvidersWhenExecutableIsLaunchedDirectly() {
        assumeTrue("true".equalsIgnoreCase(System.getenv("QGIS_IT")),
                "set QGIS_IT=true to run the real QGIS integration test");

        QgisProcessRuntimeProperties properties = QgisProcessRuntimeProperties.builder()
                .profile(QgisProcessProfile.fullBuilder().build())
                .build();
        try (QgisRuntime runtime = new QgisProcessRuntime(properties);
             QgisAlgorithmService service = new QgisAlgorithmServiceImpl(runtime)) {

            List<AlgorithmSummary> algorithms = service.listAlgorithms();
            assertTrue(algorithms.stream().anyMatch(a -> a.provider().equals("qgis")),
                    "the qgis python provider should be visible in the full profile");
            assertTrue(algorithms.stream().anyMatch(a -> a.provider().equals("gdal")),
                    "the gdal python provider should be visible in the full profile");
            assertTrue(algorithms.size() > 400, "expected plugin providers to be listed, got " + algorithms.size());
        }
    }

    @Test
    void algorithmServiceWorksOnEmbeddedPyQgisWorkerRuntime() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv("QGIS_IT")),
                "set QGIS_IT=true to run the real QGIS integration test");

        PyQgisRuntimeProperties properties = PyQgisRuntimeProperties.builder()
                .profile(new PyQgisProfile("full", "worker full", 2, Duration.ofSeconds(120)))
                .build();
        try (QgisRuntime runtime = new PyQgisRuntime(properties);
             QgisAlgorithmService service = new QgisAlgorithmServiceImpl(runtime)) {

            List<AlgorithmSummary> algorithms = service.listAlgorithms();
            assertTrue(algorithms.size() > 400, "expected the worker to expose the full catalog, got " + algorithms.size());
            AlgorithmSummary beforeExecute = algorithms.stream()
                    .filter(descriptor -> descriptor.algorithmId().equals("native:centroids"))
                    .findFirst().orElseThrow();
            assertEquals("Centroids", beforeExecute.name());

            Path dir = Files.createTempDirectory("qgis-worker-algorithm-it");
            Path input = dir.resolve("in.geojson");
            Path output = dir.resolve("out.geojson");
            Files.writeString(input, "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\","
                    + "\"properties\":{\"id\":1},\"geometry\":{\"type\":\"Polygon\","
                    + "\"coordinates\":[[[0,0],[10,0],[10,10],[0,10],[0,0]]]}}]}");
            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("INPUT", input);
            parameters.put("OUTPUT", output);

            ExecutionResult result = service.execute(
                    new ExecutionRequest("native:centroids", "full", parameters));
            assertTrue(result.success(), () -> "execution failed: " + result.errorMessage());
            assertEquals("full", result.runtimeId());
            assertNotNull(result.outputs().get("OUTPUT"));
            assertTrue(Files.isRegularFile(output) && Files.size(output) > 0);

            AlgorithmDetails afterExecute = service.getAlgorithm("native:centroids");
            assertTrue(afterExecute.parameters().stream().anyMatch(p -> p.name().equals("INPUT") && p.required()));
            assertEquals(StandardParameterType.SOURCE,
                    afterExecute.parameters().stream().filter(p -> p.name().equals("INPUT")).findFirst().orElseThrow()
                            .parameterType());

            Path bufferOutput = dir.resolve("buffered.geojson");
            Map<String, Object> bufferParams = new LinkedHashMap<>();
            bufferParams.put("INPUT", input);
            bufferParams.put("DISTANCE", 2);
            bufferParams.put("END_CAP_STYLE", "Flat");
            bufferParams.put("OUTPUT", bufferOutput);
            ExecutionResult buffered = service.execute(new ExecutionRequest("native:buffer", "full", bufferParams));
            assertTrue(buffered.success(), () -> "worker buffer failed: " + buffered.errorMessage());
            assertTrue(Files.isRegularFile(bufferOutput) && Files.size(bufferOutput) > 0);

            AlgorithmDetails buffer = service.getAlgorithm("native:buffer");
            Map<String, ParameterDescriptor> byName = new LinkedHashMap<>();
            buffer.parameters().forEach(parameter -> byName.put(parameter.name(), parameter));

            ParameterDescriptor distanceParameter = byName.get("DISTANCE");
            assertEquals(StandardParameterType.DISTANCE, distanceParameter.parameterType());
            assertEquals(Integer.valueOf(1), distanceParameter.constraints().numeric().dataType());
            assertEquals(Integer.valueOf(49), distanceParameter.constraints().numeric().defaultUnit());
            assertEquals(new ParameterValue.NumberValue(10), distanceParameter.defaultValue());

            ParameterDescriptor styleParameter = byName.get("END_CAP_STYLE");
            assertEquals(StandardParameterType.ENUM, styleParameter.parameterType());
            assertEquals(List.of("Round", "Flat", "Square"), styleParameter.enumValues());
            assertEquals(new ParameterValue.EnumValue(List.of(new ParameterValue.EnumChoice(0, "Round"))),
                    styleParameter.defaultValue());

            ParameterDescriptor outputParameter = byName.get("OUTPUT");
            assertEquals(StandardParameterType.SINK, outputParameter.parameterType());
            assertEquals(SourceType.VECTOR_POLYGON, outputParameter.constraints().destinationSpec().dataType());
        }
    }

    @Test
    void structuredAndAdditionalParameterTypesExecuteOnRealQgis() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv("QGIS_IT")),
                "set QGIS_IT=true to run the real QGIS integration test");

        QgisProcessProfile nativeFast = QgisProcessProfile.nativeFastBuilder()
                .poolSize(2)
                .timeout(Duration.ofSeconds(180))
                .build();
        QgisProcessProfile full = QgisProcessProfile.fullBuilder()
                .poolSize(2)
                .timeout(Duration.ofSeconds(180))
                .build();
        QgisProcessRuntimeProperties nativeFastProps = QgisProcessRuntimeProperties.builder()
                .profile(nativeFast)
                .build();
        QgisProcessRuntimeProperties fullProps = QgisProcessRuntimeProperties.builder()
                .profile(full)
                .build();

        Path dir = Files.createTempDirectory("qgis-java-structured-it");
        Path vector = dir.resolve("in.geojson");
        Path vector2 = dir.resolve("in2.geojson");
        Path points = dir.resolve("points.geojson");
        String polygon = "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\","
                + "\"properties\":{\"id\":1,\"name\":\"a\"},\"geometry\":{\"type\":\"Polygon\","
                + "\"coordinates\":[[[0,0],[4,0],[4,4],[0,4],[0,0]]]}}]}";
        String polygon2 = "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\","
                + "\"properties\":{\"id\":2,\"name\":\"a\"},\"geometry\":{\"type\":\"Polygon\","
                + "\"coordinates\":[[[5,5],[9,5],[9,9],[5,9],[5,5]]]}}]}";
        String pointData = "{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"id\":1,\"v\":10},\"geometry\":{\"type\":\"Point\",\"coordinates\":[1,1]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"id\":2,\"v\":20},\"geometry\":{\"type\":\"Point\",\"coordinates\":[2,2]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"id\":3,\"v\":30},\"geometry\":{\"type\":\"Point\",\"coordinates\":[3,3]}}]}";
        Files.writeString(vector, polygon);
        Files.writeString(vector2, polygon2);
        Files.writeString(points, pointData);

        Path raster = dir.resolve("in.tif");

        try (QgisRuntime nativeFastRuntime = new QgisProcessRuntime(nativeFastProps);
             QgisRuntime fullRuntime = new QgisProcessRuntime(fullProps);
             QgisAlgorithmService service = new QgisAlgorithmServiceImpl(Map.of(
                     "native-fast", nativeFastRuntime, "full", fullRuntime))) {

            Map<String, Object> constant = new LinkedHashMap<>();
            constant.put("EXTENT", "0,4,0,4");
            constant.put("TARGET_CRS", "EPSG:4326");
            constant.put("PIXEL_SIZE", 1);
            constant.put("NUMBER", 5);
            constant.put("OUTPUT_TYPE", 0);
            constant.put("OUTPUT", raster);
            assertSuccess(service, "native:createconstantrasterlayer", "native-fast", constant, raster);

            // 1) matrix: flattened JSON list is accepted by native:reclassifybytable.
            Map<String, Object> reclass = new LinkedHashMap<>();
            reclass.put("INPUT_RASTER", raster);
            reclass.put("RASTER_BAND", 1);
            reclass.put("TABLE", List.of(List.of(0, 10, 1)));
            reclass.put("OUTPUT", dir.resolve("reclass.tif"));
            assertSuccess(service, "native:reclassifybytable", "native-fast", reclass, dir.resolve("reclass.tif"));

            // 2) fields_mapping: list of objects with name/type/expression.
            Map<String, Object> refactor = new LinkedHashMap<>();
            refactor.put("INPUT", vector);
            refactor.put("FIELDS_MAPPING", List.of(Map.of("name", "id2", "type", 2, "expression", "\"id\"")));
            refactor.put("OUTPUT", dir.resolve("refactor.geojson"));
            assertSuccess(service, "native:refactorfields", "native-fast", refactor, dir.resolve("refactor.geojson"));

            // 3) aggregates: list of objects with name/type/input/aggregate.
            Map<String, Object> aggregate = new LinkedHashMap<>();
            aggregate.put("INPUT", vector);
            aggregate.put("AGGREGATES", List.of(Map.of("name", "cnt", "type", 2, "input", "id", "aggregate", "count")));
            aggregate.put("OUTPUT", dir.resolve("aggregate.geojson"));
            assertSuccess(service, "native:aggregate", "native-fast", aggregate, dir.resolve("aggregate.geojson"));

            // 4) dxf layers + static-string enum (ENCODING expects the label, not the index).
            Map<String, Object> dxf = new LinkedHashMap<>();
            dxf.put("CRS", "EPSG:4326");
            dxf.put("ENCODING", "CP936");
            dxf.put("EXPORT_LINES_WITH_ZERO_WIDTH", false);
            dxf.put("FORCE_2D", false);
            dxf.put("LAYERS", List.of(Map.of("layer", vector.toString())));
            dxf.put("MTEXT", true);
            dxf.put("OUTPUT", dir.resolve("out.dxf"));
            dxf.put("SELECTED_FEATURES_ONLY", false);
            dxf.put("SYMBOLOGY_MODE", 0);
            dxf.put("SYMBOLOGY_SCALE", 1000000);
            dxf.put("USE_LAYER_TITLE", false);
            assertSuccess(service, "native:dxfexport", "native-fast", dxf, dir.resolve("out.dxf"));

            // 5) alignrasterlayers: input/output file objects.
            Path aligned = dir.resolve("aligned.tif");
            Map<String, Object> align = new LinkedHashMap<>();
            align.put("REFERENCE_LAYER", raster);
            align.put("LAYERS", List.of(Map.of("inputFile", raster.toString(), "outputFile", aligned.toString())));
            ExecutionResult alignResult = service.execute(new ExecutionRequest("native:alignrasters", "native-fast", align));
            assertTrue(alignResult.success(), () -> "alignrasters failed: " + alignResult.errorMessage());
            assertTrue(Files.isRegularFile(aligned) && Files.size(aligned) > 0);

            // 6) tininputlayers objects.
            Map<String, Object> tin = new LinkedHashMap<>();
            tin.put("SOURCE_DATA", List.of(Map.of("source", vector.toString(), "type", 0, "attributeIndex", -1)));
            tin.put("MESH_FORMAT", 0);
            tin.put("OUTPUT_MESH", dir.resolve("out.2dm"));
            assertSuccess(service, "native:tinmeshcreation", "native-fast", tin, dir.resolve("out.2dm"));

            // 7) vectortilewriterlayers objects.
            Map<String, Object> tiles = new LinkedHashMap<>();
            tiles.put("LAYERS", List.of(Map.of("layer", vector.toString())));
            tiles.put("OUTPUT", dir.resolve("tiles.mbtiles"));
            assertSuccess(service, "native:writevectortiles_mbtiles", "native-fast", tiles, dir.resolve("tiles.mbtiles"));

            // 8) CRS parameter.
            Map<String, Object> reproject = new LinkedHashMap<>();
            reproject.put("INPUT", vector);
            reproject.put("TARGET_CRS", "EPSG:3857");
            reproject.put("OUTPUT", dir.resolve("reproject.geojson"));
            assertSuccess(service, "native:reprojectlayer", "native-fast", reproject, dir.resolve("reproject.geojson"));

            // 9) multilayer parameter.
            Map<String, Object> merge = new LinkedHashMap<>();
            merge.put("LAYERS", List.of(vector.toString(), vector2.toString()));
            merge.put("OUTPUT", dir.resolve("merged.geojson"));
            assertSuccess(service, "native:mergevectorlayers", "native-fast", merge, dir.resolve("merged.geojson"));

            // 10) field parameter with parent-layer dependency.
            Map<String, Object> autoField = new LinkedHashMap<>();
            autoField.put("INPUT", vector);
            autoField.put("FIELD_NAME", "auto");
            autoField.put("GROUP_FIELDS", "name");
            autoField.put("OUTPUT", dir.resolve("autofield.geojson"));
            assertSuccess(service, "native:addautoincrementalfield", "native-fast", autoField,
                    dir.resolve("autofield.geojson"));

            // 11) band parameter on a raster algorithm.
            Map<String, Object> aspect = new LinkedHashMap<>();
            aspect.put("INPUT", raster);
            aspect.put("BAND", 1);
            aspect.put("OUTPUT", dir.resolve("aspect.tif"));
            assertSuccess(service, "gdal:aspect", "full", aspect, dir.resolve("aspect.tif"));

            // 12) relief colors typed value (serialized to the QGIS plugin's string format).
            Map<String, Object> relief = new LinkedHashMap<>();
            relief.put("INPUT", raster);
            relief.put("Z_FACTOR", 1);
            relief.put("AUTO_COLORS", false);
            relief.put("COLORS", List.of(new ParameterValue.ReliefColor(0, 100, 0, 0, 0),
                    new ParameterValue.ReliefColor(100, 200, 255, 255, 255)));
            relief.put("OUTPUT", dir.resolve("relief.tif"));
            assertSuccess(service, "qgis:relief", "full", relief, dir.resolve("relief.tif"));

            // 13) IDW interpolation data typed value.
            Map<String, Object> idw = new LinkedHashMap<>();
            idw.put("INTERPOLATION_DATA", List.of(
                    new ParameterValue.InterpolationSource(points.toString(), 0, 1, 0)));
            idw.put("DISTANCE_COEFFICIENT", 2);
            idw.put("EXTENT", "0,4,0,4");
            idw.put("PIXEL_SIZE", 1);
            idw.put("OUTPUT", dir.resolve("idw.tif"));
            assertSuccess(service, "qgis:idwinterpolation", "full", idw, dir.resolve("idw.tif"));

            // Typed constraints from real help for a structured parameter.
            AlgorithmDetails refactorDescriptor = service.getAlgorithm("native:refactorfields");
            ParameterDescriptor mapping = refactorDescriptor.parameters().stream()
                    .filter(parameter -> parameter.name().equals("FIELDS_MAPPING"))
                    .findFirst()
                    .orElseThrow();
            assertEquals(StandardParameterType.FIELDS_MAPPING, mapping.parameterType());
            assertEquals("INPUT", mapping.constraints().dependency().parentLayer());
        }
    }

    private static void assertSuccess(
            QgisAlgorithmService service,
            String algorithmId,
            String runtimeId,
            Map<String, Object> parameters,
            Path expectedOutput) throws Exception {
        ExecutionResult result = service.execute(new ExecutionRequest(algorithmId, runtimeId, parameters));
        assertTrue(result.success(), () -> algorithmId + " failed: " + result.errorMessage()
                + "; raw=" + (result.raw() == null ? "null" : result.raw().stderr()));
        assertTrue(Files.exists(expectedOutput) && Files.size(expectedOutput) > 0,
                () -> algorithmId + " did not produce " + expectedOutput);
    }

}
