package org.lzz.gdal.runtime.algorithm.catalog;

import org.lzz.gdal.runtime.algorithm.GdalCmdDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalOutputType;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GdalCmdCatalogTest {

    @Test
    void loadsTypedDeclarationsForAllCapabilityGroups() {
        GdalCmdCatalog catalog = GdalCmdCatalog.load("3.13.3");
        assertTrue(catalog.size() >= 30, "size=" + catalog.size());
        assertEquals("3.13.3", catalog.gdalVersion());
        assertTrue(catalog.groups().containsAll(List.of(
                "probe", "crs", "raster", "vector", "management", "multidimensional", "pipeline")));

        for (GdalCmdDescriptor command : catalog.list()) {
            assertFalse(command.parameters().isEmpty(), command.id() + " has no parameters");
            assertTrue(command.parameters().stream()
                    .anyMatch(p -> p.type() == GdalParameterType.RAW_ARGS), command.id() + " lacks extra_args");
            assertFalse(command.outputs().isEmpty(), command.id() + " has no declared outputs");
        }
    }

    @Test
    void filtersVersionSpecificCommands() {
        GdalCmdCatalog modern = GdalCmdCatalog.load("3.13.3");
        GdalCmdCatalog older = GdalCmdCatalog.load("3.12.0");
        assertTrue(modern.find("dataset.identify").isPresent());
        assertTrue(modern.find("vsi.list").isPresent());
        assertTrue(older.find("dataset.identify").isEmpty());
        assertTrue(older.find("vsi.list").isEmpty());
        assertTrue(older.find("gdalinfo").isPresent());
    }

    @Test
    void exposesParameterTypesFlagsAndOutputs() {
        GdalCmdDescriptor translate = GdalCmdCatalog.load("3.13.3")
                .find("raster.translate").orElseThrow();

        GdalParameterDescriptor input = translate.parameter("input").orElseThrow();
        assertEquals(GdalParameterType.DATASET, input.type());
        assertTrue(input.required());
        assertEquals(null, input.cliFlag());

        GdalParameterDescriptor format = translate.parameter("format").orElseThrow();
        assertEquals(GdalParameterType.STRING, format.type());
        assertEquals("-of", format.cliFlag());

        GdalParameterDescriptor creationOptions = translate.parameter("creation_options").orElseThrow();
        assertEquals(GdalParameterType.KEY_VALUE_MAP, creationOptions.type());
        assertEquals("-co", creationOptions.cliFlag());
        assertTrue(creationOptions.repeated());

        assertEquals(GdalOutputType.RASTER_DATASET, translate.outputs().get(0).type());
    }

    @Test
    void rejectsDuplicateIds() {
        GdalCmdDescriptor descriptor = GdalCmdCatalog.load("3.13.3").find("gdalinfo").orElseThrow();
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> GdalCmdCatalog.of(List.of(descriptor, descriptor), "3.13.3"));
    }

    @Test
    void withCommandsExtendsAndOverridesWithoutMutatingOriginal() {
        GdalCmdCatalog base = GdalCmdCatalog.load("3.13.3");
        GdalCmdDescriptor original = base.find("gdalinfo").orElseThrow();
        GdalCmdDescriptor custom = new GdalCmdDescriptor(
                "custom.probe", "custom", "Custom probe", "Application specific command", "gdalinfo",
                List.of(),
                List.of(GdalParameterDescriptor.positional("input", GdalParameterType.DATASET, true, "Input")),
                List.of(new org.lzz.gdal.runtime.algorithm.descriptor.GdalOutputDescriptor(
                        "INFO", GdalOutputType.JSON, "JSON output")),
                GdalCmdDescriptor.Source.DECLARED, null, null);
        GdalCmdDescriptor override = new GdalCmdDescriptor(
                original.id(), "probe", "Overridden gdalinfo", "Overridden description",
                original.tool(), original.toolPrefix(), original.parameters(), original.outputs(),
                original.source(), original.url(), original.minGdalVersion());

        GdalCmdCatalog extended = base.withCommands(custom);
        assertEquals(base.size() + 1, extended.size());
        assertEquals(base.gdalVersion(), extended.gdalVersion());
        assertTrue(extended.find("custom.probe").isPresent());
        assertTrue(extended.find("gdalinfo").isPresent());
        assertTrue(base.find("custom.probe").isEmpty(), "original snapshot must stay unchanged");
        assertEquals(extended.size(), extended.withCommands().size(), "empty merge keeps the snapshot");

        GdalCmdCatalog overridden = base.withCommands(override);
        assertEquals(base.size(), overridden.size(), "same id replaces in place");
        assertEquals("Overridden gdalinfo", overridden.find("gdalinfo").orElseThrow().name());
        assertEquals(original.name(), base.find("gdalinfo").orElseThrow().name());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> base.withCommands(java.util.Arrays.asList((GdalCmdDescriptor) null)));
    }
}
