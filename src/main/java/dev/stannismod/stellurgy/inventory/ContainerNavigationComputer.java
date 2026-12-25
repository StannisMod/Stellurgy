package dev.stannismod.stellurgy.inventory;

import dev.stannismod.stellurgy.item.ItemMemoryCrystal;
import dev.stannismod.stellurgy.navigation.CrystalEntry;
import dev.stannismod.stellurgy.tile.TileNavigationComputer;
import dev.stannismod.stellurgy.universe.InfoTier;
import dev.stannismod.stellurgy.universe.PlanetInfoField;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import java.util.Collections;
import java.util.Map;

/**
 * The navigation console's container: two crystal slots beside the player's
 * hotbar, and the inspected dossier the server's redacted answer lands in.
 *
 * <p>The slots are the whole inventory contract. Slot {@code 0} is the crystal
 * being copied FROM, slot {@code 1} is the ship's own — the source of every
 * jump target — and slots {@code 2..10} are the hotbar. There is no main
 * inventory grid, matching the window the console opens with. The two crystal
 * slots take crystals only, one stack of one, and a shift-click never routes a
 * hotbar crystal into the copy-source slot.</p>
 *
 * <p>The dossier fields ({@code navInfoTier}, {@code navInfoFields}) are the
 * client-side landing place of the server's redacted {@code PacketNavBodyInfo}
 * answer. They belong to this one open container instance — never to a static —
 * so two players inspecting two consoles can never see each other's answers,
 * and a closed window forgets what was inspected.</p>
 */
public class ContainerNavigationComputer extends Container {

    private final TileNavigationComputer tile;

    /** The tier the server last answered for the inspected entry; {@code null} until one lands. */
    private InfoTier navInfoTier;
    /** The redacted fields the server last answered; a defensive copy, {@code null} until one lands. */
    private Map<PlanetInfoField, String> navInfoFields;
    /** Which crystal entry the dossier on screen belongs to; {@code -1} = nothing inspected. */
    private int inspectedCrystalIndex = -1;

    public ContainerNavigationComputer(EntityPlayer player, TileNavigationComputer tile) {
        this.tile = tile;
        addSlotToContainer(new NavCrystalSlot(tile, TileNavigationComputer.SLOT_SOURCE, 14, 321));
        addSlotToContainer(new NavCrystalSlot(tile, TileNavigationComputer.SLOT_SHIP, 106, 321));
        for (int j = 0; j < 9; j++) {
            addSlotToContainer(new Slot(player.inventory, j, 444 + 18 * j, 321));
        }
    }

    @Override
    public boolean canInteractWith(EntityPlayer playerIn) {
        return playerIn != null && tile != null && tile.canInteractWithContainer(playerIn);
    }

    /**
     * Shift-click routing. A hotbar stack goes nowhere but into the SHIP crystal slot, and only
     * when it is a crystal — a hotbar crystal never lands in the copy-source slot, and a
     * non-crystal goes nowhere at all. A crystal slot's stack goes to the hotbar, never into the
     * other crystal slot.
     *
     * <p>The return value follows the vanilla {@code QUICK_MOVE} loop's safety contract: the loop
     * re-calls this method while the returned stack is non-empty and matches what the slot still
     * holds, so a refusal that returned the unchanged stack would spin the loop forever on the
     * server thread. The move is therefore bounded and the ORIGINAL stack is returned only when
     * the slot's count strictly decreased; every refusal answers {@link ItemStack#EMPTY}.</p>
     */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer playerIn, int index) {
        if (index < 0 || index >= inventorySlots.size()) return ItemStack.EMPTY;
        Slot slot = inventorySlots.get(index);
        ItemStack stack = slot.getStack();
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack before = stack.copy();
        int beforeCount = stack.getCount();
        if (index >= 2) {
            // Hotbar to console: only a memory crystal, and only into the ship's own slot — a
            // non-crystal answers EMPTY at once and never scans the crystal slots.
            if (!ItemMemoryCrystal.isCrystal(stack)) return ItemStack.EMPTY;
            mergeItemStack(stack, 1, 2, false);
        } else {
            mergeItemStack(stack, 2, 11, false);
        }
        if (stack.isEmpty()) {
            slot.putStack(ItemStack.EMPTY);
        } else {
            slot.onSlotChanged();
        }
        // The tile writes a crystal's starter memory on insert, and only on the server, so the
        // client's own prediction of this transfer holds an unseeded stack. Vanilla then sees the
        // predicted answer match and raises isChangingQuantityOnly around its post-click
        // detectAndSendChanges, under which EntityPlayerMP.sendSlotContents drops the slot packet —
        // the open client would keep an unseeded crystal until the screen reopens. Push the
        // authoritative slots here instead, while that flag is still down; this is the same
        // act-then-detect shape vanilla uses for enchant-item clicks.
        if (!playerIn.world.isRemote) {
            detectAndSendChanges();
        }
        int afterCount = slot.getStack().isEmpty() ? 0 : slot.getStack().getCount();
        return afterCount < beforeCount ? before : ItemStack.EMPTY;
    }

    /**
     * Point the dossier at {@code crystalIndex}. Clearing the stored answer happens only when the
     * index actually changes: a double-click's second inspection of the already-selected pin must
     * not wipe the dossier in the gap before the fresh answer arrives.
     */
    public void selectForInspection(int crystalIndex) {
        if (crystalIndex != this.inspectedCrystalIndex) {
            this.inspectedCrystalIndex = crystalIndex;
            this.navInfoFields = null;
            this.navInfoTier = null;
        }
    }

    /**
     * Take the server's redacted answer for the inspected entry. The answer is accepted only when
     * it is genuinely for THAT entry: the reply must name the inspected entry's cell as its
     * {@code COORDINATE}. A reply that arrives after the pilot has moved on to another pin names
     * the old pin's cell and is dropped whole — leaving the current pin's card untouched rather
     * than overwriting it with a stale answer that would read as fresh.
     */
    public void acceptBodyInfo(InfoTier tier, Map<PlanetInfoField, String> fields) {
        if (fields == null || this.inspectedCrystalIndex < 0) return;
        java.util.List<CrystalEntry> entries = ItemMemoryCrystal.memoryOf(getSlot(1).getStack()).list();
        if (this.inspectedCrystalIndex >= entries.size()) return;
        CrystalEntry inspected = entries.get(this.inspectedCrystalIndex);
        if (inspected == null || inspected.coord() == null) return;
        String wantCell = inspected.coord().cellKey();
        if (!wantCell.equals(fields.get(PlanetInfoField.COORDINATE))) return;
        this.navInfoFields = new java.util.LinkedHashMap<>(fields);
        this.navInfoTier = tier == null ? InfoTier.TELESCOPE : tier;
    }

    /** The tier of the inspected entry's answer, or {@code null} when nothing has landed. */
    public InfoTier getInspectedTier() {
        return navInfoTier;
    }

    /** The redacted fields of the inspected entry's answer, or {@code null} when nothing has landed. */
    public Map<PlanetInfoField, String> getInspectedFields() {
        return navInfoFields == null ? null : Collections.unmodifiableMap(navInfoFields);
    }

    /** Which crystal entry the on-screen dossier belongs to; {@code -1} = nothing inspected. */
    public int getInspectedCrystalIndex() {
        return inspectedCrystalIndex;
    }
}
