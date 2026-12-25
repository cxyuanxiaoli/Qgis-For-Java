package org.lzz.qgis.runtime.pyqgis;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuntimeLoggingTest {

    @TempDir
    Path tempDir;

    @Test
    void loggingIsDisabledByDefaultAndEmitsStatusEventsWhenEnabled() throws Exception {
        assertFalse(PyQgisRuntimeProperties.defaults().logging());
        assertTrue(PyQgisRuntimeProperties.builder().logging(true).build().logging());

        Path launcher = fakePythonLauncher();
        CapturingHandler handler = attach();
        try {
            try (PyQgisRuntime runtime = new PyQgisRuntime(PyQgisRuntimeProperties.builder()
                    .python(launcher)
                    .profile(new PyQgisProfile("probe", "", 1, Duration.ofSeconds(10)))
                    .build())) {
                runtime.listProviders();
            }
            assertTrue(handler.messages.isEmpty(), () -> "unexpected logs: " + handler.messages);
        } finally {
            detach(handler);
        }

        CapturingHandler enabled = attach();
        try {
            try (PyQgisRuntime runtime = new PyQgisRuntime(PyQgisRuntimeProperties.builder()
                    .python(launcher)
                    .profile(new PyQgisProfile("probe", "", 1, Duration.ofSeconds(10)))
                    .logging(true)
                    .build())) {
                runtime.listProviders();
                runtime.restart();
            }
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("[probe] event=init")), enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=worker_start")), enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=request method=providers")),
                    enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=restart")), enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=close")), enabled.messages::toString);
        } finally {
            detach(enabled);
        }
    }

    private Path fakePythonLauncher() throws Exception {
        List<String> command = FakeWorkerSupport.command();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < command.size(); i++) {
            if (i > 0) {
                line.append(' ');
            }
            line.append('"').append(command.get(i)).append('"');
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        if (windows) {
            Path script = tempDir.resolve("fake-python.bat");
            Files.writeString(script, "@echo off\r\n" + line + "\r\n", StandardCharsets.UTF_8);
            return script;
        }
        Path script = tempDir.resolve("fake-python");
        Files.writeString(script, "#!/bin/sh\nexec " + line + "\n", StandardCharsets.UTF_8);
        if (!script.toFile().setExecutable(true)) {
            throw new IOException("could not mark fake python launcher executable: " + script);
        }
        return script;
    }

    private static CapturingHandler attach() {
        java.util.logging.Logger jul = java.util.logging.Logger.getLogger("org.lzz.qgis.runtime.pyqgis");
        jul.setLevel(Level.ALL);
        CapturingHandler handler = new CapturingHandler();
        handler.setLevel(Level.ALL);
        jul.addHandler(handler);
        return handler;
    }

    private static void detach(CapturingHandler handler) {
        java.util.logging.Logger.getLogger("org.lzz.qgis.runtime.pyqgis").removeHandler(handler);
    }

    private static final class CapturingHandler extends Handler {
        final List<String> messages = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            messages.add(record.getMessage());
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }
}
