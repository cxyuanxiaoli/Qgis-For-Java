package org.lzz.qgis.algorithm.execution;


import org.lzz.qgis.algorithm.AlgorithmDetails;
import org.lzz.qgis.algorithm.AlgorithmException;
import org.lzz.qgis.algorithm.catalog.ParameterCodecs;
import org.lzz.qgis.algorithm.descriptor.ParameterConstraints;
import org.lzz.qgis.algorithm.descriptor.ParameterDescriptor;
import org.lzz.qgis.algorithm.descriptor.ParameterValue;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Validates and converts parameters into the JSON map accepted by qgis_process. */
public final class JsonParamCodec {

    public Map<String, Object> encode(AlgorithmDetails descriptor, Map<String, Object> parameters) {
        Map<String, Object> input = parameters == null ? Map.of() : parameters;
        Map<String, ParameterDescriptor> declared = new LinkedHashMap<>();
        for (ParameterDescriptor parameter : descriptor.parameters()) {
            declared.put(parameter.name(), parameter);
        }

        for (String key : input.keySet()) {
            if (!declared.containsKey(key)) {
                throw new AlgorithmException("PARAM_UNKNOWN: unknown parameter '" + key
                        + "' for algorithm '" + descriptor.algorithmId() + "'; known parameters=" + declared.keySet());
            }
        }

        Set<String> present = new LinkedHashSet<>();
        Map<String, ParameterValue> typed = new LinkedHashMap<>();
        for (ParameterDescriptor parameter : descriptor.parameters()) {
            Object raw = input.get(parameter.name());
            boolean available = input.containsKey(parameter.name()) && raw != null;
            if (!available) {
                if (parameter.required()) {
                    throw new AlgorithmException("PARAM_MISSING: required parameter '" + parameter.name()
                            + "' is missing for algorithm '" + descriptor.algorithmId() + "'");
                }
                continue;
            }
            present.add(parameter.name());
            ParameterValue value = ParameterCodecs.normalize(parameter, raw);
            ParameterCodecs.validate(parameter, value);
            typed.put(parameter.name(), value);
        }

        for (ParameterDescriptor parameter : descriptor.parameters()) {
            if (typed.containsKey(parameter.name())) {
                validateDependencies(descriptor, declared, present, parameter);
            }
        }

        Map<String, Object> encoded = new LinkedHashMap<>();
        for (ParameterDescriptor parameter : descriptor.parameters()) {
            ParameterValue value = typed.get(parameter.name());
            if (value != null) {
                encoded.put(parameter.name(), ParameterCodecs.encode(parameter, value));
            }
        }
        return encoded;
    }

    private void validateDependencies(
            AlgorithmDetails algorithm,
            Map<String, ParameterDescriptor> declared,
            Set<String> present,
            ParameterDescriptor parameter) {
        ParameterConstraints constraints = parameter.constraints();

        Set<String> requiredParents = new LinkedHashSet<>();
        ParameterConstraints.Dependency dependency = constraints.dependency();
        if (dependency != null) {
            addIfPresent(requiredParents, dependency.parentLayer());
            addIfPresent(requiredParents, dependency.parentConnection());
            addIfPresent(requiredParents, dependency.parentSchema());
            addIfPresent(requiredParents, dependency.parentLayout());
            addIfPresent(requiredParents, dependency.parentMesh());
            addIfPresent(requiredParents, dependency.datasetGroups());
        }
        ParameterConstraints.FieldFilter fieldFilter = constraints.fieldFilter();
        if (fieldFilter != null) {
            addIfPresent(requiredParents, fieldFilter.parentLayer());
        }

        for (String parent : requiredParents) {
            if (!declared.containsKey(parent)) {
                throw new AlgorithmException("PARAM_DEPENDENCY: parameter '" + parameter.name()
                        + "' of algorithm '" + algorithm.algorithmId()
                        + "' references unknown parent parameter '" + parent + "'");
            }
            if (!present.contains(parent)) {
                throw new AlgorithmException("PARAM_DEPENDENCY: parameter '" + parameter.name()
                        + "' of algorithm '" + algorithm.algorithmId()
                        + "' requires parameter '" + parent + "' to be provided");
            }
        }

        if (dependency != null) {
            requireDeclaredReference(algorithm, declared, parameter, dependency.sourceCrsParameter());
            requireDeclaredReference(algorithm, declared, parameter, dependency.destCrsParameter());
        }
    }

    private static void addIfPresent(Set<String> parents, String parent) {
        if (parent != null && !parent.isBlank()) {
            parents.add(parent);
        }
    }

    private static void requireDeclaredReference(
            AlgorithmDetails algorithm,
            Map<String, ParameterDescriptor> declared,
            ParameterDescriptor parameter,
            String reference) {
        if (reference == null || reference.isBlank()) {
            return;
        }
        if (!declared.containsKey(reference)) {
            throw new AlgorithmException("PARAM_DEPENDENCY: parameter '" + parameter.name()
                    + "' of algorithm '" + algorithm.algorithmId()
                    + "' references unknown parameter '" + reference + "'");
        }
    }
}
