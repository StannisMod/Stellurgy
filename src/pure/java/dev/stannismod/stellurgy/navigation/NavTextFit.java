package dev.stannismod.stellurgy.navigation;

import java.util.function.ToIntFunction;

/**
 * Trim a string to a pixel width by cutting whole code points from the end and marking the cut
 * with an ellipsis — the one text law every fixed-width panel line of the navigation console goes
 * through before it is drawn.
 *
 * <p>Code-point safety is not decoration here: a name cut mid-surrogate-pair would render as two
 * replacement boxes, which reads as a broken font rather than a long name. The trim walks
 * {@link String#offsetByCodePoints}, so a supplementary character is removed as a unit.</p>
 */
public final class NavTextFit {

    /** The cut marker. A single character, so it never itself gets split. */
    private static final String ELLIPSIS = "…";

    private NavTextFit() {
    }

    /**
     * {@code text} narrowed to at most {@code maxWidth} pixels under {@code widthOf}: unchanged
     * when it already fits, {@code ""} when empty or {@code null}, and otherwise the longest
     * code-point prefix whose width plus the ellipsis still fits, with the ellipsis appended.
     * When the ellipsis alone is wider than {@code maxWidth} no marked truncation can honour the
     * width at all, so the answer is the empty string — a box that narrow cannot even carry the
     * marker.
     */
    public static String fitToWidth(String text, int maxWidth, ToIntFunction<String> widthOf) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (widthOf.applyAsInt(text) <= maxWidth) {
            return text;
        }
        int ellipsisW = widthOf.applyAsInt(ELLIPSIS);
        if (ellipsisW > maxWidth) {
            return "";
        }
        int codePoints = text.codePointCount(0, text.length());
        int keep = codePoints;
        while (keep > 0) {
            int end = text.offsetByCodePoints(0, keep);
            String candidate = text.substring(0, end);
            if (widthOf.applyAsInt(candidate) + ellipsisW <= maxWidth) {
                return candidate + ELLIPSIS;
            }
            keep--;
        }
        // The empty prefix plus the marker is the narrowest marked form; the guard above already
        // established the marker itself fits.
        return ELLIPSIS;
    }
}
