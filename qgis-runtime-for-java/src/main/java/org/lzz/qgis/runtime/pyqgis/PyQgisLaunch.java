package org.lzz.qgis.runtime.pyqgis;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Resolved Python executable and environment for the worker backend. */
record PyQgisLaunch(Path python, Map<String, String> environment) {

    PyQgisLaunch {
        Objects.requireNonNull(python, "python");
        environment = environment == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(environment));
    }
}
