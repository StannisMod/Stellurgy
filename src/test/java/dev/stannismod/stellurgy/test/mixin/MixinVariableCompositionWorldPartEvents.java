package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedComposition;
import dev.stannismod.stellurgy.client.render.variable.VariableCompositionWorldPart;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Observes variable-composition notice intake, bake application, host invalidation and chunk
 * disposal on the client game thread. Read-only observation; never writes target fields or cancels.
 */
@Mixin(value = VariableCompositionWorldPart.class, remap = false)
public abstract class MixinVariableCompositionWorldPartEvents {

    @Shadow private World world;

    @Inject(method = "receiveNotice(JJJ)J", at = @At("RETURN"), require = 1)
    private void stellurgyTest$noticeReceived(long packedPos, long revision, long hash,
                                             CallbackInfoReturnable<Long> cir) {
        if (world == null) {
            return;
        }
        BlockPos pos = BlockPos.fromLong(packedPos);
        TestTrace.instrument(world, "var_vc_notice_trace");
        Long gateHash = cir.getReturnValue();
        TestTrace.record(world, "var_vc_notice", "\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                + ",\"z\":" + pos.getZ() + ",\"noticeRev\":\"" + revision + "\",\"noticeHash\":\""
                + hash + "\",\"gateHash\":\"" + (gateHash == null ? 0L : gateHash.longValue()) + "\"");
    }

    @Inject(method = "applyBake(JJJLdev/stannismod/stellurgy/client/render/socket/variable/"
            + "GeneratedComposition;IIILjava/lang/String;Ljava/lang/String;)Z", at = @At("RETURN"),
            require = 1)
    private void stellurgyTest$bakeApplied(long packedPos, long forRevision, long contentHash,
                                          GeneratedComposition composition, int chassisList,
                                          int yawList, int pitchList, String failureCode,
                                          String failureSummary,
                                          CallbackInfoReturnable<Boolean> cir) {
        if (world == null) {
            return;
        }
        BlockPos pos = BlockPos.fromLong(packedPos);
        TestTrace.instrument(world, "var_vc_bake_trace");
        Boolean applied = cir.getReturnValue();
        int triangles = composition == null ? -1 : composition.getBudget().getTotalTriangles();
        int runTriangles = composition == null ? -1 : composition.getRunTriangles();
        int detailTriangles = composition == null ? -1 : composition.getDetailTriangles();
        int members = composition == null ? -1 : composition.getMemberCount();
        String reason = failureCode == null ? "OK" : failureCode;
        TestTrace.record(world, "var_vc_bake", "\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                + ",\"z\":" + pos.getZ() + ",\"revision\":\"" + forRevision + "\",\"hash\":\""
                + contentHash + "\",\"applied\":" + (applied != null && applied.booleanValue())
                + ",\"triangles\":" + triangles + ",\"runTriangles\":" + runTriangles
                + ",\"detailTriangles\":" + detailTriangles + ",\"members\":" + members
                + ",\"reason\":\"" + TestTrace.json(reason) + "\"");
    }

    @Inject(method = "invalidateHost(JLjava/lang/String;)Z", at = @At("RETURN"), require = 1)
    private void stellurgyTest$hostInvalidated(long packedPos, String reason,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (world == null) {
            return;
        }
        BlockPos pos = BlockPos.fromLong(packedPos);
        TestTrace.instrument(world, "var_vc_invalidate_trace");
        Boolean wasActive = cir.getReturnValue();
        TestTrace.record(world, "var_vc_invalidate", "\"x\":" + pos.getX() + ",\"y\":" + pos.getY()
                + ",\"z\":" + pos.getZ() + ",\"reason\":\"" + TestTrace.json(String.valueOf(reason))
                + "\",\"wasActive\":" + (wasActive != null && wasActive.booleanValue()));
    }

    @Inject(method = "disposeChunk(II)V", at = @At("RETURN"), require = 1)
    private void stellurgyTest$chunkDisposed(int chunkX, int chunkZ, CallbackInfo ci) {
        if (world == null) {
            return;
        }
        TestTrace.instrument(world, "var_vc_chunk_dispose_trace");
        TestTrace.record(world, "var_vc_chunk_dispose", "\"cx\":" + chunkX + ",\"cz\":" + chunkZ);
    }
}
