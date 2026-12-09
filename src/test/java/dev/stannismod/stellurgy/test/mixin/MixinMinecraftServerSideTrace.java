package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.SideTrace;
import dev.stannismod.stellurgy.test.trace.SideTraceOwner;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Gives the SERVER its {@link SideTrace}: an instance field of the server object, created with it and
 * released with it — so a second server in one JVM gets a trace of its own, and nothing a server
 * remembered outlives it. Server-side instruments reach it through {@link SideTrace#of} or
 * {@link SideTrace#server}.
 *
 * <p>Both sides (an integrated server is a {@code MinecraftServer} too). Test source set.</p>
 */
@Mixin(MinecraftServer.class)
public abstract class MixinMinecraftServerSideTrace implements SideTraceOwner {

    @Unique
    private final SideTrace stellurgyTest$sideTrace = SideTrace.forServer();

    @Override
    public SideTrace stellurgyTest$sideTrace() {
        return stellurgyTest$sideTrace;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "tick", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), require = 1)
    private void stellurgyTest$networkFrameBegin(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.SubsystemTickWindow.beginServerTick((MinecraftServer) (Object) this);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "tick", at = @org.spongepowered.asm.mixin.injection.At("RETURN"), require = 1)
    private void stellurgyTest$networkFrameEnd(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        dev.stannismod.stellurgy.test.trace.SubsystemTickWindow.endServerTick((MinecraftServer) (Object) this);
    }
}
