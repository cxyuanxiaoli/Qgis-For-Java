package org.lzz.qgis.algorithm.catalog;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.algorithm.AlgorithmSummary;
import org.lzz.qgis.algorithm.AlgorithmOptions;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.lzz.qgis.runtime.api.QgisRuntime;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Builds merged, de-duplicated catalog snapshots from multiple runtimes. */
public final class CatalogSynchronizer {

    private static final System.Logger LOG = System.getLogger(CatalogSynchronizer.class.getName());

    private final AlgorithmOptions options;

    public CatalogSynchronizer() {
        this(AlgorithmOptions.defaults());
    }

    public CatalogSynchronizer(AlgorithmOptions options) {
        this.options = options == null ? AlgorithmOptions.defaults() : options;
    }

    public AlgorithmCatalog sync(AlgorithmCatalog previous, Map<String, ? extends QgisRuntime> runtimes, boolean full) {
        Objects.requireNonNull(runtimes, "runtimes");
        AlgorithmCatalog base = previous == null ? AlgorithmCatalog.empty() : previous;
        boolean effectiveFull = full || base.size() == 0;
        Set<String> excluded = new LinkedHashSet<>(options.excludedProviders());
        if (!effectiveFull) {
            excluded.addAll(options.builtInProviders());
        }
        Set<String> excludedSet = excluded.isEmpty()
                ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(excluded));

        Map<String, RuntimeFetch> fetches = fetch(runtimes, excludedSet);
        Set<String> failedRuntimes = new LinkedHashSet<>();
        ExecutionException firstFailure = null;
        int succeeded = 0;
        for (Map.Entry<String, RuntimeFetch> entry : fetches.entrySet()) {
            if (entry.getValue().failure() != null) {
                failedRuntimes.add(entry.getKey());
                LOG.log(System.Logger.Level.WARNING,
                        "Skipping algorithm sync for runtime '" + entry.getKey()
                                + "'; retaining previous entries: " + entry.getValue().failure().getMessage());
                if (firstFailure == null) {
                    firstFailure = entry.getValue().failure();
                }
            } else {
                succeeded++;
            }
        }
        if (succeeded == 0 && firstFailure != null) {
            throw firstFailure;
        }
        return merge(base, fetches, failedRuntimes, effectiveFull);
    }

    private Map<String, RuntimeFetch> fetch(Map<String, ? extends QgisRuntime> runtimes, Set<String> excluded) {
        if (runtimes.isEmpty()) {
            return Map.of();
        }
        int workers = Math.min(options.syncParallelism(), runtimes.size());
        if (workers <= 1) {
            Map<String, RuntimeFetch> results = new LinkedHashMap<>();
            for (Map.Entry<String, ? extends QgisRuntime> entry : runtimes.entrySet()) {
                results.put(entry.getKey(), fetchOne(entry.getKey(), entry.getValue(), excluded));
            }
            return results;
        }
        ExecutorService executor = Executors.newFixedThreadPool(workers, runnable -> {
            Thread thread = new Thread(runnable, "qgis-algorithm-sync");
            thread.setDaemon(true);
            return thread;
        });
        try {
            Map<String, Future<RuntimeFetch>> futures = new LinkedHashMap<>();
            for (Map.Entry<String, ? extends QgisRuntime> entry : runtimes.entrySet()) {
                String runtimeId = entry.getKey();
                QgisRuntime runtime = entry.getValue();
                futures.put(runtimeId, executor.submit(() -> fetchOne(runtimeId, runtime, excluded)));
            }
            Map<String, RuntimeFetch> results = new LinkedHashMap<>();
            for (Map.Entry<String, Future<RuntimeFetch>> entry : futures.entrySet()) {
                try {
                    results.put(entry.getKey(), entry.getValue().get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new ExecutionException("INTERRUPTED: catalog sync was interrupted", e);
                } catch (java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof RuntimeException runtimeException) {
                        throw runtimeException;
                    }
                    throw new ExecutionException("SYNC_FAILED: " + cause.getMessage(), cause);
                }
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private RuntimeFetch fetchOne(String runtimeId, QgisRuntime runtime, Set<String> excluded) {
        try {
            return new RuntimeFetch(runtime.listAlgorithms(excluded), null);
        } catch (ExecutionException e) {
            return new RuntimeFetch(List.of(), e);
        }
    }

    private AlgorithmCatalog merge(
            AlgorithmCatalog base,
            Map<String, RuntimeFetch> fetches,
            Set<String> failedRuntimes,
            boolean full) {
        Set<String> builtInProviders = options.builtInProviders();
        Map<String, RawAlgorithmEntry> entries = new TreeMap<>();
        Map<String, Set<String>> availability = new TreeMap<>();

        // On incremental sync, built-in algorithms stay exactly as previously synced.
        if (!full) {
            for (AlgorithmSummary previous : base.list()) {
                if (builtInProviders.contains(previous.provider())) {
                    entries.put(previous.algorithmId(), null);
                    availability.put(previous.algorithmId(), previous.availableRuntimes());
                }
            }
        }

        for (Map.Entry<String, RuntimeFetch> fetch : fetches.entrySet()) {
            String runtimeId = fetch.getKey();
            if (fetch.getValue().failure() != null) {
                continue;
            }
            for (RawAlgorithmEntry entry : fetch.getValue().algorithms()) {
                if (!full && builtInProviders.contains(entry.provider())) {
                    continue;
                }
                entries.putIfAbsent(entry.algorithmId(), entry);
                availability.computeIfAbsent(entry.algorithmId(), key -> new LinkedHashSet<>()).add(runtimeId);
            }
        }

        // Retain entries from runtimes that failed during this sync.
        for (AlgorithmSummary previous : base.list()) {
            if (!full && builtInProviders.contains(previous.provider())) {
                continue;
            }
            for (String failed : failedRuntimes) {
                if (previous.availableRuntimes().contains(failed)) {
                    entries.putIfAbsent(previous.algorithmId(), null);
                    availability.computeIfAbsent(previous.algorithmId(), key -> new LinkedHashSet<>()).add(failed);
                }
            }
        }

        Map<String, AlgorithmSummary> merged = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> item : availability.entrySet()) {
            String algorithmId = item.getKey();
            Set<String> runtimes = Collections.unmodifiableSet(new LinkedHashSet<>(item.getValue()));
            AlgorithmSummary existing = base.find(algorithmId).orElse(null);
            RawAlgorithmEntry raw = entries.get(algorithmId);
            if (raw != null) {
                merged.put(algorithmId, AlgorithmSummary.fromListEntry(raw, runtimes));
            } else if (existing != null) {
                merged.put(algorithmId, existing.withAvailableRuntimes(runtimes));
            }
        }
        return AlgorithmCatalog.of(merged, base.version() + 1);
    }

    private record RuntimeFetch(List<RawAlgorithmEntry> algorithms, ExecutionException failure) {
    }
}
