package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.multiblocks.RendererLathe;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import dev.stannismod.stellurgy.test.trace.LathePoseArming;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.tileentity.TileEntity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Mechanics-only arming at the real render boundary; draw calls are executed unchanged. */
@Mixin(RendererLathe.class)
public abstract class MixinLathePoseEvents {
    @Unique private LathePoseArming stellurgyTest$activePose;
    @Unique private String stellurgyTest$lastReady;

    @Inject(method = "render", at = @At("HEAD"), require = 1)
    private void stellurgyTest$latheStarted(TileEntity tile, double x, double y, double z, float partial, int damage,
            float alpha, CallbackInfo ci) {
        TileMultiblockMachine machine = (TileMultiblockMachine) tile;
        TestTrace.instrumentHere("lathe_pose_events");
        String ready = tile.getWorld().provider.getDimension() + ":" + tile.getPos() + ":" + machine.canRender() + ":" + machine.isComplete();
        if (!ready.equals(stellurgyTest$lastReady)) {
            stellurgyTest$lastReady = ready;
            TestTrace.recordHere("lathe_render_ready", "\"dim\":" + tile.getWorld().provider.getDimension()
                    + ",\"x\":" + tile.getPos().getX() + ",\"y\":" + tile.getPos().getY() + ",\"z\":" + tile.getPos().getZ()
                    + ",\"canRender\":" + machine.canRender() + ",\"complete\":" + machine.isComplete());
        }
        stellurgyTest$activePose = LathePoseArming.take(machine);
    }

    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V"), require = 1)
    private void stellurgyTest$toolTranslation(float x, float y, float z) {
        if (stellurgyTest$activePose != null) stellurgyTest$activePose.translation(x, y, z);
        GL11.glTranslatef(x, y, z);
    }

    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V"), require = 1)
    private void stellurgyTest$spindleRotation(float degrees, float x, float y, float z) {
        if (stellurgyTest$activePose != null) stellurgyTest$activePose.rotation(degrees, x, y, z);
        GL11.glRotatef(degrees, x, y, z);
    }

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$latheFinished(TileEntity tile, double x, double y, double z, float partial, int damage,
            float alpha, CallbackInfo ci) {
        if (stellurgyTest$activePose != null) {
            stellurgyTest$activePose.finish((TileMultiblockMachine) tile);
            stellurgyTest$activePose = null;
        }
    }
}
