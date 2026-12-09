package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.*;

/**
 * {@code /ar planet generate | delete | reset} lifecycle.
 *
 * <p>Pins the registry-mutation contract: generate produces a new
 * {@code DimensionProperties} entry; delete removes it; reset restores
 * a dim's properties to its baseline. Each test rolls back any
 * registry changes it makes so the shared harness is left as found.</p>
 *
 * <p><b>Args note</b>: the three randomness factors must be positive —
 * production at {@code DimensionManager.java:281} calls
 * {@code random.nextInt(atmosphereFactor)} which throws
 * {@code IllegalArgumentException("bound must be positive")} on a
 * zero factor. Tests pass {@code 10 10 10}.</p>
 */
public class WorldCommandPlanetLifecycleContractTest extends AbstractSharedServerTest {

    /**
     * The Stellurgy dimensions in the registry right now.
     *
     * <p>Every test in this class asks about the REGISTRY — "adds exactly one entry", "removes an
     * entry", "names the new dimension from the arg" — so {@code ar planet list} was never the
     * subject here, only a place the ids could be read off. It is asked of {@code stellurgytest dim list}
     * now; both enumerate {@code DimensionManager.getInstance().getRegisteredDimensions()}
     * ({@code PlanetListCommand:28}).</p>
     */
    private Set<Integer> dimIds() throws Exception {
        Set<Integer> ids = new HashSet<>();
        for (int dim : Reply.of("stellurgytest dim list", read("stellurgytest dim list").raw()).intArray("stellurgyDimensions")) {
            ids.add(dim);
        }
        return ids;
    }

    /** The smallest starting density whose half is still a nonzero air: the scaling verdict needs
     * both the before and after airs to be real. Unit: the atmosphereDensity read's own scale
     * (hundredths of an atmosphere). Source: this scenario's own halving (its target is density / 2). */
    private static final int MIN_HALVABLE_DENSITY = 2;

    @Test
    public void planetGenerateAddsExactlyOneEntryToRegistry() throws Exception {
        Set<Integer> before = dimIds();
        arrange("ar planet generate 0 GenTestA");
        Set<Integer> after = dimIds();
        try {
            after.removeAll(before);
            assertEquals("planet generate must add exactly one dim — diff was " + after,
                    1, after.size());
        } finally {
            for (Integer id : after) arrange("ar planet delete " + id).raw();
        }
    }

    /**
     * A moon made by {@code planet generate <parent> moon <name>} orbits its PARENT — above the
     * parent's surface and inside the parent's sphere of influence, the region in which a craft is
     * described against the parent at all. A moon outside that sphere is not a moon of anything: no
     * frame would ever carry a craft to it.
     *
     * <p>The sphere is the game's own law ({@code ReferenceFrames.soiRadius}) over the parent's orbit
     * and mass and its star's mass, all read from the running server. The parent is a planet this
     * method generates itself, so its bulk is the derivation's and not whatever another method of this
     * group left on a shared world; both are printed.</p>
     */
    @RedWitness(member = "PlanetGenerateCommand#execute",
            at = "orbit = dev.stannismod.stellurgy.universe.ClusteredGalaxyGenerator.moonOrbitOf(seed, anchor, moonIndex, parent.getRadius());",
            replacedBy = "orbit = derivation.orbitalDistanceOf(seed, anchor, moonIndex, Math.max(1, moonIndex + 1), star);",
            fails = "a generated moon at", on = "2026-10-18")
    @Test
    public void aGeneratedMoonOrbitsInsideItsParentsSphereOfInfluence() throws Exception {
        Set<Integer> before = dimIds();
        arrange("ar planet generate 0 GenTestParent");
        Set<Integer> made = dimIds();
        made.removeAll(before);
        try {
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "planet generate must add exactly one parent planet — diff was " + made, made.size() == 1);
            int parentDim = made.iterator().next();
            Set<Integer> beforeMoon = dimIds();
            arrange("ar planet generate " + parentDim + " moon GenTestMoon");
            Set<Integer> moonDiff = dimIds();
            moonDiff.removeAll(beforeMoon);
            made.addAll(moonDiff);
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "planet generate … moon must add exactly one dim — diff was " + moonDiff, moonDiff.size() == 1);
            int moonDim = moonDiff.iterator().next();

            Reply parent = Reply.of(read("stellurgytest planet info " + parentDim).raw());
            Reply moon = Reply.of(read("stellurgytest planet info " + moonDim).raw());
            Reply star = Reply.of(read("stellurgytest star get " + parent.integer("starId")).raw());
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "the generated body must be a moon of the generated planet: " + moon,
                    moon.integer("parent") == parentDim);

            double soi = dev.stannismod.stellurgy.space.ReferenceFrames.soiRadius(
                    Double.parseDouble(parent.text("orbitalDistance")), Double.parseDouble(parent.text("mass")),
                    Double.parseDouble(star.text("massEarths")));
            double surface = Double.parseDouble(parent.text("radius"))
                    * dev.stannismod.stellurgy.util.AstronomicalBodyHelper.EARTH_RADIUS_BLOCKS
                    / dev.stannismod.stellurgy.util.AstronomicalBodyHelper.BLOCKS_PER_DISTANCE_UNIT;
            dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged(
                    "the parent must have a sphere of influence wider than itself (surface " + surface
                            + ", sphere " + soi + "): " + parent + " / " + star, soi > surface);

            double orbit = Double.parseDouble(moon.text("orbitalDistance"));
            assertTrue("a generated moon at " + orbit + " units must orbit above its parent's surface ("
                    + surface + ") and inside the parent's sphere of influence (" + soi + "): " + moon
                    + " / parent " + parent, orbit > surface && orbit < soi);
        } finally {
            for (Integer id : made) arrange("ar planet delete " + id).raw();
        }
    }

    @Test
    public void planetDeleteRemovesEntryFromRegistry() throws Exception {
        Set<Integer> before = dimIds();
        arrange("ar planet generate 0 GenTestDel");
        Set<Integer> diff = dimIds();
        diff.removeAll(before);
        assertEquals(1, diff.size());
        int newId = diff.iterator().next();
        assertTrue("precondition: planetExists must be true after generate",
                planetExists(newId));

        arrange("ar planet delete " + newId);

        assertFalse("planetExists must be false after delete",
                planetExists(newId));
        assertFalse("planet list must no longer include the dim",
                dimIds().contains(newId));
    }

    /** {@code planet reset <dimId>} calls
     *  {@code DimensionProperties.resetProperties} which on the overworld
     *  baseline restores {@code atmosphereDensity = 100} (set by
     *  {@code DimensionManager} ctor line 84). Mutate to a non-default
     *  value, reset, observe baseline restored. */
    @Test
    public void planetResetRestoresAtmosphereDensityBaselineForOverworld() throws Exception {
        int original = planetIntField(0, "atmosphereDensity");
        try {
            arrange("ar planet set 0 atmosphereDensity 37");
            arrange("ar planet reset 0");
            assertEquals("after reset the field must equal the Stellurgy-init baseline",
                    100, planetIntField(0, "atmosphereDensity"));
        } finally {
            // Restore to whatever the harness had before — defends against
            // a future test ordering that depends on the pre-test value.
            arrange("ar planet set 0 atmosphereDensity " + original).raw();
        }
    }

    /**
     * INV-CMD-04, the rescale half: an operator's {@code planet set <dim> atmosphereDensity N} gives the
     * world N hundredths of an atmosphere by scaling every gas of its air alike — the total becomes N and
     * each gas keeps its share of it.
     *
     * <p>N is half the overworld's own density, read first, so the act moves the air. A share is compared
     * within one part in the new total per gas: each gas is rounded to a whole unit of partial pressure
     * when it is scaled, and that is the only error the contract allows. The operator's command is the
     * act; it is sent as an arrangement because that is the kind its role table gives an operator's write.
     * What this does not see: the refusal on an airless world, which changes no data and answers only in
     * the line it sends the operator.</p>
     */
    @Test
    @Pins("INV-CMD-04")
    @RedWitness(verdict = "the overworld's density must become the one the operator set",
            member = "DimensionProperties#setAtmosphereDensity",
            at = "Math.round(entry.getValue() * ((double) target / total))", replacedBy = "entry.getValue()",
            fails = "the overworld's density must become the one the operator set", on = "2026-10-26")
    @RedWitness(verdict = "every gas must keep its share of the air",
            member = "DimensionProperties#setAtmosphereDensity",
            at = "Math.round(entry.getValue() * ((double) target / total))",
            replacedBy = "Math.round((double) target / air.composition().size())",
            fails = "every gas must keep its share of the air", on = "2026-10-26")
    public void settingADensityScalesEveryGasOfTheAirAlike() throws Exception {
        Reply before = read("stellurgytest planet info 0");
        int density = before.integer("atmosphereDensity");
        Reply gasesBefore = Reply.of("planet info 0 [gases]", before.object("gases"));
        String[] gases = before.objectKeys("gases");
        requireArranged("the overworld must hold air to scale (density " + density + ", gases "
                + before.object("gases") + ")", density >= MIN_HALVABLE_DENSITY && gases.length > 0);
        int target = density / 2;
        try {
            arrange("ar planet set 0 atmosphereDensity " + target);
            Reply after = read("stellurgytest planet info 0");
            assertEquals("the overworld's density must become the one the operator set",
                    target, after.integer("atmosphereDensity"));
            Reply gasesAfter = Reply.of("planet info 0 [gases]", after.object("gases"));
            double totalBefore = 0;
            double totalAfter = 0;
            for (String gas : gases) {
                totalBefore += gasesBefore.longInteger(gas);
                totalAfter += gasesAfter.longInteger(gas);
            }
            double tolerance = gases.length / totalAfter;
            StringBuilder moved = new StringBuilder();
            for (String gas : gases) {
                double shareBefore = gasesBefore.longInteger(gas) / totalBefore;
                double shareAfter = gasesAfter.longInteger(gas) / totalAfter;
                if (Math.abs(shareAfter - shareBefore) > tolerance) {
                    moved.append(gas).append(' ').append(shareBefore).append("->").append(shareAfter).append("; ");
                }
            }
            assertEquals("every gas must keep its share of the air (" + before.object("gases") + " -> "
                    + after.object("gases") + ")", "", moved.toString());
        } finally {
            arrange("ar planet set 0 atmosphereDensity " + density);
        }
    }

    /**
     * INV-CMD-08, the edit half: an operator's {@code planet set} aimed at a dimension id no planet is
     * registered under is refused, and in particular writes nothing into the overworld — the planet a
     * lenient lookup of an unknown id answers with.
     *
     * <p>The positive half first, on the same instrument: the same command aimed at Luna, a registered
     * planet, does write. The value written differs from both worlds' own periods, so a write to either
     * is visible. What this does not see: {@code planet get} and the star commands, whose refusals change no
     * data and answer only in the line they send the operator; and whether a get or a set loads a world,
     * which no code here decides.</p>
     */
    @Test
    @Pins("INV-CMD-08")
    @RedWitness(verdict = "an edit aimed at an unregistered dimension must leave the overworld alone",
            member = "PlanetSetCommand#execute", at = "!DimensionManager.getInstance().isDimensionCreated(dimId)",
            replacedBy = "Boolean.FALSE",
            fails = "an edit aimed at an unregistered dimension must leave the overworld alone", on = "2026-10-26")
    @RedWitness(verdict = "the same edit aimed at a registered planet must write it",
            member = "PlanetSetCommand#execute", at = "propSetter.invoke(props, propValue);", replacedBy = "",
            fails = "the same edit aimed at a registered planet must write it", on = "2026-10-26")
    public void anEditAimedAtAnUnregisteredDimensionLeavesTheOverworldAlone() throws Exception {
        Set<Integer> registered = dimIds();
        int unknown = java.util.Collections.max(registered) + 101;
        requireArranged("dimension " + unknown + " must be registered under no planet", !registered.contains(unknown));
        int[] lunas = Reply.of("stellurgytest planet named Luna", read("stellurgytest planet named Luna").raw())
                .intArray("dims");
        requireArranged("exactly one planet must be named Luna (" + java.util.Arrays.toString(lunas) + ")",
                lunas.length == 1);
        int luna = lunas[0];
        int overworldPeriod = planetIntField(0, "rotationalPeriod");
        int lunaPeriod = planetIntField(luna, "rotationalPeriod");
        int written = Math.max(overworldPeriod, lunaPeriod) + 1;
        try {
            arrange("ar planet set " + luna + " rotationalPeriod " + written);
            assertEquals("the same edit aimed at a registered planet must write it",
                    written, planetIntField(luna, "rotationalPeriod"));

            arrange("ar planet set " + unknown + " rotationalPeriod " + written);
            assertEquals("an edit aimed at an unregistered dimension must leave the overworld alone",
                    overworldPeriod, planetIntField(0, "rotationalPeriod"));
        } finally {
            arrange("ar planet set " + luna + " rotationalPeriod " + lunaPeriod);
            arrange("ar planet set 0 rotationalPeriod " + overworldPeriod);
        }
    }
}
