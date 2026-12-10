package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.integration.dh.OwnedMigration;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/** The retirement law without Minecraft: queued/completed work, repeated closure, and failed work. */
public class OwnedMigrationTest {
    @Pins("INV-SPC-23")
    @RedWitness(member = "OwnedMigration#close", at = "task.run();",
            replacedBy = "if (!task.isDone()) return;",
            fails = "INV-SPC-23", on = "2026-11-04")
    @Test
    public void queuedAndCompletedWorkRetireExactlyOnce() {
        for (boolean alreadyRan : new boolean[] {false, true}) {
            List<String> order = new ArrayList<>();
            OwnedMigration migration = new OwnedMigration(() -> order.add("migration"),
                    () -> order.add("release"));
            if (alreadyRan) {
                migration.run();
            }
            migration.close();
            migration.close();
            assertEquals("INV-SPC-23: work precedes its one resource release; alreadyRan=" + alreadyRan,
                    Arrays.asList("migration", "release"), order);
            migration.run();
            assertEquals("INV-SPC-23: an executor reaching retired work cannot repeat it",
                    Arrays.asList("migration", "release"), order);
        }
    }

    @Pins("INV-SPC-23")
    @RedWitness(member = "OwnedMigration#OwnedMigration", at = "resource.close();", replacedBy = ";",
            fails = "INV-SPC-23", on = "2026-11-04")
    @Test
    public void failedWorkReleasesItsResourceAndReportsFailure() {
        for (boolean alreadyRan : new boolean[] {false, true}) {
            List<String> order = new ArrayList<>();
            IllegalArgumentException failure = new IllegalArgumentException("migration failed");
            OwnedMigration migration = new OwnedMigration(() -> {
                order.add("migration");
                throw failure;
            }, () -> order.add("release"));
            if (alreadyRan) {
                migration.run();
            }
            try {
                migration.close();
                fail("INV-SPC-23: failed migration must be reported");
            } catch (IllegalStateException expected) {
                assertSame("INV-SPC-23: report the migration's cause", failure, expected.getCause());
            }
            assertEquals("INV-SPC-23: failed work releases its resource; alreadyRan=" + alreadyRan,
                    Arrays.asList("migration", "release"), order);
        }
    }
}
