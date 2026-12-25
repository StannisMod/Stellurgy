package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.MotorAssetLaw;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.lowers;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] parts of INV-CLR-53: V2 bezel/rotor recess and 8 -z rays to v2_core_blue, and adjacent tier
 * ladder delta channels A/B/C with general and per-band subset rules.
 */
public class MotorAssetRecessAndDeltaLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkV2Recess", verdict = "V_V2_RECESS_ORACLE",
            note = "relaxed V2 bezel-rotor recess minimum in checkV2Recess from 0.10D to 0.04D", fails = "V_V2_RECESS_ORACLE", on = "2026-12-25")
    @RedWitness(member = "MotorAssetLaw#checkV2Recess", verdict = "V_V2_RAYS_ORACLE",
            note = "raised failed -z ray count threshold in checkV2Recess from failedRays > 0 to failedRays > 8", fails = "V_V2_RAYS_ORACLE", on = "2026-12-25")
    public void motorLawV2RecessAndRaysMatchFormulaOracles() {
        List<String> failed = new ArrayList<String>();
        Map<String, String> baseObjs = MotorLawOracleText.cleanObjMap();
        Map<String, String> cleanMtl = MotorLawOracleText.cleanMtlMap();
        Map<String, String> cleanBs = MotorLawOracleText.cleanBsMap();

        // {recessDepth, wrongCapMode (0=none, 1=first ray only, 8=all 8 rays), offRayRotor}
        double[][] scenarios = {
                {0.05, 0, 0},
                {0.095, 0, 0},
                {0.105, 0, 0},
                {0.15, 0, 0},
                {0.14, 1, 0},
                {0.14, 8, 0},
                {0.14, 0, 1}
        };

        boolean recessOracleOk = true;
        boolean raysOracleOk = true;
        boolean sawCleanBoth = false, sawRecessOnlyFail = false, sawRaysOnlyFail = false;

        for (double[] sc : scenarios) {
            double depth = sc[0];
            int wrongCap = (int) sc[1];
            boolean offRay = sc[2] == 1.0;
            String obj = MotorLawSynthetic.v2Obj(depth, wrongCap, offRay);
            Map<String, String> objs = new LinkedHashMap<String, String>(baseObjs);
            objs.put("enhancedmotor", obj);

            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(objs, cleanMtl, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }

            List<RawTri> tris = MotorLawOracleText.parseRawTris(obj);
            boolean[] expected = MotorLawSynthetic.v2RecessAndRaysOk(tris);
            boolean subjectRecessOk = problems != null && !SocketLawFixtures.hasTag(problems, "enhancedmotor", "v2-recess:");
            boolean subjectRaysOk = problems != null && !SocketLawFixtures.hasTag(problems, "enhancedmotor", "v2-rays:");

            if (problems == null || expected[0] != subjectRecessOk) {
                recessOracleOk = false;
            }
            if (problems == null || expected[1] != subjectRaysOk) {
                raysOracleOk = false;
            }
            if (problems != null && !nonDeltaNonV2Problems(problems).isEmpty()) {
                recessOracleOk = false;
                raysOracleOk = false;
            }
            if (expected[0] && expected[1] && subjectRecessOk && subjectRaysOk) {
                sawCleanBoth = true;
            }
            if (!expected[0] && expected[1]) {
                sawRecessOnlyFail = true;
            }
            if (expected[0] && !expected[1]) {
                sawRaysOnlyFail = true;
            }
        }

        if (!sawCleanBoth || !sawRecessOnlyFail || !sawRaysOnlyFail) {
            recessOracleOk = false;
            raysOracleOk = false;
        }
        if (!recessOracleOk) {
            failed.add("V_V2_RECESS_ORACLE");
        }
        if (!raysOracleOk) {
            failed.add("V_V2_RAYS_ORACLE");
        }
        assertTrue("INV-CLR-53 V2 recess/rays failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkAdjacentDeltas", verdict = "V_DELTA_GENERAL_ORACLE",
            note = "relaxed adjacent general channel count in checkAdjacentDeltas from trueCount >= 2 to trueCount >= 1", fails = "V_DELTA_GENERAL_ORACLE", on = "2026-12-25")
    @RedWitness(member = "MotorAssetLaw#checkAdjacentDeltas", verdict = "V_DELTA_SUBSET_ORACLE",
            note = "restricted B subset requirement in checkAdjacentDeltas by adding && !chanA so combinations with A and C true skip required B", fails = "V_DELTA_SUBSET_ORACLE", on = "2026-12-25")
    public void motorLawAdjacentDeltaChannelsAndSubsetsMatchOracle() {
        List<String> failed = new ArrayList<String>();
        Map<String, String> baseObjs = MotorLawOracleText.cleanObjMap();
        Map<String, String> cleanMtl = MotorLawOracleText.cleanMtlMap();
        Map<String, String> cleanBs = MotorLawOracleText.cleanBsMap();

        boolean generalOk = true;
        boolean subsetOk = true;
        Map<Integer, Set<String>> combosByPair = new HashMap<Integer, Set<String>>();
        String[] low = lowers();
        int[][] pairs = {{0, 1}, {1, 2}, {2, 3}};

        Map<Integer, Map<String, double[][]>> champions = MotorLawSynthetic.deltaChampions();
        for (int pairIdx = 0; pairIdx < pairs.length; pairIdx++) {
            int b1 = pairs[pairIdx][0], b2 = pairs[pairIdx][1];
            String low1 = low[b1], low2 = low[b2];
            String sh1 = MotorLawSynthetic.bandGroups()[b1][0], fo1 = MotorLawSynthetic.bandGroups()[b1][1];
            String sh2 = MotorLawSynthetic.bandGroups()[b2][0], fo2 = MotorLawSynthetic.bandGroups()[b2][1];
            Set<String> combos = new HashSet<String>();
            combosByPair.put(pairIdx, combos);

            Map<String, double[][]> cm = champions.get(pairIdx);
            List<String> keys = new ArrayList<String>(cm.keySet());
            Collections.sort(keys);
            for (String k : keys) {
                double[][] p = cm.get(k);
                Map<String, String> objs = new LinkedHashMap<String, String>(baseObjs);
                objs.put(low1, MotorLawSynthetic.prismObj(b1, p[0]));
                objs.put(low2, MotorLawSynthetic.prismObj(b2, p[1]));

                List<String> problems = null;
                try {
                    problems = MotorAssetLaw.checkTierAssets(objs, cleanMtl, cleanBs);
                } catch (RuntimeException ignored) {
                    problems = null;
                }

                List<RawTri> t1 = MotorLawOracleText.parseRawTris(objs.get(low1));
                List<RawTri> t2 = MotorLawOracleText.parseRawTris(objs.get(low2));
                boolean[] ch = MotorLawSynthetic.deltaChannels(t1, sh1, fo1, t2, sh2, fo2);
                boolean a = ch[0], b = ch[1], c = ch[2];
                combos.add((a ? "A" : "-") + (b ? "B" : "-") + (c ? "C" : "-"));

                int trueCount = (a ? 1 : 0) + (b ? 1 : 0) + (c ? 1 : 0);
                boolean expectedGeneral = trueCount >= 2 && (a || c);
                boolean expectedSubset;
                if (b2 == 1) {
                    expectedSubset = a && b;
                } else if (b2 == 2) {
                    expectedSubset = a && c;
                } else {
                    expectedSubset = a && b && c;
                }

                String pairPrefix = low1 + "->" + low2 + ":";
                boolean subjectGeneral = problems != null
                        && !SocketLawFixtures.hasProblemWith(problems, pairPrefix, "delta-general:");
                boolean subjectSubset = problems != null
                        && !SocketLawFixtures.hasProblemWith(problems, pairPrefix, "delta-subset:");

                if (problems == null || expectedGeneral != subjectGeneral) {
                    generalOk = false;
                }
                if (problems == null || expectedSubset != subjectSubset) {
                    subsetOk = false;
                }
            }
        }

        // Clean packaged corpus passes all three adjacent general and subset rules.
        List<String> cleanProblems = null;
        try {
            cleanProblems = MotorAssetLaw.checkTierAssets(baseObjs, cleanMtl, cleanBs);
        } catch (RuntimeException ignored) {
            cleanProblems = null;
        }
        boolean cleanDeltasClean = cleanProblems != null;
        if (cleanProblems != null) {
            for (String p : cleanProblems) {
                if (p != null && (p.contains("delta-general:") || p.contains("delta-subset:"))) {
                    cleanDeltasClean = false;
                }
            }
        }

        boolean allEightCombosPerPair = true;
        for (int pairIdx = 0; pairIdx < 3; pairIdx++) {
            if (combosByPair.get(pairIdx).size() != 8) {
                allEightCombosPerPair = false;
            }
        }

        if (!generalOk || !cleanDeltasClean || !allEightCombosPerPair) {
            failed.add("V_DELTA_GENERAL_ORACLE");
        }
        if (!subsetOk || !cleanDeltasClean) {
            failed.add("V_DELTA_SUBSET_ORACLE");
        }
        assertTrue("INV-CLR-53 adjacent delta failures: " + distinct(failed), failed.isEmpty());
    }

    private static List<String> nonDeltaNonV2Problems(List<String> problems) {
        List<String> out = new ArrayList<String>();
        for (String p : problems) {
            if (p != null && !p.contains("delta-") && !p.contains("v2-recess:") && !p.contains("v2-rays:")) {
                out.add(p);
            }
        }
        return out;
    }
}
