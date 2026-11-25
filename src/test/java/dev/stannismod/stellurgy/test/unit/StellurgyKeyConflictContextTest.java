package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.client.StellurgyKeyConflictContext;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraftforge.client.settings.KeyConflictContext;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pins the conflict-resolution contract of {@link StellurgyKeyConflictContext} that the
 * Controls screen relies on (and that the client e2e tests, which only exercise
 * runtime firing, can't observe): PILOTING and NOT_PILOTING must be mutually
 * exclusive so two bindings sharing a key — one in each context — are never
 * flagged as conflicting.
 *
 * <p>{@code conflicts()} is pure and does not touch the client, so this stays a
 * deterministic unit test; the "which context is active when" half is covered by
 * the real-client {@code FreeFlightModeTest} key-conflict cases.
 */
public class StellurgyKeyConflictContextTest {

    /** Each scope recognises another binding in the same scope. */
    @Pins("INV-CLR-08")
    @Test
    public void eachContextConflictsWithItself() {
        assertTrue(StellurgyKeyConflictContext.PILOTING.conflicts(StellurgyKeyConflictContext.PILOTING));
        assertTrue(StellurgyKeyConflictContext.NOT_PILOTING.conflicts(StellurgyKeyConflictContext.NOT_PILOTING));
    }

    /** The two complementary cockpit scopes never contend for one key. */
    @Pins("INV-CLR-08")
    @RedWitness(member = "StellurgyKeyConflictContext#conflicts",
            at = "return this == other || other == KeyConflictContext.IN_GAME;", replacedBy = "return true;",
            fails = "the flight and on-foot scopes stay mutually exclusive", on = "2026-11-25")
    @Test
    public void pilotingAndNotPilotingNeverConflict() {
        // The whole point: a steering key (PILOTING) and the vanilla key it
        // overrides (NOT_PILOTING) coexist on one key with no conflict warning.
        assertFalse("the flight and on-foot scopes stay mutually exclusive",
                StellurgyKeyConflictContext.PILOTING.conflicts(StellurgyKeyConflictContext.NOT_PILOTING));
        assertFalse("the flight and on-foot scopes stay mutually exclusive",
                StellurgyKeyConflictContext.NOT_PILOTING.conflicts(StellurgyKeyConflictContext.PILOTING));
    }

    /** Forge uses the IN_GAME relationship to decide whether held modifiers suppress an unmodified key. */
    @Pins("INV-CLR-08")
    @RedWitness(member = "StellurgyKeyConflictContext#conflicts",
            at = "return this == other || other == KeyConflictContext.IN_GAME;", replacedBy = "return this == other;",
            fails = "game contexts preserve unmodified keys with held modifiers", on = "2026-11-25")
    @Test
    public void onFootAndPilotScopesKeepVanillaModifierMatching() {
        assertTrue("game contexts preserve unmodified keys with held modifiers",
                StellurgyKeyConflictContext.PILOTING.conflicts(KeyConflictContext.IN_GAME));
        assertTrue("game contexts preserve unmodified keys with held modifiers",
                StellurgyKeyConflictContext.NOT_PILOTING.conflicts(KeyConflictContext.IN_GAME));
        doesNotClaimConflictWithForgeBuiltInContexts(KeyConflictContext.GUI);
    }

    private void doesNotClaimConflictWithForgeBuiltInContexts(KeyConflictContext... excludedContexts) {
        for (KeyConflictContext excluded : excludedContexts) {
            assertFalse("game scopes do not take GUI-specific keys", StellurgyKeyConflictContext.PILOTING.conflicts(excluded));
            assertFalse("game scopes do not take GUI-specific keys", StellurgyKeyConflictContext.NOT_PILOTING.conflicts(excluded));
        }
    }
}
