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
 * WorldAdmin verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class WorldAdminVerbs {
    private final TestProbeCommand probe;

    WorldAdminVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * Per block `seal-detector add-block-ban` touched: whether it was on the seal handler's ban list
     * and on its allow list before the first add, which `remove-block-ban` puts back.
     */
    private final java.util.Map<net.minecraft.block.Block, boolean[]> parkedSealLists = new java.util.HashMap<>();


    /**
     * The chunk tickets `chunk hold` is holding. Probe-local fixture state, written and read only by
     * this command class, and CUMULATIVE: a scenario that follows a ship across a crossing has to
     * hold both sides at once — the deck it departs from and the deck it arrives on are in different
     * worlds, and the second must be held before the arrival, not after it. `chunk release` drops
     * them all, which is what keeps "cumulative" from meaning "forgotten".
     */
    private final java.util.List<net.minecraftforge.common.ForgeChunkManager.Ticket>
            heldChunks = new java.util.ArrayList<>();


    /**
     * Drop every held ticket. Idempotent — an {@code @After} may call it blind.
     */
    private void releaseHeldChunks() {
        for (net.minecraftforge.common.ForgeChunkManager.Ticket t : heldChunks) {
            net.minecraftforge.common.ForgeChunkManager.releaseTicket(t);
        }
        heldChunks.clear();
    }


    /**
     * Whitelist of mutable {@link dev.stannismod.stellurgy.api.StellurgyConfiguration}
     * fields exposed via {@code /stellurgytest config set}. Keep it tight — this
     * verb writes directly to the live config instance and would otherwise
     * be a generic test-pollution vector. Each entry lists the field that
     * tests currently need to flip:
     *
     * <ul>
     *   <li>{@code allowTerraformNonStellurgy} — exercise the
     *       non-Stellurgy-planet branch of
     *       {@code TileAtmosphereTerraformer.processComplete}.</li>
     *   <li>{@code terraformRequiresFluid} — reserved for future
     *       fluid-bypass tests; not currently used.</li>
     *   <li>{@code oxygenVentSize} — shrink the O2-vent blob cap
     *       so a sealed space larger than the cap can be built cheaply,
     *       exercising the max-radius/volume enforcement in
     *       {@code AtmosphereBlob.fillAtmosphere} ({@code getBlobMaxRadius()}
     *       is read live, so a runtime flip takes effect on the next seal).</li>
     *   <li>{@code atmosphereHandleBitMask} — pin the fill algorithm
     *       to a deterministic mode (e.g. {@code 0} = synchronous,
     *       radius-based) so the cap-enforcement assertion isn't subject to
     *       the default threaded-volume fill's timing.</li>
     * </ul>
     *
     * <p>Tests MUST restore the original value in {@code @After}, otherwise
     * subsequent tests on the shared harness inherit the flipped state.</p>
     */
    private final java.util.Set<String> configWhitelist =
            new java.util.LinkedHashSet<>(java.util.Arrays.asList(
                    "allowTerraformNonStellurgy",
                    "terraformRequiresFluid",
                    "crystalliserMaximumGravity",
                    "terraformSpeed",
                    "dataBusBigMultiplier",
                    // Whether a laser drill mines the planet below or the void. Read when a drill tile is
                    // CONSTRUCTED, so a test flips it, then has a drill built or reloaded under it — the
                    // runtime form of a pack whose config changed between two sessions.
                    "laserDrillPlanet",
                    // The terraforming master switch, read by the terraformer at every tick; flipped so the
                    // SAME formed machine is seen with the switch on and then off.
                    "enableTerraforming",
                    "oxygenVentSize",
                    "atmosphereHandleBitMask",
                    // How much oxygen one breath turns into CO2, per block of the zone. Read so a
                    // respiration test can state one breath in the units the zone reports, rather
                    // than carry its own copy of the shipped number.
                    "lifeSupportRespirationRate",
                    // A scrubber's draw and what one cartridge charge pays for. Read so a test can
                    // compute the charges a measured draw is worth instead of restating the defaults.
                    "lifeSupportScrubberRate",
                    "lifeSupportScrubberCo2PerCharge",
                    // What a vent's tick costs. Set so a scenario can price two scrubbers above what
                    // the vent's store can hold, which no amount of energy can then pay for.
                    "oxygenVentPowerMultiplier",
                    // How fast a breached zone loses its air. Read so a test that must tell a breach
                    // from a room that keeps its air knows the setting lets a breach show at all.
                    "lifeSupportBreachVentRate",
                    // What the air's chemistry does to living things. A test turns one off for its own
                    // scenario, puts back what it found, and pins that the effect stops and the
                    // systems do not.
                    "breathingRequiresO2",
                    "enableToxicity",
                    "enableNausea",
                    "generateCraters",
                    "generateGeodes",
                    "generateVolcanos",
                    "generateVanillaStructures",
                    // The dose's wear on a satellite's parts: a test turns it off to pin that nothing of
                    // it remains, and puts back what it found.
                    "satelliteRadiationWear",
                    "satelliteRadiationWearScale",
                    // How long after the save's first login the first probe may fall. A test sets it to
                    // zero so the first night decides alone, on a server that runs no day of play.
                    "firstProbeDelayTicks",
                    // How many raw rows the terminal's readout keeps beside its aggregates. A test sets it
                    // to zero to pin that the map keeps its aggregates while the log loses its rows.
                    "terminalReadoutTailRows",
                "satelliteDifferentialBaseRangeS2",
                "satelliteDifferentialRangePerModuleS2",
                "satelliteRescueRadiusBlocks",
                "satelliteRescueHoldSeconds",
                    // Disableability-contract tests: toggle each opt-in
                    // mechanic and its tuning knobs from the test JVM.
                    "advancedWeightSystem",
                    "minLaunchTWR",
                    // Read by StatsRocket.getThrust at every call, so a runtime flip reaches the
                    // next launch: the launch-gate tests drive one craft across the threshold by
                    // the multiplier alone, which is the only way to show the multiplier is applied
                    // to the thrust the gate compares.
                    "rocketThrustMultiplier",
                    // Whether the flight model weighs a rocket by the gravity of the body it stands
                    // on. A launch-gate test reads it as a premise: the gate and the flight model
                    // can only be asked to agree about local gravity while the model applies it.
                    "gravityAffectsFuel",
                    "partsWearSystem",
                    "increaseWearIntensityProb",
                    "enableCustomPlanetWeather",
                    // perDimWorldInfo master switch (gates weather + time + wrapper):
                    // PerDimWorldInfoMasterToggleTest flips it to pin both off (vanilla
                    // WorldInfo) and weather-off-but-master-on (per-dim time survives).
                    "perDimWorldInfo",
                    // The time-skip policy, read at every use (TimeSkipPolicy.allows), so flipping
                    // it at runtime is enough to exercise BOTH sides of each flag in one server -
                    // which is what stops a build that ignores the flag from satisfying whichever
                    // single test happens to match its hard-coded behaviour.
                    "allowTimeSkipOnPlanets",
                    "allowTimeSkipOnOverworld",
                    // rocketRequireFuel: RocketRequireFuelDisableAssemblesTest flips it
                    // off to pin that a valid rocket still assembles (no fuel-adequacy
                    // gate) — the regression the weight-system merge introduced.
                    "rocketRequireFuel",
                    // overrideGCAir: whether the mod manages the air of the galaxy's Moon whoever owns it.
                    // Read when a world loads, so a test that turns it off before a world first loads sees
                    // that world registered by the other legs of the rule alone.
                    "overrideGCAir",
                    // The telescope's reach and what a look costs in time, all read at scan START,
                    // so flipping them at runtime is enough to exercise a short scan in a test
                    // without waiting out a production-length observation.
                    "telescopeLimitingMagnitude",
                    "telescopeConeHalfAngleDegrees",
                    "telescopeScanMaxCells",
                    "telescopeScanBaseTicks",
                    "telescopeScanCellsPerStep",
                    "telescopePassiveRadiusSteps",
                    "telescopeSurveyDataPerStep",
                    // How much dust a survey sees through, in magnitudes. Flippable at runtime so a
                    // test can drive BOTH sides of concealment against one generated cloud.
                    "telescopeObscuredAtMagnitudes",
                    // How much brighter than the aperture's limit a system must be before its bodies
                    // are made out, in magnitudes. Read at every detection, so a runtime flip reaches
                    // the next survey: a test states the shipped margin rather than inheriting
                    // whatever an earlier scenario left, and can take it to zero to show that zero
                    // makes everything detectable resolvable.
                    "telescopeResolveMarginMagnitudes",
                    // Ship against ship. Read by the physics loop at every step, so a runtime flip reaches
                    // the next one: a collision scenario runs its control — the same two craft passing
                    // through each other — in the same server, off and then back on.
                    "shipsCollide",
                    // The research master switch. A survey is instant without it and paced by the
                    // time curve with it, so both halves of boundary B need it flippable at runtime.
                    "planetsMustBeDiscovered",
                    // Fire control. The master switch is here so a test can watch the SAME battery
                    // and the SAME target with acquisition off and then on — a control in the same
                    // run, rather than the hope that a gun which fired did so because of the sensor.
                    // The rest are the tuning a lock/no-lock scenario has to state rather than
                    // assume: a test that silently depended on the shipped radius would go red the
                    // day somebody rebalanced it, for a reason that has nothing to do with it.
                    "enableFireControlSensor",
                    "fireControlSensorRadius",
                    "fireControlSensorScanIntervalTicks",
                    "fireControlSensorActiveEnergyPerTick",
                    "fireControlSensorActiveLockQuality",
                    "fireControlSensorLockQualityToFire",
                    "fireControlSensorAcquireHostilesOnly",
                    // Read by the armour scenarios so the beams they straddle the ablation threshold
                    // with are sized from the configured threshold rather than from a copy of it.
                    "beamAblationIntensityThreshold",
                    // Read by the hull-carry scenario, whose round must bore slower than the tick
                    // window it is read over and faster than the floor that would stop it.
                    "shotPenetrationSpeedFloor",
                    // The oxygen band. A test of the combiner's governor has to know where the
                    // ceiling IS to assert that gas stopped there; hard-coding the default would
                    // make the assertion re-state a tuned number instead of the rule it enforces.
                    "lifeSupportMaxPartialO2",
                    "lifeSupportMinPartialO2",
                    // The free-protection region lies between ignition and breathing: measure both
                    // bands rather than assuming a particular configured gap between them.
                    "lifeSupportCombustionMinPartialO2",
                    // The ventilation plant's supply and a duct's capacity: a priority test needs a
                    // real DEFICIT, and the honest way to create one is to turn the supply down
                    // rather than to build a contrived amount of demand.
                    "lifeSupportPlantRate",
                    "lifeSupportDuctThroughput",
                    // The thermal system's master switch, so its disableability can be pinned from
                    // both sides in one server, plus the two capacities: a test that a bigger loop
                    // heats slower has to be able to CHANGE the capacity, or it is asserting a
                    // tuned number rather than the relation between capacity and temperature.
                    "shipHeat",
                    // Built-in ship gravity, read every tick of a held body's update: the tests run
                    // with it on, and a scenario about what a body aboard feels without it turns it off.
                    "shipGravityByDefault",
                    // What air and coolant sit at with nothing in them. Read far more often than
                    // written: a test that arranges a zone hotter than the room has to know what the
                    // room IS, and hard-coding it would restate a tuned number.
                    "shipHeatAmbientKelvin",
                    "shipHeatPipeCapacity",
                    "shipHeatAccumulatorCapacity",
                    "shipHeatWasteFraction",
                    // The radiator's reference point and its clearance: an area-linearity test has to
                    // build cells rather than tune them, but a clearance test needs the RULE's
                    // distance to place an obstruction at, and hard-coding the default would make
                    // the assertion restate a tuned number instead of the rule it enforces.
                    "shipHeatRadiatorCellPower",
                    "shipHeatRadiatorClearance",
                    // The chiller's lift and its COP: a heat-pump test asserts a RELATION between
                    // what was radiated, what left the loop and what was paid, and it needs the COP
                    // to state that relation without restating a tuned number.
                    "shipHeatChillerThroughput",
                    "shipHeatChillerCopFraction",
                    // How strong a star is, and how much of it a shield keeps off. A test of what a
                    // ship DOES with the flux needs the flux to be a variable — the alternative is to
                    // fly the rig to a brighter star, which is a test of the universe layer and not of
                    // this one. The attenuation is here for the opposite reason: the clause is that no
                    // configuration can reach total immunity, so the test has to be able to ASK for it.
                    "shipHeatStarFluxReferenceKelvin",
                    "shipHeatShieldAttenuation",
                    // What a block of air holds per kelvin. A mixing test asserts a RELATION between
                    // two zones' capacities, and it has to be able to switch the reservoir off
                    // entirely to show that the relation is what carries the result.
                    "lifeSupportAirHeatCapacity",
                    // Where the failure ladder's rungs sit. A test of a rung has to arrange a room or
                    // a loop on the far side of its threshold, and it must do that by READING the
                    // threshold: hard-coding one would make the assertion restate a tuned number
                    // instead of the rule that a room past it turns hostile.
                    "shipHeatCrewVeryHotKelvin",
                    "shipHeatCrewSuperheatedKelvin",
                    "shipHeatDriveRefusalKelvin",
                    // How often the melting rung looks. A test drives the domain through a probe,
                    // and world time does not advance inside one probe call - so the interval is
                    // set to 1 to make the sweep run on the tick the test asks for rather than on
                    // whichever tick the phase happens to land on.
                    "shipHeatMeltCheckTicks",
                    // The dump's trigger and rate. A test of "it runs only when the ship is
                    // already losing" has to arrange BOTH sides of that threshold, and naming the
                    // temperature in the test instead would restate the tuned number.
                    "shipHeatDumpTriggerKelvin",
                    "shipHeatDumpThroughput",
                    // How much of a ship's warmth reaches its outer skin. Here for the same reason
                    // the shield's attenuation is: the clause is that no configuration can make a
                    // ship invisible, so a test has to be able to ASK for a perfectly cold skin and
                    // watch the game refuse it.
                    "shipHeatHullSkinFraction",
                    // The comparator trigger's sensitivity, ring and refractory, read live by the
                    // controller at every TRIGGERED environment tick, so a runtime flip reaches the
                    // next tick. The threshold is here for the same reason the failure ladder's
                    // rungs are: a scenario that arms the trigger on one specific envelope's rise
                    // states ITS sensitivity rather than inheriting the shipped default, so the
                    // assertion pins the Schmitt relation (arm when the ring's newest sample
                    // deviates by the stated fraction, release at half of it) and not a tuned
                    // number. The ring and refractory are here so the same scenario can state the
                    // baseline and quiet windows it waits over.
                    "comparatorTriggerRelativeThreshold",
                    "comparatorTriggerRingTicks",
                    "comparatorTriggerRefractoryTicks",
                    // The comparator's power draw per integrated tick, read live by the controller
                    // every TRIGGERED environment tick. A scenario whose window must outlast a
                    // battery states ITS draw (a release window that runs half a spin-driven
                    // oscillation cannot pay the shipped default per tick), so the battery budget
                    // is the scenario's own number and not a tuned one.
                    "comparatorPowerPerTickRF"));


    /**
     * {@code gamerule get <name>} — the overworld's game rule as data, so a scenario that changes one
     * can read what it held first and put it back. Vanilla's own {@code /gamerule <name>} answers with
     * a chat line, which is a rendering and not a value. A rule the world does not define answers an
     * error rather than vanilla's empty string, which is not a value either.
     */
    void handleGameRule(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 2 || !"get".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, ProbeShared.jsonError("usage: /stellurgytest gamerule get <name>"));
            return;
        }
        net.minecraft.world.GameRules rules = server.getWorld(0).getGameRules();
        if (!rules.hasRule(args[1])) {
            ProbeShared.send(sender, ProbeShared.jsonError("no such game rule: " + args[1]));
            return;
        }
        ProbeShared.send(sender, "{\"ok\":true,\"rule\":\"" + ProbeShared.escapeJson(args[1]) + "\",\"value\":\""
                + ProbeShared.escapeJson(rules.getString(args[1])) + "\"}");
    }


    void handleConfig(ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"missing subcommand — try get <key> | set <key> <value>\","
                    + "\"whitelist\":" + ProbeShared.jsonStringArray(configWhitelist) + "}");
            return;
        }
        if ("get".equalsIgnoreCase(args[0]) && args.length >= 2) {
            String key = args[1];
            if (!configWhitelist.contains(key)) {
                ProbeShared.send(sender, "{\"error\":\"key not in whitelist\",\"key\":\""
                        + ProbeShared.escapeJson(key) + "\",\"whitelist\":"
                        + ProbeShared.jsonStringArray(configWhitelist) + "}");
                return;
            }
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.api.StellurgyConfiguration.class
                        .getField(key);
                Object value = f.get(dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig());
                ProbeShared.send(sender, "{\"ok\":true,\"key\":\"" + ProbeShared.escapeJson(key)
                        + "\",\"value\":" + ProbeShared.jsonValue(value) + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if ("set".equalsIgnoreCase(args[0]) && args.length >= 3) {
            String key = args[1];
            String rawValue = args[2];
            if (!configWhitelist.contains(key)) {
                ProbeShared.send(sender, "{\"error\":\"key not in whitelist\",\"key\":\""
                        + ProbeShared.escapeJson(key) + "\",\"whitelist\":"
                        + ProbeShared.jsonStringArray(configWhitelist) + "}");
                return;
            }
            try {
                java.lang.reflect.Field f = dev.stannismod.stellurgy.api.StellurgyConfiguration.class
                        .getField(key);
                Object cfg = dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig();
                Object oldValue = f.get(cfg);
                Object newValue = parseConfigValue(f.getType(), rawValue);
                if (newValue == null) {
                    ProbeShared.send(sender, "{\"error\":\"unsupported field type\",\"type\":\""
                            + f.getType().getName() + "\"}");
                    return;
                }
                f.set(cfg, newValue);
                ProbeShared.send(sender, "{\"ok\":true,\"key\":\"" + ProbeShared.escapeJson(key)
                        + "\",\"oldValue\":" + ProbeShared.jsonValue(oldValue)
                        + ",\"newValue\":" + ProbeShared.jsonValue(newValue) + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown subcommand — try get <key> | set <key> <value>\"}");
    }


    /**
     * {@code /stellurgytest clock} — what time it is IN THE GAME.
     *
     * <p>The server's own tick counter, plus the overworld's total world time. This exists so that a
     * test can budget its waiting in TICKS rather than in seconds: a busy machine runs fewer ticks per
     * second, so a wall-clock budget silently shrinks the experiment and turns load into a red, while
     * a tick budget asks for the same amount of WORLD every time.</p>
     *
     * <p>Two clocks are reported because they can disagree and the difference matters. The tick
     * counter advances once per server tick whatever the worlds are doing; a world's total time
     * advances only while that world ticks. A waiter should read {@code tick}.</p>
     */
    void handleClock(MinecraftServer server, ICommandSender sender) {
        long tick = -1L;
        try {
            java.lang.reflect.Field f = MinecraftServer.class.getDeclaredField("tickCounter");
            f.setAccessible(true);
            tick = f.getInt(server);
        } catch (ReflectiveOperationException e) {
            // Obfuscated or renamed in a fork: fall back to the overworld's clock, which is the same
            // rate. Reported as -1 only if BOTH are unavailable, so a caller can tell.
            tick = -1L;
        }
        long worldTime = -1L;
        net.minecraft.world.WorldServer overworld = server.getWorld(0);
        if (overworld != null) {
            worldTime = overworld.getTotalWorldTime();
        }
        if (tick < 0L) {
            tick = worldTime;
        }
        ProbeShared.send(sender, "{\"ok\":true,\"tick\":" + tick + ",\"worldTime\":" + worldTime + "}");
    }


    private static Object parseConfigValue(Class<?> type, String raw) {
        if (type == boolean.class || type == Boolean.class) return Boolean.parseBoolean(raw);
        if (type == int.class || type == Integer.class) {
            try {
                return Integer.parseInt(raw);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (type == long.class || type == Long.class) {
            try {
                return Long.parseLong(raw);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (type == double.class || type == Double.class) {
            try {
                return Double.parseDouble(raw);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (type == float.class || type == Float.class) {
            try {
                return Float.parseFloat(raw);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (type == String.class) return raw;
        return null;
    }


    /**
     * {@code /stellurgytest block at <dim> <x> <y> <z>} — returns the block registry
     * name + meta at a position. Used by tests that need to assert on world
     * blockstate changes (e.g. force-field projection, terraformer block
     * mutation) without going through a tile entity.
     */
    void handleBlock(MinecraftServer server, ICommandSender sender, String[] args) {
        // /stellurgytest block setmeta <dim> <x> <y> <z> <blockRegistry> <meta> — ARRANGE-only block
        // staging of a block plus metadata (e.g. libVulpes hatch variants) into a fixture site.
        if (args.length == 7 && "setmeta".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0),
                    ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            net.minecraft.block.Block block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(args[5]));
            if (block == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"unknown block\",\"id\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
                return;
            }
            int meta = ProbeShared.parseIntOr(args[6], 0);
            if (world.isOutsideBuildHeight(pos)) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"outside build height\"}");
                return;
            }
            net.minecraft.block.state.IBlockState state = block.getStateFromMeta(meta);
            boolean set = world.setBlockState(pos, state, 3);
            net.minecraft.block.state.IBlockState standing = world.getBlockState(pos);
            int standingMeta = standing.getBlock().getMetaFromState(standing);
            boolean matches = standing.getBlock() == block && standingMeta == meta;
            ProbeShared.send(sender, "{\"ok\":" + matches + ",\"set\":" + set + ",\"block\":\""
                    + ProbeShared.escapeJson(String.valueOf(standing.getBlock().getRegistryName()))
                    + "\",\"meta\":" + standingMeta + "}");
            return;
        }
        if (args.length == 9 && "set-spawner-at-point".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            BlockPos pos = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            net.minecraft.nbt.NBTTagCompound data = new net.minecraft.nbt.NBTTagCompound();
            data.setString("id", args[5]);
            net.minecraft.nbt.NBTTagList point = new net.minecraft.nbt.NBTTagList();
            for (int i = 6; i < 9; i++) {
                point.appendTag(new net.minecraft.nbt.NBTTagDouble(Double.parseDouble(args[i])));
            }
            data.setTag("Pos", point);
            world.setBlockState(pos, net.minecraft.init.Blocks.MOB_SPAWNER.getDefaultState());
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof net.minecraft.tileentity.TileEntityMobSpawner)) {
                ProbeShared.send(sender, "{\"error\":\"spawner tile missing\"}");
                return;
            }
            ((net.minecraft.tileentity.TileEntityMobSpawner) tile).getSpawnerBaseLogic()
                    .setNextSpawnData(new net.minecraft.util.WeightedSpawnerEntity(1, data));
            tile.markDirty();
            ProbeShared.send(sender, "{\"ok\":true,\"difficulty\":\"" + world.getDifficulty().name()
                    + "\",\"players\":" + world.playerEntities.size() + "}");
            return;
        }
        // /stellurgytest block biomes-around <dim> <x> <z> <inner> <outer> <rings> <perRing> — the biome
        // dictionary types at points spread over the band between two radii about a column: `rings` circles
        // at the middles of equal steps of radius, `perRing` points evenly round each. Read through the
        // world's biome lookup, which for a chunk nobody generated asks the biome provider and generates
        // nothing, so a test can look for a coast across thousands of blocks without loading them.
        if (args.length >= 8 && "biomes-around".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], 0));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + args[1] + "}");
                return;
            }
            double cx = ProbeShared.parseDoubleOr(args[2], 0);
            double cz = ProbeShared.parseDoubleOr(args[3], 0);
            double inner = ProbeShared.parseDoubleOr(args[4], 0);
            double outer = ProbeShared.parseDoubleOr(args[5], 0);
            int rings = Math.max(1, ProbeShared.parseIntOr(args[6], 1));
            int perRing = Math.max(1, ProbeShared.parseIntOr(args[7], 1));
            java.util.List<Object> points = new java.util.ArrayList<>();
            for (int ring = 0; ring < rings; ring++) {
                double r = inner + (outer - inner) * (ring + 0.5d) / rings;
                for (int i = 0; i < perRing; i++) {
                    double angle = 2d * Math.PI * i / perRing;
                    BlockPos column = new BlockPos(cx + r * Math.cos(angle), 0, cz + r * Math.sin(angle));
                    net.minecraft.world.biome.Biome biome = world.getBiome(column);
                    java.util.List<Object> types = new java.util.ArrayList<>();
                    for (net.minecraftforge.common.BiomeDictionary.Type type
                            : net.minecraftforge.common.BiomeDictionary.getTypes(biome)) {
                        types.add(type.getName());
                    }
                    Map<String, Object> point = new LinkedHashMap<>();
                    point.put("x", column.getX());
                    point.put("z", column.getZ());
                    point.put("biome", String.valueOf(biome.getRegistryName()));
                    point.put("types", types);
                    points.add(point);
                }
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("points", points);
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        // /stellurgytest block activate <dim> <x> <y> <z> [sneak] [itemId|"empty"] — drive the block's own
        // onBlockActivated with a player, exactly as a right-click does. `sneak` (default false)
        // sets isSneaking first, which is how a block tells "open me" from "toggle me".
        //
        // The server tier has no client to click with, and the client bot's interactBlock is
        // client-side only, so without this a sneak-click behaviour can only be tested by calling
        // the tile method directly — which pins the tile and leaves the block's dispatch, the very
        // half that decides WHICH action a click means, unexercised.
        if (args.length >= 5 && "activate".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            boolean sneak = args.length >= 6 && Boolean.parseBoolean(args[5]);
            net.minecraft.world.WorldServer activateWorld = server.getWorld(dim);
            if (activateWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos target = new BlockPos(x, y, z);
            net.minecraft.block.state.IBlockState targetState = activateWorld.getBlockState(target);
            // Forge's own FakePlayer, not the bare `player ensure-fake` one: it is what production
            // already sees when something clicks a block with no client behind it, and it no-ops
            // exactly the calls that need a connection (sendStatusMessage, openGui). The bare test
            // player would take the tick loop down with an NPE on the first status message.
            java.util.List<net.minecraft.entity.player.EntityPlayerMP> connected =
                    server.getPlayerList().getPlayers();
            boolean headless = connected.isEmpty();
            net.minecraft.entity.player.EntityPlayer clicker = headless
                    ? net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(activateWorld)
                    : connected.get(0);
            // Optional sixth argument: equip one of <itemId> (or "empty" for an empty hand) before
            // the click, leaving the hand as the click left it and reporting what the clicker now
            // holds and carries of that item — so insert / take-back outcomes are readable.
            net.minecraft.item.Item equippedItem = null;
            if (args.length >= 7) {
                if (!"empty".equalsIgnoreCase(args[6])) {
                    equippedItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[6]));
                    if (equippedItem == null) {
                        ProbeShared.send(sender, "{\"error\":\"unknown item\",\"id\":\"" + ProbeShared.escapeJson(args[6]) + "\"}");
                        return;
                    }
                }
            }
            boolean wasSneaking = clicker.isSneaking();
            clicker.setSneaking(sneak);
            if (args.length >= 7) {
                clicker.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND,
                        equippedItem == null ? net.minecraft.item.ItemStack.EMPTY
                                : new net.minecraft.item.ItemStack(equippedItem, 1, 0));
            }
            boolean handled;
            int heldCountAfter;
            int carriedTotalAfter = 0;
            String carriedItemAfter = null;
            try {
                handled = targetState.getBlock().onBlockActivated(activateWorld, target, targetState,
                        clicker, net.minecraft.util.EnumHand.MAIN_HAND,
                        net.minecraft.util.EnumFacing.UP, 0.5f, 0.5f, 0.5f);
                heldCountAfter = clicker.getHeldItemMainhand().getCount();
                for (net.minecraft.item.ItemStack st : clicker.inventory.mainInventory) {
                    if (st != null && !st.isEmpty()) {
                        carriedTotalAfter += st.getCount();
                        if (carriedItemAfter == null && st.getItem().getRegistryName() != null) {
                            carriedItemAfter = st.getItem().getRegistryName().toString();
                        }
                    }
                }
            } finally {
                clicker.setSneaking(wasSneaking);
            }
            net.minecraft.util.ResourceLocation clicked = targetState.getBlock().getRegistryName();
            ProbeShared.send(sender, "{\"ok\":true,\"pos\":[" + x + "," + y + "," + z + "]"
                    + ",\"block\":\"" + ProbeShared.escapeJson(clicked == null ? "null" : clicked.toString()) + "\""
                    + ",\"sneaking\":" + sneak
                    + ",\"handled\":" + handled
                    + ",\"heldCountAfter\":" + heldCountAfter
                    + ",\"carriedTotalAfter\":" + carriedTotalAfter
                    + ",\"carriedItemAfter\":"
                    + (carriedItemAfter == null ? "null" : "\"" + ProbeShared.escapeJson(carriedItemAfter) + "\"")
                    + ",\"player\":\"" + ProbeShared.escapeJson(clicker.getName()) + "\""
                    + ",\"fakePlayer\":" + headless + "}");
            return;
        }
        // /stellurgytest block place <dim> <x> <y> <z> <itemId> <yaw> <pitch> — a player puts the block item
        // down at (x,y,z): Forge's fake player of that world, sneaking, holding one of the item and looking
        // along (yaw, pitch), right-clicks the TOP face of the block under the target, entered at
        // PlayerInteractionManager#processRightClickBlock — the call a player's use packet reaches. So the
        // item's own placement runs, onBlockPlacedBy with the placer's look included. Sneaking keeps the
        // block underneath from being activated instead. Hand, look and sneak are put back afterwards.
        // Reports the click's result and what stands at the target; what the block decided is read off
        // the world, not off this reply.
        if (args.length >= 8 && "place".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            BlockPos target = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[5]));
            float yaw = (float) ProbeShared.parseDoubleOr(args[6], 0);
            float pitch = (float) ProbeShared.parseDoubleOr(args[7], 0);
            net.minecraft.world.WorldServer placeWorld = server.getWorld(dim);
            if (placeWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            if (item == null || item == net.minecraft.init.Items.AIR) {
                ProbeShared.send(sender, "{\"error\":\"unknown item\",\"id\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
                return;
            }
            net.minecraftforge.common.util.FakePlayer placer =
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(placeWorld);
            net.minecraft.item.ItemStack heldBefore = placer.getHeldItemMainhand();
            boolean sneakingBefore = placer.isSneaking();
            float yawBefore = placer.rotationYaw;
            float pitchBefore = placer.rotationPitch;
            net.minecraft.item.ItemStack held = new net.minecraft.item.ItemStack(item);
            String result;
            try {
                placer.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);
                placer.setSneaking(true);
                placer.rotationYaw = yaw;
                placer.rotationPitch = pitch;
                result = placer.interactionManager.processRightClickBlock(placer, placeWorld, held,
                        net.minecraft.util.EnumHand.MAIN_HAND, target.down(), net.minecraft.util.EnumFacing.UP,
                        0.5f, 1.0f, 0.5f).name();
            } finally {
                placer.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, heldBefore);
                placer.setSneaking(sneakingBefore);
                placer.rotationYaw = yawBefore;
                placer.rotationPitch = pitchBefore;
            }
            ResourceLocation standing = placeWorld.getBlockState(target).getBlock().getRegistryName();
            ProbeShared.send(sender, "{\"ok\":true,\"result\":\"" + result + "\""
                    + ",\"block\":\"" + ProbeShared.escapeJson(standing == null ? "null" : standing.toString()) + "\""
                    + ",\"player\":\"" + ProbeShared.escapeJson(placer.getName()) + "\"}");
            return;
        }
        // /stellurgytest block break <dim> <x> <y> <z> — a player in survival mines the block: Forge's fake
        // player of that world, holding a fresh diamond pickaxe (it harvests every vanilla material), entered
        // at PlayerInteractionManager#tryHarvestBlock — the call a player's finished dig packet reaches, which
        // posts Forge's break event, removes the block through removedByPlayer and runs harvestBlock. The
        // hand is put back afterwards. Refused for a block with no tile entity: Forge then sends the breaker
        // a packet, and this player has no connection to send it on. Reports what tryHarvestBlock answered
        // and what stands there now; what the block dropped is read off the world (entity scan-items).
        if (args.length >= 5 && "break".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            BlockPos target = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            net.minecraft.world.WorldServer breakWorld = server.getWorld(dim);
            if (breakWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            if (breakWorld.getTileEntity(target) == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile entity at the target: Forge sends the breaker of such a block a"
                        + " packet, and this breaker has no connection\"}");
                return;
            }
            net.minecraftforge.common.util.FakePlayer breaker =
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(breakWorld);
            net.minecraft.item.ItemStack heldBefore = breaker.getHeldItemMainhand();
            boolean harvested;
            try {
                breaker.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND,
                        new net.minecraft.item.ItemStack(net.minecraft.init.Items.DIAMOND_PICKAXE));
                harvested = breaker.interactionManager.tryHarvestBlock(target);
            } finally {
                breaker.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, heldBefore);
            }
            ResourceLocation standing = breakWorld.getBlockState(target).getBlock().getRegistryName();
            ProbeShared.send(sender, "{\"ok\":true,\"harvested\":" + harvested
                    + ",\"block\":\"" + ProbeShared.escapeJson(standing == null ? "null" : standing.toString()) + "\""
                    + ",\"player\":\"" + ProbeShared.escapeJson(breaker.getName()) + "\"}");
            return;
        }
        // set-biome <dim> <x> <z> <radius> <biome> — write the biome of every column within radius of (x, z), in
        // the chunks' own biome arrays: the weather a scenario sets falls as rain only where the biome rains, and
        // the biome under a scenario's plot is the seed's. The named -and-sync form also sends
        // each changed chunk once to its watching clients.
        if (args.length >= 6 && ("set-biome".equalsIgnoreCase(args[0])
                || "set-biome-and-sync".equalsIgnoreCase(args[0]))) {
            boolean sync = "set-biome-and-sync".equalsIgnoreCase(args[0]);
            net.minecraft.world.WorldServer biomeWorld = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            net.minecraft.world.biome.Biome biome = net.minecraft.world.biome.Biome.REGISTRY.getObject(
                    new net.minecraft.util.ResourceLocation(args[5]));
            if (biomeWorld == null || biome == null) {
                ProbeShared.send(sender, "{\"error\":\"world or biome not found\",\"dim\":" + args[1] + ",\"biome\":\""
                        + ProbeShared.escapeJson(args[5]) + "\"}");
                return;
            }
            int cx = ProbeShared.parseIntOr(args[2], 0), cz = ProbeShared.parseIntOr(args[3], 0), r = ProbeShared.parseIntOr(args[4], 0);
            byte id = (byte) net.minecraft.world.biome.Biome.getIdForBiome(biome);
            int columns = 0;
            java.util.Set<net.minecraft.world.chunk.Chunk> changed = new java.util.HashSet<>();
            for (int x = cx - r; x <= cx + r; x++) {
                for (int z = cz - r; z <= cz + r; z++) {
                    net.minecraft.world.chunk.Chunk chunk = biomeWorld.getChunkFromBlockCoords(new BlockPos(x, 0, z));
                    chunk.getBiomeArray()[(z & 15) << 4 | (x & 15)] = id;
                    chunk.markDirty();
                    if (sync) changed.add(chunk);
                    columns++;
                }
            }
            int chunksSent = 0;
            for (net.minecraft.world.chunk.Chunk chunk : changed) {
                net.minecraft.server.management.PlayerChunkMapEntry entry =
                        biomeWorld.getPlayerChunkMap().getEntry(chunk.x, chunk.z);
                if (entry != null) {
                    entry.sendPacket(new net.minecraft.network.play.server.SPacketChunkData(chunk, 65535));
                    chunksSent++;
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"columns\":" + columns + ",\"chunksSent\":" + chunksSent
                    + ",\"biome\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
            return;
        }
        // /stellurgytest block harvest <dim> <x> <y> <z> — a player in survival, a diamond pickaxe in his
        // hand, breaks the block through PlayerInteractionManager#tryHarvestBlock: the call the server
        // makes when a player's dig completes, so removedByPlayer, harvestBlock and getDrops run in
        // production's order. Replies with every item entity that joined the world within a block of the
        // cell during the call, each with the fluid stacks its NBT carries under any key.
        if (args.length >= 5 && "harvest".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + args[1] + "}");
                return;
            }
            BlockPos target = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            net.minecraftforge.common.util.FakePlayer digger =
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world);
            if (digger.interactionManager.getGameType().isCreative()) {
                ProbeShared.send(sender, "{\"error\":\"the fake player is in creative, which harvests nothing\"}");
                return;
            }
            net.minecraft.util.math.AxisAlignedBB around = new net.minecraft.util.math.AxisAlignedBB(target).grow(1.0D);
            java.util.Set<Integer> before = new java.util.HashSet<>();
            for (net.minecraft.entity.item.EntityItem e : world.getEntitiesWithinAABB(
                    net.minecraft.entity.item.EntityItem.class, around)) {
                before.add(e.getEntityId());
            }
            net.minecraft.util.ResourceLocation broken = world.getBlockState(target).getBlock().getRegistryName();
            boolean harvested;
            digger.inventory.clear();
            digger.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND,
                    new net.minecraft.item.ItemStack(net.minecraft.init.Items.DIAMOND_PICKAXE));
            try {
                harvested = digger.interactionManager.tryHarvestBlock(target);
            } finally {
                digger.inventory.clear();
            }
            StringBuilder drops = new StringBuilder("[");
            for (net.minecraft.entity.item.EntityItem e : world.getEntitiesWithinAABB(
                    net.minecraft.entity.item.EntityItem.class, around)) {
                if (before.contains(e.getEntityId())) {
                    continue;
                }
                if (drops.length() > 1) {
                    drops.append(',');
                }
                drops.append(ProbeShared.droppedItemJson(e));
            }
            drops.append(']');
            ProbeShared.send(sender, "{\"ok\":true,\"pos\":[" + target.getX() + "," + target.getY() + "," + target.getZ() + "]"
                    + ",\"broken\":\"" + ProbeShared.escapeJson(broken == null ? "null" : broken.toString()) + "\""
                    + ",\"harvested\":" + harvested
                    + ",\"airAfter\":" + world.isAirBlock(target)
                    + ",\"drops\":" + drops + "}");
            return;
        }
        // /stellurgytest block place-picked <dim> <itemEntityId> <x> <y> <z> <face> — a player picks the item
        // entity up through EntityItem#onCollideWithPlayer (its pickup delay cleared first: the wait a
        // dropped item makes, time and not a decision) and uses what he then holds on that face of the
        // block at x y z through PlayerInteractionManager#processRightClickBlock — a right-click's server
        // half, so the item's own placement and the placed block's onBlockPlacedBy run. Replies with the
        // cell the face leads to and what stands there afterwards.
        if (args.length >= 7 && "place-picked".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + args[1] + "}");
                return;
            }
            net.minecraft.entity.Entity found = world.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            if (!(found instanceof net.minecraft.entity.item.EntityItem) || found.isDead) {
                ProbeShared.send(sender, "{\"error\":\"no living item entity\",\"entityId\":" + args[2] + "}");
                return;
            }
            BlockPos clicked = new BlockPos(ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0), ProbeShared.parseIntOr(args[5], 0));
            net.minecraft.util.EnumFacing face = net.minecraft.util.EnumFacing.byName(args[6].toLowerCase(java.util.Locale.ROOT));
            if (face == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown face\",\"face\":\"" + ProbeShared.escapeJson(args[6]) + "\"}");
                return;
            }
            net.minecraftforge.common.util.FakePlayer placer =
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world);
            net.minecraft.entity.item.EntityItem item = (net.minecraft.entity.item.EntityItem) found;
            net.minecraft.util.EnumActionResult result;
            boolean pickedUp;
            placer.inventory.clear();
            try {
                item.setNoPickupDelay();
                item.onCollideWithPlayer(placer);
                pickedUp = item.isDead;
                result = !pickedUp ? net.minecraft.util.EnumActionResult.PASS
                        : placer.interactionManager.processRightClickBlock(placer, world, placer.getHeldItemMainhand(),
                                net.minecraft.util.EnumHand.MAIN_HAND, clicked, face, 0.5F, 0.5F, 0.5F);
            } finally {
                placer.inventory.clear();
            }
            BlockPos into = clicked.offset(face);
            net.minecraft.util.ResourceLocation standing = world.getBlockState(into).getBlock().getRegistryName();
            ProbeShared.send(sender, "{\"ok\":true,\"pickedUp\":" + pickedUp + ",\"result\":\"" + result.name() + "\""
                    + ",\"placedAt\":[" + into.getX() + "," + into.getY() + "," + into.getZ() + "]"
                    + ",\"blockThere\":\"" + ProbeShared.escapeJson(standing == null ? "null" : standing.toString()) + "\"}");
            return;
        }
        if (args.length < 5 || !("at".equalsIgnoreCase(args[0]) || "biome-at".equalsIgnoreCase(args[0])
                || "light-at".equalsIgnoreCase(args[0]))) {
            ProbeShared.send(sender, "{\"error\":\"unknown block subcommand — try at <dim> <x> <y> <z> | biome-at <dim> <x> <y> <z> | light-at <dim> <x> <y> <z> | setmeta <dim> <x> <y> <z> <blockId> <meta> | activate <dim> <x> <y> <z> [sneak] [itemId] | place <dim> <x> <y> <z> <itemId> <yaw> <pitch> | break <dim> <x> <y> <z> | set-biome <dim> <x> <z> <radius> <biome> | set-biome-and-sync <dim> <x> <z> <radius> <biome> | harvest <dim> <x> <y> <z> | place-picked <dim> <itemEntityId> <x> <y> <z> <face>\"}");
            return;
        }
        boolean biomeMode = "biome-at".equalsIgnoreCase(args[0]);
        // light-at <dim> <x> <y> <z> — the world's own environment at a point, as vanilla answers it there
        // outside any update: sky and block light, whether the sky is seen, whether it rains there, and
        // whether it is day in that world. What a scenario reads to know where it put a body, not what
        // the body's update was told.
        if ("light-at".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer lightWorld = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (lightWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + args[1] + "}");
                return;
            }
            BlockPos at = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            ProbeShared.send(sender, "{\"pos\":[" + at.getX() + "," + at.getY() + "," + at.getZ() + "]"
                    + ",\"skyLight\":" + lightWorld.getLightFor(net.minecraft.world.EnumSkyBlock.SKY, at)
                    + ",\"brightness\":" + lightWorld.getLightBrightness(at)
                    + ",\"blockLight\":" + lightWorld.getLightFor(net.minecraft.world.EnumSkyBlock.BLOCK, at)
                    + ",\"canSeeSky\":" + lightWorld.canSeeSky(at)
                    + ",\"isRainingAt\":" + lightWorld.isRainingAt(at)
                    + ",\"heightMap\":" + lightWorld.getHeight(at.getX(), at.getZ())
                    + ",\"precipitationY\":" + lightWorld.getPrecipitationHeight(at).getY()
                    + ",\"isDaytime\":" + lightWorld.isDaytime() + "}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0);
        int y = ProbeShared.parseIntOr(args[3], 0);
        int z = ProbeShared.parseIntOr(args[4], 0);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(x, y, z);
        if (biomeMode) {
            net.minecraft.world.biome.Biome biome = world.getBiome(pos);
            net.minecraft.util.ResourceLocation rn = biome.getRegistryName();
            ProbeShared.send(sender, "{\"pos\":[" + x + "," + y + "," + z + "]"
                    + ",\"biome\":\"" + ProbeShared.escapeJson(rn == null ? "null" : rn.toString()) + "\""
                    + ",\"biomeId\":" + net.minecraft.world.biome.Biome.getIdForBiome(biome)
                    + ",\"biomeTemperature\":" + biome.getTemperature(pos) + "}");
            return;
        }
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        net.minecraft.util.ResourceLocation rn = state.getBlock().getRegistryName();
        @SuppressWarnings("deprecation")
        int meta = state.getBlock().getMetaFromState(state);
        // The state's own properties by name, beside the meta: a meta is what is SAVED, and two states
        // that save to one meta (a lossy encoding) can only be told apart here.
        Map<String, Object> properties = new LinkedHashMap<>();
        for (Map.Entry<net.minecraft.block.properties.IProperty<?>, Comparable<?>> property
                : state.getProperties().entrySet()) {
            properties.put(property.getKey().getName(), String.valueOf(property.getValue()));
        }
        ProbeShared.send(sender, "{\"pos\":[" + x + "," + y + "," + z + "]"
                + ",\"block\":\"" + ProbeShared.escapeJson(rn == null ? "null" : rn.toString()) + "\""
                + ",\"meta\":" + meta
                + ",\"isAir\":" + world.isAirBlock(pos)
                + ",\"properties\":" + ProbeShared.jsonMap(properties)
                + "}");
    }

    // ItemSealDetector dispatch-matrix probe ---------------------------


    /**
     * {@code /stellurgytest seal-detector check <dim> <x> <y> <z>} — reports
     * which of the six branches in {@link
     * dev.stannismod.stellurgy.item.ItemSealDetector#onItemUse}
     * (lines 34-50) would fire at the given position. Drives the same
     * {@link dev.stannismod.stellurgy.util.SealableBlockHandler}
     * predicates production uses, in the same order — so any change to
     * SealableBlockHandler is reflected. Only the if/else ordering is
     * replicated here; tests document the cross-reference back to
     * ItemSealDetector so a reordering of production gates is caught
     * during review even if the test still passes.
     *
     * <p>Returns {@code {"branch":"sealed"|"notsealmat"|"notsealblock"
     * |"notfullblock"|"fluid"|"other"}}. The branch name is exactly the
     * suffix of the corresponding {@code msg.sealdetector.&lt;branch&gt;}
     * i18n key the production code emits to the player.</p>
     */
    void handleSealDetector(net.minecraft.server.MinecraftServer server,
                                    ICommandSender sender, String[] args) {
        if (args.length >= 2 && "add-block-ban".equalsIgnoreCase(args[0])) {
            // /stellurgytest seal-detector add-block-ban <block-id>
            String blockId = args[1];
            net.minecraft.block.Block block =
                    ProbeShared.resolveBlock(blockId);
            if (block == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown block id\",\"id\":\""
                        + ProbeShared.escapeJson(blockId) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.util.SealableBlockHandler handler =
                    dev.stannismod.stellurgy.util.SealableBlockHandler.INSTANCE;
            if (!parkedSealLists.containsKey(block)) {
                parkedSealLists.put(block, new boolean[]{handler.isBlockBanned(block),
                        handler.getOverriddenSealableBlocks().contains(block)});
            }
            handler.addUnsealableBlock(block);
            ProbeShared.send(sender, "{\"ok\":true,\"id\":\"" + ProbeShared.escapeJson(blockId)
                    + "\",\"action\":\"added-to-blockBanList\"}");
            return;
        }
        if (args.length >= 2 && "remove-block-ban".equalsIgnoreCase(args[0])) {
            // /stellurgytest seal-detector remove-block-ban <block-id> — undo of
            // add-block-ban: puts the block back on exactly the lists it was on
            // before the first add. Leaving the ban list reaches the private
            // blockBanList via reflection, because production has no removal from
            // it and is not given one for a probe.
            String blockId = args[1];
            net.minecraft.block.Block block =
                    ProbeShared.resolveBlock(blockId);
            if (block == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown block id\",\"id\":\""
                        + ProbeShared.escapeJson(blockId) + "\"}");
                return;
            }
            boolean[] before = parkedSealLists.remove(block);
            if (before == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"id\":\"" + ProbeShared.escapeJson(blockId)
                        + "\",\"removed\":false}");
                return;
            }
            dev.stannismod.stellurgy.util.SealableBlockHandler handler =
                    dev.stannismod.stellurgy.util.SealableBlockHandler.INSTANCE;
            try {
                if (before[1]) {
                    handler.addSealableBlock(block); // also leaves the ban list
                } else if (!before[0]) {
                    java.lang.reflect.Field f = dev.stannismod.stellurgy.util.SealableBlockHandler
                            .class.getDeclaredField("blockBanList");
                    f.setAccessible(true);
                    @SuppressWarnings("unchecked")
                    java.util.List<net.minecraft.block.Block> list =
                            (java.util.List<net.minecraft.block.Block>) f.get(handler);
                    list.remove(block);
                }
                ProbeShared.send(sender, "{\"ok\":true,\"id\":\"" + ProbeShared.escapeJson(blockId)
                        + "\",\"removed\":" + !before[0] + "}");
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflection failed\",\"msg\":\""
                        + ProbeShared.escapeJson(e.getMessage()) + "\"}");
            }
            return;
        }
        if (args.length < 5 || !"check".equalsIgnoreCase(args[0])) {
            ProbeShared.send(sender, "{\"error\":\"unknown seal-detector subcommand — "
                    + "try check <dim> <x> <y> <z> | add-block-ban <block-id> | "
                    + "remove-block-ban <block-id>\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
        int x = ProbeShared.parseIntOr(args[2], 0);
        int y = ProbeShared.parseIntOr(args[3], 0);
        int z = ProbeShared.parseIntOr(args[4], 0);
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        BlockPos pos = new BlockPos(x, y, z);
        dev.stannismod.stellurgy.util.SealableBlockHandler h =
                dev.stannismod.stellurgy.util.SealableBlockHandler.INSTANCE;
        String branch;
        if (h.isBlockSealed(world, pos)) {
            branch = "sealed";
        } else {
            net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
            net.minecraft.block.material.Material mat = state.getMaterial();
            if (h.isMaterialBanned(mat)) {
                branch = "notsealmat";
            } else if (h.isBlockBanned(state.getBlock())) {
                branch = "notsealblock";
            } else if (dev.stannismod.stellurgy.util.SealableBlockHandler.isFullBlock(world, pos)) {
                branch = "notfullblock";
            } else if (state.getBlock() instanceof net.minecraftforge.fluids.IFluidBlock) {
                branch = "fluid";
            } else {
                branch = "other";
            }
        }
        ProbeShared.send(sender, "{\"pos\":[" + x + "," + y + "," + z + "]"
                + ",\"branch\":\"" + branch + "\"}");
    }

    // Mission probe ----------------------------------------


    // Event handler probes -------------------------------------------------
    //
    // No real player in headless dedicated server tests -> we can't assert
    // player-dimension-change side effects directly. What we CAN assert is:
    //   1. {@link dev.stannismod.stellurgy.event.PlanetEventHandler} is
    //      actually subscribed to the Forge event bus (its tick counter must
    //      advance under normal server ticks); a regression in the @Mod init
    //      wiring would silently leave Stellurgy running without an event handler.
    //   2. The dim-side wrap-up effects we DO have a probe surface for
    //      (StellurgyDimensionWorldInfo install, atmosphere registration, sky-color
    //      override) are pinned on a freshly loaded Stellurgy dim.
    //   3. The transition queue size is observable — a counter-test for the
    //      "no leaked transitions when the harness has no players" invariant.
    void handleEvent(net.minecraft.server.MinecraftServer server,
                             ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest event tick-counter | handlers | dim-side-effects <dim> | transitions\"}");
            return;
        }
        String sub = args[0].toLowerCase();
        if ("tick-counter".equals(sub)) {
            // The planet handler's tick count is the simplest wiring smoke: it
            // increments on every ServerTickEvent.END phase. If the
            // subscription was lost, the value freezes at zero or wherever
            // the last successful tick left it.
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("time", Stellurgy.serverState().planetEvents.ticks());
            // World total time as a cross-check: if the world is also frozen
            // (e.g. server paused), our counter wouldn't advance for a
            // legitimate reason — surface both so the test author can
            // disambiguate.
            net.minecraft.world.WorldServer overworld = server.getWorld(0);
            out.put("worldTotalTime", overworld == null ? -1L : overworld.getTotalWorldTime());
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        if ("handlers".equals(sub)) {
            // Heuristic registration check: instantiate the handler classes
            // by name (via Class.forName) and probe the Forge event bus.
            // Forge doesn't expose a "is X registered?" API directly, but
            // the listeners list inside EventBus is reflectable. Simpler /
            // less fragile: verify the well-known static field initial-state
            // contracts that only run if the @Mod init phase completed.
            Map<String, Object> out = new LinkedHashMap<>();
            // The planet handler's tick count is 0 before any ServerTickEvent fires
            // and >0 after at least one. Either way it MUST be
            // readable (regression would be a ClassNotFoundException or a
            // static initializer crash).
            try {
                long t = Stellurgy.serverState().planetEvents.ticks();
                out.put("planetEventHandler", "loaded");
                out.put("planetEventHandlerTime", t);
            } catch (Throwable e) {
                out.put("planetEventHandler", "missing: " + e.getClass().getSimpleName());
            }
            // RocketEventHandler imports client-only classes (LWJGL GL11,
            // FontRenderer, etc.) so a static `.class` reference on a
            // dedicated server triggers NoClassDefFoundError during
            // class verification. Probe via resource lookup instead —
            // the .class file IS shipped in the jar, we just can't load
            // it cleanly server-side. Resource presence is enough proof
            // that @Mod packaging didn't drop it.
            out.put("rocketEventHandler", classResourcePresent(
                    "dev/stannismod/stellurgy/event/RocketEventHandler") ? "shipped" : "missing");
            // PlanetWeatherEventHandler is server-loadable — direct static
            // reference works and additionally proves the class verifies.
            out.put("planetWeatherEventHandler",
                    dev.stannismod.stellurgy.world.weather.PlanetWeatherEventHandler.class.getName());
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        if ("dim-side-effects".equals(sub) && args.length >= 2) {
            // For the given Stellurgy dim, dump the player-facing side effects
            // that *would* fire when a player joins:
            //   - WorldInfo class (StellurgyDimensionWorldInfo wrapper present? — B1)
            //   - AtmosphereHandler registered? (dictates oxygen/vacuum on join)
            //   - DimensionProperties.skyColor (rendered by client on join)
            //   - DimensionProperties.gravity (applied by gravity handler)
            // No player needed — we just confirm the SERVER-SIDE state is
            // ready for the join to be coherent.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (dim == Integer.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"invalid dim id\",\"value\":\"" + args[1] + "\"}");
                return;
            }
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                net.minecraftforge.common.DimensionManager.initDimension(dim);
            }
            net.minecraft.world.WorldServer world =
                    net.minecraftforge.common.DimensionManager.getWorld(dim);
            dev.stannismod.stellurgy.dimension.DimensionProperties props =
                    dev.stannismod.stellurgy.dimension.DimensionManager
                            .getInstance().getDimensionProperties(dim);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("dim", dim);
            out.put("loaded", world != null);
            out.put("worldInfoClass", world == null ? "null"
                    : world.getWorldInfo().getClass().getName());
            out.put("hasAtmosphereHandler", probe.environment.atmosphereOfLoaded(dim) != null);
            out.put("isStellurgyPlanet",
                    dev.stannismod.stellurgy.dimension.DimensionManager
                            .getInstance().isDimensionCreated(dim));
            if (props != null) {
                out.put("planetName", props.getName());
                out.put("gravity", props.getGravitationalMultiplier());
                out.put("hasSkyColor", props.skyColor != null && props.skyColor.length > 0);
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(out));
            return;
        }
        if ("transitions".equals(sub)) {
            // The size of the queue is the only piece test code legitimately needs.
            ProbeShared.send(sender, "{\"ok\":true,\"size\":"
                    + Stellurgy.serverState().planetEvents.pendingTransitions() + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown event subcommand — try tick-counter | handlers | dim-side-effects <dim> | transitions\"}");
    }


    // Chunk-anchor probe -----------------------------------------------
    //
    // server-side tests of entity-tick paths (descent,
    // landing) need the rocket's chunk to stay loaded so the natural
    // server tick loop drives EntityRocket.onUpdate in its production
    // context (real neighbour-chunk visibility, real collision data,
    // real packet dispatch). The headless harness has no player, so by
    // default the chunk unloads after a few seconds of idle. We hold
    // a Stellurgy-namespaced ForgeChunkManager ticket per (dim, chunkX, chunkZ)
    // to keep them hot. Stellurgy already registers a
    // LoadingCallback in WorldEvents (mod-side, persistent), so
    // requesting tickets here piggy-backs on that registration.
    final java.util.Map<String, net.minecraftforge.common.ForgeChunkManager.Ticket>
            chunkTickets = new java.util.concurrent.ConcurrentHashMap<>();


    static String ticketKey(int dim, int cx, int cz) {
        return dim + ":" + cx + ":" + cz;
    }

    /**
     * The chunk tickets `satellite rocket-with` parks on the rockets it stands, keyed by the
     * rocket's entity id. Probe-local fixture state beside {@link #chunkTickets}: a rocket a
     * scenario parks in a plot chunk thousands of blocks from spawn has nobody holding its
     * chunk, and the vanilla autosave (every 900 server ticks) unloads every chunk no player
     * watches - persisting a LIVE rocket into the chunk's entity NBT and removing it from the
     * world, after which `rocket remove` answers found:false for a rocket alive on disk. The
     * ticket goes with the rocket: `rocket remove` releases it, and `chunk release-all` sweeps
     * any a scenario failed to dispose of.
     */
    final java.util.Map<Integer, net.minecraftforge.common.ForgeChunkManager.Ticket>
            rocketChunkTickets = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Hold the chunk {@code (cx,cz)} for the rest of rocket {@code rocketEntityId}'s life.
     * Returns false when the ticket is refused (mod quota exhausted) - the caller must refuse
     * loudly, because a scenario that parks a rocket now expects its chunk to stay loaded, and
     * everything four hundred ticks downstream would otherwise fail for a reason that is not
     * the scenario's subject.
     */
    boolean holdChunkForRocket(net.minecraft.world.WorldServer world, int rocketEntityId, int cx, int cz) {
        net.minecraftforge.common.ForgeChunkManager.Ticket stale = rocketChunkTickets.remove(rocketEntityId);
        if (stale != null) {
            net.minecraftforge.common.ForgeChunkManager.releaseTicket(stale);
        }
        net.minecraftforge.common.ForgeChunkManager.Ticket ticket =
                net.minecraftforge.common.ForgeChunkManager.requestTicket(
                        dev.stannismod.stellurgy.Stellurgy.instance, world,
                        net.minecraftforge.common.ForgeChunkManager.Type.NORMAL);
        if (ticket == null) {
            return false;
        }
        net.minecraftforge.common.ForgeChunkManager.forceChunk(ticket, new net.minecraft.util.math.ChunkPos(cx, cz));
        rocketChunkTickets.put(rocketEntityId, ticket);
        return true;
    }

    /**
     * Release the ticket parked on rocket {@code rocketEntityId}, if any. Idempotent - a
     * scenario's {@code finally} may call it blind.
     */
    void releaseRocketChunkTicket(int rocketEntityId) {
        net.minecraftforge.common.ForgeChunkManager.Ticket t = rocketChunkTickets.remove(rocketEntityId);
        if (t != null) {
            net.minecraftforge.common.ForgeChunkManager.releaseTicket(t);
        }
    }

    /**
     * Wall-clock bound for one chunk file IO drain. A healthy drain is a few region writes
     * (tens of milliseconds), so ten seconds is far beyond any healthy wait, and expiry means
     * the IO thread is stuck - which callers must report loudly instead of out-waiting.
     */
    private static final long CHUNK_IO_DRAIN_DEADLINE_MS = 10_000L;

    /**
     * Wait until the world's chunk file IO holds nothing for the chunk {@code (cx,cz)}: the anvil
     * loader has no NBT pending for it, no write of it is in flight, and the shared IO thread's
     * queue is fully drained (its queued and saved counters agree). A load answers from the
     * pending map first and the region file second, and the region file only holds what a
     * COMPLETED write put there - so a read made while either side still holds the chunk can
     * meet older bytes. Worse, a save queued while the chunk is already being written is
     * DROPPED (the loader keeps only the snapshot it is writing), so the fresh state can be
     * lost between a save and the very next reload - which is why callers drain before saving
     * as well as before reading.
     *
     * <p>Drains actively: while anything is pending, each pass also runs the loader's own
     * {@code flush()}, which writes pending chunks on the calling thread instead of waiting out
     * the IO thread's inter-write sleep. The pending and in-flight collections and the IO counters
     * are private in vanilla, read through reflection with both the dev (MCP) and the production
     * (SRG) field names.</p>
     *
     * @return {@code null} when the IO is quiet, or a description of what was still held when
     *         the deadline expired - the caller must refuse to proceed on a fault, never read
     *         or write past it.
     */
    static String drainChunkFileIo(net.minecraft.world.WorldServer world, int cx, int cz) {
        net.minecraft.world.gen.ChunkProviderServer provider = world.getChunkProvider();
        boolean anvil = provider.chunkLoader instanceof net.minecraft.world.chunk.storage.AnvilChunkLoader;
        net.minecraft.util.math.ChunkPos pos = new net.minecraft.util.math.ChunkPos(cx, cz);
        long deadline = System.nanoTime() + CHUNK_IO_DRAIN_DEADLINE_MS * 1_000_000L;
        try {
            java.lang.reflect.Field pendingField = null;
            java.lang.reflect.Field inFlightField = null;
            if (anvil) {
                pendingField = net.minecraftforge.fml.relauncher.ReflectionHelper.findField(
                        net.minecraft.world.chunk.storage.AnvilChunkLoader.class, "chunksToSave", "field_75828_a");
                inFlightField = net.minecraftforge.fml.relauncher.ReflectionHelper.findField(
                        net.minecraft.world.chunk.storage.AnvilChunkLoader.class, "chunksBeingSaved", "field_193415_c");
            }
            java.lang.reflect.Field queuedField = net.minecraftforge.fml.relauncher.ReflectionHelper.findField(
                    net.minecraft.world.storage.ThreadedFileIOBase.class, "writeQueuedCounter", "field_75740_c");
            java.lang.reflect.Field savedField = net.minecraftforge.fml.relauncher.ReflectionHelper.findField(
                    net.minecraft.world.storage.ThreadedFileIOBase.class, "savedIOCounter", "field_75737_d");
            net.minecraft.world.storage.ThreadedFileIOBase io =
                    net.minecraft.world.storage.ThreadedFileIOBase.getThreadedIOInstance();
            while (true) {
                boolean pending = anvil
                        && ((java.util.Map<?, ?>) pendingField.get(provider.chunkLoader)).containsKey(pos);
                boolean inFlight = anvil
                        && ((java.util.Set<?>) inFlightField.get(provider.chunkLoader)).contains(pos);
                boolean queueBusy = queuedField.getLong(io) != savedField.getLong(io);
                if (!pending && !inFlight && !queueBusy) {
                    return null;
                }
                if (System.nanoTime() >= deadline) {
                    return "chunk (" + cx + "," + cz + ") file IO not quiet after "
                            + CHUNK_IO_DRAIN_DEADLINE_MS + " ms: pending=" + pending
                            + ", inFlight=" + inFlight + ", ioQueueBusy=" + queueBusy;
                }
                if (anvil) {
                    net.minecraft.world.chunk.storage.AnvilChunkLoader anvilLoader =
                            (net.minecraft.world.chunk.storage.AnvilChunkLoader) provider.chunkLoader;
                    // Push pending writes on this thread rather than wait out the IO thread's
                    // inter-write sleep - but only when something is pending: a flush against an
                    // empty queue writes nothing and logs a line per call.
                    if (anvilLoader.getPendingSaveCount() > 0) {
                        anvilLoader.flush();
                    }
                }
                try {
                    Thread.sleep(5L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return "interrupted while draining chunk (" + cx + "," + cz + ") file IO";
                }
            }
        } catch (ReflectiveOperationException | RuntimeException reflectionFailed) {
            return "could not read the chunk file IO state of (" + cx + "," + cz + "): " + reflectionFailed;
        }
    }


    void handleChunk(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest chunk forceload <dim> <cx> <cz> | cycle <dim> <cx> <cz> | loaded <dim> [cx cz] | release <dim> <cx> <cz> | release-all | list\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        if ("forceload".equals(sub) && args.length >= 4) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int cx = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            int cz = ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE);
            // Bring the dimension up if it isn't already — required for
            // tests that force-load chunks in a non-overworld dim that
            // would otherwise be unloaded between tests in the shared
            // harness.
            if (net.minecraftforge.common.DimensionManager.isDimensionRegistered(dim)) {
                net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
                if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                    net.minecraftforge.common.DimensionManager.initDimension(dim);
                }
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            String key = ticketKey(dim, cx, cz);
            net.minecraftforge.common.ForgeChunkManager.Ticket existing = chunkTickets.get(key);
            if (existing != null) {
                ProbeShared.send(sender, "{\"ok\":true,\"already\":true,\"dim\":" + dim
                        + ",\"cx\":" + cx + ",\"cz\":" + cz + "}");
                return;
            }
            net.minecraftforge.common.ForgeChunkManager.Ticket ticket =
                    net.minecraftforge.common.ForgeChunkManager.requestTicket(
                            dev.stannismod.stellurgy.Stellurgy.instance, world,
                            net.minecraftforge.common.ForgeChunkManager.Type.NORMAL);
            if (ticket == null) {
                ProbeShared.send(sender, "{\"error\":\"could not allocate chunk ticket (mod quota exhausted?)\"}");
                return;
            }
            net.minecraftforge.common.ForgeChunkManager.forceChunk(ticket,
                    new net.minecraft.util.math.ChunkPos(cx, cz));
            chunkTickets.put(key, ticket);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim
                    + ",\"cx\":" + cx + ",\"cz\":" + cz + "}");
            return;
        }
        if ("cycle".equals(sub) && args.length >= 4) {
            // Save a chunk, drop it, and read it back from disk — a REAL unload/reload, which is the
            // only way to ask a tile whether its own state survives one. Nothing else in the probe
            // surface can: a force-loaded chunk never leaves memory, so a test against it proves
            // that the object was never collected rather than that its NBT round-trips.
            //
            // Every step is bracketed by a file IO drain (drainChunkFileIo): the anvil loader drops
            // a save queued while the chunk is being written, and answers a load from the region
            // file's OLDER bytes while a write is in flight, so an unbracketed cycle can reload
            // pre-save state and redden a pin that round-tripped correctly. A drain that cannot go
            // quiet inside its deadline refuses the verb instead of cycling on stale bytes.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int cx = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            int cz = ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.world.gen.ChunkProviderServer provider = world.getChunkProvider();
            net.minecraft.world.chunk.Chunk loaded = provider.getLoadedChunk(cx, cz);
            boolean wasLoaded = loaded != null;
            boolean dropped = false;
            if (wasLoaded) {
                // Quiesce BEFORE saving: the save below must not queue its fresh NBT behind an
                // in-flight write of this same chunk, or the loader drops it (see drainChunkFileIo).
                String ioFault = drainChunkFileIo(world, cx, cz);
                if (ioFault != null) {
                    ProbeShared.send(sender, "{\"error\":\"chunk file IO did not go quiet before the save\""
                            + ",\"detail\":\"" + ProbeShared.escapeJson(ioFault) + "\"}");
                    return;
                }
                try {
                    world.saveAllChunks(true, null);
                } catch (net.minecraft.world.MinecraftException failed) {
                    ProbeShared.send(sender, "{\"error\":\"could not save before unloading\",\"msg\":\""
                            + ProbeShared.escapeJson(failed.getMessage()) + "\"}");
                    return;
                }
                // And again before the unload's own save is queued behind the one just taken.
                ioFault = drainChunkFileIo(world, cx, cz);
                if (ioFault != null) {
                    ProbeShared.send(sender, "{\"error\":\"chunk file IO did not go quiet after the save\""
                            + ",\"detail\":\"" + ProbeShared.escapeJson(ioFault) + "\"}");
                    return;
                }
                provider.queueUnload(loaded);
                // Drain the unload queue on this call rather than waiting for a natural tick: a test
                // that has to sleep for an unload cannot say whether it ever happened.
                //
                // The liveness check reads the map DIRECTLY on purpose. `getLoadedChunk` clears
                // `unloadQueued` as a side effect, so asking it "is the chunk gone yet" cancels the
                // very unload being waited for — measured: the probe reported dropped=false forever
                // while doing nothing but un-queueing its own request.
                long key = net.minecraft.util.math.ChunkPos.asLong(cx, cz);
                for (int drain = 0; drain < 8 && provider.id2ChunkMap.containsKey(key); drain++) {
                    provider.tick();
                }
                dropped = !provider.id2ChunkMap.containsKey(key);
            }
            // The reload itself is bracketed too: the load reads the pending map first and the
            // region file second, so a write still in flight for this chunk answers older bytes.
            String ioFault = drainChunkFileIo(world, cx, cz);
            if (ioFault != null) {
                ProbeShared.send(sender, "{\"error\":\"chunk file IO did not go quiet before the reload\""
                        + ",\"detail\":\"" + ProbeShared.escapeJson(ioFault) + "\"}");
                return;
            }
            net.minecraft.world.chunk.Chunk fresh = provider.provideChunk(cx, cz);
            ProbeShared.send(sender, "{\"ok\":true,\"wasLoaded\":" + wasLoaded + ",\"dropped\":" + dropped
                    + ",\"reloaded\":" + (fresh != null)
                    + ",\"sameInstance\":" + (fresh == loaded) + "}");
            return;
        }
        if ("loaded".equals(sub) && args.length >= 2) {
            // loaded <dim> [cx cz] — read-only: is that chunk in memory, and how many are. Asked
            // WITHOUT loading anything (getLoadedChunk, never provideChunk), because the question
            // "did this cause a load" cannot be answered by an instrument that loads.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.world.gen.ChunkProviderServer provider = world.getChunkProvider();
            if (args.length >= 4) {
                int cx = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
                int cz = ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE);
                boolean present = provider.id2ChunkMap.containsKey(
                        net.minecraft.util.math.ChunkPos.asLong(cx, cz));
                ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"cx\":" + cx + ",\"cz\":" + cz
                        + ",\"loaded\":" + present + ",\"count\":" + provider.id2ChunkMap.size() + "}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"count\":" + provider.id2ChunkMap.size() + "}");
            return;
        }
        if ("release".equals(sub) && args.length >= 4) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int cx = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            int cz = ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE);
            String key = ticketKey(dim, cx, cz);
            net.minecraftforge.common.ForgeChunkManager.Ticket t = chunkTickets.remove(key);
            if (t != null) {
                net.minecraftforge.common.ForgeChunkManager.releaseTicket(t);
                ProbeShared.send(sender, "{\"ok\":true,\"released\":\"" + key + "\"}");
            } else {
                ProbeShared.send(sender, "{\"ok\":true,\"released\":\"none\"}");
            }
            return;
        }
        if ("release-all".equals(sub)) {
            int n = chunkTickets.size();
            for (net.minecraftforge.common.ForgeChunkManager.Ticket t : chunkTickets.values()) {
                try {
                    net.minecraftforge.common.ForgeChunkManager.releaseTicket(t);
                } catch (RuntimeException ignored) {
                }
            }
            chunkTickets.clear();
            // The rocket-parked tickets ride the same sweep: a scenario that failed to dispose of
            // its rocket must not leave its chunk held for the rest of the boot.
            int rockets = rocketChunkTickets.size();
            for (net.minecraftforge.common.ForgeChunkManager.Ticket t : rocketChunkTickets.values()) {
                try {
                    net.minecraftforge.common.ForgeChunkManager.releaseTicket(t);
                } catch (RuntimeException ignored) {
                }
            }
            rocketChunkTickets.clear();
            ProbeShared.send(sender, "{\"ok\":true,\"released\":" + n + ",\"rocketsReleased\":" + rockets + "}");
            return;
        }
        if ("list".equals(sub)) {
            StringBuilder sb = new StringBuilder("{\"tickets\":[");
            boolean first = true;
            for (String k : chunkTickets.keySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append("\"").append(k).append("\"");
            }
            sb.append("],\"rocketTickets\":[");
            boolean firstRocket = true;
            for (Integer rocketId : new java.util.TreeSet<>(rocketChunkTickets.keySet())) {
                if (!firstRocket) sb.append(',');
                firstRocket = false;
                sb.append(rocketId);
            }
            sb.append("]}");
            ProbeShared.send(sender, sb.toString());
            return;
        }
        // /stellurgytest chunk hold <dim> <x> <y> <z> [radiusChunks]  |  /stellurgytest chunk release
        //
        // HOLD the chunks around a world position for the rest of the scenario, with a real Forge
        // ticket — as opposed to `warmup`, which calls provideChunk once and lets everything go again
        // on the next chunk sweep.
        //
        // <p><b>Why a scenario needs this at all.</b> A loose body standing on a tier-2 ship lives at
        // the SHIP'S WORLD POSE, and that pose is a virtual transform: the ship's blocks are in a
        // subspace shipyard somewhere else entirely, so nothing holds the chunks the body is actually
        // standing in. In play the pilot does. Headless nobody does, the chunk goes on the next sweep,
        // and vanilla removes the entity with it — measured 2026-08-25 as a body that production had
        // just called {@code aboard:true} being absent from its world's uuid map one command later,
        // with the world up and the ship still resolving.
        //
        // <p>Holds ACCUMULATE and `release` drops them all: following a ship across a crossing means
        // holding two worlds at once, and the arrival side has to be held BEFORE the arrival — the
        // crossing spawns what it carried the moment the ship is rebuilt, and an unheld chunk is swept
        // with everything standing in it. A scenario that forgets to release leaks chunk loaders for
        // the rest of the boot, which is why `release` is idempotent and cheap enough for an
        // {@code @After}.
        if ("hold".equals(sub) && args.length >= 5) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = probe.vs.vsWorld(sender, dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            int cx = ((int) ProbeShared.parseDoubleOr(args[2], 0)) >> 4;
            int cz = ((int) ProbeShared.parseDoubleOr(args[4], 0)) >> 4;
            int radius = args.length >= 6 ? ProbeShared.parseIntOr(args[5], 1) : 1;
            net.minecraftforge.common.ForgeChunkManager.Ticket ticket =
                    net.minecraftforge.common.ForgeChunkManager.requestTicket(
                            dev.stannismod.stellurgy.Stellurgy.instance, world,
                            net.minecraftforge.common.ForgeChunkManager.Type.NORMAL);
            if (ticket == null) {
                // Loud: a refused ticket means the scenario is running without the hold it asked for,
                // and everything downstream would then fail for a reason that is not its subject.
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"chunk ticket refused\",\"dim\":" + dim + "}");
                return;
            }
            heldChunks.add(ticket);
            int forced = 0;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    net.minecraftforge.common.ForgeChunkManager.forceChunk(
                            ticket, new net.minecraft.util.math.ChunkPos(cx + dx, cz + dz));
                    world.getChunkProvider().provideChunk(cx + dx, cz + dz);
                    forced++;
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"cx\":" + cx + ",\"cz\":" + cz
                    + ",\"forced\":" + forced + ",\"holds\":" + heldChunks.size() + "}");
            return;
        }
        if ("release".equals(sub)) {
            int had = heldChunks.size();
            releaseHeldChunks();
            ProbeShared.send(sender, "{\"ok\":true,\"released\":" + had + "}");
            return;
        }
        if ("warmup".equals(sub) && args.length >= 6) {
            // /stellurgytest chunk warmup <dim> <cx1> <cz1> <cx2> <cz2>
            //
            // Synchronously provideChunk(cx, cz) for every (cx,cz) in the
            // rectangle, then ALSO touch a 1-chunk halo on each side so
            // populate(...) fires for the inner rectangle. Vanilla
            // ChunkProviderServer triggers populate when all 4 neighbours
            // are loaded; without the halo, populate fires lazily after
            // a test has already cleared blocks at the rectangle's edge,
            // and worldgen decorations (trees, leaves) silently land
            // back into the cleared region.
            //
            // Returns:
            //   ok          - true iff every chunk in the inner rectangle
            //                 is World.isAreaLoaded after warmup
            //   inner       - number of chunks in the inner rectangle
            //   provided    - total provideChunk calls (inner + halo)
            //   allLoaded   - World.isAreaLoaded over the inner rectangle
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int cx1 = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            int cz1 = ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE);
            int cx2 = ProbeShared.parseIntOr(args[4], Integer.MIN_VALUE);
            int cz2 = ProbeShared.parseIntOr(args[5], Integer.MIN_VALUE);
            if (cx1 == Integer.MIN_VALUE || cz1 == Integer.MIN_VALUE
                    || cx2 == Integer.MIN_VALUE || cz2 == Integer.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"invalid chunk coords\"}");
                return;
            }
            int xMin = Math.min(cx1, cx2), xMax = Math.max(cx1, cx2);
            int zMin = Math.min(cz1, cz2), zMax = Math.max(cz1, cz2);
            // Soft cap — populate() per chunk is expensive (trees, ores,
            // structures); refuse pathological warmups that would block
            // the harness for minutes.
            int innerCount = (xMax - xMin + 1) * (zMax - zMin + 1);
            if (innerCount > 256) {
                ProbeShared.send(sender, "{\"error\":\"warmup area too large\",\"innerChunks\":"
                        + innerCount + ",\"cap\":256}");
                return;
            }
            // Init dim if needed (same as forceload).
            if (net.minecraftforge.common.DimensionManager.isDimensionRegistered(dim)) {
                net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
                if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                    net.minecraftforge.common.DimensionManager.initDimension(dim);
                }
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            int provided = 0;
            // Halo: extend 1 chunk on each side so populate fires for the
            // entire inner rectangle (populate(X) needs +1/+1, +1/0, 0/+1
            // neighbours loaded — covered by the halo).
            for (int cx = xMin - 1; cx <= xMax + 1; cx++) {
                for (int cz = zMin - 1; cz <= zMax + 1; cz++) {
                    try {
                        net.minecraft.world.chunk.Chunk c =
                                world.getChunkProvider().provideChunk(cx, cz);
                        if (c != null) provided++;
                    } catch (RuntimeException ignored) {
                        // Worldgen of one bad chunk shouldn't break the whole
                        // warmup; let the caller decide if allLoaded=false is
                        // a fatal error for them.
                    }
                }
            }
            boolean allLoaded = world.isAreaLoaded(
                    new net.minecraft.util.math.BlockPos(xMin << 4, 0, zMin << 4),
                    new net.minecraft.util.math.BlockPos((xMax << 4) + 15, 255, (zMax << 4) + 15),
                    false);
            ProbeShared.send(sender, "{\"ok\":" + allLoaded
                    + ",\"dim\":" + dim
                    + ",\"inner\":" + innerCount
                    + ",\"provided\":" + provided
                    + ",\"allLoaded\":" + allLoaded + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown chunk subcommand\"}");
    }


    // Server clock probes ----------------------------------------------
    //
    // Companion to the chunk-anchor probe. Once the rocket's chunk is force-loaded, a test needs the
    // server's natural tick loop to run N times so EntityRocket.onUpdate is invoked in its production
    // context (rather than driving it synthetically via /stellurgytest rocket tick).
    //
    // A command handler CANNOT provide that wait, and the reason is structural rather than incidental:
    // console commands are drained on the server thread, which is the one thread that advances
    // world time, so any handler that blocks waiting for the clock is blocking the clock. `tick-count`
    // is therefore the instant read, and the waiting belongs to the TEST thread, which is free while
    // the server ticks. Both verbs report `onServerThread` so the claim is measured on every call
    // rather than asserted in a comment — an earlier comment here asserted the opposite and was
    // believed for months.
    void handleServer(MinecraftServer server, ICommandSender sender, String[] args) {
        // /stellurgytest server tick-count <dim> — one instant read of the world's own clock. This is the
        // observable a test-side wait is built from: read, sleep in the TEST jvm, read again.
        if (args.length >= 2 && "tick-count".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim
                    + ",\"tick\":" + world.getTotalWorldTime()
                    + ",\"worldTime\":" + world.getWorldInfo().getWorldTime()
                    + ",\"onServerThread\":" + server.isCallingFromMinecraftThread() + "}");
            return;
        }
        if (args.length >= 3 && "wait".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int ticksToWait = ProbeShared.parseIntOr(args[2], 0);
            if (ticksToWait <= 0 || ticksToWait > 6000) {
                ProbeShared.send(sender, "{\"error\":\"ticksToWait must be in (0, 6000]\"}");
                return;
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            long start = world.getTotalWorldTime();
            long deadline = start + ticksToWait;
            // Wall-clock guard so a stuck/slow server can't hang the test
            // harness: budget 200ms per requested tick, capped at 30 s.
            // The harness's per-command marker timeout is ~60 s so we
            // stay well clear.
            long wallStart = System.currentTimeMillis();
            long wallBudgetMs = Math.min(30_000L, Math.max(1000L, ticksToWait * 200L));
            while (world.getTotalWorldTime() < deadline) {
                if (System.currentTimeMillis() - wallStart > wallBudgetMs) break;
                try {
                    Thread.sleep(25L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            long end = world.getTotalWorldTime();
            // SAY whether the clock actually moved. Measured 2026-08-17: it does not — this handler
            // runs ON the server thread, the one thread that advances world time, so the poll above
            // can only ever watch a stopped clock and then give up on its wall budget. Every caller
            // that read this as "N ticks have now happened" was reading a sleep. The verb keeps
            // working (it does burn wall time, which some callers only ever wanted) but it may not
            // report that silently: `advanced` is the field a test must look at, and the hint says
            // what to do instead.
            boolean advanced = end > start;
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim
                    + ",\"startTick\":" + start
                    + ",\"endTick\":" + end
                    + ",\"elapsedTicks\":" + (end - start)
                    + ",\"requested\":" + ticksToWait
                    + ",\"advanced\":" + advanced
                    + ",\"onServerThread\":" + server.isCallingFromMinecraftThread()
                    + (advanced ? "" : ",\"hint\":\"the clock did not move: this handler runs on the "
                                       + "server thread and cannot let it tick - use 'server tick-count <dim>' "
                                       + "and wait from the test side instead\"")
                    + ",\"wallMs\":" + (System.currentTimeMillis() - wallStart) + "}");
            return;
        }
        // Block the server's TICK LOOP for a while, the way a real overloaded server does.
        //
        // The block is scheduled onto the server thread rather than run inline. That is belt and
        // braces, not necessity: handlers ALREADY run on the server thread (measured 2026-08-17 — the
        // wait verb above cannot see the overworld clock move), and `addScheduledTask` invoked from
        // that thread runs its runnable immediately, so this path stalls the loop either way.
        // Vanilla then logs its own "Can't keep up! ... skipping N tick(s)" and resumes, which is the
        // whole point: a per-tick threshold anywhere in the codebase means something different across
        // a tick that really took three seconds, and until now nothing in the harness could produce
        // one. Bounded to 10 s so it can never approach the harness's command timeout.
        if (args.length >= 2 && "stall".equalsIgnoreCase(args[0])) {
            long ms = ProbeShared.parseIntOr(args[1], 0);
            if (ms <= 0L || ms > 10_000L) {
                ProbeShared.send(sender, "{\"error\":\"stallMs must be in (0, 10000]\"}");
                return;
            }
            net.minecraft.world.WorldServer overworld = server.getWorld(0);
            long before = overworld == null ? -1L : overworld.getTotalWorldTime();
            long wallStart = System.currentTimeMillis();
            final long blockFor = ms;
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            server.addScheduledTask(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(blockFor);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                }
            });
            try {
                done.await(blockFor + 5000L, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            long after = overworld == null ? -1L : overworld.getTotalWorldTime();
            // ticksAdvanced is the witness: the whole point is that FEWER ticks ran than wall time
            // would suggest. A caller that sees ticksAdvanced ~= wallMs/50 did not stall anything.
            ProbeShared.send(sender, "{\"ok\":true,\"requestedMs\":" + ms
                    + ",\"wallMs\":" + (System.currentTimeMillis() - wallStart)
                    + ",\"startTick\":" + before
                    + ",\"endTick\":" + after
                    + ",\"ticksAdvanced\":" + (after - before) + "}");
            return;
        }
        if (args.length >= 1 && "save-dimensions".equalsIgnoreCase(args[0])) {
            // /stellurgytest server save-dimensions — force the Stellurgy galaxy save (writes
            // advRocketry/temp.dat + advRocketry/planetDefs.xml) so a multi-boot
            // test can read/edit the world XML deterministically without waiting
            // for a WorldSaveEvent autosave or relying on shutdown timing.
            try {
                DimensionManager.getInstance().saveDimensions(
                        dev.stannismod.stellurgy.dimension.DimensionManager.workingPath);
                java.io.File saveRoot = net.minecraftforge.common.DimensionManager.getCurrentSaveRootDirectory();
                java.io.File xml = new java.io.File(saveRoot,
                        dev.stannismod.stellurgy.dimension.DimensionManager.workingPath + "/planetDefs.xml");
                ProbeShared.send(sender, "{\"ok\":true,\"xmlPath\":\"" + ProbeShared.escapeJson(xml.getAbsolutePath())
                        + "\",\"xmlExists\":" + xml.exists() + "}");
            } catch (Exception e) {
                ProbeShared.send(sender, "{\"error\":\"saveDimensions threw\",\"msg\":\""
                        + ProbeShared.escapeJson(String.valueOf(e.getMessage())) + "\"}");
            }
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest server tick-count <dim> | wait <dim> <ticks> "
                + "| stall <ms> | save-dimensions\"}");
    }


    /**
     * True if the {@code <slashed>.class} resource is reachable via the
     * current thread's context classloader. Used to verify the presence of
     * client-only event handler classes on dedicated server without
     * triggering verification (which references LWJGL / client classes
     * that aren't on the dedicated-server classpath).
     */
    private static boolean classResourcePresent(String slashed) {
        return Thread.currentThread().getContextClassLoader()
                .getResource(slashed + ".class") != null;
    }

}