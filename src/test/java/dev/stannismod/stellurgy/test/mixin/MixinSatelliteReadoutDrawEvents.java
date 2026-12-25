package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.gui.FontRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Observation-only hook on the readout page's per-row draw call: records the post-trim text handed to
 * FontRenderer.drawString when it shows an overrange marker, and notes the instrument on every row draw so
 * instrument-entered survives any marker change. Performs the forwarded call once on unchanged arguments.
 */
@Mixin(targets = "dev.stannismod.stellurgy.inventory.modules.ModuleSatelliteReadout")
public abstract class MixinSatelliteReadoutDrawEvents {
    @Redirect(method = "drawLog", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;III)I", ordinal = 2), require = 1)
    private int stellurgyTest$drawnRow(FontRenderer font, String text, int x, int y, int colour) {
        TestTrace.instrumentHere("satellite_readout_row_drawn");
        if (text != null && text.contains("OVER_RANGE")) {
            JsonObject payload = new JsonObject();
            payload.addProperty("text", text);
            String json = payload.toString();
            TestTrace.recordHere("satellite_readout_row_drawn", json.substring(1, json.length() - 1));
        }
        return font.drawString(text, x, y, colour);
    }
}
