# qgis-runtime-for-java 公开 API 说明

简体中文 | [English](QGIS_RUNTIME.en.md)

本文档定义 `qgis-runtime-for-java` 模块的公开 API，包括公开类、接口、配置项及行为约定。包级私有实现（环境发现、进程池、进程执行器、Python worker 客户端、环境注入工具等）不属于对外 API，本文档不予展开。

文档语言：中文。

## 1. 包结构与版本

| 包 | 公开类型 | 说明 |
|---|---|---|
| `org.lzz.qgis.runtime.api` | `QgisRuntime`、`PluginManagementRuntime`、`RuntimeProfile`、`ExecutionException` | 后端无关的公共契约接口与异常 |
| `org.lzz.qgis.runtime.raw` | `RawProviderEntry`、`RawAlgorithmEntry`、`RawAlgorithmHelp`、`RawParameter`、`RawOutput`、`RawPluginEntry`、`RawExecutionResult` | 后端无关的原始数据模型 |
| `org.lzz.qgis.runtime.qgisprocess` | `QgisProcessRuntime`、`QgisProcessProfile`、`QgisProcessRuntimeProperties` | `qgis_process` 短进程后端 |
| `org.lzz.qgis.runtime.pyqgis` | `PyQgisRuntime`、`PyQgisRuntimeProperties`、`PyQgisProfile` | 常驻 PyQGIS worker 后端 |

- 基线：Java 21。
- 当前版本：`1.0.0`。
- 每个 Runtime 实例只对应一个 Profile 与一个同构进程池；需要多套启动配置时创建多个 Runtime 实例。
- 两个后端彼此独立，只共享 `api` 与 `raw` 包契约；GDAL 能力已独立为 `gdal-runtime-for-java` 模块；`qgis-algorithm-for-java` 依赖 runtime 的公开 API。

## 2. 通用约定

### 2.1 线程安全与阻塞语义

- 所有 Runtime 实例、Profile 与 Properties 对象构造完成后均不可变，方法可被多线程共享调用。
- `listAlgorithms`、`getAlgorithmHelp`、`listPlugins`、`enablePlugin`、`execute` 都是**同步阻塞**调用：调用线程等待子进程/worker 返回或超时。
- 并发上限由 `poolSize` 控制；达到上限时调用线程在公平信号量上等待，等待时间**不计入**单次执行超时。可通过 `queueTimeout` 为排队等待设置上限（超时抛 `QUEUE_TIMEOUT`）。每个 Runtime 实例只维护一个同构进程池，`poolSize` 即该实例的并发上限。
- 两个后端均支持 `closeGrace`：`close()` 先拒绝新请求，并在宽限时间内等待在途任务结束；未配置时不等待。PyQGIS 的 `restart()` 始终立即终止旧 worker。
- 子进程默认继承的敏感环境变量会被黑名单过滤（`environmentBlocklist`，默认包含 `*_TOKEN`、`*_SECRET`、`*_PASSWORD`、`*_API_KEY`、`AWS_SECRET_ACCESS_KEY`、`GITHUB_TOKEN` 等模式），再叠加启动所需的环境变量。
- 调用线程被中断时：等待池许可或等待结果的调用抛出 `ExecutionException`（消息前缀 `INTERRUPTED`）；正在运行的外部进程会被终止。

### 2.2 运行状态日志

- `QgisProcessRuntimeProperties.Builder.logging(boolean)` 与 `PyQgisRuntimeProperties.Builder.logging(boolean)` 控制该 Runtime 实例的状态监测日志，默认 `false`（关闭时不产生任何状态日志）。
- 开启后通过 JDK `System.Logger` 以 `INFO` 级别输出 `key=value` 结构化事件，logger 名称分别为 `org.lzz.qgis.runtime.qgisprocess` 与 `org.lzz.qgis.runtime.pyqgis`，消息带 `[<profileId>]` 前缀；宿主可通过 JUL 配置接收。
- 监测事件包括：`init`（解析到的可执行文件与池参数）、`acquired`（排队等待）、`command` / `request`（耗时、退出码、超时）、`worker_start` / `worker_discard`、`error`、`restart`、`close`。
- 日志仅包含标识符、路径、耗时、退出码与错误码前缀，不输出环境变量值、stdin 内容或算法参数值。
- 环境发现与目录同步的 `WARNING` 告警不受该开关控制，始终通过各自的 `System.Logger` 输出。

### 2.3 失败语义与异常前缀

Runtime 只抛一种公共异常 `ExecutionException`（`RuntimeException` 子类），消息格式为 `CODE: detail...`，调用方可通过前缀判断错误类别。算法/命令自身失败与基础设施失败区分如下：

- `qgis_process` / PyQGIS 后端：`execute` 的算法非零退出/算法内部失败优先通过 `RawExecutionResult.success()==false` 返回；启动失败、超时、协议错误、参数错误等抛 `ExecutionException`。
- GDAL 运行时（独立模块）：非零退出码与超时通过 `GdalCmdResult` 返回；只有环境、参数、工具、启动、关闭、中断等基础设施问题抛 `GdalException`。

常见错误前缀见第 8 节。

### 2.4 Provider 排除

`QgisRuntime.listAlgorithms(Set<String> excludedProviders)` 在 `qgis_process` 与 PyQGIS 后端均被重写为提前过滤：

- `excludedProviders == null` 或空集：等价于全量列表（与原单参数重载一致）。
- provider id 按 `RawAlgorithmEntry.provider()` 精确匹配（区分大小写）。
- 集合中出现 `null` 或空白字符串：抛 `ExecutionException("PARAM_INVALID: ...")`。
- 不新增进程/请求次数；`qgis_process` 用流式解析跳过被排除 provider 的 JSON 子树，PyQGIS 由 worker 在生成响应前过滤。

### 2.5 参数编码

- `qgis_process` 的 `execute(algorithmId, parameters)` 把 `parameters` 序列化为 `{"inputs":{...}}` 写入子进程 stdin；`parameters == null` 视为空映射；`java.nio.file.Path` 仅顶层值自动转字符串。runtime 不做必填/枚举等业务校验（由算法层 `QgisAlgorithmService` 完成）。
- PyQGIS 的 `execute` 将 `parameters` 作为 JSON 对象随请求发送；worker 内部会做必填、未知参数、枚举、布尔/数字等校验，校验失败抛 `ExecutionException`（前缀 `PARAM_*` 或 `ALGORITHM_NOT_FOUND` 等）。
- 命令始终以参数列表传给 `ProcessBuilder`，不经过 shell。

### 2.6 资源与输出上限

- 单次超时最小为 1ms；超时或中断会终止进程树/worker。
- `qgis_process`/GDAL 子进程的 stdout、stderr 每流最多保留尾部 8MB；发生截断时字符串以 `[output truncated]\n` 开头，并在后续数据上继续读取丢弃。
- PyQGIS worker：协议单帧上限 8M 字符、待读帧队列上限 16、stderr 仅保留尾部 4000 字符。
- `qgis_process`/GDAL 捕获的 stdout、stderr 先按 UTF-8 严格解码；存在非法字节时回退到 JVM `native.encoding` 对应字符集，若该字符集不可用则按 UTF-8 替换解码。PyQGIS worker 的 JSON Lines 协议流按 UTF-8 编解码。写入子进程的 stdin 一律为 UTF-8。
- `close()` 幂等；关闭后调用相关方法抛 `RUNTIME_CLOSED`。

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

| 方法 | 说明 | 失败/异常 |
|---|---|---|
| `profile()` | 返回该 Runtime 唯一的不可变 Profile（`RuntimeProfile` 视图，纯内存操作） | 不抛异常 |
| `listProviders()` | 返回该 Profile 当前可见的全部 Provider 列表（含 provider id、名称、版本、激活状态与算法数量） | 同 `listAlgorithms` 的 Profile/后端异常；`PROTOCOL_ERROR`（后端返回结构不合法） |
| `listAlgorithms()` | 返回该 Profile 当前可用的原始算法条目列表 | `RUNTIME_CLOSED`；后端调用失败可能抛 `EXEC_TIMEOUT`/`PROCESS_FAILED`/`PROTOCOL_ERROR`/`SPAWN_FAILED`/`WORKER_CRASHED` 等 |
| `listAlgorithms(excludedProviders)` | 返回排除指定 provider 后的算法列表；默认实现先校验集合再调用单参数版本并过滤；两个内置后端做了提前过滤优化 | 同上，另加 `PARAM_INVALID`（集合含 null/空白） |
| `getAlgorithmHelp(algorithmId)` | 返回算法原始参数/输出元数据 | `PARAM_INVALID`（algorithmId 为空白或格式非法）、`EXEC_TIMEOUT`、`PROCESS_FAILED`/`PROTOCOL_ERROR`/`ALGORITHM_NOT_FOUND` 等 |
| `execute(algorithmId, parameters)` | 同步执行一个算法，返回原始结果 | 算法失败返回 `success=false` 的结果；基础设施失败抛异常，见 2.3 |
| `close()` | 关闭 Runtime；幂等 | 不抛异常（内部清理错误忽略） |

说明：

- `listAlgorithms` 的默认实现用于自定义 `QgisRuntime` 实现；若不重写，排除逻辑在 Java 侧全量过滤后进行。
- 接口本身不包含插件管理方法，插件能力见 `PluginManagementRuntime`。
- 线程安全与阻塞语义见 2.1。

### 3.2 `PluginManagementRuntime`

```java
public interface PluginManagementRuntime extends QgisRuntime {
    List<RawPluginEntry> listPlugins();
    void enablePlugin(String pluginId);
}
```

| 方法 | 说明 | 失败/异常 |
|---|---|---|
| `listPlugins()` | 返回该 Profile 下 `plugins --json` 解析出的插件列表（`loaded` 反映 QGIS 配置启用状态，不代表在 `--skip-loading-plugins` 下实际参与 Processing） | 同 `QgisRuntime` 的 Profile/后端异常 |
| `enablePlugin(pluginId)` | 调用 `qgis_process plugins enable <pluginId>`，修改当前用户 QGIS 配置 | `PARAM_INVALID`（pluginId 非法）、`EXEC_TIMEOUT`、`PROCESS_FAILED` |

当前仅 `QgisProcessRuntime` 实现该接口；`PyQgisRuntime` 不实现。

### 3.3 `RuntimeProfile`

```java
public interface RuntimeProfile {
    String id();
    String description();
    int poolSize();
    Duration timeout();
}
```

所有后端 Profile 共享的最小只读视图，用于 `QgisRuntime.profile()` 统一返回类型；后端专属启动配置位于各自 Profile 类型上。

### 3.4 `ExecutionException`

```java
public class ExecutionException extends RuntimeException {
    public ExecutionException(String message);
    public ExecutionException(String message, Throwable cause);
}
```

Runtime 层统一抛出的基础设施/协议异常；消息首段为错误码前缀，例如 `EXEC_TIMEOUT: ...`。

---

## 4. `org.lzz.qgis.runtime.raw`

后端无关的原始数据模型，供 `QgisRuntime` 与 `PluginManagementRuntime` 的方法签名使用；调用方按需 import 该包中的类型。

**两端一致性约定**：`qgis_process` 与 PyQGIS 两个后端对同一字段使用相同模型、相同语义并尽量给出相同值；后端无法报告的字段以 `false`、空列表或 `null` 表示，不通过缺字段或自定义扩展字段表达差异。

### 4.1 原始数据模型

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

| 字段 | 说明 |
|---|---|
| `algorithmId` | 算法 ID，如 `native:buffer` |
| `provider` | Provider ID，如 `native`、`gdal`、`grass`、`qgis` 或第三方插件 provider |
| `name` / `group` / `description` | 展示名称、分组、简短描述（来自后端的 `short_description` 或 `shortDescription()`） |
| `tags` | 标签列表；构造时复制并不可变，null 归一化为空列表 |
| `deprecated` | 废弃标记（QGIS `FlagDeprecated` / JSON `deprecated`） |
| `canCancel` | 是否支持取消（`FlagCanCancel` / JSON `can_cancel`） |
| `hasKnownIssues` | 是否存在已知问题（`FlagKnownIssues` / JSON `has_known_issues`） |
| `helpUrl` | 文档 URL；后端未提供或为空白时为 `null` |
| `requiresMatchingCrs` | 是否要求输入图层 CRS 一致（`FlagRequiresMatchingCrs` / JSON `requires_matching_crs`） |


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

| 字段 | 说明 |
|---|---|
| `providerId` | Provider ID，与算法 ID 前缀及 `RawAlgorithmEntry.provider()` 一致 |
| `name` / `longName` | Provider 短名称与长名称（长名称通常包含版本，如 `GDAL (3.13.3)`）；`longName` 缺失时回退为 `name` |
| `version` | Provider 版本；`qgis_process` 可报告部分 Provider 的版本（如 `grass` 的 `8.5.0`），PyQGIS 3.44 无读取 API 时为 `null` |
| `active` | 该 Provider 是否处于激活状态 |
| `canBeActivated` | QGIS 是否允许激活该 Provider |
| `algorithmCount` | 该 Provider 暴露的算法数量（不含 `FlagNotAvailableInStandaloneTool` 算法）；嵌入 `RawAlgorithmHelp.providerDetails()` 时该值为 `0`（help 响应不含计数） |
| `defaultRasterFileExtension` / `defaultVectorFileExtension` | 默认栅格/矢量输出扩展名，如 `tif`、`gpkg`；未提供时为 `null` |
| `supportedOutputRasterExtensions` | 支持的栅格输出扩展名列表；不可变 |
| `supportedOutputVectorExtensions` | 支持的矢量输出扩展名列表；不可变 |
| `supportedOutputTableExtensions` | 支持的表输出扩展名列表；不可变 |
| `supportsNonFileBasedOutput` | 是否允许非文件型输出（如内存图层） |

提供 `RawProviderEntry.EMPTY` 占位常量。

provider 列表按后端返回顺序排列（`qgis_process` 为 JSON 中 provider 出现顺序；PyQGIS 后端按 `providerId` 字典序）；两端 provider 集合可能存在后端差异（例如 PyQGIS Registry 额外包含空的 `project` Provider，`qgis_process list` 不输出）。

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

| 字段 | 说明 |
|---|---|
| `qgisVersion` | QGIS 版本，如 `3.44.15-Solothurn` |
| `qgisCodeRevision` | QGIS 源码修订号；`qgis_process` 提供，PyQGIS 无对应 API 时为 `null` |
| `qtVersion` | Qt 版本 |
| `pythonVersion` | 产生 help 的 Python 解释器版本（两个后端进程可能不同） |
| `gdalVersion` / `geosVersion` | GDAL、GEOS 版本 |
| `projVersion` | 归一化的数字 PROJ 版本（如 `9.8.1`）；`qgis_process` 的 `proj_version` 原文含日期，解析为数字版本 |

提供 `RawEnvironmentVersions.EMPTY` 占位常量；空白字符串归一化为 `null`。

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

| 字段 | 说明 |
|---|---|
| `algorithmId` / `name` / `group` / `description` | 算法身份与展示信息 |
| `parameters` / `outputs` | 参数与输出定义，不可变且 null 归一化为空列表 |
| `tags` / `deprecated` / `canCancel` / `hasKnownIssues` / `helpUrl` / `requiresMatchingCrs` | 与 `RawAlgorithmEntry` 同义，来自 help 的 `algorithm_details`（PyQGIS 由算法对象与 Flags 计算） |
| `documentationFlags` | 文档标记列表（如 `regenerates_primary_key_in_some_scenarios`）；`qgis_process` 直接读取 `documentation_flags`，PyQGIS 将 `documentationFlags()` 位掩码映射为同名列表；无标记为空列表 |
| `providerDetails` | 所属 Provider 的 `RawProviderEntry`（help 响应内嵌的 `provider_details` / PyQGIS Provider 对象）；`providerId` 取算法 ID 前缀 / Provider ID；无信息时为 `RawProviderEntry.EMPTY` |
| `versions` | 产生该 help 的进程环境版本 `RawEnvironmentVersions`；无信息时为 `RawEnvironmentVersions.EMPTY` |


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

| 字段 | 说明 |
|---|---|
| `name` | 参数名，如 `INPUT`、`OUTPUT` |
| `type` | 后端参数类型 id，如 `source`、`number`、`enum`、`sink`；缺失时可能为 `unknown` |
| `description` | 参数描述 |
| `required` | 原始后端语义：`!optional`（是否带默认值由上层按需判断） |
| `defaultValue` | 默认值（Jackson 转换后的对象，可为 null） |
| `enumValues` | 枚举标签列表；非枚举为空列表；不可变 |
| `advanced` | 是否为高级参数 |
| `destination` | 是否为输出目标参数 |
| `acceptableValues` | 类型可接受值说明列表（`type.acceptable_values`；PyQGIS 后端当前为空列表） |
| `metadata` | `type.metadata` 对象（无内容时为空 Map）；键值递归不可变 |
| `rawDefinition` | 后端原始参数定义约束映射，如 `options`、`min`/`max`、`data_type`、`data_types`、`layer_type`、`allow_multiple`、`parent_layer`、`file_filter`、`create_by_default`、`geometrytypes` 等；`qgis_process` 保留完整 `raw_definition`，PyQGIS 由参数定义对象提取同名约束键；键值递归不可变。该字段只供上层解析使用，各后端内容不必逐字段一致 |
| `typeName` | 参数类型的显示名（`type.name` / PyQGIS `parameterType().name()`），如 `Vector Features`、`Distance` |
| `typeDescription` | 参数类型的描述（`type.description` / PyQGIS `parameterType().description()`） |


#### `RawOutput`

```java
public record RawOutput(String name, String description, String type) {}
```

输出声明：名称、描述、输出类型字符串。

#### `RawPluginEntry`

```java
public record RawPluginEntry(String pluginId, boolean loaded) {}
```

来自 `qgis_process plugins --json` 的插件 ID 与配置启用状态。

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

| 字段 | 说明 |
|---|---|
| `profileId` / `algorithmId` | 本次调用使用的 Profile 与算法 |
| `success` | 算法是否成功；`qgis_process` 以退出码判断，PyQGIS 由 worker 返回 |
| `exitCode` | `qgis_process` 退出码；PyQGIS 按 `success` 归一化为 0（成功）或 1（失败） |
| `timedOut` | 预留字段；两个 `QgisRuntime` 实现在超时场景均抛出 `EXEC_TIMEOUT`，正常返回时该字段恒为 `false` |
| `outputs` | 算法输出映射；不可变且保留插入顺序；算法失败时为空映射 |
| `stdout` / `stderr` | 原始输出；PyQGIS 后端当前返回空串（协议不支持原始流透传）；超过上限时可能带 `[output truncated]` 前缀 |
| `durationMs` | 子进程/woker 报告的耗时（毫秒） |
| `errorMessage` | 失败时的错误摘要；成功为 null |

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

**构造**

- `properties == null` 时使用 `QgisProcessRuntimeProperties.defaults()`。
- 构造时解析 `qgis_process` 路径与启动环境（失败抛 `ENV_NOT_FOUND`），并为该 Runtime 唯一的 Profile 建立一个短进程池；**不启动任何进程**。
- 线程安全；可被 `try-with-resources` 使用。

**方法说明**

| 方法 | 行为与约定 |
|---|---|
| `profile()` | 返回该 Runtime 唯一的不可变 `QgisProcessProfile` 配置载体 |
| `listProviders()` | 启动一次 `qgis_process <profile args> list --json`，使用流式解析提取各 Provider 的 `name`、`long_name`、`version`、`is_active`、`can_be_activated`，并对 `algorithms` 对象只统计成员数不构建算法条目；缺少 `providers` 对象或存在尾随 JSON 内容时抛 `PROTOCOL_ERROR` |
| `listAlgorithms()` | 启动一次 `qgis_process <profile args> list --json`；要求 stdout 是单个 JSON 对象且包含 `providers` 对象，否则抛 `PROTOCOL_ERROR` |
| `listAlgorithms(excludedProviders)` | 同上；使用 Jackson 流式解析并跳过被排除 provider 的全部内容；`null` 或空集等价于全量；集合包含 null/空白时抛出 `PARAM_INVALID` |
| `getAlgorithmHelp(algorithmId)` | 执行 `help <algorithmId> --json`；`algorithmId` 必须匹配 `[A-Za-z0-9_][A-Za-z0-9_.:-]{0,255}`（拒绝前导 `-`、空白、控制字符）；非零退出抛 `PROCESS_FAILED`，超时抛 `EXEC_TIMEOUT` |
| `listPlugins()` | 执行 `plugins --json`；根节点必须为 JSON 对象；`plugins` 字段缺失时返回空列表，存在但类型非对象时抛出 `PROTOCOL_ERROR` |
| `enablePlugin(pluginId)` | 执行 `plugins enable <pluginId>`；`pluginId` 必须匹配 `[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}`；仅修改 QGIS 配置，不刷新算法目录缓存（由调用方再次 `listAlgorithms`/算法层 `refresh()`） |
| `execute(algorithmId, parameters)` | 将参数序列化为 `{"inputs":{...}}` 通过 stdin 传给 `run <algorithmId> - --json`；算法非零退出返回 `RawExecutionResult(success=false, exitCode, errorMessage=stderr 优先)`；退出码 0 时要求存在 `results` 对象，否则抛 `PROTOCOL_ERROR`；超时抛 `EXEC_TIMEOUT` |
| `close()` | 幂等；置关闭标记并关闭各池：关闭后新调用与正在等待池许可的调用抛 `RUNTIME_CLOSED`；已启动的在途短进程继续执行至结束；配置 `closeGrace` 时最多等待宽限时间让在途调用完成 |

**错误前缀**

- 通用：`RUNTIME_CLOSED`、`PARAM_INVALID`、`SPAWN_FAILED`、`EXEC_TIMEOUT`、`INTERRUPTED`、`PROCESS_FAILED`、`PROTOCOL_ERROR`。
- 进程执行使用短超时 `profile.timeout()`；超时终止子进程树（含子孙进程）。
- 输出捕获每流上限 8MB（保留尾部，超出加 `[output truncated]` 前缀）。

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

字段与 Builder 默认值：

| Builder 方法 | 默认值 | 约束/说明 |
|---|---|---|
| `builder(id)` | 必填 | id 必须匹配 `[a-z0-9][a-z0-9-]{0,31}` |
| `description(String)` | `""` | null 归一化为空串 |
| `args(String...)` / `args(List<String>)` | 空列表 | 透传给 `qgis_process` 的额外全局参数；不允许 null/空白元素；重复设置会覆盖之前列表 |
| `plugins(PluginsMode)` | `ALL` | `NONE` 时启动自动追加 `--skip-loading-plugins`（若 `args` 未显式包含该参数）；null 视作 `ALL` |
| `python(boolean)` | `true` | `false` 时启动自动追加 `--no-python`（若 `args` 未显式包含）；为 `true` 时若 `args` 已写 `--no-python` 则以 `args` 为准 |
| `poolSize(int)` | `2` | ≥1，该 Profile 并发短进程上限 |
| `timeout(Duration)` | `120s` | 必须 ≥1ms；覆盖该 Profile 的 `list/help/plugins/enable/run` 所有调用 |

预设 Builder（返回普通 `Builder`，仍可继续自定义 `description`、`args`、`poolSize`、`timeout` 等，`id` 与两个开关由预设设定）：

| 预设 | 默认 id | `python` | `plugins` | 默认 poolSize / timeout | 启动追加 |
|---|---|---|---|---|---|
| `fullBuilder()` | `full` | `true` | `ALL` | 2 / 120s | 无 |
| `noPythonBuilder()` | `no-python` | `false` | `ALL` | 4 / 60s | `--no-python` |
| `skipPluginsBuilder()` | `skip-plugins` | `true` | `NONE` | 4 / 60s | `--skip-loading-plugins` |
| `nativeFastBuilder()` | `native-fast` | `false` | `NONE` | 6 / 30s | `--no-python`、`--skip-loading-plugins` |

启动命令行拼装顺序：`[executable, args..., python 开关?, plugins 开关?, commandArgs...]`；显式开关去重逻辑只做精确字符串匹配（`args().contains("--no-python")` 等）。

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

| Builder 方法 | 默认值 | 说明 |
|---|---|---|
| `qgisProcess(Path)` | `null` | 显式指定 `qgis_process` 可执行文件（或显式传入 `.bat`/`.cmd` 兼容路径）；null 时按 `QGIS_PROCESS_PATH` → PATH → OSGeo4W 布局 → 常见安装目录自动发现 |
| `autoFallback(boolean)` | `true` | 显式路径或 `QGIS_PROCESS_PATH` 无效时是否记录告警并回退自动发现；`false` 时立即抛 `ENV_NOT_FOUND` |
| `profile(QgisProcessProfile)` | 自动合成 `default` | 设置该 Runtime 唯一的 Profile 配置载体；`profile(null)` 抛 `IllegalArgumentException`。Profile 自身的字段通过 `QgisProcessProfile.builder(...)` 或预设 Builder 配置 |
| `environmentBlocklist(Set<String>)` | `DEFAULT_ENVIRONMENT_BLOCKLIST` | 从子进程继承环境中移除的变量名模式（区分大小写不敏感；`*` 前缀/后缀/两侧支持通配）；传空集可关闭过滤 |
| `queueTimeout(Duration)` | `null` | 等待池槽位的最大时间；`null` 表示无限等待；超时抛 `QUEUE_TIMEOUT`；必须为正数 |
| `closeGrace(Duration)` | `null` | `close()` 等待在途调用结束的最大时间；`null` 表示不等待；必须为正数 |
| `logging(boolean)` | `false` | 开启运行状态监测日志（`System.Logger` INFO，见 2.2 节） |
| `build()` | — | 创建不可变配置 |

未显式调用 `profile(...)` 时，`build()` 合成默认 `QgisProcessProfile`（`id=default`、`python=true`、`plugins=ALL`、`poolSize=2`、`timeout=120s`）；如需多套启动配置，创建多个 `QgisProcessRuntime` 实例。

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

**构造**

- `properties == null` 时使用 `PyQgisRuntimeProperties.defaults()`。
- 解析 QGIS Python 解释器与启动环境（`ENV_NOT_FOUND`）、解压内置 `qgis_worker.py` 到临时文件，并为该 Runtime 唯一的 Profile 创建 worker 池（不立即启动 worker）。
- 不实现 `PluginManagementRuntime`；不支持 `listPlugins`/`enablePlugin`。

**方法说明**

| 方法 | 行为与约定 |
|---|---|
| `profile()` | 返回该 Runtime 唯一的不可变 `PyQgisProfile` 配置载体；纯内存 |
| `listProviders()` | 向 worker 发送 `providers` 请求；worker 遍历 `QgsApplication.processingRegistry().providers()`，统计过滤 `FlagNotAvailableInStandaloneTool` 后的可见算法数量并按 `providerId` 排序返回；`version` 字段为 `null` |
| `listAlgorithms()` | 向 worker 发送 `list` 请求；worker 遍历 Processing Registry，过滤 `FlagNotAvailableInStandaloneTool` 算法后返回列表 |
| `listAlgorithms(excludedProviders)` | 将排除列表随请求发送给 worker；worker 在构造条目/序列化前跳过被排除 provider；null/空集等价全量；集合含 null/空白抛 `PARAM_INVALID` |
| `getAlgorithmHelp(algorithmId)` | 发送 `help` 请求；`algorithmId` 不能为空白；worker 返回按参数类型提取的 `rawDefinition` 约束（`options`、`min`/`max`、`data_types`、`parent_layer` 等）；未知算法 worker 返回 `ALGORITHM_NOT_FOUND`（抛 `ExecutionException`）；不可在独立工具中使用的算法返回 `ALGORITHM_NOT_AVAILABLE` |
| `execute(algorithmId, parameters)` | 发送 `execute` 请求；worker 做必填/未知参数/枚举/布尔/数字校验；算法失败返回 `RawExecutionResult(success=false, exitCode=1, errorMessage=...)`；参数或算法请求错误以 `ExecutionException`（`PARAM_*`/`ALGORITHM_NOT_FOUND`/`ALGORITHM_NOT_AVAILABLE`）抛出，worker 保持存活；`RawExecutionResult.stdout/stderr` 为空串，`timedOut=false` |
| `restart()` | 原子替换该 Runtime 的 worker 池为新池并强制关闭旧池：空闲 worker 立即终止，旧池上的在途请求失败（通常 `WORKER_CRASHED` 或 `RUNTIME_CLOSED`），runtime 保持打开可用；新池按需启动新 worker，重新读取 QGIS 配置与已启用 Processing 插件；在已关闭 runtime 上调用抛 `RUNTIME_CLOSED` |
| `close()` | 幂等；置关闭标记并终止所有 worker。配置 `closeGrace` 时先等待在途请求完成（最长宽限时间），随后终止 worker；后续调用抛 `RUNTIME_CLOSED` |

**Worker 协议与超时**

- worker 初始化握手返回 `ready`（含 `protocol=1`、`qgisVersion`、`algorithmCount`、`loadedPlugins`、`initMs`）或 `fatal`；Java 校验协议版本为 1，不匹配抛 `PROTOCOL_ERROR`。
- `startupTimeout` 控制握手等待，超时抛 `WORKER_START_TIMEOUT`；启动失败/崩溃抛 `WORKER_CRASHED`/`SPAWN_FAILED`/`WORKER_INIT_FAILED` 等。
- `timeout`（Profile 级）控制单次请求等待，超时终止 worker 并抛 `EXEC_TIMEOUT`，下次请求重建 worker。
- 请求线程被中断抛 `INTERRUPTED` 并终止对应 worker、清空未读帧，避免陈旧响应污染后续请求。
- 错误码：`PROTOCOL_ERROR`、`WORKER_CRASHED`、`WORKER_START_TIMEOUT`、`INTERRUPTED`、`EXEC_TIMEOUT`、`PARAM_INVALID`、`RUNTIME_CLOSED`、`ENV_NOT_FOUND`、`WORKER_SCRIPT_MISSING`、`WORKER_SCRIPT_FAILED`，以及 worker 应用层返回的 `ALGORITHM_NOT_FOUND`、`ALGORITHM_NOT_AVAILABLE`、`PARAM_MISSING`、`PARAM_UNKNOWN`、`INVALID_REQUEST`、`UNKNOWN_METHOD`、`INTERNAL` 等。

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

| Builder 方法 | 默认值 | 说明 |
|---|---|---|
| `python(Path)` | `null` | 可选显式 QGIS Python 解释器（Unix 需可执行）；null 时按 OSGeo4W 根目录（`OSGEO4W_ROOT`、`C:\OSGeo4W`、`C:\OSGeo4W64`、PATH 中 `bin` 的同级 `apps` 布局）→ PATH 中的 `python3`/`python` 发现 |
| `startupTimeout(Duration)` | `60s` | worker 从启动到 `ready` 的最大等待；必须正数且 ≥1ms，否则 `build()` 抛 `IllegalArgumentException` |
| `profile(PyQgisProfile)` | 自动合成 `default` | 设置该 Runtime 唯一的 Profile 配置载体；`profile(null)` 抛 `IllegalArgumentException`。Profile 自身的字段通过 `PyQgisProfile.builder(...)`、`new PyQgisProfile(...)` 或 `PyQgisProfile.of(...)` 配置 |
| `environmentBlocklist(Set<String>)` | `DEFAULT_ENVIRONMENT_BLOCKLIST` | 从 worker 继承环境中移除的变量名模式；传空集可关闭过滤 |
| `queueTimeout(Duration)` | `null` | 等待 worker 槽位的最大时间；`null` 表示无限等待；超时抛 `QUEUE_TIMEOUT`；必须为正数 |
| `closeGrace(Duration)` | `null` | `close()` 等待在途请求完成的最大时间；`null` 表示不等待；必须为正数 |
| `logging(boolean)` | `false` | 开启运行状态监测日志（`System.Logger` INFO，见 2.2 节） |
| `build()` | — | 创建不可变配置 |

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

| 组件 | 约束/说明 |
|---|---|
| `id` | 必须匹配 `[a-z0-9][a-z0-9-]{0,31}` |
| `description` | null 归一化为 `""` |
| `poolSize` | 每个 Profile 常驻 worker 上限，≥1；worker 按需创建，空闲复用；一个 worker 同时只处理一个请求 |
| `timeout` | 单次请求超时，必须正数且 ≥1ms；超时/崩溃会杀死 worker，下次请求重建 |

`PyQgisProfile.of("x")` 等价于 `new PyQgisProfile("x", "", 2, Duration.ofSeconds(120))`，也等价于 `PyQgisProfile.builder("x").build()`；Builder 默认 `description=""`、`poolSize=2`、`timeout=120s`，校验在 `build()` 时由构造器执行。

PyQGIS 的 Profile 仅表达身份与资源限制；`python`/`plugins`/`args`/`lazy` 等 `qgis_process` 启动开关不属于该模型。worker 始终使用默认 QGIS Profile 的完整环境（加载其中已启用且 `hasProcessingProvider=yes` 的插件）。

---

## 7. 独立 GDAL 模块

GDAL 相关能力已独立为 `gdal-runtime-for-java` 模块（包名 `org.lzz.gdal.runtime`，自带 `GdalException`），不依赖本模块。公开 API、类型化命令目录与错误约定见 [GDAL_RUNTIME.md](GDAL_RUNTIME.md)。

---

## 8. 错误前缀速查

| 前缀 | 触发场景（主要） |
|---|---|
| `ENV_NOT_FOUND` | 找不到 `qgis_process` 或 QGIS Python，或环境文件不可读、显式路径无效且关闭回退 |
| `PARAM_INVALID` | 空/非法 `algorithmId`、`pluginId`，非法 `excludedProviders`，参数不可序列化 |
| `RUNTIME_CLOSED` | Runtime 或池已关闭后调用；等待池许可期间池被关闭；已关闭 runtime 上调用 `PyQgisRuntime.restart()` |
| `SPAWN_FAILED` | 子进程启动失败（可执行文件缺失/权限/OS 错误） |
| `EXEC_TIMEOUT` | 子进程执行超时（`qgisprocess`）或 worker 请求超时（`pyqgis`） |
| `QUEUE_TIMEOUT` | 在 `queueTimeout` 内未能获得 Runtime 池槽位 |
| `INTERRUPTED` | 调用线程在等待池许可或结果时被中断（同时终止对应进程/worker） |
| `PROCESS_FAILED` | `qgis_process` 的 `list/help/plugins/enable` 非零退出 |
| `PROTOCOL_ERROR` | JSON 非法、非对象、存在尾随内容、缺少必需字段（如 `providers`/`results`）、协议版本不匹配、帧超限/队列溢出、响应 ID 不匹配等 |
| `WORKER_START_TIMEOUT` | PyQGIS worker 在 `startupTimeout` 内未返回 `ready` |
| `WORKER_CRASHED` | PyQGIS worker 意外退出/通道断开，或请求时 worker 已非存活 |
| `WORKER_INIT_FAILED` | PyQGIS worker 初始化失败（来自 `fatal` 帧） |
| `ALGORITHM_NOT_FOUND` / `ALGORITHM_NOT_AVAILABLE` | PyQGIS worker 找不到算法，或算法被标记为独立工具不可用 |
| `PARAM_MISSING` / `PARAM_UNKNOWN` | PyQGIS worker 参数校验失败（缺少必填参数/存在未知参数） |
| `INVALID_REQUEST` / `UNKNOWN_METHOD` / `INTERNAL` | PyQGIS worker 协议请求格式/方法错误或内部异常 |

说明：错误码通过消息前缀表达，不是独立枚举字段；解析时应检查 `startsWith("CODE:")` 或 `startsWith("CODE")` 并保留完整消息用于诊断。独立 GDAL 模块的错误前缀见 [GDAL_RUNTIME.md](GDAL_RUNTIME.md)。

## 9. 典型调用片段

```java
// qgis_process 后端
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

// PyQGIS 后端
try (PyQgisRuntime runtime = new PyQgisRuntime(PyQgisRuntimeProperties.builder()
        .profile(new PyQgisProfile("pyqgis", "", 2, Duration.ofSeconds(120)))
        .build())) {
    List<RawAlgorithmEntry> algorithms = runtime.listAlgorithms();
    runtime.restart(); // 重新加载 QGIS 插件
}
```
