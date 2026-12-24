package dev.stannismod.stellurgy.inventory.nav;

import com.github.stannismod.gext.api.IListener;
import com.github.stannismod.gext.components.GBasic;
import com.github.stannismod.gext.utils.Align;
import com.github.stannismod.gext.utils.Alignment;
import com.github.stannismod.gext.utils.Bound;
import dev.stannismod.stellurgy.navigation.NavTextFit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;

import java.util.ArrayList;

/**
 * One line of console readout text, clipped to its own box by trimming rather than by scissors:
 * a long localisation narrows to an ellipsis inside the line's width instead of running under
 * the next control.
 *
 * <p>{@link #getTextLines()} reports the exact drawn string, so what a test reads and what a
 * pilot sees are the same value.</p>
 */
public class NavTextLine extends GBasic {

    private String text = "";
    private int colorRgb = 0xE8EEF5;

    NavTextLine(int screenX, int screenY, int w, int h) {
        super(screenX, screenY, w, h, true, null, null, Bound.LEFT_TOP, Alignment.FIXED, 0, 0,
                new ArrayList<IListener>());
    }

    /** Set the line's text and colour. {@code null} text is the empty line. */
    public void setText(String text, int colorRgb) {
        this.text = text == null ? "" : text;
        this.colorRgb = colorRgb;
        this.needUpdate = true;
    }

    /** The text this line shows. */
    public String getText() {
        return text;
    }

    /** The exactly-1-element array of the string this line draws (trimmed form included). */
    public String[] getTextLines() {
        return new String[] { fitted() };
    }

    private String fitted() {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        return NavTextFit.fitToWidth(text, getWidth(), font::getStringWidth);
    }

    @Override
    public void draw(int mouseX, int mouseY, float partialTicks) {
        String fit = fitted();
        if (!fit.isEmpty()) {
            Minecraft.getMinecraft().fontRenderer.drawString(fit, 0.0F, 0.0F, colorRgb & 0xFFFFFF, false);
        }
    }
}
