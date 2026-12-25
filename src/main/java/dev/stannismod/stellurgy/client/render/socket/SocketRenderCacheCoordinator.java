package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Owns chassis and detail display handles for socket machines through an injected handle port, with no
 * static state. Unchanged world and revision do no cache work; world changes and close dispose every
 * live handle exactly once; close is terminal.
 */
public final class SocketRenderCacheCoordinator<H> {

    public interface HandlePort<H> {
        H createChassis();

        H createDetail(String modelPath);

        void delete(H handle);
    }

    private final HandlePort<H> port;
    private final Map<String, H> detailHandles = new LinkedHashMap<String, H>();
    private H chassisHandle;
    private Object worldIdentity;
    private long lastRevision;
    private boolean passRecorded;
    private boolean closed;

    public SocketRenderCacheCoordinator(HandlePort<H> port) {
        if (port == null) {
            throw new IllegalArgumentException("port: must be non-null");
        }
        this.port = port;
    }

    public void renderPass(Object worldToken, long revision, Collection<String> referencedModelPaths) {
        if (closed) {
            return;
        }
        if (referencedModelPaths == null) {
            throw new IllegalArgumentException("referencedModelPaths: must be non-null");
        }
        if (worldToken != worldIdentity) {
            disposeAll();
            worldIdentity = worldToken;
            passRecorded = false;
        }
        if (passRecorded && lastRevision == revision) {
            return;
        }
        if (chassisHandle == null) {
            chassisHandle = port.createChassis();
        }

        Set<String> wanted = new LinkedHashSet<String>();
        for (String path : referencedModelPaths) {
            if (path != null) {
                wanted.add(path);
            }
        }

        List<String> stalePaths = new ArrayList<String>();
        for (String cachedPath : detailHandles.keySet()) {
            if (!wanted.contains(cachedPath)) {
                stalePaths.add(cachedPath);
            }
        }
        for (String stale : stalePaths) {
            H handle = detailHandles.remove(stale);
            if (handle != null) {
                port.delete(handle);
            }
        }

        for (String path : wanted) {
            if (!detailHandles.containsKey(path)) {
                H created = port.createDetail(path);
                detailHandles.put(path, created);
            }
        }
        lastRevision = revision;
        passRecorded = true;
    }

    public H getChassisHandle() {
        return chassisHandle;
    }

    public H getDetailHandle(String modelPath) {
        return detailHandles.get(modelPath);
    }

    public boolean isClosed() {
        return closed;
    }

    public void close() {
        if (closed) {
            return;
        }
        disposeAll();
        worldIdentity = null;
        passRecorded = false;
        lastRevision = 0L;
        closed = true;
    }

    private void disposeAll() {
        Set<H> disposed = Collections.newSetFromMap(new IdentityHashMap<H, Boolean>());
        if (chassisHandle != null && disposed.add(chassisHandle)) {
            port.delete(chassisHandle);
        }
        for (H handle : detailHandles.values()) {
            if (handle != null && disposed.add(handle)) {
                port.delete(handle);
            }
        }
        detailHandles.clear();
        chassisHandle = null;
    }
}
