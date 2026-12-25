package org.lzz.gdal.runtime;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

/** Configuration for the GDAL runtime. */
public final class GdalRuntimeProperties {

    /** Default environment blocklist; a {@code *} suffix matches case-insensitive prefixes. */
    public static final Set<String> DEFAULT_ENVIRONMENT_BLOCKLIST = Set.of(
            "*_PASSWORD", "*_PASSWD", "*_SECRET", "*_TOKEN", "*_API_KEY", "*_APIKEY",
            "PGPASSWORD", "MYSQL_PWD", "AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN",
            "AZURE_CLIENT_SECRET", "GOOGLE_APPLICATION_CREDENTIALS", "GITHUB_TOKEN", "GH_TOKEN", "NPM_TOKEN");

    private final String id;
    private final Path gdalBin;
    private final boolean autoFallback;
    private final int poolSize;
    private final Duration timeout;
    private final Set<String> environmentBlocklist;
    private final Duration queueTimeout;
    private final Duration closeGrace;
    private final boolean logging;

    private GdalRuntimeProperties(Builder builder) {
        this.id = builder.id == null || builder.id.isBlank() ? "gdal" : builder.id;
        this.gdalBin = builder.gdalBin;
        this.autoFallback = builder.autoFallback;
        this.poolSize = builder.poolSize;
        this.timeout = builder.timeout;
        this.environmentBlocklist = Set.copyOf(builder.environmentBlocklist);
        this.queueTimeout = builder.queueTimeout;
        if (this.queueTimeout != null && (this.queueTimeout.isZero() || this.queueTimeout.isNegative())) {
            throw new IllegalArgumentException("GDAL queueTimeout must be positive");
        }
        this.closeGrace = builder.closeGrace;
        this.logging = builder.logging;
        if (this.closeGrace != null && (this.closeGrace.isZero() || this.closeGrace.isNegative())) {
            throw new IllegalArgumentException("GDAL closeGrace must be positive");
        }
        if (poolSize < 1) {
            throw new IllegalArgumentException("GDAL poolSize must be >= 1, got: " + poolSize);
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("GDAL timeout must be positive");
        }
        if (timeout.toMillis() < 1) {
            throw new IllegalArgumentException("GDAL timeout must be at least 1 ms");
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public static GdalRuntimeProperties defaults() {
        return builder().build();
    }

    /** Instance identifier used as the status log tag; defaults to {@code gdal}. */
    public String id() {
        return id;
    }

    /** Optional GDAL bin directory; {@code null} discovers it from GDAL_BIN_PATH, PATH and install roots. */
    public Path gdalBin() {
        return gdalBin;
    }

    /** Whether an invalid explicit path falls back to automatic discovery (default {@code true}). */
    public boolean autoFallback() {
        return autoFallback;
    }

    /** Maximum number of concurrent GDAL processes. */
    public int poolSize() {
        return poolSize;
    }

    /** Timeout for one invocation. */
    public Duration timeout() {
        return timeout;
    }

    /** Optional wait for in-flight work on close; {@code null} means no wait. */
    public Duration closeGrace() {
        return closeGrace;
    }

    /** Environment blocklist applied to child processes. */
    public Set<String> environmentBlocklist() {
        return environmentBlocklist;
    }

    /** Optional wait for a pool slot; {@code null} waits indefinitely. */
    public Duration queueTimeout() {
        return queueTimeout;
    }

    /** Whether status logs are emitted through {@link System.Logger}. */
    public boolean logging() {
        return logging;
    }

    public static final class Builder {
        private String id = "gdal";
        private Path gdalBin;
        private boolean autoFallback = true;
        private int poolSize = 4;
        private Duration timeout = Duration.ofSeconds(120);
        private final Set<String> environmentBlocklist = new LinkedHashSet<>(DEFAULT_ENVIRONMENT_BLOCKLIST);
        private Duration queueTimeout;
        private Duration closeGrace;
        private boolean logging;

        private Builder() {
        }

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder gdalBin(Path gdalBin) {
            this.gdalBin = gdalBin;
            return this;
        }

        public Builder autoFallback(boolean autoFallback) {
            this.autoFallback = autoFallback;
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

        public Builder environmentBlocklist(Set<String> environmentBlocklist) {
            this.environmentBlocklist.clear();
            if (environmentBlocklist != null) {
                this.environmentBlocklist.addAll(environmentBlocklist);
            }
            return this;
        }

        public Builder queueTimeout(Duration queueTimeout) {
            this.queueTimeout = queueTimeout;
            return this;
        }

        public Builder closeGrace(Duration closeGrace) {
            this.closeGrace = closeGrace;
            return this;
        }

        /** Enables runtime status logs; disabled by default. */
        public Builder logging(boolean logging) {
            this.logging = logging;
            return this;
        }

        public GdalRuntimeProperties build() {
            return new GdalRuntimeProperties(this);
        }
    }
}
