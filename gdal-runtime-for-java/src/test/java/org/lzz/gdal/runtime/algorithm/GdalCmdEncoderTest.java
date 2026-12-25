package org.lzz.gdal.runtime.algorithm;

import org.lzz.gdal.runtime.GdalException;
import org.lzz.gdal.runtime.algorithm.GdalCmdDescriptor;
import org.lzz.gdal.runtime.algorithm.catalog.GdalCmdCatalog;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GdalCmdEncoderTest {

    private static GdalCmdDescriptor descriptor(String id) {
        return GdalCmdCatalog.load("3.13.3").find(id).orElseThrow();
    }

    private static void assertPrefix(String prefix, Runnable action) {
        GdalException error = assertThrows(GdalException.class, action::run);
        assertTrue(error.getMessage().startsWith(prefix), error.getMessage());
    }

    @Test
    void emitsOptionsBeforePositionalArgumentsAndHonorsBooleanDefaults() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("input", Path.of("data.tif"));
        params.put("stats", true);
        params.put("approx_stats", false);
        params.put("config", Map.of("GDAL_CACHEMAX", "128"));

        assertEquals(List.of("-json", "-stats", "--config", "GDAL_CACHEMAX=128", "data.tif"),
                GdalCmdEncoder.encode(descriptor("gdalinfo"), params));
    }

    @Test
    void encodesRepeatedFlagsListArgumentsAndEnumDefaults() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("input", "in.tif");
        params.put("output", "out.tif");
        params.put("format", "COG");
        params.put("bands", List.of(1, 2));
        params.put("creation_options", Map.of("COMPRESS", "LZW"));
        params.put("extra_args", List.of("-co", "BLOCKSIZE=512"));

        assertEquals(List.of("-of", "COG", "-b", "1", "-b", "2", "-co", "COMPRESS=LZW",
                "-co", "BLOCKSIZE=512", "in.tif", "out.tif"),
                GdalCmdEncoder.encode(descriptor("raster.translate"), params));
    }

    @Test
    void validatesEnumChoicesAndValueTypes() {
        assertEquals(List.of("-o", "PROJJSON", "EPSG:4326"),
                GdalCmdEncoder.encode(descriptor("srs.info"), Map.of("srs", "EPSG:4326")));

        assertPrefix("CMD_PARAM_INVALID", () -> GdalCmdEncoder.encode(descriptor("srs.info"),
                Map.of("srs", "EPSG:4326", "output", "UNKNOWN_FORMAT")));
        assertPrefix("CMD_PARAM_INVALID", () -> GdalCmdEncoder.encode(descriptor("raster.create"),
                Map.of("output", "out.tif", "bands", "not-a-number")));
        assertPrefix("CMD_PARAM_INVALID", () -> GdalCmdEncoder.encode(descriptor("gdalinfo"),
                Map.of("input", "a.tif", "stats", "maybe")));
        assertPrefix("CMD_PARAM_INVALID", () -> GdalCmdEncoder.encode(descriptor("gdalinfo"),
                Map.of("input", "a.tif", "config", List.of("NO_EQUALS_SIGN"))));
    }

    @Test
    void rejectsUnknownAndMissingParameters() {
        assertPrefix("CMD_PARAM_UNKNOWN", () -> GdalCmdEncoder.encode(descriptor("gdalinfo"),
                Map.of("input", "a.tif", "typo", "x")));
        assertPrefix("CMD_PARAM_MISSING", () -> GdalCmdEncoder.encode(descriptor("gdalinfo"),
                Map.of()));
        assertPrefix("CMD_PARAM_MISSING", () -> GdalCmdEncoder.encode(descriptor("raster.contour"),
                Map.of("input", "a.tif", "output", "b.shp")));
    }

    @Test
    void splitsMultiTokenOptionsAccordingToArity() {
        assertEquals(List.of("-outsize", "2", "2", "-a_ullr", "116", "40", "117", "39", "out.tif"),
                GdalCmdEncoder.encode(descriptor("raster.create"), Map.of(
                        "output", "out.tif", "outsize", "2 2", "a_ullr", "116 40 117 39")));
        assertPrefix("CMD_PARAM_INVALID", () -> GdalCmdEncoder.encode(descriptor("raster.create"),
                Map.of("output", "out.tif", "outsize", "2")));
    }

    @Test
    void encodesPositionalListsInDeclarationOrder() {
        assertEquals(List.of("-separate", "out.vrt", "a.tif", "b.tif"),
                GdalCmdEncoder.encode(descriptor("raster.build_vrt"),
                        Map.of("output", "out.vrt", "inputs", List.of("a.tif", "b.tif"),
                                "separate", true)));
    }
}
