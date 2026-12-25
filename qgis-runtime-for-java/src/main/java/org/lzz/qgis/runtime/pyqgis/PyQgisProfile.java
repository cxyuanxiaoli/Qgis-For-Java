package org.lzz.qgis.runtime.pyqgis;

import org.lzz.qgis.runtime.api.RuntimeProfile;

import java.time.Duration;
import java.util.regex.Pattern;

/** Immutable worker profile: identity and resource limits only; the worker always uses the full default environment. */
public record PyQgisProfile(String id, String description, int poolSize, Duration timeout)
        implements RuntimeProfile {

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9-]{0,31}");

    public PyQgisProfile {
        if (id == null || !ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("worker profile id must match " + ID_PATTERN.pattern() + ", got: " + id);
        }
        description = description == null ? "" : description;
        if (poolSize < 1) {
            throw new IllegalArgumentException("worker profile '" + id + "' poolSize must be >= 1, got: " + poolSize);
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("worker profile '" + id + "' timeout must be positive");
        }
        if (timeout.toMillis() < 1) {
            throw new IllegalArgumentException("worker profile '" + id + "' timeout must be at least 1 ms");
        }
    }

    public static PyQgisProfile of(String id) {
        return new PyQgisProfile(id, "", 2, Duration.ofSeconds(120));
    }

    /** Creates a builder with defaults: empty description, poolSize 2, timeout 120 s. */
    public static Builder builder(String id) {
        return new Builder(id);
    }

    public static final class Builder {
        private final String id;
        private String description = "";
        private int poolSize = 2;
        private Duration timeout = Duration.ofSeconds(120);

        private Builder(String id) {
            this.id = id;
        }

        public Builder description(String description) {
            this.description = description == null ? "" : description;
            return this;
        }

        public Builder poolSize(int poolSize) {
            this.poolSize = poolSize;
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        public PyQgisProfile build() {
            return new PyQgisProfile(id, description, poolSize, timeout);
        }
    }
}
