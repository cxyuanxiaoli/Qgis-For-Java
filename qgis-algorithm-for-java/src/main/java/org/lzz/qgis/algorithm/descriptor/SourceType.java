package org.lzz.qgis.algorithm.descriptor;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** QGIS source/layer type codes (QgsProcessing.SourceType). */
public enum SourceType {

    VECTOR_POINT(0, "TypeVectorPoint"),
    VECTOR_LINE(1, "TypeVectorLine"),
    VECTOR_POLYGON(2, "TypeVectorPolygon"),
    RASTER(3, "TypeRaster"),
    FILE(4, "TypeFile"),
    VECTOR_ANY_GEOMETRY(-1, "TypeVectorAnyGeometry"),
    VECTOR(5, "TypeVector"),
    MESH(6, "TypeMesh"),
    PLUGIN(7, "TypePlugin"),
    POINT_CLOUD(8, "TypePointCloud"),
    ANNOTATION(9, "TypeAnnotation"),
    VECTOR_TILE(10, "TypeVectorTile"),
    MAP_LAYER(-2, "TypeMapLayer");

    private static final Map<Integer, SourceType> BY_CODE = new HashMap<>();

    static {
        for (SourceType type : values()) {
            BY_CODE.put(type.code, type);
        }
    }

    private final int code;
    private final String qgisName;

    SourceType(int code, String qgisName) {
        this.code = code;
        this.qgisName = qgisName;
    }

    public int code() {
        return code;
    }

    public String qgisName() {
        return qgisName;
    }

    public static Optional<SourceType> fromCode(int code) {
        return Optional.ofNullable(BY_CODE.get(code));
    }

    public static Optional<SourceType> fromCode(Integer code) {
        return code == null ? Optional.empty() : fromCode(code.intValue());
    }
}
