package dev.stannismod.stellurgy.test.mixin;

/** BEHAVIOUR: a mechanics fixture can supply its own real replicated-data component to the renderer. */
@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.client.render.planet.BoundarySky.class, remap = false)
public abstract class MixinBoundarySkyInput {
    @org.spongepowered.asm.mixin.injection.Redirect(method = "render", at = @org.spongepowered.asm.mixin.injection.At(
            value = "INVOKE", target = "Ldev/stannismod/stellurgy/client/ServerView;current()Ldev/stannismod/stellurgy/client/ServerView;"))
    private dev.stannismod.stellurgy.client.ServerView stellurgyTest$input() {
        return dev.stannismod.stellurgy.test.trace.SkyCloudInputWindow.inputOrLive();
    }
}
