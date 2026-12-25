package org.lzz.qgis.runtime;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.runtime.raw.RawPluginEntry;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntime;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessProfile;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntimeProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QgisProcessRuntimeTest {

    private static final String LIST_JSON = "{\"qgis_version\":\"3.44.0-stub\",\"providers\":{"
            + "\"native\":{\"algorithms\":{"
            + "\"native:buffer\":{\"name\":\"Buffer\",\"group\":\"Vector geometry\",\"short_description\":\"Buffers a layer\",\"tags\":[\"buffer\",\"distance\"],\"deprecated\":false,"
            + "\"can_cancel\":true,\"has_known_issues\":false,\"help_url\":\"https://docs.example/native:buffer\",\"requires_matching_crs\":true},"
            + "\"native:centroids\":{\"name\":\"Centroids\",\"group\":\"Vector geometry\",\"short_description\":\"Creates centroids\",\"tags\":[],\"deprecated\":true,"
            + "\"can_cancel\":false,\"has_known_issues\":true,\"help_url\":null,\"requires_matching_crs\":false}}},"
            + "\"qgis\":{\"algorithms\":{\"qgis:foo\":{\"name\":\"Foo\",\"group\":\"Custom\",\"short_description\":\"Does foo\",\"tags\":[],\"deprecated\":false,"
            + "\"can_cancel\":false,\"has_known_issues\":false,\"help_url\":\"  \",\"requires_matching_crs\":false}}}}}";

    private static final String HELP_JSON = "{\"algorithm_details\":{\"id\":\"native:buffer\",\"name\":\"Buffer\",\"group\":\"Vector geometry\",\"short_description\":\"Buffers a layer\","
            + "\"tags\":[\"buffer\",\"distance\"],\"deprecated\":false,\"can_cancel\":true,\"has_known_issues\":false,"
            + "\"help_url\":\"https://docs.qgis.org/native-buffer\",\"requires_matching_crs\":true,"
            + "\"documentation_flags\":[\"regenerates_primary_key_in_some_scenarios\"]},"
            + "\"provider_details\":{\"name\":\"QGIS (native c++)\",\"long_name\":\"QGIS (native c++)\",\"version\":null,"
            + "\"is_active\":true,\"can_be_activated\":true,\"default_raster_file_extension\":\"tif\","
            + "\"default_vector_file_extension\":\"gpkg\",\"supported_output_raster_extensions\":[\"tif\",\"vrt\"],"
            + "\"supported_output_vector_extensions\":[\"gpkg\",\"geojson\"],"
            + "\"supported_output_table_extensions\":[\"gpkg\",\"csv\"],\"supports_non_file_based_output\":true},"
            + "\"qgis_version\":\"3.44.15-Solothurn\",\"qgis_code_revision\":\"44b4ef05178\",\"qt_version\":\"5.15.13\","
            + "\"python_version\":\"3.12.14\",\"gdal_version\":\"3.13.3\",\"geos_version\":\"3.15.0-CAPI-1.21.0\","
            + "\"proj_version\":\"Rel. 9.8.1, April 10th, 2026\",\"parameters\":{"
            + "\"INPUT\":{\"type\":{\"id\":\"source\",\"name\":\"Vector Features\",\"description\":\"A vector feature parameter.\"},\"description\":\"Input layer\",\"optional\":false,\"default_value\":null,\"is_advanced\":false,\"is_destination\":false},"
            + "\"DISTANCE\":{\"type\":{\"id\":\"distance\"},\"description\":\"Distance\",\"optional\":false,\"default_value\":10,\"is_advanced\":false,\"is_destination\":false},"
            + "\"END_CAP_STYLE\":{\"type\":{\"id\":\"enum\"},\"description\":\"End cap style\",\"optional\":false,\"default_value\":0,\"available_options\":{\"0\":\"Round\",\"1\":\"Flat\",\"2\":\"Square\"},\"is_advanced\":false,\"is_destination\":false},"
            + "\"DISSOLVE\":{\"type\":{\"id\":\"boolean\"},\"description\":\"Dissolve\",\"optional\":true,\"default_value\":false,\"is_advanced\":true,\"is_destination\":false},"
            + "\"OUTPUT\":{\"type\":{\"id\":\"sink\"},\"description\":\"Buffered\",\"optional\":false,\"default_value\":null,\"is_advanced\":false,\"is_destination\":true}},"
            + "\"outputs\":{\"OUTPUT\":{\"description\":\"Buffered\",\"type\":\"outputVector\"}}}";

    private static final String PLUGINS_JSON = "{\"plugins\":{\"processing\":{\"loaded\":true},\"myplugin\":{\"loaded\":false}}}";
    private static final String RUN_JSON = "{\"results\":{\"OUTPUT\":\"C:/tmp/out.gpkg\"}}";

    @TempDir
    Path tempDir;

    private QgisProcessRuntimeProperties properties(Path executable, QgisProcessProfile profile) {
        return QgisProcessRuntimeProperties.builder().qgisProcess(executable).profile(profile).build();
    }

    private QgisProcessProfile profile(String id) {
        return QgisProcessProfile.builder(id).description("test").poolSize(1).timeout(Duration.ofSeconds(20)).build();
    }

    @Test
    void listsAlgorithmsFromProviderJson() throws IOException {
        Path stub = StubScripts.echoing(tempDir, "qgis-list", LIST_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            List<RawAlgorithmEntry> entries = runtime.listAlgorithms();
            assertEquals(3, entries.size());
            RawAlgorithmEntry buffer = entries.stream().filter(e -> e.algorithmId().equals("native:buffer")).findFirst().orElseThrow();
            assertEquals("native", buffer.provider());
            assertEquals("Buffer", buffer.name());
            assertEquals("Vector geometry", buffer.group());
            assertEquals("Buffers a layer", buffer.description());
            assertEquals(List.of("buffer", "distance"), buffer.tags());
            assertFalse(buffer.deprecated());
            assertTrue(buffer.canCancel());
            assertFalse(buffer.hasKnownIssues());
            assertEquals("https://docs.example/native:buffer", buffer.helpUrl());
            assertTrue(buffer.requiresMatchingCrs());
            RawAlgorithmEntry centroids = entries.stream().filter(e -> e.algorithmId().equals("native:centroids")).findFirst().orElseThrow();
            assertTrue(centroids.deprecated());
            assertFalse(centroids.canCancel());
            assertTrue(centroids.hasKnownIssues());
            assertNull(centroids.helpUrl());
            RawAlgorithmEntry foo = entries.stream().filter(e -> e.algorithmId().equals("qgis:foo")).findFirst().orElseThrow();
            assertNull(foo.helpUrl(), "blank help_url is normalized to null");
            assertTrue(entries.stream().anyMatch(e -> e.algorithmId().equals("qgis:foo") && e.provider().equals("qgis")));
        }
    }

    @Test
    void listsProvidersWithMetadataAndAlgorithmCounts() throws IOException {
        String json = "{\"providers\":{"
                + "\"native\":{\"name\":\"QGIS (native c++)\",\"long_name\":\"QGIS (native c++)\","
                + "\"version\":null,\"is_active\":true,\"can_be_activated\":true,"
                + "\"algorithms\":{\"native:a\":{\"name\":\"A\"},\"native:b\":{\"name\":\"B\"}},"
                + "\"default_raster_file_extension\":\"tif\",\"default_vector_file_extension\":\"gpkg\","
                + "\"supported_output_raster_extensions\":[\"tif\",\"vrt\"],"
                + "\"supported_output_vector_extensions\":[\"gpkg\",\"geojson\"],"
                + "\"supported_output_table_extensions\":[\"gpkg\",\"csv\"],"
                + "\"supports_non_file_based_output\":true},"
                + "\"grass\":{\"name\":\"GRASS\",\"long_name\":\"GRASS (8.5.0)\",\"version\":\"8.5.0\","
                + "\"is_active\":true,\"can_be_activated\":false,\"algorithms\":{}},"
                + "\"empty\":{\"name\":\"Empty\"}}}";
        Path stub = StubScripts.echoing(tempDir, "qgis-providers", json);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            List<RawProviderEntry> providers = runtime.listProviders();
            assertEquals(3, providers.size());
            RawProviderEntry nativeProvider = providers.stream()
                    .filter(provider -> provider.providerId().equals("native")).findFirst().orElseThrow();
            assertEquals("QGIS (native c++)", nativeProvider.name());
            assertEquals("QGIS (native c++)", nativeProvider.longName());
            assertNull(nativeProvider.version());
            assertTrue(nativeProvider.active());
            assertTrue(nativeProvider.canBeActivated());
            assertEquals(2, nativeProvider.algorithmCount());
            assertEquals("tif", nativeProvider.defaultRasterFileExtension());
            assertEquals("gpkg", nativeProvider.defaultVectorFileExtension());
            assertEquals(List.of("tif", "vrt"), nativeProvider.supportedOutputRasterExtensions());
            assertEquals(List.of("gpkg", "geojson"), nativeProvider.supportedOutputVectorExtensions());
            assertEquals(List.of("gpkg", "csv"), nativeProvider.supportedOutputTableExtensions());
            assertTrue(nativeProvider.supportsNonFileBasedOutput());

            RawProviderEntry grass = providers.stream()
                    .filter(provider -> provider.providerId().equals("grass")).findFirst().orElseThrow();
            assertEquals("8.5.0", grass.version());
            assertFalse(grass.canBeActivated());
            assertEquals(0, grass.algorithmCount());

            RawProviderEntry empty = providers.stream()
                    .filter(provider -> provider.providerId().equals("empty")).findFirst().orElseThrow();
            assertEquals("Empty", empty.longName());
            assertFalse(empty.active());
            assertEquals(0, empty.algorithmCount());
            assertNull(empty.defaultRasterFileExtension());
            assertTrue(empty.supportedOutputVectorExtensions().isEmpty());
            assertFalse(empty.supportsNonFileBasedOutput());
        }

        Path missingProviders = StubScripts.echoing(tempDir, "qgis-no-providers", "{}");
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(missingProviders, profile("fast")))) {
            ExecutionException error = assertThrows(ExecutionException.class, () -> runtime.listProviders());
            assertTrue(error.getMessage().startsWith("PROTOCOL_ERROR"), error.getMessage());
        }
    }

    @Test
    void listsAlgorithmsExcludingProviders() throws IOException {
        Path stub = StubScripts.echoing(tempDir, "qgis-list", LIST_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            List<RawAlgorithmEntry> withoutNative = runtime.listAlgorithms( Set.of("native"));
            assertEquals(1, withoutNative.size());
            assertEquals("qgis:foo", withoutNative.get(0).algorithmId());
            assertEquals("qgis", withoutNative.get(0).provider());

            assertTrue(runtime.listAlgorithms( Set.of("native", "qgis")).isEmpty());
            assertEquals(3, runtime.listAlgorithms( Set.of("missing")).size());
            assertEquals(3, runtime.listAlgorithms( Set.of()).size());
        }
    }

    @Test
    void streamingListParserHandlesNestedFieldsAndExcludesBeforeMaterializing() throws IOException {
        String json = "{\"extra\":{\"nested\":[1,2]},\"providers\":{"
                + "\"grass\":{\"name\":\"GRASS\",\"algorithms\":{\"grass:r\":{\"name\":\"R\",\"extra\":{\"a\":1},"
                + "\"tags\":[\"terrain\",\"hydro\"],\"deprecated\":true}}},"
                + "\"native\":{\"algorithms\":{\"native:a\":{\"name\":\"A\",\"group\":\"G\"}}}}}";
        Path stub = StubScripts.echoing(tempDir, "qgis-nested-list", json);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            List<RawAlgorithmEntry> filtered = runtime.listAlgorithms( Set.of("grass"));
            assertEquals(1, filtered.size());
            assertEquals("native:a", filtered.get(0).algorithmId());
            assertEquals("A", filtered.get(0).name());
            assertEquals("G", filtered.get(0).group());

            List<RawAlgorithmEntry> all = runtime.listAlgorithms();
            assertEquals(2, all.size());
            RawAlgorithmEntry grass = all.stream().filter(e -> e.algorithmId().equals("grass:r")).findFirst().orElseThrow();
            assertEquals(List.of("terrain", "hydro"), grass.tags());
            assertTrue(grass.deprecated());
        }
    }

    @Test
    void invalidExcludedProvidersAreRejectedAndMissingProvidersIsProtocolError() throws IOException {
        Path stub = StubScripts.echoing(tempDir, "qgis-list", LIST_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            java.util.Set<String> withNull = new java.util.LinkedHashSet<>();
            withNull.add("native");
            withNull.add(null);
            ExecutionException nullError = assertThrows(ExecutionException.class,
                    () -> runtime.listAlgorithms( withNull));
            assertTrue(nullError.getMessage().startsWith("PARAM_INVALID"), nullError.getMessage());
            ExecutionException blankError = assertThrows(ExecutionException.class,
                    () -> runtime.listAlgorithms( Set.of(" ")));
            assertTrue(blankError.getMessage().startsWith("PARAM_INVALID"), blankError.getMessage());
        }

        Path broken = StubScripts.echoing(tempDir, "qgis-broken-list", "{}");
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(broken, profile("fast")))) {
            ExecutionException error = assertThrows(ExecutionException.class,
                    () -> runtime.listAlgorithms());
            assertTrue(error.getMessage().startsWith("PROTOCOL_ERROR"), error.getMessage());
            assertTrue(error.getMessage().contains("providers"), error.getMessage());
        }
    }

    @Test
    void rejectsUnsafeAlgorithmAndPluginIds() throws IOException {
        Path stub = StubScripts.echoing(tempDir, "qgis-list", LIST_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            assertPrefix("PARAM_INVALID", () -> runtime.getAlgorithmHelp( "--version"));
            assertPrefix("PARAM_INVALID", () -> runtime.execute( "--no-python", Map.of()));
            assertPrefix("PARAM_INVALID", () -> runtime.enablePlugin( "--help"));
            assertPrefix("PARAM_INVALID", () -> runtime.getAlgorithmHelp( "native:buffer\n"));
            assertPrefix("PARAM_INVALID", () -> runtime.execute( "native:bad id", Map.of()));
        }
    }

    @Test
    void rejectsMissingResultsAndMalformedOrTrailingJson() throws IOException {
        Path emptyObject = StubScripts.echoing(tempDir, "qgis-empty", "{}");
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(emptyObject, profile("fast")))) {
            assertPrefix("PROTOCOL_ERROR", () -> runtime.execute( "native:buffer", Map.of()));
            assertTrue(runtime.listPlugins().isEmpty());
        }

        Path array = StubScripts.echoing(tempDir, "qgis-array", "[]");
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(array, profile("fast")))) {
            assertPrefix("PROTOCOL_ERROR", () -> runtime.listPlugins());
        }

        Path trailing = StubScripts.echoing(tempDir, "qgis-trailing", "{} {}");
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(trailing, profile("fast")))) {
            assertPrefix("PROTOCOL_ERROR", () -> runtime.listPlugins());
        }
    }

    private static void assertPrefix(String prefix, org.junit.jupiter.api.function.Executable action) {
        ExecutionException error = assertThrows(ExecutionException.class, action);
        assertTrue(error.getMessage().startsWith(prefix), error.getMessage());
    }

    @Test
    void parsesHelpMetadata() throws IOException {
        Path stub = StubScripts.echoing(tempDir, "qgis-help", HELP_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            RawAlgorithmHelp help = runtime.getAlgorithmHelp( "native:buffer");
            assertEquals("native:buffer", help.algorithmId());
            assertEquals("Buffer", help.name());
            assertEquals(5, help.parameters().size());
            Map<String, RawParameter> byName = new LinkedHashMap<>();
            help.parameters().forEach(p -> byName.put(p.name(), p));

            assertTrue(byName.get("INPUT").required());
            assertEquals("source", byName.get("INPUT").type());
            assertNull(byName.get("INPUT").defaultValue());
            assertTrue(byName.get("DISTANCE").required());
            assertEquals(10, ((Number) byName.get("DISTANCE").defaultValue()).intValue());
            assertEquals(List.of("Round", "Flat", "Square"), byName.get("END_CAP_STYLE").enumValues());
            assertFalse(byName.get("DISSOLVE").required());
            assertTrue(byName.get("DISSOLVE").advanced());
            assertTrue(byName.get("OUTPUT").destination());
            assertEquals(1, help.outputs().size());
            assertEquals("outputVector", help.outputs().get(0).type());

            assertEquals(List.of("buffer", "distance"), help.tags());
            assertFalse(help.deprecated());
            assertTrue(help.canCancel());
            assertFalse(help.hasKnownIssues());
            assertEquals("https://docs.qgis.org/native-buffer", help.helpUrl());
            assertTrue(help.requiresMatchingCrs());
            assertEquals(List.of("regenerates_primary_key_in_some_scenarios"), help.documentationFlags());

            RawParameter input = byName.get("INPUT");
            assertEquals("Vector Features", input.typeName());
            assertEquals("A vector feature parameter.", input.typeDescription());

            assertEquals("native", help.providerDetails().providerId());
            assertEquals("QGIS (native c++)", help.providerDetails().longName());
            assertEquals("tif", help.providerDetails().defaultRasterFileExtension());
            assertEquals("gpkg", help.providerDetails().defaultVectorFileExtension());
            assertEquals(List.of("gpkg", "geojson"), help.providerDetails().supportedOutputVectorExtensions());
            assertTrue(help.providerDetails().supportsNonFileBasedOutput());
            assertEquals(0, help.providerDetails().algorithmCount(), "help provider details carry no algorithm count");

            assertEquals("3.44.15-Solothurn", help.versions().qgisVersion());
            assertEquals("44b4ef05178", help.versions().qgisCodeRevision());
            assertEquals("5.15.13", help.versions().qtVersion());
            assertEquals("3.12.14", help.versions().pythonVersion());
            assertEquals("3.13.3", help.versions().gdalVersion());
            assertEquals("3.15.0-CAPI-1.21.0", help.versions().geosVersion());
            assertEquals("9.8.1", help.versions().projVersion(), "proj_version is normalized to numeric version");
        }
    }

    @Test
    void preservesRawConstraintMetadataInHelp() throws IOException {
        String json = "{\"algorithm_details\":{\"id\":\"native:buffer\",\"name\":\"Buffer\","
                + "\"group\":\"Vector\",\"short_description\":\"Buffers\"},\"parameters\":{"
                + "\"INPUT\":{\"type\":{\"id\":\"source\",\"name\":\"Vector Features\","
                + "\"description\":\"A vector feature parameter.\","
                + "\"acceptable_values\":[\"Path to a vector layer\"],\"metadata\":{\"kind\":\"vector\"}},"
                + "\"description\":\"Input\",\"optional\":false,\"default_value\":null,"
                + "\"is_advanced\":false,\"is_destination\":false,"
                + "\"raw_definition\":{\"parameter_type\":\"source\",\"data_types\":[5],"
                + "\"nested\":{\"keys\":[1,2]},\"nothing\":null}},\"parameters_out\":{}}}";
        Path stub = StubScripts.echoing(tempDir, "qgis-help-raw", json);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            RawAlgorithmHelp help = runtime.getAlgorithmHelp( "native:buffer");
            RawParameter input = help.parameters().get(0);
            assertEquals("source", input.type());
            assertEquals("Vector Features", input.typeName());
            assertEquals("A vector feature parameter.", input.typeDescription());
            assertEquals(List.of("Path to a vector layer"), input.acceptableValues());
            assertEquals("vector", input.metadata().get("kind"));
            assertEquals(List.of(5), input.rawDefinition().get("data_types"));
            assertEquals(List.of(1, 2), ((Map<?, ?>) input.rawDefinition().get("nested")).get("keys"));
            assertNull(input.rawDefinition().get("nothing"));
            assertThrows(UnsupportedOperationException.class,
                    () -> input.rawDefinition().put("x", "y"));
            @SuppressWarnings("rawtypes")
            List nestedList = (List) input.rawDefinition().get("data_types");
            assertThrows(UnsupportedOperationException.class, () -> nestedList.add(9));
        }
    }

    @Test
    void executeSendsStdinJsonAndReadsResults() throws IOException {
        Path argsLog = tempDir.resolve("args.txt");
        Path stdinLog = tempDir.resolve("stdin.txt");
        Path stub = StubScripts.executing(tempDir, "qgis-run", argsLog, stdinLog, RUN_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("INPUT", "C:/tmp/in.geojson");
            params.put("DISTANCE", 5);
            RawExecutionResult result = runtime.execute( "native:buffer", params);

            assertTrue(result.success());
            assertEquals(0, result.exitCode());
            assertEquals("fast", result.profileId());
            assertEquals("native:buffer", result.algorithmId());
            assertEquals("C:/tmp/out.gpkg", result.outputs().get("OUTPUT"));
            assertNull(result.errorMessage());
            assertTrue(Files.readString(argsLog).contains("run native:buffer - --json"));
            String stdin = Files.readString(stdinLog, StandardCharsets.UTF_8);
            assertTrue(stdin.contains("\"inputs\""));
            assertTrue(stdin.contains("\"INPUT\":\"C:/tmp/in.geojson\""));
            assertTrue(stdin.contains("\"DISTANCE\":5"));
        }
    }

    @Test
    void executeFailureIsReturnedAsResult() throws IOException {
        Path stub = StubScripts.failing(tempDir, "qgis-fail", "Algorithm native:missing not found!");
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            RawExecutionResult result = runtime.execute( "native:missing", Map.of());
            assertFalse(result.success());
            assertEquals(1, result.exitCode());
            assertFalse(result.timedOut());
            assertTrue(result.errorMessage().contains("not found"), result.errorMessage());
        }
    }

    @Test
    void executeTimeoutKillsProcessAndThrows() throws IOException {
        Path stub = StubScripts.slow(tempDir, "qgis-slow", RUN_JSON);
        QgisProcessProfile impatient = QgisProcessProfile.builder("fast").poolSize(1).timeout(Duration.ofMillis(800)).build();
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, impatient))) {
            long start = System.nanoTime();
            ExecutionException error = assertThrows(ExecutionException.class,
                    () -> runtime.execute( "native:buffer", Map.of()));
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            assertTrue(error.getMessage().startsWith("EXEC_TIMEOUT"), error.getMessage());
            assertTrue(elapsedMs < 4000, "timeout should terminate the stub quickly, took " + elapsedMs + " ms");
        }
    }

    @Test
    void enablePluginInvokesCliAndListsPlugins() throws IOException {
        Path argsLog = tempDir.resolve("args.txt");
        Path stub = StubScripts.loggingAndEchoing(tempDir, "qgis-plugins", argsLog, PLUGINS_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")))) {
            List<RawPluginEntry> plugins = runtime.listPlugins();
            assertEquals(2, plugins.size());
            assertTrue(plugins.stream().anyMatch(p -> p.pluginId().equals("processing") && p.loaded()));

            runtime.enablePlugin( "myplugin");
            String args = Files.readString(argsLog);
            assertTrue(args.contains("plugins enable myplugin"), args);
        }
    }

    @Test
    void profileArgsAndPluginsNoneArePassedBeforeCommand() throws IOException {
        Path argsLog = tempDir.resolve("args.txt");
        Path stub = StubScripts.loggingAndEchoing(tempDir, "qgis-args", argsLog, LIST_JSON);
        QgisProcessProfile noPlugins = QgisProcessProfile.builder("native-fast")
                .args("--no-python")
                .plugins(QgisProcessProfile.PluginsMode.NONE)
                .poolSize(1)
                .build();
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, noPlugins))) {
            runtime.listAlgorithms();
            String args = Files.readString(argsLog);
            assertTrue(args.contains("--no-python"), args);
            assertTrue(args.contains("--skip-loading-plugins"), args);
            assertTrue(args.indexOf("--no-python") < args.indexOf("list"), args);
            assertTrue(args.indexOf("--skip-loading-plugins") < args.indexOf("list"), args);
        }
    }

    @Test
    void defaultsSynthesizeDefaultProfile() throws IOException {
        Path stub = StubScripts.echoing(tempDir, "qgis-default", LIST_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(QgisProcessRuntimeProperties.builder().qgisProcess(stub).build())) {
            assertEquals("default", runtime.profile().id());
            assertEquals(3, runtime.listAlgorithms().size());
        }
    }

    @Test
    void closedRuntimeRejectsNewWork() throws IOException {
        Path stub = StubScripts.echoing(tempDir, "qgis-closed", LIST_JSON);
        QgisProcessRuntime runtime = new QgisProcessRuntime(properties(stub, profile("fast")));
        runtime.close();
        ExecutionException error = assertThrows(ExecutionException.class, () -> runtime.listAlgorithms());
        assertTrue(error.getMessage().startsWith("RUNTIME_CLOSED"), error.getMessage());
    }

    @Test
    void predefinedBuildersCoverTheFourFlagCombinationsAndStayCustomizable() throws IOException {
        QgisProcessProfile full = QgisProcessProfile.fullBuilder().build();
        assertEquals("full", full.id());
        assertTrue(full.args().isEmpty());
        assertTrue(full.python());
        assertEquals(QgisProcessProfile.PluginsMode.ALL, full.plugins());

        QgisProcessProfile noPython = QgisProcessProfile.noPythonBuilder().build();
        assertEquals("no-python", noPython.id());
        assertTrue(noPython.args().isEmpty(), "python switch is derived from the python property, not stored in args");
        assertFalse(noPython.python());
        assertEquals(QgisProcessProfile.PluginsMode.ALL, noPython.plugins());

        QgisProcessProfile skipPlugins = QgisProcessProfile.skipPluginsBuilder().build();
        assertEquals("skip-plugins", skipPlugins.id());
        assertTrue(skipPlugins.args().isEmpty());
        assertTrue(skipPlugins.python());
        assertEquals(QgisProcessProfile.PluginsMode.NONE, skipPlugins.plugins());

        QgisProcessProfile nativeFast = QgisProcessProfile.nativeFastBuilder()
                .description("custom description")
                .poolSize(9)
                .timeout(Duration.ofSeconds(45))
                .build();
        assertEquals("native-fast", nativeFast.id());
        assertEquals("custom description", nativeFast.description());
        assertTrue(nativeFast.args().isEmpty());
        assertFalse(nativeFast.python());
        assertEquals(QgisProcessProfile.PluginsMode.NONE, nativeFast.plugins());
        assertEquals(9, nativeFast.poolSize());
        assertEquals(Duration.ofSeconds(45), nativeFast.timeout());

        Path argsLog = tempDir.resolve("preset-args.txt");
        Path stub = StubScripts.loggingAndEchoing(tempDir, "qgis-preset", argsLog, LIST_JSON);
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(
                QgisProcessRuntimeProperties.builder().qgisProcess(stub).profile(nativeFast).build())) {
            runtime.listAlgorithms();
            String args = Files.readString(argsLog);
            assertTrue(args.contains("--no-python"), args);
            assertTrue(args.contains("--skip-loading-plugins"), args);
            assertTrue(args.contains("list --json"), args);
            assertTrue(args.indexOf("--no-python") < args.indexOf("list"), args);
            assertTrue(args.indexOf("--skip-loading-plugins") < args.indexOf("list"), args);
        }
    }

    @Test
    void pythonSwitchAloneAppendsNoPythonAndDeduplicatesExplicitArgs() throws IOException {
        Path argsLog = tempDir.resolve("python-args.txt");
        Path stub = StubScripts.loggingAndEchoing(tempDir, "qgis-python", argsLog, LIST_JSON);
        QgisProcessProfile pythonOff = QgisProcessProfile.builder("python-off")
                .python(false)
                .args("--verbose")
                .poolSize(1)
                .build();
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(
                QgisProcessRuntimeProperties.builder().qgisProcess(stub).profile(pythonOff).build())) {
            runtime.listAlgorithms();
            String args = Files.readString(argsLog);
            assertTrue(args.contains("--no-python"), args);
            assertFalse(args.contains("--skip-loading-plugins"), args);
            assertTrue(args.contains("--verbose"), args);
        }

        Path dedupeLog = tempDir.resolve("dedupe-args.txt");
        Path dedupeStub = StubScripts.loggingAndEchoing(tempDir, "qgis-dedupe", dedupeLog, LIST_JSON);
        QgisProcessProfile explicit = QgisProcessProfile.builder("explicit")
                .args("--no-python")
                .python(false)
                .poolSize(1)
                .build();
        try (QgisProcessRuntime runtime = new QgisProcessRuntime(
                QgisProcessRuntimeProperties.builder().qgisProcess(dedupeStub).profile(explicit).build())) {
            runtime.listAlgorithms();
            String args = Files.readString(dedupeLog);
            assertEquals(1, args.split("--no-python", -1).length - 1, args);
        }
    }

    @Test
    void runtimePropertiesEnableAutoFallbackByDefault() {
        assertTrue(QgisProcessRuntimeProperties.defaults().autoFallback());
        assertTrue(QgisProcessRuntimeProperties.builder().build().autoFallback());
        assertFalse(QgisProcessRuntimeProperties.builder().autoFallback(false).build().autoFallback());
    }

    @Test
    void explicitMissingExecutableFailsFastWhenAutoFallbackIsDisabled() {
        ExecutionException error = assertThrows(ExecutionException.class,
                () -> new QgisProcessRuntime(QgisProcessRuntimeProperties.builder()
                        .qgisProcess(tempDir.resolve("nope"))
                        .autoFallback(false)
                        .build()));
        assertTrue(error.getMessage().startsWith("ENV_NOT_FOUND"), error.getMessage());
    }
}
