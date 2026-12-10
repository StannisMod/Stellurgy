package dev.stannismod.stellurgy.test.mixin;

import java.util.Map;
import java.util.UUID;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.valkyrienskies.mod.common.network.ShipTransformUpdateMessage;

/** Reads the actual decoded pose-and-motion records without altering the incoming message. */
@Mixin(value = ShipTransformUpdateMessage.class, remap = false)
public interface ShipPosePacketView {
    @Accessor("shipTransforms")
    Map<UUID, ShipTransformUpdateMessage.ShipPoseAndMotion> stellurgyTest$poses();
}
