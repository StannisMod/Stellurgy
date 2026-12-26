package dev.stannismod.stellurgy.client.render.socket.variable;

/**
 * Per-composition-instance monotonic revision source on the server. Instance field on the tile that
 * owns the composition walk; never written to NBT or any all-or-nothing snapshot. Starts at revision 1
 * on its first observation and advances by exactly 1 only when the canonical content hash changes.
 */
public final class RevisionProducer {

    private long currentRevision;
    private long currentHash;
    private boolean observed;

    public RevisionProducer() {
        this.currentRevision = 0L;
        this.currentHash = 0L;
        this.observed = false;
    }

    /** Records one canonical member-set hash and returns the revision after this observation. */
    public long observe(long contentHash) {
        if (!observed) {
            observed = true;
            currentHash = contentHash;
            currentRevision = 1L;
        } else if (contentHash != currentHash) {
            currentHash = contentHash;
            currentRevision += 1L;
        }
        return currentRevision;
    }

    /** Current revision, or 0 when no walk has been observed yet. */
    public long currentRevision() {
        return currentRevision;
    }

    public long currentHash() {
        return currentHash;
    }

    public boolean hasObserved() {
        return observed;
    }
}
