package org.lzz.qgis.algorithm;

import org.lzz.qgis.algorithm.descriptor.OutputType;
import org.lzz.qgis.algorithm.descriptor.ParameterType;
import org.lzz.qgis.algorithm.descriptor.SourceType;
import org.lzz.qgis.algorithm.descriptor.StandardParameterType;
import org.lzz.qgis.algorithm.descriptor.UnknownParameterType;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParameterModelTest {

    @Test
    void standardParameterTypesCoverAllKnownQgisIds() {
        assertEquals(57, StandardParameterType.values().length);
        Set<String> ids = new HashSet<>();
        for (StandardParameterType type : StandardParameterType.values()) {
            assertTrue(ids.add(type.id()), "duplicate parameter type id: " + type.id());
            assertEquals(type, ParameterType.fromId(type.id()));
            org.junit.jupiter.api.Assertions.assertNotNull(type.category());
        }
    }

    @Test
    void unknownParameterTypesAreWrappedInsteadOfFailing() {
        ParameterType unknown = ParameterType.fromId("plugin_custom_type");
        UnknownParameterType custom = assertInstanceOf(UnknownParameterType.class, unknown);
        assertEquals("plugin_custom_type", custom.id());
        assertEquals("plugin_custom_type", custom.id());

        UnknownParameterType empty = assertInstanceOf(UnknownParameterType.class, ParameterType.fromId(null));
        assertEquals("", empty.id());
    }

    @Test
    void sourceTypesExposeQgisCodes() {
        assertEquals(13, SourceType.values().length);
        assertEquals(SourceType.VECTOR_POINT, SourceType.fromCode(0).orElseThrow());
        assertEquals(SourceType.VECTOR_LINE, SourceType.fromCode(1).orElseThrow());
        assertEquals(SourceType.VECTOR_POLYGON, SourceType.fromCode(2).orElseThrow());
        assertEquals(SourceType.RASTER, SourceType.fromCode(3).orElseThrow());
        assertEquals(SourceType.VECTOR, SourceType.fromCode(5).orElseThrow());
        assertEquals(SourceType.POINT_CLOUD, SourceType.fromCode(8).orElseThrow());
        assertEquals(SourceType.VECTOR_TILE, SourceType.fromCode(10).orElseThrow());
        assertEquals(SourceType.VECTOR_ANY_GEOMETRY, SourceType.fromCode(-1).orElseThrow());
        assertEquals(SourceType.MAP_LAYER, SourceType.fromCode(-2).orElseThrow());
        assertTrue(SourceType.fromCode(99).isEmpty());
    }

    @Test
    void outputTypesExposeAllObservedQgisOutputIds() {
        assertEquals(13, OutputType.values().length);
        for (OutputType type : OutputType.values()) {
            assertEquals(type, OutputType.find(type.id()).orElseThrow());
            assertTrue(type.id().startsWith("output"));
        }
        assertTrue(OutputType.find("futureOutput").isEmpty());
    }
}
