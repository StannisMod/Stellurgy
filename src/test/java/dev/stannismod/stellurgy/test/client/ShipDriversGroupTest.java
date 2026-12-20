package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Wait;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;
import org.junit.FixMethodOrder;
import org.junit.runners.MethodSorters;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Physical driver hosts share one client boot. No existing group owns crew boarding and powered
 * control-station capture. Fixtures arrange hardware; interactions enter through the real player's
 * controller and packet. A mechanics-only addon tool consumes the published DriverOrders API and
 * is absent from e2e/M1 children. Controlled receipts exercise behaviour selection; this group does
 * not cover survival construction, native acquisition or authored encounter spawning.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class ShipDriversGroupTest extends AbstractSharedClientTest {
    @Override
    protected String subsystem() { return "ship-drivers"; }

    @Override
    protected boolean clientNeedsFramebuffer() { return true; }

    /** An empty core is hardware aboard the captured hull, not a second pilot seat. */
    @Test
    @Pins("MECH-DRV-04")
    @RedWitness(member = "TileRocketAssemblingMachine#scanRocket", at = "else if (tile instanceof TilePilotSeat) {",
            replacedBy = "else if (tile instanceof TilePilotSeat || tile instanceof dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore) {",
            fails = "a starved core beside the pilot seat must not prevent assembly", on = "2026-11-26",
            verdict = "A captured hull's inert core is not counted as a second pilot station during assembly")
    public void aStarvedCoreCanBeAssembledBesideAnOrdinaryPilotSeat() throws Exception {
        FixtureSite site = site();
        WarShip ship = buildThroughAssemblerControls(site, builder -> {
            int x = site.x + 3, y = site.y + 5, z = site.z + 3;
            placeInOverworld(x, y, z, "stellurgy:shipaicore");
            placeInOverworld(x - 1, y, z, "libvulpes:structureMachine");
            placeInOverworld(x - 2, y, z, "libvulpes:structureMachine");
            placeInOverworld(x, y, z - 1, "stellurgy:pilotseat");
        }, "a starved core beside the pilot seat must not prevent assembly");
        disposeOfShipAtEnd(ship.vsShip);
    }

    /** Native client assembly instrument; the callback only arranges the unassembled hardware. */
    private WarShip buildThroughAssemblerControls(FixtureSite site, WarShip.BeforeAssembly before,
                                                  String what) throws Exception {
        int[] builder = RocketFixture.placeAt(site, c -> arrange(c).raw(), "with-pilot-seat", 4, 12,
                what);
        before.run(builder);
        String durable = arrange("stellurgytest driver name-computer 0 " + (site.x + 2) + " "
                + (site.y + 4) + " " + (site.z + 3)).requireOk().text("shipId");
        Reply power = arrange("stellurgytest energy inject 0 " + builder[0] + " " + builder[1] + " " + builder[2]
                + " " + Integer.MAX_VALUE).requireOk();
        ArrangementFailure.requireArranged("the native build must start with its actual battery full: " + power,
                power.integer("stored") == power.integer("max"));
        // The launchpad already supplies the floor here; replacing it would break the pad scan.
        standOnFloorTheClientHolds(builder[0] + .5, builder[1], builder[2] + 2.5, 180, 0,
                "stand beside the assembler's actual controls");
        emptyTheHandOnClient("open the assembler without a held block");
        long opened = clientEvents().mark();
        bot().interactBlock(builder[0], builder[1], builder[2]);
        clientEvents().awaitRecordWithFields(opened, "client_gui_opened",
                "the assembler's controls must open on the client", 200, "gui", "GuiModular", "cancelled", "false");
        long pressed = serverEvents().markInstrumented();
        Reply.of(bot().clickButtonAt(1).toString()).requireOk();
        String position = builder[0] + "," + builder[1] + "," + builder[2];
        serverEvents().awaitRecordWithFields(pressed, "assembler_command_received",
                "the real Build button must reach this assembler", 200, "pos", position, "id", "1");
        String completed = serverEvents().awaitRecordWithField(pressed, "rocket_assembled", "pos", position,
                "the powered assembler must finish its native build attempt", 2000);
        assertEquals(what, "FINISHED",
                Events.text(completed, "status"));
        return WarShip.observeAssembly(serverEvents(), commands(), pressed, durable, what);
    }

    /** The crew's equipment policy, observed through an ordinary environmental death. */
    @Test
    @Pins("MECH-DRV-06")
    @RedWitness(member = "EntityCrewMember#EntityCrewMember", at = "setDropChance(slot, 2.0F);",
            replacedBy = "setDropChance(slot, 0.0F);", fails = "ordinary crew death must drop exactly one equipped credential",
            on = "2026-11-26", verdict = "Environmental death preserves the physical credential as loot")
    public void crewDeathDropsTheEquippedCredential() throws Exception {
        FixtureSite site = site();
        site.requireClear(c -> arrange(c).raw(), 0, 4, "a floor and crew body for environmental equipment loot");
        boolean previousNpcs = arrange("stellurgytest driver allow-npcs true").requireOk().bool("previous");
        String previousLoot = read("stellurgytest gamerule get doMobLoot").requireOk().text("value");
        String[] uuid = {null};
        try (AutoCloseable restoreLoot = () -> { arrange("gamerule doMobLoot " + previousLoot); };
             AutoCloseable restoreNpcs = () -> { arrange("stellurgytest driver allow-npcs " + previousNpcs).requireOk(); };
             AutoCloseable removeBody = () -> { if (uuid[0] != null) arrange("kill " + uuid[0]); }) {
            arrange("gamerule doMobLoot true");
            arrange("stellurgytest fill 0 " + site.x + " " + site.y + " " + site.z + " "
                    + (site.x + 4) + " " + site.y + " " + (site.z + 4) + " minecraft:stone").requireOk();
            standOnFloorTheClientHolds(site.x + 2.5, site.y + 1, site.z + 3.5, 180, 20,
                    "stand within interaction reach of the crew body");
            long spawned = clientEvents().mark();
            Reply created = arrange("stellurgytest entity spawn 0 " + (site.x + 2.5) + " " + (site.y + 1)
                    + " " + (site.z + 1.5) + " stellurgy:crewmember").requireOk();
            ArrangementFailure.requireArranged("loot fixture must spawn its own body: " + created, created.bool("spawned"));
            int id = created.integer("entityId");
            uuid[0] = read("stellurgytest driver crew 0 " + id).requireOk().text("uuid");
            clientEvents().awaitField(spawned, "entity_joined_world", "e", id,
                    "receive the crew body before offering equipment", 200);
            Reply aimed = Reply.of(bot().reportMouseOver().toString());
            ArrangementFailure.requireArranged("equipment gift must aim at this crew body: " + aimed,
                    "ENTITY".equals(aimed.text("typeOfHit")) && aimed.integer("entityId") == id);
            offerCredentialToAimedCrew("crew-loot-credential");
            Reply equipped = read("stellurgytest driver crew 0 " + id).requireOk();
            ArrangementFailure.requireArranged("loot subject must actually carry its credential: " + equipped,
                    "crew-loot-credential".equals(equipped.text("offhandCode")));
            long death = serverEvents().markInstrumented();
            // One HP and two seconds of fire are input; vanilla ticks perform damage and death.
            arrange("stellurgytest driver health-and-fire 0 " + id + " 1 2").requireOk();
            serverEvents().awaitField(death, "crew_death_entered", "uuid", uuid[0],
                    "ordinary fire damage must reach this body's native death path", 200);
            List<String> loot = Events.recordsWhere(serverEvents().since(death, "crew_loot_spawned"), "uuid", uuid[0]);
            assertEquals("ordinary crew death must drop exactly one equipped credential", 1, loot.size());
            String dropped = loot.get(0);
            assertEquals("equipment loot must actually enter the world", "true", Events.text(dropped, "accepted"));
            assertEquals("the dropped item must be the equipped physical device", equipped.text("offhand"), Events.text(dropped, "item"));
            assertEquals("death loot must retain the equipped credential", equipped.text("offhandCode"), Events.text(dropped, "code"));
            assertEquals("death must not duplicate the equipped device", 1, (int) Events.number(dropped, "count"));
            // Native death owns removal now; do not issue a later kill against an expired corpse.
            uuid[0] = null;
        }
    }

    /** The native substrate moves a formed structure; no post-move repair can replace this reading. */
    @Test
    @Pins("INV-LVP-20")
    @RedWitness(member = "TilePointer#writeToNBTHelper", at = "masterBlockPos.subtract(pos).toLong()",
            replacedBy = "masterBlockPos.toLong()", fails = "relocation must preserve the part-to-master displacement",
            on = "2026-11-27", verdict = "Native assembly carries formed part links in the tile's new frame")
    public void formedCoreKeepsItsPartsBoundDuringAssembly() throws Exception {
        FixtureSite site = site();
        long moved = serverEvents().markInstrumented();
        WarShip ship = buildThroughAssemblerControls(site, builder -> {
            int x = site.x + 3, y = site.y + 5, z = site.z + 3;
            placeInOverworld(x, y, z, "stellurgy:shipaicore");
            placeInOverworld(x - 1, y, z, "libvulpes:structureMachine");
            placeInOverworld(x - 2, y, z, "libvulpes:structureMachine");
            placeInOverworld(x, y - 1, z - 2, "minecraft:stone");
            standOnFloorTheClientHolds(x + .5, y, z - 1.5, 0, 0,
                    "stand beside the unassembled multiblock controller");
            emptyTheHandOnClient("form the core before the substrate relocates it");
            long formation = serverEvents().markInstrumented();
            bot().interactBlock(x, y, z);
            serverEvents().awaitRecordWithFields(formation, "ship_ai_core_operation",
                    "the core must be formed before assembly copies its parts", 200,
                    "at", x + "," + y + "," + z, "complete", "true");
        }, "formed AI-core relocation");
        disposeOfShipAtEnd(ship.vsShip);
        Reply model = read("stellurgytest vs flight-model-by-id 0 " + ship.vsShip).requireOk();
        ArrangementFailure.requireArranged("relocated core fixture needs its exact computer: " + model, model.bool("found"));
        String records = serverEvents().since(moved, "multiblock_part_relocated");
        for (int part = 1; part <= 2; part++) {
            String at = (model.integer("afcX") + 1 - part) + "," + (model.integer("afcY") + 1) + "," + model.integer("afcZ");
            List<String> copies = Events.recordsWhere(records, "at", at);
            ArrangementFailure.requireArranged("native relocation must observe this exact casing: " + at + " " + records,
                    copies.size() == 1);
            String copy = copies.get(0);
            ArrangementFailure.requireArranged("the fixture must actually change the part's coordinate frame: " + copy,
                    model.integer("afcX") != site.x + 2 || model.integer("afcY") != site.y + 4
                            || model.integer("afcZ") != site.z + 3);
            for (String axis : new String[]{"X", "Y", "Z"}) {
                assertEquals("relocation must preserve the part-to-master displacement: " + axis + " " + copy,
                        model.integer("afc" + axis) + ("Z".equals(axis) ? 0 : 1),
                        Events.number(copy, "newMaster" + axis), 0.0);
            }
        }
    }

    /** A real lead boards a real body; assembly must repair that body's physical seat binding. */
    @Test
    @Pins({"MECH-DRV-01", "MECH-DRV-06"})
    @RedWitness(member = "AboardBodies#capture",
            at = "!(body instanceof dev.stannismod.stellurgy.entity.EntityCrewMember)",
            replacedBy = "(body instanceof dev.stannismod.stellurgy.entity.EntityCrewMember)",
            fails = "the flying ship must carry its seated NPC into space", on = "2026-11-27",
            verdict = "A seated physical crew body participates in the real crossing capture")
    @RedWitness(member = "dev.stannismod.stellurgy.ship.assembly.ShipAssembly#retainSeatedBodies",
            at = "else if (passenger instanceof EntityCrewMember)",
            replacedBy = "else if (false && passenger instanceof EntityCrewMember)",
            fails = "assembly must retain this NPC pilot", on = "2026-12-17",
            verdict = "The assembled ship retains its already seated NPC")
    @RedWitness(member = "AboardBodies#release", at = "restored.dimension = dstWorld.provider.getDimension();",
            replacedBy = "", fails = "a restored body's saved dimension must agree with the world that received it",
            on = "2026-11-26", verdict = "A cross-world restore rebases the native entity dimension")
    @RedWitness(member = "EntityCrewMember#processInteract", at = "ItemStack carried = offered.copy();",
            replacedBy = "ItemStack carried = new ItemStack(offered.getItem());",
            fails = "a crew gift must preserve its physical credential", on = "2026-11-26",
            verdict = "Physical credential metadata survives handover to crew equipment")
    @RedWitness(member = "EntityCrewMember#readEntityFromNBT", at = "decisionBrain.read(tag);", replacedBy = "",
            fails = "the observed carried brain must resume its saved program", on = "2026-12-07",
            verdict = "A real carried pilot restores its doctrine and resumes decisions in its observed destination chunk")
    public void ledCrewBoardsTheOrdinarySeatAndKeepsItAcrossAssembly() throws Exception {
        FixtureSite site = site();
        int[] crewId = {-1};
        String[] identity = {null};
        long[] assemblyMark = {-1}, clientAssemblyMark = {-1};
        boolean previousNpcs = arrange("stellurgytest driver allow-npcs true").requireOk().bool("previous");
        Reply originalOrbit = read("stellurgytest planet orbit-line 0").requireOk();
        // disposeCraft is declared LAST so it closes FIRST — before restoreOrbit re-widens the
        // planet's descent shell. The ship this scenario flies is parked on the entry ring sized
        // for the SHRUNK orbit line (surface + margin), and the restored line's shell reaches past
        // that ring, so a disposal left to @After races the descent crossing the restored shell
        // triggers about two seconds after the restore — measured both ways: the destroy answered
        // found:false (the crossing had already cut the ship out of the slot world) and found:true
        // with the crossing carrying the ship out before the DESTROYED announcement. Unconditional:
        // a scenario that fails mid-crossing has declared its ship too, and owes it the same order.
        try (AutoCloseable restoreOrbit = () -> {
            arrange("stellurgytest planet state-orbit-line 0 "
                    + (originalOrbit.bool("stated") ? originalOrbit.integer("line") : "unset")).requireOk();
        }; AutoCloseable restoreNpcs = () -> {
            arrange("stellurgytest driver allow-npcs " + previousNpcs).requireOk();
        }; AutoCloseable removeBody = () -> {
            if (identity[0] != null) arrange("kill " + identity[0]);
        }; AutoCloseable disposeCraft = () -> disposeOfDeclaredCraftsNow()) {
        WarShip ship = buildThroughAssemblerControls(site, builder -> {
            int sx = site.x + 3, sy = site.y + 5, sz = site.z + 3;
            // A two-block lead reach beside the fixture's existing seat; floor is arrangement.
            arrange("stellurgytest fill 0 " + (sx + 1) + " " + (sy - 1) + " " + sz
                    + " " + (sx + 1) + " " + (sy - 1) + " " + (sz + 2) + " minecraft:stone").requireOk();
            standOnFloorTheClientHolds(sx + 1.5, sy, sz + 2.5, 180, 20,
                    "stand within lead reach of the crew body");
            long held = clientEvents().mark();
            arrange("replaceitem entity @a slot.hotbar.0 minecraft:lead");
            bot().selectHotbar(0);
            clientEvents().awaitField(held, "client_slot_set", "item", "minecraft:lead",
                    "the client must receive the lead before boarding", 200);
            fenceWhatTheClientSent("select the lead before approaching crew");
            long spawned = clientEvents().mark();
            Reply created = arrange("stellurgytest entity spawn 0 " + (sx + 1.5) + " " + sy + " "
                    + (sz + .5) + " stellurgy:crewMember").requireOk();
            ArrangementFailure.requireArranged("crew body was not spawned: " + created, created.bool("spawned"));
            crewId[0] = created.integer("entityId");
            identity[0] = read("stellurgytest driver crew 0 " + crewId[0]).requireOk().text("uuid");
            // This scenario pins transport, not survival in the destination's unsealed vacuum.
            arrange("stellurgytest driver invulnerable 0 " + crewId[0] + " true").requireOk();
            clientEvents().awaitField(spawned, "entity_joined_world", "e", crewId[0],
                    "the client must receive this crew body", 200);
            // Capture the rendered body, not merely its server-side existence, before boarding.
            com.google.gson.JsonObject screen = bot().screenshot("crew-before-boarding");
            com.github.stannismod.forge.testing.TestArtefacts.keepCopy("ship-drivers", "crew-before-boarding.png",
                    java.nio.file.Paths.get(screen.get("path").getAsString()));
            Reply aimed = Reply.of(bot().reportMouseOver().toString());
            ArrangementFailure.requireArranged("lead must point at this crew body: " + aimed
                            + "; player=" + bot().reportState() + "; bodies=" + bot().reportEntities("EntityCrewMember", 8),
                    "ENTITY".equals(aimed.text("typeOfHit")) && aimed.integer("entityId") == crewId[0]);
            offerCredentialToAimedCrew("crew-credential");
            Reply equipped = read("stellurgytest driver crew 0 " + crewId[0]).requireOk();
            assertEquals("an interacted crew body must carry the offered code device", "affs:code_device", equipped.text("offhand"));
            assertEquals("a crew gift must preserve its physical credential", "crew-credential", equipped.text("offhandCode"));
            long lead = clientEvents().mark();
            arrange("replaceitem entity @a slot.hotbar.0 minecraft:lead");
            clientEvents().awaitField(lead, "client_slot_set", "item", "minecraft:lead",
                    "switch from the credential back to the ordinary lead", 200);
            bot().useMouseOver();
            fenceWhatTheClientSent("attach the ordinary lead to this body");
            Reply leashed = read("stellurgytest driver crew 0 " + crewId[0]).requireOk();
            identity[0] = leashed.text("uuid");
            ArrangementFailure.requireArranged("ordinary lead did not attach: " + leashed, leashed.bool("leashed"));

            long boarded = serverEvents().markInstrumented(), clientBoarded = clientEvents().mark();
            bot().interactBlock(sx, sy, sz);
            String accepted = serverEvents().awaitRecordWithFields(boarded, "mount",
                    "using the lead on the seat must board its nearby crew body", 200,
                    "e", Integer.toString(crewId[0]), "ok", "true");
            assertEquals("crew must use the same ordinary seat mount path", crewId[0],
                    (int) Events.number(accepted, "e"));
            clientEvents().awaitRecordWithFields(clientBoarded, "mount",
                    "the client must see the crew seated", 200,
                    "e", Integer.toString(crewId[0]), "ok", "true");
            Reply seated = read("stellurgytest driver crew 0 " + crewId[0]).requireOk();
            assertArrayEquals("crew must occupy the player's existing seat", new int[]{sx, sy, sz}, seated.intArray("seat"));
            assemblyMark[0] = serverEvents().markInstrumented();
            clientAssemblyMark[0] = clientEvents().mark();
        }, "NPC pilot assembly");
        disposeOfShipAtEnd(ship.vsShip);
            serverEvents().awaitRecordWithFields(assemblyMark[0], "crew_rebind_queue",
                    "assembly must retain this NPC pilot", 200,
                    "who", identity[0], "outcome", "rebound");
            clientEvents().awaitRecordWithFields(clientAssemblyMark[0], "mount",
                    "the client must see the NPC on the relocated seat mount", 200,
                    "e", Integer.toString(crewId[0]), "ok", "true");
            Reply relocated = read("stellurgytest driver crew 0 " + crewId[0]).requireOk();
            assertArrayEquals("assembly must bind the crew to THIS ship's relocated seat", ship.seat(),
                    relocated.intArray("seat"));
            long thinking = serverEvents().markInstrumented();
            arrange("stellurgytest driver doctrine-crew 0 " + crewId[0] + " stationkeeper 64 48 0.6 1000 20 1000 0 200").requireOk();
            serverEvents().awaitRecordWithFields(thinking, "decision", "the seated crew must evaluate through its ordinary physical port",
                    200, "driver", "crew:" + identity[0], "observerShip", ship.vsShip);
            serverEvents().awaitRecordWithFields(thinking, "motion_arrived", "the crew's ordinary hold must reach the flight computer",
                    200, "ship", ship.durable, "kind", "HOLD");
            arrange("stellurgytest driver doctrine-crew 0 " + crewId[0] + " observer 64 48 0.6 1000 20 1000 0 200").requireOk();
            long crossing = serverEvents().markInstrumented();
            // Arrange a retained player intent and a short climb; natural flight ticks perform the crossing.
            arrange("stellurgytest planet state-orbit-line 0 " + (site.y + 50)).requireOk();
            Reply intent = arrange("stellurgytest vs motion-go-to-orbit-by-id 0 " + ship.vsShip + " 0").requireOk();
            ArrangementFailure.requireArranged("the assembled computer must retain the arranged orbit intent: " + intent,
                    intent.bool("afcResolved") && "ACTIVE".equals(intent.text("state")));
            String arrival = serverEvents().awaitMatching(crossing, "entity_joined_world", events -> {
                for (String entry : Events.recordsWhere(events, "uuid", identity[0])) {
                    if (Events.number(entry, "dim") != 0) return true;
                }
                return false;
            }, "the same NPC UUID entering another world", "the flying ship must carry its seated NPC into space", 2000);
            String entered = null;
            for (String entry : Events.recordsWhere(arrival, "uuid", identity[0])) {
                if (Events.number(entry, "dim") != 0) { entered = entry; break; }
            }
            assertNotNull("a completed crossing must publish this crew body's destination", entered);
            int destination = (int) Events.number(entered, "dim");
            assertEquals("a restored body's saved dimension must agree with the world that received it",
                    destination, (int) Events.number(entered, "entityDim"));
            serverEvents().awaitRecordWithFields(crossing, "aboard_bodies_released", "the carried body must finish placement before its index is read",
                    200, "dim", Integer.toString(destination));
            long observer = clientEvents().mark();
            arrange("stellurgytest tp " + destination).requireOk();
            awaitClientDim(observer, destination, "observe the arrived crew in its loaded destination world");
            Reply ownHull = read("stellurgytest vs ship-info " + destination + " id " + ship.vsShip);
            ArrangementFailure.requireArranged("the destination observer needs the actual managed hull: " + ownHull,
                    ownHull.bool("managed"));
            long placedObserver = clientEvents().mark();
            arrange("tp @a " + ownHull.number("posX") + " " + (ownHull.number("posY") + 4) + " " + ownHull.number("posZ"));
            awaitClientPlacedNear(placedObserver, ownHull.number("posX"), ownHull.number("posZ"),
                    "keep the arrived NPC's physical chunk in the observer's normal ticking range");
            serverEvents().awaitRecordWithFields(crossing, "decision", "the observed carried brain must resume its saved program",
                    200, "driver", "crew:" + identity[0], "dim", Integer.toString(destination));
            Reply carried = read("stellurgytest driver crew-uuid " + destination + " " + identity[0]).requireOk();
            assertEquals("the restored NPC's dimension must agree with its destination world", destination,
                    carried.integer("entityDimension"));
            assertTrue("the arriving NPC must retain its pilot seat: " + carried, carried.bool("riding"));
            assertEquals("the arriving NPC must be seated on its own durable ship", ship.durable, carried.text("linkedShip"));
            assertEquals("crossing must preserve the physical credential in equipment", "crew-credential", carried.text("offhandCode"));
        }
    }

    /**
     * Loaded idle operation is paid, starvation preserves the hull, and a recharged host operates
     * again. Formation is the player's actual block interaction, not a probe calling the decision.
     */
    @Test
    @Pins({"MECH-DRV-03", "MECH-DRV-04", "MECH-DRV-05", "INV-DRV-02"})
    @RedWitness(member = "ShipControlStations#placed", at = "fresh.adoptExistingHullIdentity();", replacedBy = "",
            fails = "a repaired flight computer must retain the physical hull identity", on = "2026-11-26",
            verdict = "Repair preserves the existing ship rather than minting a new identity")
    @RedWitness(member = "ShipControlStations#placed", at = "((FlightComputerLinked) tile).linkToFlightComputer(position);",
            replacedBy = "", fails = "repair must keep the existing pilot station reserved", on = "2026-11-26",
            verdict = "Replacing the computer restores the captured seat's control reservation")
    @RedWitness(member = "TileShipAiCore#payForThisTick", at = "battery.extractEnergy(cost, false);",
            replacedBy = "", fails = "idle operation must consume configured FE on every loaded tick",
            on = "2026-11-25", verdict = "Loaded idle time consumes its configured energy")
    @RedWitness(member = "ShipControlStations#placed",
            at = "|| tile instanceof TileShipAiCore && ((TileShipAiCore) tile).hasStationPower()",
            replacedBy = "", fails = "a powered AI core must refuse a replacement seat", on = "2026-11-25",
            verdict = "A powered drone refuses a newly placed pilot seat")
    @RedWitness(member = "TilePilotSeat#linkToFlightComputer", at = "computer.controlStations().register(pos);",
            replacedBy = "", fails = "the captured station must block the recharged AI core", on = "2026-11-25",
            verdict = "Restoring power cannot take the captured control station back")
    @RedWitness(member = "TileShipAiCore#hasStationPower", at = "&& world.getTileEntity(pos) == this",
            replacedBy = "", fails = "a retained unloaded host must refuse operation after its replacement loads",
            on = "2026-11-27", verdict = "A retained old core port refuses a command after chunk reload")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(20)",
            why = "Twenty loaded idle ticks are the dose; consecutive production billing records measure FE per tick.")
    public void loadedIdleCorePaysAndCanRecoverFromStarvation() throws Exception {
        FixtureSite site = site();
        CoreHost host = formCore(site);
        WarShip ship = host.ship;
        Reply model = host.model, formed = host.formed;
        int x = host.x, y = host.y, z = host.z;
        String address = host.address, at = host.at;
        double[] world = host.world;
        int floorX = host.floorX, floorY = host.floorY, floorZ = host.floorZ;

        long charged = serverEvents().markInstrumented();
        arrange("stellurgytest energy inject " + address + " " + formed.integer("capacity")).requireOk();
        serverEvents().awaitRecordWithFields(charged, "ship_ai_core_operation",
                "a complete charged host must operate without an issued order", 200, "at", at, "paid", "true");
        advanceServerAndClient(20);
        List<String> bills = Events.recordsWhereAll(serverEvents().since(charged, "ship_ai_core_operation"),
                "at", at, "paid", "true");
        assertTrue("idle operation must publish consecutive paid ticks: " + bills, bills.size() >= 2);
        String first = bills.get(0), last = bills.get(bills.size() - 1);
        double ticks = Events.number(last, "worldTick") - Events.number(first, "worldTick");
        assertTrue("billing must cover more than one operating tick: " + bills, ticks > 0);
        assertEquals("idle operation must consume configured FE on every loaded tick: " + bills,
                ticks * formed.integer("operatingFEPerTick"),
                Events.number(first, "energy") - Events.number(last, "energy"), 0.0);


        long starved = serverEvents().markInstrumented();
        arrange("stellurgytest driver drain " + address + " " + formed.integer("capacity")).requireOk();
        serverEvents().awaitRecordWithFields(starved, "ship_ai_core_operation",
                "starvation must stop the physical host", 200, "at", at, "paid", "false");
        Reply stopped = read("stellurgytest driver core " + address).requireOk();
        assertFalse("a drained host must refuse operation: " + stopped, stopped.bool("operational"));
        assertTrue("starvation must preserve the hull: " + ship.info(), ship.info().bool("managed"));
        long restored = serverEvents().markInstrumented();
        arrange("stellurgytest energy inject " + address + " " + formed.integer("capacity")).requireOk();
        serverEvents().awaitRecordWithFields(restored, "ship_ai_core_operation",
                "restoring energy must resume operation", 200, "at", at, "paid", "true");

        String handle = "host-" + ship.vsShip;
        arrange("stellurgytest driver remember-core " + address + " " + handle).requireOk();
        arrange("stellurgytest driver retain-orbit-order " + address + " " + handle + " 0").requireOk();
        boolean[] unloaded = {false};
        try (AutoCloseable restore = () -> {
            arrange("stellurgytest driver forget " + handle).requireOk();
            long loadMark = serverEvents().markInstrumented();
            arrange("stellurgytest vs permaload true").requireOk();
            standOnFloorTheClientHolds(floorX + .5, floorY + 1, floorZ + .5, 0, 0,
                    "return to the controller after its chunk reload");
            if (unloaded[0]) serverEvents().awaitField(loadMark, "ship_loaded", "vsShip", ship.vsShip,
                    "restore the shared fixture's loaded ship", 200);
        }) {
            Reply beforeReload = read("stellurgytest driver remembered " + handle).requireOk();
            ArrangementFailure.requireArranged("the retained host must start as the live powered instance: " + beforeReload,
                    beforeReload.bool("currentInstance") && beforeReload.bool("operational"));
            long unloadMark = serverEvents().markInstrumented(), away = clientEvents().mark();
            // The shared server's default hold is true. Release it and leave the substrate's own unload radius.
            arrange("stellurgytest vs permaload false").requireOk();
            double awayX = world[0] + 2 * formed.number("shipUnloadDistance") + 1;
            arrange("tp @a " + awayX + " " + (floorY + 1) + " " + world[2]);
            awaitClientPlacedNear(away, awayX, world[2], "leave the ship's unload radius");
            serverEvents().awaitField(unloadMark, "ship_unloaded", "vsShip", ship.vsShip,
                    "the substrate must release this ship before its chunk can cycle", 200);
            unloaded[0] = true;
            Reply cycle = arrange("stellurgytest chunk cycle 0 " + (x >> 4) + " " + (z >> 4)).requireOk();
            ArrangementFailure.requireArranged("the old chunk must leave memory before the replacement loads: " + cycle,
                    (cycle.bool("dropped") || !cycle.bool("wasLoaded"))
                            && cycle.bool("reloaded") && !cycle.bool("sameInstance"));
            long tool = clientEvents().mark();
            arrange("replaceitem entity @a slot.hotbar.0 minecraft:stick");
            bot().selectHotbar(0);
            clientEvents().awaitField(tool, "client_slot_set", "item", "minecraft:stick",
                    "receive the addon consumer's ordinary tool", 200);
            fenceWhatTheClientSent("select the tool that holds the retained command capability");
            long ordered = serverEvents().markInstrumented();
            bot().useItem();
            Reply stale = Reply.of(serverEvents().awaitRecordWithField(ordered, "driver_retained_order", "handle", handle,
                    "the real player's item-use packet must submit the retained command", 200));
            ArrangementFailure.requireArranged("the old object must survive ordinary unload without invalidation: " + stale,
                    !stale.bool("currentInstance") && !stale.bool("invalid") && stale.bool("complete"));
            assertFalse("a retained unloaded host must refuse operation after its replacement loads: " + stale,
                    stale.bool("admitted"));
            Reply fresh = read("stellurgytest driver core " + address).requireOk();
            assertTrue("a saved powered core must operate through its real loaded replacement: " + fresh,
                    fresh.bool("operational"));
            assertArrayEquals("the loaded host must retain its physical computer link",
                    new int[]{model.integer("afcX"), model.integer("afcY"), model.integer("afcZ")},
                    fresh.intArray("computer"));
        }

        long item = clientEvents().mark();
        arrange("replaceitem entity @a slot.hotbar.0 stellurgy:pilotSeat");
        bot().selectHotbar(0);
        clientEvents().awaitField(item, "client_slot_set", "item", "stellurgy:pilotseat",
                "the player must hold the replacement pilot seat", 200);
        String stationAt = x + "," + y + "," + (z - 1);
        long denied = serverEvents().markInstrumented();
        placeAgainstFace(x, y, z, net.minecraft.util.EnumFacing.NORTH);
        serverEvents().awaitRecordWithFields(denied, "ship_control_station_refusal",
                "a powered AI core must refuse a replacement seat", 200,
                "at", stationAt, "reason", "msg.shipdriver.occupied");
        String removed = serverEvents().awaitRecordWithFields(denied, "ship_control_station_placement",
                "the refused station must leave no seat tile", 200, "at", stationAt);
        assertEquals("a live drone cannot be captured by placing one seat", "", Events.text(removed, "tile"));

        long disable = serverEvents().markInstrumented();
        arrange("stellurgytest driver drain " + address + " " + formed.integer("capacity")).requireOk();
        serverEvents().awaitRecordWithFields(disable, "ship_ai_core_operation",
                "capture first requires a stopped core", 200, "at", at, "paid", "false");
        long captured = serverEvents().markInstrumented();
        placeAgainstFace(x, y, z, net.minecraft.util.EnumFacing.NORTH);
        String admitted = serverEvents().awaitRecordWithFields(captured, "ship_control_station_placement",
                "a starved drone must accept a replacement seat", 200, "at", stationAt);
        assertEquals("capture must install the ordinary pilot station", "TilePilotSeat", Events.text(admitted, "tile"));
        assertEquals("capture must link that station to this hull's existing computer",
                model.integer("afcX") + "," + model.integer("afcY") + "," + model.integer("afcZ"),
                Events.text(admitted, "computer"));
        long contested = serverEvents().markInstrumented();
        arrange("stellurgytest energy inject " + address + " " + formed.integer("capacity")).requireOk();
        serverEvents().awaitRecordWithFields(contested, "ship_ai_core_operation",
                "restored power must not take control back from the installed seat", 200,
                "at", at, "paid", "false");
        Reply occupied = read("stellurgytest driver core " + address).requireOk();
        assertFalse("the captured station must block the recharged AI core: " + occupied, occupied.bool("operational"));

        // Arrange a broken computer, then repair it through the player's actual ItemBlock placement.
        int computerX = model.integer("afcX"), computerY = model.integer("afcY"), computerZ = model.integer("afcZ");
        placeInOverworld(computerX, computerY, computerZ, "minecraft:air");
        long replacementItem = clientEvents().mark();
        arrange("replaceitem entity @a slot.hotbar.0 stellurgy:advancedFlightComputer");
        clientEvents().awaitField(replacementItem, "client_slot_set", "item", "stellurgy:advancedflightcomputer",
                "receive the replacement computer before repairing the captured hull", 200);
        long repair = serverEvents().markInstrumented();
        placeAgainstFace(computerX, computerY + 1, computerZ, net.minecraft.util.EnumFacing.DOWN);
        serverEvents().awaitRecordWithFields(repair, "ship_control_station_placement",
                "the ItemBlock must install the replacement computer", 200,
                "at", computerX + "," + computerY + "," + computerZ, "tile", "TileAdvancedFlightComputer");
        Reply repaired = read("stellurgytest driver core " + address).requireOk();
        assertTrue("a repaired flight computer must retain the physical hull identity: " + repaired,
                repaired.has("computerShip"));
        assertEquals("a repaired flight computer must retain the physical hull identity", ship.durable,
                repaired.text("computerShip"));
        assertFalse("repair must keep the existing pilot station reserved: " + repaired, repaired.bool("operational"));
    }

    private static final class CoreHost {
        WarShip ship;
        Reply model, formed;
        int x, y, z, floorX, floorY, floorZ;
        String address, at;
        double[] world;
    }

    /** Shared hardware construction and the actual player's multiblock-formation interaction. */
    private CoreHost formCore(FixtureSite site) throws Exception {
        return formCore(site, builder -> { });
    }

    private CoreHost formCore(FixtureSite site, WarShip.BeforeAssembly extra) throws Exception {
        CoreHost host = new CoreHost();
        host.ship = WarShip.build(serverEvents(), commands(), site, builder -> {
            placeInOverworld(site.x + 3, site.y + 5, site.z + 3, "stellurgy:shipAiCore");
            placeInOverworld(site.x + 2, site.y + 5, site.z + 3, "libvulpes:structureMachine");
            placeInOverworld(site.x + 1, site.y + 5, site.z + 3, "libvulpes:structureMachine");
            extra.run(builder);
        }, "physical AI host");
        disposeOfShipAtEnd(host.ship.vsShip);
        host.ship.parkAt(site.x + 3, site.y + 4, site.z + 3, 1.0);
        host.model = read("stellurgytest vs flight-model-by-id 0 " + host.ship.vsShip).requireOk();
        ArrangementFailure.requireArranged("assembled host has no flight computer: " + host.model, host.model.bool("found"));
        host.x = host.model.integer("afcX") + 1;
        host.y = host.model.integer("afcY") + 1;
        host.z = host.model.integer("afcZ");
        host.address = "0 " + host.x + " " + host.y + " " + host.z;
        host.at = host.x + "," + host.y + "," + host.z;
        host.world = host.ship.toWorld(host.x, host.y, host.z);
        host.floorX = (int) Math.floor(host.world[0]);
        host.floorY = (int) Math.floor(host.world[1]) - 1;
        host.floorZ = (int) Math.floor(host.world[2]) - 2;
        placeInOverworld(host.floorX, host.floorY, host.floorZ, "minecraft:stone");
        standOnFloorTheClientHolds(host.floorX + .5, host.floorY + 1, host.floorZ + .5, 0, 0,
                "stand beside the AI controller");
        emptyTheHandOnClient("form the controller with an empty hand");
        long formation = serverEvents().markInstrumented();
        bot().interactBlock(host.x, host.y, host.z);
        serverEvents().awaitRecordWithFields(formation, "ship_ai_core_operation",
                "the player's interaction must form the physical core", 200, "at", host.at, "complete", "true");
        host.formed = read("stellurgytest driver core " + host.address).requireOk();
        ArrangementFailure.requireArranged("the fixture must start unpowered: " + host.formed, !host.formed.bool("operational"));
        return host;
    }

    @Test
    @Pins({"MECH-DEC-01", "MECH-DEC-02", "INV-DEC-02", "INV-DEC-03"})
    @RedWitness(member = "DecisionEvents#onPicture",
            at = "manager.decisionWakes().observe(event.observer, event, clock());", replacedBy = "{ }",
            fails = "measurement changes must wake the native brain through predicates", on = "2026-12-07",
            verdict = "A new measurement wakes the physical decision host before its slow cadence")
    @RedWitness(member = "DecisionBrain#update", at = "|| !eligible.getAsBoolean()", replacedBy = "",
            fails = "a starved physical host must not evaluate its ladder", on = "2026-12-07",
            verdict = "A physical host stops decisions while its ordinary power admission is unavailable")
    @RedWitness(member = "ConsoleShipOrder#commands", at = "case SCAN: sensors = SensorMode.ACTIVE; break;",
            replacedBy = "case SCAN: break;", fails = "ordinary console command must be admitted:",
            on = "2026-12-07", verdict = "A native operator scan command reaches the same sensor slot as autonomous scanning")
    @RedWitness(member = "TileWeaponConsole#issueShipOrder", at = "computer.controlStations().refusalFor(pos).isPresent()",
            replacedBy = "false", fails = "a live AI core must reserve motion against console orders", on = "2026-12-07",
            verdict = "Console motion cannot bypass a live core; starvation permits the same ordinary order")
    public void decisionDataChangesTheSameHullWithoutLiveTargetTruth() throws Exception {
        FixtureSite site = site();
        CoreHost host = formCore(site, builder -> {
            placeInOverworld(site.x + 3, site.y + 5, site.z + 4, "stellurgy:weaponconsole");
            placeInOverworld(site.x + 3, site.y + 5, site.z + 5, "stellurgy:firecontrolsensor");
        });
        arrange("stellurgytest energy inject " + host.address + " " + host.formed.integer("capacity")).requireOk();
        exerciseDecisionReceipts(host.ship, host.address, host.at, host.formed.integer("capacity"));
        exercisePlayerShipOrders(host);
    }

    /** Controlled sensor input, native host ticks and the ordinary guidance consumer; no target body exists. */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(40)",
            why = "Two minimum decision intervals while the physical host is starved measure absence of selections.")
    private void exerciseDecisionReceipts(WarShip ship, String address, String at, int capacity) throws Exception {
        long configured = serverEvents().markInstrumented();
        arrange("stellurgytest driver doctrine-core " + address + " defender 64 48 0.6 1000 20 1000 0 200").requireOk();
        serverEvents().awaitRecordWithFields(configured, "decision", "the native host must evaluate its installed ladder",
                200, "observerShip", ship.vsShip, "behaviour", "stellurgy:ignore");
        long poor = serverEvents().markInstrumented();
        arrange("stellurgytest driver receipt " + address + " unknown 32 0.2 2000 1").requireOk();
        String scanning = serverEvents().awaitRecordWithFields(poor, "decision", "measurement changes must wake the native brain through predicates",
                200, "observerShip", ship.vsShip, "behaviour", "stellurgy:scan");
        boolean eventWoke = false;
        for (com.google.gson.JsonElement wake : new com.google.gson.JsonParser().parse(scanning).getAsJsonObject()
                .getAsJsonObject("audit").getAsJsonArray("wakes"))
            eventWoke |= "PREDICATE_EVENT".equals(wake.getAsString());
        assertTrue("measurement changes must wake the native brain through predicates", eventWoke);
        serverEvents().awaitRecordWithFields(poor, "motion_arrived", "ordinary guidance must hold the measured phantom without a live target lookup",
                200, "ship", ship.durable, "kind", "HOLD");
        long resolved = serverEvents().markInstrumented();
        Reply receipt = arrange("stellurgytest driver receipt " + address + " unknown 32 0.9 2000 1").requireOk();
        serverEvents().awaitRecordWithFields(resolved, "decision", "resolved yellow must cease scanning without a hostile act",
                200, "observerShip", ship.vsShip, "behaviour", "stellurgy:ignore");
        long launch = serverEvents().markInstrumented();
        act("stellurgytest shot fire 0 " + receipt.number("originX") + " " + receipt.number("originY") + " "
                + receipt.number("originZ") + " -0.01 0 0 1 1").requireOk();
        serverEvents().awaitRecordWithFields(launch, "decision", "a real observed hostile launch must wake the attack rung",
                200, "observerShip", ship.vsShip, "behaviour", "stellurgy:attack");
        long surveyor = serverEvents().markInstrumented();
        arrange("stellurgytest driver doctrine-core " + address + " surveyor 64 48 0.6 1000 20 1000 0 200").requireOk();
        serverEvents().awaitRecordWithFields(surveyor, "decision", "the same hull and held hostile stimulus must select the surveyor's escape",
                200, "observerShip", ship.vsShip, "behaviour", "stellurgy:flee");
        assertEquals("flee must issue the ordinary route intent", "GO_TO",
                read("stellurgytest vs motion-read-by-id 0 " + ship.vsShip).requireOk().text("kind"));
        long hold = serverEvents().markInstrumented();
        arrange("stellurgytest driver doctrine-core " + address + " stationkeeper 64 48 0.6 1000 20 20 0 200").requireOk();
        serverEvents().awaitRecordWithFields(hold, "motion_arrived", "stop the escape through ordinary hold before the power experiment",
                200, "ship", ship.durable, "kind", "HOLD");
        long drained = serverEvents().markInstrumented();
        arrange("stellurgytest driver drain " + address + " " + capacity).requireOk();
        serverEvents().awaitRecordWithFields(drained, "ship_ai_core_operation", "the decision experiment needs a stopped physical host",
                200, "at", at, "paid", "false");
        double before = read("stellurgytest driver decision-core " + address).requireOk().number("decisions");
        advanceServerAndClient(40);
        assertEquals("a starved physical host must not evaluate its ladder", before,
                read("stellurgytest driver decision-core " + address).requireOk().number("decisions"), 0);
        long resumed = serverEvents().markInstrumented();
        arrange("stellurgytest energy inject " + address + " " + capacity).requireOk();
        serverEvents().awaitRecordWithFields(resumed, "decision", "power restoration must resume the same physical brain",
                200, "observerShip", ship.vsShip, "behaviour", "stellurgy:ignore");
        arrange("stellurgytest driver remove-receipt " + address + " unknown").requireOk();
        arrange("stellurgytest driver doctrine-core " + address + " observer 64 48 0.6 1000 20 1000 0 200").requireOk();
    }

    /** Native GUI/packet path for the ordinary single-slot commands that compose a behaviour. */
    private void exercisePlayerShipOrders(CoreHost host) throws Exception {
        Reply receipt = arrange("stellurgytest driver receipt " + host.address + " operator 32 0.9 4000 1").requireOk();
        int x = host.x, y = host.y, z = host.z + 1;
        double[] position = host.ship.toWorld(x, y, z);
        int floorX = (int) Math.floor(position[0]), floorY = (int) Math.floor(position[1]) - 1,
                floorZ = (int) Math.floor(position[2]) - 2;
        placeInOverworld(floorX, floorY, floorZ, "minecraft:stone");
        standOnFloorTheClientHolds(floorX + .5, floorY + 1, floorZ + .5, 0, 0, "stand within reach of the ship console");
        emptyTheHandOnClient("open ordinary ship commands");
        long opened = clientEvents().mark();
        bot().interactBlock(x, y, z);
        clientEvents().awaitRecordWithField(opened, "client_console_readout", "pos", x + "," + y + "," + z,
                "the console must receive its real server readout", 200);
        long picture = clientEvents().mark();
        Reply.of(bot().clickButtonAt(5).toString()).requireOk();
        // Read once, before the wait: the subject is a property of the receipt already held, not of
        // the records the wait polls, so a read inside the predicate would refuse on the instrument
        // instead of waiting.
        String subject = receipt.text("subject");
        String held = clientEvents().awaitMatching(picture, "tactical_display_received",
                records -> receiptRow(records, subject) >= 0, "the controlled receipt in the actual contact list",
                "the player's picture must contain the held receipt before selection", 200);
        int row = receiptRow(held, subject);
        Reply screen = Reply.of(bot().reportState().toString()).requireOk();
        int left = screen.integer("guiLeft"), top = screen.integer("guiTop");
        for (int page = 0; page < row / 4; page++) bot().clickScreenPoint(left + 164, top + 152, 0);
        bot().clickScreenPoint(left + 24, top + 43 + row % 4 * 23, 0);
        bot().clickScreenPoint(left + 120, top + 32, 0);
        bot().clickScreenPoint(left + 24, top + 54, 0);
        bot().typeText("64");
        bot().clickScreenPoint(left + 112, top + 54, 0);
        bot().typeText("50");
        com.google.gson.JsonObject shot = bot().screenshot("task393-ship-orders");
        com.github.stannismod.forge.testing.TestArtefacts.keepCopy("ship-drivers", "task393-ship-orders.png",
                java.nio.file.Paths.get(shot.get("path").getAsString()));
        Reply active = read("stellurgytest driver core " + host.address).requireOk();
        ArrangementFailure.requireArranged("the capture boundary needs an operating AI core: " + active, active.bool("operational"));
        long contested = serverEvents().markInstrumented();
        bot().clickScreenPoint(left + 20, top + 104, 0);
        String refused = serverEvents().awaitRecordWithField(contested, "console_ship_order_admitted", "order", "HOLD_POSITION",
                "the operator's competing motion order must reach admission", 200);
        assertEquals("a live AI core must reserve motion against console orders", "REFUSED", Events.text(refused, "MOTION"));
        long starved = serverEvents().markInstrumented();
        arrange("stellurgytest driver drain " + host.address + " " + host.formed.integer("capacity")).requireOk();
        serverEvents().awaitRecordWithFields(starved, "ship_ai_core_operation", "starvation must release the physical reservation",
                200, "at", host.at, "paid", "false");
        // Approach leaves the operator behind on the ground fixture, so issue it after the other slots.
        dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder[] sequence = {
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.SCAN,
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.ENGAGE,
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.CEASE_FIRE,
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.PASSIVE,
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.MARK_HOSTILE,
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.HOLD,
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.HOLD_POSITION,
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.FLY_ROUTE,
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.APPROACH};
        for (dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder order : sequence) {
            int index = order.ordinal();
            long pressed = serverEvents().markInstrumented();
            bot().clickScreenPoint(left + 20 + index % 2 * 82, top + 72 + index / 2 * 16, 0);
            String admitted = serverEvents().awaitRecordWithField(pressed, "console_ship_order_admitted", "order", order.name(),
                    "the player's command must reach the shared ordinary executor: " + order, 200);
            String command = order == dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.SCAN
                    || order == dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.PASSIVE ? "SENSORS"
                    : order == dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.ENGAGE
                    || order == dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.CEASE_FIRE ? "WEAPONS"
                    : order == dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.MARK_HOSTILE ? "CLASSIFICATION" : "MOTION";
            assertEquals("ordinary console command must be admitted: " + admitted, "ADMITTED", Events.text(admitted, command));
        }
        bot().closeScreen();
    }

    private int receiptRow(String records, String subject) {
        for (String event : Events.records(records)) {
            com.google.gson.JsonArray contacts = new com.google.gson.JsonParser().parse(event).getAsJsonObject().getAsJsonArray("contacts");
            for (int index = 0; contacts != null && index < contacts.size(); index++)
                if (subject.equals(contacts.get(index).getAsJsonObject().get("key").getAsString())) return index;
        }
        return -1;
    }

    @Wait(shape = Wait.Shape.STIMULUS, at = "advanceServerAndClient(1)",
            why = "Apply the sneak input for one tick before the held ItemBlock uses the selected physical face.")
    private void placeAgainstFace(int x, int y, int z, net.minecraft.util.EnumFacing face) throws Exception {
        bot().setKey(org.lwjgl.input.Keyboard.KEY_LSHIFT, true);
        try {
            advanceServerAndClient(1);
            fenceWhatTheClientSent("send the player's sneaking state before placement");
            bot().rightClickBlock(x, y, z, face, net.minecraft.util.EnumHand.MAIN_HAND);
        } finally {
            bot().setKey(org.lwjgl.input.Keyboard.KEY_LSHIFT, false);
        }
    }

    private void placeInOverworld(int x, int y, int z, String block) throws Exception {
        arrange("stellurgytest place 0 " + x + " " + y + " " + z + " " + block).requireOk();
    }

    /** Client input instrument: the caller establishes the aimed body's identity. */
    private void offerCredentialToAimedCrew(String code) throws Exception {
        emptyTheHandOnClient("prepare the physical credential gift");
        long device = clientEvents().mark();
        arrange("stellurgytest arrange coded-item ForgeTestClient " + code).requireOk();
        bot().selectHotbar(0);
        clientEvents().awaitField(device, "client_slot_set", "item", "affs:code_device",
                "receive the prepared credential in the client's hand", 200);
        bot().useMouseOver();
        fenceWhatTheClientSent("hand the credential to this crew body");
    }
}
