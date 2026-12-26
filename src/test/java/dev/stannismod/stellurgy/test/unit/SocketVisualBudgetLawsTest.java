package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.MachineVisualSpec;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.client.render.socket.SocketVisualBudget;
import dev.stannismod.stellurgy.client.render.socket.VisualSpecCodec;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.readRes;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] law INV-CLR-54 (full assembled pilot triangle budget and footprint). Pure OBJ/JSON text
 * and budget rules only; actual per-frame draw cost on the client is outside [SYS] text law and inside
 * the H-M1 client group gate.
 */
public class SocketVisualBudgetLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Test
    @Pins("INV-CLR-54")
    @RedWitness(member = "SocketVisualBudget#chassisTriangles", verdict = "V_CLEAN_BUDGET_ORACLE",
            note = "changed fan triangulation term in chassisTriangles from tokens.length - 3 to tokens.length - 2", fails = "V_CLEAN_BUDGET_ORACLE", on = "2026-12-25")
    public void cleanBudgetFanFormulaAndExactBoundary() {
        List<String> failed = new ArrayList<String>();
        boolean ok = true;
        try {
            List<PartDescriptor> parts = VisualSpecCodec.parseSocketFragment(readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json")).getParts();
            String[] chassisPaths = {
                    "assets/stellurgy/models/cuttingmachine.obj",
                    "assets/stellurgy/models/lathe.obj",
                    "assets/stellurgy/models/precisionassembler.obj"
            };
            String[] visualFiles = {"cuttingmachine.json", "lathe.json", "precisionassemblingmachine.json"};
            int[][] dims = {{3, 1, 2}, {4, 2, 1}, {4, 3, 3}};
            int[] expectedTotals = {1592, 654, 1452};

            for (int i = 0; i < 3; i++) {
                String chassisObj = readRes(chassisPaths[i]);
                MachineVisualSpec spec = VisualSpecCodec.parseMachineVisualSpec(
                        readRes("assets/stellurgy/machine_visuals/" + visualFiles[i]));

                // Independent fan triangulation oracle (n - 2 per f face from raw text lines).
                int oracleChassis = 0;
                for (String line : chassisObj.split("\\r?\\n")) {
                    String s = line.trim();
                    if (s.isEmpty() || s.startsWith("#")) {
                        continue;
                    }
                    String[] tokens = s.split("\\s+");
                    if ("f".equals(tokens[0]) && tokens.length >= 4) {
                        oracleChassis += tokens.length - 3;
                    }
                }
                // Independent per-socket max compatible motor descriptor triangles oracle.
                int oracleMotors = 0;
                for (SocketSpec sock : spec.getSockets()) {
                    int best = 0;
                    for (PartDescriptor d : parts) {
                        boolean compatible = "motor".equals(d.getRole())
                                && sock.getAcceptsVisualRoles().contains("motor")
                                && sock.getAcceptsVisualRoles().contains(d.getRole())
                                && d.getSizeClass() == sock.getSizeClass();
                        if (compatible && d.getExpectedTriangles() > best) {
                            best = d.getExpectedTriangles();
                        }
                    }
                    oracleMotors += best;
                }
                int oracleTotal = oracleChassis + oracleMotors;
                if (oracleTotal != expectedTotals[i]) {
                    ok = false;
                }
                if (SocketVisualBudget.worstCaseAssemblyTriangles(chassisObj, spec, parts) != oracleTotal
                        || SocketVisualBudget.chassisTriangles(chassisObj) != oracleChassis
                        || oracleTotal > 1600) {
                    ok = false;
                }
                if (!SocketVisualBudget.budgetProblems(chassisObj, spec, parts,
                        dims[i][0], dims[i][1], dims[i][2]).isEmpty()) {
                    ok = false;
                }
            }

            // Fan formula on explicit quad and pentagon faces: n - 2 -> 2 and 3.
            String fanObj = "o Q\n# comment f 1 2 3 4\nv 0 0 0\nf 1 2 3 4\nf 1 2 3 4 1\nf 1 2 3\n";
            if (SocketVisualBudget.chassisTriangles(fanObj) != (2 + 3 + 1)) {
                ok = false;
            }

            // Exact boundary: total == 1600 and maxDim == 8 accepted (cutting base 1400 + 8 tris + 192 = 1600).
            String cutObj = readRes(chassisPaths[0]);
            MachineVisualSpec cutSpec = VisualSpecCodec.parseMachineVisualSpec(
                    readRes("assets/stellurgy/machine_visuals/cuttingmachine.json"));
            StringBuilder exact = new StringBuilder(cutObj);
            for (int i = 0; i < 4; i++) {
                exact.append("\nf 1 2 3 4"); // 4 quads -> 8 fan tris -> 1400 + 8 + 192 = 1600
            }
            if (SocketVisualBudget.worstCaseAssemblyTriangles(exact.toString(), cutSpec, parts) != 1600
                    || !SocketVisualBudget.budgetProblems(exact.toString(), cutSpec, parts, 8, 8, 8).isEmpty()) {
                ok = false;
            }
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) {
            failed.add("V_CLEAN_BUDGET_ORACLE");
        }
        assertTrue("INV-CLR-54 clean budget failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-54")
    @RedWitness(member = "SocketVisualBudget#budgetProblems", verdict = "V_TRI_CAP_ORACLE",
            note = "relaxed assembly triangle cap in budgetProblems from total > 1600 to total > 16000", fails = "V_TRI_CAP_ORACLE", on = "2026-12-25")
    @RedWitness(member = "SocketVisualBudget#budgetProblems", verdict = "V_FOOTPRINT_CAP_ORACLE",
            note = "relaxed template max dimension cap in budgetProblems from maxDim > 8 to maxDim > 80", fails = "V_FOOTPRINT_CAP_ORACLE", on = "2026-12-25")
    public void overBudgetAndOversizedFootprintRejected() {
        List<String> failed = new ArrayList<String>();
        boolean triCapOk = true;
        boolean footprintOk = true;
        try {
            List<PartDescriptor> parts = VisualSpecCodec.parseSocketFragment(readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json")).getParts();
            String cutObj = readRes("assets/stellurgy/models/cuttingmachine.obj");
            MachineVisualSpec cutSpec = VisualSpecCodec.parseMachineVisualSpec(
                    readRes("assets/stellurgy/machine_visuals/cuttingmachine.json"));

            // Over by exactly one triangle: 1600 + 1 = 1601 -> rejected.
            StringBuilder overOne = new StringBuilder(cutObj);
            for (int i = 0; i < 4; i++) {
                overOne.append("\nf 1 2 3 4");
            }
            overOne.append("\nf 1 2 3");
            if (SocketVisualBudget.worstCaseAssemblyTriangles(overOne.toString(), cutSpec, parts) != 1601
                    || SocketVisualBudget.budgetProblems(overOne.toString(), cutSpec, parts, 3, 1, 2).isEmpty()) {
                triCapOk = false;
            }

            // Heavily over-budget chassis: +60 quads = +120 tris -> 1712 total.
            StringBuilder heavyChassis = new StringBuilder(cutObj);
            for (int i = 0; i < 60; i++) {
                heavyChassis.append("\nf 1 2 3 4");
            }
            if (SocketVisualBudget.budgetProblems(heavyChassis.toString(), cutSpec, parts, 3, 1, 2).isEmpty()) {
                triCapOk = false;
            }

            // Heavy compatible motor descriptor (expectedTriangles = 500 -> cutting 1400 + 500 = 1900) rejected.
            List<PartDescriptor> heavyMotorParts = new ArrayList<PartDescriptor>(parts);
            heavyMotorParts.add(new PartDescriptor("test:heavy_motor", Arrays.asList("facing=north"),
                    "motor", "V3", "CELL", "test:models/heavy_motor.obj", 500));
            if (SocketVisualBudget.budgetProblems(cutObj, cutSpec, heavyMotorParts, 3, 1, 2).isEmpty()) {
                triCapOk = false;
            }

            // Non-motor role and non-CELL sizeClass heavy descriptors are NOT compatible motors -> ignored.
            List<PartDescriptor> nonCompatibleParts = new ArrayList<PartDescriptor>(parts);
            nonCompatibleParts.add(new PartDescriptor("test:huge_pump", Arrays.asList("facing=north"),
                    "pump", "V3", "CELL", "test:models/huge_pump.obj", 5000));
            nonCompatibleParts.add(new PartDescriptor("test:run_motor", Arrays.asList("facing=north"),
                    "motor", "V3", "RUN", "test:models/run_motor.obj", 5000));
            if (!SocketVisualBudget.budgetProblems(cutObj, cutSpec, nonCompatibleParts, 3, 1, 2).isEmpty()
                    || SocketVisualBudget.worstCaseAssemblyTriangles(cutObj, cutSpec, nonCompatibleParts) != 1592) {
                triCapOk = false;
            }

            // Footprint boundary and over-limit on each axis.
            if (!SocketVisualBudget.budgetProblems(cutObj, cutSpec, parts, 8, 1, 2).isEmpty()
                    || SocketVisualBudget.budgetProblems(cutObj, cutSpec, parts, 3, 1, 9).size() == 0
                    || SocketVisualBudget.budgetProblems(cutObj, cutSpec, parts, 9, 1, 1).isEmpty()
                    || SocketVisualBudget.budgetProblems(cutObj, cutSpec, parts, 3, 9, 1).isEmpty()) {
                footprintOk = false;
            }
        } catch (RuntimeException e) {
            triCapOk = false;
            footprintOk = false;
        }
        if (!triCapOk) {
            failed.add("V_TRI_CAP_ORACLE");
        }
        if (!footprintOk) {
            failed.add("V_FOOTPRINT_CAP_ORACLE");
        }
        assertTrue("INV-CLR-54 budget rejection failures: " + distinct(failed), failed.isEmpty());
    }
}
