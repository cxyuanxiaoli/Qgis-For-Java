package org.lzz.gdal.runtime;



import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Fair concurrency gate for GDAL invocations. */
final class GdalPool {

    private final Duration timeout;
    private final GdalLaunch launch;
    private final ProcessRunner runner;
    private final Duration queueTimeout;
    private final Set<String> environmentBlocklist;
    private final Duration closeGrace;
    private final RuntimeLog log;
    private final AtomicInteger active = new AtomicInteger();
    private final Object activeLock = new Object();
    private final Semaphore permits;
    private volatile boolean closed;

    GdalPool(int poolSize, Duration timeout, GdalLaunch launch, ProcessRunner runner,
             Duration queueTimeout, Set<String> environmentBlocklist, Duration closeGrace, RuntimeLog log) {
        this.timeout = timeout;
        this.launch = launch;
        this.runner = runner;
        this.queueTimeout = queueTimeout;
        this.environmentBlocklist = environmentBlocklist == null ? Set.of() : Set.copyOf(environmentBlocklist);
        this.closeGrace = closeGrace;
        this.log = log;
        this.permits = new Semaphore(poolSize, true);
    }

    void close() {
        closed = true;
        Duration grace = closeGrace;
        if (grace == null || grace.isZero()) {
            return;
        }
        long deadline = System.nanoTime() + grace.toNanos();
        synchronized (activeLock) {
            while (active.get() > 0) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    break;
                }
                try {
                    activeLock.wait(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    ProcessOutcome run(List<String> command) {
        active.incrementAndGet();
        boolean acquired = false;
        try {
            if (queueTimeout == null) {
                permits.acquire();
            } else {
                long waitMillis = Math.max(1, queueTimeout.toMillis());
                if (!permits.tryAcquire(waitMillis, TimeUnit.MILLISECONDS)) {
                    throw new GdalException("QUEUE_TIMEOUT: timed out waiting for a GDAL execution slot within "
                            + waitMillis + " ms");
                }
            }
            acquired = true;
            if (closed) {
                throw new GdalException("RUNTIME_CLOSED: runtime has been closed");
            }
            return runner.run(command, timeout, launch.environment(), environmentBlocklist);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GdalException("INTERRUPTED: interrupted while waiting for a GDAL execution slot", e);
        } catch (IOException e) {
            throw new GdalException("SPAWN_FAILED: failed to start " + command.get(0) + ": " + e.getMessage(), e);
        } catch (GdalException e) {
            log.info("event=error tool=" + command.get(0) + " error=" + firstCode(e.getMessage()));
            throw e;
        } finally {
            if (acquired) {
                permits.release();
            }
            finishActive();
        }
    }

    private static String firstCode(String message) {
        String text = message == null ? "" : message;
        int colon = text.indexOf(':');
        return colon > 0 ? text.substring(0, colon) : text;
    }

    private void finishActive() {
        synchronized (activeLock) {
            if (active.decrementAndGet() == 0) {
                activeLock.notifyAll();
            }
        }
    }
}
