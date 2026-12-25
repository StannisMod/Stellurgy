package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.CompositionFailureReporter;
import dev.stannismod.stellurgy.client.render.socket.PartBand;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.PartVisualKey;
import dev.stannismod.stellurgy.client.render.socket.PartVisualResolver;
import dev.stannismod.stellurgy.client.render.socket.SizeClass;
import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.SocketRevisionTracker;
import dev.stannismod.stellurgy.client.render.socket.SocketSnapshot;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.client.render.socket.VisualSpecCodec;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.bands;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.countObjFaceLines;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.dirs;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.lowers;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.motorSocket;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.readRes;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] law INV-CLR-49 (part identity and non-substituting resolution) in client-render cluster.
 * What this class cannot see: live TilePlaceholder reads off a booted world's block entities (joint
 * coverage in test/integration SocketCompositionJointsTest) and client render draws (INV-CLR-55).
 */
public class PartVisualResolutionLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Test
    @Pins("INV-CLR-49")
    @RedWitness(member = "PartDescriptor#PartDescriptor", verdict = "V_FOUR_MOTORS_TIER_MODEL",
            note = "stored caller variants list directly in PartDescriptor without defensive copy or unmodifiable wrapper", fails = "V_FOUR_MOTORS_TIER_MODEL", on = "2026-12-25")
    @RedWitness(member = "PartVisualResolver#resolve", verdict = "V_EXACT_MATCH_IFF_ORACLE",
            note = "raised DUPLICATE_DESCRIPTOR refusal threshold in resolve from bySize.size() > 1 to > 99", fails = "V_EXACT_MATCH_IFF_ORACLE", on = "2026-12-25")
    public void fourMotorsAndExactMatchIffResolution() {
        List<String> failed = new ArrayList<String>();
        List<PartDescriptor> realParts;
        try {
            realParts = VisualSpecCodec.parsePartDescriptors(readRes("assets/stellurgy/machine_visuals/parts.json"));
        } catch (RuntimeException e) {
            assertTrue("INV-CLR-49 parts.json parse failed: " + e.getMessage(), false);
            return;
        }

        // 1. Four-motor table and tier-specific resolution.
        boolean fourOk = realParts.size() == 4;
        String[] low = lowers();
        String[] bandNames = bands();
        int[] tris = {168, 192, 184, 188};
        String[] dirNames = dirs();
        if (realParts.size() == 4) {
            for (int i = 0; i < 4; i++) {
                PartDescriptor d = realParts.get(i);
                if (!("libvulpes:" + low[i]).equals(d.getId())
                        || d.getBand() != PartBand.values()[i]
                        || !(bandNames[i]).equals(d.getBand().name())
                        || !("libvulpes:models/block/models/" + low[i] + ".obj").equals(d.getModel())
                        || d.getExpectedTriangles() != tris[i]
                        || !"motor".equals(d.getRole())
                        || d.getSizeClass() != SizeClass.CELL
                        || d.getVariants().size() != 4) {
                    fourOk = false;
                }
                for (String dir : dirNames) {
                    if (!d.getVariants().contains("facing=" + dir)) {
                        fourOk = false;
                    }
                }
                String objText = readRes("assets/libvulpes/models/block/models/" + low[i] + ".obj");
                if (countObjFaceLines(objText) != tris[i] || countObjFaceLines(objText) != d.getExpectedTriangles()) {
                    fourOk = false;
                }
            }
        }

        SocketSpec motorSocket = motorSocket("drive.0", Arrays.asList("motor"), SizeClass.CELL);
        PartVisualResolver realResolver = new PartVisualResolver(realParts);
        for (int i = 0; i < 4; i++) {
            for (String dir : dirNames) {
                try {
                    PartVisualKey key = new PartVisualKey("libvulpes:" + low[i], "facing=" + dir);
                    SocketPartOutcome o = realResolver.resolve("stellurgy:cuttingmachine", motorSocket, key);
                    boolean okOne = o.isSuccess()
                            && ("libvulpes:models/block/models/" + low[i] + ".obj").equals(o.getModel())
                            && o.getBand() == PartBand.values()[i]
                            && o.getExpectedTriangles() == tris[i];
                    if (!okOne) {
                        fourOk = false;
                    }
                } catch (RuntimeException e) {
                    fourOk = false;
                }
            }
        }

        // PartDescriptor defensive copy of variants and positive triangle/model validation.
        try {
            List<String> inVariants = new ArrayList<String>(Arrays.asList("facing=north", "facing=south"));
            PartDescriptor pd = new PartDescriptor("test:own", inVariants, "motor", "V2", "CELL",
                    "test:models/own.obj", 42);
            inVariants.clear();
            if (pd.getVariants().size() != 2 || !"V2".equals(pd.getBand().name())) {
                fourOk = false;
            }
            boolean unmodRefused = false;
            try {
                pd.getVariants().add("facing=up");
            } catch (UnsupportedOperationException expected) {
                unmodRefused = true;
            }
            if (!unmodRefused) {
                fourOk = false;
            }
        } catch (RuntimeException e) {
            fourOk = false;
        }
        if (!fourOk) {
            failed.add("V_FOUR_MOTORS_TIER_MODEL");
        }

        // 2. Exact-match iff oracle over cross product of registry id, variant, roles, sizeClass and duplicates.
        List<PartDescriptor> catalogue = new ArrayList<PartDescriptor>(realParts);
        catalogue.add(new PartDescriptor("libvulpes:motor", Arrays.asList("facing=north", "facing=south"),
                "pump", "V1", "RUN", "test:models/pump_run.obj", 77));
        catalogue.add(new PartDescriptor("test:helper", Arrays.asList("facing=north", "facing=east"),
                "pump", "V0", "CELL", "test:models/helper_a.obj", 50));
        catalogue.add(new PartDescriptor("test:helper", Arrays.asList("facing=north", "facing=east"),
                "pump", "V2", "CELL", "test:models/helper_b.obj", 60));

        PartVisualResolver resolver = new PartVisualResolver(catalogue);
        String[] ids = {"libvulpes:motor", "libvulpes:advancedmotor", "libvulpes:enhancedmotor",
                "libvulpes:elitemotor", "test:helper", "libvulpes:missing", "minecraft:iron_block", "", null};
        String[] vars = {"facing=north", "facing=south", "facing=east", "facing=up", "facing=down", "", null};
        List<List<String>> roleSets = new ArrayList<List<String>>();
        roleSets.add(Arrays.asList("motor"));
        roleSets.add(Arrays.asList("pump"));
        roleSets.add(Arrays.asList("motor", "pump"));
        roleSets.add(Arrays.asList("other"));

        boolean iffOk = true;
        int expectedSuccessCount = 0;
        int expectedFailureCount = 0;
        for (String id : ids) {
            for (String var : vars) {
                for (List<String> roles : roleSets) {
                    for (SizeClass sc : SizeClass.values()) {
                        SocketSpec sock = motorSocket("sock.joint", roles, sc);
                        PartVisualKey key = new PartVisualKey(id, var);

                        // Independent iff oracle from clause text: matches on id, variant in variants, role in socket roles, sizeClass.
                        List<PartDescriptor> matches = new ArrayList<PartDescriptor>();
                        if (id != null && !id.trim().isEmpty() && var != null && !var.isEmpty()) {
                            for (PartDescriptor d : catalogue) {
                                if (id.equals(d.getId()) && d.getVariants().contains(var)
                                        && roles.contains(d.getRole()) && d.getSizeClass() == sc) {
                                    matches.add(d);
                                }
                            }
                        }
                        boolean expectedSuccess = matches.size() == 1;
                        if (expectedSuccess) {
                            expectedSuccessCount++;
                        } else {
                            expectedFailureCount++;
                        }

                        try {
                            SocketPartOutcome actual = resolver.resolve("stellurgy:lathe", sock, key);
                            boolean good = actual.isSuccess() == expectedSuccess
                                    && "stellurgy:lathe".equals(actual.getMachineId())
                                    && "sock.joint".equals(actual.getSocketId())
                                    && key.equals(actual.getKey());
                            if (expectedSuccess && matches.size() == 1) {
                                PartDescriptor m = matches.get(0);
                                good &= m.getModel().equals(actual.getModel())
                                        && m.getBand() == actual.getBand()
                                        && m.getExpectedTriangles() == actual.getExpectedTriangles();
                            } else if (!expectedSuccess) {
                                good &= actual.getModel() == null
                                        && actual.getBand() == null
                                        && actual.getExpectedTriangles() == 0
                                        && actual.getReasonCode() != null
                                        && !actual.getReasonCode().trim().isEmpty();
                            }
                            if (!good) {
                                iffOk = false;
                            }
                        } catch (RuntimeException e) {
                            iffOk = false;
                        }
                    }
                }
            }
        }

        try {
            SocketPartOutcome missingRule = new PartVisualResolver(new ArrayList<PartDescriptor>())
                    .resolve("stellurgy:cuttingmachine", motorSocket, new PartVisualKey("libvulpes:motor", "facing=north"));
            if (missingRule.isSuccess() || missingRule.getModel() != null
                    || missingRule.getReasonCode() == null || missingRule.getReasonCode().trim().isEmpty()) {
                iffOk = false;
            }
            List<PartDescriptor> dupOnly = new ArrayList<PartDescriptor>();
            dupOnly.add(realParts.get(0));
            dupOnly.add(realParts.get(0));
            SocketPartOutcome dupOutcome = new PartVisualResolver(dupOnly)
                    .resolve("stellurgy:cuttingmachine", motorSocket, new PartVisualKey("libvulpes:motor", "facing=north"));
            if (dupOutcome.isSuccess() || dupOutcome.getModel() != null
                    || dupOutcome.getReasonCode() == null || dupOutcome.getReasonCode().trim().isEmpty()) {
                iffOk = false;
            }
            if (expectedSuccessCount < 20 || expectedFailureCount < 500) {
                iffOk = false;
            }
        } catch (RuntimeException e) {
            iffOk = false;
        }

        if (!iffOk) {
            failed.add("V_EXACT_MATCH_IFF_ORACLE");
        }
        assertTrue("INV-CLR-49 identity/resolution failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-49")
    @RedWitness(member = "CompositionFailureReporter#reportIfNewRevision", verdict = "V_REPORTER_ORACLE",
            note = "inverted same-revision skip guard in reportIfNewRevision from == to != so new failure revisions are skipped", fails = "V_REPORTER_ORACLE", on = "2026-12-25")
    public void resolutionFailureInSnapshotAndLoggedOncePerRevision() {
        List<String> failed = new ArrayList<String>();
        boolean oracleOk = true;
        try {
            List<PartDescriptor> parts = VisualSpecCodec.parsePartDescriptors(readRes("assets/stellurgy/machine_visuals/parts.json"));
            PartVisualResolver resolver = new PartVisualResolver(parts);
            SocketSpec s0 = motorSocket("s0", Arrays.asList("motor"), SizeClass.CELL);
            SocketSpec s1 = motorSocket("s1", Arrays.asList("motor"), SizeClass.CELL);
            SocketRevisionTracker tracker = new SocketRevisionTracker(Arrays.asList(s0, s1));
            CompositionFailureReporter reporter = new CompositionFailureReporter();
            final List<String> warnings = new ArrayList<String>();
            CompositionFailureReporter.FailureSink sink = new CompositionFailureReporter.FailureSink() {
                @Override
                public void warn(String message) {
                    warnings.add(message);
                }
            };

            Map<String, SocketPartOutcome> mFail = new LinkedHashMap<String, SocketPartOutcome>();
            mFail.put("s0", resolver.resolve("stellurgy:cuttingmachine", s0,
                    new PartVisualKey("libvulpes:not-a-part", "facing=north")));
            mFail.put("s1", resolver.resolve("stellurgy:cuttingmachine", s1,
                    new PartVisualKey("libvulpes:motor", "facing=north")));

            Map<String, SocketPartOutcome> mFail2 = new LinkedHashMap<String, SocketPartOutcome>();
            mFail2.put("s0", resolver.resolve("stellurgy:cuttingmachine", s0,
                    new PartVisualKey("libvulpes:motor", "facing=up")));
            mFail2.put("s1", resolver.resolve("stellurgy:cuttingmachine", s1,
                    new PartVisualKey("libvulpes:advancedmotor", "facing=west")));

            Map<String, SocketPartOutcome> mOk = new LinkedHashMap<String, SocketPartOutcome>();
            mOk.put("s0", resolver.resolve("stellurgy:cuttingmachine", s0,
                    new PartVisualKey("libvulpes:motor", "facing=north")));
            mOk.put("s1", resolver.resolve("stellurgy:cuttingmachine", s1,
                    new PartVisualKey("libvulpes:elitemotor", "facing=east")));

            Map<String, SocketPartOutcome> mEmpty = new LinkedHashMap<String, SocketPartOutcome>();
            mEmpty.put("s0", SocketPartOutcome.failed("stellurgy:cuttingmachine", "s0", null,
                    SocketPartOutcome.REASON_EMPTY_OCCUPANT));
            mEmpty.put("s1", SocketPartOutcome.failed("stellurgy:cuttingmachine", "s1", null,
                    SocketPartOutcome.REASON_EMPTY_OCCUPANT));

            Map<String, SocketPartOutcome> mMixedEmptyAndFail = new LinkedHashMap<String, SocketPartOutcome>();
            mMixedEmptyAndFail.put("s0", mEmpty.get("s0"));
            mMixedEmptyAndFail.put("s1", mFail2.get("s1"));

            List<SocketSnapshot> snaps = new ArrayList<SocketSnapshot>();
            snaps.add(tracker.advance(1L, mFail));  // rev 1: failure -> warn #1
            snaps.add(snaps.get(0));                // same snapshot object again -> no warn
            snaps.add(tracker.advance(1L, mFail));  // equal canonical -> same revision 1 -> no warn
            snaps.add(tracker.advance(1L, mOk));    // rev 2: all success -> no warn
            snaps.add(tracker.advance(1L, mFail));  // rev 3: failure again -> warn #2
            snaps.add(tracker.advance(1L, mEmpty)); // rev 4: pure EMPTY_OCCUPANT -> explicit non-success, no warn
            snaps.add(tracker.advance(1L, mEmpty)); // rev 4 unchanged -> no warn
            snaps.add(tracker.advance(1L, mMixedEmptyAndFail)); // rev 5: EMPTY + real failure -> warn #3 once
            snaps.add(snaps.get(snaps.size() - 1)); // same rev 5 again -> no warn
            snaps.add(tracker.advance(2L, mFail2)); // rev 6: spec generation bump with failure -> warn #4

            long modelLastLoggedRev = -1L;
            int modelWarnings = 0;
            for (SocketSnapshot snap : snaps) {
                boolean hasRealFailure = false;
                for (SocketPartOutcome o : snap.getOutcomes()) {
                    if (!o.isSuccess() && !SocketPartOutcome.REASON_EMPTY_OCCUPANT.equals(o.getReasonCode())) {
                        hasRealFailure = true;
                    }
                }
                boolean expectWarnCall = false;
                if (hasRealFailure && snap.getRevision() != modelLastLoggedRev) {
                    expectWarnCall = true;
                    modelLastLoggedRev = snap.getRevision();
                    modelWarnings++;
                }
                boolean actual = reporter.reportIfNewRevision(snap, sink);
                if (actual != expectWarnCall || warnings.size() != modelWarnings) {
                    oracleOk = false;
                }
                for (String w : warnings) {
                    if (w == null || w.trim().isEmpty()) {
                        oracleOk = false;
                    }
                }
            }

            // Every failed outcome is explicit in snapshots: non-success, null model, non-blank reason, carries ids/key;
            // EMPTY_OCCUPANT outcomes also non-success with null model (never masquerading as empty-slot success).
            for (SocketSnapshot snap : snaps) {
                for (SocketPartOutcome o : snap.getOutcomes()) {
                    if (!o.isSuccess()) {
                        boolean shapeOk = o.getModel() == null
                                && o.getReasonCode() != null && !o.getReasonCode().trim().isEmpty()
                                && "stellurgy:cuttingmachine".equals(o.getMachineId())
                                && (("s0".equals(o.getSocketId()) || "s1".equals(o.getSocketId())));
                        if (!shapeOk) {
                            oracleOk = false;
                        }
                    }
                }
            }
            SocketPartOutcome firstFail = snaps.get(0).getOutcomes().get(0);
            if (firstFail.getKey() == null
                    || !"libvulpes:not-a-part".equals(firstFail.getKey().getRegistryId())
                    || firstFail.getKey().getVariant() == null) {
                oracleOk = false;
            }
        } catch (RuntimeException e) {
            oracleOk = false;
        }

        if (!oracleOk) {
            failed.add("V_REPORTER_ORACLE");
        }
        assertTrue("INV-CLR-49 reporter/snapshot failures: " + distinct(failed), failed.isEmpty());
    }
}
