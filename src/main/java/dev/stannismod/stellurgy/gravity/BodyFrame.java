package dev.stannismod.stellurgy.gravity;

import dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat;
import dev.stannismod.stellurgy.util.OrientedBox;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;

/** An immutable body-to-host pose; both anchors are in blocks and directions carry no translation. */
public final class BodyFrame {
    private final Vec3d bodyAnchorBlocks;
    private final Vec3d hostAnchorBlocks;
    private final Quat rotationToHost;

    public BodyFrame(Vec3d bodyAnchorBlocks, Vec3d hostAnchorBlocks, Quat rotationToHost) {
        finite(bodyAnchorBlocks);
        finite(hostAnchorBlocks);
        this.bodyAnchorBlocks = bodyAnchorBlocks;
        this.hostAnchorBlocks = hostAnchorBlocks;
        this.rotationToHost = unit(rotationToHost);
    }

    public Quat rotationToHost() {
        return rotationToHost;
    }

    public Vec3d bodyPointInHostBlocks(Vec3d bodyPointBlocks) {
        finite(bodyPointBlocks);
        return checked(hostAnchorBlocks.add(bodyDirectionInHost(bodyPointBlocks.subtract(bodyAnchorBlocks))));
    }

    public Vec3d hostPointInBodyBlocks(Vec3d hostPointBlocks) {
        finite(hostPointBlocks);
        return checked(bodyAnchorBlocks.add(hostDirectionInBody(hostPointBlocks.subtract(hostAnchorBlocks))));
    }

    public Vec3d bodyDirectionInHost(Vec3d direction) {
        finite(direction);
        double[] rotated = rotationToHost.rotate(direction.x, direction.y, direction.z);
        return checked(new Vec3d(rotated[0], rotated[1], rotated[2]));
    }

    public Vec3d hostDirectionInBody(Vec3d direction) {
        finite(direction);
        Quat inverse = new Quat(rotationToHost.w, -rotationToHost.x, -rotationToHost.y, -rotationToHost.z);
        double[] rotated = inverse.rotate(direction.x, direction.y, direction.z);
        return checked(new Vec3d(rotated[0], rotated[1], rotated[2]));
    }

    /** Minimal transport of the previous up to the resultant's opposite; zero supplies no new direction. */
    public BodyFrame alignedToResultantG(Vec3d resultantG) {
        finite(resultantG);
        double scale = Math.max(Math.abs(resultantG.x), Math.max(Math.abs(resultantG.y), Math.abs(resultantG.z)));
        if (scale == 0.0) return this;
        double x = -resultantG.x / scale, y = -resultantG.y / scale, z = -resultantG.z / scale;
        double length = Math.sqrt(x * x + y * y + z * z);
        Vec3d wantedUp = new Vec3d(x / length, y / length, z / length);
        Vec3d up = bodyDirectionInHost(new Vec3d(0, 1, 0));
        Vec3d cross = up.crossProduct(wantedUp);
        double sine = Math.hypot(Math.hypot(cross.x, cross.y), cross.z);
        double cosine = Math.max(-1.0, Math.min(1.0, up.dotProduct(wantedUp)));
        Quat change;
        // Below this roundoff envelope the cross product cannot select an axis reliably.
        // Its angular ambiguity is under 1e-14 rad, below the 1e-12 unit-direction contract.
        final double crossRoundoff = 32 * Math.ulp(1.0);
        if (sine <= crossRoundoff) {
            if (cosine >= 0.0) return this;
            // Antipodal up has no unique shortest axis. The body's own right is a stable one;
            // a fixed host axis would add a discontinuity when the host itself rotates.
            Vec3d right = bodyDirectionInHost(new Vec3d(1, 0, 0));
            change = new Quat(0, right.x, right.y, right.z);
        } else {
            double half = Math.atan2(sine, cosine) * 0.5;
            double factor = Math.sin(half);
            change = new Quat(Math.cos(half), (cross.x / sine) * factor,
                    (cross.y / sine) * factor, (cross.z / sine) * factor);
        }
        return new BodyFrame(bodyAnchorBlocks, hostAnchorBlocks, change.mul(rotationToHost));
    }

    /** A host-axis-aligned obstacle retains its actual orientation in the body's collision frame. */
    public OrientedBox hostAxisAlignedBoxInBody(AxisAlignedBB box) {
        Vec3d center = hostPointInBodyBlocks(centerBlocks(box));
        Vec3d x = hostDirectionInBody(new Vec3d(1, 0, 0));
        Vec3d y = hostDirectionInBody(new Vec3d(0, 1, 0));
        Vec3d z = hostDirectionInBody(new Vec3d(0, 0, 1));
        return new OrientedBox(center.x, center.y, center.z,
                new double[][]{{x.x, x.y, x.z}, {y.x, y.y, y.z}, {z.x, z.y, z.z}},
                new double[]{(box.maxX - box.minX) * 0.5, (box.maxY - box.minY) * 0.5, (box.maxZ - box.minZ) * 0.5});
    }

    /** Broad-phase host bounds; the returned box deliberately has ordinary AABB query semantics. */
    public AxisAlignedBB bodyBoxInHostBounds(AxisAlignedBB box) {
        Vec3d center = bodyPointInHostBlocks(centerBlocks(box));
        Vec3d x = bodyDirectionInHost(new Vec3d((box.maxX - box.minX) * 0.5, 0, 0));
        Vec3d y = bodyDirectionInHost(new Vec3d(0, (box.maxY - box.minY) * 0.5, 0));
        Vec3d z = bodyDirectionInHost(new Vec3d(0, 0, (box.maxZ - box.minZ) * 0.5));
        double hx = Math.abs(x.x) + Math.abs(y.x) + Math.abs(z.x);
        double hy = Math.abs(x.y) + Math.abs(y.y) + Math.abs(z.y);
        double hz = Math.abs(x.z) + Math.abs(y.z) + Math.abs(z.z);
        return new AxisAlignedBB(center.x - hx, center.y - hy, center.z - hz,
                center.x + hx, center.y + hy, center.z + hz);
    }

    private static Vec3d centerBlocks(AxisAlignedBB box) {
        return new Vec3d(box.minX * 0.5 + box.maxX * 0.5, box.minY * 0.5 + box.maxY * 0.5,
                box.minZ * 0.5 + box.maxZ * 0.5);
    }

    private static Quat unit(Quat value) {
        if (value == null || !Double.isFinite(value.w) || !Double.isFinite(value.x)
                || !Double.isFinite(value.y) || !Double.isFinite(value.z)) {
            throw new IllegalArgumentException("a body frame requires a finite nonzero rotation");
        }
        double scale = Math.max(Math.max(Math.abs(value.w), Math.abs(value.x)), Math.max(Math.abs(value.y), Math.abs(value.z)));
        if (scale == 0.0) throw new IllegalArgumentException("a body frame requires a nonzero rotation");
        double w = value.w / scale, x = value.x / scale, y = value.y / scale, z = value.z / scale;
        double norm = Math.sqrt(w * w + x * x + y * y + z * z);
        return new Quat(w / norm, x / norm, y / norm, z / norm);
    }

    private static Vec3d checked(Vec3d value) {
        finite(value);
        return value;
    }

    private static void finite(Vec3d value) {
        if (value == null || !Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z)) {
            throw new IllegalArgumentException("a body-frame vector must be finite");
        }
    }
}
