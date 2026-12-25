package org.lzz.qgis.algorithm.catalog;


import org.lzz.qgis.algorithm.AlgorithmException;
import org.lzz.qgis.algorithm.descriptor.ParameterConstraints;
import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterType;
import org.lzz.qgis.algorithm.descriptor.ParameterValue;
import org.lzz.qgis.algorithm.descriptor.StandardParameterType;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Normalizes, validates and encodes typed parameter values; dataset inspection is left to QGIS. */
public final class ParameterCodecs {

    private ParameterCodecs() {
    }

    public static boolean supports(ParameterType type) {
        return type instanceof StandardParameterType;
    }

    public static ParameterValue normalize(ParameterDescriptor descriptor, Object raw) {
        StandardParameterType type = requireSupported(descriptor);
        if (raw instanceof ParameterValue typed) {
            return typed;
        }
        return switch (type) {
            case BOOLEAN -> normalizeBoolean(descriptor, raw);
            case NUMBER, DISTANCE, AREA, VOLUME, DURATION, SCALE -> normalizeNumber(descriptor, raw);
            case ENUM -> normalizeEnum(descriptor, raw);
            case STRING, DATETIME, AUTHCFG, EXPRESSION, LAYOUT, LAYOUTITEM, MAPTHEME,
                 PROVIDERCONNECTION, DATABASESCHEMA, DATABASETABLE, COORDINATEOPERATION,
                 GEOMETRY, EXECUTE_SQL, RASTER_CALC_EXPRESSION -> normalizeString(descriptor, raw);
            case CRS -> normalizeCrs(descriptor, raw);
            case COLOR -> normalizeColor(descriptor, raw);
            case POINT -> normalizePoint(descriptor, raw);
            case EXTENT -> normalizeExtent(descriptor, raw);
            case RANGE -> normalizeRange(descriptor, raw);
            case FILE, FILE_DESTINATION, FOLDER_DESTINATION, SINK, VECTOR_DESTINATION,
                 RASTER_DESTINATION, POINT_CLOUD_DESTINATION, VECTOR_TILE_DESTINATION ->
                    normalizePath(descriptor, raw);
            case SOURCE, VECTOR, RASTER, MESH, POINTCLOUD, ANNOTATION, LAYER -> normalizeLayer(descriptor, raw);
            case MULTILAYER -> normalizeLayerList(descriptor, raw);
            case FIELD, ATTRIBUTE -> normalizeField(descriptor, raw);
            case BAND -> normalizeBand(descriptor, raw);
            case MATRIX -> normalizeMatrix(descriptor, raw);
            case FIELDS_MAPPING -> normalizeFieldMappings(descriptor, raw);
            case AGGREGATES -> normalizeAggregates(descriptor, raw);
            case DXFLAYERS -> normalizeDxfLayers(descriptor, raw);
            case ALIGNRASTERLAYERS -> normalizeAlignedRasters(descriptor, raw);
            case TININPUTLAYERS -> normalizeTinLayers(descriptor, raw);
            case VECTORTILEWRITERLAYERS -> normalizeVectorTileLayers(descriptor, raw);
            case MESHDATASETGROUPS -> normalizeMeshDatasetGroups(descriptor, raw);
            case MESHDATASETTIME -> normalizeMeshDatasetTime(descriptor, raw);
            case IDW_INTERPOLATION_DATA -> normalizeInterpolationData(descriptor, raw);
            case RELIEF_COLORS -> normalizeReliefColors(descriptor, raw);
            default -> throw unsupported(descriptor);
        };
    }

    public static void validate(ParameterDescriptor descriptor, ParameterValue value) {
        StandardParameterType type = requireSupported(descriptor);
        switch (type) {
            case BOOLEAN -> requireValue(descriptor, value, ParameterValue.BooleanValue.class);
            case NUMBER, DISTANCE, AREA, VOLUME, DURATION, SCALE -> validateNumber(
                    descriptor, requireValue(descriptor, value, ParameterValue.NumberValue.class));
            case ENUM -> validateEnum(descriptor, requireValue(descriptor, value, ParameterValue.EnumValue.class));
            case STRING, EXPRESSION, EXECUTE_SQL, RASTER_CALC_EXPRESSION, DATETIME -> requireValue(
                    descriptor, value, ParameterValue.StringValue.class);
            case AUTHCFG, LAYOUT, LAYOUTITEM, MAPTHEME, PROVIDERCONNECTION, DATABASESCHEMA,
                 DATABASETABLE, COORDINATEOPERATION, GEOMETRY -> requireNonBlankString(descriptor, value);
            case CRS -> requireNonBlankReference(descriptor, requireValue(descriptor, value, ParameterValue.CrsValue.class).definition());
            case COLOR -> requireNonBlankReference(descriptor, requireValue(descriptor, value, ParameterValue.ColorValue.class).representation());
            case POINT -> validatePoint(descriptor, requireValue(descriptor, value, ParameterValue.PointValue.class));
            case EXTENT -> validateExtent(descriptor, value);
            case RANGE -> validateRange(descriptor, requireValue(descriptor, value, ParameterValue.RangeValue.class));
            case FILE, FILE_DESTINATION, FOLDER_DESTINATION, SINK, VECTOR_DESTINATION,
                 RASTER_DESTINATION, POINT_CLOUD_DESTINATION, VECTOR_TILE_DESTINATION -> {
                ParameterValue.PathValue path = requireValue(descriptor, value, ParameterValue.PathValue.class);
                requireNonBlankReference(descriptor, path.path());
            }
            case SOURCE, VECTOR, RASTER, MESH, POINTCLOUD, ANNOTATION, LAYER -> {
                ParameterValue.LayerValue layer = requireValue(descriptor, value, ParameterValue.LayerValue.class);
                requireNonBlankReference(descriptor, layer.reference());
            }
            case MULTILAYER -> validateLayerList(descriptor, requireValue(descriptor, value, ParameterValue.LayerListValue.class));
            case FIELD, ATTRIBUTE -> validateField(descriptor, requireValue(descriptor, value, ParameterValue.FieldValue.class));
            case BAND -> validateBand(descriptor, requireValue(descriptor, value, ParameterValue.BandValue.class));
            case MATRIX -> validateMatrix(descriptor, requireValue(descriptor, value, ParameterValue.MatrixValue.class));
            case FIELDS_MAPPING -> validateFieldMappings(descriptor, requireValue(descriptor, value, ParameterValue.FieldMappingValue.class));
            case AGGREGATES -> validateAggregates(descriptor, requireValue(descriptor, value, ParameterValue.AggregateValue.class));
            case DXFLAYERS -> validateDxfLayers(descriptor, requireValue(descriptor, value, ParameterValue.DxfLayersValue.class));
            case ALIGNRASTERLAYERS -> validateAlignedRasters(descriptor, requireValue(descriptor, value, ParameterValue.AlignedRasterLayersValue.class));
            case TININPUTLAYERS -> validateTinLayers(descriptor, requireValue(descriptor, value, ParameterValue.TinInputLayersValue.class));
            case VECTORTILEWRITERLAYERS -> validateVectorTileLayers(descriptor, requireValue(descriptor, value, ParameterValue.VectorTileLayersValue.class));
            case MESHDATASETGROUPS -> validateMeshDatasetGroups(descriptor, requireValue(descriptor, value, ParameterValue.MeshDatasetGroupsValue.class));
            case MESHDATASETTIME -> validateMeshDatasetTime(descriptor, requireValue(descriptor, value, ParameterValue.MeshDatasetTimeValue.class));
            case IDW_INTERPOLATION_DATA -> validateInterpolationData(descriptor, requireValue(descriptor, value, ParameterValue.InterpolationDataValue.class));
            case RELIEF_COLORS -> validateReliefColors(descriptor, requireValue(descriptor, value, ParameterValue.ReliefColorsValue.class));
            default -> throw unsupported(descriptor);
        }
    }

    public static Object encode(ParameterDescriptor descriptor, ParameterValue value) {
        StandardParameterType type = requireSupported(descriptor);
        return switch (type) {
            case BOOLEAN -> ((ParameterValue.BooleanValue) value).value();
            case NUMBER, DISTANCE, AREA, VOLUME, DURATION, SCALE ->
                    encodeNumber((ParameterValue.NumberValue) value);
            case ENUM -> encodeEnum(descriptor, (ParameterValue.EnumValue) value);
            case STRING, DATETIME, AUTHCFG, EXPRESSION, LAYOUT, LAYOUTITEM, MAPTHEME,
                 PROVIDERCONNECTION, DATABASESCHEMA, DATABASETABLE, COORDINATEOPERATION,
                 GEOMETRY, EXECUTE_SQL, RASTER_CALC_EXPRESSION ->
                    ((ParameterValue.StringValue) value).value();
            case CRS -> ((ParameterValue.CrsValue) value).definition();
            case COLOR -> ((ParameterValue.ColorValue) value).representation();
            case POINT -> {
                ParameterValue.PointValue point = (ParameterValue.PointValue) value;
                yield formatNumber(point.x()) + "," + formatNumber(point.y());
            }
            case EXTENT -> {
                if (value instanceof ParameterValue.LayerValue layer) {
                    yield layer.reference();
                }
                ParameterValue.ExtentValue extent = (ParameterValue.ExtentValue) value;
                yield formatNumber(extent.xMin()) + "," + formatNumber(extent.xMax()) + ","
                        + formatNumber(extent.yMin()) + "," + formatNumber(extent.yMax());
            }
            case RANGE -> {
                ParameterValue.RangeValue range = (ParameterValue.RangeValue) value;
                yield formatNumber(range.min()) + "," + formatNumber(range.max());
            }
            case FILE, FILE_DESTINATION, FOLDER_DESTINATION, SINK, VECTOR_DESTINATION,
                 RASTER_DESTINATION, POINT_CLOUD_DESTINATION, VECTOR_TILE_DESTINATION ->
                    ((ParameterValue.PathValue) value).path();
            case SOURCE, VECTOR, RASTER, MESH, POINTCLOUD, ANNOTATION, LAYER ->
                    ((ParameterValue.LayerValue) value).reference();
            case MULTILAYER -> List.copyOf(((ParameterValue.LayerListValue) value).references());
            case FIELD, ATTRIBUTE -> {
                ParameterValue.FieldValue fields = (ParameterValue.FieldValue) value;
                yield fields.names().size() == 1 ? fields.names().get(0) : List.copyOf(fields.names());
            }
            case BAND -> {
                ParameterValue.BandValue bands = (ParameterValue.BandValue) value;
                yield bands.bands().size() == 1 ? bands.bands().get(0) : List.copyOf(bands.bands());
            }
            case MATRIX -> encodeMatrix((ParameterValue.MatrixValue) value);
            case FIELDS_MAPPING -> encodeFieldMappings((ParameterValue.FieldMappingValue) value);
            case AGGREGATES -> encodeAggregates((ParameterValue.AggregateValue) value);
            case DXFLAYERS -> encodeDxfLayers((ParameterValue.DxfLayersValue) value);
            case ALIGNRASTERLAYERS -> encodeAlignedRasters((ParameterValue.AlignedRasterLayersValue) value);
            case TININPUTLAYERS -> encodeTinLayers((ParameterValue.TinInputLayersValue) value);
            case VECTORTILEWRITERLAYERS -> encodeVectorTileLayers((ParameterValue.VectorTileLayersValue) value);
            case MESHDATASETGROUPS -> List.copyOf(((ParameterValue.MeshDatasetGroupsValue) value).groups());
            case MESHDATASETTIME -> encodeMeshDatasetTime((ParameterValue.MeshDatasetTimeValue) value);
            case IDW_INTERPOLATION_DATA -> encodeInterpolationData((ParameterValue.InterpolationDataValue) value);
            case RELIEF_COLORS -> encodeReliefColors((ParameterValue.ReliefColorsValue) value);
            default -> throw unsupported(descriptor);
        };
    }

    /** Decodes a raw help default value into the typed model; null when unavailable. */
    public static ParameterValue decodeDefault(
            ParameterType type,
            ParameterConstraints constraints,
            List<String> enumValues,
            Object rawDefault) {
        if (rawDefault == null || !supports(type)) {
            return null;
        }
        ParameterDescriptor synthetic = new ParameterDescriptor(
                "default",
                type,
                "",
                false,
                false,
                false,
                enumValues == null ? List.of() : enumValues,
                constraints == null ? ParameterConstraints.empty() : constraints,
                null, "", "");
        try {
            ParameterValue value = normalize(synthetic, rawDefault);
            validate(synthetic, value);
            return value;
        } catch (AlgorithmException | IllegalArgumentException e) {
            return null;
        }
    }

    private static StandardParameterType requireSupported(ParameterDescriptor descriptor) {
        if (descriptor.parameterType() instanceof StandardParameterType standard && supports(standard)) {
            return standard;
        }
        throw unsupported(descriptor);
    }

    private static AlgorithmException unsupported(ParameterDescriptor descriptor) {
        return new AlgorithmException("PARAM_TYPE_UNSUPPORTED: parameter '" + descriptor.name()
                + "' uses unsupported parameter type '" + descriptor.type() + "'");
    }

    private static AlgorithmException invalid(ParameterDescriptor descriptor, String message) {
        return new AlgorithmException("PARAM_INVALID: parameter '" + descriptor.name() + "' " + message);
    }

    private static <T extends ParameterValue> T requireValue(
            ParameterDescriptor descriptor, ParameterValue value, Class<T> expected) {
        if (!expected.isInstance(value)) {
            throw invalid(descriptor, "expects a " + descriptor.type() + " value, got "
                    + (value == null ? "null" : value.getClass().getSimpleName()));
        }
        return expected.cast(value);
    }

    private static ParameterValue.BooleanValue normalizeBoolean(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof Boolean bool) {
            return new ParameterValue.BooleanValue(bool);
        }
        if (raw instanceof CharSequence text) {
            String trimmed = text.toString().trim();
            if ("true".equalsIgnoreCase(trimmed)) {
                return new ParameterValue.BooleanValue(true);
            }
            if ("false".equalsIgnoreCase(trimmed)) {
                return new ParameterValue.BooleanValue(false);
            }
        }
        throw invalid(descriptor, "expects a boolean, got: " + raw);
    }

    private static ParameterValue.NumberValue normalizeNumber(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof Number number) {
            return new ParameterValue.NumberValue(number);
        }
        if (raw instanceof CharSequence text) {
            String trimmed = text.toString().trim();
            if (!trimmed.isEmpty()) {
                try {
                    if (trimmed.indexOf('.') < 0 && trimmed.indexOf('e') < 0 && trimmed.indexOf('E') < 0) {
                        long value = Long.parseLong(trimmed);
                        if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
                            return new ParameterValue.NumberValue((int) value);
                        }
                        return new ParameterValue.NumberValue(value);
                    }
                    double value = Double.parseDouble(trimmed);
                    if (Double.isFinite(value)) {
                        return new ParameterValue.NumberValue(value);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        throw invalid(descriptor, "expects a number, got: " + raw);
    }

    private static void validateNumber(ParameterDescriptor descriptor, ParameterValue.NumberValue value) {
        Number number = value.value();
        double asDouble = number.doubleValue();
        if (Double.isNaN(asDouble) || Double.isInfinite(asDouble)) {
            throw invalid(descriptor, "must be a finite number");
        }
        ParameterConstraints.NumericRange numeric = descriptor.constraints().numeric();
        if (numeric != null) {
            if (Integer.valueOf(0).equals(numeric.dataType()) && !isIntegral(number)) {
                throw invalid(descriptor, "expects an integer value, got: " + number);
            }
            if (numeric.min() != null && asDouble < numeric.min()) {
                throw invalid(descriptor, "must be >= " + formatNumber(numeric.min()) + ", got: " + number);
            }
            if (numeric.max() != null && asDouble > numeric.max()) {
                throw invalid(descriptor, "must be <= " + formatNumber(numeric.max()) + ", got: " + number);
            }
        }
    }

    private static ParameterValue.EnumValue normalizeEnum(ParameterDescriptor descriptor, Object raw) {
        boolean allowMultiple = descriptor.constraints().enumOptions() != null
                && descriptor.constraints().enumOptions().allowMultiple();
        List<String> options = descriptor.enumValues();
        List<?> items;
        if (raw instanceof List<?> list) {
            items = list;
        } else {
            items = List.of(raw);
        }
        if (items.isEmpty()) {
            throw invalid(descriptor, "expects at least one enum option");
        }
        if (!allowMultiple && items.size() > 1) {
            throw invalid(descriptor, "accepts a single option only");
        }
        List<ParameterValue.EnumChoice> choices = new ArrayList<>(items.size());
        for (Object item : items) {
            int index = resolveEnumIndex(descriptor, options, item);
            choices.add(new ParameterValue.EnumChoice(index, options.isEmpty() ? "" : options.get(index)));
        }
        return new ParameterValue.EnumValue(choices);
    }

    private static int resolveEnumIndex(ParameterDescriptor descriptor, List<String> options, Object item) {
        if (item instanceof Number number) {
            int index = number.intValue();
            if (number.doubleValue() != index || index < 0 || options.isEmpty() || index >= options.size()) {
                throw invalid(descriptor, "enum index out of range: " + item
                        + (options.isEmpty() ? "" : "; options=" + options));
            }
            return index;
        }
        if (item instanceof CharSequence text) {
            String raw = text.toString();
            String trimmed = raw.trim();
            int labelIndex = options.indexOf(raw);
            if (labelIndex < 0) {
                labelIndex = options.indexOf(trimmed);
            }
            if (labelIndex >= 0) {
                return labelIndex;
            }
            try {
                int index = Integer.parseInt(trimmed);
                if (index >= 0 && !options.isEmpty() && index < options.size()) {
                    return index;
                }
            } catch (NumberFormatException ignored) {
                // Not a numeric index.
            }
            throw invalid(descriptor, "must be one of " + options + " or an index between 0 and "
                    + Math.max(0, options.size() - 1) + ", got: " + item);
        }
        throw invalid(descriptor, "must be an enum label or index, got: " + item);
    }

    private static void validateEnum(ParameterDescriptor descriptor, ParameterValue.EnumValue value) {
        boolean allowMultiple = descriptor.constraints().enumOptions() != null
                && descriptor.constraints().enumOptions().allowMultiple();
        if (!allowMultiple && value.selections().size() > 1) {
            throw invalid(descriptor, "accepts a single option only");
        }
        if (value.selections().isEmpty()) {
            throw invalid(descriptor, "expects at least one enum option");
        }
    }

    private static Object encodeEnum(ParameterDescriptor descriptor, ParameterValue.EnumValue value) {
        boolean staticStrings = descriptor.constraints().enumOptions() != null
                && descriptor.constraints().enumOptions().usesStaticStrings();
        if (staticStrings) {
            if (value.selections().size() == 1) {
                return value.selections().get(0).label();
            }
            List<String> labels = new ArrayList<>(value.selections().size());
            for (ParameterValue.EnumChoice choice : value.selections()) {
                labels.add(choice.label());
            }
            return labels;
        }
        if (value.selections().size() == 1) {
            return value.selections().get(0).index();
        }
        List<Integer> indexes = new ArrayList<>(value.selections().size());
        for (ParameterValue.EnumChoice choice : value.selections()) {
            indexes.add(choice.index());
        }
        return indexes;
    }

    private static ParameterValue.StringValue normalizeString(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof CharSequence text) {
            return new ParameterValue.StringValue(text.toString());
        }
        if (raw instanceof Enum<?> enumValue) {
            return new ParameterValue.StringValue(enumValue.name());
        }
        throw invalid(descriptor, "expects a string, got: " + raw);
    }

    private static ParameterValue.CrsValue normalizeCrs(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof CharSequence text) {
            return new ParameterValue.CrsValue(text.toString());
        }
        throw invalid(descriptor, "expects a CRS definition string, got: " + raw);
    }

    private static ParameterValue.ColorValue normalizeColor(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof CharSequence text) {
            return new ParameterValue.ColorValue(text.toString());
        }
        throw invalid(descriptor, "expects a color string, got: " + raw);
    }

    private static ParameterValue.PointValue normalizePoint(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof List<?> list && list.size() == 2) {
            double x = toFiniteDouble(descriptor, list.get(0), "x");
            double y = toFiniteDouble(descriptor, list.get(1), "y");
            return new ParameterValue.PointValue(x, y);
        }
        if (raw instanceof CharSequence text) {
            String[] parts = text.toString().split(",", -1);
            if (parts.length == 2) {
                double x = parseFiniteDouble(descriptor, parts[0], "point");
                double y = parseFiniteDouble(descriptor, parts[1], "point");
                return new ParameterValue.PointValue(x, y);
            }
        }
        throw invalid(descriptor, "expects a point as 'x,y', got: " + raw);
    }

    private static void validatePoint(ParameterDescriptor descriptor, ParameterValue.PointValue point) {
        if (!Double.isFinite(point.x()) || !Double.isFinite(point.y())) {
            throw invalid(descriptor, "coordinates must be finite numbers");
        }
    }

    private static ParameterValue normalizeExtent(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof List<?> list && list.size() == 4) {
            return new ParameterValue.ExtentValue(
                    toFiniteDouble(descriptor, list.get(0), "extent xMin"),
                    toFiniteDouble(descriptor, list.get(1), "extent xMax"),
                    toFiniteDouble(descriptor, list.get(2), "extent yMin"),
                    toFiniteDouble(descriptor, list.get(3), "extent yMax"));
        }
        if (raw instanceof CharSequence text) {
            String rawText = text.toString();
            if (rawText.contains(",")) {
                String[] parts = rawText.split(",", -1);
                if (parts.length == 4) {
                    return new ParameterValue.ExtentValue(
                            parseFiniteDouble(descriptor, parts[0], "extent"),
                            parseFiniteDouble(descriptor, parts[1], "extent"),
                            parseFiniteDouble(descriptor, parts[2], "extent"),
                            parseFiniteDouble(descriptor, parts[3], "extent"));
                }
                throw invalid(descriptor, "expects an extent as 'xMin,xMax,yMin,yMax', got: " + raw);
            }
            // QGIS also accepts a layer path/reference whose extent is resolved at execution time.
            if (!rawText.isBlank()) {
                return new ParameterValue.LayerValue(rawText);
            }
        }
        throw invalid(descriptor, "expects an extent as 'xMin,xMax,yMin,yMax' or a layer reference, got: " + raw);
    }

    private static void validateExtent(ParameterDescriptor descriptor, ParameterValue value) {
        if (value instanceof ParameterValue.LayerValue layer) {
            requireNonBlankReference(descriptor, layer.reference());
            return;
        }
        ParameterValue.ExtentValue extent = requireValue(descriptor, value, ParameterValue.ExtentValue.class);
        if (!Double.isFinite(extent.xMin()) || !Double.isFinite(extent.xMax())
                || !Double.isFinite(extent.yMin()) || !Double.isFinite(extent.yMax())) {
            throw invalid(descriptor, "extent coordinates must be finite numbers");
        }
    }

    private static ParameterValue normalizeRange(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof List<?> list && list.size() == 2) {
            return new ParameterValue.RangeValue(
                    normalizeRangeBound(descriptor, list.get(0)),
                    normalizeRangeBound(descriptor, list.get(1)));
        }
        if (raw instanceof CharSequence text) {
            String[] parts = text.toString().split(",", -1);
            if (parts.length == 2) {
                return new ParameterValue.RangeValue(
                        normalizeRangeBound(descriptor, parts[0]),
                        normalizeRangeBound(descriptor, parts[1]));
            }
        }
        throw invalid(descriptor, "expects a numeric range as 'min,max', got: " + raw);
    }

    private static Number normalizeRangeBound(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof Number number) {
            return number;
        }
        if (raw instanceof CharSequence text) {
            String trimmed = text.toString().trim();
            try {
                if (!trimmed.isEmpty() && trimmed.indexOf('.') < 0
                        && trimmed.indexOf('e') < 0 && trimmed.indexOf('E') < 0) {
                    long value = Long.parseLong(trimmed);
                    if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
                        return (int) value;
                    }
                    return value;
                }
                double value = Double.parseDouble(trimmed);
                if (Double.isFinite(value)) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        throw invalid(descriptor, "expects numeric range bounds, got: " + raw);
    }

    private static void validateRange(ParameterDescriptor descriptor, ParameterValue.RangeValue range) {
        double min = range.min().doubleValue();
        double max = range.max().doubleValue();
        if (!Double.isFinite(min) || !Double.isFinite(max)) {
            throw invalid(descriptor, "range bounds must be finite numbers");
        }
        ParameterConstraints.NumericRange numeric = descriptor.constraints().numeric();
        if (numeric != null && Integer.valueOf(0).equals(numeric.dataType())) {
            if (!isIntegral(range.min()) || !isIntegral(range.max())) {
                throw invalid(descriptor, "expects integer range bounds, got: " + range.min() + "," + range.max());
            }
        }
    }

    private static ParameterValue.PathValue normalizePath(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof Path path) {
            String value = path.toString();
            if (value.isBlank()) {
                throw invalid(descriptor, "path must not be blank");
            }
            return new ParameterValue.PathValue(value);
        }
        if (raw instanceof ParameterValue.LayerValue layer) {
            raw = layer.reference();
        }
        if (raw instanceof CharSequence text) {
            String value = text.toString();
            if (value.isBlank()) {
                throw invalid(descriptor, "path must not be blank");
            }
            return new ParameterValue.PathValue(value);
        }
        throw invalid(descriptor, "expects a path, got: " + raw);
    }

    private static ParameterValue.LayerValue normalizeLayer(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof Path path) {
            String reference = path.toString();
            if (reference.isBlank()) {
                throw invalid(descriptor, "layer reference must not be blank");
            }
            return new ParameterValue.LayerValue(reference);
        }
        if (raw instanceof CharSequence text) {
            String reference = text.toString();
            if (reference.isBlank()) {
                throw invalid(descriptor, "layer reference must not be blank");
            }
            return new ParameterValue.LayerValue(reference);
        }
        throw invalid(descriptor, "expects a layer reference, got: " + raw);
    }

    private static ParameterValue.LayerListValue normalizeLayerList(ParameterDescriptor descriptor, Object raw) {
        List<Object> items;
        if (raw instanceof List<?> list) {
            items = new ArrayList<>(list);
        } else if (raw instanceof Path || raw instanceof CharSequence) {
            items = List.of(raw);
        } else {
            throw invalid(descriptor, "expects a list of layer references, got: " + raw);
        }
        List<String> references = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item instanceof Path path) {
                references.add(path.toString());
            } else if (item instanceof CharSequence text) {
                references.add(text.toString());
            } else {
                throw invalid(descriptor, "expects layer references as strings or paths, got: " + item);
            }
        }
        return new ParameterValue.LayerListValue(references);
    }

    private static void validateLayerList(ParameterDescriptor descriptor, ParameterValue.LayerListValue value) {
        for (String reference : value.references()) {
            if (reference == null || reference.isBlank()) {
                throw invalid(descriptor, "layer references must not be blank");
            }
        }
        ParameterConstraints.LayerFilter filter = descriptor.constraints().layerFilter();
        if (filter != null && filter.minInputs() != null && value.references().size() < filter.minInputs()) {
            throw invalid(descriptor, "requires at least " + filter.minInputs() + " input(s), got "
                    + value.references().size());
        }
    }

    private static ParameterValue.FieldValue normalizeField(ParameterDescriptor descriptor, Object raw) {
        List<?> items;
        if (raw instanceof List<?> list) {
            items = list;
        } else {
            items = List.of(raw);
        }
        List<String> names = new ArrayList<>(items.size());
        for (Object item : items) {
            if (!(item instanceof CharSequence text) || text.toString().isBlank()) {
                throw invalid(descriptor, "expects field names as non-blank strings, got: " + item);
            }
            names.add(text.toString());
        }
        return new ParameterValue.FieldValue(names);
    }

    private static void validateField(ParameterDescriptor descriptor, ParameterValue.FieldValue value) {
        ParameterConstraints.FieldFilter filter = descriptor.constraints().fieldFilter();
        if (filter != null && !filter.allowMultiple() && value.names().size() > 1) {
            throw invalid(descriptor, "accepts a single field name only");
        }
        if (value.names().isEmpty()) {
            throw invalid(descriptor, "expects at least one field name");
        }
    }

    private static ParameterValue.BandValue normalizeBand(ParameterDescriptor descriptor, Object raw) {
        List<?> items;
        if (raw instanceof List<?> list) {
            items = list;
        } else {
            items = List.of(raw);
        }
        List<Integer> bands = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item instanceof Number number) {
                double asDouble = number.doubleValue();
                int value = number.intValue();
                if (asDouble == value) {
                    bands.add(value);
                    continue;
                }
            } else if (item instanceof CharSequence text) {
                try {
                    bands.add(Integer.parseInt(text.toString().trim()));
                    continue;
                } catch (NumberFormatException ignored) {
                }
            }
            throw invalid(descriptor, "expects integer band numbers, got: " + item);
        }
        return new ParameterValue.BandValue(bands);
    }

    private static void validateBand(ParameterDescriptor descriptor, ParameterValue.BandValue value) {
        ParameterConstraints.FieldFilter filter = descriptor.constraints().fieldFilter();
        if (filter != null && !filter.allowMultiple() && value.bands().size() > 1) {
            throw invalid(descriptor, "accepts a single band only");
        }
        if (value.bands().isEmpty()) {
            throw invalid(descriptor, "expects at least one band number");
        }
        for (Integer band : value.bands()) {
            if (band == null || band < 1) {
                throw invalid(descriptor, "band numbers must be positive integers, got: " + band);
            }
        }
    }

    // Structured parameter types

    private static ParameterValue.MatrixValue normalizeMatrix(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.MatrixValue matrix) {
            return matrix;
        }
        if (!(raw instanceof List<?> list)) {
            throw invalid(descriptor, "expects a matrix as rows or flat values, got: " + raw);
        }
        if (list.isEmpty()) {
            throw invalid(descriptor, "matrix must not be empty");
        }
        List<List<Object>> rows = new ArrayList<>();
        if (list.get(0) instanceof List<?>) {
            for (Object rowItem : list) {
                if (!(rowItem instanceof List<?> rowList) || rowList.isEmpty()) {
                    throw invalid(descriptor, "matrix rows must be non-empty lists");
                }
                List<Object> row = new ArrayList<>(rowList.size());
                for (Object value : rowList) {
                    row.add(matrixElement(descriptor, value));
                }
                rows.add(row);
            }
        } else {
            ParameterConstraints.MatrixSpec spec = descriptor.constraints().matrix();
            int columns = spec != null && !spec.headers().isEmpty() ? spec.headers().size() : 0;
            if (columns > 0 && list.size() % columns == 0) {
                for (int i = 0; i < list.size(); i += columns) {
                    List<Object> row = new ArrayList<>(columns);
                    for (int j = 0; j < columns; j++) {
                        row.add(matrixElement(descriptor, list.get(i + j)));
                    }
                    rows.add(row);
                }
            } else {
                List<Object> row = new ArrayList<>(list.size());
                for (Object value : list) {
                    row.add(matrixElement(descriptor, value));
                }
                rows.add(row);
            }
        }
        return new ParameterValue.MatrixValue(rows);
    }

    private static Object matrixElement(ParameterDescriptor descriptor, Object value) {
        if (value instanceof Number) {
            return value;
        }
        if (value instanceof CharSequence text) {
            return text.toString();
        }
        throw invalid(descriptor, "matrix values must be numbers or strings, got: " + value);
    }

    private static void validateMatrix(ParameterDescriptor descriptor, ParameterValue.MatrixValue matrix) {
        List<List<Object>> rows = matrix.rows();
        if (rows.isEmpty() || rows.get(0).isEmpty()) {
            throw invalid(descriptor, "matrix must contain at least one row with at least one value");
        }
        int columns = rows.get(0).size();
        for (List<Object> row : rows) {
            if (row.size() != columns) {
                throw invalid(descriptor, "matrix rows must all have the same number of values");
            }
        }
        ParameterConstraints.MatrixSpec spec = descriptor.constraints().matrix();
        if (spec != null) {
            if (!spec.headers().isEmpty() && columns != spec.headers().size()) {
                throw invalid(descriptor, "matrix must have " + spec.headers().size()
                        + " value(s) per row, got " + columns);
            }
            if (Boolean.TRUE.equals(spec.fixedNumberRows()) && spec.rows() != null
                    && rows.size() != spec.rows()) {
                throw invalid(descriptor, "matrix must have exactly " + spec.rows() + " row(s), got " + rows.size());
            }
        }
    }

    private static List<Object> encodeMatrix(ParameterValue.MatrixValue matrix) {
        List<Object> flattened = new ArrayList<>();
        for (List<Object> row : matrix.rows()) {
            flattened.addAll(row);
        }
        return flattened;
    }

    private static ParameterValue.FieldMappingValue normalizeFieldMappings(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.FieldMappingValue mappings) {
            return mappings;
        }
        List<?> items = raw instanceof List<?> list ? list : List.of(raw);
        List<ParameterValue.FieldMapping> mappings = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item instanceof ParameterValue.FieldMapping mapping) {
                mappings.add(mapping);
                continue;
            }
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> values = asStringMap(descriptor, map, "fields mapping entry");
                rejectUnknownKeys(descriptor, values, List.of(
                        "name", "type", "expression", "length", "precision", "sub_type", "sub_name",
                        "alias", "comment"));
                mappings.add(new ParameterValue.FieldMapping(
                        mapString(descriptor, values, "name", true),
                        mapInt(descriptor, values, "type", true),
                        mapString(descriptor, values, "expression", false),
                        mapInt(descriptor, values, "length", false),
                        mapInt(descriptor, values, "precision", false),
                        mapInt(descriptor, values, "sub_type", false),
                        mapString(descriptor, values, "sub_name", false),
                        mapString(descriptor, values, "alias", false),
                        mapString(descriptor, values, "comment", false)));
                continue;
            }
            throw invalid(descriptor, "field mapping entries must be objects or FieldMapping values, got: " + item);
        }
        return new ParameterValue.FieldMappingValue(mappings);
    }

    private static void validateFieldMappings(ParameterDescriptor descriptor, ParameterValue.FieldMappingValue value) {
        for (ParameterValue.FieldMapping mapping : value.mappings()) {
            requireNonBlankReference(descriptor, mapping.name());
            if (mapping.type() == null) {
                throw invalid(descriptor, "field mapping requires a type for '" + mapping.name() + "'");
            }
            if (mapping.expression() == null) {
                throw invalid(descriptor, "field mapping requires an expression for '" + mapping.name() + "'");
            }
            if (mapping.length() != null && mapping.length() < 0) {
                throw invalid(descriptor, "field mapping length must be >= 0");
            }
            if (mapping.precision() != null && mapping.precision() < 0) {
                throw invalid(descriptor, "field mapping precision must be >= 0");
            }
        }
    }

    private static List<Map<String, Object>> encodeFieldMappings(ParameterValue.FieldMappingValue value) {
        List<Map<String, Object>> encoded = new ArrayList<>(value.mappings().size());
        for (ParameterValue.FieldMapping mapping : value.mappings()) {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            map.put("name", mapping.name());
            map.put("type", mapping.type());
            map.put("expression", mapping.expression());
            if (mapping.length() != null) {
                map.put("length", mapping.length());
            }
            if (mapping.precision() != null) {
                map.put("precision", mapping.precision());
            }
            if (mapping.subType() != null) {
                map.put("sub_type", mapping.subType());
            }
            if (mapping.subName() != null && !mapping.subName().isBlank()) {
                map.put("sub_name", mapping.subName());
            }
            if (mapping.alias() != null && !mapping.alias().isBlank()) {
                map.put("alias", mapping.alias());
            }
            if (mapping.comment() != null && !mapping.comment().isBlank()) {
                map.put("comment", mapping.comment());
            }
            encoded.add(map);
        }
        return encoded;
    }

    private static ParameterValue.AggregateValue normalizeAggregates(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.AggregateValue aggregates) {
            return aggregates;
        }
        List<?> items = raw instanceof List<?> list ? list : List.of(raw);
        List<ParameterValue.AggregateField> fields = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item instanceof ParameterValue.AggregateField field) {
                fields.add(field);
                continue;
            }
            if (!(item instanceof Map<?, ?> map)) {
                throw invalid(descriptor, "aggregate entries must be objects or AggregateField values, got: " + item);
            }
            Map<String, Object> values = asStringMap(descriptor, map, "aggregate entry");
            rejectUnknownKeys(descriptor, values, List.of("name", "type", "input", "aggregate"));
            fields.add(new ParameterValue.AggregateField(
                    mapString(descriptor, values, "name", true),
                    mapInt(descriptor, values, "type", true),
                    mapString(descriptor, values, "input", true),
                    mapString(descriptor, values, "aggregate", true)));
        }
        return new ParameterValue.AggregateValue(fields);
    }

    private static void validateAggregates(ParameterDescriptor descriptor, ParameterValue.AggregateValue value) {
        for (ParameterValue.AggregateField field : value.aggregates()) {
            requireNonBlankReference(descriptor, field.name());
            requireNonBlankReference(descriptor, field.input());
            requireNonBlankReference(descriptor, field.aggregate());
            if (field.type() == null) {
                throw invalid(descriptor, "aggregate '" + field.name() + "' requires a type");
            }
        }
    }

    private static List<Map<String, Object>> encodeAggregates(ParameterValue.AggregateValue value) {
        List<Map<String, Object>> encoded = new ArrayList<>(value.aggregates().size());
        for (ParameterValue.AggregateField field : value.aggregates()) {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            map.put("name", field.name());
            map.put("type", field.type());
            map.put("input", field.input());
            map.put("aggregate", field.aggregate());
            encoded.add(map);
        }
        return encoded;
    }

    private static ParameterValue.DxfLayersValue normalizeDxfLayers(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.DxfLayersValue layers) {
            return layers;
        }
        List<?> items = raw instanceof List<?> list ? list : List.of(raw);
        List<ParameterValue.DxfLayer> layers = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item instanceof ParameterValue.DxfLayer layer) {
                layers.add(layer);
                continue;
            }
            if (item instanceof Path path) {
                layers.add(new ParameterValue.DxfLayer(path.toString(), null, null, null, null));
                continue;
            }
            if (item instanceof CharSequence text) {
                layers.add(new ParameterValue.DxfLayer(text.toString(), null, null, null, null));
                continue;
            }
            if (!(item instanceof Map<?, ?> map)) {
                throw invalid(descriptor, "DXF layer entries must be objects or layer references, got: " + item);
            }
            Map<String, Object> values = asStringMap(descriptor, map, "DXF layer entry");
            rejectUnknownKeys(descriptor, values, List.of(
                    "layer", "attributeIndex", "buildDataDefinedBlocks",
                    "dataDefinedBlocksMaximumNumberOfClasses", "overriddenLayerName"));
            layers.add(new ParameterValue.DxfLayer(
                    mapString(descriptor, values, "layer", true),
                    mapInt(descriptor, values, "attributeIndex", false),
                    mapBoolean(descriptor, values, "buildDataDefinedBlocks"),
                    mapInt(descriptor, values, "dataDefinedBlocksMaximumNumberOfClasses", false),
                    mapString(descriptor, values, "overriddenLayerName", false)));
        }
        return new ParameterValue.DxfLayersValue(layers);
    }

    private static void validateDxfLayers(ParameterDescriptor descriptor, ParameterValue.DxfLayersValue value) {
        if (value.layers().isEmpty()) {
            throw invalid(descriptor, "expects at least one DXF layer");
        }
        for (ParameterValue.DxfLayer layer : value.layers()) {
            requireNonBlankReference(descriptor, layer.layer());
        }
    }

    private static List<Map<String, Object>> encodeDxfLayers(ParameterValue.DxfLayersValue value) {
        List<Map<String, Object>> encoded = new ArrayList<>(value.layers().size());
        for (ParameterValue.DxfLayer layer : value.layers()) {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            map.put("layer", layer.layer());
            if (layer.attributeIndex() != null) {
                map.put("attributeIndex", layer.attributeIndex());
            }
            if (layer.buildDataDefinedBlocks() != null) {
                map.put("buildDataDefinedBlocks", layer.buildDataDefinedBlocks());
            }
            if (layer.dataDefinedBlocksMaximumNumberOfClasses() != null) {
                map.put("dataDefinedBlocksMaximumNumberOfClasses",
                        layer.dataDefinedBlocksMaximumNumberOfClasses());
            }
            if (layer.overriddenLayerName() != null && !layer.overriddenLayerName().isBlank()) {
                map.put("overriddenLayerName", layer.overriddenLayerName());
            }
            encoded.add(map);
        }
        return encoded;
    }

    private static ParameterValue.AlignedRasterLayersValue normalizeAlignedRasters(
            ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.AlignedRasterLayersValue layers) {
            return layers;
        }
        List<?> items = raw instanceof List<?> list ? list : List.of(raw);
        List<ParameterValue.AlignedRasterLayer> layers = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item instanceof ParameterValue.AlignedRasterLayer layer) {
                layers.add(layer);
                continue;
            }
            if (item instanceof Path path) {
                layers.add(new ParameterValue.AlignedRasterLayer(path.toString(), null, null, null));
                continue;
            }
            if (item instanceof CharSequence text) {
                layers.add(new ParameterValue.AlignedRasterLayer(text.toString(), null, null, null));
                continue;
            }
            if (!(item instanceof Map<?, ?> map)) {
                throw invalid(descriptor, "aligned raster entries must be objects or layer references, got: " + item);
            }
            Map<String, Object> values = asStringMap(descriptor, map, "aligned raster entry");
            rejectUnknownKeys(descriptor, values, List.of("inputFile", "outputFile", "resampleMethod", "rescale"));
            layers.add(new ParameterValue.AlignedRasterLayer(
                    mapString(descriptor, values, "inputFile", true),
                    mapString(descriptor, values, "outputFile", false),
                    mapInt(descriptor, values, "resampleMethod", false),
                    mapBoolean(descriptor, values, "rescale")));
        }
        return new ParameterValue.AlignedRasterLayersValue(layers);
    }

    private static void validateAlignedRasters(ParameterDescriptor descriptor, ParameterValue.AlignedRasterLayersValue value) {
        if (value.layers().isEmpty()) {
            throw invalid(descriptor, "expects at least one raster layer");
        }
        for (ParameterValue.AlignedRasterLayer layer : value.layers()) {
            requireNonBlankReference(descriptor, layer.inputFile());
            requireNonBlankReference(descriptor, layer.outputFile());
        }
    }

    private static List<Map<String, Object>> encodeAlignedRasters(ParameterValue.AlignedRasterLayersValue value) {
        List<Map<String, Object>> encoded = new ArrayList<>(value.layers().size());
        for (ParameterValue.AlignedRasterLayer layer : value.layers()) {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            map.put("inputFile", layer.inputFile());
            map.put("outputFile", layer.outputFile());
            if (layer.resampleMethod() != null) {
                map.put("resampleMethod", layer.resampleMethod());
            }
            if (layer.rescale() != null) {
                map.put("rescale", layer.rescale());
            }
            encoded.add(map);
        }
        return encoded;
    }

    private static ParameterValue.TinInputLayersValue normalizeTinLayers(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.TinInputLayersValue layers) {
            return layers;
        }
        List<?> items = raw instanceof List<?> list ? list : List.of(raw);
        List<ParameterValue.TinInputLayer> layers = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item instanceof ParameterValue.TinInputLayer layer) {
                layers.add(layer);
                continue;
            }
            if (!(item instanceof Map<?, ?> map)) {
                throw invalid(descriptor, "TIN layer entries must be objects or TinInputLayer values, got: " + item);
            }
            Map<String, Object> values = asStringMap(descriptor, map, "TIN layer entry");
            rejectUnknownKeys(descriptor, values, List.of("source", "type", "attributeIndex"));
            layers.add(new ParameterValue.TinInputLayer(
                    mapString(descriptor, values, "source", true),
                    mapInt(descriptor, values, "type", true),
                    mapInt(descriptor, values, "attributeIndex", true)));
        }
        return new ParameterValue.TinInputLayersValue(layers);
    }

    private static void validateTinLayers(ParameterDescriptor descriptor, ParameterValue.TinInputLayersValue value) {
        if (value.layers().isEmpty()) {
            throw invalid(descriptor, "expects at least one TIN input layer");
        }
        for (ParameterValue.TinInputLayer layer : value.layers()) {
            requireNonBlankReference(descriptor, layer.source());
            if (layer.type() == null || layer.attributeIndex() == null) {
                throw invalid(descriptor, "TIN input layers require type and attributeIndex");
            }
        }
    }

    private static List<Map<String, Object>> encodeTinLayers(ParameterValue.TinInputLayersValue value) {
        List<Map<String, Object>> encoded = new ArrayList<>(value.layers().size());
        for (ParameterValue.TinInputLayer layer : value.layers()) {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            map.put("source", layer.source());
            map.put("type", layer.type());
            map.put("attributeIndex", layer.attributeIndex());
            encoded.add(map);
        }
        return encoded;
    }

    private static ParameterValue.VectorTileLayersValue normalizeVectorTileLayers(
            ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.VectorTileLayersValue layers) {
            return layers;
        }
        List<?> items = raw instanceof List<?> list ? list : List.of(raw);
        List<ParameterValue.VectorTileLayer> layers = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item instanceof ParameterValue.VectorTileLayer layer) {
                layers.add(layer);
                continue;
            }
            if (item instanceof Path path) {
                layers.add(new ParameterValue.VectorTileLayer(path.toString(), null, null, null, null));
                continue;
            }
            if (item instanceof CharSequence text) {
                layers.add(new ParameterValue.VectorTileLayer(text.toString(), null, null, null, null));
                continue;
            }
            if (!(item instanceof Map<?, ?> map)) {
                throw invalid(descriptor, "vector tile layer entries must be objects or layer references, got: " + item);
            }
            Map<String, Object> values = asStringMap(descriptor, map, "vector tile layer entry");
            rejectUnknownKeys(descriptor, values, List.of("layer", "filterExpression", "layerName", "minZoom", "maxZoom"));
            layers.add(new ParameterValue.VectorTileLayer(
                    mapString(descriptor, values, "layer", true),
                    mapString(descriptor, values, "filterExpression", false),
                    mapString(descriptor, values, "layerName", false),
                    mapInt(descriptor, values, "minZoom", false),
                    mapInt(descriptor, values, "maxZoom", false)));
        }
        return new ParameterValue.VectorTileLayersValue(layers);
    }

    private static void validateVectorTileLayers(
            ParameterDescriptor descriptor, ParameterValue.VectorTileLayersValue value) {
        if (value.layers().isEmpty()) {
            throw invalid(descriptor, "expects at least one vector tile layer");
        }
        for (ParameterValue.VectorTileLayer layer : value.layers()) {
            requireNonBlankReference(descriptor, layer.layer());
            if (layer.minZoom() != null && layer.minZoom() < 0) {
                throw invalid(descriptor, "minZoom must be >= 0");
            }
            if (layer.maxZoom() != null && layer.maxZoom() < 0) {
                throw invalid(descriptor, "maxZoom must be >= 0");
            }
        }
    }

    private static List<Map<String, Object>> encodeVectorTileLayers(ParameterValue.VectorTileLayersValue value) {
        List<Map<String, Object>> encoded = new ArrayList<>(value.layers().size());
        for (ParameterValue.VectorTileLayer layer : value.layers()) {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            map.put("layer", layer.layer());
            if (layer.filterExpression() != null && !layer.filterExpression().isBlank()) {
                map.put("filterExpression", layer.filterExpression());
            }
            if (layer.layerName() != null && !layer.layerName().isBlank()) {
                map.put("layerName", layer.layerName());
            }
            if (layer.minZoom() != null) {
                map.put("minZoom", layer.minZoom());
            }
            if (layer.maxZoom() != null) {
                map.put("maxZoom", layer.maxZoom());
            }
            encoded.add(map);
        }
        return encoded;
    }

    private static ParameterValue.MeshDatasetGroupsValue normalizeMeshDatasetGroups(
            ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.MeshDatasetGroupsValue groups) {
            return groups;
        }
        List<?> items = raw instanceof List<?> list ? list : List.of(raw);
        List<Integer> groups = new ArrayList<>(items.size());
        for (Object item : items) {
            groups.add(toRequiredInt(descriptor, item, "mesh dataset group index"));
        }
        return new ParameterValue.MeshDatasetGroupsValue(groups);
    }

    private static void validateMeshDatasetGroups(
            ParameterDescriptor descriptor, ParameterValue.MeshDatasetGroupsValue value) {
        for (Integer group : value.groups()) {
            if (group == null || group < 0) {
                throw invalid(descriptor, "mesh dataset group indexes must be >= 0");
            }
        }
    }

    private static ParameterValue.MeshDatasetTimeValue normalizeMeshDatasetTime(
            ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.MeshDatasetTimeValue time) {
            return time;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw invalid(descriptor, "expects a mesh dataset time object with a 'type' key, got: " + raw);
        }
        Map<String, Object> values = asStringMap(descriptor, map, "mesh dataset time");
        rejectUnknownKeys(descriptor, values, List.of("type", "value"));
        String type = mapString(descriptor, values, "type", true);
        Object value = values.get("value");
        List<Integer> step = null;
        String dateTime = null;
        if ("dataset-time-step".equals(type)) {
            if (!(value instanceof List<?> list) || list.size() != 2) {
                throw invalid(descriptor, "mesh dataset time 'dataset-time-step' requires value [start, end]");
            }
            step = List.of(toRequiredInt(descriptor, list.get(0), "dataset step start"),
                    toRequiredInt(descriptor, list.get(1), "dataset step end"));
        } else if ("defined-date-time".equals(type)) {
            if (!(value instanceof CharSequence text) || text.toString().isBlank()) {
                throw invalid(descriptor, "mesh dataset time 'defined-date-time' requires an ISO date-time string");
            }
            dateTime = text.toString();
        }
        return new ParameterValue.MeshDatasetTimeValue(type, step, dateTime);
    }

    private static void validateMeshDatasetTime(
            ParameterDescriptor descriptor, ParameterValue.MeshDatasetTimeValue value) {
        Set<String> types = Set.of("static", "current-context-time", "dataset-time-step", "defined-date-time");
        if (value.type() == null || !types.contains(value.type())) {
            throw invalid(descriptor, "mesh dataset time type must be one of " + types + ", got: " + value.type());
        }
        if ("dataset-time-step".equals(value.type())) {
            if (value.datasetStep() == null || value.datasetStep().size() != 2) {
                throw invalid(descriptor, "mesh dataset time 'dataset-time-step' requires two step indexes");
            }
        } else if ("defined-date-time".equals(value.type())) {
            requireNonBlankReference(descriptor, value.dateTime());
        }
    }

    private static Object encodeMeshDatasetTime(ParameterValue.MeshDatasetTimeValue value) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("type", value.type());
        if ("dataset-time-step".equals(value.type())) {
            map.put("value", List.copyOf(value.datasetStep()));
        } else if ("defined-date-time".equals(value.type())) {
            map.put("value", value.dateTime());
        }
        return map;
    }

    private static ParameterValue.InterpolationDataValue normalizeInterpolationData(
            ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.InterpolationDataValue data) {
            return data;
        }
        List<ParameterValue.InterpolationSource> sources = new ArrayList<>();
        if (raw instanceof CharSequence text) {
            String content = text.toString().trim();
            if (content.isEmpty()) {
                throw invalid(descriptor, "interpolation data must not be blank");
            }
            for (String row : content.split("::\\|::", -1)) {
                String[] parts = row.split("::~::", -1);
                if (parts.length != 4) {
                    throw invalid(descriptor, "interpolation data row must contain 4 '::~::' separated values: " + row);
                }
                sources.add(new ParameterValue.InterpolationSource(
                        parts[0].trim(),
                        parseIntegerText(descriptor, parts[1], "valueSource"),
                        parseIntegerText(descriptor, parts[2], "attributeIndex"),
                        parseIntegerText(descriptor, parts[3], "sourceType")));
            }
        } else if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof ParameterValue.InterpolationSource source) {
                    sources.add(source);
                    continue;
                }
                if (!(item instanceof Map<?, ?> map)) {
                    throw invalid(descriptor, "interpolation data entries must be objects or InterpolationSource values");
                }
                Map<String, Object> values = asStringMap(descriptor, map, "interpolation source");
                rejectUnknownKeys(descriptor, values, List.of("source", "valueSource", "attributeIndex", "sourceType"));
                sources.add(new ParameterValue.InterpolationSource(
                        mapString(descriptor, values, "source", true),
                        mapInt(descriptor, values, "valueSource", true),
                        mapInt(descriptor, values, "attributeIndex", true),
                        mapInt(descriptor, values, "sourceType", true)));
            }
        } else {
            throw invalid(descriptor, "expects interpolation data as a string or list of source objects, got: " + raw);
        }
        return new ParameterValue.InterpolationDataValue(sources);
    }

    private static void validateInterpolationData(
            ParameterDescriptor descriptor, ParameterValue.InterpolationDataValue value) {
        if (value.sources().isEmpty()) {
            throw invalid(descriptor, "interpolation data must contain at least one source");
        }
        for (ParameterValue.InterpolationSource source : value.sources()) {
            requireNonBlankReference(descriptor, source.source());
            if (source.valueSource() == null || source.attributeIndex() == null || source.sourceType() == null) {
                throw invalid(descriptor, "interpolation source requires valueSource, attributeIndex and sourceType");
            }
        }
    }

    private static String encodeInterpolationData(ParameterValue.InterpolationDataValue value) {
        List<String> rows = new ArrayList<>(value.sources().size());
        for (ParameterValue.InterpolationSource source : value.sources()) {
            rows.add(source.source() + "::~::" + source.valueSource() + "::~::"
                    + source.attributeIndex() + "::~::" + source.sourceType());
        }
        return String.join("::|::", rows);
    }

    private static ParameterValue.ReliefColorsValue normalizeReliefColors(ParameterDescriptor descriptor, Object raw) {
        if (raw instanceof ParameterValue.ReliefColorsValue colors) {
            return colors;
        }
        List<ParameterValue.ReliefColor> colors = new ArrayList<>();
        if (raw instanceof CharSequence text) {
            String content = text.toString().trim();
            if (content.isEmpty()) {
                throw invalid(descriptor, "relief colors must not be blank");
            }
            for (String row : content.split(";")) {
                String[] parts = row.split(",", -1);
                if (parts.length != 5) {
                    throw invalid(descriptor, "each relief color must contain 5 comma-separated values: " + row);
                }
                colors.add(new ParameterValue.ReliefColor(
                        parseFiniteDouble(descriptor, parts[0], "relief color low"),
                        parseFiniteDouble(descriptor, parts[1], "relief color high"),
                        parseIntegerText(descriptor, parts[2], "red"),
                        parseIntegerText(descriptor, parts[3], "green"),
                        parseIntegerText(descriptor, parts[4], "blue")));
            }
        } else if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof ParameterValue.ReliefColor color) {
                    colors.add(color);
                    continue;
                }
                if (item instanceof List<?> parts && parts.size() == 5) {
                    colors.add(new ParameterValue.ReliefColor(
                            toFiniteDouble(descriptor, parts.get(0), "relief color low"),
                            toFiniteDouble(descriptor, parts.get(1), "relief color high"),
                            toRequiredInt(descriptor, parts.get(2), "red"),
                            toRequiredInt(descriptor, parts.get(3), "green"),
                            toRequiredInt(descriptor, parts.get(4), "blue")));
                    continue;
                }
                throw invalid(descriptor, "relief colors must be 5-element lists or ReliefColor values, got: " + item);
            }
        } else {
            throw invalid(descriptor, "expects relief colors as a string or list of colors, got: " + raw);
        }
        return new ParameterValue.ReliefColorsValue(colors);
    }

    private static void validateReliefColors(ParameterDescriptor descriptor, ParameterValue.ReliefColorsValue value) {
        if (value.colors().isEmpty()) {
            throw invalid(descriptor, "relief colors must contain at least one color class");
        }
        for (ParameterValue.ReliefColor color : value.colors()) {
            if (!Double.isFinite(color.low()) || !Double.isFinite(color.high())) {
                throw invalid(descriptor, "relief color bounds must be finite numbers");
            }
            if (color.red() < 0 || color.red() > 255 || color.green() < 0 || color.green() > 255
                    || color.blue() < 0 || color.blue() > 255) {
                throw invalid(descriptor, "relief color RGB components must be between 0 and 255");
            }
        }
    }

    private static String encodeReliefColors(ParameterValue.ReliefColorsValue value) {
        List<String> parts = new ArrayList<>(value.colors().size());
        for (ParameterValue.ReliefColor color : value.colors()) {
            parts.add(formatNumber(color.low()) + "," + formatNumber(color.high()) + ","
                    + color.red() + "," + color.green() + "," + color.blue());
        }
        return String.join(";", parts);
    }

    private static Map<String, Object> asStringMap(ParameterDescriptor descriptor, Map<?, ?> map, String label) {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null) {
                throw invalid(descriptor, label + " contains a null key");
            }
            result.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return result;
    }

    private static void rejectUnknownKeys(ParameterDescriptor descriptor, Map<String, Object> map, List<String> allowed) {
        for (String key : map.keySet()) {
            if (!allowed.contains(key)) {
                throw invalid(descriptor, "unknown key '" + key + "' in structured parameter value; allowed=" + allowed);
            }
        }
    }

    private static String mapString(ParameterDescriptor descriptor, Map<String, Object> map, String key, boolean required) {
        Object value = map.get(key);
        if (value == null) {
            if (required) {
                throw invalid(descriptor, "requires '" + key + "'");
            }
            return null;
        }
        if (!(value instanceof CharSequence text)) {
            throw invalid(descriptor, "'" + key + "' must be a string, got: " + value);
        }
        String result = text.toString();
        if (required) {
            requireNonBlankReference(descriptor, result);
        }
        return result;
    }

    private static Integer mapInt(ParameterDescriptor descriptor, Map<String, Object> map, String key, boolean required) {
        Object value = map.get(key);
        if (value == null) {
            if (required) {
                throw invalid(descriptor, "requires '" + key + "'");
            }
            return null;
        }
        return toRequiredInt(descriptor, value, key);
    }

    private static Boolean mapBoolean(ParameterDescriptor descriptor, Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof CharSequence text) {
            String trimmed = text.toString().trim();
            if ("true".equalsIgnoreCase(trimmed)) {
                return true;
            }
            if ("false".equalsIgnoreCase(trimmed)) {
                return false;
            }
        }
        throw invalid(descriptor, "'" + key + "' must be a boolean, got: " + value);
    }

    private static Integer toRequiredInt(ParameterDescriptor descriptor, Object raw, String label) {
        if (raw instanceof Number number) {
            double asDouble = number.doubleValue();
            int value = number.intValue();
            if (Double.isFinite(asDouble) && asDouble == value) {
                return value;
            }
        } else if (raw instanceof CharSequence text) {
            try {
                return Integer.parseInt(text.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        throw invalid(descriptor, label + " must be an integer, got: " + raw);
    }

    private static Integer parseIntegerText(ParameterDescriptor descriptor, String raw, String label) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw invalid(descriptor, label + " must be an integer, got: " + raw);
        }
    }

    private static void requireNonBlankString(ParameterDescriptor descriptor, ParameterValue value) {
        ParameterValue.StringValue string = requireValue(descriptor, value, ParameterValue.StringValue.class);
        requireNonBlankReference(descriptor, string.value());
    }

    private static void requireNonBlankReference(ParameterDescriptor descriptor, String reference) {
        if (reference == null || reference.isBlank()) {
            throw invalid(descriptor, "must not be blank");
        }
    }

    private static boolean isIntegral(Number number) {
        if (number instanceof Byte || number instanceof Short || number instanceof Integer || number instanceof Long) {
            return true;
        }
        if (number instanceof java.math.BigInteger) {
            return true;
        }
        if (number instanceof java.math.BigDecimal decimal) {
            return decimal.stripTrailingZeros().scale() <= 0;
        }
        double value = number.doubleValue();
        return Double.isFinite(value) && value == Math.rint(value);
    }

    private static Object encodeNumber(ParameterValue.NumberValue value) {
        Number number = value.value();
        if (number instanceof Integer || number instanceof Long) {
            return number;
        }
        if (number instanceof Short || number instanceof Byte) {
            return number.intValue();
        }
        if (number instanceof java.math.BigInteger integer) {
            return integer.bitLength() < 64 ? integer.longValue() : integer.doubleValue();
        }
        if (number instanceof java.math.BigDecimal decimal) {
            if (decimal.stripTrailingZeros().scale() <= 0) {
                try {
                    return decimal.longValueExact();
                } catch (ArithmeticException ignored) {
                    return decimal.doubleValue();
                }
            }
            return decimal.doubleValue();
        }
        return number.doubleValue();
    }

    private static double toFiniteDouble(ParameterDescriptor descriptor, Object raw, String label) {
        if (raw instanceof Number number) {
            double value = number.doubleValue();
            if (Double.isFinite(value)) {
                return value;
            }
        } else if (raw instanceof CharSequence text) {
            return parseFiniteDouble(descriptor, text, label);
        }
        throw invalid(descriptor, "expects numeric " + label + ", got: " + raw);
    }

    private static double parseFiniteDouble(ParameterDescriptor descriptor, Object raw, String label) {
        if (raw instanceof Number number) {
            double value = number.doubleValue();
            if (Double.isFinite(value)) {
                return value;
            }
        } else if (raw instanceof CharSequence text) {
            try {
                double value = Double.parseDouble(text.toString().trim());
                if (Double.isFinite(value)) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        throw invalid(descriptor, "expects numeric " + label + ", got: " + raw);
    }

    private static String formatNumber(Number number) {
        double value = number.doubleValue();
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }
}
