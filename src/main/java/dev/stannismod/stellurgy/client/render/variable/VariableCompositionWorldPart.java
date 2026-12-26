package dev.stannismod.stellurgy.client.render.variable;

import dev.stannismod.stellurgy.backwardCompat.Face;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.Vertex;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.socket.PartDescriptor;
import dev.stannismod.stellurgy.client.render.socket.SocketFragmentLibrary;
import dev.stannismod.stellurgy.client.render.socket.SocketFrame;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;
import dev.stannismod.stellurgy.client.render.socket.VisualSpecCodec;
import dev.stannismod.stellurgy.client.render.socket.variable.CompositionHash;
import dev.stannismod.stellurgy.client.render.socket.variable.CompositionMemberCell;
import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedComposition;
import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedCompositionResult;
import dev.stannismod.stellurgy.client.render.socket.variable.GeneratedSocket;
import dev.stannismod.stellurgy.client.render.socket.variable.ParametricMesh;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableBudget;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableCompositionGenerator;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableDetailCatalogue;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableFamily;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableRevisionGate;
import dev.stannismod.stellurgy.hyperdrive.ComponentScan;
import dev.stannismod.stellurgy.network.CompositionRevisionSync;
import dev.stannismod.stellurgy.tile.hyperdrive.TileHyperdriveGenerator;
import dev.stannismod.stellurgy.tile.hyperdrive.TileJumpCapacitor;
import dev.stannismod.stellurgy.tile.weapon.TileTurret;
import dev.stannismod.stellurgy.weapon.GunAssembly;
import dev.stannismod.stellurgy.world.WorldRuntime;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL11;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Per-client-world variable composition owner, attached through WorldRuntime and dropped with its
 * world. All mutable tables, GPU display list handles and gates live on instances of this class and
 * its per-host states; nothing is held in static fields. Every method runs on the client game thread
 * except read-only queries of the volatile suppression snapshot, which chunk-bake worker threads may
 * read safely.
 */
@SideOnly(Side.CLIENT)
public final class VariableCompositionWorldPart {

    private final World world;
    private final Logger log = LogManager.getLogger("stellurgy");
    private final Map<Long, HostState> hosts = new HashMap<Long, HostState>();
    private final Map<Long, long[]> deferredNotices = new HashMap<Long, long[]>();
    private final Map<String, DetailModel> details = new HashMap<String, DetailModel>();
    private final FloatBuffer basisBuffer = GLAllocation.createDirectFloatBuffer(16);
    private final VariableDetailCatalogue.AssetTextLookup assetLookup =
            new VariableDetailCatalogue.AssetTextLookup() {
                @Override
                public String readAsset(String assetPath) {
                    return readAssetText(assetPath);
                }
            };

    private volatile Set<Long> suppressedSnapshot = Collections.emptySet();
    private SocketFragmentLibrary fragmentsLibrary;
    private VariableDetailCatalogue catalogue;
    private VariableCompositionGenerator generator;
    private boolean catalogueFailed;
    private final Set<String> reportedFragmentRefusals = new HashSet<String>();

    private VariableCompositionWorldPart(World world) {
        this.world = world;
    }

    static VariableCompositionWorldPart existingPart(World world) {
        if (world == null || !world.isRemote) {
            return null;
        }
        return WorldRuntime.existing(world, VariableCompositionWorldPart.class);
    }

    static VariableCompositionWorldPart partOf(World world, boolean create) {
        if (world == null || !world.isRemote) {
            return null;
        }
        if (!create) {
            return existingPart(world);
        }
        return WorldRuntime.of(world, VariableCompositionWorldPart.class,
                new Supplier<VariableCompositionWorldPart>() {
                    @Override
                    public VariableCompositionWorldPart get() {
                        return new VariableCompositionWorldPart(world);
                    }
                });
    }

    static Set<Long> suppressedSnapshotOf(World world) {
        VariableCompositionWorldPart part = existingPart(world);
        return part == null ? Collections.<Long>emptySet() : part.suppressedSnapshot;
    }

    private static final class DetailModel {
        final int listId;
        final int triangles;

        DetailModel(int listId, int triangles) {
            this.listId = listId;
            this.triangles = triangles;
        }
    }

    private static final class HostState {
        final long controllerKey;
        final BlockPos controllerPos;
        final VariableFamily family;
        final VariableRevisionGate gate = new VariableRevisionGate();
        final Set<String> loggedFailureKeys = new HashSet<String>();
        GeneratedComposition composition;
        int chassisList;
        int yawList;
        int pitchList;
        boolean failedForCurrentNotice;
        int[] suppressedBox;
        int[] walkBox;

        HostState(long controllerKey, BlockPos controllerPos, VariableFamily family) {
            this.controllerKey = controllerKey;
            this.controllerPos = controllerPos;
            this.family = family;
        }
    }

    private static final class DetailLoadException extends Exception {
        final String code;

        DetailLoadException(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    /**
     * Records a server notice on the game thread. Returns the gate's lastNotifiedHash after the gate
     * decision (so a caller or observer sees the exact hash the gate now holds).
     */
    long receiveNotice(long packedPos, long revision, long hash) {
        BlockPos pos = BlockPos.fromLong(packedPos);
        VariableFamily family = controllerFamilyAt(world, pos);
        if (family == null) {
            Long key = Long.valueOf(packedPos);
            long[] prev = deferredNotices.get(key);
            if (prev == null || revision >= prev[0]) {
                deferredNotices.put(key, new long[]{revision, hash});
            }
            return 0L;
        }
        deferredNotices.remove(Long.valueOf(packedPos));
        HostState host = hosts.get(Long.valueOf(packedPos));
        if (host != null && host.family != family) {
            removeHost(host);
            host = null;
        }
        if (host == null) {
            host = new HostState(packedPos, pos, family);
            hosts.put(Long.valueOf(packedPos), host);
        }
        VariableRevisionGate.NoticeResult result = host.gate.onNotice(revision, hash);
        if (result == VariableRevisionGate.NoticeResult.PENDING_CAPTURE) {
            host.failedForCurrentNotice = false;
        }
        return host.gate.getLastNotifiedHash();
    }

    /**
     * Atomically applies a bake outcome for the gate's current (revision, hash). The whole new
     * revision's lists must already be compiled when composition != null. On APPLIED the old lists
     * are deleted AFTER publication and the new suppression snapshot swapped. On REJECTED_INVALID
     * active state and suppression are cleared (real blocks remain drawn) and failure is logged once
     * per (revision, reasonCode). On IGNORED_SUPERSEDED or missing host nothing active changes and
     * the new lists passed in are deleted.
     */
    boolean applyBake(long packedPos, long forRevision, long contentHash,
                      GeneratedComposition composition, int chassisList, int yawList, int pitchList,
                      String failureCode, String failureSummary) {
        HostState host = hosts.get(Long.valueOf(packedPos));
        boolean valid = composition != null && failureCode == null;
        if (host == null) {
            deleteLists(chassisList, yawList, pitchList);
            return false;
        }
        VariableRevisionGate.BakeResult result = host.gate.onBakeResult(forRevision, contentHash, valid);
        if (result == VariableRevisionGate.BakeResult.IGNORED_SUPERSEDED) {
            deleteLists(chassisList, yawList, pitchList);
            return false;
        }
        int[] previousBox = host.suppressedBox;
        if (result == VariableRevisionGate.BakeResult.REJECTED_INVALID) {
            deleteLists(chassisList, yawList, pitchList);
            deleteLists(host.chassisList, host.yawList, host.pitchList);
            host.chassisList = 0;
            host.yawList = 0;
            host.pitchList = 0;
            host.composition = null;
            host.failedForCurrentNotice = true;
            String code = failureCode == null ? "BAKE_REJECTED" : failureCode;
            String summary = failureSummary == null ? "composition bake rejected" : failureSummary;
            if (host.loggedFailureKeys.add(forRevision + ":" + code)) {
                log.warn("Variable composition on {} at {} revision {} fell back to real blocks: {} - {}",
                        host.family.getControllerId(), host.controllerPos, forRevision, code, summary);
            }
            rebuildSuppression();
            markBoxes(previousBox, host.suppressedBox, host.walkBox);
            return false;
        }

        // APPLIED
        deleteLists(host.chassisList, host.yawList, host.pitchList);
        host.chassisList = chassisList;
        host.yawList = yawList;
        host.pitchList = pitchList;
        host.composition = composition;
        host.failedForCurrentNotice = false;
        rebuildSuppression();
        markBoxes(previousBox, host.suppressedBox, host.walkBox);
        return true;
    }

    /** Drops active state and suppression for a host while keeping its last notice for re-bake. */
    boolean invalidateHost(long packedPos, String reason) {
        HostState host = hosts.get(Long.valueOf(packedPos));
        if (host == null) {
            return false;
        }
        boolean wasActive = host.gate.isActive() || host.composition != null;
        int[] previousBox = host.suppressedBox;
        host.gate.invalidateActive();
        deleteLists(host.chassisList, host.yawList, host.pitchList);
        host.chassisList = 0;
        host.yawList = 0;
        host.pitchList = 0;
        host.composition = null;
        host.failedForCurrentNotice = false;
        rebuildSuppression();
        markBoxes(previousBox, host.suppressedBox, host.walkBox);
        return wasActive;
    }

    void tickOnGameThread() {
        if (world == null || !world.isRemote) {
            return;
        }

        if (!deferredNotices.isEmpty()) {
            List<Map.Entry<Long, long[]>> deferred = new ArrayList<Map.Entry<Long, long[]>>(
                    deferredNotices.entrySet());
            for (Map.Entry<Long, long[]> e : deferred) {
                BlockPos pos = BlockPos.fromLong(e.getKey().longValue());
                if (controllerFamilyAt(world, pos) != null) {
                    long[] nh = e.getValue();
                    receiveNotice(e.getKey().longValue(), nh[0], nh[1]);
                }
            }
        }

        if (catalogue == null && !catalogueFailed) {
            ensureCatalogue();
        }

        List<HostState> snapshot = new ArrayList<HostState>(hosts.values());
        for (HostState host : snapshot) {
            if (hosts.get(Long.valueOf(host.controllerKey)) != host) {
                continue;
            }
            BlockPos cpos = host.controllerPos;
            boolean controllerPresent = controllerFamilyAt(world, cpos) == host.family
                    && tileMatchesFamily(cpos, host.family);
            if (!controllerPresent) {
                if (host.gate.isActive()) {
                    invalidateHost(host.controllerKey, "CONTROLLER_NOT_ON_REPLICA");
                }
                continue;
            }
            long lastNotified = host.gate.getLastNotifiedRevision();
            if (lastNotified <= 0L) {
                continue;
            }

            List<CompositionMemberCell> replicaCells = walkReplicaCells(world, cpos, host.family);
            if (replicaCells == null) {
                continue;
            }
            int[] newWalkBox = boundsForCells(cpos, replicaCells);
            host.walkBox = newWalkBox;
            final long replicaHash;
            try {
                replicaHash = CompositionHash.hash(replicaCells);
            } catch (IllegalArgumentException ex) {
                continue;
            }

            if (host.gate.isActive()) {
                if (host.composition == null || replicaHash != host.gate.getActiveHash()) {
                    invalidateHost(host.controllerKey, "REPLICA_DRIFT");
                }
                continue;
            }

            if (host.failedForCurrentNotice || replicaHash != host.gate.getLastNotifiedHash()) {
                continue;
            }
            if (catalogue == null || generator == null || catalogueFailed) {
                applyBake(host.controllerKey, lastNotified, host.gate.getLastNotifiedHash(), null,
                        0, 0, 0, "CATALOGUE_UNAVAILABLE",
                        "Socket fragment library failed to load from " + SocketFragmentLibrary.INDEX_ASSET);
                continue;
            }
            bakeCandidate(host, replicaCells);
        }
    }

    private void bakeCandidate(HostState host, List<CompositionMemberCell> cells) {
        long rev = host.gate.getLastNotifiedRevision();
        long noticeHash = host.gate.getLastNotifiedHash();
        int chassisTriangles;
        try {
            chassisTriangles = chassisTrianglesAt(world, host.controllerPos);
        } catch (RuntimeException e) {
            applyBake(host.controllerKey, rev, noticeHash, null, 0, 0, 0,
                    "CHASSIS_MODEL_UNREADABLE", "Cannot count controller chassis triangles at "
                            + host.controllerPos + ": " + e);
            return;
        }

        GeneratedCompositionResult generated;
        try {
            generated = generator.generate(host.family, rev, cells, chassisTriangles);
        } catch (RuntimeException e) {
            applyBake(host.controllerKey, rev, noticeHash, null, 0, 0, 0,
                    "GENERATOR_EXCEPTION", "Variable generator threw for " + host.controllerPos
                            + ": " + e);
            return;
        }
        if (!generated.isOk()) {
            applyBake(host.controllerKey, rev, noticeHash, null, 0, 0, 0,
                    generated.getReasonCode(), generated.getSummary());
            return;
        }

        GeneratedComposition comp = generated.getComposition();
        int chassisList = 0;
        int yawList = 0;
        int pitchList = 0;
        try {
            for (GeneratedSocket s : comp.getSockets()) {
                if (!s.isRun()) {
                    String model = s.getOutcome().getModel();
                    if (!details.containsKey(model)) {
                        details.put(model, loadAndCompileDetailModel(model));
                    }
                    DetailModel dm = details.get(model);
                    if (dm == null || dm.triangles != s.getOutcome().getExpectedTriangles()
                            || dm.triangles > VariableBudget.FRAGMENT_CAP) {
                        throw new DetailLoadException("DETAIL_MODEL_MISMATCH",
                                "Cached detail model " + model + " failed its baked count/cap check");
                    }
                }
            }
            chassisList = compileRunMesh(comp.getChassisRunMesh());
            yawList = compileRunMesh(comp.getYawRunMesh());
            pitchList = compileRunMesh(comp.getPitchRunMesh());
        } catch (DetailLoadException | RuntimeException e) {
            deleteLists(chassisList, yawList, pitchList);
            String code = e instanceof DetailLoadException ? ((DetailLoadException) e).code
                    : "LIST_COMPILE_FAILED";
            applyBake(host.controllerKey, rev, noticeHash, null, 0, 0, 0, code, String.valueOf(e.getMessage()));
            return;
        }
        applyBake(host.controllerKey, rev, noticeHash, comp,
                chassisList, yawList, pitchList, null, null);
    }

    private void ensureCatalogue() {
        try {
            String json = readAssetText(SocketFragmentLibrary.INDEX_ASSET);
            if (json == null || json.trim().isEmpty()) {
                throw new IOException("socket fragment index asset is missing or empty");
            }
            List<String> ids = VisualSpecCodec.parseSocketFragmentIndex(json);
            SocketFragmentLibrary lib = SocketFragmentLibrary.load(ids, assetLookup);
            fragmentsLibrary = lib;
            for (SocketFragmentLibrary.Refusal refusal : lib.getRefusals()) {
                String key = refusal.getFragmentId() + ":" + refusal.getReasonCode();
                if (reportedFragmentRefusals.add(key)) {
                    log.warn("Socket fragment {} refused ({}): {}",
                            refusal.getFragmentId(), refusal.getReasonCode(), refusal.getSummary());
                }
            }
            catalogue = new VariableDetailCatalogue(lib.getParts());
            generator = new VariableCompositionGenerator(catalogue, lib);
        } catch (RuntimeException | IOException e) {
            fragmentsLibrary = null;
            catalogue = null;
            generator = null;
            catalogueFailed = true;
            log.warn("Variable composition socket fragment library failed to load; real blocks stay visible: "
                    + e);
        }
    }

    private DetailModel loadAndCompileDetailModel(String modelPath) throws DetailLoadException {
        PartDescriptor descriptor = catalogue.findByModel(modelPath);
        if (descriptor == null) {
            throw new DetailLoadException("DETAIL_DESCRIPTOR_MISSING",
                    "No unique part descriptor for model " + modelPath);
        }
        VariableDetailCatalogue.Audit audit = catalogue.auditModel(descriptor, assetLookup);
        if (!audit.isOk()) {
            throw new DetailLoadException(audit.getReasonCode(), audit.getSummary());
        }

        String objAsset = VariableDetailCatalogue.assetPathForModel(modelPath);
        String objText = readAssetText(objAsset);
        if (objText == null) {
            throw new DetailLoadException("MISSING_OBJ", "OBJ asset missing: " + objAsset);
        }
        List<List<String>> groupFaceMaterials = scanGroupFaceMaterials(objText);
        Map<String, float[]> kdByMaterial = readMtlKd(objAsset);

        ResourceLocation objLocation = new ResourceLocation(modelPath);
        WavefrontObject model;
        try (InputStream in = Minecraft.getMinecraft().getResourceManager()
                .getResource(objLocation).getInputStream()) {
            model = new WavefrontObject(objLocation.toString(), in);
        } catch (Exception e) {
            throw new DetailLoadException("DETAIL_OBJ_PARSE_FAILED",
                    "WavefrontObject failed to parse " + modelPath + ": " + e);
        }

        if (model.groupObjects.size() != groupFaceMaterials.size()) {
            throw new DetailLoadException("DETAIL_GROUP_MISMATCH",
                    "Parsed groups " + model.groupObjects.size() + " != OBJ group count "
                            + groupFaceMaterials.size() + " on " + modelPath);
        }
        int parsedTriangles = 0;
        List<float[]> colorsByGroup = new ArrayList<float[]>();
        for (int g = 0; g < model.groupObjects.size(); g++) {
            GroupObject group = model.groupObjects.get(g);
            List<String> mats = groupFaceMaterials.get(g);
            if (group.faces.size() != mats.size()) {
                throw new DetailLoadException("DETAIL_FACE_MISMATCH",
                        "Group " + group.name + " parsed faces " + group.faces.size() + " != OBJ faces "
                                + mats.size() + " on " + modelPath);
            }
            float[] packed = new float[3 * mats.size()];
            for (int f = 0; f < mats.size(); f++) {
                Face face = group.faces.get(f);
                if (face.vertices == null || face.vertices.length < 3 || face.faceNormal == null) {
                    throw new DetailLoadException("DETAIL_FACE_MALFORMED",
                            "Face without valid vertices/normal in " + modelPath + " group " + group.name);
                }
                parsedTriangles += (face.vertices.length - 2);
                String mat = mats.get(f);
                float[] kd = mat == null ? null : kdByMaterial.get(mat);
                if (kd == null) {
                    throw new DetailLoadException("MISSING_KD",
                            "Face material " + mat + " has no Kd colour in " + modelPath);
                }
                packed[3 * f] = kd[0];
                packed[3 * f + 1] = kd[1];
                packed[3 * f + 2] = kd[2];
            }
            colorsByGroup.add(packed);
        }
        if (parsedTriangles != descriptor.getExpectedTriangles()
                || parsedTriangles <= 0 || parsedTriangles > VariableBudget.FRAGMENT_CAP) {
            throw new DetailLoadException("TRIANGLE_COUNT_MISMATCH",
                    "Model " + modelPath + " parsed triangulated count " + parsedTriangles
                            + " != descriptor expectedTriangles " + descriptor.getExpectedTriangles()
                            + " or above fragment cap " + VariableBudget.FRAGMENT_CAP);
        }

        int list = compileDetailList(model, colorsByGroup, modelPath);
        if (list <= 0) {
            throw new DetailLoadException("DETAIL_LIST_COMPILE",
                    "Display list compile failed for " + modelPath);
        }
        return new DetailModel(list, parsedTriangles);
    }

    private static List<List<String>> scanGroupFaceMaterials(String objText) throws DetailLoadException {
        List<List<String>> groups = new ArrayList<List<String>>();
        List<String> currentGroup = null;
        String currentMat = null;
        for (String raw : objText.split("\\r?\\n")) {
            String line = raw.replaceAll("\\s+", " ").trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("usemtl ")) {
                currentMat = line.substring(line.indexOf(' ') + 1);
            } else if (line.startsWith("f ")) {
                if (currentGroup == null) {
                    throw new DetailLoadException("DETAIL_GROUP_MISSING",
                            "OBJ face appears before any o/g group");
                }
                currentGroup.add(currentMat);
            } else if (line.startsWith("o ") || line.startsWith("g ")) {
                if (currentGroup != null) {
                    groups.add(currentGroup);
                }
                currentGroup = new ArrayList<String>();
            }
        }
        if (currentGroup != null) {
            groups.add(currentGroup);
        }
        return groups;
    }

    private static Map<String, float[]> readMtlKd(String objAsset) throws DetailLoadException {
        int slash = objAsset.lastIndexOf('/');
        String dir = slash >= 0 ? objAsset.substring(0, slash + 1) : "";
        String file = objAsset.substring(objAsset.lastIndexOf('/') + 1);
        int dot = file.lastIndexOf('.');
        String stem = dot >= 0 ? file.substring(0, dot) : file;
        String mtlAsset = dir + stem + ".mtl";
        String mtlText = readAssetText(mtlAsset);
        if (mtlText == null || mtlText.trim().isEmpty()) {
            throw new DetailLoadException("MISSING_MTL", "MTL missing: " + mtlAsset);
        }
        Map<String, float[]> kdByMaterial = new HashMap<String, float[]>();
        String current = null;
        for (String raw : mtlText.split("\\r?\\n")) {
            String line = raw.replaceAll("\\s+", " ").trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("newmtl ")) {
                current = line.substring(line.indexOf(' ') + 1);
            } else if (line.startsWith("Kd ") && current != null) {
                String[] parts = line.substring(3).trim().split(" ");
                if (parts.length < 3) {
                    throw new DetailLoadException("MISSING_KD",
                            "Malformed Kd for " + current + " in " + mtlAsset);
                }
                try {
                    kdByMaterial.put(current, new float[]{Float.parseFloat(parts[0]),
                            Float.parseFloat(parts[1]), Float.parseFloat(parts[2])});
                } catch (NumberFormatException e) {
                    throw new DetailLoadException("MISSING_KD",
                            "Non-numeric Kd for " + current + " in " + mtlAsset);
                }
            }
        }
        return kdByMaterial;
    }

    private static int compileDetailList(WavefrontObject model, List<float[]> colorsByGroup,
                                         String modelPath) throws DetailLoadException {
        int list = GLAllocation.generateDisplayLists(1);
        if (list <= 0) {
            throw new DetailLoadException("DETAIL_LIST_COMPILE",
                    "GLAllocation returned invalid display list id for " + modelPath);
        }
        GlStateManager.glNewList(list, GL11.GL_COMPILE);
        try {
            for (int g = 0; g < model.groupObjects.size(); g++) {
                GroupObject group = model.groupObjects.get(g);
                if (group.faces.isEmpty() || group.glDrawingMode == -1) {
                    continue;
                }
                float[] colors = colorsByGroup.get(g);
                GL11.glBegin(group.glDrawingMode);
                for (int f = 0; f < group.faces.size(); f++) {
                    Face face = group.faces.get(f);
                    GL11.glColor3f(colors[3 * f], colors[3 * f + 1], colors[3 * f + 2]);
                    GL11.glNormal3f(face.faceNormal.x, face.faceNormal.y, face.faceNormal.z);
                    for (int i = 0; i < face.vertices.length; i++) {
                        Vertex v = face.vertices[i];
                        GL11.glVertex3f(v.x, v.y, v.z);
                    }
                }
                GL11.glEnd();
            }
            GlStateManager.glEndList();
            return list;
        } catch (RuntimeException e) {
            safeEndAndDeleteList(list);
            throw new DetailLoadException("DETAIL_LIST_COMPILE",
                    "Failed compiling detail list for " + modelPath + ": " + e);
        }
    }

    private static int compileRunMesh(ParametricMesh mesh) throws DetailLoadException {
        if (mesh == null || mesh.triangleCount() == 0) {
            return 0;
        }
        int list = GLAllocation.generateDisplayLists(1);
        if (list <= 0) {
            throw new DetailLoadException("RUN_LIST_COMPILE", "Invalid display list id for run mesh");
        }
        GlStateManager.glNewList(list, GL11.GL_COMPILE);
        try {
            GL11.glBegin(GL11.GL_TRIANGLES);
            for (ParametricMesh.Triangle t : mesh.getTriangles()) {
                GL11.glColor3f((float) t.getR(), (float) t.getG(), (float) t.getB());
                GL11.glNormal3f((float) t.getNx(), (float) t.getNy(), (float) t.getNz());
                GL11.glVertex3d(t.getAx(), t.getAy(), t.getAz());
                GL11.glVertex3d(t.getBx(), t.getBy(), t.getBz());
                GL11.glVertex3d(t.getCx(), t.getCy(), t.getCz());
            }
            GL11.glEnd();
            GlStateManager.glEndList();
            return list;
        } catch (RuntimeException e) {
            safeEndAndDeleteList(list);
            throw new DetailLoadException("RUN_LIST_COMPILE", "Run mesh list compile failed: " + e);
        }
    }

    private static void safeEndAndDeleteList(int list) {
        try {
            GlStateManager.glEndList();
        } catch (RuntimeException ignored) {
            // List recording already aborted; deletion below still releases the handle.
        }
        deleteLists(list, 0, 0);
    }

    private static void deleteLists(int a, int b, int c) {
        int[] ids = {a, b, c};
        for (int id : ids) {
            if (id != 0) {
                try {
                    GLAllocation.deleteDisplayLists(id);
                } catch (RuntimeException ignored) {
                    // Never let handle cleanup throw into a tick or render pass.
                }
            }
        }
    }

    boolean drawTurret(TileTurret turret, double x, double y, double z) {
        HostState host = hosts.get(Long.valueOf(turret.getPos().toLong()));
        if (host == null || host.family != VariableFamily.TURRET || !host.gate.isActive()
                || host.composition == null) {
            return false;
        }
        if (controllerFamilyAt(world, turret.getPos()) != VariableFamily.TURRET) {
            return false;
        }
        float yaw = (float) turret.getMechanism().getYaw();
        float pitch = (float) turret.getMechanism().getPitch();
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x + 0.5D, y + 0.5D, z + 0.5D);
            drawFrameGroup(host, SocketFrame.CHASSIS, 0.0F, 0.0F);
            drawFrameGroup(host, SocketFrame.YAW, yaw, 0.0F);
            drawFrameGroup(host, SocketFrame.PITCH, yaw, pitch);
            return true;
        } finally {
            GlStateManager.enableTexture2D();
            GlStateManager.color(1F, 1F, 1F, 1F);
            GlStateManager.popMatrix();
        }
    }

    boolean drawBank(TileEntity tile, double x, double y, double z) {
        HostState host = hosts.get(Long.valueOf(tile.getPos().toLong()));
        if (host == null || !host.gate.isActive() || host.composition == null) {
            return false;
        }
        if (host.family == VariableFamily.HYPERDRIVE
                && !(tile instanceof TileHyperdriveGenerator)) {
            return false;
        }
        if (host.family == VariableFamily.JUMP_CAPACITOR
                && !(tile instanceof TileJumpCapacitor)) {
            return false;
        }
        if (host.family != VariableFamily.HYPERDRIVE && host.family != VariableFamily.JUMP_CAPACITOR) {
            return false;
        }
        if (controllerFamilyAt(world, tile.getPos()) != host.family) {
            return false;
        }
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x + 0.5D, y + 0.5D, z + 0.5D);
            drawFrameGroup(host, SocketFrame.CHASSIS, 0.0F, 0.0F);
            return true;
        } finally {
            GlStateManager.enableTexture2D();
            GlStateManager.color(1F, 1F, 1F, 1F);
            GlStateManager.popMatrix();
        }
    }

    private void drawFrameGroup(HostState host, SocketFrame frame, float yaw, float pitch) {
        GeneratedComposition comp = host.composition;
        ParametricMesh runMesh = comp.runMeshForFrame(frame);
        int runList = frame == SocketFrame.CHASSIS ? host.chassisList
                : frame == SocketFrame.YAW ? host.yawList : host.pitchList;
        boolean hasRun = runMesh.triangleCount() > 0 && runList > 0;

        GlStateManager.pushMatrix();
        try {
            if (frame == SocketFrame.YAW || frame == SocketFrame.PITCH) {
                GlStateManager.rotate(-yaw, 0.0F, 1.0F, 0.0F);
            }
            if (frame == SocketFrame.PITCH) {
                GlStateManager.rotate(pitch, 1.0F, 0.0F, 0.0F);
            }
            if (hasRun) {
                GlStateManager.color(1F, 1F, 1F, 1F);
                GlStateManager.disableTexture2D();
                GlStateManager.callList(runList);
            }
            for (GeneratedSocket s : comp.getSockets()) {
                if (!s.isRun() && s.getSocket().getFrame() == frame) {
                    DetailModel dm = details.get(s.getOutcome().getModel());
                    if (dm != null) {
                        drawDetailSocket(s.getSocket(), dm.listId);
                    }
                }
            }
        } finally {
            GlStateManager.enableTexture2D();
            GlStateManager.color(1F, 1F, 1F, 1F);
            GlStateManager.popMatrix();
        }
    }

    private void drawDetailSocket(SocketSpec socket, int detailListId) {
        double[] t = socket.getTranslation();
        double[] right = socket.getRight();
        double[] up = socket.getUp();
        double[] forward = socket.getForward();

        basisBuffer.clear();
        basisBuffer.put((float) right[0]).put((float) right[1]).put((float) right[2]).put(0F);
        basisBuffer.put((float) up[0]).put((float) up[1]).put((float) up[2]).put(0F);
        basisBuffer.put((float) forward[0]).put((float) forward[1]).put((float) forward[2]).put(0F);
        basisBuffer.put(0F).put(0F).put(0F).put(1F);
        basisBuffer.flip();

        GL11.glPushMatrix();
        try {
            GL11.glTranslated(t[0], t[1], t[2]);
            GL11.glMultMatrix(basisBuffer);
            GlStateManager.disableTexture2D();
            GlStateManager.color(1F, 1F, 1F, 1F);
            GlStateManager.callList(detailListId);
        } finally {
            GlStateManager.enableTexture2D();
            GL11.glPopMatrix();
        }
    }

    void disposeChunk(int chunkX, int chunkZ) {
        List<HostState> toRemove = new ArrayList<HostState>();
        for (HostState host : hosts.values()) {
            if ((host.controllerPos.getX() >> 4) == chunkX
                    && (host.controllerPos.getZ() >> 4) == chunkZ) {
                toRemove.add(host);
            }
        }
        for (HostState host : toRemove) {
            removeHost(host);
        }
        if (!toRemove.isEmpty()) {
            rebuildSuppression();
        }
    }

    private void removeHost(HostState host) {
        int[] previousBox = host.suppressedBox;
        host.gate.reset();
        deleteLists(host.chassisList, host.yawList, host.pitchList);
        host.chassisList = 0;
        host.yawList = 0;
        host.pitchList = 0;
        host.composition = null;
        host.suppressedBox = null;
        hosts.remove(Long.valueOf(host.controllerKey));
        rebuildSuppression();
        markBoxes(previousBox, null, host.walkBox);
    }

    void reloadCachesKeepingNotices() {
        boolean anyChanged = false;
        List<HostState> all = new ArrayList<HostState>(hosts.values());
        for (HostState host : all) {
            if (host.gate.isActive() || host.composition != null || host.chassisList != 0
                    || host.yawList != 0 || host.pitchList != 0) {
                invalidateHost(host.controllerKey, "TEXTURE_STITCH_RELOAD");
                anyChanged = true;
            }
        }
        for (DetailModel dm : details.values()) {
            deleteLists(dm.listId, 0, 0);
        }
        details.clear();
        catalogue = null;
        generator = null;
        fragmentsLibrary = null;
        catalogueFailed = false;
        for (HostState host : all) {
            host.failedForCurrentNotice = false;
        }
        if (anyChanged) {
            rebuildSuppression();
        }
    }

    void closeAll() {
        for (HostState host : new ArrayList<HostState>(hosts.values())) {
            removeHost(host);
        }
        hosts.clear();
        deferredNotices.clear();
        for (DetailModel dm : details.values()) {
            deleteLists(dm.listId, 0, 0);
        }
        details.clear();
        suppressedSnapshot = Collections.emptySet();
        WorldRuntime.remove(world, VariableCompositionWorldPart.class);
    }

    private void rebuildSuppression() {
        Set<Long> next = new HashSet<Long>();
        for (HostState host : hosts.values()) {
            Set<Long> hostPositions = new HashSet<Long>();
            if (host.gate.isActive() && host.composition != null) {
                for (GeneratedSocket s : host.composition.getSockets()) {
                    for (CompositionMemberCell c : s.getSourceCells()) {
                        BlockPos p = host.controllerPos.add(c.getDx(), c.getDy(), c.getDz());
                        hostPositions.add(Long.valueOf(p.toLong()));
                    }
                }
            }
            next.addAll(hostPositions);
            host.suppressedBox = boundsForPackedPositions(hostPositions);
        }
        suppressedSnapshot = Collections.unmodifiableSet(next);
    }

    private void markBoxes(int[] a, int[] b, int[] c) {
        int[] union = unionBox(a, b);
        union = unionBox(union, c);
        if (union == null) {
            return;
        }
        world.markBlockRangeForRenderUpdate(union[0] - 1, union[1] - 1, union[2] - 1,
                union[3] + 1, union[4] + 1, union[5] + 1);
    }

    private static int[] unionBox(int[] a, int[] b) {
        if (a == null) {
            return b == null ? null : new int[]{b[0], b[1], b[2], b[3], b[4], b[5]};
        }
        if (b == null) {
            return new int[]{a[0], a[1], a[2], a[3], a[4], a[5]};
        }
        return new int[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
                Math.max(a[3], b[3]), Math.max(a[4], b[4]), Math.max(a[5], b[5])};
    }

    private static int[] boundsForCells(BlockPos origin, List<CompositionMemberCell> cells) {
        int minX = origin.getX(), minY = origin.getY(), minZ = origin.getZ();
        int maxX = minX, maxY = minY, maxZ = minZ;
        for (CompositionMemberCell c : cells) {
            minX = Math.min(minX, origin.getX() + c.getDx());
            minY = Math.min(minY, origin.getY() + c.getDy());
            minZ = Math.min(minZ, origin.getZ() + c.getDz());
            maxX = Math.max(maxX, origin.getX() + c.getDx());
            maxY = Math.max(maxY, origin.getY() + c.getDy());
            maxZ = Math.max(maxZ, origin.getZ() + c.getDz());
        }
        return new int[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    private static int[] boundsForPackedPositions(Set<Long> packedPositions) {
        if (packedPositions.isEmpty()) {
            return null;
        }
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Long key : packedPositions) {
            BlockPos p = BlockPos.fromLong(key.longValue());
            minX = Math.min(minX, p.getX());
            minY = Math.min(minY, p.getY());
            minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX());
            maxY = Math.max(maxY, p.getY());
            maxZ = Math.max(maxZ, p.getZ());
        }
        return new int[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    private static List<CompositionMemberCell> walkReplicaCells(World world, BlockPos cpos,
                                                               VariableFamily family) {
        if (family == VariableFamily.TURRET) {
            return CompositionRevisionSync.turretCells(world, cpos,
                    GunAssembly.scan(world, cpos).getMemberCells());
        }
        ComponentScan.Result scan = CompositionRevisionSync.scanBank(world, cpos, family);
        return CompositionRevisionSync.bankCells(world, cpos, scan, family);
    }

    private boolean tileMatchesFamily(BlockPos pos, VariableFamily family) {
        TileEntity tile = world.getTileEntity(pos);
        if (family == VariableFamily.TURRET) {
            return tile instanceof TileTurret;
        }
        if (family == VariableFamily.HYPERDRIVE) {
            return tile instanceof TileHyperdriveGenerator;
        }
        if (family == VariableFamily.JUMP_CAPACITOR) {
            return tile instanceof TileJumpCapacitor;
        }
        return false;
    }

    private static VariableFamily controllerFamilyAt(World world, BlockPos pos) {
        if (world == null || pos == null || !world.isBlockLoaded(pos)) {
            return null;
        }
        IBlockState state = world.getBlockState(pos);
        String id = state.getBlock().getRegistryName() == null ? ""
                : state.getBlock().getRegistryName().toString();
        if (VariableFamily.TURRET.getControllerId().equals(id)) {
            return VariableFamily.TURRET;
        }
        if (VariableFamily.HYPERDRIVE.getControllerId().equals(id)) {
            return VariableFamily.HYPERDRIVE;
        }
        if (VariableFamily.JUMP_CAPACITOR.getControllerId().equals(id)) {
            return VariableFamily.JUMP_CAPACITOR;
        }
        return null;
    }

    private static int chassisTrianglesAt(World world, BlockPos pos) {
        IBlockState state = world.getBlockState(pos);
        IBakedModel model = Minecraft.getMinecraft().getBlockRendererDispatcher()
                .getModelForState(state);
        int total = 0;
        total += quadListTriangles(model.getQuads(state, null, 0L));
        for (EnumFacing side : EnumFacing.VALUES) {
            total += quadListTriangles(model.getQuads(state, side, 0L));
        }
        return total;
    }

    private static int quadListTriangles(List<BakedQuad> quads) {
        if (quads == null) {
            return 0;
        }
        int tris = 0;
        for (BakedQuad q : quads) {
            int stride = q.getFormat().getIntegerSize();
            int vertices = stride > 0 ? q.getVertexData().length / stride : 0;
            if (vertices >= 3) {
                tris += (vertices - 2);
            }
        }
        return tris;
    }

    private static String readAssetText(String assetPath) {
        if (assetPath == null || !assetPath.startsWith("assets/")) {
            return null;
        }
        String rel = assetPath.substring("assets/".length());
        int slash = rel.indexOf('/');
        if (slash <= 0 || slash == rel.length() - 1) {
            return null;
        }
        String domain = rel.substring(0, slash);
        String path = rel.substring(slash + 1);
        try {
            ResourceLocation rl = new ResourceLocation(domain, path);
            StringBuilder sb = new StringBuilder();
            try (InputStream in = Minecraft.getMinecraft().getResourceManager().getResource(rl)
                    .getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in,
                         StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
