package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawEnvironmentVersions;
import org.lzz.qgis.runtime.raw.RawOutput;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.runtime.api.RuntimeProfile;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared fixture: four independent runtimes with overlapping algorithm availability.
 */
final class TestFixtures {

    record TestProfile(String id, String description, int poolSize, Duration timeout) implements RuntimeProfile {
    }

    private TestFixtures() {
    }

    static FakeQgisRuntime singleRuntime() {
        FakeQgisRuntime runtime = new FakeQgisRuntime(new TestProfile("full", "", 2, Duration.ofSeconds(120)));
        runtime.addHelp(bufferHelp());
        return runtime;
    }

    static RawAlgorithmEntry bufferEntry() {
        return new RawAlgorithmEntry(
                "native:buffer", "native", "Buffer", "Vector geometry", "Buffers a layer",
                List.of("buffer", "distance"), false, true, false,
                "https://docs.example/native:buffer", true);
    }

    static Map<String, FakeQgisRuntime> runtimes() {
        FakeQgisRuntime nativeFast = new FakeQgisRuntime(new TestProfile("native-fast", "", 6, Duration.ofSeconds(30)));
        nativeFast.addAlgorithms(bufferEntry(), FakeQgisRuntime.entry("native:centroids"));

        FakeQgisRuntime full = new FakeQgisRuntime(new TestProfile("full", "", 2, Duration.ofSeconds(120)));
        full.addAlgorithms(bufferEntry(),
                FakeQgisRuntime.entry("native:centroids"),
                FakeQgisRuntime.entry("qgis:foo"),
                FakeQgisRuntime.entry("grass:r.watershed"));

        FakeQgisRuntime gdalOnly = new FakeQgisRuntime(new TestProfile("gdal-only", "", 2, Duration.ofSeconds(60)));
        gdalOnly.addAlgorithms(FakeQgisRuntime.entry("gdal:translate"));

        FakeQgisRuntime hydrology = new FakeQgisRuntime(new TestProfile("hydrology", "", 1, Duration.ofSeconds(120)));
        hydrology.addAlgorithms(FakeQgisRuntime.entry("grass:r.watershed"));

        Map<String, FakeQgisRuntime> result = new LinkedHashMap<>();
        for (FakeQgisRuntime runtime : List.of(nativeFast, full, gdalOnly, hydrology)) {
            runtime.addHelp(bufferHelp());
            runtime.addHelp(new RawAlgorithmHelp("grass:r.watershed", "Watershed", "Raster analysis", "Watershed",
                    List.of(), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
            runtime.addHelp(new RawAlgorithmHelp("gdal:translate", "Translate", "Raster conversions", "Translate",
                    List.of(), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
            runtime.addHelp(new RawAlgorithmHelp("qgis:foo", "Foo", "Custom", "Foo", List.of(), List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
            runtime.addHelp(new RawAlgorithmHelp("native:centroids", "Centroids", "Vector geometry", "Centroids",
                    List.of(new RawParameter("INPUT", "source", "Input layer", true, null, List.of(), false, false, List.of(), Map.of(), Map.of(), "", "")),
                    List.of(), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
            result.put(runtime.profile().id(), runtime);
        }
        return result;
    }

    static RawAlgorithmHelp bufferHelp() {
        List<RawParameter> parameters = List.of(
                new RawParameter("INPUT", "source", "Input layer", true, null, List.of(), false, false,
                        List.of("Path to a vector layer"), Map.of("kind", "vector"),
                        Map.of("data_types", List.of(5), "allow_multiple", false),
                        "Vector Features", "A vector feature parameter."),
                new RawParameter("DISTANCE", "distance", "Distance", true, 10, List.of(), false, false, List.of(), Map.of(), Map.of(), "", ""),
                new RawParameter("END_CAP_STYLE", "enum", "End cap style", true, 0,
                        List.of("Round", "Flat", "Square"), false, false, List.of(), Map.of(), Map.of(), "", ""),
                new RawParameter("DISSOLVE", "boolean", "Dissolve result", false, false, List.of(), false, false, List.of(), Map.of(), Map.of(), "", ""),
                new RawParameter("OUTPUT", "sink", "Buffered", true, null, List.of(), false, true, List.of(), Map.of(), Map.of(), "", ""));
        List<RawOutput> outputs = List.of(new RawOutput("OUTPUT", "Buffered", "outputVector"));
        RawProviderEntry provider = new RawProviderEntry(
                "native", "QGIS (native c++)", "QGIS (native c++)", null, true, true, 0,
                "tif", "gpkg", List.of("tif", "vrt"), List.of("gpkg", "geojson"), List.of("gpkg", "csv"), true);
        RawEnvironmentVersions versions = new RawEnvironmentVersions(
                "3.44.15-Solothurn", "abc123", "5.15.13", "3.12.16", "3.13.3", "3.15.0-CAPI-1.21.0", "9.8.1");
        return new RawAlgorithmHelp("native:buffer", "Buffer", "Vector geometry", "Buffers a layer",
                parameters, outputs,
                List.of("buffer", "distance"), false, true, false,
                "https://docs.example/native:buffer", true,
                List.of("regenerates_primary_key_in_some_scenarios"), provider, versions);
    }
}
