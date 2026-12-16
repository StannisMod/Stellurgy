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
 * Fixture verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class FixtureVerbs {
    private final TestProbeCommand probe;

    FixtureVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    void handleFixture(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length > 0 && "capital".equalsIgnoreCase(args[0])) {
            if (args.length != 8) { ProbeShared.send(sender, "{\"error\":\"capital requires a dimension and two block positions\"}"); return; }
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(Integer.parseInt(args[1]));
            if (world == null) { ProbeShared.send(sender, "{\"error\":\"world is not loaded\"}"); return; }
            BlockPos from = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            BlockPos to = new BlockPos(Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
            Map<String, Integer> blocks = new java.util.TreeMap<>();
            int uninspected = 0;
            for (BlockPos pos : BlockPos.getAllInBox(from, to)) {
                if (!world.isBlockLoaded(pos)) { uninspected++; continue; }
                net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
                if (state.getBlock().isAir(state, world, pos)) continue;
                String key = state.getBlock().getRegistryName() + "@" + state.getBlock().getMetaFromState(state);
                blocks.put(key, blocks.getOrDefault(key, 0) + 1);
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("uninspected", uninspected);
            result.put("blocks", blocks);
            ProbeShared.send(sender, ProbeShared.jsonMap(result));
            return;
        }
        if (args.length >= 6 && "core".equalsIgnoreCase(args[0]) && "fuel".equalsIgnoreCase(args[1])) {
            // /stellurgytest fixture core fuel <dim> <x> <y> <z> — loads one fresh fuel element into
            // the nuclear core at pos through the core's own slot, the same insert the rocket
            // fixture's nuclear variants make (loadFuelElement below). The one world-side way to
            // fuel a core a fixture did not place, for a scenario that extends a fixture's core
            // stack. Refuses a tile that is not a nuclear core and a slot that already holds an
            // element, so a mis-aimed call cannot silently load nothing or double a stack.
            int dim = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[3], 0);
            int y = ProbeShared.parseIntOr(args[4], 0);
            int z = ProbeShared.parseIntOr(args[5], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.TileNuclearCore)) {
                ProbeShared.send(sender, "{\"error\":\"tile is not a nuclear core\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            if (!((dev.stannismod.stellurgy.tile.TileNuclearCore) tile).fuel().getStackInSlot(0).isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"core already holds an element\",\"pos\":[" + x + "," + y + "," + z + "]}");
                return;
            }
            probe.arrange.loadFuelElement(world, pos);
            ProbeShared.send(sender, "{\"ok\":true,\"loaded\":true}");
            return;
        }
        // pre-load a 3×3 chunk area around the fixture origin
        // so per-variant setBlockState below hits loaded chunks. ROCKET
        // FIXTURE IS DEDUCTED FROM THIS PATH: aggressive pre-load there
        // triggered a 2 s server-thread block on cold-start, and the
        // subsequent natural-tick burst race-cleared {@code isInFlight}
        // on rockets force-launched right after, breaking 3 launch tests
        // 100 % under load. Other fixture variants
        // (multiblock / machine) don't race the natural-tick burst —
        // their assertion windows are larger.
        if (args.length >= 6 && !"rocket".equalsIgnoreCase(args[0])) {
            int preloadDim = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            int preloadX = ProbeShared.parseIntOr(args[3], 0);
            int preloadZ = ProbeShared.parseIntOr(args[5], 0);
            net.minecraft.world.WorldServer preloadWorld = server.getWorld(preloadDim);
            if (preloadWorld != null) {
                probe.infra.ensureChunkAreaLoaded(preloadWorld, preloadX, preloadZ, 1);
            }
        }
        if (args.length >= 5 && "rocket".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int baseX = ProbeShared.parseIntOr(args[2], 0);
            int baseY = ProbeShared.parseIntOr(args[3], 64);
            int baseZ = ProbeShared.parseIntOr(args[4], 0);
            // Optional variant — defaults to "simple" (full happy-path rocket).
            // Recognised variants:
            //   simple              — full rocket: 2 engines, 6 fuel tanks, guidance, seat
            //   invalid-no-engine   — same minus engines       -> expects NOENGINES on scan
            //   invalid-no-fuel-tank — same minus fuel tanks   -> expects NOFUEL on scan
            //   invalid-no-seat     — same minus seat          -> assembles (seat not enforced;
            //                                                    documents production behaviour)
            //   invalid-no-guidance — same minus guidance comp -> expects NOGUIDANCE on scan
            //   with-advanced-flight-computer — simple + 1 advancedFlightComputer block
            //                                   (tier-2 gate; inert without Valkyrien Skies)
            //   advanced-flight-computer-only — simple minus guidance + 1 advancedFlightComputer
            //                                   (AFC is the tier-2 brain; with VS -> ship, without
            //                                    VS -> NOGUIDANCE, the fallback still needs guidance)
            String variant = args.length >= 6 ? args[5].toLowerCase(java.util.Locale.ROOT) : "simple";
            // Three tier-2 hulls that differ from with-pilot-seat only in what can push or turn them,
            // for the scenarios whose subject is that difference:
            //   hull-without-actuators    — the with-pilot-seat hull with NOTHING that pushes or turns:
            //                               no main engines, no pushers, no reaction wheel. What a
            //                               flight computer can deliver through it is zero in every
            //                               direction, so its thrust-to-weight is zero and the
            //                               assembler asks twice before building it.
            //   wheel-only-hull           — the same hull with the one reaction wheel and no motor:
            //                               torque about every axis, no force along any.
            // And one decked craft with somewhere to put cargo:
            //   with-pilot-deck-and-hold  — with-pilot-deck plus an EMPTY chest standing on the deck
            //                               beside the pilot seat, mirroring the flight computer on the
            //                               seat's other side, as a hold cargo can be stowed in after
            //                               assembly; the reply names where it sits relative to the
            //                               flight computer.
            //   with-pilot-deck-and-tank  — the same craft with an EMPTY liquid tank standing where the
            //                               chest would, as a tank fluid can be poured into after
            //                               assembly; the reply names where it sits relative to the
            //                               flight computer.
            //   with-pilot-deck-and-fuel-tank — the same, with an EMPTY monopropellant ROCKET fuel tank
            //                               in that cell instead: a holder only its role's fluid enters.
            // And one jump craft too TALL for its generator's own window:
            //   with-jump-drive-and-mast  — with-jump-drive plus an iron mast standing on the deck's
            //                               north-west corner, rising past the top of the cube the
            //                               generator holds up alone, so the hull fits only with the
            //                               craft's emitter. Upward because the assembler takes
            //                               nothing beyond the pad's footprint, and that footprint
            //                               lies wholly inside the generator's window horizontally.
            // And one jump craft that charges its own drive:
            //   with-powered-jump-drive   — with-jump-drive plus libVulpes' creative power plug standing
            //                               on the capacitor, so the bank is filled by the ship's own
            //                               grid from the moment the plug ticks — the way a player's
            //                               generation fills it — rather than by a probe. The tower
            //                               rises one course to keep the plug inside the scan.
            boolean jumpMast = "with-jump-drive-and-mast".equals(variant);
            boolean poweredJumpDrive = "with-powered-jump-drive".equals(variant);
            boolean bareHull = "hull-without-actuators".equals(variant);
            boolean wheelOnlyHull = "wheel-only-hull".equals(variant);
            //   no-reverse-hull           — the with-pilot-seat hull without the pushers that drive it
            //                               BACKWARD along its helm's forward axis: it can push forward,
            //                               sideways, up and down and turn about every axis, and has
            //                               nothing that slows it once it moves nose-first.
            boolean noReverseHull = "no-reverse-hull".equals(variant);
            //   heave-only-hull           — the with-pilot-seat hull without any pusher that drives it
            //                               along its helm's forward or sideways axis: its main engines
            //                               and four corner lifters lift it, the pushers under the
            //                               column's ends press it down, and it turns about roll and pitch
            //                               by their differential and about yaw by its wheel. Level, it
            //                               can push nowhere across the vertical.
            boolean heaveOnlyHull = "heave-only-hull".equals(variant);
            boolean includeHold = "with-pilot-deck-and-hold".equals(variant);
            boolean deckFuelTank = "with-pilot-deck-and-fuel-tank".equals(variant);
            boolean includeDeckTank = "with-pilot-deck-and-tank".equals(variant) || deckFuelTank;
            boolean seatHullVariant = bareHull || wheelOnlyHull || noReverseHull || heaveOnlyHull;
            // A LARGE hull resting on its pad: with-pilot-seat standing on a 15x15 floor of iron that
            // fills the whole pad, the widest pad the assembler accepts (TileRocketAssemblingMachine's
            // MAX_SIZE). The floor is the hull's underside, so every one of its 256 blocks rests on a
            // pad block — the most contact a fixture can give the collider in one craft.
            boolean slabHull = "with-pilot-seat-on-slab".equals(variant);
            boolean includeEngines = !"invalid-no-engine".equals(variant) && !bareHull && !wheelOnlyHull;
            boolean includeFuelTanks = !"invalid-no-fuel-tank".equals(variant);
            boolean bipropellantCraft = "bipropellant".equals(variant)
                    || "bipropellant-no-propellant".equals(variant) || "bipropellant-no-oxidizer".equals(variant)
                    || "bipropellant-without-tanks".equals(variant);
            boolean includeBipropellant = !"bipropellant-no-propellant".equals(variant) && !"bipropellant-without-tanks".equals(variant);
            boolean includeOxidizer = !"bipropellant-no-oxidizer".equals(variant) && !"bipropellant-without-tanks".equals(variant);
            boolean includeSeat = !"invalid-no-seat".equals(variant)
                    && !"with-pilot-seat".equals(variant) // pilot seat replaces the generic seat
                    && !slabHull
                    && !"with-shield-emitter".equals(variant)
                    && !"with-jump-drive".equals(variant)
                    && !jumpMast
                    && !poweredJumpDrive
                    && !seatHullVariant;
            boolean includeGuidance = !"invalid-no-guidance".equals(variant)
                    && !"advanced-flight-computer-only".equals(variant)
                    && !"with-pilot-seat".equals(variant) // AFC is the ship's brain — no guidance
                    && !slabHull
                    && !"with-shield-emitter".equals(variant)
                    && !"with-jump-drive".equals(variant)
                    && !jumpMast
                    && !poweredJumpDrive
                    && !seatHullVariant;
            boolean includeCargo = "with-cargo".equals(variant);
            // with-fluid-cargo: same as simple but replaces 2 of the 6 BlockFuelTank
            // positions with BlockPressurizedFluidTank (registry "liquidTank") which
            // creates TileFluidTank — a TE exposing CapabilityFluidHandler. The
            // rocket's StorageChunk then populates `liquidTiles` with these TEs so
            // MissionGasCollection.onMissionComplete can fill them.
            // Production NOFUEL gate needs >=1 fuel tank; 4 remain.
            boolean includeFluidCargo = "with-fluid-cargo".equals(variant);
            // two paired variants
            // share the same nuclear motor stack (replacing the simple advRocketmotor
            // engines) and differ only in the core placement, so the resulting
            // stats.thrust delta isolates the IRocketNuclearCore cohesion check
            // (StorageChunk.recalculateStats line 222: core below must be
            // IRocketEngine or IRocketNuclearCore for its getMaxThrust() to
            // count toward thrustNuclearReactorLimit).
            //   with-nuclear-stack    — 2 nuclear cores placed directly above
            //                           the 2 nuclear motors -> both contribute,
            //                           stats.thrust > 0 (a positive 35 floor
            //                           per BlockNuclearRocketMotor.getThrust).
            //   with-nuclear-misplaced — 1 nuclear core placed center-column
            //                           where below = air -> does NOT contribute,
            //                           thrustNuclearReactorLimit = 0,
            //                           min(nozzle, 0) = 0, stats.thrust = 0.
            //   with-nuclear-stack-unfuelled — the stack with its cores left EMPTY of fuel; the other
            //                           two variants load one fresh fuel element into every core
            //                           they place, the way a player does, through the core's own slot.
            boolean nuclearUnfuelled = "with-nuclear-stack-unfuelled".equals(variant);
            boolean includeNuclearStack = "with-nuclear-stack".equals(variant) || nuclearUnfuelled;
            boolean includeNuclearMisplaced = "with-nuclear-misplaced".equals(variant);
            // additive variant
            // dropping a single BlockMiningDrill at (rocketX+1, rocketY+3, z)
            // where columns above stay air, so getMiningSpeed returns 0.02f
            // (sky-exposed branch). stats.setDrillingPower(sum) flips to > 0.
            boolean includeMiningDrill = "with-mining-drill".equals(variant);
            // additive variant: simple rocket + one advancedFlightComputer block at
            // (rocketX-1, rocketY+3, z) — a free cell mirroring the drill slot on the
            // far side of the guidance column. Its presence is the tier-2 gate: with
            // Valkyrien Skies installed the build becomes a VS ship; without VS it
            // rides along inertly and the normal rocket is built.
            // "advanced-flight-computer-only" — an AFC but NO guidance computer: the tier-2
            // build a player actually makes (the flight computer IS the ship's brain). With VS
            // it must assemble to a ship; without VS it must still fail NOGUIDANCE (fallback
            // rocket needs a real guidance computer).
            // "with-pilot-seat" — AFC + a PILOT SEAT (the tier-2 control block), NO guidance and
            // NO generic seat: the tier-2 ship a player builds to actually fly. The pilot seat is
            // linked to the AFC at assembly, so `vs seat-input` can drive the ship through the
            // seat->AFC path server-side (bisecting the seat pipeline from the client packet path).
            // "with-pilot-deck" — like with-pilot-seat, but the seat sits on a real 5x5 walkable DECK
            // (a bare rocket seat sits over air, so a dismounted pilot has nowhere to stand — not
            // representative of a ship with a deck). Used by the crew/dismount e2e.
            // "with-roofed-deck" - with-pilot-deck plus a 5x5 solid ROOF four blocks above the deck,
            // making the cockpit an ENCLOSED cavity (deck below + roof above in the ship frame).
            // The open-topped deck variant cannot exercise interior-boarding semantics - its
            // cockpit is open air over a deck, exactly what the enclosure term exists to exclude.
            // The structure tower is raised so the assembly scan (bounded by tower height)
            // reaches the roof. Used by the enclosed-interior crew e2e.
            // "with-jump-drive" - with-pilot-DECK plus the hyperjump stack (navigation computer,
            // field generator, capacitor, heat sinks, hull emitter): the craft a player builds to
            // cross a system rather than to reach orbit. Placed only, never linked - the assembling
            // machine welds a ship's machines to its flight computer, and a fixture that did that
            // itself would hide the failure a jump-capable-ship test is looking for.
            boolean includeRoofedDeck = "with-roofed-deck".equals(variant);
            boolean includeJumpDrive = "with-jump-drive".equals(variant) || jumpMast || poweredJumpDrive;
            boolean includePilotDeck = "with-pilot-deck".equals(variant) || includeRoofedDeck
                    || includeJumpDrive || includeHold || includeDeckTank;
            // with-shield-emitter — a with-pilot-seat ship (AFC + pilot seat, so it becomes a VS ship)
            // plus one affs:field_generator emitter block welded into the hull. The emitter rides the
            // ship into subspace, so its field frame resolves to the ship (§4.3); the ship-frame e2e
            // reads its world centre to confirm the shell tracks the flying hull.
            boolean includeShieldEmitter = "with-shield-emitter".equals(variant);
            // with-jump-drive — a with-pilot-DECK ship carrying the whole hyperjump stack: a
            // navigation computer, a field generator (no coils, so the drive asks for the smallest
            // burst there is), the capacitor that opens the window, the heat sinks that refill it and
            // one hull emitter to wrap the craft. Nothing is linked here: welding a ship's machines
            // to its flight computer is the assembling machine's job, and a fixture that pre-linked
            // them would hide the very failure a jump-capable-ship test exists to catch.
            boolean includePilotSeat = "with-pilot-seat".equals(variant) || seatHullVariant || slabHull
                    || includePilotDeck
                    || includeShieldEmitter || includeJumpDrive;
            boolean includeNavComputer = "with-nav-computer".equals(variant);
            boolean includeAdvancedFlightComputer = "with-advanced-flight-computer".equals(variant)
                    || "advanced-flight-computer-only".equals(variant)
                    || includePilotSeat || includeNavComputer;
            boolean replaceEnginesWithNuclear = includeNuclearStack || includeNuclearMisplaced;

            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }

            net.minecraft.block.Block launchpad =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "launchpad"));
            net.minecraft.block.Block structureTower =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "structureTower"));
            net.minecraft.block.Block rocketBuilder =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "rocketBuilder"));
            net.minecraft.block.Block advEngine =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "advRocketmotor"));
            net.minecraft.block.Block fuelTank =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "fuelTank"));
            net.minecraft.block.Block bipropellantMotor = bipropellantCraft
                    ? ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "advbipropellantRocketmotor")) : null;
            net.minecraft.block.Block bipropellantTank = bipropellantCraft
                    ? ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "bipropellantfueltank")) : null;
            net.minecraft.block.Block oxidizerTank = bipropellantCraft
                    ? ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "oxidizerfueltank")) : null;
            if (bipropellantCraft && (bipropellantMotor == null || bipropellantTank == null || oxidizerTank == null))
                throw new IllegalStateException("Bipropellant fixture blocks are not registered");
            net.minecraft.block.Block guidanceComputer =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "guidanceComputer"));
            net.minecraft.block.Block seat =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "seat"));
            net.minecraft.block.Block pilotSeat =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "pilotSeat"));
            // libVulpes' creative power plug: a real tile entity that pushes energy into every
            // adjacent energy-accepting tile every tick. `advStructureMachine` used to stand here
            // and is NOT a power source — it is a plain decorative block with no tile entity and no
            // energy capability, so a fixture built with it came up with an assembler on zero RF.
            net.minecraft.block.Block creativePlug =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "creativePowerBattery"));
            net.minecraft.block.Block liquidTank =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "liquidTank"));
            net.minecraft.block.Block nuclearMotor =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "nuclearrocketmotor"));
            net.minecraft.block.Block nuclearCore =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "nuclearcore"));
            net.minecraft.block.Block nuclearFuelTank =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "nuclearfueltank"));
            net.minecraft.block.Block miningDrill =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "drill"));
            net.minecraft.block.Block advancedFlightComputer =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "advancedFlightComputer"));
            net.minecraft.block.Block shieldEmitter =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("affs", "field_generator"));
            net.minecraft.block.Block navComputer =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "navigationComputer"));
            net.minecraft.block.Block hyperdriveGenerator =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "hyperdriveGenerator"));
            net.minecraft.block.Block jumpCapacitor =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "jumpCapacitor"));
            net.minecraft.block.Block jumpHeatSink =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "jumpHeatSink"));
            net.minecraft.block.Block jumpFieldEmitter =
                    ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "jumpFieldEmitter"));

            if (launchpad == null || rocketBuilder == null || advEngine == null
                    || fuelTank == null || guidanceComputer == null || seat == null) {
                ProbeShared.send(sender, "{\"error\":\"missing Stellurgy block(s) in registry\"}");
                return;
            }
            if ((includeFluidCargo || includeDeckTank) && liquidTank == null) {
                ProbeShared.send(sender, "{\"error\":\"missing liquidTank block (stellurgy:liquidTank)\"}");
                return;
            }
            if (replaceEnginesWithNuclear && (nuclearMotor == null || nuclearCore == null
                    || nuclearFuelTank == null)) {
                ProbeShared.send(sender, "{\"error\":\"missing nuclear block(s) (stellurgy:nuclearrocketmotor / nuclearcore / nuclearfueltank)\"}");
                return;
            }
            if (includeMiningDrill && miningDrill == null) {
                ProbeShared.send(sender, "{\"error\":\"missing drill block (stellurgy:drill)\"}");
                return;
            }
            if (includeAdvancedFlightComputer && advancedFlightComputer == null) {
                ProbeShared.send(sender, "{\"error\":\"missing advancedFlightComputer block (stellurgy:advancedFlightComputer)\"}");
                return;
            }
            if (includePilotSeat && pilotSeat == null) {
                ProbeShared.send(sender, "{\"error\":\"missing pilotSeat block (stellurgy:pilotSeat)\"}");
                return;
            }
            if (includeShieldEmitter && shieldEmitter == null) {
                ProbeShared.send(sender, "{\"error\":\"missing shield emitter block (affs:field_generator)\"}");
                return;
            }
            if (includeJumpDrive && (navComputer == null || hyperdriveGenerator == null
                    || jumpCapacitor == null || jumpHeatSink == null || jumpFieldEmitter == null)) {
                ProbeShared.send(sender, "{\"error\":\"missing hyperdrive block(s) (stellurgy:navigationComputer / hyperdriveGenerator / jumpCapacitor / jumpHeatSink / jumpFieldEmitter)\"}");
                return;
            }

            // The loop below lays padSize + 1 cells a side: 6x6, or 16x16 for the slab hull.
            int padSize = slabHull ? 15 : 5;
            // Launchpad.
            for (int dx = 0; dx <= padSize; dx++) {
                for (int dz = 0; dz <= padSize; dz++) {
                    world.setBlockState(new BlockPos(baseX + dx, baseY, baseZ + dz),
                            launchpad.getDefaultState());
                }
            }
            // Structure tower. The assembly scan tops out at the tower's height, so the roofed
            // variant raises it far enough to take the roof (rocketY+8 = baseY+9) into the ship, and
            // the jump-drive variant gets one spare course above its highest machine (rocketY+5) so
            // the top of the drive bay is not sitting exactly on the scan ceiling.
            // The mast variant's tower clears the mast's top (rocketY+11 = baseY+12) by the same
            // spare course.
            // The powered jump craft's plug stands on the capacitor (rocketY+6), so its tower rises
            // one course more for the same spare course above it.
            // The slab hull's craft stands one course higher, on its floor, so its tower rises one more.
            int towerTop = includeRoofedDeck ? 9 : (jumpMast ? 13 : (poweredJumpDrive ? 8
                    : (includeJumpDrive || slabHull ? 7 : 6)));
            if (structureTower != null) {
                for (int dy = 0; dy <= towerTop; dy++) {
                    world.setBlockState(new BlockPos(baseX - 1, baseY + dy, baseZ + padSize / 2),
                            structureTower.getDefaultState());
                }
            }
            // Rocket builder MUST face NORTH for the launchpad to be detected
            // (TileRocketAssemblingMachine.getRocketPadBounds scans the area
            // OPPOSITE the builder's facing — north-facing builder finds the
            // south pad). Replicates BuildRocketTest's explicit FACING=NORTH.
            BlockPos builderPos = new BlockPos(baseX + padSize / 2, baseY + 1, baseZ - 1);
            net.minecraft.block.state.IBlockState builderState = rocketBuilder.getDefaultState();
            try {
                builderState = builderState.withProperty(
                        dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                        net.minecraft.util.EnumFacing.NORTH);
            } catch (IllegalArgumentException ignored) {
                // Property absent on this block variant — fall back to default state.
            }
            world.setBlockState(builderPos, builderState);
            // Creative energy source above the builder — it feeds the assembler from the side it
            // touches, so a fixture-built assembler is actually powered.
            if (creativePlug != null) {
                world.setBlockState(builderPos.up(), creativePlug.getDefaultState());
            }

            // Rocket structure (centered around baseX+3, y+1, baseZ+3); on the slab hull, centred on the
            // broad floor and standing on it.
            int rocketX = baseX + 3, rocketY = baseY + 1, rocketZ = baseZ + 3;
            if (slabHull) {
                // From the second row and column of the pad: the first stays bare, so the floor does not
                // stand flush against the structure tower (west of the pad) or the assembler (north of it).
                for (int dx = 1; dx <= padSize; dx++) {
                    for (int dz = 1; dz <= padSize; dz++) {
                        world.setBlockState(new BlockPos(baseX + dx, baseY + 1, baseZ + dz),
                                net.minecraft.init.Blocks.IRON_BLOCK.getDefaultState());
                    }
                }
                rocketX = baseX + 7;
                rocketY = baseY + 2;
                rocketZ = baseZ + 7;
            }
            net.minecraft.block.Block engineBlock = replaceEnginesWithNuclear ? nuclearMotor
                    : bipropellantCraft ? bipropellantMotor : advEngine;
            if (includeEngines) {
                world.setBlockState(new BlockPos(rocketX - 1, rocketY, rocketZ), engineBlock.getDefaultState());
                world.setBlockState(new BlockPos(rocketX + 1, rocketY, rocketZ), engineBlock.getDefaultState());
            }
            // For nuclear variants we route ALL fuel-tank slots through
            // BlockNuclearFuelTank so the COMBINEDTHRUST scan gate doesn't
            // fire (presence of monopropellant capacity alongside nuclear
            // engines triggers scanRocket's "combined fuel" rejection at
            // TileRocketAssemblingMachine line 451-454). Core placements
            // below override two of the y+1 slots back to nuclearCore for
            // the stack variant.
            net.minecraft.block.Block fuelTankBlock = replaceEnginesWithNuclear ? nuclearFuelTank : fuelTank;
            // Where the fuel tanks stand, in world coordinates, as laid; a later variant step may replace
            // one (with-fluid-cargo, the nuclear cores), so a caller asks the block what it is.
            java.util.List<BlockPos> fuelTanksLaid = new java.util.ArrayList<>();
            if (includeFuelTanks) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = 1; dy <= 2; dy++) {
                        BlockPos at = new BlockPos(rocketX + dx, rocketY + dy, rocketZ);
                        if (bipropellantCraft && ((dy == 1 && !includeBipropellant) || (dy == 2 && !includeOxidizer)))
                            continue;
                        world.setBlockState(at,
                                (bipropellantCraft ? (dy == 1 ? bipropellantTank : oxidizerTank) : fuelTankBlock).getDefaultState());
                        fuelTanksLaid.add(at);
                    }
                }
            }
            if (includeNuclearStack) {
                // Place nuclear cores DIRECTLY above each nuclear motor —
                // below = IRocketEngine -> cohesion check at
                // StorageChunk:222 passes, reactorLimit > 0.
                world.setBlockState(new BlockPos(rocketX - 1, rocketY + 1, rocketZ),
                        nuclearCore.getDefaultState());
                world.setBlockState(new BlockPos(rocketX + 1, rocketY + 1, rocketZ),
                        nuclearCore.getDefaultState());
                if (!nuclearUnfuelled) {
                    probe.arrange.loadFuelElement(world, new BlockPos(rocketX - 1, rocketY + 1, rocketZ));
                    probe.arrange.loadFuelElement(world, new BlockPos(rocketX + 1, rocketY + 1, rocketZ));
                }
            }
            if (includeNuclearMisplaced) {
                // Place a single nuclear core at the CENTER column (rocketX, …)
                // where below = (rocketX, rocketY, rocketZ) which the simple
                // layout leaves AIR (engines occupy ±1 only). Cohesion check
                // fails -> reactorLimit stays 0 -> final thrust = 0.
                world.setBlockState(new BlockPos(rocketX, rocketY + 1, rocketZ),
                        nuclearCore.getDefaultState());
                probe.arrange.loadFuelElement(world, new BlockPos(rocketX, rocketY + 1, rocketZ));
            }
            if (includeMiningDrill) {
                // Drop a single BlockMiningDrill at (rocketX+1, rocketY+3, z).
                // The simple layout leaves that cell air (guidance is at the
                // center column only); columns above stay air, so
                // BlockMiningDrill.getMiningSpeed sees sky-exposure and
                // returns 0.02f. stats.drillingPower flips from 0 -> 0.02.
                world.setBlockState(new BlockPos(rocketX + 1, rocketY + 3, rocketZ),
                        miningDrill.getDefaultState());
            }
            // Where the flight computer stands in the WORLD, for a caller that lays more blocks beside the
            // build and must find them aboard: assembly moves the build as one rigid body, so a laid block's
            // offset from this is its offset from the computer's address aboard.
            String flightComputerAt = "null";
            if (includeAdvancedFlightComputer) {
                // Free cell on the far side of the guidance column (rocketX-1,
                // rocketY+3). Above it stays air (seat is the centre column only),
                // so the seat's "passable above" scan check is unaffected. For the deck variant
                // rocketY+3 becomes the walkable deck, so put the AFC one up, beside the seat.
                int afcY = includePilotDeck ? rocketY + 4 : rocketY + 3;
                world.setBlockState(new BlockPos(rocketX - 1, afcY, rocketZ),
                        advancedFlightComputer.getDefaultState());
                flightComputerAt = "[" + (rocketX - 1) + "," + afcY + "," + rocketZ + "]";
                if (includeNavComputer) {
                    // Face-adjacent to the flight computer (one cell along Z), so the assembly
                    // flood-fill welds it into the same ship and the build scan sees both. Inside the
                    // tower-bounded scan box, and it displaces no structural block.
                    if (navComputer != null) {
                        world.setBlockState(new BlockPos(rocketX - 1, afcY, rocketZ + 1),
                                navComputer.getDefaultState());
                    }
                }
            }
            if (includeShieldEmitter) {
                // One emitter welded onto the hull, above the +1 fuel-tank column so it is face-adjacent
                // to a fuel tank and the assembly flood-fill welds it into the ship (and within the
                // tower-bounded scan). It rides the ship into subspace and resolves the ship frame.
                world.setBlockState(new BlockPos(rocketX + 1, rocketY + 3, rocketZ),
                        shieldEmitter.getDefaultState());
            }
            String jumpBayFromComputer = "null";
            if (includeJumpDrive) {
                // The hyperjump bay, standing on the pilot DECK (rocketY+3, placed further down).
                // Everything here sits either directly on that deck or on a block that does, because
                // the craft becomes a ship by a flood fill out of the flight computer: a machine
                // reachable only diagonally is cut off the pad and then silently dropped from the
                // ship. The deck is one connected slab, so a block resting on it is aboard by
                // construction. Nothing rises above rocketY+5 and nothing leaves the pad footprint
                // (dx, dz in [-3, +2] around the craft centre).
                //
                // The bay is laid out around ONE place to stand — (rocketX, rocketY+4, rocketZ+1),
                // the deck cell immediately south of the pilot seat. From there the seat is one
                // block north and the navigation console one block south, both face-on with nothing
                // between: the two blocks a pilot has to reach by hand are the two that are within
                // arm's reach of the same square. The drive machinery is kept on the +X side so it
                // neither blocks that sightline nor stands where the pilot walks.
                //
                // The generator carries NO coils on purpose: drive power is the generator's own
                // base, which is the smallest burst any drive asks for, and the capacitor's own
                // base capacity is exactly that burst — so the bank needs no cells to open a window.
                // Four heat sinks put the charge rate at base + 4 sinks at the current tuning, which
                // refills that burst from empty in a cooldown a test can wait out in a couple of
                // seconds.
                BlockPos bayNav = new BlockPos(rocketX, rocketY + 4, rocketZ + 2);
                BlockPos bayGenerator = new BlockPos(rocketX + 2, rocketY + 4, rocketZ);
                BlockPos bayCapacitor = new BlockPos(rocketX + 2, rocketY + 5, rocketZ);
                BlockPos bayEmitter = new BlockPos(rocketX - 1, rocketY + 5, rocketZ);
                world.setBlockState(bayNav, navComputer.getDefaultState());
                world.setBlockState(bayGenerator, hyperdriveGenerator.getDefaultState());
                // Directly ON the generator: a bank is only this drive's bank while it touches the
                // generator's footprint, which is where the drive goes looking for one.
                world.setBlockState(bayCapacitor, jumpCapacitor.getDefaultState());
                // Sinks are counted by the capacitor's own walk outward through sink/cell blocks, so
                // three hang straight off the bank and the fourth off a sink.
                world.setBlockState(new BlockPos(rocketX + 1, rocketY + 5, rocketZ),
                        jumpHeatSink.getDefaultState());
                world.setBlockState(new BlockPos(rocketX + 2, rocketY + 5, rocketZ - 1),
                        jumpHeatSink.getDefaultState());
                world.setBlockState(new BlockPos(rocketX + 2, rocketY + 5, rocketZ + 1),
                        jumpHeatSink.getDefaultState());
                world.setBlockState(new BlockPos(rocketX + 2, rocketY + 4, rocketZ - 1),
                        jumpHeatSink.getDefaultState());
                // One hull emitter is enough for a craft this size, and it is not optional: the
                // generator holds up only a small cube around itself, which misses the engine row at
                // the foot of the hull, while one emitter's envelope wraps the whole hull box — so
                // the jump gate returns a clean verdict instead of the undersized-window advisory.
                // It stands on the flight computer, out of the walkway.
                world.setBlockState(bayEmitter, jumpFieldEmitter.getDefaultState());
                if (poweredJumpDrive) {
                    // On the capacitor, its only free face inside the footprint: the plug pushes into
                    // every adjacent energy acceptor each tick, and the bank is one. This variant is the
                    // one fixture an e2e may lay, as a NAMED EXCEPTION until a craftable reactor or
                    // generator can charge a drive (E2EModeGate.CREATIVE_PLUG_FIXTURE, with its trigger).
                    if (creativePlug == null) {
                        ProbeShared.send(sender, "{\"error\":\"missing libvulpes:creativePowerBattery\"}");
                        return;
                    }
                    world.setBlockState(bayCapacitor.up(), creativePlug.getDefaultState());
                }
                // Where each machine stands, as an offset from the flight computer: assembly moves
                // the craft as one rigid body, so the offset names the same machine aboard the ship,
                // and a scenario that has to reach one of them reads it here instead of re-deriving
                // this layout.
                BlockPos computer = new BlockPos(rocketX - 1, rocketY + 4, rocketZ);
                String mast = "";
                if (jumpMast) {
                    // Resting on the deck's corner, so the assembly's flood fill takes it. Its top is
                    // 7 above the generator: past the generator's own window, and within the 6 an
                    // emitter on the flight computer reaches (DriveTuning's two window radii, 5 and 6
                    // on 2026-10-05) — scenarios measure both, so a retune shows up as a failed
                    // precondition, not as a silent pass.
                    BlockPos top = null;
                    for (int dy = 4; dy <= 11; dy++) {
                        top = new BlockPos(rocketX - 2, rocketY + dy, rocketZ - 2);
                        world.setBlockState(top, net.minecraft.init.Blocks.IRON_BLOCK.getDefaultState());
                    }
                    mast = ",\"mastTop\":" + ProbeShared.offsetJson(top, computer);
                }
                jumpBayFromComputer = "{\"navigationComputer\":" + ProbeShared.offsetJson(bayNav, computer)
                        + ",\"generator\":" + ProbeShared.offsetJson(bayGenerator, computer)
                        + ",\"capacitor\":" + ProbeShared.offsetJson(bayCapacitor, computer)
                        + ",\"emitter\":" + ProbeShared.offsetJson(bayEmitter, computer) + mast + "}";
            }
            if (includeFluidCargo) {
                // Swap 2 of the 6 fuel-tank slots for liquidTank (TileFluidTank).
                // Pos: dx=±1, dy=2 — outer columns, upper row.
                world.setBlockState(new BlockPos(rocketX - 1, rocketY + 2, rocketZ),
                        liquidTank.getDefaultState());
                world.setBlockState(new BlockPos(rocketX + 1, rocketY + 2, rocketZ),
                        liquidTank.getDefaultState());
            }
            if (includeGuidance) {
                world.setBlockState(new BlockPos(rocketX, rocketY + 3, rocketZ), guidanceComputer.getDefaultState());
            }
            if (includeSeat) {
                world.setBlockState(new BlockPos(rocketX, rocketY + 4, rocketZ), seat.getDefaultState());
            }
            if (includePilotSeat) {
                // Pilot seat in the centre column (where the generic seat would go). Linked to the
                // AFC at assembly; drives the ship via the seat->AFC path.
                world.setBlockState(new BlockPos(rocketX, rocketY + 4, rocketZ), pilotSeat.getDefaultState());
            }
            if (includePilotDeck) {
                // A 5x5 solid walkable DECK directly beneath the seat (rocketY+3), so a dismounted pilot
                // stands ON the deck (a bare rocket seat sits over air). Any solid full block the
                // ship-frame sweep can rest on; the seat's centre column stays clear above it.
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        world.setBlockState(new BlockPos(rocketX + dx, rocketY + 3, rocketZ + dz),
                                net.minecraft.init.Blocks.IRON_BLOCK.getDefaultState());
                    }
                }
            }
            if (includeRoofedDeck) {
                // A 5x5 solid ROOF over the deck, high enough that the seat's "passable above"
                // scan cell (rocketY+5) stays clear and a body displaced a block off the deck
                // still fits under it: the cockpit becomes an ENCLOSED cavity - deck below AND
                // ship blocks overhead in the ship frame - rather than open air over a deck.
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        world.setBlockState(new BlockPos(rocketX + dx, rocketY + 8, rocketZ + dz),
                                net.minecraft.init.Blocks.IRON_BLOCK.getDefaultState());
                    }
                }
                // One corner pillar connecting deck to roof: the physics mod assembles the ship
                // by flood-filling blocks CONNECTED to the anchor, so a floating roof slab would
                // be left behind on the pad. A single corner column keeps the cavity itself open
                // (the seat sits at the centre, 2+ blocks away) while making the roof part of
                // the craft.
                for (int dy = 4; dy <= 7; dy++) {
                    world.setBlockState(new BlockPos(rocketX - 2, rocketY + dy, rocketZ - 2),
                            net.minecraft.init.Blocks.IRON_BLOCK.getDefaultState());
                }
            }
            BlockPos wheel = null;
            if (includeAdvancedFlightComputer && wheelOnlyHull) {
                wheel = probe.arrange.placeReactionWheel(world, rocketX, rocketY, rocketZ);
            } else if (includeAdvancedFlightComputer && !bareHull) {
                // The roofed craft's roof lifts its centre of mass well above the pushers, and its
                // scenario turns it end over end about X, which it can only do if its SURGE pushers
                // hold its weight when it stands on its nose — so they take the upper layer there.
                wheel = probe.arrange.placeTier2Actuators(world, rocketX, rocketY, rocketZ, includePilotDeck, includeRoofedDeck);
                if (noReverseHull) {
                    // The seat craft's Z pushers on the +Z side stand nozzle-out along +Z, and a motor
                    // thrusts AGAINST its nozzle (ChemicalMotor), so they push the hull toward -Z —
                    // backward for the helm, whose forward is +Z (ControlFrame.HELM, identity basis).
                    // Take the +Z-side pushers away; the -Z-side ones thrust toward +Z and stay as
                    // the hull's only surge.
                    for (int dx = -1; dx <= 1; dx += 2) {
                        for (int dy = 1; dy <= 2; dy++) {
                            world.setBlockToAir(new BlockPos(rocketX + dx, rocketY + dy, rocketZ + 1));
                        }
                    }
                }
                if (heaveOnlyHull) {
                    // Every horizontal pusher of the seat craft: the X pushers against the column's ends
                    // and the Z pushers against its sides. The down-pushers under the X pushers stay,
                    // welded to the main engines beside them.
                    for (int sx = -1; sx <= 1; sx += 2) {
                        for (int dy = 1; dy <= 2; dy++) {
                            world.setBlockToAir(new BlockPos(rocketX + 2 * sx, rocketY + dy, rocketZ));
                            world.setBlockToAir(new BlockPos(rocketX + sx, rocketY + dy, rocketZ - 1));
                            world.setBlockToAir(new BlockPos(rocketX + sx, rocketY + dy, rocketZ + 1));
                        }
                    }
                    // Lifters at the four corners beside the main engines, welded to them, beside no tank:
                    // nozzle down, push up. With every lift at the column's centre line alone, nothing
                    // holds the hull's pitch while it lifts, so its lift is no sustained authority at all
                    // (measured on this fixture without them: heave 0 sustained, 4.9 MN burst); a pair
                    // either side of that line holds pitch by throttle, and the pairs either side in X
                    // hold roll — the turn a lean along the helm's sway axis is.
                    for (int sx = -1; sx <= 1; sx += 2) {
                        for (int sz = -1; sz <= 1; sz += 2) {
                            probe.arrange.placeMotor(world, dev.stannismod.stellurgy.api.StellurgyBlocks.blockAdvEngine,
                                    new BlockPos(rocketX + sx, rocketY, rocketZ + sz),
                                    net.minecraft.util.EnumFacing.DOWN);
                        }
                    }
                    // A second wheel mirroring the first across the column, against the upper centre
                    // tank's -Z face. A clean roll must turn the hull about roll alone, which takes a yaw
                    // share wherever the mass is lopsided between up-and-forward and up-and-aft; with
                    // the one wheel forward it was (measured on this fixture: roll 0 sustained, the
                    // wheel's burst alone), and nothing aboard pushes about yaw for long.
                    world.setBlockState(new BlockPos(rocketX, rocketY + 2, rocketZ - 1),
                            dev.stannismod.stellurgy.api.StellurgyBlocks.blockReactionWheel.getDefaultState());
                    // And an iron block mirroring the flight computer across the column, for pitch: the
                    // computer alone on the -X side, up high, couples pitch to yaw the same way (measured:
                    // pitch 0 sustained, and a craft that drifted along Z for want of it). Both weigh as
                    // iron in the hull's mass table.
                    world.setBlockState(new BlockPos(rocketX + 1, rocketY + 3, rocketZ),
                            net.minecraft.init.Blocks.IRON_BLOCK.getDefaultState());
                }
            }
            String holdFromComputer = "null";
            if (includeHold) {
                // On the deck, beside the pilot seat on the side opposite the flight computer: welded to
                // the deck below it, clear of every motor (they all hang under the deck), and off the
                // seat's own column, so the seat's "passable above" cell is untouched.
                BlockPos hold = new BlockPos(rocketX + 1, rocketY + 4, rocketZ);
                BlockPos computer = new BlockPos(rocketX - 1, rocketY + 4, rocketZ);
                world.setBlockState(hold, net.minecraft.init.Blocks.CHEST.getDefaultState());
                holdFromComputer = "[" + (hold.getX() - computer.getX()) + ","
                        + (hold.getY() - computer.getY()) + "," + (hold.getZ() - computer.getZ()) + "]";
            }
            String tankFromComputer = "null";
            if (includeDeckTank) {
                // The hold's cell, for the hold's reasons: on the deck, welded to it, clear of the motors
                // and of the seat's column.
                BlockPos tank = new BlockPos(rocketX + 1, rocketY + 4, rocketZ);
                BlockPos computer = new BlockPos(rocketX - 1, rocketY + 4, rocketZ);
                world.setBlockState(tank, (deckFuelTank ? fuelTank : liquidTank).getDefaultState());
                tankFromComputer = ProbeShared.offsetJson(tank, computer);
            }
            // Where the pilot seat stands relative to the flight computer, for every craft that has
            // both: assembly moves them as one rigid body, so the offset names the seat aboard.
            String seatFromComputer = "null";
            if (includePilotSeat && includeAdvancedFlightComputer) {
                BlockPos seatAt = new BlockPos(rocketX, rocketY + 4, rocketZ);
                BlockPos computer = new BlockPos(rocketX - 1, includePilotDeck ? rocketY + 4 : rocketY + 3,
                        rocketZ);
                seatFromComputer = ProbeShared.offsetJson(seatAt, computer);
            }
            // Where the cargo chest stands, so a scenario can load it and read it back by address.
            String cargoPos = "null";
            if (includeCargo) {
                // Vanilla chest above the seat — gives the rocket an IInventory
                // tile in its storage chunk for rocket-loader / unloader
                // transfer tests. The block above the seat goes from "passable
                // air" to "solid chest" -> scanRocket's "passable above" check
                // for seat detection fails, so the cargo variant reports
                // seatCount=0 in addition to engineCount=2.
                world.setBlockState(new BlockPos(rocketX, rocketY + 5, rocketZ),
                        net.minecraft.init.Blocks.CHEST.getDefaultState());
                cargoPos = "[" + rocketX + "," + (rocketY + 5) + "," + rocketZ + "]";
            }

            ProbeShared.send(sender, "{\"ok\":true,\"variant\":\"" + variant + "\",\"builderPos\":[" + builderPos.getX() + ","
                    + builderPos.getY() + "," + builderPos.getZ() + "]"
                    + ",\"cargoPos\":" + cargoPos
                    + ",\"holdFromFlightComputer\":" + holdFromComputer
                    + ",\"tankFromFlightComputer\":" + tankFromComputer
                    + ",\"fuelTanks\":" + ProbeShared.blockPosArrayJson(fuelTanksLaid)
                    + ",\"flightComputer\":" + flightComputerAt
                    + ",\"pilotSeatFromFlightComputer\":" + seatFromComputer
                    + ",\"jumpBayFromFlightComputer\":" + jumpBayFromComputer
                    + ",\"wheelPos\":" + (wheel == null ? "null"
                            : "[" + wheel.getX() + "," + wheel.getY() + "," + wheel.getZ() + "]")
                    + ",\"cores\":" + probe.arrange.corePower(world, rocketX, rocketY + 1, rocketZ) + "}");
            return;
        }
        if (args.length >= 5 && "machine".equalsIgnoreCase(args[0])
                && "cutting".equalsIgnoreCase(args[1])) {
            handleFixtureCuttingMachine(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 5 && "uv-rocket".equalsIgnoreCase(args[0])) {
            handleFixtureUvRocket(server, sender,
                    ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[2], 0),
                    ProbeShared.parseIntOr(args[3], 64),
                    ProbeShared.parseIntOr(args[4], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "blackhole-gen".equalsIgnoreCase(args[1])) {
            handleFixtureBlackHoleGenerator(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "beacon".equalsIgnoreCase(args[1])) {
            handleFixtureBeacon(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "observatory".equalsIgnoreCase(args[1])) {
            handleFixtureObservatory(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "railgun".equalsIgnoreCase(args[1])) {
            handleFixtureRailgun(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "gravity-controller".equalsIgnoreCase(args[1])) {
            handleFixtureGravityController(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "planet-analyser".equalsIgnoreCase(args[1])) {
            handleFixturePlanetAnalyser(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "space-elevator".equalsIgnoreCase(args[1])) {
            handleFixtureSpaceElevator(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "microwave-receiver".equalsIgnoreCase(args[1])) {
            handleFixtureMicrowaveReceiver(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "solar-array".equalsIgnoreCase(args[1])) {
            handleFixtureSolarArray(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "biome-scanner".equalsIgnoreCase(args[1])) {
            handleFixtureGenericFromStructure(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 64), ProbeShared.parseIntOr(args[5], 0),
                    "stellurgy", "biomeScanner",
                    "dev.stannismod.stellurgy.tile.multiblock.TileBiomeScanner", "structure", null, false);
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "terraformer".equalsIgnoreCase(args[1])) {
            handleFixtureGenericFromStructure(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0),
                    "stellurgy", "terraformer",
                    "dev.stannismod.stellurgy.tile.multiblock.TileAtmosphereTerraformer",
                    "structure", null, false);
            return;
        }
        if (args.length >= 6 && "multiblock".equalsIgnoreCase(args[0])
                && "orbital-laser-drill".equalsIgnoreCase(args[1])) {
            handleFixtureGenericFromStructure(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0),
                    "stellurgy", "spaceLaser",
                    "dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill",
                    "structure", null, false);
            return;
        }
        // PlatePress fixture. Different shape from the multiblock
        // industrial machines: a 3-block vertical stack (obsidian / ingredient
        // / press) with no hatches, no RF, redstone-triggered. The ingredient
        // block is resolved at fixture-build time from
        // RecipesMachine.getInstance().getRecipes(BlockSmallPlatePress.class)
        // — first recipe, first ingredient alternative.
        if (args.length >= 6 && "machine".equalsIgnoreCase(args[0])
                && "plate-press".equalsIgnoreCase(args[1])) {
            handleFixturePlatePress(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0));
            return;
        }
        if (args.length >= 8 && "machine".equalsIgnoreCase(args[0])
                && "fluid-stock".equalsIgnoreCase(args[1])) {
            int dim = Integer.parseInt(args[2]);
            BlockPos at = new BlockPos(Integer.parseInt(args[3]), Integer.parseInt(args[4]), Integer.parseInt(args[5]));
            net.minecraftforge.fluids.Fluid fluid = net.minecraftforge.fluids.FluidRegistry.getFluid(args[6]);
            int amount = Integer.parseInt(args[7]);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null || fluid == null || amount <= 0) {
                ProbeShared.send(sender, "{\"error\":\"invalid finite fluid stock\"}");
                return;
            }
            world.setBlockState(at, ForgeRegistries.BLOCKS.getValue(
                    new ResourceLocation("stellurgy", "liquidtank")).getDefaultState());
            net.minecraftforge.fluids.capability.IFluidHandler tank = ProbeShared.findFluidHandler(world.getTileEntity(at));
            if (tank == null || tank.fill(new net.minecraftforge.fluids.FluidStack(fluid, amount), false) != amount) {
                ProbeShared.send(sender, "{\"error\":\"stock does not fit the native tank\"}");
                return;
            }
            int filled = tank.fill(new net.minecraftforge.fluids.FluidStack(fluid, amount), true);
            world.getTileEntity(at).markDirty();
            ProbeShared.send(sender, "{\"ok\":true,\"fluid\":\"" + ProbeShared.escapeJson(fluid.getName())
                    + "\",\"amount\":" + filled + "}");
            return;
        }
        // multiblock industrial machines via generic structure
        // helper. Keys are kebab-case short names; lookup table resolves to
        // controller registry name + tile-class FQN. Adds optional
        // hatch overlays for wildcard-structure machines.
        if (args.length >= 6 && "machine".equalsIgnoreCase(args[0])
                && !"cutting".equalsIgnoreCase(args[1])) {
            boolean passivePower = "precision-assembler-passive".equalsIgnoreCase(args[1])
                    || "rolling-machine-passive".equalsIgnoreCase(args[1]);
            String machineKey = passivePower ? args[1].substring(0, args[1].length() - "-passive".length()) : args[1];
            String[] spec = probe.machine.lookupMultiblockMachineSpec(machineKey);
            if (spec == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown machine type\",\"name\":\""
                        + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            MachineVerbs.WildcardConfig wildcardConfig = probe.machine.lookupWildcardMachineOverrides(machineKey);
            handleFixtureGenericFromStructure(server, sender,
                    ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 64),
                    ProbeShared.parseIntOr(args[5], 0),
                    spec[0], spec[1], spec[2], "structure", wildcardConfig, passivePower);
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown fixture subcommand — try rocket <dim> <x> <y> <z> | machine cutting|rolling-machine|lathe|precision-assembler|electrolyser|chemical-reactor|crystallizer|arc-furnace|centrifuge|precision-laser-etcher <dim> <x> <y> <z> | multiblock blackhole-gen|beacon|observatory|railgun|gravity-controller|planet-analyser|space-elevator|microwave-receiver|solar-array|terraformer|orbital-laser-drill <dim> <x> <y> <z>\"}");
    }


    /**
     * Builds a complete beacon multiblock with controller at (cx, cy, cz)
     * NORTH-facing. Per {@code TileBeacon.structure} — a 5-layer 3×3 array
     * with the controller 'c' at structure[4][0][1] (offset x=1, y=4, z=0):
     * <pre>
     *   y=0: REDSTONE_BLOCK at centre, AIR around (tip)
     *   y=1..3: blockStructureBlock at centre, AIR around (pillar)
     *   y=4: controller in front-row centre, 3 structureBlocks in mid-row,
     *        1 structureBlock at z=2 centre (base)
     * </pre>
     *
     * <p>For NORTH-facing controller (frontZ=-1, frontX=0) the libVulpes
     * position formula simplifies to:</p>
     * <ul>
     *   <li>{@code globalX = cx - (x - 1)}</li>
     *   <li>{@code globalY = cy - y + 4}</li>
     *   <li>{@code globalZ = cz + z}</li>
     * </ul>
     *
     * <p>The structure requires every Blocks.AIR cell to be {@code isAirBlock}
     * at validation time, so the fixture pre-clears the full 5×3×3 footprint
     * to air before placing the non-air blocks.</p>
     */
    private void handleFixtureBeacon(MinecraftServer server, ICommandSender sender,
                                     int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "beacon"));
        net.minecraft.block.Block structure =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "structuremachine"));
        if (controller == null || structure == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\",\"controller\":" + (controller != null)
                    + ",\"structure\":" + (structure != null) + "}");
            return;
        }

        // Pre-clear the 5×3×3 footprint to air. Bounding box:
        //   x: cx-1 .. cx+1
        //   y: cy   .. cy+4
        //   z: cz   .. cz+2
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = 0; dy <= 4; dy++) {
                for (int dz = 0; dz <= 2; dz++) {
                    world.setBlockToAir(new BlockPos(cx + dx, cy + dy, cz + dz));
                }
            }
        }

        // Controller NORTH-facing.
        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default.
        }

        BlockPos controllerPos = new BlockPos(cx, cy, cz);
        net.minecraft.block.state.IBlockState structState = structure.getDefaultState();
        net.minecraft.block.state.IBlockState redstoneState = net.minecraft.init.Blocks.REDSTONE_BLOCK.getDefaultState();

        // Pillar tip — REDSTONE_BLOCK at (cx, cy+4, cz+1).
        world.setBlockState(new BlockPos(cx, cy + 4, cz + 1), redstoneState);
        // Pillar shaft — 3 blockStructureBlock at (cx, cy+1..3, cz+1).
        world.setBlockState(new BlockPos(cx, cy + 3, cz + 1), structState);
        world.setBlockState(new BlockPos(cx, cy + 2, cz + 1), structState);
        world.setBlockState(new BlockPos(cx, cy + 1, cz + 1), structState);
        // Controller (y=4 in structure, z=0).
        world.setBlockState(controllerPos, controllerState);
        // y=4 z=1 row — three blockStructureBlock at (cx+1, cy, cz+1),
        // (cx, cy, cz+1), (cx-1, cy, cz+1).
        world.setBlockState(new BlockPos(cx + 1, cy, cz + 1), structState);
        world.setBlockState(new BlockPos(cx, cy, cz + 1), structState);
        world.setBlockState(new BlockPos(cx - 1, cy, cz + 1), structState);
        // y=4 z=2 — single blockStructureBlock at (cx, cy, cz+2).
        world.setBlockState(new BlockPos(cx, cy, cz + 2), structState);

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{cx, cy, cz});
        info.put("tipPos", new int[]{cx, cy + 4, cz + 1});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a complete observatory multiblock with controller at (cx, cy, cz)
     * NORTH-facing. Per {@code TileObservatory.structure} — a 5×5×5 array
     * iterated [y][z][x] with controller 'c' at structure[3][0][2] (offset
     * x=2, y=3, z=0). For a NORTH-facing controller (frontZ=-1, frontX=0)
     * the libVulpes position formula simplifies to:
     * <pre>
     *   globalX = cx + 2 - x
     *   globalY = cy - y + 3
     *   globalZ = cz + z
     * </pre>
     *
     * <p>Layout (top &rarr; bottom):</p>
     * <ul>
     *   <li>y=0 (globalY = cy+3): 3×3 cap of {@code blockStructureBlock}
     *       at z=1..3, x=1..3, with a {@code Blocks.GLASS} lens cell at z=1, x=2.</li>
     *   <li>y=1 (globalY = cy+2): same 3×3 ring, lens cell at z=2, x=2.</li>
     *   <li>y=2 (globalY = cy+1): hollow chamber — {@code blockStructureBlock}
     *       perimeter at z=0/z=4 (x=1..3) and x=0/x=4 (z=1..3), AIR inside,
     *       lens cell at z=3, x=2.</li>
     *   <li>y=3 (globalY = cy, controller layer): controller at z=0, x=2;
     *       wildcards ({@code IRON_BLOCK}, accepted via Observatory's
     *       {@code getAllowableWildCardBlocks}) at the outer ring; 3×3
     *       {@code blockStructureBlock} grid at z=1..3, x=1..3.</li>
     *   <li>y=4 (globalY = cy-1, base): outer ring of {@code IRON_BLOCK}
     *       wildcards; {@code blockStructureTower} 3×3 at z=1..3, x=1..3;
     *       {@code libvulpes:motor} at z=2, x=2 (motors slot).</li>
     * </ul>
     *
     * <p>Every {@code Blocks.AIR} cell in y=2 must be air at validation time,
     * so the full 5×5×5 footprint is pre-cleared to air before placement.</p>
     */
    private void handleFixtureObservatory(MinecraftServer server, ICommandSender sender,
                                          int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "observatory"));
        net.minecraft.block.Block structureBlock =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "structuremachine"));
        net.minecraft.block.Block structureTower =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "structureTower"));
        net.minecraft.block.Block motor =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "motor"));

        if (controller == null || structureBlock == null
                || structureTower == null || motor == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\",\"controller\":"
                    + (controller != null) + ",\"structureBlock\":" + (structureBlock != null)
                    + ",\"structureTower\":" + (structureTower != null)
                    + ",\"motor\":" + (motor != null) + "}");
            return;
        }

        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default.
        }

        net.minecraft.block.state.IBlockState struct = structureBlock.getDefaultState();
        net.minecraft.block.state.IBlockState tower = structureTower.getDefaultState();
        net.minecraft.block.state.IBlockState motorState = motor.getDefaultState();
        net.minecraft.block.state.IBlockState iron = net.minecraft.init.Blocks.IRON_BLOCK.getDefaultState();
        net.minecraft.block.state.IBlockState glass = net.minecraft.init.Blocks.GLASS.getDefaultState();

        // Pre-clear the full 5×5×5 footprint to air.
        for (int gx = cx - 2; gx <= cx + 2; gx++) {
            for (int gy = cy - 1; gy <= cy + 3; gy++) {
                for (int gz = cz; gz <= cz + 4; gz++) {
                    world.setBlockToAir(new BlockPos(gx, gy, gz));
                }
            }
        }

        // y=0 cap, globalY = cy + 3. 3×3 of struct, lens at z=1 x=2.
        for (int z = 1; z <= 3; z++) {
            for (int x = 1; x <= 3; x++) {
                BlockPos p = new BlockPos(cx + 2 - x, cy + 3, cz + z);
                world.setBlockState(p, (z == 1 && x == 2) ? glass : struct);
            }
        }

        // y=1, globalY = cy + 2. 3×3 of struct, lens at z=2 x=2.
        for (int z = 1; z <= 3; z++) {
            for (int x = 1; x <= 3; x++) {
                BlockPos p = new BlockPos(cx + 2 - x, cy + 2, cz + z);
                world.setBlockState(p, (z == 2 && x == 2) ? glass : struct);
            }
        }

        // y=2, globalY = cy + 1. Hollow chamber + lens at z=3 x=2.
        for (int x = 1; x <= 3; x++) {
            world.setBlockState(new BlockPos(cx + 2 - x, cy + 1, cz), struct);
            world.setBlockState(new BlockPos(cx + 2 - x, cy + 1, cz + 4), struct);
        }
        for (int z = 1; z <= 3; z++) {
            world.setBlockState(new BlockPos(cx + 2, cy + 1, cz + z), struct);
            world.setBlockState(new BlockPos(cx + 2 - 4, cy + 1, cz + z), struct);
        }
        world.setBlockState(new BlockPos(cx, cy + 1, cz + 3), glass);  // central lens

        // y=3 controller layer, globalY = cy.
        BlockPos controllerPos = new BlockPos(cx, cy, cz);
        world.setBlockState(controllerPos, controllerState);
        world.setBlockState(new BlockPos(cx + 2 - 1, cy, cz), iron);
        world.setBlockState(new BlockPos(cx + 2 - 3, cy, cz), iron);
        for (int z = 1; z <= 3; z++) {
            world.setBlockState(new BlockPos(cx + 2, cy, cz + z), iron);
            world.setBlockState(new BlockPos(cx + 2 - 4, cy, cz + z), iron);
            for (int x = 1; x <= 3; x++) {
                world.setBlockState(new BlockPos(cx + 2 - x, cy, cz + z), struct);
            }
        }
        for (int x = 1; x <= 3; x++) {
            world.setBlockState(new BlockPos(cx + 2 - x, cy, cz + 4), iron);
        }

        // y=4 base, globalY = cy - 1.
        for (int x = 1; x <= 3; x++) {
            world.setBlockState(new BlockPos(cx + 2 - x, cy - 1, cz), iron);
            world.setBlockState(new BlockPos(cx + 2 - x, cy - 1, cz + 4), iron);
        }
        for (int z = 1; z <= 3; z++) {
            world.setBlockState(new BlockPos(cx + 2, cy - 1, cz + z), iron);
            world.setBlockState(new BlockPos(cx + 2 - 4, cy - 1, cz + z), iron);
            for (int x = 1; x <= 3; x++) {
                BlockPos p = new BlockPos(cx + 2 - x, cy - 1, cz + z);
                world.setBlockState(p, (z == 2 && x == 2) ? motorState : tower);
            }
        }

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{cx, cy, cz});
        info.put("lensCentre", new int[]{cx, cy + 1, cz + 3});
        info.put("motorPos", new int[]{cx, cy - 1, cz + 2});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a complete railgun multiblock with controller at (cx, cy, cz)
     * NORTH-facing. Per {@code TileRailgun.structure} — an 11×9×9 array
     * iterated [y][z][x] with controller 'c' at structure[10][1][4] (offset
     * x=4, y=10, z=1). For a NORTH-facing controller the position formula
     * simplifies to:
     * <pre>
     *   globalX = cx + 4 - x
     *   globalY = cy - y + 10
     *   globalZ = cz - 1 + z
     * </pre>
     *
     * <p>The structure is mostly empty (sparse). The non-null cells are:</p>
     * <ul>
     *   <li>y=0..9 (globalY = cy+10..cy+1): a {@code coilCopper} cross
     *       around an {@code blockStructureBlock} core column at z=4±1, x=4±1
     *       (5 cells per layer × 10 layers).</li>
     *   <li>y=10 (globalY = cy, bottom slab): a full dish — blockSteel
     *       corner ring + {@code slab} (vanilla stone slab) outer ring +
     *       {@code blockAdvStructureBlock} middle ring + {@code blockTitanium}
     *       inner ring + {@code blockSteel} caps + a single
     *       {@code blockAdvancedMotor} (motors slot) at z=4, x=4 in inner ring;
     *       the controller at z=1, x=4 with input/output hatches at z=1
     *       x=3/x=5, power-input plugs at z=7, x=3/4/5.</li>
     * </ul>
     *
     * <p>The bottom layer is the only one that requires the Stellurgy / libVulpes
     * advStructure / blockSteel / blockTitanium / slab mix; the upper 10
     * layers are pure coilCopper + structureBlock columns.</p>
     */
    private void handleFixtureRailgun(MinecraftServer server, ICommandSender sender,
                                      int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "railgun"));
        net.minecraft.block.Block structureBlock =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "structuremachine"));
        net.minecraft.block.Block advStructure =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "advstructuremachine"));
        net.minecraft.block.Block motorAdvanced =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "advancedMotor"));
        net.minecraft.block.Block hatch =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "hatch"));
        net.minecraft.block.Block powerInput =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepowerinput"));

        // The Railgun structure references several blocks through the OreDictionary
        // ("coilCopper", "blockSteel", "blockTitanium", "slab"). These are
        // registered dynamically by MaterialRegistry + Stellurgy's setup, so look them
        // up at runtime — the registry names of the underlying BlockOre tiles
        // ("metal0", "coil0", etc.) and their meta values depend on the order
        // materials are inserted into the registry.
        net.minecraft.block.state.IBlockState coil = probe.itemFluid.firstOreDictBlockState("coilCopper");
        net.minecraft.block.state.IBlockState steel = probe.itemFluid.firstOreDictBlockState("blockSteel");
        net.minecraft.block.state.IBlockState titanium = probe.itemFluid.firstOreDictBlockState("blockTitanium");
        net.minecraft.block.state.IBlockState slab = probe.itemFluid.firstOreDictBlockState("slab");

        if (controller == null || structureBlock == null
                || advStructure == null || motorAdvanced == null
                || hatch == null || powerInput == null
                || coil == null || steel == null || titanium == null || slab == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\""
                    + ",\"controller\":" + (controller != null)
                    + ",\"coilCopper\":" + (coil != null)
                    + ",\"structureBlock\":" + (structureBlock != null)
                    + ",\"advStructure\":" + (advStructure != null)
                    + ",\"blockSteel\":" + (steel != null)
                    + ",\"blockTitanium\":" + (titanium != null)
                    + ",\"slab\":" + (slab != null)
                    + ",\"motorAdvanced\":" + (motorAdvanced != null)
                    + ",\"hatch\":" + (hatch != null)
                    + ",\"powerInput\":" + (powerInput != null) + "}");
            return;
        }

        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default.
        }

        net.minecraft.block.state.IBlockState struct = structureBlock.getDefaultState();
        net.minecraft.block.state.IBlockState advStruct = advStructure.getDefaultState();
        net.minecraft.block.state.IBlockState advMotor = motorAdvanced.getDefaultState();
        @SuppressWarnings("deprecation") net.minecraft.block.state.IBlockState inputState =
                hatch.getStateFromMeta(0);   // meta 0 = input hatch
        @SuppressWarnings("deprecation") net.minecraft.block.state.IBlockState outputState =
                hatch.getStateFromMeta(1);   // meta 1 = output hatch
        net.minecraft.block.state.IBlockState plug = powerInput.getDefaultState();

        // Pre-clear the full footprint to air: x [cx-4 .. cx+4],
        // y [cy .. cy+10], z [cz-1 .. cz+7].
        for (int gx = cx - 4; gx <= cx + 4; gx++) {
            for (int gy = cy; gy <= cy + 10; gy++) {
                for (int gz = cz - 1; gz <= cz + 7; gz++) {
                    world.setBlockToAir(new BlockPos(gx, gy, gz));
                }
            }
        }

        // y=0..8 — coil cross around structureBlock core (top 9 layers; y=9 is
        // a special transition layer, see below). structure[y][z=3..5][x=3..5]:
        //   z=3 -> only x=4 is coilCopper
        //   z=4 -> x=3 coil, x=4 STRUCT (core), x=5 coil
        //   z=5 -> only x=4 is coilCopper
        for (int y = 0; y <= 8; y++) {
            int globalY = cy - y + 10;
            // z=3 (globalZ = cz - 1 + 3 = cz + 2)
            world.setBlockState(new BlockPos(cx, globalY, cz + 2), coil);
            // z=4 (globalZ = cz + 3) — coil/struct/coil
            world.setBlockState(new BlockPos(cx + 1, globalY, cz + 3), coil);
            world.setBlockState(new BlockPos(cx, globalY, cz + 3), struct);
            world.setBlockState(new BlockPos(cx - 1, globalY, cz + 3), coil);
            // z=5 (globalZ = cz + 4)
            world.setBlockState(new BlockPos(cx, globalY, cz + 4), coil);
        }

        // y=9 transition layer (globalY = cy + 1): blockSteel caps + blockTitanium
        // plus-sign with advStructure corners.
        int gy9 = cy + 1;
        // z=2 (globalZ = cz + 1): blockSteel at x=4 (centre)
        world.setBlockState(new BlockPos(cx, gy9, cz + 1), steel);
        // z=3 (globalZ = cz + 2): advStruct(x=3), titanium(x=4), advStruct(x=5)
        world.setBlockState(new BlockPos(cx + 1, gy9, cz + 2), advStruct);
        world.setBlockState(new BlockPos(cx, gy9, cz + 2), titanium);
        world.setBlockState(new BlockPos(cx - 1, gy9, cz + 2), advStruct);
        // z=4 (globalZ = cz + 3): steel(x=2), titanium(x=3..5), steel(x=6)
        world.setBlockState(new BlockPos(cx + 2, gy9, cz + 3), steel);
        world.setBlockState(new BlockPos(cx + 1, gy9, cz + 3), titanium);
        world.setBlockState(new BlockPos(cx, gy9, cz + 3), titanium);
        world.setBlockState(new BlockPos(cx - 1, gy9, cz + 3), titanium);
        world.setBlockState(new BlockPos(cx - 2, gy9, cz + 3), steel);
        // z=5 (globalZ = cz + 4): advStruct(x=3), titanium(x=4), advStruct(x=5)
        world.setBlockState(new BlockPos(cx + 1, gy9, cz + 4), advStruct);
        world.setBlockState(new BlockPos(cx, gy9, cz + 4), titanium);
        world.setBlockState(new BlockPos(cx - 1, gy9, cz + 4), advStruct);
        // z=6 (globalZ = cz + 5): blockSteel at x=4 (centre)
        world.setBlockState(new BlockPos(cx, gy9, cz + 5), steel);

        // y=10 (globalY = cy) bottom dish.
        // Row z=0 (globalZ = cz - 1): steel,null,null,slab,slab,slab,null,null,steel
        world.setBlockState(new BlockPos(cx + 4 - 0, cy, cz - 1), steel);
        world.setBlockState(new BlockPos(cx + 4 - 3, cy, cz - 1), slab);
        world.setBlockState(new BlockPos(cx + 4 - 4, cy, cz - 1), slab);
        world.setBlockState(new BlockPos(cx + 4 - 5, cy, cz - 1), slab);
        world.setBlockState(new BlockPos(cx + 4 - 8, cy, cz - 1), steel);
        // Row z=1 (globalZ = cz): null,advStruct,slab,'I','c','O',slab,advStruct,null
        world.setBlockState(new BlockPos(cx + 4 - 1, cy, cz), advStruct);
        world.setBlockState(new BlockPos(cx + 4 - 2, cy, cz), slab);
        world.setBlockState(new BlockPos(cx + 4 - 3, cy, cz), inputState);
        world.setBlockState(new BlockPos(cx, cy, cz), controllerState);
        world.setBlockState(new BlockPos(cx + 4 - 5, cy, cz), outputState);
        world.setBlockState(new BlockPos(cx + 4 - 6, cy, cz), slab);
        world.setBlockState(new BlockPos(cx + 4 - 7, cy, cz), advStruct);
        // Row z=2 (globalZ = cz + 1): null,slab,advStruct×5,slab,null
        world.setBlockState(new BlockPos(cx + 4 - 1, cy, cz + 1), slab);
        for (int x = 2; x <= 6; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 1), advStruct);
        }
        world.setBlockState(new BlockPos(cx + 4 - 7, cy, cz + 1), slab);
        // Row z=3 (globalZ = cz + 2): slab,slab,advStruct×5,slab,slab
        for (int x = 0; x <= 1; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 2), slab);
        }
        for (int x = 2; x <= 6; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 2), advStruct);
        }
        for (int x = 7; x <= 8; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 2), slab);
        }
        // Row z=4 (globalZ = cz + 3): slab,slab,advStruct,advStruct,MOTOR,advStruct,advStruct,slab,slab
        for (int x = 0; x <= 1; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 3), slab);
        }
        world.setBlockState(new BlockPos(cx + 4 - 2, cy, cz + 3), advStruct);
        world.setBlockState(new BlockPos(cx + 4 - 3, cy, cz + 3), advStruct);
        world.setBlockState(new BlockPos(cx, cy, cz + 3), advMotor);
        world.setBlockState(new BlockPos(cx + 4 - 5, cy, cz + 3), advStruct);
        world.setBlockState(new BlockPos(cx + 4 - 6, cy, cz + 3), advStruct);
        for (int x = 7; x <= 8; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 3), slab);
        }
        // Row z=5 (globalZ = cz + 4): slab,slab,advStruct×5,slab,slab
        for (int x = 0; x <= 1; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 4), slab);
        }
        for (int x = 2; x <= 6; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 4), advStruct);
        }
        for (int x = 7; x <= 8; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 4), slab);
        }
        // Row z=6 (globalZ = cz + 5): null,slab,advStruct×5,slab,null
        world.setBlockState(new BlockPos(cx + 4 - 1, cy, cz + 5), slab);
        for (int x = 2; x <= 6; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 5), advStruct);
        }
        world.setBlockState(new BlockPos(cx + 4 - 7, cy, cz + 5), slab);
        // Row z=7 (globalZ = cz + 6): null,advStruct,slab,'P','P','P',slab,advStruct,null
        world.setBlockState(new BlockPos(cx + 4 - 1, cy, cz + 6), advStruct);
        world.setBlockState(new BlockPos(cx + 4 - 2, cy, cz + 6), slab);
        world.setBlockState(new BlockPos(cx + 4 - 3, cy, cz + 6), plug);
        world.setBlockState(new BlockPos(cx, cy, cz + 6), plug);
        world.setBlockState(new BlockPos(cx + 4 - 5, cy, cz + 6), plug);
        world.setBlockState(new BlockPos(cx + 4 - 6, cy, cz + 6), slab);
        world.setBlockState(new BlockPos(cx + 4 - 7, cy, cz + 6), advStruct);
        // Row z=8 (globalZ = cz + 7): steel,null,null,slab,slab,slab,null,null,steel
        world.setBlockState(new BlockPos(cx + 4 - 0, cy, cz + 7), steel);
        world.setBlockState(new BlockPos(cx + 4 - 3, cy, cz + 7), slab);
        world.setBlockState(new BlockPos(cx + 4 - 4, cy, cz + 7), slab);
        world.setBlockState(new BlockPos(cx + 4 - 5, cy, cz + 7), slab);
        world.setBlockState(new BlockPos(cx + 4 - 8, cy, cz + 7), steel);

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{cx, cy, cz});
        info.put("motorPos",      new int[]{cx, cy, cz + 3});
        info.put("coreTopPos",    new int[]{cx, cy + 10, cz + 3});
        info.put("inputPos",      new int[]{cx + 1, cy, cz});
        info.put("outputPos",     new int[]{cx - 1, cy, cz});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a complete area-gravity-controller multiblock with controller at
     * (cx, cy, cz) NORTH-facing. Per {@code TileAreaGravityController.structure}
     * — a 2×3×3 array iterated [y][z][x] with controller 'c' at
     * structure[0][1][1] (offset x=1, y=0, z=1). For a NORTH-facing
     * controller the position formula simplifies to:
     * <pre>
     *   globalX = cx + 1 - x
     *   globalY = cy - y
     *   globalZ = cz + z - 1
     * </pre>
     *
     * <p>Layout:</p>
     * <ul>
     *   <li>y=0 (globalY = cy, controller layer): just {@code 'c'}
     *       at (cx, cy, cz). Everything else is null (no constraint).</li>
     *   <li>y=1 (globalY = cy - 1): cross of {@code advStructureBlock}
     *       around a {@code 'P'} power-input plug at (cx, cy-1, cz).</li>
     * </ul>
     */
    private void handleFixtureGravityController(MinecraftServer server, ICommandSender sender,
                                                int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "gravityMachine"));
        net.minecraft.block.Block advStructure =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "advstructuremachine"));
        net.minecraft.block.Block powerInput =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepowerinput"));

        if (controller == null || advStructure == null || powerInput == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\""
                    + ",\"controller\":" + (controller != null)
                    + ",\"advStructure\":" + (advStructure != null)
                    + ",\"powerInput\":" + (powerInput != null) + "}");
            return;
        }

        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default.
        }

        net.minecraft.block.state.IBlockState advStruct = advStructure.getDefaultState();
        net.minecraft.block.state.IBlockState plug = powerInput.getDefaultState();

        // Controller at top.
        world.setBlockState(new BlockPos(cx, cy, cz), controllerState);
        // Underside cross — advStruct N/E/S/W of plug + plug at centre below
        // controller.
        world.setBlockState(new BlockPos(cx, cy - 1, cz - 1), advStruct);
        world.setBlockState(new BlockPos(cx + 1, cy - 1, cz), advStruct);
        world.setBlockState(new BlockPos(cx, cy - 1, cz), plug);
        world.setBlockState(new BlockPos(cx - 1, cy - 1, cz), advStruct);
        world.setBlockState(new BlockPos(cx, cy - 1, cz + 1), advStruct);

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{cx, cy, cz});
        info.put("plugPos", new int[]{cx, cy - 1, cz});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a complete planet-analyser (TileAstrobodyDataProcessor) multiblock
     * with controller at (cx, cy, cz) NORTH-facing. Per
     * {@code TileAstrobodyDataProcessor.structure} — a 2×2×3 array iterated
     * [y][z][x] with controller 'c' at structure[0][0][1] (offset x=1, y=0, z=0).
     * For a NORTH-facing controller the position formula simplifies to:
     * <pre>
     *   globalX = cx + 1 - x
     *   globalY = cy - y
     *   globalZ = cz + z
     * </pre>
     *
     * <p>Layout:</p>
     * <ul>
     *   <li>y=0 z=0 (globalY = cy, globalZ = cz): slab, 'c', slab</li>
     *   <li>y=0 z=1 (globalY = cy, globalZ = cz + 1): slab, slab, slab</li>
     *   <li>y=1 z=0 (globalY = cy - 1, globalZ = cz):
     *       'P' (power input), 'I' (item input), 'O' (item output)</li>
     *   <li>y=1 z=1 (globalY = cy - 1, globalZ = cz + 1): 'D', 'D', 'D' —
     *       three data hatches ({@code stellurgy:loader} meta 0).</li>
     * </ul>
     */
    private void handleFixturePlanetAnalyser(MinecraftServer server, ICommandSender sender,
                                             int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "planetAnalyser"));
        net.minecraft.block.Block hatch =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "hatch"));
        net.minecraft.block.Block powerInput =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepowerinput"));
        net.minecraft.block.Block dataLoader =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "loader"));

        net.minecraft.block.state.IBlockState slab = probe.itemFluid.firstOreDictBlockState("slab");

        if (controller == null || hatch == null || powerInput == null
                || dataLoader == null || slab == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\""
                    + ",\"controller\":" + (controller != null)
                    + ",\"hatch\":" + (hatch != null)
                    + ",\"powerInput\":" + (powerInput != null)
                    + ",\"dataLoader\":" + (dataLoader != null)
                    + ",\"slab\":" + (slab != null) + "}");
            return;
        }

        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default.
        }

        @SuppressWarnings("deprecation") net.minecraft.block.state.IBlockState input =
                hatch.getStateFromMeta(0);
        @SuppressWarnings("deprecation") net.minecraft.block.state.IBlockState output =
                hatch.getStateFromMeta(1);
        @SuppressWarnings("deprecation") net.minecraft.block.state.IBlockState dataIn =
                dataLoader.getStateFromMeta(0);
        net.minecraft.block.state.IBlockState plug = powerInput.getDefaultState();

        // y=0 z=0 — slab, 'c', slab
        world.setBlockState(new BlockPos(cx + 1, cy, cz), slab);
        world.setBlockState(new BlockPos(cx, cy, cz), controllerState);
        world.setBlockState(new BlockPos(cx - 1, cy, cz), slab);
        // y=0 z=1 — slab×3
        world.setBlockState(new BlockPos(cx + 1, cy, cz + 1), slab);
        world.setBlockState(new BlockPos(cx, cy, cz + 1), slab);
        world.setBlockState(new BlockPos(cx - 1, cy, cz + 1), slab);
        // y=1 z=0 — 'P', 'I', 'O'
        world.setBlockState(new BlockPos(cx + 1, cy - 1, cz), plug);
        world.setBlockState(new BlockPos(cx, cy - 1, cz), input);
        world.setBlockState(new BlockPos(cx - 1, cy - 1, cz), output);
        // y=1 z=1 — 'D'×3
        world.setBlockState(new BlockPos(cx + 1, cy - 1, cz + 1), dataIn);
        world.setBlockState(new BlockPos(cx, cy - 1, cz + 1), dataIn);
        world.setBlockState(new BlockPos(cx - 1, cy - 1, cz + 1), dataIn);

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{cx, cy, cz});
        info.put("plugPos", new int[]{cx + 1, cy - 1, cz});
        info.put("dataHatchRow", new int[]{cx, cy - 1, cz + 1});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a complete space-elevator multiblock with controller at
     * (cx, cy, cz) NORTH-facing. Per {@code TileSpaceElevator.structure} — a
     * 1-layer 10×9 disc iterated [y=0][z][x] with controller 'c' at
     * structure[0][0][4] (offset x=4, y=0, z=0). For a NORTH-facing
     * controller the position formula simplifies to:
     * <pre>
     *   globalX = cx + 4 - x
     *   globalY = cy
     *   globalZ = cz + z
     * </pre>
     *
     * <p>Layout (single layer, z=0..9):</p>
     * <ul>
     *   <li>z=0 (controller row): AIR×3, 'P', 'c', 'P', AIR×3.</li>
     *   <li>z=1: blockSteel, AIR, AIR, slab, slab, slab, AIR, AIR, blockSteel.</li>
     *   <li>z=2: AIR, advStruct, slab, slab, slab, slab, slab, advStruct, AIR.</li>
     *   <li>z=3: AIR, slab, advStruct, slab, slab, slab, advStruct, slab, AIR.</li>
     *   <li>z=4: slab×3, advStruct×3, slab×3.</li>
     *   <li>z=5: slab×3, advStruct, motor, advStruct, slab×3. (centre motor)</li>
     *   <li>z=6: slab×3, advStruct×3, slab×3.</li>
     *   <li>z=7: AIR, slab, advStruct, slab×3, advStruct, slab, AIR.</li>
     *   <li>z=8: AIR, advStruct, slab×5, advStruct, AIR.</li>
     *   <li>z=9: blockSteel, AIR×2, slab×3, AIR×2, blockSteel.</li>
     * </ul>
     *
     * <p>Footprint pre-cleared to air before placement so that
     * {@code Blocks.AIR} cells satisfy the strict validator check.</p>
     */
    private void handleFixtureSpaceElevator(MinecraftServer server, ICommandSender sender,
                                            int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "spaceElevatorController"));
        net.minecraft.block.Block advStructure =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "advstructuremachine"));
        net.minecraft.block.Block motor =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "motor"));
        net.minecraft.block.Block powerInput =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepowerinput"));

        net.minecraft.block.state.IBlockState slab = probe.itemFluid.firstOreDictBlockState("slab");
        net.minecraft.block.state.IBlockState steel = probe.itemFluid.firstOreDictBlockState("blockSteel");

        if (controller == null || advStructure == null || motor == null
                || powerInput == null || slab == null || steel == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\""
                    + ",\"controller\":" + (controller != null)
                    + ",\"advStructure\":" + (advStructure != null)
                    + ",\"motor\":" + (motor != null)
                    + ",\"powerInput\":" + (powerInput != null)
                    + ",\"slab\":" + (slab != null)
                    + ",\"blockSteel\":" + (steel != null) + "}");
            return;
        }

        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default.
        }

        net.minecraft.block.state.IBlockState advStruct = advStructure.getDefaultState();
        net.minecraft.block.state.IBlockState motorState = motor.getDefaultState();
        net.minecraft.block.state.IBlockState plug = powerInput.getDefaultState();

        // Pre-clear the 9-wide × 10-deep footprint to air (single y layer).
        for (int gx = cx - 4; gx <= cx + 4; gx++) {
            for (int gz = cz; gz <= cz + 9; gz++) {
                world.setBlockToAir(new BlockPos(gx, cy, gz));
            }
        }

        // z=0 controller row: AIR(x=0..2), 'P'(x=3), 'c'(x=4), 'P'(x=5), AIR(x=6..8)
        world.setBlockState(new BlockPos(cx + 1, cy, cz), plug);
        world.setBlockState(new BlockPos(cx, cy, cz), controllerState);
        world.setBlockState(new BlockPos(cx - 1, cy, cz), plug);

        // z=1: steel(x=0), AIR(x=1,2), slab(x=3,4,5), AIR(x=6,7), steel(x=8)
        world.setBlockState(new BlockPos(cx + 4 - 0, cy, cz + 1), steel);
        world.setBlockState(new BlockPos(cx + 4 - 3, cy, cz + 1), slab);
        world.setBlockState(new BlockPos(cx + 4 - 4, cy, cz + 1), slab);
        world.setBlockState(new BlockPos(cx + 4 - 5, cy, cz + 1), slab);
        world.setBlockState(new BlockPos(cx + 4 - 8, cy, cz + 1), steel);

        // z=2: AIR(x=0), advStruct(x=1), slab(x=2..6), advStruct(x=7), AIR(x=8)
        world.setBlockState(new BlockPos(cx + 4 - 1, cy, cz + 2), advStruct);
        for (int x = 2; x <= 6; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 2), slab);
        }
        world.setBlockState(new BlockPos(cx + 4 - 7, cy, cz + 2), advStruct);

        // z=3: AIR(x=0), slab(x=1), advStruct(x=2), slab(x=3..5), advStruct(x=6), slab(x=7), AIR(x=8)
        world.setBlockState(new BlockPos(cx + 4 - 1, cy, cz + 3), slab);
        world.setBlockState(new BlockPos(cx + 4 - 2, cy, cz + 3), advStruct);
        for (int x = 3; x <= 5; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 3), slab);
        }
        world.setBlockState(new BlockPos(cx + 4 - 6, cy, cz + 3), advStruct);
        world.setBlockState(new BlockPos(cx + 4 - 7, cy, cz + 3), slab);

        // z=4: slab(x=0..2), advStruct(x=3..5), slab(x=6..8)
        for (int x = 0; x <= 2; x++) world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 4), slab);
        for (int x = 3; x <= 5; x++) world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 4), advStruct);
        for (int x = 6; x <= 8; x++) world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 4), slab);

        // z=5: slab(x=0..2), advStruct(x=3), MOTOR(x=4), advStruct(x=5), slab(x=6..8)
        for (int x = 0; x <= 2; x++) world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 5), slab);
        world.setBlockState(new BlockPos(cx + 4 - 3, cy, cz + 5), advStruct);
        world.setBlockState(new BlockPos(cx, cy, cz + 5), motorState);
        world.setBlockState(new BlockPos(cx + 4 - 5, cy, cz + 5), advStruct);
        for (int x = 6; x <= 8; x++) world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 5), slab);

        // z=6: slab(x=0..2), advStruct(x=3..5), slab(x=6..8)
        for (int x = 0; x <= 2; x++) world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 6), slab);
        for (int x = 3; x <= 5; x++) world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 6), advStruct);
        for (int x = 6; x <= 8; x++) world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 6), slab);

        // z=7: AIR(x=0), slab(x=1), advStruct(x=2), slab(x=3..5), advStruct(x=6), slab(x=7), AIR(x=8)
        world.setBlockState(new BlockPos(cx + 4 - 1, cy, cz + 7), slab);
        world.setBlockState(new BlockPos(cx + 4 - 2, cy, cz + 7), advStruct);
        for (int x = 3; x <= 5; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 7), slab);
        }
        world.setBlockState(new BlockPos(cx + 4 - 6, cy, cz + 7), advStruct);
        world.setBlockState(new BlockPos(cx + 4 - 7, cy, cz + 7), slab);

        // z=8: AIR(x=0), advStruct(x=1), slab(x=2..6), advStruct(x=7), AIR(x=8)
        world.setBlockState(new BlockPos(cx + 4 - 1, cy, cz + 8), advStruct);
        for (int x = 2; x <= 6; x++) {
            world.setBlockState(new BlockPos(cx + 4 - x, cy, cz + 8), slab);
        }
        world.setBlockState(new BlockPos(cx + 4 - 7, cy, cz + 8), advStruct);

        // z=9: steel(x=0), AIR(x=1,2), slab(x=3..5), AIR(x=6,7), steel(x=8)
        world.setBlockState(new BlockPos(cx + 4 - 0, cy, cz + 9), steel);
        world.setBlockState(new BlockPos(cx + 4 - 3, cy, cz + 9), slab);
        world.setBlockState(new BlockPos(cx + 4 - 4, cy, cz + 9), slab);
        world.setBlockState(new BlockPos(cx + 4 - 5, cy, cz + 9), slab);
        world.setBlockState(new BlockPos(cx + 4 - 8, cy, cz + 9), steel);

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{cx, cy, cz});
        info.put("motorPos", new int[]{cx, cy, cz + 5});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a complete microwave-receiver multiblock with controller at
     * (cx, cy, cz) NORTH-facing. Per {@code TileMicrowaveReciever.structure}
     * — a single layer 5×5 with controller 'c' at structure[0][2][2]
     * (offset x=2, y=0, z=2). For a NORTH-facing controller the position
     * formula simplifies to:
     * <pre>
     *   globalX = cx + 2 - x
     *   globalY = cy
     *   globalZ = cz + z - 2
     * </pre>
     *
     * <p>The structure references {@code BlockMeta(blockSolarPanel)} at most
     * cells, with {@code '*'} wildcards on a few cells (Microwave's
     * {@code getAllowableWildCardBlocks} permits item-input hatches,
     * power-output plugs, and the solar-panel block itself at wildcards).
     * The fixture places {@code blockSolarPanel} at all non-controller cells
     * — this satisfies both the literal-block cells and the wildcard
     * (since solarPanel is in the wildcard list).</p>
     */
    private void handleFixtureMicrowaveReceiver(MinecraftServer server, ICommandSender sender,
                                                int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "microwaveReciever"));
        net.minecraft.block.Block solarPanel =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "solarPanel"));

        if (controller == null || solarPanel == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\""
                    + ",\"controller\":" + (controller != null)
                    + ",\"solarPanel\":" + (solarPanel != null) + "}");
            return;
        }

        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default.
        }

        net.minecraft.block.state.IBlockState panel = solarPanel.getDefaultState();

        // Fill 5×5 with solar panels, controller at the centre.
        for (int z = 0; z <= 4; z++) {
            for (int x = 0; x <= 4; x++) {
                BlockPos p = new BlockPos(cx + 2 - x, cy, cz + z - 2);
                world.setBlockState(p, (z == 2 && x == 2) ? controllerState : panel);
            }
        }

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{cx, cy, cz});
        info.put("nwCornerPos", new int[]{cx + 2, cy, cz - 2});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a complete solar-array multiblock with controller at
     * (cx, cy, cz) NORTH-facing. Per {@code TileSolarArray.structure} — a
     * 22-row × 3-wide single-layer array with controller 'c' at
     * structure[0][0][1] (offset x=1, y=0, z=0). The wildcard '*' accepts
     * {@code blockSolarArrayPanel} OR {@code Blocks.AIR} (per Solar's
     * {@code getAllowableWildCardBlocks}), so pre-clearing the footprint
     * to air and placing only the controller + 2 power-output plugs
     * satisfies the validator.
     *
     * <p>For a NORTH-facing controller the position formula simplifies to:</p>
     * <pre>
     *   globalX = cx + 1 - x
     *   globalY = cy
     *   globalZ = cz + z
     * </pre>
     *
     * <p>Concrete placements (3 cells total):</p>
     * <ul>
     *   <li>z=0, x=0: 'p' (forge power output) at globalX = cx + 1</li>
     *   <li>z=0, x=1: 'c' controller at globalX = cx</li>
     *   <li>z=0, x=2: 'p' at globalX = cx - 1</li>
     *   <li>z=1..21: cleared to AIR (satisfies the '*' wildcard).</li>
     * </ul>
     */
    private void handleFixtureSolarArray(MinecraftServer server, ICommandSender sender,
                                         int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "solararray"));
        net.minecraft.block.Block powerOutput =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepoweroutput"));
        net.minecraft.block.Block solarArrayPanel =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "solararraypanel"));

        if (controller == null || powerOutput == null || solarArrayPanel == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\""
                    + ",\"controller\":" + (controller != null)
                    + ",\"powerOutput\":" + (powerOutput != null)
                    + ",\"solarArrayPanel\":" + (solarArrayPanel != null) + "}");
            return;
        }

        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default.
        }

        net.minecraft.block.state.IBlockState plug = powerOutput.getDefaultState();
        net.minecraft.block.state.IBlockState panel = solarArrayPanel.getDefaultState();

        // Pre-clear the 3-wide × 22-deep footprint to air, then place panels
        // in rows z=1..21 (the wildcard accepts panel OR air, but explicit
        // panels are immune to terrain interaction at sea level).
        for (int gx = cx - 1; gx <= cx + 1; gx++) {
            for (int gz = cz; gz <= cz + 21; gz++) {
                world.setBlockToAir(new BlockPos(gx, cy, gz));
            }
        }
        for (int gx = cx - 1; gx <= cx + 1; gx++) {
            for (int gz = cz + 1; gz <= cz + 21; gz++) {
                world.setBlockState(new BlockPos(gx, cy, gz), panel);
            }
        }

        // Row z=0: 'p', 'c', 'p'.
        world.setBlockState(new BlockPos(cx + 1, cy, cz), plug);
        world.setBlockState(new BlockPos(cx, cy, cz), controllerState);
        world.setBlockState(new BlockPos(cx - 1, cy, cz), plug);

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{cx, cy, cz});
        info.put("controllerBlock", controller.getRegistryName().toString());
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a minimal UV-assembler fixture satisfying
     * {@code TileUnmannedVehicleAssembler.getRocketPadBounds} (which uses a
     * different geometry from {@link
     * dev.stannismod.stellurgy.tile.TileRocketAssemblingMachine#getRocketPadBounds}):
     *
     * <ul>
     *   <li>{@code deployableRocketBuilder} controller at (cx, cy, cz),
     *       NORTH-facing.</li>
     *   <li>{@code structureTower} column UP from builder, 6 tall &rarr;
     *       {@code yMax = 6} (well under UV's {@code MAX_SIZE_Y = 17}).</li>
     *   <li>{@code structureTower} row SOUTH at the top of the column
     *       (cx, cy+6, cz+1..cz+3) &rarr; {@code zSize = 3}.</li>
     *   <li>{@code structureTower} row WEST + EAST at builder Y
     *       (cx-2..cx-1, cy, cz) + (cx+1..cx+2, cy, cz) &rarr; {@code xSize = 5}.</li>
     *   <li>Rocket components (engines + fuel tanks + guidance + seat)
     *       placed inside the resulting BB
     *       (cx-2..cx+2, cy..cy+5, cz+1..cz+4).</li>
     * </ul>
     *
     * <p>Returns the builder pos so the test can call
     * {@code stellurgytest rocket assemble} on the controller (which polymorphically
     * fires UV's {@code assembleRocket} &rarr; spawns {@code EntityStationDeployedRocket}).</p>
     */
    private void handleFixtureUvRocket(MinecraftServer server, ICommandSender sender,
                                       int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        net.minecraft.block.Block uvBuilder = ForgeRegistries.BLOCKS
                .getValue(new ResourceLocation("stellurgy", "deployableRocketBuilder"));
        net.minecraft.block.Block structureTower = ForgeRegistries.BLOCKS
                .getValue(new ResourceLocation("stellurgy", "structureTower"));
        net.minecraft.block.Block advEngine = ForgeRegistries.BLOCKS
                .getValue(new ResourceLocation("stellurgy", "advRocketmotor"));
        net.minecraft.block.Block fuelTank = ForgeRegistries.BLOCKS
                .getValue(new ResourceLocation("stellurgy", "fuelTank"));
        net.minecraft.block.Block guidanceComputer = ForgeRegistries.BLOCKS
                .getValue(new ResourceLocation("stellurgy", "guidanceComputer"));
        net.minecraft.block.Block seat = ForgeRegistries.BLOCKS
                .getValue(new ResourceLocation("stellurgy", "seat"));
        // The unmanned-vehicle assembler now requires intakePower > 0 (an air
        // intake) or the scan returns NOINTAKE.
        net.minecraft.block.Block intake = ForgeRegistries.BLOCKS
                .getValue(new ResourceLocation("stellurgy", "intake"));
        // The UV scan's foundFluidTank check wants a generic IFluidHandler tank
        // (the liquidTank), distinct from the propellant fuelTank.
        net.minecraft.block.Block liquidTank = ForgeRegistries.BLOCKS
                .getValue(new ResourceLocation("stellurgy", "liquidTank"));
        if (uvBuilder == null || structureTower == null || advEngine == null
                || fuelTank == null || guidanceComputer == null || seat == null
                || intake == null || liquidTank == null) {
            ProbeShared.send(sender, "{\"error\":\"missing Stellurgy block(s) for UV fixture\"}");
            return;
        }
        probe.infra.ensureChunkAreaLoaded(world, cx, cz, 1);

        // Pre-clear the volume around the fixture (similar to rocket fixture
        // hygiene — terrain in the way would inflate scanRocket counts).
        for (int gx = cx - 3; gx <= cx + 3; gx++) {
            for (int gy = cy; gy <= cy + 7; gy++) {
                for (int gz = cz - 1; gz <= cz + 5; gz++) {
                    world.setBlockToAir(new BlockPos(gx, gy, gz));
                }
            }
        }

        // Builder NORTH-facing.
        net.minecraft.block.state.IBlockState builderState = uvBuilder.getDefaultState();
        try {
            builderState = builderState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — keep default state.
        }
        world.setBlockState(new BlockPos(cx, cy, cz), builderState);

        // structureTower column directly above builder (cy+1..cy+6).
        net.minecraft.block.state.IBlockState towerState = structureTower.getDefaultState();
        for (int dy = 1; dy <= 6; dy++) {
            world.setBlockState(new BlockPos(cx, cy + dy, cz), towerState);
        }
        // structureTower top-south row (cy+6, cz+1..cz+3).
        for (int dz = 1; dz <= 3; dz++) {
            world.setBlockState(new BlockPos(cx, cy + 6, cz + dz), towerState);
        }
        // structureTower west/east at builder Y.
        for (int dx = 1; dx <= 2; dx++) {
            world.setBlockState(new BlockPos(cx - dx, cy, cz), towerState);
            world.setBlockState(new BlockPos(cx + dx, cy, cz), towerState);
        }

        // Rocket components inside the BB (cx-2..cx+2, cy..cy+5, cz+1..cz+4).
        // Engines (bottom row, two of them on either side of the bb center).
        world.setBlockState(new BlockPos(cx - 1, cy + 1, cz + 1), advEngine.getDefaultState());
        world.setBlockState(new BlockPos(cx + 1, cy + 1, cz + 1), advEngine.getDefaultState());
        // Fuel tanks: 3 wide × 2 tall column inside the bb.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = 2; dy <= 3; dy++) {
                world.setBlockState(new BlockPos(cx + dx, cy + dy, cz + 1),
                        fuelTank.getDefaultState());
            }
        }
        // Guidance computer.
        world.setBlockState(new BlockPos(cx, cy + 4, cz + 1), guidanceComputer.getDefaultState());
        // Seat.
        world.setBlockState(new BlockPos(cx, cy + 5, cz + 1), seat.getDefaultState());
        // Air intake (interior cell, inside the BB) — satisfies the UV
        // assembler's intakePower > 0 requirement.
        world.setBlockState(new BlockPos(cx, cy + 1, cz + 2), intake.getDefaultState());
        // Liquid tank (generic IFluidHandler) — satisfies foundFluidTank.
        world.setBlockState(new BlockPos(cx, cy + 2, cz + 2), liquidTank.getDefaultState());

        ProbeShared.send(sender, "{\"ok\":true,\"builderPos\":["
                + cx + "," + cy + "," + cz + "]"
                + ",\"expectedBbMinX\":" + (cx - 2)
                + ",\"expectedBbMaxX\":" + (cx + 2)
                + ",\"expectedBbMinY\":" + cy
                + ",\"expectedBbMaxY\":" + (cy + 5)
                + ",\"expectedBbMinZ\":" + (cz + 1)
                + ",\"expectedBbMaxZ\":" + (cz + 4) + "}");
    }


    /**
     * Builds a complete black-hole-generator multiblock with controller at
     * (cx, cy, cz) NORTH-facing. The production {@code TileBlackHoleGenerator
     * .structure} is a 5×3×3 array iterated [y][z][x] with controller offset
     * (x=1, y=1, z=0). Translating to world coords for a NORTH-facing
     * controller (frontZ=-1) simplifies to:
     * <pre>
     *   globalX = cx - (x - 1)
     *   globalY = cy - y + 1
     *   globalZ = cz + z
     * </pre>
     *
     * <p>Concrete placements (10 cells — layer y=2 has TWO advStructure
     * blocks at z=0 AND z=1, not one):</p>
     * <ul>
     *   <li>{@code (cx, cy+1, cz+1)} — advStructureBlock (top cap, y=0)</li>
     *   <li>{@code (cx, cy,   cz)}   — controller (y=1, z=0)</li>
     *   <li>{@code (cx, cy,   cz+1)} — advStructureBlock (centre, y=1, z=1)</li>
     *   <li>{@code (cx+1, cy, cz+1)} — power-output plug ('*' at y=1, z=1, x=0;
     *       provides the energy-capability access point)</li>
     *   <li>{@code (cx-1, cy, cz+1)} — item-input hatch ('*' at y=1, z=1, x=2;
     *       BHG consumes "fuel" through I)</li>
     *   <li>{@code (cx, cy,   cz+2)} — advStructureBlock ('*' at y=1, z=2, x=1)</li>
     *   <li>{@code (cx, cy-1, cz)}   — advStructureBlock (lower-1 front, y=2, z=0) &larr; easy to miss</li>
     *   <li>{@code (cx, cy-1, cz+1)} — advStructureBlock (lower-1 mid, y=2, z=1)</li>
     *   <li>{@code (cx, cy-2, cz+1)} — advStructureBlock (lower-2, y=3, z=1)</li>
     *   <li>{@code (cx, cy-3, cz+1)} — advStructureBlock (lower-3, y=4, z=1)</li>
     * </ul>
     *
     * <p>BHG's {@code getAllowableWildCardBlocks} permits 'I' / 'p' / the
     * advStructureBlock itself at '*' positions, so the chosen mix forms
     * a valid structure that production {@code attemptCompleteStructure}
     * accepts.</p>
     */
    private void handleFixtureBlackHoleGenerator(MinecraftServer server, ICommandSender sender,
                                                 int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "blackholegenerator"));
        // libVulpes blocks. Registry names are derived from setUnlocalizedName
        // substring(5), so case follows the production unlocalized-name string.
        // libVulpes registry names are derived from setUnlocalizedName.substring(5)
        // and lowercased by Forge ResourceLocation in 1.12.2.
        net.minecraft.block.Block advStructure =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "advstructuremachine"));
        net.minecraft.block.Block hatch =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "hatch"));
        net.minecraft.block.Block powerOutput =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepoweroutput"));

        if (controller == null || advStructure == null || hatch == null || powerOutput == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\",\"controller\":"
                    + (controller != null) + ",\"advStructure\":" + (advStructure != null)
                    + ",\"hatch\":" + (hatch != null) + ",\"powerOutput\":" + (powerOutput != null) + "}");
            return;
        }

        // Controller NORTH-facing.
        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default state.
        }

        BlockPos controllerPos = new BlockPos(cx, cy, cz);
        BlockPos topCap = new BlockPos(cx, cy + 1, cz + 1);
        BlockPos centre = new BlockPos(cx, cy, cz + 1);
        BlockPos lower1Front = new BlockPos(cx, cy - 1, cz);      // y=2 z=0
        BlockPos lower1Mid = new BlockPos(cx, cy - 1, cz + 1);  // y=2 z=1
        BlockPos lower2 = new BlockPos(cx, cy - 2, cz + 1);
        BlockPos lower3 = new BlockPos(cx, cy - 3, cz + 1);
        BlockPos powerOutPos = new BlockPos(cx + 1, cy, cz + 1);
        BlockPos itemInputPos = new BlockPos(cx - 1, cy, cz + 1);
        BlockPos backFiller = new BlockPos(cx, cy, cz + 2);

        world.setBlockState(controllerPos, controllerState);
        world.setBlockState(topCap, advStructure.getDefaultState());
        world.setBlockState(centre, advStructure.getDefaultState());
        world.setBlockState(lower1Front, advStructure.getDefaultState());
        world.setBlockState(lower1Mid, advStructure.getDefaultState());
        world.setBlockState(lower2, advStructure.getDefaultState());
        world.setBlockState(lower3, advStructure.getDefaultState());
        @SuppressWarnings("deprecation") net.minecraft.block.state.IBlockState itemInputState =
                hatch.getStateFromMeta(0);  // meta 0 = TileInputHatch
        world.setBlockState(itemInputPos, itemInputState);
        world.setBlockState(powerOutPos, powerOutput.getDefaultState());
        world.setBlockState(backFiller, advStructure.getDefaultState());

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{controllerPos.getX(), controllerPos.getY(), controllerPos.getZ()});
        info.put("powerOutPos", new int[]{powerOutPos.getX(), powerOutPos.getY(), powerOutPos.getZ()});
        info.put("itemInputPos", new int[]{itemInputPos.getX(), itemInputPos.getY(), itemInputPos.getZ()});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }


    /**
     * Builds a complete cutting-machine multiblock at (x,y,z), controller
     * NORTH-facing. Per {@link dev.stannismod.stellurgy.tile.multiblock.machine.TileCuttingMachine#getStructure()}
     * the layout (relative to NORTH-facing controller) is:
     * <pre>
     *   z+0:  inputHatch  controller  outputHatch    (cx+1, cx, cx-1)
     *   z+1:  motor       sawBlade    powerHatch
     * </pre>
     * Returns positions of all six placed blocks so the test can probe them.
     */
    private void handleFixtureCuttingMachine(MinecraftServer server, ICommandSender sender,
                                             int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "cuttingMachine"));
        net.minecraft.block.Block sawBlade =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("stellurgy", "sawBlade"));
        net.minecraft.block.Block motor =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "motor"));
        net.minecraft.block.Block hatch =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "hatch"));
        net.minecraft.block.Block powerInput =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepowerinput"));

        if (controller == null || sawBlade == null || motor == null
                || hatch == null || powerInput == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block(s)\",\"controller\":"
                    + (controller != null) + ",\"sawBlade\":" + (sawBlade != null)
                    + ",\"motor\":" + (motor != null) + ",\"hatch\":" + (hatch != null)
                    + ",\"powerInput\":" + (powerInput != null) + "}");
            return;
        }

        // Controller NORTH-facing.
        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // Property absent — fall back to default state.
        }

        BlockPos controllerPos = new BlockPos(cx, cy, cz);
        BlockPos inputPos = new BlockPos(cx + 1, cy, cz);
        BlockPos outputPos = new BlockPos(cx - 1, cy, cz);
        BlockPos motorPos = new BlockPos(cx + 1, cy, cz + 1);
        BlockPos sawBladePos = new BlockPos(cx, cy, cz + 1);
        BlockPos powerPos = new BlockPos(cx - 1, cy, cz + 1);

        world.setBlockState(controllerPos, controllerState);
        @SuppressWarnings("deprecation") net.minecraft.block.state.IBlockState inputState =
                hatch.getStateFromMeta(0);   // meta 0 = TileInputHatch
        @SuppressWarnings("deprecation") net.minecraft.block.state.IBlockState outputState =
                hatch.getStateFromMeta(1);   // meta 1 = TileOutputHatch
        world.setBlockState(inputPos, inputState);
        world.setBlockState(outputPos, outputState);
        world.setBlockState(motorPos, motor.getDefaultState());
        world.setBlockState(sawBladePos, sawBlade.getDefaultState());
        world.setBlockState(powerPos, powerInput.getDefaultState());

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("ok", true);
        info.put("controllerPos", new int[]{controllerPos.getX(), controllerPos.getY(), controllerPos.getZ()});
        info.put("inputPos", new int[]{inputPos.getX(), inputPos.getY(), inputPos.getZ()});
        info.put("outputPos", new int[]{outputPos.getX(), outputPos.getY(), outputPos.getZ()});
        info.put("motorPos", new int[]{motorPos.getX(), motorPos.getY(), motorPos.getZ()});
        info.put("sawBladePos", new int[]{sawBladePos.getX(), sawBladePos.getY(), sawBladePos.getZ()});
        info.put("powerPos", new int[]{powerPos.getX(), powerPos.getY(), powerPos.getZ()});
        ProbeShared.send(sender, ProbeShared.jsonMap(info));
    }

    // ---- helpers -------------------------------------------------------------


    /**
     * Pack a structure-space (y, z, x) cell into a 64-bit key for
     * {@link java.util.HashMap}-based lookup. Each axis fits in 20 bits
     * (max structure dim observed in this repo is ~30).
     */
    private static long packCell(int y, int z, int x) {
        return ((long) (y & 0xFFFFF) << 40) | ((long) (z & 0xFFFFF) << 20) | (x & 0xFFFFF);
    }


    /**
     * builds the 3-block PlatePress stack at the requested press
     * position: obsidian at y-2, the first registered recipe's ingredient
     * block at y-1, PlatePress at y (FACING=DOWN, EXTENDED=false).
     *
     * <p>The press's activation contract requires obsidian as the BASE and
     * a recognised recipe-ingredient block in the MIDDLE
     * (see {@link dev.stannismod.stellurgy.block.BlockSmallPlatePress#getRecipe}).
     * If the first recipe's ingredient alternatives aren't a placeable
     * block, the response includes an error.</p>
     */
    private void handleFixturePlatePress(MinecraftServer server, ICommandSender sender,
                                         int dim, int cx, int cy, int cz) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        net.minecraft.block.Block pressBlock = ForgeRegistries.BLOCKS.getValue(
                new ResourceLocation("stellurgy", "platepress"));
        if (pressBlock == null) {
            ProbeShared.send(sender, "{\"error\":\"missing block 'stellurgy:platepress'\"}");
            return;
        }

        // Resolve first recipe + first ingredient block.
        net.minecraft.item.ItemStack ingredientStack;
        net.minecraft.item.ItemStack outputStack;
        net.minecraft.block.Block ingredientBlock;
        try {
            Class<?> pressClass = Class.forName(
                    "dev.stannismod.stellurgy.block.BlockSmallPlatePress");
            Class<?> recipesMachineClass = Class.forName("dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine");
            Object instance = recipesMachineClass.getMethod("getInstance").invoke(null);
            java.util.List<?> recipes = (java.util.List<?>) recipesMachineClass
                    .getMethod("getRecipes", Class.class).invoke(instance, pressClass);
            if (recipes == null || recipes.isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"no recipes registered for BlockSmallPlatePress\"}");
                return;
            }
            Object recipe = recipes.get(0);
            Class<?> recipeClass = recipe.getClass();
            java.util.List<?> ingredients = (java.util.List<?>) recipeClass.getMethod("getIngredients").invoke(recipe);
            java.util.List<?> outputs = (java.util.List<?>) recipeClass.getMethod("getOutput").invoke(recipe);
            if (ingredients.isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"first recipe has no ingredients\"}");
                return;
            }
            java.util.List<?> alts = (java.util.List<?>) ingredients.get(0);
            if (alts == null || alts.isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"first recipe ingredient has no alternatives\"}");
                return;
            }
            ingredientStack = (net.minecraft.item.ItemStack) alts.get(0);
            outputStack = outputs.isEmpty()
                    ? net.minecraft.item.ItemStack.EMPTY
                    : (net.minecraft.item.ItemStack) outputs.get(0);
            ingredientBlock = net.minecraft.block.Block.getBlockFromItem(ingredientStack.getItem());
            if (ingredientBlock == net.minecraft.init.Blocks.AIR) {
                ProbeShared.send(sender, "{\"error\":\"first ingredient is not a placeable block\",\"item\":\""
                        + ProbeShared.escapeJson(ingredientStack.getItem().getRegistryName().toString()) + "\"}");
                return;
            }
        } catch (ReflectiveOperationException re) {
            ProbeShared.send(sender, "{\"error\":\"reflection failed loading PlatePress recipe\",\"msg\":\""
                    + ProbeShared.escapeJson(re.getMessage()) + "\"}");
            return;
        }

        BlockPos pressPos = new BlockPos(cx, cy, cz);
        BlockPos ingredientPos = new BlockPos(cx, cy - 1, cz);
        BlockPos obsidianPos = new BlockPos(cx, cy - 2, cz);
        // Pre-clear a 3-block-tall column + a 1-block redstone slot around
        // the press so neighbouring leftovers from prior tests don't
        // pre-power the press or block the ingredient placement.
        for (int dy = -2; dy <= 1; dy++) {
            world.setBlockToAir(new BlockPos(cx, cy + dy, cz));
        }
        for (net.minecraft.util.EnumFacing dir : net.minecraft.util.EnumFacing.HORIZONTALS) {
            world.setBlockToAir(pressPos.offset(dir));
        }

        world.setBlockState(obsidianPos, net.minecraft.init.Blocks.OBSIDIAN.getDefaultState());
        @SuppressWarnings("deprecation")
        net.minecraft.block.state.IBlockState ingredientState =
                ingredientBlock.getStateFromMeta(ingredientStack.getMetadata());
        world.setBlockState(ingredientPos, ingredientState);
        net.minecraft.block.state.IBlockState pressState = pressBlock.getDefaultState();
        try {
            pressState = pressState
                    .withProperty(net.minecraft.block.BlockPistonBase.FACING,
                            net.minecraft.util.EnumFacing.DOWN)
                    .withProperty(net.minecraft.block.BlockPistonBase.EXTENDED,
                            Boolean.FALSE);
        } catch (IllegalArgumentException ignored) {
            // Unexpected — but if FACING/EXTENDED aren't on the state, fall
            // back to default. PlatePress declares both.
        }
        world.setBlockState(pressPos, pressState);

        net.minecraft.util.ResourceLocation outputId = outputStack.isEmpty()
                ? null : outputStack.getItem().getRegistryName();
        net.minecraft.util.ResourceLocation ingredientItemId = ingredientStack.getItem().getRegistryName();
        net.minecraft.util.ResourceLocation ingredientBlockId = ingredientBlock.getRegistryName();
        ProbeShared.send(sender, "{\"ok\":true"
                + ",\"pressPos\":[" + cx + "," + cy + "," + cz + "]"
                + ",\"ingredientPos\":[" + cx + "," + (cy - 1) + "," + cz + "]"
                + ",\"obsidianPos\":[" + cx + "," + (cy - 2) + "," + cz + "]"
                + ",\"ingredientItem\":\"" + (ingredientItemId == null ? "null" : ingredientItemId.toString()) + "\""
                + ",\"ingredientBlock\":\"" + (ingredientBlockId == null ? "null" : ingredientBlockId.toString()) + "\""
                + ",\"ingredientMeta\":" + ingredientStack.getMetadata()
                + ",\"outputItem\":\"" + (outputId == null ? "null" : outputId.toString()) + "\""
                + ",\"outputCount\":" + outputStack.getCount()
                + ",\"outputMeta\":" + outputStack.getMetadata()
                + "}");
    }


    private static net.minecraft.block.state.IBlockState resolveStructureCell(Object cell,
                                                                              net.minecraft.block.state.IBlockState controllerState) {
        if (cell == null) return null;

        if (cell instanceof Character) {
            char c = (Character) cell;
            if (c == 'c') return controllerState;
            if (c == '*') return null;  // wildcard — caller's responsibility
            java.util.List<dev.stannismod.stellurgy.libvulpes.block.BlockMeta> mapping =
                    dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock.getMapping(c);
            if (mapping == null || mapping.isEmpty()) return null;
            dev.stannismod.stellurgy.libvulpes.block.BlockMeta bm = mapping.get(0);
            net.minecraft.block.Block block = bm.getBlock();
            int meta = bm.getMeta();
            return block.getStateFromMeta(meta);
        }
        if (cell instanceof net.minecraft.block.Block) {
            net.minecraft.block.Block block = (net.minecraft.block.Block) cell;
            return block.getDefaultState();
        }
        if (cell instanceof dev.stannismod.stellurgy.libvulpes.block.BlockMeta) {
            dev.stannismod.stellurgy.libvulpes.block.BlockMeta bm = (dev.stannismod.stellurgy.libvulpes.block.BlockMeta) cell;
            int meta = bm.getMeta();
            return bm.getBlock().getStateFromMeta(meta);
        }
        if (cell instanceof net.minecraft.block.Block[]) {
            net.minecraft.block.Block[] arr = (net.minecraft.block.Block[]) cell;
            if (arr.length == 0 || arr[0] == null) return null;
            return arr[0].getDefaultState();
        }
        if (cell instanceof String) {
            return ItemFluidVerbs.firstOreDictBlockState((String) cell);
        }
        return null;
    }


    /**
     * Generic fixture-builder backed by reflection into a tile class's
     * {@code structure} array. Use for multiblocks whose structure array is
     * large enough that hand-translating every cell is impractical (e.g.
     * {@code TileAtmosphereTerraformer} 17×17, {@code TileOrbitalLaserDrill}
     * sparse 11×9×3).
     *
     * <p>Algorithm:</p>
     * <ol>
     *   <li>Look up the controller block by registry name; assemble its
     *       NORTH-facing state.</li>
     *   <li>Reflectively read the structure array — static field or, if the
     *       field is non-static, construct a new instance via the tile
     *       class's no-arg constructor.</li>
     *   <li>Locate the {@code 'c'} character to derive the controller
     *       offset.</li>
     *   <li>Pre-clear the full bounding box to air, then iterate every cell
     *       and place a concrete representative via
     *       {@link #resolveStructureCell}. Wildcards ({@code '*'}) are left
     *       at air — fixtures using this helper must either have empty
     *       wildcards or accept AIR.</li>
     *   <li>If {@code overrides} is non-null, each entry overwrites a
     *       chosen wildcard cell with a concrete libVulpes hatch block
     *       and the resulting world position is added to the response's
     *       hatch-position lists. Used by wildcard-structure machines
     * — see {@link #lookupWildcardMachineOverrides}.</li>
     * </ol>
     */
    private void handleFixtureGenericFromStructure(MinecraftServer server, ICommandSender sender,
                                                   int dim, int cx, int cy, int cz,
                                                   String controllerNamespace, String controllerPath,
                                                   String tileClassName, String structureFieldName,
                                                   MachineVerbs.WildcardConfig wildcardConfig, boolean passivePower) {
        net.minecraft.world.WorldServer world = server.getWorld(dim);
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
            return;
        }
        // pre-load the controller chunk + its 8 neighbours so
        // attemptCompleteStructure's per-cell block-match scan doesn't race
        // chunk loading on multiblocks that straddle a chunk boundary
        // (PrecisionLaserEtcher / ArcFurnace observed flaking through the
        // existing 8×500 ms retry budget without this pre-load).
        probe.infra.ensureChunkAreaLoaded(world, cx, cz, 1);

        net.minecraft.block.Block controller =
                ForgeRegistries.BLOCKS.getValue(new ResourceLocation(controllerNamespace, controllerPath));
        if (controller == null) {
            ProbeShared.send(sender, "{\"error\":\"missing controller block\",\"id\":\""
                    + controllerNamespace + ":" + controllerPath + "\"}");
            return;
        }

        net.minecraft.block.state.IBlockState controllerState = controller.getDefaultState();
        try {
            controllerState = controllerState.withProperty(
                    dev.stannismod.stellurgy.libvulpes.block.RotatableBlock.FACING,
                    net.minecraft.util.EnumFacing.NORTH);
        } catch (IllegalArgumentException ignored) {
            // FACING absent (e.g. fully-rotatable variants) — keep default.
        }

        Object[][][] structure;
        try {
            Class<?> tileClass = Class.forName(tileClassName);
            java.lang.reflect.Field field = tileClass.getDeclaredField(structureFieldName);
            field.setAccessible(true);
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                structure = (Object[][][]) field.get(null);
            } else {
                Object instance = tileClass.getConstructor().newInstance();
                structure = (Object[][][]) field.get(instance);
            }
        } catch (ReflectiveOperationException e) {
            ProbeShared.send(sender, "{\"error\":\"reflection failed loading structure\",\"msg\":\""
                    + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
            return;
        }
        if (structure == null || structure.length == 0
                || structure[0].length == 0 || structure[0][0].length == 0) {
            ProbeShared.send(sender, "{\"error\":\"empty structure array\"}");
            return;
        }

        // Locate controller offset.
        int ox = -1, oy = -1, oz = -1;
        for (int y = 0; y < structure.length && ox == -1; y++) {
            for (int z = 0; z < structure[0].length && ox == -1; z++) {
                for (int x = 0; x < structure[0][0].length; x++) {
                    Object cell = structure[y][z][x];
                    if (cell instanceof Character && (Character) cell == 'c') {
                        ox = x;
                        oy = y;
                        oz = z;
                        break;
                    }
                }
            }
        }
        if (ox == -1) {
            ProbeShared.send(sender, "{\"error\":\"structure has no 'c' controller cell\"}");
            return;
        }

        int dimY = structure.length;
        int dimZ = structure[0].length;
        int dimX = structure[0][0].length;

        // NORTH-facing position formula (frontZ=-1, frontX=0):
        //   globalX = cx + (ox - x)
        //   globalY = cy - y + oy
        //   globalZ = cz + (z - oz)
        int minX = cx + ox - (dimX - 1), maxX = cx + ox;
        int minY = cy - (dimY - 1) + oy, maxY = cy + oy;
        int minZ = cz - oz, maxZ = cz + (dimZ - 1) - oz;

        // Pre-clear the bounding box to air. Soft cap to keep tests cheap.
        int volume = (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (volume > 16_384) {
            ProbeShared.send(sender, "{\"error\":\"footprint volume too large\",\"volume\":" + volume + ",\"cap\":16384}");
            return;
        }
        for (int gx = minX; gx <= maxX; gx++) {
            for (int gy = minY; gy <= maxY; gy++) {
                for (int gz = minZ; gz <= maxZ; gz++) {
                    world.setBlockToAir(new BlockPos(gx, gy, gz));
                }
            }
        }

        // Place each non-null cell.
        int placed = 0, skipped = 0, unresolved = 0;
        java.util.List<Map<String, Object>> oreCells = new java.util.ArrayList<>();
        for (int y = 0; y < dimY; y++) {
            for (int z = 0; z < dimZ; z++) {
                for (int x = 0; x < dimX; x++) {
                    Object cell = structure[y][z][x];
                    if (cell == null) continue;
                    int gx = cx + (ox - x);
                    int gy = cy - y + oy;
                    int gz = cz + (z - oz);
                    BlockPos p = new BlockPos(gx, gy, gz);

                    if (cell instanceof net.minecraft.block.Block
                            && cell == net.minecraft.init.Blocks.AIR) {
                        // Already cleared.
                        skipped++;
                        continue;
                    }
                    if (cell instanceof Character && (Character) cell == '*') {
                        // Wildcard left as AIR — callers using this helper
                        // must ensure '*' accepts AIR for the multiblock.
                        skipped++;
                        continue;
                    }

                    net.minecraft.block.state.IBlockState state = resolveStructureCell(cell, controllerState);
                    if (state == null) {
                        unresolved++;
                        continue;
                    }
                    if (passivePower && Character.valueOf('P').equals(cell)) {
                        state = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepowerinput"))
                                .getStateFromMeta(0);
                    }
                    world.setBlockState(p, state);
                    if (cell instanceof String) {
                        Map<String, Object> oreCell = new LinkedHashMap<>();
                        oreCell.put("ore", cell);
                        oreCell.put("pos", new int[]{gx, gy, gz});
                        oreCells.add(oreCell);
                    }
                    placed++;
                }
            }
        }

        // for wildcard-structure machines, overlay each '*' cell
        // with either a libVulpes hatch (where the test needs one) or the
        // machine's structure-block (filler) so the validator's
        // getAllowableWildCardBlocks list matches the world state. The
        // placement loop above leaves '*' cells as AIR, which the validator
        // rejects for these machines.
        Map<Character, java.util.List<int[]>> overrideHatchPositions = new LinkedHashMap<>();
        if (wildcardConfig != null) {
            // Build a quick lookup: structure-space cell -> hatch role.
            Map<Long, Character> hatchByCell = new java.util.HashMap<>();
            for (MachineVerbs.HatchOverride ov : wildcardConfig.hatches) {
                hatchByCell.put(packCell(ov.y, ov.z, ov.x), ov.role);
            }

            for (int y = 0; y < dimY; y++) {
                for (int z = 0; z < dimZ; z++) {
                    for (int x = 0; x < dimX; x++) {
                        Object cell = structure[y][z][x];
                        if (!(cell instanceof Character) || (Character) cell != '*') continue;

                        int gx = cx + (ox - x);
                        int gy = cy - y + oy;
                        int gz = cz + (z - oz);
                        BlockPos cellPos = new BlockPos(gx, gy, gz);

                        Character role = hatchByCell.get(packCell(y, z, x));
                        if (role != null) {
                            net.minecraft.block.state.IBlockState hatchState =
                                    resolveStructureCell(role, controllerState);
                            if (hatchState == null) {
                                unresolved++;
                                continue;
                            }
                            if (passivePower && role == 'P') {
                                hatchState = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("libvulpes", "forgepowerinput"))
                                        .getStateFromMeta(0);
                            }
                            world.setBlockState(cellPos, hatchState);
                            overrideHatchPositions
                                    .computeIfAbsent(role, k -> new java.util.ArrayList<>())
                                    .add(new int[]{gx, gy, gz});
                        } else if (wildcardConfig.filler != null) {
                            world.setBlockState(cellPos, wildcardConfig.filler.getDefaultState());
                        } else {
                            // No filler — leave AIR. Validation will likely
                            // fail for this machine, but the caller asked.
                            continue;
                        }
                        placed++;
                    }
                }
            }
        }

        // Scan structure for libVulpes hatch chars and report ALL world
        // positions (some machines have multiple of the same hatch — e.g.
        // ChemicalReactor has two 'L' liquid inputs, ArcFurnace has three
        // 'P' power inputs). Same coord formula as the placement loop above.
        Map<Character, java.util.List<int[]>> hatchPositions = new LinkedHashMap<>();
        for (int y = 0; y < dimY; y++) {
            for (int z = 0; z < dimZ; z++) {
                for (int x = 0; x < dimX; x++) {
                    Object cell = structure[y][z][x];
                    if (!(cell instanceof Character)) continue;
                    char c = (Character) cell;
                    if (c != 'I' && c != 'O' && c != 'P' && c != 'p'
                            && c != 'L' && c != 'l') continue;
                    int gx = cx + (ox - x);
                    int gy = cy - y + oy;
                    int gz = cz + (z - oz);
                    hatchPositions.computeIfAbsent(c, k -> new java.util.ArrayList<>())
                            .add(new int[]{gx, gy, gz});
                }
            }
        }

        // Fold override positions into the response's hatch lists. The scan
        // above won't find these (wildcard cells aren't hatch chars in the
        // structure array), so the override placements have to be merged in
        // explicitly.
        for (Map.Entry<Character, java.util.List<int[]>> entry : overrideHatchPositions.entrySet()) {
            hatchPositions
                    .computeIfAbsent(entry.getKey(), k -> new java.util.ArrayList<>())
                    .addAll(entry.getValue());
        }

        StringBuilder out = new StringBuilder("{");
        out.append("\"ok\":true");
        out.append(",\"controllerPos\":").append(ProbeShared.jsonArray(new int[]{cx, cy, cz}));
        out.append(",\"dimensions\":").append(ProbeShared.jsonArray(new int[]{dimX, dimY, dimZ}));
        out.append(",\"offset\":").append(ProbeShared.jsonArray(new int[]{ox, oy, oz}));
        out.append(",\"boundingBox\":").append(ProbeShared.jsonArray(new int[]{minX, minY, minZ, maxX, maxY, maxZ}));
        out.append(",\"placed\":").append(placed);
        out.append(",\"skipped\":").append(skipped);
        out.append(",\"unresolved\":").append(unresolved);
        out.append(",\"oreCells\":").append(new com.google.gson.Gson().toJson(oreCells));
        // Emit first-position aliases (back-compat) AND full position lists.
        appendHatchPositions(out, hatchPositions, 'I', "inputPos", "inputPositions");
        appendHatchPositions(out, hatchPositions, 'O', "outputPos", "outputPositions");
        appendHatchPositions(out, hatchPositions, 'P', "powerPos", "powerPositions");
        appendHatchPositions(out, hatchPositions, 'p', "powerOutputPos", "powerOutputPositions");
        appendHatchPositions(out, hatchPositions, 'L', "liquidInputPos", "liquidInputPositions");
        appendHatchPositions(out, hatchPositions, 'l', "liquidOutputPos", "liquidOutputPositions");
        out.append('}');
        ProbeShared.send(sender, out.toString());
    }


    private static void appendHatchPositions(StringBuilder out,
                                             Map<Character, java.util.List<int[]>> positions,
                                             char c, String firstKey, String listKey) {
        java.util.List<int[]> list = positions.get(c);
        if (list == null || list.isEmpty()) return;
        out.append(",\"").append(firstKey).append("\":").append(ProbeShared.jsonArray(list.get(0)));
        out.append(",\"").append(listKey).append("\":[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) out.append(',');
            out.append(ProbeShared.jsonArray(list.get(i)));
        }
        out.append(']');
    }

}