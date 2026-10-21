package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.util.OrientedBox;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraftforge.event.world.GetCollisionBoxesEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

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
 * <p>Public only because Forge's event bus calls its handler from a class it generates elsewhere.</p>
 */
public final class DeckWorldCollision {

    @SubscribeEvent
    public void onCollisionBoxes(GetCollisionBoxesEvent event) {
        Entity body = event.getEntity();
        if (body == null || !DeckFrameTick.inDeckFrame(body)) {
            return;
        }
        World world = event.getWorld();
        String craft = DeckFrameTick.heldShipId(body);
        AxisAlignedBB query = event.getAabb();
        AxisAlignedBB inWorld = worldBounds(world, craft, query);
        double[] ux = VSIntegration.rotateToShipFrameFor(world, craft, 1, 0, 0);
        double[] uy = VSIntegration.rotateToShipFrameFor(world, craft, 0, 1, 0);
        double[] uz = VSIntegration.rotateToShipFrameFor(world, craft, 0, 0, 1);
        if (inWorld == null || ux == null || uy == null || uz == null) {
            // The deck lets a body go before running it in its frame when the craft does not map, so
            // this is a craft that stopped mapping during the update itself.
            throw new IllegalStateException("craft " + craft + " holds a body but does not map: " + body);
        }
        // Asked with no entity, so this query is not a deck body's and does not come back here.
        List<AxisAlignedBB> blocks = world.getCollisionBoxes(null, inWorld);
        if (blocks.isEmpty()) {
            return;
        }
        double[][] axes = {ux, uy, uz};
        List<AxisAlignedBB> out = event.getCollisionBoxesList();
        for (AxisAlignedBB block : blocks) {
            double[] c = VSIntegration.toShipFrameFor(world, craft, (block.minX + block.maxX) * 0.5,
                    (block.minY + block.maxY) * 0.5, (block.minZ + block.maxZ) * 0.5);
            if (c == null) {
                throw new IllegalStateException("craft " + craft + " maps a direction but not a point: " + body);
            }
            OrientedBox turned = new OrientedBox(c[0], c[1], c[2], axes, new double[]{
                    (block.maxX - block.minX) * 0.5, (block.maxY - block.minY) * 0.5, (block.maxZ - block.minZ) * 0.5});
            if (turned.intersects(query)) {
                out.add(turned);
            }
        }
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
