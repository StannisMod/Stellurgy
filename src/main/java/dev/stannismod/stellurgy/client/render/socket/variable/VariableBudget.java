package dev.stannismod.stellurgy.client.render.socket.variable;

import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;

import java.util.List;
import java.util.TreeMap;

/**
 * Pure F5 polygon budget law for a rendered variable composition.
 *
 * <p>Per unique authored detail fragment: expectedTriangles in 1..320. Per rendered revision:
 * chassis + generated runs + EVERY visible detail instance counted once (instances are never dropped
 * or merged away to fit). Largest bounding dimension <= 8 blocks selects the 1600 standard cap,
 * above 8 selects the 3200 monumental cap. No variable composition claims the space-elevator's
 * extreme-aspect exemption. Component subtotals are reported inside the total, never added on top.
 */
public final class VariableBudget {

    public static final int FRAGMENT_CAP = 320;
    public static final int STANDARD_CAP = 1600;
    public static final int MONUMENTAL_CAP = 3200;
    public static final int STANDARD_MAX_DIM_BLOCKS = 8;

    /** Immutable verdict; failure verdicts still carry the full un-truncated measured sums. */
    public static final class Verdict {
        private final boolean ok;
        private final String reasonCode;
        private final String message;
        private final int chassisTriangles;
        private final int runTriangles;
        private final int detailTriangles;
        private final int totalTriangles;
        private final int appliedCap;
        private final int maxDimensionBlocks;
        private final TreeMap<String, Integer> uniqueTrianglesByModel;
        private final TreeMap<String, Integer> instanceCounts;

        private Verdict(boolean ok, String reasonCode, String message, int chassisTriangles,
                        int runTriangles, int detailTriangles, int totalTriangles, int appliedCap,
                        int maxDimensionBlocks, TreeMap<String, Integer> uniqueTrianglesByModel,
                        TreeMap<String, Integer> instanceCounts) {
            this.ok = ok;
            this.reasonCode = reasonCode;
            this.message = message;
            this.chassisTriangles = chassisTriangles;
            this.runTriangles = runTriangles;
            this.detailTriangles = detailTriangles;
            this.totalTriangles = totalTriangles;
            this.appliedCap = appliedCap;
            this.maxDimensionBlocks = maxDimensionBlocks;
            this.uniqueTrianglesByModel = new TreeMap<String, Integer>(uniqueTrianglesByModel);
            this.instanceCounts = new TreeMap<String, Integer>(instanceCounts);
        }

        public boolean isOk() { return ok; }
        public String getReasonCode() { return reasonCode; }
        public String getMessage() { return message; }
        public int getChassisTriangles() { return chassisTriangles; }
        public int getRunTriangles() { return runTriangles; }
        public int getDetailTriangles() { return detailTriangles; }
        public int getTotalTriangles() { return totalTriangles; }
        public int getAppliedCap() { return appliedCap; }
        public int getMaxDimensionBlocks() { return maxDimensionBlocks; }
        public int getUniquePartCount() { return uniqueTrianglesByModel.size(); }
        public int getTotalInstanceCount() {
            int sum = 0;
            for (Integer v : instanceCounts.values()) {
                sum += v.intValue();
            }
            return sum;
        }
        public TreeMap<String, Integer> getUniqueTrianglesByModel() {
            return new TreeMap<String, Integer>(uniqueTrianglesByModel);
        }
        public TreeMap<String, Integer> getInstanceCounts() {
            return new TreeMap<String, Integer>(instanceCounts);
        }
    }

    private VariableBudget() {
    }

    public static int applicableCap(int maxDimensionBlocks) {
        if (maxDimensionBlocks < 1) {
            throw new IllegalArgumentException("maxDimensionBlocks: must be >= 1");
        }
        return maxDimensionBlocks <= STANDARD_MAX_DIM_BLOCKS ? STANDARD_CAP : MONUMENTAL_CAP;
    }

    public static Verdict evaluate(String compositionId, int chassisTriangles, int runTriangles,
                                   int maxDimensionBlocks, List<SocketPartOutcome> detailInstances) {
        if (compositionId == null || compositionId.trim().isEmpty()) {
            throw new IllegalArgumentException("compositionId: must be non-blank");
        }
        if (chassisTriangles < 0 || runTriangles < 0) {
            throw new IllegalArgumentException("subtotals must be non-negative");
        }
        int appliedCap = applicableCap(maxDimensionBlocks);
        if (detailInstances == null) {
            throw new IllegalArgumentException("detailInstances: must be non-null");
        }

        TreeMap<String, Integer> unique = new TreeMap<String, Integer>();
        TreeMap<String, Integer> counts = new TreeMap<String, Integer>();
        int detailTriangles = 0;
        boolean invalidOutcome = false;
        boolean inconsistentPart = false;
        String fragmentFailureModel = null;
        int fragmentFailureTris = 0;

        for (SocketPartOutcome outcome : detailInstances) {
            if (outcome == null || !outcome.isSuccess() || outcome.getModel() == null) {
                invalidOutcome = true;
                continue;
            }
            String model = outcome.getModel();
            int tris = outcome.getExpectedTriangles();
            detailTriangles += tris;
            Integer prevUnique = unique.get(model);
            if (prevUnique == null) {
                unique.put(model, tris);
            } else if (prevUnique.intValue() != tris) {
                inconsistentPart = true;
            }
            Integer count = counts.get(model);
            counts.put(model, count == null ? 1 : count.intValue() + 1);
            if ((tris <= 0 || tris > FRAGMENT_CAP) && fragmentFailureModel == null) {
                fragmentFailureModel = model;
                fragmentFailureTris = tris;
            }
        }

        int total = chassisTriangles + runTriangles + detailTriangles;
        if (invalidOutcome) {
            return new Verdict(false, "DETAIL_OUTCOME_INVALID",
                    "Composition " + compositionId + " includes an unresolved detail instance; "
                            + "measured total " + total + " of cap " + appliedCap,
                    chassisTriangles, runTriangles, detailTriangles, total, appliedCap,
                    maxDimensionBlocks, unique, counts);
        }
        if (inconsistentPart) {
            return new Verdict(false, "INCONSISTENT_PART_TRIANGLES",
                    "Composition " + compositionId + " reports conflicting triangle counts for one model; "
                            + "measured total " + total + " of cap " + appliedCap,
                    chassisTriangles, runTriangles, detailTriangles, total, appliedCap,
                    maxDimensionBlocks, unique, counts);
        }
        if (fragmentFailureModel != null) {
            return new Verdict(false, "FRAGMENT_BUDGET_EXCEEDED",
                    "Composition " + compositionId + " fragment " + fragmentFailureModel + " has "
                            + fragmentFailureTris + " triangles against fragment cap " + FRAGMENT_CAP,
                    chassisTriangles, runTriangles, detailTriangles, total, appliedCap,
                    maxDimensionBlocks, unique, counts);
        }
        if (total > appliedCap) {
            return new Verdict(false, "ASSEMBLY_BUDGET_EXCEEDED",
                    "Composition " + compositionId + " measured total " + total + " triangles exceeds "
                            + "assembly cap " + appliedCap + " (chassis " + chassisTriangles + ", runs "
                            + runTriangles + ", details " + detailTriangles + ", instances "
                            + detailInstances.size() + ", max dimension " + maxDimensionBlocks + ")",
                    chassisTriangles, runTriangles, detailTriangles, total, appliedCap,
                    maxDimensionBlocks, unique, counts);
        }
        return new Verdict(true, "OK",
                "Composition " + compositionId + " total " + total + " within cap " + appliedCap,
                chassisTriangles, runTriangles, detailTriangles, total, appliedCap,
                maxDimensionBlocks, unique, counts);
    }

}
