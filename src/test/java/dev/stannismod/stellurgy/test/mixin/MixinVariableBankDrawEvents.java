package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.RendererHyperdriveComposition;
import dev.stannismod.stellurgy.client.render.RendererJumpCapacitorComposition;
import dev.stannismod.stellurgy.client.render.variable.VariableCompositionRenderBridge;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-controller recorder for the bank composition TESRs: whether the composed bank branch drew on
 * that pass. Publishes on every signature change and at most once per client world tick per
 * controller so post-bake passes always publish within one tick and steady-state passes never flood
 * the bounded client log ring.
 */
@Mixin(value = {RendererHyperdriveComposition.class, RendererJumpCapacitorComposition.class},
        remap = false)
public abstract class MixinVariableBankDrawEvents {

    private static final String RENDER_METHOD =
            "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V";

    @Unique private boolean stellurgyTest$bankDrawn;
    @Unique private Map<String, String> stellurgyTest$bankSignatures;
    @Unique private Map<String, Long> stellurgyTest$bankLastTicks;

    @Inject(method = RENDER_METHOD, at = @At("HEAD"), require = 1)
    private void stellurgyTest$bankPassStart(TileEntity tile, double x, double y, double z,
                                            float partialTicks, int destroyStage, float alpha,
                                            CallbackInfo ci) {
        this.stellurgyTest$bankDrawn = false;
    }

    @Redirect(method = RENDER_METHOD,
            at = @At(value = "INVOKE",
                    target = "Ldev/stannismod/stellurgy/client/render/variable/"
                            + "VariableCompositionRenderBridge;renderBank"
                            + "(Lnet/minecraft/tileentity/TileEntity;DDD)Z"),
            require = 1)
    private boolean stellurgyTest$forwardRenderBank(TileEntity tile, double x, double y, double z) {
        boolean drawn = VariableCompositionRenderBridge.renderBank(tile, x, y, z);
        this.stellurgyTest$bankDrawn = drawn;
        return drawn;
    }

    @Inject(method = RENDER_METHOD, at = @At("RETURN"), require = 1)
    private void stellurgyTest$bankPassEnd(TileEntity tile, double x, double y, double z,
                                          float partialTicks, int destroyStage, float alpha,
                                          CallbackInfo ci) {
        World world = tile == null ? null : tile.getWorld();
        if (world == null || !world.isRemote) {
            return;
        }
        TestTrace.instrument(world, "var_vc_bank_draw_trace");
        if (this.stellurgyTest$bankSignatures == null) {
            this.stellurgyTest$bankSignatures = new HashMap<String, String>();
            this.stellurgyTest$bankLastTicks = new HashMap<String, Long>();
        }
        BlockPos pos = tile.getPos();
        String key = world.provider.getDimension() + ":" + pos.toLong();
        String sig = this.stellurgyTest$bankDrawn ? "1" : "0";
        String prev = this.stellurgyTest$bankSignatures.get(key);
        Long prevTick = this.stellurgyTest$bankLastTicks.get(key);
        long tick = world.getTotalWorldTime();
        if (sig.equals(prev) && prevTick != null && prevTick.longValue() == tick) {
            return;
        }
        if (this.stellurgyTest$bankSignatures.size() >= 128) {
            this.stellurgyTest$bankSignatures.clear();
            this.stellurgyTest$bankLastTicks.clear();
        }
        this.stellurgyTest$bankSignatures.put(key, sig);
        this.stellurgyTest$bankLastTicks.put(key, Long.valueOf(tick));
        TestTrace.record(world, "var_vc_bank_draw", "\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                + ",\"z\":" + pos.getZ() + ",\"drawn\":" + this.stellurgyTest$bankDrawn);
    }
}
