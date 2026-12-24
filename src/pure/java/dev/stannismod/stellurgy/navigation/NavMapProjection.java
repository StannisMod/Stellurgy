package dev.stannismod.stellurgy.navigation;

import dev.stannismod.stellurgy.space.GalacticCoord;

/**
 * The star map's camera and projection mathematics: where a body's recorded coordinate lands on
 * the map canvas, and how the camera moves so that the point the pilot grabbed stays under his
 * cursor.
 *
 * <p>Everything here is exact linear algebra over <b>fractional sector coordinates</b>. The camera
 * is a {@code double} triple, never rounded: one sector is a millionth of a light-year, and
 * rounding the camera to integer sectors would move every projected point by more than the
 * pan/zoom tolerance the widget is held to. The projection is linear in the world offset from the
 * camera, which is what makes an exact right-inverse possible, and the inverse is what pan and
 * zoom are built on — one {@link #applyInverse} implementation, two callers, so they can never
 * disagree about the camera's axes.</p>
 *
 * <p>The three flat planes ({@code XZ}, {@code XY}, {@code YZ}) and the rotated {@code D3} view
 * share one canvas with two centre constants: the flat views are centred at {@code (194, 98)} and
 * the 3D view at {@code (200, 94)}, so the HUD strip and the triad have their own clearances. The
 * D3 inverse is exact for every yaw and every pitch in {@code [-85, 85]} — it perturbs the
 * camera along the direction that keeps the rotated depth axis still, which avoids the
 * singularities a naive plane-flip inverse divides by.</p>
 */
public final class NavMapProjection {

    /** The projection plane the map shows. */
    public enum Plane { XZ, XY, YZ, D3 }

    /** Whether the map is scaled in light-years (chart) or AU (system). */
    public enum ScaleMode { CHART, SYSTEM }

    private NavMapProjection() {
    }

    /**
     * The two sector-per-unit ratios the projection scales by: sectors per light-year and sectors
     * per AU. Passed in as plain numbers so this class never depends on where the constants come
     * from — the screen builds one {@code Units} from the mod's block-per-unit constants, and a
     * test builds one from its own.
     */
    public static final class Units {
        /** Sectors in one light-year. */
        public final double sectorsPerLy;
        /** Sectors in one AU. */
        public final double sectorsPerAu;

        public Units(double sectorsPerLy, double sectorsPerAu) {
            this.sectorsPerLy = sectorsPerLy;
            this.sectorsPerAu = sectorsPerAu;
        }

        /** A world sector delta expressed in the active unit (ly or AU). */
        public double toUnit(double deltaSectors, ScaleMode mode) {
            return mode == ScaleMode.CHART ? deltaSectors / sectorsPerLy : deltaSectors / sectorsPerAu;
        }

        /** A delta in the active unit expressed back in world sectors. */
        public double unitDeltaToSectors(double unitDelta, ScaleMode mode) {
            return mode == ScaleMode.CHART ? unitDelta * sectorsPerLy : unitDelta * sectorsPerAu;
        }
    }

    /**
     * Project {@code pos} onto the map canvas: {@code {sxLocal, syLocal}} in canvas-local pixels
     * for the given plane, camera (fractional galactic sectors), pixels-per-unit, scale mode, units and
     * D3 view angles. The flat planes ignore the angles.
     */
    public static double[] project(GalacticCoord pos, double camSecX, double camSecY, double camSecZ,
                                   Plane plane, double pxPerUnit, ScaleMode scaleMode, Units units,
                                   double yawDeg, double pitchDeg) {
        double uX = units.toUnit(galacticSectorsOf(pos)[0] - camSecX, scaleMode);
        double uY = units.toUnit(galacticSectorsOf(pos)[1] - camSecY, scaleMode);
        double uZ = units.toUnit(galacticSectorsOf(pos)[2] - camSecZ, scaleMode);
        if (plane == Plane.XZ) {
            return new double[] {194.0 + uX * pxPerUnit, 98.0 + uZ * pxPerUnit};
        }
        if (plane == Plane.XY) {
            return new double[] {194.0 + uX * pxPerUnit, 98.0 - uY * pxPerUnit};
        }
        if (plane == Plane.YZ) {
            return new double[] {194.0 + uZ * pxPerUnit, 98.0 - uY * pxPerUnit};
        }
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);
        double x1 = uX * Math.cos(yaw) - uZ * Math.sin(yaw);
        double z1 = uX * Math.sin(yaw) + uZ * Math.cos(yaw);
        double yUp = uY * Math.cos(pitch) - z1 * Math.sin(pitch);
        return new double[] {200.0 + x1 * pxPerUnit, 94.0 - yUp * pxPerUnit};
    }

    /**
     * The exact right-inverse of the projection's linear part: the world unit delta
     * {@code {dX, dY, dZ}} whose projection at the same camera and scale lands at
     * {@code (X1, Y1)} screen units from the plane's centre. Shared by pan and zoom, so the two
     * never disagree about the axes. Exact for every yaw and every pitch in {@code [-85, 85]}
     * (where {@code cos(pitch) > 0}): the D3 form perturbs the camera keeping the rotated depth
     * axis still, by substitution {@code X1' = X1}, {@code z1' = 0}, {@code Y1' = Y1}.
     */
    public static double[] applyInverse(double x1, double y1, Plane plane, double yawDeg, double pitchDeg) {
        if (plane == Plane.XZ) {
            return new double[] {x1, 0.0, y1};
        }
        if (plane == Plane.XY) {
            return new double[] {x1, -y1, 0.0};
        }
        if (plane == Plane.YZ) {
            return new double[] {0.0, -y1, x1};
        }
        double yaw = Math.toRadians(yawDeg);
        double pitch = Math.toRadians(pitchDeg);
        return new double[] {x1 * Math.cos(yaw), -y1 / Math.cos(pitch), -x1 * Math.sin(yaw)};
    }

    /**
     * The camera delta (fractional sectors, to be <b>added</b> to the camera, never rounded) that
     * makes the map follow a screen drag of {@code (dxPx, dyPx)}: a fixed world point moves by
     * {@code (+dxPx, +dyPx)} on screen.
     */
    public static double[] panCameraDelta(double dxPx, double dyPx, double scale, Plane plane,
                                          double yawDeg, double pitchDeg, ScaleMode mode, Units units) {
        double[] d = applyInverse(-dxPx / scale, -dyPx / scale, plane, yawDeg, pitchDeg);
        return new double[] {
                units.unitDeltaToSectors(d[0], mode),
                units.unitDeltaToSectors(d[1], mode),
                units.unitDeltaToSectors(d[2], mode)};
    }

    /**
     * The camera delta (fractional sectors, to be <b>added</b> to the camera, never rounded) that
     * keeps the world point under {@code (mxLocal, myLocal)} anchored there while the scale
     * changes from {@code oldScale} to {@code newScale}. The caller passes the already-clamped
     * {@code newScale}, so clamping can never fight the anchor. Equal scales yield
     * {@code {0, 0, 0}}.
     */
    public static double[] zoomCameraDelta(double mxLocal, double myLocal, double oldScale, double newScale,
                                           Plane plane, double yawDeg, double pitchDeg,
                                           ScaleMode mode, Units units) {
        double f = (1.0 / oldScale) - (1.0 / newScale);
        double[] d = applyInverse(f * (mxLocal - centreX(plane)), f * (myLocal - centreY(plane)),
                plane, yawDeg, pitchDeg);
        return new double[] {
                units.unitDeltaToSectors(d[0], mode),
                units.unitDeltaToSectors(d[1], mode),
                units.unitDeltaToSectors(d[2], mode)};
    }

    /** The canvas x the plane projects its centre to: {@code 194} flat, {@code 200} in D3. */
    public static double centreX(Plane plane) {
        return plane == Plane.D3 ? 200.0 : 194.0;
    }

    /** The canvas y the plane projects its centre to: {@code 98} flat, {@code 94} in D3. */
    public static double centreY(Plane plane) {
        return plane == Plane.D3 ? 94.0 : 98.0;
    }

    /** The pixels-per-unit actually in force: chart pixels per ly, or system pixels per AU. */
    public static double effectiveScale(ScaleMode mode, double chartPxPerLy, double systemPxPerAu) {
        return mode == ScaleMode.CHART ? chartPxPerLy : systemPxPerAu;
    }

    /**
     * The fractional galactic sectors of {@code pos}: a coordinate named in any zone lattice is
     * converted through its static cell frame, so the plotted position and the camera subtraction
     * share one lattice. The camera and the pan and zoom deltas are galactic sectors already, and
     * {@link Units} counts sectors at {@link GalacticCoord#CELL} blocks each.
     */
    public static double[] galacticSectorsOf(GalacticCoord pos) {
        dev.stannismod.stellurgy.space.AbsolutePos abs = dev.stannismod.stellurgy.space.CellFrames.STATIC.absoluteOf(pos, 0L);
        return new double[] {abs.sectorX() + (double) abs.localX() / (double) GalacticCoord.CELL,
                abs.sectorY() + (double) abs.localY() / (double) GalacticCoord.CELL,
                abs.sectorZ() + (double) abs.localZ() / (double) GalacticCoord.CELL};
    }
}
