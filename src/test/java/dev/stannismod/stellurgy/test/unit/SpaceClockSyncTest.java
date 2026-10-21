package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.space.ShipLedgerData;
import dev.stannismod.stellurgy.space.SpaceClockSync;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * A client's copy of the space clock, as a contract rather than as an implementation.
 *
 * <p>What is pinned here is what a CONSUMER may rely on: that an un-synced copy is distinguishable
 * from one told "tick zero", that a baseline plus elapsed client ticks is the answer, and that a later
 * baseline WINS — including one that moves the answer backwards, because the server's counter is the
 * truth and a client that ran ahead of it is simply wrong. Nothing here pins the field layout or the
 * arithmetic's internal form. That a new connection starts from an un-synced copy is the view's
 * lifetime, not this class's, and the client disconnect e2e pins it.</p>
 *
 * <p>The space-clock contract's fast laws live here (C16): CLOCK-3's client copy, and CLOCK-5's durable
 * store. The rest of C16 reads a running server's state and is pinned in the harness.</p>
 */
public class SpaceClockSyncTest {

    private final SpaceClockSync clock = new SpaceClockSync();

    /** Pins CLOCK-3 (the space clock is readable on both sides, and an unsynced client says so). */
    @Pins("CLOCK-3")
    @RedWitness(verdict = "an unsynced copy says so", member = "SpaceClockSync#hasSync", at = "baseTick != NO_SYNC",
            replacedBy = "Boolean.TRUE", fails = "a client that has never been synced must say so", on = "2026-10-21")
    @Test
    public void aClientNobodyHasToldIsDistinguishableFromOneToldItIsTickZero() {
        assertFalse("a client that has never been synced must say so", clock.hasSync());
        assertEquals("and must answer 0 rather than a stale or random value",
                0L, clock.now());

        clock.accept(0L);

        assertTrue("being told the clock IS zero is a sync, not an absence of one",
                clock.hasSync());
        assertEquals(0L, clock.now());
    }

    /** Pins CLOCK-3 (the space clock is readable on both sides, and an unsynced client says so). */
    @Pins("CLOCK-3")
    @RedWitness(verdict = "the local advance", member = "SpaceClockSync#now", at = "+ (localTicks - baseLocal)",
            replacedBy = "", fails = "seven client ticks after a baseline of 1000 the clock reads 1007", on = "2026-10-21")
    @Test
    public void theAnswerIsTheBaselinePlusTheClientTicksSinceIt() {
        clock.accept(1_000L);
        assertEquals("immediately after a sync the answer is the value synced",
                1_000L, clock.now());

        for (int i = 0; i < 7; i++) {
            clock.onClientTick();
        }

        assertEquals("seven client ticks after a baseline of 1000 the clock reads 1007",
                1_007L, clock.now());
    }

    @Test
    public void ticksBeforeTheFirstSyncDoNotAccumulateIntoTheAnswer() {
        // The control for the test above: a client ticks for a long time before it is ever told the
        // clock. Those ticks belong to no baseline, so the first sync must answer exactly what it
        // was given - if they leaked in, this reads 1500 instead of 1000.
        for (int i = 0; i < 500; i++) {
            clock.onClientTick();
        }

        clock.accept(1_000L);

        assertEquals("the first baseline is the answer, whatever the client did before it",
                1_000L, clock.now());
    }

    /** Pins CLOCK-3 (the space clock is readable on both sides, and an unsynced client says so). */
    @Pins("CLOCK-3")
    @RedWitness(verdict = "a later baseline wins", member = "SpaceClockSync#accept", at = "baseLocal = localTicks;",
            replacedBy = "", fails = "a correction from the server is authoritative, downwards included", on = "2026-10-21")
    @Test
    public void aLaterBaselineWinsEvenWhenItMovesTheAnswerBackwards() {
        clock.accept(1_000L);
        for (int i = 0; i < 100; i++) {
            clock.onClientTick();
        }
        assertEquals("the client has run 100 ticks ahead on its own", 1_100L, clock.now());

        // The server was lagging: 100 client ticks were only 60 server ticks.
        clock.accept(1_060L);

        assertEquals("a correction from the server is authoritative, downwards included",
                1_060L, clock.now());
    }

    /**
     * CLOCK-5, consequence 4 (the clock is durable): the server's counter crosses a save through the
     * ledger store's production writer and reader, under the key the contract names for it,
     * {@code spaceClock}.
     *
     * <p>Two verdicts. FORMAT: what the writer minted holds the counter as a long under
     * {@code spaceClock} -- a writer and reader sharing one wrong key would agree with each other and
     * still lose the clock of every older save. ROUND TRIP: a fresh store reads the same counter back.
     * The value is past the range of an {@code int}, because a counter that runs for years of ticks gets
     * there and a narrowing anywhere on the path would wrap it.</p>
     *
     * <p>What this does not see: that the counter is STAGED into the store on a save and RESTORED from
     * it on server start (both read the running server's state), its advance once per server tick, and
     * that no world's clock moves it -- the harness tests the clause names.</p>
     */
    @Pins("CLOCK-5")
    @RedWitness(verdict = "format", member = "ShipLedgerData#writeToNBT", at = "nbt.setLong(KEY_CLOCK, clock);",
            replacedBy = "", fails = "CLOCK-5 format: the save holds the counter", on = "2026-10-21")
    @RedWitness(verdict = "round trip", member = "ShipLedgerData#readFromNBT", at = "clock = nbt.getLong(KEY_CLOCK);",
            replacedBy = "", fails = "CLOCK-5 round trip: the counter read back", on = "2026-10-21")
    @Test
    public void theSpaceClockCrossesASaveUnderItsOwnKey() {
        long yearsOfTicks = 5_000_000_123L;
        ShipLedgerData written = new ShipLedgerData();
        written.setClock(yearsOfTicks);

        NBTTagCompound saved = written.writeToNBT(new NBTTagCompound());
        ShipLedgerData read = new ShipLedgerData();
        read.readFromNBT(saved);

        long minted = saved.hasKey("spaceClock", 4) ? saved.getLong("spaceClock") : Long.MIN_VALUE;
        assertEquals("CLOCK-5 format: the save holds the counter as a long under spaceClock (" + saved + ")",
                yearsOfTicks, minted);
        assertEquals("CLOCK-5 round trip: the counter read back", yearsOfTicks, read.clock());
    }
}
