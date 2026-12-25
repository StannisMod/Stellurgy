package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.closeVec;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.cross;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.norm;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.rx;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.ry;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.unit;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] law INV-CLR-48 (socket frame and basis law) in the client-render owner cluster.
 * R32 placement: ModelResourceLoaderTest pins INV-CLR-26/27 only; AssetBindingsContractTest is the
 * H-R0 static-binding class and is not slowed with sweep laws; StellurgyKeyConflictContextTest pins
 * keybind conflicts. What this class cannot see: GL matrix stacks and live TESR frame draws (pinned
 * by INV-CLR-55 on a booted client).
 */
public class SocketBasisSpecLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    private interface CtorCall {
        SocketSpec create();
    }

    @Test
    @Pins("INV-CLR-48")
    @RedWitness(member = "SocketSpec#mapInParent", verdict = "V_Q_AND_PARENT_MAP",
            note = "in mapInParent YAW branch passed pitchDeg instead of yawDeg to rotateY", fails = "V_Q_AND_PARENT_MAP", on = "2026-12-25")
    @RedWitness(member = "SocketSpec#getRight", verdict = "V_BASIS_AND_COPIES",
            note = "in getRight computed cross(forward, up) instead of cross(up, forward)", fails = "V_BASIS_AND_COPIES", on = "2026-12-25")
    public void socketBasisAndFrameMappingMatchContract() {
        List<String> failed = new ArrayList<String>();
        Random rng = new Random(48151623L);
        String[] frames = {"CHASSIS", "YAW", "PITCH", "CAPTURE_NORMALIZED"};
        String[] sizes = {"CELL", "RUN", "ASSEMBLY"};
        int casesRun = 0;
        int nonAxisForward = 0;
        int nonZeroOrigin = 0;

        for (int i = 0; i < 160; i++) {
            try {
                double theta = 0.2 + rng.nextDouble() * 2.6;
                double phi = rng.nextDouble() * Math.PI * 2.0;
                double[] fwd = {Math.sin(theta) * Math.cos(phi), Math.cos(theta), Math.sin(theta) * Math.sin(phi)};
                double[] refAxis = Math.abs(fwd[1]) < 0.9 ? new double[]{0, 1, 0} : new double[]{1, 0, 0};
                double[] u0 = unit(cross(fwd, refAxis));
                double spin = rng.nextDouble() * Math.PI * 2.0;
                double[] uCross = cross(fwd, u0);
                double[] up = new double[3];
                for (int k = 0; k < 3; k++) {
                    up[k] = Math.cos(spin) * u0[k] + Math.sin(spin) * uCross[k];
                }
                if (Math.abs(fwd[0]) > 1e-3 && Math.abs(fwd[1]) > 1e-3 && Math.abs(fwd[2]) > 1e-3) {
                    nonAxisForward++;
                }
                double[] tr = {rng.nextDouble() * 4 - 2, rng.nextDouble() * 4 - 2, rng.nextDouble() * 4 - 2};
                int[] cell = {rng.nextInt(7) - 3, rng.nextInt(7) - 3, rng.nextInt(7) - 3};
                double[] eMin = {-0.3, -0.4, -0.2};
                double[] eMax = {0.7, 0.5, 0.9};
                String frame = frames[i % frames.length];
                String size = sizes[i % sizes.length];
                List<String> roles = new ArrayList<String>(Arrays.asList("motor", "role" + (i % 5)));
                double yaw = rng.nextDouble() * 900.0 - 450.0;
                double pitch = rng.nextDouble() * 360.0 - 180.0;
                double[] origin = {rng.nextDouble() * 6 - 3, rng.nextDouble() * 6 - 3, rng.nextDouble() * 6 - 3};
                if (Math.abs(origin[0]) + Math.abs(origin[1]) + Math.abs(origin[2]) > 0.1) {
                    nonZeroOrigin++;
                }
                double px = 0.1 + rng.nextDouble() * 0.8;
                double py = 0.05 + rng.nextDouble() * 0.8;
                double pz = 0.2 + rng.nextDouble() * 0.7;

                SocketSpec spec = new SocketSpec("s" + i, frame, cell, tr, fwd, up, size, eMin, eMax, roles);
                double[] rightExpected = cross(up, fwd);
                double[] qExpected = {
                        tr[0] + rightExpected[0] * px + up[0] * py + fwd[0] * pz,
                        tr[1] + rightExpected[1] * px + up[1] * py + fwd[1] * pz,
                        tr[2] + rightExpected[2] * px + up[2] * py + fwd[2] * pz
                };
                double[] expectedParent;
                if ("CHASSIS".equals(frame)) {
                    expectedParent = qExpected;
                } else if ("YAW".equals(frame)) {
                    expectedParent = ry(yaw, qExpected);
                } else if ("PITCH".equals(frame)) {
                    expectedParent = rx(pitch, qExpected);
                } else {
                    double[] r = ry(yaw, qExpected);
                    expectedParent = new double[]{origin[0] + r[0], origin[1] + r[1], origin[2] + r[2]};
                }

                boolean qOk = closeVec(spec.mapLocal(px, py, pz), qExpected, 1e-12)
                        && closeVec(spec.mapInParent(px, py, pz, yaw, pitch, origin), expectedParent, 1e-12);
                if ("CHASSIS".equals(frame)) {
                    qOk &= closeVec(spec.mapInParent(px, py, pz, yaw + 111.0, pitch - 47.0, origin), qExpected, 1e-12);
                } else if ("YAW".equals(frame)) {
                    qOk &= closeVec(spec.mapInParent(px, py, pz, yaw, pitch + 33.0, origin), expectedParent, 1e-12);
                } else if ("PITCH".equals(frame)) {
                    qOk &= closeVec(spec.mapInParent(px, py, pz, yaw + 52.0, pitch, origin), expectedParent, 1e-12);
                }

                // up scaled slightly (1 + 0.2e-6, inside det and length 1e-6 bounds) stored verbatim, never re-normalized.
                if (i == 3) {
                    double[] upScaled = {up[0] * 1.0000002, up[1] * 1.0000002, up[2] * 1.0000002};
                    SocketSpec scaled = new SocketSpec("scaled", "CHASSIS", new int[]{0, 0, 0},
                            tr, fwd, upScaled, "CELL", eMin, eMax, Arrays.asList("motor"));
                    double[] sr = cross(upScaled, fwd);
                    double[] sq = {
                            tr[0] + sr[0] * px + upScaled[0] * py + fwd[0] * pz,
                            tr[1] + sr[1] * px + upScaled[1] * py + fwd[1] * pz,
                            tr[2] + sr[2] * px + upScaled[2] * py + fwd[2] * pz
                    };
                    qOk &= closeVec(scaled.getUp(), upScaled, 1e-12)
                            && closeVec(scaled.mapLocal(px, py, pz), sq, 1e-12);
                }
                if (!qOk) {
                    failed.add("V_Q_AND_PARENT_MAP");
                }

                // Basis getter and defensive copies / unmodifiable roles.
                int expectedCellX = cell[0];
                double expectedTrY = tr[1];
                int[] savedCell = spec.getCell();
                cell[0] = 9999;
                tr[1] = -7777.0;
                eMin[0] = 55.0;
                roles.clear();
                savedCell[0] = -888;
                double[] gt = spec.getTranslation();
                gt[0] = -888.0;
                double[] ge = spec.getEnvelopeMin();
                ge[0] = 888.0;
                boolean basisOk = closeVec(spec.getRight(), rightExpected, 1e-12)
                        && closeVec(spec.getUp(), up, 1e-12)
                        && closeVec(spec.getForward(), fwd, 1e-12)
                        && spec.getCell()[0] == expectedCellX
                        && spec.getTranslation()[1] == expectedTrY
                        && spec.getEnvelopeMin()[0] == -0.3
                        && spec.getAcceptsVisualRoles().size() == 2
                        && spec.getSizeClass().name().equals(size)
                        && spec.getFrame().name().equals(frame)
                        && spec.getId().equals("s" + i);
                boolean roleRefused = false;
                try {
                    spec.getAcceptsVisualRoles().add("extra");
                } catch (UnsupportedOperationException expected) {
                    roleRefused = true;
                }
                boolean roleMutated = spec.getAcceptsVisualRoles().size() != 2;
                if (!basisOk || !roleRefused || roleMutated) {
                    failed.add("V_BASIS_AND_COPIES");
                }
                casesRun++;
            } catch (RuntimeException e) {
                failed.add("V_Q_AND_PARENT_MAP");
                failed.add("V_BASIS_AND_COPIES");
            }
        }
        if (casesRun != 160 || nonAxisForward < 100 || nonZeroOrigin < 120) {
            failed.add("V_Q_AND_PARENT_MAP");
        }
        assertTrue("INV-CLR-48 basis/frame failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-48")
    @RedWitness(member = "SocketSpec#validate", verdict = "V_VALIDITY_ORACLE",
            note = "relaxed forward/up dot-product orthogonality bound in validate from 1e-6 to 1e-3", fails = "V_VALIDITY_ORACLE", on = "2026-12-25")
    @RedWitness(member = "SocketSpec#validate", verdict = "V_REFUSAL_MESSAGES",
            note = "changed sizeClass validation refusal message text to omit the sizeClass field name", fails = "V_REFUSAL_MESSAGES", on = "2026-12-25")
    public void socketConstructorRejectionsAndTolerances() {
        List<String> failed = new ArrayList<String>();
        List<CtorCall> ctors = new ArrayList<CtorCall>();
        List<Boolean> expectedValid = new ArrayList<Boolean>();
        List<String> expectedField = new ArrayList<String>();

        addCase(ctors, expectedValid, expectedField, false, "id",
                () -> new SocketSpec("  ", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "frame",
                () -> new SocketSpec("a", "LOCAL", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "cell",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 1}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "translation",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{Double.NaN, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "translation",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, Double.POSITIVE_INFINITY, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "forward",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1 + 2e-6}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "forward",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1 - 2e-6}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "forward",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{Double.NaN, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "up",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1 + 2e-6, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "up",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{Double.NEGATIVE_INFINITY, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "forward/up",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{1, 0, 0}, new double[]{0.0002, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "sizeClass",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "TINY", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "envelope",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0.5, 0, 0}, new double[]{0.5, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "envelope",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{Double.NaN, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, false, "acceptsVisualRoles",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, new ArrayList<String>()));
        addCase(ctors, expectedValid, expectedField, false, "acceptsVisualRoles",
                () -> new SocketSpec("a", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("  ")));

        // Inside-tolerance valid controls: length +0.4e-6 and dot 0.4e-6.
        addCase(ctors, expectedValid, expectedField, true, "",
                () -> new SocketSpec("oklen", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{0, 0, 1.0000004}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));
        addCase(ctors, expectedValid, expectedField, true, "",
                () -> new SocketSpec("okdot", "CHASSIS", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                        new double[]{1, 0, 0}, new double[]{0.0000004, 1.0, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor")));

        // Seeded boundary sweep around length tolerance 1e-6; oracle computes from contract tolerance formula.
        Random rng = new Random(77441L);
        for (int i = 0; i < 80; i++) {
            final double fDev = (i % 2 == 0 ? 1.0 : -1.0) * (0.05e-6 + rng.nextDouble() * 2.5e-6);
            final double[] f = {0, 0, 1.0 + fDev};
            ctors.add(new CtorCall() {
                @Override
                public SocketSpec create() {
                    return new SocketSpec("seed", "YAW", new int[]{1, 2, 3}, new double[]{0, 0, 0},
                            f, new double[]{0, 1, 0}, "RUN", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor"));
                }
            });
            expectedValid.add(oracleBasisValid(f, new double[]{0, 1, 0}));
            expectedField.add("");
        }

        boolean validityOk = true;
        boolean messagesOk = true;
        int validAccepted = 0;
        for (int i = 0; i < ctors.size(); i++) {
            boolean accepted = false;
            String msg = null;
            boolean wrongExceptionType = false;
            try {
                ctors.get(i).create();
                accepted = true;
            } catch (IllegalArgumentException e) {
                msg = String.valueOf(e.getMessage());
            } catch (RuntimeException e) {
                wrongExceptionType = true;
            }
            boolean exp = expectedValid.get(i).booleanValue();
            if (accepted) {
                validAccepted++;
            }
            if (accepted != exp || wrongExceptionType) {
                validityOk = false;
            }
            String token = expectedField.get(i);
            if (!exp && token.length() > 0 && (msg == null || !msg.contains(token))) {
                messagesOk = false;
            }
        }
        int oracleExpectedValidTotal = 0;
        for (Boolean b : expectedValid) {
            if (b.booleanValue()) {
                oracleExpectedValidTotal++;
            }
        }
        if (validAccepted != oracleExpectedValidTotal || oracleExpectedValidTotal < 12) {
            validityOk = false;
        }

        // Explicit mapInParent argument refusals.
        SocketSpec yawSpec = new SocketSpec("y", "YAW", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor"));
        SocketSpec capSpec = new SocketSpec("c", "CAPTURE_NORMALIZED", new int[]{0, 0, 0}, new double[]{0, 0, 0},
                new double[]{0, 0, 1}, new double[]{0, 1, 0}, "CELL", new double[]{0, 0, 0}, new double[]{1, 1, 1}, Arrays.asList("motor"));
        if (!throwsIaeNaming(() -> yawSpec.mapInParent(0.2, 0.3, 0.4, Double.NaN, 10.0, new double[3]), "yawDeg")
                || !throwsIaeNaming(() -> yawSpec.mapInParent(0.2, 0.3, 0.4, Double.POSITIVE_INFINITY, 10.0, new double[3]), "yawDeg")
                || !throwsIaeNaming(() -> yawSpec.mapInParent(0.2, 0.3, 0.4, 10.0, Double.NaN, new double[3]), "pitchDeg")
                || !throwsIaeNaming(() -> capSpec.mapInParent(0.2, 0.3, 0.4, 10.0, 0.0, new double[]{0.0, Double.NaN, 1.0}), "normalizedOrigin")) {
            validityOk = false;
            messagesOk = false;
        }

        if (!validityOk) {
            failed.add("V_VALIDITY_ORACLE");
        }
        if (!messagesOk) {
            failed.add("V_REFUSAL_MESSAGES");
        }
        assertTrue("INV-CLR-48 rejection failures: " + distinct(failed), failed.isEmpty());
    }

    private static void addCase(List<CtorCall> ctors, List<Boolean> expectedValid, List<String> expectedField,
                                boolean valid, String token, CtorCall c) {
        ctors.add(c);
        expectedValid.add(valid);
        expectedField.add(token);
    }

    /** Independent INV-CLR-48 basis validity from contract vector rules (own math, never production helpers). */
    private static boolean oracleBasisValid(double[] f, double[] u) {
        for (int k = 0; k < 3; k++) {
            if (Double.isNaN(f[k]) || Double.isInfinite(f[k]) || Double.isNaN(u[k]) || Double.isInfinite(u[k])) {
                return false;
            }
        }
        double[] r = cross(u, f);
        return Math.abs(norm(f) - 1.0) <= 1.0e-6
                && Math.abs(norm(u) - 1.0) <= 1.0e-6
                && Math.abs(dotProduct(f, u)) <= 1.0e-6
                && Math.abs(norm(r) - 1.0) <= 1.0e-6
                && Math.abs(dotProduct(r, f)) <= 1.0e-6
                && Math.abs(dotProduct(r, u)) <= 1.0e-6
                && Math.abs(dotProduct(r, cross(u, f)) - 1.0) <= 1.0e-6;
    }

    private static double dotProduct(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static boolean throwsIaeNaming(Runnable r, String token) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return e.getMessage() != null && e.getMessage().contains(token);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
