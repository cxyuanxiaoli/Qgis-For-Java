package org.lzz.qgis.algorithm;

/** Maps {@link AlgorithmDetails} to an application object. */
@FunctionalInterface
public interface AlgorithmDetailsMapper<T> {

    T map(AlgorithmDetails algorithm);
}
