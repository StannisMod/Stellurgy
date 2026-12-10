package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.planet.RenderPlanetarySky;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.test.trace.WarpSkyArming;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderPlanetarySky.class)
public abstract class MixinWarpSkySnapshots {
    @Shadow private int starGLCallListSmall;
    @Shadow protected abstract void rotateAroundAxis();
    @Unique private WarpSkyArming stellurgyTest$warp;
    @Inject(method = "render", at = @At("HEAD"), require = 1)
    private void stellurgyTest$start(float partial, WorldClient world, Minecraft mc, CallbackInfo ci) {
        stellurgyTest$warp = WarpSkyArming.take(world.provider.getDimension());
    }
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/dimension/DimensionProperties;getParentPlanet()I"), require = 1)
    private int stellurgyTest$parent(DimensionProperties properties) {
        return stellurgyTest$warp == null ? properties.getParentPlanet() : stellurgyTest$warp.parent();
    }
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glCallList(I)V"), require = 1)
    private void stellurgyTest$stars(int list) {
        if (stellurgyTest$warp != null && list == starGLCallListSmall) stellurgyTest$warp.streak();
        GL11.glCallList(list);
    }
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/client/render/planet/RenderPlanetarySky;rotateAroundAxis()V"), require = 1)
    private void stellurgyTest$rotation(RenderPlanetarySky renderer) {
        if (stellurgyTest$warp != null) stellurgyTest$warp.rotation();
        rotateAroundAxis();
    }
    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$finish(float partial, WorldClient world, Minecraft mc, CallbackInfo ci) {
        if (stellurgyTest$warp != null) { stellurgyTest$warp.finish(); stellurgyTest$warp = null; }
    }
}
