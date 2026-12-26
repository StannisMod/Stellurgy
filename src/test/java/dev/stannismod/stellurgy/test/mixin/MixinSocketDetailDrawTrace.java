package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.socket.PartVisualKey;
import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.SocketRenderContext;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Read-only observation of one socket context pass on a client TESR: how many times the cached chassis
 * display list actually reached GlStateManager.callList, and for each socket whether drawSocketDetail
 * itself reached GlStateManager.callList together with the outcome's resolved model, key and reason.
 * Strings absent in a failed outcome or null key are published as "" so readers see one text shape.
 * Publishes immediately when the per-socket draw signature changes and at most once per world tick
 * otherwise, so steady-state rendering never overflows the client ring.
 */
@Mixin(SocketRenderContext.class)
public abstract class MixinSocketDetailDrawTrace {

    @Unique private boolean stellurgyTest$passOpen;
    @Unique private int stellurgyTest$passX;
    @Unique private int stellurgyTest$passY;
    @Unique private int stellurgyTest$passZ;
    @Unique private int stellurgyTest$chassisCalls;
    @Unique private int stellurgyTest$chassisHandle;
    @Unique private boolean stellurgyTest$detailListCalled;
    @Unique private String stellurgyTest$lastDetailSig;
    @Unique private long stellurgyTest$lastDetailTick;

    @Inject(method = "renderSockets", at = @At("HEAD"), require = 1)
    private void stellurgyTest$beginSocketPass(TileMultiBlock controller, WavefrontObject model, CallbackInfo ci) {
        TestTrace.instrumentHere("socket_detail_draw_trace");
        stellurgyTest$passOpen = false;
        if (controller == null || controller.getPos() == null) {
            return;
        }
        BlockPos pos = controller.getPos();
        stellurgyTest$passX = pos.getX();
        stellurgyTest$passY = pos.getY();
        stellurgyTest$passZ = pos.getZ();
        stellurgyTest$chassisCalls = 0;
        stellurgyTest$chassisHandle = -1;
        stellurgyTest$passOpen = true;
    }

    @Inject(method = "renderSockets", at = @At("RETURN"), require = 1)
    private void stellurgyTest$endSocketPass(TileMultiBlock controller, WavefrontObject model, CallbackInfo ci) {
        stellurgyTest$passOpen = false;
    }

    @Inject(method = "drawCachedChassis", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GlStateManager;callList(I)V"), require = 1)
    private void stellurgyTest$chassisListDrawn(int chassisListId, CallbackInfo ci) {
        if (stellurgyTest$passOpen) {
            stellurgyTest$chassisCalls++;
            stellurgyTest$chassisHandle = chassisListId;
        }
    }

    @Inject(method = "drawSocketDetail", at = @At("HEAD"), require = 1)
    private void stellurgyTest$beginDetail(SocketSpec socket, SocketPartOutcome outcome,
                                          Integer detailHandle, CallbackInfo ci) {
        stellurgyTest$detailListCalled = false;
    }

    @Inject(method = "drawSocketDetail", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GlStateManager;callList(I)V"), require = 1)
    private void stellurgyTest$detailListDrawn(SocketSpec socket, SocketPartOutcome outcome,
                                              Integer detailHandle, CallbackInfo ci) {
        stellurgyTest$detailListCalled = true;
    }

    @Inject(method = "drawSocketDetail", at = @At("RETURN"), require = 1)
    private void stellurgyTest$publishDetail(SocketSpec socket, SocketPartOutcome outcome,
                                            Integer detailHandle, CallbackInfo ci) {
        if (!stellurgyTest$passOpen) {
            return;
        }
        String socketId = socket == null ? "" : socket.getId();
        boolean ok = outcome != null && outcome.isSuccess();
        String reason = outcome == null || outcome.getReasonCode() == null ? "" : outcome.getReasonCode();
        String model = outcome == null || outcome.getModel() == null ? "" : outcome.getModel();
        PartVisualKey key = outcome == null ? null : outcome.getKey();
        String keyId = key == null || key.getRegistryId() == null ? "" : key.getRegistryId();
        String keyVar = key == null || key.getVariant() == null ? "" : key.getVariant();
        boolean drew = stellurgyTest$detailListCalled;
        int listId = drew && detailHandle != null ? detailHandle.intValue() : -1;

        String sig = stellurgyTest$passX + "," + stellurgyTest$passY + "," + stellurgyTest$passZ
                + "|" + socketId + "|" + ok + "|" + reason + "|" + model + "|" + keyId + "|" + keyVar
                + "|" + drew + "|" + stellurgyTest$chassisCalls;
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc == null ? null : mc.world;
        long tick = world == null ? -1L : world.getTotalWorldTime();
        if (sig.equals(stellurgyTest$lastDetailSig) && tick == stellurgyTest$lastDetailTick) {
            return;
        }
        stellurgyTest$lastDetailSig = sig;
        stellurgyTest$lastDetailTick = tick;

        JsonObject j = new JsonObject();
        j.addProperty("x", stellurgyTest$passX);
        j.addProperty("y", stellurgyTest$passY);
        j.addProperty("z", stellurgyTest$passZ);
        j.addProperty("socket", socketId);
        j.addProperty("ok", ok);
        j.addProperty("reason", reason);
        j.addProperty("model", model);
        j.addProperty("tris", outcome == null ? 0 : outcome.getExpectedTriangles());
        j.addProperty("keyId", keyId);
        j.addProperty("keyVar", keyVar);
        j.addProperty("drew", drew);
        j.addProperty("listId", listId);
        j.addProperty("chassisCalls", stellurgyTest$chassisCalls);
        j.addProperty("chassisHandle", stellurgyTest$chassisHandle);
        String json = j.toString();
        TestTrace.recordHere("socket_detail_draw", json.substring(1, json.length() - 1));
    }
}
