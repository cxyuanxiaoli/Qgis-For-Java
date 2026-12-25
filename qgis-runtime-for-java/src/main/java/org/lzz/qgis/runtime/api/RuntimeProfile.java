package org.lzz.qgis.runtime.api;

import java.time.Duration;

/** Minimal profile view shared by runtime backends. */
public interface RuntimeProfile {

    String id();

    String description();

    int poolSize();

    Duration timeout();
}
