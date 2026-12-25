package org.lzz.gdal.runtime;

/** Outcome of one GDAL invocation; failures and timeouts are returned, not thrown. */
public record GdalCmdResult(
        String tool,
        int exitCode,
        String stdout,
        String stderr,
        boolean timedOut,
        long durationMs) {

    public GdalCmdResult {
        tool = tool == null ? "" : tool;
        stdout = stdout == null ? "" : stdout;
        stderr = stderr == null ? "" : stderr;
    }

    public boolean success() {
        return !timedOut && exitCode == 0;
    }
}
