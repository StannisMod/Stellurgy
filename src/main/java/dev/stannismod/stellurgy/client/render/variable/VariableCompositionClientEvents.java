package dev.stannismod.stellurgy.client.render.variable;

import net.minecraft.client.Minecraft;
import net.minecraft.world.World;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.event.world.ChunkEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;

/**
 * Client Forge bus wiring for variable composition runtime: game-thread notice intake and bake
 * ticks, chunk-unload host disposal, world-unload cleanup and texture-stitch cache invalidation.
 * Holds no static fields; all mutable state lives in the client world's runtime part.
 */
@Mod.EventBusSubscriber(value = Side.CLIENT)
public final class VariableCompositionClientEvents {

    private VariableCompositionClientEvents() {
    }

    /** Game-thread entry from PacketCompositionRevision.executeClient. */
    public static void onPacketNotice(World world, long packedPos, long revision, long hash) {
        if (world == null || !world.isRemote) {
            return;
        }
        VariableCompositionWorldPart part = VariableCompositionWorldPart.partOf(world, true);
        part.receiveNotice(packedPos, revision, hash);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != Side.CLIENT) {
            return;
        }
        World world = Minecraft.getMinecraft().world;
        if (world == null || !world.isRemote) {
            return;
        }
        VariableCompositionWorldPart part = VariableCompositionWorldPart.existingPart(world);
        if (part != null) {
            part.tickOnGameThread();
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        World world = event.getWorld();
        if (world == null || !world.isRemote || event.getChunk() == null) {
            return;
        }
        VariableCompositionWorldPart part = VariableCompositionWorldPart.existingPart(world);
        if (part != null) {
            net.minecraft.util.math.ChunkPos cp = event.getChunk().getPos();
            part.disposeChunk(cp.x, cp.z);
        }
    }

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        World world = event.getWorld();
        if (world == null || !world.isRemote) {
            return;
        }
        VariableCompositionWorldPart part = VariableCompositionWorldPart.existingPart(world);
        if (part != null) {
            part.closeAll();
        }
    }

    @SubscribeEvent
    public static void onTextureStitchPost(TextureStitchEvent.Post event) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.world == null || !mc.world.isRemote) {
            return;
        }
        VariableCompositionWorldPart part = VariableCompositionWorldPart.existingPart(mc.world);
        if (part != null) {
            part.reloadCachesKeepingNotices();
        }
    }
}
