# QGIS for Java

![Java](https://img.shields.io/badge/Java-21-orange.svg)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![简体中文](https://img.shields.io/badge/lang-%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87-blue.svg)](README.md)
[![CI](https://github.com/cxyuanxiaoli/Qgis-For-Java/actions/workflows/ci.yml/badge.svg)](https://github.com/cxyuanxiaoli/Qgis-For-Java/actions/workflows/ci.yml)

`org.lzz.qgis` is a set of local geospatial processing components for Java 21. It wraps the local execution capabilities of QGIS (`qgis_process`, PyQGIS) and GDAL through controlled child processes. The components use no JNI, start no network services, and communicate with child processes over standard input/output pipes using JSON protocols.

## Table of Contents

- [Introduction](#introduction)
- [Features](#features)
- [Requirements and Build](#requirements-and-build)
- [Dependency Coordinates](#dependency-coordinates)
- [Quick Start](#quick-start)
- [Backend Comparison](#backend-comparison)
- [Stability and Resource Guarantees](#stability-and-resource-guarantees)
- [Scope and Boundaries](#scope-and-boundaries)
- [FAQ](#faq)
- [Documentation](#documentation)
- [Contributing](#contributing)
- [Modules and Documentation](#modules-and-documentation)
- [License](#license)

## Introduction

The project contains three modules:

| Module | Description |
|---|---|
| `qgis-runtime-for-java` | Low-level runtime: discovers local QGIS installations, manages a homogeneous process pool for a single Profile, executes algorithms and returns raw structured results |
| `gdal-runtime-for-java` | Standalone GDAL module (`org.lzz.gdal.runtime` / `algorithm` / `algorithm.catalog` / `algorithm.descriptor`): runs raw GDAL command-line tools and provides a typed catalog of 33 commands (custom command catalogs can be injected); ships its own `GdalException` and has no dependency on other modules |
| `qgis-algorithm-for-java` | Algorithm adapter layer: aggregates multiple Runtimes, builds a deduplicated algorithm summary catalog, lazily loads typed algorithm details, validates and encodes parameters, adapts execution results and provides custom object mapping interfaces |

Each Runtime instance represents **one Profile and one homogeneous process pool**. Different startup configurations are isolated by creating separate Runtime instances with independent lifecycles. `org.lzz.qgis.runtime.api` exposes the public contracts and exception types; `Raw*` raw data models live in `org.lzz.qgis.runtime.raw`.

Core design goals:

- **Local execution**: no network communication; child processes exchange stdin/stdout and JSON messages; commands are passed as argument lists to `ProcessBuilder` without going through a shell.
- **Multiple execution environments**: the same `QgisRuntime` interface supports the short-lived `qgis_process` backend and the resident PyQGIS worker backend; GDAL capabilities are provided by a standalone module.
- **Controlled resources**: per-Runtime concurrency limit (`poolSize`), per-execution timeout (`timeout`), queue wait limit (`queueTimeout`) and graceful close period (`closeGrace`), plus capped output capture; timeouts terminate the process tree.
- **Configuration-driven**: Profiles are defined with Java Builders as the configuration carrier of a single Runtime; the `qgis_process` Python and plugin switches can be combined into different execution modes.
- **Automatic algorithm discovery**: catalog refreshes automatically pick up newly enabled Processing plugin algorithms without changing execution-layer code.

## Features

- **Runtime discovery**: locates the local `qgis_process` executable, QGIS Python interpreter and GDAL command-line tools, and completes OSGeo4W-style launch environments (DLL/PATH, `QGIS_PREFIX_PATH`, GRASS, `GDAL_DATA`, PROJ data, etc.).
- **Algorithm catalog and metadata**: queries all Processing providers and their algorithm counts per Runtime, lists available algorithms and exposes parameter/output metadata (`help`), and supports excluding algorithms by provider to reduce sync and query overhead.
- **QGIS algorithm execution**: runs algorithms through `qgis_process` or a resident PyQGIS worker and returns raw structured results; the PyQGIS worker suits batch and high-frequency small-algorithm workloads.
- **GDAL command-line execution and probing**: controlled execution of raw GDAL command-line tools such as `gdalwarp`, `ogr2ogr` and `gdalinfo`, plus a typed command catalog covering probing, CRS diagnostics, driver/format capabilities, VSI and multi-dimensional capabilities that QGIS does not cover.
- **Algorithm adapter layer**: `qgis-algorithm-for-java` maintains a deduplicated multi-Runtime catalog with availability sets, lazily loads `help` metadata per `(runtimeId, algorithmId)` into a typed parameter model, and performs parameter validation, encoding and execution for an explicitly specified `runtimeId`.

## Requirements and Build

- JDK 21
- Maven 3.9+
- Local installations required at runtime:
  - QGIS 3.x (`qgis_process` for the `qgisprocess` backend; a Python environment with PyQGIS for the `pyqgis` backend)
  - GDAL command-line tools (only needed by `gdal-runtime-for-java`)
- Verified environment: Windows + OSGeo4W + QGIS 3.44.15 + GDAL 3.13.3. On Unix the real executables are launched directly (no `.bat` wrapper scripts); see "Scope and Boundaries" for supported platforms and installation layouts.

```bash
git clone https://github.com/cxyuanxiaoli/Qgis-For-Java.git
cd Qgis-For-Java

mvn clean test
mvn clean package
mvn clean install   # install the parent POM and all three modules into the local Maven repository
```

Artifacts:

- `qgis-runtime-for-java/target/qgis-runtime-for-java-1.0.0.jar`
- `gdal-runtime-for-java/target/gdal-runtime-for-java-1.0.0.jar`
- `qgis-algorithm-for-java/target/qgis-algorithm-for-java-1.0.0.jar`

Each module also produces a `-sources.jar` and a `-javadoc.jar`.

## Dependency Coordinates

This repository is distributed as source code and is not hosted on a public Maven repository; the coordinates below become available after cloning the repository and running `mvn clean install`. All three modules use `groupId` `org.lzz.qgis` and version `1.0.0`. Add the modules you need:

```xml
<!-- Algorithm adapter layer: transitively depends on qgis-runtime-for-java -->
<dependency>
    <groupId>org.lzz.qgis</groupId>
    <artifactId>qgis-algorithm-for-java</artifactId>
    <version>1.0.0</version>
</dependency>

<!-- Standalone GDAL module: no dependency on other modules -->
<dependency>
    <groupId>org.lzz.qgis</groupId>
    <artifactId>gdal-runtime-for-java</artifactId>
    <version>1.0.0</version>
</dependency>
```

To use only the low-level runtime, depend directly on `org.lzz.qgis:qgis-runtime-for-java:1.0.0`. The parent POM is `org.lzz.qgis:qgis-java-parent:1.0.0`.

## Quick Start

The examples below pass local tool paths explicitly (Windows OSGeo4W layout; adjust to your installation — see the table of common paths below) instead of relying on auto-discovery. When path configuration is omitted, each Runtime still auto-discovers via environment variables, `PATH` and standard installation directories.

### Common Installation Paths

| Component | Windows (OSGeo4W) | Linux | macOS |
|---|---|---|---|
| `qgis_process` | `C:/OSGeo4W/apps/qgis-ltr/bin/qgis_process.exe` (non-LTR: `apps/qgis/bin/qgis_process.exe`) | `/usr/bin/qgis_process` | `/Applications/QGIS.app/Contents/MacOS/bin/qgis_process` |
| QGIS Python | `C:/OSGeo4W/bin/python3.exe` | `/usr/bin/python3` | `/Applications/QGIS.app/Contents/MacOS/bin/python3` |
| GDAL bin directory | `C:/OSGeo4W/bin` | `/usr/bin` | `/opt/homebrew/bin` |

Standalone Windows installers use a similar layout: `qgis_process.exe` lives under `apps/qgis*/bin/` in the installation directory. For other installation methods (conda, Flatpak, etc.) use the actual paths on your machine.

### 1. Aggregating Multiple Runtimes in an Algorithm Service

```java
try (QgisRuntime pyqgis = new PyQgisRuntime(PyQgisRuntimeProperties.builder()
                .python(Path.of("D:/OSGeo4W/bin/python3.exe"))
                .profile(new PyQgisProfile("pyqgis", "", 2, Duration.ofSeconds(120)))
                .queueTimeout(Duration.ofMillis(1)).build());
     QgisRuntime nativeFast = new QgisProcessRuntime(QgisProcessRuntimeProperties.builder()
             .qgisProcess(Path.of("D:/OSGeo4W/apps/qgis-ltr/bin/qgis_process.exe"))
             .profile(QgisProcessProfile.nativeFastBuilder().poolSize(2).build()).build());
     QgisAlgorithmService service = new QgisAlgorithmServiceImpl(Map.of(
             "pyqgis", pyqgis, "native-fast", nativeFast))) {

    Set<String> candidates = service.availableRuntimes("native:buffer");
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("INPUT", Path.of("C:/data/in.geojson"));
    params.put("OUTPUT", Path.of("C:/data/out.geojson"));
    // runtimeId must be specified explicitly; help metadata is loaded lazily and parameters are validated on first execution
    ExecutionResult result = service.execute(
            new ExecutionRequest("native:centroids", "pyqgis", params));
    System.out.println(result.success() + " -> " + result.outputs());
}
```

Zero configuration: `new QgisProcessRuntime(QgisProcessRuntimeProperties.defaults())` auto-discovers `qgis_process` and creates a `default` Profile (`plugins=ALL`, `poolSize=2`, `timeout=120s`).

When using the runtime layer directly, call `listAlgorithms`, `getAlgorithmHelp` and `execute` on `QgisRuntime`; plugin management such as `enablePlugin` is provided by `PluginManagementRuntime`.

### 2. Using a Runtime Directly

```java
try (QgisRuntime runtime = new QgisProcessRuntime(QgisProcessRuntimeProperties.builder()
        .qgisProcess(Path.of("D:/OSGeo4W/apps/qgis-ltr/bin/qgis_process.exe"))
        .profile(QgisProcessProfile.nativeFastBuilder().build()) // --no-python + skip loading plugins
        .build())) {
    List<RawAlgorithmEntry> algorithms = runtime.listAlgorithms(Set.of("pdal"));
    RawAlgorithmHelp help = runtime.getAlgorithmHelp("native:buffer");
    RawExecutionResult result = runtime.execute("native:centroids", Map.of(
            "INPUT", Path.of("C:/data/in.geojson"),
            "OUTPUT", Path.of("C:/data/out.geojson")));
}
```

PyQGIS backend:

```java
PyQgisRuntimeProperties props = PyQgisRuntimeProperties.builder()
        .python(Path.of("D:/OSGeo4W/bin/python3.exe"))
        .profile(new PyQgisProfile("pyqgis", "PyQGIS worker", 2, Duration.ofSeconds(120)))
        // .startupTimeout(Duration.ofSeconds(60))
        .build();

try (PyQgisRuntime runtime = new PyQgisRuntime(props)) {
    List<RawAlgorithmEntry> all = runtime.listAlgorithms();
    List<RawAlgorithmEntry> lightweight = runtime.listAlgorithms(Set.of("grass", "qgis"));

    Map<String, Object> params = new LinkedHashMap<>();
    params.put("INPUT", Path.of("C:/data/in.geojson"));
    params.put("OUTPUT", Path.of("C:/data/out.geojson"));
    RawExecutionResult result = runtime.execute("native:centroids", params);

    runtime.restart(); // rebuild the worker pool so plugins newly enabled in the QGIS Profile take effect
}
```

The PyQGIS backend can be combined with the algorithm layer via `new QgisAlgorithmServiceImpl(runtime)`; this backend does not implement plugin management.

### 3. Raw GDAL Command Line and Command Catalog

```java
try (GdalRuntime gdal = new GdalRuntime(GdalRuntimeProperties.builder()
             .gdalBin(Path.of("D:/OSGeo4W/bin"))
             .build());
     GdalCmdService commands = new GdalCmdService(gdal)) {
    List<String> tools = gdal.listTools(); // gdalinfo, gdalwarp, ogr2ogr, ...
    GdalCmdResult raw = gdal.run("gdalwarp", List.of(
            "-t_srs", "EPSG:3857", "-r", "bilinear", "in.tif", "out.tif"));
    GdalCmdResult info = commands.execute("gdalinfo",
            Map.of("input", Path.of("out.tif"), "stats", true));
    List<GdalOptionDescriptor> options = commands.describeOptions("raster.mosaic");
}
```

Custom tool directory, concurrency and timeouts:

```java
GdalRuntimeProperties props = GdalRuntimeProperties.builder()
        .gdalBin(Path.of("D:/OSGeo4W/bin")) // explicitly specify the directory containing GDAL executables
        .autoFallback(true)                 // whether to fall back to auto-discovery when the explicit directory is invalid
        .poolSize(3)
        .timeout(Duration.ofSeconds(120))
        .build();
```

Catalog commands declare parameter types (`DATASET`, `STRING`, `INTEGER`, `REAL`, `BOOLEAN`, `ENUM`, `STRING_LIST`, `DATASET_LIST`, `KEY_VALUE_MAP`, `PATH`, `RAW_ARGS`), CLI flags, requiredness, enum values, multi-value counts and output types; every command supports `extra_args` to pass through arbitrary native arguments. Parameter validation and encoding errors use the `CMD_*` prefix.

### 4. Excluding Providers

`QgisRuntime.listAlgorithms(Set<String> excludedProviders)` is available on both the `qgis_process` and PyQGIS backends:

```java
List<RawAlgorithmEntry> filtered = runtime.listAlgorithms(Set.of("grass", "qgis"));
```

- `null` or an empty set means all providers; provider names match exactly; a set containing `null` or blank values throws `PARAM_INVALID`.
- Only one `list` call is still issued; no extra process is started:
  - `qgis_process`: during parsing, Jackson's streaming parser calls `skipChildren()` on excluded providers, so no `JsonNode` or `RawAlgorithmEntry` is built for them.
  - PyQGIS: the exclusion list is sent with the `list` request; the worker skips excluded providers before building entries and serializing the response.

## Backend Comparison

| Aspect | `qgis_process` backend | PyQGIS worker backend | GDAL runtime |
|---|---|---|---|
| Entry class | `QgisProcessRuntime` (implements `QgisRuntime` + `PluginManagementRuntime`) | `PyQgisRuntime` (implements `QgisRuntime`) | `GdalRuntime` (standalone class with its own `GdalException`) |
| Mechanism | Starts a short-lived `qgis_process` process per call; arguments and results use the CLI JSON protocol | Long-lived Python process; initializes `QgsApplication` + Processing once and serves multiple calls over a stdin/stdout JSON Lines protocol | Starts a short-lived GDAL command-line tool process per call |
| Algorithm/capability scope | All available QGIS Processing providers (subject to the Profile's Python/plugin switches) | Full default Profile environment (enabled plugins with `hasProcessingProvider=yes`); `python`/`plugins`/`args` switches have no effect | Raw-argument execution of GDAL/OGR CLI tools (`gdal*`, `ogr*`, `nearblack`) plus a typed command catalog (33 commands covering probing, CRS, file-level raster/vector, VSI and multi-dimensional capabilities) |
| Per-process startup cost | ~1.5–3 s per call (`full` is heavier; `native-fast` is lighter) | One-time ~2 s per worker; subsequent small algorithms take milliseconds | Tens to a few hundred ms per call |
| Concurrency model | One fair semaphore per Runtime, at most `poolSize` short-lived processes; separate Runtime instances are independent | One pool per Runtime, at most `poolSize` resident workers; idle workers are reused; each worker handles one request at a time | Single pool; `GdalRuntimeProperties.poolSize` limits the number of concurrently running commands |
| Timeout semantics | `timeout` covers `list/help/plugins/execute`; on timeout the process tree is killed and `EXEC_TIMEOUT` is thrown | A per-request timeout kills the worker and throws `EXEC_TIMEOUT`; the next request recreates it; `startupTimeout` is also available | On timeout the process tree is killed and **no exception is thrown**; `GdalCmdResult.timedOut()==true` is returned |
| Non-zero exit | `execute` returns `RawExecutionResult.success=false`; other operations throw `PROCESS_FAILED` | Algorithm failure returns `RawExecutionResult.success=false`; worker application errors throw `ExecutionException` | Returns `GdalCmdResult.success()==false` with `exitCode/stdout/stderr`; no exception is thrown |
| Provider exclusion | Supported (streaming skip; excluded providers are never materialized) | Supported (filtered early inside the worker to reduce IPC) | Not applicable (tool-level invocation) |
| Plugin management | Supports `listPlugins()` / `enablePlugin(pluginId)` (writes QGIS configuration) | Not supported; newly enabled plugins are loaded by a new worker after `restart()` | Not applicable |
| Plugin update awareness | Takes effect on the next call (new process reloads configuration) | Running workers do not see configuration changes; call `restart()` (terminates in-flight requests of the old pool) or create a new instance | Not applicable |
| Close/restart semantics | `close()` sets a closed flag; calls waiting for a pool permit throw `RUNTIME_CLOSED`; with `closeGrace`, waits up to the grace period for in-flight calls, otherwise in-flight short-lived processes finish naturally | `close()` rejects new requests; with `closeGrace`, waits for in-flight requests before terminating workers; `restart()` immediately replaces the pool and terminates old workers while the runtime stays usable | `close()` sets a flag; with `closeGrace`, waits up to the grace period for in-flight commands; calls waiting for a pool permit throw `RUNTIME_CLOSED` |
| Memory profile | Almost no memory when idle; peak per process ~180 MB for `full`, ~90 MB for `native-fast` | ~175–185 MB per resident worker (not released until shutdown/reclaim); initialization cost is paid on first call/restart | Short-lived usage per command, released on completion |
| Environment discovery | Explicit path → `QGIS_PROCESS_PATH` → PATH → OSGeo4W layout (parses `*-bin.env` + GRASS variables) → common install directories | Explicit `python` → QGIS Python under OSGeo4W roots/PATH; the worker completes GRASS and enabled Processing plugin setup | Explicit `gdalBin` → `GDAL_BIN_PATH` → PATH → OSGeo4W/GDAL installation roots; `bin` layouts derive `GDAL_DATA`/`PROJ_*`/`GDAL_DRIVER_PATH` automatically |
| Typical use | One-off or occasional calls, plugin management / full QGIS behavior, strict alignment with QGIS algorithm definitions | Batch/high-frequency small algorithms (repeated calls in the same batch) to amortize startup cost | GDAL capabilities not wrapped by QGIS, or precise control over raw command-line arguments |
| Status logging | Enabled by `logging(true)`; emits `event=...` status events via `System.Logger` at INFO level | Same as left | Enabled by `logging(true)`; emits `event=...` status events via `System.Logger` at INFO level |

## Stability and Resource Guarantees

- **Concurrency**: `poolSize` sets the concurrency limit of each Runtime; when the limit is reached, caller threads block in a fair order. `queueTimeout` limits queue wait time (exceeding it throws `QUEUE_TIMEOUT`).
- **Timeouts**: minimum granularity is 1 ms; timeouts terminate the process tree/worker. Timeouts on `qgis_process` and PyQGIS throw `EXEC_TIMEOUT`; GDAL returns a result with `timedOut`.
- **Output limits**: `qgis_process`/GDAL keep at most the last 8 MB per stream; on overflow the output is prefixed with `[output truncated]` while draining continues; the PyQGIS worker caps a frame at 8M characters, queues at most 16 unread frames and keeps the last 4k characters of stderr.
- **Protocol validation**: `qgis_process` `algorithmId`/`pluginId` must match a safe character whitelist; JSON must be a single object and `run` must contain a `results` object; the worker handshake validates `protocol=1`.
- **Request interruption**: interrupting a PyQGIS request thread terminates the corresponding worker and clears residual frames; the next request recreates a worker automatically.
- **Shutdown**: `close()` is idempotent; calls after close throw `RUNTIME_CLOSED`. With `closeGrace`, `close()` rejects new requests and waits up to the grace period for in-flight tasks to finish. `PyQgisRuntime.restart()` reloads plugins and the QGIS Profile by immediately retiring the old worker pool and terminating in-flight requests; when using the algorithm layer, call `service.refresh()` after a restart (and optionally `service.refreshMetadata()` to synchronize the latest plugin algorithm definitions).

## Scope and Boundaries

**What this library covers**: discovery and launch of local QGIS/GDAL runtimes, per-Profile/concurrency/timeout control, raw algorithm listing/metadata/execution, raw GDAL command-line and command catalog execution, and multi-Runtime catalog synchronization and parameter validation in the algorithm layer.

**Capabilities and behavior boundaries**:

- Execution and catalog queries operate on explicit Runtime instances; algorithm execution must specify `runtimeId` explicitly. The library provides no automatic routing, priorities, cross-Runtime fallback or algorithm search APIs.
- Configuration is provided only through Java Builders/APIs; there is no configuration file loading, hot reload, structured error code enum, health checks/metrics or event mechanism.
- Concurrency control is a per-Runtime `poolSize` fair semaphore; `queueTimeout` is supported, but there is no unbounded queue limit, so callers still need to control their own thread pool concurrency.
- `close()` on `qgis_process`/GDAL does not terminate in-flight processes that have already started; with `closeGrace`, it waits up to the grace period for in-flight calls to complete. `close()` on PyQGIS terminates all workers after the grace wait, and `restart()` immediately terminates old workers (including in-flight requests). Resident PyQGIS workers have no idle auto-reclaim and must be rebuilt or released via `restart()`/`close()`.
- The verified protocol environment is QGIS 3.44.15; the PyQGIS backend always uses the full default Profile environment, and the `python`/`plugins`/`args` switches do not apply to it.
- Process output decoding: `qgis_process`/GDAL stdout and stderr are first decoded strictly as UTF-8; on invalid bytes the decoder falls back to the JVM `native.encoding`, and if that charset is unavailable, to UTF-8 with replacement. The PyQGIS worker's JSON Lines protocol streams are always UTF-8 encoded/decoded. Environment discovery covers OSGeo4W, PATH and common installation directories; macOS `.app`, conda and similar layouts require explicit paths for the actual environment. On Windows, input files read by a PyQGIS worker may stay open while the worker lives and are released after restart or close.
- The three modules are independent: `gdal-runtime-for-java` does not depend on `qgis-runtime-for-java`, and `qgis-algorithm-for-java` depends only on the `api` and `raw` packages of `qgis-runtime-for-java`.

**Out of scope**:

- Algorithm classification, search, automatic routing, priorities or cross-Runtime automatic fallback.
- Long-running task orchestration, distributed scheduling, workflow engines or network services.
- Configuration file (YAML, etc.) loading, configuration hot reload, structured error code enums, `health/stats` metrics and events.
- File format parsing/reading/writing (delegated to QGIS/GDAL algorithms), nor business semantics or lifecycle management of output files.
- Protocol adaptation across major QGIS versions. The currently verified version is QGIS 3.44.15; other versions require verification of the corresponding protocol contract.

**Security and trust boundaries**:

- Callers are trusted. The implementation uses no shell and applies basic validation to `qgis_process` arguments and GDAL tool names; child processes filter sensitive inherited environment variables by default (`environmentBlocklist` is configurable); QGIS plugins and algorithm code run with the current user's privileges.
- The GDAL runtime accepts raw arguments: `--config`, `/vsicurl/`, database connections, arbitrary writable output paths and similar features are high-privilege capabilities; for untrusted callers, add isolation at the level of argument whitelists, low-privilege users/containers, and network blocking.
- No sandbox isolation is guaranteed; the default environment variable blocklist covers only common sensitive key patterns, and non-sensitive variables are still inherited by child processes. For stronger isolation, start the JVM with an explicit whitelist or a cleaned runtime environment.

**Plugin and algorithm coverage**:

- New plugins must be installed in the QGIS plugin directory, declare `hasProcessingProvider=yes` and be enabled in the QGIS configuration of the target Profile; `qgis_process` Profiles with `plugins=NONE` or `python=false` do not load Python plugin algorithms.
- The PyQGIS worker ignores the `python`/`plugins`/`args` settings on the Profile and always enables Processing plugins of the default Profile; newly added plugins require `restart()`.
- On the verified machine with QGIS 3.44, `full` exposes 736 algorithms; QGIS's `gdal` provider wraps only 57 algorithms, which is why `gdal-runtime-for-java` is provided to run raw GDAL command-line tools and a typed command catalog covering probing, CRS diagnostics, driver/format capabilities, VSI and multi-dimensional capabilities not covered by QGIS algorithms.

## FAQ

**Cannot find `qgis_process` or QGIS Python (`ENV_NOT_FOUND`)?**

Pass the paths explicitly when constructing the Runtime: `QgisProcessRuntimeProperties.Builder.qgisProcess(Path)` for `qgis_process` and `PyQgisRuntimeProperties.Builder.python(Path)` for QGIS Python; `qgis_process` can also be specified through the `QGIS_PROCESS_PATH` environment variable. See [Common Installation Paths](#common-installation-paths) for typical locations. Auto-discovery covers OSGeo4W, PATH and standard installation directories; macOS `.app`, conda and similar layouts must be specified explicitly.

**The `qgis_process` backend fails to start or runs algorithms abnormally in a headless Linux environment?**

Set `QT_QPA_PLATFORM=offscreen` in the environment that starts the JVM; the PyQGIS worker sets this variable internally by default, while the `qgis_process` backend inherits the caller's environment.

**Algorithms from a newly enabled Processing plugin do not appear in the catalog?**

Confirm the plugin declares `hasProcessingProvider=yes` and is enabled in the target QGIS Profile. On the `qgis_process` backend, call `PluginManagementRuntime.enablePlugin(pluginId)` and the change takes effect on the next call; the PyQGIS worker requires `restart()` to rebuild the worker pool. Profiles with `plugins=NONE` or `python=false` do not load Python plugin algorithms.

**`EXTENT` throws `PARAM_INVALID` when passed `"0,4,0,4 [EPSG:4326]"`?**

The algorithm layer's extent parameter accepts only four plain numeric values (`xMin,xMax,yMin,yMax`) or a layer reference, not a CRS suffix; specify the coordinate reference separately through the corresponding parameter such as `TARGET_CRS`, for example `"0,4,0,4"` with `TARGET_CRS=EPSG:4326`.

**The same algorithm returns a different `provider.version` or plugin set on the `qgis_process` and PyQGIS backends?**

Both backends use the same model and semantics for identically named fields; values a backend cannot provide are represented as `null`, an empty list or `false`. For example, PyQGIS has no API to read the provider version, so `provider.version` is `null`, and its Registry also contains an empty `project` Provider. See [QGIS_RUNTIME.en.md](QGIS_RUNTIME.en.md) for field-level details.

**On Windows, a PyQGIS worker keeps input files occupied so they cannot be deleted or overwritten?**

While a worker is alive it may keep datasets it has read open; call `restart()` or `close()` to release them, or close the Runtime when the batch finishes.

**Why does a GDAL command timeout not throw an exception?**

Timeouts are returned as command results: `GdalCmdResult.timedOut()==true`, `success()==false`, together with the captured `stdout`/`stderr`, exit code and duration. Only environment, tool, parameter and process startup errors throw `GdalException`.

**What is the difference between `success()==false` and an exception?**

Failure of the algorithm itself (non-zero exit or reported failure) is returned through the result object with `success()==false`, and output fields, `stdout`, `stderr` and error messages remain readable. Infrastructure errors such as a missing environment (`ENV_NOT_FOUND`), timeout, protocol errors and parameter validation failures (`PARAM_INVALID`/`CMD_*`) throw `ExecutionException`, `AlgorithmException` or `GdalException`.

## Documentation

| Document | Contents |
|---|---|
| [QGIS_RUNTIME.en.md](QGIS_RUNTIME.en.md) | `qgis-runtime-for-java` public API: `QgisRuntime` contract, Profile and Properties, `qgis_process`/PyQGIS backends, `Raw*` data models, error prefixes |
| [GDAL_RUNTIME.en.md](GDAL_RUNTIME.en.md) | `gdal-runtime-for-java` public API: `GdalRuntime` raw command line, `GdalCmdService` typed command catalog, custom command injection |
| [QGIS_ALGORITHM.en.md](QGIS_ALGORITHM.en.md) | `qgis-algorithm-for-java` public API: multi-Runtime algorithm catalog, typed parameter and output models, parameter validation and encoding, execution service, object mapping interfaces |

## Contributing

Feedback and suggestions via GitHub [Issues](https://github.com/cxyuanxiaoli/Qgis-For-Java/issues) are welcome, as are Pull Requests. Before submitting, make sure the changes pass `mvn clean test`; real-environment integration tests require local QGIS/GDAL installations and are triggered with `QGIS_IT=true` and `GDAL_IT=true`. When reporting an issue, please include the JDK, operating system, QGIS/GDAL versions and a minimal reproducer.

## Modules and Documentation

```text
qgis-java-parent
├── qgis-runtime-for-java        runtime (api / qgisprocess / pyqgis)
├── gdal-runtime-for-java        standalone GDAL runtime and command catalog (org.lzz.gdal.runtime)
├── qgis-algorithm-for-java      algorithm adapter layer (depends on runtime)
├── README.md                    overview, quick start, comparison and boundaries (Chinese)
├── README.en.md                 overview, quick start, comparison and boundaries (English)
├── QGIS_RUNTIME.md              runtime public API reference (Chinese)
├── QGIS_RUNTIME.en.md           runtime public API reference (English)
├── GDAL_RUNTIME.md              gdal-runtime-for-java public API reference (Chinese)
├── GDAL_RUNTIME.en.md           gdal-runtime-for-java public API reference (English)
├── QGIS_ALGORITHM.md            algorithm adapter layer public API reference (Chinese)
├── QGIS_ALGORITHM.en.md         algorithm adapter layer public API reference (English)
└── LICENSE                      Apache License 2.0
```

## License

This project is licensed under the [Apache License 2.0](LICENSE).
