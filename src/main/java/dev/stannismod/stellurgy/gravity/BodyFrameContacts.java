package dev.stannismod.stellurgy.gravity;

import dev.stannismod.stellurgy.util.OrientedBox;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Contact response for a body AABB against a scene of genuinely oriented obstacles. */
public final class BodyFrameContacts {
    private BodyFrameContacts() {}

    public static Vec3d dampOnContact(Vec3d velocity, Vec3d normal, double tangentMultiplier, double normalMultiplier) {
        double lengthSquared = normal.lengthSquared();
        if (!(lengthSquared > 0) || !Double.isFinite(lengthSquared)
                || !Double.isFinite(tangentMultiplier) || !Double.isFinite(normalMultiplier)) {
            throw new IllegalArgumentException("contact damping requires a finite nonzero normal and finite multipliers");
        }
        Vec3d normalPart = normal.scale(velocity.dotProduct(normal) / lengthSquared);
        return velocity.scale(tangentMultiplier).add(normalPart.scale(normalMultiplier - tangentMultiplier));
    }

    public static final class Move {
        public final Vec3d displacement;
        private final List<Vec3d> normals;

        private Move(Vec3d displacement, List<Vec3d> normals) {
            this.displacement = displacement;
            this.normals = new ArrayList<>(normals);
        }

        public Vec3d clipVelocity(Vec3d velocity) { return project(velocity, normals); }

        public Optional<Vec3d> supportNormal() {
            Vec3d support = null;
            for (Vec3d normal : normals) {
                if (normal.y > 32 * Math.ulp(1.0) && (support == null || normal.y > support.y)) support = normal;
            }
            return Optional.ofNullable(support);
        }
    }

    /**
     * Escape the union of initially overlapping obstacles along its separating directions. Each
     * ray exits the entire connected interval, including adjacent blocks, rather than oscillating
     * between pairwise corrections. The shortest such escape is deterministic for this scene.
     */
    public static Vec3d depenetration(AxisAlignedBB body, List<OrientedBox> obstacles) {
        List<Vec3d> directions = new ArrayList<>();
        for (OrientedBox obstacle : obstacles) {
            if (obstacle.intersects(body)) directions.addAll(obstacle.separatingDirections());
        }
        if (directions.isEmpty()) return Vec3d.ZERO;
        Vec3d best = null;
        for (Vec3d direction : directions) {
            List<OrientedBox.ContactInterval> intervals = new ArrayList<>();
            for (OrientedBox obstacle : obstacles) {
                Optional<OrientedBox.ContactInterval> interval = obstacle.contactInterval(body, direction);
                if (interval.isPresent() && interval.get().exit > 0) intervals.add(interval.get());
            }
            double exit = 0, previous;
            do {
                previous = exit;
                for (OrientedBox.ContactInterval interval : intervals) {
                    if (interval.enter <= exit && interval.exit >= exit) exit = interval.exit + OrientedBox.CONTACT;
                }
            } while (exit > previous);
            Vec3d candidate = direction.scale(exit);
            if (best == null || candidate.lengthSquared() < best.lengthSquared()) best = candidate;
        }
        return best;
    }

    /** Sweeps the complete vector and retains the component allowed by all encountered contacts. */
    public static Move slide(AxisAlignedBB body, List<OrientedBox> obstacles, Vec3d desired) {
        Vec3d moved = Vec3d.ZERO, remaining = desired;
        List<Vec3d> normals = new ArrayList<>();
        while (remaining.lengthSquared() > 0) {
            double first = 1;
            List<Vec3d> hitNormals = new ArrayList<>();
            AxisAlignedBB current = body.offset(moved);
            for (OrientedBox obstacle : obstacles) {
                Optional<OrientedBox.ContactInterval> interval = obstacle.contactInterval(current, remaining);
                if (!interval.isPresent()) continue;
                OrientedBox.ContactInterval hit = interval.get();
                if (remaining.dotProduct(hit.normal) >= -64 * Math.ulp(remaining.lengthVector())) continue;
                double roundoffBlocks = OrientedBox.CONTACT;
                if (hit.exit <= 0 || hit.enter >= 1 || hit.enter * remaining.lengthVector() < -roundoffBlocks) continue;
                double fraction = Math.max(0, hit.enter);
                double tie = 64 * Math.ulp(Math.max(1, first));
                if (fraction < first - tie) {
                    first = fraction;
                    hitNormals.clear();
                }
                if (Math.abs(fraction - first) <= tie) hitNormals.add(hit.normal);
            }
            moved = moved.add(remaining.scale(first));
            if (hitNormals.isEmpty()) break;
            for (Vec3d normal : hitNormals) {
                boolean duplicate = false;
                for (Vec3d existing : normals) {
                    if (existing.dotProduct(normal) >= 1 - 64 * Math.ulp(1.0)) duplicate = true;
                }
                if (!duplicate) {
                    normals.add(normal);
                }
            }
            Vec3d tail = remaining.scale(1 - first);
            Vec3d projected = project(tail, normals);
            remaining = projected;
        }
        return new Move(moved, normals);
    }

    public static Move moveWithStep(AxisAlignedBB body, List<OrientedBox> obstacles, Vec3d desired,
            double stepHeightBlocks, boolean wasGrounded) {
        Move direct = slide(body, obstacles, desired);
        if (stepHeightBlocks <= 0 || !(wasGrounded || desired.y < 0 && direct.supportNormal().isPresent())
                || desired.x == 0 && desired.z == 0) return direct;
        double directProgress = direct.displacement.x * desired.x + direct.displacement.z * desired.z;
        if (directProgress >= desired.x * desired.x + desired.z * desired.z) return direct;
        Move up = slide(body, obstacles, new Vec3d(0, stepHeightBlocks, 0));
        Move across = slide(body.offset(up.displacement), obstacles, new Vec3d(desired.x, 0, desired.z));
        Move down = slide(body.offset(up.displacement.add(across.displacement)), obstacles,
                new Vec3d(0, desired.y - up.displacement.y, 0));
        Vec3d stepped = up.displacement.add(across.displacement).add(down.displacement);
        double stepProgress = stepped.x * desired.x + stepped.z * desired.z;
        if (!down.supportNormal().isPresent() || stepProgress <= directProgress) return direct;
        List<Vec3d> normals = new ArrayList<>(across.normals);
        normals.addAll(down.normals);
        return new Move(stepped, normals);
    }

    /** Closest velocity in the intersection of contact half-spaces (at most three active planes). */
    private static Vec3d project(Vec3d wanted, List<Vec3d> normals) {
        if (allowed(wanted, normals)) return wanted;
        Vec3d best = Vec3d.ZERO;
        double error = wanted.lengthSquared();
        for (int i = 0; i < normals.size(); i++) {
            Vec3d a = normals.get(i);
            Vec3d candidate = wanted.subtract(a.scale(wanted.dotProduct(a)));
            double candidateError = candidate.subtract(wanted).lengthSquared();
            if (allowed(candidate, normals) && candidateError < error) { best = candidate; error = candidateError; }
            for (int j = i + 1; j < normals.size(); j++) {
                Vec3d cross = a.crossProduct(normals.get(j));
                double length = cross.lengthSquared();
                if (length <= Math.pow(64 * Math.ulp(1.0), 2)) continue;
                candidate = cross.scale(wanted.dotProduct(cross) / length);
                candidateError = candidate.subtract(wanted).lengthSquared();
                if (allowed(candidate, normals) && candidateError < error) { best = candidate; error = candidateError; }
            }
        }
        return best;
    }

    private static boolean allowed(Vec3d velocity, List<Vec3d> normals) {
        double roundoff = 64 * Math.ulp(velocity.lengthVector());
        for (Vec3d normal : normals) if (velocity.dotProduct(normal) < -roundoff) return false;
        return true;
    }
}
