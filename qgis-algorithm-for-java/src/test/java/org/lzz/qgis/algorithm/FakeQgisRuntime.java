package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawPluginEntry;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.lzz.qgis.runtime.api.PluginManagementRuntime;
import org.lzz.qgis.runtime.api.RuntimeProfile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory runtime double for algorithm layer tests: one instance represents one profile/runtime.
 */
final class FakeQgisRuntime implements PluginManagementRuntime {

    record ExecuteCall(String algorithmId, Map<String, Object> parameters) {
    }

    record ListCall(Set<String> excludedProviders) {
    }

    final RuntimeProfile profile;
    final List<RawAlgorithmEntry> algorithms = new ArrayList<>();
    final Map<String, RawAlgorithmHelp> helps = new ConcurrentHashMap<>();
    final Map<String, RawExecutionResult> results = new LinkedHashMap<>();
    final Map<String, RuntimeException> executeFailures = new LinkedHashMap<>();
    final List<ExecuteCall> executeCalls = new CopyOnWriteArrayList<>();
    final List<ListCall> listCalls = new CopyOnWriteArrayList<>();
    final List<String> enabledPlugins = new ArrayList<>();
    final AtomicInteger helpCalls = new AtomicInteger();
    volatile boolean failing;
    volatile CountDownLatch helpStarted;
    volatile CountDownLatch helpRelease;
    Runnable afterEnable;

    FakeQgisRuntime(RuntimeProfile profile) {
        this.profile = profile;
    }

    void addAlgorithms(RawAlgorithmEntry... entries) {
        algorithms.addAll(List.of(entries));
    }

    void addHelp(RawAlgorithmHelp help) {
        helps.put(help.algorithmId(), help);
    }

    static RawAlgorithmEntry entry(String algorithmId) {
        int separator = algorithmId.indexOf(':');
        String provider = separator > 0 ? algorithmId.substring(0, separator) : "unknown";
        return new RawAlgorithmEntry(algorithmId, provider, algorithmId, "Group", "Description", List.of(), false, false, false, null, false);
    }

    @Override
    public RuntimeProfile profile() {
        return profile;
    }

    @Override
    public List<RawProviderEntry> listProviders() {
        return List.of();
    }

    @Override
    public List<RawAlgorithmEntry> listAlgorithms() {
        return listAlgorithms(Set.of());
    }

    @Override
    public List<RawAlgorithmEntry> listAlgorithms(Set<String> excludedProviders) {
        Set<String> excluded = excludedProviders == null ? Set.of() : Set.copyOf(excludedProviders);
        listCalls.add(new ListCall(excluded));
        if (failing) {
            throw new ExecutionException("RUNTIME_UNAVAILABLE: stub failure for '" + profile.id() + "'");
        }
        if (excluded.isEmpty()) {
            return List.copyOf(algorithms);
        }
        return algorithms.stream().filter(entry -> !excluded.contains(entry.provider())).toList();
    }

    @Override
    public RawAlgorithmHelp getAlgorithmHelp(String algorithmId) {
        helpCalls.incrementAndGet();
        CountDownLatch started = helpStarted;
        if (started != null) {
            started.countDown();
        }
        CountDownLatch release = helpRelease;
        if (release != null) {
            try {
                if (!release.await(15, TimeUnit.SECONDS)) {
                    throw new ExecutionException("EXEC_TIMEOUT: fake help gate timed out");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ExecutionException("INTERRUPTED: interrupted while waiting for fake help gate", e);
            }
        }
        RawAlgorithmHelp help = helps.get(algorithmId);
        if (help == null) {
            throw new ExecutionException("ALGORITHM_NOT_FOUND: stub has no help for '" + algorithmId + "'");
        }
        return help;
    }

    @Override
    public List<RawPluginEntry> listPlugins() {
        return List.of();
    }

    @Override
    public void enablePlugin(String pluginId) {
        enabledPlugins.add(pluginId);
        if (afterEnable != null) {
            afterEnable.run();
        }
    }

    @Override
    public RawExecutionResult execute(String algorithmId, Map<String, Object> parameters) {
        executeCalls.add(new ExecuteCall(algorithmId,
                Collections.unmodifiableMap(new LinkedHashMap<>(parameters))));
        RuntimeException failure = executeFailures.get(algorithmId);
        if (failure != null) {
            throw failure;
        }
        RawExecutionResult configured = results.get(algorithmId);
        if (configured != null) {
            return configured;
        }
        return new RawExecutionResult(profile.id(), algorithmId, true, 0, false,
                Map.of("OUTPUT", "out-default"), "{\"results\":{}}", "", 5, null);
    }

    @Override
    public void close() {
    }
}
