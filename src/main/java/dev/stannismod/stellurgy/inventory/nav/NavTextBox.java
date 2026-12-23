package dev.stannismod.stellurgy.inventory.nav;

import com.github.stannismod.gext.api.IListener;
import com.github.stannismod.gext.components.GBasic;
import com.github.stannismod.gext.utils.Align;
import com.github.stannismod.gext.utils.Alignment;
import com.github.stannismod.gext.utils.Bound;
import com.github.stannismod.gext.utils.FrameStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;

import java.util.ArrayList;

/**
 * The console's typed-input box: the panel chrome is the console's own (with a red border when
 * the typed value fails strict validation) and the text, caret and selection are a vanilla
 * {@link GuiTextField} drawn in its place.
 *
 * <p>The field is created in screen coordinates matching the widget's placement, and every
 * {@code initLayout} creates a fresh box seeded with the saved text — so a window resize never
 * leaves the field's text area shifted off its frame. Focus is owned by the screen: the box
 * reports a press to its owner and never claims or releases focus on its own.</p>
 */
public class NavTextBox extends GBasic {

    /** The vanilla text field this box draws; the screen types into it through {@code textboxKeyTyped}. */
    public final GuiTextField field;

    private final GuiNavigationComputer owner;
    private final String hint;
    private final int xoff;
    private final int innerWidth;
    private boolean invalid;

    private static final int BG = 0xFF0E151F;
    private static final int EDGE = 0xFF4A6B8A;
    private static final int EDGE_FOCUSED = 0xFF8AD8FF;
    private static final int EDGE_INVALID = 0xFFFF8585;
    private static final int HINT_RGB = 0xFFAFC0D2;

    NavTextBox(int fieldId, int screenBoxX, int screenBoxY, int w, int h, int xoff, int maxLen,
               String hint, String initialText, GuiNavigationComputer owner) {
        super(screenBoxX, screenBoxY, w, h, false, null, null, Bound.LEFT_TOP, Alignment.FIXED, 0, 0,
                new ArrayList<IListener>());
        this.owner = owner;
        this.hint = hint == null ? "" : hint;
        this.xoff = xoff;
        this.innerWidth = w - 2 * xoff;
        int screenTextX = screenBoxX + xoff;
        int screenTextY = screenBoxY + (h - 8) / 2;
        field = new GuiTextField(fieldId, Minecraft.getMinecraft().fontRenderer,
                screenTextX, screenTextY, innerWidth, 8);
        field.setEnableBackgroundDrawing(false);
        field.setMaxStringLength(maxLen);
        field.setVisible(true);
        field.setCanLoseFocus(false);
        field.setText(initialText == null ? "" : initialText);
        field.setFocused(false);
    }

    /** The typed text. */
    public String getText() {
        return field.getText();
    }

    /** Replace the typed text (screen state restore after a widget rebuild). */
    public void setText(String text) {
        field.setText(text == null ? "" : text);
        this.needUpdate = true;
    }

    /** The typed text, as the text-blocks report shows it. */
    public String[] getTextLines() {
        return new String[] { field.getText() };
    }

    /**
     * Mark this box as holding a value that failed strict validation. The red border stays until
     * the offending field is re-submitted, so the pilot can see WHICH box is wrong.
     */
    public void setInvalid(boolean invalid) {
        this.invalid = invalid;
        this.needUpdate = true;
    }

    private int fieldScreenX() {
        return getAbsoluteX() + xoff;
    }

    private int fieldScreenY() {
        return getAbsoluteY() + (getHeight() - 8) / 2;
    }

    @Override
    public void draw(int mouseX, int mouseY, float partialTicks) {
        int w = getWidth();
        int h = getHeight();
        Gui.drawRect(0, 0, w, h, BG);
        int edge = invalid ? EDGE_INVALID : (field.isFocused() ? EDGE_FOCUSED : EDGE);
        Gui.drawRect(0, 0, w, 1, edge);
        Gui.drawRect(0, h - 1, w, h, edge);
        Gui.drawRect(0, 0, 1, h, edge);
        Gui.drawRect(w - 1, 0, w, h, edge);
        if (field.getText().isEmpty() && !hint.isEmpty()) {
            Minecraft.getMinecraft().fontRenderer.drawString(hint, xoff, (h - 8) / 2.0F,
                    HINT_RGB & 0xFFFFFF, false);
        }
        // The field draws itself in SCREEN coordinates; the widget frame is drawn in the
        // translated space GBasic.render set up, so the translation is undone for the field and
        // its clip is a frame of its own, popped back to the enclosing depth in finally.
        GlStateManager.pushMatrix();
        GlStateManager.translate(-getX(), -getY(), 0.0F);
        int depthBefore = FrameStack.getInstance().size();
        try {
            FrameStack.getInstance().apply(new java.awt.Rectangle(
                    fieldScreenX(), fieldScreenY() - 1, innerWidth, 10));
            field.drawTextBox();
        } finally {
            FrameStack fs = FrameStack.getInstance();
            while (fs.size() > depthBefore) {
                fs.flush();
            }
        }
        GlStateManager.popMatrix();
    }

    @Override
    public void onMousePressed(int mouseX, int mouseY, int mouseButton) {
        if (!intersectsInner(mouseX, mouseY)) {
            return;
        }
        owner.setFocusedBox(this);
        // Screen coordinates: the caret is placed from where the pilot actually pressed.
        field.mouseClicked(getAbsoluteX() + mouseX, getAbsoluteY() + mouseY, mouseButton);
    }

    @Override
    public void onMouseReleased(int mouseX, int mouseY, int mouseButton) {
        // A text box has nothing to do on release; the layout still delivers it harmlessly.
    }
}
