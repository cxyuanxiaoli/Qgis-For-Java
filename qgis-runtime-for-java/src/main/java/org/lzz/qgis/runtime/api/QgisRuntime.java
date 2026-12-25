package org.lzz.qgis.runtime.api;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared runtime facade; each instance represents one profile and one process pool. All methods are thread safe. */
public interface QgisRuntime extends AutoCloseable {

    /** The single profile represented by this runtime instance. */
    RuntimeProfile profile();

    /** Lists providers with their metadata and algorithm counts. */
    List<RawProviderEntry> listProviders();

    List<RawAlgorithmEntry> listAlgorithms();

    /** Lists algorithms excluding the given provider ids; null or empty means all. */
    default List<RawAlgorithmEntry> listAlgorithms(Set<String> excludedProviders) {
        if (excludedProviders == null || excludedProviders.isEmpty()) {
            return listAlgorithms();
        }
        validateExcludedProviders(excludedProviders);
        List<RawAlgorithmEntry> algorithms = listAlgorithms();
        List<RawAlgorithmEntry> filtered = new ArrayList<>(algorithms.size());
        for (RawAlgorithmEntry entry : algorithms) {
            if (!excludedProviders.contains(entry.provider())) {
                filtered.add(entry);
            }
        }
        return List.copyOf(filtered);
    }

    private static void validateExcludedProviders(Set<String> excludedProviders) {
        for (String provider : excludedProviders) {
            if (provider == null || provider.isBlank()) {
                throw new ExecutionException("PARAM_INVALID: excludedProviders must not contain null or blank values");
            }
        }
    }

    RawAlgorithmHelp getAlgorithmHelp(String algorithmId);

    RawExecutionResult execute(String algorithmId, Map<String, Object> parameters);

    @Override
    void close();
}
