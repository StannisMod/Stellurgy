package dev.stannismod.stellurgy.test.unit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.contract.AssetBindingsCheck;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pins static asset, model, blockstate, group-selector and recipe format/binding laws without any
 * Minecraft boot. Corpus tests read {@code src/main/resources} and {@code src/main/java} from the
 * repository checkout plus vanilla assets from the test classpath; planted-defect tests feed
 * synthetic inputs straight into {@link AssetBindingsCheck}'s pure functions. Known pre-existing
 * defects are held only in the explicit reasoned debt maps below, policed in both directions by
 * {@link AssetBindingsCheck#applyDebt}.
 */
public class AssetBindingsContractTest {

    @Test
    @Pins("INV-CLR-45")
    @Regions(of = "INV-CLR-45", value = {"clean bound items"})
    @RedWitness(
            member = "AssetBindingsCheck#itemUnboundProblems",
            note = "disabled unbound problem emission in itemUnboundProblems (if (!boundFields.contains(f)) became if (false)) so unbound items reported clean and listed debt entries looked fixed",
            fails = "java.lang.AssertionError: registered items without ModelLoader bindings outside debt: [item binding " +
                "debt entry no longer violates; delete it from the debt map: itemCarbonDust, item binding debt entry " +
                "no longer violates; delete it from the debt map: ...",
            on = "2026-12-25")
    public void registeredHolderItemsHaveModelBindings() throws Exception {
        File root = repoRoot();
        Map<String, String> javaSources = productionJavaSources(root);
        String stellurgySource = javaSources.get("dev/stannismod/stellurgy/Stellurgy.java");
        String libVulpesSource = javaSources.get("dev/stannismod/stellurgy/libvulpes/LibVulpes.java");
        assertNotNull("Stellurgy.java present in production sources", stellurgySource);
        assertNotNull("libvulpes/LibVulpes.java present in production sources", libVulpesSource);

        Set<String> stellurgyRegistered = AssetBindingsCheck.stellurgyRegisteredItemFields(stellurgySource);
        Set<String> libVulpesRegistered = AssetBindingsCheck.libVulpesRegisteredItemFields(libVulpesSource);
        assertTrue("Stellurgy item setRegistryName registrations found", stellurgyRegistered.contains("itemMemoryCrystal")
                && stellurgyRegistered.contains("itemCarbonDust"));
        assertTrue("LibVulpes registerItem registrations found", libVulpesRegistered.contains("itemLinker")
                && libVulpesRegistered.contains("itemBattery") && libVulpesRegistered.contains("itemHoloProjector"));

        Set<String> registered = new TreeSet<>(stellurgyRegistered);
        registered.addAll(libVulpesRegistered);
        Set<String> bound = AssetBindingsCheck.modelBoundHolderFields(javaSources);
        assertTrue("ModelLoader bindings extracted for Stellurgy items", bound.contains("itemMemoryCrystal")
                && bound.contains("itemSatellitePrimaryFunction"));
        assertTrue("ModelLoader bindings extracted for LibVulpes items", bound.contains("itemLinker"));

        Map<String, List<String>> itemProblems = AssetBindingsCheck.itemUnboundProblems(registered, bound);
        assertEquals("every registered field has an entry in itemUnboundProblems", registered, itemProblems.keySet());
        for (String field : registered) {
            if (bound.contains(field)) {
                assertTrue("model-bound item field must have no binding problem: " + field + " -> " + itemProblems.get(field),
                        itemProblems.get(field).isEmpty());
            }
        }
        List<String> itemFailures = AssetBindingsCheck.applyDebt(itemProblems, itemModelFieldDebt(), "item binding");
        assertTrue("registered items without ModelLoader bindings outside debt: " + itemFailures, itemFailures.isEmpty());

        Set<String> availableAssets = new TreeSet<>();
        loadVanillaAssets(availableAssets, new TreeMap<String, String>());
        addModResourceAssets(root, availableAssets);
        Map<String, List<String>> mrlProblems = AssetBindingsCheck.modelLocationTargetProblems(javaSources, availableAssets);
        assertTrue("literal ModelResourceLocation targets scanned", mrlProblems.containsKey("stellurgy:memorycrystal")
                && mrlProblems.get("stellurgy:memorycrystal").isEmpty());
        List<String> mrlFailures = AssetBindingsCheck.applyDebt(mrlProblems, Collections.<String, String>emptyMap(),
                "ModelResourceLocation target");
        assertTrue("literal ModelResourceLocation targets without an exact-case item model JSON: " + mrlFailures,
                mrlFailures.isEmpty());
    }

    @Test
    @Pins("INV-CLR-45")
    @Regions(of = "INV-CLR-45", value = {"unbound registered item", "missing or case-mismatched model file", "debt ratchet"})
    @RedWitness(
            member = "AssetBindingsCheck#applyDebt",
            note = "replaced the clean-listed debt branch condition (!bad && listed) in applyDebt with false so debt entries whose subjects became clean were no longer refused",
            fails = "java.lang.AssertionError: a listed debt entry whose subject became clean must be refused " +
                "expected:<1> but was:<0>",
            on = "2026-12-25")
    public void itemModelBindingCheckerRefusesUnboundAndBadPaths() throws Exception {
        Set<String> registered = new TreeSet<>(Arrays.asList("itemA", "itemB", "itemGhost"));
        Set<String> bound = Collections.singleton("itemA");
        Map<String, List<String>> unbound = AssetBindingsCheck.itemUnboundProblems(registered, bound);
        assertTrue(unbound.get("itemA").isEmpty());
        assertFalse(unbound.get("itemB").isEmpty());
        assertFalse(unbound.get("itemGhost").isEmpty());

        List<String> unlisted = AssetBindingsCheck.applyDebt(unbound, Collections.<String, String>emptyMap(), "item binding");
        assertEquals("only the two unbound items fail when debt is empty", 2, unlisted.size());
        assertTrue(anyContains(unlisted, "itemB") && anyContains(unlisted, "itemGhost"));

        Map<String, String> debt = new LinkedHashMap<>();
        debt.put("itemB", "known omission awaiting a model line");
        debt.put("itemGhost", "known omission awaiting a model line");
        assertTrue("listed unbound items with reasons pass", AssetBindingsCheck.applyDebt(unbound, debt, "item binding").isEmpty());

        assertTrue("clean actual and empty debt agree",
                AssetBindingsCheck.applyDebt(singleEntry("k1", Collections.<String>emptyList()),
                        Collections.<String, String>emptyMap(), "unit").isEmpty());
        List<String> newBad = AssetBindingsCheck.applyDebt(singleEntry("k1", Collections.singletonList("broken")),
                Collections.<String, String>emptyMap(), "unit");
        assertEquals("an unlisted violation must be refused", 1, newBad.size());
        assertTrue(newBad.get(0).contains("k1") && newBad.get(0).contains("broken"));
        assertTrue("stale debt naming an unscanned subject fails",
                !AssetBindingsCheck.applyDebt(new TreeMap<String, List<String>>(), singleStringEntry("gone", "reason"), "unit").isEmpty());
        List<String> cleanListed = AssetBindingsCheck.applyDebt(singleEntry("k1", Collections.<String>emptyList()),
                singleStringEntry("k1", "reason"), "unit");
        assertEquals("a listed debt entry whose subject became clean must be refused", 1, cleanListed.size());
        assertTrue("listed but clean entry must demand deletion: " + cleanListed, cleanListed.get(0).contains("no longer violates"));
        List<String> blankReason = AssetBindingsCheck.applyDebt(singleEntry("k1", Collections.singletonList("broken")),
                singleStringEntry("k1", "   "), "unit");
        assertEquals("a debt entry with a blank reason must be refused", 1, blankReason.size());
        assertTrue(blankReason.get(0).contains("empty reason"));

        Map<String, String> syntheticJava = new LinkedHashMap<>();
        syntheticJava.put("src/Synthetic.java",
                "class Synthetic {\n"
                        + "  void bind() {\n"
                        + "    ModelLoader.setCustomModelResourceLocation(StellurgyItems.itemFirst, 0, new ModelResourceLocation(\"d:x\", \"inventory\"));\n"
                        + "    // ModelLoader.setCustomModelResourceLocation(StellurgyItems.itemInComment, 0, new ModelResourceLocation(\"d:y\", \"inventory\"));\n"
                        + "    ModelLoader.setCustomMeshDefinition(LibVulpesItems.itemLinker, new ItemMeshDefinition() {});\n"
                        + "  }\n"
                        + "  void setCustomModelResourceLocation(int a, String b) {}\n"
                        + "}\n");
        Set<String> extractedBound = AssetBindingsCheck.modelBoundHolderFields(syntheticJava);
        assertEquals("first-arg holder fields from real calls only", new TreeSet<>(Arrays.asList("itemFirst", "itemLinker")),
                extractedBound);

        Set<String> availableAssets = new TreeSet<>(Arrays.asList(
                "assets/stellurgy/models/item/good.json",
                "assets/stellurgy/models/item/MixedCase.json"));
        Map<String, String> mrlSources = new LinkedHashMap<>();
        mrlSources.put("src/Mrl.java",
                "class Mrl {\n"
                        + "  void m() {\n"
                        + "    ModelLoader.setCustomModelResourceLocation(StellurgyItems.itemA, 0, new ModelResourceLocation(\"stellurgy:good\", \"inventory\"));\n"
                        + "    ModelLoader.setCustomModelResourceLocation(StellurgyItems.itemA, 0, new ModelResourceLocation(\"stellurgy:good#inventory\", \"inventory\"));\n"
                        + "    ModelLoader.setCustomModelResourceLocation(StellurgyItems.itemA, 0, new ModelResourceLocation(\"stellurgy:mixedcase\", \"inventory\"));\n"
                        + "    ModelLoader.setCustomModelResourceLocation(StellurgyItems.itemA, 0, new ModelResourceLocation(\"absent\", \"inventory\"));\n"
                        + "  }\n"
                        + "}\n");
        Map<String, List<String>> mrlProblems = AssetBindingsCheck.modelLocationTargetProblems(mrlSources, availableAssets);
        assertTrue("plain literal present", mrlProblems.get("stellurgy:good").isEmpty());
        assertTrue("variant suffix stripped before models/item lookup",
                mrlProblems.get("stellurgy:good#inventory").isEmpty());
        assertFalse("case-mismatched model filename must fail like a case-sensitive jar lookup",
                mrlProblems.get("stellurgy:mixedcase").isEmpty());
        assertFalse("domainless ModelResourceLocation defaults to minecraft domain and fails when absent",
                mrlProblems.get("absent").isEmpty());
        List<String> mrlRatchet = AssetBindingsCheck.applyDebt(mrlProblems, Collections.<String, String>emptyMap(),
                "ModelResourceLocation target");
        assertEquals("exactly the two missing targets fail through the debt gate", 2, mrlRatchet.size());
    }

    @Test
    @Pins("INV-CLR-46")
    @Regions(of = "INV-CLR-46", value = {"clean corpus"})
    @RedWitness(
            member = "AssetBindingsCheck#modelProblems",
            note = "inverted the direct-texture membership check in modelProblems from !idx.availableAssets().contains(assetPath) to idx.availableAssets().contains(assetPath) so existing PNGs were reported missing",
            fails = "java.lang.AssertionError: model JSON format/binding violations outside debt: [model debt entry no " +
                "longer violates; delete it from the debt map: stellurgy:models/item/advrocketmotor.json, model debt " +
                "entry no longer violates; delete it from the debt map: ...",
            on = "2026-12-25")
    public void packagedModelsBlockstatesAndTexturesBind() throws Exception {
        File root = repoRoot();
        assertEquals("minecraft:block/cube_all", AssetBindingsCheck.modelKey("minecraft", "models/block/cube_all.json"));
        assertEquals("minecraft:models/block/cube_all.json", AssetBindingsCheck.modelLabel("minecraft:block/cube_all"));

        Set<String> availableAssets = new TreeSet<>();
        Map<String, String> referenceModels = new TreeMap<>();
        loadVanillaAssets(availableAssets, referenceModels);
        addModResourceAssets(root, availableAssets);
        assertTrue("vanilla model asset visible to static lookup",
                availableAssets.contains("assets/minecraft/models/item/generated.json"));
        assertTrue("vanilla item/generated model loaded as reference model",
                referenceModels.containsKey("minecraft:item/generated"));

        Map<String, String> checkedModels = new TreeMap<>();
        Path resources = new File(root, "src/main/resources").toPath();
        Path assetsRoot = resources.resolve("assets");
        for (Path domainDir : listSubdirectories(assetsRoot)) {
            String domain = domainDir.getFileName().toString();
            Path modelsDir = domainDir.resolve("models");
            if (!Files.isDirectory(modelsDir)) {
                continue;
            }
            for (Path json : listFiles(modelsDir, ".json")) {
                String relAfterDomain = slash(domainDir.relativize(json).toString());
                checkedModels.put(AssetBindingsCheck.modelKey(domain, relAfterDomain), readUtf8(json));
            }
        }
        assertTrue("repo model JSON corpus loaded", checkedModels.containsKey("stellurgy:item/memorycrystal"));

        AssetBindingsCheck.ModelIndex index = new AssetBindingsCheck.ModelIndex(checkedModels, referenceModels, availableAssets);
        Map<String, List<String>> modelProblems = AssetBindingsCheck.modelProblemsByLabel(index);
        List<String> modelFailures = AssetBindingsCheck.applyDebt(modelProblems, modelJsonDebt(), "model");
        assertTrue("model JSON format/binding violations outside debt: " + modelFailures, modelFailures.isEmpty());

        Map<String, String> javaSources = productionJavaSources(root);
        Set<String> objDomains = objEnabledDomains(javaSources);
        assertTrue("OBJLoader domains discovered from Java source", objDomains.contains("stellurgy")
                && objDomains.contains("libvulpes"));

        Map<String, List<String>> blockstateFailuresByPath = new TreeMap<>();
        for (Path domainDir : listSubdirectories(assetsRoot)) {
            Path bsDir = domainDir.resolve("blockstates");
            if (!Files.isDirectory(bsDir)) {
                continue;
            }
            for (Path json : listFiles(bsDir, ".json")) {
                String rel = slash(resources.relativize(json).toString());
                blockstateFailuresByPath.put(rel,
                        AssetBindingsCheck.blockstateProblems(rel, readUtf8(json), availableAssets, objDomains));
            }
        }
        assertTrue("blockstate JSON files scanned", !blockstateFailuresByPath.isEmpty());
        List<String> bsFailures = AssetBindingsCheck.applyDebt(blockstateFailuresByPath,
                Collections.<String, String>emptyMap(), "blockstate");
        assertTrue("blockstate model reference violations: " + bsFailures, bsFailures.isEmpty());

        Map<String, List<String>> textureProblems = AssetBindingsCheck.javaTextureProblemsByLiteral(javaSources, availableAssets);
        assertTrue("explicit-domain Java texture literals scanned",
                textureProblems.containsKey("stellurgy:textures/planets/Unknown.png"));
        List<String> textureFailures = AssetBindingsCheck.applyDebt(textureProblems, javaTextureDebt(),
                "Java texture literal");
        assertTrue("Java texture literal violations outside debt: " + textureFailures, textureFailures.isEmpty());
    }

    @Test
    @Pins("INV-CLR-46")
    @Regions(of = "INV-CLR-46", value = {"bad model parent or texture", "bad blockstate model", "case mismatch", "debt ratchet"})
    @RedWitness(
            member = "AssetBindingsCheck#blockstateProblems",
            verdict = "blockstate .obj domain gate",
            note = "removed the !objEnabledDomains.contains(md) conjunct from the .obj acceptance refusal in blockstateProblems so an .obj in a domain without OBJLoader.addDomain was accepted",
            fails = "java.lang.AssertionError: existing .obj in a non-OBJLoader domain fails domain gate",
            on = "2026-12-25")
    public void modelAndBlockstateCheckerRefusesPlantedDefects() throws Exception {
        Set<String> availableAssets = new TreeSet<>(Arrays.asList(
                "assets/minecraft/textures/block/stone.png",
                "assets/stellurgy/textures/items/good.png",
                "assets/stellurgy/textures/items/UpperTex.png",
                "assets/stellurgy/models/item/override_ok.json",
                "assets/stellurgy/models/block/plain.json",
                "assets/stellurgy/models/block/lower.obj",
                "assets/stellurgy/models/block/UpperObj.obj",
                "assets/stellurgy/models/block/BlockCase.json",
                "assets/other/models/block/other.obj"));
        Set<String> objDomains = Collections.singleton("stellurgy");

        Map<String, String> referenceModels = new TreeMap<>();
        referenceModels.put("minecraft:block/parent_tex", "{\"textures\": {\"side\": \"stellurgy:items/good\"}}");
        referenceModels.put("minecraft:block/cycle_a", "{\"parent\": \"minecraft:block/cycle_b\"}");
        referenceModels.put("minecraft:block/cycle_b", "{\"parent\": \"minecraft:block/cycle_a\"}");

        Map<String, String> checkedModels = new TreeMap<>();
        checkedModels.put("stellurgy:item/clean_ok",
                "{\"parent\": \"minecraft:block/parent_tex\", "
                        + "\"textures\": {\"all\": \"stellurgy:items/good\", \"particle\": \"#notdefined\"}, "
                        + "\"elements\": [{\"faces\": {\"north\": {\"texture\": \"#all\"}, \"south\": {\"texture\": \"#notdefined\"}}}], "
                        + "\"overrides\": [{\"predicate\": {\"custom_model_data\": 1}, \"model\": \"stellurgy:item/override_ok\"}]}");
        checkedModels.put("stellurgy:item/bad_parent", "{\"parent\": \"stellurgy:block/nonexistent_parent\"}");
        checkedModels.put("stellurgy:item/bad_cycle", "{\"parent\": \"minecraft:block/cycle_a\"}");
        checkedModels.put("stellurgy:item/bad_direct_tex", "{\"textures\": {\"all\": \"stellurgy:items/no_such_tex\"}}");
        checkedModels.put("stellurgy:item/bad_face_tex",
                "{\"textures\": {\"top\": \"stellurgy:items/no_such_face\"}, \"elements\": [{\"faces\": {\"up\": {\"texture\": \"#top\"}}}]}");
        checkedModels.put("stellurgy:item/bad_override",
                "{\"overrides\": [{\"predicate\": {\"x\": 1}, \"model\": \"minecraft:item/no_such_override_model\"}]}");
        checkedModels.put("stellurgy:item/bad_trailing_root", "{\"parent\": \"builtin/generated\"}\n{\"parent\": \"builtin/generated\"}");
        checkedModels.put("stellurgy:item/bad_case_texture", "{\"textures\": {\"all\": \"stellurgy:items/UpperTex\"}}");

        AssetBindingsCheck.ModelIndex index = new AssetBindingsCheck.ModelIndex(checkedModels, referenceModels, availableAssets);
        assertTrue("clean model with parent chain, missingno placeholder and existing override passes",
                AssetBindingsCheck.modelProblems(index, "stellurgy:item/clean_ok").isEmpty());

        List<String> parentProblems = AssetBindingsCheck.modelProblems(index, "stellurgy:item/bad_parent");
        assertHasProblemContaining(parentProblems, "parent model does not resolve");
        List<String> cycleProblems = AssetBindingsCheck.modelProblems(index, "stellurgy:item/bad_cycle");
        assertHasProblemContaining(cycleProblems, "parent cycle");
        assertHasProblemContaining(AssetBindingsCheck.modelProblems(index, "stellurgy:item/bad_direct_tex"),
                "assets/stellurgy/textures/items/no_such_tex.png");
        assertHasProblemContaining(AssetBindingsCheck.modelProblems(index, "stellurgy:item/bad_face_tex"),
                "no_such_face");
        assertHasProblemContaining(AssetBindingsCheck.modelProblems(index, "stellurgy:item/bad_override"),
                "override model does not exist");
        assertHasProblemContaining(AssetBindingsCheck.modelProblems(index, "stellurgy:item/bad_trailing_root"),
                "trailing");
        assertHasProblemContaining(AssetBindingsCheck.modelProblems(index, "stellurgy:item/bad_case_texture"),
                "assets/stellurgy/textures/items/uppertex.png");

        assertTrue("blockstate plain model and forge:fluid with texture key named model pass",
                AssetBindingsCheck.blockstateProblems("ok",
                        "{\"variants\": {\"normal\": {\"model\": \"stellurgy:plain\"}, \"inventory\": {\"model\": \"forge:fluid\", \"textures\": {\"model\": \"not/a/model\"}}}}",
                        availableAssets, objDomains).isEmpty());
        assertTrue("lowercase .obj blockstate model in OBJ-enabled domain passes",
                AssetBindingsCheck.blockstateProblems("ok_obj",
                        "{\"variants\": {\"normal\": {\"model\": \"stellurgy:lower.obj\"}}}", availableAssets, objDomains).isEmpty());

        assertFalse("missing blockstate model JSON fails",
                AssetBindingsCheck.blockstateProblems("missing",
                        "{\"variants\": {\"normal\": {\"model\": \"stellurgy:no_such_block_model\"}}}", availableAssets, objDomains).isEmpty());
        assertFalse("existing .obj in a non-OBJLoader domain fails domain gate",
                AssetBindingsCheck.blockstateProblems("wrong_domain",
                        "{\"variants\": {\"normal\": {\"model\": \"other:other.obj\"}}}", availableAssets, objDomains).isEmpty());
        assertFalse("case-mismatched .obj filename fails exact-case lookup",
                AssetBindingsCheck.blockstateProblems("case_obj",
                        "{\"variants\": {\"normal\": {\"model\": \"stellurgy:UpperObj.obj\"}}}", availableAssets, objDomains).isEmpty());
        assertFalse("case-mismatched block model JSON filename fails exact-case lookup",
                AssetBindingsCheck.blockstateProblems("case_json",
                        "{\"variants\": {\"normal\": {\"model\": \"stellurgy:BlockCase\"}}}", availableAssets, objDomains).isEmpty());
        assertFalse("trailing second root in blockstate JSON fails",
                AssetBindingsCheck.blockstateProblems("trailing",
                        "{\"variants\": {}}\n{\"variants\": {}}", availableAssets, objDomains).isEmpty());

        Map<String, List<String>> modelProblemsByLabel = AssetBindingsCheck.modelProblemsByLabel(index);
        Map<String, String> partialDebt = new LinkedHashMap<>();
        partialDebt.put("stellurgy:models/item/bad_parent.json", "excused for this synthetic check");
        List<String> ratchetFailures = AssetBindingsCheck.applyDebt(modelProblemsByLabel, partialDebt, "model");
        assertTrue("partial debt excuses only the listed model key",
                !ratchetFailures.isEmpty() && !anyContains(ratchetFailures, "bad_parent.json"));
        Map<String, String> cleanListedDebt = singleStringEntry("stellurgy:models/item/clean_ok.json", "now fixed");
        assertTrue(anyContains(AssetBindingsCheck.applyDebt(modelProblemsByLabel, cleanListedDebt, "model"),
                "no longer violates"));
    }

    @Test
    @Pins("INV-BCMP-11")
    @Regions(of = "INV-BCMP-11", value = {"bound groups in packaged obj"})
    @RedWitness(
            member = "AssetBindingsCheck#objGroups",
            note = "changed objGroups to collect the constant name not_a_group instead of the parsed group name lowercased",
            fails = "java.lang.AssertionError: renderOnly/renderPart group literals missing from their .obj models: " +
                "[dev/stannismod/stellurgy/client/render/entity/RenderElevatorCapsule.java:49 renderOnly(\"Capsule\") " +
                "names no group of stellurgy:models/spaceelevator.obj; present ...",
            on = "2026-12-25")
    public void rendererGroupAndObjLiteralsBindToPackagedModels() throws Exception {
        File root = repoRoot();
        Map<String, String> javaSources = productionJavaSources(root);
        Set<String> availableAssets = new TreeSet<>();
        loadVanillaAssets(availableAssets, new TreeMap<String, String>());
        addModResourceAssets(root, availableAssets);

        List<String> objLiterals = AssetBindingsCheck.resourceObjLiterals(javaSources);
        assertFalse("literal .obj ResourceLocation strings found in production Java", objLiterals.isEmpty());
        List<String> literalProblems = AssetBindingsCheck.objLiteralProblems(objLiterals, availableAssets);
        assertTrue("literal .obj ResourceLocation paths missing from packaged assets: " + literalProblems,
                literalProblems.isEmpty());

        Map<String, Set<String>> objGroupsById = new TreeMap<>();
        for (File resDir : new File[]{new File(root, "src/main/resources"), new File(root, "valkyrienskies/src/main/resources")}) {
            File assetsDir = new File(resDir, "assets");
            if (!assetsDir.isDirectory()) {
                continue;
            }
            for (Path objFile : listFiles(assetsDir.toPath(), ".obj")) {
                String relAfterAssets = slash(assetsDir.toPath().relativize(objFile).toString());
                int slashIdx = relAfterAssets.indexOf('/');
                String domain = relAfterAssets.substring(0, slashIdx).toLowerCase(Locale.ROOT);
                String path = relAfterAssets.substring(slashIdx + 1).toLowerCase(Locale.ROOT);
                objGroupsById.put(domain + ":" + path, AssetBindingsCheck.objGroups(readUtf8(objFile)));
            }
        }
        assertFalse("packaged .obj group index populated", objGroupsById.isEmpty());

        List<AssetBindingsCheck.GroupCall> calls = AssetBindingsCheck.extractRendererGroupCalls(javaSources);
        assertFalse("literal renderOnly/renderPart group calls found in production Java", calls.isEmpty());
        boolean sawBoundReceiver = false;
        for (AssetBindingsCheck.GroupCall c : calls) {
            if (c.objId != null) {
                sawBoundReceiver = true;
                break;
            }
        }
        assertTrue("at least one literal group call binds to an .obj receiver", sawBoundReceiver);

        List<String> groupProblems = AssetBindingsCheck.renderGroupCallProblems(calls, objGroupsById);
        assertTrue("renderOnly/renderPart group literals missing from their .obj models: " + groupProblems,
                groupProblems.isEmpty());
    }

    @Test
    @Pins("INV-BCMP-11")
    @Regions(of = "INV-BCMP-11", value = {"missing group or unbound receiver", "missing obj resource"})
    @RedWitness(
            member = "AssetBindingsCheck#renderGroupCallProblems",
            note = "replaced the group membership refusal condition (!groups.contains(c.groupName.toLowerCase(Locale.ROOT))) in renderGroupCallProblems with false so typo group names were never reported",
            fails = "java.lang.AssertionError: a typo group literal naming no .obj group must be refused expected:<1> but " +
                "was:<0>",
            on = "2026-12-25")
    public void groupSelectorCheckerRefusesTypoGroupsAndUnboundModels() throws Exception {
        Set<String> groups = AssetBindingsCheck.objGroups(
                "# comment\nv 0 0 0\nf 1 2 3\ng hull\nf 1 2 4\n  o   turret\n");
        assertEquals("default group from leading face plus two explicit groups",
                new TreeSet<>(Arrays.asList("default", "hull", "turret")), groups);
        assertEquals("whitespace collapsed and trimmed before group line parse",
                Collections.singleton("spaced"), AssetBindingsCheck.objGroups("  g   Spaced   \n  f 1 2 3 \n"));
        Set<String> afterGroup = AssetBindingsCheck.objGroups("g after\nf 1 2 3\n");
        assertTrue(afterGroup.contains("after") && !afterGroup.contains("default"));

        Map<String, Set<String>> objGroupsById = new TreeMap<>();
        objGroupsById.put("d:models/m.obj", new TreeSet<>(Arrays.asList("hull", "deck.1")));
        assertTrue("group match is case-insensitive and accepts dots in names",
                AssetBindingsCheck.renderGroupCallProblems(Arrays.asList(
                        new AssetBindingsCheck.GroupCall("f", "renderOnly", "d:models/m.obj", "HULL", 1),
                        new AssetBindingsCheck.GroupCall("f", "renderOnly", "d:models/m.obj", "deck.1", 2)),
                        objGroupsById).isEmpty());

        List<String> typoProblems = AssetBindingsCheck.renderGroupCallProblems(Collections.singletonList(
                new AssetBindingsCheck.GroupCall("f", "renderPart", "d:models/m.obj", "hul", 3)), objGroupsById);
        assertEquals("a typo group literal naming no .obj group must be refused", 1, typoProblems.size());
        assertTrue(typoProblems.get(0).contains("hul") && typoProblems.get(0).contains("d:models/m.obj"));

        List<String> unboundProblems = AssetBindingsCheck.renderGroupCallProblems(Collections.singletonList(
                new AssetBindingsCheck.GroupCall("f", "renderOnly", null, "hull", 4)), objGroupsById);
        assertEquals(1, unboundProblems.size());
        assertTrue(unboundProblems.get(0).contains("does not bind to exactly one .obj"));

        List<String> missingObjProblems = AssetBindingsCheck.renderGroupCallProblems(Collections.singletonList(
                new AssetBindingsCheck.GroupCall("f", "renderPart", "d:models/absent.obj", "hull", 5)), objGroupsById);
        assertEquals(1, missingObjProblems.size());
        assertTrue(missingObjProblems.get(0).contains("missing .obj model"));

        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("a/RendererA.java",
                "class RendererA {\n"
                        + "  private WavefrontObject model;\n"
                        + "  RendererA() { model = ModelResourceLoader.load(new ResourceLocation(\"d:models/a.obj\")); }\n"
                        + "  // model.renderOnly(\"commentGroup\")\n"
                        + "  void draw() {\n"
                        + "    model.renderOnly(\"Hull\");\n"
                        + "    model.renderPart(\"part1\", \"part2\");\n"
                        + "  }\n"
                        + "}\n");
        List<AssetBindingsCheck.GroupCall> calls = AssetBindingsCheck.extractRendererGroupCalls(sources);
        assertEquals("literal assignments bind all literal group arguments and skip comments", 3, calls.size());
        Map<String, Set<String>> aGroups = new TreeMap<>();
        aGroups.put("d:models/a.obj", new TreeSet<>(Arrays.asList("hull", "part1", "part2")));
        assertTrue("synthetic RendererA groups all resolve",
                AssetBindingsCheck.renderGroupCallProblems(calls, aGroups).isEmpty());

        Map<String, String> ambiguous = new LinkedHashMap<>();
        ambiguous.put("b/Two.java",
                "class Two {\n"
                        + "  void f(WavefrontObject m) {\n"
                        + "    m = ModelResourceLoader.load(new ResourceLocation(\"d:models/one.obj\"));\n"
                        + "    m = ModelResourceLoader.load(new ResourceLocation(\"d:models/two.obj\"));\n"
                        + "    m.renderOnly(\"hull\");\n"
                        + "  }\n"
                        + "}\n");
        assertFalse("receiver assigned two distinct .obj models is refused, never guessed",
                AssetBindingsCheck.renderGroupCallProblems(
                        AssetBindingsCheck.extractRendererGroupCalls(ambiguous), objGroupsById).isEmpty());

        Map<String, String> ctorSources = new LinkedHashMap<>();
        ctorSources.put("c/RendererCtor.java",
                "class RendererCtor {\n"
                        + "  private WavefrontObject m;\n"
                        + "  RendererCtor(String modelPath) { m = ModelResourceLoader.load(new ResourceLocation(modelPath)); }\n"
                        + "  void draw() { m.renderPart(\"core\"); }\n"
                        + "}\n");
        ctorSources.put("c/Caller.java", "class Caller { Object o = new RendererCtor(\"d:models/ctor.obj\"); }\n");
        Map<String, Set<String>> ctorGroups = new TreeMap<>();
        ctorGroups.put("d:models/ctor.obj", Collections.singleton("core"));
        assertTrue("constructor-parameter model bound through its constructor invocation literal",
                AssetBindingsCheck.renderGroupCallProblems(
                        AssetBindingsCheck.extractRendererGroupCalls(ctorSources), ctorGroups).isEmpty());

        Map<String, String> literalSource = Collections.singletonMap("t/Lit.java",
                "class Lit { Object a = new ResourceLocation(\"d:models/present.obj\"); /* new ResourceLocation(\"d:models/inComment.obj\") */ }\n");
        List<String> lits = AssetBindingsCheck.resourceObjLiterals(literalSource);
        assertEquals(Collections.singletonList("d:models/present.obj"), lits);
        assertTrue("existing exact-case .obj asset passes",
                AssetBindingsCheck.objLiteralProblems(lits,
                        Collections.singleton("assets/d/models/present.obj")).isEmpty());
        List<String> caseFail = AssetBindingsCheck.objLiteralProblems(lits,
                Collections.singleton("assets/d/models/Present.obj"));
        assertEquals("case-mismatched .obj file on disk fails like a jar lookup", 1, caseFail.size());
        assertTrue(caseFail.get(0).contains("assets/d/models/present.obj"));
        assertEquals("domainless .obj literal defaults to minecraft domain", 1,
                AssetBindingsCheck.objLiteralProblems(Collections.singletonList("models/only.obj"),
                        Collections.singleton("assets/d/models/only.obj")).size());
    }

    @Test
    @Pins("INV-RCP-07")
    @Regions(of = "INV-RCP-07", value = {"clean corpus"})
    @RedWitness(
            member = "AssetBindingsCheck#recipeProblems",
            note = "inverted isNumber() to numeric acceptance in the machine recipe time/energy check of recipeProblems (!v.getAsJsonPrimitive().isNumber() became v.getAsJsonPrimitive().isNumber()) so numeric fields were refused",
            fails = "java.lang.AssertionError: recipe JSON format/type/shape violations outside debt: [recipe violation: " +
                "assets/stellurgy/recipes/advbasiccircuit.json -- machine recipe requires numeric 'time'; machine " +
                "recipe requires numeric 'energy', recipe violation: ...",
            on = "2026-12-25")
    public void packagedRecipeJsonMatchesItsFactoryAndShape() throws Exception {
        File root = repoRoot();
        Map<String, String> classSourcesByFqn = productionJavaSourcesByFqn(root);
        Path assetsRoot = new File(root, "src/main/resources/assets").toPath();

        Set<String> factoryTypes = new TreeSet<>();
        Set<String> machineTypes = new TreeSet<>();
        for (Path domainDir : listSubdirectories(assetsRoot)) {
            String domain = domainDir.getFileName().toString();
            Path recipesDir = domainDir.resolve("recipes");
            if (!Files.isDirectory(recipesDir)) {
                continue;
            }
            for (Path json : listFiles(recipesDir, ".json")) {
                if (!"_factories.json".equals(json.getFileName().toString())) {
                    continue;
                }
                String text = readUtf8(json);
                List<String> fp = AssetBindingsCheck.factoriesProblems(domain, text, classSourcesByFqn);
                assertTrue("_factories.json valid in " + json + ": " + fp, fp.isEmpty());
                JsonObject rootObj = new JsonParser().parse(text).getAsJsonObject();
                JsonObject recipes = rootObj.getAsJsonObject("recipes");
                for (Map.Entry<String, JsonElement> en : recipes.entrySet()) {
                    String fullType = domain.toLowerCase(Locale.ROOT) + ":" + en.getKey().toLowerCase(Locale.ROOT);
                    factoryTypes.add(fullType);
                    String fqn = en.getValue().getAsString();
                    String clsSrc = classSourcesByFqn.get(fqn);
                    assertNotNull("factory class source present for " + fqn, clsSrc);
                    if (clsSrc.contains("extends RecipeMachineFactory")) {
                        machineTypes.add(fullType);
                    }
                }
            }
        }
        assertEquals("factoryRecipeFullTypes agrees with _factories recipes map keys",
                factoryTypes, AssetBindingsCheck.factoryRecipeFullTypes("stellurgy",
                        readUtf8(assetsRoot.resolve("stellurgy/recipes/_factories.json"))));

        Set<String> knownFullTypes = new TreeSet<>(AssetBindingsCheck.builtInRecipeTypes());
        knownFullTypes.addAll(factoryTypes);
        assertTrue(knownFullTypes.contains("minecraft:crafting_shaped")
                && knownFullTypes.contains("minecraft:crafting_shapeless")
                && knownFullTypes.contains("forge:ore_shaped")
                && knownFullTypes.contains("forge:ore_shapeless"));
        assertFalse("machine factory recipe types found", machineTypes.isEmpty());

        Map<String, List<String>> problemsByPath = new TreeMap<>();
        for (Path domainDir : listSubdirectories(assetsRoot)) {
            String domain = domainDir.getFileName().toString();
            Path recipesDir = domainDir.resolve("recipes");
            if (!Files.isDirectory(recipesDir)) {
                continue;
            }
            for (Path json : listFiles(recipesDir, ".json")) {
                String relInRecipes = slash(recipesDir.relativize(json).toString());
                if (relInRecipes.startsWith("_")) {
                    continue;
                }
                String key = "assets/" + domain + "/recipes/" + relInRecipes;
                problemsByPath.put(key,
                        AssetBindingsCheck.recipeProblems(domain, readUtf8(json), knownFullTypes, machineTypes));
            }
        }
        assertTrue("known clean shaped recipe present and clean in scanned corpus",
                problemsByPath.containsKey("assets/stellurgy/recipes/advbipropellantengine.json")
                        && problemsByPath.get("assets/stellurgy/recipes/advbipropellantengine.json").isEmpty());

        for (String debtKey : recipeJsonDebt().keySet()) {
            List<String> dp = problemsByPath.get(debtKey);
            assertNotNull("debt recipe file is scanned: " + debtKey, dp);
            assertEquals("debt recipe file fails ONLY on its second root, never a broken first recipe: " + dp,
                    1, dp.size());
            assertTrue("debt recipe defect is trailing content, was: " + dp, dp.get(0).contains("trailing content"));
        }

        List<String> failures = AssetBindingsCheck.applyDebt(problemsByPath, recipeJsonDebt(), "recipe");
        assertTrue("recipe JSON format/type/shape violations outside debt: " + failures, failures.isEmpty());
    }

    @Test
    @Pins("INV-RCP-07")
    @Regions(of = "INV-RCP-07", value = {"bad syntax or trailing root", "bad shaped or shapeless shape", "unregistered type or factory", "debt ratchet"})
    @RedWitness(
            member = "AssetBindingsCheck#recipeProblems",
            verdict = "shaped unused key symbol",
            note = "dropped the unusedInPattern half of the shaped symbol check in recipeProblems (condition became !missingInKey.isEmpty() only) so key symbols absent from the pattern were accepted",
            fails = "java.lang.AssertionError: expected at least one problem mentioning 'unused' but got none",
            on = "2026-12-25")
    public void recipeFormatCheckerRefusesPlantedDefects() throws Exception {
        assertNull("clean single JSON object passes singleObjectProblem", AssetBindingsCheck.singleObjectProblem("{\"a\": 1}"));
        assertNotNull("null text refused", AssetBindingsCheck.singleObjectProblem(null));
        assertNotNull("array root refused", AssetBindingsCheck.singleObjectProblem("[1, 2]"));
        assertNotNull("second root refused", AssetBindingsCheck.singleObjectProblem("{\"a\":1}\n{\"b\":2}"));
        assertNotNull("trailing garbage refused", AssetBindingsCheck.singleObjectProblem("{\"a\":1} junk"));
        assertNotNull("comment refused by strict JSON", AssetBindingsCheck.singleObjectProblem("{// c\n\"a\":1}"));
        assertNotNull("trailing comma refused by strict JSON", AssetBindingsCheck.singleObjectProblem("{\"a\":1,}"));

        Set<String> known = new TreeSet<>(AssetBindingsCheck.builtInRecipeTypes());
        known.add("stellurgy:mymachine");
        Set<String> machines = Collections.singleton("stellurgy:mymachine");

        String validShaped = "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"ab\",\" a\"],"
                + "\"key\":{\"a\":{\"item\":\"minecraft:stone\"},\"b\":{\"item\":\"minecraft:dirt\"}},"
                + "\"result\":{\"item\":\"minecraft:stick\"}}";
        assertTrue("valid shaped recipe passes", AssetBindingsCheck.recipeProblems("stellurgy", validShaped, known, machines).isEmpty());
        String validShapeless = "{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[{\"item\":\"minecraft:stone\"}],"
                + "\"result\":{\"item\":\"minecraft:stick\"}}";
        assertTrue("valid shapeless recipe passes", AssetBindingsCheck.recipeProblems("stellurgy", validShapeless, known, machines).isEmpty());
        String validMachine = "{\"type\":\"mymachine\",\"time\":100,\"energy\":20,\"inputs\":[]}";
        assertTrue("valid domainless machine recipe type resolves under folder domain and passes",
                AssetBindingsCheck.recipeProblems("stellurgy", validMachine, known, machines).isEmpty());

        assertFalse("shaped pattern with two roots fails",
                AssetBindingsCheck.recipeProblems("stellurgy", validShaped + "\n" + validShaped, known, machines).isEmpty());
        assertFalse("empty shaped pattern fails", AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[],\"key\":{},\"result\":{\"item\":\"a:b\"}}", known, machines).isEmpty());
        assertFalse("four-row shaped pattern fails Forge 1..3 row bound", AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"a\",\"a\",\"a\",\"a\"],\"key\":{\"a\":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines).isEmpty());
        assertFalse("non-uniform row widths fail", AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"ab\",\"c\"],\"key\":{\"a\":{},\"b\":{},\"c\":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines).isEmpty());
        assertFalse("row wider than 3 fails", AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"abcd\"],\"key\":{\"a\":{},\"b\":{},\"c\":{},\"d\":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines).isEmpty());
        assertHasProblemContaining(AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"a\"],\"key\":{\"ab\":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines), "shaped key entry");
        assertFalse("space key symbol refused", AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"a\"],\"key\":{\" \":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines).isEmpty());
        assertHasProblemContaining(AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"ab\"],\"key\":{\"a\":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines), "pattern/key symbol mismatch");
        List<String> unusedOnly = AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"a\"],\"key\":{\"a\":{},\"z\":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines);
        assertHasProblemContaining(unusedOnly, "unused");
        assertFalse("missing result.item fails", AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"a\"],\"key\":{\"a\":{}},\"result\":{}}", known, machines).isEmpty());

        assertFalse("zero-ingredient shapeless fails", AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[],\"result\":{\"item\":\"a:b\"}}", known, machines).isEmpty());
        StringBuilder tenIngredients = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            if (i > 0) {
                tenIngredients.append(',');
            }
            tenIngredients.append("{}");
        }
        assertFalse("ten-ingredient shapeless fails Forge 1..9 bound", AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[" + tenIngredients + "],\"result\":{\"item\":\"a:b\"}}",
                known, machines).isEmpty());

        assertHasProblemContaining(AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"not_registered\",\"pattern\":[\"a\"],\"key\":{\"a\":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines), "recipe type is not");
        assertFalse("built-in suffix under another domain is not a built-in type",
                AssetBindingsCheck.recipeProblems("stellurgy",
                        "{\"type\":\"othermod:crafting_shaped\",\"pattern\":[\"a\"],\"key\":{\"a\":{}},\"result\":{\"item\":\"a:b\"}}",
                        known, machines).isEmpty());
        assertHasProblemContaining(AssetBindingsCheck.recipeProblems("libvulpes",
                "{\"type\":\"crafting_shaped\",\"pattern\":[\"a\"],\"key\":{\"a\":{}},\"result\":{\"item\":\"a:b\"}}",
                known, machines), "libvulpes:crafting_shaped");
        assertHasProblemContaining(AssetBindingsCheck.recipeProblems("stellurgy",
                "{\"type\":\"mymachine\",\"time\":\"soon\",\"energy\":20}", known, machines), "time");

        Map<String, String> goodClasses = Collections.singletonMap("pkg.FooFactory",
                "public class FooFactory extends RecipeMachineFactory {}");
        assertTrue("factory entry naming existing RecipeMachineFactory subclass passes",
                AssetBindingsCheck.factoriesProblems("stellurgy", "{\"recipes\":{\"foo\":\"pkg.FooFactory\"}}", goodClasses).isEmpty());
        assertFalse("factory entry naming nonexistent class fails",
                AssetBindingsCheck.factoriesProblems("stellurgy", "{\"recipes\":{\"foo\":\"pkg.MissingFactory\"}}",
                        Collections.<String, String>emptyMap()).isEmpty());
        assertFalse("factory entry naming class not extending factory types fails",
                AssetBindingsCheck.factoriesProblems("stellurgy", "{\"recipes\":{\"foo\":\"pkg.FooFactory\"}}",
                        Collections.singletonMap("pkg.FooFactory", "public class FooFactory {}")).isEmpty());
        assertFalse("factory entry with non-string class value fails",
                AssetBindingsCheck.factoriesProblems("stellurgy", "{\"recipes\":{\"foo\":5}}", goodClasses).isEmpty());
        assertFalse("malformed _factories JSON fails",
                AssetBindingsCheck.factoriesProblems("stellurgy", "{\"recipes\":", goodClasses).isEmpty());
        assertEquals(Collections.singleton("stellurgy:mymachine"),
                AssetBindingsCheck.factoryRecipeFullTypes("Stellurgy", "{\"recipes\":{\"MyMachine\":\"pkg.FooFactory\"}}"));

        Map<String, List<String>> oneBadRecipe = singleEntry("assets/stellurgy/recipes/bad.json",
                Collections.singletonList("broken shape"));
        assertTrue("unlisted recipe violation fails ratchet",
                !AssetBindingsCheck.applyDebt(oneBadRecipe, Collections.<String, String>emptyMap(), "recipe").isEmpty());
        assertTrue("listed recipe violation with reason passes ratchet",
                AssetBindingsCheck.applyDebt(oneBadRecipe, singleStringEntry("assets/stellurgy/recipes/bad.json", "known"),
                        "recipe").isEmpty());
        assertFalse("blank reason on listed recipe debt fails ratchet",
                AssetBindingsCheck.applyDebt(oneBadRecipe, singleStringEntry("assets/stellurgy/recipes/bad.json", ""),
                        "recipe").isEmpty());
    }

    private static void assertHasProblemContaining(List<String> problems, String needle) {
        assertFalse("expected at least one problem mentioning '" + needle + "' but got none", problems.isEmpty());
        assertTrue("expected a problem mentioning '" + needle + "' in " + problems, anyContains(problems, needle));
    }

    private static boolean anyContains(List<String> lines, String needle) {
        for (String line : lines) {
            if (line != null && line.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, List<String>> singleEntry(String key, List<String> problems) {
        Map<String, List<String>> map = new TreeMap<>();
        map.put(key, problems);
        return map;
    }

    private static Map<String, String> singleStringEntry(String key, String value) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put(key, value);
        return map;
    }

    private static File repoRoot() throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getCanonicalFile();
        while (dir != null) {
            if (new File(dir, "build.gradle").isFile() && new File(dir, "src/main/resources").isDirectory()
                    && new File(dir, "src/test/java").isDirectory()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        throw new IOException("repository root (holding build.gradle and src/main/resources) not found from "
                + System.getProperty("user.dir"));
    }

    private static String slash(String path) {
        return path.replace(File.separatorChar, '/');
    }

    private static String readUtf8(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String readStreamUtf8(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    private static List<Path> listSubdirectories(Path dir) throws IOException {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isDirectory).sorted().forEach(out::add);
        }
        return out;
    }

    private static List<Path> listFiles(Path dir, String suffixLower) throws IOException {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(suffixLower))
                    .sorted()
                    .forEach(out::add);
        }
        return out;
    }

    private static void addDirAssets(Path resourcesRoot, Set<String> availableAssets) throws IOException {
        Path assets = resourcesRoot.resolve("assets");
        if (!Files.isDirectory(assets)) {
            return;
        }
        for (Path file : listFiles(assets, "")) {
            availableAssets.add(slash(resourcesRoot.relativize(file).toString()));
        }
    }

    private static void addModResourceAssets(File root, Set<String> availableAssets) throws IOException {
        addDirAssets(new File(root, "src/main/resources").toPath(), availableAssets);
        addDirAssets(new File(root, "valkyrienskies/src/main/resources").toPath(), availableAssets);
    }

    private static void loadVanillaAssets(Set<String> availableAssets, Map<String, String> vanillaModelJsonByKey)
            throws Exception {
        Enumeration<URL> urls = AssetBindingsContractTest.class.getClassLoader()
                .getResources("assets/minecraft/models/item/generated.json");
        while (urls.hasMoreElements()) {
            URL url = urls.nextElement();
            if ("file".equals(url.getProtocol())) {
                File generated = new File(url.toURI());
                File rootDir = generated;
                for (int i = 0; i < 5 && rootDir != null; i++) {
                    rootDir = rootDir.getParentFile();
                }
                if (rootDir != null && new File(rootDir, "assets/minecraft").isDirectory()) {
                    collectMinecraftTree(rootDir.toPath(), availableAssets, vanillaModelJsonByKey);
                }
            } else if ("jar".equals(url.getProtocol())) {
                JarURLConnection conn = (JarURLConnection) url.openConnection();
                JarFile jar = conn.getJarFile();
                collectMinecraftJar(jar, availableAssets, vanillaModelJsonByKey, false);
            }
        }
        if (!availableAssets.contains("assets/minecraft/models/item/generated.json")) {
            String cp = System.getProperty("java.class.path", "");
            for (String entry : cp.split(Pattern.quote(File.pathSeparator))) {
                if (entry.endsWith(".jar")) {
                    try (JarFile jar = new JarFile(entry)) {
                        collectMinecraftJar(jar, availableAssets, vanillaModelJsonByKey, false);
                    }
                }
            }
        }
    }

    private static void collectMinecraftTree(Path rootDir, Set<String> availableAssets,
                                             Map<String, String> vanillaModelJsonByKey) throws IOException {
        Path mcDir = rootDir.resolve("assets/minecraft");
        for (Path file : listFiles(mcDir, "")) {
            String rel = slash(rootDir.relativize(file).toString());
            availableAssets.add(rel);
            if (rel.startsWith("assets/minecraft/models/") && rel.endsWith(".json")) {
                String key = AssetBindingsCheck.modelKey("minecraft", rel.substring("assets/minecraft/".length()));
                if (!vanillaModelJsonByKey.containsKey(key)) {
                    vanillaModelJsonByKey.put(key, readUtf8(file));
                }
            }
        }
    }

    private static void collectMinecraftJar(JarFile jar, Set<String> availableAssets,
                                            Map<String, String> vanillaModelJsonByKey, boolean closeJar) throws IOException {
        try {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith("assets/")) {
                    continue;
                }
                availableAssets.add(name);
                if (name.startsWith("assets/minecraft/models/") && name.endsWith(".json")) {
                    String key = AssetBindingsCheck.modelKey("minecraft", name.substring("assets/minecraft/".length()));
                    if (!vanillaModelJsonByKey.containsKey(key)) {
                        vanillaModelJsonByKey.put(key, readStreamUtf8(jar.getInputStream(entry)));
                    }
                }
            }
        } finally {
            if (closeJar) {
                jar.close();
            }
        }
    }

    private static Map<String, String> productionJavaSources(File root) throws IOException {
        Map<String, String> out = new TreeMap<>();
        Path javaRoot = new File(root, "src/main/java").toPath();
        for (Path file : listFiles(javaRoot, ".java")) {
            out.put(slash(javaRoot.relativize(file).toString()), readUtf8(file));
        }
        return out;
    }

    private static Map<String, String> productionJavaSourcesByFqn(File root) throws IOException {
        Map<String, String> out = new TreeMap<>();
        Path javaRoot = new File(root, "src/main/java").toPath();
        for (Path file : listFiles(javaRoot, ".java")) {
            String rel = slash(javaRoot.relativize(file).toString());
            String fqn = rel.substring(0, rel.length() - ".java".length()).replace('/', '.');
            out.put(fqn, readUtf8(file));
        }
        return out;
    }

    private static Set<String> objEnabledDomains(Map<String, String> javaSources) {
        Pattern p = Pattern.compile("addDomain\\(\\s*\"([^\"]+)\"\\s*\\)");
        Set<String> out = new TreeSet<>();
        for (String src : javaSources.values()) {
            Matcher m = p.matcher(AssetBindingsCheck.stripJavaComments(src));
            while (m.find()) {
                out.add(m.group(1).toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    private static Map<String, String> itemModelFieldDebt() {
        Map<String, String> debt = new LinkedHashMap<>();
        debt.put("itemCarbonDust",
                "models/item/carbondust.json exists but itemCarbonDust has no ModelLoader.setCustomModelResourceLocation binding, so the item mesher serves the missing model");
        debt.put("itemFlightRecorder",
                "models/item/flightrecorder.json exists but itemFlightRecorder has no ModelLoader.setCustomModelResourceLocation binding, so the item mesher serves the missing model");
        debt.put("itemRadio",
                "itemRadio has no ModelLoader binding and its unbound models/item/radio.json also references a non-existent minecraft:item/compass_16 override model");
        debt.put("itemNuclearFuelElement",
                "itemNuclearFuelElement is registered without a ModelLoader model binding and has no models/item JSON for its fuel name");
        debt.put("itemSpentNuclearFuel",
                "itemSpentNuclearFuel is registered without a ModelLoader model binding and has no models/item JSON for its fuel name");
        return debt;
    }

    private static Map<String, String> modelJsonDebt() {
        Map<String, String> debt = new LinkedHashMap<>();
        debt.put("stellurgy:models/item/advrocketmotor.json",
                "pre-existing model texture stellurgy:items/advCombustionEngine names no packaged PNG; inventory rendering is supplied by blockstates/advrocketmotor.json");
        debt.put("stellurgy:models/item/beacon.json",
                "pre-existing orphan model referencing stellurgy:block/beacon which does not exist as a model JSON; inventory rendering is supplied by blockstates/beacon.json");
        debt.put("stellurgy:models/item/controlpanel.json",
                "pre-existing orphan item model whose parent stellurgy:block/controlPanel has no packaged model JSON");
        debt.put("stellurgy:models/item/fueltank.json",
                "pre-existing model texture stellurgy:items/tank names no packaged PNG; inventory rendering is supplied by blockstates/fueltank.json");
        debt.put("stellurgy:models/item/launchpad.json",
                "pre-existing model texture stellurgy:items/launchpad_all names no packaged PNG; inventory rendering is supplied by blockstates/launchpad.json");
        debt.put("stellurgy:models/item/rocketmotor.json",
                "pre-existing model texture stellurgy:items/combustionEngine names no packaged PNG; inventory rendering is supplied by blockstates/rocketmotor.json");
        debt.put("stellurgy:models/item/radio.json",
                "pre-existing model override minecraft:item/compass_16 does not exist in vanilla (compass overrides run 0..15 and 17..31) and itemRadio is not bound to this model");
        return debt;
    }

    private static Map<String, String> javaTextureDebt() {
        return singleStringEntry("stellurgy:textures/planets/Unknown.png",
                "PlanetIcons.UNKNOWN declares this literal which ResourceLocation lowercases to textures/planets/unknown.png, but no unknown.png exists in textures/planets so the fallback unknown-world icon is missing");
    }

    private static Map<String, String> recipeJsonDebt() {
        Map<String, String> debt = new LinkedHashMap<>();
        debt.put("assets/stellurgy/recipes/libvulpes/inputhatch.json",
                "file concatenates a second shapeless hatch-conversion root after the shaped root, and Forge's single-object recipe reader silently drops the second root");
        debt.put("assets/stellurgy/recipes/libvulpes/outputhatch.json",
                "file concatenates a second shapeless hatch-conversion root after the shaped root, and Forge's single-object recipe reader silently drops the second root");
        debt.put("assets/stellurgy/recipes/libvulpes/fluidinputhatch.json",
                "file concatenates a second shapeless hatch-conversion root after the shaped root, and Forge's single-object recipe reader silently drops the second root");
        debt.put("assets/stellurgy/recipes/libvulpes/fluidoutputhatch.json",
                "file concatenates a second shapeless hatch-conversion root after the shaped root, and Forge's single-object recipe reader silently drops the second root");
        return debt;
    }
}
