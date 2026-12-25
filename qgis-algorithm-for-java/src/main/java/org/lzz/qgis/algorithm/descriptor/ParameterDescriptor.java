package org.lzz.qgis.algorithm.descriptor;

import java.util.List;

/** Typed algorithm parameter metadata. */
public final class ParameterDescriptor {

    private final String name;
    private final ParameterType parameterType;
    private final String description;
    private final boolean required;
    private final boolean advanced;
    private final boolean destination;
    private final List<String> enumValues;
    private final ParameterConstraints constraints;
    private final ParameterValue defaultValue;
    private final String typeName;
    private final String typeDescription;

    public ParameterDescriptor(
            String name,
            ParameterType parameterType,
            String description,
            boolean required,
            boolean advanced,
            boolean destination,
            List<String> enumValues,
            ParameterConstraints constraints,
            ParameterValue defaultValue,
            String typeName,
            String typeDescription) {
        this.name = name;
        this.parameterType = parameterType == null ? new UnknownParameterType("") : parameterType;
        this.description = description == null ? "" : description;
        this.required = required;
        this.advanced = advanced;
        this.destination = destination;
        this.enumValues = enumValues == null ? List.of() : List.copyOf(enumValues);
        this.constraints = constraints == null ? ParameterConstraints.empty() : constraints;
        this.defaultValue = defaultValue;
        this.typeName = typeName == null ? "" : typeName;
        this.typeDescription = typeDescription == null ? "" : typeDescription;
    }

    public String name() {
        return name;
    }

    /** Raw QGIS type id, equal to {@code parameterType().id()}. */
    public String type() {
        return parameterType.id();
    }

    public ParameterType parameterType() {
        return parameterType;
    }

    public String description() {
        return description;
    }

    public boolean required() {
        return required;
    }

    public boolean advanced() {
        return advanced;
    }

    public boolean destination() {
        return destination;
    }

    public List<String> enumValues() {
        return enumValues;
    }

    public ParameterConstraints constraints() {
        return constraints;
    }

    /** Typed default value, or {@code null} when unavailable. */
    public ParameterValue defaultValue() {
        return defaultValue;
    }

    /** Display name of the parameter type. */
    public String typeName() {
        return typeName;
    }

    /** Description of the parameter type. */
    public String typeDescription() {
        return typeDescription;
    }
}
