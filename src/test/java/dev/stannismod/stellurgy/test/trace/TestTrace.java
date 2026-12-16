package dev.stannismod.stellurgy.test.trace;

import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;

import java.util.List;

/**
 * The sink a test-only mixin writes an observation into, and the side routing that picks which
 * event log receives it.
 *
 * <h2>Why a router is needed at all</h2>
 *
 * <p>There are two event logs, one per side, because cross-side ordering within a tick is undefined
 * and shipping client records to the server would lose exactly the records a relog test needs. The
 * server half is the server's own {@link ServerEventLog}, started when the mod's test probes are
 * registered; the client half lives in the harness bootstrap and is enabled by the harness's own
 * coremod. A mixin runs on whichever side the world it is looking at belongs to, so it cannot pick
 * a log at compile time — it asks here.</p>
 *
 * <h2>Both halves self-gate</h2>
 *
 * <p>Neither sink needs to be asked whether it is recording: each drops the record when nothing
 * subscribed. What must never be lost is the DIFFERENCE — "nothing happened" and "nobody was
 * listening" are separate answers, and both logs report their own {@code recording} flag on every
 * read.</p>
 *
 * <h2>This class never reaches production</h2>
 *
 * <p>It is in the test source set and referenced only from test mixins, which are queued only by
 * the harness coremod. A released jar carries none of it.</p>
 */
public final class TestTrace {

    private TestTrace() {}

    /**
     * Record one observation into the log belonging to {@code entity}'s side.
     *
     * @param payload a JSON fragment WITHOUT braces, or empty
     */
    /**
     * Announce that an observation point EXECUTED, before it decides whether it has anything to say.
     *
     * <p>Call it first thing, above every threshold and condition. What it buys is the difference
     * between "nothing happened" and "nobody was looking" — three separate silences (a mixin that
     * never wove, one that wove but whose method never ran, one that ran and saw nothing) otherwise
     * produce the same empty reply, and the first two read as the third. Measured 2026-08-23: three
     * runs and one wrong ledger entry were spent on exactly that confusion.</p>
     *
     * <p>Routed by side like {@link #record}, and deliberately NOT gated on the log recording: the
     * fact that code ran is worth keeping even when nothing is subscribed to hear about it.</p>
     */
    public static void instrument(Entity entity, String name) {
        if (entity != null && entity.world != null && entity.world.isRemote) {
            com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap
                    .noteInstrumentEntered(name);
        } else {
            noteOnServer(serverLog(entity == null ? null : entity.world), name);
        }
    }

    /** {@link #instrumentHere} for a point that is SERVER by the physical side of its JVM rather
     *  than by its thread — a packet decoded on a dedicated server's netty thread. */
    public static void instrumentServer(String name) {
        noteOnServer(ServerEventLog.current(), name);
    }

    /**
     * The log of the server {@code world} belongs to, or of the server running in this JVM when
     * there is no world in hand; null when there is no server log at all (the test mixin
     * configuration was not applied), in which case the observation has nowhere to go.
     */
    private static ServerEventLog serverLog(World world) {
        MinecraftServer server = world == null ? null : world.getMinecraftServer();
        return server instanceof SideTraceOwner ? ServerEventLog.of(server) : ServerEventLog.current();
    }

    private static void noteOnServer(ServerEventLog log, String name) {
        if (log != null) {
            log.noteInstrumentEntered(name);
        }
    }

    /**
     * Refuse a payload that declares a key the record's ENVELOPE already carries — loudly, at the write.
     *
     * <p>A payload key with an envelope name does not fail anywhere: the rendered record carries it
     * twice, the reader keeps the later one, and the record silently becomes another TYPE — its readers
     * then count zero of it and report an instrument that never fired. Measured 2026-10-16: a payload
     * field {@code "type":"SELF"} (the mover type of an entity's move) made every one of its records
     * read as type {@code SELF}, and a count of the real type answered 0 over a window holding one of
     * them every tick.</p>
     *
     * <p><b>Top-level keys only</b> (measured 2026-12-16, the CraftConstruction trio): the renderer
     * merges the envelope with the payload's TOP level, so a key nested inside a payload object or
     * array cannot shadow it — but a substring check refuses the four names ANYWHERE, and a survey
     * dump nested {@code entities[].type} inside its {@code site} object, so every crewed archetype's
     * preflight record was refused and its build aborted. A string token counts as a key only where
     * it sits at depth 0 and is followed by a colon; value strings are skipped whole, so an envelope
     * name quoted inside a value is not a declaration either.</p>
     */
    private static void requireOwnKeys(String type, String payload) {
        if (payload == null) {
            return;
        }
        int depth = 0;
        for (int i = 0; i < payload.length(); i++) {
            char c = payload.charAt(i);
            if (c != '"') {
                if (c == '{' || c == '[') {
                    depth++;
                } else if (c == '}' || c == ']') {
                    depth--;
                }
                continue;
            }
            int end = i + 1;
            while (end < payload.length()) {
                char d = payload.charAt(end);
                if (d == '\\') {
                    end += 2;
                } else if (d == '"') {
                    break;
                } else {
                    end++;
                }
            }
            int close = Math.min(end, payload.length());
            String token = payload.substring(i + 1, close);
            int after = Math.min(end + 1, payload.length());
            while (after < payload.length() && payload.charAt(after) == ' ') {
                after++;
            }
            if (depth == 0 && after < payload.length() && payload.charAt(after) == ':' && isEnvelopeKey(token)) {
                throw new IllegalArgumentException("a `" + type + "` record's payload declares the envelope key "
                        + "\"" + token + "\": — the rendered record would carry it twice and read as something else: "
                        + payload);
            }
            i = end;
        }
    }

    private static boolean isEnvelopeKey(String token) {
        return "seq".equals(token) || "tick".equals(token) || "side".equals(token) || "type".equals(token);
    }

    private static void recordOnServer(ServerEventLog log, long tick, String type, String payload) {
        if (log != null) {
            log.record("server", tick, type, payload);
        }
    }

    /**
     * The side-explicit forms, for an observation point that has no entity to route by.
     *
     * <p>Some of the code worth watching is pure geometry — a sweep takes boxes and vectors and knows
     * nothing about a world. Forge's effective side answers for the calling thread, which is what the
     * router needs and all it needs. Kept separate from the entity-routed pair rather than folded into
     * it: where an entity IS available its world is the exact answer, and a thread-derived one would be
     * a silent approximation of it.</p>
     */
    public static void instrumentHere(String name) {
        if (isRemoteThread()) {
            com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap
                    .noteInstrumentEntered(name);
        } else {
            noteOnServer(ServerEventLog.current(), name);
        }
    }

    /**
     * A SERVER-side record stamped with the overworld's clock — for an observation point that runs
     * on the server thread with no entity in hand (a controller's decision, a ledger write). The
     * overworld ticks whenever the server does, so its clock is the one every server record is
     * correlated on; {@link #recordHere} stamps {@code 0} and is for a point that may run on either
     * side.
     */
    public static void recordServer(String type, String payload) {
        requireOwnKeys(type, payload);
        net.minecraft.world.WorldServer overworld =
                net.minecraftforge.common.DimensionManager.getWorld(0);
        recordOnServer(ServerEventLog.current(),
                overworld == null ? 0L : overworld.getTotalWorldTime(), type, payload);
    }

    /** {@link #record} for an observation point with no entity — see {@link #instrumentHere}. On the
     *  server the record carries the overworld's clock, like {@link #recordServer}. */
    public static void recordHere(String type, String payload) {
        requireOwnKeys(type, payload);
        if (isRemoteThread()) {
            com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap
                    .recordEvent(type, payload);
        } else {
            recordServer(type, payload);
        }
    }

    private static boolean isRemoteThread() {
        return net.minecraftforge.fml.common.FMLCommonHandler.instance().getEffectiveSide()
                == net.minecraftforge.fml.relauncher.Side.CLIENT;
    }

    public static void record(Entity entity, String type, String payload) {
        requireOwnKeys(type, payload);
        if (entity.world.isRemote) {
            com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap
                    .recordEvent(type, payload);
        } else {
            recordOnServer(serverLog(entity.world), entity.world.getTotalWorldTime(), type, payload);
        }
    }

    /**
     * The WORLD-routed pair, for an observation point inside a world's own method.
     *
     * <p>Kept separate from the entity-routed form above rather than folded into it, on the same
     * principle that splits {@link #instrumentHere} off: where the observation is about what THIS
     * world did, the world in hand is the exact answer, and routing by an entity's {@code world}
     * field is an approximation of it that happens to agree. It stops agreeing on a dimension
     * transfer, where the entity is removed from the old world before {@code setWorld} points it at
     * the new one — the record would be filed against the world the entity is ABOUT to belong to.</p>
     */
    public static void instrument(net.minecraft.world.World world, String name) {
        if (world != null && world.isRemote) {
            com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap
                    .noteInstrumentEntered(name);
        } else {
            noteOnServer(serverLog(world), name);
        }
    }

    /** {@link #record} routed by the world the event happened IN — see {@link #instrument(net.minecraft.world.World, String)}. */
    public static void record(net.minecraft.world.World world, String type, String payload) {
        requireOwnKeys(type, payload);
        if (world.isRemote) {
            com.github.stannismod.forge.testing.client.bridge.ForgeTestClientBootstrap
                    .recordEvent(type, payload);
        } else {
            recordOnServer(serverLog(world), world.getTotalWorldTime(), type, payload);
        }
    }

    /**
     * The nearest game-code frames above this call — the CALLER, which for a position write or a
     * dismount is exactly the writer an arrival timeline exists to name. Infrastructure frames (the
     * JRE, the event bus, this class, the mixin's own synthetic method) are skipped; the rest keep
     * {@code Class.method:line} so a vanilla writer and a mod writer are distinguishable at a
     * glance.
     *
     * <p>Walking the stack is expensive, so it is only ever called on a record that is actually
     * being kept — never on the path that filters one out.</p>
     */
    public static String callerTrail() {
        StringBuilder sb = new StringBuilder();
        int kept = 0;
        for (StackTraceElement f : Thread.currentThread().getStackTrace()) {
            String c = f.getClassName();
            // A mixin's methods are MERGED into the target, so they arrive on the stack as frames of
            // the target class and cannot be filtered by package. Nor by an exact name: mixin
            // rewrites an injected handler to `handler$<hash>$<owner>$<ourName>`, so the marker every
            // method here carries has to be matched anywhere in the name, not only at its start.
            if (c.startsWith("java.") || c.startsWith("sun.")
                    || f.getMethodName().contains("stellurgyTest$")
                    || c.startsWith("dev.stannismod.stellurgy.test.trace")
                    || c.contains("EventBus") || c.contains("ForgeEventFactory")
                    || c.contains("ASMEventHandler")) {
                continue;
            }
            if (kept > 0) {
                sb.append(" < ");
            }
            sb.append(c.substring(c.lastIndexOf('.') + 1))
                    .append('.').append(f.getMethodName()).append(':').append(f.getLineNumber());
            if (++kept >= 5) {
                break;
            }
        }
        return sb.toString();
    }

    /** The value exactly — the shortest text that parses back to the same double. */
    public static String fmt(double v) {
        // EVERY DIGIT, because the precision is part of what an instrument measures, and no fixed
        // count suits every quantity one call renders.
        //
        // It was "%.1f", which suits a distance in blocks and destroys anything smaller: an angle in
        // hundredths of a radian read as one tenth in every column. Then "%.6g", six significant
        // figures, which suits an angle and destroys a coordinate: a shipyard point at 1.92e7 printed
        // as "1.92000e+07", a whole block of grain, so a body on a deck read 3 blocks off its lane
        // (measured 2026-10-26, `deck_carry`'s `local`). Each time the formatter, not the subject, was
        // what the numbers described.
        return Double.toString(v);
    }

    /** Compact entity-id list, for tagging which passengers a mount carried through a write. */
    public static String ids(List<Entity> entities) {
        StringBuilder sb = new StringBuilder("[");
        for (Entity e : entities) {
            if (sb.length() > 1) {
                sb.append(',');
            }
            sb.append(e.getEntityId());
        }
        return sb.append(']').toString();
    }

    /** JSON-safe: the trails and names recorded here carry no quotes, but a payload must not lie. */
    public static String json(String raw) {
        return raw == null ? "" : raw.replace('\\', '/').replace('"', '\'');
    }
}
