package dev.stannismod.stellurgy.test.spike;

import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.collision.ContactSolve;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * SPIKE, not a test: measures whether ship-against-ship collision can be built on the resting-contact
 * solver. It asserts nothing and no test task runs it; it is a {@code main} that writes its numbers to
 * {@code logs/spike-ship-pair-collision.txt}. Run after {@code ./gradlew compileTestJava}:
 * {@code java -cp build/classes/java/test;build/classes/java/main;libs/vs-deps/joml-1.9.25.jar
 * dev.stannismod.stellurgy.test.spike.ShipPairCollisionSpike [section…]}.
 *
 * <p>Two parts. The NARROWPHASE is the terrain collider of the vendored engine
 * ({@code WorldPhysicsCollider} + {@code ShipCollisionTask}) re-done step for step with the terrain
 * replaced by a second hull's grid seen through that hull's own transform: the candidate scan (a solid
 * block of B inside A's box grown by 3, with a solid block of A within 1.8 of it in A's subspace), the
 * 27-cell neighbourhood with the sqrt(3) centre test, the six-neighbour interior skip, the eight sample
 * points at 0.25 and the minimum-overlap axis — the overlaps computed in B's subspace instead of on world
 * axes, and the axis turned into the world by B's rotation. The RESPONSE is the engine's contact solve
 * ({@link ContactSolve}) copied and extended to two finite bodies.</p>
 *
 * <p>Units are the engine's: blocks, kilograms, engine seconds; gravity 32, step 1/60.</p>
 */
public final class ShipPairCollisionSpike {

    /** The engine's physics step, engine seconds. */
    private static final double DT = 1.0D / 60.0D;
    /** Stellurgy's gravity in engine units (blocks per engine second squared). */
    private static final double GRAVITY = 32.0D;
    /** The engine's restitution and kinetic friction (WorldPhysicsCollider). */
    private static final double RESTITUTION = 0.52D;
    private static final double KINETIC_FRICTION = 0.15D;
    private static final double SPHERE_RADIUS = 0.25D;
    private static final double RANGE_CHECK = 1.8D;
    /** The seat craft's mass, kg (TestProbeCommand's measured fixture table). */
    private static final double SEAT_MASS = 176_250D;

    // ------------------------------------------------------------------------------------------------
    // Hulls
    // ------------------------------------------------------------------------------------------------

    /** A block grid in its own subspace: cell (x,y,z) fills [x,x+1) x [y,y+1) x [z,z+1). */
    static final class Hull {
        final String name;
        final int nx;
        final int ny;
        final int nz;
        final boolean[] solid;
        int count;
        double mass;
        final Vector3d com = new Vector3d();
        final Matrix3d inertia = new Matrix3d();

        Hull(String name, int nx, int ny, int nz) {
            this.name = name;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.solid = new boolean[nx * ny * nz];
        }

        void set(int x, int y, int z) {
            int i = (x * ny + y) * nz + z;
            if (!solid[i]) {
                solid[i] = true;
                count++;
            }
        }

        boolean solid(int x, int y, int z) {
            if (x < 0 || y < 0 || z < 0 || x >= nx || y >= ny || z >= nz) {
                return false;
            }
            return solid[(x * ny + y) * nz + z];
        }

        Hull finish(double totalMass) {
            mass = totalMass;
            double mb = totalMass / count;
            com.zero();
            for (int x = 0; x < nx; x++) {
                for (int y = 0; y < ny; y++) {
                    for (int z = 0; z < nz; z++) {
                        if (solid(x, y, z)) {
                            com.add(x + 0.5D, y + 0.5D, z + 0.5D);
                        }
                    }
                }
            }
            com.div(count);
            double ixx = 0, iyy = 0, izz = 0, ixy = 0, ixz = 0, iyz = 0;
            for (int x = 0; x < nx; x++) {
                for (int y = 0; y < ny; y++) {
                    for (int z = 0; z < nz; z++) {
                        if (solid(x, y, z)) {
                            double dx = x + 0.5D - com.x, dy = y + 0.5D - com.y, dz = z + 0.5D - com.z;
                            ixx += mb * (dy * dy + dz * dz + 1.0D / 6.0D);
                            iyy += mb * (dx * dx + dz * dz + 1.0D / 6.0D);
                            izz += mb * (dx * dx + dy * dy + 1.0D / 6.0D);
                            ixy -= mb * dx * dy;
                            ixz -= mb * dx * dz;
                            iyz -= mb * dy * dz;
                        }
                    }
                }
            }
            // symmetric, so JOML's column-major argument order does not matter
            inertia.set(ixx, ixy, ixz, ixy, iyy, iyz, ixz, iyz, izz);
            return this;
        }

        /** Solid blocks with at least one open face: what can touch anything. */
        int surfaceCount() {
            int n = 0;
            for (int x = 0; x < nx; x++) {
                for (int y = 0; y < ny; y++) {
                    for (int z = 0; z < nz; z++) {
                        if (solid(x, y, z) && !(solid(x + 1, y, z) && solid(x - 1, y, z) && solid(x, y + 1, z)
                                && solid(x, y - 1, z) && solid(x, y, z + 1) && solid(x, y, z - 1))) {
                            n++;
                        }
                    }
                }
            }
            return n;
        }
    }

    /**
     * The with-pilot-seat fixture's layout as the probe's rocket column and {@code placeTier2Actuators}
     * (non-deck) build it, approximately: a 4-high centre column, end tanks either side, side tanks, motor
     * columns at x=+-2 and side motors at (+-1, 1..2, +-1). 28 blocks, 176 250 kg.
     */
    static Hull seatCraft() {
        Hull h = new Hull("with-pilot-seat (approx)", 5, 4, 3);
        for (int y = 0; y < 4; y++) {
            h.set(2, y, 1);
        }
        for (int y = 1; y <= 2; y++) {
            h.set(1, y, 1);
            h.set(3, y, 1);
            h.set(2, y, 0);
            h.set(2, y, 2);
            h.set(1, y, 0);
            h.set(1, y, 2);
            h.set(3, y, 0);
            h.set(3, y, 2);
        }
        for (int y = 0; y <= 2; y++) {
            h.set(0, y, 1);
            h.set(4, y, 1);
        }
        h.set(1, 0, 1);
        h.set(3, 0, 1);
        return h.finish(SEAT_MASS);
    }

    /** The with-pilot-deck fixture, approximately: a 5x5 deck, corner motors up to y=2, a centre column.
     * 281 250 kg. */
    static Hull deckCraft() {
        Hull h = new Hull("with-pilot-deck (approx)", 5, 5, 5);
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                h.set(x, 0, z);
            }
        }
        for (int y = 1; y <= 2; y++) {
            h.set(0, y, 0);
            h.set(0, y, 4);
            h.set(4, y, 0);
            h.set(4, y, 4);
        }
        for (int y = 1; y <= 4; y++) {
            h.set(2, y, 2);
        }
        return h.finish(281_250D);
    }

    /** A hollow box hull, shell one block thick, with {@code floors} interior decks evenly spaced. */
    static Hull shell(String name, int nx, int ny, int nz, int floors, double massPerBlock) {
        Hull h = new Hull(name, nx, ny, nz);
        for (int x = 0; x < nx; x++) {
            for (int y = 0; y < ny; y++) {
                for (int z = 0; z < nz; z++) {
                    boolean onShell = x == 0 || y == 0 || z == 0 || x == nx - 1 || y == ny - 1 || z == nz - 1;
                    boolean onFloor = false;
                    for (int f = 1; f <= floors; f++) {
                        if (y == f * (ny - 1) / (floors + 1)) {
                            onFloor = true;
                        }
                    }
                    if (onShell || onFloor) {
                        h.set(x, y, z);
                    }
                }
            }
        }
        return h.finish(h.count * massPerBlock);
    }

    static Hull slab(String name, int nx, int ny, int nz, double mass) {
        Hull h = new Hull(name, nx, ny, nz);
        for (int x = 0; x < nx; x++) {
            for (int y = 0; y < ny; y++) {
                for (int z = 0; z < nz; z++) {
                    h.set(x, y, z);
                }
            }
        }
        return h.finish(mass);
    }

    // ------------------------------------------------------------------------------------------------
    // Bodies
    // ------------------------------------------------------------------------------------------------

    static final class Body {
        final Hull hull;
        final Quaterniond q = new Quaterniond();
        /** World position of the centre of mass. */
        final Vector3d pos = new Vector3d();
        final Vector3d v = new Vector3d();
        final Vector3d w = new Vector3d();
        final double invMass;
        final Matrix3d invInertiaBody = new Matrix3d();
        final Matrix3d invInertiaWorld = new Matrix3d();
        final Matrix3d rot = new Matrix3d();
        final Matrix3d rotT = new Matrix3d();

        Body(Hull hull, boolean infinite) {
            this.hull = hull;
            if (infinite) {
                invMass = 0.0D;
                invInertiaBody.zero();
            } else {
                invMass = 1.0D / hull.mass;
                hull.inertia.invert(invInertiaBody);
            }
            updateFrame();
        }

        void updateFrame() {
            rot.set(q);
            rot.transpose(rotT);
            rot.mul(invInertiaBody, invInertiaWorld).mul(rotT);
        }

        Vector3d toWorld(double sx, double sy, double sz, Vector3d dest) {
            dest.set(sx - hull.com.x, sy - hull.com.y, sz - hull.com.z);
            rot.transform(dest);
            return dest.add(pos);
        }

        Vector3d toSub(Vector3dc world, Vector3d dest) {
            dest.set(world).sub(pos);
            rotT.transform(dest);
            return dest.add(hull.com);
        }

        /** Places the body so its subspace point {@code s} sits at world {@code at}. */
        void placeSubAt(Vector3dc s, Vector3dc at) {
            updateFrame();
            Vector3d d = new Vector3d(s).sub(hull.com);
            rot.transform(d);
            pos.set(at).sub(d);
        }

        /** {min, max} world y over the corners of every solid cell. */
        double[] worldYRange() {
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            Vector3d t = new Vector3d();
            for (int x = 0; x < hull.nx; x++) {
                for (int y = 0; y < hull.ny; y++) {
                    for (int z = 0; z < hull.nz; z++) {
                        if (!hull.solid(x, y, z)) {
                            continue;
                        }
                        for (int c = 0; c < 8; c++) {
                            toWorld(x + (c & 1), y + ((c >> 1) & 1), z + ((c >> 2) & 1), t);
                            lo = Math.min(lo, t.y);
                            hi = Math.max(hi, t.y);
                        }
                    }
                }
            }
            return new double[] {lo, hi};
        }

        private Matrix3d inertiaWorld() {
            return new Matrix3d(rot).mul(hull.inertia).mul(rotT);
        }

        double kineticEnergy() {
            Vector3d iw = inertiaWorld().transform(new Vector3d(w));
            return 0.5D * hull.mass * v.lengthSquared() + 0.5D * w.dot(iw);
        }

        /** Angular momentum about the world origin. */
        Vector3d angularMomentum(Vector3d dest) {
            Vector3d iw = inertiaWorld().transform(new Vector3d(w));
            return pos.cross(new Vector3d(v).mul(hull.mass), dest).add(iw);
        }

        void integrate(double dt) {
            pos.fma(dt, v);
            double speed = w.length();
            if (speed > 0.0D) {
                Quaterniond dq = new Quaterniond().rotationAxis(speed * dt, w.x / speed, w.y / speed, w.z / speed);
                q.premul(dq).normalize();
            }
            updateFrame();
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Two-body contact solve: a COPY of ContactSolve extended to two finite bodies
    // ------------------------------------------------------------------------------------------------

    static final class Key {
        final int pair;
        final long b;
        final long a;
        final int corner;

        Key(int pair, long b, long a, int corner) {
            this.pair = pair;
            this.b = b;
            this.a = a;
            this.corner = corner;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            Key k = (Key) o;
            return pair == k.pair && a == k.a && b == k.b && corner == k.corner;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * (31 * pair + Long.hashCode(b)) + Long.hashCode(a)) + corner;
        }
    }

    /** One point where hull A meets hull B at A's sample point; A is pushed along -axis, B along +axis. */
    static final class Contact {
        final Key key;
        final Body a;
        final Body b;
        final Vector3d rA;
        final Vector3d rB;
        /** Unit vector from A into B's block, world frame. */
        final Vector3d axis;
        final double depth;
        double pushed;
        final Vector3d friction = new Vector3d();
        double target;
        boolean takesPart;
        double normalInvMass;

        Contact(Key key, Body a, Body b, Vector3dc rA, Vector3dc rB, Vector3dc axis, double depth) {
            this.key = key;
            this.a = a;
            this.b = b;
            this.rA = new Vector3d(rA);
            this.rB = new Vector3d(rB);
            this.axis = new Vector3d(axis);
            this.depth = depth;
        }

        void carryOver(Contact previous) {
            pushed = previous.pushed;
            friction.set(previous.friction);
        }
    }

    static double restitutionThreshold(double gravity, double dt) {
        return ContactSolve.restitutionThreshold(gravity, dt);
    }

    /**
     * {@link ContactSolve#solve} with B finite: the effective mass sums both bodies' terms, the relative
     * velocity replaces the hull's, and every impulse on A is applied opposite on B at the same world
     * point. With B infinite every B term vanishes and this is ContactSolve.solve (checked in section 0).
     *
     * <p>"Takes part" is the engine's rule for A (the point lies on A's side toward B's block) and, where
     * B is finite, the mirror rule for B.</p>
     */
    static void solve(List<Contact> contacts, double restitutionThreshold, double restitution,
                      double kineticFriction, int passes) {
        Vector3d tmp = new Vector3d();
        Vector3d rel = new Vector3d();
        Vector3d impulse = new Vector3d();
        for (Contact c : contacts) {
            c.takesPart = c.axis.dot(c.rA) > 0.0D && (c.b.invMass == 0.0D || -c.axis.dot(c.rB) > 0.0D);
            if (!c.takesPart) {
                c.pushed = 0.0D;
                c.friction.zero();
                continue;
            }
            c.normalInvMass = pairInvMass(c, c.axis, tmp);
            double closing = relativeVelocity(c, rel).dot(c.axis) + ContactSolve.POSITION_CORRECTION * c.depth;
            double bounce = closing > restitutionThreshold ? restitution : 0.0D;
            c.target = -ContactSolve.POSITION_CORRECTION * c.depth - bounce * closing;
        }
        for (Contact c : contacts) {
            if (c.takesPart) {
                c.axis.mul(-c.pushed, impulse).add(c.friction);
                applyPair(c, impulse, tmp);
            }
        }
        Vector3d slip = new Vector3d();
        Vector3d friction = new Vector3d();
        for (int pass = 0; pass < passes; pass++) {
            for (Contact c : contacts) {
                if (!c.takesPart) {
                    continue;
                }
                double normal = relativeVelocity(c, rel).dot(c.axis);
                double pushed = Math.max(0.0D, c.pushed + (normal - c.target) / c.normalInvMass);
                c.axis.mul(-(pushed - c.pushed), impulse);
                c.pushed = pushed;
                applyPair(c, impulse, tmp);

                relativeVelocity(c, rel);
                c.axis.mul(-rel.dot(c.axis), slip).add(rel);
                double speed = slip.length();
                friction.set(c.friction);
                if (speed > 0.0D) {
                    slip.div(speed);
                    friction.fma(-speed / pairInvMass(c, slip, tmp), slip);
                }
                double magnitude = friction.length();
                if (magnitude > ContactSolve.STATIC_FRICTION_COEFFICIENT * c.pushed) {
                    friction.mul(kineticFriction * c.pushed / magnitude);
                }
                friction.sub(c.friction, impulse);
                c.friction.set(friction);
                applyPair(c, impulse, tmp);
            }
        }
    }

    private static double bodyInvMass(Vector3dc r, Vector3dc d, double invMass, Matrix3d invInertia, Vector3d tmp) {
        r.cross(d, tmp);
        invInertia.transform(tmp);
        return invMass + tmp.cross(r).dot(d);
    }

    private static double pairInvMass(Contact c, Vector3dc d, Vector3d tmp) {
        return bodyInvMass(c.rA, d, c.a.invMass, c.a.invInertiaWorld, tmp)
                + bodyInvMass(c.rB, d, c.b.invMass, c.b.invInertiaWorld, tmp);
    }

    /** Velocity of A's material point at the contact minus B's. */
    private static Vector3d relativeVelocity(Contact c, Vector3d dest) {
        double bx = c.b.w.y * c.rB.z - c.b.w.z * c.rB.y + c.b.v.x;
        double by = c.b.w.z * c.rB.x - c.b.w.x * c.rB.z + c.b.v.y;
        double bz = c.b.w.x * c.rB.y - c.b.w.y * c.rB.x + c.b.v.z;
        return c.a.w.cross(c.rA, dest).add(c.a.v).sub(bx, by, bz);
    }

    private static void applyPair(Contact c, Vector3dc impulseOnA, Vector3d tmp) {
        c.a.v.fma(c.a.invMass, impulseOnA);
        c.rA.cross(impulseOnA, tmp);
        c.a.invInertiaWorld.transform(tmp);
        c.a.w.add(tmp);
        if (c.b.invMass != 0.0D) {
            c.b.v.fma(-c.b.invMass, impulseOnA);
            c.rB.cross(impulseOnA, tmp);
            c.b.invInertiaWorld.transform(tmp);
            c.b.w.sub(tmp);
        }
    }

    // ------------------------------------------------------------------------------------------------
    // Narrowphase: WorldPhysicsCollider against another hull's grid
    // ------------------------------------------------------------------------------------------------

    static final class Narrowphase {
        int scanned;
        int candidates;
        int pairs;
        int contacts;
        private int[] candidateCells = new int[3 * 4096];
        private final Vector3d t0 = new Vector3d();
        private final Vector3d t1 = new Vector3d();
        private final Vector3d t2 = new Vector3d();
        private final Vector3d t3 = new Vector3d();
        private final Vector3d bWorld = new Vector3d();

        static long cellKey(int x, int y, int z) {
            return ((long) x << 40) | ((long) y << 20) | (long) z;
        }

        /** Finds every contact of A's blocks against B's grid this step and appends it to {@code out}. */
        void collide(int pairId, Body a, Body b, List<Contact> out, Map<Key, Contact> previous) {
            scanned = 0;
            candidates = 0;
            pairs = 0;
            contacts = 0;
            // --- updatePotentialCollisionCache: A's box in the world, grown 3 (+2, + velocity * 0.2) ----
            double[] ab = worldBox(a);
            double[] shipBB = {ab[0] - 3, ab[1] - 3, ab[2] - 3, ab[3] + 3, ab[4] + 3, ab[5] + 3};
            double[] coll = {shipBB[0] - 2, shipBB[1] - 2, shipBB[2] - 2, shipBB[3] + 2, shipBB[4] + 2, shipBB[5] + 2};
            expand(coll, a.v.x * 0.2, 0);
            expand(coll, a.v.y * 0.2, 1);
            expand(coll, a.v.z * 0.2, 2);
            // that box seen from B's subspace: the B cells it can hold
            double lx = Double.MAX_VALUE, ly = Double.MAX_VALUE, lz = Double.MAX_VALUE;
            double hx = -Double.MAX_VALUE, hy = -Double.MAX_VALUE, hz = -Double.MAX_VALUE;
            for (int c = 0; c < 8; c++) {
                t0.set((c & 1) == 0 ? coll[0] : coll[3], (c & 2) == 0 ? coll[1] : coll[4], (c & 4) == 0 ? coll[2] : coll[5]);
                b.toSub(t0, t1);
                lx = Math.min(lx, t1.x);
                ly = Math.min(ly, t1.y);
                lz = Math.min(lz, t1.z);
                hx = Math.max(hx, t1.x);
                hy = Math.max(hy, t1.y);
                hz = Math.max(hz, t1.z);
            }
            int x0 = Math.max(0, (int) Math.floor(lx)), x1 = Math.min(b.hull.nx - 1, (int) Math.floor(hx));
            int y0 = Math.max(0, (int) Math.floor(ly)), y1 = Math.min(b.hull.ny - 1, (int) Math.floor(hy));
            int z0 = Math.max(0, (int) Math.floor(lz)), z1 = Math.min(b.hull.nz - 1, (int) Math.floor(hz));
            for (int bx = x0; bx <= x1; bx++) {
                for (int by = y0; by <= y1; by++) {
                    for (int bz = z0; bz <= z1; bz++) {
                        if (!b.hull.solid(bx, by, bz)) {
                            continue;
                        }
                        scanned++;
                        b.toWorld(bx + 0.5D, by + 0.5D, bz + 0.5D, t0);
                        if (!(t0.x > shipBB[0] && t0.x < shipBB[3] && t0.y > shipBB[1] && t0.y < shipBB[4]
                                && t0.z > shipBB[2] && t0.z < shipBB[5])) {
                            continue;
                        }
                        a.toSub(t0, t1);
                        int mnx = (int) Math.floor(t1.x - RANGE_CHECK), mxx = (int) Math.floor(t1.x + RANGE_CHECK);
                        int mny = (int) Math.floor(t1.y - RANGE_CHECK), mxy = (int) Math.floor(t1.y + RANGE_CHECK);
                        int mnz = (int) Math.floor(t1.z - RANGE_CHECK), mxz = (int) Math.floor(t1.z + RANGE_CHECK);
                        found:
                        for (int ax = mnx; ax < mxx; ax++) {
                            for (int az = mnz; az < mxz; az++) {
                                for (int ay = mny; ay < mxy; ay++) {
                                    if (a.hull.solid(ax, ay, az)) {
                                        if (candidates * 3 + 3 > candidateCells.length) {
                                            candidateCells = Arrays.copyOf(candidateCells, candidateCells.length * 2);
                                        }
                                        candidateCells[candidates * 3] = bx;
                                        candidateCells[candidates * 3 + 1] = by;
                                        candidateCells[candidates * 3 + 2] = bz;
                                        candidates++;
                                        break found;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // --- ShipCollisionTask.processNumber / checkPosition --------------------------------------------
            for (int i = 0; i < candidates; i++) {
                int bx = candidateCells[i * 3], by = candidateCells[i * 3 + 1], bz = candidateCells[i * 3 + 2];
                b.toWorld(bx + 0.5D, by + 0.5D, bz + 0.5D, bWorld);
                a.toSub(bWorld, t1);
                int mx = (int) Math.floor(t1.x + 0.5D), my = (int) Math.floor(t1.y + 0.5D), mz = (int) Math.floor(t1.z + 0.5D);
                for (int ax = mx - 1; ax <= mx + 1; ax++) {
                    for (int ay = my - 1; ay <= my + 1; ay++) {
                        for (int az = mz - 1; az <= mz + 1; az++) {
                            if (!a.hull.solid(ax, ay, az)) {
                                continue;
                            }
                            a.toWorld(ax + 0.5D, ay + 0.5D, az + 0.5D, t2);
                            if (t2.distanceSquared(bWorld) < 3.0D) {
                                pairs++;
                                handle(pairId, a, b, ax, ay, az, bx, by, bz, out, previous);
                            }
                        }
                    }
                }
            }
        }

        private static void expand(double[] box, double d, int axis) {
            if (d > 0) {
                box[axis + 3] += d;
            } else {
                box[axis] += d;
            }
        }

        private double[] worldBox(Body a) {
            double[] r = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            for (int c = 0; c < 8; c++) {
                a.toWorld((c & 1) == 0 ? 0 : a.hull.nx, (c & 2) == 0 ? 0 : a.hull.ny, (c & 4) == 0 ? 0 : a.hull.nz, t3);
                r[0] = Math.min(r[0], t3.x);
                r[1] = Math.min(r[1], t3.y);
                r[2] = Math.min(r[2], t3.z);
                r[3] = Math.max(r[3], t3.x);
                r[4] = Math.max(r[4], t3.y);
                r[5] = Math.max(r[5], t3.z);
            }
            return r;
        }

        /** handleActualCollision, with the world block replaced by B's block (bx,by,bz) in B's frame. */
        private void handle(int pairId, Body a, Body b, int ax, int ay, int az, int bx, int by, int bz,
                            List<Contact> out, Map<Key, Contact> previous) {
            final boolean isXUpSolid = b.hull.solid(bx + 1, by, bz);
            final boolean isXDownSolid = b.hull.solid(bx - 1, by, bz);
            final boolean isYUpSolid = b.hull.solid(bx, by + 1, bz);
            final boolean isYDownSolid = b.hull.solid(bx, by - 1, bz);
            final boolean isZUpSolid = b.hull.solid(bx, by, bz + 1);
            final boolean isZDownSolid = b.hull.solid(bx, by, bz - 1);
            if (isXUpSolid && isXDownSolid && isYUpSolid && isYDownSolid && isZUpSolid && isZDownSolid) {
                return;
            }
            Vector3d world = new Vector3d();
            Vector3d inB = new Vector3d();
            Vector3d axis = new Vector3d();
            for (int i = 0; i < 8; i++) {
                int xs = (i & 4) == 0 ? 1 : -1;
                int ys = (i & 2) == 0 ? 1 : -1;
                int zs = (i & 1) == 0 ? 1 : -1;
                a.toWorld(ax + 0.5D + xs * SPHERE_RADIUS, ay + 0.5D + ys * SPHERE_RADIUS, az + 0.5D + zs * SPHERE_RADIUS, world);
                b.toSub(world, inB);
                double xUpOffset = .5 - (inB.x - (bx + .5)) + SPHERE_RADIUS;
                double xDownOffset = .5 - ((bx + .5) - inB.x) + SPHERE_RADIUS;
                double yUpOffset = .5 - (inB.y - (by + .5)) + SPHERE_RADIUS;
                double yDownOffset = .5 - ((by + .5) - inB.y) + SPHERE_RADIUS;
                double zUpOffset = .5 - (inB.z - (bz + .5)) + SPHERE_RADIUS;
                double zDownOffset = .5 - ((bz + .5) - inB.z) + SPHERE_RADIUS;
                if (isXUpSolid) {
                    xUpOffset = 1;
                }
                if (isXDownSolid) {
                    xDownOffset = 1;
                }
                if (isYUpSolid) {
                    yUpOffset = 1;
                }
                if (isYDownSolid) {
                    yDownOffset = 1;
                }
                if (isZUpSolid) {
                    zUpOffset = 1;
                }
                if (isZDownSolid) {
                    zDownOffset = 1;
                }
                if (!(xUpOffset > 0 && xDownOffset > 0 && yUpOffset > 0 && yDownOffset > 0 && zUpOffset > 0 && zDownOffset > 0)) {
                    continue;
                }
                double depth;
                final double threshold = .1;
                if (Math.abs(xUpOffset) < threshold && Math.abs(xDownOffset) < threshold && Math.abs(zUpOffset) < threshold
                        && Math.abs(zDownOffset) < threshold && (!isYUpSolid || !isYDownSolid)) {
                    if (yUpOffset < yDownOffset) {
                        axis.set(0, -1, 0);
                        depth = yUpOffset;
                    } else {
                        axis.set(0, 1, 0);
                        depth = yDownOffset;
                    }
                } else if (xUpOffset < xDownOffset && xUpOffset < yUpOffset && xUpOffset < yDownOffset && xUpOffset < zUpOffset && xUpOffset < zDownOffset) {
                    axis.set(-1, 0, 0);
                    depth = xUpOffset;
                } else if (xDownOffset < yUpOffset && xDownOffset < yDownOffset && xDownOffset < zUpOffset && xDownOffset < zDownOffset) {
                    axis.set(1, 0, 0);
                    depth = xDownOffset;
                } else if (yUpOffset < yDownOffset && yUpOffset < zUpOffset && yUpOffset < zDownOffset) {
                    axis.set(0, -1, 0);
                    depth = yUpOffset;
                } else if (yDownOffset < zUpOffset && yDownOffset < zDownOffset) {
                    axis.set(0, 1, 0);
                    depth = yDownOffset;
                } else if (zUpOffset < zDownOffset) {
                    axis.set(0, 0, -1);
                    depth = zUpOffset;
                } else {
                    axis.set(0, 0, 1);
                    depth = zDownOffset;
                }
                // B's block faces are B's axes: the normal turns with B.
                b.rot.transform(axis);
                Vector3d rA = new Vector3d(world).sub(a.pos);
                Vector3d rB = new Vector3d(world).sub(b.pos);
                Contact c = new Contact(new Key(pairId, cellKey(bx, by, bz), cellKey(ax, ay, az), i), a, b, rA, rB, axis, depth);
                Contact prev = previous.get(c.key);
                if (prev != null) {
                    c.carryOver(prev);
                }
                out.add(c);
                contacts++;
            }
        }
    }

    /** All bodies stepped together: gravity, every pair's contacts in one shuffled list, one solve. */
    static final class World {
        final List<Body> bodies = new ArrayList<>();
        final int passes;
        final Vector3d gravity;
        final Narrowphase np = new Narrowphase();
        final Random random = new Random(600L);
        Map<Key, Contact> previous = new HashMap<>();
        List<Contact> lastContacts = new ArrayList<>();
        final double threshold;
        /** Solve each ship's contacts on its own (true) instead of all contacts in one list. */
        boolean split;

        World(int passes, Vector3d gravity) {
            this.passes = passes;
            this.gravity = gravity;
            this.threshold = restitutionThreshold(gravity.length(), DT);
        }

        void add(Body b) {
            bodies.add(b);
        }

        void step() {
            for (Body b : bodies) {
                if (b.invMass != 0.0D) {
                    b.v.fma(DT, gravity);
                }
            }
            List<Contact> contacts = new ArrayList<>();
            for (int i = 0; i < bodies.size(); i++) {
                for (int j = 0; j < bodies.size(); j++) {
                    Body a = bodies.get(i), b = bodies.get(j);
                    // every finite pair once (A = the later body), every finite body against an infinite one
                    if (i == j || a.invMass == 0.0D || (b.invMass != 0.0D && j >= i)) {
                        continue;
                    }
                    np.collide(i * 16 + j, a, b, contacts, previous);
                }
            }
            Collections.shuffle(contacts, random);
            if (split) {
                // the engine's shape today: each ship solves its own list, one after another; the pair's
                // contacts ride in the list of the ship that sampled them (A)
                for (Body owner : bodies) {
                    List<Contact> own = new ArrayList<>();
                    for (Contact c : contacts) {
                        if (c.a == owner) {
                            own.add(c);
                        }
                    }
                    if (!own.isEmpty()) {
                        solve(own, threshold, RESTITUTION, KINETIC_FRICTION, passes);
                    }
                }
            } else {
                solve(contacts, threshold, RESTITUTION, KINETIC_FRICTION, passes);
            }
            previous = new HashMap<>();
            for (Contact c : contacts) {
                previous.put(c.key, c);
            }
            lastContacts = contacts;
            for (Body b : bodies) {
                if (b.invMass != 0.0D) {
                    b.integrate(DT);
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------
    // The spike
    // ------------------------------------------------------------------------------------------------

    private final StringBuilder report = new StringBuilder();

    private void line(String format, Object... args) {
        String s = String.format(Locale.ROOT, format, args);
        report.append(s).append('\n');
        System.out.println(s);
    }

    public static void main(String[] args) throws IOException {
        ShipPairCollisionSpike spike = new ShipPairCollisionSpike();
        List<String> sections = Arrays.asList(args.length == 0 ? new String[] {"0", "1", "2a", "2b", "2c"} : args);
        spike.line("# Ship-pair collision spike, %s", new java.util.Date());
        spike.line("JVM %s %s, %d processors, os %s", System.getProperty("java.vendor"), System.getProperty("java.version"),
                Runtime.getRuntime().availableProcessors(), System.getProperty("os.name"));
        if (sections.contains("0")) {
            spike.equivalenceCheck();
        }
        if (sections.contains("1")) {
            spike.narrowphaseCost();
        }
        if (sections.contains("2a")) {
            spike.restStability();
        }
        if (sections.contains("2b")) {
            spike.impacts();
        }
        if (sections.contains("2c")) {
            spike.tunnelling();
        }
        Path out = Paths.get(System.getProperty("user.dir"), "logs", "spike-ship-pair-collision-" + String.join("_", sections) + ".txt");
        Files.createDirectories(out.getParent());
        Files.write(out, spike.report.toString().getBytes(StandardCharsets.UTF_8));
    }

    // --- 0. the copy reduces to the production solve when B is infinite ------------------------------

    private void equivalenceCheck() {
        line("\n## 0. Two-body copy vs production ContactSolve, B infinite (terrain)");
        Body g = new Body(slab("terrain slab", 32, 2, 32, 1.0D), true);
        g.placeSubAt(new Vector3d(16, 2, 16), new Vector3d(0, 0, 0));
        Body a = new Body(seatCraft(), false);
        a.q.rotationXYZ(Math.toRadians(4), Math.toRadians(20), Math.toRadians(-3));
        a.placeSubAt(new Vector3d(2.5, 0, 1.5), new Vector3d(0.3, -0.15, -0.2));
        a.v.set(0.4, -3.0, 0.1);
        a.w.set(0.2, -0.1, 0.3);
        List<Contact> cs = new ArrayList<>();
        new Narrowphase().collide(0, a, g, cs, new HashMap<>());
        List<ContactSolve.Contact> prod = new ArrayList<>();
        for (Contact c : cs) {
            prod.add(new ContactSolve.Contact(new ContactSolve.Key(c.key.a, c.key.corner, ContactSolve.face(c.axis)), c.rA, c.axis, c.depth));
        }
        Vector3d pv = new Vector3d(a.v), pw = new Vector3d(a.w);
        double thr = restitutionThreshold(GRAVITY, DT);
        ContactSolve.solve(prod, pv, pw, a.invMass, a.invInertiaWorld, DT, thr, RESTITUTION, KINETIC_FRICTION, 8);
        solve(cs, thr, RESTITUTION, KINETIC_FRICTION, 8);
        line("contacts %d; v after %s; |dv| = %.3e, |dw| = %.3e (copy minus production)", cs.size(), a.v,
                new Vector3d(a.v).sub(pv).length(), new Vector3d(a.w).sub(pw).length());
    }

    // --- 1. narrowphase cost ---------------------------------------------------------------------------

    private void narrowphaseCost() {
        line("\n## 1. Narrowphase cost per step per pair (A's blocks against B's grid; warm JIT; single thread)");
        Hull seat = seatCraft();
        Hull deck = deckCraft();
        // No fixture is larger than ~40 blocks; these two are synthetic, at 5 t a block (the fixtures run
        // 6-10 t a block, motors being heavy; a hull of plating is lighter). Mass does not enter the cost.
        Hull frigate = shell("frigate 9x7x25 shell+1 deck", 9, 7, 25, 1, 5000D);
        Hull station = shell("station 41x15x41 shell+2 decks", 41, 15, 41, 2, 5000D);
        Hull terrain = slab("terrain slab 96x3x96", 96, 3, 96, 1.0D);
        for (Hull h : new Hull[] {seat, deck, frigate, station}) {
            line("hull %-34s blocks %5d, surface blocks %5d, mass %.0f kg, box %dx%dx%d", h.name, h.count, h.surfaceCount(),
                    h.mass, h.nx, h.ny, h.nz);
        }
        line("%-70s %7s %7s %7s %8s %9s %9s %9s %9s %9s", "case (A on B) [placement]", "scanned", "candid", "pairs",
                "contacts", "median us", "p99 us", "us/cont", "solve8 us", "solve32us");
        Hull[][] pairsOf = {{seat, terrain}, {deck, terrain}, {frigate, terrain}, {station, terrain},
                {seat, seat}, {deck, deck}, {seat, frigate}, {deck, station}, {frigate, frigate}, {frigate, station},
                {station, station}};
        for (Hull[] p : pairsOf) {
            boolean onTerrain = p[1] == terrain;
            String[] placements = onTerrain ? new String[] {"face"}
                    : new String[] {"face", "face-yaw15", "face-yaw45", "face-bothRotated", "corner", "deep"};
            for (String placement : placements) {
                Body a = new Body(p[0], false);
                Body b = new Body(p[1], onTerrain);
                place(a, b, placement);
                timeNarrowphase(p[0].name + " / " + p[1].name + " [" + placement + "]", a, b);
            }
        }
    }

    /** Puts A on top of B, A's centre of mass over B's, sunk into B's top by the placement's depth. */
    private static void place(Body a, Body b, String placement) {
        double sink = 0.1D;
        switch (placement) {
            case "face-yaw15":
                a.q.rotationY(Math.toRadians(15));
                break;
            case "face-yaw45":
                a.q.rotationY(Math.toRadians(45));
                break;
            case "face-bothRotated":
                b.q.rotationXYZ(Math.toRadians(3), Math.toRadians(30), Math.toRadians(-2));
                a.q.rotationXYZ(Math.toRadians(5), Math.toRadians(40), Math.toRadians(1));
                break;
            case "corner":
                // a box's vertex pointing down: 45 about z, then 35.26 about x
                a.q.rotationX(Math.toRadians(35.264)).rotateZ(Math.toRadians(45));
                sink = 0.3D;
                break;
            case "deep":
                sink = -1;
                break;
            default:
                break;
        }
        b.pos.set(0, 0, 0);
        b.updateFrame();
        a.pos.set(0, 0, 0);
        a.updateFrame();
        // Start A clear above B's highest point, lower it 0.01 at a time until the narrowphase first
        // reports a contact (B's top under A's footprint, whatever the two rotations), then sink further.
        double bTop = b.worldYRange()[1];
        double[] ay = a.worldYRange();
        if (sink < 0) {
            sink = (ay[1] - ay[0]) / 2.0D;
        }
        double y = bTop - ay[0] + 0.5D;
        Narrowphase np = new Narrowphase();
        List<Contact> probe = new ArrayList<>();
        for (int i = 0; i < 100_000; i++) {
            a.pos.set(0, y, 0);
            probe.clear();
            np.collide(0, a, b, probe, new HashMap<>());
            if (!probe.isEmpty()) {
                break;
            }
            y -= 0.01D;
        }
        a.pos.set(0, y - sink, 0);
        a.updateFrame();
    }

    private void timeNarrowphase(String name, Body a, Body b) {
        Narrowphase np = new Narrowphase();
        List<Contact> out = new ArrayList<>();
        Map<Key, Contact> previous = new HashMap<>();
        long checksum = 0;
        long warmStart = System.nanoTime();
        int warm = 0;
        while (System.nanoTime() - warmStart < 500_000_000L || warm < 50) {
            checksum += oneStep(np, a, b, out, previous);
            warm++;
        }
        double perStepNs = (System.nanoTime() - warmStart) / (double) warm;
        int n = (int) Math.max(30, Math.min(5000, 2e9 / perStepNs));
        long[] t = new long[n];
        for (int i = 0; i < n; i++) {
            long s = System.nanoTime();
            checksum += oneStep(np, a, b, out, previous);
            t[i] = System.nanoTime() - s;
        }
        Arrays.sort(t);
        double med = t[n / 2] / 1000.0D, p99 = t[Math.min(n - 1, (int) (n * 0.99))] / 1000.0D;
        double solve8 = timeSolve(a, b, out, 8, n), solve32 = timeSolve(a, b, out, 32, n);
        line("%-70s %7d %7d %7d %8d %9.1f %9.1f %9.3f %9.1f %9.1f  n=%d%s", name, np.scanned, np.candidates, np.pairs,
                np.contacts, med, p99, np.contacts == 0 ? 0 : med / np.contacts, solve8, solve32, n,
                checksum == 42 ? "." : "");
    }

    /** Median time of one two-body solve of this step's contacts, velocities reset each time, microseconds. */
    private static double timeSolve(Body a, Body b, List<Contact> contacts, int passes, int n) {
        if (contacts.isEmpty()) {
            return 0;
        }
        n = Math.max(20, n / 4);
        long[] t = new long[n];
        double thr = restitutionThreshold(GRAVITY, DT);
        for (int i = -n; i < n; i++) {
            a.v.set(0, -1, 0);
            a.w.zero();
            b.v.zero();
            b.w.zero();
            for (Contact c : contacts) {
                c.pushed = 0;
                c.friction.zero();
            }
            long s = System.nanoTime();
            solve(contacts, thr, RESTITUTION, KINETIC_FRICTION, passes);
            if (i >= 0) {
                t[i] = System.nanoTime() - s;
            }
        }
        Arrays.sort(t);
        return t[n / 2] / 1000.0D;
    }

    /** One step of the narrowphase as the engine runs it, the previous step's contacts kept for warm start. */
    private static int oneStep(Narrowphase np, Body a, Body b, List<Contact> out, Map<Key, Contact> previous) {
        out.clear();
        np.collide(0, a, b, out, previous);
        previous.clear();
        for (Contact c : out) {
            previous.put(c.key, c);
        }
        return out.size();
    }

    // --- 2a. rest stability -------------------------------------------------------------------------------

    private void restStability() {
        line("\n## 2a. Rest under gravity 32, step 1/60, 10 s: TOP 5x2x5 slab on BOTTOM 5x2x5 slab on terrain");
        line("light = 176 250 kg; ratio = heavy/light. Measured over t=1..10 s, TOP in BOTTOM's frame: drift");
        line("(horizontal), jitterY (std of height), pen (deepest top-bottom contact; a sample sphere touching");
        line("reads 0.0+, the sphere is 0.25), |w| max (top), relV max (top minus bottom), botDrift (bottom on");
        line("terrain), sep (steps with no top-bottom contact), relY (top height in bottom's frame at 10 s, nominal 2.0+com).");
        line("%-22s %6s %6s %8s %10s %10s %8s %10s %10s %10s %5s %8s", "case", "ratio", "passes", "contacts", "drift",
                "jitterY", "pen max", "|w| max", "relV max", "botDrift", "sep", "relY");
        for (String which : new String[] {"light-on-heavy", "heavy-on-light"}) {
            for (double offset : new double[] {0.0D, 2.0D}) {
                for (double ratio : new double[] {1, 10, 100, 1000}) {
                    for (int passes : new int[] {8, 32, 128}) {
                        double top = which.equals("light-on-heavy") ? SEAT_MASS : SEAT_MASS * ratio;
                        double bottom = which.equals("light-on-heavy") ? SEAT_MASS * ratio : SEAT_MASS;
                        restRun(which + (offset > 0 ? " off2" : " ctr"), ratio, passes, top, bottom, offset, false);
                    }
                }
            }
        }
        line("-- the same, each ship solving its own contacts in turn (the engine's per-ship shape), 8 and 32 passes:");
        for (String which : new String[] {"light-on-heavy", "heavy-on-light"}) {
            for (double ratio : new double[] {1, 10, 100, 1000}) {
                for (int passes : new int[] {8, 32}) {
                    double top = which.equals("light-on-heavy") ? SEAT_MASS : SEAT_MASS * ratio;
                    double bottom = which.equals("light-on-heavy") ? SEAT_MASS * ratio : SEAT_MASS;
                    restRun(which + " ctr SPLIT", ratio, passes, top, bottom, 0.0D, true);
                }
            }
        }
    }

    private void restRun(String name, double ratio, int passes, double topMass, double bottomMass, double offset,
                         boolean split) {
        Body ground = new Body(slab("terrain slab", 64, 2, 64, 1.0D), true);
        ground.placeSubAt(new Vector3d(32, 2, 32), new Vector3d(0, 0, 0));
        Body bottom = new Body(slab("bottom", 5, 2, 5, bottomMass), false);
        bottom.placeSubAt(new Vector3d(2.5, 0, 2.5), new Vector3d(0, 0, 0));
        Body top = new Body(slab("top", 5, 2, 5, topMass), false);
        top.placeSubAt(new Vector3d(2.5, 0, 2.5), new Vector3d(offset, 2, 0));
        World world = new World(passes, new Vector3d(0, -GRAVITY, 0));
        world.split = split;
        world.add(ground);
        world.add(bottom);
        world.add(top);
        Vector3d relStart = new Vector3d();
        Vector3d botStart = new Vector3d();
        double sumY = 0, sumY2 = 0, penMax = 0, wMax = 0, relVMax = 0;
        int samples = 0, separated = 0, contactsNow = 0;
        for (int step = 0; step < 600; step++) {
            world.step();
            Vector3d rel = bottom.toSub(top.pos, new Vector3d());
            if (step == 60) {
                relStart.set(rel);
                botStart.set(bottom.pos);
            }
            if (step >= 60) {
                sumY += rel.y;
                sumY2 += rel.y * rel.y;
                samples++;
                double pen = 0;
                int pairContacts = 0;
                for (Contact c : world.lastContacts) {
                    if (c.a == top && c.b == bottom) {
                        pen = Math.max(pen, c.depth);
                        pairContacts++;
                    }
                }
                if (pairContacts == 0) {
                    separated++;
                }
                penMax = Math.max(penMax, pen);
                wMax = Math.max(wMax, top.w.length());
                relVMax = Math.max(relVMax, new Vector3d(top.v).sub(bottom.v).length());
                contactsNow = pairContacts;
            }
        }
        Vector3d relEnd = bottom.toSub(top.pos, new Vector3d());
        double drift = Math.hypot(relEnd.x - relStart.x, relEnd.z - relStart.z);
        double mean = sumY / samples;
        double jitter = Math.sqrt(Math.max(0, sumY2 / samples - mean * mean));
        double botDrift = Math.hypot(bottom.pos.x - botStart.x, bottom.pos.z - botStart.z);
        line("%-22s %6.0f %6d %8d %10.2e %10.2e %8.3f %10.2e %10.2e %10.2e %5d %8.3f", name, ratio, passes, contactsNow,
                drift, jitter, penMax, wMax, relVMax, botDrift, separated, relEnd.y);
    }

    // --- 2b. impacts ------------------------------------------------------------------------------------

    private void impacts() {
        line("\n## 2b. Impacts in zero gravity: A (5x2x5 slab) flies +x into B (5x2x5 slab) at rest");
        line("dP = |P after - P before| / |P before|; dL = same for angular momentum about the world origin");
        line("(absolute where L before is 0); KE = after/before (1:1 head-on, e=0.52: ideal (1+e^2)/2 = 0.635);");
        line("pen = deepest contact; vA, vB = x velocities after; outcome: bounced / passed (through, with contacts) /");
        line("TUNNEL (through, never a contact) / stuck (still in contact at the end) / slid by");
        line("%-9s %-9s %7s %6s %10s %10s %8s %7s %9s %9s %8s", "kind", "mA:mB", "speed", "passes", "dP", "dL", "KE",
                "pen", "vA", "vB", "outcome");
        for (String kind : new String[] {"head-on", "glancing"}) {
            for (double[] masses : new double[][] {{1, 1}, {10, 1}, {1, 10}, {1000, 1}}) {
                for (double speed : new double[] {0.3, 2, 10, 40, 100, 200}) {
                    impactRun(kind, masses, speed, 8);
                }
            }
        }
        for (double speed : new double[] {2, 10, 40}) {
            impactRun("head-on", new double[] {1000, 1}, speed, 64);
            impactRun("head-on", new double[] {1, 1000}, speed, 64);
        }
    }

    private void impactRun(String kind, double[] masses, double speed, int passes) {
        Hull ha = slab("A", 5, 2, 5, SEAT_MASS * masses[0]);
        Hull hb = slab("B", 5, 2, 5, SEAT_MASS * masses[1]);
        Body a = new Body(ha, false);
        Body b = new Body(hb, false);
        b.placeSubAt(hb.com, new Vector3d(0, 0, 0));
        // glancing: offset sideways so one block-width of A's face meets B's
        double z = kind.equals("glancing") ? (ha.nz + hb.nz) / 2.0D - 1.0D : 0.0D;
        // start one step's travel plus a small gap away, so the first contact comes from motion
        a.placeSubAt(ha.com, new Vector3d(-(ha.nx + hb.nx) / 2.0D - 0.05D - speed * DT, 0, z));
        a.v.set(speed, 0, 0);
        World world = new World(passes, new Vector3d());
        world.add(a);
        world.add(b);
        Vector3d p0 = new Vector3d(a.v).mul(ha.mass).add(new Vector3d(b.v).mul(hb.mass));
        Vector3d l0 = a.angularMomentum(new Vector3d()).add(b.angularMomentum(new Vector3d()));
        double ke0 = a.kineticEnergy() + b.kineticEnergy();
        double pen = 0;
        boolean touched = false;
        int quiet = 0;
        for (int steps = 0; steps < 900; steps++) {
            world.step();
            for (Contact c : world.lastContacts) {
                pen = Math.max(pen, c.depth);
            }
            if (!world.lastContacts.isEmpty()) {
                touched = true;
                quiet = 0;
            } else if (touched && ++quiet > 10) {
                break;
            }
            if (!touched && a.pos.x > b.pos.x + ha.nx + hb.nx) {
                break;
            }
        }
        Vector3d p1 = new Vector3d(a.v).mul(ha.mass).add(new Vector3d(b.v).mul(hb.mass));
        Vector3d l1 = a.angularMomentum(new Vector3d()).add(b.angularMomentum(new Vector3d()));
        double ke1 = a.kineticEnergy() + b.kineticEnergy();
        String outcome;
        if (!world.lastContacts.isEmpty()) {
            outcome = "stuck";
        } else if (a.pos.x > b.pos.x && a.v.x > b.v.x) {
            outcome = touched ? "passed" : "TUNNEL";
        } else if (a.v.x < b.v.x) {
            outcome = "bounced";
        } else {
            outcome = "slid by";
        }
        double dl = new Vector3d(l1).sub(l0).length();
        line("%-9s %4.0f:%-4.0f %7.1f %6d %10.2e %10.2e %8.3f %7.3f %9.3f %9.3f %8s", kind, masses[0], masses[1], speed,
                passes, new Vector3d(p1).sub(p0).length() / p0.length(), l0.length() < 1e-9 ? dl : dl / l0.length(),
                ke1 / ke0, pen, a.v.x, b.v.x, outcome);
    }

    // --- 2c. tunnelling ----------------------------------------------------------------------------------

    private void tunnelling() {
        line("\n## 2c. Tunnelling: closing speed vs what is in the way (zero gravity, 1:1 mass, 8 passes, 8 step phases)");
        line("travel = speed/60 blocks per step; TUNNEL = A ends beyond B never having produced a contact;");
        line("passed = contacts happened but A still went through");
        line("%-30s %6s %7s  %s", "A into B", "speed", "travel", "outcomes over the phases");
        for (double speed : new double[] {20, 40, 60, 100, 150, 200, 223}) {
            tunnelRun("slab 5x2x5 into slab 5x2x5", slab("A", 5, 2, 5, SEAT_MASS), slab("B", 5, 2, 5, SEAT_MASS), speed);
            tunnelRun("slab 5x2x5 into wall 1x5x5", slab("A", 5, 2, 5, SEAT_MASS), slab("B", 1, 5, 5, SEAT_MASS), speed);
            tunnelRun("plate 1x5x5 into wall 1x5x5", slab("A", 1, 5, 5, SEAT_MASS), slab("B", 1, 5, 5, SEAT_MASS), speed);
        }
    }

    private void tunnelRun(String name, Hull ha, Hull hb, double speed) {
        int tunnels = 0, passed = 0, bounced = 0, stuck = 0;
        int phases = 8;
        for (int k = 0; k < phases; k++) {
            Body a = new Body(ha, false);
            Body b = new Body(hb, false);
            b.placeSubAt(hb.com, new Vector3d(0, 0, 0));
            double start = -(ha.nx + hb.nx) / 2.0D - 0.05D - speed * DT * (1 + k / (double) phases);
            a.placeSubAt(ha.com, new Vector3d(start, 0, 0));
            a.v.set(speed, 0, 0);
            World world = new World(8, new Vector3d());
            world.add(a);
            world.add(b);
            boolean touched = false;
            int quiet = 0;
            for (int s = 0; s < 240; s++) {
                world.step();
                if (!world.lastContacts.isEmpty()) {
                    touched = true;
                    quiet = 0;
                } else if (touched && ++quiet > 10) {
                    break;
                }
                if (!touched && a.pos.x > b.pos.x + ha.nx + hb.nx) {
                    break;
                }
            }
            if (!world.lastContacts.isEmpty()) {
                stuck++;
            } else if (a.pos.x > b.pos.x && a.v.x > b.v.x) {
                if (touched) {
                    passed++;
                } else {
                    tunnels++;
                }
            } else {
                bounced++;
            }
        }
        line("%-30s %6.0f %7.2f  bounced %d, passed %d, TUNNEL %d, stuck %d", name, speed, speed * DT,
                bounced, passed, tunnels, stuck);
    }
}
