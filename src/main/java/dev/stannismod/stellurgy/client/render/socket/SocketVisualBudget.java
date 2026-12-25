package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Full assembled pilot triangle budget and template footprint checks from OBJ and JSON text. */
public final class SocketVisualBudget {

    private SocketVisualBudget() {
    }

    /** Fan triangulation triangle count (n - 2 per f face) across all groups of a chassis OBJ text. */
    public static int chassisTriangles(String chassisObjText) {
        if (chassisObjText == null) {
            throw new IllegalArgumentException("chassisObjText: must be non-null");
        }
        int triangles = 0;
        String[] lines = chassisObjText.split("\\r?\\n");
        for (String line : lines) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("#")) {
                continue;
            }
            String[] tokens = s.split("\\s+");
            if ("f".equals(tokens[0]) && tokens.length >= 4) {
                triangles += tokens.length - 3;
            }
        }
        return triangles;
    }

    public static int worstCaseAssemblyTriangles(String chassisObjText, MachineVisualSpec spec,
                                                 List<PartDescriptor> parts) {
        if (spec == null) {
            throw new IllegalArgumentException("spec: must be non-null");
        }
        if (parts == null) {
            throw new IllegalArgumentException("parts: must be non-null");
        }
        int total = chassisTriangles(chassisObjText);
        for (SocketSpec socket : spec.getSockets()) {
            int bestForSocket = 0;
            for (PartDescriptor d : parts) {
                if ("motor".equals(d.getRole())
                        && socket.getAcceptsVisualRoles().contains(d.getRole())
                        && d.getSizeClass() == socket.getSizeClass()) {
                    bestForSocket = Math.max(bestForSocket, d.getExpectedTriangles());
                }
            }
            total += bestForSocket;
        }
        return total;
    }

    public static List<String> budgetProblems(String chassisObjText, MachineVisualSpec spec,
                                              List<PartDescriptor> parts, int width, int height, int depth) {
        List<String> problems = new ArrayList<String>();
        int total = worstCaseAssemblyTriangles(chassisObjText, spec, parts);
        if (total > 1600) {
            problems.add("budget: worst-case assembly " + total + " triangles exceeds 1600 cap");
        }
        int maxDim = Math.max(width, Math.max(height, depth));
        if (maxDim > 8) {
            problems.add("budget: template max dimension " + maxDim + " exceeds 8 blocks");
        }
        return Collections.unmodifiableList(problems);
    }
}
