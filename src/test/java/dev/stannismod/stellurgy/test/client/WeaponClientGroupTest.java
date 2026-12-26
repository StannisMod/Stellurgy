package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import dev.stannismod.stellurgy.weapon.TurretMechanism;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import org.junit.After;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Weapons as a real client sees and drives them: a beam and a round reaching the player who stands
 * near them (and not the one four kilometres off), a beam's corner, a turret's bearing, friend and foe
 * at the gun and at the sensor, the buttons and the readout of the weapon screens, the linker that names
 * a battery's target, and the repairs a player makes by hand.
 *
 * <p>NEW-GROUP: weapons as a real client sees and drives them. No existing client group holds the weapon
 * cluster: {@code MachineGuiClientGroupTest} holds the reach rule every machine screen shares, not what a
 * weapon does, and every other weapon test is on the server, where no player exists to carry a code, stand
 * near a beam or press a button. These are mechanics tests, not e2e: each arranges the weapon's state by
 * probe, and several act through verbs that name their target ({@code rightClickBlock},
 * {@code clickButtonById}).</p>
 *
 * <h2>What sharing one world changes, and what each scenario does about it</h2>
 *
 * <p>Each scenario stands on its own plot ({@link #plot()}, {@link #site()}), in the open-air band, and
 * builds its own floor where its player must stand. Nothing it builds is in a sibling's plot, with one
 * named exception: the two far controls ({@link #FAR_OFFSET}) stand four kilometres east of their own
 * plot, which is east of every plot of this class's lane.</p>
 *
 * <p>Three things a scenario does here would reach the scenarios after it, and each is undone when it
 * ends ({@link #undoWhatThisScenarioLeftInTheWorld}): a battery left charged and aimed fires on the
 * shared player wherever he is next (so every fixture is filled with air), a chunk held loaded stays held
 * (so it is released), and {@code doMobSpawning} and the game mode are world state (so they are put
 * back). An undo that fails fails the scenario that owed it.</p>
 *
 * <p><b>What it does not see.</b> A round that misses keeps flying for up to
 * {@link Weapons#ROUND_LIFETIME_TICKS} after its gun is gone; the linker's and the console's guns fire
 * east, along the lane, toward plots no scenario has built on yet. They are aimed level at a point and
 * nothing leads them for the fall, so a miss drops below the band before it can reach the next plot; that
 * is reasoned, not measured.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class WeaponClientGroupTest extends AbstractSharedClientTest {

    /**
     * MECH-FCS-30/31/32: a real console receives only held measurements, the player selects a white
     * rock return, and the real beam removes that rock. The gun, power and target rock are arranged;
     * the act is through the client's mouse and console packets. This is a mechanics joint, not an
     * e2e of building and powering a battery. Surface sampling, packet delivery, selection and firing
     * are all production; no target is supplied by a probe. It does not cover remote ship transport.
     */
    @Test
    @Pins({"MECH-FCS-30", "MECH-FCS-31", "MECH-FCS-32"})
    @Wait(shape = Wait.Shape.STIMULUS, at = "for (int page = 0; page < index / 4; page++) {",
            why = "One page press per preceding page; the count is the input sequence, never a poll of readiness.")
    @RedWitness(member = "TileWeaponConsole#showReadout",
            at = "pictureDisplay.receive(readout.getCompoundTag(\"picture\"))",
            replacedBy = "pictureDisplay.receive(new NBTTagCompound())",
            fails = "the measured rock arrives at the instrument", on = "2026-11-25")
    @RedWitness(member = "TileWeaponConsole#useNetworkData",
            at = "state.designateContact(nbt.getString(\"contact\"), dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world))",
            replacedBy = "false",
            fails = "the console returns the player designation", on = "2026-11-25")
    @RedWitness(member = "ModuleTacticalPicture#renderForeground",
            at = "TacticalDisplay.markHalfWidth(contact.getDouble(\"quality\"))",
            replacedBy = "TacticalDisplay.markHalfWidth(1)",
            fails = "the weaker measurement widens the rendered mark", on = "2026-11-25")
    @RedWitness(member = "SurfaceScan#sweep", at = "new ContactObservation(track, ContactClass.WHITE,",
            replacedBy = "new ContactObservation(track, ContactClass.YELLOW,",
            fails = "the measured terrain is white", on = "2026-11-25")
    @RedWitness(member = "TileTurret#getEffectiveTarget",
            at = "interceptOf(measured.getPosition(), measured.getVelocity())",
            replacedBy = "interceptOf(measured.getPosition().addVector(100, 0, 0), measured.getVelocity())",
            fails = "the measured rock is broken", on = "2026-11-25")
    @RedWitness(member = "TacticalDisplay#writeWithProvenance", at = "explicitDesignation != null && !designationPresent",
            replacedBy = "false", fails = "the lost designation remains explicit", on = "2026-11-25")
    public void thePictureDesignatesAMeasuredWhiteRockAndTheBatteryBreaksIt() throws Exception {
        int dim = site().dim, x = site().x + BEAM_GUN_DX, y = site().y, z = site().z;
        buildBeamGun(x, y, z);
        // The console replaces one cooling jacket and directly touches the turret; the other jacket remains.
        int consoleX = x, consoleZ = z + 1;
        place("stellurgy:weaponConsole", consoleX, y, consoleZ);
        long assembledMark = serverEvents().mark();
        // GunSpec.Builder starts at 6 degrees and each registered barrel subtracts 0.8 degrees.
        // Eight real barrels make this handoff test's beam true, so scatter cannot hide its aim.
        final int truingBarrels = 8;
        for (int barrel = 0; barrel < truingBarrels; barrel++) place("stellurgy:gunBarrel", x, y + 4 + barrel, z);
        Weapons.awaitAssembled(serverEvents(), assembledMark, x, y, z, BEAM_GUN_PARTS - 1 + truingBarrels,
                "the true beam's complete assembly");
        requireArranged("the handoff fixture must have zero mechanical spread", readTurret(x, y, z).number("spread") == 0);
        Events client = clientEvents();
        long bodyMark = client.mark();
        place("minecraft:stone", consoleX + 2, y - 1, consoleZ);
        arrange("summon minecraft:armor_stand " + (consoleX + 2.5D) + " " + y + " " + (consoleZ + .5D));
        undoAtEnd("the nearby unmeasured body removed", () -> arrange("kill @e[type=armor_stand,x="
                + (consoleX + 2) + ",y=" + y + ",z=" + consoleZ + ",r=2]").raw());
        standBesideTheBeamGun(x, y, z);
        client.awaitMatching(bodyMark, "entity_joined_world", reply -> {
            for (String joined : Events.recordsWhere(reply, "cls", "EntityArmorStand")) {
                if (Events.number(joined, "x") == consoleX + 2.5D
                        && Events.number(joined, "z") == consoleZ + .5D) return true;
            }
            return false;
        }, "the armor stand at this fixture's coordinates", "the client really holds the nearby unmeasured body",
                Weapons.ARRANGEMENT_TICKS);
        undoAtEnd("the picture screen closed", () -> bot().closeScreen());
        long emptyMark = client.mark();
        bot().rightClickBlock(consoleX, y, consoleZ, EnumFacing.UP, EnumHand.MAIN_HAND);
        client.awaitRecordWithFields(emptyMark, "client_console_readout", "this console opens", Weapons.ARRANGEMENT_TICKS,
                "pos", Weapons.at(consoleX, y, consoleZ));
        bot().input().clickButtonAt(5);
        String empty = client.awaitRecordWithFields(emptyMark, "tactical_display_received", "the empty instrument is delivered",
                Weapons.SUBJECT_TICKS, "sensors", "0");
        assertEquals("a loaded world does not supply unmeasured contacts", 0, Reply.of("display record", empty).arrayLength("contacts"));
        String next = client.awaitRecordWithField(emptyMark, "tactical_display_text", "text", ">",
                "the instrument draws its next-page control", Weapons.SUBJECT_TICKS);
        String designate = client.awaitRecordWithField(emptyMark, "tactical_display_text", "text", "Designate selected",
                "the console draws its designation control", Weapons.SUBJECT_TICKS);
        long measuredMark = client.mark();
        String qualityBefore = read("stellurgytest config get fireControlSensorActiveLockQuality").requireOk().text("value");
        undoAtEnd("the illumination quality restored", () -> arrange(
                "stellurgytest config set fireControlSensorActiveLockQuality " + qualityBefore).requireOk());
        arrange("stellurgytest config set fireControlSensorActiveLockQuality 0.9").requireOk();
        int rockX = x + BEAM_TARGET_RANGE;
        // A detached stone body: the active +X ray crosses its face at the sensor's own height.
        arrange("stellurgytest fill " + dim + " " + rockX + " " + y + " " + (z - 2) + " " + rockX + " "
                + (y + 2) + " " + (z + 4) + " minecraft:stone").requireOk();
        long sensedMark = serverEvents().mark();
        place("stellurgy:fireControlSensor", x, y, z + 2);
        arrange("stellurgytest sensor charge " + dim + " " + x + " " + y + " " + (z + 2)).requireOk();
        arrange("stellurgytest sensor mode " + dim + " " + x + " " + y + " " + (z + 2) + " active").requireOk();
        String surfaceAppeared = serverEvents().awaitMatching(sensedMark, "tactical_picture", reply -> {
            for (String contact : Events.recordsWhere(reply, "edge", "ContactAppeared")) {
                if (Math.abs(Events.number(contact, "x") - rockX) < .001D
                        && Events.number(contact, "y") == y + .5D && Events.number(contact, "z") == z + 2.5D) return true;
            }
            return false;
        }, "the measurement of this rock face", "the sensor publishes the rock measurement", Weapons.SUBJECT_TICKS);
        String key = null;
        for (String contact : Events.recordsWhere(surfaceAppeared, "edge", "ContactAppeared")) {
            if (Math.abs(Events.number(contact, "x") - rockX) < .001D
                    && Events.number(contact, "y") == y + .5D && Events.number(contact, "z") == z + 2.5D) key = Events.text(contact, "subject");
        }
        final String measuredKey = java.util.Objects.requireNonNull(key);
        String received = client.awaitMatching(measuredMark, "tactical_display_received",
                reply -> displayRow(reply, measuredKey, null) != null, "the exact measured surface key",
                "the measured rock arrives at the instrument", Weapons.SUBJECT_TICKS);
        JsonObject row = displayRow(received, key, null);
        assertEquals("the measured terrain is white", "WHITE", row.get("class").getAsString());
        assertTrue("quality is transmitted", row.get("quality").getAsDouble() > 0);
        Reply held = read("stellurgytest weaponconsole picture " + dim + " " + consoleX + " " + y + " " + consoleZ).requireOk();
        boolean sameMeasurement = false;
        for (String candidate : held.objectArray("contacts")) {
            Reply serverRow = Reply.of("held contact", candidate);
            // The producer always writes a subject on every contact row: the picture serialises
            // each track's subject id unconditionally.
            if (key.equals(serverRow.text("subject"))) {
                assertEquals("the wire carries the picture's measured point", serverRow.number("x"), row.get("x").getAsDouble(), 0);
                sameMeasurement = true;
            }
        }
        requireArranged("the server must still hold the transmitted surface", sameMeasurement);
        int index = row.get("index").getAsInt();
        JsonObject geometry = bot().reads().reportState();
        int left = geometry.get("guiLeft").getAsInt(), top = geometry.get("guiTop").getAsInt();
        for (int page = 0; page < index / 4; page++) {
            bot().input().click(left + (int) Events.number(next, "x"), top + (int) Events.number(next, "y"), 0);
        }
        String heading = client.awaitRecordWithField(measuredMark, "tactical_display_text", "text", " " + (index + 1) + " White ",
                "the measured rock's row is drawn", Weapons.SUBJECT_TICKS);
        double highWidth = Events.number(heading, "markWidth");
        long poorMark = client.mark();
        arrange("stellurgytest config set fireControlSensorActiveLockQuality 0.1").requireOk();
        client.awaitMatching(poorMark, "tactical_display_received", reply -> {
            JsonObject poor = displayRow(reply, measuredKey, null);
            return poor != null && poor.get("quality").getAsDouble() < row.get("quality").getAsDouble();
        }, "the same surface held at lower quality", "the weaker measurement reaches the display", Weapons.SUBJECT_TICKS);
        String poorHeading = client.awaitRecordWithField(poorMark, "tactical_display_text", "text", " " + (index + 1) + " White ",
                "the weaker measurement is drawn", Weapons.SUBJECT_TICKS);
        assertTrue("the weaker measurement widens the rendered mark", Events.number(poorHeading, "markWidth") > highWidth);
        arrange("stellurgytest config set fireControlSensorActiveLockQuality 0.9").requireOk();
        bot().input().click(left + (int) Events.number(heading, "x"), top + (int) Events.number(heading, "y"), 0);
        long orderMark = client.mark();
        long firedMark = serverEvents().mark();
        bot().input().click(left + (int) Events.number(designate, "x"), top + (int) Events.number(designate, "y"), 0);
        client.awaitMatching(orderMark, "tactical_display_received", reply -> displayRow(reply, measuredKey, "player") != null,
                "the selected key marked PLAYER", "the console returns the player designation", Weapons.SUBJECT_TICKS);
        System.out.println("Tactical picture capture: " + bot().reads().screenshot("task396-picture"));
        chargeTurret(x, y, z);
        Weapons.awaitBeam(serverEvents(), firedMark, x, y, z, "the beam follows the measured surface");
        String stages = serverEvents().awaitMatching(firedMark, "block_stage_set", reply -> {
            for (String stage : Events.recordsWhere(reply, "pos", Weapons.at(rockX, y, z + 2))) {
                if (Events.number(stage, "to") >= Events.number(stage, "max")) return true;
            }
            return false;
        }, "the selected rock reaches complete damage", "the measured rock is broken", Weapons.SUBJECT_TICKS);
        assertTrue("the rock receives structural damage", !Events.recordsWhere(stages, "pos", Weapons.at(rockX, y, z + 2)).isEmpty());
        client.awaitRecordWithField(orderMark, "tactical_display_received", "designationLost", true,
                "the lost designation remains explicit", Weapons.SUBJECT_TICKS);
        client.awaitRecordWithField(orderMark, "tactical_display_text", "text", "PLAYER: no held track",
                "the lost designation is drawn without a ghost target", Weapons.SUBJECT_TICKS);
        long powerMark = client.mark();
        arrange("stellurgytest sensor drain " + dim + " " + x + " " + y + " " + (z + 2)).requireOk();
        client.awaitRecordWithField(powerMark, "tactical_display_received", "degraded", true,
                "the unpowered sensor is reported as degraded", Weapons.SUBJECT_TICKS);
    }

    /** Read the display's consumed rows from its test-only seam; no world or target lookup. */
    private static JsonObject displayRow(String reply, String key, String designation) {
        JsonObject found = null;
        for (String record : Events.records(reply)) {
            String[] rows = Reply.of("display record", record).objectArray("contacts");
            for (int index = 0; index < rows.length; index++) {
                JsonObject row = new com.google.gson.JsonParser().parse(rows[index]).getAsJsonObject();
                if (key.equals(row.get("key").getAsString())
                        && (designation == null || designation.equals(row.get("designation").getAsString()))) {
                    row.addProperty("index", index);
                    found = row;
                }
            }
        }
        return found;
    }

    /**
     * INV-FCS-26: actual mouse/keyboard input edits the console's fields and Enter submits the policy.
     * The fixture and GUI opening are arranged; this is a mechanics test of the controls and packet
     * handoff, not an e2e of reaching the console. The one-minute link budget is a delivery deadline,
     * never a physical result or an absence verdict.
     */
    @Test
    @Pins("INV-FCS-26")
    @RedWitness(member = "TileWeaponConsole#useNetworkData",
            at = "state.setTolerance(tolerance, dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world))",
            replacedBy = "state.setTolerance(state.getTolerance(), dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world))",
            fails = "the entered tolerance returns from the server", on = "2026-11-04")
    @RedWitness(member = "TileWeaponConsole#useNetworkData",
            at = "state.resetContactMemory(dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world))",
            replacedBy = "state.getTolerance()",
            fails = "the reset forgets the observed act", on = "2026-11-04")
    public void theConsolesToleranceFieldsSubmitThroughThePlayersKeyboard() throws Exception {
        FixtureSite fixture = site();
        int dim = fixture.dim;
        int x = fixture.x;
        int y = fixture.y;
        int z = fixture.z;
        clearAtEnd(x, y - 1, z, x + 4, y + 2, z + 8, "the tolerance console, sensor and their standing floor");
        String sensorsBefore = read("stellurgytest config get enableFireControlSensor").requireOk().text("value");
        undoAtEnd("sensor configuration restored", () -> arrange("stellurgytest config set enableFireControlSensor "
                + sensorsBefore).requireOk());
        arrange("stellurgytest config set enableFireControlSensor true").requireOk();
        undoAtEnd("the observed body removed", () -> arrange("kill @e[type=armor_stand,x=" + x + ",y=" + y
                + ",z=" + (z + 8) + ",r=2]").raw());
        undoAtEnd("the tolerance editor's modifier released",
                () -> bot().input().releaseKey(org.lwjgl.input.Keyboard.KEY_LCONTROL));
        undoAtEnd("the tolerance editor closed", () -> {
            if (!bot().reads().reportState().get("screen").getAsString().isEmpty()) {
                bot().input().pressScreenKey(org.lwjgl.input.Keyboard.KEY_ESCAPE);
            }
        });
        arrange("stellurgytest fill " + dim + " " + x + " " + (y - 1) + " " + z + " "
                + (x + 4) + " " + (y - 1) + " " + (z + 2) + " minecraft:stone").requireOk();
        assertTrue("the policy's real console is placed", arrange("stellurgytest place " + dim + " "
                + x + " " + y + " " + z + " stellurgy:weaponConsole").bool("placed"));
        Events server = serverEvents();
        long sensed = server.mark();
        arrange("stellurgytest place " + dim + " " + (x + 1) + " " + y + " " + z
                + " stellurgy:fireControlSensor").requireOk();
        arrange("stellurgytest place " + dim + " " + x + " " + (y - 1) + " " + (z + 8)
                + " minecraft:stone").requireOk();
        arrange("summon minecraft:armor_stand " + (x + 0.5D) + " " + y + " " + (z + 8.5D));
        String appeared = server.awaitRecordWithFields(sensed, "tactical_picture", "the console's installation holds a body",
                Weapons.SUBJECT_TICKS, "edge", "ContactAppeared", "classification", "WHITE");
        String subject = Events.text(appeared, "subject");
        standOnFloorTheClientHolds(x + 2.5D, y, z + 0.5D, 90.0F, 30.0F, "beside the tolerance console");
        Events client = clientEvents();
        long opened = client.mark();
        ClientGuiTestSupport.openGuiByRightClick(bot(), client, x, y, z);
        client.awaitRecordWithFields(opened, "client_console_readout", "the console receives its server policy",
                20 * 60, "pos", x + "," + y + "," + z);
        com.google.gson.JsonObject gui = bot().reads().reportState();
        String[] values = {"10", "30", "1"};
        for (int field = 0; field < values.length; field++) {
            int fieldX = bot().reads().invokeStaticInt(ClientTextFields.class.getName(),
                    "coordinateOnClient", field, 0).get("returned").getAsInt();
            int fieldY = bot().reads().invokeStaticInt(ClientTextFields.class.getName(),
                    "coordinateOnClient", field, 1).get("returned").getAsInt();
            bot().input().click(gui.get("guiLeft").getAsInt() + fieldX,
                    gui.get("guiTop").getAsInt() + fieldY, 0);
            bot().input().holdKey(org.lwjgl.input.Keyboard.KEY_LCONTROL);
            bot().input().pressScreenKey(org.lwjgl.input.Keyboard.KEY_A);
            bot().input().releaseKey(org.lwjgl.input.Keyboard.KEY_LCONTROL);
            bot().input().typeText(values[field]);
        }
        long submitted = client.mark();
        bot().input().pressScreenKey(org.lwjgl.input.Keyboard.KEY_RETURN);
        client.awaitRecordWithFields(submitted, "client_console_readout",
                "the entered tolerance returns from the server", 20 * 60,
                "pos", x + "," + y + "," + z, "toleranceFirstPercent", "10.0",
                "toleranceSecondPercent", "30.0", "forgivenessPercentPerMinute", "1.0");
        Reply policy = read("stellurgytest weaponconsole picture " + dim + " " + x + " " + y + " " + z)
                .requireOk();
        assertEquals("INV-FCS-26 first percent", 0.1D, policy.number("firstFraction"), 0.0D);
        assertEquals("INV-FCS-26 second percent", 0.3D, policy.number("secondFraction"), 0.0D);
        assertEquals("INV-FCS-26 game-minute conversion", 1.0D / 120000.0D,
                policy.number("forgivenessFractionPerTick"), 0.0D);
        long launched = server.mark();
        act("stellurgytest shot fire " + dim + " " + (x + 0.5D) + " " + (y + 0.5D) + " "
                + (z + 8.5D) + " 0 0 -1 1 1").requireOk();
        server.awaitRecordWithFields(launched, "tactical_picture", "the console remembers the seen hostile launch",
                Weapons.SUBJECT_TICKS, "edge", "ClassChanged", "subject", subject, "to", "RED");
        long reset = server.mark();
        bot().input().clickButtonAt(3);
        server.awaitRecordWithFields(reset, "tactical_picture", "the reset forgets the observed act",
                Weapons.SUBJECT_TICKS, "edge", "ClassChanged", "subject", subject, "to", "WHITE");
        bot().input().pressScreenKey(org.lwjgl.input.Keyboard.KEY_ESCAPE);
    }

    @Override
    protected String subsystem() {
        return "weapons";
    }

    /**
     * The harness's single client always joins under this name.
     */
    private static final String PLAYER = "ForgeTestClient";

    /**
     * How far east of its own gun a far control's gun or round stands: four kilometres, comfortably
     * outside the default 256-block visibility radius, and further east than the whole lane this class's
     * plots are allocated on, so no sibling's plot lies under it.
     */
    private static final int FAR_OFFSET = 4_000;

    // ---- a beam reaches the player near it, and not the one far away

    /**
     * Whether a burning beam is visible to the player standing next to the gun.
     *
     * <p>A held beam is not an entity, not a block and not a particle: it is a line the server resolves
     * every tick and forgets. Vanilla replicates none of that, so "you can see the gun burning" is entirely
     * a claim about a packet channel, and the only place it can be checked is a real client. What is
     * asserted is what the renderer draws FROM — the client's own tracker of burning beams, as its
     * {@code client_beam_drawn} record; whether it LOOKS like a laser stays a human's judgement.</p>
     *
     * <p>The far half is what makes it evidence: a beam burning four kilometres away must NOT arrive, or
     * the filter that keeps every battery in the world off every connection is doing nothing. "Nothing
     * arrived" is a reading only once two things hold. The far gun really burned — its own
     * {@code turret_beam} edge says it lit. And that announcement had time to arrive: the far gun lit
     * BEFORE the near one (the server log orders the two edges), and every packet the server sends this
     * player travels one ordered connection, so a far packet would have been drawn before the near gun's —
     * which the client DID draw. The near half is therefore the far half's instrument check as well as its
     * own claim.</p>
     *
     * <p>Each gun is charged once, after it is aimed, and the wait is a link on the edge that charge
     * produces: a gun that burns its buffer down goes dark, but the edge it announced when it lit is
     * already in the log.</p>
     */
    @Pins("INV-SHOT-09")
    @RedWitness(member = "ProximityBroadcast#sendNearSegment",
            at = "if (distanceSqToSegment(player.posX, player.posY, player.posZ, from, to) > radiusSq)",
            replacedBy = "if (Boolean.FALSE)",
            fails = "a beam burning four kilometres away was replicated to this client anyway",
            on = "2026-10-20")
    @Test
    public void aBeamBurningNearbyIsDrawnByTheClientAndOneFourKilometresAwayIsNot() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int y = site().y, z = site().z;
        int nearX = plot().x(BEAM_GUN_DX);
        int farX = nearX + FAR_OFFSET;

        long built = server.markInstrumented();
        buildBeamGun(farX, y, z);
        buildBeamGun(nearX, y, z);
        Weapons.awaitAssembled(server, built, farX, y, z, BEAM_GUN_PARTS, "the far beam gun never assembled");
        Weapons.awaitAssembled(server, built, nearX, y, z, BEAM_GUN_PARTS, "the near beam gun never assembled");
        // He stands beside the near gun for the whole scenario, so which gun is in range never changes
        // while anything burns.
        standBesideTheBeamGun(nearX, y, z);

        long clientMark = client.mark();
        long burning = server.mark();
        aimAtAnIronWall(farX, y, z);
        chargeTurret(farX, y, z);
        String farLit = server.awaitMatching(burning, "turret_beam",
                reply -> !Events.recordsWhereAll(reply, "pos", Weapons.at(farX, y, z), "lit", "true").isEmpty(),
                "at the far gun, lit", "the far gun never burned at all, so this run proves nothing"
                        + " about the filter", Weapons.SUBJECT_TICKS);

        aimAtAnIronWall(nearX, y, z);
        chargeTurret(nearX, y, z);
        String nearLit = server.awaitMatching(burning, "turret_beam",
                reply -> !Events.recordsWhereAll(reply, "pos", Weapons.at(nearX, y, z), "lit", "true").isEmpty(),
                "at the near gun, lit", "the near gun never burned, so nothing below is about"
                        + " replication", Weapons.SUBJECT_TICKS);
        long farSeq = (long) Events.number(
                Events.recordsWhereAll(farLit, "pos", Weapons.at(farX, y, z), "lit", "true").get(0), "seq");
        long nearSeq = (long) Events.number(
                Events.recordsWhereAll(nearLit, "pos", Weapons.at(nearX, y, z), "lit", "true").get(0), "seq");
        assertTrue("the far gun did not light before the near one (far seq " + farSeq + ", near seq "
                + nearSeq + "), so its announcement is not guaranteed to precede the near gun's on the"
                + " connection and the silence below would be about timing", farSeq < nearSeq);

        client.awaitRecordWithFields(clientMark, "client_beam_drawn",
                "a beam burning beside the player never reached the client: a held beam is a server-side"
                        + " line, so a client that is not told about one cannot draw it and the weapon fires"
                        + " invisibly. gun=" + readTurret(nearX, y, z),
                Weapons.SUBJECT_TICKS, "pos", Weapons.at(nearX, y, z));

        String drawn = client.since(clientMark, "client_beam_drawn");
        Events.assertInstrumentRan(drawn, "client_beam_events", "no far beam was drawn");
        assertTrue("a beam burning four kilometres away was replicated to this client anyway — the"
                        + " visibility filter is not filtering, and every gun in the world would be drawn on"
                        + " every connection: " + drawn,
                Events.recordsWhere(drawn, "pos", Weapons.at(farX, y, z)).isEmpty());
    }

    // ---- a bent beam is drawn bent

    /**
     * A beam a mirror turned is DRAWN turned, and not straight through the mirror that turned it.
     *
     * <p>The server resolves a bent beam as a path with a corner in it. Everything about that is
     * invisible from the client's side unless the corner crosses the wire: a beam sent as two ends is still
     * one beam, still drawn — and drawn as a laser passing clean through a plate that is reflecting it. So
     * "a beam is drawn" cannot see this; what is read is the client's own record of what it drew,
     * {@code client_beam_drawn}, whose {@code bent} comes off the path the renderer holds.</p>
     *
     * <p>The control leg is the ordinary beam. A gun burning into an iron wall must be drawn with NO
     * corner: without that half, a bug that reported every beam as bent would pass this method.</p>
     *
     * <p>The gun is charged once per leg, after the thing it burns into is in place. Square-on to the
     * mirror the beam comes back down its own line and wears the gun away, so a gun gone by the end of
     * the second leg is the arrangement working; the corner is drawn on the first tick the mirror stands
     * in the beam.</p>
     */
    @Pins("INV-GUN-08")
    @RedWitness(member = "PacketBeamState#of",
            at = "packet.path.size() >= MAX_POINTS",
            replacedBy = "packet.path.size() >= 2",
            fails = "with a mirror in the beam's way the client is still drawing a straight line",
            on = "2026-10-20")
    @Test
    public void aBeamTurnedByAMirrorReachesTheClientWithItsCornerInIt() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int y = site().y, z = site().z;
        int gunX = plot().x(BEAM_GUN_DX);
        int targetX = gunX + BEAM_TARGET_RANGE;

        long built = server.markInstrumented();
        buildBeamGun(gunX, y, z);
        Weapons.awaitAssembled(server, built, gunX, y, z, BEAM_GUN_PARTS, "the beam gun never assembled");
        standBesideTheBeamGun(gunX, y, z);

        // What the beam burns into is a WALL as wide as the gun's own cone at that range, never one block:
        // every tick's beam leaves inside a cone of the spec's half-angle (`TurretFireControl#spread`), so
        // a one-block target is missed most ticks — measured 2026-10-20, 4 hits in a 40-tick burn, and a
        // whole burn that never met the mirror at all. Computed from the gun's own spread, read off it.
        Reply gun = readTurret(gunX, y, z).requireOk("read the gun's spread");
        int half = (int) Math.ceil(Math.tan(Math.toRadians(gun.number("spread"))) * BEAM_TARGET_RANGE + 0.5D);
        requireArranged("the gun's cone at its target must fit the cleared site (half-width " + half
                + ", spread " + gun.number("spread") + ")", half >= 1 && half <= MAX_CLEARED_CONE_HALF_BLOCKS);
        clearAtEnd(targetX, y - half, z - half, targetX + 1, y + half, z + half, "the walls the beam burns into");
        String wall = targetX + " " + (y - half) + " " + (z - half) + " " + targetX + " " + (y + half) + " " + (z + half);
        String backing = (targetX + 1) + " " + (y - half) + " " + (z - half) + " " + (targetX + 1) + " " + (y + half)
                + " " + (z + half);

        // Leg one, the control: plain iron. A beam that meets it is a straight line to its end.
        arrange("stellurgytest fill " + plot().dim + " " + wall + " minecraft:iron_block").requireOk("build the iron wall");
        long straight = client.mark();
        aimTurret(gunX, y, z, targetX + 0.5D, y + 0.5D, z + 0.5D);
        chargeTurret(gunX, y, z);
        String drawn = client.awaitMatching(straight, "client_beam_drawn",
                reply -> !Events.recordsWhere(reply, "pos", Weapons.at(gunX, y, z)).isEmpty(),
                "for this gun", "the beam never reached the client at all, so nothing here measured"
                        + " how it is drawn: " + readTurret(gunX, y, z), Weapons.SUBJECT_TICKS);
        String first = Events.recordsWhere(drawn, "pos", Weapons.at(gunX, y, z)).get(0);
        assertEquals("a beam burning into a plain iron wall was drawn with a corner in it. Nothing "
                + "turned it, so either the server invented a bend or the client is calling every "
                + "beam bent — and the mirror leg would then pass for that reason rather than for the "
                + "mirror: " + first, "false", Events.text(first, "bent"));

        // Leg two: swap the iron the beam is standing on for a mirror. Same gun, same aim, same
        // distance — the ONE thing that changes is what the beam meets.
        long mirrored = client.mark();
        long mirroredOnServer = server.mark();
        arrange("stellurgytest fill " + plot().dim + " " + wall + " stellurgy:mirrorPlatingGold").requireOk("the mirror wall");
        arrange("stellurgytest fill " + plot().dim + " " + backing + " minecraft:iron_block").requireOk("iron behind the mirror");
        chargeTurret(gunX, y, z);
        try {
            client.awaitMatching(mirrored, "client_beam_drawn",
                    reply -> !Events.recordsWhereAll(reply, "pos", Weapons.at(gunX, y, z), "bent", "true").isEmpty(),
                    "for this gun, bent", "with a mirror in the beam's way the client is still drawing a"
                            + " straight line: the corner never crossed the wire, so a player watching this sees"
                            + " a laser going clean through a plate that is reflecting it. "
                            + readTurret(gunX, y, z), Weapons.SUBJECT_TICKS);
        } catch (AssertionError never) {
            // Which side lost it: what the server's gun did and what its channel announced in the same
            // window, beside the client's silence.
            throw new AssertionError(never.getMessage() + "\n  the server's beam edges since the swap: "
                    + server.since(mirroredOnServer, "turret_beam")
                    + "\n  what the channel announced since the swap: "
                    + server.since(mirroredOnServer, "turret_beam_announced")
                    + "\n  the mirror's block now: " + read("stellurgytest damage stage " + plot().dim + " "
                    + targetX + " " + y + " " + z).raw(), never);
        }
    }

    // ---- the repairs a player makes by hand

    /**
     * A block a player PLACES into a hole a weapon left is a new block, not a destroyed one.
     *
     * <p>Every other damage test changes blocks through probe verbs, which fire no block event; the
     * damage map hears a player's placement through a {@code BlockEvent.PlaceEvent}, and a block put back
     * by hand is a real repair rather than one still recorded as destroyed. A real client places it here,
     * through its own right-click packet.</p>
     *
     * <p>The control is the half that makes it evidence: the same hole filled by a probe — which fires
     * no event — still reads as destroyed. So the map does keep a hole's record through a placement that
     * nobody announced, and what clears the subject's is the player's placement and nothing else. The
     * placement is linked on the map's own hearing of it ({@code damage_invalidation_heard}), and the
     * verdict is then read off the map once.</p>
     */
    @Pins("REPAIR-2")
    @RedWitness(member = "DamageInvalidationHandler#onBlockPlaced",
            at = "forget(event.getWorld(), event.getPos());",
            replacedBy = "",
            fails = "a block a player placed into a hole still reads as DESTROYED",
            on = "2026-10-20")
    @Test
    public void aBlockAPlayerPutsIntoAHoleIsNotRecordedAsDestroyed() throws Exception {
        Events server = serverEvents();
        int dim = plot().dim, x = site().x, y = site().y + 1, z = site().z;
        prepareRepairSite(x, y, z);
        int subjectX = x + 2, controlX = x + 4;
        post(subjectX, y, z);
        post(controlX, y, z);
        destroyPost(subjectX, y, z, 88101);
        destroyPost(controlX, y, z, 88102);

        // The control: a hole filled by something that announces nothing keeps its record. The `place`
        // verb sets the state and nothing else; `fill` is no use here, because it clears the damage map
        // itself as the harness's "this region is fresh".
        Reply controlPlaced = arrange("stellurgytest place " + dim + " " + controlX + " " + y + " " + z
                + " minecraft:stone");
        requireArranged("the control hole would not take a stone: " + controlPlaced,
                controlPlaced.bool("placed"));
        Reply control = damageStage(controlX, y, z);
        requireArranged("the control hole did not take the probe's stone: " + control,
                "minecraft:stone".equals(control.text("block")));
        assertTrue("a hole filled by a probe no longer reads as destroyed, so the map drops a hole's"
                        + " record on ANY placement and the player's below proves nothing: " + control,
                control.bool("wasDestroyed"));

        // The subject: the player puts a stone into the other hole, by hand.
        standBesideThePosts(x, y, z);
        arrange("give " + PLAYER + " minecraft:stone 1");
        bot().selectHotbar(0);
        long placed = server.markInstrumented();
        bot().rightClickBlock(subjectX, y - 1, z, EnumFacing.UP, EnumHand.MAIN_HAND);
        server.awaitRecordWithFields(placed, "damage_invalidation_heard",
                "the player's placement into the hole never reached the damage map",
                Weapons.SUBJECT_TICKS, "cause", "place", "dim", String.valueOf(dim),
                "pos", Weapons.at(subjectX, y, z));

        Reply subject = damageStage(subjectX, y, z);
        requireArranged("the player's stone is not in the hole it was placed into: " + subject,
                "minecraft:stone".equals(subject.text("block")));
        assertTrue("a block a player placed into a hole still reads as DESTROYED: the placement was a"
                + " real repair paid for with the block itself, and the map charges it against the hull"
                + " anyway: " + subject, !subject.bool("wasDestroyed") && subject.integer("stage") == 0);
    }

    /**
     * A damaged block a player BREAKS takes its damage record with it: the position is empty, and
     * nothing is left there to be charged against whatever is built in it next.
     *
     * <p>The control is the same damage on a twin block removed by something that announces nothing — a
     * probe setting the block to air — which keeps its record; so the map does not drop a record merely
     * because the block under it went away, and what clears the subject's is the player's break and
     * nothing else. The break is a real attack-key press, aimed from the client's own eye and confirmed on
     * the client's crosshair before it is pressed, so it travels the path a player's does: the client's
     * click, its dig packet, the server's harvest and its {@code BlockEvent.BreakEvent}. It is linked on
     * the map's own hearing of it ({@code damage_invalidation_heard} with {@code cause} {@code break}), and
     * the verdict is then read off the map once.</p>
     *
     * <p>Creative, which is the shared base's own mode for every scenario, so there is nothing to put
     * back: ONE press is a whole break ({@code PlayerControllerMP.clickBlock} sends the dig and the
     * server's {@code onBlockClicked} harvests at once).</p>
     */
    @Pins("REPAIR-2")
    @RedWitness(member = "DamageInvalidationHandler#onBlockBroken",
            at = "forget(event.getWorld(), event.getPos());",
            replacedBy = "",
            fails = "a damaged block a player broke still carries its damage",
            on = "2026-10-20")
    @Test
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(CROSSHAIR_RECOMPUTE_TICKS);",
            why = "one client tick, the one whose start recomputes the crosshair from the rotation the placement"
                    + " applied (Minecraft.runTick recomputes it before it reads any key).")
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(ATTACK_HELD_TICKS);",
            why = "the attack key held across one client tick, as a mouse button is — long enough for the press to"
                    + " be read (Minecraft.processKeyBinds), shorter than the five ticks a creative break waits"
                    + " before it will take the next block (PlayerControllerMP.blockHitDelay).")
    public void aDamagedBlockAPlayerBreaksLeavesNoDamageBehind() throws Exception {
        int dim = plot().dim, x = site().x, y = site().y + 1, z = site().z;
        // The break and its record happen in the server's world, so the server half of the step is
        // that world's own clock; the client half counts the ticks in which it sends the press.
        Events server = new Events(c -> read(c).raw(), worldAndClient(dim), evictionReports());
        prepareRepairSite(x, y, z);
        int subjectX = x + 2, controlX = x + 6;
        post(subjectX, y, z);
        post(controlX, y, z);
        int subjectStage = damagePost(subjectX, y, z, 88104);
        int controlStage = damagePost(controlX, y, z, 88105);

        // The control: the damaged twin taken away by something that fires no event keeps its record.
        Reply controlRemoved = arrange("stellurgytest place " + dim + " " + controlX + " " + y + " " + z
                + " minecraft:air");
        requireArranged("the control post would not be removed: " + controlRemoved,
                controlRemoved.bool("placed"));
        Reply control = damageStage(controlX, y, z);
        requireArranged("the control post is still standing: " + control,
                "minecraft:air".equals(control.text("block")));
        assertEquals("a damaged block removed by a probe no longer carries its damage, so the map drops"
                + " a record whenever the block under it goes, and the player's break below proves"
                + " nothing: " + control, controlStage, control.integer("stage"));

        // The subject: the player breaks the other one by hand. Stand three blocks north of the post,
        // level with it, and face it: the rotation travels in the placement itself, so the look the
        // client applies is the one the teleport carried and no later packet can overwrite it.
        bot().selectHotbar(0);
        double standX = subjectX + 0.5D, standY = y, standZ = z - 2.5D;
        double dy = (y + 0.5D) - (standY + EYE_HEIGHT), dz = (z + 0.5D) - standZ;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, dz));
        standOnFloorTheClientHolds(standX, standY, standZ, 0.0F, pitch,
                "the player must stand in front of the damaged post");
        bot().waitWorldTicks(CROSSHAIR_RECOMPUTE_TICKS);
        JsonObject pick = bot().reportMouseOver();
        requireArranged("the client's crosshair is not on the damaged post, so a press would break"
                        + " something else: " + pick,
                pick.has("typeOfHit") && "BLOCK".equals(pick.get("typeOfHit").getAsString())
                        && pick.has("blockX") && pick.get("blockX").getAsInt() == subjectX
                        && pick.get("blockY").getAsInt() == y && pick.get("blockZ").getAsInt() == z);

        long broken = server.markInstrumented();
        bot().setKey(KEY_ATTACK, true);
        bot().waitWorldTicks(ATTACK_HELD_TICKS);
        bot().setKey(KEY_ATTACK, false);
        server.awaitRecordWithFields(broken, "damage_invalidation_heard",
                "the player's break of the damaged post never reached the damage map",
                ROUND_TRIP_DEADLINE_TICKS, "cause", "break", "dim", String.valueOf(dim),
                "pos", Weapons.at(subjectX, y, z));

        Reply subject = damageStage(subjectX, y, z);
        requireArranged("the player's press did not take the post away: " + subject,
                "minecraft:air".equals(subject.text("block")));
        assertTrue("a damaged block a player broke still carries its damage (" + subjectStage + " stages"
                        + " before the break): the next block built there would start cracked, and the"
                        + " hull is charged for a crack that was mined out: " + subject,
                subject.integer("stage") == 0 && !subject.bool("wasDestroyed"));
    }

    // ---- friend or foe at the gun

    /**
     * Whether a gun can tell a friend from a target.
     *
     * <p>The credential is CARRIED, not held about somebody: an entity is friendly for exactly as long as
     * it has the installation's code on it, and the only entity that can carry one is a player. A
     * dedicated-server test has no players, so the whole mechanic is unreachable there.</p>
     *
     * <p>A gun that never fires passes "does not shoot friendlies" trivially. So the refusal is read off
     * the gun's own fire decision — taken on target, charged, and answered "friendly" — and the same gun,
     * pointed at the same player, is then seen to fire once the code stops matching.</p>
     *
     * <p>He stands still on a floor his client holds before the gun is built twenty blocks east of him:
     * a gun tracking a FALLING target pins its elevation arc and stops firing, which is indistinguishable
     * from the refusal this is about.</p>
     */
    @Pins("INV-GUN-10")
    @RedWitness(verdict = "the gun is never permitted to fire on him",
            member = "TileTurret#canFireNow",
            at = "return !targetIsFriendly()",
            replacedBy = "return true",
            fails = "the gun was PERMITTED to fire on a player carrying its own access code",
            on = "2026-10-20")
    @Test
    public void aGunHoldsFireOnAPlayerCarryingItsCodeAndFiresOnOneWhoIsNot() throws Exception {
        Events server = serverEvents();
        int dim = plot().dim, px = site().x, py = site().y + 1, pz = site().z;
        int gx = px + GUN_OFFSET;
        standInTheCorridor(px, py, pz, gx);
        holdChunkUntilEnd(dim, gx >> 4, pz >> 4);
        long built = server.markInstrumented();
        buildBarrelGun(gx, py, pz);
        Weapons.awaitAssembled(server, built, gx, py, pz, BARREL_GUN_PARTS, "the gun never assembled");
        chargeTurret(gx, py, pz);
        arrange("stellurgytest turret code " + dim + " " + gx + " " + py + " " + pz + " ALPHA").requireOk("set the code");

        // The player carries the installation's own code, and is therefore a friend.
        arrange("stellurgytest arrange coded-item " + PLAYER + " ALPHA");
        long friend = server.mark();
        arrange("stellurgytest turret target-player " + dim + " " + gx + " " + py + " " + pz + " " + PLAYER)
                .requireOk("point the gun at the player");

        // The fire decision is asked only once the mount is on its target: the record of it taken with
        // the player carrying the code is where the gun answers.
        String held = server.awaitRecordWithFields(friend, "turret_fire_decided",
                "the gun never took a fire decision on the player — it never got onto him, so its"
                        + " silence would be about geometry rather than the credential",
                Weapons.ARRANGEMENT_TICKS, "pos", Weapons.at(gx, py, pz), "caller", "auto",
                "friendly", "true");
        // Every decision taken on him while he carried the code, not the first one alone: the answer is a
        // conjunction (lock, cooldown, heat, energy too), so the first decision can be a refusal for another
        // term, and only the whole window says the credential held. Measured 2026-10-20: with the friend
        // term removed, the first friendly decision still read permitted:false and the gun then fired.
        String decidedOnHim = server.since(friend, "turret_fire_decided");
        Events.assertInstrumentRan(decidedOnHim, "turret_fire_events",
                "no decision on him was a permission");
        List<String> permittedOnHim = Events.recordsWhereAll(decidedOnHim,
                "pos", Weapons.at(gx, py, pz), "friendly", "true", "permitted", "true");
        assertTrue("the gun was PERMITTED to fire on a player carrying its own access code: " + permittedOnHim
                + " | its first decision on him: " + held, permittedOnHim.isEmpty());
        assertTrue("the gun shot a player carrying its own access code: " + readTurret(gx, py, pz),
                Weapons.firedSince(server, friend, gx, py, pz).isEmpty());

        // Same gun, same player, same target — only the credential changes.
        long foe = server.mark();
        arrange("clear " + PLAYER);
        arrange("stellurgytest arrange coded-item " + PLAYER + " BRAVO");
        chargeTurret(gx, py, pz);
        Weapons.awaitFired(server, foe, gx, py, pz,
                "the gun would not fire on a player carrying somebody else's code either — the hold"
                        + " was not about the credential: " + readTurret(gx, py, pz));
    }

    // ---- friend or foe at the sensor

    /**
     * Where a friend is spared: <b>before there is a target, not at the trigger.</b>
     *
     * <p>A gun already declines to fire on somebody carrying the installation's code. This is the
     * stronger statement one level up — an ally never becomes a CONTACT, so his name is never written
     * anywhere a gun could read it, and no race, stale order or second console can talk the battery into
     * shooting him. The credential is carried, and only a player can carry one.</p>
     *
     * <p>Equal windows, counted in SWEEPS: the sensor decides who is a contact once per sweep and records
     * each sweep's list ({@code sensor_swept}, with the contacts' names). The friend is watched for exactly
     * {@link #SWEEPS} sweeps taken while he carried the code, and the control — the same player, the same
     * place, only the code changed — must appear within the same number. A control allowed longer than the
     * subject proves acquisition EVENTUALLY, not within the window the friend was watched for.</p>
     *
     * <p>"The battery fired at a player carrying its own code" is DOWNSTREAM of the friend-leg sweep
     * verdict: the gun's only source of a target here is the acquisition, so a round at the friend needs
     * the friend in a sweep, which that verdict reds first. Mob spawning is off for the scenario, so no
     * creature becomes a contact the battery could fire on during the friend's window, and it is put back
     * when the scenario ends.</p>
     */
    @Pins("INV-FCS-07")
    @RedWitness(verdict = "the friend is never a contact",
            member = "TacticalScan#trackOf",
            at = "CodeUtils.entityHasMatchingCode(candidate, friendlyCode)",
            replacedBy = "false",
            fails = "a player carrying the installation's code entered the target list",
            on = "2026-10-20")
    @RedWitness(verdict = "the foe is fired on as an acquisition",
            member = "TileFireControlSensor#publishRecordedTo",
            at = "picture.publishRecorded(pos.toString(), projected, recordedSweep.tick, recordedSweep.expiry, currentTick);",
            replacedBy = "if (!contacts.isEmpty()) networkState().setTargetEntity(contacts.get(0).getEntity());",
            fails = "it fired, but not on an acquisition",
            on = "2026-10-20")
    @Test
    public void aPlayerCarryingTheCodeNeverBecomesAContactAndOneWhoIsNotDoes() throws Exception {
        Events server = serverEvents();
        int dim = plot().dim, px = site().x, py = site().y + 1, pz = site().z;
        int bx = px + GUN_OFFSET;
        int sx = bx + 1;

        arrange("gamerule doMobSpawning false").raw();
        undoAtEnd("mob spawning back on", () -> arrange("gamerule doMobSpawning true").raw());
        standInTheCorridor(px, py, pz, bx);
        holdChunkUntilEnd(dim, bx >> 4, pz >> 4);
        long built = server.markInstrumented();
        buildBarrelGun(bx, py, pz);
        place("stellurgy:fireControlSensor", sx, py, pz);
        Weapons.awaitAssembled(server, built, bx, py, pz, BARREL_GUN_PARTS,
                "the gun never assembled, so nothing below would mean anything");
        chargeTurret(bx, py, pz);
        arrange("stellurgytest sensor charge " + dim + " " + sx + " " + py + " " + pz).requireOk("charge the sensor");
        arrange("stellurgytest turret code " + dim + " " + bx + " " + py + " " + pz + " ALPHA").requireOk("code the gun");
        arrange("stellurgytest sensor code " + dim + " " + sx + " " + py + " " + pz + " ALPHA").requireOk("code the sensor");

        // The player carries the installation's own code, and is therefore not a target at all.
        arrange("stellurgytest arrange coded-item " + PLAYER + " ALPHA");
        long friend = server.mark();
        List<String> friendSweeps = sweeps(server, friend, sx, py, pz);
        for (String sweep : friendSweeps) {
            assertTrue("a player carrying the installation's code entered the target list: " + sweep,
                    !sweptNames(sweep).contains(PLAYER));
        }

        // Same player, same place, same battery. Only the code changes.
        arrange("clear " + PLAYER).raw();
        arrange("stellurgytest arrange coded-item " + PLAYER + " BRAVO");
        // Marked AFTER the new code is in his hand, exactly as the friend leg was: every sweep of this
        // window is one taken while he carried somebody else's code.
        long foe = server.mark();
        List<String> foeSweeps = sweeps(server, foe, sx, py, pz);
        boolean acquired = false;
        for (String sweep : foeSweeps) {
            acquired |= sweptNames(sweep).contains(PLAYER);
        }
        assertTrue("the sensor did not acquire the player carrying somebody else's code within the "
                + SWEEPS + " sweeps the friend was watched for — then the exclusion above was not"
                + " about the credential: " + foeSweeps, acquired);

        String fired = Weapons.awaitFired(server, foe, bx, py, pz,
                "the battery never fired on a contact its own sensor had acquired");
        assertEquals("it fired, but not on an acquisition: " + fired, "true",
                Events.text(fired, "acquired"));

        // Only now can the friend leg's silence be read: a gun with nobody to shoot never asks the fire
        // question, so its fire recorder is first proved live by the round just fired.
        List<String> atFriend = Weapons.firedSince(server, friend, bx, py, pz);
        atFriend.removeIf(round -> Events.number(round, "seq") >= foe);
        assertTrue("the battery fired at a player carrying its own code: " + atFriend,
                atFriend.isEmpty());
    }

    // ---- the linker names a battery's target

    /**
     * A player names his battery's target with a linker: he binds it to the battery's console, looks at a
     * block twenty blocks off and right-clicks, and the gun on the console's network turns onto it and
     * fires; then he looks at a creature and right-clicks, and it turns onto that instead; then back.
     *
     * <p>Every click is a press of the right mouse button through the input pipeline, never a verb naming
     * its target: the bind is a sneaking right-click with his crosshair on the console (a plain one opens
     * the console's screen), the aim is his look, and the designation is a right-click with nothing in
     * reach under the crosshair, which vanilla turns into a use of the held item. Each pick is read before
     * the press. Probes ARRANGE only what no interface lets a player do — the blocks, the gun's charge, the
     * linker in his inventory, a creature that stands still — and otherwise only READ.</p>
     *
     * <p><b>What it does NOT see.</b> Whether the rounds HIT: nothing corrects a named target's aim for the
     * round's fall, so the verdict is that the gun is pointed at what he named and fires on it, not that the
     * round arrives. A gun linked directly rather than through a console. A ship-mounted battery, and a
     * target on a ship.</p>
     */
    @Pins("INV-LVP-22")
    @RedWitness(verdict = "the bind",
            member = "LinkerDesignation#bind",
            at = "ItemLinker.setMasterCoords(linker, tile.getPos());",
            replacedBy = "",
            fails = "the linker must carry the CONSOLE's position once he has clicked it",
            on = "2026-10-20")
    @RedWitness(verdict = "a point order replaces a creature order",
            member = "TileWeaponConsole#onLinkAimed",
            at = "state.clearTarget();",
            replacedBy = "",
            fails = "the gun must turn off the zombie and back onto the block",
            on = "2026-10-20")
    @Test
    public void aPlayerNamesTheBatteryItsTargetByLookingAtItThroughALinker() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int dim = plot().dim;

        // ---- where it stands: open air, this scenario's own plot, proved empty first
        FixtureSite site = site();
        site.requireClear(c -> arrange(c).raw(), LINKER_HALO, 4, "the battery, the player beside it and both targets");
        int x0 = site.x, y0 = site.y, z0 = site.z;
        clearAtEnd(x0 - LINKER_HALO, y0, z0 - LINKER_HALO, x0 + FixtureSite.PAD + LINKER_HALO, y0 + 4,
                z0 + FixtureSite.PAD + LINKER_HALO, "the battery, its floor and both targets");

        int gx = x0 + 2, gy = y0 + 1, gz = z0 + 2;                  // the gun's controller
        int cx = x0 + 1, cy = y0 + 1, cz = z0 + 2;                  // its console, touching it on the west
        int tx = gx + LINKER_TARGET_RANGE, ty = y0 + 1, tz = z0 + 4; // the block he names
        int zx = tx, zy = y0, zz = z0 - 2;                          // the zombie's footing

        arrange("stellurgytest fill " + dim + " " + (x0 - 1) + " " + y0 + " " + z0 + " " + (x0 + 4) + " " + y0
                + " " + (z0 + 6) + " minecraft:stone").requireOk("a floor for him");
        place("minecraft:stone", tx, ty, tz);
        place("minecraft:stone", zx, zy, zz);

        // ---- the battery: console first, then the barrel, then the controller that walks them
        long built = server.mark();
        place("stellurgy:weaponconsole", cx, cy, cz);
        place("stellurgy:gunbarrel", gx, gy + 1, gz);
        place("stellurgy:turret", gx, gy, gz);
        String assembled = server.awaitRecordWithFields(built, "turret_assembled",
                "the gun must count its build before it is anything to aim", Weapons.ARRANGEMENT_TICKS,
                "pos", Weapons.at(gx, gy, gz), "operable", "true");
        long afterAssembly = seqOf(assembled);
        server.awaitMatching(built, "subsystem_network_rebuilt",
                seen -> !laterThan(Events.recordsWhere(seen, "domain", "Weapon"), afterAssembly).isEmpty(),
                "a Weapon rebuild later than the gun's first tick",
                "the gun and its console must be joined into one network", Weapons.ARRANGEMENT_TICKS);
        Reply console = read("stellurgytest weaponconsole read " + dim + " " + cx + " " + cy + " " + cz)
                .requireOk("console read");
        requireArranged("the console must command exactly this one gun: " + console,
                console.bool("network") && console.integer("guns") == 1);
        chargeTurret(gx, gy, gz);
        Reply before = readTurret(gx, gy, gz).requireOk("turret read");
        requireArranged("before he names anything the gun must have NO target, or what follows could not"
                + " be his doing: " + before, !before.bool("hasTarget"));

        // ---- him: on the floor, behind the gun, the linker in his hand
        standOnFloorTheClientHolds(x0 + 0.5D, y0 + 1, z0 + 4.5D, 0.0F, 0.0F,
                "he stands on the floor behind his battery");
        long given = client.mark();
        arrange("give " + PLAYER + " libvulpes:linker");
        client.awaitMatching(given, "client_slot_set",
                seen -> Events.anyRecordFieldContains(seen, "item", "libvulpes:linker"),
                "holding libvulpes:linker", "the linker must reach his inventory", ROUND_TRIP_DEADLINE_TICKS);
        bot().selectHotbar(0);
        JsonObject state = bot().reportState();
        requireArranged("the linker must be in his main hand: " + state,
                state.get("heldItem").getAsString().contains("linker"));

        // ---- the bind: a sneaking right-click on the console, the way he would — he looks at the face
        // turned toward him, and the click goes wherever vanilla's own pick says it goes
        setSneaking(server, true);
        lookAt(server, new double[]{cx + 0.5D, cy + 0.5D, cz + 1.0D});
        JsonObject onConsole = bot().reportMouseOver();
        requireArranged("his crosshair must rest on the console before he clicks: " + onConsole
                        + " | he stands at: " + bot().reportState(),
                "BLOCK".equals(onConsole.get("typeOfHit").getAsString())
                        && onConsole.get("blockX").getAsInt() == cx && onConsole.get("blockY").getAsInt() == cy
                        && onConsole.get("blockZ").getAsInt() == cz);
        long binding = server.mark();
        rightClick();
        String bound = server.awaitRecordWithFields(binding, "weapon_linker_bound",
                "his sneaking right-click on the console must bind the linker to it", ROUND_TRIP_DEADLINE_TICKS,
                "pos", Weapons.at(cx, cy, cz));
        assertEquals("the linker must carry the CONSOLE's position once he has clicked it: " + bound,
                Weapons.at(cx, cy, cz), (long) Events.number(bound, "linkedX") + ","
                        + (long) Events.number(bound, "linkedY") + "," + (long) Events.number(bound, "linkedZ"));
        setSneaking(server, false);

        // ---- leg 1: he looks at the block and right-clicks
        double[] faceCentre = {tx, ty + 0.5D, tz + 0.5D};
        double[] eye = lookAt(server, faceCentre);
        double range = distance(eye, faceCentre);
        requireArranged("the target must stand beyond any click on a block (" + BLOCK_CLICK_REACH
                + "), or this proves nothing a click could not do; it stands " + range, range > BLOCK_CLICK_REACH);

        requireNothingInReach("the block twenty blocks off");
        long namingBlock = server.mark();
        rightClick();
        String designated = server.awaitRecordWithFields(namingBlock, "weapon_designated",
                "his right-click must hand the console what he was looking at", ROUND_TRIP_DEADLINE_TICKS,
                "pos", Weapons.at(cx, cy, cz));
        assertEquals("the console must TAKE the designation: " + designated,
                "true", Events.text(designated, "taken"));
        assertEquals("what he looked at was a BLOCK: " + designated, "BLOCK", Events.text(designated, "hit"));
        double[] hit = {Events.number(designated, "hitX"), Events.number(designated, "hitY"),
                Events.number(designated, "hitZ")};
        // Predicted, not read back: a ray aimed at the centre of the block's near face lands there.
        assertTrue("his line of sight must land on the centre of the target's near face "
                        + Arrays.toString(faceCentre) + ", not " + Arrays.toString(hit),
                distance(hit, faceCentre) < SAME_POINT_BLOCKS);

        awaitGun(server, namingBlock, seqOf(designated), gx, gy, gz, "turret_aim", "onTarget", "true",
                "the gun must turn onto the block he named");
        Reply aimed = readTurret(gx, gy, gz).requireOk("turret read");
        assertTrue("the gun's target must be the point he named " + Arrays.toString(hit) + ": " + aimed,
                aimed.bool("hasTarget") && distance(hit, targetOf(aimed)) < 1.0E-6D);
        awaitGun(server, namingBlock, seqOf(designated), gx, gy, gz, "turret_fired", null, null,
                "the gun must fire on the block he named");

        // ---- leg 2: a creature, standing still, and he names it instead. A zombie and not an animal:
        // the test server runs with spawn-animals off, and vanilla then kills every animal on its first
        // tick. No AI and unkillable, so the point the gun must follow stays put while it is read; its uuid
        // is given, so the designation is checked against THIS one.
        long summoning = server.mark();
        String summoned = arrange("stellurgytest arrange held-target " + dim + " " + (zx + 0.5D) + " " + (zy + 1)
                + " " + (zz + 0.5D) + " " + ZOMBIE_UUID_MOST + " " + ZOMBIE_UUID_LEAST).raw();
        undoAtEnd("the held zombie removed", () -> arrange("kill " + ZOMBIE_UUID).raw());
        Reply zombies = read("stellurgytest entity near " + dim + " " + (zx + 0.5D) + " "
                + (zy + 1) + " " + (zz + 0.5D) + " 2 EntityZombie").requireOk("entity near");
        // the producer always writes `count` on an ok `entity near` reply, so a reply without it is a
        // broken probe and refusing here is the right failure.
        if (zombies.integer("count") != 1) {
            ArrangementFailure.arrangementFailed("exactly one zombie must stand by its footing: " + zombies
                    + " | the summon said: " + summoned
                    + " | removed since the summon: " + server.since(summoning, "entity_removed"));
        }
        // Where it actually stands, read rather than assumed from the summon's arguments.
        Reply zombie = Reply.of(zombies.objectArray("entities")[0]);
        // Shots on the block spent the charge; what the gun has left is not this leg's subject.
        chargeTurret(gx, gy, gz);
        double[] zombieCentre = {zombie.number("x"), zombie.number("y") + ZOMBIE_HEIGHT / 2.0D,
                zombie.number("z")};
        lookAt(server, zombieCentre);

        requireNothingInReach("the zombie");
        long namingZombie = server.mark();
        rightClick();
        String designatedZombie = server.awaitRecordWithFields(namingZombie, "weapon_designated",
                "his right-click on the zombie must hand the console the zombie", ROUND_TRIP_DEADLINE_TICKS,
                "pos", Weapons.at(cx, cy, cz));
        assertEquals("what he looked at was a CREATURE: " + designatedZombie,
                "ENTITY", Events.text(designatedZombie, "hit"));
        assertEquals("and it was this zombie: " + designatedZombie, ZOMBIE_UUID, Events.text(designatedZombie, "entity"));
        assertEquals("the console must take it: " + designatedZombie, "true", Events.text(designatedZombie, "taken"));

        // Later than the designation, not merely later than the mark: the gun was on target and firing
        // at the block when he clicked, and an edge or a round from those last ticks would otherwise read
        // as one on the zombie.
        awaitGun(server, namingZombie, seqOf(designatedZombie), gx, gy, gz, "turret_aim", "onTarget", "true",
                "the gun must turn off the block and onto the zombie");
        Reply onZombie = readTurret(gx, gy, gz).requireOk("turret read");
        assertTrue("the gun must follow the zombie's body centre " + Arrays.toString(zombieCentre)
                + " — a designation that left the block order standing would still point at the"
                + " block: " + onZombie, onZombie.bool("hasTarget") && distance(zombieCentre, targetOf(onZombie)) < SAME_POINT_BLOCKS);
        awaitGun(server, namingZombie, seqOf(designatedZombie), gx, gy, gz, "turret_fired", null, null,
                "the gun must fire on the zombie he named");

        // ---- leg 3: back to the block. A followed creature outranks a point, so this is the leg that
        // fails if naming a point leaves the creature order standing.
        lookAt(server, faceCentre);
        requireNothingInReach("the block again");
        long renamingBlock = server.mark();
        rightClick();
        String designatedAgain = server.awaitRecordWithFields(renamingBlock, "weapon_designated",
                "his right-click on the block must hand the console the block again", ROUND_TRIP_DEADLINE_TICKS,
                "pos", Weapons.at(cx, cy, cz));
        assertEquals("what he looked at was the BLOCK again: " + designatedAgain,
                "BLOCK", Events.text(designatedAgain, "hit"));
        awaitGun(server, renamingBlock, seqOf(designatedAgain), gx, gy, gz, "turret_aim", "onTarget", "true",
                "the gun must turn off the zombie and back onto the block");
        Reply back = readTurret(gx, gy, gz).requireOk("turret read");
        assertTrue("the gun must point at the block again, not keep following the zombie "
                        + Arrays.toString(zombieCentre) + ": " + back,
                back.bool("hasTarget") && distance(faceCentre, targetOf(back)) < SAME_POINT_BLOCKS);
    }

    // ---- a round reaches the player near it, and its end with it

    /**
     * Whether a fired round reaches the person it is fired near.
     *
     * <p>A shot is a server-side record: no entity, no chunk, nothing vanilla replicates on its own. So
     * "you can see the gun firing" is entirely a claim about a packet, checkable on the real client — the
     * client's own tracker records every round it is handed to draw ({@code client_shot_drawn}), on the
     * client thread, from the packets themselves.</p>
     *
     * <p>The far round is the control and is fired FIRST, the near one second, down the one ordered
     * connection this player has: a spawn packet for the far round would therefore have been drawn before
     * the near round's — which the client did draw — so the near round is the far round's instrument check
     * as well as its own claim. The near round flies south, across the player's view and out of the lane;
     * the far one starts four kilometres east and south of him and flies further away.</p>
     */
    @Pins("INV-SHOT-10")
    @RedWitness(member = "ProximityBroadcast#sendNearSegment",
            at = "if (distanceSqToSegment(player.posX, player.posY, player.posZ, from, to) > radiusSq)",
            replacedBy = "if (Boolean.FALSE)",
            fails = "a round fired four kilometres away was replicated to this client anyway",
            on = "2026-10-20")
    @Test
    public void aRoundFiredNearbyIsDrawnByTheClientAndOneFiredFarAwayIsNot() throws Exception {
        Events client = clientEvents();
        double[] at = standOnAFloorOfHisOwn();
        double px = at[0], py = at[1], pz = at[2];

        long mark = client.mark();
        long distant = fireRound((px + FAR_OFFSET) + " " + py + " " + (pz + FAR_OFFSET) + " 4 0 4 2000 200");
        // Fired 40 blocks away, across the player's view. The launch is production's own entry point —
        // the same call a turret makes.
        long near = fireRound((px + SHOT_NEAR) + " " + py + " " + pz + " 0 0 4 2000 200");

        client.awaitRecordWithFields(mark, "client_shot_drawn",
                "a round fired 40 blocks from the player never reached the client: a shot is a server"
                        + " record, so a client that is not told about one cannot draw it and the"
                        + " turret fires invisibly", Weapons.SUBJECT_TICKS, "shot", String.valueOf(near));

        String drawn = client.since(mark, "client_shot_drawn");
        Events.assertInstrumentRan(drawn, "client_shot_events", "the far round was never drawn");
        assertTrue("a round fired four kilometres away was replicated to this client anyway — the"
                        + " visibility filter is not filtering: " + drawn,
                Events.recordsWhere(drawn, "shot", String.valueOf(distant)).isEmpty());
    }

    /**
     * A round that stops in a wall in front of the player is told to the client as ENDED, for the reason
     * it ended — so the drawing stops at the wall and the flash is drawn where it hit. A round whose end
     * never reaches the client is drawn flying on through the wall it stopped in
     * ({@code client_shot_ended}).
     *
     * <p>Not separately inverted: a replication that dropped or rewrote the reason on the way. The reason
     * witness breaks the server's decision, so it shows the verdict reads the reason the client was
     * handed.</p>
     */
    @Pins("INV-SHOT-11")
    @RedWitness(verdict = "the end reaches the client",
            member = "ShotReplication#announceEnd",
            at = "if (world == null || world.isRemote || point == null)",
            replacedBy = "if (Boolean.TRUE)",
            fails = "a round that stopped in a wall beside the player was never told to the client as over",
            on = "2026-10-20")
    @RedWitness(verdict = "the reason is the structure",
            member = "ShotSubstrate#step",
            at = "shot.setPosition(structure.point.add(direction.scale(contact.distance)));"
                    + " shot.setVelocity(new Vec3d(0.0D, 0.0D, 0.0D)); return ShotEndReason.STRUCTURE_IMPACT;",
            replacedBy = "shot.setPosition(structure.point.add(direction.scale(contact.distance)));"
                    + " shot.setVelocity(new Vec3d(0.0D, 0.0D, 0.0D)); return ShotEndReason.EXPIRED;",
            fails = "the client was told the round ended, but not that it hit structure",
            on = "2026-10-20")
    @Test
    public void aRoundThatStopsNearbyIsToldToTheClientAsEnded() throws Exception {
        Events client = clientEvents();
        int dim = plot().dim;
        double[] at = standOnAFloorOfHisOwn();
        int wallX = (int) Math.floor(at[0] + SHOT_NEAR);
        int wallY = (int) Math.floor(at[1]), wallZ = (int) Math.floor(at[2]) + 6;
        clearAtEnd(wallX - 6, wallY - 1, wallZ - 1, wallX + 2, wallY + 1, wallZ + 1, "the round's lane and its wall");
        arrange("stellurgytest fill " + dim + " " + (wallX - 6) + " " + (wallY - 1) + " " + (wallZ - 1) + " "
                + (wallX + 2) + " " + (wallY + 1) + " " + (wallZ + 1) + " minecraft:air").requireOk("clear the lane");
        arrange("stellurgytest fill " + dim + " " + wallX + " " + (wallY - 1) + " " + (wallZ - 1) + " " + (wallX + 2)
                + " " + (wallY + 1) + " " + (wallZ + 1) + " minecraft:stone").requireOk("build the wall");

        // A block and a half of this wall's own price, read off the wall: enough to bore in and run out
        // inside a three-block wall. Not less — a round that cannot buy a single stage LODGES in the face
        // and lives out its lifetime there, ending EXPIRED, which is a different ending.
        Reply wall = read("stellurgytest damage stage " + dim + " " + wallX + " " + wallY + " " + wallZ);
        int budget = (int) Math.round(wall.integer("stageCost") * Math.max(1, wall.integer("maxStage")) * 1.5D);
        requireArranged("the wall has no price, so no budget here means anything: " + wall, budget > 0);

        long mark = client.mark();
        // Four blocks short of the wall, flying at it at a block a tick.
        long id = fireRound((wallX - 4.0D) + " " + (wallY + 0.5D) + " " + (wallZ + 0.5D) + " 1 0 0 " + budget
                + " 200");

        client.awaitRecordWithFields(mark, "client_shot_drawn",
                "the round fired beside the player was never drawn, so its end below would be about"
                        + " nothing", Weapons.SUBJECT_TICKS, "shot", String.valueOf(id));
        String ended = client.awaitRecordWithFields(mark, "client_shot_ended",
                "a round that stopped in a wall beside the player was never told to the client as"
                        + " over: it goes on being drawn in flight through the wall it stopped in",
                Weapons.SUBJECT_TICKS, "shot", String.valueOf(id));
        assertEquals("the client was told the round ended, but not that it hit structure: " + ended,
                "STRUCTURE_IMPACT", Events.text(ended, "reason"));
    }

    // ---- the welder in a player's hand

    /**
     * A charged welder in a player's hand, used on a damaged block with its materials in the inventory,
     * takes exactly one stage off — through the item's own use, reached by a real right-click after the
     * protection hooks have had their say. The link is the block's own stage write
     * ({@code block_stage_set}), which carries the stage it came from and the one it went to.
     *
     * <p>What is NOT pinned here is the welder's price and its refusals — those are the static
     * {@code weld}'s, and {@code RepairWelderTest} holds them. This is the wiring from a hand to it.</p>
     *
     * <p>Survival, because in creative the welder repairs for nothing, which is a different path; the game
     * mode is put back to the shared base's creative when the scenario ends.</p>
     */
    @Pins("REPAIR-1")
    @RedWitness(verdict = "the use reaches the repair",
            member = "ItemRepairWelder#onItemUse",
            at = "if (world.isRemote) {",
            replacedBy = "if (Boolean.TRUE) {",
            fails = "a charged welder in a player's hand, used on a damaged block with its materials in the"
                    + " inventory, repaired nothing",
            on = "2026-10-20")
    @RedWitness(verdict = "it starts from the block's damage",
            member = "ItemRepairWelder#weld",
            at = "setStoredEnergy(tool, storedEnergy(tool) - energyCost);",
            replacedBy = "setStoredEnergy(tool, storedEnergy(tool) - energyCost);"
                    + " DamageState.setStage(world, pos, stage + 1);",
            fails = "the stage write the welder made did not start from the block's damage",
            on = "2026-10-20")
    @RedWitness(verdict = "exactly one stage",
            member = "ItemRepairWelder#weld",
            at = "- energyCost); DamageState.setStage(world, pos, stage - 1);",
            replacedBy = "- energyCost); DamageState.setStage(world, pos, stage - 2);",
            fails = "one use of the welder must take exactly one stage off",
            on = "2026-10-20")
    @Test
    public void aWelderInAPlayersHandTakesOneStageOff() throws Exception {
        Events server = serverEvents();
        int dim = plot().dim, x = site().x, y = site().y + 1, z = site().z;
        prepareRepairSite(x, y, z);
        int blockX = x + 6;
        arrange("stellurgytest fill " + dim + " " + blockX + " " + y + " " + z + " " + blockX + " " + y + " " + z
                + " minecraft:iron_block").requireOk("place the subject");
        Reply priced = damageStage(blockX, y, z);
        int twoStages = priced.integer("stageCost") * 2;
        requireArranged("the subject has no price, so it cannot be damaged by a known amount: " + priced,
                twoStages > 0);
        arrange("stellurgytest damage clear-impacts").requireOk("forget earlier impacts");
        Reply shot = act("stellurgytest damage impact " + dim + " " + (blockX + 0.5D) + " " + (y + 3.5D) + " "
                + (z + 0.5D) + " 0 -1 0 " + twoStages + " KINETIC 88103").requireOk("damage the subject");
        int damaged = damageStage(blockX, y, z).integer("stage");
        requireArranged("the subject must be damaged and standing, or there is nothing to weld: stage "
                + damaged + " after " + shot, damaged >= 1 && damaged < priced.integer("maxStage"));

        arrange("gamemode 0 " + PLAYER).raw();
        undoAtEnd("the shared base's creative mode back", () -> arrange("gamemode 1 " + PLAYER).raw());
        standBesideThePosts(x, y, z);
        arrange("stellurgytest arrange charged-item " + PLAYER + " stellurgy:repairWelder 100000")
                .requireOk("a charged welder in his hand");
        arrange("give " + PLAYER + " minecraft:iron_ingot 64");
        bot().selectHotbar(0);

        long used = server.markInstrumented();
        bot().rightClickBlock(blockX, y, z, EnumFacing.UP, EnumHand.MAIN_HAND);
        String welded = server.awaitRecordWithFields(used, "block_stage_set",
                "a charged welder in a player's hand, used on a damaged block with its materials in the"
                        + " inventory, repaired nothing: the item's own use never reached the repair",
                Weapons.SUBJECT_TICKS, "dim", String.valueOf(dim), "pos", Weapons.at(blockX, y, z));
        assertEquals("the stage write the welder made did not start from the block's damage: " + welded,
                damaged, (int) Events.number(welded, "from"));
        assertEquals("one use of the welder must take exactly one stage off: " + welded,
                damaged - 1, (int) Events.number(welded, "to"));
    }

    // ---- the turret's bearing on the client

    /**
     * Whether a player can see which way a turret is pointing.
     *
     * <p>A block cannot be turned — it sits in a grid cell at one of a handful of fixed orientations — so
     * a turret's bearing exists only as numbers on the server and as a drawing on the client. The question
     * is therefore whether those numbers arrive, and that is answerable only on a real client. What is
     * asserted is the state the renderer draws FROM — the client tile's own mount, as its
     * {@code turret_aim} record on the CLIENT log; what is NOT asserted is that the barrel looks right,
     * which stays a human's judgement.</p>
     *
     * <p>The command travels, not the pose: the client runs the same traverse the server does, from the
     * command it was sent. So this waits for the client's own mount to report itself ON its command — the
     * arrival, not a sample of the travel — and then compares the command the client holds with the one
     * the server gave. A static target is commanded once and sent once, so the two are the same number
     * exactly.</p>
     */
    @Pins("INV-GUN-09")
    @RedWitness(verdict = "the client turns",
            member = "TileTurret#getUpdateTag",
            at = "nbt.setTag(\"mount\", mount);",
            replacedBy = "",
            fails = "the client's turret never turned onto its command",
            on = "2026-10-20")
    @RedWitness(verdict = "on target means pointing at the command",
            member = "TurretMechanism#isOnTarget",
            at = "return dYaw <= AIM_TOLERANCE_DEGREES && dPitch <= AIM_TOLERANCE_DEGREES;",
            replacedBy = "return true;",
            fails = "the client reports itself on target yet points elsewhere than its command",
            on = "2026-10-20")
    @Test
    public void theBearingTheServerCommandsArrivesAtTheClient() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int dim = plot().dim, x = site().x, y = site().y + 1, z = site().z;
        arrange("stellurgytest chunk warmup " + dim + " " + ((x - 16) >> 4) + " " + ((z - 16) >> 4) + " "
                + ((x + 16) >> 4) + " " + ((z + 16) >> 4)).requireOk("warm the site's chunks");
        clearAtEnd(x - 3, y - 1, z - 3, x + 5, y + 6, z + 3, "the turret and the floor beside it");
        arrange("stellurgytest fill " + dim + " " + (x - 3) + " " + (y - 1) + " " + (z - 3) + " " + (x + 3) + " "
                + (y + 6) + " " + (z + 3) + " minecraft:air").requireOk("clear the site");
        // Stand next to it, so the client is tracking this chunk and its tile.
        arrange("stellurgytest fill " + dim + " " + (x + 3) + " " + (y - 1) + " " + (z - 1) + " " + (x + 5) + " "
                + (y - 1) + " " + (z + 1) + " minecraft:stone").requireOk("a floor beside the turret");
        standOnFloorTheClientHolds(x + 4.5D, y, z + 0.5D, 0.0F, 0.0F, "he stands beside the turret");

        long placed = client.mark();
        long built = server.markInstrumented();
        place("stellurgy:turret", x, y, z);
        for (int i = 1; i <= 4; i++) {
            place("stellurgy:gunBarrel", x, y + i, z);
        }
        Weapons.awaitAssembled(server, built, x, y, z, 4, "the gun never assembled");
        // The client's own copy of the tile ticks its mount; its first record is where it starts.
        String start = client.awaitRecordWithFields(placed, "turret_aim",
                "the client never ticked a turret tile here, so it has nothing to draw",
                Weapons.ARRANGEMENT_TICKS, "pos", Weapons.at(x, y, z));
        double startYaw = Events.number(start, "yaw");

        // Point it hard to one side: a bearing the mount has to travel to, not one it is already at.
        long aimed = client.mark();
        long ordered = server.mark();
        aimTurret(x, y, z, x + 40.5D, y + 0.5D, z + 0.5D);

        String serverArrived = Weapons.awaitOnTarget(server, ordered, x, y, z,
                "the server's own mount never reached the bearing it was given, so there is nothing"
                        + " for the client to have been told");
        double commanded = Events.number(serverArrived, "commandedYaw");
        // "Has to travel" is production's own line: within the aim tolerance the mount already reports
        // itself on target without moving.
        requireArranged("the command is not a bearing the mount has to travel to (start " + startYaw
                        + ", commanded " + commanded + ", tolerance " + TurretMechanism.AIM_TOLERANCE_DEGREES
                        + "), so arriving at it would prove nothing",
                Math.abs(wrapDegrees(commanded - startYaw)) > TurretMechanism.AIM_TOLERANCE_DEGREES);

        String clientArrived = Weapons.awaitOnTarget(client, aimed, x, y, z,
                "the client's turret never turned onto its command: the server commanded a bearing "
                        + commanded + " and the client is still where it started (" + startYaw + ")."
                        + " A gun whose barrel does not move is a gun a player cannot read");
        assertEquals("the client turned, but onto a command that is not the one the server gave: "
                        + clientArrived + " | server: " + serverArrived,
                commanded, Events.number(clientArrived, "commandedYaw"), 1.0E-9D);
        assertEquals("the client reports itself on target yet points elsewhere than its command: "
                        + clientArrived, commanded, Events.number(clientArrived, "yaw"),
                TurretMechanism.AIM_TOLERANCE_DEGREES);
    }

    // ---- the weapon screens

    /**
     * The console's Hold Fire button makes the battery hold fire on the server — the gun, on target and
     * charged, answers its own hold question with {@code held:true}.
     *
     * <p>A player has no probe: the screen is the only way he has to hold fire, and what a button press
     * does is decided on the CLIENT — the screen's button hands the press to the client's copy of the tile.
     * So whether a press reaches the server is a question only a real client connected to a separate server
     * can ask. The verdict is a link on the server's own record of the thing the press was meant to change
     * ({@code turret_hold_decided}).</p>
     */
    @Pins("INV-GUN-11")
    @RedWitness(member = "TileWeaponConsole#onInventoryButtonPressed",
            at = "PacketHandler.sendToServer(new PacketMachine(this, NET_TOGGLE_HOLD_FIRE));",
            replacedBy = "",
            fails = "the console's Hold Fire button was pressed and the battery never held fire on the server",
            on = "2026-10-20")
    @Test
    public void theConsolesHoldFireButtonHoldsTheBatteryOnTheServer() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int dim = plot().dim, x = plot().x(GUI_SITE_DX), y = site().y + 1, z = site().z;
        prepareMachineRow(x, y, z);
        int gunX = x + 3, consoleX = x + 4;
        long built = server.markInstrumented();
        buildBarrelGun(gunX, y, z);
        Weapons.awaitAssembled(server, built, gunX, y, z, BARREL_GUN_PARTS, "the gun never assembled");
        place("stellurgy:weaponConsole", consoleX, y, z);
        chargeTurret(gunX, y, z);

        // The console's target is the arrangement, not the subject. The gun firing on it proves the
        // console commands the gun before any button.
        long ordered = server.mark();
        Reply applied = arrange("stellurgytest weaponconsole target " + dim + " " + consoleX + " " + y + " " + z
                + " " + (gunX + 40.5D) + " " + (y + 0.5D) + " " + (z + 0.5D)).requireOk("give the console a target");
        requireArranged("the console refused the target: " + applied, applied.bool("applied"));
        Weapons.awaitFired(server, ordered, gunX, y, z,
                "the gun never fired on the console's target, so a hold below would prove nothing");

        standBesideTheMachines(x, y, z);
        String screen = ClientGuiTestSupport.openGuiByRightClick(bot(), client, consoleX, y, z);
        requireArranged("right-clicking the console opened no screen: " + screen, !screen.isEmpty());

        long pressed = server.mark();
        bot().clickButtonById(CONSOLE_HOLD_FIRE_BUTTON);
        chargeTurret(gunX, y, z);
        server.awaitRecordWithFields(pressed, "turret_hold_decided",
                "the console's Hold Fire button was pressed and the battery never held fire on the"
                        + " server: the press never left the client",
                Weapons.SUBJECT_TICKS, "pos", Weapons.at(gunX, y, z), "held", "true");
        bot().closeScreen();
    }

    /**
     * The console's screen says what the SERVER's network says — its gun count and status — and follows it
     * when it changes: Hold Fire pressed, the screen says the network is holding.
     *
     * <p>The screen's readout is the client log's {@code client_console_readout}, written where the
     * server's readout is handed to the screen's lines. The status is checked against a WINDOW of two
     * server reads, one before the screen opened and one after its readout landed: a network's status may
     * legitimately move in between (a gun finishing its charge), and the screen is right if it shows either
     * of the states the server was in while it was being told.</p>
     */
    @Pins("INV-GUN-12")
    @RedWitness(verdict = "the screen is told the server's battery",
            member = "TileWeaponConsole#getModules",
            at = "modules.add(new ReadoutSync(this));",
            replacedBy = "",
            fails = "the console's screen never showed the server's battery",
            on = "2026-10-20")
    @RedWitness(verdict = "the status is the server's",
            member = "TileWeaponConsole#readoutTag",
            at = "tag.setString(\"status\", networkStatusKey());",
            replacedBy = "tag.setString(\"status\", \"msg.weaponConsole.status.unknown\");",
            fails = "the console's screen shows network status",
            on = "2026-10-20")
    @RedWitness(verdict = "the screen follows a change",
            member = "ReadoutSync#isUpdateRequired",
            at = "return world != null && !world.isRemote && !console.readoutTag().equals(sent);",
            replacedBy = "return world != null && !world.isRemote && !console.readoutTag().equals(sent) && sent == null;",
            fails = "Hold Fire was pressed and the console's screen never said the network is holding",
            on = "2026-10-20")
    @Test
    public void theConsolesScreenShowsTheServersNetwork() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int dim = plot().dim, x = plot().x(GUI_SITE_DX), y = site().y + 1, z = site().z;
        prepareMachineRow(x, y, z);
        int gunX = x + 3, consoleX = x + 4;
        long built = server.markInstrumented();
        buildBarrelGun(gunX, y, z);
        Weapons.awaitAssembled(server, built, gunX, y, z, BARREL_GUN_PARTS, "the gun never assembled");
        place("stellurgy:weaponConsole", consoleX, y, z);
        chargeTurret(gunX, y, z);
        String console = dim + " " + consoleX + " " + y + " " + z;
        Reply before = read("stellurgytest weaponconsole read " + console).requireOk("read the console on the server");
        requireArranged("the console is not commanding the one gun beside it on the server, so its"
                + " screen has nothing to show: " + before, before.bool("network") && before.integer("guns") == 1);

        standBesideTheMachines(x, y, z);
        long opened = client.mark();
        String screen = ClientGuiTestSupport.openGuiByRightClick(bot(), client, consoleX, y, z);
        requireArranged("right-clicking the console opened no screen: " + screen, !screen.isEmpty());
        String shown = client.awaitRecordWithFields(opened, "client_console_readout",
                "the console's screen never showed the server's battery — one gun, not holding",
                Weapons.SUBJECT_TICKS, "pos", Weapons.at(consoleX, y, z), "guns", "1", "holding", "false");
        Reply after = read("stellurgytest weaponconsole read " + console).requireOk("read the console again");
        String screenStatus = Events.text(shown, "status");
        assertTrue("the console's screen shows network status '" + screenStatus + "', which the server's"
                        + " network was in neither before the screen opened ('" + before.text("status")
                        + "') nor after its readout landed ('" + after.text("status") + "')",
                screenStatus.equals(before.text("status")) || screenStatus.equals(after.text("status")));

        long pressed = client.mark();
        bot().clickButtonById(CONSOLE_HOLD_FIRE_BUTTON);
        client.awaitRecordWithFields(pressed, "client_console_readout",
                "Hold Fire was pressed and the console's screen never said the network is holding",
                Weapons.SUBJECT_TICKS, "pos", Weapons.at(consoleX, y, z), "holding", "true");
        bot().closeScreen();
    }

    /**
     * The sensor's mode button switches the SERVER's sensor to illuminating — its next sweeps are taken in
     * {@code ACTIVE} mode. Same question as the console's button: the press is decided on the client, and
     * the mode it flips is read by the sweep on the server. The verdict is a link on the sensor sweeping in
     * the mode it was switched to ({@code sensor_swept}).
     */
    @Pins("INV-FCS-08")
    @RedWitness(member = "TileFireControlSensor#onInventoryButtonPressed",
            at = "PacketHandler.sendToServer(new PacketMachine(this, NET_TOGGLE_MODE));",
            replacedBy = "",
            fails = "the sensor's mode button was pressed and the sensor on the server never swept in ACTIVE mode",
            on = "2026-10-20")
    @Test
    public void theSensorsModeButtonSwitchesTheSensorOnTheServer() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int dim = plot().dim, x = plot().x(GUI_SITE_DX), y = site().y + 1, z = site().z;
        prepareMachineRow(x, y, z);
        int sensorX = x + 7;
        long placed = server.markInstrumented();
        place("stellurgy:fireControlSensor", sensorX, y, z);
        arrange("stellurgytest sensor charge " + dim + " " + sensorX + " " + y + " " + z).requireOk("charge the sensor");
        String passive = server.awaitRecordWithFields(placed, "sensor_swept",
                "the sensor never swept, so its mode was never decided on the server",
                Weapons.ARRANGEMENT_TICKS, "pos", Weapons.at(sensorX, y, z));
        requireArranged("a fresh sensor is not listening, so switching it proves nothing: " + passive,
                "PASSIVE".equals(Events.text(passive, "mode")));

        standBesideTheMachines(x, y, z);
        String screen = ClientGuiTestSupport.openGuiByRightClick(bot(), client, sensorX, y, z);
        requireArranged("right-clicking the sensor opened no screen: " + screen, !screen.isEmpty());

        long pressed = server.mark();
        bot().clickButtonById(SENSOR_MODE_BUTTON);
        server.awaitRecordWithFields(pressed, "sensor_swept",
                "the sensor's mode button was pressed and the sensor on the server never swept in"
                        + " ACTIVE mode: the press never left the client",
                Weapons.SUBJECT_TICKS, "pos", Weapons.at(sensorX, y, z), "mode", "ACTIVE");
        bot().closeScreen();
    }

    // =====================================================================================================
    // What this class's scenarios share: instruments, each named for what it builds or reads.
    // =====================================================================================================

    // ---- undoing what a scenario left in the shared world

    /**
     * One thing a scenario put into the shared world, and how it is taken back out.
     */
    private interface Undo {
        void run() throws Exception;
    }

    /**
     * INV-VC-10 wiring region: valid straight barrel turret with eight barrels, one feed and one
     * cooling jacket on a real client (controller placed last so no partial assembly bakes). Pins
     * the wire revision/hash handoff, the full budget total, the composed draw delegation and
     * member-only cube suppression plus an isolated unconnected member control. Pure run/centring
     * laws are pinned in the unit tier and are not re-swept here.
     */
    @Test
    @Pins("INV-VC-10")
    @RedWitness(verdict = "wire notice hash handoff", member = "PacketCompositionRevision#write",
            note = "wrote hash + 1L instead of hash in PacketCompositionRevision.write so wire hash differed from server published hash",
            fails = "server notice hash vs client wire notice hash", on = "2026-12-26")
    @RedWitness(verdict = "budget total triangle sum", member = "VariableBudget#evaluate",
            note = "skipped detailTriangles sum in VariableBudget.evaluate by adding 0 per instance so budget total omitted detail triangles",
            fails = "full budget total chassis + runs + detail instances", on = "2026-12-26")
    @RedWitness(verdict = "composed turret branch delegation", member = "VariableCompositionWorldPart#drawTurret",
            note = "inverted active composition check in drawTurret so an active host with non-null composition returned false instead of drawing",
            fails = "renderer must draw composed branch", on = "2026-12-26")
    @RedWitness(verdict = "member cube suppression", member = "CompositionRenderSuppression#shouldSuppress",
            note = "made shouldSuppress return false unconditionally instead of querying the client suppression snapshot",
            fails = "member barrel cube must be suppressed while composed", on = "2026-12-26")
    public void aValidStraightTurretComposesAndSuppressesOnlyItsMemberCubes() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int x = site().x, y = site().y, z = site().z, dim = plot().dim;
        clearAtEnd(x - 12, y - 1, z - 12, x + 16, y + 12, z + 16,
                "straight turret variable composition fixture");
        holdChunkUntilEnd(dim, x >> 4, z >> 4);
        arrange("stellurgytest fill " + dim + " " + (x - 12) + " " + (y - 1) + " " + (z - 12) + " "
                + (x + 16) + " " + (y + 12) + " " + (z + 16) + " minecraft:air")
                .requireOk("clear straight turret fixture volume");
        arrange("stellurgytest fill " + dim + " " + (x - 4) + " " + (y - 1) + " " + (z - 8) + " "
                + (x + 4) + " " + (y - 1) + " " + (z + 8) + " minecraft:stone")
                .requireOk("lay stone floor for turret and observer");

        int standDz = (z & 15) >= 8 ? -6 : 6;
        double standX = x + 0.5D, standZ = z + standDz + 0.5D;
        float[] look = vcLookAngles(standX, y, standZ, x + 0.5D, y + 2.5D, z + 0.5D);
        standOnFloorTheClientHolds(standX, y, standZ, look[0], look[1],
                "stand beside the straight turret site with controller in view");
        assertTrue("client must already hold the controller chunk non-empty",
                !bot().blockState(x, y, z).get("chunkEmpty").getAsBoolean());

        for (int i = 1; i <= 8; i++) {
            place("stellurgy:gunbarrel", x, y + i, z);
        }
        place("stellurgy:gunammofeed", x + 1, y + 1, z);
        place("stellurgy:guncooling", x - 1, y + 1, z);

        long cMark = client.mark(), sMark = server.markInstrumented();
        place("stellurgy:turret", x, y, z);

        String assembled = Weapons.awaitAssembled(server, sMark, x, y, z, 10,
                "ten-part turret did not finish its assembly walk");
        String pubRec = server.awaitRecordWithFields(seqOf(assembled) + 1L, "var_vc_server_pub",
                "server never published a notice for the ten-part turret",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z));
        String pubRev = Events.text(pubRec, "revision");
        String pubHash = Events.text(pubRec, "hash");

        String noticeRec = client.awaitRecordWithFields(cMark, "var_vc_notice",
                "client never received a notice at the published revision", Weapons.SUBJECT_TICKS,
                "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z),
                "noticeRev", pubRev);
        Events.assertInstrumentRan(server.since(sMark, "var_vc_server_pub"),
                "var_vc_server_pub_trace", "server notice dispatch was observed");
        Events.assertInstrumentRan(client.since(cMark, "var_vc_notice"),
                "var_vc_notice_trace", "client notice intake was observed");

        assertEquals("server notice hash vs client wire notice hash", pubHash,
                Events.text(noticeRec, "noticeHash"));
        assertEquals("gate lastNotifiedHash vs wire notice hash",
                Events.text(noticeRec, "noticeHash"), Events.text(noticeRec, "gateHash"));

        String bakeRec = client.awaitRecordWithFields(seqOf(noticeRec) + 1L, "var_vc_bake",
                "client never baked for the published notice revision",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z), "revision", pubRev);
        Events.assertInstrumentRan(client.since(cMark, "var_vc_bake"),
                "var_vc_bake_trace", "client bake application was observed");
        assertEquals("bake must apply for the current notice", "true",
                Events.text(bakeRec, "applied"));
        assertEquals("bake failure code must be OK", "OK", Events.text(bakeRec, "reason"));
        assertEquals("applied bake hash must equal notice hash", pubHash,
                Events.text(bakeRec, "hash"));
        assertEquals("composed member count", 10L, (long) Events.number(bakeRec, "members"));
        assertEquals("pitch run triangles for 8 barrels", 380L,
                (long) Events.number(bakeRec, "runTriangles"));
        assertEquals("detail triangles for one feed and one cooling", 292L,
                (long) Events.number(bakeRec, "detailTriangles"));
        assertEquals("full budget total chassis + runs + detail instances", 684L,
                (long) Events.number(bakeRec, "triangles"));

        String drawRec = client.awaitRecordWithFields(seqOf(bakeRec) + 1L, "var_vc_turret_draw",
                "turret renderer never recorded a pass after active bake",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z));
        Events.assertInstrumentRan(client.since(cMark, "var_vc_turret_draw"),
                "var_vc_turret_draw_trace", "turret draw pass recorder executed");
        assertEquals("renderer must draw composed branch", "true",
                Events.text(drawRec, "composed"));
        assertEquals("legacy barrel segments while composed", 0L,
                (long) Events.number(drawRec, "legacySegments"));

        String cubeBarrel = vcCubeGateSince(client, seqOf(bakeRec) + 1L, x, y + 4, z,
                "member barrel suppression decision after active bake");
        Events.assertInstrumentRan(client.since(cMark, "var_vc_cube_gate"),
                "var_vc_cube_gate_trace", "cube suppression gate recorder executed");
        assertEquals("member barrel cube must be suppressed while composed", "true",
                Events.text(cubeBarrel, "suppressed"));
        String cubeFeed = vcCubeGateSince(client, seqOf(bakeRec) + 1L, x + 1, y + 1, z,
                "member feed suppression decision after active bake");
        assertEquals("member feed cube must be suppressed while composed", "true",
                Events.text(cubeFeed, "suppressed"));

        assertEquals("controller replica block unchanged while active", "stellurgy:turret",
                bot().blockState(x, y, z).get("block").getAsString());
        assertEquals("member barrel replica block unchanged while active", "stellurgy:gunbarrel",
                bot().blockState(x, y + 4, z).get("block").getAsString());

        long isoMark = client.mark();
        place("stellurgy:gunbarrel", x + 10, y, z + 10);
        String cubeIso = vcCubeGateSince(client, isoMark, x + 10, y, z + 10,
                "isolated unconnected gunbarrel suppression decision after activation");
        assertEquals("isolated unconnected gunbarrel must keep drawing its cube", "false",
                Events.text(cubeIso, "suppressed"));
    }


    /**
     * INV-VC-11 wiring region: a straight seven-part build on one controller first bakes active,
     * draws composed and suppresses a member barrel (positive half on the same instruments), then
     * adding one barrel forms an L-bend whose corner touches barrels on two axes. That refused
     * revision falls back to unsuppressed real member cubes and the legacy RendererTurret segment
     * loop after legacy barrel length sync. Pure reason codes are pinned in the unit tier.
     */
    @Test
    @Pins("INV-VC-11")
    @RedWitness(verdict = "junction refusal on unsupported bend", member = "VariableCompositionGenerator#generate",
            note = "raised barrel junction axis threshold from axes > 1 to axes > 99 so a two-axis L-bend corner was not refused",
            fails = "junction refusal must not apply composition", on = "2026-12-26")
    @RedWitness(verdict = "legacy segment loop fallback count", member = "RendererTurret#render",
            note = "added one extra segment to legacy loop length in RendererTurret.render so fallback drew getBarrelLength() + 1 segments",
            fails = "legacy segment count matches max(1, min(5, parts/2))", on = "2026-12-26")
    @RedWitness(verdict = "member cube non-suppression on refused composition",
            member = "CompositionRenderSuppression#shouldSuppress",
            note = "made shouldSuppress return true unconditionally so member cubes were hidden even when composition failed",
            fails = "member barrel cube must be drawn when composition failed", on = "2026-12-26")
    public void anLShapedBarrelBendFallsBackToRealCubesAndLegacyLoop() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int x = site().x, y = site().y, z = site().z, dim = plot().dim;
        clearAtEnd(x - 12, y - 1, z - 12, x + 16, y + 12, z + 16,
                "L-bend turret variable composition fixture");
        holdChunkUntilEnd(dim, x >> 4, z >> 4);
        arrange("stellurgytest fill " + dim + " " + (x - 12) + " " + (y - 1) + " " + (z - 12) + " "
                + (x + 16) + " " + (y + 12) + " " + (z + 16) + " minecraft:air")
                .requireOk("clear L-bend fixture volume");
        arrange("stellurgytest fill " + dim + " " + (x - 4) + " " + (y - 1) + " " + (z - 8) + " "
                + (x + 4) + " " + (y - 1) + " " + (z + 8) + " minecraft:stone")
                .requireOk("lay stone floor for L-bend fixture");

        int standDz = (z & 15) >= 8 ? -6 : 6;
        double standX = x + 0.5D, standZ = z + standDz + 0.5D;
        float[] look = vcLookAngles(standX, y, standZ, x + 0.5D, y + 2.5D, z + 0.5D);
        standOnFloorTheClientHolds(standX, y, standZ, look[0], look[1],
                "stand beside L-bend turret so its TESR renders");
        assertTrue("client must hold L-bend controller chunk non-empty",
                !bot().blockState(x, y, z).get("chunkEmpty").getAsBoolean());

        for (int i = 1; i <= 5; i++) {
            place("stellurgy:gunbarrel", x, y + i, z);
        }
        place("stellurgy:gunammofeed", x - 1, y + 1, z);
        place("stellurgy:guncooling", x, y, z + 1);

        long cA = client.mark(), sA = server.markInstrumented();
        place("stellurgy:turret", x, y, z);

        String asmA = Weapons.awaitAssembled(server, sA, x, y, z, 7,
                "seven-part straight turret did not assemble as operable");
        String pubA = server.awaitRecordWithFields(seqOf(asmA) + 1L, "var_vc_server_pub",
                "straight turret never published its initial notice", Weapons.SUBJECT_TICKS,
                "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z));
        String pubRevA = Events.text(pubA, "revision");

        String bakePos = client.awaitRecordWithFields(cA, "var_vc_bake",
                "straight control build never baked at its published revision",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z), "revision", pubRevA);
        assertEquals("straight control bake must apply", "true", Events.text(bakePos, "applied"));
        String drawPos = client.awaitRecordWithFields(seqOf(bakePos) + 1L, "var_vc_turret_draw",
                "straight control build never recorded a draw pass", Weapons.SUBJECT_TICKS,
                "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z));
        assertEquals("straight control draw must be composed", "true",
                Events.text(drawPos, "composed"));
        String cubePos = vcCubeGateSince(client, seqOf(bakePos) + 1L, x, y + 3, z,
                "straight control member barrel suppression");
        assertEquals("straight control member barrel suppressed", "true",
                Events.text(cubePos, "suppressed"));

        long cB = client.mark(), sB = server.mark();
        place("stellurgy:gunbarrel", x + 1, y + 2, z);

        String asmB = Weapons.awaitAssembled(server, sB, x, y, z, 8,
                "eight-part L-bend turret did not count its eight parts");
        String pubB = server.awaitRecordWithFields(seqOf(asmB) + 1L, "var_vc_server_pub",
                "L-bend turret never published its new revision notice", Weapons.SUBJECT_TICKS,
                "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z));
        String pubRevB = Events.text(pubB, "revision");

        String bakeRec = client.awaitRecordWithFields(cB, "var_vc_bake",
                "client never recorded a bake decision for the L-bend notice revision",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z), "revision", pubRevB);
        Events.assertInstrumentRan(client.since(cB, "var_vc_bake"),
                "var_vc_bake_trace", "bake recorder ran for junction refusal");
        assertEquals("junction refusal must not apply composition", "false",
                Events.text(bakeRec, "applied"));
        assertEquals("junction refusal reason code", "UNSUPPORTED_BARREL_JUNCTION",
                Events.text(bakeRec, "reason"));
        assertEquals("refused bake has no composition total", -1L,
                (long) Events.number(bakeRec, "triangles"));

        aimTurret(x, y, z, x + 14.5D, y + 1.5D, z + 0.5D);
        Reply readAfter = readTurret(x, y, z).requireOk("read L-bend turret after aiming");
        int parts = readAfter.integer("parts");
        final int expectedLegacy = Math.max(1, Math.min(5, parts / 2));
        assertEquals("assembled part count for legacy length formula", 8L, (long) parts);

        String drawReply = client.awaitMatching(cB, "var_vc_turret_draw",
                reply -> {
                    List<String> m = Events.recordsWhereAll(reply, "x", String.valueOf(x),
                            "y", String.valueOf(y), "z", String.valueOf(z));
                    return !m.isEmpty()
                            && Events.number(m.get(m.size() - 1), "legacySegments") >= 2.0D;
                }, "with legacySegments >= 2 after junction refusal",
                "legacy loop fallback after junction refusal", Weapons.SUBJECT_TICKS);
        List<String> dm = Events.recordsWhereAll(drawReply, "x", String.valueOf(x),
                "y", String.valueOf(y), "z", String.valueOf(z));
        String drawRec = dm.get(dm.size() - 1);
        Events.assertInstrumentRan(client.since(cB, "var_vc_turret_draw"),
                "var_vc_turret_draw_trace", "turret draw recorder ran on fallback");
        assertEquals("turret renderer must fall back from composed branch", "false",
                Events.text(drawRec, "composed"));
        assertEquals("legacy segment count matches max(1, min(5, parts/2))", expectedLegacy,
                (int) Events.number(drawRec, "legacySegments"));

        int stoneX = (x & 15) >= 4 ? (x - 3) : (x + 3);
        int stoneZ = (z & 15) >= 4 ? (z - 3) : (z + 3);
        long stoneMark = client.mark();
        place("minecraft:stone", stoneX, y + 4, stoneZ);

        String cubeRec = vcCubeGateSince(client, stoneMark, x, y + 4, z,
                "member barrel cube gate after junction failure and section rebuild");
        Events.assertInstrumentRan(client.since(cB, "var_vc_cube_gate"),
                "var_vc_cube_gate_trace", "cube gate recorder ran on fallback");
        assertEquals("member barrel cube must be drawn when composition failed", "false",
                Events.text(cubeRec, "suppressed"));
    }

    /**
     * INV-VC-12 wiring region: non-destructive composition and fallback on the real world blocks,
     * client replica blocks and stable gameplay fields across activation, an atomic over-budget
     * refusal and client chunk unload plus re-watch. Pure budget thresholds are pinned in the unit
     * tier; here only one over-budget geometry is staged.
     */
    @Test
    @Pins("INV-VC-12")
    @RedWitness(verdict = "turret over-budget assembly refusal", member = "VariableBudget#evaluate",
            note = "replaced applicableCap comparison with fixed total > 100000 in VariableBudget.evaluate so over-budget turret passed budget",
            fails = "over-budget composition must not apply", on = "2026-12-26")
    @RedWitness(verdict = "active member cube suppression", member = "CompositionRenderSuppression#shouldSuppress",
            note = "made shouldSuppress return false unconditionally during active turret composition",
            fails = "active member barrel suppressed while real block stays placed", on = "2026-12-26")
    @RedWitness(verdict = "active turret draw delegation", member = "VariableCompositionWorldPart#drawTurret",
            note = "inverted active composition check in drawTurret so active host fell back to legacy loop while active",
            fails = "turret composed draw while active", on = "2026-12-26")
    public void turretCompositionLeavesWorldBlocksAndStateUntouchedThroughFallbackAndReload()
            throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int x = site().x, y = site().y, z = site().z, dim = plot().dim;
        clearAtEnd(x - 12, y - 1, z - 12, x + 16, y + 12, z + 16,
                "non-destructive turret composition fixture");
        holdChunkUntilEnd(dim, x >> 4, z >> 4);
        arrange("stellurgytest chunk warmup " + dim + " " + ((x - 16) >> 4) + " " + ((z - 16) >> 4)
                + " " + ((x + 32) >> 4) + " " + ((z + 32) >> 4))
                .requireOk("warm turret fixture chunks");
        arrange("stellurgytest fill " + dim + " " + (x - 12) + " " + (y - 1) + " " + (z - 12) + " "
                + (x + 16) + " " + (y + 12) + " " + (z + 16) + " minecraft:air")
                .requireOk("clear non-destructive fixture air");
        arrange("stellurgytest fill " + dim + " " + (x - 6) + " " + (y - 1) + " " + (z - 8) + " "
                + (x + 6) + " " + (y - 1) + " " + (z + 8) + " minecraft:stone")
                .requireOk("lay stone floor for non-destructive fixture");

        int farX = x + 800, farZ = z, floorY = y - 1;
        clearAtEnd(farX - 4, floorY, farZ - 4, farX + 4, y + 6, farZ + 4, "far landing pad");
        arrange("stellurgytest fill " + dim + " " + (farX - 4) + " " + y + " " + (farZ - 4)
                + " " + (farX + 4) + " " + (y + 6) + " " + (farZ + 4) + " minecraft:air")
                .requireOk("clear air above far landing pad");
        arrange("stellurgytest fill " + dim + " " + (farX - 4) + " " + floorY + " " + (farZ - 4)
                + " " + (farX + 4) + " " + floorY + " " + (farZ + 4) + " minecraft:stone")
                .requireOk("lay far landing pad for chunk unload leg");

        int standDz = (z & 15) >= 8 ? -6 : 6;
        double standX = x + 0.5D, standZ = z + standDz + 0.5D;
        float[] look = vcLookAngles(standX, y, standZ, x + 0.5D, y + 2.5D, z + 0.5D);
        standOnFloorTheClientHolds(standX, y, standZ, look[0], look[1],
                "stand beside turret for non-destructive baseline");
        assertTrue("client must hold turret chunk non-empty",
                !bot().blockState(x, y, z).get("chunkEmpty").getAsBoolean());

        for (int i = 1; i <= 8; i++) {
            place("stellurgy:gunbarrel", x, y + i, z);
        }
        place("stellurgy:gunammofeed", x + 1, y + 1, z);
        long cAct = client.mark(), sAct = server.mark();
        place("stellurgy:turret", x, y, z);

        String actAsm = Weapons.awaitAssembled(server, sAct, x, y, z, 9,
                "nine-part non-destructive turret never assembled");
        String actPub = server.awaitRecordWithFields(seqOf(actAsm) + 1L, "var_vc_server_pub",
                "nine-part non-destructive turret never published its notice",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z));
        String actRev = Events.text(actPub, "revision");
        String actBake = client.awaitRecordWithFields(cAct, "var_vc_bake",
                "initial nine-member turret never baked at its published revision",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z), "revision", actRev);
        assertEquals("initial active bake must apply", "true",
                Events.text(actBake, "applied"));
        assertEquals("initial active member count", 9L, (long) Events.number(actBake, "members"));
        String actCube = vcCubeGateSince(client, seqOf(actBake) + 1L, x, y + 4, z,
                "active member barrel suppression while real block stays placed");
        assertEquals("active member barrel suppressed while real block stays placed", "true",
                Events.text(actCube, "suppressed"));
        String actDraw = client.awaitRecordWithFields(seqOf(actBake) + 1L, "var_vc_turret_draw",
                "turret never drew composed branch while active", Weapons.SUBJECT_TICKS,
                "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z));
        assertEquals("turret composed draw while active", "true",
                Events.text(actDraw, "composed"));

        int nInitial = 10;
        int[] ix = new int[nInitial], iy = new int[nInitial], iz = new int[nInitial];
        String[] expectedIds = new String[nInitial];
        ix[0] = x; iy[0] = y; iz[0] = z; expectedIds[0] = "stellurgy:turret";
        for (int i = 1; i <= 8; i++) {
            ix[i] = x; iy[i] = y + i; iz[i] = z; expectedIds[i] = "stellurgy:gunbarrel";
        }
        ix[9] = x + 1; iy[9] = y + 1; iz[9] = z; expectedIds[9] = "stellurgy:gunammofeed";
        String[][] activeSnap = new String[nInitial][];
        for (int i = 0; i < nInitial; i++) {
            activeSnap[i] = vcBlockSignature(dim, ix[i], iy[i], iz[i]);
            assertEquals("server block id at active baseline index " + i, expectedIds[i],
                    activeSnap[i][0]);
            assertEquals("client block id at active baseline index " + i, expectedIds[i],
                    activeSnap[i][3]);
        }
        Reply baseRead = readTurret(x, y, z).requireOk("baseline turret read");
        assertEquals("baseline turret parts", 9L, (long) baseRead.integer("parts"));
        double baseHeat = baseRead.number("heat"), baseEnergy = baseRead.number("energy");
        double baseYaw = baseRead.number("yaw"), basePitch = baseRead.number("pitch");
        int baseShots = baseRead.integer("shots");

        long expMark = client.mark();
        arrange("stellurgytest fill " + dim + " " + (x + 1) + " " + (y + 1) + " " + (z - 1) + " "
                + (x + 3) + " " + (y + 3) + " " + (z + 1) + " stellurgy:gunammofeed")
                .requireOk("expand turret to 3x3x3 feed detail box over 1600 budget");

        String expBake = client.awaitRecordWithFields(expMark, "var_vc_bake",
                "no bake decision arrived after over-budget feed expansion", Weapons.SUBJECT_TICKS,
                "x", String.valueOf(x), "y", String.valueOf(y), "z", String.valueOf(z));
        assertEquals("over-budget composition must not apply", "false",
                Events.text(expBake, "applied"));
        assertEquals("over-budget refusal reason code", "ASSEMBLY_BUDGET_EXCEEDED",
                Events.text(expBake, "reason"));

        String fbDraw = client.awaitRecordWithFields(seqOf(expBake) + 1L, "var_vc_turret_draw",
                "turret renderer never left composed branch after over-budget refusal",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z));
        assertEquals("turret draw falls back after over-budget refusal", "false",
                Events.text(fbDraw, "composed"));
        String fbCube = vcCubeGateSince(client, seqOf(expBake) + 1L, x, y + 4, z,
                "member barrel suppression after over-budget refusal");
        assertEquals("member barrel cube drawn again after over-budget refusal", "false",
                Events.text(fbCube, "suppressed"));

        String[][] fbSnap = new String[nInitial][];
        for (int i = 0; i < nInitial; i++) {
            fbSnap[i] = vcBlockSignature(dim, ix[i], iy[i], iz[i]);
            for (int k = 0; k < 5; k++) {
                assertEquals("initial block signature unchanged after over-budget at " + i + "/" + k,
                        activeSnap[i][k], fbSnap[i][k]);
            }
        }
        assertEquals("expanded feed still a real server block", "stellurgy:gunammofeed",
                read("stellurgytest block at " + dim + " " + (x + 3) + " " + (y + 3) + " " + (z + 1))
                        .text("block"));
        assertEquals("expanded feed still a real client block", "stellurgy:gunammofeed",
                bot().blockState(x + 3, y + 3, z + 1).get("block").getAsString());
        Reply fbRead = readTurret(x, y, z).requireOk("turret read after over-budget fallback");
        assertEquals("all 35 real parts still counted by gameplay scan", 35L,
                (long) fbRead.integer("parts"));
        assertEquals("shots never advanced by composition", (long) baseShots,
                (long) fbRead.integer("shots"));
        assertEquals("heat unchanged", baseHeat, fbRead.number("heat"), 1.0e-9D);
        assertEquals("energy unchanged", baseEnergy, fbRead.number("energy"), 1.0e-9D);
        assertEquals("yaw unchanged", baseYaw, fbRead.number("yaw"), 1.0e-9D);
        assertEquals("pitch unchanged", basePitch, fbRead.number("pitch"), 1.0e-9D);

        // Restore the nine-member active build before testing chunk unload and re-watch, linked to
        // the exact revision published after the restored nine-part assembly walk.
        long restoreMark = client.mark(), sRestore = server.mark();
        arrange("stellurgytest fill " + dim + " " + (x + 1) + " " + (y + 1) + " " + (z - 1) + " "
                + (x + 3) + " " + (y + 3) + " " + (z + 1) + " minecraft:air")
                .requireOk("clear feed box back to nine-member build");
        place("stellurgy:gunammofeed", x + 1, y + 1, z);
        String restoredAsm = Weapons.awaitAssembled(server, sRestore, x, y, z, 9,
                "restored turret never re-counted nine parts");
        String restorePub = server.awaitRecordWithFields(seqOf(restoredAsm) + 1L, "var_vc_server_pub",
                "restored turret never published a notice after its nine-part walk",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z));
        String restoreRev = Events.text(restorePub, "revision");
        String reActive = client.awaitRecordWithFields(restoreMark, "var_vc_bake",
                "restored nine-member turret never baked at the restored revision",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z), "revision", restoreRev);
        assertEquals("restored turret bake applies", "true", Events.text(reActive, "applied"));
        assertEquals("restored active member count", 9L, (long) Events.number(reActive, "members"));

        long dispMark = client.mark();
        standOnFloorTheClientHolds(farX + 0.5D, y, farZ + 0.5D, 0.0F, 0.0F,
                "stand on far pad outside controller chunk watch range");
        String disp = client.awaitRecordWithFields(dispMark, "var_vc_chunk_dispose",
                "client never disposed composition state for controller chunk after bot left watch range",
                Weapons.SUBJECT_TICKS, "cx", String.valueOf(x >> 4), "cz", String.valueOf(z >> 4));
        Events.assertInstrumentRan(client.since(dispMark, "var_vc_chunk_dispose"),
                "var_vc_chunk_dispose_trace", "chunk disposal recorder ran");
        assertEquals("server member barrel still present during client unload", "stellurgy:gunbarrel",
                read("stellurgytest block at " + dim + " " + x + " " + (y + 4) + " " + z).text("block"));

        long retMark = client.mark();
        standOnFloorTheClientHolds(standX, y, standZ, look[0], look[1],
                "return to re-watch controller chunk and rebuild composition");
        String reBake = client.awaitRecordWithFields(retMark, "var_vc_bake",
                "re-watch never produced a fresh applied bake for the controller",
                Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                "z", String.valueOf(z), "applied", "true");
        assertEquals("re-watched active member count", 9L, (long) Events.number(reBake, "members"));
        assertEquals("server member barrel still present after re-bake", "stellurgy:gunbarrel",
                read("stellurgytest block at " + dim + " " + x + " " + (y + 4) + " " + z).text("block"));
        assertEquals("restored feed still present after re-bake", "stellurgy:gunammofeed",
                read("stellurgytest block at " + dim + " " + (x + 1) + " " + (y + 1) + " " + z)
                        .text("block"));
        Reply endRead = readTurret(x, y, z).requireOk("turret read after re-watch");
        assertEquals("turret parts unchanged after re-watch", 9L, (long) endRead.integer("parts"));
        assertEquals("shots unchanged after re-watch", (long) baseShots,
                (long) endRead.integer("shots"));
        assertEquals("heat unchanged after re-watch", baseHeat, endRead.number("heat"), 1.0e-9D);
        assertEquals("energy unchanged after re-watch", baseEnergy, endRead.number("energy"), 1.0e-9D);
        for (int i = 0; i < nInitial; i++) {
            String[] afterReload = vcBlockSignature(dim, ix[i], iy[i], iz[i]);
            for (int k = 0; k < 5; k++) {
                assertEquals("initial block signature unchanged after reload at " + i + "/" + k,
                        activeSnap[i][k], afterReload[k]);
            }
        }

        arrange("stellurgytest fill " + dim + " " + (farX - 4) + " " + floorY + " " + (farZ - 4)
                + " " + (farX + 4) + " " + floorY + " " + (farZ + 4) + " minecraft:air")
                .requireOk("remove far landing pad after bot returned");
    }

    private String vcCubeGateSince(Events client, long mark, int cx, int cy, int cz, String what)
            throws Exception {
        return client.awaitRecordWithFields(mark, "var_vc_cube_gate", what, Weapons.SUBJECT_TICKS,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz));
    }

    private String[] vcBlockSignature(int dim, int x, int y, int z) throws Exception {
        Reply r = read("stellurgytest block at " + dim + " " + x + " " + y + " " + z);
        JsonObject cb = bot().blockState(x, y, z);
        return new String[]{
                r.text("block"), String.valueOf(r.integer("meta")), r.object("properties"),
                cb.get("block").getAsString(), cb.get("tile").getAsString()
        };
    }

    private float[] vcLookAngles(double standX, double standY, double standZ,
                                 double tx, double ty, double tz) {
        double eyeY = standY + 1.62D;
        double dx = tx - standX, dy = ty - eyeY, dz = tz - standZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) (-Math.toDegrees(
                Math.asin(dy / Math.sqrt(dx * dx + dy * dy + dz * dz))));
        return new float[]{yaw, pitch};
    }

    /**
     * What THIS scenario put into the world that a later scenario must not meet, newest first. Per
     * instance, and JUnit makes one instance per scenario, so it is this scenario's.
     */
    private final Deque<Object[]> owedAtEnd = new ArrayDeque<>();

    /**
     * Declare {@code undo}, named {@code what}, owed when this scenario ends — declared before the thing it undoes can fail.
     */
    /**
     * INV-CLR-60: fragment descriptors in VariableCompositionWorldPart's fragmentsLibrary reach the
     * composition detail outcomes applied in applyBake for the noticed revision, linked only by
     * controller x,y,z and rev == noticeRev.
     */
    @Test
    @Pins("INV-CLR-60")
    @RedWitness(member = "VariableCompositionWorldPart#ensureCatalogue",
            verdict = "fragment descriptors reach variable composition outcomes",
            note = "built VariableDetailCatalogue from an empty descriptor list instead of lib.getParts() so fragment parts never reach the variable composition generator catalogue",
            fails = "fragment model from fragment library reaches variable composition snapshot",
            on = "2026-12-26")
    public void fragmentDescriptorsReachVariableCompositionOutcomes() throws Exception {
        FixtureSite site = plot().site();
        int x = site.x, y = site.y + 1, z = site.z, floorY = y - 1, dim = plot().dim;
        clearAtEnd(x - 8, floorY, z - 8, x + 8, y + 10, z + 8,
                "fragment joint variable turret fixture");
        holdChunkUntilEnd(dim, x >> 4, z >> 4);
        requireArranged("turret fragment floor box must lie inside this scenario's plot",
                plot().containsBox(x - 5, z - 5, x + 6, z + 6));
        arrange("stellurgytest fill " + dim + " " + (x - 5) + " " + floorY + " " + (z - 5)
                + " " + (x + 6) + " " + floorY + " " + (z + 6) + " minecraft:stone")
                .requireOk("lay stone floor under the turret and observer");

        double standX = x + 3.5D, standY = y, standZ = z + 3.5D;
        double dx = (x + 0.5D) - standX;
        double dy = (y + 0.5D) - (standY + 1.62D);
        double dz = (z + 0.5D) - standZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        standOnFloorTheClientHolds(standX, standY, standZ, yaw, pitch,
                "stone floor beside the fragment joint turret with controller in view");
        requireArranged("client must already hold the turret controller chunk non-empty",
                !bot().blockState(x, y, z).get("chunkEmpty").getAsBoolean());

        place("stellurgy:gunbarrel", x, y + 1, z);
        place("stellurgy:gunbarrel", x, y + 2, z);
        place("stellurgy:gunbarrel", x, y + 3, z);
        place("stellurgy:gunbarrel", x, y + 4, z);
        place("stellurgy:gunammofeed", x + 1, y + 1, z);
        place("stellurgy:guncooling", x - 1, y + 1, z);

        Events clientLog = clientEvents();
        long mark = clientLog.mark();
        place("stellurgy:turret", x, y, z);

        String sxS = String.valueOf(x), syS = String.valueOf(y), szS = String.valueOf(z);
        String noticeRec = clientLog.awaitRecordWithFields(mark, "var_vc_notice",
                "client notice for the six-member fragment joint turret", 200,
                "x", sxS, "y", syS, "z", szS);
        String noticeRev = Events.text(noticeRec, "noticeRev");

        clientLog.awaitRecordWithFields(mark, "var_vc_frag_src",
                "fragment source descriptor records for noticed bake revision",
                200, "x", sxS, "y", syS, "z", szS, "rev", noticeRev);
        clientLog.awaitRecordWithFields(mark, "var_vc_frag_comp",
                "composition detail records for noticed bake revision",
                200, "x", sxS, "y", syS, "z", szS, "rev", noticeRev);

        List<String> aFeed = Events.recordsWhereAll(clientLog.since(mark, "var_vc_frag_src"),
                "x", sxS, "y", syS, "z", szS, "rev", noticeRev,
                "partId", "stellurgy:gunammofeed");
        List<String> aCool = Events.recordsWhereAll(clientLog.since(mark, "var_vc_frag_src"),
                "x", sxS, "y", syS, "z", szS, "rev", noticeRev,
                "partId", "stellurgy:guncooling");
        List<String> bFeed = Events.recordsWhereAll(clientLog.since(mark, "var_vc_frag_comp"),
                "x", sxS, "y", syS, "z", szS, "rev", noticeRev,
                "keyId", "stellurgy:gunammofeed");
        List<String> bCool = Events.recordsWhereAll(clientLog.since(mark, "var_vc_frag_comp"),
                "x", sxS, "y", syS, "z", szS, "rev", noticeRev,
                "keyId", "stellurgy:guncooling");

        Events.assertInstrumentRan(clientLog.since(mark, "var_vc_frag_src"),
                "var_vc_frag_src_trace", "variable fragment source trace entered for noticed bake");
        Events.assertInstrumentRan(clientLog.since(mark, "var_vc_frag_comp"),
                "var_vc_frag_comp_trace", "variable fragment composition trace entered for noticed bake");

        String aFeedModel = aFeed.isEmpty() ? "" : Events.text(aFeed.get(aFeed.size() - 1), "model");
        String bFeedModel = bFeed.isEmpty() ? "" : Events.text(bFeed.get(bFeed.size() - 1), "model");
        String aCoolModel = aCool.isEmpty() ? "" : Events.text(aCool.get(aCool.size() - 1), "model");
        String bCoolModel = bCool.isEmpty() ? "" : Events.text(bCool.get(bCool.size() - 1), "model");
        assertEquals("fragment model from fragment library reaches variable composition snapshot",
                aFeedModel, bFeedModel);
        assertEquals("fragment cooling model from fragment library reaches variable composition snapshot",
                aCoolModel, bCoolModel);

        long aFeedTris = aFeed.isEmpty() ? -1L : (long) Events.number(aFeed.get(aFeed.size() - 1), "tris");
        long bFeedTris = bFeed.isEmpty() ? -2L : (long) Events.number(bFeed.get(bFeed.size() - 1), "tris");
        long aCoolTris = aCool.isEmpty() ? -3L : (long) Events.number(aCool.get(aCool.size() - 1), "tris");
        long bCoolTris = bCool.isEmpty() ? -4L : (long) Events.number(bCool.get(bCool.size() - 1), "tris");
        assertEquals("fragment feed expectedTriangles reaches variable composition snapshot",
                aFeedTris, bFeedTris);
        assertEquals("fragment cooling expectedTriangles reaches variable composition snapshot",
                aCoolTris, bCoolTris);

        String aFeedLib = aFeed.isEmpty() ? "" : Events.text(aFeed.get(aFeed.size() - 1), "libId");
        String aCoolLib = aCool.isEmpty() ? "" : Events.text(aCool.get(aCool.size() - 1), "libId");
        String bFeedLib = bFeed.isEmpty() ? "x" : Events.text(bFeed.get(bFeed.size() - 1), "libId");
        String bCoolLib = bCool.isEmpty() ? "y" : Events.text(bCool.get(bCool.size() - 1), "libId");
        assertEquals("feed source and composition share the fragmentsLibrary libId",
                aFeedLib, bFeedLib);
        assertEquals("cooling source and composition share the fragmentsLibrary libId",
                aCoolLib, bCoolLib);
        assertEquals("feed and cooling source records come from one fragmentsLibrary",
                aFeedLib, aCoolLib);
        assertTrue("fragmentsLibrary libId must be non-blank on source records", !aFeedLib.isEmpty());
    }

    private void undoAtEnd(String what, Undo undo) {
        owedAtEnd.push(new Object[]{what, undo});
    }

    /**
     * Runs every undo the scenario declared, newest first, and fails the scenario naming each one that did
     * not run: a scenario that cannot give the world back owes the scenarios after it an explanation, and
     * a silent undo is one nobody can tell from no undo. Runs after the scenario's own verdict, so its
     * failure is reported beside that verdict, never instead of it.
     */
    @After
    public void undoWhatThisScenarioLeftInTheWorld() throws Exception {
        List<String> failed = new ArrayList<>();
        while (!owedAtEnd.isEmpty()) {
            Object[] owed = owedAtEnd.pop();
            try {
                ((Undo) owed[1]).run();
            } catch (Exception | AssertionError e) {
                failed.add(owed[0] + ": " + e);
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError("this scenario could not give the shared world back, and the scenarios"
                    + " after it meet what it left: " + failed);
        }
    }

    /**
     * Declare a box this scenario builds in, filled with air when it ends: what it built cannot act after it.
     */
    private void clearAtEnd(int x1, int y1, int z1, int x2, int y2, int z2, String what) {
        int dim = plot().dim;
        undoAtEnd(what + " filled with air", () -> arrange("stellurgytest fill " + dim + " " + x1 + " " + y1 + " "
                + z1 + " " + x2 + " " + y2 + " " + z2 + " minecraft:air").requireOk(what + " filled with air"));
    }

    /**
     * Hold one chunk loaded for this scenario, and let it go when the scenario ends.
     */
    private void holdChunkUntilEnd(int dim, int cx, int cz) throws Exception {
        arrange("stellurgytest chunk forceload " + dim + " " + cx + " " + cz).requireOk("hold a chunk");
        undoAtEnd("chunk " + cx + "," + cz + " released", () -> arrange("stellurgytest chunk release " + dim + " "
                + cx + " " + cz).requireOk("release chunk " + cx + "," + cz));
    }

    // ---- building

    /**
     * Place one block by probe; a block that does not place is a failed arrangement.
     */
    private void place(String block, int x, int y, int z) throws Exception {
        Reply placed = arrange("stellurgytest place " + plot().dim + " " + x + " " + y + " " + z + " " + block);
        requireArranged("failed to place " + block + ": " + placed, placed.bool("placed"));
    }

    /**
     * How far into its plot a beam gun stands: room behind it, and its twenty-block range plus a wall ahead.
     */
    private static final int BEAM_GUN_DX = 8;
    /**
     * How far east of a beam gun the block it burns into stands.
     */
    private static final int BEAM_TARGET_RANGE = 20;

    /** The widest cone half-width this leg's site is cleared for: the cube of walls the beam burns
     *  into is cleared to this half-width around the target (see the clearAtEnd below), so a gun
     *  whose cone at BEAM_TARGET_RANGE spreads wider stops the leg as an arrangement failure —
     *  the ceiling is the site's clearing budget, not a verdict about the gun. */
    private static final int MAX_CLEARED_CONE_HALF_BLOCKS = 4;

    /** How far the designation ray's landing, the gun's reported aim and the point they name may
     *  sit from that exact point: all three are doubles computed from the same geometry, so this
     *  is identity slack — and it stays twenty times inside the whole-block gap that separates
     *  the point from the nearest wrong one, rather than being tuned. */
    private static final double SAME_POINT_BLOCKS = 0.05D;
    /**
     * A beam gun's parts: three emitters and two cooling jackets; the controller is not a part.
     */
    private static final int BEAM_GUN_PARTS = 5;

    /**
     * The reference beam gun: a controller with three emitters on it and cooling around it, in a cleared
     * volume reaching from eight blocks behind it to forty ahead, every chunk of it held until the scenario
     * ends — and the whole volume filled with air then.
     */
    private void buildBeamGun(int bx, int y, int z) throws Exception {
        int dim = plot().dim;
        arrange("stellurgytest chunk warmup " + dim + " " + ((bx - 16) >> 4) + " " + ((z - 16) >> 4) + " "
                + ((bx + 48) >> 4) + " " + ((z + 16) >> 4)).requireOk("warm the gun's chunks");
        clearAtEnd(bx - 8, y - 2, z - 4, bx + 40, y + 12, z + 4, "the beam gun at " + bx);
        arrange("stellurgytest fill " + dim + " " + (bx - 8) + " " + (y - 2) + " " + (z - 4) + " "
                + (bx + 40) + " " + (y + 12) + " " + (z + 4) + " minecraft:air").requireOk("clear the beam gun's site");
        for (int cx = (bx - 16) >> 4; cx <= (bx + 40) >> 4; cx++) {
            holdChunkUntilEnd(dim, cx, z >> 4);
        }
        place("stellurgy:turret", bx, y, z);
        for (int i = 1; i <= 3; i++) {
            place("stellurgy:gunBeamEmitter", bx, y + i, z);
        }
        place("stellurgy:gunCooling", bx, y, z + 1);
        place("stellurgy:gunCooling", bx, y, z - 1);
    }

    /**
     * He stands four blocks east of the beam gun and three south of its line, on a floor his client
     * holds: beside the beam, close enough to see it, and out of its way — a floor under him on the
     * gun's own line would be the thing it burns into.
     */
    private void standBesideTheBeamGun(int bx, int y, int z) throws Exception {
        arrange("stellurgytest fill " + plot().dim + " " + (bx + 3) + " " + y + " " + (z + 3) + " " + (bx + 5) + " "
                + y + " " + (z + 4) + " minecraft:stone").requireOk("a floor beside the beam");
        standOnFloorTheClientHolds(bx + 4.5D, y + 1, z + 3.5D, 0.0F, 0.0F, "he stands beside the beam gun");
    }

    /**
     * An iron wall twenty blocks east of the beam gun, and the gun ordered onto it.
     */
    private void aimAtAnIronWall(int bx, int y, int z) throws Exception {
        int wallX = bx + BEAM_TARGET_RANGE;
        arrange("stellurgytest fill " + plot().dim + " " + wallX + " " + y + " " + z + " " + (wallX + 5) + " " + y
                + " " + z + " minecraft:iron_block").requireOk("build the wall");
        aimTurret(bx, y, z, wallX + 0.5D, y + 0.5D, z + 0.5D);
    }

    /**
     * A barrel gun's parts: four barrels and two cooling jackets; the controller is not a part.
     */
    private static final int BARREL_GUN_PARTS = 6;

    /**
     * A controller with four barrels on it and a cooling jacket either side.
     */
    private void buildBarrelGun(int gx, int gy, int gz) throws Exception {
        place("stellurgy:turret", gx, gy, gz);
        for (int i = 1; i <= 4; i++) {
            place("stellurgy:gunBarrel", gx, gy + i, gz);
        }
        place("stellurgy:gunCooling", gx, gy, gz + 1);
        place("stellurgy:gunCooling", gx, gy, gz - 1);
    }

    /**
     * How far east of the player a gun that is to shoot at him stands: not in his block, near enough to track.
     */
    private static final int GUN_OFFSET = 20;

    /**
     * He stands still on a floor his client holds, at {@code (px, py, pz)}, with the corridor between him
     * and a gun at {@code gx} cleared: the muzzle sits five and a half blocks along the aim, and the
     * line-of-fire check refuses a shot into terrain. Everything here is filled with air when the
     * scenario ends.
     */
    private void standInTheCorridor(int px, int py, int pz, int gx) throws Exception {
        int dim = plot().dim;
        arrange("stellurgytest chunk warmup " + dim + " " + ((px - 16) >> 4) + " " + ((pz - 16) >> 4) + " "
                + ((gx + 16) >> 4) + " " + ((pz + 16) >> 4)).requireOk("warm the site's chunks");
        clearAtEnd(px - 2, py - 1, pz - 2, gx + 4, py + 8, pz + 2, "the corridor, the battery and his floor");
        arrange("stellurgytest fill " + dim + " " + (px - 2) + " " + py + " " + (pz - 2) + " " + (gx + 4) + " "
                + (py + 8) + " " + (pz + 2) + " minecraft:air").requireOk("clear the corridor");
        arrange("stellurgytest fill " + dim + " " + (px - 1) + " " + (py - 1) + " " + (pz - 1) + " " + (px + 1) + " "
                + (py - 1) + " " + (pz + 1) + " minecraft:stone").requireOk("a floor for him");
        standOnFloorTheClientHolds(px + 0.5D, py, pz + 0.5D, 0.0F, 0.0F, "he stands still in the corridor");
    }

    /**
     * Air round a row of posts, a stone floor to stand on, and the chunks under it held: the posts are
     * shot before the player stands here, and a chunk nobody holds can be unloaded in between — the damage
     * engine then refuses the blow with TARGET_UNLOADED instead of landing it.
     */
    private void prepareRepairSite(int x, int y, int z) throws Exception {
        int dim = plot().dim;
        arrange("stellurgytest chunk warmup " + dim + " " + ((x - 16) >> 4) + " " + ((z - 16) >> 4) + " "
                + ((x + 16) >> 4) + " " + ((z + 16) >> 4)).requireOk("warm the site's chunks");
        for (int cx = (x - 3) >> 4; cx <= (x + 9) >> 4; cx++) {
            for (int cz = (z - 4) >> 4; cz <= (z + 3) >> 4; cz++) {
                holdChunkUntilEnd(dim, cx, cz);
            }
        }
        clearAtEnd(x - 3, y - 1, z - 4, x + 9, y + 5, z + 3, "the posts and their floor");
        arrange("stellurgytest fill " + dim + " " + (x - 3) + " " + y + " " + (z - 4) + " " + (x + 9) + " " + (y + 5)
                + " " + (z + 3) + " minecraft:air").requireOk("clear the site");
        Reply floor = arrange("stellurgytest fill " + dim + " " + (x - 3) + " " + (y - 1) + " " + (z - 4) + " "
                + (x + 9) + " " + (y - 1) + " " + (z + 3) + " minecraft:stone").requireOk("lay the floor");
        requireArranged("the floor placed nothing: " + floor, floor.integer("placed") > 0);
    }

    /**
     * One stone block on the floor, the thing a weapon will empty.
     */
    private void post(int x, int y, int z) throws Exception {
        arrange("stellurgytest fill " + plot().dim + " " + x + " " + y + " " + z + " " + x + " " + y + " " + z
                + " minecraft:stone").requireOk("place a post");
    }

    /**
     * Destroy the post at {@code x} with exactly one block's worth, straight down from above.
     */
    private void destroyPost(int x, int y, int z, long impactId) throws Exception {
        Reply priced = damageStage(x, y, z);
        int oneBlock = priced.integer("stageCost") * Math.max(1, priced.integer("maxStage"));
        arrange("stellurgytest damage clear-impacts").requireOk("forget earlier impacts");
        Reply shot = act("stellurgytest damage impact " + plot().dim + " " + (x + 0.5D) + " " + (y + 3.5D) + " "
                + (z + 0.5D) + " 0 -1 0 " + oneBlock + " KINETIC " + impactId).requireOk("destroy the post");
        Reply hole = damageStage(x, y, z);
        requireArranged("the post at " + x + " was not destroyed into a recorded hole, so there is no hole"
                        + " to fill: " + hole + " after " + shot,
                hole.bool("wasDestroyed") && "minecraft:air".equals(hole.text("block")));
    }

    /**
     * Damage the post at {@code x} by two stages' worth — the {@code damage stage} verb reports what one
     * stage of it costs the engine — from above, and answer its stage, which is read back and must leave
     * it damaged and standing.
     */
    private int damagePost(int x, int y, int z, long impactId) throws Exception {
        Reply priced = damageStage(x, y, z);
        int twoStages = priced.integer("stageCost") * 2;
        requireArranged("the post has no price, so it cannot be damaged by a known amount: " + priced,
                twoStages > 0);
        arrange("stellurgytest damage clear-impacts").requireOk("forget earlier impacts");
        Reply shot = act("stellurgytest damage impact " + plot().dim + " " + (x + 0.5D) + " " + (y + 3.5D) + " "
                + (z + 0.5D) + " 0 -1 0 " + twoStages + " KINETIC " + impactId).requireOk("damage the post");
        Reply damaged = damageStage(x, y, z);
        requireArranged("the post at " + x + " must be damaged and standing: " + damaged + " after " + shot,
                damaged.integer("stage") >= 1 && damaged.integer("stage") < damaged.integer("maxStage")
                        && "minecraft:stone".equals(damaged.text("block")));
        return damaged.integer("stage");
    }

    /**
     * Where he stands for a repair: on the floor, two blocks in front of the posts, within reach.
     */
    private void standBesideThePosts(int x, int y, int z) throws Exception {
        standOnFloorTheClientHolds(x + 4.5D, y, z - 2.5D, 0.0F, 30.0F, "he stands in front of the posts");
    }

    /**
     * Where the weapon screens' machines stand in their plot: room for the console's target forty blocks east.
     */
    private static final int GUI_SITE_DX = 3;

    /**
     * Air round a row of machines and the lane east of it, a stone floor to stand on, the chunks held.
     */
    private void prepareMachineRow(int x, int y, int z) throws Exception {
        int dim = plot().dim;
        arrange("stellurgytest chunk warmup " + dim + " " + ((x - 16) >> 4) + " " + ((z - 16) >> 4) + " "
                + ((x + 64) >> 4) + " " + ((z + 16) >> 4)).requireOk("warm the site's chunks");
        clearAtEnd(x - 3, y - 1, z - 4, x + 60, y + 8, z + 3, "the machines, their lane and their floor");
        arrange("stellurgytest fill " + dim + " " + (x - 3) + " " + y + " " + (z - 4) + " " + (x + 60) + " "
                + (y + 8) + " " + (z + 3) + " minecraft:air").requireOk("clear the site");
        arrange("stellurgytest fill " + dim + " " + (x - 3) + " " + (y - 1) + " " + (z - 4) + " " + (x + 12) + " "
                + (y - 1) + " " + (z + 3) + " minecraft:stone").requireOk("lay the floor");
        for (int cx = (x - 16) >> 4; cx <= (x + 64) >> 4; cx++) {
            holdChunkUntilEnd(dim, cx, z >> 4);
        }
    }

    /**
     * On the floor, a couple of blocks in front of the row, within reach of every block in it.
     */
    private void standBesideTheMachines(int x, int y, int z) throws Exception {
        standOnFloorTheClientHolds(x + 4.5D, y, z - 2.5D, 0.0F, 30.0F, "he stands in front of the machines");
    }

    /**
     * The console's hold-fire button, as the console's own screen numbers it.
     */
    private static final int CONSOLE_HOLD_FIRE_BUTTON = 0;
    /**
     * The sensor's mode button, as the sensor's own screen numbers it.
     */
    private static final int SENSOR_MODE_BUTTON = 0;

    // ---- the guns and the sensor

    private void aimTurret(int x, int y, int z, double tx, double ty, double tz) throws Exception {
        arrange("stellurgytest turret target " + plot().dim + " " + x + " " + y + " " + z + " "
                + tx + " " + ty + " " + tz).requireOk("aim the gun");
    }

    private void chargeTurret(int x, int y, int z) throws Exception {
        arrange("stellurgytest turret charge " + plot().dim + " " + x + " " + y + " " + z).requireOk("charge the gun");
    }

    private Reply readTurret(int x, int y, int z) throws Exception {
        return read("stellurgytest turret read " + plot().dim + " " + x + " " + y + " " + z);
    }

    /**
     * How many sweeps each leg of the sensor's friend-or-foe is watched for. More than one, so a single
     * sweep that happened to miss the player for an unrelated reason cannot pass the friend leg alone; the
     * control leg is held to the same count, which is what makes the two windows equal.
     */
    private static final int SWEEPS = 3;

    /**
     * The first {@link #SWEEPS} sweeps of the sensor at {@code (x,y,z)} recorded since {@code mark}.
     */
    private List<String> sweeps(Events server, long mark, int x, int y, int z) throws Exception {
        String swept = server.awaitMatching(mark, "sensor_swept",
                reply -> Events.recordsWhere(reply, "pos", Weapons.at(x, y, z)).size() >= SWEEPS,
                "at the sensor, " + SWEEPS + " times", "the sensor did not sweep " + SWEEPS
                        + " times, so the list it keeps was never re-decided in this window",
                Weapons.SUBJECT_TICKS);
        return Events.recordsWhere(swept, "pos", Weapons.at(x, y, z)).subList(0, SWEEPS);
    }

    /**
     * The names a sweep put in its contact list.
     */
    private static List<String> sweptNames(String sweep) {
        return Arrays.asList(String.valueOf(Events.text(sweep, "names")).split(","));
    }

    // ---- shots

    /**
     * How far east of the player the near round, and the wall a round stops in, stand: inside his view.
     */
    private static final double SHOT_NEAR = 40.0D;

    /**
     * He stands on three-by-three of stone at this scenario's site, his client holding it; answers where.
     */
    private double[] standOnAFloorOfHisOwn() throws Exception {
        int dim = plot().dim, x = site().x, y = site().y, z = site().z;
        clearAtEnd(x - 1, y, z - 1, x + 1, y, z + 1, "his floor");
        arrange("stellurgytest fill " + dim + " " + (x - 1) + " " + y + " " + (z - 1) + " " + (x + 1) + " " + y
                + " " + (z + 1) + " minecraft:stone").requireOk("a floor for him");
        double[] at = {x + 0.5D, y + 1, z + 0.5D};
        standOnFloorTheClientHolds(at[0], at[1], at[2], 0.0F, 0.0F, "he stands on his own floor");
        return at;
    }

    /**
     * One round through production's own entry point; the id, or a failed arrangement.
     */
    private long fireRound(String spec) throws Exception {
        Reply fired = act("stellurgytest shot fire " + plot().dim + " " + spec).requireOk("fire a round");
        long id = fired.longInteger("id");
        requireArranged("the launch was refused, so nothing else here means anything: " + fired, id >= 0);
        return id;
    }

    // ---- damage

    private Reply damageStage(int x, int y, int z) throws Exception {
        return read("stellurgytest damage stage " + plot().dim + " " + x + " " + y + " " + z).requireOk("read a stage");
    }

    /**
     * The attack key's code: mouse buttons enter {@code KeyBinding} as {@code -100 + button}, LMB 0.
     */
    private static final int KEY_ATTACK = -100;

    /**
     * The one client tick whose start recomputes the crosshair from the rotation just applied.
     */
    private static final int CROSSHAIR_RECOMPUTE_TICKS = 1;

    /**
     * How long the attack key is held: one client tick, as a mouse button is.
     */
    private static final int ATTACK_HELD_TICKS = 1;

    /**
     * The deadline for something one client-server round trip away — his pose reaching the server, a
     * click being handled, a slot write reaching him, a dig packet harvested. A round trip is a few ticks;
     * this is a deadline far past one, never an estimate of it.
     */
    private static final int ROUND_TRIP_DEADLINE_TICKS = 200;

    /**
     * A standing player's eye height (EntityPlayer.getDefaultEyeHeight), which both sides add to posY for the line of sight.
     */
    private static final double EYE_HEIGHT = 1.62D;

    // ---- the linker

    /**
     * Vanilla's default sneak binding, left shift.
     */
    private static final int SNEAK_KEY = 42;

    /**
     * Vanilla's default use-item binding, the right mouse button ({@code GameSettings.keyBindUseItem}).
     */
    private static final int USE_ITEM_BUTTON = -99;

    /**
     * How far out of the linker's site the working volume reaches: room for both targets east of the gun.
     */
    private static final int LINKER_HALO = 20;

    /**
     * How far east of the gun the block he names stands.
     */
    private static final int LINKER_TARGET_RANGE = 22;

    /**
     * Vanilla's server-side reach for a click on a block: the reach attribute (5 in survival) plus 3 of
     * latency slack, {@code NetHandlerPlayServer#processTryUseItemOnBlock}. A target past it is one no click
     * on a block could ever name.
     */
    private static final double BLOCK_CLICK_REACH = 5.0D + 3.0D;

    /**
     * How close the server's look must be to the one set. At the 22-block range a hundredth of a degree
     * moves the line of sight by under 0.004 blocks — far inside the 0.05 the hit is checked to, and more
     * than twice the 0.004-degree difference measured between the look set and the look held (2026-10-04:
     * pitch 2.7286277 set, 2.7246094 held, yaw -90.0 exact).
     */
    private static final double LOOK_TOLERANCE_DEGREES = 0.01D;

    /**
     * An adult zombie's height ({@code EntityZombie}'s own size), for its body centre — the point a gun follows on a creature it tracks.
     */
    private static final double ZOMBIE_HEIGHT = 1.95D;

    private static final long ZOMBIE_UUID_MOST = 0x5a11e5ab1e000615L;
    private static final long ZOMBIE_UUID_LEAST = 0x8000000000000615L;
    /**
     * A constant: a String.
     */
    private static final String ZOMBIE_UUID = new java.util.UUID(ZOMBIE_UUID_MOST, ZOMBIE_UUID_LEAST).toString();

    /**
     * Waits for a record of the gun at {@code (x,y,z)} that is LATER than {@code afterSeq} — the
     * designation that is to have caused it — optionally carrying {@code field = value}.
     */
    private static void awaitGun(Events server, long mark, long afterSeq, int x, int y, int z,
                                 String type, String field, String value, String what) throws Exception {
        String[] pairs = field == null ? new String[]{"pos", Weapons.at(x, y, z)}
                : new String[]{"pos", Weapons.at(x, y, z), field, value};
        server.awaitMatching(mark, type,
                seen -> !laterThan(Events.recordsWhereAll(seen, pairs), afterSeq).isEmpty(),
                "carrying " + Arrays.toString(pairs) + " later than seq " + afterSeq, what,
                Weapons.SUBJECT_TICKS);
    }

    /**
     * One press of the right mouse button through the client's input pipeline: the key edge vanilla's
     * keybind poll turns into {@code rightClickMouse()}, which then decides from its own pick whether this
     * is a click on a block, on a creature, or a use of the held item. Released at once, so the held-button
     * repeat never adds a second click.
     */
    private void rightClick() throws Exception {
        bot().setKey(USE_ITEM_BUTTON, true);
        bot().setKey(USE_ITEM_BUTTON, false);
    }

    /**
     * His crosshair rests on nothing within reach, which is what sends vanilla's right-click down the
     * item's own use path rather than onto a block or a creature: the target is named by the linker's long
     * trace, never by the click's pick.
     */
    private void requireNothingInReach(String target) throws Exception {
        JsonObject pick = bot().reportMouseOver();
        requireArranged("looking at " + target + ", nothing within reach may be under his crosshair, or the"
                + " click is not a use of the linker: " + pick, "MISS".equals(pick.get("typeOfHit").getAsString()));
    }

    /**
     * Presses or releases sneak, and waits for the SERVER to hold it: the click that follows is decided on
     * the server's idea of whether he is sneaking, and travels in a different packet.
     */
    private void setSneaking(Events server, boolean sneaking) throws Exception {
        long pressed = server.mark();
        bot().setKey(SNEAK_KEY, sneaking);
        server.awaitMatching(pressed, "player_pose_received",
                seen -> !Events.recordsWhereAll(seen, "who", PLAYER, "sneaking", String.valueOf(sneaking)).isEmpty(),
                "sneaking " + sneaking, "the server must hold his sneak before he clicks", ROUND_TRIP_DEADLINE_TICKS);
    }

    /**
     * Turns his head to look from his eye at {@code point}, and waits for the SERVER to hold that look: the
     * item-use packet carries no rotation, so a click sent before the look arrives is traced along his
     * previous one.
     *
     * <p>And then one client tick more, before anything reads his crosshair. The crosshair is traced
     * along his HEAD's yaw ({@code EntityLivingBase#getLook} reads {@code rotationYawHead} and, in every
     * frame between two ticks, interpolates from {@code prevRotationYawHead}); the turn moves neither. The
     * head takes the new yaw in the tick that also sends the pose the server confirmed
     * ({@code EntityPlayer#updateEntityActionState}), and its previous value only at the START of the
     * tick after it ({@code EntityLivingBase#onEntityUpdate}). Measured 2026-10-20, 2 of 5 runs without
     * it: his state held yaw -146.3 / pitch 31.9 while the crosshair was traced at the pitch and at a yaw
     * of about -90, part way between the two, and landed on the floor beside him.</p>
     *
     * @return his eye, as the look was computed from it
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(HEAD_YAW_CATCH_UP_TICKS);",
            why = "the look is a stimulus that lands in the head across two client ticks: the head yaw in the tick"
                    + " that sent the confirmed pose, its previous value at the start of the next one. One tick"
                    + " after the confirmation the crosshair is traced along the look and nothing else.")
    private double[] lookAt(Events server, double[] point) throws Exception {
        JsonObject state = bot().reportState();
        double[] eye = {state.get("playerX").getAsDouble(), state.get("playerY").getAsDouble() + EYE_HEIGHT,
                state.get("playerZ").getAsDouble()};
        double dx = point[0] - eye[0], dy = point[1] - eye[1], dz = point[2] - eye[2];
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        long turned = server.mark();
        bot().setLook(yaw, pitch);
        server.awaitMatching(turned, "player_pose_received",
                seen -> holdsLook(seen, yaw, pitch),
                "yaw " + yaw + " pitch " + pitch, "the server must hold his look before he clicks",
                ROUND_TRIP_DEADLINE_TICKS);
        bot().waitWorldTicks(HEAD_YAW_CATCH_UP_TICKS);
        return eye;
    }

    /**
     * The one client tick after a confirmed look whose start gives the head's previous yaw the look too.
     */
    private static final int HEAD_YAW_CATCH_UP_TICKS = 1;

    /**
     * Within {@link #LOOK_TOLERANCE_DEGREES}: the look the server holds is not bit-identical to the one set.
     */
    private static boolean holdsLook(String sinceReply, float yaw, float pitch) {
        for (String record : Events.recordsWhere(sinceReply, "who", PLAYER)) {
            if (Math.abs(Events.number(record, "yaw") - yaw) < LOOK_TOLERANCE_DEGREES
                    && Math.abs(Events.number(record, "pitch") - pitch) < LOOK_TOLERANCE_DEGREES) {
                return true;
            }
        }
        return false;
    }

    private static List<String> laterThan(List<String> records, long seq) {
        List<String> later = new ArrayList<>();
        for (String record : records) {
            if (seqOf(record) > seq) {
                later.add(record);
            }
        }
        return later;
    }

    private static long seqOf(String record) {
        return (long) Events.number(record, "seq");
    }

    private static double[] targetOf(Reply turretRead) {
        return new double[]{turretRead.number("targetX"), turretRead.number("targetY"),
                turretRead.number("targetZ")};
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double wrapDegrees(double degrees) {
        double wrapped = degrees % 360.0D;
        return wrapped <= -180.0D ? wrapped + 360.0D : (wrapped > 180.0D ? wrapped - 360.0D : wrapped);
    }
}
