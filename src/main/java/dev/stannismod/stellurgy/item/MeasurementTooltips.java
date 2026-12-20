package dev.stannismod.stellurgy.item;

import dev.stannismod.stellurgy.measurement.MeasurementCondition;
import dev.stannismod.stellurgy.measurement.MeasurementLog;
import dev.stannismod.stellurgy.measurement.MeasurementRecord;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.List;

/**
 * The tooltip readout of held measurements, shared by every {@link IMeasurementCarrier} item so the
 * player reads the SAME records a gate or a reduction will read — the log handed in is the log those
 * consumers read, and no second truth is reconstructed beside it.
 *
 * <p>Without shift: one line, how many measurements are held. With shift: each listed record's
 * quantity, value with its uncertainty and unit, observation tick, provenance, raw-or-derived kind and
 * the conditions it was taken under. It lists measurements, never technologies. At most
 * {@link #LISTED_RECORDS} records are shown in full, and the rest are announced with a count — a
 * truncated listing that said nothing would read as the whole truth.</p>
 */
@SideOnly(Side.CLIENT)
public final class MeasurementTooltips {

    /**
     * Records shown in full when shift is held. A bound on tooltip rows, not on storage and not a
     * physical quantity; past it the listing announces how many more are held.
     */
    public static final int LISTED_RECORDS = 8;

    private MeasurementTooltips() {
    }

    /**
     * Append the held-measurement lines for {@code measurements} to {@code tooltip}: nothing at all for
     * an empty holder; the count line and a hold-shift hint otherwise; the records in full when shift
     * is held.
     */
    public static void addLines(List<String> tooltip, MeasurementLog measurements) {
        if (measurements.isEmpty()) {
            return;
        }
        tooltip.add(TextFormatting.LIGHT_PURPLE + I18n.format("msg.measurement.held") + " "
                + TextFormatting.WHITE + measurements.size());
        if (!net.minecraft.client.gui.GuiScreen.isShiftKeyDown()) {
            if (I18n.hasKey("tooltip.stellurgy.hold_shift")) {
                tooltip.add(TextFormatting.DARK_GRAY.toString() + TextFormatting.ITALIC
                        + I18n.format("tooltip.stellurgy.hold_shift"));
            }
            return;
        }
        List<MeasurementRecord> records = measurements.list();
        int shown = Math.min(LISTED_RECORDS, records.size());
        for (int i = 0; i < shown; i++) {
            appendRecord(tooltip, records.get(i));
        }
        if (records.size() > shown) {
            tooltip.add(TextFormatting.DARK_GRAY + I18n.format("msg.measurement.more", records.size() - shown));
        }
    }

    private static void appendRecord(List<String> tooltip, MeasurementRecord record) {
        tooltip.add(TextFormatting.GRAY + kindLabel(record) + " " + TextFormatting.WHITE
                + record.quantity().key());
        tooltip.add(TextFormatting.WHITE + " " + record.value() + " ± " + record.uncertainty()
                + TextFormatting.GRAY + " " + record.quantity().unit());
        StringBuilder when = new StringBuilder().append(TextFormatting.DARK_GRAY)
                .append(" ").append(I18n.format("msg.measurement.attick")).append(" ")
                .append(record.observedTick());
        if (!record.origin().isEmpty()) {
            when.append(", ").append(I18n.format("msg.measurement.from")).append(" ").append(record.origin());
        }
        tooltip.add(when.toString());
        if (!record.conditions().isEmpty()) {
            StringBuilder under = new StringBuilder().append(TextFormatting.DARK_GRAY)
                    .append(" ").append(I18n.format("msg.measurement.under")).append(" ");
            for (int i = 0; i < record.conditions().size(); i++) {
                if (i > 0) {
                    under.append("; ");
                }
                appendCondition(under, record.conditions().get(i));
            }
            tooltip.add(under.toString());
        }
    }

    private static void appendCondition(StringBuilder under, MeasurementCondition condition) {
        under.append(condition.key()).append(condition.value().isPresent()
                ? " = " + condition.value().getAsDouble() : ": " + I18n.format("msg.measurement.noneHere"));
        if (condition.uncertainty().isPresent()) {
            under.append(" ± ").append(condition.uncertainty().getAsDouble());
        }
        under.append(" ").append(condition.unit());
    }

    private static String kindLabel(MeasurementRecord record) {
        return I18n.format(record.kind() == MeasurementRecord.Kind.DERIVED_COEFFICIENT
                ? "msg.measurement.derived" : "msg.measurement.raw");
    }
}
