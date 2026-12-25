package dev.stannismod.stellurgy.client.render.socket;

import dev.stannismod.stellurgy.libvulpes.block.RotatableBlock;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

/** Builds a part visual key from already-synced block state fields only. */
public final class PartVisualKeys {

    private PartVisualKeys() {
    }

    public static PartVisualKey fromBlockState(IBlockState state) {
        if (state == null) {
            throw new IllegalArgumentException("state: block state must be non-null");
        }
        Block block = state.getBlock();
        ResourceLocation name = block == null ? null : block.getRegistryName();
        String registryId = name == null ? null : name.toString();
        String variant = null;
        if (state.getPropertyKeys().contains(RotatableBlock.FACING)) {
            EnumFacing facing = state.getValue(RotatableBlock.FACING);
            variant = "facing=" + facing.getName();
        }
        return new PartVisualKey(registryId, variant);
    }
}
