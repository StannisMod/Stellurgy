package dev.stannismod.stellurgy.satellite;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.api.StellurgyItems;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteOrbit;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.item.ItemPackedStructure;
import dev.stannismod.stellurgy.item.ItemStationChip;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.space.SpaceSubsystem;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.tile.hatch.TileSatelliteHatch;
import dev.stannismod.stellurgy.universe.SystemBody;
import dev.stannismod.stellurgy.universe.UniverseRegistry;
import dev.stannismod.stellurgy.util.StorageChunk;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import org.joml.Vector3dc;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Releases a hatch's satellite through where its craft stands: the orbit whose plane contains the
 * acting tile's place in its body's cell — radius, node and start phase COMPUTED from that place,
 * never typed. Both surfaces a player can act through (the flight computer's release tab and the
 * satellite bay's own button) call this one computation; the rocket's climb keeps its own path.
 *
 * <p>The position rule: a tile aboard a craft releases through the CRAFT's pose — a ship-aboard
 * tile's own coordinates are its subspace address in the shipyard, not where the craft stands — and
 * a tile riding no craft releases through its own position. A tile in a world that is no body's
 * cell (a ship below the line, a surface dimension) is refused with that reason, exactly the shape
 * of the altitude bounds refusal.</p>
 */
public final class SatelliteRelease {

    private SatelliteRelease() {
    }

    /** Where a release from the acting tile happens: the frame it stands in, and the place in it. */
    public static final class Site {
        public final UniverseRegistry reg;
        public final SystemBody body;
        public final DimensionProperties props;
        /** The release position, metres from the body's centre, z along the spin axis. */
        public final Vector3dc positionM;
        /** The clock the position and the body's address were resolved on; the orbit's epoch. */
        public final long tick;

        Site(UniverseRegistry reg, SystemBody body, DimensionProperties props, Vector3dc positionM, long tick) {
            this.reg = reg;
            this.body = body;
            this.props = props;
            this.positionM = positionM;
            this.tick = tick;
        }

        /** The altitude of the release position above the body's surface, metres. */
        public double altitudeM() {
            return positionM.length() - SatellitePlacement.radiusM(body);
        }

        /** The orbit's period at the release position, ticks. */
        public long periodTicks() {
            return SatelliteOrbit.periodTicksOf(positionM.length(),
                    SatelliteOrbit.EARTH_MU_M3_S2 * body.massEarths());
        }
    }

    /**
     * The release site of {@code acting}: its cell's frame body, that body's world, and the acting
     * tile's place in the body-centred frame. Refused, with the reason, when the tile's world is
     * bound to no cell, the cell holds no body with a world of its own, or the universe is not there
     * to ask.
     */
    public static SatellitePlacement.Answer<Site> siteOf(TileEntity acting) {
        World world = acting.getWorld();
        long tick = SpaceSubsystem.spaceClock();
        Optional<GalacticCoord> cell = SatelliteMaterializer.cellOf(world.provider.getDimension());
        if (!cell.isPresent()) {
            return SatellitePlacement.Answer.refused("this place is in no body's cell — a craft below the line"
                    + " has nowhere to release through");
        }
        UniverseRegistry reg = UniverseRegistry.get(world);
        SystemBody body = SpaceSubsystem.frameBodyAt(reg, cell.get());
        if (body == null) {
            return SatellitePlacement.Answer.refused("the cell at " + cell.get().cellKey()
                    + " holds no body to orbit");
        }
        if (body.dimId() == Constants.INVALID_PLANET) {
            return SatellitePlacement.Answer.refused("the body in cell " + cell.get().cellKey()
                    + " has no world of its own to hold satellites");
        }
        DimensionProperties props = DimensionManager.getEffectiveDimId_byID(body.dimId(), acting.getPos());
        if (props == null) {
            return SatellitePlacement.Answer.refused("the body in this cell names world " + body.dimId()
                    + ", which is not loaded");
        }
        // The acting tile's place: the craft's pose when the tile rides one, else its own position.
        double[] craftPose = VSIntegration.getShipWorldPosition(world, acting.getPos());
        GalacticCoord address = body.addressAt(tick);
        double wx = craftPose != null ? craftPose[0] : acting.getPos().getX();
        double wy = craftPose != null ? craftPose[1] : acting.getPos().getY();
        double wz = craftPose != null ? craftPose[2] : acting.getPos().getZ();
        Vector3dc positionM = SatellitePlacement.positionThrough(
                wx - address.localX(), wy - address.localY(), wz - address.localZ());
        return SatellitePlacement.Answer.of(new Site(reg, body, props, positionM, tick));
    }

    /**
     * Release the satellite {@code hatch} holds onto the orbit through the acting tile's place.
     * The inclination is the player's when {@code statedInclinationRad} is present; empty means the
     * purpose's default — the type's preferred inclination when the place admits it, else the
     * flattest plane through the place (the admissible range's low end, the prograde family's edge
     * here). A station chassis unpacks to a placed station instead of an orbit. On any refusal the hatch
     * keeps what it holds and the reason is the answer's.
     *
     * <p>Server side only. The answer's value is a line naming what happened, for the log; the
     * player-facing telling is the caller's.</p>
     */
    public static SatellitePlacement.Answer<String> releaseAt(TileEntity acting, TileSatelliteHatch hatch,
                                                              OptionalDouble statedInclinationRad) {
        ItemStack stack = hatch.getStackInSlot(0);
        SatelliteBase satellite = hatch.getSatellite();
        boolean stationChassis = satellite == null && !stack.isEmpty()
                && stack.getItem() == StellurgyItems.itemSpaceStation;
        if (satellite == null && !stationChassis) {
            if (!stack.isEmpty()) {
                // A chassis whose stored satellite type no longer resolves: not deployable, and
                // saying nothing would read exactly like nobody pressing the button.
                Stellurgy.logger.warn("[RELEASE] the hatch at " + hatch.getPos() + " in dim "
                        + hatch.getWorld().provider.getDimension() + " holds a satellite whose type does not"
                        + " resolve; it stays in the hatch");
                return SatellitePlacement.Answer.refused("the hatch holds a satellite whose type no longer"
                        + " resolves — it stays in the hatch");
            }
            return SatellitePlacement.Answer.refused("the hatch holds no satellite to release");
        }
        SatellitePlacement.Answer<Site> site = siteOf(acting);
        if (!site.isPresent()) {
            return SatellitePlacement.Answer.refused(site.refusal());
        }
        Site where = site.get();
        if (stationChassis) {
            return unpackStation(hatch, stack, where);
        }
        double inclinationRad = inclinationFor(satellite, statedInclinationRad, where);
        SatellitePlacement.Answer<SatelliteOrbit> orbit = SatellitePlacement.orbitThrough(
                where.reg, where.body, where.props, where.positionM, inclinationRad, where.tick);
        if (!orbit.isPresent()) {
            return SatellitePlacement.Answer.refused(orbit.refusal());
        }
        satellite.setOrbit(orbit.get());
        where.props.addSatellite(satellite, where.body.dimId(), acting.getWorld().isRemote);
        hatch.setInventorySlotContents(0, ItemStack.EMPTY);
        SatelliteMaterializer.materializeIfLive(acting.getWorld(), satellite);
        return SatellitePlacement.Answer.of("released a " + satellite.getName() + " at "
                + Math.round(where.altitudeM() / 1000d) + " km inclined "
                + Math.round(Math.toDegrees(inclinationRad)) + "°");
    }

    /**
     * The inclination this release goes at: the player's when stated, else the purpose's — the type's
     * preferred inclination when the place admits it, or the flattest plane through the place. The
     * want is a preference, not a bound: a preferred inclination the place cannot hold is neither
     * clamped onto the nearest admissible nor refused — the release goes at the same flattest plane a
     * type with no positional want gets, the mismatch having been shown beside the admissible range.
     * A stated inclination is the player's own and is passed through unclamped; the orbit refuses it,
     * with the range in the reason, when the place cannot hold it.
     */
    private static double inclinationFor(SatelliteBase satellite, OptionalDouble stated, Site where) {
        if (stated.isPresent()) {
            return stated.getAsDouble();
        }
        double flattestRad = Math.abs(SatellitePlacement.latitudeOf(where.positionM));
        OptionalDouble preferred = satellite.releaseWant().preferredInclinationRad();
        if (preferred.isPresent()) {
            // The admissibility question the panel's range line answers, asked of the same range the
            // panel shows — one construction site for the rule, read by both faces of it.
            double[] admissibleRad = SatellitePlacement.admissibleInclinations(flattestRad);
            if (preferred.getAsDouble() >= admissibleRad[0] && preferred.getAsDouble() <= admissibleRad[1]) {
                return preferred.getAsDouble();
            }
        }
        return flattestRad;
    }

    private static SatellitePlacement.Answer<String> unpackStation(TileSatelliteHatch hatch, ItemStack stack,
                                                                   Site where) {
        StorageChunk storage = ((ItemPackedStructure) stack.getItem()).getStructure(stack);
        ISpaceObject spaceObject = SpaceObjectManager.getSpaceManager()
                .getSpaceStation(ItemStationChip.getUUID(stack));
        if (spaceObject == null) {
            return SatellitePlacement.Answer.refused("the station chassis names no station the manager holds"
                    + " — it stays in the hatch");
        }
        SpaceObjectManager.getSpaceManager().moveStationToBody(spaceObject, where.body.dimId());
        spaceObject.onModuleUnpack(storage);
        hatch.setInventorySlotContents(0, ItemStack.EMPTY);
        return SatellitePlacement.Answer.of("unpacked the station into world " + where.body.dimId());
    }
}
