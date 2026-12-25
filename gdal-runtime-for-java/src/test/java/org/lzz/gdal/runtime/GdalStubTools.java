package org.lzz.gdal.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Cross-platform stub GDAL command line tools for runtime tests (Windows .bat, Unix executable shell
 * scripts named exactly like the tool).
 */
final class GdalStubTools {

    private GdalStubTools() {
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    static Path write(Path dir, String tool, String windowsBody, String unixBody) throws IOException {
        boolean windows = isWindows();
        Path script = windows ? dir.resolve(tool + ".bat") : dir.resolve(tool);
        String body = windows
                ? windowsBody.replace("\r\n", "\n").replace("\n", "\r\n")
                : unixBody.replace("\r\n", "\n");
        Files.writeString(script, body, StandardCharsets.UTF_8);
        if (!windows && !script.toFile().setExecutable(true)) {
            throw new IOException("could not mark stub executable: " + script);
        }
        return script;
    }

    static Path loggingArgs(Path dir, String tool, Path argsLog, String stdout) throws IOException {
        String log = argsLog.toAbsolutePath().toString();
        return write(dir, tool,
                "@echo off\necho %* > \"" + log + "\"\necho " + stdout + "\n",
                "#!/bin/sh\nprintf '%s\\n' \"$*\" > '" + log + "'\necho '" + stdout + "'\n");
    }

    static Path failing(Path dir, String tool, int exitCode, String message) throws IOException {
        return write(dir, tool,
                "@echo off\necho " + message + " 1>&2\nexit /b " + exitCode + "\n",
                "#!/bin/sh\necho '" + message + "' 1>&2\nexit " + exitCode + "\n");
    }

    static Path slow(Path dir, String tool, String stdout) throws IOException {
        return write(dir, tool,
                "@echo off\nping -n 6 127.0.0.1 > nul\necho " + stdout + "\n",
                "#!/bin/sh\nsleep 5\necho '" + stdout + "'\n");
    }

    /** Creates a plain file pretending to be gdalinfo so discovery logic can be tested without running it. */
    static Path fakeGdalInfo(Path dir) throws IOException {
        Files.createDirectories(dir);
        Path exe = dir.resolve(isWindows() ? "gdalinfo.exe" : "gdalinfo");
        Files.writeString(exe, "stub", StandardCharsets.UTF_8);
        if (!isWindows() && !exe.toFile().setExecutable(true)) {
            throw new IOException("could not mark fake gdalinfo executable: " + exe);
        }
        return exe;
    }
}
