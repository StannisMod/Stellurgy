package dev.stannismod.stellurgy.gravity;

import dev.stannismod.stellurgy.integration.vs.DeckFrameTick;
import dev.stannismod.stellurgy.api.FreeFlightPhysics;
import dev.stannismod.stellurgy.util.GravityHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/** Runs a WORLD-host body's kinematics on its own down while positions keep their WORLD meaning. */
public final class WorldBodyFrameTick {
    private WorldBodyFrameTick() {}

    public static final class State {
        final World world;
        BodyFrame frame;
        BodyFrame nextFrame;
        GravityFieldSample fields;
        Vec3d resultantWorldG;
        Vec3d supportNormalBody, dampingInputBody;
        double normalDamping;
        float tangentDamping;
        boolean tangentDampingRead;
        boolean updating, preparing, hasPhysicsFrame, releaseAfterUpdate;

        private State(World world, BodyFrame frame) {
            this.world = world;
            this.frame = frame;
        }
    }

    public static final class Read {
        private final World world;
        private final int bodyTick;
        private final GravityFieldSample sample;

        private Read(Entity body, GravityFieldSample sample) {
            this.world = body.world;
            this.bodyTick = body.ticksExisted;
            this.sample = sample;
        }
    }

    public static GravityFieldSample preparedWorldFields(Entity body) {
        if (!(body instanceof FieldFramedBody)) return null;
        Read read = ((FieldFramedBody) body).stellurgy$worldFieldRead();
        return read != null && read.world == body.world && read.bodyTick == body.ticksExisted ? read.sample : null;
    }

    public static void finishRead(Entity body) {
        if (body instanceof FieldFramedBody) ((FieldFramedBody) body).stellurgy$setWorldFieldRead(null);
    }

    public static State state(Entity body) {
        return body instanceof FieldFramedBody ? ((FieldFramedBody) body).stellurgy$fieldFrame() : null;
    }

    public static boolean updating(Entity body) {
        State state = state(body);
        return state != null && state.world == body.world && state.updating;
    }

    public static BodyFrame atFeet(Entity body) {
        State state = state(body);
        if (state == null || state.world != body.world || !state.hasPhysicsFrame) return null;
        return new BodyFrame(Vec3d.ZERO, body.getPositionVector(), state.frame.rotationToHost());
    }

    public static Vec3d forcePointWorldBlocks(Entity body) {
        BodyFrame frame = atFeet(body);
        return frame == null ? new Vec3d(body.posX, body.posY + body.height / 2.0, body.posZ)
                : frame.bodyPointInHostBlocks(new Vec3d(0, body.height / 2.0, 0));
    }

    public static boolean update(Entity body) {
        if (!(body instanceof FieldFramedBody) || body instanceof EntityPlayer || body.isRiding()
                || BodyPull.perG(body.getClass()) == 0 || DeckFrameTick.holds(body)) return false;
        FieldFramedBody slot = (FieldFramedBody) body;
        State previous = state(body);
        if (previous == null && !GravitySources.of(body.world).hasWorldEmitters()) return false;
        if (previous != null && previous.world != body.world) {
            slot.stellurgy$setFieldFrame(null);
            previous = null;
        }
        GravityFieldSample fields = GravityResolution.sampleOnBody(body);
        slot.stellurgy$setWorldFieldRead(new Read(body, fields));
        boolean worldCovered = fields.coveringEmitters().containsValue(GravityHost.world());
        if (!worldCovered) {
            slot.stellurgy$setFieldFrame(null);
            if (previous != null && previous.hasPhysicsFrame) {
                double half = body.width / 2.0;
                body.setEntityBoundingBox(new AxisAlignedBB(body.posX - half, body.posY, body.posZ - half,
                        body.posX + half, body.posY + body.height, body.posZ + half));
            }
            return false;
        }
        BodyFrame frame = previous == null
                ? new BodyFrame(Vec3d.ZERO, body.getPositionVector(), FreeFlightPhysics.Quat.IDENTITY)
                : atFeet(body);
        State current = previous == null ? new State(body.world, frame) : previous;
        current.fields = fields;
        current.resultantWorldG = GravityResolution.knownContribution(body.world, fields)
                .addVector(0, -GravityHandler.worldBaselineG(body), 0);
        current.nextFrame = fields.complete() ? frame.alignedToResultantG(current.resultantWorldG) : frame;
        slot.stellurgy$setFieldFrame(current);
        current.preparing = true;
        try {
            body.onUpdate();
        } finally {
            current.preparing = false;
            if (current.updating) {
                current.updating = false;
                Vec3d hostMotion = current.frame.bodyDirectionInHost(new Vec3d(body.motionX, body.motionY, body.motionZ));
                body.motionX = hostMotion.x; body.motionY = hostMotion.y; body.motionZ = hostMotion.z;
                if (current.releaseAfterUpdate || body.isRiding()) release(body);
                else restoreHostBounds(body);
            } else if (!current.hasPhysicsFrame || current.releaseAfterUpdate) {
                release(body);
            }
        }
        return true;
    }

    /** Entry is the body's actual gravity hook; custom updates that never reach it keep their own axes. */
    public static void activate(Entity body) {
        State state = state(body);
        if (state == null || state.world != body.world || !state.preparing || state.updating) return;
        state.frame = state.nextFrame;
        Vec3d motion = state.frame.hostDirectionInBody(new Vec3d(body.motionX, body.motionY, body.motionZ));
        body.motionX = motion.x; body.motionY = motion.y; body.motionZ = motion.z;
        state.updating = true;
        state.hasPhysicsFrame = true;
        restoreHostBounds(body);
        BodyFrameMove.resolveShapeOverlap(body);
    }

    public static void release(Entity body) {
        if (!(body instanceof FieldFramedBody)) return;
        State state = state(body);
        if (state != null && state.updating) {
            state.releaseAfterUpdate = true;
            return;
        }
        ((FieldFramedBody) body).stellurgy$setFieldFrame(null);
        finishRead(body);
        if (state != null && state.hasPhysicsFrame) {
            double half = body.width / 2.0;
            body.setEntityBoundingBox(new AxisAlignedBB(body.posX - half, body.posY, body.posZ - half,
                    body.posX + half, body.posY + body.height, body.posZ + half));
        }
    }

    public static Vec3d resultantBodyG(Entity body) {
        State state = state(body);
        if (!updating(body)) throw new IllegalStateException("no WORLD body-frame update: " + body);
        return state.frame.hostDirectionInBody(state.resultantWorldG);
    }

    public static void noteContactNormal(Entity body, Vec3d normalBody) {
        if (updating(body)) state(body).supportNormalBody = normalBody;
    }

    public static void beginLivingDamping(Entity body, double nativeNormalMultiplier) {
        if (!updating(body)) return;
        State state = state(body);
        state.dampingInputBody = new Vec3d(body.motionX, body.motionY, body.motionZ);
        state.normalDamping = nativeNormalMultiplier;
        state.tangentDampingRead = false;
    }

    public static void readLivingTangentDamping(Entity body, float nativeTangentMultiplier) {
        if (!updating(body)) return;
        State state = state(body);
        if (state.dampingInputBody == null) throw new IllegalStateException("native damping input was not captured");
        state.tangentDamping = nativeTangentMultiplier;
        state.tangentDampingRead = true;
    }

    public static void finishLivingDamping(Entity body) {
        if (!updating(body)) return;
        State state = state(body);
        if (state.dampingInputBody == null || !state.tangentDampingRead) {
            throw new IllegalStateException("native living damping coefficients were not captured");
        }
        // With no supporting contact vanilla's normal is the body's own vertical.
        Vec3d normal = state.supportNormalBody == null ? new Vec3d(0, 1, 0) : state.supportNormalBody;
        Vec3d damped = BodyFrameContacts.dampOnContact(state.dampingInputBody, normal,
                state.tangentDamping, state.normalDamping);
        body.motionX = damped.x; body.motionY = damped.y; body.motionZ = damped.z;
        state.dampingInputBody = null;
    }

    /** Replaces a living update's native gravity at that same phase, without a head-of-tick impulse. */
    public static double livingGravityMagnitude(Entity body, double nativePullBlocksPerTickSquared) {
        if (!updating(body)) return nativePullBlocksPerTickSquared;
        Vec3d gravity = resultantBodyG(body);
        body.motionX += nativePullBlocksPerTickSquared * gravity.x;
        body.motionZ += nativePullBlocksPerTickSquared * gravity.z;
        return -nativePullBlocksPerTickSquared * gravity.y;
    }

    public static Vec3d cachedFieldBodyG(Entity body) {
        State state = state(body);
        if (!updating(body)) throw new IllegalStateException("no WORLD body-frame update: " + body);
        return state.frame.hostDirectionInBody(state.fields.knownFieldWorldG());
    }

    public static void restoreHostBounds(Entity body) {
        BodyFrame frame = atFeet(body);
        if (frame == null) return;
        double half = body.width / 2.0;
        body.setEntityBoundingBox(frame.bodyBoxInHostBounds(new AxisAlignedBB(-half, 0, -half, half, body.height, half)));
    }

    public static Vec3d floorPointHostBlocks(Entity body, double belowFeetBlocks) {
        BodyFrame frame = atFeet(body);
        return frame == null ? body.getPositionVector().addVector(0, -belowFeetBlocks, 0)
                : frame.bodyPointInHostBlocks(new Vec3d(0, -belowFeetBlocks, 0));
    }

    public static float headingBodyDegrees(Entity body, float worldYawDegrees) {
        if (!updating(body)) return worldYawDegrees;
        double angle = Math.toRadians(worldYawDegrees);
        Vec3d direction = state(body).frame.hostDirectionInBody(new Vec3d(-Math.sin(angle), 0, Math.cos(angle)));
        return (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
    }
}
