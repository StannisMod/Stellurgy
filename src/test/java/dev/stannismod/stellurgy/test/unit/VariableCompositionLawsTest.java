package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.PartBand;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.PartVisualKey;
import dev.stannismod.stellurgy.client.render.socket.SizeClass;
import dev.stannismod.stellurgy.client.render.socket.SocketFragment;
import dev.stannismod.stellurgy.client.render.socket.SocketFragmentLibrary;
import dev.stannismod.stellurgy.client.render.socket.SocketFrame;
import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.client.render.socket.VisualSpecCodec;
import dev.stannismod.stellurgy.client.render.socket.variable.CompositionHash;
import dev.stannismod.stellurgy.client.render.socket.variable.CompositionMemberCell;
import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedComposition;
import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedCompositionResult;
import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedSocket;
import dev.stannismod.stellurgy.client.render.socket.variable.MountFrames;
import dev.stannismod.stellurgy.client.render.socket.variable.ParametricMesh;
import dev.stannismod.stellurgy.client.render.socket.variable.RevisionProducer;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableBudget;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableCompositionGenerator;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableDetailCatalogue;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableFamily;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableRevisionGate;
import dev.stannismod.stellurgy.hyperdrive.ComponentScan;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.util.math.BlockPos;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Pure laws behind variable composition: canonical member identity and hashing (INV-VC-01),
 * shared component scan membership (INV-VC-02), turret mount socket frames (INV-VC-03), turret
 * run provenance and muzzle metadata (INV-VC-04), whole-revision atomic refusals (INV-VC-05),
 * F5 polygon budget boundaries and reporting (INV-VC-06), monotonic producer and revision gate
 * (INV-VC-07), bank sockets and real F7 role table (INV-VC-08), the authored detail catalogue
 * asset audit law (INV-VC-09) and fragment-sourced slot realisation/fallback (INV-CLR-58).
 *
 * <p>What it does not see: live chunk/block walks in a Minecraft world, Forge events or threads,
 * GL display list compilation and drawing, chunk mesh suppression and Netty packet transport.
 * Those are pinned on booted tests by the behavioural clauses of the same subsystem.</p>
 */
public class VariableCompositionLawsTest {

    private static final double EPS = 1.0e-9D;

    /**
     * INV-VC-01 regions: lexicographic order, unmodifiable defensive copy, duplicate/null/blank
     * refusals, permutation invariance, per-field hash sensitivity and sampled injectivity.
     */
    @Test
    @Pins("INV-VC-01")
    @RedWitness(verdict = "canonical order and defensive copy law", member = "CompositionHash#canonical", note = "skipped Collections.sort(copy) in CompositionHash.canonical so canonical order was not sorted", fails = "canonical order expected ", on = "2026-12-26")
    @RedWitness(verdict = "duplicate member position refusal", member = "CompositionHash#canonical", note = "replaced samePosition duplicate check with full-equals in CompositionHash.canonical so two different parts at one cell were not refused", fails = "duplicate position accepted", on = "2026-12-26")
    @RedWitness(verdict = "hash sensitivity to variant field", member = "CompositionHash#hashOfCanonical", note = "replaced per-cell variant framing with constant string in CompositionHash.hashOfCanonical so variant changes did not change hash", fails = "variant change did not change hash", on = "2026-12-26")
    @RedWitness(verdict = "hash permutation invariance", member = "CompositionHash#hash", note = "hashed member cells in input order without canonical sorting in CompositionHash.hash so permutations changed the hash", fails = "permutation 0 changed hash", on = "2026-12-26")
    public void canonicalMemberHashLaws() {
        String barrel = "stellurgy:gunbarrel";
        CompositionMemberCell c0 = new CompositionMemberCell(-2, 0, 0, barrel, "normal");
        CompositionMemberCell c1 = new CompositionMemberCell(-1, 3, 0, barrel, "normal");
        CompositionMemberCell c2 = new CompositionMemberCell(0, -1, 0, "stellurgy:guncooling", "normal");
        CompositionMemberCell c3 = new CompositionMemberCell(0, 0, -5, barrel, "normal");
        CompositionMemberCell c4 = new CompositionMemberCell(4, 1, 2, "stellurgy:gunammofeed", "normal");
        List<CompositionMemberCell> ordered = Arrays.asList(c0, c1, c2, c3, c4);

        List<String> copyProblems = new ArrayList<>();
        List<CompositionMemberCell> input = new ArrayList<>(Arrays.asList(c4, c2, c0, c3, c1));
        List<CompositionMemberCell> canon = CompositionHash.canonical(input);
        if (!canon.equals(ordered)) {
            copyProblems.add("canonical order expected " + ordered + " got " + canon);
        }
        input.clear();
        if (!canon.equals(ordered)) {
            copyProblems.add("canonical list was a live view, not a defensive copy");
        }
        try {
            canon.add(c0);
            copyProblems.add("canonical list accepted add (not unmodifiable)");
        } catch (UnsupportedOperationException expected) {
            // Refused as required.
        }
        // Direct five-field lexicographic comparison, one differing field at a time.
        CompositionMemberCell base = new CompositionMemberCell(1, 2, 3, "a:id", "normal");
        List<CompositionMemberCell> lesser = Arrays.asList(
                new CompositionMemberCell(0, 99, 99, "z:id", "zzz"),
                new CompositionMemberCell(1, 1, 99, "z:id", "zzz"),
                new CompositionMemberCell(1, 2, 2, "z:id", "zzz"),
                new CompositionMemberCell(1, 2, 3, "a:ic", "zzz"),
                new CompositionMemberCell(1, 2, 3, "a:id", "norma"));
        for (int i = 0; i < lesser.size(); i++) {
            CompositionMemberCell l = lesser.get(i);
            if (!(l.compareTo(base) < 0 && base.compareTo(l) > 0 && base.compareTo(base) == 0)) {
                copyProblems.add("compareTo lexicographic field index " + i + " failed");
            }
        }
        expectIAE(copyProblems, "duplicate position accepted",
                new Runnable() {
                    @Override
                    public void run() {
                        CompositionHash.canonical(Arrays.asList(
                                new CompositionMemberCell(5, 6, 7, "stellurgy:gunbarrel", "normal"),
                                new CompositionMemberCell(5, 6, 7, "stellurgy:guncooling", "normal")));
                    }
                });
        expectIAE(copyProblems, "null list accepted", new Runnable() {
            @Override
            public void run() {
                CompositionHash.canonical(null);
            }
        });
        expectIAE(copyProblems, "null element accepted", new Runnable() {
            @Override
            public void run() {
                List<CompositionMemberCell> withNull = new ArrayList<>();
                withNull.add(c0);
                withNull.add(null);
                CompositionHash.canonical(withNull);
            }
        });
        expectIAE(copyProblems, "blank registryId accepted", new Runnable() {
            @Override
            public void run() {
                new CompositionMemberCell(1, 2, 3, "  ", "normal");
            }
        });
        expectIAE(copyProblems, "blank variant accepted", new Runnable() {
            @Override
            public void run() {
                new CompositionMemberCell(1, 2, 3, "stellurgy:gunbarrel", "");
            }
        });
        assertEquals("INV-VC-01 canonical order/copy/refusal law", Collections.<String>emptyList(), copyProblems);

        List<String> hashProblems = new ArrayList<>();
        long baseHash = CompositionHash.hash(ordered);
        if (baseHash != CompositionHash.hashOfCanonical(CompositionHash.canonical(ordered))) {
            hashProblems.add("hash(list) differs from hashOfCanonical(canonical(list))");
        }
        Random rng = new Random(721001L);
        for (int s = 0; s < 30; s++) {
            List<CompositionMemberCell> perm = new ArrayList<>(ordered);
            Collections.shuffle(perm, rng);
            if (CompositionHash.hash(perm) != baseHash) {
                hashProblems.add("permutation " + s + " changed hash");
            }
        }
        List<CompositionMemberCell> changed = new ArrayList<>(ordered);
        changed.set(0, new CompositionMemberCell(-2, 0, 0, "stellurgy:gunbarrel", "otherVariant"));
        if (CompositionHash.hash(changed) == baseHash) {
            hashProblems.add("variant change did not change hash");
        }
        changed = new ArrayList<>(ordered);
        changed.set(1, new CompositionMemberCell(-1, 4, 0, barrel, "normal"));
        if (CompositionHash.hash(changed) == baseHash) {
            hashProblems.add("dy change did not change hash");
        }
        changed = new ArrayList<>(ordered);
        changed.set(2, new CompositionMemberCell(0, -1, 0, barrel, "normal"));
        if (CompositionHash.hash(changed) == baseHash) {
            hashProblems.add("registryId change did not change hash");
        }
        changed = new ArrayList<>(ordered);
        changed.set(3, new CompositionMemberCell(0, 0, -4, barrel, "normal"));
        if (CompositionHash.hash(changed) == baseHash) {
            hashProblems.add("dz change did not change hash");
        }
        changed = new ArrayList<>(ordered);
        changed.set(4, new CompositionMemberCell(5, 1, 2, "stellurgy:gunammofeed", "normal"));
        if (CompositionHash.hash(changed) == baseHash) {
            hashProblems.add("dx change did not change hash");
        }
        Set<Long> seen = new HashSet<>();
        int collisions = 0;
        for (int s = 0; s < 400; s++) {
            List<CompositionMemberCell> set = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                int x = rng.nextInt(61) - 30;
                int y = rng.nextInt(11) - 5;
                int z = rng.nextInt(61) - 30;
                String id = (k % 2 == 0) ? barrel : "stellurgy:guncooling";
                set.add(new CompositionMemberCell(x, y, z + k * 97, id, "normal"));
            }
            if (!seen.add(CompositionHash.hash(set))) {
                collisions++;
            }
        }
        if (collisions != 0) {
            hashProblems.add("sampled 400 distinct sets had " + collisions + " hash collisions");
        }
        assertEquals("INV-VC-01 hash invariance/sensitivity/injectivity law",
                Collections.<String>emptyList(), hashProblems);
    }

    /**
     * INV-VC-02 regions: members() == tallies, six-connected reachability subset, cap = min(cap, R)
     * and truncated() iff R > cap, degenerate inputs, unmodifiable member list and Member getters.
     */
    @Test
    @Pins("INV-VC-02")
    @RedWitness(verdict = "members match tallies and reachable set", member = "ComponentScan#from", note = "skipped adding accepted cells to members list in ComponentScan.from while still tallying counts", fails = "total()=21 vs members 0 vs reachable 21", on = "2026-12-26")
    @RedWitness(verdict = "cap bounds member count at min(cap, reachable)", member = "ComponentScan#from", note = "off-by-one cap comparison counted > cap in ComponentScan.from so it accepted cap+1 members", fails = "cap=1 expected size/total 1 got 2/2", on = "2026-12-26")
    @RedWitness(verdict = "non-positive cap gives empty untruncated result", member = "ComponentScan#from", note = "changed cap <= 0 guard to cap < 0 in ComponentScan.from so cap 0 entered the walk and set truncated", fails = "cap=0 gave non-empty or truncated result", on = "2026-12-26")
    public void componentScanMembersMatchTallies() {
        // Branched component graph: two coils along X, a side branch of three cells, a barrier cell
        // with a detached cell behind it, and non-conducting null-kind gaps.
        final Map<Long, String> kinds = new HashMap<>();
        for (int x = 1; x <= 10; x++) {
            kinds.put(new BlockPos(x, 0, 0).toLong(), "coil");
        }
        for (int y = 1; y <= 4; y++) {
            kinds.put(new BlockPos(0, y, 0).toLong(), "cell");
        }
        for (int z = 1; z <= 5; z++) {
            kinds.put(new BlockPos(0, 0, z).toLong(), "sink");
        }
        kinds.put(new BlockPos(2, 0, 1).toLong(), "cell");
        kinds.put(new BlockPos(2, 0, 2).toLong(), "cell");
        // Two unreachable component blocks behind null-kind gaps at (11,0,0) and (0,5,0).
        kinds.put(new BlockPos(12, 0, 0).toLong(), "coil");
        kinds.put(new BlockPos(0, 6, 0).toLong(), "cell");

        final ComponentScan.Component world = new ComponentScan.Component() {
            @Override
            public String kindAt(BlockPos pos) {
                return kinds.get(pos.toLong());
            }
        };
        BlockPos origin = new BlockPos(0, 0, 0);
        // Independent uncapped BFS over six-neighbour positions whose kindAt is non-null.
        Set<Long> uncapped = independentBfs(origin, world, Integer.MAX_VALUE);
        int reachable = uncapped.size();
        assertTrue("fixture must have non-trivial reachable set", reachable >= 18 && kinds.size() > reachable);

        List<String> tallyProblems = new ArrayList<>();
        ComponentScan.Result full = ComponentScan.from(origin, world, reachable + 20);
        Map<String, Integer> hist = new TreeMap<>();
        Set<Long> memberPositions = new HashSet<>();
        boolean originSeen = false;
        for (ComponentScan.Member m : full.members()) {
            if (m.getPos() == null || origin.equals(m.getPos())) {
                originSeen = true;
            }
            if (!uncapped.contains(m.getPos().toLong())) {
                tallyProblems.add("member outside independent reachable set: " + m.getPos());
            }
            memberPositions.add(m.getPos().toLong());
            String k = m.getKind();
            Integer prev = hist.get(k);
            hist.put(k, prev == null ? 1 : prev + 1);
        }
        if (originSeen) {
            tallyProblems.add("origin controller position appeared in members()");
        }
        if (memberPositions.size() != full.members().size()) {
            tallyProblems.add("members() contained duplicate positions");
        }
        if (hist.size() != kindsValuesDistinct(kinds).size()) {
            tallyProblems.add("kind histogram keys differ: " + hist.keySet());
        }
        for (Map.Entry<String, Integer> e : hist.entrySet()) {
            if (full.count(e.getKey()) != e.getValue().intValue()) {
                tallyProblems.add("count(" + e.getKey() + ")=" + full.count(e.getKey())
                        + " != members histogram " + e.getValue());
            }
        }
        for (String kind : new String[]{"coil", "cell", "sink"}) {
            int expected = 0;
            for (Map.Entry<Long, String> e : kinds.entrySet()) {
                if (kind.equals(e.getValue()) && uncapped.contains(e.getKey())) {
                    expected++;
                }
            }
            if (full.count(kind) != expected) {
                tallyProblems.add("uncapped count(" + kind + ") expected " + expected
                        + " got " + full.count(kind));
            }
        }
        if (full.total() != full.members().size() || full.total() != reachable) {
            tallyProblems.add("total()=" + full.total() + " vs members " + full.members().size()
                    + " vs reachable " + reachable);
        }
        if (full.truncated()) {
            tallyProblems.add("truncated() true with cap above reachable count");
        }
        try {
            full.members().clear();
            tallyProblems.add("members() was mutable");
        } catch (UnsupportedOperationException expected) {
            // Required refusal.
        }
        assertEquals("INV-VC-02 members/tally correspondence", Collections.<String>emptyList(), tallyProblems);

        List<String> capProblems = new ArrayList<>();
        int[] caps = {1, 2, 3, 5, 8, 13, reachable - 1, reachable, reachable + 1, 50};
        for (int cap : caps) {
            ComponentScan.Result r = ComponentScan.from(origin, world, cap);
            int expectedSize = Math.min(cap, reachable);
            if (r.members().size() != expectedSize || r.total() != expectedSize) {
                capProblems.add("cap=" + cap + " expected size/total " + expectedSize
                        + " got " + r.members().size() + "/" + r.total());
            }
            boolean expectedTrunc = reachable > cap;
            if (r.truncated() != expectedTrunc) {
                capProblems.add("cap=" + cap + " truncated expected " + expectedTrunc
                        + " got " + r.truncated());
            }
            Set<Long> inUncapped = new HashSet<>();
            for (ComponentScan.Member m : r.members()) {
                inUncapped.add(m.getPos().toLong());
            }
            if (!uncapped.containsAll(inUncapped) || inUncapped.size() != r.members().size()) {
                capProblems.add("cap=" + cap + " members not distinct subset of uncapped reachable");
            }
        }
        assertEquals("INV-VC-02 cap and truncated law", Collections.<String>emptyList(), capProblems);

        List<String> degenerateProblems = new ArrayList<>();
        int[] badCaps = {0, -1, -25};
        for (int cap : badCaps) {
            ComponentScan.Result r = ComponentScan.from(origin, world, cap);
            if (!r.members().isEmpty() || r.total() != 0 || r.truncated() || r.count("coil") != 0) {
                degenerateProblems.add("cap=" + cap + " gave non-empty or truncated result " + r);
            }
        }
        if (!ComponentScan.from(null, world, 10).members().isEmpty()
                || ComponentScan.from(null, world, 10).total() != 0
                || ComponentScan.from(null, world, 10).truncated()
                || ComponentScan.from(origin, null, 10).total() != 0
                || !ComponentScan.from(origin, null, 10).members().isEmpty()
                || ComponentScan.from(origin, null, 10).truncated()) {
            degenerateProblems.add("null origin/world did not give empty untruncated result");
        }
        ComponentScan.Result one = ComponentScan.from(origin, world, 1);
        ComponentScan.Member first = one.members().get(0);
        if (!kinds.get(first.getPos().toLong()).equals(first.getKind())) {
            degenerateProblems.add("Member.getKind() disagrees with kindAt at its position");
        }
        assertEquals("INV-VC-02 degenerate inputs and Member getters",
                Collections.<String>emptyList(), degenerateProblems);
    }

    private static Set<Long> independentBfs(BlockPos origin, ComponentScan.Component world, int cap) {
        Set<Long> seen = new HashSet<>();
        Set<Long> reached = new HashSet<>();
        List<BlockPos> queue = new ArrayList<>();
        seen.add(origin.toLong());
        queue.add(origin);
        int head = 0;
        while (head < queue.size()) {
            BlockPos cur = queue.get(head++);
            int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            for (int[] d : dirs) {
                BlockPos next = new BlockPos(cur.getX() + d[0], cur.getY() + d[1], cur.getZ() + d[2]);
                if (!seen.add(next.toLong())) {
                    continue;
                }
                String kind = world.kindAt(next);
                if (kind == null) {
                    continue;
                }
                if (reached.size() >= cap) {
                    continue;
                }
                reached.add(next.toLong());
                queue.add(next);
            }
        }
        return reached;
    }

    private static Set<String> kindsValuesDistinct(Map<Long, String> kinds) {
        Set<String> out = new HashSet<>();
        for (String v : kinds.values()) {
            out.add(v);
        }
        return out;
    }

    /**
     * INV-VC-03 regions: CHASSIS/YAW/PITCH maps against independent Rodrigues rotations, aim direction
     * unit/formula/straight-up at pitch -90, socket local point/vector maps, invalid-argument refusals.
     */
    @Test
    @Pins("INV-VC-03")
    @RedWitness(verdict = "CHASSIS/YAW/PITCH map against GL glRotate(-yaw)", member = "MountFrames#mapVector", note = "flipped yaw rotation x-term sign in MountFrames.rotateYawByMount so R_y(-yaw) did not match GL glRotate(-yaw)", fails = "PITCH yaw=-175.0 pitch=-89.0 expected", on = "2026-12-26")
    @RedWitness(verdict = "aimDirection bore formula and unit length", member = "MountFrames#aimDirection", note = "aimDirection mapped local +X instead of local bore +Z in MountFrames.aimDirection", fails = "aimDirection yaw=-180.0 pitch=-90.0 expected", on = "2026-12-26")
    @RedWitness(verdict = "mapSocketLocalPoint applies socket basis and mount rotation", member = "MountFrames#mapSocketLocalPoint", note = "returned socket.mapLocal result without mount frame rotation in MountFrames.mapSocketLocalPoint", fails = "mapSocketLocalPoint yaw=-70.0 pitch=-40.0 expected", on = "2026-12-26")
    @RedWitness(verdict = "mapSocketLocalVector maps basis vectors", member = "MountFrames#mapSocketLocalVector", note = "multiplied right basis component by vy instead of vx in MountFrames.mapSocketLocalVector", fails = "mapSocketLocalVector yaw=-70.0 pitch=-40.0 expected", on = "2026-12-26")
    @RedWitness(verdict = "non-finite and unsupported frame arguments refused", member = "MountFrames#mapVector", note = "dropped Double.isNaN check from MountFrames.requireFinite so NaN yaw was accepted instead of refused", fails = "NaN yaw accepted", on = "2026-12-26")
    public void mountFramesMatchGlRotationStack() {
        List<String> mapProblems = new ArrayList<>();
        double[] yaws = {-175.0, -90.0, -37.0, 0.0, 42.0, 91.0, 179.0};
        double[] pitches = {-89.0, -45.0, 0.0, 30.0, 88.0};
        double[][] vecs = {{1.0, 0.0, 0.0}, {0.0, 1.0, 0.0}, {0.0, 0.0, 1.0}, {0.3, -0.7, 1.2}};
        for (double yaw : yaws) {
            for (double pitch : pitches) {
                for (double[] v : vecs) {
                    double[] expChassis = v;
                    double[] expYaw = axisAngle(v, new double[]{0.0, 1.0, 0.0}, -yaw);
                    double[] pitched = axisAngle(v, new double[]{1.0, 0.0, 0.0}, pitch);
                    double[] expPitch = axisAngle(pitched, new double[]{0.0, 1.0, 0.0}, -yaw);
                    expectVecNear(mapProblems, "CHASSIS yaw=" + yaw + " pitch=" + pitch,
                            MountFrames.mapVector(SocketFrame.CHASSIS, yaw, pitch, v[0], v[1], v[2]), expChassis);
                    expectVecNear(mapProblems, "YAW yaw=" + yaw + " pitch=" + pitch,
                            MountFrames.mapVector(SocketFrame.YAW, yaw, pitch, v[0], v[1], v[2]), expYaw);
                    expectVecNear(mapProblems, "PITCH yaw=" + yaw + " pitch=" + pitch,
                            MountFrames.mapVector(SocketFrame.PITCH, yaw, pitch, v[0], v[1], v[2]), expPitch);
                    expectVecNear(mapProblems, "mapPoint PITCH yaw=" + yaw,
                            MountFrames.mapPoint(SocketFrame.PITCH, yaw, pitch, v[0], v[1], v[2]), expPitch);
                }
            }
        }
        assertEquals("INV-VC-03 mapVector/mapPoint GL stack law", Collections.<String>emptyList(), mapProblems);

        List<String> aimProblems = new ArrayList<>();
        double[] aimYaws = {-180.0, -135.0, -90.0, -33.0, 0.0, 27.0, 90.0, 160.0, 360.0};
        double[] aimPitches = {-90.0, -60.0, -10.0, 0.0, 15.0, 60.0, 89.0};
        for (double yaw : aimYaws) {
            for (double pitch : aimPitches) {
                double yr = Math.toRadians(yaw);
                double pr = Math.toRadians(pitch);
                double[] expected = {-Math.sin(yr) * Math.cos(pr), -Math.sin(pr), Math.cos(yr) * Math.cos(pr)};
                double[] got = MountFrames.aimDirection(yaw, pitch);
                expectVecNear(aimProblems, "aimDirection yaw=" + yaw + " pitch=" + pitch, got, expected);
                double norm = Math.sqrt(got[0] * got[0] + got[1] * got[1] + got[2] * got[2]);
                if (Math.abs(norm - 1.0D) > 1.0e-12D) {
                    aimProblems.add("aimDirection not unit for yaw=" + yaw + " pitch=" + pitch + ": norm=" + norm);
                }
            }
            expectVecNear(aimProblems, "straight up at pitch=-90 yaw=" + yaw,
                    MountFrames.aimDirection(yaw, -90.0), new double[]{0.0, 1.0, 0.0});
        }
        assertEquals("INV-VC-03 aimDirection law", Collections.<String>emptyList(), aimProblems);

        List<String> socketProblems = new ArrayList<>();
        double[] f = normalize(new double[]{0.3, 0.5, 0.8});
        double[] r0 = normalize(cross(new double[]{0.0, 1.0, 0.0}, f));
        double[] u = cross(f, r0);
        SocketSpec sock = new SocketSpec("test.socket", "PITCH", new int[]{2, -1, 4},
                new double[]{1.25, -0.75, 3.5}, f, u, "CELL",
                new double[]{0.0, 0.0, 0.0}, new double[]{1.0, 1.0, 1.0},
                Collections.singletonList("feed"));
        for (double yaw : new double[]{-70.0, 0.0, 55.0}) {
            for (double pitch : new double[]{-40.0, 0.0, 25.0}) {
                for (double[] local : new double[][]{{0, 0, 0}, {0.5, 0.5, 0.5}, {1, 0.25, -0.4}}) {
                    double[] mappedLocal = new double[]{
                            sock.getTranslation()[0] + sock.getRight()[0] * local[0]
                                    + sock.getUp()[0] * local[1] + sock.getForward()[0] * local[2],
                            sock.getTranslation()[1] + sock.getRight()[1] * local[0]
                                    + sock.getUp()[1] * local[1] + sock.getForward()[1] * local[2],
                            sock.getTranslation()[2] + sock.getRight()[2] * local[0]
                                    + sock.getUp()[2] * local[1] + sock.getForward()[2] * local[2]};
                    double[] expectedPoint = MountFrames.mapPoint(sock.getFrame(), yaw, pitch,
                            mappedLocal[0], mappedLocal[1], mappedLocal[2]);
                    expectVecNear(socketProblems, "mapSocketLocalPoint yaw=" + yaw + " pitch=" + pitch,
                            MountFrames.mapSocketLocalPoint(sock, yaw, pitch, local[0], local[1], local[2]),
                            expectedPoint);
                    double[] basisVec = new double[]{
                            sock.getRight()[0] * local[0] + sock.getUp()[0] * local[1] + sock.getForward()[0] * local[2],
                            sock.getRight()[1] * local[0] + sock.getUp()[1] * local[1] + sock.getForward()[1] * local[2],
                            sock.getRight()[2] * local[0] + sock.getUp()[2] * local[1] + sock.getForward()[2] * local[2]};
                    double[] expectedVec = MountFrames.mapVector(sock.getFrame(), yaw, pitch,
                            basisVec[0], basisVec[1], basisVec[2]);
                    expectVecNear(socketProblems, "mapSocketLocalVector yaw=" + yaw + " pitch=" + pitch,
                            MountFrames.mapSocketLocalVector(sock, yaw, pitch, local[0], local[1], local[2]),
                            expectedVec);
                }
            }
        }
        assertEquals("INV-VC-03 socket local point/vector composition",
                Collections.<String>emptyList(), socketProblems);

        List<String> refuseProblems = new ArrayList<>();
        expectIAE(refuseProblems, "null frame accepted", new Runnable() {
            @Override
            public void run() {
                MountFrames.mapVector(null, 0, 0, 0, 0, 1);
            }
        });
        expectIAE(refuseProblems, "CAPTURE_NORMALIZED accepted in mapVector", new Runnable() {
            @Override
            public void run() {
                MountFrames.mapVector(SocketFrame.CAPTURE_NORMALIZED, 10, 5, 0, 0, 1);
            }
        });
        expectIAE(refuseProblems, "CAPTURE_NORMALIZED accepted in mapPoint", new Runnable() {
            @Override
            public void run() {
                MountFrames.mapPoint(SocketFrame.CAPTURE_NORMALIZED, 10, 5, 0, 0, 1);
            }
        });
        expectIAE(refuseProblems, "NaN yaw accepted", new Runnable() {
            @Override
            public void run() {
                MountFrames.mapVector(SocketFrame.YAW, Double.NaN, 0, 0, 0, 1);
            }
        });
        expectIAE(refuseProblems, "infinite pitch accepted", new Runnable() {
            @Override
            public void run() {
                MountFrames.aimDirection(10, Double.POSITIVE_INFINITY);
            }
        });
        expectIAE(refuseProblems, "null socket in mapSocketLocalPoint accepted", new Runnable() {
            @Override
            public void run() {
                MountFrames.mapSocketLocalPoint(null, 0, 0, 0.5, 0.5, 0.5);
            }
        });
        expectIAE(refuseProblems, "null socket in mapSocketLocalVector accepted", new Runnable() {
            @Override
            public void run() {
                MountFrames.mapSocketLocalVector(null, 0, 0, 1, 0, 0);
            }
        });
        assertEquals("INV-VC-03 invalid argument refusals", Collections.<String>emptyList(), refuseProblems);
    }

    /**
     * INV-VC-04 regions: G01 source-cell partition and run socket shape, 44*B+28 pitch run triangles
     * without 5-cap, muzzleSocket translation/independence and absence at B=0, detail socket roles,
     * frames, centring and unit normals, G04 manifest/hash revision independence and sensitivity.
     */
    @Test
    @Pins("INV-VC-04")
    @RedWitness(verdict = "G01 sourceCells partition every member cell once", member = "VariableCompositionGenerator#generate", note = "attached only the first barrel cell instead of all run cells to each turret run GeneratedSocket so G01 provenance dropped the rest of each barrel run", fails = "fixture 0 provenance set differs from input set", on = "2026-12-26")
    @RedWitness(verdict = "pitch run mesh 44B+28 triangles with no 5-section cap", member = "VariableCompositionGenerator#generate", note = "capped pitch run mesh generation loop at Math.min(length, 5) sections in VariableCompositionGenerator.generateTurret so runs longer than 5 barrels built too few triangles", fails = "pitch tris=248 run=248 expected 380", on = "2026-12-26")
    @RedWitness(verdict = "muzzleSocket translation and metadata placement", member = "VariableCompositionGenerator#generate", note = "placed muzzleSocket translation at muzzleZ without MUZZLE_COLLAR_DEPTH in VariableCompositionGenerator.generateTurret", fails = "fixture 0 muzzle socket mismatch", on = "2026-12-26")
    @RedWitness(verdict = "detail sockets centred on member cells with band and basis", member = "VariableCompositionGenerator#generate", note = "removed half-basis subtraction on x of centredDetailSocket translation so detail socket centres no longer landed on member cell centres", fails = "fixture 0 detail socket mismatch at ", on = "2026-12-26")
    @RedWitness(verdict = "G04 manifestIdentity independent of revision and permutation", member = "GeneratedComposition#getManifestIdentity", note = "appended monotonic revision into GeneratedComposition.computeManifestIdentity so identical geometry at different revisions had different manifestIdentity", fails = "shuffle 0 at rev 1 changed hash/manifest/family", on = "2026-12-26")
    public void turretRunsProvenanceAndMuzzleMetadata() {
        VariableCompositionGenerator gen = new VariableCompositionGenerator(loadRealCatalogue(), loadRealFragments());

        List<CompositionMemberCell> singleRun = new ArrayList<>();
        for (int z = 1; z <= 8; z++) {
            singleRun.add(cell(0, 0, z, "stellurgy:gunbarrel"));
        }
        singleRun.add(cell(1, 0, 2, "stellurgy:gunammofeed"));
        singleRun.add(cell(-1, 0, 3, "stellurgy:guncooling"));
        singleRun.add(cell(2, 0, 4, "stellurgy:gunbeamemitter"));

        List<CompositionMemberCell> multiRun = new ArrayList<>();
        for (int x = 0; x < 3; x++) {
            multiRun.add(cell(x, 1, 0, "stellurgy:gunbarrel"));
        }
        for (int z = 0; z < 4; z++) {
            multiRun.add(cell(-2, 0, z, "stellurgy:gunbarrel"));
        }
        multiRun.add(cell(-1, 0, 0, "stellurgy:gunammofeed"));
        multiRun.add(cell(3, 1, 0, "stellurgy:guncooling"));
        multiRun.add(cell(0, 3, 0, "stellurgy:gunbeamemitter"));

        List<CompositionMemberCell> oneBarrel = new ArrayList<>(Collections.singletonList(
                cell(2, 3, 4, "stellurgy:gunbarrel")));

        List<CompositionMemberCell> tallRun = new ArrayList<>();
        for (int y = 1; y <= 12; y++) {
            tallRun.add(cell(0, y, 0, "stellurgy:gunbarrel"));
        }

        List<CompositionMemberCell> emitterOnly = Arrays.asList(
                cell(1, 0, 0, "stellurgy:gunbeamemitter"),
                cell(0, 0, 1, "stellurgy:gunbeamemitter"));

        List<CompositionMemberCell> straight13 = new ArrayList<>();
        for (int x = 0; x < 13; x++) {
            straight13.add(cell(x, 0, 0, "stellurgy:gunbarrel"));
        }

        List<List<CompositionMemberCell>> fixtures = new ArrayList<>();
        fixtures.add(singleRun);
        fixtures.add(multiRun);
        fixtures.add(oneBarrel);
        fixtures.add(tallRun);
        fixtures.add(emitterOnly);
        fixtures.add(straight13);

        List<String> provProblems = new ArrayList<>();
        List<GeneratedComposition> comps = new ArrayList<>();
        for (int fIdx = 0; fIdx < fixtures.size(); fIdx++) {
            List<CompositionMemberCell> cells = fixtures.get(fIdx);
            GeneratedCompositionResult r = gen.generate(VariableFamily.TURRET, fIdx + 3L, cells, 120);
            if (!r.isOk() || r.getComposition() == null) {
                provProblems.add("fixture " + fIdx + " unexpectedly failed: " + r.getReasonCode()
                        + " " + r.getSummary());
                continue;
            }
            GeneratedComposition comp = r.getComposition();
            comps.add(comp);
            Set<String> seenPos = new HashSet<>();
            Set<String> attributed = new HashSet<>();
            int sourceSum = 0;
            int runSockets = 0;
            for (GeneratedSocket s : comp.getSockets()) {
                sourceSum += s.getSourceCells().size();
                for (CompositionMemberCell sc : s.getSourceCells()) {
                    if (!attributed.add(sc.positionKey())) {
                        provProblems.add("fixture " + fIdx + " cell attributed twice: " + sc.positionKey());
                    }
                }
                if (s.isRun()) {
                    runSockets++;
                    SocketSpec sp = s.getSocket();
                    if (s.getOutcome() != null || sp.getSizeClass() != SizeClass.RUN
                            || sp.getFrame() != SocketFrame.PITCH
                            || !"barrel".equals(s.getRole())
                            || !vecNear(sp.getForward(), new double[]{0, 0, 1}, EPS)
                            || !vecNear(sp.getUp(), new double[]{0, 1, 0}, EPS)) {
                        provProblems.add("fixture " + fIdx + " bad run socket: frame=" + sp.getFrame()
                                + " size=" + sp.getSizeClass() + " role=" + s.getRole());
                    }
                    for (CompositionMemberCell sc : s.getSourceCells()) {
                        if (!"barrel".equals(VariableFamily.TURRET.roleForRegistryId(sc.getRegistryId()))) {
                            provProblems.add("fixture " + fIdx + " run sourceCells contains non-barrel " + sc);
                        }
                    }
                } else if (s.getSourceCells().size() != 1) {
                    provProblems.add("fixture " + fIdx + " detail socket sourceCells size "
                            + s.getSourceCells().size());
                }
            }
            for (CompositionMemberCell c : cells) {
                seenPos.add(c.positionKey());
            }
            if (!attributed.equals(seenPos)) {
                provProblems.add("fixture " + fIdx + " provenance set differs from input set");
            }
            if (sourceSum != cells.size() || comp.getMemberCount() != cells.size()) {
                provProblems.add("fixture " + fIdx + " sourceSum=" + sourceSum + " memberCount="
                        + comp.getMemberCount() + " input=" + cells.size());
            }
            int expectedBarrelCells = 0;
            for (CompositionMemberCell mc : cells) {
                if ("barrel".equals(VariableFamily.TURRET.roleForRegistryId(mc.getRegistryId()))) {
                    expectedBarrelCells++;
                }
            }
            if ((runSockets == 0) != (expectedBarrelCells == 0)) {
                provProblems.add("fixture " + fIdx + " runSockets=" + runSockets
                        + " inconsistent with barrel cell count " + expectedBarrelCells);
            }
        }
        assertEquals("INV-VC-04 provenance and run socket contract", Collections.<String>emptyList(), provProblems);

        List<String> meshProblems = new ArrayList<>();
        int[] barrelCounts = {8, 7, 1, 12, 0, 13};
        for (int i = 0; i < comps.size(); i++) {
            GeneratedComposition comp = comps.get(i);
            int b = barrelCounts[i];
            int expectedRun = b == 0 ? 0 : 44 * b + 28;
            if (comp.getPitchRunMesh().triangleCount() != expectedRun
                    || comp.getRunTriangles() != expectedRun
                    || comp.getChassisRunMesh().triangleCount() != 0
                    || comp.getYawRunMesh().triangleCount() != 0
                    || comp.runMeshForFrame(SocketFrame.PITCH) != comp.getPitchRunMesh()
                    || comp.runMeshForFrame(SocketFrame.CHASSIS) != comp.getChassisRunMesh()
                    || comp.runMeshForFrame(SocketFrame.YAW) != comp.getYawRunMesh()) {
                meshProblems.add("fixture " + i + " B=" + b + " pitch tris="
                        + comp.getPitchRunMesh().triangleCount() + " run=" + comp.getRunTriangles()
                        + " expected " + expectedRun);
            }
            for (ParametricMesh.Triangle t : comp.getPitchRunMesh().getTriangles()) {
                double n = Math.sqrt(t.getNx() * t.getNx() + t.getNy() * t.getNy() + t.getNz() * t.getNz());
                if (Math.abs(n - 1.0D) > 1.0e-9D) {
                    meshProblems.add("fixture " + i + " non-unit triangle normal length " + n);
                }
            }
        }
        assertEquals("INV-VC-04 run mesh formula and no 5-cap", Collections.<String>emptyList(), meshProblems);

        List<String> muzzleProblems = new ArrayList<>();
        int[][] expectedMuzzleCells = {
                {0, 0, 8}, {2, 1, 0}, {2, 3, 4}, {0, 12, 0}, null, {12, 0, 0}
        };
        for (int i = 0; i < comps.size(); i++) {
            GeneratedComposition comp = comps.get(i);
            SocketSpec m = comp.getMuzzleSocket();
            int b = barrelCounts[i];
            if (b == 0) {
                if (m != null) {
                    muzzleProblems.add("fixture " + i + " B=0 muzzleSocket non-null");
                }
            } else {
                if (m == null) {
                    muzzleProblems.add("fixture " + i + " B>0 muzzleSocket null");
                    continue;
                }
                double expectedZ = 0.5D + b + 0.16D;
                if (m.getFrame() != SocketFrame.PITCH || m.getSizeClass() != SizeClass.RUN
                        || !vecNear(m.getForward(), new double[]{0, 0, 1}, EPS)
                        || !vecNear(m.getUp(), new double[]{0, 1, 0}, EPS)
                        || !vecNear(m.getTranslation(), new double[]{0, 0, expectedZ}, EPS)
                        || !Arrays.equals(m.getCell(), expectedMuzzleCells[i])) {
                    muzzleProblems.add("fixture " + i + " muzzle socket mismatch: t="
                            + Arrays.toString(m.getTranslation()) + " cell="
                            + Arrays.toString(m.getCell()) + " expectedZ=" + expectedZ);
                }
            }
        }
        // Muzzle and pitch run mesh independent of feed/cooling/emitter counts.
        List<CompositionMemberCell> barrelsOnly = new ArrayList<>();
        for (int x = 0; x < 6; x++) {
            barrelsOnly.add(cell(0, 0, x + 1, "stellurgy:gunbarrel"));
        }
        List<CompositionMemberCell> barrelsPlusDetails = new ArrayList<>(barrelsOnly);
        barrelsPlusDetails.add(cell(1, 0, 1, "stellurgy:gunammofeed"));
        barrelsPlusDetails.add(cell(1, 0, 2, "stellurgy:gunammofeed"));
        barrelsPlusDetails.add(cell(2, 0, 3, "stellurgy:guncooling"));
        barrelsPlusDetails.add(cell(3, 0, 3, "stellurgy:gunbeamemitter"));
        GeneratedComposition plain = gen.generate(VariableFamily.TURRET, 41L, barrelsOnly, 100).getComposition();
        GeneratedComposition dressed = gen.generate(VariableFamily.TURRET, 42L, barrelsPlusDetails, 100)
                .getComposition();
        if (plain.getMuzzleSocket() == null || dressed.getMuzzleSocket() == null
                || !vecNear(plain.getMuzzleSocket().getTranslation(),
                        dressed.getMuzzleSocket().getTranslation(), 0.0D)
                || plain.getPitchRunMesh().triangleCount() != dressed.getPitchRunMesh().triangleCount()) {
            muzzleProblems.add("muzzle translation or run length depends on feed/cooling/emitter counts");
        }
        assertEquals("INV-VC-04 muzzleSocket metadata law", Collections.<String>emptyList(), muzzleProblems);

        List<String> detailProblems = new ArrayList<>();
        for (int i = 0; i < comps.size(); i++) {
            GeneratedComposition comp = comps.get(i);
            List<SocketPartOutcome> detailOutcomes = comp.getDetailOutcomes();
            int expectedDetailTris = 0;
            for (GeneratedSocket s : comp.getSockets()) {
                if (s.isRun()) {
                    continue;
                }
                SocketSpec sp = s.getSocket();
                CompositionMemberCell sc = s.getSourceCells().get(0);
                String role = VariableFamily.TURRET.roleForRegistryId(sc.getRegistryId());
                double[] centre = sp.mapLocal(0.5D, 0.5D, 0.5D);
                boolean frameOk = "emitter".equals(role)
                        ? sp.getFrame() == SocketFrame.PITCH
                        && vecNear(sp.getForward(), new double[]{0, 0, 1}, EPS)
                        : sp.getFrame() == SocketFrame.YAW
                        && Math.abs(sp.getForward()[1]) < 1.0e-12D
                        && Math.abs(norm(sp.getForward()) - 1.0D) < 1.0e-9D;
                if (sp.getSizeClass() != SizeClass.CELL || !role.equals(s.getRole())
                        || !sp.getAcceptsVisualRoles().contains(role)
                        || !frameOk || !vecNear(sp.getUp(), new double[]{0, 1, 0}, EPS)
                        || !vecNear(centre, new double[]{sc.getDx(), sc.getDy(), sc.getDz()}, EPS)
                        || !sp.getId().equals(s.getOutcome().getSocketId())
                        || !outcomeBandIs(s.getOutcome(), PartBand.V1)) {
                    detailProblems.add("fixture " + i + " detail socket mismatch at " + sc.positionKey()
                            + ": frame=" + sp.getFrame() + " centre=" + Arrays.toString(centre));
                }
                expectedDetailTris += s.getOutcome().getExpectedTriangles();
            }
            if (comp.getDetailTriangles() != expectedDetailTris
                    || comp.getBudget().getDetailTriangles() != expectedDetailTris
                    || comp.getBudget().getTotalTriangles() != comp.getRunTriangles() + expectedDetailTris
                    + comp.getBudget().getChassisTriangles()
                    || !comp.getBudget().isOk()) {
                detailProblems.add("fixture " + i + " detail triangle sum/budget mismatch");
            }
            if (detailOutcomes.size() != expectedDetailSocketCount(fixtures.get(i))) {
                detailProblems.add("fixture " + i + " detailOutcomes size " + detailOutcomes.size()
                        + " expected " + expectedDetailSocketCount(fixtures.get(i)));
            }
        }
        assertEquals("INV-VC-04 detail socket basis/role/centring law",
                Collections.<String>emptyList(), detailProblems);

        List<String> identityProblems = new ArrayList<>();
        Random rng = new Random(99123L);
        long refHash = CompositionHash.hash(singleRun);
        String refManifest = comps.get(0).getManifestIdentity();
        long[] revs = {1L, 2L, 37L, 99999L};
        for (int i = 0; i < 20; i++) {
            List<CompositionMemberCell> perm = new ArrayList<>(singleRun);
            Collections.shuffle(perm, rng);
            long rev = revs[i % revs.length];
            GeneratedComposition c = gen.generate(VariableFamily.TURRET, rev, perm, 120).getComposition();
            if (c.getCompositionHash() != refHash || !refManifest.equals(c.getManifestIdentity())
                    || c.getRevision() != rev || c.getFamily() != VariableFamily.TURRET) {
                identityProblems.add("shuffle " + i + " at rev " + rev + " changed hash/manifest/family");
            }
        }
        List<CompositionMemberCell> mutated = new ArrayList<>(singleRun);
        mutated.set(0, cell(0, 0, 9, "stellurgy:gunbarrel"));
        GeneratedComposition changedComp = gen.generate(VariableFamily.TURRET, 3L, mutated, 120)
                .getComposition();
        if (changedComp.getCompositionHash() == comps.get(0).getCompositionHash()
                || changedComp.getManifestIdentity().equals(refManifest)) {
            identityProblems.add("changing one member cell left compositionHash or manifestIdentity unchanged");
        }
        assertEquals("INV-VC-04 G04 manifest/hash identity law", Collections.<String>emptyList(), identityProblems);
    }

    private static boolean outcomeBandIs(SocketPartOutcome o, PartBand band) {
        return o != null && o.isSuccess() && o.getBand() == band;
    }

    private static int expectedDetailSocketCount(List<CompositionMemberCell> cells) {
        int n = 0;
        for (CompositionMemberCell c : cells) {
            if (!"barrel".equals(VariableFamily.TURRET.roleForRegistryId(c.getRegistryId()))) {
                n++;
            }
        }
        return n;
    }

    /**
     * INV-VC-05 regions: argument/member refusals, unsupported junction/no-barrel/detail/band refusals
     * and assembly budget atomic refusal, each with composition == null, exact reason code and
     * non-blank summary, with positive emitter-only and valid-run controls.
     */
    @Test
    @Pins("INV-VC-05")
    @RedWitness(verdict = "EMPTY_COMPOSITION refusal code for empty list", member = "VariableCompositionGenerator#generate", note = "dropped memberCells.isEmpty() from EMPTY_COMPOSITION guard in VariableCompositionGenerator.generate so empty lists fell through to NO_BARREL_OR_EMITTER", fails = "expected code EMPTY_COMPOSITION got NO_BARREL_OR_EMITTER", on = "2026-12-26")
    @RedWitness(verdict = "UNSUPPORTED_BARREL_JUNCTION refusal", member = "VariableCompositionGenerator#generate", note = "raised barrel junction axis threshold from 1 to 99 so bends and T-junctions were not refused as UNSUPPORTED_BARREL_JUNCTION", fails = "expected failure UNSUPPORTED_BARREL_JUNCTION got ok composition=true", on = "2026-12-26")
    @RedWitness(verdict = "DETAIL_UNRESOLVED refusal for unknown detail id", member = "VariableCompositionGenerator#generate", note = "gated turret !outcome.isSuccess() refusal on null reasonCode so UNKNOWN_ID detail outcome fell through to band failure instead of DETAIL_UNRESOLVED", fails = "expected code DETAIL_UNRESOLVED got BAND_MISMATCH", on = "2026-12-26")
    @RedWitness(verdict = "BAND_MISMATCH refusal", member = "VariableCompositionGenerator#generate", note = "replaced turret band equality check with null check so a V3 detail outcome inside a V1 turret was not refused BAND_MISMATCH", fails = "expected failure BAND_MISMATCH got ok composition=true", on = "2026-12-26")
    @RedWitness(verdict = "ASSEMBLY_BUDGET_EXCEEDED atomic refusal with real numbers", member = "VariableBudget#evaluate", note = "replaced appliedCap assembly budget comparison with 100000 in VariableBudget.evaluate so 12-coil 2x2x3 hyperdrive over 1600 triangles was accepted", fails = "expected failure ASSEMBLY_BUDGET_EXCEEDED got ok composition=true", on = "2026-12-26")
    public void generatorFailuresAreAtomicAndNamed() {
        VariableDetailCatalogue fullCat = loadRealCatalogue();
        VariableCompositionGenerator fullGen = new VariableCompositionGenerator(fullCat, loadRealFragments());

        List<String> argProblems = new ArrayList<>();
        GeneratedCompositionResult goodRun = fullGen.generate(VariableFamily.TURRET, 3L,
                Arrays.asList(cell(1, 0, 0, "stellurgy:gunbarrel"), cell(2, 0, 0, "stellurgy:gunbarrel")), 100);
        if (!goodRun.isOk() || goodRun.getComposition() == null) {
            argProblems.add("positive control straight barrel run failed: " + goodRun.getSummary());
        }
        expectFailure(argProblems, "INVALID_FAMILY",
                fullGen.generate(null, 1L, Collections.singletonList(cell(1, 0, 0, "stellurgy:gunbarrel")), 100),
                null);
        expectFailure(argProblems, "INVALID_REVISION",
                fullGen.generate(VariableFamily.TURRET, 0L,
                        Collections.singletonList(cell(1, 0, 0, "stellurgy:gunbarrel")), 100), null);
        expectFailure(argProblems, "INVALID_REVISION",
                fullGen.generate(VariableFamily.TURRET, -4L,
                        Collections.singletonList(cell(1, 0, 0, "stellurgy:gunbarrel")), 100), null);
        expectFailure(argProblems, "EMPTY_COMPOSITION",
                fullGen.generate(VariableFamily.TURRET, 1L, null, 100), null);
        expectFailure(argProblems, "EMPTY_COMPOSITION",
                fullGen.generate(VariableFamily.TURRET, 1L, Collections.<CompositionMemberCell>emptyList(), 100),
                null);
        expectFailure(argProblems, "INVALID_MEMBER_CELLS",
                fullGen.generate(VariableFamily.TURRET, 1L, Arrays.asList(
                        cell(2, 0, 0, "stellurgy:gunbarrel"),
                        cell(2, 0, 0, "stellurgy:gunammofeed")), 100), null);
        expectFailure(argProblems, "UNKNOWN_PART_ROLE",
                fullGen.generate(VariableFamily.TURRET, 1L,
                        Collections.singletonList(cell(1, 0, 0, "stellurgy:hyperdrivecoil")), 100),
                "stellurgy:hyperdrivecoil");
        expectFailure(argProblems, "UNKNOWN_PART_ROLE",
                fullGen.generate(VariableFamily.HYPERDRIVE, 1L,
                        Collections.singletonList(cell(1, 0, 0, "stellurgy:gunbarrel")), 100),
                "stellurgy:gunbarrel");
        expectFailure(argProblems, "UNKNOWN_PART_ROLE",
                fullGen.generate(VariableFamily.JUMP_CAPACITOR, 1L,
                        Collections.singletonList(cell(1, 0, 0, "minecraft:stone")), 100),
                "minecraft:stone");
        assertEquals("INV-VC-05 argument/member atomic refusals", Collections.<String>emptyList(), argProblems);

        List<String> shapeProblems = new ArrayList<>();
        // L-bend corner (1,0,0) with X neighbour (2,0,0) and Z neighbour (1,0,1): only corner has 2 axes.
        expectFailure(shapeProblems, "UNSUPPORTED_BARREL_JUNCTION",
                fullGen.generate(VariableFamily.TURRET, 5L, Arrays.asList(
                        cell(1, 0, 0, "stellurgy:gunbarrel"),
                        cell(2, 0, 0, "stellurgy:gunbarrel"),
                        cell(1, 0, 1, "stellurgy:gunbarrel")), 100), "1,0,0");
        // T-junction centre (5,2,0) with three axis neighbours: only centre has 2+ axes.
        expectFailure(shapeProblems, "UNSUPPORTED_BARREL_JUNCTION",
                fullGen.generate(VariableFamily.TURRET, 5L, Arrays.asList(
                        cell(5, 2, 0, "stellurgy:gunbarrel"),
                        cell(4, 2, 0, "stellurgy:gunbarrel"),
                        cell(6, 2, 0, "stellurgy:gunbarrel"),
                        cell(5, 3, 0, "stellurgy:gunbarrel")), 100), "5,2,0");
        expectFailure(shapeProblems, "NO_BARREL_OR_EMITTER",
                fullGen.generate(VariableFamily.TURRET, 6L, Arrays.asList(
                        cell(1, 0, 0, "stellurgy:gunammofeed"),
                        cell(0, 0, 1, "stellurgy:guncooling")), 100), null);

        List<PartDescriptor> noFeed = new ArrayList<>();
        List<PartDescriptor> wrongBand = new ArrayList<>();
        for (PartDescriptor d : fullCat.getDescriptors()) {
            if (!"feed".equals(d.getRole())) {
                noFeed.add(d);
            }
            if ("feed".equals(d.getRole())) {
                wrongBand.add(new PartDescriptor(d.getId(), d.getVariants(), d.getRole(), "V3",
                        d.getSizeClass().name(), "stellurgy:models/block/models/variable/coil_v3.obj", 148));
            } else {
                wrongBand.add(d);
            }
        }
        VariableCompositionGenerator missingFeedGen =
                new VariableCompositionGenerator(new VariableDetailCatalogue(noFeed), loadRealFragments());
        expectFailure(shapeProblems, "DETAIL_UNRESOLVED",
                missingFeedGen.generate(VariableFamily.TURRET, 7L, Arrays.asList(
                        cell(1, 0, 0, "stellurgy:gunbarrel"),
                        cell(2, 0, 0, "stellurgy:gunbarrel"),
                        cell(1, 1, 0, "stellurgy:gunammofeed")), 100), "UNKNOWN_ID");

        VariableCompositionGenerator wrongBandGen =
                new VariableCompositionGenerator(new VariableDetailCatalogue(wrongBand), loadRealFragments());
        expectFailure(shapeProblems, "BAND_MISMATCH",
                wrongBandGen.generate(VariableFamily.TURRET, 8L, Arrays.asList(
                        cell(1, 0, 0, "stellurgy:gunbarrel"),
                        cell(2, 0, 0, "stellurgy:gunbarrel"),
                        cell(1, 1, 0, "stellurgy:gunammofeed")), 100), "V3");

        GeneratedCompositionResult emitterOk = fullGen.generate(VariableFamily.TURRET, 9L,
                Arrays.asList(cell(1, 0, 0, "stellurgy:gunbeamemitter"),
                        cell(0, 0, 1, "stellurgy:gunbeamemitter")), 100);
        if (!emitterOk.isOk() || emitterOk.getComposition() == null
                || emitterOk.getComposition().getMuzzleSocket() != null
                || emitterOk.getComposition().getPitchRunMesh().triangleCount() != 0) {
            shapeProblems.add("emitter-only B=0 positive control failed or produced runs/muzzle");
        }
        assertEquals("INV-VC-05 turret shape/detail/band refusals and emitter control",
                Collections.<String>emptyList(), shapeProblems);

        List<String> budgetProblems = new ArrayList<>();
        List<CompositionMemberCell> box12 = new ArrayList<>();
        for (int x = 1; x <= 2; x++) {
            for (int y = 0; y < 2; y++) {
                for (int z = 1; z <= 3; z++) {
                    box12.add(cell(x, y, z, "stellurgy:hyperdrivecoil"));
                }
            }
        }
        GeneratedCompositionResult over = fullGen.generate(VariableFamily.HYPERDRIVE, 11L, box12, 120);
        expectFailure(budgetProblems, "ASSEMBLY_BUDGET_EXCEEDED", over, "1776");
        if (!over.getSummary().contains("1600")) {
            budgetProblems.add("over-budget summary did not state cap 1600: " + over.getSummary());
        }
        // Compact box is maxDim 3 <= 8 so standard cap 1600 applies, and 12*148 = 1776 details alone exceed it.
        GeneratedCompositionResult smallOk = fullGen.generate(VariableFamily.HYPERDRIVE, 12L,
                Arrays.asList(cell(1, 0, 0, "stellurgy:hyperdrivecoil"),
                        cell(2, 0, 0, "stellurgy:hyperdrivecoil")), 100);
        if (!smallOk.isOk() || smallOk.getComposition() == null) {
            budgetProblems.add("small 2-coil positive control failed: " + smallOk.getSummary());
        }
        assertEquals("INV-VC-05 assembly budget atomic refusal and small control",
                Collections.<String>emptyList(), budgetProblems);
    }

    /**
     * INV-VC-06 regions: applicableCap boundaries and fragment 320/321, exact assembly caps 1600/3200
     * at max dim 8/9, instance counting inside total, failure verdict untruncated sums/messages and
     * outcome/consistency codes.
     */
    @Test
    @Pins("INV-VC-06")
    @RedWitness(verdict = "fragment cap 320 admits 320 and refuses 321", member = "VariableBudget#evaluate", note = "replaced FRAGMENT_CAP 320 comparison with 100000 in VariableBudget.evaluate so 321-triangle fragments were not refused", fails = "fragment 321 not refused with FRAGMENT_BUDGET_EXCEEDED: OK", on = "2026-12-26")
    @RedWitness(verdict = "exact assembly caps 1600/3200 and inclusive boundary", member = "VariableBudget#evaluate", note = "changed total > appliedCap to total >= appliedCap in VariableBudget.evaluate so exact-cap assemblies of 1600/3200 triangles were refused", fails = "got ok=false reason=ASSEMBLY_BUDGET_EXCEEDED cap=1600 total=1600", on = "2026-12-26")
    @RedWitness(verdict = "every visible detail instance counted in detail and total triangles", member = "VariableBudget#evaluate", note = "summed detailTriangles only for first occurrence of each model in VariableBudget.evaluate, deduplicating instances instead of counting every instance", fails = "instance counting mismatch: total=350 detail=270", on = "2026-12-26")
    @RedWitness(verdict = "DETAIL_OUTCOME_INVALID refusal reason code and reporting", member = "VariableBudget#evaluate", note = "renamed DETAIL_OUTCOME_INVALID reason code string in VariableBudget.evaluate", fails = "DETAIL_OUTCOME_INVALID verdict wrong: code=PART_DETAIL_INVALID total=135", on = "2026-12-26")
    public void variableBudgetBoundariesAndReporting() {
        PartVisualKey key = new PartVisualKey("stellurgy:hyperdrivecoil", "normal");
        List<String> capProblems = new ArrayList<>();
        checkInt(capProblems, "applicableCap(1)", VariableBudget.applicableCap(1), 1600);
        checkInt(capProblems, "applicableCap(7)", VariableBudget.applicableCap(7), 1600);
        checkInt(capProblems, "applicableCap(8)", VariableBudget.applicableCap(8), 1600);
        checkInt(capProblems, "applicableCap(9)", VariableBudget.applicableCap(9), 3200);
        checkInt(capProblems, "applicableCap(64)", VariableBudget.applicableCap(64), 3200);
        expectIAE(capProblems, "applicableCap(0) accepted", new Runnable() {
            @Override
            public void run() {
                VariableBudget.applicableCap(0);
            }
        });
        expectIAE(capProblems, "applicableCap(-5) accepted", new Runnable() {
            @Override
            public void run() {
                VariableBudget.applicableCap(-5);
            }
        });
        SocketPartOutcome o320 = SocketPartOutcome.resolved("m", "s", key, "m:a", PartBand.V1, 320);
        SocketPartOutcome o321 = SocketPartOutcome.resolved("m", "s", key, "m:b", PartBand.V1, 321);
        VariableBudget.Verdict v320 = VariableBudget.evaluate("c", 10, 5, 8, Collections.singletonList(o320));
        if (!v320.isOk() || !"OK".equals(v320.getReasonCode())) {
            capProblems.add("fragment 320 refused: " + v320.getReasonCode());
        }
        VariableBudget.Verdict v321 = VariableBudget.evaluate("c", 10, 5, 8, Collections.singletonList(o321));
        if (v321.isOk() || !"FRAGMENT_BUDGET_EXCEEDED".equals(v321.getReasonCode())) {
            capProblems.add("fragment 321 not refused with FRAGMENT_BUDGET_EXCEEDED: " + v321.getReasonCode());
        }
        expectIAE(capProblems, "negative chassis accepted", new Runnable() {
            @Override
            public void run() {
                VariableBudget.evaluate("c", -1, 0, 8, Collections.<SocketPartOutcome>emptyList());
            }
        });
        expectIAE(capProblems, "negative run accepted", new Runnable() {
            @Override
            public void run() {
                VariableBudget.evaluate("c", 0, -2, 8, Collections.<SocketPartOutcome>emptyList());
            }
        });
        expectIAE(capProblems, "blank compositionId accepted", new Runnable() {
            @Override
            public void run() {
                VariableBudget.evaluate(" ", 0, 0, 8, Collections.<SocketPartOutcome>emptyList());
            }
        });
        assertEquals("INV-VC-06 fragment cap and argument boundaries", Collections.<String>emptyList(), capProblems);

        List<String> boundaryProblems = new ArrayList<>();
        SocketPartOutcome one100 = SocketPartOutcome.resolved("m", "s", key, "m:unit", PartBand.V1, 100);
        List<SocketPartOutcome> oneList = Collections.singletonList(one100);
        int[][] cases = {
                // chassis, run, maxDim, expectedOk (1/0), expectedCap, expectedTotal
                {1460, 40, 8, 1, 1600, 1600},
                {1461, 40, 8, 0, 1600, 1601},
                {1461, 40, 9, 1, 3200, 1601},
                {3060, 40, 9, 1, 3200, 3200},
                {3061, 40, 9, 0, 3200, 3201},
                {0, 1500, 8, 1, 1600, 1600}, // run struts included inside cap, not on top
                {0, 1501, 8, 0, 1600, 1601},
        };
        for (int[] c : cases) {
            VariableBudget.Verdict v = VariableBudget.evaluate("capCase", c[0], c[1], c[2], oneList);
            boolean expOk = c[3] == 1;
            String expReason = expOk ? "OK" : "ASSEMBLY_BUDGET_EXCEEDED";
            if (v.isOk() != expOk || !expReason.equals(v.getReasonCode())
                    || v.getAppliedCap() != c[4] || v.getTotalTriangles() != c[5]
                    || v.getDetailTriangles() != 100
                    || v.getTotalTriangles() != v.getChassisTriangles() + v.getRunTriangles()
                    + v.getDetailTriangles()) {
                boundaryProblems.add("case " + Arrays.toString(c) + " got ok=" + v.isOk() + " reason="
                        + v.getReasonCode() + " cap=" + v.getAppliedCap() + " total=" + v.getTotalTriangles());
            }
        }
        assertEquals("INV-VC-06 assembly cap exact boundaries", Collections.<String>emptyList(), boundaryProblems);

        List<String> countProblems = new ArrayList<>();
        List<SocketPartOutcome> instances = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            instances.add(SocketPartOutcome.resolved("m", "s" + i, key, "m:a", PartBand.V1, 120));
        }
        for (int i = 0; i < 2; i++) {
            instances.add(SocketPartOutcome.resolved("m", "t" + i, key, "m:b", PartBand.V1, 150));
        }
        VariableBudget.Verdict v = VariableBudget.evaluate("multi", 50, 30, 8, instances);
        Map<String, Integer> expectedCounts = new TreeMap<>();
        expectedCounts.put("m:a", 4);
        expectedCounts.put("m:b", 2);
        if (!v.isOk() || v.getDetailTriangles() != 780 || v.getRunTriangles() != 30
                || v.getChassisTriangles() != 50 || v.getTotalTriangles() != 860
                || v.getTotalInstanceCount() != 6 || v.getUniquePartCount() != 2
                || !expectedCounts.equals(v.getInstanceCounts())
                || v.getUniqueTrianglesByModel().size() != 2
                || v.getUniqueTrianglesByModel().get("m:a") != 120
                || v.getUniqueTrianglesByModel().get("m:b") != 150) {
            countProblems.add("instance counting mismatch: total=" + v.getTotalTriangles()
                    + " detail=" + v.getDetailTriangles() + " counts=" + v.getInstanceCounts()
                    + " unique=" + v.getUniqueTrianglesByModel());
        }
        v.getInstanceCounts().clear();
        v.getUniqueTrianglesByModel().clear();
        if (v.getTotalInstanceCount() != 6 || v.getUniquePartCount() != 2) {
            countProblems.add("returned instance maps were not defensive copies");
        }
        assertEquals("INV-VC-06 instance counting and defensive maps",
                Collections.<String>emptyList(), countProblems);

        List<String> reportProblems = new ArrayList<>();
        List<SocketPartOutcome> twelve = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            twelve.add(SocketPartOutcome.resolved("m", "i" + i, key, "m:big", PartBand.V3, 140));
        }
        VariableBudget.Verdict over = VariableBudget.evaluate("overId", 300, 100, 8, twelve);
        // detail = 12*140 = 1680, total = 300+100+1680 = 2080 > 1600.
        if (over.isOk() || !"ASSEMBLY_BUDGET_EXCEEDED".equals(over.getReasonCode())
                || over.getTotalTriangles() != 2080 || over.getDetailTriangles() != 1680
                || over.getTotalInstanceCount() != 12 || !over.getMessage().contains("2080")
                || !over.getMessage().contains("1600")) {
            reportProblems.add("over verdict truncated or misreported: total=" + over.getTotalTriangles()
                    + " msg=" + over.getMessage());
        }
        List<SocketPartOutcome> withFailed = new ArrayList<>();
        withFailed.add(SocketPartOutcome.resolved("m", "s1", key, "m:ok", PartBand.V1, 120));
        withFailed.add(SocketPartOutcome.failed("m", "s2", key, "UNKNOWN_ID"));
        VariableBudget.Verdict badOutcome = VariableBudget.evaluate("bad", 10, 5, 8, withFailed);
        if (badOutcome.isOk() || !"DETAIL_OUTCOME_INVALID".equals(badOutcome.getReasonCode())
                || badOutcome.getTotalTriangles() != 135 || !badOutcome.getMessage().contains("135")
                || !badOutcome.getMessage().contains("1600")) {
            reportProblems.add("DETAIL_OUTCOME_INVALID verdict wrong: code=" + badOutcome.getReasonCode()
                    + " total=" + badOutcome.getTotalTriangles());
        }
        List<SocketPartOutcome> inconsistent = new ArrayList<>();
        inconsistent.add(SocketPartOutcome.resolved("m", "s1", key, "m:same", PartBand.V1, 100));
        inconsistent.add(SocketPartOutcome.resolved("m", "s2", key, "m:same", PartBand.V1, 110));
        VariableBudget.Verdict inc = VariableBudget.evaluate("inc", 0, 0, 8, inconsistent);
        if (inc.isOk() || !"INCONSISTENT_PART_TRIANGLES".equals(inc.getReasonCode())
                || inc.getTotalTriangles() != 210 || !inc.getMessage().contains("210")) {
            reportProblems.add("INCONSISTENT_PART_TRIANGLES verdict wrong: code=" + inc.getReasonCode()
                    + " total=" + inc.getTotalTriangles());
        }
        assertEquals("INV-VC-06 failure reporting and reason codes", Collections.<String>emptyList(), reportProblems);
    }

    /**
     * INV-VC-07 regions: producer initial/first/repeat/change steps on seeded hashes including 0 and
     * negatives; gate scripted transitions and a 5,000-op seeded schedule checked after every call.
     */
    @Test
    @Pins("INV-VC-07")
    @RedWitness(verdict = "RevisionProducer advances by 1 on hash change", member = "RevisionProducer#observe", note = "advanced RevisionProducer.observe by 2 instead of 1 per content hash change", fails = "step 1 expected rev=2", on = "2026-12-26")
    @RedWitness(verdict = "stale notices ignored and lastNotifiedRevision never decreases", member = "VariableRevisionGate#onNotice", note = "changed stale notice comparison to revision < 0L in VariableRevisionGate.onNotice so stale lower revisions overwrote lastNotifiedRevision", fails = "stale below 5: got result=PENDING_CAPTURE last=(4,100)", on = "2026-12-26")
    @RedWitness(verdict = "onBakeResult ignores wrong-hash superseded bake completions", member = "VariableRevisionGate#onBakeResult", note = "dropped contentHash != lastNotifiedHash from VariableRevisionGate.onBakeResult matching guard so same-revision wrong-hash bakes applied", fails = "superseded same rev wrong hash bake: got result=APPLIED", on = "2026-12-26")
    public void revisionGateAndProducerStateLaws() {
        List<String> prodProblems = new ArrayList<>();
        RevisionProducer producer = new RevisionProducer();
        if (producer.currentRevision() != 0L || producer.currentHash() != 0L || producer.hasObserved()) {
            prodProblems.add("fresh producer not at initial (0, 0, false) state");
        }
        if (producer.observe(0L) != 1L || producer.currentRevision() != 1L
                || producer.currentHash() != 0L || !producer.hasObserved()) {
            prodProblems.add("first observe(0L) did not give revision 1");
        }
        if (producer.observe(0L) != 1L) {
            prodProblems.add("repeat observe(0L) advanced revision");
        }
        Random rng = new Random(7721007L);
        long expRev = 1L;
        long expHash = 0L;
        long[] special = {0L, -1L, Long.MIN_VALUE, Long.MAX_VALUE, 1L, -100L};
        for (int i = 0; i < 2000; i++) {
            long h = (i % 3 == 0) ? expHash
                    : (i % 7 == 0) ? special[rng.nextInt(special.length)]
                    : (rng.nextInt(4) == 0 ? rng.nextInt(20) - 10 : rng.nextLong());
            if (h != expHash) {
                expRev++;
            }
            expHash = h;
            long got = producer.observe(h);
            if (got != expRev || producer.currentRevision() != expRev || producer.currentHash() != expHash
                    || !producer.hasObserved()) {
                if (prodProblems.size() < 6) {
                    prodProblems.add("step " + i + " expected rev=" + expRev + " hash=" + expHash
                            + " got rev=" + got + "/" + producer.currentRevision()
                            + " hash=" + producer.currentHash());
                }
            }
        }
        RevisionProducer negativeFirst = new RevisionProducer();
        if (negativeFirst.observe(-77L) != 1L || negativeFirst.currentHash() != -77L) {
            prodProblems.add("fresh producer first negative hash did not start at rev 1");
        }
        assertEquals("INV-VC-07 RevisionProducer monotonic law", Collections.<String>emptyList(), prodProblems);

        List<String> gateProblems = new ArrayList<>();
        VariableRevisionGate g = new VariableRevisionGate();
        expectNotice(gateProblems, "initial invalid rev", g, 0L, 5L,
                VariableRevisionGate.NoticeResult.IGNORED_INVALID_REVISION, 0L, 0L, false, 0L, 0L);
        expectNotice(gateProblems, "first notice", g, 1L, 100L,
                VariableRevisionGate.NoticeResult.PENDING_CAPTURE, 1L, 100L, false, 0L, 0L);
        expectBake(gateProblems, "valid bake 1", g, 1L, 100L, true,
                VariableRevisionGate.BakeResult.APPLIED, 1L, 100L, true, 1L, 100L);
        expectNotice(gateProblems, "duplicate already active", g, 1L, 100L,
                VariableRevisionGate.NoticeResult.UNCHANGED_ALREADY_ACTIVE, 1L, 100L, true, 1L, 100L);
        expectNotice(gateProblems, "conflicting same rev", g, 1L, 999L,
                VariableRevisionGate.NoticeResult.IGNORED_DUPLICATE_CONFLICT, 1L, 100L, true, 1L, 100L);
        expectNotice(gateProblems, "stale notice", g, 0L, 100L,
                VariableRevisionGate.NoticeResult.IGNORED_INVALID_REVISION, 1L, 100L, true, 1L, 100L);
        g.onNotice(5L, 500L); // establish lastNotified 5
        expectNotice(gateProblems, "stale below 5", g, 4L, 100L,
                VariableRevisionGate.NoticeResult.IGNORED_STALE, 5L, 500L, false, 0L, 0L);
        expectBake(gateProblems, "superseded old rev bake", g, 1L, 100L, true,
                VariableRevisionGate.BakeResult.IGNORED_SUPERSEDED, 5L, 500L, false, 0L, 0L);
        expectBake(gateProblems, "superseded same rev wrong hash bake", g, 5L, 999L, true,
                VariableRevisionGate.BakeResult.IGNORED_SUPERSEDED, 5L, 500L, false, 0L, 0L);
        expectBake(gateProblems, "reject invalid current bake", g, 5L, 500L, false,
                VariableRevisionGate.BakeResult.REJECTED_INVALID, 5L, 500L, false, 0L, 0L);
        expectBake(gateProblems, "apply current after reject", g, 5L, 500L, true,
                VariableRevisionGate.BakeResult.APPLIED, 5L, 500L, true, 5L, 500L);
        g.invalidateActive();
        expectNotice(gateProblems, "same notice after invalidate re-pends", g, 5L, 500L,
                VariableRevisionGate.NoticeResult.PENDING_CAPTURE, 5L, 500L, false, 0L, 0L);
        g.reset();
        if (g.isActive() || g.getLastNotifiedRevision() != 0L || g.getLastNotifiedHash() != 0L
                || g.getActiveRevision() != 0L || g.getActiveHash() != 0L) {
            gateProblems.add("reset did not zero all gate fields");
        }

        // Random schedule with deliberate conflicts, stale notices, superseded bakes and invalidations.
        VariableRevisionGate r = new VariableRevisionGate();
        Random rr = new Random(555777L);
        boolean sawApplied = false, sawSuper = false, sawReject = false, sawUnchanged = false;
        boolean sawStale = false, sawConflict = false, sawInvalidRev = false, sawPending = false;
        for (int step = 0; step < 5000; step++) {
            long beforeLR = r.getLastNotifiedRevision();
            long beforeLH = r.getLastNotifiedHash();
            long beforeAR = r.getActiveRevision();
            long beforeAH = r.getActiveHash();
            boolean beforeActive = r.isActive();
            int kind = rr.nextInt(20);
            if (kind <= 6) {
                long rev;
                if (kind <= 2) {
                    rev = beforeLR + 1L + rr.nextInt(3);
                } else if (kind == 3) {
                    rev = beforeLR;
                } else if (kind == 4) {
                    rev = beforeLR - rr.nextInt(3);
                } else if (kind == 5) {
                    rev = beforeLR == 0L ? rr.nextInt(3) : beforeLR;
                } else {
                    rev = -rr.nextInt(4);
                }
                long hash = rr.nextInt(5) == 0 ? beforeLH : rr.nextLong();
                VariableRevisionGate.NoticeResult nr = r.onNotice(rev, hash);
                if (nr == VariableRevisionGate.NoticeResult.PENDING_CAPTURE) {
                    sawPending = true;
                    if (!(rev > beforeLR) && !(rev == beforeLR && hash == beforeLH && !beforeActive
                            && beforeAR == 0L)) {
                        gateProblems.add("step " + step + " PENDING_CAPTURE from unexpected pre-state rev="
                                + rev + " beforeLR=" + beforeLR);
                    }
                } else if (nr == VariableRevisionGate.NoticeResult.UNCHANGED_ALREADY_ACTIVE) {
                    sawUnchanged = true;
                    if (rev != beforeLR || hash != beforeLH || !beforeActive) {
                        gateProblems.add("step " + step + " UNCHANGED_ALREADY_ACTIVE without active same notice");
                    }
                } else if (nr == VariableRevisionGate.NoticeResult.IGNORED_STALE) {
                    sawStale = true;
                    if (rev <= 0L || rev >= beforeLR) {
                        gateProblems.add("step " + step + " IGNORED_STALE for rev=" + rev + " before=" + beforeLR);
                    }
                } else if (nr == VariableRevisionGate.NoticeResult.IGNORED_DUPLICATE_CONFLICT) {
                    sawConflict = true;
                    if (rev != beforeLR || hash == beforeLH) {
                        gateProblems.add("step " + step + " DUPLICATE_CONFLICT fields rev=" + rev);
                    }
                } else if (nr == VariableRevisionGate.NoticeResult.IGNORED_INVALID_REVISION) {
                    sawInvalidRev = true;
                    if (rev > 0L) {
                        gateProblems.add("step " + step + " IGNORED_INVALID_REVISION for positive rev " + rev);
                    }
                }
                if (nr == VariableRevisionGate.NoticeResult.IGNORED_INVALID_REVISION
                        || nr == VariableRevisionGate.NoticeResult.IGNORED_STALE
                        || nr == VariableRevisionGate.NoticeResult.IGNORED_DUPLICATE_CONFLICT
                        || nr == VariableRevisionGate.NoticeResult.UNCHANGED_ALREADY_ACTIVE) {
                    if (r.getLastNotifiedRevision() != beforeLR || r.getLastNotifiedHash() != beforeLH
                            || r.getActiveRevision() != beforeAR || r.getActiveHash() != beforeAH
                            || r.isActive() != beforeActive) {
                        gateProblems.add("step " + step + " non-mutating notice " + nr + " mutated state");
                    }
                }
                if (nr == VariableRevisionGate.NoticeResult.PENDING_CAPTURE && rev > beforeLR
                        && (r.getLastNotifiedRevision() != rev || r.getLastNotifiedHash() != hash
                        || r.getActiveRevision() != 0L || r.isActive())) {
                    gateProblems.add("step " + step + " newer notice failed to clear active and store notice");
                }
            } else if (kind <= 12) {
                long forRev = rr.nextInt(3) == 0 ? beforeLR : rr.nextInt(20);
                long hash = rr.nextInt(3) == 0 ? beforeLH : rr.nextLong();
                boolean valid = rr.nextInt(4) != 0;
                VariableRevisionGate.BakeResult br = r.onBakeResult(forRev, hash, valid);
                if (br == VariableRevisionGate.BakeResult.IGNORED_SUPERSEDED) {
                    sawSuper = true;
                    if (forRev == beforeLR && hash == beforeLH && forRev > 0L) {
                        gateProblems.add("step " + step + " matching bake marked IGNORED_SUPERSEDED");
                    }
                } else if (br == VariableRevisionGate.BakeResult.REJECTED_INVALID) {
                    sawReject = true;
                    if (valid || forRev != beforeLR || hash != beforeLH || forRev <= 0L) {
                        gateProblems.add("step " + step + " REJECTED_INVALID for non-matching/valid bake");
                    }
                } else if (br == VariableRevisionGate.BakeResult.APPLIED) {
                    sawApplied = true;
                    if (!valid || forRev != beforeLR || hash != beforeLH || forRev <= 0L) {
                        gateProblems.add("step " + step + " APPLIED for non-matching or invalid bake");
                    }
                }
                if (br == VariableRevisionGate.BakeResult.IGNORED_SUPERSEDED) {
                    if (r.getLastNotifiedRevision() != beforeLR || r.getLastNotifiedHash() != beforeLH
                            || r.getActiveRevision() != beforeAR || r.getActiveHash() != beforeAH
                            || r.isActive() != beforeActive) {
                        gateProblems.add("step " + step + " IGNORED_SUPERSEDED mutated state");
                    }
                } else if (br == VariableRevisionGate.BakeResult.REJECTED_INVALID) {
                    if (r.isActive() || r.getActiveRevision() != 0L || r.getActiveHash() != 0L
                            || r.getLastNotifiedRevision() != beforeLR || r.getLastNotifiedHash() != beforeLH) {
                        gateProblems.add("step " + step + " REJECTED_INVALID state mismatch");
                    }
                } else if (br == VariableRevisionGate.BakeResult.APPLIED
                        && (r.getActiveRevision() != forRev || r.getActiveHash() != hash || !r.isActive())) {
                    gateProblems.add("step " + step + " APPLIED did not set active matching fields");
                }
            } else if (kind == 19 && rr.nextInt(8) == 0) {
                r.reset();
                if (r.getLastNotifiedRevision() != 0L || r.getLastNotifiedHash() != 0L
                        || r.getActiveRevision() != 0L || r.getActiveHash() != 0L || r.isActive()) {
                    gateProblems.add("step " + step + " reset did not zero all fields");
                }
            } else {
                r.invalidateActive();
                if (r.isActive() || r.getLastNotifiedRevision() != beforeLR
                        || r.getLastNotifiedHash() != beforeLH || r.getActiveRevision() != 0L
                        || r.getActiveHash() != 0L) {
                    gateProblems.add("step " + step + " invalidateActive state mismatch");
                }
            }
            // Universal invariants after every call.
            long afterLR = r.getLastNotifiedRevision();
            long afterLH = r.getLastNotifiedHash();
            if (afterLR < 0L) {
                gateProblems.add("step " + step + " negative lastNotifiedRevision");
            }
            if (kind < 19 && afterLR < beforeLR) {
                gateProblems.add("step " + step + " lastNotifiedRevision decreased on non-reset op");
            }
            if (r.getActiveRevision() == 0L && r.getActiveHash() != 0L) {
                gateProblems.add("step " + step + " activeHash non-zero while activeRevision zero");
            }
            boolean expectedActive = r.getActiveRevision() != 0L && afterLR > 0L
                    && r.getActiveRevision() == afterLR && r.getActiveHash() == afterLH;
            if (r.isActive() != expectedActive) {
                gateProblems.add("step " + step + " isActive flag disagrees with active/last fields");
            }
        }
        if (!(sawApplied && sawSuper && sawReject && sawUnchanged && sawStale && sawConflict
                && sawInvalidRev && sawPending)) {
            gateProblems.add("random schedule did not reach all notice/bake result kinds");
        }
        List<String> capped = gateProblems.size() > 8 ? gateProblems.subList(0, 8) : gateProblems;
        assertEquals("INV-VC-07 VariableRevisionGate state law",
                Collections.<String>emptyList(), new ArrayList<>(capped));
    }

    /**
     * INV-VC-08 regions: exact F7 role table and family constants, per-coil V3 CHASSIS sockets and
     * +X/+Y/+Z link struts, capacitor cell/sink V3 sockets including vertical stacks, G04 identity.
     */
    @Test
    @Pins("INV-VC-08")
    @RedWitness(verdict = "F7 role table exact block-to-role mapping", member = "VariableFamily#roleForRegistryId", note = "mapped stellurgy:jumpheatsink to role cell instead of sink in VariableFamily.JUMP_CAPACITOR.roleForRegistryId", fails = "JUMP_CAPACITOR.roleForRegistryId(stellurgy:jumpheatsink) expected sink got cell", on = "2026-12-26")
    @RedWitness(verdict = "hyperdrive +X/+Y/+Z coil link struts of 16 triangles", member = "VariableCompositionGenerator#generate", note = "checked x+2 offset instead of +X adjacent coil for connector strut in VariableCompositionGenerator.generateHyperdrive", fails = "coil fixture 0 links=2 run tris=16 expected 32", on = "2026-12-26")
    @RedWitness(verdict = "capacitor detail sockets carry real cell/sink roles", member = "VariableCompositionGenerator#generate", note = "tagged all capacitor detail GeneratedSocket roles as sink instead of their real cell/sink role in VariableCompositionGenerator.generateCapacitor", fails = "capacitor socket mismatch for role cell at 0,1,0: role=sink", on = "2026-12-26")
    public void bankSocketsAndCoilLinksFollowRealGraph() {
        List<String> roleProblems = new ArrayList<>();
        String[][] idsByFam = {
                {"stellurgy:gunbarrel", "stellurgy:gunammofeed", "stellurgy:guncooling", "stellurgy:gunbeamemitter"},
                {"stellurgy:hyperdrivecoil"},
                {"stellurgy:jumpcapacitorcell", "stellurgy:jumpheatsink"},
        };
        String[][] rolesByFam = {
                {"barrel", "feed", "cooling", "emitter"},
                {"coil"},
                {"cell", "sink"},
        };
        VariableFamily[] fams = {VariableFamily.TURRET, VariableFamily.HYPERDRIVE, VariableFamily.JUMP_CAPACITOR};
        String[] ctrlIds = {"stellurgy:turret", "stellurgy:hyperdrivegenerator", "stellurgy:jumpcapacitor"};
        PartBand[] bands = {PartBand.V1, PartBand.V3, PartBand.V3};
        for (int f = 0; f < 3; f++) {
            VariableFamily fam = fams[f];
            if (!ctrlIds[f].equals(fam.getControllerId()) || fam.getBand() != bands[f]
                    || !"normal".equals(fam.getDetailVariant())) {
                roleProblems.add("family constants wrong for " + fam + ": " + fam.getControllerId()
                        + " " + fam.getBand() + " " + fam.getDetailVariant());
            }
            for (int k = 0; k < idsByFam[f].length; k++) {
                String id = idsByFam[f][k];
                if (!rolesByFam[f][k].equals(fam.roleForRegistryId(id))) {
                    roleProblems.add(fam + ".roleForRegistryId(" + id + ") expected "
                            + rolesByFam[f][k] + " got " + fam.roleForRegistryId(id));
                }
                for (int other = 0; other < 3; other++) {
                    if (other != f && fams[other].roleForRegistryId(id) != null) {
                        roleProblems.add("foreign family " + fams[other] + " mapped " + id);
                    }
                }
            }
            if (fam.roleForRegistryId(null) != null || fam.roleForRegistryId("minecraft:stone") != null
                    || fam.roleForRegistryId(fam.getControllerId()) != null
                    || fam.roleForRegistryId("stellurgy:unknownpart") != null) {
                roleProblems.add(fam + " mapped null/controller/unknown id to a role");
            }
        }
        assertEquals("INV-VC-08 F7 role table and family constants", Collections.<String>emptyList(), roleProblems);

        VariableCompositionGenerator gen = new VariableCompositionGenerator(loadRealCatalogue(), loadRealFragments());
        List<List<CompositionMemberCell>> coilFixtures = new ArrayList<>();
        coilFixtures.add(Arrays.asList(cell(1, 0, 0, "stellurgy:hyperdrivecoil"),
                cell(2, 0, 0, "stellurgy:hyperdrivecoil"), cell(3, 0, 0, "stellurgy:hyperdrivecoil")));
        coilFixtures.add(Arrays.asList(cell(1, 0, 0, "stellurgy:hyperdrivecoil"),
                cell(2, 0, 0, "stellurgy:hyperdrivecoil"), cell(3, 0, 0, "stellurgy:hyperdrivecoil"),
                cell(3, 1, 0, "stellurgy:hyperdrivecoil")));
        List<CompositionMemberCell> cube8 = new ArrayList<>();
        for (int x = 1; x <= 2; x++) {
            for (int y = 1; y <= 2; y++) {
                for (int z = 1; z <= 2; z++) {
                    cube8.add(cell(x, y, z, "stellurgy:hyperdrivecoil"));
                }
            }
        }
        coilFixtures.add(cube8);
        coilFixtures.add(Arrays.asList(cell(-1, 0, 2, "stellurgy:hyperdrivecoil"),
                cell(0, 0, 2, "stellurgy:hyperdrivecoil"), cell(-1, 1, 2, "stellurgy:hyperdrivecoil")));

        List<String> coilProblems = new ArrayList<>();
        for (int f = 0; f < coilFixtures.size(); f++) {
            List<CompositionMemberCell> cells = coilFixtures.get(f);
            GeneratedComposition comp = gen.generate(VariableFamily.HYPERDRIVE, f + 2L, cells, 90).getComposition();
            Set<String> posSet = new HashSet<>();
            for (CompositionMemberCell c : cells) {
                posSet.add(c.positionKey());
            }
            int links = 0;
            for (CompositionMemberCell c : cells) {
                if (posSet.contains((c.getDx() + 1) + "," + c.getDy() + "," + c.getDz())) links++;
                if (posSet.contains(c.getDx() + "," + (c.getDy() + 1) + "," + c.getDz())) links++;
                if (posSet.contains(c.getDx() + "," + c.getDy() + "," + (c.getDz() + 1))) links++;
            }
            int detailSockets = 0;
            for (GeneratedSocket s : comp.getSockets()) {
                SocketSpec sp = s.getSocket();
                double[] fwd = sp.getForward();
                if (!s.isRun() && "coil".equals(s.getRole())) {
                    detailSockets++;
                    double[] centre = sp.mapLocal(0.5, 0.5, 0.5);
                    if (sp.getFrame() != SocketFrame.CHASSIS || sp.getSizeClass() != SizeClass.CELL
                            || !"coil".equals(s.getRole()) || s.getSourceCells().size() != 1
                            || !vecNear(sp.getUp(), new double[]{0, 1, 0}, EPS)
                            || Math.abs(norm(fwd) - 1.0D) > 1.0e-9D
                            || Math.abs(fwd[1]) > 1.0e-12D
                            || Math.abs(dot(sp.getUp(), fwd)) > 1.0e-9D
                            || !vecNear(centre, new double[]{s.getSourceCells().get(0).getDx(),
                                    s.getSourceCells().get(0).getDy(), s.getSourceCells().get(0).getDz()}, EPS)
                            || !"stellurgy:models/block/models/variable/coil_v3.obj".equals(s.getOutcome().getModel())
                            || s.getOutcome().getBand() != PartBand.V3
                            || s.getOutcome().getExpectedTriangles() != 148) {
                        coilProblems.add("fixture " + f + " bad coil detail socket: frame=" + sp.getFrame()
                                + " role=" + s.getRole() + " model=" + s.getOutcome().getModel());
                    }
                }
            }
            int expectedRunTris = 16 * links;
            if (detailSockets != cells.size() || comp.getSockets().size() != cells.size()
                    || comp.getChassisRunMesh().triangleCount() != expectedRunTris
                    || comp.getRunTriangles() != expectedRunTris
                    || comp.getYawRunMesh().triangleCount() != 0
                    || comp.getPitchRunMesh().triangleCount() != 0
                    || comp.getMuzzleSocket() != null || comp.getMemberCount() != cells.size()
                    || comp.getBudget().getTotalTriangles() != 90 + expectedRunTris + 148 * cells.size()) {
                coilProblems.add("coil fixture " + f + " links=" + links + " run tris="
                        + comp.getChassisRunMesh().triangleCount() + " expected " + expectedRunTris
                        + " detailSockets=" + detailSockets);
            }
        }
        assertEquals("INV-VC-08 hyperdrive sockets and coil links", Collections.<String>emptyList(), coilProblems);

        List<String> capProblems = new ArrayList<>();
        List<CompositionMemberCell> capCells = Arrays.asList(
                cell(0, 1, 0, "stellurgy:jumpcapacitorcell"),
                cell(0, 2, 0, "stellurgy:jumpcapacitorcell"),
                cell(0, 3, 0, "stellurgy:jumpheatsink"),
                cell(2, 0, 1, "stellurgy:jumpcapacitorcell"),
                cell(-1, 0, 2, "stellurgy:jumpheatsink"),
                cell(2, 1, 1, "stellurgy:jumpheatsink"));
        GeneratedComposition capComp = gen.generate(VariableFamily.JUMP_CAPACITOR, 5L, capCells, 80).getComposition();
        for (GeneratedSocket s : capComp.getSockets()) {
            SocketSpec sp = s.getSocket();
            CompositionMemberCell sc = s.getSourceCells().get(0);
            String expectedRole = "stellurgy:jumpcapacitorcell".equals(sc.getRegistryId()) ? "cell" : "sink";
            String expectedModel = "cell".equals(expectedRole)
                    ? "stellurgy:models/block/models/variable/capacitor_cell_v3.obj"
                    : "stellurgy:models/block/models/variable/heat_sink_v3.obj";
            int expectedTris = "cell".equals(expectedRole) ? 192 : 172;
            double[] right = sp.getRight();
            double[] up = sp.getUp();
            double[] fwd = sp.getForward();
            boolean basisOk = Math.abs(norm(fwd) - 1.0D) <= EPS && Math.abs(norm(up) - 1.0D) <= EPS
                    && Math.abs(norm(right) - 1.0D) <= EPS && Math.abs(dot(up, fwd)) <= EPS
                    && Math.abs(dot(right, fwd)) <= EPS && Math.abs(dot(right, up)) <= EPS
                    && Math.abs(dot(right, cross(up, fwd)) - 1.0D) <= EPS;
            if (!s.getRole().equals(expectedRole) || !sp.getAcceptsVisualRoles().contains(expectedRole)
                    || sp.getFrame() != SocketFrame.CHASSIS || sp.getSizeClass() != SizeClass.CELL
                    || !basisOk || !vecNear(up, new double[]{0, 1, 0}, EPS)
                    || !vecNear(sp.mapLocal(0.5, 0.5, 0.5), new double[]{sc.getDx(), sc.getDy(), sc.getDz()}, EPS)
                    || !expectedModel.equals(s.getOutcome().getModel())
                    || s.getOutcome().getBand() != PartBand.V3
                    || s.getOutcome().getExpectedTriangles() != expectedTris) {
                capProblems.add("capacitor socket mismatch for role " + expectedRole + " at "
                        + sc.positionKey() + ": role=" + s.getRole() + " model=" + s.getOutcome().getModel());
            }
        }
        if (capComp.getRunTriangles() != 0 || capComp.getChassisRunMesh().triangleCount() != 0
                || capComp.getMuzzleSocket() != null || !capComp.getBudget().isOk()) {
            capProblems.add("capacitor runs or muzzle non-empty or budget failed");
        }
        List<CompositionMemberCell> shuffledCap = new ArrayList<>(capCells);
        Collections.shuffle(shuffledCap, new Random(8080L));
        GeneratedComposition capAtOtherRev = gen.generate(VariableFamily.JUMP_CAPACITOR, 77L, shuffledCap, 80)
                .getComposition();
        if (!capComp.getManifestIdentity().equals(capAtOtherRev.getManifestIdentity())
                || capComp.getCompositionHash() != capAtOtherRev.getCompositionHash()) {
            capProblems.add("capacitor manifestIdentity/compositionHash changed under shuffle or revision");
        }
        List<CompositionMemberCell> shuffledCoil = new ArrayList<>(cube8);
        Collections.shuffle(shuffledCoil, new Random(9090L));
        GeneratedComposition coilA = gen.generate(VariableFamily.HYPERDRIVE, 3L, cube8, 80).getComposition();
        GeneratedComposition coilB = gen.generate(VariableFamily.HYPERDRIVE, 99L, shuffledCoil, 80).getComposition();
        if (!coilA.getManifestIdentity().equals(coilB.getManifestIdentity())) {
            capProblems.add("hyperdrive manifestIdentity changed under shuffle/revision");
        }
        assertEquals("INV-VC-08 capacitor sockets and bank manifest identity",
                Collections.<String>emptyList(), capProblems);
    }

    /**
     * INV-VC-09: real variable fragment part descriptors and OBJ/MTL audit pass plus independent
     * OBJ triangulation and [0,1] bounds; exact refusal codes under tampering; null-arg refusals and
     * palette/hex helpers.
     */
    @Test
    @Pins("INV-VC-09")
    @RedWitness(verdict = "auditAll OK pass law", member = "VariableDetailCatalogue#auditAll", note = "returned reason code PARTIAL instead of OK on successful VariableDetailCatalogue.auditAll", fails = "auditAll failed: ok=true code=PARTIAL", on = "2026-12-26")
    @RedWitness(verdict = "TRIANGLE_COUNT_MISMATCH refusal code", member = "VariableDetailCatalogue#auditModel", note = "dropped measuredTriangles != expectedTriangles comparison from VariableDetailCatalogue.auditModel so a tampered expectedTriangles passed", fails = "triMismatch=OK}", on = "2026-12-26")
    @RedWitness(verdict = "PALETTE_OUTSIDE_BAND refusal code", member = "VariableDetailCatalogue#auditModel", note = "changed outside-band palette membership check to palette.isEmpty() in VariableDetailCatalogue.auditModel so foreign band materials were not flagged PALETTE_OUTSIDE_BAND", fails = "paletteOutsideBand=MISSING_KD", on = "2026-12-26")
    @RedWitness(verdict = "auditAll null lookup refused with IllegalArgumentException", member = "VariableDetailCatalogue#auditAll", note = "replaced IllegalArgumentException refusal of null lookup in VariableDetailCatalogue.auditAll with a returned failure Audit so auditAll(null) returned instead of refusing", fails = "auditAll(null) accepted", on = "2026-12-26")
    public void variableDetailAssetsPassAuditAndRefuseTampering() {
        SocketFragmentLibrary fragmentLibrary = loadRealFragments();
        List<PartDescriptor> variableParts = new ArrayList<>();
        for (PartDescriptor d : fragmentLibrary.getParts()) {
            if (!"motor".equals(d.getRole())) {
                variableParts.add(d);
            }
        }
        VariableDetailCatalogue cat = new VariableDetailCatalogue(variableParts);

        Map<String, Integer> expectedTrisById = new LinkedHashMap<>();
        expectedTrisById.put("stellurgy:gunammofeed", 132);
        expectedTrisById.put("stellurgy:guncooling", 160);
        expectedTrisById.put("stellurgy:gunbeamemitter", 168);
        expectedTrisById.put("stellurgy:hyperdrivecoil", 148);
        expectedTrisById.put("stellurgy:jumpcapacitorcell", 192);
        expectedTrisById.put("stellurgy:jumpheatsink", 172);

        List<String> passProblems = new ArrayList<>();
        if (!fragmentLibrary.getRefusals().isEmpty()) {
            passProblems.add("variable fragment load produced refusals: " + fragmentLibrary.getRefusals().size());
        }
        VariableDetailCatalogue.AssetTextLookup lookup = new VariableDetailCatalogue.AssetTextLookup() {
            @Override
            public String readAsset(String assetPath) {
                return readClasspathAsset(assetPath);
            }
        };
        VariableDetailCatalogue.Audit audit = cat.auditAll(lookup);
        if (!audit.isOk() || !"OK".equals(audit.getReasonCode())
                || audit.getAuditedModels() != expectedTrisById.size()
                || audit.getMeasuredTrianglesByModel().size() != expectedTrisById.size()) {
            passProblems.add("auditAll failed: ok=" + audit.isOk() + " code=" + audit.getReasonCode()
                    + " summary=" + audit.getSummary());
        }
        Set<String> modelsSeen = new HashSet<>();
        Set<String> idsSeen = new HashSet<>();
        for (PartDescriptor d : cat.getDescriptors()) {
            idsSeen.add(d.getId());
            Integer want = expectedTrisById.get(d.getId());
            if (want == null || d.getExpectedTriangles() != want.intValue()) {
                passProblems.add("descriptor " + d.getId() + " expectedTriangles " + d.getExpectedTriangles()
                        + " != authored " + want);
                continue;
            }
            PartBand wantBand = d.getId().contains("hyperdrive") || d.getId().contains("jump")
                    ? PartBand.V3 : PartBand.V1;
            if (d.getBand() != wantBand || d.getSizeClass() != SizeClass.CELL
                    || !d.getVariants().contains("normal")) {
                passProblems.add("descriptor " + d.getId() + " band/size/variants mismatch");
            }
            Integer measured = audit.getMeasuredTrianglesByModel().get(d.getModel());
            if (measured == null || measured.intValue() != want.intValue()) {
                passProblems.add("measuredTrianglesByModel for " + d.getModel() + " = " + measured
                        + " != " + want);
            }
            modelsSeen.add(d.getModel());
            String objPath = VariableDetailCatalogue.assetPathForModel(d.getModel());
            int independentTris = 0;
            int vCount = 0;
            for (String raw : readClasspathAsset(objPath).split("\\r?\\n")) {
                String line = raw.trim();
                if (line.startsWith("v ")) {
                    String[] p = line.split("\\s+");
                    vCount++;
                    for (int k = 1; k <= 3; k++) {
                        double c = Double.parseDouble(p[k]);
                        if (!(c >= 0.0D && c <= 1.0D)) {
                            passProblems.add("vertex coord outside [0,1] in " + d.getModel() + ": " + c);
                        }
                    }
                } else if (line.startsWith("f ")) {
                    String[] tokens = line.substring(2).trim().split("\\s+");
                    independentTris += (tokens.length - 2);
                }
            }
            if (independentTris != want.intValue() || vCount <= 0) {
                passProblems.add("independent OBJ count " + independentTris + " != " + want
                        + " for " + d.getModel());
            }
            PartDescriptor found = cat.findByModel(d.getModel());
            if (found != d) {
                passProblems.add("findByModel did not return matching descriptor for " + d.getModel());
            }
        }
        if (idsSeen.size() != expectedTrisById.size() || !idsSeen.equals(expectedTrisById.keySet())
                || modelsSeen.size() != expectedTrisById.size()
                || cat.findByModel("stellurgy:models/block/models/variable/missing.obj") != null
                || cat.findByModel(null) != null) {
            passProblems.add("descriptor id/model coverage or findByModel lookup mismatch");
        }
        if (!"assets/stellurgy/models/x.obj".equals(VariableDetailCatalogue.assetPathForModel("stellurgy:models/x.obj"))
                || !"assets/minecraft/models/x.obj".equals(VariableDetailCatalogue.assetPathForModel("models/x.obj"))
                || VariableDetailCatalogue.assetPathForModel(null) != null) {
            passProblems.add("assetPathForModel mapping mismatch");
        }
        assertEquals("INV-VC-09 real catalogue and asset audit pass law",
                Collections.<String>emptyList(), passProblems);

        // Refusal cases by exact reason code.
        Map<String, String> expectedCodes = new TreeMap<>();
        Map<String, String> actualCodes = new TreeMap<>();
        PartDescriptor feed = null;
        for (PartDescriptor d : cat.getDescriptors()) {
            if ("feed".equals(d.getRole())) {
                feed = d;
            }
        }
        assertTrue("feed descriptor present in real catalogue", feed != null);
        String feedObjPath = VariableDetailCatalogue.assetPathForModel(feed.getModel());
        String feedMtlPath = feedObjPath.substring(0, feedObjPath.lastIndexOf('/') + 1)
                + feedObjPath.substring(feedObjPath.lastIndexOf('/') + 1, feedObjPath.lastIndexOf('.')) + ".mtl";
        String feedObj = readClasspathAsset(feedObjPath);
        String feedMtl = readClasspathAsset(feedMtlPath);

        VariableDetailCatalogue.Audit triMismatch = cat.auditModel(new PartDescriptor(feed.getId(),
                feed.getVariants(), feed.getRole(), feed.getBand().name(), feed.getSizeClass().name(),
                feed.getModel(), feed.getExpectedTriangles() + 1), lookup);
        expectedCodes.put("triMismatch", "TRIANGLE_COUNT_MISMATCH");
        actualCodes.put("triMismatch", triMismatch.isOk() ? "OK" : triMismatch.getReasonCode());

        VariableDetailCatalogue.Audit fragOver = cat.auditModel(new PartDescriptor(feed.getId(),
                feed.getVariants(), feed.getRole(), feed.getBand().name(), feed.getSizeClass().name(),
                feed.getModel(), 321), lookup);
        expectedCodes.put("fragOver", "FRAGMENT_BUDGET_EXCEEDED");
        actualCodes.put("fragOver", fragOver.isOk() ? "OK" : fragOver.getReasonCode());

        final String missingObjOverride = feedObjPath;
        VariableDetailCatalogue.Audit missObj = cat.auditModel(feed, withOverride(missingObjOverride, null));
        expectedCodes.put("missObj", "MISSING_OBJ");
        actualCodes.put("missObj", missObj.isOk() ? "OK" : missObj.getReasonCode());

        StringBuilder badMtllib = new StringBuilder();
        for (String line : feedObj.split("\\r?\\n")) {
            if (line.trim().startsWith("mtllib ")) {
                badMtllib.append("mtllib wrong_sibling.mtl\n");
            } else {
                badMtllib.append(line).append('\n');
            }
        }
        expectedCodes.put("mtllibMismatch", "MTLLIB_MISMATCH");
        actualCodes.put("mtllibMismatch", codeOf(cat.auditModel(feed, withOverride(feedObjPath, badMtllib.toString()))));

        // Replace Kd of the first used material in feed's MTL, keeping the material name in palette.
        String usedMat = null;
        for (String line : feedObj.split("\\r?\\n")) {
            String s = line.trim();
            if (s.startsWith("usemtl ")) {
                usedMat = s.substring(7).trim();
                break;
            }
        }
        assertTrue("feed OBJ uses at least one material", usedMat != null);
        StringBuilder kdMtl = new StringBuilder();
        boolean inUsed = false;
        boolean replacedKd = false;
        for (String line : feedMtl.split("\\r?\\n")) {
            String s = line.trim();
            if (s.startsWith("newmtl ")) {
                inUsed = usedMat.equals(s.substring(7).trim());
            } else if (inUsed && s.startsWith("Kd ") && !replacedKd) {
                kdMtl.append("Kd 0.987 0.654 0.321\n");
                replacedKd = true;
                continue;
            }
            kdMtl.append(line).append('\n');
        }
        assertTrue("replaced a Kd line for used material", replacedKd);
        expectedCodes.put("kdMismatch", "KD_MISMATCH");
        actualCodes.put("kdMismatch", codeOf(cat.auditModel(feed, withOverride(feedMtlPath, kdMtl.toString()))));

        StringBuilder foreignPalette = new StringBuilder();
        for (String line : feedObj.split("\\r?\\n")) {
            if (line.trim().startsWith("usemtl ")) {
                foreignPalette.append("usemtl v3_crystal_purple\n");
            } else {
                foreignPalette.append(line).append('\n');
            }
        }
        if (!VariableDetailCatalogue.paletteHexForBand(PartBand.V3).containsKey("v3_crystal_purple")
                || VariableDetailCatalogue.paletteHexForBand(PartBand.V1).containsKey("v3_crystal_purple")) {
            passProblems.add("test precondition for V3-only material broken");
        }
        expectedCodes.put("paletteOutsideBand", "PALETTE_OUTSIDE_BAND");
        actualCodes.put("paletteOutsideBand",
                codeOf(cat.auditModel(feed, withOverride(feedObjPath, foreignPalette.toString()))));

        StringBuilder malformed = new StringBuilder();
        boolean faceReplaced = false;
        for (String line : feedObj.split("\\r?\\n")) {
            String s = line.trim();
            if (!faceReplaced && s.startsWith("f ")) {
                String[] parts = s.split("\\s+");
                int idx = parts[1].indexOf("//");
                assertTrue("face token has v//vn form: " + parts[1], idx > 0);
                parts[1] = parts[1].substring(0, idx) + "/" + parts[1].substring(idx + 2);
                StringBuilder joined = new StringBuilder("f");
                for (int k = 1; k < parts.length; k++) {
                    joined.append(' ').append(parts[k]);
                }
                malformed.append(joined).append('\n');
                faceReplaced = true;
            } else {
                malformed.append(line).append('\n');
            }
        }
        assertTrue("replaced a face token", faceReplaced);
        expectedCodes.put("malformedFace", "MALFORMED_FACE");
        actualCodes.put("malformedFace", codeOf(cat.auditModel(feed, withOverride(feedObjPath, malformed.toString()))));

        expectedCodes.put("missMtl", "MISSING_MTL");
        actualCodes.put("missMtl", codeOf(cat.auditModel(feed, withOverride(feedMtlPath, null))));

        assertEquals("INV-VC-09 audit refusal codes by tamper case", expectedCodes, actualCodes);

        List<String> helperProblems = new ArrayList<>();
        expectIAE(helperProblems, "auditAll(null) accepted", new Runnable() {
            @Override
            public void run() {
                cat.auditAll(null);
            }
        });
        expectIAE(helperProblems, "auditModel(null, lookup) accepted", new Runnable() {
            @Override
            public void run() {
                cat.auditModel(null, lookup);
            }
        });
        final PartDescriptor feedDesc = feed;
        expectIAE(helperProblems, "auditModel(d, null) accepted", new Runnable() {
            @Override
            public void run() {
                cat.auditModel(feedDesc, null);
            }
        });
        double[] grey = VariableDetailCatalogue.hexToFloat01("#CCCCCC");
        if (!vecNear(grey, new double[]{204.0 / 255.0, 204.0 / 255.0, 204.0 / 255.0}, 1.0e-12D)) {
            helperProblems.add("hexToFloat01(#CCCCCC) mismatch: " + Arrays.toString(grey));
        }
        Map<String, String> p1 = VariableDetailCatalogue.paletteHexForBand(PartBand.V1);
        p1.clear();
        if (VariableDetailCatalogue.paletteHexForBand(PartBand.V1).size() != 9
                || VariableDetailCatalogue.paletteHexForBand(PartBand.V3).size() != 9) {
            helperProblems.add("paletteHexForBand returned shared mutable map or wrong key count");
        }
        assertEquals("INV-VC-09 audit null refusals and palette helpers",
                Collections.<String>emptyList(), helperProblems);
    }

    private static String codeOf(VariableDetailCatalogue.Audit a) {
        return a.isOk() ? "OK" : a.getReasonCode();
    }

    private static VariableDetailCatalogue.AssetTextLookup withOverride(final String path,
                                                                       final String text) {
        return new VariableDetailCatalogue.AssetTextLookup() {
            @Override
            public String readAsset(String assetPath) {
                if (path.equals(assetPath)) {
                    return text;
                }
                return readClasspathAsset(assetPath);
            }
        };
    }

    private static String readClasspathAsset(String assetPath) {
        InputStream in = VariableCompositionLawsTest.class.getClassLoader()
                .getResourceAsStream(assetPath);
        if (in == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        try (InputStream stream = in;
             BufferedReader reader = new BufferedReader(new InputStreamReader(stream,
                     StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (IOException e) {
            throw new IllegalStateException("failed reading asset " + assetPath, e);
        }
        return sb.toString();
    }

    private static VariableDetailCatalogue loadRealCatalogue() {
        return new VariableDetailCatalogue(loadRealFragments().getParts());
    }

    private static SocketFragmentLibrary loadRealFragments() {
        String indexJson = readClasspathAsset(SocketFragmentLibrary.INDEX_ASSET);
        List<String> ids = VisualSpecCodec.parseSocketFragmentIndex(indexJson);
        return SocketFragmentLibrary.load(ids, new VariableDetailCatalogue.AssetTextLookup() {
            @Override
            public String readAsset(String assetPath) {
                return readClasspathAsset(assetPath);
            }
        });
    }

    private static CompositionMemberCell cell(int x, int y, int z, String registryId) {
        return new CompositionMemberCell(x, y, z, registryId, "normal");
    }

    private static void expectFailure(List<String> problems, String expectedCode,
                                      GeneratedCompositionResult r, String summaryMustContain) {
        if (r.isOk() || r.getComposition() != null) {
            problems.add("expected failure " + expectedCode + " got ok composition="
                    + (r.getComposition() != null));
            return;
        }
        if (!expectedCode.equals(r.getReasonCode())) {
            problems.add("expected code " + expectedCode + " got " + r.getReasonCode()
                    + " summary=" + r.getSummary());
        }
        if (r.getSummary() == null || r.getSummary().trim().isEmpty()) {
            problems.add("failure " + expectedCode + " had blank summary");
        } else if (summaryMustContain != null && !r.getSummary().contains(summaryMustContain)) {
            problems.add("summary for " + expectedCode + " missing " + summaryMustContain + ": "
                    + r.getSummary());
        }
    }

    private static void expectIAE(List<String> problems, String label, Runnable r) {
        try {
            r.run();
            problems.add(label);
        } catch (IllegalArgumentException expected) {
            // Required refusal.
        }
    }

    private static void checkInt(List<String> problems, String name, int actual, int expected) {
        if (actual != expected) {
            problems.add(name + " expected " + expected + " got " + actual);
        }
    }

    private static void expectNotice(List<String> problems, String what, VariableRevisionGate g,
                                     long rev, long hash, VariableRevisionGate.NoticeResult expectedResult,
                                     long expLR, long expLH, boolean expActive, long expAR, long expAH) {
        VariableRevisionGate.NoticeResult got = g.onNotice(rev, hash);
        if (got != expectedResult || g.getLastNotifiedRevision() != expLR
                || g.getLastNotifiedHash() != expLH || g.isActive() != expActive
                || g.getActiveRevision() != expAR || g.getActiveHash() != expAH) {
            problems.add(what + ": got result=" + got + " last=(" + g.getLastNotifiedRevision() + ","
                    + g.getLastNotifiedHash() + ") active=" + g.isActive() + " activeFields=("
                    + g.getActiveRevision() + "," + g.getActiveHash() + ")");
        }
    }

    private static void expectBake(List<String> problems, String what, VariableRevisionGate g,
                                   long rev, long hash, boolean valid,
                                   VariableRevisionGate.BakeResult expectedResult,
                                   long expLR, long expLH, boolean expActive, long expAR, long expAH) {
        VariableRevisionGate.BakeResult got = g.onBakeResult(rev, hash, valid);
        if (got != expectedResult || g.getLastNotifiedRevision() != expLR
                || g.getLastNotifiedHash() != expLH || g.isActive() != expActive
                || g.getActiveRevision() != expAR || g.getActiveHash() != expAH) {
            problems.add(what + ": got result=" + got + " last=(" + g.getLastNotifiedRevision() + ","
                    + g.getLastNotifiedHash() + ") active=" + g.isActive() + " activeFields=("
                    + g.getActiveRevision() + "," + g.getActiveHash() + ")");
        }
    }

    private static void expectVecNear(List<String> problems, String label, double[] got, double[] exp) {
        if (!vecNear(got, exp, EPS)) {
            problems.add(label + " expected " + Arrays.toString(exp) + " got " + Arrays.toString(got));
        }
    }

    private static boolean vecNear(double[] a, double[] b, double eps) {
        if (a == null || b == null || a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (Math.abs(a[i] - b[i]) > eps) {
                return false;
            }
        }
        return true;
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double norm(double[] v) {
        return Math.sqrt(dot(v, v));
    }

    /**
     * INV-CLR-58: shipped socket fragments load cleanly with envelope/audit agreement; generator
     * realises turret/bank detail slot interfaces from fragments; missing or refused fragments cause
     * atomic FRAGMENT_UNAVAILABLE only for builds needing those roles.
     */
    @Test
    @Pins("INV-CLR-58")
    @RedWitness(member = "SocketFragmentLibrary#load", verdict = "V_FRAG_SHIPPED_LIBRARY_AND_AUDIT",
            note = "in SocketFragmentLibrary.load concatenated empty part lists into getParts instead of f.getParts()",
            fails = "V_FRAG_SHIPPED_LIBRARY_AND_AUDIT", on = "2026-12-26")
    @RedWitness(member = "VariableCompositionGenerator#detailForward", verdict = "V_FRAG_GENERATOR_SLOT_REALIZATION",
            note = "in detailForward restricted emitter branch to dx == 0 so off-axis emitters got radial forward",
            fails = "V_FRAG_GENERATOR_SLOT_REALIZATION", on = "2026-12-26")
    @RedWitness(member = "VariableCompositionGenerator#fragmentUnavailableFailure",
            verdict = "V_FRAG_MISSING_OR_REFUSED_FRAGMENT_FALLBACK",
            note = "in fragmentUnavailableFailure reported FRAGMENT_INVALID instead of FRAGMENT_UNAVAILABLE",
            fails = "V_FRAG_MISSING_OR_REFUSED_FRAGMENT_FALLBACK", on = "2026-12-26")
    public void fragmentSourcedSlotsAndMissingFragmentFallback() {
        List<String> failed = new ArrayList<String>();
        final VariableDetailCatalogue.AssetTextLookup lookup =
                new VariableDetailCatalogue.AssetTextLookup() {
                    @Override
                    public String readAsset(String assetPath) {
                        return readClasspathAsset(assetPath);
                    }
                };
        final List<String> ids = VisualSpecCodec.parseSocketFragmentIndex(
                readClasspathAsset(SocketFragmentLibrary.INDEX_ASSET));
        SocketFragmentLibrary lib = SocketFragmentLibrary.load(ids, lookup);

        boolean vShip = true;
        try {
            if (!lib.getRefusals().isEmpty() || ids.isEmpty()) {
                vShip = false;
            }
            int sumParts = 0;
            for (String fid : ids) {
                SocketFragment f = lib.getFragment(fid);
                if (f == null) {
                    vShip = false;
                    continue;
                }
                sumParts += f.getParts().size();
                if (!Arrays.equals(f.getSocket().getCell(), new int[]{0, 0, 0})) {
                    vShip = false;
                }
                double[] slotMin = f.getSocket().getEnvelopeMin();
                double[] slotMax = f.getSocket().getEnvelopeMax();
                double[] unionMin = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
                double[] unionMax = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
                for (PartDescriptor p : f.getParts()) {
                    if (p.getSizeClass() != f.getSocket().getSizeClass()
                            || !f.getSocket().getAcceptsVisualRoles().contains(p.getRole())
                            || p.getExpectedTriangles() <= 0
                            || p.getExpectedTriangles() > VariableBudget.FRAGMENT_CAP) {
                        vShip = false;
                    }
                    String objAsset = VariableDetailCatalogue.assetPathForModel(p.getModel());
                    String objText = readClasspathAsset(objAsset);
                    int fanTris = independentObjFanTriangles(objText);
                    if (fanTris != p.getExpectedTriangles()) {
                        vShip = false;
                    }
                    for (double[] v : independentObjVertices(objText)) {
                        for (int k = 0; k < 3; k++) {
                            if (v[k] < slotMin[k] - 1.0e-6D || v[k] > slotMax[k] + 1.0e-6D) {
                                vShip = false;
                            }
                            unionMin[k] = Math.min(unionMin[k], v[k]);
                            unionMax[k] = Math.max(unionMax[k], v[k]);
                        }
                    }
                }
                for (int k = 0; k < 3; k++) {
                    if (!(slotMin[k] < slotMax[k])
                            || Math.abs(slotMin[k] - unionMin[k]) > 1.0e-6D
                            || Math.abs(slotMax[k] - unionMax[k]) > 1.0e-6D) {
                        vShip = false;
                    }
                }
            }
            if (lib.getParts().isEmpty() || lib.getParts().size() != sumParts) {
                vShip = false;
            }
            VariableDetailCatalogue cat = new VariableDetailCatalogue(lib.getParts());
            VariableDetailCatalogue.Audit audit = cat.auditAll(lookup);
            if (!audit.isOk() || !"OK".equals(audit.getReasonCode())
                    || audit.getAuditedModels() != lib.getParts().size()) {
                vShip = false;
            }
            for (PartDescriptor d : lib.getParts()) {
                Integer measured = audit.getMeasuredTrianglesByModel().get(d.getModel());
                if (measured == null || measured.intValue() != d.getExpectedTriangles()) {
                    vShip = false;
                }
            }
        } catch (RuntimeException e) {
            vShip = false;
        }
        if (!vShip) {
            failed.add("V_FRAG_SHIPPED_LIBRARY_AND_AUDIT");
        }

        boolean vGen = true;
        try {
            VariableCompositionGenerator gen = new VariableCompositionGenerator(
                    new VariableDetailCatalogue(lib.getParts()), lib);
            List<CompositionMemberCell> turretCells = Arrays.asList(
                    cell(1, 0, 0, "stellurgy:gunbarrel"),
                    cell(1, 0, 1, "stellurgy:gunbarrel"),
                    cell(0, 0, 0, "stellurgy:gunammofeed"),
                    cell(3, 0, 0, "stellurgy:guncooling"),
                    cell(2, 1, 0, "stellurgy:gunbeamemitter"));
            List<CompositionMemberCell> coilCells = Arrays.asList(
                    cell(0, 0, 0, "stellurgy:hyperdrivecoil"),
                    cell(1, 0, 0, "stellurgy:hyperdrivecoil"));
            List<CompositionMemberCell> capCells = Arrays.asList(
                    cell(0, 0, 0, "stellurgy:jumpcapacitorcell"),
                    cell(0, 1, 0, "stellurgy:jumpheatsink"),
                    cell(2, 0, 0, "stellurgy:jumpcapacitorcell"));
            if (!fragmentSlotsMatchLibrary(gen, lib, VariableFamily.TURRET, turretCells)
                    || !fragmentSlotsMatchLibrary(gen, lib, VariableFamily.HYPERDRIVE, coilCells)
                    || !fragmentSlotsMatchLibrary(gen, lib, VariableFamily.JUMP_CAPACITOR, capCells)) {
                vGen = false;
            }
        } catch (RuntimeException e) {
            vGen = false;
        }
        if (!vGen) {
            failed.add("V_FRAG_GENERATOR_SLOT_REALIZATION");
        }

        boolean vMissing = true;
        try {
            final String coolJsonPath =
                    SocketFragmentLibrary.FRAGMENT_ASSET_DIR + "turret_cooling.json";
            SocketFragmentLibrary libMissCool = SocketFragmentLibrary.load(ids,
                    new VariableDetailCatalogue.AssetTextLookup() {
                        @Override
                        public String readAsset(String assetPath) {
                            return coolJsonPath.equals(assetPath) ? null : readClasspathAsset(assetPath);
                        }
                    });
            String coolRefusalCode = refusalCodeOf(libMissCool, "turret_cooling");
            if (libMissCool.getFragment("turret_cooling") != null
                    || libMissCool.getFragment("turret_feed") == null
                    || !"FRAGMENT_MISSING".equals(coolRefusalCode)) {
                vMissing = false;
            }
            VariableCompositionGenerator genMissCool = new VariableCompositionGenerator(
                    new VariableDetailCatalogue(libMissCool.getParts()), libMissCool);
            GeneratedCompositionResult withoutCooling = genMissCool.generate(VariableFamily.TURRET, 11L,
                    Arrays.asList(cell(1, 0, 0, "stellurgy:gunbarrel"),
                            cell(1, 0, 1, "stellurgy:gunbarrel"),
                            cell(0, 0, 0, "stellurgy:gunammofeed")), 0);
            if (!withoutCooling.isOk() || withoutCooling.getComposition() == null) {
                vMissing = false;
            }
            GeneratedCompositionResult withCooling = genMissCool.generate(VariableFamily.TURRET, 12L,
                    Arrays.asList(cell(1, 0, 0, "stellurgy:gunbarrel"),
                            cell(1, 0, 1, "stellurgy:gunbarrel"),
                            cell(0, 0, 0, "stellurgy:gunammofeed"),
                            cell(3, 0, 0, "stellurgy:guncooling")), 0);
            if (withCooling.isOk() || withCooling.getComposition() != null
                    || !"FRAGMENT_UNAVAILABLE".equals(withCooling.getReasonCode())
                    || withCooling.getSummary() == null
                    || !withCooling.getSummary().contains("cooling")
                    || !withCooling.getSummary().contains("FRAGMENT_MISSING")) {
                vMissing = false;
            }

            final String coilJsonPath =
                    SocketFragmentLibrary.FRAGMENT_ASSET_DIR + "hyperdrive_coil.json";
            SocketFragmentLibrary libBadCoil = SocketFragmentLibrary.load(ids,
                    new VariableDetailCatalogue.AssetTextLookup() {
                        @Override
                        public String readAsset(String assetPath) {
                            return coilJsonPath.equals(assetPath) ? "not valid json {" : readClasspathAsset(assetPath);
                        }
                    });
            if (libBadCoil.getFragment("hyperdrive_coil") != null
                    || !"FRAGMENT_SCHEMA_INVALID".equals(refusalCodeOf(libBadCoil, "hyperdrive_coil"))) {
                vMissing = false;
            }
            VariableCompositionGenerator genBadCoil = new VariableCompositionGenerator(
                    new VariableDetailCatalogue(libBadCoil.getParts()), libBadCoil);
            GeneratedCompositionResult coilOut = genBadCoil.generate(VariableFamily.HYPERDRIVE, 13L,
                    Collections.singletonList(cell(0, 0, 0, "stellurgy:hyperdrivecoil")), 0);
            if (coilOut.isOk() || coilOut.getComposition() != null
                    || !"FRAGMENT_UNAVAILABLE".equals(coilOut.getReasonCode())
                    || coilOut.getSummary() == null || !coilOut.getSummary().contains("coil")
                    || !coilOut.getSummary().contains("FRAGMENT_SCHEMA_INVALID")) {
                vMissing = false;
            }
        } catch (RuntimeException e) {
            vMissing = false;
        }
        if (!vMissing) {
            failed.add("V_FRAG_MISSING_OR_REFUSED_FRAGMENT_FALLBACK");
        }
        assertTrue("INV-CLR-58 fragment generator laws failed: " + SocketLawFixtures.distinct(failed),
                failed.isEmpty());
    }

    private static String refusalCodeOf(SocketFragmentLibrary lib, String fid) {
        String code = null;
        for (SocketFragmentLibrary.Refusal r : lib.getRefusals()) {
            if (code == null && fid.equals(r.getFragmentId())) {
                code = r.getReasonCode();
            }
        }
        return code == null ? "<none>" : code;
    }

    private static boolean fragmentSlotsMatchLibrary(VariableCompositionGenerator gen,
                                                     SocketFragmentLibrary lib, VariableFamily family,
                                                     List<CompositionMemberCell> members) {
        GeneratedCompositionResult r = gen.generate(family, 5L, members, 0);
        if (!r.isOk() || r.getComposition() == null) {
            return false;
        }
        boolean anyDetail = false;
        for (GeneratedSocket gs : r.getComposition().getSockets()) {
            if (gs.isRun()) {
                continue;
            }
            anyDetail = true;
            if (gs.getSourceCells() == null || gs.getSourceCells().size() != 1
                    || gs.getOutcome() == null) {
                return false;
            }
            CompositionMemberCell c = gs.getSourceCells().get(0);
            int dx = c.getDx(), dy = c.getDy(), dz = c.getDz();
            SocketFragment sf = lib.fragmentForRoles(Collections.singletonList(gs.getRole()));
            if (sf == null) {
                return false;
            }
            SocketSpec fs = sf.getSocket();
            SocketSpec sp = gs.getSocket();
            double[] t = fs.getTranslation();
            double[] centreExpect = {dx + t[0], dy + t[1], dz + t[2]};
            double[] fwdExpect;
            if ("emitter".equals(gs.getRole())) {
                fwdExpect = fs.getForward();
            } else {
                double rad = Math.hypot(dx, dz);
                fwdExpect = rad > 1.0e-9D
                        ? new double[]{dx / rad, 0.0D, dz / rad} : fs.getForward();
            }
            PartDescriptor desc = null;
            for (PartDescriptor d : sf.getParts()) {
                if (desc == null && d.getId().equals(c.getRegistryId())
                        && d.getVariants().contains(c.getVariant())) {
                    desc = d;
                }
            }
            if (desc == null
                    || sp.getSizeClass() != fs.getSizeClass()
                    || sp.getFrame() != fs.getFrame()
                    || !vecNear(sp.getUp(), fs.getUp(), 0.0D)
                    || !vecNear(sp.getEnvelopeMin(), fs.getEnvelopeMin(), 0.0D)
                    || !vecNear(sp.getEnvelopeMax(), fs.getEnvelopeMax(), 0.0D)
                    || !vecNear(sp.mapLocal(0.5D, 0.5D, 0.5D), centreExpect, 1.0e-9D)
                    || !vecNear(sp.getForward(), fwdExpect, 1.0e-9D)
                    || !desc.getModel().equals(gs.getOutcome().getModel())
                    || gs.getOutcome().getExpectedTriangles() != desc.getExpectedTriangles()
                    || gs.getOutcome().getBand() != desc.getBand()) {
                return false;
            }
        }
        return anyDetail;
    }

    private static List<double[]> independentObjVertices(String objText) {
        List<double[]> verts = new ArrayList<double[]>();
        for (String raw : objText.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.startsWith("v ") || s.startsWith("v\t")) {
                String[] toks = s.substring(1).trim().split("\\s+");
                verts.add(new double[]{Double.parseDouble(toks[0]),
                        Double.parseDouble(toks[1]), Double.parseDouble(toks[2])});
            }
        }
        return verts;
    }

    private static int independentObjFanTriangles(String objText) {
        int tris = 0;
        for (String raw : objText.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.startsWith("f ") || s.startsWith("f\t")) {
                String[] toks = s.substring(1).trim().split("\\s+");
                if (toks.length >= 3) {
                    tris += toks.length - 2;
                }
            }
        }
        return tris;
    }

    private static double[] normalize(double[] v) {
        double n = norm(v);
        return new double[]{v[0] / n, v[1] / n, v[2] / n};
    }

    /** Independent Rodrigues rotation of v about unit axis by angleDeg (right-hand rule). */
    private static double[] axisAngle(double[] v, double[] unitAxis, double angleDeg) {
        double k = Math.toRadians(angleDeg);
        double c = Math.cos(k);
        double s = Math.sin(k);
        double[] kxv = cross(unitAxis, v);
        double kv = dot(unitAxis, v) * (1.0D - c);
        return new double[]{
                v[0] * c + kxv[0] * s + unitAxis[0] * kv,
                v[1] * c + kxv[1] * s + unitAxis[1] * kv,
                v[2] * c + kxv[2] * s + unitAxis[2] * kv};
    }
}
