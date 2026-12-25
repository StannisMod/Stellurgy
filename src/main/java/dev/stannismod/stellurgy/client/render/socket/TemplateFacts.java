package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Immutable supplied template facts a declared socket spec is validated against. */
public final class TemplateFacts {

    private final int width;
    private final int height;
    private final int depth;
    private final int[] controllerCell;
    private final Map<String, List<String>> allowableRolesByCell;
    private final double[] t0;
    private final double[] t1;

    public TemplateFacts(int width, int height, int depth, int[] controllerCell,
                         Map<String, List<String>> allowableRolesByCell, double[] t0, double[] t1) {
        if (controllerCell == null || controllerCell.length != 3) {
            throw new IllegalArgumentException("controllerCell: must be an integer triple of length 3");
        }
        if (allowableRolesByCell == null) {
            throw new IllegalArgumentException("allowableRolesByCell: must be non-null");
        }
        if (!finiteTriple(t0) || !finiteTriple(t1)) {
            throw new IllegalArgumentException("t0/t1: host transform translations must be finite triples");
        }
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.controllerCell = controllerCell.clone();
        Map<String, List<String>> rolesCopy = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, List<String>> e : allowableRolesByCell.entrySet()) {
            List<String> roles = e.getValue() == null ? null
                    : Collections.unmodifiableList(new ArrayList<String>(e.getValue()));
            rolesCopy.put(e.getKey(), roles);
        }
        this.allowableRolesByCell = Collections.unmodifiableMap(rolesCopy);
        this.t0 = t0.clone();
        this.t1 = t1.clone();
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getDepth() {
        return depth;
    }

    public int[] getControllerCell() {
        return controllerCell.clone();
    }

    public Map<String, List<String>> getAllowableRolesByCell() {
        return allowableRolesByCell;
    }

    public double[] getT0() {
        return t0.clone();
    }

    public double[] getT1() {
        return t1.clone();
    }

    private static boolean finiteTriple(double[] v) {
        if (v == null || v.length != 3) {
            return false;
        }
        for (int i = 0; i < 3; i++) {
            if (Double.isNaN(v[i]) || Double.isInfinite(v[i])) {
                return false;
            }
        }
        return true;
    }
}
