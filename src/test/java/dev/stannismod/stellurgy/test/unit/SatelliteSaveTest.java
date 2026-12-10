package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.satellite.SatelliteMicrowaveEnergy;
import dev.stannismod.stellurgy.satellite.SatelliteWeatherController;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.*;

/**
 * The satellite subsystem's save laws (satellite INV-SAT-03, INV-SAT-04): what a satellite type of
 * this subsystem writes is what it reads back, through its own writer and reader.
 *
 * <p>What these do NOT see: the satellite inside the dimension that saves it, and the weather
 * controller's lazy sea-level fallback, which reads the galaxy a running server holds — only that
 * the sentinel the fallback keys on survives a save.</p>
 */
public class SatelliteSaveTest {

    /** The NBT type id of a byte tag, as vanilla's {@code NBTBase} numbers them. */
    private static final int NBT_BYTE = 1;

    @BeforeClass
    public static void vanillaRegistries() {
        MinecraftBootstrap.ensure();
    }

    /**
     * INV-SAT-03: a weather controller's {@code mode_id}, {@code last_mode_id} and {@code floodlevel}
     * survive a save under those keys, and the {@code floodlevel == -1} sentinel survives as -1 — a
     * save that dropped it would read back 0, a real level, and the fallback would never fire. Two
     * saves: one carrying the sentinel, one carrying a real level.
     */
    @Test
    @Pins("INV-SAT-03")
    @RedWitness(verdict = "the sentinel survives",
            member = "SatelliteWeatherController#writeToNBT",
            at = "nbt.setInteger(\"floodlevel\", floodlevel);",
            replacedBy = "",
            fails = "INV-SAT-03: floodlevel -1",
            on = "2026-10-21")
    @RedWitness(verdict = "a real level survives",
            member = "SatelliteWeatherController#readFromNBT",
            at = "floodlevel = nbt.getInteger(\"floodlevel\");",
            replacedBy = "",
            fails = "INV-SAT-03: floodlevel 63",
            on = "2026-10-21")
    @RedWitness(verdict = "mode_id survives",
            member = "SatelliteWeatherController#readFromNBT",
            at = "mode_id = nbt.getInteger(\"mode_id\");",
            replacedBy = "",
            fails = "INV-SAT-03: mode_id",
            on = "2026-10-21")
    @RedWitness(verdict = "last_mode_id survives",
            member = "SatelliteWeatherController#readFromNBT",
            at = "last_mode_id = nbt.getInteger(\"last_mode_id\");",
            replacedBy = "",
            fails = "INV-SAT-03: last_mode_id",
            on = "2026-10-21")
    public void aWeatherControllerKeepsItsModesAndFloodLevelAcrossASave() {
        assertWeatherSurvives(3, 2, -1);
        assertWeatherSurvives(1, 4, 63);
    }

    private static void assertWeatherSurvives(int mode, int lastMode, int floodLevel) {
        SatelliteWeatherController saved = new SatelliteWeatherController();
        saved.mode_id = mode;
        saved.last_mode_id = lastMode;
        saved.floodlevel = floodLevel;
        NBTTagCompound nbt = new NBTTagCompound();
        saved.writeToNBT(nbt);

        assertTrue("INV-SAT-03: floodlevel " + floodLevel + " must be written under its key",
                nbt.hasKey("floodlevel") && nbt.getInteger("floodlevel") == floodLevel);

        SatelliteWeatherController loaded = new SatelliteWeatherController();
        loaded.readFromNBT(nbt);
        assertEquals("INV-SAT-03: floodlevel " + floodLevel + " must read back", floodLevel, loaded.floodlevel);
        assertEquals("INV-SAT-03: mode_id " + mode + " must read back", mode, loaded.mode_id);
        assertEquals("INV-SAT-03: last_mode_id " + lastMode + " must read back", lastMode, loaded.last_mode_id);
    }

    /**
     * INV-SAT-04: a microwave satellite's tier is a byte saved under {@code teir}. Its field is not
     * reachable from here, so the round trip starts from a save: read a save carrying a tier, write
     * the satellite out, and the tier is in the new save as a byte; read that, write again, and it is
     * still there.
     */
    @Test
    @Pins("INV-SAT-04")
    @RedWitness(verdict = "read",
            member = "SatelliteMicrowaveEnergy#readFromNBT",
            at = "teir = nbt.getByte(\"teir\");",
            replacedBy = "",
            fails = "INV-SAT-04: tier 3",
            on = "2026-10-21")
    @RedWitness(verdict = "written as a byte",
            member = "SatelliteMicrowaveEnergy#writeToNBT",
            at = "nbt.setByte(\"teir\", teir);",
            replacedBy = "",
            fails = "INV-SAT-04: the tier must be written",
            on = "2026-10-21")
    public void aMicrowaveSatelliteKeepsItsTierAcrossASave() {
        NBTTagCompound authored = new NBTTagCompound();
        authored.setByte("teir", (byte) 3);

        NBTTagCompound first = resaved(authored);
        assertTrue("INV-SAT-04: the tier must be written as a byte under 'teir'", first.hasKey("teir", NBT_BYTE));
        assertEquals("INV-SAT-04: tier 3 must survive a load and a save", 3, first.getByte("teir"));

        NBTTagCompound second = resaved(first);
        assertEquals("INV-SAT-04: tier 3 must survive a second load and save", 3, second.getByte("teir"));
    }

    private static NBTTagCompound resaved(NBTTagCompound save) {
        SatelliteMicrowaveEnergy satellite = new SatelliteMicrowaveEnergy();
        satellite.readFromNBT(save);
        NBTTagCompound out = new NBTTagCompound();
        satellite.writeToNBT(out);
        return out;
    }
}
