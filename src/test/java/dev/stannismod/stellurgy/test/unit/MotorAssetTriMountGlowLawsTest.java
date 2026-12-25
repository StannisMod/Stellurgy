package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.MotorAssetLaw;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.lowers;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] parts of INV-CLR-53: triangle budget, bounds, Mount interface, canonical geometry digests,
 * focal/shell triangle-count shares and glow area/zone rules. Oracles compute from OBJ text directly.
 */
public class MotorAssetTriMountGlowLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkBudgetAndBounds", verdict = "V_TRI_BOUNDS_ORACLE",
            note = "dropped the 200 triangle upper cap in checkBudgetAndBounds leaving only the 320 fragment cap", fails = "V_TRI_BOUNDS_ORACLE", on = "2026-12-25")
    public void motorLawTriBoundsRulesMatchOracle() {
        List<String> failed = new ArrayList<String>();
        String[] low = lowers();
        Map<String, String> cleanMtl = MotorLawOracleText.cleanMtlMap();
        Map<String, String> cleanBs = MotorLawOracleText.cleanBsMap();

        List<Map<String, String>> scenarios = new ArrayList<Map<String, String>>();
        scenarios.add(MotorLawOracleText.cleanObjMap());
        scenarios.add(mapWith("motor", appendLastFace(MotorLawOracleText.cleanObjMap().get("motor"), 45))); // 213 > 200, < 320
        scenarios.add(mapWith("motor", appendLastFace(MotorLawOracleText.cleanObjMap().get("motor"), 32))); // exact 200
        scenarios.add(mapWith("motor", appendLastFace(MotorLawOracleText.cleanObjMap().get("motor"), 33))); // 201
        scenarios.add(mapWith("advancedmotor", dropFacesAfter(MotorLawOracleText.cleanObjMap().get("advancedmotor"), 128))); // exact 128
        scenarios.add(mapWith("advancedmotor", dropFacesAfter(MotorLawOracleText.cleanObjMap().get("advancedmotor"), 127))); // 127
        scenarios.add(mapWith("enhancedmotor", setNonMountAxis(MotorLawOracleText.cleanObjMap().get("enhancedmotor"), 0, 0, 1.2)));
        scenarios.add(mapWith("elitemotor", setNonMountAxis(MotorLawOracleText.cleanObjMap().get("elitemotor"), 0, 1, 0.95)));
        scenarios.add(mapWith("motor", scaleAllVertexZ(MotorLawOracleText.cleanObjMap().get("motor"), 0.8))); // in box, maxZ = 0.8

        boolean oracleOk = true;
        for (Map<String, String> m : scenarios) {
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(m, cleanMtl, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            for (String stem : low) {
                String obj = m.get(stem);
                List<double[]> verts = new ArrayList<double[]>();
                int triCount = 0;
                for (String raw : obj.split("\\r?\\n")) {
                    String s = raw.trim();
                    if (s.startsWith("v ")) {
                        String[] t = s.split("\\s+");
                        verts.add(new double[]{Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3])});
                    } else if (s.startsWith("f ") || s.startsWith("f\t")) {
                        if (s.split("\\s+").length == 4) {
                            triCount++;
                        }
                    }
                }
                boolean triOk = triCount >= 128 && triCount <= 200;
                boolean boundsOk = !verts.isEmpty();
                double maxZ = Double.NEGATIVE_INFINITY;
                for (double[] p : verts) {
                    if (p[0] < -1e-6 || p[0] > 1 + 1e-6 || p[1] < -1e-6 || p[1] > 0.875 + 1e-6 || p[2] < -1e-6 || p[2] > 1 + 1e-6) {
                        boundsOk = false;
                    }
                    if (p[2] > maxZ) {
                        maxZ = p[2];
                    }
                }
                if (verts.isEmpty() || Math.abs(maxZ - 1.0) > 1e-6) {
                    boundsOk = false;
                }

                Set<String> expected = new LinkedHashSet<String>();
                if (!triOk) {
                    expected.add("tri:");
                }
                if (!boundsOk) {
                    expected.add("bounds:");
                }
                Set<String> actual = problems == null ? null
                        : SocketLawFixtures.collectTagsForStem(problems, stem, new String[]{"tri:", "bounds:"});
                if (problems == null || !expected.equals(actual)) {
                    oracleOk = false;
                }
            }
        }
        if (!oracleOk) {
            failed.add("V_TRI_BOUNDS_ORACLE");
        }
        assertTrue("INV-CLR-53 tri/bounds failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkMounts", verdict = "V_MOUNT_ORACLE",
            note = "inverted multiset comparison in checkMounts from !multisetsMatchWithin to multisetsMatchWithin", fails = "V_MOUNT_ORACLE", on = "2026-12-25")
    @RedWitness(member = "MotorAssetLaw#checkGeometryDigests", verdict = "V_DIGEST_ORACLE",
            note = "inverted duplicate digest check in checkGeometryDigests from !digests.add(digest) to digests.add(digest)", fails = "V_DIGEST_ORACLE", on = "2026-12-25")
    public void motorLawMountAndDigestRulesMatchOracle() {
        List<String> failed = new ArrayList<String>();
        String[] low = lowers();
        Map<String, String> cleanMtl = MotorLawOracleText.cleanMtlMap();
        Map<String, String> cleanBs = MotorLawOracleText.cleanBsMap();

        // ---------- Mount interface oracle ----------
        List<Map<String, String>> mountScenarios = new ArrayList<Map<String, String>>();
        Map<String, String> mClean = MotorLawOracleText.cleanObjMap();
        mountScenarios.add(mClean);

        Map<String, String> onePerturbed = MotorLawOracleText.cleanObjMap();
        onePerturbed.put("advancedmotor", perturbMountX(onePerturbed.get("advancedmotor"), 0.25));
        mountScenarios.add(onePerturbed);

        Map<String, String> allPerturbed = MotorLawOracleText.cleanObjMap();
        for (String stem : low) {
            allPerturbed.put(stem, perturbMountX(allPerturbed.get(stem), 0.25));
        }
        mountScenarios.add(allPerturbed);

        Map<String, String> allZScaled = MotorLawOracleText.cleanObjMap();
        for (String stem : low) {
            allZScaled.put(stem, scaleMountZ(allZScaled.get(stem), 0.2));
        }
        mountScenarios.add(allZScaled);

        Map<String, String> oneDroppedMount = MotorLawOracleText.cleanObjMap();
        oneDroppedMount.put("elitemotor", dropFirstMountVertex(oneDroppedMount.get("elitemotor")));
        mountScenarios.add(oneDroppedMount);

        boolean mountOk = true;
        for (Map<String, String> m : mountScenarios) {
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(m, cleanMtl, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            for (String stem : low) {
                List<double[]> mv = MotorLawOracleText.mountVerts(m.get(stem));
                List<double[]> ref = MotorLawOracleText.mountVerts(m.get("motor"));
                boolean ok = mv.size() == 24;
                if (!mv.isEmpty()) {
                    double minX = 1e9, maxX = -1e9, minY = 1e9, maxY = -1e9, minZ = 1e9, maxZ = -1e9;
                    for (double[] p : mv) {
                        minX = Math.min(minX, p[0]);
                        maxX = Math.max(maxX, p[0]);
                        minY = Math.min(minY, p[1]);
                        maxY = Math.max(maxY, p[1]);
                        minZ = Math.min(minZ, p[2]);
                        maxZ = Math.max(maxZ, p[2]);
                    }
                    ok = ok && Math.abs(minX) <= 1e-6 && Math.abs(maxX - 1.0) <= 1e-6
                            && Math.abs(minY) <= 1e-6 && Math.abs(maxY - 0.875) <= 1e-6
                            && Math.abs(minZ) <= 1e-6 && maxZ >= 0.5 && maxZ <= 0.8;
                }
                if (!MotorLawOracleText.multisetsMatch(ref, mv, 1.0e-6)) {
                    ok = false;
                }
                boolean subjectOk = problems != null && !SocketLawFixtures.hasTag(problems, stem, "mount:");
                if (problems == null || ok != subjectOk) {
                    mountOk = false;
                }
            }
        }
        if (!mountOk) {
            failed.add("V_MOUNT_ORACLE");
        }

        // ---------- Canonical geometry digest distinctness oracle ----------
        List<Map<String, String>> digestScenarios = new ArrayList<Map<String, String>>();
        digestScenarios.add(MotorLawOracleText.cleanObjMap());

        Map<String, String> copyOne = MotorLawOracleText.cleanObjMap();
        copyOne.put("advancedmotor", copyOne.get("motor"));
        digestScenarios.add(copyOne);

        Map<String, String> twoPairs = MotorLawOracleText.cleanObjMap();
        twoPairs.put("advancedmotor", twoPairs.get("motor"));
        twoPairs.put("elitemotor", twoPairs.get("enhancedmotor"));
        digestScenarios.add(twoPairs);

        Map<String, String> shiftedSmall = MotorLawOracleText.cleanObjMap();
        shiftedSmall.put("enhancedmotor", perturbFirstNonMountZ(shiftedSmall.get("enhancedmotor"), 0.004));
        digestScenarios.add(shiftedSmall);

        // Copy motor into advancedmotor, then perturb one non-Mount z inside the SAME 1e-5 rounding bucket:
        // exact coordinate changes, canonical 1e-5-rounded geometry unchanged -> digest must STILL collide.
        Map<String, String> subTickCopy = MotorLawOracleText.cleanObjMap();
        subTickCopy.put("advancedmotor", sameBucketPerturbFirstNonMountZ(subTickCopy.get("motor")));
        digestScenarios.add(subTickCopy);

        boolean digestOk = true;
        for (Map<String, String> m : digestScenarios) {
            Set<String> digests = new HashSet<String>();
            for (String stem : low) {
                digests.add(MotorLawOracleText.canonicalDigest(m.get(stem)));
            }
            boolean expectedDistinct = digests.size() == 4;
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(m, cleanMtl, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            boolean subjectDistinct = true;
            if (problems != null) {
                for (String stem : low) {
                    if (SocketLawFixtures.hasTag(problems, stem, "geometry-digest:")) {
                        subjectDistinct = false;
                    }
                }
            }
            if (problems == null || expectedDistinct != subjectDistinct) {
                digestOk = false;
            }
        }
        if (!digestOk) {
            failed.add("V_DIGEST_ORACLE");
        }
        assertTrue("INV-CLR-53 mount/digest failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkSharesAndGlow", verdict = "V_SHARES_ORACLE",
            note = "changed focal/shell share violation connective in checkSharesAndGlow from || to &&", fails = "V_SHARES_ORACLE", on = "2026-12-25")
    public void motorLawSharesRulesMatchOracle() {
        List<String> failed = new ArrayList<String>();
        String[] low = lowers();
        Map<String, String> cleanMtl = MotorLawOracleText.cleanMtlMap();
        Map<String, String> cleanBs = MotorLawOracleText.cleanBsMap();

        List<Map<String, String>> scenarios = new ArrayList<Map<String, String>>();
        scenarios.add(MotorLawOracleText.cleanObjMap());
        scenarios.add(mapWith("enhancedmotor", dropGroupFaces(MotorLawOracleText.cleanObjMap().get("enhancedmotor"), "Bearing", 5)));
        scenarios.add(mapWith("motor", dropGroupFaces(MotorLawOracleText.cleanObjMap().get("motor"), "Bearing", 40)));
        scenarios.add(mapWith("elitemotor", dropGroupFaces(MotorLawOracleText.cleanObjMap().get("elitemotor"), "Core", 96)));
        scenarios.add(mapWith("elitemotor", dropGroupFaces(MotorLawOracleText.cleanObjMap().get("elitemotor"), "Core", 50)));
        scenarios.add(mapWith("advancedmotor", dropGroupFaces(MotorLawOracleText.cleanObjMap().get("advancedmotor"), "Shroud", 30)));

        boolean sharesOk = true;
        int expectedFails = 0;
        for (Map<String, String> m : scenarios) {
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(m, cleanMtl, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            for (int b = 0; b < 4; b++) {
                String stem = low[b];
                String sh = MotorLawSynthetic.bandGroups()[b][0], fo = MotorLawSynthetic.bandGroups()[b][1];
                int total = 0, shellN = 0, focalN = 0;
                String curGroup = null;
                for (String raw : m.get(stem).split("\\r?\\n")) {
                    String s = raw.trim();
                    if (s.startsWith("o ")) {
                        String[] tok = s.split("\\s+");
                        curGroup = tok.length > 1 ? tok[1] : null;
                    } else if (s.startsWith("f ") || s.startsWith("f\t")) {
                        if (s.split("\\s+").length == 4) {
                            total++;
                            if (sh.equals(curGroup)) {
                                shellN++;
                            }
                            if (fo.equals(curGroup)) {
                                focalN++;
                            }
                        }
                    }
                }
                double focalShare = total > 0 ? focalN / (double) total : 0.0;
                double shellShare = total > 0 ? shellN / (double) total : 0.0;
                boolean oracleShareOk = total > 0 && focalShare >= MotorLawSynthetic.focalMin(b)
                        && shellShare <= MotorLawSynthetic.shellMax(b);
                boolean subjectShareOk = problems != null && !SocketLawFixtures.hasTag(problems, stem, "shares:");
                if (problems == null || oracleShareOk != subjectShareOk) {
                    sharesOk = false;
                }
                if (!oracleShareOk) {
                    expectedFails++;
                }
            }
        }
        if (expectedFails < 4) {
            sharesOk = false;
        }
        if (!sharesOk) {
            failed.add("V_SHARES_ORACLE");
        }
        assertTrue("INV-CLR-53 shares failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-53")
    @RedWitness(member = "MotorAssetLaw#checkSharesAndGlow", verdict = "V_GLOW_ORACLE",
            note = "changed glow area/zone violation connective in checkSharesAndGlow from || to &&", fails = "V_GLOW_ORACLE", on = "2026-12-25")
    public void motorLawGlowRulesMatchFormulaOracle() {
        List<String> failed = new ArrayList<String>();
        Map<String, String> baseObjs = MotorLawOracleText.cleanObjMap();
        Map<String, String> cleanMtl = MotorLawOracleText.cleanMtlMap();
        Map<String, String> cleanBs = MotorLawOracleText.cleanBsMap();

        boolean glowOk = true;
        int passCount = 0, areaOnlyFail = 0, zoneOnlyFail = 0;

        double[][] v2Cases = {{0.04, 1}, {0.05, 3}, {0.06, 2}, {0.035, 4}, {0.08, 2}};
        for (double[] c : v2Cases) {
            String obj = MotorLawSynthetic.glowObj(2, c[0], (int) c[1], 60, 66, 0.06);
            Map<String, String> objs = new LinkedHashMap<String, String>(baseObjs);
            objs.put("enhancedmotor", obj);
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(objs, cleanMtl, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            List<RawTri> tris = MotorLawOracleText.parseRawTris(obj);
            double share = MotorLawSynthetic.glowAreaShare(tris, MotorLawSynthetic.glowMats(2));
            int zones = MotorLawSynthetic.glowZones(tris, MotorLawSynthetic.glowMats(2));
            boolean expectedOk = share <= MotorLawSynthetic.glowAreaCap(2) && zones <= MotorLawSynthetic.glowZoneCap(2);
            boolean subjectOk = problems != null && !SocketLawFixtures.hasTag(problems, "enhancedmotor", "glow:");
            if (problems == null || expectedOk != subjectOk) {
                glowOk = false;
            }
            if (problems != null && !nonTargetNonDeltaProblems(problems, "enhancedmotor", "glow:").isEmpty()) {
                glowOk = false;
            }
            if (expectedOk) {
                passCount++;
            }
            if (!expectedOk && share > MotorLawSynthetic.glowAreaCap(2) && zones <= MotorLawSynthetic.glowZoneCap(2)) {
                areaOnlyFail++;
            }
            if (!expectedOk && zones > MotorLawSynthetic.glowZoneCap(2) && share <= MotorLawSynthetic.glowAreaCap(2)) {
                zoneOnlyFail++;
            }
        }

        double[][] v3Cases = {{0.04, 1}, {0.06, 3}, {0.04, 4}, {0.145, 1}};
        for (double[] c : v3Cases) {
            String obj = MotorLawSynthetic.glowObj(3, c[0], (int) c[1], 70, 60, 0.06);
            Map<String, String> objs = new LinkedHashMap<String, String>(baseObjs);
            objs.put("elitemotor", obj);
            List<String> problems = null;
            try {
                problems = MotorAssetLaw.checkTierAssets(objs, cleanMtl, cleanBs);
            } catch (RuntimeException ignored) {
                problems = null;
            }
            List<RawTri> tris = MotorLawOracleText.parseRawTris(obj);
            double share = MotorLawSynthetic.glowAreaShare(tris, MotorLawSynthetic.glowMats(3));
            int zones = MotorLawSynthetic.glowZones(tris, MotorLawSynthetic.glowMats(3));
            boolean expectedOk = share <= MotorLawSynthetic.glowAreaCap(3) && zones <= MotorLawSynthetic.glowZoneCap(3);
            boolean subjectOk = problems != null && !SocketLawFixtures.hasTag(problems, "elitemotor", "glow:");
            if (problems == null || expectedOk != subjectOk) {
                glowOk = false;
            }
            if (problems != null && !nonTargetNonDeltaProblems(problems, "elitemotor", "glow:").isEmpty()) {
                glowOk = false;
            }
            if (expectedOk) {
                passCount++;
            }
            if (!expectedOk && share > MotorLawSynthetic.glowAreaCap(3) && zones <= MotorLawSynthetic.glowZoneCap(3)) {
                areaOnlyFail++;
            }
            if (!expectedOk && zones > MotorLawSynthetic.glowZoneCap(3) && share <= MotorLawSynthetic.glowAreaCap(3)) {
                zoneOnlyFail++;
            }
        }

        if (passCount < 4 || areaOnlyFail < 2 || zoneOnlyFail < 2) {
            glowOk = false;
        }
        if (!glowOk) {
            failed.add("V_GLOW_ORACLE");
        }
        assertTrue("INV-CLR-53 glow failures: " + distinct(failed), failed.isEmpty());
    }

    // ---------------- direct pure text helpers ----------------

    static List<String> nonTargetNonDeltaProblems(List<String> problems, String stem, String targetTag) {
        List<String> out = new ArrayList<String>();
        for (String p : problems) {
            if (p != null && p.startsWith(stem + ":") && !p.contains(targetTag)
                    && !p.contains("delta-") && !p.contains("v2-rays:") && !p.contains("v2-recess:")) {
                out.add(p);
            }
        }
        return out;
    }

    private static Map<String, String> mapWith(String stem, String objText) {
        Map<String, String> out = MotorLawOracleText.cleanObjMap();
        out.put(stem, objText);
        return out;
    }

    private static String appendLastFace(String obj, int times) {
        String lastF = null;
        for (String l : obj.split("\\r?\\n")) {
            if (l.trim().startsWith("f ")) {
                lastF = l.trim();
            }
        }
        StringBuilder sb = new StringBuilder(obj);
        if (lastF != null) {
            for (int i = 0; i < times; i++) {
                sb.append('\n').append(lastF);
            }
        }
        return sb.toString();
    }

    private static String dropFacesAfter(String obj, int keepTotal) {
        StringBuilder sb = new StringBuilder();
        int seen = 0;
        for (String l : obj.split("\\r?\\n")) {
            if (l.trim().startsWith("f ")) {
                seen++;
                if (seen > keepTotal) {
                    continue;
                }
            }
            sb.append(l).append('\n');
        }
        return sb.toString();
    }

    private static String dropGroupFaces(String obj, String group, int dropCount) {
        StringBuilder sb = new StringBuilder();
        String cur = null;
        int dropped = 0;
        for (String l : obj.split("\\r?\\n")) {
            String t = l.trim();
            if (t.startsWith("o ")) {
                cur = t.substring(2).trim();
            }
            if (t.startsWith("f ") && group.equals(cur) && dropped < dropCount) {
                dropped++;
                continue;
            }
            sb.append(l).append('\n');
        }
        return sb.toString();
    }

    private static String setNonMountAxis(String obj, int which, int axisIdx, double value) {
        String[] lines = obj.split("\\n", -1);
        String cur = null;
        int idx = 0;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("o ")) {
                cur = t.substring(2).trim();
            }
            if (t.startsWith("v ") && cur != null && !"Mount".equals(cur)) {
                if (idx == which) {
                    String[] tok = t.split("\\s+");
                    tok[1 + axisIdx] = String.format(Locale.ROOT, "%.6f", value);
                    lines[i] = tok[0] + " " + tok[1] + " " + tok[2] + " " + tok[3];
                    break;
                }
                idx++;
            }
        }
        return join(lines);
    }

    private static String scaleAllVertexZ(String obj, double factor) {
        List<String> out = new ArrayList<String>();
        for (String l : obj.split("\\r?\\n")) {
            String t = l.trim();
            if (t.startsWith("v ")) {
                String[] tok = t.split("\\s+");
                double z = Double.parseDouble(tok[3]) * factor;
                out.add("v " + tok[1] + " " + tok[2] + " " + String.format(Locale.ROOT, "%.6f", z));
            } else {
                out.add(l);
            }
        }
        return join(out.toArray(new String[0]));
    }

    private static String perturbMountX(String obj, double newX) {
        String[] lines = obj.split("\\n", -1);
        boolean inMount = false;
        int count = 0;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("o ")) {
                inMount = "Mount".equals(t.substring(2).trim());
            } else if (inMount && t.startsWith("v ")) {
                count++;
                if (count == 1) {
                    String[] tok = t.split("\\s+");
                    lines[i] = "v " + String.format(Locale.ROOT, "%.6f", newX) + " " + tok[2] + " " + tok[3];
                    break;
                }
            }
        }
        return join(lines);
    }

    private static String scaleMountZ(String obj, double scale) {
        List<String> out = new ArrayList<String>();
        boolean inMount = false;
        for (String l : obj.split("\\r?\\n")) {
            String t = l.trim();
            if (t.startsWith("o ")) {
                inMount = "Mount".equals(t.substring(2).trim());
            }
            if (inMount && t.startsWith("v ")) {
                String[] tok = t.split("\\s+");
                double z = Double.parseDouble(tok[3]) * scale;
                out.add("v " + tok[1] + " " + tok[2] + " " + String.format(Locale.ROOT, "%.6f", z));
            } else {
                out.add(l);
            }
        }
        return join(out.toArray(new String[0]));
    }

    private static String dropFirstMountVertex(String obj) {
        List<String> out = new ArrayList<String>();
        boolean inMount = false;
        boolean dropped = false;
        for (String l : obj.split("\\r?\\n")) {
            String t = l.trim();
            if (t.startsWith("o ")) {
                inMount = "Mount".equals(t.substring(2).trim());
            }
            if (!dropped && inMount && t.startsWith("v ")) {
                dropped = true;
                continue;
            }
            out.add(l);
        }
        return join(out.toArray(new String[0]));
    }

    private static String perturbFirstNonMountZ(String obj, double delta) {
        String[] lines = obj.split("\\n", -1);
        String cur = null;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("o ")) {
                cur = t.substring(2).trim();
            }
            if (t.startsWith("v ") && cur != null && !"Mount".equals(cur)) {
                String[] tok = t.split("\\s+");
                double z = Double.parseDouble(tok[3]) + delta;
                lines[i] = "v " + tok[1] + " " + tok[2] + " " + String.format(Locale.ROOT, "%.6f", z);
                break;
            }
        }
        return join(lines);
    }

    private static String sameBucketPerturbFirstNonMountZ(String obj) {
        String[] lines = obj.split("\\n", -1);
        String cur = null;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.startsWith("o ")) {
                cur = t.substring(2).trim();
            }
            if (t.startsWith("v ") && cur != null && !"Mount".equals(cur)) {
                String[] tok = t.split("\\s+");
                double z = Double.parseDouble(tok[3]);
                long q = Math.round(z * 100000.0D);
                double zNew = (q + 0.25D) / 100000.0D;
                lines[i] = "v " + tok[1] + " " + tok[2] + " " + String.format(Locale.ROOT, "%.6f", zNew);
                break;
            }
        }
        return join(lines);
    }

    private static String join(String[] lines) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(lines[i]);
        }
        return sb.toString();
    }
}
