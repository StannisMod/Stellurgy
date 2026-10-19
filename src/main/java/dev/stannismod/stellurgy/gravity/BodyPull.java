package dev.stannismod.stellurgy.gravity;

import dev.stannismod.stellurgy.util.GravityHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.entity.item.EntityExpBottle;
import net.minecraft.entity.item.EntityFallingBlock;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.entity.projectile.EntityLlamaSpit;
import net.minecraft.entity.projectile.EntityPotion;
import net.minecraft.entity.projectile.EntityThrowable;

/**
 * How far one g moves a body of a class in a tick: the pull vanilla's own update gives that class, which every
 * gravity term is applied at (system doc gravity-field, INV-GRV-05).
 */
public final class BodyPull {

    private BodyPull() {}

    /**
     * The pull per g of a body of {@code type}, or 0 for a class vanilla gives no gravity — it falls by its
     * own code or not at all, and nothing here can scale what it does not know. Each value is the literal of
     * that class's own update, widened from the float it is written as where vanilla writes one.
     */
    public static double perG(Class<? extends Entity> type) {
        if (EntityItem.class.isAssignableFrom(type) || EntityBoat.class.isAssignableFrom(type)
                || EntityMinecart.class.isAssignableFrom(type) || EntityFallingBlock.class.isAssignableFrom(type)
                || EntityTNTPrimed.class.isAssignableFrom(type))
            return GravityHandler.OTHER_OFFSET;
        if (EntityPotion.class.isAssignableFrom(type))
            return 0.05F;
        if (EntityExpBottle.class.isAssignableFrom(type))
            return 0.07F;
        if (EntityThrowable.class.isAssignableFrom(type))
            return GravityHandler.THROWABLE_OFFSET;
        if (EntityArrow.class.isAssignableFrom(type))
            return GravityHandler.ARROW_OFFSET;
        if (EntityXPOrb.class.isAssignableFrom(type))
            return 0.03F;
        if (EntityFishHook.class.isAssignableFrom(type))
            return 0.03D;
        if (EntityLlamaSpit.class.isAssignableFrom(type))
            return 0.06F;
        if (EntityLivingBase.class.isAssignableFrom(type))
            return GravityHandler.LIVING_OFFSET;
        return 0;
    }
}
