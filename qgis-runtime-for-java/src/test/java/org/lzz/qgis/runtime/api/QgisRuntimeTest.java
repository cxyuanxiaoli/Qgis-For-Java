package org.lzz.qgis.runtime.api;

import org.lzz.qgis.runtime.raw.RawAlgorithmEntry;
import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawProviderEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QgisRuntimeTest {

    @Test
    void defaultExclusionFiltersAndValidatesBeforeDelegating() {
        FakeRuntime runtime = new FakeRuntime(List.of(
                entry("native", "native:a"),
                entry("grass", "grass:r"),
                entry("qgis", "qgis:x")));

        List<RawAlgorithmEntry> all = runtime.listAlgorithms(null);
        assertEquals(3, all.size());
        assertEquals(1, runtime.listCalls);

        List<RawAlgorithmEntry> filtered = runtime.listAlgorithms(Set.of("grass"));
        assertEquals(List.of("native:a", "qgis:x"), filtered.stream().map(RawAlgorithmEntry::algorithmId).toList());
        assertEquals(2, runtime.listCalls);

        assertEquals(3, runtime.listAlgorithms(Set.of()).size());
        assertEquals(3, runtime.listCalls);

        ExecutionException blank = assertThrows(ExecutionException.class,
                () -> runtime.listAlgorithms(Set.of(" ")));
        assertTrue(blank.getMessage().startsWith("PARAM_INVALID"), blank.getMessage());

        Set<String> withNull = new LinkedHashSet<>();
        withNull.add("grass");
        withNull.add(null);
        ExecutionException nullError = assertThrows(ExecutionException.class,
                () -> runtime.listAlgorithms(withNull));
        assertTrue(nullError.getMessage().startsWith("PARAM_INVALID"), nullError.getMessage());

        // Invalid exclusions fail before any list operation on the backend.
        assertEquals(3, runtime.listCalls);
    }

    @Test
    void rawAlgorithmEntryDefensivelyCopiesTags() {
        List<String> tags = new ArrayList<>(List.of("a", "b"));
        RawAlgorithmEntry entry = new RawAlgorithmEntry("native:a", "native", "A", "G", "D", tags, false, false, false, null, false);
        tags.add("c");
        assertEquals(List.of("a", "b"), entry.tags());
        assertThrows(UnsupportedOperationException.class, () -> entry.tags().add("d"));
    }

    private static RawAlgorithmEntry entry(String provider, String algorithmId) {
        return new RawAlgorithmEntry(algorithmId, provider, algorithmId, "group", "desc", List.of(), false, false, false, null, false);
    }

    private static final class FakeRuntime implements QgisRuntime {

        private final List<RawAlgorithmEntry> entries;
        private int listCalls;

        private FakeRuntime(List<RawAlgorithmEntry> entries) {
            this.entries = entries;
        }

        @Override
        public RuntimeProfile profile() {
            return new RuntimeProfile() {
                @Override public String id() { return "fake"; }
                @Override public String description() { return ""; }
                @Override public int poolSize() { return 1; }
                @Override public java.time.Duration timeout() { return java.time.Duration.ofSeconds(1); }
            };
        }

        @Override
        public List<RawProviderEntry> listProviders() {
            return List.of();
        }

        @Override
        public List<RawAlgorithmEntry> listAlgorithms() {
            listCalls++;
            return entries;
        }

        @Override
        public RawAlgorithmHelp getAlgorithmHelp(String algorithmId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public RawExecutionResult execute(String algorithmId, Map<String, Object> parameters) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {
        }
    }
}
