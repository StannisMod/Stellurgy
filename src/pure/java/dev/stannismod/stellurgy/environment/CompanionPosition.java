package dev.stannismod.stellurgy.environment;

import org.joml.Vector3dc;

/**
 * Where a mass named into a body's environment stands at a tick, in that body's centred frame whose
 * axes do not turn with it (z the spin axis), metres from the body's centre — the law a companion's
 * position is read through, so a sample asked at any tick reads every companion at that same tick.
 *
 * <p>A law may answer the zero vector — a chain that names no star, asked where the star stands.
 * Callers treat that as absence, never as a stand-in position.</p>
 */
public interface CompanionPosition {

    /** The companion's position at {@code tick}, metres in the sampled body's centred frame. */
    Vector3dc at(long tick);
}
