package org.lzz.gdal.runtime.algorithm.descriptor;

/**
 * Declared output of a GDAL command.
 */
public record GdalOutputDescriptor(String name, GdalOutputType type, String description) {

    public GdalOutputDescriptor {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("output name must not be blank");
        }
        if (type == null) {
            throw new IllegalArgumentException("output type must not be null: " + name);
        }
        description = description == null ? "" : description;
    }
}
