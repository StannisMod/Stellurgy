package dev.stannismod.stellurgy.test.client;

import dev.stannismod.stellurgy.test.Events;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.Weapons;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Variable composition of non-ticking machine banks on a real client: hyperdrive coil banks and
 * jump-capacitor cell/heat-sink banks.
 *
 * <p>Why a new shared group rather than methods of an existing client group (H-T4 lifecycle reason):
 * the bank controllers extend {@code TileShipComponent} without {@code ITickable}, so unlike the
 * ticking {@code TileTurret.update} assembly walk they publish from server-side coalesced dirty-seed
 * floods at world tick end plus chunk watch and initial bank load pushes, and their legacy behaviour
 * is drawing real member cubes with no legacy segment TESR. No existing shared client group holds
 * non-ticking machine-bank variable composition ({@code WeaponClientGroupTest} holds ticking weapon
 * controllers and their fire control, and the machine GUI groups hold screens).</p>
 *
 * <p>Shared-world hygiene: each method stands on its own {@link #site()}/plot, builds on a stone
 * floor at {@code site().y - 1} and cleans every member/controller block in {@code try/finally}
 * with an air fill ABOVE that floor, leaving the bot standing on the intact stone pad. It uses no
 * config changes and no forceload tickets.</p>
 *
 * <p>What it does not see: pixel appearance or lighting quality of the composed bank models (that
 * stays a human judgement), fixed-template SocketRenderContext fixtures (a different subsystem), and
 * pure generator/budget thresholds (pinned by unit tests). Non-destructive block-id equalities are
 * preservation preconditions accompanying the witnessed wire-handoff, cube-suppression, draw-bank
 * delegation and budget-cap decisions.</p>
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class VariableBankCompositionClientGroupTest extends AbstractSharedClientTest {

    @Override
    protected String subsystem() {
        return "hyperdrive";
    }

    /**
     * INV-VC-13 wiring region: a 2-coil connected hyperdrive group (coils first, controller last so
     * no partial bank notice precedes the full two-coil build) activates from server dirty-seed push,
     * then one fill grows the member set to an exact 12-coil 2x2x3 box whose detail instances alone
     * (12 * 148 = 1776) exceed 1600 inside max dimension 3. Pure band/id refusals stay in unit laws.
     */
    @Test
    @Pins("INV-VC-13")
    @RedWitness(verdict = "hyperdrive wire notice hash handoff", member = "PacketCompositionRevision#write",
            note = "wrote hash + 1L instead of hash in PacketCompositionRevision.write for hyperdrive bank notice",
            fails = "hyperdrive server hash vs client wire notice hash", on = "2026-12-26")
    @RedWitness(verdict = "hyperdrive member coil suppression",
            member = "CompositionRenderSuppression#shouldSuppress",
            note = "made shouldSuppress return false unconditionally while hyperdrive coil bank active",
            fails = "member coil suppressed while bank active", on = "2026-12-26")
    @RedWitness(verdict = "hyperdrive bank draw delegation", member = "VariableCompositionWorldPart#drawBank",
            note = "returned !host.gate.isActive() at end of drawBank so an active bank drew lists yet reported composed branch not drawn",
            fails = "hyperdrive composed draw while active", on = "2026-12-26")
    @RedWitness(verdict = "hyperdrive assembly budget cap", member = "VariableBudget#evaluate",
            note = "replaced applicableCap comparison with fixed total > 100000 in VariableBudget.evaluate so 12-coil box passed budget",
            fails = "over-budget hyperdrive expansion must be refused", on = "2026-12-26")
    public void hyperdriveCoilsComposeAndOverBudgetCoilBoxFallsBackAtomically() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int x = site().x, y = site().y, z = site().z, dim = plot().dim;

        try {
            fillBankAir(dim, x - 10, y, z - 10, x + 14, y + 8, z + 14, "initial hyperdrive air");
            fillBankStoneFloor(dim, x - 8, z - 8, x + 8, z + 8, y - 1);

            int standDz = (z & 15) >= 8 ? -6 : 6;
            double standX = x + 0.5D, standZ = z + standDz + 0.5D;
            float[] look = bankLookAngles(standX, y, standZ, x + 0.5D, y + 1.5D, z + 0.5D);
            standOnFloorTheClientHolds(standX, y, standZ, look[0], look[1],
                    "stand beside hyperdrive bank with controller in view");
            assertTrue("client holds controller chunk non-empty before bank placement",
                    !bot().blockState(x, y, z).get("chunkEmpty").getAsBoolean());

            placeBankBlock("stellurgy:hyperdrivecoil", x + 1, y, z);
            placeBankBlock("stellurgy:hyperdrivecoil", x + 2, y, z);

            long cMark = client.mark(), sMark = server.mark();
            placeBankBlock("stellurgy:hyperdrivegenerator", x, y, z);

            String pubRec = server.awaitRecordWithFields(sMark, "var_vc_server_pub",
                    "hyperdrive server never published a notice for the two-coil group",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z));
            String pubRev = Events.text(pubRec, "revision");
            String pubHash = Events.text(pubRec, "hash");

            String noticeRec = client.awaitRecordWithFields(cMark, "var_vc_notice",
                    "client never received the hyperdrive notice at published revision",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z), "noticeRev", pubRev);
            Events.assertInstrumentRan(server.since(sMark, "var_vc_server_pub"),
                    "var_vc_server_pub_trace", "bank server notice dispatch ran");
            Events.assertInstrumentRan(client.since(cMark, "var_vc_notice"),
                    "var_vc_notice_trace", "bank client notice intake ran");
            assertEquals("hyperdrive server hash vs client wire notice hash", pubHash,
                    Events.text(noticeRec, "noticeHash"));

            String initBake = client.awaitRecordWithFields(seqOfBank(noticeRec) + 1L, "var_vc_bake",
                    "hyperdrive client never baked for the initial two-coil notice revision",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z), "revision", pubRev);
            Events.assertInstrumentRan(client.since(cMark, "var_vc_bake"),
                    "var_vc_bake_trace", "hyperdrive bake recorder executed");
            assertEquals("initial hyperdrive bake must apply", "true",
                    Events.text(initBake, "applied"));
            assertEquals("initial hyperdrive bake reason OK", "OK", Events.text(initBake, "reason"));
            assertEquals("initial hyperdrive bake hash matches notice hash", pubHash,
                    Events.text(initBake, "hash"));
            assertEquals("initial hyperdrive member count", 2L,
                    (long) Events.number(initBake, "members"));

            String initCube = bankCubeGateSince(client, seqOfBank(initBake) + 1L, x + 1, y, z,
                    "active member coil suppression after initial hyperdrive bake");
            Events.assertInstrumentRan(client.since(cMark, "var_vc_cube_gate"),
                    "var_vc_cube_gate_trace", "bank cube gate recorder executed");
            assertEquals("member coil suppressed while bank active", "true",
                    Events.text(initCube, "suppressed"));

            String initDraw = client.awaitRecordWithFields(seqOfBank(initBake) + 1L,
                    "var_vc_bank_draw", "hyperdrive bank TESR never recorded a composed draw",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z));
            Events.assertInstrumentRan(client.since(cMark, "var_vc_bank_draw"),
                    "var_vc_bank_draw_trace", "hyperdrive bank draw recorder executed");
            assertEquals("hyperdrive composed draw while active", "true",
                    Events.text(initDraw, "drawn"));

            long isoMark = client.mark();
            placeBankBlock("stellurgy:hyperdrivecoil", x + 9, y, z + 9);
            String isoCube = bankCubeGateSince(client, isoMark, x + 9, y, z + 9,
                    "isolated unconnected hyperdrive coil suppression decision");
            assertEquals("isolated unconnected hyperdrive coil not suppressed", "false",
                    Events.text(isoCube, "suppressed"));

            assertEquals("initial member coil real server block unchanged", "stellurgy:hyperdrivecoil",
                    bankBlockIdAtServer(dim, x + 1, y, z));
            assertEquals("initial member coil real client block unchanged",
                    "stellurgy:hyperdrivecoil",
                    bot().blockState(x + 1, y, z).get("block").getAsString());

            long expMark = client.mark();
            arrange("stellurgytest fill " + dim + " " + (x + 1) + " " + y + " " + z + " "
                    + (x + 2) + " " + (y + 1) + " " + (z + 2) + " stellurgy:hyperdrivecoil")
                    .requireOk("expand hyperdrive bank to twelve-coil 2x2x3 box in one fill");

            String expBake = client.awaitRecordWithFields(expMark, "var_vc_bake",
                    "hyperdrive client never recorded a bake after twelve-coil expansion",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z));
            assertEquals("over-budget hyperdrive expansion must be refused", "false",
                    Events.text(expBake, "applied"));
            assertEquals("hyperdrive refusal reason code", "ASSEMBLY_BUDGET_EXCEEDED",
                    Events.text(expBake, "reason"));

            String fbDraw = client.awaitRecordWithFields(seqOfBank(expBake) + 1L,
                    "var_vc_bank_draw", "hyperdrive bank TESR never returned to undrawn after refusal",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z));
            assertEquals("hyperdrive bank draw falls back to real cubes", "false",
                    Events.text(fbDraw, "drawn"));

            String fbCube = bankCubeGateSince(client, seqOfBank(expBake) + 1L, x + 1, y, z,
                    "member coil cube gate after hyperdrive budget refusal");
            assertEquals("member coil cube drawn again after refusal", "false",
                    Events.text(fbCube, "suppressed"));

            for (int dx = 1; dx <= 2; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = 0; dz <= 2; dz++) {
                        assertEquals("all twelve real coils stay on server", "stellurgy:hyperdrivecoil",
                                bankBlockIdAtServer(dim, x + dx, y + dy, z + dz));
                        assertEquals("all twelve real coils stay on client",
                                "stellurgy:hyperdrivecoil",
                                bot().blockState(x + dx, y + dy, z + dz).get("block").getAsString());
                    }
                }
            }
        } finally {
            fillBankAir(dim, x - 10, y, z - 10, x + 14, y + 8, z + 14,
                    "finally cleanup of hyperdrive bank blocks");
        }
    }

    /**
     * INV-VC-14 wiring region: a connected mix of two jumpcapacitorcell and one jumpheatsink
     * (members first, controller last) activates with matching wire/bake hash, then one fill
     * overwrites its footprint into an exact 3x3 layer of nine jumpcapacitorcell blocks
     * (9 * 192 = 1728 detail triangles, zero run triangles, max dimension 3). Non-budget refusals
     * are pinned by unit validator laws.
     */
    @Test
    @Pins("INV-VC-14")
    @RedWitness(verdict = "capacitor wire notice hash handoff", member = "PacketCompositionRevision#write",
            note = "wrote hash + 1L instead of hash in PacketCompositionRevision.write for jump capacitor notice",
            fails = "capacitor server hash vs client wire notice hash", on = "2026-12-26")
    @RedWitness(verdict = "jump capacitor member cell suppression",
            member = "CompositionRenderSuppression#shouldSuppress",
            note = "made shouldSuppress return false unconditionally while jump capacitor bank active",
            fails = "member capacitor cell suppressed while bank active", on = "2026-12-26")
    @RedWitness(verdict = "capacitor bank draw delegation", member = "VariableCompositionWorldPart#drawBank",
            note = "returned !host.gate.isActive() at end of drawBank so active jump capacitor bank reported composed branch not drawn",
            fails = "capacitor composed draw while active", on = "2026-12-26")
    @RedWitness(verdict = "capacitor detail budget sum", member = "VariableBudget#evaluate",
            note = "skipped detailTriangles sum in VariableBudget.evaluate so 9-cell 1728-triangle detail layer fell under cap",
            fails = "over-budget capacitor layer must be refused", on = "2026-12-26")
    public void jumpCapacitorCellsComposeAndNineCellLayerFallsBackAtomically() throws Exception {
        Events server = serverEvents();
        Events client = clientEvents();
        int x = site().x, y = site().y, z = site().z, dim = plot().dim;

        try {
            fillBankAir(dim, x - 10, y, z - 10, x + 14, y + 8, z + 14, "initial capacitor air");
            fillBankStoneFloor(dim, x - 8, z - 8, x + 8, z + 8, y - 1);

            int standDz = (z & 15) >= 8 ? -6 : 6;
            double standX = x + 0.5D, standZ = z + standDz + 0.5D;
            float[] look = bankLookAngles(standX, y, standZ, x + 0.5D, y + 1.5D, z + 0.5D);
            standOnFloorTheClientHolds(standX, y, standZ, look[0], look[1],
                    "stand beside jump capacitor bank with controller in view");
            assertTrue("client holds capacitor controller chunk non-empty before placement",
                    !bot().blockState(x, y, z).get("chunkEmpty").getAsBoolean());

            placeBankBlock("stellurgy:jumpcapacitorcell", x + 1, y, z);
            placeBankBlock("stellurgy:jumpcapacitorcell", x + 2, y, z);
            placeBankBlock("stellurgy:jumpheatsink", x + 1, y, z + 1);

            long cMark = client.mark(), sMark = server.mark();
            placeBankBlock("stellurgy:jumpcapacitor", x, y, z);

            String pubRec = server.awaitRecordWithFields(sMark, "var_vc_server_pub",
                    "jump capacitor server never published a notice for the initial mix",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z));
            String pubRev = Events.text(pubRec, "revision");
            String pubHash = Events.text(pubRec, "hash");

            String noticeRec = client.awaitRecordWithFields(cMark, "var_vc_notice",
                    "client never received the capacitor notice at published revision",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z), "noticeRev", pubRev);
            Events.assertInstrumentRan(server.since(sMark, "var_vc_server_pub"),
                    "var_vc_server_pub_trace", "capacitor server notice dispatch ran");
            Events.assertInstrumentRan(client.since(cMark, "var_vc_notice"),
                    "var_vc_notice_trace", "capacitor client notice intake ran");
            assertEquals("capacitor server hash vs client wire notice hash", pubHash,
                    Events.text(noticeRec, "noticeHash"));

            String initBake = client.awaitRecordWithFields(seqOfBank(noticeRec) + 1L, "var_vc_bake",
                    "capacitor client never baked for the initial notice revision",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z), "revision", pubRev);
            Events.assertInstrumentRan(client.since(cMark, "var_vc_bake"),
                    "var_vc_bake_trace", "capacitor bake recorder executed");
            assertEquals("initial capacitor bake must apply", "true",
                    Events.text(initBake, "applied"));
            assertEquals("initial capacitor bake reason OK", "OK", Events.text(initBake, "reason"));
            assertEquals("initial capacitor bake hash matches notice hash", pubHash,
                    Events.text(initBake, "hash"));
            assertEquals("initial capacitor member count", 3L,
                    (long) Events.number(initBake, "members"));

            String initCube = bankCubeGateSince(client, seqOfBank(initBake) + 1L, x + 1, y, z,
                    "active capacitor cell suppression after initial bake");
            Events.assertInstrumentRan(client.since(cMark, "var_vc_cube_gate"),
                    "var_vc_cube_gate_trace", "capacitor cube gate recorder executed");
            assertEquals("member capacitor cell suppressed while bank active", "true",
                    Events.text(initCube, "suppressed"));

            String initDraw = client.awaitRecordWithFields(seqOfBank(initBake) + 1L,
                    "var_vc_bank_draw", "capacitor bank TESR never recorded a composed draw",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z));
            Events.assertInstrumentRan(client.since(cMark, "var_vc_bank_draw"),
                    "var_vc_bank_draw_trace", "capacitor bank draw recorder executed");
            assertEquals("capacitor composed draw while active", "true",
                    Events.text(initDraw, "drawn"));

            long isoMark = client.mark();
            placeBankBlock("stellurgy:jumpcapacitorcell", x - 8, y, z - 8);
            String isoCube = bankCubeGateSince(client, isoMark, x - 8, y, z - 8,
                    "isolated unconnected jumpcapacitorcell suppression decision");
            assertEquals("isolated unconnected capacitor cell not suppressed", "false",
                    Events.text(isoCube, "suppressed"));

            assertEquals("initial cell real server block unchanged", "stellurgy:jumpcapacitorcell",
                    bankBlockIdAtServer(dim, x + 1, y, z));
            assertEquals("initial cell real client block unchanged", "stellurgy:jumpcapacitorcell",
                    bot().blockState(x + 1, y, z).get("block").getAsString());

            long expMark = client.mark();
            arrange("stellurgytest fill " + dim + " " + (x + 1) + " " + y + " " + z + " "
                    + (x + 3) + " " + y + " " + (z + 2) + " stellurgy:jumpcapacitorcell")
                    .requireOk("expand jump capacitor bank to nine-cell 3x3 layer in one fill");

            String expBake = client.awaitRecordWithFields(expMark, "var_vc_bake",
                    "capacitor client never recorded a bake after nine-cell expansion",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z));
            assertEquals("over-budget capacitor layer must be refused", "false",
                    Events.text(expBake, "applied"));
            assertEquals("capacitor refusal reason code", "ASSEMBLY_BUDGET_EXCEEDED",
                    Events.text(expBake, "reason"));

            String fbDraw = client.awaitRecordWithFields(seqOfBank(expBake) + 1L,
                    "var_vc_bank_draw", "capacitor bank TESR never returned to undrawn after refusal",
                    Weapons.SUBJECT_TICKS, "x", String.valueOf(x), "y", String.valueOf(y),
                    "z", String.valueOf(z));
            assertEquals("capacitor bank draw falls back to real cubes", "false",
                    Events.text(fbDraw, "drawn"));

            String fbCube = bankCubeGateSince(client, seqOfBank(expBake) + 1L, x + 3, y, z + 2,
                    "member capacitor cell cube gate after budget refusal");
            assertEquals("member capacitor cell cube drawn again after refusal", "false",
                    Events.text(fbCube, "suppressed"));

            for (int dx = 1; dx <= 3; dx++) {
                for (int dz = 0; dz <= 2; dz++) {
                    assertEquals("all nine cells stay on server", "stellurgy:jumpcapacitorcell",
                            bankBlockIdAtServer(dim, x + dx, y, z + dz));
                    assertEquals("all nine cells stay on client", "stellurgy:jumpcapacitorcell",
                            bot().blockState(x + dx, y, z + dz).get("block").getAsString());
                }
            }
        } finally {
            fillBankAir(dim, x - 10, y, z - 10, x + 14, y + 8, z + 14,
                    "finally cleanup of jump capacitor bank blocks");
        }
    }

    private void fillBankAir(int dim, int x1, int y1, int z1, int x2, int y2, int z2, String what)
            throws Exception {
        arrange("stellurgytest fill " + dim + " " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2
                + " " + z2 + " minecraft:air").requireOk(what);
    }

    private void fillBankStoneFloor(int dim, int x1, int z1, int x2, int z2, int floorY)
            throws Exception {
        arrange("stellurgytest fill " + dim + " " + x1 + " " + floorY + " " + z1 + " " + x2 + " "
                + floorY + " " + z2 + " minecraft:stone").requireOk("lay bank standing floor");
    }

    private void placeBankBlock(String block, int x, int y, int z) throws Exception {
        Reply placed = arrange("stellurgytest place " + plot().dim + " " + x + " " + y + " " + z
                + " " + block);
        assertTrue("failed to place " + block + " at " + x + "," + y + "," + z,
                placed.bool("placed"));
    }

    private String bankBlockIdAtServer(int dim, int x, int y, int z) throws Exception {
        return read("stellurgytest block at " + dim + " " + x + " " + y + " " + z).text("block");
    }

    private String bankCubeGateSince(Events client, long mark, int cx, int cy, int cz, String what)
            throws Exception {
        return client.awaitRecordWithFields(mark, "var_vc_cube_gate", what, Weapons.SUBJECT_TICKS,
                "x", String.valueOf(cx), "y", String.valueOf(cy), "z", String.valueOf(cz));
    }

    private long seqOfBank(String record) {
        return (long) Events.number(record, "seq");
    }

    private float[] bankLookAngles(double standX, double standY, double standZ,
                                   double tx, double ty, double tz) {
        double eyeY = standY + 1.62D;
        double dx = tx - standX, dy = ty - eyeY, dz = tz - standZ;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) (-Math.toDegrees(
                Math.asin(dy / Math.sqrt(dx * dx + dy * dy + dz * dz))));
        return new float[]{yaw, pitch};
    }
}
