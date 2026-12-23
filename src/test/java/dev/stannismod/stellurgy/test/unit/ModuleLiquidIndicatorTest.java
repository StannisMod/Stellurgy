package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleLiquidIndicator;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IContainerListener;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.NonNullList;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTank;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The liquid indicator's three window-property lanes and the client mirror reconciliation:
 * lanes 0 and 1 carry the low and high 16 bits of the amount, lane 2 carries the registry fluid id
 * (-1 for none), each lane's dirtiness is its own and clears on sendChanges without a tick wait, and
 * any lane delivery reconciles the mirror tank to one whole (fluid, amount) state — never a 1 mB
 * floor on drain, never refilling the old fluid on a switch, never substituting water for an
 * unknown id, and never warning more than once per module instance.
 *
 * <p>Runs in the unit tier because the module's lanes and mirror logic read only the IFluidHandler
 * handed to its constructor and the Forge fluid registry's static water/lava entries; no mod proxy,
 * world or container tick is touched.</p>
 */
public class ModuleLiquidIndicatorTest {

    @BeforeClass
    public static void bootstrap() {
        MinecraftBootstrap.ensure();
    }

    /** A tank that performs real Forge tank fill/drain and also counts its post-arrangement calls. */
    private static final class CountingTank extends FluidTank {
        final List<String> filledFluids = new ArrayList<>();
        int fillCalls;
        int drainCalls;

        CountingTank(int capacity) {
            super(capacity);
        }

        @Override
        public int fill(FluidStack resource, boolean doFill) {
            if (doFill && resource != null && resource.getFluid() != null) {
                fillCalls++;
                filledFluids.add(resource.getFluid().getName());
            }
            return super.fill(resource, doFill);
        }

        @Override
        public FluidStack drain(int maxDrain, boolean doDrain) {
            if (doDrain) {
                drainCalls++;
            }
            return super.drain(maxDrain, doDrain);
        }

        void resetCallCounts() {
            fillCalls = 0;
            drainCalls = 0;
            filledFluids.clear();
        }
    }

    /** Records window properties by variableId and the order ids were sent in. */
    private static final class RecordingListener implements IContainerListener {
        final Map<Integer, Integer> values = new LinkedHashMap<>();
        final List<Integer> order = new ArrayList<>();

        @Override
        public void sendWindowProperty(Container container, int id, int value) {
            values.put(id, value);
            order.add(id);
        }

        @Override
        public void sendSlotContents(Container container, int slotInd, ItemStack stack) {
        }

        @Override
        public void sendAllContents(Container container, NonNullList<ItemStack> itemsList) {
        }

        @Override
        public void sendAllWindowProperties(Container container, IInventory inventory) {
        }
    }

    private static int[] encodeThreeLanes(ModuleLiquidIndicator module, RecordingListener sink, int base) {
        module.sendInitialChanges(null, sink, base);
        int[] lanes = new int[3];
        for (int lane = 0; lane < 3; lane++) {
            Integer value = sink.values.get(base + lane);
            if (value == null) {
                throw new AssertionError("initial sendChanges must write every lane " + lane
                        + " at variableId " + (base + lane) + "; got " + sink.values.keySet());
            }
            lanes[lane] = value;
        }
        return lanes;
    }

    @Pins("INV-LVP-40")
    @Regions(of = "INV-LVP-40", value = {"empty-initial-sync", "high-word"})
    @RedWitness(verdict = "high word lane independent", member = "ModuleLiquidIndicator#needsUpdate",
            at = "return ((amount >>> 16) & 0xFFFF) != ((prevAmount >>> 16) & 0xFFFF);",
            replacedBy = "return Boolean.FALSE;",
            fails = "HI-WORD lane 1 dirty after crossing 65536", on = "2026-12-23")
    @RedWitness(verdict = "fluid id lane independent", member = "ModuleLiquidIndicator#needsUpdate",
            at = "return currentFluidId() != prevFluidId;",
            replacedBy = "return Boolean.FALSE;",
            fails = "FLUID-ID lane 2 dirty on water to lava", on = "2026-12-23")
    @Test
    public void laneWordsReportEachHalfIndependentlyWithoutTickWait() {
        CountingTank source = new CountingTank(200000);
        ModuleLiquidIndicator module = new ModuleLiquidIndicator(0, 0, source);
        RecordingListener listener = new RecordingListener();

        assertEquals("LANES module exposes exactly three window properties", 3, module.numberOfChangesToSend());
        module.sendInitialChanges(null, listener, 100);
        assertEquals("EMPTY-SYNC empty initial low lane sends 0", 0, listener.values.get(100).intValue());
        assertEquals("EMPTY-SYNC empty initial high lane sends 0", 0, listener.values.get(101).intValue());
        assertEquals("EMPTY-SYNC empty initial fluid lane sends -1", -1, listener.values.get(102).intValue());
        for (int pass = 0; pass < 2; pass++) {
            for (int lane = 0; lane < 3; lane++) {
                assertFalse("EMPTY-SYNC all lanes clean right after initial sendChanges without ticks (pass "
                        + pass + ", lane " + lane + ")", module.isUpdateRequired(lane));
            }
        }

        source.fill(new FluidStack(FluidRegistry.WATER, 65535), true);
        assertTrue("LOW-WORD lane 0 dirty after filling 65535 mB water", module.isUpdateRequired(0));
        assertFalse("LOW-WORD lane 1 clean while high word still 0 at 65535", module.isUpdateRequired(1));
        module.sendChanges(null, listener, 102, 2);
        assertFalse("FLUID-ID lane 2 clean right after its own sendChanges", module.isUpdateRequired(2));
        module.sendChanges(null, listener, 100, 0);
        assertEquals("LOW-WORD low lane carries low 16 bits 0xFFFF", 0xFFFF, listener.values.get(100).intValue());
        assertFalse("LOW-WORD lane 0 clean right after its sendChanges", module.isUpdateRequired(0));

        source.drain(1, true);
        assertEquals("premise amount now 65534", 65534, source.getFluidAmount());
        assertTrue("LOW-WORD lane 0 dirty on 65535 to 65534", module.isUpdateRequired(0));
        assertFalse("LOW-WORD lane 1 clean on low-word-only change", module.isUpdateRequired(1));
        assertFalse("LOW-WORD lane 2 clean on amount-only change", module.isUpdateRequired(2));
        module.sendChanges(null, listener, 100, 0);

        source.fill(new FluidStack(FluidRegistry.WATER, 2), true);
        assertEquals("premise amount now 65536 after refill", 65536, source.getFluidAmount());
        assertTrue("HI-WORD lane 1 dirty after crossing 65536", module.isUpdateRequired(1));
        module.sendChanges(null, listener, 101, 1);
        assertEquals("HI-WORD lane 1 sends high half 1 at 65536", 1, listener.values.get(101).intValue());
        module.sendChanges(null, listener, 100, 0);
        assertFalse("HI-WORD lane 0 clean after sync at 65536", module.isUpdateRequired(0));
        assertFalse("HI-WORD lane 1 clean after its sendChanges at 65536", module.isUpdateRequired(1));

        source.drain(source.getFluidAmount(), true);
        source.fill(new FluidStack(FluidRegistry.WATER, 131072), true);
        assertFalse("HI-WORD lane 0 clean when low word unchanged between 65536 and 131072",
                module.isUpdateRequired(0));
        assertTrue("HI-WORD lane 1 dirty between 65536 and 131072", module.isUpdateRequired(1));
        module.sendChanges(null, listener, 101, 1);
        assertEquals("HI-WORD lane 1 sends high half 2 at 131072", 2, listener.values.get(101).intValue());

        source.drain(source.getFluidAmount(), true);
        source.fill(new FluidStack(FluidRegistry.LAVA, 131072), true);
        assertFalse("FLUID-ID lane 0 clean when only fluid changes at same amount", module.isUpdateRequired(0));
        assertFalse("FLUID-ID lane 1 clean when only fluid changes at same amount", module.isUpdateRequired(1));
        assertTrue("FLUID-ID lane 2 dirty on water to lava", module.isUpdateRequired(2));
        Integer lavaId = FluidRegistry.getRegisteredFluidIDs().get(FluidRegistry.LAVA);
        assertTrue("premise lava has a registry id", lavaId != null);
        module.sendChanges(null, listener, 102, 2);
        assertEquals("FLUID-ID lane 2 sends lava registry id", lavaId.intValue(),
                listener.values.get(102).intValue());
        assertFalse("FLUID-ID lane 2 clean right after sending lava id", module.isUpdateRequired(2));
    }

    @Pins("INV-LVP-40")
    @Regions(of = "INV-LVP-40", value = {"lane-permutation", "drain-to-zero", "high-word", "empty-initial-sync"})
    @RedWitness(verdict = "drain to zero leaves no floor", member = "ModuleLiquidIndicator#reconcileTank",
            at = "int targetAmount = targetFluid == null || requestedAmount <= 0 ? 0 : Math.min(requestedAmount, info.getCapacity());",
            replacedBy = "int targetAmount = targetFluid == null ? 0 : Math.min(Math.max(requestedAmount, 1), info.getCapacity());",
            fails = "ZERO-DRAIN mirror drains to 0 mB", on = "2026-12-23")
    @RedWitness(verdict = "low lane applied", member = "ModuleLiquidIndicator#onChangeRecieved",
            at = "receivedLow = value & 0xFFFF;",
            replacedBy = "receivedLow = 0;",
            fails = "PERM mirror converges to declared water amount", on = "2026-12-23")
    @Test
    public void mirrorConvergesToExactStateAcrossLaneOrdersAndDrainsToZero() {
        int declaredWaterMb = 70000;
        CountingTank source = new CountingTank(200000);
        source.fill(new FluidStack(FluidRegistry.WATER, declaredWaterMb), true);
        int[] lanes = encodeThreeLanes(new ModuleLiquidIndicator(0, 0, source), new RecordingListener(), 300);

        int[][] orders = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};
        int permutationsVisited = 0;
        CountingTank lastMirror = null;
        for (int p = 0; p < orders.length; p++) {
            CountingTank mirror = new CountingTank(200000);
            mirror.fill(new FluidStack(FluidRegistry.LAVA, 4321), true);
            ModuleLiquidIndicator receiver = new ModuleLiquidIndicator(0, 0, mirror);
            boolean fluidLaneSeen = false;
            for (int k = 0; k < orders[p].length; k++) {
                int lane = orders[p][k];
                int fillsBeforeLane = mirror.filledFluids.size();
                receiver.onChangeRecieved(lane, lanes[lane]);
                if (fluidLaneSeen || lane == 2) {
                    for (int f = fillsBeforeLane; f < mirror.filledFluids.size(); f++) {
                        assertEquals("PERM no old lava refilled during or after the fluid-id lane arrives (permutation "
                                + p + ")", "water", mirror.filledFluids.get(f));
                    }
                }
                if (lane == 2) {
                    fluidLaneSeen = true;
                }
            }
            assertTrue("PERM mirror fluid becomes water in permutation " + p,
                    mirror.getFluid() != null && mirror.getFluid().getFluid() == FluidRegistry.WATER);
            assertEquals("PERM mirror converges to declared water amount", declaredWaterMb, mirror.getFluidAmount());
            permutationsVisited++;
            lastMirror = mirror;
        }
        assertEquals("PERM arrival count: all six permutations visited", 6, permutationsVisited);

        // Source drains to zero; the receiver still holds water's fluid id from construction while the
        // zero low and high words arrive, so targetFluid stays water and targetAmount alone decides 0 vs a 1 mB floor.
        source.drain(source.getFluidAmount(), true);
        int[] drainedLanes = encodeThreeLanes(new ModuleLiquidIndicator(0, 0, source), new RecordingListener(), 310);
        ModuleLiquidIndicator zeroReceiver = new ModuleLiquidIndicator(0, 0, lastMirror);
        int[] amountWordsOnly = {0, 1};
        for (int k = 0; k < amountWordsOnly.length; k++) {
            int lane = amountWordsOnly[k];
            zeroReceiver.onChangeRecieved(lane, drainedLanes[lane]);
        }
        assertEquals("ZERO-DRAIN mirror drains to 0 mB", 0, lastMirror.getFluidAmount());
        assertTrue("ZERO-DRAIN mirror fluid empty at 0 mB",
                lastMirror.getFluid() == null || lastMirror.getFluid().amount == 0);

        // Refill an empty mirror from empty state in high -> low -> fluid order.
        int declaredRefillMb = 12345;
        source.fill(new FluidStack(FluidRegistry.WATER, declaredRefillMb), true);
        int[] refillLanes = encodeThreeLanes(new ModuleLiquidIndicator(0, 0, source), new RecordingListener(), 320);
        CountingTank emptyMirror = new CountingTank(200000);
        ModuleLiquidIndicator refillReceiver = new ModuleLiquidIndicator(0, 0, emptyMirror);
        int[] highFirst = {1, 0, 2};
        for (int k = 0; k < highFirst.length; k++) {
            int lane = highFirst[k];
            refillReceiver.onChangeRecieved(lane, refillLanes[lane]);
        }
        assertEquals("EMPTY-FILL empty mirror fills to declared refill amount", declaredRefillMb,
                emptyMirror.getFluidAmount());
        assertTrue("EMPTY-FILL refilled mirror holds water",
                emptyMirror.getFluid() != null && emptyMirror.getFluid().getFluid() == FluidRegistry.WATER);
    }

    @Pins("INV-LVP-40")
    @Regions(of = "INV-LVP-40", value = {"fluid-switch", "unknown-fluid-id", "repeat-application"})
    @RedWitness(verdict = "fluid switch never keeps old fluid", member = "ModuleLiquidIndicator#reconcileTank",
            at = "boolean sameFluid = currentStack != null && currentStack.getFluid() == targetFluid;",
            replacedBy = "boolean sameFluid = currentStack != null;",
            fails = "SWITCH mirror holds water only after lava switch", on = "2026-12-23")
    @RedWitness(verdict = "unknown fluid id never substitutes water", member = "ModuleLiquidIndicator#reconcileTank",
            at = "Fluid targetFluid = findFluid(receivedFluid);",
            replacedBy = "Fluid targetFluid = findFluid(receivedFluid) != null ? findFluid(receivedFluid) : (receivedFluid == -1 ? null : FluidRegistry.WATER);",
            fails = "UNKNOWN-ID mirror left empty for unregistered id", on = "2026-12-23")
    @Test
    public void switchingFluidAndUnknownIdsNeverLeaveOrInventWrongFluid() {
        final int unknownIdA = 99999;
        final int unknownIdB = 88888;
        assertFalse("premise id 99999 is not a registered fluid id",
                FluidRegistry.getRegisteredFluidIDs().containsValue(unknownIdA));
        assertFalse("premise id 88888 is not a registered fluid id",
                FluidRegistry.getRegisteredFluidIDs().containsValue(unknownIdB));

        CountingTank source = new CountingTank(200000);
        source.fill(new FluidStack(FluidRegistry.WATER, 1000), true);
        int[] waterLanes = encodeThreeLanes(new ModuleLiquidIndicator(0, 0, source), new RecordingListener(), 400);

        CountingTank mirror = new CountingTank(200000);
        mirror.fill(new FluidStack(FluidRegistry.LAVA, 5000), true);
        ModuleLiquidIndicator receiver = new ModuleLiquidIndicator(0, 0, mirror);
        mirror.resetCallCounts();

        int[] order210 = {2, 1, 0};
        // Deliver fluid id (2), high (1), low (0): amount words land after fluid id.
        for (int k = 0; k < order210.length; k++) {
            int lane = order210[k];
            receiver.onChangeRecieved(lane, waterLanes[lane]);
        }
        assertTrue("SWITCH mirror holds water only after lava switch",
                mirror.getFluid() != null && mirror.getFluid().getFluid() == FluidRegistry.WATER
                        && mirror.getFluidAmount() == 1000);
        for (int f = 0; f < mirror.filledFluids.size(); f++) {
            assertEquals("SWITCH no previous lava fluid refilled after switch", "water",
                    mirror.filledFluids.get(f));
        }

        int fillsAtConverged = mirror.fillCalls;
        int drainsAtConverged = mirror.drainCalls;
        int[][] repeatOrders = {{0, 1, 2}, {2, 1, 0}, {1, 2, 0}, {0, 2, 1}};
        int repeatRounds = 0;
        for (int r = 0; r < repeatOrders.length; r++) {
            for (int k = 0; k < repeatOrders[r].length; k++) {
                int lane = repeatOrders[r][k];
                receiver.onChangeRecieved(lane, waterLanes[lane]);
            }
            repeatRounds++;
        }
        assertEquals("REPEAT arrival count: four repeat rounds applied", 4, repeatRounds);
        assertEquals("REPEAT converged repeats make zero fill calls", fillsAtConverged, mirror.fillCalls);
        assertEquals("REPEAT converged repeats make zero drain calls", drainsAtConverged, mirror.drainCalls);

        receiver.onChangeRecieved(2, -1);
        receiver.onChangeRecieved(0, 0xFFFF);
        receiver.onChangeRecieved(1, 0x0001);
        assertTrue("EMPTY-ID -1 fluid lane empties mirror despite non-zero amount words",
                (mirror.getFluid() == null || mirror.getFluid().amount == 0) && mirror.getFluidAmount() == 0);

        final int[] warnings = new int[2];
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        final LoggerConfig root = context.getConfiguration().getRootLogger();
        AbstractAppender capture = new AbstractAppender("StellurgyUnitFluidIdCapture", null, null) {
            @Override
            public void append(LogEvent event) {
                String formatted = event.getMessage() == null ? "" : event.getMessage().getFormattedMessage();
                if (formatted.contains("unknown fluid id")) {
                    warnings[0]++;
                    if (formatted.contains(String.valueOf(99999))) {
                        warnings[1]++;
                    }
                }
            }
        };
        capture.start();
        root.addAppender(capture, Level.WARN, null);
        try {
            receiver.onChangeRecieved(2, unknownIdA);
            receiver.onChangeRecieved(0, 0x1388);
            receiver.onChangeRecieved(1, 0);
            assertTrue("UNKNOWN-ID mirror left empty for unregistered id",
                    (mirror.getFluid() == null || mirror.getFluid().amount == 0) && mirror.getFluidAmount() == 0);
            assertEquals("UNKNOWN-ID exactly one warning for first unknown fluid id", 1, warnings[1]);

            receiver.onChangeRecieved(2, unknownIdB);
            receiver.onChangeRecieved(0, 0x2222);
            receiver.onChangeRecieved(1, 0);
            assertTrue("UNKNOWN-ID second unknown id also leaves mirror empty",
                    (mirror.getFluid() == null || mirror.getFluid().amount == 0) && mirror.getFluidAmount() == 0);
            assertEquals("UNKNOWN-ID warns at most once per module instance", 1, warnings[0]);
        } finally {
            root.removeAppender("StellurgyUnitFluidIdCapture");
            capture.stop();
        }
    }
}
