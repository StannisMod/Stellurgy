package dev.stannismod.stellurgy.test.mixin;

/** Records the production codec's completed bytes, without asking a packet to encode a second time. */
@org.spongepowered.asm.mixin.Mixin(targets = "dev.stannismod.stellurgy.libvulpes.network.PacketHandler$Codec", remap = false)
public abstract class MixinStationBroadcastEncodingEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "encodeInto(Lio/netty/channel/ChannelHandlerContext;Ldev/stannismod/stellurgy/libvulpes/network/BasePacket;Lio/netty/buffer/ByteBuf;)V",
            at = @org.spongepowered.asm.mixin.injection.At("RETURN"), remap = false)
    private void stellurgy$stationEncoded(io.netty.channel.ChannelHandlerContext context,
            dev.stannismod.stellurgy.libvulpes.network.BasePacket packet, io.netty.buffer.ByteBuf data,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        if (!net.minecraftforge.fml.common.FMLCommonHandler.instance().getSide().isServer()) return;
        dev.stannismod.stellurgy.test.trace.TestTrace.instrumentHere("station_packet_encoded");
        if (!(packet instanceof dev.stannismod.stellurgy.network.PacketStationUpdate)) return;
        byte[] bytes = new byte[data.readableBytes()];
        data.getBytes(data.readerIndex(), bytes);
        net.minecraftforge.fml.common.network.FMLOutboundHandler.OutboundTarget target = context.channel()
                .attr(net.minecraftforge.fml.common.network.FMLOutboundHandler.FML_MESSAGETARGET).get();
        dev.stannismod.stellurgy.test.trace.TestTrace.recordHere("station_packet_encoded",
                "\"wire\":\"" + java.util.Base64.getEncoder().encodeToString(bytes)
                        + "\",\"target\":\"" + String.valueOf(target) + "\"");
    }
}
