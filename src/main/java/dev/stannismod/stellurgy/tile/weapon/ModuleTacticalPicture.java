package dev.stannismod.stellurgy.tile.weapon;

import dev.stannismod.stellurgy.client.ShipFrameCamera;
import dev.stannismod.stellurgy.libvulpes.inventory.GuiModular;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.sensor.TacticalDisplay;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.Locale;

/** Paginated instrument and a separate console order strip, relative to the containing panel. */
final class ModuleTacticalPicture extends ModuleBase {
    private static final int ROWS = 4;
    private static final int ROW_TOP = 39;
    private static final int ROW_HEIGHT = 23;
    private static final int ORDER_TOP = 148;
    private final TileWeaponConsole console;
    private NBTTagCompound snapshot = new NBTTagCompound();
    private String selected;
    private int page;
    private boolean commandsPage;
    private boolean delegationPage;
    private final java.util.List<dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem> controlSlots =
            new java.util.ArrayList<>(dev.stannismod.stellurgy.ship.driver.ShipIntentCommands.controllableSlots());
    private final dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTextBox rangeField;
    private final dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTextBox ageField;

    ModuleTacticalPicture(TileWeaponConsole console) {
        super(8, 20);
        this.console = console;
        sizeX = 160;
        sizeY = 140;
        rangeField = new dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTextBox(console,
                offsetX, ROW_TOP + 10, 72, 14, 20);
        ageField = new dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleTextBox(console,
                offsetX + 88, ROW_TOP + 10, 72, 14, 20);
    }

    void receive(NBTTagCompound tag) {
        snapshot = tag.copy();
        NBTTagList contacts = snapshot.getTagList("contacts", 10);
        page = Math.min(page, Math.max(0, (contacts.tagCount() - 1) / ROWS));
        boolean found = false;
        for (int i = 0; i < contacts.tagCount(); i++) {
            found |= contacts.getCompoundTagAt(i).getString("key").equals(selected);
        }
        if (!found) selected = null;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void renderForeground(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, float z,
                                 GuiContainer gui, FontRenderer font) {
        String status = !snapshot.hasKey("sensors") ? "waiting"
                : snapshot.getInteger("sensors") == 0 ? "noSensors"
                : snapshot.getBoolean("degraded") ? "degraded" : "measured";
        font.drawString(font.trimStringToWidth(I18n.format("msg.tactical." + status), sizeX), offsetX, offsetY, 0x303030);
        if (commandsPage) {
            if (delegationPage) renderDelegation(font);
            else renderCommands(guiOffsetX, guiOffsetY, mouseX, mouseY, z, gui, font);
            return;
        }
        NBTTagList rows = snapshot.getTagList("contacts", 10);
        font.drawString(font.trimStringToWidth(I18n.format("msg.tactical.page", page + 1, Math.max(1, (rows.tagCount() + ROWS - 1) / ROWS)), 98),
                offsetX, offsetY + 10, 0x303030);
        font.drawString(font.trimStringToWidth(I18n.format("msg.decision.shipOrders"), 60), offsetX + 100, offsetY + 10,
                snapshot.getBoolean("shipOrders") ? 0x202020 : 0x888888);
        Vec3d eye = gui.mc.player.getPositionEyes(1);
        Vec3d look = gui.mc.player.getLook(1);
        double[] shipUp = ShipFrameCamera.shipUpFor(gui.mc.player, 1);
        Vec3d up = shipUp == null ? new Vec3d(0, 1, 0) : new Vec3d(shipUp[0], shipUp[1], shipUp[2]);
        if (dev.stannismod.stellurgy.client.DeckLook.isActive()) {
            dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat ship =
                    dev.stannismod.stellurgy.client.DeckLook.slerpedShipQuat(gui.mc.player, 1);
            if (ship != null) {
                double[] cameraUp = ship.mul(dev.stannismod.stellurgy.client.DeckLook.lookQuat()).rotate(0, 1, 0);
                up = new Vec3d(cameraUp[0], cameraUp[1], cameraUp[2]);
            }
        }
        // At a vertical look the camera's yaw still defines right; avoid a zero cross product.
        if (look.crossProduct(up).lengthSquared() < 1.0E-12D) {
            double yaw = Math.toRadians(gui.mc.player.rotationYaw);
            up = new Vec3d(-Math.cos(yaw), 0, -Math.sin(yaw)).crossProduct(look);
        }
        for (int row = 0; row < ROWS && page * ROWS + row < rows.tagCount(); row++) {
            NBTTagCompound contact = rows.getCompoundTagAt(page * ROWS + row);
            int top = ROW_TOP + row * ROW_HEIGHT;
            int colour = colour(contact.getString("class"));
            int halfWidth = TacticalDisplay.markHalfWidth(contact.getDouble("quality"));
            Gui.drawRect(offsetX - 1, top + 3 - halfWidth, offsetX + 2 * halfWidth + 1, top + 6 + halfWidth, 0xff202020);
            Gui.drawRect(offsetX, top + 4 - halfWidth, offsetX + 2 * halfWidth, top + 5 + halfWidth,
                    "WHITE".equals(contact.getString("class")) ? 0xffffffff : colour | 0xff000000);
            double[] relative = TacticalDisplay.relative(new Vec3d(contact.getDouble("x"), contact.getDouble("y"),
                    contact.getDouble("z")), eye, look, up);
            String provenance = contact.getString("designation");
            String marker = "none".equals(provenance) ? "" : I18n.format("msg.tactical." + provenance);
            String heading = (contact.getString("key").equals(selected) ? ">" : " ") + (page * ROWS + row + 1) + " "
                    + I18n.format("msg.tactical.class." + contact.getString("class")) + " " + marker;
            font.drawString(font.trimStringToWidth(heading, 145), offsetX + 12, top, colour);
            font.drawString(String.format(Locale.ROOT, "%+.0f°/%+.0f° %.0fm Q%.0f%%",
                    relative[1], relative[2], relative[0], contact.getDouble("quality") * 100), offsetX, top + 10, 0x303030);
            if (contact.getString("key").equals(selected) && !snapshot.getBoolean("designationLost")) {
                font.drawString(I18n.format("msg.tactical.age", contact.getLong("age") / 20.0D), offsetX, 133, 0x303030);
            }
        }
        if (rows.tagCount() == 0 && snapshot.hasKey("sensors")) {
            font.drawString(I18n.format("msg.tactical.noContacts"), offsetX, ROW_TOP, 0x303030);
        }
        if (snapshot.getBoolean("designationLost")) {
            font.drawString(I18n.format("msg.tactical.designationLost"), offsetX, 133, 0x303030);
        }
        Gui.drawRect(offsetX, ORDER_TOP - 2, offsetX + sizeX, ORDER_TOP + 12, 0xff606060);
        Gui.drawRect(offsetX + 1, ORDER_TOP - 1, offsetX + sizeX - 1, ORDER_TOP + 11, 0xffc6c6c6);
        font.drawString("<", offsetX, ORDER_TOP, 0x303030);
        font.drawString(I18n.format("msg.tactical.designate"), offsetX + 16, ORDER_TOP,
                selected == null ? 0x888888 : 0x202020);
        font.drawString(">", offsetX + sizeX - 8, ORDER_TOP, 0x303030);
    }

    private static int colour(String classification) {
        switch (classification) {
            case "GREEN": return 0x08782b;
            case "YELLOW": return 0x8a6800;
            case "RED": return 0xb02020;
            default: return 0x606070;
        }
    }

    @SideOnly(Side.CLIENT)
    private void renderCommands(int guiOffsetX, int guiOffsetY, int mouseX, int mouseY, float z,
                                GuiContainer gui, FontRenderer font) {
        font.drawString(I18n.format("msg.decision.backToPicture"), offsetX, offsetY + 10, 0x202020);
        font.drawString(I18n.format("msg.decision.control"), offsetX + 88, offsetY + 10, 0x202020);
        font.drawString(I18n.format("msg.decision.range"), offsetX, ROW_TOP, 0x303030);
        font.drawString(I18n.format("msg.decision.maximumAge"), offsetX + 88, ROW_TOP, 0x303030);
        rangeField.renderForeground(guiOffsetX, guiOffsetY, mouseX, mouseY, z, gui, font);
        ageField.renderForeground(guiOffsetX, guiOffsetY, mouseX, mouseY, z, gui, font);
        dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder[] orders =
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.values();
        for (int index = 0; index < orders.length; index++) {
            int x = offsetX + index % 2 * 82, y = ROW_TOP + 27 + index / 2 * 16;
            Gui.drawRect(x, y, x + 76, y + 14, 0xff909090);
            Gui.drawRect(x + 1, y + 1, x + 75, y + 13, 0xffc6c6c6);
            font.drawString(font.trimStringToWidth(I18n.format("msg.decision.order." + orders[index].name().toLowerCase(Locale.ROOT)), 72),
                    x + 2, y + 3, orders[index].needsContact() && selected == null ? 0x888888 : 0x202020);
        }
    }

    @SideOnly(Side.CLIENT)
    private void renderDelegation(FontRenderer font) {
        font.drawString(I18n.format("msg.decision.backToOrders"), offsetX, offsetY + 10, 0x202020);
        NBTTagCompound writers = snapshot.getCompoundTag("commandWriters");
        for (int row = 0; row < controlSlots.size(); row++) {
            int y = ROW_TOP + row * 31;
            String writer = writers.getString(controlSlots.get(row).name());
            font.drawString(I18n.format("msg.decision.slot." + controlSlots.get(row).name().toLowerCase(Locale.ROOT)) + ": "
                    + I18n.format(writer.isEmpty() ? "msg.decision.controlUnknown"
                    : "msg.decision.writer." + writer.toLowerCase(Locale.ROOT)), offsetX, y, 0x303030);
            for (int column = 0; column < 2; column++) {
                int x = offsetX + column * 82;
                Gui.drawRect(x, y + 11, x + 76, y + 25, 0xff909090);
                Gui.drawRect(x + 1, y + 12, x + 75, y + 24, 0xffc6c6c6);
                font.drawString(I18n.format(column == 0 ? "msg.decision.reclaim" : "msg.decision.delegate"), x + 2, y + 14, 0x202020);
            }
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean keyTyped(char key, int code) {
        if (!commandsPage || delegationPage) return true;
        boolean range = rangeField.keyTyped(key, code);
        boolean age = ageField.keyTyped(key, code);
        return range && age;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void onMouseClicked(GuiModular gui, int x, int y, int button) {
        if (button != 0 || x < offsetX || x >= offsetX + sizeX) return;
        if (commandsPage) {
            if (delegationPage) {
                if (y >= offsetY + 10 && y < ROW_TOP) { delegationPage = false; return; }
                int row = (y - ROW_TOP) / 31;
                int column = (x - offsetX) / 82;
                if (y < ROW_TOP || row >= controlSlots.size() || (y - ROW_TOP) % 31 < 11 || (y - ROW_TOP) % 31 >= 25
                        || column > 1 || (x - offsetX) % 82 >= 76) return;
                console.commandWriterFromDisplay(controlSlots.get(row), column == 0
                        ? dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER
                        : dev.stannismod.stellurgy.api.sensor.OrderProvenance.AUTONOMOUS);
                return;
            }
            rangeField.onMouseClicked(gui, x, y, button);
            ageField.onMouseClicked(gui, x, y, button);
            if (y >= offsetY + 10 && y < ROW_TOP) {
                if (x >= offsetX + 88) delegationPage = true;
                else commandsPage = false;
                return;
            }
            int top = ROW_TOP + 27;
            if (y >= top && y < top + 5 * 16 && (y - top) % 16 < 14) {
                int column = (x - offsetX) / 82;
                if ((x - offsetX) % 82 >= 76) return;
                int index = (y - top) / 16 * 2 + column;
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder[] orders =
                        dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.values();
                if (index < orders.length && (!orders[index].needsContact() || selected != null))
                    console.shipOrderFromDisplay(orders[index], selected, rangeField.getText(), ageField.getText());
            }
            return;
        }
        if (y >= offsetY + 10 && y < ROW_TOP && x >= offsetX + 100 && snapshot.getBoolean("shipOrders")) {
            commandsPage = true;
            return;
        }
        NBTTagList rows = snapshot.getTagList("contacts", 10);
        if (y >= ORDER_TOP && y < ORDER_TOP + 12) {
            if (x < offsetX + 12) page = Math.max(0, page - 1);
            else if (x >= offsetX + sizeX - 12) page = Math.min(Math.max(0, (rows.tagCount() - 1) / ROWS), page + 1);
            else if (selected != null) console.designateFromDisplay(selected);
        } else if (y >= ROW_TOP && y < ROW_TOP + ROWS * ROW_HEIGHT) {
            int index = page * ROWS + (y - ROW_TOP) / ROW_HEIGHT;
            selected = index < rows.tagCount() ? rows.getCompoundTagAt(index).getString("key") : null;
        }
    }
}
