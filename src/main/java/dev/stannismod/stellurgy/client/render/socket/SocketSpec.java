package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable declared socket frame and local basis. The caller's explicit rotation/origin arguments
 * are never defaulted inside the socket; an invalid basis is refused by name, never re-orthogonalized.
 */
public final class SocketSpec {

    private final String id;
    private final String frameName;
    private final int[] cell;
    private final double[] translation;
    private final double[] forward;
    private final double[] up;
    private final String sizeClassName;
    private final double[] envelopeMin;
    private final double[] envelopeMax;
    private final List<String> acceptsVisualRoles;

    public SocketSpec(String id, String frame, int[] cell, double[] translation, double[] forward,
                      double[] up, String sizeClass, double[] envelopeMin, double[] envelopeMax,
                      List<String> acceptsVisualRoles) {
        this.id = id;
        this.frameName = frame;
        this.cell = cell == null ? null : cell.clone();
        this.translation = translation == null ? null : translation.clone();
        this.forward = forward == null ? null : forward.clone();
        this.up = up == null ? null : up.clone();
        this.sizeClassName = sizeClass;
        this.envelopeMin = envelopeMin == null ? null : envelopeMin.clone();
        this.envelopeMax = envelopeMax == null ? null : envelopeMax.clone();
        this.acceptsVisualRoles = acceptsVisualRoles == null ? null
                : Collections.unmodifiableList(new ArrayList<String>(acceptsVisualRoles));
        validate();
    }

    private void validate() {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("id: socket id must be non-blank");
        }
        if (!isFrameName(frameName)) {
            throw new IllegalArgumentException("frame: must be CHASSIS, YAW, PITCH or CAPTURE_NORMALIZED");
        }
        if (cell == null || cell.length != 3) {
            throw new IllegalArgumentException("cell: must be an integer triple of length 3");
        }
        if (!finiteTriple(translation)) {
            throw new IllegalArgumentException("translation: must be three finite doubles");
        }
        if (!finiteTriple(forward) || Math.abs(norm(forward) - 1.0D) > 1.0e-6D) {
            throw new IllegalArgumentException("forward: finite vector length must be within 1e-6 of 1");
        }
        if (!finiteTriple(up) || Math.abs(norm(up) - 1.0D) > 1.0e-6D) {
            throw new IllegalArgumentException("up: finite vector length must be within 1e-6 of 1");
        }
        if (Math.abs(dot(forward, up)) > 1.0e-6D) {
            throw new IllegalArgumentException("forward/up: dot product magnitude must be <= 1e-6");
        }
        if (!isSizeClassName(sizeClassName)) {
            throw new IllegalArgumentException("sizeClass: must be CELL, RUN or ASSEMBLY");
        }
        if (!finiteTriple(envelopeMin) || !finiteTriple(envelopeMax)) {
            throw new IllegalArgumentException("envelope: min and max must be finite triples");
        }
        for (int i = 0; i < 3; i++) {
            if (!(envelopeMin[i] < envelopeMax[i])) {
                throw new IllegalArgumentException("envelope: min[" + i + "] must be strictly less than max[" + i + "]");
            }
        }
        if (acceptsVisualRoles == null || acceptsVisualRoles.isEmpty()) {
            throw new IllegalArgumentException("acceptsVisualRoles: must be a non-empty list");
        }
        for (String role : acceptsVisualRoles) {
            if (role == null || role.trim().isEmpty()) {
                throw new IllegalArgumentException("acceptsVisualRoles: every role must be non-blank");
            }
        }
        double[] right = cross(up, forward);
        if (Math.abs(norm(right) - 1.0D) > 1.0e-6D) {
            throw new IllegalArgumentException("right: basis right vector length residual exceeds 1e-6");
        }
        if (Math.abs(dot(right, forward)) > 1.0e-6D || Math.abs(dot(right, up)) > 1.0e-6D) {
            throw new IllegalArgumentException("right: basis orthogonality residual exceeds 1e-6");
        }
        double det = dot(right, cross(up, forward));
        if (Math.abs(det - 1.0D) > 1.0e-6D) {
            throw new IllegalArgumentException("det: basis determinant must be 1 within 1e-6");
        }
    }

    public String getId() {
        return id;
    }

    public SocketFrame getFrame() {
        return SocketFrame.valueOf(frameName);
    }

    public int[] getCell() {
        return cell.clone();
    }

    public double[] getTranslation() {
        return translation.clone();
    }

    public double[] getForward() {
        return forward.clone();
    }

    public double[] getUp() {
        return up.clone();
    }

    public double[] getRight() {
        return cross(up, forward);
    }

    public SizeClass getSizeClass() {
        return SizeClass.valueOf(sizeClassName);
    }

    public double[] getEnvelopeMin() {
        return envelopeMin.clone();
    }

    public double[] getEnvelopeMax() {
        return envelopeMax.clone();
    }

    public List<String> getAcceptsVisualRoles() {
        return acceptsVisualRoles;
    }

    public double[] mapLocal(double px, double py, double pz) {
        double[] right = cross(up, forward);
        return new double[]{
                translation[0] + right[0] * px + up[0] * py + forward[0] * pz,
                translation[1] + right[1] * px + up[1] * py + forward[1] * pz,
                translation[2] + right[2] * px + up[2] * py + forward[2] * pz
        };
    }

    public double[] mapInParent(double px, double py, double pz, double yawDeg, double pitchDeg,
                                double[] normalizedOrigin) {
        if (Double.isNaN(yawDeg) || Double.isInfinite(yawDeg)) {
            throw new IllegalArgumentException("yawDeg: must be finite");
        }
        if (Double.isNaN(pitchDeg) || Double.isInfinite(pitchDeg)) {
            throw new IllegalArgumentException("pitchDeg: must be finite");
        }
        double[] q = mapLocal(px, py, pz);
        switch (getFrame()) {
            case CHASSIS:
                return q;
            case YAW:
                return rotateY(yawDeg, q);
            case PITCH:
                return rotateX(pitchDeg, q);
            case CAPTURE_NORMALIZED:
                if (!finiteTriple(normalizedOrigin)) {
                    throw new IllegalArgumentException("normalizedOrigin: must be three finite doubles");
                }
                double[] rotated = rotateY(yawDeg, q);
                return new double[]{
                        normalizedOrigin[0] + rotated[0],
                        normalizedOrigin[1] + rotated[1],
                        normalizedOrigin[2] + rotated[2]
                };
            default:
                throw new IllegalArgumentException("frame: unsupported frame " + frameName);
        }
    }

    static double[] rotateY(double deg, double[] v) {
        double a = Math.toRadians(deg);
        double c = Math.cos(a);
        double s = Math.sin(a);
        return new double[]{c * v[0] + s * v[2], v[1], -s * v[0] + c * v[2]};
    }

    static double[] rotateX(double deg, double[] v) {
        double a = Math.toRadians(deg);
        double c = Math.cos(a);
        double s = Math.sin(a);
        return new double[]{v[0], c * v[1] - s * v[2], s * v[1] + c * v[2]};
    }

    private static boolean isFrameName(String name) {
        if (name == null) {
            return false;
        }
        try {
            SocketFrame.valueOf(name);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isSizeClassName(String name) {
        if (name == null) {
            return false;
        }
        try {
            SizeClass.valueOf(name);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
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

    private static double[] cross(double[] a, double[] b) {
        return new double[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]
        };
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double norm(double[] v) {
        return Math.sqrt(dot(v, v));
    }
}
