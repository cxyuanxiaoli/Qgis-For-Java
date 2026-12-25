package org.lzz.qgis.runtime.raw;

/**
 * One plugin entry as reported by qgis_process plugins --json.
 */
public record RawPluginEntry(String pluginId, boolean loaded) {
}
