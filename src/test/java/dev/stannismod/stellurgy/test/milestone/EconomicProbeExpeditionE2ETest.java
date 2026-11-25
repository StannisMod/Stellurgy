package dev.stannismod.stellurgy.test.milestone;

import com.github.stannismod.forge.testing.junit.AbstractPlayerE2ETest;
import com.github.stannismod.forge.testing.junit.PlayerStart;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.EvictionReports;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.client.ClientEvents;
import dev.stannismod.stellurgy.test.contract.NewPath;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** A normal-rules workshop-to-orbit-to-comparison journey from explicit processed stock. */
@NewPath("a player manufactures two dosimeter probes, manually fuels and launches their delivery craft, and retains unshielded and sheet-shielded measurements on the terminal")
public class EconomicProbeExpeditionE2ETest extends SatellitePlayerInstruments {
    /**
     * The economic path starts with an accounted industrial workshop and stock,
     * not with satellite parts. No fuel/height/config grant and no time skip.
     * The native recipes, player inventory, launches and held series form one chain.
     */
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int generator = 0; generator < generators.length; generator++)",
            why = "the player loads a fixed coal allocation into each of five workshop generators")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (JsonObject machine : new JsonObject[]{precision, roller})",
            why = "the player forms and explicitly enables the two native production machines")
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int flight = 0; flight < 2; flight++)",
            why = "two complete manufactured, manually fuelled deliveries and saved observations; no early exit on readings")
    @Pins({"INV-SAT-24", "INV-SAT-44", "INV-SAT-45", "INV-WGT-11", "INV-RKT-28", "INV-RKT-29"})
    @RedWitness(verdict = "manual fuel identity and carried mass", member = "EntityRocket#canRocketFitFluid",
            at = "stats.setWorkingFluid(fluidStack.getFluid().getName());",
            replacedBy = "stats.setFuelFluid(fluidStack.getFluid().getName());",
            fails = "manual nuclear fuelling retains the working-fluid identity", on = "2026-11-25")
    @RedWitness(verdict = "physical shielding benefit at the measured field", member = "RadiationWear#insideProtons",
            at = "return shielded ? protonGy / SHIELD_PROTON_FACTOR : protonGy;", replacedBy = "return protonGy;",
            fails = "the shield reduces the proton-dominated dose on the same measured field", on = "2026-11-25")
    public void aPlayerManufacturesAndComparesTwoNormallyLaunchedDosimeters() throws Exception {
        Events.Step clocks = GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks);
        Events serverLog = new Events(c -> String.join("\n", server().read(c)), clocks, evictions);
        Events clientLog = ClientEvents.of(client(), clocks, evictions);
        JsonObject spawn = reply(server().read("stellurgytest player position-of " + PLAYER));
        Site s = new Site((int) Math.floor(spawn.get("playerPosX").getAsDouble()),
                (int) Math.floor(spawn.get("playerPosY").getAsDouble()) - 1,
                (int) Math.floor(spawn.get("playerPosZ").getAsDouble()));
        economicBase = s;
        build("fill 0 " + (s.x - 14) + " " + (s.floor + 1) + " " + (s.z - 12)
                + " " + (s.x + 28) + " " + (s.floor + 14) + " " + (s.z + 14) + " minecraft:air");
        build("fill 0 " + (s.x - 14) + " " + s.floor + " " + (s.z - 12)
                + " " + (s.x + 28) + " " + s.floor + " " + (s.z + 14) + " minecraft:stone");
        layTheStart(s);
        Site other = new Site(s.x + 14, s.floor, s.z);
        layTheStart(other);
        for (Block unused : new Block[]{other.builder, other.generator, other.terminal,
                new Block(other.builder.x, other.builder.y - 1, other.builder.z),
                new Block(other.terminal.x, other.terminal.y + 1, other.terminal.z)}) {
            place(unused.x, unused.y, unused.z, "minecraft:air", 0);
        }
        for (Site pad : new Site[]{s, other}) {
            int rx = pad.x + 2, rz = pad.z - 2;
            place(pad.hatch.x, pad.hatch.y, pad.hatch.z, "minecraft:air", 0);
            place(rx - 1, pad.floor + 1, rz, "stellurgy:nuclearrocketmotor", 0);
            place(rx + 1, pad.floor + 1, rz, "stellurgy:nuclearrocketmotor", 0);
            build("fill 0 " + (rx - 1) + " " + (pad.floor + 2) + " " + rz + " "
                    + (rx + 1) + " " + (pad.floor + 3) + " " + rz + " minecraft:air");
            for (int dx : new int[]{-1, 1}) {
                place(rx + dx, pad.floor + 2, rz, "stellurgy:nuclearcore", 0);
                for (int height = 3; height <= 10; height++) {
                    place(rx + dx, pad.floor + height, rz, "stellurgy:nuclearfueltank", 0);
                }
            }
            place(rx, pad.floor + 3, rz, "stellurgy:loader", 1);
            place(rx, pad.floor + 5, rz, "minecraft:air", 0);
            place(pad.x - 1, pad.floor + 1, pad.z + 3, "stellurgy:monitoringStation", 0);
            build("fill 0 " + (pad.x - 2) + " " + (pad.floor + 7) + " " + (pad.z - 4)
                    + " " + (pad.x - 2) + " " + (pad.floor + 12) + " " + (pad.z - 4) + " stellurgy:structureTower");
        }
        JsonObject precision = economicMachine("precision-assembler-passive", new Block(s.x - 7, s.floor + 1, s.z + 6));
        JsonObject roller = economicMachine("rolling-machine-passive", new Block(s.x + 8, s.floor + 1, s.z + 6));
        Block precisionPower = point(precision, "powerPos");
        Block rollerPower = point(roller, "powerPos");
        Block precisionGenerator = new Block(precisionPower.x, precisionPower.y, precisionPower.z - 1);
        Block rollerGenerator = new Block(rollerPower.x, rollerPower.y, rollerPower.z - 1);
        for (Block generator : new Block[]{precisionGenerator, rollerGenerator}) {
            place(generator.x, generator.y, generator.z, "libvulpes:coalGenerator", 0);
        }
        Block table = new Block(s.x, s.floor + 1, s.z + 3);
        place(table.x, table.y, table.z, "minecraft:crafting_table", 0);
        Block[] hydrogen = {new Block(s.x + 2, s.floor + 1, s.z + 3),
                new Block(s.x + 16, s.floor + 1, s.z + 3)};
        for (Block tank : hydrogen) build("fixture machine fluid-stock 0 " + tank.words() + " hydrogen 16000");
        give("minecraft:coal 64");
        give("minecraft:water_bucket 1");
        give("minecraft:bucket 1");
        give("libvulpes:linker 1");
        give("minecraft:redstone 8");
        give("minecraft:glowstone_dust 6");
        give("stellurgy:wafer 4 0");
        give("stellurgy:ic 4 0");
        give("stellurgy:ic 2 3");
        JsonObject aluminum = economicStock("Aluminum", "PLATE", 7);
        JsonObject sheets = economicStock("Aluminum", "SHEET", 0);
        JsonObject copper = economicStock("Copper", "PLATE", 2);
        JsonObject gold = economicStock("Gold", "PLATE", 6);
        JsonObject tin = economicStock("Tin", "PLATE", 4);
        JsonObject titanium = economicStock("Titanium", "STICK", 4);
        JsonObject iron = economicStock("Iron", "STICK", 1);
        double vehicleMass = economicMass("stellurgy:nuclearrocketmotor", 2, 0)
                + economicMass("stellurgy:nuclearcore", 2, 0)
                + economicMass("stellurgy:nuclearfueltank", 16, 0)
                + economicMass("stellurgy:guidancecomputer", 1, 0) + economicMass("stellurgy:loader", 1, 1);
        double payloadMass = economicMass("stellurgy:satellite", 1, 0)
                + economicMass("stellurgy:satelliteprimaryfunction", 1, 7)
                + economicMass("stellurgy:satellitepowersource", 1, 0) + economicMass("libvulpes:battery", 1, 0);
        JsonObject capital = reply(server().read("stellurgytest fixture capital 0 " + (s.x - 14) + " " + s.floor
                + " " + (s.z - 12) + " " + (s.x + 28) + " " + (s.floor + 14) + " " + (s.z + 14)));
        assertEquals("the complete starting workshop is loaded", 0, capital.get("uninspected").getAsInt());
        System.out.println("ECONOMIC_INITIAL_CAPITAL " + capital);

        Block[] generators = {precisionGenerator, rollerGenerator, s.generator, s.assemblerGenerator, other.assemblerGenerator};
        int[][] generatorApproaches = {{0, -2}, {0, -2}, {2, 0}, {-2, 0}, {-2, 0}};
        for (int generator = 0; generator < generators.length; generator++) {
            visit(clientLog, generators[generator], generatorApproaches[generator][0], generatorApproaches[generator][1]);
            putEconomicStock(clientLog, "minecraft:coal", 0, onlyOwnSlot(), 8);
            closeScreen();
        }
        for (JsonObject machine : new JsonObject[]{precision, roller}) {
            Block controller = point(machine, "controllerPos");
            approach(controller);
            long formed = serverLog.mark();
            useBlock(controller);
            serverLog.awaitMatching(formed, null, r -> "true".equals(textAt(r, controller, "complete"))
                    || servedAt(r, controller), "formation", "the native passive machine forms", SCREEN_BUDGET);
            if (client().reportState().get("screen").getAsString().isEmpty()) {
                openScreen(clientLog, controller, "the formed production machine");
            }
            input().clickButtonAt(0);
            closeScreen();
        }
        visit(clientLog, point(precision, "inputPos"), 0, -2);
        putEconomicStock(clientLog, "stellurgy:wafer", 0, 0, 4);
        putEconomicStock(clientLog, "stellurgy:ic", 0, 1, 2);
        putEconomicStock(clientLog, copper.get("id").getAsString(), copper.get("meta").getAsInt(), 2, 2);
        closeScreen();
        visit(clientLog, point(roller, "inputPos"), 0, -2);
        putEconomicStock(clientLog, aluminum.get("id").getAsString(), aluminum.get("meta").getAsInt(), 0, 7);
        closeScreen();
        approach(new Block(s.x + 11, s.floor + 1, s.z + 12));
        approach(new Block(s.x + 8, s.floor + 1, s.z + 12));
        openScreen(clientLog, point(roller, "liquidInputPos"), "the rolling machine's liquid input");
        putEconomicStock(clientLog, "minecraft:water_bucket", 0, 0, 1);
        closeScreen();
        approach(new Block(s.x + 4, s.floor + 1, s.z + 12));
        approach(new Block(s.x + 4, s.floor + 1, s.z + 6));
        approach(point(precision, "outputPos"));
        takeEconomicOutput(clientLog, precision, "stellurgy:satelliteprimaryfunction", 7, 2, 3000);
        Block rollingOutput = point(roller, "outputPos");
        approach(new Block(rollingOutput.x, rollingOutput.y, rollingOutput.z + 4));
        takeEconomicOutput(clientLog, roller, sheets.get("id").getAsString(), sheets.get("meta").getAsInt(), 14, 3000);
        economicCraft(clientLog, table, new String[]{null, stock(iron), null, stock(tin), "minecraft:redstone@0", stock(tin),
                stock(tin), "minecraft:redstone@0", stock(tin)});
        for (int flight = 0; flight < 2; flight++) {
            final int flightCount = flight + 1;
            economicCraft(clientLog, table, new String[]{stock(sheets), stock(sheets), stock(sheets),
                    stock(titanium), "stellurgy:ic@3", stock(titanium), stock(sheets), stock(sheets), stock(sheets)});
            economicCraft(clientLog, table, new String[]{"minecraft:redstone@0", "minecraft:redstone@0", "minecraft:redstone@0",
                    "minecraft:glowstone_dust@0", "minecraft:glowstone_dust@0", "minecraft:glowstone_dust@0",
                    stock(gold), stock(gold), stock(gold)});
            economicCraft(clientLog, table, new String[]{"stellurgy:ic@0", null, null, null, null, null, null, null, null});
            Site pad = flight == 0 ? s : other;
            economicBuildProbe(clientLog, serverLog, s, flight == 1 ? sheets : null);
            visit(clientLog, new Block(pad.x + 2, pad.floor + 3, pad.z - 2), 0, 2);
            putEconomicStock(clientLog, "stellurgy:satellite", 0, onlyOwnSlot(), 1);
            closeScreen();
            approach(pad.guidance);
            stateTheAltitude(clientLog, pad.guidance);
            visit(clientLog, s.terminal, 0, 2);
            if (flight == 0) putEconomicStock(clientLog, "stellurgy:satelliteidchip", 0, ownSlotAt(152, 10), 1);
            else swapEconomicChip(clientLog, ownSlotAt(152, 10));
            closeScreen();
            economicFly(clientLog, serverLog, pad, hydrogen[flight],
                    vehicleMass + payloadMass + (flight == 1 ? sheets.get("weight").getAsDouble() : 0));
            approach(s.terminal);
            long contact = clientLog.mark();
            clientLog.awaitMatching(contact, "terminal_copy_applied", r -> {
                for (String record : Events.records(r)) {
                    if (Events.number(record, "x") == s.terminal.x && Events.number(record, "z") == s.terminal.z
                            && Events.number(record, "dualReadings") >= 4) return true;
                }
                return false;
            }, "measured channels", "the launched dosimeter's measured channels reach his terminal", 12000);
            visit(clientLog, s.terminal, 0, 2);
            long readout = clientLog.mark();
            input().clickButtonAt(2);
            clientLog.awaitRecordWithField(readout, "client_gui_opened", "gui", "GuiModular",
                    "readout screen", SCREEN_BUDGET);
            long archive = clientLog.mark();
            input().clickButtonAt(5);
            clientLog.awaitRecordWithField(archive, "client_gui_opened", "gui", "GuiModularFullScreen",
                    "series screen", SCREEN_BUDGET);
            if (flight == 0) {
                clientLog.awaitMatching(archive, "terminal_archive_applied", r -> Events.anyRecordHas(r, "available", "true"),
                        "archive", "the held archive reaches his screen", SCREEN_BUDGET);
            }
            long saved = clientLog.mark();
            input().clickButtonAt(9);
            String kept = clientLog.awaitMatching(saved, "terminal_archive_applied", r -> {
                for (String record : Events.records(r)) {
                    JsonObject value = new JsonParser().parse(record).getAsJsonObject();
                    if (value.has("entries") && value.getAsJsonArray("entries").size() == flightCount) return true;
                }
                return false;
            }, "saved series", "the player's save retains the measured series", SCREEN_BUDGET);
            System.out.println("ECONOMIC_HELD_SERIES " + kept);
            if (flight == 1) {
                closeScreen();
                visit(clientLog, s.terminal, 0, 2);
                System.out.println("ECONOMIC_REMAINING_INVENTORY " + client().reportSlots());
                System.out.println("ECONOMIC_REMAINING_WATER " + server().read("stellurgytest fluid stored 0 "
                        + point(roller, "liquidInputPos").words()));
                for (Block reservoir : hydrogen) {
                    System.out.println("ECONOMIC_REMAINING_HYDROGEN " + server().read("stellurgytest fluid stored 0 " + reservoir.words()));
                }
                JsonObject full = new JsonParser().parse(Events.lastRecord(kept)).getAsJsonObject();
                JsonObject a = full.getAsJsonArray("entries").get(0).getAsJsonObject();
                JsonObject b = full.getAsJsonArray("entries").get(1).getAsJsonObject();
                assertTrue("the two real launches retain different satellites", a.get("satellite").getAsLong() != b.get("satellite").getAsLong());
                assertTrue("baseline has covered measurements", a.get("coveredTicks").getAsLong() > 0);
                assertTrue("repeat has covered measurements", b.get("coveredTicks").getAsLong() > 0);
                assertTrue("baseline hardware is unshielded", !a.get("shielded").getAsBoolean());
                assertTrue("repeat carries the manufactured sheet", b.get("shielded").getAsBoolean());
                assertEquals(a.get("protonGy").getAsDouble() + a.get("electronGy").getAsDouble(),
                        a.get("internalGy").getAsDouble(), 1e-12);
                double ambient = b.get("protonGy").getAsDouble() + b.get("electronGy").getAsDouble();
                assertTrue("the repeat measured a nonzero ambient field", ambient > 0);
                assertTrue("the shield lowers exposure for the repeat's OWN measured field",
                        b.get("internalGy").getAsDouble() < ambient);
                assertTrue("the measured inner-belt field is proton dominated",
                        b.get("protonGy").getAsDouble() > b.get("electronGy").getAsDouble());
                assertTrue("the shield reduces the proton-dominated dose on the same measured field",
                        b.get("internalGy").getAsDouble() < b.get("protonGy").getAsDouble());
            }
            closeScreen();
        }
    }

}
