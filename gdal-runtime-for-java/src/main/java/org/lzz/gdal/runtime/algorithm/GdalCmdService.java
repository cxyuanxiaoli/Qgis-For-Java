package org.lzz.gdal.runtime.algorithm;

import org.lzz.gdal.runtime.GdalCmdResult;
import org.lzz.gdal.runtime.GdalException;
import org.lzz.gdal.runtime.GdalRuntime;
import org.lzz.gdal.runtime.algorithm.catalog.GdalCmdCatalog;
import org.lzz.gdal.runtime.algorithm.catalog.GdalOptionDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterDescriptor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Typed command catalog; validates and encodes parameters before delegating to {@link GdalRuntime#run}. */
public final class GdalCmdService implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern VERSION = Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)?)");

    private final GdalRuntime runtime;
    private final String version;
    private final GdalCmdCatalog catalog;
    private final ConcurrentHashMap<String, List<GdalOptionDescriptor>> optionCache = new ConcurrentHashMap<>();

    public GdalCmdService(GdalRuntime runtime) {
        this(runtime, null);
    }

    /**
     * Uses {@code catalog} as the command catalog; {@code null} falls back to the built-in catalog. When the
     * catalog carries a version it becomes {@link #version()} without probing the local installation.
     */
    public GdalCmdService(GdalRuntime runtime, GdalCmdCatalog catalog) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        String catalogVersion = catalog == null ? "" : catalog.gdalVersion();
        String detected = catalogVersion.isBlank() ? detectVersion(runtime) : "";
        this.version = catalogVersion.isBlank() ? detected : catalogVersion;
        this.catalog = catalog == null ? GdalCmdCatalog.load(detected) : catalog;
    }

    /** GDAL version: the catalog version when known, otherwise the detected version (may be empty). */
    public String version() {
        return version;
    }

    /** Command catalog snapshot (built-in filtered by version unless one was injected). */
    public GdalCmdCatalog catalog() {
        return catalog;
    }

    /** Validates and encodes parameters, then runs the command. */
    public GdalCmdResult execute(String commandId, Map<String, Object> parameters) {
        GdalCmdDescriptor descriptor = requireDescriptor(commandId);
        List<String> arguments = new ArrayList<>(descriptor.toolPrefix());
        arguments.addAll(GdalCmdEncoder.encode(descriptor, parameters));
        return runtime.run(descriptor.tool(), arguments);
    }

    /** Lists options supported by the local GDAL ({@code --json-usage} when available, else the declaration). */
    public List<GdalOptionDescriptor> describeOptions(String commandId) {
        requireDescriptor(commandId);
        return optionCache.computeIfAbsent(commandId, this::loadOptions);
    }

    /** No-op; the runtime is owned by the caller. */
    @Override
    public void close() {
    }

    private GdalCmdDescriptor requireDescriptor(String commandId) {
        return catalog.find(commandId).orElseThrow(() ->
                new GdalException("CMD_NOT_FOUND: unknown GDAL command '" + commandId
                        + "'; available commands=" + catalog.list().stream()
                        .map(GdalCmdDescriptor::id).toList()));
    }

    private List<GdalOptionDescriptor> loadOptions(String commandId) {
        GdalCmdDescriptor descriptor = requireDescriptor(commandId);
        List<String> args = new ArrayList<>(descriptor.toolPrefix());
        args.add("--json-usage");
        try {
            GdalCmdResult result = runtime.run(descriptor.tool(), args);
            if (result.success()) {
                List<GdalOptionDescriptor> parsed = parseJsonUsage(result.stdout());
                if (!parsed.isEmpty()) {
                    return parsed;
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to the declared options.
        }
        return declaredOptions(descriptor);
    }

    private static List<GdalOptionDescriptor> declaredOptions(GdalCmdDescriptor descriptor) {
        List<GdalOptionDescriptor> result = new ArrayList<>();
        for (GdalParameterDescriptor parameter : descriptor.parameters()) {
            result.add(new GdalOptionDescriptor(
                    parameter.name(),
                    parameter.type().name(),
                    parameter.description(),
                    parameter.required(),
                    parameter.metavar(),
                    null,
                    GdalCmdDescriptor.Source.DECLARED));
        }
        return List.copyOf(result);
    }

    private static List<GdalOptionDescriptor> parseJsonUsage(String stdout) {
        if (stdout == null || stdout.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = MAPPER.readTree(stdout);
            List<GdalOptionDescriptor> result = new ArrayList<>();
            appendArguments(result, root.get("input_arguments"));
            appendArguments(result, root.get("input_output_arguments"));
            appendArguments(result, root.get("output_arguments"));
            return List.copyOf(result);
        } catch (Exception e) {
            return List.of();
        }
    }

    private static void appendArguments(List<GdalOptionDescriptor> target, JsonNode array) {
        if (array == null || !array.isArray()) {
            return;
        }
        for (JsonNode node : array) {
            target.add(new GdalOptionDescriptor(
                    text(node, "name"),
                    text(node, "type"),
                    text(node, "description"),
                    node.path("required").asBoolean(false),
                    text(node, "metavar"),
                    text(node, "category"),
                    GdalCmdDescriptor.Source.JSON_USAGE));
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String detectVersion(GdalRuntime runtime) {
        try {
            GdalCmdResult result = runtime.run("gdalinfo", List.of("--version"));
            if (result.success()) {
                Matcher matcher = VERSION.matcher(result.stdout());
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        } catch (RuntimeException ignored) {
            // Version is optional.
        }
        return "";
    }
}
