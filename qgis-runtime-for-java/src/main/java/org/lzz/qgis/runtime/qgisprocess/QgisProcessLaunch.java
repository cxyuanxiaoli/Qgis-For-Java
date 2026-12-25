package org.lzz.qgis.runtime.qgisprocess;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Resolved qgis_process executable and launch environment. */
record QgisProcessLaunch(Path executable, Map<String, String> environment) {

    public QgisProcessLaunch {
        Objects.requireNonNull(executable, "executable");
        environment = environment == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(environment));
    }

    static QgisProcessLaunch of(Path executable) {
        return new QgisProcessLaunch(executable, Map.of());
    }
}
