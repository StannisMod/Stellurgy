package dev.stannismod.stellurgy.client.render.socket;

import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.util.Vector3F;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Pure validator binding declared socket specs to supplied template cells and host transform. */
public final class SocketSpecValidator {

    private SocketSpecValidator() {
    }

    public static String cellKey(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    public static List<String> validate(MachineVisualSpec spec, TemplateFacts facts, EnumFacing front,
                                        double yawDeg) {
        if (spec == null) {
            throw new IllegalArgumentException("spec: must be non-null");
        }
        if (facts == null) {
            throw new IllegalArgumentException("facts: must be non-null");
        }
        if (front == null) {
            throw new IllegalArgumentException("front: must be non-null");
        }
        List<String> problems = new ArrayList<String>();
        int w = facts.getWidth();
        int h = facts.getHeight();
        int d = facts.getDepth();
        int[] oc = facts.getControllerCell();
        List<SocketSpec> sockets = spec.getSockets();

        if (front.getAxis() == EnumFacing.Axis.Y) {
            problems.add("front: must be horizontal for socket envelope checks");
        }
        double effectiveYaw = yawDeg;
        if (Double.isNaN(yawDeg) || Double.isInfinite(yawDeg)) {
            problems.add("yaw: yawDeg must be finite");
            effectiveYaw = 0.0D;
        }

        if (sockets.isEmpty()) {
            problems.add("sockets: empty socket list");
        }

        Map<String, Integer> idCounts = new HashMap<String, Integer>();
        Map<String, Integer> cellCounts = new HashMap<String, Integer>();
        for (SocketSpec s : sockets) {
            String id = s.getId();
            Integer ic = idCounts.get(id);
            idCounts.put(id, ic == null ? 1 : ic + 1);
            int[] c = s.getCell();
            String ck = cellKey(c[0], c[1], c[2]);
            Integer cc = cellCounts.get(ck);
            cellCounts.put(ck, cc == null ? 1 : cc + 1);
        }

        Set<String> duplicateIdsReported = new HashSet<String>();
        for (SocketSpec s : sockets) {
            String id = s.getId();
            if (idCounts.get(id) != null && idCounts.get(id).intValue() > 1
                    && duplicateIdsReported.add(id)) {
                problems.add(id + ": duplicate socket id");
            }
            int[] c = s.getCell();
            String ck = cellKey(c[0], c[1], c[2]);
            if (cellCounts.get(ck) != null && cellCounts.get(ck).intValue() > 1) {
                problems.add(id + ": duplicate cell " + ck);
            }
        }

        boolean ocInBounds = oc[0] >= 0 && oc[0] < w && oc[1] >= 0 && oc[1] < h && oc[2] >= 0 && oc[2] < d;
        if (!ocInBounds) {
            if (sockets.isEmpty()) {
                problems.add("sockets: controllerCell outside template dims");
            } else {
                for (SocketSpec s : sockets) {
                    problems.add(s.getId() + ": controllerCell outside template dims");
                }
            }
        }

        double[] t0 = facts.getT0();
        double[] t1 = facts.getT1();
        Map<String, List<String>> rolesByCell = facts.getAllowableRolesByCell();
        Vector3F<Integer> offset = new Vector3F<Integer>(oc[0], oc[1], oc[2]);
        double[] zeroOrigin = new double[]{0.0D, 0.0D, 0.0D};

        for (SocketSpec s : sockets) {
            String id = s.getId();
            int[] c = s.getCell();
            boolean inBounds = c[0] >= 0 && c[0] < w && c[1] >= 0 && c[1] < h && c[2] >= 0 && c[2] < d;
            if (!inBounds) {
                problems.add(id + ": cell outside template bounds");
            }
            if (c[0] == oc[0] && c[1] == oc[1] && c[2] == oc[2]) {
                problems.add(id + ": cell equals controllerCell (offset)");
            }

            if (s.getSizeClass() == SizeClass.CELL && s.getAcceptsVisualRoles().contains("motor")) {
                List<String> allowed = rolesByCell.get(cellKey(c[0], c[1], c[2]));
                if (allowed == null || !allowed.contains("motor")) {
                    problems.add(id + ": cell allowance lacks motor role");
                }
            }

            BlockPos cellMin = TileMultiBlock.structureCellPosition(new BlockPos(0, 0, 0),
                    c[0], c[1], c[2], offset, front);
            double[] modelMin = new double[]{Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
            double[] modelMax = new double[]{Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (int dx = 0; dx <= 1; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = 0; dz <= 1; dz++) {
                        double[] worldCorner = new double[]{
                                cellMin.getX() + dx - t0[0],
                                cellMin.getY() + dy - t0[1],
                                cellMin.getZ() + dz - t0[2]
                        };
                        double[] rotated = SocketSpec.rotateY(-effectiveYaw, worldCorner);
                        for (int axis = 0; axis < 3; axis++) {
                            double p = rotated[axis] - t1[axis];
                            if (p < modelMin[axis]) {
                                modelMin[axis] = p;
                            }
                            if (p > modelMax[axis]) {
                                modelMax[axis] = p;
                            }
                        }
                    }
                }
            }

            double[] envMin = s.getEnvelopeMin();
            double[] envMax = s.getEnvelopeMax();
            boolean envelopeFits = true;
            for (int ex = 0; ex < 2; ex++) {
                for (int ey = 0; ey < 2; ey++) {
                    for (int ez = 0; ez < 2; ez++) {
                        double px = ex == 0 ? envMin[0] : envMax[0];
                        double py = ey == 0 ? envMin[1] : envMax[1];
                        double pz = ez == 0 ? envMin[2] : envMax[2];
                        double[] m = s.mapLocal(px, py, pz);
                        for (int axis = 0; axis < 3; axis++) {
                            if (m[axis] < modelMin[axis] - 1.0e-6D
                                    || m[axis] > modelMax[axis] + 1.0e-6D) {
                                envelopeFits = false;
                            }
                        }
                    }
                }
            }
            if (!envelopeFits) {
                problems.add(id + ": envelope corner outside model-local cell box");
            }
        }
        return Collections.unmodifiableList(problems);
    }
}
