package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.AttitudePaceWindow;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.valkyrienskies.mod.common.EventsCommon;

/**
 * Feeds {@link AttitudePaceWindow} once per game tick of a server world: at the END phase of the
 * world tick event, the same boundary the per-tick ship transform send is driven from, so the tick
 * sample and the pose the game thread publishes there describe one instant.
 *
 * <p>The handler is static because the target is; the START phase and any client-side firing are
 * left to the target's own handling. Server thread only; test source set.</p>
 */
@Mixin(value = EventsCommon.class, remap = false)
public abstract class MixinEventsCommonAttitudePace {

    @Inject(method = "onWorldTickEvent", at = @At("HEAD"), remap = false, require = 1)
    private static void stellurgyTest$attitudePaceTick(TickEvent.WorldTickEvent event, CallbackInfo ci) {
        if (event.phase != TickEvent.Phase.END || event.side != Side.SERVER) {
            return;
        }
        AttitudePaceWindow.worldTick(event.world);
    }
}
