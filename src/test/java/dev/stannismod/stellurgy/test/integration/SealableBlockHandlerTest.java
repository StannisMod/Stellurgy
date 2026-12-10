package dev.stannismod.stellurgy.test.integration;

import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.util.SealableBlockHandler;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.init.Blocks;
import org.junit.BeforeClass;
import org.junit.Test;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * SealableBlockHandler — pure list-management logic.
 *
 * The world-level seal check ({@code isBlockSealed}) needs a real World and is
 * exercised in scenario tests. Here we only cover allow/ban list
 * mutation and {@code loadDefaultData}.
 *
 * <p>Each test builds its own handler, so nothing it lists reaches the game's
 * {@link SealableBlockHandler#INSTANCE} or another test.</p>
 */
public class SealableBlockHandlerTest {

    private final SealableBlockHandler handler = new SealableBlockHandler();

    @BeforeClass
    public static void bootstrap() throws Exception {
        MinecraftBootstrap.ensure();
    }

    /** Pins INV-SEAL-01 (default banned materials load, allow-list overrides detection, ban-list overrides allow, re-adding does not duplicate). */
    @Pins("INV-SEAL-01")
    @Test
    public void defaultSealableBlocksLoaded() throws Exception {
        handler.loadDefaultData();

        // The set explicitly enumerated in loadDefaultData() must end up on the ban list.
        assertTrue(handler.isMaterialBanned(Material.AIR));
        assertTrue(handler.isMaterialBanned(Material.FIRE));
        assertTrue(handler.isMaterialBanned(Material.LEAVES));
        assertTrue(handler.isMaterialBanned(Material.WEB));
        assertTrue(handler.isMaterialBanned(Material.PLANTS));
        assertTrue(handler.isMaterialBanned(Material.CACTUS));
        assertTrue(handler.isMaterialBanned(Material.PORTAL));
        assertTrue(handler.isMaterialBanned(Material.VINE));
        assertTrue(handler.isMaterialBanned(Material.SPONGE));
        assertTrue(handler.isMaterialBanned(Material.SAND));
        // Stone is sealable, must NOT be banned by default.
        assertFalse(handler.isMaterialBanned(Material.ROCK));
    }

    /** Pins INV-SEAL-01 (default banned materials load, allow-list overrides detection, ban-list overrides allow, re-adding does not duplicate). */
    @Pins("INV-SEAL-01")
    @RedWitness(member = "SealableBlockHandler#addSealableBlock", at = "blockBanList.remove(block);", replacedBy = "",
            fails = "addSealableBlock must remove the block from the ban list", on = "2026-10-19")
    @Test
    public void whitelistOverridesDetection() throws Exception {
        Block target = Blocks.LEAVES;

        // First put it on the ban list…
        handler.addUnsealableBlock(target);
        assertTrue(handler.isBlockBanned(target));

        // …then overriding via addSealableBlock must remove it from the ban list.
        handler.addSealableBlock(target);
        assertFalse("addSealableBlock must remove the block from the ban list",
                handler.isBlockBanned(target));
        assertTrue("addSealableBlock must put the block onto the allow list",
                handler.getOverriddenSealableBlocks().contains(target));
    }

    /** Pins INV-SEAL-01 (default banned materials load, allow-list overrides detection, ban-list overrides allow, re-adding does not duplicate). */
    @Pins("INV-SEAL-01")
    @Test
    public void blacklistOverridesDetection() throws Exception {
        Block target = Blocks.STONE;

        handler.addSealableBlock(target);
        assertTrue(handler.getOverriddenSealableBlocks().contains(target));

        handler.addUnsealableBlock(target);
        assertTrue(handler.isBlockBanned(target));
        assertFalse("addUnsealableBlock must remove the block from the allow list",
                handler.getOverriddenSealableBlocks().contains(target));
    }

    /** Pins INV-SEAL-01 (default banned materials load, allow-list overrides detection, ban-list overrides allow, re-adding does not duplicate). */
    @Pins("INV-SEAL-01")
    @Test
    public void addingSameBlockTwiceDoesNotDuplicate() throws Exception {
        Block target = Blocks.GRAVEL;

        handler.addSealableBlock(target);
        handler.addSealableBlock(target);

        // Allow list contains the block exactly once.
        long count = handler.getOverriddenSealableBlocks().stream()
                .filter(b -> b == target)
                .count();
        // assertEquals(long, long) is unambiguous, so explicit cast.
        org.junit.Assert.assertEquals(1L, count);
    }

    /**
     * INV-SEAL-02: the allow list and the ban list never both hold a block — adding a block to one takes
     * it off the other, so the last word about a block is the one in force.
     *
     * <p>Swept over every sequence of one to four calls on two blocks (each call an allow or a ban of
     * either), on a fresh handler per sequence; after each call the block it named is judged. Regions
     * counted at the call: an allow of a block that was banned, and a ban of a block that was allowed —
     * the two cases where the other list holds the block when the call arrives.</p>
     */
    @Pins("INV-SEAL-02")
    @RedWitness(verdict = "allow lifts the ban", member = "SealableBlockHandler#addSealableBlock",
            at = "blockBanList.remove(block);", replacedBy = "",
            fails = "INV-SEAL-02 allow lifts the ban:", on = "2026-10-21")
    @RedWitness(verdict = "ban lifts the allow", member = "SealableBlockHandler#addUnsealableBlock",
            at = "blockAllowList.remove(block);", replacedBy = "",
            fails = "INV-SEAL-02 ban lifts the allow:", on = "2026-10-21")
    @Test
    public void aBlockIsNeverOnTheAllowAndTheBanListAtOnce() {
        Block[] blocks = {Blocks.STONE, Blocks.GLASS};
        int allowsOfABannedBlock = 0;
        int bansOfAnAllowedBlock = 0;
        int sequences = 0;

        for (int length = 1; length <= 4; length++) {
            int count = 1 << (2 * length);
            for (int code = 0; code < count; code++) {
                SealableBlockHandler fresh = new SealableBlockHandler();
                StringBuilder history = new StringBuilder();
                int rest = code;
                for (int call = 0; call < length; call++) {
                    Block block = blocks[rest & 1];
                    boolean allow = (rest & 2) != 0;
                    rest >>= 2;
                    boolean wasBanned = fresh.isBlockBanned(block);
                    boolean wasAllowed = fresh.getOverriddenSealableBlocks().contains(block);
                    history.append(allow ? " allow " : " ban ").append(block.getRegistryName());
                    if (allow) {
                        allowsOfABannedBlock += wasBanned ? 1 : 0;
                        fresh.addSealableBlock(block);
                        requireArranged("the allow took, after" + history,
                                fresh.getOverriddenSealableBlocks().contains(block));
                        assertFalse("INV-SEAL-02 allow lifts the ban: still banned after" + history,
                                fresh.isBlockBanned(block));
                    } else {
                        bansOfAnAllowedBlock += wasAllowed ? 1 : 0;
                        fresh.addUnsealableBlock(block);
                        requireArranged("the ban took, after" + history, fresh.isBlockBanned(block));
                        assertFalse("INV-SEAL-02 ban lifts the allow: still allowed after" + history,
                                fresh.getOverriddenSealableBlocks().contains(block));
                    }
                }
                sequences++;
            }
        }

        requireArranged("sequences were played, got " + sequences, sequences > 0);
        requireArranged("an allow met a banned block, got " + allowsOfABannedBlock, allowsOfABannedBlock > 0);
        requireArranged("a ban met an allowed block, got " + bansOfAnAllowedBlock, bansOfAnAllowedBlock > 0);
    }
}
