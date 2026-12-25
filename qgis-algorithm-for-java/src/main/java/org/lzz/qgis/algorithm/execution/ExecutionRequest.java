package org.lzz.qgis.algorithm.execution;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Request for executing one algorithm on an explicitly chosen runtime.
 */
public final class ExecutionRequest {

    private final String algorithmId;
    private final String runtimeId;
    private final Map<String, Object> parameters;

    public ExecutionRequest(String algorithmId, String runtimeId, Map<String, Object> parameters) {
        if (algorithmId == null || algorithmId.isBlank()) {
            throw new IllegalArgumentException("algorithmId must not be blank");
        }
        if (runtimeId == null || runtimeId.isBlank()) {
            throw new IllegalArgumentException("runtimeId must not be blank");
        }
        this.algorithmId = algorithmId;
        this.runtimeId = runtimeId;
        this.parameters = parameters == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    public String algorithmId() {
        return algorithmId;
    }

    public String runtimeId() {
        return runtimeId;
    }

    public Map<String, Object> parameters() {
        return parameters;
    }
}
