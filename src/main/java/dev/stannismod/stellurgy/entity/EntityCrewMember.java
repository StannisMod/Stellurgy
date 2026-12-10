package dev.stannismod.stellurgy.entity;

import dev.stannismod.stellurgy.affs.item.ItemCodeDevice;
import dev.stannismod.stellurgy.ship.driver.DriverOrders;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.tile.TilePilotSeat;
import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.world.World;

/** A physical crew body. Its resident selector sees snapshots through the guarded seat adapter. */
public class EntityCrewMember extends EntityCreature implements net.minecraft.entity.INpc {
    private final DriverOrders orders = this::issueMotion;
    private final dev.stannismod.stellurgy.ship.driver.DecisionBrain decisionBrain =
            new dev.stannismod.stellurgy.ship.driver.DecisionBrain();

    public dev.stannismod.stellurgy.ship.driver.DecisionBrain decisionBrain() { return decisionBrain; }

    private boolean canDecide() {
        if (!isEntityAlive() || world.isRemote) return false;
        TilePilotSeat seat = TilePilotSeat.forShipPilot(getRidingEntity(), world);
        return seat != null && seat.canIssueIntents(this);
    }

    @Override public void onLivingUpdate() {
        super.onLivingUpdate();
        if (!world.isRemote) {
            TilePilotSeat seat = TilePilotSeat.forShipPilot(getRidingEntity(), world);
            decisionBrain.update(world, seat == null ? null : seat.getFlightComputer(), this::canDecide, orders,
                    "crew:" + getUniqueID());
        }
    }

    @Override public void onRemovedFromWorld() {
        decisionBrain.suspend();
        super.onRemovedFromWorld();
    }

    @Override public void writeEntityToNBT(net.minecraft.nbt.NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        decisionBrain.write(tag);
    }

    @Override public void readEntityFromNBT(net.minecraft.nbt.NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        decisionBrain.read(tag);
    }

    public EntityCrewMember(World world) {
        super(world);
        setSize(0.6F, 1.8F);
        enablePersistence();
        // Vanilla's guaranteed-equipment branch also drops gear after environmental death.
        for (EntityEquipmentSlot slot : EntityEquipmentSlot.values()) setDropChance(slot, 2.0F);
    }

    public DriverOrders orders() {
        return orders;
    }

    private boolean issueMotion(MotionIntent intent) {
        if (!isEntityAlive() || world.isRemote) return false;
        TilePilotSeat seat = TilePilotSeat.forShipPilot(getRidingEntity(), world);
        return seat != null && seat.issueMotion(this, intent);
    }

    @Override
    protected boolean processInteract(EntityPlayer player, EnumHand hand) {
        ItemStack offered = player.getHeldItem(hand);
        if (offered.getItem() instanceof ItemCodeDevice && getHeldItemOffhand().isEmpty()) {
            if (!world.isRemote) {
                ItemStack carried = offered.copy();
                carried.setCount(1);
                setItemStackToSlot(EntityEquipmentSlot.OFFHAND, carried);
                if (!player.capabilities.isCreativeMode) offered.shrink(1);
            }
            return true;
        }
        return super.processInteract(player, hand);
    }
}
