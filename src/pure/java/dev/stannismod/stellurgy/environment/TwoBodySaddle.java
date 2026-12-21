package dev.stannismod.stellurgy.environment;

/**
 * The two-body saddle in closed form — the analytic configuration the environment's gravity family
 * is pinned against, and the reference a test drives the production sample by. Two point masses on
 * one axis, nothing else: no star behind them, no multipoles, no rotating frame. All SI.
 *
 * <p>On the axis between the masses the tidal tensor is {@code diag(2s, −s, −s)} with
 * {@code s = mu1/x³ + mu2/(d−x)³} at distance {@code x} from mass 1; the net acceleration vanishes
 * at {@code x = d/(1 + √(mu2/mu1))}, which is a saddle of the field's magnitude and not an
 * equilibrium (nothing orbits it without station-keeping). There the field-magnitude curve
 * {@code K = ‖T‖² = 6s²} turns with {@code K'' = 12(s'² + s·s'')} along the axis — the second
 * derivative the differential instrument's saddle site reads.</p>
 */
public final class TwoBodySaddle {

    private TwoBodySaddle() {
    }

    /**
     * Where the two pulls cancel on the axis from mass 1 toward mass 2: the force-zero distance
     * {@code d/(1 + √(mu2/mu1))}, metres from mass 1.
     */
    public static double forceZeroDistanceM(double mu1, double mu2, double separationM) {
        requireMasses(mu1, mu2, separationM);
        return separationM / (1d + Math.sqrt(mu2 / mu1));
    }

    /**
     * The axial tidal component at {@code xM} from mass 1 along the axis: {@code T_xx = 2s}, valid
     * at every axial point that is neither mass. Between the masses this is the {@code 2s} of
     * {@code diag(2s, −s, −s)}; outside them the same closed form holds because the axial
     * component cannot see which side of a mass the point is on.
     */
    public static double axialTidalPerS2(double mu1, double mu2, double separationM, double xM) {
        requireMasses(mu1, mu2, separationM);
        if (xM == 0d || xM == separationM) {
            throw new IllegalArgumentException("the axial tidal tensor is not a number at a mass's "
                    + "own position");
        }
        return 2d * (mu1 / Math.abs(cube(xM)) + mu2 / Math.abs(cube(separationM - xM)));
    }

    /**
     * The axial tidal component of one mass alone at distance {@code rM} on its axis:
     * {@code 2·mu/r³}, the low-orbit comparison the saddle's differential is four orders below.
     */
    public static double oneBodyAxialTidalPerS2(double mu, double rM) {
        if (!(mu > 0d) || !(rM > 0d)) {
            throw new IllegalArgumentException("a positive mu and radius are needed, not " + mu
                    + " and " + rM);
        }
        return 2d * mu / cube(rM);
    }

    /**
     * The axial second derivative of the tidal-magnitude curve {@code K = ‖T‖²} at the force-zero
     * point, s⁻⁴ m⁻²: {@code 12(s'² + s·s'')} with {@code s} as in the class comment and its
     * derivatives taken along the axis toward mass 2. The force-zero point lies between the masses,
     * where those polynomials are the plain ones stated here.
     */
    public static double axialKSecondDerivativePerS4M2(double mu1, double mu2, double separationM) {
        requireMasses(mu1, mu2, separationM);
        double x = forceZeroDistanceM(mu1, mu2, separationM);
        double behind = separationM - x;
        double s = mu1 / cube(x) + mu2 / cube(behind);
        double sPrime = -3d * mu1 / (cube(x) * x) + 3d * mu2 / (cube(behind) * behind);
        double sDoublePrime = 12d * mu1 / (cube(x) * x * x) + 12d * mu2 / (cube(behind) * behind * behind);
        return 12d * (sPrime * sPrime + s * sDoublePrime);
    }

    private static void requireMasses(double mu1, double mu2, double separationM) {
        if (!(mu1 > 0d) || !(mu2 > 0d) || !(separationM > 0d)) {
            throw new IllegalArgumentException("two positive masses and a positive separation are "
                    + "needed, not " + mu1 + ", " + mu2 + ", " + separationM);
        }
    }

    /** {@code v³}, keeping the sign — the axial closed forms read their own side of each mass. */
    private static double cube(double v) {
        return v * v * v;
    }
}
