package org.lzz.qgis.algorithm.execution;

import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.algorithm.descriptor.OutputDescriptor;
import org.lzz.qgis.algorithm.descriptor.OutputValue;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Domain execution result, including the raw runtime result. */
public final class ExecutionResult {

    private final boolean success;
    private final Map<String, Object> outputs;
    private final Map<String, OutputValue> typedOutputs;
    private final RawExecutionResult raw;
    private final String runtimeId;
    private final String errorMessage;
    private final long durationMs;

    public ExecutionResult(
            boolean success,
            Map<String, Object> outputs,
            RawExecutionResult raw,
            String runtimeId,
            String errorMessage,
            long durationMs,
            List<OutputDescriptor> declaredOutputs) {
        this.success = success;
        this.outputs = outputs == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
        Map<String, OutputDescriptor> declared = new LinkedHashMap<>();
        if (declaredOutputs != null) {
            for (OutputDescriptor descriptor : declaredOutputs) {
                if (descriptor != null) {
                    declared.put(descriptor.name(), descriptor);
                }
            }
        }
        Map<String, OutputValue> typed = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : this.outputs.entrySet()) {
            OutputDescriptor descriptor = declared.get(entry.getKey());
            typed.put(entry.getKey(), OutputValue.from(
                    descriptor == null ? null : descriptor.outputType(), entry.getValue()));
        }
        this.typedOutputs = Collections.unmodifiableMap(typed);
        this.raw = raw;
        this.runtimeId = runtimeId;
        this.errorMessage = errorMessage;
        this.durationMs = durationMs;
    }

    public boolean success() {
        return success;
    }

    public Map<String, Object> outputs() {
        return outputs;
    }

    /** Typed outputs keyed by output name. */
    public Map<String, OutputValue> typedOutputs() {
        return typedOutputs;
    }

    public RawExecutionResult raw() {
        return raw;
    }

    /** Runtime id used for the execution (the service registration key). */
    public String runtimeId() {
        return runtimeId;
    }

    public String errorMessage() {
        return errorMessage;
    }

    public long durationMs() {
        return durationMs;
    }
}
