package dev.stannismod.stellurgy.tile.infrastructure;

import dev.stannismod.stellurgy.api.*;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry.FuelType;
import dev.stannismod.stellurgy.block.BlockTileRedstoneEmitter;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.gui.CommonResources;
import dev.stannismod.stellurgy.libvulpes.interfaces.ILinkableTile;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.libvulpes.items.ItemLinker;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.libvulpes.tile.IMultiblock;
import dev.stannismod.stellurgy.libvulpes.tile.TileInventoriedRFConsumerTank;
import dev.stannismod.stellurgy.libvulpes.util.FluidUtils;
import dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition;
import dev.stannismod.stellurgy.libvulpes.util.INetworkMachine;
import dev.stannismod.stellurgy.libvulpes.util.IconResource;
import dev.stannismod.stellurgy.libvulpes.util.ZUtils.RedstoneState;
import dev.stannismod.stellurgy.libvulpes.util.MachineReach;
import dev.stannismod.stellurgy.tile.TileFluidTank;
import dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.fml.relauncher.Side;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class TileFuelingStation extends TileInventoriedRFConsumerTank implements IModularInventory, IMultiblock, IInfrastructure, ILinkableTile, INetworkMachine, IButtonInventory {

    private EntityRocketBase linkedRocket;
    private HashedBlockPosition masterBlock;
    private ModuleRedstoneOutputButton redstoneControl;
    private RedstoneState state;

    // Tune cadence: Ticks between operations
    private static final int OP_THROTTLE_TICKS = 5;

    // The config's fuel point is 10 mB — the historic unit behind fuelPointsPer10Mb's
    // name. The pour reads the config in points and converts in one place, here.
    private static final int MB_PER_FUEL_POINT = 10;

    // Stop polling after full for current link/fluid
    private boolean fuelingActive = false;

    // Cache last emitted redstone to avoid duplicate updates
    private Boolean lastRs = null;

    // Cache resolved fluids from rocket stats
    private String lastFuelStr = null, lastOxStr = null, lastWorkStr = null;
    private Fluid cachedFuelFluid = null, cachedOxFluid = null, cachedWorkFluid = null;

    public TileFuelingStation() {
        super(1000, 3, 5000);
        masterBlock = new HashedBlockPosition(0, -1, 0);
        redstoneControl = new ModuleRedstoneOutputButton(174, 4, 0, "", this);
        state = RedstoneState.ON;
    }

    private void syncTE() {
        markDirty();
        net.minecraft.block.state.IBlockState s = world.getBlockState(pos);
        world.notifyBlockUpdate(pos, s, s, 3);
    }

    @Override
    public int getMaxLinkDistance() { return 10; }

    // ---- redstone emission with duplicate suppression ----
    private void setRedstoneState(boolean condition) {
        if (world == null || world.isRemote) return;

        if (state == RedstoneState.INVERTED)      condition = !condition;
        else if (state == RedstoneState.OFF)      condition = false;

        if (lastRs != null && lastRs == condition) return;
        lastRs = condition;

        net.minecraft.block.state.IBlockState s = world.getBlockState(pos);
        if (StellurgyBlocks.blockFuelingStation instanceof BlockTileRedstoneEmitter) {
            ((BlockTileRedstoneEmitter) StellurgyBlocks.blockFuelingStation)
                    .setRedstoneState(world, s, pos, condition);
        }
        markDirty();
    }


    // ---- small cache to avoid repeated FluidRegistry lookups per tick ----
    private void refreshFluidCachesIfNeeded() {
        if (linkedRocket == null || linkedRocket.stats == null) return;
        String f = linkedRocket.stats.getFuelFluid();
        String o = linkedRocket.stats.getOxidizerFluid();
        String w = linkedRocket.stats.getWorkingFluid();

        if (!Objects.equals(f, lastFuelStr)) {
            lastFuelStr = f;
            cachedFuelFluid = (f == null || "null".equals(f) || f.isEmpty()) ? null : FluidRegistry.getFluid(f);
        }
        if (!Objects.equals(o, lastOxStr)) {
            lastOxStr = o;
            cachedOxFluid = (o == null || "null".equals(o) || o.isEmpty()) ? null : FluidRegistry.getFluid(o);
        }
        if (!Objects.equals(w, lastWorkStr)) {
            lastWorkStr = w;
            cachedWorkFluid = (w == null || "null".equals(w) || w.isEmpty()) ? null : FluidRegistry.getFluid(w);
        }
    }

    private boolean isStationFluidForThisRocket(Fluid current) {
        refreshFluidCachesIfNeeded();
        if (current == null || linkedRocket == null) return false;

        // --- compare by fluid name, not by instance ---
        final String currentName = current.getName();

        // If a specific fluid was already chosen, match directly by name.
        if (lastFuelStr != null && !"null".equals(lastFuelStr) && !lastFuelStr.isEmpty() && currentName.equals(lastFuelStr)) {
            return true;
        }
        if (lastOxStr != null && !"null".equals(lastOxStr) && !lastOxStr.isEmpty() && currentName.equals(lastOxStr)) {
            return true;
        }
        if (lastWorkStr != null && !"null".equals(lastWorkStr) && !lastWorkStr.isEmpty() && currentName.equals(lastWorkStr)) {
            return true;
        }

        // Allow first-time lock-in when rocket hasn't chosen a fluid yet,
        // but DOES have capacity for the corresponding tank and "current" is valid for that type.
        if ("null".equals(linkedRocket.stats.getFuelFluid())) {
            if ((linkedRocket.getFuelCapacity(FuelType.LIQUID_MONOPROPELLANT) > 0 &&
                FuelRegistry.instance.isFuel(FuelType.LIQUID_MONOPROPELLANT, current)) ||
                (linkedRocket.getFuelCapacity(FuelType.LIQUID_BIPROPELLANT) > 0 &&
                FuelRegistry.instance.isFuel(FuelType.LIQUID_BIPROPELLANT, current))) {
                return true;
            }
        }

        if ("null".equals(linkedRocket.stats.getOxidizerFluid())) {
            if (linkedRocket.getFuelCapacity(FuelType.LIQUID_OXIDIZER) > 0 &&
                FuelRegistry.instance.isFuel(FuelType.LIQUID_OXIDIZER, current)) {
                return true;
            }
        }

        if ("null".equals(linkedRocket.stats.getWorkingFluid())) {
            if (linkedRocket.getFuelCapacity(FuelType.NUCLEAR_WORKING_FLUID) > 0 &&
                FuelRegistry.instance.isFuel(FuelType.NUCLEAR_WORKING_FLUID, current)) {
                return true;
            }
        }

        return false;
    }


    @Override
    public void update() {
        if (world.isRemote) return;

        // Lightweight bucket poll every 10 ticks (automation/hoppers)
        if ((world.getTotalWorldTime() % 10L) == 0L) {
            ItemStack in = inventory.getStackInSlot(0);
            if (!in.isEmpty() && useBucket(0, in)) {
                syncTE(); // only when something actually changed
            }
        }

        // Depot pull, on the pour's own cadence and ahead of the RF gate: it feeds the
        // internal buffer so the existing arm/power/redstone machinery needs no changes.
        // Runs only while a rocket is linked; pullDepotShortfall itself refuses to move
        // anything the linked rocket cannot use right now.
        if (linkedRocket != null && (world.getTotalWorldTime() % OP_THROTTLE_TICKS) == 0L) {
            pullDepotShortfall(pourStepMb());
        }

        super.update(); // IMPORTANT: preserve parent RF/ticking pipeline
    }


    @Override
    public void performFunction() {
        if (world.isRemote) return; // server-only

        if (!fuelingActive) {
            FluidStack fs = tank.getFluid();
            boolean relevant = false, room = false;

            if (linkedRocket != null && fs != null) {
                Fluid f = fs.getFluid();
                // relevant if this fluid matches what this rocket can actually use
                relevant = isStationFluidForThisRocket(f);
                // room if the matching logical tank has capacity
                room = relevant && canRocketFitFluid(f);
            }

            setRedstoneState(relevant && !room); // emit when relevant but full
            fuelingActive = room;                // arm when relevant and there’s room
            if (!fuelingActive) return;
        }

        // from here: only do rocket-facing work when it's worth it...
        if (linkedRocket == null) {
            fuelingActive = false;
            setRedstoneState(false);
            return;
        }

        // Stop all work once full (until unlink/relink)
        if (!fuelingActive) {
            FluidStack fs = tank.getFluid();
            if (fs != null && canRocketFitFluid(fs.getFluid())) {
                fuelingActive = true;   // resume fueling after reload
                // don’t run expensive work this tick; we’ll catch it on the next throttled pass
            } else {
                // already full or no relevant fluid — keep RS accurate
                setRedstoneState(fs != null && isStationFluidForThisRocket(fs.getFluid())   && !canRocketFitFluid(fs.getFluid()));
            }
            return;
        }

        // Throttle only the expensive fueling/redstone path
        if ((world.getTotalWorldTime() % OP_THROTTLE_TICKS) != 0L) return;

        FluidStack currentFluidStack = tank.getFluid();
        if (currentFluidStack == null) {
            // No fluid to offer; keep fuelingActive so we’ll retry when fluid arrives
            setRedstoneState(false);
            return;
        }

        final Fluid currentFluid = currentFluidStack.getFluid();

        // Lock rocket to specific fluids if unset — never to one its engines cannot burn
        if (!linkedRocket.acceptsPropellant(currentFluid)) {
            setRedstoneState(false);
            fuelingActive = false;
            return;
        }
        if ("null".equals(linkedRocket.stats.getFuelFluid())) {
            if ((FuelRegistry.instance.isFuel(FuelType.LIQUID_MONOPROPELLANT, currentFluid) && linkedRocket.getFuelCapacity(FuelType.LIQUID_MONOPROPELLANT) > 0)
             || (FuelRegistry.instance.isFuel(FuelType.LIQUID_BIPROPELLANT, currentFluid) && linkedRocket.getFuelCapacity(FuelType.LIQUID_BIPROPELLANT) > 0)) {
                linkedRocket.stats.setFuelFluid(currentFluid.getName());
            }
        }
        if ("null".equals(linkedRocket.stats.getOxidizerFluid())) {
            if (FuelRegistry.instance.isFuel(FuelType.LIQUID_OXIDIZER, currentFluid)) {
                linkedRocket.stats.setOxidizerFluid(currentFluid.getName());
            }
        }
        if ("null".equals(linkedRocket.stats.getWorkingFluid())) {
            if (FuelRegistry.instance.isFuel(FuelType.NUCLEAR_WORKING_FLUID, currentFluid)) {
                linkedRocket.stats.setWorkingFluid(currentFluid.getName());
            }
        }

        // Update caches after potential stat change
        refreshFluidCachesIfNeeded();

        // If station fluid isn't relevant for this rocket, we can't help
        if (!isStationFluidForThisRocket(currentFluid)) {
            setRedstoneState(false);
            fuelingActive = false;    // go fully idle if station fluid not relevant
            return;
        }

        if (!canRocketFitFluid(currentFluid)) {
            setRedstoneState(true);
            fuelingActive = false;  // early-return above- next pass
            markDirty();
            return;
        }

        // Determine which tank to fill
        final FuelType typeToFill;
        if (FuelRegistry.instance.isFuel(FuelType.LIQUID_OXIDIZER, currentFluid)
            && linkedRocket.getFuelCapacity(FuelType.LIQUID_OXIDIZER) > linkedRocket.getFuelAmount(FuelType.LIQUID_OXIDIZER)) {
            typeToFill = FuelType.LIQUID_OXIDIZER;

        } else if (FuelRegistry.instance.isFuel(FuelType.LIQUID_BIPROPELLANT, currentFluid)
            && linkedRocket.getFuelCapacity(FuelType.LIQUID_BIPROPELLANT) > linkedRocket.getFuelAmount(FuelType.LIQUID_BIPROPELLANT)) {
            typeToFill = FuelType.LIQUID_BIPROPELLANT;

        } else if (FuelRegistry.instance.isFuel(FuelType.LIQUID_MONOPROPELLANT, currentFluid)
            && linkedRocket.getFuelCapacity(FuelType.LIQUID_MONOPROPELLANT) > linkedRocket.getFuelAmount(FuelType.LIQUID_MONOPROPELLANT)) {
            typeToFill = FuelType.LIQUID_MONOPROPELLANT;

        } else if (FuelRegistry.instance.isFuel(FuelType.NUCLEAR_WORKING_FLUID, currentFluid)
            && linkedRocket.getFuelCapacity(FuelType.NUCLEAR_WORKING_FLUID) > linkedRocket.getFuelAmount(FuelType.NUCLEAR_WORKING_FLUID)) {
            typeToFill = FuelType.NUCLEAR_WORKING_FLUID;

        } else {
            // not relevant or no room
            setRedstoneState(false);
            fuelingActive = false;
            return;
        }

        // Bounded transfer scaled by throttle; drain exactly the delta that actually landed
        int toOffer = Math.min(pourStepMb(), tank.getFluidAmount());
        if (toOffer > 0) {
            final int before = linkedRocket.getFuelAmount(typeToFill);
            final int ret    = linkedRocket.addFuelAmount(typeToFill, toOffer);

            // Be robust to either contract:
            //  - if ret == new total -> delta = ret - before
            //  - if ret == accepted  -> delta = ret (clamped to toOffer)
            int delta = Math.max(0, ret - before);
            if (delta == 0) {
                // Assume ret is "accepted amount"
                delta = Math.min(toOffer, Math.max(0, ret));
            }

            if (delta > 0) {
                tank.drain(delta, true);
            }
        }


        // Re-evaluate full; if full now, stop within this link
        boolean fullNow = !canRocketFitFluid(currentFluid);
        setRedstoneState(fullNow);
        if (fullNow) {
            fuelingActive = false;
            markDirty();
        }
    }

    @Override
    public int getPowerPerOperation() {
        return 30;
    }

    /** One throttled pour pass, in mB: fuelPointsPer10Mb fuel points (10 mB each) per
     * tick, gathered over the throttle width. The default 25 is 250 mB/tick. */
    private int pourStepMb() {
        return StellurgyConfiguration.getCurrentConfig().fuelPointsPer10Mb * MB_PER_FUEL_POINT * OP_THROTTLE_TICKS;
    }

    /**
     * Depot pull (rulings 2026-12-13, 2026-12-14): while the internal buffer cannot cover one pour
     * step, drain the shortfall from liquidtank columns orthogonally adjacent to the
     * station, so a linked rocket's fuelling is bounded by the depot, not by the buffer's
     * own capacity. Moves only fluid the linked rocket accepts and still has room for,
     * only into an empty or same-fluid buffer, and only the shortfall, itself capped at the
     * craft's remaining room — a station whose
     * pour cannot use the fluid never drains its depot. The adjacent tank is the column's
     * mouth (columns drain top-down), and any excess the buffer cannot take is handed
     * back, so depot fluid is never destroyed. Free by pipe parity: the RF-priced
     * operation is the rocket-facing pour, not this move.
     */
    private void pullDepotShortfall(int pourStepMb) {
        FluidStack own = tank.getFluid();
        int shortfall = pourStepMb - (own != null ? own.amount : 0);
        if (shortfall <= 0) return;

        int moved = 0;
        for (EnumFacing side : EnumFacing.VALUES) {
            if (shortfall <= 0) break;
            TileEntity tile = world.getTileEntity(pos.offset(side));
            if (!(tile instanceof TileFluidTank)) continue;
            TileFluidTank column = (TileFluidTank) tile;

            FluidStack contents = column.getOwnContentsCopy();
            if (contents == null || contents.amount <= 0) continue;
            Fluid fluid = contents.getFluid();
            if (own != null && own.getFluid() != fluid) continue;
            if (!linkedRocket.acceptsPropellant(fluid)) continue;
            if (!isStationFluidForThisRocket(fluid) || !canRocketFitFluid(fluid)) continue;

            // Cap the request at the craft's remaining room beyond what the buffer already holds:
            // the depot must lose exactly the craft's fill. Without the cap, a craft whose fills
            // run off the step grid — a column member's 250 mB tail leaves every boundary pour
            // short — strands the final step's difference in the station's buffer (measured:
            // 1,000 mB staged on a 280,000 mB craft, four member tails plus one partial step).
            int roomPastBuffer = rocketRoomForFluid(fluid) - (own != null ? own.amount : 0);
            int request = Math.min(shortfall, Math.max(0, roomPastBuffer));
            if (request <= 0) continue;

            FluidStack pulled = column.drain(new FluidStack(fluid, request), true);
            if (pulled == null || pulled.amount <= 0) continue;
            int filled = fill(pulled, true);
            moved += filled;
            shortfall -= filled;
            if (filled < pulled.amount) {
                // the buffer filled mid-pull: hand the excess back to the column
                column.fill(new FluidStack(fluid, pulled.amount - filled), true);
            }
        }
        if (moved > 0) syncTE();
    }


    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, getBlockMetadata(), getUpdateTag());
    }

    @Override
    public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity pkt) {
        handleUpdateTag(pkt.getNbtCompound());
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        return writeToNBT(new NBTTagCompound());
    }

    @Override
    public boolean canPerformFunction() {
        if (world.isRemote) return false;
        if (linkedRocket == null) return false;

        FluidStack fs = tank.getFluid();
        if (fs == null || fs.amount <= 9) return false;

        // Only draw power when the rocket can actually take this fluid
        return canRocketFitFluid(fs.getFluid());
    }

    @Override
    public boolean canFill(Fluid fluid) {
        if (fluid == null) return false;
        return FuelRegistry.instance.isFuel(FuelType.LIQUID_MONOPROPELLANT, fluid)
            || FuelRegistry.instance.isFuel(FuelType.NUCLEAR_WORKING_FLUID, fluid)
            || FuelRegistry.instance.isFuel(FuelType.LIQUID_BIPROPELLANT, fluid)
            || FuelRegistry.instance.isFuel(FuelType.LIQUID_OXIDIZER, fluid);
    }

    /**
     * @param fluid the fluid to check whether the rocket has space for it
     * @return boolean on whether the rocket can accept the fluid
     */
    private boolean canRocketFitFluid(Fluid f) {
        return rocketRoomForFluid(f) > 0;
    }

    /** The linked rocket's remaining room, in mB, for the fuel type a pour of this fluid would
     *  fill: the first type the fluid qualifies for that still has room, in the pour's own
     *  selection order. 0 when the rocket accepts none of it or is already full. */
    private int rocketRoomForFluid(Fluid f) {
        if (f == null || linkedRocket == null) return 0;
        // A propellant the rocket's engines cannot burn is not offered at all (C10 STAT-32).
        if (!linkedRocket.acceptsPropellant(f)) return 0;

        if (FuelRegistry.instance.isFuel(FuelType.LIQUID_OXIDIZER, f)) {
            int room = linkedRocket.getFuelCapacity(FuelType.LIQUID_OXIDIZER) - linkedRocket.getFuelAmount(FuelType.LIQUID_OXIDIZER);
            if (room > 0) return room;
        }
        if (FuelRegistry.instance.isFuel(FuelType.LIQUID_BIPROPELLANT, f)) {
            int room = linkedRocket.getFuelCapacity(FuelType.LIQUID_BIPROPELLANT) - linkedRocket.getFuelAmount(FuelType.LIQUID_BIPROPELLANT);
            if (room > 0) return room;
        }
        if (FuelRegistry.instance.isFuel(FuelType.LIQUID_MONOPROPELLANT, f)) {
            int room = linkedRocket.getFuelCapacity(FuelType.LIQUID_MONOPROPELLANT) - linkedRocket.getFuelAmount(FuelType.LIQUID_MONOPROPELLANT);
            if (room > 0) return room;
        }
        if (FuelRegistry.instance.isFuel(FuelType.NUCLEAR_WORKING_FLUID, f)) {
            int room = linkedRocket.getFuelCapacity(FuelType.NUCLEAR_WORKING_FLUID) - linkedRocket.getFuelAmount(FuelType.NUCLEAR_WORKING_FLUID);
            if (room > 0) return room;
        }
        return 0;
    }

    @Override
    public String getModularInventoryName() {
        return StellurgyBlocks.blockFuelingStation.getLocalizedName();
    }

    // keep original claim of custom name, but return non-null to avoid GUI NPEs
    @Override
    public boolean hasCustomName() { return true; }

    @Override
    public String getName() {
        return StellurgyBlocks.blockFuelingStation.getLocalizedName();
    }

    @Override
    public void setInventorySlotContents(int slot, @Nonnull ItemStack stack) {
        super.setInventorySlotContents(slot, stack);
        if (!world.isRemote) {
            boolean changed = false;
            while (useBucket(0, getStackInSlot(0))) changed = true; // drain all at once
            if (changed) syncTE();  // one sync if anything changed
        }
    }

    /**
     * Handles internal bucket tank interaction
     *
     * @param slot  integer slot to insert into
     * @param stack the itemstack to work fluid handling on
     * @return boolean on whether the fluid stack was successfully filled from or not, returns false if the stack cannot be extracted from or has no fluid left
     */
    private boolean useBucket(int slot, @Nonnull ItemStack stack) {
        return FluidUtils.attemptDrainContainerIInv(inventory, tank, stack, 0, 1);
    }


    @Override
    public boolean isItemValidForSlot(int slot, @Nonnull ItemStack stack) {
        if (!stack.hasCapability(CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY, EnumFacing.UP)) return false;
        IFluidHandler cap = stack.getCapability(CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY, EnumFacing.UP);
        if (cap == null) return false;
        IFluidTankProperties[] props = cap.getTankProperties();
        if (props == null || props.length == 0) return false;
        FluidStack fstack = props[0].getContents();
        return fstack != null && canFill(fstack.getFluid());
    }

    @Override
    public void unlinkRocket() {
        this.linkedRocket = null;
        this.fuelingActive = false;
        this.lastRs = null;
        lastFuelStr = lastOxStr = lastWorkStr = null;
        cachedFuelFluid = cachedOxFluid = cachedWorkFluid = null;
        ((BlockTileRedstoneEmitter) StellurgyBlocks.blockFuelingStation)
            .setRedstoneState(world, world.getBlockState(pos), pos, false);
        markDirty();
    }

    @Override
    public boolean disconnectOnLiftOff() { return true; }

    @Override
    public boolean linkRocket(EntityRocketBase rocket) {
        this.linkedRocket = rocket;
        this.lastRs = null;
        refreshFluidCachesIfNeeded();

        boolean room = false;

        if (tank.getFluid() != null) {
            Fluid f = tank.getFluid().getFluid();
            boolean relevant = isStationFluidForThisRocket(f);
            room = relevant && canRocketFitFluid(f);
            setRedstoneState(relevant && !room);
        } else {
            setRedstoneState(false);
        }

        // Arm fueling only if there’s actually room for the current fluid
        this.fuelingActive = room;

        syncTE();
        return true;
    }

    @Override
    public boolean onLinkStart(@Nonnull ItemStack item, TileEntity entity,
                               EntityPlayer player, World world) {

        ItemLinker.setMasterCoords(item, pos);

        if (this.linkedRocket != null) {
            this.linkedRocket.unlinkInfrastructure(this);
            this.unlinkRocket();
        }

        if (player.world.isRemote)
            Minecraft.getMinecraft().ingameGUI.getChatGUI().printChatMessage(
                new TextComponentString(LibVulpes.proxy.getLocalizedString("msg.fuelingStation.link") +
                    ": " + this.pos.getX() + " " + this.pos.getY() + " " + this.pos.getZ()));
        return true;
    }

    @Override
    public void invalidate() {
        super.invalidate();
        if (getMasterBlock() instanceof TileRocketAssemblingMachine)
            ((TileRocketAssemblingMachine)getMasterBlock()).removeConnectedInfrastructure(this);

        if (linkedRocket != null)
            linkedRocket.unlinkInfrastructure(this);

        // Clear caches
        lastFuelStr = lastOxStr = lastWorkStr = null;
        cachedFuelFluid = cachedOxFluid = cachedWorkFluid = null;
        lastRs = null;
        fuelingActive = false;

        if (world != null && StellurgyBlocks.blockFuelingStation instanceof BlockTileRedstoneEmitter) {
            ((BlockTileRedstoneEmitter) StellurgyBlocks.blockFuelingStation)
                    .setRedstoneState(world, world.getBlockState(pos), pos, false);
        }

        markDirty();
    }

    @Override
    public boolean onLinkComplete(@Nonnull ItemStack item, TileEntity entity,
                                  EntityPlayer player, World world) {
        if (player.world.isRemote)
            Minecraft.getMinecraft().ingameGUI.getChatGUI().printChatMessage(
                new TextComponentTranslation("msg.linker.error.firstMachine"));
        return false;
    }

    @Override
    @Nonnull
    public int[] getSlotsForFace(EnumFacing side) {
        if (side == EnumFacing.DOWN)
            return new int[]{1};
        return new int[]{0};
    }

    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        List<ModuleBase> list = new ArrayList<>();

        list.add(new ModulePower(156, 12, this));
        list.add(new ModuleSlotArray(45, 18, this, 0, 1));
        list.add(new ModuleSlotArray(45, 54, this, 1, 2));
        list.add(redstoneControl);

        if (world.isRemote)
            list.add(new ModuleImage(44, 35, new IconResource(194, 0, 18, 18, CommonResources.genericBackground)));
        list.add(new ModuleLiquidIndicator(27, 18, this));

        return list;
    }

    @Override
    public boolean canBeUsedBy(EntityPlayer player) {
        return MachineReach.reaches(player, this);
    }

    @Override
    public boolean canInteractWithContainer(EntityPlayer entity) {
        return canBeUsedBy(entity);
    }

    @Override
    public boolean linkMission(IMission mission) { return false; }

    @Override
    public void unlinkMission() { }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        nbt.setByte("redstoneState", (byte) state.ordinal());
        if (hasMaster()) {
            nbt.setIntArray("masterPos", new int[]{masterBlock.x, masterBlock.y, masterBlock.z});
        }
        // fuelingActive not persisted on purpose to match original continuous behavior after reload
        return nbt;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        state = RedstoneState.values()[nbt.getByte("redstoneState")];
        redstoneControl.setRedstoneState(state);

        if (nbt.hasKey("masterPos")) {
            int[] pos = nbt.getIntArray("masterPos");
            setMasterBlock(new BlockPos(pos[0], pos[1], pos[2]));
        }
        // lastRs/fuelingActive intentionally not restored; link events will reset as needed
    }

    @Override
    public boolean hasMaster() { return masterBlock.y > -1; }

    @Override
    public TileEntity getMasterBlock() {
        return world.getTileEntity(new BlockPos(masterBlock.x, masterBlock.y, masterBlock.z));
    }

    @Override
    public void setMasterBlock(BlockPos pos) { masterBlock = new HashedBlockPosition(pos); }

    @Override
    public void setComplete(BlockPos pos) { }

    @Override
    public void setIncomplete() { masterBlock.y = -1; }

    public boolean canRenderConnection() { return true; }

    @Override
    public void onInventoryButtonPressed(int buttonId) {
        state = redstoneControl.getState();
        PacketHandler.sendToServer(new PacketMachine(this, (byte) 0));
    }

    @Override
    public void writeDataToNetwork(ByteBuf out, byte id) {
        out.writeByte(state.ordinal());
    }

    @Override
    public void readDataFromNetwork(ByteBuf in, byte packetId, NBTTagCompound nbt) {
        nbt.setByte("state", in.readByte());
    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id, NBTTagCompound nbt) {
        state = RedstoneState.values()[nbt.getByte("state")];
        markDirty();
        if (side == Side.SERVER && linkedRocket != null) {
            FluidStack fs = tank.getFluid();
            if (fs == null) { setRedstoneState(false); return; }
            Fluid f = fs.getFluid();
            boolean relevant = isStationFluidForThisRocket(f);
            boolean room = relevant && canRocketFitFluid(f);
            setRedstoneState(relevant && !room);
        }
    }


    @Override
    public void onLoad() {
        if (world.isRemote) return;
        lastRs = null; // allow first emit
        refreshFluidCachesIfNeeded();

        boolean emit = false;
        if (linkedRocket != null) {
            FluidStack fs = tank.getFluid();
            if (fs != null) {
                Fluid f = fs.getFluid();
                emit = isStationFluidForThisRocket(f) && !canRocketFitFluid(f);
                // also re-arm fueling if we actually can fit
                if (!emit && isStationFluidForThisRocket(f) && canRocketFitFluid(f)) {
                    fuelingActive = true;
                }
            }
        }
        setRedstoneState(emit);
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        if (world == null || world.isRemote) return;

        // Clear caches
        lastFuelStr = lastOxStr = lastWorkStr = null;
        cachedFuelFluid = cachedOxFluid = cachedWorkFluid = null;
        lastRs = null;
        fuelingActive = false;
        if (StellurgyBlocks.blockFuelingStation instanceof BlockTileRedstoneEmitter) {
            ((BlockTileRedstoneEmitter) StellurgyBlocks.blockFuelingStation)
                    .setRedstoneState(world, world.getBlockState(pos), pos, false);
        }
        markDirty();
    }

    @Override
    public boolean isEmpty() { return inventory.isEmpty(); }
}
