package dev.stannismod.stellurgy.tile;

import dev.stannismod.stellurgy.api.FreeFlightInput;
import dev.stannismod.stellurgy.entity.EntityDummy;
import dev.stannismod.stellurgy.libvulpes.util.INetworkMachine;
import dev.stannismod.stellurgy.libvulpes.util.MachineReach;
import io.netty.buffer.ByteBuf;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;

/**
 * Pilot seat for a tier-2 (Valkyrien Skies) ship: the in-world control station that hands a
 * seated player's Free Flight input to the ship's {@link TileAdvancedFlightComputer}.
 *
 * <p>A seat is <em>linked</em> to its computer at assembly time, when both blocks are still on
 * the pad: the launch-pad assembler stores the computer's position relative to the seat
 * ({@link #linkToFlightComputer}). That relative offset is invariant under the rigid
 * translation the physics mod applies when it relocates the craft into a ship (the ship's
 * blocks keep stable positions in the ship subspace), so at runtime the seat recovers its
 * computer with a plain {@code getTileEntity} at {@code seatPos + offset} — no physics-mod type
 * is referenced here, keeping the soft dependency intact.</p>
 *
 * <p>Control flow: the piloting client samples its Free Flight input each tick and sends it to
 * this seat as a {@code PacketMachine}; server-side {@link #useNetworkData} forwards it to the
 * linked computer's {@link TileAdvancedFlightComputer#setPilotInput}. The computer's own server
 * tick turns that into the force/torque the ship flies under.</p>
 */
public class TilePilotSeat extends TileEntity implements INetworkMachine, dev.stannismod.stellurgy.ship.driver.FlightComputerLinked {

    private static final String NBT_LINKED = "afcLinked";
    private static final String NBT_DX = "afcDx";
    private static final String NBT_DY = "afcDy";
    private static final String NBT_DZ = "afcDz";
    /** Sync-only: the linked computer's Flight-Assist flag, piggybacked on the seat's update tag
     *  so the piloting client's HUD shows the true value (the flag itself lives on the AFC). */
    private static final String NBT_FA = "afcFa";

    /** Control-packet id: the seated pilot's Free Flight input. */
    public static final byte PACKET_PILOT_INPUT = 0;
    /** Control-packet id: toggle the linked flight computer's Flight Assist on/off (no payload). */
    public static final byte PACKET_FLIGHT_ASSIST_TOGGLE = 1;
    /** Control-packet id: toggle the linked flight computer's AUTO-TAKEOFF autopilot (no payload). */
    public static final byte PACKET_AUTO_TAKEOFF_TOGGLE = 2;
    /** Control-packet id: commit the ship to the jump armed at its navigation computer (no payload). */
    public static final byte PACKET_JUMP = 3;
    /** Control-packet id: name the ship ahead of the pilot as this ship's batteries' target (no payload). */
    public static final byte PACKET_DESIGNATE_SHIP = 4;

    private boolean linked = false;
    private int afcDx, afcDy, afcDz;

    /**
     * Client-only cache of the linked computer's Flight-Assist state, synced from the server via
     * the seat's update tag ({@link #getUpdateTag}). The piloting client's HUD reads this so it
     * shows the real on/off value instead of a hard-coded one. Server-authoritative - the truth
     * lives on {@link TileAdvancedFlightComputer#isFlightAssistEnabled()}.
     */
    private boolean clientFlightAssistOn = true;

    /**
     * Client-only: the Free Flight input queued for the next control packet. The piloting
     * client sets this immediately before sending a {@code PacketMachine} to this seat, and
     * {@link #writeDataToNetwork} serialises it. Never read server-side.
     */
    public FreeFlightInput pendingInput;

    /**
     * Record the flight computer's position as an offset from this seat, so it survives the
     * ship relocation. Called on the pad (both blocks at their build positions) by the assembler.
     */
    public void linkToFlightComputer(BlockPos afcPos) {
        this.afcDx = afcPos.getX() - pos.getX();
        this.afcDy = afcPos.getY() - pos.getY();
        this.afcDz = afcPos.getZ() - pos.getZ();
        this.linked = true;
        markDirty();
        if (world != null && !world.isRemote) {
            TileAdvancedFlightComputer computer = getFlightComputer();
            if (computer != null) computer.controlStations().register(pos);
        }
        // Push the linked state to clients so the piloting client knows this seat steers a ship.
        if (world != null && !world.isRemote) {
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 3);
        }
    }

    /** Whether this seat has been linked to a flight computer (i.e. it belongs to a tier-2 ship). */
    public boolean isLinked() {
        return linked;
    }

    /**
     * Whether a ship's registry record claims this seat's block — i.e. whether the craft this seat
     * belongs to exists as a ship, as opposed to still being a pile of blocks. An identity question,
     * answered whether or not anybody is near enough for the ship to be simulated.
     *
     * <p><b>Why this is not {@link #isLinked()}.</b> The link is a BUILD-TIME INTENTION: the
     * assembler records it before the physics mod has confirmed anything, and it persists in NBT
     * even when the spawn is rejected (over-size flood, bedrock contact — the mod drops those and
     * does not retry). A craft whose assembly failed therefore stays "linked" forever, and anything
     * that treats the link as proof of a ship will assert a flight state that does not exist.</p>
     *
     * <p>Works on BOTH sides and needs no extra sync: an assembled ship's blocks live in the
     * physics mod's shipyard claim, while a craft that never assembled is still sitting in ordinary
     * world chunks, and the lookup is keyed on exactly that. Returns false when the integration is
     * absent, which is the correct answer there too — no ships, no ship control.</p>
     */
    public boolean isManagedByShip(World seatWorld) {
        return seatWorld != null
                && dev.stannismod.stellurgy.integration.vs.VSIntegration
                        .shipIdOfBlock(seatWorld, pos) != null;
    }

    /** Client-side: the linked computer's Flight-Assist state, as last synced from the server.
     *  Used by the Free Flight HUD to show the true on/off value. */
    public boolean isFlightAssistOn() {
        return clientFlightAssistOn;
    }

    /**
     * The pilot seat a {@code riding} entity belongs to, or {@code null} if it is not a pilot-seat
     * mount. Resolves via the dummy's bound {@link EntityDummy#getSeatPos() seat position} — NOT
     * its own world position, which on a Valkyrien Skies ship differs from the seat block's
     * ship-subspace position. Falls back to the dummy's block position for an unbound (ordinary)
     * mount. Shared by every "is the player piloting a ship" check (input, HUD, key context).
     */
    public static TilePilotSeat forRider(Entity riding, World world) {
        if (!(riding instanceof EntityDummy) || world == null) {
            return null;
        }
        BlockPos bound = ((EntityDummy) riding).getSeatPos();
        BlockPos seatPos = bound != null ? bound : new BlockPos(riding);
        TileEntity te = world.getTileEntity(seatPos);
        TilePilotSeat seat = te instanceof TilePilotSeat ? (TilePilotSeat) te : null;
        return seat;
    }

    /**
     * The pilot seat a {@code riding} entity belongs to, but ONLY when that seat actually steers a
     * ship right now. This is the single oracle behind every "is this player piloting a tier-2
     * ship" gate — input dispatch, the edge-triggered command keys, the camera lock, the key-conflict
     * scope and the flight HUD all ask it, and none of them re-spells the condition.
     *
     * <p>Both halves are load-bearing. {@link #isLinked()} says the craft was BUILT as a ship, and
     * carries the flight computer's offset; {@link #isManagedByShip(World)} says a ship EXISTS. A
     * rejected assembly leaves the first true forever, so a gate that asks the link alone asserts a
     * flight state that is not there: the client locks the camera to a ship nobody flies and ships
     * control packets into the void, and the seat's own "not assembled" notice is suppressed by the
     * same flag that makes it necessary.</p>
     *
     * <p>Resolving it in ONE place is half the fix. The gates sat next to each other and were
     * written by copying each other, so each new control key inherited the wrong oracle by looking
     * consistent with its neighbours; with the condition named once, matching the neighbours is
     * finally the correct move.</p>
     */
    public static TilePilotSeat forShipPilot(Entity riding, World world) {
        TilePilotSeat seat = forRider(riding, world);
        return seat != null && seat.isLinked() && seat.isManagedByShip(world) ? seat : null;
    }

    /** Compact {@code (x,y,z)} for the diagnostic strings above. */
    private static String xyz(BlockPos pos) {
        return "(" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + ")";
    }

    /**
     * The linked flight computer's position (this seat's position plus the stored offset), or
     * {@code null} when unlinked. Pure — no world lookup — so the offset contract that must
     * survive the physics-mod relocation (a constant relative offset) is directly checkable.
     */
    public BlockPos getFlightComputerPos() {
        return linked ? pos.add(afcDx, afcDy, afcDz) : null;
    }

    /** The linked flight computer, or {@code null} if unlinked or it is no longer at the offset. */
    public TileAdvancedFlightComputer getFlightComputer() {
        BlockPos afcPos = getFlightComputerPos();
        if (afcPos == null || world == null) {
            return null;
        }
        TileEntity te = world.getTileEntity(afcPos);
        return te instanceof TileAdvancedFlightComputer ? (TileAdvancedFlightComputer) te : null;
    }

    /** The same motion-intent entry used by an autonomous pilot, guarded by its real seat binding. */
    public boolean issueMotion(net.minecraft.entity.EntityLivingBase pilot,
                               dev.stannismod.stellurgy.ship.guidance.MotionIntent intent) {
        if (intent == null || !canIssueIntents(pilot)) return false;
        TileAdvancedFlightComputer computer = dev.stannismod.stellurgy.ship.driver.ShipControlStations.resolve(
                world, pos, getFlightComputerPos());
        if (computer == null) return false;
        dev.stannismod.stellurgy.api.sensor.OrderProvenance source = pilot instanceof EntityPlayer
                ? dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER
                : dev.stannismod.stellurgy.api.sensor.OrderProvenance.AUTONOMOUS;
        if (source == dev.stannismod.stellurgy.api.sensor.OrderProvenance.PLAYER) {
            computer.handCommandTo(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION, source);
        } else if (computer.commandWriter(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION) != source) {
            return false;
        }
        return computer.submitCommand(dev.stannismod.stellurgy.api.event.ShipConditionEvent.Subsystem.MOTION,
                source, () -> computer.issueMotion(intent));
    }

    public boolean canIssueIntents(net.minecraft.entity.EntityLivingBase pilot) {
        if (pilot == null || !pilot.isEntityAlive() || world == null || world.isRemote
                || pilot.world != world || world.getEntityByID(pilot.getEntityId()) != pilot
                || !world.isBlockLoaded(pos) || world.getTileEntity(pos) != this
                || net.minecraftforge.common.DimensionManager.getWorld(world.provider.getDimension()) != world
                || !isLinked() || !isManagedByShip(world) || !isPilotOf(pilot)) return false;
        return dev.stannismod.stellurgy.ship.driver.ShipControlStations.resolve(world, pos, getFlightComputerPos()) != null;
    }

    @Override
    public void writeDataToNetwork(ByteBuf out, byte id) {
        if (id == PACKET_PILOT_INPUT) {
            (pendingInput != null ? pendingInput : FreeFlightInput.zero()).write(out);
        }
    }

    @Override
    public void readDataFromNetwork(ByteBuf in, byte packetId, NBTTagCompound nbt) {
        if (packetId == PACKET_PILOT_INPUT) {
            FreeFlightInput input = FreeFlightInput.read(in);
            nbt.setFloat("ffFwd", input.throttleForward);
            nbt.setFloat("ffVert", input.throttleVertical);
            nbt.setFloat("ffStrafe", input.strafeInput);
            nbt.setFloat("ffYaw", input.yawInput);
            nbt.setFloat("ffPitch", input.pitchInput);
            nbt.setFloat("ffRoll", input.rollInput);
            nbt.setFloat("ffBrake", input.brakeInput);
            nbt.setBoolean("ffCut", input.cutActive);
        }
    }

    /**
     * Whether {@code player} is the pilot seated on THIS seat: he rides a mount dummy whose bound
     * seat position is exactly this seat's block. The binding is the ONLY accepted proof — checked
     * in the seat's own (subspace-safe) block frame, so it holds on a Valkyrien Skies ship where
     * the seat lives in a distant subspace while the rider sits at world coordinates. There is
     * deliberately no world-distance fallback: distance identifies the wrong seat the moment two
     * craft park near each other (and, on an assembled ship, compares a WORLD position against a
     * SUBSPACE one — a frame-crossing comparison that can accept a bystander thousands of blocks
     * from the craft). A packet with no exact binding is dropped.
     */
    /**
     * Only the pilot seated here uses the seat, and he is within reach of it as of any machine.
     * Reach does not replace the binding (see {@link #isPilotOf}); it is measured by
     * {@link MachineReach}, whose distance Valkyrien Skies takes to where the seat really is.
     */
    @Override
    public boolean canBeUsedBy(EntityPlayer player) {
        return isPilotOf(player) && MachineReach.reaches(player, this);
    }

    private boolean isPilotOf(Entity player) {
        if (player == null) {
            return false;
        }
        Entity riding = player.getRidingEntity();
        if (!(riding instanceof EntityDummy)) {
            return false;
        }
        BlockPos seatPos = ((EntityDummy) riding).getSeatPos();
        if (seatPos == null) {
            seatPos = new BlockPos(riding);
        }
        return seatPos.equals(pos);
    }

    @Override
    public void useNetworkData(EntityPlayer player, Side side, byte id, NBTTagCompound nbt) {
        if (id == PACKET_PILOT_INPUT) {
            boolean pilot = isPilotOf(player);
            TileAdvancedFlightComputer afc = pilot ? getFlightComputer() : null;
            // Harness trace: log the same verdict, so a playtest with -Dstellurgy.tests=true
            // shows where a seated pilot's input is dropped. No-op in normal play.
            if (dev.stannismod.stellurgy.command.test.TestProbeCommandRegistration.isTestMode()) {
                dev.stannismod.stellurgy.Stellurgy.logger.info(
                        "[FF-TRACE/SEAT] recv pilotInput at " + pos + " pilotGuard=" + pilot
                                + " afcResolved=" + (afc != null));
            }
            // Reject a control packet from a player who is not actually at this seat.
            if (!pilot || afc == null) {
                return;
            }
            FreeFlightInput input = new FreeFlightInput(
                    nbt.getFloat("ffFwd"), nbt.getFloat("ffVert"), nbt.getFloat("ffStrafe"),
                    nbt.getFloat("ffYaw"), nbt.getFloat("ffPitch"), nbt.getFloat("ffRoll"),
                    nbt.getFloat("ffBrake"), nbt.getBoolean("ffCut"));
            afc.setPilotInput(input);
        } else if (id == PACKET_FLIGHT_ASSIST_TOGGLE) {
            // Only the seated pilot may flip the ship's Flight Assist.
            TileAdvancedFlightComputer afc = isPilotOf(player) ? getFlightComputer() : null;
            if (afc == null) {
                return;
            }
            afc.setFlightAssistEnabled(!afc.isFlightAssistEnabled());
            // Push the new state to clients so the piloting HUD updates (the flag rides the seat's
            // update tag, resent by this block update).
            if (world != null && !world.isRemote) {
                IBlockState state = world.getBlockState(pos);
                world.notifyBlockUpdate(pos, state, state, 3);
            }
        } else if (id == PACKET_AUTO_TAKEOFF_TOGGLE) {
            // Only the seated pilot may engage the auto-takeoff autopilot.
            TileAdvancedFlightComputer afc = isPilotOf(player) ? getFlightComputer() : null;
            if (afc != null) {
                afc.toggleAutoTakeoff();
            }
        } else if (id == PACKET_JUMP) {
            // Only the seated pilot may commit the ship to a jump. The destination was chosen and
            // armed at the navigation computer; this is the moment somebody at the helm, who can see
            // what is around the ship, decides to actually go.
            TileAdvancedFlightComputer afc = isPilotOf(player) ? getFlightComputer() : null;
            if (afc != null) {
                afc.onJumpKey();
            }
        } else if (id == PACKET_DESIGNATE_SHIP) {
            // Only the seated pilot names a target: the ship ahead is "ahead" of the helm, and the
            // batteries it commands are those of the ship this seat belongs to.
            if (world != null && !world.isRemote && isPilotOf(player)) {
                dev.stannismod.stellurgy.weapon.ShipDesignation.designate(world, pos, player);
            }
        }
    }

    @Override
    public boolean shouldRefresh(World world, BlockPos pos, IBlockState oldState, IBlockState newState) {
        return oldState.getBlock() != newState.getBlock();
    }

    // ---- Client sync: the linked flag + offset travel to the client so a piloting client can
    // recognise a ship control seat (and resolve nothing itself — it only needs isLinked). ----

    @Override
    public NBTTagCompound getUpdateTag() {
        NBTTagCompound nbt = writeToNBT(new NBTTagCompound());
        // Piggyback the linked computer's Flight-Assist state (server-authoritative) so the
        // piloting client's HUD shows the true value. Kept out of writeLinkNbt so that method
        // stays pure (no world lookup) for the persistence unit test.
        TileAdvancedFlightComputer afc = getFlightComputer();
        if (afc != null) {
            nbt.setBoolean(NBT_FA, afc.isFlightAssistEnabled());
        }
        return nbt;
    }

    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, getUpdateTag());
    }

    @Override
    public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity pkt) {
        readFromNBT(pkt.getNbtCompound());
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        return writeLinkNbt(nbt);
    }

    /**
     * Write only this seat's link fields (linked flag + computer offset) into {@code nbt}.
     * Split out from {@link #writeToNBT} so the link contract can be persistence-tested without
     * the parent {@code TileEntity.writeToNBT}, which needs a registered tile mapping.
     */
    public NBTTagCompound writeLinkNbt(NBTTagCompound nbt) {
        nbt.setBoolean(NBT_LINKED, linked);
        nbt.setInteger(NBT_DX, afcDx);
        nbt.setInteger(NBT_DY, afcDy);
        nbt.setInteger(NBT_DZ, afcDz);
        return nbt;
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        linked = nbt.getBoolean(NBT_LINKED);
        afcDx = nbt.getInteger(NBT_DX);
        afcDy = nbt.getInteger(NBT_DY);
        afcDz = nbt.getInteger(NBT_DZ);
        // Sync-only field: present on the client update tag, absent from disk saves (default on).
        if (nbt.hasKey(NBT_FA)) {
            clientFlightAssistOn = nbt.getBoolean(NBT_FA);
        }
    }
}
