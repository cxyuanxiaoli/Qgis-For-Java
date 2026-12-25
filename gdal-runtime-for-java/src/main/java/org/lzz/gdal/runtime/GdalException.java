package org.lzz.gdal.runtime;

/** Exception for GDAL runtime failures; messages use a {@code CODE: detail} prefix. */
public class GdalException extends RuntimeException {

    public GdalException(String message) {
        super(message);
    }

    public GdalException(String message, Throwable cause) {
        super(message, cause);
    }
}
