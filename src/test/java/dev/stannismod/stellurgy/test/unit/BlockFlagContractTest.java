package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.BlockFlagCheck;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Pins INV-BLK-09 (non-full-cube world model {@code Block} flags law and its static checker) without
 * booting Minecraft or touching mod singletons. Geometry methods feed pure model/OBJ maps; flag methods
 * feed pure Java-source maps into {@link BlockFlagCheck}; corpus method reads the repository's real
 * blockstates, models and Java sources through {@link BlockFlagCheck#corpusProblems()}.
 */
public class BlockFlagContractTest {

    @Test
    @Pins("INV-BLK-09")
    @Regions(of = "INV-BLK-09", value = {"corpus non-cube flags clean"})
    @RedWitness(
            member = "BlockAdminEnergySource#isOpaqueCube",
            note = "clean-tree reproduction before any non-cube Block flag edit: corpusNonCubeBlocksCarryNonCubeFlags ran BlockFlagCheck.corpusProblems() on the unmodified tree and failed on 165 non-cube flag violations across 81 non-cube blockstates (28 with isOpaqueCube=true also carrying isFullCube=true, lightOpacity=255 and doesSideBlockRendering=true, plus 53 with isOpaqueCube=false still carrying isFullCube=true)",
            fails = "java.lang.AssertionError: INV-BLK-09 violations (165): affs:admin_energy_source (cls "
                    + "BlockAdminEnergySource, AFFS initContent "
                    + "src/main/java/dev/stannismod/stellurgy/affs/AdvancedForceFieldSystem.java:193 BLOCK_ADMIN_ENERGY_SOURCE, "
                    + "non-cube models [affs:block/admin_energy_source]): doesSideBlockRendering resolves to true (expected "
                    + "false) | affs:admin_energy_source (cls BlockAdminEnergySource, AFFS initContent "
                    + "src/main/java/dev/stannismod/stellurgy/affs/AdvancedForceFieldSystem.java:193 BLOCK_ADMIN_ENERGY_SOURCE, "
                    + "non-cube models [affs:block/admin_energy_source]): isFullCube resolves to true (expected false) | "
                    + "affs:admin_energy_source (cls BlockAdminEnergySource, AFFS initContent "
                    + "src/main/java/dev/stannismod/stellurgy/affs/AdvancedForceFieldSystem.java:193 BLOCK_ADMIN_ENERGY_SOURCE, "
                    + "non-cube models [affs:block/admin_energy_source]): isOpaqueCube resolves to true (expected false) | "
                    + "affs:admin_energy_source (cls BlockAdminEnergySource, AFFS initContent "
                    + "src/main/java/dev/stannismod/stellurgy/affs/AdvancedForceFieldSystem.java:193 BLOCK_ADMIN_ENERGY_SOURCE, "
                    + "non-cube models [affs:block/admin_energy_source]): lightOpacity resolves to 255 (expected 0) | "
                    + "affs:containment_unit (cls BlockContainmentUnit, AFFS initContent "
                    + "src/main/java/dev/stannismod/stellurgy/affs/AdvancedForceFieldSystem.java:196 BLOCK_CONTAINMENT_UNIT, "
                    + "non-cube models [affs:block/containment_unit_tier0, affs:block/containment_unit_tier1, "
                    + "affs:block/containment_unit_tier2, affs:block/containment_unit_tier3]): doesSideBlockRendering resolves "
                    + "to true (expected false) | affs:containment_unit (cls BlockContainmentUnit, AFFS initContent "
                    + "src/main/java/dev/stannismod/stellurgy/affs/AdvancedForceFieldSystem.java:196 BLOCK_CONTAINMENT_UNIT, "
                    + "non-cube models [affs:block/containment_unit_tier0, affs:block/containment_unit_tier1, "
                    + "affs:block/containment_unit_tier2, affs:block/containment_unit_tier3]): isFullCube resolves to true "
                    + "(expected false) | ... and 159 more",
            on = "2026-12-26")
    public void corpusNonCubeBlocksCarryNonCubeFlags() throws IOException {
        long counted = 0;
        for (String root : new String[]{"src/main/resources/assets", "valkyrienskies/src/main/resources/assets"}) {
            Path assets = Paths.get(root);
            assertTrue("assets directory must exist for corpus floor: " + assets, Files.isDirectory(assets));
            Stream<Path> stream = Files.walk(assets);
            try {
                for (java.util.Iterator<Path> it = stream.iterator(); it.hasNext(); ) {
                    Path p = it.next();
                    if (Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json")
                            && p.getParent() != null && "blockstates".equals(p.getParent().getFileName().toString())) {
                        counted++;
                    }
                }
            } finally {
                stream.close();
            }
        }
        assertTrue("INV-BLK-09 corpus floor: expected at least 150 blockstate JSONs, counted " + counted,
                counted >= 150);

        List<String> problems = BlockFlagCheck.corpusProblems();
        assertTrue("INV-BLK-09 violations (" + problems.size() + "): " + preview(problems, 6), problems.isEmpty());
    }

    @Test
    @Pins("INV-BLK-09")
    @Regions(of = "INV-BLK-09", value = {"non-cube geometry criterion"})
    @RedWitness(
            member = "BlockFlagCheck#elementsArrayFormsFullCube",
            note = "planted in BlockFlagCheck.elementsArrayFormsFullCube outer face-fill loop: replaced if (!coveredByAnyObb(pt, obbs)) with if (u < 0 && !coveredByAnyObb(pt, obbs)) so outer face holes no longer make a model non-cube; only fullCubeGeometryCriterionCountsBoundsSubcellsAndFaces reddened (Tests run: 5, Failures: 1, log logs/task728-stage2-witness-break1-facefill.log); reverted afterwards (BlockFlagCheck SHA-256 restored)",
            fails = "java.lang.AssertionError: edge cage with inner core covering all 64 subcell centres and bounds 0..16 must be non-cube by face fill",
            on = "2026-12-26")
    public void fullCubeGeometryCriterionCountsBoundsSubcellsAndFaces() {
        Map<String, String> models = new TreeMap<>();
        models.put("test:block/solid", "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16]}]}");
        assertTrue("solid 16-cube must be full-cube", BlockFlagCheck.elementsFormFullCube(models, "test:block/solid"));

        models.put("test:block/narrow", "{\"elements\":[{\"from\":[1,0,0],\"to\":[15,16,16]}]}");
        assertFalse("partial outer bounds must be non-cube", BlockFlagCheck.elementsFormFullCube(models, "test:block/narrow"));

        String edgeBars = edgeBarsJson();
        models.put("test:block/edges_only", "{\"elements\":[" + edgeBars + "]}");
        assertFalse("edge-only frame with bounds 0..16 and occ64=0 must be non-cube",
                BlockFlagCheck.elementsFormFullCube(models, "test:block/edges_only"));

        models.put("test:block/cage_with_core",
                "{\"elements\":[" + edgeBars + ",{\"from\":[1.8,1.8,1.8],\"to\":[14.2,14.2,14.2]}]}");
        assertFalse("edge cage with inner core covering all 64 subcell centres and bounds 0..16 must be non-cube by face fill",
                BlockFlagCheck.elementsFormFullCube(models, "test:block/cage_with_core"));

        models.put("minecraft:block/cube_all", "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16]}]}");
        models.put("test:block/child_domainless_parent", "{\"parent\":\"block/cube_all\"}");
        assertTrue("domainless parent block/cube_all must resolve in minecraft domain and inherit elements",
                BlockFlagCheck.elementsFormFullCube(models, "test:block/child_domainless_parent"));

        models.put("test:block/child_replaces_elements",
                "{\"parent\":\"block/cube_all\",\"elements\":[{\"from\":[0,0,0],\"to\":[16,8,16]}]}");
        assertFalse("child elements must replace parent full-cube elements",
                BlockFlagCheck.elementsFormFullCube(models, "test:block/child_replaces_elements"));

        models.put("test:block/cyc_a", "{\"parent\":\"test:block/cyc_b\"}");
        models.put("test:block/cyc_b", "{\"parent\":\"test:block/cyc_a\"}");
        try {
            BlockFlagCheck.elementsFormFullCube(models, "test:block/cyc_a");
            fail("parent cycle must throw IllegalArgumentException, not pass or silently return");
        } catch (IllegalArgumentException expected) {
            assertTrue("cycle refusal message names cycle: " + expected.getMessage(),
                    String.valueOf(expected.getMessage()).contains("cycle"));
        }

        assertTrue("closed unit .obj cube must be full-cube", BlockFlagCheck.objFormsFullCube(unitObjCube()));
        assertFalse("half-width .obj box must be non-cube", BlockFlagCheck.objFormsFullCube(halfWidthObjCube()));
    }

    @Test
    @Pins("INV-BLK-09")
    @Regions(of = "INV-BLK-09", value = {"non-cube flags refusal"})
    @RedWitness(
            member = "BlockFlagCheck#flagProblemsWithClasses",
            note = "planted in BlockFlagCheck.flagProblemsWithClasses isFullCube refusal: replaced if (!\"false\".equals(full)) with if (!\"false\".equals(full) && full.isEmpty()) so a non-cube class with isFullCube=true alone was accepted; only nonCubeFlagOffendersAreRefused reddened (Tests run: 5, Failures: 1, log logs/task728-stage2-witness-break2-isfullcube.log); reverted afterwards (BlockFlagCheck SHA-256 restored)",
            fails = "java.lang.AssertionError: non-cube class whose only wrong flag is isFullCube=true must be refused",
            on = "2026-12-26")
    public void nonCubeFlagOffendersAreRefused() {
        List<String> plain = BlockFlagCheck.flagProblems("plain", javaMap("PlainBad", plainBlockSource("PlainBad")),
                "PlainBad", false);
        assertTrue("plain Block subclass on non-cube model must be refused", !plain.isEmpty());

        String clean = cleanNonCubeSource("Tweaked");
        String onlyFullWrong = clean.replace(
                "public boolean isFullCube(IBlockState state) { return false; }",
                "public boolean isFullCube(IBlockState state) { return true; }");
        List<String> fullOnly = BlockFlagCheck.flagProblems("fullOnly", javaMap("Tweaked", onlyFullWrong), "Tweaked", false);
        assertTrue("non-cube class whose only wrong flag is isFullCube=true must be refused", fullOnly.isEmpty() == false);

        String loWrong = clean.replace("setLightOpacity(0);", "setLightOpacity(255);");
        assertTrue("non-cube with setLightOpacity(255) overriding isOpaqueCube=false must be refused",
                !BlockFlagCheck.flagProblems("lo255", javaMap("Tweaked", loWrong), "Tweaked", false).isEmpty());

        String loExpr = clean.replace("setLightOpacity(0);", "setLightOpacity(opacityArg());")
                .replace("public Tweaked(Material m)", "private int opacityArg() { return 0; }\n    public Tweaked(Material m)");
        assertTrue("non-cube with non-literal setLightOpacity argument must be refused (fail closed)",
                !BlockFlagCheck.flagProblems("loExpr", javaMap("Tweaked", loExpr), "Tweaked", false).isEmpty());

        String opqState = clean.replace("return false; }\n    public boolean isFullCube",
                "return state.getValue(ON); }\n    public boolean isFullCube")
                .replace("public class Tweaked extends Block {",
                        "public class Tweaked extends Block {\n    public static final net.minecraft.block.properties.PropertyBool ON = null;");
        assertTrue("non-cube with state-dependent isOpaqueCube must be refused",
                !BlockFlagCheck.flagProblems("opqState", javaMap("Tweaked", opqState), "Tweaked", false).isEmpty());

        String dsbrWrong = clean.replace(
                "public boolean doesSideBlockRendering(IBlockState state, net.minecraft.world.IBlockAccess world, net.minecraft.util.math.BlockPos pos, net.minecraft.util.EnumFacing face) { return false; }",
                "public boolean doesSideBlockRendering(IBlockState state, net.minecraft.world.IBlockAccess world, net.minecraft.util.math.BlockPos pos, net.minecraft.util.EnumFacing face) { return true; }");
        assertTrue("non-cube with explicit doesSideBlockRendering=true must be refused",
                !BlockFlagCheck.flagProblems("dsbrTrue", javaMap("Tweaked", dsbrWrong), "Tweaked", false).isEmpty());

        String orphan = "package test;\npublic class OrphanBad extends MissingBaseBlock {}\n";
        assertTrue("broken superclass chain must fail closed",
                !BlockFlagCheck.flagProblems("orphan", javaMap("OrphanBad", orphan), "OrphanBad", false).isEmpty());

        assertTrue("unindexed non-Block class must fail closed",
                !BlockFlagCheck.flagProblems("unknown", Collections.<String, String>emptyMap(), "SomeUnknown", false).isEmpty());

        // End-to-end synthetic non-cube model JSON + class fixture missing isOpaqueCube=false (R12 red control).
        Map<String, String> models = new TreeMap<>();
        models.put("test:block/fixturepart", "{\"elements\":[{\"from\":[0,0,0],\"to\":[8,16,16]}]}");
        assertFalse("synthetic fixture model must genuinely be non-cube",
                BlockFlagCheck.elementsFormFullCube(models, "test:block/fixturepart"));
        Map<String, String> bs = new TreeMap<>();
        bs.put("stellurgy:fixturemachine",
                "{\"forge_marker\":1,\"defaults\":{\"model\":\"test:block/fixturepart\"},\"variants\":{\"normal\":{}}}");
        Map<String, String> javaSources = new TreeMap<>();
        javaSources.put("src/main/java/test/BadFixtureBlock.java", plainBlockSource("BadFixtureBlock"));
        javaSources.put("src/main/java/dev/stannismod/stellurgy/Stellurgy.java", registrationSnippet(
                "blockFixture", "BadFixtureBlock", "fixtureMachine", ""));
        List<String> e2eBad = BlockFlagCheck.corpusProblemsFrom(bs, models, Collections.<String, String>emptyMap(), javaSources);
        assertTrue("end-to-end synthetic non-cube fixture without isOpaqueCube=false must produce corpus violations: " + e2eBad,
                !e2eBad.isEmpty());
        assertTrue("end-to-end violation must name isOpaqueCube defect (not merely an unmapped model): " + e2eBad,
                e2eBad.toString().contains("isOpaqueCube"));

        // Unmapped blockstate fails closed.
        Map<String, String> bsUnmapped = new TreeMap<>();
        bsUnmapped.put("stellurgy:ghostblock",
                "{\"variants\":{\"normal\":{\"model\":\"test:block/fixturepart\"}}}");
        List<String> unmapped = BlockFlagCheck.corpusProblemsFrom(bsUnmapped, models,
                Collections.<String, String>emptyMap(), javaSources);
        assertTrue("unmapped blockstate must fail closed naming its key: " + unmapped,
                unmapped.toString().contains("stellurgy:ghostblock"));

        // Missing model JSON fails closed rather than being treated as full-cube exemption.
        Map<String, String> bsMissingModel = new TreeMap<>();
        bsMissingModel.put("stellurgy:missingmodel",
                "{\"variants\":{\"normal\":{\"model\":\"test:block/does_not_exist\"}}}");
        List<String> missingModel = BlockFlagCheck.corpusProblemsFrom(bsMissingModel, models,
                Collections.<String, String>emptyMap(), javaSources);
        assertTrue("blockstate referencing missing model JSON must fail closed: " + missingModel,
                missingModel.toString().contains("test:block/does_not_exist"));
    }

    @Test
    @Pins("INV-BLK-09")
    @Regions(of = "INV-BLK-09", value = {"clean non-cube flags pass"})
    @RedWitness(
            member = "BlockFlagCheck#resolveLightOpacity",
            note = "planted in BlockFlagCheck.resolveLightOpacity: when a class's constructors do not call setLightOpacity, set lo = null instead of keeping inherited lightOpacity; reddened cleanNonCubeFlagSetsPass (fails text below, at BlockFlagContractTest line 227 in log logs/task728-stage2-witness-break3-lightinherit.log) and also corpusNonCubeBlocksCarryNonCubeFlags on the same root cause (Tests run: 5, Failures: 2); reverted afterwards (BlockFlagCheck SHA-256 restored)",
            fails = "java.lang.AssertionError: minimal non-cube (isOpaqueCube=false, isFullCube=false, no setLightOpacity and no doesSideBlockRendering override -> Block ctor virtual dispatch gives lo=0 and default dsbr=false) must pass: [minimal: lightOpacity resolves to unknown (expected 0)]",
            on = "2026-12-26")
    public void cleanNonCubeFlagSetsPass() {
        Map<String, String> full = javaMap("CleanFull", cleanNonCubeSource("CleanFull"));
        assertTrue("clean non-cube with explicit full flag set and setLightOpacity(0) must pass: "
                        + BlockFlagCheck.flagProblems("cleanFull", full, "CleanFull", false),
                BlockFlagCheck.flagProblems("cleanFull", full, "CleanFull", false).isEmpty());

        String minimal = "package test;\nimport net.minecraft.block.Block;\nimport net.minecraft.block.state.IBlockState;\n"
                + "public class MinimalClean extends Block {\n"
                + "  public MinimalClean() { super(null); }\n"
                + "  public boolean isOpaqueCube(IBlockState state) { return false; }\n"
                + "  public boolean isFullCube(IBlockState state) { return false; }\n"
                + "}\n";
        assertTrue("minimal non-cube (isOpaqueCube=false, isFullCube=false, no setLightOpacity and no doesSideBlockRendering "
                        + "override -> Block ctor virtual dispatch gives lo=0 and default dsbr=false) must pass: "
                        + BlockFlagCheck.flagProblems("minimal", javaMap("MinimalClean", minimal), "MinimalClean", false),
                BlockFlagCheck.flagProblems("minimal", javaMap("MinimalClean", minimal), "MinimalClean", false).isEmpty());

        Map<String, String> inheritedMap = new TreeMap<>();
        inheritedMap.put("src/main/java/test/BaseNonCube.java", cleanNonCubeSource("BaseNonCube"));
        inheritedMap.put("src/main/java/test/SubNonCube.java",
                "package test;\nimport net.minecraft.block.material.Material;\n"
                        + "public class SubNonCube extends BaseNonCube {\n"
                        + "  public SubNonCube(Material m) { super(m); }\n"
                        + "}\n");
        assertTrue("subclass inheriting non-cube flags and setLightOpacity(0) from base ctor must pass: "
                        + BlockFlagCheck.flagProblems("subInherited", inheritedMap, "SubNonCube", false),
                BlockFlagCheck.flagProblems("subInherited", inheritedMap, "SubNonCube", false).isEmpty());

        // End-to-end clean non-cube fixture passes the whole corpus pipeline with zero problems.
        Map<String, String> models = new TreeMap<>();
        models.put("test:block/cleannoncube", "{\"elements\":[{\"from\":[0,0,0],\"to\":[8,16,16]}]}");
        assertFalse("clean fixture model must genuinely be non-cube",
                BlockFlagCheck.elementsFormFullCube(models, "test:block/cleannoncube"));
        Map<String, String> bs = new TreeMap<>();
        bs.put("stellurgy:cleanmini",
                "{\"forge_marker\":1,\"defaults\":{\"model\":\"test:block/cleannoncube\"},\"variants\":{\"normal\":{}}}");
        Map<String, String> javaSources = new TreeMap<>();
        javaSources.put("src/main/java/test/CleanMiniBlock.java", cleanNonCubeSource("CleanMiniBlock"));
        javaSources.put("src/main/java/dev/stannismod/stellurgy/Stellurgy.java", registrationSnippet(
                "blockClean", "CleanMiniBlock", "cleanMini", ""));
        List<String> cleanCorpus = BlockFlagCheck.corpusProblemsFrom(bs, models,
                Collections.<String, String>emptyMap(), javaSources);
        assertTrue("clean non-cube end-to-end mini-corpus must pass with zero offenders: " + cleanCorpus, cleanCorpus.isEmpty());
    }

    @Test
    @Pins("INV-BLK-09")
    @Regions(of = "INV-BLK-09", value = {"full-cube opaque models pass"})
    @RedWitness(
            member = "BlockFlagCheck#flagProblems",
            note = "planted in BlockFlagCheck.flagProblems: changed early return if (fullCubeGeometry) to if (fullCubeGeometry && className == null) so full-cube classes were subjected to non-cube flag refusals; only fullCubeOpaqueModelsPass reddened (Tests run: 5, Failures: 1, log logs/task728-stage2-witness-break4-fullcubeexempt.log); reverted afterwards (BlockFlagCheck SHA-256 restored)",
            fails = "java.lang.AssertionError: flagProblems with fullCubeGeometry=true must accept isOpaqueCube=true/lightOpacity=255",
            on = "2026-12-26")
    public void fullCubeOpaqueModelsPass() {
        Map<String, String> models = new TreeMap<>();
        models.put("test:block/fullc", "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16]}]}");
        assertTrue("full-cube fixture model must be full-cube", BlockFlagCheck.elementsFormFullCube(models, "test:block/fullc"));

        Map<String, String> javaSources = new TreeMap<>();
        javaSources.put("src/main/java/test/OpaqueCubeBlock.java", plainBlockSource("OpaqueCubeBlock"));
        assertTrue("flagProblems with fullCubeGeometry=true must accept isOpaqueCube=true/lightOpacity=255",
                BlockFlagCheck.flagProblems("fc", javaSources, "OpaqueCubeBlock", true).isEmpty());

        Map<String, String> bs = new TreeMap<>();
        bs.put("stellurgy:opaquefullcube",
                "{\"variants\":{\"normal\":{\"model\":\"test:block/fullc\"},\"inventory\":{\"model\":\"test:block/fullc\"}}}");
        javaSources.put("src/main/java/dev/stannismod/stellurgy/Stellurgy.java", registrationSnippet(
                "blockOpaqueFull", "OpaqueCubeBlock", "opaqueFullCube", ""));
        List<String> problems = BlockFlagCheck.corpusProblemsFrom(bs, models,
                Collections.<String, String>emptyMap(), javaSources);
        assertTrue("full-cube solid model with isOpaqueCube=true must pass end-to-end (legitimate full cube not flagged): "
                + problems, problems.isEmpty());
    }

    // ------------------------------------------------------------------
    // Pure fixture builders
    // ------------------------------------------------------------------

    private static String cleanNonCubeSource(String cls) {
        return "package test;\n"
                + "import net.minecraft.block.Block;\n"
                + "import net.minecraft.block.material.Material;\n"
                + "import net.minecraft.block.state.IBlockState;\n"
                + "public class " + cls + " extends Block {\n"
                + "    public " + cls + "(Material m) { super(m); setLightOpacity(0); }\n"
                + "    public boolean isOpaqueCube(IBlockState state) { return false; }\n"
                + "    public boolean isFullCube(IBlockState state) { return false; }\n"
                + "    public boolean doesSideBlockRendering(IBlockState state, net.minecraft.world.IBlockAccess world, net.minecraft.util.math.BlockPos pos, net.minecraft.util.EnumFacing face) { return false; }\n"
                + "}\n";
    }

    private static String plainBlockSource(String cls) {
        return "package test;\n"
                + "import net.minecraft.block.Block;\n"
                + "import net.minecraft.block.material.Material;\n"
                + "public class " + cls + " extends Block {\n"
                + "    public " + cls + "(Material m) { super(m); }\n"
                + "    public " + cls + "() { super(null); }\n"
                + "}\n";
    }

    private static Map<String, String> javaMap(String cls, String content) {
        Map<String, String> m = new TreeMap<>();
        m.put("src/main/java/test/" + cls + ".java", content);
        return m;
    }

    private static String registrationSnippet(String field, String blockCls, String registryName, String extraFieldInit) {
        return "package dev.stannismod.stellurgy;\n"
                + "import net.minecraft.block.material.Material;\n"
                + "class FixtureRegistrations {\n"
                + "    void registerFixture() {\n"
                + "        StellurgyBlocks." + field + " = new " + blockCls + "(Material.IRON)" + extraFieldInit + ";\n"
                + "        StellurgyBlocks." + field + ".setRegistryName(\"" + registryName + "\");\n"
                + "    }\n"
                + "}\n";
    }

    private static String edgeBarsJson() {
        List<String> bars = new ArrayList<>();
        double[][] ranges = {{0.0, 1.8}, {14.2, 16.0}};
        for (int a = 0; a < 3; a++) {
            int b = (a + 1) % 3;
            int c = (a + 2) % 3;
            for (int ib = 0; ib < 2; ib++) {
                for (int ic = 0; ic < 2; ic++) {
                    double[] lo = new double[3];
                    double[] hi = new double[3];
                    lo[a] = 0.0;
                    hi[a] = 16.0;
                    lo[b] = ranges[ib][0];
                    hi[b] = ranges[ib][1];
                    lo[c] = ranges[ic][0];
                    hi[c] = ranges[ic][1];
                    bars.add("{\"from\":[" + lo[0] + "," + lo[1] + "," + lo[2] + "],\"to\":[" + hi[0] + "," + hi[1] + "," + hi[2] + "]}");
                }
            }
        }
        return joinRaw(",", bars);
    }

    private static String unitObjCube() {
        StringBuilder sb = new StringBuilder();
        sb.append("v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nv 0 0 1\nv 1 0 1\nv 1 1 1\nv 0 1 1\n");
        sb.append("f 1 2 3 4\nf 5 6 7 8\nf 1 2 6 5\nf 3 4 8 7\nf 1 4 8 5\nf 2 3 7 6\n");
        return sb.toString();
    }

    private static String halfWidthObjCube() {
        StringBuilder sb = new StringBuilder();
        sb.append("v 0 0 0\nv 0.5 0 0\nv 0.5 1 0\nv 0 1 0\nv 0 0 1\nv 0.5 0 1\nv 0.5 1 1\nv 0 1 1\n");
        sb.append("f 1 2 3 4\nf 5 6 7 8\nf 1 2 6 5\nf 3 4 8 7\nf 1 4 8 5\nf 2 3 7 6\n");
        return sb.toString();
    }

    private static String preview(List<String> problems, int max) {
        if (problems.isEmpty()) {
            return "(none)";
        }
        StringBuilder sb = new StringBuilder();
        int n = Math.min(problems.size(), max);
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(" | ");
            }
            sb.append(problems.get(i).replace('\n', ' '));
        }
        if (problems.size() > max) {
            sb.append(" | ... and ").append(problems.size() - max).append(" more");
        }
        return sb.toString();
    }

    private static String joinRaw(String sep, List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

}
