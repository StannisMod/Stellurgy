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
 * VulpesPacket verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class VulpesPacketVerbs {
    private final TestProbeCommand probe;

    VulpesPacketVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * {@code /stellurgytest vulpes ...} — the vendored machine library, asked at the methods that decide.
     * <ul>
     *   <li>{@code chunk-drop <dim> <cx> <cz>} — unload one chunk and LEAVE it unloaded: it is queued and
     *       drained through the provider's own unload, which saves it and marks its tiles for removal;
     *       the tiles' {@code onChunkUnload} runs on the world's next tick ({@code World#updateEntities}),
     *       not inside this verb. {@code chunk cycle} reloads at once and queues every unwatched chunk
     *       of the world first; this touches the one chunk and nothing reloads it, so a later
     *       {@code chunk loaded} answers whether something else brought it back. Refuses a chunk a
     *       ticket holds, which Forge never drops; {@code dropped:false} means it was still in memory
     *       after the drain.</li>
     *   <li>{@code recipe-claim <dim> <x> <y> <z> <itemId> <perIngredient> <ingredients> <consume>} —
     *       hands the recipe machine whose controller stands there a recipe of {@code ingredients}
     *       identical item ingredients of {@code perIngredient} each, with no output and no fluid, and
     *       reports what {@code canProcessRecipe} answers; with {@code consume} true and a yes, it then
     *       starts it through {@code consumeItems}. The recipe is built here and registered nowhere — no
     *       shipped recipe repeats an item — so the verb does not see the machine's recipe list or its
     *       choice among them, only how it matches a recipe's ingredients to its input slots.</li>
     *   <li>{@code link <dim> <x1> <y1> <z1> <x2> <y2> <z2>} — a player binds the first block to the
     *       second with a fresh linker: two sneaking right-clicks, the first on {@code (x1,y1,z1)} and the
     *       second on {@code (x2,y2,z2)}, each entered at {@code PlayerInteractionManager#processRightClickBlock}
     *       — the call a player's click packet reaches on the server, which posts Forge's click event and
     *       then reaches the linker's own {@code onItemUse}. The clicker is Forge's own fake player of that
     *       world (no connection, so nothing is sent to him), sneaking because a machine block answers an
     *       unsneaking click by opening its screen and the linker is never asked. His main hand and his
     *       sneaking are put back afterwards. Reports each click's {@code EnumActionResult}
     *       ({@code first}, {@code second}) and whether the linker held a binding between them
     *       ({@code boundAfterFirst}) and after them ({@code boundAfterSecond}): what the two blocks then
     *       decided is read off the blocks, not off this reply.</li>
     * </ul>
     */
    void handleVulpes(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length >= 8 && "link".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            BlockPos first = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            BlockPos second = new BlockPos(ProbeShared.parseIntOr(args[5], 0), ProbeShared.parseIntOr(args[6], 0), ProbeShared.parseIntOr(args[7], 0));
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraftforge.common.util.FakePlayer clicker =
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world);
            net.minecraft.item.ItemStack heldBefore = clicker.getHeldItemMainhand();
            boolean sneakingBefore = clicker.isSneaking();
            net.minecraft.item.ItemStack linker = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.libvulpes.api.LibVulpesItems.itemLinker);
            String firstResult;
            String secondResult;
            boolean boundAfterFirst;
            boolean boundAfterSecond;
            try {
                clicker.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, linker);
                clicker.setSneaking(true);
                firstResult = clicker.interactionManager.processRightClickBlock(clicker, world, linker,
                        net.minecraft.util.EnumHand.MAIN_HAND, first, net.minecraft.util.EnumFacing.UP,
                        0.5f, 1.0f, 0.5f).name();
                boundAfterFirst = dev.stannismod.stellurgy.libvulpes.items.ItemLinker.isSet(linker);
                secondResult = clicker.interactionManager.processRightClickBlock(clicker, world, linker,
                        net.minecraft.util.EnumHand.MAIN_HAND, second, net.minecraft.util.EnumFacing.UP,
                        0.5f, 1.0f, 0.5f).name();
                boundAfterSecond = dev.stannismod.stellurgy.libvulpes.items.ItemLinker.isSet(linker);
            } finally {
                clicker.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, heldBefore);
                clicker.setSneaking(sneakingBefore);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"first\":\"" + firstResult + "\",\"second\":\"" + secondResult + "\""
                    + ",\"boundAfterFirst\":" + boundAfterFirst + ",\"boundAfterSecond\":" + boundAfterSecond
                    + ",\"player\":\"" + ProbeShared.escapeJson(clicker.getName()) + "\"}");
            return;
        }
        if (args.length >= 4 && "chunk-drop".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int cx = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            int cz = ProbeShared.parseIntOr(args[3], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            if (world.getPersistentChunks().containsKey(new net.minecraft.util.math.ChunkPos(cx, cz))) {
                ProbeShared.send(sender, "{\"error\":\"chunk is held by a ticket\",\"cx\":" + cx + ",\"cz\":" + cz + "}");
                return;
            }
            net.minecraft.world.gen.ChunkProviderServer provider = world.getChunkProvider();
            long key = net.minecraft.util.math.ChunkPos.asLong(cx, cz);
            // Read off the map, never getLoadedChunk: that call clears the unload flag it is asked
            // about, so the drain below would cancel its own request.
            net.minecraft.world.chunk.Chunk loaded = provider.id2ChunkMap.get(key);
            if (loaded == null) {
                ProbeShared.send(sender, "{\"ok\":true,\"wasLoaded\":false,\"dropped\":true}");
                return;
            }
            provider.queueUnload(loaded);
            for (int drain = 0; drain < 8 && provider.id2ChunkMap.containsKey(key); drain++) {
                provider.tick();
            }
            // The save is handed to the file IO thread, which takes a chunk off the pending map BEFORE it
            // has written it (AnvilChunkLoader#writeNextIO), while a load reads only that map and then the
            // region file (#loadChunk__Async). A read in that window finds neither and builds the chunk from
            // the file's older state, or generates it afresh. Waiting for the writes closes the window, so a
            // read after this verb meets what was saved. Measured 2026-10-26: a drill controller dropped and
            // read back at once came back as no tile at all under a parallel run, and was there unloaded.
            try {
                net.minecraft.world.storage.ThreadedFileIOBase.getThreadedIOInstance().waitForFinish();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                ProbeShared.send(sender, "{\"error\":\"interrupted while the chunk's save was being written\"}");
                return;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"wasLoaded\":true,\"dropped\":"
                    + !provider.id2ChunkMap.containsKey(key) + "}");
            return;
        }
        if (args.length >= 9 && "recipe-claim".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            String itemId = args[5];
            int perIngredient = ProbeShared.parseIntOr(args[6], 1);
            int ingredientCount = ProbeShared.parseIntOr(args[7], 1);
            boolean consume = Boolean.parseBoolean(args[8]);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine)) {
                ProbeShared.send(sender, "{\"error\":\"not a recipe machine\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item id\",\"id\":\"" + ProbeShared.escapeJson(itemId) + "\"}");
                return;
            }
            java.util.List<java.util.List<net.minecraft.item.ItemStack>> ingredients = new java.util.ArrayList<>();
            for (int i = 0; i < ingredientCount; i++) {
                ingredients.add(java.util.Collections.singletonList(
                        new net.minecraft.item.ItemStack(item, perIngredient)));
            }
            dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine.Recipe recipe =
                    new dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine.Recipe(
                            java.util.Collections.emptyList(), ingredients, 1, 1, null);
            dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine machine =
                    (dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine) tile;
            boolean canProcess = machine.canProcessRecipe(recipe);
            boolean consumed = false;
            if (consume && canProcess) {
                machine.consumeItems(recipe);
                consumed = true;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"canProcess\":" + canProcess + ",\"consumed\":" + consumed + "}");
            return;
        }
        // recipe-take <dim> <x> <y> <z> <consume> <itemId> <count> [<itemId> <count> ...] — as
        // recipe-claim, but each ingredient names its own item and count, in the order given: one
        // single-item ingredient per pair. Built here and registered nowhere; it sees how the
        // machine matches and takes a recipe's ingredients, not its recipe list.
        if (args.length >= 8 && args.length % 2 == 0 && "recipe-take".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
            boolean consume = Boolean.parseBoolean(args[5]);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine)) {
                ProbeShared.send(sender, "{\"error\":\"not a recipe machine\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            java.util.List<java.util.List<net.minecraft.item.ItemStack>> ingredients = new java.util.ArrayList<>();
            for (int i = 6; i < args.length; i += 2) {
                net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[i]));
                int count = ProbeShared.parseIntOr(args[i + 1], -1);
                if (item == null || count < 1) {
                    ProbeShared.send(sender, "{\"error\":\"bad ingredient\",\"id\":\"" + ProbeShared.escapeJson(args[i])
                            + "\",\"count\":\"" + ProbeShared.escapeJson(args[i + 1]) + "\"}");
                    return;
                }
                ingredients.add(java.util.Collections.singletonList(new net.minecraft.item.ItemStack(item, count)));
            }
            dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine.Recipe recipe =
                    new dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine.Recipe(
                            java.util.Collections.emptyList(), ingredients, 1, 1, null);
            dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine machine =
                    (dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine) tile;
            boolean canProcess = machine.canProcessRecipe(recipe);
            boolean consumed = false;
            if (consume && canProcess) {
                machine.consumeItems(recipe);
                consumed = true;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"canProcess\":" + canProcess + ",\"consumed\":" + consumed + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown vulpes subcommand — try chunk-drop <dim> <cx> <cz> | "
                + "recipe-claim <dim> <x> <y> <z> <itemId> <perIngredient> <ingredients> <consume> | "
                + "recipe-take <dim> <x> <y> <z> <consume> <itemId> <count> [<itemId> <count> ...]\"}");
    }

    // Client packets, handed to the server as their sender's -----------------------------------


    /**
     * {@code /stellurgytest packet ...} — hand the server a packet of the mod's channel as the sending
     * player's client would, and read back what judging it needs.
     *
     * <p><b>The sender</b> is the connected player when there is one, else the headless test player
     * ({@code player ensure-fake}). <b>The delivery</b> is the server half of the channel: the packet
     * class decodes the bytes ({@code read}) and runs {@code executeServer} for the sender, on the server
     * thread — what the channel's codec and its server handler do. It does not cover Netty's framing or
     * FML's dispatch by discriminator. A reply of {@code ok} says both returned; anything either threw
     * comes back as this command's {@code error}.</p>
     *
     * <p><b>The bytes are the client's</b>, so they are written here wherever the point is that a client
     * chooses them: a machine packet's address and payload, a held-item packet's header and payload. An
     * entity packet is encoded by the entity's own writer when the entity exists — its payload (a
     * rocket's blocks) is not something a test can spell — with the compound laid in as a client would;
     * an entity that is not there gets the bare header.</p>
     *
     * <ul>
     *   <li>{@code sender} — who would send: name, connected or headless, entity id, dimension, position;</li>
     *   <li>{@code machine <dim> <x> <y> <z> <packetId> [int ...]} — a machine packet for that address,
     *       each int a payload word;</li>
     *   <li>{@code entity <dim> <entityId> <packetId> [bool:<key>=<true|false> ...]} — an entity packet
     *       carrying those compound entries;</li>
     *   <li>{@code item <packetId> [dim=<n>] [int ...]} — a held-item packet naming the sender, in his
     *       own world unless {@code dim=} names another;</li>
     *   <li>{@code hold <itemId>} — a fresh stack of that item in the sender's main hand;</li>
     *   <li>{@code held <intKey>} — the sender's main-hand item and that int of its tag, or
     *       {@code present:false};</li>
     *   <li>{@code sees <entityId>} — whether the server's tracker sends that entity to the sender, and
     *       whether he rides it: the raw facts, not the channel's verdict on them;</li>
     *   <li>{@code ghosts <dim> <x1> <y1> <z1> <x2> <y2> <z2>} — the holo-projector ghost blocks in that
     *       box: how many, and where the first {@value #GHOSTS_LISTED} stand.</li>
     * </ul>
     */
    void handlePacket(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest packet sender|machine|entity|item|hold|held|sees|ghosts ...\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        if ("ghosts".equals(sub) && args.length >= 8) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            int x1 =ProbeShared.parseIntOr(args[2], 0), y1 = ProbeShared.parseIntOr(args[3], 0), z1 = ProbeShared.parseIntOr(args[4], 0);
            int x2 = ProbeShared.parseIntOr(args[5], 0), y2 = ProbeShared.parseIntOr(args[6], 0), z2 = ProbeShared.parseIntOr(args[7], 0);
            int count = 0;
            StringBuilder at = new StringBuilder();
            for (BlockPos pos : BlockPos.getAllInBox(new BlockPos(x1, y1, z1), new BlockPos(x2, y2, z2))) {
                if (world.getBlockState(pos).getBlock()
                        != dev.stannismod.stellurgy.libvulpes.api.LibVulpesBlocks.blockPhantom) {
                    continue;
                }
                if (count < GHOSTS_LISTED) {
                    at.append(count == 0 ? "" : ",").append('[').append(pos.getX()).append(',')
                            .append(pos.getY()).append(',').append(pos.getZ()).append(']');
                }
                count++;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"count\":" + count + ",\"at\":[" + at + "]}");
            return;
        }

        List<EntityPlayerMP> connected = server.getPlayerList().getPlayers();
        EntityPlayerMP from = connected.isEmpty() ? probe.fakePlayer : connected.get(0);
        if (from == null) {
            ProbeShared.send(sender, "{\"error\":\"no sender: no player is connected and there is no headless test"
                    + " player (player ensure-fake)\"}");
            return;
        }

        if ("sender".equals(sub)) {
            ProbeShared.send(sender, "{\"ok\":true,\"name\":\"" + ProbeShared.escapeJson(from.getName()) + "\""
                    + ",\"connected\":" + !connected.isEmpty()
                    + ",\"entityId\":" + from.getEntityId()
                    + ",\"dim\":" + from.world.provider.getDimension()
                    + ",\"x\":" + from.posX + ",\"y\":" + from.posY + ",\"z\":" + from.posZ + "}");
            return;
        }
        if ("machine".equals(sub) && args.length >= 6) {
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            for (int i = 1; i <= 4; i++) {
                wire.writeInt(ProbeShared.parseIntOr(args[i], 0));
            }
            wire.writeByte(ProbeShared.parseIntOr(args[5], 0));
            for (int i = 6; i < args.length; i++) {
                wire.writeInt(ProbeShared.parseIntOr(args[i], 0));
            }
            deliverPacket(sender, new dev.stannismod.stellurgy.libvulpes.network.PacketMachine(), wire, from, "");
            return;
        }
        if ("entity".equals(sub) && args.length >= 4) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int entityId = ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE);
            byte packetId = (byte) ProbeShared.parseIntOr(args[3], 0);
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            for (int i = 4; i < args.length; i++) {
                int eq = args[i].indexOf('=');
                if (!args[i].startsWith("bool:") || eq < 0) {
                    ProbeShared.send(sender, "{\"error\":\"a compound entry is bool:<key>=<true|false>\",\"got\":\""
                            + ProbeShared.escapeJson(args[i]) + "\"}");
                    return;
                }
                nbt.setBoolean(args[i].substring("bool:".length(), eq), Boolean.parseBoolean(args[i].substring(eq + 1)));
            }
            // Forge's lookup, which never loads a world: an unloaded dimension stays unloaded.
            WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dim);
            Entity target = world == null ? null : world.getEntityByID(entityId);
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            String encodedBy;
            if (target instanceof dev.stannismod.stellurgy.libvulpes.interfaces.INetworkEntity) {
                new dev.stannismod.stellurgy.libvulpes.network.PacketEntity(
                        (dev.stannismod.stellurgy.libvulpes.interfaces.INetworkEntity) target, packetId, nbt)
                        .write(wire);
                encodedBy = "entity";
            } else {
                net.minecraft.network.PacketBuffer header = new net.minecraft.network.PacketBuffer(wire);
                header.writeInt(dim);
                header.writeInt(entityId);
                header.writeByte(packetId);
                header.writeBoolean(!nbt.hasNoTags());
                if (!nbt.hasNoTags()) {
                    header.writeCompoundTag(nbt);
                }
                encodedBy = "header";
            }
            deliverPacket(sender, new dev.stannismod.stellurgy.libvulpes.network.PacketEntity(), wire, from,
                    ",\"worldLoaded\":" + (world != null) + ",\"encodedBy\":\"" + encodedBy + "\"");
            return;
        }
        if ("item".equals(sub) && args.length >= 2) {
            byte packetId = (byte) ProbeShared.parseIntOr(args[1], 0);
            int dim = from.world.provider.getDimension();
            List<Integer> words = new java.util.ArrayList<>();
            for (int i = 2; i < args.length; i++) {
                if (args[i].startsWith("dim=")) {
                    dim = ProbeShared.parseIntOr(args[i].substring("dim=".length()), Integer.MIN_VALUE);
                } else {
                    words.add(ProbeShared.parseIntOr(args[i], 0));
                }
            }
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            wire.writeInt(dim);
            wire.writeInt(from.getEntityId());
            wire.writeByte(packetId);
            wire.writeBoolean(false);
            for (int word : words) {
                wire.writeInt(word);
            }
            deliverPacket(sender, new dev.stannismod.stellurgy.libvulpes.network.PacketItemModifcation(), wire, from,
                    ",\"worldLoaded\":" + (net.minecraftforge.common.DimensionManager.getWorld(dim) != null));
            return;
        }
        if ("hold".equals(sub) && args.length >= 2) {
            net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[1]));
            if (item == null || item == net.minecraft.init.Items.AIR) {
                ProbeShared.send(sender, "{\"error\":\"unknown item\",\"id\":\"" + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            from.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, new net.minecraft.item.ItemStack(item));
            ProbeShared.send(sender, "{\"ok\":true,\"item\":\"" + ProbeShared.escapeJson(String.valueOf(item.getRegistryName())) + "\"}");
            return;
        }
        if ("held".equals(sub) && args.length >= 2) {
            net.minecraft.item.ItemStack held = from.getHeldItemMainhand();
            String key = args[1];
            boolean present = held.hasTagCompound()
                    && held.getTagCompound().hasKey(key, net.minecraftforge.common.util.Constants.NBT.TAG_INT);
            ProbeShared.send(sender, "{\"ok\":true,\"item\":\""
                    + ProbeShared.escapeJson(held.isEmpty() ? "" : String.valueOf(held.getItem().getRegistryName())) + "\""
                    + ",\"key\":\"" + ProbeShared.escapeJson(key) + "\",\"present\":" + present
                    + (present ? ",\"value\":" + held.getTagCompound().getInteger(key) : "") + "}");
            return;
        }
        if ("sees".equals(sub) && args.length >= 2) {
            Entity target = from.world.getEntityByID(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"no such entity in the sender's world\",\"entityId\":\""
                        + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            boolean tracked = from.world instanceof WorldServer
                    && ((WorldServer) from.world).getEntityTracker().getTrackingPlayers(target).contains(from);
            ProbeShared.send(sender, "{\"ok\":true,\"tracked\":" + tracked
                    + ",\"riding\":" + target.isRidingOrBeingRiddenBy(from) + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown packet subcommand\",\"sub\":\"" + ProbeShared.escapeJson(sub) + "\"}");
    }


    /** How many ghost positions {@code packet ghosts} lists; the count is always whole. */
    private static final int GHOSTS_LISTED = 64;


    /** Decode {@code wire} as {@code packet} and execute it for {@code from}, as the channel does. */
    private static void deliverPacket(ICommandSender sender, dev.stannismod.stellurgy.libvulpes.network.BasePacket packet,
                                      io.netty.buffer.ByteBuf wire, EntityPlayerMP from, String extra) {
        int bytes = wire.readableBytes();
        packet.read(wire);
        packet.executeServer(from);
        ProbeShared.send(sender, "{\"ok\":true,\"packet\":\"" + packet.getClass().getSimpleName() + "\""
                + ",\"bytes\":" + bytes
                + ",\"sender\":\"" + ProbeShared.escapeJson(from.getName()) + "\""
                + ",\"senderDim\":" + from.world.provider.getDimension()
                + extra + "}");
    }

    // Client packets with a client's own payload, and the screens they come from -----------------


    /**
     * {@code /stellurgytest client ...} — what judging a client's packet by the SCREEN he has open, and by
     * the VALUES in it, needs: a screen for the sender, a payload whose every byte is the client's, and
     * reads of what the addressee kept. The sender is the one {@code packet} uses — the connected player
     * when there is one, else the headless test player — and delivery is the server half of the channel,
     * as there: decoded by the packet class and executed for him on the server thread.
     *
     * <ul>
     *   <li>{@code screen <guiId> <dim> <x> <y> <z>} — give the sender the server half of that GUI, built
     *       by the mod's own GUI handler for him (what {@code openGui} builds), as his open container. No
     *       packet goes to any client: the headless player has none, and the server half is what a
     *       server check reads. Replies the container's class.</li>
     *   <li>{@code close-screen} — the sender closes whatever he has open.</li>
     *   <li>{@code machine <dim> <x> <y> <z> <packetId> [word ...]} — a machine packet whose payload is
     *       exactly the words given;</li>
     *   <li>{@code entity <dim> <entityId> <packetId> [word ...]} — an entity packet with no compound and
     *       exactly the words given as its payload;</li>
     *   <li>a word is {@code byte:<n>}, {@code short:<n>}, {@code int:<n>}, {@code bool:<b>} or
     *       {@code double:<d>}, written in order, big-endian, as a {@code ByteBuf} writes it;</li>
     *   <li>{@code slider <dim> <x> <y> <z> <id>} — a slider machine's progress on that slider, and its
     *       total;</li>
     *   <li>{@code tile-byte <dim> <x> <y> <z> <key>} — the byte the tile's own {@code writeToNBT} writes
     *       under that key, or {@code present:false};</li>
     *   <li>{@code entity-state <dim> <entityId> <packetId>} — what the entity's own writer puts in that
     *       packet, read back by its own reader: the compound entries as numbers;</li>
     *   <li>{@code machine-state <dim> <x> <y> <z> <packetId>} — the same, for a machine;</li>
     *   <li>{@code space-dim} — the dimension id stations live in, from the config in force;</li>
     *   <li>{@code vs-index <dim> load|unload <uuid>} — send the connected player one ship-index packet
     *       addressed to {@code dim}, telling him to load or unload that ship and nothing else — what
     *       the server's ship loading sends, with the address the test chooses;</li>
     *   <li>{@code affs radius <x> <y> <z> <radius>}, {@code affs bias <x> <y> <z> <bias>},
     *       {@code affs open <guiId> <x> <y> <z>} — the force-field channel's three client packets,
     *       encoded and decoded by their own classes and handed to their handlers for the sender, in his
     *       own world. The headless player has no connection, so for the handler's one call he is given
     *       one that goes nowhere, and it is taken away again.</li>
     * </ul>
     */
    void handleClientPackets(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 0) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest client screen|close-screen|machine|entity|slider"
                    + "|tile-byte|entity-state|machine-state|space-dim|affs ...\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        if ("slider".equals(sub) && args.length >= 6) {
            TileEntity tile = ProbeShared.tileAt(server, args, 1);
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.inventory.modules.ISliderBar)) {
                ProbeShared.send(sender, "{\"error\":\"no slider machine there\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.libvulpes.inventory.modules.ISliderBar slider =
                    (dev.stannismod.stellurgy.libvulpes.inventory.modules.ISliderBar) tile;
            int id = ProbeShared.parseIntOr(args[5], 0);
            ProbeShared.send(sender, "{\"ok\":true,\"progress\":" + slider.getProgress(id)
                    + ",\"total\":" + slider.getTotalProgress(id) + "}");
            return;
        }
        if ("tile-byte".equals(sub) && args.length >= 6) {
            TileEntity tile = ProbeShared.tileAt(server, args, 1);
            if (tile == null) {
                ProbeShared.send(sender, "{\"error\":\"no tile there\"}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound written = tile.writeToNBT(new net.minecraft.nbt.NBTTagCompound());
            boolean present = written.hasKey(args[5], net.minecraftforge.common.util.Constants.NBT.TAG_BYTE);
            ProbeShared.send(sender, "{\"ok\":true,\"present\":" + present
                    + (present ? ",\"value\":" + written.getByte(args[5]) : "") + "}");
            return;
        }
        if ("entity-state".equals(sub) && args.length >= 4) {
            WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            Entity entity = world == null ? null : world.getEntityByID(ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE));
            if (!(entity instanceof dev.stannismod.stellurgy.libvulpes.interfaces.INetworkEntity)) {
                ProbeShared.send(sender, "{\"error\":\"no network entity there\"}");
                return;
            }
            dev.stannismod.stellurgy.libvulpes.interfaces.INetworkEntity networked =
                    (dev.stannismod.stellurgy.libvulpes.interfaces.INetworkEntity) entity;
            byte packetId = (byte) ProbeShared.parseIntOr(args[3], 0);
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            networked.writeDataToNetwork(wire, packetId);
            net.minecraft.nbt.NBTTagCompound read = new net.minecraft.nbt.NBTTagCompound();
            networked.readDataFromNetwork(wire, packetId, read);
            ProbeShared.send(sender, "{\"ok\":true,\"read\":{" + numbersOf(read) + "}}");
            return;
        }
        if ("machine-state".equals(sub) && args.length >= 6) {
            TileEntity tile = ProbeShared.tileAt(server, args, 1);
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.util.INetworkMachine)) {
                ProbeShared.send(sender, "{\"error\":\"no network machine there\"}");
                return;
            }
            dev.stannismod.stellurgy.libvulpes.util.INetworkMachine machine =
                    (dev.stannismod.stellurgy.libvulpes.util.INetworkMachine) tile;
            byte packetId = (byte) ProbeShared.parseIntOr(args[5], 0);
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            machine.writeDataToNetwork(wire, packetId);
            net.minecraft.nbt.NBTTagCompound read = new net.minecraft.nbt.NBTTagCompound();
            machine.readDataFromNetwork(wire, packetId, read);
            ProbeShared.send(sender, "{\"ok\":true,\"read\":{" + numbersOf(read) + "}}");
            return;
        }
        if ("space-dim".equals(sub)) {
            ProbeShared.send(sender, "{\"ok\":true,\"spaceDimId\":"
                    + dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig().spaceDimId + "}");
            return;
        }

        List<EntityPlayerMP> connected = server.getPlayerList().getPlayers();
        EntityPlayerMP from = connected.isEmpty() ? probe.fakePlayer : connected.get(0);
        if (from == null) {
            ProbeShared.send(sender, "{\"error\":\"no sender: no player is connected and there is no headless test"
                    + " player (player ensure-fake)\"}");
            return;
        }
        if ("rocket-tile-screen".equals(sub) && args.length >= 5) {
            WorldServer world = server.getWorld(Integer.parseInt(args[1]));
            BlockPos source = new BlockPos(Integer.parseInt(args[2]), Integer.parseInt(args[3]),
                    Integer.parseInt(args[4]));
            if (world == null || world.getTileEntity(source) == null) {
                ProbeShared.send(sender, "{\"error\":\"no source tile\"}");
                return;
            }
            dev.stannismod.stellurgy.util.StorageChunk storage =
                    dev.stannismod.stellurgy.util.StorageChunk.copyWorldBB(world,
                            new net.minecraft.util.math.AxisAlignedBB(source, source));
            dev.stannismod.stellurgy.entity.EntityRocket rocket =
                    new dev.stannismod.stellurgy.entity.EntityRocket(world, storage,
                            new dev.stannismod.stellurgy.api.StatsRocket(),
                            source.getX() + 0.5D, source.getY(), source.getZ() + 0.5D);
            if (!world.spawnEntity(rocket)) {
                ProbeShared.send(sender, "{\"error\":\"rocket spawn refused\"}");
                return;
            }
            TileEntity tile = storage.getTileEntity(BlockPos.ORIGIN);
            if (!(tile instanceof dev.stannismod.stellurgy.libvulpes.inventory.modules.IModularInventory)
                    && !(tile instanceof net.minecraft.inventory.IInventory)) {
                rocket.setDead();
                ProbeShared.send(sender, "{\"error\":\"source has no inventory screen\"}");
                return;
            }
            net.minecraft.inventory.Container screen = tile instanceof dev.stannismod.stellurgy.libvulpes.inventory.modules.IModularInventory
                    ? net.minecraftforge.fml.common.network.NetworkRegistry.INSTANCE
                    .getRemoteGuiContainer(net.minecraftforge.fml.common.FMLCommonHandler.instance()
                            .findContainerFor(Stellurgy.instance), from, 0, storage.world, 0, 0, 0)
                    : new net.minecraft.inventory.ContainerChest(from.inventory,
                            (net.minecraft.inventory.IInventory) tile, from);
            if (screen == null) {
                rocket.setDead();
                ProbeShared.send(sender, "{\"error\":\"no storage screen\"}");
                return;
            }
            from.openContainer = screen;
            Stellurgy.serverState().rocketInventory.rememberTileScreen(from, rocket, tile);
            ProbeShared.send(sender, "{\"ok\":true,\"rocket\":" + rocket.getEntityId() + "}");
            return;
        }
        if ("screen".equals(sub) && args.length >= 6) {
            int guiId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
                return;
            }
            net.minecraft.inventory.Container screen = net.minecraftforge.fml.common.network.NetworkRegistry.INSTANCE
                    .getRemoteGuiContainer(net.minecraftforge.fml.common.FMLCommonHandler.instance()
                                    .findContainerFor(Stellurgy.instance), from, guiId, world,
                            ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0), ProbeShared.parseIntOr(args[5], 0));
            if (screen == null) {
                ProbeShared.send(sender, "{\"error\":\"the GUI handler built no screen for that\",\"guiId\":" + guiId + "}");
                return;
            }
            from.openContainer = screen;
            ProbeShared.send(sender, "{\"ok\":true,\"container\":\"" + screen.getClass().getSimpleName() + "\"}");
            return;
        }
        if ("check-screen".equals(sub)) {
            boolean allowed = dev.stannismod.stellurgy.util.RocketInventoryHelper
                    .shouldAllowContainerInteract(from.openContainer, from);
            ProbeShared.send(sender, "{\"ok\":true,\"allowed\":" + allowed + "}");
            return;
        }
        if ("close-screen".equals(sub)) {
            from.closeContainer();
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if ("cursor".equals(sub) && args.length >= 3) {
            // The stack the sender holds on his cursor in the open screen — what a click carries.
            net.minecraft.item.Item item = net.minecraft.item.Item.getByNameOrId(args[1]);
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"no such item\",\"item\":\"" + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            int count = ProbeShared.parseIntOr(args[2], 1);
            int meta = args.length >= 4 ? ProbeShared.parseIntOr(args[3], 0) : 0;
            from.inventory.setItemStack(new net.minecraft.item.ItemStack(item, count, meta));
            ProbeShared.send(sender, "{\"ok\":true," + stackFields("cursor", from.inventory.getItemStack()) + "}");
            return;
        }
        if ("click".equals(sub) && args.length >= 4) {
            // One click on a slot of the open screen, as NetHandlerPlayServer#processClickWindow hands
            // it to the container: the container's own slotClick decides what moves.
            net.minecraft.inventory.ClickType type;
            try {
                type = net.minecraft.inventory.ClickType.valueOf(args[3].toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException notAType) {
                ProbeShared.send(sender, "{\"error\":\"a click type is one of ClickType's names\",\"got\":\""
                        + ProbeShared.escapeJson(args[3]) + "\"}");
                return;
            }
            int slot = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            if (slot < 0 || slot >= from.openContainer.inventorySlots.size()) {
                ProbeShared.send(sender, "{\"error\":\"no such slot in the open screen\",\"slot\":" + slot
                        + ",\"slots\":" + from.openContainer.inventorySlots.size() + "}");
                return;
            }
            from.openContainer.slotClick(slot, ProbeShared.parseIntOr(args[2], 0), type, from);
            ProbeShared.send(sender, "{\"ok\":true}");
            return;
        }
        if ("slots".equals(sub)) {
            // The open screen as the sender sees it: his cursor, and every slot's index in its own
            // inventory and the stack it shows — read in one call, so they describe one moment.
            StringBuilder slots = new StringBuilder();
            for (net.minecraft.inventory.Slot slot : from.openContainer.inventorySlots) {
                slots.append(slots.length() == 0 ? "" : ",").append("{\"slot\":").append(slot.slotNumber)
                        .append(",\"index\":").append(slot.getSlotIndex())
                        .append(",\"inventory\":\"").append(ProbeShared.escapeJson(slot.inventory.getClass().getSimpleName()))
                        .append("\",").append(stackFields("stack", slot.getStack())).append('}');
            }
            ProbeShared.send(sender, "{\"ok\":true,\"container\":\"" + ProbeShared.escapeJson(from.openContainer.getClass().getSimpleName())
                    + "\"," + stackFields("cursor", from.inventory.getItemStack())
                    + ",\"slots\":[" + slots + "]}");
            return;
        }
        if ("can-interact".equals(sub)) {
            // The open screen's own answer to "would you still serve this player": the container's
            // canInteractWith, read without touching a slot, so a reach gate is observable.
            ProbeShared.send(sender, "{\"ok\":true,\"canInteract\":" + from.openContainer.canInteractWith(from)
                    + ",\"container\":\"" + ProbeShared.escapeJson(from.openContainer.getClass().getSimpleName()) + "\"}");
            return;
        }
        if ("accept-info".equals(sub) && args.length >= 3) {
            if (!(from.openContainer instanceof dev.stannismod.stellurgy.inventory.ContainerNavigationComputer)) {
                ProbeShared.send(sender, "{\"ok\":false,\"error\":\"open container is not ContainerNavigationComputer\"}");
                return;
            }
            dev.stannismod.stellurgy.inventory.ContainerNavigationComputer console =
                    (dev.stannismod.stellurgy.inventory.ContainerNavigationComputer) from.openContainer;
            java.util.Map<dev.stannismod.stellurgy.universe.PlanetInfoField, String> delivered =
                    new java.util.LinkedHashMap<>();
            delivered.put(dev.stannismod.stellurgy.universe.PlanetInfoField.ATMOSPHERE_DENSITY, "95");
            if (!"-".equals(args[2])) {
                delivered.put(dev.stannismod.stellurgy.universe.PlanetInfoField.COORDINATE, args[2]);
            }
            console.selectForInspection(ProbeShared.parseIntOr(args[1], -1));
            console.acceptBodyInfo(dev.stannismod.stellurgy.universe.InfoTier
                    .valueOf(args.length >= 4 ? args[3] : "TELESCOPE"), delivered);
            if (args.length >= 5 && "mutate".equalsIgnoreCase(args[4])) {
                // After the container has answered: whatever it stored must no longer track this map.
                delivered.put(dev.stannismod.stellurgy.universe.PlanetInfoField.ATMOSPHERE_DENSITY, "999");
                delivered.put(dev.stannismod.stellurgy.universe.PlanetInfoField.COORDINATE, "mutated");
            }
            java.util.Map<dev.stannismod.stellurgy.universe.PlanetInfoField, String> stored =
                    console.getInspectedFields();
            String pressure = stored == null ? null
                    : stored.get(dev.stannismod.stellurgy.universe.PlanetInfoField.ATMOSPHERE_DENSITY);
            String coord = stored == null ? null
                    : stored.get(dev.stannismod.stellurgy.universe.PlanetInfoField.COORDINATE);
            String tier = console.getInspectedTier() == null ? null : console.getInspectedTier().name();
            ProbeShared.send(sender, "{\"ok\":true,\"fieldsNull\":" + (stored == null)
                    + ",\"pressure\":" + (pressure == null ? "null" : "\"" + ProbeShared.escapeJson(pressure) + "\"")
                    + ",\"coord\":" + (coord == null ? "null" : "\"" + ProbeShared.escapeJson(coord) + "\"")
                    + ",\"tier\":" + (tier == null ? "null" : "\"" + ProbeShared.escapeJson(tier) + "\"") + "}");
            return;
        }
        if ("vs-index".equals(sub) && args.length >= 4) {
            if (connected.isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"a ship index goes to a connected player, and none is\"}");
                return;
            }
            java.util.UUID ship;
            try {
                ship = java.util.UUID.fromString(args[3]);
            } catch (IllegalArgumentException notAUuid) {
                ProbeShared.send(sender, "{\"error\":\"not a ship uuid\",\"got\":\"" + ProbeShared.escapeJson(args[3]) + "\"}");
                return;
            }
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            boolean load = "load".equalsIgnoreCase(args[2]);
            if (!load && !"unload".equalsIgnoreCase(args[2])) {
                ProbeShared.send(sender, "{\"error\":\"vs-index <dim> load|unload <uuid>\"}");
                return;
            }
            dev.stannismod.stellurgy.integration.vs.VSIntegration.sendShipIndexEntry(from, dim, ship, load);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"to\":\"" + ProbeShared.escapeJson(from.getName()) + "\"}");
            return;
        }
        if ("machine".equals(sub) && args.length >= 6) {
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            for (int i = 1; i <= 4; i++) {
                wire.writeInt(ProbeShared.parseIntOr(args[i], 0));
            }
            wire.writeByte(ProbeShared.parseIntOr(args[5], 0));
            String bad = writeWords(wire, args, 6);
            if (bad != null) {
                ProbeShared.send(sender, "{\"error\":\"a payload word is byte:|short:|int:|bool:|double:\",\"got\":\""
                        + ProbeShared.escapeJson(bad) + "\"}");
                return;
            }
            deliverPacket(sender, new dev.stannismod.stellurgy.libvulpes.network.PacketMachine(), wire, from, "");
            return;
        }
        if ("entity".equals(sub) && args.length >= 4) {
            io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
            wire.writeInt(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            wire.writeInt(ProbeShared.parseIntOr(args[2], Integer.MIN_VALUE));
            wire.writeByte(ProbeShared.parseIntOr(args[3], 0));
            wire.writeBoolean(false);
            String bad = writeWords(wire, args, 4);
            if (bad != null) {
                ProbeShared.send(sender, "{\"error\":\"a payload word is byte:|short:|int:|bool:|double:\",\"got\":\""
                        + ProbeShared.escapeJson(bad) + "\"}");
                return;
            }
            deliverPacket(sender, new dev.stannismod.stellurgy.libvulpes.network.PacketEntity(), wire, from, "");
            return;
        }
        if ("affs".equals(sub) && args.length >= 6) {
            String kind = args[1].toLowerCase(java.util.Locale.ROOT);
            net.minecraftforge.fml.common.network.simpleimpl.IMessage sent;
            if ("radius".equals(kind)) {
                sent = new dev.stannismod.stellurgy.affs.network.PacketSetFieldRadius(
                        new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)),
                        ProbeShared.parseIntOr(args[5], 0));
            } else if ("bias".equals(kind)) {
                sent = dev.stannismod.stellurgy.affs.network.PacketSetShieldResistanceBias.forConsole(
                        new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0)),
                        ProbeShared.parseDoubleOr(args[5], 0));
            } else if ("open".equals(kind) && args.length >= 6) {
                sent = dev.stannismod.stellurgy.affs.network.PacketOpenGui.forBlock(ProbeShared.parseIntOr(args[2], 0),
                        new BlockPos(ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0), ProbeShared.parseIntOr(args[5], 0)));
            } else {
                ProbeShared.send(sender, "{\"error\":\"affs radius|bias|open ...\"}");
                return;
            }
            deliverAffs(server, sender, sent, from);
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown client subcommand\",\"sub\":\"" + ProbeShared.escapeJson(sub) + "\"}");
    }


    /** A stack as two JSON members, {@code <name>Item} (registry name, "" when empty) and {@code <name>Count}. */
    private static String stackFields(String name, net.minecraft.item.ItemStack stack) {
        String item = stack.isEmpty() || stack.getItem().getRegistryName() == null ? ""
                : stack.getItem().getRegistryName().toString();
        return "\"" + name + "Item\":\"" + ProbeShared.escapeJson(item) + "\",\"" + name + "Count\":"
                + (stack.isEmpty() ? 0 : stack.getCount());
    }


    /** A compound's number entries as JSON members, each by its key; other entries are left out. */
    private static String numbersOf(net.minecraft.nbt.NBTTagCompound read) {
        StringBuilder entries = new StringBuilder();
        for (String key : read.getKeySet()) {
            net.minecraft.nbt.NBTBase tag = read.getTag(key);
            if (tag instanceof net.minecraft.nbt.NBTPrimitive) {
                entries.append(entries.length() == 0 ? "" : ",").append('"').append(ProbeShared.escapeJson(key))
                        .append("\":").append(((net.minecraft.nbt.NBTPrimitive) tag).getDouble());
            }
        }
        return entries.toString();
    }


    /** Write {@code args[from..]} as typed payload words; answers the first word it cannot, or null. */
    private static String writeWords(io.netty.buffer.ByteBuf wire, String[] args, int from) {
        for (int i = from; i < args.length; i++) {
            int colon = args[i].indexOf(':');
            String type = colon < 0 ? "" : args[i].substring(0, colon);
            String value = colon < 0 ? "" : args[i].substring(colon + 1);
            if ("byte".equals(type)) {
                wire.writeByte(ProbeShared.parseIntOr(value, 0));
            } else if ("short".equals(type)) {
                wire.writeShort(ProbeShared.parseIntOr(value, 0));
            } else if ("int".equals(type)) {
                wire.writeInt(ProbeShared.parseIntOr(value, 0));
            } else if ("bool".equals(type)) {
                wire.writeBoolean(Boolean.parseBoolean(value));
            } else if ("double".equals(type)) {
                wire.writeDouble(ProbeShared.parseDoubleOr(value, 0));
            } else {
                return args[i];
            }
        }
        return null;
    }


    /**
     * Encode {@code message} with its own writer, decode a fresh one with its own reader, and hand that
     * to the channel's handler for {@code from} on this, the server, thread — where the handler's
     * scheduled task runs at once.
     */
    private static void deliverAffs(MinecraftServer server, ICommandSender sender,
                                    net.minecraftforge.fml.common.network.simpleimpl.IMessage message,
                                    EntityPlayerMP from) {
        io.netty.buffer.ByteBuf wire = io.netty.buffer.Unpooled.buffer();
        message.toBytes(wire);
        net.minecraft.network.NetHandlerPlayServer had = from.connection;
        try {
            net.minecraft.network.NetHandlerPlayServer handler = had != null ? had
                    : new net.minecraft.network.NetHandlerPlayServer(server,
                            new net.minecraft.network.NetworkManager(net.minecraft.network.EnumPacketDirection.SERVERBOUND),
                            from);
            // The context FML builds for a server handler; its constructor is FML's alone.
            java.lang.reflect.Constructor<net.minecraftforge.fml.common.network.simpleimpl.MessageContext> made =
                    net.minecraftforge.fml.common.network.simpleimpl.MessageContext.class.getDeclaredConstructor(
                            net.minecraft.network.INetHandler.class, net.minecraftforge.fml.relauncher.Side.class);
            made.setAccessible(true);
            net.minecraftforge.fml.common.network.simpleimpl.MessageContext ctx =
                    made.newInstance(handler, net.minecraftforge.fml.relauncher.Side.SERVER);
            if (message instanceof dev.stannismod.stellurgy.affs.network.PacketSetFieldRadius) {
                dev.stannismod.stellurgy.affs.network.PacketSetFieldRadius read =
                        new dev.stannismod.stellurgy.affs.network.PacketSetFieldRadius();
                read.fromBytes(wire);
                new dev.stannismod.stellurgy.affs.network.PacketSetFieldRadius.Handler().onMessage(read, ctx);
            } else if (message instanceof dev.stannismod.stellurgy.affs.network.PacketSetShieldResistanceBias) {
                dev.stannismod.stellurgy.affs.network.PacketSetShieldResistanceBias read =
                        new dev.stannismod.stellurgy.affs.network.PacketSetShieldResistanceBias();
                read.fromBytes(wire);
                new dev.stannismod.stellurgy.affs.network.PacketSetShieldResistanceBias.Handler().onMessage(read, ctx);
            } else {
                dev.stannismod.stellurgy.affs.network.PacketOpenGui read =
                        new dev.stannismod.stellurgy.affs.network.PacketOpenGui();
                read.fromBytes(wire);
                new dev.stannismod.stellurgy.affs.network.PacketOpenGui.Handler().onMessage(read, ctx);
            }
        } catch (ReflectiveOperationException noContext) {
            ProbeShared.send(sender, "{\"error\":\"could not build the handler's context: "
                    + ProbeShared.escapeJson(String.valueOf(noContext)) + "\"}");
            return;
        } finally {
            from.connection = had;
        }
        ProbeShared.send(sender, "{\"ok\":true,\"packet\":\"" + message.getClass().getSimpleName() + "\""
                + ",\"sender\":\"" + ProbeShared.escapeJson(from.getName()) + "\""
                + ",\"senderDim\":" + from.world.provider.getDimension() + "}");
    }
}