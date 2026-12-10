package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.dimension.IDimensionProperties;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.libvulpes.network.BasePacket;
import dev.stannismod.stellurgy.network.PacketDimInfo;
import dev.stannismod.stellurgy.network.PacketSatellite;
import dev.stannismod.stellurgy.network.PacketStationUpdate;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * The wire laws of network-wire and its contract C2 that a packet's own code decides, entered without a
 * channel: CON-C2-04 / INV-NW-06 (a station update's {@code Type} is written as its ordinal), CON-C2-02 (a
 * station fuel update is read as it was written, whatever the space object) and INV-NW-04
 * (an NBT-envelope packet reads its compound at the point in the stream where it wrote it). Each packet is
 * driven through its production {@code write} and {@code readClient}; what crosses is checked against the
 * shape the clause states, computed from inputs the test declares, and observed through the bytes — what a
 * reader decoded is kept in fields the packets do not expose.
 *
 * <p>What it does NOT see: the channel and its codec — the discriminator a class is given is allocated
 * inside {@code PacketHandler#openChannel}, which opens FML's process-wide channel table, so INV-NW-01 /
 * CON-C2-03 are not here, and neither is CON-C2-01 (the dead space-move packet is absent from the
 * declared space, which only the channel reads); the netty and game threads; and {@code executeClient},
 * which reads the client's world. The domain objects inside an envelope are inputs the test builds (a proxy of the API interface,
 * or a subclass whose own NBT is the test's), because the subject is the envelope, not their schema.</p>
 */
public class NetworkWireLawsTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /**
     * CON-C2-04 / INV-NW-06, the writer's half: a {@code PacketStationUpdate} writes its {@code Type} as
     * the type's ordinal, right after the station id — checked at every type against the ordinal the
     * clause names, read off the bytes sent.
     *
     * <p>What it does not see: the reader's half (the ordinal turned back into the same type). What the
     * reader decoded is kept in fields the packet does not expose, and the only code that acts on it,
     * {@code executeClient}, needs a client world; the bytes it consumes cannot tell two types whose bodies
     * have the same length apart.</p>
     */
    @Pins({"CON-C2-04", "INV-NW-06"})
    @RedWitness(member = "PacketStationUpdate#write", at = "out.writeInt(type.ordinal());",
            replacedBy = "out.writeInt(Type.values().length - 1 - type.ordinal());",
            fails = "CON-C2-04: the writer must put the type's ordinal on the wire", on = "2026-10-21")
    @Test
    public void aStationUpdateCarriesItsTypeAsTheOrdinal() {
        ISpaceObject station = spaceObject(7, compoundOf("unused", 0));
        for (PacketStationUpdate.Type type : PacketStationUpdate.Type.values()) {
            ByteBuf wire = Unpooled.buffer();
            new PacketStationUpdate(station, type).write(wire);

            assertEquals("CON-C2-04: the writer must put the type's ordinal on the wire for " + type,
                    type.ordinal(), wire.getInt(4));
        }
    }

    /**
     * CON-C2-02, {@code PacketStationUpdate.FUEL_UPDATE} for a space object that is not a station: the
     * client's read consumes exactly what the server's write produced, so the read neither runs past the
     * end of the packet nor leaves bytes behind. (What it does not see is in {@link #bytesLeftAfterRead}.)
     *
     * <p>What it also does not see: the same update for a {@code SpaceStationObject}. A station cannot be
     * built here — its constructor reads the world clock through the side proxy, which only a running
     * game sets — so the station's fuel crossing the wire is not checked by this method.</p>
     */
    @Pins("CON-C2-02")
    @RedWitness(member = "PacketStationUpdate#write",
            at = "out.writeInt(spaceObject instanceof SpaceStationObject ? ((SpaceStationObject) spaceObject).getFuelAmount() : 0);",
            replacedBy = "if (spaceObject instanceof SpaceStationObject) out.writeInt(((SpaceStationObject) spaceObject).getFuelAmount());",
            fails = "CON-C2-02: a fuel update's read must consume exactly what its write produced",
            on = "2026-10-21")
    @Test
    public void aFuelUpdateIsReadAsItWasWrittenForAnySpaceObject() {
        ISpaceObject notAStation = spaceObject(13, compoundOf("unused", 0));
        ByteBuf wire = Unpooled.buffer();
        new PacketStationUpdate(notAStation, PacketStationUpdate.Type.FUEL_UPDATE).write(wire);

        String verdict = "CON-C2-02: a fuel update's read must consume exactly what its write produced;";
        assertEquals(verdict + " bytes left after the read", 0,
                bytesLeftAfterRead(new PacketStationUpdate(), wire, verdict));
    }

    /**
     * INV-NW-04, {@code PacketStationUpdate.DIM_PROPERTY_UPDATE}: the reader takes the compound at the
     * point of the stream where the writer put it, so the read ends where the write ended — nothing of
     * the stream is left. (What it does not see is in {@link #bytesLeftAfterRead}.)
     */
    @Pins("INV-NW-04")
    @RedWitness(member = "PacketStationUpdate#readClient", at = "nbt = packetBuffer.readCompoundTag();",
            replacedBy = "nbt = new NBTTagCompound(); if (Boolean.FALSE) packetBuffer.readCompoundTag();",
            fails = "INV-NW-04: a station property update must read its compound where it was written",
            on = "2026-10-21")
    @Test
    public void aStationPropertyUpdateReadsItsCompoundWhereItWasWritten() {
        NBTTagCompound properties = compoundOf("stationProperties", 42);
        ByteBuf wire = Unpooled.buffer();
        new PacketStationUpdate(spaceObject(11, properties), PacketStationUpdate.Type.DIM_PROPERTY_UPDATE).write(wire);

        String verdict = "INV-NW-04: a station property update must read its compound where it was written;";
        assertEquals(verdict + " bytes left after the read", 0,
                bytesLeftAfterRead(new PacketStationUpdate(), wire, verdict));
    }

    /**
     * INV-NW-04, {@code PacketSatellite}: the reader takes the compound where the writer put it, so the
     * read ends where the write ended. (What it does not see is in {@link #bytesLeftAfterRead}.)
     */
    @Pins("INV-NW-04")
    @RedWitness(member = "PacketSatellite#readClient", at = "nbt = new PacketBuffer(in).readCompoundTag();",
            replacedBy = "nbt = new NBTTagCompound(); if (Boolean.FALSE) new PacketBuffer(in).readCompoundTag();",
            fails = "INV-NW-04: a satellite packet must read its compound where it was written", on = "2026-10-21")
    @Test
    public void aSatelliteReadsItsCompoundWhereItWasWritten() {
        NBTTagCompound own = compoundOf("satellite", 5);
        ByteBuf wire = Unpooled.buffer();
        new PacketSatellite(new SatelliteWritingItsOwnCompound(own)).write(wire);

        String verdict = "INV-NW-04: a satellite packet must read its compound where it was written;";
        assertEquals(verdict + " bytes left after the read", 0, bytesLeftAfterRead(new PacketSatellite(), wire, verdict));
    }

    /**
     * INV-NW-04, {@code PacketDimInfo}: the compound the dimension's properties write is read at the point
     * where it was written — the fields written after it (the artifact count and the custom icon) are then
     * read from where they were written too, and nothing of the stream is left. (What it does not see is
     * in {@link #bytesLeftAfterRead}.)
     */
    @Pins("INV-NW-04")
    @RedWitness(member = "PacketDimInfo#write",
            at = "out.writeBoolean(false); packetBuffer.writeCompoundTag(nbt);",
            replacedBy = "packetBuffer.writeCompoundTag(nbt); out.writeBoolean(false);",
            fails = "INV-NW-04: a dimension packet must read its compound where it was written", on = "2026-10-21")
    @Test
    public void aDimensionReadsItsCompoundWhereItWasWritten() {
        NBTTagCompound own = compoundOf("dimension", 23);
        DimensionWritingItsOwnCompound dimension = new DimensionWritingItsOwnCompound(23, own);
        dimension.customIcon = "ringed";
        ByteBuf wire = Unpooled.buffer();
        new PacketDimInfo(23, dimension).write(wire);

        String verdict = "INV-NW-04: a dimension packet must read its compound where it was written, then its icon;";
        assertEquals(verdict + " bytes left after the read", 0, bytesLeftAfterRead(new PacketDimInfo(), wire, verdict));
    }

    /**
     * Runs the production reader over what the production writer sent and answers how much of the stream
     * it left. A reader that takes its compound, and what follows it, where the writer put them consumes
     * the stream exactly; one that reads at another point leaves bytes, or runs into the bytes of another
     * field and throws -- which is reported as the verdict failing, not as an error of the test.
     *
     * <p>What it does not see: the compound the reader decoded. It is kept in a field the packet does not
     * expose, and the only code that acts on it, {@code executeClient}, needs a client world; so a reader
     * that consumes the compound at the right point and then loses it is not caught here.</p>
     */
    private static int bytesLeftAfterRead(BasePacket received, ByteBuf wire, String verdict) {
        try {
            received.readClient(wire);
        } catch (RuntimeException misaligned) {
            fail(verdict + " the read threw " + misaligned);
        }
        return wire.readableBytes();
    }

    private static NBTTagCompound compoundOf(String name, int number) {
        NBTTagCompound compound = new NBTTagCompound();
        compound.setString("name", name);
        compound.setInteger("number", number);
        compound.setDouble("fraction", number / 7.0);
        return compound;
    }

    /**
     * A space object answering {@code id} and properties that write {@code properties}; every other query
     * answers its type's zero. An input of the test: the subject is the packet, not the station.
     */
    private static ISpaceObject spaceObject(int id, NBTTagCompound properties) {
        IDimensionProperties dimension = (IDimensionProperties) Proxy.newProxyInstance(
                NetworkWireLawsTest.class.getClassLoader(), new Class<?>[]{IDimensionProperties.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("writeToNBT")) {
                        ((NBTTagCompound) args[0]).merge(properties);
                        return null;
                    }
                    return zeroOf(method.getReturnType());
                });
        return (ISpaceObject) Proxy.newProxyInstance(
                NetworkWireLawsTest.class.getClassLoader(), new Class<?>[]{ISpaceObject.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getId")) {
                        return id;
                    }
                    if (method.getName().equals("getProperties")) {
                        return dimension;
                    }
                    return zeroOf(method.getReturnType());
                });
    }

    private static Object zeroOf(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == double.class) {
            return 0d;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == char.class) {
            return (char) 0;
        }
        return null;
    }

    /** A satellite whose NBT is the test's compound: the envelope is the subject, not the satellite schema. */
    private static final class SatelliteWritingItsOwnCompound extends SatelliteBase {
        private final NBTTagCompound own;

        SatelliteWritingItsOwnCompound(NBTTagCompound own) {
            this.own = own;
        }

        @Override
        public void writeToNBT(NBTTagCompound nbt) {
            nbt.merge(own);
        }

        @Override
        public String getInfo(World world) {
            return "";
        }

        @Override
        public String getName() {
            return "";
        }

        @Override
        public boolean performAction(EntityPlayer player, World world, BlockPos pos) {
            return false;
        }

        @Override
        public double failureChance() {
            return 0;
        }
    }

    /** Dimension properties whose NBT is the test's compound: the envelope is the subject, not the planet schema. */
    private static final class DimensionWritingItsOwnCompound extends DimensionProperties {
        private final NBTTagCompound own;

        DimensionWritingItsOwnCompound(int id, NBTTagCompound own) {
            super(id);
            this.own = own;
        }

        @Override
        public void writeToNBT(NBTTagCompound nbt) {
            nbt.merge(own);
        }
    }
}
