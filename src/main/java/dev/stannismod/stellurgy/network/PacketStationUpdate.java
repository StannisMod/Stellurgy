package dev.stannismod.stellurgy.network;

import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.event.PlanetEventHandler;
import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.stations.SpaceStationObject;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.EnumFacing;

import java.io.IOException;
import java.util.logging.Logger;

public class PacketStationUpdate extends BasePacket {
    ISpaceObject spaceObject;
    int stationNumber;
    Type type;

    int destOrbitingBody;
    int fuel;
    double rx, ry, rz, drx, dry, drz;
    float orbitalDistance;
    NBTTagCompound nbt;

    public PacketStationUpdate() {
    }

    public PacketStationUpdate(ISpaceObject dimProperties, Type type) {
        this.spaceObject = dimProperties;
        this.stationNumber = dimProperties.getId();
        this.type = type;
    }

    @Override
    public void write(ByteBuf out) {
        out.writeInt(stationNumber);
        out.writeInt(type.ordinal());

        switch (type) {
            case DEST_ORBIT_UPDATE:
                out.writeInt(spaceObject.getDestOrbitingBody());
                break;
            case ORBIT_UPDATE:
                out.writeInt(spaceObject.getOrbitingPlanetId());
                break;
            case FUEL_UPDATE:
                // Written for every space object, because readClient takes the int for every one; only a
                // station holds fuel, and only a station applies it on arrival.
                out.writeInt(spaceObject instanceof SpaceStationObject ? ((SpaceStationObject) spaceObject).getFuelAmount() : 0);
                break;
            case ROTANGLE_UPDATE:
                out.writeDouble(spaceObject.getRotation(EnumFacing.EAST));
                out.writeDouble(spaceObject.getRotation(EnumFacing.UP));
                out.writeDouble(spaceObject.getRotation(EnumFacing.NORTH));
                out.writeDouble(spaceObject.getDeltaRotation(EnumFacing.EAST));
                out.writeDouble(spaceObject.getDeltaRotation(EnumFacing.UP));
                out.writeDouble(spaceObject.getDeltaRotation(EnumFacing.NORTH));
                break;
            case ALTITUDE_UPDATE:
                out.writeFloat(spaceObject.getOrbitalDistance());
                break;
            case DIM_PROPERTY_UPDATE:
                NBTTagCompound nbt = new NBTTagCompound();
                try {
                    spaceObject.getProperties().writeToNBT(nbt);
                    PacketBuffer packetBuffer = new PacketBuffer(out);
                    packetBuffer.writeCompoundTag(nbt);
                } catch (NullPointerException e) {
                    out.writeBoolean(true);
                    Logger.getLogger("stellurgy").warning("Dimension " + stationNumber + " has thrown an exception trying to write NBT, deleting!");
                    DimensionManager.getInstance().deleteDimension(stationNumber);
                }
                break;
            default:
        }
    }

    @Override
    public void readClient(ByteBuf in) {
        stationNumber = in.readInt();
        type = Type.values()[in.readInt()];


        switch (type) {
            case DEST_ORBIT_UPDATE:
            case ORBIT_UPDATE:
                destOrbitingBody = in.readInt();
                break;
            case FUEL_UPDATE:
                fuel = in.readInt();
                break;
            case ROTANGLE_UPDATE:
                rx = in.readDouble();
                ry = in.readDouble();
                rz = in.readDouble();
                drx = in.readDouble();
                dry = in.readDouble();
                drz = in.readDouble();
                break;
            case SIGNAL_WHITE_BURST:
                break;
            case ALTITUDE_UPDATE:
                orbitalDistance = in.readFloat();
                break;
            case DIM_PROPERTY_UPDATE:
                PacketBuffer packetBuffer = new PacketBuffer(in);
                try {
                    nbt = packetBuffer.readCompoundTag();

                } catch (IOException e) {
                    e.printStackTrace();
                    nbt = null;
                    return;
                }
                break;
        }
    }

    @Override
    public void read(ByteBuf in) {
        //Should never be read on the server!
    }

    @Override
    public void executeClient(EntityPlayer thePlayer) {
        spaceObject = SpaceObjectManager.getSpaceManager().getSpaceStation(stationNumber);
        if (spaceObject == null) return;
        
        switch (type) {
            case DEST_ORBIT_UPDATE:
                spaceObject.setDestOrbitingBody(destOrbitingBody);
                break;
            case ORBIT_UPDATE:
                spaceObject.setOrbitingBody(destOrbitingBody);
                break;
            case FUEL_UPDATE:
                if (spaceObject instanceof SpaceStationObject)
                    ((SpaceStationObject) spaceObject).setFuelAmount(fuel);
                break;
            case ROTANGLE_UPDATE: {
                ((SpaceStationObject) spaceObject).applyRemoteRotationState(
                    rx, ry, rz, drx, dry, drz
                );
                break;
            }
            case SIGNAL_WHITE_BURST:
                PlanetEventHandler.runBurst(thePlayer.world, 20);
                break;
            case ALTITUDE_UPDATE:
                spaceObject.setOrbitalDistance(orbitalDistance);
                break;
            case DIM_PROPERTY_UPDATE:
                if (nbt != null)
                    spaceObject.getProperties().readFromNBT(nbt);
                break;
        }
    }

    @Override
    public void executeServer(EntityPlayerMP player) {
    }

    public enum Type {
        DEST_ORBIT_UPDATE,
        ORBIT_UPDATE,
        SIGNAL_WHITE_BURST,
        FUEL_UPDATE,
        ROTANGLE_UPDATE,
        DIM_PROPERTY_UPDATE,
        ALTITUDE_UPDATE
    }
}
