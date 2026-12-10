package dev.stannismod.stellurgy.test.mixin;

/** TileEntity.create passes the world before readFromNBT's receiver has one (TileEntity.java:130,149). */
@org.spongepowered.asm.mixin.Mixin(net.minecraft.tileentity.TileEntity.class)
public abstract class MixinNavigationConsoleLoadEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "create", at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private static void stellurgyTest$loaded(net.minecraft.world.World world, net.minecraft.nbt.NBTTagCompound nbt,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.tileentity.TileEntity> cir) {
        if (world == null || world.isRemote
                || !(cir.getReturnValue() instanceof dev.stannismod.stellurgy.tile.TileNavigationComputer)) return;
        dev.stannismod.stellurgy.tile.TileNavigationComputer console =
                (dev.stannismod.stellurgy.tile.TileNavigationComputer) cir.getReturnValue();
        net.minecraft.util.math.BlockPos pos = console.getPos();
        dev.stannismod.stellurgy.test.trace.TestTrace.record(world, "nav_labels_nbt_loaded",
                "\"pos\":\"" + pos.getX() + "," + pos.getY() + "," + pos.getZ()
                + "\",\"dim\":" + world.provider.getDimension()
                + ",\"hasFlag\":" + nbt.hasKey("navSkyLabels")
                + ",\"receivedFlag\":" + nbt.getBoolean("navSkyLabels")
                + ",\"labelsEnabled\":" + console.skyLabelsEnabled());
    }
}
