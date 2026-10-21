package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Array;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * The station object model's laws that need no world (space-stations/object-model INV-STN-01).
 *
 * <p>The manager is a fresh {@link SpaceObjectManager} this class owns, and the stations it places
 * are minimal space objects built here: the subject is the MANAGER's placement and lookup, which
 * read nothing of a station but its id and write nothing to it but its spawn point and orbit. A
 * real station object reads the server's clock when it is built, so it cannot be built here. What
 * this does NOT see: a tile on a station asking which station it stands on, and the packet that
 * announces a new station — both need a running server.</p>
 */
public class StationObjectModelTest {

    /** Station ids placed: rings 1, 2 and 3 of the spiral, whole — {@code (2*3+1)^2 - 1} ids. */
    private static final int LAST_ID = 48;

    /** The planet the placed stations orbit; any id, the spiral does not read it. */
    private static final int ORBIT = 7;

    /**
     * The configuration both sides of the spiral read is reached through the mod class, whose static
     * initialiser touches vanilla's block registry.
     */
    @BeforeClass
    public static void vanillaRegistries() {
        MinecraftBootstrap.ensure();
    }

    /**
     * INV-STN-01: placement and lookup are inverse — the station placed under id {@code n} is the one
     * the lookup answers at the spawn point placement gave it, for every id of three whole rings.
     * The arrival check counts, per ring, stations in its top and bottom rows and in its side columns
     * (the two shapes the spiral's two branches lay out), read from where each spawn point landed.
     */
    @Test
    @Pins("INV-STN-01")
    @RedWitness(member = "SpaceObjectManager#getSpaceStationFromBlockCoords",
            at = "index += 2 * radius + 1;",
            replacedBy = "index += 2 * radius;",
            fails = "INV-STN-01: station",
            on = "2026-10-21")
    public void aStationIsFoundWherePlacementPutIt() {
        int stationSize = StellurgyConfiguration.getCurrentConfig().stationSize;
        SpaceObjectManager manager = new SpaceObjectManager();
        Map<Integer, ISpaceObject> placed = new HashMap<>();
        for (int id = 1; id <= LAST_ID; id++) {
            ISpaceObject station = station();
            manager.registerSpaceObject(station, ORBIT, id);
            placed.put(id, station);
        }

        int[][] rowsAndColumns = new int[4][2];
        for (int id = 1; id <= LAST_ID; id++) {
            ISpaceObject station = placed.get(id);
            HashedBlockPosition spawn = station.getSpawnLocation();
            assertNotNull("INV-STN-01: station " + id + " was given no spawn point", spawn);

            ISpaceObject found = manager.getSpaceStationFromBlockCoords(new BlockPos(spawn.x, spawn.y, spawn.z));
            assertSame("INV-STN-01: station " + id + " placed at (" + spawn.x + ", " + spawn.z
                    + ") is not the one the lookup answers there", station, found);

            int gridX = Math.floorDiv(spawn.x, 2 * stationSize);
            int gridZ = Math.floorDiv(spawn.z, 2 * stationSize);
            int ring = Math.max(Math.abs(gridX), Math.abs(gridZ));
            rowsAndColumns[ring][Math.abs(gridZ) == ring ? 0 : 1]++;
        }
        for (int ring = 1; ring <= 3; ring++) {
            requireArranged("ring " + ring + " must hold stations in its rows AND its columns, held "
                            + rowsAndColumns[ring][0] + " / " + rowsAndColumns[ring][1],
                    rowsAndColumns[ring][0] > 0 && rowsAndColumns[ring][1] > 0);
        }
    }

    /**
     * A space object that keeps what the manager writes to it (id, spawn point, orbit) and answers it
     * back. Anything else the manager may ask of it -- to name it in a log, say -- is answered with the
     * default value of the answer's type, which decides nothing INV-STN-01 judges: where a station is put
     * and found is read only from what the manager itself wrote.
     */
    private static ISpaceObject station() {
        Map<String, Object> state = new HashMap<>();
        state.put("orbit", Integer.MIN_VALUE + 1);
        return (ISpaceObject) Proxy.newProxyInstance(ISpaceObject.class.getClassLoader(),
                new Class<?>[]{ISpaceObject.class}, (self, method, args) -> {
                    switch (method.getName()) {
                        case "equals": return self == args[0];
                        case "hashCode": return System.identityHashCode(self);
                        case "toString": return "station#" + state.get("id");
                        case "setId": state.put("id", args[0]); return null;
                        case "getId": return state.get("id");
                        case "setSpawnLocation":
                            state.put("spawn", new HashedBlockPosition((Integer) args[0], (Integer) args[1], (Integer) args[2]));
                            return null;
                        case "getSpawnLocation": return state.get("spawn");
                        case "hasCustomSpawnLocation": return false;
                        case "setOrbitingBody": state.put("orbit", args[0]); return null;
                        case "getOrbitingPlanetId": return state.get("orbit");
                        default: return defaultOf(method.getReturnType());
                    }
                });
    }

    /** The value a field of {@code type} holds before anything is written to it: zero, false, or null. */
    private static Object defaultOf(Class<?> type) {
        return type.isPrimitive() && type != void.class ? Array.get(Array.newInstance(type, 1), 0) : null;
    }
}
