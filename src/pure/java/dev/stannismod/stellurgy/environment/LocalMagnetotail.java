package dev.stannismod.stellurgy.environment;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * The magnetotail at one point, as the sample reports it: the tail's own field there and the plasma
 * and scales it carries. Immutable, all SI except the plasma density, which is in cm⁻³.
 *
 * <p>The field here is the TAIL's contribution; the sample's magnetic field is the total, dipole
 * and tail together. The coherent-region scale {@code L} and event duration {@code tau} are
 * structure parameters — the tail states them, every point in it reads the same ones, and nothing
 * accumulates a history to know them.</p>
 */
public final class LocalMagnetotail {

    private final Vector3d field;
    private final double plasmaDensityPerCm3;
    private final double plasmaFlowKmPerS;
    private final double fieldVariability;
    private final double coherentRegionScaleM;
    private final double eventDurationS;
    private final double sheetHalfThicknessM;

    private LocalMagnetotail(Vector3d field, double plasmaDensityPerCm3, double plasmaFlowKmPerS,
                             double fieldVariability, double coherentRegionScaleM, double eventDurationS,
                             double sheetHalfThicknessM) {
        this.field = field;
        this.plasmaDensityPerCm3 = plasmaDensityPerCm3;
        this.plasmaFlowKmPerS = plasmaFlowKmPerS;
        this.fieldVariability = fieldVariability;
        this.coherentRegionScaleM = coherentRegionScaleM;
        this.eventDurationS = eventDurationS;
        this.sheetHalfThicknessM = sheetHalfThicknessM;
    }

    static LocalMagnetotail of(Vector3dc field, double plasmaDensityPerCm3, double plasmaFlowKmPerS,
                               double fieldVariability, double coherentRegionScaleM, double eventDurationS,
                               double sheetHalfThicknessM) {
        return new LocalMagnetotail(new Vector3d(field), plasmaDensityPerCm3, plasmaFlowKmPerS,
                fieldVariability, coherentRegionScaleM, eventDurationS, sheetHalfThicknessM);
    }

    /** The tail's own magnetic field here, tesla — its contribution to the sample's total field. */
    public Vector3dc field() {
        return new Vector3d(field);
    }

    /** The plasma density here, cm⁻³: the sheet's at the current sheet, the lobes' far from it. */
    public double plasmaDensityPerCm3() {
        return plasmaDensityPerCm3;
    }

    /** The plasma flow speed here, km/s: the sheet's anti-sunward bursty flow, still in the lobes. */
    public double plasmaFlowKmPerS() {
        return plasmaFlowKmPerS;
    }

    /**
     * The field variability here, dimensionless: the relative local field jump over the body's
     * characteristic time, a parameter of the tail's model rather than an accumulated history.
     */
    public double fieldVariability() {
        return fieldVariability;
    }

    /** The coherent-region scale {@code L}, metres — the tail's length as one coherent structure. */
    public double coherentRegionScaleM() {
        return coherentRegionScaleM;
    }

    /** The event duration {@code tau}, seconds — how long one coherent variation event lives. */
    public double eventDurationS() {
        return eventDurationS;
    }

    /**
     * The current sheet's half-thickness {@code delta}, metres — the same kind of structure
     * parameter as {@code L} and {@code tau}: the tail states it, the whole sheet shares it.
     */
    public double sheetHalfThicknessM() {
        return sheetHalfThicknessM;
    }
}
