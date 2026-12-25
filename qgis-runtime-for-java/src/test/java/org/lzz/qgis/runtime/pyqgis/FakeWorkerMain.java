package org.lzz.qgis.runtime.pyqgis;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Protocol-compatible fake worker used by unit tests; it does not need QGIS or Python.
 */
public final class FakeWorkerMain {

    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern METHOD = Pattern.compile("\"method\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ALGORITHM = Pattern.compile("\"algorithmId\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern EXCLUDED_PROVIDERS = Pattern.compile("\"excludedProviders\"\\s*:\\s*\\[([^\\]]*)\\]");
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]+)\"");

    private static final String FAKE_PROVIDER = "{\"providerId\":\"fake\",\"name\":\"Fake\","
            + "\"longName\":\"Fake Provider 1.0\",\"version\":\"1.0\",\"active\":true,"
            + "\"canBeActivated\":true,\"algorithmCount\":1,\"defaultRasterFileExtension\":\"tif\","
            + "\"defaultVectorFileExtension\":\"gpkg\","
            + "\"supportedOutputRasterExtensions\":[\"tif\",\"vrt\"],"
            + "\"supportedOutputVectorExtensions\":[\"gpkg\",\"geojson\"],"
            + "\"supportedOutputTableExtensions\":[\"gpkg\",\"csv\"],"
            + "\"supportsNonFileBasedOutput\":true}";

    private FakeWorkerMain() {
    }

    public static void main(String[] args) throws Exception {
        PrintWriter out = new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));

        int protocol = 1;
        for (String arg : args) {
            if ("--fail-startup".equals(arg)) {
                out.println("{\"type\":\"fatal\",\"error\":{\"code\":\"WORKER_INIT_FAILED\",\"message\":\"simulated init failure\"}}");
                out.flush();
                System.exit(1);
            }
            if (arg.startsWith("--protocol=")) {
                protocol = Integer.parseInt(arg.substring("--protocol=".length()));
            }
        }
        out.println("{\"type\":\"ready\",\"protocol\":" + protocol + ",\"qgisVersion\":\"fake\",\"algorithmCount\":1,\"initMs\":1}");
        out.flush();

        String line;
        while ((line = in.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            String id = find(ID, line, "?");
            String method = find(METHOD, line, "");
            String algorithmId = find(ALGORITHM, line, "");
            String response = handle(method, algorithmId, id, excludedProviders(line));
            if (response == null) {
                System.exit(2);
            }
            out.println(response);
            out.flush();
        }
    }

    private static String handle(String method, String algorithmId, String id, java.util.Set<String> excludedProviders)
            throws Exception {
        switch (method) {
            case "ping":
                return result(id, "{\"pong\":true}");
            case "providers":
                return result(id, "{\"providers\":["
                        + FAKE_PROVIDER + ","
                        + "{\"providerId\":\"other\",\"name\":\"Other\",\"longName\":\"Other Provider\","
                        + "\"version\":null,\"active\":true,\"canBeActivated\":false,\"algorithmCount\":1,"
                        + "\"defaultRasterFileExtension\":null,\"defaultVectorFileExtension\":null,"
                        + "\"supportedOutputRasterExtensions\":[],\"supportedOutputVectorExtensions\":[],"
                        + "\"supportedOutputTableExtensions\":[],\"supportsNonFileBasedOutput\":false}]}");
            case "list":
                return result(id, listJson(excludedProviders));
            case "help":
                return result(id, "{\"algorithmId\":\"fake:algo\",\"name\":\"Fake Algo\",\"group\":\"Fake\","
                        + "\"description\":\"Fake algorithm\",\"parameters\":[{\"name\":\"INPUT\","
                        + "\"type\":\"source\",\"description\":\"Input\",\"required\":true,\"defaultValue\":null,"
                        + "\"enumValues\":[],\"advanced\":false,\"destination\":false,"
                        + "\"acceptableValues\":[\"Path to a vector layer\"],\"metadata\":{\"kind\":\"vector\"},"
                        + "\"rawDefinition\":{\"data_types\":[5],\"allow_multiple\":false},"
                        + "\"typeName\":\"Vector Features\",\"typeDescription\":\"A vector feature parameter.\"}],"
                        + "\"outputs\":[{\"name\":\"OUTPUT\",\"description\":\"Output\",\"type\":\"outputVector\"}],"
                        + "\"tags\":[\"fake\",\"algo\"],\"deprecated\":false,\"canCancel\":true,"
                        + "\"hasKnownIssues\":false,\"helpUrl\":\"https://docs.example/fake:algo\","
                        + "\"requiresMatchingCrs\":false,\"documentationFlags\":[],"
                        + "\"providerDetails\":" + FAKE_PROVIDER.replace("\"algorithmCount\":1", "\"algorithmCount\":0") + ","
                        + "\"versions\":{\"qgisVersion\":\"3.44.15-Solothurn\",\"qgisCodeRevision\":\"abc123\","
                        + "\"qtVersion\":\"5.15.13\",\"pythonVersion\":\"3.12.16\",\"gdalVersion\":\"3.13.3\","
                        + "\"geosVersion\":\"3.15.0-CAPI-1.21.0\",\"projVersion\":\"9.8.1\"}}");
            case "execute":
                return execute(algorithmId, id);
            default:
                return error(id, "UNKNOWN_METHOD", "unknown method: " + method);
        }
    }

    private static String execute(String algorithmId, String id) throws Exception {
        if (algorithmId.startsWith("fake:crash")) {
            return null;
        }
        if (algorithmId.startsWith("fake:slow")) {
            long millis = 3000;
            int separator = algorithmId.lastIndexOf(':');
            if (separator > "fake:slow".length() - 1) {
                try {
                    millis = Long.parseLong(algorithmId.substring(separator + 1));
                } catch (NumberFormatException ignored) {
                    // Keep default sleep.
                }
            }
            Thread.sleep(millis);
        }
        if (algorithmId.startsWith("missing")) {
            return error(id, "ALGORITHM_NOT_FOUND", "algorithm '" + algorithmId + "' is not registered");
        }
        return result(id, "{\"success\":true,\"outputs\":{\"OUTPUT\":\"fake.out\"},"
                + "\"errorMessage\":null,\"durationMs\":5}");
    }

    private static String listJson(java.util.Set<String> excludedProviders) {
        StringBuilder json = new StringBuilder("{\"algorithms\":[");
        boolean first = true;
        if (!excludedProviders.contains("fake")) {
            json.append("{\"algorithmId\":\"fake:algo\",\"provider\":\"fake\","
                    + "\"name\":\"Fake Algo\",\"group\":\"Fake\",\"description\":\"Fake algorithm\","
                    + "\"tags\":[\"fake\"],\"deprecated\":false,\"canCancel\":true,"
                    + "\"hasKnownIssues\":false,\"helpUrl\":\"https://docs.example/fake:algo\","
                    + "\"requiresMatchingCrs\":false}");
            first = false;
        }
        if (!excludedProviders.contains("other")) {
            if (!first) {
                json.append(',');
            }
            json.append("{\"algorithmId\":\"other:algo\",\"provider\":\"other\","
                    + "\"name\":\"Other Algo\",\"group\":\"Other\",\"description\":\"Other algorithm\","
                    + "\"tags\":[\"other\"],\"deprecated\":false,\"canCancel\":false,"
                    + "\"hasKnownIssues\":false,\"helpUrl\":null,\"requiresMatchingCrs\":false}");
        }
        json.append("]}");
        return json.toString();
    }

    private static java.util.Set<String> excludedProviders(String line) {
        java.util.Set<String> excluded = new java.util.LinkedHashSet<>();
        Matcher matcher = EXCLUDED_PROVIDERS.matcher(line);
        if (matcher.find()) {
            Matcher quoted = QUOTED.matcher(matcher.group(1));
            while (quoted.find()) {
                excluded.add(quoted.group(1));
            }
        }
        return excluded;
    }

    private static String result(String id, String resultJson) {
        return "{\"id\":\"" + id + "\",\"ok\":true,\"result\":" + resultJson + "}";
    }

    private static String error(String id, String code, String message) {
        return "{\"id\":\"" + id + "\",\"ok\":false,\"error\":{\"code\":\"" + code
                + "\",\"message\":\"" + message + "\"}}";
    }

    private static String find(Pattern pattern, String line, String fallback) {
        Matcher matcher = pattern.matcher(line);
        return matcher.find() ? matcher.group(1) : fallback;
    }
}
