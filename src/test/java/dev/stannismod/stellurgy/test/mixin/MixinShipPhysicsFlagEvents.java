package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.ships.ShipData;

import java.util.UUID;

/**
 * The physics flag of a ship CHANGING — who moved a parked craft is a question about this one
 * boolean, and until this instrument nothing recorded its writes at all.
 *
 * <p>A rigid teleport leaves its ship PARKED ({@code setPhysicsEnabled(false)}, the write in
 * {@code VSBridge#teleportShip}); a craft that then moves has had that flag lifted by somebody —
 * a flight computer tile activating its hull, a load path, VS's own solver, or a data
 * replacement copying the flag across. Each of those is a different caller of the same setter,
 * so the record carries the caller's own frames, read from the stack at the moment of the
 * write: the census answers "who" without guessing from the movers' neighbourhood.</p>
 *
 * <ul>
 *   <li>{@code ship_physics_flag} — the HEAD of {@code ShipData#setPhysicsEnabled}, recorded only
 *       when the value actually changes. Payload: {@code vsShip} (the physics uuid), {@code from}
 *       and {@code to} (the transition), {@code caller} (up to three {@code Class#method} frames
 *       of whoever made the write, innermost first).</li>
 * </ul>
 *
 * <p>A same-value write is NOT recorded: it moves nothing, and the load paths re-assert
 * {@code true} over whole registries, so recording those would bury the transitions the census
 * exists for under re-assertions. The instrument itself is still declared on every call, so an
 * absent record with the instrument present means no transition ran, not that the observer
 * never did.</p>
 *
 * <p>SILENT about: the state the ship carries when the flag rises (see
 * {@code MixinShipPhysicsResumeEvents} for that); writes the flag's own holder makes through
 * some path that never calls the setter (none is known — every site above routes here); and the
 * client's own flag writes, which land in the client's log honestly rather than being
 * mislabelled server records.</p>
 *
 * <p>The target is a vendored class the project compiles, with no vanilla names, so nothing here
 * may be SRG-remapped.</p>
 */
@Mixin(value = ShipData.class, remap = false)
public abstract class MixinShipPhysicsFlagEvents {

    private static final String INSTRUMENT = "ship_physics_flag_events";

    /** How many caller frames a record carries — enough to name a tile, a bridge or a loader. */
    private static final int CALLER_FRAMES = 3;

    @Shadow
    private boolean physicsEnabled;

    @Shadow
    public abstract UUID getUuid();

    @Inject(method = "setPhysicsEnabled", at = @At("HEAD"), remap = false, require = 1)
    private void stellurgyTest$flagSet(boolean physicsEnabled, CallbackInfo ci) {
        TestTrace.instrumentHere(INSTRUMENT);
        boolean from = this.physicsEnabled;
        if (from == physicsEnabled) {
            return;
        }
        TestTrace.recordHere("ship_physics_flag", "\"vsShip\":\"" + getUuid()
                + "\",\"from\":" + from + ",\"to\":" + physicsEnabled
                + ",\"caller\":\"" + caller() + "\"");
    }

    /** The innermost frames that are neither the setter nor this instrument, innermost first. */
    private static String caller() {
        StringBuilder out = new StringBuilder();
        int taken = 0;
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String cls = frame.getClassName();
            if (cls.equals(ShipData.class.getName())
                    || cls.equals(MixinShipPhysicsFlagEvents.class.getName())) {
                continue;
            }
            if (taken > 0) {
                out.append(';');
            }
            out.append(cls.substring(cls.lastIndexOf('.') + 1)).append('#').append(frame.getMethodName());
            if (++taken == CALLER_FRAMES) {
                break;
            }
        }
        return out.toString();
    }
}
