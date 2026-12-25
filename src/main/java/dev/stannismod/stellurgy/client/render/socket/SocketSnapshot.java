package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable published view of socket outcomes at one revision in declared socket order. */
public final class SocketSnapshot {

    private final long revision;
    private final long specGeneration;
    private final List<SocketPartOutcome> outcomes;
    private final String canonical;

    SocketSnapshot(long revision, long specGeneration, List<SocketPartOutcome> outcomes, String canonical) {
        this.revision = revision;
        this.specGeneration = specGeneration;
        this.outcomes = Collections.unmodifiableList(new ArrayList<SocketPartOutcome>(outcomes));
        this.canonical = canonical;
    }

    public long getRevision() {
        return revision;
    }

    public long getSpecGeneration() {
        return specGeneration;
    }

    public List<SocketPartOutcome> getOutcomes() {
        return outcomes;
    }

    String canonicalString() {
        return canonical;
    }
}
