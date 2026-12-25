package org.lzz.qgis.runtime.pyqgis;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PyQgisProfileTest {

    @Test
    void profileValidatesIdentityAndLimits() {
        assertThrows(IllegalArgumentException.class, () -> new PyQgisProfile(null, "", 1, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new PyQgisProfile("Bad Id", "", 1, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new PyQgisProfile("p", "", 0, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new PyQgisProfile("p", "", 1, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new PyQgisProfile("p", "", 1, Duration.ofSeconds(-1)));
        assertThrows(IllegalArgumentException.class, () -> new PyQgisProfile("p", "", 1, Duration.ofNanos(1)));
        assertThrows(IllegalArgumentException.class, () -> new PyQgisProfile("p", "", 1, null));

        PyQgisProfile profile = new PyQgisProfile("p", null, 3, Duration.ofSeconds(5));
        assertEquals("", profile.description());
        assertEquals(3, profile.poolSize());
        assertEquals(Duration.ofSeconds(5), profile.timeout());

        PyQgisProfile shortProfile = PyQgisProfile.of("short");
        assertEquals("short", shortProfile.id());
        assertEquals("", shortProfile.description());
        assertEquals(2, shortProfile.poolSize());
        assertEquals(Duration.ofSeconds(120), shortProfile.timeout());
    }

    @Test
    void builderMatchesDefaultsAndAppliesOverrides() {
        PyQgisProfile defaults = PyQgisProfile.builder("w").build();
        assertEquals(PyQgisProfile.of("w"), defaults);
        assertEquals("", defaults.description());
        assertEquals(2, defaults.poolSize());
        assertEquals(Duration.ofSeconds(120), defaults.timeout());

        PyQgisProfile customized = PyQgisProfile.builder("worker-1")
                .description("pool worker")
                .poolSize(4)
                .timeout(Duration.ofSeconds(30))
                .build();
        assertEquals("worker-1", customized.id());
        assertEquals("pool worker", customized.description());
        assertEquals(4, customized.poolSize());
        assertEquals(Duration.ofSeconds(30), customized.timeout());
        assertEquals("", PyQgisProfile.builder("w").description(null).build().description());

        assertThrows(IllegalArgumentException.class, () -> PyQgisProfile.builder(null).build());
        assertThrows(IllegalArgumentException.class, () -> PyQgisProfile.builder("Bad Id").build());
        assertThrows(IllegalArgumentException.class, () -> PyQgisProfile.builder("w").poolSize(0).build());
        assertThrows(IllegalArgumentException.class, () -> PyQgisProfile.builder("w").timeout(null).build());
        assertThrows(IllegalArgumentException.class,
                () -> PyQgisProfile.builder("w").timeout(Duration.ofNanos(1)).build());
    }

    @Test
    void propertiesValidateStartupTimeoutAndSynthesizeDefaultProfile() {
        PyQgisRuntimeProperties defaults = PyQgisRuntimeProperties.defaults();
        assertNull(defaults.python());
        assertEquals(Duration.ofSeconds(60), defaults.startupTimeout());
        assertEquals("default", defaults.profile().id());
        assertEquals(2, defaults.profile().poolSize());

        PyQgisProfile profile = PyQgisProfile.of("one");
        PyQgisRuntimeProperties properties = PyQgisRuntimeProperties.builder()
                .profile(profile)
                .startupTimeout(Duration.ofSeconds(15))
                .python(java.nio.file.Path.of("python"))
                .build();
        assertEquals(profile, properties.profile());
        assertEquals(Duration.ofSeconds(15), properties.startupTimeout());
        assertEquals(java.nio.file.Path.of("python"), properties.python());

        assertThrows(IllegalArgumentException.class, () -> PyQgisRuntimeProperties.builder().profile(null));
        assertThrows(IllegalArgumentException.class,
                () -> PyQgisRuntimeProperties.builder().startupTimeout(Duration.ZERO).build());
        assertThrows(IllegalArgumentException.class,
                () -> PyQgisRuntimeProperties.builder().startupTimeout(Duration.ofSeconds(-1)).build());
        assertThrows(IllegalArgumentException.class,
                () -> PyQgisRuntimeProperties.builder().startupTimeout(Duration.ofNanos(1)).build());
        assertThrows(IllegalArgumentException.class,
                () -> PyQgisRuntimeProperties.builder().startupTimeout(null).build());
    }

    @Test
    void runtimePropertiesExposeQueueAndCloseOptions() {
        PyQgisRuntimeProperties defaults = PyQgisRuntimeProperties.defaults();
        assertTrue(defaults.environmentBlocklist().contains("*_TOKEN"));
        assertNull(defaults.queueTimeout());
        assertNull(defaults.closeGrace());

        PyQgisRuntimeProperties custom = PyQgisRuntimeProperties.builder()
                .profile(PyQgisProfile.of("p"))
                .environmentBlocklist(Set.of("ONLY"))
                .queueTimeout(Duration.ofMillis(250))
                .closeGrace(Duration.ofSeconds(3))
                .build();
        assertEquals(Set.of("ONLY"), custom.environmentBlocklist());
        assertEquals(Duration.ofMillis(250), custom.queueTimeout());
        assertEquals(Duration.ofSeconds(3), custom.closeGrace());
        assertThrows(IllegalArgumentException.class,
                () -> PyQgisRuntimeProperties.builder().closeGrace(Duration.ZERO).build());
    }
}
