package dev.stannismod.stellurgy.test.unit;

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
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.dirs;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.lowers;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.motorSocket;
import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.readRes;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] law INV-CLR-50 (immutable revisioned snapshots) in client-render cluster.
 * What this class cannot see: concurrent render-thread reads of a published snapshot inside a live
 * client frame (covered structurally by unmodifiable snapshot copies and by client INV-CLR-55).
 */
public class SocketRevisionSnapshotLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    @Test
    @Pins("INV-CLR-50")
    @RedWitness(member = "SocketRevisionTracker#advance", verdict = "V_REVISION_ORACLE",
            note = "changed nextRevision increment in advance from +1L to +2L", fails = "V_REVISION_ORACLE", on = "2026-12-25")
    @RedWitness(member = "SocketRevisionTracker#advance", verdict = "V_MISSING_SOCKET_REFUSED",
            note = "changed missing-socket IllegalArgumentException message to omit the missing socket id", fails = "V_MISSING_SOCKET_REFUSED", on = "2026-12-25")
    public void revisionTrackerFollowsCanonicalRulesEveryAdvance() {
        List<String> failed = new ArrayList<String>();
        List<SocketSpec> declared = Arrays.asList(
                motorSocket("zeta", Arrays.asList("motor"), SizeClass.CELL),
                motorSocket("alpha", Arrays.asList("motor"), SizeClass.CELL),
                motorSocket("mid", Arrays.asList("motor"), SizeClass.CELL));
        List<String> declaredOrder = Arrays.asList("zeta", "alpha", "mid");
        SocketRevisionTracker tracker = new SocketRevisionTracker(declared);

        List<PartDescriptor> parts = VisualSpecCodec.parseSocketFragment(readRes("assets/stellurgy/machine_visuals/fragments/motor_cell.json")).getParts();
        PartVisualResolver resolver = new PartVisualResolver(parts);
        String[] low = lowers();
        String[] dirNames = dirs();

        List<Map<String, SocketPartOutcome>> calls = new ArrayList<Map<String, SocketPartOutcome>>();
        List<Long> gens = new ArrayList<Long>();
        long gen = 1L;

        Map<String, SocketPartOutcome> base = new HashMap<String, SocketPartOutcome>();
        base.put("zeta", outcomeFor(resolver, "zeta", "libvulpes:" + low[0], "facing=" + dirNames[0]));
        base.put("alpha", outcomeFor(resolver, "alpha", "libvulpes:" + low[1], "facing=" + dirNames[1]));
        base.put("mid", outcomeFor(resolver, "mid", "libvulpes:" + low[2], "facing=" + dirNames[2]));

        // 1. First publication in unordered HashMap.
        calls.add(new HashMap<String, SocketPartOutcome>(base));
        gens.add(gen);

        // 2. Same canonical content in reversed LinkedHashMap and reverse-sorted TreeMap (reordered externally).
        Map<String, SocketPartOutcome> revLinked = new LinkedHashMap<String, SocketPartOutcome>();
        revLinked.put("mid", base.get("mid"));
        revLinked.put("alpha", base.get("alpha"));
        revLinked.put("zeta", base.get("zeta"));
        calls.add(revLinked);
        gens.add(gen);

        TreeMap<String, SocketPartOutcome> revTree = new TreeMap<String, SocketPartOutcome>(Collections.reverseOrder());
        revTree.putAll(base);
        calls.add(revTree);
        gens.add(gen);

        // 3. Extra undeclared map key only -> declared content unchanged.
        Map<String, SocketPartOutcome> withExtra = new HashMap<String, SocketPartOutcome>(base);
        withExtra.put("extra-undeclared", outcomeFor(resolver, "extra-undeclared", "libvulpes:" + low[3], "facing=west"));
        calls.add(withExtra);
        gens.add(gen);

        // 4. Several external edits coalesced before ONE advance call -> exactly one +1 transition.
        Map<String, SocketPartOutcome> coalesced = new HashMap<String, SocketPartOutcome>(base);
        coalesced.put("zeta", outcomeFor(resolver, "zeta", "libvulpes:" + low[3], "facing=north"));
        coalesced.put("alpha", outcomeFor(resolver, "alpha", "libvulpes:" + low[2], "facing=south"));
        coalesced.put("mid", outcomeFor(resolver, "mid", "libvulpes:" + low[1], "facing=east"));
        calls.add(coalesced);
        gens.add(gen);

        // 5. Spec generation change only -> +1.
        gen += 17L;
        calls.add(new HashMap<String, SocketPartOutcome>(coalesced));
        gens.add(gen);

        // 6. Revert content back to step-0 content -> previous + 1 (never reuses old revision or drops to 1).
        calls.add(new HashMap<String, SocketPartOutcome>(base));
        gens.add(gen);

        // 7. Seeded 80-step stream varying 0..3 sockets and/or spec generation, with shuffled input map orders.
        Random rng = new Random(505050L);
        Map<String, SocketPartOutcome> stream = new HashMap<String, SocketPartOutcome>(base);
        for (int s = 0; s < 80; s++) {
            Map<String, SocketPartOutcome> next = new HashMap<String, SocketPartOutcome>(stream);
            int nEdits = rng.nextInt(4);
            for (int e = 0; e < nEdits; e++) {
                String sid = declaredOrder.get(rng.nextInt(declaredOrder.size()));
                next.put(sid, outcomeFor(resolver, sid, "libvulpes:" + low[rng.nextInt(4)],
                        "facing=" + dirNames[rng.nextInt(4)]));
            }
            if (rng.nextInt(5) == 0) {
                gen = gen + 1L + rng.nextInt(3);
            }
            stream = next;
            List<String> shuffledKeys = new ArrayList<String>(declaredOrder);
            Collections.shuffle(shuffledKeys, rng);
            Map<String, SocketPartOutcome> input = rng.nextBoolean()
                    ? new LinkedHashMap<String, SocketPartOutcome>() : new TreeMap<String, SocketPartOutcome>();
            for (String k : shuffledKeys) {
                input.put(k, next.get(k));
            }
            calls.add(input);
            gens.add(gen);
        }

        long expectedRevision = 0L;
        String oracleCanonical = null;
        Map<String, SocketPartOutcome> oracleCurrentOutcomes = null;
        boolean oracleOk = true;
        boolean orderViewOk = true;

        for (int i = 0; i < calls.size(); i++) {
            Map<String, SocketPartOutcome> mapIn = calls.get(i);
            long g = gens.get(i);
            // Independent canonical encoding from contract: sorted socket ids with their outcome's value fields,
            // plus spec generation; written with length prefixes (never calls outcomeIdentity()).
            List<String> sortedIds = new ArrayList<String>(declaredOrder);
            Collections.sort(sortedIds);
            StringBuilder cb = new StringBuilder();
            appendField(cb, String.valueOf(g));
            for (String sid : sortedIds) {
                SocketPartOutcome o = mapIn.get(sid);
                String keyId = o.getKey() == null ? null : o.getKey().getRegistryId();
                String keyVar = o.getKey() == null ? null : o.getKey().getVariant();
                String body = (o.isSuccess() ? "S" : "F") + "|" + nz(o.getModel()) + "|"
                        + (o.getBand() == null ? "-" : o.getBand().name()) + "|" + o.getExpectedTriangles() + "|"
                        + nz(o.getReasonCode()) + "|" + nz(keyId) + "|" + nz(keyVar);
                appendField(cb, sid);
                appendField(cb, body);
            }
            String cStr = cb.toString();
            if (i == 0) {
                expectedRevision = 1L;
            } else if (!cStr.equals(oracleCanonical)) {
                expectedRevision = expectedRevision + 1L;
            }
            if (oracleCurrentOutcomes == null || !cStr.equals(oracleCanonical)) {
                oracleCurrentOutcomes = new HashMap<String, SocketPartOutcome>();
                for (String sid : declaredOrder) {
                    oracleCurrentOutcomes.put(sid, mapIn.get(sid));
                }
            }
            oracleCanonical = cStr;

            try {
                SocketSnapshot snap = tracker.advance(g, mapIn);
                if (snap.getRevision() != expectedRevision || snap.getSpecGeneration() != g) {
                    oracleOk = false;
                }
                List<SocketPartOutcome> view = snap.getOutcomes();
                if (view == null || view.size() != declaredOrder.size()) {
                    orderViewOk = false;
                } else {
                    for (int k = 0; k < declaredOrder.size(); k++) {
                        if (!declaredOrder.get(k).equals(view.get(k).getSocketId())
                                || !sameOutcomeValue(view.get(k), oracleCurrentOutcomes.get(declaredOrder.get(k)))) {
                            orderViewOk = false;
                        }
                    }
                }
            } catch (RuntimeException e) {
                oracleOk = false;
                orderViewOk = false;
            }
        }

        if (!oracleOk || calls.size() != 87) {
            failed.add("V_REVISION_ORACLE");
        }
        if (!orderViewOk) {
            failed.add("V_REVISION_ORACLE");
        }

        // Missing declared socket outcome refused by IllegalArgumentException naming missing socket id.
        boolean missingNamed = false;
        try {
            Map<String, SocketPartOutcome> bad = new HashMap<String, SocketPartOutcome>();
            bad.put("zeta", base.get("zeta"));
            tracker.advance(99L, bad);
        } catch (IllegalArgumentException e) {
            missingNamed = e.getMessage() != null && e.getMessage().contains("alpha");
        }
        if (!missingNamed) {
            failed.add("V_MISSING_SOCKET_REFUSED");
        }

        // Failed outcome identity includes failure reason: same key, different failure reason -> +1.
        SocketRevisionTracker failTracker = new SocketRevisionTracker(Arrays.asList(declared.get(0)));
        Map<String, SocketPartOutcome> fA = new HashMap<String, SocketPartOutcome>();
        fA.put("zeta", SocketPartOutcome.failed("m", "zeta", new PartVisualKey("libvulpes:x", "facing=north"), "UNKNOWN_ID"));
        Map<String, SocketPartOutcome> fB = new HashMap<String, SocketPartOutcome>();
        fB.put("zeta", SocketPartOutcome.failed("m", "zeta", new PartVisualKey("libvulpes:x", "facing=north"), "ROLE_MISMATCH"));
        SocketSnapshot sA = failTracker.advance(1L, fA);
        SocketSnapshot sB = failTracker.advance(1L, fB);
        if (sB.getRevision() != sA.getRevision() + 1L) {
            failed.add("V_REVISION_ORACLE");
        }

        assertTrue("INV-CLR-50 revision tracker failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-50")
    @RedWitness(member = "SocketSnapshot#SocketSnapshot", verdict = "V_SNAPSHOT_IMMUTABLE",
            note = "stored caller outcomes list directly in SocketSnapshot without defensive copy or unmodifiable wrapper", fails = "V_SNAPSHOT_IMMUTABLE", on = "2026-12-25")
    public void snapshotImmutableAgainstMutations() {
        List<String> failed = new ArrayList<String>();
        SocketSpec s0 = motorSocket("first", Arrays.asList("motor"), SizeClass.CELL);
        SocketSpec s1 = motorSocket("second", Arrays.asList("motor"), SizeClass.CELL);
        List<SocketSpec> declaredList = new ArrayList<SocketSpec>(Arrays.asList(s0, s1));
        SocketRevisionTracker tracker = new SocketRevisionTracker(declaredList);

        PartVisualKey key = new PartVisualKey("libvulpes:motor", "facing=north");
        SocketPartOutcome o0 = SocketPartOutcome.resolved("m", "first", key,
                "libvulpes:models/block/models/motor.obj", PartBand.V0, 168);
        SocketPartOutcome o1 = SocketPartOutcome.resolved("m", "second", key,
                "libvulpes:models/block/models/advancedmotor.obj", PartBand.V1, 192);

        Map<String, SocketPartOutcome> map = new HashMap<String, SocketPartOutcome>();
        map.put("first", o0);
        map.put("second", o1);
        SocketSnapshot snap = tracker.advance(10L, map);
        long revAtPublish = snap.getRevision();

        boolean ok = true;
        // Mutate input map after advance.
        map.clear();
        map.put("first", o1);
        map.put("extra", o0);
        if (snap.getRevision() != revAtPublish || snap.getOutcomes().size() != 2
                || snap.getOutcomes().get(0) != o0 || snap.getOutcomes().get(1) != o1) {
            ok = false;
        }

        // Mutate input declared list after tracker construction -> subsequent advance still uses original ids.
        declaredList.clear();
        SocketPartOutcome oFirstAlt = SocketPartOutcome.resolved("m", "first", key,
                "libvulpes:models/block/models/enhancedmotor.obj", PartBand.V2, 184);
        Map<String, SocketPartOutcome> map2 = new HashMap<String, SocketPartOutcome>();
        map2.put("first", oFirstAlt);
        map2.put("second", o1);
        try {
            SocketSnapshot snap2 = tracker.advance(10L, map2);
            if (snap2.getRevision() != revAtPublish + 1L || snap2.getOutcomes().size() != 2
                    || !"first".equals(snap2.getOutcomes().get(0).getSocketId())
                    || !"second".equals(snap2.getOutcomes().get(1).getSocketId())
                    || snap.getOutcomes().size() != 2 || snap.getOutcomes().get(0) != o0) {
                ok = false;
            }
        } catch (RuntimeException e) {
            ok = false;
        }

        // Mutating returned view is refused and leaves snapshot unchanged.
        List<SocketPartOutcome> view = snap.getOutcomes();
        try {
            view.clear();
            ok = false;
        } catch (UnsupportedOperationException expected) {
            // refused
        } catch (RuntimeException other) {
            ok = false;
        }
        try {
            view.remove(0);
            ok = false;
        } catch (UnsupportedOperationException expected) {
            // refused
        } catch (RuntimeException other) {
            ok = false;
        }
        try {
            view.set(0, o1);
            ok = false;
        } catch (UnsupportedOperationException expected) {
            // refused
        } catch (RuntimeException other) {
            ok = false;
        }
        try {
            view.add(o0);
            ok = false;
        } catch (UnsupportedOperationException expected) {
            // refused
        } catch (RuntimeException other) {
            ok = false;
        }
        if (snap.getOutcomes().size() != 2 || snap.getOutcomes().get(0) != o0 || snap.getOutcomes().get(1) != o1) {
            ok = false;
        }

        if (!ok) {
            failed.add("V_SNAPSHOT_IMMUTABLE");
        }
        assertTrue("INV-CLR-50 snapshot immutability failures: " + distinct(failed), failed.isEmpty());
    }

    private static boolean sameOutcomeValue(SocketPartOutcome a, SocketPartOutcome b) {
        if (a == null || b == null) {
            return a == b;
        }
        boolean keysEq = a.getKey() == null ? b.getKey() == null : a.getKey().equals(b.getKey());
        return a.isSuccess() == b.isSuccess()
                && (a.getModel() == null ? b.getModel() == null : a.getModel().equals(b.getModel()))
                && a.getBand() == b.getBand()
                && a.getExpectedTriangles() == b.getExpectedTriangles()
                && (a.getReasonCode() == null ? b.getReasonCode() == null : a.getReasonCode().equals(b.getReasonCode()))
                && keysEq;
    }

    private static String nz(String s) {
        return s == null ? "<null>" : s;
    }

    private static void appendField(StringBuilder sb, String value) {
        sb.append(value.length()).append(':').append(value).append(';');
    }

    private static SocketPartOutcome outcomeFor(PartVisualResolver resolver, String socketId, String id, String variant) {
        SocketSpec sock = motorSocket(socketId, Arrays.asList("motor"), SizeClass.CELL);
        return resolver.resolve("stellurgy:cuttingmachine", sock, new PartVisualKey(id, variant));
    }
}
