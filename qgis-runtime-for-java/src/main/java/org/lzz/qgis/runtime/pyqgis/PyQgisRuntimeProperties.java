package org.lzz.qgis.runtime.pyqgis;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

/** Configuration for one PyQGIS runtime instance. */
public final class PyQgisRuntimeProperties {

    /** Default environment blocklist; a {@code *} suffix matches case-insensitive prefixes. */
    public static final Set<String> DEFAULT_ENVIRONMENT_BLOCKLIST = Set.of(
            "*_PASSWORD", "*_PASSWD", "*_SECRET", "*_TOKEN", "*_API_KEY", "*_APIKEY",
            "PGPASSWORD", "MYSQL_PWD", "AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN",
            "AZURE_CLIENT_SECRET", "GOOGLE_APPLICATION_CREDENTIALS", "GITHUB_TOKEN", "GH_TOKEN", "NPM_TOKEN");

    private final Path python;
    private final Duration startupTimeout;
    private final PyQgisProfile profile;
    private final Set<String> environmentBlocklist;
    private final Duration queueTimeout;
    private final Duration closeGrace;
    private final boolean logging;

    private PyQgisRuntimeProperties(Builder builder) {
        this.python = builder.python;
        this.startupTimeout = builder.startupTimeout;
        this.environmentBlocklist = Set.copyOf(builder.environmentBlocklist);
        this.queueTimeout = builder.queueTimeout;
        if (this.queueTimeout != null && (this.queueTimeout.isZero() || this.queueTimeout.isNegative())) {
            throw new IllegalArgumentException("queueTimeout must be positive");
        }
        this.closeGrace = builder.closeGrace;
        this.logging = builder.logging;
        if (this.closeGrace != null && (this.closeGrace.isZero() || this.closeGrace.isNegative())) {
            throw new IllegalArgumentException("closeGrace must be positive");
        }
        if (builder.startupTimeout == null || builder.startupTimeout.isZero() || builder.startupTimeout.isNegative()) {
            throw new IllegalArgumentException("worker startupTimeout must be positive");
        }
        if (builder.startupTimeout.toMillis() < 1) {
            throw new IllegalArgumentException("worker startupTimeout must be at least 1 ms");
        }
        this.profile = builder.profile != null
                ? builder.profile
                : new PyQgisProfile("default", "", 2, Duration.ofSeconds(120));
    }

    public static Builder builder() {
        return new Builder();
    }

    public static PyQgisRuntimeProperties defaults() {
        return builder().build();
    }

    /** Optional Python interpreter; {@code null} discovers it from OSGeo4W or PATH. */
    public Path python() {
        return python;
    }

    public Duration startupTimeout() {
        return startupTimeout;
    }

    /** The single profile represented by this runtime instance. */
    public PyQgisProfile profile() {
        return profile;
    }

    /** Optional wait for in-flight work on close; {@code null} means no wait. */
    public Duration closeGrace() {
        return closeGrace;
    }

    public Set<String> environmentBlocklist() {
        return environmentBlocklist;
    }

    /** Optional wait for a worker slot; {@code null} waits indefinitely. */
    public Duration queueTimeout() {
        return queueTimeout;
    }

    /** Whether status logs are emitted through {@link System.Logger}. */
    public boolean logging() {
        return logging;
    }

    public static final class Builder {
        private Path python;
        private Duration startupTimeout = Duration.ofSeconds(60);
        private final Set<String> environmentBlocklist = new LinkedHashSet<>(DEFAULT_ENVIRONMENT_BLOCKLIST);
        private Duration queueTimeout;
        private Duration closeGrace;
        private boolean logging;
        private PyQgisProfile profile;

        private Builder() {
        }

        public Builder python(Path python) {
            this.python = python;
            return this;
        }

        public Builder startupTimeout(Duration startupTimeout) {
            this.startupTimeout = startupTimeout;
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

        /** Uses a complete {@link PyQgisProfile} as this runtime's configuration. */
        public Builder profile(PyQgisProfile profile) {
            if (profile == null) {
                throw new IllegalArgumentException("profile must not be null");
            }
            this.profile = profile;
            return this;
        }

        /** Enables runtime status logs; disabled by default. */
        public Builder logging(boolean logging) {
            this.logging = logging;
            return this;
        }

        public PyQgisRuntimeProperties build() {
            return new PyQgisRuntimeProperties(this);
        }
    }
}
