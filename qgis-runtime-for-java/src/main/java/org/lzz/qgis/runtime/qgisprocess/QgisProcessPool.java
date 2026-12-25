package org.lzz.qgis.runtime.qgisprocess;

import org.lzz.qgis.runtime.api.ExecutionException;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Execution pool for one profile; a fair semaphore enforces {@code poolSize}. */
final class QgisProcessPool {

    private final QgisProcessProfile profile;
    private final QgisProcessLaunch launchContext;
    private final ProcessRunner runner;
    private final Semaphore permits;
    private final Duration queueTimeout;
    private final Set<String> environmentBlocklist;
    private final Duration closeGrace;
    private final RuntimeLog log;
    private final AtomicInteger active = new AtomicInteger();
    private final Object activeLock = new Object();
    private volatile boolean closed;

    QgisProcessPool(QgisProcessProfile profile, QgisProcessLaunch launchContext, ProcessRunner runner) {
        this(profile, launchContext, runner, null, Set.of(), null);
    }

    QgisProcessPool(
            QgisProcessProfile profile,
            QgisProcessLaunch launchContext,
            ProcessRunner runner,
            Duration queueTimeout,
            Set<String> environmentBlocklist,
            Duration closeGrace) {
        this(profile, launchContext, runner, queueTimeout, environmentBlocklist, closeGrace,
                new RuntimeLog(false, ""));
    }

    QgisProcessPool(
            QgisProcessProfile profile,
            QgisProcessLaunch launchContext,
            ProcessRunner runner,
            Duration queueTimeout,
            Set<String> environmentBlocklist,
            Duration closeGrace,
            RuntimeLog log) {
        this.profile = profile;
        this.launchContext = launchContext;
        this.runner = runner;
        this.queueTimeout = queueTimeout;
        this.environmentBlocklist = environmentBlocklist == null ? Set.of() : Set.copyOf(environmentBlocklist);
        this.closeGrace = closeGrace;
        this.log = log;
        this.permits = new Semaphore(profile.poolSize(), true);
    }

    void close() {
        closed = true;
        log.info("event=close closeGraceMs=" + (closeGrace == null ? -1 : closeGrace.toMillis())
                + " active=" + active.get());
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

    ProcessOutcome run(List<String> commandArgs, String stdin) {
        active.incrementAndGet();
        boolean localAcquired = false;
        long queuedAt = System.nanoTime();
        long deadlineNanos = queueTimeout == null ? 0L : queuedAt + queueTimeout.toNanos();
        try {
            localAcquired = acquire(permits, deadlineNanos, "a free slot in profile '" + profile.id() + "'");
            log.info("event=acquired waitMs=" + (System.nanoTime() - queuedAt) / 1_000_000 + " args=" + commandArgs);
            if (closed) {
                throw new ExecutionException("RUNTIME_CLOSED: runtime has been closed");
            }
            List<String> command = new ArrayList<>();
            command.add(launchContext.executable().toString());
            command.addAll(profile.args());
            if (!profile.python() && !profile.args().contains("--no-python")) {
                command.add("--no-python");
            }
            if (profile.plugins() == QgisProcessProfile.PluginsMode.NONE
                    && !profile.args().contains("--skip-loading-plugins")) {
                command.add("--skip-loading-plugins");
            }
            command.addAll(commandArgs);
            try {
                Map<String, String> environment = launchContext.environment();
                ProcessOutcome outcome = runner.run(command, stdin, profile.timeout(), environment, environmentBlocklist);
                log.info("event=command args=" + commandArgs + " durationMs=" + outcome.durationMs()
                        + " exit=" + outcome.exitCode() + " timedOut=" + outcome.timedOut());
                return outcome;
            } catch (IOException e) {
                throw new ExecutionException("SPAWN_FAILED: could not start qgis_process for profile '"
                        + profile.id() + "': " + e.getMessage(), e);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.info("event=interrupted args=" + commandArgs);
            throw new ExecutionException("INTERRUPTED: interrupted while waiting for a free slot in profile '"
                    + profile.id() + "'", e);
        } catch (ExecutionException e) {
            log.info("event=error args=" + commandArgs + " error=" + firstCode(e.getMessage()));
            throw e;
        } finally {
            if (localAcquired) {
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

    private boolean acquire(Semaphore semaphore, long deadlineNanos, String what) throws InterruptedException {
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
}
