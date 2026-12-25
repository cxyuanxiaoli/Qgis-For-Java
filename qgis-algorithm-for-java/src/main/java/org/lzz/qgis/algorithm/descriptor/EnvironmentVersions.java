package org.lzz.qgis.algorithm.descriptor;

/** Environment versions reported with algorithm help. */
public record EnvironmentVersions(
        String qgisVersion,
        String qgisCodeRevision,
        String qtVersion,
        String pythonVersion,
        String gdalVersion,
        String geosVersion,
        String projVersion) {

    /** Empty placeholder used when a context carries no version metadata. */
    public static final EnvironmentVersions EMPTY =
            new EnvironmentVersions(null, null, null, null, null, null, null);

    public EnvironmentVersions {
        qgisVersion = blankToNull(qgisVersion);
        qgisCodeRevision = blankToNull(qgisCodeRevision);
        qtVersion = blankToNull(qtVersion);
        pythonVersion = blankToNull(pythonVersion);
        gdalVersion = blankToNull(gdalVersion);
        geosVersion = blankToNull(geosVersion);
        projVersion = blankToNull(projVersion);
    }

    /** Whether no version information is available. */
    public boolean isEmpty() {
        return qgisVersion == null && qgisCodeRevision == null && qtVersion == null && pythonVersion == null
                && gdalVersion == null && geosVersion == null && projVersion == null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
