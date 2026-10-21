package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.RocketFlightMode;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The rocket's flight mode as its save and its network NBT carry it (rocket-entity, persistence and
 * wire): INV-RKT-17, the mode is written for EVERY mode — the default included — so a written mode is
 * never confused with a missing one, and it reads back as the mode that was written.
 *
 * <p>What it does NOT see: that {@code EntityRocket#writeNetworkableNBT} calls the writer unconditionally.
 * The rocket's constructor reads its {@code World} and the mod's dimension manager, so no fast test can
 * build one; that half of the clause stays read, not pinned. The missing-key fallback is INV-RKT-04's,
 * not this class's.</p>
 */
public class RocketFlightModeWireTest {

    /**
     * INV-RKT-17: for every flight mode, the classic default included, the writer leaves a
     * {@code flightMode} string tag naming that mode, and the reader gives that mode back.
     */
    @Pins("INV-RKT-17")
    @RedWitness(verdict = "written for every mode", member = "RocketFlightMode#writeToNBT",
            at = "nbt.setString(NBT_KEY, (mode == null ? DEFAULT : mode).name());",
            replacedBy = "if (mode != DEFAULT) nbt.setString(NBT_KEY, mode.name());",
            fails = "INV-RKT-17: the mode must be written as a flightMode string", on = "2026-10-21")
    @RedWitness(verdict = "read back", member = "RocketFlightMode#readFromNBT", at = "if (m.name().equals(s)) return m;",
            replacedBy = "if (m.name().equals(s)) return DEFAULT;",
            fails = "INV-RKT-17: a written mode must read back as itself", on = "2026-10-21")
    @Test
    public void everyModeIsWrittenAndReadsBackAsItself() {
        for (RocketFlightMode mode : RocketFlightMode.values()) {
            NBTTagCompound nbt = new NBTTagCompound();

            RocketFlightMode.writeToNBT(nbt, mode);

            assertTrue("INV-RKT-17: the mode must be written as a flightMode string naming " + mode + ", got " + nbt,
                    nbt.hasKey("flightMode", Constants.NBT.TAG_STRING) && mode.name().equals(nbt.getString("flightMode")));
            assertEquals("INV-RKT-17: a written mode must read back as itself",
                    mode, RocketFlightMode.readFromNBT(nbt));
        }
    }
}
