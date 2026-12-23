package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertTrue;

/**
 * Registration smoke for the vendored Advanced Force Field System (the shield subsystem
 * folded into Stellurgy's single mod container).
 *
 * <p>The merge's real risk is <em>silent</em>: if the guest's
 * {@code @Mod.EventBusSubscriber} no longer resolves to a loaded mod container, its
 * {@code RegistryEvent.Register} handlers never fire and the AFFS blocks are simply
 * absent — the server still boots green. This test refuses that trap: a block that is
 * not in the registry cannot be placed, so a successful {@code /stellurgytest place} of each
 * AFFS block is direct proof it registered under Stellurgy's container with the {@code affs:}
 * domain preserved.</p>
 *
 * <p>Its second method refuses the recipe-layer twin of that trap: a recipe JSON under a
 * folder the recipe loader never scans, or keyed on an ore name nothing provides, registers
 * nothing and matches nothing — and the server still boots green.</p>
 */
public class AffsVendorSmokeTest extends AbstractSharedServerTest {

    @Test
    public void vendoredAffsBlocksAreRegisteredAndPlaceable() throws Exception {
        int y = FixtureSite.OPEN_AIR_Y, z = 800, baseX = 800;

        // The AFFS shield core. The legacy projected_field proxy block was removed in the P1 trims
        // (the modern field is scan-based and places no blocks), so it is not listed here.
        Map<String, Integer> blocks = new LinkedHashMap<>();
        blocks.put("affs:field_generator", 0);
        blocks.put("affs:shield_generator", 2);
        blocks.put("affs:shield_accumulator", 3);
        blocks.put("affs:shield_cable", 4);
        blocks.put("affs:shield_console", 6);
        blocks.put("affs:admin_energy_source", 8);
        blocks.put("affs:contour_frame", 10);
        blocks.put("affs:contour_injector", 12);
        blocks.put("affs:containment_unit", 14);

        StringBuilder failures = new StringBuilder();
        for (Map.Entry<String, Integer> e : blocks.entrySet()) {
            int x = baseX + e.getValue();
            String resp = join(client().arrange(
                    "stellurgytest place 0 " + x + " " + y + " " + z + " " + e.getKey()));
            // absence is the answer: the place verb writes `placed` only on its success
            // path, and this suite RECORDS a failure per block rather than ending on the
            // first one — a refusal here would take the other blocks' verdicts with it.
            if (!Reply.of(resp).boolOr("placed", false)) {
                failures.append(e.getKey()).append(" -> ").append(resp).append('\n');
            }
        }

        assertTrue("vendored AFFS blocks failed to register/place (the @Mod merge dropped them "
                + "silently if these are 'unknown block'):\n" + failures, failures.length() == 0);
    }

    /**
     * The shield line's survival obtainability, as the live registries answer it after a real
     * boot: which metadata variants of every player-facing affs piece a registered crafting
     * recipe outputs, the batch size of the first one, and that every ore name those recipes
     * key on has a member. The tier ladder is priced only where it is real — the emitter's and
     * the containment unit's tiles read TIER, the generator's and the cable's do not — and the
     * admin energy source has no recipe at all, so its distribution stays the operator's.
     *
     * <p>Contract: fails if a recipe sheet stops registering (a JSON under a folder the loader
     * never scans, a result item respelled, a broken key all register nothing and change no
     * census row), if a tier ladder loses a rung or gains one where the tier does nothing, or
     * if an ore-dict ingredient loses its provider — the legacy machine recipes' circuitBasic
     * among them. Every read is a registry census taken after the boot, so the whole verdict
     * is one pass with no waits.</p>
     */
    @Pins("MECH-SHD-26")
    @RedWitness(member = "assets/stellurgy/recipes/affs_field_generator.json#result",
            at = "\"result\": { \"item\": \"affs:field_generator\", \"count\": 1, \"data\": 0 }",
            replacedBy = "\"result\": { \"item\": \"affs:shield_console\", \"count\": 1 }",
            fails = "the shield line's survival obtainability is broken", on = "2026-12-21")
    @RedWitness(member = "Stellurgy#registerItems",
            at = "OreDictionary.registerOre(\"circuitBasic\", new ItemStack(StellurgyItems.itemIC, 1, 0));",
            replacedBy = "",
            fails = "the shield line's survival obtainability is broken", on = "2026-12-21")
    @Test
    public void theShieldLineIsSurvivalObtainableThroughRegisteredRecipes() throws Exception {
        StringBuilder failures = new StringBuilder();

        // The emitter ladder: tier 0 shaped from titanium-era stock, tiers 1-3 the family's
        // dilithium upgrade step.
        for (int meta = 0; meta <= 3; meta++) {
            expectRecipe(failures, "affs:field_generator", meta, 1, 1);
        }
        // The containment unit is the same ladder in component form, on its own sheet.
        for (int meta = 0; meta <= 3; meta++) {
            expectRecipe(failures, "affs:containment_unit", meta, 1, 1);
        }
        // The generator's and the cable's tier ladders are live - their tiles read TIER for conversion
        // and transport throughput - so tiers 1-3 carry the family's dilithium upgrade step (one to one).
        expectRecipe(failures, "affs:shield_generator", 0, 1, 1);
        expectRecipe(failures, "affs:shield_cable", 0, 1, 4);
        for (int meta = 1; meta <= 3; meta++) {
            expectRecipe(failures, "affs:shield_generator", meta, 1, 1);
            expectRecipe(failures, "affs:shield_cable", meta, 1, 1);
        }
        // The rest of the line: one recipe each, the wall member and the plumbing batched.
        expectRecipe(failures, "affs:shield_accumulator", 0, 1, 1);
        expectRecipe(failures, "affs:shield_console", 0, 1, 1);
        expectRecipe(failures, "affs:contour_frame", 0, 1, 4);
        expectRecipe(failures, "affs:contour_injector", 0, 1, 1);
        expectRecipe(failures, "affs:code_device", 0, 1, 1);
        expectRecipe(failures, "affs:laser_gun", 0, 1, 1);
        // The operator's endless FE source is never priced: no recipe, on any meta.
        expectRecipe(failures, "affs:admin_energy_source", 0, 0, 0);

        // The ore names those sheets key on must have a member: a recipe keyed on a name
        // nothing provides registers fine and matches nothing, which is the silent failure
        // this half of the census exists to catch.
        for (String ore : new String[]{"plateTitaniumAluminide", "ingotTitaniumAluminide",
                "ingotTitaniumIridium", "stickTitaniumIridium", "gearTitaniumIridium",
                "gemDilithium", "coilCopper", "blockRedstone", "circuitBasic"}) {
            Reply members = read("stellurgytest registry ore " + ore);
            assertTrue("the ore probe errored on " + ore + ": " + members, members.ok());
            if (members.integerOr("members", -1) < 1) {
                failures.append("ore ").append(ore)
                        .append(": no registered member, so no recipe keyed on it can ever match\n");
            }
        }
        // The basic circuit's circuitBasic is the vendored registration the legacy machine
        // recipes (turret, weapon console, repair welder, beam emitter, fire-control sensor)
        // share with this line's sheets.
        Reply circuit = read("stellurgytest registry ore circuitBasic stellurgy:ic 0");
        assertTrue("the ore member probe errored: " + circuit, circuit.ok());
        if (!circuit.boolOr("member", false)) {
            failures.append("ore circuitBasic: the vendored basic circuit stellurgy:ic#0 is not a")
                    .append(" member, so every recipe keyed on it is unmatchable\n");
        }

        assertTrue("the shield line's survival obtainability is broken:\n" + failures,
                failures.length() == 0);
    }

    /**
     * One census row: {@code expected} registered recipes outputting {@code item} at
     * {@code meta}, the first of them batched {@code batch} — a row expected zero checks
     * absence (the admin block) and reads no batch.
     */
    private void expectRecipe(StringBuilder failures, String item, int meta, int expected, int batch)
            throws Exception {
        Reply census = read("stellurgytest registry recipes " + item + " " + meta);
        assertTrue("the recipe census probe errored on " + item + " meta " + meta + ": " + census,
                census.ok());
        int registered = census.integerOr("recipes", -1);
        if (registered != expected) {
            failures.append(item).append(" meta ").append(meta).append(": ").append(expected)
                    .append(" recipe(s) expected, ").append(registered).append(" registered\n");
            return;
        }
        if (expected > 0 && census.integerOr("outputCount", -1) != batch) {
            failures.append(item).append(" meta ").append(meta).append(": batch of ").append(batch)
                    .append(" expected, the first recipe outputs ")
                    .append(census.integerOr("outputCount", -1)).append('\n');
        }
    }

    private static String join(List<String> resp) {
        return String.join("\n", resp);
    }
}
