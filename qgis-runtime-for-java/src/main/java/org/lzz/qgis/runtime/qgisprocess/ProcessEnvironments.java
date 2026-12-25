package org.lzz.qgis.runtime.qgisprocess;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Applies extra environment variables to a process builder. */
final class ProcessEnvironments {

    private ProcessEnvironments() {
    }

    static void apply(ProcessBuilder builder, Map<String, String> environment) {
        apply(builder, environment, Set.of());
    }

    /** Removes blocked inherited variables, then applies extra variables. */
    static void apply(ProcessBuilder builder, Map<String, String> environment, Set<String> environmentBlocklist) {
        Map<String, String> target = builder.environment();
        if (environmentBlocklist != null && !environmentBlocklist.isEmpty()) {
            List<String> blocked = new ArrayList<>();
            for (String key : target.keySet()) {
                if (isBlocked(key, environmentBlocklist)) {
                    blocked.add(key);
                }
            }
            for (String key : blocked) {
                target.remove(key);
            }
        }
        if (environment == null || environment.isEmpty()) {
            return;
        }
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || key.isBlank() || value == null) {
                continue;
            }
            if (key.equalsIgnoreCase("PATH")) {
                String existingKey = null;
                String existingValue = null;
                for (String candidate : new ArrayList<>(target.keySet())) {
                    if (candidate.equalsIgnoreCase("PATH")) {
                        existingKey = candidate;
                        existingValue = target.get(candidate);
                        break;
                    }
                }
                String merged = existingValue == null || existingValue.isBlank()
                        ? value
                        : value + File.pathSeparator + existingValue;
                target.put(existingKey != null ? existingKey : key, merged);
            } else {
                target.put(key, value);
            }
        }
    }

    private static boolean isBlocked(String key, Set<String> blocklist) {
        for (String pattern : blocklist) {
            if (pattern == null || pattern.isBlank()) {
                continue;
            }
            String lowerPattern = pattern.toLowerCase();
            String lowerKey = key.toLowerCase();
            if (lowerPattern.startsWith("*") && lowerPattern.endsWith("*")) {
                if (lowerKey.contains(lowerPattern.substring(1, lowerPattern.length() - 1))) {
                    return true;
                }
            } else if (lowerPattern.startsWith("*")) {
                if (lowerKey.endsWith(lowerPattern.substring(1))) {
                    return true;
                }
            } else if (lowerPattern.endsWith("*")) {
                if (lowerKey.startsWith(lowerPattern.substring(0, lowerPattern.length() - 1))) {
                    return true;
                }
            } else if (lowerKey.equals(lowerPattern)) {
                return true;
            }
        }
        return false;
    }
}
