package dev.stannismod.stellurgy.mixin;

import com.seibel.distanthorizons.core.file.fullDatafile.V2.DataMigratorV1;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Migration may use the updater, so it must retire before DH shuts that updater down. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.file.fullDatafile.V2.FullDataSourceProviderV2", remap = false)
public abstract class MixinDhFullDataProvider {
    @Shadow @Final protected DataMigratorV1 dataMigratorV1;

    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void stellurgy$retireMigrationBeforeUpdater(CallbackInfo ci) {
        dataMigratorV1.close();
    }
}
