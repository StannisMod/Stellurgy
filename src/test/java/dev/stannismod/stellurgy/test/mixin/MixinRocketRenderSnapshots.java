package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.RendererRocket;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.test.trace.RocketRenderArming;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Real draw entry/exit, with explicitly armed input snapshots and unchanged GL calls. */
@Mixin(RendererRocket.class)
public abstract class MixinRocketRenderSnapshots {
    @Unique private RocketRenderArming stellurgyTest$render;
    @Inject(method = "doRender", at = @At("HEAD"), require = 1)
    private void stellurgyTest$start(Entity entity, double x, double y, double z, float yaw, float partial, CallbackInfo ci) {
        TestTrace.instrumentHere("rocket_render_snapshots");
        stellurgyTest$render = RocketRenderArming.take((EntityRocket) entity);
    }
    @ModifyVariable(method = "doRender", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glPushMatrix()V", ordinal = 0), argsOnly = true, ordinal = 1, require = 1)
    private float stellurgyTest$frameFraction(float original) {
        return stellurgyTest$render == null ? original : stellurgyTest$render.partialTicks();
    }
    @Redirect(method = "doRender", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/BufferBuilder;begin(ILnet/minecraft/client/renderer/vertex/VertexFormat;)V"), require = 1)
    private void stellurgyTest$line(BufferBuilder buffer, int mode, VertexFormat format) {
        if (stellurgyTest$render != null) stellurgyTest$render.tether(mode);
        buffer.begin(mode, format);
    }
    @Redirect(method = "doRender", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glCallList(I)V"), require = 1)
    private void stellurgyTest$model(int list) {
        if (stellurgyTest$render != null) stellurgyTest$render.model(list);
        GL11.glCallList(list);
    }
    @Inject(method = "doRender", at = @At("RETURN"), require = 1)
    private void stellurgyTest$finish(Entity entity, double x, double y, double z, float yaw, float partial, CallbackInfo ci) {
        if (stellurgyTest$render != null) {
            stellurgyTest$render.finish((EntityRocket) entity);
            stellurgyTest$render = null;
        }
    }
}
