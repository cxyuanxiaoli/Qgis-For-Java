package org.lzz.qgis.algorithm;

/** Maps an {@link AlgorithmSummary} to an application object; returning null skips the entry. */
@FunctionalInterface
public interface AlgorithmMapper<T> {

    T map(AlgorithmSummary algorithm);
}
