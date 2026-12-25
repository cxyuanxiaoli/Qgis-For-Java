package org.lzz.gdal.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * End-to-end test of the raw GDAL runtime against a real GDAL command line installation. Disabled unless
 * GDAL_IT=true is set.
 */
class GdalRuntimeIT {

    @TempDir
    Path tempDir;

    @Test
    void runsRealGdalTools() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv("GDAL_IT")),
                "set GDAL_IT=true to run the real GDAL integration test");

        try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.defaults())) {
            List<String> tools = runtime.listTools();
            assertTrue(tools.containsAll(List.of("gdalinfo", "gdalwarp", "ogr2ogr")), "tools=" + tools);

            GdalCmdResult version = runtime.run("gdalinfo", List.of("--version"));
            assertTrue(version.success(), () -> "gdalinfo failed: " + version.stderr());
            assertTrue(version.stdout().contains("GDAL"), version.stdout());

            Path input = tempDir.resolve("in.geojson");
            Path output = tempDir.resolve("out.geojson");
            Files.writeString(input, "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\","
                    + "\"properties\":{\"id\":1},\"geometry\":{\"type\":\"Point\",\"coordinates\":[116.4,39.9]}}]}");

            GdalCmdResult converted = runtime.run("ogr2ogr",
                    List.of("-f", "GeoJSON", output.toString(), input.toString()));
            assertTrue(converted.success(), () -> "ogr2ogr failed: " + converted.stderr());
            assertTrue(Files.isRegularFile(output) && Files.size(output) > 0);
            assertTrue(!converted.stderr().contains("GDAL_DATA"), "GDAL_DATA should be wired: " + converted.stderr());

            GdalCmdResult info = runtime.run("ogrinfo", List.of("-so", "-al", output.toString()));
            assertTrue(info.success(), () -> "ogrinfo failed: " + info.stderr());
            assertTrue(info.stdout().contains("Feature Count") || info.stdout().contains("Layer name"),
                    info.stdout());

            Path sourceTif = tempDir.resolve("src.tif");
            Path warpedTif = tempDir.resolve("warped.tif");
            GdalCmdResult created = runtime.run("gdal_create",
                    List.of("-outsize", "2", "2", "-bands", "1", "-a_srs", "EPSG:4326",
                            "-a_ullr", "116", "40", "117", "39", sourceTif.toString()));
            assertTrue(created.success(), () -> "gdal_create failed: " + created.stderr());
            GdalCmdResult warped = runtime.run("gdalwarp",
                    List.of("-t_srs", "EPSG:3857", sourceTif.toString(), warpedTif.toString()));
            assertTrue(warped.success(), () -> "gdalwarp failed: " + warped.stderr());
            GdalCmdResult rasterInfo = runtime.run("gdalinfo", List.of("-json", warpedTif.toString()));
            assertTrue(rasterInfo.success(), () -> "gdalinfo failed: " + rasterInfo.stderr());
            assertTrue(rasterInfo.stdout().contains("3857"), rasterInfo.stdout());
        }
    }
}
