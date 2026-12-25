package org.lzz.qgis.runtime.qgisprocess;

import org.lzz.qgis.runtime.api.ExecutionException;


import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** Resolves qgis_process and its launch environment without wrapper scripts. */
final class QgisProcessEnvironment {

    static final String ENV_VAR = "QGIS_PROCESS_PATH";

    private static final System.Logger LOG = System.getLogger(QgisProcessEnvironment.class.getName());

    private QgisProcessEnvironment() {
    }

    /** Automatic discovery. */
    static QgisProcessLaunch discover() {
        return discover(null, true);
    }

    /** Resolves qgis_process; invalid configured paths fall back to automatic discovery. */
    static QgisProcessLaunch discover(Path explicit) {
        return discover(explicit, true);
    }

    /** @param fallbackToAutoSearch whether an invalid explicit path falls back to automatic discovery */
    static QgisProcessLaunch discover(Path explicit, boolean fallbackToAutoSearch) {
        boolean windows = isWindows();
        return discover(explicit, System.getenv(ENV_VAR), searchDirectories(windows), windows, fallbackToAutoSearch);
    }

    /** Test-friendly variant with automatic discovery. */
    static QgisProcessLaunch discover(Path explicit, String envPath, List<Path> searchDirs, boolean windows) {
        return discover(explicit, envPath, searchDirs, windows, true);
    }

    /** Test-friendly variant with injected environment sources. */
    static QgisProcessLaunch discover(
            Path explicit, String envPath, List<Path> searchDirs, boolean windows, boolean fallbackToAutoSearch) {
        List<String> tried = new ArrayList<>();
        if (explicit != null) {
            Path normalized = explicit.toAbsolutePath().normalize();
            if (Files.isRegularFile(normalized)) {
                return launchContext(normalized);
            }
            if (!fallbackToAutoSearch) {
                throw new ExecutionException("ENV_NOT_FOUND: configured qgis_process path does not exist: " + normalized);
            }
            LOG.log(System.Logger.Level.WARNING,
                    "Configured qgis_process path does not exist, falling back to automatic discovery: " + normalized);
            tried.add("QgisProcessRuntimeProperties.qgisProcess=" + normalized);
        }

        if (envPath != null && !envPath.isBlank()) {
            Path candidate = Path.of(stripQuotes(envPath.trim())).toAbsolutePath().normalize();
            if (Files.isRegularFile(candidate)) {
                return launchContext(candidate);
            }
            if (!fallbackToAutoSearch) {
                throw new ExecutionException("ENV_NOT_FOUND: " + ENV_VAR + " does not point to an existing file: " + candidate);
            }
            LOG.log(System.Logger.Level.WARNING,
                    ENV_VAR + " does not point to an existing file, falling back to automatic discovery: " + candidate);
            tried.add(ENV_VAR + "=" + candidate);
        }

        for (Path dir : searchDirs) {
            QgisProcessLaunch direct = findDirect(dir, windows, tried);
            if (direct != null) {
                return direct;
            }
            QgisProcessLaunch osgeo4w = findInOsgeo4wBin(dir, windows, tried);
            if (osgeo4w != null) {
                return osgeo4w;
            }
        }

        for (Path root : installRoots()) {
            QgisProcessLaunch found = findInInstallRoot(root, windows, tried);
            if (found != null) {
                return found;
            }
        }

        throw new ExecutionException("ENV_NOT_FOUND: qgis_process not found. Set QgisProcessRuntimeProperties.qgisProcess or "
                + "the " + ENV_VAR + " environment variable to the real qgis_process executable. Tried: " + tried);
    }

    private static QgisProcessLaunch findDirect(Path dir, boolean windows, List<String> tried) {
        for (String name : directNames(windows)) {
            Path candidate = dir.resolve(name);
            if (isExecutableFile(candidate, windows)) {
                return launchContext(candidate.toAbsolutePath().normalize());
            }
            tried.add(candidate.toString());
        }
        return null;
    }

    private static QgisProcessLaunch findInOsgeo4wBin(Path binDir, boolean windows, List<String> tried) {
        if (binDir.getFileName() == null || !"bin".equalsIgnoreCase(binDir.getFileName().toString())) {
            return null;
        }
        Path root = binDir.getParent();
        if (root == null || !Files.isDirectory(root.resolve("apps"))) {
            return null;
        }
        return findInInstallRoot(root, windows, tried);
    }

    private static QgisProcessLaunch findInInstallRoot(Path root, boolean windows, List<String> tried) {
        Path apps = root.resolve("apps");
        if (Files.isDirectory(apps)) {
            for (Path appDir : qgisAppDirectories(apps)) {
                Path exe = appDir.resolve("bin").resolve(windows ? "qgis_process.exe" : "qgis_process");
                if (isExecutableFile(exe, windows)) {
                    return launchContextForOsgeo4w(root, appDir, exe, windows);
                }
                tried.add(exe.toString());
            }
        }
        if (windows) {
            Path direct = root.resolve("bin").resolve("qgis_process.exe");
            if (Files.isRegularFile(direct)) {
                return launchContext(direct.toAbsolutePath().normalize());
            }
        }
        return null;
    }

    /** Builds the launch context; OSGeo4W layouts load the matching env file and GRASS variables. */
    private static QgisProcessLaunch launchContext(Path executable) {
        Path normalized = executable.toAbsolutePath().normalize();
        if (isWindowsScript(normalized)) {
            return QgisProcessLaunch.of(normalized);
        }
        Osgeo4wLayout layout = detectOsgeo4wLayout(normalized);
        if (layout == null) {
            return QgisProcessLaunch.of(normalized);
        }
        boolean windows = normalized.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe");
        return launchContextForOsgeo4w(layout.root(), layout.appDir(), normalized, windows);
    }

    private static QgisProcessLaunch launchContextForOsgeo4w(Path root, Path appDir, Path exe, boolean windows) {
        String appName = appDir.getFileName().toString();
        Map<String, String> environment = readEnvFile(root.resolve("bin").resolve(appName + "-bin.env"));
        completeOsgeo4wEnvironment(environment, root, appDir, windows);
        return new QgisProcessLaunch(exe.toAbsolutePath().normalize(), environment);
    }

    static Map<String, String> readEnvFile(Path file) {
        Map<String, String> environment = new LinkedHashMap<>();
        if (file == null || !Files.isRegularFile(file)) {
            return environment;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ExecutionException("ENV_NOT_FOUND: could not read environment file " + file + ": "
                    + e.getMessage(), e);
        }
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int separator = line.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String key = line.substring(0, separator).trim();
            String value = line.substring(separator + 1).trim();
            if (!key.isEmpty()) {
                environment.put(key, value);
            }
        }
        return environment;
    }

    private static void completeOsgeo4wEnvironment(
            Map<String, String> environment, Path root, Path appDir, boolean windows) {
        environment.putIfAbsent("OSGEO4W_ROOT", root.toString());
        environment.putIfAbsent("QGIS_PREFIX_PATH", appDir.toString().replace('\\', '/'));

        List<Path> grassDirs = grassDirectories(root.resolve("apps").resolve("grass"));
        if (grassDirs.isEmpty()) {
            return;
        }
        Path grass = grassDirs.get(grassDirs.size() - 1);
        String separator = File.pathSeparator;
        environment.putIfAbsent("GISBASE", grass.toString());
        environment.putIfAbsent("GRASS_COMPATIBILITY_TEST", "0");
        environment.putIfAbsent("GRASS_PYTHON",
                root.resolve("bin").resolve(windows ? "python3.exe" : "python3").toString());
        environment.putIfAbsent("GRASS_PROJSHARE", root.resolve("share").resolve("proj").toString());
        environment.putIfAbsent("FONTCONFIG_FILE", grass.resolve("etc").resolve("fonts.conf").toString());

        String grassPython = grass.resolve("etc").resolve("python") + separator + appDir.resolve("python");
        String existingPythonPath = getIgnoreCase(environment, "PYTHONPATH");
        environment.put("PYTHONPATH", existingPythonPath == null || existingPythonPath.isBlank()
                ? grassPython
                : grassPython + separator + existingPythonPath);

        String grassBins = grass.resolve("lib") + separator + grass.resolve("bin");
        String existingPath = getIgnoreCase(environment, "PATH");
        environment.put("PATH", existingPath == null || existingPath.isBlank()
                ? grassBins
                : grassBins + separator + existingPath);
    }

    private static Osgeo4wLayout detectOsgeo4wLayout(Path executable) {
        Path bin = executable.getParent();
        if (bin == null || !"bin".equalsIgnoreCase(fileName(bin))) {
            return null;
        }
        Path appDir = bin.getParent();
        if (appDir == null) {
            return null;
        }
        String appName = fileName(appDir);
        if (appName == null || !appName.toLowerCase(Locale.ROOT).startsWith("qgis")) {
            return null;
        }
        Path apps = appDir.getParent();
        if (apps == null || !"apps".equalsIgnoreCase(fileName(apps))) {
            return null;
        }
        Path root = apps.getParent();
        if (root == null) {
            return null;
        }
        return new Osgeo4wLayout(root, appDir);
    }

    private static List<Path> qgisAppDirectories(Path apps) {
        List<Path> directories = new ArrayList<>();
        try (Stream<Path> children = Files.list(apps)) {
            children.filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("qgis"))
                    .forEach(directories::add);
        } catch (IOException ignored) {
        }
        directories.sort(Comparator
                .comparing((Path path) -> !path.getFileName().toString().equalsIgnoreCase("qgis-ltr"))
                .thenComparing(path -> path.getFileName().toString()));
        return directories;
    }

    private static List<Path> grassDirectories(Path grassApps) {
        List<Path> directories = new ArrayList<>();
        if (!Files.isDirectory(grassApps)) {
            return directories;
        }
        try (Stream<Path> children = Files.list(grassApps)) {
            children.filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("grass"))
                    .forEach(directories::add);
        } catch (IOException ignored) {
        }
        directories.sort(Comparator.comparing(path -> path.getFileName().toString()));
        return directories;
    }

    private static List<Path> installRoots() {
        List<Path> roots = new ArrayList<>();
        String osgeo = System.getenv("OSGEO4W_ROOT");
        if (osgeo != null && !osgeo.isBlank()) {
            addIfAbsent(roots, Path.of(stripQuotes(osgeo.trim())));
        }
        if (isWindows()) {
            addIfAbsent(roots, Path.of("C:\\OSGeo4W"));
            addIfAbsent(roots, Path.of("C:\\OSGeo4W64"));
            for (String programFiles : new String[]{"ProgramFiles", "ProgramFiles(x86)"}) {
                String value = System.getenv(programFiles);
                if (value == null || value.isBlank()) {
                    continue;
                }
                Path base = Path.of(value);
                if (!Files.isDirectory(base)) {
                    continue;
                }
                try (Stream<Path> children = Files.list(base)) {
                    children.filter(Files::isDirectory)
                            .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).startsWith("qgis"))
                            .forEach(roots::add);
                } catch (IOException ignored) {
                }
            }
        }
        return roots;
    }

    private static List<String> directNames(boolean windows) {
        return windows ? List.of("qgis_process.exe") : List.of("qgis_process");
    }

    private static List<Path> searchDirectories(boolean windows) {
        List<Path> directories = new ArrayList<>();
        String path = System.getenv("PATH");
        if (path != null) {
            for (String entry : path.split(File.pathSeparator)) {
                String cleaned = stripQuotes(entry.trim());
                if (cleaned.isEmpty()) {
                    continue;
                }
                try {
                    addIfAbsent(directories, Path.of(cleaned).toAbsolutePath().normalize());
                } catch (RuntimeException ignored) {
                }
            }
        }
        if (!windows) {
            addIfAbsent(directories, Path.of("/usr/bin"));
            addIfAbsent(directories, Path.of("/usr/local/bin"));
        }
        return directories;
    }

    private static void addIfAbsent(List<Path> directories, Path directory) {
        if (!directories.contains(directory)) {
            directories.add(directory);
        }
    }

    private static String getIgnoreCase(Map<String, String> environment, String key) {
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String fileName(Path path) {
        return path.getFileName() == null ? null : path.getFileName().toString();
    }

    private static boolean isExecutableFile(Path path, boolean windows) {
        return Files.isRegularFile(path) && (windows || Files.isExecutable(path));
    }

    private static boolean isWindowsScript(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".bat") || name.endsWith(".cmd");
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

    private record Osgeo4wLayout(Path root, Path appDir) {
    }
}
