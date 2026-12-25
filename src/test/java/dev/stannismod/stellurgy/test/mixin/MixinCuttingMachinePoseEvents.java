package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererCuttingMachine;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import dev.stannismod.stellurgy.test.trace.MetalworkingPoseArming;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.tileentity.TileEntity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Readiness records and armed work-progress poses around the real cutting machine TESR; draws run unchanged. */
@Mixin(RendererCuttingMachine.class)
public abstract class MixinCuttingMachinePoseEvents {

    @Unique private MetalworkingPoseArming stellurgyTest$activePose;
    /**
     * Each position this renderer has published readiness for, and the world tick it did so in. Publishing
     * once per tile per world tick (rather than only when the readiness string changes) means a link mark
     * taken in a quiescent world is answered by the next render of its tile even when the machine formed
     * before the mark, while a render loop still cannot flood the trace ring.
     */
    @Unique private final java.util.Map<Long, Long> stellurgyTest$readyTickByPos =
            new java.util.HashMap<Long, Long>();

    @Inject(method = "render", at = @At("HEAD"), require = 1)
    private void stellurgyTest$cuttingStarted(TileEntity tile, double x, double y, double z, float partial,
            int damage, float alpha, CallbackInfo ci) {
        TestTrace.instrumentHere("cutting_pose_events");
        TileMultiblockMachine machine = (TileMultiblockMachine) tile;
        long posKey = tile.getPos().toLong();
        long tick = tile.getWorld().getTotalWorldTime();
        Long lastTick = stellurgyTest$readyTickByPos.get(posKey);
        if (lastTick == null || lastTick.longValue() != tick) {
            stellurgyTest$readyTickByPos.put(posKey, tick);
            TestTrace.recordHere("cutting_render_ready", "\"x\":" + tile.getPos().getX()
                    + ",\"y\":" + tile.getPos().getY()
                    + ",\"z\":" + tile.getPos().getZ()
                    + ",\"canRender\":" + machine.canRender() + ",\"complete\":" + machine.isComplete());
        }
        WavefrontObject model = ((CuttingModelAccessor) this).stellurgyTest$model();
        stellurgyTest$activePose = MetalworkingPoseArming.take(
                machine, model, MetalworkingPoseArming.KIND_CUTTING);
    }

    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V"),
            require = 1)
    private void stellurgyTest$cuttingRotation(float degrees, float x, float y, float z) {
        if (stellurgyTest$activePose != null) {
            stellurgyTest$activePose.rotation(degrees, x, y, z);
        }
        GL11.glRotatef(degrees, x, y, z);
    }

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$cuttingFinished(TileEntity tile, double x, double y, double z, float partial,
            int damage, float alpha, CallbackInfo ci) {
        if (stellurgyTest$activePose != null) {
            stellurgyTest$activePose.finish((TileMultiblockMachine) tile);
            stellurgyTest$activePose = null;
        }
    }
}
