package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.atmosphere.AtmosphereHandler;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.satellite.SatelliteSpyTelescope;
import dev.stannismod.stellurgy.satellite.SatelliteWeatherController;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.stations.SpaceStationObject;
import net.minecraft.block.state.IBlockState;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import java.util.*;

/**
 * Test-only {@code /stellurgytest} command tree.
 *
 * <p>Registered ONLY when system property {@code stellurgy.tests=true}
 * is present (see {@code Stellurgy#serverStarting} dispatch). Commands
 * exposed by this class must NOT be available in normal gameplay — they exist
 * to give scenario tests deterministic, side-effect-free observability into
 * server-side state.</p>
 *
 * <p>Output format is a stable, parseable single-line JSON-like blob so that
 * {@code TestClient.execute(...)} can capture it via the standard "say marker"
 * protocol of the reusable test framework.</p>
 */
public class TestProbeCommand extends CommandBase {


    /**
     * The event types that make up a position-writer timeline: who moved a body, who seated it and
     * who stood it up. Named once, because two verbs read the same slice for the same reason.
     * Effectively final, process lifetime: built once at class initialisation. Nothing writes the array.
     */
    // A body can be moved by being PLACED or by being handed a velocity, and a report that counts
    // only the first reads as "nothing moved it" for the second.
    private static final String[] WRITER_EVENTS = {"pos_jump", "vel_jump", "mount", "dismount"};


    /**
     * The break-refusing listener {@code damage guard} drives. It belongs to the same server this
     * command does: both are made in {@link TestProbeCommandRegistration} when that server starts, and
     * the listener leaves the bus when the server stops.
     */
    final WeaponFireVetoProbe veto;


    /**
     * The e2e gate of the same server, told by {@code e2e walk-begins} that the player's walk has begun.
     * Made with this command in {@link TestProbeCommandRegistration}, and gone with the server.
     */
    private final E2EModeGate gate;

    /** References owned by this server's probe, retained only for explicit host-lifetime scenarios. */
    private final Map<String, dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore> rememberedDriverCores = new HashMap<>();


    TestProbeCommand(WeaponFireVetoProbe veto, E2EModeGate gate) {
        this.veto = veto;
        this.gate = gate;
    }


    // Verb families, split out of this class as packaging-only moves;
    // each holds one probe-verb family's handlers and reaches shared
    // state back through probe.
    final CombatVerbs combat = new CombatVerbs(this);
    final VsVerbs vs = new VsVerbs(this);
    final TelescopeDriveNavVerbs telescopeDriveNav = new TelescopeDriveNavVerbs(this);
    final SpaceVerbs space = new SpaceVerbs(this);
    final CelestialVerbs celestial = new CelestialVerbs(this);
    final RocketMissionVerbs rocketMission = new RocketMissionVerbs(this);
    final StationVerbs station = new StationVerbs(this);
    final SatelliteVerbs satellite = new SatelliteVerbs(this);
    final MachineVerbs machine = new MachineVerbs(this);
    final EnvironmentVerbs environment = new EnvironmentVerbs(this);
    final ArrangeVerbs arrange = new ArrangeVerbs(this);
    final TileDriverEnergyVerbs tileDriverEnergy = new TileDriverEnergyVerbs(this);
    final InfraVerbs infra = new InfraVerbs(this);
    final FixtureVerbs fixture = new FixtureVerbs(this);
    final ItemFluidVerbs itemFluid = new ItemFluidVerbs(this);
    final EntityVerbs entity = new EntityVerbs(this);
    final PlayerChatVerbs playerChat = new PlayerChatVerbs(this);
    final WorldAdminVerbs worldAdmin = new WorldAdminVerbs(this);
    final VulpesPacketVerbs vulpesPacket = new VulpesPacketVerbs(this);

    @Override
    @Nonnull
    public String getName() {
        return "stellurgytest";
    }


    @Override
    @Nonnull
    public String getUsage(@Nonnull ICommandSender sender) {
        return "/stellurgytest <registry|dim|planet|weather|atmosphere|oxygen|rocket|station|satellite|machine|terraforming|worldgen|commands|energy|infra|place|fill|fixture|tile|hatch|selector>";
    }


    @Override
    public int getRequiredPermissionLevel() {
        return 4;
    }


    @Override
    @ParametersAreNonnullByDefault
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"missing subcommand\",\"usage\":\"" + getUsage(sender) + "\"}");
            return;
        }
        // A verb added below declares its kind in ProbeVerbKind; until it does, a harness server of either
        // mode refuses it before this method is reached (E2EModeGate).
        try {
            switch (args[0].toLowerCase()) {
                case "clock":
                    worldAdmin.handleClock(server, sender);
                    break;
                case "e2e":
                    // The harness's record that an e2e's player made his first input: from here on the
                    // gate admits no build. Answers whether this server judges an e2e at all.
                    if (args.length == 2 && "walk-begins".equalsIgnoreCase(args[1])) {
                        gate.walkBegins();
                        ProbeShared.send(sender, "{\"ok\":true,\"walkBegan\":true,\"servesAnE2E\":" + gate.servesAnE2E() + "}");
                    } else if (args.length == 2 && E2EModeGate.FILLED_SPACE_CHEST.equalsIgnoreCase("e2e " + args[1])) {
                        arrange.handTheFilledSpaceChest(server, sender);
                    } else if (args.length >= 3 && E2EModeGate.HANDED_RECORD_STICK.equalsIgnoreCase("e2e " + args[1])) {
                        arrange.handTheRawSeriesStick(server, sender, ProbeShared.tail(args));
                    } else if (args.length >= 4 && E2EModeGate.HANDED_MONOPROP_TANKS.equalsIgnoreCase("e2e " + args[1])) {
                        arrange.handTheMonopropTanks(server, sender, args[2], args[3]);
                    } else {
                        ProbeShared.send(sender, "{\"error\":\"usage: e2e walk-begins | " + E2EModeGate.FILLED_SPACE_CHEST
                                + " | " + E2EModeGate.HANDED_RECORD_STICK + " <json records>"
                                + " | " + E2EModeGate.HANDED_MONOPROP_TANKS + " <fluid> <count>\"}");
                    }
                    break;
                case "arrange":
                    arrange.handleTypedArrangement(server, sender, ProbeShared.tail(args));
                    break;
                case "gravity":
                    celestial.handleGravity(server, sender, ProbeShared.tail(args));
                    break;
                case "registry":
                    space.handleRegistry(sender, ProbeShared.tail(args));
                    break;
                case "vs":
                    vs.handleVs(sender, ProbeShared.tail(args));
                    break;
                case "space":
                    space.handleSpace(server, sender, ProbeShared.tail(args));
                    break;
                case "nav":
                    telescopeDriveNav.handleNav(server, sender, ProbeShared.tail(args));
                    break;
                case "drive":
                    telescopeDriveNav.handleDrive(server, sender, ProbeShared.tail(args));
                    break;
                case "telescope":
                    telescopeDriveNav.handleTelescope(server, sender, ProbeShared.tail(args));
                    break;
                case "dim":
                    celestial.handleDim(sender, ProbeShared.tail(args));
                    break;
                case "planet":
                    celestial.handlePlanet(sender, ProbeShared.tail(args));
                    break;
                case "first-probe":
                    celestial.handleFirstProbe(server, sender, ProbeShared.tail(args));
                    break;
                case "weather":
                    celestial.handleWeather(server, sender, ProbeShared.tail(args));
                    break;
                case "rocket":
                    rocketMission.handleRocket(server, sender, ProbeShared.tail(args));
                    break;
                case "gas-harvest-fixture":
                    try {
                        GasHarvestFixtureProbe.handle(server, sender, ProbeShared.tail(args));
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        throw new IllegalStateException("Gas harvest fixture " + args[1] + " failed: " + e
                                + " at " + (e.getStackTrace().length == 0 ? "unknown frame" : e.getStackTrace()[0]), e);
                    }
                    break;
                case "galacticraft":
                    // galacticraft suffocate -- GalactiCraft's pre-suffocation event posted for the headless
                    // player (ensure-fake first), answering whether a subscriber cancelled it. Reached only
                    // when the mod is loaded, so no GalactiCraft type is loaded on a server without it.
                    if (!net.minecraftforge.fml.common.Loader.isModLoaded("galacticraftcore")) {
                        ProbeShared.send(sender, "{\"error\":\"galacticraftcore is not loaded\",\"loaded\":false}");
                    } else if (args.length != 2 || !"suffocate".equalsIgnoreCase(args[1])) {
                        ProbeShared.send(sender, "{\"error\":\"usage: galacticraft suffocate\",\"loaded\":true}");
                    } else if (fakePlayer == null) {
                        ProbeShared.send(sender, "{\"error\":\"no headless player -- player ensure-fake first\",\"loaded\":true}");
                    } else {
                        ProbeShared.send(sender, "{\"ok\":true,\"loaded\":true,\"cancelled\":"
                                + GalacticraftProbe.suffocationCancelled(fakePlayer) + "}");
                    }
                    break;
                case "crafts":
                    rocketMission.handleCrafts(server, sender, ProbeShared.tail(args));
                    break;
                case "assembler":
                    rocketMission.handleAssembler(server, sender, ProbeShared.tail(args));
                    break;
                case "station":
                    station.handleStation(sender, ProbeShared.tail(args));
                    break;
                case "satellite":
                    satellite.handleSatellite(server, sender, ProbeShared.tail(args));
                    break;
                case "satellite-builder":
                    satellite.handleSatelliteBuilder(server, sender, ProbeShared.tail(args));
                    break;
                case "satellite-terminal":
                    satellite.handleSatelliteTerminal(server, sender, ProbeShared.tail(args));
                    break;
                case "guidance":
                    satellite.handleGuidance(server, sender, ProbeShared.tail(args));
                    break;
                case "atmosphere":
                    environment.handleAtmosphere(server, sender, ProbeShared.tail(args));
                    break;
                case "oxygen":
                    environment.handleOxygen(server, sender, ProbeShared.tail(args));
                    break;
                case "machine":
                    machine.handleMachine(server, sender, ProbeShared.tail(args));
                    break;
                case "terraforming":
                    celestial.handleTerraforming(sender, ProbeShared.tail(args));
                    break;
                case "worldgen":
                    celestial.handleWorldgen(server, sender, ProbeShared.tail(args));
                    break;
                case "commands":
                    tileDriverEnergy.handleCommands(server, sender, ProbeShared.tail(args));
                    break;
                case "energy":
                    tileDriverEnergy.handleEnergy(server, sender, ProbeShared.tail(args));
                    break;
                case "driver":
                    handleDriver(server, sender, ProbeShared.tail(args));
                    break;
                case "craft-reading":
                    if (args.length != 3) throw new IllegalArgumentException("craft-reading <dimension> <ship UUID>");
                    WorldServer craftWorld = net.minecraftforge.common.DimensionManager.getWorld(Integer.parseInt(args[1]));
                    if (craftWorld == null) throw new IllegalArgumentException("craft world is not loaded");
                    ProbeShared.send(sender, ProbeShared.jsonMap(CraftReading.read(craftWorld, UUID.fromString(args[2]))));
                    break;
                case "craft-lair-reading":
                    if (args.length != 1 && args.length != 2) throw new IllegalArgumentException("craft-lair-reading [cell key]");
                    dev.stannismod.stellurgy.space.GalacticCoord lairQuery = args.length == 2
                            ? dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[1]) : null;
                    if (args.length == 2 && lairQuery == null) throw new IllegalArgumentException("invalid lair query cell");
                    ProbeShared.send(sender, ProbeShared.jsonMap(CraftLairReading.read(server.getWorld(0), lairQuery)));
                    break;
                case "craft-lair-find":
                    if (args.length != 2) throw new IllegalArgumentException("craft-lair-find <territory radius>");
                    ProbeShared.send(sender, ProbeShared.jsonMap(CraftLairReading.find(server.getWorld(0), Integer.parseInt(args[1]))));
                    break;
                case "craft-lair-fixture":
                    if (args.length < 7) throw new IllegalArgumentException("craft-lair-fixture <cell> <local x y z> <archetype> <survivor SNBT>");
                    CraftLairReading.arrangeSavedStock(server.getWorld(0), args[1], Integer.parseInt(args[2]),
                            Integer.parseInt(args[3]), Integer.parseInt(args[4]), args[5],
                            String.join(" ", java.util.Arrays.copyOfRange(args, 6, args.length)));
                    ProbeShared.send(sender, "{\"ok\":true}");
                    break;
                case "craft-lair-queue-fixture":
                    if (args.length != 6) throw new IllegalArgumentException("craft-lair-queue-fixture <cell> <archetype> <x y z>");
                    ProbeShared.send(sender, ProbeShared.jsonMap(CraftLairReading.arrangeQueuedStock(server.getWorld(0), args[1], args[2],
                            Integer.parseInt(args[3]), Integer.parseInt(args[4]), Integer.parseInt(args[5]))));
                    break;
                case "craft-site-reading":
                    if (args.length != 8) throw new IllegalArgumentException("craft-site-reading <dimension> <min x y z> <max x y z>");
                    WorldServer siteWorld = net.minecraftforge.common.DimensionManager.getWorld(Integer.parseInt(args[1]));
                    if (siteWorld == null) throw new IllegalArgumentException("construction world is not loaded");
                    ProbeShared.send(sender, ProbeShared.jsonMap(CraftReading.site(siteWorld,
                            new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4])),
                            new BlockPos(Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7])))));
                    break;
                case "craft-built":
                    if (args.length != 8) throw new IllegalArgumentException("craft-built <dimension> <min x y z> <max x y z>");
                    WorldServer builtWorld = net.minecraftforge.common.DimensionManager.getWorld(Integer.parseInt(args[1]));
                    if (builtWorld == null) throw new IllegalArgumentException("built craft world is not loaded");
                    BlockPos builtMin = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                    BlockPos builtMax = new BlockPos(Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
                    for (BlockPos position : BlockPos.getAllInBox(builtMin, builtMax)) {
                        TileEntity component = builtWorld.getTileEntity(position);
                        if (component instanceof dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock
                                && !((dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock) component)
                                .attemptCompleteStructure(builtWorld.getBlockState(position)))
                            throw new IllegalArgumentException("hand-built fixture has an incomplete controller at " + position);
                    }
                    UUID built = dev.stannismod.stellurgy.ship.assembly.ShipAssembly.build(builtWorld,
                            new net.minecraft.util.math.AxisAlignedBB(builtMin, builtMax));
                    if (built == null) throw new IllegalArgumentException("the built hull was refused by ordinary assembly");
                    ProbeShared.send(sender, "{\"ok\":true,\"queued\":\"" + built + "\"}");
                    break;
                case "infra":
                    infra.handleInfra(server, sender, ProbeShared.tail(args));
                    break;
                case "invoke-static":
                    arrange.handleInvokeStatic(sender, ProbeShared.tail(args));
                    break;
                case "place":
                    arrange.handlePlace(server, sender, ProbeShared.tail(args));
                    break;
                case "fill":
                    arrange.handleFill(server, sender, ProbeShared.tail(args));
                    break;
                case "fixture":
                    fixture.handleFixture(server, sender, ProbeShared.tail(args));
                    break;
                case "tile":
                    tileDriverEnergy.handleTile(server, sender, ProbeShared.tail(args));
                    break;
                case "hatch":
                    tileDriverEnergy.handleHatch(server, sender, ProbeShared.tail(args));
                    break;
                case "selector":
                    tileDriverEnergy.handleSelector(server, sender, ProbeShared.tail(args));
                    break;
                case "fluid":
                    itemFluid.handleFluid(server, sender, ProbeShared.tail(args));
                    break;
                case "vent":
                    environment.handleVent(server, sender, ProbeShared.tail(args));
                    break;
                case "jettison":
                    itemFluid.handleJettison(server, sender, ProbeShared.tail(args));
                    break;
                case "item":
                    itemFluid.handleItem(server, sender, ProbeShared.tail(args));
                    break;
                case "weight":
                    itemFluid.handleWeight(sender, ProbeShared.tail(args));
                    break;
                case "wear":
                    itemFluid.handleWear(server, sender, ProbeShared.tail(args));
                    break;
                case "enchant":
                    itemFluid.handleEnchant(server, sender, ProbeShared.tail(args));
                    break;
                case "beacon":
                    environment.handleBeacon(server, sender, ProbeShared.tail(args));
                    break;
                case "entity":
                    entity.handleEntity(server, sender, ProbeShared.tail(args));
                    break;
                case "docking-port":
                    station.handleDockingPort(server, sender, ProbeShared.tail(args));
                    break;
                case "orbital-registry":
                    OrbitalRegistryProbe.handle(server, sender, ProbeShared.tail(args), fakePlayer);
                    break;
                case "sky-fixture":
                    SkyFixtureProbe.handle(server, sender, ProbeShared.tail(args));
                    break;
                case "block":
                    worldAdmin.handleBlock(server, sender, ProbeShared.tail(args));
                    break;
                case "scrubber":
                    itemFluid.handleScrubber(server, sender, ProbeShared.tail(args));
                    break;
                case "separator":
                    environment.handleSeparator(server, sender, ProbeShared.tail(args));
                    break;
                case "subnet":
                    environment.handleSubsystemNetwork(server, sender, ProbeShared.tail(args));
                    break;
                case "heat":
                    environment.handleHeat(server, sender, ProbeShared.tail(args));
                    break;
                case "gascharge":
                    itemFluid.handleGasCharge(server, sender, ProbeShared.tail(args));
                    break;
                case "pipe":
                    environment.handlePipe(server, sender, ProbeShared.tail(args));
                    break;
                case "tp":
                    playerChat.handleTp(server, sender, ProbeShared.tail(args));
                    break;
                case "event":
                    worldAdmin.handleEvent(server, sender, ProbeShared.tail(args));
                    break;
                case "chunk":
                    worldAdmin.handleChunk(server, sender, ProbeShared.tail(args));
                    break;
                case "server":
                    worldAdmin.handleServer(server, sender, ProbeShared.tail(args));
                    break;
                case "player":
                    playerChat.handlePlayer(server, sender, ProbeShared.tail(args));
                    break;
                case "seal-detector":
                    worldAdmin.handleSealDetector(server, sender, ProbeShared.tail(args));
                    break;
                case "mission":
                    rocketMission.handleMission(server, sender, ProbeShared.tail(args));
                    break;
                case "config":
                    worldAdmin.handleConfig(sender, ProbeShared.tail(args));
                    break;
                case "gamerule":
                    worldAdmin.handleGameRule(server, sender, ProbeShared.tail(args));
                    break;
                case "star":
                    celestial.handleStar(sender, ProbeShared.tail(args));
                    break;
                case "shield":
                    combat.handleShield(server, sender, ProbeShared.tail(args));
                    break;
                case "damage":
                    combat.handleDamage(server, sender, ProbeShared.tail(args));
                    break;
                case "repairbay":
                    combat.handleRepairBay(server, sender, ProbeShared.tail(args));
                    break;
                case "shot":
                    combat.handleShot(server, sender, ProbeShared.tail(args));
                    break;
                case "turret":
                    combat.handleTurret(server, sender, ProbeShared.tail(args));
                    break;
                case "weaponconsole":
                    combat.handleWeaponConsole(server, sender, ProbeShared.tail(args));
                    break;
                case "sensor":
                    combat.handleFireControlSensor(server, sender, ProbeShared.tail(args));
                    break;
                case "transponder":
                    combat.handleHullTransponder(server, sender, ProbeShared.tail(args));
                    break;
                case "sound":
                    celestial.handleSound(server, sender, ProbeShared.tail(args));
                    break;
                case "oredict":
                    itemFluid.handleOreDict(sender, ProbeShared.tail(args));
                    break;
                case "vulpes":
                    vulpesPacket.handleVulpes(server, sender, ProbeShared.tail(args));
                    break;
                case "packet":
                    vulpesPacket.handlePacket(server, sender, ProbeShared.tail(args));
                    break;
                case "client":
                    vulpesPacket.handleClientPackets(server, sender, ProbeShared.tail(args));
                    break;
                default:
                    ProbeShared.send(sender, "{\"error\":\"unknown subcommand\",\"sub\":\"" + args[0] + "\"}");
            }
        } catch (RuntimeException e) {
            ProbeShared.send(sender, "{\"error\":\"" + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
        }
    }

    // Projectile substrate probes -----------------------------------------


    /**
     * Drive the space slot pool: register slots, bind/(re)load a slot to a cell,
     * unload it, and set/read a marker block. Lets a server test prove that one pre-registered
     * dimension can be rebound to different on-disk cells at runtime (retargetable SaveHandler via
     * {@link dev.stannismod.stellurgy.space.WorldProviderSpaceSlot#getSaveFolder()}).
     */
    // --- Transit e2e state (persists across probe calls so a test can tick the state machine; server
    //     main thread only). The production transit manager (SpaceSubsystem) no-ops in test mode, so the
    //     transit e2e drives its OWN manager here, exactly as the space-manager probe drives its own pool.
    dev.stannismod.stellurgy.space.SpaceManager transitMgr;

    dev.stannismod.stellurgy.space.ShipTransitManager transitTm;

    /**
     * The transit fixture's whole stack, built by the production factory.
     */
    dev.stannismod.stellurgy.space.SpaceSubsystem transitStack;

    dev.stannismod.stellurgy.space.GalacticCoord transitOrigin;

    dev.stannismod.stellurgy.space.GalacticCoord transitTarget;


    /**
     * The DURABLE ship id of the craft the current transit fixture built, or {@code null} when this
     * fixture has none (the empty setup builds no ship).
     *
     * <p>This is what a departure has to be able to name. Under the old synthetic {@code "t"} the
     * crossing could not translate the id into a ship and fell back to resolving BY POSITION at the
     * anchor — and every transit scenario in a server boot shares one slot dim and one anchor, so that
     * lookup answers with the first craft ever assembled there, whose shipyard the first jump emptied.
     * Measured as {@code the subspace shipyard [...] holds no blocks}, the same box across independent
     * boots under different slot dims.</p>
     *
     * <p>The DURABLE id and not the physics mod's uuid, deliberately: the durable one is what
     * production carries (the transit record, the ledger, every aboard tag) and what the crossing knows
     * how to translate. Assigned unconditionally by every setup, {@code null} included — it is a static
     * outliving the scenario that set it, and a setup that left the previous value in place would hand
     * its jump a stranger's name.</p>
     */
    java.util.UUID transitDurableId;

    /**
     * The last exported transit records (the persist e2e simulates a restart by rebuilding from these).
     */
    java.util.List<dev.stannismod.stellurgy.space.TransitRecord> transitExport;


    // --- Entry e2e state. The manager and the ledger used to be remembered here too, as the SERVER's
    //     own pair, "so the fixture's verbs need not look them up again" — and what that bought was a
    //     read-only verb answering about the probe's memory instead of about the world. Every verb
    //     resolves them from `liveStack()` now; what remains below is the only entry state a fixture
    //     genuinely OWNS, because the scenario created it and nothing else can give it back.
    /**
     * The scratch slot worlds `entry-setup` appended to the pool; unloaded by `entry-clear`.
     */
    int[] entrySlotDims;


    /**
     * Gap 1 (RocketPreLaunchEvent cancellation contract) — test-only
     * subscriber that conditionally cancels the {@code RocketPreLaunchEvent}.
     * Registered lazily the first time {@code arm-prelaunch-cancel} is
     * called. The toggle is volatile because the listener fires on the
     * server thread while the probe runs on the command-handler thread.
     *
     * <p>Tests MUST {@code disarm-prelaunch-cancel} in {@code @After} —
     * leaving the flag armed would silently break every subsequent rocket
     * test in the shared harness.</p>
     *
     * <p>This command's, so this server's: it leaves the bus with the server's overworld.</p>
     */
    final PreLaunchCanceller preLaunchCanceller = new PreLaunchCanceller();


    static final class PreLaunchCanceller extends ServerScopedListener {
        volatile boolean cancelNext;
        volatile int observed;
        volatile int cancelled;

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void onPreLaunch(
                dev.stannismod.stellurgy.api.RocketEvent.RocketPreLaunchEvent event) {
            observed++;
            if (cancelNext) {
                event.setCanceled(true);
                cancelled++;
            }
        }
    }


    /**
     * A test-only bus listener with the lifetime of the server whose command built it: registered at
     * most once, and unregistered when that server's overworld unloads, which it does when the server
     * stops — so a listener of one server never counts or cancels anything of the next.
     */
    abstract static class ServerScopedListener {
        private boolean registered;

        final synchronized void ensureRegistered() {
            if (!registered) {
                net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(this);
                registered = true;
            }
        }

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public final void onOverworldUnload(net.minecraftforge.event.world.WorldEvent.Unload event) {
            if (!event.getWorld().isRemote && event.getWorld().provider.getDimension() == 0) {
                net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(this);
            }
        }
    }


    /** Host readings and scene settings; no policy command or admission decision is invoked here. */
    private void handleDriver(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 2 && ("remembered".equals(args[0]) || "forget".equals(args[0]))) {
            dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore core = rememberedDriverCores.get(args[1]);
            if (core == null) {
                ProbeShared.send(sender, ProbeShared.jsonError("no remembered core"));
                return;
            }
            if ("forget".equals(args[0])) {
                rememberedDriverCores.remove(args[1]);
                ProbeShared.send(sender, "{\"ok\":true}");
                return;
            }
            World world = core.getWorld();
            boolean current = world != null && net.minecraftforge.common.DimensionManager.getWorld(
                    world.provider.getDimension()) == world && world.isBlockLoaded(core.getPos())
                    && world.getTileEntity(core.getPos()) == core;
            ProbeShared.send(sender, "{\"ok\":true,\"currentInstance\":" + current + ",\"invalid\":" + core.isInvalid()
                    + ",\"complete\":" + core.isComplete() + ",\"operational\":" + core.isOperational() + "}");
            return;
        }
        if (args.length == 2 && "allow-npcs".equals(args[0])) {
            boolean previous = server.getCanSpawnNPCs();
            server.setCanSpawnNPCs(Boolean.parseBoolean(args[1]));
            ProbeShared.send(sender, "{\"ok\":true,\"previous\":" + previous + "}");
            return;
        }
        if (args.length < 3) {
            ProbeShared.send(sender, ProbeShared.jsonError("driver <core|crew> <dim> <position|entityId>"));
            return;
        }
        WorldServer world = server.getWorld(Integer.parseInt(args[1]));
        if (world == null) {
            ProbeShared.send(sender, ProbeShared.jsonError("world not loaded"));
            return;
        }
        Map<String, Object> reading = new LinkedHashMap<>();
        reading.put("worldTick", world.getTotalWorldTime());
        if ("name-computer".equals(args[0]) && args.length == 5) {
            TileEntity tile = world.getTileEntity(new BlockPos(Integer.parseInt(args[2]),
                    Integer.parseInt(args[3]), Integer.parseInt(args[4])));
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, ProbeShared.jsonError("no flight computer at position"));
                return;
            }
            reading.put("shipId", ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) tile)
                    .getOrCreateShipId().toString());
            reading.put("ok", true);
            ProbeShared.send(sender, ProbeShared.jsonMap(reading));
            return;
        }
        if ("health-and-fire".equals(args[0]) && args.length == 5) {
            Entity body = world.getEntityByID(Integer.parseInt(args[2]));
            if (!(body instanceof dev.stannismod.stellurgy.entity.EntityCrewMember)) {
                ProbeShared.send(sender, ProbeShared.jsonError("no crew body with requested entity id"));
                return;
            }
            ((net.minecraft.entity.EntityLivingBase) body).setHealth(Float.parseFloat(args[3]));
            body.setFire(Integer.parseInt(args[4]));
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if ("invulnerable".equals(args[0]) && args.length == 4) {
            Entity body = world.getEntityByID(Integer.parseInt(args[2]));
            if (!(body instanceof dev.stannismod.stellurgy.entity.EntityCrewMember)) {
                ProbeShared.send(sender, ProbeShared.jsonError("no crew body with requested entity id"));
                return;
            }
            body.setEntityInvulnerable(Boolean.parseBoolean(args[3]));
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (("core".equals(args[0]) && args.length == 5)
                || ("drain".equals(args[0]) && args.length == 6)
                || ("remember-core".equals(args[0]) && args.length == 6)) {
            BlockPos at = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            TileEntity tile = world.getTileEntity(at);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore)) {
                ProbeShared.send(sender, ProbeShared.jsonError("no AI core at position"));
                return;
            }
            dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore core =
                    (dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore) tile;
            if ("remember-core".equals(args[0])) rememberedDriverCores.put(args[5], core);
            reading.put("complete", core.isComplete());
            reading.put("operational", core.isOperational());
            reading.put("status", core.getData(4));
            net.minecraftforge.energy.IEnergyStorage energy = core.getCapability(
                    net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
            if ("drain".equals(args[0])) reading.put("extracted",
                    energy.extractEnergy(Integer.parseInt(args[5]), false));
            reading.put("energy", energy.getEnergyStored());
            reading.put("capacity", energy.getMaxEnergyStored());
            reading.put("operatingFEPerTick", dev.stannismod.stellurgy.api.StellurgyConfiguration
                    .getCurrentConfig().shipAiCoreOperatingFEPerTick);
            reading.put("shipUnloadDistance", dev.stannismod.stellurgy.integration.vs.VSIntegration.shipUnloadDistance());
            BlockPos computer = core.getFlightComputerPos();
            reading.put("linked", computer != null);
            if (computer != null) reading.put("computer", new int[]{computer.getX(), computer.getY(), computer.getZ()});
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer linkedComputer = core.computer();
            reading.put("computerShip", linkedComputer == null || linkedComputer.shipIdOrNull() == null
                    ? null : linkedComputer.shipIdOrNull().toString());
        } else if (("crew".equals(args[0]) || "crew-uuid".equals(args[0])) && args.length == 3) {
            Entity entity = "crew-uuid".equals(args[0]) ? world.getEntityFromUuid(UUID.fromString(args[2]))
                    : world.getEntityByID(Integer.parseInt(args[2]));
            if (!(entity instanceof dev.stannismod.stellurgy.entity.EntityCrewMember)) {
                ProbeShared.send(sender, ProbeShared.jsonError("no crew body for " + args[0] + " " + args[2]
                        + " in world " + world.provider.getDimension() + "; indexed type="
                        + (entity == null ? "absent" : entity.getClass().getName())));
                return;
            }
            dev.stannismod.stellurgy.entity.EntityCrewMember crew =
                    (dev.stannismod.stellurgy.entity.EntityCrewMember) entity;
            reading.put("uuid", crew.getUniqueID().toString());
            reading.put("entityId", crew.getEntityId());
            reading.put("entityDimension", crew.dimension);
            reading.put("alive", crew.isEntityAlive());
            reading.put("riding", crew.isRiding());
            reading.put("leashed", crew.getLeashed());
            reading.put("offhand", crew.getHeldItemOffhand().isEmpty() ? ""
                    : crew.getHeldItemOffhand().getItem().getRegistryName().toString());
            reading.put("offhandCode", dev.stannismod.stellurgy.affs.util.CodeUtils.getCode(crew.getHeldItemOffhand()));
            dev.stannismod.stellurgy.tile.TilePilotSeat pilotSeat =
                    dev.stannismod.stellurgy.tile.TilePilotSeat.forShipPilot(crew.getRidingEntity(), world);
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer computer =
                    pilotSeat == null ? null : pilotSeat.getFlightComputer();
            reading.put("linkedShip", computer == null || computer.shipIdOrNull() == null
                    ? null : computer.shipIdOrNull().toString());
            Entity ridden = crew.getRidingEntity();
            if (ridden instanceof dev.stannismod.stellurgy.entity.EntityDummy) {
                BlockPos seat = ((dev.stannismod.stellurgy.entity.EntityDummy) ridden).getSeatPos();
                if (seat != null) reading.put("seat", new int[]{seat.getX(), seat.getY(), seat.getZ()});
            }
        } else {
            ProbeShared.send(sender, ProbeShared.jsonError("driver <core dim x y z|crew dim entityId>"));
            return;
        }
        reading.put("ok", true);
        ProbeShared.send(sender, ProbeShared.jsonMap(reading));
    }


    @Override
    @Nonnull
    public List<String> getTabCompletions(@Nonnull MinecraftServer server, @Nonnull ICommandSender sender,
                                          @Nonnull String[] args, @javax.annotation.Nullable BlockPos targetPos) {
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args,
                    "registry", "dim", "planet", "weather", "rocket", "station", "satellite",
                    "satellite-terminal",
                    "atmosphere", "oxygen", "machine", "terraforming", "worldgen", "commands",
                    "energy", "infra", "place", "fill", "fixture", "tile", "hatch", "selector");
        }
        return Collections.emptyList();
    }


    /**
     * Headless-tier test player (see `/stellurgytest player ensure-fake`).
     * A BARE EntityPlayerMP, deliberately NOT a Forge FakePlayer:
     * PlayerAdvancements.grantCriterion hard-refuses FakePlayer instances
     * (Forge policy), and advancement grants are part of what the server
     * tier pins. It is never spawned into a world (a connectionless player
     * in the EntityTracker NPEs), so the FakePlayer no-ops aren't needed.
     */
    net.minecraft.entity.player.EntityPlayerMP fakePlayer;

    volatile int fakeLivingTicksRemaining = 0;

    FakePlayerTicker fakeTicker;



    /**
     * Posts one LivingUpdateEvent per server tick for the fake player while
     * `tick-living` has remaining budget — the un-spawned test player never
     * ticks, so this supplies the once-per-tick cadence a real player has.
     */
    public final class FakePlayerTicker extends ServerScopedListener {
        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void onServerTick(net.minecraftforge.fml.common.gameevent.TickEvent.ServerTickEvent event) {
            if (event.phase != net.minecraftforge.fml.common.gameevent.TickEvent.Phase.END) return;
            if (fakeLivingTicksRemaining > 0 && fakePlayer != null) {
                fakeLivingTicksRemaining--;
                net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                        new net.minecraftforge.event.entity.living.LivingEvent.LivingUpdateEvent(fakePlayer));
            }
        }
    }


    /**
     * Event-bus listener that counts RocketEvent fires, for this command's server: registered when
     * the server registers this command. Its counters are read by the count verbs and by the
     * launch/orbit-reached/dismantle probes, which include "*EventDelta" fields in their responses
     * for inline cause-effect verification.
     */
    final RocketEventRecorder rocketEvents = new RocketEventRecorder();


    public static final class RocketEventRecorder extends ServerScopedListener {
        public volatile int launchCount = 0;
        public volatile int preLaunchCount = 0;
        public volatile int orbitReachedCount = 0;
        public volatile int dismantleCount = 0;
        public volatile int landedCount = 0;
        public volatile int deOrbitingCount = 0;

        // Gap #6 payload pins — last-observed entity id + dim for each
        // event type, so tests can verify subscribers receive the right
        // payload (not just that the event fired). Defaults to -1 so a
        // missed event is distinguishable from "fired with entityId=0".
        public volatile int lastLaunchEntityId = -1;
        public volatile int lastLaunchDim = Integer.MIN_VALUE;
        public volatile int lastPreLaunchEntityId = -1;
        public volatile int lastPreLaunchDim = Integer.MIN_VALUE;
        public volatile int lastOrbitReachedEntityId = -1;
        public volatile int lastOrbitReachedDim = Integer.MIN_VALUE;
        public volatile int lastDismantleEntityId = -1;
        public volatile int lastDismantleDim = Integer.MIN_VALUE;
        public volatile int lastLandedEntityId = -1;
        public volatile int lastLandedDim = Integer.MIN_VALUE;
        public volatile int lastDeOrbitingEntityId = -1;
        public volatile int lastDeOrbitingDim = Integer.MIN_VALUE;

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void onLaunch(
                dev.stannismod.stellurgy.api.RocketEvent.RocketLaunchEvent e) {
            launchCount++;
            lastLaunchEntityId = e.getEntity() == null ? -1 : e.getEntity().getEntityId();
            lastLaunchDim = e.world == null ? Integer.MIN_VALUE : e.world.provider.getDimension();
        }

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void onPreLaunch(
                dev.stannismod.stellurgy.api.RocketEvent.RocketPreLaunchEvent e) {
            preLaunchCount++;
            lastPreLaunchEntityId = e.getEntity() == null ? -1 : e.getEntity().getEntityId();
            lastPreLaunchDim = e.world == null ? Integer.MIN_VALUE : e.world.provider.getDimension();
        }

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void onOrbitReached(
                dev.stannismod.stellurgy.api.RocketEvent.RocketReachesOrbitEvent e) {
            orbitReachedCount++;
            lastOrbitReachedEntityId = e.getEntity() == null ? -1 : e.getEntity().getEntityId();
            lastOrbitReachedDim = e.world == null ? Integer.MIN_VALUE : e.world.provider.getDimension();
        }

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void onDismantle(
                dev.stannismod.stellurgy.api.RocketEvent.RocketDismantleEvent e) {
            dismantleCount++;
            lastDismantleEntityId = e.getEntity() == null ? -1 : e.getEntity().getEntityId();
            lastDismantleDim = e.world == null ? Integer.MIN_VALUE : e.world.provider.getDimension();
        }

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void onLanded(
                dev.stannismod.stellurgy.api.RocketEvent.RocketLandedEvent e) {
            landedCount++;
            lastLandedEntityId = e.getEntity() == null ? -1 : e.getEntity().getEntityId();
            lastLandedDim = e.world == null ? Integer.MIN_VALUE : e.world.provider.getDimension();
        }

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public void onDeOrbiting(
                dev.stannismod.stellurgy.api.RocketEvent.RocketDeOrbitingEvent e) {
            deOrbitingCount++;
            lastDeOrbitingEntityId = e.getEntity() == null ? -1 : e.getEntity().getEntityId();
            lastDeOrbitingDim = e.world == null ? Integer.MIN_VALUE : e.world.provider.getDimension();
        }
    }


}