package org.lzz.qgis.runtime.api;

import org.lzz.qgis.runtime.raw.RawExecutionResult;
/** Runtime infrastructure or protocol failure; algorithm failures are returned as {@link RawExecutionResult}. */
public class ExecutionException extends RuntimeException {

    public ExecutionException(String message) {
        super(message);
    }

    public ExecutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
