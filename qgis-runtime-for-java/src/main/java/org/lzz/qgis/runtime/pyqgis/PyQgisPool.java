package org.lzz.qgis.runtime.pyqgis;

import org.lzz.qgis.runtime.api.ExecutionException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Concurrency gate and idle cache for PyQGIS workers. */
final class PyQgisPool implements AutoCloseable {

    private final Supplier<PyQgisWorker> workerFactory;
    private final Semaphore permits;
    private final Duration queueTimeout;
    private final Duration closeGrace;
    private final RuntimeLog log;
    private final AtomicInteger active = new AtomicInteger();
    private final Object activeLock = new Object();
    private final ConcurrentLinkedQueue<PyQgisWorker> idle = new ConcurrentLinkedQueue<>();
    private final Set<PyQgisWorker> workers = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object lifecycleLock = new Object();

    PyQgisPool(int poolSize, Supplier<PyQgisWorker> workerFactory) {
        this(poolSize, workerFactory, null, null);
    }

    PyQgisPool(int poolSize, Supplier<PyQgisWorker> workerFactory, Duration queueTimeout, Duration closeGrace) {
        this(poolSize, workerFactory, queueTimeout, closeGrace, new RuntimeLog(false, ""));
    }

    PyQgisPool(int poolSize, Supplier<PyQgisWorker> workerFactory, Duration queueTimeout, Duration closeGrace,
               RuntimeLog log) {
        if (poolSize < 1) {
            throw new IllegalArgumentException("poolSize must be >= 1, got: " + poolSize);
        }
        this.workerFactory = Objects.requireNonNull(workerFactory, "workerFactory");
        this.queueTimeout = queueTimeout;
        this.closeGrace = closeGrace;
        this.log = log;
        this.permits = new Semaphore(poolSize, true);
    }

    public Map<String, Object> request(String method, Map<String, Object> fields) {
        active.incrementAndGet();
        PyQgisWorker worker = null;
        long startedAt = System.nanoTime();
        boolean failed = false;
        try {
            worker = acquire();
            return worker.request(method, fields);
        } catch (RuntimeException e) {
            failed = true;
            log.info("event=error method=" + method + " durationMs=" + elapsedMs(startedAt)
                    + " error=" + firstCode(e.getMessage()));
            throw e;
        } finally {
            try {
                if (worker != null) {
                    release(worker);
                }
            } finally {
                finishActive();
                if (!failed) {
                    log.info("event=request method=" + method + " durationMs=" + elapsedMs(startedAt));
                }
            }
        }
    }

    private static long elapsedMs(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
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

    private PyQgisWorker acquire() {
        boolean acquired = false;
        long deadlineNanos = queueTimeout == null ? 0L : System.nanoTime() + queueTimeout.toNanos();
        try {
            acquired = acquirePermit(permits, deadlineNanos, "a PyQGIS worker slot");
            if (closed.get()) {
                throw new ExecutionException("RUNTIME_CLOSED: PyQGIS worker pool has been closed");
            }
            while (true) {
                PyQgisWorker candidate = idle.poll();
                if (candidate == null) {
                    break;
                }
                if (candidate.isAlive()) {
                    return candidate;
                }
                discard(candidate);
            }
            PyQgisWorker created = workerFactory.get().start();
            boolean rejected = false;
            synchronized (lifecycleLock) {
                if (closed.get()) {
                    rejected = true;
                } else {
                    workers.add(created);
                }
            }
            log.info("event=worker_start aliveWorkers=" + workers.size());
            if (rejected) {
                discard(created);
                throw new ExecutionException("RUNTIME_CLOSED: PyQGIS worker pool has been closed");
            }
            return created;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            releasePermits(acquired);
            throw new ExecutionException("INTERRUPTED: interrupted while waiting for a PyQGIS worker slot", e);
        } catch (RuntimeException e) {
            releasePermits(acquired);
            throw e;
        }
    }

    private boolean acquirePermit(Semaphore semaphore, long deadlineNanos, String what) throws InterruptedException {
        if (queueTimeout == null) {
            semaphore.acquire();
            return true;
        }
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0
                || !semaphore.tryAcquire(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remainingNanos)),
                TimeUnit.MILLISECONDS)) {
            throw new ExecutionException("QUEUE_TIMEOUT: timed out waiting for " + what + " within "
                    + queueTimeout.toMillis() + " ms");
        }
        return true;
    }

    private void releasePermits(boolean localAcquired) {
        if (localAcquired) {
            permits.release();
        }
    }

    private void release(PyQgisWorker worker) {
        try {
            if (closed.get() || !worker.isAlive()) {
                discard(worker);
            } else {
                idle.offer(worker);
            }
        } finally {
            permits.release();
        }
    }

    private void discard(PyQgisWorker worker) {
        workers.remove(worker);
        log.info("event=worker_discard aliveWorkers=" + workers.size());
        try {
            worker.close();
        } catch (RuntimeException ignored) {
            // Best effort cleanup.
        }
    }

    @Override
    public void close() {
        shutdown(true);
    }

    /** Immediately terminates workers (used by restart). */
    void forceClose() {
        shutdown(false);
    }

    /** Number of currently in-flight requests (package-private for tests). */
    int activeCount() {
        return active.get();
    }

    /** Number of currently available worker permits (package-private for tests). */
    int availablePermits() {
        return permits.availablePermits();
    }

    private void shutdown(boolean graceful) {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        log.info("event=close graceful=" + graceful + " closeGraceMs="
                + (closeGrace == null ? -1 : closeGrace.toMillis()) + " active=" + active.get());
        Duration grace = closeGrace;
        if (graceful && grace != null && !grace.isZero()) {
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
        List<PyQgisWorker> toClose;
        synchronized (lifecycleLock) {
            toClose = List.copyOf(workers);
        }
        idle.clear();
        for (PyQgisWorker worker : toClose) {
            discard(worker);
        }
    }
}
