package dev.stannismod.stellurgy.api;

import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import net.minecraft.item.ItemStack;

import javax.annotation.Nonnull;

/**
 * An item bound to a satellite's identity: the ID chip a player holds to control one, and the
 * satellite chassis that IS one. What the registry needs to know about either — where the id
 * lives on the stack, and whether the stack carries the satellite's full properties — is asked
 * here, so the registry itself stays free of the concrete item classes and movable behind the
 * module boundary.
 */
public interface ISatelliteIdItem {
    void setSatellite(@Nonnull ItemStack stack, SatelliteProperties properties);

    /**
     * The NBT key under which this item stores the satellite id it is bound to. The chip and the
     * chassis chose different keys historically; the interface keeps both spellings where they are.
     */
    String satelliteIdNbtKey();

    /**
     * The full satellite properties this stack carries, or {@code null} if it carries none — a
     * controller chip holds only the binding, the satellite itself holds its build.
     */
    SatelliteProperties propertiesOf(@Nonnull ItemStack stack);
}
