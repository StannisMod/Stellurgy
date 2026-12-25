package dev.stannismod.stellurgy.navigation;

import java.util.OptionalInt;

/**
 * The one mapping from a navigation-console button tag to the wire id its click sends — the single
 * place the two numbering families are told apart.
 *
 * <p>Button tags and wire ids are two independent numbering spaces that happen to overlap, and the
 * overlap is a trap: tag {@code 6} is the sky-labels toggle while wire {@code 6} is arm/disarm, and
 * tag {@code 25} (Set target) sends wire {@code 3} (pick). A screen that mapped tags to wires by
 * equality would arm the drive when the pilot toggled labels. Every button the screen dispatches
 * goes through {@link #wireIdForButtonTag(int)}, so the table is the whole truth of which clicks
 * reach the machine.</p>
 *
 * <p>Local-only buttons ({@code 20}–{@code 24}: chart, system, ship view, projection plane, find)
 * change screen state and send nothing; they answer {@link OptionalInt#empty()} here, and the
 * screen never builds a packet for them. The inspect wire id ({@link #inspectWireId()}) is carried
 * by clicks the <i>map</i> decides rather than a button, and is deliberately outside the table so
 * no button tag can ever collide with it.</p>
 */
public final class NavWireMap {

    private NavWireMap() {
    }

    /**
     * The wire id a button with this tag sends, or {@link OptionalInt#empty()} for a local-only
     * button (tags {@code 20}–{@code 24}) or an unknown tag.
     */
    public static OptionalInt wireIdForButtonTag(int tag) {
        switch (tag) {
            case 0: return OptionalInt.of(0);
            case 1: return OptionalInt.of(1);
            case 2: return OptionalInt.of(2);
            case 3: return OptionalInt.of(4);
            case 4: return OptionalInt.of(5);
            case 5: return OptionalInt.of(6);
            case 6: return OptionalInt.of(7);
            case 25: return OptionalInt.of(3);
            case 20: return OptionalInt.empty();
            case 21: return OptionalInt.empty();
            case 22: return OptionalInt.empty();
            case 23: return OptionalInt.empty();
            case 24: return OptionalInt.empty();
            default: return OptionalInt.empty();
        }
    }

    /**
     * The wire id of the inspect command. It is a constant of the machine's command set, not a
     * button mapping: a map click decides to send it, no button does, and it is distinct from
     * every wire id {@link #wireIdForButtonTag(int)} can return.
     */
    public static int inspectWireId() {
        return 8;
    }
}
