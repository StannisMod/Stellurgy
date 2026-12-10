package dev.stannismod.stellurgy.api.sensor;

/**
 * Immutable observer-held contact. Ticks use the server overworld's persistent total clock.
 */
public final class PictureContact {
    public final TargetTrack track;
    public final String subjectId;
    public final ContactClass classification;
    public final long observedTick;
    public final boolean actObserved;
    public final double damageFraction;

    public PictureContact(TargetTrack track, ContactClass classification, long observedTick,
                          boolean actObserved, double damageFraction) {
        this.track = track;
        this.subjectId = track.getContactKey();
        this.classification = classification;
        this.observedTick = observedTick;
        this.actObserved = actObserved;
        this.damageFraction = damageFraction;
    }
}
