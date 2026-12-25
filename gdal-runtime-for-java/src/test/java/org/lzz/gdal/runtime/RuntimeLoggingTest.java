package org.lzz.gdal.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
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
        assertFalse(GdalRuntimeProperties.defaults().logging());
        assertTrue(GdalRuntimeProperties.builder().logging(true).build().logging());

        Path argsLog = tempDir.resolve("args.txt");
        GdalStubTools.loggingArgs(tempDir, "gdalinfo", argsLog, "ok");

        CapturingHandler handler = attach();
        try {
            try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.builder()
                    .gdalBin(tempDir).autoFallback(false).build())) {
                runtime.run("gdalinfo", "--version");
            }
            assertTrue(handler.messages.isEmpty(), () -> "unexpected logs: " + handler.messages);
        } finally {
            detach(handler);
        }

        CapturingHandler enabled = attach();
        try {
            try (GdalRuntime runtime = new GdalRuntime(GdalRuntimeProperties.builder()
                    .gdalBin(tempDir).autoFallback(false).logging(true).build())) {
                runtime.run("gdalinfo", "--version");
            }
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("[gdal] event=init")), enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=command tool=gdalinfo")
                    && m.contains("exit=0")), enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=close")), enabled.messages::toString);
        } finally {
            detach(enabled);
        }
    }

    private static CapturingHandler attach() {
        java.util.logging.Logger jul = java.util.logging.Logger.getLogger("org.lzz.gdal.runtime");
        jul.setLevel(Level.ALL);
        CapturingHandler handler = new CapturingHandler();
        handler.setLevel(Level.ALL);
        jul.addHandler(handler);
        return handler;
    }

    private static void detach(CapturingHandler handler) {
        java.util.logging.Logger.getLogger("org.lzz.gdal.runtime").removeHandler(handler);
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
