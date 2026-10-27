package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.util.OrientedBox;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraftforge.event.world.GetCollisionBoxesEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The world's blocks, for a body a deck holds (C30 ENT-2): while its update runs in the deck's frame its
 * collision query is asked at its SUBSPACE position, where the world has only the craft's own blocks, so
 * the world's blocks at its real position are added to the answer — each turned into the deck's frame,
 * an {@link OrientedBox} that vanilla's own move collides with.
 *
 * <p>Only blocks: a world entity's box is not added. The answer keeps vanilla's contract — a box is in it
 * only if it meets the query — so the checks that only ask whether the answer is empty (the sneak edge, a
 * step up) read the turned boxes as they read any other.</p>
 *
 * <p>And no way into them (C30 ENT-10): vanilla's per-axis move cannot keep a body out of a turned box —
 * its step up reads one as already entered — and the craft's own motion carries the world's blocks across
 * the deck's frame while the deck keeps the body still. {@link #afterCarry} and {@link #cutAtWorldContact}
 * put the body where the relative path between it and the world first made contact.</p>
 *
 * <p>Public only because Forge's event bus calls its handler from a class it generates elsewhere.</p>
 */
public final class DeckWorldCollision {

    @SubscribeEvent
    public void onCollisionBoxes(GetCollisionBoxesEvent event) {
        Entity body = event.getEntity();
        if (body == null || !DeckFrameTick.inDeckFrame(body)) {
            return;
        }
        String craft = DeckFrameTick.heldShipId(body);
        AxisAlignedBB query = event.getAabb();
        List<AxisAlignedBB> out = event.getCollisionBoxesList();
        for (OrientedBox turned : turnedWorldBlocks(event.getWorld(), craft, query)) {
            if (turned.intersects(query)) {
                out.add(turned);
            }
        }
    }

    /**
     * ENT-10, a carried block: where {@code body} stands after the world's blocks have pushed it, when the
     * craft's motion since its last update moved it, relative to the world, from deck point {@code from} to
     * {@code to} (where the deck keeps it) — {@code to} itself when nothing met it on the way. The push is
     * along the blocks' path, collided against the craft's own blocks; the body's velocity into the blocks,
     * {@code motion} on the deck's axes, loses its share along that path. Null when the craft's blocks stop
     * the push short and the body is left inside a world block: it is crushed between the two.
     *
     * <p>{@code stood} is the deck's axes of that last update, on the deck's axes now: the way the body's box
     * stood in the world. A turn of the craft rotates the world's blocks against the box, which keeps the
     * deck's axes, so a body left touching a block starts this tick a little inside it; a block it is inside
     * at {@code to} but was not where it stood is one the tick brought into it, and pushes it out the way the
     * block came.</p>
     */
    static double[] afterCarry(Entity body, String craft, double[] from, double[][] stood, double[] to,
                               double[] motion) {
        double[] path = {to[0] - from[0], to[1] - from[1], to[2] - from[2]};
        AxisAlignedBB start = boxAt(body, from);
        AxisAlignedBB end = boxAt(body, to);
        List<OrientedBox> world = turnedWorldBlocks(body.world, craft, start.union(end));
        double t = 1.0;
        for (OrientedBox block : world) {
            t = Math.min(t, block.clip(start, path[0], path[1], path[2]));
        }
        double[] push;
        if (t < 1.0) {
            double back = 1.0 - t + CLEARANCE / length(path);
            push = new double[]{-back * path[0], -back * path[1], -back * path[2]};
        } else {
            OrientedBox entered = enteredByTheTurn(world, from, start, stood, end);
            if (entered == null || length(path) == 0.0) {
                return to;
            }
            double[] u = {-path[0] / length(path), -path[1] / length(path), -path[2] / length(path)};
            double out = leave(entered, end, u);
            push = new double[]{u[0] * out, u[1] * out, u[2] * out};
        }
        // Asked with no entity, so no world block joins the craft's own.
        List<AxisAlignedBB> own = body.world.getCollisionBoxes(null, end.grow(PUSH_REACH + length(push)));
        AxisAlignedBB box = end;
        double[] total = new double[3];
        // The craft's blocks may take a share of the push - the deck the body stands on takes the share into
        // it - and the body then slides the way they leave open, as far as it takes to leave the block.
        for (int pass = 0; pass < PUSH_PASSES; pass++) {
            double[] moved = collide(own, box, push);
            box = box.offset(moved[0], moved[1], moved[2]);
            for (int k = 0; k < 3; k++) {
                total[k] += moved[k];
            }
            OrientedBox inside = null;
            for (OrientedBox block : world) {
                if (block.intersects(box)) {
                    inside = block;
                    break;
                }
            }
            if (inside == null) {
                dropMotionAlong(motion, path);
                return new double[]{to[0] + total[0], to[1] + total[1], to[2] + total[2]};
            }
            double m = length(moved);
            if (m == 0.0) {
                return null;
            }
            double[] u = {moved[0] / m, moved[1] / m, moved[2] / m};
            double out = leave(inside, box, u);
            push = new double[]{u[0] * out, u[1] * out, u[2] * out};
        }
        return null;
    }

    /**
     * How far {@code box} still has to move along unit {@code u} to leave {@code block}, and stand
     * {@link #CLEARANCE} clear of it: the block met from that far side, coming back.
     */
    private static double leave(OrientedBox block, AxisAlignedBB box, double[] u) {
        AxisAlignedBB far = box.offset(u[0] * PUSH_REACH, u[1] * PUSH_REACH, u[2] * PUSH_REACH);
        return PUSH_REACH * (1.0 - block.clip(far, -u[0] * PUSH_REACH, -u[1] * PUSH_REACH, -u[2] * PUSH_REACH))
                + CLEARANCE;
    }

    /**
     * Of {@code world}, a block {@code end} is inside that the body's box as it stood in the world was not, or
     * null when there is none. That box is {@code start} — the box at deck point {@code from} — turned onto the
     * axes {@code stood} about {@code from}, the point the body's position names (its feet), not about its
     * middle: the box stood in the world hung from that point, and a turn that tips the deck's up moves its
     * middle with it (measured 2026-10-26: about 8e-4 for a held player on a hovering craft's roll, four orders
     * past the contact a push leaves).
     */
    private static OrientedBox enteredByTheTurn(List<OrientedBox> world, double[] from, AxisAlignedBB start,
                                                double[][] stood, AxisAlignedBB end) {
        double[] middle = {(start.minX + start.maxX) * 0.5 - from[0], (start.minY + start.maxY) * 0.5 - from[1],
                (start.minZ + start.maxZ) * 0.5 - from[2]};
        double[] c = from.clone();
        for (int i = 0; i < 3; i++) {
            for (int k = 0; k < 3; k++) {
                c[k] += middle[i] * stood[i][k];
            }
        }
        OrientedBox before = new OrientedBox(c[0], c[1], c[2], stood, new double[]{(start.maxX - start.minX) * 0.5,
                (start.maxY - start.minY) * 0.5, (start.maxZ - start.minZ) * 0.5});
        for (OrientedBox block : world) {
            if (block.intersects(end) && !block.overlaps(before)) {
                return block;
            }
        }
        return null;
    }

    /**
     * How far short of a block's face a body is put, in blocks: half of what {@link OrientedBox#CONTACT} reads as
     * touching. A body put exactly ON the face is left inside it by the rounding of its position — at the
     * shipyard's coordinates, about 1.9e7, a position moves in steps of 3.7e-9 — and from then on the block no
     * longer stops it (measured 2026-10-24: a cut to the face left a stand 5.8e-10 inside, and it slid on
     * through). Half the tolerance is fourteen such steps and still reads as touching.
     */
    private static final double CLEARANCE = OrientedBox.CONTACT / 2;

    /** Passes a push takes to slide out of a world block along the craft's blocks before the body counts as crushed. */
    private static final int PUSH_PASSES = 3;

    /**
     * A distance past which a body is clear of any one world block, in blocks: a block is at most 1 across and
     * a body at most about 2, so 4 from inside it in any direction is outside.
     */
    private static final double PUSH_REACH = 4.0;

    /** {@code push} from {@code box}, collided against {@code own} in vanilla's axis order. */
    private static double[] collide(List<AxisAlignedBB> own, AxisAlignedBB box, double[] push) {
        double y = push[1];
        for (AxisAlignedBB block : own) {
            y = block.calculateYOffset(box, y);
        }
        box = box.offset(0.0, y, 0.0);
        double x = push[0];
        for (AxisAlignedBB block : own) {
            x = block.calculateXOffset(box, x);
        }
        box = box.offset(x, 0.0, 0.0);
        double z = push[2];
        for (AxisAlignedBB block : own) {
            z = block.calculateZOffset(box, z);
        }
        return new double[]{x, y, z};
    }

    private static double length(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    /**
     * ENT-10, its own movement: {@code body}'s update in the deck's frame has just moved it from deck point
     * {@code (sx, sy, sz)}; if it ended inside a world block it began outside of, it is put back on the
     * straight line between the two, where it first met that block or any other, a craft's block included,
     * and loses its velocity along that line. Otherwise it is left exactly where its update put it.
     */
    static void cutAtWorldContact(Entity body, String craft, double sx, double sy, double sz) {
        double[] path = {body.posX - sx, body.posY - sy, body.posZ - sz};
        if (path[0] == 0.0 && path[1] == 0.0 && path[2] == 0.0) {
            return;
        }
        AxisAlignedBB end = body.getEntityBoundingBox();
        AxisAlignedBB start = boxAt(body, new double[]{sx, sy, sz});
        List<OrientedBox> world = turnedWorldBlocks(body.world, craft, start.union(end));
        boolean entered = false;
        for (OrientedBox block : world) {
            entered |= block.intersects(end) && !block.intersects(start);
        }
        if (!entered) {
            return;
        }
        double t = 1.0;
        for (OrientedBox block : world) {
            t = Math.min(t, block.clip(start, path[0], path[1], path[2]));
        }
        // The line is not the path the update took, so it may cross a block of the craft that path went round.
        double[][] axes = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (AxisAlignedBB block : body.world.getCollisionBoxes(null, start.union(end))) {
            OrientedBox own = new OrientedBox((block.minX + block.maxX) * 0.5, (block.minY + block.maxY) * 0.5,
                    (block.minZ + block.maxZ) * 0.5, axes, new double[]{(block.maxX - block.minX) * 0.5,
                    (block.maxY - block.minY) * 0.5, (block.maxZ - block.minZ) * 0.5});
            t = Math.min(t, own.clip(start, path[0], path[1], path[2]));
        }
        t = Math.max(0.0, t - CLEARANCE / length(path));
        body.setPosition(sx + t * path[0], sy + t * path[1], sz + t * path[2]);
        double[] motion = {body.motionX, body.motionY, body.motionZ};
        dropMotionAlong(motion, path);
        body.motionX = motion[0];
        body.motionY = motion[1];
        body.motionZ = motion[2];
    }

    /** Remove from {@code motion} its share along {@code path}, when it points along it. */
    private static void dropMotionAlong(double[] motion, double[] path) {
        double length = Math.sqrt(path[0] * path[0] + path[1] * path[1] + path[2] * path[2]);
        double along = (motion[0] * path[0] + motion[1] * path[1] + motion[2] * path[2]) / length;
        if (along > 0.0) {
            for (int k = 0; k < 3; k++) {
                motion[k] -= along * path[k] / length;
            }
        }
    }

    /** {@code body}'s box moved to stand at {@code at}. */
    private static AxisAlignedBB boxAt(Entity body, double[] at) {
        return body.getEntityBoundingBox().offset(at[0] - body.posX, at[1] - body.posY, at[2] - body.posZ);
    }

    /** The world's blocks under {@code region}, a box in {@code craft}'s subspace, each turned into its frame. */
    private static List<OrientedBox> turnedWorldBlocks(World world, String craft, AxisAlignedBB region) {
        AxisAlignedBB inWorld = worldBounds(world, craft, region);
        double[] ux = VSIntegration.rotateToShipFrameFor(world, craft, 1, 0, 0);
        double[] uy = VSIntegration.rotateToShipFrameFor(world, craft, 0, 1, 0);
        double[] uz = VSIntegration.rotateToShipFrameFor(world, craft, 0, 0, 1);
        if (inWorld == null || ux == null || uy == null || uz == null) {
            // The deck lets a body go before running it in its frame when the craft does not map, so
            // this is a craft that stopped mapping during the update itself.
            throw new IllegalStateException("craft " + craft + " holds a body but does not map");
        }
        // Asked with no entity, so this query is not a deck body's and does not come back here.
        List<AxisAlignedBB> blocks = world.getCollisionBoxes(null, inWorld);
        List<OrientedBox> turned = new ArrayList<>(blocks.size());
        double[][] axes = {ux, uy, uz};
        for (AxisAlignedBB block : blocks) {
            double[] c = VSIntegration.toShipFrameFor(world, craft, (block.minX + block.maxX) * 0.5,
                    (block.minY + block.maxY) * 0.5, (block.minZ + block.maxZ) * 0.5);
            if (c == null) {
                throw new IllegalStateException("craft " + craft + " maps a direction but not a point");
            }
            turned.add(new OrientedBox(c[0], c[1], c[2], axes, new double[]{
                    (block.maxX - block.minX) * 0.5, (block.maxY - block.minY) * 0.5, (block.maxZ - block.minZ) * 0.5}));
        }
        return turned;
    }

    /** The world box that holds every corner of {@code query}, a box in {@code craft}'s subspace. */
    private static AxisAlignedBB worldBounds(World world, String craft, AxisAlignedBB query) {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            double[] w = VSIntegration.toWorldFrameFor(world, craft,
                    (i & 1) == 0 ? query.minX : query.maxX,
                    (i & 2) == 0 ? query.minY : query.maxY,
                    (i & 4) == 0 ? query.minZ : query.maxZ);
            if (w == null) {
                return null;
            }
            minX = Math.min(minX, w[0]);
            minY = Math.min(minY, w[1]);
            minZ = Math.min(minZ, w[2]);
            maxX = Math.max(maxX, w[0]);
            maxY = Math.max(maxY, w[1]);
            maxZ = Math.max(maxZ, w[2]);
        }
        return new AxisAlignedBB(minX, minY, minZ, maxX, maxY, maxZ);
    }
}
