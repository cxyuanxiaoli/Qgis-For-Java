# qgis-algorithm-for-java Public API

English | [简体中文](QGIS_ALGORITHM.md)

This document defines the public API of the `qgis-algorithm-for-java` module, including the algorithm catalog, typed parameter model, parameter validation and encoding, execution service and behavioral contracts. Package-private implementations and internal collaboration details are not part of the public API and are not covered here.

## 1. Module Overview

`qgis-algorithm-for-java` has a one-way dependency on the `api` and `raw` packages of `qgis-runtime-for-java` and is responsible for:

- Aggregating multiple Runtimes and maintaining a deduplicated **algorithm summary catalog** (`AlgorithmSummary`) with Runtime availability sets;
- Building the catalog fully on first use, then incrementally refreshing only extension (plugin) algorithms;
- Loading `help` on demand to produce **full algorithm details** (`AlgorithmDetails`: typed parameters, outputs, Provider capabilities, version information);
- Validating and encoding parameters for an explicit Runtime and invoking that runtime to execute the algorithm;
- Adapting execution results into the domain object `ExecutionResult`;
- Providing `AlgorithmMapper` / `AlgorithmDetailsMapper` custom mapping interfaces to output application-layer objects directly.

**Summary/detail separation**: `listAlgorithms()` returns lightweight `AlgorithmSummary` objects (without loading help); when parameters/outputs are needed, call `getAlgorithm(...)` to obtain `AlgorithmDetails` (lazily loaded and cached per `(runtimeId, algorithmId)`).

```text
org.lzz.qgis.algorithm
├── AlgorithmException          algorithm-layer exception
├── AlgorithmOptions            service configuration
├── AlgorithmSummary            lightweight algorithm summary (core public type)
├── AlgorithmDetails            full algorithm details (core public type)
├── AlgorithmMapper             summary -> custom object mapping interface
├── AlgorithmDetailsMapper      details -> custom object mapping interface
├── QgisAlgorithmService        algorithm service interface (core public type)
├── catalog
│   ├── AlgorithmCatalog        immutable summary catalog snapshot
│   ├── CatalogSynchronizer     catalog synchronizer (full/incremental, bounded parallelism)
│   ├── HelpMetadataParser      Raw help -> typed metadata/Provider/versions
│   └── ParameterCodecs         parameter normalization/validation/encoding/default decoding
├── descriptor
│   ├── ParameterDescriptor     typed parameter metadata
│   ├── OutputDescriptor        typed output metadata
│   ├── ProviderDescriptor      typed Provider capability metadata
│   ├── EnvironmentVersions     environment version information
│   ├── ParameterType           sealed parameter type interface
│   ├── StandardParameterType   enum of 57 parameter types
│   ├── UnknownParameterType    wrapper for unknown/future types
│   ├── ParameterCategory       parameter category enum
│   ├── SourceType              QGIS data source/layer type codes
│   ├── OutputType              enum of 13 output types
│   ├── ParameterConstraints    strongly typed parameter constraints
│   ├── ParameterValue          typed parameter value model
│   └── OutputValue             typed output value model
└── execution
    ├── AlgorithmExecutor       encoding, runtime invocation, result adaptation
    ├── ExecutionRequest        execution request
    ├── ExecutionResult         execution result
    ├── JsonParamCodec          parameter validation and JSON input encoding
    └── QgisAlgorithmServiceImpl default implementation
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

| Option | Default | Description |
|---|---|---|
| `excludedProviders` | empty set | Providers excluded from both full and incremental sync; passed to the runtime's `excludedProviders` filtering, neither included in the catalog nor participating in sync |
| `builtInProviders` | `native`, `gdal`, `qgis`, `grass`, `pdal`, `3d`, `model`, `script`, `project` | Set treated as QGIS built-in Providers. After the first full build, incremental `refresh()` no longer re-enumerates algorithms of these Providers, and their catalog entries remain unchanged; other Providers are treated as extension Providers and updated during incremental refresh |
| `lazySync` | `false` | When `true`, the constructor does not build the catalog; call `refresh()` or `refreshAll()` before execution |
| `syncParallelism` | `2` | Maximum number of threads concurrently enumerating Runtimes during sync; must be `>= 1` |

`Builder` provides same-named fluent methods: `excludedProviders(Set<String>)`, `builtInProviders(Set<String>)`, `lazySync(boolean)`, `syncParallelism(int)` and `build()`.

### 2.1 Catalog Refresh Semantics

| Method | Behavior |
|---|---|
| Construction (`lazySync=false`) | First full build: enumerates all non-excluded Providers (built-in + extension), parses list information and builds the availability matrix; does not load `help` metadata |
| `refresh()` | **Incremental refresh of extension algorithms**: if the catalog is empty, automatically performs a full build; otherwise calls `runtime.listAlgorithms(excluded)` on each Runtime with `builtInProviders` (unioned with `excludedProviders`) as the exclusion set, updating only extension algorithm summaries and availability while built-in algorithm summaries are kept as-is. A failed Runtime retains its entries and availability from the previous snapshot |
| `refreshAll()` | **Full rebuild**: re-enumerates algorithms of all non-excluded Providers across all Runtimes and rebuilds availability sets. Suitable after QGIS upgrades or changes to the built-in algorithm set |
| `refreshMetadata()` | Clears all cached `help` details and single-flight load state (summary catalog and availability unchanged); reloads on demand on the next `getAlgorithm`/`execute` |
| `enablePluginAndRefresh(runtimeId, pluginId)` | Available only when the specified Runtime implements `PluginManagementRuntime`; enables the plugin first, then runs incremental `refresh()` so the new plugin's extension algorithms enter the catalog |

If enumerating a single Runtime fails, that Runtime's algorithms and availability from the previous snapshot are retained (with logging) and the catalog does not shrink; if all Runtimes fail, the first runtime exception is thrown.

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

The default implementation is `QgisAlgorithmServiceImpl`, which aggregates multiple independent Runtimes and deduplicates them:

```java
public QgisAlgorithmServiceImpl(QgisRuntime runtime);
public QgisAlgorithmServiceImpl(List<QgisRuntime> runtimes);
public QgisAlgorithmServiceImpl(Map<String, ? extends QgisRuntime> runtimes);
public QgisAlgorithmServiceImpl(Map<String, ? extends QgisRuntime> runtimes, AlgorithmOptions options);
public AlgorithmOptions options();
```

| Method | Description | Exceptions/error prefixes |
|---|---|---|
| `listAlgorithms()` | Returns the immutable `AlgorithmSummary` list in the current catalog snapshot (sorted by algorithm id); does not load help | Throws nothing |
| `listAlgorithms(mapper)` | Applies `AlgorithmMapper` to each summary; entries where the mapper returns `null` are skipped; the result is immutable; does not load help | Throws nothing (mapper exceptions propagate as-is) |
| `availableRuntimes(algorithmId)` | Returns the set of Runtime identifiers that can execute the algorithm; unknown algorithms return an empty set | Throws nothing |
| `getAlgorithm(algorithmId)` | Loads full details; on a cache miss uses the **lexicographically smallest** Runtime in `availableRuntimes` | `ALGORITHM_NOT_FOUND`, `INTERRUPTED`, `HELP_FAILED`; runtime exceptions propagate as-is |
| `getAlgorithm(runtimeId, algorithmId)` | Loads full details from the specified Runtime (validates that the Runtime is registered and the algorithm is available) | `RUNTIME_NOT_FOUND`, `ALGORITHM_NOT_FOUND`, `ALGORITHM_NOT_AVAILABLE`, `INTERRUPTED`, `HELP_FAILED` |
| `getAlgorithm(algorithmId, mapper)` / `getAlgorithm(runtimeId, algorithmId, mapper)` | Loads full details, applies `AlgorithmDetailsMapper` and returns the custom object; returns `null` when the mapper returns `null` | Same as the corresponding detail methods (no additional exceptions) |
| `execute(request)` | Validates the Runtime, algorithm, availability and parameters, then invokes the specified runtime; details are single-flight loaded per `(runtimeId, algorithmId)` | `RUNTIME_NOT_FOUND`, `ALGORITHM_NOT_FOUND`, `ALGORITHM_NOT_AVAILABLE`, `PARAM_*`, `INTERRUPTED`, `HELP_FAILED`; runtime `ExecutionException` propagates as-is |
| `refresh()` | Incremental refresh of extension algorithms (see 2.1) | Sync exceptions (usually runtime `ExecutionException`) |
| `refreshAll()` | Full catalog rebuild | Same as above |
| `refreshMetadata()` | Clears cached details and single-flight state (summary catalog retained) | Throws nothing |
| `enablePluginAndRefresh(runtimeId, pluginId)` | Enables the plugin and performs an incremental refresh | `PLUGIN_MANAGEMENT_UNSUPPORTED`; runtime exceptions propagate on enable failure |
| `close()` | No-op; the caller manages the runtime lifecycle | Throws nothing |

Concurrency contract:

- The summary catalog is published atomically as a single immutable snapshot; details are single-flight loaded per `(runtimeId, algorithmId)` with a generation counter to avoid races between `refreshMetadata()` and in-flight loads;
- Execution uses the summary snapshot taken at execution time; catalog refresh does not block ongoing detail loads;
- All public methods are thread-safe; `execute` blocks synchronously until the runtime returns or fails.

## 4. Algorithm and Metadata Models

### 4.1 `AlgorithmSummary`

Lightweight index entry produced by catalog synchronization (list phase); carries no parameters or outputs:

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

| Field | Description |
|---|---|
| `algorithmId` / `provider` | Algorithm id and Provider id |
| `name` / `group` / `description` / `tags` | Display name, group, short description and tags |
| `deprecated` / `canCancel` / `hasKnownIssues` | Deprecation, cancellation support and known-issue flags |
| `helpUrl` | Documentation URL; blank normalized to `null` |
| `requiresMatchingCrs` | Whether matching input layer CRS is required |
| `availableRuntimes` | Set of Runtime identifiers that can execute the algorithm; immutable |

Helper methods: `fromListEntry(RawAlgorithmEntry, Set<String>)`, `withAvailableRuntimes(Set<String>)`, `withDisplay(name, group, description)` (overrides display fields when the help value is non-blank).

### 4.2 `AlgorithmDetails`

Full details; guarantees that help metadata has been loaded:

```java
public final class AlgorithmDetails {
    public AlgorithmSummary summary();
    public List<ParameterDescriptor> parameters();
    public List<OutputDescriptor> outputs();
    public List<String> documentationFlags();
    public ProviderDescriptor providerDetails();
    public EnvironmentVersions versions();
    // convenience delegates: algorithmId(), provider(), name(), group(), description(), tags(),
    //                        deprecated(), canCancel(), hasKnownIssues(), helpUrl(),
    //                        requiresMatchingCrs(), availableRuntimes()
}
```

| Method | Description |
|---|---|
| `summary()` | Summary (name/group/description refined with help values) |
| `parameters()` / `outputs()` | Typed parameters and outputs; immutable |
| `documentationFlags()` | Documentation flag list (e.g. `regenerates_primary_key_in_some_scenarios`) |
| `providerDetails()` | Capability information of the owning Provider, `ProviderDescriptor` |
| `versions()` | Environment versions of the process that produced the help, `EnvironmentVersions` |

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

Provides the placeholder constant `ProviderDescriptor.EMPTY`; blank extensions are normalized to `null`, lists are immutable, and `longName` falls back to `name` when blank.

### 4.4 `EnvironmentVersions`

```java
public record EnvironmentVersions(
        String qgisVersion, String qgisCodeRevision, String qtVersion,
        String pythonVersion, String gdalVersion, String geosVersion, String projVersion) { ... }
```

Provides `EnvironmentVersions.EMPTY`; blank values are normalized to `null`; `projVersion` is a numeric version (e.g. `9.8.1`). On the PyQGIS backend, `qgisCodeRevision` is `null` and `pythonVersion` reflects the worker interpreter version.

### 4.5 `ParameterDescriptor`

| Method | Return type | Description |
|---|---|---|
| `name()` | `String` | Parameter name (e.g. `INPUT`, `OUTPUT`) |
| `type()` | `String` | Raw QGIS parameter type id, equivalent to `parameterType().id()` |
| `parameterType()` | `ParameterType` | Resolved type enum or `UnknownParameterType` |
| `description()` | `String` | Parameter description |
| `required()` | `boolean` | `true` when the parameter follows QGIS `optional` semantics and has no default value |
| `advanced()` / `destination()` | `boolean` | Advanced parameter flag and output destination flag |
| `enumValues()` | `List<String>` | Enum option labels (empty list for non-enum parameters) |
| `constraints()` | `ParameterConstraints` | Strongly typed constraints |
| `defaultValue()` | `ParameterValue` | Typed default value; `null` when there is no default or it cannot be parsed |
| `typeName()` | `String` | Display name of the parameter type (e.g. `Vector Features`, `Distance`); empty string when unknown |
| `typeDescription()` | `String` | Description of the parameter type; empty string when unknown |


### 4.6 `OutputDescriptor`

| Method | Return type | Description |
|---|---|---|
| `name()` / `description()` | `String` | Output name and description |
| `type()` | `String` | Raw output type id |
| `outputType()` | `OutputType` | Resolved output type; `null` for unknown ids |

### 4.7 `AlgorithmCatalog`

Immutable summary catalog snapshot: `list()` (`List<AlgorithmSummary>`), `find(algorithmId)`, `size()`, `version()`; `empty()` returns an empty snapshot. The catalog version increases monotonically with each snapshot rebuild; details are not stored in the catalog.

### 4.8 Mapping Interfaces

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

- `listAlgorithms(mapper)` uses `AlgorithmMapper`: it maps summary fields only; returning `null` skips the algorithm;
- `getAlgorithm(..., mapper)` uses `AlgorithmDetailsMapper`: help details are guaranteed to be loaded before mapping.

## 5. Parameter Type Enums

### 5.1 `ParameterType` / `StandardParameterType` / `UnknownParameterType`

`ParameterType` is a sealed interface providing `id()`, `category()` and `fromId(String)`:

- `StandardParameterType`: 57 QGIS 3.44 parameter type constants (53 registered types + 4 plugin custom types), plus `find(String)`;
- `UnknownParameterType(String id)`: unknown or future types, with `category()` equal to `CUSTOM`; metadata can still be parsed, but execution throws `PARAM_TYPE_UNSUPPORTED`; `ParameterCodecs.supports(type)` can be used to check support in advance.

| Category (`ParameterCategory`) | Type ids |
|---|---|
| `BOOLEAN` | `boolean` |
| `STRING` | `string`, `datetime`, `expression`, `execute_sql`, `raster_calc_expression` |
| `NUMERIC` | `number`, `distance`, `area`, `volume`, `duration`, `scale` |
| `ENUM` | `enum` |
| `COMPOSITE` | `color`, `range`, `matrix`, `fields_mapping`, `aggregates`, `idw_interpolation_data`, `relief_colors` |
| `SPATIAL_GEOMETRY` | `point`, `extent`, `geometry` |
| `VECTOR_SOURCE` | `source`, `vector` |
| `RASTER_SOURCE` | `raster` |
| `LAYER` | `layer`, `mesh`, `pointcloud`, `annotation` |
| `MULTI_LAYER` | `multilayer` |
| `FIELD` | `field`, `attribute`, `band` |
| `FILE_PATH` | `file` |
| `DESTINATION` | `sink`, `vectorDestination`, `rasterDestination`, `pointCloudDestination`, `vectorTileDestination`, `fileDestination`, `folderDestination` |
| `RESOURCE` | `crs`, `coordinateoperation`, `authcfg`, `layout`, `layoutitem`, `maptheme` |
| `DATABASE` | `providerconnection`, `databaseschema`, `databasetable` |
| `CUSTOM` | `dxflayers`, `alignrasterlayers`, `tininputlayers`, `vectortilewriterlayers`, `meshdatasetgroups`, `meshdatasettime`, `UnknownParameterType` |

### 5.2 `SourceType`

Corresponds to QGIS `QgsProcessing.SourceType` codes and provides `code()`, `qgisName()` and `fromCode(int/Integer)`:

| Enum | Code | QGIS name |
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

`OUTPUT_VECTOR`, `OUTPUT_RASTER`, `OUTPUT_STRING`, `OUTPUT_NUMBER`, `OUTPUT_BOOLEAN`, `OUTPUT_FILE`, `OUTPUT_FOLDER`, `OUTPUT_HTML`, `OUTPUT_LAYER`, `OUTPUT_MULTILAYER`, `OUTPUT_VARIANT`, `OUTPUT_VECTOR_TILE`, `OUTPUT_POINT_CLOUD`, corresponding to the 13 output type ids such as `outputVector`; provides `id()` and `find(id)`.

## 6. Parameter Constraint Model

`ParameterConstraints` provides at most one non-null strongly typed constraint section per parameter; the other getters return `null`:

| Getter / record | Fields | Applicable types |
|---|---|---|
| `numeric()` / `NumericRange` | `min`, `max`, `dataType` (0 integer, 1 floating point), `defaultUnit` | `number`, `distance`, `area`, `volume`, `duration`, `scale`, `range` |
| `enumOptions()` / `EnumOptions` | `options`, `allowMultiple`, `usesStaticStrings` | `enum` |
| `layerFilter()` / `LayerFilter` | `dataTypes` (`Set<SourceType>`), `layerType`, `minInputs` | `source`, `vector`, `layer`, `annotation`, `multilayer` |
| `fieldFilter()` / `FieldFilter` | `dataType`, `allowMultiple`, `defaultToAll`, `parentLayer` | `field`, `attribute`, `band` |
| `fileSpec()` / `FileSpec` | `behavior`, `filter`, `extension`, `createByDefault`, `supportsNonFileOutputs`, `supportsAppend` | `file`, `fileDestination`, `folderDestination` |
| `destinationSpec()` / `DestinationSpec` | `dataType`, `createByDefault`, `supportsAppend`, `supportsNonFileOutputs` | `sink`, `vectorDestination`, `rasterDestination`, `pointCloudDestination`, `vectorTileDestination` |
| `dependency()` / `Dependency` | `parentLayer`, `parentConnection`, `parentSchema`, `parentLayout`, `parentMesh`, `datasetGroups`, `sourceCrsParameter`, `destCrsParameter` | `field`/`band`/`expression`/`aggregates`/`fields_mapping`/`layoutitem`/`meshdataset*`/`coordinateoperation`/`databaseschema`/`databasetable`, etc. |
| `matrix()` / `MatrixSpec` | `headers`, `rows`, `fixedNumberRows` | `matrix` |
| `geometry()` / `GeometrySpec` | `geometryTypes`, `multipart` | `geometry` |
| `color()` / `ColorSpec` | `opacityEnabled` | `color` |

`ParameterConstraints.empty()` means no additional constraints; each section can be constructed through a same-named static factory.

## 7. Typed Value Model

`ParameterValue` is a sealed interface. Callers may pass the typed values below, or the corresponding native Java values (`Boolean`, `Number`, `CharSequence`, `Path`, `List`, `Map`), which `ParameterCodecs` normalizes into typed values:

| Record | Purpose and semantics |
|---|---|
| `BooleanValue(boolean)` | `boolean` |
| `NumberValue(Number)` | Numeric parameters (`number`/`distance`/`area`/`volume`/`duration`/`scale`) |
| `StringValue(String)` | `string`, `datetime`, `expression`, `execute_sql`, `raster_calc_expression`, `authcfg`, `layout`, `layoutitem`, `maptheme`, `providerconnection`, `databaseschema`, `databasetable`, `coordinateoperation`, `geometry` |
| `PathValue(String)` | `file`, `fileDestination`, `folderDestination` and all output destinations; preserves the original string form |
| `EnumValue(List<EnumChoice>)` | `enum`; `EnumChoice(index, label)` stores the normalized index and label |
| `LayerValue(String)` / `LayerListValue(List<String>)` | Layer/data source references (`source`, `vector`, `raster`, `mesh`, `pointcloud`, `annotation`, `layer`) and multi-layer (`multilayer`); also used for `extent` expressed as a layer reference |
| `ExtentValue(xMin, xMax, yMin, yMax)` | `extent` (QGIS order is xMin, xMax, yMin, yMax) |
| `PointValue(x, y)` | `point` |
| `RangeValue(min, max)` | `range` |
| `CrsValue(String)` / `ColorValue(String)` | `crs`, `color` |
| `FieldValue(List<String>)` | `field`, `attribute` |
| `BandValue(List<Integer>)` | `band` |
| `MatrixValue(List<List<Object>>)` | `matrix`; encoded as a flat value list |
| `FieldMappingValue(List<FieldMapping>)` | `fields_mapping`; `FieldMapping(name, type, expression, length, precision, subType, subName, alias, comment)` |
| `AggregateValue(List<AggregateField>)` | `aggregates`; `AggregateField(name, type, input, aggregate)` |
| `DxfLayersValue(List<DxfLayer>)` | `dxflayers`; `DxfLayer(layer, attributeIndex, buildDataDefinedBlocks, dataDefinedBlocksMaximumNumberOfClasses, overriddenLayerName)` |
| `AlignedRasterLayersValue(List<AlignedRasterLayer>)` | `alignrasterlayers`; `AlignedRasterLayer(inputFile, outputFile, resampleMethod, rescale)` |
| `TinInputLayersValue(List<TinInputLayer>)` | `tininputlayers`; `TinInputLayer(source, type, attributeIndex)` |
| `VectorTileLayersValue(List<VectorTileLayer>)` | `vectortilewriterlayers`; `VectorTileLayer(layer, filterExpression, layerName, minZoom, maxZoom)` |
| `MeshDatasetGroupsValue(List<Integer>)` | `meshdatasetgroups` (list of dataset group indices) |
| `MeshDatasetTimeValue(String type, List<Integer> datasetStep, String dateTime)` | `meshdatasettime`; `type` supports `static`, `current-context-time`, `dataset-time-step` (`datasetStep` is two indices) and `defined-date-time` (`dateTime` is an ISO time string) |
| `InterpolationDataValue(List<InterpolationSource>)` | `idw_interpolation_data`; `InterpolationSource(source, valueSource, attributeIndex, sourceType)` |
| `ReliefColorsValue(List<ReliefColor>)` | `relief_colors`; `ReliefColor(low, high, red, green, blue)` |

## 8. Parameter Validation and Encoding

### 8.1 Validation Flow (`JsonParamCodec.encode`)

1. **Reject unknown parameters**: parameters not declared in the algorithm help throw `PARAM_UNKNOWN`;
2. **Required check**: missing parameters whose `required()` is `true` throw `PARAM_MISSING`; a `null` value is treated as missing; omitted optional parameters are not written into the encoded result (QGIS applies its defaults);
3. **Type normalization**: normalize to `ParameterValue` by parameter type; type mismatch or invalid format throws `PARAM_INVALID`; unknown types or unsupported custom types throw `PARAM_TYPE_UNSUPPORTED`;
4. **Value constraints**: numeric lower/upper bounds and integer/floating type, enum options and multi-select, multi-layer `minInputs`, field/band multi-select, matrix rows/columns and fixed row count, required keys of structured entries, RGB ranges, etc.;
5. **Dependency validation**: parent parameters referenced by a parameter (`parentLayer`, `parentConnection`, `parentSchema`, `parentLayout`, `parentMesh`, `datasetGroups`) must be declared in the algorithm and provided, otherwise `PARAM_DEPENDENCY` is thrown; `sourceCrsParameter`/`destCrsParameter` must be declared parameters;
6. **Encoding**: outputs a JSON-compatible `Map<String,Object>` in algorithm parameter declaration order, containing only provided parameters.

Local validation covers only syntax, value ranges and inter-parameter dependencies; it does not read datasets or probe actual layer/file types and contents. Such semantic validation is performed by QGIS at runtime.

### 8.2 Encoding Conventions by Type

| Parameter type | Example accepted input | Encoded result |
|---|---|---|
| `boolean` | `true`, `"true"`/`"false"` | JSON boolean |
| Numeric types | `25`, `"25"`, `2.5` | JSON number; positive integer range strings normalized to `Integer`/`Long`, others to `Double` |
| `enum` | Label `"Flat"` or index `1` (list for multi-select) | Regular enums encoded as index (single integer / integer array); enums with `usesStaticStrings=true` encoded as labels (single string / string array) |
| `string`, `expression`, `datetime`, `execute_sql`, `raster_calc_expression`, etc. | Any string | JSON string |
| `crs` / `color` / resource reference types | `"EPSG:4326"`, `"#ff0000"`, logical object names | JSON string (validated non-blank) |
| `point` | `"1.5,10.1"`, `[1.5,10.1]`, `PointValue` | `"x,y"` |
| `extent` | `"0,10,0,10"`, `[0,10,0,10]`, `ExtentValue`, layer reference | `"xMin,xMax,yMin,yMax"`; layer references emitted verbatim |
| `range` | `"0,255"`, `[0,255]`, `RangeValue` | `"min,max"` |
| `file`/destination parameters | `Path`, string, `PathValue` | Raw path string |
| Layer/data source types | `Path`, string, `LayerValue` | Layer reference string |
| `multilayer` | List of references or a single reference, `LayerListValue` | JSON string array |
| `field`/`attribute` | `"name"`, field list, `FieldValue` | String for a single value, string array for multiple values |
| `band` | `1`, a `1,2` list, `BandValue` | Integer for a single value, integer array for multiple values |
| `matrix` | `[[0,10,1]]`, row list, `MatrixValue`, flat list | Flat array `[0,10,1]`; row lengths must be consistent and match the number of `headers`; row count is validated when fixed rows are required |
| `fields_mapping` | Object list or `FieldMappingValue` | Object array; each item contains `name`, `type`, `expression` (always emitted), optionally `length`, `precision`, `sub_type`, `sub_name`, `alias`, `comment` |
| `aggregates` | Object list or `AggregateValue` | Object array; each item contains `name`, `type`, `input`, `aggregate` |
| `dxflayers` | Layer reference list/object list or `DxfLayersValue` | Object array; each item contains `layer` and non-null optional fields |
| `alignrasterlayers` | Object list or `AlignedRasterLayersValue` | Object array; each item must contain non-blank `inputFile` and `outputFile`, optionally `resampleMethod`, `rescale` |
| `tininputlayers` | Object list or `TinInputLayersValue` | Object array; each item contains `source`, `type`, `attributeIndex` |
| `vectortilewriterlayers` | Reference list/object list or `VectorTileLayersValue` | Object array; each item contains `layer` and non-null optional fields |
| `meshdatasetgroups` | Integer or integer list, `MeshDatasetGroupsValue` | Integer array |
| `meshdatasettime` | Object or `MeshDatasetTimeValue` | JSON object: `{type}`, `{type, value:[start,end]}` or `{type, value:dateTime}` |
| `idw_interpolation_data` | `"source::~::0::~::1::~::0"` string, object list or `InterpolationDataValue` | QGIS string format `source::~::valueSource::~::attributeIndex::~::sourceType`, multiple sources separated by `::|::` |
| `relief_colors` | `"100,200,0,0,0;200,300,255,255,255"`, five-element list or `ReliefColorsValue` | Semicolon-separated color-class string, each item `low,high,red,green,blue` |

## 9. Execution Model

### 9.1 `ExecutionRequest`

```java
public ExecutionRequest(String algorithmId, String runtimeId, Map<String, Object> parameters);
```

- Neither `algorithmId` nor `runtimeId` may be blank, otherwise the constructor throws `IllegalArgumentException`;
- `parameters == null` is treated as an empty map; copied into an immutable map at construction; values may be native Java types, `Path` or `ParameterValue`;
- Accessors: `algorithmId()`, `runtimeId()`, `parameters()`.

### 9.2 `ExecutionResult`

| Method | Return type | Description |
|---|---|---|
| `success()` | `boolean` | Whether the algorithm succeeded (algorithm failure itself returns `false`) |
| `outputs()` | `Map<String,Object>` | Raw algorithm output map (immutable) |
| `typedOutputs()` | `Map<String, OutputValue>` | Typed output map wrapped according to declared output types (immutable) |
| `raw()` | `RawExecutionResult` | Raw runtime result (for diagnostics) |
| `runtimeId()` | `String` | Identifier of the Runtime that actually executed (the runtimeId used at service registration) |
| `errorMessage()` | `String` | Failure description (`null` on success) |
| `durationMs()` | `long` | Runtime call duration (milliseconds) |

Algorithm failure itself (non-zero exit code, etc.) is returned by the runtime as `RawExecutionResult.success=false` and adapted into `ExecutionResult` without throwing; infrastructure failures (timeout, startup failure, protocol error, closed, etc.) are thrown by the runtime as `ExecutionException` and propagate upward.

### 9.2.1 `OutputValue`

`ExecutionResult.typedOutputs()` wraps raw outputs as sealed types based on `OutputDescriptor.outputType()`:

| Record | Applicable output types |
|---|---|
| `StringOutput(String)` | `outputString`, `outputHtml` |
| `NumberOutput(Number)` | `outputNumber` |
| `BooleanOutput(boolean)` | `outputBoolean` |
| `LayerOutput(OutputType, String)` | `outputVector`, `outputRaster`, `outputLayer`, `outputVectorTile`, `outputPointCloud` |
| `LayersOutput(List<String>)` | `outputMultilayer` |
| `FileOutput(OutputType, String)` | `outputFile`, `outputFolder` |
| `VariantOutput(Object)` | `outputVariant`, unknown output types, or values not matching the declared type |

Declared outputs that do not appear in the runtime output map do not appear in `typedOutputs()`; undeclared outputs are inferred from the raw value type (string/number/boolean), and other values are wrapped as `VariantOutput`.

### 9.3 `AlgorithmExecutor`

```java
public AlgorithmExecutor(QgisRuntime runtime);
public ExecutionResult execute(String runtimeId, AlgorithmDetails details, Map<String, Object> parameters);
```

Encodes parameters with `JsonParamCodec`, calls `runtime.execute(algorithmId, encoded)` on the selected Runtime, and adapts the result to `ExecutionResult`. Thread-safe and stateless.

### 9.4 `JsonParamCodec`

```java
public final class JsonParamCodec {
    public Map<String, Object> encode(AlgorithmDetails details, Map<String, Object> parameters);
}
```

Validates and encodes parameters according to Section 8; the return value can be passed directly as runtime execution parameters. Stateless and thread-safe.

### 9.5 `AlgorithmException`

Extends `RuntimeException` and represents algorithm-layer errors. Messages start with stable error prefixes:

| Prefix | Trigger |
|---|---|
| `RUNTIME_NOT_FOUND` | The requested runtimeId is not registered in the service |
| `ALGORITHM_NOT_FOUND` | The algorithm is not in the current catalog snapshot (or was removed while loading help) |
| `ALGORITHM_NOT_AVAILABLE` | The requested runtimeId is not in `availableRuntimes()` |
| `PARAM_UNKNOWN` | An undeclared parameter was supplied |
| `PARAM_MISSING` | A required parameter is missing |
| `PARAM_INVALID` | Invalid parameter value format, type, range or structured entry |
| `PARAM_DEPENDENCY` | A parent parameter required by a parameter is not provided or not declared |
| `PARAM_TYPE_UNSUPPORTED` | The parameter type is unknown/future (`UnknownParameterType`) |
| `PLUGIN_MANAGEMENT_UNSUPPORTED` | `enablePluginAndRefresh` called when the Runtime does not implement `PluginManagementRuntime` |
| `INTERRUPTED` | The thread was interrupted while waiting for help metadata |
| `HELP_FAILED` | A non-runtime exception occurred while loading help metadata |

Runtime `ExecutionException` values (such as `EXEC_TIMEOUT`, `PROCESS_FAILED`, `WORKER_CRASHED`, `RUNTIME_CLOSED`, `PARAM_INVALID`, etc.) propagate unchanged through the algorithm layer; see [QGIS_RUNTIME.en.md](QGIS_RUNTIME.en.md).

## 10. Catalog and Metadata Utilities

### 10.1 `HelpMetadataParser`

```java
public static List<ParameterDescriptor> parseParameters(RawAlgorithmHelp help);
public static List<OutputDescriptor> parseOutputs(RawAlgorithmHelp help);
public static ProviderDescriptor parseProvider(RawProviderEntry raw);
public static EnvironmentVersions parseVersions(RawEnvironmentVersions raw);
```

Consumes `RawParameter` (including `acceptableValues`, `metadata`, `rawDefinition`, `typeName`, `typeDescription`) from the runtime's `org.lzz.qgis.runtime.raw` package to produce typed descriptors and default values; raw definitions are not exposed publicly. `parseProvider`/`parseVersions` convert Provider capabilities and version information in the help into algorithm-layer types; blank/missing values are normalized to `ProviderDescriptor.EMPTY` / `EnvironmentVersions.EMPTY`.

### 10.2 `CatalogSynchronizer`

```java
public CatalogSynchronizer();
public CatalogSynchronizer(AlgorithmOptions options);
public AlgorithmCatalog sync(AlgorithmCatalog previous, Map<String, ? extends QgisRuntime> runtimes, boolean full);
```

Performs full or incremental synchronization according to `AlgorithmOptions`, with bounded parallel enumeration across Runtimes, deduplication by `algorithmId` and retention of previous entries for failed Runtimes. Used internally by `QgisAlgorithmService`; use directly only when you need to build a catalog snapshot yourself.

### 10.3 `ParameterCodecs`

```java
public static boolean supports(ParameterType type);
public static ParameterValue normalize(ParameterDescriptor descriptor, Object raw);
public static void validate(ParameterDescriptor descriptor, ParameterValue value);
public static Object encode(ParameterDescriptor descriptor, ParameterValue value);
public static ParameterValue decodeDefault(ParameterType type, ParameterConstraints constraints,
        List<String> enumValues, Object rawDefault);
```

Static entry points for parameter value normalization, validation, encoding and default decoding; useful for custom validation or unit verification of the typed model.

## 11. Typical Usage

### 11.1 Multi-Runtime Aggregation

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


### 11.2 Incremental Extension Refresh and Custom Options

```java
AlgorithmOptions options = AlgorithmOptions.builder()
        .excludedProviders(Set.of("pdal"))
        .builtInProviders(Set.of("native", "gdal", "qgis", "grass", "pdal", "3d", "model", "script", "project"))
        .syncParallelism(4)
        .lazySync(false)
        .build();

QgisAlgorithmService service = new QgisAlgorithmServiceImpl(runtimes, options);

// After a plugin is installed and enabled: refresh extension algorithms only; built-in algorithms are not re-enumerated
service.enablePluginAndRefresh("pyqgis", "my_plugin");

// After a QGIS upgrade or built-in Provider change: full rebuild
service.refreshAll();

// After plugin algorithm definitions change: clear loaded metadata; reload on demand at the next execution
service.refreshMetadata();
```

### 11.3 Using Typed Parameter Values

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

Typed values, native Java values and lists of hex/structured objects can be mixed; `ParameterCodecs` performs normalization and validation uniformly.

### 11.4 Custom Algorithm Object Mapping

```java
// Lightweight summary mapping (no help loading): for tool catalogs or algorithm indexes
record ToolIndex(String id, String name, String description, Set<String> runtimes) {}

List<ToolIndex> tools = service.listAlgorithms(summary -> new ToolIndex(
        summary.algorithmId(), summary.name(), summary.description(), summary.availableRuntimes()));

// Full detail mapping (loads and caches help automatically): for a single tool's parameter schema
record ToolSpec(String id, String name, String description, String helpUrl,
                List<ParameterDescriptor> parameters, ProviderDescriptor provider) {}

ToolSpec spec = service.getAlgorithm("native:buffer", details -> new ToolSpec(
        details.algorithmId(), details.name(), details.description(), details.helpUrl(),
        details.parameters(), details.providerDetails()));

// Read help from a specific Runtime
ToolSpec fromWorker = service.getAlgorithm("pyqgis", "native:buffer", details -> new ToolSpec(
        details.algorithmId(), details.name(), details.description(), details.helpUrl(),
        details.parameters(), details.providerDetails()));
```

Returning `null` from `listAlgorithms(mapper)` filters out the algorithm; `getAlgorithm(..., mapper)` lazily loads details on a cache miss, caches results per `(runtimeId, algorithmId)`, and invalidates them after `refreshMetadata()`.

## 12. Behavioral Contracts and Boundaries

- The service aggregates multiple Runtimes and deduplicates by `algorithmId`; `listAlgorithms()` returns lightweight summaries only, and full details are loaded on demand by `getAlgorithm(...)` (defaulting to the lexicographically smallest available Runtime; when a Runtime is specified explicitly, its availability is validated); execution must specify `runtimeId` explicitly, and the library provides no priority, overflow, fallback or search policies;
- After the first catalog build, `refresh()` updates only extension Providers' algorithms; changes to built-in Providers' algorithms require `refreshAll()`;
- Details are lazily loaded and single-flight cached per `(runtimeId, algorithmId)`; summary catalog refreshes do not clear the detail cache, while `refreshMetadata()` increments the generation and clears the cache and in-flight loads;
- Parameter validation does not probe datasets; passing local validation does not guarantee that QGIS accepts the values, and the final outcome is determined by runtime execution;
- Unknown or future QGIS parameter types are represented by `UnknownParameterType`; descriptors and help lists can still be parsed normally, while executing such a parameter returns `PARAM_TYPE_UNSUPPORTED`;
- Requirements of the `qgis_process` backend for enum indices/labels are handled uniformly by the encoding layer (regular enums encoded as indices, `usesStaticStrings=true` encoded as labels); the PyQGIS worker normalizes both forms equivalently inside the worker.

