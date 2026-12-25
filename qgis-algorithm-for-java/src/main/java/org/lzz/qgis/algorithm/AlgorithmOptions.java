package org.lzz.qgis.algorithm;

import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import java.util.LinkedHashSet;
import java.util.Set;

/** Immutable configuration for {@code QgisAlgorithmServiceImpl}. */
public final class AlgorithmOptions {

    /** Providers shipped with QGIS; skipped by incremental refreshes. */
    public static final Set<String> DEFAULT_BUILT_IN_PROVIDERS = Set.of(
            "native", "gdal", "qgis", "grass", "pdal", "3d", "model", "script", "project");

    private final Set<String> excludedProviders;
    private final Set<String> builtInProviders;
    private final boolean lazySync;
    private final int syncParallelism;

    private AlgorithmOptions(Builder builder) {
        this.excludedProviders = Set.copyOf(builder.excludedProviders);
        this.builtInProviders = Set.copyOf(builder.builtInProviders);
        this.lazySync = builder.lazySync;
        this.syncParallelism = builder.syncParallelism;
    }

    public static AlgorithmOptions defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Providers never included in the catalog, on both full and incremental syncs. */
    public Set<String> excludedProviders() {
        return excludedProviders;
    }

    /** Providers considered part of QGIS itself; excluded from incremental extension refreshes. */
    public Set<String> builtInProviders() {
        return builtInProviders;
    }

    /** When true the constructor skips the initial catalog sync. */
    public boolean lazySync() {
        return lazySync;
    }

    /** Maximum runtimes listed concurrently during sync. */
    public int syncParallelism() {
        return syncParallelism;
    }

    public static final class Builder {

        private final Set<String> excludedProviders = new LinkedHashSet<>();
        private final Set<String> builtInProviders = new LinkedHashSet<>(DEFAULT_BUILT_IN_PROVIDERS);
        private boolean lazySync = false;
        private int syncParallelism = 2;

        private Builder() {
        }

        public Builder excludedProviders(Set<String> providers) {
            excludedProviders.clear();
            if (providers != null) {
                excludedProviders.addAll(providers);
            }
            return this;
        }

        public Builder builtInProviders(Set<String> providers) {
            builtInProviders.clear();
            if (providers != null) {
                builtInProviders.addAll(providers);
            }
            return this;
        }

        public Builder lazySync(boolean lazySync) {
            this.lazySync = lazySync;
            return this;
        }

        public Builder syncParallelism(int syncParallelism) {
            if (syncParallelism < 1) {
                throw new IllegalArgumentException("syncParallelism must be >= 1");
            }
            this.syncParallelism = syncParallelism;
            return this;
        }

        public AlgorithmOptions build() {
            return new AlgorithmOptions(this);
        }
    }
}
