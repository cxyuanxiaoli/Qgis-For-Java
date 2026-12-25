package org.lzz.gdal.runtime;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Resolved GDAL tool directory, tool names and launch environment. */
record GdalLaunch(Path binDirectory, List<String> tools, Map<String, String> environment) {

    GdalLaunch {
        Objects.requireNonNull(binDirectory, "binDirectory");
        tools = tools == null ? List.of() : List.copyOf(tools);
        environment = environment == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(environment));
    }
}
