package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.MachineVisualSpec;
import dev.stannismod.stellurgy.client.render.socket.SizeClass;
import dev.stannismod.stellurgy.client.render.socket.SocketFrame;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.client.render.socket.SocketSpecValidator;
import dev.stannismod.stellurgy.client.render.socket.TemplateFacts;
import dev.stannismod.stellurgy.client.render.socket.VisualSpecCodec;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.util.Vector3F;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.cross;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.frontOffsets;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.horizFronts;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.readRes;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.ry;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] law INV-CLR-51 (declared sockets bound to template cells and envelope law) in client-render.
 * What this class cannot see: booted world multiblock formation and constructionRequirements block
 * allowance handoff (joint test in test/integration SocketCompositionJointsTest).
 */
public class SocketSpecValidatorLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    private interface ValidatorRun {
        List<String> run();
    }

    @Test
    @Pins("INV-CLR-51")
    @RedWitness(member = "SocketSpecValidator#validate", verdict = "V_PILOT_JSON_SPECS",
            note = "inverted cell allowance check in validate from !allowed.contains(\"motor\") to !allowed.isEmpty() refusing clean motor cells", fails = "V_PILOT_JSON_SPECS", on = "2026-12-25")
    @RedWitness(member = "TileMultiBlock#structureCellPosition", verdict = "V_CELL_ALGEBRA",
            note = "changed Y term in structureCellPosition from controllerPos.getY() - y + offset.y to controllerPos.getY() + y - offset.y", fails = "V_CELL_ALGEBRA", on = "2026-12-25")
    public void pilotJsonSpecsAndCellAlgebraMatchContract() {
        List<String> failed = new ArrayList<String>();
        String[] fileNames = {"cuttingmachine.json", "lathe.json", "precisionassemblingmachine.json"};
        String[] machineIds = {"stellurgy:cuttingmachine", "stellurgy:lathe", "stellurgy:precisionassemblingmachine"};
        int[][] dims = {{3, 1, 2}, {4, 2, 1}, {4, 3, 3}};
        int[][] offsets = {{1, 0, 0}, {0, 0, 0}, {0, 2, 0}};
        int[][][] motorCells = {
                {{0, 0, 1}},
                {{1, 0, 0}},
                {{1, 2, 2}, {2, 2, 2}}
        };
        double[][] t1s = {{-0.5, 0.0, -1.5}, {-0.5, -1.0, -2.5}, {-0.5, 0.0, -0.5}};
        double[] t0 = {0.5, 0.0, 0.5};

        boolean jsonAndValidOk = true;
        boolean boxOk = true;

        for (int p = 0; p < 3; p++) {
            MachineVisualSpec spec = null;
            try {
                spec = VisualSpecCodec.parseMachineVisualSpec(readRes("assets/stellurgy/machine_visuals/" + fileNames[p]));
            } catch (RuntimeException e) {
                jsonAndValidOk = false;
            }
            if (spec == null) {
                continue;
            }
            List<SocketSpec> socks = spec.getSockets();
            if (spec.getVersion() != 1 || !machineIds[p].equals(spec.getMachine())
                    || !"Hull".equals(spec.getChassisGroup()) || socks.size() != motorCells[p].length) {
                jsonAndValidOk = false;
            }
            for (int s = 0; s < socks.size(); s++) {
                SocketSpec sock = socks.get(s);
                if (s < motorCells[p].length) {
                    int[] expectedCell = motorCells[p][s];
                    if (!("drive." + s).equals(sock.getId()) || sock.getFrame() != SocketFrame.CHASSIS
                            || sock.getCell()[0] != expectedCell[0] || sock.getCell()[1] != expectedCell[1]
                            || sock.getCell()[2] != expectedCell[2]
                            || sock.getSizeClass() != SizeClass.CELL
                            || !sock.getAcceptsVisualRoles().contains("motor")) {
                        jsonAndValidOk = false;
                    }
                }
            }

            for (EnumFacing front : horizFronts()) {
                int fx = frontOffsets(front)[0], fz = frontOffsets(front)[1];
                double yaw = pilotYaw(p, fx, fz);
                Map<String, List<String>> rolesByCell = new HashMap<String, List<String>>();
                for (int y = 0; y < dims[p][1]; y++) {
                    for (int z = 0; z < dims[p][2]; z++) {
                        for (int x = 0; x < dims[p][0]; x++) {
                            boolean isMotor = false;
                            for (int[] mc : motorCells[p]) {
                                if (mc[0] == x && mc[1] == y && mc[2] == z) {
                                    isMotor = true;
                                }
                            }
                            rolesByCell.put(x + "," + y + "," + z,
                                    isMotor ? Arrays.asList("motor") : Arrays.asList("hatch"));
                        }
                    }
                }
                TemplateFacts facts = new TemplateFacts(dims[p][0], dims[p][1], dims[p][2],
                        offsets[p], rolesByCell, t0, t1s[p]);
                try {
                    List<String> problems = SocketSpecValidator.validate(spec, facts, front, yaw);
                    if (!problems.isEmpty()) {
                        jsonAndValidOk = false;
                    }
                } catch (RuntimeException e) {
                    jsonAndValidOk = false;
                }

                // Independent model-local box via W^-1 and q(box) via explicit basis map.
                for (SocketSpec sock : socks) {
                    int[] c = sock.getCell();
                    double cmx = (c[0] - offsets[p][0]) * (double) fz - (c[2] - offsets[p][2]) * (double) fx;
                    double cmy = -c[1] + offsets[p][1];
                    double cmz = -(c[0] - offsets[p][0]) * (double) fx - (c[2] - offsets[p][2]) * (double) fz;
                    double[] mMin = {1e9, 1e9, 1e9};
                    double[] mMax = {-1e9, -1e9, -1e9};
                    for (int dx = 0; dx < 2; dx++) {
                        for (int dy = 0; dy < 2; dy++) {
                            for (int dz = 0; dz < 2; dz++) {
                                double[] w = {cmx + dx, cmy + dy, cmz + dz};
                                double[] r = ry(-yaw, new double[]{w[0] - t0[0], w[1] - t0[1], w[2] - t0[2]});
                                double[] mp = {r[0] - t1s[p][0], r[1] - t1s[p][1], r[2] - t1s[p][2]};
                                for (int a = 0; a < 3; a++) {
                                    mMin[a] = Math.min(mMin[a], mp[a]);
                                    mMax[a] = Math.max(mMax[a], mp[a]);
                                }
                            }
                        }
                    }
                    double[] emin = sock.getEnvelopeMin(), emax = sock.getEnvelopeMax();
                    double[] tr = sock.getTranslation(), up = sock.getUp(), fw = sock.getForward();
                    double[] rgt = cross(up, fw);
                    double[] qMin = {1e9, 1e9, 1e9};
                    double[] qMax = {-1e9, -1e9, -1e9};
                    for (int ex = 0; ex < 2; ex++) {
                        for (int ey = 0; ey < 2; ey++) {
                            for (int ez = 0; ez < 2; ez++) {
                                double px = ex == 0 ? emin[0] : emax[0];
                                double py = ey == 0 ? emin[1] : emax[1];
                                double pz = ez == 0 ? emin[2] : emax[2];
                                double[] q = {
                                        tr[0] + rgt[0] * px + up[0] * py + fw[0] * pz,
                                        tr[1] + rgt[1] * px + up[1] * py + fw[1] * pz,
                                        tr[2] + rgt[2] * px + up[2] * py + fw[2] * pz
                                };
                                for (int a = 0; a < 3; a++) {
                                    qMin[a] = Math.min(qMin[a], q[a]);
                                    qMax[a] = Math.max(qMax[a], q[a]);
                                }
                            }
                        }
                    }
                    for (int a = 0; a < 3; a++) {
                        if (Math.abs(qMin[a] - mMin[a]) > 1e-9 || Math.abs(qMax[a] - mMax[a]) > 1e-9) {
                            boxOk = false;
                        }
                    }
                }
            }
        }

        if (!jsonAndValidOk) {
            failed.add("V_PILOT_JSON_SPECS");
        }
        if (!boxOk) {
            failed.add("V_CELL_ALGEBRA");
        }

        // structureCellPosition literal formula over seeded positions/offsets/cells/fronts + getControllerOffset.
        boolean formulaOk = true;
        Random rng = new Random(515151L);
        int formulaCases = 0;
        EnumFacing[] fronts = horizFronts();
        for (int i = 0; i < 200; i++) {
            BlockPos pos = new BlockPos(rng.nextInt(20000) - 10000, rng.nextInt(400) - 100, rng.nextInt(20000) - 10000);
            int ox = rng.nextInt(9), oy = rng.nextInt(5), oz = rng.nextInt(9);
            Vector3F<Integer> off = new Vector3F<Integer>(ox, oy, oz);
            int x = rng.nextInt(12), y = rng.nextInt(6), z = rng.nextInt(12);
            EnumFacing front = fronts[i % 4];
            int fx = frontOffsets(front)[0], fz = frontOffsets(front)[1];
            try {
                BlockPos actual = TileMultiBlock.structureCellPosition(pos, x, y, z, off, front);
                BlockPos expected = new BlockPos(pos.getX() + (x - ox) * fz - (z - oz) * fx,
                        pos.getY() - y + oy,
                        pos.getZ() - (x - off.x) * fx - (z - oz) * fz);
                if (!expected.equals(actual) || off.x != ox || off.y != oy || off.z != oz) {
                    formulaOk = false;
                }
            } catch (RuntimeException e) {
                formulaOk = false;
            }
            formulaCases++;
        }

        Object[][][] tmpl = new Object[][][]{
                {{"I", 'c', "m"}, {null, 'x', 'y'}}
        };
        TileMultiBlock host = new TileMultiBlock() {
            @Override
            public Object[][][] getStructure() {
                return tmpl;
            }
        };
        Vector3F<Integer> gotOff = host.getControllerOffset();
        if (gotOff == null || gotOff.x != 1 || gotOff.y != 0 || gotOff.z != 0) {
            formulaOk = false;
        } else {
            gotOff.x = 555;
            Vector3F<Integer> again = host.getControllerOffset();
            if (again == null || again.x != 1 || again == gotOff) {
                formulaOk = false;
            }
        }
        if (!formulaOk || formulaCases != 200) {
            failed.add("V_CELL_ALGEBRA");
        }

        assertTrue("INV-CLR-51 pilot/cell failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-51")
    @RedWitness(member = "SocketSpecValidator#validate", verdict = "V_VALIDATOR_ORACLE",
            note = "loosened envelope fit tolerance in validate from 1.0e-6D to 1.0e-4D so +2e-6 shifted envelope is accepted", fails = "V_VALIDATOR_ORACLE", on = "2026-12-25")
    public void socketValidatorRejectionsAndEnvelopeTolerance() {
        List<String> failed = new ArrayList<String>();
        List<ValidatorRun> runs = new ArrayList<ValidatorRun>();
        List<Boolean> expectedAccept = new ArrayList<Boolean>();
        List<String[]> expectedIdTokens = new ArrayList<String[]>();

        // 0. Clean control.
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                return SocketSpecValidator.validate(cleanCuttingSpec(), cuttingFacts(rolesForCutting()),
                        EnumFacing.NORTH, -90.0);
            }
        });
        expectedAccept.add(true);
        expectedIdTokens.add(new String[0]);

        // 1. Empty sockets.
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                return SocketSpecValidator.validate(
                        new MachineVisualSpec(1, "stellurgy:cuttingmachine", "Hull", new ArrayList<SocketSpec>()),
                        cuttingFacts(rolesForCutting()), EnumFacing.NORTH, -90.0);
            }
        });
        expectedAccept.add(false);
        expectedIdTokens.add(new String[]{"sockets"});

        // 2. Duplicate socket ids on distinct valid cells.
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                List<SocketSpec> list = new ArrayList<SocketSpec>();
                list.add(cuttingSocket("dup", new int[]{0, 0, 1}));
                list.add(cuttingSocket("dup", new int[]{2, 0, 1}));
                return SocketSpecValidator.validate(
                        new MachineVisualSpec(1, "stellurgy:cuttingmachine", "Hull", list),
                        cuttingFacts(rolesForCutting()), EnumFacing.NORTH, -90.0);
            }
        });
        expectedAccept.add(false);
        expectedIdTokens.add(new String[]{"dup"});

        // 3. Duplicate cells with distinct ids.
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                List<SocketSpec> list = new ArrayList<SocketSpec>();
                list.add(cuttingSocket("a.one", new int[]{0, 0, 1}));
                list.add(cuttingSocket("b.two", new int[]{0, 0, 1}));
                return SocketSpecValidator.validate(
                        new MachineVisualSpec(1, "stellurgy:cuttingmachine", "Hull", list),
                        cuttingFacts(rolesForCutting()), EnumFacing.NORTH, -90.0);
            }
        });
        expectedAccept.add(false);
        expectedIdTokens.add(new String[]{"a.one", "b.two"});

        // 4..9. Six out-of-bounds cells.
        final int[][] oobCells = {{-1, 0, 1}, {3, 0, 1}, {0, -1, 1}, {0, 1, 1}, {0, 0, -1}, {0, 0, 2}};
        for (final int[] cell : oobCells) {
            runs.add(new ValidatorRun() {
                @Override
                public List<String> run() {
                    SocketSpec bad = cuttingSocket("oob.sock", cell);
                    return SocketSpecValidator.validate(
                            new MachineVisualSpec(1, "stellurgy:cuttingmachine", "Hull", Arrays.asList(bad)),
                            cuttingFacts(rolesForCutting()), EnumFacing.NORTH, -90.0);
                }
            });
            expectedAccept.add(false);
            expectedIdTokens.add(new String[]{"oob.sock"});
        }

        // 10. Cell equals controllerCell (1,0,0).
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                SocketSpec bad = cuttingSocket("on.controller", new int[]{1, 0, 0});
                return SocketSpecValidator.validate(
                        new MachineVisualSpec(1, "stellurgy:cuttingmachine", "Hull", Arrays.asList(bad)),
                        cuttingFacts(rolesForCutting()), EnumFacing.NORTH, -90.0);
            }
        });
        expectedAccept.add(false);
        expectedIdTokens.add(new String[]{"on.controller"});

        // 11. controllerCell outside dims (W = 3 -> x = 3 outside).
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                TemplateFacts base = cuttingFacts(rolesForCutting());
                TemplateFacts f = new TemplateFacts(3, 1, 2, new int[]{3, 0, 0}, rolesForCutting(),
                        base.getT0(), base.getT1());
                return SocketSpecValidator.validate(cleanCuttingSpec(), f, EnumFacing.NORTH, -90.0);
            }
        });
        expectedAccept.add(false);
        expectedIdTokens.add(new String[]{"drive.0"});

        // 12..15. Four allowance variants on motor socket cell.
        for (int mode = 0; mode < 4; mode++) {
            final int m = mode;
            runs.add(new ValidatorRun() {
                @Override
                public List<String> run() {
                    Map<String, List<String>> roles = rolesForCutting();
                    String ck = "0,0,1";
                    if (m == 0) {
                        roles.put(ck, new ArrayList<String>());
                    } else if (m == 1) {
                        roles.put(ck, null);
                    } else if (m == 2) {
                        roles.remove(ck);
                    } else {
                        roles.put(ck, Arrays.asList("hatch", "plug"));
                    }
                    return SocketSpecValidator.validate(cleanCuttingSpec(), cuttingFacts(roles),
                            EnumFacing.NORTH, -90.0);
                }
            });
            expectedAccept.add(false);
            expectedIdTokens.add(new String[]{"drive.0"});
        }

        // 16. Envelope shifted by +2e-6 (outside 1e-6 tolerance) -> reject.
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                return validateShiftedCutting(0.000002);
            }
        });
        expectedAccept.add(false);
        expectedIdTokens.add(new String[]{"drive.0"});

        // 17. Envelope shifted by +0.4e-6 (inside 1e-6 tolerance) -> accept.
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                return validateShiftedCutting(0.0000004);
            }
        });
        expectedAccept.add(true);
        expectedIdTokens.add(new String[0]);

        // 18. Non-horizontal front UP -> reject.
        runs.add(new ValidatorRun() {
            @Override
            public List<String> run() {
                return SocketSpecValidator.validate(cleanCuttingSpec(), cuttingFacts(rolesForCutting()),
                        EnumFacing.UP, -90.0);
            }
        });
        expectedAccept.add(false);
        expectedIdTokens.add(new String[]{"front"});

        boolean oracleOk = true;
        int acceptedExpected = 0;
        for (int i = 0; i < runs.size(); i++) {
            List<String> problems = null;
            boolean threw = false;
            try {
                problems = runs.get(i).run();
            } catch (RuntimeException e) {
                threw = true;
            }
            boolean exp = expectedAccept.get(i).booleanValue();
            if (exp) {
                acceptedExpected++;
            }
            boolean accepted = !threw && problems != null && problems.isEmpty();
            if (accepted != exp) {
                oracleOk = false;
            }
            if (!exp) {
                if (threw || problems == null || problems.isEmpty()) {
                    oracleOk = false;
                } else if (!namesAnyIdWithReason(problems, expectedIdTokens.get(i))) {
                    oracleOk = false;
                }
            }
        }
        if (acceptedExpected < 2) {
            oracleOk = false;
        }
        if (!oracleOk) {
            failed.add("V_VALIDATOR_ORACLE");
        }
        assertTrue("INV-CLR-51 validator failures: " + distinct(failed), failed.isEmpty());
    }

    private static double pilotYaw(int p, int fx, int fz) {
        if (p == 1) {
            return (fx == 1 ? 0 : 180) + fz * 90.0;
        }
        return (fx == 1 ? 180 : 0) + fz * 90.0;
    }

    private static List<String> validateShiftedCutting(double dx) {
        MachineVisualSpec clean = cleanCuttingSpec();
        SocketSpec base = clean.getSockets().get(0);
        double[] tr = base.getTranslation();
        tr[0] = tr[0] + dx;
        SocketSpec moved = new SocketSpec(base.getId(), base.getFrame().name(), base.getCell(), tr,
                base.getForward(), base.getUp(), base.getSizeClass().name(),
                base.getEnvelopeMin(), base.getEnvelopeMax(), base.getAcceptsVisualRoles());
        return SocketSpecValidator.validate(
                new MachineVisualSpec(1, clean.getMachine(), "Hull", Arrays.asList(moved)),
                cuttingFacts(rolesForCutting()), EnumFacing.NORTH, -90.0);
    }

    private static boolean namesAnyIdWithReason(List<String> problems, String[] tokens) {
        boolean found = false;
        for (String token : tokens) {
            for (String p : problems) {
                if (p != null && p.startsWith(token + ":")
                        && p.substring(token.length() + 1).trim().length() > 0) {
                    found = true;
                }
            }
        }
        return found;
    }

    private static Map<String, List<String>> rolesForCutting() {
        Map<String, List<String>> m = new HashMap<String, List<String>>();
        for (int y = 0; y < 1; y++) {
            for (int z = 0; z < 2; z++) {
                for (int x = 0; x < 3; x++) {
                    m.put(x + "," + y + "," + z,
                            (x == 0 && y == 0 && z == 1) ? Arrays.asList("motor") : Arrays.asList("hatch"));
                }
            }
        }
        return m;
    }

    private static TemplateFacts cuttingFacts(Map<String, List<String>> roles) {
        return new TemplateFacts(3, 1, 2, new int[]{1, 0, 0}, roles, new double[]{0.5, 0, 0.5},
                new double[]{-0.5, 0, -1.5});
    }

    private static MachineVisualSpec cleanCuttingSpec() {
        return VisualSpecCodec.parseMachineVisualSpec(readRes("assets/stellurgy/machine_visuals/cuttingmachine.json"));
    }

    private static SocketSpec cuttingSocket(String id, int[] cell) {
        double[] t0 = {0.5, 0, 0.5}, t1 = {-0.5, 0, -1.5};
        double yaw = -90.0;
        double cmx = (cell[0] - 1) * (-1) - (cell[2] - 0) * 0.0;
        double cmy = -cell[1];
        double cmz = -(cell[0] - 1) * 0.0 - (cell[2]) * (-1);
        double[] mMin = {1e9, 1e9, 1e9};
        for (int dx = 0; dx < 2; dx++) {
            for (int dy = 0; dy < 2; dy++) {
                for (int dz = 0; dz < 2; dz++) {
                    double[] w = {cmx + dx, cmy + dy, cmz + dz};
                    double[] r = ry(-yaw, new double[]{w[0] - t0[0], w[1] - t0[1], w[2] - t0[2]});
                    double[] mp = {r[0] - t1[0], r[1] - t1[1], r[2] - t1[2]};
                    for (int a = 0; a < 3; a++) {
                        mMin[a] = Math.min(mMin[a], mp[a]);
                    }
                }
            }
        }
        return new SocketSpec(id, "CHASSIS", cell, mMin, new double[]{0, 0, 1}, new double[]{0, 1, 0},
                "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor"));
    }
}
