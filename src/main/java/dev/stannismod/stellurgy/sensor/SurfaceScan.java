package dev.stannismod.stellurgy.sensor;

import dev.stannismod.stellurgy.api.sensor.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Loaded terrain sampled by active illumination, never by generation metadata. */
final class SurfaceScan {
    private SurfaceScan() { }

    static List<ContactObservation> sweep(World world, Vec3d origin, double range, double plateau,
                                           int rays, String context, String ownShipId) {
        Map<String, ContactObservation> returns = new LinkedHashMap<>();
        String folder = world.provider.getSaveFolder();
        // The store follows a logical space cell even when Forge reuses its carrier dimension.
        java.util.UUID frame = java.util.UUID.nameUUIDFromBytes(
                (folder == null ? "world-root" : "world-store:" + folder).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.util.Set<BlockPos> ownParts = new java.util.HashSet<>();
        if (ownShipId == null) {
            dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState state =
                    dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.getState(
                            dev.stannismod.stellurgy.weapon.WeaponNetworkDomain.INSTANCE, world, new BlockPos(origin));
            if (state == null) return java.util.Collections.emptyList();
            ownParts.addAll(state.getMemberPositions());
        }
        for (int ray = 0; ray < rays; ray++) {
            Vec3d direction;
            if (ray < 6) {
                int axis = ray / 2;
                double sign = ray % 2 == 0 ? 1 : -1;
                direction = new Vec3d(axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0);
            } else {
                double y = 1 - 2 * (ray - 5.5D) / Math.max(1, rays - 6);
                double horizontal = Math.sqrt(Math.max(0, 1 - y * y));
                double azimuth = (ray - 6) * Math.PI * (3 - Math.sqrt(5));
                direction = new Vec3d(Math.cos(azimuth) * horizontal, y, Math.sin(azimuth) * horizontal);
            }
            RayTraceResult hit = firstSurface(world, origin, direction, range, ownParts);
            if (hit == null) continue;
            double distance = origin.distanceTo(hit.hitVec);
            double quality = SignatureModel.activeQuality(distance, range, plateau);
            if (quality <= 0) continue;
            // Aim inside the measured face rather than at a floating-point boundary outside the rock.
            Vec3d point = hit.hitVec.add(direction.scale(1.0E-4D));
            TargetTrack track = TargetTrack.ofSurface(frame, hit.getBlockPos(), point,
                    quality, distance);
            returns.put(track.getContactKey(), new ContactObservation(track, ContactClass.WHITE,
                    ContactObservation.Credential.NOT_MATCHED, context));
        }
        return new ArrayList<>(returns.values());
    }

    private static RayTraceResult firstSurface(World world, Vec3d origin, Vec3d direction, double range, java.util.Set<BlockPos> ownParts) {
        Vec3d end = origin.add(direction.scale(range));
        BlockPos cell = new BlockPos(origin);
        double travelled = 0;
        boolean sourceCell = true;
        while (travelled <= range) {
            if (!world.isBlockLoaded(cell)) return null;
            IBlockState state = world.getBlockState(cell);
            if (!sourceCell && state.getBlock().canCollideCheck(state, false)) {
                RayTraceResult hit = state.collisionRayTrace(world, cell, origin, end);
                if (hit != null) return ownParts.contains(cell) ? null : hit;
            }
            double tx = boundary(origin.x, direction.x, cell.getX());
            double ty = boundary(origin.y, direction.y, cell.getY());
            double tz = boundary(origin.z, direction.z, cell.getZ());
            travelled = Math.min(tx, Math.min(ty, tz));
            if (!Double.isFinite(travelled) || travelled > range) return null;
            cell = cell.add(tx == travelled ? (direction.x > 0 ? 1 : -1) : 0,
                    ty == travelled ? (direction.y > 0 ? 1 : -1) : 0,
                    tz == travelled ? (direction.z > 0 ? 1 : -1) : 0);
            sourceCell = false;
        }
        return null;
    }

    private static double boundary(double origin, double direction, int cell) {
        return direction == 0 ? Double.POSITIVE_INFINITY
                : ((direction > 0 ? cell + 1.0D : cell) - origin) / direction;
    }
}
