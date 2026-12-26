package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.SocketFragmentLibrary;
import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedComposition;
import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedSocket;
import dev.stannismod.stellurgy.client.render.variable.VariableCompositionWorldPart;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Read-only observation pairing the variable host's loaded fragment source descriptors
 * (fragmentsLibrary.getParts()) with the detail outcomes passed to applyBake for the same
 * (controller pos, forRevision), stamped with libId = identityHashCode of that fragmentsLibrary.
 * Publishes a fallback var_vc_frag_comp record when no detail outcome is present (null composition
 * or run-only composition) so every applyBake call emits at least one record for its x,y,z,rev.
 */
@Mixin(value = VariableCompositionWorldPart.class, remap = false)
public abstract class MixinVariableFragmentBakeTrace {

    @Shadow private World world;
    @Shadow private SocketFragmentLibrary fragmentsLibrary;

    @Inject(method = "applyBake(JJJLdev/stannismod/stellurgy/client/render/socket/variable/GeneratedComposition;IIILjava/lang/String;Ljava/lang/String;)Z",
            at = @At("RETURN"), require = 1)
    private void stellurgyTest$afterFragmentBake(long packedPos, long forRevision, long contentHash,
                                                GeneratedComposition composition, int chassisList,
                                                int yawList, int pitchList, String failureCode,
                                                String failureSummary,
                                                CallbackInfoReturnable<Boolean> cir) {
        if (world == null) {
            return;
        }
        BlockPos pos = BlockPos.fromLong(packedPos);
        String rev = String.valueOf(forRevision);
        String libId = fragmentsLibrary == null
                ? "" : String.valueOf(System.identityHashCode(fragmentsLibrary));

        TestTrace.instrument(world, "var_vc_frag_src_trace");
        int srcEmitted = 0;
        if (fragmentsLibrary != null) {
            for (PartDescriptor d : fragmentsLibrary.getParts()) {
                JsonObject j = new JsonObject();
                j.addProperty("x", pos.getX());
                j.addProperty("y", pos.getY());
                j.addProperty("z", pos.getZ());
                j.addProperty("rev", rev);
                j.addProperty("libId", libId);
                j.addProperty("partId", d.getId() == null ? "" : d.getId());
                j.addProperty("model", d.getModel() == null ? "" : d.getModel());
                j.addProperty("tris", d.getExpectedTriangles());
                String json = j.toString();
                TestTrace.record(world, "var_vc_frag_src", json.substring(1, json.length() - 1));
                srcEmitted++;
            }
        }
        if (srcEmitted == 0) {
            JsonObject j = new JsonObject();
            j.addProperty("x", pos.getX());
            j.addProperty("y", pos.getY());
            j.addProperty("z", pos.getZ());
            j.addProperty("rev", rev);
            j.addProperty("libId", libId);
            j.addProperty("partId", "");
            j.addProperty("model", "");
            j.addProperty("tris", 0);
            String json = j.toString();
            TestTrace.record(world, "var_vc_frag_src", json.substring(1, json.length() - 1));
        }

        TestTrace.instrument(world, "var_vc_frag_comp_trace");
        int compEmitted = 0;
        if (composition != null) {
            for (GeneratedSocket s : composition.getSockets()) {
                if (s == null || s.isRun() || s.getOutcome() == null) {
                    continue;
                }
                SocketPartOutcome outcome = s.getOutcome();
                JsonObject j = new JsonObject();
                j.addProperty("x", pos.getX());
                j.addProperty("y", pos.getY());
                j.addProperty("z", pos.getZ());
                j.addProperty("rev", rev);
                j.addProperty("libId", libId);
                j.addProperty("keyId", outcome.getKey() == null || outcome.getKey().getRegistryId() == null
                        ? "" : outcome.getKey().getRegistryId());
                j.addProperty("model", outcome.getModel() == null ? "" : outcome.getModel());
                j.addProperty("tris", outcome.getExpectedTriangles());
                String json = j.toString();
                TestTrace.record(world, "var_vc_frag_comp", json.substring(1, json.length() - 1));
                compEmitted++;
            }
        }
        if (compEmitted == 0) {
            JsonObject j = new JsonObject();
            j.addProperty("x", pos.getX());
            j.addProperty("y", pos.getY());
            j.addProperty("z", pos.getZ());
            j.addProperty("rev", rev);
            j.addProperty("libId", libId);
            j.addProperty("keyId", "");
            j.addProperty("model", "");
            j.addProperty("tris", 0);
            String json = j.toString();
            TestTrace.record(world, "var_vc_frag_comp", json.substring(1, json.length() - 1));
        }
    }
}
