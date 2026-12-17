package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.api.sensor.*;
import dev.stannismod.stellurgy.sensor.TacticalDisplay;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;

import java.util.*;
import static org.junit.Assert.*;

/** Pure picture projection and wire boundary. Actual delivery and drawing belong to the client tier. */
public class TacticalDisplayTest {
    /** Pure designation foundation of MECH-FCS-31; UI and actual weapon handoff are separate client checks. */
    @Test
    @Pins("MECH-FCS-31")
    @RedWitness(member = "WeaponNetworkState#designateContactFrom", at = "if (contact.subjectId.equals(key)) {",
            replacedBy = "if (Boolean.TRUE) {", fails = "a forged or disappeared selection is refused", on = "2026-11-25")
    public void aSelectionCannotTurnIntoTheNextRowAndUsesOnlyHeldGeometry() {
        for (ContactClass classification : ContactClass.values()) {
            dev.stannismod.stellurgy.sensor.TacticalPicture picture = new dev.stannismod.stellurgy.sensor.TacticalPicture(
                    InstallationId.ground(0, net.minecraft.util.math.BlockPos.ORIGIN), new ContactTolerance(.2, .4, 0),
                    event -> { }, () -> { });
            dev.stannismod.stellurgy.weapon.WeaponNetworkState state = new dev.stannismod.stellurgy.weapon.WeaponNetworkState();
            state.bindPicture(picture, dev.stannismod.stellurgy.sensor.ThreatOrder.of(Vec3d.ZERO, Vec3d.ZERO, .5), true, .5);
            TargetTrack measured = TargetTrack.ofEntityExtent(new UUID(396, classification.ordinal()),
                    new net.minecraft.util.math.AxisAlignedBB(4, 5, 6, 5, 6, 7), Vec3d.ZERO, .25, SensorMode.ACTIVE, 0, 10);
            picture.publishCurrent("sensor", Collections.singletonList(new ContactObservation(measured,
                    classification == ContactClass.WHITE ? ContactClass.WHITE : ContactClass.YELLOW,
                    classification == ContactClass.GREEN ? ContactObservation.Credential.MATCHED
                            : ContactObservation.Credential.NOT_MATCHED, "test")), 1, 1);
            if (classification == ContactClass.RED) picture.observe(
                    dev.stannismod.stellurgy.api.event.PictureEvent.Act.HIT_TAKEN, measured.getPosition(),
                    Vec3d.ZERO, 100, 1, 0, 1);
            assertFalse("a forged or disappeared selection is refused", state.designateContact("not-held", 1));
            assertTrue("every class can be designated", state.designateContact(measured.getContactKey(), 1));
            assertEquals("only the held geometry is followed", measured.getPosition(), state.getDesignatedTrack(1).getPosition());
            dev.stannismod.stellurgy.weapon.WeaponNetworkState loaded = new dev.stannismod.stellurgy.weapon.WeaponNetworkState();
            loaded.adoptOrders(state.writeOrders(), 1);
            assertEquals("designation persists as an opaque key", measured.getContactKey(), loaded.getDesignatedContactKey());
            picture.advance(3);
            assertNull("expiry suspends the order", state.getDesignatedTrack(3));
            assertFalse("an expired key cannot be designated anew", state.designateContact(measured.getContactKey(), 3));
            state.clearTarget();
            assertNull("clear retracts the designation", state.getDesignatedContactKey());
        }
    }
    /** Every class, independent observers, empty/nonempty, fresh/aged; identities carry no descriptive metadata. */
    @Test
    @Pins("INV-FCS-28")
    @RedWitness(member = "TacticalDisplay#writeWithProvenance", at = "row.setString(\"class\", contact.classification.name());",
            replacedBy = "row.setString(\"class\", \"RED\");", fails = "observer class", on = "2026-11-25")
    @RedWitness(member = "TargetTrack#ofSurface", at = "java.util.Objects.requireNonNull(measurementFrame)",
            replacedBy = "\"one-frame\"", fails = "different logical frames cannot share a surface selection", on = "2026-11-25")
    public void onlyHeldMeasurementsAndTheirObserverClassCrossTheBoundary() {
        TargetTrack track = TargetTrack.ofEntity(UUID.fromString("ddbe2258-0cff-470b-bd0b-d98a94516c3e"),
                new Vec3d(3, -4, 12), Vec3d.ZERO, 0.37D, SensorMode.PASSIVE, 1, 13);
        assertEquals("an empty picture invents no marks", 0,
                TacticalDisplay.write(Collections.emptyList(), 10, null, null).getTagList("contacts", 10).tagCount());
        for (ContactClass classification : ContactClass.values()) {
            for (long age : new long[]{0, 1, 200}) {
                PictureContact contact = new PictureContact(track, classification, 10, false, 0);
                NBTTagList rows = TacticalDisplay.write(Collections.singletonList(contact), 10 + age,
                        track.getContactKey(), null).getTagList("contacts", 10);
                assertEquals("one held measurement makes one mark", 1, rows.tagCount());
                NBTTagCompound row = rows.getCompoundTagAt(0);
                assertEquals("observer class", classification.name(), row.getString("class"));
                assertEquals("the measured point crosses unchanged", 3, row.getDouble("x"), 0);
                assertEquals("quality is explicit", .37D, row.getDouble("quality"), 0);
                assertEquals("age is explicit", age, row.getLong("age"));
                assertEquals("manual provenance", "player", row.getString("designation"));
                assertEquals("only measured fields", new HashSet<>(Arrays.asList("key", "x", "y", "z", "class",
                        "quality", "age", "designation")), row.getKeySet());
            }
        }
        PictureContact contact = new PictureContact(track, ContactClass.WHITE, 10, false, 0);
        assertEquals("automatic acquisition is not a player order", "sensor", TacticalDisplay.write(
                Collections.singletonList(contact), 10, null, track.getContactKey()).getTagList("contacts", 10)
                .getCompoundTagAt(0).getString("designation"));
        net.minecraft.util.math.BlockPos block = new net.minecraft.util.math.BlockPos(3, 4, 5);
        TargetTrack firstFrame = TargetTrack.ofSurface(new UUID(1, 1), block, Vec3d.ZERO, 1, 1);
        TargetTrack secondFrame = TargetTrack.ofSurface(new UUID(1, 2), block, Vec3d.ZERO, 1, 1);
        assertNotEquals("different logical frames cannot share a surface selection",
                firstFrame.getContactKey(), secondFrame.getContactKey());
        assertTrue("an absent designated measurement remains an explicit standing order",
                TacticalDisplay.write(Collections.emptyList(), 10, firstFrame.getContactKey(), null).getBoolean("designationLost"));
    }

    /** Both signs, behind/ahead, poles, coincidence, arbitrary translation and rolled/pitched/yawed viewer. */
    @Test
    @Pins("INV-FCS-29")
    @RedWitness(member = "TacticalDisplay#relative", at = "Math.atan2(x, z)", replacedBy = "Math.atan2(-x, z)",
            fails = "right bearing", on = "2026-11-25")
    @RedWitness(member = "TacticalDisplay#markHalfWidth", at = "1 - Math.max(0, Math.min(1, quality))",
            replacedBy = "Math.max(0, Math.min(1, quality))", fails = "lower quality never sharpens", on = "2026-11-25")
    public void relativeReadingsRotateWithTheViewerAndPoorQualityWidensTheMark() {
        Random random = new Random(396);
        int rightCases = 0, leftCases = 0, aboveCases = 0, belowCases = 0;
        // The display rounds angles/range to whole units; 1e-6 is below one millionth of a printed unit.
        double tolerance = 1.0E-6D;
        for (int i = 0; i < 512; i++) {
            FreeFlightPhysics.Quat q = new FreeFlightPhysics.Quat(random.nextGaussian(), random.nextGaussian(),
                    random.nextGaussian(), random.nextGaussian()).normalized();
            Vec3d eye = new Vec3d(random.nextDouble() * 3e7, random.nextDouble() * 256, random.nextDouble() * 3e7);
            double bearing = -179 + random.nextDouble() * 358;
            double elevation = -89 + random.nextDouble() * 178;
            double range = 1 + random.nextDouble() * 10000;
            double b = Math.toRadians(bearing), e = Math.toRadians(elevation);
            // Viewer forward is +Z, right is -X under Minecraft's look convention.
            double[] delta = q.rotate(-range * Math.sin(b) * Math.cos(e), range * Math.sin(e), range * Math.cos(b) * Math.cos(e));
            double[] f = q.rotate(0, 0, 1), u = q.rotate(0, 1, 0);
            double[] reading = TacticalDisplay.relative(eye.addVector(delta[0], delta[1], delta[2]), eye,
                    new Vec3d(f[0], f[1], f[2]), new Vec3d(u[0], u[1], u[2]));
            assertEquals("right bearing case " + i + " expected " + bearing, bearing, reading[1], tolerance);
            assertEquals("elevation case " + i, elevation, reading[2], tolerance);
            assertEquals("range case " + i, range, reading[0], tolerance);
            if (bearing > 0) rightCases++; else leftCases++;
            if (elevation > 0) aboveCases++; else belowCases++;
        }
        assertTrue("the sweep visits both signs on both axes", Math.min(Math.min(rightCases, leftCases),
                Math.min(aboveCases, belowCases)) > 128);
        int previous = TacticalDisplay.markHalfWidth(1);
        for (int step = 1; step <= 1000; step++) {
            int width = TacticalDisplay.markHalfWidth(1 - step / 1000.0D);
            assertTrue("lower quality never sharpens", width >= previous);
            previous = width;
        }
        assertTrue("zero quality is visibly poorer than full quality", TacticalDisplay.markHalfWidth(0) > TacticalDisplay.markHalfWidth(1));
        for (int sign : new int[]{-1, 1}) {
            double[] pole = TacticalDisplay.relative(new Vec3d(-1, 0, 0), Vec3d.ZERO,
                    new Vec3d(0, sign, 0), new Vec3d(0, 0, -sign));
            assertEquals("right remains right at either pole", 90, pole[1], tolerance);
        }
        double[] coincident = TacticalDisplay.relative(Vec3d.ZERO, Vec3d.ZERO,
                new Vec3d(0, 0, 1), new Vec3d(0, 1, 0));
        assertEquals("a coincident measurement has zero range", 0, coincident[0], 0);
    }
}
