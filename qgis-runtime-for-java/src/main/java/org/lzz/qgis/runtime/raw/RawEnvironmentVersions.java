package org.lzz.qgis.runtime.raw;

/** Environment versions reported with algorithm help. */
public record RawEnvironmentVersions(
        String qgisVersion,
        String qgisCodeRevision,
        String qtVersion,
        String pythonVersion,
        String gdalVersion,
        String geosVersion,
        String projVersion) {

    public static final RawEnvironmentVersions EMPTY =
            new RawEnvironmentVersions(null, null, null, null, null, null, null);

    public RawEnvironmentVersions {
        qgisVersion = blankToNull(qgisVersion);
        qgisCodeRevision = blankToNull(qgisCodeRevision);
        qtVersion = blankToNull(qtVersion);
        pythonVersion = blankToNull(pythonVersion);
        gdalVersion = blankToNull(gdalVersion);
        geosVersion = blankToNull(geosVersion);
        projVersion = blankToNull(projVersion);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
