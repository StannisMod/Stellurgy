package dev.stannismod.stellurgy.test.server.galacticraft;

import com.github.stannismod.forge.testing.junit.AbstractHeadlessServerTest;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertTrue;

/**
 * The mod's GalactiCraft branch, on a server that has GalactiCraft Legacy loaded (the
 * {@code testServerGalacticraft} task, the only one whose children carry the mod): with the mod present and
 * {@code overrideGCAir} at its default (on), GalactiCraft's suffocation is the mod's to cancel, because the
 * mod manages the air itself.
 *
 * <p>The act is GalactiCraft's own pre-suffocation event, posted for the headless player on the Forge bus as
 * GalactiCraft's oxygen tick posts it ({@code galacticraft suffocate}); whether it is cancelled is decided by
 * whoever subscribed. Not seen: GalactiCraft's own oxygen tick reaching that post (the probe posts it), a
 * suffocating entity that is no player, and the switch turned off -- the other half of the gate.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.JVM_PROPERTY)
public class GalacticraftAirOverrideTest extends AbstractHeadlessServerTest {

    /** Pins INV-MODC-03, its live half: with GalactiCraft loaded and the override on, its suffocation is cancelled. */
    @Test
    @Pins("INV-MODC-03")
    @RedWitness(member = "GalacticCraftHandler#GCSuffocationEvent", at = "event.setCanceled(true);", replacedBy = "",
            fails = "GalactiCraft's suffocation of a player was not cancelled", on = "2026-10-26")
    public void withGalacticraftLoadedItsSuffocationOfAPlayerIsCancelled() throws Exception {
        Reply player = Reply.of(String.join("\n",
                client().act("stellurgytest player ensure-fake 0 0 100 0"))).requireOk("the headless player stands");
        Reply suffocate = Reply.of(String.join("\n", client().act("stellurgytest galacticraft suffocate")));
        requireArranged("the server of this task must have GalactiCraft loaded: " + suffocate + " (player " + player
                + ")", suffocate.bool("loaded"));
        assertTrue("GalactiCraft's suffocation of a player was not cancelled: " + suffocate,
                suffocate.ok() && suffocate.bool("cancelled"));
    }
}
