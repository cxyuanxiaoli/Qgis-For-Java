package org.lzz.gdal.runtime;

import org.lzz.gdal.runtime.algorithm.GdalCmdDescriptor;
import org.lzz.gdal.runtime.algorithm.GdalCmdService;
import org.lzz.gdal.runtime.algorithm.catalog.GdalCmdCatalog;
import org.lzz.gdal.runtime.algorithm.catalog.GdalOptionDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalOutputDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalOutputType;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;


import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GdalCmdServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void executesCatalogCommandThroughRawRuntimeAndPreservesRawInterface() throws Exception {
        Path bin = tempDir.resolve("bin");
        Files.createDirectories(bin);
        Path argsLog = tempDir.resolve("args.log");
        GdalStubTools.loggingArgs(bin, "gdalinfo", argsLog, "GDAL 3.13.3 \"Iowa City\", released 2026/08/13");

        try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.builder()
                .gdalBin(bin).autoFallback(false).build());
             GdalCmdService service = new GdalCmdService(runtime)) {
            assertEquals("3.13.3", service.version());
            assertTrue(service.catalog().find("dataset.identify").isPresent());
            assertTrue(service.catalog().size() >= 30);

            GdalCmdResult result = service.execute("gdalinfo", Map.of("input", "a.tif", "stats", true));
            assertTrue(result.success(), result.stderr());
            String recorded = Files.readString(argsLog).trim();
            assertTrue(recorded.contains("-json"), recorded);
            assertTrue(recorded.contains("-stats"), recorded);
            assertTrue(recorded.contains("a.tif"), recorded);

            GdalCmdResult raw = runtime.run("gdalinfo", "--version");
            assertTrue(raw.success(), raw.stderr());
        }
    }

    @Test
    void describesDeclaredOptionsWhenJsonUsageIsUnavailable() throws Exception {
        Path bin = tempDir.resolve("bin");
        Files.createDirectories(bin);
        Path argsLog = tempDir.resolve("args.log");
        GdalStubTools.loggingArgs(bin, "gdalinfo", argsLog, "GDAL 3.13.3, released 2026/08/13");

        try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.builder()
                .gdalBin(bin).autoFallback(false).build());
             GdalCmdService service = new GdalCmdService(runtime)) {
            List<GdalOptionDescriptor> options = service.describeOptions("gdalinfo");
            assertTrue(options.stream().anyMatch(o -> o.name().equals("input")
                    && o.type().equals("DATASET") && o.required()
                    && o.source() == GdalCmdDescriptor.Source.DECLARED));
            assertTrue(options.stream().anyMatch(o -> o.name().equals("stats")
                    && o.description().contains("statistics")));
        }
    }

    @Test
    void rejectsUnknownCommandId() throws Exception {
        Path bin = tempDir.resolve("bin");
        Files.createDirectories(bin);
        GdalStubTools.loggingArgs(bin, "gdalinfo", tempDir.resolve("args.log"), "GDAL 3.13.3");

        try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.builder()
                .gdalBin(bin).autoFallback(false).build());
             GdalCmdService service = new GdalCmdService(runtime)) {
            GdalException error = org.junit.jupiter.api.Assertions.assertThrows(GdalException.class,
                    () -> service.execute("does.not.exist", Map.of()));
            assertTrue(error.getMessage().startsWith("CMD_NOT_FOUND"), error.getMessage());
        }
    }

    @Test
    void executesInjectedCustomCatalogCommand() throws Exception {
        Path bin = tempDir.resolve("bin");
        Files.createDirectories(bin);
        Path argsLog = tempDir.resolve("args.log");
        GdalStubTools.loggingArgs(bin, "gdalinfo", argsLog, "GDAL 3.13.3, released 2026/08/13");

        GdalCmdDescriptor custom = new GdalCmdDescriptor(
                "custom.gdalinfo", "custom", "Custom gdalinfo", "Runs gdalinfo with selected flags",
                "gdalinfo", List.of(),
                List.of(
                        GdalParameterDescriptor.positional("input", GdalParameterType.DATASET, true, "Input dataset"),
                        GdalParameterDescriptor.flag("json", "-json", "Emit JSON"),
                        new GdalParameterDescriptor("extra_args", GdalParameterType.RAW_ARGS, null,
                                false, false, null, List.of(), null, "Additional raw arguments", 1)),
                List.of(new GdalOutputDescriptor("INFO", GdalOutputType.JSON, "gdalinfo JSON")),
                GdalCmdDescriptor.Source.DECLARED, null, null);
        GdalCmdCatalog customCatalog = GdalCmdCatalog.of(List.of(custom), "3.13.3");

        try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.builder()
                .gdalBin(bin).autoFallback(false).build());
             GdalCmdService service = new GdalCmdService(runtime, customCatalog)) {
            assertEquals(1, service.catalog().size());
            assertTrue(service.catalog().find("custom.gdalinfo").isPresent());
            assertFalse(service.catalog().find("gdalinfo").isPresent(), "injected catalog replaces the built-in one");

            GdalCmdResult result = service.execute("custom.gdalinfo",
                    Map.of("input", "a.tif", "json", true, "extra_args", List.of("-nomd")));
            assertTrue(result.success(), result.stderr());
            String recorded = Files.readString(argsLog).trim();
            assertTrue(recorded.contains("-json"), recorded);
            assertTrue(recorded.contains("-nomd"), recorded);
            assertTrue(recorded.contains("a.tif"), recorded);

            List<GdalOptionDescriptor> options = service.describeOptions("custom.gdalinfo");
            assertTrue(options.stream().anyMatch(o -> o.name().equals("input") && o.required()
                    && o.source() == GdalCmdDescriptor.Source.DECLARED));
            assertTrue(options.stream().anyMatch(o -> o.name().equals("json")));

            GdalException missing = assertThrows(GdalException.class,
                    () -> service.execute("gdalinfo", Map.of("input", "a.tif")));
            assertTrue(missing.getMessage().startsWith("CMD_NOT_FOUND"), missing.getMessage());
            assertTrue(missing.getMessage().contains("custom.gdalinfo"), missing.getMessage());
        }
    }

    @Test
    void nullCatalogFallsBackToBuiltInDeclarations() throws Exception {
        Path bin = tempDir.resolve("bin");
        Files.createDirectories(bin);
        GdalStubTools.loggingArgs(bin, "gdalinfo", tempDir.resolve("args.log"), "GDAL 3.13.3");

        try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.builder()
                .gdalBin(bin).autoFallback(false).build());
             GdalCmdService service = new GdalCmdService(runtime, null)) {
            assertTrue(service.catalog().size() >= 30, "size=" + service.catalog().size());
            assertTrue(service.catalog().find("raster.warp").isPresent());
        }
    }
}
