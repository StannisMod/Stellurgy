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
    @Pins("INV-MBM-18")
    @RedWitness(member = "TileObservatory#replaceStandardBlock", at = "viewDistance += 5;", replacedBy = "viewDistance += 0;",
            fails = "formed reach must account for the installed lenses and motor", on = "2026-11-25")
    @RedWitness(member = "TileObservatory#replaceStandardBlock", at = "viewDistance += 25;", replacedBy = "viewDistance += 0;",
            fails = "formed reach must account for the installed lenses and motor", on = "2026-11-25")
    @RedWitness(member = "TileObservatory#replaceStandardBlock", at = "viewDistance += 50;", replacedBy = "viewDistance += 0;",
            fails = "formed reach must account for the installed lenses and motor", on = "2026-11-25")
    @RedWitness(member = "TileObservatory#replaceStandardBlock", at = "viewDistance += 100;", replacedBy = "viewDistance += 0;",
            fails = "formed reach must account for the installed lenses and motor", on = "2026-11-25")
    @RedWitness(member = "TileObservatory#replaceStandardBlock", at = "viewDistance += 175;", replacedBy = "viewDistance += 0;",
            fails = "formed reach must account for the installed lenses and motor", on = "2026-11-25")
    @RedWitness(member = "TileObservatory#deconstructMultiBlock", at = "viewDistance = 0;", replacedBy = "",
            fails = "a deconstructed observatory must lose its optics contribution", on = "2026-11-25")
    @Test public void observatoryReachFollowsItsOpticsAcrossRepeatedFormations() throws Exception {
        int dim = plot().dim, x = plot().x(0), y = FixtureSite.OPEN_AIR_Y, z = plot().z(0);
        String controller = dim + " " + x + " " + y + " " + z;
        arrange("stellurgytest fixture multiblock observatory " + controller).requireOk();
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the glass-optics control must be formed before its teardown",
                act("stellurgytest machine try-complete " + controller).bool("isComplete"));
        String motor = dim + " " + x + " " + (y - 1) + " " + (z + 2);
        arrange("stellurgytest place " + motor + " minecraft:air").requireOk();
        Reply dismantled = read("stellurgytest telescope observable-distance " + controller);
        dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the motor removal must leave the fixture unformed",
                !dismantled.bool("complete"));
        assertEquals("a deconstructed observatory must lose its optics contribution", 10,
                dismantled.integer("observableDistance"));
        for (int i = 0; i < 3; i++) {
            String lens = dim + " " + x + " " + (y + 3 - i) + " " + (z + 1 + i);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the fixture must have three glass optics cells",
                    read("stellurgytest block at " + lens).text("block").equals("minecraft:glass"));
            arrange("stellurgytest place " + lens + " stellurgy:blocklens").requireOk();
        }
        String[] motors = {"motor", "advancedmotor", "enhancedmotor", "elitemotor"};
        int[] reach = {50, 75, 125, 200};
        for (int i = 0; i < motors.length; i++) {
            arrange("stellurgytest place " + motor + " libvulpes:" + motors[i]).requireOk();
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the actual selected motor must stand in the fixture",
                    read("stellurgytest block at " + motor).text("block").equals("libvulpes:" + motors[i]));
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged("the optics-bearing structure must form",
                    act("stellurgytest machine try-complete " + controller).bool("isComplete"));
            assertEquals("formed reach must account for the installed lenses and motor", reach[i],
                    read("stellurgytest telescope observable-distance " + controller).integer("observableDistance"));
            act("stellurgytest machine try-complete " + controller);
            assertEquals("asking an already formed structure must not count its optics twice", reach[i],
                    read("stellurgytest telescope observable-distance " + controller).integer("observableDistance"));
            arrange("stellurgytest place " + motor + " minecraft:air").requireOk();
            assertEquals("a deconstructed observatory must lose its optics contribution", 10,
                    read("stellurgytest telescope observable-distance " + controller).integer("observableDistance"));
        }
    }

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

    /**
     * The scenarios above stand at fixed coordinates along x from {@code CX} at z {@code CZ}; a scenario that
     * asks for its site gets plots in a lane of their own, clear of them.
     */
    @Override
    protected dev.stannismod.stellurgy.test.Plot.Lane lane() {
        return new dev.stannismod.stellurgy.test.Plot.Lane(CX, CZ + 4 * dev.stannismod.stellurgy.test.Plot.SIZE,
                dev.stannismod.stellurgy.test.Plot.SIZE);
    }

    /**
     * An observatory's reach is worked out from its optics when it forms, and given up when it is taken
     * apart: dismantled, it sees less than it did; rebuilt from the same blocks, it sees exactly as far as it
     * did before, never further — INV-MBM-18.
     *
     * <p>Every step is a player's: the controller is right-clicked to form ({@code block activate}, its
     * {@code onBlockActivated}), one structure block is dug out ({@code block break}, which reaches the
     * placeholder's break and the controller's teardown), put back by a click with the block in hand
     * ({@code block place}), and the controller right-clicked again. The fixture only lays the blocks. The
     * reach is read as the screen shows it, {@code TileObservatory#getMaxDistance}, through
     * {@code telescope observable-distance}, with whether the machine is formed in the same reply.</p>
     *
     * <p>Not seen: the value while dismantled as a number (no screen opens on an unformed machine, so the
     * verdict is that it fell, not what it fell to), and optics other than the fixture's one motor.</p>
     */
    @Pins("INV-MBM-18")
    @RedWitness(member = "TileObservatory#deconstructMultiBlock", at = "viewDistance = 0;", replacedBy = "",
            fails = "dismantled, the observatory sees less; rebuilt from the same optics, exactly as far as before",
            on = "2026-10-26")
    @Test
    public void anObservatoryRebuiltFromTheSameOpticsSeesExactlyAsFarAsBefore() throws Exception {
        FixtureSite site = clearedSite(5, 5, "the observatory");
        String at = site.dim + " " + site.x + " " + site.y + " " + site.z;
        arrange("stellurgytest fixture multiblock observatory " + at).requireOk("the observatory's blocks");
        // A structure block of the floor, with the base layer beneath it to be clicked on when it is put back.
        String floorBlock = site.dim + " " + (site.x + 1) + " " + site.y + " " + (site.z + 1);
        try {
            act("stellurgytest block activate " + at).requireOk("the controller right-clicked");
            Reply formed = reach(at);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "the observatory must form from the fixture's blocks: " + formed.raw(), formed.bool("complete"));

            act("stellurgytest block break " + floorBlock).requireOk("a floor block dug out");
            Reply dismantled = reach(at);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "digging out a structure block must take the observatory apart: " + dismantled.raw(),
                    !dismantled.bool("complete"));

            act("stellurgytest block place " + floorBlock + " libvulpes:structuremachine 0 90")
                    .requireOk("the floor block put back");
            act("stellurgytest block activate " + at).requireOk("the controller right-clicked again");
            Reply rebuilt = reach(at);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "the observatory must form again once its block is back: " + rebuilt.raw(),
                    rebuilt.bool("complete"));

            double before = formed.number("observableDistance");
            double apart = dismantled.number("observableDistance");
            double again = rebuilt.number("observableDistance");
            assertEquals("dismantled, the observatory sees less; rebuilt from the same optics, exactly as far as"
                            + " before (formed " + before + ", apart " + apart + ", rebuilt " + again + ")",
                    "less|same", (apart < before ? "less" : "not less") + "|" + (again == before ? "same" : "different"));
        } finally {
            arrange("stellurgytest fill " + site.dim + " " + (site.x - 2) + " " + (site.y - 1) + " " + site.z + " "
                    + (site.x + 2) + " " + (site.y + 3) + " " + (site.z + 4) + " minecraft:air");
        }
    }

    /** The observatory's reach as its screen shows it, and whether it is formed — one reply. */
    private Reply reach(String at) throws Exception {
        return read("stellurgytest telescope observable-distance " + at).requireOk("the observatory's reach");
    }

    private static String join(java.util.List<String> resp) {
        return String.join("\n", resp);
    }
}
