package org.lzz.gdal.runtime;

import org.lzz.gdal.runtime.algorithm.GdalCmdDescriptor;
import org.lzz.gdal.runtime.algorithm.GdalCmdService;
import org.lzz.gdal.runtime.algorithm.catalog.GdalOptionDescriptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * End-to-end test of the typed GDAL command catalog against a real GDAL CLI installation.
 * Enabled with GDAL_IT=true.
 */
class GdalCmdServiceIT {

    @TempDir
    Path tempDir;

    @Test
    void executesCatalogCommandsAndDescribesOptions() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv("GDAL_IT")),
                "set GDAL_IT=true to run the real GDAL catalog integration test");

        Path geojson = tempDir.resolve("points.geojson");
        Files.writeString(geojson, "{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"id\":1},\"geometry\":{\"type\":\"Point\","
                + "\"coordinates\":[116.4,39.9]}}]}");
        Path sourceTif = tempDir.resolve("src.tif");
        Path translatedTif = tempDir.resolve("translated.tif");
        Path converted = tempDir.resolve("converted.geojson");

        try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.defaults());
             GdalCmdService service = new GdalCmdService(runtime)) {
            assertTrue(service.version().startsWith("3."), service.version());
            assertTrue(service.catalog().size() >= 30);

            GdalCmdResult created = service.execute("raster.create", Map.of(
                    "output", sourceTif, "outsize", "2 2", "bands", 1,
                    "a_srs", "EPSG:4326", "a_ullr", "116 40 117 39"));
            assertTrue(created.success(), () -> "raster.create failed: " + created.stderr());

            GdalCmdResult rasterInfo = service.execute("gdalinfo",
                    Map.of("input", sourceTif, "stats", true));
            assertTrue(rasterInfo.success(), () -> "gdalinfo failed: " + rasterInfo.stderr());
            assertTrue(rasterInfo.stdout().contains("\"driverShortName\":\"GTiff\""), rasterInfo.stdout());
            assertTrue(rasterInfo.stdout().contains("\"bands\""), rasterInfo.stdout());

            GdalCmdResult vectorInfo = service.execute("ogrinfo",
                    Map.of("input", geojson, "all_layers", true, "summary_only", true));
            assertTrue(vectorInfo.success(), () -> "ogrinfo failed: " + vectorInfo.stderr());
            assertTrue(vectorInfo.stdout().contains("\"driverShortName\":\"GeoJSON\""), vectorInfo.stdout());

            GdalCmdResult drivers = service.execute("drivers.raster", Map.of());
            assertTrue(drivers.success(), () -> "drivers.raster failed: " + drivers.stderr());
            assertTrue(drivers.stdout().contains("GTiff"), drivers.stdout());

            GdalCmdResult identify = service.execute("dataset.identify",
                    Map.of("paths", List.of(sourceTif)));
            assertTrue(identify.success(), () -> "dataset.identify failed: " + identify.stderr());
            assertTrue(identify.stdout().contains("GTiff"), identify.stdout());

            GdalCmdResult srs = service.execute("srs.info", Map.of("srs", "EPSG:4326"));
            assertTrue(srs.success(), () -> "srs.info failed: " + srs.stderr());
            assertTrue(srs.stdout().contains("WGS 84"), srs.stdout());

            GdalCmdResult convertedRaster = service.execute("raster.translate", Map.of(
                    "input", sourceTif, "output", translatedTif, "format", "GTiff",
                    "creation_options", Map.of("COMPRESS", "LZW")));
            assertTrue(convertedRaster.success(), () -> "raster.translate failed: " + convertedRaster.stderr());
            assertTrue(Files.isRegularFile(translatedTif));

            GdalCmdResult convertedVector = service.execute("vector.convert", Map.of(
                    "source", geojson, "target", converted, "format", "GeoJSON", "where", "id = 1"));
            assertTrue(convertedVector.success(), () -> "vector.convert failed: " + convertedVector.stderr());
            assertTrue(Files.readString(converted).contains("\"id\":1"), Files.readString(converted));

            List<GdalOptionDescriptor> declared = service.describeOptions("gdalinfo");
            assertTrue(declared.stream().anyMatch(o -> o.name().equals("input")
                    && o.source() == GdalCmdDescriptor.Source.DECLARED));

            List<GdalOptionDescriptor> declaredTranslate = service.describeOptions("raster.translate");
            assertTrue(declaredTranslate.stream().anyMatch(o -> o.name().equals("input")
                    && o.source() == GdalCmdDescriptor.Source.DECLARED));

            List<GdalOptionDescriptor> jsonUsage = service.describeOptions("raster.mosaic");
            assertTrue(jsonUsage.stream().anyMatch(o -> o.name().equals("output")
                    && o.source() == GdalCmdDescriptor.Source.JSON_USAGE), jsonUsage::toString);

            assertEquals(0, service.execute("gdalinfo", Map.of("input", sourceTif)).exitCode());
            GdalCmdResult raw = runtime.run("gdalinfo", "--version");
            assertTrue(raw.success(), raw.stderr());
        }
    }
}
