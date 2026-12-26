package dev.stannismod.stellurgy.tile.multiblock;

import dev.stannismod.stellurgy.api.DataStorage;
import dev.stannismod.stellurgy.api.DataStorage.DataType;
import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.api.StellurgyItems;
import dev.stannismod.stellurgy.environment.ResponseCoefficientReduction;
import dev.stannismod.stellurgy.hyperdrive.DriveEvidenceRequirement;
import dev.stannismod.stellurgy.inventory.TextureResources;
import dev.stannismod.stellurgy.inventory.modules.ModuleData;
import dev.stannismod.stellurgy.item.ItemAsteroidChip;
import dev.stannismod.stellurgy.item.IMeasurementCarrier;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.block.BlockMeta;
import dev.stannismod.stellurgy.libvulpes.block.multiblock.BlockMultiblockMachine;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileInputHatch;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileInventoryHatch;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileOutputHatch;
import dev.stannismod.stellurgy.libvulpes.util.EmbeddedInventory;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import dev.stannismod.stellurgy.measurement.MeasurementRequirement;
import dev.stannismod.stellurgy.tile.hatch.TileDataBus;
import dev.stannismod.stellurgy.tile.heat.TileWasteHeatPowerConsumer;
import io.netty.buffer.ByteBuf;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;

public class TileAstrobodyDataProcessor extends TileWasteHeatPowerConsumer implements IModularInventory, IInventory {

    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final Object[][][] structure = new Object[][][]{
            {{"slab", 'c', "slab"},
                    {"slab", "slab", "slab"}},

            {{'P', 'I', 'O'},
                    {'D', 'D', 'D'}}
    };
    private static final int maxResearchTime = 10;
    /** Slot 0 keeps the asteroid-chip research flow; the reduction's carriers are the slots named below. */
    private static final int SLOT_INPUT_A = 1;
    private static final int SLOT_INPUT_B = 2;
    private static final int SLOT_OUTPUT = 3;
    private static final String NBT_REDUCTION_STATUS = "reductionStatus";
    private static final String NBT_REDUCTION_LINES = "reductionLines";
    private TileDataBus[] dataCables;
    private boolean researchingDistance, researchingAtmosphere, researchingMass;
    private int atmosphereProgress, distanceProgress, massProgress;
    private EmbeddedInventory inventory;
    private TileInventoryHatch inputHatch, outputHatch;
    private boolean waspoweredlasttick;
    /** The last reduction's verdict, lower-cased; empty before the first press. Instance state, never static. */
    private String lastReductionStatus = "";
    /** The last reduction's report lines, server-written and synced for the screen. */
    private final List<String> lastReductionLines = new ArrayList<>();

    public TileAstrobodyDataProcessor() {
        dataCables = new TileDataBus[3];
        powerPerTick = 100;
        massProgress = distanceProgress = atmosphereProgress = -1;
        inventory = new EmbeddedInventory(4);
    }

    @Override
    public List<BlockMeta> getAllowableWildCardBlocks() {
        List<BlockMeta> list = super.getAllowableWildCardBlocks();
        list.add(new BlockMeta(Blocks.IRON_BLOCK, BlockMeta.WILDCARD));
        return list;
    }

    @Override
    public boolean shouldHideBlock(World world, BlockPos pos2, IBlockState tile) {
        return true;
    }

    @Override
    protected void integrateTile(TileEntity tile) {
        super.integrateTile(tile);

        if (tile instanceof TileDataBus) {
            for (int i = 0; i < dataCables.length; i++) {
                if (dataCables[i] == null) {
                    dataCables[i] = (TileDataBus) tile;

                    switch (i) {
                        case 0:
                            dataCables[i].lockData(DataStorage.DataType.COMPOSITION);
                            break;
                        case 1:
                            dataCables[i].lockData(DataStorage.DataType.DISTANCE);
                            break;
                        case 2:
                            dataCables[i].lockData(DataStorage.DataType.MASS);
                    }
                    break;
                }
            }
        } else if (tile instanceof TileInputHatch) {
            inputHatch = (TileInventoryHatch) tile;

        } else if (tile instanceof TileOutputHatch) {
            outputHatch = (TileInventoryHatch) tile;
        }
    }

    @Override
    public void deconstructMultiBlock(World world, BlockPos destroyedPos, boolean blockBroken, IBlockState state) {

        //Make sure to unlock the data cables
        for (TileDataBus dataCable : dataCables) {
            if (dataCable != null)
                dataCable.lockData(null);
        }

        super.deconstructMultiBlock(world, destroyedPos,
                blockBroken, state);
    }

    @Override
    public void resetCache() {
        super.resetCache();
        Arrays.fill(dataCables, null);
        inputHatch = null;
        outputHatch = null;
    }

    @Override
    public Object[][][] getStructure() {
        return structure;
    }

    @Override
    public String getMachineName() {
        return StellurgyBlocks.blockPlanetAnalyser.getLocalizedName();
    }

    @Override
    @Nonnull
    public AxisAlignedBB getRenderBoundingBox() {

        return new AxisAlignedBB(pos.add(-2, -2, -2), pos.add(2, 2, 2));
    }

    @Override
    public void onInventoryUpdated() {

        super.onInventoryUpdated();
        if (inputHatch == null)
            return;

        if (getStackInSlot(0) == ItemStack.EMPTY) {
            for (int j = 0; j < inputHatch.getSizeInventory(); j++) {
                ItemStack stack2 = inputHatch.getStackInSlot(j);
                if (!stack2.isEmpty() && stack2.getItem() instanceof ItemAsteroidChip && ((ItemAsteroidChip) stack2.getItem()).getUUID(stack2) != null) {
                    setInventorySlotContents(0, inputHatch.decrStackSize(j, 1));
                    break;
                }
            }
        }
        attemptAllResearchStart();
    }

    @Override
    protected void processComplete() {
        if (!world.isRemote) {
            //Move chip to output
            for (int i = 0; i < outputHatch.getSizeInventory(); i++) {
                if (outputHatch.getStackInSlot(i) == ItemStack.EMPTY) {
                    outputHatch.setInventorySlotContents(i, this.decrStackSize(0, 1));
                    return;
                }
            }
        }
    }

    /**
     * The PROCESS stage's host, run on the server when the reduce button's packet (id 5) arrives:
     * one press reduces the union of the input carriers' records through the pure reduction and
     * writes what the fit earned onto the output carrier in slot 3. The reduction never creates
     * the output item and never touches the input carriers - reading evidence does not consume it.
     */
    private void runReduction() {
        if (world == null || world.isRemote) {
            return;
        }
        ItemStack output = getStackInSlot(SLOT_OUTPUT);
        if (output.isEmpty() || !(output.getItem() instanceof IMeasurementCarrier)) {
            setReductionReport("no-output-carrier", Arrays.asList(
                    "no measurement carrier in the output slot - the reduction writes to the carrier"
                            + " the player inserted, it never creates the item"));
            return;
        }
        if (!hasEnergy(requiredPowerPerTick())) {
            setReductionReport("no-energy", Arrays.asList(
                    "not enough energy stored for one reduction press - needs "
                            + requiredPowerPerTick() + " RF per tick of the machine's draw"));
            return;
        }
        useEnergy(usedPowerPerTick());

        MeasurementLog union = new MeasurementLog();
        for (int slot = SLOT_INPUT_A; slot <= SLOT_INPUT_B; slot++) {
            ItemStack in = getStackInSlot(slot);
            if (!in.isEmpty() && in.getItem() instanceof IMeasurementCarrier) {
                union.copyFrom(((IMeasurementCarrier) in.getItem()).measurementsOf(in));
            }
        }
        ResponseCoefficientReduction.Result result = ResponseCoefficientReduction.reduce(union.list());

        List<String> lines = new ArrayList<>(result.statements());
        if (!result.records().isEmpty()) {
            IMeasurementCarrier holder = (IMeasurementCarrier) output.getItem();
            List<String> writes = new ArrayList<>();
            for (MeasurementRecord record : result.records()) {
                writes.add(record.quantity().key() + ": "
                        + holder.recordMeasurement(output, record).name().toLowerCase(Locale.ROOT));
            }
            setInventorySlotContents(SLOT_OUTPUT, output);
            lines.add("written to the output carrier - " + String.join(", ", writes));
            MeasurementRequirement.Verdict gate = DriveEvidenceRequirement.FIRST_DRIVE.check(
                    Collections.singletonList(holder.measurementsOf(output)));
            lines.add(gate.satisfied()
                    ? "first construction gate: satisfied by what this carrier now holds"
                    : "first construction gate: " + String.join("; ", gate.missingCompactStatements()));
        }
        setReductionReport(result.status().name().toLowerCase(Locale.ROOT), lines);
    }

    /** The last reduction's verdict, lower-cased; empty before the first press. */
    public String reductionStatus() {
        return lastReductionStatus;
    }

    /** The last reduction's report lines: verdict, per-coupling estimates and the gate's own statements. */
    public List<String> reductionReport() {
        return new ArrayList<>(lastReductionLines);
    }

    private void setReductionReport(String status, List<String> lines) {
        lastReductionStatus = status;
        lastReductionLines.clear();
        lastReductionLines.addAll(lines);
        markDirty();
        world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
    }

    @Override
    public boolean completeStructure(IBlockState state) {
        boolean result = super.completeStructure(state);
        ((BlockMultiblockMachine) world.getBlockState(pos).getBlock()).setBlockState(world, world.getBlockState(pos), pos, result);
        return result;
    }

    private void incrementDataOnChip(int amount, DataStorage.DataType dataType) {
        ItemStack stack = getStackInSlot(0);
        if (!stack.isEmpty() && stack.getItem().equals(StellurgyItems.itemAsteroidChip)) {
            ItemAsteroidChip item = (ItemAsteroidChip) stack.getItem();
            item.addData(stack, amount, dataType);
            int maxData = item.getMaxData(stack);

            if (item.getData(stack, DataType.COMPOSITION) == maxData && item.getData(stack, DataType.DISTANCE) == maxData && item.getData(stack, DataType.MASS) == maxData) {
                processComplete();
            }
        }
    }

    private void attemptAllResearchStart() {
        ItemStack stack = getStackInSlot(0);
        if (stack.isEmpty() || !(stack.getItem() instanceof ItemAsteroidChip))
            return;

        ItemAsteroidChip item = (ItemAsteroidChip) stack.getItem();

        if (researchingAtmosphere && atmosphereProgress < 0 && extractData(1, DataStorage.DataType.COMPOSITION, false) > 0 && !item.isFull(stack, DataStorage.DataType.COMPOSITION))
            atmosphereProgress = 0;

        if (researchingDistance && distanceProgress < 0 && extractData(1, DataStorage.DataType.DISTANCE, false) > 0 && !item.isFull(stack, DataStorage.DataType.DISTANCE))
            distanceProgress = 0;

        if (researchingMass && massProgress < 0 && extractData(1, DataStorage.DataType.MASS, false) > 0 && !item.isFull(stack, DataStorage.DataType.MASS))
            massProgress = 0;

        this.markDirty();
    }

    private int extractData(int amt, DataStorage.DataType type, boolean simulate) {
        switch (type) {
            case COMPOSITION:
                if (dataCables[0] != null)
                    return dataCables[0].extractData(1, DataStorage.DataType.COMPOSITION, EnumFacing.UP, !simulate);
            case DISTANCE:
                if (dataCables[1] != null)
                    return dataCables[1].extractData(1, DataStorage.DataType.DISTANCE, EnumFacing.UP, !simulate);
            case MASS:
                if (dataCables[2] != null)
                    return dataCables[2].extractData(1, DataStorage.DataType.MASS, EnumFacing.UP, !simulate);

            default:
                return 0;
        }
    }


    @Override
    public void update() {

        if (this.timeAlive == 0) {
            if (!this.world.isRemote) {
                if (this.isComplete()) {
                    this.canRender = this.completeStructure = this.completeStructure(this.world.getBlockState(this.pos));
                }
            } else {
                SoundEvent str;
                if ((str = this.getSound()) != null) {
                    this.playMachineSound(str);
                }
            }

            this.timeAlive = 1;
        }

        this.retryFormationIfDue();

        if (this.isRunning()) {
            if ((this.hasEnergy(this.requiredPowerPerTick()) && !this.world.isRemote) || (this.world.isRemote && this.waspoweredlasttick)) {
                this.onRunningPoweredTick();
                if (!this.world.isRemote) {
                    if (!this.waspoweredlasttick) {
                        this.waspoweredlasttick = true;
                        this.markDirty();
                        PacketHandler.sendToNearby(new PacketMachine(this, (byte) TileMultiblockMachine.NetworkPackets.POWERERROR.ordinal()), this.world.provider.getDimension(), this.pos.getX(), this.pos.getY(), this.pos.getZ(), 256.0);
                        this.world.notifyBlockUpdate(this.pos, this.world.getBlockState(this.pos), this.world.getBlockState(this.pos), 3);
                    }

                    this.useEnergy(this.usedPowerPerTick());
                }
            } else if (!this.world.isRemote && this.waspoweredlasttick) {
                this.waspoweredlasttick = false;
                this.markDirty();
                PacketHandler.sendToNearby(new PacketMachine(this, (byte) TileMultiblockMachine.NetworkPackets.POWERERROR.ordinal()), this.world.provider.getDimension(), this.pos.getX(), this.pos.getY(), this.pos.getZ(), 256.0);
                this.world.notifyBlockUpdate(this.pos, this.world.getBlockState(this.pos), this.world.getBlockState(this.pos), 3);
            }
        }

    }
    
    /**
     * One research step. Spends nothing: {@link #update} pays {@link #usedPowerPerTick()} once for the
     * tick, the amount it admitted the tick on. The base step is not called, because it pays too and
     * its progress counter has no bar on this machine.
     */
    @Override
    protected void onRunningPoweredTick() {
        ItemStack stack = getStackInSlot(0);

        if (!stack.isEmpty() && stack.getItem().equals(StellurgyItems.itemAsteroidChip)) {
            ItemAsteroidChip item = (ItemAsteroidChip) stack.getItem();

            if (researchingAtmosphere && extractData(1, DataStorage.DataType.COMPOSITION, true) > 0 && !item.isFull(stack, DataStorage.DataType.COMPOSITION)) {
                if (atmosphereProgress == maxResearchTime) {
                    atmosphereProgress = -1;

                    if (!world.isRemote) {
                        incrementDataOnChip(1, DataType.COMPOSITION);
                        extractData(1, DataStorage.DataType.COMPOSITION, false);
                        //attemptAllResearchStart();
                    }
                } else
                    atmosphereProgress++;
            }

            if (researchingMass && extractData(1, DataStorage.DataType.MASS, true) > 0 && !item.isFull(stack, DataStorage.DataType.MASS)) {
                if (massProgress == maxResearchTime) {

                    massProgress = -1;

                    if (!world.isRemote) {
                        incrementDataOnChip(1, DataType.MASS);
                        extractData(1, DataStorage.DataType.MASS, false);
                        //attemptAllResearchStart();
                    }
                } else
                    massProgress++;
            }

            if (researchingDistance && extractData(1, DataStorage.DataType.DISTANCE, true) > 0 && !item.isFull(stack, DataStorage.DataType.DISTANCE)) {
                if (distanceProgress == maxResearchTime) {
                    distanceProgress = -1;
                    if (!world.isRemote) {
                        incrementDataOnChip(1, DataType.DISTANCE);
                        extractData(1, DataStorage.DataType.DISTANCE, false);
                        //attemptAllResearchStart();
                    }
                } else
                    distanceProgress++;
            }
        }
    }

    @Override
    public boolean isRunning() {
        return (!getStackInSlot(0).isEmpty() && getStackInSlot(0).getItem().equals(StellurgyItems.itemAsteroidChip) && (researchingAtmosphere || researchingDistance || researchingMass));
    }

    @Override
    public void onInventoryButtonPressed(int buttonId) {
        if (buttonId == 0)
            super.onInventoryButtonPressed(buttonId);
        else if (buttonId == 1) { //Process button is pressed
            PacketHandler.sendToServer(new PacketMachine(this, (byte) 2));
        } else if (buttonId == 2) {
            //densitySetting = densityButton.getOptionSelected();
            //distanceSetting = distanceButton.getOptionSelected();
            //PacketHandler.sendToServer(new PacketMachine(this,(byte)101));
        } else if (buttonId == 4) {
            researchingAtmosphere = !researchingAtmosphere;
            PacketHandler.sendToServer(new PacketMachine(this, (byte) 4));
        } else if (buttonId == 5) {
            researchingDistance = !researchingDistance;
            PacketHandler.sendToServer(new PacketMachine(this, (byte) 4));
        } else if (buttonId == 6) {
            researchingMass = !researchingMass;
            PacketHandler.sendToServer(new PacketMachine(this, (byte) 4));
        } else if (buttonId == 7) { //Reduce button is pressed
            PacketHandler.sendToServer(new PacketMachine(this, (byte) 5));
        }
    }

    @Override
    public void writeDataToNetwork(ByteBuf out, byte id) {
        super.writeDataToNetwork(out, id);
        if (id == 4) {
            out.writeInt((researchingAtmosphere ? 1 : 0) | (researchingDistance ? 2 : 0) | (researchingMass ? 4 : 0));
        }

    }

    @Override
    public void readDataFromNetwork(ByteBuf in, byte packetId,
                                    NBTTagCompound nbt) {
        super.readDataFromNetwork(in, packetId, nbt);

        if (packetId == 3 || packetId == 4 || packetId > 100) {
            nbt.setInteger("state", in.readInt());
        }

    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id,
                               NBTTagCompound nbt) {
        super.useNetworkData(player, side, id, nbt);

        if (id == 4) {
            int states = nbt.getInteger("state");

            researchingAtmosphere = (states & 1) != 0;
            researchingDistance = (states & 2) != 0;
            researchingMass = (states & 4) != 0;

            attemptAllResearchStart();

            this.markDirty();
        } else if (id == 5 && !world.isRemote) {
            // The reduce button's packet: the PROCESS stage's entry, as the client's press arrives.
            runReduction();
        }
    }

    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {

        LinkedList<ModuleBase> modules = new LinkedList<>();
        modules.add(new ModulePower(18, 20, getBatteries()));

        //TODO: write NBT
        for (int i = 0; i < 3; i++) {
            if (dataCables[i] != null)
                modules.add(new ModuleData(32 + (i * 50), 20, 0, dataCables[i], dataCables[i].getDataObject()));
        }

        int xStart = 150;
        int yStart = 14;

        modules.add(new ModuleText(15, 76, LibVulpes.proxy.getLocalizedString("msg.abdp.research"), 0x404040));


        modules.add(new ModuleToggleSwitch(15, 86, 4, "", this, dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonToggleImage, LibVulpes.proxy.getLocalizedString("msg.abdp.compositionresearch"), 11, 26, researchingAtmosphere));
        modules.add(new ModuleToggleSwitch(65, 86, 5, "", this, dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonToggleImage, LibVulpes.proxy.getLocalizedString("msg.abdp.distanceresearch"), 11, 26, researchingDistance));
        modules.add(new ModuleToggleSwitch(125, 86, 6, "", this, dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonToggleImage, LibVulpes.proxy.getLocalizedString("msg.abdp.massresearch"), 11, 26, researchingMass));

        //Research indicators
        modules.add(new ModuleProgress(26, 86, 1, TextureResources.progressScience, this));
        modules.add(new ModuleProgress(76, 86, 2, TextureResources.progressScience, this));
        modules.add(new ModuleProgress(136, 86, 3, TextureResources.progressScience, this));

        modules.add(new ModuleSlotArray(76, 120, this, 0, 1));
        modules.add(new ModuleSlotArray(96, 120, this, SLOT_INPUT_A, SLOT_INPUT_A + 1));
        modules.add(new ModuleSlotArray(116, 120, this, SLOT_INPUT_B, SLOT_INPUT_B + 1));
        modules.add(new ModuleSlotArray(136, 120, this, SLOT_OUTPUT, SLOT_OUTPUT + 1));
        modules.add(new ModuleButton(15, 120, 7,
                LibVulpes.proxy.getLocalizedString("msg.abdp.reduce"), this,
                dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonBuild));
        modules.add(new ModuleText(15, 145, "", 0x404040) {
            @Override
            @SideOnly(Side.CLIENT)
            public void renderBackground(GuiContainer gui, int x, int y, int mouseX, int mouseY, FontRenderer font) {
                setText(reductionScreenText());
                super.renderBackground(gui, x, y, mouseX, mouseY, font);
            }
        });

		/*modules.add(new ModuleText(15, 76, "Atmos",0x404040));
		modules.add(new ModuleText(65, 76, "Distance",0x404040));
		modules.add(new ModuleText(125, 76, "Mass",0x404040));*/

		/*List<ModuleBase> subModule = new LinkedList<ModuleBase>();
		int solarRadius = 100;
		int center = 1000/2;

		subModule.add(new ModuleButton(center-solarRadius/2, center-solarRadius/2, 99, "", this, new ResourceLocation[] { TextureResources.locationSunPng}, solarRadius, solarRadius));
		DimensionProperties properties = DimensionManager.getSol().getPlanets().get(0);

		subModule.add(new ModuleButton(center + properties.getMapDisplayPositionX() , center + properties.getMapDisplayPositionY(), 99, "", this, new ResourceLocation[] { properties.getPlanetIcon() }, properties.getName(), properties.getMapDisplayeSize(), properties.getMapDisplayeSize()));

		properties = DimensionManager.getInstance().getDimensionProperties(2);

		subModule.add(new ModuleButton(center + properties.getMapDisplayPositionX() , center + properties.getMapDisplayPositionY(), 99, "", this, new ResourceLocation[] { properties.getPlanetIcon() }, properties.getName(), properties.getMapDisplayeSize(), properties.getMapDisplayeSize()));*/

        return modules;
    }


    @Override
    public int getProgress(int id) {
        if (id == 0)
            return super.getProgress(id);
        else if (id == 1)
            return atmosphereProgress;
        else if (id == 2)
            return distanceProgress;
        else if (id == 3)
            return massProgress;
        return 0;
    }

    /** The reduction readout the screen shows: a localised heading over the fit's own statements. */
    @SideOnly(Side.CLIENT)
    private String reductionScreenText() {
        if (lastReductionStatus.isEmpty()) {
            return I18n.format("msg.abdp.reduce.idle");
        }
        StringBuilder out = new StringBuilder(I18n.format(reductionStatusKey()));
        for (String line : lastReductionLines) {
            out.append('\n').append(line);
        }
        return out.toString();
    }

    @SideOnly(Side.CLIENT)
    private String reductionStatusKey() {
        if ("no-output-carrier".equals(lastReductionStatus)) {
            return "msg.abdp.reduce.noOutputCarrier";
        }
        if ("no-energy".equals(lastReductionStatus)) {
            return "msg.abdp.reduce.noEnergy";
        }
        if ("estimated".equals(lastReductionStatus)) {
            return "msg.abdp.reduce.estimated";
        }
        if ("unresolved_insufficient_variation".equals(lastReductionStatus)) {
            return "msg.abdp.reduce.unresolved";
        }
        if ("contradicted_model".equals(lastReductionStatus)) {
            return "msg.abdp.reduce.contradicted";
        }
        if ("nothing_to_estimate".equals(lastReductionStatus)) {
            return "msg.abdp.reduce.nothingToEstimate";
        }
        return "msg.abdp.reduce.noUsableEvidence";
    }

    @Override
    public int getTotalProgress(int id) {
        if (id == 0)
            return super.getTotalProgress(id);
        return maxResearchTime;
    }

    @Override
    public float getNormallizedProgress(int id) {
        if (id != 0)
            return getProgress(id) / (float) getTotalProgress(id);
        return 0f;
    }

    @Override
    public void setProgress(int id, int progress) {
        if (id == 1)
            atmosphereProgress = progress;
        else if (id == 2)
            distanceProgress = progress;
        else
            massProgress = progress;
    }

    @Override
    public void setTotalProgress(int id, int progress) {
        if (id == 0)
            super.setTotalProgress(id, progress);
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        inventory.readFromNBT(nbt);
        atmosphereProgress = nbt.getInteger("atmosphereProgress");
        distanceProgress = nbt.getInteger("distanceProgress");
        massProgress = nbt.getInteger("massProgress");
        lastReductionStatus = nbt.getString(NBT_REDUCTION_STATUS);
        lastReductionLines.clear();
        NBTTagList lines = nbt.getTagList(NBT_REDUCTION_LINES, 8);
        for (int i = 0; i < lines.tagCount(); i++) {
            lastReductionLines.add(lines.getStringTagAt(i));
        }
    }

    @Override
    protected void readNetworkData(NBTTagCompound nbt) {
        super.readNetworkData(nbt);
        researchingAtmosphere = nbt.getBoolean("researchingAtmosphere");
        researchingDistance = nbt.getBoolean("researchingDistance");
        researchingMass = nbt.getBoolean("researchingMass");
        lastReductionStatus = nbt.getString(NBT_REDUCTION_STATUS);
        lastReductionLines.clear();
        NBTTagList lines = nbt.getTagList(NBT_REDUCTION_LINES, 8);
        for (int i = 0; i < lines.tagCount(); i++) {
            lastReductionLines.add(lines.getStringTagAt(i));
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        inventory.writeToNBT(nbt);

        nbt.setBoolean("researchingAtmosphere", researchingAtmosphere);
        nbt.setBoolean("researchingDistance", researchingDistance);
        nbt.setBoolean("researchingMass", researchingMass);
        nbt.setInteger("atmosphereProgress", atmosphereProgress);
        nbt.setInteger("distanceProgress", distanceProgress);
        nbt.setInteger("massProgress", massProgress);
        nbt.setString(NBT_REDUCTION_STATUS, lastReductionStatus);
        nbt.setTag(NBT_REDUCTION_LINES, reductionLinesTag());

        return nbt;
    }

    @Override
    protected void writeNetworkData(NBTTagCompound nbt) {
        super.writeNetworkData(nbt);
        nbt.setBoolean("researchingAtmosphere", researchingAtmosphere);
        nbt.setBoolean("researchingDistance", researchingDistance);
        nbt.setBoolean("researchingMass", researchingMass);
        nbt.setString(NBT_REDUCTION_STATUS, lastReductionStatus);
        nbt.setTag(NBT_REDUCTION_LINES, reductionLinesTag());
    }

    private NBTTagList reductionLinesTag() {
        NBTTagList tag = new NBTTagList();
        for (String line : lastReductionLines) {
            tag.appendTag(new NBTTagString(line));
        }
        return tag;
    }

    @Override
    public int getSizeInventory() {
        return inventory.getSizeInventory();
    }

    @Override
    @Nonnull
    public ItemStack getStackInSlot(int slot) {
        return inventory.getStackInSlot(slot);
    }

    @Override
    @Nonnull
    public ItemStack decrStackSize(int slot, int amount) {
        return inventory.decrStackSize(slot, amount);
    }

    @Override
    public void setInventorySlotContents(int slot, @Nonnull ItemStack stack) {
        inventory.setInventorySlotContents(slot, stack);
        onInventoryUpdated();
    }

    @Override
    @Nonnull
    public String getName() {
        return getMachineName();
    }

    @Override
    public boolean hasCustomName() {
        return false;
    }

    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    @Override
    public boolean isUsableByPlayer(EntityPlayer player) {
        return player.getDistanceSq(pos) < 4096;
    }

    @Override
    public boolean isEmpty() {
        return inventory.isEmpty();
    }

    @Override
    public void openInventory(EntityPlayer player) {

    }

    @Override
    public void closeInventory(EntityPlayer player) {

    }

    @Override
    public boolean isItemValidForSlot(int slot, @Nonnull ItemStack stack) {
        // The reduction's carrier slots: the player's own hands place them through the screen.
        return !stack.isEmpty() && stack.getItem() instanceof IMeasurementCarrier
                && slot >= SLOT_INPUT_A && slot <= SLOT_OUTPUT;
    }

    @Override
    @Nonnull
    public ItemStack removeStackFromSlot(int index) {
        return inventory.removeStackFromSlot(index);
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
}
