package dev.stannismod.stellurgy.test.trace;

/** First native flight update, even when it constructs no mission or never reaches the timing law. */
public final class GasHarvestWindow implements TraceWindow {
    private final int dimension;
    private final int entityId;
    private int handle;
    private boolean active, captured;
    private com.google.gson.JsonObject law, mission;
    private volatile String encodedMission;

    private GasHarvestWindow(int dimension, int entityId) { this.dimension = dimension; this.entityId = entityId; }

    public static int openFlightTick(int dimension, int entityId) {
        GasHarvestWindow window = new GasHarvestWindow(dimension, entityId);
        window.handle = SideTrace.here().open(window);
        return window.handle;
    }

    public static int close(int handle) { SideTrace.here().close(handle, GasHarvestWindow.class); return 1; }

    public static String encodedMission(int handle) {
        String encoded = SideTrace.here().window(handle, GasHarvestWindow.class).encodedMission;
        if (encoded == null) throw new IllegalStateException("The native mission packet has not been encoded for window " + handle);
        return encoded;
    }

    public static void packetEncoded(SideTrace owner, dev.stannismod.stellurgy.api.satellite.SatelliteBase satellite, net.minecraft.nbt.NBTTagCompound nbt) {
        for (GasHarvestWindow window : owner.windows(GasHarvestWindow.class)) {
            if (window.mission != null && window.mission.get("satellite").getAsString().equals(String.valueOf(satellite.getId())))
                window.encodedMission = java.util.Base64.getEncoder().encodeToString(nbt.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    public static void begin(dev.stannismod.stellurgy.entity.EntityStationDeployedRocket rocket) {
        if (rocket.world.isRemote) return;
        for (GasHarvestWindow window : SideTrace.server(rocket.world.getMinecraftServer()).windows(GasHarvestWindow.class)) {
            if (!window.captured && window.dimension == rocket.dimension && window.entityId == rocket.getEntityId() && rocket.isInFlight())
                window.active = true;
        }
    }

    public static void timed(dev.stannismod.stellurgy.entity.EntityStationDeployedRocket rocket,
                             long plannedMb, int capacityMb, int intakePower, long pressure, long seconds) {
        for (GasHarvestWindow window : SideTrace.server(rocket.world.getMinecraftServer()).windows(GasHarvestWindow.class)) {
            if (!window.active || window.captured || window.entityId != rocket.getEntityId() || window.dimension != rocket.dimension) continue;
            com.google.gson.JsonObject sample = new com.google.gson.JsonObject();
            sample.addProperty("plannedMb", plannedMb); sample.addProperty("capacityMb", capacityMb);
            sample.addProperty("intakePower", intakePower); sample.addProperty("pressure", pressure); sample.addProperty("seconds", seconds);
            window.law = sample;
        }
    }

    public static void constructed(dev.stannismod.stellurgy.entity.EntityRocket rocket, long ticks,
                                   dev.stannismod.stellurgy.mission.MissionGasCollection mission, net.minecraftforge.fluids.Fluid gas) {
        if (rocket.world.isRemote) return;
        for (GasHarvestWindow window : SideTrace.server(rocket.world.getMinecraftServer()).windows(GasHarvestWindow.class)) {
            if (!window.active || window.captured || window.entityId != rocket.getEntityId() || window.dimension != rocket.dimension) continue;
            com.google.gson.JsonObject sample = new com.google.gson.JsonObject();
            sample.addProperty("inputDurationTicks", ticks); sample.addProperty("satellite", String.valueOf(mission.getId()));
            sample.addProperty("gas", gas == null ? null : gas.getName()); sample.addProperty("plannedMb", mission.getPlannedHarvestMbOrDefault());
            sample.addProperty("durationTicks", ((dev.stannismod.stellurgy.test.mixin.MissionDurationAccess) mission).stellurgyTest$duration());
            window.mission = sample;
        }
    }

    public static void completed(dev.stannismod.stellurgy.entity.EntityStationDeployedRocket rocket) {
        if (rocket.world.isRemote) return;
        for (GasHarvestWindow window : SideTrace.server(rocket.world.getMinecraftServer()).windows(GasHarvestWindow.class)) {
            if (!window.active || window.captured || window.entityId != rocket.getEntityId() || window.dimension != rocket.dimension) continue;
            window.captured = true; window.active = false;
            com.google.gson.JsonObject sample = new com.google.gson.JsonObject();
            sample.addProperty("handle", window.handle); sample.addProperty("entity", rocket.getEntityId());
            sample.add("law", window.law); sample.add("mission", window.mission);
            com.google.gson.JsonArray tanks = new com.google.gson.JsonArray();
            for (net.minecraft.tileentity.TileEntity tile : rocket.storage.getFluidTiles()) {
                net.minecraftforge.fluids.FluidTank tank = ((dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileFluidHatch) tile).getFluidTank();
                com.google.gson.JsonObject raw = new com.google.gson.JsonObject();
                raw.addProperty("capacityMb", tank.getCapacity()); raw.addProperty("amountMb", tank.getFluidAmount());
                raw.addProperty("fluid", tank.getFluid() == null ? "none" : tank.getFluid().getFluid().getName()); tanks.add(raw);
            }
            sample.add("tanks", tanks);
            String payload = sample.toString();
            TestTrace.record(rocket, "gas_harvest_flight_tick", payload.substring(1, payload.length() - 1));
        }
    }
}
