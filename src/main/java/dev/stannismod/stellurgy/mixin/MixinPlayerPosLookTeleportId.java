package dev.stannismod.stellurgy.mixin;

import net.minecraft.network.play.server.SPacketPlayerPosLook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Vanilla's getter is client-only; the server still owns the id it serializes. */
@Mixin(SPacketPlayerPosLook.class)
public interface MixinPlayerPosLookTeleportId {

    @Accessor("teleportId")
    int stellurgy$teleportId();
}
