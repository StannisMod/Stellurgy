package dev.stannismod.stellurgy.test.unit;

import net.minecraftforge.energy.IEnergyStorage;

import org.junit.Test;

import dev.stannismod.stellurgy.libvulpes.cap.ForgePowerCapability;
import dev.stannismod.stellurgy.libvulpes.tile.energy.TileForgePowerOutput;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;

/**
 * An output plug asked how much energy could be taken from it answers without giving any up.
 *
 * <p>Asked through the Forge energy capability the plug hands out — the door the world pulls a
 * generator's power through — on the real plug tile, with its store charged the way its owner fills
 * it ({@code acceptEnergy}, the route the capability refuses) so the arithmetic is the only thing
 * under test. The direction halves — this door gives, and takes nothing back — are
 * {@code MachineEnergyBoundaryTest}'s; a consumer's door refuses extraction outright. Not seen: what
 * any particular cable does with the answer.</p>
 */
public class OutputPlugSimulateTest {

    /** What the plug's owner has filled it with; any amount above {@link #ASKED} does. */
    private static final int STORED = 1000;
    /** What the world asks for: less than is held, so the answer is the request itself. */
    private static final int ASKED = 400;

    @RedWitness(verdict = "a simulated extraction answers what it could take",
            member = "TilePlugBase#extractEnergy(int,boolean)",
            at = "return storage.extractEnergy(amt, simulate);",
            replacedBy = "return simulate ? 0 : storage.extractEnergy(amt, simulate);",
            fails = "a simulated extraction must still answer what it could take",
            on = "2026-12-12")
    @RedWitness(verdict = "a simulated extraction takes nothing",
            member = "TilePlugBase#extractEnergy(int,boolean)",
            at = "return storage.extractEnergy(amt, simulate);",
            replacedBy = "return storage.extractEnergy(amt, false);",
            fails = "a simulated extraction took the energy anyway",
            on = "2026-12-12")
    @RedWitness(verdict = "a real extraction answers what it takes",
            member = "TilePlugBase#extractEnergy(int,boolean)",
            at = "return storage.extractEnergy(amt, simulate);",
            replacedBy = "return simulate ? storage.extractEnergy(amt, true) : 0;",
            fails = "a real extraction must take what it answers",
            on = "2026-12-12")
    @RedWitness(verdict = "a real extraction leaves the rest",
            member = "TilePlugBase#extractEnergy(int,boolean)",
            at = "return storage.extractEnergy(amt, simulate);",
            replacedBy = "return storage.extractEnergy(amt, true);",
            fails = "a real extraction must leave the rest",
            on = "2026-12-12")
    @Pins("INV-LVP-38")
    @Test
    public void aSimulatedExtractionLeavesTheEnergyWhereItWas() {
        TileForgePowerOutput plug = new TileForgePowerOutput();
        requireArranged("the plug's owner must have filled it with " + STORED + " FE; its capacity is "
                        + plug.getMaxEnergyStored(),
                plug.acceptEnergy(STORED, false) == STORED);
        IEnergyStorage energy = new ForgePowerCapability(plug);

        assertEquals("a simulated extraction must still answer what it could take",
                ASKED, energy.extractEnergy(ASKED, true));
        assertEquals("a simulated extraction took the energy anyway",
                STORED, plug.getUniversalEnergyStored());
        assertEquals("a real extraction must take what it answers",
                ASKED, energy.extractEnergy(ASKED, false));
        assertEquals("a real extraction must leave the rest",
                STORED - ASKED, plug.getUniversalEnergyStored());
    }
}
