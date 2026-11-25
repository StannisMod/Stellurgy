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

/**
 * A player builds a satellite, flies it into the inner radiation belt on a rocket he assembled, watches it
 * from a ground terminal, skips the universe forward as the server's operator, and sees on the terminal what
 * the belt did to it: data lost aboard, and then a satellite that no longer answers.
 *
 * <p><b>The start.</b> Survival, on the home world, standing where he spawned. Laid around him before his first
 * input, as blocks he would have placed: a launch pad with its tower, a tier-1 rocket on it (motors, tanks, a
 * guidance computer, a seat and a satellite hatch), its assembler, a satellite builder (controller over its power
 * plug), a coal generator for each of the assembler and the builder, and a ground terminal under a solar
 * generator. In his inventory: coal,
 * the satellite's chassis, an optical primary function, a solar power source, a data unit and a blank id chip.
 * His start differs from the game as it ships in three granted ways ({@link #playerStart}): rockets need no fuel,
 * the home world's orbit line is at the top of the build band, and he is the server's operator.</p>
 *
 * <p><b>The walk, every act his own input.</b> He fuels the generator, builds the satellite at the builder's
 * screen, puts it in the rocket's hatch, states a release altitude on the guidance computer, puts the chip in
 * the terminal, assembles the rocket, boards it and launches it. The rocket releases the satellite at the orbit
 * line onto the orbit he stated and comes back down. Then he types {@code /time add} twice.</p>
 *
 * <p><b>The verdicts</b>, each on its own link: the satellite reaches his client (the server announced it to
 * him); his terminal's copy shows a contact; after the first skip a contact brings points lost aboard; after the
 * second the copy says the satellite does not answer, and that same contact brought the parts that failed. Every terminal verdict is read where the client applied
 * the server's update ({@code terminal_copy_applied}) — the copy the screen is drawn from — never off the
 * server.</p>
 *
 * <p>What it does not see: the drawn pages (render appearance, the human's); WHICH part each failure row names
 * (the copy's count of failed parts is read, not the slots); and the per-place sky.</p>
 */
@NewPath("a player assembles and launches a satellite, then uses explicitly granted operator time skips to observe its losses and failure on the ground terminal")
public class E1SatelliteFailureOnTheTerminalExpeditionE2ETest extends SatellitePlayerInstruments {
    @Override
    protected PlayerStart playerStart() {
        return PlayerStart.asShipped()
                .config("advRocketry/stellurgy.cfg", "rockets", "rocketsRequireFuel", "false")
                .harvested("advRocketry/planetDefs.xml",
                        PlayerStart.XmlInsertion.under("planet", "DIMID", "0", "orbitHeight", "255"))
                .asTheServersOperator();
    }

    @Pins({"MECH-SAT-32", "INV-RKT-26", "CLOCK-8"})
    @RedWitness(verdict = "the release", member = "EntityRocket#launch",
            at = "destinationDimId = this.world.provider.getDimension();", replacedBy = "",
            fails = "the rocket releases the satellite onto its orbit", on = "2026-10-26")
    @RedWitness(verdict = "the skip's losses", member = "TimeCommandGuard#onCommand", at = "TimeSkip.skip(server, ticks);",
            replacedBy = "", fails = "MECH-SAT-32: the contact after the skip reports more points lost", on = "2026-10-26")
    @RedWitness(verdict = "still sends its journal", member = "TileSatelliteTerminal#tryContact",
            at = "if (readout.take(sat.getId(), sat.lifeProgress().journal(), sat.doseReadings(), 0,",
            replacedBy = "if (false && readout.take(sat.getId(), sat.lifeProgress().journal(), sat.doseReadings(), 0,",
            fails = "carries the parts that failed", on = "2026-10-26")
    @RedWitness(verdict = "C16 CLOCK-8", member = "TimeSkip#skip",
            at = "PacketHandler.sendToPlayer(PacketSpaceClockSync.current(), player);", replacedBy = "",
            fails = "his client takes the skipped clock", on = "2026-10-26")
    @Test
    public void aSatelliteInTheBeltLosesDataAndThenFallsSilentOnHisTerminal() throws Exception {
        Events.Step step = GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks);
        Events serverLog = new Events(c -> String.join("\n", server().read(c)), step, evictions);
        Events clientLog = ClientEvents.of(client(), step, evictions);

        // ---- The start, laid around where he stands, before his first input. ----
        JsonObject where = reply(server().read("stellurgytest player position-of " + PLAYER));
        int px = (int) Math.floor(where.get("playerPosX").getAsDouble());
        int py = (int) Math.floor(where.get("playerPosY").getAsDouble());
        int pz = (int) Math.floor(where.get("playerPosZ").getAsDouble());
        Site site = new Site(px, py - 1, pz);
        layTheStart(site);
        give("minecraft:coal 64");
        give("minecraft:coal 64");
        give("stellurgy:satellite 1");
        give("stellurgy:satellitePrimaryFunction 1 0");
        give("stellurgy:satellitePowerSource 1 1");
        give("stellurgy:dataUnit 1 0");
        give("stellurgy:satelliteIdChip 1");

        // ---- Fuel the two coal generators: the builder's and the assembler's. ----
        openScreen(clientLog, site.generator, "the builder's coal generator");
        moveStack(clientLog, "minecraft:coal", onlyOwnSlot(), "the generator's fuel slot");
        closeScreen();
        openScreen(clientLog, site.assemblerGenerator, "the assembler's coal generator");
        moveStack(clientLog, "minecraft:coal", onlyOwnSlot(), "the generator's fuel slot");
        closeScreen();

        // ---- Build the satellite. The first use forms the builder; the second opens it. ----
        // A use of an unformed builder forms it; of a formed one — the tile checks its structure on its first tick,
        // and its plug may already stand there — it opens the screen. Whichever this one did, the next opens it.
        long formMark = serverLog.mark();
        long screenMark = clientLog.mark();
        useBlock(site.builder);
        String firstUse = serverLog.awaitMatching(formMark, null,
                r -> "true".equals(textAt(r, site.builder, "complete")) || servedAt(r, site.builder),
                "the builder answering", "the satellite builder forms, or opens its screen, at his use", SCREEN_BUDGET);
        if (servedAt(firstUse, site.builder)) {
            clientLog.awaitMatching(screenMark, "client_slot_set", r -> aContainerWindow(r),
                    "a container", "the satellite builder opens its screen", SCREEN_BUDGET);
        } else {
            openScreen(clientLog, site.builder, "the satellite builder");
        }
        moveStack(clientLog, "stellurgy:satellite", 7, "the chassis slot");
        moveStack(clientLog, "stellurgy:satellitePrimaryFunction", 0, "the primary function slot");
        moveStack(clientLog, "stellurgy:satellitePowerSource", 1, "a part slot");
        moveStack(clientLog, "stellurgy:dataUnit", 2, "a part slot");
        moveStack(clientLog, "stellurgy:satelliteIdChip", 9, "the chip slot");
        long builtMark = clientLog.mark();
        input().clickButtonAt(0);
        try {
            clientLog.awaitMatching(builtMark, "client_slot_set",
                    r -> slotHolds(r, 8, "stellurgy:satellite"),
                    "the built satellite", "the builder hands out a satellite once its job is done", BUILD_BUDGET);
        } catch (AssertionError notBuilt) {
            throw new AssertionError(notBuilt.getMessage() + "\nthe builder's slots now: " + client().reportSlots()
                    + "\nthe slot records: " + clientLog.since(builtMark, "client_slot_set")
                    + "\nenergy: generator " + server().read("stellurgytest energy stored " + HOME + " " + site.generator.words())
                    + " plug " + server().read("stellurgytest energy stored " + HOME + " " + site.builder.x + " "
                    + (site.builder.y - 1) + " " + site.builder.z)
                    + " controller " + server().read("stellurgytest energy stored " + HOME + " " + site.builder.words())
                    + "\ngenerator nbt " + client().tileNbt(site.generator.x, site.generator.y, site.generator.z)
                    + "\nbuilder nbt " + client().tileNbt(site.builder.x, site.builder.y, site.builder.z),
                    notBuilt);
        }
        takeToInventory(clientLog, 8, "the built satellite");
        takeToInventory(clientLog, 9, "the stamped id chip");
        closeScreen();

        // ---- Into the rocket's hatch; the release altitude on its guidance computer. ----
        openScreen(clientLog, site.hatch, "the rocket's satellite hatch");
        moveStack(clientLog, "stellurgy:satellite", onlyOwnSlot(), "the hatch's slot");
        closeScreen();
        stateTheAltitude(clientLog, site.guidance);

        // ---- The chip in his terminal. ----
        openScreen(clientLog, site.terminal, "the satellite terminal");
        // The chip slot is the satellite module's, drawn at (152, 10) (`TileSatelliteTerminal#getModules`).
        moveStack(clientLog, "stellurgy:satelliteIdChip", ownSlotAt(152, 10), "the terminal's chip slot");
        closeScreen();

        // ---- Assemble, board, launch. ----
        openScreen(clientLog, site.assembler, "the rocket assembler");
        long scanMark = serverLog.mark();
        input().clickButtonAt(0);
        serverLog.awaitMatching(scanMark, "assembler_pass_finished", r -> scanFinishedAt(r, site.assembler),
                "the scan", "the assembler scans the rocket on its pad", ASSEMBLY_BUDGET);
        long bornMark = serverLog.mark();
        input().clickButtonAt(1);
        String born = serverLog.awaitMatching(bornMark, "rocket_born",
                r -> bornAt(r, site.assembler),
                "the rocket", "the assembler builds the rocket standing on its pad", ASSEMBLY_BUDGET);
        closeScreen();
        long rocketEntity = (long) Events.number(Events.lastRecord(born), "e");

        long mountMark = clientLog.mark();
        lookAt(site.rocketSide);
        JsonObject pick = client().reportMouseOver();
        assertTrue("arrangement: the crosshair picks the rocket, not " + pick,
                "ENTITY".equals(pick.get("typeOfHit").getAsString())
                        && pick.get("entityId").getAsLong() == rocketEntity);
        press(USE);
        ClientEvents.awaitMounted(clientLog, mountMark, "he boards the rocket he assembled", SCREEN_BUDGET);

        long releaseMark = clientLog.mark();
        long launchMark = serverLog.mark();
        press(KEY_SPACE);
        String released;
        try {
            released = clientLog.await(releaseMark, "client_satellite_packet_applied",
                    "the rocket releases the satellite onto its orbit and the server tells him", RELEASE_BUDGET);
        } catch (AssertionError notReleased) {
            throw new AssertionError(notReleased.getMessage() + "\nwhere he is: "
                    + server().read("stellurgytest player position-of " + PLAYER) + "\nriding: "
                    + client().reportRidingEntity() + "\nchat: " + client().reportChat(10)
                    + "\nrocket: " + server().read("stellurgytest rocket info " + rocketEntity)
                    + "\nserver flight: " + serverLog.since(launchMark, "rocket_ff_traced")
                    + "\n" + serverLog.since(launchMark, "rocket_flight_set")
                    + "\n" + serverLog.since(launchMark, "rocket_launch_gate")
                    + "\nclient flight: " + clientLog.since(releaseMark, "rocket_ff_traced")
                    + "\n" + clientLog.since(releaseMark, "rocket_flight_set"), notReleased);
        }
        String satellite = Events.text(Events.lastRecord(released), "satellite");
        assertTrue("MECH-SAT-32: the released satellite is held in his home world's galaxy: " + released,
                heldIn(Events.lastRecord(released), HOME));
        JsonObject placed = reply(server().read("stellurgytest satellite place " + satellite));
        double altitudeKm = (placed.get("radiusM").getAsDouble()
                - placed.get("bodyRadiusEarths").getAsDouble() * EARTH_RADIUS_M) / 1000d;
        assertEquals("arrangement: the satellite was released at the altitude he typed: " + placed,
                Double.parseDouble(BELT_ALTITUDE_KM), altitudeKm, 1d);

        // ---- He brings the rocket down: a crewed rocket holds over its world after the release until its pilot
        // confirms the descent with the launch key (`EntityRocket#prepareLaunch`, in orbit). ----
        long landMark = serverLog.mark();
        press(KEY_SPACE);
        serverLog.awaitMatching(landMark, "rocket_landed", r -> {
            for (String record : Events.records(r)) {
                if (Events.number(record, "e") == rocketEntity && "server".equals(Events.text(record, "side"))) {
                    return true;
                }
            }
            return false;
        }, "the landing", "his rocket comes back down onto its world", RELEASE_BUDGET);

        // ---- He leaves the rocket: while he sits in it T designates a target instead of opening his chat. ----
        long leaveMark = clientLog.mark();
        input().holdKey(KEY_SNEAK);
        clientLog.await(leaveMark, "dismount", "he steps out of his rocket", SCREEN_BUDGET);
        input().releaseKey(KEY_SNEAK);

        // ---- His terminal sees it. ----
        long firstContactMark = clientLog.mark();
        String firstContact = clientLog.awaitMatching(firstContactMark, "terminal_copy_applied",
                r -> !firstAt(r, site.terminal, "outcome", "RECEIVED").isEmpty(),
                "a contact", "his terminal reaches the satellite and his copy says so", CONTACT_BUDGET);
        // The first contact may already bring losses: it counts everything since the release, and the belt costs a
        // buffer within minutes. The skip's own verdict is the contact AFTER it, which counts only since this one.
        assertTrue("MECH-SAT-32: his copy shows the contact: " + firstContact,
                !firstAt(firstContact, site.terminal, "outcome", "RECEIVED").isEmpty());

        // ---- A day skipped: what the belt cost while nobody watched. ----
        // The belt costs a few points every pass on its own, so the skip's verdict is a comparison: the contact after
        // a day skipped brings more lost points than any contact he has watched so far, each of which spans one pass.
        double mostLostWatched = 0d;
        for (String r : Events.records(clientLog.since(firstContactMark, "terminal_copy_applied"))) {
            if (Events.number(r, "x") == site.terminal.x && Events.number(r, "z") == site.terminal.z) {
                mostLostWatched = Math.max(mostLostWatched, Events.number(r, "lostAboard"));
            }
        }
        long lossMark = clientLog.mark();
        skipTheUniverse(clientLog, FIRST_SKIP);
        String losses = clientLog.awaitMatching(lossMark, "terminal_copy_applied",
                r -> !firstPositiveAt(r, site.terminal, "lostAboard").isEmpty(),
                "points lost aboard", "after a day in the belt, a contact brings word of data lost aboard",
                CONTACT_BUDGET);
        String lossContact = firstPositiveAt(losses, site.terminal, "lostAboard");
        assertTrue("MECH-SAT-32: the contact after the skip reports more points lost aboard satellite " + satellite
                        + " than any watched pass did (" + mostLostWatched + "): " + lossContact,
                Events.number(lossContact, "lostAboard") > mostLostWatched);

        // ---- Long enough more that its electronics have taken twice their budget: it no longer answers. ----
        // The span is measured, not assumed: the dose its parts hold over the time it has lived so far, read off
        // the satellite (`satellite life`), against the budget production stops electronics at.
        JsonObject life = reply(server().read("stellurgytest satellite life " + satellite));
        double dose = 0d;
        for (JsonElement part : life.getAsJsonArray("parts")) {
            dose = Math.max(dose, part.getAsJsonObject().get("dose").getAsDouble());
        }
        double lived = life.get("segments").getAsDouble() * life.get("segmentTicks").getAsDouble();
        assertTrue("arrangement: the satellite has taken a dose to measure a rate from: " + life, dose > 0d && lived > 0d);
        long secondSkip = (long) Math.ceil((2d * ELECTRONICS_BUDGET_GY - dose) / (dose / lived));
        assertTrue("arrangement: the skip that kills it fits one /time add (" + secondSkip + " ticks)",
                secondSkip > 0 && secondSkip <= Integer.MAX_VALUE);
        long silentMark = clientLog.mark();
        skipTheUniverse(clientLog, (int) secondSkip);
        String silent;
        try {
            silent = clientLog.awaitMatching(silentMark, "terminal_copy_applied",
                    r -> !firstAt(r, site.terminal, "outcome", "SILENT").isEmpty(),
                    "no answer", "after its electronics took their budget twice over, his terminal is in contact and the satellite does not answer",
                    CONTACT_BUDGET);
        } catch (AssertionError notSilent) {
            StringBuilder outcomes = new StringBuilder();
            for (String r : Events.records(clientLog.since(silentMark, "terminal_copy_applied"))) {
                outcomes.append(Events.text(r, "outcome")).append("/lost ").append(Events.text(r, "lostAboard"))
                        .append("/parts ").append(Events.text(r, "partsFailed")).append("; ");
            }
            throw new AssertionError(notSilent.getMessage() + "\noutcomes: " + outcomes + "\nsatellite: "
                    + server().read("stellurgytest satellite life " + satellite), notSilent);
        }
        String silentCopy = firstAt(silent, site.terminal, "outcome", "SILENT");
        assertEquals("MECH-SAT-32: the copy says the satellite is in contact and silent: " + silent, "SILENT",
                Events.text(silentCopy, "outcome"));
        // The same copy: the contact that found it dead still brought its journal, the failure that silenced it
        // among the rows — what the expedition's player reads to place the loss on the orbit.
        assertTrue("MECH-SAT-10: a satellite whose primary stopped still sends its journal, so the copy that says"
                        + " it is silent carries the parts that failed: " + silentCopy,
                Integer.parseInt(Events.text(silentCopy, "partsFailed")) > 0);
    }

}
