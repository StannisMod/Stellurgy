package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.propulsion.ContainmentDraw;
import dev.stannismod.stellurgy.api.propulsion.ContainmentEstimate;
import dev.stannismod.stellurgy.api.propulsion.EngineDesign;
import dev.stannismod.stellurgy.api.propulsion.EngineRegime;
import dev.stannismod.stellurgy.api.propulsion.NuclearThermal;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The laws of the energy-containment system, C32-2..C32-5, on the pure types they live in
 * ({@code api.propulsion.ContainmentEstimate}, {@code api.propulsion.ContainmentDraw},
 * {@code api.propulsion.EngineDesign}): every input here is a ratified design number stated as a
 * literal, and nothing reads a world.
 *
 * <p>What this does NOT see: the chamber scan and the wall's geometry (a world walk —
 * {@code block/PlasmaChamber}), the unit's runtime (FE intake, the ladder's chat and GUI rungs —
 * {@code affs/te/TileEntityContainmentUnit}), the torch's actuator pair and its wall gate
 * ({@code block/BlockPlasmaTorchMotor}), and the assembler's refusals. Those are booted-tier
 * observations the harness owes.</p>
 */
public class ContainmentLawsTest {

    /** The ratified reference chamber: 3x3x3 interior behind the throat, three tier-1 units in the wall. */
    private static final double A_FIELD = 54.0;
    private static final double V_INTERIOR = 27.0;
    private static final double C_COV = 18.0;
    private static final double W_CAP_BASE = 6_780_000.0;
    /** The NRL free-free coefficient and the wall's absorbed share, as the density cap is derived from them. */
    private static final double C_B = 1.69e-38;
    private static final double ABSORBED = 0.8;
    /** The torch's working point: 5e5 K, in the electronvolts the free-free law takes. */
    private static final double WORKING_POINT_EV = 5.0e5 * 8.617333262e-5;
    private static final double PROTON_MASS = 1.6726e-27;
    private static final double THROAT_AREA = 0.2;
    private static final double F_MAX = 4_905_000.0;

    private static ContainmentEstimate chamber(double... tierFactors) {
        return ContainmentEstimate.of(A_FIELD, V_INTERIOR, C_COV, W_CAP_BASE, tierFactors);
    }

    @Test
    @Pins("C32-2")
    @RedWitness(member = "ContainmentEstimate#coverageShortfallUnits", at = "- units", replacedBy = "",
            fails = "C32-2: two units on a 54 m2 wall are 1 unit short", on = "2026-12-20")
    public void coverageNamesTheUnitsShort() {
        assertEquals("C32-2: two units on a 54 m2 wall are 1 unit short", 1,
                chamber(1.0, 1.0).coverageShortfallUnits());
        assertFalse("C32-2: a wall two units short does not cover the chamber", chamber(1.0, 1.0).isCovered());

        assertEquals("C32-2: three units cover the 54 m2 reference wall", 0, chamber(1.0, 1.0, 1.0).coverageShortfallUnits());
        assertTrue("C32-2: three units cover the 54 m2 reference wall", chamber(1.0, 1.0, 1.0).isCovered());

        ContainmentEstimate smaller = ContainmentEstimate.of(18.0, 8.0, C_COV, W_CAP_BASE, 1.0);
        assertTrue("C32-2: a smaller chamber needs fewer units, not fewer per metre",
                smaller.isCovered());
        assertEquals("C32-2: an over-unit-ed wall is never short", 0,
                chamber(1.0, 1.0, 1.0, 1.0, 1.0).coverageShortfallUnits());
    }

    @Test
    @Pins("C32-2")
    @RedWitness(member = "ContainmentEstimate#wallCapacityWattsPerSquareMetre", at = "Math.min(weakest, factor)",
            replacedBy = "Math.max(weakest, factor)",
            fails = "C32-2: a wall's capacity is its WEAKEST unit's", on = "2026-12-20")
    public void weakestUnitPricesTheWholeWall() {
        assertEquals("C32-2: a wall's capacity is its WEAKEST unit's", W_CAP_BASE,
                chamber(1.0, 1.5, 1.0).wallCapacityWattsPerSquareMetre(), 1.0e-6);
        assertEquals("C32-2: an all-upgraded wall holds proportionally more", 1.5 * W_CAP_BASE,
                chamber(1.5, 1.5).wallCapacityWattsPerSquareMetre(), 1.0e-6);
        assertEquals("C32-2: no units, no wall", 0.0, chamber().wallCapacityWattsPerSquareMetre(), 0.0);
    }

    @Test
    @Pins("C32-3")
    @RedWitness(member = "ContainmentEstimate#maxDensityPerCubicMetre", at = "Math.sqrt(electronVolts)",
            replacedBy = "1.0D",
            fails = "C32-3: the reference chamber holds 1.236e22 m^-3 at 5e5 K", on = "2026-12-20")
    public void theDensityCapFallsAsTheWorkingPointRises() {
        double atWorkingPoint = chamber(1.0, 1.0, 1.0)
                .maxDensityPerCubicMetre(WORKING_POINT_EV, ABSORBED, C_B);
        assertEquals("C32-3: the reference chamber holds 1.236e22 m^-3 at 5e5 K", 1.236e22,
                atWorkingPoint, 0.002e22);

        double hotter = chamber(1.0, 1.0, 1.0).maxDensityPerCubicMetre(100.0, ABSORBED, C_B);
        assertTrue("C32-3: no plasma gets cheaper to hold by being hotter", hotter < atWorkingPoint);
        assertEquals("C32-3: the cap follows the quarter-power law n ~ T^-1/4",
                atWorkingPoint * Math.pow(WORKING_POINT_EV / 100.0, 0.25), hotter, 1.0e-6 * hotter);

        assertEquals("C32-3: no units, no plasma to hold", 0.0,
                chamber().maxDensityPerCubicMetre(WORKING_POINT_EV, ABSORBED, C_B), 0.0);
    }

    @Test
    @Pins("C32-3")
    @RedWitness(member = "EngineDesign#containmentCappedDivertor", at = "flows.add(Math.max(0, cruiseMaxMassFlow))",
            replacedBy = "flows.add(Math.max(0, maxThrust / cruiseExhaustVelocity))",
            fails = "C32-3: the cruise regime's flow is the chamber's cap, not F_max / v_e", on = "2026-12-20")
    public void theFlowLegIsTheDensityCapNotTheStructure() {
        double nMax = chamber(1.0, 1.0, 1.0).maxDensityPerCubicMetre(WORKING_POINT_EV, ABSORBED, C_B);
        double vCruise = NuclearThermal.exhaustVelocity(5.0e5, 2.016);
        double cruiseFlow = ContainmentEstimate.throatMassFlowCap(nMax, PROTON_MASS, THROAT_AREA, vCruise);
        assertEquals("C32-3: the throat passes n * m_p * A_t * v_e", 0.478, cruiseFlow, 0.001);

        EngineDesign design = EngineDesign.containmentCappedDivertor(F_MAX, 0.75, vCruise, vCruise / 4,
                8.92, cruiseFlow, cruiseFlow * 16);
        List<EngineRegime> regimes = design.builtRegimes();
        assertEquals("C32-3: two regimes, cruise and boost", 2, regimes.size());
        assertEquals("C32-3: the cruise regime's flow is the chamber's cap, not F_max / v_e",
                cruiseFlow, regimes.get(0).maxMassFlow(), 1.0e-12);
        assertEquals("C32-3: the boost regime throws the same plasma sixteen-fold diluted",
                cruiseFlow * 16, regimes.get(1).maxMassFlow(), 1.0e-12);

        assertTrue("C32-3: the structural identity would promise an order of magnitude more",
                regimes.get(0).maxMassFlow() * 10 < F_MAX / vCruise);

        EngineDesign chamberless = EngineDesign.containmentCappedDivertor(F_MAX, 0.75, vCruise, vCruise / 4,
                8.92, 0, 0);
        assertEquals("C32-3: a torch with no chamber gives nothing on any power", 0.0,
                chamberless.builtRegimes().get(0).thrust(1.0e9), 0.0);
    }

    @Test
    @Pins("C32-4")
    @RedWitness(member = "ContainmentDraw#recoveryPerTickPerUnit", at = "loadingFraction * recoveryPerUnit * tierFactor",
            replacedBy = "0.0D",
            fails = "C32-4: the rated point nets +1546 SE/tick", on = "2026-12-20")
    public void theDrawAtTheRatedAndFullLoadingPoints() {
        double maintenance = ContainmentDraw.maintenancePerTickPerUnit(A_FIELD, 3, 3.0);
        assertEquals("C32-4: the units split the whole surface's maintenance", 54.0, maintenance, 1.0e-9);

        double activation = ContainmentDraw.activationSe(
                ContainmentDraw.storeCapacity(500_000, 1.0), 0.5);
        assertEquals("C32-4: the wall raises at half the store", 250_000.0, activation, 1.0e-9);

        assertEquals("C32-4: the sustainable bound is (conversion - maintenance) / recovery",
                (16_000.0 - 54.0) / 24_000.0,
                ContainmentDraw.sustainableLoadingFraction(16_000.0, maintenance, 24_000.0, 1.0), 1.0e-12);

        assertEquals("C32-4: the rated point nets +1546 SE/tick", 1546.0,
                ContainmentDraw.netSePerTick(16_000.0, maintenance, 0.6, 24_000.0, 1.0), 1.0e-9);
        assertEquals("C32-4: full loading drains 8054 SE/tick", -8054.0,
                ContainmentDraw.netSePerTick(16_000.0, maintenance, 1.0, 24_000.0, 1.0), 1.0e-9);
        assertEquals("C32-4: the activation headroom buys 31.05 ticks of full overload",
                250_000.0 / 8054.0,
                ContainmentDraw.ticksOfHeadroom(250_000.0,
                        ContainmentDraw.netSePerTick(16_000.0, maintenance, 1.0, 24_000.0, 1.0)), 1.0e-9);
        assertTrue("C32-4: a refilling store has infinite headroom", Double.isInfinite(
                ContainmentDraw.ticksOfHeadroom(1.0, 1.0)));
    }

    @Test
    @Pins("C32-4")
    @RedWitness(member = "ContainmentDraw#storeCapacity", at = "storePerUnit * tierFactor",
            replacedBy = "storePerUnit",
            fails = "C32-4: a tier-2 unit's store holds twice a tier-1's", on = "2026-12-20")
    public void tierScalesCapacityAndRecoveryButNotMaintenance() {
        assertEquals("C32-4: a tier-2 unit's store holds twice a tier-1's", 1.0e6,
                ContainmentDraw.storeCapacity(500_000, 2.0), 1.0e-6);
        assertEquals("C32-4: a tier-2 unit converts twice as fast", 32_000.0,
                ContainmentDraw.conversionPerTick(16_000, 2.0), 1.0e-9);
        assertEquals("C32-4: a tier-2 unit re-coheres twice as hard at full loading", 48_000.0,
                ContainmentDraw.recoveryPerTickPerUnit(1.0, 24_000, 2.0), 1.0e-9);
        assertEquals("C32-4: the maintenance coefficient is tier-blind: the same wall costs the same",
                ContainmentDraw.maintenancePerTickPerUnit(A_FIELD, 3, 3.0),
                ContainmentDraw.maintenancePerTickPerUnit(A_FIELD, 3, 3.0), 0.0);
    }

    @Test
    @Pins("C32-5")
    @RedWitness(member = "ContainmentDraw#shouldHoldWall", at = "currentlyUp ? storeSe > 0 : storeSe >= activationSe",
            replacedBy = "storeSe >= activationSe",
            fails = "C32-5: a raised wall holds until the store is EMPTY", on = "2026-12-20")
    public void theWallHoldsUntilEmptyAndRaisesAtActivation() {
        assertTrue("C32-5: a raised wall holds until the store is EMPTY",
                ContainmentDraw.shouldHoldWall(1.0, 250_000.0, true));
        assertFalse("C32-5: an empty store drops a raised wall",
                ContainmentDraw.shouldHoldWall(0.0, 250_000.0, true));
        assertFalse("C32-5: a fallen wall does not re-raise one SE below activation",
                ContainmentDraw.shouldHoldWall(249_999.0, 250_000.0, false));
        assertTrue("C32-5: a fallen wall re-raises exactly at activation",
                ContainmentDraw.shouldHoldWall(250_000.0, 250_000.0, false));
    }

    @Test
    @Pins("C32-5")
    @RedWitness(member = "ContainmentDraw#isWarning", at = "return hot || draining;",
            replacedBy = "return hot;",
            fails = "C32-5: a low FALLING store warns", on = "2026-12-20")
    public void theWarningRungArguesAndNeverRefuses() {
        assertTrue("C32-5: loading past nine tenths of capacity warns",
                ContainmentDraw.isWarning(0.91, 0.9, 500_000.0, 500_000.0, 0.25, false));
        assertFalse("C32-5: loading under the bound does not",
                ContainmentDraw.isWarning(0.89, 0.9, 500_000.0, 500_000.0, 0.25, false));
        assertTrue("C32-5: a low FALLING store warns",
                ContainmentDraw.isWarning(0.5, 0.9, 100_000.0, 500_000.0, 0.25, true));
        assertFalse("C32-5: a low store that is refilling does not",
                ContainmentDraw.isWarning(0.5, 0.9, 100_000.0, 500_000.0, 0.25, false));
    }
}
