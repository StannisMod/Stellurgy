package dev.stannismod.stellurgy.test.trace;

/** One completed native solve of the component containing the selected shield cable. */
public final class SubsystemSolveWindow implements TraceWindow {
    private final int dimension;
    private final net.minecraft.util.math.BlockPos cablePosition;
    private int handle;
    private com.google.gson.JsonObject before;
    private boolean completed;

    private SubsystemSolveWindow(int dimension, int x, int y, int z) {
        this.dimension = dimension;
        this.cablePosition = new net.minecraft.util.math.BlockPos(x, y, z);
    }

    public static int open(int dimension, int x, int y, int z) {
        SubsystemSolveWindow window = new SubsystemSolveWindow(dimension, x, y, z);
        window.handle = SideTrace.here().open(window);
        return window.handle;
    }

    public static int close(int handle) {
        SideTrace.here().close(handle, SubsystemSolveWindow.class);
        return 1;
    }

    private boolean matches(java.util.List<dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode> members) {
        if (completed) return false;
        for (dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode node : members)
            if (node instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldCable
                    && node.getNodeWorld().provider.getDimension() == dimension
                    && node.getNodePos().equals(cablePosition)) return true;
        return false;
    }

    public static void begin(java.util.List<dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode> members) {
        for (SubsystemSolveWindow window : SideTrace.here().windows(SubsystemSolveWindow.class))
            if (window.matches(members)) window.before = snapshot(members);
    }

    public static void end(dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState state,
                           java.util.List<dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode> members) {
        for (SubsystemSolveWindow window : SideTrace.here().windows(SubsystemSolveWindow.class)) {
            if (!window.matches(members)) continue;
            if (window.before == null) throw new IllegalStateException("A solve returned without its entry observation");
            com.google.gson.JsonObject record = new com.google.gson.JsonObject();
            record.addProperty("handle", window.handle);
            record.addProperty("dim", window.dimension);
            record.addProperty("cable", window.cablePosition.toLong());
            record.add("before", window.before);
            record.add("after", snapshot(members));
            record.addProperty("connected", state.isConnected());
            record.addProperty("status", state.getStatus());
            record.addProperty("delivered", state.getDeliveredFlow());
            window.completed = true;
            String body = record.toString();
            TestTrace.recordHere("subsystem_solve_returned", body.substring(1, body.length() - 1));
        }
    }

    private static com.google.gson.JsonObject snapshot(
            java.util.List<dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode> members) {
        com.google.gson.JsonObject result = new com.google.gson.JsonObject();
        int sources = 0, sinks = 0, sourceEnergy = 0, sinkEnergy = 0, unknownEndpoints = 0;
        com.google.gson.JsonArray cables = new com.google.gson.JsonArray();
        for (dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkNode node : members) {
            if (node instanceof dev.stannismod.stellurgy.subsystem.network.ISubsystemSource) {
                sources++;
                if (node instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldGenerator)
                    sourceEnergy += ((dev.stannismod.stellurgy.affs.te.TileEntityShieldGenerator) node).getShieldStored();
                else unknownEndpoints++;
            }
            if (node instanceof dev.stannismod.stellurgy.subsystem.network.ISubsystemSink) {
                sinks++;
                if (node instanceof dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator)
                    sinkEnergy += ((dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator) node).getEnergyStored();
                else unknownEndpoints++;
            }
            if (node instanceof dev.stannismod.stellurgy.affs.te.TileEntityShieldCable) {
                dev.stannismod.stellurgy.affs.te.TileEntityShieldCable cable =
                        (dev.stannismod.stellurgy.affs.te.TileEntityShieldCable) node;
                com.google.gson.JsonObject report = new com.google.gson.JsonObject();
                report.addProperty("position", node.getNodePos().toLong());
                report.addProperty("status", cable.getNetworkStatusText());
                report.addProperty("delivered", cable.getComponentDeliveredFlow());
                report.addProperty("sources", cable.getComponentSourceCount());
                report.addProperty("sinks", cable.getComponentSinkCount());
                cables.add(report);
            }
        }
        result.addProperty("sources", sources);
        result.addProperty("sinks", sinks);
        result.addProperty("sourceEnergy", sourceEnergy);
        result.addProperty("sinkEnergy", sinkEnergy);
        result.addProperty("unknownEndpoints", unknownEndpoints);
        result.add("cables", cables);
        return result;
    }
}
