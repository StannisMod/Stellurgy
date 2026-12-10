package dev.stannismod.stellurgy.tile.multiblock;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.gravity.GravitySource;
import dev.stannismod.stellurgy.gravity.GravitySources;
import dev.stannismod.stellurgy.inventory.TextureResources;
import dev.stannismod.stellurgy.inventory.modules.ModuleSideSelectorTooltipOverlay;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.libvulpes.util.ZUtils.RedstoneState;
import dev.stannismod.stellurgy.tile.heat.TileWasteHeatPowerConsumer;
import dev.stannismod.stellurgy.util.AudioRegistry;
import io.netty.buffer.ByteBuf;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.relauncher.Side;

import java.util.LinkedList;
import java.util.List;
import dev.stannismod.stellurgy.libvulpes.util.MachineReach;

/**
 * An area gravity block: while it runs it sustains one gravity field of the shape the player chose — uniform
 * along the faces selected, toward or away from the block, toward a line or a plane through it — over a box
 * around it, felt by every body there through the one gravity resolution (system doc gravity-field). On a
 * craft the field stands in the craft's frame and moves with it; in the world it stands in the world's. It
 * never moves a body itself.
 */
public class TileAreaGravityController extends TileWasteHeatPowerConsumer implements ISliderBar, IGuiCallback {

    /**
     * How far inside its box the field reaches full strength, in blocks, until the player moves the slider.
     * PROVISIONAL: the width is to be measured as the narrowest at which a body's frame, once it turns with
     * the field, turns smoothly enough; until a frame turns, any positive width keeps the passage across the
     * edge smooth, and two leaves full strength over 80 % of the smallest box (half-side 10) along each axis.
     */
    private static final int BLEND_DEFAULT_BLOCKS = 2;
    /**
     * The blend slider's bounds, in blocks: one block, the finest a player can place a body by; and the
     * smallest box's half-side, past which a blend would leave no full-strength core at all.
     */
    private static final int BLEND_MIN_BLOCKS = 1;
    private static final int BLEND_MAX_BLOCKS = 10;

    /** The packet the shape button sends; 3, 4 and 5 are the sliders, the face selectors and redstone. */
    private static final byte PACKET_SHAPE = 6;
    /** The shape button's id among this block's buttons; 0 and 1 are the power switch and redstone. */
    private static final int BUTTON_SHAPE = 2;

    /*
     * Where the shape button and the blend slider stand: offsets from the panel's top-left corner, the
     * anchor every placement here is measured from.
     */
    private static final int SHAPE_BUTTON_FROM_LEFT = 42;
    private static final int SHAPE_BUTTON_FROM_TOP = 44;
    private static final int SHAPE_BUTTON_WIDTH = 46;
    private static final int SHAPE_BUTTON_HEIGHT = 16;
    private static final int BLEND_LABEL_FROM_LEFT = 6;
    private static final int BLEND_LABEL_FROM_TOP = 138;
    private static final int BLEND_SLIDER_FROM_TOP = 146;

    /** The shapes a player can give the field, in the order the button cycles them. */
    public enum FieldShape {
        UNIFORM, TOWARD_POINT, AWAY_FROM_POINT, TOWARD_LINE, TOWARD_PLANE;

        String langKey() {
            return "msg.gravitycontroller.shape." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Effectively final, process lifetime: built once at class initialisation. */
    private static final Object[][][] structure = {
            {{null, null, null},
                    {null, 'c', null},
                    {null, null, null}},
            {{null, LibVulpesBlocks.blockAdvStructureBlock, null},
                    {LibVulpesBlocks.blockAdvStructureBlock, 'P', LibVulpesBlocks.blockAdvStructureBlock},
                    {null, LibVulpesBlocks.blockAdvStructureBlock, null}}
    };
    
    int gravity;
    int progress;
    int radius;
    float currentProgress;
    double rotation;
    private FieldShape shape = FieldShape.UNIFORM;
    private int blend = BLEND_DEFAULT_BLOCKS;
    private ModuleRedstoneOutputButton redstoneControl;
    private RedstoneState state;
    private ModuleText targetGrav, textRadius, textBlend;
    private ModuleButton shapeButton;
    private String[] sideStateNames;
    private ModuleBlockSideSelector sideSelectorModule;
    /** A loaded emitter has no active-or-inactive answer until its own first source update. */
    private boolean fieldStateKnown;

    public TileAreaGravityController() {
        textRadius = new ModuleText(6, 82, LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.radius") + "5", 0x202020);
        targetGrav = new ModuleText(6, 110, LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.targetgrav"), 0x202020);
        textBlend = new ModuleText(BLEND_LABEL_FROM_LEFT, BLEND_LABEL_FROM_TOP,
                LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.blend"), 0x202020);

        sideStateNames = new String[] {
            LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.none"),
            LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.active")
        };

        sideSelectorModule = new ModuleBlockSideSelector(90, 15, this, sideStateNames);

        redstoneControl = new ModuleRedstoneOutputButton(174, 4, 1, "", this);
        state = RedstoneState.OFF;
        redstoneControl.setRedstoneState(state);
        radius = 5;
    }

    @Override
    public SoundEvent getSound() {
        return AudioRegistry.gravityOhhh;
    }

    @Override
    public Object[][][] getStructure() {
        return structure;
    }

    @Override
    public List<ModuleBase> getModules(int id, EntityPlayer player) {
        List<ModuleBase> modules = new LinkedList<>();
        modules.add(toggleSwitch = new ModuleToggleSwitch(160, 5, 0, "", this,
                dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonToggleImage, 11, 26, getMachineEnabled()));
        modules.add(new ModulePower(18, 20, getBatteries()));
        modules.add(sideSelectorModule);
        modules.add(redstoneControl);

        modules.add(new ModuleSlider(6, 120, 0, TextureResources.doubleWarningSideBarIndicator, this));
        modules.add(new ModuleSlider(6, 90, 1, TextureResources.doubleWarningSideBarIndicator, this));
        modules.add(new ModuleSlider(BLEND_LABEL_FROM_LEFT, BLEND_SLIDER_FROM_TOP, 2,
                TextureResources.doubleWarningSideBarIndicator, this));
        modules.add(shapeButton = new ModuleButton(SHAPE_BUTTON_FROM_LEFT, SHAPE_BUTTON_FROM_TOP, BUTTON_SHAPE,
                LibVulpes.proxy.getLocalizedString(shape.langKey()), this,
                dev.stannismod.stellurgy.libvulpes.inventory.TextureResources.buttonBuild,
                SHAPE_BUTTON_WIDTH, SHAPE_BUTTON_HEIGHT));
        modules.add(textBlend);

        modules.add(new ModuleText(42, 20,
                LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.targetdir.1") + "\n" +
                LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.targetdir.2"),
                0x202020));
        modules.add(targetGrav);
        modules.add(textRadius);

        if (FMLCommonHandler.instance().getSide().isClient()) {
            modules.add(new ModuleSideSelectorTooltipOverlay(90, 15, sideSelectorModule, sideStateNames));
        }

        updateText();
        return modules;
    }


    public int getRadius() {
        return radius + 10;
    }

    protected boolean isStateActive(RedstoneState state, boolean condition) {
        if (state == RedstoneState.INVERTED)
            return !condition;
        else if (state == RedstoneState.OFF)
            return true;
        return condition;
    }

    public double getArmRotation() {
        rotation = (rotation + 10f * currentProgress) % 360f;
        return rotation;
    }

    public double getGravityMultiplier() {
        return currentProgress / 2f;
    }

    public void setGravityMultiplier(double multiplier) {
        gravity = (int) (multiplier * 100);
    }

    private void updateText() {
        if (world == null || !world.isRemote) return;
        textRadius.setText(String.format("%s%d", LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.radius"), getRadius()));

        targetGrav.setText(String.format("%s %.2f/%.2f", LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.targetgrav"), currentProgress, gravity / 100f));
        textBlend.setText(String.format("%s%d", LibVulpes.proxy.getLocalizedString("msg.gravitycontroller.blend"), blend));
        if (shapeButton != null) {
            shapeButton.setText(LibVulpes.proxy.getLocalizedString(shape.langKey()));
        }
    }

    @Override
    public String getMachineName() {
        return getModularInventoryName();
    }

    @Override
    public boolean isRunning() {
        return getMachineEnabled() && isStateActive(state, world.isBlockIndirectlyGettingPowered(getPos()) > 0);
    }

    public boolean hasResolvedFieldState() {
        return fieldStateKnown;
    }

    @Override
    public void update() {

        //Freaky jenky crap to make sure the multiblock loads on chunkload etc
        if (timeAlive == 0) {
            if (!world.isRemote) {
                if (isComplete())
                    canRender = completeStructure = completeStructure(world.getBlockState(pos));
            } else {
                SoundEvent str;
                if ((str = getSound()) != null) {
                    playMachineSound(str);
                }
            }

            timeAlive = 0x1;
        }

        if (isRunning()) {
            if (!world.isRemote) {

                if (gravity == 0)
                    gravity = 15;
                double targetGravity = gravity / 100D;
                double angVel = currentProgress;
                double acc = 0.001;

                double difference = targetGravity - angVel;

                if (difference != 0) {
                    double finalVel = angVel;
                    if (difference < 0) {
                        finalVel = angVel + Math.max(difference, -acc);
                    } else if (difference > 0) {
                        finalVel = angVel + Math.min(difference, acc);
                    }

                    currentProgress = (float) finalVel;
                    markDirty();
                    world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 2);
                }

            } else
                updateText();

            GravitySource field = field();
            if (field == null) {
                GravitySources.of(world).withdraw(pos);
            } else {
                GravitySources.of(world).place(pos, field);
                if (world.isRemote) {
                    showField(field);
                }
            }
        } else {
            GravitySources.of(world).withdraw(pos);
            if (currentProgress > 0) {
                currentProgress -= 0.01f;
                if (!world.isRemote) {
                    markDirty();
                    world.notifyBlockUpdate(pos, world.getBlockState(pos), world.getBlockState(pos), 2);
                } else
                    updateText();
            } else
                currentProgress = 0;
        }
        fieldStateKnown = true;
    }

    /**
     * The field this block sustains now, of {@code currentProgress} g over the box of half-side
     * {@link #getRadius()} around the block, in the frame the block stands in, shaped as the player chose:
     * uniform along the sum of the faces whose selector is on, toward or away from the block's centre, or
     * toward the line or the plane through the centre whose axis is the first face that is on. {@code null}
     * when it pulls nowhere — no magnitude, or a shape that needs a direction and has none.
     */
    private GravitySource field() {
        if (currentProgress == 0) {
            return null;
        }
        double m = currentProgress;
        AxisAlignedBB region = new AxisAlignedBB(getPos()).grow(getRadius());
        Vec3d centre = new Vec3d(getPos()).addVector(0.5, 0.5, 0.5);
        switch (shape) {
            case TOWARD_POINT:
                return GravitySource.radial(centre, m, region, blend);
            case AWAY_FROM_POINT:
                return GravitySource.radial(centre, -m, region, blend);
            case TOWARD_LINE: {
                Vec3d axis = firstChosenAxis();
                return axis == null ? null : GravitySource.towardLine(centre, axis, m, region, blend);
            }
            case TOWARD_PLANE: {
                Vec3d normal = firstChosenAxis();
                return normal == null ? null : GravitySource.towardPlane(centre, normal, m, region, blend);
            }
            default: {
                double x = 0, y = 0, z = 0;
                for (EnumFacing dir : EnumFacing.VALUES) {
                    if (sideSelectorModule.getStateForSide(dir) != 0) {
                        x += dir.getFrontOffsetX();
                        y += dir.getFrontOffsetY();
                        z += dir.getFrontOffsetZ();
                    }
                }
                Vec3d force = new Vec3d(x, y, z).scale(m);
                return force.equals(Vec3d.ZERO) ? null : GravitySource.uniform(force, region, blend);
            }
        }
    }

    /** The direction of the first face whose selector is on, or {@code null} when none is. */
    private Vec3d firstChosenAxis() {
        for (EnumFacing dir : EnumFacing.VALUES) {
            if (sideSelectorModule.getStateForSide(dir) != 0) {
                return new Vec3d(dir.getDirectionVec());
            }
        }
        return null;
    }

    /** The field's particles on the bodies it covers, where this client shows particles at all. */
    private void showField(GravitySource field) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings.particleSetting != 0) {
            return;
        }
        for (Entity e : world.getEntitiesWithinAABB(Entity.class, field.region())) {
            if (mc.gameSettings.thirdPersonView == 0 && mc.player == e) {
                continue;
            }
            Vec3d f = field.force(new Vec3d(e.posX, e.posY, e.posZ)).scale(0.2);
            Stellurgy.proxy.spawnParticle("gravityEffect", world, e.posX, e.posY, e.posZ, f.x, f.y, f.z);
        }
    }

    @Override
    public void invalidate() {
        super.invalidate();
        fieldStateKnown = false;
        GravitySources.of(world).withdraw(pos);
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        fieldStateKnown = false;
        GravitySources.of(world).withdraw(pos);
    }

    @Override
    public boolean shouldHideBlock(World world, BlockPos pos, IBlockState tile) {
        return true;
    }

    @Override
    public String getModularInventoryName() {
        return StellurgyBlocks.blockGravityMachine.getLocalizedName();
    }

    @Override
    public boolean canBeUsedBy(EntityPlayer player) {
        return MachineReach.reaches(player, this);
    }

    @Override
    public boolean canInteractWithContainer(EntityPlayer entity) {
        return canBeUsedBy(entity);
    }

    @Override
    public void writeDataToNetwork(ByteBuf out, byte id) {
        super.writeDataToNetwork(out, id);
        if (id == 3) {
            out.writeShort(progress);
            out.writeShort(radius);
            out.writeShort(blend);
        } else if (id == 4) {
            for (int i = 0; i < 6; i++)
                out.writeByte(sideSelectorModule.getStateForSide(i));
        } else if (id == 5) {
            out.writeByte(state.ordinal());
        } else if (id == PACKET_SHAPE) {
            out.writeByte(shape.ordinal());
        }
    }

    @Override
    public void readDataFromNetwork(ByteBuf in, byte packetId,
                                    NBTTagCompound nbt) {
        super.readDataFromNetwork(in, packetId, nbt);
        if (packetId == 3) {
            nbt.setShort("progress", in.readShort());
            nbt.setShort("radius", in.readShort());
            nbt.setShort("blend", in.readShort());
        } else if (packetId == 4) {
            byte[] bytes = new byte[6];
            for (int i = 0; i < 6; i++)
                bytes[i] = in.readByte();
            nbt.setByteArray("bytes", bytes);
        } else if (packetId == 5) {
            nbt.setByte("redstoneState", in.readByte());
        } else if (packetId == PACKET_SHAPE) {
            nbt.setByte("shape", in.readByte());
        }
    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id,
                               NBTTagCompound nbt) {
        super.useNetworkData(player, side, id, nbt);

        if (id == 3) {
            setProgress(0, nbt.getShort("progress"));
            setProgress(1, nbt.getShort("radius"));
            blend = blendWithinSlider(nbt.getShort("blend"));
        } else if (id == 4) {
            byte[] bytes = nbt.getByteArray("bytes");
            for (int i = 0; i < 6; i++)
                sideSelectorModule.setStateForSide(i, bytes[i]);
        } else if (id == 5) {
            state = RedstoneState.values()[nbt.getByte("redstoneState")];
            redstoneControl.setRedstoneState(state);
        } else if (id == PACKET_SHAPE) {
            shape = shapeNumbered(nbt.getByte("shape"));
        }
    }


    @Override
    protected void writeNetworkData(NBTTagCompound nbt) {
        super.writeNetworkData(nbt);
        nbt.setShort("gravity", (short) gravity);
        nbt.setFloat("currGravity", currentProgress);
        nbt.setByte("redstoneState", (byte) state.ordinal());
        nbt.setShort("radius", (short) radius);
        nbt.setByte("shape", (byte) shape.ordinal());
        nbt.setByte("blend", (byte) blend);
        sideSelectorModule.writeToNBT(nbt);
    }

    @Override
    protected void readNetworkData(NBTTagCompound nbt) {
        super.readNetworkData(nbt);
        gravity = nbt.getShort("gravity");
        currentProgress = nbt.getFloat("currGravity");
        progress = gravity - 5;
        radius = nbt.getShort("radius");
        shape = shapeNumbered(nbt.getByte("shape"));
        blend = blendWithinSlider(nbt.getByte("blend"));
        sideSelectorModule.readFromNBT(nbt);
        state = RedstoneState.values()[nbt.getByte("redstoneState")];
        redstoneControl.setRedstoneState(state);

    }

    /** The shape a packet or a save numbers, refusing a number no shape has. */
    private static FieldShape shapeNumbered(int ordinal) {
        if (ordinal < 0 || ordinal >= FieldShape.values().length) {
            throw new IllegalArgumentException("no field shape is numbered " + ordinal);
        }
        return FieldShape.values()[ordinal];
    }

    /**
     * A blend width held to the slider's range. A save written before the block had a blend carries none,
     * which reads as 0, and a width of 0 would make the field's edge a step; such a block takes the
     * slider's nearest end.
     */
    private static int blendWithinSlider(int blocks) {
        return Math.max(BLEND_MIN_BLOCKS, Math.min(BLEND_MAX_BLOCKS, blocks));
    }

    @Override
    public void onInventoryButtonPressed(int buttonId) {
        super.onInventoryButtonPressed(buttonId);
        if (buttonId == 1) {
            state = redstoneControl.getState();
            PacketHandler.sendToServer(new PacketMachine(this, (byte) 5));
        } else if (buttonId == BUTTON_SHAPE) {
            shape = FieldShape.values()[(shape.ordinal() + 1) % FieldShape.values().length];
            updateText();
            PacketHandler.sendToServer(new PacketMachine(this, PACKET_SHAPE));
        }
    }

    @Override
    public float getNormallizedProgress(int id) {
        return getProgress(id) / (float) getTotalProgress(id);
    }

    @Override
    public void setProgress(int id, int progress) {

        if (id == 0) {
            this.progress = progress;
            gravity = progress + 5;
        } else if (id == 1)
            radius = progress;
        else
            blend = blendWithinSlider(progress + BLEND_MIN_BLOCKS);
    }

    @Override
    public int getProgress(int id) {
        if (id == 0)
            return this.progress;
        else if (id == 1)
            return radius;
        else
            return blend - BLEND_MIN_BLOCKS;
    }

    @Override
    public int getTotalProgress(int id) {
        if (id == 0)
            return 190;
        else if (id == 1)
            return 22;
        else
            return BLEND_MAX_BLOCKS - BLEND_MIN_BLOCKS;
    }

    @Override
    public void setTotalProgress(int id, int progress) {

    }

    @Override
    public void setProgressByUser(int id, int progress) {
        setProgress(id, progress);
        PacketHandler.sendToServer(new PacketMachine(this, (byte) 3));
    }

    @Override
    public void onModuleUpdated(ModuleBase module) {
        PacketHandler.sendToServer(new PacketMachine(this, (byte) 4));
    }

}
