package org.valkyrienskies.mod.common.collision;

import net.minecraft.world.ChunkCache;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.config.VSConfig;
import org.valkyrienskies.mod.common.physics.PhysicsCalculations;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.mod.common.ships.ship_world.PhysicsObject;
import org.valkyrienskies.mod.common.util.datastructures.IBitOctree;
import org.valkyrienskies.mod.common.util.datastructures.ITerrainOctreeProvider;
import valkyrienwarfare.api.TransformType;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds and answers, every physics step, the contacts between one ship and the world's terrain.
 *
 * <p>The hull is its baked distance and surface points ({@link HullDistance}, published by the ship); the terrain
 * is its solid blocks, measured on the spot ({@link TerrainShape}). Two kinds of point meet: a hull surface point
 * sunk into terrain, pushed out along the terrain's way out; and a point of a terrain block's convex edge sunk into
 * the hull, pushed out along the hull's own way out — which is what a hull tipped over an edge needs, because there
 * the terrain's way out is not the hull face's normal. Every contact of a step is answered together with every other
 * contact of the ship's island ({@link ContactIslands}), its contacts with other ships included
 * ({@link ShipPairCollider}).</p>
 *
 * <p>Threads: {@link #tickUpdatingTheCollisionCache}, {@link #stepBody}, {@link #terrainContacts} and
 * {@link #settle} run on the physics thread; {@link #findContacts} runs on the physics pool, one task per ship, and
 * writes only this ship's own step state.</p>
 */
public class WorldPhysicsCollider {

    // Determines how 'bouncy' collisions are
    public static final double COEFFICIENT_OF_RESTITUTION = .52D;

    // Greater coefficients result in more friction
    public static final double KINETIC_FRICTION_COEFFICIENT = .15D;

    /**
     * How far around its surface a hull's distance is baked, blocks: four — past the 3.73 blocks a hull moves in one
     * 1/60 step at the fastest the engine lets it go (it freezes a body at |v|² > 50 000, 223.6 blocks per second),
     * so a contact can be seen coming from as far as any one step can carry it.
     */
    public static final double HULL_BAND = 4.0D;

    /**
     * How far terrain is searched from a sunk hull point for the way out, blocks: two. A resting or landing point
     * sinks hundredths of a block; one sunk deeper than two blocks has passed through the block it hit, and no
     * direction found for it would be the face it came in by.
     */
    private static final double TERRAIN_REACH = 2.0D;

    /** Which kind of point a contact key names, in its third field: a hull surface point, or a terrain edge point. */
    private static final int HULL_POINT = 0;
    private static final int TERRAIN_EDGE_POINT = 1;

    private final PhysicsCalculations calculator;
    private final PhysicsObject parent;
    // The closing speed below which this step's contacts take no restitution; set once per step from
    // this world's gravity and the step length, before any contact is resolved.
    private double restitutionThreshold = ContactSolve.ENGINE_SLOP;
    // This step's contacts — one per point and face kind, however many terrain blocks report it — handed to the
    // island's solve by terrainContacts() and forgotten by settle().
    private final ContactSolve.StepContacts stepContacts = new ContactSolve.StepContacts();
    // The previous step's contacts by key, each with the push it ended that step with: where the same
    // contact appears again, the solve starts from it.
    private final java.util.Map<ContactSolve.Key, ContactSolve.Contact> previousContacts = new java.util.HashMap<>();
    // This step's gravity, set with the threshold above.
    private final Vector3d gravity = new Vector3d();
    // The hull and its pose this step, read once each at its start so every contact of the step is found against
    // the same hull at the same place.
    private HullDistance stepHull;
    private ShipTransform stepPose;
    // What carried the hull against gravity since the last takeSupportingContacts(): counted after each solve,
    // taken by the ship's controller once per physics step, so a craft can tell it is resting ON something and not
    // merely touching it. One immutable value behind one reference: written by settle() on the physics thread
    // after the step's solve, taken on the same thread by the controller in the next step's forces; a count and
    // the velocity that belongs to it are therefore never read apart.
    private final java.util.concurrent.atomic.AtomicReference<Support> supportSinceTaken =
            new java.util.concurrent.atomic.AtomicReference<>(Support.NONE);

    public WorldPhysicsCollider(PhysicsCalculations calculations) {
        this.calculator = calculations;
        this.parent = calculations.getParent();
    }

    /** Once per step, before this ship's contacts are found: gravity, the threshold, the hull and its pose. */
    public void tickUpdatingTheCollisionCache() {
        // The gravity the solver has just applied, through the same function it asked.
        if (VSConfig.doGravity) {
            gravity.set(dev.stannismod.stellurgy.integration.vs.StellurgyWorldGravity.of(parent.getWorld()));
        } else {
            gravity.zero();
        }
        restitutionThreshold = ContactSolve.restitutionThreshold(gravity.length(),
                calculator.getPhysicsTimeDeltaPerPhysTick());
        stepHull = parent.getHullDistance();
        stepPose = parent.getShipTransformationManager().getCurrentPhysicsTransform();
    }

    /**
     * Finds this step's contacts between the hull and the terrain around it: the exposed terrain blocks within a block
     * of the hull's box are gathered; then every hull surface point standing in a solid block is measured against the
     * terrain, and every convex edge point of those blocks against the hull.
     */
    public void findContacts() {
        HullDistance hull = stepHull;
        ShipTransform pose = stepPose;
        if (hull == null || pose == null || parent.getCachedSurroundingChunks() == null) {
            return;
        }
        // The hull's box in the world, grown by a block: a sunk point lies within it.
        double[] box = ShipPairCollider.worldBox(hull, pose);
        int minX = (int) Math.floor(box[0]) - 1;
        int minY = Math.max(0, (int) Math.floor(box[1]) - 1);
        int minZ = (int) Math.floor(box[2]) - 1;
        int maxX = (int) Math.floor(box[3]) + 1;
        int maxY = Math.min(255, (int) Math.floor(box[4]) + 1);
        int maxZ = (int) Math.floor(box[5]) + 1;
        if (minY > 255 || maxY < 0) {
            return;
        }
        TerrainShape.Solid terrain = this::isBlockInWorldSolidFast;
        Vector3d inShip = new Vector3d();
        Vector3d gradient = new Vector3d();
        // The terrain the hull can meet: its exposed solid blocks in the grown box. None, and nothing touches.
        List<int[]> exposedBlocks = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (terrain.solid(x, y, z) && exposed(terrain, x, y, z)) {
                        exposedBlocks.add(new int[]{x, y, z});
                    }
                }
            }
        }
        if (exposedBlocks.isEmpty()) {
            return;
        }
        // Every hull surface point once: a point standing in an open block cannot be sunk, so only those in a solid
        // one are measured.
        Vector3d inWorld = new Vector3d();
        for (HullDistance.SurfacePoint p : hull.surfacePoints()) {
            pose.transformPosition(inWorld.set(p.x(), p.y(), p.z()), TransformType.SUBSPACE_TO_GLOBAL);
            if (!terrain.solid((int) Math.floor(inWorld.x), (int) Math.floor(inWorld.y), (int) Math.floor(inWorld.z))) {
                continue;
            }
            double d = TerrainShape.distance(terrain, inWorld.x, inWorld.y, inWorld.z, TERRAIN_REACH, gradient);
            if (d < 0.0D && gradient.lengthSquared() > 0.0D) {
                // The terrain pushes the hull out its way out: the axis points into it.
                handleCollision(new Vector3d(inWorld), gradient.negate(new Vector3d()), -d,
                        new ContactSolve.Key(blockKey(p.cellX(), p.cellY(), p.cellZ()), p.index(), HULL_POINT));
            }
        }
        // Every convex edge point of that terrain, judged against the hull.
        for (int[] block : exposedBlocks) {
            long blockKey = blockKey(block[0], block[1], block[2]);
            TerrainShape.forEachConvexEdgePoint(terrain, block[0], block[1], block[2], (ex, ey, ez, index) -> {
                pose.transformPosition(inShip.set(ex, ey, ez), TransformType.GLOBAL_TO_SUBSPACE);
                double d = hull.at(inShip.x, inShip.y, inShip.z, gradient);
                if (d < 0.0D && gradient.lengthSquared() > 0.0D) {
                    // The hull is pushed off the edge along its own way out, turned into the world.
                    Vector3d axis = new Vector3d(gradient);
                    pose.transformDirection(axis, TransformType.SUBSPACE_TO_GLOBAL);
                    axis.normalize();
                    handleCollision(new Vector3d(ex, ey, ez), axis, -d,
                            new ContactSolve.Key(blockKey, index, TERRAIN_EDGE_POINT));
                }
            });
        }
    }

    /** Whether a solid terrain block has an open face — one a hull can meet. */
    private static boolean exposed(TerrainShape.Solid terrain, int x, int y, int z) {
        return !terrain.solid(x + 1, y, z) || !terrain.solid(x - 1, y, z) || !terrain.solid(x, y + 1, z)
                || !terrain.solid(x, y - 1, z) || !terrain.solid(x, y, z + 1) || !terrain.solid(x, y, z - 1);
    }

    /** One long per block, {@code BlockPos#toLong}'s layout, for a contact's identity across steps. */
    static long blockKey(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFF);
    }

    private boolean isBlockInWorldSolidFast(final int posX, final int posY, final int posZ) {
        if (posY < 0 || posY >= 256) {
            return false;
        }
        final ChunkCache surroundingChunks = parent.getCachedSurroundingChunks();
        final int relativeChunkX = (posX >> 4) - surroundingChunks.chunkX;
        final int relativeChunkZ = (posZ >> 4) - surroundingChunks.chunkZ;
        if (relativeChunkX < 0 || relativeChunkX >= surroundingChunks.chunkArray.length || relativeChunkZ < 0 || relativeChunkZ >= surroundingChunks.chunkArray[relativeChunkX].length) {
            return false;
        }
        final Chunk chunk = surroundingChunks.chunkArray[relativeChunkX][relativeChunkZ];
        if (chunk == null) {
            return false;
        }
        final ExtendedBlockStorage blockStorage = chunk.storageArrays[posY >> 4];
        if (blockStorage == null) {
            return false;
        }
        final IBitOctree octree = ITerrainOctreeProvider.class.cast(blockStorage.data).getSolidOctree();
        return octree.get(posX & 15, posY & 15, posZ & 15);
    }

    // Records the contact for this step's solve (its island's) instead of answering it at once: the
    // contact's geometry is fixed for the step, its impulse is not. A point another terrain block already
    // reported this step is one contact, kept at the deeper report (ContactSolve.StepContacts). The arm runs
    // from the centre of mass at THIS step's pose — the one the point was placed by.
    private void handleCollision(final Vector3d collisionPos, final Vector3d axis, final double depth,
                                 final ContactSolve.Key key) {
        Vector3d inBody = new Vector3d(collisionPos.x - stepPose.getPosX(), collisionPos.y - stepPose.getPosY(),
                collisionPos.z - stepPose.getPosZ());
        ContactSolve.Contact contact = new ContactSolve.Contact(key, inBody, axis, depth);
        ContactSolve.Contact previous = previousContacts.get(key);
        if (previous != null) {
            contact.carryOver(previous);
        }
        stepContacts.offer(contact);
    }

    /**
     * This ship as a body of the step's solve: its velocities, which the solve changes in place, its mass and
     * inertia as this step's forces left them, and how far its farthest hull point lies from its centre of mass.
     * Called once per step, after {@link #tickUpdatingTheCollisionCache}.
     */
    public ContactSolve.Body stepBody() {
        double reach = 0.0D;
        HullDistance hull = stepHull;
        ShipTransform pose = stepPose;
        if (hull != null && pose != null) {
            org.joml.Vector3dc com = pose.getCenterCoord();
            for (int c = 0; c < 8; c++) {
                double dx = ((c & 1) == 0 ? hull.minX() : hull.maxX()) - com.x();
                double dy = ((c & 2) == 0 ? hull.minY() : hull.maxY()) - com.y();
                double dz = ((c & 4) == 0 ? hull.minZ() : hull.maxZ()) - com.z();
                reach = Math.max(reach, Math.sqrt(dx * dx + dy * dy + dz * dz));
            }
        }
        return new ContactSolve.Body(calculator.getLinearVelocity(), calculator.getAngularVelocity(),
                calculator.getInvMass(), calculator.getPhysInvMOITensor(), reach);
    }

    /** This step's contacts with the terrain, one per point and face kind, each bound to {@code body}. */
    public List<ContactSolve.Contact> terrainContacts(ContactSolve.Body body) {
        List<ContactSolve.Contact> contacts = stepContacts.contacts();
        for (int i = 0; i < contacts.size(); i++) {
            contacts.get(i).between(body, null);
        }
        return contacts;
    }

    /** The closing speed at or below which this step's contacts take no restitution ({@link ContactSolve#restitutionThreshold}). */
    public double restitutionThreshold() {
        return restitutionThreshold;
    }

    /** This step's hull, as read at its start; null for a hull with no blocks. */
    public HullDistance stepHull() {
        return stepHull;
    }

    /** This step's physics pose, as read at its start. */
    public ShipTransform stepPose() {
        return stepPose;
    }

    /**
     * Once per step, after this ship's island has been solved: keeps the terrain contacts it solved, for the next
     * step to start from, and counts what supported the ship among every contact of its island
     * ({@link Support#of}) for its controller to take ({@link #takeSupportingContacts}). Then forgets the step.
     */
    public void settle(ContactSolve.Body body, List<ContactSolve.Contact> terrain,
                       List<ContactSolve.Contact> island) {
        previousContacts.clear();
        try {
            for (int i = 0; i < terrain.size(); i++) {
                ContactSolve.Contact c = terrain.get(i);
                previousContacts.put(c.key(), c);
            }
            Support step = Support.of(body, island, gravity);
            if (step.count() > 0) {
                supportSinceTaken.accumulateAndGet(step, Support::plus);
            }
        } finally {
            stepContacts.clear();
        }
    }

    /**
     * What carried this ship against gravity since the previous call, and resets it: how many contacts pushed it
     * from below — a floor of terrain, or a deck of another ship — and how fast that support moved where it
     * touched. {@link Support#NONE} where there is no gravity: nothing can rest on anything.
     */
    public Support takeSupportingContacts() {
        return supportSinceTaken.getAndSet(Support.NONE);
    }

    /**
     * What carried a ship against gravity: the contacts that did, and the support's velocity where they touched.
     *
     * <p>A contact SUPPORTS the hull it pushed when what it touches lies the way gravity pulls from it — a floor
     * that carried the hull, never a wall it brushed — whether that is terrain or another ship's deck: the other
     * ship is then the support, and the same contact, seen from the other ship, points against gravity and supports
     * nothing. Terrain moves nowhere; a ship's deck moves at its own velocity plus its turn at the point.</p>
     *
     * <p>Immutable: built once by the physics step that solved it and handed whole to the ship's controller, so a
     * controller reads one count with the velocity that belongs to it.</p>
     */
    public static final class Support {
        /**
         * Nothing carried the ship. Effectively final, process lifetime: built once at class initialisation; an
         * immutable value (every field final, nothing mutable reachable), so no reader can change it.
         */
        public static final Support NONE = new Support(0, 0.0D, 0.0D, 0.0D);

        private final int count;
        /** The sum, over the supporting contacts, of the support's velocity where each touched. */
        private final double vx;
        private final double vy;
        private final double vz;

        private Support(int count, double vx, double vy, double vz) {
            this.count = count;
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
        }

        /**
         * What supported {@code body} among a solved step's {@code contacts} (the contacts of its island, bound to
         * their bodies), under {@code gravity}: every contact that pushed it from something lying the way gravity
         * pulls, with that something's velocity at the point.
         */
        public static Support of(ContactSolve.Body body, List<ContactSolve.Contact> contacts, Vector3dc gravity) {
            int count = 0;
            Vector3d sum = new Vector3d();
            Vector3d at = new Vector3d();
            for (int i = 0; i < contacts.size(); i++) {
                ContactSolve.Contact c = contacts.get(i);
                if (!(c.pushed() > 0.0D)) {
                    continue;
                }
                if (c.self() == body && c.axis.dot(gravity) > 0.0D) {
                    count++;
                    if (c.other() != null) {
                        sum.add(c.other().velocityAt(c.inOther, at));
                    }
                } else if (c.other() == body && -c.axis.dot(gravity) > 0.0D) {
                    count++;
                    sum.add(c.self().velocityAt(c.inBody, at));
                }
            }
            return count == 0 ? NONE : new Support(count, sum.x, sum.y, sum.z);
        }

        /** Both supports together: their contacts, and their velocities averaged over all of them. */
        public Support plus(Support other) {
            return new Support(count + other.count, vx + other.vx, vy + other.vy, vz + other.vz);
        }

        /** How many contacts carried the ship. */
        public int count() {
            return count;
        }

        /** The support's velocity where it carried the ship, averaged over its contacts; zero for none, or terrain. */
        public Vector3d velocity() {
            return count == 0 ? new Vector3d() : new Vector3d(vx / count, vy / count, vz / count);
        }

        /**
         * Whether a craft moving at {@code velocity} RESTS on this support under a gravity of magnitude
         * {@code gravity}, in a step of {@code dt}: it was carried, and it moves relative to the support by no more
         * than two steps of free fall — a body standing on support carries about none into a step, one that has just
         * landed one. Against terrain the support stands still, so this is the craft's own speed.
         */
        public boolean holdsAtRest(Vector3dc velocity, double gravity, double dt) {
            if (count == 0) {
                return false;
            }
            double bound = 2.0D * Math.abs(gravity) * dt;
            double dx = velocity.x() - vx / count;
            double dy = velocity.y() - vy / count;
            double dz = velocity.z() - vz / count;
            return dx * dx + dy * dy + dz * dz <= bound * bound;
        }
    }

    public PhysicsObject getParent() {
        return parent;
    }

}
