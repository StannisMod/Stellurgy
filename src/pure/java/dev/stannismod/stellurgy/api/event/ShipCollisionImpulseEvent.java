package dev.stannismod.stellurgy.api.event;

import net.minecraft.world.World;
import net.minecraftforge.fml.common.eventhandler.Event;

/**
 * Collision impulse transferred in one physics step, delivered on the server game thread in
 * physics-step order within its world. Contact-point order is unspecified; multiplicity is retained.
 * All positions are world block coordinates; all impulses are kg blocks per engine second.
 * The report is a detached immutable value, including its contact points. This event does not
 * apply damage and is independent of the first-meeting {@link ShipCollisionEvent}.
 */
public final class ShipCollisionImpulseEvent extends Event {
    public final World world;
    public final Report report;

    public ShipCollisionImpulseEvent(World world, Report report) {
        this.world = java.util.Objects.requireNonNull(world, "collision world");
        this.report = java.util.Objects.requireNonNull(report, "collision impulse report");
    }

    /** Every vector is the impulse on {@link Report#ship}; the other ship receives its negative. */
    public static final class Point {
        public final double x, y, z;
        public final double normalX, normalY, normalZ;
        public final double frictionX, frictionY, frictionZ;

        public Point(double x, double y, double z, double normalX, double normalY, double normalZ,
                     double frictionX, double frictionY, double frictionZ) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.normalX = normalX;
            this.normalY = normalY;
            this.normalZ = normalZ;
            this.frictionX = frictionX;
            this.frictionY = frictionY;
            this.frictionZ = frictionZ;
        }
    }

    public static final class Report {
        public final java.util.UUID ship;
        /** Null identifies stationary terrain, rather than a second ship. */
        public final java.util.UUID otherShip;
        /** Monotonic physics-step number within this world's physics-loop lifetime. */
        public final long step;
        public final double stepSeconds;
        public final java.util.List<Point> points;
        public final double impulseX, impulseY, impulseZ;
        /** Sum of normal impulse magnitudes, not the magnitude of the resultant vector. */
        public final double normalImpulse;

        public Report(java.util.UUID ship, java.util.UUID otherShip, long step, double stepSeconds,
                      java.util.List<Point> points) {
            this.ship = java.util.Objects.requireNonNull(ship, "ship identity");
            this.otherShip = otherShip;
            this.step = step;
            if (!(stepSeconds > 0.0D) || !Double.isFinite(stepSeconds)) {
                throw new IllegalArgumentException("collision step seconds " + stepSeconds);
            }
            this.stepSeconds = stepSeconds;
            this.points = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(points));
            double x = 0, y = 0, z = 0, normal = 0;
            for (Point p : this.points) {
                x += p.normalX + p.frictionX;
                y += p.normalY + p.frictionY;
                z += p.normalZ + p.frictionZ;
                normal += Math.sqrt(p.normalX * p.normalX + p.normalY * p.normalY + p.normalZ * p.normalZ);
            }
            impulseX = x;
            impulseY = y;
            impulseZ = z;
            normalImpulse = normal;
        }
    }
}
