package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/**
 * Orbital Laser Drill MINING-mode dispatch.
 *
 * <p>Production: {@link
 * dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.MiningDrill#performOperation}
 * breaks the opaque blocks in the laser's 3×3 column, collects their
 * {@code Block.getDrops} output, and clears them to air (then descends the
 * column). The drops feed the drill's output hatches &rarr; adjacent inventory.</p>
 *
 * <p>Pinned (player-visible): a MINING-mode drill fired over a solid ore
 * block removes that block and yields its drop. This is the mode-dispatch
 * contract — MINING produces resource drops, distinct from the terraforming
 * mode (which replaces blocks). Driven via the {@code /stellurgytest infra
 * laserdrill-mine} probe, which exercises the real {@code MiningDrill
 * .performOperation} with a laser node positioned on the target block,
 * bypassing only the multiblock-assembly + energy + spiral-walk fixture
 * (none of which is the contract under test here).</p>
 *
 * <p>Band/end-state pins only: "&gt;0 drops produced" + "target removed" +
 * "drop item matches the mined block" — NOT an exact drop count or the
 * spiral order (impl details).</p>
 */
public class OrbitalLaserDrillModeDispatchTest extends AbstractSharedServerTest {

    // High above terrain so the descend-loop walks air and the only mined
    // block is the one we place.
    private static final int X = 6400;
    private static final int Y = 150;
    private static final int Z = 6400;

    /** Pins INV-MBM-04 (mining mode breaks the target block and yields its drop). */
    @Pins("INV-MBM-04")
    @RedWitness(member = "MiningDrill#performOperation", at = "stacks.addAll(items);",
            replacedBy = "",
            fails = "mining drill must yield the mined block's drop", on = "2026-10-19")
    @Test
    public void miningModeBreaksTargetBlockAndYieldsItsDrop() throws Exception {
        String resp = act("stellurgytest infra laserdrill-mine 0 "
                + X + " " + Y + " " + Z + " minecraft:iron_ore").raw();

        assertTrue("probe must succeed: " + resp, Reply.of(resp).ok());

        // The mined iron_ore block drops itself in 1.12 (BlockOre for
        // iron/gold drops the block item, not an ingot). Contract: the drill
        // produced the block's drop.
        // MEMBERSHIP of the drops list, asked of the list. As a substring it was also satisfied
        // by the id the CALLER passed being echoed anywhere in the reply — which this verb does
        // on its unknown-block refusal — so a drill that dropped nothing could still pass.
        assertTrue("mining drill must yield the mined block's drop "
                        + "(player-visible: drill produces resources from the "
                        + "column); resp=" + resp,
                Reply.of("stellurgytest infra laserdrill-mine", resp)
                        .holdsText("dropItems", "minecraft:iron_ore"));

        // Contract: the target block was removed from the world.
        assertTrue("mining drill must remove the target block (set to air); "
                        + "resp=" + resp,
                Reply.of(resp).bool("centerRemoved"));

        // Band-pin: strictly more than zero items produced.
        assertTrue("drop count must be > 0; resp=" + resp,
                !(Reply.of(resp).integer("dropCount") == 0));
    }

    /**
     * A drill whose saved mode is anything but SINGLE comes back from its save as SINGLE once the server
     * runs void mining — the NBT-read half of INV-MBM-02.
     *
     * <p>The saved SPIRAL is made the way a world gets one: the drill is built while the config mines the
     * planet ({@code laserDrillPlanet} on), its screen's mode packet (id 14, {@code mode}, centre x, z) asks
     * for SPIRAL, and the save then holds it. The config is then switched to void mining — what a pack whose
     * setting changed between two sessions does; the setting is read when a drill tile is constructed, so a
     * runtime switch followed by a reload is that change — and the drill's chunk is dropped and read back,
     * which builds a fresh tile from the save. The control reloads once BEFORE the switch: the save read
     * back under planet mining must still say SPIRAL, or the reload re-read nothing.</p>
     *
     * <p>The mode is read as the tile's own {@code writeToNBT} writes it ({@code client tile-byte … mode}),
     * which is what the next save holds. Not seen here: the client's half (a client receiving the sync
     * packet, id 11, coerces too) — this tier has no client — and a drill that is formed or running.</p>
     */
    @Pins("INV-MBM-02")
    @RedWitness(member = "TileOrbitalLaserDrill#readFromNBT", at = "mode = MODE.SINGLE;", replacedBy = "",
            fails = "a void-mining server reads a drill saved in SPIRAL back as SINGLE", on = "2026-10-26")
    @Test
    public void aVoidMiningServerReadsASavedSpiralDrillBackAsSingle() throws Exception {
        int spiral = dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill.MODE.SPIRAL.ordinal();
        int single = dev.stannismod.stellurgy.tile.multiblock.orbitallaserdrill.TileOrbitalLaserDrill.MODE.SINGLE.ordinal();
        dev.stannismod.stellurgy.test.FixtureSite site = clearedSite(1, 2, "the drill controller");
        String at = site.dim + " " + site.x + " " + site.y + " " + site.z;
        boolean planetMiningBefore = read("stellurgytest config get laserDrillPlanet").bool("value");
        try {
            arrange("stellurgytest config set laserDrillPlanet true").requireOk("planet mining on");
            act("stellurgytest player ensure-fake " + site.dim + " " + site.x + " " + (site.y + 1) + " " + site.z)
                    .requireOk("the headless player beside the drill");
            arrange("stellurgytest place " + at + " stellurgy:spacelaser").requireOk("the drill controller");
            act("stellurgytest client machine " + at + " 14 int:" + spiral + " int:0 int:0")
                    .requireOk("the screen's mode packet asking for SPIRAL");
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "a planet-mining drill must hold the SPIRAL its screen asked for",
                    savedMode(at) == spiral);

            reload(site);
            int controlMode = savedMode(at);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "read back under planet mining, the save must still say SPIRAL (" + controlMode
                            + "), or the reload re-read nothing", controlMode == spiral);

            arrange("stellurgytest config set laserDrillPlanet false").requireOk("void mining on");
            reload(site);
            org.junit.Assert.assertEquals("a void-mining server reads a drill saved in SPIRAL back as SINGLE",
                    single, savedMode(at));
        } finally {
            arrange("stellurgytest config set laserDrillPlanet " + planetMiningBefore);
            arrange("stellurgytest place " + at + " minecraft:air");
        }
    }

    /** The drill's mode as its own {@code writeToNBT} writes it — what the next save holds. */
    private int savedMode(String at) throws Exception {
        Reply mode = read("stellurgytest client tile-byte " + at + " mode");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the drill must be there to write a mode: "
                + mode.raw() + "; the block there: " + read("stellurgytest block at " + at).raw(), mode.ok());
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the drill must write a mode at all: " + mode.raw(), mode.bool("present"));
        return mode.integer("value");
    }

    /** Drop the site's chunk — saved, unloaded — so the next read builds the tile afresh from the save. */
    private void reload(dev.stannismod.stellurgy.test.FixtureSite site) throws Exception {
        Reply dropped = arrange("stellurgytest vulpes chunk-drop " + site.dim + " " + (site.x >> 4) + " "
                + (site.z >> 4)).requireOk("the drill's chunk dropped");
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                "the drill's chunk must leave memory, or nothing is read back from the save: " + dropped.raw(),
                dropped.bool("dropped"));
    }
}
