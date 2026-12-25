package org.lzz.qgis.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Writes small cross-platform stub executables used instead of a real qgis_process installation.
 */
public final class StubScripts {

    private StubScripts() {
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    public static Path write(Path dir, String name, String windowsBody, String unixBody) throws IOException {
        boolean windows = isWindows();
        Path script = dir.resolve(windows ? name + ".bat" : name + ".sh");
        String body = windows
                ? windowsBody.replace("\r\n", "\n").replace("\n", "\r\n")
                : unixBody.replace("\r\n", "\n");
        Files.writeString(script, body, StandardCharsets.UTF_8);
        if (!windows) {
            if (!script.toFile().setExecutable(true)) {
                throw new IOException("could not mark stub executable: " + script);
            }
        }
        return script;
    }

    /** Stub that echoes a fixed JSON document on stdout. */
    static Path echoing(Path dir, String name, String json) throws IOException {
        return write(dir, name,
                "@echo off\necho " + json + "\n",
                "#!/bin/sh\necho '" + json + "'\n");
    }

    /** Stub that records its arguments to {@code argsLog} and echoes a fixed JSON document. */
    static Path loggingAndEchoing(Path dir, String name, Path argsLog, String json) throws IOException {
        String log = argsLog.toAbsolutePath().toString();
        return write(dir, name,
                "@echo off\necho %* > \"" + log + "\"\necho " + json + "\n",
                "#!/bin/sh\necho \"$@\" > '" + log + "'\necho '" + json + "'\n");
    }

    /** Stub that records its arguments, captures stdin and echoes a fixed JSON document. */
    static Path executing(Path dir, String name, Path argsLog, Path stdinLog, String json) throws IOException {
        String log = argsLog.toAbsolutePath().toString();
        String stdin = stdinLog.toAbsolutePath().toString();
        return write(dir, name,
                "@echo off\necho %* > \"" + log + "\"\nmore > \"" + stdin + "\"\necho " + json + "\n",
                "#!/bin/sh\necho \"$@\" > '" + log + "'\ncat > '" + stdin + "'\necho '" + json + "'\n");
    }

    /** Stub that exits with a non-zero code and writes an error to stderr. */
    static Path failing(Path dir, String name, String errorMessage) throws IOException {
        return write(dir, name,
                "@echo off\necho " + errorMessage + " 1>&2\nexit /b 1\n",
                "#!/bin/sh\necho '" + errorMessage + "' 1>&2\nexit 1\n");
    }

    /** Stub that sleeps for roughly five seconds before echoing JSON, used for timeout tests. */
    static Path slow(Path dir, String name, String json) throws IOException {
        return write(dir, name,
                "@echo off\nping -n 6 127.0.0.1 > nul\necho " + json + "\n",
                "#!/bin/sh\nsleep 5\necho '" + json + "'\n");
    }
}
