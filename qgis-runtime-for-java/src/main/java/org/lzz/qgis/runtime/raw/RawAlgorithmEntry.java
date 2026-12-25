package org.lzz.qgis.runtime.raw;

import java.util.List;

/** Algorithm entry returned by a runtime list operation. */
public record RawAlgorithmEntry(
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
        boolean requiresMatchingCrs) {

    public RawAlgorithmEntry {
        tags = tags == null ? List.of() : List.copyOf(tags);
        helpUrl = helpUrl == null || helpUrl.isBlank() ? null : helpUrl;
    }

}
