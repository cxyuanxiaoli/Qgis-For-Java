package org.lzz.gdal.runtime.algorithm.catalog;

import org.lzz.gdal.runtime.algorithm.GdalCmdDescriptor;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Immutable snapshot of GDAL command descriptors. */
public final class GdalCmdCatalog {

    private final Map<String, GdalCmdDescriptor> commands;
    private final String gdalVersion;

    private GdalCmdCatalog(Map<String, GdalCmdDescriptor> commands, String gdalVersion) {
        this.commands = Collections.unmodifiableMap(new LinkedHashMap<>(commands));
        this.gdalVersion = gdalVersion == null ? "" : gdalVersion;
    }

    /** Loads the built-in catalog filtered by the detected GDAL version. */
    public static GdalCmdCatalog load(String gdalVersion) {
        return GdalCmdCatalogLoader.load(gdalVersion);
    }

    public static GdalCmdCatalog of(Collection<GdalCmdDescriptor> descriptors, String gdalVersion) {
        Objects.requireNonNull(descriptors, "descriptors");
        Map<String, GdalCmdDescriptor> map = new LinkedHashMap<>();
        for (GdalCmdDescriptor descriptor : descriptors) {
            if (descriptor == null) {
                throw new IllegalArgumentException("catalog descriptor must not be null");
            }
            if (map.putIfAbsent(descriptor.id(), descriptor) != null) {
                throw new IllegalArgumentException("duplicate command id: " + descriptor.id());
            }
        }
        return new GdalCmdCatalog(map, gdalVersion);
    }

    /** Returns a new catalog with the given commands added or replaced by id; this catalog is unchanged. */
    public GdalCmdCatalog withCommands(Collection<GdalCmdDescriptor> additional) {
        Objects.requireNonNull(additional, "additional");
        Map<String, GdalCmdDescriptor> merged = new LinkedHashMap<>(commands);
        for (GdalCmdDescriptor descriptor : additional) {
            if (descriptor == null) {
                throw new IllegalArgumentException("catalog descriptor must not be null");
            }
            merged.put(descriptor.id(), descriptor);
        }
        return new GdalCmdCatalog(merged, gdalVersion);
    }

    /** Varargs overload of {@link #withCommands(Collection)}. */
    public GdalCmdCatalog withCommands(GdalCmdDescriptor... additional) {
        Objects.requireNonNull(additional, "additional");
        return withCommands(java.util.Arrays.asList(additional));
    }

    public List<GdalCmdDescriptor> list() {
        return List.copyOf(commands.values());
    }

    public Optional<GdalCmdDescriptor> find(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(commands.get(id));
    }

    public List<GdalCmdDescriptor> listByGroup(String group) {
        List<GdalCmdDescriptor> result = new java.util.ArrayList<>();
        for (GdalCmdDescriptor descriptor : commands.values()) {
            if (descriptor.group().equals(group)) {
                result.add(descriptor);
            }
        }
        return List.copyOf(result);
    }

    public List<String> groups() {
        LinkedHashSet<String> groups = new LinkedHashSet<>();
        for (GdalCmdDescriptor descriptor : commands.values()) {
            groups.add(descriptor.group());
        }
        return List.copyOf(groups);
    }

    public int size() {
        return commands.size();
    }

    public String gdalVersion() {
        return gdalVersion;
    }
}
