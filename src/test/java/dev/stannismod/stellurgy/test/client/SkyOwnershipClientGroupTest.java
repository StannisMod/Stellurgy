package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.StationInfo;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Actual sky dispatch across provider families, plus the properties handed into the planetary draw.
 * NEW-GROUP: provider selection across terrain/cell worlds; the existing cell-sky group owns body rasterization.
 * The camera is a spectator above the build ceiling, looking up: there is no physical floor to simulate.
 * Registry/teleport probes arrange the worlds; rendering and pixels come from the real client.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class SkyOwnershipClientGroupTest extends AbstractSharedClientTest {
    private static final int PLANET = 9501;
    private static final int ASTEROID = 9502;
    private static final int STATION_WORLD = -2;
    private StationInfo station;
    /** One block above the 1.12.2 build ceiling, with every terrain surface below the upward view. */
    private static final int CAMERA_Y_BLOCKS = 257;
    private static final int LINK_TICKS = 200;
    private static final String PLANETARY_STAR_SELECTION = "sunColor = planetaryProvider.getSunColor(mc.player.getPosition());"
            + " primaryStar = properties.getStar(); if (primaryStar != null) { sunSize = properties.getStar().getSize(); }"
            + " else primaryStar = DimensionManager.getInstance().getStar(0); ";
    private static final String SPACE_SKY_GATE = "if (world.provider.getDimension() == StellurgyConfiguration.getCurrentConfig().spaceDimId) { ";

    @Pins("INV-CLR-15")
    @RedWitness(member = "RenderPlanetarySky#render",
            at = PLANETARY_STAR_SELECTION + SPACE_SKY_GATE,
            replacedBy = PLANETARY_STAR_SELECTION + "if (Boolean.TRUE) { ",
            fails = "a normal world must not draw warp streaks", on = "2026-11-04")
    @RedWitness(member = "RenderPlanetarySky#render",
            at = PLANETARY_STAR_SELECTION + SPACE_SKY_GATE + "isWarp = properties.getParentPlanet() == SpaceObjectManager.WARPDIMID;",
            replacedBy = PLANETARY_STAR_SELECTION + SPACE_SKY_GATE
                    + "isWarp = properties.getParentPlanet() == SpaceObjectManager.WARPDIMID || properties.getParentPlanet() == 0;",
            fails = "an ordinary station must not draw warp streaks", on = "2026-11-04")
    @RedWitness(member = "RenderPlanetarySky#render",
            at = PLANETARY_STAR_SELECTION + SPACE_SKY_GATE + "isWarp = properties.getParentPlanet() == SpaceObjectManager.WARPDIMID;",
            replacedBy = PLANETARY_STAR_SELECTION + SPACE_SKY_GATE + "isWarp = false;",
            fails = "a station in warp must draw streaks", on = "2026-11-04")
    @Test public void warpStreaksRequireBothClassicSpaceAndTheWarpParent() throws Exception {
        int oldDistance = bot().setRenderDistance(8).get("previous").getAsInt();
        arrange("gamemode spectator ForgeTestClient"); arrange("op ForgeTestClient");
        Reply created = arrange("stellurgytest station create 0").requireOk("the warp camera's real station");
        station = StationInfo.byId(command -> read(command).raw(), created.integer("id"));
        int warpParent = dev.stannismod.stellurgy.stations.SpaceObjectManager.WARPDIMID;
        try {
            travel(STATION_WORLD);
            warpFrame(STATION_WORLD, 0, false, "an ordinary station must not draw warp streaks");
            warpFrame(STATION_WORLD, warpParent, true, "a station in warp must draw streaks");
            travel(PLANET);
            // A broken dimension gate still resolves the REAL station by X/Z. Keep the camera at
            // its address so that inversion reaches the visual verdict rather than a null lookup.
            long placed = clientEvents().mark();
            arrange("tp ForgeTestClient " + (station.spawnX() + 0.5D) + " " + CAMERA_Y_BLOCKS + " " + (station.spawnZ() + 0.5D) + " 0 -90");
            ClientEvents.awaitPlacedNear(clientEvents(), placed, station.spawnX() + 0.5D, station.spawnZ() + 0.5D,
                    "the non-space control must keep the station's X/Z premise", LINK_TICKS);
            warpFrame(PLANET, 0, false, "a normal world must not draw warp streaks");
            warpFrame(PLANET, warpParent, false, "a normal world must not draw warp streaks");
        } finally { travel(0); bot().setRenderDistance(oldDistance); }
    }
    private void warpFrame(int dimension, int parent, boolean warp, String verdict) throws Exception {
        String arming = dev.stannismod.stellurgy.test.trace.WarpSkyArming.class.getName();
        long mark = clientEvents().mark();
        int handle = Integer.parseInt(bot().invokeStaticInt(arming, "open", dimension, parent).get("returned").getAsString());
        try {
            String drawn = clientEvents().awaitRecordWithFields(mark, "warp_sky_snapshot", "the actual sky must finish this parent snapshot",
                    LINK_TICKS, "handle", String.valueOf(handle));
            assertTrue(verdict + ": " + drawn, warp ? Events.number(drawn, "streaks") > 0 : Events.number(drawn, "streaks") == 0);
            assertEquals("ordinary celestial rotation must be suppressed exactly in warp: " + drawn,
                    warp ? 0D : 1D, Events.number(drawn, "rotations"), 0D);
            System.out.println("FIXTURE warp sky: " + drawn);
        } finally { bot().invokeStaticInt(arming, "close", handle); }
    }

    @Override protected String subsystem() { return "sky-ownership"; }
    @Override protected boolean clientNeedsFramebuffer() { return true; }

    @Override protected void seedGameDirectory(GameDirSeed seed) {
        seed.config("Station Configuration", "I:spaceStationId", STATION_WORLD, getClass());
        seed.planetDefs("<galaxy><galaxyGen procedural=\"false\"/><star name=\"Sol\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\" numPlanets=\"0\" numGasGiants=\"0\">"
                + body("SkyPlanet", PLANET, 0) + body("SkyAsteroids", ASTEROID, 2) + "</star></galaxy>", getClass());
    }

    private static String body(String name, int dimension, int generatorType) {
        return "<planet name=\"" + name + "\" DIMID=\"" + dimension + "\"><mass>1</mass><radius>1</radius>"
                + "<isKnown>true</isKnown><gravitationalMultiplier>100</gravitationalMultiplier>"
                + "<orbitalDistance>" + dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU
                + "</orbitalDistance><atmosphereDensity>100</atmosphereDensity><genType>" + generatorType + "</genType></planet>";
    }

    @Pins({"CON-C14-02", "CON-C14-03"})
    @RedWitness(verdict = "provider ownership", member = "WorldProviderSpaceSlot#getSkyRenderer",
            at = "return boundarySky;", replacedBy = "return super.getSkyRenderer();",
            fails = "the cell sky must belong exactly to slot worlds", on = "2026-11-04")
    @RedWitness(verdict = "provider ownership", member = "PlanetEventHandler#worldLoadEvent",
            at = "event.getWorld().provider.setSkyRenderer(new RenderPlanetarySky());",
            replacedBy = "event.getWorld().provider.setSkyRenderer(new dev.stannismod.stellurgy.space.WorldProviderSpaceSlot().getSkyRenderer());",
            fails = "the cell sky must belong exactly to slot worlds", on = "2026-11-04")
    @RedWitness(verdict = "provider ownership", member = "WorldProviderPlanet#getSkyRenderer",
            at = "return super.getSkyRenderer();",
            replacedBy = "return new dev.stannismod.stellurgy.client.render.planet.BoundarySky();",
            fails = "the cell sky must belong exactly to slot worlds", on = "2026-11-04")
    @RedWitness(verdict = "cell sky is painted", member = "BoundarySky#drawBackdrop",
            at = "GL11.glCallList(this.glStarList);", replacedBy = ";",
            fails = "an empty slot must paint a sky rather than the uniform frame clear", on = "2026-11-04")
    @Test public void onlySlotWorldsInvokeAndPaintTheCellSky() throws Exception {
        int oldDistance = bot().setRenderDistance(8).get("previous").getAsInt();
        boolean oldHud = bot().setHudHidden(true).get("previous").getAsBoolean();
        boolean occupied = false;
        // EmptyGenerator attributes an authored anchor through half its default territory. This cell
        // is a whole territory beyond Sol, and the authored catalogue has no other star.
        long emptySectorX = (long) dev.stannismod.stellurgy.universe.GalaxyGenConfig.DEFAULT_MIN_SPACING + 1L;
        try {
            arrange("gamemode spectator ForgeTestClient");
            arrange("op ForgeTestClient");
            Reply created = arrange("stellurgytest station create 0").requireOk("a real classic-space station");
            station = StationInfo.byId(command -> read(command).raw(), created.integer("id"));
            int[] terrain = {PLANET, ASTEROID, -1, 1, 0, STATION_WORLD};
            for (int dimension : terrain) {
                assertOwner(dimension, false);
            }
            dev.stannismod.stellurgy.test.CellInfo emptySource = dev.stannismod.stellurgy.test.CellInfo.atSector(
                    command -> read(command).raw(), emptySectorX, 0, 0);
            requireArranged("the source cell must contain no authored or procedural bodies: " + emptySource.raw(),
                    emptySource.systemBodyCount == 0 && emptySource.bodiesAtCount == 0);
            Reply clouds = read("stellurgytest space nebulae " + emptySectorX + " 0 0");
            requireArranged("the source cell must carry no clouds that could mask a missing starfield: " + clouds,
                    clouds.integer("drawn") == 0);
            Reply cell = arrange("stellurgytest space occupy " + emptySectorX + " 0 0").requireOk("one materialized cell");
            occupied = true;
            requireArranged("the occupied cell must have a real world: " + cell, cell.bool("worldLoaded"));
            int slot = cell.integer("slotDim");
            long mark = clientEvents().mark();
            assertOwner(slot, true);
            String empty = clientEvents().awaitRecordWithFields(mark, "sky_frame_drawn", "the slot renderer must complete a frame",
                    LINK_TICKS, "dim", String.valueOf(slot));
            requireArranged("this cell must have no billboards that could mask a missing backdrop: " + empty,
                    "0".equals(Events.text(empty, "bodies")) && "0".equals(Events.text(empty, "nebulae")));
            clientEvents().awaitMatching(mark, "client_sky_pass", reply -> Events.recordsWhere(reply, "dim", String.valueOf(slot))
                            .stream().anyMatch(frame -> Events.number(frame, "pitch") == -90D && Events.number(frame, "previousPitch") == -90D),
                    "the slot camera's two upward angles", "the camera must finish its upward view before the sky capture", LINK_TICKS);
            bot().setHudHidden(true);
            JsonObject shot = bot().screenshot("slot-owner-starfield");
            requireArranged("capture must read the framebuffer: " + shot,
                    shot.get("exists").getAsBoolean() && shot.get("framebuffer").getAsBoolean());
            java.nio.file.Path kept = com.github.stannismod.forge.testing.TestArtefacts.keepCopy("sky-ownership", "slot.png",
                    java.nio.file.Paths.get(shot.get("path").getAsString()));
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(kept.toFile());
            int first = image.getRGB(0, 0);
            boolean varied = false;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    varied |= image.getRGB(x, y) != first;
                }
            }
            assertTrue("an empty slot must paint a sky rather than the uniform frame clear: " + kept, varied);
            for (int dimension : terrain) {
                assertOwner(dimension, false);
            }
            System.out.println("FIXTURE sky ownership: terrain families before/after active slot=" + slot + "; capture=" + kept);
        } finally {
            travel(0);
            if (occupied) arrange("stellurgytest space release " + emptySectorX + " 0 0").requireOk("release the test's cell hold");
            bot().setHudHidden(oldHud);
            bot().setRenderDistance(oldDistance);
        }
    }

    @Pins("INV-CLR-14")
    @RedWitness(member = "RenderPlanetarySky#render",
            at = "properties = DimensionManager.getInstance().getOverworldProperties();",
            replacedBy = "properties = DimensionManager.getInstance().getDefaultSpaceProperties();",
            fails = "an unmapped world's sky must consume Earth's properties", on = "2026-11-04")
    @Test public void anUnmappedWorldUsesTheConnectionEarthProperties() throws Exception {
        int previous = bot().setRenderDistance(8).get("previous").getAsInt();
        try {
            arrange("gamemode spectator ForgeTestClient");
            Events client = clientEvents();
            long known = client.mark();
            travel(PLANET);
            String own = client.awaitRecordWithFields(known, "client_sky_properties", "the known planet's sky must run",
                    LINK_TICKS, "dim", String.valueOf(PLANET));
            requireArranged("the control must use its actual planet: " + own,
                    String.valueOf(PLANET).equals(Events.text(own, "propertiesDim")));
            long unknown = client.mark();
            travel(-1);
            String selected = client.awaitRecordWithFields(unknown, "client_sky_properties",
                    "an unmapped world's sky must consume Earth's properties", LINK_TICKS, "dim", "-1");
            assertEquals("an unmapped world's sky must consume Earth's properties: " + selected,
                    "0", Events.text(selected, "propertiesDim"));
            System.out.println("FIXTURE sky properties: known=" + own + "; unmapped=" + selected);
        } finally {
            travel(0);
            bot().setRenderDistance(previous);
        }
    }

    private void assertOwner(int dimension, boolean cell) throws Exception {
        long mark = clientEvents().mark();
        travel(dimension);
        String frame = clientEvents().awaitRecordWithFields(mark, "client_sky_pass", "the sky pass must run in this world",
                LINK_TICKS, "dim", String.valueOf(dimension));
        assertEquals("the cell sky must belong exactly to slot worlds: " + frame,
                cell, "BoundarySky".equals(Events.text(frame, "owner")));
    }

    private void travel(int dimension) throws Exception {
        if (bot().reportState().get("dimension").getAsInt() != dimension) {
            long mark = clientEvents().mark();
            if (dimension == STATION_WORLD) {
                bot().sendChat("/stellurgy goto station " + station.id);
            } else {
                arrange("stellurgytest tp " + dimension).requireOk("transfer the sky camera");
            }
            ClientEvents.awaitDim(clientEvents(), mark, dimension, "the camera must enter the selected world", LINK_TICKS);
        }
        long placed = clientEvents().mark();
        double x = plot().originX + 0.5D, z = plot().originZ + 0.5D;
        if (dimension == STATION_WORLD) {
            x = station.spawnX() + 0.5D;
            z = station.spawnZ() + 0.5D;
        }
        arrange("tp ForgeTestClient " + x + " " + CAMERA_Y_BLOCKS + " " + z + " 0 -90");
        ClientEvents.awaitPlacedNear(clientEvents(), placed, x, z, "the upward camera must reach its site", LINK_TICKS);
        JsonObject state = bot().reportState();
        requireArranged("the sky capture must have no screen overlay: " + state, "".equals(state.get("screen").getAsString()));
    }
}
