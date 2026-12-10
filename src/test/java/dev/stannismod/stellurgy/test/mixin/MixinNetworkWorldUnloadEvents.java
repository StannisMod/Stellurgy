package dev.stannismod.stellurgy.test.mixin;

/** Records callback completion even if the handoff to the manager was dropped. */
@org.spongepowered.asm.mixin.Mixin(value = dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkEvents.class, remap = false)
public abstract class MixinNetworkWorldUnloadEvents {
    @org.spongepowered.asm.mixin.injection.Inject(method = "onWorldUnload", at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private static void stellurgyTest$unloaded(net.minecraftforge.event.world.WorldEvent.Unload event,
                                             org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.TestTrace.instrument(event.getWorld(), "subsystem_world_unload_return");
        dev.stannismod.stellurgy.test.trace.NetworkWorldUnloadWindow.unloaded(event.getWorld());
    }
}
