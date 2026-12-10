package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem;
import dev.stannismod.stellurgy.api.sensor.OrderProvenance;
import dev.stannismod.stellurgy.ship.driver.CommandDelegation;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Regions;
import org.junit.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** Writer isolation over all subsystem channels and repeated generated handovers (INV-DRV-03). */
public class CommandDelegationTest {

    /** The identity-only chunk packet is not a save; no world or mod registry is needed to decode it. */
    @org.junit.Test
    @dev.stannismod.stellurgy.test.contract.Pins("INV-DRV-03")
    @dev.stannismod.stellurgy.test.contract.Regions(of = "INV-DRV-03", value = {"client chunk tag"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileAdvancedFlightComputer#handleUpdateTag",
            at = "super.readFromNBT(tag);", replacedBy = "readFromNBT(tag);",
            fails = "Client chunk identity must decode without saved delegation", on = "2026-12-08")
    public void clientChunkTagsDoNotRequireOrResetSavedDelegation() {
        int visited = 0;
        for (dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem selected
                : dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.values()) {
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer computer =
                    new dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer();
            computer.handCommandTo(selected, dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER);
            net.minecraft.nbt.NBTTagCompound identity = new net.minecraft.nbt.NBTTagCompound();
            identity.setInteger("x", 17);
            identity.setInteger("y", 63);
            identity.setInteger("z", -29);
            try {
                computer.handleUpdateTag(identity);
            } catch (RuntimeException failure) {
                org.junit.Assert.fail("Client chunk identity must decode without saved delegation: " + failure);
            }
            org.junit.Assert.assertEquals(new net.minecraft.util.math.BlockPos(17, 63, -29), computer.getPos());
            for (dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem slot
                    : dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.values()) {
                org.junit.Assert.assertEquals("A chunk packet cannot replace a command writer",
                        slot == selected ? dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER
                                : dev.stannismod.stellurgy.api.sensor.OrderProvenance.AUTONOMOUS,
                        computer.commandWriter(slot));
            }
            visited++;
        }
        org.junit.Assert.assertEquals("Every ruled subsystem must receive the chunk packet", 8, visited);
    }
    /** The sweep's coverage floor: 2048 uniform handovers leave every direction, the repeated
     *  owner and every subsystem slot in the hundreds, so this bound exists only to catch a
     *  writer that starves one of them. */
    private static final int MIN_SWEEP_VISITS = 64;

    /** 2048 handovers visit both owners on each of the eight channels; all regions require 64 visits. */
    @Test
    @Pins("INV-DRV-03")
    @Regions(of = "INV-DRV-03", value = {"player to autonomous", "autonomous to player", "same writer", "revoked writer"})
    @RedWitness(member = "CommandDelegation#handTo", at = "clearCommand.accept(subsystem);", replacedBy = "",
            fails = "handover must empty only its subsystem", on = "2026-12-08", verdict = "clear")
    @RedWitness(member = "CommandDelegation#submit",
            at = "if (writers.get(Objects.requireNonNull(subsystem)) != Objects.requireNonNull(writer)) return false;",
            replacedBy = "", fails = "revoked writer must not reach an effector", on = "2026-12-08", verdict = "revoked")
    @RedWitness(member = "CommandDelegation#handTo",
            at = "writers.put(Objects.requireNonNull(subsystem), Objects.requireNonNull(writer));",
            replacedBy = "for (Subsystem channel : Subsystem.values()) writers.put(channel, Objects.requireNonNull(writer));",
            fails = "only the selected writer may change", on = "2026-12-08", verdict = "isolation")
    @RedWitness(member = "CommandDelegation#submit", at = "command.run();", replacedBy = "",
            fails = "current writer's command missing", on = "2026-12-08", verdict = "current writer")
    public void handoversDiscardCommandsAndIsolateEveryOtherChannel() {
        Random random = new Random(391395L);
        Map<Subsystem, Integer> retained = new EnumMap<>(Subsystem.class);
        Map<Subsystem, OrderProvenance> expected = new EnumMap<>(Subsystem.class);
        Map<Subsystem, Integer> visits = new EnumMap<>(Subsystem.class);
        for (Subsystem subsystem : Subsystem.values()) {
            retained.put(subsystem, 1);
            expected.put(subsystem, OrderProvenance.PLAYER);
            visits.put(subsystem, 0);
        }
        CommandDelegation delegation = new CommandDelegation(OrderProvenance.PLAYER, slot -> retained.put(slot, null));
        int toAutonomous = 0, toPlayer = 0, same = 0, revoked = 0;
        for (int step = 0; step < 2048; step++) {
            Subsystem selected = Subsystem.values()[random.nextInt(Subsystem.values().length)];
            OrderProvenance next = random.nextBoolean() ? OrderProvenance.PLAYER : OrderProvenance.AUTONOMOUS;
            OrderProvenance previous = expected.get(selected);
            if (previous == next) same++;
            else if (next == OrderProvenance.PLAYER) toPlayer++;
            else toAutonomous++;
            Map<Subsystem, Integer> before = new EnumMap<>(retained);
            delegation.handTo(selected, next);
            expected.put(selected, next);
            visits.put(selected, visits.get(selected) + 1);
            assertNull("handover must empty only its subsystem: " + selected + " step=" + step, retained.get(selected));
            for (Subsystem other : Subsystem.values()) {
                if (other != selected) assertEquals("other command changed: " + other + " step=" + step,
                        before.get(other), retained.get(other));
            }
            assertEquals("only the selected writer may change at step=" + step, expected, delegation.snapshot());
            OrderProvenance outsider = next == OrderProvenance.PLAYER ? OrderProvenance.AUTONOMOUS : OrderProvenance.PLAYER;
            AtomicInteger attempted = new AtomicInteger();
            boolean admitted = delegation.submit(selected, outsider, attempted::incrementAndGet);
            assertTrue("revoked writer must not reach an effector: " + selected + " step=" + step,
                    !admitted && attempted.get() == 0);
            revoked++;
            int command = step + 2;
            assertTrue("current writer refused at step=" + step,
                    delegation.submit(selected, next, () -> retained.put(selected, command)));
            assertEquals("current writer's command missing at step=" + step, Integer.valueOf(command), retained.get(selected));
        }
        assertTrue("both directions, repeated owner and revoked writer must be visited",
                toAutonomous >= MIN_SWEEP_VISITS && toPlayer >= MIN_SWEEP_VISITS && same >= MIN_SWEEP_VISITS
                        && revoked >= MIN_SWEEP_VISITS);
        for (Subsystem slot : Subsystem.values()) assertTrue("unvisited subsystem " + slot, visits.get(slot) >= MIN_SWEEP_VISITS);
    }

    @Test
    @Pins("INV-DRV-03")
    @Regions(of = "INV-DRV-03", value = {"autonomous to player", "revoked writer"})
    @RedWitness(member = "CommandDelegation#handTo",
            at = "writers.put(Objects.requireNonNull(subsystem), Objects.requireNonNull(writer)); clearCommand.accept(subsystem);",
            replacedBy = "clearCommand.accept(subsystem); writers.put(Objects.requireNonNull(subsystem), Objects.requireNonNull(writer));",
            fails = "old writer reentered during command clearing", on = "2026-12-08")
    public void oldWriterIsAlreadyRevokedWhileItsCommandIsBeingCleared() {
        Map<Subsystem, Boolean> admission = new EnumMap<>(Subsystem.class);
        CommandDelegation[] holder = new CommandDelegation[1];
        holder[0] = new CommandDelegation(OrderProvenance.AUTONOMOUS, slot -> admission.put(slot,
                holder[0].submit(slot, OrderProvenance.AUTONOMOUS, () -> { })));
        for (Subsystem slot : Subsystem.values()) {
            holder[0].handTo(slot, OrderProvenance.PLAYER);
            assertEquals("old writer reentered during command clearing: " + slot, Boolean.FALSE, admission.get(slot));
        }
    }
}
