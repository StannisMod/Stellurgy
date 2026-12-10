package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.Test;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The world carry must not acquire the magnitude of a shipyard address (INV-VSK-21). */
public class ShipCarryTransformTest {

    /**
     * Covers equal poses, translation, rotation and a changed centre, at near and far shipyard
     * addresses and at small and large world coordinates. The oracle places the material point
     * about the centre with quaternions; it never builds either large shipyard matrix.
     * Does not see the carry's world collision or its association with an entity.
     */
    @Pins("INV-VSK-21")
    @RedWitness(member = "ShipTransform#createTransform",
            at = "return rotation.setTranslation(current.posX + centreChange.x - previousPosition.x,"
                    + " current.posY + centreChange.y - previousPosition.y,"
                    + " current.posZ + centreChange.z - previousPosition.z);",
            replacedBy = "return current.subspaceToGlobal.mul(prev.globalToSubspace, new Matrix4d());",
            fails = "material point carry must not depend on shipyard address", on = "2026-11-04")
    @Test
    public void aMaterialPointIsCarriedWithoutShipyardAddressError() {
        Random random = new Random(821L);
        int[] visited = new int[4];
        for (int mode = 0; mode < visited.length; mode++) {
            for (double worldScale : new double[]{5000.0, 25000000.0}) {
                for (double yardX : new double[]{0.0, 19200000.0, 29900000.0}) {
                    for (int sample = 0; sample < 32; sample++) {
                        Quaterniond oldRotation = new Quaterniond().rotationXYZ(
                                random.nextDouble() * Math.PI * 2, random.nextDouble() * Math.PI * 2,
                                random.nextDouble() * Math.PI * 2);
                        Quaterniond newRotation = mode >= 2 ? new Quaterniond().rotationXYZ(
                                random.nextDouble() * Math.PI * 2, random.nextDouble() * Math.PI * 2,
                                random.nextDouble() * Math.PI * 2) : new Quaterniond(oldRotation);
                        Vector3d oldPosition = new Vector3d(worldScale, 150.0, -worldScale * 0.7);
                        Vector3d newPosition = new Vector3d(oldPosition);
                        if (mode != 0) {
                            newPosition.add(0.15, -0.08, 0.03);
                        }
                        Vector3d oldCentre = new Vector3d(yardX, 128.0, 409600.0);
                        Vector3d centreChange = mode == 3 ? new Vector3d(0.5, -0.25, 1.0) : new Vector3d();
                        Vector3d newCentre = new Vector3d(oldCentre).add(centreChange);
                        Vector3d offset = new Vector3d(random.nextDouble() * 16 - 8,
                                random.nextDouble() * 16 - 8, random.nextDouble() * 16 - 8);
                        Vector3d worldPoint = oldRotation.transform(new Vector3d(offset)).add(oldPosition);
                        Vector3d expected = newRotation.transform(new Vector3d(offset).sub(centreChange))
                                .add(newPosition);
                        ShipTransform previous = new ShipTransform(oldPosition, oldRotation, oldCentre);
                        ShipTransform current = new ShipTransform(newPosition, newRotation, newCentre);
                        Vector3d actual = ShipTransform.createTransform(previous, current)
                                .transformPosition(new Vector3d(worldPoint));
                        // Rigid rotations, differences and sums of world-sized values: 64 ulps allow
                        // their roundoff without allowing the much larger shipyard coordinate to enter.
                        double tolerance = 64 * Math.ulp(worldScale);
                        assertTrue("material point carry must not depend on shipyard address: mode=" + mode
                                + " yardX=" + yardX + " error=" + actual.distance(expected)
                                + " tolerance=" + tolerance, actual.distance(expected) <= tolerance);
                        visited[mode]++;
                    }
                }
            }
        }
        for (int count : visited) {
            assertEquals("each motion regime must reach every scale, yard and sample", 2 * 3 * 32, count);
        }
    }
}
