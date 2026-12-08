package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.api.sensor.*;
import dev.stannismod.stellurgy.ship.guidance.*;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.*;
import org.junit.Test;
import java.lang.reflect.*;
import java.util.*;
import static org.junit.Assert.*;

/** Placement laws over held geometry; the instrument refuses every world query except its clock. */
public class GuidanceMeasurementTest {
    @Test
    @Pins("MECH-GDN-16")
    @RedWitness(member = "GuidanceTarget#placeIn", at = "clock.getAsLong() > measuredUntil",
            replacedBy = "false", fails = "a later tick must expire the measured target", on = "2026-12-07",
            verdict = "A measured target stops being placeable immediately after its inclusive expiry")
    @RedWitness(member = "GuidanceTarget#placeIn", at = "!measuredCell.sameCell(craft.cell)",
            replacedBy = "false", fails = "a recycled world slot cannot reuse another logical cell's measurement",
            on = "2026-12-07", verdict = "Measured motion remains bound to its logical cell")
    public void heldGeometryHasAnInclusiveExpiryAndNeverLooksUpItsSubject() throws Exception {
        Random inputs = new Random(393);
        for (int sample = 0; sample < 128; sample++) {
            double x = inputs.nextInt(10000), y = inputs.nextInt(1000), z = inputs.nextInt(10000);
            long expiry = 100 + sample;
            GalacticCoord cell = GalacticCoord.ofSectorLocal(sample, 0, 0, 0, 0, 0);
            TargetTrack track = TargetTrack.ofHull("opaque-not-a-live-uuid", new AxisAlignedBB(x - 1, y - 2, z - 3,
                    x + 1, y + 2, z + 3), new Vec3d(9, 8, 7), .8, SensorMode.ACTIVE, 42);
            GuidanceTarget target = GuidanceTarget.measured(3, cell, track, expiry);
            NBTTagCompound saved = new NBTTagCompound();
            MotionIntent.hold(target, 64).writeToNBT(saved);
            MotionIntent restored = MotionIntent.readFromNBT(saved);
            assertNotNull("a valid measured order must survive its save representation", restored);
            assertEquals("save must preserve held geometry and expiry", target, restored.target());
            for (long now = expiry - 1; now <= expiry; now++) {
                Object placement = place(restored.target(), craft(cell), OptionalLong.of(now));
                assertNull("geometry remains valid through the inclusive expiry", read(placement, "unplaced"));
                assertArrayEquals("target velocity does not extrapolate authoritative position",
                        new double[]{track.getPosition().x, track.getPosition().y, track.getPosition().z},
                        (double[]) read(placement, "position"), 0);
                assertEquals("clearance uses observed extent and own hull", 2 + Math.sqrt(14),
                        (double) read(placement, "keepOut"), 0);
            }
            assertEquals("a later tick must expire the measured target", "MEASUREMENT_EXPIRED",
                    String.valueOf(read(place(target, craft(cell), OptionalLong.of(expiry + 1)), "unplaced")));
            assertEquals("absence of a clock is an explicit refusal", "NO_MEASUREMENT_CLOCK",
                    String.valueOf(read(place(target, craft(cell), OptionalLong.empty()), "unplaced")));
            assertEquals("a recycled world slot cannot reuse another logical cell's measurement", "NO_FRAME",
                    String.valueOf(read(place(target, craft(GalacticCoord.ofSectorLocal(sample + 1, 0, 0, 0, 0, 0)), OptionalLong.of(expiry)), "unplaced")));
        }
    }

    private MotionSlot.Craft craft(GalacticCoord cell) {
        return new MotionSlot.Craft(new UUID(0, 1), 3, cell, new double[3], new double[3],
                FreeFlightPhysics.Quat.IDENTITY, null, new double[3], 1, 2, 2, 1, 1);
    }

    /** Reflection only opens package-private pure placement, without exposing a new production API. */
    private Object place(GuidanceTarget target, MotionSlot.Craft craft, OptionalLong clock) throws Exception {
        Surroundings observations = (Surroundings) Proxy.newProxyInstance(Surroundings.class.getClassLoader(),
                new Class<?>[]{Surroundings.class}, (proxy, method, args) -> {
                    if (method.getName().equals("measurementClock")) return clock;
                    throw new AssertionError("held measurement attempted a world lookup: " + method.getName());
                });
        Method placement = GuidanceTarget.class.getDeclaredMethod("placeIn", MotionSlot.Craft.class, Surroundings.class);
        placement.setAccessible(true);
        return placement.invoke(target, craft, observations);
    }

    private Object read(Object placement, String name) throws Exception {
        Method property = placement.getClass().getDeclaredMethod(name);
        property.setAccessible(true);
        return property.invoke(placement);
    }
}
