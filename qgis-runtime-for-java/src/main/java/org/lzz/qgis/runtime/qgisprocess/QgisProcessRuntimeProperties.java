package org.lzz.qgis.runtime.qgisprocess;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

/** Configuration for one qgis_process runtime instance. */
public final class QgisProcessRuntimeProperties {

    /** Default environment blocklist; a {@code *} suffix matches case-insensitive prefixes. */
    public static final Set<String> DEFAULT_ENVIRONMENT_BLOCKLIST = Set.of(
            "*_PASSWORD", "*_PASSWD", "*_SECRET", "*_TOKEN", "*_API_KEY", "*_APIKEY",
            "PGPASSWORD", "MYSQL_PWD", "AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN",
            "AZURE_CLIENT_SECRET", "GOOGLE_APPLICATION_CREDENTIALS", "GITHUB_TOKEN", "GH_TOKEN", "NPM_TOKEN");

    private final Path qgisProcess;
    private final boolean autoFallback;
    private final QgisProcessProfile profile;
    private final Set<String> environmentBlocklist;
    private final Duration queueTimeout;
    private final Duration closeGrace;
    private final boolean logging;

    private QgisProcessRuntimeProperties(Builder builder) {
        this.qgisProcess = builder.qgisProcess;
        this.autoFallback = builder.autoFallback;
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
        this.profile = builder.profile != null
                ? builder.profile
                : QgisProcessProfile.builder("default").build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static QgisProcessRuntimeProperties defaults() {
        return builder().build();
    }

    public Path qgisProcess() {
        return qgisProcess;
    }

    /** Whether an invalid explicit path falls back to automatic discovery (default {@code true}). */
    public boolean autoFallback() {
        return autoFallback;
    }

    /** The single profile represented by this runtime instance. */
    public QgisProcessProfile profile() {
        return profile;
    }

    /** Optional wait for in-flight work on close; {@code null} means no wait. */
    public Duration closeGrace() {
        return closeGrace;
    }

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
        private Path qgisProcess;
        private boolean autoFallback = true;
        private final Set<String> environmentBlocklist = new LinkedHashSet<>(DEFAULT_ENVIRONMENT_BLOCKLIST);
        private Duration queueTimeout;
        private Duration closeGrace;
        private boolean logging;
        private QgisProcessProfile profile;

        private Builder() {
        }

        public Builder qgisProcess(Path qgisProcess) {
            this.qgisProcess = qgisProcess;
            return this;
        }

        public Builder autoFallback(boolean autoFallback) {
            this.autoFallback = autoFallback;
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

        /** Uses a complete {@link QgisProcessProfile} as this runtime's configuration. */
        public Builder profile(QgisProcessProfile profile) {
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

        public QgisProcessRuntimeProperties build() {
            return new QgisProcessRuntimeProperties(this);
        }
    }
}
