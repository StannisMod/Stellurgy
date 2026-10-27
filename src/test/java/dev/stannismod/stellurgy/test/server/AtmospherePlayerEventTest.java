package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.NotYetRed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * What the per-entity atmosphere gate answers for a player, and that the answer is the one belonging
 * to the dimension he is STANDING IN — server tier.
 *
 * <p>These three used to assert the shape of a per-player cache: that a dim populated it, that a
 * dimension change cleared it. That cache is gone — it existed only so an edge-triggered sync packet
 * could compare against the previous answer, and the sync is periodic now — and asserting its
 * bookkeeping was pinning an implementation detail in the first place. What a player can actually
 * feel is the resolution itself, so that is what is asserted here: the gate answers his current
 * dimension's air, and nothing of the dimension he left survives the move.</p>
 *
 * <p>Player supply: {@code ensure-fake} (cross-dim moves fire the same
 * {@code PlayerChangedDimensionEvent} Forge's transfer fires);
 * {@code tick-living} supplies the per-tick {@code LivingUpdateEvent}
 * cadence {@code AtmosphereHandler.onTick} subscribes to.</p>
 *
 * <p>One server for the class, over the two planets {@link Galaxy} declares. The fake player is
 * shared, so every scenario that waits for a resolution first takes him through the overworld
 * ({@link #startFromTheOverworld}): resolved as breathable there, he owes a change of answer on the
 * airless planet, which is what guarantees the resolution it waits for is recorded.</p>
 *
 * <p>The same per-update cadence carries the other question a planet's air asks of a player standing in
 * it — whether its rain burns him — so the acid-rain handler's scenario stands here, on a third planet of
 * the same file. It changes the shared player's game mode and armour and puts both back in its
 * {@code finally}.</p>
 */
public class AtmospherePlayerEventTest extends AbstractSharedServerTest {

    /**
     * Server ticks granted beyond the living updates requested. The handler resolves inside the
     * update's own event, so nothing trails it; the slack only covers the command that starts the
     * ticker landing a tick before or after the clock read that starts the advance.
     */
    private static final int TICK_SLACK = 10;

    /** Living updates the overworld baseline is given — the dose its negative claim is about. */
    private static final int OVERWORLD_UPDATES = 10;

    /** Server ticks a handler is given to resolve a freshly stationed player: its first living
     *  update resolves him, so this is a deadline and never spent on a healthy run. */
    private static final int RESOLVE_TICKS = 200;

    private static final int DIM_VAC = 9411;
    private static final int DIM_AIR = 9412;
    private static final int DIM_ACID = 9413;

    private static final String PLAYER_ATMOS = "atmosphere";
    private static final String PLAYER_BREATHABLE = "breathable";

    /** The red witnesses' replacement for the entity gate's fallback: an unbreathable dimension answers nothing. */
    private static final String DECLARED_ONLY_IF_BREATHABLE = "Atmosphere declared = DimensionManager.getInstance()"
            + ".getDimensionProperties(dimId).getAtmosphere(); return declared.isBreathable() ? declared : null;";

    /**
     * The red witnesses' replacement that resolves an unbreathable dimension as breathable air. Only there: an
     * answer changed everywhere leaves the player's atmosphere unchanged on arrival, which the arrival wait reads.
     */
    private static final String DECLARED_OR_BREATHABLE = "Atmosphere declared = DimensionManager.getInstance()"
            + ".getDimensionProperties(dimId).getAtmosphere(); return declared.isBreathable() ? declared"
            + " : Atmosphere.PRESSURIZEDAIR;";

    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        new Galaxy().seed(seed);
    }

    /** A vacuum planet and a breathable one, otherwise identical. */
    public static final class Galaxy implements WorldSeed {
        @Override
        public void seed(GameDirSeed seed) {
            seed.planetDefs("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<galaxy>\n"
                    + "    <star name=\"Sol\" temp=\"100\" x=\"0\" y=\"0\" size=\"1.0\" "
                    + "          isBlackHole=\"false\" diskAngle=\"70\" "
                    + "          numPlanets=\"2\" numGasGiants=\"0\">\n"
                    + planetXml("VacuumPlanet", DIM_VAC, 0)
                    + planetXml("AirPlanet", DIM_AIR, 100)
                    + acidRainPlanetXml()
                    + "    </star>\n"
                    + "</galaxy>\n", AtmospherePlayerEventTest.class);
        }
    }

    private static String planetXml(String name, int dim, int atmosDensity) {
        return "        <planet name=\"" + name + "\" DIMID=\"" + dim + "\">\n"
                + "            <mass>1.0</mass>\n"
                + "            <radius>1.0</radius>\n"
                + "            <isKnown>true</isKnown>\n"
                + "            <fogColor>0.5,0.5,0.5</fogColor>\n"
                + "            <skyColor>0.4,0.6,0.9</skyColor>\n"
                + "            <gravitationalMultiplier>100</gravitationalMultiplier>\n"
                + "            <orbitalDistance>" + dev.stannismod.stellurgy.util.AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU + "</orbitalDistance>\n"
                + "            <orbitalTheta>0</orbitalTheta>\n"
                + "            <orbitalPhi>0</orbitalPhi>\n"
                + "            <retrograde>false</retrograde>\n"
                + "            <averageTemperature>250</averageTemperature>\n"
                + "            <rotationalPeriod>24000</rotationalPeriod>\n"
                + "            <atmosphereDensity>" + atmosDensity + "</atmosphereDensity>\n"
                + "            <generateCraters>false</generateCraters>\n"
                + "            <generateCaves>true</generateCaves>\n"
                + "            <generateVolcanos>false</generateVolcanos>\n"
                + "        </planet>\n";
    }

    /**
     * A planet whose rain is acidic: the one premise of the acid-rain scenario. Its biome is stated as
     * plains, a biome rain falls in rather than snow, so that where rain falls is decided by the sky
     * above the player and not by the biome.
     */
    private static String acidRainPlanetXml() {
        return "        <planet name=\"AcidRainPlanet\" DIMID=\"" + DIM_ACID + "\">\n"
                + "            <mass>1.0</mass>\n"
                + "            <radius>1.0</radius>\n"
                + "            <atmosphereDensity>100</atmosphereDensity>\n"
                + "            <biomeIds>minecraft:plains</biomeIds>\n"
                + "            <acidicRain>true</acidicRain>\n"
                + "        </planet>\n";
    }

    /** This class's reader of the server's ordered event log. */
    private Events serverEvents() {
        return new Events(c -> read(c).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
    }

    /** Stations the fake player in {@code dim} and starts {@code ticks} living updates there. */
    private void enterDim(int dim, int ticks) throws Exception {
        String fake = act("stellurgytest player ensure-fake " + dim + " 8.5 120 8.5").raw();
        assertTrue("ensure-fake must succeed: " + fake, Reply.of(fake).ok());
        assertTrue(Reply.of(act("stellurgytest player tick-living " + ticks).raw()).ok());
    }

    /**
     * The shared fake player starts this scenario resolved as breathable in the overworld, whatever
     * world a sibling scenario left him in — so the move to an airless planet that follows is a
     * change of answer, which is what the instrument records.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), OVERWORLD_UPDATES +"
            + " TICK_SLACK);",
            why = "the dose is OVERWORLD_UPDATES living updates in the overworld; the ticker posts one per server"
                    + " tick and then stops, so overshoot delivers none extra.")
    private void startFromTheOverworld() throws Exception {
        enterDim(0, OVERWORLD_UPDATES);
        GameTicks.advance(client(), GameTicks.server(), OVERWORLD_UPDATES + TICK_SLACK);
    }

    /**
     * Stations the fake player in {@code dim} and waits for that dimension's handler to RESOLVE him,
     * on the record it emits ({@code player_atmosphere_changed}, carrying the resolver's dim).
     *
     * <p>The record is an EDGE, and every caller arrives with one owed: he starts resolved as
     * breathable in the overworld ({@link #startFromTheOverworld}), so going airless changes the
     * answer, and going on from airless to breathable changes it again. So the wait cannot expire on
     * a healthy path. Marked before the station,
     * because the first living update may resolve him before a later mark could be taken.</p>
     */
    private String enterDimAndAwaitResolution(int dim) throws Exception {
        Events events = serverEvents();
        long mark = events.markInstrumented();
        enterDim(dim, 40);
        // Answers the LAST matching record itself, not a `since` reply.
        return events.awaitRecordWithFields(mark, "player_atmosphere_changed",
                "the atmosphere handler of dim " + dim + " must resolve the player standing in it",
                RESOLVE_TICKS, "dim", String.valueOf(dim));
    }

    private String field(String field, String src) {
        String value = Reply.of(src).text(field);
        return value;
    }

    /**
     * The overworld is breathable, and the gate says so for a player standing in it.
     */
    @NotYetRed(prose = "AtmosphereHandler#getAtmosphereType (the BlockPos overload, the first of the name) at"
            + " `HashedBlockPosition pos = new HashedBlockPosition(pos2);` -> preceded by `if (dimId == 0) { return"
            + " Atmosphere.VACUUM; }`: the verdict stayed green -- the player gate reads the Entity overload, which the"
            + " replay cannot address; the verdict is witnessed through DimensionProperties#getAtmosphere below, 2026-10-17")
    @RedWitness(verdict = "the world's own air", member = "DimensionProperties#getAtmosphere",
            at = "if (!hasAtmosphere())", replacedBy = "if (getId() == 0 || !hasAtmosphere())",
            fails = "the overworld must resolve as breathable for a player standing in it", on = "2026-10-17")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), OVERWORLD_UPDATES +"
            + " TICK_SLACK);",
            why = "the dose is OVERWORLD_UPDATES living updates in the overworld. The ticker posts one per server"
                    + " tick and then stops, so this many server ticks (plus the slack) deliver all of them;"
                    + " overshoot delivers none extra, so the verdict does not depend on the box's speed.")
    public void aPlayerInTheOverworldResolvesBreathableAir() throws Exception {
        enterDim(0, OVERWORLD_UPDATES);
        GameTicks.advance(client(), GameTicks.server(), OVERWORLD_UPDATES + TICK_SLACK);
        String resp = read("stellurgytest atmosphere for-player").raw();
        assertFalse("the gate must answer SOMETHING for a player in the overworld: " + resp,
                field(PLAYER_ATMOS, resp).isEmpty());
        assertEquals("the overworld must resolve as breathable for a player standing in it: " + resp,
                "true", field(PLAYER_BREATHABLE, resp));
    }

    /**
     * An airless planet resolves as unbreathable for a player standing on it.
     */
    @RedWitness(verdict = "something", member = "AtmosphereHandler#getAtmosphereType(Entity)",
            at = "return DimensionManager.getInstance().getDimensionProperties(dimId).getAtmosphere();",
            replacedBy = DECLARED_ONLY_IF_BREATHABLE,
            fails = "the gate must answer SOMETHING for a player on a Stellurgy planet", on = "2026-10-19")
    @RedWitness(verdict = "unbreathable", member = "AtmosphereHandler#getAtmosphereType(Entity)",
            at = "return DimensionManager.getInstance().getDimensionProperties(dimId).getAtmosphere();",
            replacedBy = DECLARED_OR_BREATHABLE,
            fails = "a planet declared with zero atmosphere must resolve as unbreathable", on = "2026-10-19")
    @Test
    public void aPlayerOnAnAirlessPlanetResolvesUnbreathableAir() throws Exception {
        startFromTheOverworld();
        enterDimAndAwaitResolution(DIM_VAC);
        String resp = read("stellurgytest atmosphere for-player").raw();
        assertFalse("the gate must answer SOMETHING for a player on a Stellurgy planet: " + resp,
                field(PLAYER_ATMOS, resp).isEmpty());
        assertEquals("a planet declared with zero atmosphere must resolve as unbreathable for a "
                + "player standing on it: " + resp, "false", field(PLAYER_BREATHABLE, resp));
    }

    /**
     * Dim change clears the entry; the new dim repopulates with its own.
     *
     * <p>Not asserted: which dimension's handler resolved him after the move, because the wait
     * selects its record by that very field, so reading it back could not disagree; and that the
     * airless planet's atmosphere does not survive the move, because it is implied by the two
     * breathability verdicts either side of it.</p>
     */
    @RedWitness(verdict = "something before", member = "AtmosphereHandler#getAtmosphereType(Entity)",
            at = "return DimensionManager.getInstance().getDimensionProperties(dimId).getAtmosphere();",
            replacedBy = DECLARED_ONLY_IF_BREATHABLE,
            fails = "the airless planet must resolve to SOMETHING before the move", on = "2026-10-19")
    @RedWitness(verdict = "unbreathable before", member = "AtmosphereHandler#getAtmosphereType(Entity)",
            at = "return DimensionManager.getInstance().getDimensionProperties(dimId).getAtmosphere();",
            replacedBy = DECLARED_OR_BREATHABLE,
            fails = "the airless planet must resolve as unbreathable before the move", on = "2026-10-19")
    @RedWitness(verdict = "breathable after", member = "DimensionProperties#getAtmosphere",
            at = "boolean oxygen = hasOxygen();", replacedBy = "boolean oxygen = false;",
            fails = "the breathable planet must resolve as breathable after the move", on = "2026-10-17")
    @Test
    public void aDimChangeMakesAPlayerResolveTheNewDimsAir() throws Exception {
        startFromTheOverworld();
        enterDimAndAwaitResolution(DIM_VAC);
        String onVacuum = read("stellurgytest atmosphere for-player").raw();
        String atmoVac = field(PLAYER_ATMOS, onVacuum);
        assertFalse("the airless planet must resolve to SOMETHING before the move: " + onVacuum,
                atmoVac.isEmpty());
        assertEquals("the airless planet must resolve as unbreathable before the move: " + onVacuum,
                "false", field(PLAYER_BREATHABLE, onVacuum));

        // THE MOVE ITSELF is the link this waits on: the arriving dimension's own handler resolving
        // him. That record is what separates "he arrived and was re-resolved" from "he arrived and
        // nobody asked" — the state read below cannot tell those apart, because a gate that never ran
        // leaves the same answer standing.
        enterDimAndAwaitResolution(DIM_AIR);

        String onAir = read("stellurgytest atmosphere for-player").raw();
        assertEquals("the breathable planet must resolve as breathable after the move: " + onAir,
                "true", field(PLAYER_BREATHABLE, onAir));
    }

    // ---- acid rain (event-handlers INV-EVT-04) ----------------------------------------------------

    /** The headless test player's name, as {@code player ensure-fake} creates him. */
    private static final String FAKE_PLAYER = "StellurgyTestFakePlayer";

    /**
     * The acid-rain handler's interval, in ticks: it judges a player only on a tick whose world time is a
     * multiple of it. The shipped default — this class seeds no configuration, so the server runs it.
     */
    private final int acidRainInterval = new dev.stannismod.stellurgy.api.StellurgyConfiguration().acidRainDamageInterval;

    /**
     * World ticks of falling rain after which the planet counts as raining. Vanilla's
     * {@code World#updateWeather} raises the rain strength by 0.01 a tick while it rains, and
     * {@code World#isRaining} answers above 0.2, so 21 ticks are the least; twice that is given, and the
     * strength is then READ before anything relies on it.
     */
    private static final int RAIN_RAMP_TICKS = 42;

    /**
     * Acid rain hurts a player standing in it unless he wears a protective piece in ALL FOUR armour slots;
     * a player in creative or spectator is never hurt (event-handlers INV-EVT-04).
     *
     * <p>One acidic planet, raining; the test player stands high above its ground, under open sky. Five
     * cases, each a dose of living updates under one arrangement: bare in survival (hurt), a protective
     * helmet, chestplate and leggings with no boots (hurt — three slots are not four), the full suit
     * (spared), bare in creative (spared), bare in spectator (spared). Each case is read off the handler's
     * own two records ({@code MixinAcidRainHandlerEvents}): {@code acid_rain_judged}, written every time it
     * asks whether he is exposed, and {@code acid_rain_damage}, its call to hurt him. The wait is a link on
     * the first judgment since the case's mark; the verdict is one read of the whole window — every
     * judgment's answer, and whether a hurt followed each of them. A spared case's "no hurt" therefore
     * stands beside the judgment that shows the handler WAS asked, and beside the first case's hurt on the
     * same instrument.</p>
     *
     * <p>What this does not see: the hurt LANDING. The test player is invulnerable (a hurt that lands
     * ends in a packet to a connection he does not have), so vanilla refuses every hurt the handler asks
     * for; what is read is the handler's decision to ask. Nor does it see the sky test vary — he stands
     * in the open every time — nor a biome where snow falls instead of rain.</p>
     */
    @Pins("INV-EVT-04")
    @RedWitness(verdict = "bare in survival", member = "AcidRainHandler#playerTick",
            at = "if (isExposedToAcidRain(player))", replacedBy = "if (isExposedToAcidRain(player) && Boolean.FALSE)",
            fails = "a bare player in survival under acid rain must be hurt", on = "2026-10-26")
    @RedWitness(verdict = "three slots", member = "AcidRainHandler#isProtected",
            at = "&& hasProtectiveArmor(player, EntityEquipmentSlot.FEET)", replacedBy = "",
            fails = "a player missing one protective piece must still be hurt", on = "2026-10-26")
    @RedWitness(verdict = "full suit", member = "AcidRainHandler#isProtected",
            at = "return hasProtectiveArmor(player, EntityEquipmentSlot.HEAD)",
            replacedBy = "return Boolean.FALSE && hasProtectiveArmor(player, EntityEquipmentSlot.HEAD)",
            fails = "a player in a protective piece in all four slots must be spared", on = "2026-10-26")
    @RedWitness(verdict = "creative", member = "AcidRainHandler#isProtected",
            at = "player.capabilities.isCreativeMode || ", replacedBy = "",
            fails = "a player in creative must be spared", on = "2026-10-26")
    @RedWitness(verdict = "spectator", member = "AcidRainHandler#isProtected",
            at = " || player.isSpectator()", replacedBy = "",
            fails = "a player in spectator must be spared", on = "2026-10-26")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.advance(client(), GameTicks.server(), RAIN_RAMP_TICKS);",
            why = "the dose is RAIN_RAMP_TICKS ticks of falling rain, which vanilla turns into rain strength at a"
                    + " fixed 0.01 a tick; nothing announces the strength crossing 0.2, so it is READ after the"
                    + " dose and refused as an arrangement failure below it. Overshoot only raises the strength.")
    @Test
    public void acidRainHurtsOnlyAPlayerWithoutAProtectivePieceInEverySlot() throws Exception {
        arrange("stellurgytest weather set " + DIM_ACID + " rain 24000").requireOk("rain on the acidic planet");
        act("stellurgytest player ensure-fake " + DIM_ACID + " 8.5 250 8.5").requireOk("the player under its sky");
        try {
            GameTicks.advance(client(), GameTicks.server(), RAIN_RAMP_TICKS);
            // `weather get` is filed ARRANGE: it keeps the world it asks about loaded.
            Reply weather = arrange("stellurgytest weather get " + DIM_ACID);
            requireArranged("rain must be FALLING on the acidic planet (strength above vanilla's 0.2) before a"
                    + " player is put under it: " + weather, weather.number("rainStrength") > 0.2);

            wearing("survival", "empty", "empty", "empty", "empty");
            assertEquals("a bare player in survival under acid rain must be hurt on every judgment",
                    "exposed=[true] hurt=every by [acidRain]", acidRainCase());

            wearing("survival", "stellurgy:spaceHelmet", "stellurgy:spaceChestplate", "stellurgy:spaceLeggings",
                    "empty");
            assertEquals("a player missing one protective piece must still be hurt on every judgment",
                    "exposed=[true] hurt=every by [acidRain]", acidRainCase());

            wearing("survival", "stellurgy:spaceHelmet", "stellurgy:spaceChestplate", "stellurgy:spaceLeggings",
                    "stellurgy:spaceBoots");
            assertEquals("a player in a protective piece in all four slots must be spared",
                    "exposed=[false] hurt=none by []", acidRainCase());

            wearing("creative", "empty", "empty", "empty", "empty");
            assertEquals("a player in creative must be spared, bare as he is",
                    "exposed=[false] hurt=none by []", acidRainCase());

            wearing("spectator", "empty", "empty", "empty", "empty");
            assertEquals("a player in spectator must be spared, bare as he is",
                    "exposed=[false] hurt=none by []", acidRainCase());
        } finally {
            act("stellurgytest player tick-living 0");
            wearing("survival", "empty", "empty", "empty", "empty");
            arrange("stellurgytest weather set " + DIM_ACID + " clear 24000");
        }
    }

    /** The test player's game mode and the four armour slots, head to feet — each slot an item id or {@code empty}. */
    private void wearing(String mode, String head, String chest, String legs, String feet) throws Exception {
        arrange("stellurgytest player fake-gamemode " + mode).requireOk("the test player's game mode");
        arrange("stellurgytest player equip-slot head " + head).requireOk("the head slot");
        arrange("stellurgytest player equip-slot chest " + chest).requireOk("the chest slot");
        arrange("stellurgytest player equip-slot legs " + legs).requireOk("the legs slot");
        arrange("stellurgytest player equip-slot feet " + feet).requireOk("the feet slot");
    }

    /**
     * One case: a dose of living updates under the arrangement in force, read back as what the handler
     * decided — {@code exposed=<the distinct answers it gave> hurt=<every|none|k/n> by <damage types>} —
     * from ONE read of the window that opened at the case's mark.
     */
    private String acidRainCase() throws Exception {
        Events events = serverEvents();
        long mark = events.markInstrumented();
        act("stellurgytest player tick-living " + (2 * acidRainInterval)).requireOk("the dose of living updates");
        // A link: the handler judges him on the first tick of the dose whose world time is a multiple of the
        // interval, so one judgment is due within one interval; the deadline is the whole dose and one more.
        events.awaitRecordWithFields(mark, "acid_rain_judged",
                "the acid-rain handler must judge the test player standing in the rain", 3 * acidRainInterval,
                "who", FAKE_PLAYER);
        String window = events.since(mark);
        Events.assertInstrumentRan(window, "acid_rain_judge_events", "the acid-rain handler judged the test player");
        List<String> judged = Events.recordsWhereAll(window, "type", "acid_rain_judged", "who", FAKE_PLAYER);
        List<String> hurt = Events.recordsWhereAll(window, "type", "acid_rain_damage", "who", FAKE_PLAYER);
        Set<String> exposed = new TreeSet<>();
        for (String one : judged) {
            exposed.add(Events.text(one, "exposed"));
        }
        Set<String> sources = new TreeSet<>();
        for (String one : hurt) {
            sources.add(Events.text(one, "source"));
        }
        String hurtOn = hurt.size() == judged.size() ? "every"
                : hurt.isEmpty() ? "none" : hurt.size() + "/" + judged.size();
        return "exposed=" + exposed + " hurt=" + hurtOn + " by " + sources;
    }
}
