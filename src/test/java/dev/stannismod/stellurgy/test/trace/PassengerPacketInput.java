package dev.stannismod.stellurgy.test.trace;

/** Controlled passenger metadata decoded by the actual packet codec, with no deck handoff. */
public final class PassengerPacketInput {
    private PassengerPacketInput() {}

    public static net.minecraft.network.play.server.SPacketSetPassengers withoutDeckHandoff(int vehicle, int[] passengers) {
        net.minecraft.network.PacketBuffer input = new net.minecraft.network.PacketBuffer(io.netty.buffer.Unpooled.buffer());
        try {
            input.writeVarInt(vehicle);
            input.writeVarIntArray(passengers);
            input.writeBoolean(false);
            net.minecraft.network.play.server.SPacketSetPassengers packet = new net.minecraft.network.play.server.SPacketSetPassengers();
            packet.readPacketData(input);
            return packet;
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("cannot decode controlled passenger input", failure);
        } finally {
            input.release();
        }
    }
}
