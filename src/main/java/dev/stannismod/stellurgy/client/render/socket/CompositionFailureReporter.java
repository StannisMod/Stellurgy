package dev.stannismod.stellurgy.client.render.socket;

import java.util.List;

/**
 * Announces resolution failures once per composition revision to a caller-supplied sink. Empty-slot
 * occupant absences and fully resolved snapshots are never reported as failures.
 */
public final class CompositionFailureReporter {

    public interface FailureSink {
        void warn(String message);
    }

    private long lastLoggedRevision = -1L;

    public boolean reportIfNewRevision(SocketSnapshot snapshot, FailureSink sink) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot: must be non-null");
        }
        if (sink == null) {
            throw new IllegalArgumentException("sink: must be non-null");
        }
        List<SocketPartOutcome> outcomes = snapshot.getOutcomes();
        StringBuilder failures = new StringBuilder();
        int failedCount = 0;
        for (SocketPartOutcome o : outcomes) {
            if (!o.isSuccess() && !SocketPartOutcome.REASON_EMPTY_OCCUPANT.equals(o.getReasonCode())) {
                if (failures.length() > 0) {
                    failures.append(", ");
                }
                failures.append(o.getSocketId()).append('[').append(o.getReasonCode()).append(']');
                failures.append(String.valueOf(o.getKey()));
                failedCount++;
            }
        }
        if (failedCount == 0) {
            return false;
        }
        if (snapshot.getRevision() == lastLoggedRevision) {
            return false;
        }
        lastLoggedRevision = snapshot.getRevision();
        sink.warn("Socket composition failures at revision " + snapshot.getRevision() + ": " + failures);
        return true;
    }
}
