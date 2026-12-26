package dev.stannismod.stellurgy.test.unit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;
import dev.stannismod.stellurgy.client.render.socket.CompositionFailureReporter;
import dev.stannismod.stellurgy.client.render.socket.PartBand;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.PartVisualKey;
import dev.stannismod.stellurgy.client.render.socket.PartVisualResolver;
import dev.stannismod.stellurgy.client.render.socket.SizeClass;
import dev.stannismod.stellurgy.client.render.socket.SocketFragment;
import dev.stannismod.stellurgy.client.render.socket.SocketFragmentLibrary;
import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.SocketRevisionTracker;
import dev.stannismod.stellurgy.client.render.socket.SocketSnapshot;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.client.render.socket.VisualSpecCodec;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableDetailCatalogue;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
 * Pure [SYS] law INV-CLR-49 (part identity and non-substituting resolution) and INV-CLR-57 (socket
 * fragment library validation and refusal codes) in client-render cluster.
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
            realParts = VisualSpecCodec.parseSocketFragment(readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json")).getParts();
        } catch (RuntimeException e) {
            assertTrue("INV-CLR-49 motor_cell fragment parse failed: " + e.getMessage(), false);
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
            List<PartDescriptor> parts = VisualSpecCodec.parseSocketFragment(readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json")).getParts();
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

    /**
     * INV-CLR-57: SocketFragmentLibrary load/validation/refusal isolation, exact reason codes,
     * role/size/palette/envelope/group/budget audit codes and self/cross-fragment collisions.
     */
    @Test
    @Pins("INV-CLR-57")
    @RedWitness(member = "SocketFragmentLibrary#fragmentForRoles", verdict = "V_LIB_VALID_LOAD_AND_LOOKUP",
            note = "in fragmentForRoles removed empty-roles early null return so empty role list matched a fragment",
            fails = "V_LIB_VALID_LOAD_AND_LOOKUP", on = "2026-12-26")
    @RedWitness(member = "SocketFragmentLibrary#validateFragment", verdict = "V_LIB_CODEC_AND_ORIGIN_REFUSALS",
            note = "in validateFragment changed cell origin || chain to && so cell [1,0,0] passed",
            fails = "V_LIB_CODEC_AND_ORIGIN_REFUSALS", on = "2026-12-26")
    @RedWitness(member = "SocketFragmentLibrary#isKnownVisualRole", verdict = "V_LIB_ROLE_AND_SIZE_REFUSALS",
            note = "in isKnownVisualRole default branch accepted roles starting with quantum",
            fails = "V_LIB_ROLE_AND_SIZE_REFUSALS", on = "2026-12-26")
    @RedWitness(member = "SocketFragmentLibrary#validateFragment", verdict = "V_LIB_DESCRIPTOR_FIELD_REFUSALS",
            note = "in validateFragment replaced empty variants guard with size < 0 so empty variants passed",
            fails = "V_LIB_DESCRIPTOR_FIELD_REFUSALS", on = "2026-12-26")
    @RedWitness(member = "SocketFragmentLibrary#validateFragment", verdict = "V_LIB_AUDIT_AND_BUDGET_REFUSALS",
            note = "in validateFragment replaced audit failure reasonCode with FRAGMENT_SCHEMA_INVALID",
            fails = "V_LIB_AUDIT_AND_BUDGET_REFUSALS", on = "2026-12-26")
    @RedWitness(member = "SocketFragmentLibrary#checkEnvelopeAndGroups", verdict = "V_LIB_ENVELOPE_AND_GROUP_REFUSALS",
            note = "in checkEnvelopeAndGroups added 100 blocks to envelope max x/y/z tolerance",
            fails = "V_LIB_ENVELOPE_AND_GROUP_REFUSALS", on = "2026-12-26")
    @RedWitness(member = "SocketFragmentLibrary#validateFragment", verdict = "V_LIB_CROSS_FRAGMENT_COLLISION",
            note = "in validateFragment changed cross-fragment resolution failure guard to resolved == null",
            fails = "V_LIB_CROSS_FRAGMENT_COLLISION", on = "2026-12-26")
    public void fragmentLibraryRefusalsAreNamedAndIsolated() {
        List<String> failed = new ArrayList<String>();
        final Map<String, String> baseAssets = seedFragmentAssets();

        boolean vLookup = true;
        try {
            final VariableDetailCatalogue.AssetTextLookup lookup = lookupOf(baseAssets);
            if (!throwsIaeLib(new Runnable() {
                @Override
                public void run() {
                    SocketFragmentLibrary.load(null, lookup);
                }
            }) || !throwsIaeLib(new Runnable() {
                @Override
                public void run() {
                    SocketFragmentLibrary.load(Arrays.asList("motor_cell"), null);
                }
            }) || !throwsIaeLib(new Runnable() {
                @Override
                public void run() {
                    SocketFragmentLibrary.load(Arrays.asList("motor_cell", " "), lookup);
                }
            }) || !throwsIaeLib(new Runnable() {
                @Override
                public void run() {
                    SocketFragmentLibrary.load(Arrays.asList((String) null), lookup);
                }
            })) {
                vLookup = false;
            }
            SocketFragmentLibrary empty = SocketFragmentLibrary.empty();
            if (empty.getFragment("motor_cell") != null || empty.fragmentForRoles(Arrays.asList("motor")) != null
                    || !empty.getParts().isEmpty() || !empty.getRefusals().isEmpty()) {
                vLookup = false;
            }
            SocketFragmentLibrary lib = SocketFragmentLibrary.load(
                    Arrays.asList("turret_feed", "motor_cell"), lookup);
            SocketFragment feedFrag = lib.getFragment("turret_feed");
            SocketFragment motorFrag = lib.getFragment("motor_cell");
            if (feedFrag == null || motorFrag == null || !lib.getRefusals().isEmpty()
                    || lib.getParts().size() != feedFrag.getParts().size() + motorFrag.getParts().size()
                    || lib.getParts().isEmpty()) {
                vLookup = false;
            } else {
                for (int i = 0; i < feedFrag.getParts().size(); i++) {
                    if (lib.getParts().get(i) != feedFrag.getParts().get(i)) {
                        vLookup = false;
                    }
                }
                for (int j = 0; j < motorFrag.getParts().size(); j++) {
                    if (lib.getParts().get(feedFrag.getParts().size() + j) != motorFrag.getParts().get(j)) {
                        vLookup = false;
                    }
                }
            }
            if (!throwsUoeLib(new Runnable() {
                @Override
                public void run() {
                    lib.getParts().add(lib.getParts().get(0));
                }
            })) {
                vLookup = false;
            }
            SocketFragmentLibrary refusedLib = SocketFragmentLibrary.load(
                    Arrays.asList("absent_fragment"), lookup);
            if (!throwsUoeLib(new Runnable() {
                @Override
                public void run() {
                    refusedLib.getRefusals().add(refusedLib.getRefusals().get(0));
                }
            })) {
                vLookup = false;
            }
            SocketFragmentLibrary solo = SocketFragmentLibrary.load(
                    Collections.singletonList("motor_cell"), lookup);
            if (solo.getFragment("motor_cell") == null
                    || solo.fragmentForRoles(Collections.<String>emptyList()) != null
                    || solo.fragmentForRoles(Arrays.asList("motor")) != solo.getFragment("motor_cell")
                    || lib.fragmentForRoles(null) != null || lib.fragmentForRoles(new ArrayList<String>()) != null
                    || lib.fragmentForRoles(Arrays.asList("motor")) != motorFrag
                    || lib.fragmentForRoles(Arrays.asList("feed")) != feedFrag
                    || lib.fragmentForRoles(Arrays.asList("motor", "feed")) != null
                    || lib.fragmentForRoles(Arrays.asList("coil")) != null) {
                vLookup = false;
            }
        } catch (RuntimeException e) {
            vLookup = false;
        }
        if (!vLookup) {
            failed.add("V_LIB_VALID_LOAD_AND_LOOKUP");
        }

        boolean vSchema = true;
        try {
            String motorJson = readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json");
            List<String[]> cases = new ArrayList<String[]>();
            cases.add(new String[]{"missing_json", null});
            cases.add(new String[]{"blank_json", "  "});
            cases.add(new String[]{"bad_syntax", "not json {"});
            cases.add(new String[]{"version2", setField(namedFragment(motorJson, "version2"), "version", new JsonPrimitive(2))});
            JsonArray twoSock = new JsonArray();
            JsonObject baseObj = jparseObj(namedFragment(motorJson, "two_sockets"));
            twoSock.add(jparseObj(baseObj.getAsJsonArray("sockets").get(0).toString()));
            twoSock.add(jparseObj(baseObj.getAsJsonArray("sockets").get(0).toString()));
            cases.add(new String[]{"two_sockets", setField(namedFragment(motorJson, "two_sockets"), "sockets", twoSock)});
            cases.add(new String[]{"bad_frame", setSlotField(namedFragment(motorJson, "bad_frame"), "frame", new JsonPrimitive("DIAGONAL"))});
            cases.add(new String[]{"bad_size", setSlotField(namedFragment(motorJson, "bad_size"), "sizeClass", new JsonPrimitive("fragment"))});
            cases.add(new String[]{"bad_basis", setSlotField(namedFragment(motorJson, "bad_basis"), "forward", jsonInts(0, 1, 0))});
            JsonObject eqEnv = new JsonObject();
            eqEnv.add("min", jsonInts(0, 0, 0));
            eqEnv.add("max", jsonInts(0, 0, 0));
            cases.add(new String[]{"bad_env_shape", setSlotField(namedFragment(motorJson, "bad_env_shape"), "envelope", eqEnv)});
            cases.add(new String[]{"name_mismatch", setField(namedFragment(motorJson, "name_mismatch"), "fragment", new JsonPrimitive("motor_cell"))});
            cases.add(new String[]{"non_origin_cell", setSlotField(namedFragment(motorJson, "non_origin_cell"), "cell", jsonInts(1, 0, 0))});
            cases.add(new String[]{"empty_parts", setField(namedFragment(motorJson, "empty_parts"), "parts", new JsonArray())});
            String[] expectedCodes = {
                    "FRAGMENT_MISSING", "FRAGMENT_MISSING", "FRAGMENT_SCHEMA_INVALID",
                    "FRAGMENT_SCHEMA_INVALID", "FRAGMENT_SCHEMA_INVALID", "FRAGMENT_SCHEMA_INVALID",
                    "FRAGMENT_SCHEMA_INVALID", "FRAGMENT_SCHEMA_INVALID", "FRAGMENT_SCHEMA_INVALID",
                    "FRAGMENT_NAME_MISMATCH", "FRAGMENT_CELL_NOT_ORIGIN", "FRAGMENT_PARTS_EMPTY"
            };
            for (int i = 0; i < cases.size(); i++) {
                Map<String, String> m = new LinkedHashMap<>(baseAssets);
                if (cases.get(i)[1] != null) {
                    m.put(SocketFragmentLibrary.FRAGMENT_ASSET_DIR + cases.get(i)[0] + ".json", cases.get(i)[1]);
                }
                if (!singleRefusal(m, cases.get(i)[0], expectedCodes[i])) {
                    vSchema = false;
                }
            }
            SocketFragmentLibrary isolated = SocketFragmentLibrary.load(
                    Arrays.asList("non_origin_cell", "motor_cell"),
                    lookupOf(withAsset(baseAssets, SocketFragmentLibrary.FRAGMENT_ASSET_DIR
                            + "non_origin_cell.json",
                            setSlotField(namedFragment(motorJson, "non_origin_cell"), "cell", jsonInts(1, 0, 0)))));
            if (isolated.getFragment("motor_cell") == null || isolated.getParts().size() != 4
                    || isolated.getFragment("non_origin_cell") != null
                    || !"FRAGMENT_CELL_NOT_ORIGIN".equals(reasonFor(isolated, "non_origin_cell"))) {
                vSchema = false;
            }
        } catch (RuntimeException e) {
            vSchema = false;
        }
        if (!vSchema) {
            failed.add("V_LIB_CODEC_AND_ORIGIN_REFUSALS");
        }

        boolean vRoles = true;
        try {
            String motorJson = readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json");
            List<String[]> cases = new ArrayList<String[]>();
            cases.add(new String[]{"slot_unknown_role", setSlotField(namedFragment(motorJson, "slot_unknown_role"), "acceptsVisualRoles", jsonStrings("quantum_drive")), "UNKNOWN_VISUAL_ROLE"});
            cases.add(new String[]{"part_unknown_role", setPartField(namedFragment(motorJson, "part_unknown_role"), 0, "role", new JsonPrimitive("quantum_drive")), "UNKNOWN_VISUAL_ROLE"});
            cases.add(new String[]{"part_role_not_accepted", setPartField(namedFragment(motorJson, "part_role_not_accepted"), 0, "role", new JsonPrimitive("feed")), "ROLE_MISMATCH"});
            cases.add(new String[]{"part_size_differs", setPartField(namedFragment(motorJson, "part_size_differs"), 0, "sizeClass", new JsonPrimitive("RUN")), "SIZE_CLASS_MISMATCH"});
            for (String[] c : cases) {
                if (!singleRefusalWithJson(baseAssets, c[0], c[1], c[2])) {
                    vRoles = false;
                }
            }
        } catch (RuntimeException e) {
            vRoles = false;
        }
        if (!vRoles) {
            failed.add("V_LIB_ROLE_AND_SIZE_REFUSALS");
        }

        boolean vFields = true;
        try {
            String motorJson = readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json");
            List<String[]> cases = new ArrayList<String[]>();
            cases.add(new String[]{"part_id_no_colon", setPartField(namedFragment(motorJson, "part_id_no_colon"), 0, "id", new JsonPrimitive("motor")), "INVALID_PART_ID"});
            cases.add(new String[]{"part_id_empty_domain", setPartField(namedFragment(motorJson, "part_id_empty_domain"), 0, "id", new JsonPrimitive(":motor")), "INVALID_PART_ID"});
            cases.add(new String[]{"part_id_empty_path", setPartField(namedFragment(motorJson, "part_id_empty_path"), 0, "id", new JsonPrimitive("libvulpes:")), "INVALID_PART_ID"});
            cases.add(new String[]{"variants_empty", setPartField(namedFragment(motorJson, "variants_empty"), 0, "variants", new JsonArray()), "EMPTY_VARIANTS"});
            cases.add(new String[]{"variants_blank", setPartField(namedFragment(motorJson, "variants_blank"), 0, "variants", jsonStrings("  ")), "EMPTY_VARIANTS"});
            cases.add(new String[]{"model_no_colon", setPartField(namedFragment(motorJson, "model_no_colon"), 0, "model", new JsonPrimitive("motor.obj")), "MODEL_LOCATION_INVALID"});
            cases.add(new String[]{"model_not_obj", setPartField(namedFragment(motorJson, "model_not_obj"), 0, "model", new JsonPrimitive("libvulpes:models/block/models/motor.png")), "MODEL_LOCATION_INVALID"});
            cases.add(new String[]{"model_uppercase", setPartField(namedFragment(motorJson, "model_uppercase"), 0, "model", new JsonPrimitive("libvulpes:models/block/models/MOTOR.obj")), "MODEL_LOCATION_INVALID"});
            String dupInner = namedFragment(motorJson, "dup_model_within");
            JsonObject innerObj = jparseObj(dupInner);
            JsonArray twoParts = new JsonArray();
            JsonElement p0 = innerObj.getAsJsonArray("parts").get(0);
            twoParts.add(jparseObj(p0.toString()));
            twoParts.add(jparseObj(p0.toString()));
            cases.add(new String[]{"dup_model_within", setField(dupInner, "parts", twoParts), "DUPLICATE_FRAGMENT_MODEL"});
            for (String[] c : cases) {
                if (!singleRefusalWithJson(baseAssets, c[0], c[1], c[2])) {
                    vFields = false;
                }
            }
            SocketFragmentLibrary crossDup = SocketFragmentLibrary.load(
                    Arrays.asList("motor_cell", "dup_same_model"),
                    lookupOf(withAsset(baseAssets,
                            SocketFragmentLibrary.FRAGMENT_ASSET_DIR + "dup_same_model.json",
                            namedFragment(motorJson, "dup_same_model"))));
            if (crossDup.getFragment("dup_same_model") != null
                    || crossDup.getFragment("motor_cell") == null || crossDup.getParts().size() != 4
                    || !"DUPLICATE_FRAGMENT_MODEL".equals(reasonFor(crossDup, "dup_same_model"))
                    || !allRefusalsWellFormed(crossDup)) {
                vFields = false;
            }
        } catch (RuntimeException e) {
            vFields = false;
        }
        if (!vFields) {
            failed.add("V_LIB_DESCRIPTOR_FIELD_REFUSALS");
        }

        boolean vAudit = true;
        try {
            String motorJson = readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json");
            SocketFragment parsedMotor = VisualSpecCodec.parseSocketFragment(motorJson);
            PartDescriptor d0 = parsedMotor.getParts().get(0);
            final String d0ObjAsset = VariableDetailCatalogue.assetPathForModel(d0.getModel());
            final String d0MtlAsset = mtlAssetForObj(d0ObjAsset);

            Map<String, String> mBudget = new LinkedHashMap<>(baseAssets);
            putNamedJson(mBudget, setPartField(namedFragment(motorJson, "budget321"), 0, "expectedTriangles", new JsonPrimitive(321)));
            if (!singleRefusal(mBudget, "budget321", "FRAGMENT_BUDGET_EXCEEDED")) {
                vAudit = false;
            }

            Map<String, String> mTris = new LinkedHashMap<>(baseAssets);
            putNamedJson(mTris, setPartField(namedFragment(motorJson, "tri_off"), 0, "expectedTriangles", new JsonPrimitive(d0.getExpectedTriangles() + 1)));
            if (!singleRefusal(mTris, "tri_off", "TRIANGLE_COUNT_MISMATCH")) {
                vAudit = false;
            }

            Map<String, String> mObj = new LinkedHashMap<>(baseAssets);
            putNamedJson(mObj, setPartField(namedFragment(motorJson, "missing_obj_model"), 0, "model", new JsonPrimitive("libvulpes:models/block/models/absent_model_404.obj")));
            if (!singleRefusal(mObj, "missing_obj_model", "MISSING_OBJ")) {
                vAudit = false;
            }

            Map<String, String> mMtl = new LinkedHashMap<>(baseAssets);
            mMtl.remove(d0MtlAsset);
            putNamedJson(mMtl, namedFragment(motorJson, "missing_mtl_model"));
            if (!singleRefusal(mMtl, "missing_mtl_model", "MISSING_MTL")) {
                vAudit = false;
            }

            Map<String, String> mLib = new LinkedHashMap<>(baseAssets);
            String wrongMtlObj = mLib.get(d0ObjAsset).replaceFirst("(?m)^mtllib .*", "mtllib wrong_lib_999.mtl");
            mLib.put(d0ObjAsset, wrongMtlObj);
            putNamedJson(mLib, namedFragment(motorJson, "bad_mtllib"));
            if (!singleRefusal(mLib, "bad_mtllib", "MTLLIB_MISMATCH")) {
                vAudit = false;
            }

            Map<String, String> mFace = new LinkedHashMap<>(baseAssets);
            mFace.put(d0ObjAsset, slashFirstFaceToken(baseAssets.get(d0ObjAsset)));
            putNamedJson(mFace, namedFragment(motorJson, "bad_face"));
            if (!singleRefusal(mFace, "bad_face", "MALFORMED_FACE")) {
                vAudit = false;
            }

            Map<String, String> mPal = new LinkedHashMap<>(baseAssets);
            mPal.put(d0ObjAsset, baseAssets.get(d0ObjAsset).replaceFirst("(?m)^usemtl .*", "usemtl v3_crystal_purple"));
            putNamedJson(mPal, namedFragment(motorJson, "bad_palette"));
            if (!singleRefusal(mPal, "bad_palette", "PALETTE_OUTSIDE_BAND")) {
                vAudit = false;
            }

            Map<String, String> mKd = new LinkedHashMap<>(baseAssets);
            mKd.put(d0MtlAsset, baseAssets.get(d0MtlAsset).replaceAll("(?m)^Kd .*", "Kd 0.123456 0.654321 0.111111"));
            putNamedJson(mKd, namedFragment(motorJson, "bad_kd"));
            if (!singleRefusal(mKd, "bad_kd", "KD_MISMATCH")) {
                vAudit = false;
            }

            SocketFragmentLibrary readFailModelLib = SocketFragmentLibrary.load(
                    Collections.singletonList("read_fail_frag"), new VariableDetailCatalogue.AssetTextLookup() {
                        @Override
                        public String readAsset(String assetPath) {
                            if (d0ObjAsset.equals(assetPath)) {
                                throw new IllegalStateException("simulated model read failure");
                            }
                            if ((SocketFragmentLibrary.FRAGMENT_ASSET_DIR + "read_fail_frag.json").equals(assetPath)) {
                                return namedFragment(motorJson, "read_fail_frag");
                            }
                            return baseAssets.get(assetPath);
                        }
                    });
            if (!"MODEL_AUDIT_READ_FAILED".equals(reasonFor(readFailModelLib, "read_fail_frag"))
                    || readFailModelLib.getFragment("read_fail_frag") != null
                    || !allRefusalsWellFormed(readFailModelLib)) {
                vAudit = false;
            }
            SocketFragmentLibrary throwJsonLib = SocketFragmentLibrary.load(
                    Collections.singletonList("throw_json_frag"), new VariableDetailCatalogue.AssetTextLookup() {
                        @Override
                        public String readAsset(String assetPath) {
                            throw new IllegalStateException("simulated fragment JSON read failure");
                        }
                    });
            if (!"FRAGMENT_MISSING".equals(reasonFor(throwJsonLib, "throw_json_frag"))
                    || !allRefusalsWellFormed(throwJsonLib)) {
                vAudit = false;
            }
        } catch (RuntimeException e) {
            vAudit = false;
        }
        if (!vAudit) {
            failed.add("V_LIB_AUDIT_AND_BUDGET_REFUSALS");
        }

        boolean vGeom = true;
        try {
            String motorJson = readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json");
            JsonObject origSlot = jparseObj(motorJson).getAsJsonArray("sockets").get(0).getAsJsonObject();
            JsonObject oEnv = origSlot.getAsJsonObject("envelope");
            double[] emin = jsonArrayDoubles(oEnv.getAsJsonArray("min"));
            double[] emax = jsonArrayDoubles(oEnv.getAsJsonArray("max"));

            JsonObject narrowMax = new JsonObject();
            narrowMax.add("min", jsonDoubles(emin[0], emin[1], emin[2]));
            narrowMax.add("max", jsonDoubles(emin[0] + 0.25 * (emax[0] - emin[0]), emax[1], emax[2]));
            String nMaxJson = setSlotField(namedFragment(motorJson, "env_narrow_max"), "envelope", narrowMax);
            if (!singleRefusalWithJson(baseAssets, "env_narrow_max", nMaxJson, "ENVELOPE_VIOLATION")) {
                vGeom = false;
            }

            JsonObject narrowMin = new JsonObject();
            narrowMin.add("min", jsonDoubles(emax[0] - 0.25 * (emax[0] - emin[0]), emin[1], emin[2]));
            narrowMin.add("max", jsonDoubles(emax[0], emax[1], emax[2]));
            String nMinJson = setSlotField(namedFragment(motorJson, "env_narrow_min"), "envelope", narrowMin);
            if (!singleRefusalWithJson(baseAssets, "env_narrow_min", nMinJson, "ENVELOPE_VIOLATION")) {
                vGeom = false;
            }

            Map<String, String> mGroups = new LinkedHashMap<>(baseAssets);
            mGroups.put(d0ObjAssetOf(motorJson), commentOutGroups(baseAssets.get(d0ObjAssetOf(motorJson))));
            putNamedJson(mGroups, namedFragment(motorJson, "no_groups"));
            if (!singleRefusal(mGroups, "no_groups", "OBJ_GROUP_MISSING")) {
                vGeom = false;
            }
        } catch (RuntimeException e) {
            vGeom = false;
        }
        if (!vGeom) {
            failed.add("V_LIB_ENVELOPE_AND_GROUP_REFUSALS");
        }

        boolean vColl = true;
        try {
            String motorJson = readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json");
            PartDescriptor p0 = VisualSpecCodec.parseSocketFragment(motorJson).getParts().get(0);
            String copyModel = "libvulpes:models/block/models/motor_dup_copy.obj";
            String copyObjAsset = VariableDetailCatalogue.assetPathForModel(copyModel);
            String copyMtlAsset = mtlAssetForObj(copyObjAsset);
            String origObj = baseAssets.get(VariableDetailCatalogue.assetPathForModel(p0.getModel()));
            String origMtl = baseAssets.get(mtlAssetForObj(VariableDetailCatalogue.assetPathForModel(p0.getModel())));

            Map<String, String> mColl = new LinkedHashMap<>(baseAssets);
            mColl.put(copyObjAsset, origObj.replaceFirst("(?m)^mtllib .*", "mtllib motor_dup_copy.mtl"));
            mColl.put(copyMtlAsset, origMtl);

            // Cross-fragment collision: dup_motor shares (id, variant facing=north, role motor, CELL) with motor_cell.
            String dupCrossJson = namedFragment(motorJson, "dup_motor");
            JsonObject crossRoot = jparseObj(dupCrossJson);
            JsonArray crossParts = new JsonArray();
            JsonObject cp = jparseObj(crossRoot.getAsJsonArray("parts").get(0).toString());
            cp.add("variants", jsonStrings("facing=north"));
            cp.addProperty("model", copyModel);
            crossParts.add(cp);
            crossRoot.add("parts", crossParts);
            mColl.put(SocketFragmentLibrary.FRAGMENT_ASSET_DIR + "dup_motor.json", crossRoot.toString());

            SocketFragmentLibrary crossLib = SocketFragmentLibrary.load(
                    Arrays.asList("motor_cell", "dup_motor"), lookupOf(mColl));
            if (crossLib.getFragment("dup_motor") != null || crossLib.getFragment("motor_cell") == null
                    || crossLib.getParts().size() != 4
                    || !"DUPLICATE_DESCRIPTOR".equals(reasonFor(crossLib, "dup_motor"))
                    || !allRefusalsWellFormed(crossLib)) {
                vColl = false;
            }

            // Self collision inside one fragment between two parts with distinct models.
            String selfJson = namedFragment(motorJson, "self_dup");
            JsonObject selfRoot = jparseObj(selfJson);
            JsonArray selfParts = new JsonArray();
            JsonObject s0 = jparseObj(crossRoot.getAsJsonArray("parts").get(0).toString());
            s0.addProperty("model", p0.getModel());
            JsonObject s1 = jparseObj(crossRoot.getAsJsonArray("parts").get(0).toString());
            selfParts.add(s0);
            selfParts.add(s1);
            selfRoot.add("parts", selfParts);
            if (!singleRefusalWithJson(mColl, "self_dup", selfRoot.toString(), "DUPLICATE_DESCRIPTOR")) {
                vColl = false;
            }

            SocketFragmentLibrary dupIdLib = SocketFragmentLibrary.load(
                    Arrays.asList("motor_cell", "motor_cell"), lookupOf(baseAssets));
            if (dupIdLib.getFragment("motor_cell") == null || dupIdLib.getParts().size() != 4
                    || dupIdLib.getRefusals().size() != 1
                    || !"DUPLICATE_FRAGMENT_ID".equals(reasonFor(dupIdLib, "motor_cell"))
                    || !allRefusalsWellFormed(dupIdLib)) {
                vColl = false;
            }
        } catch (RuntimeException e) {
            vColl = false;
        }
        if (!vColl) {
            failed.add("V_LIB_CROSS_FRAGMENT_COLLISION");
        }
        assertTrue("INV-CLR-57 fragment library refusal failures: " + distinct(failed), failed.isEmpty());
    }

    private static String d0ObjAssetOf(String motorJson) {
        return VariableDetailCatalogue.assetPathForModel(
                VisualSpecCodec.parseSocketFragment(motorJson).getParts().get(0).getModel());
    }

    private static Map<String, String> seedFragmentAssets() {
        Map<String, String> m = new LinkedHashMap<>();
        String[] fids = {"motor_cell", "turret_feed"};
        for (String fid : fids) {
            String rel = "assets/stellurgy/machine_visuals/fragments/" + fid + ".json";
            String text = readRes(rel);
            m.put(SocketFragmentLibrary.FRAGMENT_ASSET_DIR + fid + ".json", text);
            SocketFragment frag = VisualSpecCodec.parseSocketFragment(text);
            for (PartDescriptor p : frag.getParts()) {
                String objAsset = VariableDetailCatalogue.assetPathForModel(p.getModel());
                m.put(objAsset, readRes(objAsset));
                String mtlAsset = mtlAssetForObj(objAsset);
                m.put(mtlAsset, readRes(mtlAsset));
            }
        }
        return m;
    }

    private static String mtlAssetForObj(String objAsset) {
        int slash = objAsset.lastIndexOf('/');
        String file = objAsset.substring(slash + 1);
        String stem = file.substring(0, file.lastIndexOf('.'));
        return objAsset.substring(0, slash + 1) + stem + ".mtl";
    }

    private static VariableDetailCatalogue.AssetTextLookup lookupOf(final Map<String, String> assets) {
        return new VariableDetailCatalogue.AssetTextLookup() {
            @Override
            public String readAsset(String assetPath) {
                return assets.get(assetPath);
            }
        };
    }

    private static Map<String, String> withAsset(Map<String, String> base, String path, String value) {
        Map<String, String> copy = new LinkedHashMap<>(base);
        copy.put(path, value);
        return copy;
    }

    private static void putNamedJson(Map<String, String> assets, String fragmentJson) {
        String fid = jparseObj(fragmentJson).get("fragment").getAsString();
        assets.put(SocketFragmentLibrary.FRAGMENT_ASSET_DIR + fid + ".json", fragmentJson);
    }

    private static String namedFragment(String base, String fid) {
        return setField(base, "fragment", new JsonPrimitive(fid));
    }

    private static String setField(String base, String key, JsonElement value) {
        JsonObject r = jparseObj(base);
        r.add(key, value);
        return r.toString();
    }

    private static String setSlotField(String base, String key, JsonElement value) {
        JsonObject r = jparseObj(base);
        r.getAsJsonArray("sockets").get(0).getAsJsonObject().add(key, value);
        return r.toString();
    }

    private static String setPartField(String base, int idx, String key, JsonElement value) {
        JsonObject r = jparseObj(base);
        r.getAsJsonArray("parts").get(idx).getAsJsonObject().add(key, value);
        return r.toString();
    }

    private static JsonObject jparseObj(String json) {
        return new JsonParser().parse(json).getAsJsonObject();
    }

    private static JsonArray jsonStrings(String... values) {
        JsonArray arr = new JsonArray();
        for (String v : values) {
            arr.add(new JsonPrimitive(v));
        }
        return arr;
    }

    private static JsonArray jsonInts(int a, int b, int c) {
        JsonArray arr = new JsonArray();
        arr.add(new JsonPrimitive(a));
        arr.add(new JsonPrimitive(b));
        arr.add(new JsonPrimitive(c));
        return arr;
    }

    private static JsonArray jsonDoubles(double a, double b, double c) {
        JsonArray arr = new JsonArray();
        arr.add(new JsonPrimitive(a));
        arr.add(new JsonPrimitive(b));
        arr.add(new JsonPrimitive(c));
        return arr;
    }

    private static double[] jsonArrayDoubles(JsonArray arr) {
        double[] out = new double[arr.size()];
        for (int i = 0; i < arr.size(); i++) {
            out[i] = arr.get(i).getAsDouble();
        }
        return out;
    }

    private static boolean singleRefusalWithJson(Map<String, String> baseAssets, String fid,
                                                 String json, String expectedCode) {
        Map<String, String> m = withAsset(baseAssets,
                SocketFragmentLibrary.FRAGMENT_ASSET_DIR + fid + ".json", json);
        return singleRefusal(m, fid, expectedCode);
    }

    private static boolean singleRefusal(Map<String, String> assets, String fid, String expectedCode) {
        SocketFragmentLibrary lib = SocketFragmentLibrary.load(Collections.singletonList(fid),
                lookupOf(assets));
        return lib.getFragment(fid) == null && lib.getParts().isEmpty()
                && lib.getRefusals().size() == 1
                && expectedCode.equals(reasonFor(lib, fid)) && allRefusalsWellFormed(lib);
    }

    private static String reasonFor(SocketFragmentLibrary lib, String fid) {
        String code = null;
        for (SocketFragmentLibrary.Refusal r : lib.getRefusals()) {
            if (code == null && fid.equals(r.getFragmentId())) {
                code = r.getReasonCode();
            }
        }
        if (code != null) {
            return code;
        }
        return lib.getFragment(fid) != null ? "<accepted>" : "<none>";
    }

    private static boolean allRefusalsWellFormed(SocketFragmentLibrary lib) {
        for (SocketFragmentLibrary.Refusal r : lib.getRefusals()) {
            if (r.getFragmentId() == null || r.getFragmentId().trim().isEmpty()
                    || r.getReasonCode() == null || r.getReasonCode().trim().isEmpty()
                    || r.getSummary() == null || r.getSummary().trim().isEmpty()
                    || !r.getSummary().contains(r.getFragmentId())) {
                return false;
            }
        }
        return true;
    }

    private static String slashFirstFaceToken(String objText) {
        StringBuilder sb = new StringBuilder();
        boolean replaced = false;
        for (String line : objText.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!replaced && trimmed.startsWith("f ") && line.contains("//")) {
                int idx = line.indexOf("//");
                sb.append(line.substring(0, idx)).append('/').append(line.substring(idx + 2)).append('\n');
                replaced = true;
            } else {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static String commentOutGroups(String objText) {
        StringBuilder sb = new StringBuilder();
        for (String line : objText.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("o ") || trimmed.startsWith("g ")) {
                sb.append("# ").append(line).append('\n');
            } else {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static boolean throwsIaeLib(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException expected) {
            return true;
        } catch (RuntimeException other) {
            return false;
        }
    }

    private static boolean throwsUoeLib(Runnable r) {
        try {
            r.run();
            return false;
        } catch (UnsupportedOperationException expected) {
            return true;
        } catch (RuntimeException other) {
            return false;
        }
    }
}
