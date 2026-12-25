package org.lzz.qgis.algorithm.descriptor;

/** Typed output metadata; {@code outputType()} is null when the raw id is unknown. */
public final class OutputDescriptor {

    private final String name;
    private final String description;
    private final String type;
    private final OutputType outputType;

    public OutputDescriptor(String name, String description, String type) {
        this.name = name;
        this.description = description == null ? "" : description;
        this.type = type == null ? "" : type;
        this.outputType = OutputType.find(this.type).orElse(null);
    }

    public String name() {
        return name;
    }

    public String description() {
        return description;
    }

    public String type() {
        return type;
    }

    public OutputType outputType() {
        return outputType;
    }
}
