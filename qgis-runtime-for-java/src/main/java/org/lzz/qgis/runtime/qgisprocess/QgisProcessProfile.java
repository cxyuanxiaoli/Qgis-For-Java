package org.lzz.qgis.runtime.qgisprocess;

import org.lzz.qgis.runtime.api.RuntimeProfile;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Immutable launch shape and resource limits for one qgis_process pool. */
public final class QgisProcessProfile implements RuntimeProfile {

    public enum PluginsMode {
        /** Load enabled plugins as QGIS does by default. */
        ALL,
        /** Start qgis_process with --skip-loading-plugins. */
        NONE
    }

    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9-]{0,31}");

    private final String id;
    private final String description;
    private final List<String> args;
    private final PluginsMode plugins;
    private final boolean python;
    private final int poolSize;
    private final Duration timeout;

    private QgisProcessProfile(Builder builder) {
        this.id = builder.id;
        this.description = builder.description;
        this.args = List.copyOf(builder.args);
        this.plugins = builder.plugins;
        this.python = builder.python;
        this.poolSize = builder.poolSize;
        this.timeout = builder.timeout;
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    /** Preset: Python and plugins enabled. */
    public static Builder fullBuilder() {
        return builder("full")
                .description("All capabilities: Python enabled and plugins loaded")
                .python(true)
                .plugins(PluginsMode.ALL)
                .poolSize(2)
                .timeout(Duration.ofSeconds(120));
    }

    /** Preset: Python disabled ({@code --no-python}). */
    public static Builder noPythonBuilder() {
        return builder("no-python")
                .description("Python disabled; Python-based plugins cannot load")
                .python(false)
                .plugins(PluginsMode.ALL)
                .poolSize(4)
                .timeout(Duration.ofSeconds(60));
    }

    /** Preset: plugin loading skipped ({@code --skip-loading-plugins}). */
    public static Builder skipPluginsBuilder() {
        return builder("skip-plugins")
                .description("Plugin loading skipped; Python remains enabled")
                .python(true)
                .plugins(PluginsMode.NONE)
                .poolSize(4)
                .timeout(Duration.ofSeconds(60));
    }

    /** Preset: Python disabled and plugin loading skipped. */
    public static Builder nativeFastBuilder() {
        return builder("native-fast")
                .description("Pure C++: Python disabled and plugin loading skipped")
                .python(false)
                .plugins(PluginsMode.NONE)
                .poolSize(6)
                .timeout(Duration.ofSeconds(30));
    }

    public String id() {
        return id;
    }

    public String description() {
        return description;
    }

    public List<String> args() {
        return args;
    }

    public PluginsMode plugins() {
        return plugins;
    }

    /** Whether Python is enabled; false appends {@code --no-python} unless already in {@link #args()}. */
    public boolean python() {
        return python;
    }

    public int poolSize() {
        return poolSize;
    }

    public Duration timeout() {
        return timeout;
    }

    @Override
    public String toString() {
        return "QgisProcessProfile{id='" + id + "', poolSize=" + poolSize + ", timeout=" + timeout + "}";
    }

    public static final class Builder {
        private final String id;
        private String description = "";
        private final List<String> args = new ArrayList<>();
        private PluginsMode plugins = PluginsMode.ALL;
        private boolean python = true;
        private int poolSize = 2;
        private Duration timeout = Duration.ofSeconds(120);

        private Builder(String id) {
            this.id = id;
        }

        public Builder description(String description) {
            this.description = description == null ? "" : description;
            return this;
        }

        public Builder args(String... args) {
            this.args.clear();
            if (args != null) {
                for (String arg : args) {
                    this.args.add(arg);
                }
            }
            return this;
        }

        public Builder args(List<String> args) {
            this.args.clear();
            if (args != null) {
                this.args.addAll(args);
            }
            return this;
        }

        public Builder plugins(PluginsMode plugins) {
            this.plugins = plugins == null ? PluginsMode.ALL : plugins;
            return this;
        }

        /** Enables or disables Python support. */
        public Builder python(boolean python) {
            this.python = python;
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

        public QgisProcessProfile build() {
            if (id == null || !ID_PATTERN.matcher(id).matches()) {
                throw new IllegalArgumentException(
                        "engine profile id must match " + ID_PATTERN.pattern() + ", got: " + id);
            }
            for (String arg : args) {
                if (arg == null || arg.isBlank()) {
                    throw new IllegalArgumentException("profile '" + id + "' args must not contain null or blank values");
                }
            }
            if (poolSize < 1) {
                throw new IllegalArgumentException("profile '" + id + "' poolSize must be >= 1, got: " + poolSize);
            }
            if (timeout == null || timeout.isZero() || timeout.isNegative()) {
                throw new IllegalArgumentException("profile '" + id + "' timeout must be positive");
            }
            if (timeout.toMillis() < 1) {
                throw new IllegalArgumentException("profile '" + id + "' timeout must be at least 1 ms");
            }
            return new QgisProcessProfile(this);
        }
    }
}
