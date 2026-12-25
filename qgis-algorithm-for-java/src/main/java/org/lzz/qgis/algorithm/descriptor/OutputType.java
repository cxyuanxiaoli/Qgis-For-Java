package org.lzz.qgis.algorithm.descriptor;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Output types reported by qgis_process help --json / PyQGIS output definitions.
 */
public enum OutputType {

    OUTPUT_VECTOR("outputVector"),
    OUTPUT_RASTER("outputRaster"),
    OUTPUT_STRING("outputString"),
    OUTPUT_NUMBER("outputNumber"),
    OUTPUT_BOOLEAN("outputBoolean"),
    OUTPUT_FILE("outputFile"),
    OUTPUT_FOLDER("outputFolder"),
    OUTPUT_HTML("outputHtml"),
    OUTPUT_LAYER("outputLayer"),
    OUTPUT_MULTILAYER("outputMultilayer"),
    OUTPUT_VARIANT("outputVariant"),
    OUTPUT_VECTOR_TILE("outputVectorTile"),
    OUTPUT_POINT_CLOUD("outputPointCloud");

    private static final Map<String, OutputType> BY_ID = new HashMap<>();

    static {
        for (OutputType type : values()) {
            BY_ID.put(type.id, type);
        }
    }

    private final String id;

    OutputType(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static Optional<OutputType> find(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(BY_ID.get(id));
    }
}
