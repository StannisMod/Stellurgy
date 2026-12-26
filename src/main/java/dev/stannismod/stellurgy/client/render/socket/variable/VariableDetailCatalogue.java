package dev.stannismod.stellurgy.client.render.socket.variable;

import dev.stannismod.stellurgy.client.render.socket.PartBand;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.VisualSpecCodec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Immutable catalogue of variable-composition detail descriptors plus the pure asset audit law that
 * both the unit gate and the client runtime guard run before a detail model may be drawn.
 *
 * <p>Audit per descriptor checks: expectedTriangles within the 320 fragment cap; OBJ present and
 * declaring exactly `mtllib <stem>.mtl` beside it; untextured `v//vn` faces with triangulated count
 * (sum of n-2 over faces) equal to expectedTriangles; MTL beside it declaring every used material with
 * numeric Kd matching that material's canonical hex in the descriptor's band palette (sRGB hex divided
 * by 255, exchange form of the MTL Kd convention). Any failure names its reason code and measured
 * numbers, never substitutes another model or colour.
 */
public final class VariableDetailCatalogue {

    /** Opens asset text by repository-style path (`assets/<domain>/<path>`), or returns null if absent. */
    public interface AssetTextLookup {
        String readAsset(String assetPath);
    }

    public static final class Audit {
        private final boolean ok;
        private final String reasonCode;
        private final String summary;
        private final int auditedModels;
        private final TreeMap<String, Integer> measuredTrianglesByModel;

        private Audit(boolean ok, String reasonCode, String summary, int auditedModels,
                      Map<String, Integer> measuredTrianglesByModel) {
            this.ok = ok;
            this.reasonCode = reasonCode;
            this.summary = summary;
            this.auditedModels = auditedModels;
            this.measuredTrianglesByModel = new TreeMap<String, Integer>(measuredTrianglesByModel);
        }

        public boolean isOk() { return ok; }
        public String getReasonCode() { return reasonCode; }
        public String getSummary() { return summary; }
        public int getAuditedModels() { return auditedModels; }
        public TreeMap<String, Integer> getMeasuredTrianglesByModel() {
            return new TreeMap<String, Integer>(measuredTrianglesByModel);
        }
    }

    private final List<PartDescriptor> descriptors;

    public VariableDetailCatalogue(List<PartDescriptor> descriptors) {
        if (descriptors == null) {
            throw new IllegalArgumentException("descriptors: must be non-null");
        }
        List<PartDescriptor> copy = new ArrayList<PartDescriptor>(descriptors.size());
        for (PartDescriptor d : descriptors) {
            if (d == null) {
                throw new IllegalArgumentException("descriptors: elements must be non-null");
            }
            copy.add(d);
        }
        this.descriptors = Collections.unmodifiableList(copy);
    }

    public static VariableDetailCatalogue fromJson(String json) {
        return new VariableDetailCatalogue(VisualSpecCodec.parsePartDescriptors(json));
    }

    public List<PartDescriptor> getDescriptors() {
        return descriptors;
    }

    public PartDescriptor findByModel(String model) {
        PartDescriptor found = null;
        for (PartDescriptor d : descriptors) {
            if (model != null && model.equals(d.getModel())) {
                if (found != null) {
                    return null;
                }
                found = d;
            }
        }
        return found;
    }

    public Audit auditAll(AssetTextLookup lookup) {
        if (lookup == null) {
            throw new IllegalArgumentException("lookup: must be non-null");
        }
        TreeMap<String, Integer> measured = new TreeMap<String, Integer>();
        for (PartDescriptor d : descriptors) {
            Audit one = auditModel(d, lookup);
            if (!one.isOk()) {
                return new Audit(false, one.reasonCode, one.summary, measured.size(), measured);
            }
            measured.putAll(one.measuredTrianglesByModel);
        }
        return new Audit(true, "OK", "All " + descriptors.size() + " variable detail models audited",
                measured.size(), measured);
    }

    public Audit auditModel(PartDescriptor descriptor, AssetTextLookup lookup) {
        if (descriptor == null || lookup == null) {
            throw new IllegalArgumentException("descriptor and lookup must be non-null");
        }
        String label = descriptor.getModel();
        if (descriptor.getExpectedTriangles() > VariableBudget.FRAGMENT_CAP) {
            return new Audit(false, "FRAGMENT_BUDGET_EXCEEDED",
                    "Model " + label + " declares " + descriptor.getExpectedTriangles()
                            + " triangles above fragment cap " + VariableBudget.FRAGMENT_CAP,
                    0, Collections.<String, Integer>emptyMap());
        }

        String objAsset = assetPathForModel(label);
        String objText = objAsset == null ? null : lookup.readAsset(objAsset);
        if (objText == null || objText.trim().isEmpty()) {
            return new Audit(false, "MISSING_OBJ", "OBJ asset missing for " + label + " (" + objAsset + ")",
                    0, Collections.<String, Integer>emptyMap());
        }

        String expectedMtlFile = fileNameWithoutExtension(objAsset) + ".mtl";
        String mtlAsset = objAsset.substring(0, objAsset.lastIndexOf('/') + 1) + expectedMtlFile;
        String declaredMtl = null;
        int mtllibCount = 0;
        String currentMat = null;
        Set<String> usedMats = new LinkedHashSet<String>();
        int measuredTriangles = 0;

        String[] lines = objText.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim().replaceAll("\\s+", " ");
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("mtllib ")) {
                mtllibCount++;
                declaredMtl = line.substring(line.indexOf(' ') + 1).trim();
            } else if (line.startsWith("usemtl ")) {
                currentMat = line.substring(line.indexOf(' ') + 1).trim();
            } else if (line.startsWith("f ")) {
                if (currentMat == null || currentMat.isEmpty()) {
                    return new Audit(false, "UNDECLARED_MATERIAL",
                            "OBJ " + objAsset + " has a face before any usemtl", 0,
                            Collections.<String, Integer>emptyMap());
                }
                usedMats.add(currentMat);
                String[] tokens = line.substring(2).split(" ");
                int verts = 0;
                for (String token : tokens) {
                    if (token == null || token.isEmpty()) {
                        continue;
                    }
                    int slashes = token.indexOf("//");
                    if (slashes <= 0) {
                        return new Audit(false, "MALFORMED_FACE",
                                "OBJ " + objAsset + " face token not v//vn: " + token, 0,
                                Collections.<String, Integer>emptyMap());
                    }
                    try {
                        Integer.parseInt(token.substring(0, slashes));
                    } catch (NumberFormatException e) {
                        return new Audit(false, "MALFORMED_FACE",
                                "OBJ " + objAsset + " non-integer vertex index: " + token, 0,
                                Collections.<String, Integer>emptyMap());
                    }
                    verts++;
                }
                if (verts < 3) {
                    return new Audit(false, "MALFORMED_FACE",
                            "OBJ " + objAsset + " face with fewer than 3 vertices", 0,
                            Collections.<String, Integer>emptyMap());
                }
                measuredTriangles += (verts - 2);
            }
        }

        if (mtllibCount != 1 || declaredMtl == null || !declaredMtl.equals(expectedMtlFile)) {
            return new Audit(false, "MTLLIB_MISMATCH",
                    "OBJ " + objAsset + " mtllib lines=" + mtllibCount + " declared='" + declaredMtl
                            + "' expected '" + expectedMtlFile + "'",
                    0, Collections.<String, Integer>emptyMap());
        }
        if (measuredTriangles <= 0 || measuredTriangles != descriptor.getExpectedTriangles()) {
            return new Audit(false, "TRIANGLE_COUNT_MISMATCH",
                    "Model " + label + " triangulated OBJ count " + measuredTriangles
                            + " differs from descriptor expectedTriangles " + descriptor.getExpectedTriangles(),
                    0, Collections.<String, Integer>emptyMap());
        }

        String mtlText = lookup.readAsset(mtlAsset);
        if (mtlText == null || mtlText.trim().isEmpty()) {
            return new Audit(false, "MISSING_MTL", "MTL asset missing beside OBJ: " + mtlAsset, 0,
                    Collections.<String, Integer>emptyMap());
        }
        Map<String, double[]> kdByName = new LinkedHashMap<String, double[]>();
        String mtlCurrent = null;
        for (String raw : mtlText.split("\\r?\\n")) {
            String line = raw.trim().replaceAll("\\s+", " ");
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("newmtl ")) {
                mtlCurrent = line.substring(line.indexOf(' ') + 1).trim();
            } else if (line.startsWith("Kd ") && mtlCurrent != null) {
                String[] parts = line.substring(3).trim().split(" ");
                if (parts.length < 3) {
                    return new Audit(false, "MISSING_KD", "Malformed Kd in " + mtlAsset + " for " + mtlCurrent,
                            0, Collections.<String, Integer>emptyMap());
                }
                try {
                    kdByName.put(mtlCurrent, new double[]{Double.parseDouble(parts[0]),
                            Double.parseDouble(parts[1]), Double.parseDouble(parts[2])});
                } catch (NumberFormatException e) {
                    return new Audit(false, "MISSING_KD", "Non-numeric Kd in " + mtlAsset + " for " + mtlCurrent,
                            0, Collections.<String, Integer>emptyMap());
                }
            }
        }

        Map<String, String> palette = paletteHexForBand(descriptor.getBand());
        for (String mat : usedMats) {
            if (!palette.containsKey(mat)) {
                return new Audit(false, "PALETTE_OUTSIDE_BAND",
                        "Model " + label + " uses material " + mat + " outside band " + descriptor.getBand(),
                        0, Collections.<String, Integer>emptyMap());
            }
            double[] kd = kdByName.get(mat);
            if (kd == null) {
                return new Audit(false, "MISSING_KD",
                        "Model " + label + " uses material " + mat + " with no Kd in " + mtlAsset,
                        0, Collections.<String, Integer>emptyMap());
            }
            double[] want = hexToFloat01(palette.get(mat));
            if (Math.abs(kd[0] - want[0]) > 1.0e-4D || Math.abs(kd[1] - want[1]) > 1.0e-4D
                    || Math.abs(kd[2] - want[2]) > 1.0e-4D) {
                return new Audit(false, "KD_MISMATCH",
                        "Model " + label + " material " + mat + " Kd differs from band hex " + palette.get(mat),
                        0, Collections.<String, Integer>emptyMap());
            }
        }

        TreeMap<String, Integer> measured = new TreeMap<String, Integer>();
        measured.put(label, measuredTriangles);
        return new Audit(true, "OK", "Model " + label + " audited: " + measuredTriangles + " triangles",
                1, measured);
    }

    /** Canonical repository asset path for a PartDescriptor model location (`domain:path`). */
    public static String assetPathForModel(String model) {
        if (model == null) {
            return null;
        }
        String domain;
        String path;
        int colon = model.indexOf(':');
        if (colon < 0) {
            domain = "minecraft";
            path = model;
        } else {
            domain = model.substring(0, colon);
            path = model.substring(colon + 1);
        }
        return "assets/" + domain.toLowerCase(Locale.ROOT) + "/" + path;
    }

    private static String fileNameWithoutExtension(String assetPath) {
        String file = assetPath.substring(assetPath.lastIndexOf('/') + 1);
        int dot = file.lastIndexOf('.');
        return dot < 0 ? file : file.substring(0, dot);
    }

    /** Ratified P1 palette hexes (common neutrals plus the named band's four accents), built fresh. */
    public static Map<String, String> paletteHexForBand(PartBand band) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        map.put("common_frame", "#1A1A1A");
        map.put("common_recess", "#333333");
        map.put("common_hull_shadow", "#6D6F72");
        map.put("common_hull_main", "#A2A5A9");
        map.put("common_panel_light", "#CCCCCC");
        if (band == PartBand.V0) {
            map.put("v0_accent_red", "#AA0000");
            map.put("v0_status_yellow", "#DBDB00");
            map.put("v0_glow_amber", "#FFFF98");
            map.put("v0_process_orange", "#FF8900");
        } else if (band == PartBand.V1) {
            map.put("v1_accent_copper", "#D16843");
            map.put("v1_trim_gold", "#EFE38F");
            map.put("v1_process_cyan", "#23A5C1");
            map.put("v1_status_green", "#389938");
        } else if (band == PartBand.V2) {
            map.put("v2_accent_violet", "#12083E");
            map.put("v2_status_green", "#389938");
            map.put("v2_glow_green", "#8FEF8F");
            map.put("v2_core_blue", "#9CB3D1");
        } else if (band == PartBand.V3) {
            map.put("v3_crystal_purple", "#8C507D");
            map.put("v3_seam_cyan", "#8FEFEF");
            map.put("v3_core_blue", "#9CB3D1");
            map.put("v3_alarm_red", "#FF6363");
        }
        return map;
    }

    public static double[] hexToFloat01(String hex) {
        String s = hex.charAt(0) == '#' ? hex.substring(1) : hex;
        int r = Integer.parseInt(s.substring(0, 2), 16);
        int g = Integer.parseInt(s.substring(2, 4), 16);
        int b = Integer.parseInt(s.substring(4, 6), 16);
        return new double[]{r / 255.0D, g / 255.0D, b / 255.0D};
    }
}
