package org.lzz.qgis.runtime.qgisprocess;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QgisProcessProfileTest {

    @Test
    void builderValidatesIdentityArgsAndLimits() {
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder(null).build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("Bad Id").build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("a".repeat(40)).build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("x").args("--no-python", (String) null).build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("x").args("  ").build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("x").poolSize(0).build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("x").timeout(Duration.ZERO).build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("x").timeout(Duration.ofSeconds(-1)).build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("x").timeout(Duration.ofNanos(1)).build());
        assertThrows(IllegalArgumentException.class, () -> QgisProcessProfile.builder("x").timeout(null).build());
    }

    @Test
    void builderDefaultsAndAccessors() {
        QgisProcessProfile profile = QgisProcessProfile.builder("custom")
                .timeout(Duration.ofSeconds(5))
                .build();
        assertEquals("custom", profile.id());
        assertEquals("", profile.description());
        assertEquals(List.of(), profile.args());
        assertEquals(QgisProcessProfile.PluginsMode.ALL, profile.plugins());
        assertTrue(profile.python());
        assertEquals(2, profile.poolSize());
        assertEquals(Duration.ofSeconds(5), profile.timeout());
        assertTrue(profile.toString().contains("custom"));

        QgisProcessProfile customized = QgisProcessProfile.builder("customized")
                .description("desc")
                .args(List.of("--verbose"))
                .plugins(QgisProcessProfile.PluginsMode.NONE)
                .python(false)
                .poolSize(3)
                .timeout(Duration.ofSeconds(9))
                .build();
        assertEquals("desc", customized.description());
        assertEquals(List.of("--verbose"), customized.args());
        assertEquals(QgisProcessProfile.PluginsMode.NONE, customized.plugins());
        assertFalse(customized.python());
        assertEquals(3, customized.poolSize());
        assertEquals(Duration.ofSeconds(9), customized.timeout());
    }

    @Test
    void presetBuildersProvideExpectedDefaultsAndRemainCustomizable() {
        QgisProcessProfile full = QgisProcessProfile.fullBuilder().build();
        assertEquals("full", full.id());
        assertTrue(full.python());
        assertEquals(QgisProcessProfile.PluginsMode.ALL, full.plugins());
        assertEquals(2, full.poolSize());
        assertEquals(Duration.ofSeconds(120), full.timeout());

        QgisProcessProfile noPython = QgisProcessProfile.noPythonBuilder().build();
        assertEquals("no-python", noPython.id());
        assertFalse(noPython.python());
        assertEquals(QgisProcessProfile.PluginsMode.ALL, noPython.plugins());
        assertEquals(4, noPython.poolSize());
        assertEquals(Duration.ofSeconds(60), noPython.timeout());

        QgisProcessProfile skipPlugins = QgisProcessProfile.skipPluginsBuilder().build();
        assertEquals("skip-plugins", skipPlugins.id());
        assertTrue(skipPlugins.python());
        assertEquals(QgisProcessProfile.PluginsMode.NONE, skipPlugins.plugins());

        QgisProcessProfile nativeFast = QgisProcessProfile.nativeFastBuilder().build();
        assertEquals("native-fast", nativeFast.id());
        assertFalse(nativeFast.python());
        assertEquals(QgisProcessProfile.PluginsMode.NONE, nativeFast.plugins());
        assertEquals(6, nativeFast.poolSize());
        assertEquals(Duration.ofSeconds(30), nativeFast.timeout());

        QgisProcessProfile customPreset = QgisProcessProfile.nativeFastBuilder()
                .description("custom")
                .poolSize(9)
                .timeout(Duration.ofSeconds(45))
                .args("--verbose")
                .build();
        assertEquals("native-fast", customPreset.id());
        assertEquals(9, customPreset.poolSize());
        assertEquals(Duration.ofSeconds(45), customPreset.timeout());
        assertFalse(customPreset.python());
        assertEquals(QgisProcessProfile.PluginsMode.NONE, customPreset.plugins());
        assertEquals(List.of("--verbose"), customPreset.args());
    }
}
