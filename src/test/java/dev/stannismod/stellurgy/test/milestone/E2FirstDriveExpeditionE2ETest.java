package dev.stannismod.stellurgy.test.milestone;

import com.github.stannismod.forge.testing.junit.AbstractPlayerE2ETest;
import com.github.stannismod.forge.testing.junit.PlayerStart;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.ArrangementFailure;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.NewPath;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

/**
 * The drive half of the expedition, walked the way a player walks it, under the e2e gate's own law:
 * nothing is built, given or arranged once his first input reaches the client, and after that every
 * act is his own keyboard and mouse.
 *
 * <p><b>Before his first input (the gate's BUILD window).</b> His home base is laid around him on a
 * flat iron floor: a drive-less craft loose on its launchpad — pad, structure tower, north-facing
 * rocket builder with three coal generators (its scan asks a hundred FE a tick and one generator
 * makes forty), two monopropellant engines and a five-by-five iron deck — with the tank cells and
 * the whole drive bay left EMPTY for his own hands. North of the pad stands a working crafting
 * site: a planet analyser, a precision assembler, and the navigation console touching the
 * assembler's controller, each machine's power plug fed by three coal generators of its own. His
 * start inventory holds his expedition's equipment — the handed raw-series stick (real record
 * format, no coefficients), a blank memory crystal, a filled space chest, coal for the generators,
 * and eight full hydrazine tanks stamped by the tank block's own drop-path encoder: the propellant
 * his start hands him, to place into the scan volume himself.</p>
 *
 * <p><b>His walk.</b> He docks the stick and the blank crystal through the analyser's screen and
 * presses Reduce, carrying home the crystal that holds both derived couplings. He crafts the drive
 * family through the assembler's screens — refused while no satisfying crystal stands in the
 * console, admitted once one does — and places the flight computer, the pilot seat and the drive
 * bay into the scan volume with his own hands, loads the tanks he was handed, and presses Scan then
 * Build. He charges the drive bank from coal, arms the navigation computer at its own screen,
 * boards, climbs to the orbit line on his own engines, and commits his first jump at the line.</p>
 *
 * <p><b>This class walks LEG 1 only so far</b> — the pre-walk arrangement and the handed start,
 * asserted on the arranging verbs' own replies and on his client-synced inventory. The later legs
 * extend the one test method as their slices land; nothing of them is walked yet.</p>
 */
@NewPath("from a handed raw gradiometer series, a blank crystal and a drive-less craft, through the"
        + " analyser's screens and the evidence-gated assembler crafts, to his first own jump")
public class E2FirstDriveExpeditionE2ETest extends AbstractPlayerE2ETest {

    // ---- The home world, and the blocks the base is laid from ----------------------------------

    private static final int HOME = 0;
    private static final String AIR = "minecraft:air";
    private static final String IRON = "minecraft:iron_block";
    private static final String LAUNCHPAD = "stellurgy:launchpad";
    private static final String TOWER = "stellurgy:structureTower";
    private static final String BUILDER = "stellurgy:rocketBuilder";
    private static final String ENGINE = "stellurgy:advRocketmotor";
    private static final String GENERATOR = "libvulpes:coalGenerator";
    private static final String CONSOLE = "stellurgy:navigationComputer";
    /** RotatableBlock's own meta for a NORTH front: EnumFacing's index for NORTH. */
    private static final int META_NORTH = 2;

    // ---- The handed start ----------------------------------------------------------------------

    private static final String COAL_ITEM = "minecraft:coal";
    private static final String CRYSTAL_ITEM = "stellurgy:memorycrystal";
    private static final String STICK_ITEM = "stellurgy:dataunit";
    private static final String CHEST_ITEM = "stellurgy:spacechestplate";
    private static final String TANK_ITEM = "stellurgy:fueltank";
    private static final String HYDRAZINE = "hydrazine";
    private static final int COAL_HANDED = 128;
    private static final int TANKS_HANDED = 8;
    /** The monopropellant fuel tank's own capacity, in millibuckets per tank block. */
    private static final int TANK_CAPACITY_MB = 10000;
    private static final int INVENTORY_SETTLE_TICKS = 20;

    // ---- The record the expedition hands him ---------------------------------------------------

    /**
     * The universe calibration's own gravitational response coupling A_g, in m2 s2: the coefficient
     * the handed series encodes and his reduction must derive. Baked as a literal because an e2e
     * reaches production only through the server's commands — a retune shows up as his reduction or
     * the evidence gate refusing the record, never as a silent pass.
     */
    private static final double COUPLING_A_G = 7.4e20d;
    /** The electromagnetic response coupling A_e, in m2 s-2 T-2, baked for the same reason. */
    private static final double COUPLING_A_E = 1.9e17d;
    /** The regressor step the campaign's gradiometer placements span on X_g, in s-4 m-2. */
    private static final double REGRESSOR_X_G_STEP = 1.357e-33d;
    /** The regressor step the campaign's placements span on X_e, in T2 m-2. */
    private static final double REGRESSOR_X_E_STEP = 5.25e-30d;
    /** The systematic floor shared by every cell of the campaign, in s-2. */
    private static final double SYSTEMATIC_FLOOR = 2.5e-13d;
    /** The random part of one reading's stated uncertainty, in s-2. */
    private static final double RANDOM_PART = 5e-14d;
    /** The law's own intercept, in s-2. */
    private static final double INTERCEPT = 1e-12d;
    /** The classical axial tide each reading carries beside its value, in s-2. */
    private static final double CLASSICAL_AXIAL_TIDE = 2e-12d;
    private static final int SERIES_ROWS = 8;

    // The record's own vocabulary: the quantity a gradiometer reads and the conditions the
    // reduction needs to split the two couplings apart. Baked for the same reason as the couplings.
    private static final String QUANTITY_KEY = "gravityGradient";
    private static final String QUANTITY_UNIT = "s^-2";
    private static final String CONDITION_X_G = "X_g";
    private static final String UNIT_X_G = "s^-4 m^-2";
    private static final String CONDITION_X_E = "X_e";
    private static final String UNIT_X_E = "T^2 m^-2";
    private static final String CONDITION_FLOOR = "systematicFloor";
    private static final String CONDITION_AXIAL = "classicalAxialTidal";
    private static final String UNIT_GRADIENT = "s^-2";

    /**
     * The player's start: the game as it ships. The physics is never granted — fuel is required,
     * the home world's orbit line is where its planet file states it, and nothing is configured
     * around his convenience. Only the expedition's procurement is handed, before his walk, as the
     * start equipment the class document names.
     */
    @Override
    protected PlayerStart playerStart() {
        return PlayerStart.asShipped();
    }

    /**
     * Contract: fails if the handed raw series does not land on his stick as eight separate series
     * entries through the carrier's own record path — MECH-MSR-01, records are real records written
     * through recordMeasurement, and the handing verb's own count is that path's answer — if the
     * handed propellant is not eight fuel tanks each full of hydrazine at the tank block's own
     * capacity under the stack key a broken tank's drop carries, or if his client-synced inventory
     * does not hold the equipment his later legs select by hand. The base itself is asserted by the
     * arranging verbs' own replies; the craft's tank cells and drive bay are laid EMPTY on purpose,
     * so that what fills them is his.
     */
    @Test
    @Pins("MECH-MSR-01")
    public void heWalksFromTheHandedRecordToHisFirstOwnJump() throws Exception {
        // ---- LEG 1: the pre-walk arrangement. No input() call may happen in this leg: the gate's
        // first input verb closes BUILD and START_ITEM for the rest of the run.
        JsonObject state = client().reportState();
        requireArranged("the client must report where the player stands before anything is built"
                        + " around him: " + state,
                isWorldReady(state) && state.has("playerX") && state.has("playerY")
                        && state.has("playerZ"));
        int fx = (int) Math.floor(state.get("playerX").getAsDouble());
        int fy = (int) Math.floor(state.get("playerY").getAsDouble() + 1e-3d) - 1;
        int fz = (int) Math.floor(state.get("playerZ").getAsDouble());

        layTheHomeBase(fx, fy, fz);
        handTheExpeditionStart();
        settleTheHandedStart();
    }

    /**
     * LEG 1's build: the clear air and flat floor, the drive-less craft, the crafting site. Every
     * block lands in the player's dimension, within the gate's reach of where he stands. The craft
     * is laid loose — the tank cells between the engines and the deck, and every drive-bay cell
     * above the deck, stay air, because those are his to place: the craft he assembles carries what
     * he crafted and carried. Every machine port carries three coal generators because the
     * hungriest consumer here asks a hundred FE a tick and one generator makes forty; the builder's
     * generator column stands above and beside it, outside the scan box, so it stays home when the
     * ship leaves.
     */
    private void layTheHomeBase(int fx, int fy, int fz) throws Exception {
        fill(fx - 3, fy + 1, fz - 15, fx + 10, fy + 25, fz + 9, AIR);
        fill(fx - 3, fy, fz - 15, fx + 10, fy, fz + 9, IRON);

        // The craft: pad, tower, builder, engines, deck. The builder faces NORTH so the pad south
        // of it is the one its scan finds; its generators sit above and to both sides, leaving the
        // north face clear — that is the face he opens.
        int bx = fx + 3, by = fy, bz = fz + 2;
        fill(bx, by, bz, bx + 5, by, bz + 5, LAUNCHPAD);
        fill(bx - 1, by, bz + 2, bx - 1, by + 7, bz + 2, TOWER);
        place(bx + 2, by + 1, bz - 1, BUILDER, META_NORTH);
        place(bx + 2, by + 2, bz - 1, GENERATOR, 0);
        place(bx + 1, by + 1, bz - 1, GENERATOR, 0);
        place(bx + 3, by + 1, bz - 1, GENERATOR, 0);
        int rocketX = bx + 3, rocketY = by + 1, rocketZ = bz + 3;
        place(rocketX - 1, rocketY, rocketZ, ENGINE, 0);
        place(rocketX + 1, rocketY, rocketZ, ENGINE, 0);
        fill(rocketX - 2, rocketY + 3, rocketZ - 2, rocketX + 2, rocketY + 3, rocketZ + 2, IRON);

        // The analyser, farthest north: its hatch row stands on the floor and its controller one
        // above. Its generators go on the power plug's own east, north and under faces — the plug's
        // position is read off the fixture's own reply, never re-derived here.
        int ax = fx + 3, ay = fy + 2, az = fz - 12;
        Reply analyser = arrange("stellurgytest fixture multiblock planet-analyser " + HOME
                + " " + ax + " " + ay + " " + az);
        requireArranged("the analyser fixture must answer and name its power plug: "
                + analyser.raw(), analyser.ok() && analyser.has("plugPos"));
        int[] plug = analyser.intArray("plugPos");
        place(plug[0] + 1, plug[1], plug[2], GENERATOR, 0);
        place(plug[0], plug[1], plug[2] - 1, GENERATOR, 0);
        place(plug[0], plug[1] - 1, plug[2], GENERATOR, 0);

        // The assembler between the pad and the analyser, and the navigation console touching its
        // controller — the knowledge network's adjacency joins console and machine into one site.
        // Its generators go on the power hatch's own west, north and under faces, the hatch's
        // position read off the fixture's own reply. The console goes down as a plain place: it is
        // a block a player can have, so the gate's own build forms carry it.
        int cx = fx + 3, cy = fy + 1, cz = fz - 6;
        Reply assembler = arrange("stellurgytest fixture machine precision-assembler-passive "
                + HOME + " " + cx + " " + cy + " " + cz);
        requireArranged("the passive assembler fixture must answer: " + assembler.raw(),
                assembler.ok());
        int[] power = firstPosition(assembler, "powerPositions");
        requireArranged("the assembler fixture must name its power hatch: " + assembler.raw(),
                power != null);
        place(power[0] - 1, power[1], power[2], GENERATOR, 0);
        place(power[0], power[1], power[2] - 1, GENERATOR, 0);
        place(power[0], power[1] - 1, power[2], GENERATOR, 0);
        place(cx + 1, cy, cz, CONSOLE, 0);
    }

    /**
     * LEG 1's hand-offs: the expedition's start equipment, before his walk begins. The plain gives
     * carry the untagged items any player could hold; the three named start-item exceptions carry
     * the ones whose state only production writes — the chest's air, the stick's records and the
     * tanks' loads — each through its own production encoder.
     */
    private void handTheExpeditionStart() throws Exception {
        // The vanilla gives answer plain text, not probe objects, so their replies carry no ok to
        // require: the settle below is their verdict, on the items his client actually holds.
        arrange("give @a " + COAL_ITEM + " 64");
        arrange("give @a " + COAL_ITEM + " 64");
        arrange("give @a " + CRYSTAL_ITEM + " 1");
        arrange("stellurgytest e2e filled-space-chest").requireOk();

        Reply stick = arrange("stellurgytest e2e handed-record-stick " + rawSeriesJson());
        requireArranged("the handed raw series must land on the stick as " + SERIES_ROWS
                        + " separate series entries through the carrier's own record path: "
                        + stick.raw(),
                stick.ok() && stick.integer("recordsGiven") == SERIES_ROWS
                        && stick.integer("measurementCount") == SERIES_ROWS);

        Reply tanks = arrange("stellurgytest e2e handed-monoprop-tanks " + HYDRAZINE + " "
                + TANKS_HANDED);
        requireArranged("the handed propellant must be " + TANKS_HANDED + " full tanks, each at the"
                        + " tank block's own capacity: " + tanks.raw(),
                tanks.ok() && tanks.integer("count") == TANKS_HANDED
                        && tanks.integer("amountPerTank") == TANK_CAPACITY_MB);
    }

    /**
     * LEG 1's settle and verdict: after a fixed window on both clocks, his client-synced inventory
     * holds every piece of the handed start — what his later legs select by hand must be what the
     * hand-offs wrote, on the layer his own client renders from.
     */
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks).ticks(INVENTORY_SETTLE_TICKS);",
            why = "vanilla inventory sync after the hand-offs and the machines' own first structure"
                    + " and network ticks run on their own clocks before the player touches a key,"
                    + " and none of them publishes a record this walk's instruments read — the"
                    + " handed equipment is read once, absolutely, out of his client-synced"
                    + " inventory after that fixed window, and his walk begins only after it")
    private void settleTheHandedStart() throws Exception {
        GameTicks.serverAndClient(server(), GameTicks.server(), client()::waitWorldTicks).ticks(INVENTORY_SETTLE_TICKS);
        JsonObject items = client().reportPlayerItems();
        requireArranged("the handed raw-series stick must be in his client-synced inventory, for his"
                + " hands to dock it: " + items, countOf(items, STICK_ITEM) == 1);
        requireArranged("the blank memory crystal must be in his client-synced inventory, for his"
                + " hands to load it: " + items, countOf(items, CRYSTAL_ITEM) == 1);
        requireArranged("the filled space chest must be in his client-synced inventory, for him to"
                + " put on where the air runs out: " + items, countOf(items, CHEST_ITEM) == 1);
        requireArranged("the coal for his generators must be in his client-synced inventory: "
                + items, countOf(items, COAL_ITEM) == COAL_HANDED);
        requireArranged("the handed propellant must be " + TANKS_HANDED + " fuel tanks in his"
                + " client-synced inventory: " + items, countOf(items, TANK_ITEM) == TANKS_HANDED);
        requireArranged("every handed tank must carry a full " + HYDRAZINE + " load under the stack"
                        + " key a broken tank's drop carries: " + items,
                fullTanksOf(items) == TANKS_HANDED);
    }

    // ---- The handed record's own bytes ---------------------------------------------------------

    /**
     * The expedition's handed record: a raw gradiometer campaign over the differential-response law
     * y = A_g X_g + A_e X_e + c — a balanced two-by-two cross of placements over both regressors,
     * two replicate readings per cell, each reading's stated uncertainty a systematic floor shared
     * by every cell plus a random part, with the floor and the classical axial tide riding beside
     * the value as the conditions the reduction needs to split the two apart. Ticks differ row to
     * row so the carrier's merge laws keep all eight readings as eight series entries instead of
     * collapsing the replicate pairs. No coefficient appears anywhere in it: the two couplings are
     * what his reduction must derive, and the values bake the universe calibration's own — a retune
     * shows up as his reduction or the evidence gate refusing the record, never as a silent pass.
     */
    private static String rawSeriesJson() {
        double uncertainty = Math.sqrt(SYSTEMATIC_FLOOR * SYSTEMATIC_FLOOR + RANDOM_PART * RANDOM_PART);
        StringBuilder json = new StringBuilder("[");
        for (int row = 0; row < SERIES_ROWS; row++) {
            // Cells of the cross in row order: (0,0) (0,0) (a,0) (a,0) (0,b) (0,b) (a,b) (a,b).
            double xg = row / 2 % 2 == 1 ? REGRESSOR_X_G_STEP : 0d;
            double xe = row / 4 == 1 ? REGRESSOR_X_E_STEP : 0d;
            double value = COUPLING_A_G * xg + COUPLING_A_E * xe + INTERCEPT;
            if (row > 0) {
                json.append(',');
            }
            json.append("{\"quantity\":\"").append(QUANTITY_KEY)
                    .append("\",\"unit\":\"").append(QUANTITY_UNIT)
                    .append("\",\"value\":").append(value)
                    .append(",\"uncertainty\":").append(uncertainty)
                    .append(",\"tick\":").append(row)
                    .append(",\"conditions\":[")
                    .append("{\"key\":\"").append(CONDITION_X_G)
                    .append("\",\"unit\":\"").append(UNIT_X_G)
                    .append("\",\"value\":").append(xg).append('}')
                    .append(",{\"key\":\"").append(CONDITION_X_E)
                    .append("\",\"unit\":\"").append(UNIT_X_E)
                    .append("\",\"value\":").append(xe).append('}')
                    .append(",{\"key\":\"").append(CONDITION_FLOOR)
                    .append("\",\"unit\":\"").append(UNIT_GRADIENT)
                    .append("\",\"value\":").append(SYSTEMATIC_FLOOR).append('}')
                    .append(",{\"key\":\"").append(CONDITION_AXIAL)
                    .append("\",\"unit\":\"").append(UNIT_GRADIENT)
                    .append("\",\"value\":").append(CLASSICAL_AXIAL_TIDE).append('}')
                    .append("]}");
        }
        return json.append(']').toString();
    }

    // ---- Small readers -------------------------------------------------------------------------

    /** A server command that SETS THE SCENE before the walk begins, sent in its role. */
    private Reply arrange(String command) throws Exception {
        return Reply.answering(command, server().arrange(command));
    }

    /** A BUILD place through the gate: one block, in his dimension, within its reach of him. */
    private void place(int x, int y, int z, String id, int meta) throws Exception {
        arrange("stellurgytest place " + HOME + " " + x + " " + y + " " + z + " " + id + " " + meta)
                .requireOk();
    }

    /** A BUILD fill through the gate: a box of one block kind at meta 0. */
    private void fill(int x1, int y1, int z1, int x2, int y2, int z2, String id) throws Exception {
        arrange("stellurgytest fill " + HOME + " " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2
                + " " + z2 + " " + id + " 0").requireOk();
    }

    /** The first position a machine fixture's reply names for a hatch kind, or null when it names none. */
    private static int[] firstPosition(Reply reply, String field) {
        int[][] positions = reply.blockPosArrayOrEmpty(field);
        return positions.length == 0 ? null : positions[0];
    }

    /** How many of the item his client-synced main inventory holds, summed over stacks. */
    private static int countOf(JsonObject items, String id) {
        int total = 0;
        JsonArray main = items.getAsJsonArray("main");
        for (int i = 0; i < main.size(); i++) {
            JsonObject stack = main.get(i).getAsJsonObject();
            if (id.equals(stack.get("id").getAsString())) {
                total += stack.get("count").getAsInt();
            }
        }
        return total;
    }

    /**
     * How many fuel tanks his client-synced main inventory holds FULL of hydrazine — each carrying
     * its whole load under the stack key a broken tank's drop carries, on the layer his own client
     * renders from, so what his hands later place is what the tank block's own encoder wrote.
     */
    private static int fullTanksOf(JsonObject items) {
        int full = 0;
        JsonArray main = items.getAsJsonArray("main");
        for (int i = 0; i < main.size(); i++) {
            JsonObject stack = main.get(i).getAsJsonObject();
            if (!TANK_ITEM.equals(stack.get("id").getAsString())) {
                continue;
            }
            JsonObject tag = stack.getAsJsonObject("tag");
            JsonObject carried = tag.has("carriedFluid")
                    ? tag.getAsJsonObject("carriedFluid") : null;
            if (carried != null && HYDRAZINE.equals(carried.get("FluidName").getAsString())
                    && carried.get("Amount").getAsInt() == TANK_CAPACITY_MB) {
                full += stack.get("count").getAsInt();
            }
        }
        return full;
    }

    private static void requireArranged(String what, boolean condition) {
        ArrangementFailure.requireArranged(what, condition);
    }

    private static boolean isWorldReady(JsonObject report) {
        return report != null && report.has("worldReady") && report.get("worldReady").getAsBoolean();
    }
}
