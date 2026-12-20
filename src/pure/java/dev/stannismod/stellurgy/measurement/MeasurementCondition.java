package dev.stannismod.stellurgy.measurement;

import net.minecraft.nbt.NBTTagCompound;

import java.util.Objects;
import java.util.OptionalDouble;

/**
 * One named condition a measurement was taken under: a value, its unit, and — where the producer
 * stated one — the uncertainty of that value.
 *
 * <p>Two absences with two different meanings, both honest:</p>
 * <ul>
 *   <li>a value that is absent is <b>none here</b> — the condition's quantity is not present at the
 *   place and moment of the reading, which is a fact about the site, never a stand-in zero;</li>
 *   <li>an uncertainty that is absent is <b>not stated</b> — the producer did not report an error for
 *   this condition, which a reduction must treat as unknown, never as zero.</li>
 * </ul>
 *
 * <p>Immutable. Conditions are equal by key, unit, value and uncertainty together; a record's set of
 * conditions is part of what makes two records different evidence.</p>
 */
public final class MeasurementCondition {

    private final String key;
    private final String unit;
    private final double value;
    private final double uncertainty;
    private final boolean hasValue;
    private final boolean hasUncertainty;

    /**
     * A condition whose value was measured with a stated uncertainty.
     *
     * @param key         the condition's identity, e.g. {@code "tidalGradient"}
     * @param unit        the unit the value is stated in, e.g. {@code "s^-2"}
     * @param value       the measured value
     * @param uncertainty the stated uncertainty of {@code value}, ≥ 0
     */
    public static MeasurementCondition measured(String key, String unit, double value, double uncertainty) {
        return new MeasurementCondition(key, unit, true, value, true, uncertainty);
    }

    /**
     * A condition stated as a value with no uncertainty stated — a model-derived input, or a reading
     * whose error the producer did not report. The absence is a fact a reduction must treat as
     * unknown; it is never the zero that {@link #exact} claims.
     */
    public static MeasurementCondition unquantified(String key, String unit, double value) {
        return new MeasurementCondition(key, unit, true, value, false, Double.NaN);
    }

    /**
     * A condition stated as an exact value — a commanded or built setting, not a reading: the
     * instrument's baseline, its dwell, an orientation. Its uncertainty is not absent-by-omission but
     * zero by construction, which is why this factory is named for it.
     */
    public static MeasurementCondition exact(String key, String unit, double value) {
        return new MeasurementCondition(key, unit, true, value, true, 0d);
    }

    /**
     * A condition the reading found none of at its place and moment: the quantity is not present here.
     * This is a fact about the site, and it satisfies a predicate — it is never a zero.
     */
    public static MeasurementCondition absentHere(String key, String unit) {
        return new MeasurementCondition(key, unit, false, Double.NaN, false, Double.NaN);
    }

    private MeasurementCondition(String key, String unit, boolean hasValue, double value,
                                 boolean hasUncertainty, double uncertainty) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("a condition without a key cannot be named");
        }
        if (unit == null || unit.isEmpty()) {
            throw new IllegalArgumentException("a condition without a unit is not a physical value: " + key);
        }
        if (hasValue && Double.isNaN(value)) {
            throw new IllegalArgumentException("a stated condition value may not be NaN: " + key);
        }
        if (hasUncertainty && (Double.isNaN(uncertainty) || uncertainty < 0d)) {
            throw new IllegalArgumentException("a stated condition uncertainty is ≥ 0: " + key);
        }
        this.key = key;
        this.unit = unit;
        this.hasValue = hasValue;
        this.value = value;
        this.hasUncertainty = hasUncertainty;
        this.uncertainty = uncertainty;
    }

    /** The condition's identity. */
    public String key() {
        return key;
    }

    /** The unit the value is stated in. */
    public String unit() {
        return unit;
    }

    /** The measured value; empty when this quantity is not present here. */
    public OptionalDouble value() {
        return hasValue ? OptionalDouble.of(value) : OptionalDouble.empty();
    }

    /** The stated uncertainty of the value; empty when the producer stated none. */
    public OptionalDouble uncertainty() {
        return hasUncertainty ? OptionalDouble.of(uncertainty) : OptionalDouble.empty();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MeasurementCondition)) {
            return false;
        }
        MeasurementCondition other = (MeasurementCondition) o;
        return key.equals(other.key)
                && unit.equals(other.unit)
                && hasValue == other.hasValue
                && (!hasValue || Double.compare(value, other.value) == 0)
                && hasUncertainty == other.hasUncertainty
                && (!hasUncertainty || Double.compare(uncertainty, other.uncertainty) == 0);
    }

    @Override
    public int hashCode() {
        return 31 * key.hashCode() + unit.hashCode();
    }

    @Override
    public String toString() {
        if (!hasValue) {
            return key + ": none here [" + unit + "]";
        }
        String shown = key + " = " + value;
        if (hasUncertainty) {
            shown += " ± " + uncertainty;
        }
        return shown + " " + unit;
    }

    /** Write this condition into {@code tag} under its own keys. */
    public void writeToNBT(NBTTagCompound tag) {
        tag.setString("key", key);
        tag.setString("unit", unit);
        if (hasValue) {
            tag.setDouble("value", value);
        }
        if (hasUncertainty) {
            tag.setDouble("uncertainty", uncertainty);
        }
    }

    /**
     * Read a condition written by {@link #writeToNBT}. A condition tag without a value key is the
     * none-here fact; one without an uncertainty key is an unstated uncertainty. A tag without a key
     * or unit cannot be identified and reads as {@code null}.
     */
    public static MeasurementCondition readFromNBT(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey("key") || !tag.hasKey("unit")) {
            return null;
        }
        return new MeasurementCondition(tag.getString("key"), tag.getString("unit"),
                tag.hasKey("value"), tag.hasKey("value") ? tag.getDouble("value") : Double.NaN,
                tag.hasKey("uncertainty"), tag.hasKey("uncertainty") ? tag.getDouble("uncertainty") : Double.NaN);
    }
}
