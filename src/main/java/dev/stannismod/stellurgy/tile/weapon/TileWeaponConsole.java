package dev.stannismod.stellurgy.tile.weapon;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.StellurgyBlocks;
import dev.stannismod.stellurgy.api.StellurgyConfiguration;
import dev.stannismod.stellurgy.api.sensor.TargetTrack;
import dev.stannismod.stellurgy.libvulpes.LibVulpes;
import dev.stannismod.stellurgy.libvulpes.interfaces.ILinkAimedTile;
import dev.stannismod.stellurgy.libvulpes.inventory.TextureResources;
import dev.stannismod.stellurgy.libvulpes.inventory.modules.*;
import dev.stannismod.stellurgy.libvulpes.network.PacketHandler;
import dev.stannismod.stellurgy.libvulpes.network.PacketMachine;
import dev.stannismod.stellurgy.libvulpes.util.INetworkMachine;
import dev.stannismod.stellurgy.libvulpes.util.MachineReach;
import dev.stannismod.stellurgy.subsystem.network.*;
import dev.stannismod.stellurgy.weapon.HullAllegianceRule;
import dev.stannismod.stellurgy.weapon.TurretMechanism;
import dev.stannismod.stellurgy.weapon.WeaponNetworkDomain;
import dev.stannismod.stellurgy.weapon.WeaponNetworkState;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IContainerListener;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.relauncher.Side;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/**
 * One place to point a battery, and the only thing the weapons network adds that a gun cannot do
 * alone.
 *
 * <h3>It edits the network's orders, and keeps them across a restart</h3>
 * <p>Every button below writes to {@link WeaponNetworkState} and every readout reads from it, so two
 * consoles on one network cannot disagree while it runs — they are looking at the same object. The
 * network itself is never saved, though, so each console also keeps a COPY of the orders with the
 * time they were given, writes it to its save, and a rebuilt network takes the latest copy any of its
 * consoles holds ({@link WeaponNetworkDomain}). The copy is never answered from.</p>
 *
 * <h3>What it is FOR</h3>
 * <p>Convenience, not capability. Every gun on the network already aims and fires by itself; what a
 * console buys is doing it to a dozen guns at once, and being able to say "track but do not shoot"
 * without walking to each of them. A network with no console is a working battery whose guns are
 * commanded individually — which is exactly what the guns' own tests pin.</p>
 */
public class TileWeaponConsole extends TileEntity implements ITickable, ISubsystemNetworkController,
        ILinkAimedTile, IModularInventory, IButtonInventory, INetworkMachine, IGuiCallback {

    private static final int BUTTON_HOLD_FIRE = 0;
    private static final int BUTTON_CLEAR_TARGET = 1;
    private static final int BUTTON_HULL_ALLEGIANCE = 2;
    private static final int BUTTON_RESET_CONTACT_MEMORY = 3;
    private static final int BUTTON_APPLY_TOLERANCE = 4;
    private static final int BUTTON_PICTURE = 5;
    private static final int BUTTON_CONTROLS = 6;

    private static final byte NET_TOGGLE_HOLD_FIRE = 0;
    private static final byte NET_CLEAR_TARGET = 1;
    /**
     * Server&rarr;client: what the open screen should say. See {@link ReadoutSync}.
     */
    private static final byte NET_READOUT = 2;
    private static final byte NET_NEXT_HULL_ALLEGIANCE = 3;
    private static final byte NET_SET_TOLERANCE = 4;
    private static final byte NET_RESET_CONTACT_MEMORY = 5;
    private static final byte NET_OPEN_PICTURE = 6;
    private static final byte NET_OPEN_CONTROLS = 7;
    private static final byte NET_DESIGNATE_CONTACT = 8;
    private static final byte NET_SHIP_ORDER = 9;
    private static final byte NET_COMMAND_WRITER = 10;

    /**
     * The screen's lines, in the order {@link #readoutLines} produces them.
     */
    private static final int READOUT_LINES = 5;

    private static final String NBT_ORDERS = "weaponOrders";
    private static final String NBT_ORDERS_STAMP = "weaponOrdersStamp";

    private boolean registered;

    /**
     * The network's orders as of the last copy, saved with this block; null before the first.
     */
    private NBTTagCompound savedOrders;
    /**
     * When {@link #savedOrders} were given, in world total time.
     */
    private long savedOrdersStamp = WeaponNetworkState.NO_STAMP;
    /**
     * The network state and revision {@link #savedOrders} were copied from; not saved.
     */
    private WeaponNetworkState copiedFrom;
    private int copiedRevision;

    /**
     * The open screen's readout lines; refilled each time the server sends a readout.
     */
    private final List<ModuleText> readouts = new ArrayList<>();
    private final List<ToleranceField> toleranceFields = new ArrayList<>();
    private boolean toleranceShown;
    private ModuleTacticalPicture pictureDisplay;
    private String pendingDesignation = "";
    private String pendingShipOrder = "", pendingOrderRange = "", pendingOrderAge = "";
    private String pendingControlSlot = "", pendingControlWriter = "";

    @Override
    public void update() {
        if (world == null || world.isRemote) {
            return;
        }
        if (!registered) {
            SubsystemNetworkManager.of(world).register(this);
            SubsystemNetworkManager.of(world).markDirty(WeaponNetworkDomain.INSTANCE, world);
            registered = true;
        }
    }

    // ---- network membership

    @Override
    public SubsystemNetworkDomain getNetworkDomain() {
        return WeaponNetworkDomain.INSTANCE;
    }

    @Override
    public World getNodeWorld() {
        return world;
    }

    @Override
    public BlockPos getNodePos() {
        return pos;
    }

    /**
     * The network hands its state over on every solve, and the console copies the ORDERS whenever
     * they have changed — never to answer from: every getter below still reads the network. The copy
     * is what this console writes to its save, because the network itself is never saved.
     */
    @Override
    public void applyNetworkState(SubsystemNetworkState state) {
        if (state instanceof WeaponNetworkState && world != null && !world.isRemote
                && copyOrders((WeaponNetworkState) state)) {
            markDirty();
        }
    }

    /**
     * Take the network's orders and their stamp, unless this copy is already of them.
     *
     * @return whether the copy changed, which is when the block needs saving again
     */
    private boolean copyOrders(WeaponNetworkState state) {
        if (state == copiedFrom && state.getOrdersRevision() == copiedRevision) {
            return false;
        }
        savedOrdersStamp = state.stampOrders(world.getTotalWorldTime());
        savedOrders = state.writeOrders();
        copiedFrom = state;
        copiedRevision = state.getOrdersRevision();
        return true;
    }

    /**
     * The orders this console last copied from its network, as it saves them; null when it has never
     * been on one. Read by the network's rebuild, which takes the latest orders its consoles hold.
     */
    public NBTTagCompound getSavedOrders() {
        return savedOrders == null ? null : savedOrders.copy();
    }

    /**
     * When {@link #getSavedOrders} were given, or {@link WeaponNetworkState#NO_STAMP}.
     */
    public long getSavedOrdersStamp() {
        return savedOrders == null ? WeaponNetworkState.NO_STAMP : savedOrdersStamp;
    }

    /**
     * The network this console is on, or null when it stands alone.
     *
     * <p>SERVER ONLY: the network lives in the server session, and asking from a client world throws
     * {@link dev.stannismod.stellurgy.util.WrongSideException}. Nothing a client shows is derived from
     * this — the screen is told by the server instead ({@link ReadoutSync}). Every getter below
     * inherits this.</p>
     */
    public WeaponNetworkState network() {
        SubsystemNetworkState state = SubsystemNetworkManager.getState(WeaponNetworkDomain.INSTANCE,
                world, pos);
        return state instanceof WeaponNetworkState ? (WeaponNetworkState) state : null;
    }

    // ---- the commands a console exists to give

    /**
     * Give the network an order through this console: {@code change} edits the network's state, and
     * this console copies the result on the spot rather than at the next solve. The copy carries the
     * order's stamp, so a network joined to another in this same tick still sees this console as
     * holding the latest order — waiting for the solve would leave the order on a state the join may
     * discard.
     *
     * @return false when the console is on no network, which commands nothing
     */
    private boolean order(java.util.function.Consumer<WeaponNetworkState> change) {
        WeaponNetworkState state = network();
        if (state == null) {
            return false;
        }
        change.accept(state);
        if (copyOrders(state)) {
            markDirty();
        }
        return true;
    }

    /**
     * Point every gun on this network at a world point.
     */
    public boolean assignTarget(Vec3d target) {
        return order(state -> state.setTarget(target));
    }

    /**
     * Point every gun on this network at an entity, and keep pointing as it moves.
     */
    public boolean assignTargetEntity(java.util.UUID entity) {
        return order(state -> state.setTargetEntity(entity));
    }

    /**
     * The credential a target may present to be recognised as friendly. Set on the network rather
     * than per gun, because "who is on our side" is a property of the installation, and a battery
     * whose guns disagreed about it would shoot its own crew at random.
     */
    public boolean setAccessCode(String code) {
        return order(state -> state.setAccessCode(code));
    }

    public String getAccessCode() {
        WeaponNetworkState state = network();
        return state == null ? "" : state.getAccessCode();
    }

    public java.util.UUID getTargetEntity() {
        WeaponNetworkState state = network();
        return state == null ? null : state.getTargetEntity();
    }

    /**
     * Point every gun on this network at a ship, by the physics substrate's id, and keep following it.
     */
    public boolean assignTargetShip(String shipId) {
        return order(state -> {
            state.clearTarget();
            state.setTargetShip(shipId);
        });
    }

    public String getTargetShip() {
        WeaponNetworkState state = network();
        return state == null ? null : state.getTargetShip();
    }

    /**
     * The rule this network tells a friendly hull by; see {@link HullAllegianceRule}.
     */
    public boolean setHullAllegiance(HullAllegianceRule rule) {
        return order(state -> state.setHullAllegiance(rule));
    }

    public HullAllegianceRule getHullAllegiance() {
        WeaponNetworkState state = network();
        return state == null ? null : state.getHullAllegiance();
    }

    public boolean clearTarget() {
        return order(WeaponNetworkState::clearTarget);
    }

    /** Ordinary console intent, also used by a physically admitted autonomous driver. */
    public boolean issueWeaponIntent(dev.stannismod.stellurgy.ship.decision.DecisionBehaviour.Weapons intent, String contact,
                                     dev.stannismod.stellurgy.api.sensor.OrderProvenance source) {
        if (intent == dev.stannismod.stellurgy.ship.decision.DecisionBehaviour.Weapons.HOLD_FIRE) return setHoldFire(true);
        if (intent != dev.stannismod.stellurgy.ship.decision.DecisionBehaviour.Weapons.ENGAGE || contact == null) return false;
        WeaponNetworkState state = network();
        if (state == null || !state.designateContactFrom(contact, dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world), source)) return false;
        state.setHoldFire(false);
        if (copyOrders(state)) markDirty();
        return true;
    }

    /**
     * Track but do not shoot. Deliberately a separate switch from having a target: a battery
     * watching an approaching ship without firing on it is the normal state of a defended station,
     * and clearing the target to stop the shooting would lose the tracking too.
     */
    public boolean setHoldFire(boolean hold) {
        return order(state -> state.setHoldFire(hold));
    }

    public boolean isHoldFire() {
        WeaponNetworkState state = network();
        return state != null && state.isHoldFire();
    }

    public Vec3d getTarget() {
        WeaponNetworkState state = network();
        return state == null ? null : state.getTarget();
    }

    /**
     * What the installation's sensor is currently holding, or null. Shown beside the assigned target
     * rather than instead of it: the two are different things, and a crew that cannot see which one
     * their guns are going on cannot tell an acquisition they want from one they need to override.
     */
    public TargetTrack getAcquiredTrack() {
        WeaponNetworkState state = network();
        return state == null || world == null ? null
                : state.getAcquiredTrack(dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world));
    }

    /**
     * How many guns this console is commanding, as the last solve counted them.
     */
    public int getGunCount() {
        WeaponNetworkState state = network();
        return state == null ? 0 : state.getSinkCount();
    }

    /**
     * How many of this network's guns are pointing where they were told, and how many are asking for
     * a bearing they cannot reach.
     *
     * <p>Read off the member tiles rather than accumulated into the network state: the mounts already
     * know, and a second copy updated on a different cadence would be a readout that disagrees with
     * the guns it describes. A saturated count above zero is the console's answer to "why is nothing
     * being hit" — the target is outside somebody's arc, which is a fact about the BUILD, not a
     * fault.</p>
     *
     * @return {@code [onTarget, saturated, total]}
     */
    public int[] getMountTelemetry() {
        WeaponNetworkState state = network();
        int onTarget = 0, saturated = 0, total = 0;
        if (state == null || world == null) {
            return new int[]{0, 0, 0};
        }
        for (BlockPos member : state.getMemberPositions()) {
            TileEntity tile = world.getTileEntity(member);
            if (!(tile instanceof TileTurret)) {
                continue;
            }
            total++;
            TurretMechanism mount = ((TileTurret) tile).getMechanism();
            if (mount.isOnTarget()) {
                onTarget++;
            }
            if (mount.isSaturated()) {
                saturated++;
            }
        }
        return new int[]{onTarget, saturated, total};
    }

    public String getNetworkStatusText() {
        return readoutText(networkStatusKey());
    }

    /**
     * The same status as a stable machine token ({@code balanced}, {@code powerLimited}, ...).
     *
     * <p>Derived from the lang key rather than declared beside it, so there is one vocabulary and
     * not two. A probe or a log wants an identifier that survives translation; a player wants a
     * sentence in his own language. These are different needs and this is the first of them.</p>
     */
    public String getNetworkStatusToken() {
        String key = networkStatusKey();
        return key.substring(key.lastIndexOf('.') + 1);
    }

    private String networkStatusKey() {
        WeaponNetworkState state = network();
        if (state == null) {
            return "msg.weaponConsole.status.noNetwork";
        }
        switch (state.getStatus()) {
            case SubsystemNetworkStatus.DISCONNECTED:
                return "msg.weaponConsole.status.disconnected";
            case SubsystemNetworkStatus.SOURCE_LIMITED:
                return "msg.weaponConsole.status.powerLimited";
            case SubsystemNetworkStatus.SINK_LIMITED:
                return "msg.weaponConsole.status.idle";
            case SubsystemNetworkStatus.CABLE_LIMITED:
                return "msg.weaponConsole.status.cableLimited";
            case SubsystemNetworkStatus.BALANCED:
                return "msg.weaponConsole.status.balanced";
            default:
                return "msg.weaponConsole.status.unknown";
        }
    }

    /**
     * One readout line, translated where a translation exists.
     *
     * <p>A whole sentence per key with its placeholders in it, never a label concatenated with a
     * value: word order is not the same in every language, and a line assembled from fragments can
     * only ever come out in English order. {@code getModules} runs on both sides — the client proxy
     * translates and the common one hands the key straight back, which then formats to itself
     * because a key carries no format specifiers.</p>
     */
    private static String readoutText(String key, Object... args) {
        return String.format(LibVulpes.proxy.getLocalizedString(key), args);
    }

    // ---- linker: the way a player names a target for the whole battery (see LinkerDesignation)

    @Override
    public boolean onLinkStart(@Nonnull ItemStack item, TileEntity entity, EntityPlayer player, World world) {
        LinkerDesignation.bind(item, this, player);
        return true;
    }

    @Override
    public boolean onLinkComplete(@Nonnull ItemStack item, TileEntity entity, EntityPlayer player, World world) {
        LinkerDesignation.bind(item, this, player);
        return true;
    }

    /**
     * The order goes to the NETWORK, so every gun on it takes it; a console on no network commands
     * nothing and says so rather than appearing to have taken the order.
     */
    @Override
    public boolean onLinkAimed(@Nonnull ItemStack linker, @Nonnull RayTraceResult aimedAt, EntityPlayer player) {
        boolean taken = order(state -> {
            state.clearTarget();
            if (aimedAt.typeOfHit == RayTraceResult.Type.ENTITY) {
                state.setTargetEntity(aimedAt.entityHit.getUniqueID());
            } else {
                state.setTarget(aimedAt.hitVec);
            }
        });
        if (!taken) {
            player.sendMessage(new TextComponentTranslation("msg.weaponLinker.noNetwork"));
            return false;
        }
        LinkerDesignation.confirm(player, aimedAt);
        return true;
    }

    // ---- GUI

    /**
     * The screen. Built on both sides — libVulpes pairs the server's container with the client's — but
     * its READOUT is the server's alone: the client builds the lines blank and the server fills them
     * ({@link ReadoutSync}), because everything they describe lives in a network the client JVM does
     * not run. Blank until the first readout lands, which claims nothing, rather than a client-side
     * "no network" that would be a confident wrong answer.
     */
    @Override
    public List<ModuleBase> getModules(int id, EntityPlayer player) {
        List<ModuleBase> modules = new ArrayList<>();
        readouts.clear();
        toleranceFields.clear();
        toleranceShown = false;
        pictureDisplay = null;
        boolean pictureTab = id == dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARCENTEREDFULLSCREEN.ordinal();
        modules.add(new ModuleButton(8, -18, pictureTab ? BUTTON_CONTROLS : BUTTON_PICTURE,
                LibVulpes.proxy.getLocalizedString(pictureTab ? "msg.tactical.controls" : "msg.tactical.picture"),
                this, TextureResources.buttonBuild, 160, 18));
        modules.add(new ReadoutSync(this));
        if (pictureTab) {
            pictureDisplay = new ModuleTacticalPicture(this);
            modules.add(pictureDisplay);
            return modules;
        }

        // GuiModular.java:87,100 resolves these offsets against the panel's current screen position.
        final int controlsFromPanelLeft = 10;
        final int secondColumnFromPanelLeft = 94;
        final int firstRowFromPanelTop = 20;
        final int secondRowFromPanelTop = 42;
        final int readoutFromPanelTop = 66;
        final int readoutLineSpacing = 11;
        final int hintFromPanelTop = 121;
        final int fieldLabelsFromPanelTop = 132;
        final int fieldsFromPanelTop = 144;
        final int fieldColumnSpacing = 54;
        modules.add(new ModuleButton(controlsFromPanelLeft, firstRowFromPanelTop, BUTTON_HOLD_FIRE,
                LibVulpes.proxy.getLocalizedString("msg.weaponConsole.holdFire"), this,
                TextureResources.buttonBuild, 80, 18));
        modules.add(new ModuleButton(controlsFromPanelLeft, secondRowFromPanelTop, BUTTON_CLEAR_TARGET,
                LibVulpes.proxy.getLocalizedString("msg.weaponConsole.clearTarget"), this,
                TextureResources.buttonBuild, 80, 18));
        modules.add(new ModuleButton(secondColumnFromPanelLeft, firstRowFromPanelTop, BUTTON_HULL_ALLEGIANCE,
                LibVulpes.proxy.getLocalizedString("msg.weaponConsole.hullAllegiance"), this,
                TextureResources.buttonBuild, 80, 18));
        modules.add(new ModuleButton(secondColumnFromPanelLeft, secondRowFromPanelTop, BUTTON_RESET_CONTACT_MEMORY,
                LibVulpes.proxy.getLocalizedString("msg.weaponConsole.resetMemory"), this,
                TextureResources.buttonBuild, 80, 18));

        for (int line = 0; line < READOUT_LINES; line++) {
            ModuleText text = new ModuleText(controlsFromPanelLeft, readoutFromPanelTop + readoutLineSpacing * line, "", 0x2b2b2b);
            readouts.add(text);
            modules.add(text);
        }
        modules.add(new ModuleText(controlsFromPanelLeft, hintFromPanelTop, LibVulpes.proxy.getLocalizedString("msg.weaponConsole.toleranceHint"),
                0x2b2b2b));
        String[] labels = {"msg.weaponConsole.toleranceFirst", "msg.weaponConsole.toleranceSecond",
                "msg.weaponConsole.forgiveness"};
        for (int field = 0; field < labels.length; field++) {
            int x = controlsFromPanelLeft + field * fieldColumnSpacing;
            modules.add(new ModuleText(x, fieldLabelsFromPanelTop, LibVulpes.proxy.getLocalizedString(labels[field]), 0x2b2b2b));
            ToleranceField input = new ToleranceField(this, x, fieldsFromPanelTop);
            toleranceFields.add(input);
            modules.add(input);
        }
        return modules;
    }

    /**
     * Everything the screen says, as the server knows it. Server only — see {@link #network()}.
     *
     * <p>A tag rather than finished text: the client translates into its own language, and the
     * server's proxy cannot. A target or a contact is present in the tag only when it exists.</p>
     */
    NBTTagCompound readoutTag() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("status", networkStatusKey());
        WeaponNetworkState policyState = network();
        if (policyState != null) {
            dev.stannismod.stellurgy.api.sensor.ContactTolerance policy = policyState.getTolerance();
            tag.setDouble("toleranceFirstPercent", policy.firstStepFraction * 100.0D);
            tag.setDouble("toleranceSecondPercent", policy.secondStepFraction * 100.0D);
            tag.setDouble("forgivenessPercentPerMinute", policy.forgivenessFractionPerTick * 120000.0D);
        }
        tag.setBoolean("holding", isHoldFire());
        int[] mounts = getMountTelemetry();
        tag.setInteger("guns", getGunCount());
        tag.setInteger("onTarget", mounts[0]);
        tag.setInteger("saturated", mounts[1]);
        Vec3d target = getTarget();
        if (target != null) {
            tag.setDouble("targetX", target.x);
            tag.setDouble("targetY", target.y);
            tag.setDouble("targetZ", target.z);
        }
        if (getTargetShip() != null) {
            tag.setBoolean("targetShip", true);
        }
        HullAllegianceRule allegiance = getHullAllegiance();
        if (allegiance != null) {
            tag.setString("allegiance", allegiance.getLangKey());
        }
        TargetTrack acquired = getAcquiredTrack();
        if (acquired != null) {
            tag.setBoolean("locked", acquired.isLocked(StellurgyConfiguration.getCurrentConfig()
                    .fireControlSensorLockQualityToFire));
            tag.setDouble("distance", acquired.getDistance());
            tag.setDouble("quality", acquired.getQuality());
        }
        if (policyState != null) {
            long tick = dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world);
            NBTTagCompound picture = dev.stannismod.stellurgy.sensor.TacticalDisplay.writeWithProvenance(
                    policyState.getPicture(tick), tick, policyState.getDesignatedContactKey(),
                    policyState.getDesignationProvenance(),
                    policyState.getTarget() != null || policyState.getTargetEntity() != null || policyState.getTargetShip() != null
                            ? null : acquired == null ? null : acquired.getContactKey());
            picture.setBoolean("shipOrders", dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(world, pos) != null);
            dev.stannismod.stellurgy.ship.driver.ShipIntentCommands.computerAtOwnHull(world, pos).ifPresent(computer -> {
                NBTTagCompound writers = new NBTTagCompound();
                for (dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem slot :
                        dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.values()) {
                    writers.setString(slot.name(), computer.commandWriter(slot).name());
                }
                picture.setTag("commandWriters", writers);
            });
            int sensors = 0;
            boolean degraded = false;
            for (BlockPos member : policyState.getMemberPositions()) {
                TileEntity tile = world.getTileEntity(member);
                if (tile instanceof dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor) {
                    sensors++;
                    dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor sensor =
                            (dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor) tile;
                    degraded |= sensor.isBlind() || sensor.isUnderpowered();
                }
            }
            picture.setInteger("sensors", sensors);
            java.util.Optional<dev.stannismod.stellurgy.api.sensor.TacticalSituation> situation = policyState.getSituation(tick);
            if (situation.isPresent()) {
                dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition condition = situation.get().subsystems.get(
                        dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.SENSORS);
                degraded |= condition != null && condition != dev.stannismod.stellurgy.api.event.ShipConditionEvent.Condition.WORKING;
            }
            picture.setBoolean("degraded", degraded);
            tag.setTag("picture", picture);
        }
        return tag;
    }

    /**
     * The screen's lines for a readout, in the client's language; {@link #READOUT_LINES} of them.
     */
    private static String[] readoutLines(NBTTagCompound readout) {
        String status = readoutText(readout.getString("status"));
        String network = readout.getBoolean("holding")
                ? readoutText("msg.weaponConsole.line.networkHolding", status)
                : readoutText("msg.weaponConsole.line.network", status);
        int guns = readout.getInteger("guns");
        int onTarget = readout.getInteger("onTarget");
        int saturated = readout.getInteger("saturated");
        String gunLine = saturated > 0
                ? readoutText("msg.weaponConsole.line.gunsOutOfArc", guns, onTarget, saturated)
                : readoutText("msg.weaponConsole.line.guns", guns, onTarget);
        String targetLine = readout.getBoolean("targetShip")
                ? readoutText("msg.weaponConsole.line.targetShip")
                : readout.hasKey("targetX")
                  ? readoutText("msg.weaponConsole.line.target", readout.getDouble("targetX"),
                readout.getDouble("targetY"), readout.getDouble("targetZ"))
                  : readoutText("msg.weaponConsole.line.targetNone");
        String allegianceLine = readout.hasKey("allegiance")
                ? readoutText("msg.weaponConsole.line.allegiance", readoutText(readout.getString("allegiance")))
                : "";
        String sensorLine = !readout.hasKey("distance")
                ? readoutText("msg.weaponConsole.line.sensorNone")
                : readoutText(readout.getBoolean("locked") ? "msg.weaponConsole.line.sensor"
                              : "msg.weaponConsole.line.sensorTooPoor",
                readout.getDouble("distance"), readout.getDouble("quality"));
        return new String[]{network, gunLine, targetLine, sensorLine, allegianceLine};
    }

    /**
     * Client: a readout from the server arrived for the open screen.
     */
    private void showReadout(NBTTagCompound readout) {
        if (pictureDisplay != null) pictureDisplay.receive(readout.getCompoundTag("picture"));
        String[] lines = readoutLines(readout);
        for (int line = 0; line < readouts.size() && line < lines.length; line++) {
            readouts.get(line).setText(lines[line]);
        }
        if (!toleranceShown && toleranceFields.size() == 3 && readout.hasKey("toleranceFirstPercent")) {
            toleranceFields.get(0).setText(Double.toString(readout.getDouble("toleranceFirstPercent")));
            toleranceFields.get(1).setText(Double.toString(readout.getDouble("toleranceSecondPercent")));
            toleranceFields.get(2).setText(Double.toString(readout.getDouble("forgivenessPercentPerMinute")));
            toleranceShown = true;
        }
    }

    /**
     * Fields are edited locally; Enter commits the complete policy instead of each intermediate digit.
     */
    @Override
    public void onModuleUpdated(ModuleBase module) {
    }

    private static final class ToleranceField extends ModuleTextBox {
        private final TileWeaponConsole console;

        private ToleranceField(TileWeaponConsole console, int x, int y) {
            super(console, x, y, 48, 14, 18);
            this.console = console;
        }

        @Override
        @net.minecraftforge.fml.relauncher.SideOnly(Side.CLIENT)
        public boolean keyTyped(char character, int key) {
            if (key == org.lwjgl.input.Keyboard.KEY_RETURN && isFocused()) {
                console.onInventoryButtonPressed(BUTTON_APPLY_TOLERANCE);
                return false;
            }
            return super.keyTyped(character, key);
        }
    }

    /**
     * Carries the readout to whoever has this console's screen open, while it is open.
     *
     * <p>Lives in the container, not in the tile's update tag, because the readout matters only to a
     * player looking at it: a container exists exactly while one is, and is per player. The tile
     * itself owns nothing to replicate — every line is the network's state or the guns' — so an
     * update tag would mean every console recomputing and pushing, forever, for screens nobody has
     * open.</p>
     *
     * <p>Sent whenever the readout differs from the last one sent — once on opening, then on each
     * change. Not thresholded: a closing contact changes its displayed distance about every tick, the
     * player is watching exactly that, and the cost is one small packet a tick to one player. Its own
     * packet rather than a window property, because a window property is a {@code short} and a
     * target coordinate is not.</p>
     */
    private static final class ReadoutSync extends ModuleBase {

        private final TileWeaponConsole console;
        private NBTTagCompound sent;

        ReadoutSync(TileWeaponConsole console) {
            super(0, 0);
            this.console = console;
        }

        @Override
        public int numberOfChangesToSend() {
            return 1;
        }

        /**
         * Overridden whole: the base answers yes on two consecutive ticks for one change, which for a
         * packet means sending it twice.
         */
        @Override
        public boolean isUpdateRequired(int localId) {
            World world = console.getWorld();
            return world != null && !world.isRemote && !console.readoutTag().equals(sent);
        }

        @Override
        public void sendChanges(Container container, IContainerListener listener, int variableId, int localId) {
            if (listener instanceof EntityPlayerMP) {
                sent = console.readoutTag();
                PacketHandler.sendToPlayer(new PacketMachine(console, NET_READOUT), (EntityPlayerMP) listener);
            }
        }
    }

    /**
     * A button runs on the CLIENT ({@code ModuleButton.actionPerform} is client-only), and the state it
     * edits — the weapon network's — lives only on the server, so the press travels as a packet and is
     * applied in {@link #useNetworkData}. The toggle is computed THERE, from the server's own flag, so a
     * client whose readout is a tick stale still flips the real one.
     */
    @Override
    public void onInventoryButtonPressed(int buttonId) {
        if (buttonId == BUTTON_HOLD_FIRE) {
            PacketHandler.sendToServer(new PacketMachine(this, NET_TOGGLE_HOLD_FIRE));
        } else if (buttonId == BUTTON_CLEAR_TARGET) {
            PacketHandler.sendToServer(new PacketMachine(this, NET_CLEAR_TARGET));
        } else if (buttonId == BUTTON_HULL_ALLEGIANCE) {
            PacketHandler.sendToServer(new PacketMachine(this, NET_NEXT_HULL_ALLEGIANCE));
        } else if (buttonId == BUTTON_RESET_CONTACT_MEMORY) {
            PacketHandler.sendToServer(new PacketMachine(this, NET_RESET_CONTACT_MEMORY));
        } else if (buttonId == BUTTON_APPLY_TOLERANCE) {
            PacketHandler.sendToServer(new PacketMachine(this, NET_SET_TOLERANCE));
        } else if (buttonId == BUTTON_PICTURE || buttonId == BUTTON_CONTROLS) {
            PacketHandler.sendToServer(new PacketMachine(this,
                    buttonId == BUTTON_PICTURE ? NET_OPEN_PICTURE : NET_OPEN_CONTROLS));
        }
    }

    void designateFromDisplay(String key) {
        pendingDesignation = key;
        PacketHandler.sendToServer(new PacketMachine(this, NET_DESIGNATE_CONTACT));
    }

    @net.minecraftforge.fml.relauncher.SideOnly(Side.CLIENT)
    void shipOrderFromDisplay(dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder order,
                              String contact, String range, String ageSeconds) {
        pendingShipOrder = order.name();
        pendingDesignation = contact == null ? "" : contact;
        pendingOrderRange = range;
        pendingOrderAge = ageSeconds;
        PacketHandler.sendToServer(new PacketMachine(this, NET_SHIP_ORDER));
    }

    @net.minecraftforge.fml.relauncher.SideOnly(Side.CLIENT)
    void commandWriterFromDisplay(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem slot,
                                  dev.stannismod.stellurgy.api.sensor.OrderProvenance writer) {
        pendingControlSlot = slot.name();
        pendingControlWriter = writer.name();
        PacketHandler.sendToServer(new PacketMachine(this, NET_COMMAND_WRITER));
    }

    /** Server path of a player's ordinary ship order, sharing the autonomous executor. */
    public dev.stannismod.stellurgy.ship.decision.DecisionProcess.Admission issueShipOrder(EntityPlayer player,
            dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder order, String key, double rangeBlocks, long maximumAgeTicks) {
        if (!canBeUsedBy(player)) throw new IllegalArgumentException("operator out of reach");
        dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer computer =
                dev.stannismod.stellurgy.ship.driver.ShipIntentCommands.computerAtOwnHull(world, pos)
                        .orElseThrow(() -> new IllegalArgumentException("no observed own flight computer"));
        WeaponNetworkState state = network();
        if (state == null) throw new IllegalArgumentException("no weapon network");
        long tick = dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world);
        dev.stannismod.stellurgy.api.sensor.PictureContact contact = state.getPicture(tick).stream()
                .filter(held -> held.subjectId.equals(key)).findFirst().orElse(null);
        if (order.needsContact() && contact == null) throw new IllegalArgumentException("contact no longer held");
        double[] own = dev.stannismod.stellurgy.integration.vs.VSIntegration.getShipWorldPosition(world, computer.getPos());
        if (own == null) throw new IllegalArgumentException("own pose unobserved");
        String ship = dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(world, pos);
        if (ship == null) throw new IllegalArgumentException("own hull is no longer present");
        java.util.function.BooleanSupplier eligible = () -> canBeUsedBy(player) && !computer.isInvalid()
                && world.getTileEntity(pos) == this
                && world.getTileEntity(computer.getPos()) == computer
                && ship.equals(dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(world, computer.getPos()))
                && java.util.Objects.equals(ship, dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(world, pos));
        dev.stannismod.stellurgy.ship.decision.DecisionBehaviour requested = order.commands(rangeBlocks, maximumAgeTicks,
                order.usesHeldRoute() ? computer.motionReading().intent() : null);
        java.util.Map<dev.stannismod.stellurgy.ship.decision.DecisionProcess.Command,
                dev.stannismod.stellurgy.ship.decision.DecisionProcess.Outcome> refused =
                new java.util.EnumMap<>(dev.stannismod.stellurgy.ship.decision.DecisionProcess.Command.class);
        if (requested.motion != dev.stannismod.stellurgy.ship.decision.DecisionBehaviour.Motion.RETAIN
                && !changeShipControl(player, dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION,
                dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER)) {
            refused.put(dev.stannismod.stellurgy.ship.decision.DecisionProcess.Command.MOTION,
                    dev.stannismod.stellurgy.ship.decision.DecisionProcess.Outcome.REFUSED);
        }
        if (requested.weapons != dev.stannismod.stellurgy.ship.decision.DecisionBehaviour.Weapons.RETAIN
                && !changeShipControl(player, dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.WEAPONS,
                dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER)) {
            refused.put(dev.stannismod.stellurgy.ship.decision.DecisionProcess.Command.WEAPONS,
                    dev.stannismod.stellurgy.ship.decision.DecisionProcess.Outcome.REFUSED);
        }
        if (requested.sensors != null
                && !changeShipControl(player, dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.SENSORS,
                dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER)) {
            refused.put(dev.stannismod.stellurgy.ship.decision.DecisionProcess.Command.SENSORS,
                    dev.stannismod.stellurgy.ship.decision.DecisionProcess.Outcome.REFUSED);
        }
        if (!refused.isEmpty()) return new dev.stannismod.stellurgy.ship.decision.DecisionProcess.Admission(refused);
        return dev.stannismod.stellurgy.ship.driver.ShipIntentCommands.issue(world, computer,
                intent -> {
                    if (!eligible.getAsBoolean()) return false;
                    dev.stannismod.stellurgy.tile.TilePilotSeat seat = dev.stannismod.stellurgy.tile.TilePilotSeat.forShipPilot(
                            player.getRidingEntity(), world);
                    if (seat != null && seat.getFlightComputer() == computer) return seat.issueMotion(player, intent);
                    if (computer.controlStations().refusalFor(pos).isPresent()) return false;
                    computer.issueMotion(intent);
                    return true;
                }, eligible, SubsystemNetworkManager.of(world).tacticalPictures().forDriver(world, ship, state.getTolerance()),
                requested, contact, new Vec3d(own[0], own[1], own[2]), tick,
                dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER);
    }

    /** Local physical control, not ownership of the vessel: every caller must actually reach this console. */
    public boolean changeShipControl(EntityPlayer player, dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem slot,
                                     dev.stannismod.stellurgy.api.sensor.OrderProvenance writer) {
        if (!canBeUsedBy(player) || slot == null || writer == null
                || !dev.stannismod.stellurgy.ship.driver.ShipIntentCommands.controllableSlots().contains(slot)) return false;
        dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer computer =
                dev.stannismod.stellurgy.ship.driver.ShipIntentCommands.computerAtOwnHull(world, pos).orElse(null);
        if (computer == null || world.getTileEntity(pos) != this) return false;
        String ship = dev.stannismod.stellurgy.integration.vs.VSIntegration.shipIdOfBlock(world, pos);
        boolean[] unseen = {false};
        if (ship == null || !dev.stannismod.stellurgy.integration.vs.VSIntegration.visitShipBlocks(world,
                java.util.UUID.fromString(ship), block -> {
                    if (!world.isBlockLoaded(block)) { unseen[0] = true; return; }
                    TileEntity tile = world.getTileEntity(block);
                    if (slot == dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.WEAPONS
                            && tile instanceof TileWeaponConsole && ((TileWeaponConsole) tile).network() == null) unseen[0] = true;
                }) || unseen[0]) return false;
        if (slot == dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION) {
            dev.stannismod.stellurgy.tile.TilePilotSeat seat = dev.stannismod.stellurgy.tile.TilePilotSeat.forShipPilot(
                    player.getRidingEntity(), world);
            if (seat != null && seat.getFlightComputer() == computer) {
                if (!seat.canIssueIntents(player)) return false;
            } else if (computer.controlStations().refusalFor(pos).isPresent()) return false;
        }
        computer.handCommandTo(slot, writer);
        return true;
    }

    @Override
    public void writeDataToNetwork(ByteBuf out, byte id) {
        if (id == NET_COMMAND_WRITER) {
            ByteBufUtils.writeUTF8String(out, pendingControlSlot);
            ByteBufUtils.writeUTF8String(out, pendingControlWriter);
        } else if (id == NET_READOUT) {
            ByteBufUtils.writeTag(out, readoutTag());
        } else if (id == NET_SET_TOLERANCE) {
            for (ToleranceField field : toleranceFields) {
                ByteBufUtils.writeUTF8String(out, field.getText());
            }
        } else if (id == NET_DESIGNATE_CONTACT) {
            ByteBufUtils.writeUTF8String(out, pendingDesignation);
        } else if (id == NET_SHIP_ORDER) {
            ByteBufUtils.writeUTF8String(out, pendingShipOrder);
            ByteBufUtils.writeUTF8String(out, pendingDesignation);
            ByteBufUtils.writeUTF8String(out, pendingOrderRange);
            ByteBufUtils.writeUTF8String(out, pendingOrderAge);
        }
    }

    @Override
    public void readDataFromNetwork(ByteBuf in, byte packetId, NBTTagCompound nbt) {
        if (packetId == NET_COMMAND_WRITER) {
            nbt.setString("controlSlot", ByteBufUtils.readUTF8String(in));
            nbt.setString("controlWriter", ByteBufUtils.readUTF8String(in));
        } else if (packetId == NET_READOUT) {
            nbt.setTag("readout", ByteBufUtils.readTag(in));
        } else if (packetId == NET_SET_TOLERANCE) {
            nbt.setString("first", ByteBufUtils.readUTF8String(in));
            nbt.setString("second", ByteBufUtils.readUTF8String(in));
            nbt.setString("forgiveness", ByteBufUtils.readUTF8String(in));
        } else if (packetId == NET_DESIGNATE_CONTACT) {
            nbt.setString("contact", ByteBufUtils.readUTF8String(in));
        } else if (packetId == NET_SHIP_ORDER) {
            nbt.setString("order", ByteBufUtils.readUTF8String(in));
            nbt.setString("contact", ByteBufUtils.readUTF8String(in));
            nbt.setString("range", ByteBufUtils.readUTF8String(in));
            nbt.setString("ageSeconds", ByteBufUtils.readUTF8String(in));
        }
    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id, NBTTagCompound nbt) {
        if (side.isClient()) {
            if (id == NET_READOUT) {
                showReadout(nbt.getCompoundTag("readout"));
            }
            return;
        }
        if ((id == NET_SET_TOLERANCE || id == NET_RESET_CONTACT_MEMORY) && !canBeUsedBy(player)) {
            return;
        }
        if (id == NET_COMMAND_WRITER) {
            if (!canBeUsedBy(player)) return;
            boolean admitted;
            try {
                admitted = changeShipControl(player,
                        dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.valueOf(nbt.getString("controlSlot")),
                        dev.stannismod.stellurgy.api.sensor.OrderProvenance.valueOf(nbt.getString("controlWriter")));
            } catch (IllegalArgumentException malformed) { admitted = false; }
            player.sendMessage(new TextComponentTranslation(admitted ? "msg.decision.controlChanged" : "msg.decision.controlRefused"));
            return;
        }
        if (id == NET_SHIP_ORDER) {
            if (!canBeUsedBy(player)) return;
            try {
                dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder order =
                        dev.stannismod.stellurgy.ship.driver.ConsoleShipOrder.valueOf(nbt.getString("order"));
                double range = order.needsRange() ? Double.parseDouble(nbt.getString("range")) : 0;
                double ageTicks = order.needsContact() ? Double.parseDouble(nbt.getString("ageSeconds")) * 20 : 0;
                if (!Double.isFinite(range) || range < 0 || !Double.isFinite(ageTicks) || ageTicks < 0
                        || ageTicks >= Long.MAX_VALUE || ageTicks != Math.rint(ageTicks))
                    throw new IllegalArgumentException("invalid order units");
                dev.stannismod.stellurgy.ship.decision.DecisionProcess.Admission result =
                        issueShipOrder(player, order, nbt.getString("contact"), range, (long) ageTicks);
                net.minecraft.util.text.ITextComponent message = new TextComponentTranslation("msg.decision.orderResult");
                result.outcomes.forEach((command, outcome) -> message.appendText(" ").appendSibling(new TextComponentTranslation(
                        "msg.decision.command." + command.name().toLowerCase(java.util.Locale.ROOT),
                        new TextComponentTranslation("msg.decision.outcome." + outcome.name().toLowerCase(java.util.Locale.ROOT)))));
                player.sendMessage(message);
            } catch (IllegalArgumentException | ArithmeticException refused) {
                player.sendMessage(new TextComponentTranslation("msg.decision.orderRefused"));
            }
            return;
        }
        if (id == NET_OPEN_PICTURE || id == NET_OPEN_CONTROLS) {
            if (canBeUsedBy(player)) player.openGui(Stellurgy.instance,
                    (id == NET_OPEN_PICTURE
                            ? dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARCENTEREDFULLSCREEN
                            : dev.stannismod.stellurgy.libvulpes.inventory.GuiHandler.guiId.MODULARNOINV).ordinal(),
                    world, pos.getX(), pos.getY(), pos.getZ());
            return;
        }
        if (id == NET_DESIGNATE_CONTACT) {
            WeaponNetworkState state = network();
            if (canBeUsedBy(player) && state != null && state.designateContact(nbt.getString("contact"),
                    dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world))) {
                if (copyOrders(state)) markDirty();
            } else player.sendMessage(new TextComponentTranslation("msg.tactical.contactLost"));
            return;
        }
        if (id == NET_SET_TOLERANCE) {
            try {
                dev.stannismod.stellurgy.api.sensor.ContactTolerance tolerance =
                        new dev.stannismod.stellurgy.api.sensor.ContactTolerance(
                                Double.parseDouble(nbt.getString("first")) / 100.0D,
                                Double.parseDouble(nbt.getString("second")) / 100.0D,
                                Double.parseDouble(nbt.getString("forgiveness")) / 120000.0D);
                if (!order(state -> state.setTolerance(tolerance,
                        dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world)))) {
                    player.sendMessage(new TextComponentTranslation("msg.weaponLinker.noNetwork"));
                }
            } catch (IllegalArgumentException invalid) {
                player.sendMessage(new TextComponentTranslation("msg.weaponConsole.invalidTolerance"));
            }
            return;
        } else if (id == NET_RESET_CONTACT_MEMORY) {
            order(state -> state.resetContactMemory(dev.stannismod.stellurgy.sensor.TacticalPictures.clock(world)));
            return;
        }
        if (id == NET_TOGGLE_HOLD_FIRE) {
            setHoldFire(!isHoldFire());
        } else if (id == NET_CLEAR_TARGET) {
            clearTarget();
        } else if (id == NET_NEXT_HULL_ALLEGIANCE) {
            // The next rule after the server's own, as for hold-fire: a stale screen still steps the
            // real one.
            HullAllegianceRule current = getHullAllegiance();
            if (current != null) {
                setHullAllegiance(current.next());
            }
        }
    }

    @Override
    public String getModularInventoryName() {
        return StellurgyBlocks.blockWeaponConsole.getLocalizedName();
    }

    @Override
    public boolean canBeUsedBy(EntityPlayer player) {
        return MachineReach.reaches(player, this);
    }

    @Override
    public boolean canInteractWithContainer(EntityPlayer entity) {
        return canBeUsedBy(entity);
    }

    // ---- lifecycle

    @Override
    public void invalidate() {
        super.invalidate();
        if (world != null && !world.isRemote) {
            SubsystemNetworkManager.of(world).unregister(this);
            // The domain clears the target when a component loses its last console: a battery left
            // firing at a point nobody can retract is the one failure a player cannot fix by
            // breaking something.
            SubsystemNetworkManager.of(world).markDirty(WeaponNetworkDomain.INSTANCE, world);
        }
        registered = false;
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        if (world != null && !world.isRemote) {
            SubsystemNetworkManager.of(world).unregister(this);
        }
        registered = false;
    }

    /**
     * Saves the network's orders as this console last copied them, with their stamp. An order given
     * in the same tick as the save has not been through a solve yet, so the copy is refreshed here
     * first — otherwise a world saved straight after a button press would come back without it.
     */
    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        if (world != null && !world.isRemote) {
            WeaponNetworkState state = network();
            if (state != null) {
                copyOrders(state);
            }
        }
        if (savedOrders != null) {
            nbt.setTag(NBT_ORDERS, savedOrders.copy());
            nbt.setLong(NBT_ORDERS_STAMP, savedOrdersStamp);
        }
        return nbt;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        if (nbt.hasKey(NBT_ORDERS)) {
            savedOrders = nbt.getCompoundTag(NBT_ORDERS);
            savedOrdersStamp = nbt.getLong(NBT_ORDERS_STAMP);
        } else {
            savedOrders = null;
            savedOrdersStamp = WeaponNetworkState.NO_STAMP;
        }
        copiedFrom = null;
    }
}
