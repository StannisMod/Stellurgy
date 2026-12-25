package dev.stannismod.stellurgy.test.unit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Geometry oracles and synthetic model builders for INV-CLR-53 (formulas from contract text only). */
final class MotorLawSynthetic {

    private MotorLawSynthetic() {
    }

    static String[][] bandGroups() {
        return new String[][]{
                {"Barrel", "Bearing"},
                {"Shroud", "Bearing"},
                {"Housing", "Bearing"},
                {"Shell", "Core"}
        };
    }

    static Set<String> glowMats(int band) {
        if (band == 1) {
            return new LinkedHashSet<String>(Arrays.asList("v1_process_cyan", "v0_glow_amber"));
        }
        if (band == 2) {
            return new LinkedHashSet<String>(Arrays.asList("v2_glow_green", "v2_core_blue"));
        }
        if (band == 3) {
            return new LinkedHashSet<String>(Collections.singletonList("v3_seam_cyan"));
        }
        return new LinkedHashSet<String>();
    }

    static double glowAreaCap(int band) {
        return new double[]{0.01, 0.02, 0.04, 0.06}[band];
    }

    static int glowZoneCap(int band) {
        return new int[]{1, 2, 3, 3}[band];
    }

    static double focalMin(int band) {
        return new double[]{0.20, 0.25, 0.30, 0.35}[band];
    }

    static double shellMax(int band) {
        return new double[]{0.75, 0.75, 0.70, 0.60}[band];
    }

    static double triArea(double[][] p) {
        double ux = p[1][0] - p[0][0], uy = p[1][1] - p[0][1], uz = p[1][2] - p[0][2];
        double vx = p[2][0] - p[0][0], vy = p[2][1] - p[0][1], vz = p[2][2] - p[0][2];
        double cx = uy * vz - uz * vy, cy = uz * vx - ux * vz, cz = ux * vy - uy * vx;
        return 0.5 * Math.sqrt(cx * cx + cy * cy + cz * cz);
    }

    static double glowAreaShare(List<RawTri> tris, Set<String> gm) {
        double total = 0, glow = 0;
        for (RawTri t : tris) {
            double a = triArea(t.p);
            total += a;
            if (gm.contains(t.mat)) {
                glow += a;
            }
        }
        return total > 0.0 ? glow / total : 0.0;
    }

    private static int findRoot(int[] parent, int x) {
        int cur = x;
        while (parent[cur] != cur) {
            parent[cur] = parent[parent[cur]];
            cur = parent[cur];
        }
        return cur;
    }

    static int glowZones(List<RawTri> tris, Set<String> gm) {
        List<RawTri> glow = new ArrayList<RawTri>();
        for (RawTri t : tris) {
            if (gm.contains(t.mat)) {
                glow.add(t);
            }
        }
        int n = glow.size();
        if (n == 0) {
            return 0;
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        Map<String, Integer> owner = new HashMap<String, Integer>();
        for (int i = 0; i < n; i++) {
            for (double[] p : glow.get(i).p) {
                String key = Math.round(p[0] * 10000.0D) + "," + Math.round(p[1] * 10000.0D) + ","
                        + Math.round(p[2] * 10000.0D);
                Integer prev = owner.get(key);
                if (prev != null) {
                    int ra = findRoot(parent, prev.intValue());
                    int rb = findRoot(parent, i);
                    if (ra != rb) {
                        parent[ra] = rb;
                    }
                } else {
                    owner.put(key, i);
                }
            }
        }
        Set<Integer> roots = new HashSet<Integer>();
        for (int i = 0; i < n; i++) {
            roots.add(findRoot(parent, i));
        }
        return roots.size();
    }

    // -- Slice / hull / surface / centroid oracles --

    private static long crossLong(long[] o, long[] a, long[] b) {
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
    }

    static double hullAreaFromLongs(List<long[]> rawPoints) {
        List<long[]> pts = new ArrayList<long[]>();
        Set<String> seen = new HashSet<String>();
        for (long[] p : rawPoints) {
            String k = p[0] + ":" + p[1];
            if (seen.add(k)) {
                pts.add(new long[]{p[0], p[1]});
            }
        }
        if (pts.size() < 3) {
            return 0.0D;
        }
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
            while (lower.size() >= 2 && crossLong(lower.get(lower.size() - 2), lower.get(lower.size() - 1), p) <= 0L) {
                lower.remove(lower.size() - 1);
            }
            lower.add(p);
        }
        List<long[]> upper = new ArrayList<long[]>();
        for (int i = pts.size() - 1; i >= 0; i--) {
            long[] p = pts.get(i);
            while (upper.size() >= 2 && crossLong(upper.get(upper.size() - 2), upper.get(upper.size() - 1), p) <= 0L) {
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
        double sum = 0.0D;
        for (int i = 0; i < hull.size(); i++) {
            long[] a = hull.get(i), b = hull.get((i + 1) % hull.size());
            sum += (a[0] / 1.0e7D) * (b[1] / 1.0e7D) - (b[0] / 1.0e7D) * (a[1] / 1.0e7D);
        }
        return Math.abs(sum) * 0.5D;
    }

    static double[] sliceAreas(List<RawTri> tris, Set<String> groupFilter) {
        double[] areas = new double[10];
        for (int k = 0; k < 10; k++) {
            double z = 0.1D + 0.8D * k / 9.0D;
            List<long[]> points = new ArrayList<long[]>();
            for (RawTri t : tris) {
                if (!groupFilter.contains(t.group)) {
                    continue;
                }
                int[][] edges = {{0, 1}, {1, 2}, {2, 0}};
                for (int[] e : edges) {
                    double[] pa = t.p[e[0]], pb = t.p[e[1]];
                    double za = pa[2], zb = pb[2];
                    if ((za < z && z <= zb) || (zb < z && z <= za)) {
                        double tParam = (z - za) / (zb - za);
                        double x = pa[0] + tParam * (pb[0] - pa[0]);
                        double y = pa[1] + tParam * (pb[1] - pa[1]);
                        points.add(new long[]{Math.round(x * 1.0e7D), Math.round(y * 1.0e7D)});
                    }
                }
            }
            areas[k] = hullAreaFromLongs(points);
        }
        return areas;
    }

    static double surfaceArea(List<RawTri> tris, Set<String> groups) {
        double s = 0.0D;
        for (RawTri t : tris) {
            if (groups.contains(t.group)) {
                s += triArea(t.p);
            }
        }
        return s;
    }

    static double centroidZ(List<RawTri> tris, Set<String> groups) {
        double num = 0.0D, den = 0.0D;
        for (RawTri t : tris) {
            if (groups.contains(t.group)) {
                double a = triArea(t.p);
                double zc = (t.p[0][2] + t.p[1][2] + t.p[2][2]) / 3.0D;
                num += a * zc;
                den += a;
            }
        }
        return den > 0.0 ? num / den : 0.0;
    }

    private static double mean(double[] v) {
        double s = 0.0D;
        for (double x : v) {
            s += x;
        }
        return v.length == 0 ? 0.0D : s / v.length;
    }

    /** Independent channel booleans {A, B, C} from INV-CLR-53 on two parsed OBJ triangle lists. */
    static boolean[] deltaChannels(List<RawTri> t1, String sh1, String fo1,
                                   List<RawTri> t2, String sh2, String fo2) {
        Set<String> body1 = new HashSet<String>(), body2 = new HashSet<String>();
        for (RawTri t : t1) {
            if (!"Mount".equals(t.group)) {
                body1.add(t.group);
            }
        }
        for (RawTri t : t2) {
            if (!"Mount".equals(t.group)) {
                body2.add(t.group);
            }
        }
        double[] b1 = sliceAreas(t1, body1), b2 = sliceAreas(t2, body2);
        int aCount = 0;
        for (int k = 0; k < 10; k++) {
            if (Math.abs(b2[k] - b1[k]) / Math.max(b1[k], 1.0e-6D) >= 0.15D) {
                aCount++;
            }
        }
        boolean a = aCount >= 3;

        Set<String> shellSet1 = Collections.singleton(sh1), shellSet2 = Collections.singleton(sh2);
        double sm1 = mean(sliceAreas(t1, shellSet1)), sm2 = mean(sliceAreas(t2, shellSet2));
        double ssa1 = surfaceArea(t1, shellSet1), ssa2 = surfaceArea(t2, shellSet2);
        boolean b = Math.abs(sm2 - sm1) / Math.max(sm1, 1.0e-6D) >= 0.20D
                || Math.abs(ssa2 - ssa1) / Math.max(ssa1, 1.0e-6D) >= 0.25D;

        Set<String> focalSet1 = Collections.singleton(fo1), focalSet2 = Collections.singleton(fo2);
        double fm1 = mean(sliceAreas(t1, focalSet1)), fm2 = mean(sliceAreas(t2, focalSet2));
        double fsa1 = surfaceArea(t1, focalSet1), fsa2 = surfaceArea(t2, focalSet2);
        double fc1 = centroidZ(t1, focalSet1), fc2 = centroidZ(t2, focalSet2);
        boolean c = Math.abs(fm2 - fm1) / Math.max(fm1, 1.0e-6D) >= 0.20D
                || Math.abs(fsa2 - fsa1) / Math.max(fsa1, 1.0e-6D) >= 0.20D
                || Math.abs(fc2 - fc1) >= 0.06D;
        return new boolean[]{a, b, c};
    }

    // -- V2 recess and rays oracle --

    private static double cross2D(double[] o, double[] u, double[] v) {
        return (u[0] - o[0]) * (v[1] - o[1]) - (u[1] - o[1]) * (v[0] - o[0]);
    }

    static Double verticalHitZ(double[][] p, double rx, double ry) {
        double[] a = p[0];
        double[] b = p[1];
        double[] c = p[2];
        double area = cross2D(a, b, c);
        if (Math.abs(area) < 1.0e-12D) {
            return null;
        }
        double[] r = {rx, ry};
        double w0 = cross2D(r, b, c) / area;
        double w1 = cross2D(a, r, c) / area;
        double w2 = 1.0D - w0 - w1;
        if (w0 < -1.0e-9D || w1 < -1.0e-9D || w2 < -1.0e-9D) {
            return null;
        }
        return w0 * a[2] + w1 * b[2] + w2 * c[2];
    }

    static boolean[] v2RecessAndRaysOk(List<RawTri> tris) {
        double bezelZ = Double.NaN, rotorZ = Double.NaN;
        for (RawTri t : tris) {
            for (int k = 0; k < 3; k++) {
                double z = t.p[k][2];
                if ("Housing".equals(t.group) && (Double.isNaN(bezelZ) || z > bezelZ)) {
                    bezelZ = z;
                }
                if ("Bearing".equals(t.group) && "v2_core_blue".equals(t.mat)
                        && (Double.isNaN(rotorZ) || z > rotorZ)) {
                    rotorZ = z;
                }
            }
        }
        boolean recessOk = !Double.isNaN(bezelZ) && !Double.isNaN(rotorZ) && bezelZ - rotorZ >= 0.10D;

        double[][] rays = {
                {0.61D, 0.5D}, {0.39D, 0.5D}, {0.5D, 0.61D}, {0.5D, 0.39D},
                {0.57D, 0.57D}, {0.43D, 0.57D}, {0.57D, 0.43D}, {0.43D, 0.43D}
        };
        boolean raysOk = true;
        for (double[] r : rays) {
            double bestZ = Double.NEGATIVE_INFINITY;
            boolean allBlueAtTop = true;
            boolean anyHit = false;
            // Two passes: find bestZ, then verify all triangles within 1e-9 of bestZ are v2_core_blue.
            for (RawTri t : tris) {
                Double hit = verticalHitZ(t.p, r[0], r[1]);
                if (hit != null && hit.doubleValue() > bestZ) {
                    bestZ = hit.doubleValue();
                    anyHit = true;
                }
            }
            if (anyHit) {
                for (RawTri t : tris) {
                    Double hit = verticalHitZ(t.p, r[0], r[1]);
                    if (hit != null && Math.abs(hit.doubleValue() - bestZ) <= 1.0e-9D
                            && !"v2_core_blue".equals(t.mat)) {
                        allBlueAtTop = false;
                    }
                }
            }
            if (!anyHit || bestZ >= 2.0D || !allBlueAtTop) {
                raysOk = false;
            }
        }
        return new boolean[]{recessOk, raysOk};
    }

    // -- Synthetic builders (exact geometry verified numerically before authoring) --

    static String glowObj(int band, double legGlow, int clusters, int nShellNg, int nFocalNg, double legNg) {
        String low = SocketLawFixtures.lowers()[band];
        String shell = bandGroups()[band][0], focal = bandGroups()[band][1];
        String gm = band == 2 ? "v2_core_blue" : "v3_seam_cyan";
        MotorLawObjBuilder b = new MotorLawObjBuilder(low);
        b.group(focal);
        for (int c = 0; c < clusters; c++) {
            double bx = 0.22 + (c % 3) * 0.28;
            double by = 0.15 + (c / 3) * 0.25;
            double bz = 0.20 + c * 0.05;
            b.tri(gm, new double[]{bx, by, bz}, new double[]{bx + legGlow, by, bz},
                    new double[]{bx, by + legGlow, bz});
            b.tri(gm, new double[]{bx, by, bz}, new double[]{bx - legGlow, by, bz},
                    new double[]{bx, by - legGlow, bz});
        }
        for (int i = 0; i < nFocalNg; i++) {
            b.tri("common_panel_light", new double[]{0.80, 0.05, 0.05},
                    new double[]{0.80 + legNg, 0.05, 0.05}, new double[]{0.80, 0.05 + legNg, 0.05});
        }
        b.group(shell);
        b.tri("common_panel_light", new double[]{0.97, 0.80, 1.0}, new double[]{0.99, 0.80, 1.0},
                new double[]{0.97, 0.82, 1.0});
        for (int i = 0; i < nShellNg; i++) {
            b.tri("common_frame", new double[]{0.05, 0.62, 0.05},
                    new double[]{0.05 + legNg, 0.62, 0.05}, new double[]{0.05, 0.62 + legNg, 0.05});
        }
        return b.buildText();
    }

    static double[][] v2RayPoints() {
        return new double[][]{
                {0.61, 0.5}, {0.39, 0.5}, {0.5, 0.61}, {0.5, 0.39},
                {0.57, 0.57}, {0.43, 0.57}, {0.57, 0.43}, {0.43, 0.43}
        };
    }

    static String v2Obj(double recess, int wrongCapMode, boolean offRay) {
        MotorLawObjBuilder b = new MotorLawObjBuilder("enhancedmotor");
        double bezelZ = 0.80;
        double rotorZ = Math.round((bezelZ - recess) * 1.0e6D) / 1.0e6D;

        b.group("Housing");
        double[][] corners = {{0.02, 0.02}, {0.88, 0.02}, {0.02, 0.78}, {0.88, 0.78}};
        for (double[] c : corners) {
            b.tri("common_frame", new double[]{c[0], c[1], bezelZ},
                    new double[]{c[0] + 0.06, c[1], bezelZ}, new double[]{c[0], c[1] + 0.04, bezelZ});
        }
        for (int i = 0; i < 90; i++) {
            b.tri("common_frame", new double[]{0.02, 0.62, 0.05},
                    new double[]{0.24, 0.62, 0.05}, new double[]{0.02, 0.84, 0.05});
        }

        b.group("Bearing");
        if (!offRay) {
            b.tri("v2_core_blue", new double[]{0.36, 0.36, rotorZ}, new double[]{0.64, 0.36, rotorZ},
                    new double[]{0.64, 0.64, rotorZ});
            b.tri("v2_core_blue", new double[]{0.36, 0.36, rotorZ}, new double[]{0.64, 0.64, rotorZ},
                    new double[]{0.36, 0.64, rotorZ});
        } else {
            b.tri("v2_core_blue", new double[]{0.02, 0.04, rotorZ}, new double[]{0.03, 0.04, rotorZ},
                    new double[]{0.02, 0.05, rotorZ});
            b.tri("v2_core_blue", new double[]{0.95, 0.04, rotorZ}, new double[]{0.96, 0.04, rotorZ},
                    new double[]{0.95, 0.05, rotorZ});
        }
        for (int i = 0; i < 60; i++) {
            b.tri("common_panel_light", new double[]{0.80, 0.05, 0.10},
                    new double[]{0.85, 0.05, 0.10}, new double[]{0.80, 0.10, 0.10});
        }
        b.tri("common_panel_light", new double[]{0.02, 0.40, 1.0}, new double[]{0.04, 0.40, 1.0},
                new double[]{0.02, 0.42, 1.0});

        if (wrongCapMode != 0) {
            b.group("Housing");
            double zCap = Math.round(((rotorZ + bezelZ) / 2.0D) * 1.0e6D) / 1.0e6D;
            int count = wrongCapMode == 1 ? 1 : 8;
            double[][] rayPts = v2RayPoints();
            for (int r = 0; r < count; r++) {
                double rx = rayPts[r][0], ry = rayPts[r][1];
                b.tri("common_frame", new double[]{rx - 0.002, ry - 0.002, zCap},
                        new double[]{rx + 0.006, ry - 0.002, zCap}, new double[]{rx - 0.002, ry + 0.006, zCap});
            }
        }
        return b.buildText();
    }

    static String prismObj(int band, double[] p) {
        double ws = p[0], sx = p[1], wf = p[2], fx = p[3], fzc = p[4], fzlen = p[5], yshift = p[6];
        String sh = bandGroups()[band][0], fo = bandGroups()[band][1];
        MotorLawObjBuilder b = new MotorLawObjBuilder(SocketLawFixtures.lowers()[band]);
        double zLo = Math.max(0.02, fzc - fzlen / 2.0);
        double zHi = Math.min(0.98, fzc + fzlen / 2.0);

        b.group(sh);
        b.box("common_frame", sx, 0.4, 0.02, 0.98, ws, ws);
        for (int k = 0; k < 3; k++) {
            b.box("common_frame", sx, 0.4, 0.2, 0.8, ws * 0.2, ws * 0.2);
        }

        b.group(fo);
        b.box("common_panel_light", fx, 0.4 + yshift, zLo, zHi, wf, wf);
        for (int k = 0; k < 8; k++) {
            if (zHi - zLo > 0.06) {
                b.box("common_hull_shadow", fx, 0.4 + yshift, zLo + 0.01, zHi - 0.01, wf * 0.2, wf * 0.2);
            } else {
                b.box("common_hull_shadow", fx, 0.4 + yshift, 0.4, 0.45, wf * 0.2, wf * 0.2);
            }
        }

        b.group(sh);
        b.tri("common_panel_light", new double[]{0.98, 0.01, 1.0}, new double[]{1.0, 0.01, 1.0},
                new double[]{0.98, 0.03, 1.0});
        for (int i = 0; i < 11; i++) {
            b.tri("common_frame", new double[]{0.02, 0.02, 0.05}, new double[]{0.03, 0.02, 0.05},
                    new double[]{0.02, 0.03, 0.05});
        }
        return b.buildText();
    }

    /** Eight verified (A,B,C) parameter champions per adjacent pair, keyed by pairIndex (0..2) -> "ABC" -> {p1, p2}. */
    static Map<Integer, Map<String, double[][]>> deltaChampions() {
        Map<Integer, Map<String, double[][]>> out = new LinkedHashMap<Integer, Map<String, double[][]>>();
        String[][] rows = {
                // pair 0-1
                {"0", "000", "0.14,0.68,0.04,0.4,0.4,0.96,0.16", "0.14,0.5,0.04,0.8,0.4,0.96,0.08"},
                {"0", "001", "0.1,0.15,0.14,0.4,0.7,0.2,0.0", "0.1,0.5,0.2,0.2,0.7,0.2,0.0"},
                {"0", "010", "0.2,0.15,0.2,0.4,0.55,0.96,0.16", "0.28,0.3,0.2,0.4,0.55,0.96,0.16"},
                {"0", "011", "0.1,0.68,0.2,0.4,0.55,0.96,0.0", "0.28,0.5,0.2,0.4,0.4,0.2,0.16"},
                {"0", "100", "0.14,0.15,0.2,0.8,0.55,0.5,0.16", "0.14,0.15,0.2,0.6,0.55,0.5,0.0"},
                {"0", "101", "0.2,0.3,0.08,0.4,0.7,0.2,0.08", "0.2,0.15,0.04,0.6,0.4,0.2,0.0"},
                {"0", "110", "0.1,0.3,0.08,0.8,0.7,0.5,0.16", "0.14,0.5,0.08,0.2,0.7,0.5,0.08"},
                {"0", "111", "0.1,0.15,0.2,0.2,0.4,0.2,0.0", "0.2,0.15,0.14,0.2,0.7,0.96,0.0"},
                // pair 1-2
                {"1", "000", "0.14,0.5,0.04,0.4,0.4,0.96,0.0", "0.14,0.3,0.04,0.2,0.4,0.96,0.08"},
                {"1", "001", "0.28,0.15,0.14,0.8,0.4,0.2,0.08", "0.28,0.5,0.08,0.2,0.4,0.2,0.08"},
                {"1", "010", "0.14,0.5,0.08,0.2,0.55,0.96,0.0", "0.1,0.15,0.08,0.4,0.55,0.96,0.16"},
                {"1", "011", "0.28,0.5,0.14,0.6,0.7,0.96,0.08", "0.14,0.5,0.2,0.2,0.7,0.96,0.0"},
                {"1", "100", "0.2,0.5,0.14,0.2,0.7,0.5,0.0", "0.2,0.3,0.14,0.8,0.7,0.5,0.08"},
                {"1", "101", "0.14,0.68,0.08,0.8,0.55,0.2,0.0", "0.14,0.68,0.04,0.8,0.4,0.96,0.08"},
                {"1", "110", "0.1,0.5,0.08,0.6,0.4,0.96,0.16", "0.2,0.15,0.08,0.2,0.4,0.96,0.16"},
                {"1", "111", "0.28,0.15,0.14,0.6,0.7,0.5,0.0", "0.1,0.68,0.2,0.6,0.4,0.5,0.08"},
                // pair 2-3
                {"2", "000", "0.2,0.15,0.2,0.2,0.55,0.96,0.16", "0.2,0.5,0.2,0.6,0.55,0.96,0.08"},
                {"2", "001", "0.1,0.15,0.08,0.6,0.7,0.2,0.0", "0.1,0.68,0.14,0.6,0.7,0.2,0.16"},
                {"2", "010", "0.2,0.5,0.08,0.4,0.55,0.96,0.0", "0.14,0.3,0.08,0.6,0.55,0.96,0.0"},
                {"2", "011", "0.28,0.3,0.08,0.4,0.4,0.5,0.0", "0.2,0.68,0.2,0.6,0.55,0.96,0.16"},
                {"2", "100", "0.1,0.5,0.14,0.4,0.4,0.96,0.0", "0.1,0.68,0.14,0.2,0.4,0.96,0.0"},
                {"2", "101", "0.28,0.5,0.14,0.6,0.4,0.2,0.0", "0.28,0.15,0.04,0.8,0.55,0.5,0.08"},
                {"2", "110", "0.2,0.15,0.04,0.6,0.7,0.5,0.16", "0.1,0.5,0.04,0.8,0.7,0.5,0.16"},
                {"2", "111", "0.14,0.5,0.2,0.4,0.55,0.96,0.0", "0.2,0.3,0.2,0.6,0.7,0.96,0.16"}
        };
        for (String[] r : rows) {
            int pairIdx = Integer.parseInt(r[0]);
            Map<String, double[][]> m = out.get(pairIdx);
            if (m == null) {
                m = new LinkedHashMap<String, double[][]>();
                out.put(pairIdx, m);
            }
            m.put(r[1], new double[][]{parseCsvDoubles(r[2]), parseCsvDoubles(r[3])});
        }
        return out;
    }

    private static double[] parseCsvDoubles(String csv) {
        String[] parts = csv.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = Double.parseDouble(parts[i]);
        }
        return out;
    }
}
