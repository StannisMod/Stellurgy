package dev.stannismod.stellurgy.test.trace;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.DefaultEventLoopGroup;
import io.netty.channel.local.LocalAddress;
import io.netty.channel.local.LocalChannel;
import io.netty.channel.local.LocalServerChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.SPacketKeepAlive;

/** Pauses real queue observations, while retaining the actual woven consumer and Netty transport. */
public final class OutboundQueueRaceWindow implements TraceWindow {
    private final int deadlineSeconds;
    private boolean started;
    private int handle;

    private OutboundQueueRaceWindow(int deadlineSeconds) {
        this.deadlineSeconds = deadlineSeconds;
    }

    public static int openServer(int deadlineSeconds) {
        if (deadlineSeconds <= 0) throw new IllegalArgumentException("positive link deadline required");
        OutboundQueueRaceWindow window = new OutboundQueueRaceWindow(deadlineSeconds);
        window.handle = SideTrace.here().open(window);
        return window.handle;
    }

    public static int closeServer(int handle) {
        SideTrace.here().close(handle, OutboundQueueRaceWindow.class);
        return 1;
    }

    @dev.stannismod.stellurgy.test.contract.Wait(shape = dev.stannismod.stellurgy.test.contract.Wait.Shape.STIMULUS,
            at = "for (int packets : new int[]{0, 1, 3})",
            why = "the iterations supply the declared empty, last-packet and multi-packet inputs, not a polling budget")
    public static void serverTick() {
        for (OutboundQueueRaceWindow window : SideTrace.here().windows(OutboundQueueRaceWindow.class)) {
            if (window.started) continue;
            window.started = true;
            JsonArray cases = new JsonArray();
            boolean linked = true;
            String error = "";
            try {
                for (int packets : new int[]{0, 1, 3}) cases.add(new Race(window.deadlineSeconds).run(packets));
            } catch (Exception failure) {
                linked = false;
                error = failure.toString();
            }
            JsonObject result = new JsonObject();
            result.addProperty("handle", window.handle);
            result.addProperty("linked", linked);
            result.addProperty("error", error);
            result.add("cases", cases);
            TestTrace.instrumentHere("outbound_queue_race_events");
            String json = result.toString();
            TestTrace.recordHere("outbound_queue_race", json.substring(1, json.length() - 1));
        }
    }

    private static final class Race {
        final int deadlineSeconds;
        final CountDownLatch firstObserved = new CountDownLatch(1);
        final CountDownLatch firstMayPoll = new CountDownLatch(1);
        final CountDownLatch drained = new CountDownLatch(1);
        final AtomicBoolean linkFailed = new AtomicBoolean();
        final AtomicInteger nullPolls = new AtomicInteger();
        final AtomicInteger actorFailures = new AtomicInteger();
        Thread first, second;

        Race(int deadlineSeconds) { this.deadlineSeconds = deadlineSeconds; }

        void await(CountDownLatch latch) {
            try {
                if (!latch.await(deadlineSeconds, TimeUnit.SECONDS)) {
                    linkFailed.set(true);
                    throw new IllegalStateException("queue actor failed to reach its link");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                linkFailed.set(true);
                throw new IllegalStateException(interrupted);
            }
        }

        final class PausedQueue extends ConcurrentLinkedQueue<Object> {
            final AtomicBoolean pausedFirst = new AtomicBoolean();

            @Override public boolean isEmpty() {
                boolean empty = super.isEmpty();
                if (Thread.currentThread() == first && pausedFirst.compareAndSet(false, true)) {
                    firstObserved.countDown();
                    await(firstMayPoll);
                } else if (Thread.currentThread() == second) {
                    firstMayPoll.countDown();
                    if (!empty) await(drained);
                }
                return empty;
            }

            @Override public Object poll() {
                Object result = super.poll();
                if (result == null) nullPolls.incrementAndGet();
                if (super.isEmpty()) drained.countDown();
                return result;
            }
        }

        final class ArrivalLock extends ReentrantReadWriteLock {
            final WriteLock writer = new WriteLock(this) {
                @Override public void lock() {
                    if (Thread.currentThread() == second) firstMayPoll.countDown();
                    super.lock();
                }
            };
            @Override public WriteLock writeLock() { return writer; }
        }

        void actor(Runnable action) {
            try { action.run(); }
            catch (Throwable failure) { actorFailures.incrementAndGet(); }
        }

        JsonObject run(int queuedPackets) throws Exception {
            DefaultEventLoopGroup peers = new DefaultEventLoopGroup(1);
            DefaultEventLoopGroup sends = new DefaultEventLoopGroup(1);
            Channel listener = null, connection = null;
            ConcurrentLinkedQueue<Object> received = new ConcurrentLinkedQueue<Object>();
            CountDownLatch delivered = new CountDownLatch(queuedPackets + 1);
            try {
                listener = new ServerBootstrap().group(peers).channel(LocalServerChannel.class)
                        .childHandler(new ChannelInitializer<LocalChannel>() {
                            @Override protected void initChannel(LocalChannel channel) {
                                channel.pipeline().addLast(new ChannelInboundHandlerAdapter() {
                                    @Override public void channelRead(ChannelHandlerContext context, Object packet) {
                                        received.add(packet);
                                        delivered.countDown();
                                    }
                                });
                            }
                        }).bind(new LocalAddress(java.util.UUID.randomUUID().toString())).sync().channel();
                connection = new Bootstrap().group(sends).channel(LocalChannel.class)
                        .handler(new ChannelInboundHandlerAdapter()).connect(listener.localAddress()).sync().channel();
                NetworkManager manager = new NetworkManager(EnumPacketDirection.SERVERBOUND);
                PausedQueue queue = new PausedQueue();
                set(manager, "outboundPacketsQueue", queue);
                set(manager, "readWriteLock", new ArrivalLock());
                List<Packet<?>> expected = new ArrayList<Packet<?>>();
                for (int i = 0; i < queuedPackets; i++) {
                    Packet<?> packet = new SPacketKeepAlive(i);
                    expected.add(packet);
                    manager.sendPacket(packet);
                }
                Packet<?> live = new SPacketKeepAlive(queuedPackets);
                expected.add(live);
                set(manager, "channel", connection);
                manager.setConnectionState(EnumConnectionState.PLAY);
                first = new Thread(() -> actor(manager::processReceivedPackets), "queue-tick-consumer");
                second = new Thread(() -> actor(() -> manager.sendPacket(live)), "queue-send-consumer");
                first.setDaemon(true);
                second.setDaemon(true);
                first.start();
                await(firstObserved);
                second.start();
                first.join(TimeUnit.SECONDS.toMillis(deadlineSeconds));
                second.join(TimeUnit.SECONDS.toMillis(deadlineSeconds));
                if (first.isAlive() || second.isAlive()) throw new IllegalStateException("queue actors did not return");
                if (linkFailed.get()) throw new IllegalStateException("queue fixture link failed");
                if (actorFailures.get() == 0) await(delivered);
                sends.submit(() -> {}).sync();
                peers.submit(() -> {}).sync();
                List<Object> actual = new ArrayList<Object>(received);
                boolean ordered = actual.size() == expected.size();
                for (int i = 0; ordered && i < actual.size(); i++) ordered = actual.get(i) == expected.get(i);
                JsonObject result = new JsonObject();
                result.addProperty("queued", queuedPackets);
                result.addProperty("expected", expected.size());
                result.addProperty("received", actual.size());
                result.addProperty("ordered", ordered);
                result.addProperty("nullPolls", nullPolls.get());
                result.addProperty("actorFailures", actorFailures.get());
                result.addProperty("emptyAfter", queue.isEmpty());
                return result;
            } finally {
                firstMayPoll.countDown();
                drained.countDown();
                if (first != null) first.interrupt();
                if (second != null) second.interrupt();
                if (connection != null) connection.close().syncUninterruptibly();
                if (listener != null) listener.close().syncUninterruptibly();
                sends.shutdownGracefully(0, deadlineSeconds, TimeUnit.SECONDS).syncUninterruptibly();
                peers.shutdownGracefully(0, deadlineSeconds, TimeUnit.SECONDS).syncUninterruptibly();
            }
        }

        private void set(NetworkManager manager, String name, Object value) throws Exception {
            Field field = NetworkManager.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(manager, value);
        }
    }
}
