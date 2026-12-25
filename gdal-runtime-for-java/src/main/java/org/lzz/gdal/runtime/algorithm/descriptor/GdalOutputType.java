package org.lzz.gdal.runtime.algorithm.descriptor;

/** Declared output kind of a GDAL command. */
public enum GdalOutputType {
    NONE,
    JSON,
    TEXT,
    RASTER_DATASET,
    VECTOR_DATASET,
    MULTIDIM_DATASET,
    DIRECTORY
}
