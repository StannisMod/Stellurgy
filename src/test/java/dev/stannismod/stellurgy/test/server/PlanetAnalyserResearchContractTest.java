package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * Planet Analyser (TileAstrobodyDataProcessor) research
 * increment contract.
 *
 * <p>Phase-0 reshape: the audit framed this as "planet-id chip &rarr; SatelliteData
 * scan output". Production
 * ({@link dev.stannismod.stellurgy.tile.multiblock.TileAstrobodyDataProcessor})
 * is actually an ASTEROID research pipeline: when a {@link
 * dev.stannismod.stellurgy.item.ItemAsteroidChip} with non-null UUID sits
 * in slot 0, the {@code researching{Atmosphere,Distance,Mass}} private flag
 * is true, and a connected {@link
 * dev.stannismod.stellurgy.tile.hatch.TileDataBus} has &ge; 1 unit of the
 * matching {@link dev.stannismod.stellurgy.api.DataStorage.DataType},
 * each {@code update()} cycle (10 ticks per data type — see {@code maxResearchTime})
 * increments the chip's stored data field by 1.</p>
 *
 * <p>Contract pinned: <i>"powered + AsteroidChip in slot 0 + DataBus
 * with COMPOSITION data + researchingAtmosphere=true &rarr; after a research
 * cycle the chip's COMPOSITION value rises by &ge; 1."</i> Litmus passes
 * — the chip's data fields are what the player sees on the chip's
 * tooltip and what feeds onward into the rest of the data flow.</p>
 *
 * <p>The pre-existing {@link PlanetAnalyserMultiblockTest} pins assembly
 * + the {@code 'D'} char mapping; nothing covered the research-increment
 * surface before this test.</p>
 *
 * <p>The reduction increment (the same machine's Reduce press): the press packet a GUI button
 * sends runs the response-coefficient reduction over the union of the carrier slots' evidence
 * and writes the fitted couplings onto the dedicated output carrier. What this class pins is
 * the wiring a server sees - the packet, the fit's records on the carrier, the refusals that
 * name a missing precondition. What it deliberately does NOT see: the GUI click itself (a
 * client-input concern) and the player's path from finding evidence to crafting with the
 * coefficients (the slice's expedition e2e owns that path).</p>
 *
 * <p>Position isolation: the research-increment method stands at x=6200 (no collision with
 * PlanetAnalyserMultiblockTest's x=6000 + 30 + 60 = x=6060 fixtures); the reduction legs ask
 * the harness for their own plots instead of choosing coordinates.</p>
 */
public class PlanetAnalyserResearchContractTest extends AbstractSharedServerTest {

    private static final int CX = 6200;
    private static final int CY = FixtureSite.OPEN_AIR_Y;
    private static final int CZ = 6200;

    private static final String COMPOSITION_PAT = "composition";

    /**
     * assembled analyser increments the chip's COMPOSITION
     * counter when (1) powered, (2) chip with UUID in slot 0, (3) DataBus
     * pre-loaded with COMPOSITION, (4) researchingAtmosphere flag set.
     * Pins INV-MBM-16 (a powered analyser with data on its buses increments the chip's composition data).
     */
    @Pins("INV-MBM-16")
    @RedWitness(member = "TileAstrobodyDataProcessor#onRunningPoweredTick", at = "incrementDataOnChip(1, DataType.COMPOSITION);",
            replacedBy = "",
            fails = "chip composition must have incremented from 0", on = "2026-10-19")
    @Test
    public void poweredAnalyserIncrementsChipCompositionFromDataBus() throws Exception {
        // 1) Assemble the analyser via fixture.
        String fixture = arrange("stellurgytest fixture multiblock planet-analyser 0 "
                + CX + " " + CY + " " + CZ).raw();
        assertTrue("fixture failed: " + fixture, Reply.of(fixture).ok());

        // Validate structure — required so libVulpes' integrateTile populates
        // dataCables[] (the field the analyser reads from).
        String tryComplete = act("stellurgytest machine try-complete 0 "
                + CX + " " + CY + " " + CZ).raw();
        assertTrue("analyser must validate (precondition for dataCables[] "
                        + "to be populated): " + tryComplete,
                Reply.of(tryComplete).bool("isComplete"));

        // 2) Pre-fill all 3 data hatches with COMPOSITION data via the
        // databus-set-data probe. Which physical hatch maps to
        // dataCables[0]=COMPOSITION depends on libVulpes' integrateTile
        // iteration order — feeding all 3 sidesteps the question.
        for (int dx = -1; dx <= 1; dx++) {
            String seed = arrange("stellurgytest infra databus-set-data 0 "
                    + (CX + dx) + " " + (CY - 1) + " " + (CZ + 1)
                    + " COMPOSITION 30").raw();
            assertTrue("databus-set-data must succeed at dx=" + dx
                            + ": " + seed,
                    Reply.of(seed).ok());
        }

        // 3) Inject 100k RF into the power-input plug at (cx+1, cy-1, cz).
        // requiredPowerPerTick = 100 -> 100k buys 1000 ticks of headroom
        // (~50 research cycles, well above the 1 we need).
        String energy = arrange("stellurgytest energy inject 0 "
                + (CX + 1) + " " + (CY - 1) + " " + CZ + " 100000").raw();
        assertTrue("energy inject must succeed: " + energy,
                Reply.of(energy).ok());

        // 4) Drop an AsteroidChip with UUID=1L into slot 0 of the controller.
        String load = arrange("stellurgytest infra astrobody-load-chip 0 "
                + CX + " " + CY + " " + CZ).raw();
        assertTrue("astrobody-load-chip must succeed: " + load,
                Reply.of(load).ok());

        // Baseline: chip should report composition=0 before research.
        String pre = read("stellurgytest infra astrobody-chip-data 0 "
                + CX + " " + CY + " " + CZ).raw();
        assertTrue("chip-data must succeed pre-research: " + pre,
                Reply.of(pre).ok());
        int compositionBefore = extract(pre, COMPOSITION_PAT);
        assertTrue("chip must start at composition=0 (fresh chip): "
                        + " before=" + compositionBefore + " pre=" + pre,
                compositionBefore == 0);

        // 5) Set researchingAtmosphere=true (bit 1) — this also calls
        // attemptAllResearchStart inside the probe, which arms
        // atmosphereProgress=0 (consuming 1 COMPOSITION from the DataBus).
        String setR = act("stellurgytest infra astrobody-set-research 0 "
                + CX + " " + CY + " " + CZ + " 1").raw();
        assertTrue("astrobody-set-research must succeed: " + setR,
                Reply.of(setR).ok());

        // 6) Force-tick the controller 30 times. Per maxResearchTime=10
        // each research cycle is 10 ticks of ramp + 1 increment;
        // 30 ticks comfortably covers 2 cycles.
        String tick = act("stellurgytest tile force-tick 0 "
                + CX + " " + CY + " " + CZ + " 30").raw();
        assertTrue("force-tick must succeed: " + tick,
                Reply.of(tick).ok());

        // 7) Read chip data, assert composition grew by >= 1.
        String post = read("stellurgytest infra astrobody-chip-data 0 "
                + CX + " " + CY + " " + CZ).raw();
        assertTrue("chip-data must succeed post-research: " + post,
                Reply.of(post).ok());
        int compositionAfter = extract(post, COMPOSITION_PAT);
        assertTrue("chip composition must have incremented from 0 after "
                        + "30 ticks of analyser research (the player-visible "
                        + "'data field grows' contract); before="
                        + compositionBefore + " after=" + compositionAfter
                        + " post=" + post,
                compositionAfter >= 1);
    }

    /**
     * A Reduce press runs the reduction over the union of the input carriers' evidence and
     * writes the fitted couplings onto the output carrier in slot 3: both couplings appear as
     * DERIVED_COEFFICIENT records with the values the staged campaign determines, the readout
     * says the coefficients were written and names the first construction gate's verdict, and
     * the input carriers keep every staged record - reading evidence does not consume it.
     *
     * <p>The act is the button's own packet: the GUI's reduce button sends a machine packet
     * with id 5, delivered by a player standing at the machine. The staged campaign is a
     * gradiometer series across two input carriers whose readings obey
     * y = A_g X_g + A_e X_e + signedFloor + noise, each reading carrying the four conditions
     * the reduction's filter keys on; the X_g / X_e pattern keeps the two regressors
     * independent after the nuisance span is projected out, so the fit recovers both couplings.
     * Pins MECH-MBM-37 (the reduce press writes the fitted coefficients onto the dedicated
     * output carrier, and the evidence it read is still there afterwards).</p>
     *
     * <p>red-witnessed: with the id-5 branch of
     * {@code TileAstrobodyDataProcessor#useNetworkData} made a no-op the press reaches the
     * machine and nothing runs (2026-12-26).</p>
     */
    @Pins("MECH-MBM-37")
    @RedWitness(member = "TileAstrobodyDataProcessor#useNetworkData",
            note = "the reduce button's machine packet (id 5) is the only path from a press to the"
                    + " reduction; with the id-5 branch of useNetworkData made a no-op the packet"
                    + " is delivered and nothing runs",
            fails = "the reduce press must leave the analyser's verdict at estimated - the staged"
                    + " campaign is exactly the evidence the fit admits - but the verdict was ''",
            on = "2026-12-26")
    @Test
    public void reducePressWritesTheFittedCouplingsOntoTheOutputCarrier() throws Exception {
        FixtureSite site = clearedSite(2, 4, "the analyser stands in this volume");
        int cx = site.x;
        int cy = site.y + 1;
        int cz = site.z;
        arrange("stellurgytest fixture multiblock planet-analyser 0 "
                + cx + " " + cy + " " + cz).requireOk();
        String completion = act("stellurgytest machine try-complete 0 "
                + cx + " " + cy + " " + cz).raw();
        assertTrue("the analyser must complete its structure before any press can act on it"
                        + " (an incomplete machine refuses its packets): " + completion,
                Reply.of(completion).bool("isComplete"));
        // The staged campaign: four gradiometer windows on each input carrier.
        arrange("stellurgytest hatch carrier-fill 0 " + cx + " " + cy + " " + cz
                + " 1 stellurgy:dataUnit " + campaignJson(0)).requireOk();
        arrange("stellurgytest hatch carrier-fill 0 " + cx + " " + cy + " " + cz
                + " 2 stellurgy:dataUnit " + campaignJson(4)).requireOk();
        // The output carrier the press writes to: an empty memory crystal in slot 3.
        arrange("stellurgytest hatch fill 0 " + cx + " " + cy + " " + cz
                + " 3 stellurgy:memoryCrystal").requireOk();
        // The power plug carries the energy the press draws: the analyser reads its batteries,
        // which sum the registered plug's store the moment it is charged - no tick needed.
        arrange("stellurgytest energy inject 0 " + (cx + 1) + " " + (cy - 1) + " " + cz
                + " 100000").requireOk();
        // The operator whose press it is: a player at the machine, inside its reach.
        act("stellurgytest player ensure-fake 0 " + (cx + 0.5) + " " + cy + " " + (cz + 0.5)).requireOk();
        Reply before = read("stellurgytest machine analyser-reduction 0 "
                + cx + " " + cy + " " + cz);
        // The press: the reduce button's own packet, id 5.
        act("stellurgytest packet machine 0 " + cx + " " + cy + " " + cz + " 5").requireOk();
        Reply after = read("stellurgytest machine analyser-reduction 0 "
                + cx + " " + cy + " " + cz);

        String status = after.textOr("reductionStatus", "");
        assertTrue("the reduce press must leave the analyser's verdict at estimated - the staged"
                        + " campaign is exactly the evidence the fit admits - but the verdict was '"
                        + status + "': " + after.raw(),
                "estimated".equals(status));

        Reply outSlot = after.elementWhereAll("slots", "slot", "3");
        Reply[] written = outSlot.elements("records");
        double tidal = Double.NaN;
        double electromagnetic = Double.NaN;
        int derivedCount = 0;
        for (Reply record : written) {
            if (!"DERIVED_COEFFICIENT".equals(record.text("kind"))) {
                continue;
            }
            derivedCount++;
            if ("responseCouplingTidal".equals(record.text("quantity"))) {
                tidal = record.number("value");
            }
            if ("responseCouplingElectromagnetic".equals(record.text("quantity"))) {
                electromagnetic = record.number("value");
            }
        }
        assertTrue("the output carrier must hold exactly the two derived couplings after the"
                        + " press (the fit earns one record per coupling and nothing else writes"
                        + " there): " + outSlot.raw(),
                derivedCount == 2 && !Double.isNaN(tidal) && !Double.isNaN(electromagnetic));
        assertTrue("the fitted tidal coupling must be the A_g=" + CAMPAIGN_A_G + " the staged"
                        + " windows determine (their deterministic noise is at most 5e-11 and the"
                        + " estimator's own scale on this campaign is about 3e-11, so a correct"
                        + " fit lands inside 1e-10); found " + tidal,
                Math.abs(tidal - CAMPAIGN_A_G) <= VALUE_TOLERANCE);
        assertTrue("the fitted electromagnetic coupling must be the A_e=" + CAMPAIGN_A_E
                        + " the staged windows determine; found " + electromagnetic,
                Math.abs(electromagnetic - CAMPAIGN_A_E) <= VALUE_TOLERANCE);

        String[] lines = after.textArray("reductionLines");
        boolean saysWritten = false;
        boolean namesGate = false;
        for (String line : lines) {
            saysWritten |= line.startsWith("written to the output carrier");
            namesGate |= line.startsWith("first construction gate: satisfied");
        }
        assertTrue("the readout must say the coefficients were written to the output carrier"
                        + " (this report is what the player reads off the machine's screen);"
                        + " lines=" + after.raw(),
                saysWritten);
        assertTrue("the readout must name the first construction gate's verdict for what the"
                        + " carrier now holds (the staged campaign's precision clears the gate);"
                        + " lines=" + after.raw(),
                namesGate);

        assertSlotUnchanged(before, after, 1, "after the reduce press");
        assertSlotUnchanged(before, after, 2, "after the reduce press");
    }

    /**
     * The refusals a Reduce press issues while a precondition is missing, and that a missing
     * precondition creates nothing: with no output carrier in slot 3 the press refuses naming
     * the carrier and never creates the item; with a carrier but no energy it refuses naming
     * the energy and writes nothing; and once both arrive the SAME staged evidence reduces -
     * the refusals spent nothing of it.
     *
     * <p>Pins MECH-MBM-37 (the reduce press refuses, naming the missing precondition, and
     * creates nothing until it can write).</p>
     *
     * <p>red-witnessed: with the no-energy branch of
     * {@code TileAstrobodyDataProcessor#runReduction} removed the press draws on an empty
     * battery and writes coefficients anyway (2026-12-26).</p>
     */
    @Pins("MECH-MBM-37")
    @RedWitness(member = "TileAstrobodyDataProcessor#runReduction",
            note = "the energy refusal is the machine's own decision inside the reduction; with"
                    + " the no-energy branch removed the press draws on an empty battery and"
                    + " writes coefficients anyway",
            fails = "with a carrier in the slot but an empty battery the press must refuse naming"
                    + " the energy (it spends the machine's draw only when a write is possible);"
                    + " verdict was 'estimated'",
            on = "2026-12-26")
    @Test
    public void reducePressRefusesWhileAPreconditionIsMissingAndCreatesNothing() throws Exception {
        FixtureSite site = clearedSite(2, 4, "the analyser stands in this volume");
        int cx = site.x;
        int cy = site.y + 1;
        int cz = site.z;
        arrange("stellurgytest fixture multiblock planet-analyser 0 "
                + cx + " " + cy + " " + cz).requireOk();
        String completion = act("stellurgytest machine try-complete 0 "
                + cx + " " + cy + " " + cz).raw();
        assertTrue("the analyser must complete its structure before any press can act on it"
                        + " (an incomplete machine refuses its packets): " + completion,
                Reply.of(completion).bool("isComplete"));
        arrange("stellurgytest hatch carrier-fill 0 " + cx + " " + cy + " " + cz
                + " 1 stellurgy:dataUnit " + campaignJson(0)).requireOk();
        arrange("stellurgytest hatch carrier-fill 0 " + cx + " " + cy + " " + cz
                + " 2 stellurgy:dataUnit " + campaignJson(4)).requireOk();
        // No energy anywhere yet, and slot 3 empty.
        act("stellurgytest player ensure-fake 0 " + (cx + 0.5) + " " + cy + " " + (cz + 0.5)).requireOk();

        // (a) No output carrier - and no energy either: the press names the missing carrier
        // first, and creates no item to write to.
        act("stellurgytest packet machine 0 " + cx + " " + cy + " " + cz + " 5").requireOk();
        Reply noCarrier = read("stellurgytest machine analyser-reduction 0 "
                + cx + " " + cy + " " + cz);
        assertTrue("with both the carrier and the energy missing the press must name the missing"
                        + " output carrier first (it cannot write to a slot it would have to"
                        + " create the item for); verdict was '"
                        + noCarrier.textOr("reductionStatus", "") + "': " + noCarrier.raw(),
                "no-output-carrier".equals(noCarrier.textOr("reductionStatus", "")));
        Reply emptySlot = noCarrier.elementWhereAll("slots", "slot", "3");
        assertTrue("the refusal must create nothing - slot 3 stays empty, the reduction never"
                        + " creates the carrier it writes to: " + emptySlot.raw(),
                emptySlot.textOr("item", null) == null && emptySlot.arrayLength("records") == 0);

        // (b) An output carrier arrives; the energy does not: the press now names the energy.
        arrange("stellurgytest hatch fill 0 " + cx + " " + cy + " " + cz
                + " 3 stellurgy:memoryCrystal").requireOk();
        act("stellurgytest packet machine 0 " + cx + " " + cy + " " + cz + " 5").requireOk();
        Reply noEnergy = read("stellurgytest machine analyser-reduction 0 "
                + cx + " " + cy + " " + cz);
        assertTrue("with a carrier in the slot but an empty battery the press must refuse naming"
                        + " the energy (it spends the machine's draw only when a write is"
                        + " possible); verdict was '"
                        + noEnergy.textOr("reductionStatus", "") + "': " + noEnergy.raw(),
                "no-energy".equals(noEnergy.textOr("reductionStatus", "")));
        Reply idleSlot = noEnergy.elementWhereAll("slots", "slot", "3");
        assertTrue("the energy refusal must write nothing onto the carrier: " + idleSlot.raw(),
                "stellurgy:memorycrystal".equals(idleSlot.textOr("item", ""))
                        && idleSlot.integer("measurementCount") == 0);

        // (c) The energy arrives: the same evidence, the same carrier - the press now succeeds,
        // which is also the proof that the refusals consumed nothing of the staged campaign.
        arrange("stellurgytest energy inject 0 " + (cx + 1) + " " + (cy - 1) + " " + cz
                + " 100000").requireOk();
        act("stellurgytest packet machine 0 " + cx + " " + cy + " " + cz + " 5").requireOk();
        Reply done = read("stellurgytest machine analyser-reduction 0 "
                + cx + " " + cy + " " + cz);
        assertTrue("once the carrier and the energy are both there the same press must estimate"
                        + " - the refusals spent none of the staged evidence; verdict was '"
                        + done.textOr("reductionStatus", "") + "': " + done.raw(),
                "estimated".equals(done.textOr("reductionStatus", "")));
        Reply filledSlot = done.elementWhereAll("slots", "slot", "3");
        assertTrue("the successful press must leave exactly the two derived couplings on the"
                        + " carrier: " + filledSlot.raw(),
                filledSlot.integer("measurementCount") == 2);
        filledSlot.elementWhereAll("records", "quantity", "responseCouplingTidal",
                "kind", "DERIVED_COEFFICIENT");
        filledSlot.elementWhereAll("records", "quantity", "responseCouplingElectromagnetic",
                "kind", "DERIVED_COEFFICIENT");
    }

    private static int extract(String src, String field) {
        Reply reply = Reply.of(src);
        assertTrue("field `" + field + "` not found in: " + src, reply.has(field));
        return reply.integer(field);
    }

    /** The staged campaign's couplings: the values the fitted records must recover. */
    private static final double CAMPAIGN_A_G = 2.5d;
    private static final double CAMPAIGN_A_E = -1.75d;

    /**
     * How far a fitted coupling may sit from the staged truth. The windows' deterministic noise
     * is at most 5e-11 and the weighted estimator's own scale on this campaign is about 3e-11,
     * so a correct fit lands inside 1e-10 (checked against the reduction's own arithmetic
     * before staging: 6e-12 and 4e-12 actual error). A wrong coupling - swapped, a dropped
     * condition, a floor-scale error of 1e-9 - lands far outside.
     */
    private static final double VALUE_TOLERANCE = 1e-10d;

    /** The systematic floor every staged reading states, s^-2. */
    private static final double CAMPAIGN_FLOOR = 1e-9d;

    /** The random sigma every staged reading's uncertainty carries beside the floor, s^-2. */
    private static final double CAMPAIGN_RANDOM_SIGMA = 1e-10d;

    /** The first staged window's observation tick; every window gets its own. */
    private static final long CAMPAIGN_FIRST_TICK = 100L;

    /** Deterministic per-window noise, in units of 1e-11 s^-2: at most half the random sigma. */
    private static final int[] CAMPAIGN_NOISE_E11 = {5, -3, 1, -4, 2, -5, 4, -1};

    /**
     * Four staged gradiometer windows as one carrier-fill JSON array, the windows
     * {@code firstWindow .. firstWindow + 3} of the eight the campaign consists of (two
     * carriers hold it, four windows each). Each window's reading obeys
     * y = A_g X_g + A_e X_e + signedFloor + noise and carries the four conditions the
     * reduction's filter keys on; the axial sign alternates and both drivers vary so the two
     * regressors stay independent once the nuisance span (a constant and the signed floor
     * walking with the axial tide) is projected out.
     */
    private static String campaignJson(int firstWindow) {
        StringBuilder json = new StringBuilder("[");
        for (int w = 0; w < 4; w++) {
            int i = firstWindow + w;
            if (w > 0) {
                json.append(',');
            }
            double angle = 2.0 * Math.PI * i / 8.0;
            double xG = 3.0 + 1.5 * Math.sin(angle);
            double xE = 4.0 + 2.0 * Math.cos(2.0 * angle + 0.7);
            double axialTide = (i % 2 == 0) ? 2e-9 : -2e-9;
            double signedFloor = axialTide < 0 ? -CAMPAIGN_FLOOR : CAMPAIGN_FLOOR;
            double noise = CAMPAIGN_NOISE_E11[i] * 1e-11;
            double y = CAMPAIGN_A_G * xG + CAMPAIGN_A_E * xE + signedFloor + noise;
            double uncertainty = Math.sqrt(
                    CAMPAIGN_RANDOM_SIGMA * CAMPAIGN_RANDOM_SIGMA + CAMPAIGN_FLOOR * CAMPAIGN_FLOOR);
            json.append("{\"quantity\":\"gravityGradient\",\"unit\":\"s^-2\"")
                    .append(",\"staleness\":\"STOCHASTIC\",\"kind\":\"RAW_READING\"")
                    .append(",\"value\":").append(y)
                    .append(",\"uncertainty\":").append(uncertainty)
                    .append(",\"tick\":").append(CAMPAIGN_FIRST_TICK + i)
                    .append(",\"origin\":\"comparator\"")
                    .append(",\"conditions\":[")
                    .append("{\"key\":\"X_g\",\"unit\":\"s^-4 m^-2\",\"value\":").append(xG).append('}')
                    .append(",{\"key\":\"X_e\",\"unit\":\"T^2 m^-2\",\"value\":").append(xE).append('}')
                    .append(",{\"key\":\"systematicFloor\",\"unit\":\"s^-2\",\"value\":").append(CAMPAIGN_FLOOR).append('}')
                    .append(",{\"key\":\"classicalAxialTidal\",\"unit\":\"s^-2\",\"value\":").append(axialTide).append('}')
                    .append("]}");
        }
        return json.append(']').toString();
    }

    /**
     * The two reads of one input slot must agree record for record: the reduction reads the
     * carriers' evidence, so a press that consumed or rewrote it would show here as a count or
     * a value that moved. Exact equality - an untouched record is the same double, not a
     * nearby one.
     */
    private static void assertSlotUnchanged(Reply before, Reply after, int slot, String when) {
        Reply[] beforeRecords = before.elementWhereAll("slots", "slot", String.valueOf(slot))
                .elements("records");
        Reply[] afterRecords = after.elementWhereAll("slots", "slot", String.valueOf(slot))
                .elements("records");
        assertTrue(when + ": the input carrier in slot " + slot + " must still hold its "
                        + beforeRecords.length + " staged records - the reduction reads"
                        + " evidence, it never spends it - but now holds " + afterRecords.length,
                beforeRecords.length == afterRecords.length);
        for (int i = 0; i < beforeRecords.length; i++) {
            assertTrue(when + ": slot " + slot + " record " + i + " must be the same record"
                            + " after the press: " + beforeRecords[i].raw() + " vs "
                            + afterRecords[i].raw(),
                    sameRecord(beforeRecords[i], afterRecords[i]));
        }
    }

    private static boolean sameRecord(Reply a, Reply b) {
        return a.text("quantity").equals(b.text("quantity"))
                && a.text("kind").equals(b.text("kind"))
                && a.number("value") == b.number("value")
                && a.number("uncertainty") == b.number("uncertainty")
                && a.longInteger("tick") == b.longInteger("tick");
    }
}
