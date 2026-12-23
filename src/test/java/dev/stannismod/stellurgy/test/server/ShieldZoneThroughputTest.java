package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.affs.config.ModConfig;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.ShieldTile;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * P2: the emitter is the shield's per-zone regeneration organ, with a finite,
 * tier-scaled throughput, and zones drop/regenerate independently. These pin the player-visible
 * contracts on the vendored AFFS network:
 *
 * <ul>
 *   <li><b>Throughput is tier-scaled.</b> A higher-tier emitter recharges its zone faster than a
 *       lower-tier one — the emitter progression hook.</li>
 *   <li><b>Regeneration is throughput-capped.</b> With a bulk source holding far more than one tick's
 *       worth, a single emitter still refills its coil by no more than its throughput per solve — a big
 *       generator/accumulator behind a small emitter cannot over-regenerate.</li>
 *   <li><b>Zones drop independently.</b> A starved emitter collapses (its field powers off and drops
 *       out of the composite surface) while a separately-fed emitter holds — there is no cross-zone
 *       auto-rescue.</li>
 *   <li><b>Responsible area = nearest emitter.</b> A surface point is owned by its nearest active
 *       emitter (the Voronoi partition), exposed through {@code /stellurgytest shield zone}.</li>
 * </ul>
 *
 * <p>The network solve lives in a {@code WorldTickEvent} handler a command cannot advance from inside a
 * server tick; the test drives it deterministically via {@code /stellurgytest shield tick}. Emitter
 * self-drain (passive maintenance) happens in the emitter's own {@code update()}, advanced with
 * {@code /stellurgytest tile force-tick}.</p>
 */
public class ShieldZoneThroughputTest extends AbstractSharedServerTest {

    /** The reserve the accumulator must have built before throughput can be read — the test's own
     *  arrangement bar, in power units. */
    private static final long CHARGED_RESERVE = 150_000L;

    private static final int DIM = 0;
    private static final int Y = FixtureSite.OPEN_AIR_Y;
    private static final int FE_PER_ITERATION = 4000;
    private static final String STORED = "shieldStored";
    private static final String SHIELD_MAX = "shieldMax";
    private static final String THROUGHPUT = "throughput";
    private static final String REQUESTED = "requested";
    private static final String TIER = "tier";

    @Test
    public void throughputIsTierScaled() throws Exception {
        // Two emitters, Tier 0 and Tier 1 (block meta = tier). Throughput is a pure function of tier, so
        // no energy is needed to read it. A higher tier must recharge faster (the progression hook).
        int t0x = 1000, t1x = 1004, z = 800;
        placeMeta("affs:field_generator", t0x, z, 0);
        placeMeta("affs:field_generator", t1x, z, 1);

        ShieldTile tier0 = read(t0x, z);
        ShieldTile tier1 = read(t1x, z);
        assertEquals("Tier 0 emitter did not report tier 0:\n" + tier0.raw(), 0, tier0.tier());
        assertEquals("Tier 1 emitter did not report tier 1:\n" + tier1.raw(), 1, tier1.tier());

        long tp0 = tier0.rechargeThroughput();
        long tp1 = tier1.rechargeThroughput();
        assertTrue("a higher-tier emitter must have strictly greater recharge throughput (tier0=" + tp0
                + " tier1=" + tp1 + "): the tier progression does not scale throughput", tp1 > tp0);
    }

    /**
     * Pins INV-SHD-28 (wiring of INV-SHD-27's law into live tiles): a generator's conversion cap per
     * tick and a cable's transport cap per tick scale with the placed block tier by the SAME law as
     * the emitter's recharge cap - each organ's measured tier-0 base times {@code (1 + step * tier)},
     * with the configured {@code emitterThroughputTierStep} - and a generator's Forge Energy intake
     * accepts one whole tier-rated batch in a single push. All quantities read here are tick-independent:
     * caps are pure reads, intake pushes run atomically on the server thread into isolated generators
     * that started with empty stores, and no cable or network node touches another's position.
     */
    @Pins("INV-SHD-28")
    @RedWitness(verdict = "generator", member = "TileEntityShieldGenerator#getConversionPerTick",
            at = "return ShieldCondition.derate(world, pos, ratedConversionPerTick());",
            replacedBy = "return CONVERSION_PER_TICK;",
            fails = "a shield generator's conversion rate must follow its block tier under the shared tier law", on = "2026-12-22")
    @RedWitness(verdict = "cable", member = "TileEntityShieldCable#getThroughputPerTick",
            at = "return ShieldCondition.derate(world, pos, ratedThroughputPerTick());",
            replacedBy = "return ShieldCondition.derate(world, pos, ModConfig.cableThroughputPerTick);",
            fails = "a shield cable's transport rate must follow its block tier under the shared tier law", on = "2026-12-22")
    @Test
    public void generatorConversionAndCableThroughputScaleByTheEmitterTierLaw() throws Exception {
        FixtureSite site = clearedSite(4, 3, "tier-law generators, cables and emitters");
        final double tierStep = ModConfig.emitterThroughputTierStep;
        requireArranged("tier growth is not observable with emitterThroughputTierStep <= 0 (configured "
                + tierStep + ")", tierStep > 0.0D);

        int y = site.y + 1;
        ShieldTile[] gens = new ShieldTile[4];
        ShieldTile[] cables = new ShieldTile[4];
        ShieldTile[] emitters = new ShieldTile[4];
        for (int tier = 0; tier <= 3; tier++) {
            int z = site.z + 1 + 2 * tier;
            int gx = site.x + 1, cx = site.x + 3, ex = site.x + 5;
            requireArranged("placing tier " + tier + " generator", arrange("stellurgytest place "
                    + site.dim + " " + gx + " " + y + " " + z + " affs:shield_generator " + tier).bool("placed"));
            requireArranged("placing tier " + tier + " cable", arrange("stellurgytest place "
                    + site.dim + " " + cx + " " + y + " " + z + " affs:shield_cable " + tier).bool("placed"));
            requireArranged("placing tier " + tier + " emitter", arrange("stellurgytest place "
                    + site.dim + " " + ex + " " + y + " " + z + " affs:field_generator " + tier).bool("placed"));

            gens[tier] = ShieldTile.at(c -> read(c).raw(), site.dim, gx, y, z)
                    .require(ShieldTile.GENERATOR, "generator position for tier " + tier);
            cables[tier] = ShieldTile.at(c -> read(c).raw(), site.dim, cx, y, z)
                    .require(ShieldTile.CABLE, "cable position for tier " + tier);
            emitters[tier] = ShieldTile.at(c -> read(c).raw(), site.dim, ex, y, z)
                    .require(ShieldTile.EMITTER, "emitter position for tier " + tier);
        }

        long genBase = gens[0].conversionPerTick();
        long cableBase = cables[0].cableThroughput();
        long emitterBase = emitters[0].rechargeThroughput();
        requireArranged("tier-0 bases must be positive (gen=" + genBase + ", cable=" + cableBase
                + ", emitter=" + emitterBase + ")", genBase > 0 && cableBase > 0 && emitterBase > 0);

        for (int tier = 0; tier <= 3; tier++) {
            int expectedConv = (int) Math.max(1L, Math.round(genBase * (1.0D + tierStep * tier)));
            assertEquals("a shield generator's conversion rate must follow its block tier under the shared tier law"
                    + " (tier=" + tier + ", base=" + genBase + ", step=" + tierStep + ")",
                    expectedConv, gens[tier].conversionPerTick());

            requireArranged("tier " + tier + " generator must stand with empty stores before its intake"
                    + " push (fe=" + gens[tier].feStored() + ", shield=" + gens[tier].shieldStored() + ")",
                    gens[tier].feStored() == 0L && gens[tier].shieldStored() == 0L);
            Reply push = arrange("stellurgytest energy inject " + site.dim + " " + (site.x + 1) + " " + y
                    + " " + (site.z + 1 + 2 * tier) + " " + expectedConv);
            requireArranged("tier " + tier + " generator FE buffer capacity must hold one tier-rated intake"
                    + " (max=" + push.integerOr("max", -1) + ", expected=" + expectedConv + ")", push.has("max")
                    && push.integer("max") >= expectedConv);
            assertEquals("a shield generator's FE intake must accept one tier-rated batch in a single push"
                    + " (tier=" + tier + ", requested=" + expectedConv + ", reply=" + push.raw() + ")",
                    expectedConv, push.integer("accepted"));
        }

        for (int tier = 0; tier <= 3; tier++) {
            long expectedCable = Math.max(1L, Math.round(cableBase * (1.0D + tierStep * tier)));
            assertEquals("a shield cable's transport rate must follow its block tier under the shared tier law"
                    + " (tier=" + tier + ", base=" + cableBase + ", step=" + tierStep + ")",
                    expectedCable, cables[tier].cableThroughput());
            assertTrue("a tier-" + tier + " cable must still carry more than one tier-" + tier
                    + " emitter absorbs so plumbing does not invert the limiter order (cable="
                    + cables[tier].cableThroughput() + ", emitter=" + emitters[tier].rechargeThroughput() + ")",
                    cables[tier].cableThroughput() > emitters[tier].rechargeThroughput());
        }

        for (int tier = 0; tier <= 3; tier++) {
            long expectedEmitter = Math.max(1L, Math.round(emitterBase * (1.0D + tierStep * tier)));
            assertEquals("emitter recharge control must follow the same tier law (tier=" + tier
                    + ", base=" + emitterBase + ", step=" + tierStep + ")", expectedEmitter,
                    emitters[tier].rechargeThroughput());
        }
    }

    /** Pins INV-SHD-03 (an emitter never receives more than its recharge throughput in a tick). */
    @Pins({"INV-SHD-03", "FIELD-7"})
    @RedWitness(member = "TileEntityFieldGenerator#getRequested",
            at = "return Math.min(getFreeCapacity(), getRechargeThroughput());", replacedBy = "return Math.min(getFreeCapacity(), getRechargeThroughput() + 1);",
            fails = "the emitter asked the network for more (or less) than its throughput", on = "2026-10-19")
    @Test
    public void regenerationIsThroughputCapped() throws Exception {
        // Generator + accumulator build a bulk reserve, then an emitter attaches to the accumulator (not
        // adjacent to the generator). The reserve holds vastly more than one tick's throughput — yet the
        // emitter still only asks the network for at most its throughput per tick, so the network can
        // never route more than throughput/tick into the coil. That demand cap IS the mechanism
        // that stops a big generator/accumulator behind a small emitter from over-regenerating its zone.
        //
        // We assert the demand cap directly (not a per-tick inflow delta): the shared server ticks its
        // worlds in the background, so a "count exactly one solve" measurement is not deterministic, but
        // the invariant "requested == min(free, throughput)" is tick-independent. With a nearly-empty
        // coil (free >> throughput) the cap binds and requested == throughput regardless of source size.
        int gx = 1010, gz = 800;
        int ax = gx + 1;   // accumulator east of the generator
        int ez = gz - 1;   // emitter on the accumulator's -Z face (not adjacent to the generator)
        place("affs:shield_generator", gx, gz);
        place("affs:shield_accumulator", ax, gz);

        for (int i = 0; i < 80; i++) {
            chargeIteration(gx, gz);
        }
        long reserveBefore = read(ax, gz).shieldStored();
        assertTrue("precondition: accumulator did not build a bulk reserve (stored=" + reserveBefore + ")",
                reserveBefore > CHARGED_RESERVE);

        place("affs:field_generator", ax, ez);
        // Ensure the coil has ample free space (drain a little via self-drain, no refill needed), so the
        // throughput cap — not the coil being nearly full — is what bounds the demand.
        act("stellurgytest tile force-tick " + DIM + " " + ax + " " + Y + " " + ez + " 3").raw();

        ShieldTile emitter = read(ax, ez);
        long throughput = emitter.rechargeThroughput();
        long requested = emitter.requested();
        long stored = emitter.shieldStored();
        long free = emitter.shieldMax() - stored;

        assertTrue("precondition: the reserve must dwarf one tick's throughput to prove the source is not "
                + "the limiter (reserve=" + reserveBefore + " throughput=" + throughput + ")",
                reserveBefore > throughput * 10);
        assertTrue("precondition: the coil must have more free space than one tick's throughput so the "
                + "cap is the binding limiter (free=" + free + " throughput=" + throughput + ")",
                free > throughput);
        assertEquals("the emitter asked the network for more (or less) than its throughput while a bulk "
                + "source stood behind it (requested=" + requested + " throughput=" + throughput
                + "): regeneration is not capped at the emitter throughput, so a big source "
                + "over-regenerates the zone", throughput, requested);
    }

    @Test
    public void starvedZoneCollapsesWhileFedZoneHolds() throws Exception {
        // Two INDEPENDENT single-emitter networks. Charge both to powered, then drain one emitter's coil
        // (passive maintenance, no refill) while the other keeps its charge. The starved one collapses;
        // the other holds — per-emitter drop independence, no cross-zone auto-rescue.
        int aGx = 1020, bGx = 1030, z = 800;
        int aEx = aGx + 1, bEx = bGx + 1;
        place("affs:shield_generator", aGx, z);
        place("affs:field_generator", aEx, z);
        place("affs:shield_generator", bGx, z);
        place("affs:field_generator", bEx, z);

        for (int i = 0; i < 14; i++) {
            chargeIteration(aGx, z);
            chargeIteration(bGx, z);
        }

        assertTrue("precondition: emitter A did not power up:\n" + read(aEx, z),
                read(aEx, z).powered());
        assertTrue("precondition: emitter B did not power up:\n" + read(bEx, z),
                read(bEx, z).powered());

        // Starve B: advance ITS emitter (self-drain only, no solve → no refill) far enough to empty a full
        // coil. A is untouched (no solve drains it), so A holds its charge.
        act("stellurgytest tile force-tick " + DIM + " " + bEx + " " + Y + " " + z + " 90").raw();

        ShieldTile starved = read(bEx, z);
        ShieldTile held = read(aEx, z);
        assertTrue("the starved emitter's zone did not collapse — it is still powered after draining its "
                + "coil with no refill:\n" + starved.raw(), !starved.powered());
        assertTrue("the separately-charged emitter's zone must hold when a different zone collapses — "
                + "there is no cross-zone rescue, but this one lost power too:\n" + held.raw(),
                held.powered());
    }

    @Test
    public void nearestActiveEmitterOwnsTheZone() throws Exception {
        // Two powered emitters; a surface point is owned by its nearest one (the responsible-area rule).
        int aGx = 1041, aEx = 1040, bGx = 1051, bEx = 1050, z = 800;
        place("affs:field_generator", aEx, z);
        place("affs:shield_generator", aGx, z);
        place("affs:field_generator", bEx, z);
        place("affs:shield_generator", bGx, z);

        for (int i = 0; i < 14; i++) {
            chargeIteration(aGx, z);
            chargeIteration(bGx, z);
        }
        assertTrue("precondition: emitter A not powered:\n" + read(aEx, z),
                read(aEx, z).powered());
        assertTrue("precondition: emitter B not powered:\n" + read(bEx, z),
                read(bEx, z).powered());

        // A point two blocks from A (and eight from B) is owned by A; the mirror point by B.
        String nearA = zone(aEx + 2, z);
        String nearB = zone(bEx - 2, z);
        assertTrue("a point nearest emitter A must be owned by A (ownerX=" + aEx + "):\n" + nearA,
                Reply.of(nearA).bool("owned") && String.valueOf(aEx).equals(Reply.of(nearA).text("ownerX")));
        assertTrue("a point nearest emitter B must be owned by B (ownerX=" + bEx + "):\n" + nearB,
                Reply.of(nearB).bool("owned") && String.valueOf(bEx).equals(Reply.of(nearB).text("ownerX")));
    }

    // helpers -----------------------------------------------------------------

    private void chargeIteration(int gx, int gz) throws Exception {
        arrange("stellurgytest energy inject " + DIM + " " + gx + " " + Y + " " + gz + " " + FE_PER_ITERATION);
        act("stellurgytest tile force-tick " + DIM + " " + gx + " " + Y + " " + gz + " 1");
        act("stellurgytest shield tick " + DIM);
    }

    private ShieldTile read(int x, int z) throws Exception {
        return ShieldTile.at(c -> read(c).raw(), DIM, x, Y, z);
    }

    private String zone(int x, int z) throws Exception {
        return read("stellurgytest shield zone " + DIM + " " + x + " " + Y + " " + z).raw();
    }

    private void place(String block, int x, int z) throws Exception {
        String resp = arrange("stellurgytest place " + DIM + " " + x + " " + Y + " " + z + " " + block).raw();
        assertTrue("failed to place " + block + " at " + x + "," + Y + "," + z + ": " + resp,
                Reply.of(resp).bool("placed"));
    }

    private void placeMeta(String block, int x, int z, int meta) throws Exception {
        String resp = arrange("stellurgytest place " + DIM + " " + x + " " + Y + " " + z + " " + block + " " + meta).raw();
        assertTrue("failed to place " + block + " (meta " + meta + ") at " + x + "," + Y + "," + z + ": " + resp,
                Reply.of(resp).bool("placed"));
    }

    private static long readInt(String field, String json) {
        Reply reply = Reply.of(json);
        assertTrue("field `" + field + "` not found in: " + json, reply.has(field));
        return (long) reply.number(field);
    }

    private static String join(List<String> resp) {
        return String.join("\n", resp);
    }
}
