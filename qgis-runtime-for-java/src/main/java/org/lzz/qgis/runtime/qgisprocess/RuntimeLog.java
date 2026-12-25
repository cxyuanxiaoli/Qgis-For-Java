package org.lzz.qgis.runtime.qgisprocess;

import java.util.Objects;

/** Optional INFO logger for qgis_process runtime status events; disabled by default. */
final class RuntimeLog {

    private static final System.Logger LOGGER = System.getLogger("org.lzz.qgis.runtime.qgisprocess");

    private final boolean enabled;
    private final String tag;

    RuntimeLog(boolean enabled, String tag) {
        this.enabled = enabled;
        this.tag = tag == null || tag.isBlank() ? "qgisprocess" : tag;
    }

    void info(String message) {
        if (enabled) {
            LOGGER.log(System.Logger.Level.INFO, "[" + tag + "] " + Objects.requireNonNull(message));
        }
    }
}
