package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.PhysicsStepWindow;
import dev.stannismod.stellurgy.test.trace.SideTrace;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.world.World;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.collision.ContactSolve;
import org.valkyrienskies.mod.common.collision.WorldPhysicsCollider;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

import java.util.List;

/**
 * What one solved step actually held for a ship — the contact counts the support take is computed
 * from, read at the settle, before the take resets anything.
 *
 * <p>The support take answers "what carried this hull" from ONE filter over the solved island:
 * contacts that pushed, lying the way gravity pulls. A hull that stands on its support can still
 * take an EMPTY answer — and the take alone cannot say which of two very different steps produced
 * it: a step whose search or island simply held no contacts for the hull (the support never had a
 * chance to be counted), or a step whose contacts were found, lie under gravity, and merely did
 * not push (the row was idle — the gap larger than one step of gravity closes, or gravity kept off
 * the hull by whatever holds it). The two name different homes for a fix — the search, or the
 * resting regime's counting — so this census records, per settle: how many contacts the ship's own
 * search found ({@code terrain}), how many the island holds for this ship ({@code own}), how many
 * of those lie the way gravity pulls ({@code under}), how many of those pushed
 * ({@code pushedUnder}), and the depth range of the ship's contacts ({@code minD}/{@code maxD},
 * blocks — below zero a gap still open; absent from a step the ship held no contacts in, an absent
 * measurement rather than a measured zero).</p>
 *
 * <ul>
 *   <li>{@code collider_settle} — the HEAD of {@code WorldPhysicsCollider#settle}, which runs once
 *       per step after this ship's island was solved and before the step is forgotten. The counts
 *       are exactly the operands the support take's filter will see; the depths name the resting
 *       band the hull actually stands in.</li>
 * </ul>
 *
 * <p><b>Records flow only while a physics-step window is open on this world</b>, for the same
 * reason as the force and support censuses: the instrument exists for experiments, and an
 * always-on per-step record is the flood shape. The instrument still declares itself on every
 * call, so its presence is checkable either way.</p>
 *
 * <p>SILENT about: contacts of OTHER ships in a shared island (only this ship's are counted, by
 * body identity, both directions); the solve's passes and impulses (the pushed totals only); the
 * client's objects; and anything before this ship's first step in a window.</p>
 *
 * <p>The target is a vendored class the project compiles, with no vanilla names, so nothing here
 * may be SRG-remapped.</p>
 */
@Mixin(value = WorldPhysicsCollider.class, remap = false)
public abstract class MixinColliderSettleEvents {

    private static final String INSTRUMENT = "collider_settle_events";

    @Shadow
    private PhysicsObject parent;

    @Shadow
    private Vector3d gravity;

    @Inject(method = "settle", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$colliderSettle(ContactSolve.Body body, List<ContactSolve.Contact> terrain,
                                              List<ContactSolve.Contact> island, CallbackInfo ci) {
        World world = parent.getWorld();
        if (world == null || world.isRemote) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        if (SideTrace.of(world).windows(PhysicsStepWindow.class).isEmpty()) {
            return;
        }
        int own = 0;
        int under = 0;
        int pushedUnder = 0;
        double minD = Double.NaN;
        double maxD = Double.NaN;
        for (int i = 0; i < island.size(); i++) {
            ContactSolve.Contact c = island.get(i);
            boolean selfSide = c.self() == body;
            if (!(selfSide || c.other() == body)) {
                continue;
            }
            own++;
            double depth = c.depth();
            minD = Double.isNaN(minD) ? depth : Math.min(minD, depth);
            maxD = Double.isNaN(maxD) ? depth : Math.max(maxD, depth);
            boolean liesUnderGravity = selfSide ? c.axis().dot(gravity) > 0.0D : -c.axis().dot(gravity) > 0.0D;
            if (liesUnderGravity) {
                under++;
                if (c.pushed() > 0.0D) {
                    pushedUnder++;
                }
            }
        }
        TestTrace.record(world, "collider_settle", "\"vsShip\":\"" + parent.getShipData().getUuid()
                + "\",\"terrain\":" + terrain.size()
                + ",\"island\":" + island.size()
                + ",\"own\":" + own
                + ",\"under\":" + under
                + ",\"pushedUnder\":" + pushedUnder
                + (own == 0 ? "" : ",\"minD\":" + TestTrace.fmt(minD) + ",\"maxD\":" + TestTrace.fmt(maxD)));
    }
}
