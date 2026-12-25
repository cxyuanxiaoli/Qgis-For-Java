package org.lzz.qgis.runtime.raw;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Raw parameter metadata; values and nested maps/lists are immutable copies. */
public record RawParameter(
        String name,
        String type,
        String description,
        boolean required,
        Object defaultValue,
        List<String> enumValues,
        boolean advanced,
        boolean destination,
        List<String> acceptableValues,
        Map<String, Object> metadata,
        Map<String, Object> rawDefinition,
        String typeName,
        String typeDescription) {

    public RawParameter {
        enumValues = enumValues == null ? List.of() : List.copyOf(enumValues);
        acceptableValues = acceptableValues == null ? List.of() : List.copyOf(acceptableValues);
        metadata = immutableMap(metadata);
        rawDefinition = immutableMap(rawDefinition);
        typeName = typeName == null ? "" : typeName;
        typeDescription = typeDescription == null ? "" : typeDescription;
    }

    private static Map<String, Object> immutableMap(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            copy.put(String.valueOf(entry.getKey()), immutableValue(entry.getValue()));
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Object immutableValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return immutableMap(map);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(immutableValue(item));
            }
            return Collections.unmodifiableList(copy);
        }
        return value;
    }
}
