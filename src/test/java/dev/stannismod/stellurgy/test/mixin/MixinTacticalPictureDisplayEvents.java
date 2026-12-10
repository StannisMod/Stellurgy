package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads consumed measurements and actual font calls, not incoming packets or a parallel renderer. */
@Mixin(targets = "dev.stannismod.stellurgy.tile.weapon.ModuleTacticalPicture")
public abstract class MixinTacticalPictureDisplayEvents {
    @Shadow private NBTTagCompound snapshot;
    @org.spongepowered.asm.mixin.Unique
    private final java.util.Map<String, String> stellurgyTest$drawn = new java.util.HashMap<>();
    @org.spongepowered.asm.mixin.Unique
    private int stellurgyTest$markWidth;
    @org.spongepowered.asm.mixin.Unique
    private String stellurgyTest$measurement = "";

    @Inject(method = "receive", at = @At("TAIL"), require = 1)
    private void stellurgyTest$received(NBTTagCompound incoming, CallbackInfo ci) {
        TestTrace.instrumentHere("tactical_display_receive");
        JsonArray contacts = new JsonArray();
        NBTTagList rows = snapshot.getTagList("contacts", 10);
        StringBuilder measurement = new StringBuilder();
        for (int i = 0; i < rows.tagCount(); i++) {
            NBTTagCompound row = rows.getCompoundTagAt(i);
            JsonObject contact = new JsonObject();
            for (String key : new String[]{"key", "class", "designation"}) contact.addProperty(key, row.getString(key));
            for (String key : new String[]{"x", "y", "z", "quality"}) contact.addProperty(key, row.getDouble(key));
            contact.addProperty("age", row.getLong("age"));
            contacts.add(contact);
            measurement.append(row.getString("key")).append('/').append(row.getString("class"))
                    .append('/').append(row.getDouble("quality")).append(';');
        }
        stellurgyTest$measurement = measurement.toString();
        TestTrace.recordHere("tactical_display_received", "\"contacts\":" + contacts
                + ",\"sensors\":" + snapshot.getInteger("sensors")
                + ",\"degraded\":" + snapshot.getBoolean("degraded")
                + ",\"designationLost\":" + snapshot.getBoolean("designationLost"));
    }

    @Redirect(method = "renderForeground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Gui;drawRect(IIIII)V"), require = 1)
    private void stellurgyTest$mark(int left, int top, int right, int bottom, int colour) {
        stellurgyTest$markWidth = right - left;
        net.minecraft.client.gui.Gui.drawRect(left, top, right, bottom, colour);
    }

    @Redirect(method = "renderForeground", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/FontRenderer;drawString(Ljava/lang/String;III)I"), require = 1)
    private int stellurgyTest$text(FontRenderer font, String text, int x, int y, int colour) {
        TestTrace.instrumentHere("tactical_display_draw");
        String signature = text + ":" + stellurgyTest$markWidth + ":" + stellurgyTest$measurement;
        if (!signature.equals(stellurgyTest$drawn.put(x + "," + y, signature))) TestTrace.recordHere("tactical_display_text", "\"text\":\"" + TestTrace.json(text)
                + "\",\"x\":" + x + ",\"y\":" + y + ",\"colour\":" + colour
                + ",\"markWidth\":" + stellurgyTest$markWidth);
        return font.drawString(text, x, y, colour);
    }
}
