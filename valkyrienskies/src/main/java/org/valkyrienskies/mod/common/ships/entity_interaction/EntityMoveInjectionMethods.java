package org.valkyrienskies.mod.common.ships.entity_interaction;

import dev.stannismod.stellurgy.gravity.BodyFrameMove;
import net.minecraft.entity.Entity;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import org.joml.Vector3d;
import org.valkyrienskies.mod.common.ships.entity_interaction.EntityCollisionInjector;
import org.valkyrienskies.mod.common.ships.entity_interaction.EntityCollisionInjector.IntermediateMovementVariableStorage;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.mod.common.util.ValkyrienUtils;
import org.valkyrienskies.api.TransformType;

import java.util.Optional;

/**
 * This class used to do more (We made Entity.java extend this class in the past); but after tons of
 * refactors this class only exists to hold static methods.
 */
public class EntityMoveInjectionMethods {

    public static IntermediateMovementVariableStorage handleMove(MoverType type, double dx,
        double dy, double dz, Entity this_) {
        // While a world field's frame resolves this body's move, the body's collision box stands in
        // the frame's own coordinates around the origin, not in the world; resolving ship collision
        // for that box would read the world at the frame's origin and could re-issue the move with
        // ship-adjusted deltas. One body is moved by one mechanism per tick: the frame finishes its
        // resolution and restores the world position (BodyFrameMove.restorePosition), and the
        // body's next move is the substrate's again. Null is this method's own "no alteration"
        // answer — the same one it gives a spectator — because a frame resolution in flight is a
        // legitimate state, enforced here rather than asserted.
        if (BodyFrameMove.colliding(this_)) {
            return null;
        }
        if (this_ instanceof EntityPlayer && ((EntityPlayer) this_).isSpectator()) {
            return null;
        }

        double movDistSq = (dx * dx) + (dy * dy) + (dz * dz);

        if (movDistSq > 10000) {
            // Assume this_ will take us to Ship coordinates
            double newX = this_.posX + dx;
            double newY = this_.posY + dy;
            double newZ = this_.posZ + dz;
            BlockPos newPosInBlock = new BlockPos(newX, newY, newZ);
            Optional<PhysicsObject> physicsObject = ValkyrienUtils
                .getPhysoManagingBlock(this_.world, newPosInBlock);

            if (!physicsObject.isPresent()) {
                return null;
            }

            Vector3d endPos = new Vector3d(newX, newY, newZ);
            physicsObject.get()
                .getShipTransformationManager()
                .getCurrentTickTransform()
                .transformPosition(endPos, TransformType.GLOBAL_TO_SUBSPACE);
            dx = endPos.x - this_.posX;
            dy = endPos.y - this_.posY;
            dz = endPos.z - this_.posZ;
        }

        IntermediateMovementVariableStorage alteredMovement = EntityCollisionInjector
            .alterEntityMovement(this_, type, dx, dy, dz);

        return alteredMovement;
    }

}
