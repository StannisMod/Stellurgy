package dev.stannismod.stellurgy.gravity;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.Map;

/**
 * The field sum a world's sources make at a point or at a body, each source read in the frame it stands
 * in (system doc gravity-field, MECH-GRV-03/04).
 */
public final class GravityResolution {

    private GravityResolution() {}

    /**
     * The field sum at {@code worldPoint}, in g, on world axes. A source on a craft is read at the point's
     * image in the craft's subspace and its contribution turned back onto world axes.
     *
     * <p>A source whose craft cannot say where the point is — its block in a subspace no craft claims yet,
     * or a craft whose pose is not loaded — contributes nothing: nothing aboard a craft acts until the
     * craft is named and placed ({@link VSIntegration#isOnUnnamedShip}), and its tiles do tick in that
     * window.</p>
     */
    public static Vec3d fieldAt(World world, Vec3d worldPoint) {
        GravitySources sources = GravitySources.of(world);
        if (sources.isEmpty()) {
            return Vec3d.ZERO;
        }
        double x = 0, y = 0, z = 0;
        for (Map.Entry<BlockPos, GravitySource> entry : sources.entries()) {
            BlockPos emitter = entry.getKey();
            GravitySource source = entry.getValue();
            if (!VSIntegration.isBlockInShipyard(emitter)) {
                Vec3d c = source.contribution(worldPoint);
                x += c.x;
                y += c.y;
                z += c.z;
                continue;
            }
            String craft = VSIntegration.registeredShipIdManagingBlock(world, emitter);
            double[] local = craft == null ? null
                    : VSIntegration.toShipFrameFor(world, craft, worldPoint.x, worldPoint.y, worldPoint.z);
            if (local == null) {
                continue;
            }
            Vec3d c = source.contribution(new Vec3d(local[0], local[1], local[2]));
            if (c.equals(Vec3d.ZERO)) {
                continue;
            }
            double[] out = VSIntegration.rotateToWorldFrameFor(world, craft, c.x, c.y, c.z);
            if (out == null) {
                throw new IllegalStateException("craft " + craft + " maps a point but not a direction");
            }
            x += out[0];
            y += out[1];
            z += out[2];
        }
        return new Vec3d(x, y, z);
    }

    /**
     * Whether a field standing on craft {@code craft} acts at {@code subspacePoint}, a point of that craft's
     * subspace: some source whose emitter the craft manages covers it at all, whatever its magnitude. A
     * source in the world, or on another craft, is not this craft's field however it covers the point.
     */
    public static boolean craftFieldCovers(World world, String craft, Vec3d subspacePoint) {
        for (Map.Entry<BlockPos, GravitySource> entry : GravitySources.of(world).entries()) {
            BlockPos emitter = entry.getKey();
            if (VSIntegration.isBlockInShipyard(emitter)
                    && craft.equals(VSIntegration.registeredShipIdManagingBlock(world, emitter))
                    && entry.getValue().coverage(subspacePoint) > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * The field sum at the middle of {@code body}'s box, in g, on the axes of the frame its update runs in
     * NOW: its deck's while a deck runs it there ({@link DeckFrameTick#inDeckFrame}), the world's
     * otherwise. Applied as a velocity along those same axes, it is the field's whole effect on the body.
     */
    public static Vec3d fieldOnBody(Entity body) {
        World world = body.world;
        if (GravitySources.of(world).isEmpty()) {
            return Vec3d.ZERO;
        }
        double midY = body.posY + body.height / 2.0;
        if (!DeckFrameTick.inDeckFrame(body)) {
            return fieldAt(world, new Vec3d(body.posX, midY, body.posZ));
        }
        // In the deck frame the body's position is a subspace point of the craft that holds it, which maps
        // to the world for as long as that update runs: the deck lets the body go before running it when
        // the craft does not map.
        String craft = DeckFrameTick.heldShipId(body);
        double[] w = VSIntegration.toWorldFrameFor(world, craft, body.posX, midY, body.posZ);
        if (w == null) {
            throw new IllegalStateException("a body in the deck frame of craft " + craft
                    + " whose pose does not map: " + body);
        }
        Vec3d field = fieldAt(world, new Vec3d(w[0], w[1], w[2]));
        if (field.equals(Vec3d.ZERO)) {
            return Vec3d.ZERO;
        }
        double[] onDeck = VSIntegration.rotateToShipFrameFor(world, craft, field.x, field.y, field.z);
        if (onDeck == null) {
            throw new IllegalStateException("craft " + craft + " maps a point but not a direction: " + body);
        }
        return new Vec3d(onDeck[0], onDeck[1], onDeck[2]);
    }
}
