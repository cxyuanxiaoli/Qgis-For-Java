package org.lzz.qgis.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessProfile;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntime;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntimeProperties;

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
        assertFalse(QgisProcessRuntimeProperties.defaults().logging());
        assertTrue(QgisProcessRuntimeProperties.builder().logging(true).build().logging());

        Path stub = StubScripts.echoing(tempDir, "qgis-stub", "{\"providers\":{}}");
        CapturingHandler handler = attach();
        try {
            try (QgisProcessRuntime runtime = new QgisProcessRuntime(QgisProcessRuntimeProperties.builder()
                    .qgisProcess(stub)
                    .profile(QgisProcessProfile.builder("probe").build())
                    .build())) {
                runtime.listProviders();
            }
            assertTrue(handler.messages.isEmpty(), () -> "unexpected logs: " + handler.messages);
        } finally {
            detach(handler);
        }

        CapturingHandler enabled = attach();
        try {
            try (QgisProcessRuntime runtime = new QgisProcessRuntime(QgisProcessRuntimeProperties.builder()
                    .qgisProcess(stub)
                    .profile(QgisProcessProfile.builder("probe").build())
                    .logging(true)
                    .build())) {
                runtime.listProviders();
            }
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("[probe] event=init")), enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=acquired")), enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=command")
                    && m.contains("args=[list, --json]")), enabled.messages::toString);
            assertTrue(enabled.messages.stream().anyMatch(m -> m.contains("event=close")), enabled.messages::toString);
        } finally {
            detach(enabled);
        }
    }

    private static CapturingHandler attach() {
        java.util.logging.Logger jul = java.util.logging.Logger.getLogger("org.lzz.qgis.runtime.qgisprocess");
        jul.setLevel(Level.ALL);
        CapturingHandler handler = new CapturingHandler();
        handler.setLevel(Level.ALL);
        jul.addHandler(handler);
        return handler;
    }

    private static void detach(CapturingHandler handler) {
        java.util.logging.Logger.getLogger("org.lzz.qgis.runtime.qgisprocess").removeHandler(handler);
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
