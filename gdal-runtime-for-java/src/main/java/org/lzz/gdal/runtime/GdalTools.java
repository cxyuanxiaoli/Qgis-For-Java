package org.lzz.gdal.runtime;



import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Resolves tools in the bin directory; only {@code gdal*}, {@code ogr*} and {@code nearblack} are allowed. */
final class GdalTools {

    private static final Pattern TOOL_NAME = Pattern.compile("^(gdal|ogr)[a-z0-9_]*$|^nearblack$");

    private GdalTools() {
    }

    record Resolved(String name, Path executable) {
    }

    static List<String> list(Path binDirectory, boolean windows) {
        if (binDirectory == null || !Files.isDirectory(binDirectory)) {
            return List.of();
        }
        Set<String> names = new TreeSet<>();
        try (Stream<Path> entries = Files.list(binDirectory)) {
            entries.forEach(path -> {
                if (!Files.isRegularFile(path)) {
                    return;
                }
                if (!windows && !Files.isExecutable(path)) {
                    return;
                }
                String name = toolName(path.getFileName().toString(), windows);
                if (name != null && TOOL_NAME.matcher(name).matches()) {
                    names.add(name);
                }
            });
        } catch (IOException ignored) {
            return List.of();
        }
        return List.copyOf(names);
    }

    static Resolved resolve(Path binDirectory, String tool, boolean windows) {
        String trimmed = tool == null ? "" : tool.trim();
        if (trimmed.isEmpty()) {
            throw new GdalException("PARAM_INVALID: GDAL tool must not be blank");
        }
        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..")) {
            throw new GdalException("PARAM_INVALID: invalid GDAL tool name: " + tool);
        }
        String base = toolName(trimmed, windows);
        if (base == null || !TOOL_NAME.matcher(base).matches()) {
            throw new GdalException("PARAM_INVALID: unsupported GDAL tool name: " + tool);
        }

        List<String> candidates = new ArrayList<>();
        candidates.add(trimmed);
        if (windows) {
            candidates.add(base + ".exe");
            candidates.add(base + ".bat");
            candidates.add(base + ".cmd");
        } else {
            candidates.add(base);
        }

        Set<Path> checked = new LinkedHashSet<>();
        for (String candidate : candidates) {
            if (candidate.isBlank()) {
                continue;
            }
            Path path = binDirectory.resolve(candidate).normalize();
            if (!checked.add(path)) {
                continue;
            }
            if (Files.isRegularFile(path) && (windows || Files.isExecutable(path))) {
                return new Resolved(base, path);
            }
        }

        throw new GdalException("TOOL_NOT_FOUND: GDAL tool '" + base + "' not found in " + binDirectory
                + "; available=" + list(binDirectory, windows));
    }

    private static String toolName(String fileName, boolean windows) {
        String name = fileName;
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".exe")) {
            name = name.substring(0, name.length() - 4);
        } else if (windows && lower.endsWith(".bat")) {
            name = name.substring(0, name.length() - 4);
        } else if (windows && lower.endsWith(".cmd")) {
            name = name.substring(0, name.length() - 4);
        }
        return name;
    }
}
