package dev.stannismod.stellurgy.test.server;

import org.junit.Test;

import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiPowerConsumer;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.FluidStored;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.MachineInfo;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;

import static dev.stannismod.stellurgy.test.ArrangementFailure.arrangementFailed;
import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The machine library's own rules in a running game: what a teardown leaves in a machine's hatches,
 * how a recipe pays for its ingredients when several hatches or several ingredients could pay, and
 * how a controller forms around a part whose chunk has gone and come back.
 *
 * <p>NEW-GROUP: the vendored machine library's base classes — formation, teardown and the recipe
 * cycle that every recipe machine inherits. The existing machine classes are each about ONE machine
 * (its recipe end to end, its structure validating); none of them holds the rules all of them share
 * and none of them owns.</p>
 *
 * <p>The formation, teardown, chunk-border and ingredient-claim scenarios stand a chemical reactor
 * (with two scenarios standing other machines as their subject needs): it is a shipped recipe machine
 * with two fluid input hatches and item hatches, and its structure is two rows deep — controller and
 * power plugs in front, the hatches behind — which is what lets a chunk border run between the
 * controller and its item hatch. The batch-list NBT/codec and live recipe-readout scenarios stand
 * rolling and cutting mills, the two water-fed and fluidless recipes whose readout tags they pin.
 * The survival-craftability audit asks the same library a player's question: whether every
 * ingredient the evidence gate prices, the memory crystal and the coal generator can be reached
 * from mining through registered recipes alone.</p>
 *
 * <p>What this does not see: a player. Formation is asked through the probe's call of the
 * controller's own {@code attemptCompleteStructure}, a teardown is the controller block being
 * replaced with air (which runs the block's own break hook, as a player's break does), and a recipe
 * starts when the machine is switched on, which is the hatch-change path a GUI toggle also takes.
 * The survival-craftability audit is the one exception on both counts: its ore seeds are observed
 * through a fake player's own dig entry, and its own paragraph names the instrument boundary its
 * declared vanilla edges stand on.</p>
 */
public class MachineLibraryGroupTest extends AbstractSharedServerTest {

    /** The machine every scenario stands — see the class comment for why this one. */
    private static final String MACHINE = "chemical-reactor";

    /** Its tile's simple class name, which is what {@code machine recipe-info} is keyed by. */
    private static final String MACHINE_CLASS = "TileChemicalReactor";

    /**
     * Bit 3 of a hatch's variant is "formed" — {@code BlockMultiblockStructure#hideBlock} sets it,
     * {@code destroyStructure} clears it.
     */
    private static final int FORMED_BIT = 8;

    /** What the teardown scenario puts in an item hatch: any stack the hatch holds whole. */
    private static final String HELD_ITEM = "minecraft:dirt";
    private static final int HELD_ITEMS = 5;

    /** What it puts in a fluid hatch: any fluid and amount the hatch takes whole. */
    private static final String HELD_FLUID = "water";
    private static final int HELD_FLUID_MB = 1000;

    /** The item the ingredient-claiming scenario lists twice: any item an input hatch takes. */
    private static final String CLAIMED_ITEM = "minecraft:stick";

    /** The ingredient whose recipe the fluid scenario starts: the only reactor recipe it appears in. */
    private static final String FLUID_RECIPE_ITEM = "minecraft:bone";

    /** One read step of {@link Events}' waits, in ticks — the granularity a link is noticed at. */
    private static final int READ_STEP_TICKS = 5;

    // ---- the fixture -------------------------------------------------------------------------

    /** A reactor standing at a chosen controller position, formed, with where its parts are. */
    private static final class Reactor {
        final int dim;
        final int cx, cy, cz;
        final int[] input;
        final int[][] fluidInputs;
        final int[][] fluidOutputs;
        final int[][] powerPlugs;

        Reactor(int dim, int cx, int cy, int cz, Reply fixture) {
            this.dim = dim;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.input = fixture.requireBlockPos("inputPos");
            this.fluidInputs = fixture.blockPosArray("liquidInputPositions");
            this.fluidOutputs = fixture.blockPosArray("liquidOutputPositions");
            this.powerPlugs = fixture.blockPosArray("powerPositions");
        }

        String controller() {
            return dim + " " + cx + " " + cy + " " + cz;
        }

        /**
         * The motor's cell. {@code TileChemicalReactor#structure} puts it in the second layer, middle of
         * the front row — directly under the controller ({@code y = 1, z = 0, x = 1}, the controller
         * being {@code y = 0, z = 0, x = 1}); the fixture stands the reactor facing north, which keeps
         * x and z where the array has them. The fixture's reply names no motor, so this is the one
         * cell computed here, and every scenario using it first reads a motor standing there.
         */
        int[] motor() {
            return new int[]{cx, cy - 1, cz};
        }

        /**
         * The fluid output hatch the controller's validation walk reaches LAST: the walk goes layer by
         * layer, row by row, and along a row towards decreasing x for a north-facing machine
         * ({@code TileMultiBlock#completeStructure}), and the reactor's last row of its last layer is
         * {@code l O l} — so it is the output hatch with the smaller x.
         */
        int[] lastWalkedFluidOutput() {
            int[] last = fluidOutputs[0];
            for (int[] hatch : fluidOutputs) {
                if (hatch[0] < last[0]) {
                    last = hatch;
                }
            }
            return last;
        }
    }

    /** The registry name of the block a formation stands in a replaced cell ({@code LibVulpes}: {@code placeHolder}). */
    private static final String PLACEHOLDER = "libvulpes:placeholder";

    /** A motor that runs a machine at twice its speed: {@code LibVulpes} registers it with time multiplier 1/2. */
    private static final String HALF_TIME_MOTOR = "libvulpes:enhancedmotor";
    private static final float HALF_TIME_MOTOR_MULTIPLIER = 1 / 2f;

    /** A motor that runs a machine at four times its speed: registered with time multiplier 1/4. */
    private static final String QUARTER_TIME_MOTOR = "libvulpes:elitemotor";
    private static final float QUARTER_TIME_MOTOR_MULTIPLIER = 1 / 4f;

    /** What stands at {@code pos}: its block's registry name and metadata, as one reply. */
    private Reply cellAt(int dim, int[] pos) throws Exception {
        return read("stellurgytest block at " + at(dim, pos));
    }

    /**
     * Puts back a block exactly as it was read: the same registry name and metadata. Used to stand a
     * part of a machine again after a scenario took it away.
     */
    private void putBack(int dim, int[] pos, Reply asItWas) throws Exception {
        arrange("stellurgytest place " + at(dim, pos) + " " + asItWas.text("block") + " "
                + asItWas.integer("meta")).requireOk();
        Reply now = cellAt(dim, pos);
        requireArranged("the block at " + at(dim, pos) + " must be back as it was (" + asItWas + "): " + now,
                now.text("block").equals(asItWas.text("block")) && now.integer("meta") == asItWas.integer("meta"));
    }

    /**
     * Tears a formed reactor down the way a player breaking one of its parts does: one power plug is
     * replaced with air, which runs the plug block's own break hook ({@code BlockMultiblockStructure#breakBlock})
     * and through it the controller's teardown. The controller's tile is the same before and after.
     * Answers the plug as it stood, unformed, for {@link #putBack}.
     */
    private void tearDownByItsPlug(Reactor reactor, Reply plugUnformed) throws Exception {
        int[] plug = reactor.powerPlugs[0];
        arrange("stellurgytest place " + at(reactor.dim, plug) + " minecraft:air").requireOk();
        requireArranged("breaking a power plug must have torn the reactor down", !isComplete(reactor));
        putBack(reactor.dim, plug, plugUnformed);
    }

    /**
     * The reactor recipe whose ingredients and outputs are fluids only — read off every recipe the
     * machine has, then chosen: no item ingredient, no item output, one fluid output, and no more fluid
     * ingredients than the reactor has fluid input hatches (one fluid to a tank). Refused as an
     * arrangement failure when the machine has none.
     */
    private Reply fluidOnlyRecipe(Reactor reactor) throws Exception {
        int total = read("stellurgytest machine recipe-info " + MACHINE_CLASS + " 0").integer("totalRecipes");
        java.util.List<Reply> candidates = new java.util.ArrayList<>();
        for (int i = 0; i < total; i++) {
            candidates.add(read("stellurgytest machine recipe-info " + MACHINE_CLASS + " " + i));
        }
        for (Reply recipe : candidates) {
            int fluidsIn = recipe.arrayLength("fluidIngredients");
            if (recipe.arrayLength("ingredients") == 0 && recipe.arrayLength("outputs") == 0
                    && recipe.arrayLength("fluidOutputs") == 1
                    && fluidsIn >= 1 && fluidsIn <= reactor.fluidInputs.length) {
                return recipe;
            }
        }
        arrangementFailed("the reactor must have a recipe of fluids only, with one fluid output — read "
                + total + " recipes");
        throw new IllegalStateException("arrangementFailed returned");
    }

    /** Fills the reactor's fluid input hatches with one batch of {@code recipe}: ingredient i into hatch i. */
    private void fillOneBatch(Reactor reactor, Reply recipe) throws Exception {
        String[] ingredients = recipe.objectArray("fluidIngredients");
        for (int i = 0; i < ingredients.length; i++) {
            Reply ingredient = Reply.of("fluid ingredient " + i, ingredients[i]);
            requireArranged("fluid input hatch " + i + " must take one batch of " + ingredient,
                    fill(reactor.dim, reactor.fluidInputs[i], ingredient.text("fluid"), ingredient.integer("amount"))
                            == ingredient.integer("amount"));
        }
    }

    /** How much of {@code fluid} the given hatches hold between them. */
    private int heldIn(int dim, int[][] hatches, String fluid) throws Exception {
        int held = 0;
        for (int[] hatch : hatches) {
            held += fluidIn(dim, hatch).amountOf(fluid);
        }
        return held;
    }

    private MachineInfo machine(Reactor reactor) throws Exception {
        return MachineInfo.at(c -> read(c).raw(), reactor.dim, reactor.cx, reactor.cy, reactor.cz);
    }

    private static String at(int dim, int[] pos) {
        return dim + " " + pos[0] + " " + pos[1] + " " + pos[2];
    }

    /** Builds the reactor's blocks with its controller at {@code (cx, cy, cz)}; not yet formed. */
    private Reactor standReactor(int dim, int cx, int cy, int cz) throws Exception {
        String cmd = "stellurgytest fixture machine " + MACHINE + " " + dim + " " + cx + " " + cy + " " + cz;
        Reply fixture = arrange(cmd);
        requireArranged("every cell of the reactor must have resolved to a block: " + fixture,
                fixture.integer("unresolved") == 0);
        Reactor reactor = new Reactor(dim, cx, cy, cz, fixture);
        requireArranged("the reactor must report more than one fluid input hatch: " + fixture,
                reactor.fluidInputs.length > 1);
        return reactor;
    }

    /** Forms a stood reactor, refusing as an arrangement failure when it does not form. */
    private void form(Reactor reactor) throws Exception {
        String cmd = "stellurgytest machine try-complete " + reactor.controller();
        Reply formed = act(cmd);
        requireArranged("the reactor must form before the scenario starts: " + formed, formed.bool("isComplete"));
    }

    private boolean isComplete(Reactor reactor) throws Exception {
        return MachineInfo.at(c -> read(c).raw(), reactor.dim, reactor.cx, reactor.cy, reactor.cz).isComplete();
    }

    private int blockMeta(int dim, int[] pos) throws Exception {
        return read("stellurgytest block at " + at(dim, pos)).integer("meta");
    }

    private Reply hatchContents(int dim, int[] pos) throws Exception {
        return read("stellurgytest hatch read " + at(dim, pos));
    }

    private FluidStored fluidIn(int dim, int[] pos) throws Exception {
        return FluidStored.of(read("stellurgytest fluid stored " + at(dim, pos)).raw());
    }

    private int fill(int dim, int[] pos, String fluid, int mb) throws Exception {
        return arrange("stellurgytest fluid inject " + at(dim, pos) + " " + fluid + " " + mb).integer("filled");
    }

    private boolean chunkLoaded(int dim, int chunkX, int chunkZ) throws Exception {
        return read("stellurgytest chunk loaded " + dim + " " + chunkX + " " + chunkZ).bool("loaded");
    }

    private Events events() {
        return new Events(c -> read(c).raw(), ticks -> GameTicks.advance(client(), GameTicks.server(), ticks),
                evictionReports());
    }

    // ---- teardown ----------------------------------------------------------------------------

    /**
     * Tearing a machine down leaves its hatches holding what they held.
     *
     * <p>Contract: fails if {@code TileMultiBlock#destroyBlockAt} stops deciding that a part whose
     * block keeps a tile after unforming keeps THAT tile — the one holding the items and fluid — and
     * gives it up for a fresh, empty one. The hatch is not broken here; only the controller is.</p>
     */
    @Pins("INV-LVP-30")
    @RedWitness(member = "TileMultiBlock#destroyBlockAt", at = "if(!unformed.getBlock().hasTileEntity(unformed))",
            replacedBy = "", fails = "after the teardown the item hatch must still hold the 5 minecraft:dirt it held",
            on = "2026-10-19")
    @Test
    public void tearingDownAMachineLeavesItsHatchesHoldingWhatTheyHeld() throws Exception {
        FixtureSite site = clearedSite(2, 3, "the reactor's volume");
        Reactor reactor = standReactor(site.dim, site.x + 2, site.y + 2, site.z + 1);
        form(reactor);
        int[] fluidHatch = reactor.fluidInputs[0];

        arrange("stellurgytest hatch fill " + at(reactor.dim, reactor.input) + " 0 " + HELD_ITEM + " " + HELD_ITEMS);
        requireArranged("the fluid hatch must take all of what it is given",
                fill(reactor.dim, fluidHatch, HELD_FLUID, HELD_FLUID_MB) == HELD_FLUID_MB);
        requireArranged("the item hatch must hold its stack before the teardown: "
                        + hatchContents(reactor.dim, reactor.input),
                hatchContents(reactor.dim, reactor.input).holdsElementWithAll("slots",
                        "slot", "0", "item", HELD_ITEM, "count", String.valueOf(HELD_ITEMS)));
        requireArranged("the item hatch must stand formed before the teardown",
                (blockMeta(reactor.dim, reactor.input) & FORMED_BIT) != 0);

        arrange("stellurgytest place " + reactor.controller() + " minecraft:air");

        assertEquals("removing the controller must have unformed the item hatch — otherwise nothing was"
                        + " torn down and the readings below say nothing about a teardown",
                0, blockMeta(reactor.dim, reactor.input) & FORMED_BIT);
        Reply items = hatchContents(reactor.dim, reactor.input);
        FluidStored fluid = fluidIn(reactor.dim, fluidHatch);
        assertTrue("after the teardown the item hatch must still hold the " + HELD_ITEMS + " " + HELD_ITEM
                        + " it held and the fluid hatch its " + HELD_FLUID_MB + " mB of " + HELD_FLUID
                        + " — items: " + items + ", fluid: " + fluid,
                items.holdsElementWithAll("slots", "slot", "0", "item", HELD_ITEM,
                        "count", String.valueOf(HELD_ITEMS))
                        && fluid.amountOf(HELD_FLUID) == HELD_FLUID_MB);
    }

    // ---- the recipe cycle --------------------------------------------------------------------

    /** The one reactor recipe naming {@link #FLUID_RECIPE_ITEM}: its fluid and how much of it. */
    private Reply fluidRecipeIngredient() throws Exception {
        String first = "stellurgytest machine recipe-info " + MACHINE_CLASS + " 0";
        int total = read(first).integer("totalRecipes");
        Reply found = null;
        int matches = 0;
        for (int i = 0; i < total; i++) {
            Reply recipe = read("stellurgytest machine recipe-info " + MACHINE_CLASS + " " + i);
            if (recipe.holdsElement("ingredients", "item", FLUID_RECIPE_ITEM)) {
                matches++;
                found = recipe;
            }
        }
        if (matches != 1 || found.objectArray("fluidIngredients").length != 1) {
            arrangementFailed("exactly one reactor recipe must name " + FLUID_RECIPE_ITEM + ", with one fluid"
                    + " ingredient — found " + matches + (found == null ? "" : ", the last: " + found));
        }
        return Reply.of("the " + FLUID_RECIPE_ITEM + " recipe's fluid ingredient",
                found.objectArray("fluidIngredients")[0]);
    }

    /**
     * A recipe draws its fluid once, however many fluid input hatches could pay it.
     *
     * <p>Contract: fails if {@code TileMultiblockMachine#drainFluidIngredients} stops deciding that each
     * fluid ingredient is drained as what is STILL OWED of it, hatch after hatch, rather than in full
     * from every hatch that holds it. Each hatch here holds exactly one recipe's worth, so the two
     * answers differ by one whole recipe's worth.</p>
     */
    @Pins("INV-LVP-32")
    @RedWitness(member = "TileMultiblockMachine#drainFluidIngredients",
            at = "if(fluidInputCounter[i] <= 0) continue; FluidStack stillOwed = recipe.getFluidIngredients().get(i).copy();"
                    + " stillOwed.amount = fluidInputCounter[i];",
            replacedBy = "FluidStack stillOwed = recipe.getFluidIngredients().get(i).copy();",
            fails = "starting the recipe must draw 10 mB of nitrogen in total from the 2 hatches", on = "2026-10-19")
    @Test
    public void aRecipeDrawsItsFluidOnceAcrossTwoFluidInputHatches() throws Exception {
        Reply ingredient = fluidRecipeIngredient();
        String fluid = ingredient.text("fluid");
        int owed = ingredient.integer("amount");

        FixtureSite site = clearedSite(2, 3, "the reactor's volume");
        Reactor reactor = standReactor(site.dim, site.x + 2, site.y + 2, site.z + 1);
        form(reactor);
        for (int[] hatch : reactor.fluidInputs) {
            requireArranged("each fluid input hatch must take one recipe's worth of " + fluid,
                    fill(reactor.dim, hatch, fluid, owed) == owed);
        }
        arrange("stellurgytest hatch fill " + at(reactor.dim, reactor.input) + " 0 " + FLUID_RECIPE_ITEM + " 1");

        Reply enabled = arrange("stellurgytest machine set-enabled " + reactor.controller() + " true");
        requireArranged("the reactor must switch on: " + enabled, enabled.bool("enabled"));

        MachineInfo info = MachineInfo.at(c -> read(c).raw(), reactor.dim, reactor.cx, reactor.cy, reactor.cz);
        assertTrue("switching the reactor on must have started a recipe: " + info,
                info.reply().bool("isRunning"));
        Reply items = hatchContents(reactor.dim, reactor.input);
        assertFalse("the recipe that started must be the " + FLUID_RECIPE_ITEM + " one — its "
                        + FLUID_RECIPE_ITEM + " must have been taken: " + items,
                items.holdsElement("slots", "item", FLUID_RECIPE_ITEM));

        int left = 0;
        StringBuilder each = new StringBuilder();
        for (int[] hatch : reactor.fluidInputs) {
            FluidStored stored = fluidIn(reactor.dim, hatch);
            left += stored.amountOf(fluid);
            each.append(' ').append(stored);
        }
        int held = reactor.fluidInputs.length * owed;
        assertEquals("starting the recipe must draw " + owed + " mB of " + fluid + " in total from the "
                        + reactor.fluidInputs.length + " hatches, which held " + owed + " each — left:" + each,
                held - owed, left);
    }

    /**
     * A recipe that lists the same item twice needs two of it, and starting it takes two.
     *
     * <p>Contract: fails if {@code TileMultiblockMachine#canProcessRecipe} stops deciding that a slot
     * already promised to one ingredient cannot also pay the next, or if
     * {@code TileMultiblockMachine#consumeItems} stops taking from exactly the slots that check
     * claimed. No shipped recipe repeats an item, so the recipe is handed to the machine by the probe
     * (see the {@code vulpes recipe-claim} verb); what is under test is how the machine matches it.</p>
     */
    @Pins("INV-LVP-31")
    @RedWitness(member = "TileMultiblockMachine#claimFrom",
            at = "stackInSlot.getCount() - takenFromSlot[i] >= stack.getCount()",
            replacedBy = "stackInSlot.getCount() >= stack.getCount()",
            fails = "one minecraft:stick must not satisfy a recipe that lists it twice", on = "2026-10-19")
    @Test
    public void anIngredientListedTwiceNeedsAndTakesTwoItems() throws Exception {
        FixtureSite site = clearedSite(2, 3, "the reactor's volume");
        Reactor reactor = standReactor(site.dim, site.x + 2, site.y + 2, site.z + 1);
        form(reactor);
        String claim = "stellurgytest vulpes recipe-claim " + reactor.controller() + " " + CLAIMED_ITEM + " 1 ";

        arrange("stellurgytest hatch fill " + at(reactor.dim, reactor.input) + " 0 " + CLAIMED_ITEM + " 1");
        assertTrue("one " + CLAIMED_ITEM + " must satisfy a recipe that lists it once",
                arrange(claim + "1 false").bool("canProcess"));
        assertFalse("one " + CLAIMED_ITEM + " must not satisfy a recipe that lists it twice",
                arrange(claim + "2 false").bool("canProcess"));

        arrange("stellurgytest hatch fill " + at(reactor.dim, reactor.input) + " 0 " + CLAIMED_ITEM + " 2");
        Reply started = arrange(claim + "2 true");
        assertTrue("two " + CLAIMED_ITEM + " must satisfy a recipe that lists it twice: " + started,
                started.bool("canProcess") && started.bool("consumed"));
        Reply items = hatchContents(reactor.dim, reactor.input);
        assertFalse("starting a recipe that lists " + CLAIMED_ITEM + " twice must take both: " + items,
                items.holdsElement("slots", "item", CLAIMED_ITEM));
    }

    /** The etching lens, which the precision laser etcher's recipes list and never use up. */
    private static final String LENS = "stellurgy:lens";

    /**
     * The precision laser etcher takes exactly the slots its start check claimed, and keeps its lens.
     *
     * <p>Contract: fails if the etcher stops starting a recipe through
     * {@code TileMultiblockMachine#consumeItems} — the claim {@code canProcessRecipe} made — and takes
     * its ingredients by a first-fit of its own, or if {@code TilePrecisionLaserEtcher#consumesIngredient}
     * stops deciding that the lens stays. The recipe is handed to the machine by the probe (the
     * {@code vulpes recipe-take} verb): a lens, one stick, then two sticks, against a hatch holding the
     * lens, a stack of two sticks and a stack of one. Only one matching exists — the single stick
     * from the stack of one, the pair from the stack of two — and a first-fit that hands the single
     * stick the stack of two finds no pair left for the second ingredient, so it starts the recipe
     * with two sticks still in the hatch.</p>
     * <p>The sticks verdict is witnessed by letting a slot pay two ingredients: the single stick and the
     * pair are then both claimed from the stack of two, and the stack of one is left in the hatch.</p>
     */
    @Pins("INV-LVP-31")
    @RedWitness(verdict = "starting the recipe must take all three sticks it claimed",
            member = "TileMultiblockMachine#claimFrom",
            at = "stackInSlot.getCount() - takenFromSlot[i] >= stack.getCount()",
            replacedBy = "stackInSlot.getCount() >= stack.getCount()",
            fails = "starting the recipe must take all three sticks it claimed", on = "2026-10-19")
    @RedWitness(verdict = "the etcher must keep its lens",
            member = "TilePrecisionLaserEtcher#consumesIngredient", at = "return !isLensItem(ingredient);",
            replacedBy = "return true;", fails = "the etcher must keep its lens", on = "2026-10-19")
    @Test
    public void theEtcherTakesWhatItsCheckClaimedAndKeepsItsLens() throws Exception {
        FixtureSite site = clearedSite(1, 3, "the etcher's volume");
        int cx = site.x + 2;
        int cy = site.y + 1;
        int cz = site.z + 1;
        String controller = site.dim + " " + cx + " " + cy + " " + cz;
        Reply fixture = arrange("stellurgytest fixture machine precision-laser-etcher " + controller);
        requireArranged("every cell of the etcher must have resolved to a block: " + fixture,
                fixture.integer("unresolved") == 0);
        int[] input = fixture.requireBlockPos("inputPos");
        Reply formed = act("stellurgytest machine try-complete " + controller);
        requireArranged("the etcher must form before the scenario starts: " + formed, formed.bool("isComplete"));

        arrange("stellurgytest hatch fill " + at(site.dim, input) + " 0 " + LENS + " 1");
        arrange("stellurgytest hatch fill " + at(site.dim, input) + " 1 " + CLAIMED_ITEM + " 2");
        arrange("stellurgytest hatch fill " + at(site.dim, input) + " 2 " + CLAIMED_ITEM + " 1");
        Reply before = hatchContents(site.dim, input);
        requireArranged("the hatch must hold the lens, two sticks and one stick before the recipe starts: "
                        + before,
                before.holdsElementWithAll("slots", "slot", "0", "item", LENS, "count", "1")
                        && before.holdsElementWithAll("slots", "slot", "1", "item", CLAIMED_ITEM, "count", "2")
                        && before.holdsElementWithAll("slots", "slot", "2", "item", CLAIMED_ITEM, "count", "1"));

        Reply started = arrange("stellurgytest vulpes recipe-take " + controller + " true "
                + LENS + " 1 " + CLAIMED_ITEM + " 1 " + CLAIMED_ITEM + " 2");
        requireArranged("the hatch must satisfy the recipe, or nothing was started: " + started,
                started.bool("canProcess") && started.bool("consumed"));

        Reply items = hatchContents(site.dim, input);
        assertFalse("starting the recipe must take all three sticks it claimed — hatch now: " + items,
                items.holdsElement("slots", "item", CLAIMED_ITEM));
        assertTrue("the etcher must keep its lens, which the recipe needs present and never uses up —"
                        + " hatch now: " + items,
                items.holdsElementWithAll("slots", "slot", "0", "item", LENS, "count", "1"));
    }

    // ---- formation across a chunk border -----------------------------------------------------

    /**
     * Stands a reactor whose controller row and hatch row are in two different chunks, side by side
     * along Z: the controller's chunk is {@code controllerChunk}, the item input hatch's is
     * {@code hatchChunk}.
     */
    private Reactor standAcrossAChunkBorder(FixtureSite site) throws Exception {
        int cx = site.x + 2;
        int cz = site.z | 15;
        Reactor reactor = standReactor(site.dim, cx, site.y + 2, cz);
        requireArranged("the controller and its item input hatch must stand in different chunks: controller z="
                        + cz + ", hatch z=" + reactor.input[2],
                (cz >> 4) != (reactor.input[2] >> 4));
        requireArranged("the reactor's three columns must share one chunk along X: x=" + (cx - 1) + ".." + (cx + 1),
                ((cx - 1) >> 4) == ((cx + 1) >> 4));
        return reactor;
    }

    /**
     * Asking a controller to form does not load the chunk of the part it asks about.
     *
     * <p>Contract: fails if {@code TileMultiBlock#completeStructure} stops deciding "this part is not
     * loaded, refuse" from what is in memory, and asks a question that loads the chunk to answer it.
     * The power plugs are swapped for plain Forge input plugs first: the creative plug the fixture
     * places pushes energy into its neighbours every tick, and its neighbour across the border would
     * load that chunk on its own.</p>
     */
    @Pins("INV-LVP-33")
    @RedWitness(member = "TileMultiBlock#completeStructure(IBlockState)", at = "if(!world.isBlockLoaded(globalPos, false))",
            replacedBy = "if(!world.getChunkFromBlockCoords(globalPos).isLoaded())",
            fails = "a controller whose part stands in an unloaded chunk must refuse to form, and asking must not"
                    + " load that chunk", on = "2026-10-19")
    @Test
    public void formingAMachineDoesNotLoadThePartsChunkItAsksAbout() throws Exception {
        FixtureSite site = clearedSite(12, 3, "the reactor's volume, which reaches the next chunk south");
        Reactor reactor = standAcrossAChunkBorder(site);
        for (int[] plug : reactor.powerPlugs) {
            arrange("stellurgytest place " + at(reactor.dim, plug) + " libvulpes:forgepowerinput");
        }
        form(reactor);
        int chunkX = reactor.cx >> 4;
        int controllerChunkZ = reactor.cz >> 4;
        int hatchChunkZ = reactor.input[2] >> 4;
        Events events = events();

        arrange("stellurgytest chunk forceload " + reactor.dim + " " + chunkX + " " + controllerChunkZ);
        try {
            long mark = events.markInstrumented();
            Reply drop = arrange("stellurgytest vulpes chunk-drop " + reactor.dim + " " + chunkX + " " + hatchChunkZ);
            requireArranged("the hatch's chunk must be out of memory before the controller is asked: " + drop,
                    drop.bool("dropped") && !chunkLoaded(reactor.dim, chunkX, hatchChunkZ));
            // A dropped chunk's tiles hear of it on the world's next tick (World#updateEntities), and
            // the hatch tells its controller then; the record is that telling.
            events.awaitRecordWithFields(mark, "multiblock_part_lost",
                    "the item hatch unloading must un-complete its controller", READ_STEP_TICKS,
                    "x", String.valueOf(reactor.cx), "y", String.valueOf(reactor.cy), "z", String.valueOf(reactor.cz));
            requireArranged("the item hatch unloading must have un-completed its controller",
                    !isComplete(reactor));
            requireArranged("the hatch's chunk must still be out of memory when the controller is asked, or a"
                    + " load below could not be put down to the asking", !chunkLoaded(reactor.dim, chunkX, hatchChunkZ));

            Reply attempt = act("stellurgytest machine try-complete " + reactor.controller());
            boolean loadedByTheAttempt = chunkLoaded(reactor.dim, chunkX, hatchChunkZ);

            assertTrue("a controller whose part stands in an unloaded chunk must refuse to form, and asking"
                            + " must not load that chunk — chunk loaded after the attempt: " + loadedByTheAttempt
                            + ", attempt: " + attempt,
                    !loadedByTheAttempt && !attempt.bool("isComplete"));

            Reply reload = arrange("stellurgytest chunk cycle " + reactor.dim + " " + chunkX + " " + hatchChunkZ);
            requireArranged("the hatch's chunk must be back for the control: " + reload, reload.bool("reloaded"));
            Reply control = act("stellurgytest machine try-complete " + reactor.controller());
            requireArranged("with the part's chunk back the same structure must form, or the refusal above"
                    + " cannot be put down to the unloaded chunk: " + control, control.bool("isComplete"));
        } finally {
            arrange("stellurgytest chunk release " + reactor.dim + " " + chunkX + " " + controllerChunkZ);
        }
    }

    /**
     * A part whose chunk unloads un-completes its controller, though the controller stands one block
     * from the border and its own chunk stays loaded.
     *
     * <p>Contract: fails if {@code TilePointer#getFinalPointedTile} stops deciding that a master is
     * reachable when its OWN chunk is loaded, and asks instead whether an area around it is — which,
     * for a controller on a chunk border, is false exactly when the part's chunk has gone, so the part
     * never tells it and the controller runs on with a part that is not in the world. The power plugs
     * are swapped for plain Forge input plugs first: the creative plug the fixture places pushes energy
     * into its neighbours every tick, and its neighbour across the border would load that chunk back
     * and make the area whole again.</p>
     */
    @Pins("INV-LVP-34")
    @RedWitness(member = "TilePointer#getFinalPointedTile", at = "if(world.isBlockLoaded(masterBlockPos, false))",
            replacedBy = "if(world.isAreaLoaded(masterBlockPos, 1))",
            fails = "the item hatch, unloading, must tell its controller across the chunk border", on = "2026-10-19")
    @Test
    public void aPartUnloadingAcrossAChunkBorderUncompletesItsController() throws Exception {
        FixtureSite site = clearedSite(12, 3, "the reactor's volume, which reaches the next chunk south");
        Reactor reactor = standAcrossAChunkBorder(site);
        for (int[] plug : reactor.powerPlugs) {
            arrange("stellurgytest place " + at(reactor.dim, plug) + " libvulpes:forgepowerinput");
        }
        form(reactor);
        int chunkX = reactor.cx >> 4;
        int controllerChunkZ = reactor.cz >> 4;
        int hatchChunkZ = reactor.input[2] >> 4;
        Events events = events();

        arrange("stellurgytest chunk forceload " + reactor.dim + " " + chunkX + " " + controllerChunkZ);
        try {
            long mark = events.markInstrumented();
            Reply drop = arrange("stellurgytest vulpes chunk-drop " + reactor.dim + " " + chunkX + " " + hatchChunkZ);
            requireArranged("the hatch's chunk must be out of memory: " + drop,
                    drop.bool("dropped") && !chunkLoaded(reactor.dim, chunkX, hatchChunkZ));

            // A dropped chunk's tiles hear of it on the world's next tick (World#updateEntities), which
            // runs every tick here because the controller's chunk is held; one read step covers it.
            events.awaitRecordWithFields(mark, "multiblock_part_lost",
                    "the item hatch, unloading, must tell its controller across the chunk border", READ_STEP_TICKS,
                    "x", String.valueOf(reactor.cx), "y", String.valueOf(reactor.cy), "z", String.valueOf(reactor.cz));
            requireArranged("the hatch's chunk must still be out of memory when the telling is read, or it may"
                    + " have come from the chunk loading back", !chunkLoaded(reactor.dim, chunkX, hatchChunkZ));
            assertFalse("a controller whose part has unloaded must not stand complete", isComplete(reactor));
        } finally {
            arrange("stellurgytest chunk release " + reactor.dim + " " + chunkX + " " + controllerChunkZ);
        }
    }

    /**
     * A recipe machine whose item hatch's chunk unloaded and came back forms again on its own.
     *
     * <p>Contract: fails if {@code TileMultiblockMachine#update} stops asking an incomplete machine to
     * re-form every {@code TileMultiPowerConsumer#FORMATION_RETRY_PERIOD_TICKS}. The unload is real:
     * the hatch's chunk is saved, dropped and read back, and the hatch un-completes its controller as
     * it unloads. Nobody right-clicks anything afterwards.</p>
     */
    @Pins("INV-LVP-35")
    @RedWitness(member = "TileMultiblockMachine#update", at = "retryFormationIfDue();", replacedBy = "",
            fails = "the machine must form again on its own once its part is back", on = "2026-10-19")
    @Test
    public void aRecipeMachineWhosePartCameBackFormsAgainOnItsOwn() throws Exception {
        FixtureSite site = clearedSite(12, 3, "the reactor's volume, which reaches the next chunk south");
        Reactor reactor = standAcrossAChunkBorder(site);
        form(reactor);
        int chunkX = reactor.cx >> 4;
        int controllerChunkZ = reactor.cz >> 4;
        int hatchChunkZ = reactor.input[2] >> 4;
        Events events = events();

        arrange("stellurgytest chunk forceload " + reactor.dim + " " + chunkX + " " + controllerChunkZ);
        boolean hatchChunkHeld = false;
        try {
            long mark = events.markInstrumented();
            Reply cycle = arrange("stellurgytest chunk cycle " + reactor.dim + " " + chunkX + " " + hatchChunkZ);
            requireArranged("the hatch's chunk must have been dropped and read back: " + cycle,
                    cycle.bool("dropped") && cycle.bool("reloaded"));
            arrange("stellurgytest chunk forceload " + reactor.dim + " " + chunkX + " " + hatchChunkZ);
            hatchChunkHeld = true;

            events.awaitRecordWithFields(mark, "multiblock_part_lost",
                    "the item hatch unloading must un-complete its controller", READ_STEP_TICKS,
                    "x", String.valueOf(reactor.cx), "y", String.valueOf(reactor.cy), "z", String.valueOf(reactor.cz));

            // The budget is production's retry period, plus two read steps for the wait to notice.
            // Nothing tries to form the machine between the mark and the unload — it is complete — so
            // a complete formation in this window comes after the part was lost.
            events.awaitRecordWithFields(mark, "multiblock_formation",
                    "the machine must form again on its own once its part is back",
                    (int) TileMultiPowerConsumer.FORMATION_RETRY_PERIOD_TICKS + 2 * READ_STEP_TICKS,
                    "x", String.valueOf(reactor.cx), "y", String.valueOf(reactor.cy), "z", String.valueOf(reactor.cz),
                    "complete", "true");

            assertTrue("the machine must stand complete after re-forming, not only have formed once",
                    isComplete(reactor));
        } finally {
            arrange("stellurgytest chunk release " + reactor.dim + " " + chunkX + " " + controllerChunkZ);
            if (hatchChunkHeld) {
                arrange("stellurgytest chunk release " + reactor.dim + " " + chunkX + " " + hatchChunkZ);
            }
        }
    }

    // ---- validation before mutation, and the placeholder ------------------------------------

    /** The reactor's volume from the site: controller row and hatch row, two layers, one block either side. */
    private Reactor standReactorOn(FixtureSite site) throws Exception {
        return standReactor(site.dim, site.x + 2, site.y + 2, site.z + 1);
    }

    /**
     * A structure that fails its check on the last cell it walks changes nothing in the world.
     *
     * <p>Contract: fails if {@code TileMultiBlock#completeStructure} stops deciding that the whole
     * structure is checked before any cell of it is changed — that a refused attempt hides no hatch and
     * stands no placeholder. The cell made wrong is the last one the walk reaches, so a check that
     * changed cells as it went would have reached the item input hatch and the motor before refusing.
     * A formation changes both: the reactor hides its hatches (the hatch's {@link #FORMED_BIT}) and
     * stands a placeholder in the motor's cell. The control puts the cell right and forms, which proves
     * both readings see a formation's changes.</p>
     *
     * <p>Not seen here: the clause's second half, that a failed attempt leaves the controller with no
     * ports. The ports are a cache the controller keeps, and a machine that is not complete refuses
     * every recipe at {@code canProcessRecipe}'s completeness check before any port is consulted, so no
     * player-visible behaviour tells an emptied cache from a stale one.</p>
     */
    @Pins("INV-LVP-06")
    @RedWitness(member = "TileMultiBlock#completeStructure(IBlockState)", at = "if(tile != null) tiles.add(tile);",
            replacedBy = "if(tile != null) tiles.add(tile); if(shouldHideBlock(world, globalPos, blockState)"
                    + " && block instanceof BlockMultiblockStructure) ((BlockMultiblockStructure)block)"
                    + ".hideBlock(world, globalPos, blockState);",
            fails = "a refused attempt must leave the item input hatch unformed", on = "2026-10-26")
    @Test
    public void aStructureRefusedOnTheLastCellItWalksChangesNoCell() throws Exception {
        FixtureSite site = clearedSite(0, 2, "the reactor's volume");
        Reactor reactor = standReactorOn(site);
        int[] motorCell = reactor.motor();
        Reply motor = cellAt(reactor.dim, motorCell);
        requireArranged("a motor must stand in the reactor's motor cell: " + motor,
                motor.text("block").contains("motor"));
        int[] lastCell = reactor.lastWalkedFluidOutput();
        Reply lastHatch = cellAt(reactor.dim, lastCell);
        arrange("stellurgytest place " + at(reactor.dim, lastCell) + " minecraft:stone").requireOk();

        Reply refused = act("stellurgytest machine try-complete " + reactor.controller());
        requireArranged("a reactor with a stone where its last output hatch belongs must be refused: " + refused,
                !refused.bool("isComplete"));

        Reply motorAfter = cellAt(reactor.dim, motorCell);
        assertEquals("a refused attempt must leave the item input hatch unformed — its meta has the formed bit"
                        + " set: " + cellAt(reactor.dim, reactor.input),
                0, blockMeta(reactor.dim, reactor.input) & FORMED_BIT);
        assertEquals("a refused attempt must leave the motor where it stood, not a placeholder: " + motorAfter,
                motor.text("block"), motorAfter.text("block"));

        putBack(reactor.dim, lastCell, lastHatch);
        form(reactor);
        requireArranged("the control: a formation must hide the item input hatch, or the reading above could not"
                + " have seen one", (blockMeta(reactor.dim, reactor.input) & FORMED_BIT) != 0);
        requireArranged("the control: a formation must stand a placeholder in the motor's cell, or the reading"
                + " above could not have seen one: " + cellAt(reactor.dim, motorCell),
                PLACEHOLDER.equals(cellAt(reactor.dim, motorCell).text("block")));
    }

    /**
     * A block a formation replaces is held by a placeholder, and stands again when the machine is torn
     * down.
     *
     * <p>Contract: fails if {@code TileMultiBlock#completeStructure} stops putting a placeholder in a
     * cell whose block is not a machine part (the motor), or if {@code TileMultiBlock#destroyBlockAt}
     * stops putting back the block the placeholder holds. The teardown is a player's: a power plug is
     * broken, and the controller tears the machine down from the plug's break hook.</p>
     *
     * <p>Not seen here: the replaced block's TILE. The reactor's only replaced cell is its motor, which
     * has none, so the clause's "and a copy of its tile" is not visited.</p>
     */
    @Pins("INV-LVP-08")
    @RedWitness(verdict = "a formation must hold the motor's cell with a placeholder",
            member = "TileMultiBlock#completeStructure(IBlockState)", at = "replaceStandardBlock(globalPos, blockState, tile);",
            replacedBy = "", fails = "a formation must hold the motor's cell with a placeholder", on = "2026-10-26")
    @RedWitness(verdict = "tearing the reactor down must put back the motor the placeholder held",
            member = "TileMultiBlock#destroyBlockAt", at = "world.setBlockState(destroyedPos, placeholder.getReplacedState());",
            replacedBy = "world.setBlockToAir(destroyedPos);",
            fails = "tearing the reactor down must put back the motor the placeholder held", on = "2026-10-26")
    @Test
    public void theBlockAFormationReplacesStandsAgainAfterTheTeardown() throws Exception {
        FixtureSite site = clearedSite(0, 2, "the reactor's volume");
        Reactor reactor = standReactorOn(site);
        int[] motorCell = reactor.motor();
        Reply motor = cellAt(reactor.dim, motorCell);
        requireArranged("a motor must stand in the reactor's motor cell: " + motor,
                motor.text("block").contains("motor"));
        Reply plug = cellAt(reactor.dim, reactor.powerPlugs[0]);
        form(reactor);

        Reply held = cellAt(reactor.dim, motorCell);
        assertEquals("a formation must hold the motor's cell with a placeholder: " + held,
                PLACEHOLDER, held.text("block"));

        tearDownByItsPlug(reactor, plug);

        Reply after = cellAt(reactor.dim, motorCell);
        assertTrue("tearing the reactor down must put back the motor the placeholder held — before: " + motor
                        + ", after: " + after,
                after.text("block").equals(motor.text("block")) && after.integer("meta") == motor.integer("meta"));
    }

    // ---- the recipe cycle: when inputs leave, when outputs arrive, at what speed -------------

    /**
     * Starts a batch of {@code recipe} on a formed reactor whose input hatches hold it: switches the
     * machine on, which is the path a GUI toggle takes into {@code onInventoryUpdated}.
     */
    private void switchOn(Reactor reactor) throws Exception {
        Reply enabled = arrange("stellurgytest machine set-enabled " + reactor.controller() + " true");
        requireArranged("the reactor must switch on: " + enabled, enabled.bool("enabled"));
    }

    /**
     * A recipe takes its inputs when it starts and delivers its outputs when it completes, and its
     * fluid output lands in the output-only hatches, which take nothing from outside.
     *
     * <p>Contract: fails if {@code TileMultiblockMachine#onInventoryUpdated} stops taking a recipe's
     * ingredients as it starts it, or delivers its outputs then; if {@code TileMultiblockMachine#processComplete}
     * stops delivering them at completion; if {@code TileMultiBlock#integrateTile} stops classing a fluid
     * hatch by {@code isOutputOnly}; if {@code TileFluidHatch#fillInternal} stops letting the machine fill
     * an output-only hatch; or if {@code TileFluidHatch#fill} stops refusing an outside fill of one. The
     * recipe is the reactor's recipe of fluids only, read off its recipe list; the expected amounts are
     * that recipe's. The outside fill enters through the hatch's Forge fluid capability, the call a pipe
     * makes. The machine's own fill of an output-only hatch is asked twice: as a dry run when it checks
     * for room before starting, and for real at completion — so a hatch refusing the machine's fill
     * stops the recipe from starting.</p>
     */
    @Pins({"INV-LVP-10", "INV-LVP-23"})
    @RedWitness(verdict = "starting the recipe must take its fluids out of the input hatches",
            member = "TileMultiblockMachine#onInventoryUpdated", at = "consumeItems(recipe);", replacedBy = "",
            fails = "starting the recipe must take its fluids out of the input hatches", on = "2026-10-26")
    @RedWitness(verdict = "starting the recipe must take its fluids out of the input hatches",
            member = "TileMultiBlock#integrateTile", at = "if(liquidHatch.isOutputOnly())",
            replacedBy = "if(Boolean.FALSE)",
            fails = "starting the recipe must take its fluids out of the input hatches", on = "2026-10-26")
    @RedWitness(verdict = "nothing of the output may reach the output hatches before the recipe completes",
            member = "TileMultiblockMachine#onInventoryUpdated", at = "outputFluidStacks = recipe.getFluidOutputs();",
            replacedBy = "outputFluidStacks = recipe.getFluidOutputs(); for (FluidStack early : outputFluidStacks)"
                    + " fluidOutPorts.get(0).fillInternal(early, true);",
            fails = "nothing of the output may reach the output hatches before the recipe completes",
            on = "2026-10-26")
    @RedWitness(verdict = "at completion the output must stand in the output-only hatches",
            member = "TileMultiblockMachine#processComplete", at = "dumpOutputToInventory();", replacedBy = "",
            fails = "at completion the output must stand in the output-only hatches", on = "2026-10-26")
    @RedWitness(verdict = "starting the recipe must take its fluids out of the input hatches",
            member = "TileFluidHatch#fillInternal(FluidStack,boolean)",
            at = "int fillAmt = fluidTank.fill(resource, doFill);",
            replacedBy = "int fillAmt = outputOnly ? 0 : fluidTank.fill(resource, doFill);",
            fails = "starting the recipe must take its fluids out of the input hatches", on = "2026-10-26")
    @RedWitness(verdict = "an output-only hatch must take nothing from an outside fill",
            member = "TileFluidHatch#fill(FluidStack,boolean)", at = "if(outputOnly)", replacedBy = "if(Boolean.FALSE)",
            fails = "an output-only hatch must take nothing from an outside fill", on = "2026-10-26")
    @RedWitness(member = "TileMultiPowerConsumer#onRunningPoweredTick", at = "currentTime++;", replacedBy = "",
            fails = "the recipe must complete", on = "2026-11-27")
    @Test
    public void aRecipeTakesItsInputsAtTheStartAndDeliversToTheOutputHatchesAtTheEnd() throws Exception {
        FixtureSite site = clearedSite(0, 2, "the reactor's volume");
        Reactor reactor = standReactorOn(site);
        Reply recipe = fluidOnlyRecipe(reactor);
        Reply output = Reply.of("the recipe's fluid output", recipe.objectArray("fluidOutputs")[0]);
        String outputFluid = output.text("fluid");
        int outputAmount = output.integer("amount");
        form(reactor);
        fillOneBatch(reactor, recipe);
        requireArranged("the output hatches must hold none of " + outputFluid + " before the recipe runs",
                heldIn(reactor.dim, reactor.fluidOutputs, outputFluid) == 0);
        Events events = events();
        long mark = events.markInstrumented();

        switchOn(reactor);

        MachineInfo started = machine(reactor);
        String[] ingredients = recipe.objectArray("fluidIngredients");
        int leftInInputs = 0;
        for (String ingredient : ingredients) {
            leftInInputs += heldIn(reactor.dim, reactor.fluidInputs, Reply.of(ingredient).text("fluid"));
        }
        assertTrue("starting the recipe must take its fluids out of the input hatches — running: "
                        + started.reply().bool("isRunning") + ", left in the inputs: " + leftInInputs,
                started.reply().bool("isRunning") && leftInInputs == 0);
        assertEquals("nothing of the output may reach the output hatches before the recipe completes",
                0, heldIn(reactor.dim, reactor.fluidOutputs, outputFluid));

        // The link's deadline is the machine's own answer for how long this recipe takes, plus two read
        // steps for the wait to notice the record.
        int recipeTicks = started.reply().integer("totalProgress");
        events.awaitRecordWithFields(mark, "machine_recipe_completed", "the recipe must complete",
                recipeTicks + 2 * READ_STEP_TICKS,
                "x", String.valueOf(reactor.cx), "y", String.valueOf(reactor.cy), "z", String.valueOf(reactor.cz));
        assertEquals("at completion the output must stand in the output-only hatches: " + outputAmount + " mB of "
                        + outputFluid,
                outputAmount, heldIn(reactor.dim, reactor.fluidOutputs, outputFluid));

        int[] outputHatch = reactor.fluidOutputs[0];
        int heldBefore = fluidIn(reactor.dim, outputHatch).amountOf(outputFluid);
        requireArranged("the control: an outside fill of " + outputFluid + " must reach an input hatch, or the"
                + " refusal below says nothing about the output hatch",
                fill(reactor.dim, reactor.fluidInputs[0], outputFluid, outputAmount) > 0);
        int taken = fill(reactor.dim, outputHatch, outputFluid, outputAmount);
        assertTrue("an output-only hatch must take nothing from an outside fill — it took " + taken + " mB, and"
                        + " holds " + fluidIn(reactor.dim, outputHatch) + " (held " + heldBefore + ")",
                taken == 0 && fluidIn(reactor.dim, outputHatch).amountOf(outputFluid) == heldBefore);
    }

    /**
     * A machine torn down in the middle of a recipe loses that batch, and once rebuilt it takes the
     * next.
     *
     * <p>Contract: fails if {@code TileMultiblockMachine#deconstructMultiBlock} stops discarding the
     * outputs of the recipe that was running. A machine still holding them refuses every new recipe
     * ({@code onInventoryUpdated} starts one only when nothing is pending), so the rebuilt machine would
     * sit on its next batch forever. The teardown is a player's: a power plug is broken while the
     * recipe runs, and put back.</p>
     */
    @Pins("INV-LVP-10")
    @RedWitness(member = "TileMultiblockMachine#deconstructMultiBlock", at = "outputFluidStacks = null;",
            replacedBy = "", fails = "a reactor torn down mid-recipe and rebuilt must start its next batch",
            on = "2026-10-26")
    @RedWitness(member = "TileMultiblockMachine#deconstructMultiBlock", at = "outputItemStacks = null;",
            replacedBy = "dumpOutputToInventory(); outputItemStacks = null;",
            fails = "an aborted fluid batch must never reach the output hatches", on = "2026-11-27")
    @Test
    public void aMachineTornDownMidRecipeLosesTheBatchAndTakesTheNext() throws Exception {
        FixtureSite site = clearedSite(0, 2, "the reactor's volume");
        Reactor reactor = standReactorOn(site);
        Reply recipe = fluidOnlyRecipe(reactor);
        Reply plug = cellAt(reactor.dim, reactor.powerPlugs[0]);
        form(reactor);
        fillOneBatch(reactor, recipe);
        switchOn(reactor);
        requireArranged("the first batch must be running when the reactor is torn down",
                machine(reactor).reply().bool("isRunning"));

        tearDownByItsPlug(reactor, plug);
        form(reactor);
        String abortedFluid = Reply.of(recipe.objectArray("fluidOutputs")[0]).text("fluid");
        assertEquals("an aborted fluid batch must never reach the output hatches",
                0, heldIn(reactor.dim, reactor.fluidOutputs, abortedFluid));
        fillOneBatch(reactor, recipe);
        switchOn(reactor);

        MachineInfo next = machine(reactor);
        String firstFluid = Reply.of(recipe.objectArray("fluidIngredients")[0]).text("fluid");
        int leftOfNextBatch = heldIn(reactor.dim, reactor.fluidInputs, firstFluid);
        assertTrue("a reactor torn down mid-recipe and rebuilt must start its next batch — running: "
                        + next.reply().bool("isRunning") + ", " + firstFluid + " left in the inputs: "
                        + leftOfNextBatch,
                next.reply().bool("isRunning") && leftOfNextBatch == 0);
    }

    /**
     * A machine runs at the speed of the motor it was formed with — not at the product of every motor
     * it was ever formed with.
     *
     * <p>Contract: fails if {@code TileMultiPowerConsumer#replaceStandardBlock} stops multiplying the
     * machine's time by the multiplier of a cell it replaces, or if
     * {@code TileMultiPowerConsumer#deconstructMultiBlock} stops resetting that product when the machine
     * is torn down. The recipe's time comes from the machine's recipe list; the expected recipe length is
     * that time times the motor's multiplier, as {@code onInventoryUpdated} floors it. The motors are
     * swapped between two formations of the SAME controller, torn down by a broken power plug.</p>
     *
     * <p>Not seen here: the clause's floor of one tick. It binds only a recipe shorter than four ticks
     * under the fastest motor, and the reactor has none.</p>
     */
    @Pins("INV-LVP-12")
    @RedWitness(verdict = "formed with a half-time motor, the recipe must take half its time",
            member = "TileMultiPowerConsumer#replaceStandardBlock",
            at = "timeMultiplier *= getTimeMultiplierForBlock(state, tile);", replacedBy = "",
            fails = "formed with a half-time motor, the recipe must take half its time", on = "2026-10-26")
    @RedWitness(verdict = "re-formed with a quarter-time motor, the recipe must take a quarter of its time",
            member = "TileMultiPowerConsumer#deconstructMultiBlock", at = "timeMultiplier = 1f;", replacedBy = "",
            fails = "re-formed with a quarter-time motor, the recipe must take a quarter of its time", on = "2026-10-26")
    @Test
    public void aMachineRunsAtTheSpeedOfTheMotorItWasLastFormedWith() throws Exception {
        FixtureSite site = clearedSite(0, 2, "the reactor's volume");
        Reactor reactor = standReactorOn(site);
        Reply recipe = fluidOnlyRecipe(reactor);
        int recipeTime = recipe.integer("time");
        int[] motorCell = reactor.motor();
        requireArranged("a motor must stand in the reactor's motor cell: " + cellAt(reactor.dim, motorCell),
                cellAt(reactor.dim, motorCell).text("block").contains("motor"));
        Reply plug = cellAt(reactor.dim, reactor.powerPlugs[0]);

        arrange("stellurgytest place " + at(reactor.dim, motorCell) + " " + HALF_TIME_MOTOR).requireOk();
        form(reactor);
        fillOneBatch(reactor, recipe);
        switchOn(reactor);
        int halfTime = Math.max((int) (HALF_TIME_MOTOR_MULTIPLIER * recipeTime), 1);
        assertEquals("formed with a half-time motor, the recipe must take half its time (" + recipeTime + " ticks)",
                halfTime, machine(reactor).reply().integer("totalProgress"));

        tearDownByItsPlug(reactor, plug);
        requireArranged("the teardown must have put the half-time motor back in its cell",
                HALF_TIME_MOTOR.equals(cellAt(reactor.dim, motorCell).text("block")));
        arrange("stellurgytest place " + at(reactor.dim, motorCell) + " " + QUARTER_TIME_MOTOR).requireOk();
        form(reactor);
        fillOneBatch(reactor, recipe);
        switchOn(reactor);
        int quarterTime = Math.max((int) (QUARTER_TIME_MOTOR_MULTIPLIER * recipeTime), 1);
        assertEquals("re-formed with a quarter-time motor, the recipe must take a quarter of its time ("
                        + recipeTime + " ticks) — the first motor's multiplier must not still be applied",
                quarterTime, machine(reactor).reply().integer("totalProgress"));
    }


    // -- Survival craftability and shapeless conversion of the hatch variants ---------------------

    /**
     * Every hatch variant is craftable and convertible: for each of the four metadata variants — 0
     * item input, 1 item output, 2 fluid input, 3 fluid output — one registered shaped recipe outputs
     * `libvulpes:hatch` at that metadata and one shapeless conversion recipe outputs it from its paired
     * variant, each producing one hatch, so no hatch variant is creative-only and a player who crafted
     * the wrong variant can convert it.
     *
     * <p>Contract: fails if a shaped sheet or a split {@code *_convert.json} sheet stops registering
     * (a folder the loader never scans, a respelled result or a broken key registers nothing) or gains
     * a duplicate of its kind. Registry census reads after a real boot, one pass, no waits.</p>
     */
    @Pins("INV-LVP-43")
    @RedWitness(member = "assets/stellurgy/recipes/libvulpes/inputhatch.json#result",
            at = "\"type\": \"minecraft:crafting_shaped\",",
            replacedBy = "\"type\": \"minecraft:crafting_shapeless\",",
            fails = "a hatch variant is not craftable from a registered shaped recipe",
            on = "2026-12-23")
    @Test
    public void hatchVariantsAreCraftableAndConvertBetweenMetas() throws Exception {
        for (int meta = 0; meta <= 3; meta++) {
            Reply census = read("stellurgytest registry recipes libvulpes:hatch " + meta);
            assertTrue("a hatch variant is not craftable from a registered shaped recipe — the meta "
                    + meta + " census probe errored: " + census, census.ok());
            assertEquals("a hatch variant is not craftable from a registered shaped recipe — meta "
                    + meta + " has " + census.integerOr("shapedRecipes", -1) + " shaped recipe(s),"
                    + " the one expected: " + census, 1, census.integerOr("shapedRecipes", -1));
            assertEquals("a hatch variant is not craftable from a registered shaped recipe — meta "
                    + meta + " outputs a batch of " + census.integerOr("outputCount", -1) + ", a"
                    + " single hatch expected: " + census, 1, census.integerOr("outputCount", -1));
            assertEquals("each hatch variant has its one shapeless conversion registered — meta "
                    + meta + " has " + census.integerOr("shapelessRecipes", -1) + " shapeless"
                    + " recipe(s), the one expected: " + census, 1, census.integerOr("shapelessRecipes", -1));
        }
        Reply lookup = read("stellurgytest registry lookup libvulpes:hatch");
        assertTrue("a hatch variant is not craftable from a registered shaped recipe — the lookup"
                + " probe errored: " + lookup, lookup.ok());
        assertTrue("a hatch variant is not craftable from a registered shaped recipe — no registered"
                + " recipe resolves to the hatch item: " + lookup, lookup.bool("craftable"));
    }

    /** The multiblock recipe machines the probe's recipe view enumerates, by short class name. */
    private static final String[] RECIPE_MACHINES = {
            "TileCuttingMachine", "TilePrecisionAssembler", "TileChemicalReactor", "TileCrystallizer",
            "TileElectrolyser", "TileElectricArcFurnace", "TileLathe", "TileRollingMachine",
            "TileCentrifuge", "TilePrecisionLaserEtcher"};

    /** The small plate press: a block machine, so the recipe view reaches it by class name. */
    private static final String PRESS_CLASS = "dev.stannismod.stellurgy.block.BlockSmallPlatePress";

    /**
     * The ores Stellurgy's own worldgen puts in the ground that a vanilla pickaxe can take, by
     * ore-dictionary name. Each of these materials registers the pickaxe at harvest level 1,
     * which every vanilla pickaxe from stone up meets. Worldgen's fifth ore, dilithium, registers
     * the pickaxe at harvest level 3 -- exactly the vanilla diamond pickaxe's own tier -- so
     * whether the ore is meant to sit behind a mod tool is a design question this audit does not
     * answer; it is modelled as a chain through Stellurgy's own jackhammer (also pickaxe level
     * 3), a road whose reachability holds whichever way that question is ruled.
     */
    private static final String[] PICKAXE_MINED_ORES = {
            "oreRutile", "oreAluminum", "oreCopper", "oreTin"};

    /**
     * What vanilla play hands a player before any Stellurgy machine runs: ores he mines with a
     * vanilla pickaxe, and items vanilla's own smelts and crafts produce. Vanilla obtainability is
     * vanilla's contract, not this audit's subject; the staples are seeds because the audit asks
     * what OUR recipes can build, never what vanilla already gives.
     */
    private static final String[] VANILLA_STAPLES = {
            "minecraft:iron_ore@0", "minecraft:gold_ore@0", "minecraft:diamond@0",
            "minecraft:redstone@0", "minecraft:dye@4", "minecraft:coal@1", "minecraft:sand@0",
            "minecraft:ender_eye@0", "minecraft:furnace@0", "minecraft:glass_pane@0"};

    /**
     * One recipe as the reachability graph holds it: the label of the machine or declared craft
     * that runs it, every item node it demands, every item node it yields, and whether the
     * evidence gate prices it. Counts are deliberately absent: the audit asks reachability, never
     * rates, and a recipe demanding three of a thing is as reachable as one demanding one.
     */
    private static final class RecipeRow {
        String label;
        boolean gated;
        final java.util.List<String> inputs = new java.util.ArrayList<>();
        final java.util.List<String> outputs = new java.util.ArrayList<>();
    }

    /**
     * Every ingredient the evidence gate prices is survival-reachable, and so are the two things
     * the gate's own play needs besides them: the memory crystal a reduced reading is carried on,
     * and the coal generator that feeds a jump bank in a world with no creative source. The
     * question is asked as a reachability search: the seeds are what a player mining with a
     * vanilla pickaxe holds -- Stellurgy's four worldgen ores whose registered pickaxe level a
     * diamond pickaxe meets, plus the vanilla staples -- the edges are every registered recipe of
     * every recipe machine the probe's recipe view enumerates plus the press, and a recipe's
     * outputs are reachable only once EVERY one of its item inputs is. The fifth worldgen ore,
     * dilithium, registers pickaxe level 3 -- the vanilla diamond pickaxe's own tier, met exactly
     * by diamond and by the mod's jackhammer alike -- so the audit does not seed it: it is
     * modelled as the chain through the mod's own road -- the jackhammer, itself a vanilla
     * craft of a motor, a titanium stick, an iron stick, an aluminum plate and a diamond, digs
     * the ore; a furnace smelt yields the dust; the crystallizer's registered row grows the gem
     * the gated recipes demand. The verdict names any target the search cannot reach, so a survival gap is
     * stated as a fact instead of papered over with a seed.
     *
     * <p>Instrument boundaries, named because the audit's honesty lives here. The vanilla furnace
     * and the ingredients of vanilla crafting answer no probe -- FurnaceRecipes is not the
     * crafting registry, and the recipes census counts outputs only -- so those edges are
     * DECLARED: the ore-to-ingot smelts of our own materials stand on the mod's auto-registration
     * of them, the iron and gold ore smelts on vanilla's permanent behaviour, and every declared
     * craft that outputs an item carries a live census premise that a registered recipe outputs
     * exactly that. The dig a seed would rest on answers no probe either: the harness's dig
     * verbs drive Forge's fake player, and Forge's break path sends that player a packet for any
     * block with no tile entity -- a player with no connection, which the plain break verb
     * refuses in words and the harvest verb still dies of -- so each seed stands on the live
     * dictionary member plus the registered ore item, with the harvest levels (the material
     * registrations in LibVulpes.java: pickaxe level 1 for all four seed ores) and vanilla's
     * drop rule (BlockOre overrides no drop method, so a diggable ore drops its own item at the
     * variant's metadata) read from the registration source; the jackhammer's dig rests on the
     * tool's own registration (Stellurgy.java sets the jackhammer's pickaxe class to harvest
     * level 3, meeting dilithium's level 3) and the dilithium smelt on the mod's registered
     * ore-to-dust furnace recipe, the same grounding every other declared smelt carries. The
     * recipe view resolves an ore-dictionary ingredient to its FIRST member, so
     * the graph tracks that resolution and a member the view does not show surfaces as
     * unreachable, to be investigated, never silently granted. A machine row the view shows as
     * demanding no items at all is skipped and announced: it is either a fluid-only recipe or one
     * whose ore-dictionary ingredient has no member, and granting its outputs for free is the one
     * mistake this audit refuses to make. Water is free (a bucket); machine energy is
     * survival-sourced, and the coal generator this audit covers is the bootstrap.</p>
     *
     * <p>Contract: fails if any ingredient of any recipe the evidence gate prices, the memory
     * crystal, or the coal generator loses its last path from survival mining through registered
     * recipes alone.</p>
     *
     * <p>Pins MECH-HLP-05 because the machine half of the graph this audit walks IS the
     * RecipesMachine surface that clause's registration fills -- the data-loaded rows for its
     * eleven machine types and the auto-generated smelt, plate, sheet, stick, boule, gem and press
     * rows alike -- so the audit goes red the moment any row a target chain needs is lost or
     * misrouted. The declared vanilla edges stand outside that clause and carry their own grounding
     * in the paragraph above.</p>
     */
    @Pins("MECH-HLP-05")
    @Test
    public void gatedFamilyRecipesAreSurvivalCraftable() throws Exception {
        // The machine graph: every registered recipe row of every recipe machine, as the probe's
        // recipe view states it. Rows the view cannot show the demands of, and rows demanding
        // fluids other than water, are skipped and announced -- see the javadoc for why.
        java.util.List<RecipeRow> rows = new java.util.ArrayList<>();
        java.util.List<String> recipeLess = new java.util.ArrayList<>();
        java.util.List<String> skipped = new java.util.ArrayList<>();
        for (String machine : RECIPE_MACHINES) {
            collectRecipeRows(machine, "machine recipe-info " + machine, rows, recipeLess, skipped);
        }
        collectRecipeRows("press", "machine recipe-info-block " + PRESS_CLASS, rows, recipeLess, skipped);
        requireArranged("the precision assembler's recipe list must be enumerable",
                !recipeLess.contains("machine recipe-info TilePrecisionAssembler"));

        // The seeds: the vanilla staples, plus each of Stellurgy's own worldgen ores a vanilla
        // pickaxe can take. The node is the dictionary's own first member -- the same stack
        // worldgen places -- and the ore block overrides no drop method, so vanilla's rule drops
        // the block's own item at the variant's metadata: what a pickaxe that meets the level
        // digs out IS this node. The dig itself answers no probe here (the javadoc's instrument
        // boundary names why); what stays live is the member -- the dictionary holds this block
        // under the name -- and the item -- the registry holds the ore's item, the thing the
        // drop rule yields.
        java.util.Set<String> reachable =
                new java.util.LinkedHashSet<>(java.util.Arrays.asList(VANILLA_STAPLES));
        java.util.HashMap<String, String> oreNodes = new java.util.HashMap<>();
        java.util.List<String> minedNodes = new java.util.ArrayList<>();
        for (String ore : PICKAXE_MINED_ORES) {
            Reply resolved = read("stellurgytest machine first-ore-block " + ore);
            requireArranged("the " + ore + " ore block must resolve to a placeable block: "
                    + resolved.raw(), resolved.ok() && resolved.has("block"));
            String blockId = resolved.text("block");
            int meta = resolved.integer("meta");
            Reply looked = read("stellurgytest registry lookup " + blockId);
            requireArranged("the " + ore + " ore's own item must be registered, the thing"
                    + " vanilla's drop rule yields for these blocks: " + looked.raw(),
                    !looked.has("error") && looked.bool("itemRegistered"));
            oreNodes.put(ore, blockId + "@" + meta);
            minedNodes.add(blockId + "@" + meta);
        }
        reachable.addAll(minedNodes);

        // The declared edges' endpoints are discovered, never guessed: each is a node the live
        // graph already holds, found through the rows whose recipe files or registration code fix
        // what they are.
        RecipeRow sandToSilicon = rowWithInput(rows, "TileElectricArcFurnace", "minecraft:sand@0",
                "the arc furnace must hold the sand-to-silicon recipe");
        RecipeRow steelRow = rowWithInput(rows, "TileElectricArcFurnace", "minecraft:coal@1",
                "the arc furnace must hold the charcoal-and-iron steel recipe");
        RecipeRow controlRow = rowWithOutput(rows, "TilePrecisionAssembler", "stellurgy:ic@3",
                "the assembler must hold the control circuit board recipe");
        RecipeRow circuitPlateRow = rowWithOutput(rows, "TilePrecisionAssembler",
                "stellurgy:itemcircuitplate@0",
                "the assembler must hold the basic circuit plate recipe");
        RecipeRow crystalRow = rowWithOutput(rows, "TilePrecisionAssembler",
                "stellurgy:memorycrystal@0", "the assembler must hold the memory crystal recipe");
        RecipeRow bouleRow = null;
        for (RecipeRow row : rows) {
            if ("TileCrystallizer".equals(row.label) && row.inputs.size() == 2) {
                bouleRow = row;
                break;
            }
        }
        requireArranged("the crystallizer must hold the silicon boule recipe, the one recipe it"
                + " registers with two item ingredients", bouleRow != null);
        String ingotSilicon = sandToSilicon.outputs.get(0);
        String ingotIron = steelRow.inputs.get(
                steelRow.inputs.indexOf("minecraft:coal@1") == 0 ? 1 : 0);
        String ingotGold = circuitPlateRow.inputs.get(0);
        requireArranged("the iron and gold ingots the machines resolved must be the vanilla items"
                + " themselves, or the vanilla furnace could never produce them: " + ingotIron
                + " / " + ingotGold,
                "minecraft:iron_ingot@0".equals(ingotIron) && "minecraft:gold_ingot@0".equals(ingotGold));
        String dustRedstone = controlRow.inputs.get(0);
        String plateCopper = controlRow.inputs.get(1);
        String ingotCopper = rowWithOutput(rows, "TileRollingMachine", plateCopper,
                "the rolling machine must hold the copper plate recipe").inputs.get(0);
        String ingotAluminum = memberNode(smelterInputs(rows), "ingotAluminum",
                "the aluminum ingot must be an ingredient some smelter resolves");
        String plateTin = memberNode(rolledOutputs(rows), "plateTin",
                "the tin plate must be a rolling output");
        String ingotTin = rowWithOutput(rows, "TileRollingMachine", plateTin,
                "the rolling machine must hold the tin plate recipe").inputs.get(0);
        String nuggetSilicon = bouleRow.inputs.get(1);
        String stickIron = rowWithInput(rows, "TileLathe", ingotIron,
                "the lathe must hold the iron stick recipe").outputs.get(0);

        // The jackhammer chain's own nodes, discovered live the same way as every other: the
        // steel plate and stick the motor demands, the aluminum plate and titanium stick the
        // jackhammer itself demands, the titanium ingot the rutile smelt yields, and both ends
        // of the dilithium detour.
        String ingotSteel = steelRow.outputs.get(0);
        String plateSteel = memberNode(rolledOutputs(rows), "plateSteel",
                "the steel plate must be a rolling output");
        String stickSteel = rowWithInput(rows, "TileLathe", ingotSteel,
                "the lathe must hold the steel stick recipe").outputs.get(0);
        String plateAluminum = memberNode(rolledOutputs(rows), "plateAluminum",
                "the aluminum plate must be a rolling output");
        Reply titaniumIngot = read("stellurgytest weight stock Titanium INGOT");
        requireArranged("the titanium ingot must be a registered product: " + titaniumIngot.raw(),
                !titaniumIngot.has("error") && titaniumIngot.has("id"));
        String ingotTitanium = titaniumIngot.text("id") + "@" + titaniumIngot.integer("meta");
        RecipeRow rutileRow = rowWithOutput(rows, "TileElectricArcFurnace", ingotTitanium,
                "the arc furnace must hold the rutile-to-titanium recipe");
        requireArranged("the rutile the worldgen puts in the ground must be what the titanium"
                + " smelt demands", rutileRow.inputs.contains(oreNodes.get("oreRutile")));
        Reply titaniumStick = read("stellurgytest weight stock Titanium STICK");
        requireArranged("the titanium stick must be a registered product: " + titaniumStick.raw(),
                !titaniumStick.has("error") && titaniumStick.has("id"));
        String stickTitanium = titaniumStick.text("id") + "@" + titaniumStick.integer("meta");
        RecipeRow titaniumStickRow = rowWithOutput(rows, "TileLathe", stickTitanium,
                "the lathe must hold the titanium stick recipe");
        requireArranged("the titanium stick must be cut from the titanium ingot the rutile smelt"
                + " yields", titaniumStickRow.inputs.contains(ingotTitanium));
        Reply dilithiumOre = read("stellurgytest machine first-ore-block oreDilithium");
        requireArranged("the dilithium ore block must resolve to a placeable block: "
                + dilithiumOre.raw(), dilithiumOre.ok() && dilithiumOre.has("block"));
        String dilithiumOreNode = dilithiumOre.text("block") + "@" + dilithiumOre.integer("meta");
        Reply dilithiumDust = read("stellurgytest weight stock Dilithium DUST");
        requireArranged("the dilithium dust must be a registered product: " + dilithiumDust.raw(),
                !dilithiumDust.has("error") && dilithiumDust.has("id"));
        String dilithiumDustNode = dilithiumDust.text("id") + "@" + dilithiumDust.integer("meta");

        // What the gate prices: every ingredient of every gated recipe, live from the same relay
        // the craft path obeys.
        java.util.LinkedHashSet<String> gatedIngredients = new java.util.LinkedHashSet<>();
        for (RecipeRow row : rows) {
            if (row.gated) {
                gatedIngredients.addAll(row.inputs);
            }
        }
        requireArranged("the evidence gate must price at least one assembler recipe",
                !gatedIngredients.isEmpty());
        String coilCopper = memberNode(gatedIngredients, "coilCopper",
                "the copper coil must be an ingredient the gate prices");
        RecipeRow gemRow = rowWithInput(rows, "TileCrystallizer", dilithiumDustNode,
                "the crystallizer must hold the dilithium dust-to-gem recipe");
        requireArranged("the gem the crystallizer grows from dilithium dust must be among what"
                + " the gate prices", gatedIngredients.contains(gemRow.outputs.get(0)));

        // The declared vanilla edges. Each craft carries a live census premise; the furnace smelts
        // carry none because the vanilla furnace answers no probe -- the javadoc names this.
        java.util.List<RecipeRow> declared = new java.util.ArrayList<>();
        declared.add(declaredEdge("declared furnace smelt",
                java.util.Arrays.asList(oreNodes.get("oreAluminum")), ingotAluminum));
        declared.add(declaredEdge("declared furnace smelt",
                java.util.Arrays.asList(oreNodes.get("oreCopper")), ingotCopper));
        declared.add(declaredEdge("declared furnace smelt",
                java.util.Arrays.asList(oreNodes.get("oreTin")), ingotTin));
        declared.add(declaredEdge("declared furnace smelt",
                java.util.Arrays.asList("minecraft:iron_ore@0"), ingotIron));
        declared.add(declaredEdge("declared furnace smelt",
                java.util.Arrays.asList("minecraft:gold_ore@0"), ingotGold));
        requireCraftCount(coilCopper, "the copper coil's vanilla craft");
        declared.add(declaredEdge("declared vanilla craft",
                java.util.Arrays.asList(ingotCopper), coilCopper));
        requireCraftCount(nuggetSilicon, "the silicon nugget's vanilla unpack");
        declared.add(declaredEdge("declared vanilla craft",
                java.util.Arrays.asList(ingotSilicon), nuggetSilicon));
        requireCraftCount("libvulpes:battery@0", "the battery's vanilla craft");
        declared.add(declaredEdge("declared vanilla craft",
                java.util.Arrays.asList(stickIron, plateTin, dustRedstone), "libvulpes:battery@0"));
        requireCraftCount("libvulpes:coalGenerator@0", "the coal generator's vanilla craft");
        declared.add(declaredEdge("declared vanilla craft",
                java.util.Arrays.asList("libvulpes:battery@0", "minecraft:furnace@0"),
                "libvulpes:coalGenerator@0"));
        requireCraftCount("stellurgy:lens@0", "the lens's vanilla craft");
        declared.add(declaredEdge("declared vanilla craft",
                java.util.Arrays.asList("minecraft:glass_pane@0"), "stellurgy:lens@0"));
        requireCraftCount("minecraft:redstone_block@0", "the redstone block's vanilla craft");
        declared.add(declaredEdge("declared vanilla craft",
                java.util.Arrays.asList(dustRedstone), "minecraft:redstone_block@0"));

        // The jackhammer chain: the mod's own road to the worldgen ore whose pickaxe tier (3)
        // sits at the vanilla diamond pickaxe's exact level. The
        // motor and the jackhammer are vanilla crafts -- their recipe files fix the demands: the
        // motor a copper coil, a steel plate and a steel stick; the jackhammer a diamond, a
        // titanium stick, an iron stick, an aluminum plate and the motor. The dig is the
        // jackhammer's own registration, which sets the pickaxe class to harvest level 3 and so
        // meets dilithium's level 3; the smelt is the mod's own registration of the dilithium
        // ore-to-dust furnace recipe. Both crafts carry census premises; the dig and the smelt
        // rest on their registrations the way every other declared smelt does.
        requireCraftCount("libvulpes:motor@0", "the basic motor's vanilla craft");
        declared.add(declaredEdge("declared vanilla craft",
                java.util.Arrays.asList(coilCopper, plateSteel, stickSteel), "libvulpes:motor@0"));
        requireCraftCount("stellurgy:jackhammer@0", "the jackhammer's vanilla craft");
        declared.add(declaredEdge("declared vanilla craft",
                java.util.Arrays.asList("minecraft:diamond@0", stickTitanium, stickIron,
                        plateAluminum, "libvulpes:motor@0"), "stellurgy:jackhammer@0"));
        declared.add(declaredEdge("declared jackhammer dig",
                java.util.Arrays.asList("stellurgy:jackhammer@0"), dilithiumOreNode));
        declared.add(declaredEdge("declared furnace smelt",
                java.util.Arrays.asList(dilithiumOreNode), dilithiumDustNode));

        // The search itself: a recipe's outputs are reachable once every one of its inputs is.
        java.util.List<RecipeRow> edges = new java.util.ArrayList<>(rows);
        edges.addAll(declared);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (RecipeRow edge : edges) {
                if (!reachable.containsAll(edge.inputs)) {
                    continue;
                }
                for (String output : edge.outputs) {
                    grew |= reachable.add(output);
                }
            }
        }

        java.util.List<String> targets = new java.util.ArrayList<>(gatedIngredients);
        targets.add(crystalRow.outputs.get(0));
        targets.add("libvulpes:coalGenerator@0");
        java.util.List<String> unreachable = new java.util.ArrayList<>();
        for (String target : targets) {
            if (!reachable.contains(target)) {
                unreachable.add(target);
            }
        }
        assertTrue("every ingredient the evidence gate prices, the memory crystal and the coal"
                        + " generator must be reachable from survival mining through registered"
                        + " recipes alone -- unreachable: " + unreachable + "; seeds: "
                        + VANILLA_STAPLES.length + " vanilla staples and the mined ores "
                        + minedNodes + "; " + rows.size() + " machine recipe rows and "
                        + declared.size() + " declared vanilla edges; skipped rows (announced): "
                        + skipped + "; machines with no recipes: " + recipeLess,
                unreachable.isEmpty());
    }

    /**
     * Every recipe row of one machine, read through the probe's recipe view. A machine whose list
     * the view answers with "no recipes registered" is recorded, not failed: a recipe-less machine
     * contributes no edges and the verdict says so. Rows demanding fluids other than water, and
     * rows the view shows demanding no items at all, are skipped and recorded -- the audit refuses
     * to grant outputs for free on a row it cannot see the demands of.
     */
    private void collectRecipeRows(String label, String commandBase, java.util.List<RecipeRow> rows,
                                   java.util.List<String> recipeLess, java.util.List<String> skipped)
            throws Exception {
        Reply first = read("stellurgytest " + commandBase + " 0");
        if (first.has("error")) {
            if ("no recipes registered".equals(first.textOr("error", null))) {
                recipeLess.add(commandBase);
                return;
            }
            requireArranged("the recipe list behind " + commandBase + " must be readable: "
                    + first.raw(), false);
        }
        int total = first.integer("totalRecipes");
        for (int i = 0; i < total; i++) {
            Reply row = i == 0 ? first : read("stellurgytest " + commandBase + " " + i);
            requireArranged("recipe row " + i + " behind " + commandBase + " must be readable: "
                    + row.raw(), !row.has("error"));
            boolean waterOnly = true;
            if (row.has("fluidIngredients")) {
                for (String fluid : row.objectArray("fluidIngredients")) {
                    if (!"water".equals(Reply.of(fluid).textOr("fluid", null))) {
                        waterOnly = false;
                    }
                }
            }
            if (!waterOnly) {
                skipped.add(commandBase + "#" + i + " (non-water fluid)");
                continue;
            }
            RecipeRow one = new RecipeRow();
            one.label = label;
            one.gated = Boolean.parseBoolean(row.textOr("gated", "false"));
            for (String ingredient : row.objectArray("ingredients")) {
                Reply in = Reply.of(ingredient);
                one.inputs.add(in.text("item") + "@" + in.integerOr("meta", 0));
            }
            for (String output : row.objectArray("outputs")) {
                Reply out = Reply.of(output);
                one.outputs.add(out.text("item") + "@" + out.integerOr("meta", 0));
            }
            if (one.inputs.isEmpty()) {
                skipped.add(commandBase + "#" + i + " (no item ingredients)");
                continue;
            }
            rows.add(one);
        }
    }

    /** The first row of {@code machine} that demands {@code node}; the failure names the demand. */
    private static RecipeRow rowWithInput(java.util.List<RecipeRow> rows, String machine, String node,
                                          String what) {
        for (RecipeRow row : rows) {
            if (machine.equals(row.label) && row.inputs.contains(node)) {
                return row;
            }
        }
        requireArranged(what + " -- no registered row demands " + node, false);
        return null;
    }

    /** The first row of {@code machine} that yields {@code node}; the failure names the yield. */
    private static RecipeRow rowWithOutput(java.util.List<RecipeRow> rows, String machine, String node,
                                           String what) {
        for (RecipeRow row : rows) {
            if (machine.equals(row.label) && row.outputs.contains(node)) {
                return row;
            }
        }
        requireArranged(what + " -- no registered row yields " + node, false);
        return null;
    }

    /** Every item node the arc furnace and the rolling machine demand, where a named ingot is
     *  discovered. */
    private static java.util.LinkedHashSet<String> smelterInputs(java.util.List<RecipeRow> rows) {
        java.util.LinkedHashSet<String> inputs = new java.util.LinkedHashSet<>();
        for (RecipeRow row : rows) {
            if ("TileElectricArcFurnace".equals(row.label) || "TileRollingMachine".equals(row.label)) {
                inputs.addAll(row.inputs);
            }
        }
        return inputs;
    }

    /** Every item node the rolling machine yields, where a named plate is discovered. */
    private static java.util.LinkedHashSet<String> rolledOutputs(java.util.List<RecipeRow> rows) {
        java.util.LinkedHashSet<String> outputs = new java.util.LinkedHashSet<>();
        for (RecipeRow row : rows) {
            if ("TileRollingMachine".equals(row.label)) {
                outputs.addAll(row.outputs);
            }
        }
        return outputs;
    }

    /**
     * The node, among {@code candidates}, that the ore dictionary holds under {@code oreName}.
     * Membership is asked of the live dictionary, so the endpoint is discovered, never guessed;
     * the first member the recipe view resolved is among the candidates by construction.
     */
    private String memberNode(java.util.Collection<String> candidates, String oreName, String what)
            throws Exception {
        for (String node : candidates) {
            String item = node.substring(0, node.lastIndexOf('@'));
            String meta = node.substring(node.lastIndexOf('@') + 1);
            Reply member = read("stellurgytest registry ore " + oreName + " " + item + " " + meta);
            if (member.ok() && member.bool("member")) {
                return node;
            }
        }
        requireArranged(what, false);
        return null;
    }

    /**
     * A declared vanilla craft's one live premise: the crafting registry really holds a recipe
     * outputting this exact item and metadata, counted by the census probe. The ingredients of a
     * vanilla craft answer no probe, which is why the edge itself is declared and grounded in the
     * registration code or the recipe file; the OUTPUT is checked because it can be.
     */
    private void requireCraftCount(String node, String what) throws Exception {
        String item = node.substring(0, node.lastIndexOf('@'));
        String meta = node.substring(node.lastIndexOf('@') + 1);
        Reply census = read("stellurgytest registry recipes " + item + " " + meta);
        requireArranged(what + " must be registered -- the census found nothing outputting " + node
                + ": " + census.raw(), census.ok() && census.integer("recipes") >= 1);
    }

    /**
     * A declared vanilla edge: one craft the probes cannot enumerate, its demands and its yield
     * stated together, so a multi-ingredient craft is reachable only when ALL its demands are.
     */
    private static RecipeRow declaredEdge(String label, java.util.List<String> inputs, String output) {
        RecipeRow edge = new RecipeRow();
        edge.label = label;
        edge.inputs.addAll(inputs);
        edge.outputs.add(output);
        return edge;
    }

    // ---- batch NBT / wire codec and live recipe readout -----------------------------------------

    /** Positions, declared recipe values and hatch coordinates of one formed mill. */
    private static final class MillStation {
        int dim, cx, cy, cz;
        int[] inputPos, outputPos, powerPos, liquidPos;
        Reply recipe;
        String inItem, outItem;
        int inMeta, inCount, outCount, waterMb, waterFilled, cycle;
    }

    private static String coordsOf(int[] pos) {
        return pos[0] + " " + pos[1] + " " + pos[2];
    }

    private Reply sawmillLogRecipe() throws Exception {
        Reply first = read("stellurgytest machine recipe-info TileCuttingMachine 0");
        requireArranged("sawmill recipe list readable without error: " + first, !first.has("error"));
        int total = first.integer("totalRecipes");
        Reply chosen = null;
        for (int i = 0; i < total; i++) {
            Reply cand = read("stellurgytest machine recipe-info TileCuttingMachine " + i);
            requireArranged("sawmill recipe index " + i + " read without error", !cand.has("error"));
            String[] ings = cand.objectArray("ingredients");
            String[] fluids = cand.objectArray("fluidIngredients");
            String[] outs = cand.objectArray("outputs");
            if (chosen == null && ings.length == 1 && fluids.length == 0 && outs.length == 1) {
                Reply in0 = Reply.of(ings[0]);
                Reply out0 = Reply.of(outs[0]);
                if ("minecraft:log".equals(in0.text("item")) && in0.integer("meta") == 0
                        && "minecraft:planks".equals(out0.text("item"))) {
                    chosen = cand;
                }
            }
        }
        requireArranged("sawmill LOG meta 0 -> PLANKS fluidless recipe must be registered", chosen != null);
        return chosen;
    }

    private Reply rollingWaterRecipe() throws Exception {
        Reply first = read("stellurgytest machine recipe-info TileRollingMachine 0");
        requireArranged("rolling recipe list readable without error: " + first, !first.has("error"));
        int total = first.integer("totalRecipes");
        Reply chosen = null;
        for (int i = 0; i < total; i++) {
            Reply cand = read("stellurgytest machine recipe-info TileRollingMachine " + i);
            requireArranged("rolling recipe index " + i + " read without error", !cand.has("error"));
            String[] fluids = cand.objectArray("fluidIngredients");
            String[] ings = cand.objectArray("ingredients");
            String[] outs = cand.objectArray("outputs");
            if (chosen == null && fluids.length == 1 && ings.length == 1 && outs.length == 1) {
                Reply f0 = Reply.of(fluids[0]);
                Reply in0 = Reply.of(ings[0]);
                Reply out0 = Reply.of(outs[0]);
                int meta = in0.integer("meta");
                if ("water".equals(f0.text("fluid")) && f0.integer("amount") == 100
                        && cand.integer("power") == 20 && cand.integer("time") == 300
                        && meta >= 0 && meta < 32767
                        && in0.integer("count") >= 1 && out0.integer("count") >= 1
                        && !in0.text("item").isEmpty() && !in0.text("item").equals(out0.text("item"))) {
                    chosen = cand;
                }
            }
        }
        requireArranged("rolling 20FE/t 300t water-100 single-in/out recipe must be registered",
                chosen != null);
        return chosen;
    }

    /** Builds, forms, fills one batch into, powers and switches on one mill through probe verbs. */
    private MillStation arrangeRunningMill(FixtureSite site, boolean rolling, String label) throws Exception {
        site.requireClear(c -> arrange(c).raw(), 8, 12, label + " working volume");
        int dim = site.dim, x = site.x, y = site.y + 4, z = site.z;
        Reply fixture = arrange("stellurgytest fixture machine "
                + (rolling ? "rolling-machine-passive" : "cutting") + " " + dim + " " + x + " " + y + " " + z)
                .requireOk(label + " fixture placement");
        if (rolling) {
            requireArranged(label + " rolling fixture must resolve every cell: " + fixture,
                    fixture.integer("unresolved") == 0);
        }
        int[] cpos = fixture.requireBlockPos("controllerPos");
        MillStation mill = new MillStation();
        mill.dim = dim;
        mill.cx = cpos[0];
        mill.cy = cpos[1];
        mill.cz = cpos[2];
        mill.inputPos = fixture.requireBlockPos("inputPos");
        mill.outputPos = fixture.requireBlockPos("outputPos");
        mill.powerPos = fixture.requireBlockPos("powerPos");
        if (rolling) {
            requireArranged(label + " rolling fixture reports a liquid input hatch", fixture.has("liquidInputPos"));
            mill.liquidPos = fixture.requireBlockPos("liquidInputPos");
        }

        Reply formed = act("stellurgytest machine try-complete " + dim + " " + coordsOf(cpos))
                .requireOk(label + " formation");
        requireArranged(label + " structure must be complete after try-complete: " + formed, formed.bool("isComplete"));

        mill.recipe = rolling ? rollingWaterRecipe() : sawmillLogRecipe();
        String[] ings = mill.recipe.objectArray("ingredients");
        String[] outs = mill.recipe.objectArray("outputs");
        Reply in0 = Reply.of(ings[0]);
        Reply out0 = Reply.of(outs[0]);
        mill.inItem = in0.text("item");
        mill.inMeta = in0.integer("meta");
        mill.inCount = in0.integer("count");
        mill.outItem = out0.text("item");
        mill.outCount = out0.integer("count");
        mill.cycle = mill.recipe.integer("time");
        if (rolling) {
            mill.waterMb = Reply.of(mill.recipe.objectArray("fluidIngredients")[0]).integer("amount");
        }

        int neededFe = Math.max(1, mill.recipe.integer("power")) * Math.max(1, mill.cycle);
        int perPort = Math.max(100000, neededFe * 4);
        int totalStored = 0;
        if (rolling && fixture.has("powerPositions")) {
            int[][] ports = fixture.blockPosArray("powerPositions");
            for (int p = 0; p < ports.length; p++) {
                Reply inj = arrange("stellurgytest energy inject " + dim + " " + coordsOf(ports[p]) + " " + perPort)
                        .requireOk(label + " power inject");
                totalStored += inj.integer("stored");
            }
        } else {
            Reply inj = arrange("stellurgytest energy inject " + dim + " " + coordsOf(mill.powerPos) + " " + perPort)
                    .requireOk(label + " power inject");
            totalStored = inj.integer("stored");
        }
        requireArranged(label + " injected energy must cover one batch (" + totalStored + " of " + neededFe + ")",
                totalStored >= neededFe);

        if (rolling) {
            int injectedWater = 1000;
            Reply fillFluid = arrange("stellurgytest fluid inject " + dim + " " + coordsOf(mill.liquidPos)
                    + " water " + injectedWater).requireOk(label + " water inject");
            requireArranged(label + " fluid hatch must accept 1000 mB water: " + fillFluid,
                    fillFluid.integer("filled") == injectedWater);
            FluidStored hatchWater = FluidStored.of(read("stellurgytest fluid stored " + dim + " "
                    + coordsOf(mill.liquidPos)).raw());
            requireArranged(label + " hatch must hold the 1000 mB water before start",
                    hatchWater.amountOf("water") == injectedWater);
            mill.waterFilled = injectedWater;
        }

        arrange("stellurgytest hatch fill " + dim + " " + coordsOf(mill.inputPos) + " 0 "
                + mill.inItem + " " + mill.inCount + " " + mill.inMeta).requireOk(label + " item fill");
        Reply enabled = arrange("stellurgytest machine set-enabled " + dim + " " + mill.cx + " " + mill.cy + " "
                + mill.cz + " true").requireOk(label + " switch on");
        requireArranged(label + " machine enabled flag must be true after set-enabled: " + enabled,
                enabled.bool("enabled"));
        return mill;
    }

    private Reply recipeReadout(int dim, int x, int y, int z) throws Exception {
        return read("stellurgytest machine recipe-readout " + dim + " " + x + " " + y + " " + z)
                .requireOk("machine recipe-readout");
    }

    private int hatchItemCount(int dim, int[] pos, String itemId) throws Exception {
        Reply hatch = read("stellurgytest hatch read " + dim + " " + coordsOf(pos));
        requireArranged("hatch read returned slots without error: " + hatch, !hatch.has("error"));
        int total = 0;
        for (String slotJson : hatch.objectArray("slots")) {
            Reply slot = Reply.of(slotJson);
            if (itemId.equals(slot.text("item"))) {
                total += slot.integer("count");
            }
        }
        return total;
    }

    @Pins("INV-LVP-41")
    @RedWitness(verdict = "readFromNBT clears held output list", member = "TileMultiblockMachine#readFromNBT",
            at = "outputItemStacks = null;", replacedBy = "",
            fails = "NBT-CLEAR output list null after batchless read", on = "2026-12-23")
    @RedWitness(verdict = "writeToNBT writes inputFluids", member = "TileMultiblockMachine#writeToNBT",
            at = "nbt.setTag(\"inputFluids\", list);", replacedBy = "",
            fails = "NBT-ROUNDTRIP inputFluids key written on live batch", on = "2026-12-23")
    @Test
    public void aBatchlessLoadClearsHeldListsAndBatchNbtRoundTrips() throws Exception {
        MillStation mill = arrangeRunningMill(site(), true, "batch NBT round-trip rolling");
        Reply codec = read("stellurgytest machine batch-nbt-codec " + mill.dim + " " + mill.cx + " " + mill.cy
                + " " + mill.cz).requireOk("batch-nbt-codec reply");

        assertTrue("NBT-ROUNDTRIP running batch writes inputItems", codec.bool("roundtripInputItemsKeyBefore"));
        assertTrue("NBT-ROUNDTRIP inputFluids key written on live batch", codec.bool("roundtripInputFluidsKeyBefore"));
        int keysBefore = (codec.bool("roundtripInputItemsKeyBefore") ? 1 : 0)
                | (codec.bool("roundtripOutputItemsKeyBefore") ? 2 : 0)
                | (codec.bool("roundtripInputFluidsKeyBefore") ? 4 : 0)
                | (codec.bool("roundtripOutputFluidsKeyBefore") ? 8 : 0);
        int keysAfter = (codec.bool("roundtripInputItemsKeyAfter") ? 1 : 0)
                | (codec.bool("roundtripOutputItemsKeyAfter") ? 2 : 0)
                | (codec.bool("roundtripInputFluidsKeyAfter") ? 4 : 0)
                | (codec.bool("roundtripOutputFluidsKeyAfter") ? 8 : 0);
        assertEquals("NBT-ROUNDTRIP all four batch list key flags preserved", keysBefore, keysAfter);
        assertTrue("NBT-ROUNDTRIP item input stack preserved", codec.bool("roundtripItemInputSame"));
        assertTrue("NBT-ROUNDTRIP item output stack preserved", codec.bool("roundtripItemOutputSame"));
        assertTrue("NBT-ROUNDTRIP fluid inputs list preserved", codec.bool("roundtripFluidInputsSame"));
        assertEquals("NBT-ROUNDTRIP fluid input count matches recipe", mill.recipe.objectArray("fluidIngredients").length,
                codec.integer("roundtripFluidCountAfter"));
        assertTrue("NBT-ROUNDTRIP active flag preserved", codec.bool("roundtripActiveSame"));
        assertTrue("NBT-ROUNDTRIP timeTicks preserved", codec.bool("roundtripTimeTicksSame"));

        requireArranged("premise: peer held batch lists before the batchless load",
                codec.bool("beforeClearHadInputs") && codec.bool("beforeClearHadInputFluids"));
        assertFalse("NBT-CLEAR idle tag carries no batch list keys", codec.bool("idleTagHasBatchKeys"));
        assertTrue("NBT-CLEAR input list null after batchless read", codec.bool("inputsNullAfterClear"));
        assertTrue("NBT-CLEAR output list null after batchless read", codec.bool("outputsNullAfterClear"));
        assertTrue("NBT-CLEAR inputFluids null after batchless read", codec.bool("inputFluidsNullAfterClear"));
        assertTrue("NBT-CLEAR outputFluids null after batchless read", codec.bool("outputFluidsNullAfterClear"));
        assertEquals("NBT-CLEAR readout fluidInputs empty after clear", 0, codec.integer("fluidInputsCountAfterClear"));
        assertFalse("NBT-CLEAR readout itemInput not a stack after clear", codec.bool("itemInputNonEmptyAfterClear"));
        assertFalse("NBT-CLEAR readout itemOutput not a stack after clear", codec.bool("itemOutputNonEmptyAfterClear"));
    }

    @Pins("INV-LVP-41")
    @RedWitness(verdict = "wire id 2 carries recipe readout tag", member = "TileMultiblockMachine#writeDataToNetwork",
            at = "ByteBufUtils.writeTag(out, buildRecipeReadoutTag());",
            replacedBy = "ByteBufUtils.writeTag(out, new NBTTagCompound());",
            fails = "WIRE-READOUT wire readout equals live server snapshot", on = "2026-12-23")
    @Test
    public void recipeReadoutWireCodecCarriesSnapshotAndBaseIdsSurvive() throws Exception {
        MillStation mill = arrangeRunningMill(site(), true, "wire codec rolling");
        Reply codec = read("stellurgytest machine batch-nbt-codec " + mill.dim + " " + mill.cx + " " + mill.cy
                + " " + mill.cz).requireOk("batch-nbt-codec wire reply");

        assertTrue("WIRE-READOUT outer readout compound present", codec.bool("wireHasReadoutCompound"));
        assertTrue("WIRE-READOUT wire readout equals live server snapshot", codec.bool("wireReadoutEqualsLive"));
        assertEquals("WIRE-READOUT wire fluid input count matches recipe",
                mill.recipe.objectArray("fluidIngredients").length, codec.integer("wireReadoutFluidCount"));
        assertTrue("BASE-CODEC power-error flag round-trips on its own packet id", codec.bool("basePowerErrorFlagKept"));
        assertTrue("BASE-CODEC power-error payload has no readout compound", codec.bool("basePowerErrorHasNoReadout"));
        assertEquals("BASE-CODEC power-error packet reads back one byte", 1, codec.integer("basePowerErrorBytesRead"));
    }

    @Pins("INV-LVP-42")
    @RedWitness(verdict = "fluid ingredients captured into batch readout",
            member = "TileMultiblockMachine#onInventoryUpdated",
            at = "inputFluidStacks = new LinkedList<>(recipe.getFluidIngredients());", replacedBy = "",
            fails = "ROLL-LIVE fluidInputs water count", on = "2026-12-23")
    @RedWitness(verdict = "readout reports batch cycle length", member = "TileMultiblockMachine#buildRecipeReadoutTag",
            at = "tag.setInteger(\"timeTicks\", completionTime);", replacedBy = "tag.setInteger(\"timeTicks\", 0);",
            fails = "CUT-LIVE timeTicks equals recipe cycle", on = "2026-12-23")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), cut.cycle + 20);",
            why = "the number IS the dose: one declared sawmill cycle plus 20 ticks of slack, and the verdict is what that dose does — one batch completed, its output in the hatch, and the machine idle again; server batch completion publishes no record to link on")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), roll.cycle + 20);",
            why = "the number IS the dose: one declared rolling cycle plus 20 ticks of slack, and the verdict is what that dose does — one batch completed, its plate in the hatch, water and readout idle again; server batch completion publishes no record to link on")
    @Test
    public void serverRecipeReadoutTracksRunningBatchAndReturnsToIdle() throws Exception {
        MillStation cut = arrangeRunningMill(plot().siteAt(14, 20), false, "cutting readout cycle");
        Reply liveCut = recipeReadout(cut.dim, cut.cx, cut.cy, cut.cz);
        assertTrue("CUT-LIVE active true while batch runs", liveCut.bool("active"));
        assertEquals("CUT-LIVE itemInput matches executing recipe", cut.inItem, liveCut.text("itemInput"));
        assertEquals("CUT-LIVE itemInputMeta matches executing recipe", cut.inMeta, liveCut.integer("itemInputMeta"));
        assertEquals("CUT-LIVE itemInputCount matches executing recipe", cut.inCount, liveCut.integer("itemInputCount"));
        assertEquals("CUT-LIVE itemOutput matches executing recipe", cut.outItem, liveCut.text("itemOutput"));
        assertEquals("CUT-LIVE itemOutputCount matches executing recipe", cut.outCount, liveCut.integer("itemOutputCount"));
        assertEquals("CUT-LIVE fluidInputs empty for sawmill", 0, liveCut.integer("fluidInputCount"));
        assertEquals("CUT-LIVE timeTicks equals recipe cycle", cut.cycle, liveCut.integer("timeTicks"));
        Reply cutInfo = read("stellurgytest machine info " + cut.dim + " " + cut.cx + " " + cut.cy + " " + cut.cz);
        requireArranged("cutting machine info while running has no error: " + cutInfo, !cutInfo.has("error"));
        assertTrue("CUT-LIVE machine info isRunning true while batch runs", cutInfo.bool("isRunning"));
        assertEquals("CUT-LIVE readout timeTicks matches progress total", cutInfo.integer("totalProgress"),
                liveCut.integer("timeTicks"));

        GameTicks.advance(client(), GameTicks.server(), cut.cycle + 20);

        Reply idleCut = recipeReadout(cut.dim, cut.cx, cut.cy, cut.cz);
        assertFalse("CUT-IDLE readout active false once single batch finishes", idleCut.bool("active"));
        assertEquals("CUT-IDLE fluidInputs remain empty", 0, idleCut.integer("fluidInputCount"));
        assertFalse("CUT-IDLE readout itemInput empty after batch", idleCut.bool("hasItemInput"));
        Reply idleCutInfo = read("stellurgytest machine info " + cut.dim + " " + cut.cx + " " + cut.cy + " " + cut.cz);
        requireArranged("cutting machine info after batch has no error: " + idleCutInfo, !idleCutInfo.has("error"));
        assertFalse("CUT-IDLE machine info isRunning false after batch", idleCutInfo.bool("isRunning"));
        assertEquals("CUT-OUTPUT hatch holds recipe output after batch",
                cut.outCount, hatchItemCount(cut.dim, cut.outputPos, cut.outItem));

        MillStation roll = arrangeRunningMill(plot().siteAt(44, 20), true, "rolling readout cycle");
        Reply liveRoll = recipeReadout(roll.dim, roll.cx, roll.cy, roll.cz);
        assertTrue("ROLL-LIVE active true while rolling batch runs", liveRoll.bool("active"));
        assertEquals("ROLL-LIVE itemInput matches executing recipe", roll.inItem, liveRoll.text("itemInput"));
        assertEquals("ROLL-LIVE itemOutput matches executing recipe", roll.outItem, liveRoll.text("itemOutput"));
        assertEquals("ROLL-LIVE itemOutputCount matches executing recipe", roll.outCount,
                liveRoll.integer("itemOutputCount"));
        assertEquals("ROLL-LIVE fluidInputs water count", roll.recipe.objectArray("fluidIngredients").length,
                liveRoll.integer("fluidInputCount"));
        Reply f0 = Reply.of(liveRoll.objectArray("fluidInputs")[0]);
        assertEquals("ROLL-LIVE fluidInputs first fluid is water", "water", f0.text("fluid"));
        assertEquals("ROLL-LIVE fluidInputs water amount", roll.waterMb, f0.integer("amount"));
        assertEquals("ROLL-LIVE timeTicks equals recipe cycle", roll.cycle, liveRoll.integer("timeTicks"));

        FluidStored hatchWater = FluidStored.of(read("stellurgytest fluid stored " + roll.dim + " "
                + coordsOf(roll.liquidPos)).raw());
        assertEquals("ROLL-LIVE readout tankAmount matches input hatch water",
                hatchWater.amountOf("water"), liveRoll.integer("tankAmount"));
        assertEquals("ROLL-LIVE tankAmount equals injected minus recipe water",
                roll.waterFilled - roll.waterMb, liveRoll.integer("tankAmount"));

        GameTicks.advance(client(), GameTicks.server(), roll.cycle + 20);

        Reply idleRoll = recipeReadout(roll.dim, roll.cx, roll.cy, roll.cz);
        assertFalse("ROLL-IDLE readout active false once single batch finishes", idleRoll.bool("active"));
        assertEquals("ROLL-IDLE inputFluids cleared after batch completion", 0, idleRoll.integer("fluidInputCount"));
        Reply idleRollInfo = read("stellurgytest machine info " + roll.dim + " " + roll.cx + " " + roll.cy + " " + roll.cz);
        requireArranged("rolling machine info after batch has no error: " + idleRollInfo, !idleRollInfo.has("error"));
        assertFalse("ROLL-IDLE machine info isRunning false after batch", idleRollInfo.bool("isRunning"));
        assertEquals("ROLL-OUTPUT hatch holds rolled output after batch",
                roll.outCount, hatchItemCount(roll.dim, roll.outputPos, roll.outItem));
    }
}
