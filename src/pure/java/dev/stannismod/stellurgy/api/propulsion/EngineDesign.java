package dev.stannismod.stellurgy.api.propulsion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What an engine block is BUILT as, before anything feeds it: its family, its structural thrust
 * limit, the fraction of its propellant's exhaust velocity its cycle reaches, its built-in bell and,
 * for a power-limited family, the share of the power that ends up in the jet (C10 STAT-30..32).
 *
 * <p>A chemical or nuclear-thermal design takes its exhaust velocity from the PROPELLANT
 * ({@link #regimeFor}); an electric or divertor design has its exhaust velocities fixed by the build
 * ({@link #builtRegimes}). In both, {@code ṁ_max = F_max / v_e}: an engine's rated thrust is what it
 * gives at full flow, so the propellant decides how much it eats for it — except a
 * {@link #containmentCappedDivertor}, whose flow the chamber's density cap fixes and whose
 * {@code F_max} is a ceiling the flow leg may never reach.</p>
 */
public final class EngineDesign {

    /** One standard atmosphere, Pa: the pressure a sea-level-to-vacuum thrust ratio was measured at. */
    public static final double STANDARD_ATMOSPHERE_PA = 101_325.0;

    private final EngineFamily family;
    private final double maxThrust;
    private final double cycleEfficiency;
    private final double jetEfficiency;
    private final double exitArea;
    private final List<Double> builtExhaustVelocities;
    /**
     * The mass flows the build fixes for {@link #builtExhaustVelocities()}, or {@code null} when they
     * follow the structural identity {@code ṁ_max = F_max / v_e}. A containment-capped design states
     * them; every other design derives them.
     */
    private final List<Double> builtMaxMassFlows;

    private EngineDesign(EngineFamily family, double maxThrust, double cycleEfficiency, double jetEfficiency,
                         double exitArea, List<Double> builtExhaustVelocities, List<Double> builtMaxMassFlows) {
        if (!(maxThrust >= 0) || !(cycleEfficiency > 0 && cycleEfficiency <= 1) || !(exitArea >= 0)) {
            throw new IllegalArgumentException("not a design: F_max=" + maxThrust + " cycle=" + cycleEfficiency
                    + " A_exit=" + exitArea);
        }
        if (builtMaxMassFlows != null && builtMaxMassFlows.size() != builtExhaustVelocities.size()) {
            throw new IllegalArgumentException("one mass flow per built exhaust velocity: "
                    + builtExhaustVelocities.size() + " velocities, " + builtMaxMassFlows.size() + " flows");
        }
        this.family = family;
        this.maxThrust = maxThrust;
        this.cycleEfficiency = cycleEfficiency;
        this.jetEfficiency = jetEfficiency;
        this.exitArea = exitArea;
        this.builtExhaustVelocities = Collections.unmodifiableList(new ArrayList<>(builtExhaustVelocities));
        this.builtMaxMassFlows = builtMaxMassFlows == null ? null
                : Collections.unmodifiableList(new ArrayList<>(builtMaxMassFlows));
    }

    /**
     * The exit area of a built-in bell that gives {@code seaLevelFraction} of its vacuum thrust at one
     * atmosphere: {@code A_exit = F_max·(1 − f_sl)/p₀}.
     */
    public static double bellExitArea(double maxThrust, double seaLevelFraction) {
        if (!(seaLevelFraction > 0 && seaLevelFraction <= 1)) {
            throw new IllegalArgumentException("a sea-level thrust fraction is in (0, 1]: " + seaLevelFraction);
        }
        return maxThrust * (1 - seaLevelFraction) / STANDARD_ATMOSPHERE_PA;
    }

    /** An engine whose energy is in its propellant. */
    public static EngineDesign chemical(double maxThrust, double cycleEfficiency, double seaLevelFraction) {
        return new EngineDesign(EngineFamily.CHEMICAL, maxThrust, cycleEfficiency, 1,
                bellExitArea(maxThrust, seaLevelFraction), Collections.<Double>emptyList(), null);
    }

    /** A nozzle a reactor feeds; its exhaust velocity comes from the core temperature and the working fluid. */
    public static EngineDesign nuclearThermal(double maxThrust, double jetEfficiency, double seaLevelFraction) {
        return new EngineDesign(EngineFamily.NUCLEAR_THERMAL, maxThrust, 1, jetEfficiency,
                bellExitArea(maxThrust, seaLevelFraction), Collections.<Double>emptyList(), null);
    }

    /** An electric thruster: one exhaust velocity, set by its accelerating voltage. */
    public static EngineDesign electric(double maxThrust, double jetEfficiency, double exhaustVelocity,
                                        double exitArea) {
        return new EngineDesign(EngineFamily.ELECTRIC, maxThrust, 1, jetEfficiency, exitArea,
                Collections.singletonList(exhaustVelocity), null);
    }

    /** A divertor: two regimes, at the two ends of its exhaust-velocity range (cruise high, boost low). */
    public static EngineDesign divertor(double maxThrust, double jetEfficiency, double cruiseExhaustVelocity,
                                        double boostExhaustVelocity, double exitArea) {
        List<Double> ends = new ArrayList<>();
        ends.add(cruiseExhaustVelocity);
        ends.add(boostExhaustVelocity);
        return new EngineDesign(EngineFamily.DIVERTOR, maxThrust, 1, jetEfficiency, exitArea, ends, null);
    }

    /**
     * A divertor whose mass flow its CONTAINMENT caps rather than its structure: the same two regimes
     * as {@link #divertor}, with each regime's {@code ṁ_max} stated by the caller — the chamber's
     * density cap times the throat area times that regime's exhaust velocity (C32). The structural
     * identity {@code ṁ_max = F_max / v_e} does not hold for this family: the plasma density the
     * chamber wall holds is the first leg, and {@code F_max} is a ceiling the flow leg may never
     * reach.
     *
     * @param cruiseMaxMassFlow kg/s the chamber's density allows through the throat at cruise
     * @param boostMaxMassFlow  kg/s at boost — the same plasma flow plus its diluent
     */
    public static EngineDesign containmentCappedDivertor(double maxThrust, double jetEfficiency,
                                                         double cruiseExhaustVelocity, double boostExhaustVelocity,
                                                         double exitArea, double cruiseMaxMassFlow,
                                                         double boostMaxMassFlow) {
        List<Double> ends = new ArrayList<>();
        ends.add(cruiseExhaustVelocity);
        ends.add(boostExhaustVelocity);
        List<Double> flows = new ArrayList<>();
        flows.add(Math.max(0, cruiseMaxMassFlow));
        flows.add(Math.max(0, boostMaxMassFlow));
        return new EngineDesign(EngineFamily.DIVERTOR, maxThrust, 1, jetEfficiency, exitArea, ends, flows);
    }

    public EngineFamily family() {
        return family;
    }

    /** N. */
    public double maxThrust() {
        return maxThrust;
    }

    /** The fraction of the propellant's exhaust velocity this cycle reaches. */
    public double cycleEfficiency() {
        return cycleEfficiency;
    }

    /** m². */
    public double exitArea() {
        return exitArea;
    }

    /** The jet's share of the power, for a power-limited family. */
    public double jetEfficiency() {
        return jetEfficiency;
    }

    /**
     * This design fed a propellant whose exhaust-velocity ceiling is {@code propellantExhaustVelocity}.
     * Refused for a design whose exhaust velocity the build fixes.
     */
    public EngineRegime regimeFor(double propellantExhaustVelocity) {
        if (!builtExhaustVelocities.isEmpty()) {
            throw new IllegalStateException(family + " takes its exhaust velocity from its build, not its propellant");
        }
        double ve = propellantExhaustVelocity * cycleEfficiency;
        return new EngineRegime(family.isPowerLimited(), ve, maxThrust / ve, maxThrust, jetEfficiency, exitArea);
    }

    /** The regimes the build fixes; empty for a design that takes its exhaust velocity from its propellant. */
    public List<EngineRegime> builtRegimes() {
        List<EngineRegime> out = new ArrayList<>();
        for (int i = 0; i < builtExhaustVelocities.size(); i++) {
            double ve = builtExhaustVelocities.get(i);
            double massFlow = builtMaxMassFlows == null ? maxThrust / ve : builtMaxMassFlows.get(i);
            out.add(new EngineRegime(family.isPowerLimited(), ve, massFlow, maxThrust, jetEfficiency, exitArea));
        }
        return out;
    }
}
