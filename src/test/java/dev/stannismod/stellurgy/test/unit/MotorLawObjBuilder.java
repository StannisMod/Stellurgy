package dev.stannismod.stellurgy.test.unit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** One raw triangle of a synthetic test model: group name, material name, three positions. */
final class RawTri {
    final String group;
    final String mat;
    final double[][] p;

    RawTri(String group, String mat, double[][] p) {
        this.group = group;
        this.mat = mat;
        this.p = p;
    }
}

/**
 * Deterministic synthetic motor OBJ builder for INV-CLR-53 law mutants. Serializes v/usemtl/f in one
 * pass per group in fixed order Mount, shell, focal so every f v//vn index matches the exact position
 * of its v line in the emitted file. Mount carries the real 24 Mount vertex lines; body vertices are
 * formatted %.6f so text coordinates are exact decimals with six places.
 */
final class MotorLawObjBuilder {
    private final String lower;
    private final String shellGroup;
    private final String focalGroup;
    private final StringBuilder mountBlock;
    private final Map<String, List<RawTri>> groupTris = new LinkedHashMap<String, List<RawTri>>();
    private String currentGroup;

    MotorLawObjBuilder(String lower) {
        this.lower = lower;
        int band = -1;
        String[] lows = SocketLawFixtures.lowers();
        for (int i = 0; i < lows.length; i++) {
            if (lows[i].equals(lower)) {
                band = i;
            }
        }
        if (band < 0) {
            throw new IllegalArgumentException("unknown lower stem " + lower);
        }
        String[] pairs = new String[][]{
                {"Barrel", "Bearing"},
                {"Shroud", "Bearing"},
                {"Housing", "Bearing"},
                {"Shell", "Core"}
        }[band];
        this.shellGroup = pairs[0];
        this.focalGroup = pairs[1];

        String motorObj = SocketLawFixtures.readRes("assets/libvulpes/models/block/models/motor.obj");
        StringBuilder mb = new StringBuilder();
        boolean inMount = false;
        int count = 0;
        for (String raw : motorObj.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.equals("o Mount")) {
                inMount = true;
            } else if (inMount && s.startsWith("v ")) {
                mb.append(s).append('\n');
                count++;
            } else if (inMount && count >= 24) {
                break;
            }
        }
        if (count != 24) {
            throw new IllegalStateException("expected 24 real Mount v lines, got " + count);
        }
        this.mountBlock = mb;
        this.groupTris.put(shellGroup, new ArrayList<RawTri>());
        this.groupTris.put(focalGroup, new ArrayList<RawTri>());
        this.currentGroup = shellGroup;
    }

    MotorLawObjBuilder group(String name) {
        if (!name.equals(shellGroup) && !name.equals(focalGroup)) {
            throw new IllegalArgumentException("group must be shell or focal, got " + name);
        }
        this.currentGroup = name;
        return this;
    }

    MotorLawObjBuilder tri(String mat, double[] a, double[] b, double[] c) {
        if (currentGroup == null || currentGroup.equals("Mount")) {
            throw new IllegalStateException("body triangle outside body group");
        }
        // Pre-round coordinates to the exact %.6f doubles written to file.
        double[][] ps = new double[3][];
        double[][] raw = {a, b, c};
        for (int k = 0; k < 3; k++) {
            ps[k] = new double[]{
                    Double.parseDouble(String.format(Locale.ROOT, "%.6f", raw[k][0])),
                    Double.parseDouble(String.format(Locale.ROOT, "%.6f", raw[k][1])),
                    Double.parseDouble(String.format(Locale.ROOT, "%.6f", raw[k][2]))
            };
        }
        groupTris.get(currentGroup).add(new RawTri(currentGroup, mat, ps));
        return this;
    }

    MotorLawObjBuilder box(String mat, double cx, double cy, double z0, double z1, double sx, double sy) {
        double x0 = cx - sx / 2.0, x1 = cx + sx / 2.0;
        double y0 = cy - sy / 2.0, y1 = cy + sy / 2.0;
        double[][] cs = {
                {x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0},
                {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}
        };
        int[][] quads = {
                {0, 1, 2, 3}, {4, 5, 6, 7},
                {0, 1, 5, 4}, {1, 2, 6, 5}, {2, 3, 7, 6}, {3, 0, 4, 7}
        };
        for (int[] q : quads) {
            tri(mat, cs[q[0]], cs[q[1]], cs[q[2]]);
            tri(mat, cs[q[0]], cs[q[2]], cs[q[3]]);
        }
        return this;
    }

    String buildText() {
        StringBuilder sb = new StringBuilder();
        sb.append("# synthetic task720 law model\nmtllib ").append(lower).append(".mtl\n\no Mount\n");
        sb.append(mountBlock).append("vn 0.0 0.0 1.0\n");
        int nextV = 25; // 24 Mount v lines occupy 1-based indices 1..24.
        String[] order = {shellGroup, focalGroup};
        for (String g : order) {
            sb.append("\no ").append(g).append('\n');
            for (RawTri t : groupTris.get(g)) {
                sb.append("usemtl ").append(t.mat).append('\n');
                for (int k = 0; k < 3; k++) {
                    sb.append(String.format(Locale.ROOT, "v %.6f %.6f %.6f\n",
                            t.p[k][0], t.p[k][1], t.p[k][2]));
                }
                sb.append("f ").append(nextV).append("//1 ")
                        .append(nextV + 1).append("//1 ")
                        .append(nextV + 2).append("//1\n");
                nextV += 3;
            }
        }
        return sb.toString();
    }
}
