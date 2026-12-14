package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.propulsion.StationDeployedFuelBudget;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The station-deployed flight's fuel budget — MECH-RASM-03's fixed-climb {@code NOFUEL} gate, as a
 * pure law: whether a craft's propellant, spent at the drain law's rate, carries the constant
 * -acceleration climb to the distance the SD rocket switches to orbit at. The gate itself (the
 * assembler's verdict ladder) is the shell's; this pins the decision it asks for, which lives in
 * the pure module root and needs no Minecraft to answer.
 */
public class StationDeployedFuelBudgetTest {

    /**
     * The climb a propellant mass buys is the burn's length squared under the constant acceleration:
     * at 1 kg/tick, 200 kg burns 200 ticks and climbs 100 blocks (short of the 128-block switch),
     * while twice the propellant — 400 kg — burns twice as long and climbs FOUR times as far, 400
     * blocks, past the switch. Around the line itself, 226 kg climbs 127.69 blocks and still falls
     * short; 227 kg climbs 128.82 and crosses.
     */
    @Pins("MECH-RASM-03")
    @RedWitness(member = "StationDeployedFuelBudget#reachesSwitchDistance", at = "burnTicks * burnTicks",
            replacedBy = "burnTicks", fails = "400 kg at 1 kg/tick climbs 400 blocks, past the switch", on = "2026-12-14")
    @Test
    public void theClimbAPropellantBuysIsQuadraticSoDoublingItQuadruplesTheDistance() {
        assertFalse("200 kg at 1 kg/tick climbs 100 blocks, short of the 128-block switch",
                StationDeployedFuelBudget.reachesSwitchDistance(200, 1));
        assertTrue("400 kg at 1 kg/tick climbs 400 blocks, past the switch",
                StationDeployedFuelBudget.reachesSwitchDistance(400, 1));
        assertFalse("226 kg climbs 127.69 blocks, still short",
                StationDeployedFuelBudget.reachesSwitchDistance(226, 1));
        assertTrue("227 kg climbs 128.82 blocks and crosses",
                StationDeployedFuelBudget.reachesSwitchDistance(227, 1));
    }

    /**
     * A craft that ejects nothing is refused whatever its tanks hold: no burn means no climb, so the
     * gate says NOFUEL rather than dividing by zero and inventing an infinite climb for a rocket
     * whose engines give no rate at all.
     */
    @Pins("MECH-RASM-03")
    @RedWitness(member = "StationDeployedFuelBudget#reachesSwitchDistance", at = "!(ejectedKgPerTick > 0)",
            replacedBy = "Boolean.FALSE", fails = "a zero rate is no burn, whatever the tanks hold", on = "2026-12-14")
    @Test
    public void aCraftThatEjectsNothingIsRefusedWhateverItHolds() {
        assertFalse("a zero rate is no burn, whatever the tanks hold",
                StationDeployedFuelBudget.reachesSwitchDistance(1000, 0));
        assertFalse("a negative rate is no burn either",
                StationDeployedFuelBudget.reachesSwitchDistance(1000, -1));
        assertFalse("empty tanks change nothing",
                StationDeployedFuelBudget.reachesSwitchDistance(0, 0));
    }
}
