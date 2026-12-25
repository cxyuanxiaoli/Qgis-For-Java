package org.lzz.qgis.algorithm.descriptor;

import java.util.List;
import java.util.Set;

/** Typed constraints extracted from help metadata; only the section for the parameter type is non-null. */
public final class ParameterConstraints {

    private static final ParameterConstraints EMPTY = new ParameterConstraints(
            null, null, null, null, null, null, null, null, null, null);

    private final NumericRange numeric;
    private final EnumOptions enumOptions;
    private final LayerFilter layerFilter;
    private final FieldFilter fieldFilter;
    private final FileSpec fileSpec;
    private final DestinationSpec destinationSpec;
    private final Dependency dependency;
    private final MatrixSpec matrix;
    private final GeometrySpec geometry;
    private final ColorSpec color;

    private ParameterConstraints(
            NumericRange numeric,
            EnumOptions enumOptions,
            LayerFilter layerFilter,
            FieldFilter fieldFilter,
            FileSpec fileSpec,
            DestinationSpec destinationSpec,
            Dependency dependency,
            MatrixSpec matrix,
            GeometrySpec geometry,
            ColorSpec color) {
        this.numeric = numeric;
        this.enumOptions = enumOptions;
        this.layerFilter = layerFilter;
        this.fieldFilter = fieldFilter;
        this.fileSpec = fileSpec;
        this.destinationSpec = destinationSpec;
        this.dependency = dependency;
        this.matrix = matrix;
        this.geometry = geometry;
        this.color = color;
    }

    public static ParameterConstraints empty() {
        return EMPTY;
    }

    public static ParameterConstraints numeric(NumericRange value) {
        return new ParameterConstraints(value, null, null, null, null, null, null, null, null, null);
    }

    public static ParameterConstraints enumOptions(EnumOptions value) {
        return new ParameterConstraints(null, value, null, null, null, null, null, null, null, null);
    }

    public static ParameterConstraints layers(LayerFilter value) {
        return new ParameterConstraints(null, null, value, null, null, null, null, null, null, null);
    }

    public static ParameterConstraints fields(FieldFilter value) {
        return new ParameterConstraints(null, null, null, value, null, null, null, null, null, null);
    }

    public static ParameterConstraints file(FileSpec value) {
        return new ParameterConstraints(null, null, null, null, value, null, null, null, null, null);
    }

    public static ParameterConstraints destination(DestinationSpec value) {
        return new ParameterConstraints(null, null, null, null, null, value, null, null, null, null);
    }

    public static ParameterConstraints dependency(Dependency value) {
        return new ParameterConstraints(null, null, null, null, null, null, value, null, null, null);
    }

    public static ParameterConstraints matrix(MatrixSpec value) {
        return new ParameterConstraints(null, null, null, null, null, null, null, value, null, null);
    }

    public static ParameterConstraints geometry(GeometrySpec value) {
        return new ParameterConstraints(null, null, null, null, null, null, null, null, value, null);
    }

    public static ParameterConstraints color(ColorSpec value) {
        return new ParameterConstraints(null, null, null, null, null, null, null, null, null, value);
    }

    public NumericRange numeric() {
        return numeric;
    }

    public EnumOptions enumOptions() {
        return enumOptions;
    }

    public LayerFilter layerFilter() {
        return layerFilter;
    }

    public FieldFilter fieldFilter() {
        return fieldFilter;
    }

    public FileSpec fileSpec() {
        return fileSpec;
    }

    public DestinationSpec destinationSpec() {
        return destinationSpec;
    }

    public Dependency dependency() {
        return dependency;
    }

    public MatrixSpec matrix() {
        return matrix;
    }

    public GeometrySpec geometry() {
        return geometry;
    }

    public ColorSpec color() {
        return color;
    }

    /** Numeric bounds and kind ({@code dataType}: 0 integer, 1 double). */
    public record NumericRange(Double min, Double max, Integer dataType, Integer defaultUnit) {
    }

    public record EnumOptions(List<String> options, boolean allowMultiple, boolean usesStaticStrings) {
        public EnumOptions {
            options = options == null ? List.of() : List.copyOf(options);
        }
    }

    /** Layer/source constraints; empty {@code dataTypes} means unrestricted. */
    public record LayerFilter(Set<SourceType> dataTypes, SourceType layerType, Integer minInputs) {
        public LayerFilter {
            dataTypes = dataTypes == null ? Set.of() : Set.copyOf(dataTypes);
        }
    }

    /** Field/band filters; {@code parentLayer} names the layer parameter. */
    public record FieldFilter(Integer dataType, boolean allowMultiple, boolean defaultToAll, String parentLayer) {
    }

    /** File/folder spec; {@code behavior}: 0 existing input, 1 folder input. */
    public record FileSpec(
            Integer behavior,
            String filter,
            String extension,
            Boolean createByDefault,
            Boolean supportsNonFileOutputs,
            Boolean supportsAppend) {
    }

    public record DestinationSpec(
            SourceType dataType,
            Boolean createByDefault,
            Boolean supportsAppend,
            Boolean supportsNonFileOutputs) {
    }

    /** Parameter names referenced by this parameter. */
    public record Dependency(
            String parentLayer,
            String parentConnection,
            String parentSchema,
            String parentLayout,
            String parentMesh,
            String datasetGroups,
            String sourceCrsParameter,
            String destCrsParameter) {
    }

    public record MatrixSpec(List<String> headers, Integer rows, Boolean fixedNumberRows) {
        public MatrixSpec {
            headers = headers == null ? List.of() : List.copyOf(headers);
        }
    }

    public record GeometrySpec(List<Integer> geometryTypes, Boolean multipart) {
        public GeometrySpec {
            geometryTypes = geometryTypes == null ? List.of() : List.copyOf(geometryTypes);
        }
    }

    public record ColorSpec(Boolean opacityEnabled) {
    }
}
