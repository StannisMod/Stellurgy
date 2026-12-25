package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.inventory.modules.ModuleRecipeStatus;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only access to the tile field ModuleRecipeStatus reads its readout tag from. */
@Mixin(ModuleRecipeStatus.class)
public interface ModuleRecipeStatusTileAccess {

    @Accessor("tile")
    TileMultiblockMachine stellurgyTest$tile();
}
