package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TileSatelliteTerminal.class)
public abstract class MixinSatelliteTerminalAutoEvents extends TileEntity {
    @Inject(method = "maybeAutoDownloadFromSatellite(Z)V", at = @At("HEAD"), require = 1)
    private void stellurgyTest$refillStarted(boolean force, CallbackInfo ci) {
        if (force) stellurgyTest$recordRefill("satellite_auto_forced_started");
    }

    @Inject(method = "maybeAutoDownloadFromSatellite(Z)V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$refillFinished(boolean force, CallbackInfo ci) {
        if (force) stellurgyTest$recordRefill("satellite_auto_forced_finished");
    }

    private void stellurgyTest$recordRefill(String type) {
        if (getWorld() == null || getWorld().isRemote) return;
        TileSatelliteTerminal terminal = (TileSatelliteTerminal) (Object) this;
        TestTrace.instrumentHere("satellite_auto_download");
        TestTrace.recordHere(type, "\"dim\":" + getWorld().provider.getDimension()
                + ",\"x\":" + getPos().getX() + ",\"y\":" + getPos().getY() + ",\"z\":" + getPos().getZ()
                + ",\"worldTick\":" + getWorld().getTotalWorldTime()
                + ",\"energy\":" + terminal.getUniversalEnergyStored()
                + ",\"data\":" + terminal.getDataObject().getData()
                + ",\"powerPerOperation\":" + terminal.getPowerPerOperation());
    }
}
