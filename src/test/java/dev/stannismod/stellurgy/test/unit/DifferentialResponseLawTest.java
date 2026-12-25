package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.environment.ApparatusMass;
import dev.stannismod.stellurgy.environment.CompanionPosition;
import dev.stannismod.stellurgy.environment.ControlConfiguration;
import dev.stannismod.stellurgy.environment.CoefficientIdentification;
import dev.stannismod.stellurgy.environment.DifferentialReading;
import dev.stannismod.stellurgy.environment.DifferentialResponse;
import dev.stannismod.stellurgy.environment.EngineeredCoil;
import dev.stannismod.stellurgy.environment.EnvironmentSampler;
import dev.stannismod.stellurgy.environment.GradiometerNoise;
import dev.stannismod.stellurgy.environment.GravityCompanion;
import dev.stannismod.stellurgy.environment.GravityFamily;
import dev.stannismod.stellurgy.environment.LocalEnvironment;
import dev.stannismod.stellurgy.environment.LocalGravity;
import dev.stannismod.stellurgy.environment.Magnetotail;
import dev.stannismod.stellurgy.environment.MagnetotailDerivation;
import dev.stannismod.stellurgy.environment.PlanetEnvironment;
import dev.stannismod.stellurgy.environment.PlanetaryDipole;
import dev.stannismod.stellurgy.environment.VacuumCalibration;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The differential-response law (`environment`): the reading y = A_g X_g + A_e X_e over the
 * environment providers, the calibration it reads, the controls that isolate its terms, the
 * engineered coil it reads through the retarded operator, and the identifiability verdicts a
 * record series earns — MECH-ENV-15..18, INV-ENV-09..11, and the differential contract's
 * DIFF-1..10.
 *
 * <p>Every site is built by this test from physical inputs it states: the DE440 Earth–Moon pair
 * where the law is about the saddle, a hand-built Earth dipole with its derived tail where it is
 * about the sheet, and a stated laboratory where it is about the engineered source. The
 * expectation chains are this test's own arithmetic — closed forms, the Harris profile, the
 * Green function — so a law that drifted from them would miss however self-consistent it
 * stayed.</p>
 */
public class DifferentialResponseLawTest {

    /** µ₀, T·m/A. */
    private static final double MU0 = 4d * Math.PI * 1e-7d;
    /** Newton's G, m³/kg/s² — the value the matter systematic states. */
    private static final double G = 6.674e-11d;
    /** Earth's mean radius, m. */
    private static final double EARTH_RADIUS_M = 6.371e6d;
    /** One game day, ticks; the environment chain's clock, 3.6 s per tick. */
    private static final long DAY_TICKS = 24_000L;
    private static final double SECONDS_PER_TICK = 3.6d;

    /** DE440: Earth's and Luna's gravitational parameters and mean separation — the checkpoint. */
    private static final double MU_EARTH_DE440 = 398600.435507e9d;
    private static final double MU_LUNA_DE440 = 4902.800118e9d;
    private static final double EARTH_LUNA_SEPARATION_M = 384400e3d;
    /** The checkpoint's force-zero distance and its axial tidal component, m and s⁻². */
    private static final double SADDLE_X_M = 346024.0217733759e3d;
    private static final double SADDLE_T_XX = 1.9274047983097447e-10d;
    /** The curvature of K = ‖T‖² at the force-zero, s⁻⁴ m⁻² — X_g's closed-form value there. */
    private static final double SADDLE_K_SECOND = 1.3569254378887188e-33d;

    /** The hand-built Earth dipole's moment, A·m², and the derived tail's nose anchor, m. */
    private static final double DIPOLE_MOMENT = 7.72e22d;
    private static final double NOSE_M = 9.44343186116869d * EARTH_RADIUS_M;

    /** The universe calibration's own anchor literals, quoted here so the round trip has an
     *  independent side: Ψ* and ε* as stated, the amplitudes as stated. */
    private static final double PSI_STAR = 5.413707960950529e13d;
    private static final double EPSILON_STAR = 85.94366926962348d;
    private static final double A_G = 7.4e20d;
    private static final double A_E = 1.9e17d;

    /** The reference laboratory coil: half-metre radius, the closure statement's energy budget. */
    private static final double COIL_RADIUS_M = 0.5d;
    private static final double COIL_ENERGY_BUDGET_J = 3.98e5d;

    /** The one-hour noise floor, s⁻². */
    private static final double FLOOR_1H = GradiometerNoise.ASD_S2_PER_SQRT_HZ
            / Math.sqrt(GradiometerNoise.REFERENCE_WINDOW_S);

    // ---- fixtures ---------------------------------------------------------------------------------

    /** The DE440 Earth–Luna chain: Earth at the origin, Luna fixed on +x. */
    private static GravityFamily earthLunaFamily() {
        return GravityFamily.of(MU_EARTH_DE440, Collections.singletonList(GravityCompanion.fixed(
                MU_LUNA_DE440, new Vector3d(EARTH_LUNA_SEPARATION_M, 0d, 0d))));
    }

    /** A star fixed one AU out along +x — the tail runs anti-sunward down −x. */
    private static CompanionPosition starOneAuAlongX() {
        Vector3d where = new Vector3d(1.496e11d, 0d, 0d);
        return tick -> new Vector3d(where);
    }

    /** The environment of a family with no field and no tail. */
    private static PlanetEnvironment gravityOnly(GravityFamily family) {
        return PlanetEnvironment.of(Optional.empty(), Optional.of(family), Optional.empty(),
                DAY_TICKS, 0d);
    }

    /**
     * The sheet fixture: a hand-built Earth dipole (axis up, no offset) with its derived tail and
     * the DE440 family — the site the law's electromagnetic term is anchored on, with the gravity
     * member the reading needs.
     */
    private static PlanetEnvironment sheetEnvironment() {
        PlanetaryDipole dipole = PlanetaryDipole.of(DIPOLE_MOMENT, new Vector3d(0d, 0d, 1d),
                new Vector3d(), EARTH_RADIUS_M, 0d, 2e-9d);
        Optional<Magnetotail> tail = MagnetotailDerivation.derive(dipole, starOneAuAlongX(), 1L, 0d, 3.6d);
        assertTrue("arrangement: the dipole rises above its surface", tail.isPresent());
        return PlanetEnvironment.of(Optional.of(dipole), Optional.of(earthLunaFamily()),
                Optional.of(tail.get()), DAY_TICKS, 0d);
    }

    /** The law over the universe calibration and the environment chain's clock. */
    private static DifferentialResponse universeLaw(ApparatusMass... apparatus) {
        return DifferentialResponse.of(VacuumCalibration.UNIVERSE, SECONDS_PER_TICK, apparatus);
    }

    /** The lobe field the derivation's own law gives this dipole's tail, T. */
    private static double lobeFieldT() {
        return 0.22d * 2d * 1e-7d * DIPOLE_MOMENT / (NOSE_M * NOSE_M * NOSE_M);
    }

    // ---- DIFF-1, MECH-ENV-15, MECH-ENV-17: the law's arithmetic at its two anchor sites ----------

    /**
     * DIFF-1, MECH-ENV-15, MECH-ENV-17: at the checkpoint saddle the reading is the law's own
     * arithmetic over the closed forms. X_g is the negative second difference of K = ‖T‖² at the
     * 10 km step (whose discretisation the checkpoint pins at 4e-7 of the value); X_e is zero —
     * the chain reports no field there; y is exactly A_g X_g + A_e X_e, three times the one-hour
     * floor; the nonlocal ratio is ℓ over the K-curvature scale; nothing evolves between the
     * ticks, so the temporal ratio is zero. On a chain whose companion moves, the temporal ratio
     * is τ over the K-evolution time the next tick reveals — this test's own |ΔK|/K.
     *
     * <p>Fails if production flips the sign of the second difference — the projection the whole
     * reading is.</p>
     */
    @Pins({"DIFF-1", "MECH-ENV-15", "MECH-ENV-17"})
    @RedWitness(member = "DifferentialResponse#reading(EnvironmentSampler,Vector3dc,long,Vector3dc,double,ControlConfiguration)",
            at = "double xG = -(kPlus - 2d * kAt + kMinus) / (stepM * stepM);",
            replacedBy = "double xG = (kPlus - 2d * kAt + kMinus) / (stepM * stepM);",
            fails = "DIFF-1: the saddle's X_g is the closed form's", on = "2026-12-21")
    @Test
    public void theSaddleReadingIsTheLawsArithmeticOverItsAnchors() {
        PlanetEnvironment env = gravityOnly(earthLunaFamily());
        Vector3d saddle = new Vector3d(SADDLE_X_M, 0d, 0d);
        DifferentialReading reading = universeLaw().reading(env::sample, saddle, 0L,
                new Vector3d(1d, 0d, 0d), 10e3d, ControlConfiguration.NOMINAL);

        assertEquals("DIFF-1: the saddle's X_g is the closed form's", -SADDLE_K_SECOND,
                reading.xGS4PerM2(), SADDLE_K_SECOND * 1e-5d);
        assertEquals("DIFF-1: no field member, no electromagnetic channel", 0d,
                reading.xET2PerM2(), 0d);
        assertEquals("DIFF-1: y is the law's own combination of its channels",
                VacuumCalibration.UNIVERSE.aGM2S2() * reading.xGS4PerM2()
                        + VacuumCalibration.UNIVERSE.aEM2S2T2() * reading.xET2PerM2(),
                reading.yPhiS2(), Math.abs(reading.yPhiS2()) * 1e-12d + 1e-30d);
        assertEquals("DIFF-1: y is A_g times the closed form's X_g",
                -A_G * SADDLE_K_SECOND, reading.yPhiS2(), A_G * SADDLE_K_SECOND * 1e-5d);
        assertTrue("MECH-ENV-17: the saddle's signal is three times the one-hour floor ("
                + Math.abs(reading.yPhiS2()) / FLOOR_1H + ")", Math.abs(reading.yPhiS2()) > 3d * FLOOR_1H);

        // The K-curvature scale from the closed forms: ‖T‖² = 1.5 T_xx² about the saddle.
        double curvatureScale = Math.sqrt(1.5d * SADDLE_T_XX * SADDLE_T_XX / SADDLE_K_SECOND);
        assertEquals("DIFF-1: the nonlocal ratio is ℓ over the K-curvature scale",
                VacuumCalibration.UNIVERSE.ellM() / curvatureScale, reading.nonlocalRatio(),
                VacuumCalibration.UNIVERSE.ellM() / curvatureScale * 1e-4d);
        assertEquals("DIFF-1: a static chain gives no temporal ratio", 0d, reading.temporalRatio(), 0d);
        assertEquals("DIFF-1: no masses stated, no matter systematic", 0d,
                reading.matterSystematicS2(), 0d);

        // A chain whose companion recedes: the temporal ratio reads the K-evolution the next
        // tick reveals — the test's own |ΔK|/K at the same point.
        GravityFamily receding = GravityFamily.of(MU_EARTH_DE440, Collections.singletonList(
                GravityCompanion.of(MU_LUNA_DE440, tick -> new Vector3d(
                        EARTH_LUNA_SEPARATION_M + 500d * SECONDS_PER_TICK * tick, 0d, 0d))));
        PlanetEnvironment moving = gravityOnly(receding);
        DifferentialReading evolving = universeLaw().reading(moving::sample, saddle, 0L,
                new Vector3d(1d, 0d, 0d), 10e3d, ControlConfiguration.NOMINAL);
        double k0 = kOf(receding, saddle, 0L);
        double k1 = kOf(receding, saddle, 1L);
        assertTrue("arrangement: the receding companion's K evolves between the ticks", k1 != k0);
        assertEquals("DIFF-1: the temporal ratio is τ over the K-evolution time", Math.abs(k1 - k0) / k0,
                evolving.temporalRatio(), Math.abs(k1 - k0) / k0 * 1e-9d);
    }

    /** K = ‖T‖² at {@code p} at {@code tick} on {@code chain}, this test's own read. */
    private static double kOf(GravityFamily chain, Vector3dc p, long tick) {
        LocalGravity here = chain.at(p, tick);
        double gradient = here.tidalGradientMagnitude();
        return gradient * gradient;
    }

    /**
     * DIFF-1, MECH-ENV-15, MECH-ENV-17: at the home tail's sheet centre the electromagnetic term
     * sits inside the instrument window. The reading along the sheet normal: X_e is the negative
     * second difference of the TOTAL field's square through the sheet — the Harris lobe field
     * along the tail axis plus the dipole's own field there, whose transverse part opposes the
     * lobe field at z &gt; 0 (a cross term worth 11 % of the curvature); y is the law's own
     * combination of its channels, the electromagnetic part about 2.7 times the floor; the
     * nonlocal ratio is ℓ over the sheet half-thickness; the temporal ratio is τ over the tail's
     * stated hour of events.
     *
     * <p>Fails if production stops reading the Maxwell scalar as the field's square — the term
     * the whole electromagnetic channel is.</p>
     */
    @Pins({"DIFF-1", "MECH-ENV-15", "MECH-ENV-17"})
    @RedWitness(member = "DifferentialResponse#maxwellI",
            at = "return field.isPresent() ? field.get().lengthSquared() : 0d;",
            replacedBy = "return field.isPresent() ? 4d * field.get().lengthSquared() : 0d;",
            fails = "DIFF-1: the sheet's X_e is the total field's closed form", on = "2026-12-21")
    @Test
    public void theSheetsReadingSitsInsideTheInstrumentWindow() {
        PlanetEnvironment env = sheetEnvironment();
        double halfThickness = 0.16d * NOSE_M;
        DifferentialReading reading = universeLaw().reading(env::sample,
                new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0d), 0L, new Vector3d(0d, 0d, 1d),
                10e3d, ControlConfiguration.NOMINAL);

        // The total field's closed form at the sheet, this test's own arithmetic: the tail's
        // lobe field along the tail axis and the dipole's transverse part oppose at z > 0, and
        // the dipole's axial part carries |B|² at this distance from the planet.
        double lobe = lobeFieldT();
        double muTerm = 1e-7d * DIPOLE_MOMENT;
        double x0 = 20d * EARTH_RADIUS_M;
        double h = 10e3d;
        double r5 = Math.pow(x0 * x0 + h * h, 2.5d);
        double bXAtH = lobe * Math.tanh(h / halfThickness) - muTerm * 3d * x0 * h / r5;
        double bZAtH = muTerm * (2d * h * h - x0 * x0) / r5;
        double bZAt0 = -muTerm / (x0 * x0 * x0);
        double expectedXE = -(2d * (bXAtH * bXAtH + bZAtH * bZAtH) - 2d * bZAt0 * bZAt0)
                / (h * h);
        assertEquals("DIFF-1: the sheet's X_e is the total field's closed form", expectedXE,
                reading.xET2PerM2(), Math.abs(expectedXE) * 1e-9d);
        assertEquals("DIFF-1: y is the law's own combination of its channels",
                A_G * reading.xGS4PerM2() + A_E * reading.xET2PerM2(), reading.yPhiS2(),
                Math.abs(reading.yPhiS2()) * 1e-12d + 1e-30d);
        assertTrue("MECH-ENV-17: the sheet's signal is about 2.7 times the one-hour floor ("
                + Math.abs(A_E * expectedXE) / FLOOR_1H + ")",
                Math.abs(A_E * expectedXE) > 2.5d * FLOOR_1H);

        assertEquals("DIFF-1: the nonlocal ratio is ℓ over the sheet half-thickness",
                VacuumCalibration.UNIVERSE.ellM() / halfThickness, reading.nonlocalRatio(),
                VacuumCalibration.UNIVERSE.ellM() / halfThickness * 1e-3d);
        assertEquals("DIFF-1: the temporal ratio is τ over the tail's stated event duration",
                SECONDS_PER_TICK / 3600d, reading.temporalRatio(), 1e-12d);
    }

    // ---- DIFF-7, MECH-ENV-15: the controls --------------------------------------------------------

    /**
     * DIFF-7, MECH-ENV-15: field-off isolates the electromagnetic term exactly. At the sheet
     * centre, y(NOMINAL) − y(FIELD_OFF) is A_e X_e to the last bit — the nulling removes the
     * electromagnetic source and nothing else, X_e itself going to zero and X_g untouched. At the
     * saddle, where the chain reports no field at all, the control changes nothing.
     *
     * <p>Fails if the field-off branch stops nulling the electromagnetic source — the control's
     * whole meaning.</p>
     */
    @Pins({"DIFF-7", "MECH-ENV-15"})
    @RedWitness(member = "DifferentialResponse#maxwellI",
            at = "if (control == ControlConfiguration.FIELD_OFF) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "DIFF-7: under field-off the electromagnetic channel is zero", on = "2026-12-21")
    @Test
    public void fieldOffIsolatesTheElectromagneticTermExactly() {
        PlanetEnvironment env = sheetEnvironment();
        Vector3dc at = new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0d);
        Vector3dc n = new Vector3d(0d, 0d, 1d);
        DifferentialReading nominal = universeLaw().reading(env::sample, at, 0L, n, 10e3d,
                ControlConfiguration.NOMINAL);
        DifferentialReading nulled = universeLaw().reading(env::sample, at, 0L, n, 10e3d,
                ControlConfiguration.FIELD_OFF);

        assertEquals("DIFF-7: under field-off the electromagnetic channel is zero", 0d,
                nulled.xET2PerM2(), 0d);
        assertEquals("DIFF-7: field-off touches nothing else", nominal.xGS4PerM2(),
                nulled.xGS4PerM2(), 0d);
        assertEquals("DIFF-7: field-off isolates the electromagnetic term exactly",
                VacuumCalibration.UNIVERSE.aEM2S2T2() * nominal.xET2PerM2(),
                nominal.yPhiS2() - nulled.yPhiS2(),
                Math.abs(nominal.yPhiS2()) * 1e-12d);

        PlanetEnvironment quiet = gravityOnly(earthLunaFamily());
        Vector3dc saddle = new Vector3d(SADDLE_X_M, 0d, 0d);
        Vector3dc x = new Vector3d(1d, 0d, 0d);
        assertEquals("DIFF-7: where the chain reports no field, the control changes nothing",
                universeLaw().reading(quiet::sample, saddle, 0L, x, 10e3d, ControlConfiguration.NOMINAL).yPhiS2(),
                universeLaw().reading(quiet::sample, saddle, 0L, x, 10e3d, ControlConfiguration.FIELD_OFF).yPhiS2(),
                0d);
    }

    /**
     * INV-ENV-10, DIFF-7: the natural placements refuse the engineered-source controls — there is
     * no current to reverse and no load to dummy there, and the law says so rather than return a
     * nominal reading under a control's name.
     *
     * <p>Fails if the refusal goes away — a control that does nothing is a label, not a
     * control.</p>
     */
    @Pins({"INV-ENV-10", "DIFF-7"})
    @RedWitness(member = "DifferentialResponse#reading(EnvironmentSampler,Vector3dc,long,Vector3dc,double,ControlConfiguration)",
            at = "if (control == ControlConfiguration.REVERSED_CURRENT || control == ControlConfiguration.DUMMY_LOAD) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "INV-ENV-10: the natural placements refuse the engineered controls", on = "2026-12-21")
    @Test
    public void theNaturalPlacementsRefuseTheEngineeredControls() {
        PlanetEnvironment env = gravityOnly(earthLunaFamily());
        for (ControlConfiguration control : new ControlConfiguration[]{
                ControlConfiguration.REVERSED_CURRENT, ControlConfiguration.DUMMY_LOAD}) {
            try {
                universeLaw().reading(env::sample, new Vector3d(SADDLE_X_M, 0d, 0d), 0L,
                        new Vector3d(1d, 0d, 0d), 10e3d, control);
                fail("INV-ENV-10: the natural placements refuse the engineered controls ("
                        + control + ")");
            } catch (IllegalArgumentException expected) {
                assertTrue("INV-ENV-10: the refusal names what is missing (" + control + ")",
                        expected.getMessage().contains("no current to reverse"));
            }
        }
    }

    /**
     * INV-ENV-10, MECH-ENV-15: a sample without the gravity member has no reading to predict. A
     * body with a field and no named mass reports its field and no gravity; the law refuses the
     * reading — the gravitational channel of the observable is not a number there, and no
     * stand-in is returned in its place.
     *
     * <p>Fails if the gravity member starts answering a stand-in — the silent degradation this
     * invariant exists to forbid.</p>
     */
    @Pins({"INV-ENV-10", "MECH-ENV-15"})
    @RedWitness(member = "LocalEnvironment#gravity()",
            at = "return Optional.ofNullable(gravity);",
            replacedBy = "return Optional.of(LocalGravity.of(new Vector3d(), new org.joml.Matrix3d()));",
            fails = "arrangement: the chain named no mass", on = "2026-12-21")
    @Test
    public void aSampleWithoutTheGravityMemberHasNoReadingToPredict() {
        PlanetaryDipole dipole = PlanetaryDipole.of(DIPOLE_MOMENT, new Vector3d(0d, 0d, 1d),
                new Vector3d(), EARTH_RADIUS_M, 0d, 2e-9d);
        PlanetEnvironment magnetOnly = PlanetEnvironment.of(Optional.of(dipole), Optional.empty(),
                Optional.empty(), DAY_TICKS, 0d);
        Vector3dc at = new Vector3d(2d * EARTH_RADIUS_M, 0d, 0d);
        LocalEnvironment here = magnetOnly.sample(at, 0L);
        assertTrue("arrangement: the body reports its field", here.magneticField().isPresent());
        assertTrue("arrangement: the chain named no mass", !here.gravity().isPresent());
        try {
            universeLaw().reading(magnetOnly::sample, at, 0L, new Vector3d(1d, 0d, 0d), 10e3d,
                    ControlConfiguration.NOMINAL);
            fail("INV-ENV-10: a sample without the gravity member has no reading to predict");
        } catch (IllegalArgumentException expected) {
            assertTrue("INV-ENV-10: the refusal names the member it needed",
                    expected.getMessage().contains("gravity member"));
        }
    }

    /**
     * DIFF-6, MECH-ENV-15: the apparatus masses are the reading's matter systematic — the
     * classical tidal projection Σ G m (3(n·d̂)²−1)/d³ along the reading axis, separate from y and
     * unchanged by it. A kilogram one metre out on the axis contributes 2G = 1.33e-10 s⁻²; the
     * same kilogram transverse contributes −G; and a millimetre of axial motion changes the axial
     * term by 2G(1 − 1/1.001³) = 3.99e-13 s⁻² — the one-hour floor itself, which is why the
     * reduction subtracts the systematic before it reads anything.
     *
     * <p>Fails if the projection loses its factor of three — the tidal form the systematic
     * is.</p>
     */
    @Pins({"DIFF-6", "MECH-ENV-15"})
    @RedWitness(member = "DifferentialResponse#matterSystematic",
            at = "sum += mass.massKg() * (3d * nDotDHat * nDotDHat - 1d) / (d * d * d);",
            replacedBy = "sum += mass.massKg() * (nDotDHat * nDotDHat - 1d) / (d * d * d);",
            fails = "DIFF-6: the axial systematic is 2G", on = "2026-12-21")
    @Test
    public void theApparatusMassesAreTheReadingsSystematic() {
        PlanetEnvironment env = gravityOnly(earthLunaFamily());
        Vector3dc saddle = new Vector3d(SADDLE_X_M, 0d, 0d);
        Vector3dc x = new Vector3d(1d, 0d, 0d);
        DifferentialReading bare = universeLaw().reading(env::sample, saddle, 0L, x, 10e3d,
                ControlConfiguration.NOMINAL);

        DifferentialReading axial = DifferentialResponse.of(VacuumCalibration.UNIVERSE,
                SECONDS_PER_TICK, ApparatusMass.of(1d, new Vector3d(1d, 0d, 0d)))
                .reading(env::sample, saddle, 0L, x, 10e3d, ControlConfiguration.NOMINAL);
        assertEquals("DIFF-6: the axial systematic is 2G", 2d * G, axial.matterSystematicS2(),
                2d * G * 1e-12d);
        assertEquals("DIFF-6: the masses are not part of y", bare.yPhiS2(), axial.yPhiS2(), 0d);

        DifferentialReading transverse = DifferentialResponse.of(VacuumCalibration.UNIVERSE,
                SECONDS_PER_TICK, ApparatusMass.of(1d, new Vector3d(0d, 1d, 0d)))
                .reading(env::sample, saddle, 0L, x, 10e3d, ControlConfiguration.NOMINAL);
        assertEquals("DIFF-6: the transverse systematic is −G", -G, transverse.matterSystematicS2(),
                G * 1e-12d);

        DifferentialReading aMillimetreOut = DifferentialResponse.of(VacuumCalibration.UNIVERSE,
                SECONDS_PER_TICK, ApparatusMass.of(1d, new Vector3d(1.001d, 0d, 0d)))
                .reading(env::sample, saddle, 0L, x, 10e3d, ControlConfiguration.NOMINAL);
        double change = Math.abs(aMillimetreOut.matterSystematicS2() - axial.matterSystematicS2());
        assertEquals("DIFF-6: a millimetre of axial motion changes the term by 2G(1 − 1/1.001³)",
                2d * G * (1d - 1d / Math.pow(1.001d, 3d)), change,
                2d * G * (1d - 1d / Math.pow(1.001d, 3d)) * 1e-9d);
        assertTrue("DIFF-6: that change is the one-hour floor's own scale (" + change + " s⁻²)",
                change > FLOOR_1H);
    }

    // ---- DIFF-4, MECH-ENV-17: the calibration ------------------------------------------------------

    /**
     * DIFF-4, MECH-ENV-17: the universe calibration's anchors round-trip. τ is the environment
     * chain's tick; c_phi = ℓ/τ closes on the baseline hyperdrive speed — c_phi·τ = 1e6 m to
     * 1e-9, the one-field-constant obligation; δ = 1/6 gives m = 3 and a = 7; the fold pair
     * (q₋, J₊) is (0.2828707, 0.3790378); the homogeneous fold field is the 6 mT anchor Ψ* was
     * fixed from; the screening length is ℓ/√3; Ψ*∕c² is a weak-field 6.0e-4 and Ψ*∕ε* is
     * 6.30e11 m³/kg — the matter-source ratio whose domain the calibration states; the couplings
     * are m A/Ψ* from the anchor literals; and the adiabatic root solves W′(q) = J where the
     * branch exists and refuses past the fold.
     *
     * <p>Fails if the fold field stops being the anchor Ψ* was fixed from — the calibration's
     * one closure obligation.</p>
     */
    @Pins({"DIFF-4", "MECH-ENV-17"})
    @RedWitness(member = "VacuumCalibration#homogeneousFoldFieldT",
            at = "return Math.sqrt(foldSourceJ() * psiStarM2PerS2"
                    + "\n                / (linearResponseRate() * aEM2S2T2));",
            replacedBy = "return Math.sqrt(foldSourceJ() * psiStarM2PerS2"
                    + "\n                / (2d * linearResponseRate() * aEM2S2T2));",
            fails = "MECH-ENV-17: the homogeneous fold field is the 6 mT anchor", on = "2026-12-21")
    @Test
    public void theCalibrationAnchorsRoundTrip() {
        VacuumCalibration u = VacuumCalibration.UNIVERSE;
        assertEquals("MECH-ENV-17: τ is the environment chain's tick", 3.6d, u.tauS(), 0d);
        assertEquals("MECH-ENV-17: ℓ is one megametre", 1e6d, u.ellM(), 0d);
        assertEquals("MECH-ENV-17: c_phi·τ closes on the hyperdrive baseline to 1e-9", 1e6d,
                u.cPhiMPerS() * u.tauS(), 1e-9d);
        assertEquals("MECH-ENV-17: γ is a twentieth", 0.05d, u.gamma(), 0d);
        assertEquals("MECH-ENV-17: δ = 1/6 gives m = 3", 3d, u.linearResponseRate(), 0d);
        assertEquals("MECH-ENV-17: δ = 1/6 gives a = 7", 7d, u.quadraticResponseRate(), 0d);
        assertEquals("MECH-ENV-17: the ground fold amplitude", (7d - Math.sqrt(13d)) / 12d,
                u.qFold(), u.qFold() * 1e-12d);
        assertEquals("MECH-ENV-17: the fold source", 0.3790378d, u.foldSourceJ(),
                u.foldSourceJ() * 1e-6d);
        assertEquals("MECH-ENV-17: the homogeneous fold field is the 6 mT anchor", 6e-3d,
                u.homogeneousFoldFieldT(), u.homogeneousFoldFieldT() * 1e-6d);
        assertEquals("MECH-ENV-17: the screening length is ℓ/√3", 1e6d / Math.sqrt(3d),
                u.screeningLengthM(), u.screeningLengthM() * 1e-12d);
        assertEquals("MECH-ENV-17: Ψ*∕c² is a weak-field 6.0e-4", 6.02e-4d,
                u.psiStarM2PerS2() / (2.99792458e8d * 2.99792458e8d), 6.02e-4d * 2e-2d);
        assertEquals("MECH-ENV-17: Ψ*∕ε* is the matter-source ratio", 6.30e11d,
                u.psiStarM2PerS2() / u.epsilonStarJPerM3(), 6.30e11d * 1e-2d);
        assertEquals("MECH-ENV-17: s_e is m A_e/Ψ* from the anchor literals",
                3d * A_E / PSI_STAR, u.emSourceCouplingPerT2(), u.emSourceCouplingPerT2() * 1e-12d);
        assertEquals("MECH-ENV-17: s_g is m A_g/Ψ* from the anchor literals",
                3d * A_G / PSI_STAR, u.tidalSourceCouplingS4(), u.tidalSourceCouplingS4() * 1e-12d);

        for (double fraction : new double[]{0.1d, 0.5d, 0.9d}) {
            double drive = fraction * u.foldSourceJ();
            assertEquals("MECH-ENV-17: the adiabatic root solves W′(q) = J at " + fraction
                    + " of the fold", drive, u.dPotentialW(u.groundBranchQ(drive)),
                    drive * 1e-9d);
        }
        for (double past : new double[]{u.foldSourceJ(), 2d * u.foldSourceJ(), -1d}) {
            try {
                u.groundBranchQ(past);
                fail("MECH-ENV-17: past the fold the ground branch is refused (" + past + ")");
            } catch (IllegalArgumentException expected) {
                assertTrue("MECH-ENV-17: the refusal names the fold",
                        expected.getMessage().contains("fold"));
            }
        }
    }

    // ---- DIFF-5, MECH-ENV-17: the weak-scale degeneracy --------------------------------------------

    /**
     * DIFF-5, MECH-ENV-17: the weak-scale degeneracy is exact until nonlinearity breaks it.
     * Scaling (Ψ*, ε*) by h leaves every linear reading unchanged — the saddle's and the sheet's
     * are byte-identical under h = 2 — while the homogeneous fold field scales by √h. An
     * engineered coil read under h = 1, 2, 4 gives readings whose differences follow the 1/h law
     * of the nonlinear correction to the double-precision differencing floor: the correction is
     * 7e-9 of the reading it is carved from, so differencing floors at ε|y| per path step and
     * the measured deviation is ~5e-6 of the difference; the law itself is
     * y(h) = y_linear + y_nonlinear/h, so y(1) − y(2) = 2(y(2) − y(4)). The degeneracy is real,
     * more weak records never break it, and the nonlinear measurement does.
     *
     * <p>Fails if the coil's reading loses its nonlinear correction — the degeneracy would then
     * be unbreakable, which is a statement about the physics this law may not make.</p>
     */
    @Pins({"DIFF-5", "MECH-ENV-17"})
    @RedWitness(member = "DifferentialResponse#reading(EngineeredCoil,EnvironmentSampler,Vector3dc,Vector3dc,double,long,Vector3dc,double,double,ControlConfiguration)",
            at = "q[i] = qLinear * (1d + calibration.quadraticResponseRate()"
                    + "\n                    / calibration.linearResponseRate() * qInterior);",
            replacedBy = "q[i] = qLinear;",
            fails = "DIFF-5: the degeneracy breaks on the coil's nonlinearity", on = "2026-12-21")
    @Test
    public void theWeakScaleDegeneracyIsExactUntilNonlinearityBreaksIt() {
        VacuumCalibration[] family = new VacuumCalibration[]{
                VacuumCalibration.of(3.6d, 1e6d, 0.05d, 1d / 6d, A_G, A_E, PSI_STAR, EPSILON_STAR),
                VacuumCalibration.of(3.6d, 1e6d, 0.05d, 1d / 6d, A_G, A_E, 2d * PSI_STAR, 2d * EPSILON_STAR),
                VacuumCalibration.of(3.6d, 1e6d, 0.05d, 1d / 6d, A_G, A_E, 4d * PSI_STAR, 4d * EPSILON_STAR)};

        PlanetEnvironment saddleEnv = gravityOnly(earthLunaFamily());
        PlanetEnvironment sheetEnv = sheetEnvironment();
        for (int h = 1; h <= 2; h++) {
            double scale = Math.pow(2d, h);
            DifferentialResponse law = DifferentialResponse.of(family[h], SECONDS_PER_TICK);
            DifferentialResponse reference = DifferentialResponse.of(family[0], SECONDS_PER_TICK);
            assertEquals("DIFF-5: the saddle's linear reading is unchanged by h = " + (int) scale,
                    reference.reading(saddleEnv::sample, new Vector3d(SADDLE_X_M, 0d, 0d), 0L,
                            new Vector3d(1d, 0d, 0d), 10e3d, ControlConfiguration.NOMINAL).yPhiS2(),
                    law.reading(saddleEnv::sample, new Vector3d(SADDLE_X_M, 0d, 0d), 0L,
                            new Vector3d(1d, 0d, 0d), 10e3d, ControlConfiguration.NOMINAL).yPhiS2(), 0d);
            assertEquals("DIFF-5: the sheet's linear reading is unchanged by h = " + (int) scale,
                    reference.reading(sheetEnv::sample, new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0d), 0L,
                            new Vector3d(0d, 0d, 1d), 10e3d, ControlConfiguration.NOMINAL).yPhiS2(),
                    law.reading(sheetEnv::sample, new Vector3d(-20d * EARTH_RADIUS_M, 0d, 0d), 0L,
                            new Vector3d(0d, 0d, 1d), 10e3d, ControlConfiguration.NOMINAL).yPhiS2(), 0d);
            assertEquals("DIFF-5: the fold field scales by √h (h = " + (int) scale + ")",
                    Math.sqrt(scale) * family[0].homogeneousFoldFieldT(),
                    family[h].homogeneousFoldFieldT(),
                    family[h].homogeneousFoldFieldT() * 1e-12d);
        }

        // The coil under all three: the differences follow the 1/h law of the nonlinear term.
        double ampereTurns = 2d * COIL_RADIUS_M / MU0;
        double[] y = new double[3];
        for (int h = 0; h < 3; h++) {
            EngineeredCoil coil = EngineeredCoil.of(COIL_RADIUS_M, COIL_ENERGY_BUDGET_J, family[h]);
            DifferentialResponse law = DifferentialResponse.of(family[h], SECONDS_PER_TICK);
            y[h] = law.reading(coil, saddleEnv::sample, new Vector3d(SADDLE_X_M, 0d, 0d),
                    new Vector3d(1d, 0d, 0d), 12d * COIL_RADIUS_M, 0L, new Vector3d(1d, 0d, 0d),
                    10e3d, ampereTurns, ControlConfiguration.NOMINAL).yPhiS2();
        }
        assertTrue("DIFF-5: the degeneracy breaks on the coil's nonlinearity (y(1) − y(2) = "
                + (y[0] - y[1]) + ")", Math.abs(y[0] - y[1]) > 1e-12d);
        assertEquals("DIFF-5: the nonlinear correction scales by 1/h to the differencing floor",
                2d * (y[1] - y[2]), y[0] - y[1], Math.abs(y[0] - y[1]) * 1e-4d);
    }

    // ---- DIFF-1, MECH-ENV-16: the engineered coil, read retarded ------------------------------------

    /**
     * DIFF-1, MECH-ENV-16: an engineered coil is read through the retarded operator, never the
     * algebraic relation. Its centre field is the closed form µ₀NI/2R; its B² profile's
     * continuation past four reaches is the Green form e^{−κr}/4πℓ²r carrying the table's own
     * total; a reading's nonlocal ratio is ℓ over the coil's radius — two million, the compact
     * source stating the regime it is in; its reading at one tesla stands under a millionth of
     * what the algebraic relation would predict for the same on-axis field; and a stand-off
     * inside the source region is refused — the on-axis reduction's transverse relation does not
     * hold there, and the model does not extend past its domain.
     *
     * <p>Fails if the far continuation stops being the Green form — the operator the whole
     * retarded regime is.</p>
     */
    @Pins({"DIFF-1", "MECH-ENV-16"})
    @RedWitness(member = "EngineeredCoil#coilProfileT2(double)",
            at = "return b2IntegralT2M3 * greenFunction(zM);",
            replacedBy = "return 2d * b2IntegralT2M3 * greenFunction(zM);",
            fails = "MECH-ENV-16: the far continuation is the Green form", on = "2026-12-21")
    @Test
    public void anEngineeredCoilIsReadThroughTheRetardedOperator() {
        EngineeredCoil coil = EngineeredCoil.of(COIL_RADIUS_M, COIL_ENERGY_BUDGET_J,
                VacuumCalibration.UNIVERSE);
        double ampereTurns = 2d * COIL_RADIUS_M / MU0;
        assertEquals("MECH-ENV-16: the centre field is the closed form µ₀NI/2R",
                MU0 * ampereTurns / (2d * COIL_RADIUS_M), coil.centreFieldT(ampereTurns), 0d);

        double zFar = 30d;
        VacuumCalibration u = VacuumCalibration.UNIVERSE;
        double kappa = Math.sqrt(u.linearResponseRate()) / u.ellM();
        double green = Math.exp(-kappa * zFar) / (4d * Math.PI * u.ellM() * u.ellM() * zFar);
        assertEquals("MECH-ENV-16: the far continuation is the Green form",
                coil.b2IntegralT2M3() * green, coil.coilProfileT2(zFar),
                coil.b2IntegralT2M3() * green * 1e-12d);

        PlanetEnvironment lab = gravityOnly(earthLunaFamily());
        Vector3dc centre = new Vector3d(SADDLE_X_M, 0d, 0d);
        Vector3dc axis = new Vector3d(1d, 0d, 0d);
        DifferentialReading reading = universeLaw().reading(coil, lab::sample, centre, axis,
                12d * COIL_RADIUS_M, 0L, axis, 10e3d, ampereTurns, ControlConfiguration.NOMINAL);
        assertEquals("DIFF-1: a compact source's nonlocal ratio is ℓ over its radius",
                u.ellM() / COIL_RADIUS_M, reading.nonlocalRatio(),
                u.ellM() / COIL_RADIUS_M * 1e-9d);

        // The same on-axis field through the algebraic relation would read a million times more.
        double bOnAxis = MU0 * COIL_RADIUS_M * COIL_RADIUS_M * ampereTurns
                / (2d * Math.pow(COIL_RADIUS_M * COIL_RADIUS_M + 36d, 1.5d));
        assertTrue("DIFF-1: the retarded reading stands under a millionth of the algebraic"
                        + " prediction for the same field (y = " + reading.yPhiS2() + ")",
                Math.abs(reading.yPhiS2()) < 1e-6d * A_E * 30d * bOnAxis * bOnAxis / 36d);

        try {
            universeLaw().reading(coil, lab::sample, centre, axis, 6d * COIL_RADIUS_M, 0L, axis,
                    10e3d, ampereTurns, ControlConfiguration.NOMINAL);
            fail("MECH-ENV-16: a stand-off inside the source region is refused");
        } catch (IllegalArgumentException expected) {
            assertTrue("MECH-ENV-16: the refusal names the stand-off domain",
                    expected.getMessage().contains("stand-off"));
        }
    }

    /**
     * DIFF-7, MECH-ENV-16: the coil's controls are its own identities, exact in the arithmetic.
     * In a laboratory with a strong ambient field on the coil's axis: the nominal and
     * reversed-current readings differ (the ambient's cross term with the coil is odd in the
     * current); their sum, with the site's own field-off reading added twice, is exactly twice
     * the sum of the field-off and dummy-load readings — every odd term cancels, every even term
     * is counted once; the dummy load's reading does not depend on the current at all; and the
     * field-off reading equals the same coil read in a laboratory with no ambient — the nulling
     * removes the ambient's every term, cross and box alike.
     *
     * <p>Fails if the current stops reversing under the reversed-current control — the identity's
     * odd half.</p>
     */
    @Pins({"DIFF-7", "MECH-ENV-16"})
    @RedWitness(member = "DifferentialResponse#reading(EngineeredCoil,EnvironmentSampler,Vector3dc,Vector3dc,double,long,Vector3dc,double,double,ControlConfiguration)",
            at = "double ni = control == ControlConfiguration.REVERSED_CURRENT ? -ampereTurnsA : ampereTurnsA;",
            replacedBy = "double ni = ampereTurnsA;",
            fails = "DIFF-7: the nominal and reversed readings differ", on = "2026-12-21")
    @Test
    public void theCoilsControlsAreItsOwnIdentities() {
        PlanetaryDipole dipole = PlanetaryDipole.of(DIPOLE_MOMENT, new Vector3d(0d, 0d, 1d),
                new Vector3d(), EARTH_RADIUS_M, 0d, 2e-9d);
        PlanetEnvironment ambientLab = PlanetEnvironment.of(Optional.of(dipole),
                Optional.of(earthLunaFamily()), Optional.empty(), DAY_TICKS, 0d);
        PlanetEnvironment quietLab = gravityOnly(earthLunaFamily());
        EngineeredCoil coil = EngineeredCoil.of(COIL_RADIUS_M, COIL_ENERGY_BUDGET_J,
                VacuumCalibration.UNIVERSE);
        DifferentialResponse law = universeLaw();

        Vector3dc centre = new Vector3d(0d, 0d, 2d * EARTH_RADIUS_M);
        Vector3dc axis = new Vector3d(0d, 0d, 1d);
        double standoff = 12d * COIL_RADIUS_M;
        Vector3dc gradiometer = new Vector3d(centre).fma(standoff, new Vector3d(axis));
        double ampereTurns = 2d * COIL_RADIUS_M / MU0;
        double ambientAxial = new Vector3d(ambientLab.sample(centre, 0L).magneticField().get())
                .dot(new Vector3d(axis));
        assertTrue("arrangement: the laboratory carries an ambient field on the coil's axis ("
                + ambientAxial + " T)", Math.abs(ambientAxial) > 1e-6d);

        DifferentialReading nominal = law.reading(coil, ambientLab::sample, centre, axis, standoff,
                0L, axis, 10e3d, ampereTurns, ControlConfiguration.NOMINAL);
        DifferentialReading reversed = law.reading(coil, ambientLab::sample, centre, axis, standoff,
                0L, axis, 10e3d, ampereTurns, ControlConfiguration.REVERSED_CURRENT);
        DifferentialReading nulled = law.reading(coil, ambientLab::sample, centre, axis, standoff,
                0L, axis, 10e3d, ampereTurns, ControlConfiguration.FIELD_OFF);
        DifferentialReading dummy = law.reading(coil, ambientLab::sample, centre, axis, standoff,
                0L, axis, 10e3d, ampereTurns, ControlConfiguration.DUMMY_LOAD);
        double site = law.reading(ambientLab::sample, gradiometer, 0L, axis, 10e3d,
                ControlConfiguration.FIELD_OFF).yPhiS2();

        assertTrue("DIFF-7: the nominal and reversed readings differ (by "
                + Math.abs(nominal.yPhiS2() - reversed.yPhiS2()) + ")",
                Math.abs(nominal.yPhiS2() - reversed.yPhiS2()) > 1e-6d);
        double identity = nominal.yPhiS2() + reversed.yPhiS2() + 2d * site
                - 2d * (nulled.yPhiS2() + dummy.yPhiS2());
        assertEquals("DIFF-7: the sum of nominal and reversed is twice the even parts exactly",
                0d, identity, Math.abs(nominal.yPhiS2()) * 1e-9d);

        DifferentialReading dummyAtHalf = law.reading(coil, ambientLab::sample, centre, axis,
                standoff, 0L, axis, 10e3d, ampereTurns / 2d, ControlConfiguration.DUMMY_LOAD);
        assertEquals("DIFF-7: the dummy load's reading does not depend on the current",
                dummy.yPhiS2(), dummyAtHalf.yPhiS2(), 0d);

        DifferentialReading noAmbient = law.reading(coil, quietLab::sample, centre, axis, standoff,
                0L, axis, 10e3d, ampereTurns, ControlConfiguration.NOMINAL);
        assertEquals("DIFF-7: field-off equals the same coil in a laboratory with no ambient",
                noAmbient.yPhiS2(), nulled.yPhiS2(), Math.abs(nulled.yPhiS2()) * 1e-12d);
    }

    /**
     * DIFF-7, MECH-ENV-16: B_available is computed from the coil's own table and exceeds what
     * the sweep needs. The stored energy at the available field is the stated budget exactly;
     * the needed field — where the first nonlinear coefficient's reading at the minimum stand-off
     * reaches a stated signal-to-noise over the one-hour floor — lands near a twentieth of a
     * tesla for the reference coil, and the available field — the thin-wire inductance anchor's
     * own value over this grid — tops it more than ten times over:
     * the sweep is attainable, and no strong-field question is forced by hardware.
     *
     * <p>Fails if the availability stops being computed from the budget — the reciprocal
     * obligation the coil's design owes.</p>
     */
    @Pins({"DIFF-7", "MECH-ENV-16"})
    @RedWitness(member = "EngineeredCoil#availableFieldT",
            at = "return Math.sqrt(energyBudgetJ / energyAtOneTesla);",
            replacedBy = "return Math.sqrt(energyBudgetJ / energyAtOneTesla) * 10d;",
            fails = "MECH-ENV-16: the stored energy at the available field is the budget", on = "2026-12-21")
    @Test
    public void bAvailableIsComputedAndExceedsWhatTheSweepNeeds() {
        EngineeredCoil coil = EngineeredCoil.of(COIL_RADIUS_M, COIL_ENERGY_BUDGET_J,
                VacuumCalibration.UNIVERSE);
        double available = coil.availableFieldT();
        assertEquals("MECH-ENV-16: the stored energy at the available field is the budget",
                COIL_ENERGY_BUDGET_J, coil.magneticEnergyJ(2d * COIL_RADIUS_M * available / MU0),
                COIL_ENERGY_BUDGET_J * 1e-9d);
        assertTrue("MECH-ENV-16: the reference coil's available field lands on the thin-wire"
                        + " inductance anchor over the grid's own effective wire cutoff ("
                        + available + ")",
                available > 0.65d && available < 0.92d);

        double needed = coil.neededFieldT(12d * COIL_RADIUS_M, FLOOR_1H, 100d);
        assertTrue("MECH-ENV-16: the sweep needs a field near a twentieth of a tesla ("
                + needed + ")", needed > 0.03d && needed < 0.08d);
        assertTrue("MECH-ENV-16: the available field tops the needed more than ten times over ("
                + available / needed + ")", available > 10d * needed);
        assertEquals("MECH-ENV-16: the needed field is a fourth root of the demand — sixteen"
                        + " times the floor doubles it",
                needed * Math.pow(16d, 0.25d), coil.neededFieldT(12d * COIL_RADIUS_M, 16d * FLOOR_1H, 100d),
                needed * 1e-9d);
        assertTrue("MECH-ENV-16: a wider stand-off needs a stronger field",
                coil.neededFieldT(24d * COIL_RADIUS_M, FLOOR_1H, 100d) > needed);
    }

    /**
     * DIFF-7, MECH-ENV-16: the coil's phi ledger states its reciprocal obligations as computed
     * quantities. The magnetic energy is the table's own integral; the phase and interaction
     * densities are ε* W(q_interior) and −ε* q_interior J_interior at the coil's interior
     * response; the damping dissipation at a stated ramp is 2ε* γ τ q̇² and goes to the
     * apparatus's thermal reservoir; and the reaction load on a platform at the stand-off is the
     * phi hill's own slope there, positive up the axis — the hill repels. Every number is this
     * test's own arithmetic from the public accessors.
     *
     * <p>Fails if the damping term loses its factor — the dissipation the ledger owes the
     * reservoir.</p>
     */
    @Pins({"DIFF-7", "MECH-ENV-16"})
    @RedWitness(member = "EngineeredCoil#ledger",
            at = "2d * epsilonStar * calibration.gamma() * calibration.tauS()",
            replacedBy = "2d * epsilonStar * calibration.gamma() * calibration.tauS() * 2d",
            fails = "MECH-ENV-16: the damping dissipation is 2ε* γ τ q̇²", on = "2026-12-21")
    @Test
    public void theCoilsPhiLedgerStatesItsReciprocalObligations() {
        VacuumCalibration u = VacuumCalibration.UNIVERSE;
        EngineeredCoil coil = EngineeredCoil.of(COIL_RADIUS_M, COIL_ENERGY_BUDGET_J, u);
        double ampereTurns = 2d * COIL_RADIUS_M * 0.1d / MU0;
        double rampS = 60d;
        double standoff = 12d * COIL_RADIUS_M;
        EngineeredCoil.EnergyLedger ledger = coil.ledger(ampereTurns, rampS, standoff);

        double se = u.emSourceCouplingPerT2();
        double qInterior = se * coil.coilProfileT2(0d) * ampereTurns * ampereTurns;
        double driveInterior = se * coil.b2IntegralT2M3() * ampereTurns * ampereTurns
                / coil.regionVolumeM3();
        double step = standoff / 12d;
        double expectedRate = -(u.psiStarM2PerS2() / step)
                * (coil.coilProfileT2(standoff + step) - coil.coilProfileT2(standoff - step))
                * se * ampereTurns * ampereTurns * 0.5d;

        assertEquals("MECH-ENV-16: the stored magnetic energy is the table's integral",
                coil.b2IntegralT2M3() * ampereTurns * ampereTurns / (2d * MU0),
                ledger.magneticEnergyJ(), ledger.magneticEnergyJ() * 1e-12d);
        assertEquals("MECH-ENV-16: the phase energy density is ε* W(q_interior)",
                u.epsilonStarJPerM3() * u.potentialW(qInterior), ledger.phaseEnergyDensityJPerM3(),
                Math.abs(ledger.phaseEnergyDensityJPerM3()) * 1e-12d);
        assertEquals("MECH-ENV-16: the interaction density is −ε* q_interior J_interior",
                -u.epsilonStarJPerM3() * qInterior * driveInterior,
                ledger.interactionEnergyDensityJPerM3(),
                Math.abs(ledger.interactionEnergyDensityJPerM3()) * 1e-12d);
        assertEquals("MECH-ENV-16: the damping dissipation is 2ε* γ τ q̇²",
                2d * u.epsilonStarJPerM3() * u.gamma() * u.tauS()
                        * Math.pow(qInterior / rampS, 2d),
                ledger.dampingDissipationDensityWPerM3(),
                ledger.dampingDissipationDensityWPerM3() * 1e-12d);
        assertEquals("MECH-ENV-16: the reaction load is the phi hill's slope at the stand-off",
                expectedRate, ledger.phiAccelerationMPerS2(),
                Math.abs(expectedRate) * 1e-12d);
        assertTrue("MECH-ENV-16: the phase energy is positive", ledger.phaseEnergyDensityJPerM3() > 0d);
        assertTrue("MECH-ENV-16: the dissipation is positive",
                ledger.dampingDissipationDensityWPerM3() > 0d);
        assertTrue("MECH-ENV-16: the hill repels — the acceleration is up the axis",
                ledger.phiAccelerationMPerS2() > 0d);
    }

    // ---- DIFF-8, DIFF-9, MECH-ENV-18: identifiability ----------------------------------------------

    /**
     * DIFF-8, DIFF-9, MECH-ENV-18: the corona-first dataset reduces to nothing AND SAYS WHY —
     * then reduces. Its records ride one line through coefficient space (xE = c·xG): identify
     * returns DEGENERATE, and the null direction it carries explains the nothing — moving the
     * coefficients along it leaves every record unchanged, which this test checks record by
     * record. The same dataset, with A_g supplied from the saddle arm, identifies A_e to the
     * ridge's own cancellation floor — each record's electromagnetic share is A_e c/A_g = 5.1e-7
     * of y, so the held subtraction retains it to ε over that share; and with A_g supplied wrong
     * by one percent, A_e comes back shifted by exactly the null direction's trade — the ridge
     * the dataset is.
     *
     * <p>Fails if the collinear series stops being named degenerate — the verdict the whole
     * acceptance clause is.</p>
     */
    @Pins({"DIFF-8", "DIFF-9", "MECH-ENV-18"})
    @RedWitness(member = "CoefficientIdentification#identify",
            at = "if (!(Math.abs(rho) < 1d - 1e-9d)) {", replacedBy = "if (Boolean.FALSE) {",
            fails = "DIFF-9: the collinear series is degenerate", on = "2026-12-21")
    @Test
    public void theCoronaDatasetReducesToNothingAndSaysWhyThenReduces() {
        double c = 2e-3d;
        List<CoefficientIdentification.Observation> corona = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            double xG = -(1d + 0.1d * i) * 1.35e-33d;
            corona.add(CoefficientIdentification.Observation.of(xG, c * xG,
                    A_G * xG + A_E * c * xG));
        }
        CoefficientIdentification.Result nothing = CoefficientIdentification.identify(corona, FLOOR_1H);
        assertEquals("DIFF-9: the collinear series is degenerate",
                CoefficientIdentification.Verdict.DEGENERATE, nothing.verdict());
        assertTrue("DIFF-9: the verdict says why in words",
                nothing.statement().startsWith("degenerate"));
        for (CoefficientIdentification.Observation o : corona) {
            assertEquals("DIFF-9: the null direction leaves the record unchanged (xG = " + o.xGS4PerM2()
                            + ")", 0d, nothing.nullDirectionAG() * o.xGS4PerM2()
                            + nothing.nullDirectionAE() * o.xET2PerM2(),
                    Math.abs(nothing.nullDirectionAG() * o.xGS4PerM2()) * 1e-9d);
        }

        CoefficientIdentification.Result withHeld = CoefficientIdentification.identifyWithHeld(
                corona, A_G, FLOOR_1H);
        assertEquals("DIFF-9: the same records with A_g held identify A_e",
                CoefficientIdentification.Verdict.IDENTIFIED, withHeld.verdict());
        assertEquals("DIFF-9: the held fit recovers A_e to the ridge's cancellation floor",
                A_E, withHeld.aEM2S2T2(), A_E * 1e-7d);

        CoefficientIdentification.Result heldWrong = CoefficientIdentification.identifyWithHeld(
                corona, 1.01d * A_G, FLOOR_1H);
        assertEquals("DIFF-9: A_g held wrong by one percent shifts A_e by the null direction's"
                        + " trade", A_E - 0.01d * A_G / c, heldWrong.aEM2S2T2(),
                Math.abs(A_E - 0.01d * A_G / c) * 1e-9d);
    }

    /**
     * DIFF-8, MECH-ENV-18: the identifiability verdicts rank what a series supports. A series of
     * real readings — saddle-axis sites and sheet-column sites, the law's own channels —
     * identifies both coefficients to six digits. A series whose regressors are 99.5 % correlated
     * (built from an antisymmetric ramp and a centred parabola, orthogonal by symmetry, so the
     * correlation is exact) is CORRELATED, its marginal
     * uncertainty ten times its conditional; at 98.9 % it is still IDENTIFIED — the threshold
     * sits between. A series over one regressor only is DEGENERATE with the null direction
     * naming the unconstrained coefficient; and two records are fewer than the unknowns.
     *
     * <p>Fails if the correlated threshold moves — the boundary the ×7.09 cost is stated
     * at.</p>
     */
    @Pins({"DIFF-8", "MECH-ENV-18"})
    @RedWitness(member = "CoefficientIdentification#identify",
            at = "if (Math.abs(rho) >= 0.99d) {", replacedBy = "if (Math.abs(rho) >= 0.999d) {",
            fails = "DIFF-8: the 99.5 %-correlated series is a correlated region", on = "2026-12-21")
    @Test
    public void identifiabilityVerdictsRankWhatASeriesSupports() {
        DifferentialResponse law = universeLaw();
        List<CoefficientIdentification.Observation> real = new ArrayList<>();
        for (double fraction : new double[]{0.7d, 0.85d, 1.0d, 1.15d, 1.3d}) {
            DifferentialReading r = law.reading(gravityOnly(earthLunaFamily())::sample,
                    new Vector3d(fraction * SADDLE_X_M, 0d, 0d), 0L, new Vector3d(1d, 0d, 0d),
                    10e3d, ControlConfiguration.NOMINAL);
            real.add(CoefficientIdentification.Observation.of(r.xGS4PerM2(), r.xET2PerM2(), r.yPhiS2()));
        }
        PlanetEnvironment sheetEnv = sheetEnvironment();
        double halfThickness = 0.16d * NOSE_M;
        for (double z : new double[]{0d, 0.7d, -0.7d, 1.5d, -1.5d}) {
            DifferentialReading r = law.reading(sheetEnv::sample,
                    new Vector3d(-20d * EARTH_RADIUS_M, 0d, z * halfThickness), 0L,
                    new Vector3d(0d, 0d, 1d), 10e3d, ControlConfiguration.NOMINAL);
            real.add(CoefficientIdentification.Observation.of(r.xGS4PerM2(), r.xET2PerM2(), r.yPhiS2()));
        }
        CoefficientIdentification.Result identified = CoefficientIdentification.identify(real, FLOOR_1H);
        assertEquals("DIFF-8: the saddle-and-sheet series identifies both coefficients",
                CoefficientIdentification.Verdict.IDENTIFIED, identified.verdict());
        assertEquals("DIFF-8: A_g recovers its anchor", A_G, identified.aGM2S2(), A_G * 1e-6d);
        assertEquals("DIFF-8: A_e recovers its anchor", A_E, identified.aEM2S2T2(), A_E * 1e-6d);

        for (double[] shape : new double[][]{{0.995d, 1d}, {0.989d, 0d}}) {
            List<CoefficientIdentification.Observation> built = new ArrayList<>();
            // An antisymmetric ramp and a centred parabola: orthogonal by symmetry, so the built
            // series' centred correlation is exactly the stated one. A ramp residual against the
            // ramp would come out constant, and the centring identify does would eat it whole.
            double[] g = new double[8];
            for (int i = 0; i < g.length; i++) {
                g[i] = (i - 3.5d) * 1.35e-34d;
            }
            double gNorm = 0d;
            for (double v : g) {
                gNorm += v * v;
            }
            double[] w = new double[8];
            double wNorm = 0d;
            for (int i = 0; i < w.length; i++) {
                w[i] = (i - 3.5d) * (i - 3.5d) - 5.25d;
                wNorm += w[i] * w[i];
            }
            double wScale = Math.sqrt(gNorm / wNorm);
            for (int i = 0; i < g.length; i++) {
                double xG = -1.35e-33d + g[i];
                double xE = shape[0] * g[i] + Math.sqrt(1d - shape[0] * shape[0]) * w[i] * wScale;
                built.add(CoefficientIdentification.Observation.of(xG, xE,
                        A_G * xG + A_E * xE));
            }
            CoefficientIdentification.Result verdict = CoefficientIdentification.identify(built, FLOOR_1H);
            if (shape[1] > 0d) {
                assertEquals("DIFF-8: the 99.5 %-correlated series is a correlated region",
                        CoefficientIdentification.Verdict.CORRELATED, verdict.verdict());
                assertEquals("DIFF-8: the inflation is 1/√(1−ρ²)",
                        1d / Math.sqrt(1d - verdict.correlation() * verdict.correlation()),
                        verdict.inflationFactor(), verdict.inflationFactor() * 1e-9d);
                assertTrue("DIFF-8: at the threshold's neighbourhood the cost already exceeds the"
                        + " ×7.09 the clause states (" + verdict.inflationFactor() + ")",
                        verdict.inflationFactor() > 7.0888d);
            } else {
                assertEquals("DIFF-8: at 98.9 % the series is still identified",
                        CoefficientIdentification.Verdict.IDENTIFIED, verdict.verdict());
            }
        }

        List<CoefficientIdentification.Observation> oneChannel = new ArrayList<>();
        for (CoefficientIdentification.Observation o : real) {
            oneChannel.add(CoefficientIdentification.Observation.of(o.xGS4PerM2(), 0d, o.yS2()));
        }
        CoefficientIdentification.Result single = CoefficientIdentification.identify(oneChannel, FLOOR_1H);
        assertEquals("DIFF-8: a series over one regressor only is degenerate",
                CoefficientIdentification.Verdict.DEGENERATE, single.verdict());
        assertEquals("DIFF-8: the null direction names the unconstrained coefficient", 0d,
                single.nullDirectionAG(), 0d);
        assertEquals("DIFF-8: the null direction names the unconstrained coefficient", 1d,
                single.nullDirectionAE(), 0d);

        assertEquals("DIFF-8: two records are fewer than the unknowns",
                CoefficientIdentification.Verdict.DEGENERATE,
                CoefficientIdentification.identify(real.subList(0, 2), FLOOR_1H).verdict());
    }

    // ---- DIFF-10, INV-ENV-11: the query budget ------------------------------------------------------

    /**
     * DIFF-10, INV-ENV-11, MECH-ENV-15: a reading is a bounded point query. The natural reading
     * costs exactly four sampler queries — three along the step and one at the next tick — and
     * the coil's reading five, the coil's centre added; asking the same reading twice costs the
     * same again and answers the same, because the law reads the sampler and keeps nothing: no
     * state ticks, no grid exists, and unobserved space costs nothing.
     *
     * <p>Fails if the law starts sampling more than the budget — the cost this clause
     * states.</p>
     */
    @Pins({"DIFF-10", "INV-ENV-11", "MECH-ENV-15"})
    @RedWitness(member = "DifferentialResponse#reading(EnvironmentSampler,Vector3dc,long,Vector3dc,double,ControlConfiguration)",
            at = "LocalEnvironment minus = sampler.sample(new Vector3d(positionM).fma(-stepM, nHat), tick);",
            replacedBy = "LocalEnvironment minus = sampler.sample(new Vector3d(positionM).fma(-stepM, nHat), tick);"
                    + "\n        sampler.sample(new Vector3d(positionM), tick);",
            fails = "DIFF-10: a natural reading is four sampler queries", on = "2026-12-21")
    @Test
    public void aReadingIsABoundedPointQuery() {
        PlanetEnvironment env = gravityOnly(earthLunaFamily());
        int[] calls = {0};
        EnvironmentSampler counted = (position, tick) -> {
            calls[0]++;
            return env.sample(position, tick);
        };
        DifferentialResponse law = universeLaw();
        Vector3dc saddle = new Vector3d(SADDLE_X_M, 0d, 0d);
        Vector3dc x = new Vector3d(1d, 0d, 0d);
        DifferentialReading first = law.reading(counted, saddle, 0L, x, 10e3d,
                ControlConfiguration.NOMINAL);
        assertEquals("DIFF-10: a natural reading is four sampler queries", 4, calls[0]);
        DifferentialReading second = law.reading(counted, saddle, 0L, x, 10e3d,
                ControlConfiguration.NOMINAL);
        assertEquals("DIFF-10: the second reading costs the same again", 8, calls[0]);
        assertEquals("DIFF-10: and answers the same — nothing was kept", first.yPhiS2(),
                second.yPhiS2(), 0d);

        EngineeredCoil coil = EngineeredCoil.of(COIL_RADIUS_M, COIL_ENERGY_BUDGET_J,
                VacuumCalibration.UNIVERSE);
        calls[0] = 0;
        law.reading(coil, counted, saddle, x, 12d * COIL_RADIUS_M, 0L, x, 10e3d,
                2d * COIL_RADIUS_M / MU0, ControlConfiguration.NOMINAL);
        assertEquals("DIFF-10: a coil reading is five sampler queries", 5, calls[0]);
    }
}
