# gdal-runtime-for-java 公开 API 说明

简体中文 | [English](GDAL_RUNTIME.en.md)

本文档定义独立模块 `gdal-runtime-for-java`（groupId=org.lzz.qgis，包名 `org.lzz.gdal.runtime`）的公开 API。该模块不依赖 `qgis-runtime-for-java`，所有基础设施与参数错误统一使用 `org.lzz.gdal.runtime.GdalException`。

```text
org.lzz.gdal.runtime
├── GdalRuntime                 原始命令行运行时
├── GdalRuntimeProperties       运行时配置
├── GdalCmdResult           原始命令执行结果
├── GdalException               统一异常
└── algorithm
    ├── GdalCmdService      命令服务入口（核心公开类型）
    ├── GdalCmdDescriptor   命令描述符（核心公开类型）
    ├── catalog
    │   ├── GdalCmdCatalog      不可变命令目录快照
    │   └── GdalOptionDescriptor    运行时选项描述
    └── descriptor
        ├── GdalParameterDescriptor 参数描述符
        ├── GdalOutputDescriptor    输出描述符
        ├── GdalParameterType       参数值类型枚举
        └── GdalOutputType          输出类型枚举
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

**构造与发现**

- 无参构造等价于 `new GdalRuntime(GdalRuntimeProperties.defaults())`；`properties == null` 同样使用默认配置。
- 构造时解析 GDAL 工具目录与启动环境（失败抛 `ENV_NOT_FOUND`），并缓存工具列表；**不执行任何命令**。
- 发现顺序：显式 `gdalBin` 目录 → 环境变量 `GDAL_BIN_PATH` → PATH 中带真实 `gdalinfo(.exe)` 的目录 → OSGeo4W/GDAL `bin` 布局及安装根目录（Windows 下还会检查 `OSGEO4W_ROOT`、`GDAL_HOME`、`C:\OSGeo4W`、`C:\OSGeo4W64`、`Program Files` 下 `qgis*`/`gdal*` 目录；Unix 额外检查 `/usr/local/bin`、`/usr/bin`、`/opt/homebrew/bin`）。
- 环境推导：当工具目录名为 `bin` 且存在同级布局时注入 `GDAL_DATA`、`PROJ_LIB`/`PROJ_DATA`、`GDAL_DRIVER_PATH`、`OSGEO4W_ROOT`（存在 `apps` 时）、`PATH` 前置该 `bin` 目录，Windows 下附加 `GDAL_FILENAME_IS_UTF8=YES`；其他布局继承 JVM 环境。

**方法说明**

| 方法 | 行为与约定 |
|---|---|
| `binaryDirectory()` | 返回解析出的 GDAL 工具所在目录绝对路径 |
| `listTools()` | 返回构造时扫描到的工具基名（去掉 `.exe`/`.bat`/`.cmd` 后缀，Unix 保留原文件名），排序去重；仅包含名称匹配 `^(gdal\|ogr)[a-z0-9_]*$\|^nearblack$` 的工具（如 `gdalwarp`、`gdal_translate`、`ogr2ogr`、`ogrinfo`、`nearblack`；`gdal-config` 等不包含） |
| `run(tool, List<String> arguments)` | 校验工具名并解析到工具目录内；命令与参数作为列表传给 `ProcessBuilder`（无 shell）；`arguments == null` 视为空列表，元素为 null 抛 `PARAM_INVALID`；同步等待并返回 `GdalCmdResult`；非零退出或超时不抛异常 |
| `run(tool, String... arguments)` | 便捷重载；`arguments == null` 视为空列表；含 null 元素抛 `PARAM_INVALID` |
| `close()` | 置关闭标记并标记池关闭；幂等；此后调用及等待池许可的调用抛 `RUNTIME_CLOSED`；在途命令继续结束；配置 `closeGrace` 时最多等待宽限时间让在途命令完成 |

**工具名校验与安全**

- 工具名不得为空，且不得包含 `/`、`\`、`..`；去除扩展名后的基名必须匹配 `^(gdal|ogr)[a-z0-9_]*$|^nearblack$`，执行范围限定于已发现的工具目录内。
- Windows 解析候选顺序：传入名本身、`<base>.exe`、`<base>.bat`、`<base>.cmd`；Unix 使用基名并要求可执行权限。
- 参数按原样透传，不进行解析或白名单过滤；调用方负责确保不可信输入不被构造为危险参数（如 `--config`、输出路径等）。

**并发、超时与输出**

- 单一池，`GdalRuntimeProperties.poolSize` 通过公平信号量限制同时运行的命令数；排队等待不计入单次执行超时，可通过 `queueTimeout` 限制等待上限（超时抛 `QUEUE_TIMEOUT`）。
- `GdalRuntimeProperties.Builder.logging(boolean)` 默认 `false`；开启后通过 `System.Logger`（名称 `org.lzz.gdal.runtime`）以 INFO 输出 `init`、`command`（工具名、耗时、退出码、超时）、`error`、`close` 等状态事件，不输出命令参数值或环境变量值。环境发现的 `WARNING` 告警不受该开关控制。
- 超时终止进程树并返回 `GdalCmdResult(timedOut=true, exitCode=-1, ...)`；不自动重试。
- stdout/stderr 每流最多保留尾部 8MB（超限前缀 `[output truncated]\n`）。
- 基础设施错误前缀：`ENV_NOT_FOUND`、`TOOL_NOT_FOUND`、`PARAM_INVALID`、`SPAWN_FAILED`、`RUNTIME_CLOSED`、`INTERRUPTED`。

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

| Builder 方法 | 默认值 | 说明 |
|---|---|---|
| `id(String)` | `gdal` | 实例标识，用作状态日志前缀 `[<id>]`；空白时回退 `gdal` |
| `gdalBin(Path)` | `null` | 可选显式工具目录（不是可执行文件路径）；null 时自动发现 |
| `autoFallback(boolean)` | `true` | 显式 `gdalBin` 或 `GDAL_BIN_PATH` 不存在/不含 GDAL 工具时是否记录告警并继续自动发现；`false` 时构造抛 `ENV_NOT_FOUND` |
| `poolSize(int)` | `4` | 同时运行的 GDAL 进程上限，≥1，否则 `IllegalArgumentException` |
| `timeout(Duration)` | `120s` | 单次命令超时，必须正数且 ≥1ms，否则 `IllegalArgumentException` |
| `environmentBlocklist(Set<String>)` | `DEFAULT_ENVIRONMENT_BLOCKLIST` | 从 GDAL 子进程继承环境中移除的变量名模式；传空集可关闭过滤 |
| `queueTimeout(Duration)` | `null` | 等待池槽位的最大时间；`null` 表示无限等待；超时抛 `QUEUE_TIMEOUT` |
| `closeGrace(Duration)` | `null` | `close()` 等待在途命令结束的最大时间；`null` 表示不等待 |
| `logging(boolean)` | `false` | 开启运行状态监测日志（`System.Logger` INFO，消息带 `[<id>]` 前缀，默认 `[gdal]`） |
| `build()` | — | 创建不可变配置 |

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

| 字段/方法 | 说明 |
|---|---|
| `tool` | 规范化后的工具基名（如 `gdalinfo`） |
| `exitCode` | 进程退出码；超时为 `-1` |
| `stdout` / `stderr` | 标准输出/错误；null 归一化为空串；超限带 `[output truncated]` 前缀 |
| `timedOut` | 是否因超时被终止 |
| `durationMs` | 从启动前到进程结束/回收的毫秒耗时 |
| `success()` | 仅当 `!timedOut && exitCode == 0` 时为 `true` |

## 2. `org.lzz.gdal.runtime.algorithm`

核心入口 `GdalCmdService` 与 `GdalCmdDescriptor` 位于 `algorithm` 包根目录；目录快照与选项描述位于 `algorithm.catalog`，参数/输出描述符与类型枚举位于 `algorithm.descriptor`。

类型化 GDAL 命令目录，覆盖 QGIS 算法未涉及的探测、CRS 诊断、文件级栅格/矢量处理、虚拟文件系统与多维能力。本包不替代 `GdalRuntime.run(tool, args)`：原始命令接口继续保留，便于直接调用目录外或未建模的 GDAL 功能。

```java
public final class GdalCmdService implements AutoCloseable {
    public GdalCmdService(GdalRuntime runtime);
    public GdalCmdService(GdalRuntime runtime, GdalCmdCatalog catalog);
    public String version();
    public GdalCmdCatalog catalog();
    public GdalCmdResult execute(String commandId, Map<String, Object> parameters);
    public List<GdalOptionDescriptor> describeOptions(String commandId);
    @Override public void close();   // 空操作，runtime 生命周期由调用方管理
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

**自定义命令目录**

`GdalCmdCatalog.load(version)` 返回内置声明目录（33 条命令，按检测到的 GDAL 版本过滤）。需要扩展或覆盖声明时，用 `withCommands(...)` 生成新快照，再通过 `GdalCmdService(runtime, catalog)` 注入：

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

- `withCommands` 不修改原目录；相同 `id` 原地覆盖已有声明，新 `id` 追加到末尾；传入集合含 `null` 元素抛 `IllegalArgumentException`。
- `GdalCmdCatalog.of(descriptors, gdalVersion)` 可直接构造**完全替换**内置目录的快照；`new GdalCmdService(runtime, null)` 等价于使用内置目录。
- 注入目录后，`execute` 的校验与编码、`describeOptions` 的 `DECLARED` 回退、`CMD_NOT_FOUND` 的可用列表、`catalog()` 查询均基于该目录；命令仍通过 `GdalRuntime` 的工具白名单（`gdal*`、`ogr*`、`nearblack`）与池/超时/环境过滤执行。

**参数类型（`GdalParameterType`）**

| 类型 | 接受的 Java 值 | 编码规则 |
|---|---|---|
| `BOOLEAN` | `Boolean`，或 `"true"`/`"false"`/`"1"`/`"0"` | 为 `true` 时输出对应 `cliFlag`；缺省时按 `defaultValue`（`"true"` 则输出） |
| `INTEGER` / `REAL` | `Number` 或数值字符串 | 输出十进制字符串 |
| `STRING` / `PATH` / `DATASET` | `CharSequence` 或 `Path` | 输出字符串；非空校验 |
| `ENUM` | `CharSequence` | 必须在 `choices` 内（声明了 choices 时） |
| `STRING_LIST` / `DATASET_LIST` | `List`、数组或单个标量 | 逐元素输出；`repeated=true` 时每个元素前重复 `cliFlag` |
| `KEY_VALUE_MAP` | `Map<?,?>` 或 `List<String>` / 单项 `"KEY=VALUE"` | 输出 `KEY=VALUE`；`repeated=true` 时每项前重复 `cliFlag` |
| `RAW_ARGS` | `List`、数组或单个字符串 | 参数名固定为 `extra_args`，原样追加到命令末尾，不经 shell |

**输出类型（`GdalOutputType`）**：`NONE`、`JSON`、`TEXT`、`RASTER_DATASET`、`VECTOR_DATASET`、`MULTIDIM_DATASET`、`DIRECTORY`。

**编码与执行约定**

- 内置声明目录随 JAR 提供，按构造时检测到的 GDAL 版本筛选 `minGdalVersion`；当前 33 条命令分为 `probe`、`crs`、`raster`、`vector`、`management`、`multidimensional`、`pipeline` 七组。
- 编码时先输出带 `cliFlag` 的选项，再输出位置参数，各自保持声明顺序。`arity > 1` 的参数（如 `-outsize 2 2`、`-a_ullr 116 40 117 39`）按空白拆分为对应个数的 argv 并校验数量。
- `execute` 复用 `GdalRuntime.run(tool, arguments)` 的池、超时、环境变量黑名单与输出上限；非零退出、超时与基础设施错误语义与原始接口一致，不重复封装。
- `describeOptions(commandId)` 优先调用本机 GDAL 的 `--json-usage`（GDAL 3.13 统一入口）返回 `JSON_USAGE` 来源的权威选项；传统工具与低版本回退到目录声明（`DECLARED`），结果按命令 ID 缓存。

