package dev.stannismod.stellurgy.test.integration;

import dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat;
import dev.stannismod.stellurgy.gravity.BodyFrame;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.Regions;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.util.OrientedBox;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;

import static org.junit.Assert.assertTrue;

/** Gravity-field geometry handed to the actual SAT collider; no world ownership, movement loop or camera. */
public class GravityFieldJointsTest {
    /** INV-GRV-07: quarter-turn moves use vanilla's oracle; a diamond's face supplies the oblique oracle. */
    @Pins("INV-GRV-07")
    @Regions(of = "INV-GRV-07", value = {"identity frame", "quarter-turn frame", "oblique frame",
            "translated frame", "broad phase"})
    @RedWitness(member = "BodyFrame#hostAxisAlignedBoxInBody",
            at = "new double[][]{{x.x, x.y, x.z}, {y.x, y.y, y.z}, {z.x, z.y, z.z}}",
            replacedBy = "new double[][]{{1, 0, 0}, {0, 1, 0}, {0, 0, 1}}",
            fails = "mapped obstacle must preserve swept contact", on = "2026-12-08")
    @RedWitness(member = "BodyFrame#bodyBoxInHostBounds",
            at = "return new AxisAlignedBB(center.x - hx, center.y - hy, center.z - hz, center.x + hx, center.y + hy, center.z + hz);",
            replacedBy = "return box;", fails = "broad phase must bound the actual transformed query", on = "2026-12-08")
    @Test
    public void aBodyFramesObstaclesKeepTheirFacesAndSweptContact() {
        int identity = 0, quarter = 0, translated = 0, oblique = 0, broad = 0;
        for (Vec3d bodyAnchor : new Vec3d[]{Vec3d.ZERO, new Vec3d(28000000, 150, -28000000)}) {
            Vec3d hostAnchor = new Vec3d(-7890, 72, 3456);
            AxisAlignedBB obstacle = new AxisAlignedBB(hostAnchor.x - 1, hostAnchor.y - 0.7, hostAnchor.z - 2,
                    hostAnchor.x + 1, hostAnchor.y + 0.7, hostAnchor.z + 2);
            for (int degrees = 0; degrees < 360; degrees += 90) {
                BodyFrame frame = new BodyFrame(bodyAnchor, hostAnchor, Quat.fromAxisAngle(0, 0, 1, degrees));
                OrientedBox actual = frame.hostAxisAlignedBoxInBody(obstacle);
                AxisAlignedBB expected = rotatedBounds(obstacle, hostAnchor, bodyAnchor, -Math.toRadians(degrees));
                verifyMappedContact(expected, actual);
                if (degrees == 0) identity++;
                else quarter++;
                if (bodyAnchor != Vec3d.ZERO) translated++;
            }
            AxisAlignedBB cube = new AxisAlignedBB(hostAnchor.x - 1, hostAnchor.y - 1, hostAnchor.z - 1,
                    hostAnchor.x + 1, hostAnchor.y + 1, hostAnchor.z + 1);
            BodyFrame diagonal = new BodyFrame(bodyAnchor, hostAnchor, Quat.fromAxisAngle(0, 0, 1, 45));
            OrientedBox diamond = diagonal.hostAxisAlignedBoxInBody(cube);
            AxisAlignedBB mover = new AxisAlignedBB(bodyAnchor.x - 3.1, bodyAnchor.y + 1.1, bodyAnchor.z - 0.1,
                    bodyAnchor.x - 2.9, bodyAnchor.y + 1.3, bodyAnchor.z + 0.1);
            // The grown diamond has |x|+|y| <= sqrt(2)+2r. Its enclosing AABB stops 1.1 blocks early.
            double expected = 3 - (Math.sqrt(2) + 0.2 - 1.2);
            double actual = 6 * diamond.clip(mover, 6, 0, 0);
            assertTrue("mapped obstacle must preserve its oblique face rather than its enclosing AABB: " + actual,
                    Math.abs(actual - expected) <= 2 * OrientedBox.CONTACT);
            oblique++;
            for (int degrees = 0; degrees < 360; degrees += 15) {
                BodyFrame frame = new BodyFrame(bodyAnchor, hostAnchor, Quat.fromAxisAngle(0, 0, 1, degrees));
                AxisAlignedBB query = new AxisAlignedBB(bodyAnchor.x - 0.6, bodyAnchor.y - 0.4, bodyAnchor.z - 0.8,
                        bodyAnchor.x + 0.9, bodyAnchor.y + 1.7, bodyAnchor.z + 0.3);
                AxisAlignedBB bounds = frame.bodyBoxInHostBounds(query);
                AxisAlignedBB corners = rotatedBounds(query, bodyAnchor, hostAnchor, Math.toRadians(degrees));
                double tolerance = Math.max(1e-12, 32 * Math.ulp(Math.max(Math.abs(bodyAnchor.x), Math.abs(hostAnchor.x))));
                assertTrue("broad phase must bound the actual transformed query: " + degrees + " " + bounds + " / " + corners,
                        Math.abs(bounds.minX - corners.minX) <= tolerance && Math.abs(bounds.minY - corners.minY) <= tolerance
                                && Math.abs(bounds.minZ - corners.minZ) <= tolerance && Math.abs(bounds.maxX - corners.maxX) <= tolerance
                                && Math.abs(bounds.maxY - corners.maxY) <= tolerance && Math.abs(bounds.maxZ - corners.maxZ) <= tolerance);
                broad++;
            }
        }
        assertTrue("both anchor placements must visit every frame/collider region",
                identity == 2 && quarter == 6 && translated == 4 && oblique == 2 && broad == 48);
    }

    private static void verifyMappedContact(AxisAlignedBB expected, OrientedBox actual) {
        double[] low = {expected.minX, expected.minY, expected.minZ};
        double[] high = {expected.maxX, expected.maxY, expected.maxZ};
        for (int axis = 0; axis < 3; axis++) {
            for (int sign : new int[]{-1, 1}) {
                double[] center = {(expected.minX + expected.maxX) * 0.5,
                        (expected.minY + expected.maxY) * 0.5, (expected.minZ + expected.maxZ) * 0.5};
                center[axis] = sign > 0 ? low[axis] - 3 : high[axis] + 3;
                AxisAlignedBB mover = new AxisAlignedBB(center[0] - 0.1, center[1] - 0.1, center[2] - 0.1,
                        center[0] + 0.1, center[1] + 0.1, center[2] + 0.1);
                double input = 10 * sign;
                double wanted = axis == 0 ? expected.calculateXOffset(mover, input)
                        : axis == 1 ? expected.calculateYOffset(mover, input) : expected.calculateZOffset(mover, input);
                double got = axis == 0 ? actual.calculateXOffset(mover, input)
                        : axis == 1 ? actual.calculateYOffset(mover, input) : actual.calculateZOffset(mover, input);
                assertTrue("the vanilla oracle must actually collide on every tested axis", Math.abs(wanted) < Math.abs(input));
                assertTrue("mapped obstacle must preserve swept contact: axis=" + axis + " sign=" + sign
                                + " expected=" + wanted + " actual=" + got,
                        Math.abs(wanted - got) <= OrientedBox.CONTACT + Math.max(1e-12,
                                32 * Math.ulp(Math.max(Math.abs(center[0]), Math.max(Math.abs(center[1]), Math.abs(center[2]))))));
            }
        }
    }

    /** Independent corner enumeration under the experiment's analytic Z rotation. */
    private static AxisAlignedBB rotatedBounds(AxisAlignedBB input, Vec3d from, Vec3d to, double angle) {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (int corner = 0; corner < 8; corner++) {
            double x = ((corner & 1) == 0 ? input.minX : input.maxX) - from.x;
            double y = ((corner & 2) == 0 ? input.minY : input.maxY) - from.y;
            double z = ((corner & 4) == 0 ? input.minZ : input.maxZ) - from.z;
            double px = to.x + Math.cos(angle) * x - Math.sin(angle) * y;
            double py = to.y + Math.sin(angle) * x + Math.cos(angle) * y;
            double pz = to.z + z;
            minX = Math.min(minX, px); minY = Math.min(minY, py); minZ = Math.min(minZ, pz);
            maxX = Math.max(maxX, px); maxY = Math.max(maxY, py); maxZ = Math.max(maxZ, pz);
        }
        return new AxisAlignedBB(minX, minY, minZ, maxX, maxY, maxZ);
    }
}
