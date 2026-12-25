package org.lzz.gdal.runtime;



import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Runs GDAL command line tools directly as short-lived processes; failures and timeouts are returned in
 * {@link GdalCmdResult}. */
public final class GdalRuntime implements AutoCloseable {

    private final GdalLaunch launch;
    private final GdalPool pool;
    private final RuntimeLog log;
    private volatile boolean closed;

    public GdalRuntime() {
        this(null);
    }

    public GdalRuntime(GdalRuntimeProperties properties) {
        GdalRuntimeProperties effective = properties == null ? GdalRuntimeProperties.defaults() : properties;
        this.launch = GdalEnvironment.resolve(effective);
        this.log = new RuntimeLog(effective.logging(), effective.id());
        this.pool = new GdalPool(effective.poolSize(), effective.timeout(), launch, new ProcessRunner(),
                effective.queueTimeout(), effective.environmentBlocklist(), effective.closeGrace(), log);
        log.info("event=init bin=" + launch.binDirectory() + " tools=" + launch.tools().size()
                + " poolSize=" + effective.poolSize() + " timeoutMs=" + effective.timeout().toMillis());
    }

    /** Directory containing the GDAL tools. */
    public Path binaryDirectory() {
        return launch.binDirectory();
    }

    /** GDAL tools found in the bin directory, sorted by name. */
    public List<String> listTools() {
        return launch.tools();
    }

    /** Runs a GDAL/OGR tool with verbatim arguments. */
    public GdalCmdResult run(String tool, List<String> arguments) {
        if (closed) {
            throw new GdalException("RUNTIME_CLOSED: runtime has been closed");
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        GdalTools.Resolved resolved = GdalTools.resolve(launch.binDirectory(), tool, windows);

        List<String> command = new ArrayList<>();
        command.add(resolved.executable().toString());
        if (arguments != null) {
            for (String argument : arguments) {
                if (argument == null) {
                    throw new GdalException("PARAM_INVALID: GDAL arguments must not contain null");
                }
                command.add(argument);
            }
        }

        ProcessOutcome outcome = pool.run(command);
        log.info("event=command tool=" + resolved.name() + " durationMs=" + outcome.durationMs()
                + " exit=" + outcome.exitCode() + " timedOut=" + outcome.timedOut());
        return new GdalCmdResult(
                resolved.name(),
                outcome.exitCode(),
                outcome.stdout(),
                outcome.stderr(),
                outcome.timedOut(),
                outcome.durationMs());
    }

    /** Varargs overload of {@link #run(String, List)}. */
    public GdalCmdResult run(String tool, String... arguments) {
        return run(tool, arguments == null ? List.of() : java.util.Arrays.asList(arguments));
    }

    @Override
    public void close() {
        closed = true;
        log.info("event=close");
        pool.close();
    }
}
