# QGIS for Java

![Java](https://img.shields.io/badge/Java-21-orange.svg)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![English](https://img.shields.io/badge/lang-English-blue.svg)](README.en.md)
[![CI](https://github.com/cxyuanxiaoli/Qgis-For-Java/actions/workflows/ci.yml/badge.svg)](https://github.com/cxyuanxiaoli/Qgis-For-Java/actions/workflows/ci.yml)

`org.lzz.qgis` 是面向 Java 21 的本地地理空间处理组件，通过受控子进程封装 QGIS（`qgis_process`、PyQGIS）与 GDAL 的本地执行能力。组件不依赖 JNI，不引入网络服务，进程间通过标准输入/输出管道及 JSON 协议进行通信。

## 目录

- [简介](#简介)
- [功能范围](#功能范围)
- [环境要求与构建](#环境要求与构建)
- [依赖坐标](#依赖坐标)
- [快速开始](#快速开始)
- [能力对比](#能力对比)
- [稳定性与资源约定](#稳定性与资源约定)
- [适用范围与使用边界](#适用范围与使用边界)
- [常见问题](#常见问题)
- [文档](#文档)
- [参与贡献](#参与贡献)
- [模块与文档](#模块与文档)
- [许可证](#许可证)

## 简介

项目包含三个模块：

| 模块 | 说明 |
|---|---|
| `qgis-runtime-for-java` | 底层运行环境：发现本机 QGIS 安装、按单个 Profile 管理同构进程池、执行算法并返回原始结构化结果 |
| `gdal-runtime-for-java` | 独立 GDAL 模块（`org.lzz.gdal.runtime` / `algorithm` / `algorithm.catalog` / `algorithm.descriptor`）：GDAL 原始命令行运行与 33 条类型化命令目录（支持注入自定义命令目录），自带 `GdalException`，不依赖其他模块 |
| `qgis-algorithm-for-java` | 算法适配层：聚合多个 Runtime、去重算法摘要目录、懒加载类型化算法详情、校验与编码参数、适配执行结果，并支持自定义对象映射接口 |

每个 Runtime 实例对应**一个 Profile 与一个同构进程池**；不同启动配置通过创建多个 Runtime 实例隔离，生命周期各自独立。`org.lzz.qgis.runtime.api` 提供公共契约接口与异常，`Raw*` 原始数据模型位于 `org.lzz.qgis.runtime.raw`。

核心设计目标：

- **本地化执行**：不引入网络通信，进程间以 stdin/stdout 及 JSON 交互；命令通过参数列表传入 `ProcessBuilder`，不经过 shell。
- **多执行环境**：同一 `QgisRuntime` 接口支持 `qgis_process` 短进程后端与常驻 PyQGIS worker 后端；GDAL 能力由独立模块提供。
- **资源可控**：按 Runtime 配置并发上限（`poolSize`）、单次执行超时（`timeout`）、排队等待上限（`queueTimeout`）与优雅关闭宽限（`closeGrace`），并限制输出捕获上限；超时触发进程树终止。
- **配置驱动**：Profile 通过 Java Builder 定义，作为单个 Runtime 的配置载体；`qgis_process` 的 Python 与插件开关可组合为不同执行形态。
- **算法自动发现**：目录刷新后可自动纳入新启用的 Processing 插件算法，无需调整执行层代码。

## 功能范围

- **运行环境发现**：定位本机 `qgis_process` 可执行文件、QGIS Python 解释器及 GDAL 命令行工具，并自动补全 OSGeo4W 风格的启动环境（DLL/PATH、`QGIS_PREFIX_PATH`、GRASS、`GDAL_DATA`、PROJ 数据等）。
- **算法目录与元数据**：按 Runtime 查询全部 Processing Provider 及其算法数量，查询可用算法列表、参数与输出元数据（`help`），支持按 provider 排除算法以降低同步与查询开销。
- **QGIS 算法执行**：通过 `qgis_process` 或常驻 PyQGIS worker 执行算法并返回原始结构化结果；PyQGIS worker 适用于批量、高频的小算法调用场景。
- **GDAL 命令行执行与探测**：提供 `gdalwarp`、`ogr2ogr`、`gdalinfo` 等 GDAL 原始命令行工具的受控执行能力，以及类型化命令目录，覆盖 QGIS 未涉及的探测、CRS 诊断、驱动/格式能力、VSI 与多维能力。
- **算法适配层**：在 `qgis-algorithm-for-java` 中维护多 Runtime 去重目录与可用性集合，按 `(runtimeId, algorithmId)` 懒加载 `help` 元数据并解析为类型化参数模型，基于显式 `runtimeId` 完成参数校验、编码与执行。

## 环境要求与构建

- JDK 21
- Maven 3.9+
- 运行时依赖本机安装：
  - QGIS 3.x（`qgis_process` 用于 `qgisprocess` 后端；带 PyQGIS 的 Python 环境用于 `pyqgis` 后端）
  - GDAL 命令行工具（仅使用 `gdal-runtime-for-java` 需要）
- 已验证环境：Windows + OSGeo4W + QGIS 3.44.15 + GDAL 3.13.3。Unix 下同样按真实可执行文件启动（不使用 `.bat` 包装脚本）；其他平台与安装布局的支持范围见“适用范围与使用边界”。

```bash
git clone https://github.com/cxyuanxiaoli/Qgis-For-Java.git
cd Qgis-For-Java

mvn clean test
mvn clean package
mvn clean install   # 安装父 POM 与三个模块到本地 Maven 仓库
```

产物：

- `qgis-runtime-for-java/target/qgis-runtime-for-java-1.0.0.jar`
- `gdal-runtime-for-java/target/gdal-runtime-for-java-1.0.0.jar`
- `qgis-algorithm-for-java/target/qgis-algorithm-for-java-1.0.0.jar`

每个模块同时生成 `-sources.jar` 与 `-javadoc.jar`。

## 依赖坐标

本仓库以源码形式发布，未托管到公共 Maven 仓库；以下坐标在克隆仓库并执行 `mvn clean install` 后生效。三个模块 `groupId` 均为 `org.lzz.qgis`，当前版本 `1.0.0`，按需引入：

```xml
<!-- 算法适配层：传递依赖 qgis-runtime-for-java -->
<dependency>
    <groupId>org.lzz.qgis</groupId>
    <artifactId>qgis-algorithm-for-java</artifactId>
    <version>1.0.0</version>
</dependency>

<!-- GDAL 独立模块：不依赖其他模块 -->
<dependency>
    <groupId>org.lzz.qgis</groupId>
    <artifactId>gdal-runtime-for-java</artifactId>
    <version>1.0.0</version>
</dependency>
```

仅使用底层运行时时直接引入 `org.lzz.qgis:qgis-runtime-for-java:1.0.0`。父 POM 为 `org.lzz.qgis:qgis-java-parent:1.0.0`。

## 快速开始

以下示例显式传入本机工具路径（示例为 Windows OSGeo4W 安装布局，请按实际安装调整；常见路径见下表），不依赖自动探测。省略路径配置时，各 Runtime 仍会按环境变量、PATH 与标准安装目录自动发现。

### 常见安装路径

| 组件 | Windows（OSGeo4W） | Linux | macOS |
|---|---|---|---|
| `qgis_process` | `C:/OSGeo4W/apps/qgis-ltr/bin/qgis_process.exe`（非 LTR 为 `apps/qgis/bin/qgis_process.exe`） | `/usr/bin/qgis_process` | `/Applications/QGIS.app/Contents/MacOS/bin/qgis_process` |
| QGIS Python | `C:/OSGeo4W/bin/python3.exe` | `/usr/bin/python3` | `/Applications/QGIS.app/Contents/MacOS/bin/python3` |
| GDAL bin 目录 | `C:/OSGeo4W/bin` | `/usr/bin` | `/opt/homebrew/bin` |

Windows 独立安装版布局类似，`qgis_process.exe` 位于安装目录的 `apps/qgis*/bin/` 下；其他安装方式（conda、Flatpak 等）以实际路径为准。

### 1. 算法服务聚合多个 Runtime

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
    // 必须显式指定 runtimeId；首次执行时按需加载 help 元数据并校验参数
    ExecutionResult result = service.execute(
            new ExecutionRequest("native:centroids", "pyqgis", params));
    System.out.println(result.success() + " -> " + result.outputs());
}
```

零配置：`new QgisProcessRuntime(QgisProcessRuntimeProperties.defaults())` 会自动发现 `qgis_process` 并生成 `default` Profile（`plugins=ALL`、`poolSize=2`、`timeout=120s`）。

仅使用 runtime 层时，可通过 `QgisRuntime` 的 `listAlgorithms`、`getAlgorithmHelp` 与 `execute` 方法直接调用；`enablePlugin` 等插件管理能力由 `PluginManagementRuntime` 提供。

### 2. 单独使用 Runtime

```java
try (QgisRuntime runtime = new QgisProcessRuntime(QgisProcessRuntimeProperties.builder()
        .qgisProcess(Path.of("D:/OSGeo4W/apps/qgis-ltr/bin/qgis_process.exe"))
        .profile(QgisProcessProfile.nativeFastBuilder().build()) // --no-python + 跳过插件
        .build())) {
    List<RawAlgorithmEntry> algorithms = runtime.listAlgorithms(Set.of("pdal"));
    RawAlgorithmHelp help = runtime.getAlgorithmHelp("native:buffer");
    RawExecutionResult result = runtime.execute("native:centroids", Map.of(
            "INPUT", Path.of("C:/data/in.geojson"),
            "OUTPUT", Path.of("C:/data/out.geojson")));
}
```

PyQGIS 后端：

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

    runtime.restart(); // 重建 worker 池，使之后在 QGIS Profile 中新启用的插件生效
}
```

PyQGIS 后端可与算法层组合使用：`new QgisAlgorithmServiceImpl(runtime)`；该后端未实现插件管理能力。

### 3. 使用 GDAL 原始命令行与命令目录

```java
try (GdalRuntime gdal = new GdalRuntime(GdalRuntimeProperties.builder()
             .gdalBin(Path.of("D:/OSGeo4W/bin"))
             .build());
     GdalCmdService commands = new GdalCmdService(gdal)) {
    List<String> tools = gdal.listTools(); // gdalinfo、gdalwarp、ogr2ogr、...
    GdalCmdResult raw = gdal.run("gdalwarp", List.of(
            "-t_srs", "EPSG:3857", "-r", "bilinear", "in.tif", "out.tif"));
    GdalCmdResult info = commands.execute("gdalinfo",
            Map.of("input", Path.of("out.tif"), "stats", true));
    List<GdalOptionDescriptor> options = commands.describeOptions("raster.mosaic");
}
```

自定义工具目录与并发/超时：

```java
GdalRuntimeProperties props = GdalRuntimeProperties.builder()
        .gdalBin(Path.of("D:/OSGeo4W/bin")) // 显式指定 GDAL 可执行文件目录
        .autoFallback(true)                 // 显式目录无效时是否回退自动发现
        .poolSize(3)
        .timeout(Duration.ofSeconds(120))
        .build();
```

目录命令声明了参数类型（`DATASET`、`STRING`、`INTEGER`、`REAL`、`BOOLEAN`、`ENUM`、`STRING_LIST`、`DATASET_LIST`、`KEY_VALUE_MAP`、`PATH`、`RAW_ARGS`）、CLI 标志、必填性、枚举取值、多值个数与输出类型；每条命令均支持 `extra_args` 透传任意原生参数。参数校验与编码错误使用 `CMD_*` 前缀。

### 4. 排除指定 provider

`QgisRuntime.listAlgorithms(Set<String> excludedProviders)` 在 `qgis_process` 与 PyQGIS 后端均可用：

```java
List<RawAlgorithmEntry> filtered = runtime.listAlgorithms(Set.of("grass", "qgis"));
```

- `null` 或空集等价于全量；provider 按精确值匹配；集合含 `null`/空白抛 `PARAM_INVALID`。
- 仍只触发一次 `list`，不增加额外进程：
  - `qgis_process`：解析阶段通过 Jackson 流式解析器对被排除 provider 执行 `skipChildren()`，不构建对应的 `JsonNode` 与 `RawAlgorithmEntry`。
  - PyQGIS：排除列表随 `list` 请求发给 worker，worker 在构造条目和序列化响应前跳过。

## 能力对比

| 维度 | `qgis_process` 后端 | PyQGIS worker 后端 | GDAL 运行时 |
|---|---|---|---|
| 入口类 | `QgisProcessRuntime`（实现 `QgisRuntime` + `PluginManagementRuntime`） | `PyQgisRuntime`（实现 `QgisRuntime`） | `GdalRuntime`（独立类，自带 `GdalException`） |
| 底层机制 | 每次调用启动一个短命 `qgis_process` 进程，实参/结果走 CLI JSON 协议 | 常驻 Python 进程，一次初始化 `QgsApplication` + Processing，通过 stdin/stdout JSON Lines 协议多次调用 | 每次调用启动一个短命 GDAL 命令行工具进程 |
| 算法/能力范围 | QGIS Processing 全部可用 provider（受 Profile 的 Python/插件开关影响） | 默认 Profile 完整环境（`hasProcessingProvider=yes` 的已启用插件）；`python`/`plugins`/`args` 开关不生效 | GDAL/OGR CLI 工具（`gdal*`、`ogr*`、`nearblack`）原始参数执行，及类型化命令目录（33 条，覆盖探测、CRS、文件级栅格/矢量、VSI、多维） |
| 进程初始化开销 | 每次约 1.5～3s（`full` 更重；`native-fast` 较轻） | 一次性约 2s/worker；后续小算法毫秒级 | 每次约几十～几百 ms |
| 并发模型 | 每 Runtime 一个公平信号量，最大 `poolSize` 个短进程；不同 Runtime 实例独立 | 每 Runtime 一个池，最多 `poolSize` 个常驻 worker；空闲复用；一个 worker 同一时刻只处理一个请求 | 单一池，`GdalRuntimeProperties.poolSize` 限制同时运行的命令数 |
| 超时语义 | `timeout` 覆盖 `list/help/plugins/execute`；超时杀进程树并抛 `EXEC_TIMEOUT` | 每次请求超时杀 worker 并抛 `EXEC_TIMEOUT`，下次请求重建；另有 `startupTimeout` | 超时杀进程树，**不抛异常**，通过 `GdalCmdResult.timedOut()==true` 返回 |
| 非零退出 | `execute` 返回 `RawExecutionResult.success=false`；其他操作抛 `PROCESS_FAILED` | 算法失败返回 `RawExecutionResult.success=false`；worker 应用错误抛 `ExecutionException` | 返回 `GdalCmdResult.success()==false` + `exitCode/stdout/stderr`，不抛异常 |
| Provider 排除 | 支持（流式跳过，不物化被排除 provider） | 支持（worker 内提前过滤，减少 IPC） | 不适用（工具级调用） |
| 插件管理 | 支持 `listPlugins()` / `enablePlugin(pluginId)`（写入 QGIS 配置） | 不支持；新启用插件需 `restart()` 后由新 worker 加载 | 不适用 |
| 插件更新感知 | 下一次调用自动生效（新进程重新加载） | 已启动 worker 不感知配置变更；需调用 `restart()`（将终止旧池在途请求）或重建实例 | 不适用 |
| 关闭/重启语义 | `close()` 置关闭标记、等待池许可的调用抛 `RUNTIME_CLOSED`；配置 `closeGrace` 时等待在途调用宽限结束，否则在途短进程自然结束 | `close()` 拒绝新请求，配置 `closeGrace` 时先等待在途请求后终止 worker；`restart()` 立即替换池并终止旧 worker，runtime 保持可用 | `close()` 置标记；配置 `closeGrace` 时等待在途命令宽限结束；等待池许可的调用抛 `RUNTIME_CLOSED` |
| 内存特征 | 空闲时几乎不占内存；单进程峰值 `full` 约 180MB、`native-fast` 约 90MB | 每个常驻 worker 约 175～185MB（不归还，直到关停/回收）；首次调用/重启后承担初始化 | 随命令短暂占用，结束归还 |
| 环境发现 | 显式路径 → `QGIS_PROCESS_PATH` → PATH → OSGeo4W 布局（解析 `*-bin.env` + GRASS 变量）→ 常见安装目录 | 显式 `python` → OSGeo4W 根目录/PATH 中的 QGIS Python；worker 内补齐 GRASS 与已启用 Processing 插件 | 显式 `gdalBin` → `GDAL_BIN_PATH` → PATH → OSGeo4W/GDAL 安装根；`bin` 布局自动推导 `GDAL_DATA`/`PROJ_*`/`GDAL_DRIVER_PATH` |
| 典型场景 | 单次或零散调用、需要插件管理/完整 QGIS 行为、算法与参数严格对齐 QGIS | 批量/高频小算法（同一批任务反复调用），想摊薄启动成本 | 需要 QGIS 未封装的 GDAL 能力或精确控制原始命令行参数 |
| 状态日志 | `logging(true)` 开启，经 `System.Logger` INFO 输出 `event=...` 状态事件 | 同左 | `logging(true)` 开启，经 `System.Logger` INFO 输出 `event=...` 状态事件 |

## 稳定性与资源约定

- **并发**：`poolSize` 定义每个 Runtime 的并发上限；达到上限时调用线程按公平策略阻塞等待。可通过 `queueTimeout` 限制排队等待时间（超出抛 `QUEUE_TIMEOUT`）。
- **超时**：最小粒度 1ms；超时会终止进程树/worker。`qgis_process` 与 PyQGIS 的超时抛 `EXEC_TIMEOUT`；GDAL 以 `timedOut` 结果返回。
- **输出上限**：`qgis_process`/GDAL 每流最多保留 8MB 尾部，超出后标记 `[output truncated]` 并继续 drain；PyQGIS worker 单帧上限 8M 字符、待读帧队列上限 16、stderr 尾部保留 4k 字符。
- **协议校验**：`qgis_process` 的 `algorithmId`/`pluginId` 需符合安全字符白名单；JSON 要求单个对象，`run` 必须包含 `results` 对象；worker 握手校验 `protocol=1`。
- **请求中断**：PyQGIS 请求线程被中断会终止对应 worker 并清理残留帧；下次请求自动重建 worker。
- **关闭**：`close()` 幂等；关闭后调用抛 `RUNTIME_CLOSED`。配置 `closeGrace` 时，`close()` 在拒绝新请求后最多等待宽限时间让在途任务完成。`PyQgisRuntime.restart()` 用于重新读取插件与 QGIS Profile，等价于立即淘汰旧 worker 池并终止在途请求；使用算法层时重启后需调用 `service.refresh()`（如需同步最新插件算法定义可再调用 `service.refreshMetadata()`）。

## 适用范围与使用边界

**本库负责**：本地 QGIS/GDAL 运行环境的发现与启动、单 Profile/并发/超时控制、原始算法列表/元数据/执行、GDAL 原始命令行与命令目录执行，以及算法层多 Runtime 目录同步与参数校验。

**能力与行为边界**：

- 执行与目录查询都基于显式 Runtime 实例；算法执行必须显式指定 `runtimeId`。库内不提供自动路由、优先级、跨 Runtime 降级或算法检索 API。
- 配置仅通过 Java Builder/API 提供，不包含配置文件加载、热更新、结构化错误码枚举、健康检查/统计指标与事件机制。
- 并发控制是每个 Runtime 的 `poolSize` 公平信号量；支持 `queueTimeout`，但没有无界队列上限，调用方仍需控制自身线程池并发度。
- `qgis_process`/GDAL 的 `close()` 不终止已启动的在途进程；配置 `closeGrace` 时会在宽限时间内等待在途调用完成。PyQGIS 的 `close()` 在宽限等待后终止全部 worker，`restart()` 立即终止旧 worker（含在途请求）。PyQGIS 长驻 worker 没有空闲自动回收，需通过 `restart()`/`close()` 主动重建或释放。
- 已验证协议环境为 QGIS 3.44.15；PyQGIS 后端固定使用默认 Profile 的完整环境，`python`/`plugins`/`args` 开关不参与其语义。
- 进程输出解码：`qgis_process`/GDAL 的 stdout、stderr 先按 UTF-8 严格解码，出现非法字节时回退到 JVM `native.encoding`，该字符集不可用时按 UTF-8 替换解码；PyQGIS worker 的 JSON Lines 协议流固定按 UTF-8 编解码。环境发现覆盖 OSGeo4W、PATH 与常见安装目录，macOS `.app`、conda 等布局需按实际环境配置显式路径。Windows 上 PyQGIS worker 读取的输入文件在 worker 存活期间可能保持打开，重启或关闭后释放。
- 三个模块彼此独立：`gdal-runtime-for-java` 不依赖 `qgis-runtime-for-java`，`qgis-algorithm-for-java` 只依赖 `qgis-runtime-for-java` 的 `api` 与 `raw` 包。

**本库不负责**：

- 算法分类、检索、自动路由、优先级或跨 Runtime 自动降级。
- 长期任务编排、分布式调度、工作流引擎或网络服务。
- 配置文件（YAML 等）加载、配置热更新、结构化错误码枚举、`health/stats` 指标与事件。
- 文件格式解析/读写（交给 QGIS/GDAL 算法），也不管理输出文件的业务语义与生命周期。
- 跨 QGIS 大版本的协议适配。当前已验证版本为 QGIS 3.44.15，其他版本需完成对应协议契约验证。

**安全与信任边界**：

- 调用方为可信主体。实现不使用 shell，并对 `qgis_process` 参数与 GDAL 工具名实施基础校验；子进程默认过滤敏感继承环境变量（`environmentBlocklist` 可配置），QGIS 插件与算法代码在当前用户权限下执行。
- GDAL 运行时接受原始参数：`--config`、`/vsicurl/`、数据库连接、任意可写输出路径等都属于高权限能力；如面向不可信调用方，需在参数白名单、低权限用户/容器、禁网等层面额外隔离。
- 不提供沙箱隔离保证；默认环境变量黑名单仅覆盖常见敏感键名模式，非敏感变量仍会被子进程继承，如需更强隔离应通过显式白名单/清理后的运行环境启动 JVM。

**插件与算法覆盖**：

- 新插件必须安装到 QGIS 插件目录、声明 `hasProcessingProvider=yes` 并在目标 Profile 对应的 QGIS 配置中启用；`qgis_process` 的 `plugins=NONE` 或 `python=false` Profile 不加载 Python 插件算法。
- PyQGIS worker 忽略 Profile 上的 `python`/`plugins`/`args` 设置，始终启用默认 Profile 下的 Processing 插件；新增插件需 `restart()`。
- 本机使用 QGIS 3.44 实测 `full` 为 736 个算法；QGIS 的 `gdal` provider 仅封装 57 个算法，因此另提供 `gdal-runtime-for-java` 运行 GDAL 原始命令行与类型化命令目录，补充 QGIS 算法未覆盖的探测、CRS 诊断、驱动/格式能力、VSI 与多维能力。

## 常见问题

**找不到 `qgis_process` 或 QGIS Python（`ENV_NOT_FOUND`）？**

在构造 Runtime 时显式传入路径：`QgisProcessRuntimeProperties.Builder.qgisProcess(Path)` 指定 `qgis_process`，`PyQgisRuntimeProperties.Builder.python(Path)` 指定 QGIS Python；`qgis_process` 还可通过环境变量 `QGIS_PROCESS_PATH` 指定。常见路径见[常见安装路径](#常见安装路径)。自动发现覆盖 OSGeo4W、PATH 与标准安装目录，macOS `.app`、conda 等布局需显式指定。

**Linux 无显示环境下 `qgis_process` 后端启动失败或算法异常？**

在启动 JVM 的环境中设置 `QT_QPA_PLATFORM=offscreen`；PyQGIS worker 已在进程内默认设置该变量，`qgis_process` 后端沿用调用方环境。

**新启用的 Processing 插件算法没有出现在目录中？**

确认插件声明了 `hasProcessingProvider=yes` 并在目标 QGIS Profile 中启用。`qgis_process` 后端可调用 `PluginManagementRuntime.enablePlugin(pluginId)`，下一次调用自动生效；PyQGIS worker 需调用 `restart()` 重建 worker 池。`plugins=NONE` 或 `python=false` 的 Profile 不加载 Python 插件算法。

**`EXTENT` 传入 `"0,4,0,4 [EPSG:4326]"` 报 `PARAM_INVALID`？**

算法层的范围参数只接受纯数字的 `xMin,xMax,yMin,yMax` 或图层引用，不接受 CRS 后缀；坐标参考由 `TARGET_CRS` 等对应参数单独指定，例如 `"0,4,0,4"` 配合 `TARGET_CRS=EPSG:4326`。

**同一算法在 `qgis_process` 与 PyQGIS 后端返回的 `provider.version` 或插件集合不同？**

两个后端对同名字段使用相同模型与语义，后端无法提供的值以 `null`、空列表或 `false` 表示。例如 PyQGIS 没有读取 provider 版本的 API，`provider.version` 为 `null`，其 Registry 还会包含空的 `project` Provider。字段级说明见 [QGIS_RUNTIME.md](QGIS_RUNTIME.md)。

**Windows 上 PyQGIS worker 占用了输入文件，无法删除或覆盖？**

worker 存活期间可能保持已读取的数据集打开；调用 `restart()` 或 `close()` 后释放，或在批处理结束后关闭 Runtime。

**GDAL 命令超时为什么不抛异常？**

超时作为命令结果返回：`GdalCmdResult.timedOut()==true`、`success()==false`，并带有已捕获的 `stdout`/`stderr`、退出码与耗时；只有环境、工具、参数与进程启动类错误才抛 `GdalException`。

**`success()==false` 与抛出异常有什么区别？**

算法本身执行失败（非零退出或返回失败）通过结果对象的 `success()==false` 返回，可读取输出字段、`stdout`、`stderr` 与错误信息；环境缺失（`ENV_NOT_FOUND`）、超时、协议错误、参数校验失败（`PARAM_INVALID`/`CMD_*`）等基础设施错误抛出 `ExecutionException`、`AlgorithmException` 或 `GdalException`。

## 文档

| 文档 | 内容 |
|---|---|
| [QGIS_RUNTIME.md](QGIS_RUNTIME.md) | `qgis-runtime-for-java` 公开 API：`QgisRuntime` 契约、Profile 与 Properties、`qgis_process`/PyQGIS 后端、`Raw*` 数据模型、错误前缀 |
| [GDAL_RUNTIME.md](GDAL_RUNTIME.md) | `gdal-runtime-for-java` 公开 API：`GdalRuntime` 原始命令行、`GdalCmdService` 类型化命令目录、自定义命令注入 |
| [QGIS_ALGORITHM.md](QGIS_ALGORITHM.md) | `qgis-algorithm-for-java` 公开 API：多 Runtime 算法目录、类型化参数与输出模型、参数校验与编码、执行服务、对象映射接口 |

英文版：[QGIS_RUNTIME.en.md](QGIS_RUNTIME.en.md)、[GDAL_RUNTIME.en.md](GDAL_RUNTIME.en.md)、[QGIS_ALGORITHM.en.md](QGIS_ALGORITHM.en.md)。

## 参与贡献

欢迎通过 GitHub [Issues](https://github.com/cxyuanxiaoli/Qgis-For-Java/issues) 反馈问题或提出建议，Pull Request 同样欢迎。提交前请确认改动可通过 `mvn clean test`；真实环境集成测试需本机安装 QGIS/GDAL，并设置 `QGIS_IT=true`、`GDAL_IT=true` 运行。反馈问题时请附上 JDK、操作系统、QGIS/GDAL 版本与最小复现代码。

## 模块与文档

```text
qgis-java-parent
├── qgis-runtime-for-java        运行时（api / qgisprocess / pyqgis）
├── gdal-runtime-for-java        独立 GDAL 运行时与命令目录（org.lzz.gdal.runtime）
├── qgis-algorithm-for-java      算法适配层（依赖 runtime）
├── README.md                    简介、快速开始、对比与使用边界（中文）
├── README.en.md                 overview, quick start, comparison and boundaries（英文）
├── QGIS_RUNTIME.md               runtime 公开 API 详细说明（中文）
├── QGIS_RUNTIME.en.md            runtime public API reference（英文）
├── GDAL_RUNTIME.md               gdal-runtime-for-java 公开 API 详细说明（中文）
├── GDAL_RUNTIME.en.md            gdal-runtime-for-java public API reference（英文）
├── QGIS_ALGORITHM.md             算法适配层公开 API 详细说明（中文）
├── QGIS_ALGORITHM.en.md          algorithm adapter layer public API reference（英文）
└── LICENSE                       Apache License 2.0
```

## 许可证

本项目采用 [Apache License 2.0](LICENSE) 许可。
