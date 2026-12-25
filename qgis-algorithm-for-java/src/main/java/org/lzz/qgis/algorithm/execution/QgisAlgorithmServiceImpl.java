package org.lzz.qgis.algorithm.execution;

import org.lzz.qgis.algorithm.AlgorithmDetails;
import org.lzz.qgis.algorithm.AlgorithmDetailsMapper;
import org.lzz.qgis.algorithm.AlgorithmException;
import org.lzz.qgis.algorithm.AlgorithmMapper;
import org.lzz.qgis.algorithm.AlgorithmOptions;
import org.lzz.qgis.algorithm.AlgorithmSummary;
import org.lzz.qgis.algorithm.QgisAlgorithmService;
import org.lzz.qgis.algorithm.catalog.AlgorithmCatalog;
import org.lzz.qgis.algorithm.catalog.CatalogSynchronizer;
import org.lzz.qgis.algorithm.catalog.HelpMetadataParser;
import org.lzz.qgis.algorithm.descriptor.OutputDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.runtime.api.PluginManagementRuntime;
import org.lzz.qgis.runtime.api.QgisRuntime;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** Aggregates multiple runtimes into one de-duplicated catalog; help details are cached per (runtimeId, algorithmId). */
public final class QgisAlgorithmServiceImpl implements QgisAlgorithmService {

    private final Map<String, QgisRuntime> runtimes;
    private final Map<String, AlgorithmExecutor> executors;
    private final AlgorithmOptions options;
    private final CatalogSynchronizer synchronizer;
    private final Object refreshLock = new Object();
    private final AtomicReference<AlgorithmCatalog> catalog = new AtomicReference<>(AlgorithmCatalog.empty());
    private final ConcurrentHashMap<MetadataKey, AlgorithmDetails> metadataCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<MetadataKey, CompletableFuture<AlgorithmDetails>> metadataLoads =
            new ConcurrentHashMap<>();
    private final AtomicLong metadataGeneration = new AtomicLong();

    public QgisAlgorithmServiceImpl(QgisRuntime runtime) {
        this(Map.of(Objects.requireNonNull(runtime, "runtime").profile().id(), runtime));
    }

    public QgisAlgorithmServiceImpl(List<QgisRuntime> runtimes) {
        this(byProfileId(Objects.requireNonNull(runtimes, "runtimes")));
    }

    public QgisAlgorithmServiceImpl(Map<String, ? extends QgisRuntime> runtimes) {
        this(runtimes, AlgorithmOptions.defaults());
    }

    public QgisAlgorithmServiceImpl(Map<String, ? extends QgisRuntime> runtimes, AlgorithmOptions options) {
        Objects.requireNonNull(runtimes, "runtimes");
        if (runtimes.isEmpty()) {
            throw new IllegalArgumentException("at least one runtime is required");
        }
        Map<String, QgisRuntime> copy = new LinkedHashMap<>();
        Map<String, AlgorithmExecutor> createdExecutors = new LinkedHashMap<>();
        for (Map.Entry<String, ? extends QgisRuntime> entry : runtimes.entrySet()) {
            String id = entry.getKey();
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("runtimeId must not be blank");
            }
            QgisRuntime runtime = Objects.requireNonNull(entry.getValue(), "runtime for " + id);
            if (copy.putIfAbsent(id, runtime) != null) {
                throw new IllegalArgumentException("duplicate runtimeId: " + id);
            }
            createdExecutors.put(id, new AlgorithmExecutor(runtime));
        }
        this.runtimes = Map.copyOf(copy);
        this.executors = Map.copyOf(createdExecutors);
        this.options = options == null ? AlgorithmOptions.defaults() : options;
        this.synchronizer = new CatalogSynchronizer(this.options);
        if (!this.options.lazySync()) {
            refreshAll();
        }
    }

    public AlgorithmOptions options() {
        return options;
    }

    @Override
    public List<AlgorithmSummary> listAlgorithms() {
        return catalog.get().list();
    }

    @Override
    public <T> List<T> listAlgorithms(AlgorithmMapper<T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        List<T> result = new ArrayList<>();
        for (AlgorithmSummary summary : catalog.get().list()) {
            T mapped = mapper.map(summary);
            if (mapped != null) {
                result.add(mapped);
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public Set<String> availableRuntimes(String algorithmId) {
        return catalog.get().find(algorithmId)
                .map(AlgorithmSummary::availableRuntimes)
                .orElse(Set.of());
    }

    @Override
    public AlgorithmDetails getAlgorithm(String algorithmId) {
        AlgorithmSummary summary = requireSummary(algorithmId);
        return ensureMetadata(defaultRuntime(summary), summary);
    }

    @Override
    public AlgorithmDetails getAlgorithm(String runtimeId, String algorithmId) {
        requireRuntime(runtimeId);
        AlgorithmSummary summary = requireSummary(algorithmId);
        requireAvailable(summary, runtimeId);
        return ensureMetadata(runtimeId, summary);
    }

    @Override
    public <T> T getAlgorithm(String algorithmId, AlgorithmDetailsMapper<T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return mapper.map(getAlgorithm(algorithmId));
    }

    @Override
    public <T> T getAlgorithm(String runtimeId, String algorithmId, AlgorithmDetailsMapper<T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return mapper.map(getAlgorithm(runtimeId, algorithmId));
    }

    @Override
    public ExecutionResult execute(ExecutionRequest request) {
        Objects.requireNonNull(request, "request");
        String runtimeId = request.runtimeId();
        requireRuntime(runtimeId);
        AlgorithmSummary summary = requireSummary(request.algorithmId());
        requireAvailable(summary, runtimeId);
        AlgorithmDetails details = ensureMetadata(runtimeId, summary);
        return executors.get(runtimeId).execute(runtimeId, details, request.parameters());
    }

    @Override
    public void refresh() {
        synchronized (refreshLock) {
            catalog.set(synchronizer.sync(catalog.get(), runtimes, false));
        }
    }

    @Override
    public void refreshAll() {
        synchronized (refreshLock) {
            catalog.set(synchronizer.sync(catalog.get(), runtimes, true));
        }
    }

    @Override
    public void refreshMetadata() {
        synchronized (refreshLock) {
            metadataGeneration.incrementAndGet();
            metadataCache.clear();
            metadataLoads.clear();
        }
    }

    @Override
    public void enablePluginAndRefresh(String runtimeId, String pluginId) {
        QgisRuntime runtime = runtimes.get(runtimeId);
        if (runtime == null) {
            throw new AlgorithmException("RUNTIME_NOT_FOUND: runtime '" + runtimeId
                    + "' is not registered; available=" + runtimes.keySet());
        }
        if (!(runtime instanceof PluginManagementRuntime pluginRuntime)) {
            throw new AlgorithmException("PLUGIN_MANAGEMENT_UNSUPPORTED: runtime '" + runtimeId
                    + "' does not support plugin management");
        }
        pluginRuntime.enablePlugin(pluginId);
        refresh();
    }

    @Override
    public void close() {
    }

    private AlgorithmSummary requireSummary(String algorithmId) {
        if (algorithmId == null || algorithmId.isBlank()) {
            throw new AlgorithmException("ALGORITHM_NOT_FOUND: algorithm id must not be blank");
        }
        return catalog.get().find(algorithmId)
                .orElseThrow(() -> new AlgorithmException("ALGORITHM_NOT_FOUND: algorithm '"
                        + algorithmId + "' is not in the catalog"));
    }

    private void requireRuntime(String runtimeId) {
        if (runtimeId == null || runtimeId.isBlank() || !runtimes.containsKey(runtimeId)) {
            throw new AlgorithmException("RUNTIME_NOT_FOUND: runtime '" + runtimeId
                    + "' is not registered; available=" + runtimes.keySet());
        }
    }

    private static void requireAvailable(AlgorithmSummary summary, String runtimeId) {
        if (!summary.availableRuntimes().contains(runtimeId)) {
            throw new AlgorithmException("ALGORITHM_NOT_AVAILABLE: algorithm '" + summary.algorithmId()
                    + "' is not available in runtime '" + runtimeId
                    + "'; available runtimes=" + summary.availableRuntimes());
        }
    }

    private static String defaultRuntime(AlgorithmSummary summary) {
        return summary.availableRuntimes().stream()
                .sorted()
                .findFirst()
                .orElseThrow(() -> new AlgorithmException("ALGORITHM_NOT_AVAILABLE: algorithm '"
                        + summary.algorithmId() + "' is not available in any runtime"));
    }

    private AlgorithmDetails ensureMetadata(String runtimeId, AlgorithmSummary summary) {
        long generation = metadataGeneration.get();
        MetadataKey key = new MetadataKey(runtimeId, summary.algorithmId(), generation);
        AlgorithmDetails cached = metadataCache.get(key);
        if (cached != null) {
            return cached;
        }
        CompletableFuture<AlgorithmDetails> created = new CompletableFuture<>();
        CompletableFuture<AlgorithmDetails> existing = metadataLoads.putIfAbsent(key, created);
        if (existing != null) {
            return awaitMetadata(existing, key);
        }
        try {
            RawAlgorithmHelp help = runtimes.get(runtimeId).getAlgorithmHelp(summary.algorithmId());
            List<ParameterDescriptor> parameters = HelpMetadataParser.parseParameters(help);
            List<OutputDescriptor> outputs = HelpMetadataParser.parseOutputs(help);
            AlgorithmDetails details = new AlgorithmDetails(
                    summary.withDisplay(help.name(), help.group(), help.description()),
                    parameters,
                    outputs,
                    help.documentationFlags(),
                    HelpMetadataParser.parseProvider(help.providerDetails()),
                    HelpMetadataParser.parseVersions(help.versions()));
            if (metadataGeneration.get() == generation) {
                metadataCache.put(key, details);
            }
            created.complete(details);
            return details;
        } catch (RuntimeException e) {
            created.completeExceptionally(e);
            throw e;
        } finally {
            metadataLoads.remove(key, created);
        }
    }

    private static AlgorithmDetails awaitMetadata(CompletableFuture<AlgorithmDetails> future, MetadataKey key) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AlgorithmException("INTERRUPTED: interrupted while waiting for help metadata of '"
                    + key.algorithmId() + "'", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AlgorithmException("HELP_FAILED: could not load help metadata for '" + key.algorithmId()
                    + "': " + cause.getMessage(), cause);
        }
    }

    private static Map<String, QgisRuntime> byProfileId(List<QgisRuntime> runtimes) {
        Map<String, QgisRuntime> result = new LinkedHashMap<>();
        for (QgisRuntime runtime : runtimes) {
            String id = runtime.profile().id();
            if (result.putIfAbsent(id, runtime) != null) {
                throw new IllegalArgumentException("duplicate runtime profile id: " + id);
            }
        }
        return result;
    }

    private record MetadataKey(String runtimeId, String algorithmId, long generation) {
    }
}
