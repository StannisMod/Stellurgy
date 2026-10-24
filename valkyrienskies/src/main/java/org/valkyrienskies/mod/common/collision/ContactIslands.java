package org.valkyrienskies.mod.common.collision;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which bodies of a step are solved together: the ISLANDS of the step, each the bodies that one another's contacts
 * join, with every contact of those bodies — against terrain and against each other.
 *
 * <p>Why together: a heavy hull resting on a light one that rests on the ground is one problem, not two. Solved one
 * hull at a time, the light hull answers its ground contacts before it learns what the heavy one weighs on it, and
 * the heavy one is answered against a light hull that has already been told where to be — so the stack does not
 * hold. Measured 2026-10-19 (spike): solved in turn, a heavy slab resting on one ten times lighter collapsed even at
 * 32 passes; solved as one, it held at 8. Terrain is not a body here: it joins nothing, so two hulls standing on the
 * same ground are two islands.</p>
 *
 * <p>Islands share no body, so they may be solved at the same time on different threads.</p>
 */
public final class ContactIslands {

    private ContactIslands() {}

    /** One island: its bodies, and every contact made by any of them in this step. */
    public static final class Island {
        private final List<ContactSolve.Body> bodies = new ArrayList<>();
        private final List<ContactSolve.Contact> contacts = new ArrayList<>();

        /** The bodies of this island, in the order they were handed in. */
        public List<ContactSolve.Body> bodies() {
            return bodies;
        }

        /** The contacts of this island, in the order they were handed in. */
        public List<ContactSolve.Contact> contacts() {
            return contacts;
        }

        /** Its heaviest body's mass over its lightest's: one for an island of one body. */
        public double massRatio() {
            double heaviest = 0.0D;
            double lightest = Double.POSITIVE_INFINITY;
            for (ContactSolve.Body b : bodies) {
                heaviest = Math.max(heaviest, b.mass());
                lightest = Math.min(lightest, b.mass());
            }
            return heaviest / lightest;
        }

        /**
         * Solves every contact of the island at once ({@link ContactSolve#solve}), with the passes its mass ratio
         * needs ({@link ContactSolve#passCeiling}) and stopping once a pass changes nothing a player could see;
         * answers how many passes ran.
         */
        public int solve(double dt, double restitutionThreshold, double restitution, double kineticFriction) {
            return ContactSolve.solve(contacts, dt, restitutionThreshold, restitution, kineticFriction,
                    ContactSolve.passCeiling(massRatio()), true);
        }
    }

    /**
     * The islands of a step: {@code bodies} grouped by the {@code contacts} that join two of them — every contact
     * already bound to its bodies ({@link ContactSolve.Contact#between}) — each contact filed with its island. A body no contact names makes no
     * island — it has nothing to solve. Islands come in the order of their first body in {@code bodies}.
     */
    public static List<Island> of(List<ContactSolve.Body> bodies, List<ContactSolve.Contact> contacts) {
        Map<ContactSolve.Body, Integer> index = new IdentityHashMap<>();
        for (int i = 0; i < bodies.size(); i++) {
            index.put(bodies.get(i), i);
        }
        int[] parent = new int[bodies.size()];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }
        for (ContactSolve.Contact c : contacts) {
            int self = indexOf(index, c.self());
            // Terrain is not a body: a contact with it joins its hull to nothing but itself.
            int other = c.other() == null ? self : indexOf(index, c.other());
            join(parent, self, other);
        }
        Map<Integer, Island> byRoot = new java.util.LinkedHashMap<>();
        for (ContactSolve.Contact c : contacts) {
            byRoot.computeIfAbsent(root(parent, indexOf(index, c.self())), r -> new Island()).contacts.add(c);
        }
        for (int i = 0; i < bodies.size(); i++) {
            Island island = byRoot.get(root(parent, i));
            if (island != null) {
                island.bodies.add(bodies.get(i));
            }
        }
        List<Island> out = new ArrayList<>(byRoot.values());
        out.sort((a, b) -> Integer.compare(index.get(a.bodies.get(0)), index.get(b.bodies.get(0))));
        return out;
    }

    private static int indexOf(Map<ContactSolve.Body, Integer> index, ContactSolve.Body body) {
        Integer i = index.get(body);
        if (i == null) {
            throw new IllegalArgumentException("a contact names a body that is not among the step's bodies");
        }
        return i;
    }

    private static int root(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static void join(int[] parent, int a, int b) {
        int ra = root(parent, a);
        int rb = root(parent, b);
        if (ra != rb) {
            parent[Math.max(ra, rb)] = Math.min(ra, rb);
        }
    }
}
