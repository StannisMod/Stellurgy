package dev.stannismod.stellurgy.environment;

import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * What is physically present at one point at one moment — the single bundle a sample returns.
 *
 * <p>A member is EMPTY when this place has none of it, never a stand-in zero: a body with no magnetic
 * field reports no field and no trapped dose, which is a fact about the body, while a field-bearing
 * body's trapped dose of zero is a reading. The same rule carries the newer members — the gravity
 * family is empty only where the chain named no mass, the tail's plasma and scales only where the
 * point is in no tail (the stellar wind's own plasma is the stellar provider's to report, not this
 * bundle's), and the dipole's static field contributes no variability member at all because a
 * deterministic model has no variation to state. Immutable.</p>
 */
public final class LocalEnvironment {

    private final Vector3d magneticField;
    private final TrappedDose trappedDose;
    private final LocalGravity gravity;
    private final LocalMagnetotail magnetotail;

    private LocalEnvironment(Vector3d magneticField, TrappedDose trappedDose, LocalGravity gravity,
                             LocalMagnetotail magnetotail) {
        this.magneticField = magneticField;
        this.trappedDose = trappedDose;
        this.gravity = gravity;
        this.magnetotail = magnetotail;
    }

    static LocalEnvironment nothing() {
        return new LocalEnvironment(null, null, null, null);
    }

    static LocalEnvironment of(Vector3dc magneticField, TrappedDose trappedDose, LocalGravity gravity,
                               LocalMagnetotail magnetotail) {
        return new LocalEnvironment(magneticField == null ? null : new Vector3d(magneticField),
                trappedDose, gravity, magnetotail);
    }

    /**
     * The magnetic field here, tesla, in the frame the sample was asked in — the TOTAL field, the
     * dipole's and the magnetotail's together; empty where there is none.
     */
    public Optional<Vector3dc> magneticField() {
        return magneticField == null ? Optional.empty() : Optional.of(new Vector3d(magneticField));
    }

    /**
     * The trapped-particle dose rate here, Gy/s in silicon behind the reference shield, both belts
     * together; empty where no field traps anything.
     */
    public OptionalDouble trappedDoseRate() {
        return trappedDose == null ? OptionalDouble.empty() : OptionalDouble.of(trappedDose.totalGyPerS());
    }

    /** The trapped-particle dose rate here, per belt; empty where no field traps anything. */
    public Optional<TrappedDose> trappedDose() {
        return Optional.ofNullable(trappedDose);
    }

    /**
     * The gravity family here — the net acceleration and the tidal tensor, in the frame the sample
     * was asked in; empty where the provider chain named no mass.
     */
    public Optional<LocalGravity> gravity() {
        return Optional.ofNullable(gravity);
    }

    /**
     * The magnetotail here — its own field contribution, its plasma and its scales; empty where the
     * point is in no tail.
     */
    public Optional<LocalMagnetotail> magnetotail() {
        return Optional.ofNullable(magnetotail);
    }
}
