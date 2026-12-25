package org.lzz.qgis.algorithm.descriptor;

/** Broad semantic family of a QGIS parameter type. */
public enum ParameterCategory {
    BOOLEAN,
    STRING,
    NUMERIC,
    ENUM,
    COMPOSITE,
    SPATIAL_GEOMETRY,
    VECTOR_SOURCE,
    RASTER_SOURCE,
    LAYER,
    MULTI_LAYER,
    FIELD,
    FILE_PATH,
    DESTINATION,
    RESOURCE,
    DATABASE,
    CUSTOM
}
