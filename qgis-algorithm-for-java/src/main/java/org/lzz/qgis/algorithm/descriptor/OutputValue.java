package org.lzz.qgis.algorithm.descriptor;

import java.util.ArrayList;
import java.util.List;

/** Typed output value derived from the declared {@link OutputType}; unknown values become {@link VariantOutput}. */
public sealed interface OutputValue permits
        OutputValue.StringOutput,
        OutputValue.NumberOutput,
        OutputValue.BooleanOutput,
        OutputValue.LayerOutput,
        OutputValue.LayersOutput,
        OutputValue.FileOutput,
        OutputValue.VariantOutput {

    record StringOutput(String value) implements OutputValue {
        public StringOutput {
            value = value == null ? "" : value;
        }
    }

    record NumberOutput(Number value) implements OutputValue {
        public NumberOutput {
            if (value == null) {
                throw new IllegalArgumentException("number output must not be null");
            }
        }
    }

    record BooleanOutput(boolean value) implements OutputValue {
    }

    /** Vector/raster/layer/vector-tile/point-cloud outputs represented by a reference or path. */
    record LayerOutput(OutputType type, String reference) implements OutputValue {
        public LayerOutput {
            reference = reference == null ? "" : reference;
        }
    }

    record LayersOutput(List<String> references) implements OutputValue {
        public LayersOutput {
            references = references == null ? List.of() : List.copyOf(references);
        }
    }

    record FileOutput(OutputType type, String path) implements OutputValue {
        public FileOutput {
            path = path == null ? "" : path;
        }
    }

    record VariantOutput(Object value) implements OutputValue {
    }

    /** Wraps a raw runtime output value. */
    static OutputValue from(OutputType declaredType, Object raw) {
        if (raw == null) {
            return new VariantOutput(null);
        }
        if (declaredType == null) {
            return infer(raw);
        }
        return switch (declaredType) {
            case OUTPUT_STRING, OUTPUT_HTML -> raw instanceof CharSequence text
                    ? new StringOutput(text.toString())
                    : new VariantOutput(raw);
            case OUTPUT_NUMBER -> raw instanceof Number number ? new NumberOutput(number) : infer(raw);
            case OUTPUT_BOOLEAN -> raw instanceof Boolean bool ? new BooleanOutput(bool) : infer(raw);
            case OUTPUT_VECTOR, OUTPUT_RASTER, OUTPUT_LAYER, OUTPUT_VECTOR_TILE, OUTPUT_POINT_CLOUD ->
                    raw instanceof CharSequence text ? new LayerOutput(declaredType, text.toString())
                            : new VariantOutput(raw);
            case OUTPUT_FILE, OUTPUT_FOLDER -> raw instanceof CharSequence text
                    ? new FileOutput(declaredType, text.toString())
                    : new VariantOutput(raw);
            case OUTPUT_MULTILAYER -> multilayer(raw);
            case OUTPUT_VARIANT -> new VariantOutput(raw);
        };
    }

    private static OutputValue multilayer(Object raw) {
        if (raw instanceof List<?> list) {
            List<String> references = new ArrayList<>(list.size());
            for (Object item : list) {
                references.add(String.valueOf(item));
            }
            return new LayersOutput(references);
        }
        if (raw instanceof CharSequence text) {
            return new LayersOutput(List.of(text.toString()));
        }
        return new VariantOutput(raw);
    }

    private static OutputValue infer(Object raw) {
        if (raw instanceof Boolean bool) {
            return new BooleanOutput(bool);
        }
        if (raw instanceof Number number) {
            return new NumberOutput(number);
        }
        if (raw instanceof CharSequence text) {
            return new StringOutput(text.toString());
        }
        return new VariantOutput(raw);
    }
}
