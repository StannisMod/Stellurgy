package org.valkyrienskies.mod.common.collision;

import org.joml.Vector3d;
import org.valkyrienskies.mod.common.ships.ship_transform.ShipTransform;
import org.valkyrienskies.api.TransformType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BiConsumer;

/**
 * Finds, every physics step, the contacts between two ships of one world, and remembers each pair of ships from one
 * step to the next while they are near.
 *
 * <p>Two hulls meet as two SHAPES, each tested against the other's baked distance ({@link HullDistance}): every
 * surface point of the first is placed in the second's frame and measured there, and every surface point of the
 * second in the first's. A point that lies inside the other hull is a contact, pushed out along the other hull's
 * own way out, turned into the world. Both ways, because a hull meets another at its own points: tested one way
 * only, a heavy hull's edge resting on a light one's face meets it at nothing but the light one's corners, and the
 * stack tilts. A point not yet inside the other but within the pair's SKIN of it ({@link ContactSolve#skin}) is a
 * contact too, a gap: the two can close it within the step, and the solve lets them close it and no more.</p>
 *
 * <p>Which pairs are tested: those whose world boxes, each grown by a block, lie within the pair's skin of each
 * other — a point within the skin of the other hull lies within the skin of the other's box.</p>
 *
 * <p>A pair is an ENCOUNTER from the step its grown boxes first come within the skin to the step they no longer do.
 * The first step of an encounter in which the hulls TOUCH — a point inside the other, or a gap the solve had to
 * close — is a MEETING, handed to the game thread ({@link #drainMeetings}); further contacts of the same encounter
 * are not, so two hulls resting on one another meet once, however often a resting point comes and goes between
 * steps.</p>
 *
 * <p>Threads: {@link #beginStep}, {@link #endStep} and the encounters' state are the physics thread's;
 * {@link Encounter#search} runs on the physics pool, one task per encounter, and writes only that encounter's own
 * step state; {@link #drainMeetings} is the game thread's, and reads only the queue of meetings.</p>
 */
public final class ShipPairCollider {

    /** Which kind of point a pair contact's key names, in its third field: the first ship's point in the second's hull. */
    private static final int FIRST_IN_SECOND = 2;
    /** ...and the second ship's point in the first's hull. */
    private static final int SECOND_IN_FIRST = 3;

    /** The encounters of the previous step, by their pair of ships. */
    private final Map<Pair, Encounter> encounters = new HashMap<>();
    /**
     * Meetings found on the physics thread and not yet posted: each the two ships' identities, the first the lesser.
     * Written by the physics thread at the end of a step, emptied by the game thread.
     */
    private final ConcurrentLinkedQueue<UUID[]> meetings = new ConcurrentLinkedQueue<>();

    /** Two ships, the lesser identity first, so one pair has one key whichever way it is found. */
    private static final class Pair {
        private final UUID first;
        private final UUID second;

        Pair(UUID a, UUID b) {
            boolean ordered = a.compareTo(b) <= 0;
            this.first = ordered ? a : b;
            this.second = ordered ? b : a;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Pair && first.equals(((Pair) o).first) && second.equals(((Pair) o).second);
        }

        @Override
        public int hashCode() {
            return 31 * first.hashCode() + second.hashCode();
        }
    }

    /** One pair of ships near each other, and what this step found between them. */
    public static final class Encounter {
        private final Pair pair;
        /** The contacts of the previous step, by key: where the same contact appears again, the solve starts from it. */
        private final Map<ContactSolve.Key, ContactSolve.Contact> previous = new HashMap<>();
        private final ContactSolve.StepContacts firstInSecond = new ContactSolve.StepContacts();
        private final ContactSolve.StepContacts secondInFirst = new ContactSolve.StepContacts();
        /** Whether this encounter has met — had a contact — on any step so far. */
        private boolean met;
        // This step's ships: their place in the step's list, their hulls and their poses.
        private int firstIndex;
        private int secondIndex;
        private HullDistance firstHull;
        private HullDistance secondHull;
        private ShipTransform firstPose;
        private ShipTransform secondPose;
        private double skin;
        private List<ContactSolve.Contact> firstContacts = new ArrayList<>();
        private List<ContactSolve.Contact> secondContacts = new ArrayList<>();

        private Encounter(Pair pair) {
            this.pair = pair;
        }

        /** Pool task: this step's contacts between the two hulls, both ways. */
        public void search() {
            firstInSecond.clear();
            secondInFirst.clear();
            findContacts(firstHull, firstPose, secondHull, secondPose, skin, previous, firstInSecond, secondInFirst);
            firstContacts = firstInSecond.contacts();
            secondContacts = secondInFirst.contacts();
        }

        /** The place, in the step's list of ships, of the first ship of the pair (the one whose identity is lesser). */
        public int firstIndex() {
            return firstIndex;
        }

        public int secondIndex() {
            return secondIndex;
        }

        /** This step's contacts made by the first ship's points in the second's hull; bind them first to second. */
        public List<ContactSolve.Contact> firstInSecond() {
            return firstContacts;
        }

        /** This step's contacts made by the second ship's points in the first's hull; bind them second to first. */
        public List<ContactSolve.Contact> secondInFirst() {
            return secondContacts;
        }
    }

    /**
     * Physics thread, before the step's contacts are searched: the encounters of this step among {@code ids}, their
     * hulls, poses and bodies (a null hull or pose is a ship that meets nothing), each ready to
     * {@link Encounter#search} with its pair's skin over a step of {@code dt}. A pair whose grown boxes are no longer
     * within that skin ends its encounter; with {@code collide} false every encounter ends and none begins — ships
     * pass through one another.
     */
    public List<Encounter> beginStep(List<UUID> ids, List<HullDistance> hulls, List<ShipTransform> poses,
                                     List<ContactSolve.Body> bodies, double dt, boolean collide) {
        Map<Pair, Encounter> now = new HashMap<>();
        if (collide) {
            double[][] boxes = new double[ids.size()][];
            for (int i = 0; i < ids.size(); i++) {
                boxes[i] = hulls.get(i) == null || poses.get(i) == null ? null : worldBox(hulls.get(i), poses.get(i));
            }
            for (int i = 0; i < ids.size(); i++) {
                for (int j = i + 1; j < ids.size(); j++) {
                    if (boxes[i] == null || boxes[j] == null) {
                        continue;
                    }
                    double skin = ContactSolve.skin(bodies.get(i), bodies.get(j), dt,
                            Math.min(hulls.get(i).band(), hulls.get(j).band()));
                    if (!boxesMeet(boxes[i], boxes[j], skin)) {
                        continue;
                    }
                    Pair pair = new Pair(ids.get(i), ids.get(j));
                    Encounter e = encounters.get(pair);
                    if (e == null) {
                        e = new Encounter(pair);
                    }
                    boolean iFirst = pair.first.equals(ids.get(i));
                    e.firstIndex = iFirst ? i : j;
                    e.secondIndex = iFirst ? j : i;
                    e.firstHull = hulls.get(e.firstIndex);
                    e.secondHull = hulls.get(e.secondIndex);
                    e.firstPose = poses.get(e.firstIndex);
                    e.secondPose = poses.get(e.secondIndex);
                    e.skin = skin;
                    e.firstContacts = new ArrayList<>();
                    e.secondContacts = new ArrayList<>();
                    now.put(pair, e);
                }
            }
        }
        encounters.clear();
        encounters.putAll(now);
        return new ArrayList<>(now.values());
    }

    /**
     * Physics thread, after the step's solve: each encounter keeps the contacts it ended the step with, for the next
     * step to start from, and the first step of an encounter in which the hulls touched is queued as a meeting.
     */
    public void endStep() {
        for (Encounter e : encounters.values()) {
            e.previous.clear();
            boolean touched = false;
            for (ContactSolve.Contact c : e.firstContacts) {
                e.previous.put(c.key(), c);
                touched |= touches(c);
            }
            for (ContactSolve.Contact c : e.secondContacts) {
                e.previous.put(c.key(), c);
                touched |= touches(c);
            }
            if (!e.met && touched) {
                e.met = true;
                meetings.add(new UUID[]{e.pair.first, e.pair.second});
            }
            e.firstHull = null;
            e.secondHull = null;
            e.firstPose = null;
            e.secondPose = null;
        }
    }

    /** Whether a solved contact had the hulls touch: its point inside the other, or a gap the solve had to close. */
    private static boolean touches(ContactSolve.Contact c) {
        return c.depth() >= 0.0D || c.pushed() > 0.0D;
    }

    /** Game thread: hands every meeting not yet handed over to {@code post}, the lesser identity first, and forgets it. */
    public void drainMeetings(BiConsumer<UUID, UUID> post) {
        for (Iterator<UUID[]> it = meetings.iterator(); it.hasNext(); ) {
            UUID[] met = it.next();
            it.remove();
            post.accept(met[0], met[1]);
        }
    }

    /**
     * The contacts between two hulls posed in the world, both ways: each surface point of {@code first} that lies in
     * {@code second}, or within {@code skin} of it, into {@code firstInSecond}, and each of {@code second}'s in or
     * near {@code first} into {@code secondInFirst}. A contact starts from what the same contact ended the previous
     * step with, when {@code previous} holds it.
     *
     * <p>A contact's point is the surface point, in the world; its axis runs from its own hull into the other, along
     * the other's way out turned into the world; its depth is how far inside the other the point lies — below zero,
     * how far outside; its arms run from each hull's centre of mass at its pose.</p>
     */
    public static void findContacts(HullDistance first, ShipTransform firstPose, HullDistance second,
                                    ShipTransform secondPose, double skin,
                                    Map<ContactSolve.Key, ContactSolve.Contact> previous,
                                    ContactSolve.StepContacts firstInSecond, ContactSolve.StepContacts secondInFirst) {
        pointsOfIn(first, firstPose, second, secondPose, skin, FIRST_IN_SECOND, previous, firstInSecond);
        pointsOfIn(second, secondPose, first, firstPose, skin, SECOND_IN_FIRST, previous, secondInFirst);
    }

    /** Every surface point of {@code own} inside {@code other} or within {@code skin} of it, as a contact against it. */
    private static void pointsOfIn(HullDistance own, ShipTransform ownPose, HullDistance other, ShipTransform otherPose,
                                   double skin, int kind, Map<ContactSolve.Key, ContactSolve.Contact> previous,
                                   ContactSolve.StepContacts out) {
        // A point within the skin of the other hull lies within the skin of its box; the box is only a filter.
        double[] box = worldBox(other, otherPose);
        Vector3d inWorld = new Vector3d();
        Vector3d inOther = new Vector3d();
        Vector3d gradient = new Vector3d();
        for (HullDistance.SurfacePoint p : own.surfacePoints()) {
            ownPose.transformPosition(inWorld.set(p.x(), p.y(), p.z()), TransformType.SUBSPACE_TO_GLOBAL);
            if (inWorld.x < box[0] - skin || inWorld.y < box[1] - skin || inWorld.z < box[2] - skin
                    || inWorld.x > box[3] + skin || inWorld.y > box[4] + skin || inWorld.z > box[5] + skin) {
                continue;
            }
            otherPose.transformPosition(inOther.set(inWorld), TransformType.GLOBAL_TO_SUBSPACE);
            double d = other.at(inOther.x, inOther.y, inOther.z, gradient);
            if (!(d < skin) || gradient.lengthSquared() == 0.0D) {
                continue;
            }
            // The other hull pushes this one out its own way out: the axis points into the other hull.
            Vector3d axis = new Vector3d(gradient);
            otherPose.transformDirection(axis, TransformType.SUBSPACE_TO_GLOBAL);
            axis.normalize().negate();
            Vector3d arm = new Vector3d(inWorld.x - ownPose.getPosX(), inWorld.y - ownPose.getPosY(),
                    inWorld.z - ownPose.getPosZ());
            Vector3d otherArm = new Vector3d(inWorld.x - otherPose.getPosX(), inWorld.y - otherPose.getPosY(),
                    inWorld.z - otherPose.getPosZ());
            ContactSolve.Key key = new ContactSolve.Key(WorldPhysicsCollider.blockKey(p.cellX(), p.cellY(), p.cellZ()),
                    p.index(), kind);
            ContactSolve.Contact contact = new ContactSolve.Contact(key, arm, otherArm, axis, -d);
            ContactSolve.Contact last = previous.get(key);
            if (last != null) {
                contact.carryOver(last);
            }
            out.offer(contact);
        }
    }

    /** The world-aligned box, min then max, around the hull's baked box turned by {@code pose}. */
    public static double[] worldBox(HullDistance hull, ShipTransform pose) {
        double[] box = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE,
                -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        Vector3d corner = new Vector3d();
        for (int c = 0; c < 8; c++) {
            corner.set((c & 1) == 0 ? hull.minX() : hull.maxX(), (c & 2) == 0 ? hull.minY() : hull.maxY(),
                    (c & 4) == 0 ? hull.minZ() : hull.maxZ());
            pose.transformPosition(corner, TransformType.SUBSPACE_TO_GLOBAL);
            box[0] = Math.min(box[0], corner.x);
            box[1] = Math.min(box[1], corner.y);
            box[2] = Math.min(box[2], corner.z);
            box[3] = Math.max(box[3], corner.x);
            box[4] = Math.max(box[4], corner.y);
            box[5] = Math.max(box[5], corner.z);
        }
        return box;
    }

    /** Whether two world boxes, min then max, each grown by a block on every side, lie within {@code skin} of each other. */
    public static boolean boxesMeet(double[] a, double[] b, double skin) {
        double gap = 2.0D + skin;
        return a[0] - gap <= b[3] && b[0] - gap <= a[3] && a[1] - gap <= b[4] && b[1] - gap <= a[4]
                && a[2] - gap <= b[5] && b[2] - gap <= a[5];
    }
}
