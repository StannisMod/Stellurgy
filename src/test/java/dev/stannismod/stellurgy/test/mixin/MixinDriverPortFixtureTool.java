package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.DriverPortFixture;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Mechanics-only API-client item analogue; the real player's item-use packet performs the act. */
@Mixin(Item.class)
public abstract class MixinDriverPortFixtureTool {
    @Inject(method = "onItemRightClick", at = @At("HEAD"))
    private void usePublishedPort(World world, EntityPlayer player, EnumHand hand,
                                  CallbackInfoReturnable<ActionResult<ItemStack>> callback) {
        if (!world.isRemote && (Object) this == Items.STICK && hand == EnumHand.MAIN_HAND) {
            ((DriverPortFixture) world).stellurgyTest$useRetainedPorts();
        }
    }
}
