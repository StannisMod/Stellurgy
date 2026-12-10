package dev.stannismod.stellurgy.ship.archetype;

import dev.stannismod.stellurgy.block.BlockPilotSeat;
import dev.stannismod.stellurgy.entity.EntityCrewMember;
import dev.stannismod.stellurgy.integration.vs.VSIntegration;
import dev.stannismod.stellurgy.libvulpes.block.BlockMeta;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.ship.assembly.ShipAssembly;
import dev.stannismod.stellurgy.tile.TilePilotSeat;
import dev.stannismod.stellurgy.tile.multiblock.TileShipAiCore;
import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.nbt.JsonToNBT;
import net.minecraft.nbt.NBTException;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Counted equipment becomes physical blocks before entering the ordinary ship assembly operation. */
public final class CraftConstruction {
    @FunctionalInterface
    public interface Mount {
        Module plan(WorldServer world, CraftArchetype.Part part, Materials materials);
    }

    @FunctionalInterface
    public interface Generator {
        Map<BlockPos, PlacedBlock> layout(CraftArchetype description, List<Equipment> modules, PlacedBlock shell);
    }

    public static final class PlacedBlock {
        public final IBlockState state;
        private final NBTTagCompound tile;
        public PlacedBlock(IBlockState state, NBTTagCompound tile) {
            this.state = Objects.requireNonNull(state);
            this.tile = Objects.requireNonNull(tile).copy();
        }
        public NBTTagCompound tileData() { return tile.copy(); }
    }

    public static final class Module {
        public final Map<BlockPos, PlacedBlock> blocks;
        /** Empty mounts inside the hull; a face mounts the controller on that exterior hull face. */
        public final Optional<EnumFacing> exteriorFace;
        public Module(Map<BlockPos, PlacedBlock> blocks, Optional<EnumFacing> exteriorFace) {
            if (!blocks.containsKey(BlockPos.ORIGIN)) throw new IllegalArgumentException("module has no controller at its origin");
            Map<BlockPos, PlacedBlock> copy = new LinkedHashMap<>();
            blocks.forEach((position, block) -> copy.put(Objects.requireNonNull(position).toImmutable(), Objects.requireNonNull(block)));
            this.blocks = Collections.unmodifiableMap(copy);
            this.exteriorFace = Objects.requireNonNull(exteriorFace);
        }
    }

    public static final class Equipment {
        public final CraftArchetype.Part specification;
        public final Module geometry;
        public Equipment(CraftArchetype.Part specification, Module geometry) {
            this.specification = Objects.requireNonNull(specification);
            this.geometry = Objects.requireNonNull(geometry);
        }
    }

    /** The declared material entries are consumed by native structure requirements, without a second palette. */
    public static final class Materials {
        private final List<Material> entries = new ArrayList<>();
        private static final class Material {
            final PlacedBlock block;
            int remaining;
            Material(PlacedBlock block, int remaining) { this.block = block; this.remaining = remaining; }
        }
        private Materials(CraftArchetype description) {
            for (CraftArchetype.Part part : description.parts) if ("stellurgy:material".equals(part.mountClass))
                entries.add(new Material(placement(part), part.count));
        }
        public PlacedBlock take(List<BlockMeta> allowed) {
            for (Material entry : entries) {
                if (entry.remaining == 0) continue;
                IBlockState state = entry.block.state;
                if (allowed.contains(new BlockMeta(state.getBlock(), state.getBlock().getMetaFromState(state)))) {
                    entry.remaining--;
                    return entry.block;
                }
            }
            throw new IllegalArgumentException("declared materials do not satisfy a native multiblock cell");
        }
        private void requireSpent() {
            for (Material entry : entries) if (entry.remaining != 0)
                throw new IllegalArgumentException("declared multiblock material was not used: " + entry.block.state + " x" + entry.remaining);
        }
    }

    private final Map<String, Mount> mounts = new LinkedHashMap<>();
    private final Map<String, Generator> generators = new LinkedHashMap<>();

    public CraftConstruction() {
        registerMount("stellurgy:block", (world, part, materials) -> block(part, false));
        registerMount("stellurgy:surface", (world, part, materials) -> block(part, true));
        // A hull attachment's face is independent of whether its block has an orientation property.
        for (EnumFacing face : EnumFacing.values())
            registerMount("stellurgy:surface_" + face.getName(), (world, part, materials) -> blockOnFace(part, face));
        registerMount("stellurgy:multiblock", (world, part, materials) -> multiblock(world, part, materials, false));
        registerMount("stellurgy:surface_multiblock", (world, part, materials) -> multiblock(world, part, materials, true));
        registerGenerator("stellurgy:box", boxGenerator());
    }

    public static Generator boxGenerator() { return CraftConstruction::box; }

    public void registerMount(String name, Mount mount) {
        CraftArchetype.requireName(name);
        Objects.requireNonNull(mount);
        if ("stellurgy:material".equals(name)) throw new IllegalArgumentException("material is reserved construction supply");
        if (mounts.putIfAbsent(name, mount) != null) throw new IllegalArgumentException("duplicate craft mount " + name);
    }

    public void registerGenerator(String name, Generator generator) {
        CraftArchetype.requireName(name);
        if (generators.putIfAbsent(name, Objects.requireNonNull(generator)) != null)
            throw new IllegalArgumentException("duplicate craft generator " + name);
    }

    /** Returns the queued physical ship's name. Its actual appearance is the ordinary ShipNamed event. */
    public UUID build(WorldServer world, BlockPos origin, CraftArchetype description) {
        Generator generator = generators.get(description.generator);
        if (generator == null) throw new IllegalArgumentException("unknown craft generator " + description.generator);
        Materials materials = new Materials(description);
        List<Equipment> modules = new ArrayList<>();
        for (CraftArchetype.Part part : description.parts) {
            if ("stellurgy:material".equals(part.mountClass)) continue;
            Mount mount = mounts.get(part.mountClass);
            if (mount == null) throw new IllegalArgumentException("unknown craft mount " + part.mountClass);
            for (int index = 0; index < part.count; index++) modules.add(new Equipment(part, mount.plan(world, part, materials)));
        }
        materials.requireSpent();
        Map<BlockPos, PlacedBlock> relative = generator.layout(description, Collections.unmodifiableList(modules),
                new PlacedBlock(resolve(description.shell), new NBTTagCompound()));
        Map<BlockPos, PlacedBlock> plan = new LinkedHashMap<>();
        relative.forEach((position, block) -> plan.put(new BlockPos(Math.addExact(origin.getX(), position.getX()),
                Math.addExact(origin.getY(), position.getY()), Math.addExact(origin.getZ(), position.getZ())), block));
        if (plan.isEmpty()) throw new IllegalArgumentException("generator produced no blocks");
        for (BlockPos position : plan.keySet()) {
            if (position.getY() < 0 || position.getY() >= world.getHeight()) throw new IllegalArgumentException("craft exceeds this world's build height");
            world.getChunkFromBlockCoords(position);
            if (!world.isAirBlock(position)) throw new IllegalArgumentException("craft construction would overwrite " + position);
        }
        requireConnected(plan);
        List<BlockPos> placed = new ArrayList<>();
        EntityCrewMember crew = null;
        try {
            for (Map.Entry<BlockPos, PlacedBlock> entry : plan.entrySet()) {
                if (entry.getValue().state.getBlock() == Blocks.AIR) continue;
                if (!world.setBlockState(entry.getKey(), entry.getValue().state, 2))
                    throw new IllegalArgumentException("block placement refused at " + entry.getKey());
                placed.add(entry.getKey());
            }
            for (Map.Entry<BlockPos, PlacedBlock> entry : plan.entrySet()) configureTile(world, entry.getKey(), entry.getValue().tileData());
            List<TilePilotSeat> seats = new ArrayList<>();
            List<TileShipAiCore> cores = new ArrayList<>();
            for (BlockPos position : plan.keySet()) {
                TileEntity tile = world.getTileEntity(position);
                if (tile instanceof TileMultiBlock && !((TileMultiBlock) tile).attemptCompleteStructure(world.getBlockState(position)))
                    throw new IllegalArgumentException("generated multiblock did not form at " + position);
                if (tile instanceof TilePilotSeat) seats.add((TilePilotSeat) tile);
                if (tile instanceof TileShipAiCore) cores.add((TileShipAiCore) tile);
            }
            if (description.driver == CraftArchetype.Driver.CORE) {
                if (cores.size() != 1 || !seats.isEmpty()) throw new IllegalArgumentException("core-driven craft needs one core and no pilot seat");
                cores.get(0).decisionBrain().configure(description.doctrine);
            } else {
                if (seats.size() != 1) throw new IllegalArgumentException("crewed craft needs one ordinary pilot seat");
                crew = new EntityCrewMember(world);
                NBTTagCompound body = new NBTTagCompound();
                crew.writeToNBT(body);
                body.merge(configuration(description.crewNbt));
                crew.readFromNBT(body);
                crew.setPosition(seats.get(0).getPos().getX() + 0.5, seats.get(0).getPos().getY() + 0.2, seats.get(0).getPos().getZ() + 0.5);
                crew.decisionBrain().configure(description.doctrine);
                if (!world.spawnEntity(crew) || !BlockPilotSeat.seatCrew(world, seats.get(0).getPos(), crew))
                    throw new IllegalArgumentException("the ordinary pilot seat refused its generated crew body");
            }
            AxisAlignedBB bounds = bounds(plan.keySet());
            VSIntegration.AssemblyRefusal refused = VSIntegration.builtTier2ShipRefusal(world, bounds);
            if (refused != null) throw new IllegalArgumentException("substrate refused generated craft: " + refused);
            UUID queued = ShipAssembly.build(world, bounds);
            if (queued == null) throw new IllegalArgumentException("generated craft was not queued for assembly");
            return queued;
        } catch (RuntimeException failure) {
            if (crew != null) {
                Entity mount = crew.getRidingEntity();
                crew.dismountRidingEntity();
                crew.setDead();
                if (mount != null) mount.setDead();
            }
            for (BlockPos position : placed) {
                TileEntity tile = world.getTileEntity(position);
                if (tile instanceof IInventory) ((IInventory) tile).clear();
            }
            for (int index = placed.size() - 1; index >= 0; index--) world.setBlockState(placed.get(index), Blocks.AIR.getDefaultState(), 2);
            throw failure;
        }
    }

    private static Module block(CraftArchetype.Part part, boolean exterior) {
        PlacedBlock controller = placement(part);
        return new Module(Collections.singletonMap(BlockPos.ORIGIN, controller), exterior ? Optional.of(facing(controller.state)) : Optional.empty());
    }

    private static Module blockOnFace(CraftArchetype.Part part, EnumFacing face) {
        return new Module(Collections.singletonMap(BlockPos.ORIGIN, placement(part)), Optional.of(face));
    }

    private static Module multiblock(WorldServer world, CraftArchetype.Part part, Materials materials, boolean exterior) {
        PlacedBlock controller = placement(part);
        TileEntity prototype = controller.state.getBlock().createTileEntity(world, controller.state);
        if (!(prototype instanceof TileMultiBlock)) throw new IllegalArgumentException("multiblock mount is not a native controller " + controller.state);
        prototype.setWorld(world);
        prototype.setPos(BlockPos.ORIGIN);
        Map<BlockPos, PlacedBlock> blocks = new LinkedHashMap<>();
        ((TileMultiBlock) prototype).constructionRequirements(controller.state).forEach((position, allowed) -> {
            if (position.equals(BlockPos.ORIGIN)) blocks.put(position, controller);
            else if (allowed.size() == 1 && allowed.get(0).getBlock() == Blocks.AIR)
                blocks.put(position, new PlacedBlock(Blocks.AIR.getDefaultState(), new NBTTagCompound()));
            else blocks.put(position, materials.take(allowed));
        });
        return new Module(blocks, exterior ? Optional.of(facing(controller.state)) : Optional.empty());
    }

    private static PlacedBlock placement(CraftArchetype.Part part) {
        IBlockState state = resolve(part.state);
        if (state.getBlock() == Blocks.AIR) throw new IllegalArgumentException("equipment and materials must be physical blocks");
        return new PlacedBlock(state, configuration(part.tileNbt));
    }

    private static NBTTagCompound configuration(String text) {
        NBTTagCompound tag;
        try { tag = JsonToNBT.getTagFromJson(text); }
        catch (NBTException malformed) { throw new IllegalArgumentException("invalid craft configuration SNBT", malformed); }
        for (String key : new String[]{"id", "x", "y", "z", "Pos", "Dimension", "UUID", "UUIDMost", "UUIDLeast", "Riding",
                "Passengers", "shipId", "driverStations", "commandWriters", "motionSlot", "decisionDoctrine", "decisionNotBefore", "decisionCount"}) {
            if (tag.hasKey(key)) throw new IllegalArgumentException("craft configuration cannot supply identity, placement or driver state: " + key);
        }
        return tag;
    }

    private static void configureTile(WorldServer world, BlockPos position, NBTTagCompound configuration) {
        if (configuration.hasNoTags()) return;
        TileEntity tile = world.getTileEntity(position);
        if (tile == null) throw new IllegalArgumentException("tile data supplied for a block with no tile at " + position);
        NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
        saved.merge(configuration);
        tile.readFromNBT(saved);
        tile.markDirty();
    }

    private static IBlockState resolve(CraftArchetype.BlockState described) {
        ResourceLocation id = new ResourceLocation(described.block);
        if (!ForgeRegistries.BLOCKS.containsKey(id)) throw new IllegalArgumentException("unknown craft block " + id);
        Block block = ForgeRegistries.BLOCKS.getValue(id);
        IBlockState state = block.getDefaultState();
        for (Map.Entry<String, String> property : described.properties.entrySet()) {
            IProperty<?> key = block.getBlockState().getProperty(property.getKey());
            if (key == null) throw new IllegalArgumentException("unknown property " + property.getKey() + " on " + id);
            state = property(state, key, property.getValue());
        }
        return state;
    }

    private static <T extends Comparable<T>> IBlockState property(IBlockState state, IProperty<T> key, String text) {
        com.google.common.base.Optional<T> value = key.parseValue(text);
        if (!value.isPresent()) throw new IllegalArgumentException("invalid property " + key.getName() + "=" + text);
        return state.withProperty(key, value.get());
    }

    private static EnumFacing facing(IBlockState state) {
        for (IProperty<?> property : state.getPropertyKeys()) if ("facing".equals(property.getName())) {
            Comparable<?> value = state.getValue(property);
            if (value instanceof EnumFacing) return (EnumFacing) value;
        }
        throw new IllegalArgumentException("surface mount needs an explicit facing block state");
    }

    private static AxisAlignedBB bounds(Set<BlockPos> positions) {
        BlockPos min = null, max = null;
        for (BlockPos position : positions) {
            min = min == null ? position : new BlockPos(Math.min(min.getX(), position.getX()), Math.min(min.getY(), position.getY()), Math.min(min.getZ(), position.getZ()));
            max = max == null ? position : new BlockPos(Math.max(max.getX(), position.getX()), Math.max(max.getY(), position.getY()), Math.max(max.getZ(), position.getZ()));
        }
        if (min == null) throw new IllegalArgumentException("empty craft geometry");
        return new AxisAlignedBB(min, max);
    }

    private static void requireConnected(Map<BlockPos, PlacedBlock> blocks) {
        Set<BlockPos> remaining = new HashSet<>();
        blocks.forEach((position, block) -> { if (block.state.getBlock() != Blocks.AIR) remaining.add(position); });
        if (remaining.isEmpty()) throw new IllegalArgumentException("craft contains only air");
        ArrayDeque<BlockPos> walk = new ArrayDeque<>();
        BlockPos first = remaining.iterator().next();
        remaining.remove(first);
        walk.add(first);
        while (!walk.isEmpty()) {
            BlockPos position = walk.removeFirst();
            for (EnumFacing face : EnumFacing.values()) {
                BlockPos adjacent = position.offset(face);
                if (remaining.remove(adjacent)) walk.addLast(adjacent);
            }
        }
        if (!remaining.isEmpty()) throw new IllegalArgumentException("generator left disconnected craft blocks");
    }

    private static Map<BlockPos, PlacedBlock> box(CraftArchetype description, List<Equipment> modules, PlacedBlock shell) {
        Map<BlockPos, PlacedBlock> blocks = new LinkedHashMap<>();
        int w = description.width, h = description.height, l = description.length, t = description.shellThickness;
        for (int y = 0; y < h; y++) for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            if (x < t || x >= w - t || y < t || y >= h - t || z < t || z >= l - t) blocks.put(new BlockPos(x, y, z), shell);
        }
        for (Equipment equipment : modules) {
            Module module = equipment.geometry;
            BlockPos chosen = null;
            AxisAlignedBB extent = bounds(module.blocks.keySet());
            search:
            for (int y = t; y < h - t; y++) for (int z = t; z < l - t; z++) for (int x = t; x < w - t; x++) {
                BlockPos anchor = module.exteriorFace.isPresent() ? surfaceAnchor(module.exteriorFace.get(), x, y, z, w, h, l)
                        : new BlockPos(x - extent.minX, y - extent.minY, z - extent.minZ);
                boolean fits = true;
                for (BlockPos local : module.blocks.keySet()) {
                    BlockPos point = anchor.add(local);
                    if (!module.exteriorFace.isPresent() && (point.getX() < t || point.getX() >= w - t || point.getY() < t
                            || point.getY() >= h - t || point.getZ() < t || point.getZ() >= l - t)) { fits = false; break; }
                    PlacedBlock existing = blocks.get(point);
                    if (existing != null && !(module.exteriorFace.isPresent() && existing == shell)) { fits = false; break; }
                }
                if (fits) { chosen = anchor; break search; }
            }
            if (chosen == null) throw new IllegalArgumentException("box generator could not place a declared module");
            BlockPos anchor = chosen;
            module.blocks.forEach((local, block) -> blocks.put(anchor.add(local), block));
        }
        return blocks;
    }

    private static BlockPos surfaceAnchor(EnumFacing face, int x, int y, int z, int width, int height, int length) {
        switch (face) {
            case DOWN: return new BlockPos(x, 0, z);
            case UP: return new BlockPos(x, height - 1, z);
            case NORTH: return new BlockPos(x, y, 0);
            case SOUTH: return new BlockPos(x, y, length - 1);
            case WEST: return new BlockPos(0, y, z);
            case EAST: return new BlockPos(width - 1, y, z);
            default: throw new AssertionError(face);
        }
    }
}
