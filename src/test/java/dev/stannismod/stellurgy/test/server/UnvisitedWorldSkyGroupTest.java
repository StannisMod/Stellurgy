package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.universe.GalaxyGenConfig;
import dev.stannismod.stellurgy.universe.SystemBodyKind;
import org.junit.After;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

/**
 * What the sky of a live cell says about a world nobody has visited yet: the procedural bodies a generator
 * places, which have no dimension until a descent mints one.
 *
 * <p>NEW-GROUP: the sky's treatment of UNREALIZED bodies, on a galaxy a procedural generator fills. It does
 * not join {@code SystemBodiesFeedFollowsTheCellTest}, the sky feed's own group, because of what a scenario
 * here leaves behind: it binds a cell to a slot, and a cell stays BOUND at a refcount of zero until a later
 * materialize needs its slot (LRU eviction, {@code SpaceManager#acquireSlot}); releasing it does not unbind
 * it. That group's CON-C14-06 methods count the WHOLE feed's dimensions, so a cell bound by a method that ran
 * before them reads there as a second feed dimension (measured 2026-10-27: with this scenario in that class,
 * {@code aLiveCellWithNoShipInItIsStillToldWhatIsAroundIt} failed on "must not have invented a second feed
 * dimension", {@code feedDims} 2).</p>
 *
 * <p>Why the server tier: the feed is built by the server's producer and read here straight off the packet
 * it would broadcast ({@code space bodies}). What this tier does not see: the client drawing it.</p>
 */
public class UnvisitedWorldSkyGroupTest extends AbstractSharedServerTest {

    /**
     * The star density of the generator a scenario installs: every super-cell offered a star. An
     * arrangement parameter, not an input to any verdict -- the fuller the galaxy, the smaller the box a
     * search needs to find a system holding a landable world.
     */
    private static final double EVERY_SUPER_CELL_A_STAR = 1.0;

    /**
     * How far {@code find-procedural} looks for an unvisited landable world, in super-cells each way. A
     * search bound and nothing else: with a star offered in every super-cell, a box of five on a side holds
     * a hundred and twenty-five systems, and a search that comes back empty is an arrangement failure, never
     * a verdict.
     */
    private static final int UNVISITED_WORLD_SEARCH = 2;

    /** The generator, the seed and the scratch slots are the server's: give back what a scenario took. */
    @After
    public void restoreTheUniverse() throws Exception {
        arrange("stellurgytest space entry-clear");
        arrange("stellurgytest space gen-reset");
    }

    /**
     * A world nobody has landed on yet is highlighted in the sky as a place a ship can land (C14
     * CON-C14-11).
     *
     * <p>This test fails if production breaks the contract that <b>the feed's descent highlight follows
     * the KIND of a body, not whether a world for it already exists</b>. A procedural world gets its
     * dimension only when a descent mints one, so a highlight keyed on the dimension would hide the
     * descent boundary of exactly the worlds a pilot is out looking for.</p>
     *
     * <p>The galaxy is a procedural one at the shipped star spacing and the save's own seed. The subject
     * is the sky of ONE cell this scenario holds live: the galactic cell of a landable body the generator
     * placed and nothing has realized ({@code find-procedural}, which answers its kind and its cell). That
     * cell's feed entry is read straight off the production packet ({@code space bodies}), and every body
     * in it of that kind that has no world ({@code dim} is the invalid id) is judged. The premise that at
     * least one is there is checked before the verdict, so an empty sky is "not arranged", never a
     * pass.</p>
     *
     * <p>What it does not see: the client drawing the highlight ({@code BoundarySky}); a landable kind
     * other than the one the search hands back -- the clause is about the kind's rule, and one kind stands
     * in for it here; and the clause's last sentence, what the jump resolver and the arrival ask.</p>
     */
    @Pins("CON-C14-11")
    @RedWitness(member = "SystemBodiesProducer#buildByDim(Map,Map,BodyLookup,CellFrames,long)",
            at = "boolean descendable = b.kind().canDescend();",
            replacedBy = "boolean descendable = b.isDescendTarget();",
            fails = "a landable world nobody has visited must be highlighted", on = "2026-10-27")
    @Test
    public void aLandableWorldNobodyHasVisitedIsHighlightedInItsSky() throws Exception {
        requireArranged("a procedural generator must be installed", Reply.of(arrange("stellurgytest space"
                + " gen-install " + EVERY_SUPER_CELL_A_STAR + " " + GalaxyGenConfig.DEFAULT_MIN_SPACING).raw()).ok());
        Reply found = Reply.of("stellurgytest space find-procedural",
                read("stellurgytest space find-procedural " + UNVISITED_WORLD_SEARCH).raw());
        requireArranged("the procedural galaxy must hold a landable world with no dimension: " + found,
                found.ok());
        int kind = SystemBodyKind.valueOf(found.text("kind")).ordinal();
        // The galactic cell the body stands in: its own key when it is a planet, and the OUTERMOST level of
        // it when it is a moon, whose cell is a zone inside its planet's. A zone cell cannot be made live by
        // key (a key carries no lattice width); the planet's cell is in the same system, and a sky is the
        // whole system's (CON-C14-14), so the moon is in that cell's sky too.
        String key = found.text("cellKey");
        int zone = key.indexOf(GalacticCoord.ZONE_SEPARATOR);
        String cell = zone < 0 ? key : key.substring(0, zone);

        // The pool check, and the record entry-clear (@After) reads to unload the slot worlds; entry-clear
        // also forgets the ledger row below and gives its claim on the cell back.
        requireArranged("the server's slot pool must hold the one cell this scenario makes live",
                Reply.of(arrange("stellurgytest space entry-setup 1").raw()).ok());
        Reply live = Reply.of("stellurgytest space ledger-settle", arrange("stellurgytest space ledger-settle "
                + java.util.UUID.randomUUID() + " " + cell).raw());
        requireArranged("the unvisited world's cell " + cell + " must be held live: " + live, live.ok());
        int slotDim = live.integer("slotDim");

        Reply sky = Reply.of("stellurgytest space bodies", read("stellurgytest space bodies").raw())
                .element("feed", "slotDim", String.valueOf(slotDim));
        int unvisited = 0;
        int highlighted = 0;
        for (Reply body : sky.elements("bodies")) {
            // The producer always writes kind and dim for every body of a feed entry (the `space bodies`
            // rendering of each RenderBody), so a refusal here is a malformed reply, never a body.
            if (body.integer("kind") == kind && body.integer("dim") == Constants.INVALID_PLANET) {
                unvisited++;
                // The producer always writes descend beside them, for the same reason.
                if (body.bool("descend")) {
                    highlighted++;
                }
            }
        }
        requireArranged("the sky of cell " + cell + " must hold a " + found.text("kind")
                + " with no world yet (" + found + "): " + sky, unvisited > 0);
        assertEquals("a landable world nobody has visited must be highlighted as a place to land: "
                + highlighted + " of the " + unvisited + " unvisited " + found.text("kind")
                + " bodies in the sky of cell " + cell + " are: " + sky, unvisited, highlighted);
    }
}
