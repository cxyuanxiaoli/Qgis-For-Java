package org.lzz.qgis.runtime.pyqgis;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawEnvironmentVersions;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawOutput;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.lzz.qgis.runtime.api.QgisRuntime;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/** Runtime backed by long-lived PyQGIS worker processes; independent from qgis_process. */
public final class PyQgisRuntime implements QgisRuntime {

    private static final Duration DEFAULT_STARTUP_TIMEOUT = Duration.ofSeconds(60);
    private static final String WORKER_SCRIPT_RESOURCE = "/org/lzz/qgis/runtime/pyqgis/qgis_worker.py";

    private static Path cachedWorkerScript;

    private final PyQgisProfile profile;
    private final PyQgisLaunch launch;
    private final Path workerScript;
    private final Duration startupTimeout;
    private final Duration queueTimeout;
    private final Duration closeGrace;
    private final Set<String> environmentBlocklist;
    private final RuntimeLog log;
    private final Object lifecycleLock = new Object();
    private volatile PyQgisPool pool;
    private volatile boolean closed;

    public PyQgisRuntime(PyQgisRuntimeProperties properties) {
        PyQgisRuntimeProperties effective = properties == null ? PyQgisRuntimeProperties.defaults() : properties;
        PyQgisLaunch resolvedLaunch = PyQgisEnvironment.resolve(effective);
        Path resolvedWorkerScript = extractWorkerScript();

        PyQgisProfile resolvedProfile = effective.profile();
        Duration resolvedStartupTimeout = effective.startupTimeout() == null
                ? DEFAULT_STARTUP_TIMEOUT
                : effective.startupTimeout();

        this.profile = resolvedProfile;
        this.launch = resolvedLaunch;
        this.workerScript = resolvedWorkerScript;
        this.startupTimeout = resolvedStartupTimeout;
        this.queueTimeout = effective.queueTimeout();
        this.closeGrace = effective.closeGrace();
        this.environmentBlocklist = effective.environmentBlocklist();
        this.log = new RuntimeLog(effective.logging(), resolvedProfile.id());
        this.pool = createPool(resolvedProfile, resolvedLaunch, resolvedWorkerScript, resolvedStartupTimeout,
                queueTimeout, closeGrace, environmentBlocklist, log);
        log.info("event=init python=" + resolvedLaunch.python()
                + " poolSize=" + resolvedProfile.poolSize()
                + " startupTimeoutMs=" + resolvedStartupTimeout.toMillis()
                + " timeoutMs=" + resolvedProfile.timeout().toMillis());
    }

    @Override
    public PyQgisProfile profile() {
        return profile;
    }

    @Override
    public List<RawProviderEntry> listProviders() {
        requireOpen();
        Map<String, Object> result = pool.request("providers", Map.of());
        Object rawProviders = result.get("providers");
        if (!(rawProviders instanceof List<?> list)) {
            throw new ExecutionException("PROTOCOL_ERROR: worker 'providers' result has no providers array");
        }
        List<RawProviderEntry> providers = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> raw)) {
                continue;
            }
            providers.add(rawProviderEntry(stringKeyMap(raw)));
        }
        return List.copyOf(providers);
    }

    @Override
    public List<RawAlgorithmEntry> listAlgorithms() {
        return listAlgorithms(Set.of());
    }

    /** Lists algorithms excluding the given provider ids; filtering happens inside the worker. */
    @Override
    public List<RawAlgorithmEntry> listAlgorithms(Set<String> excludedProviders) {
        requireOpen();
        Set<String> excluded = normalizeExcludedProviders(excludedProviders);
        Map<String, Object> fields = Map.of();
        if (!excluded.isEmpty()) {
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("excludedProviders", List.copyOf(excluded));
            fields = request;
        }
        Map<String, Object> result = pool.request("list", fields);
        Object rawAlgorithms = result.get("algorithms");
        if (!(rawAlgorithms instanceof List<?> list)) {
            throw new ExecutionException("PROTOCOL_ERROR: worker 'list' result has no algorithms array");
        }
        List<RawAlgorithmEntry> entries = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> raw)) {
                continue;
            }
            Map<String, Object> entry = stringKeyMap(raw);
            entries.add(new RawAlgorithmEntry(
                    text(entry.get("algorithmId")),
                    text(entry.get("provider")),
                    text(entry.get("name")),
                    text(entry.get("group")),
                    text(entry.get("description")),
                    stringList(entry.get("tags")),
                    Boolean.TRUE.equals(entry.get("deprecated")),
                    Boolean.TRUE.equals(entry.get("canCancel")),
                    Boolean.TRUE.equals(entry.get("hasKnownIssues")),
                    nullableText(entry.get("helpUrl")),
                    Boolean.TRUE.equals(entry.get("requiresMatchingCrs"))));
        }
        return List.copyOf(entries);
    }

    @Override
    public RawAlgorithmHelp getAlgorithmHelp(String algorithmId) {
        requireText(algorithmId, "algorithmId");
        requireOpen();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("algorithmId", algorithmId);
        Map<String, Object> result = pool.request("help", fields);

        List<RawParameter> parameters = new ArrayList<>();
        if (result.get("parameters") instanceof List<?> rawParameters) {
            for (Object item : rawParameters) {
                if (!(item instanceof Map<?, ?> raw)) {
                    continue;
                }
                Map<String, Object> parameter = stringKeyMap(raw);
                parameters.add(new RawParameter(
                        text(parameter.get("name")),
                        text(parameter.get("type")),
                        text(parameter.get("description")),
                        Boolean.TRUE.equals(parameter.get("required")),
                        parameter.get("defaultValue"),
                        stringList(parameter.get("enumValues")),
                        Boolean.TRUE.equals(parameter.get("advanced")),
                        Boolean.TRUE.equals(parameter.get("destination")),
                        stringList(parameter.get("acceptableValues")),
                        rawMap(parameter.get("metadata")),
                        rawMap(parameter.get("rawDefinition")),
                        text(parameter.get("typeName")),
                        text(parameter.get("typeDescription"))));
            }
        }
        List<RawOutput> outputs = new ArrayList<>();
        if (result.get("outputs") instanceof List<?> rawOutputs) {
            for (Object item : rawOutputs) {
                if (!(item instanceof Map<?, ?> raw)) {
                    continue;
                }
                Map<String, Object> output = stringKeyMap(raw);
                outputs.add(new RawOutput(
                        text(output.get("name")),
                        text(output.get("description")),
                        text(output.get("type"))));
            }
        }
        String helpId = text(result.get("algorithmId"));
        return new RawAlgorithmHelp(
                helpId.isBlank() ? algorithmId : helpId,
                text(result.get("name")),
                text(result.get("group")),
                text(result.get("description")),
                parameters,
                outputs,
                stringList(result.get("tags")),
                Boolean.TRUE.equals(result.get("deprecated")),
                Boolean.TRUE.equals(result.get("canCancel")),
                Boolean.TRUE.equals(result.get("hasKnownIssues")),
                nullableText(result.get("helpUrl")),
                Boolean.TRUE.equals(result.get("requiresMatchingCrs")),
                stringList(result.get("documentationFlags")),
                rawProviderEntry(rawMap(result.get("providerDetails"))),
                rawEnvironmentVersions(rawMap(result.get("versions"))));
    }

    @Override
    public RawExecutionResult execute(String algorithmId, Map<String, Object> parameters) {
        requireText(algorithmId, "algorithmId");
        requireOpen();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("algorithmId", algorithmId);
        fields.put("parameters", normalizeParameters(parameters));
        Map<String, Object> result = pool.request("execute", fields);

        boolean success = Boolean.TRUE.equals(result.get("success"));
        Map<String, Object> outputs = result.get("outputs") instanceof Map<?, ?> raw
                ? stringKeyMap(raw)
                : Map.of();
        String errorMessage = result.get("errorMessage") == null ? null : String.valueOf(result.get("errorMessage"));
        long durationMs = result.get("durationMs") instanceof Number number ? number.longValue() : 0L;
        return new RawExecutionResult(profile.id(), algorithmId, success, success ? 0 : 1, false, outputs,
                "", "", durationMs, errorMessage);
    }

    /** Replaces the worker pool with fresh workers so the next request re-runs QGIS initialization.
         * In-flight requests on old workers fail; the runtime stays open and usable. */
    public void restart() {
        PyQgisPool oldPool;
        synchronized (lifecycleLock) {
            if (closed) {
                throw new ExecutionException("RUNTIME_CLOSED: runtime has been closed");
            }
            log.info("event=restart");
            PyQgisPool fresh = createPool(profile, launch, workerScript, startupTimeout,
                    queueTimeout, closeGrace, environmentBlocklist, log);
            oldPool = pool;
            pool = fresh;
        }
        if (oldPool != null) {
            oldPool.forceClose();
        }
    }

    @Override
    public void close() {
        PyQgisPool current;
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
            log.info("event=close");
            current = pool;
            pool = null;
        }
        if (current != null) {
            current.close();
        }
    }

    private static PyQgisPool createPool(
            PyQgisProfile profile,
            PyQgisLaunch launch,
            Path workerScript,
            Duration startupTimeout,
            Duration queueTimeout,
            Duration closeGrace,
            Set<String> environmentBlocklist,
            RuntimeLog log) {
        Duration requestTimeout = profile.timeout();
        Supplier<PyQgisWorker> factory = () -> new PyQgisWorker(
                List.of(launch.python().toString(), "-u", workerScript.toString()),
                launch.environment(),
                requestTimeout,
                startupTimeout,
                environmentBlocklist);
        return new PyQgisPool(profile.poolSize(), factory, queueTimeout, closeGrace, log);
    }

    private void requireOpen() {
        if (closed) {
            throw new ExecutionException("RUNTIME_CLOSED: runtime has been closed");
        }
    }

    private static synchronized Path extractWorkerScript() {
        if (cachedWorkerScript != null && Files.isRegularFile(cachedWorkerScript)) {
            return cachedWorkerScript;
        }
        try (InputStream in = PyQgisRuntime.class.getResourceAsStream(WORKER_SCRIPT_RESOURCE)) {
            if (in == null) {
                throw new ExecutionException("WORKER_SCRIPT_MISSING: classpath resource not found: "
                        + WORKER_SCRIPT_RESOURCE);
            }
            Path file = Files.createTempFile("qgis_worker_", ".py");
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            file.toFile().deleteOnExit();
            cachedWorkerScript = file.toAbsolutePath().normalize();
            return cachedWorkerScript;
        } catch (IOException e) {
            throw new ExecutionException("WORKER_SCRIPT_FAILED: could not extract PyQGIS worker script: "
                    + e.getMessage(), e);
        }
    }

    private static RawProviderEntry rawProviderEntry(Map<String, Object> entry) {
        if (entry.isEmpty()) {
            return RawProviderEntry.EMPTY;
        }
        Object rawVersion = entry.get("version");
        return new RawProviderEntry(
                text(entry.get("providerId")),
                text(entry.get("name")),
                text(entry.get("longName")),
                rawVersion == null ? null : String.valueOf(rawVersion),
                Boolean.TRUE.equals(entry.get("active")),
                Boolean.TRUE.equals(entry.get("canBeActivated")),
                entry.get("algorithmCount") instanceof Number number ? number.intValue() : 0,
                nullableText(entry.get("defaultRasterFileExtension")),
                nullableText(entry.get("defaultVectorFileExtension")),
                stringList(entry.get("supportedOutputRasterExtensions")),
                stringList(entry.get("supportedOutputVectorExtensions")),
                stringList(entry.get("supportedOutputTableExtensions")),
                Boolean.TRUE.equals(entry.get("supportsNonFileBasedOutput")));
    }

    private static RawEnvironmentVersions rawEnvironmentVersions(Map<String, Object> entry) {
        if (entry.isEmpty()) {
            return RawEnvironmentVersions.EMPTY;
        }
        return new RawEnvironmentVersions(
                nullableText(entry.get("qgisVersion")),
                nullableText(entry.get("qgisCodeRevision")),
                nullableText(entry.get("qtVersion")),
                nullableText(entry.get("pythonVersion")),
                nullableText(entry.get("gdalVersion")),
                nullableText(entry.get("geosVersion")),
                nullableText(entry.get("projVersion")));
    }

    private static String nullableText(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? null : text;
    }

    private static Set<String> normalizeExcludedProviders(Set<String> excludedProviders) {
        if (excludedProviders == null || excludedProviders.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String provider : excludedProviders) {
            if (provider == null || provider.isBlank()) {
                throw new ExecutionException("PARAM_INVALID: excludedProviders must not contain null or blank values");
            }
            normalized.add(provider);
        }
        return Collections.unmodifiableSet(normalized);
    }

    private static Map<String, Object> normalizeParameters(Map<String, Object> parameters) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        if (parameters == null) {
            return normalized;
        }
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            Object value = entry.getValue();
            normalized.put(entry.getKey(), value instanceof Path path ? path.toString() : value);
        }
        return normalized;
    }

    private static Map<String, Object> rawMap(Object value) {
        return value instanceof Map<?, ?> raw ? stringKeyMap(raw) : Map.of();
    }

    private static Map<String, Object> stringKeyMap(Map<?, ?> raw) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            result.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return result;
    }

    private static List<String> stringList(Object value) {
        List<String> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                result.add(text(item));
            }
        }
        return result;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new ExecutionException("PARAM_INVALID: " + name + " must not be blank");
        }
        Objects.requireNonNull(value);
    }
}
