package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.test.contract.Wait;
import io.netty.channel.ChannelFuture;
import net.minecraft.network.NetworkManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.TimeUnit;

/**
 * The CLIENT'S OWN server connection, watched while it is being made — the liveness a harness
 * boot has none of.
 *
 * <h2>Why this exists</h2>
 *
 * <p>Vanilla connects a client to a server with
 * {@code NetworkManager.createNetworkManagerAndConnect}, whose final act is
 * {@code .connect(...).syncUninterruptibly()} — a block with NO timeout on the {@code Server
 * Connector} thread. A live player who tires of the "Connecting to server..." screen presses
 * CANCEL, which closes the channel and completes the connect future exceptionally; the harness
 * has no button and no thread that can. Measured under census load (2026-12-18): the new
 * channel's Netty event loop stops progressing after issuing the non-blocking connect, the
 * kernel connect completes while the CLIENT's connect future never does, the connector thread
 * blocks uninterruptibly before C00Handshake, the main thread ticks worldless for the full ~90s
 * ceiling, and every later test in the class falls in its {@code @Before}. One root, ten red
 * lines, none of which names the connect.</p>
 *
 * <h2>What it does</h2>
 *
 * <p>One {@code @Redirect} of the {@code syncUninterruptibly()} call — the only one in the
 * method — performing the original call and returning what it returned, so the healthy path is
 * byte-for-byte vanilla. Around it, printed to the child's STDOUT (not the event log: the log
 * dies with the wedge that must be diagnosed, the console record survives in the harness's
 * preserved post-mortem):</p>
 *
 * <ul>
 *   <li>{@code [client-connect] connect initiated …} — before the sync, with the budget armed.</li>
 *   <li>{@code [client-connect] connect completed in N ms} — after a healthy sync; the healthy
 *       timings are the data a future budget re-placement reads.</li>
 *   <li>{@code [client-connect] connect failed after N ms: …} — when the sync threw, naming the
 *       cause the connector thread dies with.</li>
 *   <li>{@code [client-connect] connect stalled past N ms; closing the channel …} — the
 *       WATCHDOG: a daemon thread, one per connect, that sleeps the budget and, if the future is
 *       still not done, closes the channel — the Cancel button, completing the connect future
 *       exceptionally and freeing the uninterruptible block. The record is GUARANTEED; the close
 *       is best-effort (it is scheduled onto the same starved event loop, and runs when that loop
 *       next gets a slice — a starved loop recovers, a dead one leaves the record as the
 *       diagnosis).</li>
 * </ul>
 *
 * <p>The budget is 15s — the symmetry candidate, matching the server bridge's own
 * {@code awaitBridge} budget; every healthy connect measured so far completes in well under a
 * second, and the completed lines above are the measurements a re-placement would read. A
 * watchdog that closes a slow-but-alive connect converts a would-have-succeeded boot into a
 * named failure; that is what the budget is the guard against.</p>
 *
 * <h2>Classification and side</h2>
 *
 * <p>A BEHAVIOUR, not an observation: in every healthy run it changes nothing the game decides,
 * but the watchdog CAN close a connection the game would have left hanging — that is its whole
 * point, and it is why an e2e's child (which must walk a player's path as it ships) does not get
 * it. And the target method is {@code @SideOnly(CLIENT)}: the dedicated server strips it at
 * load, so the plugin applies this mixin on the client child only.</p>
 */
@Mixin(NetworkManager.class)
public abstract class MixinNetworkManagerConnectLiveness {

    /**
     * How long a connect may hang before the watchdog closes the channel. Placed on the server
     * bridge's own budget (the symmetry candidate); healthy connects complete in milliseconds, and
     * the completed records this mixin prints are the measurements a re-placement reads.
     */
    private static final long CONNECT_STALL_BUDGET_MILLIS = 15_000L;

    @Redirect(method = "createNetworkManagerAndConnect", at = @At(value = "INVOKE",
            target = "Lio/netty/channel/ChannelFuture;syncUninterruptibly()Lio/netty/channel/ChannelFuture;"))
    @Wait(shape = Wait.Shape.EXPERIMENT, at = "Thread.sleep(CONNECT_STALL_BUDGET_MILLIS);",
            why = "the record would be the connect future's own completion, and a wedged connect is exactly one"
                    + " that never writes it; the healthy completion happens inside vanilla's connect, published"
                    + " nowhere the harness links on. The sleep is the dose of liveness the connect is given, and"
                    + " the verdict -- close the channel, or leave a connect that finished -- is about what that"
                    + " dose produced")
    private static ChannelFuture stellurgyTest$guardedSync(ChannelFuture future) {
        final long startedNanos = System.nanoTime();
        System.out.println("[client-connect] connect initiated, stall budget " + CONNECT_STALL_BUDGET_MILLIS + " ms");
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(CONNECT_STALL_BUDGET_MILLIS);
            } catch (InterruptedException exitEarly) {
                return;
            }
            if (!future.isDone()) {
                System.out.println("[client-connect] connect stalled past " + CONNECT_STALL_BUDGET_MILLIS
                        + " ms; closing the channel (the Cancel a live player presses)");
                future.channel().close();
            }
        }, "stellurgytest-connect-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            ChannelFuture synced = future.syncUninterruptibly();
            System.out.println("[client-connect] connect completed in "
                    + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos) + " ms");
            return synced;
        } catch (RuntimeException failureOrTheCancel) {
            System.out.println("[client-connect] connect failed after "
                    + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos) + " ms: "
                    + failureOrTheCancel);
            throw failureOrTheCancel;
        }
    }
}
