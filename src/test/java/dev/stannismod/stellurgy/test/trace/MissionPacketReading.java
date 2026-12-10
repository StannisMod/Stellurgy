package dev.stannismod.stellurgy.test.trace;

/** The actual factory result, including a thrown read; never a later lookup that could see an older mission. */
public final class MissionPacketReading {
    private MissionPacketReading() {}

    public static void reused(net.minecraft.nbt.NBTTagCompound incoming,
                              dev.stannismod.stellurgy.dimension.DimensionProperties target, RuntimeException failure) {
        if (!incoming.getBoolean("stellurgyTestRepeatedMission")) return;
        long id = incoming.getLong("stellurgyTestMissionId");
        dev.stannismod.stellurgy.api.satellite.SatelliteBase actual = target.getSatellite(id);
        com.google.gson.JsonObject sample = new com.google.gson.JsonObject();
        sample.addProperty("satellite", String.valueOf(id));
        sample.addProperty("completed", failure == null);
        sample.addProperty("failure", failure == null ? null : failure.getClass().getName());
        sample.addProperty("storageValid", actual instanceof dev.stannismod.stellurgy.mission.MissionResourceCollection
                ? !((dev.stannismod.stellurgy.test.mixin.MissionInfrastructureAccess) actual).stellurgyTest$invalidStorage() : null);
        sample.addProperty("reads", actual instanceof MissionReadCount ? ((MissionReadCount) actual).stellurgyTest$readCount() : null);
        com.google.gson.JsonArray order = new com.google.gson.JsonArray(), coordinates = new com.google.gson.JsonArray();
        net.minecraft.nbt.NBTTagCompound satellites = incoming.getCompoundTag("satallites");
        for (String key : satellites.getKeySet()) order.add(satellites.getCompoundTag(key).getString("stellurgyTestVariant"));
        if (actual instanceof dev.stannismod.stellurgy.mission.MissionResourceCollection) {
            for (dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition pos : ((dev.stannismod.stellurgy.test.mixin.MissionInfrastructureAccess) actual).stellurgyTest$infrastructure()) {
                com.google.gson.JsonArray row = new com.google.gson.JsonArray();
                row.add(pos.x); row.add(pos.y); row.add(pos.z); coordinates.add(row);
            }
        }
        sample.add("order", order); sample.add("actual", coordinates);
        String json = sample.toString();
        TestTrace.recordHere("mission_infrastructure_reused", json.substring(1, json.length() - 1));
    }

    public static void decoded(net.minecraft.nbt.NBTTagCompound incoming,
                               dev.stannismod.stellurgy.api.satellite.SatelliteBase decoded, RuntimeException failure) {
        if (!"gasMining".equals(incoming.getString("dataType"))) return;
        dev.stannismod.stellurgy.api.satellite.SatelliteProperties properties = new dev.stannismod.stellurgy.api.satellite.SatelliteProperties();
        properties.readFromNBT(incoming.getCompoundTag("properties"));
        com.google.gson.JsonObject sample = new com.google.gson.JsonObject();
        sample.addProperty("satellite", String.valueOf(properties.getId()));
        sample.addProperty("irregular", incoming.getBoolean("stellurgyTestIrregularInfrastructure"));
        sample.addProperty("completed", failure == null && decoded != null);
        sample.addProperty("failure", failure == null ? null : failure.getClass().getName());
        sample.addProperty("storageValid", decoded instanceof dev.stannismod.stellurgy.mission.MissionResourceCollection
                ? !((dev.stannismod.stellurgy.test.mixin.MissionInfrastructureAccess) decoded).stellurgyTest$invalidStorage() : null);
        sample.addProperty("listType", incoming.getTagId("infrastructure"));
        net.minecraft.nbt.NBTBase raw = incoming.getTag("infrastructure");
        com.google.gson.JsonArray types = new com.google.gson.JsonArray(), encoded = new com.google.gson.JsonArray();
        if (raw instanceof net.minecraft.nbt.NBTTagList) {
            net.minecraft.nbt.NBTTagList rows = (net.minecraft.nbt.NBTTagList) raw;
            sample.addProperty("elementType", rows.getTagType());
            for (int i = 0; i < rows.tagCount(); i++) {
                net.minecraft.nbt.NBTTagCompound row = rows.getCompoundTagAt(i);
                types.add(row.getTagId("loc"));
                com.google.gson.JsonArray coordinates = new com.google.gson.JsonArray();
                for (int coordinate : row.getIntArray("loc")) coordinates.add(coordinate);
                encoded.add(coordinates);
            }
        } else sample.add("elementType", com.google.gson.JsonNull.INSTANCE);
        sample.add("locationTypes", types); sample.add("encoded", encoded);
        com.google.gson.JsonArray actual = null;
        if (decoded instanceof dev.stannismod.stellurgy.mission.MissionResourceCollection) {
            actual = new com.google.gson.JsonArray();
            for (dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition pos : ((dev.stannismod.stellurgy.test.mixin.MissionInfrastructureAccess) decoded).stellurgyTest$infrastructure()) {
                com.google.gson.JsonArray coordinates = new com.google.gson.JsonArray();
                coordinates.add(pos.x); coordinates.add(pos.y); coordinates.add(pos.z); actual.add(coordinates);
            }
        }
        sample.add("actual", actual);
        String json = sample.toString();
        TestTrace.recordHere("mission_infrastructure_decoded", json.substring(1, json.length() - 1));
    }
}
