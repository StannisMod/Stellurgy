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

/** Shared native inventory, screen and walking instruments for satellite player journeys. */
public abstract class SatellitePlayerInstruments extends AbstractPlayerE2ETest {
    /** A constant: the e2e player's name, which the harness gives every e2e client. */
    protected static final String PLAYER = "ForgeTestClient";
    /** A constant: the home world. */
    protected static final int HOME = 0;

    /** The use key and attack key as key bindings name mouse buttons. */
    protected static final int USE = -99;
    /** LWJGL key codes: escape, space, the chat key, return. */
    protected static final int KEY_ESCAPE = 1;
    protected static final int KEY_SPACE = 57;
    protected static final int KEY_CHAT = 20;
    protected static final int KEY_RETURN = 28;
    /** Left shift: vanilla's sneak, which takes a rider off what he rides. */
    protected static final int KEY_SNEAK = 42;

    /**
     * The release altitude stated on the guidance computer, km: half an Earth radius above the surface, where
     * the inner proton belt peaks (L = 1.5 of a dipole, `RadiationBelts`) on a body of the Earth's size. Protons
     * are what upset a buffer (MECH-SAT-27), so this is where data is lost.
     */
    protected static final String BELT_ALTITUDE_KM = "3189";
    /** A constant: the Earth's equatorial radius, metres (WGS 84) — the unit a body's radius is stated in. */
    protected static final double EARTH_RADIUS_M = 6_378_137d;
    /**
     * The first skip, ticks of the space clock: a day, in which the belt costs a buffered satellite points but not
     * its electronics (measured here: ~2 Gy a day at this altitude against a 50 Gy budget). The second is computed
     * from the dose this one leaves.
     */
    protected static final int FIRST_SKIP = 24_000;
    /** The dose an electronic part stops at, Gy (`RadiationWear#ELECTRONICS_BUDGET_GY`): the threshold cited. */
    protected static final double ELECTRONICS_BUDGET_GY = 50d;

    /** Deadlines for discrete things, ticks — expiry means it did not happen. */
    protected static final int SCREEN_BUDGET = 100;
    protected static final int CLICK_BUDGET = 40;
    /** A typed command's answer is one round trip; two seconds is its deadline. */
    protected static final int CHAT_BUDGET = 40;
    /** The builder's job is 100 ticks of power (`TileSatelliteBuilder`); the deadline is three times it. */
    protected static final int BUILD_BUDGET = 300;
    /** The assembler scans and builds in timed steps; two minutes is its deadline — the tenfold-capacity
     *  delivery craft stands thirty-two courses and scans for proportionally longer than the low craft
     *  this deadline was cut for. */
    protected static final int ASSEMBLY_BUDGET = 2_400;
    /** A launch counts down 200 ticks and climbs to the orbit line; three minutes is its deadline — the
     *  delivery craft burns about 1,800 ticks and coasts 400 more before the line. */
    protected static final int RELEASE_BUDGET = 3_600;
    /** A terminal tries every 16 ticks and contact waits for sight: one orbit of ~3 000 ticks, twice. */
    protected static final int CONTACT_BUDGET = 6_000;

    /** Buckets the player pours by hand before the depot takes over: enough that the manual path's
     *  working-fluid identity is asserted on his own hand, not enough to stand in for the station. */
    protected static final int HAND_BUCKET_COUNT = 3;

    /**
     * EXPERIMENT dose of the depot fuelling, ticks a slice: the craft's tanks take 517,000 mB past
     * the hand pours at the shipped pour rate of 250 mB a tick (1,250 mB every five ticks), and one
     * client wait may hold no more than the bridge's own read budget — three quarters of the bot's
     * 120-second timeout, 1,800 ticks — so the span is waited in slices two thirds of that.
     */
    protected static final int DEPOT_FUELLING_SLICE_TICKS = 1_200;

    /** The depot fuelling's slices: two hold 2,400 ticks, the pour's 2,070 with the arming pass inside. */
    protected static final int DEPOT_FUELLING_SLICES = 2;

    protected final EvictionReports evictions = new EvictionReports();
    protected Site economicBase;

    protected JsonObject economicMachine(String key, Block controller) throws Exception {
        JsonObject result = reply(server().arrange("stellurgytest fixture machine " + key + " 0 " + controller.words()));
        assertTrue("the passive workshop exists: " + result, result.get("ok").getAsBoolean());
        System.out.println("ECONOMIC_WORKSHOP " + key + " " + result);
        return result;
    }

    protected Block point(JsonObject object, String field) {
        com.google.gson.JsonArray point = object.getAsJsonArray(field);
        return new Block(point.get(0).getAsInt(), point.get(1).getAsInt(), point.get(2).getAsInt());
    }

    protected JsonObject economicStock(String material, String product, int count) throws Exception {
        JsonObject result = reply(server().read("stellurgytest weight stock " + material + " " + product + " 1"));
        if (count > 0) give(result.get("id").getAsString() + " " + count + " " + result.get("meta").getAsInt());
        System.out.println("ECONOMIC_INITIAL_STOCK " + material + " " + product + " " + count + " " + result);
        return result;
    }

    protected String stock(JsonObject item) {
        return item.get("id").getAsString() + "@" + item.get("meta").getAsInt();
    }

    protected double economicMass(String item, int count, int metadata) throws Exception {
        JsonObject weight = reply(server().read("stellurgytest weight item " + item + " " + count + " " + metadata));
        assertTrue("the independently weighed component is registered: " + weight, weight.get("registered").getAsBoolean());
        return weight.get("weight").getAsDouble();
    }

    protected void visit(Events log, Block block, int standOffsetX, int standOffsetZ) throws Exception {
        approach(new Block(block.x + standOffsetX, block.y, block.z + standOffsetZ + 2));
        openScreen(log, block, "the economic workshop inventory");
    }

    protected void approach(Block block) throws Exception {
        double targetX = block.x + 0.5d, targetZ = block.z - 1.5d;
        double lane = economicBase.z + 1.5d, bypass = economicBase.x + 4.5d;
        JsonObject position = reply(server().read("stellurgytest player position-of " + PLAYER));
        double x = position.get("playerPosX").getAsDouble(), z = position.get("playerPosZ").getAsDouble();
        if (z > economicBase.z + 5.5d) {
            walkEconomicLeg(bypass, z);
            walkEconomicLeg(bypass, lane);
        // The boundary is the obstacle row (z + 3: the monitoring station, the crafting table and
        // the hydrogen tanks all stand in it), not the stand row: a walker north of it faces his
        // own obstacle when crossing south to the far lane, while the lane behind him is always
        // clear. At or south of the obstacle row the far-lane crossing runs away from it instead.
        } else if (z > economicBase.z + 3d) {
            walkEconomicLeg(x, economicBase.z + 4.5d);
            walkEconomicLeg(bypass, economicBase.z + 4.5d);
            walkEconomicLeg(bypass, lane);
        } else {
            walkEconomicLeg(x, lane);
        }
        if (targetZ > economicBase.z + 2.5d) {
            walkEconomicLeg(bypass, lane);
            double crossLane = targetZ > economicBase.z + 5.5d ? targetZ : economicBase.z + 4.5d;
            walkEconomicLeg(bypass, crossLane);
            walkEconomicLeg(targetX, crossLane);
            walkEconomicLeg(targetX, targetZ);
        } else {
            walkEconomicLeg(targetX, lane);
            walkEconomicLeg(targetX, targetZ);
        }
    }

    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int correction = 0; correction < 4; correction++)",
            why = "four finite commanded walking corrections; a short leg and the final two sneak —"
                    + " the bridge holds each key a few client ticks past its wait, and only a sneak's"
                    + " step keeps that slack inside a stand cell's margin")
    protected void walkEconomicLeg(double targetX, double targetZ) throws Exception {
        double speed = 0.2d;
        for (int correction = 0; correction < 4; correction++) {
            JsonObject before = reply(server().read("stellurgytest player position-of " + PLAYER));
            double x = before.get("playerPosX").getAsDouble(), z = before.get("playerPosZ").getAsDouble();
            double distance = Math.hypot(targetX - x, targetZ - z);
            if (distance > 0.1d) {
                // Sneak any leg short enough that walk-speed slack — the ticks the key stays held
                // through the release round-trip — is a large share of it, and always the final two
                // corrections. The sneaked step is the physical sneak speed, never the measured
                // one: a leg stretched by latency measures nearly a block a tick, and that figure
                // sizing the next correction's ticks is how a one-block correction comes to
                // command a single tick. The measured speed is clamped to the walk ceiling for
                // the same reason.
                boolean sneak = distance <= 1.5d || correction >= 2;
                double step = sneak ? 0.065d : Math.min(0.25d, speed);
                input().setLook((float) Math.toDegrees(Math.atan2(x - targetX, targetZ - z)), 0);
                int ticks = Math.max(1, (int) Math.floor(distance / step));
                System.out.println("ECONOMIC_WALK " + x + "," + z + " -> " + targetX + "," + targetZ + " ticks=" + ticks);
                if (sneak) input().holdKey(KEY_SNEAK);
                input().holdKey(17);
                try { client().waitWorldTicks(ticks); }
                finally { input().releaseKey(17); if (sneak) input().releaseKey(KEY_SNEAK); }
                JsonObject after = reply(server().read("stellurgytest player position-of " + PLAYER));
                double travelled = Math.hypot(after.get("playerPosX").getAsDouble() - x,
                        after.get("playerPosZ").getAsDouble() - z);
                assertTrue("the walking leg is unobstructed: " + before + " -> " + after,
                        distance <= 1 || travelled >= distance / 2);
                speed = Math.min(0.25d, travelled / ticks);
            }
        }
    }

    protected void putEconomicStock(Events log, String item, int meta, int to, int count) throws Exception {
        int from = -1;
        for (JsonElement element : client().reportSlots().getAsJsonArray("slots")) {
            JsonObject slot = element.getAsJsonObject();
            if (slot.get("playerSlot").getAsBoolean() && item.equalsIgnoreCase(slot.get("item").getAsString())
                    && slot.get("meta").getAsInt() == meta && slot.get("count").getAsInt() >= count) {
                from = slot.get("slot").getAsInt();
            }
        }
        assertTrue("the player owns " + count + " " + item + ":" + meta, from >= 0);
        click(log, from, "taking the material stack");
        for (int unit = 0; unit < count; unit++) input().clickSlotAt(to, 1);
        click(log, from, "returning unused stock");
    }

    protected void economicCraft(Events log, Block table, String[] grid) throws Exception {
        visit(log, table, 0, -2);
        for (int cell = 0; cell < grid.length; cell++) {
            if (grid[cell] != null) {
                String[] item = grid[cell].split("@");
                putEconomicStock(log, item[0], Integer.parseInt(item[1]), cell + 1, 1);
            }
        }
        takeToInventory(log, 0, "the native crafting output");
        closeScreen();
    }

    protected void swapEconomicChip(Events log, int terminalSlot) throws Exception {
        int newChip = -1;
        for (JsonElement element : client().reportSlots().getAsJsonArray("slots")) {
            JsonObject slot = element.getAsJsonObject();
            if (slot.get("playerSlot").getAsBoolean() && "stellurgy:satelliteidchip".equals(slot.get("item").getAsString())) {
                newChip = slot.get("slot").getAsInt();
            }
        }
        assertTrue("the newly stamped chip is in his inventory", newChip >= 0);
        click(log, newChip, "taking the new probe's identity");
        click(log, terminalSlot, "replacing the terminal's live source");
        click(log, newChip, "retaining the old identity");
    }

    protected void takeEconomicOutput(Events clientLog, JsonObject machine,
            String item, int meta, int count, int ticks) throws Exception {
        long arrival = clientLog.mark();
        openScreen(clientLog, point(machine, "outputPos"), "the native machine's output");
        System.out.println("ECONOMIC_MACHINE_AT_COLLECTION " + server().read("stellurgytest machine info 0 " + point(machine, "controllerPos").words()));
        System.out.println("ECONOMIC_OUTPUT_AT_COLLECTION " + client().reportSlots());
        clientLog.awaitMatching(arrival, "client_slot_set", r -> {
            for (String record : Events.records(r)) {
                if (item.equals(Events.text(record, "item")) && Events.number(record, "stackSize") >= count) return true;
            }
            return false;
        }, "manufactured stock", "the powered machine manufactures its complete batch", ticks);
        int output = -1;
        for (JsonElement element : client().reportSlots().getAsJsonArray("slots")) {
            JsonObject slot = element.getAsJsonObject();
            if (!slot.get("playerSlot").getAsBoolean() && item.equals(slot.get("item").getAsString())
                    && slot.get("meta").getAsInt() == meta && slot.get("count").getAsInt() == count) output = slot.get("slot").getAsInt();
        }
        assertTrue("the complete output is in the native inventory", output >= 0);
        takeToInventory(clientLog, output, "the manufactured economic stock");
        closeScreen();
    }

    protected void economicBuildProbe(Events clientLog, Events serverLog, Site site, JsonObject shield) throws Exception {
        approach(site.builder);
        long first = serverLog.mark();
        long opened = clientLog.mark();
        useBlock(site.builder);
        String served = serverLog.awaitMatching(first, null,
                r -> "true".equals(textAt(r, site.builder, "complete")) || servedAt(r, site.builder),
                "builder", "the economic satellite builder answers the player's use", SCREEN_BUDGET);
        if (!servedAt(served, site.builder)) openScreen(clientLog, site.builder, "the formed satellite builder");
        else clientLog.awaitMatching(opened, "client_slot_set", r -> aContainerWindow(r),
                "builder inventory", "the supplied satellite builder opens", SCREEN_BUDGET);
        putEconomicStock(clientLog, "stellurgy:satellite", 0, 7, 1);
        putEconomicStock(clientLog, "stellurgy:satelliteprimaryfunction", 7, 0, 1);
        putEconomicStock(clientLog, "stellurgy:satellitepowersource", 0, 1, 1);
        putEconomicStock(clientLog, "libvulpes:battery", 0, 2, 1);
        if (shield != null) putEconomicStock(clientLog, shield.get("id").getAsString(), shield.get("meta").getAsInt(), 3, 1);
        putEconomicStock(clientLog, "stellurgy:satelliteidchip", 0, 9, 1);
        long work = clientLog.mark();
        input().clickButtonAt(0);
        clientLog.awaitMatching(work, "client_slot_set", r -> slotHolds(r, 8, "stellurgy:satellite"),
                "the produced probe", "the player assembles his manufactured hardware", BUILD_BUDGET);
        takeToInventory(clientLog, 8, "the completed dosimeter probe");
        takeToInventory(clientLog, 9, "its stamped identity chip");
        closeScreen();
    }

    protected void economicHand(Events log, String item) throws Exception {
        press(18);
        int from = -1, hand = -1;
        for (JsonElement element : client().reportSlots().getAsJsonArray("slots")) {
            JsonObject slot = element.getAsJsonObject();
            if (slot.get("playerSlot").getAsBoolean()) {
                if (item.equals(slot.get("item").getAsString())) from = slot.get("slot").getAsInt();
                if (slot.get("index").getAsInt() == 0) hand = slot.get("slot").getAsInt();
            }
        }
        assertTrue("the requested tool and hotbar slot exist", from >= 0 && hand >= 0);
        if (from != hand) {
            click(log, from, "taking the tool");
            click(log, hand, "equipping the tool");
            click(log, from, "retaining the previous held stack");
        }
        closeScreen();
        press(2);
    }

    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int bucket = 0; bucket < HAND_BUCKET_COUNT; bucket++)",
            why = "three 1,000-mB bucket transfers from the finite hydrogen stock: his own hand starts the"
                    + " craft's fuel, and the manual path's working-fluid identity is what the record below breaks")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "for (int slice = 0; slice < DEPOT_FUELLING_SLICES; slice++)",
            why = "the dose of the depot fuelling: no record announces a pour, so the span is spent at the"
                    + " shipped rate — 250 mB a tick against the 517,000 mB the craft still takes past the hand"
                    + " pours — and what is read after it is the tanks, which no further pour would change")
    protected void economicFly(Events clientLog, Events serverLog, Site site, Block hydrogen,
            int expectedFuelMb, double expectedDryMassKg) throws Exception {
        visit(clientLog, site.assembler, -2, 0);
        long scanned = serverLog.mark();
        input().clickButtonAt(0);
        serverLog.awaitMatching(scanned, "assembler_pass_finished", r -> scanFinishedAt(r, site.assembler),
                "scan", "the native assembler scans the complete payload", ASSEMBLY_BUDGET);
        long built = serverLog.mark();
        input().clickButtonAt(1);
        String born = serverLog.awaitMatching(built, "rocket_born", r -> bornAt(r, site.assembler),
                "rocket", "the normal assembler builds the economic launch vehicle", ASSEMBLY_BUDGET);
        long rocket = (long) Events.number(Events.lastRecord(born), "e");
        closeScreen();
        JsonObject assembled = reply(server().read("stellurgytest rocket info " + rocket));
        assertEquals("the built delivery carries its complete payload exactly once", expectedDryMassKg,
                assembled.get("dry_mass_kg").getAsDouble(), expectedDryMassKg * 1e-6);
        for (int bucket = 0; bucket < HAND_BUCKET_COUNT; bucket++) {
            economicHand(clientLog, "minecraft:bucket");
            approach(hydrogen);
            useBlock(hydrogen);
            approach(new Block(site.rocketSide.x, site.rocketSide.y, site.rocketSide.z + 4));
            lookAt(site.rocketSide);
            JsonObject pick = client().reportMouseOver();
            assertEquals("the fuel transfer targets the assembled rocket", rocket, pick.get("entityId").getAsLong());
            press(USE);
            JsonObject transferred = reply(server().read("stellurgytest rocket info " + rocket));
            System.out.println("ECONOMIC_BUCKET_TRANSFER " + transferred);
            assertEquals("each bucket adds real working-fluid stock", (bucket + 1) * 1000,
                    transferred.getAsJsonObject("fuel").getAsJsonObject("NUCLEAR_WORKING_FLUID").get("amount").getAsInt());
            assertEquals("manual nuclear fuelling retains the working-fluid identity", "hydrogen",
                    transferred.get("workingFluid").getAsString());
            assertTrue("the carried hydrogen contributes to the wet mass",
                    transferred.get("wet_mass_kg").getAsDouble() > transferred.get("dry_mass_kg").getAsDouble());
        }

        // The fuel corner's generator, stoked for this flight: its coal is the pour's whole power
        // budget. He stands WEST of it, on the pad-side column: the approach's last leg walks north
        // down that column, and whatever the bridge's key-hold slack adds past the stand lands on
        // open floor — the stand south of the generator put the machine itself one block past the
        // target, and the slack walked him into it.
        visit(clientLog, site.stationGenerator, -1, 0);
        putEconomicStock(clientLog, "minecraft:coal", 0, onlyOwnSlot(), 8);
        closeScreen();

        // The player binds his linker to the fueling station and completes the link on the craft
        // itself, the same pair of uses that binds his monitoring station below. The station's south
        // face stands behind its own generator, so he steps into the gap column between the craft and
        // the corner: past the craft's east column on the lane, then north beside it.
        economicHand(clientLog, "libvulpes:linker");
        approach(new Block(site.x + 2, site.floor, site.z + 3));
        approach(new Block(site.x + 5, site.floor, site.z - 1));
        long stationBound = clientLog.mark();
        input().holdKey(KEY_SNEAK);
        try { useBlock(site.fuelingStation); } finally { input().releaseKey(KEY_SNEAK); }
        clientLog.awaitMatching(stationBound, "client_slot_tag_set", r -> Events.anyRecordHas(r, "item", "libvulpes:linker"),
                "bound linker", "the server's programmed linker reaches his client", SCREEN_BUDGET);
        JsonObject stationBinding = client().reportPlayerItems().getAsJsonObject("held").getAsJsonObject("tag");
        assertTrue("the player bound his linker to the fueling station", stationBinding.has("MasterPos"));
        approach(new Block(site.rocketSide.x, site.rocketSide.y, site.rocketSide.z + 4));
        lookAt(site.rocketSide);
        JsonObject stationAimed = client().reportMouseOver();
        assertEquals("the programmed linker targets the actual carrier", rocket, stationAimed.get("entityId").getAsLong());
        long stationLinked = clientLog.mark();
        press(USE);
        clientLog.awaitMatching(stationLinked, "client_slot_tag_set", r -> Events.anyRecordHas(r, "item", "libvulpes:linker"),
                "completed link", "the server's completed linker reaches his client", SCREEN_BUDGET);

        // The depot fuelling: the station's only source is the column beside it, and the craft is
        // full when its tanks read their own capacity back.
        for (int slice = 0; slice < DEPOT_FUELLING_SLICES; slice++) {
            client().waitWorldTicks(DEPOT_FUELLING_SLICE_TICKS);
        }
        JsonObject fuelled = reply(server().read("stellurgytest rocket info " + rocket));
        JsonObject fuel = fuelled.getAsJsonObject("fuel").getAsJsonObject("NUCLEAR_WORKING_FLUID");
        assertEquals("his hand and the depot together fill the craft's tanks",
                expectedFuelMb, fuel.get("amount").getAsInt());
        assertEquals("the craft carries the tenfold-capacity tanks it was built with",
                expectedFuelMb, fuel.get("capacity").getAsInt());
        double carriedHydrogen = reply(server().read("stellurgytest weight fluid hydrogen " + expectedFuelMb)).get("weight").getAsDouble();
        assertEquals("the full hydrogen stock contributes its configured mass", expectedDryMassKg + carriedHydrogen,
                fuelled.get("wet_mass_kg").getAsDouble(), expectedDryMassKg * 1e-6);
        System.out.println("ECONOMIC_FULLY_FUELLED " + fuelled);
        System.out.println("ECONOMIC_DEPOT_AFTER " + server().read("stellurgytest fluid stored 0 "
                + (site.x + 7) + " " + (site.floor + 1) + " " + (site.z - 2)));
        Block monitor = new Block(site.x - 1, site.floor + 1, site.z + 3);
        economicHand(clientLog, "libvulpes:linker");
        approach(monitor);
        long bound = clientLog.mark();
        input().holdKey(KEY_SNEAK);
        try { useBlock(monitor); } finally { input().releaseKey(KEY_SNEAK); }
        clientLog.awaitMatching(bound, "client_slot_tag_set", r -> Events.anyRecordHas(r, "item", "libvulpes:linker"),
                "bound linker", "the server's programmed linker reaches his client", SCREEN_BUDGET);
        JsonObject binding = client().reportPlayerItems().getAsJsonObject("held").getAsJsonObject("tag");
        assertTrue("the player bound his linker to the monitoring station", binding.has("MasterPos"));
        approach(new Block(site.rocketSide.x, site.rocketSide.y, site.rocketSide.z + 4));
        lookAt(site.rocketSide);
        JsonObject aimed = client().reportMouseOver();
        assertEquals("the programmed linker targets the actual carrier", rocket, aimed.get("entityId").getAsLong());
        long connected = clientLog.mark();
        press(USE);
        clientLog.awaitMatching(connected, "client_slot_tag_set", r -> Events.anyRecordHas(r, "item", "libvulpes:linker"),
                "completed link", "the server's completed linker reaches his client", SCREEN_BUDGET);
        JsonObject linked = reply(server().read("stellurgytest infra monitor-info 0 " + monitor.words()));
        assertEquals("the player's monitor names the actual carrier", rocket, linked.get("linkedEntityId").getAsLong());
        economicHand(clientLog, "minecraft:bucket");
        visit(clientLog, monitor, 0, -2);
        long released = clientLog.mark();
        long primed = serverLog.mark();
        dev.stannismod.stellurgy.test.client.MonitoringStationScreen.pressLaunch(input(), client());
        serverLog.awaitMatching(primed, "rocket_ff_traced", r -> {
            for (String record : Events.records(r)) {
                if (Events.number(record, "e") == rocket && Events.text(record, "msg").startsWith("prepareLaunch")) return true;
            }
            return false;
        }, "launch request", "the player's actual launch control primes the carrier", SCREEN_BUDGET);
        JsonObject countdown = reply(server().read("stellurgytest rocket info " + rocket));
        assertTrue("the real countdown begins: " + countdown,
                countdown.get("launchCounter").getAsInt() >= 0 || countdown.get("isInFlight").getAsBoolean());
        closeScreen();
        clientLog.await(released, "client_satellite_packet_applied",
                "the normally fuelled rocket releases the manufactured probe", 6000);
        List<String> arrivals = Events.recordsWhere(serverLog.since(built, "rocket_ascent_arrival"), "e", String.valueOf(rocket));
        assertEquals("the delivery reaches the native orbit line once", 1, arrivals.size());
        assertEquals("the flight retains the complete payload mass until release", expectedDryMassKg,
                Events.number(arrivals.get(0), "dryMassKg"), expectedDryMassKg * 1e-6);
        System.out.println("ECONOMIC_ARRIVAL " + arrivals.get(0));
    }

    /** Where each thing of the start stands, from the block he stands on. */
    protected static final class Site {
        final int x;
        final int floor;
        final int z;
        final Block assembler;
        final Block assemblerGenerator;
        final Block generator;
        final Block builder;
        final Block terminal;
        final Block guidance;
        final Block hatch;
        /** A fuel tank of the rocket, the side he is closest to: what he aims at to board. */
        final Block rocketSide;
        /** The fueling station east of the pad, which fills the craft from the depot beside it. */
        final Block fuelingStation;
        /** The coal generator between the fueling station and the walking lane, the pour's power budget. */
        final Block stationGenerator;

        Site(int x, int floor, int z) {
            this.x = x;
            this.floor = floor;
            this.z = z;
            // West of where he stands: the assembler at the pad's west edge with its own coal generator north of
            // it; further south the builder's coal generator, touching only the builder's plug, the controller
            // over that plug. A generator hands its power to its neighbours in a fixed order, and the assembler's
            // 100 000 RF buffer would take all of one it touched. South-east: the terminal under its solar
            // generator. Between his eyes and each of them there is only air, wherever in his cell he spawned.
            assembler = new Block(x - 2, floor + 1, z);
            assemblerGenerator = new Block(x - 2, floor + 1, z - 1);
            generator = new Block(x - 2, floor + 1, z + 2);
            builder = new Block(x - 2, floor + 2, z + 3);
            terminal = new Block(x + 1, floor + 1, z + 2);
            guidance = new Block(x + 2, floor + 4, z - 2);
            // On his side of the guidance computer, so neither stands in front of the other.
            hatch = new Block(x + 1, floor + 4, z - 2);
            rocketSide = new Block(x + 1, floor + 2, z - 2);
            // East of the pad, outside the assembler's reach: the fueling station, its coal generator
            // on the lane side of it, and one block further east the depot column the station drinks from.
            fuelingStation = new Block(x + 6, floor + 1, z - 2);
            stationGenerator = new Block(x + 6, floor + 1, z - 1);
        }
    }

    /** A block position. */
    protected static final class Block {
        final int x;
        final int y;
        final int z;

        Block(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        String key() {
            return x + "," + y + "," + z;
        }

        String words() {
            return x + " " + y + " " + z;
        }
    }

    /**
     * The pad (6×6, the cell he stands on in its southern row), the tower beside it, the rocket on it, and
     * the machines south of it — every block what a player would have placed, laid before his first input.
     */
    protected void layTheStart(Site s) throws Exception {
        int f = s.floor;
        build("fill " + HOME + " " + (s.x - 3) + " " + (f + 1) + " " + (s.z - 7) + " " + (s.x + 6) + " " + (f + 12) + " "
                + (s.z + 4) + " minecraft:air");
        build("fill " + HOME + " " + (s.x - 3) + " " + f + " " + (s.z - 7) + " " + (s.x + 6) + " " + f + " " + (s.z + 4)
                + " minecraft:stone");
        build("fill " + HOME + " " + (s.x - 1) + " " + f + " " + (s.z - 5) + " " + (s.x + 4) + " " + f + " " + s.z
                + " stellurgy:launchpad");
        build("fill " + HOME + " " + (s.x - 2) + " " + f + " " + (s.z - 4) + " " + (s.x - 2) + " " + (f + 6) + " "
                + (s.z - 4) + " stellurgy:structureTower");
        int rx = s.x + 2;
        int rz = s.z - 2;
        place(rx - 1, f + 1, rz, "stellurgy:advRocketmotor", 0);
        place(rx + 1, f + 1, rz, "stellurgy:advRocketmotor", 0);
        build("fill " + HOME + " " + (rx - 1) + " " + (f + 2) + " " + rz + " " + (rx + 1) + " " + (f + 3) + " " + rz
                + " stellurgy:fuelTank");
        place(s.guidance.x, s.guidance.y, s.guidance.z, "stellurgy:guidanceComputer", 0);
        place(s.hatch.x, s.hatch.y, s.hatch.z, "stellurgy:loader", 1);
        place(rx, f + 5, rz, "stellurgy:seat", 0);
        // The assembler faces west, away from the pad it reads (`TileRocketAssemblingMachine#getRocketPadBounds`
        // looks opposite its front): meta 4 is west.
        place(s.assembler.x, s.assembler.y, s.assembler.z, "stellurgy:rocketBuilder", 4);
        place(s.assemblerGenerator.x, s.assemblerGenerator.y, s.assemblerGenerator.z, "libvulpes:coalGenerator", 0);
        place(s.generator.x, s.generator.y, s.generator.z, "libvulpes:coalGenerator", 0);
        place(s.builder.x, s.builder.y - 1, s.builder.z, "libvulpes:forgePowerInput", 0);
        place(s.builder.x, s.builder.y, s.builder.z, "stellurgy:satelliteBuilder", 0);
        place(s.terminal.x, s.terminal.y, s.terminal.z, "stellurgy:satelliteControlCenter", 0);
        place(s.terminal.x, s.terminal.y + 1, s.terminal.z, "stellurgy:solarGenerator", 0);
    }

    protected void place(int x, int y, int z, String block, int meta) throws Exception {
        build("place " + HOME + " " + x + " " + y + " " + z + " " + block + " " + meta);
    }

    protected void build(String verb) throws Exception {
        JsonObject r = reply(server().arrange("stellurgytest " + verb));
        assertTrue("arrangement: the start's " + verb + " -> " + r, !r.has("error"));
    }

    protected void give(String what) throws Exception {
        server().arrange("give " + PLAYER + " " + what);
    }

    // ---- His acts ----

    /**
     * Turn his head to {@code b}'s centre, and let two client ticks pass: vanilla re-picks what the crosshair is on
     * once a tick ({@code Minecraft#runTick} → {@code EntityRenderer#getMouseOver}), along the look interpolated
     * between the last two ticks' rotations ({@code Entity#getLook(partialTicks)}) — so the first pick after a turn
     * is half way there, and the second is where he looks. Measured: one tick picked a block 35° short of the turn.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(2);",
            why = "the pick is refreshed once per client tick along the look between two ticks' rotations; two ticks are"
                    + " the pick's own latency, and no record of a refreshed pick exists to link on")
    protected void lookAt(Block b) throws Exception {
        JsonObject where = reply(server().read("stellurgytest player position-of " + PLAYER));
        double eyeX = where.get("playerPosX").getAsDouble();
        double eyeY = where.get("playerPosY").getAsDouble() + 1.62d;
        double eyeZ = where.get("playerPosZ").getAsDouble();
        double dx = b.x + 0.5d - eyeX;
        double dy = b.y + 0.5d - eyeY;
        double dz = b.z + 0.5d - eyeZ;
        // Vanilla's yaw: 0 faces +z (south), 90 faces -x (west); pitch is positive downward.
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        lastLook = "asked yaw " + yaw + " pitch " + pitch + " from eye " + eyeX + "," + eyeY + "," + eyeZ + ", got "
                + input().setLook(yaw, pitch);
        client().waitWorldTicks(2);
    }

    /** What the last turn of his head asked for and got, for the message of a pick that missed. */
    protected String lastLook = "";

    /** Look at {@code b}, confirm the crosshair is on it, and press the use key. */
    protected void useBlock(Block b) throws Exception {
        lookAt(b);
        JsonObject pick = client().reportMouseOver();
        assertTrue("arrangement: the crosshair picks " + b.key() + ", not " + pick + " (" + lastLook + ")",
                "BLOCK".equals(pick.get("typeOfHit").getAsString())
                        && pick.get("blockX").getAsInt() == b.x && pick.get("blockY").getAsInt() == b.y
                        && pick.get("blockZ").getAsInt() == b.z);
        press(USE);
    }

    protected void press(int key) throws Exception {
        input().setKey(key, true);
        input().setKey(key, false);
    }

    /** Use {@code b} and wait for its container's contents to reach his client. */
    protected void openScreen(Events clientLog, Block b, String what) throws Exception {
        long mark = clientLog.mark();
        useBlock(b);
        clientLog.awaitMatching(mark, "client_slot_set", r -> aContainerWindow(r),
                "a container", what + " opens its screen", SCREEN_BUDGET);
    }

    protected void closeScreen() throws Exception {
        input().pressScreenKey(KEY_ESCAPE);
    }

    /** Pick up the stack of {@code item} in his inventory and put it down in container slot {@code to}. */
    protected void moveStack(Events clientLog, String item, int to, String what) throws Exception {
        int from = -1;
        for (JsonElement e : client().reportSlots().getAsJsonArray("slots")) {
            JsonObject slot = e.getAsJsonObject();
            // A 1.12 registry name is held in lower case, whatever case it was registered in.
            if (slot.get("playerSlot").getAsBoolean() && item.equalsIgnoreCase(slot.get("item").getAsString())) {
                from = slot.get("slot").getAsInt();
            }
        }
        assertTrue("arrangement: he carries " + item + " into " + what, from >= 0);
        click(clientLog, from, "picking up " + item);
        click(clientLog, to, "putting " + item + " in " + what);
    }

    /** The open container's one slot of its own (not his inventory's); refused unless there is exactly one. */
    protected int onlyOwnSlot() throws Exception {
        int found = -1;
        int count = 0;
        for (JsonElement e : client().reportSlots().getAsJsonArray("slots")) {
            JsonObject slot = e.getAsJsonObject();
            if (!slot.get("playerSlot").getAsBoolean()) {
                found = slot.get("slot").getAsInt();
                count++;
            }
        }
        assertEquals("arrangement: the open screen has one slot of its own", 1, count);
        return found;
    }

    /** The open container's own slot drawn at {@code (x, y)} of its screen. */
    protected int ownSlotAt(int x, int y) throws Exception {
        int found = -1;
        for (JsonElement e : client().reportSlots().getAsJsonArray("slots")) {
            JsonObject slot = e.getAsJsonObject();
            if (!slot.get("playerSlot").getAsBoolean() && slot.get("x").getAsInt() == x
                    && slot.get("y").getAsInt() == y) {
                found = slot.get("slot").getAsInt();
            }
        }
        assertTrue("arrangement: the open screen has a slot of its own at " + x + "," + y, found >= 0);
        return found;
    }

    /** Pick up container slot {@code from} and put it down in the first empty slot of his inventory. */
    protected void takeToInventory(Events clientLog, int from, String what) throws Exception {
        int to = -1;
        for (JsonElement e : client().reportSlots().getAsJsonArray("slots")) {
            JsonObject slot = e.getAsJsonObject();
            if (to < 0 && slot.get("playerSlot").getAsBoolean() && !slot.get("hasStack").getAsBoolean()) {
                to = slot.get("slot").getAsInt();
            }
        }
        assertTrue("arrangement: he has room for " + what, to >= 0);
        click(clientLog, from, "taking " + what);
        click(clientLog, to, "putting " + what + " away");
    }

    /** One click on container slot {@code slot}, waited for the server's word that it took it. */
    protected void click(Events clientLog, int slot, String what) throws Exception {
        long mark = clientLog.mark();
        input().clickSlotAt(slot, 0);
        String confirmed = clientLog.await(mark, "client_click_confirmed", what, CLICK_BUDGET);
        assertTrue("arrangement: the server took the click " + what + ": " + confirmed,
                "true".equals(Events.text(Events.lastRecord(confirmed), "accepted")));
    }

    /** The release altitude typed into the guidance computer's altitude box, digit by digit. */
    protected void stateTheAltitude(Events clientLog, Block guidance) throws Exception {
        long mark = clientLog.mark();
        useBlock(guidance);
        serverOrClientScreen(clientLog, mark);
        JsonObject state = client().reportState();
        // The altitude box stands at (120, 16), 48 by 12, in the screen's own frame (`TileGuidanceComputer`).
        input().click(state.get("guiLeft").getAsInt() + 120 + 24, state.get("guiTop").getAsInt() + 16 + 6, 0);
        // One key a call, as a hand types; what the box took is read off the orbit the satellite is released onto.
        for (int i = 0; i < BELT_ALTITUDE_KM.length(); i++) {
            input().typeText(String.valueOf(BELT_ALTITUDE_KM.charAt(i)));
        }
        closeScreen();
    }

    /** The guidance computer's screen holds no slots of its own; its opening reaches him as his inventory's. */
    protected void serverOrClientScreen(Events clientLog, long mark) throws Exception {
        clientLog.awaitMatching(mark, "client_slot_set", r -> aContainerWindow(r),
                "a container", "the guidance computer opens its screen", SCREEN_BUDGET);
    }

    /**
     * He types {@code /time add <ticks>} and the server tells him the universe moved — the line
     * `msg.timeskip.command.universe` puts in his chat, with the number. A skip that did not happen would leave
     * every later verdict reading the belt's ordinary losses, so it is a link of its own.
     */
    protected void skipTheUniverse(Events clientLog, int ticks) throws Exception {
        long before = reply(server().read("stellurgytest space clock")).get("spaceClock").getAsLong();
        long mark = clientLog.mark();
        typeInChat(clientLog, "/time add " + ticks);
        String told = "The universe moved " + ticks + " tick(s) forward";
        String chat;
        try {
            chat = clientLog.awaitMatching(mark, "client_chat_received", r -> {
                for (String record : Events.records(r)) {
                    String text = Events.text(record, "text");
                    if (text != null && text.contains(told)) {
                        return true;
                    }
                }
                return false;
            }, "the skip", "his /time add moves the universe and he is told so", CHAT_BUDGET);
        } catch (AssertionError notTold) {
            throw new AssertionError(notTold.getMessage() + "\nhis chat: "
                    + clientLog.since(mark, "client_chat_received"), notTold);
        }
        // His client is told the new clock AT the skip: the server sends it before the chat line, over the same
        // connection, so the baseline carrying the jumped clock is applied before the line arrives. A client left
        // to its periodic sync would take it only after.
        double toldAt = Double.NaN;
        for (String record : Events.records(chat)) {
            String text = Events.text(record, "text");
            if (text != null && text.contains(told)) {
                toldAt = Events.number(record, "seq");
                break;
            }
        }
        String synced = clientLog.since(mark, "space_clock_synced");
        boolean clockFirst = false;
        for (String record : Events.records(synced)) {
            if (Events.number(record, "serverTick") >= before + ticks && Events.number(record, "seq") < toldAt) {
                clockFirst = true;
                break;
            }
        }
        assertTrue("C16 CLOCK-8: his client takes the skipped clock (at least " + (before + ticks) + ") before the"
                + " chat line telling him of the skip arrives; synced: " + synced + "\nchat: " + chat, clockFirst);
    }

    /**
     * Open the chat, type {@code line}, and send it — an operator's command, typed by him. One key a call: a call is
     * read in one client tick, and a hand does not press one key three times in a tick ("24000").
     */
    protected void typeInChat(Events clientLog, String line) throws Exception {
        long mark = clientLog.mark();
        press(KEY_CHAT);
        try {
            clientLog.awaitMatching(mark, "client_gui_opened", r -> {
                for (String record : Events.records(r)) {
                    if ("GuiChat".equals(Events.text(record, "gui")) && "false".equals(Events.text(record, "cancelled"))) {
                        return true;
                    }
                }
                return false;
            }, "his chat", "the chat key opens his chat", SCREEN_BUDGET);
        } catch (AssertionError noChat) {
            throw new AssertionError(noChat.getMessage() + "\nhis screen: " + client().reportState(), noChat);
        }
        for (int i = 0; i < line.length(); i++) {
            input().typeText(String.valueOf(line.charAt(i)));
        }
        input().pressScreenKey(KEY_RETURN);
    }

    // ---- Reading ----

    protected static JsonObject reply(List<String> lines) {
        String all = String.join("\n", lines);
        int open = all.indexOf('{');
        int close = all.lastIndexOf('}');
        assertTrue("a reply carries a JSON object: " + all, open >= 0 && close > open);
        return new JsonParser().parse(all.substring(open, close + 1)).getAsJsonObject();
    }

    /** The last record of {@code reply} at block {@code b} (its {@code x}, {@code y}, {@code z}), or empty. */
    protected static String lastAt(String reply, Block b) {
        String out = "";
        for (String r : Events.records(reply)) {
            if (Events.number(r, "x") == b.x && Events.number(r, "y") == b.y && Events.number(r, "z") == b.z) {
                out = r;
            }
        }
        return out;
    }

    /** Whether the last record of {@code reply} for container slot {@code slot} holds {@code item}. */
    protected static boolean slotHolds(String reply, int slot, String item) {
        String last = "";
        for (String r : Events.records(reply)) {
            if (Events.number(r, "slot") == slot) {
                last = r;
            }
        }
        return !last.isEmpty() && item.equalsIgnoreCase(Events.text(last, "item"));
    }

    /** Whether any record of {@code reply} is about a container window other than his own inventory (0). */
    protected static boolean aContainerWindow(String reply) {
        for (String r : Events.records(reply)) {
            if (Events.number(r, "window") > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * The first record of {@code reply} at {@code b} whose {@code field} is {@code value}, or empty. A terminal goes
     * on trying after a contact, and its next try may be out of sight: a contact is a record that HAPPENED.
     */
    protected static String firstAt(String reply, Block b, String field, String value) {
        for (String r : Events.records(reply)) {
            if (Events.number(r, "x") == b.x && Events.number(r, "y") == b.y && Events.number(r, "z") == b.z
                    && value.equals(Events.text(r, field))) {
                return r;
            }
        }
        return "";
    }

    /** The first record of {@code reply} at {@code b} whose {@code field} is above zero, or empty. */
    protected static String firstPositiveAt(String reply, Block b, String field) {
        for (String r : Events.records(reply)) {
            if (Events.number(r, "x") == b.x && Events.number(r, "y") == b.y && Events.number(r, "z") == b.z
                    && Events.number(r, field) > 0) {
                return r;
            }
        }
        return "";
    }

    /** The text {@code field} of {@code reply}'s last record at {@code b}; {@code null} when no record is at it. */
    protected static String textAt(String reply, Block b, String field) {
        String r = lastAt(reply, b);
        return r.isEmpty() ? null : Events.text(r, field);
    }

    /** Whether a record of {@code reply} is the server serving the container of the block at {@code b}. */
    protected static boolean servedAt(String reply, Block b) {
        for (String r : Events.records(reply)) {
            if ("gui_container_served".equals(Events.text(r, "type")) && b.key().equals(Events.text(r, "at"))
                    && !"null".equals(Events.text(r, "container"))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a record of {@code reply} is the server's scan (not a build) finishing at {@code assembler}. */
    protected static boolean scanFinishedAt(String reply, Block assembler) {
        for (String r : Events.records(reply)) {
            if (assembler.key().equals(Events.text(r, "pos")) && "false".equals(Events.text(r, "building"))
                    && "false".equals(Events.text(r, "remote"))) {
                return true;
            }
        }
        return false;
    }

    /** Whether a record of {@code reply} names the rocket born at {@code assembler} ({@code pos}). */
    protected static boolean bornAt(String reply, Block assembler) {
        for (String r : Events.records(reply)) {
            if (assembler.key().equals(Events.text(r, "pos"))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the satellite record's {@code heldIn} names {@code dim}. */
    protected static boolean heldIn(String record, int dim) {
        for (JsonElement e : new JsonParser().parse(record).getAsJsonObject().getAsJsonArray("heldIn")) {
            if (e.getAsInt() == dim) {
                return true;
            }
        }
        return false;
    }
}
