package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.util.RocketInventoryHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * A vanilla chest inside a rocket measures local storage coordinates as world coordinates. Resolve
 * that one screen through its owning rocket; unrelated containers keep their ordinary checks.
 */
@Mixin(EntityPlayer.class)
public abstract class MixinEntityPlayerInventoryAccess {

    @Redirect(method = "onUpdate",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/inventory/Container;"
                            + "canInteractWith(Lnet/minecraft/entity/player/EntityPlayer;)Z"))
    private boolean ar$bypassForRocketGui(Container container, EntityPlayer player) {
        return RocketInventoryHelper.shouldAllowContainerInteract(container, player);
    }
}
