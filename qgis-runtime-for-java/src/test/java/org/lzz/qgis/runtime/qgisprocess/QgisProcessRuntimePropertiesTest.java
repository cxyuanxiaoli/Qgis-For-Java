package org.lzz.qgis.runtime.qgisprocess;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QgisProcessRuntimePropertiesTest {

    @Test
    void defaultsSynthesizeSingleDefaultProfile() {
        QgisProcessRuntimeProperties properties = QgisProcessRuntimeProperties.defaults();
        assertEquals("default", properties.profile().id());
        assertEquals(2, properties.profile().poolSize());
        assertTrue(properties.autoFallback());
        assertNull(properties.qgisProcess());
    }

    @Test
    void builderAcceptsSingleProfileOnly() {
        QgisProcessProfile p1 = QgisProcessProfile.builder("one").build();
        QgisProcessRuntimeProperties properties = QgisProcessRuntimeProperties.builder()
                .profile(p1)
                .autoFallback(false)
                .build();
        assertEquals(p1, properties.profile());
        assertFalse(properties.autoFallback());

        assertThrows(IllegalArgumentException.class,
                () -> QgisProcessRuntimeProperties.builder().profile(null));
    }

    @Test
    void runtimePropertiesExposeSecurityAndConcurrencyDefaults() {
        QgisProcessRuntimeProperties defaults = QgisProcessRuntimeProperties.defaults();
        assertTrue(defaults.environmentBlocklist().contains("*_TOKEN"));
        assertTrue(defaults.environmentBlocklist().contains("*_PASSWORD"));
        assertNull(defaults.queueTimeout());
        assertNull(defaults.closeGrace());

        Duration queueTimeout = Duration.ofMillis(500);
        QgisProcessRuntimeProperties custom = QgisProcessRuntimeProperties.builder()
                .profile(QgisProcessProfile.builder("p").build())
                .environmentBlocklist(Set.of("ONLY_THIS"))
                .queueTimeout(queueTimeout)
                .closeGrace(Duration.ofSeconds(2))
                .build();
        assertEquals(Set.of("ONLY_THIS"), custom.environmentBlocklist());
        assertEquals(queueTimeout, custom.queueTimeout());
        assertEquals(Duration.ofSeconds(2), custom.closeGrace());
        assertThrows(IllegalArgumentException.class,
                () -> QgisProcessRuntimeProperties.builder().queueTimeout(Duration.ZERO).build());
        assertThrows(IllegalArgumentException.class,
                () -> QgisProcessRuntimeProperties.builder().closeGrace(Duration.ZERO).build());
    }
}
