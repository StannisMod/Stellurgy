package dev.stannismod.stellurgy.client.render.socket.variable;

/**
 * Per-host client revision gate. Owns the decision of which generated revision (if any) may be drawn
 * and suppress real blocks. Guarantees:
 *  - lastNotifiedRevision never decreases and only moves on a strictly newer valid notice;
 *  - a strictly newer notice immediately clears active state (real blocks shown while baking);
 *  - active state is set only by a bake completion matching current notified revision AND hash with
 *    valid=true, and activeRevision/activeHash always equal lastNotified* whenever isActive();
 *  - stale notices, conflicting duplicates, superseded bake completions and failed bakes never
 *    publish a partial or rolled-back model.
 */
public final class VariableRevisionGate {

    public enum NoticeResult {
        IGNORED_INVALID_REVISION,
        IGNORED_STALE,
        IGNORED_DUPLICATE_CONFLICT,
        UNCHANGED_ALREADY_ACTIVE,
        PENDING_CAPTURE
    }

    public enum BakeResult {
        APPLIED,
        IGNORED_SUPERSEDED,
        REJECTED_INVALID
    }

    private long lastNotifiedRevision;
    private long lastNotifiedHash;
    private long activeRevision;
    private long activeHash;

    public VariableRevisionGate() {
        lastNotifiedRevision = 0L;
        lastNotifiedHash = 0L;
        activeRevision = 0L;
        activeHash = 0L;
    }

    public NoticeResult onNotice(long revision, long hash) {
        if (revision <= 0L) {
            return NoticeResult.IGNORED_INVALID_REVISION;
        }
        if (revision < lastNotifiedRevision) {
            return NoticeResult.IGNORED_STALE;
        }
        if (revision == lastNotifiedRevision) {
            if (hash != lastNotifiedHash) {
                return NoticeResult.IGNORED_DUPLICATE_CONFLICT;
            }
            if (activeRevision == lastNotifiedRevision && activeHash == lastNotifiedHash) {
                return NoticeResult.UNCHANGED_ALREADY_ACTIVE;
            }
            return NoticeResult.PENDING_CAPTURE;
        }
        lastNotifiedRevision = revision;
        lastNotifiedHash = hash;
        activeRevision = 0L;
        activeHash = 0L;
        return NoticeResult.PENDING_CAPTURE;
    }

    public BakeResult onBakeResult(long forRevision, long contentHash, boolean valid) {
        if (forRevision != lastNotifiedRevision || contentHash != lastNotifiedHash
                || forRevision <= 0L) {
            return BakeResult.IGNORED_SUPERSEDED;
        }
        if (!valid) {
            activeRevision = 0L;
            activeHash = 0L;
            return BakeResult.REJECTED_INVALID;
        }
        activeRevision = forRevision;
        activeHash = contentHash;
        return BakeResult.APPLIED;
    }

    /** Drops active state (cache disposal, resource reload, replica drift) keeping lastNotified*. */
    public void invalidateActive() {
        activeRevision = 0L;
        activeHash = 0L;
    }

    /** Full reset for a host being removed/disposed so a new instance may start at any revision >= 1. */
    public void reset() {
        lastNotifiedRevision = 0L;
        lastNotifiedHash = 0L;
        activeRevision = 0L;
        activeHash = 0L;
    }

    public boolean isActive() {
        return activeRevision != 0L && activeRevision == lastNotifiedRevision
                && activeHash == lastNotifiedHash;
    }

    public long getLastNotifiedRevision() {
        return lastNotifiedRevision;
    }

    public long getLastNotifiedHash() {
        return lastNotifiedHash;
    }

    public long getActiveRevision() {
        return activeRevision;
    }

    public long getActiveHash() {
        return activeHash;
    }
}
