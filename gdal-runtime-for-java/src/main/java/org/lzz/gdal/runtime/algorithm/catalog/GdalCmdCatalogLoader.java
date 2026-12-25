package org.lzz.gdal.runtime.algorithm.catalog;

import org.lzz.gdal.runtime.algorithm.GdalCmdDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalOutputDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalOutputType;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Loads built-in command declarations from the classpath resource. */
final class GdalCmdCatalogLoader {

    private static final String RESOURCE = "org/lzz/gdal/runtime/catalog/gdal_commands.json";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final GdalParameterDescriptor EXTRA_ARGS = new GdalParameterDescriptor(
            "extra_args", GdalParameterType.RAW_ARGS, null, false, false, null, List.of(), null,
            "Additional raw GDAL arguments appended verbatim at the end of the command", 1);

    private GdalCmdCatalogLoader() {
    }

    static GdalCmdCatalog load(String gdalVersion) {
        List<GdalCmdDescriptor> all = readDeclarations();
        String version = gdalVersion == null ? "" : gdalVersion.trim();
        if (version.isEmpty()) {
            return GdalCmdCatalog.of(all, version);
        }
        List<GdalCmdDescriptor> compatible = new ArrayList<>();
        for (GdalCmdDescriptor descriptor : all) {
            if (descriptor.minGdalVersion() == null || versionAtLeast(version, descriptor.minGdalVersion())) {
                compatible.add(descriptor);
            }
        }
        return GdalCmdCatalog.of(compatible, version);
    }

    static boolean versionAtLeast(String actual, String minimum) {
        int[] a = parseVersion(actual);
        int[] m = parseVersion(minimum);
        for (int i = 0; i < Math.max(a.length, m.length); i++) {
            int left = i < a.length ? a[i] : 0;
            int right = i < m.length ? m[i] : 0;
            if (left != right) {
                return left > right;
            }
        }
        return true;
    }

    private static int[] parseVersion(String version) {
        String core = version;
        int dash = core.indexOf('-');
        if (dash >= 0) {
            core = core.substring(0, dash);
        }
        String[] parts = core.split("\\.");
        int[] values = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            int end = 0;
            while (end < part.length() && Character.isDigit(part.charAt(end))) {
                end++;
            }
            values[i] = end == 0 ? 0 : Integer.parseInt(part.substring(0, end));
        }
        return values;
    }

    private static List<GdalCmdDescriptor> readDeclarations() {
        try (InputStream input = GdalCmdCatalogLoader.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("missing built-in GDAL command catalog resource: " + RESOURCE);
            }
            JsonNode root = MAPPER.readTree(input);
            JsonNode commands = root.get("commands");
            if (commands == null || !commands.isArray()) {
                throw new IllegalStateException("malformed GDAL command catalog resource: " + RESOURCE);
            }
            List<GdalCmdDescriptor> result = new ArrayList<>();
            for (JsonNode node : commands) {
                result.add(parseCommand(node));
            }
            return List.copyOf(result);
        } catch (IOException e) {
            throw new IllegalStateException("could not read GDAL command catalog resource: " + RESOURCE, e);
        }
    }

    private static GdalCmdDescriptor parseCommand(JsonNode node) {
        List<GdalParameterDescriptor> parameters = new ArrayList<>();
        JsonNode params = node.get("parameters");
        if (params != null) {
            for (JsonNode param : params) {
                parameters.add(parseParameter(param));
            }
        }
        boolean hasExtra = parameters.stream().anyMatch(p -> p.type() == GdalParameterType.RAW_ARGS);
        if (!hasExtra) {
            parameters.add(EXTRA_ARGS);
        }
        List<GdalOutputDescriptor> outputs = new ArrayList<>();
        JsonNode outs = node.get("outputs");
        if (outs != null) {
            for (JsonNode out : outs) {
                outputs.add(new GdalOutputDescriptor(
                        text(out, "name"),
                        GdalOutputType.valueOf(text(out, "type")),
                        text(out, "description")));
            }
        }
        return new GdalCmdDescriptor(
                text(node, "id"),
                text(node, "group"),
                text(node, "name"),
                text(node, "description"),
                text(node, "tool"),
                textList(node.get("toolPrefix")),
                parameters,
                outputs,
                GdalCmdDescriptor.Source.DECLARED,
                text(node, "url"),
                text(node, "minGdalVersion"));
    }

    private static GdalParameterDescriptor parseParameter(JsonNode node) {
        return new GdalParameterDescriptor(
                text(node, "name"),
                GdalParameterType.valueOf(text(node, "type")),
                text(node, "cliFlag"),
                bool(node, "required"),
                bool(node, "repeated"),
                text(node, "defaultValue"),
                textList(node.get("choices")),
                text(node, "metavar"),
                text(node, "description"),
                node.hasNonNull("arity") ? node.get("arity").asInt(1) : 1);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static boolean bool(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.asBoolean(false);
    }

    private static List<String> textList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            values.add(item.asText());
        }
        return List.copyOf(values);
    }
}
