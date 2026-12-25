package org.lzz.gdal.runtime;

import java.util.Objects;

/** Optional INFO logger for GDAL runtime status events; disabled by default. */
final class RuntimeLog {

    private static final System.Logger LOGGER = System.getLogger("org.lzz.gdal.runtime");

    private final boolean enabled;
    private final String tag;

    RuntimeLog(boolean enabled, String tag) {
        this.enabled = enabled;
        this.tag = tag == null || tag.isBlank() ? "gdal" : tag;
    }

    void info(String message) {
        if (enabled) {
            LOGGER.log(System.Logger.Level.INFO, "[" + tag + "] " + Objects.requireNonNull(message));
        }
    }
}
