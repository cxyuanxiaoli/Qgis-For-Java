package org.lzz.qgis.algorithm.catalog;

import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawEnvironmentVersions;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.runtime.raw.RawOutput;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.algorithm.descriptor.EnvironmentVersions;
import org.lzz.qgis.algorithm.descriptor.OutputDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterConstraints;
import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterType;
import org.lzz.qgis.algorithm.descriptor.ProviderDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterValue;
import org.lzz.qgis.algorithm.descriptor.SourceType;
import org.lzz.qgis.algorithm.descriptor.StandardParameterType;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Maps raw help metadata to typed descriptors; raw definitions are not exposed. */
public final class HelpMetadataParser {

    private HelpMetadataParser() {
    }

    public static List<ParameterDescriptor> parseParameters(RawAlgorithmHelp help) {
        List<ParameterDescriptor> result = new ArrayList<>();
        for (RawParameter parameter : help.parameters()) {
            ParameterType type = ParameterType.fromId(parameter.type());
            ParameterConstraints constraints = parseConstraints(type, parameter);
            List<String> enumValues = constraints.enumOptions() != null
                    ? constraints.enumOptions().options()
                    : parameter.enumValues();
            ParameterValue defaultValue = ParameterCodecs.decodeDefault(
                    type, constraints, enumValues, parameter.defaultValue());
            boolean required = parameter.required() && parameter.defaultValue() == null;
            result.add(new ParameterDescriptor(
                    parameter.name(),
                    type,
                    parameter.description(),
                    required,
                    parameter.advanced(),
                    parameter.destination(),
                    enumValues,
                    constraints,
                    defaultValue,
                    parameter.typeName(),
                    parameter.typeDescription()));
        }
        return List.copyOf(result);
    }

    public static List<OutputDescriptor> parseOutputs(RawAlgorithmHelp help) {
        List<OutputDescriptor> result = new ArrayList<>();
        for (RawOutput output : help.outputs()) {
            result.add(new OutputDescriptor(output.name(), output.description(), output.type()));
        }
        return List.copyOf(result);
    }

    public static ProviderDescriptor parseProvider(RawProviderEntry raw) {
        if (raw == null) {
            return ProviderDescriptor.EMPTY;
        }
        return new ProviderDescriptor(
                raw.providerId(),
                raw.name(),
                raw.longName(),
                raw.version(),
                raw.defaultRasterFileExtension(),
                raw.defaultVectorFileExtension(),
                raw.supportedOutputRasterExtensions(),
                raw.supportedOutputVectorExtensions(),
                raw.supportedOutputTableExtensions(),
                raw.supportsNonFileBasedOutput());
    }

    public static EnvironmentVersions parseVersions(RawEnvironmentVersions raw) {
        if (raw == null) {
            return EnvironmentVersions.EMPTY;
        }
        return new EnvironmentVersions(
                raw.qgisVersion(),
                raw.qgisCodeRevision(),
                raw.qtVersion(),
                raw.pythonVersion(),
                raw.gdalVersion(),
                raw.geosVersion(),
                raw.projVersion());
    }

    private static ParameterConstraints parseConstraints(ParameterType type, RawParameter parameter) {
        if (!(type instanceof StandardParameterType standard)) {
            return ParameterConstraints.empty();
        }
        Map<String, Object> raw = parameter.rawDefinition();
        switch (standard) {
            case NUMBER, DISTANCE, AREA, VOLUME, DURATION, SCALE:
                return ParameterConstraints.numeric(new ParameterConstraints.NumericRange(
                        numberValue(raw, "min"),
                        numberValue(raw, "max"),
                        integerValue(raw, "data_type"),
                        integerValue(raw, "default_unit")));
            case RANGE:
                return ParameterConstraints.numeric(new ParameterConstraints.NumericRange(
                        null, null, integerValue(raw, "data_type"), null));
            case ENUM:
                return ParameterConstraints.enumOptions(new ParameterConstraints.EnumOptions(
                        enumOptions(parameter, raw),
                        Boolean.TRUE.equals(booleanValue(raw, "allow_multiple")),
                        Boolean.TRUE.equals(booleanValue(raw, "uses_static_strings"))));
            case SOURCE, VECTOR, LAYER, ANNOTATION:
                return ParameterConstraints.layers(new ParameterConstraints.LayerFilter(
                        sourceTypes(raw, "data_types"), null, null));
            case MULTILAYER:
                return ParameterConstraints.layers(new ParameterConstraints.LayerFilter(
                        Set.of(), sourceType(raw, "layer_type"), integerValue(raw, "min_inputs", "minimum_inputs")));
            case SINK, VECTOR_DESTINATION, RASTER_DESTINATION, POINT_CLOUD_DESTINATION,
                 VECTOR_TILE_DESTINATION:
                return ParameterConstraints.destination(new ParameterConstraints.DestinationSpec(
                        sourceType(raw, "data_type"),
                        booleanValue(raw, "create_by_default"),
                        booleanValue(raw, "supports_append"),
                        booleanValue(raw, "supports_non_file_outputs")));
            case FILE:
                return ParameterConstraints.file(new ParameterConstraints.FileSpec(
                        integerValue(raw, "behavior"),
                        stringValue(raw, "filefilter", "file_filter"),
                        stringValue(raw, "extension"),
                        booleanValue(raw, "create_by_default"),
                        booleanValue(raw, "supports_non_file_outputs"),
                        booleanValue(raw, "supports_append")));
            case FILE_DESTINATION:
                return ParameterConstraints.file(new ParameterConstraints.FileSpec(
                        null,
                        stringValue(raw, "file_filter", "filefilter"),
                        stringValue(raw, "extension"),
                        booleanValue(raw, "create_by_default"),
                        booleanValue(raw, "supports_non_file_outputs"),
                        booleanValue(raw, "supports_append")));
            case FOLDER_DESTINATION:
                return ParameterConstraints.file(new ParameterConstraints.FileSpec(
                        null, null, null,
                        booleanValue(raw, "create_by_default"),
                        booleanValue(raw, "supports_non_file_outputs"),
                        booleanValue(raw, "supports_append")));
            case BAND:
                return ParameterConstraints.fields(new ParameterConstraints.FieldFilter(
                        null,
                        Boolean.TRUE.equals(booleanValue(raw, "allow_multiple")),
                        false,
                        nonBlank(stringValue(raw, "parent_layer"))));
            case FIELD:
                return ParameterConstraints.fields(new ParameterConstraints.FieldFilter(
                        integerValue(raw, "data_type"),
                        Boolean.TRUE.equals(booleanValue(raw, "allow_multiple")),
                        Boolean.TRUE.equals(booleanValue(raw, "default_to_all_fields")),
                        nonBlank(stringValue(raw, "parent_layer"))));
            case ATTRIBUTE:
                return ParameterConstraints.fields(new ParameterConstraints.FieldFilter(
                        integerValue(raw, "data_type"),
                        Boolean.TRUE.equals(booleanValue(raw, "allow_multiple")),
                        Boolean.TRUE.equals(booleanValue(raw, "default_to_all_attributes")),
                        nonBlank(stringValue(raw, "parent_layer"))));
            case EXPRESSION, AGGREGATES, FIELDS_MAPPING:
                return dependency(new ParameterConstraints.Dependency(
                        nonBlank(stringValue(raw, "parent_layer")), null, null, null, null, null, null, null));
            case LAYOUTITEM:
                return dependency(new ParameterConstraints.Dependency(
                        null, null, null, nonBlank(stringValue(raw, "parent_layout")), null, null, null, null));
            case MESHDATASETGROUPS:
                return dependency(new ParameterConstraints.Dependency(
                        null, null, null, null, nonBlank(stringValue(raw, "mesh_layer")), null, null, null));
            case MESHDATASETTIME:
                return dependency(new ParameterConstraints.Dependency(
                        null, null, null, null,
                        nonBlank(stringValue(raw, "mesh_layer")),
                        nonBlank(stringValue(raw, "dataset_groups")),
                        null, null));
            case COORDINATEOPERATION:
                return dependency(new ParameterConstraints.Dependency(
                        null, null, null, null, null, null,
                        nonBlank(stringValue(raw, "source_crs_parameter_name")),
                        nonBlank(stringValue(raw, "dest_crs_parameter_name"))));
            case DATABASESCHEMA:
                return dependency(new ParameterConstraints.Dependency(
                        null,
                        nonBlank(stringValue(raw, "mParentConnectionParameterName", "parent_connection")),
                        null, null, null, null, null, null));
            case DATABASETABLE:
                return dependency(new ParameterConstraints.Dependency(
                        null,
                        nonBlank(stringValue(raw, "mParentConnectionParameterName", "parent_connection")),
                        nonBlank(stringValue(raw, "mParentSchemaParameterName", "parent_schema")),
                        null, null, null, null, null));
            case MATRIX:
                return ParameterConstraints.matrix(new ParameterConstraints.MatrixSpec(
                        stringList(raw, "headers"),
                        integerValue(raw, "rows"),
                        booleanValue(raw, "fixed_number_rows")));
            case GEOMETRY:
                return ParameterConstraints.geometry(new ParameterConstraints.GeometrySpec(
                        intList(raw, "geometrytypes"),
                        booleanValue(raw, "multipart")));
            case COLOR:
                return ParameterConstraints.color(new ParameterConstraints.ColorSpec(
                        booleanValue(raw, "opacityEnabled", "opacity_enabled")));
            default:
                return ParameterConstraints.empty();
        }
    }

    private static ParameterConstraints dependency(ParameterConstraints.Dependency value) {
        if (value.parentLayer() == null && value.parentConnection() == null && value.parentSchema() == null
                && value.parentLayout() == null && value.parentMesh() == null && value.datasetGroups() == null
                && value.sourceCrsParameter() == null && value.destCrsParameter() == null) {
            return ParameterConstraints.empty();
        }
        return ParameterConstraints.dependency(value);
    }

    private static List<String> enumOptions(RawParameter parameter, Map<String, Object> raw) {
        List<String> options = stringList(raw, "options");
        if (!options.isEmpty()) {
            return options;
        }
        if (!parameter.enumValues().isEmpty()) {
            return parameter.enumValues();
        }
        return parameter.acceptableValues();
    }

    private static Object rawValue(Map<String, Object> raw, String... keys) {
        for (String key : keys) {
            if (raw.containsKey(key)) {
                Object value = raw.get(key);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static String stringValue(Map<String, Object> raw, String... keys) {
        Object value = rawValue(raw, keys);
        return value instanceof CharSequence text ? text.toString() : null;
    }

    private static String nonBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static Boolean booleanValue(Map<String, Object> raw, String... keys) {
        Object value = rawValue(raw, keys);
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            return number.intValue() != 0;
        }
        if (value instanceof CharSequence text) {
            String trimmed = text.toString().trim();
            if ("true".equalsIgnoreCase(trimmed) || "1".equals(trimmed)) {
                return true;
            }
            if ("false".equalsIgnoreCase(trimmed) || "0".equals(trimmed)) {
                return false;
            }
        }
        return null;
    }

    private static Integer integerValue(Map<String, Object> raw, String... keys) {
        Object value = rawValue(raw, keys);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof CharSequence text) {
            try {
                return Integer.parseInt(text.toString().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Double numberValue(Map<String, Object> raw, String... keys) {
        Object value = rawValue(raw, keys);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof CharSequence text) {
            try {
                return Double.parseDouble(text.toString().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static List<String> stringList(Map<String, Object> raw, String... keys) {
        Object value = rawValue(raw, keys);
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item != null) {
                result.add(String.valueOf(item));
            }
        }
        return result;
    }

    private static List<Integer> intList(Map<String, Object> raw, String... keys) {
        Object value = rawValue(raw, keys);
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Number number) {
                result.add(number.intValue());
            } else if (item instanceof CharSequence text) {
                try {
                    result.add(Integer.parseInt(text.toString().trim()));
                } catch (NumberFormatException ignored) {
                    // Ignore malformed code entries.
                }
            }
        }
        return result;
    }

    private static Set<SourceType> sourceTypes(Map<String, Object> raw, String... keys) {
        Set<SourceType> result = new LinkedHashSet<>();
        for (Integer code : intList(raw, keys)) {
            SourceType.fromCode(code).ifPresent(result::add);
        }
        return result;
    }

    private static SourceType sourceType(Map<String, Object> raw, String... keys) {
        return SourceType.fromCode(integerValue(raw, keys)).orElse(null);
    }
}
