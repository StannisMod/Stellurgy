package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.render.socket.SocketRenderCacheCoordinator;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static dev.stannismod.stellurgy.test.unit.SocketLawFixtures.distinct;
import static org.junit.Assert.assertTrue;

/**
 * Pure [SYS] law INV-CLR-52 (socket render cache lifecycle and GPU handle disposal) via injected handle
 * port. What this class cannot see: real OpenGL glGenLists/glDeleteLists execution on the client GL
 * thread (context shell is exercised in the mechanic-scoped client gate and INV-CLR-55).
 */
public class SocketRenderCacheCoordinatorLawsTest {

    @Before
    public void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    private final class FakeHandlePort implements SocketRenderCacheCoordinator.HandlePort<Integer> {
        int nextId = 1000;
        final List<Integer> chassisCreated = new ArrayList<Integer>();
        final List<String> detailPathsCreated = new ArrayList<String>();
        final List<Integer> detailHandlesCreated = new ArrayList<Integer>();
        final List<Integer> deleted = new ArrayList<Integer>();
        final Set<Integer> live = new HashSet<Integer>();
        final List<String> portViolations = new ArrayList<String>();

        @Override
        public Integer createChassis() {
            int id = nextId++;
            chassisCreated.add(id);
            live.add(id);
            return id;
        }

        @Override
        public Integer createDetail(String modelPath) {
            int id = nextId++;
            detailPathsCreated.add(modelPath);
            detailHandlesCreated.add(id);
            live.add(id);
            return id;
        }

        @Override
        public void delete(Integer handle) {
            if (handle == null) {
                portViolations.add("delete(null)");
                return;
            }
            if (!live.remove(handle)) {
                portViolations.add("delete of non-live handle " + handle);
            }
            deleted.add(handle);
        }

        int detailCreatesFor(String path) {
            int c = 0;
            for (String p : detailPathsCreated) {
                if (path.equals(p)) {
                    c++;
                }
            }
            return c;
        }

        int deletesOf(Integer handle) {
            int c = 0;
            for (Integer h : deleted) {
                if (handle != null && handle.equals(h)) {
                    c++;
                }
            }
            return c;
        }

        int totalCreates() {
            return chassisCreated.size() + detailHandlesCreated.size();
        }
    }

    @Test
    @Pins("INV-CLR-52")
    @RedWitness(member = "SocketRenderCacheCoordinator#renderPass", verdict = "V_POSITIVE_CACHE_ORACLE",
            note = "inverted lazy chassis creation guard in renderPass from chassisHandle == null to chassisHandle != null", fails = "V_POSITIVE_CACHE_ORACLE", on = "2026-12-25")
    public void cacheCoordinatorPositiveBuildsAndFreshWorld() {
        List<String> failed = new ArrayList<String>();
        boolean ok = true;
        try {
            FakeHandlePort port = new FakeHandlePort();
            SocketRenderCacheCoordinator<Integer> coord = new SocketRenderCacheCoordinator<Integer>(port);

            Object w1 = new Object();
            coord.renderPass(w1, 1L, Arrays.asList("mA", "mB"));

            Integer ch1 = coord.getChassisHandle();
            Integer hA1 = coord.getDetailHandle("mA");
            Integer hB1 = coord.getDetailHandle("mB");
            if (ch1 == null || hA1 == null || hB1 == null || hA1.equals(hB1) || ch1.equals(hA1)
                    || port.chassisCreated.size() != 1 || !port.chassisCreated.get(0).equals(ch1)
                    || port.detailCreatesFor("mA") != 1 || port.detailCreatesFor("mB") != 1
                    || port.live.size() != 3 || !port.live.contains(ch1) || !port.live.contains(hA1)
                    || !port.live.contains(hB1) || coord.isClosed()) {
                ok = false;
            }

            // Revision change adding a new path builds and exposes its handle while keeping existing ones.
            coord.renderPass(w1, 2L, Arrays.asList("mA", "mB", "mC"));
            Integer hC2 = coord.getDetailHandle("mC");
            if (hC2 == null || !port.live.contains(hC2) || port.detailCreatesFor("mC") != 1
                    || coord.getDetailHandle("mA") != hA1 || coord.getChassisHandle() != ch1) {
                ok = false;
            }

            // New world builds fresh handles exposed by getters.
            Object w2 = new Object();
            coord.renderPass(w2, 2L, Arrays.asList("mA", "mB", "mC"));
            Integer ch2 = coord.getChassisHandle();
            Integer hA2 = coord.getDetailHandle("mA");
            Integer hC2After = coord.getDetailHandle("mC");
            if (ch2 == null || hA2 == null || hC2After == null || ch2.equals(ch1) || hA2.equals(hA1)
                    || hC2After.equals(hC2)
                    || !port.live.contains(ch2) || !port.live.contains(hA2) || !port.live.contains(hC2After)
                    || port.chassisCreated.size() != 2) {
                ok = false;
            }
            Set<Integer> expectedLiveW2 = new HashSet<Integer>();
            for (Integer h : Arrays.asList(coord.getChassisHandle(), coord.getDetailHandle("mA"),
                    coord.getDetailHandle("mB"), coord.getDetailHandle("mC"))) {
                if (h != null) {
                    expectedLiveW2.add(h);
                }
            }
            if (!expectedLiveW2.equals(port.live) || !port.portViolations.isEmpty()) {
                ok = false;
            }
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) {
            failed.add("V_POSITIVE_CACHE_ORACLE");
        }
        assertTrue("INV-CLR-52 positive cache failures: " + distinct(failed), failed.isEmpty());
    }

    @Test
    @Pins("INV-CLR-52")
    @RedWitness(member = "SocketRenderCacheCoordinator#close", verdict = "V_LIFECYCLE_ORACLE",
            note = "set closed = false instead of true at the end of close so close is not terminal", fails = "V_LIFECYCLE_ORACLE", on = "2026-12-25")
    public void cacheCoordinatorLifecycleSafetyMatchesContract() {
        List<String> failed = new ArrayList<String>();
        boolean ok = true;
        try {
            FakeHandlePort port = new FakeHandlePort();
            SocketRenderCacheCoordinator<Integer> coord = new SocketRenderCacheCoordinator<Integer>(port);
            Object w1 = new Object();

            coord.renderPass(w1, 1L, Arrays.asList("mA", "mB"));
            Integer ch0 = coord.getChassisHandle();
            Integer hA0 = coord.getDetailHandle("mA");
            Integer hB0 = coord.getDetailHandle("mB");
            if (ch0 == null || hA0 == null || hB0 == null || port.deleted.size() != 0) {
                ok = false;
            }

            // >= 5 repeated passes with unchanged revision and world: 0 detail create, 0 chassis build, 0 delete.
            int baseDetailCreates = port.detailHandlesCreated.size();
            int baseChassisCreates = port.chassisCreated.size();
            int baseDeletes = port.deleted.size();
            for (int i = 0; i < 6; i++) {
                List<String> paths = i % 2 == 0 ? Arrays.asList("mA", "mB") : Arrays.asList("mB", "mA", "mB");
                coord.renderPass(w1, 1L, paths);
                if (port.detailHandlesCreated.size() != baseDetailCreates
                        || port.chassisCreated.size() != baseChassisCreates
                        || port.deleted.size() != baseDeletes
                        || coord.getChassisHandle() != ch0 || coord.getDetailHandle("mA") != hA0
                        || coord.getDetailHandle("mB") != hB0) {
                    ok = false;
                }
            }

            // New revision with still-referenced model paths: 0 create, 0 delete, handles kept.
            coord.renderPass(w1, 2L, Arrays.asList("mA", "mB"));
            if (port.detailHandlesCreated.size() != baseDetailCreates || port.deleted.size() != baseDeletes
                    || port.chassisCreated.size() != baseChassisCreates
                    || coord.getDetailHandle("mA") != hA0 || coord.getDetailHandle("mB") != hB0
                    || coord.getChassisHandle() != ch0) {
                ok = false;
            }

            // New revision dropping mB and adding mC shared by several socket entries (duplicate path strings):
            // mA kept (0 create/0 delete), mB deleted once & dropped, mC created at most once, chassis 0 new builds.
            coord.renderPass(w1, 3L, Arrays.asList("mA", "mC", "mC"));
            Integer hC3 = coord.getDetailHandle("mC");
            if (coord.getDetailHandle("mA") != hA0 || port.detailCreatesFor("mA") != 1
                    || port.deletesOf(hB0) != 1 || coord.getDetailHandle("mB") != null
                    || hC3 == null || port.detailCreatesFor("mC") != 1 || port.chassisCreated.size() != baseChassisCreates
                    || !port.live.contains(hA0) || !port.live.contains(hC3) || port.live.contains(hB0)) {
                ok = false;
            }

            // World change disposes every live handle exactly once, clears tables and builds fresh handles.
            Set<Integer> liveBeforeSwitch = new HashSet<Integer>(port.live);
            Object w2 = new Object();
            coord.renderPass(w2, 4L, Arrays.asList("mA", "mC"));
            Integer chAfterW = coord.getChassisHandle();
            Integer hAAfterW = coord.getDetailHandle("mA");
            Integer hCAfterW = coord.getDetailHandle("mC");
            Set<Integer> heldAfterSwitch = new HashSet<Integer>();
            if (chAfterW != null) {
                heldAfterSwitch.add(chAfterW);
            }
            if (hAAfterW != null) {
                heldAfterSwitch.add(hAAfterW);
            }
            if (hCAfterW != null) {
                heldAfterSwitch.add(hCAfterW);
            }
            if (heldAfterSwitch.size() != 3 || !heldAfterSwitch.equals(port.live)) {
                ok = false;
            }
            for (Integer oldHandle : liveBeforeSwitch) {
                if (port.deletesOf(oldHandle) != 1 || port.live.contains(oldHandle)) {
                    ok = false;
                }
            }
            for (Integer newHandle : heldAfterSwitch) {
                if (liveBeforeSwitch.contains(newHandle)) {
                    ok = false;
                }
            }

            // Return to earlier world token w1: w2 handles disposed once, fresh handles again, dropped mC absent.
            Set<Integer> liveBeforeSecondSwitch = new HashSet<Integer>(port.live);
            coord.renderPass(w1, 5L, Arrays.asList("mA"));
            Integer hA1Again = coord.getDetailHandle("mA");
            if (coord.getDetailHandle("mC") != null || hA1Again == null || coord.getChassisHandle() == null) {
                ok = false;
            }
            for (Integer oldHandle : liveBeforeSecondSwitch) {
                if (port.deletesOf(oldHandle) != 1) {
                    ok = false;
                }
            }

            // close(): disposes every live handle exactly once, clears tables, terminal and idempotent.
            Set<Integer> liveBeforeClose = new HashSet<Integer>(port.live);
            int totalCreatedBeforeClose = port.totalCreates();
            coord.close();
            if (!coord.isClosed() || coord.getChassisHandle() != null
                    || coord.getDetailHandle("mA") != null || coord.getDetailHandle("mC") != null) {
                ok = false;
            }
            for (Integer oldHandle : liveBeforeClose) {
                if (port.deletesOf(oldHandle) != 1) {
                    ok = false;
                }
            }
            if (port.deleted.size() != totalCreatedBeforeClose || !port.live.isEmpty()) {
                ok = false;
            }

            int createsAfterClose = port.totalCreates();
            int deletesAfterClose = port.deleted.size();
            for (int i = 0; i < 4; i++) {
                coord.close();
                coord.renderPass(w1, 100L + i, Arrays.asList("mA", "mB", "mZ"));
                coord.renderPass(new Object(), 200L + i, Arrays.asList("mA"));
            }
            if (port.totalCreates() != createsAfterClose
                    || port.deleted.size() != deletesAfterClose || !coord.isClosed()
                    || coord.getChassisHandle() != null || coord.getDetailHandle("mA") != null) {
                ok = false;
            }
            if (!port.portViolations.isEmpty()) {
                ok = false;
            }
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) {
            failed.add("V_LIFECYCLE_ORACLE");
        }
        assertTrue("INV-CLR-52 lifecycle failures: " + distinct(failed), failed.isEmpty());
    }
}
