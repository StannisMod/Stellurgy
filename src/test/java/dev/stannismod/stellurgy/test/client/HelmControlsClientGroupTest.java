package dev.stannismod.stellurgy.test.client;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.*;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static org.junit.Assert.assertEquals;

/**
 * What a pilot's keys do at the helm, beyond flying: the commands a seated player gives his ship.
 *
 * <p>NEW-GROUP: the helm's command keys — a seated pilot's key press, sampled by his client's own key
 * handling and decided on the server for the ship his seat belongs to. Its subject needs a real client
 * (the key, the seat's pilot gate, the view pinned to the ship) and a tier-2 ship; the flight groups
 * hold steering, and no group holds what the helm commands other than motion.</p>
 *
 * <p>What a scenario here does NOT see: the seating itself — he is mounted by probe, as no interface
 * reaches a ship block for a bot — and whether a round HITS (nothing corrects a ship order's aim for the
 * round's fall). A hull that is moving: the lead is pinned at the muzzle by {@code TurretOnAShipTest}.
 * The "weapons carry our code" and "no friends" rules, which that server group pins; the crew rule is
 * here because it needs a player.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class HelmControlsClientGroupTest extends AbstractSharedVsClientTest {
    @dev.stannismod.stellurgy.test.contract.Pins("INV-CLR-12")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "KeyBindings#key",
            at = "return GameSettings.getKeyDisplayString(binding.getKeyCode());",
            replacedBy = "return GameSettings.getKeyDisplayString(binding.getKeyCodeDefault());",
            fails = "every flight-control hint must display its current binding", on = "2026-11-25")
    @Test
    public void everyFlightControlHintUsesItsCurrentBinding() throws Exception {
        long boarded = clientEvents().mark();
        controlShip();
        int mount = bot().reportRidingEntity().get("entityId").getAsInt();
        clientEvents().awaitMatching(boarded, "ff_hud", seen -> Events.records(seen).stream().anyMatch(record ->
                        Integer.toString(mount).equals(Events.text(record, "mount"))
                                && Events.text(record, "text").contains("FREE FLIGHT")),
                "this helm's flight HUD", "the live ship must draw its control legend", ROUND_TRIP_TICKS);
        String[] descriptions = {"key.forward", "key.back", "Strafe Left (Free Flight)", "Strafe Right (Free Flight)",
                "Move Up (Free Flight)", "Move Down (Free Flight)", "Rotate Vehicle Left", "Rotate Vehicle Right",
                "Move Vehicle Down", "key.sneak", "Toggle Flight Assist"};
        int[] codes = {org.lwjgl.input.Keyboard.KEY_F1, org.lwjgl.input.Keyboard.KEY_F2, org.lwjgl.input.Keyboard.KEY_F3,
                org.lwjgl.input.Keyboard.KEY_F4, org.lwjgl.input.Keyboard.KEY_F5, org.lwjgl.input.Keyboard.KEY_F6,
                org.lwjgl.input.Keyboard.KEY_F7, org.lwjgl.input.Keyboard.KEY_F8, org.lwjgl.input.Keyboard.KEY_F9,
                org.lwjgl.input.Keyboard.KEY_F10, org.lwjgl.input.Keyboard.KEY_F11};
        java.util.Map<String, Integer> old = new java.util.LinkedHashMap<>();
        try {
            for (int i = 0; i < descriptions.length; i++) {
                old.put(descriptions[i], bot().rebindKey(descriptions[i], codes[i]).get("previousKeyCode").getAsInt());
            }
            bot().screenshot("all-rebound-flight-controls");
            java.util.Set<String> actual = new java.util.HashSet<>();
            for (String line : ClientEvents.lastHudForMount(clientEvents(), boarded, mount).split(" \\| ")) {
                if (line.matches("F[0-9]+.*")) actual.add(line);
            }
            java.util.Set<String> expected = new java.util.HashSet<>(java.util.Arrays.asList(
                    "F1 / F2  Forward / Back", "F3 / F4  Strafe", "F5 / F6  Up / Down", "F7 / F8  Yaw",
                    "F9  Brake to hover", "F10 Brake", "F11 Flight Assist"));
            assertEquals("every flight-control hint must display its current binding", expected, actual);
        } finally {
            for (java.util.Map.Entry<String, Integer> entry : old.entrySet()) bot().rebindKey(entry.getKey(), entry.getValue());
        }
    }

    /** The harness's own client username ({@code RealClientHarness}'s single-client default). */
    private static final String PLAYER = "ForgeTestClient";

    /** LWJGL's key code for T, the designation's default binding. */
    private static final int KEY_T = 20;

    /** LWJGL's key codes for the helm's command keys: flight assist (N), auto-takeoff (K), jump (J). */
    private static final int KEY_N = 49, KEY_K = 37, KEY_J = 36;

    /**
     * One command key held this many client ticks. An edge-triggered {@code KeyBinding} counts a
     * press only when a keyboard poll observes the key down, so a key tapped within a single tick is
     * a key whose press counter was never incremented.
     */
    private static final int HELD_KEY_TICKS = 2;

    /**
     * The gap between two presses of ONE binding. The release must be observed by a poll before the
     * next press, or the second press is not an edge at all — a different quantity from the hold,
     * measured for the poll rather than for the handler.
     */
    private static final int EDGE_GAP_TICKS = 2;

    /** The jump craft's build envelope: the hull, and the room the pilot is put beside it in. */
    private static final int JUMP_HALO = 2, JUMP_HEIGHT = 20;

    /**
     * The destination the armed scenarios type into the console: galactic coordinates the jump gate
     * allows clean, with no advisory to confirm — the destination the drive's own server group aims
     * its ready crafts at.
     */
    private static final String JUMP_DESTINATION = "7 0 0";

    /** Where the seat that is no ship's stands: a fresh open-air lane this class has not built at. */
    private static final int SEAT_SRC_X = 14000;

    /**
     * Deadline for a link that is one network round trip plus a tick of server work. A few ticks when
     * healthy; this is a deadline far past that, never an estimate of it.
     */
    private static final int ROUND_TRIP_TICKS = 200;

    /** Vanilla's standing eye height; a seated player's eye is at the same offset from his position. */
    private static final double EYE_HEIGHT = 1.62D;

    /** The two reads of his view that must agree before it is taken as his heading, this many ticks apart. */
    private static final int VIEW_WINDOW_TICKS = 5;
    /** How far apart, in degrees, those two reads may be: a parked hull does not turn at all. */
    private static final double VIEW_STILL_DEGREES = 1.0E-3D;

    /** Where the three hulls are built; the shooter is parked at PARK, the others placed from his view. */
    private static final int SRC_Z = 12000, SHOOTER_SRC_X = 12000, QUARRY_SRC_X = 12400, DECOY_SRC_X = 12800;
    private static final int PARK_X = 12000, PARK_Y = 170, PARK_Z = 14000;
    /** The quarry stands this far along his heading; the decoy nearer, this many degrees off it. */
    private static final double QUARRY_RANGE = 80.0D, DECOY_RANGE = 50.0D, DECOY_OFF_DEGREES = 45.0D;
    private static final double ON_THE_HULL = 64.0D;

    /** Controller + four barrels + two cooling jackets; the controller is not a part. */
    private static final int PARTS = 6;

    @Override
    protected String subsystem() {
        return "helm-controls";
    }

    /**
     * A pilot presses T and his ship's battery engages the ship nearest his heading — not the nearest
     * one, and not one behind him; under "a ship whose crew carries our code is a friend", that ship is
     * fired on while nobody aboard it carries the code and spared once he stands on it carrying it.
     *
     * <p>His view is his ship's heading: his client pins his rotation to the hull's attitude. So the
     * hulls are placed from the view his client reports — a quarry dead ahead and a NEARER decoy
     * forty-five degrees off — and the first T must name the quarry. Moved behind him, the quarry stops
     * being a candidate, and the second T names the decoy. A designation that chose by distance names
     * the decoy first; one that ignored the heading would name the quarry behind him second.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "the ship ahead is named", member = "ShipDesignation#designate",
            at = "double angle = angleFromSight(eye, look, ship.getValue());",
            replacedBy = "double angle = Math.atan(1e-6 * eye.distanceTo(new Vec3d("
                    + "(ship.getValue().minX + ship.getValue().maxX) / 2, (ship.getValue().minY + ship.getValue().maxY) / 2,"
                    + " (ship.getValue().minZ + ship.getValue().maxZ) / 2)));",
            fails = "with a ship dead ahead and a nearer one forty-five degrees off, another was named", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "crew code spares the hull",
            member = "HullAllegianceRule.CODE_ON_CREW#isFriend",
            at = "&& CodeUtils.entityHasMatchingCode(player, accessCode)",
            replacedBy = "&& !CodeUtils.entityHasMatchingCode(player, accessCode)",
            fails = "with him aboard carrying the code, his battery never decided about that ship again", on = "2026-11-04")
    @Test
    public void aPilotsTNamesTheShipAheadAndTheCrewRuleSparesItOnceHeBoardsIt() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();

        // ---- three hulls: his, and two that will be placed from his view
        WarShip shooter = WarShip.build(server, commands(), FixtureSite.openAir(0, SHOOTER_SRC_X, SRC_Z), null,
                "his own ship");
        disposeOfShipAtEnd(shooter.vsShip);
        shooter.parkAt(PARK_X, PARK_Y, PARK_Z, ON_THE_HULL);
        WarShip quarry = WarShip.build(server, commands(), FixtureSite.openAir(0, QUARRY_SRC_X, SRC_Z), null,
                "the ship he will name");
        disposeOfShipAtEnd(quarry.vsShip);
        WarShip decoy = WarShip.build(server, commands(), FixtureSite.openAir(0, DECOY_SRC_X, SRC_Z), null,
                "the nearer ship off his heading");
        disposeOfShipAtEnd(decoy.vsShip);

        // ---- his battery: a gun beside his seat, a console touching it, on "no ship is a friend"
        int[] seat = shooter.seat();
        int gx = seat[0] + 3, gy = seat[1], gz = seat[2];
        long built = server.markInstrumented();
        buildGun(gx, gy, gz);
        Weapons.awaitAssembled(server, built, gx, gy, gz, PARTS, "his ship's gun never assembled");
        requireOk("charge the gun", arrange("stellurgytest turret charge 0 " + gx + " " + gy + " " + gz).raw());
        int cx = gx + 1;
        long placed = server.mark();
        requireOk("the console", arrange("stellurgytest place 0 " + cx + " " + gy + " " + gz + " stellurgy:weaponConsole").raw());
        server.awaitRecordWithFields(placed, "subsystem_network_rebuilt",
                "the weapons network never rebuilt after the console was placed", Weapons.ARRANGEMENT_TICKS,
                "domain", "Weapon", "dim", "0");
        String console = "0 " + cx + " " + gy + " " + gz;
        Reply network = Reply.of(read("stellurgytest weaponconsole read " + console).raw()).requireOk("read the console");
        ArrangementFailure.requireArranged("the console touching the gun is not commanding it: " + network,
                network.bool("network") && network.integer("guns") == 1);
        requireOk("no ship is a friend", arrange("stellurgytest weaponconsole allegiance " + console + " NONE").raw());

        // ---- him: the code device in his hand (it matters only in the last leg), then his seat
        arrange("clear " + PLAYER).raw();
        long given = client.mark();
        arrange("stellurgytest arrange coded-item " + PLAYER + " ALPHA");
        client.awaitMatching(given, "client_slot_set",
                seen -> Events.anyRecordFieldContains(seen, "item", "affs:code_device"),
                "holding affs:code_device", "the code device must reach his inventory", ROUND_TRIP_TICKS);
        bot().selectHotbar(0);
        PilotSeat helm = PilotSeat.byId(c -> read(c).raw(), 0, shooter.vsShip).requireFound("his ship's pilot seat");
        // Beside his ship first: a seat's mount far from him is an entity his client was never sent,
        // and the server seating him on it is a mount his client cannot follow.
        long walked = client.mark();
        arrange("tp " + PLAYER + " " + helm.shipWorldX + " " + (helm.shipWorldY + 3.0D) + " " + helm.shipWorldZ);
        ClientEvents.awaitPlacedNear(client, walked, helm.shipWorldX, helm.shipWorldZ,
                "he must be put beside his ship before he takes its seat", ROUND_TRIP_TICKS);
        long boarding = client.mark();
        Reply mount = Reply.of(arrange("stellurgytest vs seat-mount-at 0 " + helm.seatX + " " + helm.seatY + " "
                + helm.seatZ).raw()).requireOk("the seat's mount");
        ArrangementFailure.requireArranged("he could not take the mount: " + mount,
                Reply.of(arrange("stellurgytest player mount-entity " + mount.integer("dummyId")).raw()).bool("mounted"));
        ClientEvents.awaitMounted(client, boarding, "his client must seat him at the helm", ROUND_TRIP_TICKS);
        client.awaitField(boarding, "ship_pilot_gate_decided", "open", true,
                "his client must take him for his ship's pilot, or T is not the helm's key", ROUND_TRIP_TICKS);

        // ---- his view, as his client shows it: two reads that agree, since a parked hull is still
        double[] eye = new double[3];
        double[] heading = steadyView(eye);
        double[] ahead = along(eye, heading, QUARRY_RANGE);
        double[] behind = along(eye, heading, -QUARRY_RANGE);
        double[] offAxis = along(eye, turnedAboutUp(heading, DECOY_OFF_DEGREES), DECOY_RANGE);
        quarry.parkAt(round(ahead[0]), round(ahead[1]), round(ahead[2]), ON_THE_HULL);
        decoy.parkAt(round(offAxis[0]), round(offAxis[1]), round(offAxis[2]), ON_THE_HULL);

        // ---- T with the quarry dead ahead and the decoy nearer but off: the quarry
        long namingQuarry = server.markInstrumented();
        pressT();
        String named = server.awaitRecordWithFields(namingQuarry, "ship_designated",
                "his T must reach the helm and name a ship", ROUND_TRIP_TICKS, "pilot", PLAYER);
        assertEquals("with a ship dead ahead and a nearer one forty-five degrees off, another was named: "
                + named, quarry.vsShip, Events.text(named, "ship"));
        Weapons.awaitFired(server, namingQuarry, gx, gy, gz, "his battery never fired on the ship he named");
        assertEquals("his battery is not on the ship he named", quarry.vsShip, consoleTarget(console));

        // ---- the quarry moved behind him: T names the decoy, the one ship still ahead of him
        quarry.parkAt(round(behind[0]), round(behind[1]), round(behind[2]), ON_THE_HULL);
        long namingDecoy = server.mark();
        pressT();
        String renamed = server.awaitRecordWithFields(namingDecoy, "ship_designated",
                "his second T must name a ship again", ROUND_TRIP_TICKS, "pilot", PLAYER);
        assertEquals("with the first ship behind him, the one still ahead was not named: " + renamed,
                decoy.vsShip, Events.text(renamed, "ship"));
        assertEquals("his battery did not move onto the ship he named second", decoy.vsShip,
                consoleTarget(console));

        // ---- a ship whose crew carries our code is a friend — and he becomes its crew
        quarry.parkAt(round(ahead[0]), round(ahead[1]), round(ahead[2]), ON_THE_HULL);
        requireOk("our code", arrange("stellurgytest weaponconsole code " + console + " ALPHA").raw());
        requireOk("crew vouches", arrange("stellurgytest weaponconsole allegiance " + console + " CODE_ON_CREW").raw());
        requireOk("a fresh charge", arrange("stellurgytest turret charge 0 " + gx + " " + gy + " " + gz).raw());
        long crewless = server.markInstrumented();
        pressT();
        String renamedBack = server.awaitRecordWithFields(crewless, "ship_designated",
                "his third T must name a ship", ROUND_TRIP_TICKS, "pilot", PLAYER);
        assertEquals("with the first ship ahead again, it was not named: " + renamedBack, quarry.vsShip,
                Events.text(renamedBack, "ship"));
        // Both fields on ONE record: a decision taken while the gun was still cooling from the last
        // leg reads friendly:false and permitted:false, and says nothing about the rule.
        server.awaitRecordWithFields(crewless, "turret_fire_decided",
                "with nobody aboard the ship ahead carrying the code, his battery was never permitted to"
                        + " fire on it", ROUND_TRIP_TICKS,
                "pos", Weapons.at(gx, gy, gz), "friendly", "false", "permitted", "true");

        arrange("stellurgytest player dismount");
        PilotSeat theirs = PilotSeat.byId(c -> read(c).raw(), 0, quarry.vsShip).requireFound("the ship ahead's seat");
        long boarded = server.mark();
        arrange("tp " + PLAYER + " " + theirs.shipWorldX + " " + (theirs.shipWorldY + 3.0D) + " " + theirs.shipWorldZ);
        String spared = server.awaitRecordWithFields(boarded, "turret_fire_decided",
                "with him aboard carrying the code, his battery never decided about that ship again",
                ROUND_TRIP_TICKS, "pos", Weapons.at(gx, gy, gz), "friendly", "true");
        assertEquals("his battery was PERMITTED to fire on a ship whose crew carries its code: " + spared,
                "false", Events.text(spared, "permitted"));
    }

    /** LWJGL mouse buttons as {@code KeyBinding} codes: left, right, middle. */
    private static final int MOUSE_LEFT = -100, MOUSE_RIGHT = -99, MOUSE_MIDDLE = -98;
    /** The control's site, on the ground, and the cursor scenario's own build site: assembly leaves a pad. */
    private static final int FOOT_X = 13600, FOOT_Z = 12000, CURSOR_SRC_X = 13200;
    /** The seated window is this many times the control's own slowest link, and never shorter than the floor. */
    private static final int WINDOW_FACTOR = 10, WINDOW_FLOOR_TICKS = 20;

    /**
     * From the helm the cursor acts on nothing: no blow, no use, no pick, and no block outlined as the
     * one about to be hit — while the same three buttons, on foot, do all four.
     *
     * <p><b>Why a control, and where its number comes from.</b> The seated half asserts that something
     * does NOT happen, which no record can announce. So the same presses are first made on foot, where
     * each act and the outline are recorded at the client's own seams ({@code client_cursor_act},
     * {@code client_block_outlined}) — proving the stimulus reaches them and that both instruments run —
     * and the seated window is {@value #WINDOW_FACTOR} times the slowest of those links, measured on
     * this run in client ticks (an upper bound: read before the press and after the record arrived).
     * Measured 2026-10-05: the slowest act landed within 6 client ticks, so the window was 60.</p>
     */
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "acts on nothing", member = "KeyBindings#scopeSteeringKeysToCockpit",
            at = "gs.keyBindAttack.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);"
                    + " gs.keyBindUseItem.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);"
                    + " gs.keyBindPickBlock.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);",
            replacedBy = "", fails = "from the helm the cursor acted on the world", on = "2026-10-18")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "outlines nothing", member = "KeyBindings#onHelmBlockHighlight",
            at = "if (StellurgyKeyConflictContext.PILOTING.isActive()) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "from the helm a block was outlined as the one about to be hit", on = "2026-10-19")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "bot().waitWorldTicks(1);",
            why = "one client tick after the block reached his client's world (linked above): the tick in which"
                    + " vanilla re-derives the crosshair's pick from that world (Minecraft.runTick ->"
                    + " getMouseOver). Nothing records a pick, and the read after is that tick's.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "bot().waitWorldTicks(window);",
            why = "the three buttons are held for `window` client ticks -- a multiple of the slowest act measured"
                    + " on foot on this run -- and the verdict is that none of them acted and nothing was outlined"
                    + " over it: an absence over a dose, which no record can announce.")
    public void fromTheHelmTheCursorActsOnNothing() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        arrange("gamemode creative " + PLAYER);

        // ---- on foot: a floor under him, looking down at it, the three buttons
        FixtureSite foot = FixtureSite.openAir(0, FOOT_X, FOOT_Z);
        requireOk("a floor", arrange("stellurgytest fill 0 " + (foot.x - 2) + " " + foot.y + " " + (foot.z - 2) + " "
                + (foot.x + 4) + " " + foot.y + " " + (foot.z + 2) + " minecraft:stone").raw());
        // Onto a floor his CLIENT holds: a teleport into a column it was never sent drops him through the
        // blank stand-in chunk before the real one arrives (seen: y 34-41 under a floor the server held).
        standOnFloorTheClientHolds(foot.x + 0.5D, foot.y + 1, foot.z + 0.5D, -90.0F, 50.0F,
                "he must stand on the control's floor");
        // The outline is linked BEFORE any press: the left button breaks the floor block he looks at
        // (creative), and an outline linked after it waits on a frame that had to render between the mark
        // and the blow — with the block gone, none ever comes.
        long footMark = client.mark();
        String outlined;
        try {
            outlined = client.awaitRecordWithFields(footMark, "client_block_outlined",
                    "on foot, looking at the floor, no block was ever outlined", ROUND_TRIP_TICKS, "outlined", "true");
        } catch (AssertionError none) {
            // An expiry here has been seen alone, before any press, with nothing in its window to say
            // why; what the crosshair was on and how his client held him is what tells the modes apart.
            throw new AssertionError(none.getMessage() + " | his crosshair at expiry: " + bot().reportMouseOver()
                    + " | his client at expiry: " + bot().reportState() + " | the server's floor under him at expiry: "
                    + read("stellurgytest block at 0 " + foot.x + " " + foot.y + " " + foot.z).raw(), none);
        }
        long longest = 0;
        for (int button : new int[]{MOUSE_LEFT, MOUSE_RIGHT, MOUSE_MIDDLE}) {
            long pressedAt = client.mark();
            long ticksBefore = clientTicks();
            press(button);
            client.awaitRecordWithFields(pressedAt, "client_cursor_act",
                    "on foot, his " + button + " button never reached the client's own act", ROUND_TRIP_TICKS,
                    "button", String.valueOf(button));
            longest = Math.max(longest, clientTicks() - ticksBefore);
        }
        System.out.println("[measure] on foot: slowest act within " + longest + " client ticks; outline " + outlined);

        // ---- at the helm: a parked ship, him in its seat, a block before its nose
        WarShip ship = WarShip.build(server, commands(), FixtureSite.openAir(0, CURSOR_SRC_X, SRC_Z), null,
                "the ship he sits in");
        disposeOfShipAtEnd(ship.vsShip);
        ship.parkAt(PARK_X, PARK_Y, PARK_Z, ON_THE_HULL);
        seatAtTheHelm(client, ship.vsShip);
        double[] eye = new double[3];
        double[] heading = steadyView(eye);
        double[] ahead = along(eye, heading, 3.0D);
        int noseX = (int) Math.floor(ahead[0]), noseY = (int) Math.floor(ahead[1]), noseZ = (int) Math.floor(ahead[2]);
        long noseMark = client.mark();
        Reply nose = Reply.of(arrange("stellurgytest place 0 " + noseX + " " + noseY + " " + noseZ
                + " minecraft:stone").raw())
                .requireOk("a block before the nose");
        ArrangementFailure.requireArranged("the block before the nose was not placed: " + nose, nose.bool("placed"));

        // The outline half asks whether a block UNDER his cursor is outlined; with none under it, its
        // silence would be about the aim. So the block must be in his CLIENT's world before his crosshair
        // is read: linked on the client applying the server's block change, from a mark taken before the
        // placement. A block his client was never sent fails this as an ARRANGEMENT, naming it.
        ArrangementFailure.arranged(() -> client.awaitRecordWithFields(noseMark, "client_block_changed",
                "the block placed before the nose must reach his client's world", ROUND_TRIP_TICKS,
                "x", String.valueOf(noseX), "y", String.valueOf(noseY), "z", String.valueOf(noseZ),
                "block", "minecraft:stone"));
        bot().waitWorldTicks(1);
        JsonObject cursor = bot().reportMouseOver();
        ArrangementFailure.requireArranged("from the helm his cursor is on no block, so nothing could be"
                + " outlined either way: " + cursor, "BLOCK".equals(cursor.get("typeOfHit").getAsString()));

        int window = (int) Math.max(WINDOW_FLOOR_TICKS, longest * WINDOW_FACTOR);
        long seatedMark = client.mark();
        for (int button : new int[]{MOUSE_LEFT, MOUSE_RIGHT, MOUSE_MIDDLE}) {
            bot().setKey(button, true);
        }
        bot().waitWorldTicks(window);
        for (int button : new int[]{MOUSE_LEFT, MOUSE_RIGHT, MOUSE_MIDDLE}) {
            bot().setKey(button, false);
        }
        String acts = client.since(seatedMark, "client_cursor_act");
        String outlines = client.since(seatedMark, "client_block_outlined");
        Events.assertInstrumentRan(acts, "client_cursor_acts", "the cursor did or did not act from the helm");
        Events.assertInstrumentRan(outlines, "client_block_outlines",
                "a block was or was not outlined from the helm");
        assertEquals("from the helm the cursor acted on the world (held " + window + " ticks): " + acts,
                0, Events.records(acts).size());
        assertEquals("from the helm a block was outlined as the one about to be hit (over " + window
                + " ticks): " + outlines, 0, Events.recordsWhere(outlines, "outlined", "true").size());
    }

    /**
     * Opening a menu clears vanilla's binding state, but must not publish that clear as a new pilot
     * snapshot or dispatch the physical Space state sampled on the same keyboard poll. The control
     * holds R through the opening, leaving a non-idle last-sent intent for the tick guard to protect.
     * The observation is dispatch, not whether the craft continues its already commanded motion.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-CLR-07")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "tick input blocked", member = "KeyBindings#onClientTick",
            at = "if (player == null || mc.currentScreen != null) return;", replacedBy = "if (player == null) return;",
            fails = "a menu allowed continuous pilot input", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "edge input blocked", member = "KeyBindings#onKeyInput",
            at = "if (Minecraft.getMinecraft().currentScreen != null)", replacedBy = "if (Boolean.FALSE)",
            fails = "a menu allowed a pilot command edge", on = "2026-11-04")
    @Wait(shape = Wait.Shape.EXPERIMENT,
            at = "bot().waitTicks(dev.stannismod.stellurgy.api.PilotInputCadence.REPEAT_TICKS + 1);",
            why = "hold the raw vertical key across a full reassert period plus its boundary; only the client"
                    + " clock drives and observes the dispatch decision, and no server outcome is asserted")
    @Test
    public void aMenuBlocksBothHeldSteeringAndCommandEdges() throws Exception {
        WarShip ship = controlShip();
        int[] seat = ship.seat();
        String seatAddress = "(" + seat[0] + "," + seat[1] + "," + seat[2] + ")";
        String mount = String.valueOf(bot().reportRidingEntity().get("entityId").getAsInt());
        Events client = clientEvents();
        long control = client.mark();
        bot().input().holdKey(org.lwjgl.input.Keyboard.KEY_R);
        try {
            client.awaitRecordWithFields(control, "pilot_input_sent", "the held-key control must send input",
                    ROUND_TRIP_TICKS, "seat", seatAddress);
            long edgeControl = client.mark();
            bot().input().holdKey(org.lwjgl.input.Keyboard.KEY_SPACE);
            client.awaitRecordWithFields(edgeControl, "client_edge_command_sent", "the command-edge control must send",
                    ROUND_TRIP_TICKS, "mount", mount, "physicalSpaceHeld", "true");
            long released = client.mark();
            bot().input().releaseKey(org.lwjgl.input.Keyboard.KEY_SPACE);
            client.awaitRecordWithFields(released, "client_edge_command_sent", "the Space control must return to released",
                    ROUND_TRIP_TICKS, "mount", mount, "physicalSpaceHeld", "false");
            long blocked = client.mark();
            bot().input().keyEdges(new int[]{org.lwjgl.input.Keyboard.KEY_ESCAPE, org.lwjgl.input.Keyboard.KEY_ESCAPE,
                            org.lwjgl.input.Keyboard.KEY_SPACE}, new boolean[]{true, false, true});
            client.awaitRecordWithFields(blocked, "client_gui_opened", "the pause menu must open",
                    ROUND_TRIP_TICKS, "gui", "GuiIngameMenu");
            client.awaitRecordWithFields(blocked, "client_key_edge", "the menu-opening callback must observe the physical held keys",
                    ROUND_TRIP_TICKS, "physicalSpaceHeld", "true", "physicalRHeld", "true", "mount", mount, "screen", "GuiIngameMenu");
            bot().waitTicks(dev.stannismod.stellurgy.api.PilotInputCadence.REPEAT_TICKS + 1);
            String ticks = client.since(blocked, "pilot_input_sent");
            String edges = client.since(blocked, "client_edge_command_sent");
            System.out.println("FIXTURE GUI input: seat=" + seatAddress + "; mount=" + mount
                    + "; tick records=" + ticks + "; edge records=" + edges);
            assertEquals("a menu allowed continuous pilot input: " + ticks,
                    0, Events.recordsWhere(ticks, "seat", seatAddress).size());
            assertEquals("a menu allowed a pilot command edge: " + edges,
                    0, Events.recordsWhere(edges, "mount", mount).size());
        } finally {
            bot().input().releaseKey(org.lwjgl.input.Keyboard.KEY_SPACE);
            bot().input().releaseKey(org.lwjgl.input.Keyboard.KEY_R);
            bot().closeScreen();
        }
    }

    /**
     * Registered complementary contexts and the edge bindings that suppress inventory, drop, swap, RCS
     * and chat at the helm. Yaw A/D are held inputs: Forge may give their press counter to a legacy VS
     * binding while both held-state readers still run, so that counter is not a verdict on yaw steering.
     * The extra vanilla binding on X is exercised separately as a known collision.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-CLR-10")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "context wiring",
            member = "KeyBindings#scopeSteeringKeysToCockpit",
            at = "gs.keyBindInventory.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);", replacedBy = ";",
            fails = "shared key contexts were not complementary", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "runtime selection",
            member = "StellurgyKeyConflictContext#isPilotingStellurgyCraft",
            at = "return TilePilotSeat.forShipPilot(riding, mc.world) != null;", replacedBy = "return false;",
            fails = "shared key dispatch did not follow the pilot", on = "2026-11-04")
    @Test
    public void sharedKeysChooseTheirFootBindingAndThenTheirCockpitBinding() throws Exception {
        int[] keys = {org.lwjgl.input.Keyboard.KEY_Q, org.lwjgl.input.Keyboard.KEY_E, org.lwjgl.input.Keyboard.KEY_R,
                org.lwjgl.input.Keyboard.KEY_F, org.lwjgl.input.Keyboard.KEY_T};
        String[] foot = {"key.drop", "key.inventory", "Toggle RCS", "key.swapHands",
                "key.chat"};
        String[] helm = {"Strafe Left (Free Flight)", "Strafe Right (Free Flight)", "Move Up (Free Flight)", "Move Down (Free Flight)",
                "Designate the ship ahead (tier-2 ship)"};
        java.util.Map<String, String> expected = new java.util.TreeMap<>();
        for (int i = 0; i < keys.length; i++) {
            expected.put(foot[i], "NOT_PILOTING");
            expected.put(helm[i], "PILOTING");
        }
        expected.put("Toggle Jetpack", "NOT_PILOTING");
        expected.put("Move Vehicle Down", "PILOTING");
        expected.put("key.left", "NOT_PILOTING");
        expected.put("Rotate Vehicle Left", "PILOTING");
        expected.put("key.right", "NOT_PILOTING");
        expected.put("Rotate Vehicle Right", "PILOTING");
        java.util.Map<String, String> actual = new java.util.TreeMap<>();
        for (com.google.gson.JsonElement entry : bot().reportKeyBindings().getAsJsonArray("bindings")) {
            JsonObject row = entry.getAsJsonObject();
            String description = row.get("description").getAsString();
            if (expected.containsKey(description)) {
                actual.put(description, row.get("context").getAsString());
            }
        }
        assertEquals("shared key contexts were not complementary", expected, actual);
        Events client = clientEvents();
        for (int phase = 0; phase < 2; phase++) {
            if (phase == 1) {
                controlShip();
            }
            for (int i = 0; i < keys.length; i++) {
                long mark = client.mark();
                bot().input().pressScreenKey(keys[i]);
                String selected = client.awaitRecordWithFields(mark, "client_binding_selected", "the raw key must reach Forge",
                        ROUND_TRIP_TICKS, "keyCode", String.valueOf(keys[i]));
                System.out.println("FIXTURE key selection: phase=" + phase + "; " + selected);
                try {
                    assertEquals("shared key dispatch did not follow the pilot: " + selected,
                            phase == 0 ? foot[i] : helm[i], Events.text(selected, "binding"));
                } finally {
                    bot().closeScreen();
                }
            }
        }
    }

    /** The HUD's real rendered text follows a controls-menu rebind instead of a cached default. */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-CLR-12")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "KeyBindings#freeFlightHudLines",
            at = "key(gs.keyBindForward)", replacedBy = "GameSettings.getKeyDisplayString(Keyboard.KEY_W)",
            fails = "HUD legend did not adopt the rebound forward key", on = "2026-11-04")
    @Test
    public void theHudLegendFollowsAReboundForwardKey() throws Exception {
        Events client = clientEvents();
        long boarded = client.mark();
        controlShip();
        String mount = String.valueOf(bot().reportRidingEntity().get("entityId").getAsInt());
        client.awaitMatching(boarded, "ff_hud", reply -> Events.records(reply).stream().anyMatch(record ->
                        mount.equals(Events.text(record, "mount")) && Events.text(record, "text").contains("W / S  Forward / Back")),
                "this mount's W/S legend", "the live HUD control must show the original keys", ROUND_TRIP_TICKS);
        long rebound = client.mark();
        int oldKey = bot().rebindKey("key.forward", org.lwjgl.input.Keyboard.KEY_P).get("previousKeyCode").getAsInt();
        try {
            ArrangementFailure.requireArranged("the original forward key must be W", oldKey == org.lwjgl.input.Keyboard.KEY_W);
            String changed = client.awaitMatching(rebound, "ff_hud", reply -> Events.records(reply).stream().anyMatch(record ->
                            mount.equals(Events.text(record, "mount")) && Events.text(record, "text").contains("P / S  Forward / Back")),
                    "this mount's P/S legend", "HUD legend did not adopt the rebound forward key", ROUND_TRIP_TICKS);
            String line = Events.recordsWhere(changed, "mount", mount).stream()
                    .filter(record -> Events.text(record, "text").contains("P / S  Forward / Back")).findFirst().get();
            org.junit.Assert.assertTrue("HUD legend did not adopt the rebound forward key: " + line,
                    Events.text(line, "text").contains("P / S  Forward / Back"));
            System.out.println("FIXTURE rebound HUD: " + line);
        } finally {
            bot().rebindKey("key.forward", oldKey);
        }
    }

    /**
     * Records the current default-X collision: the jetpack is bound to X, but vanilla's toolbar binding
     * receives its press. Kept separate from the working shared-key cases so the violated clause stays owed.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("INV-CLR-10")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "KeyBindings#scopeSteeringKeysToCockpit",
            at = "gs.keyBindInventory.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);",
            replacedBy = "gs.keyBindInventory.setKeyConflictContext(StellurgyKeyConflictContext.NOT_PILOTING);"
                    + " gs.keyBindLoadToolbar.setKeyConflictContext(StellurgyKeyConflictContext.PILOTING);",
            fails = "the default X collision changed", on = "2026-11-04")
    @Test
    public void theDefaultJetpackKeyIsTakenByTheVanillaToolbarBinding() throws Exception {
        int jetpackKey = Integer.MIN_VALUE;
        for (com.google.gson.JsonElement entry : bot().reportKeyBindings().getAsJsonArray("bindings")) {
            JsonObject row = entry.getAsJsonObject();
            if ("Toggle Jetpack".equals(row.get("description").getAsString())) {
                jetpackKey = row.get("keyCode").getAsInt();
            }
        }
        Events client = clientEvents();
        long mark = client.mark();
        bot().input().pressScreenKey(org.lwjgl.input.Keyboard.KEY_X);
        String selected = client.awaitRecordWithFields(mark, "client_binding_selected", "the X press must reach Forge",
                ROUND_TRIP_TICKS, "keyCode", String.valueOf(org.lwjgl.input.Keyboard.KEY_X));
        System.out.println("FIXTURE X collision: jetpack key=" + jetpackKey + "; selected=" + selected);
        assertEquals("the default X collision changed: " + selected,
                org.lwjgl.input.Keyboard.KEY_X + ":key.loadToolbarActivator",
                jetpackKey + ":" + Events.text(selected, "binding"));
    }

    // ---- the helm's command keys: jump, flight assist, auto-takeoff, and the seat that is no helm ----

    /**
     * J with nothing armed: the press is free, and the trigger itself names the refusal. What this
     * pins is the chain's client half — the helm's key, gated by the seat's pilot oracle, crossing
     * as the jump packet, passing the seat's pilot guard and reaching the trigger — and the verdict
     * read is the trigger's own record, never the chat line that renders it (a rendering moves with
     * the language file; the verdict does not).
     */
    @dev.stannismod.stellurgy.test.contract.Pins({"MECH-HYP-11", "SHIPCTL-24"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "KeyBindings#onKeyInput",
            at = "TilePilotSeat pilotSeat = TilePilotSeat.forShipPilot(player.getRidingEntity(), minecraft.world);",
            replacedBy = "TilePilotSeat pilotSeat = null;",
            fails = "his J must reach the helm's jump trigger", on = "2026-12-26")
    @Test
    public void hisJumpKeyWithNothingArmedIsRefusedAtTheHelm() throws Exception {
        Events server = serverEvents();
        JumpCraft ship = jumpCraft("the craft whose helm has nothing armed");
        seatAtTheHelm(clientEvents(), ship.craft.physicsId);
        long pressed = server.markInstrumented();
        tapHelmKey(KEY_J);
        server.awaitRecordWithFields(pressed, "jump_press_decided",
                "his J must reach the helm's jump trigger, and with nothing armed the answer is a"
                        + " refusal", ROUND_TRIP_TICKS,
                "outcome", "NOT_ARMED", "phase", "press", "ship", ship.craft.durable);
    }

    /**
     * The second J during the wind-up: the press that stops it. Two presses of one binding, close
     * enough to land inside the spool the first began — the trigger's own verdicts name both halves
     * (SPOOLING then ABORTED), and the abort is the client-visible proof the spool was real. The
     * arming, charging and aiming are arrangement at the console, which is not what this pins.
     */
    @dev.stannismod.stellurgy.test.contract.Pins({"MECH-HYP-12", "SHIPCTL-24"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "KeyBindings#onKeyInput",
            at = "TilePilotSeat pilotSeat = TilePilotSeat.forShipPilot(player.getRidingEntity(), minecraft.world);",
            replacedBy = "TilePilotSeat pilotSeat = null;",
            fails = "his first J must reach the helm's jump trigger and start the wind-up", on = "2026-12-26")
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(EDGE_GAP_TICKS);",
            why = "the release of the first J must be observed by a keyboard poll before the second press"
                    + " - two edges of one binding, not one key held down; without the gap the second press"
                    + " is not a press at all, and there is nothing to abort with.")
    @Test
    public void hisSecondJumpPressDuringTheWindUpAbortsIt() throws Exception {
        Events server = serverEvents();
        JumpCraft ship = jumpCraft("the craft whose helm will start and stop a wind-up");
        chargeTheDrive(ship);
        aimTheConsole(ship);
        armTheConsole(ship);
        seatAtTheHelm(clientEvents(), ship.craft.physicsId);
        long pressed = server.markInstrumented();
        tapHelmKey(KEY_J);
        bot().waitWorldTicks(EDGE_GAP_TICKS);
        tapHelmKey(KEY_J);
        server.awaitRecordWithFields(pressed, "jump_press_decided",
                "his first J must reach the helm's jump trigger and start the wind-up", ROUND_TRIP_TICKS,
                "outcome", "SPOOLING", "phase", "press", "ship", ship.craft.durable);
        server.awaitRecordWithFields(pressed, "jump_press_decided",
                "his second J, inside the wind-up his first began, must stop it", ROUND_TRIP_TICKS,
                "outcome", "ABORTED", "phase", "press", "ship", ship.craft.durable);
    }

    /**
     * N flips the ship's assist setting and flips it back. The setting is SHIPCTL-18's (a SETTING,
     * not an input), and the flip is decided on the server; the HUD line this awaits is the seat's
     * synced copy of what the server decided, so the key, the packet, the decision and the line he
     * reads travel one chain. Each flip's verdict is linked twice — the command's arrival at this
     * seat, then the line his own screen shows.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("SHIPCTL-28")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "KeyBindings#onKeyInput",
            at = "TilePilotSeat pilotSeat = TilePilotSeat.forShipPilot(player.getRidingEntity(), minecraft.world);",
            replacedBy = "TilePilotSeat pilotSeat = null;",
            fails = "his N must reach this helm's seat as a flight-assist command", on = "2026-12-26")
    @Test
    public void hisFlightAssistKeyFlipsTheShipsAssistSettingAndFlipsItBack() throws Exception {
        WarShip ship = controlShip();
        int[] seat = ship.seat();
        String seatAddress = "(" + seat[0] + "," + seat[1] + "," + seat[2] + ")";
        String mount = String.valueOf(bot().reportRidingEntity().get("entityId").getAsInt());
        Events server = serverEvents();
        Events client = clientEvents();
        long boarded = client.mark();
        client.awaitMatching(boarded, "ff_hud", seen -> Events.records(seen).stream().anyMatch(record ->
                        mount.equals(Events.text(record, "mount"))
                                && Events.text(record, "text").contains("Flight Assist: ON")),
                "the assist line he starts from",
                "his flight HUD must show the assist ON before he touches the key", ROUND_TRIP_TICKS);
        long offCmd = server.markInstrumented();
        long offLine = client.mark();
        tapHelmKey(KEY_N);
        server.awaitRecordWithFields(offCmd, "pilot_command_received",
                "his N must reach this helm's seat as a flight-assist command", ROUND_TRIP_TICKS,
                "kind", "flight_assist", "who", PLAYER, "seat", seatAddress);
        client.awaitMatching(offLine, "ff_hud", seen -> Events.records(seen).stream().anyMatch(record ->
                        mount.equals(Events.text(record, "mount"))
                                && Events.text(record, "text").contains("Flight Assist: OFF")),
                "the assist line after his first N",
                "his flight HUD must show the assist he just turned off", ROUND_TRIP_TICKS);
        long onCmd = server.markInstrumented();
        long onLine = client.mark();
        tapHelmKey(KEY_N);
        server.awaitRecordWithFields(onCmd, "pilot_command_received",
                "his second N must reach this helm's seat again", ROUND_TRIP_TICKS,
                "kind", "flight_assist", "who", PLAYER, "seat", seatAddress);
        client.awaitMatching(onLine, "ff_hud", seen -> Events.records(seen).stream().anyMatch(record ->
                        mount.equals(Events.text(record, "mount"))
                                && Events.text(record, "text").contains("Flight Assist: ON")),
                "the assist line after his second N",
                "his flight HUD must show the assist he turned back on", ROUND_TRIP_TICKS);
    }

    /**
     * K hands the craft one order and takes it back: the auto-takeoff key's order is the GO_TO of
     * the orbit of the world the craft stands in, and pressed while the slot flies that very order
     * it reclaims the craft. The command's arrival is linked on the seat's own record first, and the
     * slot is read after it: the handler that issues or reclaims the order runs on the server's main
     * thread inside the same invocation that record heads, so a read that has seen the record has
     * seen the issue too.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("SHIPCTL-23")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "KeyBindings#onKeyInput",
            at = "TilePilotSeat pilotSeat = TilePilotSeat.forShipPilot(player.getRidingEntity(), minecraft.world);",
            replacedBy = "TilePilotSeat pilotSeat = null;",
            fails = "his K must reach this helm's seat as an auto-takeoff command", on = "2026-12-26")
    @Test
    public void hisAutoTakeoffKeyHandsTheCraftTheOrbitOrderAndTakesItBack() throws Exception {
        WarShip ship = controlShip();
        int[] seat = ship.seat();
        String seatAddress = "(" + seat[0] + "," + seat[1] + "," + seat[2] + ")";
        Events server = serverEvents();
        long ordered = server.markInstrumented();
        tapHelmKey(KEY_K);
        server.awaitRecordWithFields(ordered, "pilot_command_received",
                "his K must reach this helm's seat as an auto-takeoff command", ROUND_TRIP_TICKS,
                "kind", "auto_takeoff", "who", PLAYER, "seat", seatAddress);
        Reply slot = Reply.of(read("stellurgytest vs motion-read-by-id 0 " + ship.vsShip).raw())
                .requireOk("read the craft's motion slot");
        assertEquals("his auto-takeoff key must hand the craft ONE order, the GO_TO of its world's"
                + " orbit: " + slot, "ACTIVE", slot.text("state"));
        assertEquals("the order his K hands is a GO_TO: " + slot, "GO_TO", slot.text("kind"));
        org.junit.Assert.assertTrue("and the order must name the orbit of the world the craft stands"
                + " in: " + slot, slot.text("target") != null && slot.text("target").contains("orbit"));
        long taken = server.markInstrumented();
        tapHelmKey(KEY_K);
        server.awaitRecordWithFields(taken, "pilot_command_received",
                "his second K must reach this helm's seat again", ROUND_TRIP_TICKS,
                "kind", "auto_takeoff", "who", PLAYER, "seat", seatAddress);
        Reply back = Reply.of(read("stellurgytest vs motion-read-by-id 0 " + ship.vsShip).raw())
                .requireOk("read the craft's motion slot again");
        assertEquals("pressed while the slot flies that very order, his K takes the craft back: " + back,
                "EMPTY", back.text("state"));
    }

    /**
     * A seat that is no ship's seat is no helm: the client gate's LINK half. Its own control first —
     * the same taps on a REAL ship's seat, so the silence below is a refusal and not a dead
     * instrument — then the subject: a bare placed seat, taken by the world's own right-click path,
     * commanded with all three keys, and deaf. The client gate's own record (consulted and closed
     * while he rides it) is the premise the silence needs.
     */
    @dev.stannismod.stellurgy.test.contract.Pins("SHIPCTL-29")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TilePilotSeat#forShipPilot",
            at = "return seat != null && seat.isLinked() && seat.isManagedByShip(world) ? seat : null;",
            replacedBy = "return seat;",
            fails = "a seat that is no ship's must not be COMMANDED", on = "2026-12-26")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "advanceServerAndClient(window);",
            why = "the claim is \"no command reached a seat within the window\" - an absence has no record"
                    + " to link on, only a deadline. The control's own jump reached this same seam within"
                    + " the latency measured above, so a window ten times that has seen one arrive;"
                    + " overshoot only lengthens the absence, which is the strict direction.")
    @Test
    public void aSeatThatIsNoShipsSeatIsNoHelmForTheCommandKeys() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();

        // ---- the control: a real ship's helm, and one tap of the key under test
        controlShip();
        long controlCmd = server.markInstrumented();
        long before = clientTicks();
        tapHelmKey(KEY_J);
        server.awaitRecordWithFields(controlCmd, "pilot_command_received",
                "CONTROL: pressing the jump key at a REAL ship's helm must reach its seat - if this"
                        + " fails, the harness's key never reaches the edge-triggered handler and the"
                        + " silence below proves nothing at all", ROUND_TRIP_TICKS,
                "kind", "jump", "who", PLAYER);
        long latency = clientTicks() - before;
        System.out.println("[measure] his jump command reached the control ship's seat within "
                + latency + " client ticks");
        long offMark = client.mark();
        arrange("stellurgytest player dismount");
        awaitClientDismount(offMark, "the subject half must start with him off the control ship - its"
                + " silence is only evidence if no other seat could have taken his keys", ROUND_TRIP_TICKS);

        // ---- the subject: a bare seat, placed by fill, linked by nothing
        FixtureSite seatSite = FixtureSite.openAir(0, SEAT_SRC_X, SRC_Z);
        arrange("stellurgytest chunk warmup 0 " + ((seatSite.x - 8) >> 4) + " " + ((seatSite.z - 8) >> 4)
                + " " + ((seatSite.x + 8) >> 4) + " " + ((seatSite.z + 8) >> 4));
        requireOk("a floor to stand on", arrange("stellurgytest fill 0 " + (seatSite.x - 2) + " "
                + seatSite.y + " " + (seatSite.z - 2) + " " + (seatSite.x + 2) + " " + seatSite.y + " "
                + (seatSite.z + 2) + " minecraft:stone").raw());
        requireOk("the seat that is no ship's", arrange("stellurgytest fill 0 " + seatSite.x + " "
                + (seatSite.y + 1) + " " + seatSite.z + " " + seatSite.x + " " + (seatSite.y + 1) + " "
                + seatSite.z + " stellurgy:pilotSeat").raw());
        standOnFloorTheClientHolds(seatSite.x + 0.5D, seatSite.y + 1, seatSite.z + 1.5D, 0.0F, 0.0F,
                "he must stand beside the seat he is about to take");
        emptyTheHandOnClient("an empty hand, so the use key reaches the seat");
        long boarding = client.mark();
        bot().interactBlock(seatSite.x, seatSite.y + 1, seatSite.z);
        ClientEvents.awaitMounted(client, boarding, "his client must seat him in the seat that is no"
                + " ship's", ROUND_TRIP_TICKS);

        // ---- the absences: all three command keys, over a window that has seen one arrive
        long deafCmd = server.markInstrumented();
        long deafClient = client.mark();
        tapHelmKey(KEY_N);
        tapHelmKey(KEY_K);
        tapHelmKey(KEY_J);
        int window = (int) Math.max(WINDOW_FLOOR_TICKS, latency * WINDOW_FACTOR);
        advanceServerAndClient(window);
        String commands = server.since(deafCmd, "pilot_command_received");
        Events.assertInstrumentRan(commands, "pilot_seat_events",
                "a seat that is no ship's is never commanded");
        assertEquals("a seat that is no ship's must not be COMMANDED: Flight Assist / auto-takeoff /"
                        + " jump reached a seat that belongs to no ship. The same tap reached the control"
                        + " ship's seat within " + latency + " client ticks, so this silence is the gate"
                        + " refusing and not a dead instrument: " + commands,
                0, Events.countRecords(commands, "who", PLAYER));
        String gate = client.since(deafClient, "ship_pilot_gate_decided");
        Events.assertInstrumentRan(gate, "ship_pilot_gate_events",
                "the client's pilot gate refused the seat that is no ship's");
        org.junit.Assert.assertTrue("the client's own pilot gate must have been consulted while he sat"
                + " in the seat that is no ship's and answered CLOSED - a silence from the server"
                + " means nothing if the client never sampled its keys at all: " + gate,
                Events.anyRecordHasAll(gate, "open", "false", "ridingDummy", "true"));
        JsonObject riding = bot().reportRidingEntity();
        org.junit.Assert.assertTrue("the refused pilot must still be SEATED - the seat is deaf, not"
                + " ejecting: " + riding, riding.has("riding") && riding.get("riding").getAsBoolean());
        arrange("stellurgytest player dismount");
    }

    /** Arrange one ship on this scenario's allocated plot and seat the client through the shared instruments. */
    private WarShip controlShip() throws Exception {
        WarShip ship = WarShip.build(serverEvents(), commands(), site(), null, "the controls subject");
        disposeOfShipAtEnd(ship.vsShip);
        seatAtTheHelm(clientEvents(), ship.vsShip);
        return ship;
    }

    /** The helm's jump craft: the assembled craft, and how its navigation console is addressed. */
    private static final class JumpCraft {
        final AssembledCraft craft;
        final String navComputer;

        JumpCraft(AssembledCraft craft, String navComputer) {
            this.craft = craft;
            this.navComputer = navComputer;
        }
    }

    /**
     * Lay and assemble the jump craft this scenario's helm commands, on the scenario's own plot. The
     * fixture's reply says where the drive's machines stand relative to the flight computer; the
     * navigation console's address is kept because the armed scenarios type into it.
     */
    private JumpCraft jumpCraft(String what) throws Exception {
        Reply fixture = AssembledCraft.lay(site(), c -> arrange(c).raw(), "with-jump-drive",
                JUMP_HALO, JUMP_HEIGHT, what);
        AssembledCraft craft = AssembledCraft.assemble(site(), c -> act(c).raw(), serverEvents(),
                fixture, what);
        disposeOfShipAtEnd(craft.physicsId);
        int[] nav = Reply.of(fixture.object("jumpBayFromFlightComputer")).blockPos("navigationComputer");
        ArrangementFailure.requireArranged(what + " - the fixture must say where its navigation console"
                + " stands: " + fixture, nav != null);
        return new JumpCraft(craft, craft.dim + " " + (craft.afcX + nav[0]) + " " + (craft.afcY + nav[1])
                + " " + (craft.afcZ + nav[2]));
    }

    /** Fill the drive's bank through its fixture seam: the level is arrangement, not subject. */
    private void chargeTheDrive(JumpCraft ship) throws Exception {
        requireOk("the drive's bank must be set full", arrange("stellurgytest drive charge "
                + ship.craft.flightComputer() + " full").raw());
    }

    /** Type the destination into the ship's own navigation console. */
    private void aimTheConsole(JumpCraft ship) throws Exception {
        Reply aimed = Reply.of(arrange("stellurgytest nav target " + ship.navComputer + " "
                + JUMP_DESTINATION).raw());
        ArrangementFailure.requireArranged("the console must take the destination: " + aimed,
                aimed.ok() && aimed.has("target"));
    }

    /** The arm switch at the console; the reply says whether it is armed afterwards. */
    private void armTheConsole(JumpCraft ship) throws Exception {
        Reply armed = Reply.of(act("stellurgytest drive arm " + ship.craft.flightComputer()
                + " on").raw());
        ArrangementFailure.requireArranged("the console must arm the jump: " + armed,
                armed.ok() && armed.bool("armed"));
    }

    /** Seat him at {@code shipId}'s helm: beside it first, then its seat, then his client's pilot gate. */
    private void seatAtTheHelm(Events client, String shipId) throws Exception {
        PilotSeat helm = PilotSeat.byId(c -> read(c).raw(), 0, shipId).requireFound("the ship's pilot seat");
        long walked = client.mark();
        arrange("tp " + PLAYER + " " + helm.shipWorldX + " " + (helm.shipWorldY + 3.0D) + " " + helm.shipWorldZ);
        ClientEvents.awaitPlacedNear(client, walked, helm.shipWorldX, helm.shipWorldZ,
                "he must be put beside the ship before he takes its seat", ROUND_TRIP_TICKS);
        long boarding = client.mark();
        Reply mount = Reply.of(arrange("stellurgytest vs seat-mount-at 0 " + helm.seatX + " " + helm.seatY + " "
                + helm.seatZ).raw()).requireOk("the seat's mount");
        ArrangementFailure.requireArranged("he could not take the mount: " + mount,
                Reply.of(arrange("stellurgytest player mount-entity " + mount.integer("dummyId")).raw()).bool("mounted"));
        ClientEvents.awaitMounted(client, boarding, "his client must seat him at the helm", ROUND_TRIP_TICKS);
        client.awaitField(boarding, "ship_pilot_gate_decided", "open", true,
                "his client must take him for the ship's pilot", ROUND_TRIP_TICKS);
    }

    private long clientTicks() throws Exception {
        return bot().reportState().get("ticks").getAsLong();
    }

    private void press(int button) throws Exception {
        bot().setKey(button, true);
        bot().setKey(button, false);
    }

    // ---- driving

    private void pressT() throws Exception {
        bot().setKey(KEY_T, true);
        bot().setKey(KEY_T, false);
    }

    /**
     * One press-and-release of a helm command key. The edge-triggered handler in {@code onKeyInput}
     * consumes {@code KeyBinding.isPressed()} counters, which a keyboard poll increments only for a
     * key it observes down, so the key is held across client ticks rather than tapped within one.
     */
    @Wait(shape = Wait.Shape.STIMULUS, at = "bot().waitWorldTicks(HELD_KEY_TICKS);",
            why = "the key is held across client ticks so the edge-triggered handler's keyboard poll"
                    + " observes it down and counts the press; a key never down at a tick boundary is"
                    + " a key whose press counter was never incremented.")
    private void tapHelmKey(int keyCode) throws Exception {
        bot().holdKey(keyCode);
        bot().waitWorldTicks(HELD_KEY_TICKS);
        bot().releaseKey(keyCode);
    }

    /**
     * His view direction, read off his client twice {@link #VIEW_WINDOW_TICKS} apart and required to
     * agree, by vanilla's own rotation-to-direction formula; fills {@code eye} with his eye position.
     */
    @Wait(shape = Wait.Shape.WINDOW, at = "bot().waitWorldTicks(VIEW_WINDOW_TICKS);",
            why = "two reads of his view and the requirement names both: they must agree. Nothing in the game"
                    + " decides that a view has come to rest, so no record answers.")
    private double[] steadyView(double[] eye) throws Exception {
        JsonObject first = bot().reportState();
        bot().waitWorldTicks(VIEW_WINDOW_TICKS);
        JsonObject second = bot().reportState();
        double yaw = second.get("playerYaw").getAsDouble(), pitch = second.get("playerPitch").getAsDouble();
        ArrangementFailure.requireArranged("his view is not still on a parked hull — read " + first + " then "
                        + second + " — so there is no heading to place the ships from",
                Math.abs(first.get("playerYaw").getAsDouble() - yaw) < VIEW_STILL_DEGREES
                        && Math.abs(first.get("playerPitch").getAsDouble() - pitch) < VIEW_STILL_DEGREES);
        eye[0] = second.get("playerX").getAsDouble();
        eye[1] = second.get("playerY").getAsDouble() + EYE_HEIGHT;
        eye[2] = second.get("playerZ").getAsDouble();
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new double[]{-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)};
    }

    private static double[] along(double[] from, double[] direction, double distance) {
        return new double[]{from[0] + direction[0] * distance, from[1] + direction[1] * distance,
                from[2] + direction[2] * distance};
    }

    /** {@code direction} turned {@code degrees} about the world's vertical. */
    private static double[] turnedAboutUp(double[] direction, double degrees) {
        double a = Math.toRadians(degrees), c = Math.cos(a), s = Math.sin(a);
        return new double[]{direction[0] * c - direction[2] * s, direction[1], direction[0] * s + direction[2] * c};
    }

    private static int round(double v) {
        return (int) Math.round(v);
    }

    private String consoleTarget(String console) throws Exception {
        return Reply.of(read("stellurgytest weaponconsole read " + console).raw()).requireOk("read the console")
                .text("targetShip");
    }

    private void buildGun(int gx, int gy, int gz) throws Exception {
        requireOk("the gun", arrange("stellurgytest place 0 " + gx + " " + gy + " " + gz + " stellurgy:turret").raw());
        for (int i = 1; i <= 4; i++) {
            requireOk("a barrel", arrange("stellurgytest place 0 " + gx + " " + (gy + i) + " " + gz + " stellurgy:gunBarrel").raw());
        }
        requireOk("a jacket", arrange("stellurgytest place 0 " + gx + " " + gy + " " + (gz + 1) + " stellurgy:gunCooling").raw());
        requireOk("a jacket", arrange("stellurgytest place 0 " + gx + " " + gy + " " + (gz - 1) + " stellurgy:gunCooling").raw());
    }

    private static void requireOk(String what, String reply) {
        Reply.of(what, reply).requireOk(what);
    }
}
