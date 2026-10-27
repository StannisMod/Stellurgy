package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.network.datasync.DataParameter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code rocket_launch_called} — {@code EntityRocket#launch} was ENTERED, whoever called it and
 * whatever it then decided.
 *
 * <p>Taken at the HEAD of the method, before its own re-guard ({@code if (isInFlight()) return}) and
 * before any refusal, so a call the method then turns away is recorded as well: the record counts
 * CALLS, which is what the countdown's "fires once" is a statement about. {@code e} is the rocket,
 * {@code counter} the launch countdown's value as the method is entered (the data-watcher entry the
 * countdown reads), {@code inFlight} the rocket's flag at entry, {@code remote} the world's side — the
 * method returns at once on a client, and that call is recorded too.</p>
 *
 * <p>SILENT about what the call decided (the launch event, an error, the flight flag — other records
 * say those) and about a subclass that overrides {@code launch} without calling it.</p>
 */
@Mixin(EntityRocket.class)
public abstract class MixinEntityRocketLaunchCalls {

    private static final String INSTRUMENT = "rocket_launch_calls";

    /** The countdown's data-watcher entry, read (never written) at the method's entry. */
    @Shadow
    @Final
    private static DataParameter<Integer> LAUNCH_COUNTER;

    @Inject(method = "launch", at = @At("HEAD"), require = 1)
    private void stellurgyTest$launchEntered(CallbackInfo ci) {
        EntityRocket self = (EntityRocket) (Object) this;
        TestTrace.instrument(self, INSTRUMENT);
        if (self.world == null) {
            return;
        }
        // NO-READER-YET: RocketLaunchDepthTest#theCountdownCallsLaunchOnceAtZero reads it; that test is
        // written in the edit straight after this file.
        TestTrace.record(self, "rocket_launch_called", "\"e\":" + self.getEntityId()
                + ",\"counter\":" + self.getDataManager().get(LAUNCH_COUNTER)
                + ",\"inFlight\":" + self.isInFlight()
                + ",\"remote\":" + self.world.isRemote);
    }
}
