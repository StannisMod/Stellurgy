package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.backwardCompat.Face;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.ModelFormatException;
import dev.stannismod.stellurgy.backwardCompat.TextureCoordinate;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.util.ResourceLocation;
import org.junit.Test;
import org.lwjgl.opengl.GL11;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Pins INV-BCMP-06 through INV-BCMP-10 (subsystem {@code backward-compat}) for the Wavefront OBJ
 * parser, {@code WavefrontObject.required} and per-group draw-format agreement.
 *
 * <p>Contracts come from {@code docs/system/20-subsystems/backward-compat.md}: standard OBJ header
 * layout puts {@code v}/{@code vt}/{@code vn} before groups; face index errors are checked
 * {@code ModelFormatException}s naming line and file; {@code required} fails fast naming its resource
 * or returns that model; a group-less file opens a retained {@code "Default"} group; and every
 * returned group's {@code drawMode} agrees with every face's UV emission while {@code glDrawingMode}
 * agrees with face arity.</p>
 *
 * <p>What this headless tier sees: parsed model lists, face arrays, {@code drawMode},
 * {@code glDrawingMode} and {@code required}'s exception contract. Expected group names, face counts,
 * vertex counts, expected {@code drawMode} and expected UV values are computed by an independent line
 * oracle over the input OBJ text, never read back from parser output. A face's emission of texture
 * coordinates is predicted from {@code face.textureCoordinates != null && length > 0}, the exact
 * condition {@code Face.addFaceForRender} branches on, plus array length equality so emission cannot
 * overrun the UV array.</p>
 *
 * <p>What this tier does NOT see: OpenGL execution. It never calls {@code group.render()},
 * {@code buffer.begin} or {@code Tessellator.draw()} (those need a client GL context and LWJGL, which
 * is absent from the {@code testUnit} runtime classpath). Buffer begin/draw execution on valid assets
 * is exercised by booted client tests on machine renderers. Resource-pack override lookup through a
 * live client resource manager is likewise outside this headless tier.</p>
 *
 * <p>Holds no static fields; every value is local to a test call.</p>
 */
public class WavefrontParserContractTest {

    /** Expected facts about one group, read from OBJ text lines without calling parser helpers. */
    private static final class GroupSpec {
        final String name;
        int faceCount;
        int texturedFaceCount;
        int arityOfFirstFace = -1;
        final List<float[]> originalUvsByFace = new ArrayList<>();

        GroupSpec(String name) {
            this.name = name;
        }
    }

    /** Expected facts about one OBJ document, read from its text. */
    private static final class ObjSpec {
        final List<GroupSpec> groups = new ArrayList<>();
        int vertexLines;
        int texCoordLines;
    }

    /** Input case for the face-index error contract. */
    private static final class BadIndexCase {
        final String region;
        final String faceLine;
        final String objText;
        final Class<? extends Throwable> causeType;

        BadIndexCase(String region, String faceLine, String prefix, Class<? extends Throwable> causeType) {
            this.region = region;
            this.faceLine = faceLine;
            this.objText = prefix + "\n" + faceLine + "\n";
            this.causeType = causeType;
        }

        int lineNumberOfFace() {
            return objText.substring(0, objText.lastIndexOf(faceLine)).split("\n", -1).length;
        }
    }

    /**
     * INV-BCMP-06: header {@code vt} lines before any group parse cleanly and feed the model-wide UV
     * table without forcing {@code drawMode} on groups declared later. Visits both listed regions,
     * one input per region, counting a region only after that input's verdict passes.
     */
    @Pins("INV-BCMP-06")
    @Regions(of = "INV-BCMP-06", value = {"header vt with untextured group", "header vt with textured group"})
    @RedWitness(member = "WavefrontObject#addCompletedGroup",
            at = "if (anyTexturedFace) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-BCMP-06 group drawMode matches face UV usage", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#addCompletedGroup",
            at = "groupObjects.add(group);",
            replacedBy = "",
            fails = "INV-BCMP-06 group names and face counts match OBJ", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#loadObjModel",
            at = "textureCoordinates.add(textureCoordinate);",
            replacedBy = "textureCoordinates.add(textureCoordinate); if (currentGroupObject == null) throw new IllegalStateException(\"header vt without group\");",
            fails = "INV-BCMP-06 header vt model parses cleanly", on = "2026-12-22")
    @Test
    public void headerTextureCoordinatesBeforeGroupsParseByFaceUsage() throws Exception {
        String untexturedText = "v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                + "vt 0.25 0.25\nvt 0.75 0.25\nvt 0.25 0.75\n"
                + "vn 0 0 1\ng Hull\nf 1 2 3\nf 1 3 2\n";
        String texturedText = "v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                + "vt 0.25 0.25\nvt 0.75 0.25\nvt 0.25 0.75\n"
                + "vn 0 0 1\no Shaded\nf 1/1/1 2/2/1 3/3/1\n";

        Map<String, Integer> visits = new LinkedHashMap<>();
        visits.put("header vt with untextured group", 0);
        visits.put("header vt with textured group", 0);

        String[][] cases = {
                {"header vt with untextured group", untexturedText, "false"},
                {"header vt with textured group", texturedText, "true"},
        };

        for (String[] c : cases) {
            String region = c[0];
            String text = c[1];
            ObjSpec spec = oracleOf(text);
            // Arrangement: this input really places every vt line before its first group or face.
            assertTrue("arrangement: header vt before first group for " + region,
                    hasHeaderOnlyTextureCoordinates(text));

            WavefrontObject model = null;
            String loadError = null;
            try {
                model = parseObj("header-layout.obj", text);
            } catch (Exception e) {
                loadError = e.toString();
            }
            assertTrue("INV-BCMP-06 header vt model parses cleanly (" + region + ") " + loadError,
                    loadError == null && model != null
                            && model.textureCoordinates.size() == spec.texCoordLines
                            && model.vertices.size() == spec.vertexLines);

            assertGroupContract(model, spec,
                    "INV-BCMP-06 group names and face counts match OBJ",
                    "INV-BCMP-06 group drawMode matches face UV usage",
                    "INV-BCMP-06 group drawMode matches face UV usage");

            visits.put(region, visits.get(region) + 1);
        }

        assertEquals("INV-BCMP-06 region visits", Integer.valueOf(1), visits.get("header vt with untextured group"));
        assertEquals("INV-BCMP-06 region visits", Integer.valueOf(1), visits.get("header vt with textured group"));
    }

    /**
     * INV-BCMP-07: invalid face indices and malformed sub-token forms throw ModelFormatException
     * naming line number, file name and entry; index and overflow failures keep their root cause.
     * Visits all five listed regions across every face token syntax branch.
     */
    @Pins("INV-BCMP-07")
    @Regions(of = "INV-BCMP-07", value = {"zero face index", "out-of-range vertex index",
            "out-of-range texture or normal index", "oversized index digits", "malformed sub-token format"})
    @RedWitness(member = "WavefrontObject#parseFace",
            at = "catch (NumberFormatException | IndexOutOfBoundsException e)",
            replacedBy = "catch (NumberFormatException e)",
            fails = "INV-BCMP-07 face error is ModelFormatException", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#parseFace",
            at = "catch (NumberFormatException | IndexOutOfBoundsException e)",
            replacedBy = "catch (IndexOutOfBoundsException e)",
            fails = "INV-BCMP-07 face error is ModelFormatException", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#faceIndexError",
            at = "\"line \" + lineCount",
            replacedBy = "\"line 0\"",
            fails = "INV-BCMP-07 error names line and file", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#faceIndexError",
            at = "fileName",
            replacedBy = "\"missing-file.obj\"",
            fails = "INV-BCMP-07 error names line and file", on = "2026-12-22")
    @Test
    public void badFaceIndicesThrowModelFormatExceptionNamingLineAndFile() throws Exception {
        String untexHeader = "v 0 0 0\nv 1 0 0\nv 0 1 0\no Hull\n";
        String texHeader = "v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                + "vt 0.1 0.1\nvt 0.9 0.1\nvt 0.1 0.9\no Hull\n";
        String vnHeader = "v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                + "vn 0 0 1\nvn 0 0 -1\nvn 1 0 0\no Hull\n";
        String fullHeader = "v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                + "vt 0.1 0.1\nvt 0.9 0.1\nvt 0.1 0.9\nvn 0 0 1\nvn 0 0 -1\nvn 1 0 0\ng Hull\n";

        List<BadIndexCase> cases = new ArrayList<>();
        cases.add(new BadIndexCase("zero face index", "f 0 1 2", untexHeader, IndexOutOfBoundsException.class));
        cases.add(new BadIndexCase("out-of-range vertex index", "f 1 2 4", untexHeader, IndexOutOfBoundsException.class));
        cases.add(new BadIndexCase("out-of-range texture or normal index", "f 1/4 2/1 3/1",
                texHeader, IndexOutOfBoundsException.class));
        cases.add(new BadIndexCase("out-of-range texture or normal index", "f 1//4 2//1 3//1",
                vnHeader, IndexOutOfBoundsException.class));
        cases.add(new BadIndexCase("out-of-range texture or normal index", "f 1/1/9 2/1/1 3/1/1",
                fullHeader, IndexOutOfBoundsException.class));
        cases.add(new BadIndexCase("out-of-range texture or normal index", "f 9/1/1 1/1/1 2/1/1",
                fullHeader, IndexOutOfBoundsException.class));
        cases.add(new BadIndexCase("oversized index digits", "f 99999999999 1 2",
                untexHeader, NumberFormatException.class));
        cases.add(new BadIndexCase("oversized index digits", "f 99999999999/1/1 1/1/1 2/1/1",
                fullHeader, NumberFormatException.class));
        cases.add(new BadIndexCase("oversized index digits", "f 1/99999999999/1 1/1/1 2/1/1",
                fullHeader, NumberFormatException.class));
        cases.add(new BadIndexCase("oversized index digits", "f 1/99999999999 1/1 2/1",
                texHeader, NumberFormatException.class));
        cases.add(new BadIndexCase("oversized index digits", "f 1//99999999999 1//1 2//1",
                vnHeader, NumberFormatException.class));
        cases.add(new BadIndexCase("malformed sub-token format", "f 1/a 2/1 3/1",
                untexHeader, null));
        cases.add(new BadIndexCase("malformed sub-token format", "f 1/ 2/1 3/1",
                untexHeader, null));
        cases.add(new BadIndexCase("malformed sub-token format", "f 1// 2//1 3//1",
                untexHeader, null));
        cases.add(new BadIndexCase("malformed sub-token format", "f 1 2",
                untexHeader, null));
        cases.add(new BadIndexCase("malformed sub-token format", "f -1 -2 -3",
                untexHeader, null));

        Map<String, Integer> expectedVisits = new LinkedHashMap<>();
        Map<String, Integer> visits = new LinkedHashMap<>();
        for (BadIndexCase c : cases) {
            expectedVisits.put(c.region, expectedVisits.containsKey(c.region) ? expectedVisits.get(c.region) + 1 : 1);
            if (!visits.containsKey(c.region)) {
                visits.put(c.region, 0);
            }
        }
        assertEquals("arrangement: all five contract regions staged", 5, expectedVisits.size());

        for (int i = 0; i < cases.size(); i++) {
            BadIndexCase c = cases.get(i);
            int lineNumber = c.lineNumberOfFace();
            String fileName = "face-case-" + i + ".obj";

            ModelFormatException caught = null;
            String unexpected = null;
            try {
                parseObj(fileName, c.objText);
            } catch (ModelFormatException e) {
                caught = e;
            } catch (Exception e) {
                unexpected = e.getClass().getName();
            }

            boolean typeOk = unexpected == null && caught != null
                    && (c.causeType == null || hasCauseType(caught.getCause(), c.causeType));
            assertTrue("INV-BCMP-07 face error is ModelFormatException" + " in " + c.region
                    + " (unexpected=" + unexpected + ", cause=" + (caught == null ? "none" : String.valueOf(caught.getCause())) + ")",
                    typeOk);

            String message = caught.getMessage();
            assertTrue("INV-BCMP-07 error names line and file" + " in " + c.region + ": " + message,
                    message != null && message.contains("line " + lineNumber)
                            && message.contains(fileName) && message.contains(c.faceLine));

            visits.put(c.region, visits.get(c.region) + 1);
        }

        assertEquals("INV-BCMP-07 region visits match staged regions", expectedVisits, visits);
    }

    /**
     * INV-BCMP-08: {@code required} returns the model on a well-formed test resource and throws
     * {@code IllegalStateException} naming the resource on index and number parse failures, with
     * {@code ModelFormatException} and the root cause preserved underneath. Visits both regions.
     */
    @Pins("INV-BCMP-08")
    @Regions(of = "INV-BCMP-08", value = {"well-formed model resource", "malformed face index resource"})
    @RedWitness(member = "WavefrontObject#required",
            at = "return new WavefrontObject(resource);",
            replacedBy = "new WavefrontObject(resource); return null;",
            fails = "INV-BCMP-08 required returns parsed model", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#required",
            at = "throw new IllegalStateException(\"model \" + resource + \" cannot be loaded\", e);",
            replacedBy = "throw new IllegalStateException(\"model cannot be loaded\", e);",
            fails = "INV-BCMP-08 required failure names resource", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#parseFace",
            at = "throw faceIndexError(line, lineCount, e);",
            replacedBy = "throw (RuntimeException) e;",
            fails = "INV-BCMP-08 required failure names resource", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#faceIndexError",
            at = "failure.initCause(cause);",
            replacedBy = "",
            fails = "INV-BCMP-08 required cause chain keeps format error", on = "2026-12-22")
    @Test
    public void requiredReturnsModelOrFailsWithIllegalStateNamingResource() throws Exception {
        ResourceLocation valid = new ResourceLocation("stellurgy:models/test-required-valid.obj");
        String validText = readResourceText("assets/stellurgy/models/test-required-valid.obj");
        ObjSpec validSpec = oracleOf(validText);

        WavefrontObject model = null;
        String positiveError = null;
        try {
            model = WavefrontObject.required(valid);
        } catch (RuntimeException e) {
            positiveError = e.toString();
        }
        assertTrue("INV-BCMP-08 required returns parsed model (" + positiveError + ")", model != null
                && model.groupObjects != null && !model.groupObjects.isEmpty());
        assertGroupContract(model, validSpec,
                "INV-BCMP-08 required returns parsed model",
                "INV-BCMP-08 required returns parsed model",
                "INV-BCMP-08 required returns parsed model");
        int wellFormedVisited = 0;
        wellFormedVisited++;

        Object[][] badResources = {
                {new ResourceLocation("stellurgy:models/test-bad-face-index.obj"), IndexOutOfBoundsException.class},
                {new ResourceLocation("stellurgy:models/test-required-overflow-index.obj"), NumberFormatException.class},
        };
        int malformedVisited = 0;
        for (Object[] row : badResources) {
            ResourceLocation resource = (ResourceLocation) row[0];
            Class<? extends Throwable> rootType = (Class<? extends Throwable>) row[1];

            IllegalStateException failure = null;
            String unexpected = null;
            try {
                WavefrontObject.required(resource);
            } catch (IllegalStateException e) {
                failure = e;
            } catch (RuntimeException e) {
                unexpected = e.getClass().getName();
            }

            assertTrue("INV-BCMP-08 required failure names resource for " + resource
                            + " (unexpected=" + unexpected + ", message="
                            + (failure == null ? "none" : failure.getMessage()) + ")",
                    unexpected == null && failure != null && failure.getMessage() != null
                            && failure.getMessage().contains(resource.toString()));
            assertTrue("INV-BCMP-08 required cause chain keeps format error for " + resource,
                    failure.getCause() instanceof ModelFormatException
                            && hasCauseType(failure.getCause(), rootType));
            malformedVisited++;
        }

        assertEquals("INV-BCMP-08 region visits well-formed model resource", 1, wellFormedVisited);
        assertEquals("INV-BCMP-08 region visits malformed face index resource", badResources.length, malformedVisited);
    }

    /**
     * INV-BCMP-09: group-less {@code f} faces open a retained {@code "Default"} group (at EOF or before
     * named groups) whose {@code drawMode} matches every face's UV emission and whose
     * {@code glDrawingMode} matches face arity. Visits its three listed regions.
     */
    @Pins("INV-BCMP-09")
    @Regions(of = "INV-BCMP-09", value = {"Default untextured faces", "Default textured faces", "Default before named group"})
    @RedWitness(member = "WavefrontObject#loadObjModel",
            at = "currentGroupObject = new GroupObject(\"Default\");",
            replacedBy = "currentGroupObject = new GroupObject(\"Fallback\");",
            fails = "INV-BCMP-09 group names and face counts match OBJ", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#addCompletedGroup",
            at = "group.drawMode = DefaultVertexFormats.POSITION_NORMAL;",
            replacedBy = "group.drawMode = DefaultVertexFormats.POSITION_TEX_NORMAL;",
            fails = "INV-BCMP-09 drawMode matches every face UV emission", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#parseFace",
            at = "if (tokens.length == 3) {",
            replacedBy = "if (tokens.length == 5) {",
            fails = "INV-BCMP-09 glDrawingMode matches face arity", on = "2026-12-22")
    @Test
    public void implicitDefaultGroupLoadsWithMatchingFormatAndDrawingMode() throws Exception {
        List<String[]> cases = new ArrayList<>();
        cases.add(new String[]{"Default untextured faces",
                "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\nf 2 1 3\n"});
        cases.add(new String[]{"Default untextured faces",
                "v 0 0 0\nv 1 0 0\nv 0 1 0\nvn 0 0 1\nf 1//1 2//1 3//1\n"});
        cases.add(new String[]{"Default untextured faces",
                "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf 1 2 3 4\n"});
        cases.add(new String[]{"Default textured faces",
                "v 0 0 0\nv 1 0 0\nv 0 1 0\nvt 0.1 0.2\nvt 0.8 0.2\nvt 0.1 0.8\nvn 0 0 1\nf 1/1/1 2/2/1 3/3/1\n"});
        cases.add(new String[]{"Default textured faces",
                "v 0 0 0\nv 1 0 0\nv 0 1 0\nvt 0.1 0.2\nvt 0.8 0.2\nvt 0.1 0.8\nf 1/1 2/2 3/3\n"});
        cases.add(new String[]{"Default before named group",
                "v 0 0 0\nv 1 0 0\nv 0 1 0\nvt 0.1 0.2\nvt 0.8 0.2\nvt 0.1 0.8\n"
                        + "f 1 2 3\no Tail\nf 1/1 2/2 3/3\n"});

        Map<String, Integer> visits = new LinkedHashMap<>();
        for (String[] c : cases) {
            String region = c[0];
            String text = c[1];
            if (!visits.containsKey(region)) {
                visits.put(region, 0);
            }
            ObjSpec spec = oracleOf(text);
            WavefrontObject model = null;
            String loadError = null;
            try {
                model = parseObj("groupless.obj", text);
            } catch (Exception e) {
                loadError = e.toString();
            }
            assertTrue("INV-BCMP-09 group names and face counts match OBJ" + " (" + region + ") " + loadError,
                    loadError == null && model != null);
            assertGroupContract(model, spec,
                    "INV-BCMP-09 group names and face counts match OBJ",
                    "INV-BCMP-09 drawMode matches every face UV emission",
                    "INV-BCMP-09 glDrawingMode matches face arity");
            visits.put(region, visits.get(region) + 1);
        }

        assertEquals("INV-BCMP-09 region visits Default untextured faces",
                Integer.valueOf(3), visits.get("Default untextured faces"));
        assertEquals("INV-BCMP-09 region visits Default textured faces",
                Integer.valueOf(2), visits.get("Default textured faces"));
        assertEquals("INV-BCMP-09 region visits Default before named group",
                Integer.valueOf(1), visits.get("Default before named group"));
    }

    /**
     * INV-BCMP-09: mixed-UV groups and groups sharing file-wide {@code vt} declarations keep
     * {@code drawMode} identical to what every face emits, preserve textured faces' UVs, give
     * fallback {@code (0,0)} UVs to UV-less faces of a textured group, and never drop faces.
     */
    @Pins("INV-BCMP-09")
    @Regions(of = "INV-BCMP-09", value = {"mixed UV group", "named groups across shared vt header"})
    @RedWitness(member = "WavefrontObject#addCompletedGroup",
            at = "groupObjects.add(group);",
            replacedBy = "",
            fails = "INV-BCMP-09 mixed group faces all retained", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#addCompletedGroup",
            at = "if (anyTexturedFace) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-BCMP-09 mixed/named drawMode matches faces", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#addCompletedGroup",
            at = "face.textureCoordinates = defaultTextureCoordinates(face.vertices.length);",
            replacedBy = "",
            fails = "INV-BCMP-09 mixed/named drawMode matches faces", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#defaultTextureCoordinates",
            at = "new TextureCoordinate(0F, 0F)",
            replacedBy = "new TextureCoordinate(1F, 1F)",
            fails = "INV-BCMP-09 mixed group UV fill is zero and keeps UVs", on = "2026-12-22")
    @Test
    public void namedAndMixedGroupsKeepDrawModeConsistentWithEveryFace() throws Exception {
        String mixedText = "v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                + "vt 0.2 0.25\nvt 0.8 0.25\nvt 0.2 0.75\no Mix\n"
                + "f 1/1 2/2 3/3\nf 1 3 2\n";
        String sharedHeaderText = "v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                + "vt 0.1 0.2\nvt 0.9 0.2\nvt 0.1 0.8\n"
                + "g PlainAfterHeader\nf 1 2 3\ng TexturedAfterPlain\nf 1/1 2/2 3/3\ng PlainAgain\nf 2 3 1\n";
        String[] texts = {mixedText, sharedHeaderText};
        String[] regions = {"mixed UV group", "named groups across shared vt header"};

        Map<String, Integer> visits = new LinkedHashMap<>();
        visits.put(regions[0], 0);
        visits.put(regions[1], 0);

        for (int c = 0; c < texts.length; c++) {
            String text = texts[c];
            ObjSpec spec = oracleOf(text);
            WavefrontObject model = null;
            String loadError = null;
            try {
                model = parseObj("group-formats.obj", text);
            } catch (Exception e) {
                loadError = e.toString();
            }
            assertTrue("INV-BCMP-09 mixed group faces all retained" + " " + loadError,
                    loadError == null && model != null);
            assertGroupContract(model, spec,
                    "INV-BCMP-09 mixed group faces all retained",
                    "INV-BCMP-09 mixed/named drawMode matches faces",
                    "INV-BCMP-09 mixed/named drawMode matches faces");

            assertFallbackAndOriginalUvs(model, spec, regions[c]);

            visits.put(regions[c], visits.get(regions[c]) + 1);
        }

        assertEquals("INV-BCMP-09 region visits", Integer.valueOf(1), visits.get("mixed UV group"));
        assertEquals("INV-BCMP-09 region visits", Integer.valueOf(1), visits.get("named groups across shared vt header"));
    }

    /**
     * INV-BCMP-10: every packaged {@code .obj} under both main resource roots loads without throwing
     * with its own groups, face counts and vertices intact and consistent per-group formats. Sweeps
     * the whole corpus (arrival floor above 40 files, every declared namespace region visited).
     */
    @Pins("INV-BCMP-10")
    @Regions(of = "INV-BCMP-10", value = {"stellurgy OBJ assets", "libvulpes OBJ assets", "valkyrienskies OBJ assets"})
    @RedWitness(member = "WavefrontObject#addCompletedGroup",
            at = "groupObjects.add(group);",
            replacedBy = "",
            fails = "INV-BCMP-10 groups faces and vertices match OBJ", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#loadObjModel",
            at = "vertices.add(vertex);",
            replacedBy = "",
            fails = "INV-BCMP-10 groups faces and vertices match OBJ", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#addCompletedGroup",
            at = "group.drawMode = DefaultVertexFormats.POSITION_NORMAL;",
            replacedBy = "group.drawMode = DefaultVertexFormats.POSITION_TEX_NORMAL;",
            fails = "INV-BCMP-10 drawMode and glDrawingMode match faces", on = "2026-12-22")
    @RedWitness(member = "WavefrontObject#parseFace",
            at = "if (tokens.length == 3) {",
            replacedBy = "if (tokens.length == 5) {",
            fails = "INV-BCMP-10 drawMode and glDrawingMode match faces", on = "2026-12-22")
    @Test
    public void everyPackagedObjLoadsWithItsGroupsAndConsistentFormats() throws Exception {
        Path mainRoot = Paths.get("src/main/resources");
        Path vsRoot = Paths.get("valkyrienskies/src/main/resources");
        assertTrue("arrangement: resource roots are directories: " + Paths.get("").toAbsolutePath(),
                Files.isDirectory(mainRoot) && Files.isDirectory(vsRoot));

        List<Path> files = new ArrayList<>();
        List<Path> rootsOfFiles = new ArrayList<>();
        for (Path root : new Path[]{mainRoot, vsRoot}) {
            List<Path> found = new ArrayList<>();
            try (Stream<Path> walk = Files.walk(root)) {
                for (Object o : (Iterable<Path>) walk::iterator) {
                    Path p = (Path) o;
                    if (Files.isRegularFile(p) && p.getFileName().toString().endsWith(".obj")) {
                        found.add(p);
                    }
                }
            }
            found.sort((a, b) -> a.toString().compareTo(b.toString()));
            files.addAll(found);
            for (int i = 0; i < found.size(); i++) {
                rootsOfFiles.add(root);
            }
        }

        Map<String, Integer> expectedPerRegion = new LinkedHashMap<>();
        expectedPerRegion.put("stellurgy OBJ assets", 0);
        expectedPerRegion.put("libvulpes OBJ assets", 0);
        expectedPerRegion.put("valkyrienskies OBJ assets", 0);
        for (int i = 0; i < files.size(); i++) {
            String region = regionOfPackagedObj(rootsOfFiles.get(i), files.get(i));
            assertTrue("arrangement: packaged OBJ belongs to a declared region: " + files.get(i), region != null);
            expectedPerRegion.put(region, expectedPerRegion.get(region) + 1);
        }
        // Sweep arrival floor: src/main/resources alone holds more than 40 .obj assets, so a partial
        // or empty scan cannot pass. This floor never caps the sweep; it only rejects a missed scan.
        assertTrue("arrangement: packaged OBJ corpus exceeds floor 40 (found " + files.size() + ")",
                files.size() > 40);

        Map<String, Integer> visited = new LinkedHashMap<>();
        for (String region : expectedPerRegion.keySet()) {
            visited.put(region, 0);
        }

        for (int i = 0; i < files.size(); i++) {
            Path file = files.get(i);
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            ObjSpec spec = oracleOf(text);
            WavefrontObject model = null;
            String loadError = null;
            try {
                model = new WavefrontObject(file.toString(), Files.newInputStream(file));
            } catch (Exception e) {
                loadError = e.toString();
            }
            assertTrue("INV-BCMP-10 groups faces and vertices match OBJ" + ": load of " + file + " failed with " + loadError,
                    loadError == null && model != null);
            assertGroupContract(model, spec,
                    "INV-BCMP-10 groups faces and vertices match OBJ",
                    "INV-BCMP-10 drawMode and glDrawingMode match faces",
                    "INV-BCMP-10 drawMode and glDrawingMode match faces");

            String region = regionOfPackagedObj(rootsOfFiles.get(i), file);
            visited.put(region, visited.get(region) + 1);
        }

        for (String region : expectedPerRegion.keySet()) {
            assertEquals("INV-BCMP-10 region arrival " + region,
                    expectedPerRegion.get(region).intValue(), visited.get(region).intValue());
        }
    }

    /** Named verifier of the per-group draw-format and primitive-mode law across a parsed model. */
    private static void assertGroupContract(WavefrontObject model, ObjSpec spec,
                                            String groupsMsg, String drawMsg, String glMsg) {
        assertTrue(groupsMsg + ": model/groupObjects present", model != null && model.groupObjects != null);
        assertTrue(groupsMsg + ": group count " + model.groupObjects.size() + " vs OBJ " + spec.groups.size(),
                model.groupObjects.size() == spec.groups.size());
        assertTrue(groupsMsg + ": vertex count " + model.vertices.size() + " vs OBJ " + spec.vertexLines,
                model.vertices.size() == spec.vertexLines);

        for (int i = 0; i < spec.groups.size(); i++) {
            GroupObject group = model.groupObjects.get(i);
            GroupSpec expected = spec.groups.get(i);
            assertTrue(groupsMsg + ": group " + i + " name/faces differ from OBJ",
                    group != null && group.faces != null
                            && expected.name.equals(group.name) && group.faces.size() == expected.faceCount);
        }

        for (int i = 0; i < spec.groups.size(); i++) {
            GroupObject group = model.groupObjects.get(i);
            GroupSpec expected = spec.groups.get(i);
            VertexFormat expectedFormat = expected.texturedFaceCount > 0
                    ? DefaultVertexFormats.POSITION_TEX_NORMAL : DefaultVertexFormats.POSITION_NORMAL;
            boolean formatOk = group.drawMode != null && group.drawMode == expectedFormat;
            if (formatOk) {
                for (Face face : group.faces) {
                    boolean emitsTex = face.textureCoordinates != null && face.textureCoordinates.length > 0;
                    boolean declaresTex = group.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
                    if (emitsTex != declaresTex) {
                        formatOk = false;
                        break;
                    }
                    if (face.textureCoordinates != null && face.vertices != null
                            && face.textureCoordinates.length != face.vertices.length) {
                        formatOk = false;
                        break;
                    }
                }
            }
            assertTrue(drawMsg + ": group " + group.name, formatOk);
        }

        for (int i = 0; i < spec.groups.size(); i++) {
            GroupObject group = model.groupObjects.get(i);
            GroupSpec expected = spec.groups.get(i);
            if (expected.faceCount > 0) {
                int expectedMode = expected.arityOfFirstFace == 4 ? GL11.GL_QUADS : GL11.GL_TRIANGLES;
                assertTrue(glMsg + ": group " + group.name + " glDrawingMode " + group.glDrawingMode,
                        group.glDrawingMode != -1 && group.glDrawingMode == expectedMode);
            }
        }
    }

    /**
     * Independent line oracle over OBJ text: {@code o}/{@code g} start a named group in order, {@code f}
     * belongs to the most recent group (or opens {@code "Default"} if none has been opened), and a face
     * token carries a texture index when its syntax is digits/digits or digits/digits/digits.
     */
    private static ObjSpec oracleOf(String text) {
        ObjSpec spec = new ObjSpec();
        GroupSpec current = null;
        List<float[]> parsedVt = new ArrayList<>();

        for (String raw : text.split("\n", -1)) {
            String line = raw.replaceAll("\\s+", " ").trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("vn ")) {
                continue;
            } else if (line.startsWith("v ")) {
                spec.vertexLines++;
            } else if (line.startsWith("vt ")) {
                spec.texCoordLines++;
                String[] parts = line.substring(3).split(" ");
                float u = Float.parseFloat(parts[0]);
                float v = 1.0F - Float.parseFloat(parts[1]);
                parsedVt.add(new float[]{u, v});
            } else if (line.startsWith("o ") || line.startsWith("g ")) {
                current = new GroupSpec(line.substring(2).trim());
                spec.groups.add(current);
            } else if (line.startsWith("f ")) {
                if (current == null) {
                    current = new GroupSpec("Default");
                    spec.groups.add(current);
                }
                String[] tokens = line.substring(2).trim().split(" ");
                if (current.arityOfFirstFace == -1) {
                    current.arityOfFirstFace = tokens.length;
                }
                current.faceCount++;
                boolean faceHasTexture = true;
                for (String token : tokens) {
                    if (!token.matches("\\d+/\\d+(/\\d+)?")) {
                        faceHasTexture = false;
                    }
                }
                if (faceHasTexture) {
                    current.texturedFaceCount++;
                    float[] uvs = new float[tokens.length * 2];
                    for (int t = 0; t < tokens.length; t++) {
                        String[] sub = tokens[t].split("/");
                        int vtIndex = Integer.parseInt(sub[1]);
                        float[] uv = parsedVt.get(vtIndex - 1);
                        uvs[t * 2] = uv[0];
                        uvs[t * 2 + 1] = uv[1];
                    }
                    current.originalUvsByFace.add(uvs);
                } else {
                    current.originalUvsByFace.add(null);
                }
            }
        }
        return spec;
    }

    private static boolean hasHeaderOnlyTextureCoordinates(String text) {
        boolean sawTextureCoordinate = false;
        boolean sawGroupOrFace = false;
        for (String raw : text.split("\n", -1)) {
            String line = raw.trim();
            if (line.startsWith("vt ")) {
                if (sawGroupOrFace) {
                    return false;
                }
                sawTextureCoordinate = true;
            } else if (line.startsWith("g ") || line.startsWith("o ") || line.startsWith("f ")) {
                sawGroupOrFace = true;
            }
        }
        return sawTextureCoordinate;
    }

    private static void assertFallbackAndOriginalUvs(WavefrontObject model, ObjSpec spec, String region) {
        for (int i = 0; i < spec.groups.size(); i++) {
            GroupObject group = model.groupObjects.get(i);
            GroupSpec expectedGroup = spec.groups.get(i);
            for (int f = 0; f < expectedGroup.originalUvsByFace.size(); f++) {
                Face face = group.faces.get(f);
                float[] original = expectedGroup.originalUvsByFace.get(f);
                if (original != null) {
                    assertTrue("INV-BCMP-09 mixed group UV fill is zero and keeps UVs: textured UV lost in "
                            + region + " group " + group.name + " face " + f, matchesUvs(face, original));
                } else if (group.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL) {
                    float[] zeros = new float[face.vertices.length * 2];
                    assertTrue("INV-BCMP-09 mixed group UV fill is zero and keeps UVs: fallback UV not zero in "
                            + region + " group " + group.name + " face " + f, matchesUvs(face, zeros));
                }
            }
        }
    }

    private static boolean matchesUvs(Face face, float[] expectedUvPairs) {
        if (face.textureCoordinates == null || face.textureCoordinates.length * 2 != expectedUvPairs.length) {
            return false;
        }
        for (int i = 0; i < face.textureCoordinates.length; i++) {
            TextureCoordinate tc = face.textureCoordinates[i];
            if (tc == null || Float.compare(tc.u, expectedUvPairs[i * 2]) != 0
                    || Float.compare(tc.v, expectedUvPairs[i * 2 + 1]) != 0) {
                return false;
            }
        }
        return true;
    }

    private static String regionOfPackagedObj(Path root, Path file) {
        String path = root.relativize(file).toString().replace('\\', '/');
        if (path.startsWith("assets/stellurgy/")) {
            return "stellurgy OBJ assets";
        }
        if (path.startsWith("assets/libvulpes/")) {
            return "libvulpes OBJ assets";
        }
        if (path.startsWith("assets/valkyrienskies/")) {
            return "valkyrienskies OBJ assets";
        }
        return null;
    }

    private static WavefrontObject parseObj(String name, String text) throws ModelFormatException {
        return new WavefrontObject(name, new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static boolean hasCauseType(Throwable failure, Class<? extends Throwable> type) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (type.isInstance(cursor)) {
                return true;
            }
            if (cursor.getCause() == cursor) {
                return false;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static String readResourceText(String classpathPath) throws IOException {
        InputStream in = WavefrontParserContractTest.class.getClassLoader().getResourceAsStream(classpathPath);
        if (in == null) {
            throw new IOException("missing test resource " + classpathPath);
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
