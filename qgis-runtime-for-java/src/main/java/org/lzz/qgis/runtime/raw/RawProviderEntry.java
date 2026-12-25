package org.lzz.qgis.runtime.raw;

import java.util.List;

/** Raw provider metadata reported by a runtime backend. */
public record RawProviderEntry(
        String providerId,
        String name,
        String longName,
        String version,
        boolean active,
        boolean canBeActivated,
        int algorithmCount,
        String defaultRasterFileExtension,
        String defaultVectorFileExtension,
        List<String> supportedOutputRasterExtensions,
        List<String> supportedOutputVectorExtensions,
        List<String> supportedOutputTableExtensions,
        boolean supportsNonFileBasedOutput) {

    /** Empty provider placeholder. */
    public static final RawProviderEntry EMPTY = new RawProviderEntry("", "", "", null, true, false, 0,
            null, null, List.of(), List.of(), List.of(), false);

    public RawProviderEntry {
        providerId = providerId == null ? "" : providerId;
        name = name == null ? "" : name;
        longName = longName == null || longName.isBlank() ? name : longName;
        defaultRasterFileExtension = blankToNull(defaultRasterFileExtension);
        defaultVectorFileExtension = blankToNull(defaultVectorFileExtension);
        supportedOutputRasterExtensions = copy(supportedOutputRasterExtensions);
        supportedOutputVectorExtensions = copy(supportedOutputVectorExtensions);
        supportedOutputTableExtensions = copy(supportedOutputTableExtensions);
    }


    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static List<String> copy(List<String> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}
