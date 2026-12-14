package dev.stannismod.stellurgy.command.test;

import dev.stannismod.stellurgy.Stellurgy;
import dev.stannismod.stellurgy.api.atmosphere.Atmosphere;
import dev.stannismod.stellurgy.api.fuel.FuelRegistry;
import dev.stannismod.stellurgy.api.satellite.SatelliteBase;
import dev.stannismod.stellurgy.api.stations.ISpaceObject;
import dev.stannismod.stellurgy.atmosphere.AtmosphereHandler;
import dev.stannismod.stellurgy.dimension.DimensionManager;
import dev.stannismod.stellurgy.dimension.DimensionProperties;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.satellite.SatelliteSpyTelescope;
import dev.stannismod.stellurgy.satellite.SatelliteWeatherController;
import dev.stannismod.stellurgy.stations.SpaceObjectManager;
import dev.stannismod.stellurgy.stations.SpaceStationObject;
import net.minecraft.block.state.IBlockState;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import javax.annotation.Nonnull;
import javax.annotation.ParametersAreNonnullByDefault;
import java.util.*;

/**
 * Shared static helpers of the stellurgytest probe command, split out
 * of TestProbeCommand as a packaging-only move: bodies and signatures
 * are unchanged.
 */
final class ProbeShared {

    /**
     * One-line error payload, so a new verb does not hand-build JSON and get a quote wrong.
     */
    static String jsonError(String message) {
        return "{\"error\":\"" + escapeJson(message) + "\"}";
    }


    /**
     * A {@link dev.stannismod.stellurgy.space.SlotBinder} that carries every world operation out
     * against the real pool but is only allowed to BIND the slots {@code own} — the ones the probe
     * stack asking for it just registered.
     *
     * <p><b>Why any probe-installed manager needs this.</b>
     * {@link dev.stannismod.stellurgy.space.PoolSlotBinder#slotDims()} answers with EVERY
     * registered slot, and slots are APPENDED per registration and never removed: a second probe
     * stack in one server boot therefore sees its predecessor's slots as free candidates, and a third
     * sees two predecessors'. So which slot a given scenario's cell lands in depends on how many
     * scenarios ran before it in that JVM — the manager is correct, the ARRANGEMENT drifts under it,
     * and each scenario's own report ({@code "dims"}) names slots the binder was never restricted to.
     *
     * <p>Two measured consequences of leaving it unnarrowed, one per probe stack that skipped it: the
     * pool-of-1 eviction probe found enough free slots that nothing was ever evicted and reported
     * {@code pass=false} while measuring nothing; and the entry on-ramp reddened deterministically the
     * moment a third consumer was added to one boot.
     *
     * <p>Scratch dims are appended, never renumbered, so the ids in {@code own} stay valid for the
     * whole boot.</p>
     *
     * <p>The eviction probe keeps its own hand-rolled twin of this on purpose: that one leaves
     * {@code isLive}/{@code hasOccupants} as the INTERFACE defaults, while this delegates them to the
     * production binder. Which of the two a probe wants is a real difference, and switching that one
     * over is a change to a passing measurement, not a cleanup.</p>
     */
    private static dev.stannismod.stellurgy.space.SlotBinder ownSlotsOnly(final int[] own) {
        return new dev.stannismod.stellurgy.space.SlotBinder() {
            private final dev.stannismod.stellurgy.space.PoolSlotBinder real =
                    new dev.stannismod.stellurgy.space.PoolSlotBinder();

            @Override
            public int[] slotDims() {
                return own.clone();
            }

            @Override
            public void load(int dimId, dev.stannismod.stellurgy.space.GalacticCoord cell) {
                real.load(dimId, cell);
            }

            @Override
            public void unload(int dimId) {
                real.unload(dimId);
            }

            @Override
            public void discard(int dimId) {
                real.discard(dimId);
            }

            @Override
            public void deleteStore(String cellKey) {
                real.deleteStore(cellKey);
            }

            @Override
            public boolean hasStored(String cellKey) {
                return real.hasStored(cellKey);
            }

            @Override
            public java.util.List<String> storedCells() {
                return real.storedCells();
            }

            @Override
            public boolean isLive(int dimId) {
                return real.isLive(dimId);
            }

            @Override
            public boolean hasOccupants(int dimId) {
                return real.hasOccupants(dimId);
            }
        };
    }


    /**
     * {@code value} when it is a finite number, else {@code null} — JSON has no infinity.
     */
    static Double finiteOrNull(double value) {
        return Double.isInfinite(value) || Double.isNaN(value) ? null : value;
    }


    static long count(net.minecraftforge.registries.IForgeRegistry<?> registry) {
        return registry == null ? -1L : registry.getKeys().size();
    }

    // §5.1b Sound probes -------------------------------------------------------


    static List<Double> floatArrayToList(float[] arr) {
        if (arr == null) return null;
        List<Double> out = new java.util.ArrayList<>(arr.length);
        for (float f : arr) out.add((double) f);
        return out;
    }


    /**
     * {@code /stellurgytest arrange …} — the TYPED arrangements that stand where a mechanics test once wrote
     * tile, item or entity NBT by command (a {@code blockdata}, or a {@code give} / {@code summon} carrying a
     * data tag, which a MECHANICS server refuses). Each sets one named state through production's own setter
     * and answers what that setter left:
     * <ul>
     *   <li>{@code wheel-momentum <dim> <x> <y> <z> <X|Y|Z> <value>} — a reaction wheel's stored momentum on
     *       one axis, through {@code TileReactionWheel#setMomentum} (the state a saved world brings back);</li>
     *   <li>{@code coded-item <player> <code>} — an AFFS code device carrying {@code code}, through
     *       {@code CodeUtils#setCode}, into the player's inventory;</li>
     *   <li>{@code charged-item <player> <item> <energy>} — one {@code item} charged through its Forge Energy
     *       capability ({@code receiveEnergy}, what a charger calls), into the player's inventory;</li>
     *   <li>{@code held-target <dim> <x> <y> <z> <uuidMost> <uuidLeast>} — a zombie with no AI that takes no
     *       damage, of the given uuid, through the entity's own setters, spawned at that point;</li>
     *   <li>{@code gravity-field <dim> <x> <y> <z> <face> <hundredths> [radius [shape]]} — an area gravity block
     *       with {@code face} alone on, toward a target of {@code hundredths} of a g, its radius slider at
     *       {@code radius} when given (else left as it stands), its shape {@code shape} when given (a
     *       {@code TileAreaGravityController.FieldShape} name, the shape button's packet 6), pressed through its GUI's
     *       server handler ({@code useNetworkData}, packets 4 and 3); answers the block's state as
     *       {@code tile gravity-field} reads it.</li>
     *   <li>{@code core-burnup <rocketId> <x> <y> <z> <joules>} — the burn-up of the fresh fuel element in the
     *       nuclear core at that STORAGE address of a built rocket, through {@code ItemNuclearFuelElement#setBurnup}
     *       (the energy an element that has already flown carries); refused for an empty or spent slot.</li>
     *   <li>{@code tidal-lock <dim> <true|false>} — the body of {@code dim} locked to its star or released,
     *       through {@code DimensionProperties#setTidallyLocked}, so its time of day stands still (a mechanics
     *       test's way to a world whose time of day does not move; restore it after).</li>
     *   <li>{@code flight-recorder <player>} — a flight recorder holding the save's first-probe record, the one
     *       its wreck holds, through {@code ItemFlightRecorder#holding}, into the player's inventory: the item
     *       the wreck drops when broken, without the breaking.</li>
     * </ul>
     */
    /**
     * An area gravity block's settings and ramp, out of its own save writer: {@code gravity} (the target,
     * hundredths of a g), {@code currGravity} (where the ramp stands, in g), {@code radius} (the slider),
     * {@code sides} (the six face selectors, by {@code EnumFacing} index), {@code reachBlocks} (the box's
     * half-side). A key the writer did not write answers {@code null}.
     */
    static String gravityBlockState(dev.stannismod.stellurgy.tile.multiblock.TileAreaGravityController block) {
        net.minecraft.nbt.NBTTagCompound nbt = block.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
        StringBuilder sides = new StringBuilder("[");
        byte[] states = nbt.hasKey("BDFstates") ? nbt.getByteArray("BDFstates") : null;
        for (int i = 0; states != null && i < states.length; i++) {
            sides.append(i == 0 ? "" : ",").append(states[i]);
        }
        return "{\"gravity\":" + (nbt.hasKey("gravity") ? nbt.getShort("gravity") : null)
                + ",\"currGravity\":" + (nbt.hasKey("currGravity") ? nbt.getFloat("currGravity") : null)
                + ",\"radius\":" + (nbt.hasKey("radius") ? nbt.getShort("radius") : null)
                + ",\"sides\":" + (states == null ? null : sides.append("]").toString())
                + ",\"shape\":" + (nbt.hasKey("shape") ? nbt.getByte("shape") : null)
                + ",\"blend\":" + (nbt.hasKey("blend") ? nbt.getByte("blend") : null)
                + ",\"reachBlocks\":" + block.getRadius() + "}";
    }


    static String jsonValue(Object v) {
        if (v == null) return "null";
        if (v instanceof Boolean || v instanceof Number) return v.toString();
        return "\"" + escapeJson(v.toString()) + "\"";
    }


    static String jsonStringArray(java.util.Collection<String> items) {
        StringBuilder sb = new StringBuilder("[");
        int i = 0;
        for (String s : items) {
            if (i++ > 0) sb.append(',');
            sb.append('"').append(escapeJson(s)).append('"');
        }
        sb.append(']');
        return sb.toString();
    }

    // Star (StellarBody) probe ----------------------


    /**
     * force chunk load before block-state mutation or
     * sampling. Under parallel-fork load the chunk containing the test
     * position can be unloaded between probe round-trips; subsequent
     * {@code setBlockState} / {@code attemptCompleteStructure} /
     * {@code getBiome} calls then race with the chunk reload.
     * {@code provideChunk} loads from disk OR generates if missing —
     * synchronous and cheap on the happy path (single map lookup).
     */
    static void ensureChunkLoaded(net.minecraft.world.WorldServer world, int blockX, int blockZ) {
        if (world == null) return;
        world.getChunkProvider().provideChunk(blockX >> 4, blockZ >> 4);
    }


    /**
     * {@code [dx,dy,dz]} from {@code origin} to {@code at}, as a fixture reply writes an offset.
     */
    static String offsetJson(BlockPos at, BlockPos origin) {
        return "[" + (at.getX() - origin.getX()) + "," + (at.getY() - origin.getY()) + ","
                + (at.getZ() - origin.getZ()) + "]";
    }


    /**
     * One item entity as data: its id, item and count, and {@code nbtFluids} — every top-level compound
     * of its stack's NBT that reads as a fluid stack, by key, so a caller sees what the stack carries
     * without this instrument knowing which key a block writes.
     */
    static String droppedItemJson(net.minecraft.entity.item.EntityItem e) {
        net.minecraft.item.ItemStack stack = e.getItem();
        ResourceLocation rn = stack.getItem().getRegistryName();
        StringBuilder fluids = new StringBuilder("[");
        net.minecraft.nbt.NBTTagCompound tag = stack.getTagCompound();
        if (tag != null) {
            for (String key : tag.getKeySet()) {
                if (tag.getTagId(key) != net.minecraftforge.common.util.Constants.NBT.TAG_COMPOUND) {
                    continue;
                }
                net.minecraftforge.fluids.FluidStack carried =
                        net.minecraftforge.fluids.FluidStack.loadFluidStackFromNBT(tag.getCompoundTag(key));
                if (carried == null) {
                    continue;
                }
                if (fluids.length() > 1) {
                    fluids.append(',');
                }
                fluids.append("{\"key\":\"").append(escapeJson(key)).append("\",\"fluid\":\"")
                        .append(escapeJson(carried.getFluid().getName())).append("\",\"amount\":")
                        .append(carried.amount).append('}');
            }
        }
        return "{\"entityId\":" + e.getEntityId() + ",\"item\":\"" + (rn == null ? "null" : escapeJson(rn.toString()))
                + "\",\"count\":" + stack.getCount() + ",\"nbtFluids\":" + fluids.append(']') + "}";
    }


    /** {@code [[x,y,z],…]} of {@code positions}, in their order; {@code []} for none. */
    static String blockPosArrayJson(java.util.List<BlockPos> positions) {
        StringBuilder out = new StringBuilder("[");
        for (BlockPos p : positions) {
            if (out.length() > 1) {
                out.append(',');
            }
            out.append('[').append(p.getX()).append(',').append(p.getY()).append(',').append(p.getZ()).append(']');
        }
        return out.append(']').toString();
    }


    static String[] tail(String[] args) {
        return args.length <= 1 ? new String[0] : Arrays.copyOfRange(args, 1, args.length);
    }


    static int parseIntOr(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }


    static long parseLongOr(String s, long fallback) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }


    /**
     * A slot dim rendered for a reader: the id when the cell really is bound to a world, and JSON
     * {@code null} when it is bound to none. The "no world" answer is a sentinel
     * ({@code Integer.MIN_VALUE}) precisely so nothing can mistake it for a dimension, and printing
     * that number in a report hands the reader the one thing the sentinel exists to prevent - it looks
     * like an id. Pair it with a {@code "slotBound"} flag so a consumer can test the fact directly.
     */
    static String slotDimJson(int slotDim) {
        return slotDim == dev.stannismod.stellurgy.space.SpaceManager.UNBOUND_SLOT
                ? "null" : Integer.toString(slotDim);
    }


    /**
     * The first {@code TilePilotSeat} inside the subspace shipyard {@code yard}, force-loading that
     * yard's chunks first, or {@code null} when the box is null or holds no seat.
     *
     * <p>"First" is only defensible when {@code yard} came from an IDENTITY
     * ({@code shipyardBoundsOf}). A box resolved by position is a stranger's yard as readily as the
     * caller's, and the seat found inside it is then a real pilot seat on the wrong craft — which
     * every command sent through it obeys, and reports success for.</p>
     */
    static net.minecraft.util.math.BlockPos pilotSeatInYard(
            net.minecraft.world.WorldServer world, net.minecraft.util.math.AxisAlignedBB yard) {
        if (yard == null) {
            return null;
        }
        int minX = (int) yard.minX, maxX = (int) yard.maxX;
        int minZ = (int) yard.minZ, maxZ = (int) yard.maxZ;
        for (int cx = minX >> 4; cx <= (maxX >> 4); cx++) {
            for (int cz = minZ >> 4; cz <= (maxZ >> 4); cz++) {
                world.getChunkProvider().provideChunk(cx, cz);
            }
        }
        for (int bx = minX; bx < maxX; bx++) {
            for (int by = 0; by < 256; by++) {
                for (int bz = minZ; bz < maxZ; bz++) {
                    net.minecraft.util.math.BlockPos p =
                            new net.minecraft.util.math.BlockPos(bx, by, bz);
                    if (world.getTileEntity(p) instanceof dev.stannismod.stellurgy.tile.TilePilotSeat) {
                        return p;
                    }
                }
            }
        }
        return null;
    }


    /**
     * The live ledger row for the ship NAMED by {@code durableShipId}, or {@code null} when the ledger
     * does not know that name. The ledger's key is the ship's DURABLE id (the one minted at assembly
     * and carried in the flight computer's NBT), never the physics mod's re-minted ship uuid.
     *
     * <p>This is the identity-keyed counterpart of the {@code snapshot()} walks the space verbs used
     * to open with: "the first SETTLED entry bound to this slot" is a real ship's row whenever a slot
     * has been used twice, and a caller cannot tell that reply from its own ship's.</p>
     */
    static dev.stannismod.stellurgy.space.ShipLedger.Entry ledgerRowOf(
            java.util.UUID durableShipId) {
        dev.stannismod.stellurgy.space.SpaceSubsystem stack = SpaceVerbs.liveStack();
        return stack == null || stack.ledger == null || durableShipId == null
                ? null : stack.ledger.get(durableShipId);
    }


    /**
     * The slot world a cell is bound to right now, from the one place that decides it.
     */
    static int slotDimOfCell(dev.stannismod.stellurgy.space.GalacticCoord cell) {
        dev.stannismod.stellurgy.space.SpaceSubsystem stack = SpaceVerbs.liveStack();
        return stack == null
                ? dev.stannismod.stellurgy.space.SpaceManager.UNBOUND_SLOT
                : stack.manager.slotDimOf(cell);
    }

    /**
     * The server's space subsystem, or {@code null} — <b>the one route any verb in this file has to
     * it</b>.
     *
     * <p>It exists so that no two verbs can be reading different subsystems. They used to reach six
     * separate statics on {@code SpaceSubsystem}, and a fixture that had installed a stack of its own
     * made "the live one" mean different things to different verbs: a ship settled through one was
     * invisible to another, and that cost an hour of misdiagnosis before the shape itself was named
     * as the cause. The mod owns the subsystem now and a fixture ARRANGES that one rather than
     * substituting for it, so this answers with the same object for every verb here.</p>
     */


    static String jsonArray(int[] arr) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(arr[i]);
        }
        sb.append(']');
        return sb.toString();
    }


    /**
     * Drills past the per-dimension wrapper to report the inner generator that
     * actually owns chunk generation. For a vanilla dedicated server the chunk
     * provider is {@code ChunkProviderServer} which delegates to an
     * {@code IChunkGenerator}; for Stellurgy planets that inner generator is the
     * informative one. Falls back to the wrapper's class name (or "null") when
     * the layout is unexpected.
     */
    static String chunkGeneratorClassOf(net.minecraft.world.WorldServer world) {
        if (world == null) return "null";
        net.minecraft.world.chunk.IChunkProvider provider = world.getChunkProvider();
        if (provider instanceof net.minecraft.world.gen.ChunkProviderServer) {
            net.minecraft.world.gen.IChunkGenerator inner =
                    ((net.minecraft.world.gen.ChunkProviderServer) provider).chunkGenerator;
            if (inner != null) return inner.getClass().getName();
        }
        return provider != null ? provider.getClass().getName() : "null";
    }


    /**
     * Reads a private int field of an arbitrary object (used for EntityRocket.destinationDimId etc.).
     */
    static int reflectInt(Object target, String fieldName) {
        try {
            java.lang.reflect.Field f = target.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.getInt(target);
        } catch (ReflectiveOperationException e) {
            return Integer.MIN_VALUE;
        }
    }


    static void send(ICommandSender sender, String text) {
        sender.sendMessage(new TextComponentString(text));
    }


    /**
     * An absolute position as three block counts from the galactic origin, for a probe line.
     *
     * <p>The type deliberately holds a sector triple plus an offset instead of three raw blocks,
     * because a sector index reaches magnitudes the product cannot express. This flattening is safe
     * for what a probe reports — everything a test aims at is inside one system, tens of millions of
     * blocks out at most — and the delta says so itself: a saturated one is reported as
     * {@code null} rather than as three numbers, so a caller can never difference two clamped
     * readings and call the result a distance.
     */
    static String absTriple(dev.stannismod.stellurgy.space.AbsolutePos pos) {
        if (pos == null) {
            return "null";
        }
        dev.stannismod.stellurgy.space.BlockDelta d =
                pos.minus(dev.stannismod.stellurgy.space.AbsolutePos.ORIGIN);
        return d.isSaturated() ? "null" : "[" + d.dx() + "," + d.dy() + "," + d.dz() + "]";
    }


    static void appendItemStackJson(StringBuilder out, net.minecraft.item.ItemStack stack, int slot) {
        ResourceLocation regName = stack.getItem().getRegistryName();
        out.append("{\"slot\":").append(slot)
                .append(",\"item\":\"").append(regName == null ? "null" : regName.toString())
                .append("\",\"count\":").append(stack.getCount())
                .append(",\"meta\":").append(stack.getMetadata())
                .append('}');
    }


    /**
     * A ship readout as JSON-ready data: primitives only, every figure named for what it is.
     */
    static java.util.Map<String, Object> massFrameMap(dev.stannismod.stellurgy.ship.mass.ShipMassFrame mass) {
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("structuralKg", mass.getStructuralMass());
        result.put("contentKg", mass.getContentMass());
        result.put("crewKg", mass.getCrewMass());
        result.put("totalKg", mass.getTotalMass());
        org.joml.Vector3dc centre = mass.getCentreOfMass();
        result.put("centreOfMassMetres", java.util.Arrays.asList(centre.x(), centre.y(), centre.z()));
        org.joml.Matrix3dc inertia = mass.getInertia();
        result.put("inertiaKgM2", java.util.Arrays.asList(inertia.m00(), inertia.m01(), inertia.m02(),
                inertia.m10(), inertia.m11(), inertia.m12(), inertia.m20(), inertia.m21(), inertia.m22()));
        return result;
    }


    static java.util.Map<String, Object> readoutMap(dev.stannismod.stellurgy.ship.control.ShipReadout r) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("revision", r.revision());
        java.util.Map<String, Object> mass = new java.util.LinkedHashMap<>();
        mass.put("structuralKg", r.structuralMass());
        mass.put("contentKg", r.contentMass());
        mass.put("crewKg", r.crewMass());
        mass.put("reactionKg", r.reactionMass());
        mass.put("totalKg", r.totalMass());
        m.put("mass", mass);
        m.put("propellantKg", new java.util.LinkedHashMap<String, Object>(r.propellantAboard()));
        m.put("starvedFor", new java.util.ArrayList<Object>(r.starvedFor()));
        m.put("gravity", r.gravity());
        for (dev.stannismod.stellurgy.ship.control.ShipReadout.View view
                : dev.stannismod.stellurgy.ship.control.ShipReadout.View.values()) {
            double twr = r.thrustToWeight(view);
            m.put("twr" + view.name(), Double.isInfinite(twr) ? null : twr);
            m.put("twr" + view.name() + "Infinite", Double.isInfinite(twr));
            m.put("canHover" + view.name(), r.canHover(view));
        }
        java.util.Map<String, Object> dirs = new java.util.LinkedHashMap<>();
        for (dev.stannismod.stellurgy.ship.control.ControlDirection d
                : dev.stannismod.stellurgy.ship.control.ControlDirection.values()) {
            java.util.Map<String, Object> dm = new java.util.LinkedHashMap<>();
            for (dev.stannismod.stellurgy.ship.control.ShipReadout.View view
                    : dev.stannismod.stellurgy.ship.control.ShipReadout.View.values()) {
                java.util.Map<String, Object> vm = new java.util.LinkedHashMap<>();
                for (dev.stannismod.stellurgy.ship.control.Endurance e
                        : dev.stannismod.stellurgy.ship.control.Endurance.values()) {
                    vm.put(e.name().toLowerCase(java.util.Locale.ROOT), r.authority(view, d, e));
                    vm.put(e.name().toLowerCase(java.util.Locale.ROOT) + "Accel", r.acceleration(view, d, e));
                    // The torque behind a rotational figure, N·m. With the figure itself it is the
                    // hull's inertia about that axis (torque / accel), which no other field carries.
                    if (d.axis().isRotation()) {
                        vm.put(e.name().toLowerCase(java.util.Locale.ROOT) + "Torque", r.torque(view, d, e));
                    }
                }
                double seconds = r.burstSeconds(view, d);
                vm.put("burstSeconds", Double.isInfinite(seconds) ? null : seconds);
                vm.put("burstSecondsInfinite", Double.isInfinite(seconds));
                dm.put(view.name().toLowerCase(java.util.Locale.ROOT), vm);
            }
            dirs.put(d.name(), dm);
        }
        m.put("directions", dirs);
        m.put("bill", r.bill() == null ? null : billMap(r.bill()));
        return m;
    }


    /**
     * A ship's bill (C10 STAT-25) as JSON-ready data: the Δv aboard per regime, then — unless {@code noBody}
     * names why there is none — the start, the line, the surface and each leg with its outcome. A leg that
     * was not computed is null.
     */
    private static java.util.Map<String, Object> billMap(dev.stannismod.stellurgy.ship.control.FlightBill b) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("metered", b.metered());
        java.util.List<Object> regimes = new java.util.ArrayList<>();
        for (dev.stannismod.stellurgy.ship.control.FlightBill.Regime r : b.regimes()) {
            java.util.Map<String, Object> rm = new java.util.LinkedHashMap<>();
            rm.put("propellant", r.propellant());
            rm.put("exhaustVelocity", r.exhaustVelocity());
            rm.put("usableKg", r.usableKg());
            rm.put("deltaV", r.deltaV());
            regimes.add(rm);
        }
        m.put("regimes", regimes);
        m.put("noBody", b.noBody() == null ? null : b.noBody().name());
        if (b.noBody() == null) {
            m.put("startY", b.startY());
            m.put("lineY", b.lineY());
            m.put("surfaceY", b.surfaceY());
            m.put("ascent", legMap(b.ascent()));
            m.put("landing", legMap(b.landing()));
            m.put("climbBack", b.climbBack() == null ? null : legMap(b.climbBack()));
            m.put("canClimbBackOut", b.canClimbBackOut());
        }
        return m;
    }


    private static java.util.Map<String, Object> legMap(dev.stannismod.stellurgy.ship.control.FlightBill.Leg leg) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("outcome", leg.outcome().name());
        m.put("deltaV", leg.deltaV());
        m.put("propellantKg", leg.propellantKg());
        m.put("altitude", leg.altitude());
        m.put("speed", leg.speed());
        return m;
    }


    static Map<String, Object> pictureReading(dev.stannismod.stellurgy.weapon.WeaponNetworkState state,
                                                      long tick) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        java.util.Optional<dev.stannismod.stellurgy.api.sensor.TacticalSituation> situation = state == null
                ? java.util.Optional.empty() : state.getSituation(tick);
        result.put("known", situation.isPresent());
        if (state != null) {
            dev.stannismod.stellurgy.api.sensor.ContactTolerance tolerance = state.getTolerance();
            result.put("firstFraction", tolerance.firstStepFraction);
            result.put("secondFraction", tolerance.secondStepFraction);
            result.put("forgivenessFractionPerTick", tolerance.forgivenessFractionPerTick);
        }
        if (!situation.isPresent()) {
            return result;
        }
        dev.stannismod.stellurgy.api.sensor.TacticalSituation measured = situation.get();
        if (measured.fullStrength.isPresent()) {
            result.put("fullStrength", measured.fullStrength.getAsDouble());
        }
        List<Map<String, Object>> contacts = new ArrayList<>();
        for (dev.stannismod.stellurgy.api.sensor.PictureContact contact : measured.contacts) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("subject", contact.subjectId);
            row.put("classification", contact.classification.name());
            row.put("observedTick", contact.observedTick);
            row.put("quality", contact.track.getQuality());
            row.put("damageFraction", contact.damageFraction);
            row.put("actObserved", contact.actObserved);
            row.put("x", contact.track.getPosition().x);
            row.put("y", contact.track.getPosition().y);
            row.put("z", contact.track.getPosition().z);
            contacts.add(row);
        }
        result.put("contacts", contacts);
        Map<String, Object> conditions = new LinkedHashMap<>();
        measured.subsystems.forEach((subsystem, condition) -> conditions.put(subsystem.name(), condition.name()));
        result.put("subsystems", conditions);
        return result;
    }


    static String jsonMap(Map<String, ?> map) {
        StringBuilder builder = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, ?> entry : map.entrySet()) {
            if (!first) builder.append(',');
            first = false;
            builder.append('"').append(escapeJson(entry.getKey())).append("\":");
            Object v = entry.getValue();
            if (v == null) {
                builder.append("null");
            } else if (v instanceof Number || v instanceof Boolean) {
                builder.append(v);
            } else if (v instanceof int[]) {
                int[] arr = (int[]) v;
                builder.append('[');
                for (int i = 0; i < arr.length; i++) {
                    if (i > 0) builder.append(',');
                    builder.append(arr[i]);
                }
                builder.append(']');
            } else if (v instanceof Map) {
                // A nested map is JSON, not a Java toString. Without this branch it fell through
                // to the quoted-string case below and was emitted as "{A={amount=0, capacity=0}}"
                // — a reply that says it is JSON while carrying a rendering of a HashMap, which
                // no JSON reader can read and which a caller could only reach by regex.
                @SuppressWarnings("unchecked")
                Map<String, ?> nested = (Map<String, ?>) v;
                builder.append(jsonMap(nested));
            } else if (v instanceof java.util.List) {
                builder.append('[');
                boolean firstItem = true;
                for (Object item : (java.util.List<?>) v) {
                    if (!firstItem) builder.append(',');
                    firstItem = false;
                    if (item == null) builder.append("null");
                    else if (item instanceof Number || item instanceof Boolean) builder.append(item);
                    else if (item instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, ?> nested = (Map<String, ?>) item;
                        builder.append(jsonMap(nested));
                    }
                    else builder.append('"').append(escapeJson(item.toString())).append('"');
                }
                builder.append(']');
            } else {
                builder.append('"').append(escapeJson(v.toString())).append('"');
            }
        }
        builder.append('}');
        return builder.toString();
    }


    static String escapeJson(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }

    // Ore dictionary probes ----------------------------------------


    static net.minecraftforge.fluids.capability.IFluidHandler findFluidHandler(TileEntity tile) {
        for (net.minecraft.util.EnumFacing dir : net.minecraft.util.EnumFacing.values()) {
            if (tile.hasCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler
                    .FLUID_HANDLER_CAPABILITY, dir)) {
                return tile.getCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler
                        .FLUID_HANDLER_CAPABILITY, dir);
            }
        }
        if (tile.hasCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler
                .FLUID_HANDLER_CAPABILITY, null)) {
            return tile.getCapability(net.minecraftforge.fluids.capability.CapabilityFluidHandler
                    .FLUID_HANDLER_CAPABILITY, null);
        }
        return null;
    }

    // Jettison-port probe ----------------------------------------------


    /**
     * The block registered under {@code blockId}, or {@code null} if nothing is registered under
     * that name.
     *
     * <p>Never call {@code ForgeRegistries.BLOCKS.getValue} directly here: a block registry answers
     * an unknown name with its DEFAULT value — air — and never with null, so a null check alone
     * lets a typo or a wrong domain fill AIR and report success. An arrangement then places
     * nothing while every assertion downstream still passes, and the test reads as a clean run
     * against a world that was never set up. Membership is asked first, so an unknown name is an
     * error instead of a silent no-op.</p>
     */
    static net.minecraft.block.Block resolveBlock(String blockId) {
        ResourceLocation name = new ResourceLocation(blockId);
        return ForgeRegistries.BLOCKS.containsKey(name) ? ForgeRegistries.BLOCKS.getValue(name) : null;
    }

    // Entity spawn probe ----------------------------------------------


    static double parseDoubleOr(String s, double dflt) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException nfe) {
            return dflt;
        }
    }


    /**
     * A player for the welding probe, its OWN and not the shared fake one: this player is handed a
     * cleared inventory on every call, which would rob whatever else the shared player is carrying.
     * Connectionless, so nothing may send it a packet — which is why the probe drives
     * {@code ItemRepairWelder.weld} (silent) rather than {@code onItemUse} (speaks).
     *
     * <p><b>Owner and lifetime</b>: Forge's. {@code FakePlayerFactory} keeps one player per profile
     * and drops it when the world it was made in unloads ({@code ForgeInternalHandler} on
     * {@code WorldEvent.Unload}), so the profile names the dimension: each world has its own welder,
     * made in that world and released with it, and none is ever moved between worlds or kept past
     * the server it belongs to.</p>
     */
    static net.minecraft.entity.player.EntityPlayerMP weldingPlayer(
            net.minecraft.world.WorldServer world, BlockPos near) {
        String name = "StellurgyWeldTestPlayer";
        net.minecraftforge.common.util.FakePlayer welder =
                net.minecraftforge.common.util.FakePlayerFactory.get(world, new com.mojang.authlib.GameProfile(
                        java.util.UUID.nameUUIDFromBytes((name + "/" + world.provider.getDimension()).getBytes(
                                java.nio.charset.StandardCharsets.UTF_8)), name));
        welder.setLocationAndAngles(near.getX() + 0.5, near.getY() + 1.0, near.getZ() + 0.5, 0, 0);
        return welder;
    }


    /**
     * How many of {@code item} the player is carrying, counting every slot; 0 for a null item.
     */
    static int countOf(net.minecraft.entity.player.EntityPlayerMP player,
                               net.minecraft.item.Item item) {
        if (item == null) {
            return 0;
        }
        int total = 0;
        for (int i = 0; i < player.inventory.getSizeInventory(); i++) {
            net.minecraft.item.ItemStack stack = player.inventory.getStackInSlot(i);
            if (!stack.isEmpty() && stack.getItem() == item) {
                total += stack.getCount();
            }
        }
        return total;
    }


    static long readLongField(Object target, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = findFieldInHierarchy(target.getClass(), name);
        f.setAccessible(true);
        return f.getLong(target);
    }


    static void writeLongField(Object target, String name, long value) throws ReflectiveOperationException {
        java.lang.reflect.Field f = findFieldInHierarchy(target.getClass(), name);
        f.setAccessible(true);
        f.setLong(target, value);
    }


    static int readIntField(Object target, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = findFieldInHierarchy(target.getClass(), name);
        f.setAccessible(true);
        return f.getInt(target);
    }


    static void writeIntField(Object target, String name, int value) throws ReflectiveOperationException {
        java.lang.reflect.Field f = findFieldInHierarchy(target.getClass(), name);
        f.setAccessible(true);
        f.setInt(target, value);
    }


    static double readDoubleField(Object target, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = findFieldInHierarchy(target.getClass(), name);
        f.setAccessible(true);
        return f.getDouble(target);
    }


    static Object readObjectField(Object target, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = findFieldInHierarchy(target.getClass(), name);
        f.setAccessible(true);
        return f.get(target);
    }


    static Object readObjectFieldOrNull(Object target, String name) {
        try {
            return readObjectField(target, name);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }


    private static java.lang.reflect.Field findFieldInHierarchy(Class<?> cls, String name) throws NoSuchFieldException {
        Class<?> c = cls;
        while (c != null) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }


    /**
     * Reads a private static final int field via reflection. Returns
     * {@code Integer.MIN_VALUE} on reflective failure (caller treats
     * that as "field missing"). Used to expose
     * {@code MAX_SIZE_Y} / {@code MAX_SIZE} constants of the two
     * assembler classes.
     */
    static int readPrivateIntStatic(Class<?> cls, String name) {
        try {
            java.lang.reflect.Field f = cls.getDeclaredField(name);
            f.setAccessible(true);
            return f.getInt(null);
        } catch (ReflectiveOperationException e) {
            return Integer.MIN_VALUE;
        }
    }


    /**
     * Non-throwing variant of {@link #findFieldInHierarchy} — returns
     * {@code null} if no field with the given name exists anywhere in
     * {@code cls}'s ancestry. Used by diagnostic probes that should
     * emit partial state instead of bailing on the first absent field.
     */
    static java.lang.reflect.Field findFieldOrNull(Class<?> cls, String name) {
        try {
            return findFieldInHierarchy(cls, name);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }


    /** The tile at {@code <dim> <x> <y> <z>} starting at {@code args[from]}, or {@code null}. */
    static TileEntity tileAt(MinecraftServer server, String[] args, int from) {
        WorldServer world = server.getWorld(parseIntOr(args[from], Integer.MIN_VALUE));
        return world == null ? null : world.getTileEntity(new BlockPos(parseIntOr(args[from + 1], 0),
                parseIntOr(args[from + 2], 0), parseIntOr(args[from + 3], 0)));
    }

}