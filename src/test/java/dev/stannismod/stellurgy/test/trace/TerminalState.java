package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.tile.satellite.TerminalReadout;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;

/**
 * What a satellite terminal's screen is drawn from, as one record payload: the {@code outcome} it shows,
 * what its last contact brought ({@code received}, {@code lostAboard}, {@code partsFailed}, {@code readings},
 * {@code missed}, {@code powerPerTick}, {@code aboard}, {@code capacity}), the points in its own buffer
 * ({@code terminalData}), the rows it holds ({@code rows}, of which {@code probeRows} are a flight recorder's)
 * and a digest of their content ({@code rowsDigest}). Differential rows add five fields: {@code diffRows},
 * {@code overrangeRows}, {@code rescuedDiffRows}, {@code probeDiffRows} and {@code diffDigest}.
 *
 * <p>One payload for both sides — the server's {@code terminal_try} and the client's
 * {@code terminal_copy_applied} — so a test compares the two field by field: each side's payload is read off
 * that side's own terminal object. SILENT about the rows' order beyond what the digest folds in (it is
 * order-sensitive) and about a row's phase below a double's bits.</p>
 */
public final class TerminalState {

    private TerminalState() {
    }

    /** {@code terminal}'s state as the fields above, without braces, ready to follow a place. */
    public static String fields(TileSatelliteTerminal terminal) {
        TerminalReadout readout = terminal.readout();
        TerminalReadout.Contact last = readout.last();
        return "\"outcome\":\"" + terminal.outcome().name() + "\""
                + ",\"received\":" + last.received + ",\"lostAboard\":" + last.lostAboard
                + ",\"partsFailed\":" + last.partsFailed + ",\"readings\":" + last.readings
                + ",\"missed\":" + last.missed + ",\"powerPerTick\":" + last.powerPerTick
                + ",\"aboard\":" + last.aboard + ",\"capacity\":" + last.capacity
                + ",\"terminalData\":" + terminal.getDataObject().getData()
                + ",\"rows\":" + readout.rows().size()
                + ",\"probeRows\":" + probeRows(readout)
                + ",\"rowsDigest\":" + rowsDigest(readout)
                + ",\"dualReadings\":" + readout.rows().stream().filter(row ->
                        row.protonGyPerS().isPresent() && row.electronGyPerS().isPresent()).count()
                + ",\"cells\":" + readout.crossedRegions().size()
                + ",\"measured\":" + readout.totalOf(false, TerminalReadout.Mode.MEASUREMENT).n
                + ",\"diffRows\":" + diffRowCount(readout, 0) + ",\"overrangeRows\":" + diffRowCount(readout, 1)
                + ",\"rescuedDiffRows\":" + diffRowCount(readout, 2) + ",\"probeDiffRows\":" + diffRowCount(readout, 3)
                + ",\"diffDigest\":" + diffDigest(readout);
    }

    /** How many of the rows are the first probe's, from a flight recorder in the data slot. */
    private static int probeRows(TerminalReadout readout) {
        int n = 0;
        for (TerminalReadout.Row row : readout.rows()) {
            if (row.fromProbe) {
                n++;
            }
        }
        return n;
    }

    /** The archive the viewer actually holds; an unreceived body never answers as an empty archive. */
    public static String archiveFields(TileSatelliteTerminal terminal) {
        com.google.gson.JsonObject state = new com.google.gson.JsonObject();
        state.addProperty("available", terminal.archiveIsCurrent());
        state.addProperty("version", terminal.archive().version());
        if (terminal.archiveIsCurrent()) {
            com.google.gson.JsonArray entries = new com.google.gson.JsonArray();
            for (dev.stannismod.stellurgy.tile.satellite.SatelliteSeriesArchive.Series series : terminal.archive().series()) {
                com.google.gson.JsonObject entry = new com.google.gson.JsonObject();
                entry.addProperty("id", series.id());
                entry.addProperty("satellite", series.satelliteId());
                entry.addProperty("rows", series.readout().rows().size());
                net.minecraft.nbt.NBTTagCompound equipment = series.equipment();
                if (equipment.hasKey("since")) entry.addProperty("since", equipment.getLong("since"));
                if (equipment.hasKey("shielded")) entry.addProperty("shielded", equipment.getBoolean("shielded"));
                if (series.exposure().isPresent()) {
                    dev.stannismod.stellurgy.tile.satellite.SatelliteSeriesArchive.Exposure dose = series.exposure().get();
                    entry.addProperty("coveredTicks", dose.coveredTicks);
                    entry.addProperty("protonGy", dose.protonGy);
                    entry.addProperty("electronGy", dose.electronGy);
                    entry.addProperty("internalGy", dose.internalGy);
                }
                entries.add(entry);
            }
            state.add("entries", entries);
            terminal.archiveResult().ifPresent(result -> state.addProperty("result", result.name()));
        }
        String json = state.toString();
        return json.substring(1, json.length() - 1);
    }

    /**
     * An order-sensitive digest of every row's tick, phase, kind, count and slot, folded to an int: a reader
     * takes a record's number as a double, which holds an int exactly and a long only to 53 bits.
     */
    private static int rowsDigest(TerminalReadout readout) {
        long digest = 1L;
        for (TerminalReadout.Row row : readout.rows()) {
            digest = 31L * digest + row.tick;
            digest = 31L * digest + Double.doubleToLongBits(row.phaseRad);
            digest = 31L * digest + row.kind.ordinal();
            digest = 31L * digest + (row.mode == null ? -1 : row.mode.ordinal());
            digest = 31L * digest + row.count;
            digest = 31L * digest + row.slot;
        }
        return (int) (digest ^ (digest >>> 32));
    }

    /** Counts differential rows by selector: 0 all diff, 1 overrange, 2 rescued, 3 fromProbe. */
    private static int diffRowCount(TerminalReadout readout, int selector) {
        int n = 0;
        for (TerminalReadout.Row row : readout.rows()) {
            if (row.kind != TerminalReadout.Kind.DIFFERENTIAL) {
                continue;
            }
            if (selector == 1 && !row.overrange()) {
                continue;
            }
            if (selector == 2 && !row.rescued()) {
                continue;
            }
            if (selector == 3 && !row.fromProbe) {
                continue;
            }
            n++;
        }
        return n;
    }

    /** Order-sensitive digest of differential rows including residual, range, xG and xE bits and flags. */
    private static int diffDigest(TerminalReadout readout) {
        long digest = 1L;
        for (TerminalReadout.Row row : readout.rows()) {
            if (row.kind != TerminalReadout.Kind.DIFFERENTIAL) {
                continue;
            }
            digest = 31L * digest + row.tick;
            digest = 31L * digest + Double.doubleToLongBits(row.residualS2().orElse(Double.NaN));
            digest = 31L * digest + Double.doubleToLongBits(row.rangeLimitS2().orElse(Double.NaN));
            digest = 31L * digest + Double.doubleToLongBits(row.xGS4PerM2().orElse(Double.NaN));
            digest = 31L * digest + Double.doubleToLongBits(row.xET2PerM2().orElse(Double.NaN));
            digest = 31L * digest + (row.overrange() ? 1 : 0);
            digest = 31L * digest + (row.rescued() ? 1 : 0);
            digest = 31L * digest + (row.fromProbe ? 1 : 0);
        }
        return (int) (digest ^ (digest >>> 32));
    }
}
