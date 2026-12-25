package dev.stannismod.stellurgy.test.client;

import net.minecraft.client.Minecraft;

/**
 * Client-side test instrument resizing the internal render size and FBO through vanilla's own
 * {@code Minecraft#resize} entry point (which sets displayWidth/Height and recreates the FBO), so
 * a screenshot is taken at the style dictionary's declared review resolution rather than the
 * harness window's default size. Holds no fields; restoration passes the packed previous size back.
 */
public final class CaptureResolution {

    private CaptureResolution() {
    }

    /** Resizes to (width, height) and returns the previous size packed as oldWidth*100000 + oldHeight. */
    public static int resizeTo(int width, int height) {
        if (width < 320 || width > 3840 || height < 240 || height > 2160) {
            throw new IllegalArgumentException("capture resolution out of range: " + width + "x" + height);
        }
        Minecraft mc = Minecraft.getMinecraft();
        int previous = mc.displayWidth * 100000 + mc.displayHeight;
        mc.resize(width, height);
        return previous;
    }

    /** Reads the client's current FOV setting in tenths of a degree (vanilla default 70.0 -> 700). */
    public static int fovTenths() {
        return Math.round(Minecraft.getMinecraft().gameSettings.fovSetting * 10.0F);
    }
}
