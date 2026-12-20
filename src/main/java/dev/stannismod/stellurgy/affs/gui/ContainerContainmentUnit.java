package dev.stannismod.stellurgy.affs.gui;

import dev.stannismod.stellurgy.affs.te.TileEntityContainmentUnit;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;

public class ContainerContainmentUnit extends Container {

    private final TileEntityContainmentUnit tile;

    public ContainerContainmentUnit(EntityPlayer player, TileEntityContainmentUnit tile) {
        this.tile = tile;
    }

    @Override
    public boolean canInteractWith(EntityPlayer playerIn) {
        return tile != null
                && !tile.isInvalid()
                && tile.getWorld() != null
                && tile.getWorld().getTileEntity(tile.getPos()) == tile
                && playerIn.getDistanceSq(
                    tile.getPos().getX() + 0.5D,
                    tile.getPos().getY() + 0.5D,
                    tile.getPos().getZ() + 0.5D
                ) <= 64.0D;
    }
}
