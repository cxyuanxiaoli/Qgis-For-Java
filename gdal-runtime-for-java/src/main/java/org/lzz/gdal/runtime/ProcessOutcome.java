package org.lzz.gdal.runtime;

/** Result of one short-lived process. */
record ProcessOutcome(
        int exitCode,
        String stdout,
        String stderr,
        boolean timedOut,
        long durationMs) {

    boolean succeeded() {
        return !timedOut && exitCode == 0;
    }
}
