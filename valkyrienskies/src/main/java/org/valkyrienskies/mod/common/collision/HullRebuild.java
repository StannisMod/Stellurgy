package org.valkyrienskies.mod.common.collision;

/**
 * Game-thread hull snapshots handed to the physics thread. A local edit is adopted at the next step;
 * a full bake runs on the supplied executor while the preceding complete grid remains usable.
 * No task retains a world, chunk or mutable block collection.
 */
public final class HullRebuild {
    private final java.util.concurrent.Executor executor;
    private final double band;
    private final java.util.function.Consumer<Throwable> failed;
    /** Game thread writes, physics reads once at a step boundary. */
    private volatile Pending pending;
    /** Physics writes, game reads once when marking a changed region. */
    private volatile Published published;
    /** Physics-thread state, never read by a bake task or the game thread. */
    private Pending handled;
    private Pending baking;
    private java.util.concurrent.FutureTask<HullDistance> flight;

    private static final class Published {
        private final HullDistance.Snapshot snapshot;
        private final HullDistance grid;

        Published(HullDistance.Snapshot snapshot, HullDistance grid) {
            this.snapshot = snapshot;
            this.grid = grid;
        }
    }

    private static final class Pending {
        private final Published base;
        private final HullDistance.Snapshot snapshot;
        private final int[] changed;

        Pending(Published base, HullDistance.Snapshot snapshot) {
            this.base = base;
            this.snapshot = snapshot;
            this.changed = snapshot.isEmpty() ? null : snapshot.changedFrom(base == null ? null : base.snapshot);
        }
    }

    public HullRebuild(java.util.concurrent.Executor executor, double band,
                       java.util.function.Consumer<Throwable> failed) {
        this.executor = java.util.Objects.requireNonNull(executor, "bake executor");
        this.failed = java.util.Objects.requireNonNull(failed, "bake failure reporter");
        if (!(band > 0.0D)) {
            throw new IllegalArgumentException("hull distance band " + band);
        }
        this.band = band;
    }

    /** Game thread: classify the whole envelope and mark its changes against one published grid. */
    public void publish(HullDistance.Snapshot snapshot) {
        Published base = published;
        pending = new Pending(base, java.util.Objects.requireNonNull(snapshot, "hull snapshot"));
    }

    /** Physics thread, before forces or collision: returns one whole grid, or null for an empty/unbaked hull. */
    public HullDistance step() {
        Pending next = pending;
        if (flight != null) {
            if (!flight.isDone()) {
                return published == null ? null : published.grid;
            }
            try {
                published = new Published(baking.snapshot, flight.get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failed.accept(e);
            } catch (java.util.concurrent.ExecutionException e) {
                failed.accept(e.getCause());
            }
            handled = baking;
            flight = null;
            baking = null;
        }
        if (next == null || next == handled) {
            return published == null ? null : published.grid;
        }
        Published current = published;
        if (next.snapshot.isEmpty()) {
            published = new Published(next.snapshot, null);
            handled = next;
            return null;
        }
        // A bake may have completed since the game thread marked this edit. Compare against the grid now
        // serving physics; replaying a region marked against its predecessor could lose an intervening edit.
        int[] changed = next.base == current ? next.changed
                : next.snapshot.changedFrom(current == null ? null : current.snapshot);
        if (changed == null) {
            published = new Published(next.snapshot, current.grid);
            handled = next;
        } else if (current != null && current.grid != null && current.grid.containsBand(next.snapshot)
                && current.grid.isLocal(changed)) {
            published = new Published(next.snapshot, current.grid.rebake(next.snapshot, changed));
            handled = next;
        } else {
            final HullDistance.Snapshot target = next.snapshot;
            final double bakeBand = band;
            flight = new java.util.concurrent.FutureTask<>(() -> target.bake(bakeBand));
            baking = next;
            try {
                executor.execute(flight);
            } catch (java.util.concurrent.RejectedExecutionException e) {
                flight = null;
                baking = null;
                handled = next;
                failed.accept(e);
            }
        }
        return published == null ? null : published.grid;
    }
}
