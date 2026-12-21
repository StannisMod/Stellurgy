package dev.stannismod.stellurgy.environment;

import org.joml.Vector3dc;

/**
 * One query into an environment model: what is physically present at {@code position} (metres,
 * in the frame the provider was built in) at {@code tick}. This is the law layer's only view of
 * a world — the same interface serves the true environment a mechanic runs against and the
 * knowledge model a readout displays, which is what keeps one predicate and one response law
 * answering both (C24's BODY-16: one predicate, two inputs; never two predicate sets).
 *
 * <p>A sampler is a query, never a store: nothing ticks, nothing accumulates history, and
 * unobserved space costs nothing — the provider chain evaluates analytically at the point asked.
 * {@code PlanetEnvironment#sample} has this shape, so an environment adapter is a method
 * reference.</p>
 */
@FunctionalInterface
public interface EnvironmentSampler {

    /**
     * The environment at {@code positionM} at {@code tick}.
     *
     * @param positionM the point to evaluate, metres in the provider's frame
     * @param tick      the moment, in the provider chain's own clock
     */
    LocalEnvironment sample(Vector3dc positionM, long tick);
}
