package org.lzz.gdal.runtime;



import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Resolves the GDAL bin directory and derives GDAL/PROJ environment variables. */
final class GdalEnvironment {

    static final String ENV_VAR = "GDAL_BIN_PATH";

    private static final System.Logger LOG = System.getLogger(GdalEnvironment.class.getName());

    private GdalEnvironment() {
    }

    static GdalLaunch resolve(GdalRuntimeProperties properties) {
        boolean windows = isWindows();
        String envPath = System.getenv(ENV_VAR);
        return resolve(properties.gdalBin(), properties.autoFallback(), envPath, searchDirectories(windows), windows);
    }

    /** Test-friendly variant with an explicit environment source. */
    static GdalLaunch resolve(
            Path explicit, boolean autoFallback, String envPath, List<Path> searchDirectories, boolean windows) {
        List<String> tried = new ArrayList<>();

        if (explicit != null) {
            Path normalized = explicit.toAbsolutePath().normalize();
            if (Files.isDirectory(normalized)) {
                List<String> tools = GdalTools.list(normalized, windows);
                if (!tools.isEmpty()) {
                    return launch(normalized, tools, windows);
                }
                tried.add(normalized + " (no GDAL tools)");
                if (!autoFallback) {
                    throw new GdalException("ENV_NOT_FOUND: configured gdalBin does not contain GDAL command line tools: "
                            + normalized);
                }
            } else {
                tried.add(normalized.toString());
                if (!autoFallback) {
                    throw new GdalException("ENV_NOT_FOUND: configured gdalBin directory does not exist: "
                            + normalized);
                }
            }
            LOG.log(System.Logger.Level.WARNING,
                    "configured gdalBin is not usable: {0}; falling back to automatic GDAL discovery", normalized);
        }

        if (envPath != null && !envPath.isBlank()) {
            Path candidate = Path.of(stripQuotes(envPath.trim())).toAbsolutePath().normalize();
            List<String> tools = Files.isDirectory(candidate) ? GdalTools.list(candidate, windows) : List.of();
            if (!tools.isEmpty()) {
                return launch(candidate, tools, windows);
            }
            tried.add(ENV_VAR + "=" + candidate);
            if (!autoFallback) {
                throw new GdalException("ENV_NOT_FOUND: " + ENV_VAR
                        + " does not point to a GDAL bin directory: " + candidate);
            }
            LOG.log(System.Logger.Level.WARNING,
                    "{0}={1} is not usable; falling back to automatic GDAL discovery", ENV_VAR, candidate);
        }

        for (Path dir : searchDirectories) {
            if (dir == null) {
                continue;
            }
            Path normalized = dir.toAbsolutePath().normalize();
            if (hasGdalInfo(normalized, windows)) {
                List<String> tools = GdalTools.list(normalized, windows);
                if (!tools.isEmpty()) {
                    return launch(normalized, tools, windows);
                }
            }
            addTried(tried, normalized.toString());
        }

        for (Path root : installRoots(windows)) {
            for (Path candidate : List.of(root.resolve("bin"), root)) {
                Path normalized = candidate.toAbsolutePath().normalize();
                if (hasGdalInfo(normalized, windows)) {
                    List<String> tools = GdalTools.list(normalized, windows);
                    if (!tools.isEmpty()) {
                        return launch(normalized, tools, windows);
                    }
                }
                addTried(tried, normalized.toString());
            }
        }

        throw new GdalException("ENV_NOT_FOUND: GDAL command line tools not found. Set GdalRuntimeProperties.gdalBin "
                + "or the " + ENV_VAR + " environment variable to the directory containing gdalinfo/gdalwarp. Tried: "
                + tried);
    }

    private static GdalLaunch launch(Path binDirectory, List<String> tools, boolean windows) {
        Map<String, String> environment = new LinkedHashMap<>();
        Path root = binDirectory.getParent();
        if (root != null && binDirectory.getFileName() != null
                && binDirectory.getFileName().toString().equalsIgnoreCase("bin")) {
            Path gdalData = firstDirectory(
                    root.resolve("apps").resolve("gdal").resolve("share").resolve("gdal"),
                    root.resolve("share").resolve("gdal"));
            if (gdalData != null) {
                environment.put("GDAL_DATA", gdalData.toString());
            }
            Path projData = firstDirectory(
                    root.resolve("share").resolve("proj"),
                    root.resolve("apps").resolve("proj").resolve("share").resolve("proj"));
            if (projData != null) {
                environment.put("PROJ_LIB", projData.toString());
                environment.put("PROJ_DATA", projData.toString());
            }
            Path drivers = firstDirectory(
                    root.resolve("apps").resolve("gdal").resolve("lib").resolve("gdalplugins"),
                    root.resolve("lib").resolve("gdalplugins"));
            if (drivers != null) {
                environment.put("GDAL_DRIVER_PATH", drivers.toString());
            }
            if (Files.isDirectory(root.resolve("apps"))) {
                environment.put("OSGEO4W_ROOT", root.toString());
            }
            if (windows) {
                environment.put("GDAL_FILENAME_IS_UTF8", "YES");
            }
            environment.put("PATH", binDirectory.toString());
        }
        return new GdalLaunch(binDirectory, tools, environment);
    }

    private static boolean hasGdalInfo(Path dir, boolean windows) {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        Path executable = dir.resolve(windows ? "gdalinfo.exe" : "gdalinfo");
        return Files.isRegularFile(executable) && (windows || Files.isExecutable(executable));
    }

    private static Path firstDirectory(Path... candidates) {
        for (Path candidate : candidates) {
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static List<Path> searchDirectories(boolean windows) {
        LinkedHashSet<Path> dirs = new LinkedHashSet<>();
        String path = System.getenv("PATH");
        if (path != null) {
            for (String entry : path.split(Pattern.quote(File.pathSeparator))) {
                String trimmed = stripQuotes(entry.trim());
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    dirs.add(Path.of(trimmed).toAbsolutePath().normalize());
                } catch (RuntimeException ignored) {
                }
            }
        }
        if (!windows) {
            for (String common : List.of("/usr/local/bin", "/usr/bin", "/opt/homebrew/bin")) {
                Path dir = Path.of(common);
                if (Files.isDirectory(dir)) {
                    dirs.add(dir.toAbsolutePath().normalize());
                }
            }
        }
        return List.copyOf(dirs);
    }

    private static List<Path> installRoots(boolean windows) {
        LinkedHashSet<Path> roots = new LinkedHashSet<>();
        addRoot(roots, System.getenv("OSGEO4W_ROOT"));
        addRoot(roots, System.getenv("GDAL_HOME"));
        if (windows) {
            addRoot(roots, "C:\\OSGeo4W");
            addRoot(roots, "C:\\OSGeo4W64");
            addProgramDirs(roots, System.getenv("ProgramFiles"), "qgis");
            addProgramDirs(roots, System.getenv("ProgramFiles"), "gdal");
            addProgramDirs(roots, System.getenv("ProgramFiles(x86)"), "qgis");
            addProgramDirs(roots, System.getenv("ProgramFiles(x86)"), "gdal");
        }
        return List.copyOf(roots);
    }

    private static void addRoot(LinkedHashSet<Path> roots, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        try {
            Path path = Path.of(stripQuotes(value.trim())).toAbsolutePath().normalize();
            if (Files.isDirectory(path)) {
                roots.add(path);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private static void addProgramDirs(LinkedHashSet<Path> roots, String base, String prefix) {
        if (base == null || base.isBlank()) {
            return;
        }
        Path directory = Path.of(base);
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> entries = Files.list(directory)) {
            entries.filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(prefix))
                    .forEach(roots::add);
        } catch (IOException ignored) {
        }
    }

    private static void addTried(List<String> tried, String value) {
        if (!tried.contains(value)) {
            tried.add(value);
        }
    }

    private static String stripQuotes(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
