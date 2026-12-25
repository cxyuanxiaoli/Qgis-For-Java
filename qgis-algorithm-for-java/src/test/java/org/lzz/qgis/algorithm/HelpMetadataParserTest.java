package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawOutput;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.algorithm.catalog.HelpMetadataParser;
import org.lzz.qgis.algorithm.descriptor.OutputDescriptor;
import org.lzz.qgis.algorithm.descriptor.OutputType;
import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterValue;
import org.lzz.qgis.algorithm.descriptor.SourceType;
import org.lzz.qgis.algorithm.descriptor.StandardParameterType;
import org.lzz.qgis.algorithm.descriptor.UnknownParameterType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HelpMetadataParserTest {

    @Test
    void parsesTypedParametersAndConstraintsFromRawDefinitions() {
        List<RawParameter> rawParameters = List.of(
                raw("INPUT", "source", true, null, List.of(), Map.of("data_types", List.of(5))),
                raw("DISTANCE", "distance", false, 10, List.of(), Map.of(
                        "min", 0, "max", 100, "data_type", 1, "default_unit", 49)),
                raw("COUNT", "number", true, 5, List.of(), Map.of("data_type", 0, "min", 0, "max", 10)),
                raw("END_CAP_STYLE", "enum", false, 0, List.of("Round", "Flat", "Square"), Map.of(
                        "options", List.of("Round", "Flat", "Square"), "allow_multiple", false)),
                raw("LAYERS", "multilayer", false, null, List.of(), Map.of(
                        "layer_type", 3, "min_inputs", 1)),
                raw("FIELD", "field", false, null, List.of(), Map.of(
                        "data_type", 0, "allow_multiple", true, "default_to_all_fields", false,
                        "parent_layer", "INPUT")),
                raw("BAND", "band", false, null, List.of(), Map.of(
                        "allow_multiple", false, "parent_layer", "INPUT")),
                raw("FILE", "file", false, null, List.of(), Map.of(
                        "behavior", 0, "filefilter", "All files (*.*)", "extension", "csv")),
                raw("OUT", "fileDestination", false, null, List.of(), Map.of(
                        "file_filter", "CSV files (*.csv)", "create_by_default", true,
                        "supports_non_file_outputs", false)),
                raw("SINK", "sink", false, null, List.of(), Map.of(
                        "data_type", 5, "create_by_default", true, "supports_append", true,
                        "supports_non_file_outputs", true)),
                raw("TABLE", "matrix", false, null, List.of(), Map.of(
                        "headers", List.of("Minimum", "Maximum", "Value"), "rows", 1,
                        "fixed_number_rows", false)),
                raw("CURVE", "geometry", false, null, List.of(), Map.of(
                        "geometrytypes", List.of(1), "multipart", true)),
                raw("BACKGROUND_COLOR", "color", false, "#ffffff", List.of(), Map.of(
                        "opacityEnabled", true)),
                raw("MAP", "layoutitem", false, null, List.of(), Map.of(
                        "item_type", 65639, "parent_layout", "LAYOUT")),
                raw("OPERATION", "coordinateoperation", false, null, List.of(), Map.of(
                        "source_crs_parameter_name", "INPUT", "dest_crs_parameter_name", "TARGET_CRS")),
                raw("RANGE", "range", false, "0,255", List.of(), Map.of("data_type", 0)),
                raw("CUSTOM", "my_plugin_type", false, null, List.of(), Map.of()));

        RawAlgorithmHelp help = new RawAlgorithmHelp("native:typed", "Typed", "Test", "Typed test",
                rawParameters,
                List.of(new RawOutput("OUTPUT", "Out", "outputVector"),
                        new RawOutput("FUTURE", "Future", "futureOutput")), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY);

        Map<String, ParameterDescriptor> byName = new LinkedHashMap<>();
        HelpMetadataParser.parseParameters(help).forEach(parameter -> byName.put(parameter.name(), parameter));

        ParameterDescriptor input = byName.get("INPUT");
        assertEquals(StandardParameterType.SOURCE, input.parameterType());
        assertTrue(input.required());
        assertEquals(Set.of(SourceType.VECTOR), input.constraints().layerFilter().dataTypes());

        ParameterDescriptor distance = byName.get("DISTANCE");
        assertEquals(StandardParameterType.DISTANCE, distance.parameterType());
        assertFalse(distance.required(), "parameters with a default are not required");
        assertEquals(0.0, distance.constraints().numeric().min());
        assertEquals(100.0, distance.constraints().numeric().max());
        assertEquals(1, distance.constraints().numeric().dataType());
        assertEquals(49, distance.constraints().numeric().defaultUnit());
        assertEquals(new ParameterValue.NumberValue(10), distance.defaultValue());

        ParameterDescriptor count = byName.get("COUNT");
        assertFalse(count.required(), "QGIS optional flag and default value make the parameter non-required");
        assertEquals(0, count.constraints().numeric().dataType());
        assertEquals(new ParameterValue.NumberValue(5), count.defaultValue());

        ParameterDescriptor style = byName.get("END_CAP_STYLE");
        assertEquals(StandardParameterType.ENUM, style.parameterType());
        assertEquals(List.of("Round", "Flat", "Square"), style.enumValues());
        assertFalse(style.constraints().enumOptions().allowMultiple());
        assertEquals(new ParameterValue.EnumValue(List.of(new ParameterValue.EnumChoice(0, "Round"))),
                style.defaultValue());

        ParameterDescriptor layers = byName.get("LAYERS");
        assertEquals(SourceType.RASTER, layers.constraints().layerFilter().layerType());
        assertEquals(1, layers.constraints().layerFilter().minInputs());

        ParameterDescriptor field = byName.get("FIELD");
        assertEquals(0, field.constraints().fieldFilter().dataType());
        assertTrue(field.constraints().fieldFilter().allowMultiple());
        assertEquals("INPUT", field.constraints().fieldFilter().parentLayer());

        ParameterDescriptor band = byName.get("BAND");
        assertFalse(band.constraints().fieldFilter().allowMultiple());
        assertEquals("INPUT", band.constraints().fieldFilter().parentLayer());

        ParameterDescriptor file = byName.get("FILE");
        assertEquals(0, file.constraints().fileSpec().behavior());
        assertEquals("All files (*.*)", file.constraints().fileSpec().filter());
        assertEquals("csv", file.constraints().fileSpec().extension());

        ParameterDescriptor fileDestination = byName.get("OUT");
        assertEquals("CSV files (*.csv)", fileDestination.constraints().fileSpec().filter());
        assertTrue(fileDestination.constraints().fileSpec().createByDefault());
        assertFalse(fileDestination.constraints().fileSpec().supportsNonFileOutputs());

        ParameterDescriptor sink = byName.get("SINK");
        assertEquals(SourceType.VECTOR, sink.constraints().destinationSpec().dataType());
        assertTrue(sink.constraints().destinationSpec().supportsAppend());
        assertTrue(sink.constraints().destinationSpec().supportsNonFileOutputs());

        ParameterDescriptor table = byName.get("TABLE");
        assertEquals(List.of("Minimum", "Maximum", "Value"), table.constraints().matrix().headers());
        assertEquals(1, table.constraints().matrix().rows());
        assertFalse(table.constraints().matrix().fixedNumberRows());
        assertNull(table.defaultValue());

        ParameterDescriptor curve = byName.get("CURVE");
        assertEquals(List.of(1), curve.constraints().geometry().geometryTypes());
        assertTrue(curve.constraints().geometry().multipart());

        ParameterDescriptor color = byName.get("BACKGROUND_COLOR");
        assertTrue(color.constraints().color().opacityEnabled());
        assertEquals(new ParameterValue.ColorValue("#ffffff"), color.defaultValue());

        ParameterDescriptor layoutItem = byName.get("MAP");
        assertEquals("LAYOUT", layoutItem.constraints().dependency().parentLayout());

        ParameterDescriptor operation = byName.get("OPERATION");
        assertEquals("INPUT", operation.constraints().dependency().sourceCrsParameter());
        assertEquals("TARGET_CRS", operation.constraints().dependency().destCrsParameter());

        ParameterDescriptor range = byName.get("RANGE");
        assertEquals(0, range.constraints().numeric().dataType());
        assertEquals(new ParameterValue.RangeValue(0, 255), range.defaultValue());

        ParameterDescriptor custom = byName.get("CUSTOM");
        UnknownParameterType unknown = assertInstanceOf(UnknownParameterType.class, custom.parameterType());
        assertEquals("my_plugin_type", unknown.id());
        assertNull(custom.constraints().numeric());
        assertNull(custom.defaultValue());

        List<OutputDescriptor> outputs = HelpMetadataParser.parseOutputs(help);
        assertEquals(OutputType.OUTPUT_VECTOR, outputs.get(0).outputType());
        assertNull(outputs.get(1).outputType());
        assertEquals("futureOutput", outputs.get(1).type());
    }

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
}
