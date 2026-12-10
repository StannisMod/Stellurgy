package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.space.SpaceSubsystem;
import dev.stannismod.stellurgy.space.SpaceSubsystemEvents;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server's discovery phase completed; emission depends on loaded input cells, never on a lair result. */
@Mixin(value = SpaceSubsystemEvents.class, remap = false)
public abstract class MixinCraftLairTickEvents {
    @Inject(method = "onServerTick", at = @At("RETURN"))
    private void stellurgyTest$lairPhase(TickEvent.ServerTickEvent event, CallbackInfo ci) {
        TestTrace.instrumentHere("craft_lair_tick_events");
        if (event.phase != TickEvent.Phase.END) return;
        SpaceSubsystem space = Stellurgy.spaceSubsystem();
        if (space == null || space.manager.loadedCellCount() == 0) return;
        TestTrace.recordServer("craft_lair_tick", "\"clock\":" + SpaceSubsystem.spaceClock()
                + ",\"loadedCells\":" + space.manager.loadedCellCount());
    }
}
