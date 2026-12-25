package dev.stannismod.stellurgy.navigation;

import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.universe.SystemBodyKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Cluster the star map's pins: entries whose projected points fall within a merge radius of a
 * cluster's anchor join it, and each cluster is labelled at the entry that best names it.
 *
 * <p>The map is read through labels, and a dense patch of sky would otherwise stack ten pins and
 * ten labels on the same pixels. Clustering keeps the pin universe complete — every entry is in
 * exactly one cluster, and a hit on a cluster resolves to a real entry — while giving the label
 * one place to stand. The anchor is the cluster's <b>current</b> representative point: joining is
 * tested against it as it is now, and a primary star (or a rogue planet) that joins later takes
 * over the label and the anchor, because a cluster of orbiting companions is named by its sun,
 * not by whichever member happened to arrive first.</p>
 *
 * <p>Only clusters whose anchor lies inside the plot rectangle are drawn, placed or hit-tested;
 * the rest still exist, so a pan that brings them back in needs no re-clustering. The merge
 * radius is six pixels and the hit radius eight: a neighbour closer than the hit radius but
 * beyond the merge radius stays its own cluster, and a release between them picks the nearer
 * anchor, not the bigger cluster.</p>
 */
public final class NavMapClusters {

    private NavMapClusters() {
    }

    /** How a cluster asks the screen where an entry's coordinate projects to. */
    public interface PointProjector {
        double[] project(GalacticCoord coord);
    }

    /**
     * One cluster: its anchor point on the canvas, its member entry indices in ascending crystal
     * order, the entry index its label names, and whether the anchor lies inside the plot
     * rectangle ({@code 0 <= x < 388} and {@code 0 <= y < 197}, canvas-local). Immutable.
     */
    public static final class Cluster {
        public final double anchorMapX;
        public final double anchorMapY;
        public final List<Integer> members;
        public final int labelEntryIndex;
        public final boolean insidePlot;

        Cluster(double anchorMapX, double anchorMapY, List<Integer> members,
                int labelEntryIndex, boolean insidePlot) {
            this.anchorMapX = anchorMapX;
            this.anchorMapY = anchorMapY;
            this.members = members;
            this.labelEntryIndex = labelEntryIndex;
            this.insidePlot = insidePlot;
        }
    }

    /**
     * Build the clusters over {@code entries} in crystal order: each entry joins the first cluster
     * (in creation order) whose current anchor is within a squared distance of {@code 36.0}
     * (six pixels), else founds a new one. On a join, a primary-star entry ({@code STAR} or
     * {@code ROGUE_PLANET} naming no body) takes the label and the anchor from a non-primary
     * holder. Returns an unmodifiable list of immutable clusters in creation order.
     */
    public static List<Cluster> build(List<CrystalEntry> entries, PointProjector projector) {
        List<double[]> anchors = new ArrayList<double[]>();
        List<List<Integer>> memberLists = new ArrayList<List<Integer>>();
        List<Integer> labelIndices = new ArrayList<Integer>();
        if (entries != null) {
            for (int crystalIndex = 0; crystalIndex < entries.size(); crystalIndex++) {
                CrystalEntry entry = entries.get(crystalIndex);
                double[] point = projector.project(entry.coord());
                double px = point[0];
                double py = point[1];
                int joined = -1;
                for (int c = 0; c < anchors.size(); c++) {
                    double dx = px - anchors.get(c)[0];
                    double dy = py - anchors.get(c)[1];
                    double distSq = dx * dx + dy * dy;
                    if (distSq <= 36.0) {
                        joined = c;
                        break;
                    }
                }
                if (joined < 0) {
                    anchors.add(new double[] {px, py});
                    List<Integer> members = new ArrayList<Integer>();
                    members.add(crystalIndex);
                    memberLists.add(members);
                    labelIndices.add(crystalIndex);
                    continue;
                }
                memberLists.get(joined).add(crystalIndex);
                if (isPrimaryStar(entry) && !isPrimaryStar(entries.get(labelIndices.get(joined)))) {
                    anchors.set(joined, new double[] {px, py});
                    labelIndices.set(joined, crystalIndex);
                }
            }
        }
        List<Cluster> out = new ArrayList<Cluster>(anchors.size());
        for (int c = 0; c < anchors.size(); c++) {
            double ax = anchors.get(c)[0];
            double ay = anchors.get(c)[1];
            out.add(new Cluster(ax, ay,
                    Collections.unmodifiableList(new ArrayList<Integer>(memberLists.get(c))),
                    labelIndices.get(c),
                    ax >= 0.0 && ax < 388.0 && ay >= 0.0 && ay < 197.0));
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * The cluster a release at {@code (mxLocal, myLocal)} hits: the inside-plot cluster whose
     * anchor is nearest within a squared distance of {@code 64.0} (eight pixels), the earlier
     * cluster winning an exact tie; {@code null} when nothing is hit.
     */
    public static Cluster hitClusterAt(List<Cluster> clusters, double mxLocal, double myLocal) {
        if (clusters == null) {
            return null;
        }
        Cluster best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (Cluster cluster : clusters) {
            if (!cluster.insidePlot) {
                continue;
            }
            double dx = mxLocal - cluster.anchorMapX;
            double dy = myLocal - cluster.anchorMapY;
            double distSq = dx * dx + dy * dy;
            if (distSq <= 64.0 && distSq < bestDistSq) {
                bestDistSq = distSq;
                best = cluster;
            }
        }
        return best;
    }

    /**
     * The text a cluster's label shows: its label entry's name, or the entry's cell key when the
     * name is empty — a hand-noted coordinate still deserves a label a pilot can read.
     */
    public static String labelTextFor(Cluster cluster, List<CrystalEntry> entries) {
        CrystalEntry labelEntry = entries.get(cluster.labelEntryIndex);
        String name = labelEntry.name();
        return name == null || name.isEmpty() ? labelEntry.coord().cellKey() : name;
    }

    /** Whether {@code entry} is a cluster's naming kind: a star or a rogue planet, no body named. */
    private static boolean isPrimaryStar(CrystalEntry entry) {
        return !entry.namesBody()
                && (entry.kind() == SystemBodyKind.STAR || entry.kind() == SystemBodyKind.ROGUE_PLANET);
    }
}
