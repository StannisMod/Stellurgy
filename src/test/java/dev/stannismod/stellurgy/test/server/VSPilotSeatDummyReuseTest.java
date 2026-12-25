package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.SeatMount;
import dev.stannismod.stellurgy.test.ShipBirth;
import dev.stannismod.stellurgy.test.Window;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * One seat — one mount dummy, at EVERY dummy-producing path. The right-click mount recipe reuses
 * the seat's existing bound dummy; the {@code vs seat-mount-at} probe (the harness's stand-in for a
 * right-click on an assembled ship's subspace seat) must obey the same rule, or every test mount
 * leaks an extra dummy whose riderless twin clears the ship's pilot input each server tick and
 * fights the seated pilot's controls.
 *
 * <p>The reuse scenario runs on a bare, unassembled pilot seat block (the rule is about the
 * seat↔dummy binding, not about the ship). The other builds a ship, because its subject is a mount
 * whose ship is gone.</p>
 */
public class VSPilotSeatDummyReuseTest extends AbstractSharedServerTest {

    private static final String DUMMY_ID = "dummyId";

    @Test
    public void theSeatMountProbeReusesTheSeatsSingleDummy() throws Exception {
        int x = 3000, y = FixtureSite.OPEN_AIR_Y, z = 3000;
        String warmup = String.join("\n", client().arrange(
                "stellurgytest chunk warmup 0 " + (x >> 4) + " " + (z >> 4) + " " + (x >> 4) + " " + (z >> 4)));
        assertTrue("chunk warmup failed: " + warmup, Reply.of(warmup).ok());
        String place = String.join("\n", client().arrange("stellurgytest fill 0 "
                + x + " " + y + " " + z + " " + x + " " + y + " " + z
                + " stellurgy:pilotSeat"));
        assertTrue("placing the pilot seat failed: " + place, Reply.of(place).ok());

        // The seat is addressed where this test PLACED it, two statements above — never looked for
        // among the world's loaded seats.
        String mountAt = "stellurgytest vs seat-mount-at 0 " + x + " " + y + " " + z;
        Reply first = Reply.of(mountAt, String.join("\n", client().arrange(mountAt)))
                .requireOk("seat-mount-at must bind a dummy to the pilot seat just placed");
        Reply second = Reply.of(mountAt, String.join("\n", client().arrange(mountAt)))
                .requireOk("seat-mount-at must bind a dummy to that same pilot seat again");

        assertEquals("a second mount on the same seat must REUSE its bound dummy, not spawn a "
                        + "twin (first=" + first + " second=" + second + ")",
                first.integer(DUMMY_ID), second.integer(DUMMY_ID));
        assertTrue("the second response must say the dummy was reused: " + second,
                second.bool("reused"));
    }

    /** Ticks a test allows the server for one link on its own records. */
    private static final int LINK_TICKS = 200;

    private final Events events = new Events(c -> read(c).raw(),
            ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    /**
     * A riderless dummy whose seat no longer stands removes itself — here the seat goes with its ship,
     * which a discard takes away by deleting the ship's chunks, so no block of it is ever broken.
     *
     * <p>The dummy is bound with nobody on it, then the craft is discarded by its own id and the
     * discard is linked on its {@code DESTROYED}; the verdict is the world's own removal of THAT dummy,
     * by its entity id.</p>
     */
    @Test
    @Pins("SHIPCTL-20")
    @RedWitness(member = "EntityDummy#onUpdate",
            at = "(outlivedItsShip() || (getPassengers().isEmpty() && !seatStands()))", replacedBy = "(false)",
            fails = "the riderless dummy of a seat that went with its discarded ship was never removed",
            on = "2026-10-17")
    public void aRiderlessDummyWhoseSeatWentWithItsShipRemovesItself() throws Exception {
        int[] builder = RocketFixture.placeAt(site(), c -> arrange(c).raw(), "with-pilot-seat", 4, 12,
                "the craft whose seat the dummy is bound to stands in this volume");
        long buildMark = events.mark();
        String press = act("stellurgytest rocket assemble 0 " + builder[0] + " " + builder[1] + " "
                + builder[2]).raw();
        ShipBirth birth = ShipBirth.ofPress(events, buildMark, 0, builder, press, LINK_TICKS,
                "the craft whose seat the dummy is bound to");
        String shipId = birth.awaitUsable(c -> read(c).raw(), events, LINK_TICKS);

        int dummy = SeatMount.onShip(c -> arrange(c).raw(), 0, shipId)
                .requireSeatFound("the dummy must be bound to the assembled craft's seat")
                .requireDummyId();

        long discardMark = events.mark();
        Disposal.ship(c -> arrange(c).raw(), events, 0, shipId);
        events.awaitRecordWithFields(discardMark, "entity_removed",
                "the riderless dummy of a seat that went with its discarded ship was never removed — it"
                        + " stays in the world bound to a seat that no longer exists", LINK_TICKS,
                "e", String.valueOf(dummy), "cls", "EntityDummy");
    }

    /**
     * A ridden seat mount survives a terrain chunk's unload/reload with the same entity id, in the
     * world's entity lookup, still carrying the same rider - and without a second bound dummy
     * reloading from the unloaded chunk's saved NBT. Restores SHIPCTL-25.
     */
    @Test
    @Pins("SHIPCTL-25")
    @RedWitness(member = "EntityDummy#stayOnRiddenSeat",
            at = "return riddenDummy || entity.getRidingEntity() instanceof EntityDummy;",
            replacedBy = "return Boolean.FALSE;",
            fails = "a ridden seat mount must stay in the world with its rider across chunk unload",
            on = "2026-12-24")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> span = Window.over(",
            why = "once chunk reload has run inside chunk cycle, a kept mount and rider must stay put "
                    + "over later world ticks; the two reads judge that no deferred unload batch "
                    + "drained afterwards changes either identity")
    public void aRiddenSeatMountStaysWithItsRiderAcrossChunkUnload() throws Exception {
        FixtureSite s = site();
        int dim = s.dim;
        int x = s.x;
        int y = s.y;
        int z = s.z;
        int riderId = -1;
        int mountId = -1;
        try {
            arrange("stellurgytest fill " + dim + " " + x + " " + y + " " + z + " " + x + " " + y + " " + z
                    + " stellurgy:pilotSeat").requireOk();
            Reply occupied = arrange("stellurgytest vs seat-occupy " + dim + " " + x + " " + y + " " + z)
                    .requireOk();
            requireArranged("seat-occupy must spawn the seat's mount and seat its rider on it: " + occupied,
                    occupied.bool("mounted") && occupied.integer("passengers") == 1);
            mountId = occupied.integer("dummyId");
            riderId = occupied.integer("occupantId");

            Reply preSeat = read("stellurgytest vs seat-status " + dim + " " + x + " " + y + " " + z).requireOk();
            requireArranged("before the unload the seat is bound to exactly one dummy carrying its rider: "
                    + preSeat, preSeat.bool("dummyFound") && preSeat.integer("dummyId") == mountId
                    && preSeat.integer("boundCount") == 1 && preSeat.arrayLength("passengers") == 1);
            requireArranged("before the unload the mount and the rider both belong to the world",
                    read("stellurgytest entity info " + dim + " " + mountId).bool("isAlive")
                            && read("stellurgytest entity info " + dim + " " + riderId).bool("isAlive"));

            Reply cycled = arrange("stellurgytest chunk cycle " + dim + " " + (x >> 4) + " " + (z >> 4))
                    .requireOk();
            requireArranged("chunk cycle must really drop and reload the chunk holding the mount: " + cycled,
                    cycled.bool("wasLoaded") && cycled.bool("dropped") && cycled.bool("reloaded"));

            final int mId = mountId;
            final int rId = riderId;
            Window<double[]> span = Window.over(
                    () -> seatChunkState(dim, x, y, z, mId, rId), client(),
                    GameTicks.world(dim), ticks -> GameTicks.advanceWorld(client(), dim, ticks), 20);

            assertTrue("a ridden seat mount must stay in the world with its rider across chunk unload"
                            + " (no deferred eviction over the following ticks): " + span,
                    span.change(snap -> snap[0]) == 0.0d && span.change(snap -> snap[1]) == 0.0d
                            && span.change(snap -> snap[2]) == 0.0d);

            Reply postSeat = read("stellurgytest vs seat-status " + dim + " " + x + " " + y + " " + z).requireOk();
            assertEquals("a ridden seat mount must stay in the world with its rider across chunk unload"
                            + " - the seat's bound dummy must still be the very mount it had",
                    mountId, postSeat.integer("dummyId"));
            assertEquals("a ridden seat mount must stay in the world with its rider across chunk unload"
                            + " - a second bound dummy must not be rebuilt from the chunk's saved NBT",
                    1, postSeat.integer("boundCount"));
            assertEquals("a ridden seat mount must stay in the world with its rider across chunk unload"
                            + " - the mount must still carry exactly one passenger",
                    1, postSeat.arrayLength("passengers"));
            assertTrue("a ridden seat mount must stay in the world with its rider across chunk unload"
                            + " - the passenger listed on the mount must be the rider that boarded",
                    postSeat.holdsElement("passengers", "id", String.valueOf(riderId)));
            assertTrue("a ridden seat mount must stay in the world with its rider across chunk unload"
                            + " - the world's entity lookup must still hold the mount",
                    read("stellurgytest entity info " + dim + " " + mountId).bool("isAlive"));
            assertTrue("a ridden seat mount must stay in the world with its rider across chunk unload"
                            + " - the world's entity lookup must still hold the rider",
                    read("stellurgytest entity info " + dim + " " + riderId).bool("isAlive"));
        } finally {
            if (riderId >= 0) {
                arrange("stellurgytest entity remove " + dim + " " + riderId);
            }
            if (mountId >= 0) {
                arrange("stellurgytest entity remove " + dim + " " + mountId);
            }
            Reply left = read("stellurgytest vs seat-status " + dim + " " + x + " " + y + " " + z);
            if (left.boolOr("dummyFound", false)) {
                arrange("stellurgytest entity remove " + dim + " " + left.integer("dummyId"));
            }
            arrange("stellurgytest fill " + dim + " " + x + " " + y + " " + z + " " + x + " " + y + " " + z
                    + " air");
        }
    }

    /**
     * One read of the seat's state for the window: bound dummy id ({@code -1} when none), number of
     * non-dead dummies bound to the seat in the world, passenger count on the mount, and whether the
     * original mount and rider are still in the world's entity lookup.
     */
    private double[] seatChunkState(int dim, int x, int y, int z, int mountId, int riderId) throws Exception {
        Reply seat = read("stellurgytest vs seat-status " + dim + " " + x + " " + y + " " + z).requireOk();
        return new double[] {
                seat.bool("dummyFound") ? seat.integer("dummyId") : -1L,
                seat.integer("boundCount"),
                seat.arrayLength("passengers"),
                read("stellurgytest entity info " + dim + " " + mountId).bool("isAlive") ? 1.0d : 0.0d,
                read("stellurgytest entity info " + dim + " " + riderId).bool("isAlive") ? 1.0d : 0.0d
        };
    }

    /**
     * A seat mount dummy is ticked by the server's own entity loop even where vanilla's
     * {@code isAreaLoaded} square of 32 blocks around it is NOT loaded - the condition under which
     * space-slot flight runs and under which vanilla otherwise withholds both {@code onUpdate} and
     * the passenger {@code updateRidden} that dismounts a sneaking pilot. Restores SHIPCTL-26.
     */
    @Test
    @Pins("SHIPCTL-26")
    @RedWitness(member = "SpaceEventHandler#onEntityCanUpdate",
            at = "if (event.getEntity() instanceof dev.stannismod.stellurgy.entity.EntityDummy && !event.getEntity().isDead) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "a seat mount dummy must tick on the world's entity loop when its 32-block area is not loaded",
            on = "2026-12-24")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> tickSpan = Window.over(",
            why = "a mount either ticks on the server's entity loop over a fixed stretch of its world's "
                    + "clock or it is skipped by it; the two reads' ticksExisted difference over that "
                    + "span is the observation of ticking itself, with isAreaLoaded checked alongside")
    public void aSeatDummyTicksOnTheServerLoopWhenItsAreaIsNotLoaded() throws Exception {
        int dim = 0;
        int x = -48137;
        int y = FixtureSite.OPEN_AIR_Y;
        int z = 48291;
        int riderId = -1;
        int mountId = -1;
        try {
            arrange("stellurgytest fill " + dim + " " + x + " " + y + " " + z + " " + x + " " + y + " " + z
                    + " stellurgy:pilotSeat").requireOk();
            Reply occupied = arrange("stellurgytest vs seat-occupy " + dim + " " + x + " " + y + " " + z)
                    .requireOk();
            requireArranged("seat-occupy must put a rider on the seat's mount: " + occupied,
                    occupied.bool("mounted") && occupied.integer("passengers") == 1);
            mountId = occupied.integer("dummyId");
            riderId = occupied.integer("occupantId");

            Reply areaBefore = read("stellurgytest vs player-ship-data " + dim + " " + mountId);
            requireArranged("the mount must stand where vanilla's isAreaLoaded(±32) is false, or a "
                            + "pass would prove ordinary ticking instead of tick admission: " + areaBefore,
                    areaBefore.has("updateAreaLoaded") && !areaBefore.bool("updateAreaLoaded")
                            && areaBefore.has("ticksExisted"));

            final int mId = mountId;
            Window<double[]> tickSpan = Window.over(
                    () -> seatTickState(dim, mId), client(),
                    GameTicks.world(dim), ticks -> GameTicks.advanceWorld(client(), dim, ticks), 20);

            assertFalse("a seat mount dummy must tick on the world's entity loop when its 32-block area is not loaded"
                            + " - the area around the mount must still be outside isAreaLoaded at the second read: "
                            + tickSpan, readAreaLoaded(dim, mId));
            assertTrue("a seat mount dummy must tick on the world's entity loop when its 32-block area is not loaded"
                            + " - ticksExisted did not advance across the window: " + tickSpan,
                    tickSpan.change(snap -> snap[0]) > 0.0d);
        } finally {
            if (riderId >= 0) {
                arrange("stellurgytest entity remove " + dim + " " + riderId);
            }
            if (mountId >= 0) {
                arrange("stellurgytest entity remove " + dim + " " + mountId);
            }
            arrange("stellurgytest fill " + dim + " " + x + " " + y + " " + z + " " + x + " " + y + " " + z
                    + " air");
        }
    }

    private boolean readAreaLoaded(int dim, int mountId) throws Exception {
        Reply r = read("stellurgytest vs player-ship-data " + dim + " " + mountId);
        return r.has("updateAreaLoaded") && r.bool("updateAreaLoaded");
    }

    private double[] seatTickState(int dim, int mountId) throws Exception {
        Reply info = read("stellurgytest entity info " + dim + " " + mountId);
        return new double[] {
                info.longInteger("ticksExisted"),
                readAreaLoaded(dim, mountId) ? 1.0d : 0.0d
        };
    }

}
