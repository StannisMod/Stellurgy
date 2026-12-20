package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.ship.control.Actuator;
import dev.stannismod.stellurgy.ship.control.ActuatorId;
import dev.stannismod.stellurgy.ship.control.ShipFlightModel;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.test.trace.WheelSeedPublicationWindow;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.tile.TileReactionWheel;
import net.minecraft.util.math.BlockPos;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;

/**
 * Reads the flight computer's model publication against its wheels' seeds, at the publication
 * itself: the write of the solved model into the published {@code flightModel} reference inside
 * {@code rebuildFlightModel}, which the seeding stretch must have finished before (INV-SFM-16).
 *
 * <p>The check is the order's observable claim as the physics thread depends on it — <b>every wheel
 * the published model lists has its seed landed</b> — taken at the one instruction that decides it.
 * The write is the method's second on that field (the first is the survey-failed {@code null}), so
 * the injection rides it by ordinal; a production change that moved the publish above the seeding
 * loop, or dropped the seeding, lands the model here with wheels the seeded set does not hold, and
 * the record says so. A wheel is three actuators, one per axis, ids differing by their index, so a
 * one-wheel craft lists three entries at one address and the seeded set holds each axis id. A read
 * and a record, nothing written: an observation.</p>
 */
@Mixin(value = TileAdvancedFlightComputer.class, remap = false)
public abstract class MixinFlightComputerWheelSeedPublication {

    /** The publication point's own name: a FIELD anchor can go stale in silence, and a shared name
     *  would let some other seam on this tile vouch for it. */
    private static final String INSTRUMENT = "server_flight_model_wheel_seed";

    private static final String FLIGHT_MODEL =
            "Ldev/stannismod/stellurgy/tile/TileAdvancedFlightComputer;"
                    + "flightModel:Ldev/stannismod/stellurgy/ship/control/ShipFlightModel;";

    /** The wheels the survey has seeded, keyed by actuator id — the set the seeding stretch fills. */
    @Shadow
    @Final
    private Map<ActuatorId, TileReactionWheel> seededWheels;

    /** The published model, read at the write this mixin rides, so it is the model just published. */
    @Shadow
    private volatile ShipFlightModel flightModel;

    @Inject(method = "rebuildFlightModel", remap = false, require = 1,
            at = @At(value = "FIELD", remap = false, target = FLIGHT_MODEL,
                    opcode = Opcodes.PUTFIELD, ordinal = 1, shift = At.Shift.AFTER))
    private void stellurgyTest$wheelSeedPublication(UUID uuid, long now, CallbackInfo ci) {
        TileAdvancedFlightComputer self = (TileAdvancedFlightComputer) (Object) this;
        if (self.getWorld() == null || self.getWorld().isRemote) {
            return;
        }
        TestTrace.instrument(self.getWorld(), INSTRUMENT);
        // The field this injection rides was just written with the solved model, on this thread; the
        // shadow read returns it. Every momentum-storing actuator the model lists is asked about
        // here, because the step books only wheels of the model it read, and the survey's seeding
        // stretch is what must have put each of them under a seed already.
        ShipFlightModel model = flightModel;
        BlockPos p = self.getPos();
        int listed = 0;
        int seeded = 0;
        StringBuilder wheels = new StringBuilder();
        StringBuilder unseeded = new StringBuilder();
        for (Actuator a : model.design().actuators()) {
            if (a.isSustained()) {
                continue;
            }
            listed++;
            ActuatorId id = a.id();
            if (wheels.length() > 0) {
                wheels.append(';');
            }
            wheels.append(id.x()).append(',').append(id.y()).append(',').append(id.z())
                    .append(',').append(id.index());
            if (seededWheels.containsKey(id)) {
                seeded++;
            } else {
                if (unseeded.length() > 0) {
                    unseeded.append(';');
                }
                unseeded.append(id.x()).append(',').append(id.y()).append(',').append(id.z())
                        .append(',').append(id.index());
            }
        }
        WheelSeedPublicationWindow.published(self.getWorld(), p.getX(), p.getY(), p.getZ(),
                listed, seeded, wheels.toString(), unseeded.toString());
    }
}
