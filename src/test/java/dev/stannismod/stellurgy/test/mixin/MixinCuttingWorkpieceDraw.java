package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.multiblocks.RendererCuttingMachine;
import dev.stannismod.stellurgy.libvulpes.render.RenderHelper;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.renderer.RenderItem;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the workpiece stack actually handed to RenderHelper.renderItem by the cutting TESR on
 * each change of the drawn stack. Forwards the draw call with its original arguments unchanged.
 */
@Mixin(RendererCuttingMachine.class)
public abstract class MixinCuttingWorkpieceDraw {

    @Unique private ItemStack stellurgyTest$workpiece = ItemStack.EMPTY;
    @Unique private String stellurgyTest$lastKey = "";

    @Inject(method = "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V", at = @At("HEAD"), require = 1)
    private void stellurgyTest$workpieceHead(TileEntity tile, double x, double y, double z, float partialTicks,
                                            int destroyStage, float alpha, CallbackInfo ci) {
        TestTrace.instrumentHere("cutting_workpiece_hook");
        stellurgyTest$workpiece = ItemStack.EMPTY;
    }

    @Redirect(method = "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V",
            at = @At(value = "INVOKE",
                    target = "Ldev/stannismod/stellurgy/libvulpes/render/RenderHelper;renderItem(Lnet/minecraft/tileentity/TileEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/renderer/RenderItem;)V"),
            require = 1)
    private void stellurgyTest$observeRenderItem(TileEntity tile, ItemStack stack, RenderItem renderer) {
        stellurgyTest$workpiece = stack;
        RenderHelper.renderItem(tile, stack, renderer);
    }

    @Inject(method = "render(Lnet/minecraft/tileentity/TileEntity;DDDFIF)V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$workpieceReturn(TileEntity tile, double x, double y, double z, float partialTicks,
                                              int destroyStage, float alpha, CallbackInfo ci) {
        TileMultiblockMachine machine = (TileMultiblockMachine) tile;
        if (!machine.canRender()) {
            return;
        }
        ItemStack stack = stellurgyTest$workpiece == null ? ItemStack.EMPTY : stellurgyTest$workpiece;
        String item = stack.isEmpty() || stack.getItem().getRegistryName() == null
                ? "" : stack.getItem().getRegistryName().toString();
        int meta = stack.isEmpty() ? -1 : stack.getMetadata();
        int count = stack.isEmpty() ? 0 : stack.getCount();
        BlockPos pos = tile.getPos();
        String key = pos.getX() + ":" + pos.getY() + ":" + pos.getZ() + ":" + item + ":" + meta + ":" + count;
        if (key.equals(stellurgyTest$lastKey)) {
            return;
        }
        stellurgyTest$lastKey = key;
        float progress = machine.getTotalProgress(0) > 0
                ? machine.getProgress(0) / (float) machine.getTotalProgress(0) : 0f;
        TestTrace.recordHere("machine_workpiece_drawn", "\"machine\":\"cutting\",\"x\":" + pos.getX()
                + ",\"y\":" + pos.getY() + ",\"z\":" + pos.getZ() + ",\"item\":\"" + item
                + "\",\"meta\":" + meta + ",\"count\":" + count
                + ",\"progress\":" + Float.toString(progress) + ",\"canRender\":" + machine.canRender());
    }
}
