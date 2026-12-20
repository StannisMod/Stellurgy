package dev.stannismod.stellurgy.item;

import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import net.minecraft.item.ItemStack;

import javax.annotation.Nonnull;

/**
 * An item that carries held measurements beside whatever else it holds. The data stick carries raw
 * records an instrument produced; the memory crystal carries them as durable knowledge. A producer
 * hands a record to whatever carrier is inserted through this interface, and a readout or a gate
 * reads the same records back through it — one store, not a second truth beside it.
 *
 * <p>Reading and copying never consume: {@link #measurementsOf} returns a fresh read of the stack's
 * records, and nothing here removes one. Writing back replaces the record list wholesale, so a caller
 * that read, changed and writes back must have read through {@link #measurementsOf} first.</p>
 */
public interface IMeasurementCarrier {

    /** The measurements {@code stack} carries; an empty holder for a blank stack. */
    @Nonnull
    MeasurementLog measurementsOf(@Nonnull ItemStack stack);

    /** Write {@code log} onto {@code stack}, replacing the measurements it carried. */
    void writeMeasurements(@Nonnull ItemStack stack, @Nonnull MeasurementLog log);

    /**
     * Record {@code record} onto {@code stack} through the holder's own merge laws, writing back only
     * when the holder changed. Returns what the recording did — a duplicate that improves nothing
     * announces itself here.
     */
    default MeasurementLog.Outcome recordMeasurement(@Nonnull ItemStack stack, @Nonnull MeasurementRecord record) {
        MeasurementLog log = measurementsOf(stack);
        MeasurementLog.Outcome outcome = log.record(record);
        if (outcome != MeasurementLog.Outcome.NO_IMPROVEMENT) {
            writeMeasurements(stack, log);
        }
        return outcome;
    }
}
