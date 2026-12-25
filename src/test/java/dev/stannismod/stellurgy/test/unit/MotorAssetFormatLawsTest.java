package dev.stannismod.stellurgy.test.unit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.client.render.socket.MotorAssetLaw;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.lowers;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.readRes;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] parts of INV-CLR-53: packaged four-motor clean acceptance, OBJ format/group/usemtl rules,
 * MTL palette/Kd/directive rules and blockstate 7-variant/model resolution rules. Geometry/share/delta
 * rules live in the two sibling motor law classes of this package. Forge OBJ baking over the packaged files is cross-checked
 * bootlessly by the task asset verifier; client drawing is pinned by INV-CLR-55 on a booted client.
 */
public class MotorAssetFormatLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkObjFormatAndGroups", verdict = "V_CLEAN_LAW_ACCEPTED",
            note = "inverted mtllib name match in checkObjFormatAndGroups so the expected <lower>.mtl directive is reported as a problem", fails = "V_CLEAN_LAW_ACCEPTED", on = "2026-12-25")
    public void cleanMotorAssetsPassLaw() {
        List<String> failed = new ArrayList<String>();
        boolean cleanOk = true;
        try {
            Map<String, String> objs = MotorLawOracleText.cleanObjMap();
            Map<String, String> mtls = MotorLawOracleText.cleanMtlMap();
            Map<String, String> bs = MotorLawOracleText.cleanBsMap();
            for (String low : lowers()) {
                if (objs.get(low) == null || mtls.get(low) == null || bs.get(low) == null) {
                    cleanOk = false;
                }
                String realPath = "assets/libvulpes/models/block/models/" + low + ".obj";
                if (readRes(realPath).trim().isEmpty()) {
                    cleanOk = false;
                }
            }
            List<String> problems = MotorAssetLaw.checkTierAssets(objs, mtls, bs);
            if (!problems.isEmpty()) {
                cleanOk = false;
            }
        } catch (RuntimeException e) {
            cleanOk = false;
        }
        if (!cleanOk) {
            failed.add("V_CLEAN_LAW_ACCEPTED");
        }
        assertTrue("INV-CLR-53 clean law failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkObjFormatAndGroups", verdict = "V_OBJ_FORMAT_ORACLE",
            note = "raised vt-line refusal in checkObjFormatAndGroups from vtCount != 0 to vtCount > 1 allowing a vt line", fails = "V_OBJ_FORMAT_ORACLE", on = "2026-12-25")
    @RedWitness(member = "MotorAssetLaw#parseMtl", verdict = "V_MTL_PALETTE_ORACLE",
            note = "loosened d directive tolerance in parseMtl from 1e-6 to 0.5 so d 0.500000 is accepted", fails = "V_MTL_PALETTE_ORACLE", on = "2026-12-25")
    public void motorLawObjFormatAndMtlPaletteRules() {
        List<String> failed = new ArrayList<String>();
        String[] low = lowers();

        Map<String, String> cleanObj = MotorLawOracleText.cleanObjMap();
        Map<String, String> cleanMtl = MotorLawOracleText.cleanMtlMap();
        Map<String, String> cleanBs = MotorLawOracleText.cleanBsMap();

        List<Map<String, String>> objScenarios = new ArrayList<Map<String, String>>();
        objScenarios.add(new LinkedHashMap<String, String>(cleanObj));
        objScenarios.add(putObj(cleanObj, "motor", insertAfterMtllib(cleanObj.get("motor"), "vt 0.5 0.5")));
        objScenarios.add(putObj(cleanObj, "motor", replaceFirstFace(cleanObj.get("motor"), "f 1/1/1 2//1 3//1")));
        objScenarios.add(putObj(cleanObj, "advancedmotor", turnFirstTriIntoQuad(cleanObj.get("advancedmotor"))));
        objScenarios.add(putObj(cleanObj, "enhancedmotor", replaceMtllib(cleanObj.get("enhancedmotor"), "mtllib wrong.mtl")));
        objScenarios.add(putObj(cleanObj, "elitemotor", replaceMtllib(cleanObj.get("elitemotor"), "mtllib elitemotor.mtl\nmtllib second.mtl")));
        objScenarios.add(putObj(cleanObj, "motor", cleanObj.get("motor").replace("o Barrel", "o Tube")));
        objScenarios.add(putObj(cleanObj, "advancedmotor", cleanObj.get("advancedmotor") + "\no ExtraGroup\n"));
        objScenarios.add(putObj(cleanObj, "motor", cleanObj.get("motor").replaceFirst("usemtl common_frame", "usemtl missing_mat")));
        objScenarios.add(putObj(cleanObj, "enhancedmotor", cleanObj.get("enhancedmotor").replaceFirst("usemtl common_frame", "usemtl Material")));
        objScenarios.add(putObj(cleanObj, "enhancedmotor", cleanObj.get("enhancedmotor").replaceFirst("usemtl common_frame", "usemtl Material1")));
        objScenarios.add(putObj(cleanObj, "elitemotor", replaceFirstFace(cleanObj.get("elitemotor"), "f 9999//1 9998//1 9997//1")));
        objScenarios.add(putObj(cleanObj, "motor", replaceFirstFace(cleanObj.get("motor"), "f 0//1 2//1 3//1")));
        objScenarios.add(putObj(cleanObj, "motor", insertAfterMtllib(cleanObj.get("motor"), "v 0.5 0.5")));

        boolean formatOracleOk = true;
        int formatNonCleanMatches = 0;
        for (Map<String, String> scenario : objScenarios) {
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(scenario, cleanMtl, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            for (int i = 0; i < 4; i++) {
                String stem = low[i];
                Set<String> expected = MotorLawOracleText.objFormatTags(scenario.get(stem), cleanMtl.get(stem), stem);
                Set<String> actual = problems == null ? null
                        : MotorLawOracleText.collectTags(problems, stem, MotorLawOracleText.formatTags());
                if (problems == null || !expected.equals(actual)) {
                    formatOracleOk = false;
                } else if (!expected.isEmpty()) {
                    formatNonCleanMatches++;
                }
            }
        }
        if (formatNonCleanMatches < 10) {
            formatOracleOk = false;
        }
        if (!formatOracleOk) {
            failed.add("V_OBJ_FORMAT_ORACLE");
        }

        // MTL variants on V0 (motor).
        String cleanV0Mtl = cleanMtl.get("motor");
        String baseKd = "Kd 0.101961 0.101961 0.101961";
        String redKd = "Kd 0.666667 0.000000 0.000000";
        List<String> mtlVariants = new ArrayList<String>();
        mtlVariants.add(cleanV0Mtl);
        mtlVariants.add(cleanV0Mtl.replaceFirst(baseKd, "Kd 0.950000 0.950000 0.950000"));
        mtlVariants.add(cleanV0Mtl.replaceFirst(baseKd, "Kd 1.200000 0.101961 0.101961"));
        mtlVariants.add(cleanV0Mtl.replaceFirst(baseKd, "Kd -0.100000 0.101961 0.101961"));
        mtlVariants.add(cleanV0Mtl + "\nmap_Kd textures/missing.png\n");
        mtlVariants.add(cleanV0Mtl + "\nKa 0.1 0.1 0.1\nKs 0.2 0.2 0.2\nillum 2\n");
        mtlVariants.add(cleanV0Mtl.replaceFirst("d 1.000000", "d 0.500000"));
        mtlVariants.add(cleanV0Mtl + "\nnewmtl not_in_palette\nKd 0.5 0.5 0.5\nd 1.000000\n");
        mtlVariants.add(cleanV0Mtl + "\nnewmtl Material\nKd 0.5 0.5 0.5\nd 1.000000\n");
        mtlVariants.add(cleanV0Mtl.replaceFirst(baseKd, baseKd + "\n" + baseKd));
        mtlVariants.add(cleanV0Mtl.replaceFirst("newmtl common_frame\\r?\\n" + baseKd + "\\r?\\n", "newmtl common_frame\n"));
        mtlVariants.add(cleanV0Mtl.replace(redKd, "Kd 0.666667 0.005882 0.000000")); // inside 2/255
        mtlVariants.add(cleanV0Mtl.replace(redKd, "Kd 0.666667 0.012000 0.000000")); // outside 2/255

        boolean mtlOracleOk = true;
        int mtlCleanCount = 0, mtlBadCount = 0;
        for (String mtlText : mtlVariants) {
            Map<String, String> mtls = new LinkedHashMap<String, String>(cleanMtl);
            mtls.put("motor", mtlText);
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(cleanObj, mtls, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            Set<String> expected = MotorLawOracleText.mtlTags(mtlText, 0);
            Set<String> actual = problems == null ? null
                    : MotorLawOracleText.collectTags(problems, "motor", MotorLawOracleText.mtlTags());
            if (problems == null || !expected.equals(actual)) {
                mtlOracleOk = false;
            }
            if (expected.isEmpty()) {
                mtlCleanCount++;
            } else {
                mtlBadCount++;
            }
        }

        Map<String, String> strayObjs = new LinkedHashMap<String, String>(cleanObj);
        strayObjs.put("motor", cleanObj.get("motor").replaceFirst("usemtl common_frame", "usemtl stray_material"));
        Map<String, String> strayMtls = new LinkedHashMap<String, String>(cleanMtl);
        strayMtls.put("motor", cleanV0Mtl + "\nnewmtl stray_material\nKd 0.2 0.2 0.2\nd 1.000000\n");
        List<String> strayProblems = null;
        try {
            strayProblems = MotorAssetLaw.checkTierAssets(strayObjs, strayMtls, cleanBs);
        } catch (RuntimeException ignored) {
            strayProblems = null;
        }
        boolean strayOk = strayProblems != null
                && SocketLawFixtures.hasTag(strayProblems, "motor", "palette:")
                && !SocketLawFixtures.hasTag(strayProblems, "motor", "material-use:");

        if (mtlCleanCount < 2 || mtlBadCount < 8 || !strayOk) {
            mtlOracleOk = false;
        }
        if (!mtlOracleOk) {
            failed.add("V_MTL_PALETTE_ORACLE");
        }
        assertTrue("INV-CLR-53 format/palette failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkBlockstate", verdict = "V_BLOCKSTATE_ORACLE",
            note = "dropped libvulpes domain requirement from blockstate model resolution check in checkBlockstate", fails = "V_BLOCKSTATE_ORACLE", on = "2026-12-25")
    public void motorLawBlockstateRulesMatchOracle() {
        List<String> failed = new ArrayList<String>();
        String[] low = lowers();
        Map<String, String> cleanObj = MotorLawOracleText.cleanObjMap();
        Map<String, String> cleanMtl = MotorLawOracleText.cleanMtlMap();
        Map<String, String> cleanBs = MotorLawOracleText.cleanBsMap();

        List<Map<String, String>> scenarios = new ArrayList<Map<String, String>>();
        scenarios.add(new LinkedHashMap<String, String>(cleanBs));

        scenarios.add(withBs(cleanBs, "motor", mutateVariant(cleanBs.get("motor"), "inventory", null, null)));
        scenarios.add(withBs(cleanBs, "advancedmotor", mutateVariant(cleanBs.get("advancedmotor"), "extra=key", "libvulpes:models/advancedMotor.obj", null)));
        scenarios.add(withBs(cleanBs, "enhancedmotor", mutateVariant(cleanBs.get("enhancedmotor"), "facing=north", "libvulpes:models/motor.obj", null)));
        scenarios.add(withBs(cleanBs, "elitemotor", mutateVariant(cleanBs.get("elitemotor"), "facing=south", "minecraft:models/elitemotor.obj", null)));
        scenarios.add(withBs(cleanBs, "motor", mutateVariant(cleanBs.get("motor"), "facing=down", null, "NON_OBJECT")));

        boolean oracleOk = true;
        int nonEmptyExpected = 0;
        for (int s = 0; s < scenarios.size(); s++) {
            Map<String, String> bsMap = scenarios.get(s);
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(cleanObj, cleanMtl, bsMap);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            for (String stem : low) {
                Set<String> expected = MotorLawOracleText.blockstateTags(bsMap.get(stem), stem);
                Set<String> actual = problems == null ? null
                        : MotorLawOracleText.collectTags(problems, stem, MotorLawOracleText.blockstateTagsList());
                if (problems == null || !expected.equals(actual)) {
                    oracleOk = false;
                }
            }
            if (s > 0) {
                String targetStem = s == 5 ? "motor" : low[s - 1];
                if (!MotorLawOracleText.blockstateTags(bsMap.get(targetStem), targetStem).isEmpty()) {
                    nonEmptyExpected++;
                }
            }
        }
        if (nonEmptyExpected != 5) {
            oracleOk = false;
        }
        if (!oracleOk) {
            failed.add("V_BLOCKSTATE_ORACLE");
        }
        assertTrue("INV-CLR-53 blockstate failures: " + distinct(failed), failed.isEmpty());
    }

    // ---------------- pure text/Gson helpers on fresh maps ----------------

    private static Map<String, String> putObj(Map<String, String> base, String stem, String text) {
        Map<String, String> out = new LinkedHashMap<String, String>(base);
        out.put(stem, text);
        return out;
    }

    private static Map<String, String> withBs(Map<String, String> base, String stem, String json) {
        Map<String, String> out = new LinkedHashMap<String, String>(base);
        out.put(stem, json);
        return out;
    }

    private static String mutateVariant(String json, String key, String modelValue, String mode) {
        JsonObject root = new JsonParser().parse(json).getAsJsonObject();
        JsonObject variants = root.getAsJsonObject("variants");
        if (modelValue == null && mode == null) {
            variants.remove(key);
        } else if ("NON_OBJECT".equals(mode)) {
            variants.addProperty(key, 5);
        } else if (key.contains("extra")) {
            JsonObject entry = new JsonObject();
            entry.addProperty("model", modelValue);
            variants.add(key, entry);
        } else {
            JsonObject entry = variants.getAsJsonObject(key);
            entry.addProperty("model", modelValue);
        }
        return root.toString();
    }

    private static String insertAfterMtllib(String objText, String newLine) {
        StringBuilder sb = new StringBuilder();
        boolean inserted = false;
        for (String line : objText.split("\\n", -1)) {
            sb.append(line).append('\n');
            if (!inserted && line.trim().startsWith("mtllib ")) {
                sb.append(newLine).append('\n');
                inserted = true;
            }
        }
        return sb.toString();
    }

    private static String replaceFirstFace(String objText, String replacement) {
        StringBuilder sb = new StringBuilder();
        boolean done = false;
        for (String line : objText.split("\\n", -1)) {
            if (!done && line.trim().startsWith("f ")) {
                sb.append(replacement).append('\n');
                done = true;
            } else {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static String turnFirstTriIntoQuad(String objText) {
        StringBuilder sb = new StringBuilder();
        boolean done = false;
        for (String line : objText.split("\\n", -1)) {
            String t = line.trim();
            if (!done && t.startsWith("f ")) {
                String[] tok = t.split("\\s+");
                sb.append("f ").append(tok[1]).append(' ').append(tok[2]).append(' ').append(tok[3]).append(' ').append(tok[1]).append('\n');
                done = true;
            } else {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static String replaceMtllib(String objText, String newLine) {
        StringBuilder sb = new StringBuilder();
        boolean done = false;
        for (String line : objText.split("\\n", -1)) {
            if (!done && line.trim().startsWith("mtllib ")) {
                sb.append(newLine).append('\n');
                done = true;
            } else {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }
}
