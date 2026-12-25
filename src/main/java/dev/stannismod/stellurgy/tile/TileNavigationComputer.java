package dev.stannismod.stellurgy.tile;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.hyperdrive.KnowledgeNetworkDomain;
import dev.stannismod.stellurgy.item.ItemMemoryCrystal;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileInventoryHatch;
import dev.stannismod.stellurgy.libvulpes.util.INetworkMachine;
import dev.stannismod.stellurgy.libvulpes.util.MachineReach;
import dev.stannismod.stellurgy.navigation.*;
import dev.stannismod.stellurgy.network.PacketNavBodyInfo;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.ShipLedger;
import dev.stannismod.stellurgy.space.SpaceSubsystem;
import dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager;
import dev.stannismod.stellurgy.universe.InfoTier;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;

import javax.annotation.Nonnull;
import java.util.LinkedList;
import java.util.List;

/**
 * The ship's navigation computer: it holds the addresses the ship can jump to, and the one it is
 * currently aimed at.
 *
 * <p>Two crystal slots make the computer the place where knowledge is exchanged — a crystal brought
 * aboard can be copied into the ship's own without either losing an address, which is how a station,
 * a friend, or a survey ship hands over what it has learned.</p>
 *
 * <p>A target may come from the inserted crystal OR be typed in by hand. A hand-typed coordinate is
 * deliberately allowed: jumping to an address nobody has surveyed is a leap of faith — something may
 * already occupy the point you arrive at — and that risk is the reason to go and scan first.</p>
 *
 * <p>The computer is linked to its ship's flight computer by a RELATIVE offset, not an absolute
 * position, because a ship's blocks move as a body: the offset survives every relocation the ship
 * makes, an absolute position survives none of them.</p>
 */
public class TileNavigationComputer extends TileInventoryHatch
        implements IModularInventory, IButtonInventory, INetworkMachine, IGuiCallback,
        net.minecraft.util.ITickable, ISubsystemNetworkNode {

    /** The crystal being read FROM during a copy. */
    public static final int SLOT_SOURCE = 0;
    /** The ship's own crystal: the copy destination, and the source of jump targets. */
    public static final int SLOT_SHIP = 1;

    private static final byte NET_COPY = 0;
    private static final byte NET_ERASE_SOURCE = 1;
    private static final byte NET_CLEAR_TARGET = 2;
    private static final byte NET_PICK = 3;
    private static final byte NET_AIM_TYPED = 4;
    private static final byte NET_SYNC = 5;
    private static final byte NET_ARM = 6;
    private static final byte NET_SKY_LABELS = 7;
    private static final byte NET_INSPECT = 8;

    private static final String NBT_TARGET = "navTarget";
    private static final String NBT_HAS_TARGET = "navHasTarget";
    private static final String NBT_TARGET_DIM = "navTargetDim";
    private static final String NBT_TARGET_RESOLVED = "navTargetResolved";
    private static final String NBT_AFC_OFFSET = "afcOffset";
    private static final String NBT_SYNC_CHANNEL = "syncChannel";
    private static final String NBT_ARMED = "navArmed";
    private static final String NBT_SKY_LABELS = "navSkyLabels";

    /**
     * The cell the ship is currently aimed at, or {@code null} when the pilot has not chosen.
     *
     * <p>For a BODY target this is a DERIVED value — the computer's own prediction of where the body
     * will be when the ship comes out of hyperspace — and it is recomputed on the server every
     * {@link #FORECAST_INTERVAL_TICKS} and again at the moment the jump commits. For a hand-typed
     * CELL target it is simply what the pilot typed.</p>
     */
    private GalacticCoord target;

    /**
     * The body this ship is aimed at, or {@link Constants#INVALID_PLANET} when the target is a
     * hand-typed cell.
     *
     * <p>These are the two kinds of destination, and they are not the same kind. An address picked
     * off a crystal names a BODY: the pilot chose a planet, and a planet is somewhere that moves, so
     * the ship must stay aimed at the planet rather than at the point the planet was standing on.
     * A coordinate typed by hand names a CELL and nothing else — aiming at an unsurveyed point is a
     * deliberate leap of faith, and there is no body there to track.</p>
     */
    private int targetDim = Constants.INVALID_PLANET;

    /**
     * Whether the computer can currently say where its target IS. Only ever false for a BODY target
     * whose body it cannot locate — a dimension a pack update removed, or a registry that is not up.
     * Synced, because it is the reason the panel and the gate give the pilot.
     */
    private boolean targetResolved = true;

    /** Offset from this computer to its flight computer; {@code null} until the assembler links them. */
    private BlockPos flightComputerOffset;

    /** Whether the pilot has armed the jump at this console. See {@link #isArmed()}. */
    private boolean armed;

    /**
     * The pre-jump forecast snapshot, as the SERVER last computed it — numbers and verdict keys
     * only, never localised text, so the client renders it in the pilot's own language.
     *
     * <p>It is computed server-side and synced as data rather than recomputed on the client, because
     * every number in it — where the ship is, what its capacitor holds, how far the flight is — is
     * server-authoritative. A client that recomputed it would be guessing, and a pilot who commits to
     * a guess has been misled by his own instruments. It also carries the ship's own coordinate,
     * which is how the map knows where the ship stands without a packet of its own.</p>
     */
    private NBTTagCompound navForecastData = new NBTTagCompound();

    /** Sector triple of the last hand-typed aim, carried to the server by the typed-aim button. */
    private final long[] typed = new long[3];

    /** The channel this computer syncs its crystal on; 0 = on no channel, so it syncs with nobody. */
    private int syncChannel;

    public TileNavigationComputer() {
        super(2);
    }

    // ─── The jump target ───────────────────────────────────────────────────────

    /** Where this ship is aimed, or {@code null}. Read by the jump gate. */
    public GalacticCoord getTarget() {
        return target;
    }

    /**
     * Aim the ship at a bare CELL (or clear the aim with {@code null}) — the hand-typed mode. Nothing
     * is tracked: the coordinate is the destination. Re-aiming always disarms.
     */
    public void setTarget(GalacticCoord coord) {
        aim(coord, Constants.INVALID_PLANET, true);
    }

    /**
     * Aim the ship at a BODY. {@code observed} is where that body was last seen — used as the shown
     * aim until the first prediction lands, and as the honest last word if the body cannot be
     * located. Re-aiming always disarms.
     */
    public void setTargetBody(int dimId, GalacticCoord observed) {
        if (dimId == Constants.INVALID_PLANET) {
            setTarget(observed);
            return;
        }
        aim(observed, dimId, true);
        refreshTarget();
    }

    private void aim(GalacticCoord coord, int dimId, boolean disarming) {
        this.target = coord;
        this.targetDim = coord == null ? Constants.INVALID_PLANET : dimId;
        this.targetResolved = true;
        if (disarming) {
            // Changing where the ship is pointed cannot leave it armed at the old answer: the whole
            // point of arming at a console and firing at the helm is that the pilot committed to a
            // destination he had looked at.
            this.armed = false;
        }
        markDirty();
        if (world != null && !world.isRemote) {
            world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
        }
    }

    /** The body this ship is aimed at, or {@link Constants#INVALID_PLANET} for a hand-typed cell. */
    public int getTargetDim() {
        return targetDim;
    }

    /** Whether the computer can say where its target is. See {@link #targetResolved}. */
    public boolean isTargetResolved() {
        return targetResolved;
    }

    /**
     * Re-aim at the target BODY: predict where it will be when a jump started now would end, and
     * make that the ship's aim point. A no-op for a hand-typed cell (there is no body to follow) and
     * on the client (the aim is the server's answer; the client displays it).
     *
     * <p>Called on the console's own tick so the pilot watches a live aim, and again at the instant
     * the jump commits so the flight is priced from the freshest possible answer. Free — pure
     * arithmetic over the body's orbit.</p>
     */
    public void refreshTarget() {
        if (world == null || world.isRemote || targetDim == Constants.INVALID_PLANET) {
            return;
        }
        final UniverseRegistry registry = UniverseRegistry.get(world.getMinecraftServer());
        final dev.stannismod.stellurgy.dimension.DimensionManager dims =
                dev.stannismod.stellurgy.dimension.DimensionManager.getInstance();
        BlockPos afc = getFlightComputerPos();
        dev.stannismod.stellurgy.navigation.ShipNavigation nav = afc == null ? null
                : new dev.stannismod.stellurgy.navigation.ShipNavigation(world, afc, shipIdOf(afc));
        GalacticCoord origin = nav == null ? null : nav.currentCoord();
        final long speed = nav == null ? 0L : nav.plannedSpeed();
        // The SPACE clock, not a world's own. The aim is a prediction of where the target will be
        // when this flight ends, and the arrival is priced against SpaceSubsystem.spaceClock(); read
        // anything else here and the two disagree by however far the reader's clock has drifted from
        // the overworld's. `proxy.getWorldTimeUniversal(0)` looks like it asks for exactly this and
        // does not: its client implementation ignores the dimension argument and answers with the
        // player's CURRENT world, whose clock advances only while that world ticks.
        long now = SpaceSubsystem.spaceClock();

        GalacticCoord aimed = registry == null ? null : TargetPrediction.aimAt(targetDim, origin, now,
                new TargetPrediction.Ephemeris() {
                    @Override
                    public GalacticCoord addressAt(int dimId, long worldTick) {
                        // The STRICT lookup: a lenient one answers an unknown dimension with the
                        // overworld, which would quietly re-aim the ship at Earth.
                        dev.stannismod.stellurgy.dimension.DimensionProperties props =
                                dims.getDimensionPropertiesOrNull(dimId);
                        if (props == null) {
                            return null;
                        }
                        // The body's FULL address, not merely its cell: a moon shares its parent's
                        // cell but sits tens of thousands of blocks off its centre, and a ship
                        // dropped at the centre has not arrived at the moon.
                        java.util.Optional<GalacticCoord> at =
                                registry.addressForPlanet(props, worldTick);
                        return at.isPresent() ? at.get() : null;
                    }
                },
                new TargetPrediction.Flight() {
                    @Override
                    public long ticksFor(double distanceBlocks) {
                        return dev.stannismod.stellurgy.hyperdrive.JumpSpeed
                                .transitTicks(distanceBlocks, speed);
                    }
                },
                // Distances are measured through both cells' frames at the tick being priced: the
                // destination's frame is what moves over a jump, and it dominates a moon's own
                // offset by two orders of magnitude.
                registry);

        boolean resolved = aimed != null;
        // A target that cannot be located keeps its LAST KNOWN coordinate rather than being wiped:
        // the pilot's choice is not the computer's to discard over a registry that is momentarily
        // down, and the gate refuses the jump anyway while resolution is false.
        GalacticCoord next = resolved ? aimed : target;
        if (resolved == targetResolved && (next == null ? target == null : next.equals(target))) {
            return;
        }
        targetResolved = resolved;
        target = next;
        markDirty();
        world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
    }

    private java.util.UUID shipIdOf(BlockPos afc) {
        net.minecraft.tileentity.TileEntity te = world.getTileEntity(afc);
        return te instanceof TileAdvancedFlightComputer
                ? ((TileAdvancedFlightComputer) te).shipIdOrNull() : null;
    }

    // ─── Arming ────────────────────────────────────────────────────────────────

    /**
     * Whether the pilot has committed to this destination at the console.
     *
     * <p>Choosing where to go and choosing to go are two different acts, and they happen in two
     * different places. Arming is the first: it is done at the computer, with the forecast in front
     * of you, and it does not move the ship. The second happens at the helm, where the pilot can see
     * what is around him — which is exactly where you want somebody to be when a ship leaves.</p>
     */
    public boolean isArmed() {
        return armed && target != null;
    }

    /** Commit to the current destination. Refused with no target: there is nothing to commit to. */
    public boolean arm() {
        if (target == null) {
            return false;
        }
        armed = true;
        markDirty();
        return true;
    }

    /** Stand down. Called on abort, after a jump commits, and whenever the aim changes. */
    public void disarm() {
        if (armed) {
            armed = false;
            markDirty();
        }
    }

    // ─── The link to the ship's flight computer ────────────────────────────────

    /**
     * Bind this computer to the flight computer at {@code flightComputerPos}, storing the RELATIVE
     * offset so the link survives the ship's relocation into its own subspace.
     */
    public void linkToFlightComputer(BlockPos flightComputerPos) {
        this.flightComputerOffset = flightComputerPos == null ? null : flightComputerPos.subtract(pos);
        markDirty();
    }

    /** How often an UNLINKED console looks for a flight computer to adopt. Cheap and only while unlinked. */
    private static final int LINK_SCAN_INTERVAL_TICKS = 20;

    /**
     * Adopt the flight computer of the ship this console is standing in, when nothing linked one.
     *
     * <p>The assembler is what normally binds the pair, at the one moment it holds the whole craft —
     * so a console <b>added to a ship that is already assembled</b> was never linked to anything and
     * stayed inert forever, with no way for the player to bind it short of rebuilding the craft. That
     * is the only thing this covers: the console adopts the flight computer OF ITS OWN SHIP, the one
     * {@code ShipNavigation} looks for in the other direction.</p>
     *
     * <p>Off a ship there is no ship and nothing is adopted — a console standing on a planet next to
     * a flight computer must NOT silently bind itself to it.</p>
     *
     * <p><b>Identity, not a box — and the box was read in the wrong frame.</b> This used to accept
     * any flight computer inside the XZ span of the shipyard claim "nearest" the console's own
     * position. That lookup ranks ships by their TRANSFORM POSITION, which is where the hull floats
     * in the WORLD, while a console aboard a ship reports a SUBSPACE block — the two are different
     * frames and are nowhere near each other, so the ship it picked was whichever hull happened to
     * be flying closest to a coordinate in the shipyard region. With one craft in the world that is
     * always the right answer and the mistake is invisible; with two it is a coin toss, and the
     * claim it then measured against could equally admit a stranger's computer or reject this
     * console's own. The console knows which craft it belongs to — the block it occupies is claimed
     * by one — so a cheap type filter leaves a handful of tiles and only then is the identity
     * asked for.</p>
     *
     * <p>The REGISTERED id, never the live one: a console is adopted on ships nobody is standing
     * near — a docked craft, a world just reloaded — and the live lookup is null for exactly those.
     * The comparison is {@code mine.equals(theirs)}, so a candidate whose id cannot be resolved
     * fails to match instead of matching everything.</p>
     */
    private void adoptShipFlightComputer() {
        String myShip = dev.stannismod.stellurgy.integration.vs.VSIntegration
                .shipIdOfBlock(world, pos);
        if (myShip == null) {
            return; // not aboard a ship — there is nothing to adopt
        }
        for (net.minecraft.tileentity.TileEntity te
                : world.loadedTileEntityList.toArray(new net.minecraft.tileentity.TileEntity[0])) {
            if (!(te instanceof TileAdvancedFlightComputer)) {
                continue;
            }
            BlockPos afc = te.getPos();
            if (!myShip.equals(dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .shipIdOfBlock(world, afc))) {
                continue; // another ship's flight computer
            }
            linkToFlightComputer(afc);
            world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
            return;
        }
    }

    /** The linked flight computer's position, or {@code null} when this computer is not on a ship. */
    public BlockPos getFlightComputerPos() {
        return flightComputerOffset == null ? null : pos.add(flightComputerOffset);
    }

    public boolean isLinked() {
        return flightComputerOffset != null;
    }

    // ─── Crystals ──────────────────────────────────────────────────────────────

    /**
     * Seed a crystal the moment it is put into this computer. This is the first time the game can be
     * sure a real world is available to read the starter addresses from.
     */
    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {
        super.setInventorySlotContents(slot, stack);
        if (world != null && !world.isRemote) {
            ItemMemoryCrystal.ensureSeeded(getStackInSlot(slot), world);
        }
    }

    /** The addresses on the ship's own crystal; empty when no crystal is inserted. */
    public CrystalMemory shipCrystal() {
        return ItemMemoryCrystal.memoryOf(getStackInSlot(SLOT_SHIP));
    }

    /**
     * Copy the source crystal into the ship's crystal — add-only, keeping the fresher record of any
     * address both know. Returns the number of addresses the ship's crystal gained or refreshed.
     */
    public int copySourceIntoShipCrystal() {
        ItemStack shipStack = getStackInSlot(SLOT_SHIP);
        if (!ItemMemoryCrystal.isCrystal(shipStack)) {
            return 0;
        }
        CrystalMemory ship = ItemMemoryCrystal.memoryOf(shipStack);
        int changed = ship.copyFrom(ItemMemoryCrystal.memoryOf(getStackInSlot(SLOT_SOURCE)));
        if (changed > 0) {
            ItemMemoryCrystal.writeMemory(shipStack, ship);
            markDirty();
        }
        return changed;
    }

    /** Blank the source crystal. The ship's own crystal is never touched by this. */
    public void eraseSourceCrystal() {
        ItemStack source = getStackInSlot(SLOT_SOURCE);
        if (ItemMemoryCrystal.isCrystal(source)) {
            ItemMemoryCrystal.writeMemory(source, new CrystalMemory());
            markDirty();
        }
    }

    // ─── Inventory ─────────────────────────────────────────────────────────────

    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    @Override
    public boolean isItemValidForSlot(int slot, @Nonnull ItemStack stack) {
        return ItemMemoryCrystal.isCrystal(stack);
    }

    // ─── GUI ───────────────────────────────────────────────────────────────────

    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        // The console's window is a custom container now, not a module grid; the interface stays
        // implemented so libVulpes' machinery never sees a console it cannot ask about.
        return new LinkedList<ModuleBase>();
    }

    // ─── The forecast ──────────────────────────────────────────────────────────

    /** How often the console refreshes its numbers. Fast enough to feel live, slow enough to be free. */
    private static final int FORECAST_INTERVAL_TICKS = 20;

    @Override
    public void update() {
        if (world == null) {
            return;
        }
        if (world.isRemote) {
            // The forecast is the server's answer; the client tile only holds the synced fields it
            // arrived in — there is nothing to refresh here, only something to display.
            return;
        }
        long t = world.getTotalWorldTime();
        // A per-position phase, never a random jitter and never a changed period: every console in
        // a base ticks the same total-world clock, and without a phase they would all compute their
        // forecast on the same tick — one peak N times the average, invisible in a one-console dev
        // world and felt as a hitch in every real one.
        int fPhase = NavPhase.phase(pos.getX(), pos.getY(), pos.getZ(), FORECAST_INTERVAL_TICKS);
        if (Math.floorMod(t + fPhase, (long) FORECAST_INTERVAL_TICKS) != 0L) {
            return;
        }
        if (!isLinked() && Math.floorMod(t
                + NavPhase.phase(pos.getX(), pos.getY(), pos.getZ(), LINK_SCAN_INTERVAL_TICKS),
                (long) LINK_SCAN_INTERVAL_TICKS) == 0L) {
            adoptShipFlightComputer();
        }
        // Follow the target body before the forecast is priced, so the ETA and the flight cost the
        // pilot reads describe the flight the ship would actually make.
        refreshTarget();
        refreshServerForecast();
    }

    /**
     * What this ship's jump would cost and how long it would take — assembled from the ship's real
     * machines, so a pilot reading it is reading his own drive rather than a table. Numbers and
     * lang KEYS only: the client localises, the server never does, so one snapshot serves every
     * language and a dedicated server never touches a string it has no business forming.
     */
    private NBTTagCompound computeForecastSnapshot() {
        NBTTagCompound out = new NBTTagCompound();
        // The ship's own coordinate rides in the same snapshot the forecast does — it is one sync
        // channel either way, and the map needs the ship's position on exactly the same schedule.
        GalacticCoord sc = shipCoord();
        out.setBoolean("hasShipCoord", sc != null);
        if (sc != null) {
            NBTTagCompound scTag = new NBTTagCompound();
            sc.writeToNBT(scTag);
            out.setTag("shipCoord", scTag);
        }
        BlockPos afc = getFlightComputerPos();
        out.setBoolean("linked", afc != null);
        if (afc == null) {
            return out;
        }
        java.util.UUID shipId = null;
        net.minecraft.tileentity.TileEntity afcTe = world.getTileEntity(afc);
        if (afcTe instanceof TileAdvancedFlightComputer) {
            shipId = ((TileAdvancedFlightComputer) afcTe).shipIdOrNull();
        }
        dev.stannismod.stellurgy.navigation.ShipNavigation nav =
                new dev.stannismod.stellurgy.navigation.ShipNavigation(world, afc, shipId);
        dev.stannismod.stellurgy.hyperdrive.ShipDrive drive = nav.drive();
        dev.stannismod.stellurgy.hyperdrive.ShipDriveStats stats = drive.stats();
        out.setLong("drivePower", stats.drivePower());
        out.setLong("capCharge", drive.capacitorCharge());
        out.setLong("burstCost", stats.burstCost());
        out.setInteger("capCount", drive.capacitors().size());
        out.setLong("capCapacity", drive.capacitorCapacity());
        long cooldown = drive.cooldownTicks();
        out.setBoolean("hasCooldown", cooldown > 0L);
        out.setLong("cooldownSec", cooldown / 20L);
        boolean hasTarget = target != null;
        out.setBoolean("hasTarget", hasTarget);
        boolean directCrossing = hasTarget && nav.plannedJumpIsDirect();
        out.setBoolean("directCrossing", directCrossing);
        boolean hasTravel = hasTarget && !directCrossing;
        out.setBoolean("hasEta", hasTravel);
        if (hasTravel) {
            out.setLong("etaSec", nav.plannedTransitTicks() / 20L);
        }
        out.setBoolean("hasFlightCost", hasTravel);
        if (hasTravel) {
            out.setLong("storedEnergy", nav.storedEnergy());
            out.setLong("flightCost", nav.flightEnergyCost());
        }
        dev.stannismod.stellurgy.hyperdrive.JumpWindow.Coverage coverage = drive.coverage();
        boolean hasHullExposed = coverage != null && !coverage.complete();
        out.setBoolean("hasHullExposed", hasHullExposed);
        if (hasHullExposed) {
            out.setLong("uncoveredBlocks", coverage.uncoveredBlocks());
        }
        dev.stannismod.stellurgy.navigation.JumpGate.Verdict verdict =
                dev.stannismod.stellurgy.navigation.JumpGate.check(nav);
        if (!verdict.allowed()) {
            out.setString("verdictKey", verdict.firstMessage());
            out.setInteger("verdictTone", 2);
        } else if (verdict.needsConfirmation()) {
            out.setString("verdictKey", verdict.firstMessage() != null
                    ? verdict.firstMessage() : "msg.navcomputer.ready");
            out.setInteger("verdictTone", 1);
        } else {
            out.setString("verdictKey", "msg.navcomputer.ready");
            out.setInteger("verdictTone", 0);
        }
        return out;
    }

    /**
     * Recompute the snapshot and push it iff it changed. The compound comparison covers every
     * number and the ship coordinate at once, so an unchanged second costs nothing — and a command
     * that changed nothing sends nothing, which is what keeps the wire quiet under a held button.
     */
    private void refreshServerForecast() {
        if (world == null || world.isRemote) {
            return;
        }
        NBTTagCompound fresh = computeForecastSnapshot();
        if (!fresh.equals(navForecastData)) {
            navForecastData = fresh;
            markDirty();
            world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
        }
    }

    @Override
    public void onModuleUpdated(ModuleBase module) {
        // The typed-aim boxes are widgets of the console's own window now; nothing on the module
        // path can reach them, and the interface method stays so the callback contract holds.
    }

    @Override
    public String getModularInventoryName() {
        return StellurgyBlocks.blockNavigationComputer.getLocalizedName();
    }

    @Override
    public boolean canBeUsedBy(EntityPlayer player) {
        return MachineReach.reaches(player, this);
    }

    @Override
    public boolean canInteractWithContainer(EntityPlayer player) {
        return canBeUsedBy(player);
    }

    @Override
    public void onInventoryButtonPressed(int buttonId) {
        // The console's buttons are widgets of its own window and speak the machine-packet wire
        // directly; this legacy module callback has nothing left to route.
    }

    /** Which listed address the client last clicked; travels to the server with {@link #NET_PICK}. */
    private int pickIndex;

    /**
     * Whether this console asks the cell sky to write each body's name and distance beside it.
     * Default ON. Persisted here and applied client-side by {@code SkyLabels} when the tile's
     * state syncs.
     */
    private boolean skyLabels = true;

    /** Whether this console currently asks for body labels in the sky. */
    public boolean skyLabelsEnabled() {
        return skyLabels;
    }

    // ─── The site's knowledge network ─────────────────────────────────────────

    /**
     * The computer is the installed database of the knowledge network: whatever measurements its
     * crystals hold are what a crafting site standing in the same network reaches. Membership is
     * all this establishes — the evidence gate asks what the shared component holds, never what
     * flows over it, so the domain's components span every registered node and this computer
     * joins the site its position reaches.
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

    /**
     * The measurements every crystal in this computer carries — both slots, because a crystal
     * being copied from is held by the site exactly as long as it is inserted. An empty slot, or
     * a stack that carries no measurements, contributes nothing; evidence is never manufactured
     * here, only read off what is physically inserted.
     */
    public List<dev.stannismod.stellurgy.measurement.MeasurementLog> heldMeasurements() {
        List<dev.stannismod.stellurgy.measurement.MeasurementLog> held =
                new LinkedList<>();
        for (int slot = 0; slot < getSizeInventory(); slot++) {
            ItemStack stack = getStackInSlot(slot);
            if (stack.getItem() instanceof dev.stannismod.stellurgy.item.IMeasurementCarrier) {
                held.add(((dev.stannismod.stellurgy.item.IMeasurementCarrier) stack.getItem()).measurementsOf(stack));
            }
        }
        return held;
    }

    // ─── Network ───────────────────────────────────────────────────────────────

    @Override
    public void writeDataToNetwork(ByteBuf out, byte id) {
        if (id == NET_PICK) {
            out.writeInt(pickIndex);
        } else if (id == NET_SYNC) {
            out.writeInt(syncChannel);
        } else if (id == NET_AIM_TYPED) {
            out.writeLong(typed[0]);
            out.writeLong(typed[1]);
            out.writeLong(typed[2]);
        }
    }

    @Override
    public void readDataFromNetwork(ByteBuf in, byte packetId, NBTTagCompound nbt) {
        if (packetId == NET_PICK) {
            nbt.setInteger("pick", in.readInt());
        } else if (packetId == NET_SYNC) {
            nbt.setInteger("channel", in.readInt());
        } else if (packetId == NET_AIM_TYPED) {
            nbt.setLong("sx", in.readLong());
            nbt.setLong("sy", in.readLong());
            nbt.setLong("sz", in.readLong());
        } else if (packetId == NET_INSPECT) {
            nbt.setInteger("inspect", in.readInt());
        }
    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id, NBTTagCompound nbt) {
        if (side.isClient()) {
            return; // every one of these mutates the ship's knowledge: the server owns it
        }
        if (id == NET_COPY) {
            copySourceIntoShipCrystal();
        } else if (id == NET_ERASE_SOURCE) {
            eraseSourceCrystal();
        } else if (id == NET_CLEAR_TARGET) {
            setTarget(null);
        } else if (id == NET_PICK) {
            List<CrystalEntry> known = shipCrystal().list();
            int index = nbt.getInteger("pick");
            if (index >= 0 && index < known.size()) {
                CrystalEntry entry = known.get(index);
                // A listed address names a BODY. Picking it aims at that body, not at the point the
                // body was standing on when the crystal was written.
                setTargetBody(entry.dimId(), entry.coord());
                answerBodyInfo(player, entry);
            }
        } else if (id == NET_SYNC) {
            syncChannel = nbt.getInteger("channel");
            markDirty();
            syncOnChannel();
        } else if (id == NET_AIM_TYPED) {
            // A hand-typed address is legal and deliberately unvetted - the risk of arriving where
            // something already is IS the mechanic.
            setTarget(GalacticCoord.ofSectorLocal(
                    nbt.getLong("sx"), nbt.getLong("sy"), nbt.getLong("sz"), 0L, 0L, 0L));
        } else if (id == NET_SKY_LABELS) {
            skyLabels = !skyLabels;
            markDirty();
            if (world != null) {
                // The clients that can see this console are the ones this setting is for; the tile's
                // own state sync is what carries it, so the toggle costs no packet of its own.
                world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
            }
            tell(player, skyLabels ? "msg.navcomputer.labelson" : "msg.navcomputer.labelsoff");
        } else if (id == NET_ARM) {
            if (isArmed()) {
                disarm();
                tell(player, "msg.jump.disarmed");
            } else if (arm()) {
                tell(player, "msg.jump.armed");
            } else {
                tell(player, JumpGate.MSG_NO_TARGET);
            }
            if (world != null) {
                world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 3);
            }
        } else if (id == NET_INSPECT) {
            List<CrystalEntry> known = shipCrystal().list();
            int index = nbt.getInteger("inspect");
            if (index < 0 || index >= known.size()) return;
            CrystalEntry selectedEntry = known.get(index);
            answerSelectedBodyInfo(player, selectedEntry);
        }
        // Immediate feedback: a command that changed the snapshot pushes it now instead of making
        // the pilot wait out the tick phase; one that changed nothing sends nothing.
        refreshServerForecast();
    }

    private static void tell(EntityPlayer player, String langKey) {
        if (player != null) {
            player.sendMessage(new net.minecraft.util.text.TextComponentTranslation(langKey));
        }
    }

    // --- Base <-> ship crystal sync -------------------------------------------

    /** The channel this computer syncs on; 0 means it talks to nobody. */
    public int getSyncChannel() {
        return syncChannel;
    }

    public void setSyncChannel(int channel) {
        this.syncChannel = channel;
        markDirty();
    }

    /**
     * Bring every other navigation computer on this channel into step with this one, in BOTH
     * directions. A base and its ship end up holding the same addresses, each with the fresher of the
     * two observations, and neither loses anything it knew.
     *
     * <p>Channel 0 syncs with nobody: a computer no one set a channel on must not silently pool its
     * knowledge with every other ship on the server.</p>
     */
    public int syncOnChannel() {
        if (world == null || world.isRemote || syncChannel == 0) {
            return 0;
        }
        ItemStack ourStack = getStackInSlot(SLOT_SHIP);
        if (!ItemMemoryCrystal.isCrystal(ourStack)) {
            return 0;
        }
        int changed = 0;
        CrystalMemory ours = ItemMemoryCrystal.memoryOf(ourStack);
        for (net.minecraft.world.WorldServer peerWorld
                : net.minecraftforge.common.DimensionManager.getWorlds()) {
            net.minecraft.tileentity.TileEntity[] tiles = peerWorld.loadedTileEntityList
                    .toArray(new net.minecraft.tileentity.TileEntity[0]);
            for (net.minecraft.tileentity.TileEntity te : tiles) {
                if (!(te instanceof TileNavigationComputer) || te == this) {
                    continue;
                }
                TileNavigationComputer peer = (TileNavigationComputer) te;
                if (peer.getSyncChannel() != syncChannel) {
                    continue;
                }
                ItemStack peerStack = peer.getStackInSlot(SLOT_SHIP);
                if (!ItemMemoryCrystal.isCrystal(peerStack)) {
                    continue;
                }
                CrystalMemory theirs = ItemMemoryCrystal.memoryOf(peerStack);
                int delta = CrystalSync.sync(ours, theirs);
                if (delta > 0) {
                    ItemMemoryCrystal.writeMemory(peerStack, theirs);
                    peer.markDirty();
                    changed += delta;
                }
            }
        }
        if (changed > 0) {
            ItemMemoryCrystal.writeMemory(ourStack, ours);
            markDirty();
        }
        return changed;
    }

    // ─── The redacted answer channel ───────────────────────────────────────────

    /**
     * Send {@code player} what this ship has earned the right to know about {@code entry}'s body.
     * The redaction happens HERE, on the server: a field the pilot has not earned never reaches his
     * client at all, so no client-side change can reveal it.
     */
    private void answerBodyInfo(EntityPlayer player, CrystalEntry entry) {
        if (!(player instanceof net.minecraft.entity.player.EntityPlayerMP) || world == null) {
            return;
        }
        UniverseRegistry registry = UniverseRegistry.get(world.getMinecraftServer());
        if (registry == null) {
            return;
        }
        // Found by IDENTITY where the entry has one: the body has moved since the entry was written,
        // so looking it up by the recorded coordinate would find nothing exactly when the pilot most
        // wants to be told what he just aimed at.
        SystemBody body = null;
        GalacticCoord where = entry.namesBody() && target != null ? target : entry.coord();
        for (SystemBody candidate : registry.bodiesAt(where)) {
            // Without an identity, the crystal holds a COORDINATE the pilot wrote down, and what he
            // wrote down is a cell name: comparing the whole address would fail for a moon the
            // moment it moved off the point it was observed at, which is within the minute.
            if (entry.namesBody()
                    ? candidate.dimId() == entry.dimId()
                    : where.sameCell(candidate.name())) {
                body = candidate;
                break;
            }
        }
        if (body == null) {
            return; // an address with nothing at it: the pilot finds that out by going there
        }
        long now = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
        InfoTier tier = NavInfoRedaction.tierFor(shipCoord(), body.name(),
                registry.distanceBetween(shipCoord(), body.addressAt(now), now), entry.detail());
        PacketHandler.sendToPlayer(PacketNavBodyInfo.of(tier,
                NavInfoRedaction.redact(NavBodyView.of(body, entry), tier)),
                (net.minecraft.entity.player.EntityPlayerMP) player);
    }

    /**
     * Send {@code player} what this ship has earned the right to know about the body a SINGLE CLICK
     * landed on — the entry's own recorded cell, never the ship's current jump target. Inlined
     * beside {@link #answerBodyInfo} rather than shared with it on purpose: the two answer different
     * questions (what did I just aim at vs. what is this pin) and their lookup lines must stay
     * independent.
     */
    private void answerSelectedBodyInfo(EntityPlayer player, CrystalEntry entry) {
        if (!(player instanceof net.minecraft.entity.player.EntityPlayerMP) || world == null) {
            return;
        }
        UniverseRegistry registry = UniverseRegistry.get(world.getMinecraftServer());
        if (registry == null) {
            return;
        }
        SystemBody body = null;
        GalacticCoord where = entry.coord();
        for (SystemBody candidate : registry.bodiesAt(where)) {
            if (entry.namesBody()
                    ? candidate.dimId() == entry.dimId()
                    : where.sameCell(candidate.name())) {
                body = candidate;
                break;
            }
        }
        if (body == null) {
            return;
        }
        long now = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
        InfoTier tier = NavInfoRedaction.tierFor(shipCoord(), body.name(),
                registry.distanceBetween(shipCoord(), body.addressAt(now), now), entry.detail());
        PacketHandler.sendToPlayer(PacketNavBodyInfo.of(tier,
                NavInfoRedaction.redact(NavBodyView.of(body, entry), tier)),
                (net.minecraft.entity.player.EntityPlayerMP) player);
    }

    /** Where this ship currently is, per the ledger, or {@code null} when it is not a settled ship. */
    public GalacticCoord shipCoord() {
        SpaceSubsystem stack = dev.stannismod.stellurgy.Stellurgy.spaceSubsystem();
        BlockPos afc = getFlightComputerPos();
        if (stack == null || afc == null || world == null) {
            return null;
        }
        net.minecraft.tileentity.TileEntity te = world.getTileEntity(afc);
        if (!(te instanceof TileAdvancedFlightComputer)) {
            return null;
        }
        ShipLedger.Entry entry = stack.ledger.get(((TileAdvancedFlightComputer) te).getOrCreateShipId());
        return entry == null ? null : entry.coord;
    }

    /**
     * Where the ship stands, from the SYNCED snapshot — the client's answer, safe on both sides.
     * Never calls the ledger lookup: that is the server's own path, and a client calling it would be
     * reading state it was never given.
     */
    public GalacticCoord syncedShipCoord() {
        return (navForecastData != null && navForecastData.getBoolean("hasShipCoord"))
                ? GalacticCoord.readFromNBT(navForecastData.getCompoundTag("shipCoord")) : null;
    }

    /**
     * The synced forecast snapshot, copied out defensively: the caller may read anything it likes
     * and can never reach the live compound the next sync overwrites.
     */
    public NBTTagCompound syncedForecastData() {
        return navForecastData == null ? new NBTTagCompound() : navForecastData.copy();
    }

    // ─── NBT ───────────────────────────────────────────────────────────────────

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        nbt.setBoolean(NBT_HAS_TARGET, target != null);
        if (target != null) {
            NBTTagCompound sub = new NBTTagCompound();
            target.writeToNBT(sub);
            nbt.setTag(NBT_TARGET, sub);
        }
        if (flightComputerOffset != null) {
            nbt.setLong(NBT_AFC_OFFSET, flightComputerOffset.toLong());
        }
        nbt.setInteger(NBT_TARGET_DIM, targetDim);
        nbt.setBoolean(NBT_TARGET_RESOLVED, targetResolved);
        nbt.setInteger(NBT_SYNC_CHANNEL, syncChannel);
        nbt.setBoolean(NBT_ARMED, armed);
        nbt.setBoolean(NBT_SKY_LABELS, skyLabels);
        nbt.setTag("navForecastData", navForecastData == null ? new NBTTagCompound() : navForecastData.copy());
        return nbt;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        target = nbt.getBoolean(NBT_HAS_TARGET)
                ? GalacticCoord.readFromNBT(nbt.getCompoundTag(NBT_TARGET))
                : null;
        flightComputerOffset = nbt.hasKey(NBT_AFC_OFFSET)
                ? BlockPos.fromLong(nbt.getLong(NBT_AFC_OFFSET))
                : null;
        targetDim = nbt.hasKey(NBT_TARGET_DIM)
                ? nbt.getInteger(NBT_TARGET_DIM) : Constants.INVALID_PLANET;
        targetResolved = !nbt.hasKey(NBT_TARGET_RESOLVED) || nbt.getBoolean(NBT_TARGET_RESOLVED);
        syncChannel = nbt.getInteger(NBT_SYNC_CHANNEL);
        armed = nbt.getBoolean(NBT_ARMED);
        // Default ON: the label is a diagnostic before it is a player affordance — it is how anyone
        // reads that a body is receding without a probe — so a console that has never been touched
        // shows it. An absent key therefore means ON, not OFF.
        skyLabels = !nbt.hasKey(NBT_SKY_LABELS) || nbt.getBoolean(NBT_SKY_LABELS);
        if (world != null && world.isRemote) {
            // This is the whole wire for the toggle: the console already ships its state to the
            // clients that can see it, and the sky is drawn client-side.
            dev.stannismod.stellurgy.client.render.planet.SkyLabels.setConsoleEnabled(world, skyLabels);
        }
        navForecastData = nbt.getCompoundTag("navForecastData").copy();
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        return writeToNBT(super.getUpdateTag());
    }

    /**
     * Ship this tile's state to the client whenever it changes.
     *
     * <p>{@code getUpdateTag} alone only covers the moment the CHUNK is sent — the initial load. A
     * later {@code notifyBlockUpdate} is delivered through {@code getUpdatePacket}, and vanilla's
     * default returns {@code null}: nothing in this tile's ancestry
     * ({@code TileInventoryHatch} → {@code TilePointer} → {@code TileEntity}) overrides it. So every
     * server-side change this console makes — the target it was aimed at, the armed flag, the
     * forecast it recomputes every second — reached the client exactly never, and the panel showed
     * whatever was true when the player walked up to it. Refreshing the readouts from client state
     * (which this class also does) cannot help while that state is frozen; this is the half that
     * unfreezes it.</p>
     */
    @Override
    public net.minecraft.network.play.server.SPacketUpdateTileEntity getUpdatePacket() {
        return new net.minecraft.network.play.server.SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }

    @Override
    public void onDataPacket(net.minecraft.network.NetworkManager net,
                             net.minecraft.network.play.server.SPacketUpdateTileEntity packet) {
        readFromNBT(packet.getNbtCompound());
    }
}
