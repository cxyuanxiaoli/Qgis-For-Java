package org.lzz.gdal.runtime.algorithm.catalog;

import org.lzz.gdal.runtime.algorithm.GdalCmdDescriptor;
import org.lzz.gdal.runtime.algorithm.GdalCmdService;
/** Option metadata reported by {@code GdalCmdService.describeOptions}. */
public record GdalOptionDescriptor(
        String name,
        String type,
        String description,
        boolean required,
        String metavar,
        String category,
        GdalCmdDescriptor.Source source) {

    public GdalOptionDescriptor {
        name = name == null ? "" : name;
        type = type == null ? "" : type;
        description = description == null ? "" : description;
        metavar = metavar == null || metavar.isBlank() ? null : metavar;
        category = category == null || category.isBlank() ? null : category;
        source = source == null ? GdalCmdDescriptor.Source.DECLARED : source;
    }
}
