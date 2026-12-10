package dev.stannismod.stellurgy.mixin;

import com.seibel.distanthorizons.core.file.fullDatafile.V1.FullDataSourceProviderV1;
import dev.stannismod.stellurgy.integration.dh.OwnedMigration;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.ThreadPoolExecutor;

/** DH 3.3.3's migration owns a V1 repository even when a fresh database needs no conversion. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.file.fullDatafile.V2.DataMigratorV1", remap = false)
public abstract class MixinDhDataMigrator {
    @Shadow @Final private FullDataSourceProviderV1<?> v1DataSourceProvider;
    @Unique private OwnedMigration stellurgy$migration;

    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/ThreadPoolExecutor;execute(Ljava/lang/Runnable;)V"), require = 1)
    private void stellurgy$ownMigration(ThreadPoolExecutor executor, Runnable migration) {
        stellurgy$migration = new OwnedMigration(migration, v1DataSourceProvider);
        executor.execute(stellurgy$migration);
    }

    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void stellurgy$closeMigration(CallbackInfo ci) {
        if (stellurgy$migration != null) {
            stellurgy$migration.close();
        } else {
            // DH reports a missing executor and still constructs the repository in this branch.
            v1DataSourceProvider.close();
        }
    }
}
