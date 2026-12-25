package org.lzz.gdal.runtime.algorithm.descriptor;

/**
 * Value types accepted by declared GDAL command parameters.
 */
public enum GdalParameterType {
    BOOLEAN,
    INTEGER,
    REAL,
    STRING,
    STRING_LIST,
    PATH,
    DATASET,
    DATASET_LIST,
    KEY_VALUE_MAP,
    ENUM,
    /** Raw arguments appended verbatim at the end of the command. */
    RAW_ARGS
}
