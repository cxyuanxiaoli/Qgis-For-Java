package org.lzz.qgis.algorithm.execution;

import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.algorithm.AlgorithmDetails;
import org.lzz.qgis.runtime.api.QgisRuntime;

import java.util.Map;
import java.util.Objects;

/**
 * Encodes parameters, calls the selected runtime and adapts the raw result into an {@link ExecutionResult}.
 */
public final class AlgorithmExecutor {

    private final QgisRuntime runtime;
    private final JsonParamCodec codec = new JsonParamCodec();

    public AlgorithmExecutor(QgisRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    public ExecutionResult execute(String runtimeId, AlgorithmDetails descriptor, Map<String, Object> parameters) {
        Map<String, Object> encoded = codec.encode(descriptor, parameters);
        long startNanos = System.nanoTime();
        RawExecutionResult raw = runtime.execute(descriptor.algorithmId(), encoded);
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
        return new ExecutionResult(raw.success(), raw.outputs(), raw, runtimeId, raw.errorMessage(),
                durationMs, descriptor.outputs());
    }
}
