package dev.stannismod.stellurgy.client.render.socket.variable;

import dev.stannismod.stellurgy.client.render.socket.PartBand;
import dev.stannismod.stellurgy.client.render.socket.PartVisualResolver;
import dev.stannismod.stellurgy.client.render.socket.SocketFragment;
import dev.stannismod.stellurgy.client.render.socket.SocketFragmentLibrary;
import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pattern-first variable composition generator (pure Java; no voxel remeshing, no world or GL access).
 *
 * <p>Recognizes real member patterns from the canonical member cell graph and substitutes designed
 * parametric runs plus authored socket details resolved by exact PartVisualKey through
 * PartVisualResolver. A build any rule cannot generate returns GeneratedCompositionResult.failure
 * with a named reasonCode and cell/role summary and composition == null; nothing is truncated to pass.
 *
 * <p>Turret grammar:
 *  - Member ids must map to roles barrel/feed/cooling/emitter (unknown ids refused UNKNOWN_PART_ROLE).
 *  - Every barrel cell must have barrel neighbours along at most ONE axis (straight runs only; a
 *    bend/T/cross made of barrels returns UNSUPPORTED_BARREL_JUNCTION naming the cell). Straight runs
 *    are therefore disjoint and partition all barrel cells.
 *  - Runs are ordered canonically by their start cell (dx, dy, dz) and placed along canonical PITCH
 *    bore +Z from BREECH_Z = 0.5, each run occupying L axial blocks with one closed octagonal collar
 *    (28 tris) plus one open octagonal tube span (16 tris) per section cell: 44 tris per barrel cell.
 *  - A muzzle collar adds 28 tris after the last run and publishes muzzleSocket (metadata only, never
 *    wired to fire control in this pass). feed/cooling/emitter never lengthen the barrel.
 *  - Non-barrel detail slot interfaces (frame, up, sizeClass, envelope, roles, local translation) come
 *    from the fragment bound for the member's visual role in SocketFragmentLibrary, instantiated at the
 *    member's real cell. Radial roles use radial-horizontal forward from their cell offset (or the
 *    fragment's forward on the axis); emitter uses the fragment's forward. A build with 0 barrel cells
 *    is supported only when emitter sockets exist.
 *
 * <p>Hyperdrive instantiates its coil slot fragment per hyperdrivecoil cell and merges a 16-triangle
 * open 8-sided connector strut per +X/+Y/+Z adjacent coil pair into chassisRunMesh. Jump capacitor
 * instantiates its cell or sink slot fragment per member cell; no run struts. If a required fragment
 * is not loaded, generation fails atomically with FRAGMENT_UNAVAILABLE (composition == null) so the
 * caller falls back to real blocks.
 */
public final class VariableCompositionGenerator {

    public static final double BREECH_Z_BLOCKS = 0.5D;
    public static final double SECTION_COLLAR_THICKNESS = 0.14D;
    public static final double MUZZLE_COLLAR_DEPTH = 0.16D;
    public static final int COLLAR_TRIANGLES = 28;
    public static final int TUBE_SPAN_TRIANGLES = 16;
    public static final int SECTION_TRIANGLES = COLLAR_TRIANGLES + TUBE_SPAN_TRIANGLES;
    public static final int STRUT_TRIANGLES = 16;

    private static final double COLLAR_RADIUS = 0.28D;
    private static final double TUBE_RADIUS = 0.21D;
    private static final double MUZZLE_RADIUS = 0.30D;
    private static final double STRUT_RADIUS = 0.12D;
    private static final int SIDES = 8;

    private final PartVisualResolver resolver;
    private final SocketFragmentLibrary fragments;

    public VariableCompositionGenerator(VariableDetailCatalogue catalogue,
                                        SocketFragmentLibrary fragments) {
        if (catalogue == null || fragments == null) {
            throw new IllegalArgumentException("catalogue and fragments must be non-null");
        }
        this.fragments = fragments;
        this.resolver = new PartVisualResolver(catalogue.getDescriptors());
    }

    public GeneratedCompositionResult generate(VariableFamily family, long revision,
                                               List<CompositionMemberCell> memberCells,
                                               int chassisTriangles) {
        if (family == null) {
            return GeneratedCompositionResult.failure("INVALID_FAMILY", "Variable family is null");
        }
        if (revision < 1L) {
            return GeneratedCompositionResult.failure("INVALID_REVISION",
                    "Composition " + family.getControllerId() + " revision " + revision
                            + " must be >= 1");
        }
        if (memberCells == null || memberCells.isEmpty()) {
            return GeneratedCompositionResult.failure("EMPTY_COMPOSITION",
                    "Composition " + family.getControllerId() + " has no member cells to compose");
        }

        final List<CompositionMemberCell> canonical;
        try {
            canonical = CompositionHash.canonical(memberCells);
        } catch (IllegalArgumentException e) {
            return GeneratedCompositionResult.failure("INVALID_MEMBER_CELLS",
                    "Composition " + family.getControllerId() + " has invalid member list: "
                            + e.getMessage());
        }
        long hash = CompositionHash.hashOfCanonical(canonical);
        int maxDim = maxDimensionBlocks(canonical);

        for (CompositionMemberCell cell : canonical) {
            if (family.roleForRegistryId(cell.getRegistryId()) == null) {
                return GeneratedCompositionResult.failure("UNKNOWN_PART_ROLE",
                        "Composition " + family.getControllerId() + " revision " + revision
                                + " cannot map member cell " + cell.positionKey() + " with block "
                                + cell.getRegistryId() + " to any real role");
            }
        }

        switch (family) {
            case TURRET:
                return generateTurret(revision, canonical, hash, maxDim, chassisTriangles);
            case HYPERDRIVE:
                return generateHyperdrive(revision, canonical, hash, maxDim, chassisTriangles);
            case JUMP_CAPACITOR:
                return generateCapacitor(revision, canonical, hash, maxDim, chassisTriangles);
            default:
                return GeneratedCompositionResult.failure("INVALID_FAMILY",
                        "Unhandled family " + family);
        }
    }

    public static int maxDimensionBlocks(List<CompositionMemberCell> canonicalCells) {
        if (canonicalCells == null || canonicalCells.isEmpty()) {
            return 1;
        }
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (CompositionMemberCell c : canonicalCells) {
            minX = Math.min(minX, c.getDx());
            minY = Math.min(minY, c.getDy());
            minZ = Math.min(minZ, c.getDz());
            maxX = Math.max(maxX, c.getDx());
            maxY = Math.max(maxY, c.getDy());
            maxZ = Math.max(maxZ, c.getDz());
        }
        return Math.max(maxX - minX + 1, Math.max(maxY - minY + 1, maxZ - minZ + 1));
    }

    private GeneratedCompositionResult generateTurret(long revision, List<CompositionMemberCell> cells,
                                                     long hash, int maxDim, int chassisTriangles) {
        Map<String, CompositionMemberCell> barrelsByPos = new HashMap<String, CompositionMemberCell>();
        int emitterCount = 0;
        for (CompositionMemberCell c : cells) {
            String role = VariableFamily.TURRET.roleForRegistryId(c.getRegistryId());
            if ("barrel".equals(role)) {
                barrelsByPos.put(c.positionKey(), c);
            } else if ("emitter".equals(role)) {
                emitterCount++;
            }
        }

        for (CompositionMemberCell c : barrelsByPos.values()) {
            int axes = 0;
            if (hasBarrelOffset(barrelsByPos, c, -1, 0, 0) || hasBarrelOffset(barrelsByPos, c, 1, 0, 0)) {
                axes++;
            }
            if (hasBarrelOffset(barrelsByPos, c, 0, -1, 0) || hasBarrelOffset(barrelsByPos, c, 0, 1, 0)) {
                axes++;
            }
            if (hasBarrelOffset(barrelsByPos, c, 0, 0, -1) || hasBarrelOffset(barrelsByPos, c, 0, 0, 1)) {
                axes++;
            }
            if (axes > 1) {
                return GeneratedCompositionResult.failure("UNSUPPORTED_BARREL_JUNCTION",
                        "Composition " + VariableFamily.TURRET.getControllerId() + " revision " + revision
                                + " has a non-straight barrel junction/bend at relative cell "
                                + c.positionKey() + " (barrel neighbours along " + axes + " axes)");
            }
        }

        List<List<CompositionMemberCell>> runs = new ArrayList<List<CompositionMemberCell>>();
        for (CompositionMemberCell c : barrelsByPos.values()) {
            int axis;
            boolean isRunStart;
            if (hasBarrelOffset(barrelsByPos, c, -1, 0, 0) || hasBarrelOffset(barrelsByPos, c, 1, 0, 0)) {
                axis = 0;
                isRunStart = !hasBarrelOffset(barrelsByPos, c, -1, 0, 0);
            } else if (hasBarrelOffset(barrelsByPos, c, 0, -1, 0) || hasBarrelOffset(barrelsByPos, c, 0, 1, 0)) {
                axis = 1;
                isRunStart = !hasBarrelOffset(barrelsByPos, c, 0, -1, 0);
            } else if (hasBarrelOffset(barrelsByPos, c, 0, 0, -1) || hasBarrelOffset(barrelsByPos, c, 0, 0, 1)) {
                axis = 2;
                isRunStart = !hasBarrelOffset(barrelsByPos, c, 0, 0, -1);
            } else {
                axis = 0;
                isRunStart = true;
            }
            if (!isRunStart) {
                continue;
            }
            List<CompositionMemberCell> run = new ArrayList<CompositionMemberCell>();
            int x = c.getDx(), y = c.getDy(), z = c.getDz();
            while (true) {
                CompositionMemberCell cur = barrelsByPos.get(x + "," + y + "," + z);
                if (cur == null) {
                    break;
                }
                run.add(cur);
                if (axis == 0) {
                    x++;
                } else if (axis == 1) {
                    y++;
                } else {
                    z++;
                }
            }
            runs.add(run);
        }

        // Canonical run order independent of hash iteration: sort by first cell position.
        Collections.sort(runs, new Comparator<List<CompositionMemberCell>>() {
            @Override
            public int compare(List<CompositionMemberCell> a, List<CompositionMemberCell> b) {
                CompositionMemberCell ca = a.get(0);
                CompositionMemberCell cb = b.get(0);
                if (ca.getDx() != cb.getDx()) return Integer.compare(ca.getDx(), cb.getDx());
                if (ca.getDy() != cb.getDy()) return Integer.compare(ca.getDy(), cb.getDy());
                return Integer.compare(ca.getDz(), cb.getDz());
            }
        });

        ParametricMesh.Builder pitchMesh = new ParametricMesh.Builder();
        List<GeneratedSocket> sockets = new ArrayList<GeneratedSocket>();
        double zCursor = BREECH_Z_BLOCKS;
        int totalBarrelSections = 0;
        CompositionMemberCell lastRunTerminalCell = null;
        double[] vHullMain = hex("common_hull_main");
        double[] vCollar = hex("common_panel_light");
        double[] vShadow = hex("common_hull_shadow");
        double[] vDark = hex("common_frame");

        for (int r = 0; r < runs.size(); r++) {
            List<CompositionMemberCell> run = runs.get(r);
            int length = run.size();
            double zStart = zCursor;
            double zEnd = zStart + length;
            CompositionMemberCell first = run.get(0);
            SocketSpec runSocket = new SocketSpec(
                    String.format(Locale.ROOT, "run.%03d", r), "PITCH",
                    new int[]{first.getDx(), first.getDy(), first.getDz()},
                    new double[]{0.0D, 0.0D, zStart},
                    new double[]{0.0D, 0.0D, 1.0D}, new double[]{0.0D, 1.0D, 0.0D}, "RUN",
                    new double[]{-0.4D, -0.4D, zStart}, new double[]{0.4D, 0.4D, zEnd},
                    Collections.singletonList("barrel"));
            sockets.add(GeneratedSocket.forRun(runSocket, "barrel", run));

            for (int k = 0; k < length; k++) {
                double z0 = zStart + k;
                addClosedOctPrism(pitchMesh, z0, z0 + SECTION_COLLAR_THICKNESS,
                        COLLAR_RADIUS, vCollar);
                addOpenOctTube(pitchMesh, z0 + SECTION_COLLAR_THICKNESS, z0 + 1.0D,
                        TUBE_RADIUS, vHullMain);
            }
            totalBarrelSections += length;
            lastRunTerminalCell = run.get(run.size() - 1);
            zCursor = zEnd;
        }

        SocketSpec muzzleSocket = null;
        if (totalBarrelSections > 0) {
            double muzzleZ = zCursor;
            addMuzzleCollar(pitchMesh, muzzleZ, muzzleZ + MUZZLE_COLLAR_DEPTH, MUZZLE_RADIUS,
                    vShadow, vDark);
            muzzleSocket = new SocketSpec("muzzle.anchor", "PITCH",
                    new int[]{lastRunTerminalCell.getDx(), lastRunTerminalCell.getDy(),
                            lastRunTerminalCell.getDz()},
                    new double[]{0.0D, 0.0D, muzzleZ + MUZZLE_COLLAR_DEPTH},
                    new double[]{0.0D, 0.0D, 1.0D}, new double[]{0.0D, 1.0D, 0.0D}, "RUN",
                    new double[]{-0.3D, -0.3D, muzzleZ},
                    new double[]{0.3D, 0.3D, muzzleZ + MUZZLE_COLLAR_DEPTH},
                    Collections.singletonList("barrel"));
        } else if (emitterCount == 0) {
            return GeneratedCompositionResult.failure("NO_BARREL_OR_EMITTER",
                    "Composition " + VariableFamily.TURRET.getControllerId() + " revision " + revision
                            + " has no barrel runs and no beam emitter cells to form a gun");
        }

        for (CompositionMemberCell c : cells) {
            String role = VariableFamily.TURRET.roleForRegistryId(c.getRegistryId());
            if ("barrel".equals(role)) {
                continue;
            }
            SocketFragment slotFragment = fragments.fragmentForRoles(Collections.singletonList(role));
            if (slotFragment == null) {
                return fragmentUnavailableFailure(VariableFamily.TURRET, revision, role);
            }
            SocketSpec socket;
            try {
                socket = slotFragment.instantiate(detailSocketId(sockets.size()),
                        new int[]{c.getDx(), c.getDy(), c.getDz()},
                        new double[]{c.getDx(), c.getDy(), c.getDz()},
                        detailForward(slotFragment, role, c.getDx(), c.getDz()));
            } catch (IllegalArgumentException e) {
                return fragmentInvalidFailure(VariableFamily.TURRET, revision,
                        slotFragment.getName(), role, e);
            }
            SocketPartOutcome outcome = resolver.resolve(
                    VariableFamily.TURRET.getControllerId(), socket, c.getKey());
            if (!outcome.isSuccess()) {
                return detailFailure(VariableFamily.TURRET, revision, socket, outcome);
            }
            if (outcome.getBand() != VariableFamily.TURRET.getBand()) {
                return bandFailure(VariableFamily.TURRET, revision, socket, outcome);
            }
            sockets.add(GeneratedSocket.forDetail(socket, role, c, outcome));
        }

        return finishOk(VariableFamily.TURRET, revision, cells.size(), hash, sockets,
                ParametricMesh.empty(), ParametricMesh.empty(), pitchMesh.build(), muzzleSocket,
                maxDim, chassisTriangles);
    }

    private GeneratedCompositionResult generateHyperdrive(long revision,
                                                         List<CompositionMemberCell> cells,
                                                         long hash, int maxDim, int chassisTriangles) {
        List<GeneratedSocket> sockets = new ArrayList<GeneratedSocket>();
        for (int i = 0; i < cells.size(); i++) {
            CompositionMemberCell c = cells.get(i);
            SocketFragment slotFragment = fragments.fragmentForRoles(Collections.singletonList("coil"));
            if (slotFragment == null) {
                return fragmentUnavailableFailure(VariableFamily.HYPERDRIVE, revision, "coil");
            }
            SocketSpec socket;
            try {
                socket = slotFragment.instantiate(detailSocketId(i),
                        new int[]{c.getDx(), c.getDy(), c.getDz()},
                        new double[]{c.getDx(), c.getDy(), c.getDz()},
                        detailForward(slotFragment, "coil", c.getDx(), c.getDz()));
            } catch (IllegalArgumentException e) {
                return fragmentInvalidFailure(VariableFamily.HYPERDRIVE, revision,
                        slotFragment.getName(), "coil", e);
            }
            SocketPartOutcome outcome = resolver.resolve(
                    VariableFamily.HYPERDRIVE.getControllerId(), socket, c.getKey());
            if (!outcome.isSuccess()) {
                return detailFailure(VariableFamily.HYPERDRIVE, revision, socket, outcome);
            }
            if (outcome.getBand() != VariableFamily.HYPERDRIVE.getBand()) {
                return bandFailure(VariableFamily.HYPERDRIVE, revision, socket, outcome);
            }
            sockets.add(GeneratedSocket.forDetail(socket, "coil", c, outcome));
        }

        ParametricMesh.Builder chassisMesh = new ParametricMesh.Builder();
        double[] vStrut = hex("common_hull_shadow");
        Map<String, Boolean> occupied = new HashMap<String, Boolean>();
        for (CompositionMemberCell c : cells) {
            occupied.put(c.positionKey(), Boolean.TRUE);
        }
        for (CompositionMemberCell c : cells) {
            int x = c.getDx(), y = c.getDy(), z = c.getDz();
            if (occupied.containsKey((x + 1) + "," + y + "," + z)) {
                addOpenOctTubeAlongAxis(chassisMesh, x, y, z, x + 1, y, z, STRUT_RADIUS, vStrut);
            }
            if (occupied.containsKey(x + "," + (y + 1) + "," + z)) {
                addOpenOctTubeAlongAxis(chassisMesh, x, y, z, x, y + 1, z, STRUT_RADIUS, vStrut);
            }
            if (occupied.containsKey(x + "," + y + "," + (z + 1))) {
                addOpenOctTubeAlongAxis(chassisMesh, x, y, z, x, y, z + 1, STRUT_RADIUS, vStrut);
            }
        }

        return finishOk(VariableFamily.HYPERDRIVE, revision, cells.size(), hash, sockets,
                chassisMesh.build(), ParametricMesh.empty(), ParametricMesh.empty(), null,
                maxDim, chassisTriangles);
    }

    private GeneratedCompositionResult generateCapacitor(long revision, List<CompositionMemberCell> cells,
                                                        long hash, int maxDim, int chassisTriangles) {
        List<GeneratedSocket> sockets = new ArrayList<GeneratedSocket>();
        for (int i = 0; i < cells.size(); i++) {
            CompositionMemberCell c = cells.get(i);
            String role = VariableFamily.JUMP_CAPACITOR.roleForRegistryId(c.getRegistryId());
            SocketFragment slotFragment = fragments.fragmentForRoles(Collections.singletonList(role));
            if (slotFragment == null) {
                return fragmentUnavailableFailure(VariableFamily.JUMP_CAPACITOR, revision, role);
            }
            SocketSpec socket;
            try {
                socket = slotFragment.instantiate(detailSocketId(i),
                        new int[]{c.getDx(), c.getDy(), c.getDz()},
                        new double[]{c.getDx(), c.getDy(), c.getDz()},
                        detailForward(slotFragment, role, c.getDx(), c.getDz()));
            } catch (IllegalArgumentException e) {
                return fragmentInvalidFailure(VariableFamily.JUMP_CAPACITOR, revision,
                        slotFragment.getName(), role, e);
            }
            SocketPartOutcome outcome = resolver.resolve(
                    VariableFamily.JUMP_CAPACITOR.getControllerId(), socket, c.getKey());
            if (!outcome.isSuccess()) {
                return detailFailure(VariableFamily.JUMP_CAPACITOR, revision, socket, outcome);
            }
            if (outcome.getBand() != VariableFamily.JUMP_CAPACITOR.getBand()) {
                return bandFailure(VariableFamily.JUMP_CAPACITOR, revision, socket, outcome);
            }
            sockets.add(GeneratedSocket.forDetail(socket, role, c, outcome));
        }
        return finishOk(VariableFamily.JUMP_CAPACITOR, revision, cells.size(), hash, sockets,
                ParametricMesh.empty(), ParametricMesh.empty(), ParametricMesh.empty(), null,
                maxDim, chassisTriangles);
    }

    private GeneratedCompositionResult finishOk(VariableFamily family, long revision, int memberCount,
                                                long hash, List<GeneratedSocket> sockets,
                                                ParametricMesh chassisMesh, ParametricMesh yawMesh,
                                                ParametricMesh pitchMesh, SocketSpec muzzleSocket,
                                                int maxDim, int chassisTriangles) {
        int runTriangles = chassisMesh.triangleCount() + yawMesh.triangleCount()
                + pitchMesh.triangleCount();
        List<SocketPartOutcome> outcomes = new ArrayList<SocketPartOutcome>();
        for (GeneratedSocket s : sockets) {
            if (!s.isRun()) {
                outcomes.add(s.getOutcome());
            }
        }
        VariableBudget.Verdict verdict = VariableBudget.evaluate(
                family.getControllerId(), chassisTriangles, runTriangles, maxDim, outcomes);
        if (!verdict.isOk()) {
            return GeneratedCompositionResult.failure(verdict.getReasonCode(),
                    "Composition " + family.getControllerId() + " revision " + revision + " failed budget: "
                            + verdict.getMessage());
        }
        GeneratedComposition composition = new GeneratedComposition(family, revision, hash, memberCount,
                sockets, chassisMesh, yawMesh, pitchMesh, muzzleSocket, verdict);
        return GeneratedCompositionResult.success(composition);
    }

    private GeneratedCompositionResult detailFailure(VariableFamily family, long revision,
                                                     SocketSpec socket, SocketPartOutcome outcome) {
        String keyText = outcome == null || outcome.getKey() == null
                ? "null" : outcome.getKey().toString();
        String code = outcome == null ? "UNKNOWN" : outcome.getReasonCode();
        int[] cell = socket.getCell();
        return GeneratedCompositionResult.failure("DETAIL_UNRESOLVED",
                "Composition " + family.getControllerId() + " revision " + revision + " socket "
                        + socket.getId() + " at cell " + cell[0] + "," + cell[1] + "," + cell[2]
                        + " failed detail resolution for key " + keyText + " with reason " + code);
    }

    private GeneratedCompositionResult bandFailure(VariableFamily family, long revision,
                                                   SocketSpec socket, SocketPartOutcome outcome) {
        return GeneratedCompositionResult.failure("BAND_MISMATCH",
                "Composition " + family.getControllerId() + " revision " + revision + " socket "
                        + socket.getId() + " resolved model " + outcome.getModel() + " in band "
                        + outcome.getBand() + " instead of family band " + family.getBand());
    }

    private static boolean hasBarrelOffset(Map<String, CompositionMemberCell> barrels,
                                           CompositionMemberCell c, int ox, int oy, int oz) {
        return barrels.containsKey((c.getDx() + ox) + "," + (c.getDy() + oy) + "," + (c.getDz() + oz));
    }

    private static String detailSocketId(int ordinal) {
        return String.format(Locale.ROOT, "detail.%03d", ordinal);
    }

    private GeneratedCompositionResult fragmentUnavailableFailure(VariableFamily family, long revision,
                                                                   String role) {
        StringBuilder causes = new StringBuilder();
        for (SocketFragmentLibrary.Refusal r : fragments.getRefusals()) {
            if (causes.length() > 0) {
                causes.append("; ");
            }
            causes.append(r.getFragmentId()).append("=").append(r.getReasonCode())
                    .append(" (").append(r.getSummary()).append(')');
        }
        if (causes.length() == 0) {
            causes.append("no fragment loaded for role (or ambiguous fragment match)");
        }
        return GeneratedCompositionResult.failure("FRAGMENT_UNAVAILABLE",
                "Composition " + family.getControllerId() + " revision " + revision
                        + " has no loaded socket fragment for visual role " + role + ": " + causes);
    }

    private GeneratedCompositionResult fragmentInvalidFailure(VariableFamily family, long revision,
                                                              String fragmentName, String role,
                                                              IllegalArgumentException cause) {
        return GeneratedCompositionResult.failure("FRAGMENT_INVALID",
                "Composition " + family.getControllerId() + " revision " + revision
                        + " failed to instantiate fragment " + fragmentName + " for role " + role
                        + ": " + cause.getMessage());
    }

    private static double[] detailForward(SocketFragment fragment, String role, int dx, int dz) {
        double[] fragmentForward = fragment.getSocket().getForward();
        if ("emitter".equals(role)) {
            return fragmentForward;
        }
        double r = Math.hypot(dx, dz);
        if (r > 1.0e-9D) {
            return new double[]{dx / r, 0.0D, dz / r};
        }
        return fragmentForward;
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double[] hex(String name) {
        String hex = VariableDetailCatalogue.paletteHexForBand(PartBand.V1).get(name);
        if (hex == null) {
            hex = VariableDetailCatalogue.paletteHexForBand(PartBand.V3).get(name);
        }
        return VariableDetailCatalogue.hexToFloat01(hex);
    }

    private static void addClosedOctPrism(ParametricMesh.Builder b, double z0, double z1,
                                          double radius, double[] rgb) {
        addOctSideQuads(b, z0, z1, radius, rgb);
        addOctCap(b, z1, radius, rgb, true);
        addOctCap(b, z0, radius, rgb, false);
    }

    private static void addOpenOctTube(ParametricMesh.Builder b, double z0, double z1,
                                       double radius, double[] rgb) {
        addOctSideQuads(b, z0, z1, radius, rgb);
    }

    private static void addOctSideQuads(ParametricMesh.Builder b, double z0, double z1,
                                        double r, double[] rgb) {
        for (int i = 0; i < SIDES; i++) {
            double a0 = (2.0D * Math.PI * i) / SIDES;
            double a1 = (2.0D * Math.PI * (i + 1)) / SIDES;
            double x0 = r * Math.cos(a0), y0 = r * Math.sin(a0);
            double x1 = r * Math.cos(a1), y1 = r * Math.sin(a1);
            b.addTriangle(x0, y0, z0, x1, y1, z0, x1, y1, z1, rgb[0], rgb[1], rgb[2]);
            b.addTriangle(x0, y0, z0, x1, y1, z1, x0, y0, z1, rgb[0], rgb[1], rgb[2]);
        }
    }

    private static void addOctCap(ParametricMesh.Builder b, double z, double r,
                                  double[] rgb, boolean plusZ) {
        for (int i = 1; i <= SIDES - 2; i++) {
            double a1 = (2.0D * Math.PI * i) / SIDES;
            double a2 = (2.0D * Math.PI * (i + 1)) / SIDES;
            double p0x = r, p0y = 0.0D;
            double p1x = r * Math.cos(a1), p1y = r * Math.sin(a1);
            double p2x = r * Math.cos(a2), p2y = r * Math.sin(a2);
            if (plusZ) {
                b.addTriangle(p0x, p0y, z, p1x, p1y, z, p2x, p2y, z, rgb[0], rgb[1], rgb[2]);
            } else {
                b.addTriangle(p0x, p0y, z, p2x, p2y, z, p1x, p1y, z, rgb[0], rgb[1], rgb[2]);
            }
        }
    }

    private static void addMuzzleCollar(ParametricMesh.Builder b, double z0, double z1, double radius,
                                        double[] sideRgb, double[] mouthRgb) {
        addOctSideQuads(b, z0, z1, radius, sideRgb);
        addOctCap(b, z0, radius, sideRgb, false);
        addOctCap(b, z1, radius, mouthRgb, true);
    }

    /** Open 8-sided tube along an axis-aligned segment (x0,y0,z0)->(x1,y1,z1) through cell centres. */
    private static void addOpenOctTubeAlongAxis(ParametricMesh.Builder b,
                                               double x0, double y0, double z0,
                                               double x1, double y1, double z1,
                                               double r, double[] rgb) {
        double ux = x1 - x0, uy = y1 - y0, uz = z1 - z0;
        double len = Math.sqrt(ux * ux + uy * uy + uz * uz);
        ux /= len; uy /= len; uz /= len;
        double[] forward = {ux, uy, uz};
        double[] up0 = Math.abs(uy) < 0.5D ? new double[]{0.0D, 1.0D, 0.0D} : new double[]{0.0D, 0.0D, 1.0D};
        double[] right = cross(up0, forward);
        double[] up = cross(forward, right);

        for (int i = 0; i < SIDES; i++) {
            double a0 = (2.0D * Math.PI * i) / SIDES;
            double a1 = (2.0D * Math.PI * (i + 1)) / SIDES;
            double c0 = r * Math.cos(a0), s0 = r * Math.sin(a0);
            double c1 = r * Math.cos(a1), s1 = r * Math.sin(a1);
            double px0 = c0 * right[0] + s0 * up[0];
            double py0 = c0 * right[1] + s0 * up[1];
            double pz0 = c0 * right[2] + s0 * up[2];
            double px1 = c1 * right[0] + s1 * up[0];
            double py1 = c1 * right[1] + s1 * up[1];
            double pz1 = c1 * right[2] + s1 * up[2];
            b.addTriangle(x0 + px0, y0 + py0, z0 + pz0,
                    x0 + px1, y0 + py1, z0 + pz1,
                    x1 + px1, y1 + py1, z1 + pz1, rgb[0], rgb[1], rgb[2]);
            b.addTriangle(x0 + px0, y0 + py0, z0 + pz0,
                    x1 + px1, y1 + py1, z1 + pz1,
                    x1 + px0, y1 + py0, z1 + pz1, rgb[0], rgb[1], rgb[2]);
        }
    }
}
