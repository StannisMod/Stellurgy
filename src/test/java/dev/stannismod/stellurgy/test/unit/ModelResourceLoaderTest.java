package dev.stannismod.stellurgy.test.unit;

import com.google.common.io.ByteStreams;
import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.ModelFormatException;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.ModelResourceLoader;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.junit.Test;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pins INV-CLR-26 and INV-CLR-27: the OBJ model-loading decision for machine tile-entity special
 * renderers, exercised through {@link ModelResourceLoader#load(ResourceLocation)} in a plain JVM.
 *
 * <p>What this tier sees: which model a loadable resource produces (group names, per-group face
 * counts and vertex count compared against an independent line-by-line count of the OBJ text, never
 * against a second call to the parser), and what a missing resource, a format-invalid OBJ and an
 * out-of-range face index produce (one error log naming the resource with its cause attached, and a
 * non-null, group-empty model on which {@code renderOnly}/{@code renderPart}/{@code renderAllExcept}
 * run without throwing or touching GL). It also sees that an unchecked parser failure does not escape
 * {@code load}.</p>
 *
 * <p>What this tier does NOT see: any OpenGL call, display-list allocation on a real context, texture
 * binding, or a renderer's {@code render(TileEntity, ...)} body (each needs a client GL context). Those
 * run on valid assets in the booted client tier; the renderer constructors themselves delegate to the
 * single {@code load} method pinned here.</p>
 *
 * <p>Regions visited: {@code well-formed OBJ resource} ({@code lathe.obj} from the packaged main
 * resources), {@code missing resource} (a resource name absent from the classpath), and
 * {@code malformed OBJ} in two distinct parser failure shapes: a vertex line failing format
 * validation ({@code ModelFormatException}) and a face line naming a vertex index beyond the parsed
 * vertices (unchecked {@code IndexOutOfBoundsException}).</p>
 */
public class ModelResourceLoaderTest {

    /**
     * INV-CLR-26 (region: well-formed OBJ resource). Liveness beside INV-CLR-27's degrade safety: a
     * loader that always degraded, or dropped vertices, would pass every failure-side check and fail
     * here against the OBJ's own text.
     */
    @Pins("INV-CLR-26")
    @Regions(of = "INV-CLR-26", value = {"well-formed OBJ resource"})
    @RedWitness(member = "ModelResourceLoader#load",
            at = "return new WavefrontObject(resource.toString(), stream);",
            replacedBy = "new WavefrontObject(resource.toString(), stream); return emptyModel(resource);",
            fails = "INV-CLR-26 group names and face counts differ from the OBJ", on = "2026-12-22")
    @RedWitness(member = "ModelResourceLoader#load",
            at = "return new WavefrontObject(resource.toString(), stream);",
            replacedBy = "WavefrontObject parsed = new WavefrontObject(resource.toString(), stream); parsed.vertices.clear(); return parsed;",
            fails = "INV-CLR-26 vertex count differs from the OBJ", on = "2026-12-22")
    @Test
    public void aWellFormedObjResourceYieldsItsOwnGroupsFacesAndVertices() throws Exception {
        String objText = readClasspathText("assets/stellurgy/models/lathe.obj");
        Map<String, Integer> expectedGroupFaces = oracleGroupFaces(objText);
        int expectedVertices = countPrefixLines(objText, "v ");

        WavefrontObject model = ModelResourceLoader.load(new ResourceLocation("stellurgy:models/lathe.obj"));

        Map<String, Integer> actualGroupFaces = new TreeMap<>();
        for (GroupObject group : model.groupObjects) {
            actualGroupFaces.put(group.name, group.faces.size());
        }
        assertEquals("INV-CLR-26 group names and face counts differ from the OBJ", expectedGroupFaces, actualGroupFaces);
        assertEquals("INV-CLR-26 vertex count differs from the OBJ", expectedVertices, model.vertices.size());
    }

    /**
     * INV-CLR-27 (region: missing resource). Both verdicts are on the degraded handle itself: one
     * error naming the resource with its {@link FileNotFoundException} cause, and a non-null,
     * group-empty model whose group/part selectors run cleanly.
     */
    @Pins("INV-CLR-27")
    @Regions(of = "INV-CLR-27", value = {"missing resource"})
    @RedWitness(member = "ModelResourceLoader#load",
            at = "LogManager.getLogger(Constants.modId).error(\"Model resource \" + resource + \" failed to load; drawing no model for it\", e);",
            replacedBy = "",
            fails = "INV-CLR-27 missing model announced once with cause", on = "2026-12-22")
    @RedWitness(member = "ModelResourceLoader#load",
            at = "return emptyModel(resource);",
            replacedBy = "return null;",
            fails = "INV-CLR-27 failed load yields a safe no-op model", on = "2026-12-22")
    @Test
    public void aMissingObjResourceIsLoggedOnceAndDegradesWithoutThrowing() {
        ResourceLocation missing = new ResourceLocation("stellurgy:models/missing_machine_model_for_pin.obj");
        List<LogEvent> events = new ArrayList<>();
        AbstractAppender appender = attachErrorCapture(events);
        WavefrontObject model;
        try {
            model = ModelResourceLoader.load(missing);
        } finally {
            detachErrorCapture(appender);
        }

        int announced = 0;
        for (LogEvent event : events) {
            if (Level.ERROR.equals(event.getLevel())
                    && event.getMessage().getFormattedMessage().contains(missing.toString())
                    && hasCause(event.getThrown(), FileNotFoundException.class)) {
                announced++;
            }
        }
        assertEquals("INV-CLR-27 missing model announced once with cause", 1, announced);
        assertDegradedModelDrawsNothing("INV-CLR-27 failed load yields a safe no-op model", model);
    }

    /**
     * INV-CLR-27 (region: malformed OBJ, format-invalid entry). The malformed bytes ARE on the
     * classpath (the test's own test resource), so a failure caused by a missing file would carry a
     * {@link java.io.FileNotFoundException}, not a {@link ModelFormatException}, and would fail the
     * cause check here rather than passing on the wrong branch.
     */
    @Pins("INV-CLR-27")
    @Regions(of = "INV-CLR-27", value = {"malformed OBJ"})
    @RedWitness(member = "ModelResourceLoader#load",
            at = "LogManager.getLogger(Constants.modId).error(\"Model resource \" + resource + \" failed to load; drawing no model for it\", e);",
            replacedBy = "LogManager.getLogger(Constants.modId).error(\"model failed to load\", e);",
            fails = "INV-CLR-27 malformed OBJ logged with name and cause", on = "2026-12-22")
    @RedWitness(member = "ModelResourceLoader#load",
            at = "return emptyModel(resource);",
            replacedBy = "return null;",
            fails = "INV-CLR-27 malformed OBJ yields a safe no-op model", on = "2026-12-22")
    @Test
    public void aMalformedObjResourceIsLoggedAndDegradesWithoutThrowing() throws Exception {
        ResourceLocation malformed = new ResourceLocation("stellurgy:models/test-malformed-vertex.obj");
        readClasspathText("assets/stellurgy/models/test-malformed-vertex.obj");
        List<LogEvent> events = new ArrayList<>();
        AbstractAppender appender = attachErrorCapture(events);
        WavefrontObject model;
        try {
            model = ModelResourceLoader.load(malformed);
        } finally {
            detachErrorCapture(appender);
        }

        int announced = 0;
        for (LogEvent event : events) {
            if (Level.ERROR.equals(event.getLevel())
                    && event.getMessage().getFormattedMessage().contains(malformed.toString())
                    && hasCause(event.getThrown(), ModelFormatException.class)) {
                announced++;
            }
        }
        assertEquals("INV-CLR-27 malformed OBJ logged with name and cause", 1, announced);
        assertDegradedModelDrawsNothing("INV-CLR-27 malformed OBJ yields a safe no-op model", model);
    }

    /**
     * INV-CLR-27 (region: malformed OBJ, out-of-range face index). Two independent defences keep this
     * input from throwing out of {@code load}: the parser wraps face index failures in
     * {@code ModelFormatException}, and the loader catch also covers {@code RuntimeException}.
     * Neither defence alone reddens "must not throw from load"; the together witness removes the
     * parser wrap and drops {@code RuntimeException} from the loader catch together.
     */
    @Pins("INV-CLR-27")
    @Regions(of = "INV-CLR-27", value = {"malformed OBJ"})
    @RedWitness(together = {
            @RedWitness.Site(member = "WavefrontObject#parseFace", at = "throw faceIndexError(line, lineCount, e);", replacedBy = "throw (RuntimeException) e;"),
            @RedWitness.Site(member = "ModelResourceLoader#load", at = "catch (ModelFormatException | IOException | RuntimeException e)", replacedBy = "catch (ModelFormatException | IOException e)")},
            fails = "INV-CLR-27 bad face index must not throw from load", on = "2026-12-22")
    @RedWitness(member = "ModelResourceLoader#load",
            at = "LogManager.getLogger(Constants.modId).error(\"Model resource \" + resource + \" failed to load; drawing no model for it\", e);",
            replacedBy = "",
            fails = "INV-CLR-27 bad face index logged once with cause", on = "2026-12-22")
    @RedWitness(member = "ModelResourceLoader#load",
            at = "return emptyModel(resource);",
            replacedBy = "return null;",
            fails = "INV-CLR-27 bad face index yields a safe no-op model", on = "2026-12-22")
    @Test
    public void anObjWithOutOfRangeFaceIndexDegradesWithoutThrowing() throws Exception {
        ResourceLocation badIndex = new ResourceLocation("stellurgy:models/test-bad-face-index.obj");
        readClasspathText("assets/stellurgy/models/test-bad-face-index.obj");
        List<LogEvent> events = new ArrayList<>();
        AbstractAppender appender = attachErrorCapture(events);
        WavefrontObject model = null;
        RuntimeException thrown = null;
        try {
            try {
                model = ModelResourceLoader.load(badIndex);
            } catch (RuntimeException e) {
                thrown = e;
            }
        } finally {
            detachErrorCapture(appender);
        }

        assertNull("INV-CLR-27 bad face index must not throw from load", thrown);
        int announced = 0;
        for (LogEvent event : events) {
            if (Level.ERROR.equals(event.getLevel())
                    && event.getMessage().getFormattedMessage().contains(badIndex.toString())
                    && hasCause(event.getThrown(), IndexOutOfBoundsException.class)) {
                announced++;
            }
        }
        assertEquals("INV-CLR-27 bad face index logged once with cause", 1, announced);
        assertDegradedModelDrawsNothing("INV-CLR-27 bad face index yields a safe no-op model", model);
    }

    /**
     * The degraded-handle law verifier. Selector calls run only when the model is group-empty (which
     * is itself required for {@code safe}), so they cannot reach tessellation/GL on a non-empty model
     * and a throw inside them is reported by this assertion's message rather than as a raw crash.
     */
    private static void assertDegradedModelDrawsNothing(String message, WavefrontObject model) {
        boolean safe = model != null && model.groupObjects != null && model.groupObjects.isEmpty();
        if (safe) {
            try {
                model.renderOnly("Hull");
                model.renderPart("Hull");
                model.renderAllExcept("Hull");
            } catch (RuntimeException e) {
                safe = false;
            }
        }
        assertTrue(message, safe);
    }

    private static LoggerConfig modLoggerConfig() {
        return ((org.apache.logging.log4j.core.Logger) LogManager.getLogger(Constants.modId)).get();
    }

    private static AbstractAppender attachErrorCapture(List<LogEvent> sink) {
        AbstractAppender appender = new AbstractAppender("model-resource-loader-test-capture", null, null) {
            @Override
            public void append(LogEvent event) {
                sink.add(event.toImmutable());
            }
        };
        appender.start();
        modLoggerConfig().addAppender(appender, Level.ERROR, null);
        return appender;
    }

    private static void detachErrorCapture(AbstractAppender appender) {
        modLoggerConfig().removeAppender(appender.getName());
        appender.stop();
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        return failure != null
                && (type.isInstance(failure) || hasCause(failure.getCause(), type));
    }

    private static String readClasspathText(String path) throws IOException {
        InputStream in = ModelResourceLoaderTest.class.getClassLoader().getResourceAsStream(path);
        if (in == null) {
            throw new IOException("classpath resource absent: " + path);
        }
        try {
            return new String(ByteStreams.toByteArray(in), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    /** Independent oracle over the OBJ text format: `o`/`g` open a named group, `f` adds a face. */
    private static Map<String, Integer> oracleGroupFaces(String objText) {
        Map<String, Integer> facesByGroup = new TreeMap<>();
        String currentGroup = null;
        for (String rawLine : objText.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.startsWith("o ") || line.startsWith("g ")) {
                currentGroup = line.substring(2).trim();
                facesByGroup.put(currentGroup, 0);
            } else if (line.startsWith("f ") && currentGroup != null) {
                facesByGroup.put(currentGroup, facesByGroup.get(currentGroup) + 1);
            }
        }
        return facesByGroup;
    }

    private static int countPrefixLines(String text, String prefix) {
        int count = 0;
        for (String rawLine : text.split("\\r?\\n")) {
            if (rawLine.trim().startsWith(prefix)) {
                count++;
            }
        }
        return count;
    }
}
