package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Publishes immutable socket snapshots whose revision starts at 1 and advances by exactly one on each
 * changed canonical content or visual-spec generation, and never advances on equal content.
 */
public final class SocketRevisionTracker {

    private final List<String> declaredSocketIds;
    private SocketSnapshot currentSnapshot;

    public SocketRevisionTracker(List<SocketSpec> declaredSockets) {
        if (declaredSockets == null || declaredSockets.isEmpty()) {
            throw new IllegalArgumentException("declaredSockets: must be non-empty");
        }
        List<String> ids = new ArrayList<String>(declaredSockets.size());
        Set<String> seen = new HashSet<String>();
        for (SocketSpec spec : declaredSockets) {
            if (spec == null) {
                throw new IllegalArgumentException("declaredSockets: elements must be non-null");
            }
            String id = spec.getId();
            if (!seen.add(id)) {
                throw new IllegalArgumentException("declaredSockets: duplicate socket id " + id);
            }
            ids.add(id);
        }
        this.declaredSocketIds = Collections.unmodifiableList(ids);
    }

    public SocketSnapshot advance(long specGeneration, Map<String, SocketPartOutcome> outcomesBySocketId) {
        if (outcomesBySocketId == null) {
            throw new IllegalArgumentException("outcomesBySocketId: must be non-null");
        }
        List<SocketPartOutcome> ordered = new ArrayList<SocketPartOutcome>(declaredSocketIds.size());
        for (String id : declaredSocketIds) {
            SocketPartOutcome outcome = outcomesBySocketId.get(id);
            if (outcome == null) {
                throw new IllegalArgumentException("outcomesBySocketId: missing outcome for socket " + id);
            }
            ordered.add(outcome);
        }
        List<String> sortedIds = new ArrayList<String>(declaredSocketIds);
        Collections.sort(sortedIds);
        StringBuilder sb = new StringBuilder();
        sb.append(specGeneration).append('|');
        for (String id : sortedIds) {
            sb.append(id.length()).append(':').append(id).append('=');
            String ident = outcomesBySocketId.get(id).outcomeIdentity();
            sb.append(ident.length()).append(':').append(ident).append(';');
        }
        String canonical = sb.toString();
        if (currentSnapshot != null && currentSnapshot.canonicalString().equals(canonical)) {
            return currentSnapshot;
        }
        long nextRevision = currentSnapshot == null ? 1L : currentSnapshot.getRevision() + 1L;
        currentSnapshot = new SocketSnapshot(nextRevision, specGeneration, ordered, canonical);
        return currentSnapshot;
    }
}
