package dev.stannismod.stellurgy.mixin;

import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.concurrent.locks.Lock;
import net.minecraft.network.NetworkManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Multiple queue consumers must not pass isEmpty before either polls the last packet. */
@Mixin(NetworkManager.class)
public abstract class MixinNetworkManagerQueueDrain {
    @Shadow @Final private ReentrantReadWriteLock readWriteLock;

    @Unique
    private Lock stellurgy$exclusiveQueueConsumerLock() {
        return readWriteLock.writeLock();
    }

    @Redirect(method = "flushOutboundQueue", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/locks/ReentrantReadWriteLock$ReadLock;lock()V", remap = false),
            require = 1, expect = 1, allow = 1)
    private void stellurgy$lockQueueConsumer(ReentrantReadWriteLock.ReadLock unused) {
        stellurgy$exclusiveQueueConsumerLock().lock();
    }

    @Redirect(method = "flushOutboundQueue", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/locks/ReentrantReadWriteLock$ReadLock;unlock()V", remap = false),
            require = 2, expect = 2, allow = 2)
    private void stellurgy$unlockQueueConsumer(ReentrantReadWriteLock.ReadLock unused) {
        stellurgy$exclusiveQueueConsumerLock().unlock();
    }
}
