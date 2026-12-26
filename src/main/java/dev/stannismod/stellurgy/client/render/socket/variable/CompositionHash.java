package dev.stannismod.stellurgy.client.render.socket.variable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Canonical ordering and deterministic 64-bit hash of a member cell list. Canonical order is
 * lexicographic by (dx, dy, dz, registryId, variant); two cells at the same offset are refused rather
 * than silently merged so a duplicate never shrinks a build's hash input.
 */
public final class CompositionHash {

    private static final long FNV_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    private CompositionHash() {
    }

    /**
     * Sorted, unmodifiable defensive copy. Throws IllegalArgumentException on null input, null element
     * or two cells occupying the same relative position.
     */
    public static List<CompositionMemberCell> canonical(List<CompositionMemberCell> cells) {
        if (cells == null) {
            throw new IllegalArgumentException("cells: must be non-null");
        }
        List<CompositionMemberCell> copy = new ArrayList<CompositionMemberCell>(cells.size());
        for (CompositionMemberCell c : cells) {
            if (c == null) {
                throw new IllegalArgumentException("cells: elements must be non-null");
            }
            copy.add(c);
        }
        Collections.sort(copy);
        for (int i = 1; i < copy.size(); i++) {
            if (copy.get(i - 1).samePosition(copy.get(i))) {
                throw new IllegalArgumentException("duplicate member cell position "
                        + copy.get(i).positionKey());
            }
        }
        return Collections.unmodifiableList(copy);
    }

    /** Deterministic FNV-1a 64-bit hash over canonical UTF-8 framing of already sorted cells. */
    public static long hashOfCanonical(List<CompositionMemberCell> canonicalCells) {
        if (canonicalCells == null) {
            throw new IllegalArgumentException("canonicalCells: must be non-null");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("vc1\n");
        for (CompositionMemberCell c : canonicalCells) {
            if (c == null) {
                throw new IllegalArgumentException("canonicalCells: elements must be non-null");
            }
            sb.append(c.getDx()).append(',').append(c.getDy()).append(',').append(c.getDz()).append(';');
            appendFramed(sb, c.getRegistryId());
            appendFramed(sb, c.getVariant());
            sb.append('\n');
        }
        byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        long h = FNV_OFFSET_BASIS;
        for (byte b : bytes) {
            h ^= (b & 0xFFL);
            h *= FNV_PRIME;
        }
        return h;
    }

    public static long hash(List<CompositionMemberCell> cells) {
        return hashOfCanonical(canonical(cells));
    }

    private static void appendFramed(StringBuilder sb, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        sb.append(bytes.length).append(':').append(value).append(';');
    }
}
