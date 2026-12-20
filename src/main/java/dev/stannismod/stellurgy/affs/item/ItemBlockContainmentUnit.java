package dev.stannismod.stellurgy.affs.item;

import dev.stannismod.stellurgy.affs.block.BlockContainmentUnit;
import net.minecraft.block.Block;

public class ItemBlockContainmentUnit extends ItemBlockTiered {

    public ItemBlockContainmentUnit(Block block) {
        super(block, BlockContainmentUnit.TIER_COUNT);
    }
}
