package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The clock argument selected while the real server's players are fully asleep, before the writer consumes it. */
@Mixin(World.class)
public abstract class MixinSleepClockWriteEvents {
    @Inject(method = "setWorldTime", at = @At("HEAD"), require = 1)
    private void stellurgyTest$sleepClockWritten(long time, CallbackInfo ci) {
        World world = (World) (Object) this;
        if (world instanceof WorldServer && ((WorldServer) world).areAllPlayersAsleep()) {
            TestTrace.instrumentHere("sleep_clock_write_events");
            TestTrace.recordServer("sleep_clock_written", "\"dim\":" + world.provider.getDimension() + ",\"time\":" + time);
        }
    }
}
