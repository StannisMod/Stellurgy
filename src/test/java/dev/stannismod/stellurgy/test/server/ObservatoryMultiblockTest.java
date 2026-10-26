package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.MachineInfo;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Observatory multiblock validation.
 *
 * <p>{@link dev.stannismod.stellurgy.tile.multiblock.TileObservatory} is a
 * 5×5×5 sparse structure: 3×3 {@code blockStructureBlock} cap with glass-lens
 * cells, a hollow inner chamber with a {@code Blocks.AIR}-required centre at
 * y=2, an IRON_BLOCK wildcard outer ring on the controller layer, and a
 * {@code blockStructureTower} base with a {@code libvulpes:motor} in the
 * centre.</p>
 *
 * <p>Pins the validator through the new
 * {@code /stellurgytest fixture multiblock observatory} probe. Verifies:</p>
 * <ol>
 *   <li>fixture-built layout passes {@code attemptCompleteStructure};</li>
 *   <li>structure invalidates when the central lens at y=1 is broken — pins
 *       the {@code Block[]} (lens / glass) check;</li>
 *   <li>structure invalidates when the central motor in the base is removed —
 *       pins the {@code libVulpesBlocks.motors} cell;</li>
 *   <li>structure invalidates when a {@code Blocks.AIR}-required cell at y=2
 *       (the hollow chamber) is filled with stone — pins the strict
 *       air-block check at libVulpes
 *       {@code TileMultiBlock.completeStructure}.</li>
 * </ol>
 *
 * <p>Position-isolated at x=4000 (no collision with BHG x=3000 or Beacon
 * x=3500 fixtures).</p>
 */
public class ObservatoryMultiblockTest extends AbstractSharedServerTest {

    private static final int CX = 4000;
    private static final int CY = FixtureSite.OPEN_AIR_Y;
    private static final int CZ = 4000;

    @Pins("INV-LVP-07")
    @RedWitness(member = "TileMultiBlock#completeStructure(IBlockState)",
            at = "&& !getAllowableBlocks(structure[y][z][x]).contains(new BlockMeta(block,meta))",
            replacedBy = "&& Boolean.TRUE",
            fails = "observatory multiblock didn't validate", on = "2026-10-26")
    @Test
    public void observatoryMultiblockValidatesWhenFixtureIsBuilt() throws Exception {
        String fixture = join(client().arrange(
                "stellurgytest fixture multiblock observatory 0 " + CX + " " + CY + " " + CZ));
        assertTrue("fixture multiblock observatory failed: " + fixture,
                Reply.of(fixture).ok());

        String info = join(client().read(
                "stellurgytest machine info 0 " + CX + " " + CY + " " + CZ));
        assertEquals("expected TileObservatory tile at controller pos: " + info,
                "TileObservatory", MachineInfo.of(info).tileSimpleName());

        String tryComplete = MachineRecipeEndToEndKit.tryComplete(
                client(), 0, CX, CY, CZ);
        assertTrue("try-complete probe errored: " + tryComplete,
                Reply.of(tryComplete).ok());
        assertTrue("observatory multiblock didn't validate (isComplete=false): " + tryComplete,
                Reply.of(tryComplete).bool("isComplete"));
    }

    @Pins("INV-LVP-07")
    @RedWitness(member = "TileMultiBlock#completeStructure(IBlockState)",
            at = "LibVulpes.proxy.spawnParticle(\"errorBox\", world, globalX, globalY, globalZ, 0, 0, 0); return false;",
            replacedBy = "LibVulpes.proxy.spawnParticle(\"errorBox\", world, globalX, globalY, globalZ, 0, 0, 0);",
            fails = "structure stayed complete after central lens removal", on = "2026-10-26")
    @Test
    public void observatoryMultiblockInvalidatesWhenCentralLensIsRemoved() throws Exception {
        int cx = CX + 30, cy = CY, cz = CZ;
        String fixture = join(client().arrange(
                "stellurgytest fixture multiblock observatory 0 " + cx + " " + cy + " " + cz));
        assertTrue("fixture failed: " + fixture, Reply.of(fixture).ok());

        String first = MachineRecipeEndToEndKit.tryComplete(client(), 0, cx, cy, cz);
        assertTrue("baseline must validate: " + first,
                Reply.of(first).bool("isComplete"));

        // Central lens at y=1 of the structure -> globalY = cy + 2, globalX = cx,
        // globalZ = cz + 2 (per handleFixtureObservatory). Replace it with stone.
        String breakLens = join(client().arrange(
                "stellurgytest place 0 " + cx + " " + (cy + 2) + " " + (cz + 2) + " minecraft:stone"));
        assertTrue("could not replace lens: " + breakLens,
                Reply.of(breakLens).ok());

        String broken = MachineRecipeEndToEndKit.tryComplete(client(), 0, cx, cy, cz);
        assertTrue("structure stayed complete after central lens removal — "
                        + "validator broken: " + broken,
                (!Reply.of(broken).bool("isComplete")));
    }

    @Pins("INV-LVP-07")
    @RedWitness(member = "TileMultiBlock#completeStructure(IBlockState)",
            at = "LibVulpes.proxy.spawnParticle(\"errorBox\", world, globalX, globalY, globalZ, 0, 0, 0); return false;",
            replacedBy = "LibVulpes.proxy.spawnParticle(\"errorBox\", world, globalX, globalY, globalZ, 0, 0, 0);",
            fails = "structure stayed complete after motor removal", on = "2026-10-26")
    @Test
    public void observatoryMultiblockInvalidatesWhenMotorIsRemoved() throws Exception {
        int cx = CX + 60, cy = CY, cz = CZ;
        String fixture = join(client().arrange(
                "stellurgytest fixture multiblock observatory 0 " + cx + " " + cy + " " + cz));
        assertTrue("fixture failed: " + fixture, Reply.of(fixture).ok());

        String first = MachineRecipeEndToEndKit.tryComplete(client(), 0, cx, cy, cz);
        assertTrue("baseline must validate: " + first,
                Reply.of(first).bool("isComplete"));

        // Motor at base layer -> globalY = cy - 1, globalX = cx, globalZ = cz + 2
        // (per handleFixtureObservatory motorPos).
        String breakMotor = join(client().arrange(
                "stellurgytest place 0 " + cx + " " + (cy - 1) + " " + (cz + 2) + " minecraft:stone"));
        assertTrue("could not replace motor: " + breakMotor,
                Reply.of(breakMotor).ok());

        String broken = MachineRecipeEndToEndKit.tryComplete(client(), 0, cx, cy, cz);
        assertTrue("structure stayed complete after motor removal — "
                        + "validator broken: " + broken,
                (!Reply.of(broken).bool("isComplete")));
    }

    @Pins("INV-LVP-07")
    @RedWitness(member = "TileMultiBlock#completeStructure(IBlockState)",
            at = "LibVulpes.proxy.spawnParticle(\"errorBox\", world, globalX, globalY, globalZ, 0, 0, 0); return false;",
            replacedBy = "LibVulpes.proxy.spawnParticle(\"errorBox\", world, globalX, globalY, globalZ, 0, 0, 0);",
            fails = "structure stayed complete after air-chamber fill", on = "2026-10-26")
    @Test
    public void observatoryMultiblockInvalidatesWhenAirChamberIsFilled() throws Exception {
        int cx = CX + 90, cy = CY, cz = CZ;
        String fixture = join(client().arrange(
                "stellurgytest fixture multiblock observatory 0 " + cx + " " + cy + " " + cz));
        assertTrue("fixture failed: " + fixture, Reply.of(fixture).ok());

        String first = MachineRecipeEndToEndKit.tryComplete(client(), 0, cx, cy, cz);
        assertTrue("baseline must validate: " + first,
                Reply.of(first).bool("isComplete"));

        // y=2 hollow chamber centre — must be air. Fill it with stone to break.
        // globalY = cy + 1, globalX = cx, globalZ = cz + 1 (interior air cell,
        // not the lens — that's at globalZ = cz + 3).
        String fillAir = join(client().arrange(
                "stellurgytest place 0 " + cx + " " + (cy + 1) + " " + (cz + 1) + " minecraft:stone"));
        assertTrue("could not fill air chamber: " + fillAir,
                Reply.of(fillAir).ok());

        String broken = MachineRecipeEndToEndKit.tryComplete(client(), 0, cx, cy, cz);
        assertTrue("structure stayed complete after air-chamber fill — "
                        + "Blocks.AIR-cell validator broken: " + broken,
                (!Reply.of(broken).bool("isComplete")));
    }

    private static String join(java.util.List<String> resp) {
        return String.join("\n", resp);
    }
}
