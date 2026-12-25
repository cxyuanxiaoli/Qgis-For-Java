package org.lzz.qgis.algorithm.descriptor;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** QGIS Processing parameter types observed in QGIS 3.44. */
public enum StandardParameterType implements ParameterType {

    AGGREGATES("aggregates", ParameterCategory.COMPOSITE),
    ALIGNRASTERLAYERS("alignrasterlayers", ParameterCategory.COMPOSITE),
    ANNOTATION("annotation", ParameterCategory.LAYER),
    AREA("area", ParameterCategory.NUMERIC),
    ATTRIBUTE("attribute", ParameterCategory.FIELD),
    AUTHCFG("authcfg", ParameterCategory.RESOURCE),
    BAND("band", ParameterCategory.FIELD),
    BOOLEAN("boolean", ParameterCategory.BOOLEAN),
    COLOR("color", ParameterCategory.COMPOSITE),
    COORDINATEOPERATION("coordinateoperation", ParameterCategory.RESOURCE),
    CRS("crs", ParameterCategory.RESOURCE),
    DATABASESCHEMA("databaseschema", ParameterCategory.DATABASE),
    DATABASETABLE("databasetable", ParameterCategory.DATABASE),
    DATETIME("datetime", ParameterCategory.STRING),
    DISTANCE("distance", ParameterCategory.NUMERIC),
    DURATION("duration", ParameterCategory.NUMERIC),
    DXFLAYERS("dxflayers", ParameterCategory.COMPOSITE),
    ENUM("enum", ParameterCategory.ENUM),
    EXECUTE_SQL("execute_sql", ParameterCategory.STRING),
    EXPRESSION("expression", ParameterCategory.STRING),
    EXTENT("extent", ParameterCategory.SPATIAL_GEOMETRY),
    FIELD("field", ParameterCategory.FIELD),
    FIELDS_MAPPING("fields_mapping", ParameterCategory.COMPOSITE),
    FILE("file", ParameterCategory.FILE_PATH),
    FILE_DESTINATION("fileDestination", ParameterCategory.DESTINATION),
    FOLDER_DESTINATION("folderDestination", ParameterCategory.DESTINATION),
    GEOMETRY("geometry", ParameterCategory.SPATIAL_GEOMETRY),
    IDW_INTERPOLATION_DATA("idw_interpolation_data", ParameterCategory.COMPOSITE),
    LAYER("layer", ParameterCategory.LAYER),
    LAYOUT("layout", ParameterCategory.RESOURCE),
    LAYOUTITEM("layoutitem", ParameterCategory.RESOURCE),
    MAPTHEME("maptheme", ParameterCategory.RESOURCE),
    MATRIX("matrix", ParameterCategory.COMPOSITE),
    MESH("mesh", ParameterCategory.LAYER),
    MESHDATASETGROUPS("meshdatasetgroups", ParameterCategory.COMPOSITE),
    MESHDATASETTIME("meshdatasettime", ParameterCategory.COMPOSITE),
    MULTILAYER("multilayer", ParameterCategory.MULTI_LAYER),
    NUMBER("number", ParameterCategory.NUMERIC),
    POINT("point", ParameterCategory.SPATIAL_GEOMETRY),
    POINTCLOUD("pointcloud", ParameterCategory.LAYER),
    POINT_CLOUD_DESTINATION("pointCloudDestination", ParameterCategory.DESTINATION),
    PROVIDERCONNECTION("providerconnection", ParameterCategory.DATABASE),
    RANGE("range", ParameterCategory.COMPOSITE),
    RASTER("raster", ParameterCategory.RASTER_SOURCE),
    RASTER_CALC_EXPRESSION("raster_calc_expression", ParameterCategory.STRING),
    RASTER_DESTINATION("rasterDestination", ParameterCategory.DESTINATION),
    RELIEF_COLORS("relief_colors", ParameterCategory.COMPOSITE),
    SCALE("scale", ParameterCategory.NUMERIC),
    SINK("sink", ParameterCategory.DESTINATION),
    SOURCE("source", ParameterCategory.VECTOR_SOURCE),
    STRING("string", ParameterCategory.STRING),
    TININPUTLAYERS("tininputlayers", ParameterCategory.COMPOSITE),
    VECTOR("vector", ParameterCategory.VECTOR_SOURCE),
    VECTOR_DESTINATION("vectorDestination", ParameterCategory.DESTINATION),
    VECTOR_TILE_DESTINATION("vectorTileDestination", ParameterCategory.DESTINATION),
    VECTORTILEWRITERLAYERS("vectortilewriterlayers", ParameterCategory.COMPOSITE),
    VOLUME("volume", ParameterCategory.NUMERIC);

    private static final Map<String, StandardParameterType> BY_ID = new HashMap<>();

    static {
        for (StandardParameterType type : values()) {
            BY_ID.put(type.id, type);
        }
    }

    private final String id;
    private final ParameterCategory category;

    StandardParameterType(String id, ParameterCategory category) {
        this.id = id;
        this.category = category;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public ParameterCategory category() {
        return category;
    }

    public static Optional<StandardParameterType> find(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(BY_ID.get(id));
    }
}
