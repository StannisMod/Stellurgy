package dev.stannismod.stellurgy.integration.vs;

/** Placement protocol state belongs to the exact entity object, independently of its deck episode. */
public interface VehiclePlacementBody {
    ServerVehiclePlacements stellurgy$serverVehiclePlacements();
    void stellurgy$setServerVehiclePlacements(ServerVehiclePlacements state);
    long stellurgy$resolvedClientPlacementIntent();
    void stellurgy$resolveClientPlacementIntent(long sequence);
}
