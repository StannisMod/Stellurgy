package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import net.minecraft.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** Read-only access to the slotList field on ModuleBase. */
@Mixin(ModuleBase.class)
public interface ModuleBaseSlotsAccess {

    @Accessor("slotList")
    List<Slot> stellurgyTest$slotList();
}
