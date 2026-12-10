package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraftforge.client.IRenderHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Completed sky passes, keyed by world and the renderer actually invoked, rather than a second provider lookup. */
@Mixin(RenderGlobal.class)
public abstract class MixinSkyPassOwnershipEvents {
    @Shadow private WorldClient world;
    @Unique private String stellurgyTest$passOwner = "no_custom_renderer";
    @Unique private String stellurgyTest$lastOwner;
    @Unique private int stellurgyTest$lastDimension = Integer.MIN_VALUE;
    @Unique private float stellurgyTest$lastPitch = Float.NaN;
    @Unique private float stellurgyTest$lastPreviousPitch = Float.NaN;

    @Inject(method = "setWorldAndLoadRenderers", at = @At("HEAD"), require = 1)
    private void stellurgyTest$newSkyWorld(WorldClient next, CallbackInfo ci) {
        stellurgyTest$lastOwner = null;
    }

    @Inject(method = "renderSky(FI)V", at = @At("HEAD"), require = 1)
    private void stellurgyTest$beginSkyPass(float partialTicks, int pass, CallbackInfo ci) {
        TestTrace.instrumentHere("sky_pass_ownership_events");
        dev.stannismod.stellurgy.test.trace.HyperspaceSkyWindow.begin(world);
        stellurgyTest$passOwner = "no_custom_renderer";
    }

    @Redirect(method = "renderSky(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/WorldProvider;getSkyRenderer()Lnet/minecraftforge/client/IRenderHandler;", remap = false), require = 1)
    private IRenderHandler stellurgyTest$selected(net.minecraft.world.WorldProvider provider) {
        IRenderHandler renderer = provider.getSkyRenderer();
        dev.stannismod.stellurgy.test.trace.SkyOwnerWindow.selected(world, renderer);
        return renderer;
    }

    @Redirect(method = "renderSky(FI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/client/IRenderHandler;render(FLnet/minecraft/client/multiplayer/WorldClient;Lnet/minecraft/client/Minecraft;)V"), require = 1)
    private void stellurgyTest$skyOwnerInvoked(IRenderHandler renderer, float partialTicks, WorldClient drawn, Minecraft mc) {
        renderer.render(partialTicks, drawn, mc);
        dev.stannismod.stellurgy.test.trace.SkyOwnerWindow.drawn(drawn, renderer);
        stellurgyTest$passOwner = renderer.getClass().getSimpleName();
    }

    @Inject(method = "renderSky(FI)V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$skyPassCompleted(float partialTicks, int pass, CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.HyperspaceSkyWindow.completed(world);
        if ("no_custom_renderer".equals(stellurgyTest$passOwner))
            dev.stannismod.stellurgy.test.trace.SkyOwnerWindow.drawn(world, null);
        int dimension = world.provider.getDimension();
        net.minecraft.entity.Entity camera = Minecraft.getMinecraft().getRenderViewEntity();
        float pitch = camera.rotationPitch, previousPitch = camera.prevRotationPitch;
        if (dimension != stellurgyTest$lastDimension || !stellurgyTest$passOwner.equals(stellurgyTest$lastOwner)
                || pitch != stellurgyTest$lastPitch || previousPitch != stellurgyTest$lastPreviousPitch) {
            stellurgyTest$lastDimension = dimension;
            stellurgyTest$lastOwner = stellurgyTest$passOwner;
            stellurgyTest$lastPitch = pitch;
            stellurgyTest$lastPreviousPitch = previousPitch;
            TestTrace.recordHere("client_sky_pass", "\"dim\":" + dimension + ",\"owner\":\""
                    + TestTrace.json(stellurgyTest$passOwner) + "\",\"pitch\":" + pitch + ",\"previousPitch\":" + previousPitch);
        }
    }
}
