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
 * Vs verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class VsVerbs {
    private final TestProbeCommand probe;

    VsVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * The {@code vs} probe family.
     *
     * <p>There is no {@code vs available} verb. It reported whether the server saw the physics
     * substrate installed, for a test deciding between the ship path and a no-substrate fallback —
     * and the substrate is compiled into this jar, so the answer was a constant and the fallback it
     * chose between does not exist. Its callers were three silent {@code Assume} skips on a
     * condition that could never be false; they went with it on 2026-09-22.</p>
     */
    void handleVs(ICommandSender sender, String[] args) {
        if (args.length >= 7 && "mass-with-chunk-reload".equalsIgnoreCase(args[0])) {
            if (!"true".equalsIgnoreCase(args[6]) && !"false".equalsIgnoreCase(args[6])) {
                ProbeShared.send(sender, "{\"error\":\"drop must be true or false\"}");
                return;
            }
            net.minecraft.world.WorldServer world = sender.getServer().getWorld(Integer.parseInt(args[1]));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            try {
                ProbeShared.send(sender, MassReloadProbe.sample(world, java.util.UUID.fromString(args[2]),
                        Integer.parseInt(args[3]), Integer.parseInt(args[4]), Double.parseDouble(args[5]),
                        Boolean.parseBoolean(args[6])));
            } catch (Exception failure) {
                ProbeShared.send(sender, "{\"error\":\"could not prepare mass reload\",\"why\":\""
                        + ProbeShared.escapeJson(failure.toString()) + "\"}");
            }
            return;
        }
        // `mass-drift` and `lifecycle` ARE GONE. Both read counters that production kept for a test —
        // the mass trigger's recompute/drift tallies and a lifecycle recorder registered even outside
        // test mode. Their questions are records in the event log now: `ship_lifecycle` off the bus,
        // `ship_mass_measured` / `ship_mass_compared` from a test mixin at the decision itself.
        // permaload <bool> — whether this test server holds every ship loaded with no player near it.
        // The switch is the test side's, on the server object; reached by name so a released jar,
        // which has no test classes, carries none.
        if (args.length >= 2 && "permaload".equalsIgnoreCase(args[0])) {
            boolean v = Boolean.parseBoolean(args[1]);
            try {
                Class.forName("dev.stannismod.stellurgy.test.trace.ShipLoadHold")
                        .getMethod("set", net.minecraft.server.MinecraftServer.class, boolean.class)
                        .invoke(null, sender.getServer(), v);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no test-side ship load hold: "
                        + ProbeShared.escapeJson(String.valueOf(e)) + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"permanentlyLoaded\":" + v + "}");
            return;
        }
        // `ship-count`, `ship-count-all` and `ships-registered` ARE GONE (2026-10-14), with every
        // other verb that counted or listed a world's ships: a test holds its craft's id from the
        // record of its own assembly, reads how many crafts an act made off the lifecycle records,
        // and leaves the question "how many ships are there" to the shared base's census.
        // strand-blockless-record <dim> <x> <y> <z> — TEST-ONLY fault injection: register a
        // blockless, unloaded ship record, the garbage a hull cut out of a world leaves behind when
        // nothing loaded remains for the destroy pass to walk. `registered` — whether the registry
        // holds THAT record — is read on this call, before any tick: a second probe command is
        // separated from this one by a whole world pass, so a read there would already be
        // post-collection and could not tell a working sweep from a plant that never happened.
        if (args.length >= 5 && "strand-blockless-record".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            String[] planted = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .strandBlocklessRecord(world, new net.minecraft.util.math.BlockPos(
                            ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)));
            if (planted == null) {
                ProbeShared.send(sender, "{\"error\":\"valkyrien skies not available\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"uuid\":\"" + planted[0] + "\""
                    + ",\"registered\":" + Boolean.parseBoolean(planted[1]) + "}");
            return;
        }
        // `empty-nearest-and-look` IS GONE. Its whole subject was the unbounded nearest-ship
        // lookup — it emptied a hull and asked that lookup what it then answered — and the lookup
        // was removed on 2026-09-14: a ship's blocks live in its subspace, so in the world it has a
        // pose and no extent a distance could be measured to. A fault injector outlives its fault
        // only as a way to keep the fault.
        // load-ship <dim> <shipUuid> — force ONE registered ship loaded and physics-enabled (a
        // headless server has no player near a ship to auto-load it). `found:false` = this world
        // registers no such ship; `requested` = a load was queued, false when it was already loaded.
        if (args.length >= 3 && "load-ship".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID ship;
            try {
                ship = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"shipId is not a uuid\"}");
                return;
            }
            int load = dev.stannismod.stellurgy.integration.vs.VSIntegration.loadShip(world, ship);
            ProbeShared.send(sender, "{\"ok\":true,\"found\":" + (load >= 0) + ",\"requested\":" + (load > 0) + "}");
            return;
        }
        // destroy-ship <dim> <shipUuid> — mark ONE registered ship finished, so the substrate
        // collects it on its next tick: a scenario's disposal of the craft it built, keyed on the
        // craft's own id. Its blocks are discarded, not pasted back. `found:false` = this world
        // registers no such ship. The collection is announced as a `DESTROYED` unnaming; the
        // caller links to that, not to this reply.
        if (args.length >= 3 && "destroy-ship".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID ship;
            try {
                ship = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"shipId is not a uuid\"}");
                return;
            }
            boolean found = dev.stannismod.stellurgy.integration.vs.VSIntegration.discardShip(world, ship);
            ProbeShared.send(sender, "{\"ok\":true,\"found\":" + found + "}");
            return;
        }
        // seat-yard <dim> <x> <y> <z> <shipUuid> — how many pilot-seat tiles the ARRIVAL's own seat
        // lookup reaches in the NAMED ship's shipyard (what a crossing does with the ship it created).
        // The form without a uuid, which fell back to the ship nearest (x,y,z), is gone.
        if (args.length >= 6 && "seat-yard".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            double qx = ProbeShared.parseDoubleOr(args[2], 0), qy = ProbeShared.parseDoubleOr(args[3], 0),
                    qz = ProbeShared.parseDoubleOr(args[4], 0);
            java.util.UUID want;
            try {
                want = java.util.UUID.fromString(args[5]);
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"error\":\"bad uuid\"}");
                return;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", true);
            m.put("seats", dev.stannismod.stellurgy.space.CrewTransfer.countSeatsOfShip(
                    world, new net.minecraft.util.math.BlockPos(qx, qy, qz), want));
            m.put("askedShip", want.toString());
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        // deck-spot <dim> id <vsShipId> [at <offX> <offY> <offZ>] — a place on this craft's deck to
        // put something down, as the world point on a cell's floor.
        //
        // The SURVEY form (no `at`) finds a free cell beside the craft's pilot seat: the seat BY
        // IDENTITY (inside the block region of the ship that id names - claims of distinct ships never
        // overlap), and "on the deck" read off the blocks themselves, the cell air and the block under
        // it solid on top. It reads blocks, so it is asked where they are loaded - on the pad, just
        // after assembly - and it answers the cell also as an OFFSET from its block region's corner.
        //
        // The `at` form maps such an offset through the craft's region and transform as they stand
        // now, reading no block and loading no chunk. A crossing re-creates a craft elsewhere in
        // subspace with the same shape, so the offset names the same cell on the new hull. It loads
        // nothing ON PURPOSE. Measured 2026-10-04: a first version that provided a settled craft's
        // shipyard chunks, asked of a craft parked past its cell face, was followed by that craft no
        // longer resolving in its slot by the caller's next command - read as the load waking it and
        // the craft crossing on its own, which was not separately traced.
        if (args.length >= 4 && "deck-spot".equalsIgnoreCase(args[0]) && "id".equalsIgnoreCase(args[2])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            String shipId = args[3];
            net.minecraft.util.math.AxisAlignedBB region =
                    dev.stannismod.stellurgy.integration.vs.VSIntegration.subspaceStayRegion(world, shipId, 0.0);
            if (region == null) {
                ProbeShared.send(sender, "{\"error\":\"ship not loaded\",\"shipId\":\"" + ProbeShared.escapeJson(shipId) + "\"}");
                return;
            }
            // The stay region's min corner is an integer subspace bound after a world-frame round trip
            // (of order 1e7 blocks), so float error puts it a few ULP on either side of that integer.
            // floor thresholds AT the integer and flips lo between two readings of the same hull by one
            // block, breaking the surveyed offset; round thresholds half a block away from it.
            BlockPos lo = new BlockPos(Math.round(region.minX), Math.round(region.minY), Math.round(region.minZ));
            BlockPos hi = new BlockPos(Math.ceil(region.maxX), Math.ceil(region.maxY), Math.ceil(region.maxZ));
            if (args.length >= 8 && "at".equalsIgnoreCase(args[4])) {
                BlockPos cell = lo.add(ProbeShared.parseIntOr(args[5], 0), ProbeShared.parseIntOr(args[6], 0), ProbeShared.parseIntOr(args[7], 0));
                double[] w = dev.stannismod.stellurgy.integration.vs.VSIntegration.toWorldFrameFor(
                        world, shipId, cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5);
                if (w == null) {
                    ProbeShared.send(sender, "{\"error\":\"ship not loaded\",\"shipId\":\"" + ProbeShared.escapeJson(shipId) + "\"}");
                    return;
                }
                // What the deck would read there, without loading anything to read it: whether the
                // cell's chunk is loaded at all, and only then whether its floor is solid.
                boolean loaded = world.isBlockLoaded(cell);
                String floor = !loaded ? "null" : String.valueOf(world.getBlockState(cell.down())
                        .isSideSolid(world, cell.down(), net.minecraft.util.EnumFacing.UP));
                ProbeShared.send(sender, "{\"ok\":true,\"x\":" + w[0] + ",\"y\":" + w[1] + ",\"z\":" + w[2]
                        + ",\"subX\":" + cell.getX() + ",\"subY\":" + cell.getY() + ",\"subZ\":" + cell.getZ()
                        + ",\"cellLoaded\":" + loaded + ",\"floorSolid\":" + floor + "}");
                return;
            }
            BlockPos seatPos = null;
            for (BlockPos p : BlockPos.getAllInBox(lo, hi)) {
                if (world.getTileEntity(p) instanceof dev.stannismod.stellurgy.tile.TilePilotSeat) {
                    seatPos = p.toImmutable();
                    break;
                }
            }
            if (seatPos == null) {
                ProbeShared.send(sender, "{\"error\":\"no loaded pilot seat belongs to that ship\",\"shipId\":\""
                        + ProbeShared.escapeJson(shipId) + "\"}");
                return;
            }
            for (net.minecraft.util.EnumFacing side : net.minecraft.util.EnumFacing.Plane.HORIZONTAL) {
                BlockPos cell = seatPos.offset(side);
                if (!world.isAirBlock(cell)
                        || !world.getBlockState(cell.down()).isSideSolid(world, cell.down(), net.minecraft.util.EnumFacing.UP)) {
                    continue;
                }
                double[] w = dev.stannismod.stellurgy.integration.vs.VSIntegration.toWorldFrameFor(
                        world, shipId, cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5);
                if (w == null) {
                    ProbeShared.send(sender, "{\"error\":\"ship not loaded\",\"shipId\":\"" + ProbeShared.escapeJson(shipId) + "\"}");
                    return;
                }
                ProbeShared.send(sender, "{\"ok\":true,\"x\":" + w[0] + ",\"y\":" + w[1] + ",\"z\":" + w[2]
                        + ",\"subX\":" + cell.getX() + ",\"subY\":" + cell.getY() + ",\"subZ\":" + cell.getZ()
                        + ",\"offX\":" + (cell.getX() - lo.getX()) + ",\"offY\":" + (cell.getY() - lo.getY())
                        + ",\"offZ\":" + (cell.getZ() - lo.getZ()) + ",\"side\":\"" + side.getName() + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"error\":\"no free deck cell beside the pilot seat\",\"seat\":["
                    + seatPos.getX() + "," + seatPos.getY() + "," + seatPos.getZ() + "]}");
            return;
        }
        // ship-uuid <dim> <durableShipId> — the PHYSICS id of the craft whose flight computer carries
        // the durable id <durableShipId>, or null.
        //
        // <p>The craft's durable id IS its physics id (C11 PORT-13), so this answers whether this
        // world's registry holds that craft — the id back when it does, `found:false` and a null id
        // when it does not. Resolved through the registry by id (`registeredShipUuid`), never by
        // distance; a caller that gets null has an arrangement problem it can see, instead of a
        // stranger's ship it cannot. A name that is not a uuid is refused as such.
        if (args.length >= 3 && "ship-uuid".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID named;
            try {
                named = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"not a ship id (a uuid): " + ProbeShared.escapeJson(args[2]) + "\"}");
                return;
            }
            java.util.UUID vsId = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .registeredShipUuid(world, named);
            ProbeShared.send(sender, "{\"ok\":true,\"durableId\":\"" + ProbeShared.escapeJson(args[2]) + "\""
                    + ",\"found\":" + (vsId != null)
                    + ",\"id\":" + (vsId == null ? "null" : "\"" + vsId + "\"") + "}");
            return;
        }
        // ship-name <dim> <x> <y> <z> — the DURABLE ship id carried by the flight computer AT THAT
        // EXACT BLOCK, or null when no computer stands there.
        //
        // <p>The other direction from `ship-uuid`, and the one a caller needs before its craft has
        // ever crossed: the assembler mints the durable id into the computer's NBT, and the reverse
        // index on the physics side is written by the first crossing — so asking "what is this hull's
        // name" through that index answers null for a ship still sitting on its pad. The tile's own
        // NBT is the canonical copy and it is readable immediately.
        //
        // <p>A block address is an identity: it names exactly one tile, unlike "the ship nearest a
        // point". The caller gets that address from `find-seat` (afcX/afcY/afcZ), which it asked by
        // identity in the first place.
        if (args.length >= 5 && "ship-name".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.util.math.BlockPos afcPos = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            world.getChunkProvider().provideChunk(afcPos.getX() >> 4, afcPos.getZ() >> 4);
            TileEntity nameTe = world.getTileEntity(afcPos);
            // The id the computer CARRIES — never minted here: a read that minted one would hand a name to
            // a computer no assembly ever named, and `found:false` is the answer for a computer with none.
            java.util.UUID durable = nameTe instanceof dev.stannismod.stellurgy.tile
                    .TileAdvancedFlightComputer
                    ? ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) nameTe)
                      .shipIdOrNull()
                    : null;
            ProbeShared.send(sender, "{\"ok\":true,\"found\":" + (durable != null)
                    + ",\"shipId\":" + (durable == null ? "null" : "\"" + durable + "\"") + "}");
            return;
        }
        // flight-model <dim> <afcX> <afcY> <afcZ> — what the flight computer at that address holds as
        // its ship's derived flight model: the readout's primitives (masses, the twelve signed
        // authorities DESIGN and LIVE, sustained and burst, the burst endurance), the local field,
        // thrust-to-weight, and the live slice. Keyed on the computer's block address, which names
        // one tile. `found:false` = no flight computer there; `model:null` = one that has not
        // surveyed a hull (not on a ship, or not yet). An infinite figure is sent as null with its
        // own flag, because JSON has no infinity and a bare `Infinity` makes the reply unreadable.
        if (args.length >= 5 && "flight-model".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.util.math.BlockPos afcPos = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            TileEntity afcTe = world.getTileEntity(afcPos);
            java.util.Map<String, Object> info = new java.util.LinkedHashMap<>();
            info.put("ok", true);
            info.put("found", afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer);
            if (!(afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                info.put("model", null);
                ProbeShared.send(sender, ProbeShared.jsonMap(info));
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) afcTe;
            dev.stannismod.stellurgy.ship.control.ShipReadout r = afc.readout();
            info.put("saturated", afc.isDeliveringLessThanAsked());
            info.put("wheelFill", afc.wheelFill());
            info.put("model", r == null ? null : ProbeShared.readoutMap(r));
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        // yard-census <dim> <shipId> — what stands in the named ship's subspace yard: a count per
        // block registry name, the total, and the box the non-air blocks occupy. For telling WHAT a
        // hull is made of when its mass or block count is not what its builder laid.
        if (args.length >= 3 && "yard-census".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID shipUuid;
            try {
                shipUuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"shipId is not a uuid\"}");
                return;
            }
            net.minecraft.util.math.AxisAlignedBB yard = dev.stannismod.stellurgy.integration.vs
                    .VSIntegration.shipyardBoundsOf(world, shipUuid);
            if (yard == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"yard\":null}");
                return;
            }
            java.util.Map<String, Object> counts = new java.util.TreeMap<>();
            int total = 0;
            int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
            int[] hi = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (BlockPos p : BlockPos.getAllInBox(new BlockPos(yard.minX, 0, yard.minZ),
                    new BlockPos(yard.maxX, 255, yard.maxZ))) {
                net.minecraft.block.state.IBlockState st = world.getBlockState(p);
                if (st.getBlock() == net.minecraft.init.Blocks.AIR) {
                    continue;
                }
                String name = String.valueOf(st.getBlock().getRegistryName());
                Object was = counts.get(name);
                counts.put(name, was == null ? 1 : ((Integer) was) + 1);
                total++;
                lo[0] = Math.min(lo[0], p.getX());
                lo[1] = Math.min(lo[1], p.getY());
                lo[2] = Math.min(lo[2], p.getZ());
                hi[0] = Math.max(hi[0], p.getX());
                hi[1] = Math.max(hi[1], p.getY());
                hi[2] = Math.max(hi[2], p.getZ());
            }
            java.util.Map<String, Object> info = new java.util.LinkedHashMap<>();
            info.put("ok", true);
            info.put("total", total);
            info.put("counts", counts);
            info.put("min", total == 0 ? null : lo[0] + "," + lo[1] + "," + lo[2]);
            info.put("max", total == 0 ? null : hi[0] + "," + hi[1] + "," + hi[2]);
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        // flight-model-by-id <dim> <shipId> — the same reply, for the flight computer of the ship
        // named by its physics id, plus that computer's SUBSPACE address (afcX/afcY/afcZ) so a caller
        // holding only the name can go on to address the computer itself. `found:false` = no flight
        // computer resolves for that name here.
        if (args.length >= 3 && ("flight-model-by-id".equalsIgnoreCase(args[0])
                || "flight-model-with-mass-frame-by-id".equalsIgnoreCase(args[0]))) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID shipUuid;
            try {
                shipUuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"shipId is not a uuid\"}");
                return;
            }
            BlockPos afcPos = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .flightComputerOf(world, shipUuid);
            TileEntity afcTe = afcPos == null ? null : world.getTileEntity(afcPos);
            java.util.Map<String, Object> info = new java.util.LinkedHashMap<>();
            info.put("ok", true);
            boolean found = afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
            info.put("found", found);
            if (!found) {
                info.put("model", null);
                ProbeShared.send(sender, ProbeShared.jsonMap(info));
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) afcTe;
            info.put("afcX", afcPos.getX());
            info.put("afcY", afcPos.getY());
            info.put("afcZ", afcPos.getZ());
            dev.stannismod.stellurgy.ship.control.ShipReadout r = afc.readout();
            info.put("saturated", afc.isDeliveringLessThanAsked());
            info.put("wheelFill", afc.wheelFill());
            info.put("model", r == null ? null : ProbeShared.readoutMap(r));
            if ("flight-model-with-mass-frame-by-id".equalsIgnoreCase(args[0])) {
                dev.stannismod.stellurgy.ship.mass.ShipMassFrame measured =
                        new dev.stannismod.stellurgy.integration.vs.FlightComputerMassSource(world).massFrame(shipUuid);
                info.put("measuredMass", measured == null ? null : ProbeShared.massFrameMap(measured));
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        // actuators <dim> <shipId> — every device aboard the ship named by its physics id that can push
        // or turn it, from the same survey its flight computer builds the model from: the block
        // address (SUBSPACE), the device's own index within the block, whether it is SUSTAINED (a
        // motor) or runs on a momentum budget (a wheel), its maximum force or torque vector (N, N·m,
        // ship frame) and whether it WORKS right now. `survey:false` = the ship could not be surveyed
        // here (not loaded, or not a ship); an empty list beside `survey:true` is a hull with nothing
        // aboard that pushes.
        if (args.length >= 3 && "actuators".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID shipUuid;
            try {
                shipUuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"shipId is not a uuid\"}");
                return;
            }
            dev.stannismod.stellurgy.integration.vs.HullSurvey survey =
                    dev.stannismod.stellurgy.integration.vs.HullSurvey.ofShip(world, shipUuid);
            if (survey == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"survey\":false,\"actuators\":[]}");
                return;
            }
            java.util.Set<dev.stannismod.stellurgy.ship.control.ActuatorId> working = new java.util.HashSet<>();
            for (dev.stannismod.stellurgy.ship.control.Actuator a : survey.live()) {
                working.add(a.id());
            }
            StringBuilder out = new StringBuilder("{\"ok\":true,\"survey\":true,\"actuators\":[");
            boolean first = true;
            for (dev.stannismod.stellurgy.ship.control.Actuator a : survey.design()) {
                if (!first) out.append(',');
                first = false;
                org.joml.Vector3dc f = a.maxForce();
                org.joml.Vector3dc t = a.maxTorque();
                out.append("{\"x\":").append(a.id().x()).append(",\"y\":").append(a.id().y())
                        .append(",\"z\":").append(a.id().z()).append(",\"index\":").append(a.id().index())
                        .append(",\"sustained\":").append(a.isSustained())
                        .append(",\"working\":").append(working.contains(a.id()))
                        .append(",\"forceX\":").append(f.x()).append(",\"forceY\":").append(f.y())
                        .append(",\"forceZ\":").append(f.z())
                        .append(",\"torqueX\":").append(t.x()).append(",\"torqueY\":").append(t.y())
                        .append(",\"torqueZ\":").append(t.z()).append('}');
            }
            ProbeShared.send(sender, out.append("]}").toString());
            return;
        }
        // stow <dim> <x> <y> <z> <item> <count> — put up to <count> of <item> into the inventory of the
        // block at that address (a SUBSPACE one for a block aboard a ship), through its item-handler
        // capability, as a player loading a hold would. Answers how many went in (`stowed`) and the
        // stack of that item the block now holds in total (`held`); `inventory:false` = the block
        // there has no inventory to stow into.
        if (args.length >= 7 && "stow".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            BlockPos at = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[5]));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\"" + ProbeShared.escapeJson(args[5]) + "\"}");
                return;
            }
            TileEntity holdTe = world.getTileEntity(at);
            net.minecraftforge.items.IItemHandler handler = holdTe == null ? null
                    : holdTe.getCapability(net.minecraftforge.items.CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
            if (handler == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"inventory\":false,\"stowed\":0,\"held\":0}");
                return;
            }
            int left = ProbeShared.parseIntOr(args[6], 0);
            int stowed = 0;
            for (int slot = 0; slot < handler.getSlots() && left > 0; slot++) {
                int batch = Math.min(left, item.getItemStackLimit(new net.minecraft.item.ItemStack(item)));
                net.minecraft.item.ItemStack rest = handler.insertItem(slot,
                        new net.minecraft.item.ItemStack(item, batch), false);
                int went = batch - rest.getCount();
                stowed += went;
                left -= went;
            }
            holdTe.markDirty();
            int held = 0;
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                net.minecraft.item.ItemStack s = handler.getStackInSlot(slot);
                if (!s.isEmpty() && s.getItem() == item) {
                    held += s.getCount();
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"inventory\":true,\"stowed\":" + stowed + ",\"held\":" + held + "}");
            return;
        }
        // ship-info <dim> id <shipId> — the ship report keyed on the ship's own IDENTITY. There is
        // no distance term to be wrong about: the ship may be anywhere, and an id naming nothing
        // loaded here answers managed:false, which is a loud arrangement failure rather than a
        // quiet description of somebody else's ship.
        if (args.length >= 4 && "ship-info".equalsIgnoreCase(args[0])
                && "id".equalsIgnoreCase(args[2])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            String shipId = args[3];
            double[] s = dev.stannismod.stellurgy.integration.vs.VSIntegration.shipStateById(
                    world, shipId);
            if (s == null) {
                ProbeShared.send(sender, "{\"managed\":false,\"id\":\"" + shipId + "\"}");
                return;
            }
            double[] omega = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .shipAngularVelocityById(world, shipId);
            int[] gates = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .shipPhysicsGatesById(world, shipId);
            java.util.Map<String, Object> info = shipInfoMap(shipId, s, omega, gates);
            // WHAT THE HULL IS MADE OF, beside where it is. A pose answers "the craft is here" and
            // says nothing about whether anything of it is; a loaded craft with no blocks is a
            // registry remnant that answers position lookups exactly like a real one. Every reader
            // of this verb already prints the reply, so putting the count here is what makes a whole
            // tier's logs carry it. Added 2026-09-16, after a body over a deck was refused by
            // containment and nothing in the reply could say whether the craft was empty.
            info.put("blocks", blockCountOf(world, shipId));
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        // THE POSITIONAL `ship-info <dim> <x> <y> <z>` IS GONE, removed 2026-09-14.
        //
        // It answered with the loaded ship NEAREST the query point, and that is not a question about
        // a ship: a ship's blocks live in its subspace, so in the world it has a pose and no extent
        // for a distance to be measured to. Unbounded it could not fail, and so could not warn; the
        // `maxDist` that was offered as a mitigation is a threshold on the same meaningless number,
        // and it is a full 3-D distance, so a bound sized against how far apart two craft are BUILT
        // says nothing about how far one of them then CLIMBS.
        //
        // Ask `ship-info <dim> id <shipUuid>` instead. A diagnostic of the form "did my craft end up
        // where I put it" resolves the craft by id FIRST and reads its pose second; there is no
        // other order in which the answer means anything.
        // to-world <dim> <x> <y> <z> <subX> <subY> <subZ> — map a SUBSPACE point of the ship whose
        // grown world AABB contains (x,y,z) through THIS side's (the server's) transform. Paired
        // with the client-side skew statics it measures cross-side pose divergence: the same
        // subspace point mapped by each side's own transform.
        // managed-by <dim> <x> <y> <z> — the REGISTERED ship whose subspace claim manages the block
        // at that position, or none. The same question production asks when it decides that a block
        // is part of a ship at all (a gun or a sensor looking for the hull it is bolted to), so a
        // scenario that places a block into a ship's yard can read back whether it landed on THAT
        // hull, rather than inferring it from how large the coordinate is.
        if (args.length >= 5 && "managed-by".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            String owner = dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(
                    world, new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)));
            ProbeShared.send(sender, "{\"ok\":true,\"managed\":" + (owner != null)
                    + ",\"shipId\":" + (owner == null ? "null" : "\"" + ProbeShared.escapeJson(owner) + "\"") + "}");
            return;
        }
        // ship-contains <dim> <shipId> <x> <y> <z> — whether the NAMED loaded ship's grown world box
        // contains that point: the containment test production's aboard decision makes, asked of one
        // craft. It answers about that craft only — never which, or how many, others contain it.
        if (args.length >= 6 && "ship-contains".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            boolean contains = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .shipIdsAt(world, ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0),
                            ProbeShared.parseDoubleOr(args[5], 0))
                    .contains(args[2]);
            ProbeShared.send(sender, "{\"ok\":true,\"ship\":\"" + ProbeShared.escapeJson(args[2]) + "\",\"contains\":" + contains + "}");
            return;
        }
        // ship-bounds <dim> <shipId> — the NAMED ship's world bounds, ungrown: the extent a sensor
        // measures a hull's range to. `known:false` with no box for an id this world's registry does
        // not know.
        if (args.length >= 3 && "ship-bounds".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID uuid;
            try {
                uuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAShipId) {
                ProbeShared.send(sender, ProbeShared.jsonError("not a ship id: " + args[2]));
                return;
            }
            net.minecraft.util.math.AxisAlignedBB box =
                    dev.stannismod.stellurgy.integration.vs.VSIntegration.shipWorldBoundsOf(world, uuid);
            ProbeShared.send(sender, "{\"ok\":true,\"ship\":\"" + ProbeShared.escapeJson(args[2]) + "\",\"known\":" + (box != null)
                    + (box == null ? "" : ",\"minX\":" + box.minX + ",\"minY\":" + box.minY + ",\"minZ\":" + box.minZ
                                          + ",\"maxX\":" + box.maxX + ",\"maxY\":" + box.maxY + ",\"maxZ\":" + box.maxZ)
                    + "}");
            return;
        }
        // ship-registered <dim> <shipUuid> — whether this world's ship registry holds the NAMED ship,
        // loaded or not. A pure read: unlike `ship-uuid`, it resolves nothing and loads nothing.
        if (args.length >= 3 && "ship-registered".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID ship;
            try {
                ship = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"shipId is not a uuid\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"ship\":\"" + ship + "\",\"registered\":"
                    + dev.stannismod.stellurgy.integration.vs.VSIntegration.isShipRegistered(world, ship) + "}");
            return;
        }
        // to-world <dim> id <shipId> <subX> <subY> <subZ> — a subspace point of the NAMED ship in
        // world coordinates. The positional form, which mapped through the first ship containing a
        // point, is gone.
        boolean toWorldById = args.length >= 7 && "to-world".equalsIgnoreCase(args[0])
                && "id".equalsIgnoreCase(args[2]);
        if (toWorldById) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.List<String> ids = java.util.Collections.singletonList(args[3]);
            int sub = 4;
            double[] w = dev.stannismod.stellurgy.integration.vs.VSIntegration.toWorldFrameFor(
                    world, ids.get(0), ProbeShared.parseDoubleOr(args[sub], 0), ProbeShared.parseDoubleOr(args[sub + 1], 0),
                    ProbeShared.parseDoubleOr(args[sub + 2], 0));
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"ship not loaded\",\"shipId\":\"" + ids.get(0) + "\"}");
                return;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", true);
            m.put("shipId", ids.get(0));
            m.put("worldX", w[0]);
            m.put("worldY", w[1]);
            m.put("worldZ", w[2]);
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        if (args.length == 7 && "to-ship".equalsIgnoreCase(args[0]) && "id".equalsIgnoreCase(args[2])) {
            int dimension;
            double x, y, z;
            try {
                dimension = Integer.parseInt(args[1]);
                x = Double.parseDouble(args[4]);
                y = Double.parseDouble(args[5]);
                z = Double.parseDouble(args[6]);
            } catch (NumberFormatException invalid) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"invalid dimension or world coordinate\"}");
                return;
            }
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"nonfinite world coordinate\"}");
                return;
            }
            net.minecraft.world.WorldServer world = vsWorld(sender, dimension);
            if (world == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"world not loaded\"}");
                return;
            }
            double[] point = dev.stannismod.stellurgy.integration.vs.VSIntegration.toShipFrameFor(world, args[3], x, y, z);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", point != null);
            result.put("shipId", args[3]);
            if (point == null) {
                result.put("error", "ship not loaded");
            } else {
                result.put("subX", point[0]);
                result.put("subY", point[1]);
                result.put("subZ", point[2]);
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(result));
            return;
        }
        // ship-repack <dim> id <shipId> <sx> <sy> <sz> <dstX> <dstY> <dstZ>
        //   — the per-ship "crossing":
        // snapshot the ship's subspace SHIPYARD blocks (+TileEntities) via StorageChunk, deregister
        // the ship, paste the blocks at (dstX,dstY,dstZ), and re-assemble them into a fresh VS ship.
        // Proves a VS ship + its linked-TE state survive a pack/paste round-trip and re-VS. Any
        // EntityDummy within 8 blocks of the source is carried to the destination.
        //
        // The caller says which craft it means; the source coordinates are only WHERE, for the riders
        // and the log. (A positional form, which cut whatever craft was nearest, is gone.)
        boolean repackById = args.length >= 10 && "ship-repack".equalsIgnoreCase(args[0])
                && "id".equalsIgnoreCase(args[2]);
        if (repackById) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID repackShip;
            try {
                repackShip = java.util.UUID.fromString(args[3]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"ship-repack id needs a well-formed uuid\"}");
                return;
            }
            int a = 4;
            double sx = ProbeShared.parseDoubleOr(args[a], 0), sy = ProbeShared.parseDoubleOr(args[a + 1], 0),
                    sz = ProbeShared.parseDoubleOr(args[a + 2], 0);
            int dstX = ProbeShared.parseIntOr(args[a + 3], 0), dstY = ProbeShared.parseIntOr(args[a + 4], 0),
                    dstZ = ProbeShared.parseIntOr(args[a + 5], 0);
            net.minecraft.util.math.AxisAlignedBB repackYard = dev.stannismod.stellurgy.integration.vs
                    .VSIntegration.shipyardBoundsOf(world, repackShip);
            if (repackYard == null) {
                ProbeShared.send(sender, "{\"error\":\"no such ship loaded here\",\"shipId\":\"" + repackShip + "\"}");
                return;
            }
            try {
                // Aboard dummies sit at the ship's VISIBLE position; capture them before the crossing.
                java.util.List<dev.stannismod.stellurgy.entity.EntityDummy> riders =
                        world.getEntitiesWithinAABB(dev.stannismod.stellurgy.entity.EntityDummy.class,
                                new net.minecraft.util.math.AxisAlignedBB(
                                        sx - 8, sy - 8, sz - 8, sx + 8, sy + 8, sz + 8));
                // Production crossing recipe (same world here; VSIntegration.crossShip supports cross-world).
                dev.stannismod.stellurgy.integration.vs.VSIntegration.CrossResult res =
                        dev.stannismod.stellurgy.integration.vs.VSIntegration.crossShip(
                                world, sx, sy, sz, repackShip, world, dstX, dstY, dstZ);
                net.minecraft.util.math.BlockPos anchor = res.anchor;
                boolean anchorSolid = res.ok();
                if (anchorSolid) {
                    for (dev.stannismod.stellurgy.entity.EntityDummy d : riders) {
                        d.setPositionAndUpdate(anchor.getX() + 0.5, anchor.getY() + 1.0, anchor.getZ() + 0.5);
                    }
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("ok", anchorSolid);
                m.put("minShipY", res.minShipY);
                m.put("maxShipY", res.maxShipY);
                m.put("anchorX", anchor == null ? -1 : anchor.getX());
                m.put("anchorY", anchor == null ? -1 : anchor.getY());
                m.put("anchorZ", anchor == null ? -1 : anchor.getZ());
                m.put("anchorSolid", anchorSolid);
                m.put("refusal", res.refusal);
                // The identity the craft came out under. A crossing keeps it where it can, so this is
                // usually the SAME uuid it went in with - which is exactly why a caller must be given
                // it rather than left to look up whatever ship now sits at the destination.
                m.put("shipUuid", res.shipUuid == null ? null : res.shipUuid.toString());
                m.put("ridersCarried", riders.size());
                ProbeShared.send(sender, ProbeShared.jsonMap(m));
            } catch (Throwable t) {
                ProbeShared.send(sender, "{\"error\":\"repack-failed\",\"ex\":\"" + t.getClass().getSimpleName() + "\"}");
            }
            return;
        }
        // teleport-ship-by-id <dim> <shipId> <dstX> <dstY> <dstZ> — the same rigid teleport, aimed at
        // ONE craft by identity. The positional form below resolves "whichever registered ship is
        // nearest the source point", which is exact only while the world holds one candidate — and a
        // scenario that teleports a ship is by definition one whose ship does not stay where it was.
        // The riders it carries are still gathered around the ship's CURRENT pose, because being
        // aboard is a spatial fact and not an identity one. The pose the write lands is exact in its
        // transform (block placement, frames, fields: all read through the matrix and all measured
        // to hold), but the transform's POS FIELD is not the dst you passed once physics resumes:
        // the solver re-anchors it onto the craft's centre of mass, a matrix-neutral
        // re-parameterisation that moves only the reported pos. Compute destinations through
        // to-world/to-ship, never by mixing a pos read from before the resume with matrix reads
        // after it.
        if (args.length >= 6 && "teleport-ship-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID uuid;
            try {
                uuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"shipId is not a uuid\"}");
                return;
            }
            // The REGISTERED pose, so this works for a ship nobody is standing near: the riders are
            // gathered around where the ship actually is, not around where the caller guesses.
            double[] before = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .registeredShipPoses(world).get(uuid);
            if (before == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"no registered ship with that id\"}");
                return;
            }
            double dstX = ProbeShared.parseDoubleOr(args[3], 0), dstY = ProbeShared.parseDoubleOr(args[4], 0),
                    dstZ = ProbeShared.parseDoubleOr(args[5], 0);
            // Through PRODUCTION's own rider-carrying teleport, not a copy of it. This verb used to
            // gather EntityDummy inside a fixed 8-block box around the ship's pose and shift them by
            // the delta itself — the same recipe production carried, minus the seated player, so a
            // probe teleport and a crossing could carry different sets and only the crossing's was
            // ever fixed. The anchor it takes is a BlockPos, and the ship's current pose is the one
            // point a caller can always name for a craft it has just looked up by identity. A body
            // standing on a deck is the deck's to carry, through the pose that now stands.
            boolean ok = new dev.stannismod.stellurgy.space.VSShipCrossingOps()
                    .teleportShipAndItsMounts(world, uuid, before[0], before[1], before[2],
                            dstX, dstY, dstZ);
            ProbeShared.send(sender, "{\"ok\":" + ok
                    + ",\"fromX\":" + before[0] + ",\"fromY\":" + before[1]
                    + ",\"fromZ\":" + before[2] + "}");
            return;
        }
        // unpark-by-id <dim> <shipId> — re-enable physics on the ship NAMED by shipId, after a
        // teleport that left it parked. The identity-keyed twin of `unpark` below: a ship that has
        // just been moved is precisely the one a position lookup is least able to find.
        if (args.length >= 3 && "unpark-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            try {
                boolean ok = dev.stannismod.stellurgy.integration.vs.VSIntegration.unparkShip(
                        world, java.util.UUID.fromString(args[2]));
                ProbeShared.send(sender, "{\"ok\":" + ok + "}");
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"shipId is not a uuid\"}");
            }
            return;
        }
        // break-subspace-block <dim> id <shipId> <subX> <subY> <subZ> — remove the block at a
        // craft's own SUBSPACE address, the frame `find-seat`'s afc* fields answer in: a ship's
        // blocks live in its claimed chunks at exactly these addresses, so this is how a test
        // removes one block of a live craft — e.g. a flight computer whose every-tick physics
        // re-enable must not survive an arrangement that parks the craft. Refuses unless the
        // block at that address belongs to the NAMED craft: a wrong coordinate must not punch a
        // hole in the world or in a neighbour's hull.
        if (args.length >= 7 && "break-subspace-block".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            if (!"id".equalsIgnoreCase(args[2])) {
                ProbeShared.send(sender, "{\"error\":\"break-subspace-block needs <dim> id <uuid> <x> <y> <z>\"}");
                return;
            }
            java.util.UUID shipUuid;
            try {
                shipUuid = java.util.UUID.fromString(args[3]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"shipId is not a uuid\"}");
                return;
            }
            net.minecraft.util.math.BlockPos at = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[4], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[5], Integer.MIN_VALUE),
                    ProbeShared.parseIntOr(args[6], Integer.MIN_VALUE));
            String owner = dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(world, at);
            if (!shipUuid.toString().equals(owner)) {
                // null (no claim owns the address) and a stranger's id are the same refusal:
                // neither block is the named craft's, and breaking either would act on
                // something the caller never named.
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"the addressed subspace block is not this craft's\",\"owner\":"
                        + (owner == null ? "null" : "\"" + ProbeShared.escapeJson(owner) + "\"") + "}");
                return;
            }
            net.minecraft.block.state.IBlockState was = world.getBlockState(at);
            if (was.getBlock().isAir(was, world, at)) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"nothing to break: the addressed block is air\"}");
                return;
            }
            boolean hadTile = world.getTileEntity(at) != null;
            world.setBlockToAir(at);
            ProbeShared.send(sender, "{\"ok\":true,\"removed\":\""
                    + ProbeShared.escapeJson(String.valueOf(was.getBlock().getRegistryName()))
                    + "\",\"hadTile\":" + hadTile + "}");
            return;
        }
        // The positional `teleport-ship` and `unpark` ARE GONE: each moved "the ship nearest to
        // (x,y,z)". Their `-by-id` forms are the verbs.
        // push-ship-by-id <dim> <shipId> <vx> <vy> <vz> — set the linear-velocity setpoint
        // (blocks/second) of the ship NAMED by shipId.
        if (args.length >= 6 && "push-ship-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            boolean pushed = dev.stannismod.stellurgy.integration.vs.VSIntegration.pushShipById(
                    world, args[2],
                    ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0), ProbeShared.parseDoubleOr(args[5], 0));
            ProbeShared.send(sender, "{\"pushed\":" + pushed + "}");
            return;
        }
        // spin-ship-by-id <dim> <shipId> <wx> <wy> <wz> — TEST-ONLY: set the angular velocity (rad/s)
        // of the ship NAMED by shipId directly, bypassing the controller, to spin it to a fully
        // inverted attitude via free physics.
        if (args.length >= 6 && "spin-ship-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            boolean spun = dev.stannismod.stellurgy.integration.vs.VSIntegration.spinShipById(
                    world, args[2],
                    ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0), ProbeShared.parseDoubleOr(args[5], 0));
            ProbeShared.send(sender, "{\"spun\":" + spun + "}");
            return;
        }
        // force-vel-by-id <dim> <shipId> <vx> <vy> <vz> — command a world-frame velocity on the ship
        // NAMED by shipId, realized as FORCE by the per-physics-tick controller on that ship's own
        // flight computer (the working flight path; a velocity setpoint alone does nothing).
        //
        // The command lands on THAT computer's own probe channel, not on a JVM-wide static — which is
        // what these three verbs used to write, so a command aimed at one ship went on flying every
        // other ship in the world. Both halves of the address are reported (`shipFound`,
        // `afcResolved`) because a miss must not read as an arrangement that happened, and a ship
        // without a flight computer has nothing to realize a force with.
        if (args.length >= 6 && "force-vel-by-id".equalsIgnoreCase(args[0])) {
            probeCommandVelocity(sender, args, new double[]{ProbeShared.parseDoubleOr(args[3], 0),
                    ProbeShared.parseDoubleOr(args[4], 0), ProbeShared.parseDoubleOr(args[5], 0)}, null);
            return;
        }
        // force-vel-pose-by-id <dim> <shipId> <vx> <vy> <vz> <qw> <qx> <qy> <qz> — `force-vel-by-id` while
        // the same command HOLDS an attitude: the one command the controller already flies when it holds
        // a pose while hovering, with a velocity in place of the zero. `force-vel-by-id` drops any
        // attitude, so a craft driven by it at a commanded roll is left free to turn under its own thrust.
        if (args.length >= 10 && "force-vel-pose-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    probeTargetComputer(sender, world, args[2]);
            if (afc == null) {
                return;
            }
            afc.probeCommand = dev.stannismod.stellurgy.ship.control.FlightCommand.of(
                    new double[]{ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0), ProbeShared.parseDoubleOr(args[5], 0)},
                    null,
                    new double[]{ProbeShared.parseDoubleOr(args[6], 0), ProbeShared.parseDoubleOr(args[7], 0), ProbeShared.parseDoubleOr(args[8], 0),
                            ProbeShared.parseDoubleOr(args[9], 0)});
            ProbeShared.send(sender, "{\"commanded\":true,\"shipFound\":true,\"afcResolved\":true}");
            return;
        }
        if (args.length >= 6 && "force-spin-by-id".equalsIgnoreCase(args[0])) {
            double[] angularVelocity = new double[3];
            try {
                for (int axis = 0; axis < angularVelocity.length; axis++) {
                    angularVelocity[axis] = Double.parseDouble(args[3 + axis]);
                    if (!Double.isFinite(angularVelocity[axis])) throw new NumberFormatException();
                }
            } catch (NumberFormatException invalidVelocity) {
                ProbeShared.send(sender, "{\"error\":\"angular velocity components must be finite numbers\"}");
                return;
            }
            // A zero linear target would command a hover; this diagnostic leaves translation uncommanded.
            probeCommandVelocity(sender, args, null, angularVelocity);
            return;
        }
        // force-rot-by-id <dim> <shipId> <wx> <wy> <wz> — command a world-frame angular velocity
        // (rad/s) on the ship NAMED by shipId, realized as TORQUE by the same controller; linear is
        // zeroed so the ship hovers in place while it rotates.
        if (args.length >= 6 && "force-rot-by-id".equalsIgnoreCase(args[0])) {
            probeCommandVelocity(sender, args, new double[]{0, 0, 0},
                    new double[]{ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0),
                            ProbeShared.parseDoubleOr(args[5], 0)});
            return;
        }
        // point-by-id <dim> <shipId> <qw> <qx> <qy> <qz> — hold a target attitude (quaternion) on the
        // ship NAMED by shipId via torque, hovering. This is the attitude-hold interface Free Flight
        // drives.
        if (args.length >= 7 && "point-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    probeTargetComputer(sender, world, args[2]);
            if (afc == null) {
                return;
            }
            afc.commandProbeAttitude(ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0),
                    ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0));
            ProbeShared.send(sender, "{\"commanded\":true,\"shipFound\":true,\"afcResolved\":true}");
            return;
        }
        // force-clear-by-id <dim> <shipId> — hand the named ship's flight computer back to its own
        // pilot channels. A probe command is per-tile now, so it dies with the tile rather than
        // outliving the JVM — but a scenario that hands the same ship to a pilot afterwards must say
        // so, and `cleared` reports whether anything was actually in force.
        if (args.length >= 3 && "force-clear-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    probeTargetComputer(sender, world, args[2]);
            if (afc == null) {
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"afcResolved\":true,\"cleared\":" + afc.clearProbeCommand() + "}");
            return;
        }
        // ff-cruise-by-id <dim> <shipId> <forward> <right> <up> — command the CRUISE of the ship named by
        // shipId: the body-frame setpoint (blocks/s) Flight Assist holds, which is the thing that
        // outlives a pilot. This is how an arrangement puts a deck in motion with NOBODY at the controls
        // — the state production itself flies an unmanned ship on — rather than through an input, which
        // a riderless seat correctly clears every tick.
        // ff-cruise-read-by-id <dim> <shipId> — the READ-ONLY twin of `ff-cruise-by-id`.
        //
        // The cruise setpoint is the thing that outlives a pilot, so it is a state a scenario
        // routinely needs to ASK about: did the climb leave one behind, did a crossing carry it,
        // is the craft under way or merely drifting. Until this verb existed the only way to see
        // it was to SET it and read the reply — an observation that destroys what it observes, so
        // a test could establish the cruise was zero only by making it zero.
        //
        // `velY` off `ship-info` is not a substitute and must not be read as one: that is the
        // hull's actual velocity, which lags the setpoint, is opposed by drag and station-keeping,
        // and is zero for a whole moment after a crossing rebuilds the body while the setpoint is
        // very much alive.
        //
        // ABSENCE IS A VALUE HERE, and it is emitted as `null` rather than as 0: a zero cruise is
        // the commonest REAL answer there is (it means hover), so a zero standing in for "no
        // computer resolved" would be indistinguishable from the mechanic working. A consumer
        // parsing a number gets NaN and propagates it; one reading `afcResolved` gets the truth.
        if (args.length >= 3 && "ff-cruise-read-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer readWorld =
                    vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (readWorld == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false,\"error\":\"world not loaded\""
                        + ",\"cruiseForward\":null,\"cruiseRight\":null,\"cruiseUp\":null}");
                return;
            }
            java.util.UUID readShip;
            try {
                readShip = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false,\"error\":\"shipId is not a uuid\""
                        + ",\"cruiseForward\":null,\"cruiseRight\":null,\"cruiseUp\":null}");
                return;
            }
            BlockPos readAfc = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .flightComputerOf(readWorld, readShip);
            TileEntity readTe = readAfc == null ? null : readWorld.getTileEntity(readAfc);
            if (!(readTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false"
                        + ",\"cruiseForward\":null,\"cruiseRight\":null,\"cruiseUp\":null}");
                return;
            }
            double[] held = ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) readTe)
                    .commandedCruise();
            ProbeShared.send(sender, "{\"ok\":true,\"afcResolved\":true,\"cruiseForward\":" + held[0]
                    + ",\"cruiseRight\":" + held[1] + ",\"cruiseUp\":" + held[2] + "}");
            return;
        }
        if (args.length >= 6 && "ff-cruise-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID cruiseShip;
            try {
                cruiseShip = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false,\"error\":\"shipId is not a uuid\"}");
                return;
            }
            BlockPos cruiseAfc = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .flightComputerOf(world, cruiseShip);
            TileEntity cruiseTe = cruiseAfc == null ? null : world.getTileEntity(cruiseAfc);
            if (!(cruiseTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer cruiseComputer =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) cruiseTe;
            cruiseComputer.commandCruise(ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0),
                    ProbeShared.parseDoubleOr(args[5], 0));
            double[] set = cruiseComputer.commandedCruise();
            ProbeShared.send(sender, "{\"ok\":true,\"afcResolved\":true,\"cruiseForward\":" + set[0]
                    + ",\"cruiseRight\":" + set[1] + ",\"cruiseUp\":" + set[2] + "}");
            return;
        }
        // ff-cruise-at <dim> <x> <y> <z> <forward> <right> <up> — as `ff-cruise-by-id`, but addressing
        // the flight computer AT THAT EXACT BLOCK rather than through the ship that carries it.
        //
        // It exists because a tier-2 ship has TWO identities and they are not interchangeable: the VS
        // ship uuid, which `ff-cruise-by-id` resolves, and the DURABLE ship id the space ledger is
        // keyed by, which is what a caller working from `space find-afc` or `space ledger-get` holds.
        // Handing the second to the first-keyed verb resolves nothing and answers afcResolved:false.
        // A block position is not a proximity guess — it names one tile — so this is still identity
        // addressing, reached by ledger id -> `find-afc` -> that computer's own position.
        if (args.length >= 8 && "ff-cruise-at".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            BlockPos at = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 0));
            world.getChunkProvider().provideChunk(at.getX() >> 4, at.getZ() >> 4);
            TileEntity atTe = world.getTileEntity(at);
            if (!(atTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer atAfc =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) atTe;
            atAfc.commandCruise(ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0),
                    ProbeShared.parseDoubleOr(args[7], 0));
            double[] atSet = atAfc.commandedCruise();
            ProbeShared.send(sender, "{\"ok\":true,\"afcResolved\":true,\"cruiseForward\":" + atSet[0]
                    + ",\"cruiseRight\":" + atSet[1] + ",\"cruiseUp\":" + atSet[2] + "}");
            return;
        }
        // phys-diag <dim> <shipId> <afcX> <afcY> <afcZ> — why a ship is or is not responding to its own
        // flight controller, as the gates the physics loop actually applies rather than an inference:
        //  - physicsReady / physicsEnabled / hasChunkCache: the three conjuncts VSWorldPhysicsLoop
        //    selects a ship by. Any false one means the ship's physics never runs at all.
        //  - controllers: how many force controllers VS has collected for this ship. Zero means the
        //    physics runs but this ship's flight computer was never registered as one.
        //  - controllerTicks: how many times THIS computer's controller has actually been invoked.
        //    Rising while the ship does not move is a different defect from stuck at zero.
        // The three readings need opposite fixes, which is why they are separate fields.
        if (args.length >= 6 && "phys-diag".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            int[] gates = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .shipPhysicsGatesById(world, args[2]);
            BlockPos diagAt = new BlockPos(ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0),
                    ProbeShared.parseIntOr(args[5], 0));
            world.getChunkProvider().provideChunk(diagAt.getX() >> 4, diagAt.getZ() >> 4);
            TileEntity diagTe = world.getTileEntity(diagAt);
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer diagAfc =
                    diagTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer
                            ? (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) diagTe : null;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("shipFound", gates != null);
            if (gates != null) {
                m.put("physicsReady", gates[0] == 1);
                m.put("physicsEnabled", gates[1] == 1);
                m.put("hasChunkCache", gates[2] == 1);
                m.put("controllers", gates[3]);
            }
            m.put("afcResolved", diagAfc != null);
            if (diagAfc != null) {
                // WHICH tile object answered. Two consecutive reads that disagree mean the tile is
                // being reconstructed between them, and then a command written by one call cannot be
                // observed by the next — a fact that would otherwise read as "the command had no
                // effect". Identity, not equality: two TileEntity instances of the same block at the
                // same position are equal in every way that matters except the one that matters here.
                m.put("afcIdentity", System.identityHashCode(diagAfc));
                m.put("controllerTicks", diagAfc.controllerTicks);
                // Each command read once: the parts reported beside each other are one command's.
                dev.stannismod.stellurgy.ship.control.FlightCommand probeCmd = diagAfc.probeCommand;
                dev.stannismod.stellurgy.ship.control.FlightCommand flightCmd = diagAfc.flightCommand;
                double[] probeVel = probeCmd == null ? null : probeCmd.velocity();
                double[] pilotVel = flightCmd == null ? null : flightCmd.velocity();
                double[] pilotAtt = flightCmd == null ? null : flightCmd.attitude();
                double[] pilotAngVel = flightCmd == null ? null : flightCmd.angularVelocity();
                m.put("probeActive", probeCmd != null);
                m.put("probeVel", probeVel == null ? "null" : probeVel[0] + "," + probeVel[1] + "," + probeVel[2]);
                m.put("pilotCmdVel", pilotVel == null ? "null" : pilotVel[0] + "," + pilotVel[1] + "," + pilotVel[2]);
                // The ANGULAR channel, beside the linear one it has always been reported without.
                // MOTION-2: a hold is a mode and not the law, so "is an attitude target published at
                // all?" is a question about the craft's behaviour and not an implementation detail —
                // and until this line it could not be asked from a test at any tier. A `null` here is
                // the contract-conforming answer for a craft with no hold engaged; a quaternion means
                // something is steering it.
                m.put("pilotCmdAtt", pilotAtt == null ? "null"
                        : pilotAtt[0] + "," + pilotAtt[1] + "," + pilotAtt[2] + "," + pilotAtt[3]);
                m.put("pilotCmdAngVel", pilotAngVel == null ? "null"
                        : pilotAngVel[0] + "," + pilotAngVel[1] + "," + pilotAngVel[2]);
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        // physics-steps-by-id <dim> <shipId> — the PHYSICS clock of the ship named by shipId: how many
        // physics steps have reached its flight computer's controller (`tick`), and the seconds each
        // step simulates (`stepSeconds`). The physics loop runs on its own thread at its own rate, so a
        // quantity it integrates is measured per step, never per game tick: how many steps fall in a
        // game tick depends on how loaded each thread is. Reads only - it neither enables the ship's
        // physics nor loads anything, so a ship whose physics is off answers a clock that stands still.
        if (args.length >= 3 && "physics-steps-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID stepsOf;
            try {
                stepsOf = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"afcResolved\":false,\"error\":\"shipId is not a uuid\"}");
                return;
            }
            BlockPos stepsAt = dev.stannismod.stellurgy.integration.vs.VSIntegration.flightComputerOf(world, stepsOf);
            TileEntity stepsTe = stepsAt == null ? null : world.getTileEntity(stepsAt);
            if (!(stepsTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"afcResolved\":false}");
                return;
            }
            ProbeShared.send(sender, "{\"afcResolved\":true,\"tick\":"
                    + ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) stepsTe).controllerTicks
                    + ",\"stepSeconds\":"
                    + dev.stannismod.stellurgy.integration.vs.VSIntegration.simulatedSecondsPerTick()
                    + "}");
            return;
        }
        // force-vel-at <dim> <x> <y> <z> <vx> <vy> <vz> — as `force-vel-by-id`, but addressing the
        // flight computer AT THAT EXACT BLOCK (the durable-id bridge `ff-cruise-at` documents).
        if (args.length >= 8 && "force-vel-at".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            BlockPos velAt = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 0));
            world.getChunkProvider().provideChunk(velAt.getX() >> 4, velAt.getZ() >> 4);
            TileEntity velTe = world.getTileEntity(velAt);
            if (!(velTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"commanded\":false,\"afcResolved\":false}");
                return;
            }
            ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) velTe).commandProbeVelocity(
                    new double[]{ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0),
                            ProbeShared.parseDoubleOr(args[7], 0)}, null);
            ProbeShared.send(sender, "{\"commanded\":true,\"afcResolved\":true}");
            return;
        }
        // point-at <dim> <x> <y> <z> <qw> <qx> <qy> <qz> — as `point-by-id`, but addressing the flight
        // computer AT THAT EXACT BLOCK. The same two-identities bridge `ff-cruise-at` exists for: a
        // caller holding the space ledger's DURABLE ship id cannot feed it to a verb that resolves a
        // VS ship uuid, and `space find-afc <dim> <durableId>` hands back this position.
        if (args.length >= 9 && "point-at".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            BlockPos pointAt = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    ProbeShared.parseIntOr(args[4], 0));
            world.getChunkProvider().provideChunk(pointAt.getX() >> 4, pointAt.getZ() >> 4);
            TileEntity pointTe = world.getTileEntity(pointAt);
            if (!(pointTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"commanded\":false,\"afcResolved\":false}");
                return;
            }
            ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) pointTe).commandProbeAttitude(
                    ProbeShared.parseDoubleOr(args[5], 0), ProbeShared.parseDoubleOr(args[6], 0),
                    ProbeShared.parseDoubleOr(args[7], 0), ProbeShared.parseDoubleOr(args[8], 0));
            ProbeShared.send(sender, "{\"commanded\":true,\"afcResolved\":true}");
            return;
        }
        // ff-input-by-id <dim> <shipId> [<fwd> <vert> <strafe> <yaw> <pitch> <roll>] — set (or, with the
        // axes omitted, CLEAR) the Free Flight input of the flight computer on the ship NAMED by
        // shipId. This is the per-tile `pilotInput` a real seated pilot's control packet writes.
        //
        // Keyed by IDENTITY, and that is the whole point of the verb. It replaced a JVM-global static
        // that every ship on the server shared, and the first cut of the replacement addressed the ship
        // by POSITION — which inherits `shipyardBoundsAt`'s own documented hazard: the position-keyed
        // box answers for whatever craft is nearest with no distance bound, so on a shared harness the
        // scan finds a stranger's flight computer and writes to it. That returns success and moves the
        // wrong ship, which is a FLAKE GENERATOR rather than a bug you can see. Same ruling the
        // production crossing path got: resolve the ship you mean, never the nearest one.
        //
        // Reports `afcResolved` and the resulting `input` state, both load-bearing: a miss must not read
        // as an arrangement that happened. A ship whose blocks are cut (a crossing) loses this input
        // with its tile — which is what a real pilot's client papers over by re-sending every tick, so a
        // test that needs input on the far side re-issues it there.
        // fa-by-id <dim> <shipUuid> <bool> — set Flight Assist on the flight computer of the ship
        // NAMED by that uuid, and report whether it resolved. FA is the unmanned mode switch: with it
        // on an unpiloted craft keeps executing the setting its pilot left, with it off the craft is
        // released and falls. Addressed by identity, never by position, because a world under test
        // may hold a second craft and a positional answer there is plausible and wrong.
        // motion-go-to-ship-by-id <dim> <shipId> <targetShipId> / motion-hold-ship-by-id <dim> <shipId>
        // <targetShipId> <range> / motion-go-to-surface-by-id <dim> <shipId> <surfaceDim> <x> <z> — hand
        // the motion slot of the flight computer of the ship NAMED by its physics id a GO_TO a ship, a
        // HOLD within range of one, or a GO_TO a point of a planet's surface, through production's own
        // entry. What the craft then does is its guidance's, on its own ticks; this verb flies nothing.
        // `afcResolved:false` = no computer for that name here; a target id that is not a uuid is refused
        // before anything is issued (`error`).
        // motion-read-by-id <dim> <shipId> — what that slot holds: `state` (EMPTY / ACTIVE / REFUSED),
        // `kind`, `refusal`, `arrived` and `leg` (TO_THE_TARGET / CLIMB_TO_SPACE / INTO_THE_SHELL / JUMP /
        // WAITING_FOR_THE_TARGET: which link of the way to its target the craft is on), each `null` where it does not
        // apply, and `target` as the intent names it. Every form answers `worldTick`, the craft's world clock at the moment of the
        // reply — the clock the craft's own records are stamped on.
        boolean motionGoToShip = args.length >= 4 && "motion-go-to-ship-by-id".equalsIgnoreCase(args[0]);
        boolean motionHoldShip = args.length >= 5 && "motion-hold-ship-by-id".equalsIgnoreCase(args[0]);
        boolean motionGoToSurface = args.length >= 6 && "motion-go-to-surface-by-id".equalsIgnoreCase(args[0]);
        boolean motionGoToOrbit = args.length >= 4 && "motion-go-to-orbit-by-id".equalsIgnoreCase(args[0]);
        boolean motionRead = args.length >= 3 && "motion-read-by-id".equalsIgnoreCase(args[0]);
        if (motionGoToShip || motionHoldShip || motionGoToSurface || motionGoToOrbit || motionRead) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID shipUuid;
            try {
                shipUuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAnIdentity) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false,\"error\":\"shipId is not a uuid\"}");
                return;
            }
            BlockPos afcPos = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .flightComputerOf(world, shipUuid);
            TileEntity te = afcPos == null ? null : world.getTileEntity(afcPos);
            if (!(te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te;
            if (motionGoToOrbit) {
                afc.issueMotion(dev.stannismod.stellurgy.ship.guidance.MotionIntent.goTo(
                        dev.stannismod.stellurgy.ship.guidance.GuidanceTarget.orbit(Integer.parseInt(args[3]))));
            } else if (motionGoToSurface) {
                afc.issueMotion(dev.stannismod.stellurgy.ship.guidance.MotionIntent.goTo(
                        dev.stannismod.stellurgy.ship.guidance.GuidanceTarget.surface(
                                ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE), ProbeShared.parseDoubleOr(args[4], 0),
                                ProbeShared.parseDoubleOr(args[5], 0))));
            } else if (!motionRead) {
                java.util.UUID targetShip;
                try {
                    targetShip = java.util.UUID.fromString(args[3]);
                } catch (IllegalArgumentException notAnIdentity) {
                    ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":true,\"error\":\"targetShipId is not a uuid\"}");
                    return;
                }
                dev.stannismod.stellurgy.ship.guidance.GuidanceTarget target =
                        dev.stannismod.stellurgy.ship.guidance.GuidanceTarget.ship(targetShip);
                afc.issueMotion(motionGoToShip
                        ? dev.stannismod.stellurgy.ship.guidance.MotionIntent.goTo(target)
                        : dev.stannismod.stellurgy.ship.guidance.MotionIntent.hold(target,
                        ProbeShared.parseDoubleOr(args[4], 0)));
            }
            dev.stannismod.stellurgy.ship.guidance.MotionSlot.Reading held = afc.motionReading();
            java.util.Map<String, Object> info = new java.util.LinkedHashMap<>();
            info.put("ok", true);
            info.put("afcResolved", true);
            info.put("state", held.state().name());
            info.put("kind", held.intent() == null ? null : held.intent().kind().name());
            info.put("target", held.intent() == null ? null : held.intent().target().toString());
            info.put("refusal", held.refusal() == null ? null : held.refusal().name());
            info.put("declinedBy", held.declinedBy());
            info.put("advisoriesGoneThrough", held.advisoriesGoneThrough());
            info.put("arrived", held.intent() == null ? null : held.arrived());
            info.put("leg", held.leg() == null ? null : held.leg().name());
            info.put("worldTick", world.getTotalWorldTime());
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if (args.length >= 4 && "fa-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID shipUuid;
            try {
                shipUuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAnIdentity) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false,\"error\":\"shipId is not a uuid\"}");
                return;
            }
            BlockPos afcPos = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .flightComputerOf(world, shipUuid);
            TileEntity te = afcPos == null ? null : world.getTileEntity(afcPos);
            if (!(te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te;
            afc.setFlightAssistEnabled(Boolean.parseBoolean(args[3]));
            ProbeShared.send(sender, "{\"ok\":true,\"afcResolved\":true,\"flightAssist\":"
                    + afc.isFlightAssistEnabled() + "}");
            return;
        }
        if (args.length >= 3 && "ff-input-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID shipUuid;
            try {
                shipUuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException e) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false,\"error\":\"shipId is not a uuid\"}");
                return;
            }
            BlockPos afcPos = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .flightComputerOf(world, shipUuid);
            TileEntity te = afcPos == null ? null : world.getTileEntity(afcPos);
            if (!(te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te;
            if (args.length >= 9) {
                afc.setPilotInput(new dev.stannismod.stellurgy.api.FreeFlightInput(
                        (float) ProbeShared.parseDoubleOr(args[3], 0), (float) ProbeShared.parseDoubleOr(args[4], 0),
                        (float) ProbeShared.parseDoubleOr(args[5], 0), (float) ProbeShared.parseDoubleOr(args[6], 0),
                        (float) ProbeShared.parseDoubleOr(args[7], 0), (float) ProbeShared.parseDoubleOr(args[8], 0),
                        0f, false));
            } else {
                afc.setPilotInput(null);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"afcResolved\":true,\"input\":\""
                    + (afc.pilotInput != null ? "SET" : "null") + "\",\"afcX\":" + afcPos.getX()
                    + ",\"afcY\":" + afcPos.getY() + ",\"afcZ\":" + afcPos.getZ() + "}");
            return;
        }
        // seat-input-by-id <dim> <shipId> <fwd> <vert> <strafe> <yaw> <pitch> <roll> — the same
        // seat->AFC drive, aimed at ONE craft by identity (the unaddressed form, which took the
        // first pilot seat the world listed, is gone). The computer is resolved from the ship, then the
        // SEAT LINKED TO THAT COMPUTER — so the seat->AFC hop this verb exists to exercise is still
        // the thing under test, rather than being short-circuited by the lookup.
        if (args.length >= 9 && "seat-input-by-id".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer target =
                    probeTargetComputer(sender, world, args[2]);
            if (target == null) {
                return;
            }
            dev.stannismod.stellurgy.tile.TilePilotSeat seat = null;
            for (TileEntity te : world.loadedTileEntityList) {
                if (te instanceof dev.stannismod.stellurgy.tile.TilePilotSeat
                        && target.getPos().equals(((dev.stannismod.stellurgy.tile.TilePilotSeat) te)
                        .getFlightComputerPos())) {
                    seat = (dev.stannismod.stellurgy.tile.TilePilotSeat) te;
                    break;
                }
            }
            if (seat == null) {
                BlockPos ap = target.getPos();
                ProbeShared.send(sender, "{\"seatFound\":false,\"shipFound\":true,\"afcResolved\":true"
                        + ",\"afcX\":" + ap.getX() + ",\"afcY\":" + ap.getY()
                        + ",\"afcZ\":" + ap.getZ() + "}");
                return;
            }
            probeApplySeatInput(sender, seat, args, 3);
            return;
        }
        // arrival-trace - the crosser's own census of the last arrival: why its re-seat stopped, what
        // its cut took, and what already sat in the departure's lane. Read-only, no waits. The
        // position-writer timeline around the crossing is not here: it is in the server's ordered
        // event log (`pos_jump`, `mount`, `dismount`, ...), read by the test through its own reader.
        if (args.length >= 1 && "arrival-trace".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem census = probe.space.liveStack();
            if (census == null) {
                ProbeShared.send(sender, "{\"error\":\"production ledger not live\"}");
                return;
            }
            dev.stannismod.stellurgy.space.VSShipCrosser crosser = census.crosser;
            ProbeShared.send(sender, "{\"ok\":true"
                    // Why the crosser's last re-seat did NOT seat everyone, in the re-seat's own words: whether a
                    // ship claims the arrival point, how many seat tiles the scan reached, and per seat
                    // the three things the match discriminates on. Empty means the last re-seat seated
                    // everyone - it is cleared on success, so "" is a real answer, not a missing one.
                    // The arrival re-seat has no other voice: it gives up SILENTLY (only the DEPARTURE
                    // boarding leg logs on exhaustion), so without this a failed arrival re-seat leaves
                    // nothing behind at all.
                    + ",\"reseatBlock\":\"" + crosser.lastReseatBlock() + "\""
                    // What the last arrival CUT was about to take. The re-seat block says where the
                    // placement stopped; this says whether the hull it is placing people on is even
                    // the one that jumped. The cut runs once, long before a stalled arrival speaks,
                    // so it has no other witness.
                    + ",\"arrivalCut\":\"" + crosser.lastArrivalCut() + "\""
                    // ...and what was already parked in the lane the last DEPARTURE took. A lane
                    // holding two ships is visible at the arrival; which of them got there first is
                    // only visible here.
                    + ",\"departLane\":\"" + crosser.lastDepartLane() + "\""
                    + "}");
            return;
        }
        // seat-mount <dim> id <shipUuid> — spawn the pilot seat's dummy mount of the NAMED ship and
        // return its entity id, so a test bot can `player mount-entity <id>` and become the ship's
        // pilot. Mirrors BlockPilotSeat.onBlockActivated server-side (the bot cannot right-click a ship
        // block). The bare form, which took the first loaded seat of the world, is gone.
        if (args.length >= 4 && "seat-mount".equalsIgnoreCase(args[0]) && "id".equalsIgnoreCase(args[2])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.List<dev.stannismod.stellurgy.tile.TilePilotSeat> seats =
                    new java.util.ArrayList<>();
            for (TileEntity te : world.loadedTileEntityList) {
                if (te instanceof dev.stannismod.stellurgy.tile.TilePilotSeat) {
                    seats.add((dev.stannismod.stellurgy.tile.TilePilotSeat) te);
                }
            }
            String wantShipId = null;
            // seat-mount <dim> id <shipUuid> — the only form there is, because it is the only one
            // that NAMES a craft. A `near <x> <y> <z> [maxDist]` form stood here until 2026-09-14
            // and resolved through a nearest-ship lookup: a caller that meant one particular hull
            // was trusting a distance to a thing that has no extent in the world. The seat is
            // matched through the ship's own chunk CLAIM on its registry record
            // (shipIdOfBlock), so the seat found belongs to that hull or none is
            // returned.
            wantShipId = args[3];
            dev.stannismod.stellurgy.tile.TilePilotSeat seat = null;
            for (dev.stannismod.stellurgy.tile.TilePilotSeat candidate : seats) {
                if (wantShipId.equals(dev.stannismod.stellurgy.integration.vs.VSIntegration
                        .shipIdOfBlock(world, candidate.getPos()))) {
                    seat = candidate;
                    break;
                }
            }
            if (seat == null) {
                ProbeShared.send(sender, "{\"seatFound\":false,\"wantedShip\":\"" + wantShipId + "\"}");
                return;
            }
            BlockPos sp = seat.getPos();
            // One seat - one dummy: reuse the seat's existing bound mount (mirrors the
            // BlockPilotSeat right-click recipe), spawn only when none exists.
            dev.stannismod.stellurgy.entity.EntityDummy dummy =
                    dev.stannismod.stellurgy.block.BlockPilotSeat.boundDummyAt(world, sp);
            boolean reused = dummy != null;
            if (dummy == null) {
                dummy = new dev.stannismod.stellurgy.entity.EntityDummy(
                        world, sp.getX() + 0.5, sp.getY() + 0.2, sp.getZ() + 0.5);
                dummy.setSeatPos(sp); // bind to the seat so the client resolves it despite VS subspace
                // The third copy of the declined-spawn trap; see seat-mount-at. `spawnEntity` loads
                // no chunk and answers false, and a seat block lives in the ship's subspace shipyard.
                world.getChunkProvider().provideChunk(sp.getX() >> 4, sp.getZ() >> 4);
                if (!world.spawnEntity(dummy)) {
                    ProbeShared.send(sender, "{\"error\":\"world declined the dummy spawn\",\"seat\":\""
                            + sp.getX() + "," + sp.getY() + "," + sp.getZ() + "\"}");
                    return;
                }
            }
            ProbeShared.send(sender, "{\"seatFound\":true,\"dummyId\":" + dummy.getEntityId()
                    + ",\"reused\":" + reused
                    + ",\"seatX\":" + sp.getX() + ",\"seatY\":" + sp.getY() + ",\"seatZ\":" + sp.getZ() + "}");
            return;
        }
        // seat-mount-at <dim> <sx> <sy> <sz> — like seat-mount, but bind the dummy to an EXPLICIT (subspace)
        // seat position instead of scanning loadedTileEntityList. Used by the crew-transit e2e, whose ship
        // sits in a pool cell where a loadedTileEntityList scan is unreliable (the seat pos comes from
        // transit-setup-piloted, which force-loaded the shipyard to find it).
        if (args.length >= 5 && "seat-mount-at".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            BlockPos sp = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            // One seat - one dummy: reuse before spawning, exactly like seat-mount above.
            dev.stannismod.stellurgy.entity.EntityDummy dummy =
                    dev.stannismod.stellurgy.block.BlockPilotSeat.boundDummyAt(world, sp);
            boolean reused = dummy != null;
            boolean spawned = true;
            if (dummy == null) {
                dummy = new dev.stannismod.stellurgy.entity.EntityDummy(
                        world, sp.getX() + 0.5, sp.getY() + 0.2, sp.getZ() + 0.5);
                dummy.setSeatPos(sp); // EntityDummy.onUpdate glues it to the seat's live world position next tick
                // LOAD THE CHUNK, then believe the world's answer. `World.spawnEntity` returns FALSE
                // and adds NOTHING when the target chunk is not loaded - it does not load one - and a
                // seat block lives in the ship's own SUBSPACE shipyard, which is exactly the region
                // nothing keeps resident. Without this the probe answered ok:true holding an entity
                // object the world had declined: it has an id, `mount-entity` will happily seat a
                // player on it, and the client is never told about an entity that is not in the
                // world. Same trap as the crossing's cargo spawn (fixed 2026-09-06).
                world.getChunkProvider().provideChunk(sp.getX() >> 4, sp.getZ() >> 4);
                spawned = world.spawnEntity(dummy);
            }
            if (!spawned) {
                ProbeShared.send(sender, "{\"error\":\"world declined the dummy spawn\",\"seat\":\""
                        + sp.getX() + "," + sp.getY() + "," + sp.getZ() + "\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dummyId\":" + dummy.getEntityId()
                    + ",\"reused\":" + reused + "}");
            return;
        }
        // seat-occupy <dim> <x> <y> <z> — occupy the pilot seat at the given block with a spawned
        // NON-PLAYER rider (an armor stand: no AI, no mob living-update side effects — a pig was
        // observed silently self-dismounting within ~2s), so a client test can arrange the "seat
        // already taken" refusal without a second bot. Reuses the seat's bound dummy per the
        // one-seat-one-dummy rule. Returns the occupant's display name (what the refusal message
        // shows the clicking player).
        if (args.length >= 5 && "seat-occupy".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            BlockPos sp = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            dev.stannismod.stellurgy.entity.EntityDummy dummy =
                    dev.stannismod.stellurgy.block.BlockPilotSeat.boundDummyAt(world, sp);
            if (dummy == null) {
                dummy = new dev.stannismod.stellurgy.entity.EntityDummy(
                        world, sp.getX() + 0.5, sp.getY() + 0.2, sp.getZ() + 0.5);
                dummy.setSeatPos(sp);
                // The same declined-spawn trap as seat-mount-at above, in the copy that was made of
                // it: `spawnEntity` loads no chunk and answers false, and a seat block is in the
                // ship's own subspace shipyard. An occupant nobody can see is worse here than there,
                // because this verb exists to make a REFUSAL happen and would report the refusal
                // arranged while the seat stood empty.
                world.getChunkProvider().provideChunk(sp.getX() >> 4, sp.getZ() >> 4);
                if (!world.spawnEntity(dummy)) {
                    ProbeShared.send(sender, "{\"error\":\"world declined the dummy spawn\",\"seat\":\""
                            + sp.getX() + "," + sp.getY() + "," + sp.getZ() + "\"}");
                    return;
                }
            }
            if (!dummy.getPassengers().isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"seat already occupied\"}");
                return;
            }
            net.minecraft.entity.item.EntityArmorStand occupant =
                    new net.minecraft.entity.item.EntityArmorStand(world);
            occupant.setPosition(sp.getX() + 0.5, sp.getY() + 0.2, sp.getZ() + 0.5);
            boolean spawned = world.spawnEntity(occupant);
            boolean mounted = occupant.startRiding(dummy, true);
            ProbeShared.send(sender, "{\"ok\":true,\"dummyId\":" + dummy.getEntityId()
                    + ",\"occupantId\":" + occupant.getEntityId()
                    // The DURABLE identity. An entity id is reassigned when its chunk reloads — which
                    // is what happens to a seat whose only player logs out and back in — so a test
                    // that recognises the occupant by id later finds a stranger with his name.
                    + ",\"occupantUuid\":\"" + occupant.getUniqueID() + "\""
                    + ",\"spawned\":" + spawned
                    + ",\"mounted\":" + mounted
                    + ",\"passengers\":" + dummy.getPassengers().size()
                    + ",\"occupantName\":\"" + occupant.getName() + "\"}");
            return;
        }
        // mount-tracking <dim> — server truth about whether a seated player is still being SENT his
        // own mount. A client that loses its vehicle dismounts the rider on the next tick, and that
        // is invisible from the server's own entity state (which stays mounted) and ambiguous from
        // the client's (which reports only the consequence). This reports the cause: is the rider in
        // the mount's tracking set, and how far has the mount's published tracking anchor fallen
        // behind the rider it is supposed to be co-located with.
        //
        // "anchorLagX"/"anchorLagZ" are the exact quantity vanilla's visibility test compares against
        // its range: rider position minus encodedPos. encodedPos is republished only on a gated tick,
        // so on a fast platform the lag grows until the mount leaves its own box and is destroyed
        // client-side. Per axis, because that test is per axis and ignores Y entirely.
        if (args.length >= 2 && "mount-tracking".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.entity.player.EntityPlayerMP rider = null;
            for (net.minecraft.entity.player.EntityPlayer p : world.playerEntities) {
                if (p instanceof net.minecraft.entity.player.EntityPlayerMP
                        && p.getRidingEntity() instanceof dev.stannismod.stellurgy.entity.EntityDummy) {
                    rider = (net.minecraft.entity.player.EntityPlayerMP) p;
                    break;
                }
            }
            if (rider == null) {
                ProbeShared.send(sender, "{\"seatedRider\":false}");
                return;
            }
            net.minecraft.entity.Entity mount = rider.getRidingEntity();
            boolean riderTracks = world.getEntityTracker().getTrackingPlayers(mount).contains(rider);
            int trackingCount = world.getEntityTracker().getTrackingPlayers(mount).size();
            String anchor = "";
            try {
                java.lang.reflect.Field entriesField = null;
                for (java.lang.reflect.Field f
                        : net.minecraft.entity.EntityTracker.class.getDeclaredFields()) {
                    if (java.util.Set.class.isAssignableFrom(f.getType())) {
                        entriesField = f;
                        break;
                    }
                }
                if (entriesField != null) {
                    entriesField.setAccessible(true);
                    java.lang.reflect.Field te = net.minecraft.entity.EntityTrackerEntry.class
                            .getDeclaredField("trackedEntity");
                    java.lang.reflect.Field ex = net.minecraft.entity.EntityTrackerEntry.class
                            .getDeclaredField("encodedPosX");
                    java.lang.reflect.Field ez = net.minecraft.entity.EntityTrackerEntry.class
                            .getDeclaredField("encodedPosZ");
                    te.setAccessible(true);
                    ex.setAccessible(true);
                    ez.setAccessible(true);
                    for (Object e : (java.util.Set<?>) entriesField.get(world.getEntityTracker())) {
                        if (te.get(e) != mount) {
                            continue;
                        }
                        double ax = ((Long) ex.get(e)) / 4096.0D;
                        double az = ((Long) ez.get(e)) / 4096.0D;
                        anchor = ",\"anchorLagX\":" + Math.abs(rider.posX - ax)
                                + ",\"anchorLagZ\":" + Math.abs(rider.posZ - az);
                        break;
                    }
                }
            } catch (Exception e) {
                anchor = ",\"anchorLagError\":\"" + e.getClass().getSimpleName() + "\"";
            }
            ProbeShared.send(sender, "{\"seatedRider\":true,\"mountId\":" + mount.getEntityId()
                    + ",\"riderTracks\":" + riderTracks
                    + ",\"trackingCount\":" + trackingCount
                    + ",\"mountDead\":" + mount.isDead
                    + anchor + "}");
            return;
        }
        // seat-status <dim> <x> <y> <z> — server truth about the seat's bound dummy: its id and its
        // passengers (id + class), so a test can verify an arranged occupancy actually holds.
        // "boundCount" is the number of dummies in the WHOLE world bound to this seat block — the
        // one-seat-one-dummy invariant's direct witness (boundDummyAt alone returns the first match
        // and cannot see a duplicate).
        // "dummyYaw"/"dummyPitch" are the mount's own rotation. A seat dummy is glued to a ship that
        // turns, so anything reading the mount for a DIRECTION (where the nose points) reads these;
        // they are reported beside the ship's attitude the caller can fetch from `vs ship-info`, so a
        // test can hold the two against each other.
        if (args.length >= 5 && "seat-status".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            BlockPos sp = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            int boundCount = 0;
            for (net.minecraft.entity.Entity e : world.loadedEntityList) {
                if (e instanceof dev.stannismod.stellurgy.entity.EntityDummy && !e.isDead
                        && sp.equals(((dev.stannismod.stellurgy.entity.EntityDummy) e).getSeatPos())) {
                    boundCount++;
                }
            }
            dev.stannismod.stellurgy.entity.EntityDummy dummy =
                    dev.stannismod.stellurgy.block.BlockPilotSeat.boundDummyAt(world, sp);
            if (dummy == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"dummyFound\":false,\"boundCount\":" + boundCount + "}");
                return;
            }
            StringBuilder sb = new StringBuilder("{\"ok\":true,\"dummyFound\":true,\"dummyId\":")
                    .append(dummy.getEntityId())
                    .append(",\"boundCount\":").append(boundCount)
                    .append(",\"dummyYaw\":").append(dummy.rotationYaw)
                    .append(",\"dummyPitch\":").append(dummy.rotationPitch)
                    .append(",\"passengers\":[");
            boolean firstP = true;
            for (net.minecraft.entity.Entity p : dummy.getPassengers()) {
                if (!firstP) {
                    sb.append(',');
                }
                firstP = false;
                sb.append("{\"id\":").append(p.getEntityId())
                        .append(",\"uuid\":\"").append(p.getUniqueID()).append('"')
                        .append(",\"class\":\"").append(p.getClass().getSimpleName())
                        .append("\",\"name\":\"").append(ProbeShared.escapeJson(p.getName())).append("\"}");
            }
            sb.append("]}");
            ProbeShared.send(sender, sb.toString());
            return;
        }
        // seat-link <dim> <sx> <sy> <sz> <ax> <ay> <az> — link the pilot seat at (sx,sy,sz) to a flight computer
        // at (ax,ay,az) WITHOUT assembling anything. This reproduces the state a FAILED assembly leaves behind:
        // the assembler links the seat before the physics mod confirms the spawn, so a rejected spawn leaves a
        // linked seat on a craft that is not a ship. There is no other way to arrange that deterministically —
        // making a real assembly fail means building a flood escape big enough to blow the size cap.
        if (args.length >= 8 && "seat-link".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.util.math.BlockPos seatPos = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            net.minecraft.util.math.BlockPos afcPos = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[5], 0), ProbeShared.parseIntOr(args[6], 0), ProbeShared.parseIntOr(args[7], 0));
            TileEntity seatTile = world.getTileEntity(seatPos);
            if (!(seatTile instanceof dev.stannismod.stellurgy.tile.TilePilotSeat)) {
                ProbeShared.send(sender, "{\"error\":\"no pilot seat at that position\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TilePilotSeat linkSeat =
                    (dev.stannismod.stellurgy.tile.TilePilotSeat) seatTile;
            linkSeat.linkToFlightComputer(afcPos);
            ProbeShared.send(sender, "{\"ok\":true,\"linked\":" + linkSeat.isLinked()
                    + ",\"managedByShip\":" + linkSeat.isManagedByShip(world) + "}");
            return;
        }
        // find-seat <dim> id <uuid> | find-seat <dim> <x> <y> <z> — after an async ship assembly completes,
        // locate the ship's pilot seat in its (force-loaded) subspace shipyard and report the seat's SUBSPACE
        // pos + the ship's WORLD pos, so a crew test can seat a bot deterministically.
        //
        // PREFER THE ID FORM, and the positional one is kept only for callers that genuinely do not know
        // which ship they mean. The positional form resolves the yard through shipyardBoundsAt, whose own
        // contract is "whatever craft is nearest that point": exact while the world holds one candidate and
        // silently wrong the moment it holds two. The transit fixtures make two the ORDINARY case — every
        // transit-setup-* call binds its origin cell to the same pool slot (a fresh cell controller's binding
        // map is empty, so it always takes the first slot dim) and every scenario builds at the same anchor
        // in it, so the Nth scenario shares a dimension with N-1 predecessors' leavings.
        //
        // Measured 2026-08-12, twice in two independent client boots: six scenarios of one transit class
        // failing as {"ok":true,"seatFound":false} and "the subspace shipyard [...] holds no blocks", with
        // the SAME yard box printed in both runs while the slot dim differed — i.e. this lookup kept
        // answering with the FIRST ship ever assembled in that dimension, whose yard is empty because its
        // jump carried the blocks away, while the ship the caller had just built sat in another yard.
        if (args.length >= 4 && "find-seat".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            boolean seatById = "id".equalsIgnoreCase(args[2]);
            if (!seatById) {
                ProbeShared.send(sender, "{\"error\":\"find-seat needs <dim> id <uuid>; the positional form is gone\"}");
                return;
            }
            java.util.UUID seatShipUuid = null;
            if (seatById) {
                try {
                    seatShipUuid = java.util.UUID.fromString(args[3]);
                } catch (IllegalArgumentException notAUuid) {
                    ProbeShared.send(sender, "{\"error\":\"find-seat id needs a well-formed uuid\"}");
                    return;
                }
            }
            net.minecraft.util.math.AxisAlignedBB yard = dev.stannismod.stellurgy.integration.vs
                    .VSIntegration.shipyardBoundsOf(world, seatShipUuid);
            net.minecraft.util.math.BlockPos seatSub = ProbeShared.pilotSeatInYard(world, yard);
            // The bot's spawn point: the SEAT's live world position (keyed by its subspace block - the world
            // anchor is not a managed block, so getShipWorldPosition/getSeatWorldPosition need the subspace pos).
            double[] shipWorld = seatSub == null ? null
                    : dev.stannismod.stellurgy.integration.vs.VSIntegration.getSeatWorldPosition(world, seatSub);
            StringBuilder sb = new StringBuilder("{\"ok\":true");
            if (seatSub != null) {
                sb.append(",\"seatFound\":true,\"seatX\":").append(seatSub.getX())
                        .append(",\"seatY\":").append(seatSub.getY()).append(",\"seatZ\":").append(seatSub.getZ());
                // The linked flight computer's SUBSPACE pos (seat pos + stored offset), so a test
                // can target the computer block itself (e.g. break it) without geometry guesswork.
                net.minecraft.tileentity.TileEntity seatTe = world.getTileEntity(seatSub);
                if (seatTe instanceof dev.stannismod.stellurgy.tile.TilePilotSeat) {
                    net.minecraft.util.math.BlockPos afcSub =
                            ((dev.stannismod.stellurgy.tile.TilePilotSeat) seatTe).getFlightComputerPos();
                    if (afcSub != null) {
                        sb.append(",\"afcX\":").append(afcSub.getX())
                                .append(",\"afcY\":").append(afcSub.getY())
                                .append(",\"afcZ\":").append(afcSub.getZ());
                    }
                }
            } else {
                sb.append(",\"seatFound\":false");
            }
            // The BOX that was searched, on every reply. A `seatFound:false` is otherwise one word
            // for three different worlds: the ship resolved no chunk claim at all (yard null), the
            // claim is there but its blocks have not been written into the subspace yet (a yard with
            // a plausible box and nothing in it), or the craft genuinely carries no pilot seat. A
            // caller retrying this verb cannot tell which of those it is waiting out, and the first
            // two are arrangement faults that look exactly like the third.
            if (yard == null) {
                sb.append(",\"yard\":null");
            } else {
                sb.append(",\"yard\":[").append((int) yard.minX).append(',').append((int) yard.minZ)
                        .append(',').append((int) yard.maxX).append(',').append((int) yard.maxZ)
                        .append(']');
            }
            if (shipWorld != null) {
                sb.append(",\"shipWorldX\":").append(shipWorld[0])
                        .append(",\"shipWorldY\":").append(shipWorld[1])
                        .append(",\"shipWorldZ\":").append(shipWorld[2]);
            }
            // The craft's own POSE — the transform position of the ship managing the seat's block —
            // read through the same production call the ship-side satellite release resolves its
            // place by, so a test's expected standing point and the release's actual input are one
            // quantity, not two readings of it. Absent when no ship manages the seat (a loose seat).
            if (seatSub != null) {
                double[] pose = dev.stannismod.stellurgy.integration.vs.VSIntegration
                        .getShipWorldPosition(world, seatSub);
                if (pose != null) {
                    sb.append(",\"poseX\":").append(pose[0])
                            .append(",\"poseY\":").append(pose[1])
                            .append(",\"poseZ\":").append(pose[2]);
                }
            }
            sb.append("}");
            ProbeShared.send(sender, sb.toString());
            return;
        }
        // shiplocal <off|observe|takeover|status> — arm the Entity.move takeover for the first
        // player, or report it. "observe" fires the hook without cancelling (proves the injection
        // lives); "takeover" cancels the vanilla move, which also suppresses every hook queued
        // behind ours — that is what tells us whether Stellurgy runs before the physics mod at that point.
        if (args.length >= 2 && "shiplocal".equalsIgnoreCase(args[0])) {
            net.minecraft.server.MinecraftServer srv = sender.getServer();
            java.util.List<EntityPlayerMP> players = srv == null
                    ? java.util.Collections.<EntityPlayerMP>emptyList()
                    : srv.getPlayerList().getPlayers();
            String mode = args[1].toLowerCase(java.util.Locale.ROOT);
            // Optional explicit subject; default is the first player. A player is a poor subject for
            // ordering experiments because the physics mod also feeds his ship association from the
            // client movement packet, so pass a server-only entity (e.g. a dropped item) instead.
            int subject = args.length >= 3
                    ? ProbeShared.parseIntOr(args[2], -1)
                    : (players.isEmpty() ? -1 : players.get(0).getEntityId());
            if (!"status".equals(mode) && !"off".equals(mode) && subject < 0) {
                ProbeShared.send(sender, "{\"error\":\"no subject entity\"}");
                return;
            }
            dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode requested =
                    shipLocalMode(mode);
            if (requested == null) {
                ProbeShared.send(sender, "{\"error\":\"usage: vs shiplocal off|observe|takeover|shipframe|status [entityId]\"}");
                return;
            }
            if ("off".equals(mode)) {
                Stellurgy.serverState().shipLocalMove.disable();
            } else if (!"status".equals(mode)) {
                Stellurgy.serverState().shipLocalMove.enable(subject, requested);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("mode", Stellurgy.serverState().shipLocalMove.getMode().name());
            m.put("enabled", Stellurgy.serverState().shipLocalMove.isEnabled());
            m.put("targetEntityId",
                    Stellurgy.serverState().shipLocalMove.getTargetEntityId());
            m.put("fires", Stellurgy.serverState().shipLocalMove.getFires());
            double[] sf = Stellurgy.serverState().shipLocalMove.getShipFramePos();
            if (sf != null) {
                m.put("frameX", sf[0]);
                m.put("frameY", sf[1]);
                m.put("frameZ", sf[2]);
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        // drop-living <dim> <entityName> <x> <y> <z> — spawn a registered LIVING entity (e.g.
        // minecraft:cow) and report its id. Unlike drop-stand this gives a subject whose renderer
        // INHERITS RenderLivingBase.applyRotations: RenderArmorStand overrides that method without
        // calling super, so an armour stand is invisible to any hook installed there - it is a fine
        // collision subject and a useless RENDER subject. Vanilla /summon cannot serve instead: it
        // reports no entity id, and every probe here is queried by id.
        if (args.length >= 6 && "drop-living".equalsIgnoreCase(args[0])) {
            if (args.length >= 7 && !"ai".equalsIgnoreCase(args[6]) && !"no-ai".equalsIgnoreCase(args[6])) {
                ProbeShared.send(sender, "{\"error\":\"expected ai or no-ai mode\"}");
                return;
            }
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            // The test server runs with spawn-animals off, and vanilla
            // WorldServer.updateEntityWithOptionalForce setDead()s every EntityAnimal each tick while
            // canSpawnAnimals() is false — persistence does NOT exempt it. So a spawned cow vanishes
            // on its first update tick with no LivingDeathEvent. canSpawnAnimals() reads the server
            // flag live, so flipping it here lets the subject actually survive to be observed.
            net.minecraft.server.MinecraftServer srv = sender.getServer();
            if (srv != null) srv.setCanSpawnAnimals(true);
            net.minecraft.entity.Entity spawned = net.minecraft.entity.EntityList.createEntityByIDFromName(
                    new net.minecraft.util.ResourceLocation(args[2]), world);
            if (!(spawned instanceof net.minecraft.entity.EntityLivingBase)) {
                ProbeShared.send(sender, "{\"error\":\"not a living entity: " + args[2] + "\"}");
                return;
            }
            spawned.setLocationAndAngles(ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0),
                    ProbeShared.parseDoubleOr(args[5], 0), 0f, 0f);
            spawned.motionX = 0;
            spawned.motionY = 0;
            spawned.motionZ = 0;
            // Persistent: a mob that despawns mid-window would silently empty the subject out from
            // under a render assertion. No AI unless the trailing "ai" asks for it: a render subject
            // must hold still, while a MOVEMENT subject must not - vanilla skips the whole movement
            // of a mob whose AI is off (EntityLiving.isServerWorld), so it reads perfectly still on
            // anything it stands on.
            boolean keepAi = args.length >= 7 && "ai".equalsIgnoreCase(args[6]);
            if (spawned instanceof net.minecraft.entity.EntityLiving) {
                ((net.minecraft.entity.EntityLiving) spawned).enablePersistence();
                ((net.minecraft.entity.EntityLiving) spawned).setNoAI(!keepAi);
            }
            boolean ok = world.spawnEntity(spawned);
            // Report the LOOKUP, not just the spawn call: "spawnEntity returned true" and "the
            // world can find it by id" are different claims, and only the second is what every
            // other probe needs. A true/false split here localises the failure immediately.
            boolean found = world.getEntityByID(spawned.getEntityId()) != null;
            ProbeShared.send(sender, "{\"ok\":" + ok + ",\"found\":" + found + ",\"dead\":" + spawned.isDead
                    + ",\"entityId\":" + spawned.getEntityId()
                    + ",\"height\":" + spawned.height
                    + (spawned instanceof net.minecraft.entity.EntityLiving
                            ? ",\"aiDisabled\":" + ((net.minecraft.entity.EntityLiving) spawned).isAIDisabled() : "") + "}");
            return;
        }
        // drop-stand <dim> <x> <y> <z> [mode] — spawn an armour stand: a TALL (1.975) subject, unlike
        // an item, so the orientation of its collision box actually matters on a rolled deck. Same
        // atomic arming as drop-item. NOTE: an armour stand's renderer overrides applyRotations
        // without super, so it is NOT a valid subject for render-hook tests - use drop-living.
        if (args.length >= 5 && "drop-stand".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.entity.item.EntityArmorStand stand = new net.minecraft.entity.item.EntityArmorStand(
                    world, ProbeShared.parseDoubleOr(args[2], 0), ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0));
            stand.motionX = 0;
            stand.motionY = 0;
            stand.motionZ = 0;
            dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode standMode =
                    args.length >= 6 ? shipLocalMode(args[5].toLowerCase(java.util.Locale.ROOT)) : null;
            boolean standArmed = standMode != null
                    && standMode != dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode.OFF;
            if (standArmed) {
                Stellurgy.serverState().shipLocalMove
                        .enable(stand.getEntityId(), standMode);
            }
            world.spawnEntity(stand);
            ProbeShared.send(sender, "{\"entityId\":" + stand.getEntityId() + ",\"armed\":" + standArmed
                    + ",\"height\":" + stand.height + "}");
            return;
        }
        // drop-entity <dim> <entityName> <x> <y> <z> - spawn a registered NON-living entity (an XP
        // orb, a minecart, a boat) at rest by its registry name and report its id: the bodies a deck
        // holds by class rather than by being alive. Reports how far the nearest player is from where
        // it was put, because an XP orb steers toward any player within 8 blocks and a scenario about
        // the orb's own motion must know nobody was pulling it.
        if (args.length >= 6 && "drop-entity".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.entity.Entity spawned = net.minecraft.entity.EntityList.createEntityByIDFromName(
                    new net.minecraft.util.ResourceLocation(args[2]), world);
            if (spawned == null || spawned instanceof net.minecraft.entity.EntityLivingBase) {
                ProbeShared.send(sender, "{\"error\":\"not a registered non-living entity: " + args[2] + "\"}");
                return;
            }
            // Made by name it carries no block, and its first update reads that block: drop-falling-block.
            if (spawned instanceof net.minecraft.entity.item.EntityFallingBlock) {
                ProbeShared.send(sender, "{\"error\":\"a falling block needs its block: use drop-falling-block\"}");
                return;
            }
            double x = ProbeShared.parseDoubleOr(args[3], 0);
            double y = ProbeShared.parseDoubleOr(args[4], 0);
            double z = ProbeShared.parseDoubleOr(args[5], 0);
            spawned.setLocationAndAngles(x, y, z, 0f, 0f);
            spawned.motionX = 0;
            spawned.motionY = 0;
            spawned.motionZ = 0;
            boolean ok = world.spawnEntity(spawned);
            net.minecraft.entity.player.EntityPlayer nearest = world.getClosestPlayer(x, y, z, -1.0, false);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", ok);
            m.put("found", world.getEntityByID(spawned.getEntityId()) != null);
            m.put("entityId", spawned.getEntityId());
            m.put("height", spawned.height);
            m.put("nearestPlayer", nearest == null ? null : Math.sqrt(nearest.getDistanceSq(x, y, z)));
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        // drop-falling-block <dim> <blockId> <x> <y> <z> - a falling block of <blockId>'s default state, at
        // rest, ALREADY FALLING: vanilla's first update of a falling block removes its block from the cell
        // it stands in, and kills it when that cell does not hold its block - which a spawned one never
        // has - so it starts at fallTime 1, as one a tick into its fall.
        if (args.length >= 6 && "drop-falling-block".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.block.Block block = net.minecraft.block.Block.REGISTRY.getObject(
                    new net.minecraft.util.ResourceLocation(args[2]));
            if (block == net.minecraft.init.Blocks.AIR) {
                ProbeShared.send(sender, "{\"error\":\"no such block: " + args[2] + "\"}");
                return;
            }
            net.minecraft.entity.item.EntityFallingBlock falling = new net.minecraft.entity.item.EntityFallingBlock(
                    world, ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0), ProbeShared.parseDoubleOr(args[5], 0),
                    block.getDefaultState());
            falling.fallTime = 1;
            boolean ok = world.spawnEntity(falling);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", ok);
            m.put("found", world.getEntityByID(falling.getEntityId()) != null);
            m.put("entityId", falling.getEntityId());
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        // player-ship-data — READ-ONLY. Reports what the physics mod already believes about the
        // first player's relationship to a ship: its own entity-to-ship association, whether it
        // counts the player as standing on that ship, the motion it imparts, and the player's
        // position mapped into the ship's subspace. That subspace position is the coordinate a
        // deck-aligned collision frame would treat as authoritative, so watching it while the ship
        // rolls says how much of such a frame the physics mod already supplies. Mutates nothing.
        // deck-capture [<dim> <entityId>] - READ-ONLY. Whether a deck holds a living entity and, when
        // none does, whether one could take it where it stands (defaults to the first player when no
        // id is given): every gate, the number of ship-frame collision boxes under the feet, and the
        // verdict. Localizes WHY a body standing on a deck is or is not held - ship not found,
        // found-but-nothing-solid-under-the-feet, or held. Mutates nothing.
        if (args.length >= 1 && "deck-capture".equalsIgnoreCase(args[0])) {
            net.minecraft.entity.Entity subject;
            if (args.length >= 3) {
                net.minecraft.world.WorldServer w = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
                subject = w == null ? null : w.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            } else {
                java.util.List<EntityPlayerMP> ps = sender.getServer() == null
                        ? java.util.Collections.<EntityPlayerMP>emptyList()
                        : sender.getServer().getPlayerList().getPlayers();
                subject = ps.isEmpty() ? null : ps.get(0);
            }
            // Split the two failure modes: a subject that was REMOVED (id not in this world) reads
            // differently from one that is present but not living. A single message for both hides
            // which of the two happened, which costs a diagnostic round every time a subject vanishes.
            if (subject == null) {
                ProbeShared.send(sender, "{\"error\":\"entity not found\"}");
                return;
            }
            if (!(subject instanceof net.minecraft.entity.EntityLivingBase)) {
                ProbeShared.send(sender, "{\"error\":\"not a living entity\"}");
                return;
            }
            Map<String, Object> m = new LinkedHashMap<>(
                    dev.stannismod.stellurgy.integration.vs.DeckBoarding.explainDeckCapture(
                            (net.minecraft.entity.EntityLivingBase) subject));
            m.put("entityId", subject.getEntityId());
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        // subspace-census [<dim> <entityId>] - READ-ONLY. What the SERVER world holds at the subject's
        // position mapped into its ship's subspace: chunk loaded, non-air block count, collision boxes.
        // The server-side control for the client's per-tick census (taken at DeckBoarding.clientCensusTick):
        // server rich + client empty = the client never received the ship's subspace chunks; both empty
        // = the subspace region itself is wrong; both rich = the collision sweep is at fault.
        if (args.length >= 1 && "subspace-census".equalsIgnoreCase(args[0])) {
            net.minecraft.entity.Entity subject;
            if (args.length >= 3) {
                net.minecraft.world.WorldServer w = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
                subject = w == null ? null : w.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            } else {
                java.util.List<EntityPlayerMP> ps = sender.getServer() == null
                        ? java.util.Collections.<EntityPlayerMP>emptyList()
                        : sender.getServer().getPlayerList().getPlayers();
                subject = ps.isEmpty() ? null : ps.get(0);
            }
            if (!(subject instanceof net.minecraft.entity.EntityLivingBase)) {
                ProbeShared.send(sender, "{\"error\":\"no living subject\"}");
                return;
            }
            Map<String, Object> census =
                    dev.stannismod.stellurgy.integration.vs.DeckBoarding.subspaceCensusFor(
                            (net.minecraft.entity.EntityLivingBase) subject, true);
            if (census == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"aboardShip\":false}");
                return;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", true);
            m.put("aboardShip", true);
            m.putAll(census);
            m.put("entityId", subject.getEntityId());
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        // afc-clear - release every per-tile PROBE command channel on the server (`force-vel-by-id`,
        // `force-rot-by-id`, `point-by-id` and their `-at` twins).
        //
        // Each names one ship, so none can bleed onto a neighbour - but they deliberately OUTRANK the
        // pilot channel, so a scenario that leaves one in force hands the next scenario a computer
        // that ignores its own pilot. The sweep walks the loaded computers of every loaded world:
        // that is the price of an addressable channel, and it is the right price.
        //
        // There used to be a fourth thing to clear here, and it was the reason this verb exists: a
        // JVM-wide static flight input that every computer read as its fallback, worth ~30 blocks of
        // unasked-for climb to a scenario that commanded nothing (measured 2026-08-07). It is gone.
        //
        // Reports what was set, so a caller asserts the clear rather than trusting it.
        if (args.length >= 1 && "afc-clear".equalsIgnoreCase(args[0])) {
            int clearedComputers = 0;
            net.minecraft.server.MinecraftServer srv = sender.getServer();
            if (srv != null) {
                for (net.minecraft.world.WorldServer w : srv.worlds) {
                    for (TileEntity te : new java.util.ArrayList<TileEntity>(w.loadedTileEntityList)) {
                        if (te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer
                                && ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te)
                                .clearProbeCommand()) {
                            clearedComputers++;
                        }
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"clearedComputers\":" + clearedComputers + "}");
            return;
        }
        // ship-frame-check [<dim> <entityId>] - READ-ONLY. For the ship the subject (default: first
        // player) is aboard, whether the MOVEMENT vector-rotate and the CAMERA attitude quaternion
        // describe the SAME rotation (upDisagreement/fwdDisagreement ~0 = consistent), plus the world<->
        // subspace round-trip errors. Localizes a movement-vs-camera frame mismatch at extreme attitudes.
        if (args.length >= 1 && "ship-frame-check".equalsIgnoreCase(args[0])) {
            net.minecraft.entity.Entity subject;
            if (args.length >= 3) {
                net.minecraft.world.WorldServer w = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
                subject = w == null ? null : w.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            } else {
                java.util.List<EntityPlayerMP> ps = sender.getServer() == null
                        ? java.util.Collections.<EntityPlayerMP>emptyList()
                        : sender.getServer().getPlayerList().getPlayers();
                subject = ps.isEmpty() ? null : ps.get(0);
            }
            java.util.Map<String, Object> tc = subject == null ? null
                    : dev.stannismod.stellurgy.integration.vs.VSIntegration.transformConsistency(subject);
            if (tc == null) {
                ProbeShared.send(sender, "{\"available\":false}");
                return;
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(tc));
            return;
        }
        // The `shipframe-stats` verb is GONE (2026-09-08). It published up to twenty-eight statics
        // of the ship-frame resolver, and its defect was structural rather than a matter of which
        // fields it carried: the reply named no body and no tick, so every number in it described
        // whichever resolution this side had performed last. On a shared client that is routinely
        // another scenario's body. Each of its columns is now a record that names its subject —
        // `ship_frame_tick`, `ship_frame_walk`, `deck_guard_pass`, `deck_released` — and the live
        // frame-consistency question the last three columns
        // answered is `ship-frame-check`, which computes it on demand for a NAMED subject.
        if (args.length >= 1 && "player-ship-data".equalsIgnoreCase(args[0])) {
            net.minecraft.server.MinecraftServer server = sender.getServer();
            // Optional "<dim> <entityId>" reports any entity instead of the first player, so a
            // purely server-driven subject (a dropped item) can be observed.
            net.minecraft.entity.Entity subject = null;
            if (args.length >= 3) {
                net.minecraft.world.WorldServer w = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
                subject = w == null ? null : w.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            } else {
                java.util.List<EntityPlayerMP> ps = server == null
                        ? java.util.Collections.<EntityPlayerMP>emptyList()
                        : server.getPlayerList().getPlayers();
                subject = ps.isEmpty() ? null : ps.get(0);
            }
            if (subject == null) {
                ProbeShared.send(sender, "{\"error\":\"no subject entity\"}");
                return;
            }
            Map<String, Object> vsData =
                    dev.stannismod.stellurgy.integration.vs.VSIntegration.getEntityShipMovementData(subject);
            if (vsData == null) {
                ProbeShared.send(sender, "{\"available\":false}");
                return;
            }
            Map<String, Object> m = new LinkedHashMap<>(vsData);
            // Which entity this is: with no id given the subject is the first player, and a caller
            // that must then name him - in an event filter, in the next read - has no other way to.
            m.put("entityId", subject.getEntityId());
            m.put("playerX", subject.posX);
            m.put("playerY", subject.posY);
            m.put("playerZ", subject.posZ);
            m.put("playerOnGround", subject.onGround);
            // Whether the world is simulating the subject at all: a body that is not being ticked
            // stands perfectly still, and "it did not move" is then a reading about nothing.
            m.put("ticksExisted", subject.ticksExisted);
            // The world's own reason not to tick it: World.updateEntityWithOptionalForce updates a
            // non-player entity only if every chunk within 32 blocks is loaded (0 inside a
            // force-loaded chunk). The same call, asked here.
            int ex = net.minecraft.util.math.MathHelper.floor(subject.posX);
            int ez = net.minecraft.util.math.MathHelper.floor(subject.posZ);
            boolean forced = !subject.world.isRemote && subject.world.getPersistentChunks()
                    .containsKey(new net.minecraft.util.math.ChunkPos(ex >> 4, ez >> 4));
            int range = forced ? 0 : 32;
            m.put("updateAreaLoaded", subject.world.isAreaLoaded(new net.minecraft.util.math.BlockPos(
                    ex - range, 0, ez - range), new net.minecraft.util.math.BlockPos(ex + range, 0, ez + range),
                    true));
            m.put("chunkForced", forced);
            // The body's OWN motion, beside the velocity the substrate holds for it. Both halves are
            // reported because a body can be moving for either reason and the two are cleared by
            // different things: an inherited velocity dies when the body lands, its own motion does
            // not. Reading only one of them is how a drifting body gets attributed to the wrong cause.
            m.put("motionX", subject.motionX);
            m.put("motionY", subject.motionY);
            m.put("motionZ", subject.motionZ);
            // A mob whose AI is off does not move itself at all, so "it stayed where it was" says
            // nothing about it; its yaw is what its idle look turns, the cheapest sign the AI runs.
            m.put("rotationYaw", subject.rotationYaw);
            // The medium readings, each in the frame it is read in: `inWater` is the flag the body's
            // LAST update left (for a body a deck holds, an update run in the craft's subspace, so the
            // craft's water); `inLava` is asked now, of the body's box where it stands - the world.
            m.put("inWater", subject.isInWater());
            m.put("inLava", subject.isInLava());
            m.put("noGravity", subject.hasNoGravity());
            // What the subject rides, by id, or -1: a rider is placed by its mount and owned by it.
            m.put("ridingEntityId", subject.getRidingEntity() == null ? -1 : subject.getRidingEntity().getEntityId());
            if (subject.getRidingEntity() != null) {
                // Where its mount stands, in the same read: a rider a tick behind its mount differs from it.
                m.put("ridingX", subject.getRidingEntity().posX);
                m.put("ridingY", subject.getRidingEntity().posY);
                m.put("ridingZ", subject.getRidingEntity().posZ);
            }
            if (subject instanceof net.minecraft.entity.EntityLivingBase) {
                m.put("levitating", ((net.minecraft.entity.EntityLivingBase) subject)
                        .isPotionActive(net.minecraft.init.MobEffects.LEVITATION));
            }
            if (subject instanceof net.minecraft.entity.EntityLiving) {
                net.minecraft.entity.EntityLiving mob = (net.minecraft.entity.EntityLiving) subject;
                m.put("aiDisabled", mob.isAIDisabled());
                m.put("hasPath", !mob.getNavigator().noPath());
            }
            // Optional fourth argument: a ship id, and the subject's position IN THAT SHIP'S FRAME,
            // mapped from the same position read above in this one call. "Did this body move along
            // the deck" can only be answered this way: a world position differenced against a pose
            // read by another command counts the ship's own step between the two reads as the body
            // moving. Absent (not zero) when the ship does not resolve on this side.
            if (args.length >= 4) {
                double[] local = dev.stannismod.stellurgy.integration.vs.VSIntegration.toShipFrameFor(
                        subject.world, args[3], subject.posX, subject.posY, subject.posZ);
                m.put("shipResolved", local != null);
                // WHICH mechanism owns the subject's movement: a deck that holds it (the craft it
                // names), or nothing of ours - in which case the substrate's own collision does.
                dev.stannismod.stellurgy.integration.vs.DeckFrameTick.Episode episode =
                        ((dev.stannismod.stellurgy.integration.vs.DeckHeld) subject).stellurgy$deckEpisode();
                m.put("deckHeldBy", episode == null ? null : episode.shipId());
                if (local != null) {
                    m.put("bodyShipFrameX", local[0]);
                    m.put("bodyShipFrameY", local[1]);
                    m.put("bodyShipFrameZ", local[2]);
                }
                if (args.length > 4) {
                    for (int i = 3; i < args.length; i++) {
                        double[] point = dev.stannismod.stellurgy.integration.vs.VSIntegration.toShipFrameFor(
                                subject.world, args[i], subject.posX, subject.posY, subject.posZ);
                        m.put("shipResolved:" + args[i], point != null);
                        if (point != null) {
                            m.put("bodyShipFrameX:" + args[i], point[0]);
                            m.put("bodyShipFrameY:" + args[i], point[1]);
                            m.put("bodyShipFrameZ:" + args[i], point[2]);
                        }
                    }
                }
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(m));
            return;
        }
        // frame-noise <dim> <shipId> - how far a point moves when it goes into the craft's subspace
        // and back, as the transform stands now. Every point of a 9x9x9 grid over the craft's own
        // block region (grown by 2) is mapped subspace -> world -> subspace; the reply is the largest
        // displacement on any axis, and the double ulp at the largest subspace coordinate met, which
        // is the scale the error is measured against.
        if (args.length >= 3 && "frame-noise".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            net.minecraft.util.math.AxisAlignedBB region = world == null ? null
                    : dev.stannismod.stellurgy.integration.vs.VSIntegration.subspaceStayRegion(world, args[2], 2.0);
            if (region == null) {
                ProbeShared.send(sender, "{\"error\":\"ship not loaded\"}");
                return;
            }
            double worst = 0.0, largest = 0.0;
            int samples = 0;
            for (int i = 0; i <= 8; i++) {
                for (int j = 0; j <= 8; j++) {
                    for (int k = 0; k <= 8; k++) {
                        double[] s = {region.minX + (region.maxX - region.minX) * i / 8.0,
                                region.minY + (region.maxY - region.minY) * j / 8.0,
                                region.minZ + (region.maxZ - region.minZ) * k / 8.0};
                        double[] w = dev.stannismod.stellurgy.integration.vs.VSIntegration
                                .toWorldFrameFor(world, args[2], s[0], s[1], s[2]);
                        double[] back = w == null ? null : dev.stannismod.stellurgy.integration.vs.VSIntegration
                                .toShipFrameFor(world, args[2], w[0], w[1], w[2]);
                        if (back == null) {
                            continue;
                        }
                        for (int a = 0; a < 3; a++) {
                            worst = Math.max(worst, Math.abs(back[a] - s[a]));
                            largest = Math.max(largest, Math.abs(s[a]));
                        }
                        samples++;
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"samples\":" + samples + ",\"worstRoundTrip\":" + worst
                    + ",\"largestCoordinate\":" + largest + ",\"ulpAtLargest\":" + Math.ulp(largest) + "}");
            return;
        }
        // drop-item <dim> <x> <y> <z> [takeover] — spawn a plain item entity. Its movement is driven
        // ONLY by the server tick (no client packet feeds its ship association), which makes it the
        // right subject for measuring who owns Entity.move. With "takeover", the move hook is armed
        // for the new entity BEFORE it is spawned, so it never ticks unguarded: a fresh entity's
        // ship association starts null and only the physics mod's hook can set it, which makes the
        // association a clean witness for whether that hook ran at all.
        if (args.length >= 5 && "drop-item".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.entity.item.EntityItem item = new net.minecraft.entity.item.EntityItem(world,
                    ProbeShared.parseDoubleOr(args[2], 0), ProbeShared.parseDoubleOr(args[3], 0), ProbeShared.parseDoubleOr(args[4], 0),
                    new net.minecraft.item.ItemStack(net.minecraft.init.Blocks.STONE));
            item.motionX = 0;
            item.motionY = 0;
            item.motionZ = 0;
            // The observing bot must not vacuum up the subject - but an infinite pickup delay also
            // forbids the item to MERGE with another (EntityItem.combineItems refuses either side at
            // 32767), so "mergeable" keeps vanilla's ordinary delay for a scenario about merging.
            boolean mergeable = args.length >= 6 && "mergeable".equalsIgnoreCase(args[5]);
            if (mergeable) {
                item.setDefaultPickupDelay();
            } else {
                item.setInfinitePickupDelay();
            }
            dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode armMode =
                    args.length >= 6 ? shipLocalMode(args[5].toLowerCase(java.util.Locale.ROOT)) : null;
            boolean armed = armMode != null
                    && armMode != dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode.OFF;
            if (armed) {
                Stellurgy.serverState().shipLocalMove
                        .enable(item.getEntityId(), armMode);
            }
            world.spawnEntity(item);
            ProbeShared.send(sender, "{\"entityId\":" + item.getEntityId() + ",\"armed\":" + armed + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"usage: vs ship-info <dim> id <shipId>"
                + "|load-ship <dim> <shipId>|destroy-ship <dim> <shipId>"
                + "|push-ship-by-id <dim> <shipId> <vx> <vy> <vz>"
                + "|spin-ship-by-id <dim> <shipId> <wx> <wy> <wz>"
                + "|force-vel-by-id|force-rot-by-id <dim> <shipId> <x> <y> <z>"
                + "|point-by-id <dim> <shipId> <qw> <qx> <qy> <qz>|force-clear-by-id <dim> <shipId>"
                + "|ff-cruise-at|force-vel-at <dim> <x> <y> <z> <a> <b> <c>"
                + "|point-at <dim> <x> <y> <z> <qw> <qx> <qy> <qz>"
                + "|phys-diag <dim> <shipId> <afcX> <afcY> <afcZ>"
                + "|physics-steps-by-id <dim> <shipId>"
                + "|seat-input-by-id <dim> <shipId> <fwd> <vert> <strafe> <yaw> <pitch> <roll>"
                + "|teleport-ship-by-id <dim> <shipId> <dstX> <dstY> <dstZ>"
                + "|unpark-by-id <dim> <shipId>|managed-by <dim> <x> <y> <z>"
                + "|break-subspace-block <dim> id <shipId> <subX> <subY> <subZ>"
                + "|ship-contains <dim> <shipId> <x> <y> <z>|ship-registered <dim> <shipId>"
                + "|seat-mount <dim> id <shipId>|seat-mount-at <dim> <x> <y> <z>"
                + "|seat-occupy <dim> <x> <y> <z>|arrival-trace"
                + "|player-ship-data|deck-capture [<dim> <id>]"
                + "|deck-spot <dim> id <shipId> [at <offX> <offY> <offZ>]|frame-noise <dim> <shipId>"
                + "|subspace-census [<dim> <id>]\"}");
    }


    /** Resolve (loading if needed) a {@link net.minecraft.world.WorldServer} for VS ship probes. */
    /**
     * Map a probe word to a move-hook mode; null when the word is not one. "status" keeps the
     * current mode (the caller only wants a report).
     */
    private static dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode shipLocalMode(String word) {
        if ("off".equals(word)) return dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode.OFF;
        if ("observe".equals(word)) return dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode.OBSERVE;
        if ("takeover".equals(word)) return dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode.CANCEL;
        if ("shipframe".equals(word))
            return dev.stannismod.stellurgy.integration.vs.ShipLocalMoveControl.Mode.SHIP_FRAME;
        if ("status".equals(word)) return Stellurgy.serverState().shipLocalMove.getMode();
        return null;
    }


    /**
     * The {@code ship-info} report body, built in ONE place so the positional and the id-keyed
     * forms cannot drift into two different shapes — a caller that switches from the first to the
     * second must not have to re-learn the reply.
     */
    private static Map<String, Object> shipInfoMap(String shipId, double[] s, double[] omega,
                                                   int[] gates) {
        Map<String, Object> m = new LinkedHashMap<>();
        // LOADED, and it says only that: this method is reached once a PhysicsObject for the id was
        // found in this world's ship manager, and the not-found paths answer `managed:false` before
        // getting here. It is NOT "ready to be flown" — see `ready` below, which is the question
        // three tests read this field as answering (they polled it, then flew, spun or dropped the
        // craft) until they were moved onto the `ship_usable` event.
        m.put("managed", true);
        // READY: the substrate's initial-ticks delay is over and its resolver has the surrounding
        // chunks — the same two conjuncts the physics loop selects on, and the pair the ship
        // manager announces `ShipLifecycleEvent.ShipUsable` for. `false` here on a
        // `managed:true` ship is a craft that exists and does not move yet, which is exactly the
        // state a caller that means "I can fly this now" must not mistake for success.
        //
        // A READING, not a wait: readiness is an EDGE and the event above is how a test should wait
        // for it. This field is for a report that has to say which side of that edge it is on.
        m.put("ready", gates != null && gates.length >= 3 && gates[0] == 1 && gates[2] == 1);
        m.put("id", shipId == null ? "" : shipId);
        m.put("posX", s[0]);
        m.put("posY", s[1]);
        m.put("posZ", s[2]);
        m.put("qw", s[3]);
        m.put("qx", s[4]);
        m.put("qy", s[5]);
        m.put("qz", s[6]);
        m.put("velX", s[7]);
        m.put("velY", s[8]);
        m.put("velZ", s[9]);
        m.put("omegaX", omega == null ? 0.0 : omega[0]);
        m.put("omegaY", omega == null ? 0.0 : omega[1]);
        m.put("omegaZ", omega == null ? 0.0 : omega[2]);
        m.put("omega", omega == null ? 0.0
                : Math.sqrt(omega[0] * omega[0] + omega[1] * omega[1] + omega[2] * omega[2]));
        // The physics record's own mass and centre of mass. Reported because the whole server suite
        // stayed green through a change that replaced how EVERY block's mass is decided: nothing in it
        // asked a ship what it weighed, so nothing could have noticed.
        // Dim 0, because this helper is handed a state array and not a world, and every caller works
        // in the overworld. A ship elsewhere simply omits these fields rather than reporting a wrong
        // number - absent is readable, a mass from the wrong dimension would not be.
        double[] inertia = shipId == null ? null
                : dev.stannismod.stellurgy.integration.vs.VSIntegration.shipInertiaById(
                net.minecraftforge.common.DimensionManager.getWorld(0), shipId);
        if (inertia != null) {
            m.put("massKg", inertia[0]);
            m.put("comX", inertia[1]);
            m.put("comY", inertia[2]);
            m.put("comZ", inertia[3]);
        }
        return m;
    }


    /**
     * Live item entities in {@code world} — the denominator for "the nearest one is N blocks away".
     */
    static int countLooseItems(net.minecraft.world.WorldServer world) {
        int n = 0;
        for (net.minecraft.entity.Entity e : world.loadedEntityList) {
            if (e instanceof net.minecraft.entity.item.EntityItem && !e.isDead) {
                n++;
            }
        }
        return n;
    }


    /**
     * How many blocks the registry says the ship named {@code shipId} owns, or {@code -1} when this
     * world's registry does not know it.
     *
     * <p>Read off the same registry row {@code ships-registered} reports, so the two verbs cannot
     * disagree about one craft. {@code -1} is deliberately not {@code 0}: "the registry has no row
     * for this id" and "this craft owns nothing" are different findings, and a zero would merge
     * them.</p>
     */
    private static int blockCountOf(net.minecraft.world.WorldServer world, String shipId) {
        for (java.util.Map<String, Object> row
                : dev.stannismod.stellurgy.integration.vs.VSIntegration.registeredShips(world)) {
            if (String.valueOf(shipId).equals(String.valueOf(row.get("id")))) {
                Object blocks = row.get("blocks");
                return blocks instanceof Number ? ((Number) blocks).intValue() : -1;
            }
        }
        return -1;
    }


    static net.minecraft.world.WorldServer vsWorld(ICommandSender sender, int dim) {
        if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
            net.minecraftforge.common.DimensionManager.initDimension(dim);
        }
        net.minecraft.server.MinecraftServer server = sender.getServer();
        return server == null ? null : server.getWorld(dim);
    }


    /**
     * The flight computer of the ship NAMED by {@code shipId}, with the ship's physics enabled so
     * its controller is stepped at all — or {@code null} after replying with which half of the
     * address failed. Both halves are separate answers on purpose: "that id names no ship loaded
     * here" and "that ship carries no flight computer" are different arrangement bugs, and a single
     * {@code false} would let a caller guess wrong about which one it has.
     */
    private static dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer probeTargetComputer(
            ICommandSender sender, net.minecraft.world.WorldServer world, String shipId) {
        java.util.UUID uuid;
        try {
            uuid = java.util.UUID.fromString(shipId);
        } catch (IllegalArgumentException notAUuid) {
            ProbeShared.send(sender, "{\"commanded\":false,\"shipFound\":false,\"afcResolved\":false,"
                    + "\"error\":\"shipId is not a uuid\"}");
            return null;
        }
        if (!dev.stannismod.stellurgy.integration.vs.VSIntegration.enableShipPhysicsById(
                world, shipId)) {
            ProbeShared.send(sender, "{\"commanded\":false,\"shipFound\":false,\"afcResolved\":false}");
            return null;
        }
        BlockPos afcPos = dev.stannismod.stellurgy.integration.vs.VSIntegration
                .flightComputerOf(world, uuid);
        TileEntity te = afcPos == null ? null : world.getTileEntity(afcPos);
        if (!(te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
            ProbeShared.send(sender, "{\"commanded\":false,\"shipFound\":true,\"afcResolved\":false}");
            return null;
        }
        return (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te;
    }


    /**
     * Shared body of {@code seat-input} / {@code seat-input-by-id}: set the pilot input on the
     * computer the seat is linked to, reading six axes from {@code args} starting at {@code base}.
     *
     * <p>The seat's and the computer's POSITIONS are in the reply on purpose. {@code afcResolved} says
     * only that the seat found ITS computer, which is true of every seat in the world; a caller whose
     * world holds more than one craft can tell a delivered command from a misdelivered one only by
     * reading where this one landed.</p>
     */
    private static void probeApplySeatInput(ICommandSender sender,
                                            dev.stannismod.stellurgy.tile.TilePilotSeat seat,
                                            String[] args, int base) {
        dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc = seat.getFlightComputer();
        if (afc != null) {
            afc.setPilotInput(new dev.stannismod.stellurgy.api.FreeFlightInput(
                    (float) ProbeShared.parseDoubleOr(args[base], 0), (float) ProbeShared.parseDoubleOr(args[base + 1], 0),
                    (float) ProbeShared.parseDoubleOr(args[base + 2], 0), (float) ProbeShared.parseDoubleOr(args[base + 3], 0),
                    (float) ProbeShared.parseDoubleOr(args[base + 4], 0), (float) ProbeShared.parseDoubleOr(args[base + 5], 0),
                    0f, false));
        }
        BlockPos sp = seat.getPos();
        BlockPos ap = seat.getFlightComputerPos();
        StringBuilder sb = new StringBuilder("{\"seatFound\":true");
        sb.append(",\"seatLinked\":").append(seat.isLinked());
        sb.append(",\"afcResolved\":").append(afc != null);
        sb.append(",\"seatX\":").append(sp.getX()).append(",\"seatY\":").append(sp.getY())
                .append(",\"seatZ\":").append(sp.getZ());
        if (ap != null) {
            sb.append(",\"afcX\":").append(ap.getX()).append(",\"afcY\":").append(ap.getY())
                    .append(",\"afcZ\":").append(ap.getZ());
        }
        sb.append("}");
        ProbeShared.send(sender, sb.toString());
    }


    /**
     * Shared body of {@code force-vel-by-id} / {@code force-rot-by-id}: resolve, then command.
     */
    private static void probeCommandVelocity(ICommandSender sender, String[] args,
                                             double[] worldVelocity, double[] worldAngVel) {
        net.minecraft.world.WorldServer world = vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
            return;
        }
        dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                probeTargetComputer(sender, world, args[2]);
        if (afc == null) {
            return;
        }
        afc.commandProbeVelocity(worldVelocity, worldAngVel);
        ProbeShared.send(sender, "{\"commanded\":true,\"shipFound\":true,\"afcResolved\":true}");
    }

    // Registry probes -----------------------------------------------------

}