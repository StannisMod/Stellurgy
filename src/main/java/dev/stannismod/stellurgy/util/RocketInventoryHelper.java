package dev.stannismod.stellurgy.util;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.inventory.ContainerModular;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.tileentity.TileEntity;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * A rocket's storage tiles have local coordinates, so their containers cannot use world-block reach.
 * The exception belongs to one screen and its live owner, never to everything a player opens later.
 */
public class RocketInventoryHelper {

    private final Map<EntityPlayerMP, TileScreen> bypass = new WeakHashMap<>();

    /**
     * Vanilla containers inside rocket storage cannot measure local block addresses against a player
     * in the real world. Modular containers understand that owner themselves and keep their own rules.
     */
    public static boolean shouldAllowContainerInteract(Container container, EntityPlayer player) {
        if (player instanceof EntityPlayerMP) {
            RocketInventoryHelper helper = Stellurgy.serverState().rocketInventory;
            TileScreen screen = helper.bypass.get(player);
            if (screen != null) {
                if (screen.container.get() != container || player.openContainer != container) {
                    helper.bypass.remove(player);
                } else {
                    return screen.rocket.canPlayerUseStorageTile(player, screen.tile)
                            && (!(container instanceof ContainerModular) || container.canInteractWith(player));
                }
            }
        }
        return container.canInteractWith(player);
    }

    /**
     * Whether the player currently has the exact rocket-storage screen for which reach is resolved.
     */
    public static boolean canPlayerBypassInvChecks(EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP)) {
            return false;
        }
        TileScreen screen = Stellurgy.serverState().rocketInventory.bypass.get(player);
        return screen != null && screen.container.get() == player.openContainer
                && screen.rocket.canPlayerUseStorageTile(player, screen.tile);
    }

    public void removePlayerFromInventoryBypass(EntityPlayerMP player) {
        bypass.remove(player);
    }

    /** @deprecated A player alone cannot identify a tile screen; use {@link #rememberTileScreen}. */
    @Deprecated
    public void addPlayerToInventoryBypass(EntityPlayerMP player) {
        bypass.remove(player);
        LibVulpes.logger.warn("Refused unscoped rocket inventory access for {}; a rocket and tile screen are required",
                player.getName());
    }

    public void rememberTileScreen(EntityPlayer player, EntityRocket rocket, TileEntity tile) {
        if (player instanceof EntityPlayerMP && player.openContainer != player.inventoryContainer
                && rocket.canPlayerUseStorageTile(player, tile)) {
            bypass.put((EntityPlayerMP) player, new TileScreen(player.openContainer, rocket, tile));
        }
    }

    private static final class TileScreen {
        private final WeakReference<Container> container;
        private final EntityRocket rocket;
        private final TileEntity tile;

        private TileScreen(Container container, EntityRocket rocket, TileEntity tile) {
            this.container = new WeakReference<>(container);
            this.rocket = rocket;
            this.tile = tile;
        }
    }
}
