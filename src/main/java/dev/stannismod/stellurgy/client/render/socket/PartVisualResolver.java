package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.List;

/**
 * Resolves socket occupant keys against immutable part descriptors by exact identity, explicit variant,
 * role and size class. Never substitutes another tier, a default motor or a stand-in.
 */
public final class PartVisualResolver {

    private final List<PartDescriptor> descriptors;

    public PartVisualResolver(List<PartDescriptor> descriptors) {
        if (descriptors == null) {
            throw new IllegalArgumentException("descriptors: must be non-null");
        }
        List<PartDescriptor> copy = new ArrayList<PartDescriptor>(descriptors.size());
        for (PartDescriptor d : descriptors) {
            if (d == null) {
                throw new IllegalArgumentException("descriptors: elements must be non-null");
            }
            copy.add(d);
        }
        this.descriptors = copy;
    }

    public SocketPartOutcome resolve(String machineId, SocketSpec socket, PartVisualKey key) {
        if (machineId == null || machineId.trim().isEmpty()) {
            throw new IllegalArgumentException("machineId: must be non-blank");
        }
        if (socket == null) {
            throw new IllegalArgumentException("socket: must be non-null");
        }
        String socketId = socket.getId();
        if (key == null || key.getRegistryId() == null || key.getRegistryId().trim().isEmpty()) {
            return SocketPartOutcome.failed(machineId, socketId, key, "MISSING_REGISTRY_ID");
        }
        String registryId = key.getRegistryId();
        List<PartDescriptor> byId = new ArrayList<PartDescriptor>();
        for (PartDescriptor d : descriptors) {
            if (registryId.equals(d.getId())) {
                byId.add(d);
            }
        }
        if (byId.isEmpty()) {
            return SocketPartOutcome.failed(machineId, socketId, key,
                    descriptors.isEmpty() ? "MISSING_RULE" : "UNKNOWN_ID");
        }
        String variant = key.getVariant();
        if (variant == null || variant.isEmpty()) {
            return SocketPartOutcome.failed(machineId, socketId, key, "EMPTY_VARIANT");
        }
        List<PartDescriptor> byVariant = new ArrayList<PartDescriptor>();
        for (PartDescriptor d : byId) {
            if (d.getVariants().contains(variant)) {
                byVariant.add(d);
            }
        }
        if (byVariant.isEmpty()) {
            return SocketPartOutcome.failed(machineId, socketId, key, "UNDECLARED_VARIANT");
        }
        List<PartDescriptor> byRole = new ArrayList<PartDescriptor>();
        for (PartDescriptor d : byVariant) {
            if (socket.getAcceptsVisualRoles().contains(d.getRole())) {
                byRole.add(d);
            }
        }
        if (byRole.isEmpty()) {
            return SocketPartOutcome.failed(machineId, socketId, key, "ROLE_MISMATCH");
        }
        List<PartDescriptor> bySize = new ArrayList<PartDescriptor>();
        for (PartDescriptor d : byRole) {
            if (d.getSizeClass() == socket.getSizeClass()) {
                bySize.add(d);
            }
        }
        if (bySize.isEmpty()) {
            return SocketPartOutcome.failed(machineId, socketId, key, "SIZE_CLASS_MISMATCH");
        }
        if (bySize.size() > 1) {
            return SocketPartOutcome.failed(machineId, socketId, key, "DUPLICATE_DESCRIPTOR");
        }
        PartDescriptor match = bySize.get(0);
        return SocketPartOutcome.resolved(machineId, socketId, key, match.getModel(), match.getBand(),
                match.getExpectedTriangles());
    }
}
