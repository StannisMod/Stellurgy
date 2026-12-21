package dev.stannismod.stellurgy.tile.hatch;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.SatelliteRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.satellite.SatelliteProperties;
import dev.stannismod.stellurgy.item.ItemPackedStructure;
import dev.stannismod.stellurgy.item.ItemSatellite;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.inventory.TextureResources;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.IButtonInventory;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleButton;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.hatch.TileInventoryHatch;
import dev.stannismod.stellurgy.libvulpes.util.INetworkMachine;
import dev.stannismod.stellurgy.libvulpes.util.MachineReach;
import dev.stannismod.stellurgy.network.PacketBackToRocketGui;
import dev.stannismod.stellurgy.satellite.SatellitePlacement;
import dev.stannismod.stellurgy.satellite.SatelliteRelease;
import dev.stannismod.stellurgy.util.IWeighted;
import dev.stannismod.stellurgy.util.RocketGuiNavigation;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.List;
import java.util.OptionalDouble;

public class TileSatelliteHatch extends TileInventoryHatch implements IWeighted, IButtonInventory, INetworkMachine {

    /** This hatch's own release button, clear of {@link RocketGuiNavigation#BUTTON_BACK_TO_ROCKET} in this GUI. */
    public static final int BUTTON_RELEASE = 42001;
    /** The hatch's net id for its own release; its chain carries no network ids, so the space is fresh. */
    private static final byte NET_RELEASE = 0;

    public TileSatelliteHatch() {
        super();
    }

    public TileSatelliteHatch(int i) {
        super(1);
        inventory.setCanInsertSlot(0, true);
        inventory.setCanExtractSlot(0, true);
    }

    @Override
    public String getModularInventoryName() {
        return "container.satellite";
    }

    @Override
    public List<ModuleBase> getModules(int ID, EntityPlayer player) {
        List<ModuleBase> modules = super.getModules(ID, player);
        RocketGuiNavigation.addBackButtonIfApplicable(modules, player, this);
        modules.add(new ModuleButton(62, 44, BUTTON_RELEASE,
                LibVulpes.proxy.getLocalizedString("msg.satelliteHatch.release"), this,
                TextureResources.buttonBuild,
                LibVulpes.proxy.getLocalizedString("msg.satelliteHatch.releaseTooltip")));
        return modules;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void onInventoryButtonPressed(int buttonId) {
        if (buttonId == RocketGuiNavigation.BUTTON_BACK_TO_ROCKET) {
            PacketHandler.sendToServer(new PacketBackToRocketGui(
                    this.world.provider.getDimension(),
                    this.pos
            ));
        } else if (buttonId == BUTTON_RELEASE) {
            PacketHandler.sendToServer(new PacketMachine(this, NET_RELEASE));
        }
    }

    // ---- The bay's own release ------------------------------------------------------------------
    //
    // One press, no panel: the satellite goes onto the orbit through where this hatch's craft stands,
    // at the purpose's default inclination — the type's preferred when the place admits it, else the
    // flattest plane through the place. The flight computer's release tab is where a number is typed;
    // this button does not read it.

    @Override
    public boolean canBeUsedBy(EntityPlayer player) {
        return MachineReach.reaches(player, this);
    }

    @Override
    public void writeDataToNetwork(ByteBuf out, byte id) {
        // The press carries nothing: the hatch acts on itself, on what it holds.
    }

    @Override
    public void readDataFromNetwork(ByteBuf in, byte packetId, NBTTagCompound nbt) {
        // Nothing was written, so nothing is read.
    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id, NBTTagCompound nbt) {
        if (!side.isServer() || id != NET_RELEASE) {
            return;
        }
        SatellitePlacement.Answer<String> outcome =
                SatelliteRelease.releaseAt(this, this, OptionalDouble.empty());
        if (!outcome.isPresent()) {
            // Refuse-and-stay: the hatch keeps what it holds and the presser is told the reason.
            Stellurgy.logger.warn("[RELEASE] a release from the hatch at " + pos + " was refused: "
                    + outcome.refusal());
            player.sendMessage(new TextComponentTranslation("msg.satelliteHatch.releaseRefused",
                    outcome.refusal()));
            return;
        }
        Stellurgy.logger.info("[RELEASE] " + outcome.get());
        player.sendMessage(new TextComponentTranslation("msg.satelliteHatch.released"));
    }

    public SatelliteBase getSatellite() {

        ItemStack itemStack = inventory.getStackInSlot(0);
        if (!itemStack.isEmpty() && itemStack.getItem() instanceof ItemSatellite && SatelliteRegistry.getSatelliteProperties(itemStack) != null) {
            SatelliteProperties properties = SatelliteRegistry.getSatelliteProperties(itemStack);

            if (properties == null)
                return null;

            SatelliteBase satellite = SatelliteRegistry.getNewSatellite(properties.getSatelliteType());

            if (satellite == null)
                return null;

            satellite.setProperties(itemStack);
            return satellite;
        } else
            return null;
    }

    @Override
    public float getWeight() {
        ItemStack stack = inventory.getStackInSlot(0);
        if (stack.isEmpty()) {
            return 0.0F;
        }

        if (stack.getItem() instanceof ItemSatellite && SatelliteRegistry.getSatelliteProperties(stack) != null) {
            SatelliteProperties properties = SatelliteRegistry.getSatelliteProperties(stack);

            if (properties == null)
                return 0.0F;

            return properties.getWeight();
        }

        if (stack.getItem() instanceof ItemPackedStructure) {
            ItemPackedStructure struct = (ItemPackedStructure) stack.getItem();

            return struct.getStructure(stack).getWeight();
        }

        return 0;
    }
}