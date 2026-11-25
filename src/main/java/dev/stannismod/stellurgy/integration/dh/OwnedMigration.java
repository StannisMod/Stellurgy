package dev.stannismod.stellurgy.integration.dh;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** A queued migration and its resource retire together, even if unloading overtakes its executor. */
public final class OwnedMigration implements Runnable, AutoCloseable {
    private final FutureTask<Void> task;

    public OwnedMigration(Runnable migration, AutoCloseable resource) {
        task = new FutureTask<>(() -> {
            try {
                migration.run();
            } finally {
                resource.close();
            }
            return null;
        });
    }

    @Override
    public void run() {
        task.run();
    }

    @Override
    public void close() {
        // FutureTask runs once: a queued job is drained here; a running job keeps its executor.
        task.run();
        boolean interrupted = false;
        try {
            for (;;) {
                try {
                    task.get();
                    return;
                } catch (InterruptedException e) {
                    interrupted = true;
                } catch (ExecutionException e) {
                    throw new IllegalStateException("LOD migration did not retire successfully", e.getCause());
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
