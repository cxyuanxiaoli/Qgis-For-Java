package org.lzz.qgis.algorithm.descriptor;

import java.util.ArrayList;
import java.util.List;

/** Typed parameter value; plain Java values passed to the service are normalized into these types. */
public sealed interface ParameterValue permits
        ParameterValue.BooleanValue,
        ParameterValue.NumberValue,
        ParameterValue.StringValue,
        ParameterValue.PathValue,
        ParameterValue.EnumValue,
        ParameterValue.LayerValue,
        ParameterValue.LayerListValue,
        ParameterValue.ExtentValue,
        ParameterValue.PointValue,
        ParameterValue.RangeValue,
        ParameterValue.CrsValue,
        ParameterValue.ColorValue,
        ParameterValue.FieldValue,
        ParameterValue.BandValue,
        ParameterValue.MatrixValue,
        ParameterValue.FieldMappingValue,
        ParameterValue.AggregateValue,
        ParameterValue.DxfLayersValue,
        ParameterValue.AlignedRasterLayersValue,
        ParameterValue.TinInputLayersValue,
        ParameterValue.VectorTileLayersValue,
        ParameterValue.MeshDatasetGroupsValue,
        ParameterValue.MeshDatasetTimeValue,
        ParameterValue.InterpolationDataValue,
        ParameterValue.ReliefColorsValue {

    record BooleanValue(boolean value) implements ParameterValue {
    }

    record NumberValue(Number value) implements ParameterValue {
        public NumberValue {
            if (value == null) {
                throw new IllegalArgumentException("number value must not be null");
            }
        }
    }

    record StringValue(String value) implements ParameterValue {
        public StringValue {
            value = value == null ? "" : value;
        }
    }

    /** Path kept verbatim as text so caller formatting is preserved. */
    record PathValue(String path) implements ParameterValue {
        public PathValue {
            path = path == null ? "" : path;
        }
    }

    record EnumChoice(int index, String label) {
    }

    record EnumValue(List<EnumChoice> selections) implements ParameterValue {
        public EnumValue {
            selections = selections == null ? List.of() : List.copyOf(selections);
        }
    }

    record LayerValue(String reference) implements ParameterValue {
        public LayerValue {
            reference = reference == null ? "" : reference;
        }
    }

    record LayerListValue(List<String> references) implements ParameterValue {
        public LayerListValue {
            references = references == null ? List.of() : List.copyOf(references);
        }
    }

    /** Extent in QGIS order: xMin, xMax, yMin, yMax. */
    record ExtentValue(double xMin, double xMax, double yMin, double yMax) implements ParameterValue {
    }

    record PointValue(double x, double y) implements ParameterValue {
    }

    record RangeValue(Number min, Number max) implements ParameterValue {
        public RangeValue {
            if (min == null || max == null) {
                throw new IllegalArgumentException("range bounds must not be null");
            }
        }
    }

    record CrsValue(String definition) implements ParameterValue {
        public CrsValue {
            definition = definition == null ? "" : definition;
        }
    }

    record ColorValue(String representation) implements ParameterValue {
        public ColorValue {
            representation = representation == null ? "" : representation;
        }
    }

    record FieldValue(List<String> names) implements ParameterValue {
        public FieldValue {
            names = names == null ? List.of() : List.copyOf(names);
        }
    }

    record BandValue(List<Integer> bands) implements ParameterValue {
        public BandValue {
            bands = bands == null ? List.of() : List.copyOf(bands);
        }
    }

    record MatrixValue(List<List<Object>> rows) implements ParameterValue {
        public MatrixValue {
            if (rows == null) {
                rows = List.of();
            }
            List<List<Object>> copy = new ArrayList<>(rows.size());
            for (List<Object> row : rows) {
                copy.add(row == null ? List.of() : List.copyOf(row));
            }
            rows = List.copyOf(copy);
        }
    }

    /** Field mapping entry; {@code type} is the QGIS QMetaType code (2 integer, 10 string). */
    record FieldMapping(
            String name,
            Integer type,
            String expression,
            Integer length,
            Integer precision,
            Integer subType,
            String subName,
            String alias,
            String comment) {
    }

    record FieldMappingValue(List<FieldMapping> mappings) implements ParameterValue {
        public FieldMappingValue {
            mappings = mappings == null ? List.of() : List.copyOf(mappings);
        }
    }

    record AggregateField(String name, Integer type, String input, String aggregate) {
    }

    record AggregateValue(List<AggregateField> aggregates) implements ParameterValue {
        public AggregateValue {
            aggregates = aggregates == null ? List.of() : List.copyOf(aggregates);
        }
    }

    record DxfLayer(
            String layer,
            Integer attributeIndex,
            Boolean buildDataDefinedBlocks,
            Integer dataDefinedBlocksMaximumNumberOfClasses,
            String overriddenLayerName) {
    }

    record DxfLayersValue(List<DxfLayer> layers) implements ParameterValue {
        public DxfLayersValue {
            layers = layers == null ? List.of() : List.copyOf(layers);
        }
    }

    record AlignedRasterLayer(String inputFile, String outputFile, Integer resampleMethod, Boolean rescale) {
    }

    record AlignedRasterLayersValue(List<AlignedRasterLayer> layers) implements ParameterValue {
        public AlignedRasterLayersValue {
            layers = layers == null ? List.of() : List.copyOf(layers);
        }
    }

    record TinInputLayer(String source, Integer type, Integer attributeIndex) {
    }

    record TinInputLayersValue(List<TinInputLayer> layers) implements ParameterValue {
        public TinInputLayersValue {
            layers = layers == null ? List.of() : List.copyOf(layers);
        }
    }

    record VectorTileLayer(String layer, String filterExpression, String layerName, Integer minZoom, Integer maxZoom) {
    }

    record VectorTileLayersValue(List<VectorTileLayer> layers) implements ParameterValue {
        public VectorTileLayersValue {
            layers = layers == null ? List.of() : List.copyOf(layers);
        }
    }

    record MeshDatasetGroupsValue(List<Integer> groups) implements ParameterValue {
        public MeshDatasetGroupsValue {
            groups = groups == null ? List.of() : List.copyOf(groups);
        }
    }

    /** Mesh dataset time selector: static, current-context-time, dataset-time-step or defined-date-time. */
    record MeshDatasetTimeValue(String type, List<Integer> datasetStep, String dateTime) implements ParameterValue {
        public MeshDatasetTimeValue {
            datasetStep = datasetStep == null ? null : List.copyOf(datasetStep);
        }
    }

    /** IDW source; {@code valueSource}: 0 attribute, 1 Z; {@code sourceType}: 0 points, 1 structure lines. */
    record InterpolationSource(String source, Integer valueSource, Integer attributeIndex, Integer sourceType) {
    }

    record InterpolationDataValue(List<InterpolationSource> sources) implements ParameterValue {
        public InterpolationDataValue {
            sources = sources == null ? List.of() : List.copyOf(sources);
        }
    }

    record ReliefColor(double low, double high, int red, int green, int blue) {
    }

    record ReliefColorsValue(List<ReliefColor> colors) implements ParameterValue {
        public ReliefColorsValue {
            colors = colors == null ? List.of() : List.copyOf(colors);
        }
    }
}
