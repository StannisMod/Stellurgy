package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ShipAssembly;
import dev.stannismod.stellurgy.test.ShipInfo;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.ServerOnly;
import dev.stannismod.stellurgy.test.contract.Wait;

import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertTrue;

/**
 * <b>A player the deck holds meets the WORLD's blocks in the deck's frame.</b> His own client runs his walk
 * on the deck and stops it where a world block first touches him, and keeps him out of it while the craft
 * holding its attitude moves a little under him (C30 ENT-10, its own movement).
 *
 * <p>NEW-GROUP: a held player's collision with the world's blocks. The capture groups
 * ({@link VSCrewCaptureContractTest}, {@link VSDeckCaptureAndDismountTest}) hold who a deck takes and lets go
 * and where a held player is drawn; none stages a world block against a held player, and the non-player
 * bodies' half of the same clause is the server tier's {@code VSLivingBodyOnADeckTest}.</p>
 *
 * <p>Mechanics test: a probe arranges the craft, its roll, the world's blocks and where the player stands;
 * his walk is his own client's, by the forward key. Does not see: how he came aboard, a player the deck does
 * not hold, the server's replay of his steps (measured 2026-10-26: switching that replay off changed nothing
 * a client sees, on this walk and on a 60° deck), or what is drawn.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSHeldPlayerMeetsTheWorldTest extends AbstractSharedVsClientTest {

    @Override
    protected String subsystem() {
        return "vs-held-player-world";
    }

    /**
     * Pins C30 ENT-10, its own movement, for a player: walking along a deck rolled {@link #ROLL_DEG} into a
     * world block that hangs over his lane — its underside slanting down away from him, so his head clears its
     * near corner and his body meets its lowest — he stops there, held by the deck on his own client, his front
     * short of the block. That is where vanilla's step up goes wrong under a turned overhang: without ENT-10 he
     * ends each step a step deeper in the stone and walks on through it. And the craft, holding its roll, hunts
     * a little in attitude under him, so each tick after the stop starts with the stone a hair into his box;
     * without the carry reading that as the tick's own he is no longer stopped by it.
     *
     * <p>Read off his client's own record of each held tick ({@code ship_frame_tick}) and its releases, from a
     * mark taken before the walk; the premises — he walked his lane, and up to the block — off the same
     * record.</p>
     */
    @RedWitness(verdict = "must stop at it, and the deck keep him", member = "DeckFrameTick#runInDeckFrame",
            at = "DeckWorldCollision.cutAtWorldContact(entity, shipId, local[0], local[1], local[2]);",
            replacedBy = "if (Boolean.FALSE) DeckWorldCollision.cutAtWorldContact(entity, shipId, local[0], local[1], local[2]);",
            fails = "a player walking under a world block's overhang must stop at it, and the deck keep him",
            on = "2026-10-26")
    @RedWitness(verdict = "must stop at it, and the deck keep him", member = "DeckWorldCollision#enteredByTheTurn",
            at = "c[k] += middle[i] * stood[i][k];", replacedBy = "c[k] += middle[i] * (i == k ? 1.0 : 0.0);",
            fails = "a player walking under a world block's overhang must stop at it, and the deck keep him",
            on = "2026-10-26")
    @Pins("ENT-10")
    @Regions(of = "ENT-10", value = {"own movement", "carried block"})
    @Test
    public void aPlayerWalkingUnderAWorldBlocksOverhangOnARolledDeckStopsAtIt() throws Exception {
        Walk walk = walkIntoAnOverhang();

        String released = clientEvents().since(walk.clientMark, "deck_released");
        Events.assertInstrumentRan(released, "deck_capture_events",
                "his client did or did not let him go during the walk");
        List<String> letGo = Events.recordsWhereAll(released, "who", botName());
        List<double[]> trail = clientDeckPoints(walk);
        double[] first = trail.get(0);
        double[] at = trail.get(trail.size() - 1);
        String path = "from " + (first[0] - walk.seat.seatX) + ", " + (first[2] - walk.seat.seatZ) + " to "
                + (at[0] - walk.seat.seatX) + ", " + (at[2] - walk.seat.seatZ) + " across and along the deck from the"
                + " seat's corner, the block's lowest corner at " + walk.frontLimit + " along it";
        scenario().requireArranged("he must have walked along his lane, across the deck at " + LANE_DX + " (" + path
                + ")", Math.abs(at[0] - walk.seat.seatX - LANE_DX) <= LANE_DRIFT);
        assertTrue("a player walking under a world block's overhang must stop at it, and the deck keep him: his"
                + " client let him go " + letGo + " (" + path + ")", letGo.isEmpty());

        double front = at[2] - walk.seat.seatZ + PLAYER_HALF_WIDTH;
        scenario().requireArranged("he must have walked up to the overhang (his front at " + front
                + " along the deck, the block's lowest corner at " + walk.frontLimit + ")",
                front >= walk.frontLimit - WALKED_UP);
        assertTrue("a player walking under a world block's overhang must stop short of the block: his front is at "
                + front + " along the deck, the block's lowest corner at " + walk.frontLimit, front <= walk.frontLimit);
    }

    // -- the walk ------------------------------------------------------------------------------------------

    /** The roll the deck is held at: enough to turn a world block well off the deck's grid. */
    private static final double ROLL_DEG = 30.0;

    /**
     * How far the held roll may be from {@link #ROLL_DEG}, as the deck-up vector's world Y: about two degrees at
     * 30°, where a degree moves it 0.009. The hold parks short of the command (measured 2026-10-26: 0.8734 and
     * 0.8738 against 0.8660, about 29.1°), and nothing here needs the exact angle — the overhang is chosen
     * against the deck as it stands — only a deck turned well off the world's grid.
     */
    private static final double ROLL_UP_Y_TOLERANCE = 0.02;

    /**
     * Server ticks the craft is given to roll to {@link #ROLL_DEG}: ten seconds, against an attitude hold that
     * slews at about 2 rad/s, so a third of a radian is covered many times over. The premise after it names the
     * attitude, so a short window fails as an arrangement.
     */
    private static final int ROLL_SLEW_TICKS = 200;

    /** A player's size, vanilla's: {@code EntityPlayer} sets 0.6 wide and 1.8 high. */
    private static final double PLAYER_HALF_WIDTH = 0.3;
    private static final double PLAYER_HEIGHT = 1.8;

    /** Across the deck from the seat's corner, the middle of his lane: the seat's column ends at 1. */
    private static final double LANE_DX = 2.0;

    /**
     * How far across the deck he may end from his lane's middle and still have walked it: the lane's half width
     * — past that the overhang's row no longer spans him.
     */
    private static final double LANE_DRIFT = 0.3;

    /** Where along the deck he starts, from the seat's corner: his back a tenth of a block in from the near edge at −2. */
    private static final double START_DZ = -1.6;

    /**
     * The band the overhang's lowest corner stands in above the deck: under his top by a tenth of a block at
     * least, so he meets it, and high enough that the corner nearest him clears his top — on a 30° deck that
     * corner is 0.866 above the lowest. As wide as that allows, because world cells fall on the deck's frame
     * where the site puts them: measured 2026-10-26, a band of 1.2 to 1.6 over 1.0 of deck held no row.
     */
    private static final double OVERHANG_LOWEST_MIN = 1.1;
    private static final double OVERHANG_LOWEST_MAX = 1.7;

    /** How far its corner nearest him must clear his top: past the roll's own tolerance moving it. */
    private static final double NEAR_CORNER_CLEARS = 0.05;

    /**
     * The band of how far along the deck the overhang begins: a block past his start's front (−1.3), and near
     * enough that he stops on the deck — his front at the lowest corner, half a block farther — short of its far
     * edge at 3.
     */
    private static final double OVERHANG_NEAR_MIN = -0.2;
    private static final double OVERHANG_NEAR_MAX = 2.2;

    /**
     * Client ticks the forward key is held: the farthest he can have to walk — from his start's front to the
     * farthest lowest corner, about 4 blocks — over vanilla's walking speed on the ground (0.1 a tick of
     * acceleration against 0.546 of friction, a steady 0.216), twice.
     */
    private static final int WALK_TICKS = 40;

    /** How close to the block his front must have come for the walk to have reached it: a quarter block. */
    private static final double WALKED_UP = 0.25;

    /** Client ticks a landing on the deck is given after the teleport over it: a deadline on the record. */
    private static final int LANDING_LINK_TICKS = 200;

    /** The deck-gate window's record budget for the landing: a half-block fall takes a handful of ticks. */
    private static final int LANDING_GATE_RECORDS = 40;

    /** What one walk into the overhang leaves to read. */
    private static final class Walk {
        final String shipId;
        final PilotSeat seat;
        /** The overhang's lowest corner, along the deck from the seat's corner: where his front must stop. */
        final double frontLimit;
        /** The client's mark, taken before the forward key went down. */
        final long clientMark;

        Walk(String shipId, PilotSeat seat, double frontLimit, long clientMark) {
            this.shipId = shipId;
            this.seat = seat;
            this.frontLimit = frontLimit;
            this.clientMark = clientMark;
        }
    }

    /**
     * His held deck points on his own client since the walk began, a tick each, oldest first — the client's
     * per-tick record of the player it steers ({@code ship_frame_tick}), whose {@code held*} are his deck point.
     */
    private List<double[]> clientDeckPoints(Walk walk) throws Exception {
        List<double[]> out = new ArrayList<>();
        for (String r : Events.recordsWhereAll(clientEvents().since(walk.clientMark, "ship_frame_tick"),
                "who", botName())) {
            out.add(new double[]{Events.number(r, "heldX"), Events.number(r, "heldY"), Events.number(r, "heldZ")});
        }
        scenario().requireArranged("his client must have held him on a deck through the walk", !out.isEmpty());
        return out;
    }

    /**
     * A with-pilot-deck craft rolled {@link #ROLL_DEG} about its X, a world block hanging over the lane
     * {@link #LANE_DX} across its deck, and the player put on the deck at {@link #START_DZ}, facing along the
     * deck's +Z toward the block, then walked by the forward key for {@link #WALK_TICKS} client ticks and
     * released; returned once the server has handled everything his client sent.
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), 0, ROLL_SLEW_TICKS);",
            why = "a slew converges and nothing announces its end, so the stretch is spent in full and the attitude"
                    + " read once after it, as a premise")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), 0, ROLL_SLEW_TICKS);",
            why = "the roll is a server command to the flight computer; the read after it is the server's ship report")
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(WALK_TICKS);",
            why = "the forward key held across client ticks, the way a player walks: the dose is the walk")
    private Walk walkIntoAnOverhang() throws Exception {
        FixtureSite site = site();
        Events server = serverEvents();
        long spawnMark = server.markInstrumented();
        ShipAssembly built = ShipAssembly.at(site, c -> arrange(c).raw(), c -> act(c).raw(), server,
                "with-pilot-deck", 4, 14, "the craft whose deck he walks, the block over it, and the roll's sweep");
        scenario().requireArranged("the pilot-deck build must route to a ship: " + built, built.madeNoRocket());
        String shipId = awaitShipSpawned(server, spawnMark, "the press must make a ship of the pilot-deck build");
        awaitShipUsable(server, spawnMark, shipId);

        double half = Math.toRadians(ROLL_DEG) / 2.0;
        scenario().requireArranged("the attitude hold must accept the roll", arrange("stellurgytest vs point-by-id 0 "
                + shipId + " " + Math.cos(half) + " " + Math.sin(half) + " 0.0 0.0").bool("commanded"));
        GameTicks.advanceWorld(serverClient(), 0, ROLL_SLEW_TICKS);
        double upY = ShipInfo.of(shipInfoById(shipId)).upY();
        scenario().requireArranged("the deck must be held at " + ROLL_DEG + " degrees of roll (deck-up world Y " + upY
                + ")", Math.abs(upY - Math.cos(Math.toRadians(ROLL_DEG))) <= ROLL_UP_Y_TOLERANCE);

        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, shipId)
                .requireFound("the seat locates the deck in subspace");
        double[] o = toWorld(shipId, seat, 0, 0, 0);
        double[][] basis = new double[3][];
        for (int i = 0; i < 3; i++) {
            double[] w = toWorld(shipId, seat, i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0);
            basis[i] = new double[]{w[0] - o[0], w[1] - o[1], w[2] - o[2]};
        }
        scenario().requireArranged("the deck's +Z must lie over the world's +Z, so a player facing south walks along"
                + " it (its world X and Z components " + basis[2][0] + ", " + basis[2][2] + ")",
                basis[2][2] > 0.0 && Math.abs(basis[2][0]) < 0.05);

        List<int[]> row = overhangRow(o, basis);
        scenario().requireArranged("a world block must hang across his lane, its lowest corner " + OVERHANG_LOWEST_MIN
                + " to " + OVERHANG_LOWEST_MAX + " above the deck, " + OVERHANG_NEAR_MIN + " to " + OVERHANG_NEAR_MAX
                + " along it, and its corner nearest him above his top", !row.isEmpty());
        double frontLimit = Double.POSITIVE_INFINITY;
        for (int[] c : row) {
            arrange("stellurgytest place 0 " + c[0] + " " + c[1] + " " + c[2] + " minecraft:stone").requireOk();
            frontLimit = Math.min(frontLimit, lowestCorner(o, basis, c)[2]);
        }

        double[] start = toWorld(shipId, seat, LANE_DX, 0.5, START_DZ);
        landOnTheDeckUnderGateWatch(clientEvents().mark(), serverEvents().mark(), shipId,
                "the player put over the rolled deck", LANDING_LINK_TICKS, LANDING_GATE_RECORDS,
                start[0], start[1], start[2]);
        closeDeckGateWindow();
        deckCaptureOfThisShip(shipId, "the server must hold him on this craft before he walks");

        // Facing the world's south: through the deck look's re-seed from an external aim, that is the deck's +Z
        // on a craft rolled about its X.
        bot().setLook(0.0F, 0.0F);
        long clientMark = clientEvents().mark();
        bot().holdKey(Keyboard.KEY_W);
        bot().waitWorldTicks(WALK_TICKS);
        bot().releaseKey(Keyboard.KEY_W);
        fenceWhatTheClientSent("the server must have handled every step of the walk before the scenario reads on");
        return new Walk(shipId, seat, frontLimit, clientMark);
    }

    /** Deck point {@code (dx, dy, dz)} from the seat's corner, in the world through this craft. */
    private double[] toWorld(String shipId, PilotSeat seat, double dx, double dy, double dz) throws Exception {
        Reply r = read("stellurgytest vs to-world 0 id " + shipId + " " + (seat.seatX + dx) + " " + (seat.seatY + dy)
                + " " + (seat.seatZ + dz));
        scenario().requireArranged("the deck point must map to the world through this craft: " + r, r.ok());
        return new double[]{r.number("worldX"), r.number("worldY"), r.number("worldZ")};
    }

    /**
     * World cell {@code c}'s corner nearest the deck — {dx, dy, dz} from the seat's corner on the deck's axes,
     * through {@code o} and the deck's orthonormal {@code basis} (so its inverse is its transpose).
     */
    private static double[] lowestCorner(double[] o, double[][] basis, int[] c) {
        double[] best = null;
        for (double[] d : corners(o, basis, c)) {
            if (best == null || d[1] < best[1]) {
                best = d;
            }
        }
        return best;
    }

    /** The eight corners of world cell {@code c} on the deck's axes, from the seat's corner. */
    private static List<double[]> corners(double[] o, double[][] basis, int[] c) {
        List<double[]> out = new ArrayList<>(8);
        for (int i = 0; i < 8; i++) {
            double[] r = {c[0] + (i & 1) - o[0], c[1] + ((i >> 1) & 1) - o[1], c[2] + ((i >> 2) & 1) - o[2]};
            double[] d = new double[3];
            for (int k = 0; k < 3; k++) {
                d[k] = r[0] * basis[k][0] + r[1] * basis[k][1] + r[2] * basis[k][2];
            }
            out.add(d);
        }
        return out;
    }

    /**
     * The overhang for his lane: of the rows of world cells that cross the lane — the cells sharing one world
     * height and depth — the nearest along the deck whose every cell has its lowest corner in
     * [{@link #OVERHANG_LOWEST_MIN}, {@link #OVERHANG_LOWEST_MAX}] above the deck, its nearest corner along the deck
     * in [{@link #OVERHANG_NEAR_MIN}, {@link #OVERHANG_NEAR_MAX}] and that corner above his top; empty when no row
     * does. Taken from the world cells over the lane's stretch of deck, read through the deck's frame now.
     */
    private static List<int[]> overhangRow(double[] o, double[][] basis) {
        double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int i = 0; i < 8; i++) {
            double[] d = {LANE_DX + ((i & 1) == 0 ? -1.5 : 1.5), (i & 2) == 0 ? 0 : 4, (i & 4) == 0 ? 0 : 4};
            for (int k = 0; k < 3; k++) {
                double w = o[k] + d[0] * basis[0][k] + d[1] * basis[1][k] + d[2] * basis[2][k];
                lo[k] = Math.min(lo[k], w);
                hi[k] = Math.max(hi[k], w);
            }
        }
        List<int[]> best = new ArrayList<>();
        double bestNear = Double.POSITIVE_INFINITY;
        for (int y = (int) Math.floor(lo[1]); y <= (int) Math.floor(hi[1]); y++) {
            for (int z = (int) Math.floor(lo[2]); z <= (int) Math.floor(hi[2]); z++) {
                List<int[]> row = new ArrayList<>();
                double near = Double.POSITIVE_INFINITY;
                boolean fits = true;
                for (int x = (int) Math.floor(lo[0]); x <= (int) Math.floor(hi[0]) && fits; x++) {
                    int[] c = {x, y, z};
                    List<double[]> k = corners(o, basis, c);
                    double xLo = Double.POSITIVE_INFINITY, xHi = Double.NEGATIVE_INFINITY;
                    double[] nearest = null;
                    for (double[] d : k) {
                        xLo = Math.min(xLo, d[0]);
                        xHi = Math.max(xHi, d[0]);
                        if (nearest == null || d[2] < nearest[2]) {
                            nearest = d;
                        }
                    }
                    if (xLo >= LANE_DX + PLAYER_HALF_WIDTH || xHi <= LANE_DX - PLAYER_HALF_WIDTH) {
                        continue;
                    }
                    double lowest = lowestCorner(o, basis, c)[1];
                    fits = lowest >= OVERHANG_LOWEST_MIN && lowest <= OVERHANG_LOWEST_MAX
                            && nearest[2] >= OVERHANG_NEAR_MIN && nearest[2] <= OVERHANG_NEAR_MAX
                            && nearest[1] > PLAYER_HEIGHT + NEAR_CORNER_CLEARS;
                    row.add(c);
                    near = Math.min(near, nearest[2]);
                }
                if (fits && !row.isEmpty() && near < bestNear) {
                    best = row;
                    bestNear = near;
                }
            }
        }
        return best;
    }
}
