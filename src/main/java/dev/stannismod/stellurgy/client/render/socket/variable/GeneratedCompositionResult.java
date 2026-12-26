package dev.stannismod.stellurgy.client.render.socket.variable;

/**
 * Whole-revision outcome of variable composition generation: either ok with a complete non-null
 * GeneratedComposition and reasonCode "OK", or failed with null composition, a named reasonCode and a
 * summary naming what failed (never a partial model and never a silent truncation).
 */
public final class GeneratedCompositionResult {

    private final boolean ok;
    private final String reasonCode;
    private final String summary;
    private final GeneratedComposition composition;

    private GeneratedCompositionResult(boolean ok, String reasonCode, String summary,
                                       GeneratedComposition composition) {
        if (reasonCode == null || reasonCode.trim().isEmpty()) {
            throw new IllegalArgumentException("reasonCode must be non-blank");
        }
        if (summary == null || summary.trim().isEmpty()) {
            throw new IllegalArgumentException("summary must be non-blank");
        }
        this.ok = ok;
        this.reasonCode = reasonCode;
        this.summary = summary;
        this.composition = composition;
    }

    public static GeneratedCompositionResult success(GeneratedComposition composition) {
        if (composition == null) {
            throw new IllegalArgumentException("composition must be non-null");
        }
        return new GeneratedCompositionResult(true, "OK",
                "Generated " + composition.getFamily() + " revision " + composition.getRevision()
                        + " with " + composition.getBudget().getTotalTriangles() + " triangles",
                composition);
    }

    public static GeneratedCompositionResult failure(String reasonCode, String summary) {
        return new GeneratedCompositionResult(false, reasonCode, summary, null);
    }

    public boolean isOk() { return ok; }
    public String getReasonCode() { return reasonCode; }
    public String getSummary() { return summary; }
    public GeneratedComposition getComposition() { return composition; }
}
