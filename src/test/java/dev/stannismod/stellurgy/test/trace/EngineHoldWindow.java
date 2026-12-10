package dev.stannismod.stellurgy.test.trace;

/** Counts the actual input ticks and outgoing engine-start requests for one mount. */
public final class EngineHoldWindow implements TraceWindow {
    private final int entity;
    private int handle, ticks, plateau, sends, firstSendTicks = -1, lastHold;
    private EngineHoldWindow(int entity) { this.entity = entity; }
    public static int open(int entity) {
        EngineHoldWindow window = new EngineHoldWindow(entity); window.handle = SideTrace.client().open(window); return window.handle;
    }
    public static int peek(int handle) { return SideTrace.client().window(handle, EngineHoldWindow.class).record(); }
    public static int close(int handle) { return SideTrace.client().close(handle, EngineHoldWindow.class).record(); }
    public static void tick(int entity, int held) {
        for (EngineHoldWindow window : SideTrace.client().windows(EngineHoldWindow.class)) {
            if (window.entity != entity) continue;
            if (held == 0 && window.lastHold > 0)
                TestTrace.recordHere("engine_hold_released", "\"handle\":" + window.handle + ",\"entity\":" + entity);
            window.ticks++; window.lastHold = held;
            if (held == 60) window.plateau++;
        }
    }
    public static void sent(int entity, int held) {
        for (EngineHoldWindow window : SideTrace.client().windows(EngineHoldWindow.class)) {
            if (window.entity != entity) continue;
            if (window.sends == 0) window.firstSendTicks = held;
            window.sends++;
        }
    }
    private int record() {
        TestTrace.recordHere("engine_hold_window", "\"handle\":" + handle + ",\"entity\":" + entity + ",\"samples\":" + ticks
                + ",\"plateau\":" + plateau + ",\"sends\":" + sends + ",\"firstSendTicks\":" + firstSendTicks + ",\"lastHold\":" + lastHold);
        return sends;
    }
}
