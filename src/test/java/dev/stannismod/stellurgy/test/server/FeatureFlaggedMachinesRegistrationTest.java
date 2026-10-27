package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.junit.AbstractMechanicsTest;
import com.github.stannismod.forge.testing.server.RealDedicatedServerHarness;
import com.github.stannismod.forge.testing.server.ServerRoot;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.client.GameDirSeed;
import dev.stannismod.stellurgy.test.contract.OwnBoot;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * Which of the four feature-flagged machines a server has, decided by the flags it boots with: the
 * terraformer, the gravity machine, the orbital laser drill and the orbital registry (INV-MISC-04).
 *
 * <p>OWN BOOT: the flags are read once, while the mod registers its blocks, so the file the server starts
 * from IS the subject — two boots over two game directories, one as the game ships (every flag on) and one
 * with all four off. Each machine is asked of the live block registry by the name it registers under, and
 * of the item registry for the block's item, which is what a player could ever hold.</p>
 *
 * <p>Not seen here: the tile-entity registrations, the clause's "+TE" half — with all four flags off, three
 * of the four tile classes are still registered (only the gravity machine's registration reads its flag), so
 * this class pins the blocks and items alone; and a world saved with a machine and booted with its flag
 * off.</p>
 */
@OwnBoot(reason = OwnBoot.Reason.STARTUP_FILE)
public class FeatureFlaggedMachinesRegistrationTest extends AbstractMechanicsTest {

    /** Each flag's Forge spelling in {@code stellurgy.cfg}'s {@code general} section, and the block it gates. */
    private static final String[][] FLAGGED = {
            {"B:EnableTerraforming", "stellurgy:terraformer"},
            {"B:enableGravityMachine", "stellurgy:gravitymachine"},
            {"B:EnableLaserDrill", "stellurgy:spacelaser"},
            {"B:EnableOrbitalRegistry", "stellurgy:orbitalregistry"},
    };

    @Pins("INV-MISC-04")
    @RedWitness(member = "StellurgyConfiguration#loadPreInit",
            at = "\"EnableLaserDrill\", true, \"Enable the laser drill.\").getBoolean();",
            replacedBy = "\"EnableLaserDrill\", true, \"Enable the laser drill.\").getBoolean() || Boolean.TRUE;",
            fails = "with its flag off, a flagged machine is in no registry", on = "2026-10-26")
    @Test
    public void aFlaggedMachineExistsOnlyWhenItsFlagIsOn() throws Exception {
        GameDirSeed allOff = new GameDirSeed();
        for (String[] flag : FLAGGED) {
            allOff.config("general", flag[0], false, getClass());
        }
        Map<String, String> shipped = registered(ServerRoot.fresh("forge-server-flags-on-"));
        Map<String, String> off = registered(ServerRoot.fresh("forge-server-flags-off-").seed(allOff));

        Map<String, String> expectedOn = new LinkedHashMap<>();
        Map<String, String> expectedOff = new LinkedHashMap<>();
        for (String[] flag : FLAGGED) {
            expectedOn.put(flag[1], "block+item");
            expectedOff.put(flag[1], "none");
        }
        // The positive half on the same instrument: as the game ships, every one of the four is there.
        assertEquals("as the game ships, every flagged machine is registered", expectedOn, shipped);
        assertEquals("with its flag off, a flagged machine is in no registry", expectedOff, off);
    }

    /** Boot once over {@code root} and ask each flagged machine's block and item of the live registries. */
    private Map<String, String> registered(ServerRoot root) throws Exception {
        Map<String, String> found = new LinkedHashMap<>();
        try (RealDedicatedServerHarness harness = RealDedicatedServerHarness.startWith(harnessBoot(), root, true)) {
            for (String[] flag : FLAGGED) {
                String block = "stellurgytest registry has block " + flag[1];
                String item = "stellurgytest item check " + flag[1];
                boolean hasBlock = Reply.of(block, String.join("\n", harness.client().read(block)))
                        .requireOk("the block registry asked").bool("registered");
                boolean hasItem = Reply.of(item, String.join("\n", harness.client().read(item))).bool("registered");
                found.put(flag[1], hasBlock && hasItem ? "block+item" : hasBlock ? "block" : hasItem ? "item" : "none");
            }
        }
        return found;
    }
}
