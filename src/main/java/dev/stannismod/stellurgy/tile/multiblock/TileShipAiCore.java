package dev.stannismod.stellurgy.tile.multiblock;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks;
import dev.stannismod.stellurgy.libvulpes.block.BlockMeta;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.ship.driver.DriverOrders;
import dev.stannismod.stellurgy.ship.driver.FlightComputerLinked;
import dev.stannismod.stellurgy.ship.driver.ShipControlStations;
import dev.stannismod.stellurgy.ship.guidance.MotionIntent;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.EnergyStorage;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** A loaded physical host. Behaviour policy receives orders(), not this tile or its world. */
public class TileShipAiCore extends TileMultiBlock implements ITickable, FlightComputerLinked,
        IModularInventory, IDataSync {
    private BlockPos computerOffset;
    private long paidTick = Long.MIN_VALUE;
    private final DriverOrders orders = this::issueMotion;
    private final CoreBattery battery = new CoreBattery();
    private int shownEnergy, shownCapacity, shownState, received;
    private int shownBrainState;
    private final dev.stannismod.stellurgy.ship.driver.DecisionBrain decisionBrain =
            new dev.stannismod.stellurgy.ship.driver.DecisionBrain();

    public dev.stannismod.stellurgy.ship.driver.DecisionBrain decisionBrain() { return decisionBrain; }

    private final class CoreBattery extends EnergyStorage {
        CoreBattery() {
            super(StellurgyConfiguration.getCurrentConfig().shipAiCoreCapacityFE);
        }

        void restore(int stored) {
            energy = Math.max(0, Math.min(capacity, stored));
        }

        @Override
        public int receiveEnergy(int amount, boolean simulate) {
            int received = super.receiveEnergy(amount, simulate);
            if (!simulate && received != 0) markDirty();
            return received;
        }

        @Override
        public int extractEnergy(int amount, boolean simulate) {
            int extracted = super.extractEnergy(amount, simulate);
            if (!simulate && extracted != 0) markDirty();
            return extracted;
        }
    }

    @Override
    public Object[][][] getStructure() {
        return new Object[][][]{{{'c', new BlockMeta(LibVulpesBlocks.blockStructureBlock),
                new BlockMeta(LibVulpesBlocks.blockStructureBlock)}}};
    }

    @Override
    public void linkToFlightComputer(BlockPos computer) {
        computerOffset = computer == null ? null : computer.subtract(pos);
        if (world != null && !world.isRemote && computer != null) {
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(computer);
            if (tile instanceof TileAdvancedFlightComputer) {
                ((TileAdvancedFlightComputer) tile).controlStations().register(pos);
            }
        }
        markDirty();
    }

    @Override
    public BlockPos getFlightComputerPos() {
        return computerOffset == null ? null : pos.add(computerOffset);
    }

    public TileAdvancedFlightComputer computer() {
        return ShipControlStations.resolve(world, pos, getFlightComputerPos());
    }

    public DriverOrders orders() {
        return orders;
    }

    private int operatingFEPerTick() {
        return StellurgyConfiguration.getCurrentConfig().shipAiCoreOperatingFEPerTick;
    }

    /** Its own power state, without recursive arbitration against another core. */
    public boolean hasStationPower() {
        return world != null && !world.isRemote && !isInvalid() && isComplete() && computer() != null
                && world.getTileEntity(pos) == this
                && (paidTick == world.getTotalWorldTime() || battery.getEnergyStored() >= operatingFEPerTick());
    }

    /** 0: incomplete; 1: not linked/loaded; 2: no power; 3: occupied; 4: unobserved; 5: ready. */
    private int status() {
        if (!isComplete()) return 0;
        TileAdvancedFlightComputer computer = computer();
        if (computer == null) return 1;
        if (!hasStationPower()) return 2;
        java.util.Optional<String> refusal = computer.controlStations().refusalFor(pos);
        if (refusal.isPresent()) return "msg.shipdriver.unobserved".equals(refusal.get()) ? 4 : 3;
        return 5;
    }

    private boolean payForThisTick() {
        if (status() != 5) return false;
        long now = world.getTotalWorldTime();
        if (paidTick != now) {
            int cost = operatingFEPerTick();
            if (battery.extractEnergy(cost, true) != cost) return false;
            battery.extractEnergy(cost, false);
            paidTick = now;
        }
        return true;
    }

    private boolean issueMotion(MotionIntent intent) {
        if (intent == null) return false;
        TileAdvancedFlightComputer computer = computer();
        if (computer == null || computer.commandWriter(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION)
                != dev.stannismod.stellurgy.api.sensor.OrderProvenance.AUTONOMOUS || !payForThisTick()) return false;
        return computer.submitCommand(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION,
                dev.stannismod.stellurgy.api.sensor.OrderProvenance.AUTONOMOUS, () -> computer.issueMotion(intent));
    }

    public boolean isOperational() {
        return status() == 5;
    }

    @Override
    public void update() {
        if (world.isRemote) return;
        if (timeAlive == 0) {
            if (isComplete()) {
                attemptCompleteStructure(world.getBlockState(pos));
                // A part chunk absent from memory is not a verdict: the re-bind is not consumed
                // and re-asks on a later tick, once the walk can see every cell.
                if (!partChunkAbsent) timeAlive = 1;
            } else {
                timeAlive = 1;
            }
        }
        payForThisTick();
        decisionBrain.update(world, computer(), this::isOperational, orders, "core:" + pos);
    }

    @Override public void onChunkUnload() {
        decisionBrain.suspend();
        super.onChunkUnload();
    }

    @Override public void invalidate() {
        decisionBrain.suspend();
        super.invalidate();
    }

    @Override
    public boolean hasCapability(Capability<?> capability, @Nullable EnumFacing facing) {
        return capability == CapabilityEnergy.ENERGY || super.hasCapability(capability, facing);
    }

    @Nullable
    @Override
    public <T> T getCapability(Capability<T> capability, @Nullable EnumFacing facing) {
        return capability == CapabilityEnergy.ENERGY ? CapabilityEnergy.ENERGY.cast(battery)
                : super.getCapability(capability, facing);
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        tag.setInteger("aiCoreEnergy", battery.getEnergyStored());
        tag.setBoolean("afcLinked", computerOffset != null);
        if (computerOffset != null) tag.setLong("afcOffset", computerOffset.toLong());
        decisionBrain.write(tag);
        return tag;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        battery.restore(tag.getInteger("aiCoreEnergy"));
        computerOffset = tag.getBoolean("afcLinked") ? BlockPos.fromLong(tag.getLong("afcOffset")) : null;
        paidTick = Long.MIN_VALUE;
        decisionBrain.read(tag);
    }

    @Override
    public List<ModuleBase> getModules(int id, EntityPlayer player) {
        List<ModuleBase> modules = new ArrayList<>();
        for (int word = 0; word < 6; word++) modules.add(new ModuleSync(word, this));
        modules.add(new ModuleText(8, 20, "", 0x303030) {
            @Override
            @SideOnly(Side.CLIENT)
            public void renderBackground(GuiContainer gui, int x, int y, int mouseX, int mouseY, FontRenderer font) {
                if (received != 63) setText(I18n.format("msg.shipdriver.waiting"));
                else setText(I18n.format("msg.shipdriver.coreState." + shownState) + "\n"
                        + I18n.format("msg.shipdriver.energy", shownEnergy) + "\n"
                        + I18n.format("msg.shipdriver.capacity", shownCapacity) + "\n"
                        + I18n.format("msg.decision.brain." + shownBrainState));
                super.renderBackground(gui, x, y, mouseX, mouseY, font);
            }
        });
        return modules;
    }

    @Override
    public int getData(int id) {
        if (id == 5) return decisionBrain.status().ordinal();
        if (id == 4) return status();
        int value = id < 2 ? battery.getEnergyStored() : battery.getMaxEnergyStored();
        return (value >>> ((id % 2) * 16)) & 0xffff;
    }

    @Override
    public void setData(int id, int value) {
        received |= 1 << id;
        if (id == 4) shownState = value;
        else if (id == 5) shownBrainState = value;
        else if (id == 0) shownEnergy = (shownEnergy & 0xffff0000) | (value & 0xffff);
        else if (id == 1) shownEnergy = (shownEnergy & 0xffff) | ((value & 0xffff) << 16);
        else if (id == 2) shownCapacity = (shownCapacity & 0xffff0000) | (value & 0xffff);
        else if (id == 3) shownCapacity = (shownCapacity & 0xffff) | ((value & 0xffff) << 16);
    }

    @Override
    public String getModularInventoryName() {
        return "tile.shipAiCore.name";
    }

    @Override
    public String getMachineName() {
        return dev.stannismod.stellurgy.api.StellurgyBlocks.blockShipAiCore.getLocalizedName();
    }

    @Override
    public boolean canInteractWithContainer(EntityPlayer player) {
        return dev.stannismod.stellurgy.libvulpes.util.MachineReach.reaches(player, this);
    }
}
