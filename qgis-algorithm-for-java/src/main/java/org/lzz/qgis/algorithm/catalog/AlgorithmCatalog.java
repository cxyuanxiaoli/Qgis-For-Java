package org.lzz.qgis.algorithm.catalog;

import org.lzz.qgis.algorithm.AlgorithmSummary;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Immutable catalog snapshot holding lightweight algorithm summaries and their runtime availability.
 */
public final class AlgorithmCatalog {

    private final Map<String, AlgorithmSummary> algorithms;
    private final long version;

    private AlgorithmCatalog(Map<String, AlgorithmSummary> algorithms, long version) {
        this.algorithms = Collections.unmodifiableMap(new LinkedHashMap<>(algorithms));
        this.version = version;
    }

    public static AlgorithmCatalog empty() {
        return new AlgorithmCatalog(Map.of(), 0);
    }

    static AlgorithmCatalog of(Map<String, AlgorithmSummary> algorithms, long version) {
        return new AlgorithmCatalog(algorithms, version);
    }

    public List<AlgorithmSummary> list() {
        return List.copyOf(algorithms.values());
    }

    public Optional<AlgorithmSummary> find(String algorithmId) {
        return Optional.ofNullable(algorithms.get(algorithmId));
    }

    public int size() {
        return algorithms.size();
    }

    public long version() {
        return version;
    }
}
