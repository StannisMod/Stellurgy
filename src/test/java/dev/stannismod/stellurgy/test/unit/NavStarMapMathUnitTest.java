package dev.stannismod.stellurgy.test.unit;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.navigation.CrystalEntry;
import dev.stannismod.stellurgy.navigation.NavClickLogic;
import dev.stannismod.stellurgy.navigation.NavLabelPlacement;
import dev.stannismod.stellurgy.navigation.NavMapClusters;
import dev.stannismod.stellurgy.navigation.NavMapProjection;
import dev.stannismod.stellurgy.navigation.NavSearch;
import dev.stannismod.stellurgy.navigation.NavTextFit;
import dev.stannismod.stellurgy.space.GalacticCoord;
import dev.stannismod.stellurgy.test.contract.Pins;
import dev.stannismod.stellurgy.test.contract.RedWitness;
import dev.stannismod.stellurgy.universe.InfoTier;
import dev.stannismod.stellurgy.universe.SystemBodyKind;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * The star map's pure mathematics: the projection and its cursor-anchored camera moves, the cluster
 * merge and hit radii, the label placement law, the click-gesture decision, the name search and the
 * code-point-safe text trim. All of it is camera-and-canvas algebra over {@link GalacticCoord}, so
 * every property here is pinned without a Minecraft boot.
 */
public class NavStarMapMathUnitTest {

    /**
     * INV-NVG-17: the projection's planes, centres and the two camera moves. The goldens pin the
     * absolute mapping (which way is up, where the centre is, that the camera stays fractional);
     * the seeded sweep pins the anchor algebra — zoom keeps the grabbed point under the cursor, a
     * drag moves a fixed world point with it — over every plane, both scale modes and any rotation.
     */
    @Test
    @Pins("INV-NVG-17")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#project",
            at = "return new double[] {194.0 + uX * pxPerUnit, 98.0 - uY * pxPerUnit};",
            replacedBy = "return new double[] {194.0 + uX * pxPerUnit, 98.0 + uY * pxPerUnit};",
            fails = "XY plane golden: a point one ly above the camera projects twelve pixels above the centre",
            on = "2026-12-23", verdict = "xy-plane-y-sign-flipped")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#project",
            note = "flipped uZ sign in XZ branch of NavMapProjection.project so south projects upward",
            fails = "java.lang.AssertionError: XZ plane golden: south is down on the canvas expected:<110.0> but was:<86.0>",
            on = "2026-12-25", verdict = "xz-plane-south-up-sign-flipped")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#project",
            note = "flipped uZ sign on the horizontal axis in YZ branch of NavMapProjection.project",
            fails = "java.lang.AssertionError: expected:<206.0> but was:<182.0>",
            on = "2026-12-25", verdict = "yz-plane-x-direction-flipped")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#project",
            note = "changed D3 projection centre x in NavMapProjection.project from 200 to 194",
            fails = "java.lang.AssertionError: D3 at rest sits on its own centre expected:<212.0> but was:<206.0>",
            on = "2026-12-25", verdict = "d3-centre-x-uses-flat-centre")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#centreX",
            note = "returned 194.0 for every plane in NavMapProjection.centreX (dropping the 200 D3 centre)",
            fails = "java.lang.AssertionError: expected:<200.0> but was:<194.0>",
            on = "2026-12-25", verdict = "centre-x-constant-194-for-d3")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#centreY",
            note = "returned 94.0 for every plane in NavMapProjection.centreY (dropping the 98 flat centre)",
            fails = "java.lang.AssertionError: expected:<98.0> but was:<94.0>",
            on = "2026-12-25", verdict = "centre-y-constant-94-for-flat")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#effectiveScale",
            note = "made effectiveScale ignore CHART mode and always return systemPxPerAu",
            fails = "java.lang.AssertionError: expected:<55.0> but was:<700.0>",
            on = "2026-12-25", verdict = "effective-scale-always-system")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#panCameraDelta",
            note = "flipped the sign of dxPx passed to applyInverse in NavMapProjection.panCameraDelta",
            fails = "java.lang.AssertionError: seed 1000: a drag moves a fixed world point with the cursor (x) expected:<202.64344315788856> but was:<226.0626716399481>",
            on = "2026-12-25", verdict = "pan-delta-x-sign-inverted")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#zoomCameraDelta",
            note = "inverted the scale-difference factor f in NavMapProjection.zoomCameraDelta so camera moves away from anchor",
            fails = "java.lang.AssertionError: seed 1000: zooming about the cursor keeps the anchored point under it (x) expected:<214.3530573989183> but was:<412.0527609026847>",
            on = "2026-12-25", verdict = "zoom-delta-factor-inverted")
    public void projectionGoldenCentresAndCursorAnchoredZoom() {
        NavMapProjection.Units units = new NavMapProjection.Units(1000.0, 10.0);
        double scale = 12.0;
        GalacticCoord oneLyUp = GalacticCoord.ofSectorLocal(0L, 1000L, 0L, 0L, 0L, 0L);
        double[] xy = NavMapProjection.project(oneLyUp, 0.25, 0.0, 0.0,
                NavMapProjection.Plane.XY, scale, NavMapProjection.ScaleMode.CHART, units, 0.0, 0.0);
        assertEquals("XY plane golden: a point one ly above the camera projects twelve pixels above the centre",
                98.0 - 12.0, xy[1], 1e-9);
        assertEquals("the camera stays fractional: a quarter-sector offset shows on screen",
                194.0 + (0.0 - 0.25) / 1000.0 * 12.0, xy[0], 1e-9);

        GalacticCoord eastAndSouth = GalacticCoord.ofSectorLocal(1000L, 0L, 1000L, 0L, 0L, 0L);
        double[] xz = NavMapProjection.project(eastAndSouth, 0.0, 0.0, 0.0,
                NavMapProjection.Plane.XZ, scale, NavMapProjection.ScaleMode.CHART, units, 0.0, 0.0);
        assertEquals(194.0 + 12.0, xz[0], 1e-9);
        assertEquals("XZ plane golden: south is down on the canvas", 98.0 + 12.0, xz[1], 1e-9);

        GalacticCoord northAndUp = GalacticCoord.ofSectorLocal(0L, 1000L, 1000L, 0L, 0L, 0L);
        double[] yz = NavMapProjection.project(northAndUp, 0.0, 0.0, 0.0,
                NavMapProjection.Plane.YZ, scale, NavMapProjection.ScaleMode.CHART, units, 0.0, 0.0);
        assertEquals(194.0 + 12.0, yz[0], 1e-9);
        assertEquals("YZ plane golden: up is up on the canvas", 98.0 - 12.0, yz[1], 1e-9);

        GalacticCoord upAndEast = GalacticCoord.ofSectorLocal(1000L, 1000L, 0L, 0L, 0L, 0L);
        double[] d3 = NavMapProjection.project(upAndEast, 0.0, 0.0, 0.0,
                NavMapProjection.Plane.D3, scale, NavMapProjection.ScaleMode.CHART, units, 0.0, 0.0);
        assertEquals("D3 at rest sits on its own centre", 200.0 + 12.0, d3[0], 1e-9);
        assertEquals(94.0 - 12.0, d3[1], 1e-9);

        double yawR = Math.toRadians(30.0);
        double pitchR = Math.toRadians(45.0);
        double expX1 = 1.0 * Math.cos(yawR) - 0.0 * Math.sin(yawR);
        double expYUp = 1.0 * Math.cos(pitchR)
                - (1.0 * Math.sin(yawR) + 0.0 * Math.cos(yawR)) * Math.sin(pitchR);
        double[] d3r = NavMapProjection.project(upAndEast, 0.0, 0.0, 0.0,
                NavMapProjection.Plane.D3, scale, NavMapProjection.ScaleMode.CHART, units, 30.0, 45.0);
        assertEquals("D3 golden at yaw thirty, pitch forty-five, from the rotation's definition",
                200.0 + expX1 * 12.0, d3r[0], 1e-9);
        assertEquals(94.0 - expYUp * 12.0, d3r[1], 1e-9);

        assertEquals(194.0, NavMapProjection.centreX(NavMapProjection.Plane.XZ), 0.0);
        assertEquals(194.0, NavMapProjection.centreX(NavMapProjection.Plane.XY), 0.0);
        assertEquals(200.0, NavMapProjection.centreX(NavMapProjection.Plane.D3), 0.0);
        assertEquals(98.0, NavMapProjection.centreY(NavMapProjection.Plane.YZ), 0.0);
        assertEquals(94.0, NavMapProjection.centreY(NavMapProjection.Plane.D3), 0.0);
        assertEquals(55.0, NavMapProjection.effectiveScale(
                NavMapProjection.ScaleMode.CHART, 55.0, 700.0), 0.0);
        assertEquals(700.0, NavMapProjection.effectiveScale(
                NavMapProjection.ScaleMode.SYSTEM, 55.0, 700.0), 0.0);

        double[] noMove = NavMapProjection.zoomCameraDelta(150.0, 90.0, 12.0, 12.0,
                NavMapProjection.Plane.XY, 0.0, 0.0, NavMapProjection.ScaleMode.CHART, units);
        assertArrayEquals("equal scales anchor nothing: the camera does not move",
                new double[] {0.0, 0.0, 0.0}, noMove, 0.0);

        long seed = 1000L;
        Random random = new Random(seed);
        NavMapProjection.Plane[] planes = NavMapProjection.Plane.values();
        for (int i = 0; i < 200; i++) {
            NavMapProjection.Plane plane = planes[random.nextInt(planes.length)];
            double yaw = -180.0 + 360.0 * random.nextDouble();
            double pitch = -85.0 + 170.0 * random.nextDouble();
            NavMapProjection.ScaleMode mode = random.nextBoolean()
                    ? NavMapProjection.ScaleMode.CHART : NavMapProjection.ScaleMode.SYSTEM;
            double oldScale = mode == NavMapProjection.ScaleMode.CHART
                    ? 2.0 + 118.0 * random.nextDouble() : 24.0 + 456.0 * random.nextDouble();
            double newScale = mode == NavMapProjection.ScaleMode.CHART
                    ? 2.0 + 118.0 * random.nextDouble() : 24.0 + 456.0 * random.nextDouble();
            if (Math.abs(newScale - oldScale) < 1.0) {
                continue;
            }
            double camX = (random.nextDouble() - 0.5) * 400.0;
            double camY = (random.nextDouble() - 0.5) * 400.0;
            double camZ = (random.nextDouble() - 0.5) * 400.0;
            long sx = (long) Math.floor(camX) + random.nextInt(61) - 30;
            long sy = (long) Math.floor(camY) + random.nextInt(61) - 30;
            long sz = (long) Math.floor(camZ) + random.nextInt(61) - 30;
            GalacticCoord pos = GalacticCoord.ofSectorLocal(sx, sy, sz, 0L, 0L, 0L);
            double[] m = NavMapProjection.project(pos, camX, camY, camZ,
                    plane, oldScale, mode, units, yaw, pitch);
            double[] zoom = NavMapProjection.zoomCameraDelta(m[0], m[1], oldScale, newScale,
                    plane, yaw, pitch, mode, units);
            double[] m2 = NavMapProjection.project(pos, camX + zoom[0], camY + zoom[1], camZ + zoom[2],
                    plane, newScale, mode, units, yaw, pitch);
            assertEquals("seed 1000: zooming about the cursor keeps the anchored point under it (x)",
                    m[0], m2[0], 1e-6);
            assertEquals("seed 1000: zooming about the cursor keeps the anchored point under it (y)",
                    m[1], m2[1], 1e-6);
            double dxPx = (random.nextDouble() - 0.5) * 80.0;
            double dyPx = (random.nextDouble() - 0.5) * 60.0;
            double[] pan = NavMapProjection.panCameraDelta(dxPx, dyPx, oldScale,
                    plane, yaw, pitch, mode, units);
            double[] m3 = NavMapProjection.project(pos, camX + pan[0], camY + pan[1], camZ + pan[2],
                    plane, oldScale, mode, units, yaw, pitch);
            assertEquals("seed 1000: a drag moves a fixed world point with the cursor (x)",
                    m[0] + dxPx, m3[0], 1e-6);
            assertEquals("seed 1000: a drag moves a fixed world point with the cursor (y)",
                    m[1] + dyPx, m3[1], 1e-6);
        }
    }

    /**
     * INV-NVG-18: pins within six pixels merge into one cluster, a primary star joining later takes
     * the label and the anchor, only inside-plot clusters are hit within eight pixels, and every
     * entry stays in exactly one cluster however dense the sky gets.
     */
    @Test
    @Pins("INV-NVG-18")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapClusters#build",
            at = "if (distSq <= 36.0) {",
            replacedBy = "if (distSq < 0.0) {",
            fails = "two pins within six pixels merge into one cluster",
            on = "2026-12-23", verdict = "cluster-merge-threshold-disabled")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapClusters#build",
            note = "removed the negation on isPrimaryStar of current label holder in NavMapClusters.build so a star does not take label from a planet",
            fails = "java.lang.AssertionError: a primary star joining a planet cluster takes the label expected:<1> but was:<0>",
            on = "2026-12-25", verdict = "primary-star-label-holder-check-inverted")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapClusters#build",
            note = "removed the anchor relocation line when a primary star takes over a cluster in NavMapClusters.build",
            fails = "java.lang.AssertionError: a primary star joining a planet cluster takes the anchor expected:<55.0> but was:<50.0>",
            on = "2026-12-25", verdict = "primary-star-does-not-move-anchor")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapClusters#hitClusterAt",
            note = "disabled the squared-distance radius check in NavMapClusters.hitClusterAt so no cluster is ever hit",
            fails = "java.lang.AssertionError: a release on a cluster's anchor hits that cluster expected same:<dev.stannismod.stellurgy.navigation.NavMapClusters$Cluster@163e4e87> was not:<null>",
            on = "2026-12-25", verdict = "hit-cluster-hit-radius-disabled")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapClusters#hitClusterAt",
            note = "bypassed the insidePlot filter in NavMapClusters.hitClusterAt with Boolean.FALSE",
            fails = "java.lang.AssertionError: an outside-plot anchor is never hit expected null, but was:<dev.stannismod.stellurgy.navigation.NavMapClusters$Cluster@163e4e87>",
            on = "2026-12-25", verdict = "outside-plot-cluster-hit")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapClusters#labelTextFor",
            note = "made labelTextFor always return cellKey ignoring the entry name",
            fails = "org.junit.ComparisonFailure: expected:<[Kepler]> but was:<[0_0_0]>",
            on = "2026-12-25", verdict = "cluster-label-always-cell-key")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapClusters#labelTextFor",
            note = "narrowed labelTextFor empty-name fallback to null-only so an unnamed pin gets an empty label",
            fails = "org.junit.ComparisonFailure: a hand-noted coordinate with no name is labelled by its cell key expected:<[0_0_0]> but was:<[]>",
            on = "2026-12-25", verdict = "cluster-label-empty-name-not-fallback")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapClusters#build",
            note = "returned a mutable ArrayList for Cluster.members instead of Collections.unmodifiableList in NavMapClusters.build",
            fails = "java.lang.AssertionError: a cluster's member list is unmodifiable",
            on = "2026-12-25", verdict = "cluster-members-list-mutable")
    public void clustersMergeAtSixPixelsAndNameByPrimaryStar() {
        NavMapClusters.PointProjector px = new NavMapClusters.PointProjector() {
            @Override
            public double[] project(GalacticCoord coord) {
                return new double[] {50.0 + coord.sectorX() * 5.0, 50.0 + coord.sectorY() * 7.0};
            }
        };
        List<CrystalEntry> pair = Arrays.asList(planetAt(0L, 0L, "A"), planetAt(1L, 0L, "B"));
        List<NavMapClusters.Cluster> clusters = NavMapClusters.build(pair, px);
        assertEquals("two pins within six pixels merge into one cluster", 1, clusters.size());
        assertEquals(Arrays.asList(0, 1), clusters.get(0).members);
        assertEquals("the founder names the cluster until a primary star joins", 0,
                clusters.get(0).labelEntryIndex);

        List<CrystalEntry> withStar = Arrays.asList(planetAt(0L, 0L, "companion"), bareAt(1L, 0L, "Sun",
                SystemBodyKind.STAR));
        clusters = NavMapClusters.build(withStar, px);
        assertEquals(1, clusters.size());
        assertEquals("a primary star joining a planet cluster takes the label", 1,
                clusters.get(0).labelEntryIndex);
        assertEquals("a primary star joining a planet cluster takes the anchor", 55.0,
                clusters.get(0).anchorMapX, 0.0);
        assertEquals(50.0, clusters.get(0).anchorMapY, 0.0);
        assertTrue(clusters.get(0).insidePlot);

        List<CrystalEntry> withRogue = Arrays.asList(planetAt(0L, 0L, "c"), bareAt(1L, 0L, "Wanderer",
                SystemBodyKind.ROGUE_PLANET));
        clusters = NavMapClusters.build(withRogue, px);
        assertEquals("a rogue planet naming no body is a cluster's naming kind too", 1,
                clusters.get(0).labelEntryIndex);

        List<CrystalEntry> withNamedStar = Arrays.asList(planetAt(0L, 0L, "p"),
                new CrystalEntry(GalacticCoord.ofSectorLocal(1L, 0L, 0L, 0L, 0L, 0L), "Sun",
                        SystemBodyKind.STAR, InfoTier.TELESCOPE, 0L, 7));
        clusters = NavMapClusters.build(withNamedStar, px);
        assertEquals(1, clusters.size());
        assertEquals("a star that names a body is not a cluster's naming kind", 0,
                clusters.get(0).labelEntryIndex);
        assertEquals(50.0, clusters.get(0).anchorMapX, 0.0);

        NavMapClusters.PointProjector wide = new NavMapClusters.PointProjector() {
            @Override
            public double[] project(GalacticCoord coord) {
                return new double[] {50.0 + coord.sectorX() * 6.5, 50.0};
            }
        };
        assertEquals("two pins six and a half pixels apart stay two clusters", 2,
                NavMapClusters.build(pair, wide).size());

        final NavMapClusters.PointProjector grid = gridProjector();
        List<CrystalEntry> spaced = Arrays.asList(planetAt(0L, 0L, "a"), planetAt(7L, 0L, "b"));
        List<NavMapClusters.Cluster> hits = NavMapClusters.build(spaced, grid);
        assertEquals(2, hits.size());
        assertSame("a release on a cluster's anchor hits that cluster", hits.get(0),
                NavMapClusters.hitClusterAt(hits, 50.0, 50.0));
        assertSame("a neighbour beyond the merge radius but inside the hit radius is its own target",
                hits.get(1), NavMapClusters.hitClusterAt(hits, 57.0, 50.0));
        assertSame("an exact tie between anchors goes to the earlier cluster", hits.get(0),
                NavMapClusters.hitClusterAt(hits, 53.5, 50.0));
        assertNull("a release eight-plus pixels from every anchor hits nothing",
                NavMapClusters.hitClusterAt(hits, 50.0, 58.5));

        List<CrystalEntry> edges = Arrays.asList(planetAt(-50L, 0L, "left"), planetAt(338L, 0L, "right"),
                planetAt(0L, 146L, "bottom"), planetAt(100L, 147L, "beyond"));
        List<NavMapClusters.Cluster> border = NavMapClusters.build(edges, grid);
        assertEquals(4, border.size());
        assertTrue("the plot's left edge is inside", border.get(0).insidePlot);
        assertFalse("x 388 is outside the plot", border.get(1).insidePlot);
        assertTrue("y 196 is inside the plot", border.get(2).insidePlot);
        assertFalse("y 197 is outside the plot", border.get(3).insidePlot);
        assertNull("an outside-plot anchor is never hit",
                NavMapClusters.hitClusterAt(border, 388.0, 50.0));

        List<CrystalEntry> named = Collections.singletonList(planetAt(0L, 0L, "Kepler"));
        NavMapClusters.Cluster one = NavMapClusters.build(named, grid).get(0);
        assertEquals("Kepler", NavMapClusters.labelTextFor(one, named));
        List<CrystalEntry> unnamed = Collections.singletonList(planetAt(0L, 0L, ""));
        NavMapClusters.Cluster bare = NavMapClusters.build(unnamed, grid).get(0);
        assertEquals("a hand-noted coordinate with no name is labelled by its cell key",
                unnamed.get(0).coord().cellKey(), NavMapClusters.labelTextFor(bare, unnamed));
        try {
            one.members.add(99);
            fail("a cluster's member list is unmodifiable");
        } catch (UnsupportedOperationException expected) {
        }
        try {
            NavMapClusters.build(named, grid).add(one);
            fail("the cluster list is unmodifiable");
        } catch (UnsupportedOperationException expected) {
        }

        long seed = 2000L;
        Random random = new Random(seed);
        SystemBodyKind[] kinds = {SystemBodyKind.PLANET, SystemBodyKind.STAR,
                SystemBodyKind.ROGUE_PLANET, SystemBodyKind.GAS_GIANT};
        for (int round = 0; round < 60; round++) {
            int n = 5 + random.nextInt(30);
            List<CrystalEntry> entries = new ArrayList<CrystalEntry>(n);
            for (int i = 0; i < n; i++) {
                boolean bodyNaming = random.nextBoolean();
                entries.add(new CrystalEntry(
                        GalacticCoord.ofSectorLocal(random.nextInt(60), random.nextInt(60), 0L, 0L, 0L, 0L),
                        "E" + i, kinds[random.nextInt(kinds.length)], InfoTier.TELESCOPE, 0L,
                        bodyNaming ? 100 + i : Constants.INVALID_PLANET));
            }
            List<NavMapClusters.Cluster> first = NavMapClusters.build(entries, grid);
            List<NavMapClusters.Cluster> second = NavMapClusters.build(entries, grid);
            assertEquals("seed 2000: clustering is deterministic (size)", first.size(), second.size());
            boolean[] seen = new boolean[n];
            int memberTotal = 0;
            for (int c = 0; c < first.size(); c++) {
                NavMapClusters.Cluster cluster = first.get(c);
                assertEquals("seed 2000: clustering is deterministic (anchor x)",
                        second.get(c).anchorMapX, cluster.anchorMapX, 0.0);
                assertEquals("seed 2000: clustering is deterministic (anchor y)",
                        second.get(c).anchorMapY, cluster.anchorMapY, 0.0);
                assertEquals(second.get(c).labelEntryIndex, cluster.labelEntryIndex);
                assertEquals(second.get(c).members, cluster.members);
                double[] labelPoint = grid.project(entries.get(cluster.labelEntryIndex).coord());
                assertEquals("seed 2000: the anchor stands on the label entry's point",
                        labelPoint[0], cluster.anchorMapX, 0.0);
                assertEquals(labelPoint[1], cluster.anchorMapY, 0.0);
                for (int member : cluster.members) {
                    assertFalse("seed 2000: every entry is in exactly one cluster", seen[member]);
                    seen[member] = true;
                    memberTotal++;
                }
                assertTrue("seed 2000: the label entry is one of the cluster's members",
                        cluster.members.contains(Integer.valueOf(cluster.labelEntryIndex)));
            }
            assertEquals("seed 2000: the clusters partition the entries", n, memberTotal);
            for (int i = 0; i < n; i++) {
                assertTrue("seed 2000: every entry is in exactly one cluster", seen[i]);
            }
        }
    }

    /**
     * INV-NVG-19: a label takes the first candidate that is inside the safe rect, overlaps nothing
     * placed or declared, and keeps three pixels clear of every pin; a job with no such candidate
     * is culled, its pin staying drawn. Placement never mutates what it is given and is
     * order-blind, walking the jobs exactly as handed over.
     */
    @Test
    @Pins("INV-NVG-19")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLabelPlacement#placeAll",
            at = "if (rectsOverlap(cx, cy, w, occupied)) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "label placement skips the unsafe and the occupied candidates and lands on the third",
            on = "2026-12-23", verdict = "label-overlap-check-disabled")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLabelPlacement#placeAll",
            note = "changed third label candidate y offset from pinY - r - 12 to pinY - r - 20 in placeAll",
            fails = "java.lang.AssertionError: expected:<35> but was:<27>",
            on = "2026-12-25", verdict = "third-candidate-y-offset-changed")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLabelPlacement#placeAll",
            note = "bypassed the pinTooClose rejection in NavLabelPlacement.placeAll with Boolean.FALSE",
            fails = "java.lang.AssertionError: a label keeps its clearance from a pin: the right-hand candidate is blocked and the left one taken expected:<81> but was:<107>",
            on = "2026-12-25", verdict = "pin-clearance-check-disabled")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavLabelPlacement#placeAll",
            note = "changed if (accepted) to if (Boolean.TRUE) in NavLabelPlacement.placeAll so culled jobs are still placed",
            fails = "java.lang.AssertionError: a job with no placeable candidate is culled, not forced",
            on = "2026-12-25", verdict = "unplaceable-job-placed-not-culled")
    public void labelPlacementSkipsUnsafeAndOccupiedCandidates() {
        java.util.function.ToIntFunction<String> sixPerChar = text -> text.length() * 6;
        int[] safeRect = {0, 0, 388, 197};
        List<NavLabelPlacement.LabelJob> jobs = Collections.singletonList(
                new NavLabelPlacement.LabelJob(0, "L0", 370.0, 50.0, 3, "text", false, 0));
        List<int[]> extra = Collections.singletonList(new int[] {340, 44, 30, 20});
        List<double[]> pins = Collections.singletonList(new double[] {370.0, 50.0});
        NavLabelPlacement.Result result = NavLabelPlacement.placeAll(jobs, safeRect, extra, pins,
                sixPerChar);
        assertEquals("label placement skips the unsafe and the occupied candidates and lands on the third",
                364, result.placed.get(0).x);
        assertEquals(35, result.placed.get(0).y);
        assertEquals(12, result.placed.get(0).width);
        assertEquals(8, result.placed.get(0).height);
        assertEquals(0, result.placed.get(0).jobTag);
        assertTrue(result.culled.isEmpty());

        List<NavLabelPlacement.LabelJob> blocked = Collections.singletonList(
                new NavLabelPlacement.LabelJob(0, "L1", 100.0, 50.0, 3, "text", true, 4));
        List<double[]> twoPins = Arrays.asList(new double[] {100.0, 50.0}, new double[] {110.0, 46.0});
        result = NavLabelPlacement.placeAll(blocked, safeRect, Collections.<int[]>emptyList(), twoPins,
                sixPerChar);
        assertEquals("a label keeps its clearance from a pin: the right-hand candidate is blocked"
                + " and the left one taken", 81, result.placed.get(0).x);
        assertEquals(46, result.placed.get(0).y);
        assertTrue(result.placed.get(0).selectedLabel);
        assertEquals(4, result.placed.get(0).jobTag);

        List<NavLabelPlacement.LabelJob> hopeless = Collections.singletonList(
                new NavLabelPlacement.LabelJob(0, "big", 5.0, 5.0, 3, "text", false));
        result = NavLabelPlacement.placeAll(hopeless, new int[] {0, 0, 20, 20},
                Collections.<int[]>emptyList(), Collections.<double[]>emptyList(),
                sixPerChar);
        assertTrue("a job with no placeable candidate is culled, not forced", result.placed.isEmpty());
        assertEquals(Collections.singletonList("big"), result.culled);

        long seed = 10000L;
        Random random = new Random(seed);
        for (int round = 0; round < 50; round++) {
            int jobCount = 5 + random.nextInt(35);
            List<NavLabelPlacement.LabelJob> sweep = new ArrayList<NavLabelPlacement.LabelJob>(jobCount);
            for (int j = 0; j < jobCount; j++) {
                sweep.add(new NavLabelPlacement.LabelJob(j, String.format(Locale.ROOT, "L%03d", j),
                        10.0 + random.nextInt(360), 10.0 + random.nextInt(170), 3,
                        j % 2 == 0 ? "text" : "muted", j == 0, j));
            }
            List<int[]> sweepExtra = new ArrayList<int[]>(Collections.singletonList(new int[] {180, 90, 28, 14}));
            List<double[]> sweepPins = new ArrayList<double[]>(jobCount);
            for (NavLabelPlacement.LabelJob job : sweep) {
                sweepPins.add(new double[] {job.pinX, job.pinY});
            }
            double[] pinSnapshot = new double[sweepPins.size() * 2];
            for (int p = 0; p < sweepPins.size(); p++) {
                pinSnapshot[p * 2] = sweepPins.get(p)[0];
                pinSnapshot[p * 2 + 1] = sweepPins.get(p)[1];
            }
            NavLabelPlacement.Result first = NavLabelPlacement.placeAll(sweep, safeRect, sweepExtra,
                    sweepPins, sixPerChar);
            NavLabelPlacement.Result second = NavLabelPlacement.placeAll(sweep, safeRect, sweepExtra,
                    sweepPins, sixPerChar);
            assertEquals("seed 10000: placement is deterministic", first.placed.size(), second.placed.size());
            for (int p = 0; p < first.placed.size(); p++) {
                assertEquals(second.placed.get(p).text, first.placed.get(p).text);
                assertEquals(second.placed.get(p).x, first.placed.get(p).x);
                assertEquals(second.placed.get(p).y, first.placed.get(p).y);
                assertEquals(second.placed.get(p).jobTag, first.placed.get(p).jobTag);
            }
            assertEquals("seed 10000: the same jobs cull the same way", first.culled, second.culled);
            for (NavLabelPlacement.PlacedLabel label : first.placed) {
                assertTrue("seed 10000: a placed label stays inside the safe rect",
                        label.x >= safeRect[0] && label.y >= safeRect[1]
                                && label.x + label.width <= safeRect[0] + safeRect[2]
                                && label.y + label.height <= safeRect[1] + safeRect[3]);
                assertEquals("seed 10000: a label row is eight pixels tall", 8, label.height);
                for (double[] pin : sweepPins) {
                    assertFalse("seed 10000: a placed label keeps three pixels clear of every pin",
                            label.x - NavLabelPlacement.PIN_CLEARANCE_PX <= pin[0]
                                    && pin[0] <= label.x + label.width + NavLabelPlacement.PIN_CLEARANCE_PX
                                    && label.y - NavLabelPlacement.PIN_CLEARANCE_PX <= pin[1]
                                    && pin[1] <= label.y + label.height + NavLabelPlacement.PIN_CLEARANCE_PX);
                }
            }
            for (int a = 0; a < first.placed.size(); a++) {
                for (int b = a + 1; b < first.placed.size(); b++) {
                    NavLabelPlacement.PlacedLabel left = first.placed.get(a);
                    NavLabelPlacement.PlacedLabel right = first.placed.get(b);
                    assertFalse("seed 10000: no two placed labels overlap",
                            left.x < right.x + right.width && right.x < left.x + left.width
                                    && left.y < right.y + right.height && right.y < left.y + left.height);
                }
            }
            java.util.Set<String> placedTexts = new java.util.HashSet<String>();
            for (NavLabelPlacement.PlacedLabel label : first.placed) {
                placedTexts.add(label.text);
            }
            List<String> expectedCulled = new ArrayList<String>();
            for (NavLabelPlacement.LabelJob job : sweep) {
                if (!placedTexts.contains(job.text)) {
                    expectedCulled.add(job.text);
                }
            }
            assertEquals("seed 10000: exactly the unplaceable jobs are culled",
                    expectedCulled, first.culled);
            for (int p = 0; p < sweepPins.size(); p++) {
                assertEquals("seed 10000: the pin points are not mutated",
                        pinSnapshot[p * 2], sweepPins.get(p)[0], 0.0);
                assertEquals(pinSnapshot[p * 2 + 1], sweepPins.get(p)[1], 0.0);
            }
            assertEquals("seed 10000: the pin point list is not resized", jobCount, sweepPins.size());
            assertEquals(180, sweepExtra.get(0)[0]);
            assertEquals(0, safeRect[0]);
            assertEquals(388, safeRect[2]);
            for (int j = 0; j < sweep.size(); j++) {
                NavLabelPlacement.LabelJob job = sweep.get(j);
                assertEquals("seed 10000: the job list is not mutated", j, job.priority);
                assertEquals(String.format(Locale.ROOT, "L%03d", j), job.text);
            }
        }
    }

    /**
     * INV-NVG-16: what a release over the map means. An ineligible release (a pan) is nothing and
     * keeps the selection; a press inside the window on the selected entry picks the target and
     * resets the chain; everything else inspects. The window is closed on both ends as measured
     * from the previous qualifying release.
     */
    @Test
    @Pins("INV-NVG-16")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavClickLogic#decideOnRelease",
            at = "if (!clickEligible) {",
            replacedBy = "if (Boolean.FALSE) {",
            fails = "pan or ineligible release (clickEligible=false) must yield ACTION_NONE and keep selection",
            on = "2026-12-23", verdict = "pan-release-treated-as-click")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavClickLogic#decideOnRelease",
            note = "returned hitLabelIndex instead of selectedBefore for newSelectedIndex on ineligible release in decideOnRelease",
            fails = "java.lang.AssertionError: expected:<3> but was:<2>",
            on = "2026-12-25", verdict = "pan-release-changes-selection")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavClickLogic#decideOnRelease",
            note = "changed doubleClick window upper bound from <= DOUBLE_CLICK_WINDOW_MS to < 0L in decideOnRelease",
            fails = "java.lang.AssertionError: a second press 0 ms after the first, on the selected entry, picks expected:<2> but was:<1>",
            on = "2026-12-25", verdict = "double-click-window-never-matches")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavClickLogic#decideOnRelease",
            note = "widened the doubleClick upper bound by 10 ms past DOUBLE_CLICK_WINDOW_MS in decideOnRelease",
            fails = "java.lang.AssertionError: a gap of 251 ms is past the window: the release inspects expected:<1> but was:<2>",
            on = "2026-12-25", verdict = "double-click-window-extended-past-bound")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavClickLogic#decideOnRelease",
            note = "dropped the lastClickIndex == hitLabelIndex conjunct from doubleClick in decideOnRelease",
            fails = "java.lang.AssertionError: the chain must name the entry it landed on: a different entry inspects expected:<1> but was:<2>",
            on = "2026-12-25", verdict = "double-click-ignores-hit-entry-match")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavClickLogic#isPanTravel",
            note = "changed isPanTravel comparison from >= to > so exact 4.0 px travel is not a pan",
            fails = "java.lang.AssertionError at dev.stannismod.stellurgy.test.unit.NavStarMapMathUnitTest.clickDecisionSeparatesInspectPanAndDoubleClick(NavStarMapMathUnitTest.java:492)",
            on = "2026-12-25", verdict = "pan-travel-threshold-exclusive")
    public void clickDecisionSeparatesInspectPanAndDoubleClick() {
        NavClickLogic.Decision drag = NavClickLogic.decideOnRelease(false, 3, 2, 1000L, 2, 1100L);
        assertEquals("pan or ineligible release (clickEligible=false) must yield ACTION_NONE and keep selection",
                0, drag.action);
        assertEquals(3, drag.newSelectedIndex);
        assertEquals(-1L, drag.newLastClickReleaseMs);
        assertEquals(-1, drag.newLastClickIndex);

        long[] deltas = {-5L, 0L, 1L, 249L, 250L, 251L};
        for (long delta : deltas) {
            NavClickLogic.Decision decision = NavClickLogic.decideOnRelease(true, 5, 5,
                    10000L - delta, 5, 10000L);
            if (delta >= 0L && delta <= NavClickLogic.DOUBLE_CLICK_WINDOW_MS) {
                assertEquals("a second press " + delta + " ms after the first, on the selected entry, picks",
                        NavClickLogic.ACTION_PICK, decision.action);
                assertEquals(5, decision.newSelectedIndex);
                assertEquals(-1L, decision.newLastClickReleaseMs);
                assertEquals(-1, decision.newLastClickIndex);
            } else {
                assertEquals("a gap of " + delta + " ms is past the window: the release inspects",
                        NavClickLogic.ACTION_INSPECT, decision.action);
                assertEquals(5, decision.newSelectedIndex);
                assertEquals(10000L, decision.newLastClickReleaseMs);
                assertEquals(5, decision.newLastClickIndex);
            }
        }
        NavClickLogic.Decision otherEntry = NavClickLogic.decideOnRelease(true, 5, 6, 10000L, 5, 10100L);
        assertEquals("the chain must name the entry it landed on: a different entry inspects",
                NavClickLogic.ACTION_INSPECT, otherEntry.action);
        NavClickLogic.Decision movedOn = NavClickLogic.decideOnRelease(true, 4, 5, 10000L, 5, 10100L);
        assertEquals("the chain must name the selection: a stale chain inspects, never picks",
                NavClickLogic.ACTION_INSPECT, movedOn.action);
        assertEquals(5, movedOn.newSelectedIndex);
        NavClickLogic.Decision afterPick = NavClickLogic.decideOnRelease(true, 5, 5, -1L, -1, 10000L);
        assertEquals("a pick resets the chain: an immediate third press inspects again",
                NavClickLogic.ACTION_INSPECT, afterPick.action);
        NavClickLogic.Decision inspect = NavClickLogic.decideOnRelease(true, 3, 7, 500L, 2, 1000L);
        assertEquals(NavClickLogic.ACTION_INSPECT, inspect.action);
        assertEquals("an inspect selects what it landed on", 7, inspect.newSelectedIndex);
        assertEquals(1000L, inspect.newLastClickReleaseMs);
        assertEquals(7, inspect.newLastClickIndex);
        assertFalse(NavClickLogic.isPanTravel(3.9));
        assertTrue(NavClickLogic.isPanTravel(4.0));
    }

    /**
     * INV-NVG-20: the find field matches recorded names, case-folded with Locale.ROOT whatever the
     * machine's locale is, with the query's edges trimmed and its interior preserved; the cycle
     * wraps, resets on a new query or match set, and a no-match says so in one field rather than
     * posing as match zero.
     */
    @Test
    @Pins("INV-NVG-20")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavSearch#match",
            at = "String q = query == null ? \"\" : query.trim().toLowerCase(Locale.ROOT);",
            replacedBy = "String q = query == null ? \"\" : query.toLowerCase(Locale.ROOT);",
            fails = "surrounding whitespace in a search query is trimmed before matching",
            on = "2026-12-23", verdict = "search-query-trim-dropped")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavSearch#match",
            note = "dropped toLowerCase(Locale.ROOT) from query normalisation in NavSearch.match",
            fails = "java.lang.AssertionError: expected:<[0, 2]> but was:<[]>",
            on = "2026-12-25", verdict = "search-query-not-lower-cased")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavSearch#match",
            note = "removed the q.isEmpty() early return in NavSearch.match so an empty query matches all names",
            fails = "java.lang.AssertionError at dev.stannismod.stellurgy.test.unit.NavStarMapMathUnitTest.searchMatchesTrimmedQueriesAndCyclesMatches(NavStarMapMathUnitTest.java:517)",
            on = "2026-12-25", verdict = "blank-query-matches-everything")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavSearch#match",
            note = "used default-locale toLowerCase() on entry names in NavSearch.match instead of Locale.ROOT",
            fails = "java.lang.AssertionError: case folding is pinned to Locale.ROOT: a Turkish default locale must not change what a pilot finds expected:<[0]> but was:<[]>",
            on = "2026-12-25", verdict = "search-name-fold-uses-default-locale")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavSearch#nextMatch",
            note = "changed nextMatch cursor modulo to modulo max(1, size-1) so a two-match cycle never advances to index 1",
            fails = "java.lang.AssertionError: expected:<1> but was:<0>",
            on = "2026-12-25", verdict = "find-cycle-does-not-advance")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavSearch#nextMatch",
            note = "replaced previousQuery.equals(normalizedQuery) with Boolean.TRUE in nextMatch so a changed query continues the old cursor",
            fails = "java.lang.AssertionError: a changed query restarts the cycle expected:<0> but was:<1>",
            on = "2026-12-25", verdict = "changed-query-continues-old-cycle")
    public void searchMatchesTrimmedQueriesAndCyclesMatches() {
        List<CrystalEntry> entries = Arrays.asList(entryNamed("Tau Ceti"), entryNamed("Kepler-22"),
                entryNamed("Tau Ceti b"));
        assertEquals("surrounding whitespace in a search query is trimmed before matching",
                Arrays.asList(0, 2), NavSearch.match(entries, "  tau  "));
        assertEquals(Arrays.asList(0, 2), NavSearch.match(entries, "TAU"));
        assertEquals(Collections.singletonList(1), NavSearch.match(entries, "kepler"));
        assertEquals("the query's interior is preserved: a partial phrase still matches",
                Arrays.asList(0, 2), NavSearch.match(entries, "tau c"));
        assertTrue(NavSearch.match(entries, "").isEmpty());
        assertTrue(NavSearch.match(entries, "   ").isEmpty());
        assertTrue(NavSearch.match(entries, null).isEmpty());
        List<CrystalEntry> duplicates = Arrays.asList(entryNamed("Alpha"), entryNamed("Beta"),
                entryNamed("alpha centauri"));
        assertEquals("duplicate names match in ascending crystal order", Arrays.asList(0, 2),
                NavSearch.match(duplicates, "alpha"));

        List<CrystalEntry> dotted = Arrays.asList(entryNamed("IOTA"), entryNamed("Vega"));
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            assertEquals("case folding is pinned to Locale.ROOT: a Turkish default locale must not"
                            + " change what a pilot finds", Collections.singletonList(0),
                    NavSearch.match(dotted, "iota"));
        } finally {
            Locale.setDefault(original);
        }

        List<Integer> matches = NavSearch.match(entries, "tau");
        NavSearch.CycleResult first = NavSearch.nextMatch(matches, "tau", null, null, 0);
        assertEquals(0, first.pos);
        assertEquals(0, first.selectedIndex);
        NavSearch.CycleResult second = NavSearch.nextMatch(matches, "tau",
                first.query, first.matches, first.pos);
        assertEquals(1, second.pos);
        assertEquals(2, second.selectedIndex);
        NavSearch.CycleResult third = NavSearch.nextMatch(matches, "tau",
                second.query, second.matches, second.pos);
        assertEquals("the find cycle wraps", 0, third.pos);
        NavSearch.CycleResult newQuery = NavSearch.nextMatch(matches, "tau", "kepler",
                first.matches, first.pos);
        assertEquals("a changed query restarts the cycle", 0, newQuery.pos);
        NavSearch.CycleResult newMatches = NavSearch.nextMatch(matches, "tau", "tau",
                Collections.singletonList(0), first.pos);
        assertEquals("a changed match set restarts the cycle", 0, newMatches.pos);
        NavSearch.CycleResult single = NavSearch.nextMatch(Collections.singletonList(5), "vega",
                "vega", Collections.singletonList(5), 0);
        assertEquals("a single match always stands at zero", 0, single.pos);
        assertEquals(5, single.selectedIndex);
        NavSearch.CycleResult none = NavSearch.nextMatch(Collections.<Integer>emptyList(), "zzz",
                null, null, 0);
        assertTrue("no match is an explicit no-selection, never match zero", none.matches.isEmpty());
        assertEquals(-1, none.selectedIndex);
        try {
            first.matches.add(9);
            fail("the cycle result's match list is unmodifiable");
        } catch (UnsupportedOperationException expected) {
        }
    }

    /**
     * INV-NVG-21: a line that fits is unchanged; a line that does not is cut by whole code points
     * and marked with an ellipsis; a box too narrow for the marker alone gets the empty string
     * rather than a half-marker.
     */
    @Test
    @Pins("INV-NVG-21")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavTextFit#fitToWidth",
            at = "if (widthOf.applyAsInt(text) <= maxWidth) {",
            replacedBy = "if (widthOf.applyAsInt(text) < maxWidth) {",
            fails = "text whose width equals maxWidth fits unchanged without an ellipsis",
            on = "2026-12-23", verdict = "text-fit-exact-width-trimmed")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavTextFit#fitToWidth",
            note = "returned candidate without appending ELLIPSIS in NavTextFit.fitToWidth",
            fails = "java.lang.AssertionError: a trimmed line ends in the ellipsis",
            on = "2026-12-25", verdict = "cut-without-ellipsis-marker")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavTextFit#fitToWidth",
            note = "dropped ellipsisW from the fit bound in NavTextFit.fitToWidth",
            fails = "java.lang.AssertionError: expected:<18> but was:<24>",
            on = "2026-12-25", verdict = "cut-budget-ignores-ellipsis-width")
    public void textFitCutsWholeCodePointsAndMarksTheCut() {
        java.util.function.ToIntFunction<String> sixPerChar = text -> text.length() * 6;
        assertEquals("text whose width equals maxWidth fits unchanged without an ellipsis",
                "abc", NavTextFit.fitToWidth("abc", 18, sixPerChar));
        assertEquals("a", NavTextFit.fitToWidth("a", 18, sixPerChar));
        assertEquals("", NavTextFit.fitToWidth(null, 18, sixPerChar));
        assertEquals("", NavTextFit.fitToWidth("", 18, sixPerChar));
        String trimmed = NavTextFit.fitToWidth("abcdef", 18, sixPerChar);
        assertTrue("a trimmed line ends in the ellipsis", trimmed.endsWith("\u2026"));
        assertEquals(18, trimmed.length() * 6);
        String maximal = NavTextFit.fitToWidth("abcde", 20, sixPerChar);
        assertEquals("the kept prefix is maximal: one more column plus the marker would not fit",
                "ab\u2026", maximal);
        assertTrue(("abc" + "\u2026").length() * 6 > 20);

        java.util.function.ToIntFunction<String> byCodePoint =
                s -> s.codePointCount(0, s.length()) * 6;
        String emoji = "ab\uD83D\uDE00cd";
        String emojiTrimmed = NavTextFit.fitToWidth(emoji, 18, byCodePoint);
        assertEquals("the cut walks code points: a surrogate pair is never split",
                "ab\u2026", emojiTrimmed);
        assertEquals(emoji, NavTextFit.fitToWidth(emoji, 30, byCodePoint));
        assertEquals("a pair of emoji that fits is kept whole",
                "\uD83D\uDE00\uD83D\uDE00", NavTextFit.fitToWidth("\uD83D\uDE00\uD83D\uDE00", 12, byCodePoint));
        assertEquals("when not even one code point plus the marker fits, the marker stands alone",
                "\u2026", NavTextFit.fitToWidth("\uD83D\uDE00\uD83D\uDE00", 6, byCodePoint));
        assertEquals("a box narrower than the marker alone carries nothing",
                "", NavTextFit.fitToWidth("abc", 5, sixPerChar));
        for (int i = 0; i < emojiTrimmed.length(); i++) {
            char c = emojiTrimmed.charAt(i);
            assertFalse("no lone surrogate survives the cut",
                    Character.isHighSurrogate(c) && (i + 1 >= emojiTrimmed.length()
                            || !Character.isLowSurrogate(emojiTrimmed.charAt(i + 1))));
        }
    }

    /**
     * INV-NVG-17, INV-NVG-18: a pin named in a zone lattice plots at its fractional galactic
     * sectors (the anchor cell plus the zone-relative blocks), so on the system map it lands a
     * few pixels from its primary star and merges into the star's cluster, never at the raw
     * zone triple.
     */
    @Test
    @Pins({"INV-NVG-17", "INV-NVG-18"})
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#galacticSectorsOf",
            at = "dev.stannismod.stellurgy.space.AbsolutePos abs = dev.stannismod.stellurgy.space.CellFrames.STATIC.absoluteOf(pos, 0L);",
            replacedBy = "dev.stannismod.stellurgy.space.AbsolutePos abs = dev.stannismod.stellurgy.space.AbsolutePos.ofSectorLocal(pos.sectorX(), pos.sectorY(), pos.sectorZ(), 0L, 0L, 0L);",
            fails = "a zoned pin's galactic sectors are its anchor cell plus its zone-relative blocks, not the raw zone triple",
            on = "2026-12-24", verdict = "zoned-pin-plotted-at-raw-zone-sectors")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#galacticSectorsOf",
            note = "dropped localY/CELL term from sectorY in NavMapProjection.galacticSectorsOf",
            fails = "java.lang.AssertionError: the zone-relative blocks count on the north axis expected:<6.90625E-4> but was:<0.0>",
            on = "2026-12-25", verdict = "zoned-pin-local-y-dropped")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#galacticSectorsOf",
            note = "dropped localZ/CELL term from sectorZ in NavMapProjection.galacticSectorsOf",
            fails = "java.lang.AssertionError: the zone-relative blocks count on the deep axis expected:<2.4375E-4> but was:<0.0>",
            on = "2026-12-25", verdict = "zoned-pin-local-z-dropped")
    @RedWitness(member = "dev.stannismod.stellurgy.navigation.NavMapProjection#project",
            note = "computed uX in NavMapProjection.project with sectorsPerLy unconditionally instead of units.toUnit(scaleMode)",
            fails = "java.lang.AssertionError: the zoned pin lands 3.7 px east and 1.95 px south of the centre in system scale, not at the raw zone triple's position expected:<197.7> but was:<194.00000185>",
            on = "2026-12-25", verdict = "uX-ignores-scale-mode")
    public void projectionPlotsZonedPinsThroughTheirStaticCellFrame() {
        GalacticCoord star = GalacticCoord.ofSectorLocal(19L, 0L, 0L, 0L, 0L, 0L);
        GalacticCoord zonedPin = GalacticCoord.inZone("19_0_0", 7200L, 2L, 3L, 1L, 400L, 500L, 600L);
        double[] sectors = NavMapProjection.galacticSectorsOf(zonedPin);
        assertEquals("a zoned pin's galactic sectors are its anchor cell plus its zone-relative"
                        + " blocks, not the raw zone triple",
                19.0 + 14800.0 / GalacticCoord.CELL, sectors[0], 1e-12);
        assertEquals("the zone-relative blocks count on the north axis",
                22100.0 / GalacticCoord.CELL, sectors[1], 1e-12);
        assertEquals("the zone-relative blocks count on the deep axis",
                7800.0 / GalacticCoord.CELL, sectors[2], 1e-12);

        NavMapProjection.Units units = new NavMapProjection.Units(1000.0, 0.0005);
        double[] starPoint = NavMapProjection.project(star, 19.0, 0.0, 0.0,
                NavMapProjection.Plane.XZ, 4.0, NavMapProjection.ScaleMode.SYSTEM, units, 0.0, 0.0);
        assertEquals("the star itself sits on the map centre", 194.0, starPoint[0], 1e-9);
        assertEquals(98.0, starPoint[1], 1e-9);
        double[] pinPoint = NavMapProjection.project(zonedPin, 19.0, 0.0, 0.0,
                NavMapProjection.Plane.XZ, 4.0, NavMapProjection.ScaleMode.SYSTEM, units, 0.0, 0.0);
        // 14800 blocks east and 7800 deep at 16000 blocks per AU is 0.925 by 0.4875 AU, so the
        // pin lands 3.7 px east and 1.95 px south of the centre, not where the raw zone triple
        // (2, 3, 1) would put it, far off the canvas.
        assertEquals("the zoned pin lands 3.7 px east and 1.95 px south of the centre in system"
                        + " scale, not at the raw zone triple's position",
                194.0 + 0.925 * 4.0, pinPoint[0], 1e-9);
        assertEquals(98.0 + 0.4875 * 4.0, pinPoint[1], 1e-9);

        List<CrystalEntry> sky = Arrays.asList(
                new CrystalEntry(star, "Alderamin", SystemBodyKind.STAR, InfoTier.TELESCOPE, 0L,
                        Constants.INVALID_PLANET),
                new CrystalEntry(zonedPin, "Alderamin b", SystemBodyKind.MOON, InfoTier.TELESCOPE,
                        0L, Constants.INVALID_PLANET));
        List<NavMapClusters.Cluster> clusters = NavMapClusters.build(sky, coord -> NavMapProjection
                .project(coord, 19.0, 0.0, 0.0, NavMapProjection.Plane.XZ, 4.0,
                        NavMapProjection.ScaleMode.SYSTEM, units, 0.0, 0.0));
        assertEquals("a zoned companion plotted 4.18 px from its primary star merges into the"
                + " star's cluster", 1, clusters.size());
        assertEquals("and the merged cluster carries the star's label",
                "Alderamin", NavMapClusters.labelTextFor(clusters.get(0), sky));
    }

    /** A planet entry naming a body, placed by sector on the test's own projector grid. */
    private static CrystalEntry planetAt(long sectorX, long sectorY, String name) {
        return new CrystalEntry(GalacticCoord.ofSectorLocal(sectorX, sectorY, 0L, 0L, 0L, 0L),
                name, SystemBodyKind.PLANET, InfoTier.TELESCOPE, 0L, 3);
    }

    /** A bare-coordinate entry of the given kind — the cluster's naming kind when it is a star. */
    private static CrystalEntry bareAt(long sectorX, long sectorY, String name, SystemBodyKind kind) {
        return new CrystalEntry(GalacticCoord.ofSectorLocal(sectorX, sectorY, 0L, 0L, 0L, 0L),
                name, kind, InfoTier.TELESCOPE, 0L);
    }

    private static CrystalEntry entryNamed(String name) {
        return new CrystalEntry(GalacticCoord.ofSectorLocal(0L, 0L, 0L, 0L, 0L, 0L),
                name, SystemBodyKind.PLANET, InfoTier.TELESCOPE, 0L, 3);
    }

    /** One pixel per sector on both axes, based at the plot's interior point (50, 50). */
    private static NavMapClusters.PointProjector gridProjector() {
        return new NavMapClusters.PointProjector() {
            @Override
            public double[] project(GalacticCoord coord) {
                return new double[] {50.0 + coord.sectorX(), 50.0 + coord.sectorY()};
            }
        };
    }
}
