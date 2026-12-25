package org.lzz.gdal.runtime.algorithm;


import org.lzz.gdal.runtime.GdalException;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterType;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Validates and encodes parameter maps into GDAL argument vectors; flags precede positional arguments. */
final class GdalCmdEncoder {

    private GdalCmdEncoder() {
    }

    static List<String> encode(GdalCmdDescriptor descriptor, Map<String, Object> parameters) {
        Map<String, Object> input = parameters == null ? Map.of() : parameters;
        Map<String, GdalParameterDescriptor> declared = new LinkedHashMap<>();
        for (GdalParameterDescriptor parameter : descriptor.parameters()) {
            declared.put(parameter.name(), parameter);
        }
        for (String key : input.keySet()) {
            if (!declared.containsKey(key)) {
                throw new GdalException("CMD_PARAM_UNKNOWN: unknown parameter '" + key
                        + "' for GDAL command '" + descriptor.id() + "'; known parameters=" + declared.keySet());
            }
        }

        List<String> options = new ArrayList<>();
        List<String> positional = new ArrayList<>();
        for (GdalParameterDescriptor parameter : descriptor.parameters()) {
            Object raw = input.get(parameter.name());
            boolean present = input.containsKey(parameter.name()) && raw != null;
            if (!present && parameter.required()) {
                throw new GdalException("CMD_PARAM_MISSING: required parameter '" + parameter.name()
                        + "' is missing for GDAL command '" + descriptor.id() + "'");
            }
            if (parameter.type() == GdalParameterType.BOOLEAN) {
                boolean enabled = present ? boolValue(parameter, raw) : "true".equals(parameter.defaultValue());
                if (enabled) {
                    if (parameter.cliFlag() == null) {
                        throw new GdalException("CMD_PARAM_INVALID: boolean parameter '"
                                + parameter.name() + "' requires a CLI flag");
                    }
                    options.add(parameter.cliFlag());
                }
                continue;
            }
            if (parameter.type() == GdalParameterType.RAW_ARGS) {
                if (present) {
                    options.addAll(rawArgs(parameter, raw));
                }
                continue;
            }
            if (!present) {
                if (parameter.defaultValue() != null && parameter.cliFlag() != null) {
                    options.add(parameter.cliFlag());
                    options.add(parameter.defaultValue());
                }
                continue;
            }
            List<String> values = normalizeValues(parameter, raw);
            if (values.isEmpty()) {
                throw new GdalException("CMD_PARAM_INVALID: parameter '" + parameter.name()
                        + "' must not be empty");
            }
            if (parameter.arity() > 1) {
                values = splitArity(parameter, values);
            }
            if (parameter.cliFlag() == null) {
                positional.addAll(values);
            } else if (parameter.repeated()) {
                for (String value : values) {
                    options.add(parameter.cliFlag());
                    options.add(value);
                }
            } else {
                options.add(parameter.cliFlag());
                options.addAll(values);
            }
        }
        List<String> result = new ArrayList<>(options.size() + positional.size());
        result.addAll(options);
        result.addAll(positional);
        return List.copyOf(result);
    }

    private static List<String> splitArity(GdalParameterDescriptor parameter, List<String> values) {
        String joined = String.join(" ", values).trim();
        String[] tokens = joined.split("\\s+");
        if (tokens.length != parameter.arity()) {
            throw invalid(parameter, "expects " + parameter.arity() + " whitespace-separated values, got "
                    + tokens.length + " ('" + joined + "')");
        }
        return List.of(tokens);
    }

    private static boolean boolValue(GdalParameterDescriptor parameter, Object raw) {
        if (raw instanceof Boolean bool) {
            return bool;
        }
        if (raw instanceof CharSequence text) {
            String value = text.toString().trim();
            if ("true".equalsIgnoreCase(value) || "1".equals(value)) {
                return true;
            }
            if ("false".equalsIgnoreCase(value) || "0".equals(value)) {
                return false;
            }
        }
        throw invalid(parameter, "expects a boolean value");
    }

    private static List<String> normalizeValues(GdalParameterDescriptor parameter, Object raw) {
        return switch (parameter.type()) {
            case INTEGER -> List.of(integerValue(parameter, raw));
            case REAL -> List.of(realValue(parameter, raw));
            case STRING, PATH, DATASET -> List.of(stringValue(parameter, raw));
            case ENUM -> List.of(enumValue(parameter, raw));
            case STRING_LIST, DATASET_LIST -> listValues(parameter, raw);
            case KEY_VALUE_MAP -> keyValueValues(parameter, raw);
            default -> throw invalid(parameter, "unsupported parameter type " + parameter.type());
        };
    }

    private static String integerValue(GdalParameterDescriptor parameter, Object raw) {
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return Long.toString(((Number) raw).longValue());
        }
        String text = plainText(parameter, raw);
        try {
            return Long.toString(Long.parseLong(text));
        } catch (NumberFormatException e) {
            throw invalid(parameter, "expects an integer, got '" + text + "'");
        }
    }

    private static String realValue(GdalParameterDescriptor parameter, Object raw) {
        if (raw instanceof Number number) {
            String text = number.toString();
            if (text.endsWith(".0")) {
                text = text.substring(0, text.length() - 2);
            }
            return text;
        }
        String text = plainText(parameter, raw);
        try {
            Double.parseDouble(text);
            return text;
        } catch (NumberFormatException e) {
            throw invalid(parameter, "expects a number, got '" + text + "'");
        }
    }

    private static String stringValue(GdalParameterDescriptor parameter, Object raw) {
        String text = plainText(parameter, raw);
        if (text.isEmpty()) {
            throw invalid(parameter, "must not be blank");
        }
        return text;
    }

    private static String enumValue(GdalParameterDescriptor parameter, Object raw) {
        String text = stringValue(parameter, raw);
        if (!parameter.choices().isEmpty() && !parameter.choices().contains(text)) {
            throw invalid(parameter, "expects one of " + parameter.choices() + ", got '" + text + "'");
        }
        return text;
    }

    private static List<String> listValues(GdalParameterDescriptor parameter, Object raw) {
        List<?> items = asList(raw);
        if (items == null) {
            return List.of(stringValue(parameter, raw));
        }
        List<String> result = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item == null) {
                throw invalid(parameter, "list elements must not be null");
            }
            result.add(stringValue(parameter, item));
        }
        return result;
    }

    private static List<String> keyValueValues(GdalParameterDescriptor parameter, Object raw) {
        List<String> entries = new ArrayList<>();
        if (raw instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                entries.add(keyValue(parameter, String.valueOf(entry.getKey()), String.valueOf(entry.getValue())));
            }
        } else {
            List<?> items = asList(raw);
            if (items == null) {
                items = List.of(raw);
            }
            for (Object item : items) {
                String text = plainText(parameter, item);
                int separator = text.indexOf('=');
                if (separator < 1) {
                    throw invalid(parameter, "key/value option must use KEY=VALUE form, got '" + text + "'");
                }
                entries.add(keyValue(parameter, text.substring(0, separator), text.substring(separator + 1)));
            }
        }
        return entries;
    }

    private static String keyValue(GdalParameterDescriptor parameter, String key, String value) {
        if (key == null || key.isBlank() || key.indexOf('=') >= 0 || containsWhitespace(key)) {
            throw invalid(parameter, "invalid option key '" + key + "'");
        }
        if (value == null || value.isBlank()) {
            throw invalid(parameter, "invalid empty value for option key '" + key + "'");
        }
        return key + "=" + value;
    }

    private static List<String> rawArgs(GdalParameterDescriptor parameter, Object raw) {
        List<?> items = asList(raw);
        if (items == null) {
            items = List.of(raw);
        }
        List<String> result = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item == null) {
                throw invalid(parameter, "raw arguments must not contain null");
            }
            result.add(plainText(parameter, item));
        }
        return result;
    }

    private static String plainText(GdalParameterDescriptor parameter, Object raw) {
        if (raw instanceof CharSequence text) {
            return text.toString();
        }
        if (raw instanceof Path path) {
            return path.toString();
        }
        if (raw instanceof Number || raw instanceof Boolean) {
            return raw.toString();
        }
        throw invalid(parameter, "expects a string, Path or scalar value, got "
                + (raw.getClass().getSimpleName()));
    }

    private static List<?> asList(Object raw) {
        if (raw instanceof List<?> list) {
            return list;
        }
        if (raw instanceof Object[] array) {
            return java.util.Arrays.asList(array);
        }
        return null;
    }

    private static boolean containsWhitespace(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static GdalException invalid(GdalParameterDescriptor parameter, String message) {
        return new GdalException("CMD_PARAM_INVALID: parameter '" + parameter.name() + "' " + message);
    }
}
