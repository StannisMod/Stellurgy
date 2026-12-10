package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.entity.EntityCrewMember;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.DamageSource;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes native death and the world's actual acceptance of equipment loot. */
@Mixin(EntityLivingBase.class)
public abstract class MixinCrewLootEvents {
    @Inject(method = "onDeath", at = @At("HEAD"))
    private void enteredDeath(DamageSource source, CallbackInfo callback) {
        Entity body = (Entity) (Object) this;
        if (!(body instanceof EntityCrewMember) || body.world.isRemote) return;
        TestTrace.instrumentHere("crew_death_entered");
        TestTrace.recordServer("crew_death_entered", "\"uuid\":\"" + body.getUniqueID()
                + "\",\"source\":\"" + source.getDamageType() + "\"");
    }

    @Redirect(method = "onDeath", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;spawnEntity(Lnet/minecraft/entity/Entity;)Z"))
    private boolean observedLoot(World world, Entity dropped) {
        boolean accepted = world.spawnEntity(dropped);
        Entity body = (Entity) (Object) this;
        if (body instanceof EntityCrewMember && dropped instanceof EntityItem && !world.isRemote) {
            ItemStack stack = ((EntityItem) dropped).getItem();
            com.google.gson.JsonObject record = new com.google.gson.JsonObject();
            record.addProperty("uuid", body.getUniqueID().toString());
            record.addProperty("accepted", accepted);
            record.addProperty("item", stack.getItem().getRegistryName().toString());
            record.addProperty("count", stack.getCount());
            record.addProperty("code", stack.hasTagCompound() ? stack.getTagCompound().getString("affs_code") : "");
            TestTrace.instrumentHere("crew_loot_spawned");
            String json = record.toString();
            TestTrace.recordServer("crew_loot_spawned", json.substring(1, json.length() - 1));
        }
        return accepted;
    }
}
