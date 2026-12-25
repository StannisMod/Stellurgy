package dev.stannismod.stellurgy.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Name search over a memory crystal's entries, and the find button's cycle over the matches.
 *
 * <p>Both halves are pure so the screen holds no search logic: matching is a case-folded substring
 * test on the recorded display name (the search hint says names, and a coordinate string is not a
 * name), and cycling is a cursor over the ascending match list that wraps and resets when the
 * query or the match set changes. Case folding is pinned to {@link Locale#ROOT} — the default
 * locale's {@code i} would fold differently in Turkish and silently change what a pilot finds.</p>
 */
public final class NavSearch {

    private NavSearch() {
    }

    /**
     * The crystal indices whose recorded name contains the query, case-folded with
     * {@link Locale#ROOT}, in ascending order. A {@code null} or blank query matches nothing — an
     * empty search field is not a request to select everything.
     */
    public static List<Integer> match(List<CrystalEntry> entries, String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty() || entries == null) {
            return Collections.emptyList();
        }
        List<Integer> out = new ArrayList<Integer>();
        for (int i = 0; i < entries.size(); i++) {
            String name = entries.get(i).name();
            if (name != null && name.toLowerCase(Locale.ROOT).contains(q)) {
                out.add(i);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Advance the find cycle: when the query and the match list are the ones the cursor already
     * stands in, the cursor moves to the next match and wraps; otherwise this is a new search and
     * the cursor starts at the first match. The result carries the match list and query the cursor
     * now belongs to, so the screen stores one object instead of three fields that can drift
     * apart; {@link CycleResult#selectedIndex} says in one field whether anything is selected at
     * all.
     */
    public static CycleResult nextMatch(List<Integer> currentMatches, String normalizedQuery,
                                        String previousQuery, List<Integer> previousMatches,
                                        int previousPos) {
        List<Integer> matches = currentMatches == null
                ? Collections.<Integer>emptyList()
                : Collections.unmodifiableList(new ArrayList<Integer>(currentMatches));
        int pos = 0;
        if (!matches.isEmpty()
                && previousQuery != null
                && previousQuery.equals(normalizedQuery)
                && previousMatches != null
                && previousMatches.equals(matches)) {
            pos = (previousPos + 1) % matches.size();
        }
        return new CycleResult(matches, normalizedQuery, pos);
    }

    /** The find cycle's state after one press: the matches, the query they answer, the cursor. */
    public static final class CycleResult {
        /** The match list this cursor walks, ascending and unmodifiable. */
        public final List<Integer> matches;
        /** The trimmed, case-folded query the matches answer. */
        public final String query;
        /** The zero-based cursor; the display's "1 of N" numbers it as {@code pos + 1}. */
        public final int pos;
        /**
         * The crystal entry the cursor selects, or {@code -1} when there is no match. Carried
         * explicitly so a no-match result cannot be misread as "selected match 0" by a caller
         * that looks at {@link #pos} alone: on no-match the selection must stay untouched, and
         * {@code -1} says so in one field.
         */
        public final int selectedIndex;

        CycleResult(List<Integer> matches, String query, int pos) {
            this.matches = matches;
            this.query = query;
            this.pos = pos;
            this.selectedIndex = matches.isEmpty() ? -1 : matches.get(pos);
        }
    }
}
