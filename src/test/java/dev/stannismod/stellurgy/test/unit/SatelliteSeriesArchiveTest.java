package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.satellite.DoseReadings;
import dev.stannismod.stellurgy.satellite.Downlink;
import dev.stannismod.stellurgy.satellite.FailureJournal;
import dev.stannismod.stellurgy.satellite.RadiationWear;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.tile.satellite.SatelliteSeriesArchive;
import dev.stannismod.stellurgy.tile.satellite.TerminalReadout;
import dev.stannismod.stellurgy.util.AstronomicalBodyHelper;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.junit.Test;

import static org.junit.Assert.*;

/** Pure archive decisions: immutable provenance, observed coverage and atomic bounded storage. */
public class SatelliteSeriesArchiveTest {
    @Test
    @Pins("INV-SAT-44")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "Series#equipment",
            at = "return record.getCompoundTag(\"equipment\").copy();",
            replacedBy = "return record.getCompoundTag(\"equipment\");",
            fails = "series: equipment returned to a viewer cannot mutate the archive", on = "2026-11-04")
    public void changingTheLiveSourceCannotRewriteASavedSeries() {
        TerminalReadout live = new TerminalReadout();
        contact(live, 0L, new long[]{0L, 5L}, new double[]{1d, 1d}, new double[]{9d, 9d});
        NBTTagCompound equipment = equipment(0L, 0L, 5L, false);
        SatelliteSeriesArchive archive = new SatelliteSeriesArchive(1_048_576L);
        assertEquals("series: the observed source can be saved", SatelliteSeriesArchive.Result.SAVED,
                archive.save(live, equipment, 6L));
        contact(live, 2L, new long[]{10L, 15L}, new double[]{8d, 8d}, new double[]{2d, 2d});
        equipment.setBoolean("shielded", true);
        SatelliteSeriesArchive.Series saved = archive.find(1L).get();
        assertEquals("series: source identity is immutable", 0L, saved.satelliteId());
        assertEquals("series: live source really changed", 2L, live.satelliteId());
        assertEquals("series: later records are not inserted into the archive", 0L, saved.readout().rows().get(0).tick);
        assertFalse("series: caller metadata cannot change the copy", saved.equipment().getBoolean("shielded"));
        NBTTagCompound viewerCopy = saved.equipment();
        viewerCopy.setBoolean("shielded", true);
        assertFalse("series: equipment returned to a viewer cannot mutate the archive", saved.equipment().getBoolean("shielded"));
        TerminalReadout viewerRows = saved.readout();
        contact(viewerRows, 99L, new long[]{20L}, new double[]{4d}, new double[]{6d});
        assertEquals("series: a viewer cannot replace the saved source", 0L, saved.readout().satelliteId());
        assertEquals("series: archiving never adds old rows to the live model", 2, live.rows().size());
        assertEquals("series: stale equipment cannot identify a new source", SatelliteSeriesArchive.Result.NO_CONTACT,
                archive.save(live, equipment, 16L));
        assertEquals("series: a rejected source does not create a record", 1, archive.series().size());
    }

    @Test
    @Pins("INV-SAT-45")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "gap", member = "Series#exposure",
            at = "ticks > 0L && ticks <= step", replacedBy = "ticks > 0L",
            fails = "coverage: the gap is not an observed interval", on = "2026-11-04")
    @dev.stannismod.stellurgy.test.contract.RedWitness(verdict = "equipment", member = "Series#exposure",
            at = "row.tick < since", replacedBy = "false",
            fails = "equipment: a new configuration cannot claim old coverage", on = "2026-11-04")
    public void anEstimateCannotFillGapsOrApplyNewEquipmentToOldReadings() {
        TerminalReadout live = new TerminalReadout();
        contact(live, 1L, new long[]{0L, 5L, 30L, 35L, 40L},
                new double[]{1d, 1d, 1d, 1d, Double.NaN}, new double[]{9d, 9d, 9d, 9d, Double.NaN});
        SatelliteSeriesArchive archive = new SatelliteSeriesArchive(1_048_576L);
        archive.save(live, equipment(1L, 0L, 40L, true), 41L);
        SatelliteSeriesArchive.Exposure covered = archive.find(1L).get().exposure().get();
        assertEquals("coverage: the gap is not an observed interval", 10L, covered.coveredTicks);
        double seconds = 10L * AstronomicalBodyHelper.SECONDS_PER_TICK;
        assertEquals("coverage: proton dose is over the held intervals", seconds, covered.protonGy, 1e-10d);
        assertEquals("coverage: electron dose is over the held intervals", seconds * 9d, covered.electronGy, 1e-10d);
        assertEquals("coverage: channel-specific protection uses the observed components",
                seconds / RadiationWear.SHIELD_PROTON_FACTOR + seconds * 9d / RadiationWear.SHIELD_ELECTRON_FACTOR,
                covered.internalGy, 1e-10d);
        archive.save(live, equipment(1L, 30L, 40L, false), 42L);
        SatelliteSeriesArchive.Exposure afterChange = archive.find(2L).get().exposure().get();
        assertEquals("equipment: a new configuration cannot claim old coverage", 5L, afterChange.coveredTicks);
        assertEquals("equipment: no screen means no dose reduction", 50d * AstronomicalBodyHelper.SECONDS_PER_TICK,
                afterChange.internalGy, 1e-10d);
        NBTTagCompound unknown = equipment(1L, 0L, 40L, true);
        unknown.removeTag("since");
        archive.save(live, unknown, 43L);
        assertFalse("equipment: an unknown epoch cannot justify an estimate", archive.find(3L).get().exposure().isPresent());

        TerminalReadout zero = new TerminalReadout();
        contact(zero, 2L, new long[]{0L, 5L}, new double[]{0d, 0d}, new double[]{0d, 0d});
        archive.save(zero, equipment(2L, 0L, 5L, true), 44L);
        assertEquals("coverage: measured zero is a value", 0d, archive.find(4L).get().exposure().get().internalGy, 0d);
        TerminalReadout absent = new TerminalReadout();
        contact(absent, 3L, new long[]{0L, 5L}, new double[]{Double.NaN, Double.NaN}, new double[]{Double.NaN, Double.NaN});
        archive.save(absent, equipment(3L, 0L, 5L, true), 45L);
        assertFalse("coverage: absent field is not a zero-dose estimate", archive.find(5L).get().exposure().isPresent());
    }

    @Test
    @Pins("INV-SAT-46")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SatelliteSeriesArchive#save",
            at = "candidateBytes = footprint(state(candidate, nextId + 1L, version + 1L, identity), capacityBytes);",
            replacedBy = "candidateBytes = footprint(state(candidate, nextId + 1L, version + 1L, identity), Long.MAX_VALUE);",
            fails = "memory: a full save is refused", on = "2026-11-04")
    public void aFullArchiveKeepsItsRecordsAndIdentitySequence() {
        TerminalReadout live = new TerminalReadout();
        long[] ticks = new long[StellurgyConfiguration.DEFAULT_TERMINAL_READOUT_TAIL_ROWS];
        double[] p = new double[ticks.length];
        double[] e = new double[ticks.length];
        for (int i = 0; i < ticks.length; i++) { ticks[i] = i * 5L; p[i] = 1d; e[i] = 9d; }
        contact(live, 1L, ticks, p, e);
        SatelliteSeriesArchive roomy = new SatelliteSeriesArchive(1_048_576L);
        assertEquals("memory: one complete observation window fits", SatelliteSeriesArchive.Result.SAVED,
                roomy.save(live, equipment(1L, 0L, 1275L, false), 2000L));
        long oneRecord = roomy.usedBytes();
        assertEquals("memory: two complete windows fit the candidate terminal budget", SatelliteSeriesArchive.Result.SAVED,
                roomy.save(live, equipment(1L, 1280L, 1300L, true), 2001L));
        System.out.println("archive sizing: two full " + ticks.length + "-row series charge " + roomy.usedBytes()
                + " bytes to the vanilla NBT reader; budget=" + roomy.capacityBytes());

        SatelliteSeriesArchive exact = new SatelliteSeriesArchive(oneRecord);
        assertEquals("memory: the first record fits exactly", SatelliteSeriesArchive.Result.SAVED,
                exact.save(live, equipment(1L, 0L, 1275L, false), 2000L));
        assertEquals("memory: a full save is refused", SatelliteSeriesArchive.Result.FULL,
                exact.save(live, equipment(1L, 1280L, 1300L, true), 2001L));
        assertEquals("memory: no saved record was evicted", 1, exact.series().size());
        assertFalse("memory: the old record was not rewritten", exact.find(1L).get().equipment().getBoolean("shielded"));
        assertEquals("memory: refusal does not change the revision", 1L, exact.version());
        assertEquals("memory: deletion succeeds", SatelliteSeriesArchive.Result.DELETED, exact.remove(1L));
        assertEquals("memory: released space can be reused", SatelliteSeriesArchive.Result.SAVED,
                exact.save(live, equipment(1L, 1280L, 1300L, true), 2002L));
        assertTrue("memory: failed saves did not spend the next identity", exact.find(2L).isPresent());
        assertFalse("memory: deletion does not resurrect an old identity", exact.find(1L).isPresent());
        NBTTagCompound persisted = new NBTTagCompound();
        exact.writeToNBT(persisted);
        SatelliteSeriesArchive restored = new SatelliteSeriesArchive(oneRecord);
        restored.readFromNBT(persisted);
        assertEquals("memory: holder identity survives persistence", exact.identity(), restored.identity());
        assertTrue("memory: the saved source survives persistence", restored.find(2L).isPresent());
        restored.remove(2L);
        restored.save(live, equipment(1L, 0L, 1275L, false), 2003L);
        assertTrue("memory: the identity sequence survives persistence", restored.find(3L).isPresent());
    }

    private NBTTagCompound equipment(long id, long since, long confirmed, boolean shielded) {
        NBTTagCompound equipment = new NBTTagCompound();
        equipment.setLong("satellite", id);
        equipment.setLong("confirmed", confirmed);
        equipment.setLong("since", since);
        equipment.setLong("stepTicks", 10L);
        equipment.setBoolean("shielded", shielded);
        NBTTagList parts = new NBTTagList();
        String[] names = {"stellurgy:satelliteprimaryfunction", "stellurgy:satellitepowersource", "libvulpes:battery",
                "libvulpes:productsheet", "stellurgy:dataunit", "stellurgy:satellitepowersource", "libvulpes:battery"};
        for (int slot = 0; slot < names.length; slot++) {
            NBTTagCompound part = new NBTTagCompound();
            part.setInteger("slot", slot);
            part.setString("item", names[slot]);
            part.setInteger("meta", slot);
            part.setInteger("count", 1);
            parts.appendTag(part);
        }
        equipment.setTag("parts", parts);
        return equipment;
    }

    private void contact(TerminalReadout destination, long id, long[] ticks, double[] p, double[] e) {
        NBTTagList rows = new NBTTagList();
        for (int i = 0; i < ticks.length; i++) {
            NBTTagCompound row = new NBTTagCompound();
            row.setLong("tick", ticks[i]);
            row.setDouble("phase", i * 0.01d);
            if (!Double.isNaN(p[i]) && !Double.isNaN(e[i])) {
                row.setDouble("protonRate", p[i]);
                row.setDouble("electronRate", e[i]);
                row.setDouble("rate", p[i] + e[i]);
            }
            rows.appendTag(row);
        }
        NBTTagCompound record = new NBTTagCompound();
        record.setTag("readings", rows);
        DoseReadings observations = new DoseReadings();
        observations.readFromNBT(record);
        destination.take(id, new FailureJournal(), observations, 0, 0, 0, 0,
                tick -> new Downlink.GroundPoint(0d, 0d), StellurgyConfiguration.DEFAULT_TERMINAL_READOUT_TAIL_ROWS, null);
    }
}
