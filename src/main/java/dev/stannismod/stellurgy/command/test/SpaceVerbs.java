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
 * Space verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class SpaceVerbs {
    private final TestProbeCommand probe;

    SpaceVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * {@code space nebulae <sx> <sy> <sz>} — the CLOUD half of a cell's sky, as the server would send
     * it: how many are seated in reach, how many survive the render filter, and each one's bearing,
     * apparent size, appearance and thickness.
     *
     * <p>{@code seated} beside {@code drawn} is the point of the reply. The feed drops clouds too small
     * to be a landmark and caps what is left, so "the sky shows two" and "there are two out there" are
     * different facts and a test that could not tell them apart would read a working LOD filter as a
     * missing cloud.</p>
     */
    private void handleSpaceNebulae(MinecraftServer server, ICommandSender sender, String[] args) {
        dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
        if (reg == null) {
            ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
            return;
        }
        dev.stannismod.stellurgy.space.GalacticCoord cell =
                dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                        ProbeShared.parseLongOr(args[1], 0L), ProbeShared.parseLongOr(args[2], 0L), ProbeShared.parseLongOr(args[3], 0L),
                        0L, 0L, 0L);
        dev.stannismod.stellurgy.universe.IGalaxyGenerator gen =
                reg.generator();
        long seed = reg.worldSeed();
        java.util.List<dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderNebula> drawn =
                dev.stannismod.stellurgy.space.SkyNebulaeProducer.around(gen, seed, cell);
        int seated = dev.stannismod.stellurgy.space.SkyNebulaeProducer.countAround(gen, seed, cell);
        StringBuilder out = new StringBuilder("{\"ok\":true,\"cell\":\"");
        out.append(cell.cellKey()).append("\",\"seed\":").append(seed)
                .append(",\"seated\":").append(seated)
                .append(",\"drawn\":").append(drawn.size()).append(",\"nebulae\":[");
        int n = 0;
        for (dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderNebula cloud : drawn) {
            if (n++ > 0) {
                out.append(',');
            }
            out.append("{\"dirX\":").append(cloud.dirX).append(",\"dirY\":").append(cloud.dirY)
                    .append(",\"dirZ\":").append(cloud.dirZ)
                    .append(",\"angularRadius\":").append(cloud.angularRadius)
                    .append(",\"appearance\":").append(cloud.appearanceOrdinal)
                    .append(",\"opacity\":").append(cloud.opacity).append('}');
        }
        out.append("]}");
        ProbeShared.send(sender, out.toString());
    }


    /**
     * {@code space nebula-find <steps> <stride>} — walk out along +X from the origin looking for a cell
     * whose sky holds a cloud, and report the first one.
     *
     * <p>An arrangement helper, and it exists because a cloud's position is a fact about the SEED. A
     * test that hard-coded a cell would be pinned to one world's generation and would fail as an
     * accusation against the renderer the first time the seed changed; this asks the generator where
     * to stand instead. Bounded by {@code steps}, and reports {@code found:false} rather than
     * searching forever.</p>
     */
    private void handleSpaceNebulaFind(MinecraftServer server, ICommandSender sender, String[] args) {
        dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
        if (reg == null) {
            ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
            return;
        }
        int steps = Math.max(1, Math.min(4096, ProbeShared.parseIntOr(args[1], 64)));
        long stride = Math.max(1L, ProbeShared.parseLongOr(args[2], 1L));
        dev.stannismod.stellurgy.universe.IGalaxyGenerator gen =
                reg.generator();
        long seed = reg.worldSeed();
        for (int i = 0; i < steps; i++) {
            dev.stannismod.stellurgy.space.GalacticCoord cell =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                            (long) i * stride, 0L, 0L, 0L, 0L, 0L);
            java.util.List<dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderNebula> drawn =
                    dev.stannismod.stellurgy.space.SkyNebulaeProducer.around(gen, seed, cell);
            if (drawn.isEmpty()) {
                continue;
            }
            // WHERE the cloud is, not just that one is visible. A caller measuring a sight line
            // THROUGH a cloud needs its centre and its size, and computing them from the render
            // record is impossible by design — that record carries a direction and an angle and
            // deliberately no position. Taken from the generator's own objects instead.
            dev.stannismod.stellurgy.universe.Nebula biggest = null;
            for (dev.stannismod.stellurgy.universe.Nebula n : gen.nebulaeAround(seed, cell,
                    dev.stannismod.stellurgy.space.SkyNebulaeProducer.SKY_REACH_LY)) {
                if (biggest == null || n.radiusLy() > biggest.radiusLy()) {
                    biggest = n;
                }
            }
            StringBuilder out = new StringBuilder("{\"ok\":true,\"found\":true,\"cell\":\"");
            out.append(cell.cellKey()).append("\",\"sectorX\":").append(cell.sectorX())
                    .append(",\"drawn\":").append(drawn.size())
                    .append(",\"largest\":").append(drawn.get(0).angularRadius)
                    .append(",\"steps\":").append(i);
            if (biggest != null) {
                out.append(",\"centreX\":")
                        .append(dev.stannismod.stellurgy.universe.UniverseScale
                                .cellsAt(biggest.centreXLy()))
                        .append(",\"centreY\":")
                        .append(dev.stannismod.stellurgy.universe.UniverseScale
                                .cellsAt(biggest.centreYLy()))
                        .append(",\"centreZ\":")
                        .append(dev.stannismod.stellurgy.universe.UniverseScale
                                .cellsAt(biggest.centreZLy()))
                        .append(",\"radiusCells\":")
                        .append(dev.stannismod.stellurgy.universe.UniverseScale
                                .cellsForLightYears(biggest.radiusLy()))
                        .append(",\"radiusLy\":").append(biggest.radiusLy())
                        .append(",\"peakDensity\":").append(biggest.peakDensity());
            }
            out.append('}');
            ProbeShared.send(sender, out.toString());
            return;
        }
        ProbeShared.send(sender, "{\"ok\":true,\"found\":false,\"searched\":" + steps + ",\"stride\":" + stride + "}");
    }


    /**
     * {@code space extinction <sx> <sy> <sz> <sx2> <sy2> <sz2>} — how much the dust between two cells
     * dims what is behind it, in magnitudes, plus the raw column it was converted from.
     *
     * <p>Both numbers, because they answer different questions: the COLUMN says how much matter the
     * line crossed (a fact about the generator) and the MAGNITUDES say what an observer loses (a fact
     * about the calibration). A test that saw only one could not tell a generator that seats no
     * clouds from a calibration that reads them as transparent.</p>
     */
    private void handleSpaceExtinction(MinecraftServer server, ICommandSender sender, String[] args) {
        dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
        if (reg == null) {
            ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
            return;
        }
        dev.stannismod.stellurgy.space.GalacticCoord from =
                dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                        ProbeShared.parseLongOr(args[1], 0L), ProbeShared.parseLongOr(args[2], 0L), ProbeShared.parseLongOr(args[3], 0L),
                        0L, 0L, 0L);
        dev.stannismod.stellurgy.space.GalacticCoord to =
                dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                        ProbeShared.parseLongOr(args[4], 0L), ProbeShared.parseLongOr(args[5], 0L), ProbeShared.parseLongOr(args[6], 0L),
                        0L, 0L, 0L);
        double column = reg.generator()
                .columnDensityBetween(reg.worldSeed(), from, to);
        double magnitudes = reg.extinctionBetween(from, to);
        ProbeShared.send(sender, "{\"ok\":true,\"from\":\"" + from.cellKey() + "\",\"to\":\"" + to.cellKey()
                + "\",\"column\":" + column + ",\"magnitudes\":" + magnitudes
                + ",\"obscured\":" + dev.stannismod.stellurgy.universe.TelescopeScan
                .isObscured(reg, from, to)
                + ",\"threshold\":" + dev.stannismod.stellurgy.api.StellurgyConfiguration
                .getCurrentConfig().telescopeObscuredAtMagnitudes + "}");
    }


    void handleSpace(MinecraftServer server, ICommandSender sender, String[] args) {
        // nav-body-view <dimId>: the navigation readout, UNREDACTED, of the body that IS dimension
        // <dimId> (NavBodyView#of, the server half of what the navigation computer shows), beside that
        // dimension's own stated mass and surface gravity — so a test can ask which of the two the
        // readout put under MASS. Read-only. A readout with no MASS line answers viewHasMass:false.
        if (args.length >= 2 && "nav-body-view".equalsIgnoreCase(args[0])) {
            int navDim = ProbeShared.parseIntOr(args[1], dev.stannismod.stellurgy.api.Constants.INVALID_PLANET);
            dev.stannismod.stellurgy.universe.UniverseRegistry navReg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            dev.stannismod.stellurgy.dimension.DimensionProperties navProps =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                            .getDimensionPropertiesOrNull(navDim);
            if (navReg == null || navProps == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"dim\":" + navDim
                        + ",\"reason\":\"no registry, or no properties for that dimension\"}");
                return;
            }
            java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> navCell =
                    navReg.coordForPlanet(navDim);
            dev.stannismod.stellurgy.universe.SystemBody navBody = null;
            if (navCell.isPresent()) {
                for (dev.stannismod.stellurgy.universe.SystemBody b : navReg.bodiesAt(navCell.get())) {
                    if (b.dimId() == navDim) {
                        navBody = b;
                    }
                }
            }
            if (navBody == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"dim\":" + navDim
                        + ",\"reason\":\"no body of the universe stands for that dimension\"}");
                return;
            }
            java.util.Map<dev.stannismod.stellurgy.universe.PlanetInfoField, String> navView =
                    dev.stannismod.stellurgy.navigation.NavBodyView.of(navBody, null);
            String navMass = navView.get(dev.stannismod.stellurgy.universe.PlanetInfoField.MASS);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + navDim + ",\"mass\":" + navProps.getMass()
                    + ",\"gravity\":" + navProps.getGravitationalMultiplier()
                    + ",\"viewHasMass\":" + (navMass != null)
                    + ",\"viewMass\":\"" + (navMass == null ? "" : ProbeShared.escapeJson(navMass)) + "\"}");
            return;
        }
        if (args.length >= 7 && "extinction".equalsIgnoreCase(args[0])) {
            handleSpaceExtinction(server, sender, args);
            return;
        }
        if (args.length >= 4 && "nebulae".equalsIgnoreCase(args[0])) {
            handleSpaceNebulae(server, sender, args);
            return;
        }
        if (args.length >= 3 && "nebula-find".equalsIgnoreCase(args[0])) {
            handleSpaceNebulaFind(server, sender, args);
            return;
        }
        // --- PRODUCTION-wiring probes. Unlike every other verb here these deliberately touch the real
        //     SpaceSubsystem rather than a probe-local stack, so a restart test can prove the shipped
        //     server-start / world-save path actually persists and restores. They are only useful when
        //     the subsystem registered, which since 2026-09-18 is every working install: the config
        //     flag is gone and the one remaining reason to stand down is a stripped classpath.

        // bodies: what the sky in a slot world is BEING TOLD to draw, read from the server side.
        //
        // The client store the renderer reads is the client's view of the server, which only the
        // test harness can reach, so a player looking at an empty sky has no
        // way to tell WHICH half is empty: the ledger (no settled ship -> nothing is produced for
        // anyone), the registry (a cell with genuinely nothing in it), or the drawing. This reports
        // the first two exactly, so "I see no planet" stops being a guess. Read-only.
        // `bodies id <shipId>` answers the ledger row of that one craft alone.
        if (args.length >= 1 && "bodies".equalsIgnoreCase(args[0])) {
            String onlyShip = args.length >= 3 && "id".equalsIgnoreCase(args[1]) ? args[2] : null;
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipLedger led = spaceStack.ledger;
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            StringBuilder out = new StringBuilder("{\"ok\":true,\"ships\":[");
            int shipCount = 0;
            for (java.util.Map.Entry<java.util.UUID, dev.stannismod.stellurgy.space.ShipLedger.Entry>
                    shipEntry : led.snapshot().entrySet()) {
                dev.stannismod.stellurgy.space.ShipLedger.Entry e = shipEntry.getValue();
                if (e == null || e.coord == null
                        || (onlyShip != null && !onlyShip.equals(String.valueOf(shipEntry.getKey())))) {
                    continue;
                }
                if (shipCount++ > 0) {
                    out.append(',');
                }
                int shipSlot = spaceStack.manager.slotDimOf(e.coord);
                out.append("{\"ship\":\"").append(shipEntry.getKey())
                        .append("\",\"state\":\"").append(e.state)
                        .append("\",\"slotDim\":").append(ProbeShared.slotDimJson(shipSlot))
                        .append(",\"slotBound\":").append(shipSlot
                                != dev.stannismod.stellurgy.space.SpaceManager.UNBOUND_SLOT)
                        // cellBodies, not "bodies": what follows is the content of the CELL this ship
                        // stands in, asked per ship only because a ship is how we got a cell to ask
                        // about. Bodies belong to a cell and are delivered per slot dim; a field named
                        // "bodies" inside a ship object invents a per-ship notion that does not exist,
                        // and a reader of this output did exactly that.
                        .append(",\"cell\":\"").append(e.coord.cellKey()).append("\",\"cellBodies\":[");
                int bodyCount = 0;
                if (reg != null) {
                    for (dev.stannismod.stellurgy.universe.SystemBody b : reg.bodiesAt(e.coord)) {
                        if (bodyCount++ > 0) {
                            out.append(',');
                        }
                        // Where the body is FROM THIS SHIP, as a vector and as its length. The two
                        // are one reading, not two: the length is what the descent trigger compares
                        // against its radius, and the vector is the same difference before it is
                        // collapsed. Reporting only the scalar hid a stalled approach for
                        // twenty-five minutes once — a range that will not fall says nothing about
                        // WHICH way the ship is failing to move, and the direction is exactly what
                        // the pilot can see, since the cell sky draws each body along this vector.
                        dev.stannismod.stellurgy.space.GalacticCoord bodyAt =
                                b.addressAt(dev.stannismod.stellurgy.space.SpaceSubsystem
                                        .spaceClock());
                        out.append("{\"dim\":").append(b.dimId())
                                .append(",\"kind\":\"").append(b.kind())
                                .append("\",\"descendTarget\":").append(b.isDescendTarget())
                                // "bearing", not "dir": the feed below already emits a "dir" per
                                // body, measured from the CELL's observer for the sky, and a reader
                                // matching on the substring could not tell the two apart.
                                // The LOCAL offset delta, because these bodies are by contract in the
                                // ship's own cell (`bodiesAt` returns the bodies whose cell IS this
                                // one), so the sector delta is zero and the offsets are the whole of
                                // it — the same terms `staticFrameDistanceSqTo` sums for "distance".
                                // It used to be `AbsolutePos.ofCellName(a).minus(ofCellName(b))`,
                                // under a comment claiming an offset delta, and `ofCellName` is the
                                // cell's grid position ONLY: every ship read [0,0,0] to a body in its
                                // own cell at any range, and a pilot steering by it flew away.
                                .append(",\"bearing\":")
                                .append(bodyAt.sectorX() == e.coord.sectorX()
                                        && bodyAt.sectorY() == e.coord.sectorY()
                                        && bodyAt.sectorZ() == e.coord.sectorZ()
                                        ? "[" + (bodyAt.localX() - e.coord.localX()) + ","
                                          + (bodyAt.localY() - e.coord.localY()) + ","
                                          + (bodyAt.localZ() - e.coord.localZ()) + "]"
                                        // announced, never a zero: a body outside the ship's cell
                                        // breaks the premise above and has no bearing from here.
                                        : "null,\"bearingRefused\":\"body not in the ship's cell\"")
                                .append(",\"distance\":")
                                .append((long) Math.sqrt(e.coord.staticFrameDistanceSqTo(bodyAt)))
                                // "distance" is to the body's CENTRE — what the descent trigger
                                // compares. "boundaryDistance" is what a pilot has left to fly
                                // before he crosses into the atmosphere, which is a different
                                // number and the one a readout must show. Reported ALONGSIDE rather
                                // than instead of, so an existing caller keeps its meaning and a
                                // new one cannot pick the wrong quantity by accident.
                                .append(",\"boundaryDistance\":")
                                .append((long) dev.stannismod.stellurgy.space.DescentShell
                                        .distanceToShell(
                                                Math.sqrt(e.coord.staticFrameDistanceSqTo(bodyAt)), b))
                                .append(",\"shellRadius\":")
                                .append(b.isDescendTarget()
                                        ? dev.stannismod.stellurgy.space.DescentShell.radiusAround(b)
                                        : 0L)
                                .append('}');
                    }
                }
                out.append("],\"cellBodyCount\":").append(bodyCount).append('}');
            }
            out.append("],\"registry\":").append(reg != null);
            // The FEED itself, exactly as the broadcast would build it: one entry per live cell, keyed
            // by the slot dim whose sky it is. The ships array above cannot answer "why is my sky
            // empty" on its own - a ship is not what the feed is derived from, and a cell can be live
            // with no ship in it at all (a passenger left behind, a ship mid-jump). Reported straight
            // off the production packet so the probe cannot drift from what is actually sent.
            out.append(",\"feed\":[");
            int feedCount = 0;
            java.util.Map<Integer, java.util.List<
                    dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody>> feed =
                    dev.stannismod.stellurgy.space.SystemBodiesProducer.currentPacket(server).payload();
            for (java.util.Map.Entry<Integer, java.util.List<
                    dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody>> f
                    : feed.entrySet()) {
                if (feedCount++ > 0) {
                    out.append(',');
                }
                out.append("{\"slotDim\":").append(f.getKey())
                        .append(",\"bodyCount\":").append(f.getValue().size())
                        .append(",\"bodies\":[");
                int fb = 0;
                for (dev.stannismod.stellurgy.network.PacketSystemBodiesSync.RenderBody b
                        : f.getValue()) {
                    if (fb++ > 0) {
                        out.append(',');
                    }
                    // The DIRECTION as sent, not a re-derivation: a render test that has to aim a
                    // camera at a body needs the bearing from the same numbers the client was given,
                    // or it is testing its own arithmetic against the renderer's.
                    out.append("{\"dim\":").append(b.dimId)
                            .append(",\"kind\":").append(b.kindOrdinal)
                            .append(",\"descend\":").append(b.descendTarget)
                            .append(",\"dir\":[").append(b.localX).append(',').append(b.localY)
                            .append(',').append(b.localZ).append(']')
                            .append(",\"distance\":").append((long) Math.sqrt(
                                    (double) b.localX * b.localX + (double) b.localY * b.localY
                                            + (double) b.localZ * b.localZ))
                            // The shell as SENT, and the range the client's own label derives from
                            // it. A test that asserts the label's number must read it from here
                            // rather than recompute it, or it checks its own arithmetic.
                            .append(",\"shellRadius\":").append(b.boundaryRadius)
                            .append(",\"boundaryDistance\":").append((long)
                                    dev.stannismod.stellurgy.space.DescentShell.distanceToShell(
                                            Math.sqrt((double) b.localX * b.localX
                                                    + (double) b.localY * b.localY
                                                    + (double) b.localZ * b.localZ),
                                            b.boundaryRadius))
                            .append('}');
                }
                out.append("]}");
            }
            out.append("],\"feedDims\":").append(feedCount).append('}');
            ProbeShared.send(sender, out.toString());
            return;
        }

        // subsystem-status: is the production subsystem live, and what does it hold?
        if (args.length >= 1 && "subsystem-status".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            dev.stannismod.stellurgy.space.ShipLedger led = spaceStack == null ? null : spaceStack.ledger;
            dev.stannismod.stellurgy.space.ShipTransitManager tm =
                    spaceStack == null ? null : spaceStack.transit;
            // The slot dim IDS, not just how many: they are minted from whatever dimension ids happen
            // to be free at registration, so a restart can hand the pool a DIFFERENT set. Anything
            // that persisted a slot id across the restart (a ledger entry, a saved player) has to be
            // checked against this list rather than assumed stable.
            StringBuilder slots = new StringBuilder();
            for (Integer d : dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims()) {
                if (slots.length() > 0) {
                    slots.append(',');
                }
                slots.append(d);
            }
            // Slot dims that Stellurgy ALSO holds a body for. Must always be empty: a slot
            // world is a void the subsystem rebinds at will, and a body is a place in the universe
            // registry that a crystal can name and a ship can be flown to. One id owned by both
            // makes the second a lie - the registry describes a planet whose world is empty space.
            // Forge's free-id scan cannot see Stellurgy's body ids (a gas giant is never registered with
            // Forge), which is exactly how the two collided.
            StringBuilder collisions = new StringBuilder();
            for (Integer d : dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims()) {
                if (dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                        .getDimensionPropertiesOrNull(d) != null) {
                    if (collisions.length() > 0) {
                        collisions.append(',');
                    }
                    collisions.append(d);
                }
            }
            ProbeShared.send(sender, "{\"registered\":"
                    + (spaceStack != null)
                    + ",\"pool\":" + dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims().size()
                    + ",\"slotDims\":[" + slots + "]"
                    + ",\"slotDimsAlsoBodies\":[" + collisions + "]"
                    + ",\"ledger\":" + (led == null ? -1 : led.size())
                    + ",\"transits\":" + (tm == null ? -1 : tm.inTransitCount())
                    // Of those, how many carry a real hull parked in hyperspace rather than a block
                    // snapshot to paste at the far end. A restored jump reports the same "transits"
                    // either way, and the two are different products: one resumes the ship you were
                    // flying, the other rebuilds a copy of it.
                    + ",\"transitsParked\":" + (tm == null ? -1 : tm.parkedTransitCount())
                    // Still-armed vs fired: the only way to know a save point actually reached an armed
                    // fault, and therefore the only way to wait for the WORLD AUTOSAVE rather than for
                    // a save some command asked for.
                    + ",\"saveFaultArmed\":"
                    + (spaceStack != null && spaceStack.isSaveFaultArmed()) + "}");
            return;
        }
        // occupy <sx> <sy> <sz>: hold cell (sx,sy,sz) live in the PRODUCTION space manager (an
        // occupant with no ship — the refcount alone). Lets a test fill a small seeded pool and
        // observe a REFUSED entry against real pool pressure without flying N extra ships.
        if (args.length >= 4 && "occupy".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.space.SpaceManager mgr = spaceStack.manager;
            dev.stannismod.stellurgy.space.GalacticCoord coord =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                            ProbeShared.parseIntOr(args[1], 0), ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                            0L, 0L, 0L);
            try {
                int dim = mgr.materialize(coord);
                // worldLoaded is the whole point of a materialize, and the only part of it a test can
                // otherwise not see: the manager's own bookkeeping says "this cell is live in slot N",
                // but that is a record, not the world. When the two disagree every consumer that
                // resolves a ship's world through the binding gets a dimension id with nothing behind it.
                ProbeShared.send(sender, "{\"ok\":true,\"slotDim\":" + dim
                        + ",\"worldLoaded\":"
                        + (net.minecraftforge.common.DimensionManager.getWorld(dim) != null)
                        + ",\"cellKey\":\"" + coord.cellKey() + "\"}");
            } catch (dev.stannismod.stellurgy.space.SpaceManager.PoolExhaustedException full) {
                ProbeShared.send(sender, "{\"ok\":false,\"exhausted\":true}");
            }
            return;
        }
        // release <sx> <sy> <sz> [drop-hold]: drop this test's occupant on cell (sx,sy,sz) and queue the
        // slot world's chunks for unload, offering it to Forge's own tick-end sweep.
        //
        // occupy -> release -> (let ticks pass) -> cell-slot is the only sequence that can observe a
        // cell which is BOUND to a slot but has no occupant ACROSS TICKS. Every other space probe
        // collapses its scenario into one synchronous call precisely so that the auto-unload cannot
        // intervene - which is also why none of them can see what happens when it does.
        //
        // drop-hold additionally clears the pool's keep-loaded hold, so the sweep really can take the
        // world. This is FAULT INJECTION, not a convenience: the hold is what stops this happening in
        // production, and a test that only ever ran with it in place could never exercise the
        // controller's repair of a binding whose world went away by some other route. It is also the
        // positive control for the opposite assertion - "a held slot keeps its world" measures nothing
        // unless the same sequence is shown to remove an unheld one.
        //
        // release <cellKey>: the same release of a GALACTIC cell named by its key — the counterpart
        // of `ledger-settle <shipUuid> <cellKey>`, so an arrangement that took a cell by key gives it
        // back the same way. No drop-hold in this form.
        boolean releaseByKey = args.length == 2 && "release".equalsIgnoreCase(args[0])
                && args[1].indexOf('_') >= 0;
        if (releaseByKey || (args.length >= 4 && "release".equalsIgnoreCase(args[0]))) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.space.SpaceManager mgr = spaceStack.manager;
            dev.stannismod.stellurgy.space.GalacticCoord coord = releaseByKey
                    ? dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[1])
                    : dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                            ProbeShared.parseIntOr(args[1], 0), ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                            0L, 0L, 0L);
            if (coord == null || coord.zone() != null) {
                ProbeShared.send(sender, "{\"error\":\"not a galactic cell key\"}");
                return;
            }
            boolean dropHold = !releaseByKey && args.length >= 5 && "drop-hold".equalsIgnoreCase(args[4]);
            mgr.dematerialize(coord);
            int dim = mgr.slotDimOf(coord);
            if (dropHold) {
                net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, false);
            }
            net.minecraft.world.WorldServer w =
                    net.minecraftforge.common.DimensionManager.getWorld(dim);
            boolean queued = false;
            if (w != null) {
                // Forge queues a dimension for unload from ChunkProviderServer.tick(), once the world
                // holds no chunks at all. Queueing them here reaches that state within a few ticks
                // instead of the minute a natural drain takes: the same drop set, the same sweep, only
                // the waiting is shortened.
                w.getChunkProvider().queueUnloadAll();
                queued = true;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"slotDim\":" + dim + ",\"chunksQueued\":" + queued
                    + ",\"holdDropped\":" + dropHold
                    + ",\"cellKey\":\"" + coord.cellKey() + "\"}");
            return;
        }
        // cell-slot <sx> <sy> <sz>: the three answers about a cell that are supposed to agree - which
        // slot the manager has it bound to, whether the manager counts it as loaded, and whether a world
        // for that slot actually exists. A test polls this to watch them come apart.
        if (args.length >= 4 && "cell-slot".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.space.SpaceManager mgr = spaceStack.manager;
            dev.stannismod.stellurgy.space.GalacticCoord coord =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                            ProbeShared.parseIntOr(args[1], 0), ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                            0L, 0L, 0L);
            int dim = mgr.slotDimOf(coord);
            ProbeShared.send(sender, "{\"ok\":true,\"slotDim\":" + dim
                    + ",\"managerLoaded\":" + mgr.isLoaded(coord)
                    + ",\"worldLoaded\":"
                    + (net.minecraftforge.common.DimensionManager.getWorld(dim) != null)
                    + ",\"cellKey\":\"" + coord.cellKey() + "\"}");
            return;
        }
        // aboard-tag <playerName>: read back the durable "this player is aboard ship X, at Y" record
        // carried by a CONNECTED player - Y being a seat's flight-computer link offset for a seated
        // crew member and a deck point relative to that same computer for one on his feet. READ-ONLY -
        // it never stamps, clears or mints anything - because it is the witness a restart test uses to
        // prove the record existed BEFORE the logout; a witness with side effects would be measuring
        // its own footprint. The seat is reported as the flight-computer link OFFSET the record
        // actually stores, not as a position: every re-assembly rebuilds the ship into a fresh
        // subspace, so only the offset is stable across a jump, an entry or a descent.
        if (args.length >= 2 && "aboard-tag".equalsIgnoreCase(args[0])) {
            net.minecraft.entity.player.EntityPlayerMP target =
                    server.getPlayerList().getPlayerByUsername(args[1]);
            // HEADLESS TIER: the connected-player list is the wrong and only place this used to
            // look, so on a server test — where the player comes from `player ensure-fake` and is
            // never in that list — the witness answered "player not found" about a player that
            // exists. Measured 2026-09-14 by a release contract test whose INDEPENDENT leg could
            // not see its own subject. The fake is matched by name like any other.
            if (target == null && probe.fakePlayer != null
                    && probe.fakePlayer.getName().equals(args[1])) {
                target = probe.fakePlayer;
            }
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"player not found\",\"player\":\""
                        + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipAboardTag.Aboard aboard =
                    dev.stannismod.stellurgy.space.ShipAboardTag.of(target);
            if (aboard == null) {
                // No record, a record of the wrong shape, or an unparseable ship id - the reader
                // collapses all three to "not aboard", and so does this probe.
                ProbeShared.send(sender, "{\"ok\":true,\"tagged\":false}");
                return;
            }
            if (aboard.shipId == null) {
                // Unreachable through the reader (it rejects a record with no ship rather than
                // returning one), but a named error beats an NPE rendered as a JSON blob.
                ProbeShared.send(sender, "{\"error\":\"aboard record incomplete\",\"player\":\""
                        + ProbeShared.escapeJson(target.getName()) + "\"}");
                return;
            }
            // The POSTURE is reported because the two shapes are restored differently - one is
            // re-seated, the other is put back on a deck point - so a test that cannot see it
            // cannot tell "aboard on his feet" from "aboard in his chair". The cell is absent for a
            // ship that is in none (a ship on a planet), which is a legitimate record and not an
            // error: it says which SHIP, not which world.
            ProbeShared.send(sender, "{\"ok\":true,\"tagged\":true,\"shipId\":\"" + aboard.shipId
                    + "\",\"posture\":\"" + aboard.posture + "\""
                    + ",\"cell\":" + (aboard.coord == null
                    ? "null" : "\"" + aboard.coord.cellKey() + "\"")
                    + ",\"afcDx\":" + aboard.afcDx
                    + ",\"afcDy\":" + aboard.afcDy
                    + ",\"afcDz\":" + aboard.afcDz
                    + ",\"standDx\":" + aboard.standDx
                    + ",\"standDy\":" + aboard.standDy
                    + ",\"standDz\":" + aboard.standDz + "}");
            return;
        }
        // ledger-settle <shipUuid> <sx> <sy> <sz> <lx> <ly> <lz>: record a settled ship in the
        // PRODUCTION ledger, so a save + reboot can be asserted to bring it back.
        //
        // The cell is MATERIALIZED first, exactly as every production settle does (the entry on-ramp
        // and a transit arrival both materialize and then settle). A settled ship whose cell is bound
        // to no slot is a state production never reaches, and a probe that manufactured one would let
        // a restart test read back a slot binding no real ship could ever have had.
        //
        // ledger-settle <shipUuid> <cellKey>: the same, at the centre of the GALACTIC cell a key names
        // — the form a key from another verb (`find-giant`, `cell-info`) passes through unchanged. A
        // ZONED key is refused: a key carries no lattice width, so the coordinate it parses to is one
        // no production settle ever holds.
        boolean ledgerSettleByKey = args.length == 3 && "ledger-settle".equalsIgnoreCase(args[0])
                && args[2].indexOf('_') >= 0;
        if (ledgerSettleByKey || (args.length >= 8 && "ledger-settle".equalsIgnoreCase(args[0]))) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"production ledger not live\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipLedger led = spaceStack.ledger;
            dev.stannismod.stellurgy.space.SpaceManager settleMgr = spaceStack.manager;
            int settledSlot;
            dev.stannismod.stellurgy.space.GalacticCoord settleCoord;
            try {
                settleCoord = ledgerSettleByKey
                        ? dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[2])
                        : dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                Long.parseLong(args[2]), Long.parseLong(args[3]), Long.parseLong(args[4]),
                                Long.parseLong(args[5]), Long.parseLong(args[6]), Long.parseLong(args[7]));
                if (settleCoord == null || settleCoord.zone() != null) {
                    ProbeShared.send(sender, "{\"error\":\"not a galactic cell key\"}");
                    return;
                }
                settledSlot = settleMgr.materialize(settleCoord);
                led.settle(java.util.UUID.fromString(args[1]), settleCoord);
            } catch (IllegalArgumentException bad) {
                ProbeShared.send(sender, "{\"error\":\"bad arguments\"}");
                return;
            } catch (dev.stannismod.stellurgy.space.SpaceManager.PoolExhaustedException full) {
                ProbeShared.send(sender, "{\"ok\":false,\"exhausted\":true}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"ledger\":" + led.size()
                    + ",\"slotDim\":" + settledSlot
                    + ",\"cellKey\":\"" + settleCoord.cellKey() + "\"}");
            return;
        }
        // ledger-get <shipUuid>: read the PRODUCTION ledger back.
        //
        // `slotDim` is the dimension the subsystem ATTRIBUTES to this ship — the id a departure hands
        // to DimensionManager.getWorld to find the world it must cut the ship out of. `slotCell` is the
        // cell that dimension is REALLY bound to right now, straight from the slot pool. The two are
        // reported side by side because the interesting failure is not "no world": it is a slot dim
        // that resolves to a world holding somebody else's cell, which reads as success everywhere.
        if (args.length >= 2 && "ledger-get".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"production ledger not live\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipLedger led = spaceStack.ledger;
            dev.stannismod.stellurgy.space.ShipLedger.Entry e;
            try {
                e = led.get(java.util.UUID.fromString(args[1]));
            } catch (IllegalArgumentException bad) {
                ProbeShared.send(sender, "{\"error\":\"bad uuid\"}");
                return;
            }
            if (e == null) {
                ProbeShared.send(sender, "{\"found\":false}");
                return;
            }
            int attributed = spaceStack.manager.slotDimOf(e.coord);
            String boundTo = dev.stannismod.stellurgy.space.SpaceSlotPool.cellKeyFor(attributed);
            ProbeShared.send(sender, "{\"found\":true,\"cell\":\"" + e.cellKey() + "\",\"state\":\"" + e.state
                    + "\",\"slotDim\":" + ProbeShared.slotDimJson(attributed)
                    + ",\"slotBound\":" + (attributed
                    != dev.stannismod.stellurgy.space.SpaceManager.UNBOUND_SLOT)
                    + ",\"slotCell\":\"" + (boundTo == null ? "" : ProbeShared.escapeJson(boundTo))
                    // The world lookup is asked ONLY when the cell really is bound. Handing the
                    // "no world" sentinel to getWorld happens to answer null, i.e. the right thing
                    // for the wrong reason - it is a dimension lookup performed with a number that
                    // is deliberately not a dimension, and the next reader of this line would copy
                    // the pattern somewhere it does not degrade so kindly.
                    + "\",\"slotWorldLoaded\":"
                    + (attributed != dev.stannismod.stellurgy.space.SpaceManager.UNBOUND_SLOT
                    && net.minecraftforge.common.DimensionManager.getWorld(attributed) != null)
                    + "}");
            return;
        }
        // ledger-forget <shipUuid>: drop a ship from the PRODUCTION ledger, the way a descent onto a
        // planet does when the ship leaves the subsystem for good. It arranges the one login outcome a
        // player has to be told about - he comes back aboard something the server has no record of -
        // which is otherwise only reachable by damaging the durable store.
        if (args.length >= 2 && "ledger-forget".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"production ledger not live\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipLedger led = spaceStack.ledger;
            java.util.UUID forgetId;
            try {
                forgetId = java.util.UUID.fromString(args[1]);
            } catch (IllegalArgumentException bad) {
                ProbeShared.send(sender, "{\"error\":\"bad uuid\"}");
                return;
            }
            // Report whether it was there BEFORE, so a test cannot read "the ledger does not know this
            // ship" as success when it never knew it - the arrangement and its own witness in one line.
            boolean wasKnown = led.get(forgetId) != null;
            led.remove(forgetId);
            ProbeShared.send(sender, "{\"ok\":true,\"wasKnown\":" + wasKnown
                    + ",\"found\":" + (led.get(forgetId) != null)
                    + ",\"ledger\":" + led.size() + "}");
            return;
        }
        // pool-idempotence: call the PRODUCTION registerPool entry point again and report whether the
        // pool changed. Registering a second pool would not merely waste dimension ids, it would shift
        // the slot ids out from under everything already bound to the first one.
        if (args.length >= 1 && "pool-idempotence".equalsIgnoreCase(args[0])) {
            java.util.List<Integer> before = dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims();
            int[] returned = dev.stannismod.stellurgy.Stellurgy.serverState().slots.registerPool(
                    Math.max(1, before.size()));
            java.util.List<Integer> after = dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims();
            boolean sameIds = returned.length == before.size();
            for (int i = 0; sameIds && i < returned.length; i++) {
                sameIds = returned[i] == before.get(i);
            }
            ProbeShared.send(sender, "{\"grew\":" + (after.size() != before.size())
                    + ",\"before\":" + before.size() + ",\"after\":" + after.size()
                    + ",\"returnedExisting\":" + sameIds + "}");
            return;
        }
        // save-fault-once: arm a one-shot failure inside the next ship-ledger save point. The subsystem
        // promises that a save which fails part-way keeps the previously persisted fleet and keeps the
        // server running; the real failure behind that promise is a class that will not load, which no
        // fixture can arrange from outside, so it is armed here instead.
        if (args.length >= 1 && "save-fault-once".equalsIgnoreCase(args[0])) {
            if (liveStack() == null) {
                ProbeShared.send(sender, "{\"error\":\"production ledger not live\"}");
                return;
            }
            liveStack().armSaveFaultOnce();
            ProbeShared.send(sender, "{\"ok\":true,\"armed\":true}");
            return;
        }
        // save-now: force an overworld save, which is what drives the production persistence hook.
        if (args.length >= 1 && "save-now".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer overworld = server.getWorld(0);
            if (overworld == null) {
                ProbeShared.send(sender, "{\"error\":\"no overworld\"}");
                return;
            }
            try {
                overworld.saveAllChunks(true, null);
            } catch (Exception e) {
                ProbeShared.send(sender, "{\"error\":\"save failed\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }

        // `transit-setup` lived here and is GONE. It built a bare 3x3x3 stone cube and assembled it:
        // no flight computer, therefore no durable id, therefore not a craft a player could sit in,
        // command or be carried aboard. It was a shape that flew, not a ship.
        //
        // A fixture that cannot be NAMED stopped being merely unrealistic once the crossing began
        // refusing to cut a craft it cannot resolve by identity: `VSShipCrosser.identifyShipToCut`
        // has no positional answer left, so a jump begun on this fixture returns `began:false` and
        // three e2e classes went red on a mechanic that was working. That is the general case, not an
        // accident of one commit — every path that moves a ship now asks WHICH, and a fixture with no
        // answer can only be refused.
        //
        // Its three callers use `transit-setup-piloted`, which builds the same stack around a real
        // craft: a deck, a flight computer, a pilot seat linked to it, a durable id minted on the pad
        // and a ledger row settled the way the entry on-ramp would leave one. A test needing a craft
        // that can actually FLY builds the catalogue's `with-pilot-seat` fixture through the real
        // assembler in the cell `transit-setup-empty` leaves behind.
        //
        // transit-setup-empty: the transit STACK alone (pool of 2 + hyperspace + manager), origin cell
        // materialized but EMPTY. For tests whose subject needs a flyable ship: the piloted setup's bare
        // 3x3 deck has no propulsion (it can neither hold station nor climb), so a test that must FLY
        // builds the real with-pilot-seat fixture in the empty origin cell with the real assembler.
        if (args.length >= 1 && "transit-setup-empty".equalsIgnoreCase(args[0])) {
            int[] transitSlots = dev.stannismod.stellurgy.Stellurgy.serverState().slots.registerAdditionalSlots(2);
            dev.stannismod.stellurgy.Stellurgy.serverState().hyperspace.register();
            // THE SERVER'S OWN SUBSYSTEM. This fixture used to construct a second one — its own
            // clock, its own manager, a binder narrowed so the two could not fight over the pool —
            // and the server never ticked it, so every transit e2e had to drive the jump by hand
            // through `transit-tick`. Those tests then proved what ShipTransitManager DOES and
            // nothing about production driving it: a jump the server stopped ticking would have left
            // them green.
            //
            // The four reasons that stack argued for itself do not survive being asked. A manager
            // that never collects is a config (`spaceCellGcPolicy`). The narrowed binder and the
            // shared lane allocator were treatments for two stacks sharing one pool — with one owner
            // there is nothing to narrow against. And its own clock is unnecessary because the knob
            // for time already exists and touches no world: `stellurgytest space set-clock`.
            probe.transitStack = liveStack();
            if (probe.transitStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            probe.transitMgr = probe.transitStack.manager;
            probe.transitTm = probe.transitStack.transit;
            probe.transitOrigin = dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(7000, 0, 0, 0, 0, 0);
            probe.transitTarget = dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(7001, 0, 0, 0, 0, 0);
            // Nothing is assembled here, so there is no ship to name — and the field is a static, so
            // leaving the previous scenario's value would hand this cell's jump that scenario's ship.
            probe.transitDurableId = null;
            int originDim = probe.transitMgr.materialize(probe.transitOrigin);
            if (net.minecraftforge.common.DimensionManager.getWorld(originDim) == null) {
                ProbeShared.send(sender, "{\"error\":\"origin cell world not loaded\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"originDim\":" + originDim + "}");
            return;
        }
        // transit-setup-piloted: like transit-setup, but the origin cell holds a PILOTED tier-2 ship
        // (advancedFlightComputer + an AFC-linked pilotSeat on a small deck) so the crew-transit e2e can seat
        // a bot and carry it through the jump. Returns the ship anchor, the ship's world position (for
        // `space enter`), and the pilot seat's post-assembly subspace position (for `seat-mount-at`).
        if (args.length >= 1 && "transit-setup-piloted".equalsIgnoreCase(args[0])) {
            int[] transitSlots = dev.stannismod.stellurgy.Stellurgy.serverState().slots.registerAdditionalSlots(2);
            dev.stannismod.stellurgy.Stellurgy.serverState().hyperspace.register();
            // THE SERVER'S OWN SUBSYSTEM. This fixture used to construct a second one — its own
            // clock, its own manager, a binder narrowed so the two could not fight over the pool —
            // and the server never ticked it, so every transit e2e had to drive the jump by hand
            // through `transit-tick`. Those tests then proved what ShipTransitManager DOES and
            // nothing about production driving it: a jump the server stopped ticking would have left
            // them green.
            //
            // The four reasons that stack argued for itself do not survive being asked. A manager
            // that never collects is a config (`spaceCellGcPolicy`). The narrowed binder and the
            // shared lane allocator were treatments for two stacks sharing one pool — with one owner
            // there is nothing to narrow against. And its own clock is unnecessary because the knob
            // for time already exists and touches no world: `stellurgytest space set-clock`.
            probe.transitStack = liveStack();
            if (probe.transitStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            probe.transitMgr = probe.transitStack.manager;
            probe.transitTm = probe.transitStack.transit;
            probe.transitOrigin = dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(7000, 0, 0, 0, 0, 0);
            probe.transitTarget = dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(7001, 0, 0, 0, 0, 0);
            int originDim = probe.transitMgr.materialize(probe.transitOrigin);
            net.minecraft.world.WorldServer w = net.minecraftforge.common.DimensionManager.getWorld(originDim);
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"origin cell world not loaded\"}");
                return;
            }
            net.minecraft.block.Block afcBlock = ForgeRegistries.BLOCKS.getValue(
                    new ResourceLocation("stellurgy", "advancedFlightComputer"));
            net.minecraft.block.Block pilotSeatBlock = ForgeRegistries.BLOCKS.getValue(
                    new ResourceLocation("stellurgy", "pilotSeat"));
            if (afcBlock == null || pilotSeatBlock == null) {
                ProbeShared.send(sender, "{\"error\":\"missing advancedFlightComputer / pilotSeat block\"}");
                return;
            }
            // A small 3x3 stone deck with the AFC and an AFC-linked pilot seat on top, assembled into a ship.
            net.minecraft.block.state.IBlockState stone = net.minecraft.init.Blocks.STONE.getDefaultState();
            for (int dx = 0; dx < 3; dx++) {
                for (int dz = 0; dz < 3; dz++) {
                    w.setBlockState(new net.minecraft.util.math.BlockPos(dx, 64, dz), stone);
                }
            }
            net.minecraft.util.math.BlockPos afcBuild = new net.minecraft.util.math.BlockPos(0, 65, 0);
            net.minecraft.util.math.BlockPos seatBuild = new net.minecraft.util.math.BlockPos(1, 65, 0);
            w.setBlockState(afcBuild, afcBlock.getDefaultState());
            w.setBlockState(seatBuild, pilotSeatBlock.getDefaultState());
            // Link the seat to the AFC while both are still on the pad (the assembler's job in real play); the
            // relative offset is invariant under the ship relocation, so capture/reseat can re-match the seat.
            TileEntity seatTe = w.getTileEntity(seatBuild);
            if (!(seatTe instanceof dev.stannismod.stellurgy.tile.TilePilotSeat)) {
                ProbeShared.send(sender, "{\"error\":\"pilot seat tile missing after placement\"}");
                return;
            }
            ((dev.stannismod.stellurgy.tile.TilePilotSeat) seatTe).linkToFlightComputer(afcBuild);
            // An optional satellite hatch on the same deck — `hatch <primaryMeta>`: the ship-side
            // release's acting surfaces need a hatch ABOARD the craft, inside the footprint the cut
            // takes, so the flight computer's manifest can find it and a confirm packet can name it.
            // It sits at (2,65,0), two blocks off the computer, and rides the assembly like the seat
            // does; the reply carries its offset FROM THE COMPUTER, which is the invariant under the
            // relocation, so a caller never has to assume a coordinate.
            long hatchSatId = -1L;
            boolean withHatch = args.length >= 3 && "hatch".equalsIgnoreCase(args[1]);
            if (withHatch) {
                net.minecraft.item.ItemStack hatchPrimary = new net.minecraft.item.ItemStack(
                        dev.stannismod.stellurgy.api.StellurgyItems.itemSatellitePrimaryFunction, 1,
                        ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE));
                if (dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperty(hatchPrimary) == null) {
                    ProbeShared.send(sender, "{\"error\":\"no primary function registered at that metadata\",\"mode\":\""
                            + ProbeShared.escapeJson(args[2]) + "\"}");
                    return;
                }
                net.minecraft.util.math.BlockPos hatchBuild = new net.minecraft.util.math.BlockPos(2, 65, 0);
                w.setBlockState(hatchBuild, dev.stannismod.stellurgy.api.StellurgyBlocks.blockLoader.getStateFromMeta(1));
                net.minecraft.tileentity.TileEntity hatchTe = w.getTileEntity(hatchBuild);
                if (!(hatchTe instanceof dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch)) {
                    ProbeShared.send(sender, "{\"error\":\"satellite hatch tile missing after placement\"}");
                    return;
                }
                net.minecraft.item.ItemStack hatchChassis = dev.stannismod.stellurgy.command.test.SatelliteVerbs
                        .armedChassis(hatchPrimary, net.minecraft.item.ItemStack.EMPTY, java.util.Collections.emptyList());
                ((dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch) hatchTe)
                        .setInventorySlotContents(0, hatchChassis);
                hatchSatId = dev.stannismod.stellurgy.api.SatelliteRegistry.getSatelliteProperties(hatchChassis).getId();
            }
            // Mint the ship's DURABLE id here, on the pad, before the assembler moves the computer into
            // a shipyard - so the jump below has a name for this craft instead of a position.
            net.minecraft.tileentity.TileEntity afcTe = w.getTileEntity(afcBuild);
            probe.transitDurableId = afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer
                    ? ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) afcTe).getOrCreateShipId()
                    : null;
            // The assembler RETURNS this ship's identity, and the reply carries it. Every scenario of a
            // class shares one origin slot dim and one anchor, so an arrangement that asks about "the ship
            // at (1,64,1)" gets whichever craft that lookup happens to reach - in practice the first ship
            // ever assembled there, long since departed and holding an empty yard. The caller that BUILT
            // the ship is the one caller that never has to guess.
            // The FOOTPRINT: the 3x3 deck at y=64 and the computer + seat standing on it at y=65.
            // This used to pass `anchor` = (1,64,1), a STONE BLOCK of the deck, while the flight
            // computer sat at (0,65,0) — so the craft was assembled with no name and took a
            // substrate-minted id, and this reply then carried TWO ids for one ship. The footprint
            // form cannot express that mistake.
            // CUT AND PASTE, the way the rocket assembler does it. The fixture used to hand the
            // assembly a bare anchor; the assembly now takes the SNAPSHOT that was pasted, which is
            // what production always had and this fixture never did. Pasted back at the same origin
            // rather than lifted: production lifts one block to sever the craft from its pad, and
            // this build stands in void with no pad, so a lift would only move every coordinate the
            // tests address.
            dev.stannismod.stellurgy.util.StorageChunk pilotedBuild =
                    dev.stannismod.stellurgy.util.StorageChunk.cutWorldBB(w,
                            new net.minecraft.util.math.AxisAlignedBB(0, 64, 0, 3, 66, 3));
            if (pilotedBuild == null) {
                ProbeShared.send(sender, "{\"error\":\"could not cut the piloted fixture build\"}");
                return;
            }
            pilotedBuild.pasteInWorld(w, 0, 64, 0);
            java.util.UUID pilotedShip =
                    dev.stannismod.stellurgy.integration.vs.VSIntegration.assembleTier2Ship(
                            w, pilotedBuild, 0, 64, 0);
            // SETTLE the ship in this stack's own ledger, the way the entry on-ramp would have. Without
            // it the fixture is a ship that is nowhere: production never has a craft sitting in a cell
            // with no ledger row, and anything that asks the ledger where this ship IS - a short jump,
            // a seam carry, a descent - correctly refuses to act on a ship it cannot place. Written on
            // THIS stack's ledger, not the attached subsystem's: the two are different objects here.
            if (probe.transitDurableId != null) {
                probe.transitStack.ledger.settle(probe.transitDurableId, probe.transitOrigin);
            }
            // Assembly is DEFERRED, not threaded: `queueShipSpawn` only enqueues, and the manager's
            // own tick drains that queue. So the seat + ship world pos are NOT queryable
            // yet. The caller links on this craft's own `ship_usable` (by its durable id), then reads the
            // post-assembly pilot-seat subspace pos + ship world pos via `vs find-seat <dim> id <shipId>`.
            ProbeShared.send(sender, "{\"ok\":true,\"originDim\":" + originDim
                    + ",\"anchorX\":1,\"anchorY\":64,\"anchorZ\":1"
                    + ",\"shipId\":\"" + (pilotedShip == null ? "" : pilotedShip) + "\""
                    + ",\"durableId\":\"" + (probe.transitDurableId == null ? "" : probe.transitDurableId) + "\""
                    + (withHatch ? ",\"hatchDX\":2,\"hatchDY\":0,\"hatchDZ\":0,\"hatchSatId\":" + hatchSatId : "")
                    + "}");
            return;
        }
        // transit-begin <originDim> <ax> <ay> <az> <speedBlocksPerTick> [body <dim>]: start the jump —
        // to the fixture's empty neighbour cell, or, with `body`, to that dimension's launch address.
        //
        // The speed is REQUIRED, and it used to default to 5M. That default was harmless while there
        // was one mechanism and it only sized the park; it stopped being harmless the moment the
        // computed duration began choosing between hyperspace and a direct cell-to-cell crossing.
        // At the setup's one-sector spacing (4M blocks) 5M crosses in a single tick, so the default
        // silently picked the direct path for every caller that did not think about it — including
        // every test written to exercise hyperspace. A caller now says which flight it wants.
        //
        // The arithmetic a caller needs: ticks = ceil(4M / speed), and a jump of at most
        // ShipTransitManager.DIRECT_CROSSING_MAX_TICKS ticks is performed as one crossing. So
        // speed >= 25_000 is a direct hop and speed <= 20_000 is a real flight with a park in it.
        // transit-name <dim> <vsShipUuid>: tell the transit stack WHICH craft the next jump is about,
        // for a fixture the stack did not build itself. `transit-setup-piloted` mints the durable id
        // on its own pad; a scenario that assembles a flyable ship with the real assembler has a
        // computer that minted one too, but the stack never heard of it, and `transit-begin` then
        // departs under the synthetic "t" — a jump production never performs, because its caller IS
        // the flight computer. Measured 2026-09-05 on two client scenarios: the nameless capture found
        // no computer at the anchor, carried nobody, and the ledger — which never saw "t" — sent the
        // relogging pilot to spawn as SHIP_UNKNOWN. Resolved by IDENTITY: the physics id names the
        // shipyard, the computer in it names the craft.
        if (args.length >= 3 && "transit-name".equalsIgnoreCase(args[0])) {
            if (probe.transitTm == null) {
                ProbeShared.send(sender, "{\"error\":\"transit not set up\"}");
                return;
            }
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer w = net.minecraftforge.common.DimensionManager.getWorld(dim);
            java.util.UUID vsUuid = null;
            try {
                vsUuid = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException ignored) {
                // reported below as afcFound:false
            }
            net.minecraft.util.math.BlockPos afcPos = w == null || vsUuid == null ? null
                    : dev.stannismod.stellurgy.integration.vs.VSIntegration.flightComputerOf(w, vsUuid);
            net.minecraft.tileentity.TileEntity afcTe = afcPos == null ? null : w.getTileEntity(afcPos);
            probe.transitDurableId = afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer
                    ? ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) afcTe).getOrCreateShipId()
                    : null;
            ProbeShared.send(sender, "{\"ok\":true,\"afcFound\":" + (afcTe != null)
                    + ",\"durableId\":\"" + (probe.transitDurableId == null ? "" : probe.transitDurableId) + "\""
                    + (afcPos == null ? "" : ",\"afcX\":" + afcPos.getX() + ",\"afcY\":" + afcPos.getY()
                                             + ",\"afcZ\":" + afcPos.getZ()) + "}");
            return;
        }
        if (args.length >= 6 && "transit-begin".equalsIgnoreCase(args[0])) {
            if (probe.transitTm == null) {
                ProbeShared.send(sender, "{\"error\":\"transit not set up\"}");
                return;
            }
            int originDim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.util.math.BlockPos anchor = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            // The caller names the BUILD pad, which is where the ship was assembled FROM — after
            // assembly its blocks live in a subspace shipyard and the pad is empty air. Production's
            // caller (JumpTrigger) never has this problem: it is the flight computer, so it passes its
            // own live position. Resolve the same thing here, by IDENTITY rather than by proximity, so
            // a departure that reads the ship's pose off this anchor reads a real block.
            net.minecraft.world.WorldServer originWorld =
                    net.minecraftforge.common.DimensionManager.getWorld(originDim);
            boolean anchorRelocated = false;
            if (probe.transitDurableId != null && originWorld != null) {
                for (net.minecraft.tileentity.TileEntity te
                        : new java.util.ArrayList<>(originWorld.loadedTileEntityList)) {
                    if (te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer
                            && probe.transitDurableId.equals(((dev.stannismod.stellurgy.tile
                            .TileAdvancedFlightComputer) te).shipIdOrNull())) {
                        anchor = te.getPos();
                        anchorRelocated = true;
                        break;
                    }
                }
            }
            long speed = Math.max(1L, Long.parseLong(args[5]));
            // `body <dim>` aims the jump AT A BODY — the production launch address of that dimension,
            // the same resolution `launch-cell` reports — instead of the fixture's empty neighbour
            // cell. An empty cell has nothing to stand off from, so an arrival there cannot tell a
            // standoff from its absence; this is the target that can.
            if (args.length >= 8 && "body".equalsIgnoreCase(args[6])) {
                dev.stannismod.stellurgy.universe.SystemBody body =
                        dev.stannismod.stellurgy.space.SpaceSubsystem.launchBody(
                                ProbeShared.parseIntOr(args[7], Integer.MIN_VALUE));
                if (body == null) {
                    ProbeShared.send(sender, "{\"error\":\"no launch body for dim " + args[7] + "\"}");
                    return;
                }
                probe.transitTarget = body.addressAt(dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
            }
            // Depart under the fixture's own DURABLE id, so the crossing resolves the ship it was told
            // about instead of whatever craft is nearest an anchor every scenario here reuses. The
            // synthetic "t" remains for fixtures that assembled nothing to name.
            //
            // The durable id, NOT the physics mod's uuid: passing the latter was tried and broke every
            // scenario of this class (each jump began and settled on the first tick), because that value
            // is not what the transit, the re-seat and the ledger are keyed by. The durable id is.
            String departingShip = probe.transitDurableId == null ? "t" : probe.transitDurableId.toString();
            boolean began = probe.transitTm.beginTransit(departingShip, probe.transitOrigin, originDim, anchor,
                    probe.transitTarget, speed);
            // HOW MANY the departure actually picked up. `began` says the crossing happened; it says
            // nothing about whether anyone came, and a jump that carries nobody looks identical from
            // here — no chat, no crew moved, and the first failing assertion is three steps later
            // about a client in the wrong dimension.
            ProbeShared.send(sender, "{\"ok\":true,\"began\":" + began + ",\"shipId\":\"" + departingShip
                    + "\",\"crew\":" + probe.transitTm.crewCountOf(departingShip)
                    + ",\"anchorRelocated\":" + anchorRelocated
                    + ",\"anchorX\":" + anchor.getX() + ",\"anchorY\":" + anchor.getY()
                    + ",\"anchorZ\":" + anchor.getZ()
                    + ",\"inTransit\":" + probe.transitTm.inTransitCount() + "}");
            return;
        }
        // transit-status: the same report `transit-tick` produces, WITHOUT advancing anything.
        //
        // The two were one verb until 2026-09-08, and that conflation was the defect: a caller who
        // only wanted to read `hyperDim` or `inTransit` had to drive the jump to get it, which for a
        // test whose subject is a jump still being IN FLIGHT pushes its own subject towards the exit.
        // Since the fixture runs on the server's own subsystem the jump advances on the server tick
        // anyway, so reading and driving had no reason left to be the same call.
        //
        // WHY THIS ONE KEEPS THE SCAFFOLD GATE, where `entry-status` gave its up. Half of this report
        // is not a world fact: `poseX/Y/Z`, `shipY`, `poseDist` and `targetDim` all describe the cell
        // the SCENARIO aimed its jump at (`transitTarget`), and `crossing` is about the ship IT named.
        // `liveStack()` cannot supply either — there is no such thing as "the server's target cell" —
        // so a report built without the setup would answer about a coordinate nobody chose. The world
        // question this verb is often ASKED instead — is any jump in the air — belongs to
        // `subsystem-status`, which reads `transits` straight off the live stack and needs no fixture.
        if (args.length >= 1 && "transit-status".equalsIgnoreCase(args[0])) {
            if (probe.transitTm == null) {
                ProbeShared.send(sender, "{\"error\":\"transit not set up\"}");
                return;
            }
            sendTransitReport(sender);
            return;
        }
        // transit-progress <durableShipId>: one LIVE flight's progress and the space clock, in one answer —
        // whether the server's own transit manager holds the ship in flight, the blocks it has left, and the
        // clock the flight is priced on. Read-only. The two are read together because a skip moves both at
        // once, and a comparison of them is only about one instant if they come from one read.
        if (args.length >= 2 && "transit-progress".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem progressStack = liveStack();
            if (progressStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipTransitManager progressTm = progressStack.transit;
            ProbeShared.send(sender, "{\"ok\":true,\"shipId\":\"" + ProbeShared.escapeJson(args[1]) + "\""
                    + ",\"inTransit\":" + progressTm.isInTransit(args[1])
                    + ",\"remaining\":" + progressTm.remainingDistance(args[1])
                    + ",\"spaceClock\":" + dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock() + "}");
            return;
        }
        // transit-tick: advance the transit, then report exactly what `transit-status` reports.
        //
        // An ACCELERATOR, no longer the thing that moves a jump: the server ticks the transit like
        // any other subsystem. It stays because a long leg is still faster to compress than to wait
        // out, and it repeats the SAME tick -- it does not change what a tick does.
        if (args.length >= 1 && "transit-tick".equalsIgnoreCase(args[0])) {
            if (probe.transitTm == null) {
                ProbeShared.send(sender, "{\"error\":\"transit not set up\"}");
                return;
            }
            // transit-tick [count] — advance the jump `count` server ticks in ONE round trip.
            //
            // The count is not a convenience: a flight is only a flight if it is longer than
            // ShipTransitManager.DIRECT_CROSSING_MAX_TICKS, so every test of the hyperspace path now
            // has to drive at least that many ticks, and one probe call per tick makes a 200-tick
            // flight 200 round trips. It repeats the SAME tick — it does not change what a tick does.
            int ticksToRun = args.length >= 2 ? Math.max(1, Math.min(2000, ProbeShared.parseIntOr(args[1], 1))) : 1;
            for (int t = 0; t < ticksToRun; t++) {
                probe.transitTm.tick();
                if (probe.transitStack != null) {
                    probe.transitStack.cellCrossings.tick();
                }
            }
            // Both mechanisms are advanced above. A jump short enough is performed as a single
            // cell-to-cell crossing rather than flown, and its settle is driven by the crossing
            // controller, not by the transit map. Ticking only one of them would make "advance the
            // jump" mean different things depending on which mechanism the speed selected — and the
            // arrival acceptance is meant to be SHARED between them, not written twice.
            sendTransitReport(sender);
            return;
        }
        // loose-body <dim> <x> <y> <z>: drop ONE item entity at a world point, and
        // loose-body-count <dim> <x> <y> <z> <radius>: how many item entities are within radius of one.
        //
        // The pair exists because a jump's promise about non-crew bodies has no other observer. A crew
        // member reports himself through his own client; a dropped item reports nothing, and the only
        // honest question about it is "is it there". Deliberately an ITEM rather than a mob: an item
        // has no AI to walk it out of the volume under test, so a body that moved between the arrange
        // and the assert moved because something moved it.
        if (args.length >= 5 && "loose-body".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer w = server.getWorld(ProbeShared.parseIntOr(args[1], 0));
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            double bx = ProbeShared.parseDoubleOr(args[2], 0), by = ProbeShared.parseDoubleOr(args[3], 0),
                    bz = ProbeShared.parseDoubleOr(args[4], 0);
            net.minecraft.entity.item.EntityItem body = new net.minecraft.entity.item.EntityItem(
                    w, bx, by, bz, new net.minecraft.item.ItemStack(net.minecraft.init.Items.DIAMOND));
            body.motionX = 0;
            body.motionY = 0;
            body.motionZ = 0;
            // A dropped item despawns after 5 minutes and cannot be picked up for the first 10 ticks;
            // neither matters over a jump, but the pickup delay is set anyway so nothing sweeps it up.
            body.setPickupDelay(Integer.MAX_VALUE);
            w.spawnEntity(body);
            // Whether production would call this body ABOARD, at the moment it is dropped. Without it a
            // test can only ask "is something near the ship", which a body falling past the ship also
            // satisfies — and the difference between those two is the whole subject.
            String vsShipId = args.length >= 6 ? args[5] : null;
            boolean aboard = false;
            if (vsShipId != null) {
                net.minecraft.util.math.AxisAlignedBB stay = dev.stannismod.stellurgy.integration.vs
                        .VSIntegration.subspaceStayRegion(w, vsShipId, 1.0);
                double[] local = dev.stannismod.stellurgy.integration.vs.VSIntegration
                        .toShipFrameFor(w, vsShipId, bx, by, bz);
                aboard = stay != null && local != null && stay.contains(
                        new net.minecraft.util.math.Vec3d(local[0], local[1], local[2]));
            }
            // BOTH identities, and the uuid is the one that survives. A crossing stows an aboard body
            // to NBT, kills it, and re-creates it on the far side (`AboardBodies`), so the int
            // entityId is re-minted from the JVM counter while the uuid round-trips through the NBT.
            // A caller that followed a body by entityId across a crossing would be told it is gone.
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + body.getEntityId()
                    + ",\"uuid\":\"" + body.getUniqueID() + "\""
                    + ",\"aboard\":" + aboard + "}");
            return;
        }
        if (args.length >= 6 && "loose-body-count".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer w = server.getWorld(ProbeShared.parseIntOr(args[1], 0));
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            double bx = ProbeShared.parseDoubleOr(args[2], 0), by = ProbeShared.parseDoubleOr(args[3], 0),
                    bz = ProbeShared.parseDoubleOr(args[4], 0), r = ProbeShared.parseDoubleOr(args[5], 8);
            // Bring the region in before counting what is in it. A cell with no player in it lets its
            // chunks go dormant, and an entity in a dormant chunk is saved rather than lost - but it
            // is not in `loadedEntityList`, so a count taken over a sleeping region reports zero and
            // reads as "it is not there". That is a measurement of chunk residency wearing the
            // clothes of a measurement about the world's contents, and it cost a day of hunting a
            // carriage bug that did not exist.
            for (int cx = net.minecraft.util.math.MathHelper.floor((bx - r) / 16.0);
                 cx <= net.minecraft.util.math.MathHelper.floor((bx + r) / 16.0); cx++) {
                for (int cz = net.minecraft.util.math.MathHelper.floor((bz - r) / 16.0);
                     cz <= net.minecraft.util.math.MathHelper.floor((bz + r) / 16.0); cz++) {
                    w.getChunkProvider().provideChunk(cx, cz);
                }
            }
            java.util.List<net.minecraft.entity.item.EntityItem> found = w.getEntitiesWithinAABB(
                    net.minecraft.entity.item.EntityItem.class,
                    new net.minecraft.util.math.AxisAlignedBB(bx, by, bz, bx, by, bz).grow(r));
            // The count alone cannot say WHICH way it failed. Zero is the answer when a body was
            // never carried here, when it was carried and has drifted off, and when it is here and
            // the point being measured from is wrong — three different defects with one reading. So
            // the NEAREST body in the whole world is reported beside the count, with its position and
            // its distance, and absence is a value rather than a missing field: nothing here at all
            // answers found:false with a distance of -1, which no real body can produce.
            net.minecraft.entity.item.EntityItem nearest = null;
            double best = Double.MAX_VALUE;
            for (net.minecraft.entity.Entity e : w.loadedEntityList) {
                if (!(e instanceof net.minecraft.entity.item.EntityItem) || e.isDead) {
                    continue;
                }
                double dx = e.posX - bx, dy = e.posY - by, dz = e.posZ - bz;
                double d2 = dx * dx + dy * dy + dz * dz;
                if (d2 < best) {
                    best = d2;
                    nearest = (net.minecraft.entity.item.EntityItem) e;
                }
            }
            Map<String, Object> loose = new LinkedHashMap<>();
            loose.put("ok", true);
            loose.put("count", found.size());
            loose.put("nearestFound", nearest != null);
            loose.put("nearestDist", nearest == null ? -1.0 : Math.sqrt(best));
            loose.put("nearestX", nearest == null ? 0.0 : nearest.posX);
            loose.put("nearestY", nearest == null ? 0.0 : nearest.posY);
            loose.put("nearestZ", nearest == null ? 0.0 : nearest.posZ);
            // What it is DOING, not only where it is: a body at rest on a deck and a body falling
            // past it can occupy the same point one tick apart, and only the motion tells them apart.
            loose.put("nearestMotionY", nearest == null ? 0.0 : nearest.motionY);
            loose.put("itemsInWorld", probe.vs.countLooseItems(w));
            ProbeShared.send(sender, ProbeShared.jsonMap(loose));
            return;
        }
        // loose-body-find <uuid> <dim> [vsShipId]: is the body NAMED by <uuid> in <dim>, where is it,
        // and does production still call it aboard <vsShipId>.
        //
        // <p>THE CALLER NAMES THE WORLD. It knows which one it means — the slot its ship was in, or the
        // slot its ship arrived in — and a sweep over "whatever is loaded" would be a lookup answering
        // about wherever it happened to find something. It also cannot work here: a slot world with no
        // player in it unloads, and a sweep then reports the body missing when what is missing is the
        // world. Measured 2026-08-25: `searched:[0,3]` for a body dropped into a slot dim, one command
        // earlier, on a ship production had just called aboard.
        //
        // <p>The named world is brought up if it is down (the same `vsWorld` every other verb here
        // uses), and with a ship id the ship's own footprint is loaded first — an entity is restored
        // with ITS CHUNK, so a world that is merely up holds nothing yet. What that buys is a
        // `found:false` that means "not on that ship", which is the reading the caller wants, rather
        // than "nothing is loaded there", which is a statement about the harness.
        //
        // <p>BY UUID, not by entityId. A crossing stows an aboard body to NBT, kills it and re-creates
        // it on the far side, so the int id is re-minted while the uuid round-trips (`Entity`'s NBT
        // carries it). Following a body by entityId across the very crossing under test would report
        // it lost every time.
        //
        // <p>It replaces `loose-body-count` for anything past a cell face: that walks CHUNKS through
        // `getEntitiesWithinAABB`, and a carried ship sits at a pose around 16M blocks out where none
        // are loaded — measured as 0 immediately after a drop, and still 0 after 200 ticks.
        if (args.length >= 3 && "loose-body-find".equalsIgnoreCase(args[0])) {
            java.util.UUID wanted;
            try {
                wanted = java.util.UUID.fromString(args[1]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"body id is not a uuid\"}");
                return;
            }
            int dim = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer w = probe.vs.vsWorld(sender, dim);
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            String vsShipId = args.length >= 4 ? args[3] : null;
            // The ship's own chunks FIRST. A body that was carried is standing on that ship, so this is
            // where it comes back from disk; without it the uuid map is empty and every answer is
            // `false` for reasons that have nothing to do with the crossing.
            double[] shipPos = vsShipId == null ? null
                    : dev.stannismod.stellurgy.integration.vs.VSIntegration.shipStateById(w, vsShipId);
            if (shipPos != null) {
                int cx = ((int) shipPos[0]) >> 4, cz = ((int) shipPos[2]) >> 4;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        w.getChunkProvider().provideChunk(cx + dx, cz + dz);
                    }
                }
            }
            net.minecraft.entity.Entity body = w.getEntityFromUuid(wanted);
            if (body == null) {
                // ABSENCE AS A VALUE, and beside it what the search actually covered: whether the world
                // was up, and whether the ship it was asked about resolved at all. "not found" with
                // `shipResolved:false` is a broken arrangement; with `shipResolved:true` it is the
                // finding.
                ProbeShared.send(sender, "{\"ok\":true,\"found\":false,\"dim\":" + dim
                        + ",\"shipResolved\":" + (vsShipId == null ? "null" : shipPos != null) + "}");
                return;
            }
            // Whether production would STILL call this body aboard. Reported beside the position
            // because "it arrived" and "it arrived on the deck" are different claims, and a crossing
            // can satisfy the first while failing the second.
            String aboardJson = "null";
            if (vsShipId != null) {
                net.minecraft.util.math.AxisAlignedBB stay = dev.stannismod.stellurgy.integration.vs
                        .VSIntegration.subspaceStayRegion(w, vsShipId, 1.0);
                double[] local = dev.stannismod.stellurgy.integration.vs.VSIntegration
                        .toShipFrameFor(w, vsShipId, body.posX, body.posY, body.posZ);
                aboardJson = Boolean.toString(stay != null && local != null && stay.contains(
                        new net.minecraft.util.math.Vec3d(local[0], local[1], local[2])));
            }
            ProbeShared.send(sender, "{\"ok\":true,\"found\":true,\"dim\":" + dim
                    + ",\"entityId\":" + body.getEntityId()
                    + ",\"x\":" + body.posX + ",\"y\":" + body.posY + ",\"z\":" + body.posZ
                    + ",\"shipResolved\":" + (vsShipId == null ? "null" : shipPos != null)
                    + ",\"aboard\":" + aboardJson + "}");
            return;
        }
        // transit-refresh: run the periodic re-cut of every parked ship's block snapshot, on demand.
        //
        // `refreshed` is how many transits actually got a FRESH cut from hyperspace this call, and it is
        // the only honest instrument for "the parked ship was re-cut": every transit carries a snapshot
        // from the moment it departs (the floor cut of the source ship), so the mere presence of one
        // says nothing about whether hyperspace was ever read. A test waiting on the async hyperspace
        // assembly polls THIS, not the export.
        if (args.length >= 1 && "transit-refresh".equalsIgnoreCase(args[0])) {
            if (probe.transitTm == null) {
                ProbeShared.send(sender, "{\"error\":\"transit not set up\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"refreshed\":" + probe.transitTm.refreshSnapshots() + "}");
            return;
        }
        // transit-export: stash the durable records of every in-flight transit (exactly what onWorldSave
        // persists). This does NO world work - the snapshots it reports were cut by transit-refresh or by
        // the departure's own floor cut.
        if (args.length >= 1 && "transit-export".equalsIgnoreCase(args[0])) {
            if (probe.transitTm == null) {
                ProbeShared.send(sender, "{\"error\":\"transit not set up\"}");
                return;
            }
            probe.transitExport = probe.transitTm.exportTransits();
            boolean hasSnapshot = !probe.transitExport.isEmpty() && probe.transitExport.get(0).snapshot != null;
            ProbeShared.send(sender, "{\"ok\":true,\"count\":" + probe.transitExport.size()
                    + ",\"hasSnapshot\":" + hasSnapshot + "}");
            return;
        }
        // transit-claim: hand the probe stack's in-flight records to the PRODUCTION transit manager, so
        // the jump this stack started becomes a jump production knows about — it goes into production's
        // durable save at the next save point and comes back through production's restore on the next
        // boot. Without it the probe's jump is invisible to production, and the hull it parks in
        // hyperspace looks to the boot reconciliation exactly like a hull no record claims: something to
        // collect. Being claimed is the difference between a ship in flight and abandoned debris, so a
        // test whose parked ship must SURVIVE a restart has to give production the claim.
        if (args.length >= 1 && "transit-claim".equalsIgnoreCase(args[0])) {
            if (probe.transitTm == null) {
                ProbeShared.send(sender, "{\"error\":\"transit not set up\"}");
                return;
            }
            dev.stannismod.stellurgy.space.SpaceSubsystem prodStack = liveStack();
            dev.stannismod.stellurgy.space.ShipTransitManager prod =
                    prodStack == null ? null : prodStack.transit;
            if (prod == null) {
                ProbeShared.send(sender, "{\"error\":\"production transit manager is not up\"}");
                return;
            }
            int claimed = 0;
            for (dev.stannismod.stellurgy.space.TransitRecord r : probe.transitTm.exportTransits()) {
                prod.importTransit(r);
                claimed++;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"claimed\":" + claimed
                    + ",\"inTransit\":" + prod.inTransitCount() + "}");
            return;
        }
        // transit-restore: simulate a restart. THROW AWAY the live transit manager (its parked hyperspace
        // ship is orphaned and can never arrive) and rebuild it from the persisted records ALONE. A restored
        // transit holds no hyperspace ship, so its arrival can only PASTE the persisted snapshot into the
        // target cell (completeRestored) - the honest proof that an in-flight jump survives a restart.
        if (args.length >= 1 && "transit-restore".equalsIgnoreCase(args[0])) {
            if (probe.transitMgr == null || probe.transitExport == null) {
                ProbeShared.send(sender, "{\"error\":\"nothing exported to restore\"}");
                return;
            }
            // A restart rebuilds the transit manager, NOT the lanes: hyperspace is the world, and its
            // lane bookkeeping is what a restored transit re-reserves its own lane out of. A fresh
            // allocator here would hand lane 0 to the next departure while the restored jump still
            // claims it.
            probe.transitTm = new dev.stannismod.stellurgy.space.ShipTransitManager(
                    probe.transitMgr,
                    dev.stannismod.stellurgy.Stellurgy.serverState().hyperspace.lanes(),
                    new dev.stannismod.stellurgy.space.VSShipCrosser());
            probe.transitTm.setFrames(dev.stannismod.stellurgy.space.SpaceSubsystem::cellFrameOriginAt);
            for (dev.stannismod.stellurgy.space.TransitRecord r : probe.transitExport) {
                probe.transitTm.importTransit(r);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"inTransit\":" + probe.transitTm.inTransitCount() + "}");
            return;
        }
        // entry-setup [needSlots]: ARRANGE the server's own entry on-ramp for a scenario — make sure
        // hyperspace is registered, check the server's slot pool can hold what the scenario is about
        // to ask of it, and report the pool.
        //
        // <p>{@code needSlots} is a REQUIREMENT, not a growth command: it says how many cells this
        // scenario expects to be live at once, and a pool smaller than that is refused loudly here
        // rather than surfacing later as a cell that would not materialize. It used to APPEND that
        // many fresh dimensions to the pool on every call — see the note at the registration below
        // for why that is gone.
        //
        // <p>It builds NOTHING. It used to construct a second subsystem and install it over the
        // server's, on the reasoning that a scenario wants its own clock, its own GC policy and a
        // binder narrowed to its own slots. What that actually bought was two live subsystems whose
        // relative visibility depended on which accessor a verb happened to use, and the narrowing
        // was a defence against a problem only the second subsystem created: ONE manager tracks its
        // own bindings, so no scenario can be handed a slot another one is still using. The remaining
        // two knobs are not worth a second stack — the production GC thresholds (24 h, 4096 cells)
        // cannot fire inside a scenario, and the space clock is the server's and is settable through
        // `set-clock`.
        if (args.length >= 1 && "entry-setup".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem live = liveStack();
            if (live == null) {
                // Not survivable-and-quiet: with no subsystem the production on-ramp this fixture
                // exists to drive is not there at all, and every assertion downstream would be
                // measuring its absence.
                ProbeShared.send(sender, "{\"error\":\"the server has no space subsystem\"}");
                return;
            }
            // THE SERVER'S OWN POOL, and nothing appended to it.
            //
            // This used to call `registerAdditionalSlots(n)`, whose own javadoc calls it "the
            // non-idempotent primitive: each call grows the pool" — two FRESH Forge dimensions minted
            // per call, 19 call sites across 9 classes, and never given back: `entry-clear` unloads
            // the WORLDS and leaves the ids in the pool for the rest of the boot.
            //
            // The reason written beside it — "so a scenario's scratch worlds cannot collide with the
            // pool the server already owns" — died when this verb stopped installing a second
            // subsystem. The paragraph above says so itself: the narrowing was a defence against a
            // problem only that second stack created, and ONE manager tracks its own bindings, so no
            // scenario can be handed a slot another one is still using. The defence outlived the
            // threat, and what it left behind was a per-scenario arrangement quietly growing a global
            // registry, with the scenario's cells free to bind into slots nobody pumps.
            //
            // `spaceCellPoolSize` (10 by default) is the number a server runs on, so it is the number
            // a scenario should be arranged against too: a fixture that needs a bigger pool than
            // production has is testing a world the player never gets.
            java.util.List<Integer> pool = dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims();
            probe.entrySlotDims = new int[pool.size()];
            for (int i = 0; i < probe.entrySlotDims.length; i++) {
                probe.entrySlotDims[i] = pool.get(i);
            }
            if (probe.entrySlotDims.length == 0) {
                ProbeShared.send(sender, "{\"error\":\"the server's slot pool is empty - the space subsystem "
                        + "registers it at startup, so this means it never started\"}");
                return;
            }
            int needSlots = args.length >= 2 ? ProbeShared.parseIntOr(args[1], 1) : 1;
            if (probe.entrySlotDims.length < needSlots) {
                ProbeShared.send(sender, "{\"error\":\"the scenario needs " + needSlots + " live cells and the "
                        + "server's pool holds " + probe.entrySlotDims.length + " - raise spaceCellPoolSize"
                        + " rather than minting scratch dimensions\",\"pool\":" + probe.entrySlotDims.length
                        + ",\"needSlots\":" + needSlots + "}");
                return;
            }
            // Registering hyperspace upfront mirrors the production start — idempotent, and no world
            // loads until a first jump. (The `transit-setup-*` probes arrange the SAME server stack;
            // they hold their own handles to it only because their report describes a target cell the
            // SCENARIO chose, which no world reader can supply.)
            dev.stannismod.stellurgy.Stellurgy.serverState().hyperspace.register();
            StringBuilder sb = new StringBuilder("{\"ok\":true,\"dims\":[");
            for (int i = 0; i < probe.entrySlotDims.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(probe.entrySlotDims[i]);
            }
            ProbeShared.send(sender, sb.append("]}").toString());
            return;
        }
        // auto-takeoff <dim> id <shipUuid> [toggle|status] | auto-takeoff <dim> [toggle|status]: press/read
        // the auto-takeoff key on a pilot seat's AFC (the production seat->AFC call server-side) — the
        // client keybind's server effect, bisected from the keybind/packet layer. `toggle` (default)
        // presses it; `status` reads only. Reports afcResolved, the craft's motion slot `state` and its
        // `target` (`orbit <dim>` for a take-off), and the seat it acted through.
        //
        // PREFER THE ID FORM. The bare form takes the FIRST TilePilotSeat in the world's
        // loadedTileEntityList, which is an arrival order and not an identity: on a world holding two
        // craft it presses a stranger's key and answers that stranger's slot, while the caller's
        // ship sits still and every later altitude assertion reads a ship nobody commanded. The id form
        // resolves the seat inside THAT ship's own subspace shipyard, so a wrong ship is unreachable
        // rather than merely unlikely. <shipUuid> is the PHYSICS id (what `ship-info`/`find-seat` speak);
        // a caller holding a durable Stellurgy id crosses with `vs ship-uuid <dim> <durableId>`.
        if (args.length >= 2 && "auto-takeoff".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = probe.vs.vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            boolean takeoffById = args.length >= 4 && "id".equalsIgnoreCase(args[2]);
            int modeArg = takeoffById ? 4 : 2;
            boolean read = args.length > modeArg && "status".equalsIgnoreCase(args[modeArg]);
            dev.stannismod.stellurgy.tile.TilePilotSeat seat = null;
            net.minecraft.util.math.BlockPos seatPos = null;
            String takeoffShipId = null;
            if (takeoffById) {
                java.util.UUID takeoffShip;
                try {
                    takeoffShip = java.util.UUID.fromString(args[3]);
                } catch (IllegalArgumentException notAUuid) {
                    ProbeShared.send(sender, "{\"error\":\"auto-takeoff id needs a well-formed uuid\"}");
                    return;
                }
                takeoffShipId = takeoffShip.toString();
                seatPos = ProbeShared.pilotSeatInYard(world, dev.stannismod.stellurgy.integration.vs
                        .VSIntegration.shipyardBoundsOf(world, takeoffShip));
                TileEntity seatTe = seatPos == null ? null : world.getTileEntity(seatPos);
                if (seatTe instanceof dev.stannismod.stellurgy.tile.TilePilotSeat) {
                    seat = (dev.stannismod.stellurgy.tile.TilePilotSeat) seatTe;
                }
            } else {
                for (TileEntity te : world.loadedTileEntityList) {
                    if (te instanceof dev.stannismod.stellurgy.tile.TilePilotSeat) {
                        seat = (dev.stannismod.stellurgy.tile.TilePilotSeat) te;
                        seatPos = te.getPos();
                        break;
                    }
                }
            }
            String seatWhose = takeoffShipId == null ? "" : ",\"shipId\":\"" + takeoffShipId + "\"";
            if (seat == null) {
                ProbeShared.send(sender, "{\"seatFound\":false" + seatWhose + "}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc = seat.getFlightComputer();
            if (afc != null && !read) {
                afc.toggleAutoTakeoff();
            }
            // What the key left in the craft's motion slot: take-off is an order there, read by name.
            dev.stannismod.stellurgy.ship.guidance.MotionSlot.Reading takeoffSlot =
                    afc == null ? null : afc.motionReading();
            ProbeShared.send(sender, "{\"seatFound\":true" + seatWhose
                    + ",\"seatX\":" + seatPos.getX() + ",\"seatY\":" + seatPos.getY()
                    + ",\"seatZ\":" + seatPos.getZ()
                    + ",\"afcResolved\":" + (afc != null)
                    + ",\"state\":" + (takeoffSlot == null ? "null" : "\"" + takeoffSlot.state() + "\"")
                    + ",\"target\":" + (takeoffSlot == null || takeoffSlot.intent() == null ? "null"
                    : "\"" + takeoffSlot.intent().target() + "\"") + "}");
            return;
        }
        // entry-status [id <durableShipId>]: the entry stack's observable state — pending entries + ONE
        // ledgered ship's record. Coordinates are reported as cellKey + local offsets.
        //
        // PREFER THE ID FORM. The bare form reports whichever row the ledger's iterator hands over
        // first, which is a HashMap order over every ship the server knows: a caller reading `state`
        // off it is reading some ship's state, and on a stack that has ledgered two craft nothing in
        // the reply says whose. The id form reports the row for the ship the caller NAMES and answers
        // found:false — a loud arrangement failure — rather than describing a neighbour. The key is the
        // ship's DURABLE id (the ledger is keyed on nothing else); `space find-afc <slotDim>` hands one
        // back beside the physics id, and `vs ship-uuid` crosses the other way.
        //
        // READ-ONLY, AND IT ASKS THE WORLD. Every field below comes from the server's own ledger and
        // entry controller, so this verb resolves them from `liveStack()` and refuses only when there
        // is no live stack to ask. It used to gate on `entryLedger` — a static that `entry-setup`
        // fills with `live.ledger`, i.e. a CACHE of the very object resolved here — and a scenario
        // that ledgers a craft without running `entry-setup` was then told "entry not set up" about a
        // ledger that was up and holding its row. A reader cannot tell that from "no such craft", and
        // the caller measuring an arrival reads three coordinates out of it.
        if (args.length >= 1 && "entry-status".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem entryStatusStack = liveStack();
            dev.stannismod.stellurgy.space.ShipLedger statusLedger =
                    entryStatusStack == null ? null : entryStatusStack.ledger;
            if (statusLedger == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            boolean statusById = args.length >= 3 && "id".equalsIgnoreCase(args[1]);
            java.util.UUID wantedShip = null;
            if (statusById) {
                try {
                    wantedShip = java.util.UUID.fromString(args[2]);
                } catch (IllegalArgumentException notAUuid) {
                    ProbeShared.send(sender, "{\"error\":\"entry-status id needs a well-formed uuid\"}");
                    return;
                }
            }
            dev.stannismod.stellurgy.space.ShipEntryController ctl = entryStatusStack.entry;
            StringBuilder sb = new StringBuilder("{\"ok\":true");
            sb.append(",\"pending\":").append(ctl == null ? -1 : ctl.enteringCount());
            sb.append(",\"ships\":").append(statusLedger.size());
            java.util.Map<java.util.UUID, dev.stannismod.stellurgy.space.ShipLedger.Entry> snap =
                    statusLedger.snapshot();
            java.util.UUID rowId = null;
            dev.stannismod.stellurgy.space.ShipLedger.Entry row = null;
            if (statusById) {
                row = snap.get(wantedShip);
                rowId = row == null ? null : wantedShip;
                sb.append(",\"askedShip\":\"").append(wantedShip).append('"');
                sb.append(",\"found\":").append(row != null);
            } else if (!snap.isEmpty()) {
                java.util.Map.Entry<java.util.UUID, dev.stannismod.stellurgy.space.ShipLedger.Entry> first =
                        snap.entrySet().iterator().next();
                rowId = first.getKey();
                row = first.getValue();
            }
            if (row != null) {
                dev.stannismod.stellurgy.space.ShipLedger.Entry e = row;
                sb.append(",\"shipId\":\"").append(rowId).append('"');
                sb.append(",\"state\":\"").append(e.state).append('"');
                sb.append(",\"cellKey\":\"").append(e.cellKey()).append('"');
                sb.append(",\"lx\":").append(e.coord.localX());
                sb.append(",\"ly\":").append(e.coord.localY());
                sb.append(",\"lz\":").append(e.coord.localZ());
                int entrySlot = entryStatusStack.manager.slotDimOf(e.coord);
                sb.append(",\"slotDim\":").append(ProbeShared.slotDimJson(entrySlot));
                sb.append(",\"slotBound\":").append(entrySlot
                        != dev.stannismod.stellurgy.space.SpaceManager.UNBOUND_SLOT);
            }
            ProbeShared.send(sender, sb.append('}').toString());
            return;
        }
        // entry-gate <dim> <shipUuid>: every input the ceiling check reads for THAT ship, plus what the
        // entry controller last decided. A ship that is still under the line has two unrelated
        // explanations - the trigger never fired, or it fired and the entry was declined - and from
        // outside they look identical: no crossing, nothing ledgered, no line in the log. This says
        // which. Read-only: it recomputes nothing the trigger owns (the ceiling comes from the
        // computer's own single owner) and it drives nothing.
        if (args.length >= 3 && "entry-gate".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer gateWorld =
                    probe.vs.vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (gateWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID gateShip;
            try {
                gateShip = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"ok\":false,\"afcResolved\":false,\"error\":\"shipId is not a uuid\"}");
                return;
            }
            dev.stannismod.stellurgy.space.SpaceSubsystem gateStack = liveStack();
            dev.stannismod.stellurgy.space.ShipEntryController gateCtl =
                    gateStack == null ? null : gateStack.entry;
            StringBuilder gate = new StringBuilder("{\"ok\":true");
            // The controller half first: it is answerable whether or not the ship resolves, and
            // "never asked" (decision null) is the reading that separates the two explanations.
            gate.append(",\"controller\":").append(gateCtl != null);
            gate.append(",\"pending\":").append(gateCtl == null ? -1 : gateCtl.enteringCount());
            gate.append(",\"lastDecision\":\"").append(gateCtl == null || gateCtl.lastDecision() == null
                    ? "NEVER-ASKED" : gateCtl.lastDecision().name()).append('"');
            gate.append(",\"lastDecisionShip\":\"")
                    .append(gateCtl == null ? null : gateCtl.lastDecisionShip()).append('"');
            gate.append(",\"lastDecisionTick\":")
                    .append(gateCtl == null ? Long.MIN_VALUE : gateCtl.lastDecisionTick());
            gate.append(",\"lastDecisionCrew\":")
                    .append(gateCtl == null ? -1 : gateCtl.lastDecisionCrew());
            // ...and the trigger's own inputs, off the ship the caller NAMED.
            BlockPos gateAfcPos = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .flightComputerOf(gateWorld, gateShip);
            TileEntity gateTe = gateAfcPos == null ? null : gateWorld.getTileEntity(gateAfcPos);
            if (!(gateTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, gate.append(",\"afcResolved\":false}").toString());
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer gateAfc =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) gateTe;
            boolean gatePlanetSide = !(gateWorld.provider
                    instanceof dev.stannismod.stellurgy.space.WorldProviderSpaceSlot);
            java.util.OptionalInt gateLine = gateAfc.entryCeiling();
            String gateCeiling = gateLine.isPresent() ? String.valueOf(gateLine.getAsInt()) : "null";
            double[] gatePose = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .getShipWorldPosition(gateWorld, gateAfcPos);
            gate.append(",\"afcResolved\":true");
            gate.append(",\"afcX\":").append(gateAfcPos.getX()).append(",\"afcY\":")
                    .append(gateAfcPos.getY()).append(",\"afcZ\":").append(gateAfcPos.getZ());
            gate.append(",\"planetSide\":").append(gatePlanetSide);
            // Whether this computer is being TICKED AT ALL, and how many naming attempts it has made
            // inside those ticks - production's own two counters, read rather than re-derived. Every
            // other field here describes an INPUT to the trigger, and all of them can be exactly
            // right while the trigger is never evaluated: the on-ramp lives in the computer's own
            // tick, and a tile whose chunk is not loaded, or whose update returns before the check
            // (no attitude, hyperspace, a crossing that cut it), reads identically from outside - no
            // crossing, nothing ledgered, no line in the log. A census that does not advance between
            // two reads says which of those two halves to look in.
            gate.append(",\"tickCensus\":\"").append(gateAfc.tickCensus()).append('"');
            // WHICH OBJECT this census belongs to. A tile is addressed by position, and vanilla
            // replaces an invalidated one in place - so "the computer at this position" can be a
            // different object between two calls, and a census of zero then means "this replacement
            // is new", not "this craft's computer never ran". The number is meaningless alone and
            // decisive beside the same number on a tick record.
            gate.append(",\"afcIdentity\":").append(System.identityHashCode(gateAfc));
            // The one condition of vanilla's tile-entity tick loop this verb can honestly report.
            //
            // The loop tests three things - the chunk is in the world's loaded set, the border
            // contains the position, the tile is in the ticking list - and only the border is a pure
            // predicate on coordinates. THE OTHER TWO CANNOT BE READ FROM HERE: resolving this
            // computer at all walks the shipyard looking for its block and then asks the world for
            // the tile, and both of those LOAD the chunk, which registers its tiles for ticking. A
            // reply saying "the chunk is loaded and the tile is tickable" would then be describing
            // the state this call had just produced - and beside a census of 0/0 it reads as a
            // contradiction in production rather than as an artefact of the instrument. Measured
            // 2026-09-12: chunkLoaded:true, tickable:true and tickCensus:"0/0" in one reply, which
            // is not a thing the game can be doing.
            //
            // A caller that needs those two asks something that runs on the game's own tick instead
            // (the flight computer's readFromNBT is recorded as an event, so a chunk that keeps
            // being re-loaded says so by how often the tile is deserialized).
            gate.append(",\"inBorder\":").append(gateWorld.getWorldBorder().contains(gateAfcPos));
            // The rest of what vanilla's tile-entity loop reads before it calls update(), in the
            // loop's own order. Two of these are honest here and two carry a caveat, and the caveat
            // is written down rather than left for the next reader to rediscover:
            //
            //   invalid / hasWorld - properties of the OBJECT, unaffected by having resolved it. An
            //     invalidated tile that is still in the ticking list is skipped forever and looks
            //     from outside exactly like a computer that declines to act.
            //   chunkLoaded / tickable - READ AFTER this call resolved the computer, and resolving
            //     it walks the shipyard and asks the world for the tile, both of which load the
            //     chunk and register its tiles. So a `true` here does NOT prove the state held when
            //     the tick loop last ran; only a `false` is decisive. Paired with `afcIdentity`
            //     across two calls it is still worth reading: one object seen twice is a tile the
            //     world is keeping, whoever first made it.
            gate.append(",\"invalid\":").append(gateTe.isInvalid());
            gate.append(",\"hasWorld\":").append(gateTe.hasWorld());
            gate.append(",\"chunkLoaded\":").append(gateWorld.isBlockLoaded(gateAfcPos, false));
            gate.append(",\"tickable\":").append(gateWorld.tickableTileEntities.contains(gateTe));
            gate.append(",\"latched\":").append(gateAfc.isEntryLatched());
            gate.append(",\"ceiling\":").append(gateCeiling);
            // The two numbers the ceiling is derived FROM, beside it: a ceiling that will not be
            // crossed says nothing about which of the two put it there.
            java.util.OptionalInt gateOrbitLine = dev.stannismod.stellurgy.dimension.DimensionManager
                    .getInstance().orbitLineOf(gateWorld.provider.getDimension());
            gate.append(",\"orbitHeight\":").append(gateOrbitLine.isPresent()
                    ? String.valueOf(gateOrbitLine.getAsInt()) : "null");
            gate.append(",\"physicsCeiling\":").append(
                    dev.stannismod.stellurgy.integration.vs.VSIntegration.shipYPositionMaximum(gateWorld));
            if (gatePose == null) {
                // The pose is what the trigger reads; without it the check cannot fire at all, and
                // that is a different answer from "it fired and said no".
                ProbeShared.send(sender, gate.append(",\"posed\":false,\"wouldTrigger\":false}").toString());
                return;
            }
            gate.append(",\"posed\":true");
            gate.append(",\"shipX\":").append(gatePose[0]).append(",\"shipY\":").append(gatePose[1])
                    .append(",\"shipZ\":").append(gatePose[2]);
            gate.append(",\"wouldTrigger\":").append(gateCtl != null && gatePlanetSide
                    && !gateAfc.isEntryLatched() && gateLine.isPresent()
                    && dev.stannismod.stellurgy.space.ShipEntryController
                    .shouldTriggerEntry(!gatePlanetSide, gatePose[1], gateLine.getAsInt()));
            ProbeShared.send(sender, gate.append('}').toString());
            return;
        }
        // launch-cell <dim>: the production launch-coord resolution for a dimension (the C-1 chain +
        // zone-body refinement), so a test asserts the entry landed in the SAME cell the resolver
        // answers — gen-agnostic, no pinned coordinates.
        if (args.length >= 2 && "launch-cell".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.SystemBody launch =
                    dev.stannismod.stellurgy.space.SpaceSubsystem.launchBody(ProbeShared.parseIntOr(args[1], 0));
            dev.stannismod.stellurgy.space.GalacticCoord c = launch == null ? null
                    : launch.addressAt(dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
            if (c == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"cellKey\":null}");
            } else {
                ProbeShared.send(sender, "{\"ok\":true,\"cellKey\":\"" + c.cellKey() + "\",\"lx\":" + c.localX()
                        + ",\"ly\":" + c.localY() + ",\"lz\":" + c.localZ() + "}");
            }
            return;
        }
        // entry-clear: give back everything the scenario put INTO the server's subsystem, and unload
        // the scratch slots it registered (the shared-harness state-leak contract).
        //
        // It no longer uninstalls anything — there is nothing to uninstall, because the fixture never
        // substituted a subsystem. That makes the clean-up this verb's own work rather than a side
        // effect of throwing a stack away: every ship the scenario ledgered is forgotten and every
        // cell it materialized is released, or the next scenario in the boot inherits both and the
        // pool runs out of slots several scenarios later, somewhere else entirely.
        if (args.length >= 1 && "entry-clear".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem live = liveStack();
            if (live != null) {
                for (java.util.Map.Entry<java.util.UUID,
                        dev.stannismod.stellurgy.space.ShipLedger.Entry> e
                        : live.ledger.snapshot().entrySet()) {
                    dev.stannismod.stellurgy.space.ShipLedger.Entry row = e.getValue();
                    // FORGET first, release second. A cell is protected from collection while the
                    // ledger holds a ship in it, so the reverse order asks the manager to drop a cell
                    // it is still being told to keep.
                    live.ledger.remove(e.getKey());
                    if (row != null && row.coord != null) {
                        live.manager.dematerialize(row.coord);
                    }
                }
            }
            if (probe.entrySlotDims != null) {
                for (int dim : probe.entrySlotDims) {
                    dev.stannismod.stellurgy.space.SpaceSlotPool.unload(dim);
                }
            }
            probe.entrySlotDims = null;
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        // descent-begin <slotDim> <ax> <ay> <az> <shipIdStr> <planetDim>: drive requestDescent for a
        // SETTLED ship, so a descent e2e crosses it from its slot cell into a planet dim.
        if (args.length >= 7 && "descent-begin".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            dev.stannismod.stellurgy.space.DescentController d =
                    spaceStack == null ? null : spaceStack.descent;
            if (d == null) {
                ProbeShared.send(sender, "{\"error\":\"descent not set up\"}");
                return;
            }
            int slotDim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.util.math.BlockPos afc = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            java.util.UUID shipId = java.util.UUID.fromString(args[5]);
            int planetDim = ProbeShared.parseIntOr(args[6], Integer.MIN_VALUE);
            boolean started = d.requestDescent(slotDim, afc, shipId, planetDim);
            ProbeShared.send(sender, "{\"ok\":true,\"started\":" + started + ",\"pending\":" + d.descendingCount() + "}");
            return;
        }
        // seam-carry <slotDim> id <durableShipId> | seam-carry <slotDim>: drive the PRODUCTION cell-seam
        // carry for a settled ship in that slot world — the counterpart of descent-begin, and for the
        // same reason. The trigger lives in the flight computer's own tick, which a headless slot world
        // does not run (no player, no ticking chunks there), so an e2e that waited for it would be
        // measuring chunk-ticking rather than the crossing. WHEN a carry fires is pinned
        // deterministically by CellSeamTest; this verb exists so the crossing itself — materialize, cut,
        // paste, settle, ledger handoff — can be exercised on a real ship. The ship's LIVE pose is used,
        // never the ledger's: past the face the ledger's copy is saturated, so a lookup from it would
        // miss the ship by the whole overshoot.
        //
        // PREFER `seam-carry <slotDim> id <durableShipId>`. Without an id the verb carries the first
        // SETTLED row bound to that slot, which is an iteration order over every ship the ledger holds:
        // a slot that has been used twice hands the carry to whichever craft the map yields first, and
        // the reply names it in a field nobody reads. The id form carries the ship the caller MEANS and
        // refuses — loudly, with a reason — when that ship is not settled here.
        //
        // The HULL is resolved by identity in both forms: the ledger row names a durable id, that id
        // names a physics hull, and the hull answers its own pose and its own flight computer. The
        // pose-then-nearest route this used to take could reach a neighbour parked at the same arrival
        // depth, and a carry started on it moves the wrong ship out of the cell.
        if (args.length >= 2 && "seam-carry".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.space.CellCrossingController seamCtl = spaceStack.cellCrossings;
            dev.stannismod.stellurgy.space.ShipLedger seamLedger = spaceStack.ledger;
            int slotDim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer slotWorld =
                    net.minecraftforge.common.DimensionManager.getWorld(slotDim);
            if (slotWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"slot world not loaded\",\"slotDim\":" + slotDim + "}");
                return;
            }
            boolean carryById = args.length >= 4 && "id".equalsIgnoreCase(args[2]);
            java.util.UUID carryShip = null;
            dev.stannismod.stellurgy.space.ShipLedger.Entry carryRow = null;
            if (carryById) {
                try {
                    carryShip = java.util.UUID.fromString(args[3]);
                } catch (IllegalArgumentException notAUuid) {
                    ProbeShared.send(sender, "{\"error\":\"seam-carry id needs a well-formed uuid\"}");
                    return;
                }
                dev.stannismod.stellurgy.space.ShipLedger.Entry named = ProbeShared.ledgerRowOf(carryShip);
                if (named == null
                        || named.state != dev.stannismod.stellurgy.space.ShipLedger.State.SETTLED
                        || ProbeShared.slotDimOfCell(named.coord) != slotDim) {
                    ProbeShared.send(sender, "{\"ok\":true,\"started\":false,\"reason\":\"that ship is not settled "
                            + "in this slot\",\"shipId\":\"" + carryShip + "\""
                            + ",\"ledgered\":" + (named != null)
                            + ",\"state\":\"" + (named == null ? "" : named.state) + "\""
                            + ",\"slotDim\":" + slotDim + "}");
                    return;
                }
                carryRow = named;
            } else {
                for (java.util.Map.Entry<java.util.UUID, dev.stannismod.stellurgy.space.ShipLedger.Entry> e
                        : seamLedger.snapshot().entrySet()) {
                    dev.stannismod.stellurgy.space.ShipLedger.Entry entry = e.getValue();
                    if (entry.state == dev.stannismod.stellurgy.space.ShipLedger.State.SETTLED
                            && ProbeShared.slotDimOfCell(entry.coord) == slotDim) {
                        carryShip = e.getKey();
                        carryRow = entry;
                        break;
                    }
                }
                if (carryRow == null) {
                    ProbeShared.send(sender, "{\"ok\":true,\"started\":false,\"reason\":\"no settled ship in this "
                            + "slot\",\"slotDim\":" + slotDim + "}");
                    return;
                }
            }
            // The ship's LIVE pose, taken from the hull the durable id NAMES — never the ledger's copy
            // (past the face that copy is saturated, so it misses the ship by the whole overshoot) and
            // never the ship nearest to it.
            java.util.UUID carryHull = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .registeredShipUuid(slotWorld, carryShip);
            double[] live = carryHull == null ? null
                    : dev.stannismod.stellurgy.integration.vs.VSIntegration
                      .shipStateById(slotWorld, carryHull.toString());
            if (live == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"started\":false,\"reason\":\"no loaded hull carries that "
                        + "ship's name\",\"shipId\":\"" + carryShip + "\""
                        + ",\"hullFound\":" + (carryHull != null) + "}");
                return;
            }
            net.minecraft.util.math.BlockPos afc = dev.stannismod.stellurgy.integration.vs
                    .VSIntegration.flightComputerOf(slotWorld, carryHull);
            if (afc == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"started\":false,\"reason\":\"ship carries no flight "
                        + "computer\",\"shipId\":\"" + carryShip + "\"}");
                return;
            }
            // The controller's own decision on this pose, asked BEFORE the carry acts on it. Not the
            // cube predicate: inside a zone the boundary is a sphere, and the cube says "stays" for a
            // craft the carry takes out of that zone.
            dev.stannismod.stellurgy.space.GalacticCoord carryTo = seamCtl.carryDestination(
                    carryRow.coord, new double[]{live[0], live[1], live[2]});
            boolean started = seamCtl.requestCarry(slotDim, afc, carryShip, carryRow.coord,
                    new double[]{live[0], live[1], live[2]});
            ProbeShared.send(sender, "{\"ok\":true,\"started\":" + started
                    + ",\"wouldCarry\":" + (carryTo != null)
                    + (carryTo == null ? ""
                    : ",\"toCell\":\"" + carryTo.cellKey() + "\",\"toCellBlocks\":"
                      + carryTo.cellBlocks())
                    + ",\"shipId\":\"" + carryShip + "\""
                    + ",\"vsId\":\"" + carryHull + "\""
                    + ",\"fromCell\":\"" + carryRow.coord.cellKey() + "\""
                    + ",\"pose\":[" + live[0] + "," + live[1] + "," + live[2] + "]"
                    + ",\"afc\":[" + afc.getX() + "," + afc.getY() + "," + afc.getZ() + "]}");
            return;
        }
        // cargo-stash: the loose bodies a CELL-SEAM carry has taken out of a world and not yet put
        // back, per ship. Read-only.
        //
        // <p>A carry stows cargo by removing it from the source world and re-spawning it on the far
        // side, so between those two moments the body is in NO world. An observer that can only look
        // in worlds cannot tell that interval from a carry that never picked the cargo up — and those
        // are failures in different halves of the mechanism. This is the reading that separates them:
        // a ship named here is holding cargo that has not landed.
        if (args.length >= 1 && "cargo-stash".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem cargoStack = liveStack();
            if (cargoStack == null || cargoStack.cellCrossings == null) {
                ProbeShared.send(sender, "{\"error\":\"no live cell-crossing controller\"}");
                return;
            }
            dev.stannismod.stellurgy.space.VSShipCrossingOps cargoOps =
                    (dev.stannismod.stellurgy.space.VSShipCrossingOps)
                            cargoStack.cellCrossings.crossings().ops();
            java.util.Map<java.util.UUID, Integer> held = cargoOps.stowedCargo();
            StringBuilder cargo = new StringBuilder("{\"ok\":true,\"lastRelease\":\"")
                    .append(ProbeShared.escapeJson(cargoOps.lastCargoRelease()))
                    .append("\",\"ships\":")
                    .append(held.size()).append(",\"held\":[");
            boolean firstHeld = true;
            for (java.util.Map.Entry<java.util.UUID, Integer> e : held.entrySet()) {
                if (!firstHeld) cargo.append(',');
                firstHeld = false;
                cargo.append("{\"shipId\":\"").append(e.getKey())
                        .append("\",\"bodies\":").append(e.getValue()).append('}');
            }
            ProbeShared.send(sender, cargo.append("]}").toString());
            return;
        }
        // descent-status: the in-flight descent count (settle progress).
        if (args.length >= 1 && "descent-status".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            dev.stannismod.stellurgy.space.DescentController d =
                    spaceStack == null ? null : spaceStack.descent;
            ProbeShared.send(sender, "{\"ok\":true,\"pending\":" + (d == null ? -1 : d.descendingCount()) + "}");
            return;
        }
        // jump <targetSectorX> <targetSectorY> <targetSectorZ> [slotDim] [speedBlocksPerTick]: begin a jump on
        // the LIVE subsystem for the SETTLED ship in <slotDim> (default: the sender's own dimension, i.e. the
        // cell he is standing in).
        //
        // Why this exists next to transit-setup-*/transit-begin rather than instead of them: those build an
        // ISOLATED stack - their own SpaceManager, their own hard-coded origin/target cells, advanced only by
        // manual transit-tick calls - so they cannot move a ship a player actually flew up into. This drives
        // the real manager, which the server tick already advances, so a jump started here completes on its
        // own while the player sits in the seat. Until the player-facing jump trigger exists, this is the only
        // way to fly a whole planet -> space -> jump -> space -> planet chain in one sitting.
        //
        // Ship + anchor are resolved the same way find-afc resolves them: the settled ledger entry bound to
        // that slot dim, mapped to its world pose, then to the actual ship block. beginTransit captures the
        // seated crew itself, so a pilot in the seat rides along without a second call.
        //
        // PREFER `jump id <durableShipId> <sx> <sy> <sz> [slotDim] [speed]`. Without an id the verb jumps
        // the first SETTLED row bound to the slot — an iteration order, not a choice — so in a cell that
        // has been settled twice it carries away a ship the caller never named, and the reply describes
        // that jump as a success. The id form jumps the ship the caller MEANS and refuses when it is not
        // settled here. In BOTH forms the anchor block comes from the hull the durable id NAMES: the
        // ledger pose plus "the ship block nearest it" is a proximity lookup, and an arrival depth is
        // deterministic, so the resident answers it as readily as the newcomer.
        // jump-key id <durableShipId> <cellKey> [slotDim] [speed] [lx ly lz]: the same jump, to a cell named by its
        // KEY rather than by a galactic sector triple - which is the only way to aim at a cell inside a
        // ZONE, where the triple is counted in the zone's own lattice and means nothing on its own.
        //
        // THE WIDTH IS RE-ATTACHED HERE, FROM THE REGISTRY, AND A FAILURE TO RESOLVE IT IS A REFUSAL.
        // `fromCellKey` answers WIDTH_UNKNOWN by construction, and handing that to a crossing is the
        // defect the seam contract exists to forbid: the arithmetic downstream multiplies by a width it
        // does not have. A guessed width would not fail either - it would rename the cell.
        // zone-planets <territories>: every star-lit PLANET and GAS_GIANT standing in a galactic cell of
        // the systems in the first <territories> territories out from the origin along +X, each with its
        // sphere of influence about its system's star (`ReferenceFrames.soiRadiusBlocks`, the law) as
        // `soi`, and the radius the crossing reads (`zoneSphereRadiusOf`) as `radius`. Read-only; an
        // arrangement aid for a scenario that needs a body of a given size, and the two are reported
        // apart so that arrangement does not read the very radius a scenario may be testing.
        if (args.length >= 2 && "zone-planets".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry planetsReg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            long planetsTick = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
            int territories = Math.max(0, ProbeShared.parseIntOr(args[1], 0));
            long spacing = dev.stannismod.stellurgy.universe.GalaxyGenConfig.defaults().minSpacing;
            StringBuilder planetsOut = new StringBuilder("{\"ok\":true,\"tick\":" + planetsTick + ",\"planets\":[");
            java.util.Set<String> seenPlanets = new java.util.HashSet<>();
            for (int step = 0; step < territories; step++) {
                dev.stannismod.stellurgy.space.GalacticCoord look =
                        dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(step * spacing, 0L, 0L, 0L, 0L, 0L);
                for (dev.stannismod.stellurgy.space.GalacticCoord seat : planetsReg.anchorsInTerritory(look,
                        dev.stannismod.stellurgy.universe.TelescopeScan.MAX_SEATS_PER_LOOK)) {
                    java.util.List<dev.stannismod.stellurgy.universe.SystemBody> members = planetsReg.systemBodiesAt(seat);
                    dev.stannismod.stellurgy.universe.SystemBody star = null;
                    for (dev.stannismod.stellurgy.universe.SystemBody b : members) {
                        if (b.kind() == dev.stannismod.stellurgy.universe.SystemBodyKind.STAR) {
                            star = b;
                            break;
                        }
                    }
                    if (star == null) {
                        continue;
                    }
                    for (dev.stannismod.stellurgy.universe.SystemBody b : members) {
                        if (!b.definesFrame() || b.name().zone() != null
                                || (b.kind() != dev.stannismod.stellurgy.universe.SystemBodyKind.PLANET
                                && b.kind() != dev.stannismod.stellurgy.universe.SystemBodyKind.GAS_GIANT)
                                || !seenPlanets.add(b.name().cellKey())) {
                            continue;
                        }
                        java.util.OptionalLong r = dev.stannismod.stellurgy.space.SpaceSubsystem
                                .zoneSphereRadiusOf(planetsReg, b.name(), planetsTick);
                        if (seenPlanets.size() > 1) {
                            planetsOut.append(',');
                        }
                        planetsOut.append("{\"cell\":\"").append(b.name().cellKey()).append("\",\"kind\":\"")
                                .append(b.kind()).append("\",\"radius\":").append(r.isPresent() ? r.getAsLong() : 0L)
                                .append(",\"soi\":").append((long) dev.stannismod.stellurgy.space.ReferenceFrames
                                        .soiRadiusBlocks(b, star, planetsTick))
                                .append('}');
                    }
                }
            }
            ProbeShared.send(sender, planetsOut.append("]}").toString());
            return;
        }
        // zone-membership <zoneCellKey> <offsetBlocks>: where production's crossing says a craft
        // belongs when it stands <offsetBlocks> out along +X from the body whose own cell is that key -
        // addressed on that zone's own lattice by production (`latticeWidthOfZone`,
        // `ZoneScale.addressOnLattice`) and decided by production (`zoneMembershipOf`). Read-only:
        // `carried:false` is the crossing's "leave it alone", `carried:true` names the cell it moves the
        // craft to. The probe states only the distance; the address and the verdict are production's.
        if (args.length >= 3 && "zone-membership".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.GalacticCoord memberZone =
                    dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[1]);
            if (memberZone == null) {
                ProbeShared.send(sender, "{\"error\":\"unparsable cell key\",\"cellKey\":\"" + args[1] + "\"}");
                return;
            }
            dev.stannismod.stellurgy.universe.UniverseRegistry memberReg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            long memberTick = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
            long memberWidth = dev.stannismod.stellurgy.space.SpaceSubsystem.latticeWidthOfZone(
                    memberReg, memberZone, memberTick);
            if (memberWidth <= 0L) {
                ProbeShared.send(sender, "{\"error\":\"no body frames a zone at this cell\",\"cellKey\":\"" + args[1] + "\"}");
                return;
            }
            dev.stannismod.stellurgy.space.GalacticCoord craft = dev.stannismod.stellurgy.space.ZoneScale
                    .addressOnLattice(memberZone.cellKey(), memberWidth,
                            dev.stannismod.stellurgy.space.BlockDelta.of(ProbeShared.parseLongOr(args[2], 0L), 0L, 0L));
            dev.stannismod.stellurgy.space.GalacticCoord moved = craft == null ? null
                    : dev.stannismod.stellurgy.space.SpaceSubsystem.zoneMembershipIn(memberReg, craft, memberTick);
            // `distance`: where the registry puts that address, measured to the body - the quantity the
            // crossing compares with the sphere, read through the same registry calls it reads.
            double memberDistance = -1d;
            if (craft != null) {
                for (dev.stannismod.stellurgy.universe.SystemBody b : memberReg.bodiesAt(memberZone)) {
                    if (b.definesFrame()) {
                        memberDistance = memberReg.originAt(craft.cellCentre(), memberTick)
                                .plus(craft.localX(), craft.localY(), craft.localZ())
                                .distanceTo(b.absoluteAt(memberTick));
                        break;
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"address\":\"" + (craft == null ? "" : craft.cellKey()) + "\""
                    + ",\"distance\":" + memberDistance
                    + ",\"carried\":" + (moved != null)
                    + (moved == null ? "" : ",\"to\":\"" + moved.cellKey() + "\",\"toZone\":\""
                                            + (moved.zone() == null ? "" : moved.zone()) + "\"")
                    + ",\"tick\":" + memberTick + "}");
            return;
        }
        // zone-sphere <zoneCellKey>: the sphere and the lattice of the zone whose own cell is that key -
        // the radius a craft is carried OUT of it at, and the width its cells are named on. Read-only,
        // and both are production's readings (`SpaceSubsystem.zoneSphereRadiusOf` /
        // `latticeWidthOfZone`), because a test placing a craft against this boundary with a radius
        // of its own would be testing its own arithmetic. `found:false` when no body stands there.
        if (args.length >= 2 && "zone-sphere".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.GalacticCoord sphereCell =
                    dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[1]);
            if (sphereCell == null) {
                ProbeShared.send(sender, "{\"error\":\"unparsable cell key\",\"cellKey\":\"" + args[1] + "\"}");
                return;
            }
            dev.stannismod.stellurgy.universe.UniverseRegistry sphereReg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            long sphereTick = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
            java.util.OptionalLong radius = dev.stannismod.stellurgy.space.SpaceSubsystem
                    .zoneSphereRadiusOf(sphereReg, sphereCell, sphereTick);
            if (!radius.isPresent()) {
                ProbeShared.send(sender, "{\"ok\":true,\"found\":false,\"reason\":\"no body stands at this cell\""
                        + ",\"cellKey\":\"" + args[1] + "\"}");
                return;
            }
            // fromGalacticCell: where the zone's body stands, at this tick, in the frame of the GALACTIC
            // cell its system's planet is named by — i.e. as a pose in that cell's slot world, whose
            // origin is that cell's frame origin. A craft that entered space from the planet holds
            // that cell, so this is where it must be put to stand beside the moon. Read through the
            // registry's own frames, the same ones the crossing reads.
            dev.stannismod.stellurgy.space.GalacticCoord galacticOfZone =
                    sphereCell.galacticCell().cellCentre();
            String fromGalactic = "null";
            for (dev.stannismod.stellurgy.universe.SystemBody b : sphereReg.bodiesAt(sphereCell)) {
                if (b.definesFrame()) {
                    dev.stannismod.stellurgy.space.BlockDelta d = b.absoluteAt(sphereTick)
                            .minus(sphereReg.originAt(galacticOfZone, sphereTick));
                    fromGalactic = "[" + d.dx() + "," + d.dy() + "," + d.dz() + "]";
                    break;
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"found\":true,\"cellKey\":\"" + sphereCell.cellKey() + "\""
                    + ",\"radius\":" + radius.getAsLong()
                    + ",\"latticeBlocks\":" + dev.stannismod.stellurgy.space.SpaceSubsystem
                    .latticeWidthOfZone(sphereReg, sphereCell, sphereTick)
                    + ",\"galacticCell\":\"" + galacticOfZone.cellKey() + "\""
                    + ",\"fromGalacticCell\":" + fromGalactic
                    + ",\"tick\":" + sphereTick + "}");
            return;
        }
        if (args.length >= 3 && "jump-key".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem keyStack = liveStack();
            if (keyStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            if (!"id".equalsIgnoreCase(args[1]) || args.length < 4) {
                ProbeShared.send(sender, "{\"error\":\"jump-key needs id <durableShipId> <cellKey> [slotDim] "
                        + "[speed]\"}");
                return;
            }
            java.util.UUID keyShip;
            try {
                keyShip = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"jump-key needs a well-formed uuid\"}");
                return;
            }
            dev.stannismod.stellurgy.space.GalacticCoord keyCell =
                    dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[3]);
            if (keyCell == null) {
                ProbeShared.send(sender, "{\"error\":\"unparsable cell key\",\"cellKey\":\"" + args[3] + "\"}");
                return;
            }
            dev.stannismod.stellurgy.universe.UniverseRegistry keyReg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (keyCell.zone() != null) {
                // PRODUCTION's own reading of this zone's lattice, not a second derivation of it:
                // the same call `zoneMembershipOf` addresses a craft on. It covers the childless
                // zone (one cell spanning the sphere) that a registry lookup alone cannot answer.
                long width = dev.stannismod.stellurgy.space.SpaceSubsystem.latticeWidthOfZone(
                        keyReg, dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(keyCell.zone()),
                        dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock());
                if (width <= 0L) {
                    ProbeShared.send(sender, "{\"ok\":true,\"began\":false,\"reason\":\"no body stands at this key's "
                            + "zone, so its lattice width cannot be re-attached - refused rather than "
                            + "guessed, because a wrong width renames the cell instead of failing\""
                            + ",\"cellKey\":\"" + args[3] + "\",\"zone\":\"" + keyCell.zone() + "\"}");
                    return;
                }
                keyCell = keyCell.inLattice(width);
            }
            int keySlot = args.length > 4
                    ? ProbeShared.parseIntOr(args[4], sender.getEntityWorld().provider.getDimension())
                    : sender.getEntityWorld().provider.getDimension();
            long keySpeed = args.length > 5
                    ? Math.max(1L, ProbeShared.parseLongOr(args[5], 5_000_000L)) : 5_000_000L;
            net.minecraft.world.WorldServer keyOrigin =
                    net.minecraftforge.common.DimensionManager.getWorld(keySlot);
            if (keyOrigin == null) {
                ProbeShared.send(sender, "{\"error\":\"origin cell world not loaded\",\"slotDim\":" + keySlot + "}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipLedger.Entry keyEntry = keyStack.ledger.get(keyShip);
            if (keyEntry == null
                    || keyEntry.state != dev.stannismod.stellurgy.space.ShipLedger.State.SETTLED
                    || ProbeShared.slotDimOfCell(keyEntry.coord) != keySlot) {
                ProbeShared.send(sender, "{\"ok\":true,\"began\":false,\"reason\":\"that ship is not settled in this "
                        + "cell\",\"shipId\":\"" + keyShip + "\",\"ledgered\":" + (keyEntry != null)
                        + ",\"state\":\"" + (keyEntry == null ? "" : keyEntry.state) + "\""
                        + ",\"slotDim\":" + keySlot + "}");
                return;
            }
            java.util.UUID keyHull = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .registeredShipUuid(keyOrigin, keyShip);
            net.minecraft.util.math.BlockPos keyAnchor = keyHull == null ? null
                    : dev.stannismod.stellurgy.integration.vs.VSIntegration
                      .shipBlockOf(keyOrigin, keyHull);
            if (keyAnchor == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"began\":false,\"reason\":\"no loaded hull carries that "
                        + "ship's name\",\"shipId\":\"" + keyShip + "\",\"hullFound\":"
                        + (keyHull != null) + "}");
                return;
            }
            // The origin's local offsets are kept, exactly as the sector form keeps them: "jump to this
            // cell" means the same spot inside it, not its local-(0,0,0) corner — unless the caller
            // names the spot (`<lx> <ly> <lz>` after the speed). Inside a zone it usually must: a cell
            // there rides a body, so an offset carried over from a planet's galactic cell (where the
            // planet may stand millions of blocks off-centre) names a point outside the zone entirely,
            // and the ship arrives in some far cell of it. Measured 2026-09-29: an offset of
            // -14 152 822 put a jump aimed at a moon's zone into its cell -27_0_6.
            boolean keyNamesSpot = args.length > 8;
            long keyLx = keyNamesSpot ? ProbeShared.parseLongOr(args[6], 0L) : keyEntry.coord.localX();
            long keyLy = keyNamesSpot ? ProbeShared.parseLongOr(args[7], 0L) : keyEntry.coord.localY();
            long keyLz = keyNamesSpot ? ProbeShared.parseLongOr(args[8], 0L) : keyEntry.coord.localZ();
            dev.stannismod.stellurgy.space.GalacticCoord keyTarget = keyCell.zone() == null
                    ? dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                    keyCell.sectorX(), keyCell.sectorY(), keyCell.sectorZ(), keyLx, keyLy, keyLz)
                    : dev.stannismod.stellurgy.space.GalacticCoord.inZone(
                    keyCell.zone(), keyCell.cellBlocks(),
                    keyCell.sectorX(), keyCell.sectorY(), keyCell.sectorZ(), keyLx, keyLy, keyLz);
            boolean keyBegan = keyStack.transit.beginTransit(keyShip.toString(), keyEntry.coord,
                    keySlot, keyAnchor, keyTarget, keySpeed);
            ProbeShared.send(sender, "{\"ok\":true,\"began\":" + keyBegan
                    + ",\"shipId\":\"" + keyShip + "\""
                    + ",\"fromCell\":\"" + keyEntry.coord.cellKey() + "\""
                    + ",\"toCell\":\"" + keyTarget.cellKey() + "\""
                    + ",\"toCellBlocks\":" + keyTarget.cellBlocks()
                    + ",\"slotDim\":" + keySlot
                    + ",\"inTransit\":" + keyStack.transit.inTransitCount() + "}");
            return;
        }
        if (args.length >= 4 && "jump".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"space subsystem not registered\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipTransitManager tm = spaceStack.transit;
            dev.stannismod.stellurgy.space.ShipLedger ledger = spaceStack.ledger;
            boolean jumpById = "id".equalsIgnoreCase(args[1]);
            if (jumpById && args.length < 6) {
                // Refused rather than parsed: falling through would read "id" as a sector coordinate,
                // which parses to 0, and jump a ship to a cell nobody asked for.
                ProbeShared.send(sender, "{\"error\":\"jump id needs <durableShipId> <sx> <sy> <sz> [slotDim] "
                        + "[speed]\"}");
                return;
            }
            // `id <uuid>` sits between the verb and the sector triple, so everything after it shifts by
            // two. Named rather than counted so the two forms cannot silently read each other's args.
            int sectorArg = jumpById ? 3 : 1;
            int slotArg = sectorArg + 3;
            int speedArg = slotArg + 1;
            java.util.UUID jumpShip = null;
            if (jumpById) {
                try {
                    jumpShip = java.util.UUID.fromString(args[2]);
                } catch (IllegalArgumentException notAUuid) {
                    ProbeShared.send(sender, "{\"error\":\"jump id needs a well-formed uuid\"}");
                    return;
                }
            }
            int slotDim = args.length > slotArg
                    ? ProbeShared.parseIntOr(args[slotArg], sender.getEntityWorld().provider.getDimension())
                    : sender.getEntityWorld().provider.getDimension();
            net.minecraft.world.WorldServer originWorld =
                    net.minecraftforge.common.DimensionManager.getWorld(slotDim);
            if (originWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"origin cell world not loaded\",\"slotDim\":" + slotDim + "}");
                return;
            }
            long targetSectorX = ProbeShared.parseIntOr(args[sectorArg], 0);
            long targetSectorY = ProbeShared.parseIntOr(args[sectorArg + 1], 0);
            long targetSectorZ = ProbeShared.parseIntOr(args[sectorArg + 2], 0);
            long speed = args.length > speedArg
                    ? Math.max(1L, ProbeShared.parseLongOr(args[speedArg], 5_000_000L)) : 5_000_000L;
            java.util.Map<java.util.UUID, dev.stannismod.stellurgy.space.ShipLedger.Entry> candidates;
            if (jumpById) {
                dev.stannismod.stellurgy.space.ShipLedger.Entry named = ledger.get(jumpShip);
                if (named == null
                        || named.state != dev.stannismod.stellurgy.space.ShipLedger.State.SETTLED
                        || ProbeShared.slotDimOfCell(named.coord) != slotDim) {
                    ProbeShared.send(sender, "{\"ok\":true,\"began\":false,\"reason\":\"that ship is not settled in "
                            + "this cell\",\"shipId\":\"" + jumpShip + "\""
                            + ",\"ledgered\":" + (named != null)
                            + ",\"state\":\"" + (named == null ? "" : named.state) + "\""
                            + ",\"slotDim\":" + slotDim + "}");
                    return;
                }
                candidates = java.util.Collections.singletonMap(jumpShip, named);
            } else {
                candidates = ledger.snapshot();
            }
            for (java.util.Map.Entry<java.util.UUID, dev.stannismod.stellurgy.space.ShipLedger.Entry> e
                    : candidates.entrySet()) {
                dev.stannismod.stellurgy.space.ShipLedger.Entry entry = e.getValue();
                if (entry.state != dev.stannismod.stellurgy.space.ShipLedger.State.SETTLED
                        || ProbeShared.slotDimOfCell(entry.coord) != slotDim) {
                    continue;
                }
                // The anchor is A BLOCK OF THIS SHIP, found in the shipyard the ship's own name resolves
                // to. `shipBlockAt` at the ledger pose would answer with whatever hull is nearest, which
                // at a shared arrival depth is the ship that got there first.
                java.util.UUID jumpHull = dev.stannismod.stellurgy.integration.vs.VSIntegration
                        .registeredShipUuid(originWorld, e.getKey());
                net.minecraft.util.math.BlockPos anchor = jumpHull == null ? null
                        : dev.stannismod.stellurgy.integration.vs.VSIntegration
                          .shipBlockOf(originWorld, jumpHull);
                if (anchor == null) {
                    if (jumpById) {
                        ProbeShared.send(sender, "{\"ok\":true,\"began\":false,\"reason\":\"no loaded hull carries "
                                + "that ship's name\",\"shipId\":\"" + e.getKey() + "\""
                                + ",\"hullFound\":" + (jumpHull != null) + "}");
                        return;
                    }
                    continue;
                }
                // The target keeps the ORIGIN's local offsets: "jump to sector S" means the same spot one
                // sector over, not the sector's local-(0,0,0) corner. A cell is 4M blocks on a side and
                // locals renormalise into [-HALF_CELL, HALF_CELL), so a local-zero target is up to half a
                // cell away from where the ship actually is on every axis - which showed up as an arrival
                // one sector off in Y from a jump that only asked to move in X.
                dev.stannismod.stellurgy.space.GalacticCoord target =
                        dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                targetSectorX, targetSectorY, targetSectorZ,
                                entry.coord.localX(), entry.coord.localY(), entry.coord.localZ());
                boolean began = tm.beginTransit(e.getKey().toString(), entry.coord, slotDim, anchor,
                        target, speed);
                ProbeShared.send(sender, "{\"ok\":true,\"began\":" + began
                        + ",\"shipId\":\"" + e.getKey() + "\""
                        + ",\"vsId\":\"" + jumpHull + "\""
                        + ",\"fromCell\":\"" + entry.coord.cellKey() + "\""
                        + ",\"toCell\":\"" + target.cellKey() + "\""
                        + ",\"slotDim\":" + slotDim
                        + ",\"anchor\":[" + anchor.getX() + "," + anchor.getY() + "," + anchor.getZ() + "]"
                        + ",\"inTransit\":" + tm.inTransitCount() + "}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"began\":false,\"reason\":\"no settled ship found in this cell\""
                    + ",\"slotDim\":" + slotDim + "}");
            return;
        }
        // ledger-settle <sx> <sy> <sz> <slotDim> [shipUuid]: inject a SETTLED ledger entry at the CENTRE of
        // cell (sx,sy,sz), bypassing the crossing - so a render/producer e2e has a settled ship without a
        // real VS entry. Requires an installed stack (entry-setup).
        //
        // The cell is MATERIALIZED, because that - not a number written next to the entry - is what binds
        // it to a slot world, and it is what every reader of a ship's dimension consults. <slotDim> is
        // therefore the slot the caller EXPECTS; the response reports the one the cell actually landed in
        // and whether the two agree, so a probe pool that hands out a different slot shows up in the
        // response instead of silently producing a feed keyed to a world nobody is in.
        if (args.length >= 5 && "ledger-settle".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"ledger not set up\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipLedger led = spaceStack.ledger;
            dev.stannismod.stellurgy.space.SpaceManager injectMgr = spaceStack.manager;
            long sx = ProbeShared.parseIntOr(args[1], 0);
            long sy = ProbeShared.parseIntOr(args[2], 0);
            long sz = ProbeShared.parseIntOr(args[3], 0);
            int expectedSlot = ProbeShared.parseIntOr(args[4], Integer.MIN_VALUE);
            java.util.UUID shipId = args.length >= 6
                    ? java.util.UUID.fromString(args[5]) : java.util.UUID.randomUUID();
            dev.stannismod.stellurgy.space.GalacticCoord coord =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(sx, sy, sz, 0L, 0L, 0L);
            int boundSlot;
            try {
                boundSlot = injectMgr.materialize(coord);
            } catch (dev.stannismod.stellurgy.space.SpaceManager.PoolExhaustedException full) {
                ProbeShared.send(sender, "{\"ok\":false,\"exhausted\":true}");
                return;
            }
            led.settle(shipId, coord);
            ProbeShared.send(sender, "{\"ok\":true,\"shipId\":\"" + shipId + "\",\"cellKey\":\"" + coord.cellKey()
                    + "\",\"slotDim\":" + boundSlot
                    + ",\"expectedSlotDim\":" + expectedSlot
                    + ",\"slotAsExpected\":" + (boundSlot == expectedSlot) + "}");
            return;
        }
        // ledger-transit <sx> <sy> <sz> [shipUuid]: mark a ship IN_TRANSIT toward cell (sx,sy,sz) in the
        // live ledger, moving NOTHING. Reproduces the state a jump leaves a ship in - including the one
        // a stranded arrival leaves behind for good - without a real drive, a real crossing or a real
        // hyperspace lane, none of which a headless render/feed test can arrange.
        //
        // The cell is NOT materialized here: whether it is live is exactly the variable such a test
        // controls, so it is left to the caller (ledger-settle / occupy). Requires an installed stack.
        if (args.length >= 4 && "ledger-transit".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            if (spaceStack == null) {
                ProbeShared.send(sender, "{\"error\":\"ledger not set up\"}");
                return;
            }
            dev.stannismod.stellurgy.space.ShipLedger led = spaceStack.ledger;
            java.util.UUID shipId;
            dev.stannismod.stellurgy.space.GalacticCoord target;
            try {
                target = dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                        Long.parseLong(args[1]), Long.parseLong(args[2]), Long.parseLong(args[3]),
                        0L, 0L, 0L);
                shipId = args.length >= 5
                        ? java.util.UUID.fromString(args[4]) : java.util.UUID.randomUUID();
            } catch (IllegalArgumentException bad) {
                ProbeShared.send(sender, "{\"error\":\"bad arguments\"}");
                return;
            }
            led.beginTransit(shipId, target);
            dev.stannismod.stellurgy.space.ShipLedger.Entry after = led.get(shipId);
            ProbeShared.send(sender, "{\"ok\":true,\"shipId\":\"" + shipId + "\",\"cellKey\":\""
                    + target.cellKey() + "\",\"state\":\"" + (after == null ? "" : after.state)
                    + "\",\"ledger\":" + led.size() + "}");
            return;
        }
        // add-poi <sx> <sy> <sz> <lx> <ly> <lz> <kind> <dimId> <starId>: register a POI SystemBody at cell
        // (sx,sy,sz) local (lx,ly,lz) so UniverseRegistry.bodiesAt returns it (the producer's render feed).
        // kind = STAR|PLANET|MOON|ASTEROID_BELT|STATION_SLOT; dimId=-1 (INVALID_PLANET) for a non-descend body.
        if (args.length >= 10 && "add-poi".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            dev.stannismod.stellurgy.universe.SystemBodyKind kind;
            try {
                kind = dev.stannismod.stellurgy.universe.SystemBodyKind.valueOf(
                        args[7].toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException bad) {
                ProbeShared.send(sender, "{\"error\":\"bad kind\"}");
                return;
            }
            long sx = ProbeShared.parseIntOr(args[1], 0);
            long sy = ProbeShared.parseIntOr(args[2], 0);
            long sz = ProbeShared.parseIntOr(args[3], 0);
            long lx = ProbeShared.parseIntOr(args[4], 0);
            long ly = ProbeShared.parseIntOr(args[5], 0);
            long lz = ProbeShared.parseIntOr(args[6], 0);
            int dimId = ProbeShared.parseIntOr(args[8], dev.stannismod.stellurgy.api.Constants.INVALID_PLANET);
            int starId = ProbeShared.parseIntOr(args[9], 0);
            dev.stannismod.stellurgy.space.GalacticCoord coord =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(sx, sy, sz, lx, ly, lz);
            // A POI planted by hand does not move — say so, rather than letting a constructor decide.
            // The 11th argument is the body's RADIUS in Earth radii; without it the body has none,
            // which is a real state (a belt is not a sphere) and is what the sky draws as a marker.
            // A test that wants a body drawn at a size has to say what size, because the renderer
            // stopped guessing one from distance.
            double poiRadiusEarths = args.length >= 11 ? ProbeShared.parseDoubleOr(args[10], 0d) : 0d;
            dev.stannismod.stellurgy.universe.SystemBody body =
                    dev.stannismod.stellurgy.universe.SystemBody.fixedAt(coord, kind, dimId, starId)
                            .withRadius(poiRadiusEarths);
            reg.addPoi(body);
            ProbeShared.send(sender, "{\"ok\":true,\"cellKey\":\"" + coord.cellKey() + "\",\"descendTarget\":"
                    + body.isDescendTarget() + ",\"radiusEarths\":" + body.radiusEarths() + "}");
            return;
        }
        // cell-info <sx> <sy> <sz> [dimId]: what the universe registry says is AT one cell, and by which
        // route. Read-only. Exists because "the ship is in a cell with nothing in it" has three very
        // different causes that look identical from outside: the cell really is void; the cell hosts a
        // body but the member->anchor attribution (anchorForCell) cannot reach its system; or the system
        // resolves but its content list is empty. Reporting the anchor alongside the two body counts
        // separates them. The optional dimId also reports where the registry thinks THAT dimension is,
        // which is the address a navigation crystal is seeded with — so a disagreement between "the
        // address of dim N" and "what is at that address" is visible in one call.
        // frame <sx> <sy> <sz>: where the cell NAMED by that sector triple actually IS, right now —
        // the production CellFrames lookup, read straight off the universe registry. A cell's name is
        // eternal and its position is a function of time (it rides its primary), and those are two different
        // numbers: reporting only the name makes "the body is still in its cell" unfalsifiable, since
        // a name that never moves would say that even for a frame that never moved either.
        // frame <cellKey>: the same, for a cell named by KEY — the only way to name a cell inside a
        // zone, whose sector triple is counted in the zone's own lattice and means nothing alone.
        // frame <cellKey> <relativeToKey>: also where it is RELATIVE to a second cell, both read at the
        // one clock. Two separate calls straddle a tick, and a planet's heliocentric motion alone is
        // thousands of blocks a tick, so a difference of two calls measures the call gap.
        if ((args.length >= 4 || args.length == 2 || args.length == 3)
                && "frame".equalsIgnoreCase(args[0])) {
            boolean byKey = args.length <= 3;
            dev.stannismod.stellurgy.space.GalacticCoord name = byKey
                    ? dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[1])
                    : dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                    ProbeShared.parseIntOr(args[1], 0), ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    0L, 0L, 0L);
            long clock = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
            dev.stannismod.stellurgy.space.AbsolutePos origin =
                    dev.stannismod.stellurgy.space.SpaceSubsystem.cellFrameOriginAt(name, clock);
            StringBuilder out = new StringBuilder("{\"ok\":true,\"cellKey\":\"" + name.cellKey()
                    + "\",\"clock\":" + clock
                    + ",\"originSector\":[" + origin.sectorX() + "," + origin.sectorY() + ","
                    + origin.sectorZ() + "],\"originOffset\":[" + origin.localX() + ","
                    + origin.localY() + "," + origin.localZ() + "]");
            if (args.length == 3) {
                dev.stannismod.stellurgy.space.AbsolutePos other =
                        dev.stannismod.stellurgy.space.SpaceSubsystem.cellFrameOriginAt(
                                dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[2]), clock);
                long cell = dev.stannismod.stellurgy.space.GalacticCoord.CELL;
                out.append(",\"relativeTo\":\"").append(args[2]).append("\",\"relative\":[")
                        .append((origin.sectorX() - other.sectorX()) * cell + origin.localX() - other.localX())
                        .append(',')
                        .append((origin.sectorY() - other.sectorY()) * cell + origin.localY() - other.localY())
                        .append(',')
                        .append((origin.sectorZ() - other.sectorZ()) * cell + origin.localZ() - other.localZ())
                        .append(']');
            }
            ProbeShared.send(sender, out.append('}').toString());
            return;
        }
        // forget-name <dimId>: drop the RECORDED cell name of a dimension, so the next query has to
        // derive one. Exists because the store is a second, independent reason a name is stable, and
        // a test that never removes it cannot tell "the derivation is tick-invariant" from "something
        // wrote the answer down once". Removing the propping mechanism is how the remaining one gets
        // measured.
        if (args.length >= 2 && "forget-name".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            int dimId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            boolean held = reg.forgetName(dimId);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dimId + ",\"held\":" + held + "}");
            return;
        }
        // clock: read both clocks in one answer - the SPACE clock (the subsystem's own counter) and
        // the overworld's total world time. Read-only. They are two different numbers that used to be
        // one, and every claim about the space clock being independent of any world is a claim about
        // the pair, so the pair is what the probe reports.
        if (args.length >= 1 && "clock".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer overworld = server.getWorld(0);
            ProbeShared.send(sender, "{\"ok\":true,\"spaceClock\":"
                    + dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock()
                    + ",\"overworld\":" + (overworld == null ? -1L : overworld.getTotalWorldTime())
                    + "}");
            return;
        }
        // set-clock <ticks>: move the SPACE clock - the subsystem's own counter, which is what the
        // orbital law and every space-side elapsed time are evaluated against. `/time set` moves the
        // day-cycle time and leaves total time alone, so it cannot age a universe: without this probe
        // "a parked ship keeps its bodies for hours" is untestable except by waiting hours.
        //
        // It touches NO WORLD. This used to write the overworld's totalTime, and on a server shared
        // by the whole fork that meant one test aging the universe by eleven days moved every
        // vanilla and third-party `totalTime % N` gate with it. The overworld's own clock is reported
        // beside the new value so a caller can see that it did not move.
        if (args.length >= 2 && "set-clock".equalsIgnoreCase(args[0])) {
            long before = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
            dev.stannismod.stellurgy.Stellurgy.serverState().setSpaceClock(
                    ProbeShared.parseLongOr(args[1], before));
            net.minecraft.world.WorldServer overworld = server.getWorld(0);
            ProbeShared.send(sender, "{\"ok\":true,\"before\":" + before + ",\"spaceClock\":"
                    + dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock()
                    + ",\"overworld\":" + (overworld == null ? -1L : overworld.getTotalWorldTime())
                    + "}");
            return;
        }
        // set-world-clock <totalTicks>: move the OVERWORLD's total world time and nothing else. What
        // set-clock used to do, kept because the two clocks being independent is only assertable
        // against a fixture in which they DISAGREE - and on a fresh world they both start at zero and
        // both advance once per tick, so nothing diverges by itself. This is the verb that authors
        // the divergence; it does not belong on a shared server.
        if (args.length >= 2 && "set-world-clock".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer overworld = server.getWorld(0);
            if (overworld == null) {
                ProbeShared.send(sender, "{\"error\":\"overworld not loaded\"}");
                return;
            }
            long before = overworld.getTotalWorldTime();
            // `set-world-clock behind-space <ticks>` puts the overworld exactly that far behind the
            // space clock as read in THIS command. Two commands cannot: the server ticks between
            // them, so a split computed from an earlier reply arrives larger than asked.
            long target = args.length >= 3 && "behind-space".equalsIgnoreCase(args[1])
                    ? dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock() - ProbeShared.parseLongOr(args[2], 0L)
                    : ProbeShared.parseLongOr(args[1], before);
            overworld.getWorldInfo().setWorldTotalTime(target);
            ProbeShared.send(sender, "{\"ok\":true,\"before\":" + before + ",\"overworld\":"
                    + overworld.getTotalWorldTime() + ",\"spaceClock\":"
                    + dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock() + "}");
            return;
        }
        // cell-info <sx> <sy> <sz>  OR  cell-info <cellKey>
        //
        // The KEY form is not a convenience: a sector triple no longer names every cell, because a
        // body inside a ZONE is counted in that zone's own lattice. Taking a key apart into three
        // numbers reads it as galactic and asks about a different place entirely.
        boolean cellInfoByKey = args.length >= 2 && "cell-info".equalsIgnoreCase(args[0])
                && (args[1].indexOf('_') >= 0 || args[1].indexOf(
                dev.stannismod.stellurgy.space.GalacticCoord.ZONE_SEPARATOR) >= 0);
        if (cellInfoByKey || (args.length >= 4 && "cell-info".equalsIgnoreCase(args[0]))) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            dev.stannismod.stellurgy.space.GalacticCoord cell = cellInfoByKey
                    ? dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[1])
                    : dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                    ProbeShared.parseIntOr(args[1], 0), ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    0L, 0L, 0L);
            if (cell == null) {
                ProbeShared.send(sender, "{\"error\":\"malformed cell key\"}");
                return;
            }
            java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> anchor =
                    reg.anchorForCell(cell);
            StringBuilder out = new StringBuilder("{\"ok\":true,\"cellKey\":\"")
                    .append(cell.cellKey()).append("\",\"anchor\":")
                    .append(anchor.isPresent() ? "\"" + anchor.get().cellKey() + "\"" : "null")
                    .append(",\"bodiesAt\":").append(reg.bodiesAt(cell).size())
                    .append(",\"systemBodies\":").append(reg.systemBodiesAt(cell).size())
                    .append(",\"hasOverride\":").append(reg.hasOverrideAt(cell))
                    .append(",\"bodies\":[");
            int n = 0;
            for (dev.stannismod.stellurgy.universe.SystemBody b : reg.systemBodiesAt(cell)) {
                if (n++ > 0) {
                    out.append(',');
                }
                probe.telescopeDriveNav.appendCellInfoBody(out, b);
            }
            out.append(']');
            // The bodies AT THIS CELL, separately from the whole system's. The two are easy to
            // confuse and the difference decides everything: "is there somewhere to land here" is a
            // question about this cell, and answering it off the system-wide list says yes as long
            // as the system has a planet ANYWHERE in it.
            out.append(",\"cellBodies\":[");
            n = 0;
            for (dev.stannismod.stellurgy.universe.SystemBody b : reg.bodiesAt(cell)) {
                if (n++ > 0) {
                    out.append(',');
                }
                probe.telescopeDriveNav.appendCellInfoBody(out, b);
            }
            out.append(']');
            // WHICH ARGUMENT CARRIES THE DIM DEPENDS ON THE FORM THE CALLER USED, and reading it
            // from a fixed index is how the by-key form came to drop it silently. `cell-info
            // <sx> <sy> <sz> [dim]` puts it at args[4]; `cell-info <key> [dim]` puts it at args[2].
            // Until 2026-09-17 only the first index was read, so `cell-info 19_0_0 14` answered a
            // reply with no `dimCell` at all -- and a caller asking where the dim sits then had to
            // conclude the registry places it nowhere. A server-tier test did exactly that.
            int dimArg = cellInfoByKey ? 2 : 4;
            if (args.length > dimArg) {
                int dimId = ProbeShared.parseIntOr(args[dimArg], Integer.MIN_VALUE);
                java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> forDim =
                        reg.coordForPlanet(dimId);
                out.append(",\"dim\":").append(dimId).append(",\"dimCell\":")
                        .append(forDim.isPresent() ? "\"" + forDim.get().cellKey() + "\"" : "null");
            }
            out.append('}');
            ProbeShared.send(sender, out.toString());
            return;
        }
        // gen-config: READ-ONLY. The generator the save's universe registry has in force, by simple
        // class name, and — for a procedural one — the configuration that generator was BUILT from,
        // read off the generator itself rather than off the pack's staging field: the question a pack
        // author asks is "what does the running universe use", and the answer to that lives past
        // UniverseRegistry.populate, where the schema turns the staged config into a generator.
        // `config` is null for a generator that carries none (an authored-anchors-only universe), so
        // "no procedural sky" is a value and not a missing field.
        if (args.length >= 1 && "gen-config".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            dev.stannismod.stellurgy.universe.IGalaxyGenerator inForce = reg.generator();
            dev.stannismod.stellurgy.universe.GalaxyGenConfig cfg =
                    inForce instanceof dev.stannismod.stellurgy.universe.ClusteredGalaxyGenerator
                            ? ((dev.stannismod.stellurgy.universe.ClusteredGalaxyGenerator) inForce).config()
                            : null;
            StringBuilder out = new StringBuilder("{\"generator\":\"")
                    .append(inForce == null ? "null" : inForce.getClass().getSimpleName()).append('"');
            if (cfg == null) {
                out.append(",\"config\":null}");
                ProbeShared.send(sender, out.toString());
                return;
            }
            Map<String, Object> scalars = new LinkedHashMap<>();
            scalars.put("density", cfg.density);
            scalars.put("minSpacing", cfg.minSpacing);
            scalars.put("galaxySpacing", cfg.galaxySpacing);
            scalars.put("galaxyDensity", cfg.galaxyDensity);
            String scalarJson = ProbeShared.jsonMap(scalars);
            out.append(",\"config\":").append(scalarJson, 0, scalarJson.length() - 1);
            out.append(",\"starTypes\":[");
            for (int i = 0; i < cfg.starTypes.size(); i++) {
                dev.stannismod.stellurgy.universe.GalaxyGenConfig.StarType t = cfg.starTypes.get(i);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("temperature", t.temperature);
                m.put("minSize", t.minSize);
                m.put("maxSize", t.maxSize);
                m.put("weight", t.weight);
                out.append(i > 0 ? "," : "").append(ProbeShared.jsonMap(m));
            }
            out.append("],\"galaxyTypes\":[");
            for (int i = 0; i < cfg.galaxyTypes.size(); i++) {
                dev.stannismod.stellurgy.universe.GalaxyGenConfig.GalaxyType t = cfg.galaxyTypes.get(i);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", t.name);
                m.put("profile", t.profile.name());
                m.put("minRadiusLy", t.minRadiusLy);
                m.put("maxRadiusLy", t.maxRadiusLy);
                m.put("scaleHeightRatio", t.scaleHeightRatio);
                m.put("armCount", t.armCount);
                m.put("rotationSpeedKmS", t.rotationSpeedKmS);
                m.put("coreRadiusFraction", t.coreRadiusFraction);
                m.put("minSatellites", t.minSatellites);
                m.put("maxSatellites", t.maxSatellites);
                m.put("weight", t.weight);
                out.append(i > 0 ? "," : "").append(ProbeShared.jsonMap(m));
            }
            out.append("],\"reservedGalaxies\":[");
            for (int i = 0; i < cfg.reservedGalaxies.size(); i++) {
                out.append(i > 0 ? "," : "").append('"')
                        .append(ProbeShared.escapeJson(cfg.reservedGalaxies.get(i).toString())).append('"');
            }
            out.append("]}}");
            ProbeShared.send(sender, out.toString());
            return;
        }
        // anchor <starId>: READ-ONLY. The galactic anchor the registry holds as DECLARED for a star —
        // the galaxy it was declared against ("home" or "gx,gy,gz") and its galaxy-local cell — as
        // populate() applied it from the pack's staged anchors. `declared:false` for a star that
        // declared none, which is a value: such a star gets a fallback coordinate, not a declaration.
        if (args.length >= 2 && "anchor".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            int starId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (reg == null || starId == Integer.MIN_VALUE) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable or invalid star id\",\"value\":\""
                        + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.universe.GalacticAnchor declared = reg.declaredAnchorFor(starId);
            // `cell`: where the registry PLACED the star — the absolute cell its system is anchored at,
            // declared or fallback; null when it holds no placement for that id.
            java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> placed = reg.coordForSystem(starId);
            String cell = placed.isPresent() ? "\"" + placed.get().cellKey() + "\"" : "null";
            if (declared == null) {
                ProbeShared.send(sender, "{\"starId\":" + starId + ",\"declared\":false,\"cell\":" + cell + "}");
                return;
            }
            ProbeShared.send(sender, "{\"starId\":" + starId + ",\"cell\":" + cell + ",\"declared\":true,\"galaxy\":\""
                    + ProbeShared.escapeJson(declared.galaxy().toString()) + "\",\"local\":["
                    + declared.local().sectorX() + "," + declared.local().sectorY() + ","
                    + declared.local().sectorZ() + "]}");
            return;
        }
        // gen-install <density> <minSpacing> [seed]: install a procedural galaxy generator at a test's
        // own density and bind a seed — the shipped configuration is sparse, so a test that needs
        // procedural systems close to it asks for them here. `gen-reset` puts back the generator and the seed the save
        // had before the first install; a shared-server class MUST call it, because the generator and
        // the seed are the server's.
        //
        // The GALAXY lattice keeps its shipped parameters. A caller near the origin is inside the home
        // galaxy's core, where the profile is at its densest, so <density> alone says how full the sky
        // is — which is the one thing a test about procedural systems is actually asking for.
        if (args.length >= 3 && "gen-install".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            double density = ProbeShared.parseDoubleOr(args[1], 0.9d);
            int minSpacing = ProbeShared.parseIntOr(args[2], 8);
            long seed = args.length >= 4 ? ProbeShared.parseLongOr(args[3], 0L) : reg.worldSeed();
            dev.stannismod.stellurgy.universe.GalaxyGenConfig genDefaults =
                    dev.stannismod.stellurgy.universe.GalaxyGenConfig.defaults();
            if (probe.celestial.parkedGenerator == null) {
                probe.celestial.parkedGenerator = reg.generator();
                probe.celestial.parkedWorldSeed = reg.worldSeed();
            }
            reg.attachGenerator(
                    new dev.stannismod.stellurgy.universe.ClusteredGalaxyGenerator(
                            dev.stannismod.stellurgy.Stellurgy.serverDimensions().reports(),
                            new dev.stannismod.stellurgy.universe.GalaxyGenConfig(minSpacing, density,
                                    genDefaults.galaxySpacing, genDefaults.galaxyDensity, null, null)));
            reg.bindWorldSeed(seed);
            ProbeShared.send(sender, "{\"ok\":true,\"seed\":" + seed + ",\"minSpacing\":" + minSpacing + "}");
            return;
        }
        if (args.length >= 1 && "gen-reset".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            boolean restored = probe.celestial.parkedGenerator != null && reg != null;
            if (restored) {
                reg.attachGenerator(probe.celestial.parkedGenerator);
                reg.bindWorldSeed(probe.celestial.parkedWorldSeed);
                probe.celestial.parkedGenerator = null;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"restored\":" + restored + "}");
            return;
        }
        // gen-empty: the void between authored anchors, as a pack's procedural="false" would have it —
        // for a scenario whose subject must not share its sky with the save's procedural field.
        // `gen-reset` puts back what was in force before, exactly as after gen-install.
        if (args.length >= 1 && "gen-empty".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            if (probe.celestial.parkedGenerator == null) {
                probe.celestial.parkedGenerator = reg.generator();
                probe.celestial.parkedWorldSeed = reg.worldSeed();
            }
            reg.detachGenerator();
            ProbeShared.send(sender, "{\"ok\":true,\"generator\":\"" + reg.generator().getClass().getSimpleName() + "\"}");
            return;
        }
        // find-procedural <radiusInSuperCells>: the first body a ship could land on that has NO dimension
        // yet — the precondition of every realization test, and the thing that is impossible to write
        // down as a literal because it depends on the seed.
        //
        // THE SWEEP IS BY SUPER-CELL, NEVER BY CELL. It used to walk raw cells around the origin, which
        // worked only while a system's extent was a fraction of the star spacing. A body now stands
        // where its own orbit puts it — one AU is about 150 cells — so a body is hundreds to thousands
        // of cells from its star, and a box of a few cells around the origin contains nothing whatever
        // the galaxy holds. Each probe asks the registry for the WHOLE system its super-cell belongs to.
        if (args.length >= 2 && "find-procedural".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            long r = ProbeShared.parseIntOr(args[1], 8);
            long s = Math.max(1L, reg.generator()
                    .minSpacingCells());
            for (long x = -r; x <= r; x++) {
                for (long y = -r; y <= r; y++) {
                    for (long z = -r; z <= r; z++) {
                        dev.stannismod.stellurgy.space.GalacticCoord probe =
                                dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                        x * s, y * s, z * s, 0L, 0L, 0L);
                        for (dev.stannismod.stellurgy.universe.SystemBody b
                                : reg.systemBodiesAt(probe)) {
                            if (b.kind().canDescend()
                                    && b.dimId() == dev.stannismod.stellurgy.api.Constants.INVALID_PLANET) {
                                // The BODY's own cell, not the probe's: that is the address every
                                // follow-up verb (cell-info, derived, realize) is aimed at.
                                dev.stannismod.stellurgy.space.GalacticCoord cell = b.name();
                                ProbeShared.send(sender, "{\"ok\":true,\"sx\":" + cell.sectorX() + ",\"sy\":"
                                        + cell.sectorY() + ",\"sz\":" + cell.sectorZ()
                                        + ",\"cellKey\":\"" + cell.cellKey() + "\",\"kind\":\"" + b.kind()
                                        + "\",\"orbitalDist\":" + b.orbitalDistance()
                                        + ",\"starId\":" + b.starId() + "}");
                                return;
                            }
                        }
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no unrealized landable body in range\"}");
            return;
        }
        // find-moon <radius> [giant]: the first MOON in range, reported with its own cell and variant
        // AND its parent's - the identity `realize` takes, so a caller can mint a chosen body instead
        // of "whatever the cell offers first".
        // With the literal "giant" the sweep accepts only a GAS GIANT parent: that kind is not a
        // descent target, so no descent ever realizes it, and its moons are the ones for which "the
        // parent has no world yet" is a permanent condition rather than an ordering accident.
        //
        // TWO CELLS, not one. A moon used to share its parent's cell, so one cell key plus two
        // variants named the whole family; a moon now has a cell of its own inside its parent's
        // ZONE, whose key is the parent's cell. Reported as `cellKey` (the moon's, which is what
        // `realize` is called with) and `parentCellKey` beside it, so a caller that needs the parent
        // does not have to reconstruct it from a string. The old single-cell form did not merely go
        // stale: `realizableBodiesAt(moonCell)` no longer holds the parent, so the sweep found no
        // family at all and reported "no moon in range" for a galaxy full of them.
        if (args.length >= 2 && "find-moon".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            boolean giantOnly = args.length >= 3 && "giant".equalsIgnoreCase(args[2]);
            long r = ProbeShared.parseIntOr(args[1], 8);
            long s = Math.max(1L, reg.generator()
                    .minSpacingCells());
            for (long x = -r; x <= r; x++) {
                for (long y = -r; y <= r; y++) {
                    for (long z = -r; z <= r; z++) {
                        dev.stannismod.stellurgy.space.GalacticCoord probe =
                                dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                        x * s, y * s, z * s, 0L, 0L, 0L);
                        for (dev.stannismod.stellurgy.universe.SystemBody b
                                : reg.systemBodiesAt(probe)) {
                            if (b.kind() != dev.stannismod.stellurgy.universe.SystemBodyKind.MOON) {
                                continue;
                            }
                            dev.stannismod.stellurgy.space.GalacticCoord cell = b.name();
                            // The parent is the body whose CELL is this moon's zone: a moon's name
                            // is a path and contains its parent's, so this is a lookup and not a
                            // proximity guess.
                            dev.stannismod.stellurgy.universe.SystemBody parent = null;
                            int moons = 0;
                            for (dev.stannismod.stellurgy.universe.SystemBody m
                                    : reg.systemBodiesAt(probe)) {
                                if (m.kind() == dev.stannismod.stellurgy.universe.SystemBodyKind.MOON) {
                                    if (java.util.Objects.equals(m.name().zone(), cell.zone())) {
                                        moons++;
                                    }
                                } else if (m.name().cellKey().equals(cell.zone())) {
                                    parent = m;
                                }
                            }
                            if (parent == null) {
                                continue; // a moon whose zone names no body of this system
                            }
                            java.util.OptionalInt moonVar = reg.variantOf(b);
                            java.util.OptionalInt parentVar = reg.variantOf(parent);
                            if (!moonVar.isPresent() || !parentVar.isPresent()) {
                                continue; // an identity that does not separate: never guessed
                            }
                            boolean giant = parent.kind()
                                    == dev.stannismod.stellurgy.universe.SystemBodyKind.GAS_GIANT;
                            if (giantOnly && !giant) {
                                continue;
                            }
                            ProbeShared.send(sender, "{\"ok\":true,\"sx\":" + cell.sectorX() + ",\"sy\":"
                                    + cell.sectorY() + ",\"sz\":" + cell.sectorZ()
                                    + ",\"cellKey\":\"" + cell.cellKey() + "\",\"parentCellKey\":\""
                                    + parent.name().cellKey() + "\",\"moonVariant\":"
                                    + moonVar.getAsInt() + ",\"parentVariant\":"
                                    + parentVar.getAsInt()
                                    + ",\"parentKind\":\"" + parent.kind() + "\",\"parentGasGiant\":"
                                    + giant + ",\"moons\":" + moons + ",\"family\":"
                                    + reg.realizableBodiesAt(cell).size() + "}");
                            return;
                        }
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no moon in range\"}");
            return;
        }
        // find-giant <radius> [unrealized]: the first GAS GIANT in a box of `radius` minimum spacings
        // each way, reported by its cellKey, its `variant` among the cell's realizable bodies and the
        // `dim` it holds (INVALID_PLANET while it is not yet a place). With the literal `unrealized`
        // a giant that already holds a dim is passed over: on a shared server an earlier scenario may
        // have made the first one a place, and a test of the moment it BECOMES one needs a giant that
        // has not.
        if (args.length >= 2 && "find-giant".equalsIgnoreCase(args[0])) {
            boolean onlyUnrealized = args.length >= 3 && "unrealized".equalsIgnoreCase(args[2]);
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            long r = ProbeShared.parseIntOr(args[1], 8);
            long s = Math.max(1L, reg.generator().minSpacingCells());
            for (long x = -r; x <= r; x++) {
                for (long y = -r; y <= r; y++) {
                    for (long z = -r; z <= r; z++) {
                        dev.stannismod.stellurgy.space.GalacticCoord probe =
                                dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                        x * s, y * s, z * s, 0L, 0L, 0L);
                        for (dev.stannismod.stellurgy.universe.SystemBody b : reg.systemBodiesAt(probe)) {
                            if (b.kind() != dev.stannismod.stellurgy.universe.SystemBodyKind.GAS_GIANT
                                    || (onlyUnrealized && b.dimId()
                                            != dev.stannismod.stellurgy.api.Constants.INVALID_PLANET)) {
                                continue;
                            }
                            java.util.OptionalInt variant = reg.variantOf(b);
                            if (!variant.isPresent()) {
                                continue; // an identity that does not separate: never guessed
                            }
                            ProbeShared.send(sender, "{\"ok\":true,\"cellKey\":\"" + b.name().cellKey()
                                    + "\",\"variant\":" + variant.getAsInt()
                                    + ",\"dim\":" + b.dimId()
                                    + ",\"family\":" + reg.realizableBodiesAt(b.name()).size() + "}");
                            return;
                        }
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no gas giant in range\"}");
            return;
        }
        // derived <sx> <sy> <sz>: what the DERIVATION says about the body in that cell, without
        // realizing anything. This is the answer a telescope gives from across the system, and the whole
        // point of it is that a landing has to agree with it — so a test compares this against the
        // realized dimension's own properties rather than against a literal it wrote itself.
        if (args.length >= 4 && "derived".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            dev.stannismod.stellurgy.space.GalacticCoord cell =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                            ProbeShared.parseIntOr(args[1], 0), ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                            0L, 0L, 0L);
            java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> anchor =
                    reg.anchorForCell(cell);
            java.util.Optional<dev.stannismod.stellurgy.api.dimension.solar.StellarBody> star =
                    reg.starAt(cell);
            dev.stannismod.stellurgy.universe.SystemBody target = null;
            int variant = 0;
            int seen = 0;
            for (dev.stannismod.stellurgy.universe.SystemBody b : reg.bodiesAt(cell)) {
                if (b.kind() == dev.stannismod.stellurgy.universe.SystemBodyKind.STAR
                        || b.kind() == dev.stannismod.stellurgy.universe.SystemBodyKind.STATION_SLOT
                        || b.kind() == dev.stannismod.stellurgy.universe.SystemBodyKind.ASTEROID_BELT) {
                    continue;
                }
                if (target == null && b.kind().canDescend()) {
                    target = b;
                    variant = seen;
                }
                seen++;
            }
            if (target == null || !anchor.isPresent() || !star.isPresent()) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no landable body derivable at that cell\"}");
                return;
            }
            dev.stannismod.stellurgy.universe.BodyProfile p =
                    reg.generator()
                            .derivation().derive(reg.worldSeed(),
                                    anchor.get(), target.name(), variant, star.get(),
                                    target.kind() == dev.stannismod.stellurgy.universe.SystemBodyKind.MOON,
                                    target.orbitalDistance(),
                                    dev.stannismod.stellurgy.Stellurgy.serverDimensions().reports());
            ProbeShared.send(sender, "{\"ok\":true,\"type\":\"" + p.typeName() + "\",\"orbitalDist\":"
                    + p.orbitalDistance() + ",\"mass\":" + p.massEarths() + ",\"radius\":"
                    + p.radiusEarths() + ",\"gravity\":" + p.gravityPercent() + ",\"pressure\":"
                    + p.pressure() + ",\"temperature\":" + p.temperatureKelvin() + ",\"oxygen\":"
                    + p.hasOxygen() + ",\"locked\":" + p.tidallyLocked() + ",\"metallicity\":"
                    + p.metallicity() + ",\"terrainSource\":\"" + p.terrain().source() + "\"}");
            return;
        }
        // realize <sx> <sy> <sz>: mint the dimension for the landable body in that cell and report what
        // the world it produced actually carries. The realization path a descent drives, called
        // directly, so the properties can be compared with `derived` without flying anything.
        // realize <sx> <sy> <sz> [variant]  OR  realize <cellKey> [variant]
        //
        // The KEY form exists because a sector triple no longer names every cell: a moon's is counted
        // in its parent's ZONE lattice, so `19_0_0.213_0_0` and a bare `213 0 0` are different places
        // and the second one is somewhere else entirely. A caller with a key must be able to pass it
        // through unchanged rather than take it apart — taking it apart is exactly how it would be
        // read as galactic.
        boolean realizeByKey = args.length >= 2 && "realize".equalsIgnoreCase(args[0])
                && (args[1].indexOf('_') >= 0 || args[1].indexOf(
                dev.stannismod.stellurgy.space.GalacticCoord.ZONE_SEPARATOR) >= 0);
        if (realizeByKey || (args.length >= 4 && "realize".equalsIgnoreCase(args[0]))) {
            dev.stannismod.stellurgy.space.GalacticCoord cell = realizeByKey
                    ? dev.stannismod.stellurgy.space.GalacticCoord.fromCellKey(args[1])
                    : dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                    ProbeShared.parseIntOr(args[1], 0), ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                    0L, 0L, 0L);
            if (cell == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"malformed cell key\"}");
                return;
            }
            // A cell names a family - a planet and whatever else stands in its address - so the probe
            // states WHICH of them it means. Default 0, with an optional variant arg; a caller that
            // wants a particular body has to say so, exactly as a descent does.
            int variant = realizeByKey
                    ? (args.length >= 3 ? ProbeShared.parseIntOr(args[2], 0) : 0)
                    : (args.length >= 5 ? ProbeShared.parseIntOr(args[4], 0) : 0);
            java.util.List<dev.stannismod.stellurgy.universe.SystemBody> family =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server) == null
                            ? java.util.Collections.<dev.stannismod.stellurgy.universe.SystemBody>emptyList()
                            : dev.stannismod.stellurgy.universe.UniverseRegistry.get(server)
                              .realizableBodiesAt(cell);
            if (variant < 0 || variant >= family.size()) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no body with that variant in the cell\"}");
                return;
            }
            int dimId = dev.stannismod.stellurgy.universe.PlanetRealizer.realize(server,
                    family.get(variant));
            if (dimId == dev.stannismod.stellurgy.api.Constants.INVALID_PLANET) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"nothing landable in that cell\"}");
                return;
            }
            dev.stannismod.stellurgy.dimension.DimensionProperties props =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                            .getDimensionPropertiesOrNull(dimId);
            if (props == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"dim\":" + dimId + ",\"reason\":\"no properties registered\"}");
                return;
            }
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            boolean descendTarget = false;
            if (reg != null) {
                for (dev.stannismod.stellurgy.universe.SystemBody b : reg.bodiesAt(cell)) {
                    if (b.dimId() == dimId && b.isDescendTarget()) {
                        descendTarget = true;
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dimId + ",\"name\":\"" + props.getName()
                    + "\",\"orbitalDist\":" + props.getOrbitalDist() + ",\"mass\":" + props.getMass()
                    + ",\"radius\":" + props.getRadius() + ",\"gravity\":"
                    + Math.round(props.getGravitationalMultiplier() * 100f) + ",\"pressure\":"
                    + props.getAtmosphereDensity() + ",\"temperature\":" + props.getAverageTemp()
                    + ",\"oxygen\":" + props.hasOxygen() + ",\"locked\":" + props.isTidallyLocked()
                    + ",\"metallicity\":" + props.getMetallicity() + ",\"gasGiant\":"
                    + props.isGasGiant() + ",\"terrainSource\":\"" + props.getTerrainSource()
                    // Moon-ness, and the dimension it hangs off. Reported because a moon whose parent
                    // had no world was written down as a PLANET at the parent's own orbit, silently:
                    // without these two fields the probe answers "ok" for a world that is wrong in the
                    // one way that matters, and the test cannot tell.
                    + "\",\"moon\":" + props.isMoon() + ",\"parent\":" + props.getParentPlanet()
                    + ",\"descendTarget\":" + descendTarget + ",\"starId\":" + props.getStarId() + "}");
            return;
        }
        // find-afc <dim> [shipId]: report a subspace block position + durable ship id of the settled ship
        // in slot <dim>, so a descent e2e can drive requestDescent for it. The ledger names the ship; the
        // ship's own name resolves the hull (durable id -> physics id -> that ship's shipyard), read
        // through the queryable ship registry, NOT a loaded-TE scan (a headless slot ship's blocks are
        // not in loadedTileEntityList). No step of it asks what stands at a coordinate.
        //
        // With shipId given the answer is about THAT ship and no other. Without it, the slot's first
        // settled ship answers — which is the honest form only while the caller's own ship is provably
        // the only one settled there, and stops being true the moment a scenario puts two in one slot.
        if (args.length >= 2 && "find-afc".equalsIgnoreCase(args[0])) {
            int slotDim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            String wantShip = args.length >= 3 ? args[2] : null;
            net.minecraft.world.WorldServer w = net.minecraftforge.common.DimensionManager.getWorld(slotDim);
            dev.stannismod.stellurgy.space.SpaceSubsystem spaceStack = liveStack();
            dev.stannismod.stellurgy.space.ShipLedger ledger =
                    spaceStack == null ? null : spaceStack.ledger;
            if (w == null || ledger == null) {
                ProbeShared.send(sender, "{\"error\":\"world or ledger not ready\"}");
                return;
            }
            for (java.util.Map.Entry<java.util.UUID, dev.stannismod.stellurgy.space.ShipLedger.Entry> e
                    : ledger.snapshot().entrySet()) {
                dev.stannismod.stellurgy.space.ShipLedger.Entry entry = e.getValue();
                if (entry.state != dev.stannismod.stellurgy.space.ShipLedger.State.SETTLED
                        || ProbeShared.slotDimOfCell(entry.coord) != slotDim
                        || (wantShip != null && !wantShip.equals(e.getKey().toString()))) {
                    continue;
                }
                // The hull is reached through the ship's OWN NAME: durable id -> physics id -> that
                // ship's shipyard. The ledger coord is used for nothing but choosing the row now. It
                // used to give a world pose that the world was asked what stood at, and an arrival
                // depth is deterministic, so the ship that settled there first answered for every
                // ship that settled there since.
                java.util.UUID hull = dev.stannismod.stellurgy.integration.vs.VSIntegration
                        .registeredShipUuid(w, e.getKey());
                net.minecraft.util.math.BlockPos block = hull == null ? null
                        : dev.stannismod.stellurgy.integration.vs.VSIntegration.shipBlockOf(w, hull);
                if (block != null) {
                    // `x,y,z` is A block of the ship (first non-air in ITS shipyard) — what a caller
                    // addressing "a ship by one of its blocks" needs. `afc*` is the flight COMPUTER,
                    // which is a different block and the one a caller commanding the ship needs. Both
                    // come from the yard the ship's own name resolves to, so neither can be a
                    // neighbour's block.
                    net.minecraft.util.math.BlockPos afc = dev.stannismod.stellurgy.integration.vs
                            .VSIntegration.flightComputerOf(w, hull);
                    // Still CHECKED, and no longer against proximity: the durable id -> physics id
                    // index is a second copy of a fact whose original lives in this tile's own NBT, and
                    // two copies of one fact can disagree. A mismatch reports afcFound:false — a loud
                    // miss — rather than describing a stale binding's craft as this ship's.
                    TileEntity afcTe = afc == null ? null : w.getTileEntity(afc);
                    boolean afcIsOurs = afcTe instanceof dev.stannismod.stellurgy.tile
                            .TileAdvancedFlightComputer
                            && e.getKey().equals(((dev.stannismod.stellurgy.tile
                            .TileAdvancedFlightComputer) afcTe).shipIdOrNull());
                    // The PHYSICS mod's id for this ship, so a caller holding a durable Stellurgy id can go
                    // on asking about the same craft through the `vs` verbs — which are keyed by that
                    // id and by nothing else. It is the missing half of following a NAMED ship across
                    // a crossing: the crossing re-assembles the hull, so the VS id on the far side is
                    // a new one, and a caller without this falls back to "the nearest ship", which
                    // stops being an identity the moment two scenarios settle in one cell.
                    //
                    // Reported only when the computer confirmed the name, so a caller never carries
                    // an id forward from a binding this call could not corroborate.
                    String vsId = afcIsOurs ? hull.toString() : null;
                    StringBuilder out2 = new StringBuilder("{\"ok\":true,\"found\":true,\"x\":");
                    out2.append(block.getX()).append(",\"y\":").append(block.getY())
                            .append(",\"z\":").append(block.getZ())
                            .append(",\"shipId\":\"").append(e.getKey()).append("\"")
                            .append(",\"vsId\":").append(vsId == null ? "null" : "\"" + vsId + "\"")
                            .append(",\"afcFound\":").append(afcIsOurs);
                    if (afcIsOurs) {
                        out2.append(",\"afcX\":").append(afc.getX())
                                .append(",\"afcY\":").append(afc.getY())
                                .append(",\"afcZ\":").append(afc.getZ());
                    }
                    ProbeShared.send(sender, out2.append('}').toString());
                    return;
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"found\":false}");
            return;
        }
        if (args.length >= 1 && "roundtrip".equalsIgnoreCase(args[0])) {
            // Whole rebind round-trip in ONE synchronous probe call (no ticks between steps, so no
            // auto-unload and no lag-corrupted response capture): place a marker in cell A, rebind
            // through cell B (which must not see A's marker), place a marker in B, rebind back to A.
            // Pass iff A's marker persisted and B's marker did not bleed into A (folder isolation).
            int slot = dev.stannismod.stellurgy.Stellurgy.serverState().slots.registerAdditionalSlots(1)[0];
            net.minecraft.util.math.BlockPos p1 = new net.minecraft.util.math.BlockPos(0, 64, 0);
            net.minecraft.util.math.BlockPos p2 = new net.minecraft.util.math.BlockPos(1, 64, 1);
            net.minecraft.block.state.IBlockState stone = net.minecraft.init.Blocks.STONE.getDefaultState();

            net.minecraft.world.WorldServer w = dev.stannismod.stellurgy.space.SpaceSlotPool.loadScratch(slot, "A");
            w.setBlockState(p1, stone);
            boolean r1 = w.getBlockState(p1).getBlock() == net.minecraft.init.Blocks.STONE;

            dev.stannismod.stellurgy.space.SpaceSlotPool.unload(slot);
            w = dev.stannismod.stellurgy.space.SpaceSlotPool.loadScratch(slot, "B");
            boolean r2 = w.getBlockState(p1).getBlock() == net.minecraft.init.Blocks.STONE;
            w.setBlockState(p2, stone);

            dev.stannismod.stellurgy.space.SpaceSlotPool.unload(slot);
            w = dev.stannismod.stellurgy.space.SpaceSlotPool.loadScratch(slot, "A");
            boolean r3 = w.getBlockState(p1).getBlock() == net.minecraft.init.Blocks.STONE;
            boolean r4 = w.getBlockState(p2).getBlock() == net.minecraft.init.Blocks.STONE;
            dev.stannismod.stellurgy.space.SpaceSlotPool.unload(slot);

            boolean pass = r1 && !r2 && r3 && !r4;
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"aMarkerSet\":" + r1
                    + ",\"bSeesAMarker\":" + r2 + ",\"aMarkerAfterRoundtrip\":" + r3
                    + ",\"bMarkerBledIntoA\":" + r4 + ",\"pass\":" + pass + "}");
            return;
        }
        if (args.length >= 1 && "manager".equalsIgnoreCase(args[0])) {
            // Drive the whole SpaceManager + PoolSlotBinder controller synchronously in one probe:
            // dirty-cell flush + reload (store round-trip through the manager), clean-cell isolation,
            // and GC deletion of an idle stored cell's on-disk folder. Pool of 1 forces an eviction
            // on every fresh materialize, so a single slot cycles A -> B -> A -> B.
            //
            // The "pool of 1" is the whole arrangement, so this manager must see ONE slot - its own.
            // `PoolSlotBinder.slotDims()` answers with EVERY registered slot, which now includes the
            // production pool (the subsystem registers wherever the mod runs). Scratch dims are
            // appended, never renumbered, so the scratch slot's id stays valid; what has to be
            // narrowed is the SET this manager is allowed to bind. Without the narrowing there are
            // enough free slots that nothing is ever evicted, and the probe reports pass=false while
            // measuring nothing - the eviction it exists to test never happens.
            final int[] scratchSlot =
                    dev.stannismod.stellurgy.Stellurgy.serverState().slots.registerAdditionalSlots(1);
            dev.stannismod.stellurgy.space.SlotBinder ownSlotOnly =
                    new dev.stannismod.stellurgy.space.SlotBinder() {
                        private final dev.stannismod.stellurgy.space.PoolSlotBinder real =
                                new dev.stannismod.stellurgy.space.PoolSlotBinder();

                        @Override
                        public int[] slotDims() {
                            return scratchSlot.clone();
                        }

                        @Override
                        public void load(int dimId,
                                         dev.stannismod.stellurgy.space.GalacticCoord cell) {
                            real.load(dimId, cell);
                        }

                        @Override
                        public void unload(int dimId) {
                            real.unload(dimId);
                        }

                        @Override
                        public void discard(int dimId) {
                            real.discard(dimId);
                        }

                        @Override
                        public void deleteStore(String cellKey) {
                            real.deleteStore(cellKey);
                        }

                        @Override
                        public boolean hasStored(String cellKey) {
                            return real.hasStored(cellKey);
                        }

                        @Override
                        public java.util.List<String> storedCells() {
                            return real.storedCells();
                        }
                    };
            dev.stannismod.stellurgy.space.SpaceManager mgr =
                    new dev.stannismod.stellurgy.space.SpaceManager(
                            ownSlotOnly,
                            () -> 0L,
                            new dev.stannismod.stellurgy.space.SpaceManager.Config(
                                    dev.stannismod.stellurgy.space.SpaceManager.GcPolicy.COUNT, 0L, 0));
            dev.stannismod.stellurgy.space.GalacticCoord a =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(1, 0, 0, 0, 0, 0);
            dev.stannismod.stellurgy.space.GalacticCoord b =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(2, 0, 0, 0, 0, 0);
            net.minecraft.util.math.BlockPos p1 = new net.minecraft.util.math.BlockPos(0, 64, 0);
            net.minecraft.block.state.IBlockState stone = net.minecraft.init.Blocks.STONE.getDefaultState();

            // 1. Materialize A, diverge it with a marker block, release.
            int slot = mgr.materialize(a);
            net.minecraftforge.common.DimensionManager.getWorld(slot).setBlockState(p1, stone);
            mgr.markDirty(a);
            mgr.dematerialize(a);

            // 2. Materialize B: evicts+flushes A, loads a blank B. B must not see A's marker.
            mgr.materialize(b);
            boolean bIsolated = net.minecraftforge.common.DimensionManager.getWorld(slot)
                    .getBlockState(p1).getBlock() != net.minecraft.init.Blocks.STONE;
            mgr.dematerialize(b);

            // 3. Materialize A again: evicts+discards clean B, reloads A from the store with its marker.
            mgr.materialize(a);
            boolean aRoundTrip = net.minecraftforge.common.DimensionManager.getWorld(slot)
                    .getBlockState(p1).getBlock() == net.minecraft.init.Blocks.STONE;
            mgr.dematerialize(a);

            // 4. Evict A back to the store (idle), then GC it and confirm its folder is deleted.
            mgr.materialize(b); // evicts A (stored, unchanged -> kept on disk), loads blank B
            mgr.dematerialize(b);
            java.io.File dirA = new java.io.File(
                    server.getEntityWorld().getSaveHandler().getWorldDirectory(),
                    "advRocketry/spacepool/cell_" + a.cellKey());
            boolean storedBeforeGc = dirA.exists();
            java.util.List<String> deleted = mgr.gc();
            boolean gcDeletedDir = !dirA.exists();
            boolean gcReportedA = deleted.contains(a.cellKey());

            dev.stannismod.stellurgy.space.SpaceSlotPool.unload(slot); // release the live slot

            boolean pass = bIsolated && aRoundTrip && storedBeforeGc && gcDeletedDir && gcReportedA;
            ProbeShared.send(sender, "{\"ok\":true,\"bIsolated\":" + bIsolated + ",\"aRoundTrip\":" + aRoundTrip
                    + ",\"storedBeforeGc\":" + storedBeforeGc + ",\"gcDeletedDir\":" + gcDeletedDir
                    + ",\"gcReportedA\":" + gcReportedA + ",\"pass\":" + pass + "}");
            return;
        }
        if (args.length >= 1 && "vs-assemble".equalsIgnoreCase(args[0])) {
            // Assemble a small VS ship in a fresh pool slot (a 3x3x3 stone cube floating in void).
            String cell = args.length >= 2 ? args[1] : "deep";
            int slot = dev.stannismod.stellurgy.Stellurgy.serverState().slots.registerAdditionalSlots(1)[0];
            net.minecraft.world.WorldServer w =
                    dev.stannismod.stellurgy.space.SpaceSlotPool.loadScratch(slot, cell);
            net.minecraft.block.state.IBlockState stone = net.minecraft.init.Blocks.STONE.getDefaultState();
            for (int dx = 0; dx < 3; dx++) {
                for (int dy = 0; dy < 3; dy++) {
                    for (int dz = 0; dz < 3; dz++) {
                        w.setBlockState(new net.minecraft.util.math.BlockPos(dx, 64 + dy, dz), stone);
                    }
                }
            }
            // A stone cube is not a tier-2 craft: it has nothing that could name it, and the
            // assembly refuses it now rather than minting a substrate-only id. So the fixture puts
            // the craft's flight computer in the cube, which is what makes it a ship at all.
            net.minecraft.block.Block afcBlockForCube = net.minecraft.block.Block.REGISTRY.getObject(
                    new net.minecraft.util.ResourceLocation("stellurgy", "advancedFlightComputer"));
            if (afcBlockForCube != null) {
                w.setBlockState(new net.minecraft.util.math.BlockPos(1, 65, 1),
                        afcBlockForCube.getDefaultState());
            }
            // Cut and paste, as above and as the assembler does: the assembly takes the snapshot.
            dev.stannismod.stellurgy.util.StorageChunk cubeBuild =
                    dev.stannismod.stellurgy.util.StorageChunk.cutWorldBB(w,
                            new net.minecraft.util.math.AxisAlignedBB(0, 64, 0, 3, 67, 3));
            if (cubeBuild == null) {
                ProbeShared.send(sender, "{\"error\":\"could not cut the vs-assemble cube\"}");
                return;
            }
            cubeBuild.pasteInWorld(w, 0, 64, 0);
            // The identity is handed back so a caller can ask about THIS ship afterwards rather than
            // about whichever one is nearest a point - the assembly is the one moment it is free.
            java.util.UUID assembled = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .assembleTier2Ship(w, cubeBuild, 0, 64, 0);
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"shipUuid\":"
                    + (assembled == null ? "null" : "\"" + assembled + "\"") + "}");
            return;
        }
        // assemble-box <dim> <x1> <y1> <z1> <x2> <y2> <z2> - ARRANGEMENT: hand the blocks standing in
        // that inclusive box to the production assembly, the way the rocket assembler does (cut, paste
        // back, assemble the pasted snapshot; the craft is anchored on the flight computer inside it).
        // Replies with the craft's name - null when production refused to assemble it - and `built`,
        // the non-air blocks in the box at the moment it was handed over. The spawn itself happens on a
        // later tick of the ship manager; this verb only queues it.
        if (args.length >= 8 && "assemble-box".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer w = probe.vs.vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            int x1 = ProbeShared.parseIntOr(args[2], 0), y1 = ProbeShared.parseIntOr(args[3], 0), z1 = ProbeShared.parseIntOr(args[4], 0);
            int x2 = ProbeShared.parseIntOr(args[5], 0), y2 = ProbeShared.parseIntOr(args[6], 0), z2 = ProbeShared.parseIntOr(args[7], 0);
            int minX = Math.min(x1, x2), minY = Math.min(y1, y2), minZ = Math.min(z1, z2);
            int maxX = Math.max(x1, x2), maxY = Math.max(y1, y2), maxZ = Math.max(z1, z2);
            int built = 0;
            for (net.minecraft.util.math.BlockPos p : net.minecraft.util.math.BlockPos.getAllInBoxMutable(
                    new net.minecraft.util.math.BlockPos(minX, minY, minZ),
                    new net.minecraft.util.math.BlockPos(maxX, maxY, maxZ))) {
                if (!w.isAirBlock(p)) {
                    built++;
                }
            }
            dev.stannismod.stellurgy.util.StorageChunk build = dev.stannismod.stellurgy.util.StorageChunk
                    .cutWorldBB(w, new net.minecraft.util.math.AxisAlignedBB(
                            minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1));
            if (build == null) {
                ProbeShared.send(sender, "{\"error\":\"could not cut the box\"}");
                return;
            }
            build.pasteInWorld(w, minX, minY, minZ);
            java.util.UUID ship = dev.stannismod.stellurgy.integration.vs.VSIntegration.assembleTier2Ship(
                    w, build, minX, minY, minZ);
            ProbeShared.send(sender, "{\"ok\":true,\"ship\":" + (ship == null ? "null" : "\"" + ship + "\"")
                    + ",\"built\":" + built + "}");
            return;
        }
        // yard-afc <dim> <shipUuid> - READ-ONLY. Where that ship's flight computer stands in its
        // shipyard (`x`,`y`,`z`), or `found:false`. For a scenario that adds to or reads around a hull
        // that is already a ship, where its blocks live in the subspace and not where it is drawn.
        if (args.length >= 3 && "yard-afc".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer w = probe.vs.vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID ship;
            try {
                ship = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"not a ship uuid: " + ProbeShared.escapeJson(args[2]) + "\"}");
                return;
            }
            net.minecraft.util.math.BlockPos afc =
                    dev.stannismod.stellurgy.integration.vs.VSIntegration.flightComputerOf(w, ship);
            ProbeShared.send(sender, afc == null ? "{\"ok\":true,\"found\":false}"
                    : "{\"ok\":true,\"found\":true,\"x\":" + afc.getX() + ",\"y\":" + afc.getY()
                    + ",\"z\":" + afc.getZ() + "}");
            return;
        }
        // yard-blocks <dim> <shipUuid> - READ-ONLY. How many non-air blocks physically stand in the
        // chunks of that ship's claim: the hull as the world holds it, as against the registry's own
        // list of positions (`ship-info`'s `blocks`), which a block can be in without having been
        // copied. `known:false` when this world's registry has no such ship.
        if (args.length >= 3 && "yard-blocks".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer w = probe.vs.vsWorld(sender, ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            java.util.UUID ship;
            try {
                ship = java.util.UUID.fromString(args[2]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"not a ship uuid: " + ProbeShared.escapeJson(args[2]) + "\"}");
                return;
            }
            net.minecraft.util.math.AxisAlignedBB yard =
                    dev.stannismod.stellurgy.integration.vs.VSIntegration.shipyardBoundsOf(w, ship);
            if (yard == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"known\":false}");
                return;
            }
            int blocks = 0;
            int chunks = 0;
            for (int cx = (int) yard.minX >> 4; cx < (int) yard.maxX >> 4; cx++) {
                for (int cz = (int) yard.minZ >> 4; cz < (int) yard.maxZ >> 4; cz++) {
                    net.minecraft.world.chunk.Chunk chunk = w.getChunkProvider().provideChunk(cx, cz);
                    chunks++;
                    for (net.minecraft.world.chunk.storage.ExtendedBlockStorage section
                            : chunk.getBlockStorageArray()) {
                        if (section == net.minecraft.world.chunk.Chunk.NULL_BLOCK_STORAGE || section.isEmpty()) {
                            continue;
                        }
                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                for (int x = 0; x < 16; x++) {
                                    if (section.get(x, y, z).getMaterial()
                                            != net.minecraft.block.material.Material.AIR) {
                                        blocks++;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"known\":true,\"yardBlocks\":" + blocks + ",\"chunks\":" + chunks + "}");
            return;
        }
        if (args.length >= 3 && "reload".equalsIgnoreCase(args[0])) {
            // reload <slot> <cell> [<shipUuid>] — synchronous unload (saves VS ship data via VS's
            // per-world save) + reload of the SAME slot, bound to a cell. This is the risky path:
            // setWorld(null) on a world with a VS ship and a live physics thread. Reports rather than
            // crashing where it can.
            java.util.UUID ship = null;
            if (args.length >= 4) {
                try {
                    ship = java.util.UUID.fromString(args[3]);
                } catch (IllegalArgumentException notAUuid) {
                    ProbeShared.send(sender, "{\"error\":\"shipUuid is not a uuid\"}");
                    return;
                }
            }
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            dev.stannismod.stellurgy.space.SpaceSlotPool.unload(dim);
            net.minecraft.world.WorldServer w =
                    dev.stannismod.stellurgy.space.SpaceSlotPool.loadScratch(dim, args[2]);
            // Whether the reloaded world registers the NAMED ship, read SYNCHRONOUSLY here (same
            // server-thread call as the reload, before any tick can auto-unload the world): VS loads
            // its per-world ship registry from the world capability at construction, so a surviving
            // ship is registered immediately. Without a uuid nothing is asked about any ship.
            String shipField = ship == null ? "" : ",\"ship\":\"" + ship + "\",\"shipRegistered\":"
                                                   + (w != null && dev.stannismod.stellurgy.integration.vs.VSIntegration.isShipRegistered(w, ship));
            ProbeShared.send(sender, "{\"ok\":true,\"present\":" + (w != null) + shipField + "}");
            return;
        }
        if (args.length >= 1 && "vs-cap".equalsIgnoreCase(args[0])) {
            // Does Valkyrien Skies' per-world ship manager attach to a dynamically-created pool
            // world? (Layer-1 gate: VS ships can only live in a slot if VS lights up there.)
            String cell = args.length >= 2 ? args[1] : "vscap";
            int slot = dev.stannismod.stellurgy.Stellurgy.serverState().slots.registerAdditionalSlots(1)[0];
            net.minecraft.world.WorldServer w =
                    dev.stannismod.stellurgy.space.SpaceSlotPool.loadScratch(slot, cell);
            boolean support = dev.stannismod.stellurgy.integration.vs.VSIntegration.hasShipSupport(w);
            dev.stannismod.stellurgy.space.SpaceSlotPool.unload(slot);
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"vsShipSupport\":" + support + "}");
            return;
        }
        if (args.length >= 6 && "enter".equalsIgnoreCase(args[0])) {
            // space enter <playerName> <dim> <x> <y> <z> — transfer a REAL connected player into a slot
            // dim through the production PlayerList path (SPacketRespawn), the exact moment the
            // client-side slot-dim registration sync must already have landed.
            net.minecraft.entity.player.EntityPlayerMP target =
                    sender.getServer().getPlayerList().getPlayerByUsername(args[1]);
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"player not found\"}");
                return;
            }
            int dim = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            final double x = Double.parseDouble(args[3]);
            final double y = Double.parseDouble(args[4]);
            final double z = Double.parseDouble(args[5]);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                net.minecraftforge.common.DimensionManager.initDimension(dim);
            }
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                ProbeShared.send(sender, "{\"error\":\"dimension did not init\"}");
                return;
            }
            if (target.dimension == dim) {
                target.setPositionAndUpdate(x, y, z);
            } else {
                sender.getServer().getPlayerList().transferPlayerToDimension(target, dim,
                        (world, entity, yaw) -> entity.setLocationAndAngles(x, y, z, yaw, 0f));
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"player\":\"" + target.getName() + "\"}");
            return;
        }
        if (args.length >= 1 && "pool-register".equalsIgnoreCase(args[0])) {
            int n = args.length >= 2 ? ProbeShared.parseIntOr(args[1], 1) : 1;
            int[] ids = dev.stannismod.stellurgy.Stellurgy.serverState().slots.registerAdditionalSlots(n);
            StringBuilder sb = new StringBuilder("{\"ok\":true,\"dims\":[");
            for (int i = 0; i < ids.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(ids[i]);
            }
            ProbeShared.send(sender, sb.append("]}").toString());
            return;
        }
        if (args.length >= 3 && "load".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer w =
                    args.length >= 5 ? dev.stannismod.stellurgy.space.SpaceSlotPool.load(dim,
                            dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                    Long.parseLong(args[2]), Long.parseLong(args[3]), Long.parseLong(args[4]), 0L, 0L, 0L))
                            : dev.stannismod.stellurgy.space.SpaceSlotPool.loadScratch(dim, args[2]);
            ProbeShared.send(sender, "{\"ok\":true,\"present\":" + (w != null) + ",\"folder\":\""
                    + (w != null ? w.provider.getSaveFolder() : "") + "\",\"lodIdentity\":\""
                    + (w != null ? dev.stannismod.stellurgy.integration.dh.LodWorldIdentity.server(w) : "")
                    + "\",\"cellKey\":\"" + dev.stannismod.stellurgy.space.SpaceSlotPool.cellKeyFor(dim) + "\"}");
            return;
        }
        if (args.length == 2 && "delete-store".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSlotPool.deleteStore(args[1]);
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 2 && "unload".equalsIgnoreCase(args[0])) {
            dev.stannismod.stellurgy.space.SpaceSlotPool.unload(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 5 && "set-block".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer w =
                    net.minecraftforge.common.DimensionManager.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 64), ProbeShared.parseIntOr(args[4], 0));
            w.setBlockState(pos, net.minecraft.init.Blocks.STONE.getDefaultState());
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length == 4 && "ensure-chunk".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(
                    Integer.parseInt(args[1]));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            world.getChunkFromChunkCoords(Integer.parseInt(args[2]), Integer.parseInt(args[3]));
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if (args.length >= 5 && "get-block".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer w =
                    net.minecraftforge.common.DimensionManager.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (w == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.util.math.BlockPos pos = new net.minecraft.util.math.BlockPos(
                    ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 64), ProbeShared.parseIntOr(args[4], 0));
            ProbeShared.send(sender, "{\"ok\":true,\"block\":\""
                    + w.getBlockState(pos).getBlock().getRegistryName() + "\"}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"usage: space pool-register <n>|load <dim> <cell>|unload <dim>"
                + "|set-block <dim> x y z|get-block <dim> x y z\"}");
    }


    void handleRegistry(ICommandSender sender, String[] args) {
        if (args.length == 0 || "summary".equalsIgnoreCase(args[0])) {
            Map<String, Long> counts = new LinkedHashMap<>();
            counts.put("blocks", ProbeShared.count(ForgeRegistries.BLOCKS));
            counts.put("items", ProbeShared.count(ForgeRegistries.ITEMS));
            counts.put("entities", ProbeShared.count(ForgeRegistries.ENTITIES));
            counts.put("biomes", ProbeShared.count(ForgeRegistries.BIOMES));
            counts.put("enchantments", ProbeShared.count(ForgeRegistries.ENCHANTMENTS));
            counts.put("recipes", ProbeShared.count(ForgeRegistries.RECIPES));
            counts.put("fluids", (long) FluidRegistry.getRegisteredFluids().size());
            ProbeShared.send(sender, ProbeShared.jsonMap(counts));
            return;
        }
        if (args.length >= 3 && "has".equalsIgnoreCase(args[0])) {
            // has block|item <registry-id> — whether the live Forge registry holds that name;
            // has tile <class-name> — whether that tile-entity class is registered, and under which key.
            String kind = args[1].toLowerCase(java.util.Locale.ROOT);
            if ("block".equals(kind) || "item".equals(kind)) {
                ResourceLocation id = new ResourceLocation(args[2]);
                boolean registered = "block".equals(kind)
                        ? ForgeRegistries.BLOCKS.containsKey(id) : ForgeRegistries.ITEMS.containsKey(id);
                ProbeShared.send(sender, "{\"ok\":true,\"kind\":\"" + kind + "\",\"id\":\"" + ProbeShared.escapeJson(id.toString())
                        + "\",\"registered\":" + registered + "}");
                return;
            }
            if ("tile".equals(kind)) {
                Class<?> type;
                try {
                    type = Class.forName(args[2]);
                } catch (ClassNotFoundException noSuchClass) {
                    ProbeShared.send(sender, "{\"error\":\"no such class\",\"class\":\"" + ProbeShared.escapeJson(args[2]) + "\"}");
                    return;
                }
                if (!TileEntity.class.isAssignableFrom(type)) {
                    ProbeShared.send(sender, "{\"error\":\"not a tile entity class\",\"class\":\"" + ProbeShared.escapeJson(args[2]) + "\"}");
                    return;
                }
                @SuppressWarnings("unchecked")
                ResourceLocation key = TileEntity.getKey((Class<? extends TileEntity>) type);
                ProbeShared.send(sender, "{\"ok\":true,\"kind\":\"tile\",\"class\":\"" + ProbeShared.escapeJson(args[2])
                        + "\",\"registered\":" + (key != null) + ",\"key\":"
                        + (key == null ? "null" : "\"" + ProbeShared.escapeJson(key.toString()) + "\"") + "}");
                return;
            }
            ProbeShared.send(sender, "{\"error\":\"registry has block|item|tile <id>\"}");
            return;
        }
        if (args.length >= 2 && "sounds".equalsIgnoreCase(args[0])) {
            // sounds <namespace> — the SoundEvent registry paths of one
            // namespace from the LIVE Forge registry after a real mod boot.
            // Guards the full FML wiring (@Mod.EventBusSubscriber →
            // RegistryEvent.Register<SoundEvent> → registry), which a direct
            // handler-invocation test cannot see.
            String namespace = args[1];
            StringBuilder list = new StringBuilder();
            int n = 0;
            for (net.minecraft.util.ResourceLocation key : ForgeRegistries.SOUND_EVENTS.getKeys()) {
                if (key.getResourceDomain().equals(namespace)) {
                    if (n++ > 0) {
                        list.append(',');
                    }
                    list.append('"').append(ProbeShared.escapeJson(key.getResourcePath())).append('"');
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"namespace\":\"" + ProbeShared.escapeJson(namespace)
                    + "\",\"count\":" + n + ",\"sounds\":[" + list + "]}");
            return;
        }
        if (args.length >= 2 && "lookup".equalsIgnoreCase(args[0])) {
            // lookup <domain:path> — whether that exact registry name is live in
            // the block and item registries after a real mod boot, and whether a
            // recipe still resolves to it. Guards frozen save identifiers: the
            // name in an existing world's level.dat snapshot must keep resolving.
            // Reports raw state and asserts nothing — a probe carrying the
            // expected literal would be "corrected" alongside a future rename and
            // muffle the very regression it exists to catch.
            ResourceLocation key = new ResourceLocation(args[1]);
            boolean blockRegistered = ForgeRegistries.BLOCKS.containsKey(key);
            boolean itemRegistered = ForgeRegistries.ITEMS.containsKey(key);
            boolean craftable = false;
            if (itemRegistered) {
                net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(key);
                for (net.minecraft.item.crafting.IRecipe recipe : ForgeRegistries.RECIPES) {
                    net.minecraft.item.ItemStack out = recipe.getRecipeOutput();
                    if (!out.isEmpty() && out.getItem() == item) {
                        craftable = true;
                        break;
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"name\":\"" + ProbeShared.escapeJson(key.toString())
                    + "\",\"blockRegistered\":" + blockRegistered
                    + ",\"itemRegistered\":" + itemRegistered
                    + ",\"craftable\":" + craftable + "}");
            return;
        }
        if (args.length == 3 && "recipes".equalsIgnoreCase(args[0])) {
            // recipes <domain:path> <meta> - how many registered recipes output that metadata
            // variant of one item, and the stack size the first of them outputs. `lookup`'s
            // craftable is item-level, so a tier ladder several recipes deep and a lone tier-0
            // sheet read the same there; this is the meta-aware read a tiered line needs, and
            // the batch size is the read a bulk-priced sheet needs.
            ResourceLocation key = new ResourceLocation(args[1]);
            if (!ForgeRegistries.ITEMS.containsKey(key)) {
                ProbeShared.send(sender, "{\"error\":\"no such item\",\"item\":\""
                        + ProbeShared.escapeJson(key.toString()) + "\"}");
                return;
            }
            int meta = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            if (meta < 0) {
                ProbeShared.send(sender, "{\"error\":\"meta must be a non-negative integer\",\"meta\":\""
                        + ProbeShared.escapeJson(args[2]) + "\"}");
                return;
            }
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(key);
            int recipes = 0;
            int shapedRecipes = 0;
            int shapelessRecipes = 0;
            int outputCount = 0;
            for (net.minecraft.item.crafting.IRecipe recipe : ForgeRegistries.RECIPES) {
                net.minecraft.item.ItemStack out = recipe.getRecipeOutput();
                if (!out.isEmpty() && out.getItem() == item && out.getMetadata() == meta) {
                    if (recipes == 0) {
                        outputCount = out.getCount();
                    }
                    recipes++;
                    if (recipe instanceof net.minecraft.item.crafting.ShapelessRecipes) {
                        shapelessRecipes++;
                    } else if (recipe instanceof net.minecraft.item.crafting.ShapedRecipes) {
                        shapedRecipes++;
                    }
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"name\":\"" + ProbeShared.escapeJson(key.toString())
                    + "\",\"meta\":" + meta + ",\"recipes\":" + recipes
                    + ",\"shapedRecipes\":" + shapedRecipes
                    + ",\"shapelessRecipes\":" + shapelessRecipes
                    + ",\"outputCount\":" + outputCount + "}");
            return;
        }
        if (args.length >= 2 && "ore".equalsIgnoreCase(args[0])) {
            // ore <name> - how many registered stacks the dictionary holds under that name;
            // ore <name> <domain:path> <meta> - whether that exact stack is one of them. A
            // recipe keyed on an ore name matches nothing while the name has no member, so
            // "is this ingredient satisfiable" is a registry question, answered without
            // simulating a craft.
            String name = args[1];
            if (args.length == 2) {
                int members = net.minecraftforge.oredict.OreDictionary.getOres(name, false).size();
                ProbeShared.send(sender, "{\"ok\":true,\"ore\":\"" + ProbeShared.escapeJson(name)
                        + "\",\"members\":" + members + "}");
                return;
            }
            if (args.length == 4) {
                ResourceLocation key = new ResourceLocation(args[2]);
                int meta = ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE);
                if (!ForgeRegistries.ITEMS.containsKey(key) || meta < 0) {
                    ProbeShared.send(sender, "{\"error\":\"ore member needs a registered item and a non-negative meta\"}");
                    return;
                }
                net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(key);
                boolean member = false;
                for (net.minecraft.item.ItemStack stack : net.minecraftforge.oredict.OreDictionary.getOres(name, false)) {
                    if (stack.getItem() == item
                            && (stack.getMetadata() == net.minecraftforge.oredict.OreDictionary.WILDCARD_VALUE
                            || stack.getMetadata() == meta)) {
                        member = true;
                        break;
                    }
                }
                ProbeShared.send(sender, "{\"ok\":true,\"ore\":\"" + ProbeShared.escapeJson(name)
                        + "\",\"item\":\"" + ProbeShared.escapeJson(key.toString())
                        + "\",\"meta\":" + meta + ",\"member\":" + member + "}");
                return;
            }
            ProbeShared.send(sender, "{\"error\":\"registry ore <name> [<domain:path> <meta>]\"}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown registry subcommand - try summary | has block|item|tile <id>"
                + " | sounds <namespace> | lookup <domain:path> | recipes <domain:path> <meta>"
                + " | ore <name> [<domain:path> <meta>]\",\"sub\":\"" + args[0] + "\"}");
    }


    /**
     * The transit report both {@code transit-status} and {@code transit-tick} answer with.
     *
     * <p>ONE builder on purpose. The two verbs differ in whether they advance the jump first
     * and in nothing else, and two copies of a reply this wide would drift in exactly the way
     * a reader cannot see: a field present in one and stale in the other.</p>
     */
    private void sendTransitReport(net.minecraft.command.ICommandSender sender) {
        int crossing = probe.transitStack != null && probe.transitDurableId != null
                && probe.transitStack.cellCrossings.isCarrying(probe.transitDurableId) ? 1 : 0;
        int inTransit = probe.transitTm.inTransitCount();
        int targetDim = -1;
        if (inTransit == 0 && probe.transitMgr.isLoaded(probe.transitTarget)) {
            targetDim = probe.transitMgr.materialize(probe.transitTarget);
            probe.transitMgr.dematerialize(probe.transitTarget);
        }
        // The world pose realizing the target coordinate. An arrival is only complete when the craft
        // sits on it; still in the paste band, its address inverts through the pose mapping into a
        // NEIGHBOURING cell.
        double[] pose = dev.stannismod.stellurgy.space.CellWorldMapper.poseWorldOf(probe.transitTarget);
        net.minecraft.world.WorldServer tw = targetDim < 0 ? null
                : net.minecraftforge.common.DimensionManager.getWorld(targetDim);
        // Where THIS transit's own craft stands, by its durable id, off its registry record — loaded
        // or not, so a test observes the arrival without supplying the loadedness the arrival is
        // supposed to establish for itself. `craftPos` is "" when the target world registers no
        // craft of that name. Nothing here is asked about any other craft.
        double[] craft = null;
        if (tw != null && probe.transitDurableId != null) {
            java.util.UUID craftUuid = dev.stannismod.stellurgy.integration.vs.VSIntegration
                    .registeredShipUuid(tw, probe.transitDurableId);
            craft = dev.stannismod.stellurgy.integration.vs.VSIntegration.registeredShipPosition(tw, craftUuid);
        }
        String craftPos = craft == null ? "" : (long) craft[0] + "," + (long) craft[1] + "," + (long) craft[2];
        // Where the crew of the in-flight ship BELONGS while it is parked, and the world that holds
        // it. `crewDim` is the subsystem's own answer (-1 once the jump is over, or for a transit
        // restored from a snapshot, which has no physical ship anywhere); `hyperDim` is the raw id of
        // the shared parking world. A crew-side test compares the CLIENT's dimension against these
        // rather than hardcoding an id that is minted per boot.
        ProbeShared.send(sender, "{\"ok\":true,\"inTransit\":" + inTransit + ",\"targetDim\":" + targetDim
                // Which mechanism is actually running, emitted in every state so "neither" is a
                // pair of zeros rather than a missing field: `inTransit` is the hyperspace flight,
                // `crossing` is the direct cell-to-cell settle. A test that wants to know WHICH
                // one its speed selected reads these instead of inferring it from timing.
                + ",\"crossing\":" + crossing
                + ",\"poseX\":" + (long) pose[0] + ",\"poseY\":" + (long) pose[1]
                + ",\"poseZ\":" + (long) pose[2]
                // Asked under the SAME name the departure used. This read was hard-coded to the
                // synthetic "t" and answered -1 for every jump the moment departures started
                // naming their ship, which reads as "the crew belongs nowhere" rather than as a
                // probe asking about a transit that does not exist under that key.
                + ",\"crewDim\":" + probe.transitTm.crewDimensionOf(
                probe.transitDurableId == null ? "t" : probe.transitDurableId.toString())
                + ",\"hyperDim\":" + dev.stannismod.stellurgy.Stellurgy.serverState().hyperspace.dimId()
                // How many arrived ships are still retrying their crew re-seat. This tells a
                // never-seated crew apart from a re-seat that RAN OUT of retries: >0 means the
                // loop is still trying (the caller simply stopped ticking), 0 with an unseated
                // crew means it either succeeded or gave up - and the arrival leg gives up
                // without a word, so nothing else distinguishes the two.
                + ",\"reseating\":" + probe.transitTm.reseatingCount()
                + ",\"craftPos\":\"" + craftPos + "\"}");
    }


    static dev.stannismod.stellurgy.space.SpaceSubsystem liveStack() {
        return dev.stannismod.stellurgy.Stellurgy.spaceSubsystem();
    }

}