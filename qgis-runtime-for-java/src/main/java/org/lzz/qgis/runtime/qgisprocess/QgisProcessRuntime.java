package org.lzz.qgis.runtime.qgisprocess;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawEnvironmentVersions;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawOutput;
import org.lzz.qgis.runtime.raw.RawParameter;
import org.lzz.qgis.runtime.raw.RawPluginEntry;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.lzz.qgis.runtime.api.ExecutionException;
import org.lzz.qgis.runtime.api.PluginManagementRuntime;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** qgis_process backend: parses its JSON protocol and runs one short-lived process per request. */
public final class QgisProcessRuntime implements PluginManagementRuntime {

    private static final Pattern ALGORITHM_ID = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.:-]{0,255}");
    private static final Pattern PLUGIN_ID = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}");

    private final QgisProcessProfile profile;
    private final QgisProcessPool pool;
    private final RuntimeLog log;
    private final ObjectMapper mapper = new ObjectMapper();
    private volatile boolean closed;

    public QgisProcessRuntime(QgisProcessRuntimeProperties properties) {
        QgisProcessRuntimeProperties effective = properties == null ? QgisProcessRuntimeProperties.defaults() : properties;
        QgisProcessLaunch launchContext = QgisProcessEnvironment.discover(
                effective.qgisProcess(), effective.autoFallback());
        this.profile = effective.profile();
        this.log = new RuntimeLog(effective.logging(), profile.id());
        this.pool = new QgisProcessPool(profile, launchContext, new ProcessRunner(),
                effective.queueTimeout(), effective.environmentBlocklist(), effective.closeGrace(), log);
        log.info("event=init executable=" + launchContext.executable()
                + " envKeys=" + launchContext.environment().keySet()
                + " poolSize=" + profile.poolSize() + " timeoutMs=" + profile.timeout().toMillis());
    }

    @Override
    public QgisProcessProfile profile() {
        return profile;
    }

    @Override
    public List<RawProviderEntry> listProviders() {
        ProcessOutcome outcome = pool.run(List.of("list", "--json"), null);
        requireSuccess(outcome, "list providers");
        return parseProviderList(outcome.stdout(), "list providers");
    }

    @Override
    public List<RawAlgorithmEntry> listAlgorithms() {
        return listAlgorithms(Set.of());
    }

    /** Lists algorithms excluding the given provider ids; excluded providers are skipped during streaming parse. */
    @Override
    public List<RawAlgorithmEntry> listAlgorithms(Set<String> excludedProviders) {
        requireOpen();
        Set<String> excluded = normalizeExcludedProviders(excludedProviders);
        ProcessOutcome outcome = pool.run(List.of("list", "--json"), null);
        requireSuccess(outcome, "list algorithms");
        return parseAlgorithmList(outcome.stdout(), excluded, "list algorithms");
    }

    @Override
    public RawAlgorithmHelp getAlgorithmHelp(String algorithmId) {
        requireAlgorithmId(algorithmId);
        ProcessOutcome outcome = pool.run(List.of("help", algorithmId, "--json"), null);
        requireSuccess(outcome, "help " + algorithmId);
        JsonNode root = parseJson(outcome.stdout(), "help " + algorithmId);
        JsonNode details = root.path("algorithm_details");

        List<RawParameter> parameters = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> paramFields = root.path("parameters").fields();
        while (paramFields.hasNext()) {
            Map.Entry<String, JsonNode> entry = paramFields.next();
            JsonNode node = entry.getValue();
            JsonNode typeNode = node.path("type");
            String type = typeNode.path("id").asText("");
            JsonNode rawDefinitionNode = node.path("raw_definition");
            if (type.isBlank()) {
                type = rawDefinitionNode.path("parameter_type").asText("unknown");
            }
            Object defaultValue = node.path("default_value").isNull() || node.path("default_value").isMissingNode()
                    ? null
                    : mapper.convertValue(node.path("default_value"), Object.class);
            parameters.add(new RawParameter(
                    entry.getKey(),
                    type,
                    node.path("description").asText(""),
                    !node.path("optional").asBoolean(true),
                    defaultValue,
                    enumValues(node),
                    node.path("is_advanced").asBoolean(false),
                    node.path("is_destination").asBoolean(false),
                    stringValues(typeNode.path("acceptable_values")),
                    objectValue(typeNode.path("metadata")),
                    objectValue(rawDefinitionNode),
                    typeNode.path("name").asText(""),
                    typeNode.path("description").asText("")));
        }

        List<RawOutput> outputs = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> outputFields = root.path("outputs").fields();
        while (outputFields.hasNext()) {
            Map.Entry<String, JsonNode> entry = outputFields.next();
            JsonNode node = entry.getValue();
            outputs.add(new RawOutput(entry.getKey(), node.path("description").asText(""), node.path("type").asText("")));
        }

        String helpId = details.path("id").asText(algorithmId);
        return new RawAlgorithmHelp(
                helpId,
                details.path("name").asText(algorithmId),
                details.path("group").asText(""),
                details.path("short_description").asText(""),
                parameters,
                outputs,
                stringValues(details.path("tags")),
                details.path("deprecated").asBoolean(false),
                details.path("can_cancel").asBoolean(false),
                details.path("has_known_issues").asBoolean(false),
                textOrNull(details.path("help_url")),
                details.path("requires_matching_crs").asBoolean(false),
                stringValues(details.path("documentation_flags")),
                parseProviderDetails(root, helpId),
                parseEnvironmentVersions(root));
    }

    @Override
    public List<RawPluginEntry> listPlugins() {
        ProcessOutcome outcome = pool.run(List.of("plugins", "--json"), null);
        requireSuccess(outcome, "list plugins");
        JsonNode root = parseJson(outcome.stdout(), "list plugins");
        List<RawPluginEntry> plugins = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> fields = root.path("plugins").fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            plugins.add(new RawPluginEntry(entry.getKey(), entry.getValue().path("loaded").asBoolean(false)));
        }
        return List.copyOf(plugins);
    }

    @Override
    public void enablePlugin(String pluginId) {
        requirePluginId(pluginId);
        ProcessOutcome outcome = pool.run(List.of("plugins", "enable", pluginId), null);
        requireSuccess(outcome, "enable plugin " + pluginId);
    }

    @Override
    public RawExecutionResult execute(String algorithmId, Map<String, Object> parameters) {
        requireAlgorithmId(algorithmId);
        requireOpen();
        String stdin;
        try {
            ObjectNode root = mapper.createObjectNode();
            root.set("inputs", mapper.valueToTree(normalizeParameters(parameters)));
            stdin = mapper.writeValueAsString(root);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new ExecutionException("PARAM_INVALID: cannot serialize parameters: " + e.getMessage(), e);
        }

        ProcessOutcome outcome = pool.run(List.of("run", algorithmId, "-", "--json"), stdin);
        if (outcome.timedOut()) {
            throw new ExecutionException("EXEC_TIMEOUT: algorithm '" + algorithmId + "' exceeded the timeout of profile '"
                    + profile.id() + "' after " + outcome.durationMs() + " ms");
        }
        if (outcome.exitCode() != 0) {
            String message = firstNonBlank(outcome.stderr(), outcome.stdout(), "qgis_process exited with code " + outcome.exitCode());
            return new RawExecutionResult(profile.id(), algorithmId, false, outcome.exitCode(), false, Map.of(),
                    outcome.stdout(), outcome.stderr(), outcome.durationMs(), message.trim());
        }

        JsonNode root = parseJson(outcome.stdout(), "run " + algorithmId);
        JsonNode results = root.path("results");
        if (!results.isObject()) {
            throw new ExecutionException("PROTOCOL_ERROR: run " + algorithmId + " returned no 'results' object");
        }
        Map<String, Object> outputs = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = results.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            outputs.put(entry.getKey(), mapper.convertValue(entry.getValue(), Object.class));
        }
        return new RawExecutionResult(profile.id(), algorithmId, true, 0, false, outputs,
                outcome.stdout(), outcome.stderr(), outcome.durationMs(), null);
    }

    @Override
    public void close() {
        closed = true;
        log.info("event=close");
        pool.close();
    }

    private void requireOpen() {
        if (closed) {
            throw new ExecutionException("RUNTIME_CLOSED: runtime has been closed");
        }
    }

    private void requireSuccess(ProcessOutcome outcome, String action) {
        if (outcome.timedOut()) {
            throw new ExecutionException("EXEC_TIMEOUT: " + action + " timed out after " + outcome.durationMs() + " ms");
        }
        if (outcome.exitCode() != 0) {
            String message = firstNonBlank(outcome.stderr(), outcome.stdout(), "exit code " + outcome.exitCode());
            throw new ExecutionException("PROCESS_FAILED: " + action + " failed with exit code "
                    + outcome.exitCode() + ": " + message.trim());
        }
    }

    private JsonNode parseJson(String stdout, String action) {
        if (stdout == null || stdout.isBlank()) {
            throw new ExecutionException("PROTOCOL_ERROR: " + action + " produced empty stdout");
        }
        try {
            JsonNode root = mapper.reader()
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(stdout);
            if (root == null || !root.isObject()) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " did not return a JSON object");
            }
            return root;
        } catch (JsonProcessingException e) {
            throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned invalid JSON: "
                    + e.getOriginalMessage() + "; stdout tail=" + tail(stdout), e);
        }
    }

    private static Set<String> normalizeExcludedProviders(Set<String> excludedProviders) {
        if (excludedProviders == null || excludedProviders.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String provider : excludedProviders) {
            if (provider == null || provider.isBlank()) {
                throw new ExecutionException("PARAM_INVALID: excludedProviders must not contain null or blank values");
            }
            normalized.add(provider);
        }
        return Collections.unmodifiableSet(normalized);
    }

    /** Streams provider metadata from {@code list --json} without materializing algorithm entries. */
    private List<RawProviderEntry> parseProviderList(String stdout, String action) {
        if (stdout == null || stdout.isBlank()) {
            throw new ExecutionException("PROTOCOL_ERROR: " + action + " produced empty stdout");
        }
        List<RawProviderEntry> providers = new ArrayList<>();
        try (JsonParser parser = mapper.getFactory().createParser(stdout)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " did not return a JSON object");
            }
            boolean providersFound = false;
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                if (parser.currentToken() != JsonToken.FIELD_NAME) {
                    throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed JSON");
                }
                String field = parser.currentName();
                JsonToken valueToken = parser.nextToken();
                if ("providers".equals(field)) {
                    if (valueToken != JsonToken.START_OBJECT) {
                        throw new ExecutionException("PROTOCOL_ERROR: " + action + " 'providers' is not a JSON object");
                    }
                    providersFound = true;
                    parseProviderEntries(parser, providers, action);
                } else {
                    parser.skipChildren();
                }
            }
            if (!providersFound) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned no 'providers' object");
            }
            if (parser.nextToken() != null) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned trailing JSON content");
            }
        } catch (JsonProcessingException e) {
            throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned invalid JSON: "
                    + e.getOriginalMessage() + "; stdout tail=" + tail(stdout), e);
        } catch (IOException e) {
            throw new ExecutionException("PROTOCOL_ERROR: " + action + " could not be parsed: " + e.getMessage(), e);
        }
        return List.copyOf(providers);
    }

    private void parseProviderEntries(JsonParser parser, List<RawProviderEntry> providers, String action)
            throws IOException {
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            if (parser.currentToken() != JsonToken.FIELD_NAME) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed providers object");
            }
            String providerId = parser.currentName();
            JsonToken valueToken = parser.nextToken();
            if (valueToken != JsonToken.START_OBJECT) {
                parser.skipChildren();
                continue;
            }
            String name = "";
            String longName = "";
            String version = null;
            boolean active = false;
            boolean canBeActivated = false;
            int algorithmCount = 0;
            String defaultRasterExtension = null;
            String defaultVectorExtension = null;
            List<String> supportedRasterExtensions = List.of();
            List<String> supportedVectorExtensions = List.of();
            List<String> supportedTableExtensions = List.of();
            boolean supportsNonFileBasedOutput = false;
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                if (parser.currentToken() != JsonToken.FIELD_NAME) {
                    throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed provider '"
                            + providerId + "'");
                }
                String field = parser.currentName();
                JsonToken token = parser.nextToken();
                switch (field) {
                    case "name" -> name = textValue(parser, token, "");
                    case "long_name" -> longName = textValue(parser, token, "");
                    case "version" -> version = token == JsonToken.VALUE_NULL ? null : textValue(parser, token, null);
                    case "is_active" -> active = booleanValue(parser, token);
                    case "can_be_activated" -> canBeActivated = booleanValue(parser, token);
                    case "default_raster_file_extension" -> defaultRasterExtension =
                            token == JsonToken.VALUE_NULL ? null : textValue(parser, token, null);
                    case "default_vector_file_extension" -> defaultVectorExtension =
                            token == JsonToken.VALUE_NULL ? null : textValue(parser, token, null);
                    case "supported_output_raster_extensions" -> {
                        if (token == JsonToken.START_ARRAY) {
                            supportedRasterExtensions = parseStringArray(parser);
                        } else {
                            parser.skipChildren();
                        }
                    }
                    case "supported_output_vector_extensions" -> {
                        if (token == JsonToken.START_ARRAY) {
                            supportedVectorExtensions = parseStringArray(parser);
                        } else {
                            parser.skipChildren();
                        }
                    }
                    case "supported_output_table_extensions" -> {
                        if (token == JsonToken.START_ARRAY) {
                            supportedTableExtensions = parseStringArray(parser);
                        } else {
                            parser.skipChildren();
                        }
                    }
                    case "supports_non_file_based_output" -> supportsNonFileBasedOutput = booleanValue(parser, token);
                    case "algorithms" -> {
                        if (token == JsonToken.START_OBJECT) {
                            algorithmCount = countObjectMembers(parser, action);
                        } else {
                            parser.skipChildren();
                        }
                    }
                    default -> parser.skipChildren();
                }
            }
            providers.add(new RawProviderEntry(providerId, name, longName, version, active, canBeActivated, algorithmCount,
                    defaultRasterExtension, defaultVectorExtension,
                    supportedRasterExtensions, supportedVectorExtensions, supportedTableExtensions,
                    supportsNonFileBasedOutput));
        }
    }

    private int countObjectMembers(JsonParser parser, String action) throws IOException {
        int count = 0;
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            if (parser.currentToken() != JsonToken.FIELD_NAME) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed algorithms object");
            }
            parser.nextToken();
            parser.skipChildren();
            count++;
        }
        return count;
    }

    /** Streams {@code list --json}, skipping excluded providers via {@link JsonParser#skipChildren()}. */
    private List<RawAlgorithmEntry> parseAlgorithmList(String stdout, Set<String> excludedProviders, String action) {
        if (stdout == null || stdout.isBlank()) {
            throw new ExecutionException("PROTOCOL_ERROR: " + action + " produced empty stdout");
        }
        List<RawAlgorithmEntry> entries = new ArrayList<>();
        try (JsonParser parser = mapper.getFactory().createParser(stdout)) {
            if (parser.nextToken() != JsonToken.START_OBJECT) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " did not return a JSON object");
            }
            boolean providersFound = false;
            while (parser.nextToken() != JsonToken.END_OBJECT) {
                if (parser.currentToken() != JsonToken.FIELD_NAME) {
                    throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed JSON");
                }
                String field = parser.currentName();
                JsonToken valueToken = parser.nextToken();
                if ("providers".equals(field)) {
                    if (valueToken != JsonToken.START_OBJECT) {
                        throw new ExecutionException("PROTOCOL_ERROR: " + action + " 'providers' is not a JSON object");
                    }
                    providersFound = true;
                    parseProviders(parser, excludedProviders, entries, action);
                } else {
                    parser.skipChildren();
                }
            }
            if (!providersFound) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned no 'providers' object");
            }
            if (parser.nextToken() != null) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned trailing JSON content");
            }
        } catch (JsonProcessingException e) {
            throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned invalid JSON: "
                    + e.getOriginalMessage() + "; stdout tail=" + tail(stdout), e);
        } catch (IOException e) {
            throw new ExecutionException("PROTOCOL_ERROR: " + action + " could not be parsed: " + e.getMessage(), e);
        }
        return List.copyOf(entries);
    }

    private void parseProviders(
            JsonParser parser, Set<String> excludedProviders, List<RawAlgorithmEntry> entries, String action)
            throws IOException {
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            if (parser.currentToken() != JsonToken.FIELD_NAME) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed providers object");
            }
            String provider = parser.currentName();
            JsonToken valueToken = parser.nextToken();
            if (excludedProviders.contains(provider)) {
                parser.skipChildren();
                continue;
            }
            if (valueToken == JsonToken.START_OBJECT) {
                parseProvider(parser, provider, entries, action);
            } else {
                parser.skipChildren();
            }
        }
    }

    private void parseProvider(JsonParser parser, String provider, List<RawAlgorithmEntry> entries, String action)
            throws IOException {
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            if (parser.currentToken() != JsonToken.FIELD_NAME) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed provider '" + provider + "'");
            }
            String field = parser.currentName();
            JsonToken valueToken = parser.nextToken();
            if ("algorithms".equals(field) && valueToken == JsonToken.START_OBJECT) {
                parseAlgorithms(parser, provider, entries, action);
            } else {
                parser.skipChildren();
            }
        }
    }

    private void parseAlgorithms(JsonParser parser, String provider, List<RawAlgorithmEntry> entries, String action)
            throws IOException {
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            if (parser.currentToken() != JsonToken.FIELD_NAME) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed algorithms object");
            }
            String algorithmId = parser.currentName();
            JsonToken valueToken = parser.nextToken();
            if (valueToken != JsonToken.START_OBJECT) {
                parser.skipChildren();
                continue;
            }
            entries.add(parseAlgorithm(parser, algorithmId, provider, action));
        }
    }

    private RawAlgorithmEntry parseAlgorithm(JsonParser parser, String algorithmId, String provider, String action)
            throws IOException {
        String name = "";
        String group = "";
        String description = "";
        List<String> tags = List.of();
        boolean deprecated = false;
        boolean canCancel = false;
        boolean hasKnownIssues = false;
        String helpUrl = null;
        boolean requiresMatchingCrs = false;
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            if (parser.currentToken() != JsonToken.FIELD_NAME) {
                throw new ExecutionException("PROTOCOL_ERROR: " + action + " returned malformed algorithm '"
                        + algorithmId + "'");
            }
            String field = parser.currentName();
            JsonToken token = parser.nextToken();
            switch (field) {
                case "name" -> name = textValue(parser, token, "");
                case "group" -> group = textValue(parser, token, "");
                case "short_description" -> description = textValue(parser, token, "");
                case "tags" -> {
                    if (token == JsonToken.START_ARRAY) {
                        tags = parseStringArray(parser);
                    } else {
                        parser.skipChildren();
                    }
                }
                case "deprecated" -> deprecated = booleanValue(parser, token);
                case "can_cancel" -> canCancel = booleanValue(parser, token);
                case "has_known_issues" -> hasKnownIssues = booleanValue(parser, token);
                case "help_url" -> helpUrl = token == JsonToken.VALUE_NULL ? null : textValue(parser, token, null);
                case "requires_matching_crs" -> requiresMatchingCrs = booleanValue(parser, token);
                default -> parser.skipChildren();
            }
        }
        return new RawAlgorithmEntry(algorithmId, provider, name, group, description, tags, deprecated,
                canCancel, hasKnownIssues, helpUrl, requiresMatchingCrs);
    }

    private static String textValue(JsonParser parser, JsonToken token, String fallback) throws IOException {
        if (token == JsonToken.VALUE_STRING || token == JsonToken.VALUE_NUMBER_INT
                || token == JsonToken.VALUE_NUMBER_FLOAT || token == JsonToken.VALUE_TRUE
                || token == JsonToken.VALUE_FALSE) {
            return parser.getText();
        }
        if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
            parser.skipChildren();
        }
        return fallback;
    }

    private static boolean booleanValue(JsonParser parser, JsonToken token) throws IOException {
        if (token == JsonToken.VALUE_TRUE) {
            return true;
        }
        if (token == JsonToken.VALUE_FALSE) {
            return false;
        }
        if (token == JsonToken.VALUE_STRING) {
            return Boolean.parseBoolean(parser.getText());
        }
        parser.skipChildren();
        return false;
    }

    private static List<String> parseStringArray(JsonParser parser) throws IOException {
        List<String> values = new ArrayList<>();
        while (parser.nextToken() != JsonToken.END_ARRAY) {
            JsonToken token = parser.currentToken();
            if (token == JsonToken.VALUE_STRING || token == JsonToken.VALUE_NUMBER_INT
                    || token == JsonToken.VALUE_NUMBER_FLOAT || token == JsonToken.VALUE_TRUE
                    || token == JsonToken.VALUE_FALSE) {
                values.add(parser.getText());
            } else if (token == JsonToken.START_OBJECT || token == JsonToken.START_ARRAY) {
                parser.skipChildren();
            }
        }
        return values;
    }

    private List<String> stringValues(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                values.add(item.asText(""));
            }
        } else if (node.isObject()) {
            Iterator<JsonNode> elements = node.elements();
            while (elements.hasNext()) {
                values.add(elements.next().asText(""));
            }
        } else if (node.isTextual()) {
            values.add(node.asText());
        }
        return values;
    }

    private Map<String, Object> objectValue(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull() || !node.isObject()) {
            return Map.of();
        }
        Map<String, Object> converted = mapper.convertValue(node, Map.class);
        return converted == null ? Map.of() : converted;
    }

    private List<String> enumValues(JsonNode parameter) {
        List<String> values = new ArrayList<>();
        JsonNode available = parameter.path("available_options");
        if (available.isObject()) {
            available.fields().forEachRemaining(entry -> values.add(entry.getValue().asText()));
        } else if (available.isArray()) {
            available.forEach(node -> values.add(node.asText()));
        } else {
            JsonNode options = parameter.path("raw_definition").path("options");
            if (options.isArray()) {
                options.forEach(node -> values.add(node.asText()));
            }
        }
        return values;
    }

    private RawProviderEntry parseProviderDetails(JsonNode root, String algorithmId) {
        String providerId = algorithmId.indexOf(':') > 0 ? algorithmId.substring(0, algorithmId.indexOf(':')) : "";
        JsonNode provider = root.path("provider_details");
        if (!provider.isObject()) {
            return new RawProviderEntry(providerId, "", "", null, true, false, 0,
                    null, null, List.of(), List.of(), List.of(), false);
        }
        return new RawProviderEntry(
                providerId,
                provider.path("name").asText(""),
                provider.path("long_name").asText(""),
                textOrNull(provider.path("version")),
                provider.path("is_active").asBoolean(true),
                provider.path("can_be_activated").asBoolean(false),
                0,
                textOrNull(provider.path("default_raster_file_extension")),
                textOrNull(provider.path("default_vector_file_extension")),
                stringValues(provider.path("supported_output_raster_extensions")),
                stringValues(provider.path("supported_output_vector_extensions")),
                stringValues(provider.path("supported_output_table_extensions")),
                provider.path("supports_non_file_based_output").asBoolean(false));
    }

    private static RawEnvironmentVersions parseEnvironmentVersions(JsonNode root) {
        return new RawEnvironmentVersions(
                textOrNull(root.path("qgis_version")),
                textOrNull(root.path("qgis_code_revision")),
                textOrNull(root.path("qt_version")),
                textOrNull(root.path("python_version")),
                textOrNull(root.path("gdal_version")),
                textOrNull(root.path("geos_version")),
                normalizeProjVersion(textOrNull(root.path("proj_version"))));
    }

    private static String normalizeProjVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Matcher matcher = Pattern.compile("\\d+(?:\\.\\d+)+").matcher(raw);
        return matcher.find() ? matcher.group() : raw.trim();
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String value = node.asText("");
        return value.isBlank() ? null : value;
    }

    private static List<String> stringList(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array.isArray()) {
            array.forEach(node -> values.add(node.asText()));
        }
        return values;
    }

    private static Map<String, Object> normalizeParameters(Map<String, Object> parameters) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        if (parameters == null) {
            return normalized;
        }
        for (Map.Entry<String, Object> entry : parameters.entrySet()) {
            Object value = entry.getValue();
            normalized.put(entry.getKey(), value instanceof Path path ? path.toString() : value);
        }
        return normalized;
    }

    private static String firstNonBlank(String first, String second, String fallback) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        if (second != null && !second.isBlank()) {
            return second;
        }
        return fallback;
    }

    private static String tail(String text) {
        String trimmed = text == null ? "" : text.trim();
        return trimmed.length() <= 400 ? trimmed : trimmed.substring(trimmed.length() - 400);
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new ExecutionException("PARAM_INVALID: " + name + " must not be blank");
        }
        Objects.requireNonNull(value);
    }

    private static void requireAlgorithmId(String algorithmId) {
        if (algorithmId == null || !ALGORITHM_ID.matcher(algorithmId).matches()) {
            throw new ExecutionException("PARAM_INVALID: invalid algorithmId: " + algorithmId);
        }
    }

    private static void requirePluginId(String pluginId) {
        if (pluginId == null || !PLUGIN_ID.matcher(pluginId).matches()) {
            throw new ExecutionException("PARAM_INVALID: invalid pluginId: " + pluginId);
        }
    }
}
