package org.lzz.qgis.algorithm.descriptor;

/** Placeholder for types outside {@link StandardParameterType}; execution is unsupported. */
public record UnknownParameterType(String id) implements ParameterType {

    public UnknownParameterType {
        id = id == null ? "" : id;
    }

    @Override
    public ParameterCategory category() {
        return ParameterCategory.CUSTOM;
    }
}
