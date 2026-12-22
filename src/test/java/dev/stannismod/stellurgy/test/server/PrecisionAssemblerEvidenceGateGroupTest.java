package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * What the precision assembler's evidence gate does to a real craft on a booted server: a family
 * recipe resolves, is refused while neither the operator's pocket nor the site's knowledge network
 * carries the couplings the drive is certified on, refuses WITHOUT consuming anything, and crafts
 * the moment a satisfying crystal stands in a navigation computer the machine's network reaches.
 * An ungated recipe of the same machine is untouched by any of it.
 *
 * <p>The satisfying records are synthesised through the carrier API by the evidence probe — the
 * reduction that will produce them does not exist yet, which is the written reason this group test
 * is where the player-path e2e stops: the producer of a DERIVED_COEFFICIENT record is owed by that
 * chain's own tasks, and until it exists no player path can carry one.</p>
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
}
