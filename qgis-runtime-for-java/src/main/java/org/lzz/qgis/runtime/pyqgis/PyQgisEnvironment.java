package org.lzz.qgis.runtime.pyqgis;

import org.lzz.qgis.runtime.api.ExecutionException;


import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** Resolves a QGIS-enabled Python interpreter and its launch environment. */
final class PyQgisEnvironment {

    private PyQgisEnvironment() {
    }

    static PyQgisLaunch resolve(PyQgisRuntimeProperties properties) {
        Path explicit = properties.python();
        if (explicit != null) {
            Path normalized = explicit.toAbsolutePath().normalize();
            if (!isExecutableFile(normalized, isWindows())) {
                throw new ExecutionException("ENV_NOT_FOUND: configured python executable does not exist "
                        + "or is not executable: " + normalized);
            }
            return new PyQgisLaunch(normalized, environmentForPython(normalized));
        }

        List<String> tried = new ArrayList<>();
        for (Path root : osgeo4wRoots()) {
            PyQgisLaunch layout = fromOsgeo4wRoot(root, tried);
            if (layout != null) {
                return layout;
            }
        }
        Path fromPath = findOnPath(tried);
        if (fromPath != null) {
            return new PyQgisLaunch(fromPath, environmentForPython(fromPath));
        }
        throw new ExecutionException("ENV_NOT_FOUND: could not locate a QGIS-enabled Python interpreter; "
                + "set PyQgisRuntimeProperties.python(...) explicitly. Tried: " + tried);
    }

    private static List<Path> osgeo4wRoots() {
        List<Path> roots = new ArrayList<>();
        String osgeo = System.getenv("OSGEO4W_ROOT");
        if (osgeo != null && !osgeo.isBlank()) {
            addIfAbsent(roots, Path.of(stripQuotes(osgeo.trim())));
        }
        List<Path> pathDirs = searchDirectories();
        for (Path dir : pathDirs) {
            if (dir.getFileName() != null && "bin".equalsIgnoreCase(dir.getFileName().toString())) {
                Path root = dir.getParent();
                if (root != null && Files.isDirectory(root.resolve("apps"))) {
                    addIfAbsent(roots, root);
                }
            }
        }
        if (isWindows()) {
            addIfAbsent(roots, Path.of("C:\\OSGeo4W"));
            addIfAbsent(roots, Path.of("C:\\OSGeo4W64"));
        }
        return roots;
    }

    private static PyQgisLaunch fromOsgeo4wRoot(Path root, List<String> tried) {
        Path bin = root.resolve("bin");
        Path python = null;
        boolean windows = isWindows();
        for (String name : pythonNames()) {
            Path candidate = bin.resolve(name);
            if (isExecutableFile(candidate, windows)) {
                python = candidate.toAbsolutePath().normalize();
                break;
            }
            tried.add(candidate.toString());
        }
        if (python == null) {
            return null;
        }
        return new PyQgisLaunch(python, readOsgeo4wEnvironment(root));
    }

    private static Map<String, String> environmentForPython(Path python) {
        Path bin = python.getParent();
        if (bin == null || bin.getFileName() == null || !"bin".equalsIgnoreCase(bin.getFileName().toString())) {
            return Map.of();
        }
        Path root = bin.getParent();
        if (root == null || !Files.isDirectory(root.resolve("apps"))) {
            return Map.of();
        }
        return readOsgeo4wEnvironment(root);
    }

    private static Map<String, String> readOsgeo4wEnvironment(Path root) {
        Path bin = root.resolve("bin");
        List<Path> envFiles = new ArrayList<>();
        Path preferred = bin.resolve("qgis-ltr-bin.env");
        if (Files.isRegularFile(preferred)) {
            envFiles.add(preferred);
        }
        try (Stream<Path> children = Files.list(bin)) {
            children.filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        return name.startsWith("qgis") && name.endsWith("-bin.env");
                    })
                    .sorted()
                    .forEach(path -> {
                        if (!envFiles.contains(path)) {
                            envFiles.add(path);
                        }
                    });
        } catch (IOException ignored) {
        }
        return envFiles.isEmpty() ? Map.of() : readEnvFile(envFiles.get(0));
    }

    private static Map<String, String> readEnvFile(Path file) {
        Map<String, String> environment = new LinkedHashMap<>();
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

    private static Path findOnPath(List<String> tried) {
        boolean windows = isWindows();
        for (Path dir : searchDirectories()) {
            for (String name : pythonNames()) {
                Path candidate = dir.resolve(name);
                if (isExecutableFile(candidate, windows)) {
                    return candidate.toAbsolutePath().normalize();
                }
                tried.add(candidate.toString());
            }
        }
        return null;
    }

    private static List<Path> searchDirectories() {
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
        if (!isWindows()) {
            addIfAbsent(directories, Path.of("/usr/bin"));
            addIfAbsent(directories, Path.of("/usr/local/bin"));
        }
        return directories;
    }

    private static List<String> pythonNames() {
        return isWindows() ? List.of("python3.exe", "python.exe") : List.of("python3", "python");
    }

    private static void addIfAbsent(List<Path> paths, Path path) {
        if (!paths.contains(path)) {
            paths.add(path);
        }
    }

    private static String stripQuotes(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static boolean isExecutableFile(Path path, boolean windows) {
        return Files.isRegularFile(path) && (windows || Files.isExecutable(path));
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
