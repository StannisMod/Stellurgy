package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TilePlaceholder;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Read-only observation at the TAIL of TilePlaceholder.onDataPacket on the client: the replaced block
 * registry id, its facing (or "-") and its master position AFTER readFromNBT applied the packet. Every
 * packet is recorded (placeholders never tick-sync), giving a test a positive link for when a new
 * occupant state has reached the client before reading the next rendered pass.
 */
@Mixin(TilePlaceholder.class)
public abstract class MixinSocketPlaceholderSyncTrace {

    @Inject(method = "onDataPacket", at = @At("TAIL"), remap = false, require = 1)
    private void stellurgyTest$afterPlaceholderPacket(NetworkManager net, SPacketUpdateTileEntity pkt,
                                                     CallbackInfo ci) {
        TestTrace.instrumentHere("socket_placeholder_sync_trace");
        TilePlaceholder self = (TilePlaceholder) (Object) this;
        BlockPos pos = self.getPos();
        IBlockState replaced = self.getReplacedState();
        Block block = replaced.getBlock();
        ResourceLocation name = block == null ? null : block.getRegistryName();
        String replacedId = name == null ? "" : name.toString();
        String facing = replaced.getPropertyKeys().contains(RotatableBlock.FACING)
                ? replaced.getValue(RotatableBlock.FACING).getName() : "-";
        BlockPos master = self.getMasterPos();

        JsonObject j = new JsonObject();
        j.addProperty("x", pos.getX());
        j.addProperty("y", pos.getY());
        j.addProperty("z", pos.getZ());
        j.addProperty("replaced", replacedId);
        j.addProperty("facing", facing);
        j.addProperty("masterNull", master == null);
        j.addProperty("mx", master == null ? 0 : master.getX());
        j.addProperty("my", master == null ? 0 : master.getY());
        j.addProperty("mz", master == null ? 0 : master.getZ());
        String json = j.toString();
        TestTrace.recordHere("socket_placeholder_synced", json.substring(1, json.length() - 1));
    }
}
