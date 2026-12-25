package org.lzz.qgis.runtime.pyqgis;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.lzz.qgis.runtime.api.ExecutionException;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** One long-lived PyQGIS worker speaking JSON Lines over stdin/stdout. */
final class PyQgisWorker implements AutoCloseable {

    private static final Object EOF = new Object();
    private static final Object PROTOCOL_OVERFLOW = new Object();
    private static final int STDERR_TAIL_LIMIT = 4000;
    private static final int MAX_FRAME_CHARS = 8 * 1024 * 1024;
    private static final int MAX_PENDING_FRAMES = 16;
    private static final int SUPPORTED_PROTOCOL_VERSION = 1;

    private final List<String> command;
    private final Map<String, String> environment;
    private final Set<String> environmentBlocklist;
    private final Duration requestTimeout;
    private final Duration startupTimeout;
    private final ObjectMapper mapper = new ObjectMapper();
    private final BlockingQueue<Object> frames = new LinkedBlockingQueue<>(MAX_PENDING_FRAMES);
    private final AtomicLong ids = new AtomicLong();
    private final Object requestLock = new Object();
    private final StringBuilder stderrTail = new StringBuilder();

    private Process process;
    private BufferedWriter writer;
    private volatile boolean closed;
    private volatile boolean alive;

    PyQgisWorker(
            List<String> command,
            Map<String, String> environment,
            Duration requestTimeout,
            Duration startupTimeout) {
        this(command, environment, requestTimeout, startupTimeout, Set.of());
    }

    PyQgisWorker(
            List<String> command,
            Map<String, String> environment,
            Duration requestTimeout,
            Duration startupTimeout,
            Set<String> environmentBlocklist) {
        this.command = List.copyOf(Objects.requireNonNull(command, "command"));
        this.environment = environment == null ? Map.of() : Map.copyOf(environment);
        this.environmentBlocklist = environmentBlocklist == null ? Set.of() : Set.copyOf(environmentBlocklist);
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout");
        this.startupTimeout = Objects.requireNonNull(startupTimeout, "startupTimeout");
        if (this.command.isEmpty()) {
            throw new IllegalArgumentException("command must not be empty");
        }
        if (requestTimeout.isZero() || requestTimeout.isNegative()) {
            throw new IllegalArgumentException("requestTimeout must be positive");
        }
        if (startupTimeout.isZero() || startupTimeout.isNegative()) {
            throw new IllegalArgumentException("startupTimeout must be positive");
        }
    }

    public PyQgisWorker start() {
        if (process != null) {
            throw new IllegalStateException("worker already started");
        }
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            ProcessEnvironments.apply(builder, environment, environmentBlocklist);
            process = builder.start();
            writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            BufferedReader stdout = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
            BufferedReader stderr = new BufferedReader(
                    new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8));
            Thread stdoutThread = new Thread(() -> readFrames(stdout), "qgis-worker-stdout");
            stdoutThread.setDaemon(true);
            Thread stderrThread = new Thread(() -> readStderr(stderr), "qgis-worker-stderr");
            stderrThread.setDaemon(true);
            stdoutThread.start();
            stderrThread.start();
            alive = true;
        } catch (IOException e) {
            close();
            throw new ExecutionException("SPAWN_FAILED: could not start PyQGIS worker " + command
                    + ": " + e.getMessage(), e);
        }

        Object frame;
        try {
            frame = frames.poll(startupTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            close();
            throw new ExecutionException("INTERRUPTED: interrupted while waiting for PyQGIS worker startup", e);
        }
        if (frame == null) {
            close();
            throw new ExecutionException("WORKER_START_TIMEOUT: PyQGIS worker was not ready within "
                    + startupTimeout.toMillis() + " ms" + stderrSuffix());
        }
        if (frame == EOF) {
            close();
            throw new ExecutionException("WORKER_CRASHED: PyQGIS worker exited during startup" + stderrSuffix());
        }
        if (frame == PROTOCOL_OVERFLOW) {
            close();
            throw new ExecutionException("PROTOCOL_ERROR: PyQGIS worker startup output exceeded "
                    + MAX_FRAME_CHARS + " characters");
        }

        JsonNode node;
        try {
            node = parseFrame((String) frame, "startup");
        } catch (ExecutionException e) {
            close();
            throw e;
        }
        String type = node.path("type").asText("");
        if ("fatal".equals(type)) {
            String code = node.path("error").path("code").asText("WORKER_INIT_FAILED");
            String message = node.path("error").path("message").asText("");
            close();
            throw new ExecutionException(code + ": " + message);
        }
        if (!"ready".equals(type)) {
            close();
            throw new ExecutionException("PROTOCOL_ERROR: unexpected first frame from PyQGIS worker: " + frame);
        }
        int protocol = node.path("protocol").asInt(-1);
        if (protocol != SUPPORTED_PROTOCOL_VERSION) {
            close();
            throw new ExecutionException("PROTOCOL_ERROR: unsupported PyQGIS worker protocol " + protocol
                    + " (expected " + SUPPORTED_PROTOCOL_VERSION + ")");
        }
        return this;
    }

    public boolean isAlive() {
        return alive && !closed && process != null && process.isAlive();
    }

    /** Sends one request and waits for its response; transport failures terminate the worker. */
    public Map<String, Object> request(String method, Map<String, Object> fields) {
        Objects.requireNonNull(method, "method");
        synchronized (requestLock) {
            if (closed || !isAlive()) {
                throw new ExecutionException("WORKER_CRASHED: PyQGIS worker is not running" + stderrSuffix());
            }
            String requestId = "req-" + ids.incrementAndGet();
            ObjectNode request = mapper.createObjectNode();
            request.put("id", requestId);
            request.put("method", method);
            if (fields != null) {
                fields.forEach((key, value) -> {
                    if (value == null) {
                        request.putNull(key);
                    } else {
                        request.set(key, mapper.valueToTree(value));
                    }
                });
            }
            String line;
            try {
                line = mapper.writeValueAsString(request);
            } catch (JsonProcessingException | IllegalArgumentException e) {
                throw new ExecutionException("PARAM_INVALID: cannot serialize worker request: " + e.getMessage(), e);
            }
            try {
                writer.write(line);
                writer.write("\n");
                writer.flush();
            } catch (IOException e) {
                markDead();
                throw new ExecutionException("WORKER_CRASHED: failed to send request to PyQGIS worker: "
                        + e.getMessage() + stderrSuffix(), e);
            }

            Object frame;
            try {
                frame = frames.poll(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                markDead();
                Thread.currentThread().interrupt();
                throw new ExecutionException("INTERRUPTED: interrupted while waiting for PyQGIS worker"
                        + stderrSuffix(), e);
            }
            if (frame == null) {
                markDead();
                throw new ExecutionException("EXEC_TIMEOUT: PyQGIS worker did not respond to '" + method
                        + "' within " + requestTimeout.toMillis() + " ms" + stderrSuffix());
            }
            if (frame == EOF) {
                markDead();
                throw new ExecutionException("WORKER_CRASHED: PyQGIS worker exited while handling '"
                        + method + "'" + stderrSuffix());
            }
            if (frame == PROTOCOL_OVERFLOW) {
                markDead();
                throw new ExecutionException("PROTOCOL_ERROR: PyQGIS worker response to '" + method
                        + "' exceeded " + MAX_FRAME_CHARS + " characters");
            }

            JsonNode response;
            try {
                response = parseFrame((String) frame, method);
            } catch (ExecutionException e) {
                markDead();
                throw e;
            }
            String responseId = response.path("id").asText(null);
            if (responseId == null || !responseId.equals(requestId)) {
                markDead();
                throw new ExecutionException("PROTOCOL_ERROR: unexpected response id '" + responseId
                        + "' for request '" + requestId + "'");
            }
            if (!response.path("ok").asBoolean(false)) {
                String code = response.path("error").path("code").asText("INTERNAL");
                String message = response.path("error").path("message").asText("");
                throw new ExecutionException(code + ": " + message);
            }
            JsonNode result = response.path("result");
            if (result.isMissingNode() || result.isNull()) {
                return Map.of();
            }
            if (!result.isObject()) {
                markDead();
                throw new ExecutionException("PROTOCOL_ERROR: worker result for '" + method
                        + "' is not a JSON object");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> converted = mapper.convertValue(result, LinkedHashMap.class);
            return converted;
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        alive = false;
        try {
            if (writer != null) {
                writer.close();
            }
        } catch (IOException ignored) {
        }
        frames.clear();
        frames.offer(EOF);
        terminate();
    }

    private void markDead() {
        alive = false;
        close();
    }

    private void terminate() {
        Process current = process;
        if (current == null) {
            return;
        }
        try {
            current.descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (RuntimeException ignored) {
            // Best effort descendant cleanup.
        }
        current.destroy();
        try {
            if (!current.waitFor(2, TimeUnit.SECONDS)) {
                current.destroyForcibly();
                current.waitFor(2, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            current.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private void readFrames(BufferedReader reader) {
        LineReader lineReader = new LineReader(reader);
        try (reader) {
            while (true) {
                Object frame = lineReader.readLine();
                if (frame == null) {
                    break;
                }
                if (frame == PROTOCOL_OVERFLOW) {
                    queueFrame(PROTOCOL_OVERFLOW);
                    continue;
                }
                String line = (String) frame;
                if (line.isBlank()) {
                    continue;
                }
                queueFrame(line);
            }
        } catch (IOException ignored) {
        } finally {
            queueFrame(EOF);
        }
    }

    private void queueFrame(Object frame) {
        if (!frames.offer(frame)) {
            frames.clear();
            frames.offer(frame == EOF ? EOF : PROTOCOL_OVERFLOW);
        }
    }

    /** Newline-delimited frame reader with a hard character cap. */
    private static final class LineReader {
        private final BufferedReader reader;
        private final char[] buffer = new char[8192];
        private int position;
        private int limit;

        private LineReader(BufferedReader reader) {
            this.reader = reader;
        }

        Object readLine() throws IOException {
            StringBuilder line = new StringBuilder(256);
            boolean overflow = false;
            boolean consumed = false;
            while (true) {
                if (position >= limit) {
                    limit = reader.read(buffer);
                    position = 0;
                    if (limit == -1) {
                        if (!consumed) {
                            return null;
                        }
                        return overflow ? PROTOCOL_OVERFLOW : line.toString();
                    }
                }
                char ch = buffer[position++];
                consumed = true;
                if (ch == '\n') {
                    return overflow ? PROTOCOL_OVERFLOW : line.toString();
                }
                if (ch == '\r' || overflow) {
                    continue;
                }
                if (line.length() >= MAX_FRAME_CHARS) {
                    overflow = true;
                    line.setLength(0);
                } else {
                    line.append(ch);
                }
            }
        }
    }

    private void readStderr(BufferedReader reader) {
        try (reader) {
            char[] buffer = new char[1024];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                synchronized (stderrTail) {
                    stderrTail.append(buffer, 0, read);
                    int excess = stderrTail.length() - STDERR_TAIL_LIMIT;
                    if (excess > 0) {
                        stderrTail.delete(0, excess);
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    private JsonNode parseFrame(String line, String context) {
        try {
            return mapper.readTree(line);
        } catch (Exception e) {
            throw new ExecutionException("PROTOCOL_ERROR: invalid JSON from PyQGIS worker during " + context
                    + ": " + e.getMessage() + stderrSuffix(), e);
        }
    }

    private String stderrSuffix() {
        String tail;
        synchronized (stderrTail) {
            tail = stderrTail.toString().trim();
        }
        if (tail.isEmpty()) {
            return "";
        }
        return "; worker stderr tail=" + tail.replace("\r", "").replace("\n", " | ");
    }
}
