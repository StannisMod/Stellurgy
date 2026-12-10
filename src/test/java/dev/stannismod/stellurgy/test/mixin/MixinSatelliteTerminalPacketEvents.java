package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fml.relauncher.Side;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TileSatelliteTerminal.class)
public abstract class MixinSatelliteTerminalPacketEvents extends TileEntity {
    @Inject(method = "useNetworkData", at = @At("HEAD"), require = 1)
    private void stellurgyTest$requestStarted(EntityPlayer player, Side side, byte id, NBTTagCompound nbt,
                                              CallbackInfo ci) {
        if (side == Side.SERVER && !getWorld().isRemote) {
            stellurgyTest$recordRequest("satellite_terminal_request_started", id);
        }
    }

    @Inject(method = "useNetworkData", at = @At("RETURN"), require = 1)
    private void stellurgyTest$requestCompleted(EntityPlayer player, Side side, byte id, NBTTagCompound nbt,
                                                CallbackInfo ci) {
        if (side != Side.SERVER || getWorld().isRemote) return;
        stellurgyTest$recordRequest("satellite_terminal_request", id);
    }

    private void stellurgyTest$recordRequest(String type, byte id) {
        TileSatelliteTerminal terminal = (TileSatelliteTerminal) (Object) this;
        TestTrace.instrumentHere("satellite_terminal_request");
        TestTrace.recordHere(type, "\"dim\":" + getWorld().provider.getDimension()
                + ",\"x\":" + getPos().getX() + ",\"y\":" + getPos().getY() + ",\"z\":" + getPos().getZ()
                + ",\"worldTick\":" + getWorld().getTotalWorldTime()
                + ",\"packet\":" + id + ",\"energy\":" + terminal.getUniversalEnergyStored()
                + ",\"data\":" + terminal.getDataObject().getData()
                + ",\"powerPerOperation\":" + terminal.getPowerPerOperation());
    }
}
