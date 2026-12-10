package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(net.minecraft.world.WorldProvider.class)
public interface WorldProviderSkyAccess {
    @org.spongepowered.asm.mixin.gen.Accessor(value = "skyRenderer", remap = false)
    net.minecraftforge.client.IRenderHandler stellurgyTest$rawSkyRenderer();
}
