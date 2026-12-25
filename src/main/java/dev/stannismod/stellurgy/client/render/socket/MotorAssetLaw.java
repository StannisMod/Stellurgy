package dev.stannismod.stellurgy.client.render.socket;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pure checker of the four libVulpes motor tier OBJ/MTL/blockstate assets against their ratified
 * interface, palette, share, glow, recess and adjacent-delta rules. Map keys are the lowercase model
 * stems {@code motor}, {@code advancedmotor}, {@code enhancedmotor}, {@code elitemotor}.
 */
public final class MotorAssetLaw {

    private MotorAssetLaw() {
    }

    public static List<String> checkTierAssets(Map<String, String> objByStem, Map<String, String> mtlByStem,
                                               Map<String, String> blockstateJsonByStem) {
        List<String> problems = new ArrayList<String>();
        List<BandCfg> bands = bandConfigs();
        if (objByStem == null || mtlByStem == null || blockstateJsonByStem == null) {
            problems.add("inputs: asset maps must be non-null");
            return Collections.unmodifiableList(problems);
        }

        Map<String, ObjData> parsedObjs = new LinkedHashMap<String, ObjData>();
        Map<String, Set<String>> mtlNamesByLower = new HashMap<String, Set<String>>();

        for (BandCfg cfg : bands) {
            String objText = objByStem.get(cfg.lower);
            String mtlText = mtlByStem.get(cfg.lower);
            String bsJson = blockstateJsonByStem.get(cfg.lower);
            if (objText == null) {
                problems.add(cfg.lower + ": missing obj text (missing)");
            }
            if (mtlText == null) {
                problems.add(cfg.lower + ": missing mtl text (missing)");
            }
            if (bsJson == null) {
                problems.add(cfg.lower + ": missing blockstate json (missing)");
            }

            if (mtlText != null) {
                MtlData mtl = parseMtl(mtlText);
                mtlNamesByLower.put(cfg.lower, mtl.kd.keySet());
                checkMtlPalette(problems, cfg, mtl);
            }
            if (objText != null) {
                ObjData obj = parseObj(objText);
                parsedObjs.put(cfg.lower, obj);
                Set<String> mtlNames = mtlNamesByLower.get(cfg.lower);
                checkObjFormatAndGroups(problems, cfg, obj, mtlNames);
                checkBudgetAndBounds(problems, cfg, obj);
                checkSharesAndGlow(problems, cfg, obj);
                if ("V2".equals(cfg.band)) {
                    checkV2Recess(problems, cfg, obj);
                }
            }
            if (bsJson != null) {
                checkBlockstate(problems, cfg, bsJson);
            }
        }

        checkMounts(problems, parsedObjs);
        checkGeometryDigests(problems, parsedObjs);
        for (int i = 0; i < bands.size() - 1; i++) {
            BandCfg c1 = bands.get(i);
            BandCfg c2 = bands.get(i + 1);
            ObjData o1 = parsedObjs.get(c1.lower);
            ObjData o2 = parsedObjs.get(c2.lower);
            if (o1 != null && o2 != null) {
                checkAdjacentDeltas(problems, c1, o1, c2, o2);
            }
        }
        return Collections.unmodifiableList(problems);
    }

    // ---- OBJ / MTL text parsing (private POJOs; no static state) ----

    private static final class FaceRec {
        final String group;
        String mat;
        final int[] vi;
        final int[] ni;

        FaceRec(String group, int[] vi, int[] ni) {
            this.group = group;
            this.vi = vi;
            this.ni = ni;
        }
    }

    private static final class ObjData {
        final List<double[]> verts = new ArrayList<double[]>();
        final List<String> oNames = new ArrayList<String>();
        final List<String> mtllibs = new ArrayList<String>();
        final List<String> usemtls = new ArrayList<String>();
        final Map<String, List<double[]>> groupVerts = new HashMap<String, List<double[]>>();
        final Map<String, List<FaceRec>> groupFaces = new HashMap<String, List<FaceRec>>();
        final List<FaceRec> faces = new ArrayList<FaceRec>();
        int vnCount;
        int vtCount;
        int badFaceLines;
        int badVertexLines;
    }

    private static ObjData parseObj(String text) {
        ObjData data = new ObjData();
        String currentGroup = null;
        String currentMat = null;
        String[] lines = text.split("\\r?\\n", -1);
        for (String rawLine : lines) {
            String s = rawLine.trim();
            if (s.isEmpty() || s.startsWith("#")) {
                continue;
            }
            String[] tok = s.split("\\s+");
            String head = tok[0];
            if ("o".equals(head)) {
                String name = tok.length >= 2 ? tok[1] : "";
                currentGroup = name;
                data.oNames.add(name);
                if (!data.groupVerts.containsKey(name)) {
                    data.groupVerts.put(name, new ArrayList<double[]>());
                    data.groupFaces.put(name, new ArrayList<FaceRec>());
                }
            } else if ("v".equals(head)) {
                if (tok.length != 4) {
                    data.badVertexLines++;
                    continue;
                }
                try {
                    double[] p = new double[]{
                            Double.parseDouble(tok[1]), Double.parseDouble(tok[2]), Double.parseDouble(tok[3])
                    };
                    data.verts.add(p);
                    if (currentGroup != null) {
                        List<double[]> gv = data.groupVerts.get(currentGroup);
                        if (gv != null) {
                            gv.add(p);
                        }
                    }
                } catch (NumberFormatException e) {
                    data.badVertexLines++;
                }
            } else if ("vn".equals(head)) {
                data.vnCount++;
            } else if ("vt".equals(head)) {
                data.vtCount++;
            } else if ("mtllib".equals(head)) {
                data.mtllibs.add(tok.length >= 2 ? tok[1] : "");
            } else if ("usemtl".equals(head)) {
                currentMat = tok.length >= 2 ? tok[1] : "";
                data.usemtls.add(currentMat);
            } else if ("f".equals(head)) {
                if (tok.length != 4) {
                    data.badFaceLines++;
                    continue;
                }
                int[] vi = new int[3];
                int[] ni = new int[3];
                boolean ok = true;
                for (int k = 0; k < 3; k++) {
                    String ref = tok[k + 1];
                    String[] parts = ref.split("//", -1);
                    if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()
                            || !isDigits(parts[0]) || !isDigits(parts[1])) {
                        ok = false;
                        break;
                    }
                    try {
                        vi[k] = Integer.parseInt(parts[0]) - 1;
                        ni[k] = Integer.parseInt(parts[1]) - 1;
                    } catch (NumberFormatException e) {
                        ok = false;
                        break;
                    }
                }
                if (!ok) {
                    data.badFaceLines++;
                    continue;
                }
                FaceRec face = new FaceRec(currentGroup, vi, ni);
                face.mat = currentMat;
                data.faces.add(face);
                if (currentGroup != null && data.groupFaces.containsKey(currentGroup)) {
                    data.groupFaces.get(currentGroup).add(face);
                }
            }
        }
        return data;
    }

    private static final class MtlData {
        final Map<String, double[]> kd = new LinkedHashMap<String, double[]>();
        final List<String> directiveErrors = new ArrayList<String>();
        final List<String> dErrors = new ArrayList<String>();
        final List<String> rangeErrors = new ArrayList<String>();
        final List<String> structureErrors = new ArrayList<String>();
    }

    private static MtlData parseMtl(String text) {
        MtlData mtl = new MtlData();
        String currentName = null;
        String[] lines = text.split("\\r?\\n", -1);
        for (String rawLine : lines) {
            String s = rawLine.trim();
            if (s.isEmpty() || s.startsWith("#")) {
                continue;
            }
            String[] tok = s.split("\\s+");
            String head = tok[0];
            if ("newmtl".equals(head)) {
                if (tok.length != 2 || tok[1].trim().isEmpty()) {
                    mtl.structureErrors.add("newmtl arity");
                    currentName = null;
                    continue;
                }
                currentName = tok[1];
                if (mtl.kd.containsKey(currentName)) {
                    mtl.structureErrors.add("duplicate newmtl " + currentName);
                }
                mtl.kd.put(currentName, null);
            } else if ("Kd".equals(head)) {
                if (tok.length != 4 || currentName == null) {
                    mtl.structureErrors.add("Kd arity or missing newmtl");
                    continue;
                }
                try {
                    double[] rgb = new double[]{
                            Double.parseDouble(tok[1]), Double.parseDouble(tok[2]), Double.parseDouble(tok[3])
                    };
                    if (rgb[0] < 0.0D || rgb[0] > 1.0D || rgb[1] < 0.0D || rgb[1] > 1.0D
                            || rgb[2] < 0.0D || rgb[2] > 1.0D
                            || Double.isNaN(rgb[0]) || Double.isNaN(rgb[1]) || Double.isNaN(rgb[2])) {
                        mtl.rangeErrors.add(currentName);
                    }
                    if (mtl.kd.put(currentName, rgb) != null) {
                        mtl.structureErrors.add("duplicate Kd " + currentName);
                    }
                } catch (NumberFormatException e) {
                    mtl.structureErrors.add("non-numeric Kd " + currentName);
                }
            } else if ("d".equals(head)) {
                boolean ok = tok.length == 2;
                if (ok) {
                    try {
                        double dv = Double.parseDouble(tok[1]);
                        ok = Math.abs(dv - 1.0D) <= 1.0e-6D;
                    } catch (NumberFormatException e) {
                        ok = false;
                    }
                }
                if (!ok) {
                    mtl.dErrors.add(s);
                }
            } else {
                mtl.directiveErrors.add(head);
            }
        }
        return mtl;
    }

    private static boolean isDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    // ---- Per-asset checks ----

    private static void checkMtlPalette(List<String> problems, BandCfg cfg, MtlData mtl) {
        String tag = cfg.lower + ": ";
        if (!mtl.directiveErrors.isEmpty()) {
            problems.add(tag + "mtl-directive: disallowed .mtl directives " + mtl.directiveErrors);
        }
        if (!mtl.dErrors.isEmpty()) {
            problems.add(tag + "mtl-d: d directive must be d 1.000000, violations " + mtl.dErrors);
        }
        if (!mtl.structureErrors.isEmpty()) {
            problems.add(tag + "mtl-structure: " + mtl.structureErrors);
        }
        if (!mtl.rangeErrors.isEmpty()) {
            problems.add(tag + "mtl-kd-range: Kd components must lie in 0..1 for " + mtl.rangeErrors);
        }
        for (Map.Entry<String, double[]> e : mtl.kd.entrySet()) {
            String name = e.getKey();
            Integer expectedHex = cfg.palette.get(name);
            if (expectedHex == null || isAnonymousMaterialName(name)) {
                problems.add(tag + "palette: newmtl " + name + " is outside the allowed " + cfg.band + " palette");
                continue;
            }
            double[] kd = e.getValue();
            if (kd == null) {
                problems.add(tag + "mtl-kd-hex: newmtl " + name + " has no Kd");
                continue;
            }
            double tol = 2.0D / 255.0D;
            double er = ((expectedHex >> 16) & 0xFF) / 255.0D;
            double eg = ((expectedHex >> 8) & 0xFF) / 255.0D;
            double eb = (expectedHex & 0xFF) / 255.0D;
            if (Math.abs(kd[0] - er) > tol || Math.abs(kd[1] - eg) > tol || Math.abs(kd[2] - eb) > tol) {
                problems.add(tag + "mtl-kd-hex: Kd of " + name + " differs from palette hex by more than 2/255");
            }
        }
    }

    private static boolean isAnonymousMaterialName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return true;
        }
        return "Material".equals(name) || "default".equals(name) || name.matches("Material\\d+");
    }

    private static void checkObjFormatAndGroups(List<String> problems, BandCfg cfg, ObjData obj,
                                                Set<String> mtlNames) {
        String tag = cfg.lower + ": ";
        if (obj.vtCount != 0) {
            problems.add(tag + "format-vt: OBJ must contain zero vt lines, found " + obj.vtCount);
        }
        if (obj.badFaceLines > 0 || obj.badVertexLines > 0) {
            problems.add(tag + "format-face: malformed face/vertex lines (faces=" + obj.badFaceLines
                    + ", vertices=" + obj.badVertexLines + ")");
        }
        if (obj.mtllibs.size() != 1 || !(cfg.lower + ".mtl").equals(obj.mtllibs.get(0))) {
            problems.add(tag + "format-mtllib: expected single mtllib " + cfg.lower + ".mtl, got " + obj.mtllibs);
        }
        Set<String> groupSet = new HashSet<String>(obj.oNames);
        Set<String> expectedGroups = new HashSet<String>(cfg.groups);
        if (obj.oNames.size() != 3 || groupSet.size() != 3 || !groupSet.equals(expectedGroups)) {
            problems.add(tag + "groups: expected three groups " + cfg.groups + ", got " + obj.oNames);
        }
        int outOfRangeFaces = 0;
        for (FaceRec face : obj.faces) {
            for (int k = 0; k < 3; k++) {
                if (face.vi[k] < 0 || face.vi[k] >= obj.verts.size()
                        || face.ni[k] < 0 || face.ni[k] >= obj.vnCount) {
                    outOfRangeFaces++;
                    break;
                }
            }
        }
        if (outOfRangeFaces > 0) {
            problems.add(tag + "format-face: " + outOfRangeFaces + " faces have out-of-range v//vn indices");
        }
        for (String use : obj.usemtls) {
            if (isAnonymousMaterialName(use) || mtlNames == null || !mtlNames.contains(use)) {
                problems.add(tag + "material-use: usemtl " + use + " is anonymous or undeclared in .mtl");
            }
        }
    }

    private static void checkBudgetAndBounds(List<String> problems, BandCfg cfg, ObjData obj) {
        String tag = cfg.lower + ": ";
        int tris = obj.faces.size();
        if (tris < 128 || tris > 200 || tris > 320) {
            problems.add(tag + "tri: triangle count " + tris + " outside [128, 200] (and fragment cap 320)");
        }
        double maxZ = Double.NEGATIVE_INFINITY;
        boolean outside = obj.verts.isEmpty();
        for (double[] p : obj.verts) {
            if (p[0] < -1.0e-6D || p[0] > 1.0D + 1.0e-6D
                    || p[1] < -1.0e-6D || p[1] > 0.875D + 1.0e-6D
                    || p[2] < -1.0e-6D || p[2] > 1.0D + 1.0e-6D) {
                outside = true;
            }
            if (p[2] > maxZ) {
                maxZ = p[2];
            }
        }
        if (outside || Math.abs(maxZ - 1.0D) > 1.0e-6D) {
            problems.add(tag + "bounds: vertices must lie inside [0,1]x[0,0.875]x[0,1] with max z = 1");
        }
    }

    private static void checkMounts(List<String> problems, Map<String, ObjData> objs) {
        List<BandCfg> bands = bandConfigs();
        ObjData ref = objs.get(bands.get(0).lower);
        for (BandCfg cfg : bands) {
            ObjData obj = objs.get(cfg.lower);
            if (obj == null) {
                continue;
            }
            List<double[]> mv = obj.groupVerts.get("Mount");
            if (mv == null || mv.size() != 24) {
                problems.add(cfg.lower + ": mount: Mount vertex count must be 24, got "
                        + (mv == null ? 0 : mv.size()));
            }
            if (mv != null && !mv.isEmpty()) {
                double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
                double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
                double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
                for (double[] p : mv) {
                    minX = Math.min(minX, p[0]);
                    maxX = Math.max(maxX, p[0]);
                    minY = Math.min(minY, p[1]);
                    maxY = Math.max(maxY, p[1]);
                    minZ = Math.min(minZ, p[2]);
                    maxZ = Math.max(maxZ, p[2]);
                }
                if (Math.abs(minX) > 1.0e-6D || Math.abs(maxX - 1.0D) > 1.0e-6D
                        || Math.abs(minY) > 1.0e-6D || Math.abs(maxY - 0.875D) > 1.0e-6D
                        || Math.abs(minZ) > 1.0e-6D || maxZ < 0.5D || maxZ > 0.8D) {
                    problems.add(cfg.lower + ": mount: Mount spans x[0,1] y[0,0.875] z[0,zEnd] 0.5<=zEnd<=0.8 violated");
                }
            }
            if (ref != null && mv != null) {
                List<double[]> refMount = ref.groupVerts.get("Mount");
                if (refMount != null && !multisetsMatchWithin(refMount, mv, 1.0e-6D)) {
                    problems.add(cfg.lower + ": mount: Mount multiset differs from reference motor interface");
                }
            }
        }
    }

    private static boolean multisetsMatchWithin(List<double[]> a, List<double[]> b, double tol) {
        if (a.size() != b.size()) {
            return false;
        }
        boolean[] used = new boolean[b.size()];
        for (double[] pa : a) {
            boolean found = false;
            for (int j = 0; j < b.size(); j++) {
                if (!used[j]) {
                    double[] pb = b.get(j);
                    if (Math.abs(pa[0] - pb[0]) <= tol && Math.abs(pa[1] - pb[1]) <= tol
                            && Math.abs(pa[2] - pb[2]) <= tol) {
                        used[j] = true;
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static void checkGeometryDigests(List<String> problems, Map<String, ObjData> objs) {
        Set<String> digests = new HashSet<String>();
        for (BandCfg cfg : bandConfigs()) {
            ObjData obj = objs.get(cfg.lower);
            if (obj == null) {
                continue;
            }
            String digest = canonicalGeometryDigest(obj);
            if (!digests.add(digest)) {
                problems.add(cfg.lower + ": geometry-digest: canonical geometry SHA-256 is not pairwise distinct");
            }
        }
    }

    private static String canonicalGeometryDigest(ObjData obj) {
        List<String> tris = new ArrayList<String>();
        for (FaceRec f : obj.faces) {
            if (f.vi[0] < 0 || f.vi[0] >= obj.verts.size()
                    || f.vi[1] < 0 || f.vi[1] >= obj.verts.size()
                    || f.vi[2] < 0 || f.vi[2] >= obj.verts.size()) {
                continue;
            }
            StringBuilder sb = new StringBuilder(String.valueOf(f.group));
            for (int k = 0; k < 3; k++) {
                double[] p = obj.verts.get(f.vi[k]);
                for (int axis = 0; axis < 3; axis++) {
                    long q = Math.round(p[axis] * 100000.0D);
                    sb.append(',').append(q);
                }
            }
            tris.add(sb.toString());
        }
        Collections.sort(tris);
        StringBuilder joined = new StringBuilder();
        for (String t : tris) {
            joined.append(t).append('\n');
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(joined.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static void checkSharesAndGlow(List<String> problems, BandCfg cfg, ObjData obj) {
        String tag = cfg.lower + ": ";
        int total = obj.faces.size();
        List<FaceRec> shellFaces = facesOfGroup(obj, cfg.shellGroup);
        List<FaceRec> focalFaces = facesOfGroup(obj, cfg.focalGroup);
        if (total > 0) {
            double focalShare = focalFaces.size() / (double) total;
            double shellShare = shellFaces.size() / (double) total;
            if (focalShare < cfg.focalMin || shellShare > cfg.shellMax) {
                problems.add(tag + "shares: focal share " + focalShare + " (min " + cfg.focalMin
                        + ") or shell share " + shellShare + " (max " + cfg.shellMax + ") outside band bounds");
            }
        }

        double totalArea = 0.0D;
        double glowArea = 0.0D;
        List<FaceRec> glowTris = new ArrayList<FaceRec>();
        for (FaceRec f : obj.faces) {
            double[] area = triangleAreaAndCentroidZ(obj, f);
            totalArea += area[0];
            if (cfg.glowMats.contains(f.mat)) {
                glowArea += area[0];
                glowTris.add(f);
            }
        }
        double share = totalArea > 0.0D ? glowArea / totalArea : 0.0D;
        int zones = glowZones(obj, glowTris);
        if (share > cfg.glowAreaCap || zones > cfg.glowZoneCap) {
            problems.add(tag + "glow: glow area share " + share + " (cap " + cfg.glowAreaCap
                    + ") or zones " + zones + " (cap " + cfg.glowZoneCap + ") exceeded");
        }
    }

    private static int glowZones(ObjData obj, List<FaceRec> glowTris) {
        int n = glowTris.size();
        if (n == 0) {
            return 0;
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        Map<String, Integer> ownerByPosKey = new HashMap<String, Integer>();
        for (int i = 0; i < n; i++) {
            FaceRec f = glowTris.get(i);
            for (int k = 0; k < 3; k++) {
                if (f.vi[k] < 0 || f.vi[k] >= obj.verts.size()) {
                    continue;
                }
                double[] p = obj.verts.get(f.vi[k]);
                String key = Math.round(p[0] * 10000.0D) + "," + Math.round(p[1] * 10000.0D) + ","
                        + Math.round(p[2] * 10000.0D);
                Integer prevOwner = ownerByPosKey.get(key);
                if (prevOwner != null) {
                    int ra = findRoot(parent, prevOwner.intValue());
                    int rb = findRoot(parent, i);
                    if (ra != rb) {
                        parent[ra] = rb;
                    }
                } else {
                    ownerByPosKey.put(key, i);
                }
            }
        }
        Set<Integer> roots = new HashSet<Integer>();
        for (int i = 0; i < n; i++) {
            roots.add(findRoot(parent, i));
        }
        return roots.size();
    }

    private static int findRoot(int[] parent, int i) {
        int cur = i;
        while (parent[cur] != cur) {
            parent[cur] = parent[parent[cur]];
            cur = parent[cur];
        }
        return cur;
    }

    private static void checkV2Recess(List<String> problems, BandCfg cfg, ObjData obj) {
        double bezelFrontZ = maxZOfGroup(obj, cfg.shellGroup, null);
        double rotorFrontZ = maxZOfGroup(obj, cfg.focalGroup, "v2_core_blue");
        if (Double.isNaN(bezelFrontZ) || Double.isNaN(rotorFrontZ) || bezelFrontZ - rotorFrontZ < 0.10D) {
            problems.add(cfg.lower + ": v2-recess: bezelFrontZ - rotorFrontZ must be >= 0.10 (got "
                    + bezelFrontZ + " - " + rotorFrontZ + ")");
        }

        double[][] rayPoints = new double[][]{
                {0.61D, 0.5D}, {0.39D, 0.5D}, {0.5D, 0.61D}, {0.5D, 0.39D},
                {0.57D, 0.57D}, {0.43D, 0.57D}, {0.57D, 0.43D}, {0.43D, 0.43D}
        };
        int failedRays = 0;
        for (double[] rp : rayPoints) {
            double bestZ = Double.NEGATIVE_INFINITY;
            List<String> topMats = new ArrayList<String>();
            for (FaceRec f : obj.faces) {
                if (f.vi[0] < 0 || f.vi[0] >= obj.verts.size()
                        || f.vi[1] < 0 || f.vi[1] >= obj.verts.size()
                        || f.vi[2] < 0 || f.vi[2] >= obj.verts.size()) {
                    continue;
                }
                double[] p0 = obj.verts.get(f.vi[0]);
                double[] p1 = obj.verts.get(f.vi[1]);
                double[] p2 = obj.verts.get(f.vi[2]);
                Double zHit = intersectVerticalRay(rp[0], rp[1], p0, p1, p2);
                if (zHit == null) {
                    continue;
                }
                double z = zHit.doubleValue();
                if (z > bestZ + 1.0e-9D) {
                    bestZ = z;
                    topMats.clear();
                    topMats.add(f.mat);
                } else if (Math.abs(z - bestZ) <= 1.0e-9D) {
                    topMats.add(f.mat);
                }
            }
            boolean ok = !topMats.isEmpty() && bestZ < 2.0D;
            for (String m : topMats) {
                if (!"v2_core_blue".equals(m)) {
                    ok = false;
                }
            }
            if (!ok) {
                failedRays++;
            }
        }
        if (failedRays > 0) {
            problems.add(cfg.lower + ": v2-rays: " + failedRays + " of 8 -z rays miss v2_core_blue below z = 2.0");
        }
    }

    private static Double intersectVerticalRay(double rx, double ry, double[] a, double[] b, double[] c) {
        double d = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1]);
        if (Math.abs(d) < 1.0e-12D) {
            return null;
        }
        double w0 = ((b[1] - c[1]) * (rx - c[0]) + (c[0] - b[0]) * (ry - c[1])) / d;
        double w1 = ((c[1] - a[1]) * (rx - c[0]) + (a[0] - c[0]) * (ry - c[1])) / d;
        double w2 = 1.0D - w0 - w1;
        if (w0 < -1.0e-9D || w1 < -1.0e-9D || w2 < -1.0e-9D) {
            return null;
        }
        return w0 * a[2] + w1 * b[2] + w2 * c[2];
    }

    // ---- Adjacent ladder deltas ----

    private static void checkAdjacentDeltas(List<String> problems, BandCfg c1, ObjData o1,
                                            BandCfg c2, ObjData o2) {
        String pair = c1.lower + "->" + c2.lower + ": ";
        Set<String> body1 = allGroupsExceptMount(o1);
        Set<String> body2 = allGroupsExceptMount(o2);
        double[] p1 = sliceProfile(o1, body1);
        double[] p2 = sliceProfile(o2, body2);
        int aChanged = 0;
        for (int k = 0; k < 10; k++) {
            if (Math.abs(p2[k] - p1[k]) / Math.max(p1[k], 1.0e-6D) >= 0.15D) {
                aChanged++;
            }
        }
        boolean chanA = aChanged >= 3;

        double[] s1 = sliceProfile(o1, Collections.singleton(c1.shellGroup));
        double[] s2 = sliceProfile(o2, Collections.singleton(c2.shellGroup));
        double meanS1 = mean(s1);
        double meanS2 = mean(s2);
        double shellProfileRel = Math.abs(meanS2 - meanS1) / Math.max(meanS1, 1.0e-6D);
        double shellSa1 = surfaceArea(o1, Collections.singleton(c1.shellGroup));
        double shellSa2 = surfaceArea(o2, Collections.singleton(c2.shellGroup));
        double shellSaRel = Math.abs(shellSa2 - shellSa1) / Math.max(shellSa1, 1.0e-6D);
        boolean chanB = shellProfileRel >= 0.20D || shellSaRel >= 0.25D;

        double[] f1 = sliceProfile(o1, Collections.singleton(c1.focalGroup));
        double[] f2 = sliceProfile(o2, Collections.singleton(c2.focalGroup));
        double meanF1 = mean(f1);
        double meanF2 = mean(f2);
        double focalProfileRel = Math.abs(meanF2 - meanF1) / Math.max(meanF1, 1.0e-6D);
        double fa1 = surfaceArea(o1, Collections.singleton(c1.focalGroup));
        double fa2 = surfaceArea(o2, Collections.singleton(c2.focalGroup));
        double focalSaRel = Math.abs(fa2 - fa1) / Math.max(fa1, 1.0e-6D);
        double czShift = Math.abs(centroidZ(o2, Collections.singleton(c2.focalGroup))
                - centroidZ(o1, Collections.singleton(c1.focalGroup)));
        boolean chanC = focalProfileRel >= 0.20D || focalSaRel >= 0.20D || czShift >= 0.06D;

        int trueCount = (chanA ? 1 : 0) + (chanB ? 1 : 0) + (chanC ? 1 : 0);
        if (!(trueCount >= 2 && (chanA || chanC))) {
            problems.add(pair + "delta-general: needs >=2 channels with A or C among them (A=" + chanA
                    + ", B=" + chanB + ", C=" + chanC + ")");
        }
        boolean subsetOk = true;
        if (c2.subsetChannels.contains("A") && !chanA) {
            subsetOk = false;
        }
        if (c2.subsetChannels.contains("B") && !chanB) {
            subsetOk = false;
        }
        if (c2.subsetChannels.contains("C") && !chanC) {
            subsetOk = false;
        }
        if (!subsetOk) {
            problems.add(pair + "delta-subset: missing ratified channel subset " + c2.subsetChannels
                    + " (A=" + chanA + ", B=" + chanB + ", C=" + chanC + ")");
        }
    }

    private static Set<String> allGroupsExceptMount(ObjData obj) {
        Set<String> out = new HashSet<String>(obj.groupFaces.keySet());
        out.remove("Mount");
        return out;
    }

    private static double[] sliceProfile(ObjData obj, Set<String> groupFilter) {
        double[] areas = new double[10];
        for (int k = 0; k < 10; k++) {
            double z = 0.1D + 0.8D * k / 9.0D;
            List<long[]> xy = new ArrayList<long[]>();
            Set<String> seen = new HashSet<String>();
            for (FaceRec f : obj.faces) {
                if (groupFilter != null && (f.group == null || !groupFilter.contains(f.group))) {
                    continue;
                }
                if (f.vi[0] < 0 || f.vi[0] >= obj.verts.size()
                        || f.vi[1] < 0 || f.vi[1] >= obj.verts.size()
                        || f.vi[2] < 0 || f.vi[2] >= obj.verts.size()) {
                    continue;
                }
                double[] va = obj.verts.get(f.vi[0]);
                double[] vb = obj.verts.get(f.vi[1]);
                double[] vc = obj.verts.get(f.vi[2]);
                double[][] vs = new double[][]{va, vb, vc};
                int[][] edges = new int[][]{{0, 1}, {1, 2}, {2, 0}};
                for (int[] e : edges) {
                    double[] pa = vs[e[0]];
                    double[] pb = vs[e[1]];
                    double za = pa[2], zb = pb[2];
                    if ((za < z && z <= zb) || (zb < z && z <= za)) {
                        double t = (z - za) / (zb - za);
                        double x = pa[0] + t * (pb[0] - pa[0]);
                        double y = pa[1] + t * (pb[1] - pa[1]);
                        long qx = Math.round(x * 1.0e7D);
                        long qy = Math.round(y * 1.0e7D);
                        String key = qx + ":" + qy;
                        if (seen.add(key)) {
                            xy.add(new long[]{qx, qy});
                        }
                    }
                }
            }
            areas[k] = convexHullArea(xy);
        }
        return areas;
    }

    private static double convexHullArea(List<long[]> rawPoints) {
        if (rawPoints.size() < 3) {
            return 0.0D;
        }
        List<long[]> pts = new ArrayList<long[]>(rawPoints);
        Collections.sort(pts, new Comparator<long[]>() {
            @Override
            public int compare(long[] a, long[] b) {
                if (a[0] != b[0]) {
                    return Long.compare(a[0], b[0]);
                }
                return Long.compare(a[1], b[1]);
            }
        });
        List<long[]> lower = new ArrayList<long[]>();
        for (long[] p : pts) {
            while (lower.size() >= 2
                    && cross2(lower.get(lower.size() - 2), lower.get(lower.size() - 1), p) <= 1.0e-12D) {
                lower.remove(lower.size() - 1);
            }
            lower.add(p);
        }
        List<long[]> upper = new ArrayList<long[]>();
        for (int i = pts.size() - 1; i >= 0; i--) {
            long[] p = pts.get(i);
            while (upper.size() >= 2
                    && cross2(upper.get(upper.size() - 2), upper.get(upper.size() - 1), p) <= 1.0e-12D) {
                upper.remove(upper.size() - 1);
            }
            upper.add(p);
        }
        List<long[]> hull = new ArrayList<long[]>();
        for (int i = 0; i < lower.size() - 1; i++) {
            hull.add(lower.get(i));
        }
        for (int i = 0; i < upper.size() - 1; i++) {
            hull.add(upper.get(i));
        }
        if (hull.size() < 3) {
            return 0.0D;
        }
        double area2 = 0.0D;
        for (int i = 0; i < hull.size(); i++) {
            long[] a = hull.get(i);
            long[] b = hull.get((i + 1) % hull.size());
            double ax = a[0] / 1.0e7D, ay = a[1] / 1.0e7D;
            double bx = b[0] / 1.0e7D, by = b[1] / 1.0e7D;
            area2 += ax * by - bx * ay;
        }
        return Math.abs(area2) * 0.5D;
    }

    private static double cross2(long[] o, long[] a, long[] b) {
        double ox = o[0] / 1.0e7D, oy = o[1] / 1.0e7D;
        double ax = a[0] / 1.0e7D, ay = a[1] / 1.0e7D;
        double bx = b[0] / 1.0e7D, by = b[1] / 1.0e7D;
        return (ax - ox) * (by - oy) - (ay - oy) * (bx - ox);
    }

    private static double mean(double[] v) {
        double sum = 0.0D;
        for (double x : v) {
            sum += x;
        }
        return v.length == 0 ? 0.0D : sum / v.length;
    }

    private static double[] triangleAreaAndCentroidZ(ObjData obj, FaceRec f) {
        if (f.vi[0] < 0 || f.vi[0] >= obj.verts.size()
                || f.vi[1] < 0 || f.vi[1] >= obj.verts.size()
                || f.vi[2] < 0 || f.vi[2] >= obj.verts.size()) {
            return new double[]{0.0D, 0.0D};
        }
        double[] a = obj.verts.get(f.vi[0]);
        double[] b = obj.verts.get(f.vi[1]);
        double[] c = obj.verts.get(f.vi[2]);
        double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        double vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        double cx = uy * vz - uz * vy, cy = uz * vx - ux * vz, cz = ux * vy - uy * vx;
        double area = 0.5D * Math.sqrt(cx * cx + cy * cy + cz * cz);
        double czMean = (a[2] + b[2] + c[2]) / 3.0D;
        return new double[]{area, czMean};
    }

    private static double surfaceArea(ObjData obj, Set<String> groupFilter) {
        double sum = 0.0D;
        for (FaceRec f : obj.faces) {
            if (groupFilter == null || (f.group != null && groupFilter.contains(f.group))) {
                sum += triangleAreaAndCentroidZ(obj, f)[0];
            }
        }
        return sum;
    }

    private static double centroidZ(ObjData obj, Set<String> groupFilter) {
        double num = 0.0D, den = 0.0D;
        for (FaceRec f : obj.faces) {
            if (groupFilter == null || (f.group != null && groupFilter.contains(f.group))) {
                double[] ac = triangleAreaAndCentroidZ(obj, f);
                num += ac[0] * ac[1];
                den += ac[0];
            }
        }
        return den > 0.0D ? num / den : 0.0D;
    }

    private static List<FaceRec> facesOfGroup(ObjData obj, String group) {
        List<FaceRec> faces = obj.groupFaces.get(group);
        return faces == null ? Collections.<FaceRec>emptyList() : faces;
    }

    private static double maxZOfGroup(ObjData obj, String group, String matFilter) {
        double maxZ = Double.NaN;
        for (FaceRec f : facesOfGroup(obj, group)) {
            if (matFilter != null && !matFilter.equals(f.mat)) {
                continue;
            }
            for (int k = 0; k < 3; k++) {
                if (f.vi[k] < 0 || f.vi[k] >= obj.verts.size()) {
                    continue;
                }
                double z = obj.verts.get(f.vi[k])[2];
                if (Double.isNaN(maxZ) || z > maxZ) {
                    maxZ = z;
                }
            }
        }
        return maxZ;
    }

    // ---- Blockstate ----

    private static void checkBlockstate(List<String> problems, BandCfg cfg, String json) {
        final JsonObject root;
        try {
            JsonElement el = new JsonParser().parse(json);
            if (!el.isJsonObject()) {
                problems.add(cfg.lower + ": blockstate-keys: root is not an object");
                return;
            }
            root = el.getAsJsonObject();
        } catch (RuntimeException e) {
            problems.add(cfg.lower + ": blockstate-keys: malformed JSON (" + e.getMessage() + ")");
            return;
        }
        JsonElement variantsEl = root.get("variants");
        if (variantsEl == null || !variantsEl.isJsonObject()) {
            problems.add(cfg.lower + ": blockstate-keys: missing variants object");
            return;
        }
        JsonObject variants = variantsEl.getAsJsonObject();
        Set<String> expectedKeys = new TreeSet<String>(Arrays.asList(
                "facing=north", "facing=south", "facing=west", "facing=east",
                "facing=up", "facing=down", "inventory"));
        Set<String> actualKeys = new TreeSet<String>();
        for (Map.Entry<String, JsonElement> en : variants.entrySet()) {
            actualKeys.add(en.getKey());
        }
        if (!actualKeys.equals(expectedKeys)) {
            problems.add(cfg.lower + ": blockstate-keys: expected exact 7 variant keys, got " + actualKeys);
        }
        for (String key : expectedKeys) {
            JsonElement entry = variants.get(key);
            if (entry == null || !entry.isJsonObject()) {
                problems.add(cfg.lower + ": blockstate-model: variant " + key + " missing or not object");
                continue;
            }
            JsonElement modelEl = entry.getAsJsonObject().get("model");
            if (modelEl == null || !modelEl.isJsonPrimitive()) {
                problems.add(cfg.lower + ": blockstate-model: variant " + key + " has no model string");
                continue;
            }
            String raw = modelEl.getAsString();
            int colon = raw.indexOf(':');
            String domain = colon >= 0 ? raw.substring(0, colon).toLowerCase(Locale.ROOT) : "minecraft";
            String path = (colon >= 0 ? raw.substring(colon + 1) : raw).toLowerCase(Locale.ROOT);
            // Vanilla Variant.Deserializer.getResourceLocationBlock then ModelLoaderRegistry.getActualLocation.
            String modelLocPath = "block/" + path;
            String actualPath = "models/" + modelLocPath;
            if (!"libvulpes".equals(domain) || !("models/block/models/" + cfg.lower + ".obj").equals(actualPath)) {
                problems.add(cfg.lower + ": blockstate-model: variant " + key
                        + " resolves to " + domain + ":" + actualPath + " instead of libvulpes:models/block/models/"
                        + cfg.lower + ".obj");
            }
        }
    }

    // ---- Ratified per-band configuration built fresh per call (no static tables) ----

    private static final class BandCfg {
        final String lower;
        final String band;
        final String shellGroup;
        final String focalGroup;
        final List<String> groups;
        final Map<String, Integer> palette;
        final Set<String> glowMats;
        final double glowAreaCap;
        final int glowZoneCap;
        final double focalMin;
        final double shellMax;
        final Set<String> subsetChannels;

        BandCfg(String lower, String band, String shellGroup, String focalGroup,
                Map<String, Integer> palette, Set<String> glowMats, double glowAreaCap, int glowZoneCap,
                double focalMin, double shellMax, String... subset) {
            this.lower = lower;
            this.band = band;
            this.shellGroup = shellGroup;
            this.focalGroup = focalGroup;
            this.groups = Collections.unmodifiableList(Arrays.asList("Mount", shellGroup, focalGroup));
            this.palette = palette;
            this.glowMats = glowMats;
            this.glowAreaCap = glowAreaCap;
            this.glowZoneCap = glowZoneCap;
            this.focalMin = focalMin;
            this.shellMax = shellMax;
            this.subsetChannels = Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(subset)));
        }
    }

    private static List<BandCfg> bandConfigs() {
        List<BandCfg> list = new ArrayList<BandCfg>();

        Map<String, Integer> v0Pal = new LinkedHashMap<String, Integer>();
        v0Pal.put("common_frame", 0x1A1A1A);
        v0Pal.put("common_hull_main", 0xA2A5A9);
        v0Pal.put("common_hull_shadow", 0x6D6F72);
        v0Pal.put("common_panel_light", 0xCCCCCC);
        v0Pal.put("v0_accent_red", 0xAA0000);
        list.add(new BandCfg("motor", "V0", "Barrel", "Bearing", v0Pal,
                Collections.<String>emptySet(), 0.01D, 1, 0.20D, 0.75D));

        Map<String, Integer> v1Pal = new LinkedHashMap<String, Integer>();
        v1Pal.put("common_frame", 0x1A1A1A);
        v1Pal.put("common_hull_main", 0xA2A5A9);
        v1Pal.put("common_hull_shadow", 0x6D6F72);
        v1Pal.put("common_panel_light", 0xCCCCCC);
        v1Pal.put("v1_accent_copper", 0xD16843);
        list.add(new BandCfg("advancedmotor", "V1", "Shroud", "Bearing", v1Pal,
                new LinkedHashSet<String>(Arrays.asList("v1_process_cyan", "v0_glow_amber")),
                0.02D, 2, 0.25D, 0.75D, "A", "B"));

        Map<String, Integer> v2Pal = new LinkedHashMap<String, Integer>();
        v2Pal.put("common_frame", 0x1A1A1A);
        v2Pal.put("common_hull_main", 0xA2A5A9);
        v2Pal.put("common_hull_shadow", 0x6D6F72);
        v2Pal.put("common_panel_light", 0xCCCCCC);
        v2Pal.put("v2_core_blue", 0x9CB3D1);
        list.add(new BandCfg("enhancedmotor", "V2", "Housing", "Bearing", v2Pal,
                new LinkedHashSet<String>(Arrays.asList("v2_glow_green", "v2_core_blue")),
                0.04D, 3, 0.30D, 0.70D, "A", "C"));

        Map<String, Integer> v3Pal = new LinkedHashMap<String, Integer>();
        v3Pal.put("common_frame", 0x1A1A1A);
        v3Pal.put("common_hull_shadow", 0x6D6F72);
        v3Pal.put("common_panel_light", 0xCCCCCC);
        v3Pal.put("v3_crystal_purple", 0x8C507D);
        v3Pal.put("v3_seam_cyan", 0x8FEFEF);
        list.add(new BandCfg("elitemotor", "V3", "Shell", "Core", v3Pal,
                Collections.singleton("v3_seam_cyan"), 0.06D, 3, 0.35D, 0.60D, "A", "B", "C"));

        return list;
    }
}
