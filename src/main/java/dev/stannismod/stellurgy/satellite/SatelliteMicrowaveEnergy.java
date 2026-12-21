package dev.stannismod.stellurgy.satellite;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.satellite.ReleaseWant;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.api.IUniversalEnergyTransmitter;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nonnull;

public class SatelliteMicrowaveEnergy extends SatelliteBase implements IUniversalEnergyTransmitter {

    byte teir;

    public SatelliteMicrowaveEnergy() {
        super();
    }

    @Override
    public ReleaseWant releaseWant() {
        // The downlink is geometric: what it wants of the orbit is contact windows over the receiver
        // — altitude for the window's length, inclination to reach its latitude. No fixed number:
        // the latitude it must reach is the receiver's, which the release does not know.
        return ReleaseWant.of(ReleaseWant.Optimand.WINDOWS);
    }

    @Override
    public void setProperties(@Nonnull ItemStack satelliteProperties) {
        super.setProperties(satelliteProperties);
    }

    @Override
    public String getInfo(World world) {
        return LibVulpes.proxy.getLocalizedString("msg.itemsatellite.microwavestatus");
    }


    @Override
    public String getName() {
        return LibVulpes.proxy.getLocalizedString("item.satellite.solar");
    }

    @Override
    public boolean performAction(EntityPlayer player, World world, BlockPos pos) {
        return false;
    }


    @Override
    public void setDimensionId(World world) {
        super.setDimensionId(world);
    }

    @Override
    public int getEnergyMTU(EnumFacing side) {
        return transmitEnergy(side, true);
    }

    @Override
    public int transmitEnergy(EnumFacing dir, boolean simulate) {

        bringUpToNow();
        if (!SatelliteLife.functioning(this)) {
            return 0;
        }
        // cap by generation per tick (after upkeep), as the panels give it now
        int genPerTick = (int) Math.max(0L, Math.round(currentPowerPerTick() - SatelliteAccrual.UPKEEP_PER_TICK));

        int maxSend = (int)Math.round(
            StellurgyConfiguration.getCurrentConfig().microwaveRecieverMulitplier * genPerTick
        );

        return battery.extractEnergy(maxSend, simulate);
    }



    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        nbt.setByte("teir", teir);
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        teir = nbt.getByte("teir");
    }
}
