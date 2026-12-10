package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.test.Disposal;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ShipBirth;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import org.junit.After;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: acid-rain exposure of held bodies on a declared Stellurgy planet. The overworld deck
 * groups use a vanilla provider, which cannot exhibit this handler's planet-only condition. One
 * startup catalogue serves all cases; mechanics probes arrange the craft, weather and unsuited cow,
 * and ordinary living ticks apply the damage. Does not test travelling to the planet or suit protection.
 */
public class VSAcidRainOnADeckTest extends AbstractSharedServerTest {
    /** The dimension explicitly declared by this class's startup catalogue. */
    private static final int ACID_WORLD_DIMENSION_ID = 200;

    private final Events events = new Events(c -> read(c).raw(),
            ticks -> GameTicks.advanceWorld(client(), ACID_WORLD_DIMENSION_ID, ticks), evictionReports());
    private String shipId;
    private int cowId = -1;

    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        String conditions = "<mass>1</mass><radius>1</radius><gravitationalMultiplier>100</gravitationalMultiplier>"
                + "<avgTemperature>288</avgTemperature><hasOxygen>true</hasOxygen><atmosphereDensity>100</atmosphereDensity>"
                + "<orbitalDistance>" + AstronomicalBodyHelper.DISTANCE_UNITS_PER_AU + "</orbitalDistance>"
                + "<rotationalPeriod>24000</rotationalPeriod><biomeIds>minecraft:plains;30</biomeIds>";
        seed.planetDefs("<galaxy><galaxyGen procedural=\"false\"/><star name=\"Sol\" temp=\"100\" x=\"0\" y=\"0\""
                + " numPlanets=\"0\" numGasGiants=\"0\">"
                + "<planet name=\"Earth\" DIMID=\"0\" dimMapping=\"\">" + conditions + "</planet>"
                + "<planet name=\"Acid rain fixture\" DIMID=\"" + ACID_WORLD_DIMENSION_ID + "\">" + conditions
                + "<acidicRain>true</acidicRain><terrainSource>MOD_WORLDTYPE</terrainSource>"
                + "<terrainWorldType>flat</terrainWorldType>"
                + "<terrainGeneratorOptions>3;minecraft:bedrock,2*minecraft:dirt,minecraft:grass;1;</terrainGeneratorOptions>"
                + "</planet></star></galaxy>", getClass());
        seed.config(Constants.CONFIG_CATEGORY_PLANET, "I:acidRainDamageInterval", 20, getClass());
        seed.config(Constants.CONFIG_CATEGORY_PLANET, "D:acidRainDamage", 1.0, getClass());
    }

    @After
    public void disposeOfSubjects() throws Exception {
        if (cowId >= 0) {
            requireArranged("remove this scenario's cow by identity",
                    arrange("stellurgytest entity remove " + ACID_WORLD_DIMENSION_ID + " " + cowId).bool("ok"));
        }
        if (shipId != null) {
            Disposal.ship(c -> arrange(c).raw(), events, ACID_WORLD_DIMENSION_ID, shipId);
        }
        requireArranged("restore clear weather in the shared planet",
                arrange("stellurgytest weather set " + ACID_WORLD_DIMENSION_ID + " clear 6000 now").bool("ok"));
        System.out.println(arrange("stellurgytest chunk release").raw());
    }

    @Pins("ENT-9")
    @RedWitness(member = "AcidRainHandler#isExposedToAcidRain", at = "return !isProtected(body);",
            replacedBy = "return false;", fails = "open acid rain must hurt the cow", on = "2026-11-04")
    @Test
    public void acidRainHurtsAnUnsuitedCowOnAnOpenDeck() throws Exception {
        rainExposure(false, false);
    }

    @Pins("ENT-9")
    @RedWitness(member = "AcidRainHandler#isExposedToAcidRain",
            at = "if (inWorld == null || !world.isRainingAt(inWorld)) return false;",
            replacedBy = "if (inWorld == null) return false;",
            fails = "acid rain must not reach", on = "2026-11-04")
    @Test
    public void theWorldsRoofKeepsAcidRainOffACowOnAnOpenDeck() throws Exception {
        rainExposure(true, false);
    }

    @Pins("ENT-9")
    @RedWitness(member = "AcidRainHandler#isExposedToAcidRain",
            at = "if (DeckFrameTick.craftCovers(world, body, body.posX, body.posY, body.posZ)) return false;",
            replacedBy = "", fails = "acid rain must not reach", on = "2026-11-04")
    @Test
    public void theCraftsRoofKeepsWorldAcidRainOffItsCow() throws Exception {
        rainExposure(false, true);
    }

    @Wait(shape = Wait.Shape.WINDOW, at = "GameTicks.advanceWorld(client(), ACID_WORLD_DIMENSION_ID, 40);",
            why = "two complete 20-tick damage periods; the entire cause chain is read from before birth"
                    + " and the body's tick counter proves the negative was simulated")
    private void rainExposure(boolean worldRoof, boolean craftRoof) throws Exception {
        requireArranged("load the declared planet before arranging its craft",
                arrange("stellurgytest weather set " + ACID_WORLD_DIMENSION_ID + " clear 6000 now").bool("ok"));
        FixtureSite planetSite = FixtureSite.openAir(ACID_WORLD_DIMENSION_ID, site().x, site().z);
        int[] builder = RocketFixture.placeAt(planetSite, c -> arrange(c).raw(),
                craftRoof ? "with-roofed-deck" : "with-pilot-deck", 6, 12, "the acid-rain craft and world roof");
        long birthMark = events.mark();
        ShipBirth birth = ShipBirth.ofPress(events, birthMark, ACID_WORLD_DIMENSION_ID, builder,
                act("stellurgytest rocket assemble " + ACID_WORLD_DIMENSION_ID + " " + builder[0] + " "
                        + builder[1] + " " + builder[2]).raw(), 200, "the acid-rain craft");
        shipId = birth.physicsId;
        birth.awaitUsable(c -> read(c).raw(), events, 200);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), ACID_WORLD_DIMENSION_ID, shipId)
                .requireFound("the acid-rain deck anchor");
        requireArranged("the cow's update area must be loaded",
                arrange("stellurgytest chunk hold " + ACID_WORLD_DIMENSION_ID + " " + seat.shipWorldX + " "
                        + seat.shipWorldY + " " + seat.shipWorldZ + " 3").bool("ok"));
        // Fence collision is 1.5 blocks high, beyond the cow's normal jump, without roofing the body.
        for (int side = -2; side <= 2; side += 4) {
            System.out.println(arrange("stellurgytest fill " + ACID_WORLD_DIMENSION_ID + " " + (seat.seatX + side)
                    + " " + seat.seatY + " " + (seat.seatZ - 2)
                    + " " + (seat.seatX + side) + " " + seat.seatY + " " + (seat.seatZ + 2)
                    + " minecraft:fence").raw());
            System.out.println(arrange("stellurgytest fill " + ACID_WORLD_DIMENSION_ID + " " + (seat.seatX - 2)
                    + " " + seat.seatY + " " + (seat.seatZ + side)
                    + " " + (seat.seatX + 2) + " " + seat.seatY + " " + (seat.seatZ + side)
                    + " minecraft:fence").raw());
        }
        Reply mapped = read("stellurgytest vs to-world " + ACID_WORLD_DIMENSION_ID + " id " + shipId + " "
                + (seat.seatX + 1.5) + " " + (seat.seatY + 0.1) + " " + (seat.seatZ + 1.5));
        double x = mapped.number("worldX"), y = mapped.number("worldY"), z = mapped.number("worldZ");
        requireArranged("rain must be possible in the body's biome",
                arrange("stellurgytest block set-biome " + ACID_WORLD_DIMENSION_ID + " " + (int) Math.floor(x)
                        + " " + (int) Math.floor(z) + " 5 minecraft:plains").bool("ok"));
        if (worldRoof) {
            int roofY = (int) Math.ceil(y) + 6;
            requireArranged("the world roof must be placed in the planet's world",
                    arrange("stellurgytest fill " + ACID_WORLD_DIMENSION_ID + " " + ((int) Math.floor(x) - 5)
                            + " " + roofY + " " + ((int) Math.floor(z) - 5) + " " + ((int) Math.floor(x) + 5)
                            + " " + roofY + " " + ((int) Math.floor(z) + 5) + " minecraft:stone").has("placed"));
        }
        requireArranged("establish actual rain immediately, not its fade-in",
                arrange("stellurgytest weather set " + ACID_WORLD_DIMENSION_ID + " rain 6000 now").bool("ok"));
        Reply outside = read("stellurgytest block light-at " + ACID_WORLD_DIMENSION_ID + " " + (int) Math.floor(x)
                + " " + (int) Math.floor(y) + " " + (int) Math.floor(z));
        Reply inside = read("stellurgytest block light-at " + ACID_WORLD_DIMENSION_ID + " " + (seat.seatX + 1)
                + " " + (seat.seatY + 1) + " " + (seat.seatZ + 1));
        requireArranged("measure the world's rain and the craft's enclosure separately: " + outside + " / " + inside,
                outside.bool("isRainingAt") == !worldRoof && inside.bool("canSeeSky") == !craftRoof);
        long mark = events.markInstrumented();
        Reply born = arrange("stellurgytest vs drop-living " + ACID_WORLD_DIMENSION_ID + " minecraft:cow "
                + x + " " + y + " " + z + " ai");
        requireArranged("the unsuited cow must exist: " + born, born.bool("ok") && born.bool("found"));
        cowId = born.integer("entityId");
        events.awaitRecordWithFields(mark, "deck_entered", "the deck must hold the exposure subject", 100,
                "e", Integer.toString(cowId), "ship", shipId);
        if (!worldRoof && !craftRoof) {
            String hurt = events.awaitRecordWithFields(mark, "living_hurt", "open acid rain must hurt the cow", 100,
                    "e", Integer.toString(cowId), "damage", "acidRain");
            assertTrue("acid rain must apply the configured damage: " + hurt, Events.number(hurt, "amount") == 1.0);
        } else {
            GameTicks.advanceWorld(client(), ACID_WORLD_DIMENSION_ID, 40);
            java.util.List<String> acid = Events.recordsWhereAll(events.since(mark, "living_hurt"),
                    "e", Integer.toString(cowId), "damage", "acidRain");
            assertTrue("acid rain must not reach a cow behind the world or craft roof: " + acid, acid.isEmpty());
            Reply cow = read("stellurgytest entity info " + ACID_WORLD_DIMENSION_ID + " " + cowId);
            requireArranged("the sheltered cow must have been simulated across both damage periods: " + cow,
                    cow.bool("isAlive") && cow.integer("ticksExisted") >= 40);
        }
        Reply frame = read("stellurgytest vs player-ship-data " + ACID_WORLD_DIMENSION_ID + " " + cowId + " " + shipId);
        requireArranged("the rain subject must still be held by its own craft: " + frame,
                shipId.equals(frame.text("deckHeldBy")));
        requireArranged("the cow must stay held throughout the rain window",
                Events.recordsWhere(events.since(mark, "deck_released"), "e", Integer.toString(cowId)).isEmpty());
    }
}
