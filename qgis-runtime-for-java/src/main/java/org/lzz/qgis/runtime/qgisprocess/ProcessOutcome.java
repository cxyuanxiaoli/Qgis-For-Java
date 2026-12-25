package org.lzz.qgis.runtime.qgisprocess;

/** Result of one qgis_process invocation. */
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
