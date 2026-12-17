package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.PilotSeat;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.RocketFixture;
import dev.stannismod.stellurgy.test.ShipBirth;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * NEW-GROUP: environment consumers aboard that require a connected player, starting with a ticking
 * mob spawner. Server deck-body groups have no player to activate it; capture groups own movement,
 * not environment checks before an entity exists. Mechanics tests: the probe arranges the spawner,
 * vanilla ticks perform the spawn. Does not test obtaining a spawner or placing it through player input.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VSEnvironmentOnADeckTest extends AbstractSharedClientTest {
    @Override
    protected String subsystem() {
        return "craft environment";
    }

    /** ENT-9: the world roofs an open craft; raw shipyard sky is bright but the spawn point is dark. */
    @Pins("ENT-9")
    @RedWitness(member = "DeckFrameTick#environmentSkyLight",
            at = "Math.min(craftSky, world.getLightFor(net.minecraft.world.EnumSkyBlock.SKY, at))",
            replacedBy = "craftSky", fails = "the candidate must see the darker of world and craft sky", on = "2026-11-04")
    @RedWitness(member = "DeckFrameTick#canSpawnWithCraftEnvironment",
            at = "String shipId = VSIntegration.isBlockInShipyard(pos) ? VSIntegration.shipIdManagingBlock(world, pos) : null;",
            replacedBy = "String shipId = null;", fails = "the candidate must see the darker of world and craft sky", on = "2026-11-04")
    @RedWitness(member = "MixinEntityMobSpawnLight#stellurgy$environmentSky",
            at = "return DeckFrameTick.environmentSkyLight(world, pos);", replacedBy = "return world.getLightFor(sky, pos);",
            fails = "the spawn check must read sky through the environment consumer", on = "2026-11-04")
    @RedWitness(member = "MixinLivingDespawnWorldPoint#stellurgy$worldX", at = "return worldPoint(body).x;",
            replacedBy = "return body.posX;", fails = "a naturally spawned mob must survive beside a nearby player", on = "2026-11-04")
    @RedWitness(member = "MixinLivingDespawnWorldPoint#stellurgy$worldY", at = "return worldPoint(body).y;",
            replacedBy = "return body.posY;", fails = "a genuinely distant player must still permit vanilla distance despawn", on = "2026-11-04")
    @Test
    public void aSpawnerOnAnOpenCraftUnderWorldStoneUsesTheWorldsDarkness() throws Exception {
        spawnUnderRoof(false);
    }

    /** ENT-9's enclosure half: a closed cabin stays dark under the world's open sky. */
    @Pins("ENT-9")
    @RedWitness(member = "DeckFrameTick#environmentSkyLight",
            at = "Math.min(craftSky, world.getLightFor(net.minecraft.world.EnumSkyBlock.SKY, at))",
            replacedBy = "world.getLightFor(net.minecraft.world.EnumSkyBlock.SKY, at)",
            fails = "the candidate must see the darker of world and craft sky", on = "2026-11-04")
    @Test
    public void aSpawnerInAClosedCraftUnderOpenWorldSkyUsesTheCraftsDarkness() throws Exception {
        spawnUnderRoof(true);
    }

    /** Places a fixed spawn point so random position selection cannot move the light premise. */
    private void spawnUnderRoof(boolean craftRoof) throws Exception {
        scenario().arranging("assemble a craft and put the connected player within spawner range");
        ShipBirth birth = assembleEnvironmentCraft(craftRoof);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, birth.physicsId).requireFound("the deck's anchor");
        standOnFloorTheClientHolds(site().x + 0.5, site().y + 1, site().z + 0.5, 0, 0,
                "a real player must activate the spawner");
        spawnUnderRoofOn(birth, seat, craftRoof);
    }

    /** Builds the class's environment fixture, including space for its largest world roof. */
    private ShipBirth assembleEnvironmentCraft(boolean craftRoof) throws Exception {
        // A world roof needs 15 blocks of light attenuation plus the craft's five-block footprint;
        // halo 20 fits that shadow inside this plot. Height 12 contains the roof six above the seat.
        int[] builder = RocketFixture.placeAt(site(), c -> arrange(c).raw(),
                craftRoof ? "with-roofed-deck" : "with-pilot-deck", 20, 12, "the spawner and its roof");
        long birthMark = serverEvents().mark();
        ShipBirth birth = ShipBirth.ofPress(serverEvents(), birthMark, 0, builder,
                act("stellurgytest rocket assemble 0 " + builder[0] + " " + builder[1] + " " + builder[2]).raw(),
                200, "the craft carrying the spawner");
        disposeOfShipAtEnd(birth.physicsId);
        birth.awaitUsable(c -> read(c).raw(), serverEvents(), 200);
        return birth;
    }

    private void spawnUnderRoofOn(ShipBirth birth, PilotSeat seat, boolean craftRoof) throws Exception {
        int x = seat.seatX + 1, y = seat.seatY, z = seat.seatZ - 1;
        int spawnX = seat.seatX + 1, spawnY = seat.seatY, spawnZ = seat.seatZ + 1;
        if (craftRoof) {
            for (int side = -2; side <= 2; side += 4) {
                System.out.println(arrange("fill " + (seat.seatX + side) + " " + y + " " + (seat.seatZ - 2)
                        + " " + (seat.seatX + side) + " " + (y + 3) + " " + (seat.seatZ + 2)
                        + " minecraft:iron_block").raw());
                System.out.println(arrange("fill " + (seat.seatX - 2) + " " + y + " " + (seat.seatZ + side)
                        + " " + (seat.seatX + 2) + " " + (y + 3) + " " + (seat.seatZ + side)
                        + " minecraft:iron_block").raw());
            }
        } else {
            int wx = (int) Math.floor(seat.shipWorldX), wz = (int) Math.floor(seat.shipWorldZ);
            int roofY = (int) Math.ceil(seat.shipWorldY) + 6;
            System.out.println(arrange("fill " + (wx - 20) + " " + roofY + " " + (wz - 20)
                    + " " + (wx + 20) + " " + roofY + " " + (wz + 20) + " minecraft:stone").raw());
        }
        System.out.println(arrange("time set 6000").raw());
        System.out.println(arrange("weather clear").raw());
        Reply point = read("stellurgytest vs to-world 0 id " + birth.physicsId
                + " " + (spawnX + 0.5) + " " + spawnY + " " + (spawnZ + 0.5));
        int wx = (int) Math.floor(point.number("worldX"));
        int wy = (int) Math.floor(point.number("worldY"));
        int wz = (int) Math.floor(point.number("worldZ"));
        scenario().measuring("the two frames must disagree before the spawner is installed");
        Reply outside = read("stellurgytest block light-at 0 " + wx + " " + wy + " " + wz);
        Reply inside = read("stellurgytest block light-at 0 " + spawnX + " " + spawnY + " " + spawnZ);
        Reply support = read("stellurgytest block at 0 " + spawnX + " " + (spawnY - 1) + " " + spawnZ);
        Reply space = read("stellurgytest block at 0 " + spawnX + " " + spawnY + " " + spawnZ);
        requireArranged("the candidate needs a spawnable iron floor and a free cell: " + support + " / " + space,
                "minecraft:iron_block".equals(support.text("block")) && "minecraft:air".equals(space.text("block")));
        requireArranged("the world's daylight must be established: " + outside, outside.bool("isDaytime"));
        requireArranged("one roof must darken its own frame, with the other frame open: " + outside + " / " + inside,
                outside.integer("skyLight") == (craftRoof ? 15 : 0)
                        && inside.integer("skyLight") == (craftRoof ? 0 : 15));
        long mark = serverEvents().markInstrumented();
        Reply placed = arrange("stellurgytest block set-spawner-at-point 0 " + x + " " + y + " " + z
                + " minecraft:zombie " + (spawnX + 0.5) + " " + spawnY + " " + (spawnZ + 0.5));
        requireArranged("the spawner must exist with an activating player and non-peaceful world: " + placed,
                placed.bool("ok") && placed.integer("players") > 0 && !"PEACEFUL".equals(placed.text("difficulty")));
        serverEvents().awaitRecordWithFields(mark, "mob_spawn_light_checked", "the spawner must check its candidate",
                200, "ship", birth.physicsId);
        try {
            scenario().asserting("both light consumers must see the dark spawn point, then vanilla must spawn the mob");
            List<String> sky = Events.recordsWhereAll(serverEvents().since(mark, "environment_sky"),
                    "ship", birth.physicsId, "consumer", "net.minecraft.entity.monster.EntityMob");
            assertTrue("the spawn check must read sky through the environment consumer", !sky.isEmpty());
            for (String record : sky) {
                assertTrue("the candidate must see the darker of world and craft sky: " + record,
                        Events.number(record, "sky") == 0);
            }
            List<String> checks = Events.recordsWhere(serverEvents().since(mark, "mob_spawn_light_checked"),
                    "ship", birth.physicsId);
            String first = checks.get(0);
            assertTrue("a candidate in darkness must pass the light check: " + first,
                    "true".equals(Events.text(first, "passed")));
            Reply mob = read("stellurgytest entity info 0 " + (int) Events.number(first, "e"));
            assertTrue("a naturally spawned mob must survive beside a nearby player: " + mob,
                    mob.has("isAlive") && mob.bool("isAlive"));
            if (!craftRoof) {
                scenario().arranging("put the real player more than 128 world blocks below the mob");
                long farMark = serverEvents().markInstrumented();
                System.out.println(arrange("tp @a " + (site().x + 0.5) + " 10 " + (site().z + 0.5)).raw());
                String despawn = serverEvents().awaitRecordWithFields(farMark, "distance_despawn",
                        "a genuinely distant player must still permit vanilla distance despawn", 200,
                        "e", Integer.toString((int) Events.number(first, "e")));
                double dx = Events.number(despawn, "bodyX") - Events.number(despawn, "playerX");
                double dy = Events.number(despawn, "bodyY") - Events.number(despawn, "playerY");
                double dz = Events.number(despawn, "bodyZ") - Events.number(despawn, "playerZ");
                requireArranged("the player must really be beyond vanilla's 128-block world radius: " + despawn,
                        dx * dx + dy * dy + dz * dz > 128.0 * 128.0);
                scenario().asserting("far-player despawn remains active");
                Reply gone = read("stellurgytest entity info 0 " + (int) Events.number(first, "e"));
                assertTrue("a mob beyond the real player radius must despawn: " + gone,
                        !gone.bool("isAlive") || gone.bool("isDead"));
            }
        } finally {
            System.out.println(arrange("setblock " + x + " " + y + " " + z + " minecraft:air").raw());
            for (String record : Events.recordsWhere(serverEvents().since(mark, "mob_spawn_light_checked"),
                    "ship", birth.physicsId)) {
                Reply removed = arrange("stellurgytest entity remove 0 " + (int) Events.number(record, "e"));
                requireArranged("cleanup must address the candidate by its own id: " + removed, removed.bool("ok"));
            }
        }
    }

    @Pins("ENT-9")
    @RedWitness(member = "MixinWorldEnvironmentAtWorldPoint#stellurgy$rainAtWorldPoint",
            at = "stellurgy$rawCanSeeSky(pos) && stellurgy$rawRainingAt(at)", replacedBy = "false",
            fails = "the held client's wet check must combine world rain with the craft roof", on = "2026-11-04")
    @Test
    public void aHeldPlayerOnAnOpenDeckFeelsWorldRain() throws Exception {
        playerRain(false, false);
    }

    @Pins("ENT-9")
    @RedWitness(member = "MixinWorldEnvironmentAtWorldPoint#stellurgy$rainAtWorldPoint",
            at = "stellurgy$rawCanSeeSky(pos) && stellurgy$rawRainingAt(at)", replacedBy = "stellurgy$rawCanSeeSky(pos)",
            fails = "the held client's wet check must combine world rain with the craft roof", on = "2026-11-04")
    @Test
    public void aHeldPlayerUnderTheWorldsRoofStaysDry() throws Exception {
        playerRain(true, false);
    }

    @Pins("ENT-9")
    @RedWitness(member = "MixinWorldEnvironmentAtWorldPoint#stellurgy$rainAtWorldPoint",
            at = "stellurgy$rawCanSeeSky(pos) && stellurgy$rawRainingAt(at)", replacedBy = "true",
            fails = "the held client's wet check must combine world rain with the craft roof", on = "2026-11-04")
    @Test
    public void aHeldPlayerUnderTheCraftsRoofStaysDry() throws Exception {
        playerRain(false, true);
    }

    /** Drives the client's actual isWet call during held movement, after weather and chunk delivery. */
    private void playerRain(boolean worldRoof, boolean craftRoof) throws Exception {
        scenario().arranging("place a local player on a craft with independently measured world/craft roofs");
        ShipBirth birth = assembleEnvironmentCraft(craftRoof);
        PilotSeat seat = PilotSeat.byId(c -> read(c).raw(), 0, birth.physicsId).requireFound("the rain deck anchor");
        Reply mapped = read("stellurgytest vs to-world 0 id " + birth.physicsId + " "
                + (seat.seatX + 1.5) + " " + seat.seatY + " " + (seat.seatZ + 1.5));
        double x = mapped.number("worldX"), y = mapped.number("worldY"), z = mapped.number("worldZ");
        if (worldRoof) {
            int roofY = (int) Math.ceil(y) + 6;
            System.out.println(arrange("fill " + ((int) Math.floor(x) - 5) + " " + roofY + " " + ((int) Math.floor(z) - 5)
                    + " " + ((int) Math.floor(x) + 5) + " " + roofY + " " + ((int) Math.floor(z) + 5) + " minecraft:stone").raw());
        }
        long chunkMark = clientEvents().mark();
        Reply biome = arrange("stellurgytest block set-biome-and-sync 0 " + (int) Math.floor(x) + " "
                + (int) Math.floor(z) + " 5 minecraft:plains");
        requireArranged("the actual client chunk must receive the raining biome: " + biome,
                biome.bool("ok") && biome.integer("chunksSent") > 0);
        clientEvents().awaitMatching(chunkMark, "chunk_data_applied", reply -> Events.records(reply).stream().anyMatch(record ->
                        Events.number(record, "cx") == ((int) Math.floor(x) >> 4)
                                && Events.number(record, "cz") == ((int) Math.floor(z) >> 4)
                                && "true".equals(Events.text(record, "full"))),
                "the body's full chunk", "the client's world roof and biome must be applied", 200);
        long enterMark = clientEvents().mark();
        standOnFloorTheClientHolds(x, y, z, 0, 0, "the local player must stand on the received deck");
        clientEvents().awaitRecordWithFields(enterMark, "deck_entered", "the client must hold its player", 200,
                "ship", birth.physicsId);
        try {
            long weatherMark = clientEvents().mark();
            Reply rain = arrange("stellurgytest weather set 0 rain 6000 now");
            requireArranged("the world rain must be set", rain.bool("ok"));
            clientEvents().awaitMatching(weatherMark, "client_game_state_changed",
                    reply -> ClientEvents.toldRainStrengthAtLeast(reply, 1.0),
                    "full-strength rain", "the client must apply the actual weather packet", 200);
            Reply environment = Reply.of(bot().reportWeather().toString());
            scenario().measuring("client world rain, loaded biome and dry medium before the held wet check");
            requireArranged("the client must have a loaded player outside water: " + environment,
                    environment.bool("worldReady") && environment.bool("playerReady")
                            && environment.bool("playerChunkLoaded") && !environment.bool("playerInWater")
                            && "minecraft:plains".equals(environment.text("biome")));
            // VSK's client precipitation height includes ship roofs before this held-body scope.
            requireArranged("the delivered client environment must include both actual roofs: " + environment,
                    environment.bool("rainingAtFeet") == (!worldRoof && !craftRoof)
                            && environment.bool("rainingAtHead") == (!worldRoof && !craftRoof));
            long wetMark = clientEvents().mark();
            String wet = clientEvents().awaitRecordWithFields(wetMark, "held_player_wet",
                    "the actual held player's move must ask isWet", 200,
                    "ship", birth.physicsId, "e", Integer.toString(environment.integer("playerEntityId")));
            scenario().asserting("rain reaches a held local player only through both frames' roofs");
            assertTrue("the held client's wet check must combine world rain with the craft roof: " + wet,
                    Boolean.toString(!worldRoof && !craftRoof).equals(Events.text(wet, "wet")));
        } finally {
            requireArranged("restore clear weather for the next environment scenario",
                    arrange("stellurgytest weather set 0 clear 6000 now").bool("ok"));
        }
    }
}
