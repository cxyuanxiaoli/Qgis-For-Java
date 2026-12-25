package org.lzz.qgis.runtime;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawPluginEntry;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessProfile;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntime;
import org.lzz.qgis.runtime.qgisprocess.QgisProcessRuntimeProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * End-to-end runtime test of the qgis_process backend against a real QGIS installation. Disabled unless
 * QGIS_IT=true is set.
 */
class QgisProcessRuntimeIT {

    @Test
    void listsAlgorithmsPluginsAndHelpOnRealQgis() {
        assumeTrue("true".equalsIgnoreCase(System.getenv("QGIS_IT")),
                "set QGIS_IT=true to run the real QGIS integration test");
        QgisProcessRuntimeProperties properties = QgisProcessRuntimeProperties.builder()
                .profile(QgisProcessProfile.fullBuilder().build())
                .build();

        try (QgisProcessRuntime runtime = new QgisProcessRuntime(properties)) {
            List<RawAlgorithmEntry> full = runtime.listAlgorithms();
            assertTrue(full.size() > 100, "expected a real algorithm catalog, got " + full.size());

            Set<String> excluded = Set.of("grass", "qgis");
            List<RawAlgorithmEntry> filtered = runtime.listAlgorithms( excluded);
            List<RawAlgorithmEntry> expected = full.stream()
                    .filter(entry -> !excluded.contains(entry.provider()))
                    .toList();
            assertEqualsList(expected, filtered);
            assertTrue(filtered.stream().noneMatch(entry -> excluded.contains(entry.provider())));

            List<RawProviderEntry> providers = runtime.listProviders();
            assertFalse(providers.isEmpty(), "expected providers on the full profile");
            RawProviderEntry nativeProvider = providers.stream()
                    .filter(provider -> provider.providerId().equals("native"))
                    .findFirst().orElseThrow();
            assertTrue(nativeProvider.algorithmCount() > 100, "native algorithm count=" + nativeProvider.algorithmCount());
            assertTrue(nativeProvider.active());
            assertEquals("tif", nativeProvider.defaultRasterFileExtension());
            assertEquals("gpkg", nativeProvider.defaultVectorFileExtension());
            assertTrue(nativeProvider.supportedOutputRasterExtensions().contains("tif"));
            assertTrue(nativeProvider.supportedOutputVectorExtensions().contains("gpkg"));
            assertFalse(nativeProvider.supportedOutputTableExtensions().isEmpty());
            assertTrue(nativeProvider.supportsNonFileBasedOutput());
            long sum = providers.stream().mapToLong(RawProviderEntry::algorithmCount).sum();
            org.junit.jupiter.api.Assertions.assertEquals(full.size(), sum,
                    "provider algorithm counts should sum to the full algorithm list");

            List<RawPluginEntry> plugins = runtime.listPlugins();
            assertFalse(plugins.isEmpty(), "expected plugins on the full profile");

            RawAlgorithmHelp help = runtime.getAlgorithmHelp( "native:buffer");
            assertFalse(help.parameters().isEmpty(), "expected native:buffer parameters");
            assertEquals("Buffer", help.name());
            assertEquals("native", help.providerDetails().providerId());
            assertEquals("QGIS (native c++)", help.providerDetails().longName());
            assertEquals("tif", help.providerDetails().defaultRasterFileExtension());
            assertTrue(help.providerDetails().supportedOutputVectorExtensions().contains("gpkg"));
            assertFalse(help.tags().isEmpty(), "expected algorithm tags");
            assertFalse(help.deprecated());
            assertTrue(help.canCancel());
            assertFalse(help.hasKnownIssues());
            assertEquals(List.of("regenerates_primary_key_in_some_scenarios"), help.documentationFlags());
            assertNotNull(help.versions().qgisVersion());
            assertNotNull(help.versions().gdalVersion());
            assertNotNull(help.versions().geosVersion());
            assertNotNull(help.versions().projVersion());
            assertTrue(help.versions().projVersion().matches("\\d+(\\.\\d+)+"), help.versions().projVersion());
            assertFalse(help.providerDetails().defaultRasterFileExtension().isBlank());
        }
    }

    private static void assertEqualsList(List<RawAlgorithmEntry> expected, List<RawAlgorithmEntry> actual) {
        org.junit.jupiter.api.Assertions.assertEquals(expected, actual);
    }
}
