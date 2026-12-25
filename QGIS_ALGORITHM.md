# qgis-algorithm-for-java 公开 API 说明

简体中文 | [English](QGIS_ALGORITHM.en.md)

本文档定义 `qgis-algorithm-for-java` 模块的公开 API，包括算法目录、类型化参数模型、参数校验与编码、执行服务及行为约定。包级私有实现与本模块内部协作细节不属于对外 API，本文档不予展开。

## 1. 模块概览

`qgis-algorithm-for-java` 单向依赖 `qgis-runtime-for-java` 的 `api` 与 `raw` 包，负责：

- 聚合多个 Runtime 并维护去重后的**算法摘要目录**（`AlgorithmSummary`）与 Runtime 可用性集合；
- 首次全量构建目录，后续仅增量刷新扩展（插件）算法；
- 按需加载 `help`，生成**完整算法详情**（`AlgorithmDetails`：类型化参数、输出、Provider 能力、版本信息）；
- 在显式 Runtime 上完成参数校验、编码并调用对应 runtime 执行算法；
- 将执行结果适配为领域对象 `ExecutionResult`；
- 提供 `AlgorithmMapper` / `AlgorithmDetailsMapper` 自定义映射接口，直接输出应用层对象。

**摘要与详情分离**：`listAlgorithms()` 返回轻量 `AlgorithmSummary`（不加载 help）；需要参数/输出时通过 `getAlgorithm(...)` 获取 `AlgorithmDetails`（按 `(runtimeId, algorithmId)` 懒加载并缓存）。

```text
org.lzz.qgis.algorithm
├── AlgorithmException          算法层异常
├── AlgorithmOptions            服务配置项
├── AlgorithmSummary            轻量算法摘要（核心公开类型）
├── AlgorithmDetails            完整算法详情（核心公开类型）
├── AlgorithmMapper             摘要 -> 自定义对象映射接口
├── AlgorithmDetailsMapper      详情 -> 自定义对象映射接口
├── QgisAlgorithmService        算法服务接口（核心公开类型）
├── catalog
│   ├── AlgorithmCatalog        不可变摘要目录快照
│   ├── CatalogSynchronizer     目录同步器（全量/增量、有界并行）
│   ├── HelpMetadataParser      Raw help -> 类型化元数据/Provider/版本
│   └── ParameterCodecs         参数值归一化/校验/编码/默认值解码
├── descriptor
│   ├── ParameterDescriptor     类型化参数元数据
│   ├── OutputDescriptor        类型化输出元数据
│   ├── ProviderDescriptor      类型化 Provider 能力元数据
│   ├── EnvironmentVersions     环境版本信息
│   ├── ParameterType           参数类型密封接口
│   ├── StandardParameterType   57 种参数类型枚举
│   ├── UnknownParameterType    未知/未来类型封装
│   ├── ParameterCategory       参数类别枚举
│   ├── SourceType              QGIS 数据源/图层类型代码
│   ├── OutputType              13 种输出类型枚举
│   ├── ParameterConstraints    强类型参数约束
│   ├── ParameterValue          类型化参数值模型
│   └── OutputValue             类型化输出值模型
└── execution
    ├── AlgorithmExecutor       编码、调用 runtime、结果适配
    ├── ExecutionRequest        执行请求
    ├── ExecutionResult         执行结果
    ├── JsonParamCodec          参数校验与 JSON 输入编码
    └── QgisAlgorithmServiceImpl 默认实现
```

## 2. `AlgorithmOptions`

```java
public final class AlgorithmOptions {
    public static final Set<String> DEFAULT_BUILT_IN_PROVIDERS;
    public static AlgorithmOptions defaults();
    public static Builder builder();
    public Set<String> excludedProviders();
    public Set<String> builtInProviders();
    public boolean lazySync();
    public int syncParallelism();
}
```

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `excludedProviders` | 空集 | 全量与增量同步均排除的 Provider；对应 runtime 的 `excludedProviders` 过滤，不被纳入目录，也不参与同步 |
| `builtInProviders` | `native`、`gdal`、`qgis`、`grass`、`pdal`、`3d`、`model`、`script`、`project` | 视为 QGIS 内置 Provider 的集合。首次全量构建后，增量刷新 `refresh()` 不再重新列举这些 Provider 的算法，其目录条目保持不变；其余 Provider 视为扩展 Provider，增量刷新时更新 |
| `lazySync` | `false` | 为 `true` 时构造函数不构建目录；执行前需调用 `refresh()` 或 `refreshAll()` |
| `syncParallelism` | `2` | 同步时并发列举 Runtime 的最大线程数，必须 `>= 1` |

`Builder` 提供同名链式方法：`excludedProviders(Set<String>)`、`builtInProviders(Set<String>)`、`lazySync(boolean)`、`syncParallelism(int)`、`build()`。

### 2.1 目录刷新语义

| 方法 | 行为 |
|---|---|
| 构造（`lazySync=false`） | 首次全量构建：列举所有非排除 Provider（内置 + 扩展），解析列表信息并构建可用性矩阵；不加载 `help` 元数据 |
| `refresh()` | **增量刷新扩展算法**：若目录为空则自动执行全量构建；否则以 `builtInProviders`（并集 `excludedProviders`）作为排除集合对每个 Runtime 调用 `runtime.listAlgorithms(excluded)`，仅更新扩展算法摘要与可用性，内置算法摘要原样保留。失败 Runtime 沿用上次快照的条目与可用性 |
| `refreshAll()` | **全量重建**：重新列举所有 Runtime 的非排除 Provider 算法并重建可用性集合。适用于 QGIS 升级或内置算法集合变化 |
| `refreshMetadata()` | 清空所有已缓存的 `help` 详情与单飞加载状态（摘要目录与可用性保持不变），下次 `getAlgorithm`/`execute` 时按需重新加载 |
| `enablePluginAndRefresh(runtimeId, pluginId)` | 仅当指定 Runtime 实现 `PluginManagementRuntime` 时可用；先启用插件，再执行增量刷新 `refresh()` 使新插件的扩展算法进入目录 |

单个 Runtime 列举失败时保留该 Runtime 在上次快照中的算法与可用性（记录日志），不会导致目录收缩；所有 Runtime 均失败时抛出首个 runtime 异常。

## 3. `QgisAlgorithmService`

```java
public interface QgisAlgorithmService extends AutoCloseable {
    List<AlgorithmSummary> listAlgorithms();
    <T> List<T> listAlgorithms(AlgorithmMapper<T> mapper);
    Set<String> availableRuntimes(String algorithmId);
    AlgorithmDetails getAlgorithm(String algorithmId);
    AlgorithmDetails getAlgorithm(String runtimeId, String algorithmId);
    <T> T getAlgorithm(String algorithmId, AlgorithmDetailsMapper<T> mapper);
    <T> T getAlgorithm(String runtimeId, String algorithmId, AlgorithmDetailsMapper<T> mapper);
    ExecutionResult execute(ExecutionRequest request);
    void refresh();
    void refreshAll();
    void refreshMetadata();
    void enablePluginAndRefresh(String runtimeId, String pluginId);
    @Override default void close() {}
}
```

默认实现为 `QgisAlgorithmServiceImpl`，聚合多个独立 Runtime 并去重：

```java
public QgisAlgorithmServiceImpl(QgisRuntime runtime);
public QgisAlgorithmServiceImpl(List<QgisRuntime> runtimes);
public QgisAlgorithmServiceImpl(Map<String, ? extends QgisRuntime> runtimes);
public QgisAlgorithmServiceImpl(Map<String, ? extends QgisRuntime> runtimes, AlgorithmOptions options);
public AlgorithmOptions options();
```

| 方法 | 说明 | 异常/错误前缀 |
|---|---|---|
| `listAlgorithms()` | 返回当前目录快照中的不可变 `AlgorithmSummary` 列表（按算法 ID 排序）；不加载 help | 不抛异常 |
| `listAlgorithms(mapper)` | 对每个摘要应用 `AlgorithmMapper`；返回 `null` 的条目被跳过；结果不可变；不加载 help | 不抛异常（mapper 异常原样传播） |
| `availableRuntimes(algorithmId)` | 返回该算法可执行的 Runtime 标识集合；未知算法返回空集 | 不抛异常 |
| `getAlgorithm(algorithmId)` | 加载完整详情；未命中缓存时使用 `availableRuntimes` 中**字典序最小**的 Runtime | `ALGORITHM_NOT_FOUND`、`INTERRUPTED`、`HELP_FAILED`；runtime 异常原样向上抛出 |
| `getAlgorithm(runtimeId, algorithmId)` | 从指定 Runtime 加载完整详情（校验 Runtime 已注册且算法可用） | `RUNTIME_NOT_FOUND`、`ALGORITHM_NOT_FOUND`、`ALGORITHM_NOT_AVAILABLE`、`INTERRUPTED`、`HELP_FAILED` |
| `getAlgorithm(algorithmId, mapper)` / `getAlgorithm(runtimeId, algorithmId, mapper)` | 获取完整详情后应用 `AlgorithmDetailsMapper` 并返回自定义对象；mapper 返回 `null` 时结果为 `null` | 同对应的详情方法（不额外抛异常） |
| `execute(request)` | 校验 Runtime、算法、可用性与参数后调用指定 runtime 执行；详情按 `(runtimeId, algorithmId)` 单飞加载 | `RUNTIME_NOT_FOUND`、`ALGORITHM_NOT_FOUND`、`ALGORITHM_NOT_AVAILABLE`、`PARAM_*`、`INTERRUPTED`、`HELP_FAILED`；runtime 的 `ExecutionException` 原样向上抛出 |
| `refresh()` | 增量刷新扩展算法（见 2.1） | 同步异常（通常为 runtime `ExecutionException`） |
| `refreshAll()` | 全量重建目录 | 同上 |
| `refreshMetadata()` | 清空已缓存详情与单飞状态（摘要目录保留） | 不抛异常 |
| `enablePluginAndRefresh(runtimeId, pluginId)` | 启用插件并增量刷新 | `PLUGIN_MANAGEMENT_UNSUPPORTED`；启用失败时向上抛出 runtime 异常 |
| `close()` | 空操作；runtime 生命周期由调用方管理 | 不抛异常 |

并发约定：

- 摘要目录以单个不可变快照原子发布；详情按 `(runtimeId, algorithmId)` 单飞加载，带代际计数避免 `refreshMetadata()` 与在途加载竞争；
- 执行使用执行时刻的摘要快照；目录刷新不阻塞正在进行的详情加载；
- 全部公开方法线程安全，`execute` 同步阻塞至 runtime 返回或失败。

## 4. 算法与元数据模型

### 4.1 `AlgorithmSummary`

轻量索引条目，来自目录同步（列表阶段）；不携带参数与输出：

```java
public record AlgorithmSummary(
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
        boolean requiresMatchingCrs,
        Set<String> availableRuntimes) { ... }
```

| 字段 | 说明 |
|---|---|
| `algorithmId` / `provider` | 算法 ID 与 Provider ID |
| `name` / `group` / `description` / `tags` | 展示名称、分组、简短描述与标签 |
| `deprecated` / `canCancel` / `hasKnownIssues` | 废弃、支持取消、已知问题标记 |
| `helpUrl` | 文档 URL；空白归一化为 `null` |
| `requiresMatchingCrs` | 是否要求输入图层 CRS 一致 |
| `availableRuntimes` | 可执行该算法的 Runtime 标识集合；不可变 |

辅助方法：`fromListEntry(RawAlgorithmEntry, Set<String>)`、`withAvailableRuntimes(Set<String>)`、`withDisplay(name, group, description)`（help 值非空时覆盖显示字段）。

### 4.2 `AlgorithmDetails`

完整详情，保证 help 元数据已加载：

```java
public final class AlgorithmDetails {
    public AlgorithmSummary summary();
    public List<ParameterDescriptor> parameters();
    public List<OutputDescriptor> outputs();
    public List<String> documentationFlags();
    public ProviderDescriptor providerDetails();
    public EnvironmentVersions versions();
    // 便捷委托：algorithmId(), provider(), name(), group(), description(), tags(),
    //           deprecated(), canCancel(), hasKnownIssues(), helpUrl(),
    //           requiresMatchingCrs(), availableRuntimes()
}
```

| 方法 | 说明 |
|---|---|
| `summary()` | 摘要（名称/分组/描述已按 help 值细化） |
| `parameters()` / `outputs()` | 类型化参数与输出，不可变 |
| `documentationFlags()` | 文档标记列表（如 `regenerates_primary_key_in_some_scenarios`） |
| `providerDetails()` | 所属 Provider 能力信息 `ProviderDescriptor` |
| `versions()` | 产生 help 的进程环境版本 `EnvironmentVersions` |

### 4.3 `ProviderDescriptor`

```java
public record ProviderDescriptor(
        String providerId, String name, String longName, String version,
        String defaultRasterFileExtension, String defaultVectorFileExtension,
        List<String> supportedOutputRasterExtensions,
        List<String> supportedOutputVectorExtensions,
        List<String> supportedOutputTableExtensions,
        boolean supportsNonFileBasedOutput) { ... }
```

提供 `ProviderDescriptor.EMPTY` 占位常量；空白扩展名归一化为 `null`，列表不可变；`longName` 空白时回退 `name`。

### 4.4 `EnvironmentVersions`

```java
public record EnvironmentVersions(
        String qgisVersion, String qgisCodeRevision, String qtVersion,
        String pythonVersion, String gdalVersion, String geosVersion, String projVersion) { ... }
```

提供 `EnvironmentVersions.EMPTY`；空白值归一化为 `null`；`projVersion` 为数字版本（如 `9.8.1`）。PyQGIS 后端的 `qgisCodeRevision` 为 `null`、`pythonVersion` 反映 worker 解释器版本。

### 4.5 `ParameterDescriptor`

| 方法 | 返回类型 | 说明 |
|---|---|---|
| `name()` | `String` | 参数名（如 `INPUT`、`OUTPUT`） |
| `type()` | `String` | 原始 QGIS 参数类型 id，等价于 `parameterType().id()` |
| `parameterType()` | `ParameterType` | 解析后的类型枚举或 `UnknownParameterType` |
| `description()` | `String` | 参数描述 |
| `required()` | `boolean` | 按 QGIS `optional` 语义且无默认值时为 `true` |
| `advanced()` / `destination()` | `boolean` | 高级参数标记、输出目标标记 |
| `enumValues()` | `List<String>` | 枚举选项标签（非枚举为空列表） |
| `constraints()` | `ParameterConstraints` | 强类型约束 |
| `defaultValue()` | `ParameterValue` | 类型化默认值；无默认值或无法解析时为 `null` |
| `typeName()` | `String` | 参数类型显示名（如 `Vector Features`、`Distance`）；未知时为空串 |
| `typeDescription()` | `String` | 参数类型描述；未知时为空串 |


### 4.6 `OutputDescriptor`

| 方法 | 返回类型 | 说明 |
|---|---|---|
| `name()` / `description()` | `String` | 输出名与描述 |
| `type()` | `String` | 原始输出类型 id |
| `outputType()` | `OutputType` | 已解析的输出类型；未知 id 时为 `null` |

### 4.7 `AlgorithmCatalog`

不可变摘要目录快照：`list()`（`List<AlgorithmSummary>`）、`find(algorithmId)`、`size()`、`version()`；`empty()` 返回空快照。目录版本号随快照重建单调递增；详情不存放在目录中。

### 4.8 映射接口

```java
@FunctionalInterface
public interface AlgorithmMapper<T> {
    T map(AlgorithmSummary algorithm);
}

@FunctionalInterface
public interface AlgorithmDetailsMapper<T> {
    T map(AlgorithmDetails algorithm);
}
```

- `listAlgorithms(mapper)` 使用 `AlgorithmMapper`：只映射摘要字段；返回 `null` 表示跳过该算法；
- `getAlgorithm(..., mapper)` 使用 `AlgorithmDetailsMapper`：映射前会确保 help 详情已加载。

## 5. 参数类型枚举

### 5.1 `ParameterType` / `StandardParameterType` / `UnknownParameterType`

`ParameterType` 为密封接口，提供 `id()`、`category()` 与 `fromId(String)`：

- `StandardParameterType`：57 个 QGIS 3.44 参数类型常量（53 个注册类型 + 4 个插件自定义类型），另提供 `find(String)`；
- `UnknownParameterType(String id)`：未知或未来类型，`category()` 为 `CUSTOM`；元数据仍可解析，执行时抛出 `PARAM_TYPE_UNSUPPORTED`；`ParameterCodecs.supports(type)` 可用于预判。

| 类别（`ParameterCategory`） | 类型 id |
|---|---|
| `BOOLEAN` | `boolean` |
| `STRING` | `string`、`datetime`、`expression`、`execute_sql`、`raster_calc_expression` |
| `NUMERIC` | `number`、`distance`、`area`、`volume`、`duration`、`scale` |
| `ENUM` | `enum` |
| `COMPOSITE` | `color`、`range`、`matrix`、`fields_mapping`、`aggregates`、`idw_interpolation_data`、`relief_colors` |
| `SPATIAL_GEOMETRY` | `point`、`extent`、`geometry` |
| `VECTOR_SOURCE` | `source`、`vector` |
| `RASTER_SOURCE` | `raster` |
| `LAYER` | `layer`、`mesh`、`pointcloud`、`annotation` |
| `MULTI_LAYER` | `multilayer` |
| `FIELD` | `field`、`attribute`、`band` |
| `FILE_PATH` | `file` |
| `DESTINATION` | `sink`、`vectorDestination`、`rasterDestination`、`pointCloudDestination`、`vectorTileDestination`、`fileDestination`、`folderDestination` |
| `RESOURCE` | `crs`、`coordinateoperation`、`authcfg`、`layout`、`layoutitem`、`maptheme` |
| `DATABASE` | `providerconnection`、`databaseschema`、`databasetable` |
| `CUSTOM` | `dxflayers`、`alignrasterlayers`、`tininputlayers`、`vectortilewriterlayers`、`meshdatasetgroups`、`meshdatasettime`、`UnknownParameterType` |

### 5.2 `SourceType`

对应 QGIS `QgsProcessing.SourceType` 代码，提供 `code()`、`qgisName()`、`fromCode(int/Integer)`：

| 枚举 | 代码 | QGIS 名称 |
|---|---|---|
| `VECTOR_POINT` | 0 | `TypeVectorPoint` |
| `VECTOR_LINE` | 1 | `TypeVectorLine` |
| `VECTOR_POLYGON` | 2 | `TypeVectorPolygon` |
| `RASTER` | 3 | `TypeRaster` |
| `FILE` | 4 | `TypeFile` |
| `VECTOR` | 5 | `TypeVector` |
| `MESH` | 6 | `TypeMesh` |
| `PLUGIN` | 7 | `TypePlugin` |
| `POINT_CLOUD` | 8 | `TypePointCloud` |
| `ANNOTATION` | 9 | `TypeAnnotation` |
| `VECTOR_TILE` | 10 | `TypeVectorTile` |
| `VECTOR_ANY_GEOMETRY` | -1 | `TypeVectorAnyGeometry` |
| `MAP_LAYER` | -2 | `TypeMapLayer` |

### 5.3 `OutputType`

`OUTPUT_VECTOR`、`OUTPUT_RASTER`、`OUTPUT_STRING`、`OUTPUT_NUMBER`、`OUTPUT_BOOLEAN`、`OUTPUT_FILE`、`OUTPUT_FOLDER`、`OUTPUT_HTML`、`OUTPUT_LAYER`、`OUTPUT_MULTILAYER`、`OUTPUT_VARIANT`、`OUTPUT_VECTOR_TILE`、`OUTPUT_POINT_CLOUD`，对应 `outputVector` 等 13 个输出类型 id；提供 `id()` 与 `find(id)`。

## 6. 参数约束模型

`ParameterConstraints` 为一个参数提供至多一个非空的强类型约束分区，其余 getter 返回 `null`：

| Getter / 记录 | 字段 | 适用类型 |
|---|---|---|
| `numeric()` / `NumericRange` | `min`、`max`、`dataType`（0 整数，1 浮点）、`defaultUnit` | `number`、`distance`、`area`、`volume`、`duration`、`scale`、`range` |
| `enumOptions()` / `EnumOptions` | `options`、`allowMultiple`、`usesStaticStrings` | `enum` |
| `layerFilter()` / `LayerFilter` | `dataTypes`（`Set<SourceType>`）、`layerType`、`minInputs` | `source`、`vector`、`layer`、`annotation`、`multilayer` |
| `fieldFilter()` / `FieldFilter` | `dataType`、`allowMultiple`、`defaultToAll`、`parentLayer` | `field`、`attribute`、`band` |
| `fileSpec()` / `FileSpec` | `behavior`、`filter`、`extension`、`createByDefault`、`supportsNonFileOutputs`、`supportsAppend` | `file`、`fileDestination`、`folderDestination` |
| `destinationSpec()` / `DestinationSpec` | `dataType`、`createByDefault`、`supportsAppend`、`supportsNonFileOutputs` | `sink`、`vectorDestination`、`rasterDestination`、`pointCloudDestination`、`vectorTileDestination` |
| `dependency()` / `Dependency` | `parentLayer`、`parentConnection`、`parentSchema`、`parentLayout`、`parentMesh`、`datasetGroups`、`sourceCrsParameter`、`destCrsParameter` | `field`/`band`/`expression`/`aggregates`/`fields_mapping`/`layoutitem`/`meshdataset*`/`coordinateoperation`/`databaseschema`/`databasetable` 等 |
| `matrix()` / `MatrixSpec` | `headers`、`rows`、`fixedNumberRows` | `matrix` |
| `geometry()` / `GeometrySpec` | `geometryTypes`、`multipart` | `geometry` |
| `color()` / `ColorSpec` | `opacityEnabled` | `color` |

`ParameterConstraints.empty()` 表示无附加约束；各分区可通过同名静态工厂构造。

## 7. 类型化值模型

`ParameterValue` 为密封接口，调用方可以传入以下类型化值，也可以传入对应的 Java 原生值（`Boolean`、`Number`、`CharSequence`、`Path`、`List`、`Map`），由 `ParameterCodecs` 归一化为类型化值：

| 记录 | 用途与语义 |
|---|---|
| `BooleanValue(boolean)` | `boolean` |
| `NumberValue(Number)` | 数值类参数（`number`/`distance`/`area`/`volume`/`duration`/`scale`） |
| `StringValue(String)` | `string`、`datetime`、`expression`、`execute_sql`、`raster_calc_expression`、`authcfg`、`layout`、`layoutitem`、`maptheme`、`providerconnection`、`databaseschema`、`databasetable`、`coordinateoperation`、`geometry` |
| `PathValue(String)` | `file`、`fileDestination`、`folderDestination` 及所有输出目标；保留原始字符串形式 |
| `EnumValue(List<EnumChoice>)` | `enum`；`EnumChoice(index, label)` 保存规范化后的索引与标签 |
| `LayerValue(String)` / `LayerListValue(List<String>)` | 图层/数据源引用（`source`、`vector`、`raster`、`mesh`、`pointcloud`、`annotation`、`layer`）与多图层（`multilayer`）；也用于以图层引用表示的 `extent` |
| `ExtentValue(xMin, xMax, yMin, yMax)` | `extent`（QGIS 顺序为 xMin, xMax, yMin, yMax） |
| `PointValue(x, y)` | `point` |
| `RangeValue(min, max)` | `range` |
| `CrsValue(String)` / `ColorValue(String)` | `crs`、`color` |
| `FieldValue(List<String>)` | `field`、`attribute` |
| `BandValue(List<Integer>)` | `band` |
| `MatrixValue(List<List<Object>>)` | `matrix`；编码为扁平值列表 |
| `FieldMappingValue(List<FieldMapping>)` | `fields_mapping`；`FieldMapping(name, type, expression, length, precision, subType, subName, alias, comment)` |
| `AggregateValue(List<AggregateField>)` | `aggregates`；`AggregateField(name, type, input, aggregate)` |
| `DxfLayersValue(List<DxfLayer>)` | `dxflayers`；`DxfLayer(layer, attributeIndex, buildDataDefinedBlocks, dataDefinedBlocksMaximumNumberOfClasses, overriddenLayerName)` |
| `AlignedRasterLayersValue(List<AlignedRasterLayer>)` | `alignrasterlayers`；`AlignedRasterLayer(inputFile, outputFile, resampleMethod, rescale)` |
| `TinInputLayersValue(List<TinInputLayer>)` | `tininputlayers`；`TinInputLayer(source, type, attributeIndex)` |
| `VectorTileLayersValue(List<VectorTileLayer>)` | `vectortilewriterlayers`；`VectorTileLayer(layer, filterExpression, layerName, minZoom, maxZoom)` |
| `MeshDatasetGroupsValue(List<Integer>)` | `meshdatasetgroups`（数据集组索引列表） |
| `MeshDatasetTimeValue(String type, List<Integer> datasetStep, String dateTime)` | `meshdatasettime`；`type` 支持 `static`、`current-context-time`、`dataset-time-step`（`datasetStep` 为两个索引）与 `defined-date-time`（`dateTime` 为 ISO 时间字符串） |
| `InterpolationDataValue(List<InterpolationSource>)` | `idw_interpolation_data`；`InterpolationSource(source, valueSource, attributeIndex, sourceType)` |
| `ReliefColorsValue(List<ReliefColor>)` | `relief_colors`；`ReliefColor(low, high, red, green, blue)` |

## 8. 参数校验与编码

### 8.1 校验流程（`JsonParamCodec.encode`）

1. **未知参数拒绝**：未在算法 help 中声明的参数抛出 `PARAM_UNKNOWN`；
2. **必填校验**：缺失且 `required()` 为 `true` 的参数抛出 `PARAM_MISSING`；值为 `null` 视同缺失；可选参数缺省时不写入编码结果（由 QGIS 使用默认值）；
3. **类型归一化**：按参数类型归一化为 `ParameterValue`；类型不匹配或格式非法抛出 `PARAM_INVALID`；未知类型或自定义类型未支持时抛出 `PARAM_TYPE_UNSUPPORTED`；
4. **值域约束**：数值上下限与整数/浮点类型、枚举选项与多选、多图层 `minInputs`、字段/波段多选、矩阵行列与固定行数、结构化条目必填键、RGB 范围等；
5. **依赖校验**：参数引用的父参数（`parentLayer`、`parentConnection`、`parentSchema`、`parentLayout`、`parentMesh`、`datasetGroups`）必须已在算法中声明且已提供，否则抛出 `PARAM_DEPENDENCY`；`sourceCrsParameter`/`destCrsParameter` 必须为已声明的参数；
6. **编码**：按算法参数声明顺序输出 JSON 兼容的 `Map<String,Object>`，仅包含已提供的参数。

本地校验只覆盖语法、值域与参数间依赖，不读取数据集或探测图层/文件的实际类型与内容；此类语义校验由 QGIS 在运行时完成。

### 8.2 各类型编码约定

| 参数类型 | 接受输入示例 | 编码结果 |
|---|---|---|
| `boolean` | `true`、`"true"`/`"false"` | JSON boolean |
| 数值类 | `25`、`"25"`、`2.5` | JSON 数值；正整数范围字符串归一化为 `Integer`/`Long`，其余为 `Double` |
| `enum` | 标签 `"Flat"` 或索引 `1`（多选为列表） | 普通枚举编码为索引（单值整数/多值整数数组）；`usesStaticStrings=true` 的枚举编码为标签（单值字符串/多值字符串数组） |
| `string`、`expression`、`datetime`、`execute_sql`、`raster_calc_expression` 等 | 任意字符串 | JSON 字符串 |
| `crs` / `color` / 资源引用类 | `"EPSG:4326"`、`"#ff0000"`、逻辑对象名 | JSON 字符串（校验非空白） |
| `point` | `"1.5,10.1"`、`[1.5,10.1]`、`PointValue` | `"x,y"` |
| `extent` | `"0,10,0,10"`、`[0,10,0,10]`、`ExtentValue`、图层引用 | `"xMin,xMax,yMin,yMax"`；图层引用原样输出 |
| `range` | `"0,255"`、`[0,255]`、`RangeValue` | `"min,max"` |
| `file`/目标参数 | `Path`、字符串、`PathValue` | 路径原始字符串 |
| 图层/数据源类 | `Path`、字符串、`LayerValue` | 图层引用字符串 |
| `multilayer` | 引用列表或单个引用、`LayerListValue` | JSON 字符串数组 |
| `field`/`attribute` | `"name"`、字段列表、`FieldValue` | 单值为字符串，多值为字符串数组 |
| `band` | `1`、`1,2` 列表、`BandValue` | 单值为整数，多值为整数数组 |
| `matrix` | `[[0,10,1]]`、行列表、`MatrixValue`、扁平列表 | 扁平数组 `[0,10,1]`；行长度须一致并匹配 `headers` 数量，固定行数时校验行数 |
| `fields_mapping` | 对象列表或 `FieldMappingValue` | 对象数组，每项包含 `name`、`type`、`expression`（始终输出），可选 `length`、`precision`、`sub_type`、`sub_name`、`alias`、`comment` |
| `aggregates` | 对象列表或 `AggregateValue` | 对象数组，每项包含 `name`、`type`、`input`、`aggregate` |
| `dxflayers` | 图层引用列表/对象列表或 `DxfLayersValue` | 对象数组，每项包含 `layer` 及非空的可选字段 |
| `alignrasterlayers` | 对象列表或 `AlignedRasterLayersValue` | 对象数组，每项必须包含非空 `inputFile` 与 `outputFile`，可选 `resampleMethod`、`rescale` |
| `tininputlayers` | 对象列表或 `TinInputLayersValue` | 对象数组，每项包含 `source`、`type`、`attributeIndex` |
| `vectortilewriterlayers` | 引用列表/对象列表或 `VectorTileLayersValue` | 对象数组，每项包含 `layer` 及非空的可选字段 |
| `meshdatasetgroups` | 整数或整数列表、`MeshDatasetGroupsValue` | 整数数组 |
| `meshdatasettime` | 对象或 `MeshDatasetTimeValue` | JSON 对象：`{type}`、`{type, value:[start,end]}` 或 `{type, value:dateTime}` |
| `idw_interpolation_data` | `"source::~::0::~::1::~::0"` 字符串、对象列表或 `InterpolationDataValue` | QGIS 字符串格式 `source::~::valueSource::~::attributeIndex::~::sourceType`，多源以 `::|::` 分隔 |
| `relief_colors` | `"100,200,0,0,0;200,300,255,255,255"`、五元列表或 `ReliefColorsValue` | 分号分隔的颜色类字符串，每项为 `low,high,red,green,blue` |

## 9. 执行模型

### 9.1 `ExecutionRequest`

```java
public ExecutionRequest(String algorithmId, String runtimeId, Map<String, Object> parameters);
```

- `algorithmId` 与 `runtimeId` 均不可为空白，否则构造时抛出 `IllegalArgumentException`；
- `parameters` 为 `null` 时视为空 Map；构造时复制为不可变 Map；值可为 Java 原生类型、`Path` 或 `ParameterValue`；
- 访问器：`algorithmId()`、`runtimeId()`、`parameters()`。

### 9.2 `ExecutionResult`

| 方法 | 返回类型 | 说明 |
|---|---|---|
| `success()` | `boolean` | 算法是否成功（算法自身失败返回 `false`） |
| `outputs()` | `Map<String,Object>` | 算法输出原始映射（不可变） |
| `typedOutputs()` | `Map<String, OutputValue>` | 按声明输出类型包装的类型化输出映射（不可变） |
| `raw()` | `RawExecutionResult` | runtime 原始结果（诊断用） |
| `runtimeId()` | `String` | 实际执行的 Runtime 标识（服务注册时的 runtimeId） |
| `errorMessage()` | `String` | 失败描述（成功时为 `null`） |
| `durationMs()` | `long` | runtime 调用耗时（毫秒） |

算法自身失败（非零退出码等）由 runtime 以 `RawExecutionResult.success=false` 返回并适配为 `ExecutionResult`，不抛异常；基础设施失败（超时、启动失败、协议错误、关闭等）由 runtime 抛出 `ExecutionException` 并向上传递。

### 9.2.1 `OutputValue`

`ExecutionResult.typedOutputs()` 将原始输出按 `OutputDescriptor.outputType()` 包装为密封类型：

| 记录 | 适用输出类型 |
|---|---|
| `StringOutput(String)` | `outputString`、`outputHtml` |
| `NumberOutput(Number)` | `outputNumber` |
| `BooleanOutput(boolean)` | `outputBoolean` |
| `LayerOutput(OutputType, String)` | `outputVector`、`outputRaster`、`outputLayer`、`outputVectorTile`、`outputPointCloud` |
| `LayersOutput(List<String>)` | `outputMultilayer` |
| `FileOutput(OutputType, String)` | `outputFile`、`outputFolder` |
| `VariantOutput(Object)` | `outputVariant`、未知输出类型或与声明类型不匹配的值 |

未在运行时输出映射中出现的声明输出不会出现在 `typedOutputs()` 中；未声明的输出按原始值类型推断（字符串/数值/布尔），其他值包装为 `VariantOutput`。

### 9.3 `AlgorithmExecutor`

```java
public AlgorithmExecutor(QgisRuntime runtime);
public ExecutionResult execute(String runtimeId, AlgorithmDetails details, Map<String, Object> parameters);
```

使用 `JsonParamCodec` 编码参数并调用所选 Runtime 的 `runtime.execute(algorithmId, encoded)`，再适配为 `ExecutionResult`。线程安全，无状态。

### 9.4 `JsonParamCodec`

```java
public final class JsonParamCodec {
    public Map<String, Object> encode(AlgorithmDetails details, Map<String, Object> parameters);
}
```

按第 8 节流程校验并编码参数；返回值可直接作为 runtime 执行参数。无状态，线程安全。

### 9.5 `AlgorithmException`

继承 `RuntimeException`，表示算法层错误。消息以稳定错误前缀开头：

| 前缀 | 触发场景 |
|---|---|
| `RUNTIME_NOT_FOUND` | 请求的 runtimeId 未在服务中注册 |
| `ALGORITHM_NOT_FOUND` | 算法不在当前目录快照中（或帮助加载期间被移除） |
| `ALGORITHM_NOT_AVAILABLE` | 算法在 `availableRuntimes()` 中不包含请求的 runtimeId |
| `PARAM_UNKNOWN` | 传入了未声明的参数 |
| `PARAM_MISSING` | 缺少必填参数 |
| `PARAM_INVALID` | 参数值格式、类型、值域或结构化条目非法 |
| `PARAM_DEPENDENCY` | 参数依赖的父参数未提供或未声明 |
| `PARAM_TYPE_UNSUPPORTED` | 参数类型为未知/未来类型（`UnknownParameterType`） |
| `PLUGIN_MANAGEMENT_UNSUPPORTED` | Runtime 未实现 `PluginManagementRuntime` 时调用 `enablePluginAndRefresh` |
| `INTERRUPTED` | 等待帮助元数据时线程被中断 |
| `HELP_FAILED` | 帮助元数据加载出现非运行时异常 |

Runtime 的 `ExecutionException`（如 `EXEC_TIMEOUT`、`PROCESS_FAILED`、`WORKER_CRASHED`、`RUNTIME_CLOSED`、`PARAM_INVALID` 等）由算法层原样向上传递；详见 [QGIS_RUNTIME.md](QGIS_RUNTIME.md)。

## 10. 目录与元数据工具类

### 10.1 `HelpMetadataParser`

```java
public static List<ParameterDescriptor> parseParameters(RawAlgorithmHelp help);
public static List<OutputDescriptor> parseOutputs(RawAlgorithmHelp help);
public static ProviderDescriptor parseProvider(RawProviderEntry raw);
public static EnvironmentVersions parseVersions(RawEnvironmentVersions raw);
```

消费 runtime `org.lzz.qgis.runtime.raw` 包提供的 `RawParameter`（含 `acceptableValues`、`metadata`、`rawDefinition`、`typeName`、`typeDescription`）生成类型化描述符与默认值；原始定义不对外暴露。`parseProvider`/`parseVersions` 将 help 中的 Provider 能力与版本信息转换为算法层类型；空白/缺失值归一化为 `ProviderDescriptor.EMPTY` / `EnvironmentVersions.EMPTY`。

### 10.2 `CatalogSynchronizer`

```java
public CatalogSynchronizer();
public CatalogSynchronizer(AlgorithmOptions options);
public AlgorithmCatalog sync(AlgorithmCatalog previous, Map<String, ? extends QgisRuntime> runtimes, boolean full);
```

按 `AlgorithmOptions` 执行全量或增量同步，支持多 Runtime 有界并行列举、按 `algorithmId` 去重与失败 Runtime 的旧条目保留。`QgisAlgorithmService` 内部使用该组件；仅需直接构建目录快照时使用。

### 10.3 `ParameterCodecs`

```java
public static boolean supports(ParameterType type);
public static ParameterValue normalize(ParameterDescriptor descriptor, Object raw);
public static void validate(ParameterDescriptor descriptor, ParameterValue value);
public static Object encode(ParameterDescriptor descriptor, ParameterValue value);
public static ParameterValue decodeDefault(ParameterType type, ParameterConstraints constraints,
        List<String> enumValues, Object rawDefault);
```

提供参数值归一化、校验、编码与默认值解码的静态入口，可用于自定义校验或对类型化模型做单元验证。

## 11. 典型用法

### 11.1 多 Runtime 聚合

```java
try (QgisRuntime pyqgis = new PyQgisRuntime(PyQgisRuntimeProperties.builder()
                .profile(new PyQgisProfile("pyqgis", "", 2, Duration.ofSeconds(120)))
                .queueTimeout(Duration.ofMillis(1)).build());
     QgisRuntime nativeFast = new QgisProcessRuntime(QgisProcessRuntimeProperties.builder()
             .profile(QgisProcessProfile.nativeFastBuilder().poolSize(2).build()).build());
     QgisAlgorithmService service = new QgisAlgorithmServiceImpl(Map.of(
             "pyqgis", pyqgis, "native-fast", nativeFast))) {

    Set<String> candidates = service.availableRuntimes("native:buffer");
    ExecutionResult result = service.execute(new ExecutionRequest(
            "native:buffer", "pyqgis", Map.of(
                    "INPUT", Path.of("C:/data/in.geojson"),
                    "DISTANCE", 10,
                    "END_CAP_STYLE", "Flat",
                    "OUTPUT", Path.of("C:/data/out.gpkg"))));
}
```


### 11.2 增量扩展刷新与自定义选项

```java
AlgorithmOptions options = AlgorithmOptions.builder()
        .excludedProviders(Set.of("pdal"))
        .builtInProviders(Set.of("native", "gdal", "qgis", "grass", "pdal", "3d", "model", "script", "project"))
        .syncParallelism(4)
        .lazySync(false)
        .build();

QgisAlgorithmService service = new QgisAlgorithmServiceImpl(runtimes, options);

// 插件安装并启用后：仅刷新扩展算法，内置算法不重新列举
service.enablePluginAndRefresh("pyqgis", "my_plugin");

// QGIS 升级或内置 Provider 变化后：全量重建
service.refreshAll();

// 插件算法定义变化后：清除已加载元数据，下次执行按需重新加载
service.refreshMetadata();
```

### 11.3 使用类型化参数值

```java
ParameterValue.ExtentValue extent = new ParameterValue.ExtentValue(0, 10, 0, 10);
ParameterValue.EnumValue style = new ParameterValue.EnumValue(
        List.of(new ParameterValue.EnumChoice(1, "Flat")));
ParameterValue.FieldMappingValue mapping = new ParameterValue.FieldMappingValue(List.of(
        new ParameterValue.FieldMapping("id2", 2, "\"id\"", 10, 0, null, null, null, null)));

Map<String, Object> parameters = new LinkedHashMap<>();
parameters.put("INPUT", Path.of("C:/data/in.geojson"));
parameters.put("EXTENT", extent);
parameters.put("END_CAP_STYLE", style);
parameters.put("FIELDS_MAPPING", mapping);
```

类型化值、Java 原生值与十六进制/结构化对象列表可混合使用；`ParameterCodecs` 统一完成归一化与校验。

### 11.4 自定义算法对象映射

```java
// 轻量摘要映射（不加载 help）：用于工具目录或算法索引
record ToolIndex(String id, String name, String description, Set<String> runtimes) {}

List<ToolIndex> tools = service.listAlgorithms(summary -> new ToolIndex(
        summary.algorithmId(), summary.name(), summary.description(), summary.availableRuntimes()));

// 完整详情映射（自动加载 help 并缓存）：用于单个工具的参数 schema
record ToolSpec(String id, String name, String description, String helpUrl,
                List<ParameterDescriptor> parameters, ProviderDescriptor provider) {}

ToolSpec spec = service.getAlgorithm("native:buffer", details -> new ToolSpec(
        details.algorithmId(), details.name(), details.description(), details.helpUrl(),
        details.parameters(), details.providerDetails()));

// 指定从某个 Runtime 读取 help
ToolSpec fromWorker = service.getAlgorithm("pyqgis", "native:buffer", details -> new ToolSpec(
        details.algorithmId(), details.name(), details.description(), details.helpUrl(),
        details.parameters(), details.providerDetails()));
```

`listAlgorithms(mapper)` 返回 `null` 表示过滤掉该算法；`getAlgorithm(..., mapper)` 在未命中缓存时按需加载详情，结果按 `(runtimeId, algorithmId)` 缓存，`refreshMetadata()` 后失效。

## 12. 行为约定与边界

- 服务聚合多个 Runtime 并按 `algorithmId` 去重；`listAlgorithms()` 只返回轻量摘要，完整详情由 `getAlgorithm(...)` 按需加载（默认使用字典序最小的可用 Runtime；显式指定 Runtime 时校验其可用性）；执行必须显式指定 `runtimeId`，库内不提供优先级、溢出、降级或检索策略；
- 目录首次构建后，`refresh()` 仅更新扩展 Provider 的算法；内置 Provider 的算法变化需调用 `refreshAll()`；
- 详情按 `(runtimeId, algorithmId)` 懒加载并单飞缓存；摘要目录刷新不清空详情缓存，`refreshMetadata()` 递增代际并清空缓存与在途加载；
- 参数校验不做数据集探测；本地校验通过不代表 QGIS 一定接受，最终以 runtime 执行结果为准；
- 未知或未来 QGIS 参数类型以 `UnknownParameterType` 表达，描述符与 help 列表可正常解析，执行该参数时返回 `PARAM_TYPE_UNSUPPORTED`；
- `qgis_process` 后端对枚举索引/标签的要求由编码层统一处理（普通枚举编码索引，`usesStaticStrings=true` 编码标签）；PyQGIS 后端 worker 内部对两种形式做等价归一化。
