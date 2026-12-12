package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The terminal's own poll, as the events {@code satellite_auto_started} and {@code satellite_auto_finished}:
 * the terminal's place, the tick, the energy and data it holds at the poll's body, and the power one try
 * costs. The machine framework has already spent the try's power when the body starts, so the started
 * record's energy is AFTER that charge — which is what pins the poll's cost: the pair of records shows the
 * body itself spending nothing beyond its caller's charge.
 */
@Mixin(TileSatelliteTerminal.class)
public abstract class MixinSatelliteTerminalAutoEvents extends TileEntity {
    @Inject(method = "performFunction()V", at = @At("HEAD"), require = 1)
    private void stellurgyTest$pollStarted(CallbackInfo ci) {
        stellurgyTest$recordPoll("satellite_auto_started");
    }

    @Inject(method = "performFunction()V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$pollFinished(CallbackInfo ci) {
        stellurgyTest$recordPoll("satellite_auto_finished");
    }

    private void stellurgyTest$recordPoll(String type) {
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
