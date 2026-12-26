package dev.stannismod.stellurgy.client.render.socket;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.backwardCompat.Face;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.TextureCoordinate;
import dev.stannismod.stellurgy.backwardCompat.Vertex;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.ModelResourceLoader;
import dev.stannismod.stellurgy.client.render.socket.variable.VariableDetailCatalogue;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TilePlaceholder;
import dev.stannismod.stellurgy.libvulpes.util.Vector3F;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.apache.logging.log4j.LogManager;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Client-lifetime socket composition and GPU handle owner shared by the fixed-machine pilot TESRs.
 * Constructed once in ClientProxy.registerRenderers and passed to each pilot TESR as a final instance
 * field; all mutable caches and handle tables live on instance fields of this object or its per-host
 * states. Every method runs on the client render thread with an OpenGL context current.
 */
public final class SocketRenderContext {

    private final PartVisualResolver partResolver;
    private final SocketFragmentLibrary fragmentLibrary;
    private final Map<String, MachineVisualSpec> specsByMachineId = new LinkedHashMap<String, MachineVisualSpec>();
    private final Map<String, DetailGeometry> detailGeometries = new HashMap<String, DetailGeometry>();
    private final Set<String> failedDetailGeometries = new HashSet<String>();
    private final Map<BlockPos, HostSocketState> hostsByPos = new HashMap<BlockPos, HostSocketState>();
    private final Set<String> reportedOnceKeys = new HashSet<String>();
    private final FloatBuffer basisBuffer = GLAllocation.createDirectFloatBuffer(16);
    private Object worldIdentity;

    public SocketRenderContext() {
        this.fragmentLibrary = loadSocketFragments();
        this.partResolver = new PartVisualResolver(fragmentLibrary.getParts());
        loadMachineSpecs();
    }

    /**
     * Draws the host's cached chassis group and each resolved socket detail under the caller's current
     * model-local chassis matrix (chassis swatch texture already bound by the TESR). Called only after
     * the TESR's canRender() guard, so an unready host draws neither chassis nor socket detail here.
     */
    public void renderSockets(TileMultiBlock controller, WavefrontObject model) {
        if (controller == null || model == null) {
            return;
        }
        World world = controller.getWorld();
        if (world == null) {
            return;
        }
        BlockPos pos = controller.getPos();
        IBlockState controllerState = world.getBlockState(pos);
        Block block = controllerState.getBlock();
        ResourceLocation blockName = block == null ? null : block.getRegistryName();
        String machineId = blockName == null ? null : blockName.toString();
        MachineVisualSpec spec = machineId == null ? null : specsByMachineId.get(machineId);
        if (spec == null) {
            return;
        }

        if (world != worldIdentity) {
            disposeAllHosts();
            worldIdentity = world;
        }

        HostSocketState state = hostsByPos.get(pos);
        if (state == null || state.spec != spec || state.chassisModel != model) {
            if (state != null) {
                state.coordinator.close();
            }
            state = new HostSocketState(spec, model, controller.getControllerOffset(), pos);
            hostsByPos.put(pos, state);
        }

        Map<String, SocketPartOutcome> outcomes = new LinkedHashMap<String, SocketPartOutcome>();
        List<String> referencedModels = new ArrayList<String>();
        Vector3F<Integer> offset = state.controllerOffset;
        EnumFacing front = controller.getFrontDirection(controllerState);
        for (SocketSpec socket : spec.getSockets()) {
            SocketPartOutcome outcome;
            String fragmentFailure = fragmentInterfaceFailure(socket);
            if (fragmentFailure != null) {
                outcome = SocketPartOutcome.failed(machineId, socket.getId(), null, fragmentFailure);
            } else if (offset == null || front == null || front.getAxis() == EnumFacing.Axis.Y) {
                outcome = SocketPartOutcome.failed(machineId, socket.getId(), null,
                        SocketPartOutcome.REASON_EMPTY_OCCUPANT);
            } else {
                int[] cell = socket.getCell();
                BlockPos cellPos = TileMultiBlock.structureCellPosition(pos, cell[0], cell[1], cell[2], offset, front);
                TileEntity tileEntity = world.getTileEntity(cellPos);
                boolean isPlaceholder = tileEntity instanceof TilePlaceholder;
                TilePlaceholder placeholder = isPlaceholder ? (TilePlaceholder) tileEntity : null;
                boolean masterMatches = placeholder != null && pos.equals(placeholder.getMasterPos());
                outcome = SocketOccupantResolver.resolve(machineId, socket, isPlaceholder, masterMatches,
                        placeholder == null ? null : placeholder.getReplacedState(), partResolver);
            }
            outcomes.put(socket.getId(), outcome);
            if (outcome.isSuccess()) {
                referencedModels.add(outcome.getModel());
            }
        }

        SocketSnapshot snapshot = state.tracker.advance((long) spec.getVersion(), outcomes);
        state.failureReporter.reportIfNewRevision(snapshot, state.failureSink);
        state.coordinator.renderPass(world, snapshot.getRevision(), referencedModels);

        Integer chassisHandle = state.coordinator.getChassisHandle();
        if (chassisHandle != null) {
            drawCachedChassis(chassisHandle.intValue());
        }

        for (SocketSpec socket : spec.getSockets()) {
            SocketPartOutcome outcome = outcomes.get(socket.getId());
            Integer detailHandle = outcome != null && outcome.isSuccess()
                    ? state.coordinator.getDetailHandle(outcome.getModel()) : null;
            drawSocketDetail(socket, outcome, detailHandle);
        }

        GlStateManager.resetColor();
        GlStateManager.color(1F, 1F, 1F, 1F);
        GlStateManager.enableTexture2D();
    }

    private void drawCachedChassis(int chassisListId) {
        GlStateManager.color(1F, 1F, 1F, 1F);
        GlStateManager.enableTexture2D();
        GlStateManager.callList(chassisListId);
    }

    /**
     * Draws one socket's resolved detail model at its declared basis inside the model-local chassis
     * frame, or draws nothing when the occupant is empty, unresolved or its handle is unavailable.
     */
    private void drawSocketDetail(SocketSpec socket, SocketPartOutcome outcome, Integer detailHandle) {
        if (socket == null || outcome == null || !outcome.isSuccess() || detailHandle == null) {
            return;
        }
        double[] t = socket.getTranslation();
        double[] right = socket.getRight();
        double[] up = socket.getUp();
        double[] forward = socket.getForward();

        // Column-major basis [right | up | forward | 0] maps detail [0,1]^3 by mapLocal into its cell box.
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
            GlStateManager.callList(detailHandle.intValue());
        } finally {
            GlStateManager.enableTexture2D();
            GL11.glPopMatrix();
        }
    }

    private void disposeAllHosts() {
        for (HostSocketState state : hostsByPos.values()) {
            state.coordinator.close();
        }
        hostsByPos.clear();
    }

    private final class HostSocketState {
        final MachineVisualSpec spec;
        final WavefrontObject chassisModel;
        final Vector3F<Integer> controllerOffset;
        final BlockPos pos;
        final SocketRenderCacheCoordinator<Integer> coordinator;
        final SocketRevisionTracker tracker;
        final CompositionFailureReporter failureReporter = new CompositionFailureReporter();
        final CompositionFailureReporter.FailureSink failureSink;

        HostSocketState(MachineVisualSpec spec, WavefrontObject chassisModel,
                        Vector3F<Integer> controllerOffset, BlockPos pos) {
            this.spec = spec;
            this.chassisModel = chassisModel;
            this.controllerOffset = controllerOffset;
            this.pos = pos;
            this.tracker = new SocketRevisionTracker(spec.getSockets());
            this.failureSink = new CompositionFailureReporter.FailureSink() {
                @Override
                public void warn(String message) {
                    LogManager.getLogger(Constants.modId).warn("Socket composition on " + spec.getMachine()
                            + " at " + HostSocketState.this.pos + ": " + message);
                }
            };
            this.coordinator = new SocketRenderCacheCoordinator<Integer>(new SocketRenderCacheCoordinator.HandlePort<Integer>() {
                @Override
                public Integer createChassis() {
                    return compileChassisList(chassisModel, HostSocketState.this.spec.getChassisGroup());
                }

                @Override
                public Integer createDetail(String modelPath) {
                    DetailGeometry geometry = detailGeometry(modelPath);
                    return geometry == null ? null : compileDetailList(geometry, modelPath);
                }

                @Override
                public void delete(Integer handle) {
                    if (handle != null) {
                        GLAllocation.deleteDisplayLists(handle.intValue());
                    }
                }
            });
        }
    }

    private final class DetailGeometry {
        final WavefrontObject model;
        final List<float[]> faceColorsByGroup;

        DetailGeometry(WavefrontObject model, List<float[]> faceColorsByGroup) {
            this.model = model;
            this.faceColorsByGroup = faceColorsByGroup;
        }
    }

    private DetailGeometry detailGeometry(String modelPath) {
        if (failedDetailGeometries.contains(modelPath)) {
            return null;
        }
        DetailGeometry cached = detailGeometries.get(modelPath);
        if (cached != null) {
            return cached;
        }
        DetailGeometry loaded = loadDetailGeometry(modelPath);
        if (loaded == null) {
            failedDetailGeometries.add(modelPath);
            return null;
        }
        detailGeometries.put(modelPath, loaded);
        return loaded;
    }

    private DetailGeometry loadDetailGeometry(String modelPath) {
        final ResourceLocation objLocation;
        try {
            objLocation = new ResourceLocation(modelPath);
        } catch (RuntimeException e) {
            errorOnce("detail-path:" + modelPath, "Invalid detail model location " + modelPath, e);
            return null;
        }
        WavefrontObject model = ModelResourceLoader.load(objLocation);

        InputStream objStream = openAsset(objLocation);
        if (objStream == null) {
            errorOnce("detail-obj-missing:" + modelPath, "Detail OBJ text missing: " + objLocation, null);
            return null;
        }
        List<String> objLines = readLines(objStream);
        if (objLines == null) {
            errorOnce("detail-obj-read:" + modelPath, "Failed reading detail OBJ text: " + objLocation, null);
            return null;
        }

        String mtlName = null;
        String currentMaterial = null;
        List<String> currentGroupMaterials = null;
        List<List<String>> groupFaceMaterials = new ArrayList<List<String>>();
        for (String rawLine : objLines) {
            String line = rawLine.replaceAll("\\s+", " ").trim();
            if (line.startsWith("mtllib ")) {
                if (mtlName == null) {
                    mtlName = line.substring(line.indexOf(' ') + 1);
                }
            } else if (line.startsWith("usemtl ")) {
                currentMaterial = line.substring(line.indexOf(' ') + 1);
            } else if (line.startsWith("f ")) {
                if (currentGroupMaterials == null) {
                    currentGroupMaterials = new ArrayList<String>();
                }
                currentGroupMaterials.add(currentMaterial);
            } else if (line.startsWith("g ") || line.startsWith("o ")) {
                String groupName = line.substring(line.indexOf(' ') + 1);
                if (groupName.length() > 0) {
                    if (currentGroupMaterials != null) {
                        groupFaceMaterials.add(currentGroupMaterials);
                    }
                    currentGroupMaterials = new ArrayList<String>();
                }
            }
        }
        if (currentGroupMaterials != null) {
            groupFaceMaterials.add(currentGroupMaterials);
        }

        if (groupFaceMaterials.size() != model.groupObjects.size()) {
            errorOnce("detail-groups:" + modelPath, "Detail OBJ group count mismatch on " + modelPath
                    + ": parsed " + model.groupObjects.size() + " vs material scan " + groupFaceMaterials.size(), null);
            return null;
        }
        for (int g = 0; g < model.groupObjects.size(); g++) {
            if (groupFaceMaterials.get(g).size() != model.groupObjects.get(g).faces.size()) {
                errorOnce("detail-faces:" + modelPath, "Detail OBJ face count mismatch in group "
                        + model.groupObjects.get(g).name + " of " + modelPath, null);
                return null;
            }
        }

        String objPath = objLocation.getResourcePath();
        int slash = objPath.lastIndexOf('/');
        String mtlDir = slash >= 0 ? objPath.substring(0, slash + 1) : "";
        if (mtlName == null || mtlName.trim().isEmpty()) {
            errorOnce("detail-mtl-lib:" + modelPath, "Detail OBJ declares no mtllib: " + modelPath, null);
            return null;
        }
        ResourceLocation mtlLocation = new ResourceLocation(objLocation.getResourceDomain(), mtlDir + mtlName);
        Map<String, float[]> kdByMaterial = loadMtlKdColors(mtlLocation, modelPath);
        if (kdByMaterial == null) {
            return null;
        }

        List<float[]> colorsByGroup = new ArrayList<float[]>(model.groupObjects.size());
        for (int g = 0; g < model.groupObjects.size(); g++) {
            List<String> mats = groupFaceMaterials.get(g);
            float[] packed = new float[3 * mats.size()];
            for (int f = 0; f < mats.size(); f++) {
                String matName = mats.get(f);
                float[] kd = matName == null ? null : kdByMaterial.get(matName);
                if (kd == null) {
                    errorOnce("detail-kd:" + modelPath + ":" + matName, "Detail model " + modelPath
                            + " face uses material " + matName + " without an authored Kd colour; refusing detail draw", null);
                    return null;
                }
                packed[3 * f] = kd[0];
                packed[3 * f + 1] = kd[1];
                packed[3 * f + 2] = kd[2];
            }
            colorsByGroup.add(packed);
        }
        return new DetailGeometry(model, colorsByGroup);
    }

    private Map<String, float[]> loadMtlKdColors(ResourceLocation mtlLocation, String modelPath) {
        InputStream mtlStream = openAsset(mtlLocation);
        if (mtlStream == null) {
            errorOnce("detail-mtl-missing:" + modelPath, "Detail MTL missing: " + mtlLocation
                    + " for " + modelPath, null);
            return null;
        }
        List<String> lines = readLines(mtlStream);
        if (lines == null) {
            errorOnce("detail-mtl-read:" + modelPath, "Failed reading detail MTL: " + mtlLocation, null);
            return null;
        }
        Map<String, float[]> kdByMaterial = new HashMap<String, float[]>();
        String currentMtl = null;
        for (String rawLine : lines) {
            String line = rawLine.replaceAll("\\s+", " ").trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("newmtl ")) {
                currentMtl = line.substring(line.indexOf(' ') + 1);
            } else if (line.startsWith("Kd ") && currentMtl != null) {
                String[] parts = line.substring(3).trim().split(" ");
                if (parts.length < 3) {
                    errorOnce("detail-kd-format:" + modelPath + ":" + currentMtl,
                            "Malformed Kd line for material " + currentMtl + " in " + mtlLocation, null);
                    return null;
                }
                try {
                    kdByMaterial.put(currentMtl, new float[]{
                            Float.parseFloat(parts[0]), Float.parseFloat(parts[1]), Float.parseFloat(parts[2])});
                } catch (NumberFormatException e) {
                    errorOnce("detail-kd-number:" + modelPath + ":" + currentMtl,
                            "Non-numeric Kd for material " + currentMtl + " in " + mtlLocation, e);
                    return null;
                }
            }
        }
        return kdByMaterial;
    }

    private Integer compileChassisList(WavefrontObject model, String chassisGroup) {
        GroupObject hull = null;
        for (GroupObject group : model.groupObjects) {
            if (group != null && chassisGroup.equalsIgnoreCase(group.name)) {
                hull = group;
                break;
            }
        }
        if (hull == null || hull.faces.isEmpty() || hull.glDrawingMode == -1) {
            return null;
        }
        int list = GLAllocation.generateDisplayLists(1);
        GlStateManager.glNewList(list, GL11.GL_COMPILE);
        try {
            emitTexturedGroup(hull);
            GlStateManager.glEndList();
            return list;
        } catch (RuntimeException e) {
            safeEndAndDeleteList(list);
            errorOnce("chassis-list-compile:" + chassisGroup,
                    "Failed compiling cached chassis group " + chassisGroup, e);
            return null;
        }
    }

    private Integer compileDetailList(DetailGeometry geometry, String modelPath) {
        int list = GLAllocation.generateDisplayLists(1);
        GlStateManager.glNewList(list, GL11.GL_COMPILE);
        try {
            for (int g = 0; g < geometry.model.groupObjects.size(); g++) {
                GroupObject group = geometry.model.groupObjects.get(g);
                if (group.faces.isEmpty() || group.glDrawingMode == -1) {
                    continue;
                }
                float[] colors = geometry.faceColorsByGroup.get(g);
                GL11.glBegin(group.glDrawingMode);
                for (int f = 0; f < group.faces.size(); f++) {
                    Face face = group.faces.get(f);
                    GL11.glColor3f(colors[3 * f], colors[3 * f + 1], colors[3 * f + 2]);
                    for (int i = 0; i < face.vertices.length; i++) {
                        if (face.faceNormal != null) {
                            GL11.glNormal3f(face.faceNormal.x, face.faceNormal.y, face.faceNormal.z);
                        }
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
            errorOnce("detail-list-compile:" + modelPath, "Failed compiling detail model " + modelPath, e);
            return null;
        }
    }

    private void safeEndAndDeleteList(int list) {
        try {
            GlStateManager.glEndList();
        } catch (RuntimeException ignored) {
            // The failed compile already aborted list recording; deletion below still releases the id.
        }
        try {
            GLAllocation.deleteDisplayLists(list);
        } catch (RuntimeException ignored) {
            // Never let cleanup failure escape into a tile render pass.
        }
    }

    /** Immediate-mode twin of GroupObject.render: identical UV inset and face normals inside a GL list. */
    private void emitTexturedGroup(GroupObject group) {
        GL11.glBegin(group.glDrawingMode);
        for (Face face : group.faces) {
            boolean hasUv = face.textureCoordinates != null && face.textureCoordinates.length > 0;
            float averageU = 0F;
            float averageV = 0F;
            if (hasUv) {
                for (TextureCoordinate tc : face.textureCoordinates) {
                    averageU += tc.u;
                    averageV += tc.v;
                }
                averageU /= face.textureCoordinates.length;
                averageV /= face.textureCoordinates.length;
            }
            for (int i = 0; i < face.vertices.length; i++) {
                if (hasUv) {
                    float offsetU = 0.0005F;
                    float offsetV = 0.0005F;
                    if (face.textureCoordinates[i].u > averageU) {
                        offsetU = -offsetU;
                    }
                    if (face.textureCoordinates[i].v > averageV) {
                        offsetV = -offsetV;
                    }
                    TextureCoordinate tc = face.textureCoordinates[i];
                    GL11.glTexCoord2f(tc.u + offsetU, tc.v + offsetV);
                }
                if (face.faceNormal != null) {
                    GL11.glNormal3f(face.faceNormal.x, face.faceNormal.y, face.faceNormal.z);
                }
                Vertex v = face.vertices[i];
                GL11.glVertex3f(v.x, v.y, v.z);
            }
        }
        GL11.glEnd();
    }

    private SocketFragmentLibrary loadSocketFragments() {
        String indexText = readAssetText(new ResourceLocation("stellurgy", "machine_visuals/socket_fragments.json"));
        if (indexText == null || indexText.trim().isEmpty()) {
            errorOnce("socket-fragments-index-missing",
                    "Socket fragment index unavailable - fixed socket fragments disabled", null);
            return SocketFragmentLibrary.empty();
        }
        final List<String> ids;
        try {
            ids = VisualSpecCodec.parseSocketFragmentIndex(indexText);
        } catch (RuntimeException e) {
            errorOnce("socket-fragments-index-parse", "Socket fragment index invalid: " + e.getMessage(), null);
            return SocketFragmentLibrary.empty();
        }
        VariableDetailCatalogue.AssetTextLookup lookup = new VariableDetailCatalogue.AssetTextLookup() {
            @Override
            public String readAsset(String assetPath) {
                if (assetPath == null || !assetPath.startsWith("assets/")) {
                    return null;
                }
                String rel = assetPath.substring("assets/".length());
                int slash = rel.indexOf('/');
                if (slash <= 0 || slash == rel.length() - 1) {
                    return null;
                }
                return readAssetText(new ResourceLocation(rel.substring(0, slash), rel.substring(slash + 1)));
            }
        };
        SocketFragmentLibrary library = SocketFragmentLibrary.load(ids, lookup);
        for (SocketFragmentLibrary.Refusal refusal : library.getRefusals()) {
            errorOnce("socket-fragment-refused:" + refusal.getFragmentId() + ":"
                            + refusal.getReasonCode(),
                    "Socket fragment " + refusal.getFragmentId() + " refused ("
                            + refusal.getReasonCode() + "): " + refusal.getSummary(), null);
        }
        return library;
    }

    private String fragmentInterfaceFailure(SocketSpec socket) {
        if (fragmentLibrary == null) {
            return "FRAGMENT_UNAVAILABLE";
        }
        SocketFragment bound = fragmentLibrary.fragmentForRoles(socket.getAcceptsVisualRoles());
        if (bound == null) {
            return "FRAGMENT_UNAVAILABLE";
        }
        if (bound.getSocket().getSizeClass() != socket.getSizeClass()) {
            return "FRAGMENT_SIZE_CLASS_MISMATCH";
        }
        double[] fMin = bound.getSocket().getEnvelopeMin();
        double[] fMax = bound.getSocket().getEnvelopeMax();
        double[] mMin = socket.getEnvelopeMin();
        double[] mMax = socket.getEnvelopeMax();
        for (int i = 0; i < 3; i++) {
            if (fMin[i] < mMin[i] - 1.0e-6D || fMax[i] > mMax[i] + 1.0e-6D) {
                return "FRAGMENT_ENVELOPE_MISMATCH";
            }
        }
        return null;
    }

    private void loadMachineSpecs() {
        String[] files = {"cuttingmachine.json", "lathe.json", "precisionassemblingmachine.json"};
        for (String fileName : files) {
            ResourceLocation location = new ResourceLocation("stellurgy", "machine_visuals/" + fileName);
            String json = readAssetText(location);
            if (json == null) {
                errorOnce("spec-missing:" + fileName, "Machine visual spec unavailable: " + location
                        + " - socket details disabled for that machine", null);
                continue;
            }
            try {
                MachineVisualSpec spec = VisualSpecCodec.parseMachineVisualSpec(json);
                specsByMachineId.put(spec.getMachine(), spec);
            } catch (RuntimeException e) {
                errorOnce("spec-parse:" + fileName, "Failed to parse machine visual spec " + location, e);
            }
        }
    }

    private String readAssetText(ResourceLocation resource) {
        InputStream in = openAsset(resource);
        if (in == null) {
            return null;
        }
        List<String> lines = readLines(in);
        if (lines == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private List<String> readLines(InputStream stream) {
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        List<String> lines = new ArrayList<String>();
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
            return lines;
        } catch (IOException e) {
            return null;
        } finally {
            try {
                reader.close();
            } catch (IOException ignored) {
                // Closing an exhausted or failed asset stream must not abort the render pass.
            }
        }
    }

    private InputStream openAsset(ResourceLocation resource) {
        try {
            Minecraft minecraft = Minecraft.getMinecraft();
            if (minecraft != null && minecraft.getResourceManager() != null) {
                InputStream clientStream = minecraft.getResourceManager().getResource(resource).getInputStream();
                if (clientStream != null) {
                    return clientStream;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall back to the packaged classpath asset path when the client manager lacks it.
        }
        return SocketRenderContext.class.getClassLoader().getResourceAsStream(
                "assets/" + resource.getResourceDomain() + "/" + resource.getResourcePath());
    }

    private void errorOnce(String key, String message, Throwable cause) {
        if (!reportedOnceKeys.add(key)) {
            return;
        }
        if (cause != null) {
            LogManager.getLogger(Constants.modId).error(message, cause);
        } else {
            LogManager.getLogger(Constants.modId).error(message);
        }
    }
}
