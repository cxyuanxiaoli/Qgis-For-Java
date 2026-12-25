package org.lzz.qgis.algorithm;

import org.lzz.qgis.runtime.raw.RawAlgorithmHelp;
import org.lzz.qgis.runtime.raw.RawExecutionResult;
import org.lzz.qgis.runtime.raw.RawOutput;
import org.lzz.qgis.algorithm.descriptor.OutputType;
import org.lzz.qgis.algorithm.descriptor.OutputValue;
import org.lzz.qgis.algorithm.execution.ExecutionRequest;
import org.lzz.qgis.algorithm.execution.ExecutionResult;
import org.lzz.qgis.algorithm.execution.QgisAlgorithmServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutputValueTest {

    @Test
    void typedOutputsWrapValuesAccordingToDeclaredOutputTypes() {
        FakeQgisRuntime runtime = TestFixtures.singleRuntime();
        runtime.addAlgorithms(FakeQgisRuntime.entry("native:outputs"));
        runtime.addHelp(new RawAlgorithmHelp("native:outputs", "Outputs", "Test", "Outputs", List.of(),
                List.of(
                        new RawOutput("VECTOR", "Vector result", "outputVector"),
                        new RawOutput("LAYERS", "Layers", "outputMultilayer"),
                        new RawOutput("COUNT", "Count", "outputNumber"),
                        new RawOutput("VALID", "Valid", "outputBoolean"),
                        new RawOutput("TEXT", "Text", "outputString"),
                        new RawOutput("HTML", "Report", "outputHtml"),
                        new RawOutput("FILE", "File", "outputFile"),
                        new RawOutput("VARIANT", "Variant", "outputVariant"),
                        new RawOutput("FUTURE", "Future", "futureOutput"),
                        new RawOutput("MISSING", "Missing", "outputString")), List.of(), false, false, false, null, false, List.of(), org.lzz.qgis.runtime.raw.RawProviderEntry.EMPTY, org.lzz.qgis.runtime.raw.RawEnvironmentVersions.EMPTY));
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("VECTOR", "C:/data/out.gpkg");
        outputs.put("LAYERS", List.of("C:/data/a.tif", "C:/data/b.tif"));
        outputs.put("COUNT", 7);
        outputs.put("VALID", true);
        outputs.put("TEXT", "hello");
        outputs.put("HTML", "<p>ok</p>");
        outputs.put("FILE", "C:/data/result.csv");
        outputs.put("VARIANT", "anything");
        outputs.put("FUTURE", "future-value");
        outputs.put("UNDECLARED", 12);
        runtime.results.put("native:outputs",
                new RawExecutionResult("full", "native:outputs", true, 0, false, outputs, "", "", 5, null));

        QgisAlgorithmServiceImpl service = new QgisAlgorithmServiceImpl(runtime);
        ExecutionResult result = service.execute(new ExecutionRequest("native:outputs", "full", Map.of()));

        assertTrue(result.success());
        Map<String, OutputValue> typed = result.typedOutputs();
        assertEquals(new OutputValue.LayerOutput(OutputType.OUTPUT_VECTOR, "C:/data/out.gpkg"), typed.get("VECTOR"));
        assertEquals(new OutputValue.LayersOutput(List.of("C:/data/a.tif", "C:/data/b.tif")), typed.get("LAYERS"));
        assertEquals(new OutputValue.NumberOutput(7), typed.get("COUNT"));
        assertEquals(new OutputValue.BooleanOutput(true), typed.get("VALID"));
        assertEquals(new OutputValue.StringOutput("hello"), typed.get("TEXT"));
        assertEquals(new OutputValue.StringOutput("<p>ok</p>"), typed.get("HTML"));
        assertEquals(new OutputValue.FileOutput(OutputType.OUTPUT_FILE, "C:/data/result.csv"), typed.get("FILE"));
        assertEquals(new OutputValue.VariantOutput("anything"), typed.get("VARIANT"));
        assertEquals(new OutputValue.StringOutput("future-value"), typed.get("FUTURE"),
                "unknown output types fall back to value inference");
        assertEquals(new OutputValue.NumberOutput(12), typed.get("UNDECLARED"));
        assertFalse(typed.containsKey("MISSING"));
        assertTrue(result.outputs().containsKey("UNDECLARED"));
        assertInstanceOf(OutputValue.LayerOutput.class, typed.get("VECTOR"));
    }

    @Test
    void typedOutputsInferPrimitiveTypesWithoutDeclaredMetadata() {
        RawExecutionResult raw = new RawExecutionResult("p", "a", true, 0, false,
                Map.of("s", "text", "n", 3, "b", false), "", "", 1, null);
        ExecutionResult result = new ExecutionResult(true, raw.outputs(), raw, "p", null, 1, List.of());
        assertEquals(new OutputValue.StringOutput("text"), result.typedOutputs().get("s"));
        assertEquals(new OutputValue.NumberOutput(3), result.typedOutputs().get("n"));
        assertEquals(new OutputValue.BooleanOutput(false), result.typedOutputs().get("b"));
        assertTrue(result.typedOutputs().size() == 3);
    }
}
