package dev.stannismod.stellurgy.space;

/** A store remains on disk; its visit record and GC eligibility must be retained. */
public final class CellStoreDeletionException extends RuntimeException {
    public CellStoreDeletionException(String cellKey) {
        super("Cell store was not deleted: " + cellKey);
    }
}
