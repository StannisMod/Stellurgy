package dev.stannismod.stellurgy.test.mixin;

@org.spongepowered.asm.mixin.Mixin(dev.stannismod.stellurgy.client.render.planet.BoundarySky.class)
public abstract class MixinBodyBillboardEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "render", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$begin(float partialTicks, net.minecraft.client.multiplayer.WorldClient world,
            net.minecraft.client.Minecraft minecraft, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (world != null && world.provider != null)
            dev.stannismod.stellurgy.test.trace.SkyFrameWindow.beginFrame(world.provider.getDimension());
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "drawBody", at = @org.spongepowered.asm.mixin.injection.At(
            value = "INVOKE", target = "Ldev/stannismod/stellurgy/client/render/planet/ApparentSize;halfSizeFor(DD)F", remap = false), require = 1)
    private float stellurgyTest$size(double radiusChartBlocks, double distanceChartBlocks,
            net.minecraft.client.renderer.BufferBuilder buffer,
            dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody body, boolean labels) {
        float half = dev.stannismod.stellurgy.client.render.planet.ApparentSize.halfSizeFor(radiusChartBlocks, distanceChartBlocks);
        dev.stannismod.stellurgy.test.trace.SkyFrameWindow.sized(body, radiusChartBlocks, distanceChartBlocks, half);
        return half;
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "drawBody", at = @org.spongepowered.asm.mixin.injection.At(
            value = "INVOKE", target = "Lnet/minecraft/client/renderer/BufferBuilder;pos(DDD)Lnet/minecraft/client/renderer/BufferBuilder;"), require = 4)
    private net.minecraft.client.renderer.BufferBuilder stellurgyTest$vertex(net.minecraft.client.renderer.BufferBuilder buffer,
            double xSkyUnits, double ySkyUnits, double zSkyUnits) {
        net.minecraft.client.renderer.BufferBuilder returned = buffer.pos(xSkyUnits, ySkyUnits, zSkyUnits);
        dev.stannismod.stellurgy.test.trace.SkyFrameWindow.vertex(xSkyUnits, ySkyUnits, zSkyUnits);
        return returned;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "drawBody", at = @org.spongepowered.asm.mixin.injection.At(
            value = "INVOKE", target = "Lnet/minecraft/client/renderer/Tessellator;draw()V",
            shift = org.spongepowered.asm.mixin.injection.At.Shift.AFTER), require = 1)
    private void stellurgyTest$submitted(net.minecraft.client.renderer.BufferBuilder buffer,
            dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody body, boolean labels,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        dev.stannismod.stellurgy.test.trace.SkyFrameWindow.submitted();
    }
}
