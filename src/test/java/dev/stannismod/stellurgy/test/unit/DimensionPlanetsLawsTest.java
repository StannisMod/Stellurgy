package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.dimension.solar.StellarBody;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.test.MinecraftBootstrap;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static dev.stannismod.stellurgy.test.ArrangementFailure.requireArranged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Laws of the planet model's persistence (dimension-planets) that a fast tier can enter: INV-DIM-19
 * (a planet's optional keys are written only when stated) and INV-DIM-15 (a galaxy with no stars or no
 * bodies is never written).
 *
 * <p>What it does not see: the READER of a planet ({@code DimensionProperties#readFromNBT}) resolves the
 * planet's star through the side's galaxy ({@code DimensionManager.getInstance()}), which only a running
 * server or a client connection holds, so the round-trip clauses of this doc are not entered here; and
 * the file half of a save (where it is written, and that the write is atomic), which needs a server's
 * save directory.</p>
 */
public class DimensionPlanetsLawsTest {

    /**
     * Building a planet's properties reads the configuration in force (no proxy: the process's own
     * defaults), which loads the mod class, whose static initializer reaches vanilla's registries.
     */
    @BeforeClass
    public static void bootstrapVanilla() {
        MinecraftBootstrap.ensure();
    }

    /** The five keys INV-DIM-19 governs, as C1 (dimension-planets) names them. */
    private static Set<String> optionalKeysIn(NBTTagCompound nbt) {
        Set<String> present = new LinkedHashSet<>();
        for (String key : new String[]{"mass", "radius", "gravityAuthored", "tidallyLocked", "metallicity"}) {
            if (nbt.hasKey(key)) {
                present.add(key);
            }
        }
        return present;
    }

    private static NBTTagCompound written(DimensionProperties planet) {
        NBTTagCompound nbt = new NBTTagCompound();
        planet.writeToNBT(nbt);
        return nbt;
    }

    /**
     * INV-DIM-19: {@code mass}, {@code radius}, {@code gravityAuthored}, {@code tidallyLocked} and
     * {@code metallicity} are written ONLY when the planet states them -- so a planet that states none
     * writes none of them -- and a stated one IS written, with its value.
     *
     * <p>Two verdicts. SILENCE: a planet as built states none, and none of the five keys is in what it
     * writes. LIVENESS, and independence: a planet stating exactly ONE of them writes exactly that key
     * and no other of the five, holding the stated value; each of the five is stated in turn. The stated
     * values are the experiment's: a mass and a radius that are not the unset sentinel, an authored
     * gravity, a tidal lock, and a metallicity other than Sol's 1.</p>
     */
    @Pins("INV-DIM-19")
    @RedWitness(verdict = "silence: mass", member = "DimensionProperties#writeToNBT",
            at = "if (passport.mass > BULK_UNSET) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-DIM-19 silence: a planet that states nothing wrote [mass]", on = "2026-10-21")
    @RedWitness(verdict = "silence: radius", member = "DimensionProperties#writeToNBT",
            at = "if (passport.radius > BULK_UNSET) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-DIM-19 silence: a planet that states nothing wrote [radius]", on = "2026-10-21")
    @RedWitness(verdict = "silence: gravityAuthored", member = "DimensionProperties#writeToNBT",
            at = "if (passport.gravityAuthored) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-DIM-19 silence: a planet that states nothing wrote [gravityAuthored]", on = "2026-10-21")
    @RedWitness(verdict = "silence: tidallyLocked", member = "DimensionProperties#writeToNBT",
            at = "if (passport.tidallyLocked) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-DIM-19 silence: a planet that states nothing wrote [tidallyLocked]", on = "2026-10-21")
    @RedWitness(verdict = "silence: metallicity", member = "DimensionProperties#writeToNBT",
            at = "if (passport.metallicity != 1d) {", replacedBy = "if (Boolean.TRUE) {",
            fails = "INV-DIM-19 silence: a planet that states nothing wrote [metallicity]", on = "2026-10-21")
    @RedWitness(verdict = "liveness: mass", member = "DimensionProperties#writeToNBT",
            at = "nbt.setDouble(\"mass\", passport.mass);", replacedBy = "",
            fails = "INV-DIM-19 liveness: stating a mass wrote", on = "2026-10-21")
    @RedWitness(verdict = "liveness: radius", member = "DimensionProperties#writeToNBT",
            at = "nbt.setDouble(\"radius\", passport.radius);", replacedBy = "",
            fails = "INV-DIM-19 liveness: stating a radius wrote", on = "2026-10-21")
    @RedWitness(verdict = "liveness: gravityAuthored", member = "DimensionProperties#writeToNBT",
            at = "nbt.setBoolean(\"gravityAuthored\", true);", replacedBy = "",
            fails = "INV-DIM-19 liveness: authoring the gravity wrote", on = "2026-10-21")
    @RedWitness(verdict = "liveness: tidallyLocked", member = "DimensionProperties#writeToNBT",
            at = "nbt.setBoolean(\"tidallyLocked\", true);", replacedBy = "",
            fails = "INV-DIM-19 liveness: a tidal lock wrote", on = "2026-10-21")
    @RedWitness(verdict = "liveness: metallicity", member = "DimensionProperties#writeToNBT",
            at = "nbt.setDouble(\"metallicity\", passport.metallicity);", replacedBy = "",
            fails = "INV-DIM-19 liveness: a metallicity wrote", on = "2026-10-21")
    @RedWitness(verdict = "value: mass", member = "DimensionProperties#writeToNBT",
            at = "nbt.setDouble(\"mass\", passport.mass);", replacedBy = "nbt.setDouble(\"mass\", passport.radius);",
            fails = "INV-DIM-19 liveness: the mass written", on = "2026-10-21")
    @RedWitness(verdict = "value: radius", member = "DimensionProperties#writeToNBT",
            at = "nbt.setDouble(\"radius\", passport.radius);", replacedBy = "nbt.setDouble(\"radius\", passport.mass);",
            fails = "INV-DIM-19 liveness: the radius written", on = "2026-10-21")
    @RedWitness(verdict = "value: gravityAuthored", member = "DimensionProperties#writeToNBT",
            at = "nbt.setBoolean(\"gravityAuthored\", true);",
            replacedBy = "nbt.setBoolean(\"gravityAuthored\", false);",
            fails = "INV-DIM-19 liveness: the authored mark written", on = "2026-10-21")
    @RedWitness(verdict = "value: tidallyLocked", member = "DimensionProperties#writeToNBT",
            at = "nbt.setBoolean(\"tidallyLocked\", true);", replacedBy = "nbt.setBoolean(\"tidallyLocked\", false);",
            fails = "INV-DIM-19 liveness: the lock written", on = "2026-10-21")
    @RedWitness(verdict = "value: metallicity", member = "DimensionProperties#writeToNBT",
            at = "nbt.setDouble(\"metallicity\", passport.metallicity);", replacedBy = "nbt.setDouble(\"metallicity\", 1d);",
            fails = "INV-DIM-19 liveness: the metallicity written", on = "2026-10-21")
    @Test
    public void aPlanetWritesTheOptionalKeysItStatesAndNoneItDoesNot() {
        DimensionProperties plain = new DimensionProperties(9101, "Plain");
        assertEquals("INV-DIM-19 silence: a planet that states nothing wrote " + optionalKeysIn(written(plain)),
                new LinkedHashSet<String>(), optionalKeysIn(written(plain)));

        DimensionProperties massive = new DimensionProperties(9102, "Massive");
        massive.setBulk(3.5d, 0d);
        DimensionProperties wide = new DimensionProperties(9103, "Wide");
        wide.setBulk(0d, 2.25d);
        DimensionProperties authored = new DimensionProperties(9104, "Authored");
        authored.setGravityAuthored(true);
        DimensionProperties locked = new DimensionProperties(9105, "Locked");
        locked.setTidallyLocked(true);
        DimensionProperties poor = new DimensionProperties(9106, "Poor");
        poor.setMetallicity(0.4d);

        NBTTagCompound m = written(massive);
        NBTTagCompound r = written(wide);
        NBTTagCompound g = written(authored);
        NBTTagCompound t = written(locked);
        NBTTagCompound z = written(poor);

        assertEquals("INV-DIM-19 liveness: stating a mass wrote", setOf("mass"), optionalKeysIn(m));
        assertEquals("INV-DIM-19 liveness: the mass written", 3.5d, m.getDouble("mass"), 0d);
        assertEquals("INV-DIM-19 liveness: stating a radius wrote", setOf("radius"), optionalKeysIn(r));
        assertEquals("INV-DIM-19 liveness: the radius written", 2.25d, r.getDouble("radius"), 0d);
        assertEquals("INV-DIM-19 liveness: authoring the gravity wrote", setOf("gravityAuthored"), optionalKeysIn(g));
        assertTrue("INV-DIM-19 liveness: the authored mark written", g.getBoolean("gravityAuthored"));
        assertEquals("INV-DIM-19 liveness: a tidal lock wrote", setOf("tidallyLocked"), optionalKeysIn(t));
        assertTrue("INV-DIM-19 liveness: the lock written", t.getBoolean("tidallyLocked"));
        assertEquals("INV-DIM-19 liveness: a metallicity wrote", setOf("metallicity"), optionalKeysIn(z));
        assertEquals("INV-DIM-19 liveness: the metallicity written", 0.4d, z.getDouble("metallicity"), 0d);
    }

    private static Set<String> setOf(String... keys) {
        return new LinkedHashSet<>(Arrays.asList(keys));
    }

    /**
     * Runs one save and swallows what it throws. Whether it threw is not the question asked of it: a save
     * in this JVM cannot finish -- past its guard it reaches the server's station manager and save
     * directory, which no fast tier has -- so a galaxy let through throws too. The question is what the
     * save SERIALIZED before it stopped, which the galaxy's own members report ({@link #starWriting},
     * {@link #bodyWriting}).
     */
    private static void save(DimensionManager galaxy) {
        try {
            galaxy.saveDimensions("dimension-planets-laws-test/");
        } catch (Throwable refusedOrFailedPastTheDoor) {
            // both land here; the members' record tells them apart
        }
    }

    /**
     * A star that records, under {@code tag}, that the save serialized it, and is otherwise the
     * production {@link StellarBody}: the save writes a galaxy by asking each member to write itself, so
     * "nothing was written" is "no member was asked".
     */
    private static StellarBody starWriting(String tag, List<String> written) {
        return new StellarBody() {
            @Override
            public void writeToNBT(NBTTagCompound nbt) {
                written.add(tag);
                super.writeToNBT(nbt);
            }
        };
    }

    /** The same record for a planet; see {@link #starWriting}. */
    private static DimensionProperties bodyWriting(int id, String tag, List<String> written) {
        return new DimensionProperties(id, tag) {
            @Override
            public void writeToNBT(NBTTagCompound nbt) {
                written.add(tag);
                super.writeToNBT(nbt);
            }
        };
    }

    /**
     * INV-DIM-15: a galaxy with no stars, or with no bodies, is never written -- the save refuses before
     * it writes anything, so an empty galaxy cannot clobber a good file.
     *
     * <p>"Refused before it writes anything" is observed as what the contract says it is: the save asks
     * no member of the galaxy to write itself. Two empty shapes, each a fresh manager (one server's
     * galaxy): a star and no bodies, whose star must not be written; bodies and no star, whose body must
     * not be written. And the liveness twin: a galaxy holding a star and a body IS written -- both are.
     * Bodies are registered without Forge (a fast tier never touches Forge's dimension table), which is
     * the only part of registration a gas giant also skips.</p>
     *
     * <p>What it does not see: the galaxy with neither stars nor bodies. It has no member to ask, and the
     * only other things a save past the door writes -- the station manager's NBT and the files -- are the
     * server's, which no fast tier holds; so that corner is entered by no verdict here.</p>
     */
    @Pins("INV-DIM-15")
    @RedWitness(verdict = "refusal: a star and no bodies", member = "DimensionManager#saveDimensions",
            at = "|| dimensionList.isEmpty()", replacedBy = "",
            fails = "INV-DIM-15: a galaxy with a star and no bodies must be refused", on = "2026-10-21")
    @RedWitness(verdict = "refusal: bodies and no star", member = "DimensionManager#saveDimensions",
            at = "starList.isEmpty() ||", replacedBy = "",
            fails = "INV-DIM-15: a galaxy with bodies and no star must be refused", on = "2026-10-21")
    @RedWitness(verdict = "liveness", member = "DimensionManager#saveDimensions",
            at = "starList.isEmpty() || dimensionList.isEmpty()", replacedBy = "Boolean.TRUE",
            fails = "INV-DIM-15 liveness: a galaxy with a star and a body must be written", on = "2026-10-21")
    @Test
    public void anEmptyGalaxyIsNeverWrittenAndAFullOneIsNotRefused() {
        List<String> written = new ArrayList<>();

        DimensionManager starOnly = new DimensionManager(2);
        StellarBody lonelyStar = starWriting("lonely star", written);
        lonelyStar.setId(0);
        starOnly.addStar(lonelyStar);

        DimensionManager bodyOnly = new DimensionManager(2);
        requireArranged("the orphan body registered",
                bodyOnly.registerDimNoUpdate(bodyWriting(9201, "orphan body", written), false));

        DimensionManager full = new DimensionManager(2);
        StellarBody star = starWriting("star", written);
        star.setId(0);
        star.setName("Sun");
        full.addStar(star);
        DimensionProperties body = bodyWriting(9202, "body", written);
        body.setStar(star);
        requireArranged("the full galaxy's body registered", full.registerDimNoUpdate(body, false));
        requireArranged("the full galaxy holds its star", full.getStar(0) != null);

        save(starOnly);
        List<String> byStarOnly = new ArrayList<>(written);
        written.clear();
        save(bodyOnly);
        List<String> byBodyOnly = new ArrayList<>(written);
        written.clear();
        save(full);
        List<String> byFull = new ArrayList<>(written);

        assertEquals("INV-DIM-15: a galaxy with a star and no bodies must be refused; the save wrote",
                new ArrayList<String>(), byStarOnly);
        assertEquals("INV-DIM-15: a galaxy with bodies and no star must be refused; the save wrote",
                new ArrayList<String>(), byBodyOnly);
        assertTrue("INV-DIM-15 liveness: a galaxy with a star and a body must be written; the save wrote "
                + byFull, byFull.contains("star") && byFull.contains("body"));
    }

    /**
     * INV-DIM-13: a feature-frequency multiplier a planet states is kept, however large, and is never kept
     * at or below zero — world generation divides a base chance by it, so zero would divide and a negative
     * would invert the chance; nothing about its size needs a ceiling, because the chance already floors at
     * one in every chunk.
     *
     * <p>Two verdicts, each over the crater, geode and volcano multipliers. KEPT: a multiplier of
     * {@code LARGE} reads back as itself. POSITIVE: zero and a negative read back above zero. {@code LARGE}
     * is an experiment input chosen far above any ceiling a balance opinion might set; the non-positive
     * inputs are the two the law names.</p>
     */
    @Pins("INV-DIM-13")
    @RedWitness(verdict = "kept", member = "BodyPassport#clampFeatureFrequencyMultiplier",
            at = "return Math.max(multiplier, MIN_FEATURE_FREQUENCY_MULTIPLIER);",
            replacedBy = "return Math.min(Math.max(multiplier, MIN_FEATURE_FREQUENCY_MULTIPLIER), 10f);",
            fails = "INV-DIM-13 kept:", on = "2026-10-25")
    @RedWitness(verdict = "positive", member = "BodyPassport#clampFeatureFrequencyMultiplier",
            at = "return Math.max(multiplier, MIN_FEATURE_FREQUENCY_MULTIPLIER);",
            replacedBy = "return multiplier;",
            fails = "INV-DIM-13 positive:", on = "2026-10-25")
    @Test
    public void aFeatureFrequencyIsKeptHoweverLargeAndNeverAtOrBelowZero() {
        final float large = 50f;
        DimensionProperties planet = new DimensionProperties(9201, "Cratered");

        planet.setCraterMultiplier(large);
        planet.setGeodeMultiplier(large);
        planet.setVolcanoMultiplier(large);
        assertEquals("INV-DIM-13 kept: the crater multiplier stated", large, planet.getCraterMultiplier(), 0f);
        assertEquals("INV-DIM-13 kept: the geode multiplier stated", large, planet.getGeodeMultiplier(), 0f);
        assertEquals("INV-DIM-13 kept: the volcano multiplier stated", large, planet.getVolcanoMultiplier(), 0f);

        for (float stated : new float[]{0f, -3f}) {
            planet.setCraterMultiplier(stated);
            planet.setGeodeMultiplier(stated);
            planet.setVolcanoMultiplier(stated);
            assertTrue("INV-DIM-13 positive: a crater multiplier stated as " + stated + " reads back "
                    + planet.getCraterMultiplier(), planet.getCraterMultiplier() > 0f);
            assertTrue("INV-DIM-13 positive: a geode multiplier stated as " + stated + " reads back "
                    + planet.getGeodeMultiplier(), planet.getGeodeMultiplier() > 0f);
            assertTrue("INV-DIM-13 positive: a volcano multiplier stated as " + stated + " reads back "
                    + planet.getVolcanoMultiplier(), planet.getVolcanoMultiplier() > 0f);
        }
    }
}
