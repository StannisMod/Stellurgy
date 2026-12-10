package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.inventory.modules.ModuleSatelliteTerminal;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModuleSatelliteTerminal.class)
public abstract class MixinSatelliteTerminalStatusEvents {
    @Shadow @Final private int[] vals;
    @Shadow @Final private TileSatelliteTerminal tile;

    @Inject(method = "onChangeRecieved", at = @At("RETURN"), require = 1)
    private void stellurgyTest$statusApplied(int relativeIdx, int value, CallbackInfo ci) {
        if (relativeIdx != 3 || tile == null) return;
        TestTrace.instrumentHere("satellite_terminal_status");
        TestTrace.recordHere("satellite_terminal_status", "\"dim\":" + tile.getWorld().provider.getDimension()
                + ",\"x\":" + tile.getPos().getX() + ",\"y\":" + tile.getPos().getY() + ",\"z\":" + tile.getPos().getZ()
                + ",\"window\":" + Minecraft.getMinecraft().player.openContainer.windowId
                + ",\"status\":" + vals[0] + ",\"data\":" + vals[2] + ",\"maxData\":" + vals[3]);
    }
}
