# qgis-runtime-for-java Public API

English | [简体中文](QGIS_RUNTIME.md)

This document defines the public API of the `qgis-runtime-for-java` module, including public classes, interfaces, configuration options and behavioral contracts. Package-private implementations (environment discovery, process pools, process runners, the Python worker client, environment injection utilities, etc.) are not part of the public API and are not covered here.

Document language: English.

## 1. Package Structure and Version

| Package | Public types | Description |
|---|---|---|
| `org.lzz.qgis.runtime.api` | `QgisRuntime`, `PluginManagementRuntime`, `RuntimeProfile`, `ExecutionException` | Backend-agnostic public contract interfaces and exception |
| `org.lzz.qgis.runtime.raw` | `RawProviderEntry`, `RawAlgorithmEntry`, `RawAlgorithmHelp`, `RawParameter`, `RawOutput`, `RawPluginEntry`, `RawExecutionResult` | Backend-agnostic raw data models |
| `org.lzz.qgis.runtime.qgisprocess` | `QgisProcessRuntime`, `QgisProcessProfile`, `QgisProcessRuntimeProperties` | `qgis_process` short-process backend |
| `org.lzz.qgis.runtime.pyqgis` | `PyQgisRuntime`, `PyQgisRuntimeProperties`, `PyQgisProfile` | Resident PyQGIS worker backend |

- Baseline: Java 21.
- Current version: `1.0.0`.
- Each Runtime instance corresponds to exactly one Profile and one homogeneous process pool; create multiple Runtime instances when multiple startup configurations are needed.
- The two backends are independent and share only the `api` and `raw` package contracts; GDAL capabilities live in the separate `gdal-runtime-for-java` module; `qgis-algorithm-for-java` depends on the runtime's public API.

## 2. General Conventions

### 2.1 Thread Safety and Blocking Semantics

- All Runtime instances, Profiles and Properties objects are immutable after construction; methods can be shared across threads.
- `listAlgorithms`, `getAlgorithmHelp`, `listPlugins`, `enablePlugin` and `execute` are **synchronous blocking** calls: the calling thread waits for the child process/worker to return or time out.
- The concurrency limit is controlled by `poolSize`; when reached, caller threads wait on a fair semaphore, and wait time is **not counted** in the per-execution timeout. `queueTimeout` bounds queueing (throws `QUEUE_TIMEOUT`). Each Runtime instance maintains only one homogeneous process pool; `poolSize` is the concurrency limit of that instance.
- Both backends support `closeGrace`: `close()` first rejects new requests and waits up to the grace period for in-flight tasks; without it, `close()` does not wait. `PyQgisRuntime.restart()` always terminates old workers immediately.
- Sensitive inherited environment variables are filtered by a blocklist (`environmentBlocklist`, defaults include `*_TOKEN`, `*_SECRET`, `*_PASSWORD`, `*_API_KEY`, `AWS_SECRET_ACCESS_KEY`, `GITHUB_TOKEN` patterns), then the launch environment is applied on top.
- When the calling thread is interrupted: calls waiting for a pool permit or a result throw `ExecutionException` (prefix `INTERRUPTED`); a running external process is terminated.

### 2.2 Runtime Status Logging

- `QgisProcessRuntimeProperties.Builder.logging(boolean)` and `PyQgisRuntimeProperties.Builder.logging(boolean)` control status monitoring logging for that Runtime instance; the default is `false` (no status logs when disabled).
- When enabled, structured `key=value` events are emitted at `INFO` level via the JDK `System.Logger`, with logger names `org.lzz.qgis.runtime.qgisprocess` and `org.lzz.qgis.runtime.pyqgis` respectively, and messages prefixed with `[<profileId>]`; hosts can consume them through JUL configuration.
- Monitored events include: `init` (resolved executable and pool parameters), `acquired` (queue wait), `command` / `request` (duration, exit code, timeout), `worker_start` / `worker_discard`, `error`, `restart`, `close`.
- Logs contain only identifiers, paths, durations, exit codes and error-code prefixes; environment variable values, stdin content and algorithm parameter values are never logged.
- Environment discovery and catalog sync `WARNING` logs are not controlled by this switch and are always emitted through their respective `System.Logger`.

### 2.3 Failure Semantics and Exception Prefixes

The Runtime throws a single public exception `ExecutionException` (a subclass of `RuntimeException`) with message format `CODE: detail...`; callers can classify errors by prefix. Algorithm/command failures are distinguished from infrastructure failures as follows:

- `qgis_process` / PyQGIS backends: non-zero exit or internal algorithm failure in `execute` is preferably returned via `RawExecutionResult.success()==false`; startup failure, timeout, protocol error and parameter errors throw `ExecutionException`.
- GDAL runtime (standalone module): non-zero exit codes and timeouts are returned via `GdalCmdResult`; only infrastructure problems (environment, parameters, tools, startup, shutdown, interruption) throw `GdalException`.

Common error prefixes are listed in Section 8.

### 2.4 Provider Exclusion

`QgisRuntime.listAlgorithms(Set<String> excludedProviders)` is overridden in both the `qgis_process` and PyQGIS backends to filter early:

- `excludedProviders == null` or an empty set: equivalent to the full list (same as the single-argument overload).
- Provider ids match `RawAlgorithmEntry.provider()` exactly (case-sensitive).
- A `null` or blank string in the set throws `ExecutionException("PARAM_INVALID: ...")`.
- No extra processes/requests are added; `qgis_process` uses streaming parsing to skip the JSON subtrees of excluded providers, while the PyQGIS worker filters before building the response.

### 2.5 Parameter Encoding

- `qgis_process` `execute(algorithmId, parameters)` serializes `parameters` as `{"inputs":{...}}` and writes it to the child process's stdin; `parameters == null` is treated as an empty map; `java.nio.file.Path` values are converted to strings only at the top level. The runtime performs no business validation such as required/enum checks (that is done by the algorithm layer's `QgisAlgorithmService`).
- PyQGIS `execute` sends `parameters` as a JSON object with the request; the worker validates required parameters, unknown parameters, enums, booleans/numbers, etc., and throws `ExecutionException` on validation failure (prefix `PARAM_*`, `ALGORITHM_NOT_FOUND`, etc.).
- Commands are always passed as argument lists to `ProcessBuilder`, never through a shell.

### 2.6 Resources and Output Limits

- The minimum per-execution timeout is 1 ms; timeouts or interruptions terminate the process tree/worker.
- `qgis_process`/GDAL child process stdout and stderr keep at most the last 8 MB per stream; on truncation the string starts with `[output truncated]\n` and remaining data continues to be read and discarded.
- PyQGIS worker: the protocol frame limit is 8M characters, the unread frame queue limit is 16, and only the last 4000 characters of stderr are kept.
- Captured `qgis_process`/GDAL stdout and stderr are first decoded strictly as UTF-8; on invalid bytes the decoder falls back to the JVM `native.encoding` charset, and if that charset is unavailable, to UTF-8 with replacement. The PyQGIS worker's JSON Lines protocol streams are UTF-8 encoded/decoded. Stdin written to child processes is always UTF-8.
- `close()` is idempotent; calls to related methods after close throw `RUNTIME_CLOSED`.

---

## 3. `org.lzz.qgis.runtime.api`

### 3.1 `QgisRuntime`

```java
public interface QgisRuntime extends AutoCloseable {
    RuntimeProfile profile();
    List<RawProviderEntry> listProviders();
    List<RawAlgorithmEntry> listAlgorithms();
    default List<RawAlgorithmEntry> listAlgorithms(Set<String> excludedProviders);
    RawAlgorithmHelp getAlgorithmHelp(String algorithmId);
    RawExecutionResult execute(String algorithmId, Map<String, Object> parameters);
    @Override void close();
}
```

| Method | Description | Failures/exceptions |
|---|---|---|
| `profile()` | Returns the single immutable Profile of this Runtime (`RuntimeProfile` view, in-memory only) | Throws nothing |
| `listProviders()` | Returns all Providers currently visible to this Profile (provider id, name, version, activation state and algorithm count) | Same Profile/backend exceptions as `listAlgorithms`; `PROTOCOL_ERROR` (invalid backend response structure) |
| `listAlgorithms()` | Returns the raw algorithm entries currently available to this Profile | `RUNTIME_CLOSED`; backend failures may throw `EXEC_TIMEOUT`/`PROCESS_FAILED`/`PROTOCOL_ERROR`/`SPAWN_FAILED`/`WORKER_CRASHED`, etc. |
| `listAlgorithms(excludedProviders)` | Returns the algorithm list with the specified providers excluded; the default implementation validates the set, calls the single-argument method and filters; both built-in backends apply early-filtering optimizations | As above, plus `PARAM_INVALID` (set contains null/blank) |
| `getAlgorithmHelp(algorithmId)` | Returns raw parameter/output metadata of an algorithm | `PARAM_INVALID` (blank or malformed algorithmId), `EXEC_TIMEOUT`, `PROCESS_FAILED`/`PROTOCOL_ERROR`/`ALGORITHM_NOT_FOUND`, etc. |
| `execute(algorithmId, parameters)` | Executes an algorithm synchronously and returns a raw result | Algorithm failure returns a result with `success=false`; infrastructure failures throw, see 2.3 |
| `close()` | Closes the Runtime; idempotent | Throws nothing (internal cleanup errors are ignored) |

Notes:

- The default implementation of `listAlgorithms` is intended for custom `QgisRuntime` implementations; unless overridden, exclusion is performed by full filtering on the Java side.
- The interface itself contains no plugin management methods; see `PluginManagementRuntime` for plugin capabilities.
- See 2.1 for thread safety and blocking semantics.

### 3.2 `PluginManagementRuntime`

```java
public interface PluginManagementRuntime extends QgisRuntime {
    List<RawPluginEntry> listPlugins();
    void enablePlugin(String pluginId);
}
```

| Method | Description | Failures/exceptions |
|---|---|---|
| `listPlugins()` | Returns the plugin list parsed from `plugins --json` under this Profile (`loaded` reflects the QGIS configuration enable state, not whether the plugin actually participates in Processing under `--skip-loading-plugins`) | Same Profile/backend exceptions as `QgisRuntime` |
| `enablePlugin(pluginId)` | Calls `qgis_process plugins enable <pluginId>`, modifying the current user's QGIS configuration | `PARAM_INVALID` (invalid pluginId), `EXEC_TIMEOUT`, `PROCESS_FAILED` |

Currently only `QgisProcessRuntime` implements this interface; `PyQgisRuntime` does not.

### 3.3 `RuntimeProfile`

```java
public interface RuntimeProfile {
    String id();
    String description();
    int poolSize();
    Duration timeout();
}
```

The minimal read-only view shared by all backend Profiles, used as the unified return type of `QgisRuntime.profile()`; backend-specific startup configuration lives on each Profile type.

### 3.4 `ExecutionException`

```java
public class ExecutionException extends RuntimeException {
    public ExecutionException(String message);
    public ExecutionException(String message, Throwable cause);
}
```

The unified infrastructure/protocol exception thrown by the runtime layer; the first segment of the message is the error-code prefix, e.g. `EXEC_TIMEOUT: ...`.

---

## 4. `org.lzz.qgis.runtime.raw`

Backend-agnostic raw data models used in the method signatures of `QgisRuntime` and `PluginManagementRuntime`; callers import the types from this package as needed.

**Cross-backend consistency contract**: the `qgis_process` and PyQGIS backends use the same model and semantics for the same field and produce the same value where possible; values a backend cannot report are represented as `false`, an empty list or `null`, never as missing fields or custom extension fields.

### 4.1 Raw Data Models

#### `RawAlgorithmEntry`

```java
public record RawAlgorithmEntry(
        String algorithmId,
        String provider,
        String name,
        String group,
        String description,
        List<String> tags,
        boolean deprecated,
        boolean canCancel,
        boolean hasKnownIssues,
        String helpUrl,
        boolean requiresMatchingCrs) { ... }
```

| Field | Description |
|---|---|
| `algorithmId` | Algorithm id, e.g. `native:buffer` |
| `provider` | Provider id, e.g. `native`, `gdal`, `grass`, `qgis` or a third-party plugin provider |
| `name` / `group` / `description` | Display name, group, short description (from the backend's `short_description` or `shortDescription()`) |
| `tags` | Tag list; copied and immutable at construction; `null` normalized to an empty list |
| `deprecated` | Deprecation flag (QGIS `FlagDeprecated` / JSON `deprecated`) |
| `canCancel` | Whether cancellation is supported (`FlagCanCancel` / JSON `can_cancel`) |
| `hasKnownIssues` | Whether known issues exist (`FlagKnownIssues` / JSON `has_known_issues`) |
| `helpUrl` | Documentation URL; `null` when not provided by the backend or blank |
| `requiresMatchingCrs` | Whether matching input layer CRS is required (`FlagRequiresMatchingCrs` / JSON `requires_matching_crs`) |


#### `RawProviderEntry`

```java
public record RawProviderEntry(
        String providerId,
        String name,
        String longName,
        String version,
        boolean active,
        boolean canBeActivated,
        int algorithmCount,
        String defaultRasterFileExtension,
        String defaultVectorFileExtension,
        List<String> supportedOutputRasterExtensions,
        List<String> supportedOutputVectorExtensions,
        List<String> supportedOutputTableExtensions,
        boolean supportsNonFileBasedOutput) { ... }
```

| Field | Description |
|---|---|
| `providerId` | Provider id, consistent with the algorithm id prefix and `RawAlgorithmEntry.provider()` |
| `name` / `longName` | Provider short and long names (the long name usually includes the version, e.g. `GDAL (3.13.3)`); falls back to `name` when `longName` is missing |
| `version` | Provider version; `qgis_process` can report the version of some providers (e.g. `grass` `8.5.0`); on PyQGIS 3.44 there is no API and the value is `null` |
| `active` | Whether the Provider is active |
| `canBeActivated` | Whether QGIS allows activating the Provider |
| `algorithmCount` | Number of algorithms exposed by the Provider (excluding `FlagNotAvailableInStandaloneTool` algorithms); `0` when embedded in `RawAlgorithmHelp.providerDetails()` (help responses contain no count) |
| `defaultRasterFileExtension` / `defaultVectorFileExtension` | Default raster/vector output extensions, e.g. `tif`, `gpkg`; `null` when not provided |
| `supportedOutputRasterExtensions` | Supported raster output extensions; immutable |
| `supportedOutputVectorExtensions` | Supported vector output extensions; immutable |
| `supportedOutputTableExtensions` | Supported table output extensions; immutable |
| `supportsNonFileBasedOutput` | Whether non-file-based output (e.g. in-memory layers) is allowed |

Provides the placeholder constant `RawProviderEntry.EMPTY`.

The provider list follows the backend's return order (`qgis_process`: order of providers in the JSON; PyQGIS backend: lexicographic by `providerId`); the provider sets may differ between backends (for example, the PyQGIS Registry additionally contains an empty `project` Provider that `qgis_process list` does not output).

#### `RawEnvironmentVersions`

```java
public record RawEnvironmentVersions(
        String qgisVersion,
        String qgisCodeRevision,
        String qtVersion,
        String pythonVersion,
        String gdalVersion,
        String geosVersion,
        String projVersion) { ... }
```

| Field | Description |
|---|---|
| `qgisVersion` | QGIS version, e.g. `3.44.15-Solothurn` |
| `qgisCodeRevision` | QGIS source revision; provided by `qgis_process`, `null` when PyQGIS has no corresponding API |
| `qtVersion` | Qt version |
| `pythonVersion` | Version of the Python interpreter that produced the help (the two backend processes may differ) |
| `gdalVersion` / `geosVersion` | GDAL and GEOS versions |
| `projVersion` | Normalized numeric PROJ version (e.g. `9.8.1`); the raw `proj_version` from `qgis_process` contains a date and is parsed into a numeric version |

Provides the placeholder constant `RawEnvironmentVersions.EMPTY`; blank strings are normalized to `null`.

#### `RawAlgorithmHelp`

```java
public record RawAlgorithmHelp(
        String algorithmId,
        String name,
        String group,
        String description,
        List<RawParameter> parameters,
        List<RawOutput> outputs,
        List<String> tags,
        boolean deprecated,
        boolean canCancel,
        boolean hasKnownIssues,
        String helpUrl,
        boolean requiresMatchingCrs,
        List<String> documentationFlags,
        RawProviderEntry providerDetails,
        RawEnvironmentVersions versions) { ... }
```

| Field | Description |
|---|---|
| `algorithmId` / `name` / `group` / `description` | Algorithm identity and display information |
| `parameters` / `outputs` | Parameter and output definitions; immutable and `null` normalized to empty lists |
| `tags` / `deprecated` / `canCancel` / `hasKnownIssues` / `helpUrl` / `requiresMatchingCrs` | Same semantics as `RawAlgorithmEntry`, taken from help's `algorithm_details` (on PyQGIS computed from the algorithm object and Flags) |
| `documentationFlags` | Documentation flag list (e.g. `regenerates_primary_key_in_some_scenarios`); `qgis_process` reads `documentation_flags` directly, PyQGIS maps the `documentationFlags()` bitmask to the same-named list; empty list when no flags |
| `providerDetails` | `RawProviderEntry` of the owning Provider (embedded `provider_details` in the help response / PyQGIS Provider object); `providerId` uses the algorithm id prefix / Provider id; `RawProviderEntry.EMPTY` when no information is available |
| `versions` | Environment versions `RawEnvironmentVersions` of the process that produced the help; `RawEnvironmentVersions.EMPTY` when no information is available |


#### `RawParameter`

```java
public record RawParameter(
        String name,
        String type,
        String description,
        boolean required,
        Object defaultValue,
        List<String> enumValues,
        boolean advanced,
        boolean destination,
        List<String> acceptableValues,
        Map<String, Object> metadata,
        Map<String, Object> rawDefinition,
        String typeName,
        String typeDescription) { ... }
```

| Field | Description |
|---|---|
| `name` | Parameter name, e.g. `INPUT`, `OUTPUT` |
| `type` | Backend parameter type id, e.g. `source`, `number`, `enum`, `sink`; may be `unknown` when missing |
| `description` | Parameter description |
| `required` | Raw backend semantics: `!optional` (whether a default value exists is up to the upper layer) |
| `defaultValue` | Default value (Jackson-converted object, may be null) |
| `enumValues` | Enum label list; empty for non-enum parameters; immutable |
| `advanced` | Whether this is an advanced parameter |
| `destination` | Whether this is an output destination parameter |
| `acceptableValues` | List of acceptable value descriptions (`type.acceptable_values`; currently empty on the PyQGIS backend) |
| `metadata` | `type.metadata` object (empty map when absent); keys and values are recursively immutable |
| `rawDefinition` | Raw backend parameter definition constraint map, e.g. `options`, `min`/`max`, `data_type`, `data_types`, `layer_type`, `allow_multiple`, `parent_layer`, `file_filter`, `create_by_default`, `geometrytypes`, etc.; `qgis_process` keeps the full `raw_definition`, PyQGIS extracts the same-named constraint keys from the parameter definition object; keys and values are recursively immutable. This field is for upper-layer parsing only; the two backends do not have to match field by field |
| `typeName` | Display name of the parameter type (`type.name` / PyQGIS `parameterType().name()`), e.g. `Vector Features`, `Distance` |
| `typeDescription` | Description of the parameter type (`type.description` / PyQGIS `parameterType().description()`) |


#### `RawOutput`

```java
public record RawOutput(String name, String description, String type) {}
```

Output declaration: name, description and output type string.

#### `RawPluginEntry`

```java
public record RawPluginEntry(String pluginId, boolean loaded) {}
```

Plugin id and configuration enable state from `qgis_process plugins --json`.

#### `RawExecutionResult`

```java
public record RawExecutionResult(
        String profileId,
        String algorithmId,
        boolean success,
        int exitCode,
        boolean timedOut,
        Map<String, Object> outputs,
        String stdout,
        String stderr,
        long durationMs,
        String errorMessage) { ... }
```

| Field | Description |
|---|---|
| `profileId` / `algorithmId` | Profile and algorithm used for this call |
| `success` | Whether the algorithm succeeded; `qgis_process` determines this from the exit code, PyQGIS receives it from the worker |
| `exitCode` | `qgis_process` exit code; PyQGIS normalizes it to 0 (success) or 1 (failure) based on `success` |
| `timedOut` | Reserved field; both `QgisRuntime` implementations throw `EXEC_TIMEOUT` on timeout, so this field is always `false` on normal returns |
| `outputs` | Algorithm output map; immutable and insertion-ordered; empty map when the algorithm fails |
| `stdout` / `stderr` | Raw output; currently empty strings on the PyQGIS backend (the protocol does not relay raw streams); may carry the `[output truncated]` prefix when over the limit |
| `durationMs` | Duration reported by the child process/worker (milliseconds) |
| `errorMessage` | Error summary on failure; `null` on success |

---

## 5. `org.lzz.qgis.runtime.qgisprocess`

### 5.1 `QgisProcessRuntime`

```java
public final class QgisProcessRuntime implements PluginManagementRuntime {
    public QgisProcessRuntime(QgisProcessRuntimeProperties properties);
    public QgisProcessProfile profile();
    public List<RawProviderEntry> listProviders();
    public List<RawAlgorithmEntry> listAlgorithms();
    public List<RawAlgorithmEntry> listAlgorithms(Set<String> excludedProviders);
    public RawAlgorithmHelp getAlgorithmHelp(String algorithmId);
    public List<RawPluginEntry> listPlugins();
    public void enablePlugin(String pluginId);
    public RawExecutionResult execute(String algorithmId, Map<String, Object> parameters);
    public void close();
}
```

**Construction**

- When `properties == null`, `QgisProcessRuntimeProperties.defaults()` is used.
- Construction resolves the `qgis_process` path and launch environment (failure throws `ENV_NOT_FOUND`) and creates a short-lived process pool for the Runtime's single Profile; **no process is started**.
- Thread-safe; usable with `try-with-resources`.

**Methods**

| Method | Behavior and contract |
|---|---|
| `profile()` | Returns the Runtime's single immutable `QgisProcessProfile` configuration carrier |
| `listProviders()` | Runs one `qgis_process <profile args> list --json`, uses streaming parsing to extract each Provider's `name`, `long_name`, `version`, `is_active` and `can_be_activated`, and only counts members of the `algorithms` object without building algorithm entries; throws `PROTOCOL_ERROR` when the `providers` object is missing or trailing JSON content exists |
| `listAlgorithms()` | Runs one `qgis_process <profile args> list --json`; requires stdout to be a single JSON object containing a `providers` object, otherwise throws `PROTOCOL_ERROR` |
| `listAlgorithms(excludedProviders)` | As above; uses Jackson streaming parsing to skip the entire content of excluded providers; `null` or an empty set means the full list; a set containing null/blank throws `PARAM_INVALID` |
| `getAlgorithmHelp(algorithmId)` | Runs `help <algorithmId> --json`; `algorithmId` must match `[A-Za-z0-9_][A-Za-z0-9_.:-]{0,255}` (rejects leading `-`, whitespace and control characters); non-zero exit throws `PROCESS_FAILED`, timeout throws `EXEC_TIMEOUT` |
| `listPlugins()` | Runs `plugins --json`; the root must be a JSON object; a missing `plugins` field returns an empty list, while a present non-object value throws `PROTOCOL_ERROR` |
| `enablePlugin(pluginId)` | Runs `plugins enable <pluginId>`; `pluginId` must match `[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}`; only modifies the QGIS configuration and does not refresh the algorithm catalog cache (call `listAlgorithms` again, or `refresh()` in the algorithm layer) |
| `execute(algorithmId, parameters)` | Serializes parameters as `{"inputs":{...}}` and passes them over stdin to `run <algorithmId> - --json`; a non-zero algorithm exit returns `RawExecutionResult(success=false, exitCode, errorMessage=stderr first)`; exit code 0 requires a `results` object, otherwise `PROTOCOL_ERROR`; timeout throws `EXEC_TIMEOUT` |
| `close()` | Idempotent; sets the closed flag and closes the pool: new calls and calls waiting for a pool permit throw `RUNTIME_CLOSED`; in-flight short-lived processes that have already started continue to completion; with `closeGrace`, waits up to the grace period for in-flight calls to finish |

**Error prefixes**

- Common: `RUNTIME_CLOSED`, `PARAM_INVALID`, `SPAWN_FAILED`, `EXEC_TIMEOUT`, `INTERRUPTED`, `PROCESS_FAILED`, `PROTOCOL_ERROR`.
- Process execution uses `profile.timeout()`; a timeout terminates the child process tree (including descendants).
- Output capture caps each stream at 8 MB (tail kept, `[output truncated]` prefix when exceeded).

### 5.2 `QgisProcessProfile`

```java
public final class QgisProcessProfile implements RuntimeProfile {
    public static Builder builder(String id);
    public static Builder fullBuilder();
    public static Builder noPythonBuilder();
    public static Builder skipPluginsBuilder();
    public static Builder nativeFastBuilder();
    public enum PluginsMode { ALL, NONE }
    // getters: id(), description(), args(), plugins(), python(), poolSize(), timeout()
}
```

Fields and Builder defaults:

| Builder method | Default | Constraints/notes |
|---|---|---|
| `builder(id)` | required | id must match `[a-z0-9][a-z0-9-]{0,31}` |
| `description(String)` | `""` | `null` normalized to an empty string |
| `args(String...)` / `args(List<String>)` | empty list | Extra global arguments passed to `qgis_process`; null/blank elements are rejected; repeated calls override the previous list |
| `plugins(PluginsMode)` | `ALL` | With `NONE`, launch automatically appends `--skip-loading-plugins` (unless `args` already contains it); `null` is treated as `ALL` |
| `python(boolean)` | `true` | With `false`, launch automatically appends `--no-python` (unless `args` already contains it); with `true`, if `args` already contains `--no-python`, `args` wins |
| `poolSize(int)` | `2` | ≥ 1, maximum number of concurrent short-lived processes of this Profile |
| `timeout(Duration)` | `120s` | Must be ≥ 1 ms; covers all `list/help/plugins/enable/run` calls of this Profile |

Preset Builders (they return a normal `Builder`, so `description`, `args`, `poolSize`, `timeout`, etc. can still be customized; `id` and the two switches are set by the preset):

| Preset | Default id | `python` | `plugins` | Default poolSize / timeout | Launch additions |
|---|---|---|---|---|---|
| `fullBuilder()` | `full` | `true` | `ALL` | 2 / 120s | none |
| `noPythonBuilder()` | `no-python` | `false` | `ALL` | 4 / 60s | `--no-python` |
| `skipPluginsBuilder()` | `skip-plugins` | `true` | `NONE` | 4 / 60s | `--skip-loading-plugins` |
| `nativeFastBuilder()` | `native-fast` | `false` | `NONE` | 6 / 30s | `--no-python`, `--skip-loading-plugins` |

Launch command assembly order: `[executable, args..., python switch?, plugins switch?, commandArgs...]`; explicit switch deduplication uses exact string matching only (`args().contains("--no-python")`, etc.).

### 5.3 `QgisProcessRuntimeProperties`

```java
public final class QgisProcessRuntimeProperties {
    public static Builder builder();
    public static QgisProcessRuntimeProperties defaults();
    // getters: qgisProcess(), autoFallback(), profile(), environmentBlocklist(),
    //          queueTimeout(), closeGrace()
    // static constant: DEFAULT_ENVIRONMENT_BLOCKLIST
}
```

| Builder method | Default | Description |
|---|---|---|
| `qgisProcess(Path)` | `null` | Explicit `qgis_process` executable (or an explicit `.bat`/`.cmd` compatibility path); when null, auto-discovery follows `QGIS_PROCESS_PATH` → PATH → OSGeo4W layout → common installation directories |
| `autoFallback(boolean)` | `true` | Whether to log a warning and fall back to auto-discovery when the explicit path or `QGIS_PROCESS_PATH` is invalid; `false` throws `ENV_NOT_FOUND` immediately |
| `profile(QgisProcessProfile)` | synthesized `default` | Sets the Runtime's single Profile configuration carrier; `profile(null)` throws `IllegalArgumentException`. Configure Profile fields through `QgisProcessProfile.builder(...)` or preset Builders |
| `environmentBlocklist(Set<String>)` | `DEFAULT_ENVIRONMENT_BLOCKLIST` | Variable name patterns removed from the environment inherited by child processes (case-insensitive; wildcards supported with `*` prefix/suffix/around); pass an empty set to disable filtering |
| `queueTimeout(Duration)` | `null` | Maximum time to wait for a pool slot; `null` means wait indefinitely; timeout throws `QUEUE_TIMEOUT`; must be positive |
| `closeGrace(Duration)` | `null` | Maximum time `close()` waits for in-flight calls to finish; `null` means no waiting; must be positive |
| `logging(boolean)` | `false` | Enables runtime status monitoring logs (`System.Logger` INFO, see 2.2) |
| `build()` | — | Creates an immutable configuration |

If `profile(...)` is not called explicitly, `build()` synthesizes a default `QgisProcessProfile` (`id=default`, `python=true`, `plugins=ALL`, `poolSize=2`, `timeout=120s`); for multiple startup configurations, create multiple `QgisProcessRuntime` instances.

---

## 6. `org.lzz.qgis.runtime.pyqgis`

### 6.1 `PyQgisRuntime`

```java
public final class PyQgisRuntime implements QgisRuntime {
    public PyQgisRuntime(PyQgisRuntimeProperties properties);
    public PyQgisProfile profile();
    public List<RawProviderEntry> listProviders();
    public List<RawAlgorithmEntry> listAlgorithms();
    public List<RawAlgorithmEntry> listAlgorithms(Set<String> excludedProviders);
    public RawAlgorithmHelp getAlgorithmHelp(String algorithmId);
    public RawExecutionResult execute(String algorithmId, Map<String, Object> parameters);
    public void restart();
    public void close();
}
```

**Construction**

- When `properties == null`, `PyQgisRuntimeProperties.defaults()` is used.
- Resolves the QGIS Python interpreter and launch environment (`ENV_NOT_FOUND`), extracts the bundled `qgis_worker.py` to a temporary file, and creates a worker pool for the Runtime's single Profile (workers are not started immediately).
- Does not implement `PluginManagementRuntime`; `listPlugins`/`enablePlugin` are not supported.

**Methods**

| Method | Behavior and contract |
|---|---|
| `profile()` | Returns the Runtime's single immutable `PyQgisProfile` configuration carrier; in-memory only |
| `listProviders()` | Sends a `providers` request to the worker; the worker iterates `QgsApplication.processingRegistry().providers()`, counts visible algorithms after filtering `FlagNotAvailableInStandaloneTool`, and returns them sorted by `providerId`; the `version` field is `null` |
| `listAlgorithms()` | Sends a `list` request; the worker iterates the Processing Registry, filters `FlagNotAvailableInStandaloneTool` algorithms and returns the list |
| `listAlgorithms(excludedProviders)` | Sends the exclusion list with the request; the worker skips excluded providers before building entries/serializing; null/empty means the full list; a set containing null/blank throws `PARAM_INVALID` |
| `getAlgorithmHelp(algorithmId)` | Sends a `help` request; `algorithmId` must not be blank; the worker returns `rawDefinition` constraints extracted by parameter type (`options`, `min`/`max`, `data_types`, `parent_layer`, etc.); for unknown algorithms the worker returns `ALGORITHM_NOT_FOUND` (thrown as `ExecutionException`); algorithms not usable in standalone tools return `ALGORITHM_NOT_AVAILABLE` |
| `execute(algorithmId, parameters)` | Sends an `execute` request; the worker validates required/unknown parameters, enums, booleans and numbers; algorithm failure returns `RawExecutionResult(success=false, exitCode=1, errorMessage=...)`; parameter or algorithm request errors are thrown as `ExecutionException` (`PARAM_*`/`ALGORITHM_NOT_FOUND`/`ALGORITHM_NOT_AVAILABLE`) while the worker stays alive; `RawExecutionResult.stdout/stderr` are empty strings and `timedOut=false` |
| `restart()` | Atomically replaces the Runtime's worker pool with a new pool and force-closes the old pool: idle workers terminate immediately, in-flight requests on the old pool fail (usually `WORKER_CRASHED` or `RUNTIME_CLOSED`), and the runtime stays open and usable; the new pool starts workers on demand and re-reads the QGIS configuration and enabled Processing plugins; calling on a closed runtime throws `RUNTIME_CLOSED` |
| `close()` | Idempotent; sets the closed flag and terminates all workers. With `closeGrace`, waits for in-flight requests to finish first (up to the grace period), then terminates workers; subsequent calls throw `RUNTIME_CLOSED` |

**Worker protocol and timeouts**

- The worker initialization handshake returns `ready` (with `protocol=1`, `qgisVersion`, `algorithmCount`, `loadedPlugins`, `initMs`) or `fatal`; Java validates protocol version 1 and throws `PROTOCOL_ERROR` on mismatch.
- `startupTimeout` controls the handshake wait and throws `WORKER_START_TIMEOUT` on timeout; startup failures/crashes throw `WORKER_CRASHED`/`SPAWN_FAILED`/`WORKER_INIT_FAILED`, etc.
- `timeout` (Profile-level) controls the per-request wait; on timeout the worker is terminated and `EXEC_TIMEOUT` is thrown, and the next request recreates a worker.
- An interrupted request thread throws `INTERRUPTED`, terminates the corresponding worker and clears unread frames to prevent stale responses from polluting subsequent requests.
- Error codes: `PROTOCOL_ERROR`, `WORKER_CRASHED`, `WORKER_START_TIMEOUT`, `INTERRUPTED`, `EXEC_TIMEOUT`, `PARAM_INVALID`, `RUNTIME_CLOSED`, `ENV_NOT_FOUND`, `WORKER_SCRIPT_MISSING`, `WORKER_SCRIPT_FAILED`, plus worker application-level codes `ALGORITHM_NOT_FOUND`, `ALGORITHM_NOT_AVAILABLE`, `PARAM_MISSING`, `PARAM_UNKNOWN`, `INVALID_REQUEST`, `UNKNOWN_METHOD`, `INTERNAL`, etc.

### 6.2 `PyQgisRuntimeProperties`

```java
public final class PyQgisRuntimeProperties {
    public static Builder builder();
    public static PyQgisRuntimeProperties defaults();
    // getters: python(), startupTimeout(), profile(), environmentBlocklist(),
    //          queueTimeout(), closeGrace()
    // static constant: DEFAULT_ENVIRONMENT_BLOCKLIST
}
```

| Builder method | Default | Description |
|---|---|---|
| `python(Path)` | `null` | Optional explicit QGIS Python interpreter (must be executable on Unix); when null, discovery follows OSGeo4W roots (`OSGEO4W_ROOT`, `C:\OSGeo4W`, `C:\OSGeo4W64`, sibling `apps` layout of `bin` directories in PATH) → `python3`/`python` in PATH |
| `startupTimeout(Duration)` | `60s` | Maximum wait from worker start to `ready`; must be positive and ≥ 1 ms, otherwise `build()` throws `IllegalArgumentException` |
| `profile(PyQgisProfile)` | synthesized `default` | Sets the Runtime's single Profile configuration carrier; `profile(null)` throws `IllegalArgumentException`. Configure Profile fields through `PyQgisProfile.builder(...)`, `new PyQgisProfile(...)` or `PyQgisProfile.of(...)` |
| `environmentBlocklist(Set<String>)` | `DEFAULT_ENVIRONMENT_BLOCKLIST` | Variable name patterns removed from the environment inherited by workers; pass an empty set to disable filtering |
| `queueTimeout(Duration)` | `null` | Maximum time to wait for a worker slot; `null` means wait indefinitely; timeout throws `QUEUE_TIMEOUT`; must be positive |
| `closeGrace(Duration)` | `null` | Maximum time `close()` waits for in-flight requests to finish; `null` means no waiting; must be positive |
| `logging(boolean)` | `false` | Enables runtime status monitoring logs (`System.Logger` INFO, see 2.2) |
| `build()` | — | Creates an immutable configuration |

### 6.3 `PyQgisProfile`

```java
public record PyQgisProfile(String id, String description, int poolSize, Duration timeout)
        implements RuntimeProfile {
    public static PyQgisProfile of(String id);
    public static Builder builder(String id);
    public static final class Builder {
        public Builder description(String description);
        public Builder poolSize(int poolSize);
        public Builder timeout(Duration timeout);
        public PyQgisProfile build();
    }
}
```

| Component | Constraints/notes |
|---|---|
| `id` | Must match `[a-z0-9][a-z0-9-]{0,31}` |
| `description` | `null` normalized to `""` |
| `poolSize` | Maximum number of resident workers per Profile, ≥ 1; workers are created on demand and reused when idle; each worker handles one request at a time |
| `timeout` | Per-request timeout; must be positive and ≥ 1 ms; timeout/crash kills the worker, and the next request recreates it |

`PyQgisProfile.of("x")` is equivalent to `new PyQgisProfile("x", "", 2, Duration.ofSeconds(120))` and to `PyQgisProfile.builder("x").build()`; the Builder defaults are `description=""`, `poolSize=2`, `timeout=120s`, and validation runs in the constructor when `build()` is called.

A PyQGIS Profile expresses only identity and resource limits; `qgis_process` launch switches such as `python`/`plugins`/`args`/`lazy` are not part of this model. The worker always uses the full environment of the default QGIS Profile (loading plugins enabled there with `hasProcessingProvider=yes`).

---

## 7. Standalone GDAL Module

GDAL capabilities live in the standalone `gdal-runtime-for-java` module (package `org.lzz.gdal.runtime`, with its own `GdalException`) and do not depend on this module. See [GDAL_RUNTIME.en.md](GDAL_RUNTIME.en.md) for the public API, typed command catalog and error conventions.

---

## 8. Error Prefix Quick Reference

| Prefix | Main triggers |
|---|---|
| `ENV_NOT_FOUND` | `qgis_process` or QGIS Python not found, environment file unreadable, or explicit path invalid with fallback disabled |
| `PARAM_INVALID` | Empty/invalid `algorithmId` or `pluginId`, invalid `excludedProviders`, parameter not serializable |
| `RUNTIME_CLOSED` | Call after the Runtime or pool has been closed; pool closed while waiting for a permit; `PyQgisRuntime.restart()` on a closed runtime |
| `SPAWN_FAILED` | Child process failed to start (missing executable/permission/OS error) |
| `EXEC_TIMEOUT` | Child process execution timeout (`qgisprocess`) or worker request timeout (`pyqgis`) |
| `QUEUE_TIMEOUT` | Failed to acquire a Runtime pool slot within `queueTimeout` |
| `INTERRUPTED` | Calling thread interrupted while waiting for a pool permit or result (also terminates the corresponding process/worker) |
| `PROCESS_FAILED` | Non-zero exit of `qgis_process` `list/help/plugins/enable` |
| `PROTOCOL_ERROR` | Invalid JSON, non-object root, trailing content, missing required fields (such as `providers`/`results`), protocol version mismatch, frame over limit/queue overflow, response id mismatch, etc. |
| `WORKER_START_TIMEOUT` | PyQGIS worker did not return `ready` within `startupTimeout` |
| `WORKER_CRASHED` | PyQGIS worker exited unexpectedly/channel broken, or the worker was not alive when the request was made |
| `WORKER_INIT_FAILED` | PyQGIS worker initialization failed (from a `fatal` frame) |
| `ALGORITHM_NOT_FOUND` / `ALGORITHM_NOT_AVAILABLE` | PyQGIS worker cannot find the algorithm, or the algorithm is marked unavailable for standalone tools |
| `PARAM_MISSING` / `PARAM_UNKNOWN` | PyQGIS worker parameter validation failure (missing required parameter/unknown parameter) |
| `INVALID_REQUEST` / `UNKNOWN_METHOD` / `INTERNAL` | PyQGIS worker protocol request format/method error or internal exception |

Note: error codes are conveyed through message prefixes, not separate enum fields; when parsing, check `startsWith("CODE:")` or `startsWith("CODE")` and keep the full message for diagnosis. Error prefixes of the standalone GDAL module are documented in [GDAL_RUNTIME.en.md](GDAL_RUNTIME.en.md).

## 9. Typical Usage Snippets

```java
// qgis_process backend
try (QgisProcessRuntime runtime = new QgisProcessRuntime(QgisProcessRuntimeProperties.builder()
        .profile(QgisProcessProfile.nativeFastBuilder().build())
        .build())) {
    List<RawAlgorithmEntry> algorithms = runtime.listAlgorithms(Set.of("pdal"));
    RawAlgorithmHelp help = runtime.getAlgorithmHelp("native:buffer");
    RawExecutionResult result = runtime.execute("native:buffer", Map.of(
            "INPUT", Path.of("in.geojson"),
            "DISTANCE", 10,
            "OUTPUT", Path.of("out.geojson")));
}

// PyQGIS backend
try (PyQgisRuntime runtime = new PyQgisRuntime(PyQgisRuntimeProperties.builder()
        .profile(new PyQgisProfile("pyqgis", "", 2, Duration.ofSeconds(120)))
        .build())) {
    List<RawAlgorithmEntry> algorithms = runtime.listAlgorithms();
    runtime.restart(); // reload QGIS plugins
}
```

