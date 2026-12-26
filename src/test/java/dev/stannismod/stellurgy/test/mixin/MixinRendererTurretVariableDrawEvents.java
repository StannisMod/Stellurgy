package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.RendererTurret;
import dev.stannismod.stellurgy.client.render.variable.VariableCompositionRenderBridge;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.weapon.TileTurret;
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
 * Per-controller recorder of turret TESR draw mode: whether the composed branch drew and how many
 * legacy barrel segments the legacy loop drew in the same pass. Publishes on every signature change
 * and at most once per client world tick per controller so post-bake passes always publish within one
 * tick while steady-state rendering never overflows the bounded client ring.
 */
@Mixin(value = RendererTurret.class, remap = false)
public abstract class MixinRendererTurretVariableDrawEvents {

    private static final String RENDER_METHOD =
            "render(Ldev/stannismod/stellurgy/tile/weapon/TileTurret;DDDFIF)V";

    @Unique private boolean stellurgyTest$composedDrawn;
    @Unique private int stellurgyTest$legacySegments;
    @Unique private Map<String, String> stellurgyTest$drawSignatures;
    @Unique private Map<String, Long> stellurgyTest$drawLastTicks;

    @Inject(method = RENDER_METHOD, at = @At("HEAD"), require = 1)
    private void stellurgyTest$turretPassStart(TileTurret turret, double x, double y, double z,
                                              float partialTicks, int destroyStage, float alpha,
                                              CallbackInfo ci) {
        this.stellurgyTest$composedDrawn = false;
        this.stellurgyTest$legacySegments = 0;
    }

    @Inject(method = RENDER_METHOD,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/BlockRendererDispatcher;"
                            + "renderBlockBrightness(Lnet/minecraft/block/state/IBlockState;F)V"),
            require = 1)
    private void stellurgyTest$turretLegacySegment(TileTurret turret, double x, double y, double z,
                                                  float partialTicks, int destroyStage, float alpha,
                                                  CallbackInfo ci) {
        this.stellurgyTest$legacySegments = this.stellurgyTest$legacySegments + 1;
    }

    @Redirect(method = RENDER_METHOD,
            at = @At(value = "INVOKE",
                    target = "Ldev/stannismod/stellurgy/client/render/variable/"
                            + "VariableCompositionRenderBridge;renderTurret"
                            + "(Ldev/stannismod/stellurgy/tile/weapon/TileTurret;DDD)Z"),
            require = 1)
    private boolean stellurgyTest$forwardTurretCompose(TileTurret turret, double x, double y,
                                                      double z) {
        boolean drawn = VariableCompositionRenderBridge.renderTurret(turret, x, y, z);
        this.stellurgyTest$composedDrawn = drawn;
        return drawn;
    }

    @Inject(method = RENDER_METHOD, at = @At("RETURN"), require = 1)
    private void stellurgyTest$turretPassEnd(TileTurret turret, double x, double y, double z,
                                            float partialTicks, int destroyStage, float alpha,
                                            CallbackInfo ci) {
        World world = turret == null ? null : turret.getWorld();
        if (world == null || !world.isRemote) {
            return;
        }
        TestTrace.instrument(world, "var_vc_turret_draw_trace");
        if (this.stellurgyTest$drawSignatures == null) {
            this.stellurgyTest$drawSignatures = new HashMap<String, String>();
            this.stellurgyTest$drawLastTicks = new HashMap<String, Long>();
        }
        BlockPos pos = turret.getPos();
        String key = world.provider.getDimension() + ":" + pos.toLong();
        String sig = (this.stellurgyTest$composedDrawn ? "1:" : "0:")
                + this.stellurgyTest$legacySegments;
        String prev = this.stellurgyTest$drawSignatures.get(key);
        Long prevTick = this.stellurgyTest$drawLastTicks.get(key);
        long tick = world.getTotalWorldTime();
        if (sig.equals(prev) && prevTick != null && prevTick.longValue() == tick) {
            return;
        }
        if (this.stellurgyTest$drawSignatures.size() >= 128) {
            this.stellurgyTest$drawSignatures.clear();
            this.stellurgyTest$drawLastTicks.clear();
        }
        this.stellurgyTest$drawSignatures.put(key, sig);
        this.stellurgyTest$drawLastTicks.put(key, Long.valueOf(tick));
        TestTrace.record(world, "var_vc_turret_draw", "\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                + ",\"z\":" + pos.getZ() + ",\"composed\":" + this.stellurgyTest$composedDrawn
                + ",\"legacySegments\":" + this.stellurgyTest$legacySegments);
    }
}
