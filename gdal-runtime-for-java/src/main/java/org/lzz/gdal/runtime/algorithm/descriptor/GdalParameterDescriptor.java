package org.lzz.gdal.runtime.algorithm.descriptor;

import java.util.List;

/** Typed description of one GDAL command parameter. */
public record GdalParameterDescriptor(
        String name,
        GdalParameterType type,
        String cliFlag,
        boolean required,
        boolean repeated,
        String defaultValue,
        List<String> choices,
        String metavar,
        String description,
        int arity) {

    public GdalParameterDescriptor {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("parameter name must not be blank");
        }
        if (type == null) {
            throw new IllegalArgumentException("parameter type must not be null: " + name);
        }
        if (arity < 1) {
            throw new IllegalArgumentException("arity must be >= 1: " + name);
        }
        choices = choices == null ? List.of() : List.copyOf(choices);
        cliFlag = cliFlag == null || cliFlag.isBlank() ? null : cliFlag;
        defaultValue = defaultValue == null || defaultValue.isBlank() ? null : defaultValue;
        metavar = metavar == null || metavar.isBlank() ? null : metavar;
        description = description == null ? "" : description;
    }

    public static GdalParameterDescriptor positional(
            String name, GdalParameterType type, boolean required, String description) {
        return new GdalParameterDescriptor(name, type, null, required, false, null, List.of(), null, description, 1);
    }

    public static GdalParameterDescriptor flag(
            String name, String cliFlag, String description) {
        return new GdalParameterDescriptor(name, GdalParameterType.BOOLEAN, cliFlag,
                false, false, null, List.of(), null, description, 1);
    }
}
