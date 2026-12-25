package org.lzz.qgis.runtime.raw;

import java.util.List;

/** Raw algorithm help shared by both runtime backends; unsupported fields are empty. */
public record RawAlgorithmHelp(
        String algorithmId,
        String name,
        String group,
        String description,
        List<RawParameter> parameters,
        List<RawOutput> outputs,
        List<String> tags,
        boolean deprecated,
        boolean canCancel,
        boolean hasKnownIssues,
        String helpUrl,
        boolean requiresMatchingCrs,
        List<String> documentationFlags,
        RawProviderEntry providerDetails,
        RawEnvironmentVersions versions) {

    public RawAlgorithmHelp {
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
        outputs = outputs == null ? List.of() : List.copyOf(outputs);
        tags = tags == null ? List.of() : List.copyOf(tags);
        helpUrl = helpUrl == null || helpUrl.isBlank() ? null : helpUrl;
        documentationFlags = documentationFlags == null ? List.of() : List.copyOf(documentationFlags);
        providerDetails = providerDetails == null ? RawProviderEntry.EMPTY : providerDetails;
        versions = versions == null ? RawEnvironmentVersions.EMPTY : versions;
    }

}
