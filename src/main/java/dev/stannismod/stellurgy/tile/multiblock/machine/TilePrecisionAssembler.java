package dev.stannismod.stellurgy.tile.multiblock.machine;

import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.hyperdrive.DriveEvidenceRequirement;
import dev.stannismod.stellurgy.hyperdrive.KnowledgeNetworkDomain;
import dev.stannismod.stellurgy.inventory.TextureResources;
import dev.stannismod.stellurgy.item.IMeasurementCarrier;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks;
import dev.stannismod.stellurgy.libvulpes.block.BlockMeta;
import dev.stannismod.stellurgy.libvulpes.client.util.ProgressBarImage;
import dev.stannismod.stellurgy.libvulpes.inventory.ContainerModular;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.util.IconResource;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRequirement;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState;
import dev.stannismod.stellurgy.tile.TileNavigationComputer;
import dev.stannismod.stellurgy.tile.heat.TileWasteHeatMachine;
import dev.stannismod.stellurgy.util.AudioRegistry;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

public class TilePrecisionAssembler extends TileWasteHeatMachine
        implements IModularInventory, IProgressBar, ISubsystemNetworkNode {

    /** Effectively final, process lifetime: built once at class initialisation. */
    public static final Object[][][] structure = new Object[][][]{{{LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock},
            {LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock},
            {LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock}},

            {{LibVulpesBlocks.blockStructureBlock, Blocks.GLASS, Blocks.GLASS, LibVulpesBlocks.blockStructureBlock},
                    {LibVulpesBlocks.blockStructureBlock, Blocks.AIR, Blocks.AIR, LibVulpesBlocks.blockStructureBlock},
                    {LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock, LibVulpesBlocks.blockStructureBlock}},

            {{'c', '*', '*', '*'},
                    {'*', "blockCoil", "blockCoil", '*'},
                    {'*', LibVulpesBlocks.motors, LibVulpesBlocks.motors, '*'}}};

    /** The refusal lines' NBT home, both for the save and the block-update sync to clients. */
    private static final String NBT_GATE_REFUSALS = "gateEvidenceRefusals";

    /**
     * The compact refusal lines of the last gated recipe this machine refused, as the SERVER last
     * computed them — the machine's own screen reads them through the tile's synced state. Empty
     * while nothing is refused; cleared by the craft that passes.
     */
    private final List<String> gateRefusals = new ArrayList<>();
    /**
     * The open window's refusal readout; refilled each client tick from {@link #gateRefusals}, so
     * a refusal that arrives while the window is open appears without reopening it.
     */
    private ModuleText gateText;

    @Override
    public Object[][][] getStructure() {
        return structure;
    }

    @Override
    public List<BlockMeta> getAllowableWildCardBlocks() {
        List<BlockMeta> list = super.getAllowableWildCardBlocks();

        list.add(new BlockMeta(LibVulpesBlocks.blockStructureBlock, BlockMeta.WILDCARD));
        list.addAll(TileMultiBlock.getMapping('O'));
        list.addAll(TileMultiBlock.getMapping('I'));
        list.addAll(TileMultiBlock.getMapping('P'));
        list.addAll(TileMultiBlock.getMapping('l'));
        list.addAll(TileMultiBlock.getMapping('L'));

        return list;
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox() {

        return new AxisAlignedBB(pos.add(-4, -4, -4), pos.add(4, 4, 4));
    }

    // ─── The evidence gate ─────────────────────────────────────────────────────

    /**
     * Whether making {@code recipe} is admitted by the evidence this machine's operators and site
     * can reach. Asked after the recipe has resolved and its ingredients were found, so a refusal
     * names the missing measurement instead of hiding the recipe; non-family recipes are always
     * admitted — the gate prices the hyperdrive construction, not this machine's other work.
     *
     * <p>SERVER ONLY in effect: a client world is answered with admission because the decision is
     * the server's to make — the client learns a refusal through the tile's synced state, never by
     * computing one.</p>
     */
    @Override
    protected boolean evidenceAdmitted(IRecipe recipe) {
        if (world == null || world.isRemote) {
            return true;
        }
        if (!makesHyperdriveConstruction(recipe)) {
            return true;
        }
        MeasurementRequirement.Verdict verdict =
                DriveEvidenceRequirement.FIRST_DRIVE.check(evidenceUnion());
        announceEvidenceVerdict(verdict);
        return verdict.satisfied();
    }

    /**
     * Whether any output of {@code recipe} is a block of the first hyperdrive construction — the
     * seven family blocks the gate is priced for. Built per call from the registration holders:
     * the family is what the block registry holds, not a second list to keep in step.
     */
    private boolean makesHyperdriveConstruction(IRecipe recipe) {
        for (ItemStack output : recipe.getOutput()) {
            if (isHyperdriveConstructionOutput(output)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code stack} is one of the first hyperdrive construction's family blocks — the
     * seven blocks whose making the evidence gate prices. Public and static because the recipe
     * view owes the same answer the gate asks: whether a recipe is gated is one fact, held here,
     * never two.
     */
    public static boolean isHyperdriveConstructionOutput(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        return item == Item.getItemFromBlock(StellurgyBlocks.blockHyperdriveGenerator)
                || item == Item.getItemFromBlock(StellurgyBlocks.blockHyperdriveCoil)
                || item == Item.getItemFromBlock(StellurgyBlocks.blockJumpFieldEmitter)
                || item == Item.getItemFromBlock(StellurgyBlocks.blockJumpCapacitor)
                || item == Item.getItemFromBlock(StellurgyBlocks.blockJumpCapacitorCell)
                || item == Item.getItemFromBlock(StellurgyBlocks.blockJumpHeatSink)
                || item == Item.getItemFromBlock(StellurgyBlocks.blockGravityDampener);
    }

    /**
     * What this craft can reach: the pocket of every player whose open screen is this machine —
     * the operator is the thing with the pocket — together with every navigation computer this
     * machine's knowledge network reaches, which is what a crafting SITE is. Reachability is the
     * union of the two, never a choice between them, so a crystal in a pocket works off-network
     * and a base with a database gates nothing for anyone standing in it.
     */
    private List<MeasurementLog> evidenceUnion() {
        List<MeasurementLog> union = new ArrayList<>();
        for (EntityPlayer player : world.playerEntities) {
            if (player.openContainer instanceof ContainerModular
                    && ((ContainerModular) player.openContainer).isScreenOf(this)) {
                for (int slot = 0; slot < player.inventory.getSizeInventory(); slot++) {
                    ItemStack stack = player.inventory.getStackInSlot(slot);
                    if (stack.getItem() instanceof IMeasurementCarrier) {
                        union.add(((IMeasurementCarrier) stack.getItem()).measurementsOf(stack));
                    }
                }
            }
        }
        SubsystemNetworkState site =
                SubsystemNetworkManager.getState(KnowledgeNetworkDomain.INSTANCE, world, pos);
        if (site != null) {
            for (BlockPos member : site.getMemberPositions()) {
                TileEntity tile = world.getTileEntity(member);
                if (tile instanceof TileNavigationComputer) {
                    union.addAll(((TileNavigationComputer) tile).heldMeasurements());
                }
            }
        }
        return union;
    }

    /**
     * Publish a verdict: remember its refusal lines for the machine's own screen (empty when
     * satisfied — the passing craft clears a refusal that stood), sync the tile so an open window
     * sees it, and say the full statement in the log, where it can be read back. A verdict equal
     * to the one already published changes nothing, so a machine standing refused does not
     * re-announce on every inventory twitch.
     */
    private void announceEvidenceVerdict(MeasurementRequirement.Verdict verdict) {
        List<String> fresh = verdict.missingCompactStatements();
        if (fresh.equals(gateRefusals)) {
            return;
        }
        gateRefusals.clear();
        gateRefusals.addAll(fresh);
        markDirty();
        world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
        for (String statement : verdict.missingStatements()) {
            LibVulpes.logger.info("[PrecisionAssembler] evidence gate at {} refused: {}", pos, statement);
        }
    }

    /** The refusal lines as the server last computed them; what the screen and the log owe. */
    public List<String> gateRefusals() {
        return new ArrayList<>(gateRefusals);
    }

    // ─── The site's knowledge network ─────────────────────────────────────────

    /**
     * The machine is the consumer the knowledge network exists for: it joins so a crafting site is
     * the component its databases and its machines share, and asks that component what is held.
     */
    @Override
    public SubsystemNetworkDomain getNetworkDomain() {
        return KnowledgeNetworkDomain.INSTANCE;
    }

    @Override
    public World getNodeWorld() {
        return world;
    }

    @Override
    public BlockPos getNodePos() {
        return pos;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (world != null && !world.isRemote) {
            SubsystemNetworkManager networks = SubsystemNetworkManager.of(world);
            networks.register(this);
            networks.markDirty(KnowledgeNetworkDomain.INSTANCE, world);
        }
    }

    @Override
    public void invalidate() {
        if (world != null && !world.isRemote) {
            SubsystemNetworkManager networks = SubsystemNetworkManager.of(world);
            networks.unregister(this);
            networks.markDirty(KnowledgeNetworkDomain.INSTANCE, world);
        }
        super.invalidate();
    }

    @Override
    public void onChunkUnload() {
        if (world != null && !world.isRemote) {
            SubsystemNetworkManager networks = SubsystemNetworkManager.of(world);
            networks.unregister(this);
            networks.markDirty(KnowledgeNetworkDomain.INSTANCE, world);
        }
        super.onChunkUnload();
    }

    // ─── Screen ────────────────────────────────────────────────────────────────

    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        List<ModuleBase> modules = super.getModules(ID, player);

        int yOffset = 16;
        int xOffset = 65;

        if (world.isRemote)
            modules.add(new ModuleImage(xOffset, yOffset, new IconResource(132, 0, 53, 66, TextureResources.progressBars)));
        modules.add(new ModuleProgress(xOffset + 35, yOffset + 22, 1, new ProgressBarImage(167, 22, 13, 15, 54, 42, 13, 15, EnumFacing.DOWN, TextureResources.progressBars), this));
        modules.add(new ModuleProgress(xOffset + 36, yOffset + 41, 2, new ProgressBarImage(168, 41, 11, 15, 67, 42, 11, 15, EnumFacing.DOWN, TextureResources.progressBars), this));
        modules.add(new ModuleProgress(xOffset + 31, yOffset + 62, 3, new ProgressBarImage(163, 62, 21, 3, 90, 42, 21, 3, EnumFacing.EAST, TextureResources.progressBars), this));

        // The refusal readout, on top so it may cross the progress art while it stands refused.
        // Drawn small: a compact refusal line runs to the panel's width, and the machine's own
        // screen owes exactly one line per missing measurement.
        gateText = new ModuleText(8, 6, "", 0xFF1b1b, 0.5f);
        gateText.setAlwaysOnTop(true);
        modules.add(gateText);

        return modules;
    }

    /**
     * Bring the open window's refusal readout up to date with this tile's synced state. Called
     * every client tick, so a refusal that arrives or clears while the window is open shows itself
     * without the window being reopened.
     */
    private void refreshGateDisplay() {
        if (world == null || !world.isRemote) {
            // CLIENT ONLY, and the guard belongs here rather than only at the call site: the
            // display refresh reads fields the server also writes, and the server has nothing to
            // draw.
            return;
        }
        if (gateText == null) {
            return;
        }
        if (gateRefusals.isEmpty()) {
            gateText.setText("");
            return;
        }
        StringBuilder lines = new StringBuilder(LibVulpes.proxy.getLocalizedString("msg.gate.refused"));
        for (String line : gateRefusals) {
            lines.append('\n').append(line);
        }
        gateText.setText(lines.toString());
    }

    @Override
    public void update() {
        super.update();
        if (world != null && world.isRemote) {
            refreshGateDisplay();
        }
    }

    @Override
    public int getProgress(int id) {
        if (id == 0) {
            return super.getProgress(id);
        }
        if (id == 1) {
            return Math.min(currentTime, completionTime / 3);
        } else if (id == 2) {
            int relativeTime = currentTime - (completionTime / 3);
            return relativeTime >= 0 ? Math.min(relativeTime, completionTime / 3) : 0;
        }

        int relativeTime = currentTime - (2 * completionTime / 3);

        return relativeTime >= 0 ? Math.min(relativeTime, completionTime / 3) : 0;
    }

    @Override
    public int getTotalProgress(int id) {
        if (id == 0)
            return super.getTotalProgress(id);
        return completionTime / 3;
    }

    @Override
    public SoundEvent getSound() {
        return AudioRegistry.precAss;
    }

    @Override
    public boolean shouldHideBlock(World world, BlockPos pos, IBlockState tile) {
        TileEntity tileEntity = world.getTileEntity(pos);
        return tileEntity instanceof TilePrecisionAssembler;
    }

    @Override
    public void setTotalProgress(int id, int progress) {
        if (id == 0)
            super.setTotalProgress(id, progress);
    }

    @Override
    public void setProgress(int id, int progress) {
        if (id == 0)
            super.setProgress(id, progress);
    }

    @Override
    public float getNormallizedProgress(int id) {
        return getProgress(id) / (float) getTotalProgress(id);
    }

    @Override
    public String getMachineName() {
        return StellurgyBlocks.blockPrecisionAssembler.getLocalizedName();
    }

    // ─── Persistence ───────────────────────────────────────────────────────────

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        if (!gateRefusals.isEmpty()) {
            NBTTagList list = new NBTTagList();
            for (String line : gateRefusals) {
                NBTTagCompound lineTag = new NBTTagCompound();
                lineTag.setString("line", line);
                list.appendTag(lineTag);
            }
            nbt.setTag(NBT_GATE_REFUSALS, list);
        }
        return nbt;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        gateRefusals.clear();
        if (nbt.hasKey(NBT_GATE_REFUSALS)) {
            NBTTagList list = nbt.getTagList(NBT_GATE_REFUSALS, 10);
            for (int i = 0; i < list.tagCount(); i++) {
                gateRefusals.add(list.getCompoundTagAt(i).getString("line"));
            }
        }
    }
}
