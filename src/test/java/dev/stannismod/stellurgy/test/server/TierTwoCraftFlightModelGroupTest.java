package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.environment.PointMassGravity;
import dev.stannismod.stellurgy.integration.vs.PhysicsUnits;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.Wait;
import dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The flight model of a tier-2 craft, in a running game: what it WEIGHS, the field it FALLS in, and the
 * authority its own actuators give it.
 *
 * <p>NEW-GROUP: the flight model of a tier-2 craft — the mass the engine keeps for it, the gravity of
 * the world it is in, and the forces its hull can deliver against both. No existing group holds this
 * cluster: {@code WeightSystemTest} is the block table and the tier-1 rocket, and the crossing and
 * entry groups take a craft's flight as given.</p>
 *
 * <p>Three families of scenario, one world. Each states what it needs of that world rather than
 * inheriting it from the scenario before: the actuator family stands the overworld in vacuum
 * ({@link #standInVacuum}), and {@link #restoreTheAir} puts the air back, because the falling family
 * measures falls in the overworld as it boots.</p>
 *
 * <h2>1. Authority — a craft moves only by what its own hull can push and turn with, and exactly as
 * its readout says it can</h2>
 *
 * <p>The flight computer hands the flight law's wanted accelerations to the control scheme, which
 * delivers each axis through the hull's own actuators up to that axis's authority; the readout is
 * those authorities over the hull's mass. So the readout is a PREDICTION about the craft, and these
 * scenarios compare it with the craft: an acceleration measured on the physics clock
 * ({@code PhysicsStepWindow}, fed from the controller itself) against the figure the readout gives,
 * and the absence of motion where the readout gives nothing.</p>
 *
 * <h2>Why the server tier</h2>
 *
 * <p>Every fact here belongs to the server: the craft's velocity is the physics solver's, the
 * readout is the server's flight computer's, the assembler's decision is the server's. The server
 * holds these craft loaded and steps them without a player, so no client is needed to see any of it.
 * What this tier cannot see: a pilot's key reaching the controller (these commands enter on the
 * computer's own probe channel, which outranks the pilot's), and what the pilot is SHOWN.</p>
 *
 * <h2>Why vacuum</h2>
 *
 * <p>The readout does not model air. A craft in the overworld's one atmosphere loses a share of its
 * velocity to drag every step, so a measured acceleration there is the readout's figure minus a drag
 * term that grows with speed, and a comparison would be a comparison with a drag model this test
 * would have to carry. Each scenario therefore stands the overworld in vacuum first — gravity stays,
 * because a hull that hovers while it is driven is the ordinary case and hover is part of what the
 * scheme allocates.</p>
 *
 * <h2>2. Mass — the craft weighs what its blocks weigh, and is weighed again on a cadence</h2>
 *
 * <p>A ship's mass is kept two ways: incrementally, a delta per block that arrives or leaves, and by an
 * authoritative full walk over the hull at the moments the incremental path cannot be trusted (an
 * assembly, a paste, a load). The scenarios read production's own verdicts as records —
 * {@code ship_mass_compared} where the two totals are compared, {@code ship_mass_measured} for every
 * measurement with the path that ran it — keyed by the craft's physics identity.</p>
 *
 * <h2>3. Gravity — the field is the world's: a body's own multiplier, zero in a space cell, and Flight
 * Assist the switch that decides whether an unpiloted craft holds against it</h2>
 *
 * <p>Every "it did not move" here has a control that shows the craft was being simulated, because a
 * craft nobody simulates is exactly as still as one that is held, and as one that is weightless.</p>
 *
 * <p>What this group does NOT see, on this tier: a pilot's key reaching the controller (the commands
 * here enter on the computer's own probe channel), and what any player is SHOWN.</p>
 */
public class TierTwoCraftFlightModelGroupTest extends AbstractSharedServerTest {

    /**
     * INV-SFM-20: a full mass read returns its frame and loads nothing. The crew pass is a pure
     * lookup over bodies already in the loaded list — carried-ness is a stored fact, not a
     * per-read deduction from the world — so a saved entity chunk at the hull's border stays on
     * disk through the read. This system law reads real chunks and entities and cannot run in a
     * pure tier. The control keeps the chunk loaded. The stimulus uses a normal chunk
     * save/unload, not an injected entity-list mutation. It calls the mass source directly, so
     * the trigger's catch cannot hide an exception; it does not exercise client presentation or
     * the trigger's physics write.
     */
    @Pins("INV-SFM-20")
    @RedWitness(member = "ShipHullMass#isCarried",
            at = "DeckFrameTick.holds(body)",
            replacedBy = "body.isInLava() || DeckFrameTick.holds(body)",
            fails = "INV-SFM-20: the reintroduced lava query aborts the read", on = "2026-12-17")
    @Test
    public void aCrewMassReadLeavesASavedEntityChunkOnDisk() throws Exception {
        FixtureSite site = site();
        AssembledCraft craft = assemble(site, "with-pilot-deck", "a hull whose full mass can be read");
        int cx = (site.x >> 4) + 1;
        int cz = site.z >> 4;
        String sample = "stellurgytest vs mass-with-chunk-reload " + site.dim + " " + craft.physicsId
                + " " + cx + " " + cz + " " + (site.y + 20);
        Reply control = act(sample + " false").requireOk();
        System.out.println("mass reload control: " + control.raw());
        requireArranged("the control chunk must already be loaded: " + control,
                control.bool("loadedBefore") && !control.bool("markerReloaded"));
        assertTrue("INV-SFM-20: a full mass read with the chunk already loaded must return its frame: " + control,
                control.bool("completed") && control.bool("hasFrame") && control.number("massKg") > 0.0D);

        long mark = events.mark();
        Reply reloaded = act(sample + " true").requireOk();
        System.out.println("mass reload stimulus: " + reloaded.raw());
        requireArranged("the saved entity chunk must be dropped before the mass read: " + reloaded,
                !reloaded.bool("loadedBefore"));
        assertTrue("INV-SFM-20: a full mass read next to a saved entity chunk must return its frame: " + reloaded,
                reloaded.bool("completed") && reloaded.bool("hasFrame") && reloaded.number("massKg") > 0.0D);
        assertTrue("INV-SFM-20: the crew pass is a pure lookup — it must leave the saved entity chunk"
                        + " on disk: " + reloaded,
                !reloaded.bool("loadedAfter") && !reloaded.bool("markerReloaded")
                        && reloaded.integer("after") == reloaded.integer("before"));
        String additions = events.since(mark, "crew_mass_entity_loaded");
        System.out.println("mass reload loads: " + additions);
        assertTrue("INV-SFM-20: no entity may load under the crew pass: " + additions,
                !Events.anyRecordHasAll(additions, "chunkLoad", "true"));
    }

    private static final int DIM = 0;

    /** How far past the launchpad's footprint the working volume reaches, in blocks. */
    private static final int HALO = 2;

    /** How far above the site the subject reaches: the hull's own top plus the seat. */
    private static final int HEIGHT = 12;

    /**
     * The deadline of a LINK on a record production writes about a craft — its naming, its flight
     * model, a hull change reaching the model. Expiry means the record never came. It covers the
     * slowest of those production paths: the flight model's load round, {@code MASS_ROUND_TICKS}
     * (100) apart.
     */
    private static final int LINK_BUDGET_TICKS = 200;

    /**
     * The surge velocity each drive is commanded to, in blocks per engine second. Its only job is
     * to be far enough away that the controller works at the hull's authority for many physics
     * steps; the measurement reads only the steps in which the controller reported that it was.
     */
    private static final double SURGE_COMMAND = 40.0;

    /**
     * EXPERIMENT dose of a drive: the game ticks the window stays open after the command. It bounds
     * nothing the verdict reads — the verdict is over the saturated steps inside it, whatever their
     * number — and only has to be long enough that there ARE some.
     */
    private static final int DRIVE_DOSE_TICKS = 30;

    /**
     * Why a call of {@link #drive} is an EXPERIMENT where it stands: what is read after it is the record of
     * the window the drive held open, so its ticks are the dose that record describes and nothing is waited
     * for.
     */
    private static final String DRIVE_IS_THE_DOSE = "the drive's dose: the verdict reads the record of the physics"
            + " steps its window held open, and that record is the only account of them -- no other record says"
            + " what the dose did.";

    /**
     * EXPERIMENT dose of a drive whose craft FALLS — nothing holds it up — so the dose also sets how far
     * it falls inside the window. Derived from the one measured rate: 30 game ticks gave 127 physics steps
     * and 2.10 engine seconds (measured 2026-10-08: logs/require-server.log, the motorless hull's
     * window), so 10 ticks is about 0.7 engine s, a fall from rest of ½·32·0.7² ≈ 8 blocks — and still
     * dozens of steps, every one of them saturated for a hull with nothing aboard. The fall's freedom is
     * not trusted to this number: the window's contact count says whether the hull touched anything.
     */
    private static final int FREE_FALL_DOSE_TICKS = 10;

    /**
     * EXPERIMENT dose of the contact counter's control: enough game ticks for several physics steps
     * of a hull resting on its pad (the drive refuses a window of fewer than two).
     */
    private static final int PAD_CONTACT_TICKS = 5;

    /**
     * STIMULUS: game ticks a pilot's throttle is held before the window on it opens. The computer
     * publishes the push on its next server tick and the physics thread flies it from its next step, so
     * by the time the window opens the push is the command it flies. The solver need not have stepped
     * in those ticks — measured 2026-10-28 under load: the first sample read 0 and the window's
     * acceleration was still the readout's — so the craft's speed at the first sample says nothing about
     * whether the push had begun, and is not read as a premise.
     */
    private static final int FA_OFF_PUSH_TICKS = 5;

    /**
     * EXPERIMENT dose of a held throttle with the assist off, in game ticks. Sized against
     * {@link #FORMER_FREEZE_SPEED}: the decked craft's live sustained heave is 34.6 m/s² (9.72 MN on
     * 281 250 kg, the fixture's measured readout), 112.7 blocks per engine second² in the solver's units,
     * so the craft passes that speed from rest after 1.98 engine seconds. The solver steps at 60 Hz
     * against the wall clock and the server ticks at most 20 times a second, so these ticks give at
     * least 4 engine seconds whenever the solver keeps its rate — twice what is needed. A run that falls
     * short reports its engine seconds beside its speed.
     */
    private static final int FA_OFF_DOSE_TICKS = 80;

    /**
     * A constant: a {@code final} double, computed once from a literal.
     *
     * <p>The speed at which the physics substrate used to freeze a craft and zero its velocity, in blocks
     * per engine second: its sanity guard tested {@code |v|² > 50000} on the linear velocity as it still
     * does on the angular one. A craft with the assist off must pass it, so a regression of that guard
     * is seen here.</p>
     */
    private static final double FORMER_FREEZE_SPEED = Math.sqrt(50000.0);

    /** STIMULUS: ticks of a zero-velocity command after a drive, so the next drive starts near rest. */
    private static final int BRAKE_TICKS = 40;

    /**
     * How closely a measured acceleration must match the readout's, as a relative difference.
     *
     * <p>Measured 2026-09-30, full-precision window, four comparisons in one run: decked surge
     * 17.440000000000012 against the readout's 17.44 m/s² (7e-16); laden-to-empty acceleration ratio
     * 0.8245614035087708 against the mass ratio 0.8245614035087719 (1.3e-15); a hull sinking in a
     * raised field at −1.600214682619349 against the readout's −1.6002146826193524 m/s² (2.2e-15);
     * free fall at −31.99999999999993 against the field's 32 blocks per engine second² (2.2e-15).
     * What is left is the summation of some forty double-precision steps. The band is six orders of
     * magnitude outside that and seven inside the smallest defect it exists to catch — a global
     * scale-down of a combined command, or a physics mass that disagrees with the readout's, costs
     * percents.</p>
     */
    private static final double ACCELERATION_BAND = 1.0e-9;

    /**
     * How far a velocity may move under a command a hull cannot deliver, and how far one that can may
     * miss the rate it was told to reach, in blocks (or radians) per engine second. Measured
     * 2026-09-30, full-precision window: 0.0 exactly for both motorless hulls' horizontal velocity,
     * 40.0 and 2.0 exactly for a commanded speed and turn rate reached, 2.3e-15 for a hovering
     * craft's vertical velocity. The band is floating-point room only.
     */
    private static final double NO_MOTION_BAND = 1.0e-9;

    private final Events events = new Events(c -> read(c).raw(),
            ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

    /**
     * The overworld's air as this scenario found it — its gas mix, each gas by name and amount, as
     * {@code planet info} reports it — read before anything here changed it, so {@link #restoreTheAir}
     * can put back exactly that. The mix and not its density: an airless world has no mix left to
     * thicken, so a density alone cannot bring the air back.
     */
    private String gasesAtStart;

    /**
     * Each scenario starts at standard gravity, remembers the air it found, and marks the log before
     * its first build so the crafts it builds can be disposed of where they end up.
     *
     * <p>One scenario raises the field; every scenario starts from the
     * standard one, so a scenario that failed with the field raised cannot hand it on. Both are READ
     * back, because the command's own answer is a chat line and not a value.</p>
     */
    @Before
    public void emptySkyAtStandardGravity() throws Exception {
        scenarioMark = events.mark();
        built.clear();
        seated.clear();
        arrange("ar planet set " + DIM + " gravitationalMultiplier 1");
        Reply planet = Reply.of(read("stellurgytest planet info " + DIM).raw());
        requireArranged("the overworld must be at standard gravity, which every scenario here"
                + " leaves it at: " + planet, planet.number("gravity") == 1.0);
        gasesAtStart = planet.object("gases");
        requireArranged("the overworld must report its gas mix: " + planet, gasesAtStart != null);
    }

    /**
     * The actuator family's premise: the overworld in vacuum (see the class note on why). Stated by
     * each scenario that needs it, never by the class, because the falling family measures falls in
     * the air the overworld boots with.
     */
    private void standInVacuum() throws Exception {
        arrange("ar planet set " + DIM + " atmosphereDensity 0");
        Reply planet = Reply.of(read("stellurgytest planet info " + DIM).raw());
        requireArranged("the overworld must be airless for a readout to be the whole prediction: "
                + planet, planet.number("atmosphereDensity") == 0.0);
    }

    /**
     * Put the overworld's air back as {@link #emptySkyAtStandardGravity} found it, and read it back: a
     * scenario that left the world airless would hand every later fall a different medium.
     *
     * <p>Each gas the world is now short of is added back by name, through the exchange production
     * itself uses; a scenario that never thinned the air finds nothing missing and adds nothing.</p>
     */
    @After
    public void restoreTheAir() throws Exception {
        Reply wanted = Reply.of(gasesAtStart);
        Reply now = gasesNow();
        String[] names = Reply.of("{\"gases\":" + gasesAtStart + "}").objectKeys("gases");
        for (String gas : names) {
            // absence is the answer "none of it left": an airless world reports no entry for a gas.
            long missing = wanted.longInteger(gas) - (now.has(gas) ? now.longInteger(gas) : 0L);
            if (missing > 0L) {
                Reply added = Reply.of(arrange("stellurgytest planet add-gas " + DIM + " " + gas + " "
                        + missing).raw());
                requireArranged("the overworld's " + gas + " must be put back: " + added, added.ok());
            }
        }
        Reply restored = gasesNow();
        boolean same = Reply.of("{\"gases\":" + restored + "}").objectKeys("gases").length == names.length;
        for (String gas : names) {
            same &= restored.has(gas) && restored.longInteger(gas) == wanted.longInteger(gas);
        }
        requireArranged("the overworld's air must be put back to " + gasesAtStart + "; it is " + restored,
                same);
    }

    /** The overworld's gas mix now, as {@code planet info} reports it. */
    private Reply gasesNow() throws Exception {
        Reply planet = Reply.of(read("stellurgytest planet info " + DIM).raw());
        requireArranged("the overworld must report its gas mix: " + planet, planet.object("gases") != null);
        return Reply.of(planet.object("gases"));
    }

    /** The mark taken before this scenario's first build, and the durable name of every craft it built. */
    private long scenarioMark;
    private final java.util.List<String> built = new java.util.ArrayList<>();
    /**
     * Every occupant this scenario seated, by the durable uuid the seating named — the identity
     * that survives the entity-chunk churn around a live craft, where the entity id does not — for
     * {@link #disposeOfTheBuiltCraft} to take off the board.
     */
    private final java.util.List<String> seated = new java.util.ArrayList<>();

    /** Every craft this scenario built goes when it ends, wherever its latest naming put it. */
    @After
    public void disposeOfTheBuiltCraft() throws Exception {
        // Seated occupants go FIRST and their removal is required, not hoped for: what kept each
        // rider findable is the hold his seating took — a realized craft's claim is a subspace
        // shipyard far from its pose and never held the seat's chunk — and that hold comes out
        // right under this loop, past which a sweep freezes him beyond the loaded list with
        // nothing left to find him by. And a rider left seated is carried into whatever craft the
        // allocator hands the released claim, so every later mass comparison flickers on his 80
        // kg; an occupant this could not take off is therefore a named failure, never a silent
        // found:false the run goes on from.
        for (String occupant : seated) {
            Reply removed = Reply.of(arrange("stellurgytest entity remove " + DIM + " " + occupant).raw());
            // The churn records beside a not-found occupant name which side took him: entity_removed
            // naming his uuid is the playerless GC, a chunk cycle with no removal is a chunk that
            // froze him beyond the loaded list, and neither is the discard's own doing.
            requireArranged("the occupant " + occupant + " this scenario seated must be removed"
                    + " before the craft it sits on is discarded: " + removed
                    + " | the entities the world removed since this scenario's first build: "
                    + Events.tail(events.since(scenarioMark, "entity_removed"), 5)
                    + " | the chunks that cycled under the site since this scenario's first build: "
                    + Events.tail(events.since(scenarioMark, "chunk_unloaded"), 3),
                    removed.ok() && removed.bool("found"));
        }
        seated.clear();
        // The seatings' holds are spent — every rider they kept findable is off the board — so
        // drop them in bulk before the discards: this scenario's seatings are the only thing
        // here that takes a hold, and one left standing past its scenario pins its chunk against
        // every later sweep in this boot.
        arrange("stellurgytest chunk release");
        for (String durable : built) {
            OwnShip.disposeOf(c -> read(c).raw(), c -> arrange(c).raw(), events, scenarioMark, durable);
        }
        built.clear();
    }

    /** Keep the craft a press reply names, when it names one, for {@link #disposeOfTheBuiltCraft}. */
    private void owned(Reply press) {
        String durable = press.textOr("shipId", null);
        if (durable != null) {
            built.add(durable);
        }
    }

    /**
     * Seat a NON-PLAYER occupant on the seat at {@code x,y,z}, requiring that he actually sat, and
     * answer his durable uuid: what a scenario seats, {@link #disposeOfTheBuiltCraft} takes off the
     * board before the craft under him is discarded — and a scenario that must reach him again
     * across the churn around a discarded craft's claim addresses him by that uuid, never by the id
     * the seating reply also carried, for the reason {@code entity set-pos} takes both: an id is
     * reassigned when its chunk reloads.
     */
    private String seatAnOccupant(int x, int y, int z, String what) throws Exception {
        Reply occupied = Reply.of(arrange("stellurgytest vs seat-occupy " + DIM + " " + x + " " + y
                + " " + z).raw());
        // absence is the answer "refused": when the verb cannot seat anybody it answers an error
        // object carrying neither spawned nor mounted — which is what this rejects.
        requireArranged(what + ": " + occupied,
                occupied.boolOr("spawned", false) && occupied.boolOr("mounted", false));
        String occupantUuid = occupied.text("occupantUuid");
        // Hold the chunk the rider comes to stand in, for as long as he sits. The pair is seated
        // at the seat's raw subspace coordinate and the mount's own update snaps it to the seat's
        // live world position, so that update is run here and the hold is taken where it put the
        // mount — not at the seating coordinate, which names a chunk in the subspace shipyard the
        // rider leaves. The periodic save queues every chunk no player watches, the unload pass
        // takes the queued ones, and a rider carried out alive is invisible to `entity remove`'s
        // uuid scan while he still sits in the chunk's NBT — and comes back to whatever scenario
        // touches that site next. A probe ticket is the hold the craft's claim cannot give him:
        // the claim IS the shipyard. The removal below stays required, not hoped for.
        Reply mountTookItsSeat = Reply.of(act("stellurgytest entity tick " + DIM + " "
                + (int) occupied.number("dummyId") + " 1").raw());
        requireArranged(what + " — the mount must take the seat's live position: " + mountTookItsSeat,
                mountTookItsSeat.ok() && !mountTookItsSeat.boolOr("isDead", false));
        Reply standing = Reply.of(read("stellurgytest entity info " + DIM + " "
                + (int) occupied.number("dummyId")).raw());
        requireArranged(what + " — the mount must stand where the world can still see it: "
                + standing, standing.boolOr("isAlive", false));
        Reply held = Reply.of(arrange("stellurgytest chunk hold " + DIM + " "
                + (int) standing.number("posX") + " " + (int) standing.number("posY") + " "
                + (int) standing.number("posZ") + " 0").raw());
        requireArranged(what + " — the rider's chunk must be held while he sits: " + held, held.ok());
        seated.add(occupantUuid);
        return occupantUuid;
    }

    /**
     * Press the assembler at {@code builder} and answer its reply, keeping the craft it made: the press
     * must name a ship it ASSEMBLED and its assembler must record no rocket born ({@link ShipBirth}).
     */
    private String pressShip(FixtureSite site, int[] builder) throws Exception {
        long mark = events.mark();
        String asm = RocketFixture.assembleBuilt(site, c -> act(c).raw(), builder);
        owned(Reply.of("stellurgytest rocket assemble", asm));
        ShipBirth birth = ArrangementFailure.arranged(() -> ShipBirth.ofPress(events, mark, site.dim, builder, asm,
                LINK_BUDGET_TICKS, "the craft this scenario builds"));
        requireArranged("with the physics mod an AFC-bearing build must become a ship, not a rocket: " + birth,
                birth.rocketsBorn.isEmpty());
        return asm;
    }

    /** Lay {@code variant} at {@code site} and assemble it ({@link AssembledCraft}). */
    private AssembledCraft assemble(FixtureSite site, String variant, String what) throws Exception {
        return assembleLaid(site, lay(site, variant, what), what);
    }

    /** {@link AssembledCraft#lay} with this group's working volume, {@link #HALO} by {@link #HEIGHT}. */
    private Reply lay(FixtureSite site, String variant, String what) throws Exception {
        return layWithHeadroom(site, variant, HEIGHT, what);
    }

    /** {@link #lay}, clearing {@code height} blocks above the site instead of {@link #HEIGHT}. */
    private Reply layWithHeadroom(FixtureSite site, String variant, int height, String what)
            throws Exception {
        return AssembledCraft.lay(site, c -> arrange(c).raw(), variant, HALO, height, what);
    }

    /** {@link AssembledCraft#assemble}: press the assembler the fixture laid and resolve the craft. */
    private AssembledCraft assembleLaid(FixtureSite site, Reply fixture, String what) throws Exception {
        AssembledCraft craft = AssembledCraft.assemble(site, c -> act(c).raw(), events, fixture, what);
        built.add(craft.durable);
        return craft;
    }

    /** Command a world-frame velocity on the craft's own flight computer, and require it took. */
    private void command(AssembledCraft craft, String verb, double x, double y, double z, String what)
            throws Exception {
        Reply r = Reply.of(arrange("stellurgytest vs " + verb + " " + DIM + " " + craft.physicsId
                + " " + x + " " + y + " " + z).raw());
        // absence is the answer "refused": when the verb cannot reach a flight computer it answers
        // an error object, or shipFound false, carrying neither field — which is what this rejects.
        requireArranged(what + " — the command must reach this craft's flight computer: " + r,
                r.boolOr("commanded", false) && r.boolOr("afcResolved", false));
    }

    /**
     * Take the launchpad out from under a craft, so nothing touches it but what it does itself.
     * Answers how many pad blocks there were.
     */
    private int removePad(FixtureSite site, String what) throws Exception {
        Reply fill = Reply.of(arrange("stellurgytest fill " + DIM + " " + site.x + " " + site.y + " "
                + site.z + " " + (site.x + 5) + " " + site.y + " " + (site.z + 5) + " minecraft:air").raw());
        requireArranged(what + " — the pad under the craft must be removed: " + fill,
                fill.ok() && fill.integer("placed") > 0);
        return fill.integer("placed");
    }

    /** The readout the craft's flight computer holds now, as the {@code model} object. */
    private Reply readout(AssembledCraft craft, String what) throws Exception {
        Reply r = Reply.of(read("stellurgytest vs flight-model-by-id " + DIM + " " + craft.physicsId).raw());
        requireArranged(what + " — the craft's flight computer must hold a model: " + r,
                r.bool("found") && r.object("model") != null);
        return Reply.of(r.object("model"));
    }

    /** One direction's LIVE figures out of a readout. */
    private static Reply live(Reply model, String direction) {
        return Reply.of(Reply.of(Reply.of(model.object("directions")).object(direction)).object("live"));
    }

    /**
     * Drive the craft with {@code verb} inside a physics-step window opened BEFORE the command, and
     * answer the window's record.
     *
     * <p>The window is closed by the test after {@code doseTicks} of the server's clock — the dose of
     * the experiment — and its record is read once. That it describes THIS craft is structural: it was
     * opened on this craft's flight computer's address.</p>
     */
    @Wait.List({@Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), doseTicks);",
            why = "the dose of the drive: the window's record describes the physics steps these ticks held, and a"
                    + " record of the drive ENDING would say only that the dose was over, which the close below says."),
        @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), 20);",
            why = "the gap between the two gate reads beside a window that caught no steps: their difference in the"
                    + " computer's own step counter is the measurement, a solver still stepping this craft against"
                    + " one that dropped it, and no record carries it because phys-diag force-loads the computer's"
                    + " chunk - it is read at the failure only, never on the green path.")})
    private String drive(AssembledCraft craft, String verb, double x, double y, double z, int doseTicks,
                         String what) throws Exception {
        ServerWindow window = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM,
                craft.afcX, craft.afcY, craft.afcZ);
        command(craft, verb, x, y, z, what);
        GameTicks.advance(client(), GameTicks.server(), doseTicks);
        long closeMark = events.mark();
        window.close();
        String reply = events.since(closeMark, "physics_step_window");
        List<String> records = Events.records(reply);
        requireArranged(what + " — closing the window must write exactly its one record: " + reply,
                records.size() == 1);
        Events.assertInstrumentRan(reply, "server_flight_controller_physics_step",
                what + " — the controller's own steps are what the window reads");
        String record = records.get(0);
        // A window that caught no steps is discriminated by the physics loop's own gates, read here
        // and not before on purpose: phys-diag force-loads the computer's chunk, so a green path must
        // not sample it. physicsReady/physicsEnabled/hasChunkCache — any false one means the ship's
        // physics never runs at all; controllerTicks flat between the two reads means the loop dropped
        // the ship, rising means the controller runs and only the window missed it.
        String gatesWhy = "";
        if (Events.number(record, "steps") <= 1) {
            String diag = "stellurgytest vs phys-diag " + DIM + " " + craft.physicsId + " " + craft.afcX + " "
                    + craft.afcY + " " + craft.afcZ;
            Reply gates = Reply.of(read(diag).raw());
            long stepped = gates.integerOr("controllerTicks", -1);
            GameTicks.advance(client(), GameTicks.server(), 20);
            Reply gatesAgain = Reply.of(read(diag).raw());
            gatesWhy = " | its physics, read at the failure and 20 ticks later: " + gates.raw() + " then "
                    + gatesAgain.raw() + " (controllerTicks " + stepped + " -> "
                    + gatesAgain.integerOr("controllerTicks", -1) + ")";
        }
        requireArranged(what + " — the physics solver must have stepped this craft's controller"
                + " while the window was open: " + record + gatesWhy, Events.number(record, "steps") > 1);
        return record;
    }

    // ---- 1. the readout predicts the craft --------------------------------------------------------

    /**
     * A built ship accelerates as its readout predicts: driven forward, its acceleration while at
     * its authority is the readout's live surge acceleration.
     *
     * <p>The prediction is computed before the drive, from the readout alone: {@code SURGE_POSITIVE}
     * live sustained acceleration, in m/s², times {@link PhysicsUnits#ACCELERATION} into the blocks
     * per engine second² the solver integrates. The with-pilot-deck hull is chosen because its surge
     * has ONE figure — sustained and burst are the same four motors — so which of the two the scheme
     * picks when the demand exceeds the sustained figure cannot change the number.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a craft delivers the authority
     * its readout reports.</p>
     */
    @RedWitness(member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "force.set(command.force()).mul(k);",
            replacedBy = "force.set(command.force()).mul(k * 0.5D);",
            fails = "driven forward at its authority, the craft must accelerate at the readout's live surge figure", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String window = drive(craft,", why = DRIVE_IS_THE_DOSE)
    public void aBuiltShipAcceleratesAsItsReadoutPredicts() throws Exception {
        standInVacuum();
        FixtureSite site = site();
        AssembledCraft craft = assemble(site, "with-pilot-deck", "a decked craft driven forward");
        command(craft, "force-vel-by-id", 0, 0, 0, "hold it where it was built");
        removePad(site, "a craft measured in free air");

        Reply surge = live(readout(craft, "the prediction"), "SURGE_POSITIVE");
        double predictedSi = surge.number("sustainedAccel");
        requireArranged("the prediction must be one number — the hull's surge sustained and burst"
                + " figures must agree, or the scheme's choice between them decides the reading: "
                + surge, predictedSi > 0.0 && surge.number("burstAccel") == predictedSi);

        String window = drive(craft, "force-vel-by-id", 0, 0, SURGE_COMMAND, DRIVE_DOSE_TICKS,
                "a forward drive at authority");
        requireArranged("the controller must have worked at this craft's authority for some of the"
                + " window, or there is nothing to compare with the readout: " + window,
                Events.number(window, "satEngineSeconds") > 0.0);
        double measuredSi = Events.number(window, "satEngineAccelZ") / PhysicsUnits.ACCELERATION;
        measured("surge", "predictedSi=" + predictedSi, "measuredSi=" + measuredSi,
                "ratio=" + (measuredSi / predictedSi), window);
        assertEquals("driven forward at its authority, the craft must accelerate at the readout's"
                        + " live surge figure (" + predictedSi + " m/s²); it accelerated at "
                        + measuredSi + " m/s². Window: " + window,
                1.0, measuredSi / predictedSi, ACCELERATION_BAND);
    }

    /**
     * With Flight Assist off, a pilot's held throttle pushes the craft at its authority for as long as
     * it is held, through speeds that used to stop it: the assist's cruise ceiling and the physics
     * substrate's former freeze on linear speed.
     *
     * <p>The pilot holds full heave through the seat, so the throttle enters on the pilot's own
     * channel and reaches the controller as a push. The craft stands in vacuum at zero gravity: the
     * push is then the only thing acting on it, the prediction is the readout's live sustained heave
     * acceleration alone — what INV-SFM-19 says a held throttle asks for — and climbing keeps it in its
     * own chunk column, out of reach of terrain. The throttle is held for {@link #FA_OFF_PUSH_TICKS}
     * before the window opens, so every step inside it is a step of the push.</p>
     *
     * <p>One verdict, over the physics clock's own span: the mean acceleration across the window is the
     * readout's figure. A speed bound anywhere inside the window flattens it — a cap stops the push, and
     * the substrate's former freeze zeroed the velocity while the steps went on (measured 2026-10-27,
     * the freeze witness: it reddened this verdict). So the window is required, as a premise, to span
     * those speeds: from its first sample, the readout's acceleration over its engine seconds must carry
     * an unbounded craft past {@link #FORMER_FREEZE_SPEED}, the speed the substrate used to freeze a craft
     * at. The dose is sized for that with room to spare: {@link #FA_OFF_DOSE_TICKS}.</p>
     *
     * <p>Not visited: a craft with gravity or air acting on it, a throttle partly deflected, a held
     * direction other than heave, and the client's key reaching the seat (the seat's input is set on
     * the server here).</p>
     *
     * <p>Contract: this fails if production breaks the contract that with Flight Assist off no speed
     * bounds a craft, and a held throttle accelerates it at its sustained authority for as long as it
     * is held.</p>
     */
    @Pins({"INV-SFM-19", "STAT-7a"})
    @RedWitness(member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "double[] thrustCmd = flying.thrust();",
            replacedBy = "double[] thrustCmd = calc.getLinearVelocity().length() < SHIP_MAX_SPEED ? flying.thrust() : null;",
            fails = "with the assist off, a held throttle must accelerate the craft", on = "2026-10-27")
    @RedWitness(member = "PhysicsCalculations#isPhysicsBroken",
            at = "if (getAngularVelocity().lengthSquared() > 50000 ||",
            replacedBy = "if (getLinearVelocity().lengthSquared() > 50000 || getAngularVelocity().lengthSquared() > 50000 ||",
            fails = "with the assist off, a held throttle must accelerate the craft", on = "2026-10-27")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "GameTicks.advance(client(), GameTicks.server(), FA_OFF_PUSH_TICKS);",
            why = "how long the throttle is held before the window opens, so the window holds only pushing steps.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), FA_OFF_DOSE_TICKS);",
            why = "the push is the dose; the verdicts read a rate over the steps it produced and the speed they reached.")
    public void withTheAssistOffAHeldThrottleAcceleratesAtItsAuthorityPastEveryFormerSpeedBound()
            throws Exception {
        standInVacuum();
        arrange("ar planet set " + DIM + " gravitationalMultiplier 0");
        Reply planet = Reply.of(read("stellurgytest planet info " + DIM).raw());
        requireArranged("the overworld must be weightless, so the push is all that acts on the craft: "
                + planet, planet.number("gravity") == 0.0);
        FixtureSite site = site();
        AssembledCraft craft = assemble(site, "with-pilot-deck", "a decked craft flown with the assist off");
        removePad(site, "a craft pushed in free air");

        Reply heave = live(readout(craft, "the prediction"), "HEAVE_POSITIVE");
        double predictedSi = heave.number("sustainedAccel");
        requireArranged("the hull must have sustained authority upward: " + heave, predictedSi > 0.0);
        double predicted = predictedSi * PhysicsUnits.ACCELERATION;

        Reply assist = Reply.of(arrange("stellurgytest vs fa-by-id " + DIM + " " + craft.physicsId + " false")
                .raw());
        requireArranged("Flight Assist must be off on this craft's computer: " + assist,
                assist.boolOr("afcResolved", false) && !assist.boolOr("flightAssist", true));
        Reply seat = Reply.of(arrange("stellurgytest vs seat-input-by-id " + DIM + " " + craft.physicsId
                + " 0 1 0 0 0 0").raw());
        requireArranged("full heave must reach this craft's computer through its seat: " + seat,
                seat.boolOr("seatFound", false) && seat.boolOr("afcResolved", false)
                        && seat.integer("afcX") == craft.afcX && seat.integer("afcY") == craft.afcY
                        && seat.integer("afcZ") == craft.afcZ);
        GameTicks.advance(client(), GameTicks.server(), FA_OFF_PUSH_TICKS);

        ServerWindow window = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM,
                craft.afcX, craft.afcY, craft.afcZ);
        GameTicks.advance(client(), GameTicks.server(), FA_OFF_DOSE_TICKS);
        long closeMark = events.mark();
        window.close();
        String reply = events.since(closeMark, "physics_step_window");
        List<String> records = Events.records(reply);
        requireArranged("closing the window must write exactly its one record: " + reply, records.size() == 1);
        Events.assertInstrumentRan(reply, "server_flight_controller_physics_step",
                "the controller's own steps are what the window reads");
        String record = records.get(0);
        double seconds = Events.number(record, "engineSeconds");
        requireArranged("the solver must have stepped this craft's controller while the window was open: "
                + record, Events.number(record, "steps") > 1 && seconds > 0.0);
        double[] first = {Events.number(record, "v0X"), Events.number(record, "v0Y"), Events.number(record, "v0Z")};
        double[] last = {Events.number(record, "v1X"), Events.number(record, "v1Y"), Events.number(record, "v1Z")};
        requireArranged("nothing may touch the craft inside the window: " + record,
                Events.number(record, "contacts") == 0);

        double measured = Math.sqrt(sq(last[0] - first[0]) + sq(last[1] - first[1]) + sq(last[2] - first[2]))
                / seconds;
        double reached = Math.sqrt(sq(last[0]) + sq(last[1]) + sq(last[2]));
        double spanned = first[1] + predicted * seconds;
        requireArranged("the window must span the speeds the contract is about: an unbounded craft pushed for"
                + " its " + seconds + " engine seconds from " + first[1] + " reaches " + spanned
                + ", which must be past " + FORMER_FREEZE_SPEED + ": " + record, spanned > FORMER_FREEZE_SPEED);
        measured("fa-off push", "predicted=" + predicted, "measured=" + measured,
                "ratio=" + (measured / predicted), "reached=" + reached, "spanned=" + spanned, record);
        assertEquals("with the assist off, a held throttle must accelerate the craft at its live sustained"
                        + " heave figure (" + predicted + " blocks per engine second²) across a window from "
                        + first[1] + " to past " + FORMER_FREEZE_SPEED + " blocks per engine second, the"
                        + " assist's " + TileAdvancedFlightComputer.SHIP_MAX_SPEED + " and the substrate's former"
                        + " freeze between; it accelerated at " + measured + " and reached " + reached
                        + ". Window: " + record,
                1.0, measured / predicted, ACCELERATION_BAND);
    }

    private static double sq(double v) {
        return v * v;
    }

    // ---- 2. cargo lowers acceleration, not force --------------------------------------------------

    /**
     * The same craft carrying cargo accelerates less, by its mass ratio: the readout's mass grows by
     * the cargo, its surge force does not, and the measured acceleration falls by exactly the ratio
     * of the two masses.
     *
     * <p>The cargo is stowed in a chest standing on the deck — content, weighed by the flight
     * computer's load round, not a change to the hull — so the model learns it on its own and the
     * test links on the record of that. Twelve iron blocks: measured 2026-09-30 at 5 000 kg each,
     * sixty tonnes against a 282-tonne craft, enough to move the ratio well clear of the band and
     * little enough that the hull still hovers while it drives (sixty-four of them, 320 tonnes, did
     * not: the scheme scaled the whole command down and the craft sank while it surged).</p>
     *
     * <p>Contract: this fails if production breaks the contract that cargo lowers a craft's
     * acceleration and never its force.</p>
     *
     * <p>Pins STAT-20 (the mass seam's content half for items: cargo stowed aboard with no block
     * changing is weighed into the flight model).</p>
     */
    @Pins("STAT-20")
    @RedWitness(verdict = "weighs the cargo", member = "ShipHullMass#addHeld",
            at = "double cargo = table.cargoWeight(tile, ShipPropellant::isPropellant);",
            replacedBy = "double cargo = 0.0D;",
            fails = "the flight computer must weigh the cargo that was stowed aboard", on = "2026-10-18")
    @RedWitness(verdict = "same force", member = "ShipReadout#of",
            at = "a[v][e.ordinal()][d.ordinal()] = views[v].authority(d, e);",
            replacedBy = "a[v][e.ordinal()][d.ordinal()] = views[v].authority(d, e) * views[v].mass().getStructuralMass() / views[v].mass().getTotalMass();",
            fails = "cargo must not change the craft's surge force", on = "2026-10-18")
    @RedWitness(verdict = "by the mass ratio", member = "ShipHullMass#addHeld",
            at = "builder.add(MassContributor.ofBlock(x, y, z, cargo, MassContributor.Kind.CONTENT));",
            replacedBy = "builder.add(MassContributor.ofBlock(x + 10.0D, y, z, cargo, MassContributor.Kind.CONTENT));",
            fails = "laden, the craft must accelerate less by exactly the ratio of its masses", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String emptyDrive = drive(craft,", why = DRIVE_IS_THE_DOSE)
    @Wait(shape = Wait.Shape.STIMULUS, at = "GameTicks.advance(client(), GameTicks.server(), BRAKE_TICKS);",
            why = "how long the zero-velocity command is applied before the cargo goes in. Nothing after it asks"
                    + " whether the craft is at rest -- the mass is read off the readout, and the laden drive's"
                    + " verdict is the acceleration over its saturated steps, whatever speed it starts from -- so"
                    + " there is no state for a record to announce.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String ladenDrive = drive(craft,", why = DRIVE_IS_THE_DOSE)
    public void theSameShipCarryingCargoAcceleratesLessByItsMassRatio() throws Exception {
        standInVacuum();
        FixtureSite site = site();
        Reply fixture = lay(site, "with-pilot-deck-and-hold", "a decked craft with a hold");
        // WHERE the hold is aboard is the fixture's to say: the chest stands at a fixed offset from
        // the flight computer, and the two ride into the ship's yard together.
        int[] hold = fixture.intArray("holdFromFlightComputer");
        requireArranged("the fixture must say where its hold stands: " + fixture,
                hold != null && hold.length == 3);
        AssembledCraft craft = assembleLaid(site, fixture, "a decked craft with a hold");
        command(craft, "force-vel-by-id", 0, 0, 0, "hold it where it was built");
        removePad(site, "a craft measured in free air");

        Reply empty = readout(craft, "the empty craft");
        double emptyKg = Reply.of(empty.object("mass")).number("totalKg");
        double emptyForce = live(empty, "SURGE_POSITIVE").number("sustained");
        String emptyDrive = drive(craft, "force-vel-by-id", 0, 0, SURGE_COMMAND, DRIVE_DOSE_TICKS,
                "the empty craft driven forward");
        requireArranged("the empty craft must have been driven at its authority: " + emptyDrive,
                Events.number(emptyDrive, "satEngineSeconds") > 0.0);
        double emptyAccel = Events.number(emptyDrive, "satEngineAccelZ");
        command(craft, "force-vel-by-id", 0, 0, 0, "bring it back to rest");
        GameTicks.advance(client(), GameTicks.server(), BRAKE_TICKS);

        long stowMark = events.mark();
        Reply stow = Reply.of(arrange("stellurgytest vs stow " + DIM + " " + (craft.afcX + hold[0])
                + " " + (craft.afcY + hold[1]) + " " + (craft.afcZ + hold[2])
                + " minecraft:iron_block " + CARGO_BLOCKS).raw());
        requireArranged("the cargo must go into the hold: " + stow,
                stow.bool("inventory") && stow.integer("stowed") == CARGO_BLOCKS);
        String laden = events.awaitMatching(stowMark, "flight_model_changed",
                reply -> anyHeavier(reply, craft.durable, emptyKg),
                "for this craft, solved for more than the empty " + emptyKg + " kg",
                "the flight computer must weigh the cargo that was stowed aboard — the readout's mass"
                        + " must GROW by it", LINK_BUDGET_TICKS);
        Reply loaded = readout(craft, "the laden craft");
        double ladenKg = Reply.of(loaded.object("mass")).number("totalKg");
        double ladenForce = live(loaded, "SURGE_POSITIVE").number("sustained");
        measured("cargo readout", "emptyKg=" + emptyKg, "ladenKg=" + ladenKg,
                "emptyForce=" + emptyForce, "ladenForce=" + ladenForce, laden);
        assertEquals("cargo must not change the craft's surge force: empty " + emptyForce
                + " N, laden " + ladenForce + " N", 1.0, ladenForce / emptyForce, ACCELERATION_BAND);

        String ladenDrive = drive(craft, "force-vel-by-id", 0, 0, SURGE_COMMAND, DRIVE_DOSE_TICKS,
                "the laden craft driven forward");
        requireArranged("the laden craft must have been driven at its authority: " + ladenDrive,
                Events.number(ladenDrive, "satEngineSeconds") > 0.0);
        double ladenAccel = Events.number(ladenDrive, "satEngineAccelZ");
        measured("cargo drive", "emptyAccel=" + emptyAccel, "ladenAccel=" + ladenAccel,
                "accelRatio=" + (ladenAccel / emptyAccel), "massRatio=" + (emptyKg / ladenKg),
                emptyDrive, ladenDrive);
        assertEquals("laden, the craft must accelerate less by exactly the ratio of its masses ("
                        + emptyKg + " / " + ladenKg + "); empty " + emptyAccel + ", laden " + ladenAccel
                        + " blocks per engine second². Windows: " + emptyDrive + " | " + ladenDrive,
                emptyKg / ladenKg, ladenAccel / emptyAccel, ACCELERATION_BAND);
    }

    // ---- 3. no actuators, no motion ---------------------------------------------------------------

    /**
     * A hull with nothing aboard that can push does not move under command — and the same command,
     * on a craft that has motors, does.
     *
     * <p>Both craft get one command: hold altitude and go forward. The motorless hull's readout gives
     * it nothing in any direction (read as the premise), so the flight law's wish has nowhere to go:
     * its forward velocity must not change, and its fall must be gravity's alone — nothing held it
     * up. The CONTROL is a decked craft under the identical command in the same world, which must
     * accelerate at its readout's figure; without it "did not move" could be a command that reached
     * nobody.
     * That the command did reach the motorless hull's computer is read too: its controller ran every
     * step of the window and reported, every step, that it could not deliver. And that it FELL FREELY is
     * measured, not assumed: the window counts the physics mod's collision impulses on this hull, the
     * counter is seen to count on the pad first, and a window with any contact is refused as an
     * arrangement (a hull that struck the ground inside its window once read as a broken mechanic,
     * 2026-10-08). The premise was seen to refuse: with the pad left under the hull, the window counted
     * 46 collider ticks and 259 contacts and the test stopped on "must have been in free air"
     * (2026-10-08, logs/contacts-witness.log).</p>
     *
     * <p>Contract: this fails if production breaks the contract that a hull with no actuators has no
     * authority and does not move under command (no transition mode).</p>
     */
    @RedWitness(verdict = "the control", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "calc.addForceAndTorque(force, torque);",
            replacedBy = "",
            fails = "the CONTROL — a craft with motors under the same command — must accelerate", on = "2026-10-18")
    @LegacyWitness(prose = "{@code TileAdvancedFlightComputer#onPhysicsTick} at {@code force.set(command.force()).mul(k);}"
            + " (the force taken as wanted acceleration times mass, bypassing the hull's actuators — the pre-actuator"
            + " controller) fails \"under a command to go forward and hold its altitude, the motorless hull must not"
            + " move forward or sideways, and must fall exactly as gravity takes it\", 2026-09-30")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "controlDrive = drive(control,", why = DRIVE_IS_THE_DOSE)
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String bareDrive = drive(bare,", why = DRIVE_IS_THE_DOSE)
    public void aHullWithNothingThatPushesDoesNotMoveUnderCommand() throws Exception {
        standInVacuum();
        FixtureSite controlSite = plot().siteAt(4, 4);
        FixtureSite bareSite = plot().siteAt(36, 4);
        AssembledCraft control = assemble(controlSite, "with-pilot-deck", "the control: a craft with motors");
        AssembledCraft bare =assemble(bareSite, "hull-without-actuators", "a hull with nothing that pushes");
        // The bare hull can bounce or roll while the powered control flies. Observe its contacts from
        // the start instead of assuming it will still stand on the pad when that other drive ends.
        ServerWindow bareContacts = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM, bare.afcX, bare.afcY, bare.afcZ);
        Reply bareModel;
        double controlPredictedSi;
        String controlDrive;
        String contactReply;
        try {
            bareModel = readout(bare, "the motorless hull");
            for (String direction : new String[]{"SURGE_POSITIVE", "HEAVE_POSITIVE"}) {
                Reply d = live(bareModel, direction);
                requireArranged("the motorless hull must have no authority at all, or it is not the"
                        + " subject: " + direction + " " + d,
                        d.number("sustained") == 0.0 && d.number("burst") == 0.0);
            }
            command(control, "force-vel-by-id", 0, 0, 0, "hold the control where it was built");
            removePad(controlSite, "the control measured in free air");
            controlPredictedSi = live(readout(control, "the control"), "SURGE_POSITIVE").number("sustainedAccel");
            controlDrive = drive(control, "force-vel-by-id", 0, 0, SURGE_COMMAND, DRIVE_DOSE_TICKS,
                    "the control driven forward");
        } finally {
            long contactMark = events.mark();
            bareContacts.close();
            contactReply = events.since(contactMark, "physics_step_window");
        }
        requireArranged("the control must have worked at its authority for some steps, or its"
                + " acceleration there is not measured: " + controlDrive,
                Events.number(controlDrive, "saturatedSteps") > 0);
        // Over the SATURATED steps only, per physics second: how many steps the dose held depends on
        // the box, this ratio does not — whereas the speed reached after the dose would.
        assertEquals("the CONTROL — a craft with motors under the same command — must accelerate at"
                        + " its readout's forward figure, " + controlPredictedSi + " m/s², or nothing"
                        + " here says the command can move anything: " + controlDrive,
                1.0, Events.number(controlDrive, "satEngineAccelZ") / PhysicsUnits.ACCELERATION
                        / controlPredictedSi, ACCELERATION_BAND);

        List<String> contactRecords = Events.recordsWhereAll(contactReply, "afcX", String.valueOf(bare.afcX),
                "afcY", String.valueOf(bare.afcY), "afcZ", String.valueOf(bare.afcZ), "state", "closed");
        requireArranged("one contact calibration window must observe the motorless hull: " + contactReply,
                contactRecords.size() == 1);
        String onPad = contactRecords.get(0);
        requireArranged("the motorless hull's contact counter must have observed a terrain touch before its"
                + " free-air drive, or a zero below would say nothing: " + onPad,
                Events.number(onPad, "colliderTicks") > 0 && Events.number(onPad, "contacts") > 0);

        // Only now: nothing holds this hull up, so from here it falls, and the drive below must
        // happen while it is still in free air — which is measured, not assumed.
        removePad(bareSite, "the motorless hull measured in free air");
        String bareDrive = drive(bare, "force-vel-by-id", 0, 0, SURGE_COMMAND, FREE_FALL_DOSE_TICKS,
                "the motorless hull driven forward");
        requireArranged("the motorless hull's controller must have been asked every step and have"
                + " reported every step that it delivered less than asked: " + bareDrive,
                Events.number(bareDrive, "saturatedSteps") == Events.number(bareDrive, "returnedSteps")
                        && Events.number(bareDrive, "returnedSteps") > 0);
        requireArranged("the motorless hull must have been in free air for the whole window — the"
                + " collider listened and touched it nowhere — or its fall is not gravity's alone: "
                + bareDrive,
                Events.number(bareDrive, "colliderTicks") > 0 && Events.number(bareDrive, "contacts") == 0);
        measured("no actuators", controlDrive, bareDrive);
        double seconds = Events.number(bareDrive, "engineSeconds");
        // The fall answers the law at the heights it falls through, not one flat figure: the engine
        // takes the field at the craft's own height each step, so the fall's accel over the window
        // is the law's mean over those heights, which the law's monotony bounds by its values at
        // the window's own top and bottom. The readout's gravity is the computer block's sample at
        // pad level, a height the falling hull's centre of mass is never at, and it only coincided
        // with the fall's field while the field was flat.
        double weakestField = fieldLawAt(Events.number(bareDrive, "y0")) * seconds;
        double strongestField = fieldLawAt(Events.number(bareDrive, "y1")) * seconds;
        double fallenBy = Events.number(bareDrive, "v0Y") - Events.number(bareDrive, "v1Y");
        assertTrue("under a command to go forward and hold its altitude, the motorless hull must not"
                        + " move forward or sideways, and must fall exactly as gravity takes it —"
                        + " between the law's " + weakestField + " and " + strongestField + " blocks"
                        + " per engine second over " + seconds + " s — nothing aboard can push it or"
                        + " hold it up: " + bareDrive,
                Math.abs(Events.number(bareDrive, "v1Z") - Events.number(bareDrive, "v0Z"))
                                <= NO_MOTION_BAND
                        && Math.abs(Events.number(bareDrive, "v1X") - Events.number(bareDrive, "v0X"))
                                <= NO_MOTION_BAND
                        && fallenBy >= weakestField && fallenBy <= strongestField);
    }

    // ---- 4. a wheel turns, never pushes -----------------------------------------------------------

    /**
     * A hull whose only actuator is a reaction wheel turns when told to, and does not translate.
     *
     * <p>Told to turn about the vertical at a rate while holding altitude, the wheel-only hull must
     * reach that rate — the wheel's torque is its only way to — and its velocity must change by
     * gravity's pull and nothing else, because a wheel carries no force in any direction. The rate is
     * the positive half: it proves the command reached the hull and the hull answered, which is what
     * makes the absence of translation beside it mean something.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a reaction wheel turns a hull
     * and never pushes it.</p>
     */
    @RedWitness(verdict = "turns", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "calc.addForceAndTorque(force, torque);",
            replacedBy = "",
            fails = "the wheel-only hull must reach that rate", on = "2026-10-18")
    @RedWitness(verdict = "does not translate", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "force.set(command.force()).mul(k);",
            replacedBy = "force.set(a).mul(model.live().mass().getTotalMass() * k);",
            fails = "turning, the wheel-only hull must not translate", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String turn = drive(craft,", why = DRIVE_IS_THE_DOSE)
    public void aWheelOnlyHullTurnsAndDoesNotTranslate() throws Exception {
        standInVacuum();
        FixtureSite site = site();
        AssembledCraft craft = assemble(site, "wheel-only-hull", "a hull whose only actuator is a wheel");
        Reply model = readout(craft, "the wheel-only hull");
        requireArranged("the wheel-only hull must have no force in any direction and torque about"
                + " the vertical, or it is not the subject: " + model,
                live(model, "SURGE_POSITIVE").number("burst") == 0.0
                        && live(model, "SWAY_POSITIVE").number("burst") == 0.0
                        && live(model, "HEAVE_POSITIVE").number("burst") == 0.0
                        && live(model, "YAW_POSITIVE").number("burst") > 0.0);
        command(craft, "force-rot-by-id", 0, 0, 0, "hold it still where it was built");
        removePad(site, "a hull measured in free air");

        String turn = drive(craft, "force-rot-by-id", 0, TURN_RATE, 0, DRIVE_DOSE_TICKS,
                "the wheel-only hull told to turn");
        measured("wheel only", turn);
        // Not a dose-dependent reading: the deadbeat asks for (TURN_RATE - w)/dt, about 120 rad per
        // engine second² at the solver's step, below this hull's wheel authority (139 rad/s² SI =
        // 453 in engine units, readout 2026-09-30) — so the rate is reached on the FIRST physics step,
        // unsaturated, and drive() refuses a window of fewer than two steps. Measured 2026-09-30:
        // w1Y exactly 2.0 on every run.
        assertEquals("told to turn about the vertical at " + TURN_RATE + " rad per engine second,"
                        + " the wheel-only hull must reach that rate: " + turn,
                TURN_RATE, Events.number(turn, "w1Y"), NO_MOTION_BAND);
        double seconds = Events.number(turn, "engineSeconds");
        // As in the motorless fall: the field the fall answers is the law at the heights the window
        // spans, bounded by the law's own values at the window's top and bottom, and the readout's
        // figure is the computer block's sample.
        double weakestField = fieldLawAt(Events.number(turn, "y0")) * seconds;
        double strongestField = fieldLawAt(Events.number(turn, "y1")) * seconds;
        double fallenBy = Events.number(turn, "v0Y") - Events.number(turn, "v1Y");
        assertTrue("turning, the wheel-only hull must not translate: its velocity may change only"
                        + " by gravity — between the law's " + weakestField + " and " + strongestField
                        + " blocks per engine second over " + seconds + " s. Window: " + turn,
                Math.abs(Events.number(turn, "v1X") - Events.number(turn, "v0X")) <= NO_MOTION_BAND
                        && Math.abs(Events.number(turn, "v1Z") - Events.number(turn, "v0Z"))
                                <= NO_MOTION_BAND
                        && fallenBy >= weakestField && fallenBy <= strongestField);
    }

    /**
     * The commanded turn, in radians per engine second: a quarter-turn and more within the window,
     * and a small fraction of what one wheel's stored momentum can give this hull (measured
     * 2026-09-30: 139 rad/s² of burst about the vertical, for 0.89 s).
     */
    private static final double TURN_RATE = 2.0;

    /**
     * The overworld body's law at a height, in the engine's own blocks per wall second squared:
     * the engine's one standard gravity under the point-mass law of the body this world is. The
     * physics loop's port reads this same law at the craft's own height each step, so a falling
     * craft's window answers the law at the heights the window itself spans — never the readout's
     * gravity figure, which is the field at the computer block's own height and only coincided
     * with a fall's field while the field was flat. The surface and the radius are the
     * descriptor's own answers, read the way the slot capture reads them.
     */
    private double fieldLawAt(double heightBlocks) throws Exception {
        double surface = read("stellurgytest planet info " + DIM).number("gravity");
        double radiusM = read("stellurgytest planet orbit-line " + DIM).number("radius")
                * AstronomicalBodyHelper.EARTH_RADIUS_METRES;
        return PhysicsUnits.ENGINE_GRAVITY * PointMassGravity.perGAt(surface, radiusM,
                radiusM + heightBlocks);
    }

    // ---- 5. a craft that cannot hold its weight sinks ---------------------------------------------

    /**
     * A craft whose heave authority is below its weight in the local field sinks under a hover
     * command — at the rate its readout predicts — while a craft whose heave exceeds its weight, in
     * the same field under the same command, holds.
     *
     * <p>The field is raised under two hovering craft to three standard gravities. The seat craft's
     * heave (4.9 MN) then falls short of its 5.2 MN weight and its readout says it cannot hover; the
     * decked craft's (9.7 MN sustained) still clears its 8.3 MN weight — both read as the premise. The
     * prediction for the one that sinks is computed from its readout before it is measured: the
     * acceleration its heave can give it (the burst figure, which is what the scheme reaches for once
     * the demand exceeds the sustained one) minus the field. The one that holds is the CONTROL: the
     * same command in the same field, answered.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a hull delivers no more than its
     * authority, and that a hull with enough of it hovers.</p>
     */
    @RedWitness(verdict = "sinks", member = "ShipInertiaWriter#applyTo",
            at = "record.setGameTickMass(frame.getTotalMass());",
            replacedBy = "record.setGameTickMass(frame.getTotalMass() * 1.1D);",
            fails = "told to hover with less heave than weight, the weak craft must sink at what its readout leaves it", on = "2026-10-18")
    @RedWitness(verdict = "the control", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "gx = g.x(); gy = g.y(); gz = g.z();",
            replacedBy = "",
            fails = "the CONTROL — a craft whose heave exceeds its weight — must hold its altitude", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String strongHover = drive(strong,", why = DRIVE_IS_THE_DOSE)
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String weakHover = drive(weak,", why = DRIVE_IS_THE_DOSE)
    public void aCraftWhoseHeaveIsBelowItsWeightSinksUnderAHoverCommand() throws Exception {
        standInVacuum();
        FixtureSite weakSite = plot().siteAt(4, 4);
        FixtureSite strongSite = plot().siteAt(36, 4);
        AssembledCraft weak = assemble(weakSite, "with-pilot-seat", "a craft that will be too weak to hover");
        AssembledCraft strong =assemble(strongSite, "with-pilot-deck", "the control: a craft that will hover");
        command(weak, "force-vel-by-id", 0, 0, 0, "hover the weak craft");
        command(strong, "force-vel-by-id", 0, 0, 0, "hover the strong craft");
        removePad(weakSite, "the weak craft measured in free air");
        removePad(strongSite, "the strong craft measured in free air");

        arrange("ar planet set " + DIM + " gravitationalMultiplier " + RAISED_FIELD);
        Reply planet = Reply.of(read("stellurgytest planet info " + DIM).raw());
        requireArranged("the field must be raised to " + RAISED_FIELD + " standard gravities: "
                + planet, planet.number("gravity") == RAISED_FIELD);
        Reply weakModel = readout(weak, "the weak craft in the raised field");
        Reply strongModel = readout(strong, "the strong craft in the raised field");
        requireArranged("in the raised field the weak craft's readout must say it cannot hover and the"
                + " strong craft's that it can: " + weakModel + " | " + strongModel,
                !weakModel.bool("canHoverLIVE") && strongModel.bool("canHoverLIVE"));
        double burstSi = live(weakModel, "HEAVE_POSITIVE").number("burstAccel");

        String strongHover = drive(strong, "force-vel-by-id", 0, 0, 0, DRIVE_DOSE_TICKS,
                "the strong craft told to hover");
        String weakHover = drive(weak, "force-vel-by-id", 0, 0, 0, DRIVE_DOSE_TICKS,
                "the weak craft told to hover");
        requireArranged("the weak craft must have been at its authority while told to hover: "
                + weakHover, Events.number(weakHover, "satEngineSeconds") > 0.0);
        double measuredSi = Events.number(weakHover, "satEngineAccelY") / PhysicsUnits.ACCELERATION;
        // The sink's field is the law at the heights the window spans, not the readout's figure:
        // the readout samples the field at the computer block, and a sinking craft's centre of
        // mass is never at that height. The law's monotony bounds the field the engine took by
        // its values at the window's own top and bottom; the burst figure is authority per mass,
        // height-independent.
        double gentlestSi = burstSi
                - fieldLawAt(Events.number(weakHover, "y0")) / PhysicsUnits.ACCELERATION;
        double hardestSi = burstSi
                - fieldLawAt(Events.number(weakHover, "y1")) / PhysicsUnits.ACCELERATION;
        measured("hover in a raised field", "burstSi=" + burstSi, "measuredSi=" + measuredSi,
                "gentlestSi=" + gentlestSi, "hardestSi=" + hardestSi, strongHover, weakHover);
        assertTrue("told to hover with less heave than weight, the weak craft must sink at what its"
                        + " readout leaves it — between " + gentlestSi + " and " + hardestSi
                        + " m/s², the field the law gives the heights its window spans; it"
                        + " accelerated at " + measuredSi + " m/s². Window: " + weakHover,
                measuredSi >= hardestSi && measuredSi <= gentlestSi);
        // Not a dose-dependent reading: a craft whose heave exceeds its weight cancels the field
        // within one physics step (the deadbeat's demand is inside its authority, TWR > 1 read above),
        // and drive() refuses a window of fewer than two steps — so the last step's vertical speed is
        // the held state however many steps the dose contained. Measured 2026-09-30: ~2e-15.
        assertEquals("the CONTROL — a craft whose heave exceeds its weight — must hold its altitude"
                        + " under the same command in the same field: " + strongHover,
                0.0, Events.number(strongHover, "v1Y"), NO_MOTION_BAND);
    }

    /**
     * The raised field, in standard gravities: the smallest whole multiple at which the seat craft's
     * heave (4.905 MN, measured 2026-09-30) falls below its weight (176 250 kg × 3 × 9.81 m/s² =
     * 5.19 MN) while the decked craft's sustained heave (9.72 MN) still clears its own (8.28 MN).
     */
    private static final double RAISED_FIELD = 3.0;

    // ---- 6. a removed motor lowers live authority -------------------------------------------------

    /**
     * Removing a working motor from an assembled ship lowers its live authority, without
     * re-assembly: the flight computer re-surveys the hull it is standing on and its readout drops.
     *
     * <p>The motor is chosen from the ship's own actuator survey — a working one that pushes
     * forward — and removed from the ship's yard in place. The verdict is a LINK on what the craft
     * publishes: a {@code flight_model_changed} for this craft whose live forward authority
     * ({@code liveSurgeN}, the console's figure) is below the one read before. No rebuild is asked for
     * by name — a model rebuilt on the round before the removal reaches the hull is not an answer, and
     * a production that lowers the figure some other way still passes. The same physics id answers
     * throughout: the ship was never re-built.</p>
     *
     * <p>Contract: this fails if production breaks the contract that the live readout follows the
     * hull as it changes.</p>
     */
    @RedWitness(member = "TileAdvancedFlightComputer#tickFlightModel",
            at = "boolean due = flightModel == null || loadRound || ((hullChanged || liveMoved) && now - lastSurveyTick >= SURVEY_MIN_TICKS);",
            replacedBy = "boolean due = flightModel == null;",
            fails = "with one forward motor gone, the craft's live forward authority must drop below", on = "2026-10-18")
    @Test
    public void removingAWorkingMotorLowersLiveAuthorityWithoutReassembly() throws Exception {
        standInVacuum();
        FixtureSite site = site();
        AssembledCraft craft = assemble(site, "with-pilot-deck", "a decked craft losing a motor");
        command(craft, "force-vel-by-id", 0, 0, 0, "hold it where it was built");

        Reply before = readout(craft, "before the motor is removed");
        long revision = before.longInteger("revision");
        double massBefore = Reply.of(before.object("mass")).number("totalKg");
        double forceBefore = live(before, "SURGE_POSITIVE").number("sustained");
        Reply survey = Reply.of(read("stellurgytest vs actuators " + DIM + " " + craft.physicsId).raw());
        requireArranged("the craft must be surveyable: " + survey, survey.bool("survey"));
        Reply motor = null;
        for (String one : survey.objectArray("actuators")) {
            Reply a = Reply.of(one);
            if (a.has("sustained") && a.has("working") && a.has("forceZ")
                    && a.bool("sustained") && a.bool("working") && a.number("forceZ") > 0.0) {
                motor = a;
                break;
            }
        }
        requireArranged("the craft must carry a working motor that pushes it forward: " + survey,
                motor != null && forceBefore > 0.0);

        long mark = events.mark();
        Reply removed = Reply.of(arrange("stellurgytest fill " + DIM + " " + motor.integer("x") + " "
                + motor.integer("y") + " " + motor.integer("z") + " " + motor.integer("x") + " "
                + motor.integer("y") + " " + motor.integer("z") + " minecraft:air").raw());
        requireArranged("the motor must come out of the ship's yard: " + removed,
                removed.ok() && removed.integer("placed") == 1);
        // THE WAIT IS THE VERDICT: the readout this craft publishes — what its console shows — must
        // come to read less forward authority than before. Not "the model was rebuilt": the computer
        // also rebuilds on a fixed round whatever the hull did, so a link on the next rebuild took one
        // of the untouched hull at six forks on 2026-10-04 (revision 2, still 4 905 000 N).
        String dropped = events.awaitMatching(mark, "flight_model_changed",
                reply -> anyLiveSurgeBelow(reply, craft.durable, forceBefore),
                "for this craft, publishing a live forward authority below " + forceBefore + " N",
                "with one forward motor gone, the craft's live forward authority must drop below the "
                        + forceBefore + " N it had, without re-assembly. Removed: " + motor,
                LINK_BUDGET_TICKS);
        measured("motor removed", "forceBefore=" + forceBefore, "revisionBefore=" + revision,
                "massBefore=" + massBefore, motor, dropped);
    }

    /**
     * Print a scenario's readings on a green run too, so the numbers a band was set from can be read
     * off any run and not only off a red one.
     */
    private static void measured(String what, Object... readings) {
        StringBuilder line = new StringBuilder("[measured] ").append(what);
        for (Object r : readings) {
            line.append(" | ").append(r);
        }
        System.out.println(line);
    }

    /**
     * Whether a {@code flight_model_changed} for this craft published a live sustained forward
     * authority below {@code newtons} — by more than the record's own rendering, six significant
     * figures, so by more than a hundred-thousandth of the figure (a removed motor here is half of it).
     */
    private static boolean anyLiveSurgeBelow(String reply, String durable, double newtons) {
        for (String record : Events.recordsWhere(reply, "ship", durable)) {
            if (newtons - Events.number(record, "liveSurgeN") > newtons * 1e-5) {
                return true;
            }
        }
        return false;
    }

    // ---- 6a. a worn-out motor puts no force into the craft ----------------------------------------

    /**
     * STIMULUS: the climb this scenario commands, in blocks per engine second. Its only job is to ask
     * for more than one physics step at the motors' authority delivers, so the controller works at
     * that authority for several steps (the window reports how many); small, because the craft must
     * be braked back to rest before its motors are worn, and a motorless craft keeps any speed it has.
     */
    private static final double WEAR_CLIMB_COMMAND = 4.0;

    /** EXPERIMENT dose of each climb in this scenario, game ticks: long enough to hold saturated steps. */
    private static final int WEAR_CLIMB_TICKS = 10;

    /** STIMULUS: ticks of a zero-velocity command after the first climb, so the craft is near rest. */
    private static final int WEAR_BRAKE_TICKS = 20;

    /**
     * A motor worn to its last stage puts no force into the craft (ship-flight-model INV-SFM-14): a
     * craft whose every motor is worn out does not accelerate when commanded to climb, where the same
     * craft, unworn, does.
     *
     * <p>The decision lives in three places of the world side — the wear threshold, the survey that
     * keeps a broken device out of LIVE, and the flight computer allocating over LIVE alone — and the
     * kernel never sees wear, so this is a mechanics test: a probe ARRANGES the wear (the stage a
     * motor reaches by use), production does everything after it. EVERY motor is worn, not one: with
     * one of the fixture's two motors left, the remaining motor is off-centre and its clean authority
     * is zero by the solver's own law, so "no force" would be the solver's answer, not this contract's.
     * Here no working motor remains, so zero is what the contract alone predicts.</p>
     *
     * <p>The model is rebuilt on a cadence, not on wear: the verdict waits for this craft's next
     * {@code flight_model_changed} after the wear, and a motor worn mid-flight pushes until then (at most
     * one load round).</p>
     *
     * <p>Run in VACUUM and ZERO gravity, a configuration no player's overworld has, on purpose: the
     * contract is about the motors' force, which neither air nor the field changes, and a craft with no
     * working motor would otherwise fall out of its plot into the terrain between the reads.</p>
     *
     * <p>What it does NOT see: a pilot's key (the climb enters on the computer's probe channel), and what
     * the pilot is shown about the worn motors.</p>
     *
     * Pins INV-SFM-14 (a motor worn to its last stage puts no force into the craft).
     */
    @Pins("INV-SFM-14")
    @RedWitness(member = "ChemicalMotorActuators#working",
            at = "wear.getStage() < wear.getMaxStage()",
            replacedBy = "wear.getStage() <= wear.getMaxStage()",
            fails = "with every motor worn out, nothing may push the craft in any direction", on = "2026-10-18")
    @RedWitness(member = "HullSurvey#collect",
            at = "if (block.isWorking(world, pos, state))",
            replacedBy = "if (block.isWorking(world, pos, state) || state != null)",
            fails = "with every motor worn out, nothing may push the craft in any direction", on = "2026-10-18")
    @RedWitness(member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "scheme.allocate(model.live(), a,",
            replacedBy = "scheme.allocate(model.design(), a,",
            fails = "with every motor worn out, nothing may push the craft in any direction", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "GameTicks.advance(client(), GameTicks.server(), WEAR_BRAKE_TICKS);",
            why = "the brake's duration; the verdict reads acceleration, never position or speed.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String unworn = drive(craft,", why = DRIVE_IS_THE_DOSE)
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String worn = drive(craft,", why = DRIVE_IS_THE_DOSE)
    public void aMotorWornToItsLastStagePutsNoForceIntoTheCraft() throws Exception {
        FixtureSite site = site();
        standInVacuum();
        arrange("ar planet set " + DIM + " gravitationalMultiplier 0");
        Reply planet = Reply.of(read("stellurgytest planet info " + DIM).raw());
        requireArranged("the overworld's field must be off for a motorless craft to stay in its plot: "
                + planet, planet.number("gravity") == 0.0);

        long parkMark = events.mark();
        AssembledCraft craft = assemble(site, "with-advanced-flight-computer",
                "a craft whose motors will be worn out");
        removePad(site, "the worn-motor craft");
        // The drive below demands the solver step this craft's controller, and a controller whose
        // ship is still PARKED is never stepped - the birth park must have been lifted by the
        // computer's own enable before any command can fly. Read from the flag census rather
        // than assumed: a craft whose enabling never happened fails HERE, with its timeline in
        // the message, instead of downstream as a steps:0 window nobody can attribute.
        String parkLift = events.since(parkMark, "ship_physics_flag");
        boolean lifted = false;
        for (String record : Events.recordsWhereAll(parkLift, "vsShip", craft.durable)) {
            if ("true".equals(Events.text(record, "to"))) {
                lifted = true;
                break;
            }
        }
        requireArranged("the assembled craft's birth park must be lifted before the drive (its flag"
                + " timeline: " + Events.tail(parkLift, 5) + ")", lifted);

        String unworn = drive(craft, "force-vel-by-id", 0.0, WEAR_CLIMB_COMMAND, 0.0, WEAR_CLIMB_TICKS,
                "the unworn craft commanded to climb");
        requireArranged("the controller must work at the motors' authority for several steps: " + unworn,
                Events.number(unworn, "saturatedSteps") > 1);
        assertTrue("unworn, the craft's motors must push it up when it is commanded to climb: " + unworn,
                Events.number(unworn, "satEngineAccelY") > NO_MOTION_BAND);

        command(craft, "force-vel-by-id", 0.0, 0.0, 0.0, "brake the worn-motor craft to rest");
        GameTicks.advance(client(), GameTicks.server(), WEAR_BRAKE_TICKS);

        Reply survey = Reply.of(read("stellurgytest vs actuators " + DIM + " " + craft.physicsId).raw());
        requireArranged("the craft's devices must be surveyable: " + survey, survey.bool("survey"));
        int motors = 0;
        for (Reply device : survey.elements("actuators")) {
            if (!device.bool("sustained")) {
                continue;
            }
            String at = DIM + " " + device.integer("x") + " " + device.integer("y") + " " + device.integer("z");
            Reply wear = Reply.of(read("stellurgytest wear get " + at).raw());
            requireArranged("a motor must carry wear: " + wear, wear.bool("registered"));
            Reply worn = Reply.of(arrange("stellurgytest wear set " + at + " " + wear.integer("maxStage")).raw());
            requireArranged("the motor must be worn to its last stage: " + worn,
                    worn.integer("stage") == worn.integer("maxStage"));
            motors++;
        }
        requireArranged("the fixture must carry motors to wear: " + survey, motors > 0);

        long wornMark = events.mark();
        events.awaitRecordWithFields(wornMark, "flight_model_changed",
                "the craft's model must be rebuilt after its motors wore out", AssembledCraft.LINK_BUDGET_TICKS,
                "ship", craft.durable);

        String worn = drive(craft, "force-vel-by-id", 0.0, WEAR_CLIMB_COMMAND, 0.0, WEAR_CLIMB_TICKS,
                "the worn-out craft commanded to climb");
        requireArranged("the controller must report it could not deliver the climb for several steps: "
                + worn, Events.number(worn, "saturatedSteps") > 1);
        double ax = Events.number(worn, "satEngineAccelX");
        double ay = Events.number(worn, "satEngineAccelY");
        double az = Events.number(worn, "satEngineAccelZ");
        assertEquals("with every motor worn out, nothing may push the craft in any direction — " + worn,
                0.0, Math.sqrt(ax * ax + ay * ay + az * az), NO_MOTION_BAND);
    }

    // ---- 6a'. a nuclear nozzle draws on the core column behind it, and on nothing else ------------

    /**
     * N: what one fuelled NERVA-class core gives the nozzle it stands behind, in vacuum — power-bound,
     * {@code 2ηP/v_e} (C10 STAT-30) with the nozzle's η = 0.753 (XE-Prime), a core's P = 1.1·10⁹ W (C10's
     * component table) and the least-force regime of the working fluids the default configuration
     * accepts, hydrogen alone, at v_e = 8 500 m/s through a core at its 2 700 K (STAT-32, STAT-37).
     */
    private static final double ONE_CORE_NOZZLE_FORCE = 2 * 0.753 * 1.1e9 / 8_500.0;

    /**
     * Relative band on a nozzle's force: the survey computes it in double precision from the same
     * declared figures in a handful of operations (≈1e-15). 1e-9 is far outside that and far inside the
     * smallest defect it exists to see — a second core's power counted, which doubles it.
     */
    private static final double NOZZLE_FORCE_PRECISION = 1e-9;

    /**
     * A tier-2 nuclear nozzle draws on the column of cores behind it and on nothing else (C10 STAT-36,
     * STAT-35): built with no fuelled core behind it, it declares no force; with one fuelled core behind
     * it, one core's power-bound force; a fuelled core touching it from the SIDE adds nothing; a second
     * fuelled core further up the column doubles it.
     *
     * <p>The craft is {@code with-advanced-flight-computer} with a nuclear nozzle laid against its
     * hull, a column of two empty cores above the nozzle (its back — the nozzle faces away from the core
     * that touches it from above, so it exhausts down), and one empty core beside it. Each core is then
     * fuelled in turn aboard the ship, through its own slot as a hopper fills it, and the hull survey —
     * what the flight computer builds its model from — is read after each. The survey is computed when it
     * is asked, so no wait stands between a fuelling and its reading.</p>
     *
     * <p>In vacuum ({@link #standInVacuum}) so a nozzle's force is the law's without the pressure term.
     * A mechanics test: probes lay the blocks and fuel the cores; production builds the ship and the
     * survey. It does not see a pilot's key, the flight computer's allocation over the nozzle (the
     * survey is its input), the tier-1 scan's own column rule ({@code NuclearEngineRocketAssemblyTest}),
     * a nozzle laid on its side (whose facing follows the core it touches), or the cores' burn-up — no
     * tier-2 burn spends a core's fuel.</p>
     */
    @Pins({"STAT-36", "STAT-35"})
    @RedWitness(verdict = "STAT-36 a nozzle whose cores hold no fuel declares no force",
            member = "BlockNuclearCore#getThermalPower", at = "core != null && core.isFuelled()",
            replacedBy = "core != null", fails = "STAT-36 a nozzle whose cores hold no fuel declares no force",
            on = "2026-10-18")
    @RedWitness(verdict = "STAT-36 one fuelled core behind the nozzle gives it one core's power",
            member = "ChemicalMotorActuators#addNuclear", at = "BlockPos at = pos.offset(nozzle.getOpposite());",
            replacedBy = "BlockPos at = pos.offset(nozzle);",
            fails = "STAT-36 one fuelled core behind the nozzle gives it one core's power", on = "2026-10-18")
    @RedWitness(verdict = "STAT-36 a fuelled core touching the nozzle from the side feeds it nothing",
            member = "ChemicalMotorActuators#addNuclear", at = "at = at.offset(nozzle.getOpposite());",
            replacedBy = "at = at.east().down();",
            fails = "STAT-36 a fuelled core touching the nozzle from the side feeds it nothing", on = "2026-10-18")
    @RedWitness(verdict = "STAT-36 the whole column of cores behind the nozzle feeds it",
            member = "ChemicalMotorActuators#addNuclear", at = "at = at.offset(nozzle.getOpposite());",
            replacedBy = "at = pos;",
            fails = "STAT-36 the whole column of cores behind the nozzle feeds it", on = "2026-10-18")
    @Test
    public void aNuclearNozzleDrawsOnTheCoreColumnBehindItAndOnNothingElse() throws Exception {
        standInVacuum();
        FixtureSite site = site();
        Reply fixture = lay(site, "with-advanced-flight-computer", "a craft with a nuclear nozzle laid on");
        int[] computerAt = fixture.requireBlockPos("flightComputer");
        // The nozzle hangs off the lowest fuel tank of the middle column, on the side away from the
        // assembler: a cell the fixture leaves empty, welded to the hull by that tank.
        int[] tank = null;
        int[][] tanks = fixture.blockPosArray("fuelTanks");
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        for (int[] t : tanks) {
            minX = Math.min(minX, t[0]);
            maxX = Math.max(maxX, t[0]);
        }
        for (int[] t : tanks) {
            if (2 * t[0] == minX + maxX && (tank == null || t[1] < tank[1])) {
                tank = t;
            }
        }
        requireArranged("the fixture must lay a middle column of fuel tanks: " + fixture, tank != null);
        int[] nozzle = {tank[0], tank[1], tank[2] + 1};
        int[] behind = {nozzle[0], nozzle[1] + 1, nozzle[2]};
        int[] further = {nozzle[0], nozzle[1] + 2, nozzle[2]};
        int[] beside = {nozzle[0] + 1, nozzle[1], nozzle[2]};
        laid(nozzle, "stellurgy:nuclearrocketmotor");
        laid(behind, "stellurgy:nuclearcore");
        laid(further, "stellurgy:nuclearcore");
        laid(beside, "stellurgy:nuclearcore");

        AssembledCraft craft = assembleLaid(site, fixture, "a craft with a nuclear nozzle laid on");
        int[] nozzleAboard = aboard(craft, computerAt, nozzle);

        double none = nozzleForce(craft, nozzleAboard);
        fuel(craft, aboard(craft, computerAt, behind));
        double oneBehind = nozzleForce(craft, nozzleAboard);
        fuel(craft, aboard(craft, computerAt, beside));
        double withSideCore = nozzleForce(craft, nozzleAboard);
        fuel(craft, aboard(craft, computerAt, further));
        double wholeColumn = nozzleForce(craft, nozzleAboard);
        measured("nuclear nozzle", "none=" + none, "oneBehind=" + oneBehind, "withSideCore=" + withSideCore,
                "wholeColumn=" + wholeColumn, "expected one core=" + ONE_CORE_NOZZLE_FORCE);

        assertEquals("STAT-36 a nozzle whose cores hold no fuel declares no force", 0.0, none, 0.0);
        assertEquals("STAT-36 one fuelled core behind the nozzle gives it one core's power",
                ONE_CORE_NOZZLE_FORCE, oneBehind, ONE_CORE_NOZZLE_FORCE * NOZZLE_FORCE_PRECISION);
        assertEquals("STAT-36 a fuelled core touching the nozzle from the side feeds it nothing",
                oneBehind, withSideCore, ONE_CORE_NOZZLE_FORCE * NOZZLE_FORCE_PRECISION);
        assertEquals("STAT-36 the whole column of cores behind the nozzle feeds it",
                2 * ONE_CORE_NOZZLE_FORCE, wholeColumn, ONE_CORE_NOZZLE_FORCE * NOZZLE_FORCE_PRECISION);
    }

    /**
     * A sideways motor pushes toward what feeds it (C10 STAT-36 for the nuclear nozzle; a motor's nozzle
     * points away from its tank or core, as it is drawn): a chemical motor beside its fuel tank declares a
     * force toward the tank, for two horizontal facings, and a nuclear nozzle beside a fuelled core declares
     * one core's power-bound force toward the core.
     *
     * <p>The chemical motors are {@code with-advanced-flight-computer}'s own: one standing east of the
     * east tank column (its tank to the west) and one standing south of that column (its tank to the
     * north). Each motor's facing follows the tank beside it ({@code BlockRocketMotor#getActualState}),
     * so the build alone turns them sideways. The nuclear pair is laid on: a core south of the middle
     * column's lowest tank, and the nozzle south of the core, touching no other core — so the core is
     * what turns it. The core is fuelled aboard, through its own slot, and the hull survey is read once
     * after: the survey is computed when it is asked.</p>
     *
     * <p>In vacuum ({@link #standInVacuum}), so a force is the law's without the pressure term. A
     * mechanics test: probes lay blocks and fuel the core, production builds the ship and the survey. It
     * does not see a pilot's key, what the model on screen looks like (the force is held to the side the
     * blockstates draw the nozzle on by reading, not by a frame), or a sideways nozzle fed by a column of
     * more than one core.</p>
     */
    @Pins("STAT-36")
    @RedWitness(verdict = "a sideways chemical motor pushes toward the tank beside it",
            member = "ChemicalMotorActuators#facing",
            at = "return facing.getAxis() == EnumFacing.Axis.Y ? facing : facing.getOpposite();",
            replacedBy = "return facing;",
            fails = "a sideways chemical motor pushes toward the tank beside it", on = "2026-10-19")
    @RedWitness(verdict = "STAT-36 a sideways nuclear nozzle draws on the fuelled core beside it",
            member = "ChemicalMotorActuators#addNuclear", at = "BlockPos at = pos.offset(nozzle.getOpposite());",
            replacedBy = "BlockPos at = pos.offset(nozzle);",
            fails = "STAT-36 a sideways nuclear nozzle draws on the fuelled core beside it", on = "2026-10-19")
    @Test
    public void aSidewaysMotorPushesTowardTheTankOrCoreThatFeedsIt() throws Exception {
        standInVacuum();
        FixtureSite site = site();
        Reply fixture = lay(site, "with-advanced-flight-computer", "a craft with sideways motors");
        int[] computerAt = fixture.requireBlockPos("flightComputer");
        int[][] tanks = fixture.blockPosArray("fuelTanks");
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        for (int[] t : tanks) {
            minX = Math.min(minX, t[0]);
            maxX = Math.max(maxX, t[0]);
        }
        int[] eastTank = null;
        int[] middleTank = null;
        for (int[] t : tanks) {
            if (t[0] == maxX && (eastTank == null || t[1] < eastTank[1])) {
                eastTank = t;
            }
            if (2 * t[0] == minX + maxX && (middleTank == null || t[1] < middleTank[1])) {
                middleTank = t;
            }
        }
        requireArranged("the fixture must lay an east and a middle column of fuel tanks: " + fixture,
                eastTank != null && middleTank != null && maxX > minX);
        int[] eastMotor = {eastTank[0] + 1, eastTank[1], eastTank[2]};
        int[] southMotor = {eastTank[0], eastTank[1], eastTank[2] + 1};
        int[] core = {middleTank[0], middleTank[1], middleTank[2] + 1};
        int[] nozzle = {middleTank[0], middleTank[1], middleTank[2] + 2};
        laid(core, "stellurgy:nuclearcore");
        laid(nozzle, "stellurgy:nuclearrocketmotor");

        AssembledCraft craft = assembleLaid(site, fixture, "a craft with sideways motors");
        fuel(craft, aboard(craft, computerAt, core));
        Reply survey = read("stellurgytest vs actuators " + DIM + " " + craft.physicsId);
        requireArranged("the craft must be surveyable: " + survey, survey.bool("survey"));
        // Each lookup refuses an address no device stands at, so a fixture whose motors moved fails here.
        double[] east = forceOf(survey, aboard(craft, computerAt, eastMotor));
        double[] south = forceOf(survey, aboard(craft, computerAt, southMotor));
        double[] nuclear = forceOf(survey, aboard(craft, computerAt, nozzle));
        measured("sideways motors", "east=" + java.util.Arrays.toString(east),
                "south=" + java.util.Arrays.toString(south), "nuclear=" + java.util.Arrays.toString(nuclear));

        requireArranged("the two chemical motors must declare a force: " + survey,
                magnitude(east) > 0 && magnitude(south) > 0);
        assertEquals("a sideways chemical motor pushes toward the tank beside it - the motor east of its tank"
                + " pushes west: " + java.util.Arrays.toString(east), -1.0, east[0] / magnitude(east),
                NOZZLE_FORCE_PRECISION);
        assertEquals("a sideways chemical motor pushes toward the tank beside it - the motor south of its tank"
                + " pushes north: " + java.util.Arrays.toString(south), -1.0, south[2] / magnitude(south),
                NOZZLE_FORCE_PRECISION);
        assertEquals("STAT-36 a sideways nuclear nozzle draws on the fuelled core beside it, and pushes toward"
                + " it: " + java.util.Arrays.toString(nuclear), -ONE_CORE_NOZZLE_FORCE, nuclear[2],
                ONE_CORE_NOZZLE_FORCE * NOZZLE_FORCE_PRECISION);
    }

    /** The force vector the hull survey declares for the device aboard at {@code at}, N. */
    private static double[] forceOf(Reply survey, int[] at) {
        Reply device = survey.elementWhereAll("actuators", "x", String.valueOf(at[0]),
                "y", String.valueOf(at[1]), "z", String.valueOf(at[2]));
        return new double[]{device.number("forceX"), device.number("forceY"), device.number("forceZ")};
    }

    private static double magnitude(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    /** Lay {@code block} at the world cell {@code at}, before assembly, and require it stands there. */
    private void laid(int[] at, String block) throws Exception {
        Reply r = arrange("stellurgytest place " + DIM + " " + at[0] + " " + at[1] + " " + at[2] + " " + block);
        requireArranged("the " + block + " must be laid at " + java.util.Arrays.toString(at) + ": " + r,
                r.ok() && r.bool("placed"));
    }

    /**
     * Where the world cell {@code laid} went aboard: the craft moved as one body, so its offset from the
     * flight computer it was laid beside is its offset from the computer's address aboard.
     */
    private static int[] aboard(AssembledCraft craft, int[] computerAt, int[] laid) {
        return new int[]{craft.afcX + laid[0] - computerAt[0], craft.afcY + laid[1] - computerAt[1],
                craft.afcZ + laid[2] - computerAt[2]};
    }

    /** One fuel element into the core aboard at {@code core}, through its own slot. */
    private void fuel(AssembledCraft craft, int[] core) throws Exception {
        Reply r = arrange("stellurgytest vs stow " + DIM + " " + core[0] + " " + core[1] + " " + core[2]
                + " stellurgy:nuclearFuelElement 1");
        requireArranged("a fuel element must go into the core aboard at " + java.util.Arrays.toString(core)
                + ": " + r, r.ok() && r.integer("stowed") == 1);
    }

    /** The force the hull survey declares for the nozzle aboard at {@code nozzle}, N. */
    private double nozzleForce(AssembledCraft craft, int[] nozzle) throws Exception {
        Reply survey = read("stellurgytest vs actuators " + DIM + " " + craft.physicsId);
        requireArranged("the craft must be surveyable: " + survey, survey.bool("survey"));
        Reply device = survey.elementWhereAll("actuators", "x", String.valueOf(nozzle[0]),
                "y", String.valueOf(nozzle[1]), "z", String.valueOf(nozzle[2]));
        double fx = device.number("forceX");
        double fy = device.number("forceY");
        double fz = device.number("forceZ");
        return Math.sqrt(fx * fx + fy * fy + fz * fz);
    }

    // ---- 6b. an idle craft gives its wheel back ---------------------------------------------------

    /**
     * How long the window between the two wheel reads is, in server ticks. Any decrease is the
     * verdict, so the window only has to hold at least one physics step; a slower box gives fewer
     * steps and a smaller drop, never a different sign.
     */
    private static final int UNLOAD_WINDOW_TICKS = 20;

    /**
     * The yaw momentum the wheel is built holding, N·m·s, about the ship's vertical: a round number
     * well inside the fixture wheel's capacity — measured 2026-10-05 as 0.0588 of it, so the capacity
     * is 1.7 MN·m·s.
     */
    private static final double WOUND_YAW_MOMENTUM = 100_000.0;

    /**
     * A craft whose reaction wheel holds momentum, left holding station with nothing else asked of
     * it, gives that momentum back: its thrusters unload the wheel. The wheel is built already wound —
     * its stored momentum set through the wheel's own setter before assembly, the state a saved world
     * brings back — and holding station asks the wheel for nothing, so the only thing in the window that
     * can empty it is what the flight computer's allocation does with a wheel the command leaves
     * idle.
     *
     * <p>A WINDOW of two reads of the computer's own wheel figure, and the verdict names both: the
     * fullest wheel aboard holds less at the second read than at the first.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a craft at rest gives its wheels
     * back their momentum.</p>
     *
     * Pins INV-SFM-11 (a wheel the command leaves idle is given back its momentum).
     */
    @Pins("INV-SFM-11")
    @RedWitness(member = "CleanAxisScheme#allocate",
            at = "desaturate(capability, u, momentum, dt);",
            replacedBy = "",
            fails = "an idle craft must give its wheel back", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advance(client(), GameTicks.server(), UNLOAD_WINDOW_TICKS);",
            why = "the fill is a value that converges; two reads, and the verdict names both.")
    public void anIdleCraftGivesItsWheelBack() throws Exception {
        standInVacuum();
        FixtureSite site = site();
        Reply fixture = lay(site, "with-pilot-deck", "a decked craft with a wound wheel");
        int[] wheel = fixture.intArray("wheelPos");
        requireArranged("the fixture must say where its wheel stands: " + fixture,
                wheel != null && wheel.length == 3);
        String wound = arrange("stellurgytest arrange wheel-momentum " + site.dim + " " + wheel[0] + " " + wheel[1]
                + " " + wheel[2] + " Y " + WOUND_YAW_MOMENTUM).raw();
        AssembledCraft craft = assembleLaid(site, fixture, "a decked craft with a wound wheel");
        command(craft, "force-vel-by-id", 0, 0, 0, "hold it where it was built");
        removePad(site, "a craft left in free air");

        Reply model = readout(craft, "the craft built with a wound wheel");
        Reply yaw = Reply.of(Reply.of(model.object("directions")).object("YAW_POSITIVE"));
        double sustainedYaw = Reply.of(yaw.object("live")).number("sustained");
        requireArranged("the craft must be able to turn about yaw with its thrusters alone, or nothing "
                + "aboard can cancel an unwinding wheel: " + yaw, sustainedYaw > 0.0);

        double first = wheelFill(craft);
        requireArranged("the wheel must hold momentum once the craft is built (wound: " + wound
                + ")", first > 0.0);
        GameTicks.advance(client(), GameTicks.server(), UNLOAD_WINDOW_TICKS);
        double second = wheelFill(craft);
        measured("idle wheel", "first=" + first, "second=" + second, "sustainedYaw=" + sustainedYaw);
        assertTrue("an idle craft must give its wheel back: the fullest wheel aboard read " + first
                        + " of its capacity, and " + UNLOAD_WINDOW_TICKS + " ticks later " + second,
                second < first);
    }

    // ---- 6b'. a spent wheel does not turn the craft ----------------------------------------------

    /**
     * Iron blocks stowed for the overloaded drive: sixty-four, 320 tonnes against the 282-tonne decked
     * craft — the load at which {@link #theSameShipCarryingCargoAcceleratesLessByItsMassRatio} measured,
     * 2026-09-30, the scheme scaling the whole command down and the craft sinking while it surged, so
     * that holding height asks for more than the hull can hold.
     */
    private static final int OVERLOAD_BLOCKS = 64;

    /**
     * EXPERIMENT: the ticks the overloaded craft is driven for. Measured 2026-10-07 from the fixture's
     * open-air height: its wheel reads full by tick 10, and the sinking craft meets the ground after
     * tick 40 — a drive past that measures the impact, not the allocation.
     */
    private static final int OVERLOAD_DOSE_TICKS = 35;

    /** EXPERIMENT: the ticks between two reads of the wheel during the drive. */
    private static final int WHEEL_SAMPLE_TICKS = 5;

    /**
     * The angular speed, radians per engine second, under which a craft has not turned. The tumble
     * this guards against reached 1.7 (measured 2026-09-30); fixed before the first run.
     */
    private static final double NOT_TURNING = 0.1;

    /**
     * How little a wheel's fill may move between the drive's last two reads, of its capacity, for it
     * to count as spent: it has stopped taking momentum while the command still asks for more. Not a
     * fill level — a spent wheel stops short of full by up to one step's share of the burst, which
     * for this craft is about 2% (measured 2026-10-07: 0.979 at every read from tick 15 on).
     */
    private static final double SPENT_DRIFT = 1.0e-6;

    /**
     * A craft asked for more than it can hold, for longer than its wheel can lend, does not turn
     * under a command that asks for no turn. A burst recipe is balanced only as a whole — its
     * off-centre engines fire because the wheel nulls their moment — so once the wheel is spent the
     * allocation must stop using that recipe rather than keep its engines and lose its wheel.
     *
     * <p>The overloaded laden craft is driven forward; the wheel is read during the drive, and the
     * premise is that it was spent at some point. The verdict is the largest angular speed the solver
     * carried at any physics step of the drive.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a spent wheel never leaves a
     * straight command turning the craft.</p>
     *
     * Pins INV-SFM-12 (the craft does not turn under a straight push).
     */
    @Pins("INV-SFM-12")
    @RedWitness(member = "CleanAxisScheme#allocate",
            at = "recipe = burstIfItCanDeliver(capability, direction, recipe, amount, u, live);",
            replacedBy = "recipe = capability.recipe(direction, Endurance.BURST);",
            fails = "a craft whose wheel was spent must not turn", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "for (int t = 0; t < OVERLOAD_DOSE_TICKS; t += WHEEL_SAMPLE_TICKS) {",
            why = "the drive is the dose; the wheel is read along it because \"was it spent\" is a question about"
                    + " how its fill moved over the drive, which no single read can answer.")
    public void aCraftWhoseWheelIsSpentDoesNotTurnUnderAStraightCommand() throws Exception {
        standInVacuum();
        FixtureSite site = site();
        Reply fixture = lay(site, "with-pilot-deck-and-hold", "an overloaded decked craft");
        int[] hold = fixture.intArray("holdFromFlightComputer");
        requireArranged("the fixture must say where its hold stands: " + fixture,
                hold != null && hold.length == 3);
        AssembledCraft craft = assembleLaid(site, fixture, "an overloaded decked craft");
        command(craft, "force-vel-by-id", 0, 0, 0, "hold it where it was built");
        removePad(site, "a craft driven in free air");

        double emptyKg = Reply.of(readout(craft, "the empty craft").object("mass")).number("totalKg");
        long stowMark = events.mark();
        Reply stow = Reply.of(arrange("stellurgytest vs stow " + DIM + " " + (craft.afcX + hold[0])
                + " " + (craft.afcY + hold[1]) + " " + (craft.afcZ + hold[2])
                + " minecraft:iron_block " + OVERLOAD_BLOCKS).raw());
        requireArranged("the cargo must go into the hold: " + stow,
                stow.bool("inventory") && stow.integer("stowed") == OVERLOAD_BLOCKS);
        events.awaitMatching(stowMark, "flight_model_changed",
                reply -> anyHeavier(reply, craft.durable, emptyKg),
                "for this craft, solved for more than the empty " + emptyKg + " kg",
                "the flight computer must weigh the cargo before the drive", LINK_BUDGET_TICKS);

        ServerWindow window = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM,
                craft.afcX, craft.afcY, craft.afcZ);
        command(craft, "force-vel-by-id", 0, 0, SURGE_COMMAND, "the overloaded craft driven forward");
        double previous = Double.NaN;
        double fill = Double.NaN;
        StringBuilder trace = new StringBuilder();
        for (int t = 0; t < OVERLOAD_DOSE_TICKS; t += WHEEL_SAMPLE_TICKS) {
            GameTicks.advance(client(), GameTicks.server(), WHEEL_SAMPLE_TICKS);
            previous = fill;
            fill = wheelFill(craft);
            ShipInfo at = ShipInfo.byId(c -> read(c).raw(), DIM, craft.physicsId);
            trace.append('[').append(t + WHEEL_SAMPLE_TICKS).append(" fill=").append(fill)
                    .append(" y=").append(at.y).append("] ");
        }
        long closeMark = events.mark();
        window.close();
        String reply = events.since(closeMark, "physics_step_window");
        List<String> records = Events.records(reply);
        requireArranged("closing the window must write exactly its one record: " + reply,
                records.size() == 1);
        Events.assertInstrumentRan(reply, "server_flight_controller_physics_step",
                "the controller's own steps are what the window reads");
        String record = records.get(0);
        double turning = Events.number(record, "maxAngularSpeed");
        measured("spent wheel", "lastFill=" + fill, "maxAngularSpeed=" + turning, trace, record);
        requireArranged("the drive must spend the wheel, or the allocation was never asked what to do"
                        + " without it — its fill must stop moving while the command still asks for more"
                        + " (last two reads " + previous + ", " + fill + "; saturated steps "
                        + Events.number(record, "saturatedSteps") + " of " + Events.number(record, "steps")
                        + "): " + trace,
                fill > 0.0 && Math.abs(fill - previous) <= SPENT_DRIFT
                        && Events.number(record, "saturatedSteps") > Events.number(record, "steps") / 2);
        assertTrue("a craft whose wheel was spent must not turn under a command that asks for no turn:"
                        + " it reached " + turning + " rad/s. Wheel along the drive: " + trace
                        + " Window: " + record,
                turning < NOT_TURNING);
    }

    // ---- 6c. the drive weighs the hull ----------------------------------------------------------

    /**
     * How tall the jump-drive craft stands, in blocks of headroom to clear: its generator rises
     * above the hull the other fixtures stop at, and the milestone that builds the same craft clears
     * twenty.
     */
    private static final int JUMP_CRAFT_HEADROOM = 20;

    /**
     * The jump drive is forecast to carry a lighter hull faster, by exactly the ratio of the two
     * masses: a motor is taken off the milestone's own jump craft, the drive is untouched, and the
     * speed the pilot is shown rises as the hull's mass falls.
     *
     * <p>The masses are read from the flight model's readout, which weighs the hull by its own survey
     * and not through the drive — so a drive that ignored the hull, or weighed every craft the same,
     * would show the same speed at two different masses and fail here. The link is on the model
     * rebuilt LIGHTER, which is when the readout's mass is the hull without the motor.</p>
     *
     * <p>The tolerance is the two rounding steps between the quantities: a speed is a whole number of
     * blocks per tick, and a recorded mass carries six significant figures.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a jump's speed is set by the mass
     * of the hull it carries.</p>
     */
    @RedWitness(member = "ShipMassProvider#massOf",
            at = "return OptionalLong.of(Math.max(1L, Math.round(frame.getTotalMass())));",
            replacedBy = "return OptionalLong.of(DriveTuning.BASELINE_SHIP_MASS);",
            fails = "a lighter hull must be forecast faster by its mass ratio", on = "2026-10-18")
    @Test
    public void theDriveForecastsALighterHullFasterByItsMassRatio() throws Exception {
        FixtureSite site = site();
        Reply fixture = layWithHeadroom(site, "with-jump-drive", JUMP_CRAFT_HEADROOM,
                "the milestone's jump craft");
        AssembledCraft craft = assembleLaid(site, fixture, "the milestone's jump craft");
        command(craft, "force-vel-by-id", 0, 0, 0, "hold it where it was built");
        String where = DIM + " " + craft.afcX + " " + craft.afcY + " " + craft.afcZ;

        DriveInfo before = DriveInfo.at(c -> arrange(c).raw(), where);
        requireArranged("the craft must carry a drive that forecasts a speed: " + before,
                before.drivePower > 0L && before.speedBlocksPerTick > 0L);
        Reply model = readout(craft, "the jump craft with every motor");
        double massBefore = Reply.of(model.object("mass")).number("totalKg");
        Reply survey = Reply.of(read("stellurgytest vs actuators " + DIM + " " + craft.physicsId).raw());
        Reply motor = null;
        for (String one : survey.objectArray("actuators")) {
            Reply a = Reply.of(one);
            // the producer always writes `sustained` and `working` on every actuator it lists.
            if (a.bool("sustained") && a.bool("working")) {
                motor = a;
                break;
            }
        }
        requireArranged("the craft must carry a working motor to take off: " + survey, motor != null);

        long mark = events.mark();
        Reply removed = Reply.of(arrange("stellurgytest fill " + DIM + " " + motor.integer("x") + " "
                + motor.integer("y") + " " + motor.integer("z") + " " + motor.integer("x") + " "
                + motor.integer("y") + " " + motor.integer("z") + " minecraft:air").raw());
        requireArranged("the motor must come out of the ship's yard: " + removed,
                removed.ok() && removed.integer("placed") == 1);
        String lighter = events.awaitMatching(mark, "flight_model_changed",
                reply -> anyLighter(reply, craft.durable, massBefore),
                "for this craft, solved for less than the " + massBefore + " kg it weighed",
                "the craft's model must be rebuilt for the hull without the motor",
                LINK_BUDGET_TICKS);
        double massAfter = Double.NaN;
        for (String record : Events.recordsWhere(lighter, "ship", craft.durable)) {
            double kg = Events.number(record, "totalKg");
            if (massBefore - kg > massBefore * 1e-5) {
                massAfter = kg; // the last lighter model is the one the drive is read against
            }
        }
        DriveInfo after = DriveInfo.at(c -> arrange(c).raw(), where);
        requireArranged("taking off a motor must leave the drive as it was: " + before + " / " + after,
                after.drivePower == before.drivePower);

        measured("drive and hull", "massBefore=" + massBefore, "massAfter=" + massAfter,
                "speedBefore=" + before.speedBlocksPerTick, "speedAfter=" + after.speedBlocksPerTick,
                "drivePower=" + before.drivePower);
        double speedRatio = after.speedBlocksPerTick / (double) before.speedBlocksPerTick;
        double massRatio = massBefore / massAfter;
        double tolerance = 2.0e-5 + 2.0 / before.speedBlocksPerTick;
        assertEquals("a lighter hull must be forecast faster by its mass ratio: " + massBefore + " kg at "
                        + before.speedBlocksPerTick + " blocks/tick, " + massAfter + " kg at "
                        + after.speedBlocksPerTick, massRatio, speedRatio, tolerance * massRatio);
    }

    /**
     * Whether a {@code flight_model_changed} for this craft was solved for less than {@code kg} — by
     * more than the record's six significant figures can blur.
     */
    private static boolean anyLighter(String reply, String durable, double kg) {
        for (String record : Events.recordsWhere(reply, "ship", durable)) {
            if (kg - Events.number(record, "totalKg") > kg * 1e-5) {
                return true;
            }
        }
        return false;
    }

    /** How full the fullest wheel aboard is, 0 to 1, as the craft's flight computer reports it. */
    private double wheelFill(AssembledCraft craft) throws Exception {
        Reply r = Reply.of(read("stellurgytest vs flight-model-by-id " + DIM + " " + craft.physicsId).raw());
        requireArranged("the craft's flight computer must answer for its wheels: " + r,
                r.bool("found") && r.has("wheelFill"));
        return r.number("wheelFill");
    }

    // ---- 6d. one publication per unit across the physics thread ------------------------------------

    /**
     * LINK: the deadline of the staged step's verdict. The record is written at the entry of the
     * SECOND physics step after the window opens, and the physics clock steps a loaded ship at its
     * own wall rate — the drop family's span waits measure about 400 game ticks per physics second
     * (three physics seconds waited on 1 200), so two steps is under ten game ticks. A hundred is
     * ten times that, so an expiry means the solver never stepped this craft at all, never that it
     * stepped it slowly.
     */
    private static final int STEP_PAIR_LINK_TICKS = 100;

    /**
     * The share of one step of gravity that the staged step's fall must reach, for the step to count
     * as flying the command it captured. Green is the WHOLE step: the captured released command
     * holds no velocity, so a step flying it applies no linear force and the craft falls exactly one
     * step of gravity. The staged hover, flown instead by a step that re-read its reference, is held:
     * a hover-capable craft (the assembler's own first-press gate) delivers at least its weight, so
     * its velocity change is at worst zero. Half separates an exact whole from an exact nothing with
     * room on neither side for integrator rounding.
     */
    private static final double FREE_FALL_SHARE = 0.5;

    /**
     * INV-SFM-15's read-once half: a physics step flies the command it captured at its top, whole —
     * a publication staged under it MID-STEP changes nothing the step flies.
     *
     * <p>The seam: a test mixin inside the controller, between its capture of the command and its
     * first use of it, publishes one hover command over the computer's own reference — the
     * publication a loaded box lands there only by luck, placed on purpose. The scenario stands the
     * craft in vacuum, takes the pad out from under it and leaves Flight Assist off, so the standing
     * command is the RELEASED one (an attitude to hold, no velocity): a step flying it applies no
     * linear force and the craft falls a full step of gravity, while a step flying the staged hover
     * is held to zero or better. The verdict is the velocity change across the staged step, read off
     * the solver's own entries into the staged step and the one after it — a LINK on the window's
     * record, not a budget.</p>
     *
     * <p>Three controls hold the verdict's meaning open: the computer's own release branch must have
     * run for this craft ({@code unmanned_mode}, production's verdict, not the flag a probe set);
     * the command standing at the staged step's capture must have asked for something (a step with
     * nothing to fly cannot show which command it flew — the record says which); and the staged step
     * must not be entered while rising (a rise is a bounce, and a bounce's reversal is the collider's
     * answer, not the command's — a craft held by anything fails the verdict itself, which demands
     * half a step of gravity). What this does not cover: the probe channel (which outranks the
     * pilot's — a different reader), and the flight model's own publication (INV-SFM-16's, below).</p>
     */
    @Pins("INV-SFM-15")
    @RedWitness(member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "double[] vCmd = flying.velocity();",
            replacedBy = "double[] vCmd = (probeCommand != null ? probeCommand : flightCommand).velocity();",
            fails = "INV-SFM-15: the staged step must fly the command it captured at its top", on = "2026-12-20")
    @Test
    public void aPhysicsStepFliesTheCommandItReadAtItsTop() throws Exception {
        String what = "a physics step flying the command it read at its top";
        standInVacuum();
        FixtureSite site = site();
        AssembledCraft craft = assemble(site, "with-pilot-deck", what);
        Reply assist = arrange("stellurgytest vs fa-by-id " + DIM + " " + craft.physicsId + " false");
        requireArranged(what + " — Flight Assist must be off, so the standing command is the released"
                + " one: " + assist, assist.boolOr("afcResolved", false) && !assist.bool("flightAssist"));
        String modes = events.since(scenarioMark, "unmanned_mode");
        requireArranged(what + " — the computer's own verdict must say the RELEASED branch is what"
                        + " publishes its command: " + modes,
                Events.anyRecordHasAll(modes, "mode", "released",
                        "afcX", String.valueOf(craft.afcX), "afcY", String.valueOf(craft.afcY),
                        "afcZ", String.valueOf(craft.afcZ)));
        removePad(site, what);
        long mark = events.mark();
        ServerWindow window = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.MidStepPublicationWindow",
                DIM, craft.afcX, craft.afcY, craft.afcZ);
        String verdict;
        try {
            verdict = events.awaitRecordWithFields(mark, "mid_step_publication",
                    what + " — the staged step's verdict must be written", STEP_PAIR_LINK_TICKS,
                    "afcX", String.valueOf(craft.afcX), "afcY", String.valueOf(craft.afcY),
                    "afcZ", String.valueOf(craft.afcZ), "state", "measured");
        } finally {
            window.close();
        }
        Events.assertInstrumentRan(events.since(mark, "mid_step_publication"),
                "server_flight_controller_mid_step_stage",
                what + " — the staging point between the capture and the use must have run");
        double g = PhysicsUnits.ENGINE_GRAVITY;
        double dt = Events.number(verdict, "dtArmed");
        double dvY = Events.number(verdict, "dvY");
        double entryVy = Events.number(verdict, "v0Y");
        requireArranged(what + " — the command standing at the staged step's capture must have asked"
                + " for something, or the step cannot show which command it flew: " + verdict,
                "asked".equals(Events.text(verdict, "standing")));
        requireArranged(what + " — the staged step must not be entered while rising, at " + entryVy
                + " blocks a second: a rise is a bounce, and a bounce's reversal is the collider's"
                + " answer, not the command's: " + verdict,
                entryVy <= 0.0);
        measured(what, "fell=" + dvY, "dt=" + dt, "gravityStep=" + (-g * dt),
                "entryVy=" + entryVy, "standing=" + Events.text(verdict, "standing"));
        assertTrue("INV-SFM-15: the staged step must fly the command it captured at its top — the"
                        + " released command holds no velocity, so a craft flying it falls a full step of"
                        + " gravity (" + (-g * dt) + "), and it fell " + dvY + ": " + verdict,
                dvY <= -FREE_FALL_SHARE * g * dt);
    }

    /**
     * INV-SFM-16: every wheel the published flight model lists has its seed landed BEFORE the
     * publication — the order that keeps a physics step's booking from ever meeting a wheel's
     * seeding on the same wheel.
     *
     * <p>The seam: a test mixin at the model's publication itself (the write of the solved model
     * into the computer's published reference, inside {@code rebuildFlightModel}, which the seeding
     * stretch must have finished before), counting the model's momentum-storing actuators against
     * the seeded set. The scenario lays the wheel-only hull — one reaction wheel, no motor — and
     * opens the window before the ship exists, so the record is the FIRST publication: the moment a
     * freshly built craft's wheel enters its model, seeded and listed together. The window watches
     * the dimension, not an address, because the computer's address aboard its ship is the ship's
     * own subspace one, not knowable before the ship spawns; the record carries it, and the await
     * ties it to the craft the same assembly's first {@code flight_model_changed} resolved — which
     * rides the very publication the record rides. The wheel-only hull cannot hover, so the
     * assembler warns on the first press and builds on the second — the instrument's own two-press
     * path, as a player builds one.</p>
     *
     * <p>The verdict is a LINK on the window's record, waited on the first-model deadline, and the
     * wheel-only hull's own ONE wheel — three axis devices at one address — is the vacuity guard: a
     * verdict listing wheels at any other number of addresses is about no wheel of this scenario.
     * Nothing here needs the air: the craft stays on its pad, and no motion is measured. What this
     * does not cover: later publications (load rounds and hull changes re-list an already seeded
     * wheel, and a wheel ADDED to a flying craft is a hull-change survey the same seam would read),
     * and the booking side's own discipline (a step booking a wheel absent from its model — the
     * invariant's other half, which no production change today performs).</p>
     */
    @Pins("INV-SFM-16")
    @RedWitness(member = "TileAdvancedFlightComputer#rebuildFlightModel",
            at = "reconcileWheel(a.id());",
            replacedBy = "",
            fails = "INV-SFM-16: every wheel the published model lists must have its seed landed before the publication",
            on = "2026-12-20")
    @Test
    public void aWheelIsSeededBeforeTheModelListingItIsPublished() throws Exception {
        String what = "a wheel seeded before the model listing it is published";
        FixtureSite site = site();
        Reply fixture = lay(site, "wheel-only-hull", what);
        long mark = events.mark();
        ServerWindow window = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.WheelSeedPublicationWindow", DIM);
        AssembledCraft craft;
        String verdict;
        try {
            craft = assembleLaid(site, fixture, what);
            verdict = events.awaitRecordWithFields(mark, "wheel_seed_publication",
                    what + " — the first publication's seed verdict must be written", LINK_BUDGET_TICKS,
                    "afcX", String.valueOf(craft.afcX), "afcY", String.valueOf(craft.afcY),
                    "afcZ", String.valueOf(craft.afcZ), "state", "published");
        } finally {
            window.close();
        }
        Events.assertInstrumentRan(events.since(mark, "wheel_seed_publication"),
                "server_flight_model_wheel_seed",
                what + " — the publication point the seed verdict is read at must have run");
        java.util.Set<String> aboard = new java.util.TreeSet<>();
        for (String entry : Events.text(verdict, "wheels").split(";")) {
            String[] at = entry.split(",");
            aboard.add(at[0] + "," + at[1] + "," + at[2]);
        }
        requireArranged(what + " — the wheel-only hull carries exactly one wheel (three axis"
                + " devices at one address), so a verdict listing wheels at " + aboard.size()
                + " addresses is about no wheel of this scenario: " + verdict,
                aboard.size() == 1);
        measured(what, "listed=" + Events.number(verdict, "wheelsListed"),
                "seeded=" + Events.number(verdict, "wheelsSeeded"),
                "unseeded=" + Events.text(verdict, "unseeded"));
        assertTrue("INV-SFM-16: every wheel the published model lists must have its seed landed"
                        + " before the publication — listed " + Events.number(verdict, "wheelsListed")
                        + ", seeded " + Events.number(verdict, "wheelsSeeded") + ", unseeded "
                        + Events.text(verdict, "unseeded") + ": " + verdict,
                Events.number(verdict, "wheelsSeeded") == Events.number(verdict, "wheelsListed")
                        && "".equals(Events.text(verdict, "unseeded")));
    }

    // ---- 7. the assembler's thrust-to-weight gate ---------------------------------------------------

    /**
     * The assembler builds a craft that can hover on the first press; one that cannot hold its
     * weight in the local field is not built on the first press, and IS built by a second press on
     * the same build.
     *
     * <p>Read off the press itself: the probe answers whether a press built the craft — the
     * assembler's own FINISHED ({@code built}; until 2026-10-06 {@code shipCut}, read off the pad) —
     * beside the scan's own verdict on it ({@code scanReadout.canHoverDESIGN}). The
     * hover-capable craft is the CONTROL — without it a gate that refused everything would pass the
     * first half. The build the second press made is then named like any craft, which is the record
     * that it became one.</p>
     *
     * <p>What this does NOT see: the warning itself. It is a chat line to whoever pressed, and on
     * this tier nobody did; the gate is observable here only as the press that did not build.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a ship under unit
     * thrust-to-weight is built only on confirmation.</p>
     */
    @RedWitness(verdict = "first press", member = "TileRocketAssemblingMachine#assembleRocket",
            at = "if (tier2Readout != null && !tier2Readout.canHover(",
            replacedBy = "if (tier2Readout != null && tier2Readout.canHover(",
            fails = "a craft that can hover must be built on the FIRST press", on = "2026-10-18")
    @RedWitness(verdict = "not on the first press", member = "TileRocketAssemblingMachine#assembleRocket",
            at = "if (tier2Readout != null && !tier2Readout.canHover(",
            replacedBy = "if (tier2Readout != null && tier2Readout == null && !tier2Readout.canHover(",
            fails = "a ship that cannot hold its weight here must NOT be built on the first press", on = "2026-10-18")
    @RedWitness(verdict = "second press", member = "TileRocketAssemblingMachine#assembleRocket",
            at = "warnedThrustToWeight = twr;",
            replacedBy = "",
            fails = "a second press on the SAME build must build it", on = "2026-10-18")
    @RedWitness(verdict = "a named ship", member = "TileRocketAssemblingMachine#assembleRocket",
            at = "if (dev.stannismod.stellurgy.ship.assembly.ShipAssembly.build(world, rocketBB) == null) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "the build the second press made must become a named ship", on = "2026-10-18")
    @Test
    public void theAssemblerAsksTwiceBeforeBuildingAShipThatCannotHover() throws Exception {
        standInVacuum();
        FixtureSite hoverSite = plot().siteAt(4, 4);
        FixtureSite heavySite = plot().siteAt(36, 4);
        Reply hoverFixture = lay(hoverSite, "with-pilot-seat", "the control: a craft that can hover");
        Reply hoverPress = Reply.of(RocketFixture.assembleBuilt(hoverSite, c -> act(c).raw(),
                hoverFixture.blockPos("builderPos")));
        owned(hoverPress);
        requireArranged("the control's scan must say it can hover: " + hoverPress,
                hoverPress.ok() && Reply.of(hoverPress.object("scanReadout")).bool("canHoverDESIGN"));
        assertTrue("a craft that can hover must be built on the FIRST press: " + hoverPress,
                hoverPress.bool("built"));

        Reply heavyFixture = lay(heavySite, "hull-without-actuators", "a hull that cannot hover");
        int[] builder = heavyFixture.blockPos("builderPos");
        Reply first = Reply.of(RocketFixture.assembleBuilt(heavySite, c -> act(c).raw(), builder));
        requireArranged("the heavy build's scan must say it cannot hover: " + first,
                first.ok() && !Reply.of(first.object("scanReadout")).bool("canHoverDESIGN"));
        assertTrue("a ship that cannot hold its weight here must NOT be built on the first press: "
                + first, !first.bool("built"));

        long mark = events.mark();
        Reply second = Reply.of(RocketFixture.assembleBuilt(heavySite, c -> act(c).raw(), builder));
        owned(second);
        measured("assembler presses", hoverPress, first, second);
        assertTrue("a second press on the SAME build must build it: " + second,
                second.ok() && second.bool("built"));
        events.awaitRecordWithFields(mark, "ship_lifecycle",
                "the build the second press made must become a named ship", LINK_BUDGET_TICKS,
                "durable", second.text("shipId"), "edge", "named");
    }

    /** One tank's volume in millibuckets: what C10 STAT-44 says every rocket fuel tank holds since the tenfold capacity ruling. */
    private static final int TANK_VOLUME_MB = 10_000;

    /** A pour half a tank past a tank's volume, so what the tank took is its capacity and not the pour. */
    private static final int OVERFILL_MB = TANK_VOLUME_MB + TANK_VOLUME_MB / 2;

    /** Stand one rocket fuel tank block at {@code at}, and require its tile holds fluid. */
    private void standTank(int[] at, String block, String what) throws Exception {
        Reply placed = arrange("stellurgytest fill " + DIM + " " + at[0] + " " + at[1] + " " + at[2] + " " + at[0]
                + " " + at[1] + " " + at[2] + " " + block);
        requireArranged(what + " must stand at " + java.util.Arrays.toString(at) + ": " + placed, placed.ok());
        Reply stored = read("stellurgytest fluid stored " + DIM + " " + at[0] + " " + at[1] + " " + at[2]);
        requireArranged(what + " must be a rocket fuel tank answering the fluid capability: " + stored,
                stored.text("tileClass").endsWith(".TileFuelTank") && stored.bool("hasFluid"));
    }

    /** Offer {@code mb} of {@code fluid} to the tank at {@code at} through its fluid capability; what it took. */
    private int offer(int[] at, String fluid, int mb) throws Exception {
        Reply fill = arrange("stellurgytest fluid inject " + DIM + " " + at[0] + " " + at[1] + " " + at[2] + " " + fluid
                + " " + mb);
        requireArranged("the tank at " + java.util.Arrays.toString(at) + " must answer the offer of " + fluid + ": "
                + fill, fill.ok() && fill.has("filled"));
        return fill.integer("filled");
    }

    /**
     * A rocket fuel tank holds the fluids of its role and no other, and at most its own volume of them (C10
     * STAT-44). Four lone tanks, each offered one fluid once, so no offer is answered by what an earlier one
     * left: a monopropellant tank and an oxidizer tank are each offered their own role's fluid past their
     * volume, and the other's.
     *
     * <p>Seen through the fluid capability a pipe or a bucket fills by — the amount it answers it took.
     * Not seen: the bucket's own path through {@code onBlockActivated} (Forge's interaction helper on the
     * same capability), and the tanks of the other two roles, which differ only in the role they name.</p>
     */
    @Pins("STAT-44")
    @Regions(of = "STAT-44", value = {"its role", "another role", "past its capacity"})
    @RedWitness(verdict = "STAT-44 another role", member = "TileFuelTank#accepts",
            at = "return role != null && fluid != null && role.isFuel(fluid);", replacedBy = "return fluid != null;",
            fails = "STAT-44 another role", on = "2026-10-18")
    @RedWitness(verdict = "STAT-44 past its capacity", member = "BlockFuelTank#createTileEntity",
            at = "return new TileFuelTank(role(), CAPACITY_MB,", replacedBy = "return new TileFuelTank(role(), 2 * CAPACITY_MB,",
            fails = "STAT-44 past its capacity", on = "2026-10-18")
    @Test
    public void aRocketFuelTankHoldsOnlyItsRolesFluidAndTenCubicMetresOfIt() throws Exception {
        FixtureSite site = clearedSite(0, 1, "four lone rocket fuel tanks");
        int[] monoOwn = {site.x, site.y, site.z};
        int[] monoOther = {site.x + 2, site.y, site.z};
        int[] oxOwn = {site.x, site.y, site.z + 2};
        int[] oxOther = {site.x + 2, site.y, site.z + 2};
        standTank(monoOwn, "stellurgy:fueltank", "a monopropellant tank");
        standTank(monoOther, "stellurgy:fueltank", "a second monopropellant tank");
        standTank(oxOwn, "stellurgy:oxidizerfueltank", "an oxidizer tank");
        standTank(oxOther, "stellurgy:oxidizerfueltank", "a second oxidizer tank");

        int hydrazineIntoMono = offer(monoOwn, "hydrazine", OVERFILL_MB);
        int oxygenIntoMono = offer(monoOther, "oxygen", TANK_VOLUME_MB);
        int oxygenIntoOx = offer(oxOwn, "oxygen", OVERFILL_MB);
        int hydrazineIntoOx = offer(oxOther, "hydrazine", TANK_VOLUME_MB);
        measured("fuel tank roles", "hydrazineIntoMono=" + hydrazineIntoMono, "oxygenIntoMono=" + oxygenIntoMono,
                "oxygenIntoOx=" + oxygenIntoOx, "hydrazineIntoOx=" + hydrazineIntoOx);

        assertTrue("STAT-44 its role: each tank takes its own role's fluid — monopropellant took "
                + hydrazineIntoMono + " mB of hydrazine, oxidizer " + oxygenIntoOx + " mB of oxygen",
                hydrazineIntoMono > 0 && oxygenIntoOx > 0);
        assertTrue("STAT-44 another role: neither tank takes the other's fluid — the monopropellant tank took "
                + oxygenIntoMono + " mB of oxygen, the oxidizer tank " + hydrazineIntoOx + " mB of hydrazine",
                oxygenIntoMono == 0 && hydrazineIntoOx == 0);
        assertTrue("STAT-44 past its capacity: offered " + OVERFILL_MB + " mB, each tank takes a tankful — "
                + hydrazineIntoMono + " and " + oxygenIntoOx + " mB",
                hydrazineIntoMono == TANK_VOLUME_MB && oxygenIntoOx == TANK_VOLUME_MB);
    }

    /** How far apart the harvested tanks stand, blocks: past the half-block reach in which dropped items merge. */
    private static final int TANK_SPACING = 3;

    /**
     * Harvest the full tank at {@code at} as a player with a pickaxe does, and answer its one drop: a
     * rocket fuel tank item, the block gone.
     */
    private Reply harvestTheOneTankAt(int[] at, String what) throws Exception {
        Reply dug = act("stellurgytest block harvest " + DIM + " " + at[0] + " " + at[1] + " " + at[2]);
        requireArranged(what + " — the harvest must break the tank and drop one tank item: " + dug,
                dug.ok() && dug.bool("harvested") && dug.bool("airAfter") && dug.objectArray("drops").length == 1
                        && "stellurgy:fueltank".equals(Reply.of(dug.objectArray("drops")[0]).text("item")));
        return Reply.of(dug.objectArray("drops")[0]);
    }

    /** Place the dropped item {@code drop} back on top of the floor block under {@code at}; require a tank stands there. */
    private void placeBackOnItsFloor(Reply drop, int[] at, String what) throws Exception {
        Reply placed = act("stellurgytest block place-picked " + DIM + " " + drop.integer("entityId") + " " + at[0] + " "
                + (at[1] - 1) + " " + at[2] + " up");
        requireArranged(what + " — the item must be picked up and placed as a rocket fuel tank where the tank stood: "
                + placed, placed.ok() && placed.bool("pickedUp") && "SUCCESS".equals(placed.text("result"))
                && "stellurgy:fueltank".equals(placed.text("blockThere"))
                && java.util.Arrays.equals(placed.intArray("placedAt"), at));
    }

    /** What the tank at {@code at} holds, mB, read through its fluid capability; zero when empty. */
    private int heldMb(int[] at, String fluid, String what) throws Exception {
        Reply stored = read("stellurgytest fluid stored " + DIM + " " + at[0] + " " + at[1] + " " + at[2]);
        requireArranged(what + " must be a rocket fuel tank: " + stored, stored.text("tileClass").endsWith(".TileFuelTank"));
        Reply tank = Reply.of(stored.objectArray("tanks")[0]);
        if (!tank.has("amount")) {
            return 0;
        }
        requireArranged(what + " may hold only " + fluid + ": " + stored, fluid.equals(tank.text("fluid")));
        return tank.integer("amount");
    }

    /**
     * A rocket fuel tank a player harvests keeps what it held (blocks INV-BLK-08): its dropped item carries
     * the fluid, and placing that item makes a tank holding it; a carried stack the role refuses, or past the
     * tank's volume, places an EMPTY tank. Three full monopropellant tanks are broken as a survival player
     * with a pickaxe breaks them — `PlayerInteractionManager#tryHarvestBlock`, the call his finished dig
     * makes — and each drop is picked up and right-clicked back onto the floor it stood on; the second and
     * third drops are first edited to carry oxygen and a tankful and a half of hydrazine, under the key
     * the first drop shows production wrote, so the edit names no key of its own.
     *
     * <p>Server tier, not client: every decision here is the server's (the drop, the placement, the restore),
     * and what a client would add is vanilla's dig packets and its inventory sync. Not seen: the explosion and
     * {@code World#destroyBlock} paths, the tooltip, and a harvest by hand, which drops nothing.</p>
     */
    @Pins("INV-BLK-08")
    @Regions(of = "INV-BLK-08", value = {"broken and placed", "another role", "past its capacity"})
    @RedWitness(verdict = "INV-BLK-08 the drop carries", member = "BlockFuelTank#getDrops",
            at = "tag.setTag(CARRIED_KEY, held.writeToNBT(new net.minecraft.nbt.NBTTagCompound()));", replacedBy = "",
            fails = "INV-BLK-08 broken and placed: the dropped tank item carries", on = "2026-10-18")
    @RedWitness(verdict = "INV-BLK-08 the drop carries", member = "BlockFuelTank#removedByPlayer",
            at = "return willHarvest || super.removedByPlayer(state, world, pos, player, false);",
            replacedBy = "return super.removedByPlayer(state, world, pos, player, willHarvest);",
            fails = "INV-BLK-08 broken and placed: the dropped tank item carries", on = "2026-10-18")
    @RedWitness(verdict = "INV-BLK-08 broken and placed", member = "BlockFuelTank#onBlockPlacedBy",
            at = "((TileFuelTank) te).restore(carriedFluid(stack));", replacedBy = "",
            fails = "INV-BLK-08 broken and placed: placed, the tank", on = "2026-10-18")
    @RedWitness(verdict = "INV-BLK-08 another role", member = "TileFuelTank#restore",
            at = "&& accepts(carried.getFluid())", replacedBy = "",
            fails = "INV-BLK-08 another role", on = "2026-10-18")
    @RedWitness(verdict = "INV-BLK-08 past its capacity", member = "TileFuelTank#restore",
            at = "&& carried.amount <= tank.getCapacity()", replacedBy = "",
            fails = "INV-BLK-08 past its capacity", on = "2026-10-18")
    @Test
    public void aHarvestedFuelTankCarriesItsFluidIntoTheTankItPlaces() throws Exception {
        FixtureSite site = clearedSite(0, 2, "three full rocket fuel tanks on a floor");
        int[][] tanks = new int[3][];
        for (int i = 0; i < tanks.length; i++) {
            int[] tank = {site.x + i * TANK_SPACING, site.y + 1, site.z};
            Reply floor = arrange("stellurgytest fill " + DIM + " " + tank[0] + " " + site.y + " " + tank[2] + " "
                    + tank[0] + " " + site.y + " " + tank[2] + " minecraft:stone");
            requireArranged("the floor under tank " + i + " must stand: " + floor, floor.ok());
            standTank(tank, "stellurgy:fueltank", "tank " + i);
            requireArranged("tank " + i + " must be filled with a tankful of hydrazine",
                    offer(tank, "hydrazine", TANK_VOLUME_MB) == TANK_VOLUME_MB);
            tanks[i] = tank;
        }

        Reply kept = harvestTheOneTankAt(tanks[0], "the tank kept as it was");
        String[] carried = kept.objectArray("nbtFluids");
        Reply carries = carried.length == 1 ? Reply.of(carried[0]) : null;
        assertTrue("INV-BLK-08 broken and placed: the dropped tank item carries the tankful of hydrazine the tank"
                + " held — " + kept, carries != null && "hydrazine".equals(carries.text("fluid"))
                && carries.integer("amount") == TANK_VOLUME_MB);
        String key = carries.text("key");

        Reply foreign = harvestTheOneTankAt(tanks[1], "the tank whose item is edited to oxygen");
        Reply overfull = harvestTheOneTankAt(tanks[2], "the tank whose item is edited past a tank's volume");
        requireArranged("the oxygen edit must take", arrange("stellurgytest entity stamp-fluid " + DIM + " "
                + foreign.integer("entityId") + " " + key + " oxygen " + TANK_VOLUME_MB / 2).ok());
        requireArranged("the overfill edit must take", arrange("stellurgytest entity stamp-fluid " + DIM + " "
                + overfull.integer("entityId") + " " + key + " hydrazine " + OVERFILL_MB).ok());

        placeBackOnItsFloor(kept, tanks[0], "the kept tank");
        placeBackOnItsFloor(foreign, tanks[1], "the oxygen tank");
        placeBackOnItsFloor(overfull, tanks[2], "the overfilled tank");
        int keptMb = heldMb(tanks[0], "hydrazine", "the kept tank");
        int foreignMb = heldMb(tanks[1], "oxygen", "the oxygen tank");
        int overfullMb = heldMb(tanks[2], "hydrazine", "the overfilled tank");
        measured("harvested tanks", "key=" + key, "kept=" + keptMb, "oxygen=" + foreignMb, "overfull=" + overfullMb);

        assertEquals("INV-BLK-08 broken and placed: placed, the tank holds what its item carried", TANK_VOLUME_MB, keptMb);
        assertEquals("INV-BLK-08 another role: a carried fluid the monopropellant tank refuses places it empty", 0,
                foreignMb);
        assertEquals("INV-BLK-08 past its capacity: a carried stack past a tank's volume places it empty, not part-filled",
                0, overfullMb);
    }

    /**
     * The assembler judges a ship FULL and as BUILT (C10 STAT-12): a metered ship whose tanks are empty —
     * so nothing aboard is live — is built on the first press when everything it is built with holds it up
     * with its tanks full; and the same ship laid again in a field it would hold itself up in with its tanks
     * empty, but not full, is not.
     *
     * <p>How the second field is chosen without the decision under test: the first ship's own console,
     * once it is built, gives its design thrust-to-weight EMPTY and its mass; the mass full is that plus its
     * six rocket fuel tanks' tankful of hydrazine each — the only monopropellant the shipped config
     * names, so the heaviest — weighed by the probe's own table. The field is midway between the
     * accelerations the two masses get from that thrust, so it is chosen from the contract and the as-built
     * ship, never from the scan the verdict is about. The scan's own figures are read only after the verdict,
     * as the placement: its full ratio under one, and the empty one over it.</p>
     *
     * <p>Not seen: the warning a player gets (a chat line to whoever pressed, and nobody did); the screen's
     * figure, which reads the same view on the client.</p>
     */
    @Pins("STAT-12")
    @Regions(of = "STAT-12", value = {"clears full", "clears only empty"})
    @RedWitness(verdict = "STAT-12 clears full", member = "TileRocketAssemblingMachine#assembleRocket",
            at = "dev.stannismod.stellurgy.ship.control.ShipReadout.View.DESIGN)) {",
            replacedBy = "dev.stannismod.stellurgy.ship.control.ShipReadout.View.LIVE)) {",
            fails = "STAT-12 clears full", on = "2026-10-18")
    @RedWitness(verdict = "STAT-12 clears only empty", member = "TileRocketAssemblingMachine#scanRocket",
            at = "full, survey.design(), survey.live(),", replacedBy = "survey.mass(), survey.design(), survey.live(),",
            fails = "STAT-12 clears only empty", on = "2026-10-18")
    @Test
    public void theAssemblerJudgesAShipFullAndAsBuilt() throws Exception {
        try (ConfigFlag metered = ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            FixtureSite firstSite = plot().site();
            FixtureSite heavySite = plot().siteAt(Plot.FIXTURE_INSET + Plot.SIZE / 2, Plot.FIXTURE_INSET);
            Reply first = lay(firstSite, "with-pilot-seat", "a metered ship laid with empty tanks");
            int[][] tanks = first.blockPosArray("fuelTanks");
            requireArranged("the ship must be laid with rocket fuel tanks: " + first, tanks.length > 0);
            for (int[] tank : tanks) {
                Reply stored = read("stellurgytest fluid stored " + DIM + " " + tank[0] + " " + tank[1] + " " + tank[2]);
                requireArranged("every tank must stand empty before the press: " + stored,
                        stored.text("tileClass").endsWith(".TileFuelTank")
                                && !Reply.of(stored.objectArray("tanks")[0]).has("amount"));
            }

            long mark = events.mark();
            Reply press = Reply.of(RocketFixture.assembleBuilt(firstSite, c -> act(c).raw(), first.blockPos("builderPos")));
            owned(press);
            requireArranged("the press must answer whether it built the ship: " + press, press.ok() && press.has("built"));
            assertTrue("STAT-12 clears full: a ship that holds itself up full is built on the FIRST press, its tanks"
                    + " empty and nothing aboard live — " + press, press.bool("built"));

            AssembledCraft craft = AssembledCraft.ofPress(firstSite, events, mark, press, "the ship the press built");
            Reply asBuilt = readout(craft, "the ship as built, its tanks empty");
            requireArranged("nothing aboard the ship as built may be live, or the press proved nothing about the live"
                    + " view: " + asBuilt, asBuilt.number("twrLIVE") == 0.0 && asBuilt.textArray("starvedFor").length > 0);
            double gravity = asBuilt.number("gravity");
            double emptyKg = Reply.of(asBuilt.object("mass")).number("totalKg");
            double thrustN = asBuilt.number("twrDESIGN") * emptyKg * gravity;
            double hydrazineKgPerTankful = read("stellurgytest weight fluid hydrazine " + TANK_VOLUME_MB).number("weight");
            double fullKg = emptyKg + tanks.length * hydrazineKgPerTankful;
            double field = (thrustN / emptyKg + thrustN / fullKg) / 2.0;
            requireArranged("the field must sit between what the ship holds full and empty: " + field + " m/s² for "
                    + thrustN + " N on " + emptyKg + " / " + fullKg + " kg", thrustN / fullKg < field && field < thrustN / emptyKg);
            // The multiplier is a float property, so it is written at float precision.
            arrange("ar planet set " + DIM + " gravitationalMultiplier " + (float) (field / gravity));

            Reply heavy = lay(heavySite, "with-pilot-seat", "the same ship in a field it holds only empty");
            Reply heavyPress = Reply.of(RocketFixture.assembleBuilt(heavySite, c -> act(c).raw(),
                    heavy.blockPos("builderPos")));
            owned(heavyPress);
            requireArranged("the press must answer whether it built the ship: " + heavyPress,
                    heavyPress.ok() && heavyPress.has("built"));
            Reply heavyScan = Reply.of(heavyPress.object("scanReadout"));
            double judgedIn = heavyScan.number("gravity");
            requireArranged("the second ship must be judged in a field it holds only empty — between "
                    + thrustN / fullKg + " and " + thrustN / emptyKg + " m/s²: " + heavyScan,
                    thrustN / fullKg < judgedIn && judgedIn < thrustN / emptyKg);
            measured("full and as built", "thrustN=" + thrustN, "emptyKg=" + emptyKg, "fullKg=" + fullKg,
                    "field=" + field, "firstScan=" + press.object("scanReadout"), "heavyScan=" + heavyScan);
            assertTrue("STAT-12 clears only empty: in a field the ship holds itself up in only with its tanks empty, the"
                    + " first press must NOT build it — " + heavyPress, !heavyPress.bool("built"));
            assertTrue("STAT-12 clears only empty: the scan judged the ship full — its design ratio "
                    + heavyScan.number("twrDESIGN") + " under one, on " + heavyScan.number("totalKg") + " kg",
                    heavyScan.number("twrDESIGN") < 1.0 && heavyScan.number("totalKg") > emptyKg);
        }
    }

    /** How many iron blocks are stowed as cargo; see the scenario for why this many. */
    private static final int CARGO_BLOCKS = 12;

    /**
     * Whether a {@code flight_model_changed} for this craft was solved for more than {@code kg}.
     * "More" is by over a kilogram: the record renders its mass to six significant figures, and a
     * kilogram is a thousandth of the lightest block aboard.
     */
    private static boolean anyHeavier(String reply, String durable, double kg) {
        for (String record : Events.recordsWhere(reply, "ship", durable)) {
            if (Events.number(record, "totalKg") - kg > 1.0) {
                return true;
            }
        }
        return false;
    }

    // ================================================================================================
    // 2. MASS
    // ================================================================================================

    /**
     * 25 iron deck blocks at the table's default for the IRON material, 5000 kg a block (the
     * {@code WeightEngine} material table). Everything else on the fixture only adds.
     */
    private static final double IRON_DECK_KG = 25 * 5000.0;

    /**
     * How long a round may take to come, in server ticks: TWO of production's periods. A ship's round
     * falls on a phase of its own inside every {@link TileAdvancedFlightComputer#MASS_ROUND_TICKS},
     * so one period always contains one; the second is the slack for a mark that lands just after a
     * round and for the probe round trips between reads. Its expiry means no round ran.
     */
    private static final int ROUND_BUDGET_TICKS = 2 * TileAdvancedFlightComputer.MASS_ROUND_TICKS;

    /**
     * A full pass over a ship's hull agrees with the running total the engine kept while building it.
     *
     * <p>A ship's mass is maintained two ways, and only one of them is cheap. The working path is
     * incremental — a delta applied as each block arrives or leaves — and it is correct exactly as long
     * as nothing is ever missed. The authority is a full walk over the hull, run at the few moments where
     * the incremental path cannot be trusted to have kept up: an assembly, a paste, a load from disk.
     * This asserts they agree on a craft that was just assembled — the one case where they really
     * ought to, because the deltas were fed the whole hull moments earlier. A disagreement here is not a
     * rounding complaint: it means the two halves of the mass model are pricing the same ship
     * differently, and every derived number downstream (thrust-to-weight, turn rate, fuel per manoeuvre)
     * inherits whichever one it happened to read.</p>
     *
     * <p>How it sees: the comparison's own verdict, as a record. {@code ship_mass_compared} is written
     * where production decides whether the two totals agree, and it carries that decision
     * ({@code agrees}, beside the production description of any drift). So the test waits for the
     * comparison of THIS craft and reads its answer — there is no silence to interpret. The drift is
     * never thrown by production — it runs inside the world tick, and a dead server would report that
     * the process exited rather than that a hull was 4% light — so the number arrives here in the
     * record and the failure can carry it.</p>
     */
    @RedWitness(verdict = "compared", member = "ShipMassTrigger#recompute",
            at = "if (event.cause != ShipLifecycleEvent.Cause.LOADED)",
            replacedBy = "if (event.cause == ShipLifecycleEvent.Cause.LOADED)",
            fails = "the assembly never compared the full hull pass against the running total", on = "2026-10-18")
    @RedWitness(verdict = "agrees", member = "ShipInertiaWriter#compare",
            at = "if (Math.abs(recorded - expected) / massScale <= MASS_TOLERANCE && centreError <= CENTRE_TOLERANCE)",
            replacedBy = "if (!(Math.abs(recorded - expected) / massScale <= MASS_TOLERANCE && centreError <= CENTRE_TOLERANCE))",
            fails = "the full hull pass and the running total the engine kept while assembling this", on = "2026-10-18")
    @Test
    public void theAuthoritativeRecomputeAgreesWithTheIncrementalTotalOnAFreshAssembly()
            throws Exception {

        // Marked before the assemble: the comparison is made on the tick the craft is first named,
        // and a mark taken after the assembly could land behind it.
        long mark = events.markInstrumented();
        String asm = pressShip(site(), RocketFixture.placeAt(site(), c -> arrange(c).raw(),
                "with-pilot-seat", 4, 12, "the craft whose hull is weighed stands in this volume"));
        String shipId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events,
                DIM, ShipIdentity.nameFromAssembly(asm), LINK_BUDGET_TICKS));

        String compared = events.awaitRecordWithFields(mark, "ship_mass_compared",
                "the assembly never compared the full hull pass against the running total, so nothing"
                        + " measures the incremental path at all", LINK_BUDGET_TICKS, "ship", shipId);

        assertTrue("the full hull pass and the running total the engine kept while assembling this"
                        + " craft disagree. They price the same blocks from the same table, so a"
                        + " difference here means one of the two write paths is not seeing part of the"
                        + " ship - and every derived figure downstream inherits whichever it read: "
                        + compared,
                Reply.of("ship_mass_compared", compared).bool("agrees"));
    }

    /**
     * The mass the physics record carries is Stellurgy's block table, not the physics engine's own
     * flat per-block default.
     *
     * <p>The witness the whole server suite could not provide for a long time: it stayed green across
     * the change that replaced how EVERY block's mass is decided, because nothing in it ever asked a
     * ship what it weighed.</p>
     *
     * <p>The bound is one-sided on purpose: the decked fixture carries a 5x5 iron deck, which the
     * table denominates at 5000 kg a block, and the engine's default cannot reach that figure with the
     * whole fixture. So this separates the two models without pinning the table's exact numbers,
     * which are balance and may be tuned.</p>
     */
    @RedWitness(member = "StellurgyBlockMass#of",
            at = "return Stellurgy.weights().getWeight(asItem);",
            replacedBy = "return 1;",
            fails = "below the 125000.0 kg of iron deck", on = "2026-10-18")
    @Test
    public void anAssembledShipWeighsWhatTheBlockTableSays() throws Exception {
        long mark = events.markInstrumented();
        String asm = pressShip(site(), RocketFixture.placeAt(site(), c -> arrange(c).raw(),
                "with-pilot-deck", 4, 12, "the decked craft that is weighed stands in this volume"));
        String shipId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events,
                DIM, ShipIdentity.nameFromAssembly(asm), LINK_BUDGET_TICKS));
        // The authoritative frame is written right after this record, on the same tick: the read
        // below is of the mass that settles the question, not of whatever the paste had accumulated.
        ArrangementFailure.arranged(() -> events.awaitRecordWithFields(mark, "ship_mass_measured",
                "the assembly's own measurement must be on the record before its mass is read",
                LINK_BUDGET_TICKS, "ship", shipId, "path", "event"));

        String info = read("stellurgytest vs ship-info " + DIM + " id " + shipId).raw();
        double massKg = Reply.of("stellurgytest vs ship-info", info).number("massKg");
        assertTrue("this ship's recorded mass is " + massKg + " kg, below the " + IRON_DECK_KG
                + " kg of iron deck it carries. A mass that low is the physics engine's flat per-block"
                + " default, which means the block table Stellurgy owns is not the one deciding ship"
                + " mass: " + info, massKg >= IRON_DECK_KG);
    }

    /**
     * A ship assembled on a snowed-on launch pad is the craft that was built, and the launch site stays
     * where it stood.
     *
     * <p>This test fails if production breaks the contract that <b>the blocks that become a ship are the
     * blocks the assembler pasted, and nothing that merely touches them</b>. The physics substrate finds
     * a ship's blocks by a search from its flight computer that follows diagonal neighbours; bounded only
     * by a size cap, it walked from the lifted craft through the snow on the pad's rim into the pad, the
     * structure tower, the builder and its power plug, and the craft flew off carrying its own launch
     * site — a third heavier and unable to hold itself up.</p>
     *
     * <p>The snow is laid by the test on the pad's open cells between building and assembling, because
     * that is the one arrangement that puts a block diagonally beside the craft once the assembler has
     * lifted it, the way weather does on a real pad. Read as a premise: at least one cell took snow.</p>
     */
    @Pins("PORT-14")
    @RedWitness(verdict = "the pad stays", member = "SpatialDetector#tryExpanding",
            at = "if (x < footprint.minX || x > footprint.maxX || y < footprint.minY || y > footprint.maxY || z < footprint.minZ || z > footprint.maxZ)",
            replacedBy = "if (footprint == null)",
            fails = "cells with it, so the search for the ship's blocks", on = "2026-10-18")
    @Test
    public void aShipAssembledOnASnowedOnPadLeavesTheLaunchSiteBehind() throws Exception {
        FixtureSite site = site();
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "with-pilot-seat", HALO, HEIGHT,
                "the craft built on a snowed-on pad stands in this volume");

        // The launch site as it stands before anything is assembled, READ rather than assumed from
        // the fixture's geometry: the pad's own cells, and what the craft leaves open on top of them.
        int padBefore = 0;
        int snowed = 0;
        for (int px = site.x; px <= site.x + FixtureSite.PAD; px++) {
            for (int pz = site.z; pz <= site.z + FixtureSite.PAD; pz++) {
                if (LAUNCHPAD.equals(blockAt(px, site.y, pz).text("block"))) {
                    padBefore++;
                    if (blockAt(px, site.y + 1, pz).bool("isAir")) {
                        requireArranged("snow must take on the open pad cell at " + px + "," + (site.y + 1)
                                + "," + pz, Reply.of(arrange("stellurgytest place " + DIM + " " + px + " "
                                + (site.y + 1) + " " + pz + " minecraft:snow_layer").raw()).bool("placed"));
                        snowed++;
                    }
                }
            }
        }
        requireArranged("the fixture must lay a launch pad at the site's own height", padBefore > 0);
        requireArranged("the craft must leave some of the pad open for snow to lie on beside it, or"
                + " nothing touches it and the scenario cannot tell a bounded search from an unbounded"
                + " one", snowed > 0);

        String asm = pressShip(site, builder);
        // USABLE, not merely named: the block search runs when the spawn is drained, which is before
        // the ship can be usable, so everything it took is gone from the world by the reads below.
        ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events, DIM,
                ShipIdentity.nameFromAssembly(asm), LINK_BUDGET_TICKS));

        int padAfter = 0;
        for (int px = site.x; px <= site.x + FixtureSite.PAD; px++) {
            for (int pz = site.z; pz <= site.z + FixtureSite.PAD; pz++) {
                if (LAUNCHPAD.equals(blockAt(px, site.y, pz).text("block"))) {
                    padAfter++;
                }
            }
        }
        String builderNow = blockAt(builder[0], builder[1], builder[2]).text("block");
        assertEquals("the launch pad must still stand where it was built: the ship took " + (padBefore
                - padAfter) + " of its " + padBefore + " cells with it, so the search for the ship's blocks"
                + " walked out of the craft (" + snowed + " snowed-on cells beside it)", padBefore, padAfter);
        assertEquals("the assembler must still stand where it was built",
                ROCKET_BUILDER, builderNow);
    }

    /**
     * A craft built and assembled by its own assembler is known to the physics by exactly the name its
     * own flight computer carries — one ship, one identity (C11 PORT-13).
     *
     * <p>This test fails if production breaks the contract that <b>the physics substrate's identity for a
     * craft IS the durable name the craft's flight computer holds</b>: no second value, nothing to
     * translate. Where the two differ, every lookup keyed by one of them answers about nothing the other
     * can find, and the craft has two names that no part of the game reconciles.</p>
     *
     * <p>The two values come from the two sides that each hold one: the substrate's id is the one
     * production's naming announcement carries ({@code ship_lifecycle}, field {@code ship}, read by
     * {@link AssembledCraft}); the name is read off the computer itself, at its address aboard, by a read
     * that never mints one ({@code vs ship-name}: {@code found:false} for a computer that carries
     * none).</p>
     *
     * <p>What it does not see: the half of PORT-13 that REFUSES a footprint with no flight computer. No
     * production path reaches that branch — the assembler sends a build without a computer to the rocket
     * tier, and a crossing pastes the computer it carries — so it can be driven only by a probe that calls
     * the assembly itself, which would be the probe performing the act under test. The press here is the
     * assembler's own entry point; the player's click on its button is not this tier's subject.</p>
     */
    @Pins("PORT-13")
    @RedWitness(member = "TileAdvancedFlightComputer#shipIdOrNull",
            at = "return shipId;",
            replacedBy = "return java.util.UUID.randomUUID();",
            fails = "the physics must know the craft by the name its flight computer carries", on = "2026-10-27")
    @Test
    public void anAssembledCraftIsKnownToThePhysicsByTheNameItsFlightComputerCarries() throws Exception {
        AssembledCraft craft = assemble(site(), "with-pilot-seat",
                "the craft whose two identities are compared");
        Reply carried = Reply.of("stellurgytest vs ship-name", read("stellurgytest vs ship-name "
                + craft.flightComputer()).raw());
        requireArranged("the flight computer aboard " + craft + " must carry a name to compare: " + carried,
                carried.ok() && carried.bool("found"));
        assertEquals("the physics must know the craft by the name its flight computer carries: the computer"
                + " says " + carried.text("shipId") + ", the naming announcement says " + craft.physicsId,
                carried.text("shipId"), craft.physicsId);
    }

    /**
     * The speed a coasting craft is given before it is let go, in blocks per engine second. Its only job
     * is to be a velocity well away from zero that keeps the craft inside its working area while it
     * coasts: at this speed the stimulus and the window together carry it a few blocks sideways.
     */
    private static final double COAST_SPEED = 4.0;

    /** STIMULUS: ticks the commanded speed is held before the craft is let go. */
    private static final int COAST_SPIN_UP_TICKS = 40;

    /** WINDOW: ticks the released craft coasts between the two reads. */
    private static final int COAST_WINDOW_TICKS = 20;

    /**
     * A craft let go in vacuum keeps its momentum — nothing slows it, because there is no medium to take
     * any (C22 MOTION-7, the craft-level half).
     *
     * <p>This test fails if production breaks the contract that <b>velocity decay attributable to a
     * medium is scaled by that medium's density and is ZERO in vacuum</b>. The substrate used to take a
     * share of every craft's velocity every game tick wherever it was — in a cell, in hyperspace, on an
     * airless moon — so a craft told to coast quietly stopped.</p>
     *
     * <p>The world is the overworld stood in vacuum ({@link #standInVacuum}), the craft lifted off its pad
     * so nothing touches it, given a sideways speed and then RELEASED: Flight Assist off and the command
     * handed back, so no controller acts on it and only gravity, along Y, remains. The sideways velocity
     * is then read twice, {@link #COAST_WINDOW_TICKS} apart, off the substrate's own state. Expected
     * change: exactly zero — the law's vacuum end is exactly 1.0, not one minus a rounding. The premise
     * that the craft was being simulated, and was released, is read in the same window: it fell.</p>
     *
     * <p>What it does not see: the ANGULAR half of the clause — the attitude law drives a craft's spin to
     * zero whatever the medium, so no window here can tell a medium's decay from the hold's; and the
     * density scaling between vacuum and one atmosphere, which the law's own unit tests sweep.</p>
     */
    @Pins("MOTION-7")
    @RedWitness(member = "PhysicsCalculations#applyAirDrag",
            at = ".ambientDragFactor(density, getPhysicsTimeDeltaPerPhysTick())",
            replacedBy = ".ambientDragFactor(1.0, getPhysicsTimeDeltaPerPhysTick())",
            fails = "a craft coasting in vacuum must keep its sideways velocity", on = "2026-10-27")
    @Wait(shape = Wait.Shape.STIMULUS, at = "GameTicks.advance(client(), GameTicks.server(), COAST_SPIN_UP_TICKS);",
            why = "the dose of the speed command: what is read after it is the velocity the craft was given,"
                    + " and the premise read requires only that it is not zero -- nothing waits for a record")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> coast = Window.over(",
            why = "a velocity that must HOLD is a value, not an event: two reads with the observed ticks"
                    + " between them, and the verdict names both")
    @Test
    public void aCraftLetGoInVacuumKeepsItsMomentum() throws Exception {
        FixtureSite site = site();
        AssembledCraft craft = assemble(site, "with-pilot-seat", "the craft that coasts in vacuum");
        standInVacuum();
        removePad(site, "the coasting craft");
        command(craft, "force-vel-by-id", COAST_SPEED, 0.0, 0.0, "the coasting craft's speed");
        GameTicks.advance(client(), GameTicks.server(), COAST_SPIN_UP_TICKS);

        Reply released = Reply.of(arrange("stellurgytest vs fa-by-id " + DIM + " " + craft.physicsId
                + " false").raw());
        requireArranged("Flight Assist must be off, so nothing holds the craft: " + released,
                released.ok() && !released.bool("flightAssist"));
        Reply.of("stellurgytest vs force-clear-by-id", arrange("stellurgytest vs force-clear-by-id " + DIM + " "
                + craft.physicsId).raw()).requireOk("the speed command must be handed back, so nothing drives"
                + " the craft");

        Reply letGo = Reply.of(read("stellurgytest vs ship-info " + DIM + " id " + craft.physicsId).raw());
        requireArranged("the craft must be moving sideways when it is let go: " + letGo,
                letGo.number("velX") != 0.0);

        Window<Reply> coast = Window.over(
                () -> Reply.of(read("stellurgytest vs ship-info " + DIM + " id " + craft.physicsId).raw()),
                client(), GameTicks.server(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks),
                COAST_WINDOW_TICKS);
        requireArranged("the released craft must be simulated and free, so it falls: " + coast,
                coast.change(r -> r.number("velY")) < 0.0);
        assertEquals("a craft coasting in vacuum must keep its sideways velocity: " + coast,
                0.0, coast.change(r -> r.number("velX")), 0.0);
    }

    /**
     * An assembled craft becomes a ship where it was built — no jump — and stands still on its pad.
     *
     * <p>This test fails if production breaks the contract that <b>assembly does not move the craft</b>:
     * the flight computer of the new ship is, in the world, at the block it was built on, and the hull
     * resting on its pad is not pushed off it, sunk into it or set turning by the physics. The assembler
     * once cut the craft out and pasted it back a block higher, because the one thing then separating a
     * craft from its pad was an air gap; the ship's block search is bounded to the pasted footprint now,
     * so the gap separates nothing.</p>
     *
     * <p>Read where the decision lands: the computer's own subspace address, mapped into the world through
     * the hull's own transform, against the address the assembler found it at before it pressed.</p>
     *
     * <p>Measured 2026-10-06 with the craft left in place: offset (0.0, 0.0, 0.0), and over 41 ticks the
     * hull moved 0.0 blocks with omega 1.5e-15 rad/s — the physics does not push a hull resting on its
     * pad, in open air or on a ground pad.</p>
     */
    @LegacyWitness(prose = "taken on the pre-change form, which cut the craft and pasted it one block higher;"
            + " the code now standing there is {@code TileRocketAssemblingMachine#assembleRocket} at"
            + " {@code VSIntegration.assembleBuiltTier2Ship(world, rocketBB);}. The placement verdict failed — \"the assembly moved it by (0.0,1.0,0.0)\" —"
            + " 2026-10-06. The rest verdicts are not witnessed.")
    @Test
    public void anAssembledShipStaysWhereItWasBuilt() throws Exception {
        requireItStaysWhereItWasBuilt(site());
    }

    /**
     * The same, for a pad laid on the ground — the ordinary case, where terrain meets the hull's sides at
     * the pad's level instead of open air.
     */
    @Test
    public void anAssembledShipOnAGroundPadStaysWhereItWasBuilt() throws Exception {
        requireItStaysWhereItWasBuilt(FixtureSite.onGround(DIM, Plot.CLEAN_GROUND_X, Plot.CLEAN_GROUND_Y,
                Plot.CLEAN_GROUND_Z, "the terrain around the pad is what a hull at rest must not be pushed by"));
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "long ticks = GameTicks.advanceObserved(client(), GameTicks.server(), AT_REST_WINDOW_TICKS);",
            why = "a hull at rest is a value that does not converge to anything — it holds, or the physics pushes"
                    + " it. Two reads with the observed ticks between them, and the verdict names both.")
    private void requireItStaysWhereItWasBuilt(FixtureSite site) throws Exception {
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "with-pilot-seat", HALO, HEIGHT,
                "the craft that must stay where it was built stands in this volume");
        String asm = pressShip(site, builder);
        int[] built = Reply.of("stellurgytest rocket assemble", asm).blockPos("afcPos");
        String shipId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events,
                DIM, ShipIdentity.nameFromAssembly(asm), LINK_BUDGET_TICKS));

        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), DIM, shipId).requireFound("the new ship's own computer");
        Reply mapped = Reply.of("stellurgytest vs to-world", read("stellurgytest vs to-world " + DIM + " id "
                + shipId + " " + seat.afcX + " " + seat.afcY + " " + seat.afcZ).raw()).requireOk("map the computer");
        double dx = mapped.number("worldX") - built[0];
        double dy = mapped.number("worldY") - built[1];
        double dz = mapped.number("worldZ") - built[2];
        assertTrue("the ship's flight computer must be where it was built (" + built[0] + "," + built[1] + ","
                + built[2] + "), and the assembly moved it by (" + dx + "," + dy + "," + dz + "): " + mapped,
                Math.abs(dx) < BUILT_IN_PLACE_BLOCKS && Math.abs(dy) < BUILT_IN_PLACE_BLOCKS
                        && Math.abs(dz) < BUILT_IN_PLACE_BLOCKS);

        ShipInfo before = ShipInfo.byId(c -> read(c).raw(), DIM, shipId);
        long ticks = GameTicks.advanceObserved(client(), GameTicks.server(), AT_REST_WINDOW_TICKS);
        ShipInfo after = ShipInfo.byId(c -> read(c).raw(), DIM, shipId);
        double moved = after.distanceTo(before.x, before.y, before.z);
        System.out.println("[measure] built-in-place offset (" + dx + "," + dy + "," + dz + "); over " + ticks
                + " ticks moved " + moved + " blocks, omega " + after.omega + " rad/s, velY " + after.velY);
        assertTrue("a craft built on its pad must rest there: over " + ticks + " ticks it moved " + moved
                + " blocks (" + before + " -> " + after + ")", moved < AT_REST_BLOCKS);
        assertTrue("a craft built on its pad must not be set turning: omega " + after.omega + " rad/s after "
                + ticks + " ticks (" + after + ")", after.omega < AT_REST_OMEGA);
    }

    /**
     * A LARGE hull rests on its pad as a small one does: 225 blocks of floor standing on the pad, left alone,
     * stay where they were built.
     *
     * <p>This test fails if production breaks the contract that <b>a hull at rest on its support stays
     * where it stands</b> (INV-VSK-15) at the far end of the contact count — the most contact one craft
     * of the fixtures can bring to the collider, where a resting solve has the most rows to agree on and
     * the most room to rock a hull it cannot settle. The small craft's rest is
     * {@link #anAssembledShipStaysWhereItWasBuilt}'s; the law over every visiting order is
     * {@code CollisionLawsTest}'s.</p>
     *
     * <p>Read where the decision lands: a material point of the hull — its flight computer — mapped into the
     * world through the hull's own pose, before and after. A turn shows there only as far as the computer
     * stands off the turn's axis; the hull's angular speed is printed, not judged.</p>
     *
     * <p>Beside its verdict it reads what the collider SPENT on the hull ({@code ContactCostWindow}, fed
     * from the collider itself): the contacts it found and the contacts it solved per physics step, and
     * the wall time of its step preparation, its terrain search and its whole collision step. Those are
     * printed, never asserted — wall time is the box's.</p>
     *
     * <p>Not seen: a hull larger than the assembler's widest pad.</p>
     */
    @Pins("INV-VSK-15")
    @Regions(of = "INV-VSK-15", value = {"at rest"})
    @RedWitness(member = "ContactSolve#solve(List,double,double,double,double,int,boolean)",
            at = "double pushed = Math.max(0.0D, c.pushed + (normal - c.target) / c.normalInvMass);",
            replacedBy = "double pushed = c.pushed + Math.max(0.0D, (normal - c.target) / c.normalInvMass);",
            fails = "a large hull built on its pad must rest there", on = "2026-10-21")
    @Wait(shape = Wait.Shape.WINDOW, at = "long ticks = GameTicks.advanceObserved(client(), GameTicks.server(), SLAB_REST_TICKS);",
            why = "a hull at rest is a value that does not converge to anything — it holds, or the solve moves"
                    + " it. Two reads of the pose with the observed ticks between them, and the verdict names both;"
                    + " the same span is the cost window's sample.")
    @Test
    public void aLargeHullRestsOnItsPadAsASmallOneDoes() throws Exception {
        String what = "a 15x15 hull resting on its pad";
        FixtureSite site = site();
        Reply fixture = AssembledCraft.lay(site, c -> arrange(c).raw(), "with-pilot-seat-on-slab", SLAB_HALO,
                HEIGHT, what);
        AssembledCraft craft = assembleLaid(site, fixture, what);

        ServerWindow cost = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.ContactCostWindow", DIM, craft.afcX, craft.afcY, craft.afcZ);
        // A material point of the hull — its flight computer — in the world, not the ship's reported
        // position: that position is the centre of mass the engine settles on once the hull is weighed, so it
        // can move with nothing moving (measured 2026-10-21: 3.2 blocks between the first and the 500th
        // physics step of this hull, at a velocity of 3e-4 — logs/l829-before3.log).
        Reply before = afcInTheWorld(craft);
        long ticks = GameTicks.advanceObserved(client(), GameTicks.server(), SLAB_REST_TICKS);
        Reply afterPoint = afcInTheWorld(craft);
        ShipInfo after = ShipInfo.byId(c -> read(c).raw(), DIM, craft.physicsId);
        long closeMark = events.mark();
        cost.close();
        String reply = events.since(closeMark, "contact_cost_window");
        List<String> records = Events.records(reply);
        requireArranged(what + " — closing the cost window must write exactly its one record: " + reply,
                records.size() == 1);
        Events.assertInstrumentRan(reply, "server_ship_contact_solve",
                what + " — the solve's own call is what the window counts");
        String record = records.get(0);
        requireArranged(what + " — the collider must have run steps for this hull while the window was open: "
                + record, Reply.of(record).bool("bound") && Events.number(record, "steps") > 1);
        requireArranged(what + " — the hull must have been standing ON its pad, the collider solving its contacts: "
                + record, Events.number(record, "solvedMax") > 0);

        double moved = Math.sqrt(square(afterPoint.number("worldX") - before.number("worldX"))
                + square(afterPoint.number("worldY") - before.number("worldY"))
                + square(afterPoint.number("worldZ") - before.number("worldZ")));
        System.out.println("[measure] large hull at rest: over " + ticks + " ticks moved " + moved
                + " blocks, omega " + after.omega + " rad/s; collider cost " + record);
        assertTrue("a large hull built on its pad must rest there: over " + ticks + " ticks its flight computer"
                + " moved " + moved + " blocks (" + before + " -> " + afterPoint + ")", moved < AT_REST_BLOCKS);
    }

    /** Where the craft's flight computer stands in the world now: its subspace address through the hull's pose. */
    private Reply afcInTheWorld(AssembledCraft craft) throws Exception {
        return Reply.of("stellurgytest vs to-world", read("stellurgytest vs to-world " + DIM + " id " + craft.physicsId
                + " " + craft.afcX + " " + craft.afcY + " " + craft.afcZ).raw()).requireOk("map the flight computer");
    }

    private static double square(double v) {
        return v * v;
    }

    /**
     * How far past the slab hull's footprint the working volume reaches, in blocks. The fixture's pad is
     * 16 a side from the site's corner while a site's volume is measured from a 6-cell pad, so 11 is what
     * makes the volume cover the far edge (6 + 11 = 17 cells, the pad's 16 and one of air); it is within
     * the halo a plot's own site allows.
     */
    private static final int SLAB_HALO = 11;

    /**
     * EXPERIMENT dose of the large hull's rest, in game ticks: ten seconds, about six hundred physics steps
     * at the engine's 60 a second, so the cost window's 99th percentile is a sample of six steps rather than
     * one, and a push off the pad has five times the small craft's window to show as distance.
     */
    private static final int SLAB_REST_TICKS = 200;

    /** THE TEST'S OWN: a block is 1.0, so a twentieth separates "where it was built" from the one-block
     *  lift with nothing in between that a pasted craft could legitimately land at. */
    private static final double BUILT_IN_PLACE_BLOCKS = 0.05;
    /** Two seconds of a resting hull: long enough for a push off the pad to show as distance. */
    private static final int AT_REST_WINDOW_TICKS = 40;
    /** THE TEST'S OWN: a tenth of a block over the window is a hull settling; more is being pushed. */
    private static final double AT_REST_BLOCKS = 0.1;
    /** THE TEST'S OWN: a hundredth of a radian per second is a hull at rest, not one set turning. */
    private static final double AT_REST_OMEGA = 0.01;

    private static final String LAUNCHPAD = "stellurgy:launchpad";
    private static final String ROCKET_BUILDER = "stellurgy:rocketbuilder";

    private Reply blockAt(int x, int y, int z) throws Exception {
        return Reply.of("stellurgytest block at", read("stellurgytest block at " + DIM + " " + x + " " + y
                + " " + z).raw());
    }

    /**
     * A ship is re-weighed on a CADENCE, with no event to trigger it.
     *
     * <p>Why a cadence has to exist at all: the authoritative recompute used to run only where the
     * engine announced something — a craft assembled, pasted, or loaded from disk. That covers every
     * moment a hull's STRUCTURE changes wholesale, and nothing else, because the other two halves of a
     * ship's mass change with no block ever changing. A tank empties over a burn. A crate is filled.
     * Somebody steps aboard carrying a stack of ore. There is no block event under any of it, so a mass
     * model that only listens to events reports what the craft weighed when it was built.</p>
     *
     * <p>It pins the mechanism: once a craft exists and its assembly's own measurement is on the
     * record, a further measurement of THAT craft runs on the round path, with nothing at all happening
     * to the ship. The record names its path, so the assembly's measurement can never be mistaken for
     * the round's. The consequence — that cargo makes its ship heavier — is
     * {@link #theSameShipCarryingCargoAcceleratesLessByItsMassRatio}'s.</p>
     *
     * <p>Pins STAT-19 (recipes are derived state under a revision graph: a load change reaches the
     * model with no block changing, so a settled craft is re-measured on its own cadence and the
     * recipes are rebuilt about the new mass).</p>
     */
    @Pins("STAT-19")
    @RedWitness(member = "TileAdvancedFlightComputer#tickMassRound",
            at = "dev.stannismod.stellurgy.integration.vs.ShipMassTrigger.backgroundRound(world, uuid);",
            replacedBy = "",
            fails = "and path = round was recorded", on = "2026-10-18")
    @Test
    public void aSettledShipIsMeasuredAgainWithNothingHappeningToIt() throws Exception {

        long assemblyMark = events.markInstrumented();
        String asm = pressShip(site(), RocketFixture.placeAt(site(), c -> arrange(c).raw(),
                "with-pilot-seat", 4, 12, "the craft that is re-weighed stands in this volume"));
        String shipId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events,
                DIM, ShipIdentity.nameFromAssembly(asm), LINK_BUDGET_TICKS));

        // The assembly's own measurement first, on the record. Marking the round window only after it
        // is what keeps the assembly's recompute out of the round's count — without this the test
        // would pass on a build with no cadence at all.
        ArrangementFailure.arranged(() -> events.awaitRecordWithFields(assemblyMark, "ship_mass_measured",
                "the craft's assembly must be measured before a round can be told apart from it",
                LINK_BUDGET_TICKS, "ship", shipId, "path", "event"));

        long roundMark = events.markInstrumented();
        events.awaitRecordWithFields(roundMark, "ship_mass_measured",
                "a settled ship must be re-measured on its own cadence, with no event and nothing"
                        + " happening to it, or content and crew can never reach its mass - a tank"
                        + " empties and a crew member boards without a single block changing, so no"
                        + " block event exists to catch either",
                ROUND_BUDGET_TICKS, "ship", shipId, "path", "round");
    }

    /**
     * How much water is poured into the deck tank, in millibuckets: one bucket, which any tank holds.
     * What it weighs is the table's business, not this test's — the verdict is only that the craft
     * grew heavier by more than the record's own rounding.
     */
    private static final int POURED_MB = 1000;

    /**
     * A filled tank outweighs an empty one: water poured into a tank aboard is weighed into the craft,
     * with no block changing.
     *
     * <p>A machine's contents are priced in two halves, the items it holds and the fluid it holds, and
     * {@link #theSameShipCarryingCargoAcceleratesLessByItsMassRatio} weighs the first. This is the
     * second. Pouring changes no block, so nothing about the hull tells the flight computer; the model
     * can learn it only from its own load round, which re-weighs what the craft carries.</p>
     *
     * <p>The verdict is a LINK on what the craft publishes: a flight model of this craft solved for
     * more than the craft weighed with its tank empty.</p>
     *
     * <p>Contract: this fails if production breaks the contract that the fluid a craft carries is part
     * of its mass.</p>
     *
     * <p>Pins STAT-20 (the mass seam's content half for fluids: water poured into a tank aboard, with
     * no block changing, is weighed into the flight model).</p>
     */
    @Pins("STAT-20")
    @RedWitness(member = "WeightEngine#heldWeight(TileEntity,Predicate)",
            at = "weight += fluidMass(info.getContents().getFluid(), info.getContents().amount);",
            replacedBy = "",
            fails = "the flight computer must weigh the water poured into the craft's tank", on = "2026-10-18")
    @Test
    public void aFilledTankOutweighsAnEmptyOne() throws Exception {
        FixtureSite site = site();
        Reply fixture = lay(site, "with-pilot-deck-and-tank", "a decked craft with a tank");
        // WHERE the tank stands aboard is the fixture's to say, as an offset from the flight computer.
        int[] tank = fixture.intArray("tankFromFlightComputer");
        requireArranged("the fixture must say where its tank stands: " + fixture,
                tank != null && tank.length == 3);
        AssembledCraft craft = assembleLaid(site, fixture, "a decked craft with a tank");

        Reply empty = readout(craft, "the craft with its tank empty");
        double emptyKg = Reply.of(empty.object("mass")).number("totalKg");

        long pourMark = events.mark();
        Reply pour = Reply.of(arrange("stellurgytest fluid inject " + DIM + " " + (craft.afcX + tank[0])
                + " " + (craft.afcY + tank[1]) + " " + (craft.afcZ + tank[2]) + " water " + POURED_MB).raw());
        requireArranged("the water must go into the tank: " + pour,
                pour.ok() && pour.integer("filled") == POURED_MB);
        String full = events.awaitMatching(pourMark, "flight_model_changed",
                reply -> anyHeavier(reply, craft.durable, emptyKg),
                "for this craft, solved for more than the " + emptyKg + " kg it weighed with its tank"
                        + " empty",
                "the flight computer must weigh the water poured into the craft's tank — the readout's"
                        + " mass must GROW by it", LINK_BUDGET_TICKS);
        measured("tank", "emptyKg=" + emptyKg, "pour=" + pour, full);
    }

    // ---- 4. consumption: a burn drains the craft's tanks, and the frame loses what it ejected -------

    /**
     * EXPERIMENT dose of the propellant poured for a burn, mB: a cubic metre, so
     * the burn lasts several physics steps at two motors' flow and runs the pour dry well inside
     * {@link #DRIVE_DOSE_TICKS}.
     */
    private static final int PROPELLANT_MB = 1000;

    /** The millibuckets a holder of this craft holds now, summed over its tanks, read through the holder's own capability. */
    private int storedMb(AssembledCraft craft, int[] tank, String what) throws Exception {
        Reply stored = Reply.of(read("stellurgytest fluid stored " + DIM + " " + (craft.afcX + tank[0]) + " "
                + (craft.afcY + tank[1]) + " " + (craft.afcZ + tank[2])).raw());
        requireArranged(what + " — the tank must answer what it holds: " + stored,
                stored.has("hasFluid") && stored.bool("hasFluid"));
        int mb = 0;
        for (Reply t : stored.elements("tanks")) {
            mb += t.has("amount") ? t.integer("amount") : 0;
        }
        return mb;
    }

    /** Pour {@code mb} of {@code fluid} into the craft's tank, and require all of it went in. */
    private void pour(AssembledCraft craft, int[] tank, String fluid, int mb, String what) throws Exception {
        Reply pour = Reply.of(arrange("stellurgytest fluid inject " + DIM + " " + (craft.afcX + tank[0]) + " "
                + (craft.afcY + tank[1]) + " " + (craft.afcZ + tank[2]) + " " + fluid + " " + mb).raw());
        requireArranged(what + " — the tank must take all of it: " + pour, pour.ok() && pour.integer("filled") == mb);
    }

    /** The surge figures of a readout's model: {@code {design sustained, live sustained}}, N. */
    private static double[] surge(Reply model) {
        Reply dir = Reply.of(Reply.of(model.object("directions")).object("SURGE_POSITIVE"));
        return new double[] {Reply.of(dir.object("design")).number("sustained"),
                Reply.of(dir.object("live")).number("sustained")};
    }

    /**
     * A craft with its rocket fuel tank (a monopropellant one), laid and built in a weightless vacuum, so a
     * burn is the only thing that moves it.
     */
    private AssembledCraft tankCraft(FixtureSite site, int[][] tankOut, String what) throws Exception {
        standInVacuum();
        arrange("ar planet set " + DIM + " gravitationalMultiplier 0");
        requireArranged(what + " — the overworld must be weightless, so no hover burns propellant: ",
                Reply.of(read("stellurgytest planet info " + DIM).raw()).number("gravity") == 0.0);
        Reply fixture = lay(site, "with-pilot-deck-and-fuel-tank", what);
        int[] tank = fixture.intArray("tankFromFlightComputer");
        requireArranged(what + " — the fixture must say where its tank stands: " + fixture, tank != null && tank.length == 3);
        tankOut[0] = tank;
        AssembledCraft craft = assembleLaid(site, fixture, what);
        removePad(site, what);
        return craft;
    }

    /**
     * A metered craft with an EMPTY rocket fuel tank has motors in its design and none in its live set, and
     * says which propellant it waits for (STAT-38); poured through the tank's fluid capability (STAT-44), its
     * motors go live; driven, it burns the tank dry —
     * leaving under a millibucket — and its physics record loses exactly the mass the tank lost, which
     * is all the propellant it had (STAT-40, STAT-24); dry, its live surge is zero again and its design
     * surge what it was (STAT-22).
     *
     * <p>Seen on the server: the readout of the flight computer, the tank's own capability, the physics
     * record's mass at the first and last physics step of the burn's window (the controller mixin's
     * {@code PhysicsStepWindow}), and its velocity. Not seen: how much each STEP ejected — the
     * allocator's books are the unit tier's (`PropulsionLawsTest`), and here the burn runs to empty, so
     * what was ejected is everything that was aboard. Regions of STAT-38 visited: `fed` and `none fed`
     * (the regime choice among two fed is the unit tier's).</p>
     */
    @Pins({"STAT-38", "STAT-40"})
    @RedWitness(verdict = "STAT-38 none fed", member = "HullSurvey#HullSurvey",
            at = "Actuator fed = a.fedBy(fluid -> poolKg.getOrDefault(fluid, 0.0D) > 0.0D);",
            replacedBy = "Actuator fed = a;", fails = "STAT-38 none fed", on = "2026-10-17")
    @RedWitness(verdict = "STAT-40 drained", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "propellantLedger.book(command.ejectedKg());", replacedBy = "", fails = "STAT-40 drained",
            on = "2026-10-17")
    @RedWitness(verdict = "STAT-40 the record", member = "ShipPropellant#drainFromShip",
            at = "ShipInertiaWriter.removeFrom(ship.getInertiaData(), out.removed, String.valueOf(physicsId));",
            replacedBy = "", fails = "STAT-40 the record", on = "2026-10-17")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String window = drive(craft, \"force-vel-by-id\", 0, 0, SURGE_COMMAND, DRIVE_DOSE_TICKS,",
            why = "the dose of the burn: the window must stay open long enough for the tank to run dry (the hull's"
                    + " surge recipe empties a cubic metre in about ten physics steps, the dose is over a hundred); what"
                    + " is read after it is the tank and the record, which no further record would announce")
    @Test
    public void aBurnDrainsWhatItEjectsAndAnEmptyTankIdlesTheDrive() throws Exception {
        try (ConfigFlag metered = ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            int[][] tankOut = new int[1][];
            AssembledCraft craft = tankCraft(site(), tankOut, "a metered craft with an empty tank");
            int[] tank = tankOut[0];
            requireArranged("the tank must start empty", storedMb(craft, tank, "the empty tank") == 0);

            Reply dry = readout(craft, "the craft with nothing aboard");
            double[] drySurge = surge(dry);
            String[] waitsFor = dry.textArray("starvedFor");
            requireArranged("the craft must have motors in its design to idle: " + dry, drySurge[0] > 0);
            assertEquals("STAT-38 none fed: no propellant aboard, no live surge — " + dry, 0.0, drySurge[1], 0.0);
            assertTrue("STAT-38 none fed: the readout names what the motors wait for — " + dry,
                    waitsFor.length == 1 && !waitsFor[0].contains("+"));
            String propellant = waitsFor[0];

            long pourMark = events.mark();
            pour(craft, tank, propellant, PROPELLANT_MB, "the craft's propellant");
            String fed = events.awaitRecordWithFields(pourMark, "flight_model_changed",
                    "the craft's flight model must be solved again once its tank holds propellant", LINK_BUDGET_TICKS,
                    "ship", craft.durable);
            assertTrue("STAT-38 fed: poured, the motors are live — " + fed, Events.number(fed, "liveSurgeN") > 0);
            // The physics record learns the poured mass on its own round; the burn is measured on it.
            events.awaitRecordWithFields(pourMark, "ship_mass_measured",
                    "the craft must be weighed with its propellant aboard before it burns", LINK_BUDGET_TICKS,
                    "ship", craft.physicsId, "path", "round");
            Reply full = readout(craft, "the craft with its tank full");
            double perMb = full.object("mass") == null ? Double.NaN
                    : Reply.of(full.object("mass")).number("reactionKg") / PROPELLANT_MB;
            requireArranged("the poured propellant must be weighed as reaction mass: " + full, perMb > 0);
            int before = storedMb(craft, tank, "the full tank");

            long burnMark = events.mark();
            String window = drive(craft, "force-vel-by-id", 0, 0, SURGE_COMMAND, DRIVE_DOSE_TICKS,
                    "a burn until the tank runs dry");
            int after = storedMb(craft, tank, "the tank after the burn");
            double lost = Events.number(window, "firstMassKg") - Events.number(window, "lastMassKg");
            double drainedKg = (before - after) * perMb;
            measured("burn", "before=" + before, "after=" + after, "perMb=" + perMb, "lostKg=" + lost, window);
            assertTrue("the burn must have pushed the craft forward: " + window,
                    Events.number(window, "v1Z") - Events.number(window, "v0Z") > 0);
            assertTrue("STAT-40 drained: the burn runs the tank dry, leaving under a millibucket — " + after + " mB",
                    after <= 1);
            assertEquals("STAT-40 the record loses exactly what the tank lost, " + drainedKg + " kg", drainedKg, lost,
                    perMb);

            long dryMark = events.mark();
            events.awaitRecordWithFields(dryMark, "flight_model_changed",
                    "the craft's flight model must be solved again after its tank ran dry", LINK_BUDGET_TICKS,
                    "ship", craft.durable);
            Reply empty = readout(craft, "the craft with its tank run dry");
            double[] emptySurge = surge(empty);
            assertEquals("STAT-38 none fed: dry, no live surge — " + empty, 0.0, emptySurge[1], 0.0);
            assertEquals("STAT-38 none fed: the design is what it was — " + empty, drySurge[0], emptySurge[0], 0.0);
        }
    }

    // ---- 4b. a parked craft does not burn its tanks (C9 SHIPCTL-21) ---------------------------------

    /**
     * EXPERIMENT dose of a parked window, game ticks: two seconds of a craft standing on its pad. Derived: a
     * hold against the ground burns at hover flow, weight over exhaust speed — about 850 kg/s for the one-seat
     * craft at one gee, scaled from the drain measured at a quarter gee (2026-10-19,
     * logs/t494-server3-result.xml) — so the window's two seconds burn about 1 700 kg of hydrazine
     * whatever the tank holds, a drop no read of the tank can miss. With the resting decision broken every parked method
     * below went red inside it (2026-10-19, their records).
     */
    private static final int PARKED_TICKS = 40;

    /**
     * THE TEST'S OWN: how far a craft told to climb must have risen off its pad, blocks — a quarter block,
     * two orders above a hull settling on its pad (measured 2026-10-19: under 0.01 blocks, the contact solve's
     * own settling) and below anything a climb that left the pad clears.
     */
    private static final double LIFTED_BLOCKS = 0.25;

    /** A metered craft standing on its pad with a full tank of the propellant its motors wait for. */
    private static final class Parked {
        final AssembledCraft craft;
        final int[] tank;

        Parked(AssembledCraft craft, int[] tank) {
            this.craft = craft;
            this.tank = tank;
        }
    }

    /**
     * Lay and assemble a decked craft with a rocket fuel tank where the world has its standard gravity and air,
     * fill the tank with what its motors wait for, and leave it on its pad. Metering is the caller's switch.
     */
    private Parked parkedFuelledCraft(String what) throws Exception {
        FixtureSite site = site();
        Reply fixture = lay(site, "with-pilot-deck-and-fuel-tank", what);
        int[] tank = fixture.intArray("tankFromFlightComputer");
        requireArranged(what + " — the fixture must say where its tank stands: " + fixture,
                tank != null && tank.length == 3);
        AssembledCraft craft = assembleLaid(site, fixture, what);
        String[] waitsFor = readout(craft, what + ", dry").textArray("starvedFor");
        requireArranged(what + " — dry, its motors must wait for one propellant", waitsFor.length == 1);
        long pourMark = events.mark();
        pour(craft, tank, waitsFor[0], PROPELLANT_MB, what);
        events.awaitMatching(pourMark, "flight_model_changed",
                reply -> Events.recordsWhereAll(reply, "ship", craft.durable).stream()
                        .anyMatch(r -> Events.number(r, "liveSurgeN") > 0),
                "for this craft, with live motors",
                what + " — the craft's flight model must be solved again with its tank full", LINK_BUDGET_TICKS);
        events.awaitRecordWithFields(pourMark, "ship_mass_measured",
                what + " — the craft must be weighed with its propellant aboard", LINK_BUDGET_TICKS,
                "ship", craft.physicsId, "path", "round");
        Reply full = readout(craft, what + ", fuelled");
        // The positive half every "kept its propellant" below needs: fed motors that CAN hold this craft up,
        // under a field that pulls it down — a hold against the pad would burn.
        requireArranged(what + " — fuelled, under gravity, its live motors must be able to hold it up: " + full,
                full.number("gravity") > 0.0 && full.bool("canHoverLIVE"));
        return new Parked(craft, tank);
    }

    /**
     * Watch the craft's controller through a physics-step window for {@code doseTicks} with NO probe command
     * standing — what it flies is its own flight law's — and answer the window's record.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), doseTicks);",
            why = "the dose of the experiment: how long the craft stands (or climbs) under its own law; what is read"
                    + " after it is the tank and the window, which no record announces")
    private String watch(AssembledCraft craft, int doseTicks, String what) throws Exception {
        ServerWindow window = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM,
                craft.afcX, craft.afcY, craft.afcZ);
        GameTicks.advance(client(), GameTicks.server(), doseTicks);
        long closeMark = events.mark();
        window.close();
        String reply = events.since(closeMark, "physics_step_window");
        List<String> records = Events.records(reply);
        requireArranged(what + " — closing the window must write exactly its one record: " + reply,
                records.size() == 1);
        Events.assertInstrumentRan(reply, "server_flight_controller_physics_step",
                what + " — the controller's own steps are what the window reads");
        String record = records.get(0);
        requireArranged(what + " — the physics solver must have stepped this craft's controller while the window"
                + " was open: " + record, Events.number(record, "steps") > 1);
        return record;
    }

    /** Hand the craft's computer a seated pilot's input ({@code forward vertical strafe yaw pitch roll}), or none. */
    private void pilotInput(AssembledCraft craft, String input, String what) throws Exception {
        Reply r = Reply.of(arrange("stellurgytest vs ff-input-by-id " + DIM + " " + craft.physicsId
                + (input.isEmpty() ? "" : " " + input)).raw());
        // absence is the answer "not handed over": a verb that resolves no flight computer answers without
        // either field, and that is what this refuses.
        requireArranged(what + " — the pilot's input must reach this craft's computer: " + r,
                r.boolOr("afcResolved", false) && (input.isEmpty() ? "null" : "SET").equals(r.textOr("input", "")));
    }

    /**
     * A metered craft that has been FLOWN — Flight Assist on, a zero cruise commanded through its computer, the
     * hold armed — and left on its pad with nobody aboard keeps every millibucket of its propellant, and its
     * computer disarms the hold: touchdown (C9 SHIPCTL-21, region {@code nobody aboard}).
     *
     * <p>Seen on the server: the tank's own capability before and after the window, the window's contacts
     * (the pad really carried the craft) and its steps, and the computer's {@code unmanned_mode} branch records
     * for this craft from a mark taken before it was flown. Not seen: a player's dismount (the hold is armed
     * through the computer's own cruise seam).</p>
     */
    @Pins("SHIPCTL-21")
    @Regions(of = "SHIPCTL-21", value = {"nobody aboard"})
    @RedWitness(verdict = "SHIPCTL-21 nobody aboard", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "support.count() > 0 && isIdle(vCmd, thrustCmd, wCmd)", replacedBy = "support.count() < 0 && isIdle(vCmd, thrustCmd, wCmd)",
            fails = "SHIPCTL-21 nobody aboard", on = "2026-10-23")
    @RedWitness(verdict = "SHIPCTL-21 touchdown", member = "TileAdvancedFlightComputer#onPhysicsTick",
            at = "touchedDown = true;", replacedBy = "", fails = "SHIPCTL-21 touchdown", on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), PARKED_TICKS);",
            why = "the dose: the craft standing under its own law, windowed from BEFORE its flight is armed -"
                    + " the fixture returns with the craft still taking up its laid pose, and what a hold armed"
                    + " mid-adoption does is before any window opened at the command; the tank and the window are"
                    + " read after it, and no record announces a burn that did not happen")
    @Test
    public void aParkedCraftWithNobodyAboardKeepsItsPropellant() throws Exception {
        try (ConfigFlag metered = ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            Parked parked = parkedFuelledCraft("a flown craft parked on its pad with nobody aboard");
            AssembledCraft craft = parked.craft;

            long armMark = events.markInstrumented();
            // Windowed from BEFORE the flight is armed, and the arming waits for the craft to stand on its
            // pad: the fixture returns while the craft is still taking up its laid pose (assembled at its
            // spawn pose, adopted a tick later), and a hold armed before the adoption holds the craft at
            // that pose - aloft, no support, burning - until the adoption puts it on the pad. The contract
            // measures a craft STANDING on its pad; the take census, visible through this window, names
            // the step it first stands carried.
            ServerWindow settling = ServerWindow.open(c -> read(c).raw(),
                    "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM,
                    craft.afcX, craft.afcY, craft.afcZ);
            events.awaitMatching(armMark, "support_taken",
                    reply -> Events.recordsWhereAll(reply, "vsShip", craft.durable).stream()
                            .anyMatch(r -> Events.number(r, "count") > 0),
                    "for this craft, carried by its pad",
                    "a flown craft parked on its pad with nobody aboard — the craft must be standing on its"
                            + " pad before its flight is armed", LINK_BUDGET_TICKS);
            Reply assist = Reply.of(arrange("stellurgytest vs fa-by-id " + DIM + " " + craft.physicsId + " true").raw());
            // absence is the answer "not switched" / "not flown": a verb that resolves no flight computer
            // answers without these fields, and that is what both requirements refuse.
            requireArranged("Flight Assist must be on: " + assist,
                    assist.boolOr("afcResolved", false) && assist.boolOr("flightAssist", false));
            Reply flown = Reply.of(arrange("stellurgytest vs ff-cruise-by-id " + DIM + " " + craft.physicsId
                    + " 0 0 0").raw());
            requireArranged("the craft must be flown — a zero cruise through its own computer: " + flown,
                    flown.boolOr("afcResolved", false));
            int before = storedMb(craft, parked.tank, "the full tank");
            GameTicks.advance(client(), GameTicks.server(), PARKED_TICKS);
            long closeMark = events.mark();
            settling.close();
            String reply = events.since(closeMark, "physics_step_window");
            List<String> windowRecords = Events.records(reply);
            requireArranged("the craft parked with nobody aboard — closing the window must write exactly its"
                    + " one record: " + reply, windowRecords.size() == 1);
            Events.assertInstrumentRan(reply, "server_flight_controller_physics_step",
                    "the craft parked with nobody aboard — the controller's own steps are what the window"
                            + " reads");
            String window = windowRecords.get(0);
            int after = storedMb(craft, parked.tank, "the tank after standing");
            String modes = events.since(armMark, "unmanned_mode");
            measured("parked, nobody aboard", "before=" + before, "after=" + after, window, modes);

            requireArranged("the pad must have carried the craft through the window: " + window,
                    Events.number(window, "colliderTicks") > 0 && Events.number(window, "contacts") > 0);
            assertEquals("SHIPCTL-21 nobody aboard: a flown craft standing on its pad must keep its propellant — "
                    + window, before, after);

            Events.assertInstrumentRan(modes, "flight_computer_unmanned_mode",
                    "the computer's branch records are what touchdown is read from");
            List<String> mine = Events.recordsWhereAll(modes, "afcX", String.valueOf(craft.afcX),
                    "afcY", String.valueOf(craft.afcY), "afcZ", String.valueOf(craft.afcZ));
            requireArranged("the flown craft's computer must have HELD at some point after it was flown, or its"
                    + " release says nothing about touchdown: " + modes,
                    Events.anyRecordHasAll(modes, "mode", "held", "afcX", String.valueOf(craft.afcX),
                            "afcY", String.valueOf(craft.afcY), "afcZ", String.valueOf(craft.afcZ)));
            assertEquals("SHIPCTL-21 touchdown: standing on its pad, the craft's hold must end disarmed — its"
                    + " computer's last branch released: " + modes,
                    "released", Events.text(mine.get(mine.size() - 1), "mode"));
        }
    }

    /**
     * A metered craft parked on its pad with a pilot seated and giving no input keeps its propellant
     * (C9 SHIPCTL-21, region {@code pilot seated idle}). The seat's delivery is not seen: the idle input is
     * handed to the computer the way the seat hands it.
     */
    @Pins("SHIPCTL-21")
    @Regions(of = "SHIPCTL-21", value = {"pilot seated idle"})
    @RedWitness(member = "TileAdvancedFlightComputer#isIdle", at = "return isZero(vCmd) && isZero(thrustCmd) && isZero(wCmd);",
            replacedBy = "return vCmd == null && isZero(wCmd);", fails = "SHIPCTL-21 pilot seated idle",
            on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), PARKED_TICKS);",
            why = "the dose: the craft standing under an idle pilot, windowed from BEFORE the pilot's command -"
                    + " the fixture returns with the craft still settling onto its pad, and what a hold armed"
                    + " mid-settle does is before any window opened at the command; the tank and the window are"
                    + " read after it, and no record announces a burn that did not happen")
    @Test
    public void aParkedCraftWithAnIdlePilotKeepsItsPropellant() throws Exception {
        try (ConfigFlag metered = ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            Parked parked = parkedFuelledCraft("a craft parked on its pad with an idle pilot");
            AssembledCraft craft = parked.craft;
            try {
                long forceMark = events.mark();
                // Windowed from BEFORE the pilot's command, and the command waits for the craft to stand on
                // its pad: the fixture returns while the craft is still taking up its laid pose (assembled at
                // its spawn pose, adopted a tick later), and a hold armed before the adoption holds the craft
                // at that pose - aloft, no support, burning - until the adoption puts it on the pad. The
                // contract measures a craft STANDING on its pad; the take census, visible through this
                // window, names the step it first stands carried.
                ServerWindow settling = ServerWindow.open(c -> read(c).raw(),
                        "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM,
                        craft.afcX, craft.afcY, craft.afcZ);
                events.awaitMatching(forceMark, "support_taken",
                        reply -> Events.recordsWhereAll(reply, "vsShip", craft.durable).stream()
                                .anyMatch(r -> Events.number(r, "count") > 0),
                        "for this craft, carried by its pad",
                        "a craft parked on its pad with an idle pilot — the craft must be standing on its pad"
                                + " before its pilot is asked for input", LINK_BUDGET_TICKS);
                pilotInput(craft, "0 0 0 0 0 0", "the seated pilot, idle");
                int before = storedMb(craft, parked.tank, "the full tank");
                GameTicks.advance(client(), GameTicks.server(), PARKED_TICKS);
                long closeMark = events.mark();
                settling.close();
                String reply = events.since(closeMark, "physics_step_window");
                List<String> records = Events.records(reply);
                requireArranged("the craft parked with an idle pilot — closing the window must write exactly its"
                        + " one record: " + reply, records.size() == 1);
                Events.assertInstrumentRan(reply, "server_flight_controller_physics_step",
                        "the craft parked with an idle pilot — the controller's own steps are what the window"
                                + " reads");
                String window = records.get(0);
                int after = storedMb(craft, parked.tank, "the tank after standing");
                measured("parked, pilot idle", "before=" + before, "after=" + after, window);
                requireArranged("the pad must have carried the craft through the window: " + window,
                        Events.number(window, "colliderTicks") > 0 && Events.number(window, "contacts") > 0);
                // The rest question's own operand, tallied: how many takes this craft's controller made
                // that the solve had carried from below, and how many it took empty - the resting branch
                // can only fire on a carried take, so the split names which operand of the rest condition
                // the burn walked through.
                String supportTaken = events.since(forceMark, "support_taken");
                java.util.List<String> takes = Events.recordsWhereAll(supportTaken, "vsShip", craft.durable);
                int carriedTakes = 0;
                int emptyTakes = 0;
                for (String take : takes) {
                    if (Events.number(take, "count") == 0.0D) {
                        emptyTakes++;
                    } else {
                        carriedTakes++;
                    }
                }
                // And what the solved steps actually held for the craft: a settle whose island held none
                // of the craft's contacts is a search drop, one that held contacts under gravity that did
                // not push is an idle row - the two need opposite fixes, and these counts name which one
                // the empty takes walked through.
                String settles = events.since(forceMark, "collider_settle");
                java.util.List<String> ofCraft = Events.recordsWhereAll(settles, "vsShip", craft.durable);
                int noContacts = 0;
                int idleRows = 0;
                int pushedRows = 0;
                for (String settleRecord : ofCraft) {
                    if (Events.number(settleRecord, "own") == 0.0D) {
                        noContacts++;
                    } else if (Events.number(settleRecord, "pushedUnder") == 0.0D) {
                        idleRows++;
                    } else {
                        pushedRows++;
                    }
                }
                assertEquals("SHIPCTL-21 pilot seated idle: a craft standing on its pad under an idle pilot must keep"
                        + " its propellant — " + window + " | the force the solver was handed, world frame: "
                        + Events.tail(events.since(forceMark, "ship_force_applied"), 5)
                        + " | the craft's support takes: " + carriedTakes + " carried, " + emptyTakes
                        + " empty (last: " + Events.tail(supportTaken, 5) + ")"
                        + " | its solved steps: " + pushedRows + " pushed, " + idleRows + " with idle rows, "
                        + noContacts + " without contacts (last: " + Events.tail(settles, 3) + ")", before, after);
            } finally {
                pilotInput(craft, "", "the pilot gone");
            }
        }
    }

    /**
     * The matched positive: the same metered craft on its pad, its seated pilot holding the climb, spends
     * propellant and rises off the pad (C9 SHIPCTL-21, region {@code climb}) — the resting decision asks
     * nothing only of a craft asked for nothing.
     */
    @Pins("SHIPCTL-21")
    @Regions(of = "SHIPCTL-21", value = {"climb"})
    @RedWitness(member = "TileAdvancedFlightComputer#isIdle", at = "return isZero(vCmd) && isZero(thrustCmd) && isZero(wCmd);",
            replacedBy = "return true;", fails = "SHIPCTL-21 climb", on = "2026-10-19")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String window = watch(craft, PARKED_TICKS,",
            why = "the dose: two seconds of the climb held, armed only once the craft stands carried on its pad"
                    + " - the fixture returns with the craft still taking up its laid pose, and a climb armed"
                    + " mid-adoption is measured against the spawn pose it peaks short of; how far it rose is"
                    + " the window's own record, and the tank is read after it")
    @Test
    public void aParkedCraftToldToClimbSpendsPropellantAndLifts() throws Exception {
        try (ConfigFlag metered = ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            Parked parked = parkedFuelledCraft("a craft on its pad told to climb");
            AssembledCraft craft = parked.craft;
            try {
                // The climb is armed only once the craft stands carried on its pad: the fixture returns
                // with the craft still at its raw spawn pose, a block and a half above the pad, and the
                // physics re-seats the hull only when it adopts it. A window opened before the adoption
                // reads the SPAWN pose as its baseline, and a whole tank of climb from the pad peaks
                // short of that - measured at class scale: the window opened at exactly the spawn pose
                // with the craft motionless, the tank burned dry in the first quarter engine-second,
                // and the craft ended on its pad risen nothing. The contract measures a craft STANDING
                // on its pad, climbing off it. The take census the wait reads flows only while a
                // physics-step window is open, so the settle is watched through one of its own.
                ServerWindow settling = ServerWindow.open(c -> read(c).raw(),
                        "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM,
                        craft.afcX, craft.afcY, craft.afcZ);
                long standMark = events.mark();
                events.awaitMatching(standMark, "support_taken",
                        reply -> Events.recordsWhereAll(reply, "vsShip", craft.durable).stream()
                                .anyMatch(r -> Events.number(r, "count") > 0),
                        "for this craft, carried by its pad",
                        "a craft on its pad told to climb — the craft must be standing on its pad before its"
                                + " pilot is asked for input", LINK_BUDGET_TICKS);
                settling.close();
                long forceMark = events.mark();
                pilotInput(craft, "0 1 0 0 0 0", "the seated pilot, holding the climb");
                int before = storedMb(craft, parked.tank, "the full tank");
                String window = watch(craft, PARKED_TICKS, "the craft climbing off its pad");
                int after = storedMb(craft, parked.tank, "the tank after the climb");
                double rose = Events.number(window, "maxY") - Events.number(window, "y0");
                // The census this failure leans on, made per-craft: the raw tail can answer with
                // another test's records in a class run, and the per-step fy,vy pairs name whether the
                // allocation delivered while the window says the craft did not rise.
                List<String> handed = Events.recordsWhereAll(events.since(forceMark, "ship_force_applied"),
                        "vsShip", craft.durable);
                StringBuilder forces = new StringBuilder();
                for (String r : handed) {
                    forces.append("fy=").append(Events.number(r, "fy")).append(",vy=")
                            .append(Events.number(r, "vy")).append(';');
                }
                measured("climb", "before=" + before, "after=" + after, "rose=" + rose, window);
                assertTrue("SHIPCTL-21 climb: told to climb, the craft must spend propellant (" + before + " -> "
                        + after + " mB) and rise off its pad at least " + LIFTED_BLOCKS + " blocks (rose " + rose
                        + "): " + window + " | the force the solver was handed for this craft at " + handed.size()
                        + " steps (last, world frame: " + Events.tail(events.since(forceMark, "ship_force_applied"), 5)
                        + "), per-step fy,vy: " + forces,
                        after < before && rose >= LIFTED_BLOCKS);
            } finally {
                pilotInput(craft, "", "the pilot gone");
            }
        }
    }

    /**
     * With consumption switched off ({@code rocketRequireFuel} false) a burn takes nothing out of the
     * tank and nothing off the physics record, and an empty-tanked craft's motors are live as designed —
     * the switch disables the mechanic and every consequence of it (STAT-22). The burn's own push is the
     * positive half: the motors fired.
     */
    @Pins({"STAT-38", "STAT-40"})
    @RedWitness(verdict = "STAT-22 off drains nothing", member = "ShipPropellant#metered",
            at = "return dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().rocketRequireFuel;",
            replacedBy = "return true;", fails = "STAT-22 off", on = "2026-10-17")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "String window = drive(craft, \"force-vel-by-id\", 0, 0, SURGE_COMMAND, DRIVE_DOSE_TICKS,",
            why = "the dose of the burn: as long as the metered burn's, so a drain would have had the same time to"
                    + " take the whole tank; nothing is published when nothing is drained")
    @Test
    public void withConsumptionSwitchedOffABurnTakesNothing() throws Exception {
        try (ConfigFlag unmetered = ConfigFlag.set(commands(), "rocketRequireFuel", false)) {
            int[][] tankOut = new int[1][];
            AssembledCraft craft = tankCraft(site(), tankOut, "an unmetered craft with a tank");
            int[] tank = tankOut[0];
            Reply dry = readout(craft, "the unmetered craft with nothing aboard");
            double[] drySurge = surge(dry);
            assertTrue("STAT-22 off: an empty tank idles nothing — " + dry, drySurge[1] > 0 && drySurge[1] == drySurge[0]);
            long pourMark = events.mark();
            pour(craft, tank, "hydrazine", PROPELLANT_MB, "the unmetered craft's propellant");
            events.awaitRecordWithFields(pourMark, "ship_mass_measured",
                    "the craft must be weighed with its propellant aboard before it burns", LINK_BUDGET_TICKS,
                    "ship", craft.physicsId, "path", "round");
            String window = drive(craft, "force-vel-by-id", 0, 0, SURGE_COMMAND, DRIVE_DOSE_TICKS,
                    "an unmetered burn");
            int after = storedMb(craft, tank, "the tank after the unmetered burn");
            measured("unmetered burn", "after=" + after, window);
            assertTrue("the motors must have fired: " + window, Events.number(window, "v1Z") - Events.number(window, "v0Z") > 0);
            assertEquals("STAT-22 off: the tank keeps every millibucket", PROPELLANT_MB, after);
            assertEquals("STAT-22 off: the physics record keeps its mass", Events.number(window, "firstMassKg"),
                    Events.number(window, "lastMassKg"), 0.0);
        }
    }

    /**
     * Propellant is weighed at its real mass whatever {@code contentMassScale} is, while cargo follows the
     * scale (STAT-41). One craft carrying hydrazine, weighed at scale one and again at scale zero: its
     * reaction mass and its whole mass do not move. That the scale took is read back from the running
     * config, the value the frame reads. (One craft: two of this fixture laid in one scenario stand in
     * each other's plots — measured 2026-10-17, 57 and 8 blocks.)
     *
     * <p>Pins STAT-41 and STAT-24 (reaction mass is its own term of the frame and is never scaled —
     * the same falsifiable, the reaction term at its real mass at any {@code contentMassScale}).</p>
     */
    @Pins({"STAT-41", "STAT-24"})
    @Regions(of = "STAT-41", value = {"scale one", "scale zero"})
    @RedWitness(verdict = "STAT-41 scale zero", member = "WeightEngine#reactionWeight",
            at = "weight += fluidMass(info.getContents().getFluid(), info.getContents().amount);",
            replacedBy = "weight += fluidMass(info.getContents().getFluid(), info.getContents().amount)"
                    + " * StellurgyConfiguration.getCurrentConfig().contentMassScale;",
            fails = "STAT-41 scale zero", on = "2026-10-17")
    @Test
    public void propellantWeighsItsRealMassWhateverTheContentScale() throws Exception {
        FixtureSite site = site();
        Reply fixture = lay(site, "with-pilot-deck-and-fuel-tank", "a craft carrying propellant");
        int[] tank = fixture.intArray("tankFromFlightComputer");
        requireArranged("the fixture must say where its tank stands: " + fixture, tank != null && tank.length == 3);
        AssembledCraft fuel = assembleLaid(site, fixture, "a craft carrying propellant");
        long pourMark = events.mark();
        pour(fuel, tank, "hydrazine", PROPELLANT_MB, "the propellant");
        events.awaitRecordWithFields(pourMark, "flight_model_changed", "the craft must be weighed loaded",
                LINK_BUDGET_TICKS, "ship", fuel.durable);
        Reply fuelAtOne = Reply.of(readout(fuel, "the craft at scale one").object("mass"));
        // The tank tile's own content, read beside the survey, and the chunk churn since the pour:
        // a survey that reads dry beside a tile that holds its pour names a survey that raced the
        // re-weigh, and a tile that lost its content names the chunk that carried it away.
        Reply heldAtOne = Reply.of(read("stellurgytest weight te " + DIM + " " + (fuel.afcX + tank[0]) + " "
                + (fuel.afcY + tank[1]) + " " + (fuel.afcZ + tank[2])).raw());
        assertTrue("STAT-41 scale one: the hydrazine is reaction mass and not cargo — " + fuelAtOne
                + " | the tank tile beside the survey: " + heldAtOne
                + " | the chunk churn since the pour: " + Events.tail(events.since(pourMark, "chunk_unloaded"), 5),
                fuelAtOne.number("reactionKg") > 0 && fuelAtOne.number("contentKg") == 0);
        requireArranged("at scale one the tile's held content must weigh something: " + heldAtOne,
                heldAtOne.number("content") > 0.0);
        try {
            Reply scaled = Reply.of(arrange("stellurgytest weight content-scale 0").raw());
            requireArranged("the content scale must be set to zero: " + scaled, scaled.ok());
            // The tile's held mass under the running scale — the generic content weighing, which scales
            // everything a tile holds — is the control that the scale took.
            Reply held = Reply.of(read("stellurgytest weight te " + DIM + " " + (fuel.afcX + tank[0]) + " "
                    + (fuel.afcY + tank[1]) + " " + (fuel.afcZ + tank[2])).raw());
            requireArranged("at scale zero a tile's held content must weigh nothing — the scale took: " + held,
                    held.number("content") == 0.0);
            long scaleMark = events.mark();
            String reFuel = events.awaitRecordWithFields(scaleMark, "flight_model_changed",
                    "the craft must be weighed again", LINK_BUDGET_TICKS, "ship", fuel.durable);
            Reply fuelAtZero = Reply.of(readout(fuel, "the craft at scale zero").object("mass"));
            measured("scale", reFuel, fuelAtOne, fuelAtZero);
            assertEquals("STAT-41 scale zero: the propellant keeps its real mass", fuelAtOne.number("reactionKg"),
                    fuelAtZero.number("reactionKg"), 0.0);
            assertEquals("STAT-41 scale zero: and so does the whole craft", fuelAtOne.number("totalKg"),
                    fuelAtZero.number("totalKg"), 0.0);
        } finally {
            arrange("stellurgytest weight reset");
        }
    }

    // ---- 4. the bill ------------------------------------------------------------------------------

    /**
     * The lowest orbit line production lets a world state: its takeoff fires above it, and a craft stood
     * at the site climbs about a hundred blocks to it.
     */
    private static final int BILL_LINE = dev.stannismod.stellurgy.space.TerrainHeightFinder.MAX_BUILD_Y;

    /**
     * The overworld's field, as a share of standard, for the bill's crafts — an input: at the standard
     * field the fixture's six full tanks buy less than the climb to {@link #BILL_LINE} costs in its air (the
     * bill says so: measured 2026-10-19, see the method), so the bracket below would have nothing above it.
     */
    private static final double BILL_FIELD = 0.25;

    /**
     * The exhaust velocity a hydrazine-fed motor of the fixture runs at, m/s: the weight table's hydrazine
     * row, 2206 m/s (STAT-32's monopropellant ceiling, an MR-80B-class 225 s), times the advanced motor's
     * cycle fraction, 1 — a parameter the bill reads, cited here, not computed.
     */
    private static final double HYDRAZINE_EXHAUST = 2206.0;

    /** STAT-49's tolerance: a tenth either side of what a bill says the climb spends. */
    private static final double BILL_TOLERANCE = 0.1;

    /**
     * The deadline of the LINK on the full craft's takeoff: the climb from the site to {@link #BILL_LINE}
     * at the climb command, about a hundred blocks at 22.15 m/s, is under five SI seconds — some fifty game
     * ticks; eight times that, so an expiry is a craft that never crossed.
     */
    private static final int CLIMB_LINK_TICKS = 400;

    /**
     * EXPERIMENT dose of the short craft's climb, game ticks: it holds full upward throttle for this long and
     * the window reads its highest altitude. The climb to its apex is the same five-odd SI seconds — fifty
     * game ticks — and the dose is four times that; the window's own last altitude below its highest is what
     * says the apex fell inside it.
     */
    private static final int SHORT_CLIMB_DOSE_TICKS = 200;

    /**
     * A craft carrying what a bill says its climb to the line spends, and a tenth more, crosses the line;
     * one carrying a tenth less turns back short of it — and its own readout told it so (C10 STAT-49, the
     * bill computed by STAT-46's flight law run forward).
     *
     * <p>Three crafts of the {@code with-pilot-seat} fixture — six monopropellant rocket tanks, two motors
     * lifting it — in the overworld's own air, at a quarter of the standard field and with the lowest line
     * a world can state. The CALIBRATION craft carries six full tanks; its readout's bill says what the climb
     * from its pad to the line spends, {@code U} kg. The FULL craft is poured {@code U} and a tenth, the
     * SHORT craft {@code U} less a tenth, each read back as its own bill. Then each is flown as a pilot flies
     * a straight climb — Flight Assist off, full upward throttle — the full craft until the takeoff's own
     * gate records it ({@code entry_decided}, which the flight computer asks only above the line), the short
     * craft for a dose inside which its window must see it turn back.</p>
     *
     * <p>What it sees, on the server: the bill as the flight computer's announcement of its model carries it,
     * the takeoff gate's record, and the physics pose step by step ({@code PhysicsStepWindow}). Not seen: a
     * pilot's key on its way to the computer (the input enters where the seat's packet handler puts it), a
     * console drawing the bill (`ShipReadoutText`), the landing and climb-back legs (`PropulsionLawsTest`).</p>
     */
    @Pins({"STAT-49", "STAT-45", "SHIPCTL-21"})
    @Regions(of = "STAT-49", value = {"reaches the line", "runs dry short of it"})
    @Regions(of = "STAT-45", value = {"monopropellant"})
    @Regions(of = "SHIPCTL-21", value = {"climb"})
    @RedWitness(verdict = "STAT-45 on a real ship", member = "TileAdvancedFlightComputer#rebuildFlightModel",
            at = "survey.metered() ? survey.poolKg() : null",
            replacedBy = "survey.metered() ? java.util.Collections.singletonMap(\"hydrazine\", 1.0D) : null",
            fails = "STAT-45 on a real ship", on = "2026-10-19")
    @RedWitness(verdict = "STAT-49 reaches the line", member = "TileAdvancedFlightComputer#rebuildFlightModel",
            at = "localGravity(world, getPos()), entryCeiling());", replacedBy = "localGravity(world, getPos()) / 4, entryCeiling());",
            fails = "STAT-49 reaches the line", on = "2026-10-19")
    @RedWitness(verdict = "STAT-49 told it runs dry", member = "FlightBill#climb",
            at = "craft.dry ? Outcome.RUNS_DRY : Outcome.STALLS", replacedBy = "Outcome.STALLS",
            fails = "STAT-49 told it runs dry", on = "2026-10-19")
    @RedWitness(verdict = "STAT-49 runs dry short of it", member = "TileAdvancedFlightComputer#rebuildFlightModel",
            at = "localGravity(world, getPos()), entryCeiling());", replacedBy = "localGravity(world, getPos()) * 2, entryCeiling());",
            fails = "STAT-49 runs dry short of it", on = "2026-10-19")
    @RedWitness(member = "TileAdvancedFlightComputer#isIdle",
            at = "return isZero(vCmd) && isZero(thrustCmd) && isZero(wCmd);",
            replacedBy = "return isZero(vCmd) && isZero(wCmd);", fails = "STAT-49 reaches the line",
            on = "2026-12-17")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), SHORT_CLIMB_DOSE_TICKS);",
            why = "the dose of the short craft's climb: the verdict is the highest altitude a window over it saw, and a"
                    + " craft that turns back below the line publishes nothing — the takeoff gate is asked only above it;"
                    + " the window's last altitude below its highest is checked as the arrangement")
    @Test
    public void aCraftCarryingItsAscentBillCrossesTheLineAndOneShortOfItDoesNot() throws Exception {
        try (ConfigFlag metered = ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            OrbitLine line = OrbitLine.state(c -> arrange(c).raw(), DIM, BILL_LINE);
            try {
                requireArranged("the overworld's takeoff must fire above the stated line: " + line,
                        line.line() == BILL_LINE && line.entryCeiling() == BILL_LINE);
                arrange("ar planet set " + DIM + " gravitationalMultiplier " + BILL_FIELD);
                Reply planet = Reply.of(read("stellurgytest planet info " + DIM).raw());
                requireArranged("the overworld must stand at a quarter field, in its own air: " + planet,
                        planet.number("gravity") == BILL_FIELD && planet.number("atmosphereDensity") > 0);

                Plot plot = plot();
                AssembledCraft calibrating = pouredCraft(plot.siteAt(4, 20), 6 * PROPELLANT_MB,
                        "the calibration craft, a cubic metre in each of its six tanks");
                Reply calibration = billOf(calibrating, "the calibration craft");
                Reply model = readout(calibrating, "the calibration craft's readout");
                Reply mass = Reply.of(model.object("mass"));
                String[] rows = Reply.of(model.object("bill")).objectArray("regimes");
                measured("bill", "aboard=" + model.object("mass") + " rows=" + String.join(",", rows));
                requireArranged("the calibration craft's readout must show one Δv row, its motors burning one"
                        + " propellant: " + String.join(",", rows), rows.length == 1);
                Reply row = Reply.of(rows[0]);
                double total = mass.number("totalKg");
                double usable = row.number("usableKg");
                assertTrue("STAT-45 on a real ship: the row is the rocket equation over the propellant the frame"
                                + " counts, " + mass.number("reactionKg") + " kg of " + total + " kg, at the"
                                + " hydrazine row's 2206 m/s — " + rows[0],
                        Math.abs(usable - mass.number("reactionKg")) <= 1e-9 * total
                                && Math.abs(row.number("exhaustVelocity") - HYDRAZINE_EXHAUST) <= 1e-9 * HYDRAZINE_EXHAUST
                                && Math.abs(row.number("deltaV") - HYDRAZINE_EXHAUST * Math.log(total / (total - usable)))
                                        <= 1e-9 * row.number("deltaV"));
                requireArranged("the calibration craft's bill must reach the line, or it says no climb's price: "
                        + calibration, "REACHES".equals(Events.text(calibration.raw(), "billAscent")));
                double spends = Events.number(calibration.raw(), "billAscentKg");
                double perMb = Events.number(calibration.raw(), "reactionKg") / (6 * PROPELLANT_MB);
                measured("bill", "calibration=" + calibration.raw());

                // Each craft is flown as soon as its bill is read: released on its pad it still holds its
                // attitude against the pad's knocks on its motors — measured 2026-10-19, 388 kg of a 3 401 kg
                // pool before any input (logs/t494-server5-result.xml) — so a wait between the two would fly
                // a craft lighter than its bill.
                AssembledCraft full = pouredCraft(plot.siteAt(24, 20),
                        (int) Math.ceil(spends * (1 + BILL_TOLERANCE) / perMb), "the full craft");
                Reply fullBill = billOf(full, "the full craft");
                long fullMark = events.mark();
                climb(full, "the full craft");
                measured("bill", "full=" + fullBill.raw());
                requireArranged("the full craft's own bill must reach the line: " + fullBill,
                        "REACHES".equals(Events.text(fullBill.raw(), "billAscent")));
                String crossed = events.awaitRecordWithFields(fullMark, "entry_decided",
                        "STAT-49 reaches the line: the craft carrying its bill and a tenth must cross the line, where its"
                                + " takeoff is asked", CLIMB_LINK_TICKS, "ship", full.durable);
                measured("bill", "crossed=" + crossed);
                // The verdict taken, the full craft's further flight is not this scenario's subject — and
                // left flying it is not disposable either: dry in its cell it drifts, and where it drifts
                // decides whether the disposal that follows the craft's latest naming meets a craft cut
                // out of its cell with no arrival named. It goes here, named in the cell it entered.
                events.awaitRecordWithFields(fullMark, "ship_lifecycle",
                        "the full craft must be named in the cell it entered before the scenario disposes of it",
                        LINK_BUDGET_TICKS, "durable", full.durable, "edge", "named");
                OwnShip.disposeOf(c -> read(c).raw(), c -> arrange(c).raw(), events, fullMark, full.durable);

                AssembledCraft shortOf = pouredCraft(plot.siteAt(44, 20),
                        (int) Math.floor(spends * (1 - BILL_TOLERANCE) / perMb), "the short craft");
                Reply shortBill = billOf(shortOf, "the short craft");
                ServerWindow window = ServerWindow.open(c -> read(c).raw(),
                        "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM, shortOf.afcX, shortOf.afcY,
                        shortOf.afcZ);
                long shortMark = events.mark();
                climb(shortOf, "the short craft");
                GameTicks.advance(client(), GameTicks.server(), SHORT_CLIMB_DOSE_TICKS);
                long closeMark = events.mark();
                window.close();
                String closing = events.since(closeMark, "physics_step_window");
                String asked = events.since(shortMark, "entry_decided");
                arrange("stellurgytest vs ff-input-by-id " + DIM + " " + shortOf.physicsId);
                measured("bill", "short=" + shortBill.raw());
                assertEquals("STAT-49 told it runs dry: the short craft's readout says its climb turns back — "
                        + shortBill.raw(), "RUNS_DRY", Events.text(shortBill.raw(), "billAscent"));
                List<String> windows = Events.records(closing);
                requireArranged("closing the short craft's window must write exactly its one record: " + closing,
                        windows.size() == 1);
                String flown = windows.get(0);
                measured("bill", "short flight=" + flown);
                Events.assertInstrumentRan(closing, "server_flight_controller_physics_step",
                        "the short craft's controller steps are what its window reads");
                Events.assertInstrumentRan(asked, "entry_events",
                        "the takeoff gate's records are what says a craft crossed — the full craft's crossing was one");
                assertTrue("STAT-49 runs dry short of it: the craft carrying a tenth less than its bill must never be"
                        + " asked to take off — " + asked, Events.recordsWhere(asked, "ship", shortOf.durable).isEmpty());
                requireArranged("the short craft must have climbed and turned back inside the window: " + flown,
                        Events.number(flown, "steps") > 1
                                && Events.number(flown, "maxY") > Events.number(flown, "y0")
                                && Events.number(flown, "y1") < Events.number(flown, "maxY"));
                double apex = Events.number(flown, "maxY");
                assertTrue("STAT-49 runs dry short of it: the craft carrying a tenth less than its bill turned back at Y "
                        + apex + ", below the line at " + BILL_LINE, apex < BILL_LINE);
            } finally {
                OrbitLine.unstate(c -> arrange(c).raw(), DIM);
            }
        }
    }

    /**
     * The settle of a crossing into a cell or back into a planet, in SERVER ticks: the crossing
     * re-assembles the ship asynchronously, and 600 bounded that wait in the descent scenario's own
     * measurement (the descent e2e's settle budget — thirty seconds on an idle box).
     */
    private static final int ENTRY_SETTLE_TICKS = 600;

    /**
     * STAT-25: the readout SHOWS the bill, and the descent never reads it to decide. A craft poured
     * half of what its climb to the line costs is told, in its own bill, that it could not climb
     * back out after landing — and may descend anyway: nothing in the descent path reads the bill,
     * so an unreasonable act stays possible and costs what it costs (maintainer ruling 2026-10-02).
     *
     * <p>Chain: the calibration craft's bill names the climb's propellant price (this cluster's own
     * derivation, STAT-49's); the subject craft is poured HALF of it, and its bill answers
     * {@code RUNS_DRY} with the warning the readout carries — {@code canClimbBackOut} false in the
     * model the flight computer holds. Flown as a pilot flies it and teleported above the entry
     * ceiling, the craft enters a space cell (its settle announced); the descent is then asked for
     * through the same verb production's own e2e drives, with every refusal the controller owns live
     * on the path — and the answer is the controller's own {@code started}, its
     * {@code descent_requested} record granted, and the crossing's arrival back in the overworld.
     * The bill is not among the refusals, which is the pin.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a craft warned it cannot climb
     * back out is still allowed to descend.</p>
     */
    @Pins("STAT-25")
    @RedWitness(verdict = "told so", member = "FlightBill#canClimbBackOut",
            at = "return climbBack != null && climbBack.outcome == Outcome.REACHES;", replacedBy = "return true;",
            fails = "the warned craft's readout must carry the warning", on = "2026-12-21")
    @RedWitness(verdict = "still descends", member = "DescentController#requestDescent",
            at = "if (shipId == null || crossing.isCrossing(shipId)) {",
            replacedBy = "if (shipId != null) {\n"
                    + "    net.minecraft.tileentity.TileEntity witnessTile = net.minecraftforge.common.DimensionManager.getWorld(slotDim).getTileEntity(afcPos);\n"
                    + "    dev.stannismod.stellurgy.ship.control.ShipReadout witnessReadout = witnessTile instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer\n"
                    + "            ? ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) witnessTile).readout() : null;\n"
                    + "    if (witnessReadout == null || witnessReadout.bill() == null || !witnessReadout.bill().canClimbBackOut()) {\n"
                    + "        return false;\n"
                    + "    }\n"
                    + "}\n"
                    + "if (shipId == null || crossing.isCrossing(shipId)) {",
            fails = "the descent of the craft it was told cannot climb back out", on = "2026-12-21")
    @Test
    public void aCraftToldItCannotClimbBackOutDescendsAnyway() throws Exception {
        try (ConfigFlag metered = ConfigFlag.set(commands(), "rocketRequireFuel", true)) {
            OrbitLine line = OrbitLine.state(c -> arrange(c).raw(), DIM, BILL_LINE);
            try {
                requireArranged("the overworld's takeoff must fire above the stated line: " + line,
                        line.line() == BILL_LINE && line.entryCeiling() == BILL_LINE);
                arrange("ar planet set " + DIM + " gravitationalMultiplier " + BILL_FIELD);
                Reply planet = Reply.of(read("stellurgytest planet info " + DIM).raw());
                requireArranged("the overworld must stand at a quarter field, in its own air: " + planet,
                        planet.number("gravity") == BILL_FIELD && planet.number("atmosphereDensity") > 0);
                String onRamp = arrange("stellurgytest space entry-setup 1").raw();
                requireArranged("the server's entry on-ramp must be ready for this craft's one cell: "
                        + onRamp, Reply.of(onRamp).ok());

                // The climb's price, read off a craft that carries six tanks of it — the cluster's
                // own calibration (STAT-49's derivation; the flight it feeds is not this scenario's).
                AssembledCraft calibrating = pouredCraft(plot().siteAt(4, 20), 6 * PROPELLANT_MB,
                        "the calibration craft, a cubic metre in each of its six tanks");
                Reply calibration = billOf(calibrating, "the calibration craft");
                requireArranged("the calibration craft's bill must reach the line, or it names no climb's"
                        + " price: " + calibration,
                        "REACHES".equals(Events.text(calibration.raw(), "billAscent")));
                double spends = Events.number(calibration.raw(), "billAscentKg");
                double perMb = Events.number(calibration.raw(), "reactionKg") / (6 * PROPELLANT_MB);
                measured("bill", "calibration=" + calibration.raw());

                // HALF the climb: comfortably inside RUNS_DRY (the bill's own tolerance edge is a
                // tenth), and still a real load of propellant — a craft genuinely fuelled, whose
                // warning is about something.
                int halfMb = (int) Math.floor(spends / perMb / 2);
                AssembledCraft warned = pouredCraft(plot().siteAt(24, 20), halfMb, "the warned craft");
                Reply warnedBill = billOf(warned, "the warned craft");
                measured("bill", "warned=" + warnedBill.raw());
                assertEquals("STAT-25 told so: the warned craft's own bill must say its climb runs dry — "
                        + warnedBill.raw(), "RUNS_DRY", Events.text(warnedBill.raw(), "billAscent"));
                Reply warnedModel = readout(warned, "the warned craft");
                assertTrue("STAT-25 told so: the warned craft's readout must carry the warning — it could"
                                + " not climb back out after landing — in its own bill: "
                                + warnedModel.object("bill"),
                        !Reply.of(warnedModel.object("bill")).bool("canClimbBackOut"));

                // Flown as a pilot flies it: the held input lives on the craft's own computer and
                // survives the entry cut, which is what makes the entry fire on this craft.
                climb(warned, "the warned craft");
                ShipInfo atPad = ShipInfo.byId(c -> read(c).raw(), DIM, warned.physicsId);
                String teleported = arrange("stellurgytest vs teleport-ship-by-id " + DIM + " "
                        + warned.physicsId + " " + (int) atPad.x + " " + line.aboveEntryCeiling()
                        + " " + (int) atPad.z).raw();
                requireArranged("the warned craft must be put above the entry ceiling for its entry to"
                        + " fire: " + teleported, Reply.of(teleported).ok());
                // Marked before the unpark, which is what lets the entry start: the arrival is
                // announced once, and a mark taken after it would wait for a second entry.
                long entryMark = events.mark();
                arrange("stellurgytest vs unpark-by-id " + DIM + " " + warned.physicsId);
                WorldCommandFixtures.awaitEnteredSpace(events, entryMark, warned.durable,
                        "precondition: the warned craft must enter space, or there is nothing to"
                                + " descend from", ENTRY_SETTLE_TICKS);
                EntryStatus entered = EntryStatus.forShip(c -> read(c).raw(), warned.durable).requireFound(
                        "the arrival was announced, so the ledger must hold the warned craft's row");
                int slotDim = entered.slotDim;
                requireArranged("the settled slot dim must be reported: " + entered.raw(),
                        slotDim > Integer.MIN_VALUE);
                // CONTROL: the entry cut the craft out of the overworld, so its arrival back there
                // below is the descent's and not a leavings of the entry.
                String inOverworld = read("stellurgytest vs ship-uuid " + DIM + " " + warned.durable).raw();
                requireArranged("witness sensitivity control — the warned craft must not be in the"
                        + " overworld before the descent: " + inOverworld,
                        !Reply.of(inOverworld).boolOr("found", false));

                String slotVsId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(
                        c -> read(c).raw(), events, slotDim, warned.durable, LINK_BUDGET_TICKS));
                arrange("stellurgytest vs load-ship " + slotDim + " " + slotVsId).requireOk(
                        "ask for the settled craft in its slot");
                String afc = read("stellurgytest space find-afc " + slotDim + " " + warned.durable).raw();
                requireArranged("the warned craft's flight computer must be located in its slot "
                        + slotDim + ": " + afc, Reply.of(afc).boolOr("found", false));
                int ax = Reply.of(afc).integer("x");
                int ay = Reply.of(afc).integer("y");
                int az = Reply.of(afc).integer("z");

                // Marked BEFORE the command whose effect is awaited. The verb drives the
                // controller's own entry — every refusal it owns is live on this path.
                long descentMark = events.mark();
                String begin = act("stellurgytest space descent-begin " + slotDim + " " + ax + " " + ay
                        + " " + az + " " + warned.durable + " " + DIM).raw();
                assertTrue("STAT-25 never refuses: the descent of the craft it was told cannot climb"
                        + " back out must start — " + begin, Reply.of(begin).bool("started"));
                String granted = events.awaitField(descentMark, "descent_requested", "ship",
                        warned.durable,
                        "STAT-25 never refuses: the controller's own record must name this craft's"
                                + " request", ENTRY_SETTLE_TICKS);
                assertTrue("STAT-25 never refuses: the controller's record must show the descent GRANTED"
                                + " for the craft it was told could not climb back out: " + granted,
                        "true".equals(Events.text(Events.lastRecord(granted), "granted")));
                events.awaitField(descentMark, "ship_entered_planet", "ship", warned.durable,
                        "STAT-25 still descends: the warned craft must cross back into the overworld"
                                + " it came from", ENTRY_SETTLE_TICKS);
                OwnShip.disposeOf(c -> read(c).raw(), c -> arrange(c).raw(), events, descentMark,
                        warned.durable);
            } finally {
                OrbitLine.unstate(c -> arrange(c).raw(), DIM);
            }
        }
    }

    /**
     * A {@code with-pilot-seat} craft laid at {@code site} and built, released — Flight Assist off, so standing
     * on its pad it is not holding station at hover thrust — with {@code mb} of the propellant its motors wait
     * for poured across its rocket tanks, a tankful at most in each.
     */
    private AssembledCraft pouredCraft(FixtureSite site, int mb, String what) throws Exception {
        Reply fixture = lay(site, "with-pilot-seat", what);
        int[][] tanks = fixture.blockPosArray("fuelTanks");
        int[] computer = fixture.blockPos("flightComputer");
        requireArranged(what + " — the fixture must say where its tanks and computer stand: " + fixture,
                tanks != null && tanks.length > 0 && computer != null);
        requireArranged(what + " — " + mb + " mB must fit its " + tanks.length + " tanks", mb <= tanks.length * TANK_VOLUME_MB);
        AssembledCraft craft = assembleLaid(site, fixture, what);
        release(craft, what);
        String[] waitsFor = readout(craft, what + ", empty").textArray("starvedFor");
        requireArranged(what + " — an empty metered craft must name the one propellant its motors wait for: "
                + String.join(",", waitsFor), waitsFor.length == 1);
        int left = mb;
        for (int[] tank : tanks) {
            int into = Math.min(left, PROPELLANT_MB);
            if (into > 0) {
                pour(craft, new int[] {tank[0] - computer[0], tank[1] - computer[1], tank[2] - computer[2]},
                        waitsFor[0], into, what);
            }
            left -= into;
        }
        return craft;
    }

    /**
     * The craft's bill as the flight computer announces it on its next model after now — a survey that read
     * every tank as it stands, since the load round comes after every pour — as the one record that names it.
     */
    private Reply billOf(AssembledCraft craft, String what) throws Exception {
        long mark = events.mark();
        String model = events.awaitRecordWithFields(mark, "flight_model_changed",
                what + " — the flight computer must solve its model again with what was poured", LINK_BUDGET_TICKS,
                "ship", craft.durable);
        requireArranged(what + " — the model must carry a bill over the body below, to the stated line: " + model,
                Events.text(model, "billAscent") != null && Events.number(model, "billLineY") == BILL_LINE);
        return Reply.of(model);
    }

    /** Switch the craft's Flight Assist off: unpiloted, it is released rather than held. */
    private void release(AssembledCraft craft, String what) throws Exception {
        Reply off = Reply.of(arrange("stellurgytest vs fa-by-id " + DIM + " " + craft.physicsId + " false").raw());
        // absence is the answer "not switched": a verb that resolves no flight computer answers without
        // either field, and that is what this refuses.
        requireArranged(what + " — Flight Assist must be off: " + off,
                off.boolOr("afcResolved", false) && !off.boolOr("flightAssist", true));
    }

    /** Fly {@code craft} as a pilot flies a straight climb: Flight Assist off, full upward throttle, held. */
    private void climb(AssembledCraft craft, String what) throws Exception {
        release(craft, what);
        Reply held = Reply.of(arrange("stellurgytest vs ff-input-by-id " + DIM + " " + craft.physicsId
                + " 0 1 0 0 0 0").raw());
        // absence is the answer "not held": a verb that resolves no flight computer answers without either
        // field, and that is what this refuses.
        requireArranged(what + " — full upward throttle must be held: " + held,
                held.boolOr("afcResolved", false) && "SET".equals(held.textOr("input", "")));
    }

    /**
     * How far from the middle of the seat's own block a point may lie and still be in the seat's
     * column, in blocks: half a block, the cell's own half-width.
     */
    private static final double SEAT_COLUMN_HALF_WIDTH = 0.5;

    /**
     * How far above the floor of the seat's own block the occupant's mass may sit, in blocks: the
     * height of that one cell. Measured 2026-10-05: 0.30 above it, and 1.5e-6 / 5e-9 off the middle
     * of the cell horizontally.
     */
    private static final double SEATED_HEIGHT = 1.0;

    /**
     * How closely the physics record's growth must match the crew mass the craft's own readout
     * reports, in kilograms: floating-point room only. Measured 2026-10-05: 80.0 against 80.0 exactly,
     * on a 281 250 kg craft.
     */
    private static final double CREW_MASS_BAND = 1.0e-6;

    /**
     * A body seated aboard is weighed WHERE it sits: the craft's physics record grows by the occupant's
     * mass, and its centre of mass moves toward the seat by exactly what that mass at the seat makes
     * it.
     *
     * <p>Two things are decided here, and both are the mass model's. Who is crew: someone seated on
     * the ship, or held by its deck — a body that is merely inside the hull is not weighed. And where:
     * an entity's position is a WORLD position, while the hull's mass is measured in the ship's own
     * subspace frame, so the occupant must be carried from one to the other before its mass is placed.
     * A body placed at its world position would pull the centre of mass toward a point the hull is
     * nowhere near.</p>
     *
     * <p>How it sees: the occupant is an armor stand seated on the pilot seat — no AI, so nothing it
     * does on its own can move it out of the seat. Seating changes no block, so the craft learns it on
     * its load round, and the verdict links on the model of this craft solved heavier. The physics
     * record — the mass and centre the engine integrates — is then read from the round that wrote it,
     * linked on the round's own record for this craft. From the record before and after, the point the
     * added mass sits at is solved for directly, {@code p = c1 + M0 (c1 - c0) / m}; and the seat's
     * subspace block is known independently of the conversion under test, as the fixture's offset from
     * the flight computer.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a seated occupant's mass is part
     * of the craft and sits where the occupant sits aboard.</p>
     *
     * <p>Pins STAT-20 (the mass seam's crew half: a body seated aboard, with no block changing, is
     * weighed into the flight model where it sits).</p>
     *
     * <p>Witnessed 2026-10-05, after a healthy run (80.0 kg added, solved at the seat block's middle,
     * 0.30 above its floor), one break per verdict:</p>
     */
    @Pins("STAT-20")
    @RedWitness(verdict = "weighed", member = "ShipHullMass#isCarried",
            at = "if (body.isRiding())",
            replacedBy = "if (body.isRiding() && body == null)",
            fails = "the flight computer must weigh the occupant seated aboard", on = "2026-10-18")
    @RedWitness(verdict = "the physics record", member = "ShipInertiaWriter#applyTo",
            at = "record.setGameTickMass(frame.getTotalMass());",
            replacedBy = "record.setGameTickMass(frame.getTotalMass() - frame.getCrewMass());",
            fails = "the craft's physics record must grow by the occupant's mass its readout reports", on = "2026-10-18")
    @RedWitness(verdict = "where it sits", member = "ShipHullMass#addCrew",
            at = "builder.add(MassContributor.ofBlock(local[0] - ox, local[1] - oy, local[2] - oz,",
            replacedBy = "builder.add(MassContributor.ofBlock(body.posX - ox, body.posY - oy, body.posZ - oz,",
            fails = "the occupant's mass must sit where the occupant sits aboard", on = "2026-10-18")
    @Test
    public void aSeatedOccupantIsWeighedWhereItSits() throws Exception {
        FixtureSite site = site();
        Reply fixture = lay(site, "with-pilot-deck", "a decked craft that takes an occupant");
        int[] seatOffset = fixture.intArray("pilotSeatFromFlightComputer");
        requireArranged("the fixture must say where its pilot seat stands: " + fixture,
                seatOffset != null && seatOffset.length == 3);
        AssembledCraft craft = assembleLaid(site, fixture, "a decked craft that takes an occupant");
        int seatX = craft.afcX + seatOffset[0];
        int seatY = craft.afcY + seatOffset[1];
        int seatZ = craft.afcZ + seatOffset[2];

        Reply unoccupied = readout(craft, "the craft before anybody sits");
        double unoccupiedKg = Reply.of(unoccupied.object("mass")).number("totalKg");
        requireArranged("the craft must carry nobody before the occupant sits: " + unoccupied,
                Reply.of(unoccupied.object("mass")).number("crewKg") == 0.0);
        Reply before = Reply.of(read("stellurgytest vs ship-info " + DIM + " id " + craft.physicsId).raw());
        requireArranged("the craft's physics record must answer its mass and centre: " + before,
                before.has("massKg") && before.has("comX"));

        seatAnOccupant(seatX, seatY, seatZ, "an occupant must be seated on the craft's pilot seat");
        // Marked AFTER the occupant sits: a round run between the mark and the seating would be a
        // round of the craft without him.
        long mark = events.markInstrumented();
        String weighed = events.awaitMatching(mark, "flight_model_changed",
                reply -> anyHeavier(reply, craft.durable, unoccupiedKg),
                "for this craft, solved for more than the " + unoccupiedKg + " kg it weighed empty",
                "the flight computer must weigh the occupant seated aboard — the readout's mass must"
                        + " GROW by him", LINK_BUDGET_TICKS);
        ArrangementFailure.arranged(() -> events.awaitRecordWithFields(mark, "ship_mass_measured",
                "a round must write the physics record with the occupant aboard before the record is"
                        + " read", ROUND_BUDGET_TICKS, "ship", craft.physicsId, "path", "round"));
        double crewKg = Reply.of(readout(craft, "the craft with its occupant").object("mass"))
                .number("crewKg");
        Reply after = Reply.of(read("stellurgytest vs ship-info " + DIM + " id " + craft.physicsId).raw());
        requireArranged("the craft's physics record must answer its mass and centre: " + after,
                after.has("massKg") && after.has("comX"));

        double m0 = before.number("massKg");
        double added = after.number("massKg") - m0;
        double[] c0 = {before.number("comX"), before.number("comY"), before.number("comZ")};
        double[] c1 = {after.number("comX"), after.number("comY"), after.number("comZ")};
        double[] at = new double[3];
        for (int i = 0; i < 3; i++) {
            at[i] = c1[i] + m0 * (c1[i] - c0[i]) / added;
        }
        measured("occupant", "crewKg=" + crewKg, "added=" + added, "seat=" + seatX + "," + seatY + ","
                + seatZ, "solvedAt=" + at[0] + "," + at[1] + "," + at[2], before, after, weighed);
        assertEquals("the craft's physics record must grow by the occupant's mass its readout reports ("
                        + crewKg + " kg); it grew by " + added + " kg. Before: " + before + " After: "
                        + after, crewKg, added, CREW_MASS_BAND);
        assertTrue("the occupant's mass must sit where the occupant sits aboard — in the column of the"
                        + " pilot seat at " + seatX + "," + seatY + "," + seatZ + " (subspace), inside"
                        + " that block — and the centre of mass moved as if it sat"
                        + " at " + at[0] + "," + at[1] + "," + at[2] + ". Before: " + before
                        + " After: " + after,
                Math.abs(at[0] - (seatX + 0.5)) <= SEAT_COLUMN_HALF_WIDTH
                        && Math.abs(at[2] - (seatZ + 0.5)) <= SEAT_COLUMN_HALF_WIDTH
                        && at[1] >= seatY && at[1] <= seatY + SEATED_HEIGHT);
    }

    /**
     * Somebody still seated on a craft that is discarded does not ride on into the next craft built in its
     * claim: the next craft weighs exactly its own hull (SHIPCTL-20).
     *
     * <p>Contract: this fails if production lets the mount of a ship that no longer exists keep its rider,
     * and so carries him onto whatever seat the next ship of that claim has at the same coordinate.</p>
     *
     * <p>No single mutation witnesses that contract any more, and the witness that used to document the
     * tick-side half of it was retired with the discard-side seam: the discard now reaches the mount
     * first, a mount that thaws retires on its own next tick, and vanilla itself dismounts the rider of
     * a dead mount — the rider only reaches the next craft's round if all three fail together, a
     * composite no one mutation reproduces. What the arrange adds is its own discrimination: a rider
     * still on his mount cannot be moved, the mount's passenger glue re-seats him every tick, so the
     * move's own requirement — and the verdict behind it — fail exactly on the mount-carry.</p>
     *
     * <p>The two craft are laid from one fixture on two sites. The first is assembled, an occupant is
     * seated on it, and a round of its own shows him weighed — the positive half that makes the later
     * absence mean something. Then it is discarded, and the arrange MOVES the rider off the claim
     * before the next craft is assembled: parked above the first craft's launchpad, back in the plot
     * the scenario works in. The move is the arrange's declared act, not a rescue of the
     * verdict — it can only take on a rider the discard has set down, because a rider still on his
     * mount is re-seated by the mount's passenger glue every tick, so if production lets the mount
     * keep him the move writes a position the mount overwrites and the rider rides on into the next
     * craft and is weighed. What the pin is left testing is exactly its name, the mount-carry; a
     * body merely STANDING on the next craft's deck is a world this contract cannot hold (the deck
     * holds whatever stands on it, as its own weighing rules say), which is why the arrange, not the
     * verdict, takes him out of it.</p>
     *
     * <p>Why the park sits on the launchpad and nowhere nearer the claim: the allocator keeps
     * claims in a shipyard band millions of blocks out from the plot, and under that band is VOID —
     * a body parked below the hull falls out of the world and no later removal can find him. The
     * launchpad is solid, stands inside the plot the scenario keeps loaded, and is as far from the
     * next craft's stay region as the world has room for.</p>
     *
     * <p>The rider's chunk is held for the move and released after it: a discarded craft's claim no
     * longer keeps its chunks resident, and a rider frozen in an unloaded chunk is beyond the loaded
     * list no verb can resolve.</p>
     *
     * <p>The verdict is the second craft's physics record after a round of its own, against the first
     * craft's record before anybody sat: the round is where crew reaches the physics, so an earlier
     * read could miss a rider who had not been weighed yet. Beside it the run reads the frame's own
     * crew term on both craft and who stands in the seat's vicinity after the next craft's round —
     * the numbers that say WHICH way a rider ever reaches the next craft, riding his mount or
     * standing held on its deck — and prints them on a green run too.</p>
     *
     * <p>What it does not see: where the rider is set down before the move, and a ship that crosses
     * rather than being discarded (a crossing takes its crew off their mounts itself).</p>
     */
    @Pins("SHIPCTL-20")
    @Test
    public void aRiderOfADiscardedCraftIsNotCarriedIntoTheNextCraftOfItsClaim() throws Exception {
        FixtureSite firstSite = plot().siteAt(4, 4);
        FixtureSite nextSite = plot().siteAt(36, 4);
        Reply fixture = lay(firstSite, "with-pilot-deck", "the craft that will be discarded with a rider aboard");
        int[] seatOffset = fixture.intArray("pilotSeatFromFlightComputer");
        requireArranged("the fixture must say where its pilot seat stands: " + fixture,
                seatOffset != null && seatOffset.length == 3);
        AssembledCraft first = assembleLaid(firstSite, fixture, "the craft that will be discarded");
        Reply empty = Reply.of(read("stellurgytest vs ship-info " + DIM + " id " + first.physicsId).raw());
        requireArranged("the first craft's physics record must answer its mass: " + empty, empty.has("massKg"));
        double hullKg = empty.number("massKg");
        int seatX = first.afcX + seatOffset[0];
        int seatY = first.afcY + seatOffset[1];
        int seatZ = first.afcZ + seatOffset[2];

        String rider = seatAnOccupant(seatX, seatY, seatZ, "an occupant must be seated on the first craft");
        // Marked AFTER the occupant sits, and the wait selects the round that WEIGHED him, not the
        // first round after the seating: the pair is seated on the seat's raw subspace coordinate
        // and only reaches the seat's live world position on the mount's next tick, so a round that
        // fires inside that gap weighs an empty hull — measured 2026-12-16, when the first round
        // after the seating answered the empty mass and the seating require failed on it.
        long seatedMark = events.markInstrumented();
        events.awaitMatching(seatedMark, "flight_model_changed",
                reply -> anyHeavier(reply, first.durable, hullKg),
                "for the first craft, solved for more than the " + hullKg + " kg it weighed empty",
                "the flight computer must weigh the rider seated aboard — the readout's mass must"
                        + " GROW by him", LINK_BUDGET_TICKS);
        ArrangementFailure.arranged(() -> events.awaitRecordWithFields(seatedMark, "ship_mass_measured",
                "a round of the first craft must run with its occupant seated", ROUND_BUDGET_TICKS,
                "ship", first.physicsId, "path", "round"));
        Reply ridden = Reply.of(read("stellurgytest vs ship-info " + DIM + " id " + first.physicsId).raw());
        requireArranged("the occupant must be weighed aboard the first craft before it is discarded: " + ridden
                + " against the empty " + hullKg + " kg", ridden.number("massKg") > hullKg + CREW_MASS_BAND);
        double seatedCrewKg = Reply.of(readout(first, "the first craft with its rider aboard").object("mass"))
                .number("crewKg");

        Disposal.ship(c -> arrange(c).raw(), events, DIM, first.physicsId);
        // Hold the seat's chunk for the move: the discarded craft's claim no longer keeps it
        // resident, and a rider frozen in an unloaded chunk is beyond the loaded list no verb can
        // resolve.
        Reply held = Reply.of(arrange("stellurgytest chunk forceload " + DIM + " " + (seatX >> 4) + " "
                + (seatZ >> 4)).raw());
        requireArranged("the seat's chunk must be held while the rider is taken off the claim: " + held,
                held.ok());
        Reply moved = Reply.of(arrange("stellurgytest entity set-pos " + DIM + " " + rider
                + " " + (firstSite.x + 2.5) + " " + (firstSite.y + HEIGHT + 1) + " "
                + (firstSite.z + 2.5)).raw());
        requireArranged("the rider the discard set down must be moved off the claim: " + moved, moved.ok());
        requireArranged("the rider must be parked above the first craft's launchpad at "
                        + (firstSite.x + 2.5) + "," + (firstSite.y + HEIGHT + 1) + "," + (firstSite.z + 2.5)
                        + " — a rider still on his mount is re-seated by the mount each tick, and a move the"
                        + " mount overwrites is the mount-carry this pin exists for: " + moved,
                Math.abs(moved.number("posX") - (firstSite.x + 2.5)) <= 1.0e-6
                        && Math.abs(moved.number("posY") - (firstSite.y + HEIGHT + 1)) <= 1.0e-6
                        && Math.abs(moved.number("posZ") - (firstSite.z + 2.5)) <= 1.0e-6);
        Reply letGo = Reply.of(arrange("stellurgytest chunk release " + DIM + " " + (seatX >> 4) + " "
                + (seatZ >> 4)).raw());
        requireArranged("the seat chunk's hold must be released once the rider is off the claim: " + letGo,
                letGo.ok());

        AssembledCraft next = assembleLaid(nextSite, lay(nextSite, "with-pilot-deck", "the claim's next craft"),
                "the claim's next craft");
        requireArranged("the next craft must be handed the discarded craft's claim — its flight computer at "
                        + first.afcX + "," + first.afcY + "," + first.afcZ + ", it is at " + next.afcX + ","
                        + next.afcY + "," + next.afcZ,
                next.afcX == first.afcX && next.afcY == first.afcY && next.afcZ == first.afcZ);

        long nextMark = events.markInstrumented();
        ArrangementFailure.arranged(() -> events.awaitRecordWithFields(nextMark, "ship_mass_measured",
                "a round of the next craft must run, weighing whoever it carries", ROUND_BUDGET_TICKS,
                "ship", next.physicsId, "path", "round"));
        Reply weighed = Reply.of(read("stellurgytest vs ship-info " + DIM + " id " + next.physicsId).raw());
        requireArranged("the next craft's physics record must answer its mass: " + weighed, weighed.has("massKg"));
        double nextCrewKg = Reply.of(readout(next, "the claim's next craft").object("mass")).number("crewKg");
        Reply atSeat = Reply.of(read("stellurgytest entity near " + DIM + " " + seatX + " " + seatY + " "
                + seatZ + " 4 ArmorStand").raw());
        measured("rider of a discarded craft", "seatedCrewKg=" + seatedCrewKg, "nextCrewKg=" + nextCrewKg,
                "armorStandsInSeatVicinity=" + atSeat.integer("count"), "move=" + moved,
                "firstEmptyKg=" + hullKg, "nextRecordKg=" + weighed.number("massKg"));
        assertEquals("the next craft of the claim must weigh only its own hull (" + hullKg + " kg, its twin's"
                        + " before anybody sat); a rider left on the discarded craft's mount rides on into it."
                        + " Its record after a round: " + weighed + " — the frame's own crew term says "
                        + nextCrewKg + " kg and the seat's vicinity holds " + atSeat.integer("count")
                        + " armor stand(s)",
                hullKg, weighed.number("massKg"), CREW_MASS_BAND);
    }

    // ================================================================================================
    // 3. GRAVITY
    // ================================================================================================

    /**
     * Where a released craft is lifted to: a hundred blocks above the open-air band. The launchpad
     * stays behind as WORLD blocks directly under the lift, and at fifty the Earth craft landed on it —
     * measured 2026-09-29: 42.85 blocks in one run against 59.43 in the next, the difference being the
     * pad.
     */
    private static final int RELEASE_ALTITUDE = FixtureSite.OPEN_AIR_Y + 100;

    /**
     * How much a HELD craft may drift either way, in blocks. A hold that leaks this much is not one;
     * measured 0.0 over 61 ticks (2026-09-29).
     */
    private static final double HELD_TOLERANCE = 2.0;

    /**
     * How far a released craft must sink to count as falling, in blocks. Far above the drift of a hold
     * and far below what free fall covers in the window — at the configured field a released craft
     * covers about 110 blocks in 60 ticks (measured 2026-08-19; 88.7 to 128.3 in 61 ticks from a
     * standing release across four runs on 2026-09-29 — a spread whose cause is not established, and
     * which this bound does not care about) — so the assertion is about WHETHER the craft is released,
     * not how fast; the rate is a balance number and not pinned here.
     */
    private static final double FELL = 4.0;

    /**
     * The window each leg of the Flight Assist scenario is watched over, in server ticks. Measured
     * 2026-10-04: held drift 0.0 and a released fall of 85.4 blocks in 61 ticks — twenty times
     * {@link #FELL}, and still short of the hundred blocks of air under {@link #RELEASE_ALTITUDE}.
     */
    private static final int ASSIST_SAMPLE_TICKS = 60;

    /**
     * EXPERIMENT dose, game ticks: how long a craft's hold is given to arrest the fall it took between being
     * lifted and being flown — a craft only built is released, so it falls from the lift until its hold is
     * armed. A second of it: the fall is under one wall second of free fall at its arming (32 blocks/s at most),
     * and the craft's hover surplus stops that within a fraction of a second. Its sufficiency is not trusted
     * to this number: the held window after it says whether the craft is at rest.
     */
    private static final int HOLD_ARREST_TICKS = 20;

    /**
     * The gravity the authored body is given, as a fraction of the configured field. A quarter is far
     * enough from one that no plausible tolerance can hide it, and far enough from zero that the
     * craft must still visibly fall — a body a test cannot tell apart from a void would witness
     * nothing about magnitude.
     */
    private static final double LOW_GRAVITY = 0.25;

    /**
     * How wide a ratio band counts as agreement, as a factor either side of {@link #LOW_GRAVITY}. It
     * refuses everything the scenario exists to catch: an unscaled field lands at 1.0, twice the upper
     * bound, and a multiplier applied twice lands at 0.0625, half the lower one. The measured ratio
     * sits near the multiplier — 0.2500 on 2026-09-29, 0.2134 and 0.2137 on two runs of 2026-10-04 in
     * the shared world; the slack is for the call-apart reads, not for the physics.
     */
    private static final double RATIO_SLACK = 2.0;

    /**
     * How far the Earth craft must sink for the comparison to mean anything, in blocks. Measured
     * 2026-09-29: 59.43 in 41 ticks; a craft that is held, parked or unsimulated covers none of it.
     */
    private static final double EARTH_FELL_MIN = 10.0;

    /**
     * How long each craft is watched in the two-world comparison, in server ticks — sized against the
     * MEASURED fall rate. A craft released at one standard gravity covers about 110 blocks in 60 ticks
     * here (measured 2026-08-19), which from the release altitude would reach the ground and turn the
     * Earth reading into a landing rather than a fall. Forty leaves it around fifty blocks down with
     * clear air beneath it, and still drops the low-gravity craft far enough that its fall cannot be
     * confused with a hold's drift.
     */
    private static final int COMPARISON_SAMPLE_TICKS = 40;

    /**
     * How far the cell craft may drift vertically and still count as not falling, in blocks. At the
     * configured field a released craft covers about 110 blocks in 60 ticks (measured 2026-08-19), so
     * a cell handed a planet's gravity sinks tens of blocks in this window, not two. Measured in a cell
     * 2026-09-29: 0.27 over 41 ticks.
     */
    private static final double STILL_TOLERANCE = 2.0;

    /** The velocity the cell craft's flight computer is commanded to realize for the control, blocks/second. */
    private static final double DRIVE_VZ = 4.0;

    /**
     * How far the cell craft must travel under that command before its stillness means anything, in
     * blocks. At the commanded rate the window covers {@code DRIVE_VZ x CELL_SAMPLE_TICKS / 20} = 8
     * blocks; the bar is well under that so the controller's ramp-up does not decide it, and far above
     * the drift of a craft nobody simulates. Measured 2026-09-29: 7.9 over 41 ticks.
     */
    private static final double DRIVE_MIN_TRAVEL = 3.0;

    /**
     * The window each leg of the cell scenario is watched over, in server ticks. Measured 2026-10-04:
     * the released craft sank 0.0 and the driven one travelled 7.91 blocks in 41 ticks, against the
     * {@link #DRIVE_MIN_TRAVEL} of 3.0 the control needs.
     */
    private static final int CELL_SAMPLE_TICKS = 40;

    /**
     * What the rocket fixture leaves behind after an assembly takes its craft: the 6x6 launchpad (36),
     * the structure tower (7 high, since the variant's scan tops out there), the builder and its power
     * plug — {@code handleFixture}'s own placements.
     */
    private static final int SCAFFOLDING_BLOCKS = 36 + 7 + 2;

    /**
     * Flight Assist is the unmanned mode switch: with it ON an unpiloted craft that has been flown holds,
     * with it OFF the craft is released and falls. (The hold is armed by a pilot's command, so the craft
     * is flown before it is asked to hold — {@link #hold}.)
     *
     * <p>A ship left at altitude with nobody at the controls used not to fall — and not because anything
     * was holding it up. The solver steps only bodies whose physics has been switched on, and that switch
     * was thrown by the flight computer only after a craft had been FLOWN once. A newly built ship
     * therefore hung in the air, and the state read from outside as station-keeping while in fact the
     * craft was not being simulated at all. An assembled craft is simulated from its assembly now, and
     * Flight Assist alone decides whether it holds.</p>
     *
     * <p>Both directions, in one run. "It fell" alone would pass on a build where a craft can no longer
     * hold at all — which would be a worse defect than the one being fixed, and invisible to a one-sided
     * test. So the same craft is held with Flight Assist ON first and asserted NOT to move, then released
     * and asserted to fall. The control comes first deliberately: if the hold is already broken, the test
     * says so instead of reporting a successful fall.</p>
     */
    @RedWitness(verdict = "the hold", member = "TileAdvancedFlightComputer#commandCruise",
            at = "this.stationKeeping = true;", replacedBy = "",
            fails = "with Flight Assist ON an unpiloted craft must keep station", on = "2026-10-19")
    @RedWitness(verdict = "the fall", member = "TileAdvancedFlightComputer#setFlightAssistEnabled",
            at = "this.flightAssistEnabled = enabled;", replacedBy = "",
            fails = "with Flight Assist OFF and nobody at the controls", on = "2026-10-19")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), HOLD_ARREST_TICKS);",
            why = "the dose the freshly armed hold is given to stop the fall since the lift; the held window"
                    + " read after it is the control that it did")
    @Wait(shape = Wait.Shape.WINDOW, at = "long heldTicks = GameTicks.advanceObserved(client(),"
            + " GameTicks.server(), ASSIST_SAMPLE_TICKS);",
            why = "the altitude is read before and after this stretch and the claim is an UPPER bound on the"
                    + " difference, so a longer stretch than asked can only make a leaking hold show.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "long fallTicks = GameTicks.advanceObserved(client(),"
            + " GameTicks.server(), ASSIST_SAMPLE_TICKS);",
            why = "the dose is ASSIST_SAMPLE_TICKS of release. The claim is a LOWER bound, which extra ticks make"
                    + " easier — but only for a craft that is falling at all: a held one does not sink further"
                    + " for being watched longer, and a released one clears FELL many times over.")
    public void flightAssistDecidesWhetherAnUnpilotedCraftHoldsOrFalls() throws Exception {

        String asm = pressShip(site(), RocketFixture.placeAt(site(), c -> arrange(c).raw(),
                "with-pilot-seat", 4, 12, "the craft that is held and then released is built here"));
        String shipId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(),
                events, DIM, ShipIdentity.nameFromAssembly(asm), LINK_BUDGET_TICKS));
        ShipLift.toAltitude(commands(), events, client(), DIM, shipId, RELEASE_ALTITUDE,
                "a craft released on its pad lands on the pad at once, which reads as holding");

        // --- first half: Flight Assist ON must HOLD ----------------------------------------------
        Released craft = new Released(DIM, shipId);
        hold(craft);
        GameTicks.advanceObserved(client(), GameTicks.server(), HOLD_ARREST_TICKS);
        double heldFrom = altitudeOf(craft);
        long heldTicks = GameTicks.advanceObserved(client(), GameTicks.server(), ASSIST_SAMPLE_TICKS);
        double heldTo = altitudeOf(craft);
        assertTrue("with Flight Assist ON an unpiloted craft must keep station,"
                        + " and this one moved from " + heldFrom + " to " + heldTo + " in " + heldTicks
                        + " ticks. Without a working hold, the fall asserted below would say nothing - a"
                        + " craft that cannot hold falls whatever the mode switch does.",
                Math.abs(heldFrom - heldTo) <= HELD_TOLERANCE);

        // --- the subject: Flight Assist OFF must RELEASE ------------------------------------------
        release(craft);
        double releasedFrom = altitudeOf(craft);
        long fallTicks = GameTicks.advanceObserved(client(), GameTicks.server(), ASSIST_SAMPLE_TICKS);
        double fellTo = altitudeOf(craft);
        measured("flight assist", "held drift " + (heldFrom - heldTo) + " in " + heldTicks + " ticks",
                "released fall " + (releasedFrom - fellTo) + " in " + fallTicks + " ticks");

        assertTrue("with Flight Assist OFF and nobody at the controls the craft must be RELEASED and"
                        + " fall, but it sank only " + (releasedFrom - fellTo) + " blocks in "
                        + fallTicks + " ticks (from " + releasedFrom + " to " + fellTo + "). Either the"
                        + " controller is still commanding a hover with the assist off, or the craft's"
                        + " physics was never switched on - the two produce the same reading from here"
                        + " and both mean the mode switch is not the mode switch.",
                releasedFrom - fellTo >= FELL);
    }

    /**
     * Gravity is a property of the world a craft is in, and its MAGNITUDE is that world's own
     * gravitational multiplier: a released ship over a quarter-gravity body sinks a quarter as far in
     * the same time as one released over Earth.
     *
     * <p>{@link #flightAssistDecidesWhetherAnUnpilotedCraftHoldsOrFalls} pins that a released craft
     * falls at all — on Earth. That leaves the whole point of a per-world field unobserved: every craft
     * could be falling at one standard gravity everywhere and that scenario would be just as green.</p>
     *
     * <p>Two worlds at once, not one world twice. The two craft are released in the same window, in two
     * worlds, and read separately. Two sequential runs in one world — flip the multiplier, drop again —
     * would pass equally well on a build where gravity is a single global that the last write wins,
     * which is precisely the defect this mechanic exists to rule out.</p>
     *
     * <p>The measurement is a RATIO, and that is what makes it a contract test rather than a pin on
     * today's numbers. The solver adds {@code gravity x mass x dt} and then scales velocity by a drag
     * factor, so the fall is linear in the field and mass-invariant: measured 2026-09-29 over 41 ticks,
     * Earth 59.43 blocks and the quarter-gravity body 14.86, a ratio of 0.2500.</p>
     *
     * <p>The premises are gated before the subject is measured, in order: the low-gravity body really
     * carries the multiplier asked for; both craft became ships; both HOLD with Flight Assist on; and the
     * Earth craft, once released, really falls. The hold is an ABSOLUTE drift, in both directions: if
     * the feed-forward were left on Earth's field while the solver used the body's, a held craft over a
     * quarter-gravity body would CLIMB by the difference.</p>
     *
     * <p>Pins STAT-14 (gravity is a per-world field supplied through one port: the craft over the
     * quarter-gravity body falls at that body's ratio — the magnitude half;
     * {@link #flightAssistDecidesWhetherAnUnpilotedCraftHoldsOrFalls} holds the falls-at-all control
     * on Earth).</p>
     */
    @Pins("STAT-14")
    @RedWitness(member = "StellurgyWorldGravity#of(World,Vec3d)", at = "return VSConfig.gravity().mul(perG, new Vector3d());",
            replacedBy = "return VSConfig.gravity();", fails = "a craft released over a body of gravity",
            on = "2026-10-19")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advanceObserved(client(), GameTicks.server(), HOLD_ARREST_TICKS);",
            why = "the dose the freshly armed holds are given to stop the falls since the lifts; the held window"
                    + " read after it is the control that they did")
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceObserved(client(), GameTicks.server(),"
            + " COMPARISON_SAMPLE_TICKS); double earthHeldY = altitudeOf(earth), lowHeldY = altitudeOf(low);",
            why = "both altitudes are read before and after this stretch and the claim is an UPPER bound on each"
                    + " difference, so a longer stretch than asked can only make a leaking hold show.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "long fallTicks = GameTicks.advanceObserved(client(),"
            + " GameTicks.server(), COMPARISON_SAMPLE_TICKS);",
            why = "the dose is COMPARISON_SAMPLE_TICKS of release for both craft at once. The subject is a RATIO"
                    + " of two falls over the same ticks, so the box delivering more of them changes both"
                    + " numbers together and not the verdict.")
    public void aCraftOverALowGravityBodyFallsInProportionToThatBodysGravity() throws Exception {

        int lowGravityDim = authorLowGravityBody();

        // Each craft is flown as soon as it is up: a craft only built is released, and left so while the
        // other is built it falls back onto its pad and parks there.
        Released earth = buildAndLift(plot().site(), "the craft released over Earth is built here");
        hold(earth);
        Released low = buildAndLift(plot().inDimension(lowGravityDim).site(),
                "the craft released over the low-gravity body is built here");
        hold(low);

        // --- premise: both craft are simulated, controllable, and at rest ---------------------------
        GameTicks.advanceObserved(client(), GameTicks.server(), HOLD_ARREST_TICKS);
        double earthFrom = altitudeOf(earth), lowFrom = altitudeOf(low);
        long heldTicks = GameTicks.advanceObserved(client(), GameTicks.server(), COMPARISON_SAMPLE_TICKS);
        double earthHeldY = altitudeOf(earth), lowHeldY = altitudeOf(low);
        requireHeld(earth, earthFrom, earthHeldY);
        requireHeld(low, lowFrom, lowHeldY);
        // From here the held reading is the release point: it is the last one taken while the craft
        // was demonstrably at rest, so the distance measured below is a fall and not the tail of
        // whatever the craft was doing when it arrived.

        // --- release both in the same window --------------------------------------------------------
        release(earth);
        release(low);
        long fallTicks = GameTicks.advanceObserved(client(), GameTicks.server(), COMPARISON_SAMPLE_TICKS);
        double earthFell = earthHeldY - altitudeOf(earth);
        double lowFell = lowHeldY - altitudeOf(low);
        measured("gravity", "both held over " + heldTicks + " ticks", "earth fell " + earthFell, "dim " + low.dim + " (gravity " + LOW_GRAVITY
                + ") fell " + lowFell, fallTicks + " ticks", "ratio " + (lowFell / earthFell));

        // --- control: the Earth craft must fall, or the comparison below is between two non-events --
        requireArranged("CONTROL: released over Earth the craft must fall, and this one moved "
                        + earthFell + " blocks in " + fallTicks + " ticks. Until a released craft"
                        + " demonstrably falls here, the low-gravity craft holding still would say"
                        + " nothing about gravity - it is what a craft that was never released, or"
                        + " never simulated, looks like too.",
                earthFell >= EARTH_FELL_MIN);

        // --- the subject: the same release over a quarter-gravity body ------------------------------
        double ratio = lowFell / earthFell;
        assertTrue("a craft released over a body of gravity " + LOW_GRAVITY + " must fall that"
                        + " fraction of what the same release covers over Earth, but it fell "
                        + lowFell + " blocks against Earth's " + earthFell + " - a ratio of " + ratio
                        + ", outside [" + (LOW_GRAVITY / RATIO_SLACK) + ", "
                        + (LOW_GRAVITY * RATIO_SLACK) + "]. A ratio near 1 means the body's"
                        + " multiplier never reached the solver and every world is still one standard"
                        + " gravity; a ratio near 0 means the craft over the low-gravity body is not"
                        + " falling at all, which is a different defect from a weak field.",
                ratio >= LOW_GRAVITY / RATIO_SLACK && ratio <= LOW_GRAVITY * RATIO_SLACK);
    }

    /**
     * A space cell has no gravity, so a craft released in one does not fall.
     *
     * <p>The per-world gravity field answers three ways: a registered body scales the configured vector
     * by its own multiplier, a foreign or vanilla world gets that vector unchanged, and a space cell gets
     * ZERO. The cell is the case a player spends the whole tier-2 game inside.</p>
     *
     * <p>Why "it did not move" needs a control, here more than anywhere: in a cell there is nothing to
     * hold against, and <b>a craft in zero gravity is indistinguishable from a craft nobody is
     * simulating</b> — both sit exactly still, both report zero velocity. So stillness is believed only
     * once the same craft is shown to be under the solver's hand: it is DRIVEN through its own flight
     * computer, and it must translate. The drive is the computer's realized-force channel
     * ({@code force-vel-by-id}) and not a raw velocity write, which the substrate overwrites every step
     * and which moves nothing ({@code VSShipMotionServerTest} pins exactly that).</p>
     *
     * <p>The release is a premise, linked on the branch the flight computer took ({@code unmanned_mode},
     * a test mixin at that branch): in a cell a HELD craft is as still as a released one and cancels any
     * field it is given, so without the link a broken release would leave this verdict unable to fail.</p>
     */
    @RedWitness(verdict = "the stillness", member = "StellurgyWorldGravity#of(World,Vec3d)", at = "return WEIGHTLESS;",
            replacedBy = "return VSConfig.gravity();", fails = "a released craft in a space cell must keep its altitude",
            on = "2026-10-19")
    @RedWitness(verdict = "the release link", member = "TileAdvancedFlightComputer#setFlightAssistEnabled",
            at = "this.flightAssistEnabled = enabled;", replacedBy = "",
            fails = "the craft's flight computer must take the release branch", on = "2026-10-19")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "long stillTicks = GameTicks.advanceObserved(client(),"
            + " GameTicks.server(), CELL_SAMPLE_TICKS);",
            why = "the altitude is read before and after this stretch and the claim is an UPPER bound on the"
                    + " difference, so a longer stretch than asked can only make a real field show.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "long driven = GameTicks.advanceObserved(client(),"
            + " GameTicks.server(), CELL_SAMPLE_TICKS);",
            why = "the dose is CELL_SAMPLE_TICKS of commanded drive, and the claim is a LOWER bound — so the bar"
                    + " is scaled by the ticks this box delivered and the rate it demands is fixed.")
    public void aReleasedCraftInACellKeepsItsAltitude() throws Exception {

        // A craft that can FLY, built in the cell: the transit stack's empty origin cell, and the
        // catalogue's piloted fixture assembled in it by the real assembler. The control below drives
        // the craft, and a craft is driven only through actuators aboard — the piloted transit setup's
        // bare 3x3 deck has none (the probe's own note on `transit-setup-empty` says so), and against
        // it the control measured 0.0 blocks in 41 ticks on 2026-09-30.
        TransitSetup setup = TransitSetup.empty(c -> arrange(c).raw());
        int cellDim = setup.originDim;
        FixtureSite site = plot().inDimension(cellDim).site();
        String asm = pressShip(site, RocketFixture.placeAt(site, c -> arrange(c).raw(),
                "with-pilot-seat", 2, 12, "the craft released in the cell stands in this volume"));
        String shipId = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events,
                cellDim, ShipIdentity.nameFromAssembly(asm), LINK_BUDGET_TICKS));

        // THE ASSEMBLER'S SCAFFOLDING GOES, because it is a floor. The fixture lays a launchpad one
        // block under the hull, a structure tower beside it and a builder with its power plug, and the
        // assembly takes only the craft — so a released craft that "keeps its altitude" might only be
        // standing on the pad. The volume is the fixture's own footprint (pad x..x+5 / z..z+5 at the
        // site's y, tower at x-1 up to y+6, builder and plug at z-1), and the fill's `placed` is how
        // many blocks were standing in it.
        String cleared = arrange("stellurgytest fill " + cellDim + " " + (site.x - 1) + " " + site.y + " "
                + (site.z - 1) + " " + (site.x + 5) + " " + (site.y + 6) + " " + (site.z + 5)
                + " minecraft:air").raw();
        requireArranged("the assembler's pad, tower, builder and plug must be removed from under the"
                        + " craft — " + SCAFFOLDING_BLOCKS + " blocks — before it is released: " + cleared,
                Reply.of(cleared).ok() && Reply.of(cleared).integer("placed") == SCAFFOLDING_BLOCKS);

        // A craft placed by a paste is rigid until something hands it back, and a rigid craft is
        // exactly as still as a weightless one.
        String unparked = arrange("stellurgytest vs unpark-by-id " + cellDim + " " + shipId).raw();
        requireArranged("the pasted craft must be handed back to physics: " + unparked,
                Reply.of(unparked).ok());

        // Release it: Flight Assist off is what hands an unpiloted craft to the field, whatever the
        // field turns out to be. Over a planet this is what makes it fall.
        // In a cell the release cannot be SEEN in the craft's motion — a held craft is as still as a
        // released one — and a held craft would cancel any field the cell were wrongly given, so the
        // stillness below would be true for the wrong reason. So the release is linked on the branch
        // the flight computer TOOK, recorded by a test mixin at that branch, for this craft's own
        // computer, from a mark taken before the command.
        Reply model = Reply.of(read("stellurgytest vs flight-model-by-id " + cellDim + " " + shipId).raw());
        requireArranged("the craft must resolve its own flight computer, whose decision is read: "
                + model, model.bool("found"));
        String afcX = String.valueOf(model.integer("afcX"));
        String afcY = String.valueOf(model.integer("afcY"));
        String afcZ = String.valueOf(model.integer("afcZ"));
        // A craft nobody has flown is released already, so releasing it changes nothing and the branch
        // it takes is not news. It is FLOWN first — the hold armed by a pilot's command — and seen to
        // hold, so that the release below is a decision the computer makes in this window.
        Released craft = new Released(cellDim, shipId);
        long holdMark = events.markInstrumented();
        hold(craft);
        ArrangementFailure.arranged(() -> events.awaitMatching(holdMark, "unmanned_mode",
                reply -> Events.anyRecordHasAll(reply, "mode", "held", "afcX", afcX, "afcY", afcY,
                        "afcZ", afcZ),
                "held, for this craft's flight computer at " + afcX + "," + afcY + "," + afcZ,
                "a flown craft with Flight Assist on must hold before its release can be seen",
                LINK_BUDGET_TICKS));
        long releaseMark = events.markInstrumented();
        release(craft);
        ArrangementFailure.arranged(() -> events.awaitMatching(releaseMark, "unmanned_mode",
                reply -> Events.anyRecordHasAll(reply, "mode", "released", "afcX", afcX, "afcY", afcY,
                        "afcZ", afcZ),
                "released, for this craft's flight computer at " + afcX + "," + afcY + "," + afcZ,
                "the craft's flight computer must take the release branch before its stillness can"
                        + " say anything about the field — a held craft cancels any field it is given",
                LINK_BUDGET_TICKS));

        // --- the subject: released, over nothing, it must keep its altitude ------------------------
        ShipInfo atRelease = ShipInfo.byId(c -> read(c).raw(), cellDim, shipId);
        double before = atRelease.y;
        long stillTicks = GameTicks.advanceObserved(client(), GameTicks.server(), CELL_SAMPLE_TICKS);
        ShipInfo afterStill = ShipInfo.byId(c -> read(c).raw(), cellDim, shipId);
        double after = afterStill.y;
        double sank = before - after;

        // --- the control, taken AFTER the reading and asserted BEFORE it ---------------------------
        // Taken second so the drive cannot disturb the altitude it is vouching for, and asserted first
        // so a craft nobody is simulating fails HERE, on a leg that says so.
        double zBefore = ShipInfo.byId(c -> read(c).raw(), cellDim, shipId).z;
        requireArranged("could not command the craft's flight computer: the control leg cannot run",
                Reply.of(arrange("stellurgytest vs force-vel-by-id " + cellDim + " " + shipId + " 0 0 "
                        + DRIVE_VZ).raw()).bool("afcResolved"));
        long driven = GameTicks.advanceObserved(client(), GameTicks.server(), CELL_SAMPLE_TICKS);
        double travelled = Math.abs(ShipInfo.byId(c -> read(c).raw(), cellDim, shipId).z - zBefore);
        double required = DRIVE_MIN_TRAVEL * driven / CELL_SAMPLE_TICKS;
        measured("cell", "sank " + sank + " in " + stillTicks + " ticks",
                "driven " + travelled + " in " + driven + " ticks", "at release " + atRelease.raw(),
                "after " + afterStill.raw());

        requireArranged("CONTROL: the craft must be under the solver's hand for its stillness to"
                        + " mean anything. Commanded at " + DRIVE_VZ + " blocks/s it moved " + travelled
                        + " blocks in " + driven + " ticks, needing " + required + ". In zero gravity a"
                        + " craft nobody simulates sits exactly as still as one that is weightless, so"
                        + " the stillness measured above would be true for the wrong reason.",
                travelled >= required);

        assertTrue("a released craft in a space cell must keep its altitude: there is nothing for it to"
                        + " fall towards, and the field a cell supplies is zero. This one moved " + sank
                        + " blocks vertically in " + stillTicks + " ticks (from " + before + " to "
                        + after + "). Tens of blocks is what the configured field would produce, i.e."
                        + " the cell being handed a planet's gravity.",
                Math.abs(sank) <= STILL_TOLERANCE);
    }

    /**
     * A freshly generated planet, given a known gravity through the ordinary planet command. The
     * generator rolls a multiplier at random, so the body is authored rather than searched for: a
     * test whose discriminating power depends on what the world generator happened to produce is
     * not a test.
     */
    private int authorLowGravityBody() throws Exception {
        DimList before = DimList.from(c -> read(c).raw());
        arrange("ar planet generate 0 LowGravityWitness");
        int[] added = DimList.from(c -> read(c).raw()).addedSince(before);
        requireArranged("planet generate must add exactly one dim - got "
                + java.util.Arrays.toString(added), added.length == 1);
        int dim = added[0];

        String load = arrange("stellurgytest dim load " + dim).raw();
        requireArranged("the authored body never loaded: " + load, Reply.of(load).bool("loaded"));

        // The SHIPPED command, not a test-only setter: it is what an operator would use, it refuses
        // a dimension that is not a registered body instead of silently writing to Earth's
        // properties, and it publishes the change the way production does.
        arrange("ar planet set " + dim + " gravitationalMultiplier " + LOW_GRAVITY).raw();
        // Read back off the planet registry rather than trusting the command's own reply: what the
        // solver will ask is the registry, and this is the one moment the arrangement can be checked
        // against the same source.
        double gravity = Reply.of(read("stellurgytest planet info " + dim).raw()).number("gravity");
        // Exact: the multiplier is stored as a float, and 0.25 is exact in one.
        requireArranged("the authored body does not carry the gravity it was given (" + gravity + ")",
                gravity == LOW_GRAVITY);
        // A motor's force falls with the outside pressure (C10 STAT-31), and the generator rolls this
        // body's air at random; a thick roll leaves the craft too weak to be built or held, which says
        // nothing about its fall. So the body is given EARTH's air, read off Earth itself, and the two
        // craft differ in gravity alone.
        double earthAir = Reply.of(read("stellurgytest planet info 0").raw()).number("atmosphereDensity");
        arrange("ar planet set " + dim + " atmosphereDensity " + (int) earthAir).raw();
        double bodyAir = Reply.of(read("stellurgytest planet info " + dim).raw()).number("atmosphereDensity");
        requireArranged("the authored body must carry Earth's air (" + earthAir + "), not " + bodyAir,
                bodyAir == earthAir);
        return dim;
    }

    /** Build a craft at {@code site}, then lift it into clear sky and hand it to physics. */
    private Released buildAndLift(FixtureSite site, String what) throws Exception {
        int dim = site.dim;
        String asm = pressShip(site, RocketFixture.placeAt(site, c -> arrange(c).raw(), "with-pilot-seat", 4, 12, what));
        String id = ArrangementFailure.arranged(() -> ShipIdentity.awaitPhysicsIdOf(c -> read(c).raw(), events,
                dim, ShipIdentity.nameFromAssembly(asm), LINK_BUDGET_TICKS));
        ShipLift.toAltitude(commands(), events, client(), dim, id, RELEASE_ALTITUDE,
                "a craft released on its pad lands on the pad at once, which reads as not falling");
        return new Released(dim, id);
    }

    /**
     * Flight Assist on, and the craft FLOWN: a cruise of zero is commanded through its computer, which
     * is what a pilot braking to a stop leaves behind. The hold is armed by a pilot's command and by
     * nothing else, so a craft that has only been built holds nothing whatever the switch says.
     */
    private void hold(Released craft) throws Exception {
        requireArranged("could not reach the flight computer of the craft in dim " + craft.dim,
                Reply.of(arrange("stellurgytest vs fa-by-id " + craft.dim + " " + craft.id + " true").raw())
                        .bool("afcResolved"));
        Reply flown = Reply.of(arrange("stellurgytest vs ff-cruise-by-id " + craft.dim + " " + craft.id
                + " 0 0 0").raw());
        // absence is the answer "not flown": a verb that resolves no flight computer answers without the field.
        requireArranged("the craft in dim " + craft.dim + " must be flown — a zero cruise commanded through"
                + " its own computer — before a hold can be asked of it: " + flown,
                flown.boolOr("afcResolved", false));
    }

    private void release(Released craft) throws Exception {
        requireArranged("could not release the craft in dim " + craft.dim,
                Reply.of(arrange("stellurgytest vs fa-by-id " + craft.dim + " " + craft.id + " false").raw())
                        .bool("afcResolved"));
    }

    private void requireHeld(Released craft, double fromY, double heldY) {
        requireArranged("PREMISE: with Flight Assist on the craft in dim " + craft.dim
                        + " must keep station, and this one moved to " + heldY + " from " + fromY
                        + ". Drift DOWN means it is not being held at all, so the fall measured"
                        + " afterwards would not be caused by the release; drift UP means the flight"
                        + " computer is cancelling a field larger than the one the solver applies,"
                        + " which is exactly the disagreement the shared gravity function exists to"
                        + " prevent.",
                Math.abs(fromY - heldY) <= HELD_TOLERANCE);
    }

    /** The craft's own Y, by identity — never "whichever ship is nearest", which a fall would outrun. */
    private double altitudeOf(Released craft) throws Exception {
        return ShipInfo.byId(c -> read(c).raw(), craft.dim, craft.id).y;
    }

    /**
     * A covered nozzle puts no force into the craft, and a free one puts its rated push (ship-flight-model
     * INV-SFM-18) — the world's half of the thruster, whose kernel law INV-SFM-17 is pinned in the unit tier.
     *
     * <p>The hull is {@code wheel-only-hull}: its only device is the reaction wheel, so before the thruster
     * it has no force on any axis, and in the BURST endurance the wheel cancels the torque of one off-centre
     * force — which makes the burst authority of each translation exactly the push of the one nozzle that
     * pushes that way, if it is free. One thruster is placed against the stern-side end tank of the fixture's
     * tank row (mounted on its WEST face, the tank's east face), and one iron block against its SOUTH nozzle,
     * both before the press. Expected, from the clause and the helm frame alone (surge +Z, sway +X, heave
     * +Y; a nozzle pushes against its own direction): the free nozzles NORTH, EAST, UP, DOWN give
     * {@code SURGE_POSITIVE}, {@code SWAY_NEGATIVE}, {@code HEAVE_NEGATIVE}, {@code HEAVE_POSITIVE} the rated
     * push each; the covered SOUTH nozzle leaves {@code SURGE_NEGATIVE} at zero. The free verdicts come
     * first, and they are also the positive the zero is read against: they say the thruster is aboard and
     * surveyed.</p>
     *
     * <p>Tolerance: the clean solve's own residual bound, {@code AllocationTolerances} — 1e-6 of the largest
     * column, here the nozzle's push.</p>
     *
     * <p>What it does not see: the mounting face (the unit tier's), a nozzle covered by a block that is not
     * part of the craft, and a cover added after assembly.</p>
     */
    @Test
    @Pins("INV-SFM-18")
    @RedWitness(verdict = "covered", member = "BlockOmniThruster#addActuators",
            at = "world.isAirBlock(pos.offset(nozzle))", replacedBy = "true",
            fails = "INV-SFM-18: the covered nozzle", on = "2026-10-27")
    @RedWitness(verdict = "free", member = "BlockOmniThruster#addActuators", at = "free.add(nozzle);",
            replacedBy = "", fails = "INV-SFM-18: a free nozzle", on = "2026-10-27")
    public void aCoveredNozzlePutsNoForceIntoTheCraft() throws Exception {
        String what = "a wheel-only hull with one omnidirectional thruster, one nozzle covered";
        FixtureSite site = site();
        Reply fixture = lay(site, "wheel-only-hull", what);
        // The fixture's tank row runs along x at the craft's centre line, two courses up from the pad;
        // its east end is site.x + 4, so the thruster stands just past it.
        int x = site.x + 5;
        int y = site.y + 2;
        int z = site.z + 3;
        Reply thruster = arrange("stellurgytest place " + DIM + " " + x + " " + y + " " + z
                + " stellurgy:omniThruster " + net.minecraft.util.EnumFacing.WEST.getIndex());
        requireArranged(what + " — the thruster must be placed: " + thruster,
                thruster.ok() && thruster.bool("placed"));
        Reply cover = arrange("stellurgytest place " + DIM + " " + x + " " + y + " " + (z + 1)
                + " minecraft:iron_block");
        requireArranged(what + " — the block covering its south nozzle must be placed: " + cover,
                cover.ok() && cover.bool("placed"));

        AssembledCraft craft = assembleLaid(site, fixture, what);
        Reply model = readout(craft, what);

        double push = dev.stannismod.stellurgy.ship.control.OmniThruster.THRUST_PER_NOZZLE_N;
        double tolerance = 1e-6 * push;
        for (String free : new String[]{"SURGE_POSITIVE", "SWAY_NEGATIVE", "HEAVE_POSITIVE", "HEAVE_NEGATIVE"}) {
            assertEquals("INV-SFM-18: a free nozzle puts its rated push into the craft — " + free + " "
                    + live(model, free), push, live(model, free).number("burst"), tolerance);
        }
        assertEquals("INV-SFM-18: the covered nozzle puts no force into the craft — SURGE_NEGATIVE "
                + live(model, "SURGE_NEGATIVE"), 0.0D, live(model, "SURGE_NEGATIVE").number("burst"), tolerance);
    }

    /** A craft the gravity family holds and releases: its world and its identity, nothing nearer. */
    private static final class Released {
        final int dim;
        final String id;

        Released(int dim, String id) {
            this.dim = dim;
            this.id = id;
        }
    }

    // ---- 9. a parked craft against the shape of the terrain it stands on (INV-VSK-23) -----------------

    /**
     * The craft of this family: the large hull the fixture verb lays as {@code with-pilot-seat-on-slab} — a
     * tier-2 craft standing on a floor of iron one block thick, from the pad's second row and column to its
     * last ({@code FixtureVerbs#handleFixture}, the slab layout). The floor is the hull's whole underside,
     * so what the terrain does to the hull it does to that one flat face, and a wall or an edge can be laid
     * against it after assembly where nothing else of the craft is near.
     */
    private static final String PARKED_SLAB = "with-pilot-seat-on-slab";

    /** The floor's first and last cell along each horizontal axis, counted from the site's corner (the layout above). */
    private static final int FLOOR_FIRST = 1;
    private static final int FLOOR_LAST = 15;

    /**
     * A third of the floor's length, in cells: how much of it overhangs the edge when the craft's mass is over its
     * support, and how much of it stays on the pad when its mass lies past the edge. Whether the centre of mass
     * then lies on the side each scenario needs is measured, never assumed from this.
     */
    private static final int FLOOR_THIRD = (FLOOR_LAST - FLOOR_FIRST + 1) / 3;

    /** The pad's last cell along each horizontal axis, counted from the site's corner: it is 16 cells a side. */
    private static final int SLAB_PAD_LAST = 15;

    /** The pad's own block, the terrain a parked craft of this family stands on. */
    private static final String SLAB_PAD_BLOCK = "stellurgy:launchpad";

    /**
     * How far past a 6-cell pad's footprint this family's working volume reaches, in blocks. A site measures
     * its volume from {@link FixtureSite#PAD}; the slab pad's far side is {@link #SLAB_PAD_LAST} from the
     * corner, so this reaches one cell of air beyond it.
     */
    private static final int PARKED_HALO = SLAB_PAD_LAST + 1 - FixtureSite.PAD;

    /**
     * INV-VSK-15's bound, which INV-VSK-23 takes: under one texture pixel of drift an hour. A pixel is a
     * sixteenth of a block, the least a player can see a block move by.
     */
    private static final double DRIFT_BLOCKS_PER_HOUR = 1.0 / 16.0;

    /** An hour of play in game ticks: vanilla's twenty ticks a second, times 3600. */
    private static final double TICKS_PER_HOUR = 20.0 * 3600.0;

    /**
     * What "touching" means for a wall laid beside the hull: the hull's face within one texture pixel of the
     * wall's, the same least visible distance the drift bound is counted in.
     */
    private static final double TOUCHING_BLOCKS = 1.0 / 16.0;

    /**
     * What "level" means for the premise of a hull standing flat on its pad: its two ends, the floor's length
     * apart, at heights within one texture pixel of each other — as the slope of its own long axis.
     */
    private static final double LEVEL_SLOPE = (1.0 / 16.0) / (FLOOR_LAST - FLOOR_FIRST + 1);

    /**
     * EXPERIMENT dose between changing the terrain under a parked craft and the first read of its drift, in
     * game ticks, so the window reads the craft parked on the terrain as it now is and not settling onto it.
     * Measured 2026-10-23 (logs/p2-beh-1.log): with a twentieth of this, the overhanging hull's end was still
     * rising back from a 1.4e-3-block dip when the window opened — 2.8e-3 blocks/s at its first step — and was
     * at rest, 1.3e-12 blocks/s, two hundred ticks later; at this dose the same window read 9e-8 blocks an hour
     * (logs/p2-beh-2.log). A dose, never a verdict: on a slower box it only leaves more of the settle outside.
     */
    private static final int RESETTLE_TICKS = 200;

    /**
     * WINDOW span of a parked craft's drift, in game ticks: two of the flight computer's mass rounds
     * ({@link TileAdvancedFlightComputer#MASS_ROUND_TICKS}), so a re-weighing of the hull, and any re-centring
     * of its pose on the centre of mass it brings, falls inside the window rather than beside it. At the
     * bound the craft moves 1.7e-4 blocks in it, which the reading, a double at a coordinate of a few
     * thousand, resolves to eleven orders of magnitude.
     */
    private static final int DRIFT_WINDOW_TICKS = 2 * TileAdvancedFlightComputer.MASS_ROUND_TICKS;

    /**
     * EXPERIMENT dose of a craft whose centre of mass lies past the edge, as samples of its pose and the game
     * ticks between them. Derived: a uniform 15-block slab pivoting on an edge 2.5 blocks from its centre of
     * mass turns with an angular acceleration of g·d / (L²/12 + d²) ≈ 32·2.5 / 25 ≈ 3 rad/s², so it passes the
     * twenty-odd degrees at which its centre of mass sinks below the edge in about half a second and 45° within
     * under one; sixty ticks are three seconds of game time, several times that.
     */
    private static final int TIP_SAMPLES = 30;
    private static final int TIP_SAMPLE_GAP_TICKS = 2;

    /** The world block that stands flush against the hull, and the one the terrain is made of. */
    private static final String WALL_BLOCK = "minecraft:stone";
    private static final String IRON = "minecraft:iron_block";

    /**
     * The large craft parked on its pad, and where its laid blocks went: every block of the build is moved into
     * the ship as one rigid body, so a cell laid at {@code (x, y, z)} is aboard at {@code (x, y, z) + shift}.
     */
    private static final class ParkedSlab {
        final FixtureSite site;
        final AssembledCraft craft;
        final int[] shift;

        ParkedSlab(FixtureSite site, AssembledCraft craft, int[] shift) {
            this.site = site;
            this.craft = craft;
            this.shift = shift;
        }

        /** The hull point aboard that was laid at {@code (site + dx, site + dy, site + dz)}. */
        double[] aboard(double dx, double dy, double dz) {
            return new double[]{site.x + dx + shift[0], site.y + dy + shift[1], site.z + dz + shift[2]};
        }
    }

    /** The registry name of the block at a position, as {@code block at} reads it. */
    private String blockId(double x, double y, double z) throws Exception {
        Reply r = read("stellurgytest block at " + DIM + " " + (int) Math.floor(x) + " " + (int) Math.floor(y)
                + " " + (int) Math.floor(z));
        requireArranged("the block at " + x + "," + y + "," + z + " must be readable: " + r, r.has("block"));
        return r.text("block");
    }

    /** A point of the hull, given aboard, where the hull's pose puts it in the world now. */
    private Reply inTheWorld(ParkedSlab slab, double[] aboard) throws Exception {
        return read("stellurgytest vs to-world " + DIM + " id " + slab.craft.physicsId + " " + aboard[0] + " "
                + aboard[1] + " " + aboard[2]).requireOk("map a point of the hull into the world");
    }

    /**
     * The slope of the hull's own long axis in the world — the y of the unit vector its {@code +x} axis is turned
     * into by the attitude of one {@code ship-info} read: negative when the hull's {@code +x} end is the lower.
     * The y of the first column of the rotation a unit quaternion (w, x, y, z) is: 2(xy + wz).
     */
    private static double plusXSlope(ShipInfo pose) {
        return 2.0 * (pose.qx * pose.qy + pose.qw * pose.qz);
    }

    /**
     * Lay the large craft on its pad, MEASURE where its floor is, assemble it, and measure where the floor went.
     *
     * <p>Every cell a verdict or a premise of this family names is read, never taken from the layout: the floor's
     * corners are iron as laid and the cells beyond its ends are air; after assembly the same corners are iron
     * aboard at the computer's offset, and the floor has left the world. And the craft stands level, its long
     * axis turned into the world as laid, which is what lets a world edge be compared with the hull's own
     * cells.</p>
     */
    private ParkedSlab parkSlab(String what) throws Exception {
        FixtureSite site = site();
        Reply fixture = AssembledCraft.lay(site, c -> arrange(c).raw(), PARKED_SLAB, PARKED_HALO, HEIGHT, what);
        int[] laid = fixture.requireBlockPos("flightComputer");
        String[] floorAsLaid = {
                blockId(site.x + FLOOR_FIRST, site.y + 1, site.z + FLOOR_FIRST),
                blockId(site.x + FLOOR_LAST, site.y + 1, site.z + FLOOR_LAST),
                blockId(site.x + FLOOR_FIRST - 1, site.y + 1, site.z + FLOOR_FIRST),
                blockId(site.x + FLOOR_LAST + 1, site.y + 1, site.z + FLOOR_LAST),
                blockId(site.x + SLAB_PAD_LAST, site.y, site.z + SLAB_PAD_LAST)};
        requireArranged(what + " — the floor must be laid iron from cell " + FLOOR_FIRST + " to " + FLOOR_LAST
                        + " with air beyond both ends, on a pad reaching cell " + SLAB_PAD_LAST + ": "
                        + java.util.Arrays.toString(floorAsLaid),
                IRON.equals(floorAsLaid[0]) && IRON.equals(floorAsLaid[1]) && "minecraft:air".equals(floorAsLaid[2])
                        && "minecraft:air".equals(floorAsLaid[3]) && SLAB_PAD_BLOCK.equals(floorAsLaid[4]));
        AssembledCraft craft = assembleLaid(site, fixture, what);
        ParkedSlab slab = new ParkedSlab(site, craft,
                new int[]{craft.afcX - laid[0], craft.afcY - laid[1], craft.afcZ - laid[2]});
        double[] first = slab.aboard(FLOOR_FIRST, 1, FLOOR_FIRST);
        double[] last = slab.aboard(FLOOR_LAST, 1, FLOOR_LAST);
        String[] floorAboard = {blockId(first[0], first[1], first[2]), blockId(last[0], last[1], last[2]),
                blockId(site.x + FLOOR_FIRST, site.y + 1, site.z + FLOOR_FIRST)};
        requireArranged(what + " — the floor must be aboard at the flight computer's offset " + java.util.Arrays
                        .toString(slab.shift) + ", and gone from the world: " + java.util.Arrays.toString(floorAboard),
                IRON.equals(floorAboard[0]) && IRON.equals(floorAboard[1]) && "minecraft:air".equals(floorAboard[2]));
        ShipInfo pose = ShipInfo.byId(c -> read(c).raw(), DIM, craft.physicsId);
        requireArranged(what + " — the craft must stand level, its long axis as it was laid (slope "
                + plusXSlope(pose) + "): " + pose, Math.abs(plusXSlope(pose)) <= LEVEL_SLOPE);
        return slab;
    }

    /**
     * The craft's centre of mass ABOARD: production's own, read off the physics record ({@code ship-info}'s
     * {@code comX/Y/Z}). {@link #inTheWorld} says where the hull's pose puts it.
     */
    private double[] centreOfMassAboard(ParkedSlab slab, String what) throws Exception {
        Reply info = read("stellurgytest vs ship-info " + DIM + " id " + slab.craft.physicsId);
        // absence is the answer "no such ship here": the verb's error object (world not loaded) carries no
        // `managed` at all, and either way there is no centre of mass to read.
        requireArranged(what + " — the craft's physics record must carry its centre of mass: " + info,
                info.boolOr("managed", false) && info.has("comX") && info.has("massKg"));
        return new double[]{info.number("comX"), info.number("comY"), info.number("comZ")};
    }

    /**
     * Take the pad out from {@code edgeCell} to its far side, so its edge runs across the hull's underside at
     * world {@code x = site + edgeCell}, and MEASURE that it does: the fill changed exactly the pad's cells there,
     * the last cell before the edge is still pad and the first past it air.
     */
    private void cutThePadAt(ParkedSlab slab, int edgeCell, String what) throws Exception {
        FixtureSite site = slab.site;
        Reply cut = arrange("stellurgytest fill " + DIM + " " + (site.x + edgeCell) + " " + site.y + " " + site.z
                + " " + (site.x + SLAB_PAD_LAST) + " " + site.y + " " + (site.z + SLAB_PAD_LAST) + " minecraft:air");
        int padCells = (SLAB_PAD_LAST + 1 - edgeCell) * (SLAB_PAD_LAST + 1);
        requireArranged(what + " — the pad must be cut away past cell " + edgeCell + ", every one of its " + padCells
                + " cells there: " + cut, cut.ok() && cut.integer("placed") == padCells);
        int midZ = site.z + (SLAB_PAD_LAST + 1) / 2;
        String[] across = {blockId(site.x + edgeCell - 1, site.y, midZ), blockId(site.x + edgeCell, site.y, midZ)};
        requireArranged(what + " — the pad's edge must run at cell " + edgeCell + ": "
                + java.util.Arrays.toString(across),
                SLAB_PAD_BLOCK.equals(across[0]) && "minecraft:air".equals(across[1]));
    }

    /**
     * The verdict of the two regions in which a parked craft STAYS: its drift over {@link #DRIFT_WINDOW_TICKS},
     * as a rate over the ticks that passed, against INV-VSK-15's bound — the drift of the hull point that moved
     * the most, among the eight corners of the floor's box. A rigid body's displacement is an affine function of
     * the point, so its length over a box is largest at a corner: a slide, a sink and a turn all show there in
     * full. Each read is ONE {@code ship-info} reply — pose, attitude and centre of mass together — and a corner's
     * world position is that pose applied to it ({@link #worldOf}), checked once against production's own
     * {@code to-world} before the window. Never the reported position alone: it follows the centre of mass the
     * engine re-centres on, so it can move with nothing moving.
     *
     * <p>Its positive half, on the same span: the physics step window ({@code PhysicsStepWindow}, fed from the
     * craft's own controller and from the collider) says the craft was being SIMULATED — stepped, the collider
     * listening — and was TOUCHED, the collider finding contacts between it and the world. A craft nobody
     * simulates is exactly as still as one that is held.</p>
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<Reply> drift = Window.over(",
            why = "a parked craft's position is a value that holds or creeps, never one production announces"
                    + " reaching; two reads of its pose with the world's own ticks between them, and the"
                    + " verdict is the rate over that span, naming both")
    private void requireItStaysWhereItStands(ParkedSlab slab, String what) throws Exception {
        AssembledCraft craft = slab.craft;
        // The instrument's own check: production's to-world read just before and just after the ship-info read,
        // so a craft that is moving puts its point somewhere on the way between the two, and the pose's mapping
        // must land there too.
        double[] computer = {craft.afcX + 0.5, craft.afcY + 0.5, craft.afcZ + 0.5};
        Reply before = inTheWorld(slab, computer);
        double[] byPose = worldOf(poseOf(slab, what), computer);
        Reply after = inTheWorld(slab, computer);
        double offTheWay = distance(before, byPose) + distance(after, byPose) - distance(before, after);
        requireArranged(what + " — a point mapped through one ship-info read must land where production's to-world"
                + " puts it, within " + TOUCHING_BLOCKS + " blocks: " + java.util.Arrays.toString(byPose) + " against "
                + before + " then " + after, offTheWay <= TOUCHING_BLOCKS);
        double[][] corners = new double[8][];
        for (int c = 0; c < 8; c++) {
            corners[c] = slab.aboard((c & 1) == 0 ? FLOOR_FIRST : FLOOR_LAST + 1, (c & 2) == 0 ? 1 : 2,
                    (c & 4) == 0 ? FLOOR_FIRST : FLOOR_LAST + 1);
        }
        ServerWindow stepping = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM, craft.afcX, craft.afcY, craft.afcZ);
        GameTicks.Clock world = GameTicks.world(DIM);
        Window<Reply> drift = Window.over(() -> poseOf(slab, what), client(), world,
                ticks -> GameTicks.advance(client(), world, ticks), DRIFT_WINDOW_TICKS);
        long closeMark = events.mark();
        stepping.close();
        String reply = events.since(closeMark, "physics_step_window");
        List<String> records = Events.records(reply);
        requireArranged(what + " — closing the step window must write exactly its one record: " + reply,
                records.size() == 1);
        Events.assertInstrumentRan(reply, "server_ship_world_collider",
                what + " — the collider's own step is what counts the contacts");
        String record = records.get(0);
        double blocksPerHour = 0.0;
        int worst = 0;
        for (int c = 0; c < 8; c++) {
            double[] corner = corners[c];
            double rateX = drift.rate(r -> worldOf(r, corner)[0]);
            double rateY = drift.rate(r -> worldOf(r, corner)[1]);
            double rateZ = drift.rate(r -> worldOf(r, corner)[2]);
            double rate = Math.sqrt(rateX * rateX + rateY * rateY + rateZ * rateZ) * TICKS_PER_HOUR;
            if (rate > blocksPerHour) {
                blocksPerHour = rate;
                worst = c;
            }
        }
        System.out.println("[measure] " + what + ": drift " + blocksPerHour + " blocks/hour at floor corner " + worst
                + " (" + drift + "); steps " + record);
        assertTrue(what + " — the craft must be simulated and standing on the terrain while it is watched: the"
                        + " solver stepped it, the collider listened and found contacts: " + record,
                Events.number(record, "steps") > 1 && Events.number(record, "colliderTicks") > 0
                        && Events.number(record, "contacts") > 0);
        assertTrue(what + " — a parked craft must stay where it stands, under " + DRIFT_BLOCKS_PER_HOUR
                        + " blocks of drift an hour; its floor's corner " + worst + " drifts " + blocksPerHour
                        + " blocks an hour (" + drift + ")",
                blocksPerHour < DRIFT_BLOCKS_PER_HOUR);
    }

    /** How far apart a {@code to-world} reply and a world point are. */
    private static double distance(Reply mapped, double[] point) {
        return Math.sqrt(square(mapped.number("worldX") - point[0]) + square(mapped.number("worldY") - point[1])
                + square(mapped.number("worldZ") - point[2]));
    }

    /** How far apart two {@code to-world} replies are. */
    private static double distance(Reply a, Reply b) {
        return distance(a, new double[]{b.number("worldX"), b.number("worldY"), b.number("worldZ")});
    }

    /** One {@code ship-info} read of the craft — its pose, attitude and centre of mass in one reply. */
    private Reply poseOf(ParkedSlab slab, String what) throws Exception {
        Reply info = read("stellurgytest vs ship-info " + DIM + " id " + slab.craft.physicsId);
        // absence is the answer "no such ship here": the verb's error object (world not loaded) carries no
        // `managed` at all, and either way there is no pose to read.
        requireArranged(what + " — the craft must be loaded, its physics record carrying its centre of mass: "
                + info, info.boolOr("managed", false) && info.has("comX"));
        return info;
    }

    /**
     * Where one {@code ship-info} read puts a point given aboard: the pose places the centre of mass at
     * {@code pos} and turns the hull about it by the attitude {@code q}, so {@code p} lands at
     * {@code pos + q (p - com) q*}. The rotation of a vector by a unit quaternion (w, u):
     * {@code v + 2w (u × v) + 2 u × (u × v)}.
     */
    private static double[] worldOf(Reply info, double[] aboard) {
        double vx = aboard[0] - info.number("comX");
        double vy = aboard[1] - info.number("comY");
        double vz = aboard[2] - info.number("comZ");
        double w = info.number("qw");
        double ux = info.number("qx");
        double uy = info.number("qy");
        double uz = info.number("qz");
        double cx = uy * vz - uz * vy;
        double cy = uz * vx - ux * vz;
        double cz = ux * vy - uy * vx;
        double ccx = uy * cz - uz * cy;
        double ccy = uz * cx - ux * cz;
        double ccz = ux * cy - uy * cx;
        return new double[]{info.number("posX") + vx + 2 * (w * cx + ccx),
                info.number("posY") + vy + 2 * (w * cy + ccy),
                info.number("posZ") + vz + 2 * (w * cz + ccz)};
    }

    /**
     * A craft parked on its pad with a wall flush against its side stays where it stands, as one standing on its
     * floor alone does.
     *
     * <p>The wall is world stone laid after assembly in the pad's bare first column, three blocks high so the
     * floor meets its FACE and never its top edge, along the whole of the floor's west face; laid before, it
     * would have been taken into the ship. The arrangement MEASURES that it touches: the hull's west face, mapped
     * through the pose, within {@link #TOUCHING_BLOCKS} of the wall's east face.</p>
     *
     * <p>Not seen: a hull PUSHED into a wall by something — a command, a second craft — which is a corner the
     * contact solve has no fixed point for (Failure modes); this one is pressed against it by nothing but
     * standing there, which is how a craft is parked in a hangar. Contract: this fails if production breaks the
     * contract that a craft parked against a wall stays where it stands.</p>
     */
    @Pins("INV-VSK-23")
    @Regions(of = "INV-VSK-23", value = {"against a wall"})
    @RedWitness(verdict = "a parked craft must stay where it stands", member = "WorldPhysicsCollider#findContacts",
            at = "gradient.negate(new Vector3d())", replacedBy = "new Vector3d(gradient.y(), gradient.z(), gradient.x())",
            fails = "a parked craft must stay where it stands, under 0.0625 blocks of drift an hour", on = "2026-12-18")
    @RedWitness(verdict = "simulated and standing on the terrain", member = "WorldPhysicsCollider#findContacts",
            at = "if (exposedBlocks.isEmpty()) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "the craft must be simulated and standing on the terrain while it is watched", on = "2026-10-23")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.world(DIM), RESETTLE_TICKS);",
            why = "the dose that keeps the step in which the wall appeared out of the drift window; no record says"
                    + " a craft is parked, and none is needed: the window that follows is the verdict")
    @Test
    public void aCraftParkedAgainstAWallStaysWhereItStands() throws Exception {
        String what = "a large craft parked flush against a wall";
        ParkedSlab slab = parkSlab(what);
        FixtureSite site = slab.site;
        Reply wall = arrange("stellurgytest fill " + DIM + " " + (site.x + FLOOR_FIRST - 1) + " " + (site.y + 1) + " "
                + (site.z + FLOOR_FIRST) + " " + (site.x + FLOOR_FIRST - 1) + " " + (site.y + 3) + " "
                + (site.z + FLOOR_LAST) + " " + WALL_BLOCK);
        int wallCells = 3 * (FLOOR_LAST - FLOOR_FIRST + 1);
        requireArranged(what + " — the wall must stand along the floor's whole west face, all " + wallCells
                + " of its cells laid: " + wall, wall.ok() && wall.integer("placed") == wallCells);
        Reply westFace = inTheWorld(slab, slab.aboard(FLOOR_FIRST, 1.5, (FLOOR_FIRST + FLOOR_LAST + 1) / 2.0));
        double gap = westFace.number("worldX") - (site.x + FLOOR_FIRST);
        requireArranged(what + " — the hull's west face must touch the wall's east face, within " + TOUCHING_BLOCKS
                + " blocks: the gap is " + gap + " (" + westFace + ")", Math.abs(gap) <= TOUCHING_BLOCKS);
        System.out.println("[measure] " + what + ": the hull's west face stands " + gap + " blocks off the wall");
        GameTicks.advance(client(), GameTicks.world(DIM), RESETTLE_TICKS);
        requireItStaysWhereItStands(slab, what);
    }

    /**
     * A craft parked overhanging the edge of its pad, its centre of mass over the part that is left, stays where
     * it stands.
     *
     * <p>The pad is cut away under the floor's last five columns, so the edge runs across the hull's underside
     * and a third of the floor hangs over air. The arrangement MEASURES the edge (the cut's own count, and the
     * cells on either side of it) and the centre of mass: production's own, mapped into the world, on the pad's
     * side of the edge.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a craft overhanging an edge, its centre of
     * mass over its support, stays where it stands.</p>
     */
    @Pins("INV-VSK-23")
    @Regions(of = "INV-VSK-23", value = {"overhanging an edge"})
    @RedWitness(verdict = "a parked craft must stay where it stands", member = "PhysicsCalculations#integrateAngularVelocity",
            at = "if (angularVelocity.lengthSquared() == 0.0D) {",
            replacedBy = "if (angularVelocity.lengthSquared() < 0.001) {",
            fails = "a parked craft must stay where it stands, under 0.0625 blocks of drift an hour", on = "2026-10-23")
    @RedWitness(verdict = "a parked craft must stay where it stands", member = "WorldPhysicsCollider#findContacts",
            at = "gradient.negate(new Vector3d())", replacedBy = "new Vector3d(gradient)",
            fails = "a parked craft must stay where it stands, under 0.0625 blocks of drift an hour", on = "2026-10-23")
    @RedWitness(verdict = "simulated and standing on the terrain", member = "WorldPhysicsCollider#findContacts",
            at = "if (exposedBlocks.isEmpty()) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "the craft must be simulated and standing on the terrain while it is watched", on = "2026-10-23")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.world(DIM), RESETTLE_TICKS);",
            why = "the dose that keeps the step in which the support was cut out of the drift window; no record"
                    + " says a craft is parked, and none is needed: the window that follows is the verdict")
    @Test
    public void aCraftParkedOverhangingAnEdgeWithItsMassOverItsSupportStaysWhereItStands() throws Exception {
        String what = "a large craft parked overhanging the edge of its pad";
        ParkedSlab slab = parkSlab(what);
        int edgeCell = FLOOR_LAST + 1 - FLOOR_THIRD;
        Reply mass = inTheWorld(slab, centreOfMassAboard(slab, what));
        double edgeX = slab.site.x + edgeCell;
        requireArranged(what + " — the centre of mass must lie over the support, short of the edge at x=" + edgeX
                + ": " + mass, mass.number("worldX") < edgeX);
        System.out.println("[measure] " + what + ": centre of mass " + (edgeX - mass.number("worldX"))
                + " blocks short of the edge");
        cutThePadAt(slab, edgeCell, what);
        GameTicks.advance(client(), GameTicks.world(DIM), RESETTLE_TICKS);
        requireItStaysWhereItStands(slab, what);
    }

    /**
     * A craft parked overhanging the edge of its pad so far that its centre of mass lies past it tips off it.
     *
     * <p>The pad is cut away under all but the floor's first five columns, so two thirds of the floor hang over
     * air. The arrangement MEASURES the edge and the centre of mass, production's own, mapped into the world past
     * the edge — read before the cut, since the cut sets the craft going.</p>
     *
     * <p>The verdict, sampled over {@link #TIP_SAMPLES} reads {@link #TIP_SAMPLE_GAP_TICKS} ticks apart, each
     * read one {@code ship-info} reply: at some read the hull has turned toward the overhang — its long axis
     * sloping down at that end ({@link #plusXSlope}) — past the angle at which its centre of mass sinks below the
     * top of the edge it pivots on. That angle is computed from the arrangement as measured: the centre of mass
     * stands {@code h} above the pad's top and {@code d} past the edge, and turning about the edge by θ lowers it
     * below the edge's top once {@code tan θ > h / d}. From there the pad has nothing that could stand it back
     * up: it is OFF. A hull that sank or fell flat keeps its axis level, and one shoved the other way raises the
     * overhanging end; neither passes.</p>
     *
     * <p>Contract: this fails if production breaks the contract that a craft whose centre of mass lies past the
     * edge tips off it.</p>
     */
    @Pins("INV-VSK-23")
    @Regions(of = "INV-VSK-23", value = {"past the edge"})
    @RedWitness(member = "PhysicsCalculations#integrateAngularVelocity",
            at = "if (angularVelocity.lengthSquared() == 0.0D) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "it must tip OFF the edge", on = "2026-10-23")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.observe(client(), GameTicks.world(DIM), TIP_SAMPLES, TIP_SAMPLE_GAP_TICKS,",
            why = "the number is the dose: the craft is let go over the edge and watched for a fixed number of"
                    + " reads; the verdict is the steepest slope any of them saw")
    @Test
    public void aCraftWhoseMassLiesPastTheEdgeTipsOffIt() throws Exception {
        String what = "a large craft parked with its centre of mass past the edge of its pad";
        ParkedSlab slab = parkSlab(what);
        int edgeCell = FLOOR_FIRST + FLOOR_THIRD;
        Reply mass = inTheWorld(slab, centreOfMassAboard(slab, what));
        double edgeX = slab.site.x + edgeCell;
        double padTop = slab.site.y + 1;
        double past = mass.number("worldX") - edgeX;
        double above = mass.number("worldY") - padTop;
        requireArranged(what + " — the centre of mass must lie past the edge at x=" + edgeX + ", above the pad's"
                + " top at y=" + padTop + ": " + mass, past > 0.0 && above > 0.0);
        double offSlope = Math.sin(Math.atan2(above, past));
        cutThePadAt(slab, edgeCell, what);
        double[] steepest = {Double.POSITIVE_INFINITY};
        ShipInfo[] last = {null};
        GameTicks.observe(client(), GameTicks.world(DIM), TIP_SAMPLES, TIP_SAMPLE_GAP_TICKS,
                () -> {
                    last[0] = ShipInfo.byId(c -> read(c).raw(), DIM, slab.craft.physicsId);
                    steepest[0] = Math.min(steepest[0], plusXSlope(last[0]));
                });
        System.out.println("[measure] " + what + ": centre of mass " + past + " past the edge and " + above
                + " above it, off past slope " + offSlope + "; steepest slope " + steepest[0] + "; last " + last[0]);
        assertTrue(what + " — it must tip OFF the edge: at some read the hull's long axis must slope down toward the"
                        + " overhang by more than " + offSlope + ", where its centre of mass sinks below the edge it"
                        + " pivots on; its steepest was " + steepest[0] + " (last read " + last[0] + ")",
                steepest[0] < -offSlope);
    }

    // ---- 10. a craft that falls onto terrain (INV-VSK-35) --------------------------------------------------------

    /**
     * How far above where it stands the dropped craft is lifted, blocks. Derived from the two things the drop must
     * show. In vacuum it arrives at {@code √(2·g·h)}, 80 blocks per engine second under 32 per second², so in its last
     * step it travels 80/60 = 1.33 blocks: a collider that found the ground only once the hull had sunk into it would
     * have let the underside in by anything up to that — sixteen pixels and more — on the step of arrival. And 80 is
     * fifty times INV-VSK-14's threshold (1.6 at this field and step), so the strike is an impact by a wide margin.
     */
    private static final int DROP_BLOCKS = 100;

    /**
     * The dropped craft's window on the physics clock, engine milliseconds: the fall, every bounce, and the craft at
     * rest after them. Derived: the fall takes √(2h/g) = 2.5 s; it bounces at e = 0.52 of its strike and each bounce
     * after at e of the one before, so the bounces fill 2·e·V / (g·(1 − e)) = 2 × 0.52 × 80 / (32 × 0.48) ≈ 5.4 s; the
     * craft has stopped bouncing about 7.9 s after it is let go, and the four seconds after that are it at rest.
     */
    private static final int DROP_SPAN_MILLIS = 12_000;

    /**
     * The LINK deadline for the dropped craft's window to fill its span, in game ticks: expiry means the physics
     * solver did not step the craft through twelve engine seconds. Derived generously — at one physics step per
     * game tick, the slowest the solver is ever handed this craft, twelve seconds are 720 steps — and only ever
     * loosened.
     */
    private static final int DROP_SPAN_LINK_TICKS = 1_200;

    /** What "no deeper" and "on the ground" are counted in: one texture pixel, the least a player can see a block move by. */
    private static final double PIXEL_BLOCKS = 1.0 / 16.0;

    /**
     * How far the strike must carry the craft in its arrival step for the drop to be the one the contract is about,
     * blocks: a whole block, sixteen pixels — the depth a collider that saw the ground only once the hull was in it
     * could have let the underside sink to on that step.
     */
    private static final double STRUCK_TRAVEL_BLOCKS = 1.0;

    /** INV-VSK-28's rest: a craft at rest moves relative to its support by no more than two steps of free fall. */
    private static final double REST_FREE_FALL_STEPS = 2.0;

    /**
     * A craft dropped onto terrain stops at the ground on the step it reaches it — its underside no deeper in the
     * ground than where it comes to rest — and, having struck the ground, bounces back up at the coefficient of
     * restitution times the speed it struck at (INV-VSK-35).
     *
     * <p>The craft is the parked family's large hull ({@link #PARKED_SLAB}): its underside is one flat iron face, and
     * it falls onto flat terrain covering its plot, so how deep the underside stands is one number on every step. In vacuum, so
     * the strike speed is the drop's alone and the bounce is not bled by air ({@link #standInVacuum}); a craft
     * falling onto an airless body is the ordinary case of this, and the contract does not mention air. Built and
     * standing on its pad, the assembly tower, builder and power plug are removed and the floor is extended across
     * the plot before it is lifted {@link #DROP_BLOCKS} above where it stands, by its own identity, and let go
     * ({@link ShipLift}).</p>
     *
     * <p>The assembly fixture is not the landing terrain: its tower stands seven blocks above the pad
     * ({@code FixtureVerbs#handleFixture}). A rebound can carry the hull into that tower and then off the
     * finite pad. The clearing measures the nine remaining blocks above the floor; the iron fill measures the
     * plot's whole floor, keeping the drop about a ground impact rather than a collision with assembly equipment.</p>
     *
     * <p>Seen through one window on the PHYSICS clock ({@code PhysicsStepWindow}, fed by a test mixin at the flight
     * computer's controller, which the solver enters on every physics step of this craft): on every step, the
     * underside's world altitude at the physics pose, and the craft's vertical velocity as the step is handed it.
     * The window opens before the lift, ends itself after {@link #DROP_SPAN_MILLIS} of physics time, and is read
     * once, from its own record. So the step on which the craft reached the ground is among the samples however
     * the box shares out game ticks, and the verdict compares numbers of one read:</p>
     * <ul>
     *   <li>the craft STRUCK: its fastest fall, as the step it arrived on was handed it, carries it more than a
     *   block in that step — the depth a collider that saw the ground only once the hull was in it could have let
     *   the underside sink to — and is above INV-VSK-14's threshold; the craft CAME DOWN and ENDED AT REST on the
     *   ground: its underside at the last step within a pixel of the pad's top, moving by no more than two steps of
     *   free fall (INV-VSK-28's rest), the collider listening and finding it touching;</li>
     *   <li>it STOPPED AT THE GROUND (region {@code struck}, and the last landings, slower than the threshold, of
     *   region {@code settled}): the lowest the underside stood on any step is no more than a pixel below the
     *   ground's top, nor below where it ends at rest — judged first, because a collider that lets the hull into
     *   the ground on the step of arrival can let it through a one-block pad altogether (measured 2026-10-23 with
     *   the skin taken away: the craft ended 117 blocks under the pad), and then where it ends is no rest;</li>
     *   <li>it BOUNCED: the fastest it rose, which is the first rebound, is {@code e·(V + g·dt)} for a strike sampled
     *   at {@code V} — the window samples a step before the solver adds that step's gravity, so the arrival step
     *   closed at {@code V + g·dt} — within one step of free fall, the resolution of a velocity read once per
     *   step.</li>
     * </ul>
     *
     * <p>Not visited: a strike faster than the 80 blocks a second a fall in this world gives, up to what one step
     * can carry; the contact law is swept there by INV-VSK-33's and INV-VSK-34's fast tests. A craft that lands
     * tilted, on an edge or on a slope; the narrow craft's horizontal rest is covered separately. Contract: this
     * fails if production breaks the contract that a craft falling onto terrain stops
     * at the ground on the step it reaches it, and bounces when it strikes it.</p>
     */
    @Pins("INV-VSK-35")
    @Regions(of = "INV-VSK-35", value = {"struck", "settled"})
    @RedWitness(verdict = "it must stop at the ground", member = "WorldPhysicsCollider#findContacts",
            at = "ContactSolve.skin(body, null, stepSeconds, hull.band())", replacedBy = "0.0D",
            fails = "a large craft dropped onto flat terrain — it must stop at the ground on the step it reaches it",
            on = "2026-11-04")
    @RedWitness(verdict = "it must bounce back up", member = "ContactSolve.Contact#carryOver",
            at = "previous.depth < 0.0D && previous.pushed > 0.0D ? previous.approach : 0.0D", replacedBy = "0.0D",
            fails = "a large craft dropped onto flat terrain — having struck the ground at", on = "2026-11-04")
    @Wait(shape = Wait.Shape.EXPERIMENT,
            at = "ShipLift.toAltitude(commands(), events, client(), DIM, craft.physicsId, liftTo,",
            why = "the lift lets the craft go and spends its own unparked ticks inside it; nothing read after it is"
                    + " decided by them — the verdict is the physics step window's own record, a link, which the"
                    + " window writes on the physics clock once its span has passed")
    @Test
    public void aCraftDroppedOntoTheGroundStopsAtItAndBounces() throws Exception {
        String what = "a large craft dropped onto flat terrain";
        standInVacuum();
        ParkedSlab slab = parkSlab(what);
        AssembledCraft craft = slab.craft;
        double padTop = slab.site.y + 1;
        Plot terrainPlot = plot();
        String floorFrom = terrainPlot.originX + " " + slab.site.y + " " + terrainPlot.originZ;
        String floorTo = (terrainPlot.originX + terrainPlot.size - 1) + " " + slab.site.y + " "
                + (terrainPlot.originZ + terrainPlot.size - 1);
        Reply lowerClear = arrange("stellurgytest fill " + DIM + " " + terrainPlot.originX + " "
                + (slab.site.y + 1) + " " + terrainPlot.originZ + " "
                + (terrainPlot.originX + terrainPlot.size - 1) + " " + (slab.site.y + HEIGHT / 2) + " "
                + (terrainPlot.originZ + terrainPlot.size - 1) + " minecraft:air");
        Reply upperClear = arrange("stellurgytest fill " + DIM + " " + terrainPlot.originX + " "
                + (slab.site.y + HEIGHT / 2 + 1) + " " + terrainPlot.originZ + " "
                + (terrainPlot.originX + terrainPlot.size - 1) + " " + (slab.site.y + HEIGHT) + " "
                + (terrainPlot.originZ + terrainPlot.size - 1) + " minecraft:air");
        requireArranged(what + " — only the tower above the pad and the builder with its power plug remain"
                        + " after assembly, and must be removed: " + lowerClear + "; " + upperClear,
                lowerClear.ok() && upperClear.ok()
                        && lowerClear.integer("placed") + upperClear.integer("placed") == 7 + 2);
        Reply ground = arrange("stellurgytest fill " + DIM + " " + floorFrom + " " + floorTo + " " + IRON);
        requireArranged(what + " — the drop needs flat terrain across its plot, beyond the assembly pad: " + ground,
                ground.ok() && ground.integer("placed") == terrainPlot.size * terrainPlot.size);
        double standsAt = ShipInfo.byId(c -> read(c).raw(), DIM, craft.physicsId).y;
        int liftTo = (int) Math.round(standsAt) + DROP_BLOCKS;
        double g = PhysicsUnits.ENGINE_GRAVITY;
        double predictedStrike = Math.sqrt(2.0 * g * (liftTo - standsAt));

        long mark = events.mark();
        ServerWindow window = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM, craft.afcX, craft.afcY, craft.afcZ,
                DROP_SPAN_MILLIS);
        ShipLift.toAltitude(commands(), events, client(), DIM, craft.physicsId, liftTo,
                what + " — it is dropped from above where it stands");
        events.awaitRecordWithFields(mark, "physics_step_window",
                what + " — the solver must step the craft through the window's whole span", DROP_SPAN_LINK_TICKS,
                "afcX", String.valueOf(craft.afcX), "afcY", String.valueOf(craft.afcY),
                "afcZ", String.valueOf(craft.afcZ), "state", "spanned");
        window.close();
        String reply = events.since(mark, "physics_step_window");
        Events.assertInstrumentRan(reply, "server_flight_controller_physics_step",
                what + " — the controller's own steps are what the window reads");
        Events.assertInstrumentRan(reply, "server_ship_world_collider",
                what + " — the collider's own step is what counts the contacts");
        List<String> spanned = Events.recordsWhereAll(reply, "afcX", String.valueOf(craft.afcX),
                "afcY", String.valueOf(craft.afcY), "afcZ", String.valueOf(craft.afcZ), "state", "spanned");
        requireArranged(what + " — the window must write its span's record exactly once: " + reply,
                spanned.size() == 1);
        String drop = spanned.get(0);
        double steps = Events.number(drop, "steps");
        double dt = Events.number(drop, "engineSeconds") / (steps - 1);
        double strike = -Events.number(drop, "minVy");
        double rose = Events.number(drop, "maxVy");
        double lowest = Events.number(drop, "minBottomY");
        double rests = Events.number(drop, "bottomY1");
        double restVy = Events.number(drop, "v1Y");
        double e = org.valkyrienskies.mod.common.collision.WorldPhysicsCollider.COEFFICIENT_OF_RESTITUTION;
        double threshold = org.valkyrienskies.mod.common.collision.ContactSolve.restitutionThreshold(g, dt);
        // The window samples a step as the controller is entered, before the solver adds that step's gravity: the
        // step the craft arrived on closed at the strike plus one step of gravity, and the rebound is sampled
        // on entry to the step after the bounce, before any gravity of its own.
        double rebound = e * (strike + g * dt);
        System.out.println("[measure] " + what + ": stood at y=" + standsAt + ", lifted to " + liftTo + ", strike "
                + strike + " (predicted " + predictedStrike + ") over a step of " + dt + "; underside lowest " + lowest
                + ", at rest " + rests + " (pad top " + padTop + "), rest vy " + restVy + "; rose at " + rose
                + " against e·(V + g·dt) = " + rebound + "; " + drop);

        requireArranged(what + " — it must STRIKE the ground: its fastest fall, " + strike + " blocks a second, must"
                        + " carry it more than " + STRUCK_TRAVEL_BLOCKS + " block in its step of " + dt + " s and exceed"
                        + " the restitution threshold " + threshold + " (predicted " + predictedStrike + "): " + drop,
                strike * dt > STRUCK_TRAVEL_BLOCKS && strike > threshold);
        // Judged against the ground's top first: a collider that lets the hull into the ground on the step of arrival
        // may let it through the ground altogether, and then where it ends is no rest to compare with.
        assertTrue(what + " — it must stop at the ground on the step it reaches it: its underside stood as low as "
                        + lowest + ", " + (padTop - lowest) + " below the ground's top " + padTop + " and "
                        + (rests - lowest) + " below where it comes to rest (" + rests + "), each against "
                        + PIXEL_BLOCKS + "; it struck at " + strike + " blocks a second",
                lowest >= padTop - PIXEL_BLOCKS && lowest >= rests - PIXEL_BLOCKS);
        assertTrue(what + " — it must come down onto the ground and end at rest there: its underside at the last step"
                        + " must stand within " + PIXEL_BLOCKS + " of the pad's top " + padTop + " (it stands at " + rests
                        + "), moving by no more than " + REST_FREE_FALL_STEPS + " steps of free fall (" + restVy
                        + " blocks a second), the collider listening and finding it touching: " + drop,
                Math.abs(rests - padTop) <= PIXEL_BLOCKS && Math.abs(restVy) <= REST_FREE_FALL_STEPS * g * dt
                        && Events.number(drop, "colliderTicks") > 0 && Events.number(drop, "contacts") > 0);
        assertTrue(what + " — having struck the ground at " + strike + " blocks a second it must bounce back up at"
                        + " e·(V + g·dt) = " + rebound + ", within one step of free fall " + (g * dt) + "; it rose at "
                        + rose,
                Math.abs(rose - rebound) <= g * dt);
    }

    /**
     * An oblique hull must stop its actual corners at terrain, not only its face-interior samples (INV-VSK-35).
     * The raw velocity command drives a turn while gravity brings the decked hull down. Its assembly equipment
     * remains terrain here: every occupied corner is judged against the actual solid-block union, rather than
     * against a box corner or a presumed infinite plane. Three physics seconds cover arrival from a 100-block
     * fall (2.5 s at g=32, rounded up). A 0.4 rad/s turn reaches an oblique angle during that fall, rather than
     * presenting an axis-aligned face after a half-turn. Thirty degrees makes the quarter-point
     * inset exceed one pixel, so a run that never tilts that far has not exercised the sampling gap.
     */
    @Pins("INV-VSK-35")
    @Regions(of = "INV-VSK-35", value = {"tilted"})
    @RedWitness(verdict = "tilted corners stop at terrain", member = "HullDistance#surface(int,int,int,int,int,int,boolean[])",
            at = "for (int corner = 0; corner < 4; corner++) {",
            replacedBy = "for (int corner = 0; corner < 0; corner++) {",
            fails = "a turning hull must stop its actual corners at terrain", on = "2026-11-04")
    @Wait(shape = Wait.Shape.EXPERIMENT,
            at = "ShipLift.toAltitude(commands(), events, client(), DIM, craft.physicsId,",
            why = "the lift checks adoption after its own unparked dose; the subsequent measurement has its own"
                    + " physics-clock span and uses no velocity or penetration verdict from that dose")
    @Test
    public void aTurningHullStopsItsCornersAtTerrain() throws Exception {
        standInVacuum();
        AssembledCraft craft = assemble(site(), "with-pilot-deck", "a turning hull meeting terrain");
        Plot terrain = plot();
        Reply loaded = arrange("stellurgytest fill " + DIM + " " + terrain.originX + " " + (site().y + HEIGHT)
                + " " + terrain.originZ + " " + (terrain.originX + terrain.size - 1) + " " + (site().y + HEIGHT)
                + " " + (terrain.originZ + terrain.size - 1) + " minecraft:air");
        requireArranged("the static terrain plot must be loaded through a clear overhead layer: " + loaded,
                loaded.ok() && loaded.integer("placed") == 0);
        double altitude = ShipInfo.byId(c -> read(c).raw(), DIM, craft.physicsId).y;
        ShipLift.toAltitude(commands(), events, client(), DIM, craft.physicsId,
                (int) Math.round(altitude) + DROP_BLOCKS, "the turning hull starts above its landing terrain");
        long mark = events.mark();
        ServerWindow observation = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.HullTerrainWindow", DIM,
                craft.afcX, craft.afcY, craft.afcZ, 3_000, terrain.originX, terrain.originZ, terrain.size);
        try {
            Reply driven = arrange("stellurgytest vs force-spin-by-id " + DIM + " " + craft.physicsId
                    + " 0.4 0 0");
            requireArranged("the turning fall must reach this flight computer: " + driven,
                    driven.boolOr("afcResolved", false) && driven.boolOr("commanded", false));
            events.awaitRecordWithFields(mark, "hull_terrain_span", "observe every collider pose of the turning fall",
                    DROP_SPAN_LINK_TICKS, "afcX", String.valueOf(craft.afcX), "afcY", String.valueOf(craft.afcY),
                    "afcZ", String.valueOf(craft.afcZ));
        } finally {
            observation.close();
        }
        String reply = events.since(mark, "hull_terrain_span");
        Events.assertInstrumentRan(reply, "server_hull_terrain_depth_step", "the terrain observer must run");
        List<String> records = Events.recordsWhereAll(reply, "afcX", String.valueOf(craft.afcX),
                "afcY", String.valueOf(craft.afcY), "afcZ", String.valueOf(craft.afcZ));
        requireArranged("one complete physics-span record is required: " + reply, records.size() == 1);
        String result = records.get(0);
        System.out.println("[measure] turning hull corners: " + result);
        requireArranged("the hull must turn at least thirty degrees, meet terrain, and remain observable: " + result,
                Events.number(result, "steps") > 1 && Events.number(result, "engineSeconds") >= 3
                        && Events.number(result, "near") > 0 && Events.number(result, "uncovered") == 0
                        && Events.number(result, "minUpYNear") <= Math.cos(Math.PI / 6));
        assertTrue("a turning hull must stop its actual corners at terrain, within " + PIXEL_BLOCKS + ": " + result,
                Events.number(result, "minDistance") >= -PIXEL_BLOCKS);
    }

    /**
     * A narrow-based hull dropped one block onto world terrain must stop walking, not merely stop falling
     * (INV-VSK-15). The pad is lowered a block after assembly, so the collider receives a landing rather than
     * a hull assembled at rest. The physics window witnesses the fall and terrain contacts; the drift window
     * tracks a fixed hull point through production's world transform, avoiding the pose origin's re-centring.
     * A stopped solver would also give zero drift, so another physics window witnesses simulation during rest.
     *
     * <p>The landing dose is 45 seconds, the interval over which this fixture was measured still walking
     * on 2026-10-23. Rest is measured over two mass rounds, against the contract's one-pixel-per-hour bound.
     * This does not cover tilted terrain or player input.</p>
     */
    @Pins("INV-VSK-15")
    @Regions(of = "INV-VSK-15", value = {"at rest"})
    @RedWitness(verdict = "after landing it must stop walking", member = "PhysicsCalculations#integrateAngularVelocity",
            at = "angularVelocity.lengthSquared() == 0.0D", replacedBy = "angularVelocity.lengthSquared() < 0.001",
            fails = "after landing it must stop walking, under 0.0625 blocks/hour", on = "2026-11-04")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), world, landingTicks);",
            why = "the landing dose excludes the fall and bounces from the following two-read rest window;")
    @Wait(shape = Wait.Shape.WINDOW, at = "rest = Window.over(",
            why = "a fixed hull point's horizontal position may creep without any discrete rest announcement;")
    @Test
    public void aNarrowCraftDroppedOntoTerrainStopsWalking() throws Exception {
        String what = "a narrow craft dropped one block onto terrain";
        FixtureSite site = site();
        AssembledCraft craft = assemble(site, "with-pilot-seat", what);
        Reply assist = arrange("stellurgytest vs fa-by-id " + DIM + " " + craft.physicsId + " false");
        requireArranged(what + " — Flight Assist must be off: " + assist,
                assist.boolOr("afcResolved", false) && !assist.bool("flightAssist"));
        Reply lower = arrange("stellurgytest fill " + DIM + " " + site.x + " " + (site.y - 1) + " " + site.z
                + " " + (site.x + FixtureSite.PAD) + " " + (site.y - 1) + " " + (site.z + FixtureSite.PAD)
                + " minecraft:iron_block");
        requireArranged(what + " — the landing surface must be solid world blocks: " + lower, lower.ok());
        ServerWindow fall = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM, craft.afcX, craft.afcY, craft.afcZ);
        removePad(site, what);
        GameTicks.Clock world = GameTicks.world(DIM);
        int landingTicks = 45 * 20;
        GameTicks.advance(client(), world, landingTicks);
        long fallMark = events.mark();
        fall.close();
        String fallReply = events.since(fallMark, "physics_step_window");
        Events.assertInstrumentRan(fallReply, "server_flight_controller_physics_step", what);
        Events.assertInstrumentRan(fallReply, "server_ship_world_collider", what);
        List<String> falls = Events.recordsWhereAll(fallReply, "afcX", String.valueOf(craft.afcX),
                "afcY", String.valueOf(craft.afcY), "afcZ", String.valueOf(craft.afcZ), "state", "closed");
        requireArranged(what + " — one physics window must record this craft: " + fallReply, falls.size() == 1);
        String landed = falls.get(0);
        requireArranged(what + " — the hull must actually fall and meet terrain: " + landed,
                Events.number(landed, "minVy") < -1.0 && Events.number(landed, "contacts") > 0);
        requireArranged(what + " — it must finish on the terrain at y=" + site.y + ": " + landed,
                Math.abs(Events.number(landed, "bottomY1") - site.y) <= PIXEL_BLOCKS);
        String point = "stellurgytest vs to-world " + DIM + " id " + craft.physicsId + " "
                + (craft.afcX + 0.5) + " " + (craft.afcY + 0.5) + " " + (craft.afcZ + 0.5);
        ServerWindow restPhysics = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.PhysicsStepWindow", DIM, craft.afcX, craft.afcY, craft.afcZ);
        Window<Reply> rest;
        String restReply;
        try {
            rest = Window.over(() -> read(point).requireOk(what + " — read the hull point"),
                    client(), world, ticks -> GameTicks.advance(client(), world, ticks), DRIFT_WINDOW_TICKS);
        } finally {
            long restMark = events.mark();
            restPhysics.close();
            restReply = events.since(restMark, "physics_step_window");
        }
        List<String> resting = Events.recordsWhereAll(restReply, "afcX", String.valueOf(craft.afcX),
                "afcY", String.valueOf(craft.afcY), "afcZ", String.valueOf(craft.afcZ), "state", "closed");
        requireArranged(what + " — one physics window must observe this craft's rest: " + restReply,
                resting.size() == 1);
        String steppedAtRest = resting.get(0);
        requireArranged(what + " — the drift window must contain active physics and world-collider steps: " + steppedAtRest,
                Events.number(steppedAtRest, "steps") > 1 && Events.number(steppedAtRest, "engineSeconds") > 0.0D
                        && Events.number(steppedAtRest, "colliderTicks") > 0);
        double acrossPerHour = Math.hypot(rest.rate(r -> r.number("worldX")),
                rest.rate(r -> r.number("worldZ"))) * TICKS_PER_HOUR;
        System.out.println("[measure] " + what + ": " + acrossPerHour + " blocks/hour horizontally; " + rest
                + "; landing " + landed + "; rest physics " + steppedAtRest);
        assertTrue(what + " — after landing it must stop walking, under " + DRIFT_BLOCKS_PER_HOUR
                + " blocks/hour, measured " + acrossPerHour + "; " + rest, acrossPerHour < DRIFT_BLOCKS_PER_HOUR);
    }

    /**
     * INV-VSK-36's game-to-physics handoff: a block placed next to the flight computer is solid in the
     * adopted grid, and removed again it is air. The probe arranges world blocks; normal block-change hooks,
     * game ticks and physics steps deliver them to collision. The record is from the exact grid a step adopts.
     * This does not test the distance law itself or a player's mining input.
     */
    @Pins("INV-VSK-36")
    @Regions(of = "INV-VSK-36", value = {"local edit"})
    @RedWitness(member = "PhysicsObject#bakeHullIfChanged", at = "this::isHullBlockSolid",
            replacedBy = "(x, y, z) -> hullDistance == null && isHullBlockSolid(x, y, z)",
            fails = "the physics grid must represent the block the world holds", on = "2026-11-04")
    @Test
    public void aHullBlockChangeReachesThePhysicsStepsGrid() throws Exception {
        String what = "a hull block change reaching collision";
        AssembledCraft craft = assemble(site(), "with-pilot-seat", what);
        int x = craft.afcX - 1;
        int y = craft.afcY;
        int z = craft.afcZ;
        Reply before = read("stellurgytest block at " + DIM + " " + x + " " + y + " " + z);
        requireArranged(what + " — the cell beside the computer must start as air: " + before,
                "minecraft:air".equals(before.text("block")));
        long baselineMark = events.mark();
        ServerWindow grid = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.HullGridWindow", DIM, craft.afcX, craft.afcY, craft.afcZ, x, y, z);
        try {
            String baseline = events.awaitRecordWithFields(baselineMark, "hull_grid_adopted",
                    what + " — the step must first observe this craft's grid", LINK_BUDGET_TICKS,
                    "afcX", String.valueOf(craft.afcX), "afcY", String.valueOf(craft.afcY),
                    "afcZ", String.valueOf(craft.afcZ), "phase", "baseline");
            Events.assertInstrumentRan(events.since(baselineMark, "hull_grid_adopted"), "server_hull_grid_step", what);
            requireArranged(what + " — the initial grid must see the empty cell as outside: " + baseline,
                    Events.number(baseline, "distance") > 0.0D);
            for (String block : new String[]{"minecraft:iron_block", "minecraft:air"}) {
                long mark = events.mark();
                Reply placed = arrange("stellurgytest fill " + DIM + " " + x + " " + y + " " + z
                        + " " + x + " " + y + " " + z + " " + block);
                requireArranged(what + " — the block edit must take: " + placed,
                        placed.ok() && placed.integer("placed") == 1);
                Reply actual = read("stellurgytest block at " + DIM + " " + x + " " + y + " " + z);
                requireArranged(what + " — the world must hold the arranged block: " + actual,
                        block.equals(actual.text("block")));
                String adopted = events.awaitRecordWithFields(mark, "hull_grid_adopted",
                        what + " — the changed hull must reach a new collision grid", LINK_BUDGET_TICKS,
                        "afcX", String.valueOf(craft.afcX), "afcY", String.valueOf(craft.afcY),
                        "afcZ", String.valueOf(craft.afcZ), "phase", "adopted");
                double distance = Events.number(adopted, "distance");
                boolean solid = "minecraft:iron_block".equals(actual.text("block"));
                System.out.println("[measure] " + what + ": world " + actual + "; adopted " + adopted);
                assertTrue(what + " — the physics grid must represent the block the world holds: " + actual
                        + "; " + adopted, solid ? distance < 0.0D : distance > 0.0D);
            }
        } finally {
            grid.close();
        }
    }

    // ---- ship against ship ------------------------------------------------------------------------------------

    /**
     * EXPERIMENT dose between taking the stand out from under the craft and the first read of its rest on the
     * deck, in game ticks. Derived: a fall of one block under 32 blocks per engine second² takes 0.25 engine
     * seconds and arrives at 8 blocks a second; it bounces at 0.52 of that and the bounces shrink geometrically, so
     * every bounce is over in 0.25 × (1 + 2 × 0.52 / 0.48) ≈ 0.8 seconds — under a second, against the five this
     * gives. A dose, never a verdict: on a slower box it only leaves more of the landing outside the window.
     */
    private static final int LANDING_TICKS = 100;

    /**
     * WINDOW span of the craft's rest on the deck, in game ticks: two of the flight computer's mass rounds
     * ({@link TileAdvancedFlightComputer#MASS_ROUND_TICKS}), so a re-weighing of either hull, and any re-centring of
     * its pose it brings, falls inside the window rather than beside it.
     */
    private static final int DECK_REST_TICKS = 2 * TileAdvancedFlightComputer.MASS_ROUND_TICKS;

    /**
     * EXPERIMENT dose of the control, in game ticks: the craft let go with ship collision switched off falls the
     * deck's one block in a quarter of a second, through the deck and onto whatever is under it; two seconds.
     */
    private static final int FALL_THROUGH_TICKS = 40;

    /** What "on the deck" means: the craft's underside within one texture pixel of the deck's top, the least visible distance. */
    private static final double ON_THE_DECK_BLOCKS = 1.0 / 16.0;

    /**
     * What "through the deck" means for the control: the craft's underside more than half a block below the deck's
     * top, which a hull resting on it — sunk by its resting regime's hundredths — never is.
     */
    private static final double THROUGH_THE_DECK_BLOCKS = 0.5;

    /**
     * Two ships that meet do not pass through each other: a craft let down onto another ship's deck comes to rest
     * on it and stays there; and the same craft, with ship collision switched off, falls through (INV-VSK-30).
     *
     * <p>The carrier starts as the parked family's fixture ({@code with-pilot-seat-on-slab}); its 15-cell floor
     * is extended to the acceptance's actual 16 by 16 cells, with its adopted collision extent measured.
     * The craft is the small one ({@code with-pilot-seat}), laid on a stand of its own pad set ON the
     * carrier's deck, over the deck's free corner, and assembled there. Then the craft's stand — its pad, tower and
     * assembler, world blocks — is taken away, and the craft drops a block onto the deck. Both are ships: what holds
     * the craft up from then on is the collision between two hulls, nothing else.</p>
     *
     * <p>Seen, each through production's own pose ({@code vs to-world}): a point of the craft's underside and the
     * deck's top under it. Verdict: after its landing the craft's underside stands ON the deck, within a pixel, and
     * over a window of two mass rounds it neither sinks into the deck nor rises off it by a pixel. Its motion ACROSS
     * the deck is printed; this clause judges vertical seating, while the narrow-hull terrain landing has its
     * own drift pin. The meeting is announced: one {@code ShipCollisionEvent} naming the two craft (INV-VSK-29,
     * the game thread's half). Then the control, the same two hulls: ship collision switched off, the craft falls
     * through the deck. Beside it the collider's cost on the carrier is printed — the acceptance of the large hull
     * with a fixture craft on its deck, p99 collision and solve per step — never asserted: wall time is the box's.</p>
     *
     * <p>The same landing observes the server event bus's solved impulses for the carrier's terrain and its
     * contact with the craft (INV-VSK-37), including game-thread delivery. The pure impulse accounting is
     * swept in CollisionLawsTest; this observes the world's handoff, not the client's input pipeline.</p>
     *
     * <p>Not seen: the craft's flight computer idling on the deck (its support relative to the deck is
     * INV-VSK-28's law, pinned in the fast tier); a craft set down by a pilot; a moving carrier.</p>
     */
    @Pins({"INV-VSK-30", "INV-VSK-29", "INV-VSK-37"})
    @Regions(of = "INV-VSK-30", value = {"rests on a deck", "switched off"})
    @Regions(of = "INV-VSK-29", value = {"first touch"})
    @Regions(of = "INV-VSK-37", value = {"terrain", "ship pair"})
    @RedWitness(verdict = "solved impulses must reach", member = "WorldServerShipManager#tick",
            at = "physicsLoop.drainCollisionImpulses(report -> MinecraftForge.EVENT_BUS.post( "
                    + "new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent(world, report)));",
            replacedBy = "", fails = "solved impulses must reach", on = "2026-11-25")
    @RedWitness(verdict = "solved impulses must reach", member = "WorldServerShipManager#tick",
            at = "new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent(world, report)",
            replacedBy = "new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent(world, "
                    + "new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Report("
                    + "report.ship, report.otherShip, report.step, report.stepSeconds * 2, report.points))",
            fails = "solved impulses must reach", on = "2026-11-25")
    @RedWitness(verdict = "rests on the deck", member = "VSWorldPhysicsLoop#collideAndSolve",
            at = "encounter.search();", replacedBy = "",
            fails = "the craft must come to rest ON the carrier's deck", on = "2026-10-23")
    @RedWitness(verdict = "the meeting is announced", member = "WorldServerShipManager#tick",
            at = "MinecraftForge.EVENT_BUS.post( new dev.stannismod.stellurgy.api.event.ShipCollisionEvent("
                    + "world, a.toString(), b.toString()))",
            replacedBy = "java.util.Objects.requireNonNull(new dev.stannismod.stellurgy.api.event.ShipCollisionEvent("
                    + "world, a.toString(), b.toString()))",
            fails = "the meeting must be announced once", on = "2026-10-23")
    @RedWitness(verdict = "switched off", member = "VSWorldPhysicsLoop#collideAndSolve",
            at = "dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().shipsCollide",
            replacedBy = "true", fails = "with ship collision switched off the craft must fall through", on = "2026-10-23")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.world(DIM), LANDING_TICKS);",
            why = "the dose of the landing, kept out of the rest window; the craft's fall is not announced by any"
                    + " record, and the window that follows is the verdict")
    @Wait(shape = Wait.Shape.WINDOW, at = "Window<double[]> rest = Window.over(",
            why = "the craft's place on the deck is a value that holds or creeps, never one production announces"
                    + " reaching; two reads with the world's own ticks between them, and the verdict names both")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.world(DIM), FALL_THROUGH_TICKS);",
            why = "the control's dose: the craft is let go with collision off and read after it; a fall through a"
                    + " deck is announced by nothing")
    @Test
    public void aCraftLetDownOnAnotherShipsDeckRestsThere() throws Exception {
        String what = "a craft let down onto another ship's deck";
        FixtureSite site = site();
        Reply carrierFixture = AssembledCraft.lay(site, c -> arrange(c).raw(), PARKED_SLAB, PARKED_HALO, HEIGHT, what);
        int[] carrierLaid = carrierFixture.requireBlockPos("flightComputer");
        AssembledCraft carrier = assembleLaid(site, carrierFixture, what + " (the carrier)");
        int[] carrierShift = {carrier.afcX - carrierLaid[0], carrier.afcY - carrierLaid[1], carrier.afcZ - carrierLaid[2]};
        extendCarrierToSixteenCells(site, carrier, carrierShift);

        // The craft's stand: its own pad laid ON the deck's top, over the deck's free corner (cells 10..15, clear of
        // the carrier's own craft at cells 6..8), the deck being the floor's top at the site's y + 2.
        FixtureSite stand = FixtureSite.onGround(DIM, site.x + 10, site.y + 2, site.z + 10,
                "the carrier's deck is what the craft stands on: its stand is laid on it");
        Reply craftFixture = AssembledCraft.lay(stand, c -> arrange(c).raw(), "with-pilot-seat", HALO, HEIGHT, what);
        int[] craftLaid = craftFixture.requireBlockPos("flightComputer");
        // A point of the craft's underside: the bottom face of the engine at the stand's (2, 1, 3), and the deck's top
        // under it, the floor's iron at the site's y + 1.
        int[] engine = {stand.x + 2, stand.y + 1, stand.z + 3};
        Reply engineCell = read("stellurgytest block at " + DIM + " " + engine[0] + " " + engine[1] + " " + engine[2]);
        Reply floorCell = read("stellurgytest block at " + DIM + " " + engine[0] + " " + (site.y + 1) + " " + engine[2]);
        requireArranged(what + " — the craft's underside must be laid at " + java.util.Arrays.toString(engine)
                        + " over the carrier's floor, which is aboard the carrier and air in the world: " + engineCell
                        + ", " + floorCell,
                engineCell.has("block") && !"minecraft:air".equals(engineCell.text("block"))
                        && "minecraft:air".equals(floorCell.text("block")));
        AssembledCraft craft = assembleLaid(stand, craftFixture, what + " (the craft)");
        int[] craftShift = {craft.afcX - craftLaid[0], craft.afcY - craftLaid[1], craft.afcZ - craftLaid[2]};
        double[] underside = {engine[0] + 0.5 + craftShift[0], engine[1] + craftShift[1], engine[2] + 0.5 + craftShift[2]};
        double[] deckTop = {engine[0] + 0.5 + carrierShift[0], site.y + 2 + carrierShift[1],
                engine[2] + 0.5 + carrierShift[2]};
        Reply deckIron = read("stellurgytest block at " + DIM + " " + (engine[0] + carrierShift[0]) + " "
                + (site.y + 1 + carrierShift[1]) + " " + (engine[2] + carrierShift[2]));
        requireArranged(what + " — the deck under the craft must be the carrier's floor, aboard (" + deckIron + ")",
                deckIron.has("block") && IRON.equals(deckIron.text("block")));

        // Take the stand away — pad, tower and assembler, every world block of it — and let the craft drop.
        long meetingMark = events.mark();
        Reply cleared = arrange("stellurgytest fill " + DIM + " " + (stand.x - 1) + " " + stand.y + " " + (stand.z - 1)
                + " " + (stand.x + FixtureSite.PAD) + " " + (stand.y + HEIGHT) + " " + (stand.z + FixtureSite.PAD)
                + " minecraft:air");
        Reply standGone = read("stellurgytest block at " + DIM + " " + engine[0] + " " + stand.y + " " + engine[2]);
        requireArranged(what + " — the craft's stand must be taken away, the pad under it air: " + cleared + ", "
                + standGone, cleared.ok() && cleared.integer("placed") > 0 && standGone.has("block")
                && "minecraft:air".equals(standGone.text("block")));
        GameTicks.advance(client(), GameTicks.world(DIM), LANDING_TICKS);

        // The cost of the craft at rest on the deck: the window opens after the landing.
        ServerWindow cost = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.ContactCostWindow", DIM, carrier.afcX, carrier.afcY, carrier.afcZ);
        GameTicks.Clock world = GameTicks.world(DIM);
        Window<double[]> rest = Window.over(() -> gapToTheDeck(craft, underside, carrier, deckTop), client(), world,
                ticks -> GameTicks.advance(client(), world, ticks), DECK_REST_TICKS);
        long closeMark = events.mark();
        cost.close();
        String costReply = events.since(closeMark, "contact_cost_window");
        List<String> costRecords = Events.records(costReply);
        requireArranged(what + " — closing the cost window must write exactly its one record: " + costReply,
                costRecords.size() == 1);
        String meetings = events.since(meetingMark, "ship_collision");
        double gap = gapToTheDeck(craft, underside, carrier, deckTop)[1];
        double sank = rest.change(r -> r[1]);
        double acrossPerHour = Math.hypot(rest.rate(r -> r[0]), rest.rate(r -> r[2])) * TICKS_PER_HOUR;
        System.out.println("[measure] " + what + ": underside to deck top " + gap + " blocks, it moved " + sank
                + " up the deck over " + rest + " and " + acrossPerHour + " blocks/hour across it; carrier collider cost "
                + costRecords.get(0) + "; meetings " + meetings);
        String impulses = costRecords.get(0);
        requireArranged("the physics producer must be observed before judging the handoff: " + impulses,
                Events.number(impulses, "producedImpulseReports") > 0);
        assertTrue(what + " — the craft must come to rest ON the carrier's deck: its underside stands " + gap
                        + " blocks from the deck's top, and moved " + sank + " up it over the window, each against "
                        + ON_THE_DECK_BLOCKS + " (" + rest + ")",
                Math.abs(gap) <= ON_THE_DECK_BLOCKS && Math.abs(sank) <= ON_THE_DECK_BLOCKS);
        // The log must have been recording: an absence of the record is then the verdict "no meeting was posted".
        requireArranged(what + " — the server's event log must be recording: " + meetings,
                Reply.of(meetings).bool("recording"));
        List<String> ours = new java.util.ArrayList<>();
        for (String record : Events.records(meetings)) {
            java.util.Set<String> named = new java.util.HashSet<>(java.util.Arrays.asList(Events.text(record, "a"),
                    Events.text(record, "b")));
            if (named.equals(new java.util.HashSet<>(java.util.Arrays.asList(carrier.physicsId, craft.physicsId)))) {
                ours.add(record);
            }
        }
        assertTrue(what + " — the meeting must be announced once, naming the carrier " + carrier.physicsId + " and the"
                + " craft " + craft.physicsId + "; " + ours.size() + " such records (dropped "
                + Events.droppedOf(meetings, "ship_collision") + "): " + meetings, ours.size() == 1);
        assertTrue("solved impulses must reach the game thread for terrain and ship pairs: " + impulses,
                Events.number(impulses, "terrainImpulseReports") > 0
                        && Events.number(impulses, "pairImpulseReports") > 0
                        && Events.number(impulses, "normalImpulse") > 0
                        && Events.number(impulses, "matchedImpulseReports") > 0
                        && Events.number(impulses, "mismatchedImpulseReports") == 0
                        && Events.number(impulses, "missingCompletedImpulseReports") == 0
                        && Events.number(impulses, "droppedImpulseReports") == 0
                        && Events.number(impulses, "impulsesOffGameThread") == 0);

        // The control: the same two hulls, ship collision switched off.
        try (ConfigFlag off = ConfigFlag.set(commands(), "shipsCollide", false)) {
            GameTicks.advance(client(), GameTicks.world(DIM), FALL_THROUGH_TICKS);
            double fallen = gapToTheDeck(craft, underside, carrier, deckTop)[1];
            System.out.println("[measure] " + what + ", collision off: underside to deck top " + fallen + " blocks");
            assertTrue(what + " — with ship collision switched off the craft must fall through the deck: its underside"
                    + " stands " + fallen + " blocks from the deck's top, not below " + -THROUGH_THE_DECK_BLOCKS,
                    fallen < -THROUGH_THE_DECK_BLOCKS);
        }
    }

    /** The acceptance names a 16-cell hull, whereas the fixture leaves one row of its 16-cell pad bare. */
    private void extendCarrierToSixteenCells(FixtureSite site, AssembledCraft carrier, int[] shift) throws Exception {
        int side = 16;
        int probeX = site.x + 1 + shift[0], probeY = site.y + 1 + shift[1], probeZ = site.z + side + shift[2];
        long baselineMark = events.mark();
        ServerWindow grid = ServerWindow.open(c -> read(c).raw(),
                "dev.stannismod.stellurgy.test.trace.HullGridWindow", DIM, carrier.afcX, carrier.afcY,
                carrier.afcZ, probeX, probeY, probeZ);
        try {
            events.awaitRecordWithFields(baselineMark, "hull_grid_adopted",
                    "the carrier's original grid must be observed before extending it", LINK_BUDGET_TICKS,
                    "afcX", String.valueOf(carrier.afcX), "afcY", String.valueOf(carrier.afcY),
                    "afcZ", String.valueOf(carrier.afcZ), "phase", "baseline");
            long editMark = events.mark();
            for (boolean aboard : new boolean[]{false, true}) {
                int ox = aboard ? shift[0] : 0, oz = aboard ? shift[2] : 0;
                int y = site.y + (aboard ? 1 + shift[1] : 0);
                for (int edge = 0; edge < 2; edge++) {
                    int x0 = site.x + (edge == 0 ? side : 1) + ox;
                    int x1 = site.x + (edge == 0 ? side : side - 1) + ox;
                    int z0 = site.z + (edge == 0 ? 1 : side) + oz;
                    int z1 = site.z + side + oz;
                    Reply fill = arrange("stellurgytest fill " + DIM + " " + x0 + " " + y + " " + z0
                            + " " + x1 + " " + y + " " + z1 + " " + (aboard ? IRON : SLAB_PAD_BLOCK));
                    int cells = edge == 0 ? side : side - 1;
                    requireArranged("the added " + (aboard ? "hull" : "support") + " edge must contain "
                            + cells + " new cells: " + fill, fill.ok() && fill.integer("placed") == cells);
                }
            }
            String adopted = events.awaitMatching(editMark, "hull_grid_adopted", reply ->
                    Events.records(reply).stream().anyMatch(r -> Events.number(r, "afcX") == carrier.afcX
                            && Events.number(r, "afcY") == carrier.afcY && Events.number(r, "afcZ") == carrier.afcZ
                            && "adopted".equals(Events.text(r, "phase")) && Events.number(r, "distance") < 0
                            && Events.number(r, "sizeX") == side && Events.number(r, "sizeZ") == side),
                    "a completed 16 by 16 hull grid with its added row solid",
                    "the measured acceptance hull must reach collision before landing another craft on it",
                    LINK_BUDGET_TICKS);
            System.out.println("[measure] actual sixteen-cell carrier grid: " + adopted);
        } finally {
            grid.close();
        }
    }

    /**
     * The craft's underside point less the deck's top point under it, in the world — {@code [dx, dy, dz]} — each
     * mapped through its own ship's pose by production ({@code vs to-world}): two reads, one per hull.
     */
    private double[] gapToTheDeck(AssembledCraft craft, double[] underside, AssembledCraft carrier, double[] deckTop)
            throws Exception {
        Reply c = read("stellurgytest vs to-world " + DIM + " id " + craft.physicsId + " " + underside[0] + " "
                + underside[1] + " " + underside[2]).requireOk("map the craft's underside into the world");
        Reply d = read("stellurgytest vs to-world " + DIM + " id " + carrier.physicsId + " " + deckTop[0] + " "
                + deckTop[1] + " " + deckTop[2]).requireOk("map the deck's top into the world");
        return new double[]{c.number("worldX") - d.number("worldX"), c.number("worldY") - d.number("worldY"),
                c.number("worldZ") - d.number("worldZ")};
    }
}
