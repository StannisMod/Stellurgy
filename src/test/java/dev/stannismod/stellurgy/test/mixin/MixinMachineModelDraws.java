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

/** The two machine-model paths named by INV-CLR-17, observed at their actual model draw. */
@Mixin({RendererLathe.class, RenderBeacon.class})
public abstract class MixinMachineModelDraws {
    @Unique private MachineRenderArming stellurgyTest$machine;
    @Inject(method = "render", at = @At("HEAD"), require = 1)
    private void stellurgyTest$begin(TileEntity tile, double x, double y, double z, float partial, int damage, float alpha, CallbackInfo ci) {
        stellurgyTest$machine = MachineRenderArming.take((TileMultiBlock) tile);
    }
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ldev/stannismod/stellurgy/backwardCompat/WavefrontObject;renderOnly([Ljava/lang/String;)V"), require = 1)
    private void stellurgyTest$part(WavefrontObject model, String[] parts) {
        if (stellurgyTest$machine != null) stellurgyTest$machine.part();
        model.renderOnly(parts);
    }
    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$end(TileEntity tile, double x, double y, double z, float partial, int damage, float alpha, CallbackInfo ci) {
        if (stellurgyTest$machine != null) {
            stellurgyTest$machine.finish((TileMultiBlock) tile); stellurgyTest$machine = null;
        }
    }
}
