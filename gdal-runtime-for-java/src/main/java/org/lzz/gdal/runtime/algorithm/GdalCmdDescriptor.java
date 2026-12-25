package org.lzz.gdal.runtime.algorithm;

import org.lzz.gdal.runtime.algorithm.descriptor.GdalOutputDescriptor;
import org.lzz.gdal.runtime.algorithm.descriptor.GdalParameterDescriptor;
import java.util.List;
import java.util.Optional;

/** Immutable description of one GDAL CLI command. */
public record GdalCmdDescriptor(
        String id,
        String group,
        String name,
        String description,
        String tool,
        List<String> toolPrefix,
        List<GdalParameterDescriptor> parameters,
        List<GdalOutputDescriptor> outputs,
        Source source,
        String url,
        String minGdalVersion) {

    public enum Source {
        DECLARED,
        JSON_USAGE
    }

    public GdalCmdDescriptor {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("command id must not be blank");
        }
        if (tool == null || tool.isBlank()) {
            throw new IllegalArgumentException("command tool must not be blank: " + id);
        }
        toolPrefix = toolPrefix == null ? List.of() : List.copyOf(toolPrefix);
        parameters = parameters == null ? List.of() : List.copyOf(parameters);
        outputs = outputs == null ? List.of() : List.copyOf(outputs);
        name = name == null ? "" : name;
        description = description == null ? "" : description;
        group = group == null ? "" : group;
        source = source == null ? Source.DECLARED : source;
    }

    public Optional<GdalParameterDescriptor> parameter(String name) {
        for (GdalParameterDescriptor parameter : parameters) {
            if (parameter.name().equals(name)) {
                return Optional.of(parameter);
            }
        }
        return Optional.empty();
    }
}
