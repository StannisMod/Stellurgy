package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererLathe;
import dev.stannismod.stellurgy.client.render.multiblocks.RenderBeacon;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.trace.MachineRenderArming;
import net.minecraft.tileentity.TileEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Actual model and panel submissions inside an armed machine renderer call. */
@Mixin({RendererLathe.class, RenderBeacon.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RenderAreaGravityController.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererElectrolyser.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RenderTerraformerAtm.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererPrecisionLaserEtcher.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererCuttingMachine.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RenderOrbitalLaserDrill.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererCrystallizer.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererPrecisionAssembler.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererSpaceElevator.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererChemicalReactor.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererObservatory.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererSolarArray.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RenderCentrifuge.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererRollingMachine.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererMicrowaveReciever.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RendererRailgun.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RenderBiomeScanner.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RenderAstrobodyDataProcessor.class,
        dev.stannismod.stellurgy.client.render.multiblocks.RenderBlackHoleGenerator.class})
public abstract class MixinMachineModelDraws {
    @Unique private MachineRenderArming stellurgyTest$machine;
    @Inject(method = "render", at = @At("HEAD"), require = 1)
    private void stellurgyTest$begin(TileEntity tile, double x, double y, double z, float partial, int damage, float alpha, CallbackInfo ci) {
        stellurgyTest$machine = MachineRenderArming.take((TileMultiBlock) tile);
    }
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/backwardCompat/WavefrontObject;renderOnly([Ljava/lang/String;)V"), require = 0)
    private void stellurgyTest$part(WavefrontObject model, String[] parts) {
        if (stellurgyTest$machine != null) stellurgyTest$machine.part();
        model.renderOnly(parts);
    }
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/backwardCompat/WavefrontObject;renderAll()V"), require = 0)
    private void stellurgyTest$whole(WavefrontObject model) {
        if (stellurgyTest$machine != null) stellurgyTest$machine.part();
        model.renderAll();
    }
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/backwardCompat/WavefrontObject;renderPart(Ljava/lang/String;)V"), require = 0)
    private void stellurgyTest$named(WavefrontObject model, String name) {
        if (stellurgyTest$machine != null) stellurgyTest$machine.part();
        model.renderPart(name);
    }
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V"), require = 0)
    private void stellurgyTest$panel(net.minecraft.client.renderer.Tessellator tessellator) {
        if (stellurgyTest$machine != null) stellurgyTest$machine.part();
        tessellator.draw();
    }
    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$end(TileEntity tile, double x, double y, double z, float partial, int damage, float alpha, CallbackInfo ci) {
        if (stellurgyTest$machine != null) {
            stellurgyTest$machine.finish((TileMultiBlock) tile); stellurgyTest$machine = null;
        }
    }
}
