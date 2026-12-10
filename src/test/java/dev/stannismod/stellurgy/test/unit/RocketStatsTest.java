package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.StatsRocket;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * The laws of api-public / rocket-stats ({@code StatsRocket}) that a fast test can enter: the
 * pilot-seat sentinel and the stats block's save format, read and written through the production
 * writer and reader of a real {@code StatsRocket}.
 *
 * <p>Pins INV-API-06 (a seat is "absent" by its sentinel, and rides the save as three coordinates) and
 * INV-API-09 (a read starts from a clean stat). What it does not see: the callers that hand the
 * stats tag to these methods (the rocket entity, the assembler), which need a world, and the
 * config-scaled readers ({@code getThrust}), which need the mod's configuration.</p>
 */
public class RocketStatsTest {

    /** The compound the save format nests the stats under (rocket-stats MECH-API-09). */
    private static final String STATS_TAG = "rocketStats";

    /** How many engine locations the populated block authors: the three addEngineLocation calls in
     * populated() below. Count in engine locations. Source: that fixture's own authoring. */
    private static final int AUTHORED_ENGINE_LOCATIONS = 3;

    /** The stat tag value the populated block authors under "stale". Count in tag values. Source:
     * the setStatTag call in populated() below. */
    private static final int AUTHORED_STALE_TAG = 7;

    /**
     * INV-API-06: a stats block has a seat exactly when its seat's X is not the sentinel
     * {@code Integer.MIN_VALUE} — so a fresh block has none, and every other X is a seat: the origin
     * column (which a test of "is it zero" would call absent), the negatives, a far coordinate, and the
     * one just above the sentinel.
     */
    @Pins("INV-API-06")
    @RedWitness(verdict = "absent", member = "StatsRocket#hasSeat", at = "return pilotSeatPos.x != INVALID_SEAT;",
            replacedBy = "return pilotSeatPos.x == INVALID_SEAT;",
            fails = "a stats block nobody seated has no seat", on = "2026-10-21")
    @RedWitness(verdict = "every coordinate", member = "StatsRocket#hasSeat",
            at = "return pilotSeatPos.x != INVALID_SEAT;", replacedBy = "return pilotSeatPos.x >= 0;",
            fails = "a seat at x=-1 is a seat", on = "2026-10-21")
    @Test
    public void aSeatIsKnownByItsSentinelNotByItsCoordinates() {
        assertFalse("a stats block nobody seated has no seat", new StatsRocket().hasSeat());
        for (int x : new int[] {0, -1, -30_000_000, 30_000_000, Integer.MIN_VALUE + 1}) {
            StatsRocket stats = new StatsRocket();
            stats.setSeatLocation(x, 64, 3);
            assertTrue("a seat at x=" + x + " is a seat", stats.hasSeat());
        }
    }

    /**
     * INV-API-06, the save half: the pilot seat is written as {@code playerXPos/YPos/ZPos} inside the
     * stats compound — the absent seat as the sentinel itself — and a stats block read from that tag
     * has the seat it was written with.
     */
    @Pins("INV-API-06")
    @RedWitness(verdict = "sentinel written", member = "StatsRocket#writeToNBT",
            at = "stats.setInteger(\"playerXPos\", pilotSeatPos.x);", replacedBy = "",
            fails = "no seat is written as the sentinel itself", on = "2026-10-21")
    @RedWitness(verdict = "seat written", member = "StatsRocket#writeToNBT",
            at = "stats.setInteger(\"playerYPos\", pilotSeatPos.y);", replacedBy = "",
            fails = "the seat is written as playerXPos/YPos/ZPos", on = "2026-10-21")
    @RedWitness(verdict = "read back", member = "StatsRocket#readFromNBT",
            at = "pilotSeatPos.x = stats.getInteger(\"playerXPos\");", replacedBy = "",
            fails = "a seated block reads back at its seat", on = "2026-10-21")
    @Test
    public void theSeatRidesTheStatsTagAsThreeCoordinates() {
        NBTTagCompound emptyTag = new NBTTagCompound();
        new StatsRocket().writeToNBT(emptyTag);
        assertEquals("no seat is written as the sentinel itself",
                Integer.MIN_VALUE, emptyTag.getCompoundTag(STATS_TAG).getInteger("playerXPos"));

        StatsRocket seated = new StatsRocket();
        seated.setSeatLocation(-12, 70, 5);
        NBTTagCompound seatedTag = new NBTTagCompound();
        seated.writeToNBT(seatedTag);
        NBTTagCompound written = seatedTag.getCompoundTag(STATS_TAG);
        assertArrayEquals("the seat is written as playerXPos/YPos/ZPos", new int[] {-12, 70, 5},
                new int[] {written.getInteger("playerXPos"), written.getInteger("playerYPos"),
                        written.getInteger("playerZPos")});

        StatsRocket read = new StatsRocket();
        read.readFromNBT(seatedTag);
        assertArrayEquals("a seated block reads back at its seat (seated, x, y, z)", new int[] {1, -12, 70, 5},
                new int[] {read.hasSeat() ? 1 : 0, read.getSeatX(), read.getSeatY(), read.getSeatZ()});
    }

    /**
     * INV-API-09: reading a tag replaces the whole stat. A stats block that held a seat, a passenger,
     * engines, a mass and a dynamic stat, read from a tag with no stats compound, holds none of them;
     * and read from a tag carrying ONE engine it holds that one, not its three plus it.
     */
    @Pins("INV-API-09")
    @RedWitness(verdict = "seat", member = "StatsRocket#readFromNBT", at = "this.reset();", replacedBy = "",
            fails = "a tag without stats leaves no seat behind", on = "2026-10-21")
    @RedWitness(verdict = "passenger", member = "StatsRocket#reset", at = "passengerSeats.clear();", replacedBy = "",
            fails = "nor a passenger seat", on = "2026-10-21")
    @RedWitness(verdict = "engines", member = "StatsRocket#reset", at = "clearEngineLocations();", replacedBy = "",
            fails = "nor a stale engine", on = "2026-10-21")
    @RedWitness(verdict = "mass", member = "StatsRocket#reset", at = "mass = 0;", replacedBy = "",
            fails = "nor a mass", on = "2026-10-21")
    @RedWitness(verdict = "dynamic stat", member = "StatsRocket#reset", at = "statTags.clear();", replacedBy = "",
            fails = "nor a dynamic stat", on = "2026-10-21")
    @Test
    public void aReadStartsFromACleanStat() {
        StatsRocket stale = populated();
        stale.readFromNBT(new NBTTagCompound());

        StatsRocket oneEngine = new StatsRocket();
        oneEngine.addEngineLocation(2.5F, 0.0F, -1.5F);
        NBTTagCompound tag = new NBTTagCompound();
        oneEngine.writeToNBT(tag);
        StatsRocket reread = populated();
        reread.readFromNBT(tag);

        assertFalse("a tag without stats leaves no seat behind", stale.hasSeat());
        assertEquals("nor a passenger seat", 0, stale.getNumPassengerSeats());
        assertArrayEquals("nor a stale engine: none from an empty tag, the one a one-engine tag carries",
                new int[] {0, 1}, new int[] {stale.getEngineLocations().size(), reread.getEngineLocations().size()});
        assertEquals("nor a mass", 0.0F, stale.getDryMass(), 0.0F);
        assertEquals("nor a dynamic stat", 0, stale.getStatTag("stale"));
    }

    /** A stats block holding something in every field a stale read would show. */
    private static StatsRocket populated() {
        StatsRocket stats = new StatsRocket();
        stats.setSeatLocation(4, 65, -2);
        stats.addPassengerSeat(5, 65, -2);
        stats.addEngineLocation(0.5F, 0.0F, 0.5F);
        stats.addEngineLocation(1.5F, 0.0F, 0.5F);
        stats.addEngineLocation(-0.5F, 0.0F, 0.5F);
        stats.setMass(12_345.0F);
        stats.setStatTag("stale", AUTHORED_STALE_TAG);
        requireArranged("the stale block holds a seat, a passenger, three engines, a mass and a tag",
                stats.hasSeat() && stats.getNumPassengerSeats() == 1 && stats.getEngineLocations().size() == AUTHORED_ENGINE_LOCATIONS
                        && stats.getDryMass() > 0 && Integer.valueOf(AUTHORED_STALE_TAG).equals(stats.getStatTag("stale")));
        return stats;
    }
}
