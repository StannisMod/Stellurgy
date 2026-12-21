package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.environment.PointMassGravity;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The gravity law of a live space cell, read by a body standing in it (C24 BODY-19): the framing
 * body's captured law, felt radially about the cell's centre — where the body sits — in the cell's
 * own blocks, one chart block (250 m) of distance at a time. The pool captures the law at bind
 * time; the provider answers from the capture; the entity mixin's dimension baseline is that
 * answer at the entity's own position.
 *
 * <p>The pins' expected numbers are the REAL body's, read from production — the authored surface
 * gravity and the radius the falloff derives from — because the law under test is the descriptor's
 * answer for the body the registry actually frames, not for a fixture invented beside it. The
 * wiring between is the whole subject: the bind-time capture, the provider's slot branch, the
 * block-to-metres conversion, and the refusal to answer with anything that is not this body's own
 * law — the flat tenth-of-a-gee the open-space default used to answer, and the station's device
 * gravity the dimension-blind station lookup used to hand at the station's own grid coords.</p>
 *
 * <p>NEW-GROUP: no existing server group holds the default galaxy's authored Earth together with a
 * live cell of its own and a player standing in that cell. The heat group occupies the overworld's
 * own cell but stages ships and reads flux, not a standing body's gravity; the satellite orbit
 * group releases rockets planer-side; the transit and crossing groups stage ships, not standing
 * bodies. One boot serves this class: both scenarios occupy the same cell and differ only in
 * where the player stands and whether a station exists to be found.</p>
 */
public class SpaceCellGravityGroupTest extends AbstractSharedServerTest {

    /**
     * A body standing in Earth's own cell reads Earth's law at its own distance from her centre.
     *
     * <p>The position is 30 000 cell blocks up the centre column (7.5 million metres,
     * (R/(R+7.5e6))² ≈ 0.21 of the surface value): far enough above the surface clamp that the
     * falloff is the term under test, and far from every wrong answer the path can give — the
     * surface value (1 g), the flat tenth the open-space default used to answer, and zero.</p>
     */
    @Pins({"MECH-ENV-20", "BODY-19"})
    @RedWitness(member = "WorldProviderSpace#getGravitationalMultiplier",
            at = "return law.perGAt(distanceBlocks * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK);",
            replacedBy = "return law.surfacePerG();",
            fails = "a body 30 000 cell blocks up Earth's own cell reads the law at 7.5 million"
                    + " metres", on = "2026-12-21")
    @Test
    public void aBodyStandingInACellReadsTheFramingBodysLawAtItsOwnDistance() throws Exception {
        double surface = earthSurfacePerG();
        double radiusM = earthRadiusM();
        String[] sectors = earthCellSectors();
        int slotDim = -1;
        try {
            slotDim = occupyEarthCell(sectors);
            placeFake(slotDim, "0.5 30000 0.5");
            double perG = gravityMultiplierAtTheFakePlayer();
            double expected = PointMassGravity.perGAt(surface, radiusM,
                    30000d * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK);
            assertEquals("a body 30 000 cell blocks up Earth's own cell reads the law at 7.5 million"
                    + " metres: expected " + expected + ", got " + perG, expected, perG, 0.01d);
        } finally {
            goHomeAndRelease(sectors, slotDim);
        }
    }

    /**
     * The FIRST station's own grid cell, inside a bound cell, answers the CELL's law — the framing
     * body's captured falloff at the distance stood — and not the station's device gravity, which
     * the dimension-blind station lookup used to hand any world asking at those coords. The
     * station is built by the scenario itself: the blind lookup needed one to exist before it
     * could answer with it, so the phantom is loaded rather than merely positioned at.
     *
     * <p>The position is 30 000 cell blocks up and 1 537 out — block (−1537, ·, −1537), the first
     * station's own grid cell on the spawn spiral at the default station size 1024 — ≈ 0.21 of
     * the surface value: far from the station's device gravity, from the flat tenth the
     * open-space default used to answer, from the surface value, and from zero.</p>
     */
    @Pins({"MECH-ENV-20", "BODY-19"})
    @RedWitness(member = "WorldProviderSpace#getGravitationalMultiplier",
            at = "boolean stationDim = getDimension() == StellurgyConfiguration.getCurrentConfig().spaceDimId;",
            replacedBy = "boolean stationDim = true;",
            fails = "the station's grid cell inside a bound cell answers the framing body's law,"
                    + " not the station's", on = "2026-12-21")
    @Test
    public void theStationsOwnGridCoordsInsideABoundCellAnswerTheCellsLaw() throws Exception {
        double surface = earthSurfacePerG();
        double radiusM = earthRadiusM();
        String[] sectors = earthCellSectors();
        int slotDim = -1;
        int stationId = -1;
        try {
            slotDim = occupyEarthCell(sectors);

            // The station that loads the phantom: the blind lookup needed a station to EXIST
            // before it could hand out that station's device gravity, so the first station this
            // server has ever seen is built here. Its id is arranged, not assumed — the coords
            // below are station 1's own grid cell.
            String created = arrange("stellurgytest station create 0").raw();
            stationId = Reply.of(created).integer("id");
            requireArranged("the phantom position is the FIRST station's grid cell, so the station"
                    + " minted here must be id 1, not " + stationId + ": " + created, stationId == 1);

            placeFake(slotDim, "-1536.5 30000 -1536.5");
            double phantom = gravityMultiplierAtTheFakePlayer();
            double distanceBlocks = Math.sqrt(1537d * 1537d + 30000d * 30000d + 1537d * 1537d);
            double expected = PointMassGravity.perGAt(surface, radiusM,
                    distanceBlocks * AstronomicalBodyHelper.METRES_PER_CHART_BLOCK);
            assertEquals("the station's grid cell inside a bound cell answers the framing body's"
                    + " law, not the station's: expected " + expected + ", got " + phantom,
                    expected, phantom, 0.01d);
        } finally {
            goHomeAndRelease(sectors, slotDim);
            if (stationId >= 0) {
                arrange("stellurgytest station forget " + stationId);
            }
        }
    }

    // ─── the rig ───────────────────────────────────────────────────────

    /** Earth's authored surface gravity, read from production: the stated value the capture reads. */
    private double earthSurfacePerG() throws Exception {
        double surface = planetFloatField(0, "gravity");
        requireArranged("Earth's own bulk must state a gravity for the law to derive from: "
                + surface, surface > 0d);
        return surface;
    }

    /** Earth's radius in metres, read from production: the same number the capture derives from. */
    private double earthRadiusM() throws Exception {
        double radiusM = read("stellurgytest planet orbit-line 0").number("radius")
                * AstronomicalBodyHelper.EARTH_RADIUS_METRES;
        requireArranged("Earth's own bulk must state a radius for the falloff to derive from: "
                + radiusM + " m", radiusM > 0d);
        return radiusM;
    }

    /**
     * Earth's own cell, named by production: the registry's own address for dim 0, as a galactic
     * sector triple the pool can hold.
     */
    private String[] earthCellSectors() throws Exception {
        String cell = read("stellurgytest space cell-info 0 0 0 0").text("dimCell");
        requireArranged("the registry must place Earth in a galactic cell the pool can hold: " + cell,
                cell != null && cell.indexOf('.') < 0 && cell.indexOf('_') >= 0);
        String[] sectors = cell.split("_");
        requireArranged("a galactic cell key is a sector triple: " + cell, sectors.length == 3);
        return sectors;
    }

    /** Hold Earth's cell live: an occupant with no ship — the refcount alone. */
    private int occupyEarthCell(String[] sectors) throws Exception {
        Reply occupied = arrange("stellurgytest space occupy " + sectors[0] + " " + sectors[1]
                + " " + sectors[2]).requireOk("holding Earth's own cell live");
        requireArranged("the cell must materialize, or there is no law to read: " + occupied,
                occupied.bool("worldLoaded"));
        return occupied.integer("slotDim");
    }

    /**
     * Station the fake player in the slot world. Nothing is waited for after it: {@code ensure-fake}
     * initialises the dimension and moves the player into it on the server thread before it
     * replies, and {@code try-fall} posts its event synchronously against that same player — the
     * next command reads the write itself.
     */
    private void placeFake(int slotDim, String where) throws Exception {
        String placed = act("stellurgytest player ensure-fake " + slotDim + " " + where).raw();
        assertTrue("the player must stand in the cell: " + placed, Reply.of(placed).ok());
    }

    /**
     * The provider's own position-aware read at the fake player's position, as {@code try-fall}
     * reports it: the same number the entity mixin's dimension baseline scales by, read through the
     * same provider call, at the position the player actually stands.
     */
    private double gravityMultiplierAtTheFakePlayer() throws Exception {
        String fall = act("stellurgytest player try-fall 20").raw();
        Reply reply = Reply.of(fall);
        assertTrue("try-fall must answer from inside the cell: " + fall,
                reply.ok() && reply.has("gravityMultiplier"));
        requireArranged("the cell world must be one of ours for its gravity to be asked at the"
                + " position: " + fall, reply.bool("isPlanetaryProvider"));
        return reply.number("gravityMultiplier");
    }

    /**
     * The player goes home before the cell does — a released cell must not carry an occupant the
     * pool does not know about — and the cell goes back to the pool.
     */
    private void goHomeAndRelease(String[] sectors, int slotDim) throws Exception {
        act("stellurgytest player ensure-fake 0 8.5 120 8.5");
        if (slotDim >= 0) {
            arrange("stellurgytest space release " + sectors[0] + " " + sectors[1] + " " + sectors[2]);
        }
    }
}
