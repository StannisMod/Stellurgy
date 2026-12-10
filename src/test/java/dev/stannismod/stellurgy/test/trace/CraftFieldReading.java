package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.gravity.GravityResolution;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.joml.Quaterniond;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.mod.common.util.ValkyrienUtils;
import org.valkyrienskies.api.TransformType;

import java.util.Optional;
import java.util.UUID;

/** Actual geometry of one named craft; test-only, without adding a shipping diagnostic API. */
public final class CraftFieldReading {
    private CraftFieldReading() {}

    /** Maps a declared craft point for arranging an observer and a separate world support. */
    public static String serverPoint(int dimension, String shipId, String subspaceXBlocks,
            String subspaceYBlocks, String subspaceZBlocks) {
        World world = net.minecraftforge.common.DimensionManager.getWorld(dimension);
        double[] point = world == null ? null : VSIntegration.toWorldFrameFor(world, shipId,
                Double.parseDouble(subspaceXBlocks), Double.parseDouble(subspaceYBlocks),
                Double.parseDouble(subspaceZBlocks));
        if (point == null) {
            JsonObject absent = new JsonObject();
            absent.addProperty("ship", shipId);
            absent.addProperty("pointMapped", false);
            return absent.toString();
        }
        JsonObject reading = atPoint(world, UUID.fromString(shipId), new Vec3d(point[0], point[1], point[2]));
        reading.addProperty("pointMapped", true);
        return reading.toString();
    }

    static JsonObject atBody(EntityLivingBase body, UUID ship) {
        JsonObject reading = atPoint(body.world, ship, new Vec3d(body.posX, body.posY, body.posZ));
        reading.addProperty("e", body.getEntityId());
        BlockPos belowFeet = new BlockPos(body.posX, Math.nextDown(body.posY), body.posZ);
        net.minecraft.block.state.IBlockState floor = body.world.getBlockState(belowFeet);
        AxisAlignedBB floorBox = floor.getCollisionBoundingBox(body.world, belowFeet);
        double feetY = body.getEntityBoundingBox().minY;
        boolean onTop = floorBox != null && Math.abs(floorBox.maxY + belowFeet.getY() - feetY)
                <= Math.ulp(Math.max(Math.abs(floorBox.maxY + belowFeet.getY()), Math.abs(feetY)));
        reading.addProperty("onWorldStone", onTop && floor.getBlock() == Blocks.STONE);
        reading.addProperty("reportedOnGround", body.onGround);
        reading.addProperty("floorBlock", String.valueOf(floor.getBlock().getRegistryName()));
        return reading;
    }

    private static JsonObject atPoint(World world, UUID ship, Vec3d worldPoint) {
        JsonObject reading = new JsonObject();
        reading.addProperty("ship", ship.toString());
        reading.addProperty("worldX", worldPoint.x);
        reading.addProperty("worldY", worldPoint.y);
        reading.addProperty("worldZ", worldPoint.z);
        PhysicsObject craft = ValkyrienUtils.getPhysObjWorld(world).getPhysObjectFromUUID(ship);
        AxisAlignedBB bounds = craft == null ? null : craft.getShipBB();
        reading.addProperty("craftLoaded", craft != null);
        reading.addProperty("aabbKnown", bounds != null);
        ShipTransform tickPose = craft == null ? null : craft.getShipTransformationManager().getCurrentTickTransform();
        ShipTransform pose = craft == null ? null : world.isRemote
                ? craft.getShipTransformationManager().getRenderTransform() : tickPose;
        reading.addProperty("poseKnown", pose != null);
        reading.addProperty("poseFrame", world.isRemote ? "clientRender" : "serverTick");
        if (pose != null) {
            Quaterniond rotation = pose.rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
            reading.addProperty("qw", rotation.w);
            reading.addProperty("qx", rotation.x);
            reading.addProperty("qy", rotation.y);
            reading.addProperty("qz", rotation.z);
            if (tickPose != null) {
                Quaterniond tickRotation = tickPose.rotationQuaternion(TransformType.SUBSPACE_TO_GLOBAL);
                double norm = Math.sqrt(rotation.lengthSquared() * tickRotation.lengthSquared());
                double dot = Math.abs(rotation.dot(tickRotation) / norm);
                reading.addProperty("tickPoseGapRadians", 2.0 * Math.acos(Math.min(1.0, dot)));
            }
        }
        if (bounds == null) {
            reading.add("insideRawAabb", JsonNull.INSTANCE);
        } else {
            reading.addProperty("insideRawAabb", bounds.contains(worldPoint));
            reading.addProperty("minX", bounds.minX);
            reading.addProperty("minY", bounds.minY);
            reading.addProperty("minZ", bounds.minZ);
            reading.addProperty("maxX", bounds.maxX);
            reading.addProperty("maxY", bounds.maxY);
            reading.addProperty("maxZ", bounds.maxZ);
        }
        double[] local = VSIntegration.toShipFrameFor(world, ship.toString(), worldPoint.x, worldPoint.y, worldPoint.z);
        Optional<Boolean> field = local == null ? Optional.empty() : GravityResolution.craftFieldCoverage(
                world, ship.toString(), new Vec3d(local[0], local[1], local[2]),
                StellurgyConfiguration.getCurrentConfig().shipGravityByDefault);
        reading.addProperty("fieldKnown", field.isPresent());
        if (field.isPresent()) reading.addProperty("fieldCovered", field.get());
        else reading.add("fieldCovered", JsonNull.INSTANCE);
        if (local != null) {
            reading.addProperty("subspaceX", local[0]);
            reading.addProperty("subspaceY", local[1]);
            reading.addProperty("subspaceZ", local[2]);
        }
        return reading;
    }
}
