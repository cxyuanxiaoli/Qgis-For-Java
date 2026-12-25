package org.lzz.qgis.runtime.api;

import org.lzz.qgis.runtime.raw.RawPluginEntry;
import java.util.List;

/** Optional capability for runtimes that can list and enable QGIS plugins. */
public interface PluginManagementRuntime extends QgisRuntime {

    List<RawPluginEntry> listPlugins();

    void enablePlugin(String pluginId);
}
