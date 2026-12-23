package dev.stannismod.stellurgy.inventory.nav;

import com.github.stannismod.gext.api.IListener;
import com.github.stannismod.gext.components.GBasic;
import com.github.stannismod.gext.utils.Align;
import com.github.stannismod.gext.utils.Alignment;
import com.github.stannismod.gext.utils.Bound;
import dev.stannismod.stellurgy.navigation.NavLineSpec;
import dev.stannismod.stellurgy.navigation.NavScrollModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The forecast panel: the lines the pure forecast law decided, translated, wrapped to the panel's
 * width and scrolled — with the verdict kept on screen by bottom pinning.
 *
 * <p>Wrapping is recomputed only when the translated lines change, and every wrapped piece keeps
 * its logical line's colour, so a verdict that wraps to two rows reads as a verdict in both. The
 * scroll is the pure {@link NavScrollModel} reducer over one instance state: the wheel hands it a
 * direction, nothing else touches it. The scrollbar itself is NOT drawn here — it stands outside
 * the panel's frame, and the screen draws it from this box's geometry.</p>
 */
public class NavForecastBox extends GBasic {

    /** Physical lines the panel can show at once. */
    private static final int VISIBLE_LINES = 8;
    /** Row pitch in pixels (one font row). */
    private static final int LINE_PITCH = 9;
    /** Wrap width in pixels (panel width minus both inner margins). */
    private static final int WRAP_WIDTH = 186;

    private static final int BG = 0xFF121B28;
    private static final int EDGE = 0xFF4A6B8A;

    private List<NavLineSpec> logicalLines = new ArrayList<NavLineSpec>();
    private List<String> lastRenderedLogical = new ArrayList<String>();
    private List<String> allWrapped = new ArrayList<String>();
    private List<Integer> allWrappedColors = new ArrayList<Integer>();
    private NavScrollModel.State scroll = new NavScrollModel.State(0, true);

    NavForecastBox(int screenX, int screenY, int w, int h) {
        super(screenX, screenY, w, h, true, null, null, Bound.LEFT_TOP, Alignment.FIXED, 0, 0,
                new ArrayList<IListener>());
    }

    /**
     * Take a fresh snapshot's lines. Translation happens here (once, on the logical lines);
     * wrapping is rebuilt only when the translated content actually changed, so an unchanged
     * snapshot costs a comparison and no re-wrap.
     */
    public void setForecastLines(List<NavLineSpec> lines, Function<String, String> translator) {
        List<NavLineSpec> fresh = lines == null
                ? new ArrayList<NavLineSpec>() : new ArrayList<NavLineSpec>(lines);
        List<String> rendered = new ArrayList<String>(fresh.size());
        List<Integer> renderedColors = new ArrayList<Integer>(fresh.size());
        for (NavLineSpec spec : fresh) {
            rendered.add(spec.render(translator));
            renderedColors.add(NavPalette.roleRgb(spec.colorRole()));
        }
        logicalLines = fresh;
        if (!rendered.equals(lastRenderedLogical)) {
            List<String> wrapped = new ArrayList<String>();
            List<Integer> wrappedColors = new ArrayList<Integer>();
            FontRenderer font = Minecraft.getMinecraft().fontRenderer;
            for (int i = 0; i < rendered.size(); i++) {
                String text = rendered.get(i);
                if (text == null || text.isEmpty()) {
                    continue;
                }
                for (String piece : font.listFormattedStringToWidth(text, WRAP_WIDTH)) {
                    wrapped.add(piece);
                    wrappedColors.add(renderedColors.get(i));
                }
            }
            allWrapped = wrapped;
            allWrappedColors = wrappedColors;
            lastRenderedLogical = rendered;
        }
        this.needUpdate = true;
    }

    /** Restore the scroll state a previous widget instance held (window resize survival). */
    public void restoreScroll(int offset, boolean bottomPinned) {
        scroll = new NavScrollModel.State(Math.max(0, offset), bottomPinned);
        this.needUpdate = true;
    }

    /** Whether the scroll is pinned to the bottom. */
    public boolean isBottomPinned() {
        return scroll.bottomPinned;
    }

    /** The physical lines currently visible, in draw order. */
    public String[] getTextLines() {
        int start = getScrollOffset();
        int end = Math.min(allWrapped.size(), start + VISIBLE_LINES);
        String[] out = new String[Math.max(0, end - start)];
        for (int i = 0; i < out.length; i++) {
            out[i] = allWrapped.get(start + i);
        }
        return out;
    }

    /** Every wrapped physical line, whether visible or scrolled away. */
    public String[] getAllTextLines() {
        return allWrapped.toArray(new String[0]);
    }

    /** Whether the panel is long enough to need its scrollbar. */
    public boolean isScrollbarVisible() {
        return allWrapped.size() > VISIBLE_LINES;
    }

    /** The offset a draw shows right now (the bottom when pinned). */
    public int getScrollOffset() {
        return scroll.effectiveOffset(getMaxScroll());
    }

    /** The highest scroll offset there is. */
    public int getMaxScroll() {
        return Math.max(0, allWrapped.size() - VISIBLE_LINES);
    }

    /** How many wrapped physical lines exist (the scrollbar thumb is sized from this). */
    public int getTotalWrapped() {
        return allWrapped.size();
    }

    /** The colour of wrapped physical line {@code physicalIndex}. */
    public int getColorRgbAt(int physicalIndex) {
        return physicalIndex >= 0 && physicalIndex < allWrappedColors.size()
                ? allWrappedColors.get(physicalIndex) : 0xFFE8EEF5;
    }

    @Override
    public void onMouseScrolled(int mouseX, int mouseY, double amountScrolled) {
        if (!intersectsInner(mouseX, mouseY) || amountScrolled == 0.0) {
            return;
        }
        scroll = NavScrollModel.scroll(amountScrolled > 0.0, scroll, getMaxScroll());
        markDirty();
    }

    @Override
    public void draw(int mouseX, int mouseY, float partialTicks) {
        int w = getWidth();
        int h = getHeight();
        Gui.drawRect(0, 0, w, h, BG);
        Gui.drawRect(0, 0, w, 1, EDGE);
        Gui.drawRect(0, h - 1, w, h, EDGE);
        Gui.drawRect(0, 0, 1, h, EDGE);
        Gui.drawRect(w - 1, 0, w, h, EDGE);
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        int start = getScrollOffset();
        int end = Math.min(allWrapped.size(), start + VISIBLE_LINES);
        for (int i = start; i < end; i++) {
            font.drawString(allWrapped.get(i), 3.0F, 1.0F + (i - start) * LINE_PITCH,
                    getColorRgbAt(i), false);
        }
    }
}
