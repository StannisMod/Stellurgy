package dev.stannismod.stellurgy.client.render.socket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable pilot machine visual specification loaded from versioned JSON. */
public final class MachineVisualSpec {

    private final int version;
    private final String machine;
    private final String chassisGroup;
    private final List<SocketSpec> sockets;

    public MachineVisualSpec(int version, String machine, String chassisGroup, List<SocketSpec> sockets) {
        if (machine == null || machine.trim().isEmpty()) {
            throw new IllegalArgumentException("machine: must be non-blank");
        }
        if (chassisGroup == null || chassisGroup.trim().isEmpty()) {
            throw new IllegalArgumentException("chassisGroup: must be non-blank");
        }
        if (sockets == null) {
            throw new IllegalArgumentException("sockets: must be non-null");
        }
        List<SocketSpec> copy = new ArrayList<SocketSpec>(sockets.size());
        for (SocketSpec s : sockets) {
            if (s == null) {
                throw new IllegalArgumentException("sockets: elements must be non-null");
            }
            copy.add(s);
        }
        this.version = version;
        this.machine = machine;
        this.chassisGroup = chassisGroup;
        this.sockets = Collections.unmodifiableList(copy);
    }

    public int getVersion() {
        return version;
    }

    public String getMachine() {
        return machine;
    }

    public String getChassisGroup() {
        return chassisGroup;
    }

    public List<SocketSpec> getSockets() {
        return sockets;
    }
}
