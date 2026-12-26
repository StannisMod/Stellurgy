package dev.stannismod.stellurgy.client.render.socket.variable;

import dev.stannismod.stellurgy.client.render.socket.SocketPartOutcome;
import dev.stannismod.stellurgy.client.render.socket.SocketSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Complete immutable generated description of one valid variable composition revision. Atomic: a
 * caller either holds the whole object with a passing budget verdict or none. Run meshes are already
 * mapped into each frame group's parent-local coordinates so drawing needs no per-vertex work.
 *
 * <p>muzzleSocket (turret only) is published metadata naming the visible bore mouth and its PITCH
 * basis; fire control does NOT consume it here - moving shot origin is separately ratified and outside
 * this pass.
 */
public final class GeneratedComposition {

    private final VariableFamily family;
    private final long revision;
    private final long compositionHash;
    private final int memberCount;
    private final List<GeneratedSocket> sockets;
    private final ParametricMesh chassisRunMesh;
    private final ParametricMesh yawRunMesh;
    private final ParametricMesh pitchRunMesh;
    private final SocketSpec muzzleSocket;
    private final VariableBudget.Verdict budget;
    private final String manifestIdentity;

    public GeneratedComposition(VariableFamily family, long revision, long compositionHash,
                                int memberCount, List<GeneratedSocket> sockets,
                                ParametricMesh chassisRunMesh, ParametricMesh yawRunMesh,
                                ParametricMesh pitchRunMesh, SocketSpec muzzleSocket,
                                VariableBudget.Verdict budget) {
        if (family == null || sockets == null || sockets.isEmpty() || budget == null
                || chassisRunMesh == null || yawRunMesh == null || pitchRunMesh == null
                || !budget.isOk() || revision < 1L) {
            throw new IllegalArgumentException("GeneratedComposition requires family, revision >= 1, "
                    + "non-empty sockets, passing budget and all run meshes non-null");
        }
        this.family = family;
        this.revision = revision;
        this.compositionHash = compositionHash;
        this.memberCount = memberCount;
        this.sockets = Collections.unmodifiableList(new ArrayList<GeneratedSocket>(sockets));
        this.chassisRunMesh = chassisRunMesh;
        this.yawRunMesh = yawRunMesh;
        this.pitchRunMesh = pitchRunMesh;
        this.muzzleSocket = muzzleSocket;
        this.budget = budget;
        this.manifestIdentity = computeManifestIdentity();
    }

    public VariableFamily getFamily() { return family; }
    public long getRevision() { return revision; }
    public long getCompositionHash() { return compositionHash; }
    public int getMemberCount() { return memberCount; }
    public List<GeneratedSocket> getSockets() { return sockets; }
    public ParametricMesh getChassisRunMesh() { return chassisRunMesh; }
    public ParametricMesh getYawRunMesh() { return yawRunMesh; }
    public ParametricMesh getPitchRunMesh() { return pitchRunMesh; }
    public SocketSpec getMuzzleSocket() { return muzzleSocket; }
    public VariableBudget.Verdict getBudget() { return budget; }

    public ParametricMesh runMeshForFrame(dev.stannismod.stellurgy.client.render.socket.SocketFrame frame) {
        switch (frame) {
            case CHASSIS: return chassisRunMesh;
            case YAW: return yawRunMesh;
            case PITCH: return pitchRunMesh;
            default:
                throw new IllegalArgumentException("no variable run mesh for frame " + frame);
        }
    }

    public int getRunTriangles() {
        return chassisRunMesh.triangleCount() + yawRunMesh.triangleCount()
                + pitchRunMesh.triangleCount();
    }

    public int getDetailTriangles() {
        int sum = 0;
        for (GeneratedSocket s : sockets) {
            if (!s.isRun()) {
                sum += s.getOutcome().getExpectedTriangles();
            }
        }
        return sum;
    }

    public List<SocketPartOutcome> getDetailOutcomes() {
        List<SocketPartOutcome> out = new ArrayList<SocketPartOutcome>();
        for (GeneratedSocket s : sockets) {
            if (!s.isRun()) {
                out.add(s.getOutcome());
            }
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Canonical geometry/material identity (G04): excludes monotonic revision so identical builds at
     * different revision numbers share one manifest identity. Excludes object identities; uses exact
     * hex-double encoding and run mesh geometry hashes.
     */
    public String getManifestIdentity() {
        return manifestIdentity;
    }

    private String computeManifestIdentity() {
        StringBuilder sb = new StringBuilder();
        sb.append("vcm1|").append(family.name()).append('|').append(compositionHash).append('|');
        sb.append("meshes:").append(chassisRunMesh.geometryHash()).append(',')
                .append(yawRunMesh.geometryHash()).append(',').append(pitchRunMesh.geometryHash()).append(';');
        for (GeneratedSocket s : sockets) {
            SocketSpec spec = s.getSocket();
            sb.append("S:").append(spec.getId()).append('|').append(spec.getFrame().name())
                    .append('|').append(spec.getSizeClass().name()).append('|').append(s.getRole()).append('|');
            appendTriple(sb, spec.getTranslation());
            appendTriple(sb, spec.getForward());
            appendTriple(sb, spec.getUp());
            sb.append("src=");
            for (CompositionMemberCell c : s.getSourceCells()) {
                sb.append(c.positionKey()).append(':').append(c.getRegistryId()).append(':')
                        .append(c.getVariant()).append(',');
            }
            if (!s.isRun()) {
                SocketPartOutcome o = s.getOutcome();
                sb.append("out=").append(o.getModel()).append(':').append(o.getBand().name())
                        .append(':').append(o.getExpectedTriangles());
            }
            sb.append('\n');
        }
        if (muzzleSocket != null) {
            sb.append("M:").append(muzzleSocket.getFrame().name()).append('|');
            appendTriple(sb, muzzleSocket.getTranslation());
            appendTriple(sb, muzzleSocket.getForward());
            appendTriple(sb, muzzleSocket.getUp());
        }
        return sb.toString();
    }

    private static void appendTriple(StringBuilder sb, double[] v) {
        sb.append(String.format(Locale.ROOT, "%a,%a,%a;", v[0], v[1], v[2]));
    }
}
