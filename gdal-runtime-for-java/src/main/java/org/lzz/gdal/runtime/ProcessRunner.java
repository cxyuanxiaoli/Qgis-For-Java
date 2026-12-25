package org.lzz.gdal.runtime;



import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Runs one process with drained stdout/stderr, a hard timeout and process-tree termination; no shell. */
final class ProcessRunner {

    ProcessOutcome run(List<String> command, Duration timeout, Map<String, String> environment) throws IOException {
        return run(command, timeout, environment, Set.of());
    }

    ProcessOutcome run(List<String> command, Duration timeout, Map<String, String> environment,
                       Set<String> environmentBlocklist) throws IOException {
        long startNanos = System.nanoTime();
        ProcessBuilder builder = new ProcessBuilder(command);
        ProcessEnvironments.apply(builder, environment, environmentBlocklist);
        Process process = builder.start();
        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
        }

        Collector stdout = new Collector(process.getInputStream(), "gdal-stdout");
        Collector stderr = new Collector(process.getErrorStream(), "gdal-stderr");
        stdout.start();
        stderr.start();

        boolean finished;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            terminate(process);
            Thread.currentThread().interrupt();
            throw new GdalException("INTERRUPTED: interrupted while waiting for " + command.get(0), e);
        }

        boolean timedOut = !finished;
        if (timedOut) {
            terminate(process);
        }
        stdout.await(2000);
        stderr.await(2000);

        int exitCode = timedOut ? -1 : process.exitValue();
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
        return new ProcessOutcome(exitCode, stdout.text(), stderr.text(), timedOut, durationMs);
    }

    private static void terminate(Process process) {
        try {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (RuntimeException ignored) {
        }
        process.destroy();
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }

    private static void joinQuietly(Thread thread, long millis) {
        try {
            thread.join(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class Collector implements Runnable {
        private static final int MAX_CAPTURE_BYTES = 8 * 1024 * 1024;
        private final InputStream in;
        private final String name;
        private final ArrayDeque<byte[]> chunks = new ArrayDeque<>();
        private int totalBytes;
        private boolean truncated;
        private Thread thread;

        private Collector(InputStream in, String name) {
            this.in = in;
            this.name = name;
        }

        void start() {
            thread = new Thread(this, name);
            thread.setDaemon(true);
            thread.start();
        }

        @Override
        public void run() {
            try (InputStream stream = in) {
                byte[] chunk = new byte[8192];
                int read;
                while ((read = stream.read(chunk)) != -1) {
                    append(chunk, read);
                }
            } catch (IOException ignored) {
            }
        }

        void await(long millis) {
            joinQuietly(thread, millis);
        }

        private synchronized void append(byte[] data, int length) {
            if (length <= 0) {
                return;
            }
            if (length >= MAX_CAPTURE_BYTES) {
                chunks.clear();
                chunks.add(Arrays.copyOfRange(data, length - MAX_CAPTURE_BYTES, length));
                totalBytes = MAX_CAPTURE_BYTES;
                truncated = true;
                return;
            }
            chunks.add(Arrays.copyOf(data, length));
            totalBytes += length;
            while (totalBytes > MAX_CAPTURE_BYTES && !chunks.isEmpty()) {
                byte[] head = chunks.removeFirst();
                totalBytes -= head.length;
                truncated = true;
            }
        }

        synchronized String text() {
            if (totalBytes == 0) {
                return "";
            }
            byte[] all = new byte[totalBytes];
            int offset = 0;
            for (byte[] piece : chunks) {
                System.arraycopy(piece, 0, all, offset, piece.length);
                offset += piece.length;
            }
            String value = decodeOutput(all);
            return truncated ? "[output truncated]\n" + value : value;
        }
    }

    /** Decodes output as UTF-8, then JVM native encoding, then UTF-8 replacement. */
    static String decodeOutput(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            String nativeName = System.getProperty("native.encoding");
            if (nativeName != null && !nativeName.isBlank() && !"UTF-8".equalsIgnoreCase(nativeName)) {
                try {
                    return new String(bytes, Charset.forName(nativeName));
                } catch (RuntimeException ignored) {
                }
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }
}
