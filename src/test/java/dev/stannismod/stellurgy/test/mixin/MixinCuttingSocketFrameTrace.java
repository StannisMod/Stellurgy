package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererCuttingMachine;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Read-only observation of one cutting TESR render pass: the canRender value at the TESR's own guard and
 * how many times render invoked SocketRenderContext.renderSockets before returning. Both a ready pass
 * and a pass that early-returns on an unready tile publish one positive record (immediately on a
 * signature change, at most once per world tick otherwise), so an unready pass is a positive record
 * rather than silence in another record type.
 */
@Mixin(RendererCuttingMachine.class)
public abstract class MixinCuttingSocketFrameTrace {

    @Unique private boolean stellurgyTest$frameCanRender;
    @Unique private int stellurgyTest$frameContextCalls;
    @Unique private String stellurgyTest$lastFrameSig;
    @Unique private long stellurgyTest$lastFrameTick;

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/libvulpes/tile/multiblock/TileMultiblockMachine;canRender()Z"),
            require = 1)
    private void stellurgyTest$atCanRenderGuard(TileEntity tile, double x, double y, double z,
                                               float partialTicks, int destroyStage, float alpha,
                                               CallbackInfo ci) {
        TestTrace.instrumentHere("cutting_socket_frame_trace");
        stellurgyTest$frameCanRender = ((TileMultiBlock) tile).canRender();
        stellurgyTest$frameContextCalls = 0;
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/client/render/socket/SocketRenderContext;renderSockets(Ldev/stannismod/stellurgy/libvulpes/tile/multiblock/TileMultiBlock;Ldev/stannismod/stellurgy/backwardCompat/WavefrontObject;)V"),
            require = 2)
    private void stellurgyTest$atSocketContextCall(TileEntity tile, double x, double y, double z,
                                                  float partialTicks, int destroyStage, float alpha,
                                                  CallbackInfo ci) {
        stellurgyTest$frameContextCalls++;
    }

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$publishFrame(TileEntity tile, double x, double y, double z,
                                           float partialTicks, int destroyStage, float alpha,
                                           CallbackInfo ci) {
        int posX = tile.getPos().getX();
        int posY = tile.getPos().getY();
        int posZ = tile.getPos().getZ();
        String sig = posX + "," + posY + "," + posZ + "|" + stellurgyTest$frameCanRender
                + "|" + stellurgyTest$frameContextCalls;
        long tick = tile.getWorld() == null ? -1L : tile.getWorld().getTotalWorldTime();
        if (sig.equals(stellurgyTest$lastFrameSig) && tick == stellurgyTest$lastFrameTick) {
            return;
        }
        stellurgyTest$lastFrameSig = sig;
        stellurgyTest$lastFrameTick = tick;

        JsonObject j = new JsonObject();
        j.addProperty("x", posX);
        j.addProperty("y", posY);
        j.addProperty("z", posZ);
        j.addProperty("canRender", stellurgyTest$frameCanRender);
        j.addProperty("contextCalls", stellurgyTest$frameContextCalls);
        String json = j.toString();
        TestTrace.recordHere("cutting_socket_pass", json.substring(1, json.length() - 1));
    }
}
