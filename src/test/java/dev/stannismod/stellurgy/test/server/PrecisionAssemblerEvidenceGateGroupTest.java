package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.environment.ComparatorModel;
import dev.stannismod.stellurgy.environment.VacuumCalibration;
import dev.stannismod.stellurgy.measurement.HyperphysicsQuantities;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;

import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * What the precision assembler's evidence gate does to a real craft on a booted server: a family
 * recipe resolves, is refused while neither the operator's pocket nor the site's knowledge network
 * carries the couplings the drive is certified on, refuses WITHOUT consuming anything, and crafts
 * the moment a satisfying crystal stands in a navigation computer the machine's network reaches.
 * An ungated recipe of the same machine is untouched by any of it.
 *
 * <p>Two producers of the satisfying records stand side by side here. The first three scenarios
 * synthesise them through the carrier API by the evidence probe, which reaches the gate's decision
 * without the chain that will feed it. The last two run that chain for real: a planet analyser
 * reduces a raw gradiometer series into both DERIVED couplings, and the craft is admitted with the
 * reduced crystal standing where the player carried it -- taken out of the analyser through the
 * machine's own automated export, then either inserted into a navigation console through the
 * console's own window, or held in the player's pocket while he stands at the machine's screen.
 * The export is the world's own too: the analyser's modular screen exposes none of the reduction's
 * carrier slots -- the ranges its slot modules were given are empty, so no container shows them --
 * so a player cannot pull the crystal out by hand; what automation does instead is stand a vanilla
 * hopper in the item hatch's cell, and the hopper's own pull cycle drains the analyser's slots
 * into a chest below, which the player then opens. That the screen cannot carry the crystal out
 * at all is a finding these legs walk around, never one they paper over.</p>
 */
public class PrecisionAssemblerEvidenceGateGroupTest extends AbstractSharedServerTest {

    private static final String FIXTURE_KEY = "precision-assembler";
    private static final String TILE_SHORT = "TilePrecisionAssembler";

    /**
     * A recipe of this machine, resolved by asking the probe over the registered list. Whether
     * it is gated is the relay of the gate's own public fact, read out of the probe's reply —
     * this test never keeps a second family list for the gate to drift from.
     */
    private static final class Recipe {
        final int index;
        final List<String[]> itemIngredients;
        final String firstOutput;
        final int time;
        final boolean gated;
        final String raw;

        Recipe(int index, List<String[]> itemIngredients, String firstOutput, int time,
                boolean gated, String raw) {
            this.index = index;
            this.itemIngredients = itemIngredients;
            this.firstOutput = firstOutput;
            this.time = time;
            this.gated = gated;
            this.raw = raw;
        }
    }

    /** The recipe at {@code index}, asked of the probe; its ingredients as {item, count, meta}. */
    private Recipe recipeAt(int index) throws Exception {
        String resp = String.join("\n",
                client().read("stellurgytest machine recipe-info " + TILE_SHORT + " " + index));
        assertTrue("recipe-info errored at index " + index + ": " + resp,
                !Reply.of(resp).has("error"));
        List<String[]> ingredients = new ArrayList<>();
        for (String element : Reply.of(resp).objectArray("ingredients")) {
            Reply one = Reply.of(element);
            // {slot, item, count, meta} — the projection the shared fill helper reads.
            ingredients.add(new String[]{one.textOr("slot", null), one.textOr("item", null),
                    one.textOr("count", "1"), one.textOr("meta", "0")});
        }
        String firstOutput = null;
        for (String element : Reply.of(resp).objectArray("outputs")) {
            firstOutput = Reply.of(element).textOr("item", null);
            break;
        }
        return new Recipe(index, ingredients, firstOutput,
                Integer.parseInt(Reply.of(resp).text("time")),
                Boolean.parseBoolean(Reply.of(resp).textOr("gated", "false")), resp);
    }

    /**
     * The first registered recipe the machine's own gate prices — or the first it does not. The
     * selection follows the gate's verdict as the probe relays it, so it cannot drift from the
     * decision the craft path obeys; the failure names every recipe's first output, because a
     * selection that found nothing is a question about the whole list, not about one recipe.
     */
    private Recipe firstRecipe(boolean gated) throws Exception {
        String first = String.join("\n",
                client().read("stellurgytest machine recipe-info " + TILE_SHORT + " 0"));
        int total = Integer.parseInt(Reply.of(first).text("totalRecipes"));
        List<String> outputs = new ArrayList<>();
        for (int index = 0; index < total; index++) {
            Recipe recipe = recipeAt(index);
            outputs.add(index + "=" + recipe.firstOutput + (recipe.gated ? " gated" : ""));
            if (recipe.gated == gated) {
                return recipe;
            }
        }
        throw new AssertionError("no " + (gated ? "gated" : "ungated") + " recipe registered for "
                + TILE_SHORT + " among " + total + "; first outputs by index: " + outputs);
    }

    /**
     * EVID-1, EVID-3, EVID-5's disappearing half and EVID-7, the machine path: a family recipe
     * resolves and is refused with nothing consumed while the site holds no evidence; the same
     * craft, with a satisfying crystal standing in a navigation computer the machine's knowledge
     * network reaches, runs to completion; and once that holder is emptied the NEXT craft of the
     * same recipe is refused again with the same rows named — the verdict is per ask, never a
     * cached decision. The refusal and the admission are both read off the gate's own record —
     * the decision production made, never one the test recomputes.
     */
    @Pins({"EVID-1", "EVID-3", "EVID-5", "EVID-7"})
    @RedWitness(verdict = "the refusal precedes consumption", member = "TileMultiblockMachine#onInventoryUpdated",
            at = "&& evidenceAdmitted(recipe)) {",
            replacedBy = ") {",
            fails = "the bare craft must be refused by the evidence gate", on = "2026-12-22")
    @Test
    public void familyRecipeRefusesBareThenCraftsWhenTheSiteHoldsTheCouplings() throws Exception {
        FixtureSite site = site();
        int cx = site.x + 10, cy = site.y, cz = site.z + 10;

        MachineRecipeEndToEndKit.FixturePositions p =
                MachineRecipeEndToEndKit.placeFixture(client(), FIXTURE_KEY, cx, cy, cz);
        MachineRecipeEndToEndKit.assertFixtureValidates(client(), cx, cy, cz, FIXTURE_KEY, p.fullResp);

        Recipe gated = firstRecipe(true);
        assertTrue("the gated recipe must produce something: " + gated.raw, gated.firstOutput != null);

        Events log = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

        // The site's database: a navigation computer touching the machine's controller, so the
        // knowledge network's adjacency joins them into one site. Node registration is synchronous
        // in onLoad, but the network's topology rebuild rides the world tick a probe holds still —
        // so the solve that rebuilds it is asked for here, through the same public entry the tick
        // handler calls, and the gate's first ask below reads a SOLVED site: the bare refusal is
        // about absent evidence, never about an unsolved network.
        String nav = String.join("\n", client().arrange(
                "stellurgytest nav place " + site.dim + " " + (cx + 1) + " " + cy + " " + cz));
        assertTrue("nav place failed: " + nav, Reply.of(nav).ok());
        String solved = String.join("\n", client().act(
                "stellurgytest subnet solve knowledge " + site.dim + " 1"));
        assertTrue("subnet solve failed: " + solved, Reply.of(solved).ok());

        long mark = log.markInstrumented();

        MachineRecipeEndToEndKit.fillItemIngredients(client(), FIXTURE_KEY, p, gated.itemIngredients);
        String inject = String.join("\n", client().arrange(
                "stellurgytest energy inject 0 " + p.firstPower() + " 10000000"));
        assertTrue("power inject failed: " + inject, Reply.of(inject).ok());
        String enable = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true"));
        assertTrue("machine set-enabled failed: " + enable, Reply.of(enable).ok());

        // Bare: the gate refuses, the craft consumes nothing, and the machine completes nothing.
        String bareWindow = log.since(mark, "precision_gate");
        List<String> refusals = Events.recordsWhereAll(bareWindow, "admitted", "false");
        assertFalse("the bare craft must be refused by the evidence gate: " + bareWindow
                + "\n  gated recipe: " + gated.raw, refusals.isEmpty());
        String refusal = refusals.get(refusals.size() - 1);
        assertEquals("both couplings stand refused", 2d,
                Events.number(refusal, "missing"), 0d);
        assertTrue("the refusal happens with the ingredients unconsumed — no completion record",
                log.since(mark, "machine_recipe_completed").isEmpty()
                        || Events.recordsWhereAll(log.since(mark, "machine_recipe_completed"),
                        "x", String.valueOf(cx)).isEmpty());
        String inputRead = String.join("\n", client().read("stellurgytest hatch read 0 " + p.firstInput()));
        assertTrue("the refused craft must leave its ingredients where they were: " + inputRead,
                Reply.of("hatch read", inputRead).objectArray("slots").length != 0);

        // The site's database now holds both couplings within the requirement.
        String evidence = String.join("\n", client().arrange(
                "stellurgytest nav evidence " + site.dim + " " + (cx + 1) + " " + cy + " " + cz + " 0 fine"));
        assertTrue("nav evidence failed: " + evidence, Reply.of(evidence).ok());

        long held = log.markInstrumented();
        String disable = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false"));
        assertTrue("machine set-disable failed: " + disable, Reply.of(disable).ok());
        String reenable = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true"));
        assertTrue("machine re-enable failed: " + reenable, Reply.of(reenable).ok());

        String admittedWindow = log.since(held, "precision_gate");
        List<String> admissions = Events.recordsWhereAll(admittedWindow, "admitted", "true");
        assertFalse("the craft with satisfying evidence must be admitted: " + admittedWindow
                + "\n  refusal window before it: " + bareWindow, admissions.isEmpty());

        int tickBudget = Math.max(2000, gated.time + 1000);
        String tick = String.join("\n", client().act(
                "stellurgytest tile force-tick 0 " + cx + " " + cy + " " + cz + " " + tickBudget));
        assertTrue("force-tick failed: " + tick, Reply.of(tick).ok());

        String completion = log.since(held, "machine_recipe_completed");
        List<String> completions = Events.recordsWhereAll(completion, "x", String.valueOf(cx));
        assertFalse("the admitted craft must run to completion: " + completion, completions.isEmpty());
        String outputRead = String.join("\n", client().read("stellurgytest hatch read 0 " + p.firstOutput()));
        assertTrue("the completed craft must land its family block in the output hatch: " + outputRead,
                Arrays.stream(Reply.of("hatch read", outputRead).objectArray("slots"))
                        .anyMatch(slotJson -> String.valueOf(Reply.of(slotJson).textOr("item", ""))
                                .equals(gated.firstOutput)));

        // Removing the holder stops FUTURE crafts: the database emptied, the same recipe's
        // ingredients laid again, and the gate that admitted the last craft refuses this one with
        // the same two rows named. The disable before the enable is the same deterministic ask the
        // bare phase used — the fill itself would ask too, the machine standing enabled.
        String cleared = String.join("\n", client().arrange(
                "stellurgytest nav evidence-clear " + site.dim + " " + (cx + 1) + " " + cy + " " + cz + " 0"));
        assertTrue("nav evidence-clear failed: " + cleared, Reply.of(cleared).ok());
        long removed = log.markInstrumented();
        MachineRecipeEndToEndKit.fillItemIngredients(client(), FIXTURE_KEY, p, gated.itemIngredients);
        String disableAgain = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false"));
        assertTrue("machine set-disable failed: " + disableAgain, Reply.of(disableAgain).ok());
        String askAgain = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true"));
        assertTrue("machine re-ask failed: " + askAgain, Reply.of(askAgain).ok());

        String reRefused = log.since(removed, "precision_gate");
        List<String> againRefusals = Events.recordsWhereAll(reRefused, "admitted", "false");
        assertFalse("the craft after the holder was removed must be refused again: " + reRefused,
                againRefusals.isEmpty());
        assertEquals("both couplings stand refused again", 2d,
                Events.number(againRefusals.get(againRefusals.size() - 1), "missing"), 0d);
    }

    /**
     * EVID-5, the coarseness region on the machine path: a crystal holding both couplings five
     * times too coarsely does not admit the craft — the gate reads the precision the requirement
     * derives, not the presence of a record.
     */
    @Pins("EVID-5")
    @Test
    public void coarseEvidenceStillRefuses() throws Exception {
        FixtureSite site = site();
        int cx = site.x + 40, cy = site.y, cz = site.z + 40;

        MachineRecipeEndToEndKit.FixturePositions p =
                MachineRecipeEndToEndKit.placeFixture(client(), FIXTURE_KEY, cx, cy, cz);
        MachineRecipeEndToEndKit.assertFixtureValidates(client(), cx, cy, cz, FIXTURE_KEY, p.fullResp);
        Recipe gated = firstRecipe(true);

        Events log = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

        String nav = String.join("\n", client().arrange(
                "stellurgytest nav place " + site.dim + " " + (cx + 1) + " " + cy + " " + cz));
        assertTrue("nav place failed: " + nav, Reply.of(nav).ok());
        // Same reason as the first scenario: the site must be SOLVED before the gate is asked, so
        // the coarse refusal is about the record's precision and nothing else.
        String solved = String.join("\n", client().act(
                "stellurgytest subnet solve knowledge " + site.dim + " 1"));
        assertTrue("subnet solve failed: " + solved, Reply.of(solved).ok());
        String evidence = String.join("\n", client().arrange(
                "stellurgytest nav evidence " + site.dim + " " + (cx + 1) + " " + cy + " " + cz + " 0 coarse"));
        assertTrue("nav evidence failed: " + evidence, Reply.of(evidence).ok());

        long mark = log.markInstrumented();
        MachineRecipeEndToEndKit.fillItemIngredients(client(), FIXTURE_KEY, p, gated.itemIngredients);
        String inject = String.join("\n", client().arrange(
                "stellurgytest energy inject 0 " + p.firstPower() + " 10000000"));
        assertTrue("power inject failed: " + inject, Reply.of(inject).ok());
        String enable = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true"));
        assertTrue("machine set-enabled failed: " + enable, Reply.of(enable).ok());

        String window = log.since(mark, "precision_gate");
        List<String> refusals = Events.recordsWhereAll(window, "admitted", "false");
        assertFalse("coarsely held couplings must refuse the craft: " + window, refusals.isEmpty());
        assertEquals("both couplings stand refused as too coarse", 2d,
                Events.number(refusals.get(refusals.size() - 1), "missing"), 0d);
    }

    /**
     * EVID-6, the ungated region: a recipe of the same machine whose output is no family block
     * crafts to completion with no evidence anywhere — the gate prices the hyperdrive
     * construction, not this machine's other work.
     */
    @Pins("EVID-6")
    @RedWitness(verdict = "an ungated recipe is unaffected", member = "TilePrecisionAssembler#evidenceAdmitted",
            at = "if (!makesHyperdriveConstruction(recipe)) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "the ungated craft must complete with no evidence anywhere", on = "2026-12-22")
    @Test
    public void ungatedRecipeCraftsWithoutEvidence() throws Exception {
        FixtureSite site = site();
        int cx = site.x + 70, cy = site.y, cz = site.z + 70;

        MachineRecipeEndToEndKit.FixturePositions p =
                MachineRecipeEndToEndKit.placeFixture(client(), FIXTURE_KEY, cx, cy, cz);
        MachineRecipeEndToEndKit.assertFixtureValidates(client(), cx, cy, cz, FIXTURE_KEY, p.fullResp);
        Recipe ungated = firstRecipe(false);
        assertTrue("the ungated recipe must produce something: " + ungated.raw, ungated.firstOutput != null);

        Events log = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
        long mark = log.markInstrumented();

        MachineRecipeEndToEndKit.fillItemIngredients(client(), FIXTURE_KEY, p, ungated.itemIngredients);
        String inject = String.join("\n", client().arrange(
                "stellurgytest energy inject 0 " + p.firstPower() + " 10000000"));
        assertTrue("power inject failed: " + inject, Reply.of(inject).ok());
        String enable = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true"));
        assertTrue("machine set-enabled failed: " + enable, Reply.of(enable).ok());

        int tickBudget = Math.max(2000, ungated.time + 1000);
        String tick = String.join("\n", client().act(
                "stellurgytest tile force-tick 0 " + cx + " " + cy + " " + cz + " " + tickBudget));
        assertTrue("force-tick failed: " + tick, Reply.of(tick).ok());

        String window = log.since(mark, "machine_recipe_completed");
        assertFalse("the ungated craft must complete with no evidence anywhere: " + window,
                Events.recordsWhereAll(window, "x", String.valueOf(cx)).isEmpty());
    }

    // --- The real producer chain: a reduction the analyser itself ran -------------------------

    /** The crystal the whole chain rides on, by its registered id. A compile-time constant. */
    private static final String CRYSTAL_ITEM = "stellurgy:memorycrystal";

    /**
     * The raw-series carrier: the data stick, the measurement interface's own raw carrier. Riding
     * the series on the stick rather than on a crystal also keeps the reduced crystal the only
     * crystal the analyser's break spills, so the dig below can tell it from every other drop by
     * its item alone. A compile-time constant.
     */
    private static final String STICK_ITEM = "stellurgy:dataUnit";

    /**
     * The raw gradiometer series a real comparator campaign would state: a balanced 2x2 cross of
     * placements over both regressors, two replicate readings per cell, of the differential-response
     * law y = A_g*X_g + A_e*X_e + c at the universe calibration's own couplings. Each reading's
     * stated uncertainty is a systematic floor shared by every cell plus a random part; the floor
     * and the classical axial tide it was computed from ride beside the value as the conditions the
     * reduction needs to split the two apart. Ticks differ row to row so the carrier's merge laws
     * keep all eight readings as eight series entries instead of collapsing the replicate pairs.
     */
    private static String rawSeriesJson() {
        double ag = VacuumCalibration.UNIVERSE.aGM2S2();
        double ae = VacuumCalibration.UNIVERSE.aEM2S2T2();
        double xgStep = 1.357e-33d;
        double xeStep = 5.25e-30d;
        double floor = 2.5e-13d;
        double random = 5e-14d;
        double uncertainty = Math.sqrt(floor * floor + random * random);
        double intercept = 1e-12d;
        double axialTide = 2e-12d;
        StringBuilder json = new StringBuilder("[");
        for (int row = 0; row < 8; row++) {
            // Cells of the cross in row order: (0,0) (0,0) (a,0) (a,0) (0,b) (0,b) (a,b) (a,b).
            double xg = row / 2 % 2 == 1 ? xgStep : 0d;
            double xe = row / 4 == 1 ? xeStep : 0d;
            double value = ag * xg + ae * xe + intercept;
            if (row > 0) {
                json.append(',');
            }
            json.append("{\"quantity\":\"").append(HyperphysicsQuantities.GRAVITY_GRADIENT.key())
                    .append("\",\"unit\":\"").append(HyperphysicsQuantities.GRAVITY_GRADIENT.unit())
                    .append("\",\"value\":").append(value)
                    .append(",\"uncertainty\":").append(uncertainty)
                    .append(",\"tick\":").append(row)
                    .append(",\"conditions\":[")
                    .append("{\"key\":\"").append(ComparatorModel.CONDITION_X_G)
                    .append("\",\"unit\":\"").append(ComparatorModel.UNIT_XG_S4_M2)
                    .append("\",\"value\":").append(xg).append('}')
                    .append(",{\"key\":\"").append(ComparatorModel.CONDITION_X_E)
                    .append("\",\"unit\":\"").append(ComparatorModel.UNIT_XE_T2_M2)
                    .append("\",\"value\":").append(xe).append('}')
                    .append(",{\"key\":\"").append(ComparatorModel.CONDITION_SYSTEMATIC_FLOOR)
                    .append("\",\"unit\":\"").append(ComparatorModel.UNIT_GRADIENT_S2)
                    .append("\",\"value\":").append(floor).append('}')
                    .append(",{\"key\":\"").append(ComparatorModel.CONDITION_CLASSICAL_AXIAL)
                    .append("\",\"unit\":\"").append(ComparatorModel.UNIT_GRADIENT_S2)
                    .append("\",\"value\":").append(axialTide).append('}')
                    .append("]}");
        }
        return json.append(']').toString();
    }

    /**
     * Run ONE real reduction through a planet analyser standing at (ax, ay, az): the raw series is
     * laid onto a data stick in the input slot the way a producer would write it, a blank crystal
     * stands in the output slot, the power plug is fed, and the machine's own reduce button fires
     * through its machine packet. Every premise is the production decision itself: the machine's
     * status word after the press, and the output crystal carrying both DERIVED couplings the drive
     * is certified on. Answers the registry id of the reduced crystal now standing in the output
     * slot.
     */
    private String reducedCrystalAt(int ax, int ay, int az, boolean inWorld, String what) throws Exception {
        // The operator stands beside the analyser for the whole chain: the reduce button's packet
        // is refused for a player out of the machine's reach, and the carry-out below opens the
        // chest standing two cells under the machine, which needs his GUI packets to go somewhere.
        // The in-world flag also puts him in the world's entity list -- the pocket arm of the gate
        // scans it -- while the bare connected flag keeps him out of it: each leg spawns the form
        // its half of the evidence union is about.
        String ensured = String.join("\n", client().act("stellurgytest player ensure-fake 0 "
                + (ax + 2) + " " + ay + " " + (az + 2) + (inWorld ? " in-world" : " connected")));
        Reply ensureReply = Reply.of(ensured);
        requireArranged(what + " -- the operator must stand beside the analyser with a recording"
                + " connection" + (inWorld ? ", in the world's entity list" : "") + ": " + ensured,
                ensureReply.ok() && ensureReply.bool("connected")
                        && ensureReply.bool("inWorld") == inWorld);

        String placed = String.join("\n", client().arrange(
                "stellurgytest fixture multiblock planet-analyser 0 " + ax + " " + ay + " " + az));
        Reply fixture = Reply.of(placed);
        requireArranged(what + " -- the analyser fixture must answer: " + placed, fixture.ok());
        int[] plug = fixture.intArray("plugPos");

        String formed = String.join("\n", client().act(
                "stellurgytest machine try-complete 0 " + ax + " " + ay + " " + az));
        requireArranged(what + " -- the analyser must be a complete multiblock: " + formed,
                Reply.of(formed).ok() && Reply.of(formed).bool("isComplete"));

        String stick = String.join("\n", client().read("stellurgytest registry lookup " + STICK_ITEM));
        requireArranged(what + " -- the data stick must be a registered item: " + stick,
                Reply.of(stick).bool("itemRegistered"));
        String looked = String.join("\n", client().read("stellurgytest registry lookup " + CRYSTAL_ITEM));
        requireArranged(what + " -- the memory crystal must be a registered item: " + looked,
                Reply.of(looked).bool("itemRegistered"));

        String series = String.join("\n", client().arrange("stellurgytest hatch carrier-fill 0 "
                + ax + " " + ay + " " + az + " 1 " + STICK_ITEM + " " + rawSeriesJson()));
        Reply filled = Reply.of(series);
        requireArranged(what + " -- the raw series must land on the input data stick, all eight"
                + " readings separate: " + series,
                filled.ok() && filled.integer("recordsGiven") == 8
                        && filled.integer("measurementCount") == 8);

        String blank = String.join("\n", client().arrange("stellurgytest hatch fill 0 "
                + ax + " " + ay + " " + az + " 3 " + CRYSTAL_ITEM + " 1 0"));
        requireArranged(what + " -- a blank output crystal must stand in the output slot: " + blank,
                Reply.of(blank).ok());

        String inject = String.join("\n", client().arrange("stellurgytest energy inject 0 "
                + plug[0] + " " + plug[1] + " " + plug[2] + " 10000000"));
        requireArranged(what + " -- the analyser's power plug must be fed: " + inject,
                Reply.of(inject).ok());

        String pressed = String.join("\n", client().act(
                "stellurgytest packet machine 0 " + ax + " " + ay + " " + az + " 5"));
        requireArranged(what + " -- the reduce button must fire the reduction: " + pressed,
                Reply.of(pressed).ok());

        String state = String.join("\n", client().read(
                "stellurgytest machine analyser-reduction 0 " + ax + " " + ay + " " + az));
        Reply after = Reply.of(state);
        requireArranged(what + " -- the reduction must come back estimated, not refused: " + state,
                after.ok() && "estimated".equals(after.textOr("reductionStatus", null)));
        Reply outputSlot = after.elementWhereAll("slots", "slot", "3");
        String crystalId = outputSlot.text("item");
        List<String> derived = new ArrayList<>();
        for (String record : outputSlot.objectArray("records")) {
            Reply one = Reply.of(record);
            if ("DERIVED_COEFFICIENT".equals(one.textOr("kind", null))) {
                derived.add(one.text("quantity"));
            }
        }
        assertTrue(what + " -- the reduced crystal must carry both response couplings the drive is"
                + " certified on, and carries " + derived + ": " + state,
                derived.contains(HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL.key())
                        && derived.contains(HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC.key()));
        return crystalId;
    }

    /**
     * Carry the reduced crystal out of the analyser the way a machine hands its work over. The
     * analyser's modular screen exposes none of the reduction's carrier slots -- the ranges its
     * slot modules were given are empty, so no container ever shows them -- so a player cannot
     * pull the crystal out by hand; what automation does instead is stand a vanilla hopper in the
     * machine's own item-hatch cell, and the hopper's vanilla pull cycle drains the analyser's
     * slots -- the controller above it is an ordinary IInventory -- into a chest below, which the
     * player then opens and takes the crystal from through the chest's own window. What lands in
     * his pocket is the very stack the reduction produced, records and all.
     */
    @Wait(shape = Wait.Shape.WINDOW,
            at = "GameTicks.advance(client(), GameTicks.server(), 100);",
            why = "the hopper's transfer publishes no record a link could stand on -- a hopper"
                    + " pulls and pushes silently, on its own tile tick -- so the window is bounded"
                    + " by the analyser's own slot read and the chest's slots, and the verdict"
                    + " names both ends: the one crystal the analyser held, that crystal in the"
                    + " chest")
    private void exportCrystalOutThroughAHopper(String crystalId, int ax, int ay, int az, String what)
            throws Exception {
        // Read one of the window: the analyser's own slot state, the crystal the reduction made.
        String before = String.join("\n", client().read(
                "stellurgytest machine analyser-reduction 0 " + ax + " " + ay + " " + az));
        Reply slotsBefore = Reply.of(before);
        requireArranged(what + " -- the analyser must still hold the reduced crystal in its output"
                + " slot before anything is carried out: " + before,
                slotsBefore.ok()
                        && slotsBefore.holdsElementWithAll("slots", "slot", "3", "item", crystalId));

        // The hopper goes where the machine's own item hatch stands, and a chest below it. The
        // hopper is placed last: it starts pulling the moment it ticks, and the chest must already
        // be there to receive what it pushes down its facing.
        String clearedHatch = String.join("\n", client().arrange("stellurgytest fill 0 "
                + ax + " " + (ay - 1) + " " + az + " " + ax + " " + (ay - 1) + " " + az
                + " minecraft:air 0"));
        requireArranged(what + " -- the machine's item hatch cell must clear for the hopper: "
                + clearedHatch, Reply.of(clearedHatch).ok());
        String clearedChest = String.join("\n", client().arrange("stellurgytest fill 0 "
                + ax + " " + (ay - 2) + " " + az + " " + ax + " " + (ay - 2) + " " + az
                + " minecraft:air 0"));
        requireArranged(what + " -- the cell below the hopper must clear for the chest: "
                + clearedChest, Reply.of(clearedChest).ok());
        String chest = String.join("\n", client().arrange("stellurgytest fill 0 "
                + ax + " " + (ay - 2) + " " + az + " " + ax + " " + (ay - 2) + " " + az
                + " minecraft:chest 0"));
        requireArranged(what + " -- a chest must stand below the hopper: " + chest,
                Reply.of(chest).ok());
        String hopper = String.join("\n", client().arrange("stellurgytest fill 0 "
                + ax + " " + (ay - 1) + " " + az + " " + ax + " " + (ay - 1) + " " + az
                + " minecraft:hopper 0"));
        requireArranged(what + " -- a hopper must stand in the hatch's cell, facing down: "
                + hopper, Reply.of(hopper).ok());

        // The window: the world's own tick loop drains the analyser into the chest.
        GameTicks.advance(client(), GameTicks.server(), 100);

        // Read two of the window: the chest through its own window.
        String opened = String.join("\n", client().act(
                "stellurgytest player open-chest 0 " + ax + " " + (ay - 2) + " " + az));
        Reply chestScreen = Reply.of(opened);
        requireArranged(what + " -- the chest's own window must open: " + opened,
                chestScreen.ok() && "net.minecraft.inventory.ContainerChest"
                        .equals(chestScreen.textOr("openContainerClass", null)));
        String seen = String.join("\n", client().read("stellurgytest client slots"));
        Reply chestSlots = Reply.of(seen);
        int chestSlot = -1;
        int hotbarSlot = -1;
        int crystals = 0;
        for (String element : chestSlots.objectArray("slots")) {
            Reply one = Reply.of(element);
            if ("TileEntityChest".equals(one.textOr("inventory", null))
                    && crystalId.equals(one.textOr("stackItem", null))) {
                chestSlot = one.integer("slot");
                crystals++;
            }
            // The first empty hotbar slot by index, so where the crystal lands is deterministic
            // even when an earlier scenario of this class left something in the pocket.
            if (hotbarSlot < 0 && "InventoryPlayer".equals(one.textOr("inventory", null))
                    && one.integerOr("index", -1) >= 0 && one.integerOr("index", -1) <= 8
                    && one.integerOr("stackCount", 0) == 0) {
                hotbarSlot = one.integer("slot");
            }
        }
        requireArranged(what + " -- the hopper must carry exactly one " + crystalId
                        + ", the reduced crystal, out of the analyser's slot and into the chest"
                        + " between the two reads: " + seen,
                crystals == 1 && chestSlot >= 0 && hotbarSlot >= 0);

        // The take: the crystal comes off the chest's slot onto the cursor and lands in the empty
        // hotbar slot -- the console's window shows only the hotbar, so where it lands is where
        // the site leg's deposit looks for it.
        String took = String.join("\n", client().act(
                "stellurgytest client click " + chestSlot + " 0 PICKUP"));
        requireArranged(what + " -- the crystal must come off the chest's slot: " + took,
                Reply.of(took).ok());
        String carrying = String.join("\n", client().read("stellurgytest client slots"));
        requireArranged(what + " -- the crystal must ride the cursor: " + carrying,
                crystalId.equals(Reply.of(carrying).textOr("cursorItem", null)));

        String set = String.join("\n", client().act(
                "stellurgytest client click " + hotbarSlot + " 0 PICKUP"));
        requireArranged(what + " -- the crystal must land in the hotbar slot: " + set,
                Reply.of(set).ok());
        String pocket = String.join("\n", client().read("stellurgytest client slots"));
        Reply pocketed = Reply.of(pocket);
        requireArranged(what + " -- the operator's own pocket must hold the reduced crystal, taken"
                        + " out of the chest through its own window: " + pocket,
                pocketed.holdsElementWithAll("slots", "slot", String.valueOf(hotbarSlot),
                        "stackItem", crystalId)
                        && pocketed.textOr("cursorItem", "").isEmpty());

        String closed = String.join("\n", client().arrange("stellurgytest client close-screen"));
        requireArranged(what + " -- the chest's window must close: " + closed,
                Reply.of(closed).ok());
    }

    /**
     * Put the carried crystal where a crafting SITE holds its evidence: the navigation console's
     * own window opens, the crystal comes off the operator's hotbar onto the cursor, and lands in
     * the console's copy-source slot. The hotbar slot is found by what it holds -- the reduced
     * crystal is the only crystal in the inventory, because the raw series rode in on a data stick
     * and the dig spilled only the one. The player keeps nothing afterwards: the hotbar slot he
     * took it from is asserted crystal-free again, so the site leg's admission cannot be coming out
     * of his pocket. The ensure-fake this opens with deliberately drops the in-world flag: the
     * deposit needs the operator's hands, not his ticking, and the site leg's gate ask must find
     * nobody standing in the world's entity list at all.
     */
    private void depositCrystalIntoConsole(String crystalId,
                                            int nx, int ny, int nz, String what) throws Exception {
        String near = String.join("\n", client().act("stellurgytest player ensure-fake 0 "
                + (nx + 3) + " " + ny + " " + (nz + 3)));
        Reply nearReply = Reply.of(near);
        requireArranged(what + " -- the operator must stand beside the console, out of the world's"
                + " entity list: " + near, nearReply.ok() && !nearReply.bool("inWorld"));

        String opened = String.join("\n", client().arrange(
                "stellurgytest client screen 1 0 " + nx + " " + ny + " " + nz));
        Reply screen = Reply.of(opened);
        requireArranged(what + " -- the console's own window must open: " + opened,
                screen.ok() && "ContainerNavigationComputer".equals(screen.textOr("container", null)));
        String reach = String.join("\n", client().read("stellurgytest client can-interact"));
        requireArranged(what + " -- the operator must be within the console's reach: " + reach,
                Reply.of(reach).bool("canInteract"));

        String before = String.join("\n", client().read("stellurgytest client slots"));
        Reply slotsBefore = Reply.of(before);
        int hotbarSlot = -1;
        int sourceSlot = -1;
        for (String element : slotsBefore.objectArray("slots")) {
            Reply one = Reply.of(element);
            boolean playerSlot = "InventoryPlayer".equals(one.textOr("inventory", null));
            // The console's window shows the operator's hotbar; the crystal is the only crystal
            // there, so what a slot holds names it without any index bargain.
            if (playerSlot && crystalId.equals(one.textOr("stackItem", null))) {
                hotbarSlot = one.integer("slot");
            }
            // The console's copy-source slot: the container's crystal slot over the tile's slot 0.
            if (!playerSlot && "0".equals(one.textOr("index", null))) {
                sourceSlot = one.integer("slot");
            }
        }
        requireArranged(what + " -- the operator's hotbar slot holding the crystal and the"
                + " console's source slot must be found: " + before, hotbarSlot >= 0 && sourceSlot >= 0);

        String took = String.join("\n", client().act(
                "stellurgytest client click " + hotbarSlot + " 0 PICKUP"));
        requireArranged(what + " -- the crystal must come off the hotbar: " + took,
                Reply.of(took).ok());
        String carrying = String.join("\n", client().read("stellurgytest client slots"));
        requireArranged(what + " -- the crystal must ride the cursor: " + carrying,
                crystalId.equals(Reply.of(carrying).textOr("cursorItem", null)));

        String set = String.join("\n", client().act(
                "stellurgytest client click " + sourceSlot + " 0 PICKUP"));
        requireArranged(what + " -- the crystal must land in the console's source slot: " + set,
                Reply.of(set).ok());

        String after = String.join("\n", client().read("stellurgytest client slots"));
        Reply slotsAfter = Reply.of(after);
        boolean playerStillHolds = false;
        for (String element : slotsAfter.objectArray("slots")) {
            Reply one = Reply.of(element);
            if ("InventoryPlayer".equals(one.textOr("inventory", null))
                    && crystalId.equals(one.textOr("stackItem", null))) {
                playerStillHolds = true;
            }
        }
        requireArranged(what + " -- the console must hold the crystal and the operator must not: "
                + after,
                slotsAfter.holdsElementWithAll("slots", "inventory", "TileNavigationComputer",
                        "index", "0", "stackItem", crystalId)
                        && !playerStillHolds
                        && slotsAfter.textOr("cursorItem", "").isEmpty());

        String closed = String.join("\n", client().arrange("stellurgytest client close-screen"));
        requireArranged(what + " -- the console's window must close: " + closed,
                Reply.of(closed).ok());
    }

    /**
     * EVID-3, the site half carrying real evidence: a craft whose satisfying records were produced
     * by a real reduction -- the planet analyser reducing a raw gradiometer series into both
     * response couplings -- is admitted when the operator takes his reduced crystal out of the
     * analyser's hopper export and inserts it into the navigation console the machine's knowledge
     * network reaches. The player stands at no screen of the machine when the gate asks, and is
     * out of the world's entity list by then, so the pocket half of the union is structurally
     * empty: the admission can only come through the site the console holds.
     */
    @Pins("EVID-3")
    @RedWitness(member = "TilePrecisionAssembler#evidenceUnion",
            note = "emptied the navigation-computer arm of the evidence union, so the site a console"
                    + " holds contributed nothing",
            fails = "a craft whose site console holds a really reduced crystal must be admitted",
            on = "2026-12-26")
    @Test
    public void siteCraftsOnACrystalARealReductionProduced() throws Exception {
        FixtureSite site = site();
        int cx = site.x + 10, cy = site.y, cz = site.z + 10;
        int ax = site.x + 34, ay = site.y, az = site.z + 34;

        MachineRecipeEndToEndKit.FixturePositions p =
                MachineRecipeEndToEndKit.placeFixture(client(), FIXTURE_KEY, cx, cy, cz);
        MachineRecipeEndToEndKit.assertFixtureValidates(client(), cx, cy, cz, FIXTURE_KEY, p.fullResp);
        Recipe gated = firstRecipe(true);
        assertTrue("the gated recipe must produce something: " + gated.raw, gated.firstOutput != null);

        Events log = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

        // The site's database: a navigation computer touching the machine's controller, so the
        // knowledge network's adjacency joins them into one site, and the solve that rebuilds the
        // topology is asked for here exactly as the first scenario asks it.
        String nav = String.join("\n", client().arrange(
                "stellurgytest nav place " + site.dim + " " + (cx + 1) + " " + cy + " " + cz));
        assertTrue("nav place failed: " + nav, Reply.of(nav).ok());
        String solved = String.join("\n", client().act(
                "stellurgytest subnet solve knowledge " + site.dim + " 1"));
        assertTrue("subnet solve failed: " + solved, Reply.of(solved).ok());

        // The real chain: the analyser reduces the raw series, the operator takes the reduced
        // crystal out of the analyser's hopper export, and inserts it into the console through the
        // console's own window.
        String crystalId = reducedCrystalAt(ax, ay, az, false, "the site scenario");
        exportCrystalOutThroughAHopper(crystalId, ax, ay, az, "the site scenario");
        depositCrystalIntoConsole(crystalId, cx + 1, cy, cz, "the site scenario");

        long held = log.markInstrumented();
        MachineRecipeEndToEndKit.fillItemIngredients(client(), FIXTURE_KEY, p, gated.itemIngredients);
        String inject = String.join("\n", client().arrange(
                "stellurgytest energy inject 0 " + p.firstPower() + " 10000000"));
        assertTrue("power inject failed: " + inject, Reply.of(inject).ok());
        String disable = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false"));
        assertTrue("machine set-disable failed: " + disable, Reply.of(disable).ok());
        String enable = String.join("\n", client().arrange(
                "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true"));
        assertTrue("machine re-enable failed: " + enable, Reply.of(enable).ok());

        String admittedWindow = log.since(held, "precision_gate");
        List<String> admissions = Events.recordsWhereAll(admittedWindow,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                "admitted", "true");
        assertFalse("a craft whose site console holds a really reduced crystal must be admitted: "
                + admittedWindow, admissions.isEmpty());

        int tickBudget = Math.max(2000, gated.time + 1000);
        String tick = String.join("\n", client().act(
                "stellurgytest tile force-tick 0 " + cx + " " + cy + " " + cz + " " + tickBudget));
        assertTrue("force-tick failed: " + tick, Reply.of(tick).ok());

        String completion = log.since(held, "machine_recipe_completed");
        List<String> completions = Events.recordsWhereAll(completion,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz));
        assertFalse("the admitted craft must run to completion: " + completion,
                completions.isEmpty());
        String outputRead = String.join("\n", client().read("stellurgytest hatch read 0 " + p.firstOutput()));
        assertTrue("the completed craft must land its family block in the output hatch: " + outputRead,
                Arrays.stream(Reply.of("hatch read", outputRead).objectArray("slots"))
                        .anyMatch(slotJson -> String.valueOf(Reply.of(slotJson).textOr("item", ""))
                                .equals(gated.firstOutput)));
    }

    /**
     * EVID-3, the pocket half carrying real evidence: the same real chain, but the reduced crystal
     * never leaves the operator. He takes it out of the analyser's hopper export, walks to the
     * machine in the world's entity list, and stands in the machine's own screen with the crystal
     * in his pocket when the gate asks; no navigation computer is placed at all, so the site half
     * of the union is structurally empty: the admission can only come through the pocket of the
     * player the screen serves. The operator is spawned into the world's entity list for this --
     * the pocket arm scans world.playerEntities, and a player who is not in it is invisible to the
     * gate no matter what he holds or what screen he has open.
     */
    @Pins("EVID-3")
    @RedWitness(member = "TilePrecisionAssembler#evidenceUnion",
            note = "emptied the player-pocket arm of the evidence union, so the pocket the screen"
                    + " serves contributed nothing",
            fails = "a craft whose operator carries a really reduced crystal in the pocket the"
                    + " screen serves must be admitted",
            on = "2026-12-26")
    @Test
    public void pocketCraftsOnACrystalARealReductionProduced() throws Exception {
        FixtureSite site = site();
        int cx = site.x + 10, cy = site.y, cz = site.z + 10;
        int ax = site.x + 34, ay = site.y, az = site.z + 34;

        MachineRecipeEndToEndKit.FixturePositions p =
                MachineRecipeEndToEndKit.placeFixture(client(), FIXTURE_KEY, cx, cy, cz);
        MachineRecipeEndToEndKit.assertFixtureValidates(client(), cx, cy, cz, FIXTURE_KEY, p.fullResp);
        Recipe gated = firstRecipe(true);
        assertTrue("the gated recipe must produce something: " + gated.raw, gated.firstOutput != null);

        Events log = new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());

        // No navigation computer is placed anywhere in this scenario: whatever admits the craft
        // must come through the player, and the legs of the union are named by what each carries.
        // The machine's cell beside the controller is cleared first, because this scenario reuses
        // the machine position an earlier scenario of this class built its own console beside, and
        // a console still standing there -- still holding its crystal -- would satisfy the site arm
        // and make this leg's pocket claim vacuous.
        String cleared = String.join("\n", client().arrange("stellurgytest fill " + site.dim + " "
                + (cx + 1) + " " + cy + " " + cz + " " + (cx + 1) + " " + cy + " " + cz
                + " minecraft:air 0"));
        assertTrue("the cell beside the machine must be cleared of any console an earlier"
                + " scenario left: " + cleared, Reply.of(cleared).ok());

        String crystalId = reducedCrystalAt(ax, ay, az, true, "the pocket scenario");
        exportCrystalOutThroughAHopper(crystalId, ax, ay, az, "the pocket scenario");

        // The operator walks to the machine IN the world's entity list, and opens its screen.
        String near = String.join("\n", client().act("stellurgytest player ensure-fake 0 "
                + (cx + 3) + " " + cy + " " + (cz + 3) + " in-world"));
        Reply nearReply = Reply.of(near);
        requireArranged("the pocket scenario -- the operator must stand at the machine, in the"
                + " world's entity list: " + near, nearReply.ok() && nearReply.bool("inWorld"));
        String opened = String.join("\n", client().arrange(
                "stellurgytest client screen 0 0 " + cx + " " + cy + " " + cz));
        Reply screen = Reply.of(opened);
        requireArranged("the pocket scenario -- the machine's own screen must open: " + opened,
                screen.ok() && "ContainerModular".equals(screen.textOr("container", null)));
        String reach = String.join("\n", client().read("stellurgytest client can-interact"));
        requireArranged("the pocket scenario -- the operator must be within the screen's reach: "
                + reach, Reply.of(reach).bool("canInteract"));
        String holding = String.join("\n", client().read("stellurgytest client slots"));
        requireArranged("the pocket scenario -- the operator must arrive at the machine's screen"
                        + " with the reduced crystal in his pocket: " + holding,
                Reply.of(holding).holdsElementWithAll("slots", "inventory", "InventoryPlayer",
                        "stackItem", crystalId));

        try {
            long held = log.markInstrumented();
            MachineRecipeEndToEndKit.fillItemIngredients(client(), FIXTURE_KEY, p, gated.itemIngredients);
            String inject = String.join("\n", client().arrange(
                    "stellurgytest energy inject 0 " + p.firstPower() + " 10000000"));
            assertTrue("power inject failed: " + inject, Reply.of(inject).ok());
            String disable = String.join("\n", client().arrange(
                    "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " false"));
            assertTrue("machine set-disable failed: " + disable, Reply.of(disable).ok());
            String enable = String.join("\n", client().arrange(
                    "stellurgytest machine set-enabled 0 " + cx + " " + cy + " " + cz + " true"));
            assertTrue("machine re-enable failed: " + enable, Reply.of(enable).ok());

            String admittedWindow = log.since(held, "precision_gate");
            List<String> admissions = Events.recordsWhereAll(admittedWindow,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz),
                    "admitted", "true");
            assertFalse("a craft whose operator carries a really reduced crystal in the pocket the"
                    + " screen serves must be admitted: " + admittedWindow, admissions.isEmpty());

            int tickBudget = Math.max(2000, gated.time + 1000);
            String tick = String.join("\n", client().act(
                    "stellurgytest tile force-tick 0 " + cx + " " + cy + " " + cz + " " + tickBudget));
            assertTrue("force-tick failed: " + tick, Reply.of(tick).ok());

            String completion = log.since(held, "machine_recipe_completed");
            List<String> completions = Events.recordsWhereAll(completion,
                    "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz));
            assertFalse("the admitted craft must run to completion: " + completion,
                    completions.isEmpty());
            String outputRead = String.join("\n",
                    client().read("stellurgytest hatch read 0 " + p.firstOutput()));
            assertTrue("the completed craft must land its family block in the output hatch: "
                            + outputRead,
                    Arrays.stream(Reply.of("hatch read", outputRead).objectArray("slots"))
                            .anyMatch(slotJson -> String.valueOf(Reply.of(slotJson).textOr("item", ""))
                                    .equals(gated.firstOutput)));
        } finally {
            // The screen, the in-world operator and the crystal in his pocket are this scenario's
            // own arrangement, and none may survive it: the screen closes first, the crystal comes
            // off the inventory onto the cursor and is dropped from it -- a later scenario of this
            // class reads this same pocket, and the one crystal it must find unambiguous is the one
            // it digs out itself -- and the operator is taken out of the world's entity list last,
            // because the retracting ensure-fake is the one that removes him.
            client().arrange("stellurgytest client close-screen");
            String held = String.join("\n", client().read("stellurgytest client slots"));
            int crystalSlot = -1;
            for (String element : Reply.of(held).objectArray("slots")) {
                if (crystalId.equals(Reply.of(element).textOr("stackItem", null))) {
                    crystalSlot = Reply.of(element).integer("slot");
                }
            }
            if (crystalSlot >= 0) {
                client().act("stellurgytest client click " + crystalSlot + " 0 PICKUP");
                client().arrange("stellurgytest client cursor minecraft:stick 0 0");
            }
            client().act("stellurgytest player ensure-fake 0 " + (ax + 2) + " " + ay + " " + (az + 2));
        }
    }
}
