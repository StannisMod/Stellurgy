package dev.stannismod.stellurgy.integration.vs;

import dev.stannismod.stellurgy.api.StatsRocket;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.joml.Vector3dc;

/**
 * What a body a deck holds feels of the world, with no craft gravity of its own: {@code g_world − a_ship},
 * the world's gravity at the craft less the craft's own linear acceleration (C8 CREW-C5) — the planet's
 * gravity on a craft at rest on it, nothing on one coasting or falling freely, a push toward the stern on one
 * under thrust. A gravity field's share is not in it; it reaches the body through the field resolution.
 *
 * <p>The world's gravity is the vector the physics engine accelerates the craft by
 * ({@link StellurgyWorldGravity}), so a craft falling freely reads exactly zero rather than the difference
 * of two constants.</p>
 */
public final class DeckGravity {

    private DeckGravity() {}

    /**
     * {@code g_world − a_ship} for {@code body}, in g, on the axes of its deck — the frame its update runs in
     * now. The craft's acceleration is left out on a tick it has none ({@link CraftAcceleration#linear}).
     *
     * @throws IllegalStateException when no deck runs {@code body}'s update in its frame now, or its craft
     *                               maps no direction — the deck lets a body go before running it when its
     *                               craft does not map
     */
    public static Vec3d inertialOnDeck(Entity body) {
        if (!DeckFrameTick.inDeckFrame(body)) {
            throw new IllegalStateException("no deck runs this body's update in its frame now: " + body);
        }
        World world = body.world;
        String craft = DeckFrameTick.heldShipId(body);
        Vector3dc gravity = StellurgyWorldGravity.of(world, body.getPositionVector());
        double x = gravity.x() / PhysicsUnits.ENGINE_GRAVITY;
        double y = gravity.y() / PhysicsUnits.ENGINE_GRAVITY;
        double z = gravity.z() / PhysicsUnits.ENGINE_GRAVITY;
        double[] a = CraftAcceleration.of(world).linear(world, craft);
        if (a != null) {
            x -= a[0] / StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED;
            y -= a[1] / StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED;
            z -= a[2] / StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED;
        }
        double[] onDeck = VSIntegration.rotateToShipFrameFor(world, craft, x, y, z);
        if (onDeck == null) {
            throw new IllegalStateException("craft " + craft + " holds a body but maps no direction: " + body);
        }
        return new Vec3d(onDeck[0], onDeck[1], onDeck[2]);
    }
}
