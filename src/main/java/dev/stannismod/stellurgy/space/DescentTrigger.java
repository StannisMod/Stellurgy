package dev.stannismod.stellurgy.space;

/**
 * The tier-2 <b>descent trigger</b> law: WHEN a crossing fires and WHICH body it names. Pure
 * statics with no world, no controller state and no seam — the surface whose crossing is the
 * event is {@link DescentShell}, and the state machine that ACTS on a fired trigger (guard,
 * resolve, latch, capture, cut) is {@link DescentController}. Callable from either side, like
 * the shell law it reads.
 */
public final class DescentTrigger {

    private DescentTrigger() {
    }

    /**
     * Pure trigger predicate for the flight computer's proximity check: descent fires from a
     * space-subsystem (slot) world — the INVERSE of {@code shouldTriggerEntry} — once the ship has
     * closed within the descent radius of a body.
     *
     * <p><b>It does not ask who is at the controls, and it must not.</b> Crossing this radius IS
     * entering the body's atmosphere: a physical event at a physical surface, which does not check
     * whether a player is holding a key. This predicate carried a {@code pilotPresent} conjunct
     * until 2026-08-11 that every production call site passed as a literal {@code true} — so it
     * evaluated nothing here while the real gate sat at the call site, and what that gate excluded
     * was a ship under retained autopilot cruise: the one flight mode with nobody watching, flying
     * to a boundary it was then forbidden to cross.</p>
     */
    public static boolean shouldTriggerDescent(boolean isSpaceSubsystemWorld,
                                               double shipDistanceToBody, long radiusBlocks) {
        return isSpaceSubsystemWorld && shipDistanceToBody <= radiusBlocks;
    }

    /**
     * Which body a craft at {@code craftAt} has crossed the descent shell of
     * ({@link DescentShell#radiusAround}), at {@code tick} — the NEAREST one, or {@code null} if none.
     *
     * <p><b>Both positions are ABSOLUTE, evaluated at the same tick, and that is the whole point of
     * this method.</b> The proximity check used to read an in-cell delta and filter the candidates
     * to the craft's own cell, which is exact only while both endpoints share a frame. It stopped
     * being so the day a moon got a cell of its own: the moon was never in the craft's cell, the
     * candidate list never held one, and flying to a moon did nothing at all — no descent, no
     * refusal, and no line in the log, because the check that would have said something is the one
     * that could no longer see the body.</p>
     *
     * <p>An absolute reading takes each endpoint through its own frame's origin at the tick, so it
     * is correct across cells and identical to the in-cell delta within one. It costs the
     * ephemeris evaluations the old reading skipped by assuming one frame.</p>
     *
     * <p><b>What this does NOT do is decide MEMBERSHIP.</b> A craft belongs to the innermost sphere
     * of influence containing it, and that rule is unimplemented; this is a proximity test over
     * whatever candidates it is handed, which is exactly what it was before. It restores the trigger
     * without pretending to answer the larger question.</p>
     *
     * <p>Nearest rather than first: a craft can be inside two shells at once — a close moon and its
     * planet, when the craft is between them — and "whichever the list happened to hold first" is
     * a landing site chosen by iteration order.</p>
     *
     * @param candidates bodies a ship could land on; nulls and non-landable kinds are skipped
     */
    public static dev.stannismod.stellurgy.universe.SystemBody nearestDescentTarget(
            java.util.List<dev.stannismod.stellurgy.universe.SystemBody> candidates,
            AbsolutePos craftAt, long tick) {
        if (candidates == null || craftAt == null) {
            return null;
        }
        dev.stannismod.stellurgy.universe.SystemBody nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (dev.stannismod.stellurgy.universe.SystemBody body : candidates) {
            if (body == null || !body.kind().canDescend()) {
                continue;
            }
            double distance = craftAt.distanceTo(body.absoluteAt(tick));
            // Each body's OWN shell: crossing it is entering that body's atmosphere, so a planet and
            // its moon are approached at different ranges.
            if (!shouldTriggerDescent(true, distance, DescentShell.radiusAround(body))
                    || distance >= nearestDistance) {
                continue;
            }
            nearest = body;
            nearestDistance = distance;
        }
        return nearest;
    }
}
