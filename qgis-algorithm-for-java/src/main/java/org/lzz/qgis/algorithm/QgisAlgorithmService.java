package org.lzz.qgis.algorithm;

import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.ExecutionResult;

import java.util.List;
import java.util.Set;

/** Algorithm service facade; summaries come from the catalog, details are loaded lazily per runtime. */
public interface QgisAlgorithmService extends AutoCloseable {

    /** Lightweight algorithm summaries from the current catalog snapshot; help metadata is not loaded. */
    List<AlgorithmSummary> listAlgorithms();

    /** Maps each summary; returning null skips the entry. */
    <T> List<T> listAlgorithms(AlgorithmMapper<T> mapper);

    /** Runtime identifiers able to execute the given algorithm; empty when the algorithm is unknown. */
    Set<String> availableRuntimes(String algorithmId);

    /** Loads full details, using the lexicographically first available runtime when not cached. */
    AlgorithmDetails getAlgorithm(String algorithmId);

    /** Loads full algorithm details from the specified runtime. */
    AlgorithmDetails getAlgorithm(String runtimeId, String algorithmId);

    /** Loads full algorithm details and maps them to an application object. */
    <T> T getAlgorithm(String algorithmId, AlgorithmDetailsMapper<T> mapper);

    /** Loads full algorithm details from the specified runtime and maps them to an application object. */
    <T> T getAlgorithm(String runtimeId, String algorithmId, AlgorithmDetailsMapper<T> mapper);

    ExecutionResult execute(ExecutionRequest request);

    /** Incrementally refreshes extension providers; built-in providers stay untouched. */
    void refresh();

    /** Full catalog rebuild listing every non-excluded provider on all runtimes. */
    void refreshAll();

    /** Clears all lazily loaded help details while keeping algorithm summaries and availability. */
    void refreshMetadata();

    /** Enables a plugin on the selected runtime and incrementally refreshes that runtime's catalog. */
    void enablePluginAndRefresh(String runtimeId, String pluginId);

    @Override
    default void close() {
    }
}
