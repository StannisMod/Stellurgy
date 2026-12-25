package dev.stannismod.stellurgy.mixin;

import dev.stannismod.stellurgy.libvulpes.util.JetpackKeys;
import net.minecraft.entity.player.EntityPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Gives every player the state of its own jetpack thrust key, so it lives and dies with the player
 * object it describes.
 */
@Mixin(EntityPlayer.class)
public abstract class MixinEntityPlayerJetpackKeys implements JetpackKeys {

    @Unique
    private boolean stellurgy$spaceDown;

    @Override
    public boolean stellurgy$isSpaceDown() {
        return stellurgy$spaceDown;
    }

    @Override
    public void stellurgy$setSpaceDown(boolean down) {
        stellurgy$spaceDown = down;
    }

    @Unique
    private boolean stellurgy$rDown;

    @Override
    public boolean stellurgy$isRDown() {
        return stellurgy$rDown;
    }

    @Override
    public void stellurgy$setRDown(boolean down) {
        stellurgy$rDown = down;
    }
}
