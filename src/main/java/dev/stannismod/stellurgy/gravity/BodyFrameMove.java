package dev.stannismod.stellurgy.gravity;

import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import net.minecraft.block.Block;
import dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat;
import dev.stannismod.stellurgy.util.OrientedBox;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import java.util.ArrayList;
import java.util.List;

/** The move's private collision coordinates never become the world's entity/chunk coordinates. */
public final class BodyFrameMove {
    private BodyFrameMove() {}

    public static final class Scope {
        final Entity body;
        final BodyFrame frame;
        boolean colliding = true;
        Vec3d positionBodyBlocks = Vec3d.ZERO;
        BodyFrameContacts.Move contacts;
        Vec3d nativeDisplacement;

        private Scope(Entity body, BodyFrame frame) {
            this.body = body;
            this.frame = frame;
        }

        public double x() { return positionBodyBlocks.x; }
        public double y() { return positionBodyBlocks.y; }
        public double z() { return positionBodyBlocks.z; }
    }

    public static Scope scope(Entity body) {
        return body instanceof FieldFramedBody ? ((FieldFramedBody) body).stellurgy$bodyMoveScope() : null;
    }

    public static boolean colliding(Entity body) {
        Scope scope = scope(body);
        return scope != null && scope.colliding;
    }

    public static boolean move(Entity body, MoverType type, double x, double y, double z) {
        if (!WorldBodyFrameTick.updating(body) || scope(body) != null) return false;
        FieldFramedBody slot = (FieldFramedBody) body;
        Scope scope = new Scope(body, WorldBodyFrameTick.atFeet(body));
        slot.stellurgy$setBodyMoveScope(scope);
        double half = body.width / 2.0;
        boolean nativeStarted = false;
        try {
            body.setEntityBoundingBox(new AxisAlignedBB(-half, 0, -half, half, body.height, half));
            nativeStarted = true;
            body.move(type, x, y, z);
            if (scope.contacts != null) {
                setMotion(body, scope.contacts.clipVelocity(motion(body)));
            }
            WorldBodyFrameTick.noteContactNormal(body, scope.contacts == null ? null : scope.contacts.supportNormal().orElse(null));
        } finally {
            try {
                if (scope.colliding && nativeStarted) restorePosition(body);
            } finally {
                slot.stellurgy$setBodyMoveScope(null);
                WorldBodyFrameTick.restoreHostBounds(body);
            }
        }
        return true;
    }

    public static void restorePosition(Entity body) {
        Scope scope = scope(body);
        AxisAlignedBB box = body.getEntityBoundingBox();
        scope.positionBodyBlocks = new Vec3d((box.minX + box.maxX) / 2, box.minY, (box.minZ + box.maxZ) / 2);
        Vec3d host = scope.frame.bodyPointInHostBlocks(scope.positionBodyBlocks);
        body.posX = host.x; body.posY = host.y; body.posZ = host.z;
        scope.colliding = false;
        WorldBodyFrameTick.restoreHostBounds(body);
    }

    public static List<AxisAlignedBB> obstacles(World world, Entity body, AxisAlignedBB bodyQuery) {
        Scope scope = scope(body);
        AxisAlignedBB hostQuery = scope.frame.bodyBoxInHostBounds(bodyQuery);
        List<AxisAlignedBB> result = new ArrayList<>();
        AxisAlignedBB bodyBox = body.getEntityBoundingBox();
        try {
            body.setEntityBoundingBox(scope.frame.bodyBoxInHostBounds(bodyBox));
            // This call is outside Entity.move's redirect. Entity-dependent block shapes still
            // receive their body, with its actual host position and host bounds.
            for (AxisAlignedBB box : world.getCollisionBoxes(body, hostQuery)) {
                AxisAlignedBB turned = scope.frame.hostAxisAlignedBoxInBody(box);
                if (turned.intersects(bodyQuery)) result.add(turned);
            }
        } finally {
            body.setEntityBoundingBox(bodyBox);
        }
        return result;
    }

    public static void resolveShapeOverlap(Entity body) {
        if (body.noClip) return;
        BodyFrame frame = WorldBodyFrameTick.atFeet(body);
        double half = body.width / 2.0;
        AxisAlignedBB box = new AxisAlignedBB(-half, 0, -half, half, body.height, half);
        // A rotation about the feet changes each point by at most twice its distance from them.
        double rotationReach = 2 * Math.sqrt(body.height * body.height + 2 * half * half);
        List<OrientedBox> scene = new ArrayList<>();
        for (AxisAlignedBB obstacle : body.world.getCollisionBoxes(body, frame.bodyBoxInHostBounds(box).grow(rotationReach))) {
            scene.add(frame.hostAxisAlignedBoxInBody(obstacle));
        }
        Vec3d shift = frame.bodyDirectionInHost(BodyFrameContacts.depenetration(box, scene));
        body.posX += shift.x; body.posY += shift.y; body.posZ += shift.z;
        WorldBodyFrameTick.restoreHostBounds(body);
    }

    /** The primary native collision query has already applied webs, piston limits and sneaking. */
    public static void prepareNativeMove(Entity body, double x, double y, double z) {
        Scope scope = scope(body);
        if (scope != null && scope.colliding) scope.nativeDisplacement = new Vec3d(x, y, z);
    }

    public static List<AxisAlignedBB> solveNativeMove(World world, Entity body, AxisAlignedBB query) {
        Scope scope = scope(body);
        if (scope == null || !scope.colliding) return world.getCollisionBoxes(body, query);
        AxisAlignedBB box = body.getEntityBoundingBox();
        // Reconstructing a displacement from the expanded bounds loses bits; vanilla treats even
        // that rounding difference as an impact and invokes onLanded during free flight.
        Vec3d desired = scope.nativeDisplacement;
        if (desired == null) throw new IllegalStateException("native body displacement was not captured before its collision query");
        double reach = desired.lengthVector() + body.stepHeight;
        List<OrientedBox> scene = new ArrayList<>();
        for (AxisAlignedBB obstacle : obstacles(world, body, box.grow(reach))) scene.add((OrientedBox) obstacle);
        scope.contacts = BodyFrameContacts.moveWithStep(box, scene, desired, body.stepHeight, body.onGround);
        return java.util.Collections.emptyList();
    }

    public static double resolvedComponent(Entity body, double ordinary, int axis) {
        Scope scope = scope(body);
        if (scope == null || scope.contacts == null) return ordinary;
        Vec3d move = scope.contacts.displacement;
        return axis == 0 ? move.x : axis == 1 ? move.y : move.z;
    }

    public static boolean hasResolvedContacts(Entity body) {
        Scope scope = scope(body);
        return scope != null && scope.contacts != null;
    }

    public static void applyGroundContact(Entity body) {
        Scope scope = scope(body);
        if (scope != null && scope.contacts != null) body.onGround = scope.contacts.supportNormal().isPresent();
    }

    /** The landed block's normal response acts on its contact normal, including on an oblique face. */
    public static void landed(Block block, World world, Entity body) {
        Scope scope = scope(body);
        if (scope == null || scope.contacts == null || !scope.contacts.supportNormal().isPresent()) {
            block.onLanded(world, body);
            return;
        }
        Vec3d normal = scope.contacts.supportNormal().get();
        BodyFrame contact = new BodyFrame(Vec3d.ZERO, Vec3d.ZERO, Quat.IDENTITY).alignedToResultantG(normal.scale(-1));
        setMotion(body, contact.hostDirectionInBody(motion(body)));
        try {
            block.onLanded(world, body);
        } finally {
            setMotion(body, contact.bodyDirectionInHost(motion(body)));
        }
    }

    private static Vec3d motion(Entity body) { return new Vec3d(body.motionX, body.motionY, body.motionZ); }

    private static void setMotion(Entity body, Vec3d motion) {
        body.motionX = motion.x; body.motionY = motion.y; body.motionZ = motion.z;
    }

    public static BlockPos floor(Entity body) {
        // The floor cell the contact response names must be the cell of the surface the body
        // actually rests on. A body leaning under a diagonal resultant points its own -Y sideways
        // off a horizontal floor, and 0.2 down that axis lands in the cell ABOVE the floor's block,
        // so the native onLanded answers with air while the body stands on stone. When a contact
        // resolved a support, step into the floor along THAT support's normal (hostward through the
        // body's frame — a horizontal floor's normal is the host vertical however the body leans);
        // only a body with no support in hand falls back to its own axis, as the native move does.
        Scope scope = scope(body);
        java.util.Optional<Vec3d> support = scope != null && scope.contacts != null
                ? scope.contacts.supportNormal() : java.util.Optional.<Vec3d>empty();
        if (support.isPresent()) {
            BodyFrame frame = WorldBodyFrameTick.atFeet(body);
            Vec3d into = frame == null ? support.get() : frame.bodyDirectionInHost(support.get());
            Vec3d feet = body.getPositionVector();
            return new BlockPos(feet.x - 0.20000000298023224D * into.x,
                    feet.y - 0.20000000298023224D * into.y, feet.z - 0.20000000298023224D * into.z);
        }
        return new BlockPos(WorldBodyFrameTick.floorPointHostBlocks(body, 0.20000000298023224D));
    }
}
