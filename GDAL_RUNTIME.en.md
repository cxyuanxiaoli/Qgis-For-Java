# gdal-runtime-for-java Public API

English | [简体中文](GDAL_RUNTIME.md)

This document defines the public API of the standalone module `gdal-runtime-for-java` (groupId `org.lzz.qgis`, package `org.lzz.gdal.runtime`). The module does not depend on `qgis-runtime-for-java`; all infrastructure and parameter errors use `org.lzz.gdal.runtime.GdalException`.

```text
org.lzz.gdal.runtime
├── GdalRuntime                 raw command-line runtime
├── GdalRuntimeProperties       runtime configuration
├── GdalCmdResult               raw command result
├── GdalException               unified exception
└── algorithm
    ├── GdalCmdService      command service entry point (core public type)
    ├── GdalCmdDescriptor   command descriptor (core public type)
    ├── catalog
    │   ├── GdalCmdCatalog      immutable command catalog snapshot
    │   └── GdalOptionDescriptor    runtime option descriptor
    └── descriptor
        ├── GdalParameterDescriptor parameter descriptor
        ├── GdalOutputDescriptor    output descriptor
        ├── GdalParameterType       parameter value type enum
        └── GdalOutputType          output type enum
```

## 1. `org.lzz.gdal.runtime`

### 1.1 `GdalRuntime`

```java
public final class GdalRuntime implements AutoCloseable {
    public GdalRuntime();
    public GdalRuntime(GdalRuntimeProperties properties);
    public Path binaryDirectory();
    public List<String> listTools();
    public GdalCmdResult run(String tool, List<String> arguments);
    public GdalCmdResult run(String tool, String... arguments);
    public void close();
}
```

**Construction and discovery**

- The no-argument constructor is equivalent to `new GdalRuntime(GdalRuntimeProperties.defaults())`; `properties == null` also uses the default configuration.
- Construction resolves the GDAL tool directory and launch environment (failure throws `ENV_NOT_FOUND`) and caches the tool list; **no command is executed**.
- Discovery order: explicit `gdalBin` directory → `GDAL_BIN_PATH` environment variable → PATH directories containing a real `gdalinfo(.exe)` → OSGeo4W/GDAL `bin` layouts and installation roots (on Windows also checks `OSGEO4W_ROOT`, `GDAL_HOME`, `C:\OSGeo4W`, `C:\OSGeo4W64` and `qgis*`/`gdal*` directories under `Program Files`; on Unix additionally checks `/usr/local/bin`, `/usr/bin` and `/opt/homebrew/bin`).
- Environment derivation: when the tool directory is named `bin` and a sibling layout exists, injects `GDAL_DATA`, `PROJ_LIB`/`PROJ_DATA`, `GDAL_DRIVER_PATH`, `OSGEO4W_ROOT` (when `apps` exists) and prepends the `bin` directory to `PATH`; on Windows also adds `GDAL_FILENAME_IS_UTF8=YES`. Other layouts inherit the JVM environment.

**Methods**

| Method | Behavior and contract |
|---|---|
| `binaryDirectory()` | Returns the absolute path of the resolved GDAL tool directory |
| `listTools()` | Returns the tool base names scanned at construction time (`.exe`/`.bat`/`.cmd` suffixes stripped; Unix keeps the original name), sorted and deduplicated; only includes tools matching `^(gdal\|ogr)[a-z0-9_]*$\|^nearblack$` (e.g. `gdalwarp`, `gdal_translate`, `ogr2ogr`, `ogrinfo`, `nearblack`; `gdal-config` and similar are excluded) |
| `run(tool, List<String> arguments)` | Validates the tool name and resolves it inside the tool directory; passes the command and arguments as a list to `ProcessBuilder` (no shell); `arguments == null` is treated as an empty list, null elements throw `PARAM_INVALID`; waits synchronously and returns `GdalCmdResult`; non-zero exit or timeout does not throw |
| `run(tool, String... arguments)` | Convenience overload; `arguments == null` is treated as an empty list; null elements throw `PARAM_INVALID` |
| `close()` | Sets the closed flag and marks the pool closed; idempotent; subsequent calls and calls waiting for a pool permit throw `RUNTIME_CLOSED`; in-flight commands still finish; with `closeGrace`, waits up to the grace period for in-flight commands to complete |

**Tool name validation and security**

- Tool names must not be empty and must not contain `/`, `\` or `..`; the base name without extension must match `^(gdal|ogr)[a-z0-9_]*$|^nearblack$`; execution is restricted to the discovered tool directory.
- Windows candidate resolution order: the supplied name itself, `<base>.exe`, `<base>.bat`, `<base>.cmd`; Unix uses the base name and requires executable permission.
- Arguments are passed through verbatim without parsing or whitelist filtering; callers are responsible for ensuring untrusted input cannot be turned into dangerous arguments (such as `--config` or output paths).

**Concurrency, timeouts and output**

- A single pool; `GdalRuntimeProperties.poolSize` limits concurrently running commands through a fair semaphore. Queue wait time is not counted in the per-execution timeout; `queueTimeout` bounds the wait (exceeding it throws `QUEUE_TIMEOUT`).
- `GdalRuntimeProperties.Builder.logging(boolean)` defaults to `false`; when enabled, emits status events (`init`, `command` with tool name, duration, exit code and timeout, `error`, `close`, etc.) via `System.Logger` (name `org.lzz.gdal.runtime`) at INFO level, without printing command argument values or environment variable values. Environment discovery `WARNING` logs are not controlled by this switch.
- A timeout terminates the process tree and returns `GdalCmdResult(timedOut=true, exitCode=-1, ...)`; no automatic retry.
- stdout/stderr keep at most the last 8 MB per stream (overflow is prefixed with `[output truncated]\n`).
- Infrastructure error prefixes: `ENV_NOT_FOUND`, `TOOL_NOT_FOUND`, `PARAM_INVALID`, `SPAWN_FAILED`, `RUNTIME_CLOSED`, `INTERRUPTED`.

### 1.2 `GdalRuntimeProperties`

```java
public final class GdalRuntimeProperties {
    public static Builder builder();
    public static GdalRuntimeProperties defaults();
    // getters: id(), gdalBin(), autoFallback(), poolSize(), timeout(),
    //          environmentBlocklist(), queueTimeout(), closeGrace()
    // static constant: DEFAULT_ENVIRONMENT_BLOCKLIST
}
```

| Builder method | Default | Description |
|---|---|---|
| `id(String)` | `gdal` | Instance identifier used as the `[<id>]` prefix in status logs; blank values fall back to `gdal` |
| `gdalBin(Path)` | `null` | Optional explicit tool directory (not an executable path); `null` enables auto-discovery |
| `autoFallback(boolean)` | `true` | Whether to log a warning and continue auto-discovery when the explicit `gdalBin` or `GDAL_BIN_PATH` does not exist or contains no GDAL tools; `false` makes construction throw `ENV_NOT_FOUND` |
| `poolSize(int)` | `4` | Maximum number of concurrently running GDAL processes, ≥ 1, otherwise `IllegalArgumentException` |
| `timeout(Duration)` | `120s` | Per-command timeout; must be positive and ≥ 1 ms, otherwise `IllegalArgumentException` |
| `environmentBlocklist(Set<String>)` | `DEFAULT_ENVIRONMENT_BLOCKLIST` | Variable name patterns removed from the environment inherited by GDAL child processes; pass an empty set to disable filtering |
| `queueTimeout(Duration)` | `null` | Maximum time to wait for a pool slot; `null` means wait indefinitely; timeout throws `QUEUE_TIMEOUT` |
| `closeGrace(Duration)` | `null` | Maximum time `close()` waits for in-flight commands to finish; `null` means no waiting |
| `logging(boolean)` | `false` | Enables runtime status monitoring logs (`System.Logger` INFO, messages prefixed with `[<id>]`, default `[gdal]`) |
| `build()` | — | Creates an immutable configuration |

### 1.3 `GdalCmdResult`

```java
public record GdalCmdResult(
        String tool,
        int exitCode,
        String stdout,
        String stderr,
        boolean timedOut,
        long durationMs) {
    public boolean success();
}
```

| Field/method | Description |
|---|---|
| `tool` | Normalized tool base name (e.g. `gdalinfo`) |
| `exitCode` | Process exit code; `-1` on timeout |
| `stdout` / `stderr` | Standard output/error; `null` normalized to an empty string; overflow carries the `[output truncated]` prefix |
| `timedOut` | Whether the process was terminated due to timeout |
| `durationMs` | Elapsed milliseconds from before launch until process exit/reclamation |
| `success()` | `true` only when `!timedOut && exitCode == 0` |

## 2. `org.lzz.gdal.runtime.algorithm`

The core entry points `GdalCmdService` and `GdalCmdDescriptor` live in the root `algorithm` package; catalog snapshots and option descriptors live in `algorithm.catalog`; parameter/output descriptors and type enums live in `algorithm.descriptor`.

A typed catalog of GDAL commands covering probing, CRS diagnostics, file-level raster/vector processing, virtual file systems and multi-dimensional capabilities that QGIS algorithms do not cover. This package does not replace `GdalRuntime.run(tool, args)`: the raw command interface remains available for calling GDAL features outside the catalog or not modeled by it.

```java
public final class GdalCmdService implements AutoCloseable {
    public GdalCmdService(GdalRuntime runtime);
    public GdalCmdService(GdalRuntime runtime, GdalCmdCatalog catalog);
    public String version();
    public GdalCmdCatalog catalog();
    public GdalCmdResult execute(String commandId, Map<String, Object> parameters);
    public List<GdalOptionDescriptor> describeOptions(String commandId);
    @Override public void close();   // no-op; the caller manages the runtime lifecycle
}

public final class GdalCmdCatalog {
    public static GdalCmdCatalog load(String gdalVersion);
    public static GdalCmdCatalog of(Collection<GdalCmdDescriptor> descriptors, String gdalVersion);
    public GdalCmdCatalog withCommands(Collection<GdalCmdDescriptor> additional);
    public GdalCmdCatalog withCommands(GdalCmdDescriptor... additional);
    public List<GdalCmdDescriptor> list();
    public Optional<GdalCmdDescriptor> find(String id);
    public List<GdalCmdDescriptor> listByGroup(String group);
    public List<String> groups();
    public int size();
    public String gdalVersion();
}

public record GdalCmdDescriptor(
        String id, String group, String name, String description, String tool,
        List<String> toolPrefix, List<GdalParameterDescriptor> parameters,
        List<GdalOutputDescriptor> outputs, Source source, String url, String minGdalVersion) {
    public enum Source { DECLARED, JSON_USAGE }
    public Optional<GdalParameterDescriptor> parameter(String name);
}

public record GdalParameterDescriptor(
        String name, GdalParameterType type, String cliFlag, boolean required, boolean repeated,
        String defaultValue, List<String> choices, String metavar, String description, int arity) {}

public record GdalOutputDescriptor(String name, GdalOutputType type, String description) {}
public record GdalOptionDescriptor(
        String name, String type, String description, boolean required,
        String metavar, String category, GdalCmdDescriptor.Source source) {}
```

**Custom command catalog**

`GdalCmdCatalog.load(version)` returns the built-in declared catalog (33 commands, filtered by the detected GDAL version). To extend or override declarations, create a new snapshot with `withCommands(...)` and inject it through `GdalCmdService(runtime, catalog)`:

```java
GdalCmdDescriptor custom = new GdalCmdDescriptor(
        "custom.probe", "custom", "Custom probe", "Application specific probe",
        "gdalinfo", List.of(),
        List.of(GdalParameterDescriptor.positional("input", GdalParameterType.DATASET, true, "Input dataset"),
                GdalParameterDescriptor.flag("json", "-json", "Emit JSON")),
        List.of(new GdalOutputDescriptor("INFO", GdalOutputType.JSON, "gdalinfo JSON")),
        GdalCmdDescriptor.Source.DECLARED, null, null);

GdalCmdCatalog catalog = GdalCmdCatalog.load("3.13.3").withCommands(custom);
try (GdalCmdService service = new GdalCmdService(runtime, catalog)) {
    GdalCmdResult result = service.execute("custom.probe", Map.of("input", "a.tif", "json", true));
}
```

- `withCommands` does not modify the original catalog; an existing declaration with the same `id` is replaced in place, new ids are appended at the end; a collection containing `null` elements throws `IllegalArgumentException`.
- `GdalCmdCatalog.of(descriptors, gdalVersion)` directly constructs a snapshot that **completely replaces** the built-in catalog; `new GdalCmdService(runtime, null)` is equivalent to using the built-in catalog.
- With an injected catalog, `execute` validation and encoding, the `DECLARED` fallback in `describeOptions`, the available list in `CMD_NOT_FOUND` and `catalog()` queries all use that catalog; commands still run through `GdalRuntime`'s tool whitelist (`gdal*`, `ogr*`, `nearblack`), pool, timeout and environment filtering.

**Parameter types (`GdalParameterType`)**

| Type | Accepted Java values | Encoding rules |
|---|---|---|
| `BOOLEAN` | `Boolean`, or `"true"`/`"false"`/`"1"`/`"0"` | Emits the corresponding `cliFlag` when `true`; if omitted, follows `defaultValue` (emitted when `"true"`) |
| `INTEGER` / `REAL` | `Number` or numeric string | Emits a decimal string |
| `STRING` / `PATH` / `DATASET` | `CharSequence` or `Path` | Emits a string; rejects blank values |
| `ENUM` | `CharSequence` | Must be one of `choices` (when choices are declared) |
| `STRING_LIST` / `DATASET_LIST` | `List`, array or single scalar | Emits each element; when `repeated=true`, repeats `cliFlag` before every element |
| `KEY_VALUE_MAP` | `Map<?,?>` or `List<String>` / a single `"KEY=VALUE"` | Emits `KEY=VALUE`; when `repeated=true`, repeats `cliFlag` before every entry |
| `RAW_ARGS` | `List`, array or single string | Parameter name is fixed to `extra_args`; appended verbatim at the end of the command without a shell |

**Output types (`GdalOutputType`)**: `NONE`, `JSON`, `TEXT`, `RASTER_DATASET`, `VECTOR_DATASET`, `MULTIDIM_DATASET`, `DIRECTORY`.

**Encoding and execution conventions**

- The built-in declared catalog ships inside the JAR and filters by `minGdalVersion` against the GDAL version detected at construction; the current 33 commands are grouped into `probe`, `crs`, `raster`, `vector`, `management`, `multidimensional` and `pipeline`.
- Encoding emits option arguments with `cliFlag` first, then positional arguments, each in declaration order. Parameters with `arity > 1` (such as `-outsize 2 2` or `-a_ullr 116 40 117 39`) are split on whitespace into the corresponding number of argv entries and the count is validated.
- `execute` reuses the pool, timeout, environment blocklist and output limits of `GdalRuntime.run(tool, arguments)`; non-zero exit, timeout and infrastructure error semantics match the raw interface and are not re-wrapped.
- `describeOptions(commandId)` first calls the local GDAL `--json-usage` (the unified entry point in GDAL 3.13) and returns authoritative options with source `JSON_USAGE`; traditional tools and older versions fall back to the catalog declarations (`DECLARED`). Results are cached per command ID.
