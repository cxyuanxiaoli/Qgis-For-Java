package org.lzz.qgis.runtime.raw;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Outcome of one algorithm run; failures are returned with {@code success=false}, infrastructure errors are thrown. */
public record RawExecutionResult(
        String profileId,
        String algorithmId,
        boolean success,
        int exitCode,
        boolean timedOut,
        Map<String, Object> outputs,
        String stdout,
        String stderr,
        long durationMs,
        String errorMessage) {

    public RawExecutionResult {
        outputs = outputs == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
    }
}
