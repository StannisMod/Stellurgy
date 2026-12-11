package dev.stannismod.stellurgy.tile.satellite;

import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.api.StellurgyItems;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.inventory.TextureResources;
import dev.stannismod.stellurgy.item.*;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.client.util.ProgressBarImage;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.libvulpes.util.EmbeddedInventory;
import dev.stannismod.stellurgy.satellite.SatelliteAssembly;
import dev.stannismod.stellurgy.tile.heat.TileWasteHeatPowerConsumer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.LinkedList;
import java.util.List;

public class TileSatelliteBuilder extends TileWasteHeatPowerConsumer implements IModularInventory, IInventory, ISidedInventory, IButtonInventory {

    /** Effectively final, process lifetime: built once at class initialisation. */
    public static final Object[][][] structure = new Object[][][]{
            {{'c'}},
            {{'P'}}
    };
    private static final byte primaryFunctionSlot = 0;
    //Slot 0: Main satellite device
    //Slot 1 -> 6: Other functional pieces
    //Slot 7: output
    //Slot 8: chip printing slot
    //Slot 9: chip duping slot
    //Slot 10: temp holding space (Inaccessible)
    private static final byte modularFunctionSlotEnd = 6;
    private static final byte outputSlot = 7;
    private static final byte chipSlot = 8;
    private static final byte chipCopySlot = 9;
    private static final byte holdingSlot = 10;
    private static final byte chassisSlot = 11;
    private static final byte PREPARATION_REQUEST = 112;
    private NBTTagCompound preparation;
    private long preparationRevision;
    private long preparationRequest;
    EmbeddedInventory inventory;

    public enum Readiness { BUSY, NO_CHASSIS, NO_PRIMARY, NO_POWER, UNKNOWN_FUNCTION, NO_CONTROLLER, READY }

    public TileSatelliteBuilder() {
        inventory = new EmbeddedInventory(5);
        powerPerTick = 10;
    }

    @Override
    public Object[][][] getStructure() {
        return structure;
    }

    @Override
    protected void processComplete() {
        super.processComplete();
        setInventorySlotContents(outputSlot, removeStackFromSlot(holdingSlot));
    }

    public boolean canAssembleSatellite() {
        return readiness() == Readiness.READY;
    }

    /** The same physical-admission decision used by Build; it does not predict an expedition. */
    public Readiness readiness() {
        if (!getStackInSlot(holdingSlot).isEmpty() || !getStackInSlot(outputSlot).isEmpty()) return Readiness.BUSY;
        if (!(getStackInSlot(chassisSlot).getItem() instanceof ItemSatellite)) return Readiness.NO_CHASSIS;
        SatelliteProperties primary = SatelliteRegistry.getSatelliteProperty(getStackInSlot(primaryFunctionSlot));
        if (primary == null || !SatelliteProperties.Property.MAIN.isOfType(primary.getPropertyFlag())) return Readiness.NO_PRIMARY;

        boolean hasPowerGeneration = false;
        //First make sure everything is a satellite part, and check to see if satellite has any power generation
        for (int i = primaryFunctionSlot; i <= modularFunctionSlotEnd; i++) {
            ItemStack stack = getStackInSlot(i);
            if (!stack.isEmpty() && SatelliteRegistry.getSatelliteProperty(stack) != null && SatelliteRegistry.getSatelliteProperty(stack).getPropertyFlag() == SatelliteProperties.Property.POWER_GEN.getFlag() && SatelliteRegistry.getSatelliteProperty(stack).getPowerGeneration() > 0)
                hasPowerGeneration = true;
        }

        if (!hasPowerGeneration) return Readiness.NO_POWER;

        String satType = SatelliteRegistry.getSatelliteProperty(getStackInSlot(primaryFunctionSlot)).getSatelliteType();
        SatelliteBase sat = SatelliteRegistry.getNewSatellite(satType);

        // Core part's type has an item property but no registered satellite class
        // (add-on / registration-order gap): reject the build rather than dereference
        // the null. Mirrors the null guards in createFromNBT / ItemSatellite.
        if (sat == null) return Readiness.UNKNOWN_FUNCTION;

        return sat.isAcceptableControllerItemStack(getStackInSlot(chipSlot)) ? Readiness.READY : Readiness.NO_CONTROLLER;
    }

    public java.util.Optional<NBTTagCompound> preparationSnapshot() {
        return preparation == null ? java.util.Optional.empty() : java.util.Optional.of(preparation.copy());
    }

    public long preparationRevision() { return preparationRevision; }
    public long preparationRequest() { return preparationRequest; }

    /** Capture this viewer's selected item and recipe index when the request is made. */
    public void requestPreparation(ItemStack requested, int selectedRecipe) {
        ByteBuf payload = Unpooled.buffer();
        try {
            ByteBufUtils.writeItemStack(payload, requested);
            payload.writeInt(selectedRecipe);
            payload.writeLong(++preparationRequest);
            byte[] bytes = new byte[payload.readableBytes()];
            payload.getBytes(0, bytes);
            PacketHandler.sendToServer(PacketMachine.withPayload(this, PREPARATION_REQUEST, bytes));
        } finally {
            payload.release();
        }
    }

    @Override
    public void readDataFromNetwork(ByteBuf input, byte id, NBTTagCompound data) {
        if (id == PREPARATION_REQUEST) {
            data.setTag("requested", ByteBufUtils.readItemStack(input).writeToNBT(new NBTTagCompound()));
            data.setInteger("selectedRecipe", input.readInt());
            data.setLong("request", input.readLong());
        } else super.readDataFromNetwork(input, id, data);
    }

    @Override
    public void onDataPacket(NetworkManager network, SPacketUpdateTileEntity packet) {
        if (packet.getTileEntityType() == 2) {
            if (packet.getNbtCompound().getLong("request") != preparationRequest) return;
            preparation = packet.getNbtCompound().copy();
            preparationRevision++;
        } else super.onDataPacket(network, packet);
    }

    /**
     * Assumes everything is in the proper place in the inventory to construct the satellite
     * If unsure check canAssembleSatellite() first
     */
    public void assembleSatellite() {
        //Get the primary function from slot 0
        String satType = SatelliteRegistry.getSatelliteProperty(getStackInSlot(primaryFunctionSlot)).getSatelliteType();
        SatelliteBase sat = SatelliteRegistry.getNewSatellite(satType);

        // Defense-in-depth: production only reaches assembleSatellite through the
        // canAssembleSatellite gate (which rejects a null type), but guard the direct
        // call too so a future caller can't NPE on sat.getControllerItemStack below.
        if (sat == null)
            return;

        if (!world.isRemote) {
            SatelliteProperties properties = SatelliteAssembly.assembledPropertiesOf(this, satType, getStackInSlot(chassisSlot));
            properties.setId(DimensionManager.getInstance().getNextSatelliteId());

            //Create the output item
            ItemSatellite satItem = (ItemSatellite) StellurgyItems.itemSatellite;
            ItemStack output = getStackInSlot(chassisSlot);
            satItem.setSatellite(output, properties);

            setInventorySlotContents(chassisSlot, ItemStack.EMPTY);

            //Set the ID chip
            setInventorySlotContents(chipSlot, sat.getControllerItemStack(getStackInSlot(chipSlot), properties));
            //Move item to temporary holding slot
            setInventorySlotContents(holdingSlot, output);
        }

        completionTime = 100;
    }

    private boolean canCopy() {
        ItemStack stack0 = getStackInSlot(chipSlot);
        ItemStack stack1 = getStackInSlot(chipCopySlot);
        getStackInSlot(outputSlot);

        boolean chipsExist = !stack0.isEmpty() && !stack1.isEmpty();
        if (!chipsExist)
            return false;
        boolean isSatellite = ((stack0.getItem() instanceof ItemSatellite || stack0.getItem() instanceof ItemSatelliteIdentificationChip) && stack1.getItem().equals(stack0.getItem()));
        boolean isStation = stack0.getItem() instanceof ItemStationChip && ItemStationChip.getUUID(stack0) != 0 && stack1.getItem() instanceof ItemStationChip;
        boolean isPlanet = (stack0.getItem() instanceof ItemPlanetIdentificationChip && stack1.getItem() instanceof ItemPlanetIdentificationChip);
        boolean isOreScanner = (stack0.getItem() instanceof ItemOreScanner && stack1.getItem() instanceof ItemOreScanner);
        return !isRunning() && getStackInSlot(outputSlot).isEmpty() && (isStation || stack0.hasTagCompound()) &&
                (isSatellite || isStation || isPlanet || isOreScanner);
    }

    private void copyChip() {

        ItemStack slot0 = getStackInSlot(chipSlot);
        ItemStack slot1 = getStackInSlot(chipCopySlot);

        if (slot0.getItem() instanceof ItemSatelliteIdentificationChip || slot0.getItem() instanceof ItemOreScanner || slot0.getItem() instanceof ItemPlanetIdentificationChip || slot0.getItem() instanceof ItemStationChip) {
            setInventorySlotContents(holdingSlot, getStackInSlot(chipSlot).copy());
        } else {
            ItemSatelliteIdentificationChip itemIdChip = (ItemSatelliteIdentificationChip) slot1.getItem();

            itemIdChip.setSatellite(slot1, SatelliteRegistry.getSatelliteProperty(slot0));
            setInventorySlotContents(holdingSlot, slot1);
        }
        decrStackSize(chipCopySlot, 1);
        completionTime = 100;

        this.markDirty();
    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id,
                               NBTTagCompound nbt) {
        if (id == PREPARATION_REQUEST) {
            if (world.isRemote || !(player instanceof net.minecraft.entity.player.EntityPlayerMP)) return;
            ItemStack requested = new ItemStack(nbt.getCompoundTag("requested"));
            NBTTagCompound reply;
            try {
                reply = ProbePreparation.capture(this, getStackInSlot(chassisSlot), readiness(), player,
                        requested, nbt.getInteger("selectedRecipe"));
            } catch (RuntimeException failure) {
                dev.stannismod.stellurgy.Stellurgy.logger.warn("Probe preparation could not inspect {}",
                        requested.getItem().getRegistryName(), failure);
                reply = new NBTTagCompound();
                reply.setLong("capturedTick", dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
                reply.setString("error", "msg.satprepare.query_failed");
            }
            reply.setLong("request", nbt.getLong("request"));
            ((net.minecraft.entity.player.EntityPlayerMP) player).connection.sendPacket(new SPacketUpdateTileEntity(pos, 2, reply));
            return;
        }
        if (id == 102 || id == 103) {
            if (!world.isRemote && player != null) {
                dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId page = id == 102
                        ? dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARFULLSCREEN
                        : dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULAR;
                player.openGui(dev.stannismod.stellurgy.Stellurgy.instance, page.ordinal(), world,
                        pos.getX(), pos.getY(), pos.getZ());
            }
            return;
        }
        super.useNetworkData(player, side, id, nbt);


        onInventoryButtonPressed(id - 100);
    }

    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        List<ModuleBase> modules = new LinkedList<>();
        if (ID == dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARFULLSCREEN.ordinal()) {
            modules.add(new dev.stannismod.stellurgy.inventory.modules.ModuleProbePreparation(8, 64, 0x404040, this,
                    new ItemStack(StellurgyItems.itemSatellitePrimaryFunction, 1, 7)));
            modules.add(new ModuleButton(8, 20, 3, LibVulpes.proxy.getLocalizedString("msg.satctrlcenter.back"), this,
                    dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonBuild, 40, 16));
            return modules;
        }

        modules.add(new ModulePower(18, 20, getBatteries()));
        modules.add(new ModuleTexturedLimitedSlotArray(152, 10, this, 0, 1, TextureResources.functionComponent)); //Functional Piece
        modules.add(new ModuleTexturedLimitedSlotArray(116, 30, this, 1, 4, TextureResources.powercomponent));  //Generators
        modules.add(new ModuleTexturedLimitedSlotArray(116, 50, this, 4, 7, TextureResources.ioSlot));
        modules.add(new ModuleTexturedLimitedSlotArray(38, 16, this, chassisSlot, chassisSlot + 1, TextureResources.slotSatellite));    // Id chip
        modules.add(new ModuleOutputSlotArray(58, 36, this, 7, 8));   // Output
        modules.add(new ModuleTexturedSlotArray(58, 16, this, chipSlot, chipSlot + 1, TextureResources.idChip));    // Id chip
        modules.add(new ModuleTexturedSlotArray(82, 16, this, chipCopySlot, chipCopySlot + 1, TextureResources.idChip));    // Id chip
        modules.add(new ModuleProgress(75, 36, 0, new ProgressBarImage(217, 0, 17, 17, 234, 0, EnumFacing.DOWN, TextureResources.progressBars), this));
        String buildLabel = LibVulpes.proxy.getLocalizedString("msg.rocketbuilder.build");
        modules.add(new ModuleButton(40, 56, 0, buildLabel, this, dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonBuild));
        modules.add(new ModuleButton(96, 70, 2, LibVulpes.proxy.getLocalizedString("msg.satprepare.open"), this,
                dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonBuild, 76, 12));
        modules.add(new ModuleButton(173, 3, 1, "", this, TextureResources.buttonCopy, LibVulpes.proxy.getLocalizedString("msg.satbuilder.writesecondchip"), 24, 24));

        return modules;
    }

    @Override
    public void onInventoryButtonPressed(int buttonId) {
        if (world.isRemote)
            PacketHandler.sendToServer(new PacketMachine(this, (byte) (buttonId + 100)));

        if (buttonId == 0) {
            if (canAssembleSatellite())
                assembleSatellite();
        } else if (buttonId == 1)
            if (canCopy())
                copyChip();

    }

    @Override
    public String getMachineName() {
        return StellurgyBlocks.blockSatelliteBuilder.getLocalizedName();
    }

    @Override
    public int getSizeInventory() {
        return chassisSlot + 1;
    }

    @Override
    public int[] getSlotsForFace(EnumFacing side) {
        return new int[]{0, 1, 2, 3, 4, 5, 6, outputSlot, chipSlot, chipCopySlot, chassisSlot};
    }

    @Override
    public boolean canInsertItem(int index, ItemStack stack, EnumFacing direction) {
        return index >= 0 && index < getSizeInventory() && index != holdingSlot && index != outputSlot && isItemValidForSlot(index, stack);
    }

    @Override
    public boolean canExtractItem(int index, ItemStack stack, EnumFacing direction) {
        return index >= 0 && index < getSizeInventory() && index != holdingSlot;
    }

    @Override
    @Nonnull
    public ItemStack getStackInSlot(int slot) {
        if (slot < outputSlot) {
            ItemStack chassis = getStackInSlot(chassisSlot);

            if (!chassis.isEmpty() && chassis.getItem() instanceof ItemSatellite) {
                EmbeddedInventory inv = ((ItemSatellite) chassis.getItem()).readInvFromNBT(chassis);
                return inv.getStackInSlot(slot);
            }
            return ItemStack.EMPTY;
        }
        return inventory.getStackInSlot(slot - 7);
    }

    @Override
    @Nonnull
    public ItemStack decrStackSize(int slot, int amt) {
        if (slot < outputSlot) {
            ItemStack chassis = getStackInSlot(chassisSlot);

            if (!chassis.isEmpty() && chassis.getItem() instanceof ItemSatellite) {
                EmbeddedInventory inv = ((ItemSatellite) chassis.getItem()).readInvFromNBT(chassis);
                ItemStack stack = inv.decrStackSize(slot, amt);
                ((ItemSatellite) chassis.getItem()).writeInvToNBT(chassis, inv);
                return stack;
            }

            return ItemStack.EMPTY;
        }

        return inventory.decrStackSize(slot - 7, amt);
    }


    @Override
    public void setInventorySlotContents(int slot, @Nonnull ItemStack stack) {
        if (slot < outputSlot) {
            ItemStack chassis = getStackInSlot(chassisSlot);

            if (!chassis.isEmpty() && chassis.getItem() instanceof ItemSatellite) {
                EmbeddedInventory inv = ((ItemSatellite) chassis.getItem()).readInvFromNBT(chassis);
                inv.setInventorySlotContents(slot, stack);
                ((ItemSatellite) chassis.getItem()).writeInvToNBT(chassis, inv);
            }
            return;
        }
        inventory.setInventorySlotContents(slot - 7, stack);
    }

    @Override
    public boolean hasCustomName() {
        return inventory.hasCustomName();
    }

    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    @Override
    public boolean isUsableByPlayer(EntityPlayer player) {
        return player.getDistanceSq(pos) < 4192;
    }

    @Override
    public void openInventory(@Nonnull EntityPlayer player) {
        inventory.openInventory(player);
    }

    @Override
    public void closeInventory(@Nonnull EntityPlayer player) {
        inventory.closeInventory(player);
    }

    @Override
    public boolean isItemValidForSlot(int slot, @Nonnull ItemStack stack) {
        if (slot < outputSlot) {
            ItemStack chassis = getStackInSlot(chassisSlot);

            if (!chassis.isEmpty() && chassis.getItem() instanceof ItemSatellite) {
                EmbeddedInventory inv = ((ItemSatellite) chassis.getItem()).readInvFromNBT(chassis);
                return inv.isItemValidForSlot(slot, stack);
            }
            return false;
        }
        return inventory.isItemValidForSlot(slot - 7, stack);
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);

        inventory.writeToNBT(nbt);
        return nbt;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);

        inventory.readFromNBT(nbt);
    }

    @Override
    @Nullable
    public String getName() {
        return null;
    }

    @Override
    @Nonnull
    public ItemStack removeStackFromSlot(int index) {
        if (index < outputSlot) {
            ItemStack chassis = getStackInSlot(chassisSlot);

            if (!chassis.isEmpty() && chassis.getItem() instanceof ItemSatellite) {
                EmbeddedInventory inv = ((ItemSatellite) chassis.getItem()).readInvFromNBT(chassis);
                ItemStack stack = inv.removeStackFromSlot(index);
                ((ItemSatellite) chassis.getItem()).writeInvToNBT(chassis, inv);
                return stack;
            }
            return ItemStack.EMPTY;
        }

        return inventory.removeStackFromSlot(index - 7);
    }

    @Override
    public int getField(int id) {
        return inventory.getField(id);
    }

    @Override
    public void setField(int id, int value) {
        inventory.setField(id, value);

    }

    @Override
    public int getFieldCount() {
        return inventory.getFieldCount();
    }

    @Override
    public void clear() {
        inventory.clear();
    }

    @Override
    public boolean isEmpty() {
        return inventory.isEmpty();
    }
}
