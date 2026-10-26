package dev.stannismod.stellurgy.test.server;

import dev.stannismod.stellurgy.test.FixtureSite;
import dev.stannismod.stellurgy.test.GameTicks;
import dev.stannismod.stellurgy.test.PlanetAir;
import dev.stannismod.stellurgy.test.Reply;
import dev.stannismod.stellurgy.test.contract.LegacyWitness;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.test.contract.Wait;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

/**
 * Poisoned air, in the open: a world whose air carries a poison past its limit is SAID to be
 * poisonous, and a living thing breathing it is hurt by a poison dose — while the same thing, in the
 * same place, breathing the world's clean air for the same time, is not.
 *
 * <p>The poison is carbon monoxide put into the overworld's own air through the planet's gas exchange,
 * so the arrangement supplies gas and never the reading. The subject is an iron golem held in the open
 * air: it breathes, it does not heal, and a hundred health outlasts any honest exposure here.</p>
 *
 * <p>NEW-GROUP: poisoning, a dose a living thing carries out of poisoned air. No existing group holds
 * it — the detector group is about redstone, the life-support groups about sealed rooms — and it
 * happens to any living thing in a planet's open air.</p>
 *
 * <p>Does NOT see: a player (server-tier players have no connection, and atmosphere effects skip
 * them), a suit keeping poison out, the dose clearing once the air is clean, or a sealed room's air.</p>
 */
public class PoisonedAirTest extends AbstractSharedServerTest {

    private static final int OVERWORLD = 0;

    /** Carbon monoxide at ten times its limit: harm from the third second, by the dose law. */
    private static final long MONOXIDE = 1_000L * 1_000L;

    /** EXPERIMENT: how long the golem breathes each air — the dose is this time. Ten seconds. */
    private static final int EXPOSURE_TICKS = 200;

    @Pins("CON-C21-14")
    @RedWitness(verdict = "hurt", member = "Poisoning#tick", at = "if (toxic && damage > 0.0F)", replacedBy = "if (Boolean.FALSE)",
            fails = "the same golem, the same time, in poisoned air is hurt", on = "2026-10-19")
    @RedWitness(verdict = "hurt in breathable air", member = "Poisoning#tick",
            at = "double index = air == null ? 0.0D : air.toxicIndex();",
            replacedBy = "double index = air == null || air.isBreathableAir() ? 0.0D : air.toxicIndex();",
            fails = "the same golem, the same time, in poisoned air is hurt", on = "2026-10-26")
    @RedWitness(verdict = "said to be poisonous outdoors", member = "AtmosphereAssertions#holdsAt",
            at = "return around != null && around.isToxic();", replacedBy = "return air != null && air.isToxic();",
            fails = "air with carbon monoxide past its limit is said to be poisonous, outdoors too", on = "2026-10-17")
    @Test
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "long cleanTicks = GameTicks.advanceObserved(",
            why = "the CONTROL's dose: EXPOSURE_TICKS of the world's clean air, and the verdict is that this much"
                    + " of it took no health. The hurt a golem takes has no record (the hurt recorder and the"
                    + " poison gate record players alone), and an absence over a dose is what is asserted.")
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "long poisonedTicks = GameTicks.advanceObserved(",
            why = "the subject's dose: the same EXPOSURE_TICKS in poisoned air. No record carries a golem's hurt"
                    + " (players alone are recorded), so the health read after the dose is the measurement; a"
                    + " longer stretch on a slow box only deepens a harm the control shows clean air never does.")
    public void aLivingThingBreathingPoisonedAirIsHurtByTheDoseAndNotInCleanAir() throws Exception {
        FixtureSite site = clearedSite(1, 4, "the golem is held in this air");
        int x = site.x, y = site.y + 1, z = site.z;
        Reply.of(arrange("stellurgytest chunk forceload " + OVERWORLD + " " + (x >> 4) + " " + (z >> 4)).raw())
                .requireOk("keep the golem's chunk ticking");

        String spawn = "stellurgytest entity spawn " + OVERWORLD + " " + x + " " + y + " " + z
                + " minecraft:villager_golem";
        int golem = arrange(spawn).requireOk(spawn).integer("entityId");
        Reply.of(arrange("stellurgytest entity set-no-gravity " + OVERWORLD + " " + golem + " true").raw())
                .requireOk("hold the golem in the open air");

        PlanetAir before = PlanetAir.snapshot(c -> read(c).raw(), OVERWORLD);
        try {
            // CONTROL: the world's own air, for the same time.
            assertFalse("CONTROL: the world's own air is not said to be poisonous",
                    statements(x, y, z).contains("TOXIC"));
            Reply start = info(golem);
            long cleanTicks = GameTicks.advanceObserved(client(), GameTicks.world(OVERWORLD), EXPOSURE_TICKS);
            Reply clean = info(golem);
            assertTrue("CONTROL: the golem was updated while it breathed (ticksExisted "
                            + start.integer("ticksExisted") + " -> " + clean.integer("ticksExisted") + " over "
                            + cleanTicks + " ticks of its world)",
                    clean.integer("ticksExisted") - start.integer("ticksExisted") >= EXPOSURE_TICKS);
            assertEquals("CONTROL: clean air does not hurt it", start.number("health"),
                    clean.number("health"), 0.0D);

            Reply.of(arrange("stellurgytest planet add-gas " + OVERWORLD + " carbonmonoxide " + MONOXIDE).raw())
                    .requireOk("poison the world's air");
            java.util.List<String> poisonedAir = statements(x, y, z);
            assertTrue("air with carbon monoxide past its limit is said to be poisonous, outdoors too",
                    poisonedAir.contains("TOXIC"));
            // The poison is ADDED to the world's air, so the air keeps the oxygen it had: the golem is
            // hurt in air a person could breathe, which is the case "enough air is a defence" would
            // decide the other way.
            assertTrue("premise: the poisoned air is still said to be breathable: " + poisonedAir,
                    poisonedAir.contains("BREATHABLE"));

            long poisonedTicks = GameTicks.advanceObserved(client(), GameTicks.world(OVERWORLD), EXPOSURE_TICKS);
            Reply poisoned = info(golem);
            assertTrue("the same golem, the same time, in poisoned air is hurt: health "
                            + clean.number("health") + " -> " + poisoned.number("health") + " over "
                            + poisonedTicks + " ticks of its world",
                    poisoned.number("health") < clean.number("health"));
            assertEquals("and what hurt it last was the poison", "Poison", poisoned.text("lastDamageType"));
        } finally {
            before.restore(c -> arrange(c).raw());
            arrange("stellurgytest chunk release " + OVERWORLD + " " + (x >> 4) + " " + (z >> 4));
        }
    }

    private Reply info(int golem) throws Exception {
        String command = "stellurgytest entity info " + OVERWORLD + " " + golem;
        Reply reply = read(command);
        assertTrue("the golem must be alive to be read: " + reply, reply.bool("isAlive"));
        return reply;
    }

    private java.util.List<String> statements(int x, int y, int z) throws Exception {
        String command = "stellurgytest atmosphere get " + OVERWORLD + " " + x + " " + y + " " + z;
        return Arrays.asList(read(command).textArray("statements"));
    }
}
