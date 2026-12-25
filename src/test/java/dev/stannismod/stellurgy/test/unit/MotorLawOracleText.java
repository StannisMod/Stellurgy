package dev.stannismod.stellurgy.test.unit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Independent text/JSON oracles and clean asset loaders for INV-CLR-53 tests. Zero static fields. */
final class MotorLawOracleText {

    static String[] mtlTags() {
        return new String[]{
                "mtl-directive:", "mtl-d:", "mtl-structure:", "mtl-kd-range:", "mtl-kd-hex:", "palette:"
        };
    }

    static String[] formatTags() {
        return new String[]{"format-vt:", "format-face:", "format-mtllib:", "groups:", "material-use:"};
    }

    static String[] blockstateTagsList() {
        return new String[]{"blockstate-keys:", "blockstate-model:"};
    }

    private MotorLawOracleText() {
    }

    static Map<String, String> cleanObjMap() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (String low : SocketLawFixtures.lowers()) {
            m.put(low, SocketLawFixtures.readRes("assets/libvulpes/models/block/models/" + low + ".obj"));
        }
        return m;
    }

    static Map<String, String> cleanMtlMap() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (String low : SocketLawFixtures.lowers()) {
            m.put(low, SocketLawFixtures.readRes("assets/libvulpes/models/block/models/" + low + ".mtl"));
        }
        return m;
    }

    static Map<String, String> cleanBsMap() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        for (String low : SocketLawFixtures.lowers()) {
            m.put(low, SocketLawFixtures.readRes("assets/libvulpes/blockstates/" + low + ".json"));
        }
        return m;
    }

    static Set<String> collectTags(List<String> problems, String stem, String[] knownTags) {
        Set<String> out = new LinkedHashSet<String>();
        for (String t : knownTags) {
            if (SocketLawFixtures.hasTag(problems, stem, t)) {
                out.add(t);
            }
        }
        return out;
    }

    static Map<String, Integer> paletteHexMap(int band) {
        Map<String, Integer> map = new LinkedHashMap<String, Integer>();
        map.put("common_frame", 0x1A1A1A);
        if (band == 3) {
            map.put("common_hull_shadow", 0x6D6F72);
            map.put("common_panel_light", 0xCCCCCC);
            map.put("v3_crystal_purple", 0x8C507D);
            map.put("v3_seam_cyan", 0x8FEFEF);
            return map;
        }
        map.put("common_hull_main", 0xA2A5A9);
        map.put("common_hull_shadow", 0x6D6F72);
        map.put("common_panel_light", 0xCCCCCC);
        if (band == 0) {
            map.put("v0_accent_red", 0xAA0000);
        } else if (band == 1) {
            map.put("v1_accent_copper", 0xD16843);
        } else if (band == 2) {
            map.put("v2_core_blue", 0x9CB3D1);
        }
        return map;
    }

    static boolean isAnonymousMaterial(String name) {
        if (name == null || name.trim().isEmpty()) {
            return true;
        }
        return "Material".equals(name) || "default".equals(name) || name.matches("Material\\d+");
    }

    static List<RawTri> parseRawTris(String objText) {
        List<double[]> verts = new ArrayList<double[]>();
        List<RawTri> tris = new ArrayList<RawTri>();
        String group = null;
        String mat = null;
        for (String raw : objText.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.isEmpty() || s.startsWith("#")) {
                continue;
            }
            String[] tok = s.split("\\s+");
            if ("v".equals(tok[0]) && tok.length == 4) {
                try {
                    verts.add(new double[]{Double.parseDouble(tok[1]), Double.parseDouble(tok[2]),
                            Double.parseDouble(tok[3])});
                } catch (NumberFormatException ignored) {
                    // malformed vertex lines are format-face domain, not valid geometry
                }
            } else if ("o".equals(tok[0])) {
                group = tok.length > 1 ? tok[1] : "";
            } else if ("usemtl".equals(tok[0])) {
                mat = tok.length > 1 ? tok[1] : "";
            } else if ("f".equals(tok[0]) && tok.length == 4) {
                double[][] pts = new double[3][];
                boolean ok = true;
                for (int k = 0; k < 3; k++) {
                    String[] parts = tok[k + 1].split("//", -1);
                    if (parts.length != 2 || !parts[0].matches("\\d+")) {
                        ok = false;
                    } else {
                        try {
                            int vi = Integer.parseInt(parts[0]) - 1;
                            if (vi < 0 || vi >= verts.size()) {
                                ok = false;
                            } else {
                                pts[k] = verts.get(vi);
                            }
                        } catch (NumberFormatException e) {
                            ok = false;
                        }
                    }
                }
                if (ok) {
                    tris.add(new RawTri(group, mat, pts));
                }
            }
        }
        return tris;
    }

    static Set<String> objFormatTags(String objText, String mtlText, String lower) {
        int vt = 0, vCount = 0, vnCount = 0, badFace = 0, badVert = 0;
        List<String> mtllibs = new ArrayList<String>();
        List<String> oNames = new ArrayList<String>();
        List<String> usemtls = new ArrayList<String>();
        List<int[]> faceRefs = new ArrayList<int[]>();

        for (String raw : objText.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.isEmpty() || s.startsWith("#")) {
                continue;
            }
            String[] tok = s.split("\\s+");
            String head = tok[0];
            if ("vt".equals(head)) {
                vt++;
            } else if ("o".equals(head)) {
                oNames.add(tok.length >= 2 ? tok[1] : "");
            } else if ("v".equals(head)) {
                if (tok.length != 4) {
                    badVert++;
                } else {
                    try {
                        Double.parseDouble(tok[1]);
                        Double.parseDouble(tok[2]);
                        Double.parseDouble(tok[3]);
                        vCount++;
                    } catch (NumberFormatException e) {
                        badVert++;
                    }
                }
            } else if ("vn".equals(head)) {
                vnCount++;
            } else if ("mtllib".equals(head)) {
                mtllibs.add(tok.length >= 2 ? tok[1] : "");
            } else if ("usemtl".equals(head)) {
                usemtls.add(tok.length >= 2 ? tok[1] : "");
            } else if ("f".equals(head)) {
                if (tok.length != 4) {
                    badFace++;
                } else {
                    int[] vi = new int[3];
                    int[] ni = new int[3];
                    boolean ok = true;
                    for (int k = 0; k < 3; k++) {
                        String ref = tok[k + 1];
                        String[] parts = ref.split("//", -1);
                        if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()
                                || !parts[0].matches("\\d+") || !parts[1].matches("\\d+")) {
                            ok = false;
                        } else {
                            try {
                                vi[k] = Integer.parseInt(parts[0]) - 1;
                                ni[k] = Integer.parseInt(parts[1]) - 1;
                            } catch (NumberFormatException e) {
                                ok = false;
                            }
                        }
                    }
                    if (!ok) {
                        badFace++;
                    } else {
                        faceRefs.add(new int[]{vi[0], ni[0], vi[1], ni[1], vi[2], ni[2]});
                    }
                }
            }
        }

        Set<String> out = new LinkedHashSet<String>();
        if (vt != 0) {
            out.add("format-vt:");
        }
        boolean rangeBad = false;
        for (int[] r : faceRefs) {
            for (int k = 0; k < 3; k++) {
                int vi = r[2 * k], ni = r[2 * k + 1];
                if (vi < 0 || vi >= vCount || ni < 0 || ni >= vnCount) {
                    rangeBad = true;
                }
            }
        }
        if (badFace > 0 || badVert > 0 || rangeBad) {
            out.add("format-face:");
        }
        if (mtllibs.size() != 1 || !((lower + ".mtl").equals(mtllibs.get(0)))) {
            out.add("format-mtllib:");
        }

        int band = -1;
        String[] lows = SocketLawFixtures.lowers();
        for (int i = 0; i < lows.length; i++) {
            if (lows[i].equals(lower)) {
                band = i;
            }
        }
        String shell = new String[]{"Barrel", "Shroud", "Housing", "Shell"}[band];
        String focal = new String[]{"Bearing", "Bearing", "Bearing", "Core"}[band];
        Set<String> gset = new HashSet<String>(oNames);
        Set<String> expG = new HashSet<String>(Arrays.asList("Mount", shell, focal));
        if (oNames.size() != 3 || gset.size() != 3 || !gset.equals(expG)) {
            out.add("groups:");
        }

        Set<String> mtlNames = new HashSet<String>();
        for (String raw : mtlText.split("\\r?\\n")) {
            String s = raw.trim();
            if (!s.isEmpty() && !s.startsWith("#")) {
                String[] tok = s.split("\\s+");
                if ("newmtl".equals(tok[0]) && tok.length >= 2) {
                    mtlNames.add(tok[1]);
                }
            }
        }
        for (String u : usemtls) {
            if (isAnonymousMaterial(u) || !mtlNames.contains(u)) {
                out.add("material-use:");
            }
        }
        return out;
    }

    static Set<String> mtlTags(String mtlText, int band) {
        Map<String, double[]> kdMap = new LinkedHashMap<String, double[]>();
        boolean directiveErr = false, dErr = false, structErr = false, rangeErr = false;
        String cur = null;

        for (String raw : mtlText.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.isEmpty() || s.startsWith("#")) {
                continue;
            }
            String[] tok = s.split("\\s+");
            String head = tok[0];
            if ("newmtl".equals(head)) {
                if (tok.length != 2 || tok[1].trim().isEmpty()) {
                    structErr = true;
                    cur = null;
                    continue;
                }
                cur = tok[1];
                if (kdMap.containsKey(cur)) {
                    structErr = true;
                }
                kdMap.put(cur, null);
            } else if ("Kd".equals(head)) {
                if (tok.length != 4 || cur == null) {
                    structErr = true;
                    continue;
                }
                try {
                    double[] rgb = {Double.parseDouble(tok[1]), Double.parseDouble(tok[2]), Double.parseDouble(tok[3])};
                    if (rgb[0] < 0 || rgb[0] > 1 || rgb[1] < 0 || rgb[1] > 1 || rgb[2] < 0 || rgb[2] > 1
                            || Double.isNaN(rgb[0]) || Double.isNaN(rgb[1]) || Double.isNaN(rgb[2])) {
                        rangeErr = true;
                    }
                    if (kdMap.get(cur) != null) {
                        structErr = true;
                    }
                    kdMap.put(cur, rgb);
                } catch (NumberFormatException e) {
                    structErr = true;
                }
            } else if ("d".equals(head)) {
                boolean ok = tok.length == 2;
                if (ok) {
                    try {
                        ok = Math.abs(Double.parseDouble(tok[1]) - 1.0) <= 1.0e-6;
                    } catch (NumberFormatException e) {
                        ok = false;
                    }
                }
                if (!ok) {
                    dErr = true;
                }
            } else {
                directiveErr = true;
            }
        }

        Map<String, Integer> pal = paletteHexMap(band);
        boolean hexErr = false, palErr = false;
        double tol = 2.0D / 255.0D;
        for (Map.Entry<String, double[]> e : kdMap.entrySet()) {
            String name = e.getKey();
            Integer hex = pal.get(name);
            if (hex == null || isAnonymousMaterial(name)) {
                palErr = true;
                continue;
            }
            double[] kd = e.getValue();
            if (kd == null) {
                hexErr = true;
                continue;
            }
            double er = ((hex >> 16) & 0xFF) / 255.0;
            double eg = ((hex >> 8) & 0xFF) / 255.0;
            double eb = (hex & 0xFF) / 255.0;
            if (Math.abs(kd[0] - er) > tol || Math.abs(kd[1] - eg) > tol || Math.abs(kd[2] - eb) > tol) {
                hexErr = true;
            }
        }

        Set<String> out = new LinkedHashSet<String>();
        if (directiveErr) out.add("mtl-directive:");
        if (dErr) out.add("mtl-d:");
        if (structErr) out.add("mtl-structure:");
        if (rangeErr) out.add("mtl-kd-range:");
        if (hexErr) out.add("mtl-kd-hex:");
        if (palErr) out.add("palette:");
        return out;
    }

    static Set<String> blockstateTags(String json, String lower) {
        Set<String> out = new LinkedHashSet<String>();
        JsonObject root = null;
        try {
            JsonElement el = new JsonParser().parse(json);
            if (el != null && el.isJsonObject()) {
                root = el.getAsJsonObject();
            }
        } catch (RuntimeException ignored) {
            root = null;
        }
        if (root == null) {
            out.add("blockstate-keys:");
            return out;
        }
        JsonElement variantsEl = root.get("variants");
        if (variantsEl == null || !variantsEl.isJsonObject()) {
            out.add("blockstate-keys:");
            return out;
        }
        JsonObject variants = variantsEl.getAsJsonObject();
        List<String> expectedKeys = new ArrayList<String>(Arrays.asList(
                "facing=north", "facing=south", "facing=west", "facing=east", "facing=up", "facing=down", "inventory"));
        Set<String> actualKeys = new TreeSet<String>();
        for (Map.Entry<String, JsonElement> en : variants.entrySet()) {
            actualKeys.add(en.getKey());
        }
        if (!actualKeys.equals(new TreeSet<String>(expectedKeys))) {
            out.add("blockstate-keys:");
        }
        for (String key : expectedKeys) {
            JsonElement entry = variants.get(key);
            if (entry == null || !entry.isJsonObject()) {
                out.add("blockstate-model:");
                continue;
            }
            JsonElement modelEl = entry.getAsJsonObject().get("model");
            if (modelEl == null || !modelEl.isJsonPrimitive()) {
                out.add("blockstate-model:");
                continue;
            }
            String raw = modelEl.getAsString();
            int colon = raw.indexOf(':');
            String domain = colon >= 0 ? raw.substring(0, colon).toLowerCase(Locale.ROOT) : "minecraft";
            String path = (colon >= 0 ? raw.substring(colon + 1) : raw).toLowerCase(Locale.ROOT);
            // Forge Variant.getResourceLocationBlock prepends block/, ModelLoaderRegistry.getActualLocation prepends models/.
            String resolved = domain + ":models/block/" + path;
            String expectedLoc = "libvulpes:models/block/models/" + lower + ".obj";
            if (!expectedLoc.equals(resolved)) {
                out.add("blockstate-model:");
            }
        }
        return out;
    }

    static List<double[]> mountVerts(String objText) {
        List<double[]> mv = new ArrayList<double[]>();
        boolean inMount = false;
        for (String raw : objText.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.startsWith("o ")) {
                String[] tok = s.split("\\s+");
                inMount = tok.length >= 2 && "Mount".equals(tok[1]);
            } else if (inMount && s.startsWith("v ")) {
                String[] t = s.split("\\s+");
                if (t.length == 4) {
                    mv.add(new double[]{Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3])});
                }
            }
        }
        return mv;
    }

    static boolean multisetsMatch(List<double[]> a, List<double[]> b, double tol) {
        if (a.size() != b.size()) {
            return false;
        }
        boolean[] used = new boolean[b.size()];
        for (double[] pa : a) {
            boolean found = false;
            for (int j = 0; j < b.size(); j++) {
                double[] pb = b.get(j);
                if (!used[j] && !found
                        && Math.abs(pa[0] - pb[0]) <= tol && Math.abs(pa[1] - pb[1]) <= tol
                        && Math.abs(pa[2] - pb[2]) <= tol) {
                    used[j] = true;
                    found = true;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    static String canonicalDigest(String objText) {
        List<String> rows = new ArrayList<String>();
        List<double[]> verts = new ArrayList<double[]>();
        String group = "null";
        for (String raw : objText.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.isEmpty() || s.startsWith("#")) {
                continue;
            }
            String[] t = s.split("\\s+");
            if ("o".equals(t[0])) {
                group = String.valueOf(t.length > 1 ? t[1] : "");
            } else if ("v".equals(t[0]) && t.length == 4) {
                verts.add(new double[]{Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3])});
            } else if ("f".equals(t[0]) && t.length == 4) {
                StringBuilder sb = new StringBuilder(group);
                for (int k = 1; k <= 3; k++) {
                    int vi = Integer.parseInt(t[k].split("//")[0]) - 1;
                    if (vi >= 0 && vi < verts.size()) {
                        double[] p = verts.get(vi);
                        for (int a = 0; a < 3; a++) {
                            sb.append(',').append(Math.round(p[a] * 100000.0D));
                        }
                    }
                }
                rows.add(sb.toString());
            }
        }
        Collections.sort(rows);
        StringBuilder joined = new StringBuilder();
        for (String r : rows) {
            joined.append(r).append('\n');
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(joined.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
