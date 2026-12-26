package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.network.CompositionRevisionSync;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records every server-side variable-composition revision/hash notice dispatch (the producer side of
 * the A->B handoff). Read-only observation into the server's ordered event log.
 */
@Mixin(value = CompositionRevisionSync.class, remap = false)
public abstract class MixinCompositionRevisionSyncEvents {

    @Inject(method = "sendNotice(Lnet/minecraft/world/WorldServer;Lnet/minecraft/util/math/BlockPos;"
            + "JJLnet/minecraft/entity/player/EntityPlayerMP;)V", at = @At("RETURN"), require = 1)
    private static void stellurgyTest$serverNoticeSent(WorldServer world, BlockPos pos, long revision,
                                                      long hash, EntityPlayerMP onlyPlayer,
                                                      CallbackInfo ci) {
        if (world == null || pos == null) {
            return;
        }
        TestTrace.instrument(world, "var_vc_server_pub_trace");
        TestTrace.record(world, "var_vc_server_pub", "\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                + ",\"z\":" + pos.getZ() + ",\"revision\":\"" + revision + "\",\"hash\":\"" + hash
                + "\",\"toOne\":" + (onlyPlayer != null));
    }
}
