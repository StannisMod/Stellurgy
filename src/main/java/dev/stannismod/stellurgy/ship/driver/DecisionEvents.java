package dev.stannismod.stellurgy.ship.driver;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.api.event.PictureEvent;
import dev.stannismod.stellurgy.api.event.ShipConditionEvent;
import dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

/** Subscribers route public facts only. Predicate data decides which facts wake each process. */
@Mod.EventBusSubscriber(modid = Constants.modId)
public final class DecisionEvents {
    private DecisionEvents() { }
    @SubscribeEvent public static void onPicture(PictureEvent event) {
        SubsystemNetworkManager manager = Stellurgy.subsystemNetworks();
        if (manager != null) manager.decisionWakes().observe(event.observer, event, clock());
    }
    @SubscribeEvent public static void onCondition(ShipConditionEvent event) {
        SubsystemNetworkManager manager = Stellurgy.subsystemNetworks();
        if (manager != null) manager.decisionWakes().observe(event.installation, event, clock());
    }
    private static long clock() {
        return FMLCommonHandler.instance().getMinecraftServerInstance().getWorld(0).getTotalWorldTime();
    }
}
