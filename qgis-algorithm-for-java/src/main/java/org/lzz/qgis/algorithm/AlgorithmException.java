package org.lzz.qgis.algorithm;

/**
 * Algorithm level failure: unknown algorithm, unavailable profile or invalid parameters.
 */
public class AlgorithmException extends RuntimeException {

    public AlgorithmException(String message) {
        super(message);
    }

    public AlgorithmException(String message, Throwable cause) {
        super(message, cause);
    }
}
