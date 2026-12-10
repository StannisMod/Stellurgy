package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * What a block decides when a player puts it down or digs it out — the blocks subsystem's own place and
 * break hooks ({@code onBlockPlacedBy}, {@code onBlockAdded}, {@code harvestBlock}, {@code breakBlock},
 * {@code getDrops}).
 *
 * <p><b>Why a group of its own.</b> No existing group holds this cluster: the machine, multiblock and
 * station groups arrange blocks with {@code place} / {@code fill}, which set a state and never run the
 * placer's or the breaker's half, and those halves are exactly what the clauses here are about. Every
 * method enters through {@code PlayerInteractionManager} — {@code block place} (the use packet's entry,
 * {@code processRightClickBlock}) and {@code block break} (the dig packet's, {@code tryHarvestBlock}).</p>
 *
 * <p><b>What this does not see.</b> The packets themselves and the reach check that admits them
 * ({@code NetHandlerPlayServer}); a real player's inventory and tool (the breaker holds a fresh diamond
 * pickaxe, the placer a fresh stack); and the client's rendering of the result. The placer is Forge's
 * fake player, whose look is SET rather than turned to.</p>
 */
public class BlockPlaceAndBreakGroupTest extends AbstractSharedServerTest {

    /**
     * INV-BLK-02: a fuel tank keeps only three facings — up, south, east — and a placement that would
     * leave it facing down, north or west is turned to the opposite at once, so no state stands in the
     * world that its saved meta cannot bring back.
     *
     * <p>Three placements, one per lossy facing, each by a look that makes the placement pick it: looking
     * straight up gives DOWN, looking south (yaw 0) gives the opposite of south, NORTH, and looking east
     * (yaw 270) gives WEST — vanilla's {@code getHorizontalFacing} of the yaw, opposed, as the block's
     * placement asks for it. The expected facings are the clause's: each stands as its opposite.</p>
     */
    @Test
    @Pins("INV-BLK-02")
    @RedWitness(verdict = "a tank placed facing DOWN must stand facing UP", member = "BlockFuelTank#onBlockPlacedBy",
            at = "world.setBlockState(pos,state.withProperty(FACING, EnumFacing.UP));", replacedBy = "",
            fails = "a tank placed facing DOWN must stand facing UP", on = "2026-10-26")
    @RedWitness(verdict = "a tank placed facing NORTH must stand facing SOUTH", member = "BlockFuelTank#onBlockPlacedBy",
            at = "world.setBlockState(pos,state.withProperty(FACING, EnumFacing.SOUTH));", replacedBy = "",
            fails = "a tank placed facing NORTH must stand facing SOUTH", on = "2026-10-26")
    @RedWitness(verdict = "a tank placed facing WEST must stand facing EAST", member = "BlockFuelTank#onBlockPlacedBy",
            at = "world.setBlockState(pos,state.withProperty(FACING, EnumFacing.EAST));", replacedBy = ";",
            fails = "a tank placed facing WEST must stand facing EAST", on = "2026-10-26")
    public void aFuelTankPlacedFacingDownNorthOrWestStandsFacingItsOpposite() throws Exception {
        FixtureSite site = clearedSite(0, 3, "three fuel tanks on a stone floor");
        int dim = site.dim;
        int floorY = site.y + 1;
        int y = site.y + 2;
        arrange("stellurgytest fill " + dim + " " + site.x + " " + floorY + " " + site.z + " "
                + (site.x + FixtureSite.PAD) + " " + floorY + " " + (site.z + FixtureSite.PAD) + " minecraft:stone")
                .requireOk("the floor the tanks are placed on");

        String lookingUp = placedTankFacing(dim, site.x + 1, y, site.z + 1, 0, -90);
        String lookingSouth = placedTankFacing(dim, site.x + 3, y, site.z + 1, 0, 0);
        String lookingEast = placedTankFacing(dim, site.x + 1, y, site.z + 3, 270, 0);

        assertEquals("a tank placed facing DOWN must stand facing UP", "up", lookingUp);
        assertEquals("a tank placed facing NORTH must stand facing SOUTH", "south", lookingSouth);
        assertEquals("a tank placed facing WEST must stand facing EAST", "east", lookingEast);
    }

    /** Place a fuel tank by a player looking along (yaw, pitch) and read the facing it stands with. */
    private String placedTankFacing(int dim, int x, int y, int z, int yaw, int pitch) throws Exception {
        Reply placed = act("stellurgytest block place " + dim + " " + x + " " + y + " " + z
                + " stellurgy:fuelTank " + yaw + " " + pitch).requireOk();
        requireArranged("the fuel tank must have been placed at " + x + "," + y + "," + z + ": " + placed.raw(),
                "stellurgy:fueltank".equals(placed.text("block")));
        Reply at = read("stellurgytest block at " + dim + " " + x + " " + y + " " + z);
        return Reply.of("block at [properties]", at.object("properties")).text("facing");
    }

    /**
     * INV-BLK-03: a broken-part engine dug out by a player drops ONE engine item, and that item carries
     * the wear stage the engine had; the block's default drop is suppressed.
     *
     * <p>The stage is set to the tile's own maximum, read from it — a value the defect "the stage is
     * lost" (meta 0) cannot produce. The drop is counted over the engine's own block and nothing else
     * stands in this scenario's plot, so one item is the expected count.</p>
     */
    @Test
    @Pins("INV-BLK-03")
    @RedWitness(verdict = "a dug-out engine must drop exactly one item, the engine itself",
            member = "BlockRocketMotor#getDrops", at = "// no drops here", replacedBy = "drops.add(new ItemStack(this));",
            fails = "a dug-out engine must drop exactly one item, the engine itself", on = "2026-10-26")
    @RedWitness(verdict = "the dropped engine must carry the wear stage it had",
            member = "BlockRocketMotor#getDropItem", at = "drop.setItemDamage(te.getStage());", replacedBy = "",
            fails = "the dropped engine must carry the wear stage it had", on = "2026-10-26")
    public void aWornEngineDugOutByAPlayerDropsOneEngineCarryingItsWear() throws Exception {
        FixtureSite site = clearedSite(0, 3, "an engine on a stone floor");
        int dim = site.dim;
        int floorY = site.y + 1;
        int x = site.x + 2;
        int y = site.y + 2;
        int z = site.z + 2;
        arrange("stellurgytest fill " + dim + " " + site.x + " " + floorY + " " + site.z + " "
                + (site.x + FixtureSite.PAD) + " " + floorY + " " + (site.z + FixtureSite.PAD) + " minecraft:stone")
                .requireOk("the floor the engine stands on");
        Reply placed = act("stellurgytest block place " + dim + " " + x + " " + y + " " + z
                + " stellurgy:rocketmotor 0 0").requireOk();
        requireArranged("the engine must have been placed: " + placed.raw(),
                "stellurgy:rocketmotor".equals(placed.text("block")));

        String at = dim + " " + x + " " + y + " " + z;
        Reply wear = read("stellurgytest wear get " + at);
        requireArranged("the engine must carry a wear stage: " + wear.raw(), wear.bool("registered"));
        int worn = wear.integer("maxStage");
        requireArranged("the engine's wear must have a stage above zero to set: " + wear.raw(), worn > 0);
        Reply set = arrange("stellurgytest wear set " + at + " " + worn);
        requireArranged("the engine must stand at the stage it was set to: " + set.raw(),
                set.integer("stage") == worn);
        requireArranged("nothing may lie around the engine before it is dug out",
                itemsAround(dim, x, y, z).length == 0);

        Reply dug = act("stellurgytest block break " + at).requireOk();
        requireArranged("the player must have dug the engine out: " + dug.raw(),
                dug.bool("harvested") && "minecraft:air".equals(dug.text("block")));

        Reply[] drops = itemsAround(dim, x, y, z);
        java.util.List<String> dropped = new java.util.ArrayList<>();
        for (Reply drop : drops) {
            dropped.add(drop.text("item") + " x" + drop.integer("count"));
        }
        assertEquals("a dug-out engine must drop exactly one item, the engine itself",
                "[stellurgy:rocketmotor x1]", dropped.toString());
        assertEquals("the dropped engine must carry the wear stage it had", worn, drops[0].integer("meta"));
    }

    /**
     * INV-BLK-06: a data bus dug out with no data in it drops an item with no tag at all — so it stacks
     * with any other empty one — while a bus holding data drops an item carrying it.
     *
     * <p>Two buses, one loaded through the tile's own {@code setData}, both dug out by the player; the
     * loaded one is the positive half of the same reading.</p>
     */
    @Test
    @Pins("INV-BLK-06")
    @RedWitness(verdict = "a data bus holding data must drop an item carrying it", member = "BlockDataBusBig#makeDataStack",
            at = "storage.getData() > 0", replacedBy = "Boolean.FALSE",
            fails = "a data bus holding data must drop an item carrying it", on = "2026-10-26")
    @RedWitness(verdict = "an empty data bus must drop an item with no tag", member = "BlockDataBusBig#makeDataStack",
            at = "storage.getData() > 0", replacedBy = "Boolean.TRUE",
            fails = "an empty data bus must drop an item with no tag", on = "2026-10-26")
    public void anEmptyDataBusDropsWithoutATagAndALoadedOneWithIt() throws Exception {
        FixtureSite site = clearedSite(0, 3, "two data buses on a stone floor");
        int dim = site.dim;
        int floorY = site.y + 1;
        int y = site.y + 2;
        int emptyX = site.x + 1;
        int loadedX = site.x + 4;
        int z = site.z + 2;
        arrange("stellurgytest fill " + dim + " " + site.x + " " + floorY + " " + site.z + " "
                + (site.x + FixtureSite.PAD) + " " + floorY + " " + (site.z + FixtureSite.PAD) + " minecraft:stone")
                .requireOk("the floor the buses stand on");
        for (int x : new int[]{emptyX, loadedX}) {
            Reply placed = act("stellurgytest block place " + dim + " " + x + " " + y + " " + z
                    + " stellurgy:databusbig 0 0").requireOk();
            requireArranged("the data bus must have been placed: " + placed.raw(),
                    "stellurgy:databusbig".equals(placed.text("block")));
        }
        arrange("stellurgytest infra databus-set-data " + dim + " " + loadedX + " " + y + " " + z + " distance 5")
                .requireOk("data put in the loaded bus");

        for (int x : new int[]{emptyX, loadedX}) {
            Reply dug = act("stellurgytest block break " + dim + " " + x + " " + y + " " + z).requireOk();
            requireArranged("the player must have dug the bus out: " + dug.raw(),
                    dug.bool("harvested") && "minecraft:air".equals(dug.text("block")));
        }

        Reply empty = theOneItemAround(dim, emptyX, y, z, "stellurgy:databusbig");
        Reply loaded = theOneItemAround(dim, loadedX, y, z, "stellurgy:databusbig");
        assertTrue("a data bus holding data must drop an item carrying it", loaded.bool("tagged"));
        assertFalse("an empty data bus must drop an item with no tag", empty.bool("tagged"));
    }

    /**
     * INV-BLK-07: a landing pad placed on a station joins that station's pads, and dug out it leaves
     * them.
     *
     * <p>The station is arranged by the probe; its cell in the space dimension is the station
     * registry's allocation, which no other scenario's station shares, so the pad stands where nothing
     * else is. The pad is placed by the player on a block of stone under it and dug out by the player.</p>
     */
    @Test
    @Pins("INV-BLK-07")
    @RedWitness(verdict = "a landing pad placed on a station must join its pads", member = "BlockLandingPad#onBlockAdded",
            at = "((TileLandingPad) tile).registerTileWithStation(worldIn, pos);", replacedBy = "",
            fails = "a landing pad placed on a station must join its pads", on = "2026-10-26")
    @RedWitness(verdict = "a landing pad dug out of a station must leave its pads", member = "BlockLandingPad#breakBlock",
            at = "((TileLandingPad) tile).unregisterTileWithStation(world, pos);", replacedBy = "",
            fails = "a landing pad dug out of a station must leave its pads", on = "2026-10-26")
    public void aLandingPadJoinsItsStationWhenPlacedAndLeavesWhenDugOut() throws Exception {
        Reply created = arrange("stellurgytest station create 0").requireOk("a station over the overworld");
        int id = created.integer("id");
        Reply station = read("stellurgytest station info " + id);
        int dim = station.integer("stationDim");
        int x = station.integer("spawnX") + 3;
        int y = station.integer("spawnY");
        int z = station.integer("spawnZ") + 3;
        arrange("stellurgytest place " + dim + " " + x + " " + (y - 1) + " " + z + " minecraft:stone")
                .requireOk("the block the pad is placed on");
        Reply before = read("stellurgytest station pads " + id);
        requireArranged("the new station must have no pad at " + x + "," + z + " yet: " + before.raw(),
                !holdsPad(before, x, z));

        Reply placed = act("stellurgytest block place " + dim + " " + x + " " + y + " " + z
                + " stellurgy:landingPad 0 0").requireOk();
        requireArranged("the landing pad must have been placed: " + placed.raw(),
                "stellurgy:landingpad".equals(placed.text("block")));
        Reply joined = read("stellurgytest station pads " + id);
        assertTrue("a landing pad placed on a station must join its pads: " + joined.raw(),
                holdsPad(joined, x, z));

        Reply dug = act("stellurgytest block break " + dim + " " + x + " " + y + " " + z).requireOk();
        requireArranged("the player must have dug the pad out: " + dug.raw(),
                dug.bool("harvested") && "minecraft:air".equals(dug.text("block")));
        Reply left = read("stellurgytest station pads " + id);
        assertFalse("a landing pad dug out of a station must leave its pads: " + left.raw(),
                holdsPad(left, x, z));
    }

    private static boolean holdsPad(Reply pads, int x, int z) {
        return pads.holdsElementWithAll("pads", "x", String.valueOf(x), "z", String.valueOf(z));
    }

    /** Every loose item within two blocks of the block's centre. */
    private Reply[] itemsAround(int dim, int x, int y, int z) throws Exception {
        return read("stellurgytest entity scan-items " + dim + " " + (x + 0.5) + " " + (y + 0.5) + " "
                + (z + 0.5) + " 2").elements("items");
    }

    /** The one loose item of {@code item} within two blocks of the block's centre. */
    private Reply theOneItemAround(int dim, int x, int y, int z, String item) throws Exception {
        Reply[] items = itemsAround(dim, x, y, z);
        requireArranged("one item, " + item + ", must have been dropped at " + x + "," + y + "," + z
                + " (" + items.length + " found)", items.length == 1 && item.equals(items[0].text("item")));
        return items[0];
    }
}
