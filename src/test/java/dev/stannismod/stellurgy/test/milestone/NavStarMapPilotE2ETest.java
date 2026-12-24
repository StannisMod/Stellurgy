package dev.stannismod.stellurgy.test.milestone;

import com.github.stannismod.forge.testing.junit.AbstractPlayerE2ETest;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.EvictionReports;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.ClientEvents;
import dev.stannismod.stellurgy.test.contract.NewPath;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;
import org.lwjgl.input.Keyboard;

import java.util.Locale;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * The star-map pilot's whole walk at a navigation console, as one player's path: the console is
 * placed for him before his first input, and every act after that is his own — the use key that
 * opens the screen, the slot clicks that move his memory crystal into the ship's slot, the search
 * box and Find clicks that select a pin, the Set target press that aims, the ARM press that
 * commits, the same pin's re-inspect that must not disturb the aim, and the typed coordinate
 * that re-aims.
 *
 * <p>What it pins: that a map inspect never disarms an armed console while the pilot re-aims
 * ({@code INV-NVG-14}), that the ship slot admits the memory crystal through a player's own slot
 * clicks ({@code INV-IVC-11}), and that the pilot's aiming path — search, select, Set target —
 * aims the console at the body he chose ({@code MECH-NVG-10}). The witness breaks the inspect's
 * server reply into a disarm, so the armed state the inspect must leave alone is the verdict.</p>
 *
 * <p>Why an e2e and not a mechanics test: the path crosses the client's input pipeline (use key,
 * slot clicks, typing, button tags) and the server's own decisions on the far side of each, and
 * the confinement of an e2e is what keeps every act a player's act — no probe verb may arrange or
 * act once the walk has begun, so the crystal's insertion, the selection and both Set target
 * presses are reachable only the way this test reaches them.</p>
 *
 * <p>The order inside the inspect leg is load-bearing for the witness: the dossier card is filled
 * by the very server reply the witness breaks, so every dossier assertion stands AFTER the armed
 * assert — under the break the first failing verdict must be the armed one, with the message the
 * record names.</p>
 */
@NewPath("a pilot walks up to a navigation console placed before him, opens its star map with his use key, moves his memory crystal into the ship's slot by real slot clicks, aims at the body his crystal knows through the search box and Set target, arms the jump, inspects the pin again without losing the aim, re-aims at a typed destination and closes the screen")
public class NavStarMapPilotE2ETest extends AbstractPlayerE2ETest {

    /**
     * The eviction announcements already made for this test's own logs. Per test INSTANCE: this class
     * boots its harness per test, so the server and client whose counters it compares live no longer
     * than this instance.
     */
    private final EvictionReports evictions = new EvictionReports();

    private EvictionReports evictionReports() {
        return evictions;
    }

    /** The console's own screen class, as the client names it in its open state. */
    private static final String GUI_NAV_FQCN = "dev.stannismod.stellurgy.inventory.nav.GuiNavigationComputer";

    /** The item the star map's pins live on. */
    private static final String CRYSTAL_ITEM = "stellurgy:memoryCrystal";

    /**
     * The witness's verdict message: the armed state read back after the pin's re-inspect, on a
     * console whose inspect was broken into a disarm.
     */
    private static final String ARMED_INSPECT_FAILS =
            "armed console stays armed after inspecting the pin again (NET_INSPECT never disarms)";

    /**
     * How many steering passes the use-key open may take: each pass re-reads the player's position
     * and sends a fresh look toward the console block.
     */
    private static final int AIM_ATTEMPTS = 12;

    /** The aim controller's step: client ticks between one look and the read of the crosshair's pick. */
    private static final int AIM_STEP_TICKS = 4;

    /** How long the given crystal may take to reach the client's copy of the hotbar. */
    private static final int GIVE_SETTLE_TICKS = 10;

    /** Open time before the first screen and slot reads: the entries sync is a container packet. */
    private static final int GUI_SETTLE_TICKS = 20;

    /**
     * The dossier window: the body card arrives as a machine packet the client's event log records
     * no line for, so the dose is what stands between "opened" and "what the pilot has read".
     */
    private static final int DOSSIER_WINDOW_TICKS = 40;

    /** One command round trip, as a ceiling on a thing that happens. */
    private static final int LINK_BUDGET_TICKS = 120;

    /** The same ceiling for one container click the server must handle. */
    private static final int SLOT_LINK_TICKS = 120;

    /** Vanilla's standing eye height — the point a look is aimed from. */
    private static final double EYE_HEIGHT = 1.62D;

    @Pins({"INV-NVG-14", "INV-IVC-11", "MECH-NVG-10"})
    @RedWitness(member = "dev.stannismod.stellurgy.tile.TileNavigationComputer#useNetworkData",
            at = "answerSelectedBodyInfo(player, selectedEntry);",
            replacedBy = "disarm();",
            fails = ARMED_INSPECT_FAILS,
            verdict = "pilot-inspect-disarms-console",
            on = "2026-12-24")
    @Test
    public void navStarMapPilotInspectNeverDisarmsAndSetTargetAims() throws Exception {
        Events sEvents = serverEvents();
        Events cEvents = clientEvents();

        // ==== Phase A: pre-walk arrangement (no input yet) ====
        JsonObject st0 = client().reportState();
        requireArranged("the pilot must be standing in a world before anything is built for him: " + st0,
                st0 != null && st0.has("playerX") && st0.has("playerY")
                        && st0.has("playerZ") && st0.has("dimension"));
        int dim = st0.get("dimension").getAsInt();
        // The console stands one block up and three east of him, on a pad at his own feet level:
        // inside the reach the e2e gate grants a start, and far enough that his own block is never
        // part of what the fill touches.
        int bx = (int) Math.floor(st0.get("playerX").getAsDouble()) + 3;
        int by = (int) Math.floor(st0.get("playerY").getAsDouble());
        int bz = (int) Math.floor(st0.get("playerZ").getAsDouble());
        int cx = bx, cy = by + 1, cz = bz;
        String consolePos = cx + "," + cy + "," + cz;

        // The look the open needs runs one layer above the pilot's ground and the pad: a settled
        // eye is 1.62 above feet that stand on that ground, and the console's centre is half a
        // block into the layer the pad raises it to — so every cell the look crosses between him
        // and the console is worldgen terrain no fill here touches, and whatever the world grew
        // in that layer stands in front of the crosshair (measured: a tallgrass one cell west of
        // the console ate the aim for all twelve steering passes). The corridor clear empties
        // every layer the look can cross however his start settles, from his leg layer up; it
        // runs before the pad so the pad re-lays the one column the two share.
        server().arrange("fill " + (bx - 5) + " " + by + " " + (bz - 2) + " " + (bx - 1) + " " + (by + 2)
                + " " + (bz + 2) + " minecraft:air");
        server().arrange("fill " + (bx - 1) + " " + by + " " + (bz - 1) + " " + (bx + 1) + " " + by
                + " " + (bz + 1) + " minecraft:stone");
        server().arrange("fill " + cx + " " + cy + " " + cz + " " + cx + " " + cy + " " + cz
                + " stellurgy:navigationcomputer");
        server().arrange("clear @a");
        server().arrange("give @a " + CRYSTAL_ITEM + " 1");
        advanceGiveSettleWindow();

        // The inventory read goes through the player-items report, not the slot report: no screen
        // is open yet, and the slot report answers only through an open container.
        JsonObject items0 = client().reportPlayerItems();
        requireArranged("the client must report the pilot's own stacks: " + items0,
                items0 != null && items0.get("worldReady").getAsBoolean());
        boolean crystalHeld = false;
        for (JsonElement element : items0.getAsJsonArray("main")) {
            JsonObject stack = element.getAsJsonObject();
            if (stack.has("id") && CRYSTAL_ITEM.equalsIgnoreCase(stack.get("id").getAsString())) {
                crystalHeld = true;
                break;
            }
        }
        requireArranged("the pilot's start must hand him the memory crystal in his own inventory: "
                + items0, crystalHeld);

        JsonObject consoleState = client().blockState(cx, cy, cz);
        requireArranged("the client must see the console block the start laid: " + consoleState,
                consoleState != null && consoleState.has("loaded")
                        && consoleState.get("loaded").getAsBoolean()
                        && consoleState.has("block") && consoleState.get("block").isJsonPrimitive()
                        && !"minecraft:air".equals(consoleState.get("block").getAsString()));
        String consoleBlockId = consoleState.get("block").getAsString();

        JsonObject status0 = navStatusAt(dim, cx, cy, cz);
        requireArranged("the console the start laid must answer its status verb: " + status0,
                status0.has("ok") && status0.get("ok").getAsBoolean());

        // ==== Phase B: the walk — every act through the player's own input ====

        // The crystal stays in the pilot's hand through the aim: vanilla's right-click order runs
        // the block's activation before the item's use (onItemUseFirst answers PASS for this item,
        // the console's onBlockActivated answers SUCCESS, so onItemUse is never reached), so the
        // held crystal cannot eat the use press — the screen assert below is the verdict if it
        // ever did, and no hotbar digit is needed to clear a hand the block outranks.
        aimAtTheConsole(cx, cy, cz, consoleBlockId);
        long openMark = cEvents.mark();
        input().setKey(-99, true);
        input().setKey(-99, false);
        cEvents.await(openMark, "client_gui_opened",
                "the use key on the console must open a screen on THIS client", LINK_BUDGET_TICKS);
        advanceGuiSettleWindow();
        assertEquals("a pilot's use-key press on the navigation console must open its own star-map"
                        + " screen — the whole walk below is driven from it: "
                        + screenOf(client().reportState()),
                GUI_NAV_FQCN, screenOf(client().reportState()));

        // ---- the crystal goes in by the player's own slot clicks --------------------------------
        JsonObject slotsOpen = client().reportSlots();
        int hotbarCrystal = -1;
        for (JsonElement element : slotsOpen.getAsJsonArray("slots")) {
            JsonObject slot = element.getAsJsonObject();
            if (itemMatches(slot, CRYSTAL_ITEM) && slot.has("playerSlot")
                    && slot.get("playerSlot").getAsBoolean()) {
                hotbarCrystal = slot.get("slot").getAsInt();
                break;
            }
        }
        requireArranged("the crystal must be reachable from the console's own window — it shows the"
                + " hotbar and nothing else: " + slotsOpen, hotbarCrystal >= 2);
        long cmPickup = cEvents.mark();
        input().clickSlotAt(hotbarCrystal, 0);
        cEvents.await(cmPickup, "client_click_confirmed",
                "the server must handle the click that picks the crystal up from the hotbar",
                SLOT_LINK_TICKS);
        long cmSource = cEvents.mark();
        input().clickSlotAt(0, 0);
        cEvents.await(cmSource, "client_click_confirmed",
                "the server must handle the click that puts the crystal into the console's SOURCE slot",
                SLOT_LINK_TICKS);
        JsonObject withSource = client().reportSlots();
        JsonObject sourceSlot = windowSlot(withSource, 0);
        JsonObject shipSlotEmpty = windowSlot(withSource, 1);
        requireArranged("the source slot must hold the crystal after the pickup/place pair: "
                + withSource, sourceSlot != null && sourceSlot.get("hasStack").getAsBoolean()
                && itemMatches(sourceSlot, CRYSTAL_ITEM));
        requireArranged("the ship slot must still be empty with only the source slot filled: "
                + withSource, shipSlotEmpty != null && !shipSlotEmpty.get("hasStack").getAsBoolean());
        JsonObject sourceOnly = navMap();
        assertFalse("a crystal in the source slot alone must not read as a ship crystal",
                sourceOnly.get("hasShipCrystal").getAsBoolean());
        assertEquals("a crystal in the source slot alone must not add map entries",
                0, sourceOnly.get("entryCount").getAsInt());
        assertEquals("the pins line must still count nothing", "Crystal pins: 0",
                firstLine(textBlock("crystal_pins")));

        // ---- into the SHIP slot: the map lights up with what the crystal knows -------------------
        long cmShipPickup = cEvents.mark();
        input().clickSlotAt(0, 0);
        cEvents.await(cmShipPickup, "client_click_confirmed",
                "the server must handle the click that picks the crystal back up from the source slot",
                SLOT_LINK_TICKS);
        long cmShip = cEvents.mark();
        input().clickSlotAt(1, 0);
        cEvents.await(cmShip, "client_click_confirmed",
                "the server must handle the click that moves the crystal into the console's SHIP slot",
                SLOT_LINK_TICKS);
        advanceDossierWindow();
        JsonObject seeded = navMap();
        assertTrue("the console must read the crystal in its SHIP slot as the ship's own: " + seeded,
                seeded.get("hasShipCrystal").getAsBoolean());
        int entryCount = seeded.get("entryCount").getAsInt();
        // Measured in this harness: the starter a first insert seeds is the home world alone, so
        // the gate is the starter itself and every leg below walks the FIRST pin — no probe may
        // stock a second body's record in an e2e, so the walk's second destination is a typed
        // coordinate, not a second body's pin.
        assertTrue("a first crystal must carry the starter set — at least the home world, or the"
                + " pilot has nowhere to aim: " + seeded, entryCount >= 1);
        assertEquals("every entry must sit in exactly one cluster: " + seeded,
                entryCount, seeded.get("allClusterMembersTotal").getAsInt());
        assertEquals("the pins line must report the entry count the map holds",
                "Crystal pins: " + entryCount, firstLine(textBlock("crystal_pins")));
        JsonObject shipStatus = navStatusAt(dim, cx, cy, cz);
        assertEquals("the server's own count of the ship crystal's addresses must equal the map's",
                entryCount, shipStatus.get("ship").getAsInt());

        // ---- select the first pin through the search box ------------------------------------------
        selectCrystalIndex(0, sEvents, consolePos);
        JsonObject afterSelect = navMap();
        assertEquals("selection through the search box must land on the first entry",
                0, afterSelect.get("selectedCrystalIndex").getAsInt());
        JsonArray entries = afterSelect.getAsJsonArray("entries");
        String nameA = entries.get(0).getAsJsonObject().get("name").getAsString();
        int dimIdA = entries.get(0).getAsJsonObject().get("dimId").getAsInt();
        assertEquals("the selection card must name the selected entry", nameA,
                firstLine(textBlock("sel_name")));
        JsonObject statusA = navStatusAt(dim, cx, cy, cz);
        assertTrue("no target is picked yet, so the console must hold none: " + statusA,
                statusA.has("target") && statusA.get("target").isJsonNull());
        assertFalse("an untouched console must not be armed", statusA.get("armed").getAsBoolean());
        assertTrue("selecting a pin must enable Set target",
                buttonByTag(25).get("enabled").getAsBoolean());

        // ---- Set target aims at the selected body -------------------------------------------------
        long pickMark = sEvents.mark();
        input().clickButtonAt(25);
        sEvents.await(pickMark, "nav_target_picked",
                "the Set target click must reach the console and aim the ship at the selected pin",
                LINK_BUDGET_TICKS);
        JsonObject statusPicked = navStatusAt(dim, cx, cy, cz);
        assertEquals("Set target must aim at the SELECTED body's dimension", dimIdA,
                statusPicked.get("targetDim").getAsInt());
        assertFalse("aiming must leave the console unarmed until the pilot arms it",
                statusPicked.get("armed").getAsBoolean());
        // ---- arm, on the console's own verdict ----------------------------------------------------
        long armMark = sEvents.mark();
        input().clickButtonAt(5);
        sEvents.await(armMark, "nav_arm_decided",
                "the ARM click must reach the console and be answered with its own verdict",
                LINK_BUDGET_TICKS);
        assertTrue("arming a chosen destination must be ARMED, not refused",
                Events.countRecords(sEvents.since(armMark, "nav_arm_decided"), "outcome", "ARMED") > 0);
        assertTrue("the console must hold the armed flag after its ARMED verdict",
                navStatusAt(dim, cx, cy, cz).get("armed").getAsBoolean());

        // ---- inspect the pin again: the aim must survive it ---------------------------------------
        long inspectMark = sEvents.mark();
        selectCrystalIndex(0, sEvents, consolePos);
        int inspectPackets = 0;
        int pickPackets = 0;
        int armPackets = 0;
        for (String record : Events.records(sEvents.since(inspectMark, "nav_command_received"))) {
            JsonObject wire = parse(record);
            String wireId = wire.get("id").getAsString();
            if ("8".equals(wireId)) {
                inspectPackets++;
            } else if ("3".equals(wireId)) {
                pickPackets++;
            } else if ("6".equals(wireId)) {
                armPackets++;
            }
        }
        assertTrue("selecting the pin again must send its NET_INSPECT to the console",
                inspectPackets >= 1);
        assertEquals("selecting a pin while armed must send no NET_PICK — the map's inspect is a"
                + " read, not an aim", 0, pickPackets);
        assertEquals("selecting a pin must send no NET_ARM", 0, armPackets);
        JsonObject stAfterInspect = navStatusAt(dim, cx, cy, cz);
        boolean stillArmed = stAfterInspect.get("armed").getAsBoolean();
        assertTrue(ARMED_INSPECT_FAILS, stillArmed);
        assertEquals("the inspect must leave the aim where the pilot set it", dimIdA,
                stAfterInspect.get("targetDim").getAsInt());
        assertEquals("the map's selection must sit on the re-inspected pin", 0,
                navMap().get("selectedCrystalIndex").getAsInt());
        assertEquals("the selection card must name the re-inspected pin",
                entries.get(0).getAsJsonObject().get("name").getAsString(),
                firstLine(textBlock("sel_name")));
        // AFTER the armed assert on purpose: the dossier card is what the witness's broken reply
        // fills, so under the break this line would be the one that reddens — the armed verdict
        // above must fire first, with the message the record names.
        advanceDossierWindow();
        String dossier = firstLine(textBlock("dossier_1"));
        assertFalse("the dossier line must be a translation, never a raw key: " + dossier,
                dossier.isEmpty() || dossier.startsWith("msg."));

        // ---- re-aim at a hand-typed destination, and stand the console down -----------------------
        // The crystal's one pin is already the aim, so the walk's second destination is a typed
        // coordinate — the same re-aim decision, reached through the pilot's own typing.
        typeIntoBox("box_x", "-5000");
        typeIntoBox("box_y", "0");
        typeIntoBox("box_z", "0");
        long reAimMark = sEvents.mark();
        input().clickButtonAt(3);
        sEvents.awaitRecordWithFields(reAimMark, "nav_command_received",
                "the typed-coordinate aim must reach the console and re-aim the ship",
                LINK_BUDGET_TICKS, "pos", consolePos, "id", "4");
        JsonObject statusReAimed = navStatusAt(dim, cx, cy, cz);
        assertEquals("re-aiming at a typed destination must move the aim onto that coordinate",
                "-5000_0_0", statusReAimed.get("target").getAsString());
        assertTrue("a typed coordinate names no body's dimension — the aim must have left the body"
                + " the pilot had chosen", statusReAimed.get("targetDim").getAsInt() != dimIdA);
        assertFalse("aiming at a new destination must stand the console down until it is armed again",
                statusReAimed.get("armed").getAsBoolean());

        // ---- close, through the real key, on the server's own record ------------------------------
        long escMark = sEvents.mark();
        input().pressScreenKey(Keyboard.KEY_ESCAPE);
        sEvents.await(escMark, "container_closed",
                "closing the console must reach the server — it rebuilds its screen state on re-open",
                LINK_BUDGET_TICKS);
        assertEquals("the star map must be gone after the escape key", "",
                screenOf(client().reportState()));
    }

    // ── the aim and the open ────────────────────────────────────────────────────

    /**
     * Put the crosshair on the console from where the player actually stands, retrying until the
     * client's own ray-trace names the block: the look is re-derived from a fresh position read
     * every pass, because where he stands is still settling after his start.
     */
    @Wait(shape = Wait.Shape.STIMULUS,
            at = "for (int attempt = 0; attempt < AIM_ATTEMPTS; attempt++) {",
            why = "Each pass sends a setLook input computed from freshly read player position toward"
                    + " the console block until the vanilla ray-trace reportMouseOver confirms the"
                    + " crosshair is on it; the inputs steer from readings and every pass sends"
                    + " input before the goal check.")
    @Wait(shape = Wait.Shape.STIMULUS, at = "client().waitWorldTicks(AIM_STEP_TICKS);",
            why = "the controller's step — four client ticks between the look and the read of the"
                    + " pick, so the crosshair the report names is the one the look produced.")
    private void aimAtTheConsole(int cx, int cy, int cz, String consoleBlockId) throws Exception {
        boolean aimed = false;
        String lastPick = "never read";
        for (int attempt = 0; attempt < AIM_ATTEMPTS; attempt++) {
            JsonObject st = client().reportState();
            double dx = cx + 0.5D - st.get("playerX").getAsDouble();
            double dy = cy + 0.5D - (st.get("playerY").getAsDouble() + EYE_HEIGHT);
            double dz = cz + 0.5D - st.get("playerZ").getAsDouble();
            input().setLook(
                    (float) Math.toDegrees(Math.atan2(-dx, dz)),
                    (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
            client().waitWorldTicks(AIM_STEP_TICKS);
            JsonObject pick = client().reportMouseOver();
            lastPick = String.valueOf(pick);
            if (pick != null && pick.has("typeOfHit") && "BLOCK".equals(pick.get("typeOfHit").getAsString())
                    && pick.has("block") && consoleBlockId.equals(pick.get("block").getAsString())
                    && pick.has("blockX") && pick.get("blockX").getAsInt() == cx
                    && pick.has("blockY") && pick.get("blockY").getAsInt() == cy
                    && pick.has("blockZ") && pick.get("blockZ").getAsInt() == cz) {
                aimed = true;
                break;
            }
        }
        requireArranged("the crosshair must be confirmed on the navigation console before the"
                + " use-key press: " + lastPick, aimed);
    }

    // ── exact-index selection through the real search box ──────────────────────

    /**
     * Select the entry at {@code targetIndex} with nothing but the player's own typing and Find
     * clicks: type the entry's own name into the search box (capped to the box's width), compute
     * the entry's rank among its own matches with the search contract's own rule, click Find once
     * per match ahead of it, and link on the one NET_INSPECT the final click sends for the target
     * index — the server processes the ordered packet stream FIFO, so the linked record for the
     * target index means every click ahead of it was served too.
     */
    private void selectCrystalIndex(int targetIndex, Events events, String consolePos) throws Exception {
        JsonObject rb = client().reportButtons();
        JsonObject map = rb.getAsJsonObject("navMap");
        requireArranged("the open console must report its star map: " + rb,
                map != null && map.has("entries"));
        JsonArray entries = map.getAsJsonArray("entries");
        requireArranged("the entry this leg is about must be on the map: targetIndex=" + targetIndex
                + " of " + entries.size(), targetIndex >= 0 && targetIndex < entries.size());
        String name = entries.get(targetIndex).getAsJsonObject().get("name").getAsString();
        requireArranged("a map entry must carry a name to search by: " + entries.get(targetIndex),
                name != null && !name.trim().isEmpty());
        String q = name.length() > 60 ? name.substring(0, 60).trim() : name.trim();
        String needle = q.toLowerCase(Locale.ROOT);
        int matchCount = 0;
        int rank = -1;
        for (int i = 0; i < entries.size(); i++) {
            String entryName = entries.get(i).getAsJsonObject().get("name").getAsString();
            if (entryName.toLowerCase(Locale.ROOT).contains(needle)) {
                if (i == targetIndex) {
                    rank = matchCount;
                }
                matchCount++;
            }
        }
        requireArranged("the entry this leg is about must be among its own search matches: q=" + q,
                rank >= 0 && rank < matchCount);

        JsonObject box = null;
        for (JsonElement element : rb.getAsJsonArray("textBlocks")) {
            JsonObject block = element.getAsJsonObject();
            if ("box_search".equals(block.get("id").getAsString())) {
                box = block;
                break;
            }
        }
        requireArranged("the console's search box must be on the open screen: " + rb, box != null);
        input().click(box.get("x").getAsInt() + box.get("width").getAsInt() / 2,
                box.get("y").getAsInt() + box.get("height").getAsInt() / 2, 0);
        int clears = Math.max(12, box.getAsJsonArray("lines").get(0).getAsString().length() + 4);
        for (int i = 0; i < clears; i++) {
            input().pressScreenKey(Keyboard.KEY_BACK);
        }
        for (int i = 0; i < clears; i++) {
            input().pressScreenKey(Keyboard.KEY_DELETE);
        }
        StringBuilder chunk = new StringBuilder();
        for (int i = 0; i < q.length(); i++) {
            char c = q.charAt(i);
            int seen = 0;
            for (int j = 0; j < chunk.length(); j++) {
                if (chunk.charAt(j) == c) {
                    seen++;
                }
            }
            if (chunk.length() >= 32 || seen >= 2) {
                input().typeText(chunk.toString());
                chunk.setLength(0);
            }
            chunk.append(c);
        }
        if (chunk.length() > 0) {
            input().typeText(chunk.toString());
        }

        int clicksToDo = rank + 1;
        long findMark = events.mark();
        for (int c = 0; c < clicksToDo; c++) {
            input().clickButtonAt(24);
        }
        events.awaitRecordWithFields(findMark, "nav_command_received",
                "the last Find click must deliver the NET_INSPECT that selects the target index",
                LINK_BUDGET_TICKS, "pos", consolePos, "id", "8", "inspect", Integer.toString(targetIndex));
        assertEquals("the Find cycle must leave the console's selection on the target entry",
                targetIndex, client().reportButtons().getAsJsonObject("navMap")
                        .get("selectedCrystalIndex").getAsInt());
    }

    // ── typing into the console's coordinate boxes ──────────────────────────────

    /**
     * Type {@code text} into the console's text box {@code boxId} with nothing but the player's
     * own clicks and keys: focus the box, clear whatever it holds with backspace and delete, then
     * type the text in keyboard-buffer-sized chunks that never repeat a character thrice, and read
     * the box back to prove the text landed — the typed destination is what the aim asserts below
     * stand on.
     */
    private void typeIntoBox(String boxId, String text) throws Exception {
        JsonObject box = textBlock(boxId);
        input().click(box.get("x").getAsInt() + box.get("width").getAsInt() / 2,
                box.get("y").getAsInt() + box.get("height").getAsInt() / 2, 0);
        int clears = Math.max(12, box.getAsJsonArray("lines").get(0).getAsString().length() + 4);
        for (int i = 0; i < clears; i++) {
            input().pressScreenKey(Keyboard.KEY_BACK);
        }
        for (int i = 0; i < clears; i++) {
            input().pressScreenKey(Keyboard.KEY_DELETE);
        }
        StringBuilder chunk = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int seen = 0;
            for (int j = 0; j < chunk.length(); j++) {
                if (chunk.charAt(j) == c) {
                    seen++;
                }
            }
            if (chunk.length() >= 32 || seen >= 2) {
                input().typeText(chunk.toString());
                chunk.setLength(0);
            }
            chunk.append(c);
        }
        if (chunk.length() > 0) {
            input().typeText(chunk.toString());
        }
        assertEquals("typed text must appear in focused box " + boxId, text,
                firstLine(textBlock(boxId)));
    }

    // ── windows ─────────────────────────────────────────────────────────────────

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(GIVE_SETTLE_TICKS);",
            why = "The given crystal travels as an inventory packet the client's event log records"
                    + " no line for, so no published record can close this wait. The dose is ten"
                    + " client ticks, and the hotbar read that follows names the post-window state.")
    private void advanceGiveSettleWindow() throws Exception {
        client().waitWorldTicks(GIVE_SETTLE_TICKS);
    }

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(GUI_SETTLE_TICKS);",
            why = "The screen's widget tree is built inside the open call, but the entries sync and"
                    + " the slot map arrive as container packets no event log records; the dose is"
                    + " twenty client ticks of open time before the first screen and slot reads.")
    private void advanceGuiSettleWindow() throws Exception {
        client().waitWorldTicks(GUI_SETTLE_TICKS);
    }

    @Wait(shape = Wait.Shape.EXPERIMENT, at = "client().waitWorldTicks(DOSSIER_WINDOW_TICKS);",
            why = "The dossier card and the forecast snapshot arrive as machine packets the client's"
                    + " event log records no line for, so no published record can close this wait."
                    + " The dose is forty client ticks of open time, and the assertion that follows"
                    + " names the post-window read, never the timing.")
    private void advanceDossierWindow() throws Exception {
        client().waitWorldTicks(DOSSIER_WINDOW_TICKS);
    }

    // ── the event logs and the server's read, in their roles ────────────────────

    private Events serverEvents() {
        return new Events(c -> read(c).raw(),
                GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks),
                evictionReports());
    }

    private Events clientEvents() {
        return ClientEvents.of(client(),
                GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks),
                evictionReports());
    }

    /** A server command that OBSERVES, sent in its role. */
    private Reply read(String command) throws Exception {
        return Reply.answering(command, server().read(command));
    }

    // ── small readers ───────────────────────────────────────────────────────────

    /** The console's star map, off the open screen's own button report. */
    private JsonObject navMap() throws Exception {
        JsonObject rb = client().reportButtons();
        JsonObject map = rb.getAsJsonObject("navMap");
        assertNotNull("report_buttons on the open console must carry its map object: " + rb, map);
        return map;
    }

    /** The text widget the console's button report carries under {@code id}. */
    private JsonObject textBlock(String id) throws Exception {
        JsonObject rb = client().reportButtons();
        JsonObject found = null;
        for (JsonElement element : rb.getAsJsonArray("textBlocks")) {
            JsonObject block = element.getAsJsonObject();
            if (id.equals(block.get("id").getAsString())) {
                found = block;
                break;
            }
        }
        assertNotNull("textBlocks must contain widget " + id + ": " + rb, found);
        return found;
    }

    /** The button widget the console's button report carries under {@code tag}. */
    private JsonObject buttonByTag(int tag) throws Exception {
        JsonObject rb = client().reportButtons();
        JsonObject found = null;
        for (JsonElement element : rb.getAsJsonArray("buttons")) {
            JsonObject button = element.getAsJsonObject();
            if (button.has("tag") && button.get("tag").getAsInt() == tag) {
                found = button;
                break;
            }
        }
        assertNotNull("buttons must contain widget tag " + tag + ": " + rb, found);
        return found;
    }

    /** The slot at container window index {@code index}, or {@code null} when the report holds none. */
    private static JsonObject windowSlot(JsonObject reportSlots, int index) {
        if (reportSlots == null || !reportSlots.has("slots")) {
            return null;
        }
        for (JsonElement element : reportSlots.getAsJsonArray("slots")) {
            JsonObject slot = element.getAsJsonObject();
            if (slot.has("slot") && slot.get("slot").getAsInt() == index) {
                return slot;
            }
        }
        return null;
    }

    /** The console's own status, parsed off the probe's reply. */
    private JsonObject navStatusAt(int dim, int x, int y, int z) throws Exception {
        return parse(read("stellurgytest nav status " + dim + " " + x + " " + y + " " + z).raw());
    }

    /** A JSON object out of a raw reply or record string. */
    private static JsonObject parse(String raw) {
        return new JsonParser().parse(raw).getAsJsonObject();
    }

    /** The first line a text widget shows. */
    private static String firstLine(JsonObject textBlock) {
        return textBlock.getAsJsonArray("lines").get(0).getAsString();
    }

    /** The client's own naming of the screen it holds, or {@code ""} when it holds none. */
    private static String screenOf(JsonObject state) {
        return state != null && state.has("screen") ? state.get("screen").getAsString() : "";
    }

    /** Whether a slot report names {@code item}, in the registry-name case the reply carries. */
    private static boolean itemMatches(JsonObject slot, String item) {
        return slot != null && slot.has("item") && slot.get("item").isJsonPrimitive()
                && item.equalsIgnoreCase(slot.get("item").getAsString());
    }
}
