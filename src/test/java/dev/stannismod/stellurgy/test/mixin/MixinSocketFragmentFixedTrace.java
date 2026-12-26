package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.socket.MachineVisualSpec;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.SocketFragment;
import dev.stannismod.stellurgy.client.render.socket.SocketFragmentLibrary;
import dev.stannismod.stellurgy.client.render.socket.SocketRenderContext;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;
import java.util.Map;

/**
 * Read-only observation of the fragment descriptors a fixed host's SocketRenderContext loaded:
 * for each machine socket bound to a loaded fragment, one record per fragment PartDescriptor with
 * its model location, expected triangles and the ResourceManager pack names serving the fragment
 * JSON and the part OBJ. Publishes on change and at most once per world tick otherwise.
 */
@Mixin(value = SocketRenderContext.class, remap = false)
public abstract class MixinSocketFragmentFixedTrace {

    @Shadow private SocketFragmentLibrary fragmentLibrary;
    @Shadow private Map<String, MachineVisualSpec> specsByMachineId;

    @Unique private String stellurgyTest$lastFixedSig;
    @Unique private long stellurgyTest$lastFixedTick = -1L;

    @Inject(method = "renderSockets", at = @At("RETURN"), require = 1)
    private void stellurgyTest$afterFixedSocketPass(TileMultiBlock controller, WavefrontObject model,
                                                   CallbackInfo ci) {
        TestTrace.instrumentHere("socket_frag_fixed_part_trace");
        if (controller == null || fragmentLibrary == null || controller.getWorld() == null
                || controller.getPos() == null) {
            return;
        }
        World world = controller.getWorld();
        BlockPos pos = controller.getPos();
        String machineId = world.getBlockState(pos).getBlock() == null
                || world.getBlockState(pos).getBlock().getRegistryName() == null
                ? "" : world.getBlockState(pos).getBlock().getRegistryName().toString();
        MachineVisualSpec spec = machineId.isEmpty() ? null : specsByMachineId.get(machineId);
        if (spec == null) {
            return;
        }

        StringBuilder sig = new StringBuilder();
        sig.append(pos.toLong());
        for (SocketSpec socket : spec.getSockets()) {
            SocketFragment bound = fragmentLibrary.fragmentForRoles(socket.getAcceptsVisualRoles());
            sig.append('|').append(socket.getId()).append('=')
                    .append(bound == null ? "" : bound.getName());
            if (bound != null) {
                for (PartDescriptor d : bound.getParts()) {
                    sig.append(',').append(d.getId()).append(':').append(d.getModel())
                            .append(':').append(d.getExpectedTriangles());
                }
            }
        }
        long tick = world.getTotalWorldTime();
        if (sig.toString().equals(stellurgyTest$lastFixedSig) && tick == stellurgyTest$lastFixedTick) {
            return;
        }
        stellurgyTest$lastFixedSig = sig.toString();
        stellurgyTest$lastFixedTick = tick;

        for (SocketSpec socket : spec.getSockets()) {
            SocketFragment bound = fragmentLibrary.fragmentForRoles(socket.getAcceptsVisualRoles());
            if (bound == null) {
                continue;
            }
            String jsonPack = stellurgyTest$packName("stellurgy",
                    "machine_visuals/fragments/" + bound.getName() + ".json");
            for (PartDescriptor d : bound.getParts()) {
                String modelLoc = d.getModel() == null ? "" : d.getModel();
                String objPack = "";
                int colon = modelLoc.indexOf(':');
                if (colon > 0 && colon < modelLoc.length() - 1) {
                    objPack = stellurgyTest$packName(modelLoc.substring(0, colon),
                            modelLoc.substring(colon + 1));
                }
                JsonObject j = new JsonObject();
                j.addProperty("x", pos.getX());
                j.addProperty("y", pos.getY());
                j.addProperty("z", pos.getZ());
                j.addProperty("socket", socket.getId() == null ? "" : socket.getId());
                j.addProperty("partId", d.getId() == null ? "" : d.getId());
                j.addProperty("model", modelLoc);
                j.addProperty("tris", d.getExpectedTriangles());
                j.addProperty("frag", bound.getName() == null ? "" : bound.getName());
                j.addProperty("jsonPack", jsonPack);
                j.addProperty("objPack", objPack);
                String json = j.toString();
                TestTrace.recordHere("socket_frag_fixed_part", json.substring(1, json.length() - 1));
            }
        }
    }

    @Unique
    private String stellurgyTest$packName(String domain, String path) {
        try {
            IResource resource = Minecraft.getMinecraft().getResourceManager()
                    .getResource(new ResourceLocation(domain, path));
            String pack = resource.getResourcePackName();
            resource.close();
            return pack == null ? "" : pack;
        } catch (IOException e) {
            return "";
        }
    }
}
