package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.atmosphere.gas.Gas;
import dev.stannismod.stellurgy.atmosphere.gas.GasRegistry;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.ServerOnly;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static dev.stannismod.stellurgy.test.StellurgyTestConstants.ppm;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Vacuum, suits, and the air a player breathes, on one client.
 *
 * <p>Every member works the same lever — flip the overworld's atmosphere density and watch what
 * happens to a player who is, or is not, wearing something that protects him — and every one of them
 * reads the outcome on the real client: health as the client renders it, the armour NBT the
 * inventory screen draws.</p>
 *
 * <h2>Why these share one harness</h2>
 *
 * <p>Measured 2026-08-07 at 8 forks, from the result XML: 117.6 + 349.4 + 351.3 + 120.2 s across
 * eight client boots — <b>15.6 minutes</b>.</p>
 *
 * <h2>Sharing a GLOBAL mutator, deliberately</h2>
 *
 * <p>Atmosphere density is per-dimension state with no owner, which is exactly the kind of thing the
 * shared-harness rules say does not group. It groups here because of a stronger property: <b>every
 * scenario SETS the density it needs rather than assuming it</b>, and measures that the dimension
 * actually reads that way before it starts its window. A leftover from the scenario before is then
 * overwritten rather than inherited, and a set that has not propagated yet is a ARRANGEMENT
 * failure instead of a silent change of subject. Each also restores the snapshot in a
 * {@code finally}, so a scenario that dies mid-window does not hand the next one a vacuum.</p>
 *
 * <p>The same argument covers the other two globals these scenarios touch: survival mode and
 * {@code naturalRegeneration}. Both are set per scenario; the shared reset additionally puts the
 * game mode and the player's health back, so "the player must start at full health" — a precondition
 * three of these open with — is true by construction rather than by luck.</p>
 *
 * <h2>The fixture geometry changed, and that is the point</h2>
 *
 * <p>All three source classes stood the player at (8.5, 79, 8.5), ordinary overworld terrain height,
 * and each carried an {@code stellurgytest fill … minecraft:air} pre-clear because on some world seeds a
 * hillside filled that volume and the player suffocated — damage that a "vacuum hurts an unsuited
 * player" assertion happily accepts for the wrong reason (the ledger entry for that false green is
 * why the pre-clear exists). Here each scenario builds its own stone platform in open air inside its
 * own plot, so there is no terrain to clear and no seed that can put a hill in it.</p>
 *
 * <h2>What these scenarios WAIT for, and the one thing none of them can see</h2>
 *
 * <p>Every subject here is a link in one chain the atmosphere tick walks: the suit gate decided
 * ({@code suit_immunity_decided}), the suit paid for the decision ({@code suit_air_drained}, carrying
 * the {@code route} — {@code component} for the Stellurgy chest's pressure tank, {@code enchanted} for the
 * vanilla-enchanted suit), the damage landed ({@code living_hurt} with source {@code Vacuum}), the
 * client was told ({@code client_health_updated}). So the waits are event waits, taken from a mark
 * set before the density is flipped. What stays a bounded poll is a persistent VALUE read back —
 * the dimension's density, the client's rendered armour NBT — because those are states, not links.</p>
 *
 * <p><b>The breathable counter-tests have no positive precondition, and cannot be given one.</b>
 * {@code AtmosphereType.AIR} is built with {@code canTick=false}, so in a breathable dimension the
 * atmosphere tick never runs, the suit gate is never asked and NOTHING is recorded — which is
 * precisely the contract, and also why no event can witness that the player was ticked and judged
 * breathable. Their silences rest on the two honesty flags of {@code markInstrumented} (the recorder
 * is subscribed, the test-only mixins were queued) and on the vacuum scenarios beside them, which
 * show the same seams recording when they do fire.</p>
 *
 * <p><b>One path these scenarios deliberately never take.</b> The suit gate is also asked, without a
 * side gate and every single tick, for any living entity that is IN WATER — so a suited swimmer
 * drains air twice as fast as the atmosphere tick alone would explain, and fills a 256-deep event
 * ring in about thirteen seconds. Every scenario here stands its player on a dry stone platform in
 * open air, so every drain in these windows belongs to the atmosphere tick.</p>
 *
 * <p>Source classes, merged verbatim (method names preserved so CI history greps):
 * {@code OxygenSuitClientStateE2ETest}, {@code ItemSpaceArmorUseFluidE2ETest},
 * {@code ItemSpaceChestSubInventoryDrainE2ETest}, {@code GasChargePadFillsPressureTankE2ETest}.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VacuumAndSuitClientGroupTest extends AbstractSharedClientTest {



    private static final int PAD_Y = Plot.DEFAULT_Y;
    private static final int PAD_DX = 16;
    private static final int PAD_DZ = 16;
    private static final int PAD_EDGE = 8;
    private static final int ROOM_DX = 40;
    private static final int ROOM_DZ = 40;
    private static final int ROOM_Y = Plot.DEFAULT_Y;
    private static final int STAND_DX = PAD_DX + 4;
    private static final int STAND_DZ = PAD_DZ + 4;

    private static final String DENSITY = "atmosphereDensity";
    private static final String CHEST_AIR = "chestAir";
    private static final String CLIENT_HEALTH = "health";

    /**
     * How long one link of the atmosphere tick's chain may take. The vacuum damages on a shared
     * {@code % 10} clock, so eight ticks of it is 80 game ticks; 200 is the budget the health poll
     * this replaced already allowed, kept whole for every link.
     */
    /**
     * Vanilla's own full health, in half-hearts — what a player starts a scenario at.
     *
     * <p>PRODUCTION'S number in the sense that matters: {@code EntityPlayer}'s max health is 20,
     * and every "he must start unhurt" gate in this class is asking for exactly that rather than
     * for a tolerance. It is named once so the four gates cannot drift apart.</p>
     */
    private static final double FULL_HEALTH = 20.0;

    /**
     * A full oxygen tank, in the units {@code chestAir} reports.
     *
     * <p>PRODUCTION'S capacity, restated: the equip verb fills the tank and answers {@code 1000},
     * and every drain assertion below is "less than full". Naming it makes the pair — the equip
     * that fills and the drains that must reduce — one decision instead of five literals.</p>
     */
    private static final int FULL_TANK = 1000;

    private static final int LINK_BUDGET_TICKS = 200;

    /** The window an ABSENCE is asserted over: eight atmosphere ticks, the same 80 the three
     *  counter-tests always used. Its expiry is not a failure — nothing is being waited for. */
    private static final int ABSENCE_WINDOW_TICKS = 80;

    @Override
    protected String subsystem() {
        return "atmosphere-suit";
    }

    // ── shared arrangement ────────────────────────────────────────────────────

    /**
     * Builds this scenario's platform, stands the player on it, strips his armour and drops him to
     * survival — the harness server runs creative, under which {@code AtmosphereNeedsSuit.isImmune}
     * short-circuits regardless of suit and none of these contracts can be observed at all.
     *
     * <p>Survival comes LAST, after the player is measurably standing on the platform: dropping him
     * into survival while he is still falling from the reset's teleport would cost him fall damage
     * that three of these scenarios would read as the subject.</p>
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(10);",
            why = "survival on the spot he was placed, watched for damage — he arrived in creative, so full health"
                    + " is the start by construction, and a spot that hurts (inside a block, over nothing)"
                    + " shows as less at its end.")
    private void standOnOwnPlatformInSurvival() throws Exception {
        int dim = plot().dim;
        scenario().arranging("build a platform in open air and stand on it");
        String fill = arrange("stellurgytest fill " + dim + " " + plot().x(PAD_DX) + " " + PAD_Y + " "
                + plot().z(PAD_DZ) + " " + plot().x(PAD_DX + PAD_EDGE - 1) + " " + PAD_Y + " "
                + plot().z(PAD_DZ + PAD_EDGE - 1) + " minecraft:stone").raw();
        scenario().requireArranged("platform fill must succeed: " + fill,
                Reply.of(fill).ok());
        long standMark = clientEvents().mark();
        arrange("tp @a " + (plot().x(STAND_DX) + 0.5) + " " + (PAD_Y + 1) + " "
                + (plot().z(STAND_DZ) + 0.5));
        // Where he STANDS decides what atmosphere he is in, and the readings below are the client's.
        awaitClientPlacedNear(standMark, plot().x(STAND_DX) + 0.5, plot().z(STAND_DZ) + 0.5,
                "the vacuum this scenario is about is the one at the player's own position");

        arrangeProbe("stellurgytest player clear-armor");
        arrange("gamerule naturalRegeneration false");
        arrange("gamemode survival @a");
        advanceServerAndClient(10);
        double health = health(bot().reportState());
        scenario().record("healthOnPlatform", health);
        scenario().requireArranged("the player must be standing unhurt on his platform before the"
                + " window opens — anything less means he arrived falling or inside a block, and"
                + " every damage assertion below would be measuring that instead of the vacuum;"
                + " client health=" + health, health >= FULL_HEALTH);
    }

    /** Reads the dim's baseline density so {@link #restoreDim} can put it back. */
    private int snapshotDensity() throws Exception {
        String planet = read("stellurgytest planet info " + plot().dim).raw();
        return Reply.of("stellurgytest planet info", planet).integer(DENSITY);
    }

    /**
     * Sets the dimension's density and reads it back, as a ARRANGEMENT check.
     *
     * <p>It is a check and not a wait, and this javadoc used to claim otherwise ("lands a tick or two
     * later … a scenario that starts measuring immediately measures the tail of the previous
     * setting"). The probe assigns the field on the command thread and {@code planet info} reads the
     * same field, with the atmosphere TYPE derived from it on every call — so the first read already
     * satisfies the predicate and nothing here can wait for anything. What a scenario actually needs
     * to know is when the new atmosphere first acted ON THIS PLAYER, and that is an event the
     * scenarios below wait for by name ({@code suit_air_drained}, {@code suit_immunity_decided},
     * {@code living_hurt}) after a mark taken before this call.</p>
     */
    private void setDensityAndConfirm(int density, boolean expectBreathable) throws Exception {
        String set = arrange("stellurgytest atmosphere set-density " + plot().dim + " " + density).raw();
        scenario().requireArranged("set-density " + density + " failed: " + set,
                Reply.of(set).ok());
        int readBack = snapshotDensity();
        scenario().record("densityReadBack", readBack);
        scenario().requireArranged("the dimension must READ " + (expectBreathable ? "breathable"
                        + " (>=1)" : "vacuum (0)") + " before the window opens; it reads " + readBack,
                expectBreathable ? readBack >= 1 : readBack == 0);
    }

    private void restoreDim(PlanetAir originalAir) {
        try {
            // The gases, not the pressure: a world emptied to vacuum cannot be thickened back by a
            // number, since its air no longer says what it was made of.
            originalAir.restore(c -> arrange(c).raw());
        } catch (Exception ignored) {
            // Teardown only — the next scenario sets the density it needs and proves it took.
        }
        try {
            arrange("gamerule naturalRegeneration true");
        } catch (Exception ignored) {
            // Same.
        }
    }

    /** Server-side chest air via the static "air" NBT route ({@code ItemAirUtils}). */
    private int readChestAir() throws Exception {
        String resp = arrange("stellurgytest player held-air").raw();
        Reply held = Reply.of("stellurgytest player held-air", resp);
        assertTrue("held-air response must include chestAir: " + resp, held.has(CHEST_AIR));
        return held.integer(CHEST_AIR);
    }

    /**
     * Server-side chest air via the COMPONENT route. {@code ItemSpaceChest} stores its O2 buffer
     * inside an embedded inventory's pressure-tank FluidStacks rather than as a top-level NBT key,
     * so the static-NBT probe reads 0 for it.
     */
    private int readChestAirComponentRoute() throws Exception {
        String resp = read("stellurgytest player held-air-component-route").raw();
        Reply held = Reply.of("stellurgytest player held-air-component-route", resp);
        assertTrue("held-air-component-route response must include chestAir: " + resp,
                held.has(CHEST_AIR));
        return held.integer(CHEST_AIR);
    }

    /** Vanilla's player container is window 0, and its chest armour slot is index 6 of it. */
    private static final String PLAYER_WINDOW = "0";
    private static final String CHEST_ARMOUR_SLOT = "6";

    /**
     * The client's chest air once its copy of the chest slot has caught up with {@code synced}.
     *
     * <p><b>A read first, then a link.</b> A slot that already reads right is answered at once — an
     * unchanged tag writes no record, so waiting for one there would wait out the budget on the
     * healthy path. Otherwise the wait is for the client's own record of that slot's tag CHANGING
     * ({@code client_slot_tag_set}) since {@code clientMark}, and the air is read once after it. The
     * armour's NBT reaches the client on its own set-slot packet, some ticks after the server-side
     * change a scenario's own link reports, and this is that packet arriving.</p>
     *
     * <p><b>The mark is the caller's to place, and where matters</b>: any earlier change to the slot
     * that is still in flight can close this wait instead of the one meant — the equip's own sync
     * closing a wait for a drain. So a scenario confirms the slot's previous state on the client
     * first, and takes the mark after that.</p>
     */
    private int clientChestAirOnceSynced(long clientMark, java.util.function.IntPredicate synced,
                                         String what) throws Exception {
        int now = clientChestAir();
        if (synced.test(now)) {
            return now;
        }
        clientEvents().awaitRecordWithFields(clientMark, "client_slot_tag_set", what,
                LINK_BUDGET_TICKS, "window", PLAYER_WINDOW, "slot", CHEST_ARMOUR_SLOT);
        return clientChestAir();
    }

    /**
     * CLIENT-rendered chest-slot air: parses the synced {@code armor[2]} NBT string
     * ({@code air:<n>} for the suit buffer, {@code Amount:<n>} for the fluid tank) — the state the
     * HUD and the inventory screen draw from. Returns -1 if absent.
     */
    private int clientChestAir() throws Exception {
        JsonObject chest = bot().reportPlayerItems().getAsJsonArray("armor").get(2).getAsJsonObject();
        // The tag as DATA, not its `toString()`. What stood here was `\bair:(\d+)` over Minecraft's
        // own display rendering of the compound — a format nothing promises to keep, and one where
        // `air` cannot be told from any other tag whose name ends in those three letters. The
        // harness now reports the compound itself beside the rendering (`stackJson`, added the same
        // day); `nbt` stays for a failure message to print.
        JsonObject tag = chest.getAsJsonObject("tag");
        Integer air = tagNamed(tag, SUIT_AIR_TAG);
        if (air != null) {
            return air;
        }
        Integer amount = tagNamed(tag, FLUID_AMOUNT_TAG);
        return amount == null ? -1 : amount;
    }

    /**
     * The first tag called {@code name} anywhere in the compound, depth-first, or {@code null}.
     *
     * <p>The search is by NAME and it descends, because a fluid tank writes {@code Amount} inside
     * its own sub-compound and the suit writes {@code air} at the top. That is the same reach the
     * regex had over the rendering — and the difference is that a name here is a key, so a tag
     * called {@code chair} can no longer answer for one called {@code air}.</p>
     */
    private static Integer tagNamed(JsonObject tag, String name) {
        if (tag.has(name) && tag.get(name).isJsonPrimitive()) {
            return (int) tag.get(name).getAsDouble();
        }
        for (java.util.Map.Entry<String, com.google.gson.JsonElement> entry : tag.entrySet()) {
            Integer nested = inElement(entry.getValue(), name);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    /**
     * The same search through one value, LISTS included.
     *
     * <p>Descending only into compounds was not enough and the first version did exactly that: this
     * chest piece keeps its tank in a sub-inventory, so the {@code Amount} sits inside a LIST of
     * stacks, and three tests went red reading {@code -1}. The regex this replaced searched the
     * whole flattened rendering, so depth and container kind never came up — which is the one thing
     * a text search is better at, and the reason to say out loud what the structured reader must
     * cover instead.</p>
     */
    private static Integer inElement(com.google.gson.JsonElement value, String name) {
        if (value.isJsonObject()) {
            return tagNamed(value.getAsJsonObject(), name);
        }
        if (value.isJsonArray()) {
            for (com.google.gson.JsonElement element : value.getAsJsonArray()) {
                Integer nested = inElement(element, name);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    /** The suit buffer's own tag, as the item writes it. */
    private static final String SUIT_AIR_TAG = "air";
    /** A fluid-tank stack's amount, for a chest piece whose buffer is a tank rather than a counter. */
    private static final String FLUID_AMOUNT_TAG = "Amount";

    private static double health(JsonObject state) {
        return state.has("health") ? state.get("health").getAsDouble() : -1.0;
    }

    // ── waiting on a log, either side ─────────────────────────────────────────

    // WHY EVERY SERVER-SIDE WAIT HERE NAMES A FIELD. `Events.await` waits on a bare TYPE, which is
    // not enough for any of the three types this class means: `living_hurt` is recorded for every
    // damage source a player can meet (fall, suffocation, the vacuum), and `suit_air_drained` is
    // written by BOTH suit routes under one name. A wait on the type alone would be satisfied by
    // the wrong record and read as the contract holding. So each one goes through
    // Events.awaitRecordWithField, naming `route` or `source`.
    //
    // The local wait this replaced returned its reply on EXPIRY, and each caller then asserted on
    // it with a sentence explaining what the record meant. Those assertions could not fail once the
    // wait had returned — they re-asked exactly what it had just established — so the sentences
    // moved into the wait's own `what`, where they are printed by the failure that means them.

    /**
     * Wait until the CLIENT has been told a health BELOW {@code threshold} since {@code mark}, and
     * answer the last health it was told ({@code NaN} when it was told none).
     *
     * <p>This is what the old {@code waitForHealthDrop} sampled. Two things change. The reading is
     * mark-scoped, so a drop that was healed back between two samples can no longer be missed; and
     * the number is what the SERVER SENT rather than what the client happens to render now, so a
     * local prediction cannot stand in for a damage packet that never arrived.</p>
     *
     * <p>The waiting itself belongs to {@code Events.awaitMatching}; only the predicate is this
     * scenario's. Running out of budget THROWS here, printing the chain the client did record and
     * the four reasons a log can be empty — where the private loop it replaced returned the last
     * sample (or {@code NaN}) and left each caller to assert on it. That also removes a hole those
     * asserts had: a drop healed back inside the same reply made the wait succeed and the caller's
     * {@code current < threshold} fail, which is the one case the mark-scoped read exists to catch.
     * The number answered is still the LAST health the client was told, for the record; the claim
     * this method now makes is that a health below {@code threshold} was among them.</p>
     *
     * @param what what the caller is really claiming, with its own cross-side context, for the
     *             failure sentence
     */
    private double awaitClientHealthBelow(long clientMark, double threshold, String what,
                                          int tickBudget) throws Exception {
        String reply = clientEvents().awaitMatching(clientMark, "client_health_updated",
                r -> healthsIn(r, threshold)[1] > 0, "below " + threshold, what, tickBudget);
        return healthsIn(reply, threshold)[0];
    }

    /** {@code {last health in the reply (NaN if none), how many of them were below threshold}}. */
    private static double[] healthsIn(String reply, double threshold) {
        double last = Double.NaN;
        int below = 0;
        for (String record : Events.records(reply)) {
            double health = Events.number(record, CLIENT_HEALTH);
            if (Double.isNaN(health)) {
                continue;
            }
            last = health;
            if (last < threshold) below++;
        }
        return new double[]{last, below};
    }

    // ── ItemSpaceChest (component route) ──────────────────────────────────────

    /**
     * From {@code ItemSpaceChestSubInventoryDrainE2ETest}. Counter-test: same suit and tank in a
     * breathable atmosphere. The breathable {@code Atmosphere.onTick} is a no-op, so
     * {@code protectsFrom} &rarr; {@code decrementAir} is never called and the tank's oxygen stays
     * at its initial value.
     */
    @RedWitness(member = "AtmosphereHandler#onTick", at = "atmosType.onTick(event.getEntityLiving()); }",
            replacedBy = "atmosType.onTick(event.getEntityLiving()); } else if (atmosType.isBreathable()"
                    + " && event.getEntityLiving().ticksExisted % 10 == 0) { Atmosphere.VACUUM.isImmune(event.getEntityLiving()); }",
            fails = "a breathable atmosphere must never reach the suit's tank at all", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(serverClient(), plot().dim,"
            + " ABSENCE_WINDOW_TICKS);",
            why = "from the mark to the log read below, counted on the player's OWN world clock — the atmosphere"
                    + " judges him on that world's ticks, so client ticks would buy a busy box fewer judgments"
                    + " and a quieter log.")
    @ServerOnly(at = "GameTicks.advanceWorld(serverClient(), plot().dim, ABSENCE_WINDOW_TICKS);",
            why = "the atmosphere judges the player on his world's server ticks; the reads are the server's log"
                    + " and the server's chest reading.")
    public void breathableAtmosphereDoesNotDrainChestTank() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            standOnOwnPlatformInSurvival();
            setDensityAndConfirm(100, true);

            scenario().arranging("equip the suit chest with a full pressure tank");
            long equipMark = clientEvents().mark();
            String equip = arrange("stellurgytest player equip-space-chest 1000").raw();
            scenario().requireArranged("equip-space-chest must succeed: " + equip,
                    Reply.of(equip).ok());
            assertEquals("baseline chestAir", 1000, readChestAirComponentRoute());

            // The client's armor[2] reaches it on its own packet after the server-side equip.
            int baseline = clientChestAirOnceSynced(equipMark, v -> v == 1000,
                    "the equipped tank must reach the client's chest slot");
            scenario().requireArranged("client-rendered baseline must agree (1000); client="
                    + baseline, baseline == 1000);

            scenario().asserting("80 ticks of breathable atmosphere drain nothing");
            // An absence, and the class javadoc says what stands behind it: AIR cannot tick, so no
            // event can witness that the player was ticked and judged breathable. markInstrumented
            // is what rules out the two silences that are not about the subject — an unsubscribed
            // recorder and a mixin configuration that was never queued.
            Events events = serverEvents();
            long mark = events.markInstrumented();
            GameTicks.advanceWorld(serverClient(), plot().dim, ABSENCE_WINDOW_TICKS);

            String drains = events.since(mark, "suit_air_drained");
            assertEquals("a breathable atmosphere must never reach the suit's tank at all; drains"
                            + " recorded on the component route since the window opened: " + drains,
                    0, Events.countRecords(drains, "route", "component"));
            int chestAirAfter = readChestAirComponentRoute();
            assertEquals("chest air must hold steady when the atmosphere doesn't drain; before=1000"
                    + " after=" + chestAirAfter, 1000, chestAirAfter);
        } finally {
            restoreDim(originalAir);
        }
    }

    /**
     * From {@code ItemSpaceChestSubInventoryDrainE2ETest}. A nearly-drained chest tank transitions
     * the player from suit-protected to suit-fails-{@code isImmune}: once the tank's last mB is
     * drained, {@code decrementAir(stack, 1)} returns 0 &rarr; {@code chest.protectsFromSubstance}
     * returns false &rarr; {@code isImmune} returns false &rarr; vacuum damage applies.
     *
     * <p>That transition IS the contract, and it is asserted as one: the tank pays
     * ({@code suit_air_drained} on the component route), the damage lands afterwards
     * ({@code living_hurt} from {@code Vacuum}), and somewhere between the two the gate flipped
     * ({@code suit_immunity_decided} with {@code immune:false}). The flip is asserted as a COUNT
     * rather than as a chain link because the gate's recorder is edge-only — a decision that repeats
     * is not recorded — and only the flip itself is guaranteed to be an edge: the tank starts with
     * oxygen, so the run of {@code true}s before it is what makes the {@code false} a change.</p>
     */
    @Pins("INV-ATM-13")
    @RedWitness(verdict = "damage", member = "HazardExposure#applyTo", at = "if (row.damage() != null)",
            replacedBy = "if (Boolean.FALSE)", fails = "vacuum damage must apply once the tank is drained", on = "2026-10-18")
    @RedWitness(verdict = "an empty tank protects nobody", member = "ItemSpaceChest#protectsFrom",
            at = "boolean commitAndDecrement = commitProtection && ((IFillableArmor) StellurgyItems.itemSpaceSuit_Chest).decrementAir(stack, 1) > 0;",
            replacedBy = "boolean commitAndDecrement = commitProtection && ((IFillableArmor) StellurgyItems.itemSpaceSuit_Chest).decrementAir(stack, 1) >= 0;",
            fails = "vacuum damage must apply once the tank is drained", on = "2026-10-26")
    @LegacyWitness(prose = "(kept as prose: the replay's locator takes the comment \"Calls onTick(EntityLiving"
            + " base)\" in Atmosphere for the member's declaration) 2026-09-30. REFUSAL RECORDED — {@code Atmosphere#onTick} at {@code if (dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.isImmune(exposure, player))} applying"
            + " the exposure even to a player the suit protects: \"the suit gate must be recorded turning the"
            + " player DOWN — that flip is the contract …\". Not witnessed: the drain link, the client's health"
            + " and the emptied tank.")
    @Test
    public void drainedChestTankTransitionsToVacuumDamage() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            standOnOwnPlatformInSurvival();

            scenario().arranging("equip the suit chest with only three millibuckets of oxygen");
            String equip = arrange("stellurgytest player equip-space-chest 3").raw();
            scenario().requireArranged("equip-space-chest with low oxygen must succeed: " + equip,
                    Reply.of(equip).ok());
            assertEquals("baseline chestAir = 3", 3, readChestAirComponentRoute());

            double healthStart = health(bot().reportState());
            scenario().measuring("health before the vacuum window").record("healthStart", healthStart);
            scenario().requireArranged("player must start at full health: " + healthStart,
                    healthStart >= FULL_HEALTH);

            // Both marks BEFORE the vacuum exists, or the first drain of a three-millibucket tank
            // happens between the flip and the mark and the chain starts mid-way.
            Events events = serverEvents();
            long mark = events.markInstrumented();
            long clientMark = clientEvents().mark();
            setDensityAndConfirm(0, false);

            scenario().asserting("the tank drains to nothing and the damage then starts");
            String drains = events.awaitRecordWithField(mark, "suit_air_drained", "route",
                    "component",
                    "the vacuum must reach the chest's pressure tank before anything else can be"
                            + " concluded — without a drain the transition below never starts",
                    LINK_BUDGET_TICKS);

            String hurts = events.awaitRecordWithField(mark, "living_hurt", "source", "Vacuum",
                    "vacuum damage must apply once the tank is drained; the drain that started it: "
                            + drains, LINK_BUDGET_TICKS);

            String decisions = events.since(mark, "suit_immunity_decided");
            assertTrue("the suit gate must be recorded turning the player DOWN — that flip is the"
                    + " contract, and a damage record without it would mean he was hurt for some"
                    + " other reason. Decisions since the flip: " + decisions,
                    Events.countRecords(decisions, "immune", "false") >= 1);

            double current = awaitClientHealthBelow(clientMark, healthStart,
                    "the client must be TOLD the damage, not only the server hold it (he started"
                            + " at " + healthStart + "); server damage records: " + hurts,
                    LINK_BUDGET_TICKS);
            int chestAirAfter = readChestAirComponentRoute();
            scenario().record("chestAirAfter", chestAirAfter).record("healthAfter", current);

            assertEquals("tank must be fully drained after the wait window; chestAir="
                    + chestAirAfter, 0, chestAirAfter);
        } finally {
            restoreDim(originalAir);
        }
    }

    /**
     * From {@code GasChargePadFillsPressureTankE2ETest}. {@code TileGasChargePad.canPerformFunction}
     * scans the 1x2x1 AABB at the pad's position for a player, reads his CHEST slot, and — if the
     * pad's tank holds oxygen — drains it by the missing-air amount and calls
     * {@code fillable.increment}. Player-visible: the suit air meter rises.
     *
     * <p>Why testClient and not testServer: the pad's AABB scan needs a real {@code EntityPlayer} in
     * the world, and a server-side {@code FakePlayer} is forbidden by project policy. The
     * real-client bot IS a real {@code EntityPlayerMP} on the server side of the harness.</p>
     *
     * <p>Pins the END STATE (air rises over the window) rather than a per-tick mB rate.</p>
     */
    @RedWitness(member = "TileGasChargePad#canPerformFunction", at = "fillable.increment(stack, drained.amount);",
            replacedBy = "", fails = "the pad must actually transfer oxygen into the suit", on = "2026-10-18")
    @Test
    public void standingOnPoweredPadRefillsSuitAir() throws Exception {
        int dim = plot().dim;
        int px = plot().x(PAD_DX + 1), py = PAD_Y, pz = plot().z(PAD_DZ + 1);

        scenario().arranging("place a charge pad, fill it with oxygen, and suit the player up");
        // The pad replaces one block of this scenario's own platform, so the player stands ON the
        // pad with solid ground either side of him.
        standOnOwnPlatformInSurvival();
        String place = arrange("stellurgytest place " + dim + " " + px + " " + py + " " + pz
                + " stellurgy:oxygencharger").raw();
        scenario().requireArranged("pad placement must succeed: " + place,
                Reply.of(place).ok());
        String inj = arrange("stellurgytest fluid inject " + dim + " " + px + " " + py + " " + pz
                + " oxygen 8000").raw();
        scenario().requireArranged("fluid inject must succeed: " + inj, Reply.of(inj).ok());

        // initialOxygen=500: half of the pressure tank's 1000 mB capacity, which leaves headroom for
        // the pad to actually add fluid. Equipping a full tank short-circuits the pad's
        // canPerformFunction body (amtFluid = 0) and the test would measure nothing.
        long equipMark = clientEvents().mark();
        String equip = arrange("stellurgytest player equip-space-chest 500").raw();
        scenario().requireArranged("equip-space-chest must succeed: " + equip,
                Reply.of(equip).ok());

        scenario().measuring("the suit's air before standing on the pad");
        int airBefore = readChestAirComponentRoute();
        scenario().record("chestAirBefore", airBefore);
        scenario().requireArranged("baseline chest air must be > 0 (the probe filled the pressure"
                + " tank); actual=" + airBefore + " equip=" + equip, airBefore > 0);
        // The CLIENT's copy too, before the fill is marked: the equip's own sync is a change to the
        // same slot, and one still in flight would otherwise close the refill wait below.
        int clientBefore = clientChestAirOnceSynced(equipMark, v -> v == airBefore,
                "the equipped tank must reach the client's chest slot before its refill is watched");
        scenario().requireArranged("the client must show the equipped tank (" + airBefore + ") before"
                + " the refill is watched; client=" + clientBefore, clientBefore == airBefore);

        scenario().asserting("standing on the powered pad raises the suit's air, on both sides");
        Events events = serverEvents();
        long mark = events.markInstrumented();
        long fillClientMark = clientEvents().mark();
        arrange("tp @p " + (px + 0.5) + " " + (py + 1) + " " + (pz + 0.5));

        // The pad's own transfer, rather than a fixed window and a bigger number afterwards. A fill
        // that never happened used to be indistinguishable from three other things: a pad that never
        // found the player in its 1x2x1 box, one that found him with no deficit to fill, and one that
        // filled him while the client was never told.
        String fills = events.awaitMatching(mark, "suit_air_filled",
                reply -> Events.countRecords(reply, "type", "suit_air_filled")
                        - Events.countRecords(reply, "filled", "0") >= 1,
                "whose \"filled\" is not 0",
                "the pad must actually transfer oxygen into the suit — a request the chest"
                        + " answered with 0 is the pad finding nothing to fill, not a refill",
                LINK_BUDGET_TICKS);
        scenario().record("suitAirFills", fills);

        int airAfter = readChestAirComponentRoute();
        int clientAfter = clientChestAirOnceSynced(fillClientMark, v -> v > airBefore,
                "the refilled tank must reach the client's chest slot");
        scenario().record("chestAirAfter", airAfter).record("clientChestAir", clientAfter);
        assertTrue("client-rendered chest tank must show the refill; client=" + clientAfter
                + " serverBefore=" + airBefore + " serverAfter=" + airAfter
                + " fills=" + fills, clientAfter > airBefore);
        assertTrue("chest air must increase after standing on a powered, filled GasChargePad;"
                + " before=" + airBefore + " after=" + airAfter, airAfter > airBefore);
    }

    // ── enchanted-armour route ────────────────────────────────────────────────

    /**
     * From {@code ItemSpaceArmorUseFluidE2ETest}. Counter-test: the same enchanted suit in a
     * breathable atmosphere. The breathable type's {@code onTick} is a no-op, so the
     * {@code protectsFrom} branch is never evaluated and no decrement fires.
     */
    @RedWitness(member = "AtmosphereHandler#onTick", at = "atmosType.onTick(event.getEntityLiving()); }",
            replacedBy = "atmosType.onTick(event.getEntityLiving()); } else if (atmosType.isBreathable()"
                    + " && event.getEntityLiving().ticksExisted % 10 == 0) { Atmosphere.VACUUM.isImmune(event.getEntityLiving()); }",
            fails = "a breathable atmosphere must never reach the enchanted suit's buffer", on = "2026-10-18")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceWorldAndClient(plot().dim, ABSENCE_WINDOW_TICKS);",
            why = "the same absence window, on the player's own world clock. Both clocks: the verdict below also"
                    + " reads the CLIENT's chest air, synced from the server.")
    public void suitedPlayerInBreathableDimDoesNotLoseChestAir() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            standOnOwnPlatformInSurvival();
            setDensityAndConfirm(100, true);

            scenario().arranging("equip the enchanted air suit with a full buffer");
            String equip = arrange("stellurgytest player equip-airsuit 1000").raw();
            scenario().requireArranged("equip-airsuit must succeed: " + equip,
                    Reply.of(equip).ok());
            assertEquals("baseline chest air", 1000, readChestAir());

            scenario().asserting("80 ticks of breathable atmosphere drain nothing");
            // The same absence as the component-route counter-test, on the other route, and with the
            // same limit: a breathable atmosphere does not tick, so nothing can witness that the
            // player was judged. markInstrumented is what rules out an instrument that was not there.
            Events events = serverEvents();
            long mark = events.markInstrumented();
            advanceWorldAndClient(plot().dim, ABSENCE_WINDOW_TICKS);

            String drains = events.since(mark, "suit_air_drained");
            assertEquals("a breathable atmosphere must never reach the enchanted suit's buffer;"
                            + " drains recorded on that route since the window opened: " + drains,
                    0, Events.countRecords(drains, "route", "enchanted"));
            int chestAirAfter = readChestAir();
            scenario().record("chestAirAfter", chestAirAfter);
            assertEquals("client-rendered chest air must hold in breathable atmosphere",
                    1000, clientChestAir());
            assertEquals("chest air must be unchanged in breathable atmosphere; before=1000 after="
                    + chestAirAfter, 1000, chestAirAfter);
        } finally {
            restoreDim(originalAir);
        }
    }

    /**
     * From {@code ItemSpaceArmorUseFluidE2ETest}. Vacuum plus a full enchanted suit: the atmosphere
     * {@code onTick} fires every 10 game ticks and each fire decrements the chest "air" NBT by 1 via
     * {@code ItemAirUtils.ItemAirWrapper}. Health holds, because the four enchanted slots make
     * {@code isImmune} return true and no {@code attackEntityFrom} ever runs.
     *
     * <p>"He was not hurt" is a negative, and the drain is its positive precondition: production
     * checks the chest LAST, after the legs, the boots and the helmet, so a recorded drain means the
     * whole suit was consulted and the chest was asked to pay. Only then does the silence in
     * {@code living_hurt} say the suit held rather than that the atmosphere never looked at him.</p>
     */
    @Pins("INV-HLP-05")
    @RedWitness(verdict = "the buffer on the client", member = "ItemAirUtils#decrementAir", at = "nbt.setInteger(\"air\", newAmt);", replacedBy = "",
            fails = "the drained buffer must reach the client's chest slot", on = "2026-10-18")
    @RedWitness(verdict = "the chest pays", member = "ItemAirUtils.ItemAirWrapper#protectsFrom",
            at = "return commitProtection ? decrementAir(stack, 1) == 1 : getAirRemaining(stack) > 0;",
            replacedBy = "return getAirRemaining(stack) > 0;",
            fails = "the vacuum must reach the enchanted suit's buffer", on = "2026-10-26")
    @Test
    public void suitedPlayerInVacuumLosesChestAirOverTime() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            standOnOwnPlatformInSurvival();

            scenario().arranging("equip the enchanted air suit with a full buffer");
            long equipMark = clientEvents().mark();
            String equip = arrange("stellurgytest player equip-airsuit 1000").raw();
            scenario().requireArranged("equip-airsuit must succeed: " + equip,
                    Reply.of(equip).ok());
            assertEquals("baseline chest air before vacuum exposure", 1000, readChestAir());
            // The CLIENT's copy too, before the drain is marked: the equip's own sync is a change to
            // the same slot, and one still in flight would otherwise close the drain wait below.
            int clientBefore = clientChestAirOnceSynced(equipMark, v -> v == 1000,
                    "the equipped suit must reach the client's chest slot before its drain is watched");
            scenario().requireArranged("the client must show the full buffer before the drain is"
                    + " watched; client=" + clientBefore, clientBefore == 1000);

            double healthStart = health(bot().reportState());
            scenario().measuring("health before the vacuum window").record("healthStart", healthStart);
            Events events = serverEvents();
            long mark = events.markInstrumented();
            long drainClientMark = clientEvents().mark();
            setDensityAndConfirm(0, false);

            scenario().asserting("the suit's air drains and the suit keeps the player unhurt");
            String drains = events.awaitRecordWithField(mark, "suit_air_drained", "route",
                    "enchanted",
                    "the vacuum must reach the enchanted suit's buffer — the chest is the LAST"
                            + " piece production consults, so a drain is the proof the whole suit"
                            + " was asked", LINK_BUDGET_TICKS);

            // The suit HELD: the gate never recorded a refusal and no vacuum damage was applied.
            // The decision recorder is edge-only, so a run of unchanged `true`s leaves no record at
            // all — which is why the assertion is on the ABSENCE of `immune:false` rather than on
            // the presence of `immune:true`, a record that is only written when the answer changes.
            String decisions = events.since(mark, "suit_immunity_decided");
            assertEquals("a full enchanted suit must never be judged unprotected in vacuum;"
                    + " decisions since the flip: " + decisions,
                    0, Events.countRecords(decisions, "immune", "false"));
            String hurts = events.since(mark, "living_hurt");
            assertEquals("a suited player must take no vacuum damage; what hurt him since the flip: "
                    + hurts + " | suit-diag " + read("stellurgytest player suit-diag").raw(),
                    0, Events.countRecords(hurts, "source", "Vacuum"));

            int chestAirAfter = readChestAir();
            int clientAir = clientChestAirOnceSynced(drainClientMark, v -> v >= 0 && v < 1000,
                    "the drained buffer must reach the client's chest slot");
            double healthAfter = health(bot().reportState());
            scenario().record("chestAirAfter", chestAirAfter).record("clientChestAir", clientAir)
                    .record("healthAfter", healthAfter);

            assertTrue("chest air must decrease in vacuum with suit; before=1000 after="
                    + chestAirAfter + " drains=" + drains, chestAirAfter < FULL_TANK);
            assertTrue("client-rendered chest air must reflect the drain; client=" + clientAir
                    + " server=" + chestAirAfter, clientAir >= 0 && clientAir < FULL_TANK);
            // Health lost to anything other than vacuum (suffocation, fall, …) is a fixture failure
            // rather than a suit failure, and the message must say which — so the damage SOURCE
            // goes in the text beside the delta.
            assertTrue("suited player must not take vacuum damage; healthStart=" + healthStart
                    + " healthAfter=" + healthAfter + " diag=" + read("stellurgytest player suit-diag").raw(),
                    healthAfter >= healthStart);
        } finally {
            restoreDim(originalAir);
        }
    }

    /**
     * From {@code ItemSpaceArmorUseFluidE2ETest}. Cross-check: a bare-skinned player in vacuum loses
     * HEALTH (the no-suit branch of {@code AtmosphereVacuum.onTick}) and the {@code chestAir} probe
     * reports -1 (no chest stack). Pins that drain is gated on having a chest with a valid air
     * container — no chest, no decrement, just damage.
     *
     * <p>Here the damage is the positive precondition for the absence beside it: production only
     * reaches {@code attackEntityFrom} when the suit gate has turned the player down, so a
     * {@code living_hurt} from {@code Vacuum} proves the atmosphere tick ran on THIS player, and the
     * empty drain log then says the missing chest never entered a decrement path.</p>
     */
    @RedWitness(member = "HazardExposure#applyTo", at = "if (row.damage() != null)", replacedBy = "if (Boolean.FALSE)",
            fails = "vacuum damage must apply to a bare-skinned player", on = "2026-10-18")
    @Test
    public void unsuitedPlayerInVacuumLosesNoAirAndTakesDamage() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            standOnOwnPlatformInSurvival();

            scenario().measuring("bare-skinned baseline: no chest, full health");
            assertEquals("bare-skinned baseline chest air must be -1", -1, readChestAir());
            double healthStart = health(bot().reportState());
            scenario().record("healthStart", healthStart);
            scenario().requireArranged("player must start at full health, got " + healthStart,
                    healthStart >= FULL_HEALTH);

            Events events = serverEvents();
            long mark = events.markInstrumented();
            long clientMark = clientEvents().mark();
            setDensityAndConfirm(0, false);

            scenario().asserting("vacuum damages the unprotected player, and drains no air");
            String hurts = events.awaitRecordWithField(mark, "living_hurt", "source", "Vacuum",
                    "vacuum damage must apply to a bare-skinned player", LINK_BUDGET_TICKS);

            String drains = events.since(mark, "suit_air_drained");
            assertEquals("a player with no chest must enter no decrement path at all — the damage"
                            + " above proves the atmosphere DID tick him, so this silence is about"
                            + " the missing chest. Drains since the flip: " + drains,
                    0, Events.typesOf(drains).size());

            double current = awaitClientHealthBelow(clientMark, healthStart,
                    "the client must be told the damage (he started at " + healthStart
                            + "); server damage: " + hurts,
                    LINK_BUDGET_TICKS);
            scenario().record("healthAfter", current);
            assertEquals("chestAir must remain -1 throughout — no chest = no decrement path",
                    -1, readChestAir());
        } finally {
            restoreDim(originalAir);
        }
    }

    // ── the vacuum itself, on the client ──────────────────────────────────────

    /**
     * From {@code OxygenSuitClientStateE2ETest}. Flips the overworld to a vacuum and observes —
     * through the client bridge — that {@code reportState().health} DROPS. That confirms the
     * server-side {@code AtmosphereVacuum} damage tick ({@code attackEntityFrom}) reaches and is
     * visible on the real Minecraft client, end to end.
     *
     * <p>Kept alongside {@link #unsuitedPlayerInVacuumLosesNoAirAndTakesDamage()}, which asserts the
     * same damage plus the no-chest decrement contract: this one is the narrower, older pin and the
     * one the suit tests cross-check themselves against.</p>
     */
    @RedWitness(member = "HazardExposure#applyTo", at = "if (row.damage() != null)", replacedBy = "if (Boolean.FALSE)",
            fails = "the vacuum must damage the player at all before the client can be shown it", on = "2026-10-18")
    @Test
    public void vacuumDamageReachesTheClient() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            standOnOwnPlatformInSurvival();

            scenario().measuring("the client's own health before the vacuum");
            double healthStart = health(bot().reportState());
            scenario().record("healthStart", healthStart);
            scenario().requireArranged("player should start at full health, got " + healthStart,
                    healthStart >= FULL_HEALTH);

            Events events = serverEvents();
            long mark = events.markInstrumented();
            long clientMark = clientEvents().mark();
            setDensityAndConfirm(0, false);

            scenario().asserting("the damage tick reaches the client's rendered health");
            // The narrow pin, as its two links. The server applied vacuum damage, and the client was
            // TOLD a lower health: read off the client's own record of the health packet rather than
            // sampled from what it renders now, so a drop cannot be missed between two samples and a
            // local prediction cannot stand in for a packet that never came.
            String hurts = events.awaitRecordWithField(mark, "living_hurt", "source", "Vacuum",
                    "the vacuum must damage the player at all before the client can be shown it",
                    LINK_BUDGET_TICKS);

            double current = awaitClientHealthBelow(clientMark, healthStart,
                    "vacuum damage never reached the client (he started at " + healthStart
                            + "); server damage: " + hurts,
                    LINK_BUDGET_TICKS);
            scenario().record("healthAfter", current);
        } finally {
            restoreDim(originalAir);
        }
    }

    /**
     * From {@code ItemSpaceChestSubInventoryDrainE2ETest}. Vacuum plus a full suit chest (an
     * oxygen-charged pressure tank in slot 0): the atmosphere {@code onTick} fires every 10 game
     * ticks and each fire drains 1 mB from the tank's FluidStack via
     * {@code ItemSpaceChest.decrementAir}. The player takes no damage — {@code isImmune} holds while
     * the chain does.
     *
     * <p>Same shape as the enchanted-route scenario: the drain is what proves the whole suit was
     * consulted (the chest is checked last), and only then does the silence in {@code living_hurt}
     * mean the suit held. The gate's own {@code immune:true} is not asserted, because that recorder
     * writes only on a CHANGE and an unbroken run of protection may produce no record at all.</p>
     */
    @Pins("INV-ATM-13")
    @RedWitness(verdict = "the drained tank on the client", member = "ItemSpaceChest#decrementAir", at = "fluidDrained = fluidItem.drain(amtDrained, true);",
            replacedBy = "fluidDrained = fluidItem.drain(amtDrained, false);",
            fails = "the drained tank must reach the client's chest slot", on = "2026-10-18")
    @RedWitness(verdict = "the suit pays", member = "ItemSpaceChest#protectsFrom",
            at = "boolean commitAndDecrement = commitProtection && ((IFillableArmor) StellurgyItems.itemSpaceSuit_Chest).decrementAir(stack, 1) > 0;",
            replacedBy = "boolean commitAndDecrement = commitProtection && ((IFillableArmor) StellurgyItems.itemSpaceSuit_Chest).getAirRemaining(stack) > 0;",
            fails = "the vacuum must drain the chest's pressure tank through the COMPONENT route", on = "2026-10-26")
    @Test
    public void vacuumDrainsOxygenFromChestSubInventoryTank() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            standOnOwnPlatformInSurvival();

            scenario().arranging("equip the suit chest with a full pressure tank");
            long equipMark = clientEvents().mark();
            String equip = arrange("stellurgytest player equip-space-chest 1000").raw();
            scenario().requireArranged("equip-space-chest must succeed: " + equip,
                    Reply.of(equip).ok());
            scenario().requireArranged("equip-space-chest must report oxygen filled in tank: "
                    + equip, (Reply.of(equip).integer("tankFilled") == FULL_TANK));
            assertEquals("baseline chestAir read via ItemAirUtils -> ItemSpaceChest.getAirRemaining"
                    + " -> sum of FluidStack amounts must equal 1000",
                    1000, readChestAirComponentRoute());
            // The CLIENT's copy too, before the drain is marked — see the enchanted-route scenario.
            int clientBefore = clientChestAirOnceSynced(equipMark, v -> v == 1000,
                    "the equipped tank must reach the client's chest slot before its drain is watched");
            scenario().requireArranged("the client must show the full tank before the drain is"
                    + " watched; client=" + clientBefore, clientBefore == 1000);

            double healthStart = health(bot().reportState());
            scenario().measuring("health before the vacuum window").record("healthStart", healthStart);
            Events events = serverEvents();
            long mark = events.markInstrumented();
            long drainClientMark = clientEvents().mark();
            setDensityAndConfirm(0, false);

            scenario().asserting("the tank drains through the component route and the suit holds");
            String drains = events.awaitRecordWithField(mark, "suit_air_drained", "route",
                    "component",
                    "the vacuum must drain the chest's pressure tank through the COMPONENT route —"
                            + " the chest is the last piece production consults, so this is also"
                            + " the proof the whole suit was asked", LINK_BUDGET_TICKS);

            String decisions = events.since(mark, "suit_immunity_decided");
            assertEquals("a full suit must never be judged unprotected while its tank has oxygen;"
                    + " decisions since the flip: " + decisions,
                    0, Events.countRecords(decisions, "immune", "false"));
            String hurts = events.since(mark, "living_hurt");
            assertEquals("a suited player must take no vacuum damage; what hurt him since the flip: "
                    + hurts, 0, Events.countRecords(hurts, "source", "Vacuum"));

            int clientAirAfter = clientChestAirOnceSynced(drainClientMark, v -> v >= 0 && v < 1000,
                    "the drained tank must reach the client's chest slot");
            int chestAirAfter = readChestAirComponentRoute();
            double healthAfter = health(bot().reportState());
            scenario().record("chestAirAfter", chestAirAfter).record("clientChestAir", clientAirAfter)
                    .record("healthAfter", healthAfter);

            // >= 0 as well as < 1000: the -1 this reader answers for an armour slot the client has
            // not been sent at all is below 1000 too, and would read as a drain it never saw.
            assertTrue("client-rendered chest state must reflect the drain; client=" + clientAirAfter
                    + " server=" + chestAirAfter, clientAirAfter >= 0 && clientAirAfter < FULL_TANK);
            assertTrue("chest air must decrease through the CHEST sub-inventory route in vacuum;"
                    + " before=1000 after=" + chestAirAfter + " drains=" + drains,
                    chestAirAfter < FULL_TANK);
            assertTrue("a full suit must keep isImmune=true while the tank has oxygen; healthStart="
                    + healthStart + " healthAfter=" + healthAfter, healthAfter >= healthStart);
        } finally {
            restoreDim(originalAir);
        }
    }

    // ── a zone that is still PRESSURISED but no longer breathable ─────────────

    /**
     * Builds a sealed room in this scenario's plot, seals it with a powered vent, overwrites the
     * zone's gas so it reads pressurised-but-stale, and stands the player inside it in survival.
     *
     * <p>The dimension around the room is left BREATHABLE on purpose. Every other scenario in this
     * class makes the whole dimension a vacuum, which would make "the player was hurt" true whether
     * or not the room ever became a zone at all. Here the only thing in the world that can hurt
     * anyone is the room's own air — so an arrangement that silently failed to build a zone surfaces
     * as the control below staying at full health, instead of as a false pass.</p>
     *
     * @return the vent's position as {@code dim x y z}, for the probes the scenario then runs
     */
    private String sealStaleZoneAndStandInIt() throws Exception {
        String at = buildSealedRoomWithVent();

        // Pressurised, and short of oxygen: the three partials still total one atmosphere, so this
        // is emphatically NOT the vacuum every other scenario here uses - it is a room whose air has
        // been breathed. 50 000 ppm sits below lifeSupportMinPartialO2's 160 000 ppm default.
        arrangeProbe("stellurgytest vent setair " + at
                + " " + ppm(790_000) + " " + ppm(50_000) + " " + ppm(160_000));

        String infoCommand = "stellurgytest vent info " + at;
        Reply info = read(infoCommand);
        scenario().record("ventInfo", info.toString());
        // What is asserted is the room's STATE, not the number that was written into it. The vent
        // holding the seal is powered and fuelled, so it is adding the oxygen it pays for the whole
        // time this room exists, and the composition sits a little above what setair asked for.
        // Pinning `"airO2":50000` as a literal made the arrangement fail the moment that started
        // working - and it was redundant anyway: `lowO2` IS the statement that the oxygen is below
        // what a person needs, derived from this very number, and the pressure says the room is not
        // a vacuum. The subject is "pressurised, and too thin to breathe"; these three say it.
        long o2 = info.longInteger("airO2");
        scenario().requireArranged("the room must actually BE a zone before anyone stands in it, and"
                + " it must read as pressurised-but-stale rather than as vacuum: " + info,
                o2 > 0 && info.longInteger("airPressure") == 100
                        && "lowO2".equals(info.text("blobAtmosphere")));

        standInTheRoomUnhurt();
        return at;
    }

    /**
     * The room itself: a sealed stone box in this scenario's plot with a powered, sealed vent in its
     * floor. What the air inside it then IS belongs to the caller - a stale zone and an overheated
     * one are the same room with different contents, and sharing the geometry is what keeps them
     * comparable.
     *
     * @return the vent's position as {@code dim x y z}, for the probes the scenario then runs
     */
    private String buildSealedRoomWithVent() throws Exception {
        int dim = plot().dim;
        int vx = plot().x(ROOM_DX), vy = ROOM_Y, vz = plot().z(ROOM_DZ);
        String at = dim + " " + vx + " " + vy + " " + vz;

        scenario().arranging("build a sealed room and seal it with a powered vent");
        arrangeProbe("stellurgytest fill " + dim + " " + (vx - 2) + " " + (vy - 1) + " " + (vz - 2)
                + " " + (vx + 2) + " " + vy + " " + (vz + 2) + " minecraft:stone");
        for (int yy = vy + 1; yy <= vy + 2; yy++) {
            arrangeProbe("stellurgytest fill " + dim + " " + (vx - 2) + " " + yy + " " + (vz - 2)
                    + " " + (vx + 2) + " " + yy + " " + (vz + 2) + " minecraft:stone");
            arrangeProbe("stellurgytest fill " + dim + " " + (vx - 1) + " " + yy + " " + (vz - 1)
                    + " " + (vx + 1) + " " + yy + " " + (vz + 1) + " minecraft:air");
        }
        arrangeProbe("stellurgytest fill " + dim + " " + (vx - 2) + " " + (vy + 3) + " " + (vz - 2)
                + " " + (vx + 2) + " " + (vy + 3) + " " + (vz + 2) + " minecraft:stone");

        Reply placed = arrangeProbe("stellurgytest place " + at + " stellurgy:oxygenVent");
        scenario().requireArranged("the vent must place: " + placed, placed.bool("placed"));
        arrangeProbe("stellurgytest energy inject " + at + " 1000000");
        arrangeProbe("stellurgytest fluid inject " + at + " oxygen 16000");
        act("stellurgytest tile force-tick " + at + " 1").requireOk("tick the vent once");
        arrangeProbe("stellurgytest vent reseal " + at);
        act("stellurgytest tile force-tick " + at + " 5").requireOk("let the resealed vent settle");
        return at;
    }

    /**
     * A probe that is a step of the arrangement, refused as one unless the verb reported {@code ok}.
     * A dropped reply cannot say the step did not happen, and the scenario would then measure a room
     * that was never built.
     */
    private Reply arrangeProbe(String command) throws Exception {
        Reply reply = arrange(command);
        scenario().requireArranged(command + " must report ok: " + reply, reply.ok());
        return reply;
    }

    /** Puts the player inside the sealed room, on its floor, at full health. */
    private void standInTheRoomUnhurt() throws Exception {
        int vx = plot().x(ROOM_DX), vy = ROOM_Y, vz = plot().z(ROOM_DZ);
        // Stand him in the room while still CREATIVE: creative short-circuits
        // AtmosphereNeedsSuit.isImmune, so the room cannot hurt him yet. Checking health in survival
        // instead measured the subject: the room bit once during the settling ticks and the
        // precondition read 19.0, i.e. this scenario refusing to run because its own contract had
        // already fired.
        // WHERE he stands is a link on the client applying the placement onto a floor it holds —
        // not a settle of ten ticks, which was a guess at how long that takes on this box.
        standOnFloorTheClientHolds(vx + 0.5, vy + 1, vz + 0.5, 0f, 0f,
                "the player must be standing on the sealed room's floor before the window opens");

        // A creative player takes no fall or suffocation damage, so this cannot catch a bad
        // arrival — that is the placement link's job. What it catches is a player who comes into
        // this scenario already hurt from an earlier one on the same client, with regeneration off.
        double health = health(bot().reportState());
        scenario().record("healthInRoom", health);
        scenario().requireArranged("the player must be at full health INSIDE the sealed room before"
                + " the window opens; client health=" + health, health >= 20.0);
    }

    /**
     * Closes the arrangement: survival LAST, with no settling tick after it, so the damage window
     * starts where the scenario says it does and not a second earlier.
     */
    private double openSurvivalWindow() throws Exception {
        arrange("gamerule naturalRegeneration false");
        arrange("gamemode survival @a");
        double health = health(bot().reportState());
        scenario().record("healthAtWindowOpen", health);
        return health;
    }

    // ── a zone that is breathable and far too HOT ─────────────────────────────

    /**
     * The first rung of the thermal failure ladder, on a real client: a compartment whose air has
     * been driven past the crew threshold hurts the person standing in it.
     *
     * <p>The room's air is <b>breathable</b> throughout - the same one atmosphere with the same
     * oxygen - so nothing here can be confused with this class's other hazards. The only thing that
     * changes between the control and the subject is the temperature of that air.</p>
     *
     * <p>The control leg is what makes the subject a measurement rather than a coincidence: the
     * player stands in the very same sealed room at cabin temperature, in survival, with
     * regeneration off, and must come out of it untouched. Without it, "his health fell" is also
     * what suffocating in a badly built box looks like.</p>
     *
     * Pins INV-HEAT-24 (The rung reaches a real person).
     */
    @Pins("INV-HEAT-24")
    @LegacyWitness(prose = "(kept as prose: the break now reddens an earlier verdict — with the heat row dropped"
            + " the room deals no heat damage, and \"the overheated room must itself deal him heat damage\" fails"
            + " first (logs/fix-tests/w3-replay-14.log); the client-health link behind it is vanilla's health sync,"
            + " which no line of ours decides) HURTS — {@code AtmosphereHazards#byAtmosphere} at"
            + " {@code put(table, Atmosphere.VERYHOT, HEAT);} dropping the heat row: \"a compartment past the crew"
            + " threshold must hurt the person in it … no `client_health_updated` below 20.0\", 2026-09-30.")
    @RedWitness(verdict = "heat itself", member = "HazardExposure#applyTo", at = "if (row.damage() != null)",
            replacedBy = "if (row.damage() != null && !row.ignites())",
            fails = "the overheated room must itself deal him heat damage", on = "2026-10-18")
    @LegacyWitness(prose = "(kept as prose: the break is in a field initializer, which the replay cannot address)"
            + " 2026-09-30. CONTROL — {@code PressurizedAir}"
            + " made a ticking, unbreathable atmosphere (the {@code Atmosphere#PRESSURIZEDAIR} at {@code new Atmosphere(false, true, true, \"PressurizedAir\")} constant) that"
            + " raises the heat row (the row {@code AtmosphereHazards#byAtmosphere} at"
            + " {@code put(table, Atmosphere.VERYHOT, HEAT);} names): \"control leg: the room itself must"
            + " not hurt him while it is at cabin temperature … start=20.0 after=16.0\".")
    @Test
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(80);",
            why = "the interval is how long the room at cabin temperature had to hurt.")
    public void overheatedZoneAirHurtsAnUnsuitedCrewman() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            setDensityAndConfirm(100, true);
            int veryHot = configInt("shipHeatCrewVeryHotKelvin");
            int ambient = configInt("shipHeatAmbientKelvin");
            scenario().requireArranged("the crew rung must be switched on, and the cabin must start"
                    + " below it, or this scenario asks nothing: rung=" + veryHot
                    + " ambient=" + ambient, veryHot > 0 && ambient < veryHot);

            String at = buildSealedRoomWithVent();
            setRoomAir(at, ambient * 1000);
            String cabin = atmosphereInRoom();
            scenario().requireArranged("premise: a breathable room at cabin temperature must be an"
                    + " ordinary room: " + cabin, "PressurizedAir".equals(cabin));
            standInTheRoomUnhurt();
            arrange("stellurgytest player clear-armor");

            scenario().measuring("health in the same room while it is merely warm");
            double healthStart = openSurvivalWindow();
            advanceServerAndClient(80);
            double healthCold = health(bot().reportState());
            scenario().record("healthAfterControlWindow", healthCold);
            assertTrue("control leg: the room itself must not hurt him while it is at cabin"
                    + " temperature, or the drop below would be about the box and not the heat;"
                    + " start=" + healthStart + " after=" + healthCold, healthCold >= healthStart);

            scenario().arranging("drive the same room's air past the crew threshold");
            // Who the room is about to hurt, by name, so the damage wait below is about THIS player.
            Reply standing = Reply.of(read("stellurgytest atmosphere for-player").raw());
            scenario().requireArranged("the server must name the player standing in the room: "
                    + standing, standing.ok());
            String who = standing.text("player");
            // Marked BEFORE the stimulus, so the waits below are about the damage THIS heating caused
            // and cannot be satisfied by anything the control leg already recorded.
            Events serverEvents = serverEvents();
            long hotDamageMark = serverEvents.markInstrumented();
            long hotMark = clientEvents().mark();
            setRoomAir(at, (veryHot + 10) * 1000);
            String hostile = atmosphereInRoom();
            scenario().record("atmosphereWhenHot", hostile);
            scenario().requireArranged("the overheated room must present a hostile atmosphere before"
                    + " anyone can be hurt by it: " + hostile, "VeryHot".equals(hostile));

            scenario().asserting("an overheated compartment hurts the crew standing in it");
            // THE HEAT ITSELF, by its damage source. The heat row also sets him alight, and the fire
            // hurts him on its own, so the client's health falling below cannot say the heat did it —
            // a row that ignited him and dealt nothing would pass that link. `living_hurt` is the
            // server's LivingHurtEvent, fired only for a hit that got past the invulnerability window,
            // and it names the damage source, so this is the row's own hit, landed.
            String heatHit = serverEvents.awaitRecordWithFields(hotDamageMark, "living_hurt",
                    "the overheated room must itself deal him heat damage — not only set him alight",
                    LINK_BUDGET_TICKS, "who", who, "source", "Heat");
            scenario().record("heatDamage", heatHit);
            double healthHot = awaitClientHealthBelow(hotMark, healthCold,
                    "a compartment past the crew threshold must hurt the person in it - the room IS"
                            + " the hazard, and the CLIENT must be told the damage rather than the"
                            + " server merely holding it (he was on " + healthCold + " while the"
                            + " same room was merely warm)",
                    LINK_BUDGET_TICKS);
            scenario().record("healthAfterHeating", healthHot);
        } finally {
            restoreDim(originalAir);
        }
    }

    /** Overwrites the room's air: breathable sea-level gas at a stated temperature, in milliK. */
    private void setRoomAir(String at, int milliK) throws Exception {
        arrangeProbe("stellurgytest vent setair " + at
                + " " + ppm(790_000) + " " + ppm(210_000) + " 0 " + milliK);
    }

    /** What a person standing in the room breathes, as the handler publishes it. */
    private String atmosphereInRoom() throws Exception {
        String resp = read("stellurgytest atmosphere get " + plot().dim + " " + plot().x(ROOM_DX) + " "
                + (ROOM_Y + 1) + " " + plot().z(ROOM_DZ)).raw();
        Reply reply = Reply.of(resp);
        assertTrue("no atmosphere type in: " + resp, reply.has("type"));
        return reply.text("type");
    }

    /** A tuned threshold read off the server, so no assertion here restates one. */
    private int configInt(String key) throws Exception {
        String resp = read("stellurgytest config get " + key).raw();
        Reply reply = Reply.of(resp);
        scenario().requireArranged("config get " + key + " failed: " + resp, reply.ok());
        assertTrue("no value in: " + resp, reply.has("value"));
        return reply.integer("value");
    }

    /**
     * The control, and the reason the scenario below means anything: a room whose oxygen has fallen
     * under the breathable floor hurts someone standing in it with no suit.
     *
     * <p>This is the half of the suit-fallback contract that is NOT a breach. A breach is already
     * covered by this class's vacuum scenarios; this is the other failure the life-support design
     * names — regeneration not keeping up, leaving a room still full of gas and still lethal.</p>
     *
     * <p>Not asserted: a closing comparison of his health against the start, because the wait above
     * already requires a client health below the start, so the comparison could not go red on its
     * own.</p>
     */
    @dev.stannismod.stellurgy.test.contract.NotYetRed(prose = "HazardExposure#applyTo at `if (row.damage() != null)` ->"
            + " `if (Boolean.FALSE)` (no row deals damage), then Poisoning#tick at `double index = air == null ? 0.0D :"
            + " air.toxicIndex();` -> `double index = 0.0D;` (nothing poisons) — green under both"
            + " (logs/fix-tests/w3-replay-14.log, -15.log), 2026-10-19: the stale room hurts him by each path alone,"
            + " so one break per run cannot take the verdict.")
    @Test
    public void staleZoneAirHurtsAnUnsuitedPlayer() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            setDensityAndConfirm(100, true);
            String at = sealStaleZoneAndStandInIt();
            arrange("stellurgytest player clear-armor");

            scenario().measuring("health before the stale-air window");
            // Marked before the window opens: the claim is about damage taken IN it, and a mark
            // taken afterwards would accept a record from the arrangement.
            long staleMark = clientEvents().mark();
            double healthStart = openSurvivalWindow();

            scenario().asserting("stale zone air damages an unsuited player");
            double healthAfter = awaitClientHealthBelow(staleMark, healthStart,
                    "a pressurised room below the breathable oxygen floor must hurt an unsuited"
                            + " player, and the CLIENT must be told it (he started at "
                            + healthStart + ")",
                    LINK_BUDGET_TICKS);
            scenario().record("healthAfter", healthAfter)
                    .record("ventInfoAfter", read("stellurgytest vent info " + at).raw());
        } finally {
            restoreDim(originalAir);
        }
    }

    /**
     * The suit fallback, on the case that is not a breach: the suit is a personal contour ON TOP of
     * the zone air, so in a room life support can no longer keep breathable the crew breathe from
     * the suit — and pay for it.
     *
     * <p>Both halves are asserted because either alone is satisfiable by a broken system: unchanged
     * health alone is what a room that never went stale looks like (which is what the control above
     * rules out), and a falling air buffer alone is what a suit draining without protecting anybody
     * looks like.</p>
     */
    @dev.stannismod.stellurgy.test.contract.NotYetRed(prose = "the drain verdict (\"the stale air must reach the suit's"
            + " buffer\"): AtmosphereHazards#byAtmosphere at `put(table, Atmosphere.LOWOXYGEN, THIN_AIR);` dropped, then"
            + " at `put(table, Atmosphere.NOO2, SUFFOCATION);` dropped — green under both"
            + " (logs/fix-tests/w3-replay-14.log, -15.log), 2026-10-19: the suit is drained by another row the stale"
            + " room raises.")
    @RedWitness(verdict = "no refusal", member = "ItemAirWrapper#protectsFrom",
            at = "return commitProtection ? decrementAir(stack, 1) == 1 : getAirRemaining(stack) > 0;",
            replacedBy = "{ if (commitProtection) decrementAir(stack, 1); return false; }",
            fails = "the suit must protect its wearer from stale zone air", on = "2026-10-18")
    @RedWitness(verdict = "pays", member = "ItemAirUtils#decrementAir", at = "nbt.setInteger(\"air\", newAmt);", replacedBy = "",
            fails = "and it must PAY for that protection", on = "2026-10-18")
    @LegacyWitness(prose = "(kept as prose: the replay's locator takes the comment \"Calls onTick(EntityLiving"
            + " base)\" in Atmosphere for the member's declaration) 2026-09-30. NO HEALTH — {@code Atmosphere#onTick} at"
            + " {@code if (dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.isImmune(exposure, player))} applying the"
            + " exposure even to a protected player: \"and no health may have been spent on it;"
            + " healthStart=20.0 healthAfter=19.0\".")
    @Test
    public void staleZoneAirDrainsTheSuitAndNotTheCrew() throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        try {
            setDensityAndConfirm(100, true);
            sealStaleZoneAndStandInIt();

            scenario().arranging("equip an air-carrying suit");
            arrangeProbe("stellurgytest player equip-airsuit 1000");
            assertEquals("the suit must start full so any fall belongs to this window",
                    1000, readChestAir());

            // Survival only once the suit is on: an unprotected settling tick here would spend the
            // wearer's health on the very hazard this scenario claims the suit covers.
            // Both marks BEFORE survival begins: in creative the hazard path never asks the suit, so
            // the first payment can only come after this point, and a mark taken later could miss it.
            Events events = serverEvents();
            long mark = events.markInstrumented();
            long clientMark = clientEvents().mark();
            scenario().measuring("health and suit air before the stale-air window");
            double healthStart = openSurvivalWindow();

            scenario().asserting("the suit covers the stale zone, and spends air doing it");
            // A LINK, not a budget: the suit paying is a record production publishes
            // (`suit_air_drained`, route "enchanted" for this suit — the chest's own buffer), and the
            // hazard path only spends inside its once-a-second gate, so a fixed wait was a guess at
            // how many of those gates a box of this speed would fit in.
            String drains = events.awaitRecordWithField(mark, "suit_air_drained", "route", "enchanted",
                    "the stale air must reach the suit's buffer — a drain is the proof the hazard path"
                            + " asked the suit at all", LINK_BUDGET_TICKS);

            // The suit HELD while it paid: the gate never recorded a refusal. The decision recorder
            // is edge-only, so the claim is the ABSENCE of `immune:false` in a window the drain above
            // proves was watched.
            String decisions = events.since(mark, "suit_immunity_decided");
            assertEquals("the suit must protect its wearer from stale zone air; decisions since the"
                            + " window opened: " + decisions + " | drains: " + drains,
                    0, Events.countRecords(decisions, "immune", "false"));

            int chestAirAfter = readChestAir();
            double healthAfter = health(bot().reportState());
            scenario().record("chestAirAfter", chestAirAfter).record("healthAfter", healthAfter);
            assertTrue("and no health may have been spent on it; healthStart=" + healthStart
                    + " healthAfter=" + healthAfter, healthAfter >= healthStart);
            assertTrue("and it must PAY for that protection — a fallback that costs nothing is not a"
                    + " fallback; before=1000 after=" + chestAirAfter, chestAirAfter < 1000);
            int clientAirAfter = clientChestAirOnceSynced(clientMark, v -> v < 1000,
                    "the client must render the drained suit, not a stale full one");
            scenario().record("clientChestAir", clientAirAfter);
            assertTrue("the client must render the drained suit, not a stale full one; client="
                    + clientAirAfter, clientAirAfter < 1000);
        } finally {
            restoreDim(originalAir);
        }
    }

    // ── poisoned air ──────────────────────────────────────────────────────────

    /**
     * Game ticks between two poison ticks — production's {@code Poisoning#TICKS_PER_SECOND} at
     * {@code 20}, private there, restated here: the dose advances once a vanilla second.
     */
    private static final int POISON_TICK_PERIOD = 20;
    /**
     * How many poison ticks the suited player breathes the poison for, counted in the records
     * themselves: six, so five seconds of exposure lie between the first and the last. A chosen
     * exposure, not a measurement — long enough that a dose let through would reach twenty
     * limit-seconds at a toxic index of four. Counted, not timed: the records come from SERVER ticks,
     * and a window timed in client ticks would end before the last of them on a slow box.
     */
    private static final int SUITED_POISON_TICKS = 6;
    /**
     * How many poison ticks the unsuited control breathes it for, again counted in its own records:
     * three. At a toxic index of four the dose entering the third is eight limit-seconds, under the
     * thirty from which a dose injures — see the method's javadoc for why the control must stop short
     * of harm.
     */
    private static final int CONTROL_POISON_TICKS = 3;

    /**
     * A whole sealed suit breathing from its own tank keeps poisoned air out: a player wearing one in
     * air past its toxic limit takes in no dose, second after second, while the same air starts dosing
     * him the moment he takes it off.
     *
     * <p>The subject is the gate {@code Poisoning#tick} asks — {@code AtmosphereHazards#isImmune} for
     * the poison exposure, which wants all four pieces and a supply — and what the dose does while it
     * answers. Read on {@code poison_breathed}, written where that question is asked, so each record is
     * itself the proof that the player breathed poison that second.</p>
     *
     * <p>The suited window comes FIRST and the unsuited control second, and the control is SHORT: a dose
     * outlives the air (half-life five minutes) and injures from thirty limit-seconds on, so a control
     * run to the point of harm would go on hurting the shared client's player for half a minute of
     * clean air. The harm itself is pinned on the server ({@code server/PoisonedAirTest}).</p>
     *
     * <p>What it does not see: a mask alone (ruled insufficient; not pinned here), a tank running dry
     * mid-window, and poison inside a sealed zone rather than in a planet's open air.</p>
     */
    @RedWitness(verdict = "kept out", member = "Poisoning#tick", at = "index = 0.0D;", replacedBy = "index = index + 0.0D;",
            fails = "a whole sealed suit with a supply must keep poisoned air out", on = "2026-10-18")
    @RedWitness(verdict = "breathing it", member = "Poisoning#tick",
            at = "double index = air == null ? 0.0D : air.toxicIndex();", replacedBy = "double index = 0.0D;",
            fails = "a player standing in poisoned air must be breathing it", on = "2026-10-18")
    @RedWitness(verdict = "control exposed", member = "AtmosphereHazards#immune", at = "if (exposure.isEmpty())",
            replacedBy = "if (Boolean.TRUE)", fails = "CONTROL: the same air must judge him exposed", on = "2026-10-18")
    @RedWitness(verdict = "control rises", member = "Poisoning#nextDose", at = "return dose + toxicIndex;",
            replacedBy = "return dose;", fails = "the dose he carries must climb second by second", on = "2026-10-18")
    @NotYetRed(prose = "NOT YET for the INSTRUMENT RAN verdict ({@code Events.assertInstrumentRan} on"
            + " {@code poison_events}). Attempted as {@code Poisoning#tick} at"
            + " {@code double index = air == null ? 0.0D : air.toxicIndex();} made to answer zero, which keeps the"
            + " observation point from ever executing: the run stops at the BREATHING IT wait above, on the same"
            + " records, before this line is reached — so this verdict cannot be the first red of any inversion"
            + " that silences the point.")
    @Test
    public void aSealedSuitKeepsPoisonedAirOut() throws Exception {
        int dim = plot().dim;
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), dim);
        try {
            standOnOwnPlatformInSurvival();
            Reply suit = arrangeProbe("stellurgytest player equip-space-chest");
            String who = suit.text("player");
            scenario().requireArranged("the suit's tank must hold oxygen, or the gate would refuse for want"
                    + " of a supply rather than decide on protection: " + suit, suit.integer("chestAir") > 0);

            long mark = serverEvents().markInstrumented();
            // Four times carbon monoxide's own limit (`Gas#hazardThreshold`, production's), put into the
            // planet's open air: a toxic index of four from this gas alone, whatever else the air holds.
            // Four is a choice — clear of the index of one at which a dose starts, and small enough that
            // the control's three seconds stay under the thirty limit-seconds at which a dose injures.
            Gas poison = GasRegistry.CARBON_MONOXIDE;
            arrangeProbe("stellurgytest planet add-gas " + dim + " " + poison.name() + " "
                    + 4L * poison.hazardThreshold());
            String at = dim + " " + plot().x(STAND_DX) + " " + (PAD_Y + 1) + " " + plot().z(STAND_DZ);
            Reply air = Reply.of("stellurgytest atmosphere get " + at, read("stellurgytest atmosphere get " + at).raw());
            scenario().requireArranged("the air where he stands must be poisonous before the window means"
                            + " anything: " + air,
                    air.has("statements") && Arrays.asList(air.textArray("statements")).contains("TOXIC"));

            scenario().measuring("stand suited in the poisoned air");
            // The window IS the exposure, and it closes on the records: it ends when the poison tick has
            // asked the suit gate about him SUITED_POISON_TICKS times — or at the FIRST second it judged
            // him exposed, so a suit that has stopped protecting doses him for one second rather than for
            // the whole window, and cannot carry the shared player to a harmful dose.
            String suited = serverEvents().awaitMatching(mark, "poison_breathed",
                    reply -> Events.recordsWhere(reply, "who", who).size() >= SUITED_POISON_TICKS
                            || !Events.recordsWhereAll(reply, "who", who, "immune", "false").isEmpty(),
                    SUITED_POISON_TICKS + " records carrying who = " + who + ", or one judging him exposed",
                    "a player standing in poisoned air must be breathing it — the poison tick must reach"
                            + " the suit gate for him once a second", LINK_BUDGET_TICKS
                            + SUITED_POISON_TICKS * POISON_TICK_PERIOD);
            Events.assertInstrumentRan(suited, "poison_events", "the suit kept the poison out");
            List<String> suitedSeconds = Events.recordsWhere(suited, "who", who);
            int exposed = Events.recordsWhereAll(suited, "who", who, "immune", "false").size();
            double largestRise = largestRise(dosesOf(suited, who));
            scenario().record("suitedSeconds", suitedSeconds.size()).record("suitedLargestRise", largestRise);
            // The dose he carried may be anything a scenario before this one left on the shared player;
            // what a sealed suit decides is that nothing more gets IN, so the dose never rises.
            assertEquals("a whole sealed suit with a supply must keep poisoned air out: no second judged him"
                    + " exposed, and the dose he carried never rose; " + suited,
                    "exposed=0 largestRise=0.0", "exposed=" + exposed + " largestRise=" + largestRise);

            scenario().measuring("take the suit off in the same air");
            long controlMark = serverEvents().mark();
            arrangeProbe("stellurgytest player clear-armor");
            String control = serverEvents().awaitMatching(controlMark, "poison_breathed",
                    reply -> Events.recordsWhereAll(reply, "who", who, "immune", "false").size()
                            >= CONTROL_POISON_TICKS,
                    CONTROL_POISON_TICKS + " records carrying who = " + who + " and immune = false",
                    "CONTROL: the same air must judge him exposed, second after second, once the suit is"
                            + " off", LINK_BUDGET_TICKS + CONTROL_POISON_TICKS * POISON_TICK_PERIOD);
            List<Double> doses = dosesOf(Events.recordsWhereAll(control, "who", who, "immune", "false"));
            scenario().record("controlDoses", doses);
            assertTrue("CONTROL: unsuited in the same air, the dose he carries must climb second by second,"
                    + " or the suited window above could not have shown a dose at all; doses=" + doses
                    + " | " + control, climbsEverySecond(doses));
        } finally {
            restoreDim(originalAir);
        }
    }

    /**
     * How many poison ticks each half of the partial-suit scenario lasts, counted in its own records:
     * three, as for the control above, and for the same reason — the exposed half must stop short of
     * the thirty limit-seconds at which a dose injures.
     */
    private static final int PARTIAL_SUIT_POISON_TICKS = 3;

    /**
     * A helmet and a chest with a full tank are not enough against poison: only the WHOLE suit keeps it
     * out (ruled 2026-10-04 — "the whole suit only", against a mask stopping it). Without legs and boots
     * the same air judges the player exposed and doses him; with them put back, it judges him protected
     * and his dose no longer rises.
     *
     * <p>The subject is {@code AtmosphereHazards#isImmune} answering for the poison exposure, which
     * needs the full suit, asked by {@code Poisoning#tick}; read on {@code poison_breathed}, whose
     * {@code worn} field names the pieces each answer was given about, so the arrangement is checked on
     * the very records the verdict reads.</p>
     *
     * <p>What it does not see: any other partial set (helmet alone, chest alone — the gate is all or
     * nothing, and the head-and-chest case is the one a mask would be), and the suit's tank running
     * dry.</p>
     */
    @Pins({"CON-C21-08", "INV-ATM-05"})
    @RedWitness(verdict = "partial exposed", member = "AtmosphereHazards#immune", at = "if (exposure.needsFullSuit()",
            replacedBy = "if (Boolean.FALSE", fails = "a helmet and a chest with a supply must NOT keep poisoned air out", on = "2026-10-26")
    @RedWitness(verdict = "partial rises", member = "Poisoning#nextDose", at = "return dose + toxicIndex;",
            replacedBy = "return dose;", fails = "and the poison must get in", on = "2026-10-18")
    @RedWitness(verdict = "whole protected", member = "AtmosphereHazards#immune",
            at = "return protects(exposure, entity, EntityEquipmentSlot.HEAD, commit)"
                    + " && protects(exposure, entity, EntityEquipmentSlot.CHEST, commit);",
            replacedBy = "return false;",
            fails = "CONTROL: the same air must judge him protected once the whole suit is on", on = "2026-10-18")
    @RedWitness(verdict = "whole kept out", member = "Poisoning#tick", at = "index = 0.0D;", replacedBy = "index = index + 0.0D;",
            fails = "CONTROL: in the whole suit nothing more gets in", on = "2026-10-18")
    @NotYetRed(prose = "NOT YET for the INSTRUMENT RAN verdict ({@code Events.assertInstrumentRan} on"
            + " {@code poison_events}). Attempted as {@code Poisoning#tick} at"
            + " {@code double index = air == null ? 0.0D : air.toxicIndex();} made to answer zero: the run stops at"
            + " the PARTIAL EXPOSED wait on the same records before this line is reached.")
    @Test
    public void aHelmetAndTankWithoutTheRestOfTheSuitDoNotKeepPoisonedAirOut() throws Exception {
        int dim = plot().dim;
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), dim);
        try {
            standOnOwnPlatformInSurvival();
            Reply suit = arrangeProbe("stellurgytest player equip-space-chest");
            String who = suit.text("player");
            scenario().requireArranged("the suit's tank must hold oxygen, or the gate would refuse for want"
                    + " of a supply rather than for the missing pieces: " + suit, suit.integer("chestAir") > 0);
            arrange("replaceitem entity @a slot.armor.legs minecraft:air");
            arrange("replaceitem entity @a slot.armor.feet minecraft:air");

            long mark = serverEvents().markInstrumented();
            // The same poisoning as the whole-suit scenario above, for the same reasons: carbon monoxide at
            // four times its own limit (`Gas#hazardThreshold`), a toxic index of four.
            Gas poison = GasRegistry.CARBON_MONOXIDE;
            arrangeProbe("stellurgytest planet add-gas " + dim + " " + poison.name() + " "
                    + 4L * poison.hazardThreshold());

            scenario().measuring("breathe it in a helmet and a chest alone");
            String partial = serverEvents().awaitMatching(mark, "poison_breathed",
                    reply -> Events.recordsWhereAll(reply, "who", who, "immune", "false").size()
                            >= PARTIAL_SUIT_POISON_TICKS,
                    PARTIAL_SUIT_POISON_TICKS + " records carrying who = " + who + " and immune = false",
                    "a helmet and a chest with a supply must NOT keep poisoned air out — the gate must judge"
                            + " him exposed, second after second", LINK_BUDGET_TICKS
                            + PARTIAL_SUIT_POISON_TICKS * POISON_TICK_PERIOD);
            Events.assertInstrumentRan(partial, "poison_events", "a partial suit let the poison in");
            List<String> exposedSeconds = Events.recordsWhereAll(partial, "who", who, "immune", "false");
            scenario().requireArranged("every exposed second must have been judged about a helmet and a chest"
                    + " and nothing else, or the subject is a different set of pieces: " + partial,
                    Events.recordsWhereAll(partial, "who", who, "immune", "false", "worn", "CHEST+HEAD").size()
                            == exposedSeconds.size());
            List<Double> partialDoses = dosesOf(exposedSeconds);
            scenario().record("partialDoses", partialDoses);
            assertTrue("and the poison must get in: the dose must climb second by second; doses=" + partialDoses
                    + " | " + partial, climbsEverySecond(partialDoses));

            scenario().measuring("put the whole suit back on");
            long wholeMark = serverEvents().mark();
            arrangeProbe("stellurgytest player equip-space-chest");
            // Closes on the protected records, or at the FIRST second the whole suit was judged exposed: a
            // suit that has stopped protecting must not keep a player who already carries a dose in the
            // poison for the whole budget — measured 2026-10-04 under exactly that inversion, it killed the
            // shared client's player and failed the next scenario on his death.
            String whole = serverEvents().awaitMatching(wholeMark, "poison_breathed",
                    reply -> Events.recordsWhereAll(reply, "who", who, "immune", "true",
                            "worn", "FEET+LEGS+CHEST+HEAD").size() >= PARTIAL_SUIT_POISON_TICKS
                            || !Events.recordsWhereAll(reply, "who", who, "immune", "false",
                            "worn", "FEET+LEGS+CHEST+HEAD").isEmpty(),
                    PARTIAL_SUIT_POISON_TICKS + " records carrying who = " + who
                            + ", immune = true and worn = FEET+LEGS+CHEST+HEAD, or one in the whole suit"
                            + " judging him exposed",
                    "the whole suit on, the poison tick must keep asking the suit gate about him",
                    LINK_BUDGET_TICKS + PARTIAL_SUIT_POISON_TICKS * POISON_TICK_PERIOD);
            List<String> wholeSeconds = Events.recordsWhereAll(whole, "who", who, "worn", "FEET+LEGS+CHEST+HEAD");
            List<String> protectedSeconds = Events.recordsWhereAll(whole, "who", who, "immune", "true",
                    "worn", "FEET+LEGS+CHEST+HEAD");
            assertEquals("CONTROL: the same air must judge him protected once the whole suit is on — every"
                    + " second in it; " + whole, wholeSeconds.size(), protectedSeconds.size());
            List<Double> wholeDoses = dosesOf(protectedSeconds);
            scenario().record("wholeDoses", wholeDoses);
            assertEquals("CONTROL: in the whole suit nothing more gets in — the dose he carried in must not"
                    + " rise; doses=" + wholeDoses + " | " + whole, 0.0D, largestRise(wholeDoses), 0.0D);
        } finally {
            restoreDim(originalAir);
        }
    }

    /** The {@code dose} of each of {@code who}'s poison records in {@code reply}, in order. */
    private static List<Double> dosesOf(String reply, String who) {
        return dosesOf(Events.recordsWhere(reply, "who", who));
    }

    /** The {@code dose} each of these poison records carried, in order. */
    private static List<Double> dosesOf(List<String> records) {
        List<Double> doses = new ArrayList<>();
        for (String record : records) {
            doses.add(Events.number(record, "dose"));
        }
        return doses;
    }

    /** The largest step up between consecutive doses — zero when the dose never rose. */
    private static double largestRise(List<Double> doses) {
        double largest = 0.0D;
        for (int i = 1; i < doses.size(); i++) {
            largest = Math.max(largest, doses.get(i) - doses.get(i - 1));
        }
        return largest;
    }

    /** Whether the doses rose at every step, over at least two of them. */
    private static boolean climbsEverySecond(List<Double> doses) {
        boolean climbs = doses.size() >= 2;
        for (int i = 1; i < doses.size(); i++) {
            climbs &= doses.get(i) > doses.get(i - 1);
        }
        return climbs;
    }

    // ── breathingRequiresO2 off: a suit still seals, and breathes nothing ─────────────────────────

    /**
     * With {@code breathingRequiresO2} off, a player in a whole enchanted suit in vacuum is judged
     * protected and his chest spends no air; with it back on, the same chest drains.
     */
    @Pins("MECH-ATM-35")
    @RedWitness(verdict = "off", member = "ItemAirWrapper#protectsFrom",
            at = "dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().breathingRequiresO2",
            replacedBy = "true",
            fails = "with breathing not needing oxygen a suit in vacuum must spend no air and still keep him whole",
            on = "2026-10-07")
    @RedWitness(verdict = "on", member = "ItemAirWrapper#protectsFrom",
            at = "(dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().breathingRequiresO2"
                    + " || needsSuppliedOxygen)",
            replacedBy = "false", fails = "the same chest must drain once breathing needs oxygen",
            on = "2026-10-07")
    @Test
    public void withBreathingNotNeedingOxygenAnEnchantedSuitInVacuumSpendsNoAir() throws Exception {
        // R11-OK: ItemAirUtils.ItemAirWrapper#protectsFrom deciding whether the chest spends air;
        // the assertions are in the shared chain below.
        suitInVacuumSpendsNoAirWhileBreathingNeedsNone(false, "enchanted");
    }

    /**
     * The same with the Stellurgy chest, whose air is the oxygen in its pressure tank: protected, and
     * not one unit of the tank spent until breathing needs oxygen again.
     */
    @Pins({"MECH-ATM-35", "INV-ATM-13"})
    @RedWitness(verdict = "free where no supply is asked", member = "ItemSpaceChest#protectsFrom",
            at = "if (!needsSuppliedOxygen) return true;", replacedBy = "if (Boolean.FALSE) return true;",
            fails = "with breathing not needing oxygen a suit in vacuum must spend no air and still keep him whole",
            on = "2026-10-26")
    @RedWitness(verdict = "off", member = "HazardExposure#withoutOxygenNeed",
            at = "return new HazardExposure(kept, false);", replacedBy = "return new HazardExposure(kept, true);",
            fails = "with breathing not needing oxygen a suit in vacuum must spend no air and still keep him whole",
            on = "2026-10-06")
    @RedWitness(verdict = "on", member = "HazardExposure#needsSuppliedOxygen()",
            at = "return needsSuppliedOxygen;", replacedBy = "return false;",
            fails = "the same chest must drain once breathing needs oxygen", on = "2026-10-06")
    @Test
    public void withBreathingNotNeedingOxygenASpaceSuitChestInVacuumSpendsNoAir() throws Exception {
        // R11-OK: AtmosphereHazards#asConfigured asking no suit to supply oxygen, which is what
        // ItemSpaceChest#protectsFrom spends its tank on; the assertions are in the shared chain below.
        suitInVacuumSpendsNoAirWhileBreathingNeedsNone(true, "component");
    }

    /**
     * The chain both scenarios walk.
     *
     * <p>The gate records a verdict only when it CHANGES, and the player is shared with every other
     * scenario here, so a verdict left by an earlier one would make this one's silent. So the chain
     * makes the gate change its mind on purpose: the player first stands in the vacuum UNSUITED and is
     * judged unprotected, then puts the suit on and is judged protected — that second record is the
     * link that says the atmosphere tick asked his suit, in this scenario. He is healed of the first
     * half's damage, and then comes a window of atmosphere ticks in which the suit must spend nothing
     * and he must not be hurt. Last, breathing is made to need oxygen and the chest's own drain record
     * is waited for, the half that shows the window could have seen a drain.</p>
     *
     * @param spaceChest {@code true} to put the Stellurgy chest in the chest slot of the enchanted suit
     * @param route      the {@code suit_air_drained} route that chest drains through
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(ABSENCE_WINDOW_TICKS);",
            why = "a drain that did not happen publishes nothing; the window is atmosphere ticks of vacuum after"
                    + " the gate's suited verdict, read on the drain records, the chest and the health at its end,"
                    + " and the drain half after it is what shows a drain would have been seen.")
    private void suitInVacuumSpendsNoAirWhileBreathingNeedsNone(boolean spaceChest, String route)
            throws Exception {
        PlanetAir originalAir = PlanetAir.snapshot(c -> read(c).raw(), plot().dim);
        String found = arrangeProbe("stellurgytest config set breathingRequiresO2 false").reported("oldValue");
        try {
            standOnOwnPlatformInSurvival();
            Events events = serverEvents();
            long unsuitedMark = events.markInstrumented();
            setDensityAndConfirm(0, false);
            events.awaitRecordWithFields(unsuitedMark, "suit_immunity_decided",
                    "unsuited in the vacuum the player must be judged unprotected — vacuum is not about"
                            + " breathing", LINK_BUDGET_TICKS, "immune", "false", "creative", "false");

            // The mark comes before the suit goes on: every unit the suit spends from here, the
            // gate's first suited question included, belongs to the window below.
            long mark = events.mark();
            Reply equipped = arrangeProbe("stellurgytest player equip-airsuit " + FULL_TANK);
            if (spaceChest) {
                equipped = arrangeProbe("stellurgytest player equip-space-chest " + FULL_TANK);
            }
            scenario().requireArranged("the chest must go on full: " + equipped,
                    equipped.integerOr(CHEST_AIR, -1) == FULL_TANK);
            int full = FULL_TANK;
            events.awaitRecordWithFields(mark, "suit_immunity_decided",
                    "suited, the gate must judge the same player protected in the same vacuum",
                    LINK_BUDGET_TICKS, "immune", "true", "creative", "false");
            arrangeProbe("stellurgytest player set-health " + FULL_HEALTH);
            // WINDOW: eight atmosphere ticks of vacuum after the gate's verdict. No record marks a
            // drain that did not happen; the drain half below is what shows one would have been seen.
            advanceServerAndClient(ABSENCE_WINDOW_TICKS);
            String drains = events.since(mark, "suit_air_drained");
            // The suit is spent from inside the gate's own question, so the gate having run is what
            // makes an empty drain window an answer.
            Events.assertInstrumentRan(drains, "suit_immunity_events",
                    "a suit judged in vacuum spent no air");
            int after = spaceChest ? readChestAirComponentRoute() : readChestAir();
            double health = health(bot().reportState());
            assertTrue("with breathing not needing oxygen a suit in vacuum must spend no air and still"
                            + " keep him whole: air " + full + " -> " + after + ", health " + health
                            + ", drains " + drains,
                    Events.records(drains).isEmpty() && after == full && health >= FULL_HEALTH);

            long onMark = events.mark();
            arrangeProbe("stellurgytest config set breathingRequiresO2 true");
            events.awaitRecordWithField(onMark, "suit_air_drained", "route", route,
                    "the same chest must drain once breathing needs oxygen", LINK_BUDGET_TICKS);
            int drained = spaceChest ? readChestAirComponentRoute() : readChestAir();
            assertTrue("and once breathing needs oxygen the same chest spends it: " + full + " -> "
                    + drained, drained < full);
        } finally {
            arrange("stellurgytest config set breathingRequiresO2 " + found);
            restoreDim(originalAir);
        }
    }

    // ── under water: the suit keeps a diver breathing, and asking it costs nothing ────────────────

    /**
     * How long an unsuited dose under water is. Vanilla's breath bar is 300 ticks and a body out of
     * breath is hurt once 20 ticks later, so 400 ticks is the first drowning hit plus room for a few
     * more.
     */
    private static final int UNDER_WATER_TICKS = 400;

    /**
     * The suited window under water: the same 400 ticks. Should the suit stop keeping him breathing,
     * the window holds at most five drowning hits of two points each (from tick 320 every 20 ticks),
     * which leaves the shared player alive at half health rather than dead.
     */
    private static final int SUITED_UNDER_WATER_TICKS = 400;

    /**
     * Fill a stone basin with water three blocks deep on this scenario's plot, put the player at its
     * bottom with his head under, and drop him to survival with regeneration off, so every point of
     * health he loses in the water is drowning.
     */
    private void submergeInOwnBasin() throws Exception {
        int dim = plot().dim;
        int y = Plot.DEFAULT_Y;
        arrangeProbe("stellurgytest fill " + dim + " " + plot().x(0) + " " + y + " " + plot().z(0) + " "
                + plot().x(4) + " " + (y + 4) + " " + plot().z(4) + " minecraft:stone");
        arrangeProbe("stellurgytest fill " + dim + " " + plot().x(1) + " " + (y + 1) + " " + plot().z(1)
                + " " + plot().x(3) + " " + (y + 3) + " " + plot().z(3) + " minecraft:water");
        long standMark = clientEvents().mark();
        arrange("tp @a " + (plot().x(2) + 0.5) + " " + (y + 1) + " " + (plot().z(2) + 0.5));
        awaitClientPlacedNear(standMark, plot().x(2) + 0.5, plot().z(2) + 0.5,
                "the player must be at the bottom of his own basin");
        arrangeProbe("stellurgytest player clear-armor");
        arrange("gamerule naturalRegeneration false");
        arrange("gamemode survival @a");
    }

    /**
     * A suited player under water on a breathable world keeps breathing, and his suit pays nothing for
     * it: keeping a diver alive is the suit answering a question, not the atmosphere charging him.
     * The same player in the same water without the suit drowns, which is what says the water could
     * hurt him at all.
     *
     * <p>The suited window is a straight window of {@link #SUITED_UNDER_WATER_TICKS}, not one closed on
     * the first hurt: the only record of a breath kept is the absence of a hurt, so a window closed early
     * would be a loop leaving on what it read. Its harm is bounded and not lethal (see the constant).</p>
     */
    @Pins("MECH-EVT-05")
    @RedWitness(verdict = "free", member = "PlanetEventHandler#playerTick",
            at = "AtmosphereHazards.wouldBeImmune( dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.exposureOf(Atmosphere.NOO2),",
            replacedBy = "AtmosphereHazards.isImmune( dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.effectOn(Atmosphere.NOO2),",
            fails = "in the suit the same player must not drown, and the suit must spend nothing keeping him breathing",
            on = "2026-10-06")
    @RedWitness(verdict = "breathing", member = "PlanetEventHandler#playerTick",
            at = "&& dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.wouldBeImmune(",
            replacedBy = "&& false && dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.wouldBeImmune(",
            fails = "in the suit the same player must not drown, and the suit must spend nothing keeping him breathing",
            on = "2026-10-06")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(UNDER_WATER_TICKS);",
            why = "the dose is long enough under water for the breath bar to run out and drowning to hit; the"
                    + " health and the hurt records after it are the arrangement's reading.")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(SUITED_UNDER_WATER_TICKS);",
            why = "a breath kept publishes nothing, so the suited window is the same time under water read at"
                    + " its end on the hurt records, the chest and the health; the recorder's own drowning record"
                    + " above is what makes its silence an answer.")
    @Test
    public void aSuitKeepsASwimmerBreathingAndSpendsNothingForIt() throws Exception {
        try {
            submergeInOwnBasin();
            Events events = serverEvents();
            long drownMark = events.mark();
            advanceServerAndClient(UNDER_WATER_TICKS);
            double unsuited = health(bot().reportState());
            String drowned = events.since(drownMark, "living_hurt");
            scenario().record("unsuitedHealth", unsuited);
            // Vanilla's drowning, and so the arrangement's: it shows this basin can hurt him at all,
            // and that the hurt recorder sees it — which is what lets the suited window below read a
            // silence as an answer.
            scenario().requireArranged("unsuited, the player must drown in the basin and the drowning"
                    + " must be recorded: health " + unsuited + ", hurts " + drowned,
                    unsuited < FULL_HEALTH && !Events.records(drowned).isEmpty());

            Reply equipped = arrangeProbe("stellurgytest player equip-airsuit " + FULL_TANK);
            scenario().requireArranged("the chest must go on full: " + equipped,
                    equipped.integerOr(CHEST_AIR, -1) == FULL_TANK);
            arrangeProbe("stellurgytest player set-health " + FULL_HEALTH);
            long hurtMark = events.mark();
            advanceServerAndClient(SUITED_UNDER_WATER_TICKS);
            String hurts = events.since(hurtMark, "living_hurt");
            // SILENCE-IS-THE-ANSWER: the same recorder recorded this player's drowning in this basin
            // moments ago (the arrangement above), so an empty hurt window is a window he was not hurt.
            int air = readChestAir();
            double suited = health(bot().reportState());
            assertTrue("in the suit the same player must not drown, and the suit must spend nothing"
                    + " keeping him breathing: health " + suited + ", chest air " + FULL_TANK + " -> "
                    + air + ", hurts " + hurts,
                    Events.records(hurts).isEmpty() && suited >= FULL_HEALTH && air == FULL_TANK);
        } finally {
            arrange("gamerule naturalRegeneration true");
        }
    }

    /**
     * {@code breathingRequiresO2} is about the AIR'S chemistry. Water is not air: with breathing not
     * needing oxygen, an unsuited player under water still drowns.
     */
    @Pins("MECH-EVT-05")
    @RedWitness(member = "PlanetEventHandler#playerTick",
            at = "dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.exposureOf(Atmosphere.NOO2)",
            replacedBy = "dev.stannismod.stellurgy.atmosphere.hazard.AtmosphereHazards.effectOn(Atmosphere.NOO2)",
            fails = "with breathing not needing oxygen an unsuited player must still drown under water",
            on = "2026-10-06")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(UNDER_WATER_TICKS);",
            why = "the dose is long enough under water for the breath bar to run out and drowning to hit; the"
                    + " health after it is the reading.")
    @Test
    public void withBreathingNotNeedingOxygenAnUnsuitedSwimmerStillDrowns() throws Exception {
        String found = arrangeProbe("stellurgytest config set breathingRequiresO2 false").reported("oldValue");
        try {
            submergeInOwnBasin();
            advanceServerAndClient(UNDER_WATER_TICKS);
            double health = health(bot().reportState());
            assertTrue("with breathing not needing oxygen an unsuited player must still drown under"
                    + " water: health " + health, health < FULL_HEALTH);
        } finally {
            arrange("stellurgytest config set breathingRequiresO2 " + found);
            arrange("gamerule naturalRegeneration true");
        }
    }

    /**
     * With {@code breathingRequiresO2} off, a diver in a whole enchanted suit breathes from his chest:
     * while it holds air he keeps breathing, and once it is empty he drowns. Water is not air, so the
     * setting that frees a body from needing oxygen in AIR does not empty the question the in-water
     * top-up asks.
     *
     * <p>Contract: fails if {@code ItemAirUtils.ItemAirWrapper#protectsFrom} stops deciding that an
     * enchanted chest asked to SUPPLY oxygen answers from its tank, and answers yes without reading it
     * whenever breathing needs no oxygen. The two halves are the same suit in the same basin: the
     * second, with air in the chest, is what says the chest is read at all — a suit the question
     * ignored would drown him in both — and the first one's drowning is what says the hurt recorder
     * sees a drowning in this basin, which lets the second read a silence as an answer.</p>
     */
    @RedWitness(verdict = "a diver whose enchanted chest is EMPTY must still drown",
            member = "ItemAirWrapper#protectsFrom", at = "|| needsSuppliedOxygen))", replacedBy = "|| false))",
            fails = "with breathing not needing oxygen a diver whose enchanted chest is EMPTY must still drown",
            on = "2026-10-07")
    @RedWitness(verdict = "a diver whose enchanted chest holds air must keep breathing",
            member = "ItemAirWrapper#protectsFrom", at = "getAirRemaining(stack) > 0", replacedBy = "false",
            fails = "with breathing not needing oxygen a diver whose enchanted chest holds air must keep breathing",
            on = "2026-10-07")
    @Wait(shape = Wait.Shape.WINDOW, at = "advanceServerAndClient(UNDER_WATER_TICKS);",
            why = "no record marks a breath that was kept: the verdict is the absence of the diver's hurt over the"
                    + " whole time an unprotected diver is hurt in, read once at its end; the drowning recorded"
                    + " just before, in this basin, is what shows a hurt would be seen")
    @Pins({"MECH-EVT-05", "MECH-ATM-35"})
    @Test
    public void withBreathingNotNeedingOxygenADiverBreathesFromHisChestAndDrownsWhenItIsEmpty()
            throws Exception {
        String found = arrangeProbe("stellurgytest config set breathingRequiresO2 false").reported("oldValue");
        try {
            submergeInOwnBasin();
            Events events = serverEvents();
            Reply empty = arrangeProbe("stellurgytest player equip-airsuit 0");
            scenario().requireArranged("the chest must go on empty: " + empty,
                    empty.integer(CHEST_AIR) == 0);
            String who = empty.text("player");
            arrangeProbe("stellurgytest player set-health " + FULL_HEALTH);
            long drownMark = events.markInstrumented();
            events.awaitRecordWithFields(drownMark, "living_hurt",
                    "with breathing not needing oxygen a diver whose enchanted chest is EMPTY must still"
                            + " drown — water is not air",
                    UNDER_WATER_TICKS, "who", who,
                    "source", net.minecraft.util.DamageSource.DROWN.getDamageType());

            Reply full = arrangeProbe("stellurgytest player equip-airsuit " + FULL_TANK);
            scenario().requireArranged("the chest must go on full: " + full,
                    full.integer(CHEST_AIR) == FULL_TANK);
            arrangeProbe("stellurgytest player set-health " + FULL_HEALTH);
            long keptMark = events.mark();
            // WINDOW: the whole time under water in which an unprotected diver is hurt, run to its end
            // and read once. A chest that stopped keeping him breathing costs him a few hearts of the
            // full health set above, not his life, within it.
            advanceServerAndClient(UNDER_WATER_TICKS);
            String hurts = events.since(keptMark, "living_hurt");
            Events.assertInstrumentRan(hurts, "server_bus_living_hurt",
                    "a diver whose chest holds air was not hurt");
            assertTrue("with breathing not needing oxygen a diver whose enchanted chest holds air must"
                            + " keep breathing — hurts " + hurts,
                    Events.recordsWhere(hurts, "who", who).isEmpty());
        } finally {
            arrange("stellurgytest config set breathingRequiresO2 " + found);
            arrange("gamerule naturalRegeneration true");
        }
    }
}
