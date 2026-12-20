package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.ship.control.FlightCommand;
import dev.stannismod.stellurgy.test.trace.MidStepPublicationWindow;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import net.minecraft.util.math.BlockPos;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.physics.PhysicsCalculations;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;

/**
 * Stages ONE mid-step publication of a hover command on a flight computer, in the stretch where
 * INV-SFM-15's read-once half is decided: between the controller's capture of its command at the
 * top of {@code onPhysicsTick} and its first use of that command.
 *
 * <p>The entry sample and the staged step are paired by {@link MidStepPublicationWindow}, which the
 * verdict record comes from; this mixin is only the seam. The staging point is the controller's own
 * supporting-contacts read — the one call the method makes between the capture and the velocity
 * read, taken every step — so the staged publication lands after the capture and before any use,
 * exactly where a game-thread publication would have to land to split a step that re-read its
 * reference. The publication itself is written over the computer's own {@code flightCommand}
 * reference, the field the game thread publishes through.</p>
 *
 * <p>BEHAVIOUR, not observation: this mixin changes what the game does, on purpose — the staged
 * publication is the dose — and is declared for mechanics children only.</p>
 */
@Mixin(value = TileAdvancedFlightComputer.class, remap = false)
public abstract class MixinFlightComputerMidStepPublication {

    /** The staging point's own name: an INVOKE anchor can go stale in silence, and a shared name
     *  would let the entry injection — which cannot miss — vouch for it. */
    private static final String INSTRUMENT = "server_flight_controller_mid_step_stage";

    /**
     * The controller's supporting-contacts read: after the command capture at the method's top,
     * before the first use of the captured command, taken on every step. The one call of it in the
     * method, confirmed by reading it.
     */
    private static final String TAKE_SUPPORTING_CONTACTS =
            "Lorg/valkyrienskies/mod/common/collision/WorldPhysicsCollider;"
                    + "takeSupportingContacts()Lorg/valkyrienskies/mod/common/collision/WorldPhysicsCollider$Support;";

    @Inject(method = "onPhysicsTick", remap = false, require = 1, at = @At("HEAD"))
    private void stellurgyTest$midStepPublicationEntry(PhysicsObject physo, PhysicsCalculations calc,
                                                       double dt, CallbackInfo ci) {
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        if (self.getWorld() == null || self.getWorld().isRemote) {
            return;
        }
        BlockPos p = self.getPos();
        Vector3d v = calc.getLinearVelocity();
        MidStepPublicationWindow.enter(self.getWorld(), p.getX(), p.getY(), p.getZ(), dt, v.x, v.y, v.z);
    }

    @Inject(method = "onPhysicsTick", remap = false, require = 1,
            at = @At(value = "INVOKE", remap = false, target = TAKE_SUPPORTING_CONTACTS))
    private void stellurgyTest$stageMidStepPublication(PhysicsObject physo, PhysicsCalculations calc,
                                                       double dt, CallbackInfo ci) {
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        if (self.getWorld() == null || self.getWorld().isRemote) {
            return;
        }
        TestTrace.instrument(self.getWorld(), INSTRUMENT);
        BlockPos p = self.getPos();
        // What stands at this point is what the controller captured at the top of the step: nothing
        // has written the references in between but the game thread's own republisher, whose command
        // is content-equal to the captured one. Read here only to carry the record its control —
        // whether the step had a command to fly at all — never to decide the staging.
        FlightCommand standing = self.probeCommand != null ? self.probeCommand : self.flightCommand;
        FlightCommand staged = MidStepPublicationWindow.stage(self.getWorld(), p.getX(), p.getY(), p.getZ(),
                standing == null || standing.asksNothing());
        if (staged != null) {
            // The publication itself: over the computer's own reference, as the game thread writes it.
            self.flightCommand = staged;
        }
    }
}
