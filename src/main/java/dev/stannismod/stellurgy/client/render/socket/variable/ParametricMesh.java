package dev.stannismod.stellurgy.client.render.socket.variable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable triangulated parametric mesh with per-triangle Kd colour (sRGB 0..1, matching the MTL Kd
 * exchange convention). Only triangles are stored, so triangleCount() IS the after-triangulation
 * count. Builders refuse zero-area triangles rather than emitting a NaN normal.
 */
public final class ParametricMesh {

    public static final class Triangle {
        private final double ax, ay, az, bx, by, bz, cx, cy, cz;
        private final double nx, ny, nz;
        private final double r, g, b;

        private Triangle(double ax, double ay, double az, double bx, double by, double bz,
                         double cx, double cy, double cz, double nx, double ny, double nz,
                         double r, double g, double b) {
            this.ax = ax;
            this.ay = ay;
            this.az = az;
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.r = r;
            this.g = g;
            this.b = b;
        }

        public double getAx() { return ax; }
        public double getAy() { return ay; }
        public double getAz() { return az; }
        public double getBx() { return bx; }
        public double getBy() { return by; }
        public double getBz() { return bz; }
        public double getCx() { return cx; }
        public double getCy() { return cy; }
        public double getCz() { return cz; }
        public double getNx() { return nx; }
        public double getNy() { return ny; }
        public double getNz() { return nz; }
        public double getR() { return r; }
        public double getG() { return g; }
        public double getB() { return b; }
    }

    public static final class Builder {
        private final List<Triangle> triangles = new ArrayList<Triangle>();

        /**
         * Appends one counter-clockwise triangle (a, b, c); outward normal is cross(b-a, c-a).
         * Refuses degenerate triangles and non-finite coordinates/colours.
         */
        public Builder addTriangle(double ax, double ay, double az,
                                   double bx, double by, double bz,
                                   double cx, double cy, double cz,
                                   double r, double g, double b) {
            double ux = bx - ax, uy = by - ay, uz = bz - az;
            double vx = cx - ax, vy = cy - ay, vz = cz - az;
            double nx = uy * vz - uz * vy;
            double ny = uz * vx - ux * vz;
            double nz = ux * vy - uy * vx;
            double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (!(len > 1.0e-12D) || Double.isNaN(len) || Double.isInfinite(len)) {
                throw new IllegalArgumentException("degenerate triangle at ("
                        + ax + "," + ay + "," + az + ")");
            }
            double[] pts = {ax, ay, az, bx, by, bz, cx, cy, cz, r, g, b};
            for (double p : pts) {
                if (Double.isNaN(p) || Double.isInfinite(p)) {
                    throw new IllegalArgumentException("non-finite coordinate or colour");
                }
            }
            triangles.add(new Triangle(ax, ay, az, bx, by, bz, cx, cy, cz,
                    nx / len, ny / len, nz / len, r, g, b));
            return this;
        }

        public int size() {
            return triangles.size();
        }

        public ParametricMesh build() {
            return new ParametricMesh(triangles);
        }
    }

    private final List<Triangle> triangles;

    private ParametricMesh(List<Triangle> triangles) {
        this.triangles = Collections.unmodifiableList(new ArrayList<Triangle>(triangles));
    }

    public static ParametricMesh empty() {
        return new ParametricMesh(Collections.<Triangle>emptyList());
    }

    public int triangleCount() {
        return triangles.size();
    }

    public List<Triangle> getTriangles() {
        return triangles;
    }

    /** Exact canonical hash of every triangle's vertex, normal and colour bits. */
    public long geometryHash() {
        long h = 0xcbf29ce484222325L;
        for (Triangle t : triangles) {
            double[] vals = {t.ax, t.ay, t.az, t.bx, t.by, t.bz, t.cx, t.cy, t.cz,
                    t.nx, t.ny, t.nz, t.r, t.g, t.b};
            for (double v : vals) {
                long bits = Double.doubleToLongBits(v);
                for (int i = 0; i < 8; i++) {
                    h ^= (bits >>> (8 * i)) & 0xFFL;
                    h *= 0x100000001b3L;
                }
            }
        }
        return h;
    }
}
