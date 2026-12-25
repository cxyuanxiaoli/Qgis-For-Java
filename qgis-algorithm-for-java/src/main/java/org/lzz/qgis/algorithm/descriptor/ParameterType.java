package org.lzz.qgis.algorithm.descriptor;

/** Typed QGIS parameter type; unknown ids use {@link UnknownParameterType}. */
public sealed interface ParameterType permits StandardParameterType, UnknownParameterType {

    /** Raw QGIS type id, e.g. {@code source}, {@code raster}, {@code fileDestination}. */
    String id();

    ParameterCategory category();

    static ParameterType fromId(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return new UnknownParameterType("");
        }
        return StandardParameterType.find(rawId)
                .map(type -> (ParameterType) type)
                .orElseGet(() -> new UnknownParameterType(rawId));
    }
}
