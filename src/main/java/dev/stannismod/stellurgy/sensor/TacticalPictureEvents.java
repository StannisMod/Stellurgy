package dev.stannismod.stellurgy.sensor;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.api.event.ShipLifecycleEvent;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/**
 * Capture only our own craft's structural baseline when the substrate declares it usable.
 */
@Mod.EventBusSubscriber(modid = Constants.modId)
public final class TacticalPictureEvents {
    private TacticalPictureEvents() {
    }

    @SubscribeEvent
    public static void onUsable(ShipLifecycleEvent.ShipUsable event) {
        SubsystemNetworkManager.of(event.world).tacticalPictures().usable(event.world, event.shipUuid);
    }

    @SubscribeEvent
    public static void onReleased(ShipLifecycleEvent.ShipReleased event) {
        SubsystemNetworkManager.of(event.world).tacticalPictures().released(event.world, event.shipUuid);
    }
}
