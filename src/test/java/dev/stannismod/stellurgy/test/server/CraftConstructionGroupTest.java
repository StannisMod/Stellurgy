package dev.stannismod.stellurgy.test.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.Plot;
import dev.stannismod.stellurgy.test.Weapons;
import dev.stannismod.stellurgy.test.Window;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * External pack construction and its physical handoff. Pad-assembly groups begin with a built
 * fixture; this group starts with external descriptions loaded by the ordinary server startup.
 * It shares one server for the generated driver's construction, refusal and resource joints.
 */
public class CraftConstructionGroupTest extends AbstractSharedServerTest {
    @Override
    protected void seedGameDirectory(GameDirSeed seed) {
        seed.craftArchetype("crew.json", description(false), getClass());
        seed.craftArchetype("core.json", description(true), getClass());
        seed.craftArchetype("refused-crew.json", refusedDescription(false), getClass());
        seed.craftArchetype("refused-core.json", refusedDescription(true), getClass());
        seed.craftArchetype("powered.json", poweredDescription(), getClass());
    }

    /** Physical driver/link joint only; does not prove gun/power operation or failed-build cleanup. */
    @Test
    @Pins("INV-CRAFT-04")
    @Regions(of = "INV-CRAFT-04", value = {"crewed", "core"})
    @RedWitness(member = "dev.stannismod.stellurgy.ship.assembly.ShipAssembly#build",
            at = "if (component instanceof FlightComputerLinked) ((FlightComputerLinked) component).linkToFlightComputer(anchor);",
            replacedBy = "if (component instanceof FlightComputerLinked) { }",
            fails = "Every generated driver must link to its actual hull", on = "2026-12-17")
    @RedWitness(member = "CraftConstruction#build",
            at = "if (entry.getValue().state.getBlock() == Blocks.AIR) continue;",
            replacedBy = "if (entry.getValue().state.getBlock() == Blocks.AIR || entry.getKey().equals(origin)) continue;",
            fails = "Authored shell must survive ordinary ship assembly", on = "2026-12-08")
    @RedWitness(member = "CraftConstruction#build",
            at = "tile instanceof TileMultiBlock && !((TileMultiBlock) tile).attemptCompleteStructure(world.getBlockState(position))",
            replacedBy = "tile instanceof TileMultiBlock && false",
            fails = "A generated core must be formed by native multiblock formation", on = "2026-12-08")
    @RedWitness(member = "CrewTransfer#rebindBodyAcrossAssembly",
            at = "player.startRiding(dummy, true);", replacedBy = "dummy.setDead();",
            fails = "A crewed archetype retains one real mounted pilot", on = "2026-12-08")
    @RedWitness(member = "SpatialDetector#SpatialDetector",
            at = "BlockPos minPos = new BlockPos(footprint.minX, footprint.minY, footprint.minZ);\n"
                    + "BlockPos maxPos = new BlockPos(footprint.maxX, footprint.maxY, footprint.maxZ);",
            replacedBy = "BlockPos minPos = new BlockPos(start.getX() - 128, 0, start.getZ() - 128);\n"
                    + "BlockPos maxPos = new BlockPos(start.getX() + 128, 255, start.getZ() + 128);",
            fails = "Authored shell must survive ordinary ship assembly", on = "2026-12-08")
    @RedWitness(member = "CrewTransfer#rebindBodyAcrossAssembly",
            at = "player.startRiding(dummy, true);",
            replacedBy = "player.setHealth(0.0F); player.startRiding(dummy, true);",
            fails = "The retained pilot must remain alive", on = "2026-12-08")
    public void externalDescriptionsBecomeNamedHullsWithTheirPhysicalDrivers() throws Exception {
        Events lifecycle = new Events(command -> read(command).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
        for (boolean core : new boolean[]{true, false}) {
            FixtureSite site = site();
            // Authored 9 x 5 x 7: the allocated site's pad extends five, so halo four contains the width.
            site.requireClear(command -> arrange(command).raw(), 4, 4, "the external archetype's complete box");
            String id = core ? "harness:core" : "harness:crew";
            String ship = null;
            Boolean previousNpcPolicy = null;
            try {
                // The shared server disables all INpc bodies; live crew requires the ordinary NPC policy.
                if (!core) previousNpcPolicy = arrange("stellurgytest driver allow-npcs true")
                        .requireOk("admit the scenario's real NPC pilot").bool("previous");
                long mark = lifecycle.markInstrumented();
                act("stellurgy craft assemble " + id + " " + site.dim + " " + site.x + " " + site.y + " " + site.z);
                // Assembly is queued for the world's next tick; this deadline links its announced identity.
                String appeared = lifecycle.awaitRecordWithFields(mark, "ship_lifecycle", "the generated hull appears", 40,
                        "edge", "named", "cause", "ASSEMBLED", "dim", String.valueOf(site.dim));
                ship = Events.text(appeared, "durable");
                Reply reading = read("stellurgytest craft-reading " + site.dim + " " + ship);
                System.out.println("Generated craft observation: " + reading.raw());
                assertTrue("The announced hull must have an available physical block survey", reading.bool("surveyAvailable"));
                JsonObject blocks = new JsonParser().parse(reading.object("blocks")).getAsJsonObject();
                int shell = 9 * 5 * 7 - 7 * 3 * 5;
                // A successful survey's block-count map is sparse: a missing material has count zero.
                assertEquals("Authored shell must survive ordinary ship assembly", shell,
                        blocks.has("minecraft:stone") ? blocks.get("minecraft:stone").getAsInt() : 0);
                assertEquals(1, blocks.has("stellurgy:advancedflightcomputer") ? blocks.get("stellurgy:advancedflightcomputer").getAsInt() : 0);
                String driver = core ? "stellurgy:shipaicore" : "stellurgy:pilotseat";
                assertEquals("A physical driver is declared once, never replaced by an invisible one", 1,
                        blocks.has(driver) ? blocks.get(driver).getAsInt() : 0);
                int total = blocks.entrySet().stream().mapToInt(entry -> entry.getValue().getAsInt()).sum();
                assertEquals("Only the declared shell, computer, driver and native support may be present",
                        shell + 2 + (core ? 2 : 0), total);
                JsonArray equipment = new JsonParser().parse(reading.raw()).getAsJsonObject().getAsJsonArray("equipment");
                JsonObject physicalDriver = null;
                for (int i = 0; i < equipment.size(); i++) {
                    JsonObject row = equipment.get(i).getAsJsonObject();
                    if (driver.equals(row.get("block").getAsString())) physicalDriver = row;
                }
                assertTrue("The declared driver must remain a live tile", physicalDriver != null);
                assertEquals("Every generated driver must link to its actual hull", ship,
                        physicalDriver.get("computerShip").isJsonNull() ? null : physicalDriver.get("computerShip").getAsString());
                if (core) assertTrue("A generated core must be formed by native multiblock formation", physicalDriver.get("formed").getAsBoolean());
                if (core) assertEquals("A core-driven hull must not acquire an unlisted crew body", 0, reading.arrayLength("crew"));
                else {
                    // The first authored interior module is the computer. Its old block address keys the queue.
                    String anchor = (site.x + 1) + "," + (site.y + 1) + "," + (site.z + 1);
                    String queued = lifecycle.awaitRecordWithFields(mark, "crew_rebind_queue", "the generated pilot enters relocation", 40,
                            "outcome", "queued", "anchor", anchor);
                    String pilot = Events.text(queued, "who");
                    lifecycle.awaitRecordWithFields(mark, "crew_rebind_queue", "that pilot's relocation completes", 40,
                            "outcome", "rebound", "who", pilot);
                    Reply occupied = read("stellurgytest craft-reading " + site.dim + " " + ship);
                    System.out.println("Retained crew observation: " + occupied.raw());
                    assertEquals("A crewed archetype retains one real mounted pilot", 1, occupied.arrayLength("crew"));
                    assertTrue("The retained pilot must remain alive", Reply.of(occupied.objectArray("crew")[0]).bool("alive"));
                    assertEquals("The mounted pilot must be the body retained by ordinary assembly", pilot,
                            Reply.of(occupied.objectArray("crew")[0]).text("uuid"));
                }
            } finally {
                try {
                    if (ship != null) arrange("stellurgytest vs destroy-ship " + site.dim + " " + ship);
                } finally {
                    if (previousNpcPolicy != null) arrange("stellurgytest driver allow-npcs " + previousNpcPolicy)
                            .requireOk("restore the server's NPC policy");
                }
            }
        }
    }

    /** A late refusal must undo actual construction, including configured cargo and a spawned pilot. */
    @Test
    @Pins({"INV-CRAFT-04", "INV-LV-01"})
    @Regions(of = "INV-CRAFT-04", value = {"refused construction"})
    @Regions(of = "INV-LV-01", value = {"partial", "bulk update"})
    @RedWitness(member = "EmbeddedInventory#clear", at = "this.stacks.set(slot, ItemStack.EMPTY);",
            replacedBy = "", fails = "Refused construction must leave no generated bodies or cargo", on = "2026-12-08")
    @RedWitness(member = "CraftConstruction#build",
            at = "if (tile instanceof IInventory) ((IInventory) tile).clear();",
            replacedBy = "if (tile instanceof IInventory) { }",
            fails = "Refused construction must leave no generated bodies or cargo", on = "2026-12-08")
    @RedWitness(member = "CraftConstruction#build",
            at = "for (int index = placed.size() - 1; index >= 0; index--) world.setBlockState(placed.get(index), Blocks.AIR.getDefaultState(), 2);",
            replacedBy = "for (int index = placed.size() - 1; index >= 0; index--) { }",
            fails = "Refused construction must remove every placed block", on = "2026-12-08")
    @RedWitness(member = "CraftConstruction#build", at = "crew.setDead();", replacedBy = "crew.isEntityAlive();",
            fails = "Refused construction must leave no generated bodies or cargo", on = "2026-12-08")
    public void lateRefusalRemovesBlocksCrewAndConfiguredCargo() throws Exception {
        FixtureSite site = site();
        site.requireClear(command -> arrange(command).raw(), 4, 4, "the refused external archetype's box");
        Events observations = new Events(command -> read(command).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
        boolean previous = arrange("stellurgytest driver allow-npcs true").requireOk("admit the generated pilot").bool("previous");
        try {
            for (boolean core : new boolean[]{true, false}) {
                String id = core ? "harness:refused-core" : "harness:refused-crew";
                long mark = observations.markInstrumented();
                Reply command = act("stellurgy craft assemble " + id + " " + site.dim + " " + site.x + " " + site.y + " " + site.z);
                // This is the operator's refusal message itself, not a value parsed from a probe or log.
                ArrangementFailure.requireArranged("the scenario must reach the missing-computer refusal: " + command.raw(),
                        command.raw().contains("Could not build archetype " + id + ": substrate refused generated craft: NO_FLIGHT_COMPUTER"));
                // Preflight is synchronous inside the completed operator command: there is nothing to await.
                java.util.List<String> preflights = Events.recordsWhereAll(observations.since(mark, "craft_construction_preflight"),
                        "archetype", id, "origin", site.x + "," + site.y + "," + site.z);
                ArrangementFailure.requireArranged("the completed command must have one observed physical preflight", preflights.size() == 1);
                Reply before = Reply.of(Reply.of(preflights.get(0)).object("site"));
                System.out.println("Before refusal observation: " + before.raw());
                int shellBlocks = 9 * 5 * 7 - 7 * 3 * 5;
                ArrangementFailure.requireArranged("the full configured hull must exist before refusal: " + before.raw(),
                        before.bool("surveyAvailable") && before.integer("standingBlocks") == shellBlocks + 3 + (core ? 2 : 0)
                                && before.integer("directInventoryItems") == 128);
                long initialCrew = java.util.Arrays.stream(before.objectArray("entities")).map(Reply::of)
                        .filter(body -> !body.bool("removed") && body.text("type").equals("dev.stannismod.stellurgy.entity.EntityCrewMember")).count();
                long initialMounts = java.util.Arrays.stream(before.objectArray("entities")).map(Reply::of)
                        .filter(body -> !body.bool("removed") && body.text("type").equals("dev.stannismod.stellurgy.entity.EntityDummy")).count();
                ArrangementFailure.requireArranged("the crewed refusal must start with its real pilot: " + before.raw(),
                        initialCrew == (core ? 0 : 1) && initialMounts == (core ? 0 : 1));
                Reply reading = read("stellurgytest craft-site-reading " + site.dim + " " + site.x + " " + site.y + " " + site.z
                        + " " + (site.x + 8) + " " + (site.y + 4) + " " + (site.z + 6));
                System.out.println("Refused construction observation: " + reading.raw());
                ArrangementFailure.requireArranged("the complete construction site must be observed", reading.bool("surveyAvailable"));
                assertEquals("Refused construction must remove every placed block", 0, reading.integer("standingBlocks"));
                long remaining = java.util.Arrays.stream(reading.objectArray("entities")).map(Reply::of)
                        .filter(body -> !body.bool("removed"))
                        .filter(body -> body.text("type").equals("net.minecraft.entity.item.EntityItem")
                                || body.text("type").equals("dev.stannismod.stellurgy.entity.EntityCrewMember")
                                || body.text("type").equals("dev.stannismod.stellurgy.entity.EntityDummy")).count();
                assertEquals("Refused construction must leave no generated bodies or cargo", 0, remaining);
            }
        } finally {
            arrange("stellurgytest driver allow-npcs " + previous).requireOk("restore the server's NPC policy");
        }
    }

    /** Ordinary exterior hardware does not need a block-facing property to retain its authored face. */
    @Test
    @Pins("INV-CRAFT-04")
    @Regions(of = "INV-CRAFT-04", value = {"powered effector"})
    @RedWitness(member = "CraftConstruction#CraftConstruction", at = "blockOnFace(part, face)",
            replacedBy = "blockOnFace(part, face == EnumFacing.UP ? EnumFacing.DOWN : face)",
            fails = "Generated face mounts and finite reserves must match the description", on = "2026-12-08")
    @RedWitness(member = "CraftConstruction#configureTile", at = "saved.merge(configuration);", replacedBy = "",
            fails = "Generated face mounts and finite reserves must match the description", on = "2026-12-08")
    public void exteriorHardwareRetainsItsFaceAndFiniteResourceLoad() throws Exception {
        PoweredHull hull = null;
        try {
            hull = poweredHull(site(), true);
            Reply physical = physical(hull);
            Reply computer = equipment(physical, "stellurgy:advancedflightcomputer");
            Reply gun = equipment(physical, "stellurgy:turret");
            Reply output = equipment(physical, "libvulpes:forgepoweroutput");
            int roofAboveComputer = 4 - 1; // authored shell roof and interior computer coordinates
            int[] anchor = computer.blockPos("position");
            System.out.println("Generated powered hull: " + physical.raw());
            assertTrue("Generated face mounts and finite reserves must match the description: " + physical.raw(),
                    gun.blockPos("position")[1] - anchor[1] == roofAboveComputer
                            && output.blockPos("position")[1] - anchor[1] == roofAboveComputer
                            && storedEnergy(physical) == 1000);
        } finally {
            if (hull != null) arrange("stellurgytest vs destroy-ship " + hull.dim + " " + hull.id);
        }
    }

    /**
     * World-tick power and firing joint. The hand-built reference is arranged through common assembly;
     * this does not cover its assembly UI or the player's path into the fixture. Both craft stand in
     * a real weightless space cell, so unpowered propulsion does not turn this into a falling-hull test.
     */
    @Test
    @Pins("INV-CRAFT-04")
    @Regions(of = "INV-CRAFT-04", value = {"powered effector"})
    @RedWitness(member = "TileForgePowerOutput#update",
            at = "this.extractEnergy(storage.receiveEnergy(getUniversalEnergyStored(), false),false);",
            replacedBy = "storage.getEnergyStored();",
            fails = "Ordinary and generated guns must deliver the same paid finite capability", on = "2026-12-08")
    @RedWitness(member = "TileTurret#launch", at = "energy.extractEnergy(spec.getEnergyPerShot(), false);",
            replacedBy = "energy.getEnergyStored();",
            fails = "Ordinary and generated guns must deliver the same paid finite capability", on = "2026-12-08")
    @RedWitness(member = "CraftConstruction#build", at = "if (entry.getValue().state.getBlock() == Blocks.AIR) continue;",
            replacedBy = "if (entry.getValue().state.getBlock() == Blocks.AIR || entry.getKey().equals(origin)) continue;",
            fails = "Ordinary and generated guns must deliver the same paid finite capability", on = "2026-12-08")
    public void generatedAndHandBuiltGunsSpendTheirFiniteSupplyIdentically() throws Exception {
        PoweredHull generated = null, manual = null;
        FixtureSite allocated = site();
        String cell = allocated.x + " 0 " + allocated.z;
        Reply occupied = arrange("stellurgytest space occupy " + cell).requireOk("hold one real weightless space cell");
        int dimension = occupied.integer("slotDim");
        Plot spacePlot = plot().inDimension(dimension);
        try {
            generated = poweredHull(spacePlot.site(), true);
            // Two nine-block hulls, with clearance, fit in the allocated 64-block plot.
            manual = poweredHull(spacePlot.siteAt(Plot.FIXTURE_INSET + 2 * (9 + 1), Plot.FIXTURE_INSET), false);
            Reply authored = physical(generated), handBuilt = physical(manual);
            Reply gun = equipment(handBuilt, "stellurgy:turret");
            Reply generatedGun = equipment(authored, "stellurgy:turret");
            ArrangementFailure.requireArranged("both finite reserves and operable guns must exist: " + authored.raw() + " / " + handBuilt.raw(),
                    storedEnergy(authored) == 1000 && storedEnergy(handBuilt) == 1000
                            && gun.bool("operable") && generatedGun.bool("operable")
                            && gun.integer("energyPerShot") > 0 && generatedGun.integer("energyPerShot") > 0);
            int rounds = 1000 / gun.integer("energyPerShot");
            ArrangementFailure.requireArranged("the declared reserve must afford several whole rounds", rounds > 1);
            double traverse = Math.min(gun.number("traverseDegreesPerTick"), generatedGun.number("traverseDegreesPerTick"));
            ArrangementFailure.requireArranged("the ordinary working mounts must have positive traverse", traverse > 0 && Double.isFinite(traverse));
            // The dose covers the finite stock's firing intervals plus at most a half-turn of traverse.
            int ticks = (rounds + 1) * Math.max(gun.integer("fireIntervalTicks"), generatedGun.integer("fireIntervalTicks"))
                    + (int) Math.ceil(180.0 / traverse);
            PoweredHull a = generated, b = manual;
            Events firing = new Events(command -> read(command).raw(), count -> GameTicks.advance(client(), GameTicks.server(), count), evictionReports());
            long firingMark = firing.markInstrumented();
            Window<java.util.List<Reply>> discharge = Window.over(() -> java.util.Arrays.asList(physical(a), physical(b)), client(), GameTicks.server(), count -> {
                pointBeyondOwnHull(a);
                pointBeyondOwnHull(b);
                GameTicks.advance(client(), GameTicks.server(), count);
            }, ticks);
            System.out.println("Finite hardware discharge: " + discharge);
            System.out.println("Hardware fire decisions: " + firing.since(firingMark, "turret_fire_decided"));
            System.out.println("Hardware aim edges: " + firing.since(firingMark, "turret_aim"));
            System.out.println("Hardware launch refusals: " + firing.since(firingMark, "turret_launch_refused"));
            System.out.println("Generated pose after discharge: " + read("stellurgytest vs ship-info " + a.dim + " id " + a.id).raw());
            System.out.println("Reference pose after discharge: " + read("stellurgytest vs ship-info " + b.dim + " id " + b.id).raw());
            double generatedRounds = discharge.change(rows -> equipment(rows.get(0), "stellurgy:turret").integer("shots"));
            double manualRounds = discharge.change(rows -> equipment(rows.get(1), "stellurgy:turret").integer("shots"));
            double generatedBalance = discharge.change(rows -> paidEnergy(rows.get(0)));
            double manualBalance = discharge.change(rows -> paidEnergy(rows.get(1)));
            assertTrue("Ordinary and generated guns must deliver the same paid finite capability: " + discharge,
                    new JsonParser().parse(authored.object("blocks")).equals(new JsonParser().parse(handBuilt.object("blocks")))
                            && generatedGun.integer("energyPerShot") == gun.integer("energyPerShot")
                            && generatedRounds == rounds && manualRounds == rounds
                            && generatedBalance == 0 && manualBalance == 0);
        } finally {
            try {
                if (generated != null) arrange("stellurgytest vs destroy-ship " + generated.dim + " " + generated.id);
                if (manual != null) arrange("stellurgytest vs destroy-ship " + manual.dim + " " + manual.id);
            } finally { arrange("stellurgytest space release " + cell).requireOk("release this comparison's cell occupant"); }
        }
    }

    /** Native operating-hardware arrangement; no generator is used for the hand-built reference. */
    private PoweredHull poweredHull(FixtureSite site, boolean generated) throws Exception {
        site.requireClear(command -> arrange(command).raw(), 4, 4, "the powered craft's complete box");
        Events lifecycle = new Events(command -> read(command).raw(),
                ticks -> GameTicks.advance(client(), GameTicks.server(), ticks), evictionReports());
        long mark = lifecycle.markInstrumented();
        if (generated) act("stellurgy craft assemble harness:powered " + site.dim + " " + site.x + " " + site.y + " " + site.z);
        else {
            // Six physical walls, independent of the archetype generator's packing algorithm.
            wall(site, 0, 0, 0, 8, 0, 6);
            wall(site, 0, 4, 0, 8, 4, 6);
            wall(site, 0, 1, 0, 0, 3, 6);
            wall(site, 8, 1, 0, 8, 3, 6);
            wall(site, 1, 1, 0, 7, 3, 0);
            wall(site, 1, 1, 6, 7, 3, 6);
            hardwareBlock(site, 1, 1, 1, "stellurgy:advancedflightcomputer");
            hardwareBlock(site, 2, 1, 1, "libvulpes:structuremachine");
            hardwareBlock(site, 3, 1, 1, "libvulpes:structuremachine");
            hardwareBlock(site, 4, 1, 1, "stellurgy:shipaicore");
            hardwareBlock(site, 1, 4, 1, "libvulpes:forgepoweroutput");
            hardwareBlock(site, 2, 4, 1, "stellurgy:turret");
            hardwareBlock(site, 3, 4, 1, "stellurgy:gunbarrel");
            hardwareBlock(site, 4, 4, 1, "stellurgy:gunbarrel");
            hardwareBlock(site, 5, 4, 1, "stellurgy:gunammofeed");
            hardwareBlock(site, 6, 4, 1, "stellurgy:guncooling");
            // The turret's own FE buffer is the reserve this scenario spends, and the hand-built
            // reference has no generator to fill an output plug: an output plug's world-facing
            // capability refuses intake by design (its generator path is acceptEnergy, behind the
            // capability), so a world-side inject into it answers accepted:0 under ok:true. Charging
            // the turret directly is the state the generated hull reaches through its authored
            // supply part, which the output plug pushes to its neighbour before the survey reads.
            Reply supply = arrange("stellurgytest energy inject " + site.dim + " " + (site.x + 2) + " " + (site.y + 4) + " " + (site.z + 1) + " 1000");
            ArrangementFailure.requireArranged("the hand-built finite supply must be taken whole: " + supply.raw(),
                    supply.integer("accepted") == 1000);
            arrange("stellurgytest craft-built " + site.dim + " " + site.x + " " + site.y + " " + site.z
                    + " " + (site.x + 8) + " " + (site.y + 4) + " " + (site.z + 6)).requireOk("arrange the hand-built reference hull");
        }
        String named = lifecycle.awaitRecordWithFields(mark, "ship_lifecycle", "the powered hull's ordinary handover", Weapons.ARRANGEMENT_TICKS,
                "edge", "named", "cause", "ASSEMBLED", "dim", String.valueOf(site.dim));
        String id = Events.text(named, "durable");
        // Give each comparison hull its stated pose. Its flight computer subsequently enables physics.
        arrange("stellurgytest vs teleport-ship-by-id " + site.dim + " " + id + " " + (site.x + 4) + " " + (site.y + 2) + " " + (site.z + 3))
                .requireOk("place this comparison hull at its allocated pose");
        PoweredHull hull = new PoweredHull(site.dim, id);
        Reply gun = equipment(physical(hull), "stellurgy:turret");
        int[] p = gun.blockPos("position");
        Weapons.awaitAssembled(lifecycle, mark, p[0], p[1], p[2], 4, "the four declared gun parts are counted");
        return hull;
    }

    private void wall(FixtureSite site, int x0, int y0, int z0, int x1, int y1, int z1) throws Exception {
        arrange("stellurgytest fill " + site.dim + " " + (site.x + x0) + " " + (site.y + y0) + " " + (site.z + z0)
                + " " + (site.x + x1) + " " + (site.y + y1) + " " + (site.z + z1) + " minecraft:stone").requireOk("lay the hand-built wall");
    }

    private void hardwareBlock(FixtureSite site, int x, int y, int z, String block) throws Exception {
        String at = (site.x + x) + " " + (site.y + y) + " " + (site.z + z);
        arrange("stellurgytest fill " + site.dim + " " + at + " " + at + " " + block).requireOk("place ordinary hardware");
    }

    private Reply physical(PoweredHull hull) throws Exception {
        Reply reading = read("stellurgytest craft-reading " + hull.dim + " " + hull.id);
        ArrangementFailure.requireArranged("the named powered hull must be observable: " + reading.raw(), reading.bool("surveyAvailable"));
        return reading;
    }

    /** Identity/position reader shared by the hardware scenarios, not a second layout oracle. */
    private Reply equipment(Reply reading, String block) {
        Reply found = null;
        for (String row : reading.objectArray("equipment")) {
            Reply item = Reply.of(row);
            // The producer always writes the block on every equipment row: the survey names each
            // tile by its block's registry name first, before anything else about it.
            if (!block.equals(item.text("block"))) continue;
            ArrangementFailure.requireArranged("the named equipment must be unique: " + block, found == null);
            found = item;
        }
        ArrangementFailure.requireArranged("the hull must contain its named equipment: " + block + " " + reading.raw(), found != null);
        return found;
    }

    private int storedEnergy(Reply reading) {
        return equipment(reading, "libvulpes:forgepoweroutput").integer("energyStored")
                + equipment(reading, "stellurgy:turret").integer("energyStored");
    }

    private int paidEnergy(Reply reading) {
        Reply gun = equipment(reading, "stellurgy:turret");
        return storedEnergy(reading) + gun.integer("shots") * gun.integer("energyPerShot");
    }

    private void pointBeyondOwnHull(PoweredHull hull) throws Exception {
        int[] gun = equipment(physical(hull), "stellurgy:turret").blockPos("position");
        // An outward diagonal clears the roof instead of grazing the aft roof edge at muzzle standoff.
        Reply aim = read("stellurgytest vs to-world " + hull.dim + " id " + hull.id + " " + (gun[0] + 0.5)
                + " " + (gun[1] + 0.5 + 2 * 7) + " " + (gun[2] + 0.5 + 2 * 7)).requireOk("resolve the hull's own known firing point");
        arrange("stellurgytest turret target " + hull.dim + " " + gun[0] + " " + gun[1] + " " + gun[2]
                + " " + aim.number("worldX") + " " + aim.number("worldY") + " " + aim.number("worldZ")).requireOk("give the gun its point target");
    }

    private static final class PoweredHull {
        final int dim;
        final String id;
        PoweredHull(int dim, String id) { this.dim = dim; this.id = id; }
    }

    /** Finite FE output and a four-part thrower; all six exterior modules explicitly name the roof. */
    private String poweredDescription() {
        JsonObject json = new JsonParser().parse(description(true)).getAsJsonObject();
        json.addProperty("id", "harness:powered");
        JsonArray parts = json.getAsJsonArray("parts");
        JsonObject output = part("harness:supply", "stellurgy:surface_up", 1, "libvulpes:forgepoweroutput");
        output.addProperty("tileNbt", "{energy:1000}");
        parts.add(output);
        parts.add(part("harness:gun", "stellurgy:surface_up", 1, "stellurgy:turret"));
        parts.add(part("harness:barrels", "stellurgy:surface_up", 2, "stellurgy:gunbarrel"));
        parts.add(part("harness:feed", "stellurgy:surface_up", 1, "stellurgy:gunammofeed"));
        parts.add(part("harness:cooling", "stellurgy:surface_up", 1, "stellurgy:guncooling"));
        return json.toString();
    }

    /** Same declared physical drivers, but no computer: refusal occurs after formation and crew seating. */
    private String refusedDescription(boolean core) {
        JsonObject json = new JsonParser().parse(description(core)).getAsJsonObject();
        json.addProperty("id", core ? "harness:refused-core" : "harness:refused-crew");
        JsonArray parts = json.getAsJsonArray("parts");
        parts.remove(0);
        JsonObject cargo = part("harness:cargo", "stellurgy:block", 1, "minecraft:chest");
        cargo.addProperty("tileNbt", "{Items:[{Slot:0b,id:\"minecraft:diamond\",Count:64b,Damage:0s}]}");
        parts.add(cargo);
        JsonObject hatch = part("harness:embedded-cargo", "stellurgy:block", 1, "libvulpes:hatch");
        hatch.getAsJsonObject("state").getAsJsonObject("properties").addProperty("varient", "0");
        hatch.addProperty("tileNbt", "{size:4,outputItems:[{Slot:0b,id:\"minecraft:diamond\",Count:64b,Damage:0s}]}");
        parts.add(hatch);
        return json.toString();
    }

    /** Fixture data, not a saved hull: ordinary roles, mount classes and native structure materials. */
    private String description(boolean core) {
        JsonObject json = new JsonParser().parse("{\"generator\":{\"type\":\"stellurgy:box\",\"width\":9,\"height\":5,"
                + "\"length\":7,\"shellThickness\":1,\"shell\":{\"block\":\"minecraft:stone\",\"properties\":{}}},"
                + "\"doctrine\":{\"minimumIntervalTicks\":2,\"cadenceTicks\":20,"
                + "\"tolerance\":{\"firstDamageFraction\":0.2,\"secondDamageFraction\":0.4,\"forgivenessFractionPerTick\":0},"
                + "\"partThresholds\":{},\"rungs\":[{\"label\":\"idle\",\"when\":[],\"commands\":{"
                + "\"name\":\"harness:idle\",\"motion\":\"RETAIN\",\"rangeBlocks\":0,\"weapons\":\"HOLD_FIRE\","
                + "\"sensors\":\"RETAIN\",\"classification\":\"RETAIN\",\"maximumContactAgeTicks\":0}}]}}").getAsJsonObject();
        json.addProperty("id", core ? "harness:core" : "harness:crew");
        json.addProperty("driver", core ? "CORE" : "CREWED");
        if (!core) json.addProperty("crewNbt", "{}");
        JsonArray parts = new JsonArray();
        parts.add(part("harness:computer", "stellurgy:block", 1, "stellurgy:advancedflightcomputer"));
        parts.add(part("harness:driver", core ? "stellurgy:multiblock" : "stellurgy:block", 1,
                core ? "stellurgy:shipaicore" : "stellurgy:pilotseat"));
        if (core) parts.add(part("harness:support", "stellurgy:material", 2, "libvulpes:structuremachine"));
        json.add("parts", parts);
        return json.toString();
    }

    private JsonObject part(String role, String mount, int count, String block) {
        JsonObject part = new JsonObject();
        part.addProperty("role", role);
        part.addProperty("mountClass", mount);
        part.addProperty("count", count);
        JsonObject state = new JsonObject();
        state.addProperty("block", block);
        state.add("properties", new JsonObject());
        part.add("state", state);
        part.addProperty("tileNbt", "{}");
        return part;
    }
}
