package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Lightweight algorithm index entry; parameter details live in {@link AlgorithmDetails}. */
public record AlgorithmSummary(
        String algorithmId,
        String provider,
        String name,
        String group,
        String description,
        List<String> tags,
        boolean deprecated,
        boolean canCancel,
        boolean hasKnownIssues,
        String helpUrl,
        boolean requiresMatchingCrs,
        Set<String> availableRuntimes) {

    public AlgorithmSummary {
        tags = tags == null ? List.of() : List.copyOf(tags);
        helpUrl = helpUrl == null || helpUrl.isBlank() ? null : helpUrl;
        availableRuntimes = availableRuntimes == null
                ? Set.of()
                : Collections.unmodifiableSet(new LinkedHashSet<>(availableRuntimes));
    }

    public static AlgorithmSummary fromListEntry(RawAlgorithmEntry entry, Set<String> availableRuntimes) {
        return new AlgorithmSummary(
                entry.algorithmId(),
                entry.provider(),
                entry.name(),
                entry.group(),
                entry.description(),
                entry.tags(),
                entry.deprecated(),
                entry.canCancel(),
                entry.hasKnownIssues(),
                entry.helpUrl(),
                entry.requiresMatchingCrs(),
                availableRuntimes);
    }

    public AlgorithmSummary withAvailableRuntimes(Set<String> runtimes) {
        return new AlgorithmSummary(algorithmId, provider, name, group, description, tags, deprecated,
                canCancel, hasKnownIssues, helpUrl, requiresMatchingCrs, runtimes);
    }

    /** Returns a copy with display fields refined by non-blank help values. */
    public AlgorithmSummary withDisplay(String helpName, String helpGroup, String helpDescription) {
        return new AlgorithmSummary(algorithmId, provider,
                prefer(helpName, name), prefer(helpGroup, group), prefer(helpDescription, description),
                tags, deprecated, canCancel, hasKnownIssues, helpUrl, requiresMatchingCrs, availableRuntimes);
    }

    private static String prefer(String incoming, String fallback) {
        return incoming == null || incoming.isBlank() ? fallback : incoming;
    }
}
