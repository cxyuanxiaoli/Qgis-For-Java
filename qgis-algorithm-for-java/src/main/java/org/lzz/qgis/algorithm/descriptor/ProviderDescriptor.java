package org.lzz.qgis.algorithm.descriptor;

import java.util.List;

/** Provider identity and output capabilities embedded in algorithm help. */
public record ProviderDescriptor(
        String providerId,
        String name,
        String longName,
        String version,
        String defaultRasterFileExtension,
        String defaultVectorFileExtension,
        List<String> supportedOutputRasterExtensions,
        List<String> supportedOutputVectorExtensions,
        List<String> supportedOutputTableExtensions,
        boolean supportsNonFileBasedOutput) {

    /** Empty provider placeholder used when a context carries no provider metadata. */
    public static final ProviderDescriptor EMPTY = new ProviderDescriptor(
            "", "", "", null, null, null, List.of(), List.of(), List.of(), false);

    public ProviderDescriptor {
        providerId = providerId == null ? "" : providerId;
        name = name == null ? "" : name;
        longName = longName == null || longName.isBlank() ? name : longName;
        version = blankToNull(version);
        defaultRasterFileExtension = blankToNull(defaultRasterFileExtension);
        defaultVectorFileExtension = blankToNull(defaultVectorFileExtension);
        supportedOutputRasterExtensions = copy(supportedOutputRasterExtensions);
        supportedOutputVectorExtensions = copy(supportedOutputVectorExtensions);
        supportedOutputTableExtensions = copy(supportedOutputTableExtensions);
    }

    public boolean isEmpty() {
        return providerId.isEmpty() && name.isEmpty();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static List<String> copy(List<String> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}
