package org.valkyrienskies.mod.common.collision;

import org.joml.Matrix3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.List;

/**
 * Answers one physics step's contacts together — a hull's against the world and two hulls' against each other —
 * so a hull standing on its support stays where it stands, whether that support is terrain or another hull.
 *
 * <p>A sequential-impulse solve with accumulated, warm-started impulses (E. Catto, "Iterative Dynamics
 * with Temporal Coherence", GDC 2005 — the scheme Box2D uses). Every contact is visited in each of
 * several passes, and each visit moves that contact's TOTAL push toward what its point needs — down as
 * well as up, never below zero — which is what lets a step's weight spread over every contact a hull
 * stands on. A contact that held the hull in the previous step starts from the push it ended that step
 * with, so a hull at rest begins each step already carried and the passes only refine it.</p>
 *
 * <p>What it replaced, measured 2026-10-19 on a 25-block craft released on its pad: the engine answered
 * each contact once, from whatever velocity the contacts before it left behind, so the first one or two
 * took the whole step's weight at an off-centre point; the hull was kicked into a turn of 0.1–0.3 rad/s
 * every step and walked 0.04–0.1 blocks across its pad in two seconds. Eight passes without carrying
 * pushes over still left it rolling at 0.01 rad/s; with them it stood still to 1e-4 blocks.</p>
 *
 * <p>Three laws of a contact, all settled here:</p>
 * <ul>
 *   <li><b>Restitution only for an impact.</b> At or below {@link #restitutionThreshold} the contact is a
 *       body settling onto its support and does not bounce.</li>
 *   <li><b>Position correction.</b> A contact that has sunk in is asked to separate at
 *       {@link #POSITION_CORRECTION} times its depth per second.</li>
 *   <li><b>Coulomb friction with a static cone.</b> Friction up to {@link #STATIC_FRICTION_COEFFICIENT}
 *       times the contact's push stops its point sliding; beyond that the point slides against the
 *       kinetic coefficient the caller gives.</li>
 * </ul>
 *
 * <p>A contact may also be a GAP: a point that has not reached what it faces but lies within the step's
 * {@link #skin} of it, its depth below zero. A gap asks only that the point close it no faster than it can in one
 * step, so a hull flying at a wall meets it on the step it would reach it, however fast, instead of passing
 * through between two steps. A gap takes no position correction and no restitution of its own: it stops the point
 * at the surface, and the bounce comes on the next step, where the point touches — at the coefficient of
 * restitution times the speed the gap closed at, when that speed is an impact.</p>
 *
 * <p>Two finite bodies meet the way a body meets terrain, with the terrain's side made finite: a contact
 * between two hulls pushes them apart with equal and opposite impulses at the one point, against the sum of
 * both bodies' effective masses there, rotation included; and a contact whose other side is terrain is the
 * same contact with that side's mass infinite, so it answers exactly as a contact with the world always has.</p>
 *
 * <p>Units are the engine's: blocks, kilograms and wall seconds. Pure: it reads only what it is handed
 * and writes only the velocities and the contacts' own solve state.</p>
 */
public final class ContactSolve {

    private ContactSolve() {}

    /**
     * The closing speed below which the engine has always treated a contact as plastic, in blocks per
     * engine second — about three steps of the 9.8 gravity it was tuned against at 60 steps a second.
     */
    public static final double ENGINE_SLOP = 0.5D;

    /**
     * The separation speed, per block of depth, a sunken contact is asked for: the engine's own
     * position correction, kept as it was.
     */
    public static final double POSITION_CORRECTION = 2.0D;

    /**
     * Static friction coefficient: dry steel on steel, 0.74 (Serway &amp; Jewett, <i>Physics for
     * Scientists and Engineers</i>, Table 5.1, "Coefficients of friction"). A cited handbook value, not a
     * measurement: hulls and pads are plated in metal, and no block carries a coefficient of its own.
     */
    public static final double STATIC_FRICTION_COEFFICIENT = 0.74D;

    /**
     * The closing speed, in blocks per engine second, at or below which a contact takes no restitution.
     *
     * <p>Three steps of the world's gravity. A body resting on support gains one step of it between two
     * contacts; a contact is found only once a point has sunk strictly below the face, so a hull standing
     * exactly on it falls one step unseen and arrives with two; and the position correction adds a little
     * on top. Three steps bounds that, and is also the ratio the engine's own slop stood at against the
     * gravity it was tuned for (0.5 against 9.8 / 60 = 0.163). A drop of more than about four centimetres
     * still arrives faster and bounces. Never below {@link #ENGINE_SLOP}, so a world whose gravity is
     * weaker keeps the engine's own behaviour.</p>
     *
     * <p>It is not simply the engine's slop because Stellurgy's gravity is 32 blocks per engine second
     * squared: one step of it at 60 steps a second is 0.533, above the slop of 0.5, so every resting
     * contact was an impact and a ship parked on its pad bounced every other step (measured 2026-10-19
     * on a 25-block craft released on its pad: 27 of its 64 contacts took restitution on the first
     * landing, and the hull went on hopping between -1.2 and +0.6 blocks per second).</p>
     *
     * @param gravity magnitude of the world's gravity, blocks per engine second squared
     * @param dt      length of the physics step, engine seconds
     */
    public static double restitutionThreshold(double gravity, double dt) {
        return Math.max(ENGINE_SLOP, 3.0D * Math.abs(gravity) * dt);
    }

    /**
     * The speed below which a pass of the solve has nothing left to say, blocks per engine second: one texture
     * pixel (1/16 block) an hour — the creep a hull at rest may show at most and still be at rest. A pass that
     * changes the pushes on every body by less than moves that body's fastest point at this speed is the last
     * one ({@link #solve}): what it would still change is below what a player could ever see a parked hull do.
     *
     * <p>Derived, and its limit said: the bound is on the change ONE pass makes, which is how a sequential-impulse
     * solve is ordinarily stopped. Where the passes converge slowly the error still left can exceed the last pass's
     * change; that is a solve that does not settle in its ceiling, and the ceiling ends it.</p>
     */
    public static final double SETTLED_SPEED = (1.0D / 16.0D) / 3600.0D;

    /**
     * The passes a solve is given when its bodies are within ten to one of each other's mass: 8, the velocity
     * iteration count Box2D's manual recommends for its sequential-impulse solver ("The suggested iteration count
     * for Box2D is 8 for velocity", Box2D v2 manual, "Simulating the World"). Measured to hold a heavy slab
     * resting off-centre on one ten times lighter (spike 2026-10-19, drift 3e-5 blocks over 10 s).
     */
    public static final int BASE_PASSES = 8;

    /** The mass ratio {@link #BASE_PASSES} is measured to hold, heavy resting on light and off-centre. */
    private static final double BASE_RATIO = 10.0D;

    /**
     * The largest mass ratio between the bodies of one solve that its pass ceiling is known to hold: 100, at 32
     * passes, a heavy slab resting off-centre on one a hundred times lighter (spike 2026-10-19, drift 1e-4 blocks
     * over 10 s; at 8 passes it collapsed). Beyond it the ceiling still grows, but nothing has shown it holds.
     */
    public static final double KNOWN_TO_HOLD_RATIO = 100.0D;

    /**
     * The most passes any solve is given: 128, the most the spike measured — where a 1000:1 stack held centred
     * and was marginal off-centre (drift 0.25 blocks over 10 s). Past it a solve is not given more work, only
     * reported ({@link #pastWhatItHolds}).
     */
    public static final int MAX_PASSES = 128;

    /**
     * The pass ceiling of a solve whose heaviest body is {@code massRatio} times its lightest: {@link #BASE_PASSES}
     * to ten to one, then four times as many for every tenfold of the ratio — the measured 8 at 10:1 and 32 at
     * 100:1, on a line through them in the logarithm of the ratio — never more than {@link #MAX_PASSES}.
     */
    public static int passCeiling(double massRatio) {
        if (!(massRatio > BASE_RATIO)) {
            return BASE_PASSES;
        }
        double passes = BASE_PASSES * Math.pow(4.0D, Math.log10(massRatio / BASE_RATIO));
        return (int) Math.min(MAX_PASSES, Math.ceil(passes));
    }

    /** Whether a solve with this mass ratio lies past what its ceiling is known to hold ({@link #KNOWN_TO_HOLD_RATIO}). */
    public static boolean pastWhatItHolds(double massRatio) {
        return massRatio > KNOWN_TO_HOLD_RATIO;
    }

    /**
     * What a skin keeps beyond the farthest two points can close in a step, blocks: 0.05, the margin of the spike
     * that measured speculative contacts (2026-10-21, spike 2 §5: nothing passed or tunnelled to 300 blocks per
     * second). It is what lets a hull standing on its support see the support: at rest the closing bound is near
     * zero, and the point sits within hundredths of a block of the face.
     */
    public static final double SKIN_MARGIN = 0.05D;

    /**
     * How near a point of {@code self} must lie to what it faces to be a contact of this step, blocks: the farthest
     * the two can close in a step of {@code dt} — the bodies' relative speed plus each one's turn times its
     * {@link Body#reach}, which bounds the speed of any of its points — plus {@link #SKIN_MARGIN}; never past
     * {@code band}, the distance beyond which what it faces is not measured. {@code other} null is terrain, which
     * does not move.
     */
    public static double skin(Body self, Body other, double dt, double band) {
        double speed;
        if (other == null) {
            speed = self.v.length() + self.w.length() * self.reach;
        } else {
            speed = Math.sqrt(self.v.distanceSquared(other.v)) + self.w.length() * self.reach
                    + other.w.length() * other.reach;
        }
        return Math.min(band, speed * dt + SKIN_MARGIN);
    }

    /**
     * One body of a solve: the velocities the solve changes in place, and what it takes to change them.
     *
     * <p>{@code reach} is how far from the centre of mass the body's farthest point lies, blocks: it turns the
     * body's turn into the speed of that point, which is what {@link #SETTLED_SPEED} is judged by and what bounds
     * how far a point can move in a step ({@link #skin}). Zero for a body whose solve is never stopped early and
     * whose skin is never asked.</p>
     */
    public static final class Body {
        final Vector3d v;
        final Vector3d w;
        final double invMass;
        final Matrix3dc invInertia;
        final double reach;
        /** The Frobenius norm of {@link #invInertia}, at or above its largest singular value. */
        private final double invInertiaNorm;
        /** This pass's bound on how much the solve has changed the speed of this body's fastest point. */
        private double moved;

        public Body(Vector3d v, Vector3d w, double invMass, Matrix3dc invInertia, double reach) {
            this.v = v;
            this.w = w;
            this.invMass = invMass;
            this.invInertia = invInertia;
            this.reach = reach;
            Matrix3dc m = invInertia;
            this.invInertiaNorm = Math.sqrt(m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02()
                    + m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12()
                    + m.m20() * m.m20() + m.m21() * m.m21() + m.m22() * m.m22());
        }

        /** The body's mass, kilograms: infinite where its inverse is zero. */
        public double mass() {
            return 1.0D / invMass;
        }

        /** The velocity of this body's point at {@code r} from its centre of mass, into {@code dest}. */
        public Vector3d velocityAt(Vector3dc r, Vector3d dest) {
            return ContactSolve.velocityAt(r, v, w, dest);
        }

        /**
         * Counts an impulse of size {@code impulse} at arm {@code r} toward this pass's bound: it changes the
         * velocity by {@code impulse / m} and the turn by at most {@code |I⁻¹| |r| impulse}, so the fastest point
         * by at most their sum with the turn's share times {@link #reach}.
         */
        private void moves(double impulse, Vector3dc r) {
            moved += impulse * (invMass + invInertiaNorm * r.length() * reach);
        }
    }

    /**
     * Stable contact identity. The caller owns the cell key, cell-local sample index and contact channel:
     * a terrain-edge point and a hull point can share coordinates without being the same constraint.
     * Equal keys are one constraint, kept at its deepest report by {@link StepContacts}.
     */
    public static final class Key {
        private final long hull;
        private final int corner;
        private final int face;

        /**
         * @param hull   the caller's cell key, in the hull or the terrain
         * @param corner the cell-local surface sample index
         * @param face   the contact channel: a face or a caller's collision-side tag
         */
        public Key(long hull, int corner, int face) {
            this.hull = hull;
            this.corner = corner;
            this.face = face;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            Key k = (Key) o;
            return hull == k.hull && corner == k.corner && face == k.face;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * Long.hashCode(hull) + corner) + face;
        }
    }

    /**
     * The face of a block a contact along the axis-aligned unit {@code axis} pushes against, 0 to 5: the
     * axis's coordinate (x, y, z) times two, plus one when it points the positive way.
     */
    public static int face(Vector3dc axis) {
        if (axis.x() != 0.0D) {
            return axis.x() > 0.0D ? 1 : 0;
        }
        if (axis.y() != 0.0D) {
            return axis.y() > 0.0D ? 3 : 2;
        }
        return axis.z() > 0.0D ? 5 : 4;
    }

    /**
     * One step's contacts, as the collider reports them: each {@link Key} once, at the deepest report — of two
     * gaps, the narrower.
     *
     * <p>Why this does not change what the solve concludes: reports with one key are one point pushed
     * along one axis, so they are the same row of the solve and differ only in the speed they ask the
     * point to leave at. The solve keeps a point no slower than every row asks — the deepest report asks
     * the most, by both the position correction and the restitution its closing speed decides — so with
     * the deepest kept the others ask nothing more. What merging removes is only work: a row visited once
     * instead of five times in every pass.</p>
     */
    public static final class StepContacts {
        private final java.util.Map<Key, Contact> byKey = new java.util.LinkedHashMap<>();

        /** Take one report: kept when its key is new, or when it is deeper than the report held. */
        public void offer(Contact contact) {
            Contact held = byKey.get(contact.key);
            if (held == null || contact.depth > held.depth) {
                byKey.put(contact.key, contact);
            }
        }

        /** The contacts held, one per key, in the order their keys were first reported. */
        public List<Contact> contacts() {
            return new java.util.ArrayList<>(byKey.values());
        }

        /** Forget this step's contacts. */
        public void clear() {
            byKey.clear();
        }
    }

    /**
     * One point where a hull meets the world or another hull in this step, and what the solve has pushed there so
     * far. The hull it belongs to is its {@code self}; what it touches is its {@code other} — another hull, or
     * nothing, which is terrain: a side of infinite mass that nothing moves.
     */
    public static final class Contact {
        /** Which contact this is, across steps. */
        final Key key;
        /** The point, relative to the hull's centre of mass, world frame. */
        final Vector3d inBody;
        /** The same point relative to the other hull's centre of mass, world frame; null against terrain. */
        final Vector3d inOther;
        /** Unit vector from the hull into what it touches; that pushes back along its negative. */
        final Vector3d axis;
        /** How far the point has sunk in along {@link #axis}, blocks; below zero, the gap still open before it. */
        final double depth;
        /** Total push applied here this step, along {@code -axis}; never negative. */
        double pushed;
        /** The speed this point closed at along {@link #axis} as it arrived in this step, before any push. */
        double approach;
        /**
         * The speed the gap this contact was in the previous step closed at, where that gap closed — its row pushed,
         * stopping the point at the surface; zero otherwise. What this step's restitution is decided on.
         */
        double impact;
        /** Total friction impulse applied here this step, across the contact. */
        final Vector3d friction = new Vector3d();
        /** The velocity along {@link #axis} this point is driven to, fixed on the contact's arrival. */
        double target;
        /** Whether this contact can push the hull at all (see {@link #solve}). */
        boolean takesPart;
        /** The inverse effective mass along {@link #axis} at this point: the hull's, plus the other hull's. */
        double normalInvMass;
        /** The hull this point belongs to, and the hull it touches (null: terrain), for this step's solve. */
        Body self;
        Body other;

        /** A point of a hull against terrain. */
        public Contact(Key key, Vector3dc inBody, Vector3dc axis, double depth) {
            this.key = key;
            this.inBody = new Vector3d(inBody);
            this.inOther = null;
            this.axis = new Vector3d(axis);
            this.depth = depth;
        }

        /** A point of a hull against another hull, with its arm from each one's centre of mass. */
        public Contact(Key key, Vector3dc inBody, Vector3dc inOther, Vector3dc axis, double depth) {
            this.key = key;
            this.inBody = new Vector3d(inBody);
            this.inOther = new Vector3d(inOther);
            this.axis = new Vector3d(axis);
            this.depth = depth;
        }

        /**
         * Names the bodies this step's solve moves through this contact: {@code self}, and {@code other} for a
         * contact between two hulls. A contact made against terrain takes no other body, and one made against a
         * hull must have it.
         */
        public Contact between(Body self, Body other) {
            if (self == null || (other == null) != (inOther == null)) {
                throw new IllegalArgumentException("a contact " + (inOther == null ? "against terrain" : "between two"
                        + " hulls") + " given " + (self == null ? "no body of its own" : other == null ? "no other"
                        + " body" : "another body"));
            }
            this.self = self;
            this.other = other;
            return this;
        }

        public Key key() {
            return key;
        }

        /** The hull this point belongs to in this step's solve. */
        public Body self() {
            return self;
        }

        /** The hull it touches in this step's solve, or null when that is terrain. */
        public Body other() {
            return other;
        }

        /** A copy of the point, relative to its hull's centre of mass, world frame. */
        public Vector3d inBody() {
            return new Vector3d(inBody);
        }

        /** A copy of the unit vector from the hull into what it touches. */
        public Vector3d axis() {
            return new Vector3d(axis);
        }

        /** How far the point has sunk into what it touches, blocks; below zero, the gap still open before it. */
        public double depth() {
            return depth;
        }

        /**
         * Start from what the same contact ended the previous step with: its push, and — where it was a gap that
         * closed — the speed it closed at, for this step's restitution.
         */
        public void carryOver(Contact previous) {
            pushed = previous.pushed;
            friction.set(previous.friction);
            impact = previous.depth < 0.0D && previous.pushed > 0.0D ? previous.approach : 0.0D;
        }

        /** Total push applied here this step. */
        public double pushed() {
            return pushed;
        }
    }

    /**
     * Resolves {@code contacts}, each bound to its bodies ({@link Contact#between}), changing those bodies'
     * velocities; answers how many passes it ran.
     *
     * <p>Every quantity of a contact is RELATIVE: the speed it closes at is its hull's point's velocity less the
     * other hull's point's at the same place, the effective mass it pushes against is both hulls' together, and
     * every impulse it applies to its hull is applied opposite to the other at the same point — so whatever the
     * solve does, it moves no momentum into or out of the pair. Against terrain the other side's terms are absent,
     * which is a side of infinite mass.</p>
     *
     * <p>A contact takes part only when its point lies on the side of its hull's centre of mass toward what it
     * touches — the engine's own rule, so a push never drives the centre of mass into the block — and, against
     * another hull, on the side of THAT hull's centre of mass toward this one as well: a push acts on both hulls or
     * on neither, because an impulse applied to one side only would create momentum. A contact carrying a push
     * over from the previous step ({@link Contact#carryOver}) has it applied before the first pass; its
     * restitution is decided on the velocity it arrived with, before that — or, where it was a gap that closed in
     * the previous step, on the speed that gap closed at, whichever is the greater.</p>
     *
     * <p>A gap (depth below zero) asks its point to close no faster than the gap in one step of {@code dt}.</p>
     *
     * <p>With {@code untilSettled} the passes end early, after the first pass that moved no body's fastest point
     * by more than {@link #SETTLED_SPEED}; without it, all {@code passes} run.</p>
     *
     * @param dt                   length of the physics step, engine seconds
     * @param restitutionThreshold see {@link #restitutionThreshold}
     * @param restitution          the fraction of an impact's closing speed it leaves at
     * @param kineticFriction      the friction coefficient of a point that slides
     * @param passes               the most visits of every contact
     */
    public static int solve(List<Contact> contacts, double dt, double restitutionThreshold, double restitution,
                            double kineticFriction, int passes, boolean untilSettled) {
        if (!(dt > 0.0D)) {
            throw new IllegalArgumentException("a contact solve over a step of " + dt + " seconds");
        }
        Vector3d tmp = new Vector3d();
        Vector3d point = new Vector3d();
        Vector3d impulse = new Vector3d();
        List<Body> bodies = new java.util.ArrayList<>();
        for (int i = 0; i < contacts.size(); i++) {
            Contact c = contacts.get(i);
            if (c.self == null) {
                throw new IllegalStateException("a contact handed to the solve with no body: bind it first");
            }
            addOnce(bodies, c.self);
            if (c.other != null) {
                addOnce(bodies, c.other);
            }
            c.takesPart = c.axis.dot(c.inBody) > 0.0D && (c.other == null || -c.axis.dot(c.inOther) > 0.0D);
            if (!c.takesPart) {
                c.pushed = 0.0D;
                c.friction.zero();
                continue;
            }
            c.normalInvMass = invMass(c, c.axis, tmp);
            c.approach = relativeVelocity(c, point).dot(c.axis);
            // A gap still open is no impact yet: only the gap that closed onto it in the previous step can be.
            double sunk = Math.max(0.0D, c.depth);
            double closing = c.depth < 0.0D ? c.impact : Math.max(c.approach + POSITION_CORRECTION * sunk, c.impact);
            if (closing > restitutionThreshold) {
                c.target = -POSITION_CORRECTION * sunk - restitution * closing;
            } else {
                c.target = c.depth < 0.0D ? -c.depth / dt : -POSITION_CORRECTION * c.depth;
            }
        }
        for (int i = 0; i < contacts.size(); i++) {
            Contact c = contacts.get(i);
            if (c.takesPart) {
                c.axis.mul(-c.pushed, impulse).add(c.friction);
                apply(c, impulse, tmp);
            }
        }
        Vector3d slip = new Vector3d();
        Vector3d friction = new Vector3d();
        int ran = 0;
        for (int pass = 0; pass < passes; pass++) {
            for (int b = 0; b < bodies.size(); b++) {
                bodies.get(b).moved = 0.0D;
            }
            for (int i = 0; i < contacts.size(); i++) {
                Contact c = contacts.get(i);
                if (!c.takesPart) {
                    continue;
                }
                double normal = relativeVelocity(c, point).dot(c.axis);
                double pushed = Math.max(0.0D, c.pushed + (normal - c.target) / c.normalInvMass);
                double pushChange = Math.abs(pushed - c.pushed);
                c.axis.mul(-(pushed - c.pushed), impulse);
                c.pushed = pushed;
                apply(c, impulse, tmp);

                relativeVelocity(c, point);
                c.axis.mul(-point.dot(c.axis), slip).add(point);
                double speed = slip.length();
                friction.set(c.friction);
                if (speed > 0.0D) {
                    slip.div(speed);
                    friction.fma(-speed / invMass(c, slip, tmp), slip);
                }
                double magnitude = friction.length();
                if (magnitude > STATIC_FRICTION_COEFFICIENT * c.pushed) {
                    friction.mul(kineticFriction * c.pushed / magnitude);
                }
                friction.sub(c.friction, impulse);
                c.friction.set(friction);
                apply(c, impulse, tmp);
                double changed = pushChange + impulse.length();
                c.self.moves(changed, c.inBody);
                if (c.other != null) {
                    c.other.moves(changed, c.inOther);
                }
            }
            ran++;
            if (untilSettled && settled(bodies)) {
                break;
            }
        }
        return ran;
    }

    /**
     * Resolves {@code contacts} of one hull against terrain, the hull moving at {@code v} and {@code w}, changing
     * both: {@link #solve(List, double, double, double, double, int, boolean)} with every contact's other side
     * terrain, all {@code passes} run.
     */
    public static void solve(List<Contact> contacts, Vector3d v, Vector3d w, double invMass, Matrix3dc invInertia,
                             double dt, double restitutionThreshold, double restitution, double kineticFriction,
                             int passes) {
        Body hull = new Body(v, w, invMass, invInertia, 0.0D);
        for (int i = 0; i < contacts.size(); i++) {
            contacts.get(i).between(hull, null);
        }
        solve(contacts, dt, restitutionThreshold, restitution, kineticFriction, passes, false);
    }

    private static void addOnce(List<Body> bodies, Body body) {
        for (int i = 0; i < bodies.size(); i++) {
            if (bodies.get(i) == body) {
                return;
            }
        }
        bodies.add(body);
    }

    /**
     * Detaches the solved impulse on {@code ship}, including both search directions of a pair.
     * {@code centre} is that ship's world centre of mass at this step's pose. A reverse contact
     * belongs to the other ship, so its impulse is negated and its other arm locates the point.
     * Terrain has a null other identity and no reverse contacts. Zero-transfer steps are absent.
     */
    public static java.util.Optional<dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Report> impulseReport(
            java.util.UUID ship, java.util.UUID other, Vector3dc centre, long step, double stepSeconds,
            List<Contact> direct, List<Contact> reverse) {
        List<dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Point> points = new java.util.ArrayList<>();
        for (Contact c : direct) {
            impulsePoint(points, c, centre, false);
        }
        for (Contact c : reverse) {
            impulsePoint(points, c, centre, true);
        }
        return points.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(
                new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Report(ship, other, step, stepSeconds, points));
    }

    private static void impulsePoint(List<dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Point> points,
                                     Contact c, Vector3dc centre, boolean reverse) {
        if (c.pushed == 0.0D && c.friction.lengthSquared() == 0.0D) {
            return;
        }
        Vector3dc arm = reverse ? c.inOther : c.inBody;
        double sign = reverse ? -1.0D : 1.0D;
        points.add(new dev.stannismod.stellurgy.api.event.ShipCollisionImpulseEvent.Point(
                centre.x() + arm.x(), centre.y() + arm.y(), centre.z() + arm.z(),
                -sign * c.axis.x * c.pushed, -sign * c.axis.y * c.pushed, -sign * c.axis.z * c.pushed,
                sign * c.friction.x, sign * c.friction.y, sign * c.friction.z));
    }

    /** Whether this pass moved no body's fastest point by more than {@link #SETTLED_SPEED}. */
    private static boolean settled(List<Body> bodies) {
        for (int i = 0; i < bodies.size(); i++) {
            if (bodies.get(i).moved > SETTLED_SPEED) {
                return false;
            }
        }
        return true;
    }

    /** The contact's inverse effective mass along unit {@code d}: its hull's, plus the other hull's when there is one. */
    private static double invMass(Contact c, Vector3dc d, Vector3d tmp) {
        double self = invMass(c.inBody, d, c.self.invMass, c.self.invInertia, tmp);
        return c.other == null ? self : self + invMass(c.inOther, d, c.other.invMass, c.other.invInertia, tmp);
    }

    /** The velocity of the contact's hull's point less the other hull's at the same point, into {@code dest}. */
    private static Vector3d relativeVelocity(Contact c, Vector3d dest) {
        velocityAt(c.inBody, c.self.v, c.self.w, dest);
        if (c.other != null) {
            Vector3d o = c.other.w;
            Vector3d r = c.inOther;
            dest.sub(o.y() * r.z() - o.z() * r.y() + c.other.v.x(), o.z() * r.x() - o.x() * r.z() + c.other.v.y(),
                    o.x() * r.y() - o.y() * r.x() + c.other.v.z());
        }
        return dest;
    }

    /** Applies {@code impulse} to the contact's hull at its point, and its opposite to the other hull at the same point. */
    private static void apply(Contact c, Vector3dc impulse, Vector3d tmp) {
        apply(impulse, c.inBody, c.self.v, c.self.w, c.self.invMass, c.self.invInertia, tmp);
        if (c.other != null) {
            c.other.v.fma(-c.other.invMass, impulse);
            c.inOther.cross(impulse, tmp);
            c.other.invInertia.transform(tmp);
            c.other.w.sub(tmp);
        }
    }

    /** The hull's inverse effective mass along unit {@code d} at point {@code r}: {@code 1/m + ((I⁻¹(r×d))×r)·d}. */
    private static double invMass(Vector3dc r, Vector3dc d, double invMass, Matrix3dc invInertia, Vector3d tmp) {
        r.cross(d, tmp);
        invInertia.transform(tmp);
        return invMass + tmp.cross(r).dot(d);
    }

    private static Vector3d velocityAt(Vector3dc r, Vector3dc v, Vector3dc w, Vector3d dest) {
        return w.cross(r, dest).add(v);
    }

    private static void apply(Vector3dc impulse, Vector3dc r, Vector3d v, Vector3d w, double invMass,
                              Matrix3dc invInertia, Vector3d tmp) {
        v.fma(invMass, impulse);
        r.cross(impulse, tmp);
        invInertia.transform(tmp);
        w.add(tmp);
    }
}
