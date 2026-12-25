package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.trace.TestTrace;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileComparatorController;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumHand;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Observation of one player right-click decision on a comparator controller:
 * {@code TileComparatorController#handlePlayerUse} at RETURN, after the dock, plan mode or enable
 * state the click chose has already been written. Pure observation — nothing is cancelled or retried.
 */
@Mixin(TileComparatorController.class)
public abstract class MixinComparatorPlayerUse {

    /** A constant: the instrument name of this single hook, never shared with another hook. */
    private static final String INSTRUMENT = "comparator_player_use_events";
    /** A constant: the record type this hook publishes. */
    private static final String RECORD_TYPE = "comparator_player_use";

    @Inject(method = "handlePlayerUse", at = @At("RETURN"), require = 1)
    private void stellurgyTest$playerUse(EntityPlayer player, EnumHand hand, ItemStack held,
                                        CallbackInfoReturnable<Boolean> cir) {
        TileEntity self = (TileEntity) (Object) this;
        World world = self.getWorld();
        if (world == null || world.isRemote || player == null) {
            return;
        }
        TestTrace.instrument(world, INSTRUMENT);
        TileComparatorController c = (TileComparatorController) (Object) this;
        TestTrace.record(world, RECORD_TYPE,
                "\"dim\":" + world.provider.getDimension()
                        + ",\"x\":" + self.getPos().getX()
                        + ",\"y\":" + self.getPos().getY()
                        + ",\"z\":" + self.getPos().getZ()
                        + ",\"handled\":" + cir.getReturnValueZ()
                        + ",\"mode\":\"" + c.getPlanMode().name() + "\""
                        + ",\"enabled\":" + c.getMachineEnabled()
                        + ",\"hasCarrier\":" + (c.getCarrier() != null && !c.getCarrier().isEmpty()));
    }
}
