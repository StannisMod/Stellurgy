package dev.stannismod.stellurgy.inventory.nav;

import com.github.stannismod.gext.api.IGraphicsComponent;
import com.github.stannismod.gext.api.IGraphicsLayout;
import com.github.stannismod.gext.api.IListener;
import com.github.stannismod.gext.components.GButton;
import com.github.stannismod.gext.utils.Align;
import com.github.stannismod.gext.utils.Alignment;
import com.github.stannismod.gext.utils.Bound;
import dev.stannismod.stellurgy.navigation.NavTextFit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The navigation console's push button: a flat panel button whose palette states are the console's
 * own (normal, selected, armed, danger) rather than gext's texture skin.
 *
 * <p>The caption belongs to this class, not to the wrapped gext label — the console re-captions
 * its buttons from synced machine state every frame, and {@link #getLabelText()} answers the
 * caption directly so a screen reader or test sees exactly what the button shows. The drawn text
 * is trimmed by {@link NavTextFit} to the button's own width minus its padding, so a long
 * localisation never bleeds into a neighbouring control.</p>
 */
public class NavButton extends GButton {

    /** The button's palette state; the armed and danger states carry meaning, not decoration. */
    public enum Style { NORMAL, SELECTED, ARM, DANGER }

    private static final int BG_NORMAL = 0xFF263449;
    private static final int BG_HOVER = 0xFF31435E;
    private static final int BG_SELECTED = 0xFF2B4A5E;
    private static final int BG_ARM = 0xFF2B3B2E;
    private static final int BG_DANGER = 0xFF2E2630;
    private static final int BG_DISABLED = 0xFF1A222E;
    private static final int EDGE_NORMAL = 0xFF4A6B8A;
    private static final int EDGE_DISABLED = 0xFF2E3D4F;
    private static final int EDGE_ARM = 0xFF7BE495;
    private static final int EDGE_DANGER = 0xFF6B4A5A;
    private static final int EDGE_SELECTED = 0xFF8AD8FF;
    private static final int TEXT_NORMAL = 0xFFE8EEF5;
    private static final int TEXT_MUTED = 0xFFAFC0D2;
    private static final int TEXT_ARM = 0xFF7BE495;

    private String caption = "";
    private Style style = Style.NORMAL;

    @SuppressWarnings("unchecked")
    NavButton(int x, int y, int w, int h, int tag, Style style) {
        super(x, y, w, h, true, null, null, Bound.LEFT_TOP, Alignment.FIXED, 0, 0,
                new ArrayList<IListener>(), null, new Consumer[3]);
        setTag(tag);
        this.style = style;
    }

    /** The palette state; drawn the next frame. */
    public void setStyle(Style style) {
        this.style = style == null ? Style.NORMAL : style;
        this.needUpdate = true;
    }

    /** The palette state in force. */
    public Style getStyle() {
        return style;
    }

    /** Set the caption shown on (and reported by) this button. */
    public void setCaption(String text) {
        this.caption = text == null ? "" : text;
        this.needUpdate = true;
    }

    @Override
    public String getLabelText() {
        return caption;
    }

    @Override
    public void setLabelText(String text) {
        setCaption(text);
    }

    @Override
    public void draw(int mouseX, int mouseY, float partialTicks) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        boolean hover = isEnabled() && intersectsInner(mouseX, mouseY);
        int bg;
        int edge;
        int text;
        if (!isEnabled()) {
            bg = BG_DISABLED;
            edge = EDGE_DISABLED;
            text = TEXT_MUTED;
        } else if (style == Style.ARM) {
            bg = BG_ARM;
            edge = EDGE_ARM;
            text = TEXT_ARM;
        } else if (style == Style.DANGER) {
            bg = BG_DANGER;
            edge = EDGE_DANGER;
            text = TEXT_NORMAL;
        } else if (style == Style.SELECTED) {
            bg = BG_SELECTED;
            edge = EDGE_SELECTED;
            text = TEXT_NORMAL;
        } else {
            bg = hover ? BG_HOVER : BG_NORMAL;
            edge = EDGE_NORMAL;
            text = TEXT_NORMAL;
        }
        int w = getWidth();
        int h = getHeight();
        Gui.drawRect(0, 0, w, h, bg);
        Gui.drawRect(0, 0, w, 1, edge);
        Gui.drawRect(0, h - 1, w, h, edge);
        Gui.drawRect(0, 0, 1, h, edge);
        Gui.drawRect(w - 1, 0, w, h, edge);
        String fit = NavTextFit.fitToWidth(caption, Math.max(0, w - 10), font::getStringWidth);
        if (!fit.isEmpty()) {
            font.drawString(fit, (w - font.getStringWidth(fit)) / 2.0F, (h - 8) / 2.0F, text, false);
        }
    }
}
