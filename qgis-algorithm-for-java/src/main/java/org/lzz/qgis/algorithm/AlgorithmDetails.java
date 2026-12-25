package org.lzz.qgis.algorithm;

import org.lzz.qgis.algorithm.descriptor.EnvironmentVersions;
import org.lzz.qgis.algorithm.descriptor.OutputDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.descriptor.ProviderDescriptor;

import java.util.List;
import java.util.Set;

/** Full algorithm details with help metadata loaded. */
public final class AlgorithmDetails {

    private final AlgorithmSummary summary;
    private final List<ParameterDescriptor> parameters;
    private final List<OutputDescriptor> outputs;
    private final List<String> documentationFlags;
    private final ProviderDescriptor providerDetails;
    private final EnvironmentVersions versions;

    public AlgorithmDetails(
            AlgorithmSummary summary,
            List<ParameterDescriptor> parameters,
            List<OutputDescriptor> outputs,
            List<String> documentationFlags,
            ProviderDescriptor providerDetails,
            EnvironmentVersions versions) {
        if (summary == null) {
            throw new IllegalArgumentException("summary must not be null");
        }
        this.summary = summary;
        this.parameters = parameters == null ? List.of() : List.copyOf(parameters);
        this.outputs = outputs == null ? List.of() : List.copyOf(outputs);
        this.documentationFlags = documentationFlags == null ? List.of() : List.copyOf(documentationFlags);
        this.providerDetails = providerDetails == null ? ProviderDescriptor.EMPTY : providerDetails;
        this.versions = versions == null ? EnvironmentVersions.EMPTY : versions;
    }

    public AlgorithmSummary summary() {
        return summary;
    }

    public String algorithmId() {
        return summary.algorithmId();
    }

    public String provider() {
        return summary.provider();
    }

    public String name() {
        return summary.name();
    }

    public String group() {
        return summary.group();
    }

    public String description() {
        return summary.description();
    }

    public List<String> tags() {
        return summary.tags();
    }

    public boolean deprecated() {
        return summary.deprecated();
    }

    public boolean canCancel() {
        return summary.canCancel();
    }

    public boolean hasKnownIssues() {
        return summary.hasKnownIssues();
    }

    public String helpUrl() {
        return summary.helpUrl();
    }

    public boolean requiresMatchingCrs() {
        return summary.requiresMatchingCrs();
    }

    public Set<String> availableRuntimes() {
        return summary.availableRuntimes();
    }

    public List<ParameterDescriptor> parameters() {
        return parameters;
    }

    public List<OutputDescriptor> outputs() {
        return outputs;
    }

    public List<String> documentationFlags() {
        return documentationFlags;
    }

    public ProviderDescriptor providerDetails() {
        return providerDetails;
    }

    public EnvironmentVersions versions() {
        return versions;
    }
}
