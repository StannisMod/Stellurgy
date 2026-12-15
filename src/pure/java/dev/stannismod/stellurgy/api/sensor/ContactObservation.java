package dev.stannismod.stellurgy.api.sensor;

import java.util.Objects;

/**
 * A sensor's measurement and credential/class judgement at the time of the sweep.
 */
public final class ContactObservation {
    public enum Credential {MATCHED, NOT_MATCHED, UNMEASURED}

    public final TargetTrack track;
    public final ContactClass classification;
    public final ContactClass uncredentialedClass;
    public final Credential credential;
    public final String credentialContext;

    public ContactObservation(TargetTrack track, ContactClass uncredentialedClass, Credential credential,
                              String credentialContext) {
        this.track = Objects.requireNonNull(track);
        this.uncredentialedClass = Objects.requireNonNull(uncredentialedClass);
        this.credential = Objects.requireNonNull(credential);
        this.credentialContext = Objects.requireNonNull(credentialContext);
        this.classification = credential == Credential.MATCHED ? ContactClass.GREEN : uncredentialedClass;
        if (uncredentialedClass == ContactClass.RED
                || uncredentialedClass == ContactClass.GREEN) {
            throw new IllegalArgumentException("a sweep cannot measure hostility");
        }
    }

    /**
     * Keep the measurement when its old credential context no longer grants friendship.
     */
    public ContactObservation withoutCredential() {
        return new ContactObservation(track, uncredentialedClass, Credential.UNMEASURED, credentialContext);
    }

    public static String credentialContext(String code, String hullRule, String ownShip) {
        return encode(code) + encode(hullRule) + encode(ownShip);
    }

    private static String encode(String value) {
        return value == null ? "-1:" : value.length() + ":" + value;
    }
}
