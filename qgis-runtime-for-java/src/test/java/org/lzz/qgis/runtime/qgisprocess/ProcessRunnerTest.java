package org.lzz.qgis.runtime.qgisprocess;

import org.lzz.qgis.runtime.StubScripts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessRunnerTest {

    @TempDir
    Path tempDir;

    @Test
    void writesStdinAndCapturesStdoutAndStderr() throws IOException {
        Path stdinLog = tempDir.resolve("stdin.txt");
        String log = stdinLog.toAbsolutePath().toString();
        Path stub = StubScripts.write(tempDir, "runner-io",
                "@echo off\nmore > \"" + log + "\"\necho hello-out\necho hello-err 1>&2\n",
                "#!/bin/sh\ncat > '" + log + "'\necho hello-out\necho hello-err 1>&2\n");
        ProcessRunner runner = new ProcessRunner();

        ProcessOutcome outcome = runner.run(List.of(stub.toString()), "hello-in", Duration.ofSeconds(10));

        assertTrue(outcome.succeeded());
        assertEquals(0, outcome.exitCode());
        assertFalse(outcome.timedOut());
        assertTrue(outcome.stdout().contains("hello-out"), outcome.stdout());
        assertTrue(outcome.stderr().contains("hello-err"), outcome.stderr());
        assertTrue(outcome.durationMs() >= 0);
        assertTrue(Files.readString(stdinLog, StandardCharsets.UTF_8).contains("hello-in"));
    }

    @Test
    void nonzeroExitIsReportedWithoutThrowing() throws IOException {
        Path stub = StubScripts.write(tempDir, "runner-fail",
                "@echo off\necho bad 1>&2\nexit /b 7\n",
                "#!/bin/sh\necho 'bad' 1>&2\nexit 7\n");
        ProcessRunner runner = new ProcessRunner();

        ProcessOutcome outcome = runner.run(List.of(stub.toString()), null, Duration.ofSeconds(10));

        assertFalse(outcome.succeeded());
        assertEquals(7, outcome.exitCode());
        assertFalse(outcome.timedOut());
        assertTrue(outcome.stderr().contains("bad"));
    }

    @Test
    void timeoutTerminatesProcessAndReportsTimedOut() throws IOException {
        Path stub = StubScripts.write(tempDir, "runner-slow",
                "@echo off\nping -n 6 127.0.0.1 > nul\necho late\n",
                "#!/bin/sh\nsleep 5\necho 'late'\n");
        ProcessRunner runner = new ProcessRunner();
        long started = System.nanoTime();

        ProcessOutcome outcome = runner.run(List.of(stub.toString()), null, Duration.ofMillis(300));
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        assertTrue(outcome.timedOut());
        assertFalse(outcome.succeeded());
        assertEquals(-1, outcome.exitCode());
        assertTrue(elapsedMs < 5000, "timeout cleanup took too long: " + elapsedMs + " ms");
    }

    @Test
    void decodesValidUtf8AndFallsBackForNonUtf8Output() {
        String chinese = "中文输出";
        assertEquals(chinese, ProcessRunner.decodeOutput(chinese.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        byte[] gbk = new byte[]{(byte) 0xD6, (byte) 0xD0, (byte) 0xCE, (byte) 0xC4};
        String nativeName = System.getProperty("native.encoding");
        if (nativeName != null && !nativeName.isBlank() && !"UTF-8".equalsIgnoreCase(nativeName)) {
            assertEquals("中文", ProcessRunner.decodeOutput(gbk));
        } else {
            assertTrue(ProcessRunner.decodeOutput(gbk).length() > 0);
        }
        assertTrue(ProcessRunner.decodeOutput(new byte[0]).isEmpty());
    }
}
