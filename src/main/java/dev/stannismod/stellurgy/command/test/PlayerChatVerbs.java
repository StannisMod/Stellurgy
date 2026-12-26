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
 * PlayerChat verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class PlayerChatVerbs {
    private final TestProbeCommand probe;

    PlayerChatVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * Player-state probe. Used by the testClient e2e pin for
     * the {@code MixinEntityPlayer(MP)InventoryAccess} {@code @Redirect}:
     * a real-player GUI session can only exercise the rocket-inventory
     * bypass when {@link dev.stannismod.stellurgy.util.RocketInventoryHelper}
     * has the player in its bypass set — but the helper's public mutators
     * are normally driven by Stellurgy's own rocket-mount lifecycle. This probe
     * exposes them directly so the e2e test can toggle the bypass and
     * assert the open container GUI survives a distance-driven close
     * cycle that would otherwise fire from {@code EntityPlayerMP.onUpdate}.
     *
     * <p>Subcommands:</p>
     * <ul>
     *   <li>{@code /stellurgytest player inv-bypass add} — add the first
     *       connected player to the bypass set.</li>
     *   <li>{@code /stellurgytest player inv-bypass remove} — remove them.</li>
     *   <li>{@code /stellurgytest player inv-bypass status} — report whether
     *       the first connected player is in the bypass set.</li>
     *   <li>{@code /stellurgytest player open-container} — report whether the
     *       first connected player currently has an open container
     *       (i.e. {@code openContainer != inventoryContainer}).</li>
     * </ul>
     */
    void handlePlayer(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 1) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest player inv-bypass <add|remove|status> | open-container\"}");
            return;
        }
        String sub = args[0].toLowerCase(java.util.Locale.ROOT);
        if ("ensure-fake".equals(sub) && args.length >= 5) {
            // /stellurgytest player ensure-fake <dim> <x> <y> <z>
            //
            // Headless-server-tier player: creates (or moves) a persistent
            // FakePlayer so player-shaped probes work without a connected
            // client. Cross-dim moves fire PlayerChangedDimensionEvent —
            // the same FML event Forge's transfer path fires last — so
            // per-player dim-change handlers run their production path.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            double x = Double.parseDouble(args[2]);
            double y = Double.parseDouble(args[3]);
            double z = Double.parseDouble(args[4]);
            net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
            if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
                net.minecraftforge.common.DimensionManager.initDimension(dim);
            }
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            // Deliberately NOT world.spawnEntity()'d by default: a connectionless
            // EntityPlayerMP in the EntityTracker NPEs in
            // EntityTrackerEntry.sendToTrackingAndSelf (it sends metadata to
            // ITSELF through player.connection). The probes only need the
            // player object to carry a world + position; per-tick events come
            // from `tick-living` and the dim-change event is fired here. The
            // one spawn path is the `in-world` flag below, and it implies
            // `connected` for exactly this reason: the tracker's self-send
            // needs a connection to go through.
            // The world he was spawned into BEFORE this call, so the in-world
            // lifecycle below retracts him from there and nowhere else.
            World previousWorld = probe.fakePlayer == null ? null : probe.fakePlayer.world;
            boolean wasInWorld = previousWorld != null
                    && previousWorld.playerEntities.contains(probe.fakePlayer);
            int fromDim = Integer.MIN_VALUE;
            if (probe.fakePlayer == null) {
                probe.fakePlayer = new net.minecraft.entity.player.EntityPlayerMP(server, world,
                        new com.mojang.authlib.GameProfile(
                                java.util.UUID.nameUUIDFromBytes("StellurgyTestFakePlayer".getBytes()),
                                "StellurgyTestFakePlayer"),
                        new net.minecraft.server.management.PlayerInteractionManager(world));
                // Invulnerable like a FakePlayer: damage paths (vacuum
                // suffocation etc.) end in connection.sendPacket -> NPE on a
                // connectionless player and crash the server tick loop.
                probe.fakePlayer.capabilities.disableDamage = true;
                probe.fakePlayer.setLocationAndAngles(x, y, z, 0, 0);
            } else {
                fromDim = probe.fakePlayer.world.provider.getDimension();
                probe.fakePlayer.setWorld(world);
                probe.fakePlayer.dimension = dim;
                probe.fakePlayer.setLocationAndAngles(x, y, z, 0, 0);
                probe.fakePlayer.setPosition(x, y, z);
                if (fromDim != dim) {
                    net.minecraftforge.fml.common.FMLCommonHandler.instance()
                            .firePlayerChangedDimensionEvent(probe.fakePlayer, fromDim, dim);
                }
            }
            // `connected` (opt-in): he is given a connection whose outbound packets go nowhere and are
            // COUNTED (`player sent`), so what production sends him -- a chat line, a mod's packet -- is data.
            // Without it, a connection an earlier `connected` call gave him is taken away: a scenario that did
            // not ask for one never inherits one, and he is the connectionless player he always was.
            // `in-world` (opt-in): he is also spawned into the world's entity lists, so a scan of
            // world.playerEntities -- a machine's evidence pocket, an area's player set -- sees him standing
            // at that position. Retracted by the next ensure-fake WITHOUT the flag, so a scenario never
            // inherits an in-world player from an earlier one.
            boolean wantConnected = false;
            boolean wantInWorld = false;
            for (int i = 5; i < args.length; i++) {
                if ("connected".equalsIgnoreCase(args[i])) {
                    wantConnected = true;
                } else if ("in-world".equalsIgnoreCase(args[i])) {
                    wantInWorld = true;
                }
            }
            if (wantInWorld) {
                // in-world implies connected: the EntityTracker's self-send on spawn goes through
                // player.connection (see the note above), and Forge's WorldServer#tickPlayers does
                // tick a player standing in playerEntities, whose onUpdate answers through it too.
                wantConnected = true;
            }
            boolean hasRecorder = SentPacketRecorder.of(probe.fakePlayer) != null;
            if (wantConnected && !hasRecorder) {
                SentPacketRecorder.connect(server, probe.fakePlayer, this::readSPacketChatComponent);
            } else if (!wantConnected && hasRecorder) {
                SentPacketRecorder.disconnect(probe.fakePlayer);
            }
            if (wantInWorld) {
                if (wasInWorld && previousWorld != world) {
                    // removeEntityDangerously, not removeEntity: the dangerous form takes him out of
                    // playerEntities AND loadedEntityList in one call, so the spawn below can never leave
                    // a second listing of him behind; the plain form leaves loadedEntityList to the next
                    // entity pass, and the spawn happens now.
                    previousWorld.removeEntityDangerously(probe.fakePlayer);
                }
                if (!world.playerEntities.contains(probe.fakePlayer)) {
                    // The removal above set isDead, and a dead entity refuses to spawn.
                    probe.fakePlayer.isDead = false;
                    world.spawnEntity(probe.fakePlayer);
                }
            } else if (wasInWorld) {
                // The symmetric retraction: the default form means "not in-world", so a player an
                // earlier in-world call left standing is taken out of the lists he was spawned into.
                previousWorld.removeEntityDangerously(probe.fakePlayer);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"fromDim\":" + fromDim
                    + ",\"x\":" + x + ",\"y\":" + y + ",\"z\":" + z
                    + ",\"connected\":" + (SentPacketRecorder.of(probe.fakePlayer) != null)
                    + ",\"inWorld\":" + world.playerEntities.contains(probe.fakePlayer) + "}");
            return;
        }
        if ("sent".equals(sub)) {
            // /stellurgytest player sent [clear] -- what production has sent the headless player since he was
            // connected (`ensure-fake … connected`), or since the last `clear`: the count of every outbound
            // packet by its kind (a vanilla packet by its class, a mod's as `fml:<channel>#<discriminator>`)
            // and the total. A player with no recording connection is an ERROR naming that, never zero
            // counts: an instrument that was not attached must say it was blind. `clear` resets the counts
            // after reading them (the reply is the counts as they were).
            SentPacketRecorder recorder = probe.fakePlayer == null ? null : SentPacketRecorder.of(probe.fakePlayer);
            if (recorder == null) {
                ProbeShared.send(sender, "{\"error\":\"the headless player has no recording connection -- ensure-fake <dim>"
                        + " <x> <y> <z> connected first\",\"connected\":false}");
                return;
            }
            ProbeShared.send(sender, recorder.reply(args.length >= 2 && "clear".equalsIgnoreCase(args[1])));
            return;
        }
        if ("tick-living".equals(sub) && args.length >= 2) {
            // /stellurgytest player tick-living <ticks>
            //
            // The test player is never spawned into a world, so nothing ticks
            // it and it never fires LivingUpdateEvent on its own. This verb posts ONE
            // LivingUpdateEvent per server tick for the next <ticks> ticks —
            // the same event, on the same bus, at the same once-per-tick
            // cadence a ticking player produces. Pair with `server wait`.
            if (probe.fakePlayer == null) {
                ProbeShared.send(sender, "{\"error\":\"no fake player — run ensure-fake first\"}");
                return;
            }
            int ticks = ProbeShared.parseIntOr(args[1], 0);
            if (probe.fakeTicker == null) {
                probe.fakeTicker = probe.new FakePlayerTicker();
            }
            probe.fakeTicker.ensureRegistered();
            probe.fakeLivingTicksRemaining = ticks;
            ProbeShared.send(sender, "{\"ok\":true,\"ticks\":" + ticks + "}");
            return;
        }
        java.util.List<net.minecraft.entity.player.EntityPlayerMP> players =
                server.getPlayerList().getPlayers();
        if (players.isEmpty() && probe.fakePlayer == null) {
            ProbeShared.send(sender, "{\"error\":\"no players connected\"}");
            return;
        }
        // Headless tier: fall back to the persistent FakePlayer when no real
        // client is connected (see ensure-fake above).
        net.minecraft.entity.player.EntityPlayerMP player =
                players.isEmpty() ? probe.fakePlayer : players.get(0);
        if ("inv-bypass".equals(sub) && args.length >= 2) {
            String action = args[1].toLowerCase(java.util.Locale.ROOT);
            switch (action) {
                case "add":
                    Stellurgy.serverState().rocketInventory.addPlayerToInventoryBypass(player);
                    ProbeShared.send(sender, "{\"ok\":true,\"action\":\"add\",\"player\":\""
                            + ProbeShared.escapeJson(player.getName()) + "\""
                            + ",\"inBypass\":"
                            + dev.stannismod.stellurgy.util.RocketInventoryHelper.canPlayerBypassInvChecks(player) + "}");
                    return;
                case "remove":
                    Stellurgy.serverState().rocketInventory.removePlayerFromInventoryBypass(player);
                    ProbeShared.send(sender, "{\"ok\":true,\"action\":\"remove\",\"player\":\""
                            + ProbeShared.escapeJson(player.getName()) + "\""
                            + ",\"inBypass\":"
                            + dev.stannismod.stellurgy.util.RocketInventoryHelper
                            .canPlayerBypassInvChecks(player) + "}");
                    return;
                case "status":
                    ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                            + ProbeShared.escapeJson(player.getName()) + "\""
                            + ",\"inBypass\":"
                            + dev.stannismod.stellurgy.util.RocketInventoryHelper
                            .canPlayerBypassInvChecks(player) + "}");
                    return;
            }
        }
        if ("open-chest".equals(sub) && args.length >= 5) {
            // player open-chest <dim> <x> <y> <z>
            // open a chest's container GUI for the player
            // SERVER-SIDE (mirrors BlockChest.onBlockActivated ->
            // player.displayGUIChest), bypassing the flaky bot.rightClickBlock
            // packet path that left InventoryBypassRedirectE2ETest @Ignore'd.
            // Sends the S2C open-window packet so the real client renders
            // GuiChest; the mixin @Redirect then operates on the resulting
            // openContainer during EntityPlayerMP.onUpdate.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            BlockPos pos = new BlockPos(x, y, z);
            // Use the chest TileEntity directly as the IInventory rather than
            // BlockChest.getLockableContainer — the latter honours vanilla's
            // isBlocked() check (solid block above / ocelot), which is
            // irrelevant to the mixin contract under test and flakes when
            // chunk-populate drops terrain above the placed chest. displayGUIChest
            // opens the window regardless of isBlocked.
            TileEntity tile = world.getTileEntity(pos);
            if (!(tile instanceof net.minecraft.inventory.IInventory)) {
                ProbeShared.send(sender, "{\"error\":\"tile at pos is not an IInventory chest\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            player.displayGUIChest((net.minecraft.inventory.IInventory) tile);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"openContainerClass\":\""
                    + ProbeShared.escapeJson(player.openContainer.getClass().getName()) + "\"}");
            return;
        }
        if ("open-container".equals(sub)) {
            boolean isInventoryContainer = player.openContainer == player.inventoryContainer;
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"openContainerClass\":\""
                    + ProbeShared.escapeJson(player.openContainer.getClass().getName()) + "\""
                    + ",\"isInventoryContainer\":" + isInventoryContainer + "}");
            return;
        }
        if ("world-check".equals(sub) && args.length >= 4) {
            // /stellurgytest player world-check <x> <y> <z>
            //
            // Is the player standing in the SAME World object every other probe writes to?
            //
            // Every server-side probe resolves its world with `server.getWorld(dim)`. If a player is
            // somehow in a different instance carrying the same dimension id, a fill and a read
            // agree with each other perfectly and both describe a world he is not in — and his
            // client, which is fed from HIS world, shows something else again. Nothing in the usual
            // replies can distinguish that from a chunk-packet desync, because `dim` is equal in
            // both cases.
            //
            // So this reports the block from BOTH worlds and whether they are the same object.
            int wx = ProbeShared.parseIntOr(args[1], 0), wy = ProbeShared.parseIntOr(args[2], 0), wz = ProbeShared.parseIntOr(args[3], 0);
            net.minecraft.util.math.BlockPos at = new net.minecraft.util.math.BlockPos(wx, wy, wz);
            int dim = player.world.provider.getDimension();
            net.minecraft.world.WorldServer byId = server.getWorld(dim);
            String fromPlayer = String.valueOf(player.world.getBlockState(at).getBlock().getRegistryName());
            String fromById = byId == null ? "no-world"
                    : String.valueOf(byId.getBlockState(at).getBlock().getRegistryName());
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim
                    + ",\"sameInstance\":" + (byId == player.world)
                    + ",\"playerWorldId\":" + System.identityHashCode(player.world)
                    + ",\"serverWorldId\":" + System.identityHashCode(byId)
                    + ",\"blockFromPlayerWorld\":\"" + ProbeShared.escapeJson(fromPlayer) + "\""
                    + ",\"blockFromServerWorld\":\"" + ProbeShared.escapeJson(fromById) + "\""
                    + ",\"playerChunkLoaded\":" + player.world.isBlockLoaded(at)
                    + ",\"posX\":" + player.posX + ",\"posY\":" + player.posY
                    + ",\"posZ\":" + player.posZ
                    + ",\"onGround\":" + player.onGround
                    + ",\"motionY\":" + player.motionY + "}");
            return;
        }
        if ("sleeping".equals(sub)) {
            // /stellurgytest player sleeping — is this player IN A BED, and how far through the sleep?
            //
            // The discriminator a bed scenario cannot do without. A sleep test that only watches the
            // world CLOCK can see that no time skip happened and has no way to say why: the click
            // may have missed, `trySleep` may have refused (mobs near, not night on THIS world, bed
            // obstructed, player not on the ground), or the sleep may have begun and been broken
            // before it completed. Those are different bugs and the clock reports them identically.
            //
            // Server-side on purpose: `isPlayerSleeping` is authoritative there, and `sleepTimer`
            // is the count vanilla itself compares against 100 to decide a sleep has COMPLETED — so
            // "he is in the bed" and "he slept" are reported as the two separate facts they are.
            net.minecraft.util.math.BlockPos bed = player.bedLocation;
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"sleeping\":" + player.isPlayerSleeping()
                    + ",\"sleepTimer\":" + player.sleepTimer
                    + ",\"fullyAsleep\":" + player.isPlayerFullyAsleep()
                    + ",\"hasBed\":" + (bed != null)
                    + (bed == null ? "" : ",\"bedX\":" + bed.getX()
                                          + ",\"bedY\":" + bed.getY() + ",\"bedZ\":" + bed.getZ())
                    + ",\"onGround\":" + player.onGround
                    + ",\"dim\":" + player.world.provider.getDimension()
                    + ",\"worldTime\":" + player.world.getWorldTime()
                    + ",\"isDaytime\":" + player.world.isDaytime() + "}");
            return;
        }
        if ("health".equals(sub)) {
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"health\":" + player.getHealth()
                    + ",\"maxHealth\":" + player.getMaxHealth()
                    + ",\"dim\":" + player.world.provider.getDimension()
                    + ",\"posX\":" + player.posX
                    + ",\"posY\":" + player.posY
                    + ",\"posZ\":" + player.posZ + "}");
            return;
        }
        if ("far-tp".equals(sub) && args.length >= 4) {
            // /stellurgytest player far-tp <x> <y> <z>
            //
            // Delivers a CONNECTED player to an arbitrary coordinate, including one
            // millions of blocks out, without the anti-cheat having any say in it.
            // NetHandlerPlayServer's speed check ("moved too quickly!") measures the
            // client's next movement packet against the position captured at the top of
            // the tick, and it is skipped entirely while invulnerableDimensionChange is
            // armed — the flag vanilla itself sets on every dimension change and clears
            // when the client acknowledges the teleport, adopting the destination as the
            // last good position. Arming the same flag and then calling the same
            // setPlayerLocation a dimension transfer calls makes this the production
            // delivery minus the change of dimension.
            //
            // What a caller DOES have to avoid: Valkyrien Skies vetoes any teleport into
            // its reserved shipyard region, silently — the command reports success and
            // the player does not move. That region is the half-open quadrant
            // chunkX >= CHUNK_X_START - MAX_CHUNK_RADIUS && chunkZ >= -MAX_CHUNK_RADIUS
            // (see ShipChunkAllocator), so with the shipped constants any destination
            // with X >= 5,094,416 and Z >= -25,584 is refused. Compare the reported posX
            // with what you asked for rather than trusting "ok":true.
            //
            // Deliberately does NOT generate terrain: the caller arranges the
            // destination (forceload + fill) so that an arrival into thin air is a
            // finding, not a silently patched one.
            if (player.connection == null) {
                ProbeShared.send(sender, "{\"error\":\"far-tp needs a connected player (no connection on \""
                        + ProbeShared.escapeJson(player.getName()) + "\")\"}");
                return;
            }
            double tx;
            double ty;
            double tz;
            try {
                tx = Double.parseDouble(args[1]);
                ty = Double.parseDouble(args[2]);
                tz = Double.parseDouble(args[3]);
            } catch (NumberFormatException e) {
                ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest player far-tp <x> <y> <z>\"}");
                return;
            }
            double fromX = player.posX;
            player.motionX = 0;
            player.motionY = 0;
            player.motionZ = 0;
            player.fallDistance = 0;
            player.invulnerableDimensionChange = true;
            player.connection.setPlayerLocation(tx, ty, tz, player.rotationYaw, player.rotationPitch);
            server.getPlayerList().serverUpdateMovingPlayer(player);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"fromX\":" + fromX
                    + ",\"posX\":" + player.posX
                    + ",\"posY\":" + player.posY
                    + ",\"posZ\":" + player.posZ + "}");
            return;
        }
        if ("held-air".equals(sub)) {
            // Probe the air-buffer NBT on the player's chest-armor slot
            // (the canonical Stellurgy space-suit slot — ItemSpaceChest wraps
            // ItemAirUtils). Falls back to the main-hand stack for tests
            // that hand the suit raw to the player without equipping.
            net.minecraft.item.ItemStack chest = player.getItemStackFromSlot(
                    net.minecraft.inventory.EntityEquipmentSlot.CHEST);
            net.minecraft.item.ItemStack mainHand = player.getHeldItemMainhand();
            int chestAir = chest.isEmpty() ? -1
                    : dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE.getAirRemaining(chest);
            int mainHandAir = mainHand.isEmpty() ? -1
                    : dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE.getAirRemaining(mainHand);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"chestSlot\":\""
                    + ProbeShared.escapeJson(chest.isEmpty() ? "" : chest.getItem().getRegistryName().toString())
                    + "\""
                    + ",\"chestAir\":" + chestAir
                    + ",\"mainHand\":\""
                    + ProbeShared.escapeJson(mainHand.isEmpty() ? "" : mainHand.getItem().getRegistryName().toString())
                    + "\""
                    + ",\"mainHandAir\":" + mainHandAir + "}");
            return;
        }
        if ("suit-diag".equals(sub)) {
            // /stellurgytest player suit-diag
            //
            // READ-ONLY snapshot of every INPUT AtmosphereNeedsSuit.isImmune
            // consults, plus the last damage source. Deliberately does NOT call
            // isImmune/protectsFrom — those commit an air decrement — and reads
            // the "air" tag raw rather than via getAirRemaining (which creates a
            // tag compound when one is absent).
            net.minecraft.inventory.EntityEquipmentSlot[] slots = {
                    net.minecraft.inventory.EntityEquipmentSlot.HEAD,
                    net.minecraft.inventory.EntityEquipmentSlot.CHEST,
                    net.minecraft.inventory.EntityEquipmentSlot.LEGS,
                    net.minecraft.inventory.EntityEquipmentSlot.FEET};
            StringBuilder slotJson = new StringBuilder();
            for (int i = 0; i < slots.length; i++) {
                net.minecraft.item.ItemStack st = player.getItemStackFromSlot(slots[i]);
                int rawAir = (!st.isEmpty() && st.hasTagCompound())
                        ? st.getTagCompound().getInteger("air") : -1;
                boolean validAir = !st.isEmpty()
                        && dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE
                        .isStackValidAirContainer(st);
                boolean protCap = !st.isEmpty() && st.hasCapability(
                        dev.stannismod.stellurgy.api.capability.CapabilitySpaceArmor.PROTECTIVEARMOR, null);
                if (i > 0) {
                    slotJson.append(",");
                }
                slotJson.append("{\"slot\":\"").append(slots[i].getName()).append("\"")
                        .append(",\"item\":\"")
                        .append(ProbeShared.escapeJson(st.isEmpty() ? "" : st.getItem().getRegistryName().toString()))
                        .append("\"")
                        .append(",\"validAirContainer\":").append(validAir)
                        .append(",\"rawAir\":").append(rawAir)
                        .append(",\"protCap\":").append(protCap)
                        .append(",\"dmg\":").append(st.isEmpty() ? -1 : st.getItemDamage())
                        .append("}");
            }
            String atmos = "?";
            AtmosphereHandler ah = AtmosphereHandler.getOxygenHandler(player.world);
            if (ah != null) {
                atmos = ah.getAtmosphereType(player).getUnlocalizedName();
            }
            net.minecraft.util.DamageSource lastDmg = player.getLastDamageSource();
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"creative\":" + player.capabilities.isCreativeMode
                    + ",\"spectator\":" + player.isSpectator()
                    + ",\"riding\":\""
                    + ProbeShared.escapeJson(player.getRidingEntity() == null ? ""
                            : player.getRidingEntity().getClass().getSimpleName()) + "\""
                    + ",\"graceActive\":"
                    + dev.stannismod.stellurgy.atmosphere.RocketTransferGrace.isActive(
                            player, player.world.getTotalWorldTime())
                    + ",\"worldTime\":" + player.world.getTotalWorldTime()
                    + ",\"atmos\":\"" + ProbeShared.escapeJson(atmos) + "\""
                    + ",\"health\":" + player.getHealth()
                    + ",\"lastDamage\":\""
                    + ProbeShared.escapeJson(lastDmg == null ? "" : lastDmg.getDamageType()) + "\""
                    + ",\"slots\":[" + slotJson + "]}");
            return;
        }
        if ("set-fall-distance".equals(sub) && args.length >= 2) {
            // set the player's server-side fallDistance field.
            // Used to set up a non-zero baseline so AreaGravityController's
            // update() loop (which resets fallDistance=0 for any in-range
            // entity unconditionally on line 190) has something to reset.
            float amt;
            try {
                amt = Float.parseFloat(args[1]);
            } catch (NumberFormatException e) {
                ProbeShared.send(sender, "{\"error\":\"bad amount\",\"raw\":\""
                        + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            player.fallDistance = amt;
            ProbeShared.send(sender, "{\"ok\":true,\"fallDistance\":" + player.fallDistance + "}");
            return;
        }
        if ("get-fall-distance".equals(sub)) {
            ProbeShared.send(sender, "{\"ok\":true,\"fallDistance\":" + player.fallDistance + "}");
            return;
        }
        if ("set-health".equals(sub) && args.length >= 2) {
            float newHealth = (float) ProbeShared.parseDoubleOr(args[1], 20.0);
            player.setHealth(newHealth);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"health\":" + player.getHealth() + "}");
            return;
        }
        if ("try-fall".equals(sub) && args.length >= 2) {
            // /stellurgytest player try-fall <distance>
            //
            // Posts a synthetic LivingFallEvent with the supplied raw
            // fall distance and reports the post-handler distance.
            // PlanetEventHandler.fallEvent (line 612-618) scales by the
            // provider's gravitational multiplier on IPlanetaryProvider
            // dims, so the returned distance is < input on low-grav and
            // equal-to-input on the overworld (no IPlanetaryProvider).
            float input = (float) ProbeShared.parseDoubleOr(args[1], 20.0);
            net.minecraftforge.event.entity.living.LivingFallEvent ev =
                    new net.minecraftforge.event.entity.living.LivingFallEvent(player, input, 1.0F);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(ev);
            double gravity = -1.0;
            if (player.world.provider instanceof dev.stannismod.stellurgy.api.IPlanetaryProvider) {
                gravity = ((dev.stannismod.stellurgy.api.IPlanetaryProvider) player.world.provider)
                        .getGravitationalMultiplier(player.getPosition());
            }
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"dim\":" + player.world.provider.getDimension()
                    + ",\"inputDistance\":" + input
                    + ",\"resultDistance\":" + ev.getDistance()
                    + ",\"isPlanetaryProvider\":"
                    + (player.world.provider instanceof dev.stannismod.stellurgy.api.IPlanetaryProvider)
                    + ",\"gravityMultiplier\":" + gravity + "}");
            return;
        }
        if ("sleep-state".equals(sub)) {
            // /stellurgytest player sleep-state [<x> <y> <z>]
            //
            // READ-ONLY. Every input the bed path consumes, reported unconditionally against
            // the bed position (default: the player's own). A sleep that produced nothing has
            // at least four readings - the click never arrived, the provider refused the spot,
            // vanilla refused the moment, or the sleep completed and the SKIP was declined -
            // and a probe that reports only one of them cannot tell them apart. So this says
            // all of them every time and lets the reader do the comparing.
            net.minecraft.util.math.BlockPos bedPos = args.length >= 4
                    ? new net.minecraft.util.math.BlockPos(
                    (int) ProbeShared.parseDoubleOr(args[1], player.posX),
                    (int) ProbeShared.parseDoubleOr(args[2], player.posY),
                    (int) ProbeShared.parseDoubleOr(args[3], player.posZ))
                    : player.getPosition();
            net.minecraft.world.World sleepWorld = player.world;
            net.minecraft.block.state.IBlockState bedState = sleepWorld.getBlockState(bedPos);
            String bedBlock = bedState.getBlock().getRegistryName() == null
                    ? "?" : bedState.getBlock().getRegistryName().toString();
            net.minecraft.block.state.IBlockState underState = sleepWorld.getBlockState(
                    new net.minecraft.util.math.BlockPos(player.posX, player.posY - 0.5D, player.posZ));
            String underBlock = underState.getBlock().getRegistryName() == null
                    ? "?" : underState.getBlock().getRegistryName().toString();
            // What the bed is standing on, and what the player's own column holds at that same
            // height: a bed hanging in the air over a platform that is not there is a FIXTURE
            // failure, and it reads exactly like a refused sleep unless the support is said out loud.
            net.minecraft.block.state.IBlockState bedSupportState =
                    sleepWorld.getBlockState(bedPos.down());
            String bedSupport = bedSupportState.getBlock().getRegistryName() == null
                    ? "?" : bedSupportState.getBlock().getRegistryName().toString();
            net.minecraft.block.state.IBlockState playerColumnState = sleepWorld.getBlockState(
                    new net.minecraft.util.math.BlockPos(player.posX, bedPos.getY() - 1, player.posZ));
            String playerColumnAtBedLevel = playerColumnState.getBlock().getRegistryName() == null
                    ? "?" : playerColumnState.getBlock().getRegistryName().toString();
            // The provider gate, which is the one that refuses SILENTLY: BlockBed returns on
            // DENY without sending the player any message at all.
            String canSleepAt = sleepWorld.provider.canSleepAt(player, bedPos).name();
            // Vanilla's own "is it night" gate, asked the way trySleep asks it (Forge replaced
            // the isDaytime() check with this event).
            boolean sleepingTimeOk = net.minecraftforge.event.ForgeEventFactory
                    .fireSleepingTimeCheck(player, bedPos);
            AtmosphereHandler sleepAtm = AtmosphereHandler.getOxygenHandler(sleepWorld);
            String bedAtmos = sleepAtm == null ? "none"
                    : sleepAtm.getAtmosphereType(bedPos).getUnlocalizedName();
            boolean bedBreathable = sleepAtm != null
                    && sleepAtm.getAtmosphereType(bedPos).isBreathable();
            // An approximation of trySleep's NOT_SAFE scan: the same box, but without vanilla's
            // private SleepEnemyPredicate, so a non-zero count here is a candidate rather than a
            // verdict.
            int hostilesNearBed = sleepWorld.getEntitiesWithinAABB(
                    net.minecraft.entity.monster.EntityMob.class,
                    new net.minecraft.util.math.AxisAlignedBB(
                            bedPos.getX() - 8.0D, bedPos.getY() - 5.0D, bedPos.getZ() - 8.0D,
                            bedPos.getX() + 8.0D, bedPos.getY() + 5.0D, bedPos.getZ() + 8.0D)).size();
            int rotationalPeriod = sleepWorld.provider instanceof dev.stannismod.stellurgy.api.IPlanetaryProvider
                    ? ((dev.stannismod.stellurgy.api.IPlanetaryProvider) sleepWorld.provider)
                      .getRotationalPeriod(null) : 24000;
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"dim\":" + sleepWorld.provider.getDimension()
                    + ",\"bedPos\":[" + bedPos.getX() + "," + bedPos.getY() + "," + bedPos.getZ() + "]"
                    + ",\"bedBlock\":\"" + ProbeShared.escapeJson(bedBlock) + "\""
                    // The player's own position, not just the distance: a scalar cannot say WHICH
                    // axis is wrong, and "too far from the bed" reads identically whether the player
                    // walked away, fell, or was never put where the fixture thinks it is.
                    + ",\"playerPos\":[" + player.posX + "," + player.posY + "," + player.posZ + "]"
                    + ",\"onGround\":" + player.onGround
                    + ",\"blockUnderPlayer\":\"" + ProbeShared.escapeJson(underBlock) + "\""
                    + ",\"blockUnderBed\":\"" + ProbeShared.escapeJson(bedSupport) + "\""
                    + ",\"playerColumnAtBedLevel\":\"" + ProbeShared.escapeJson(playerColumnAtBedLevel) + "\""
                    + ",\"distanceToBed\":" + Math.sqrt(player.getDistanceSq(bedPos))
                    + ",\"sleeping\":" + player.isPlayerSleeping()
                    + ",\"fullyAsleep\":" + player.isPlayerFullyAsleep()
                    + ",\"sleepTimer\":" + player.sleepTimer
                    + ",\"allPlayersAsleep\":"
                    + (sleepWorld instanceof net.minecraft.world.WorldServer
                    && ((net.minecraft.world.WorldServer) sleepWorld).areAllPlayersAsleep())
                    + ",\"canSleepAt\":\"" + ProbeShared.escapeJson(canSleepAt) + "\""
                    + ",\"sleepingTimeOk\":" + sleepingTimeOk
                    + ",\"isDaytime\":" + sleepWorld.isDaytime()
                    + ",\"bedAtmos\":\"" + ProbeShared.escapeJson(bedAtmos) + "\""
                    + ",\"bedBreathable\":" + bedBreathable
                    + ",\"hostilesNearBed\":" + hostilesNearBed
                    + ",\"timeSkipAllowed\":"
                    + dev.stannismod.stellurgy.world.TimeSkipPolicy.allows(sleepWorld)
                    + ",\"worldTime\":" + sleepWorld.getWorldTime()
                    + ",\"rotationalPeriod\":" + rotationalPeriod + "}");
            return;
        }
        if ("try-sleep".equals(sub)) {
            // /stellurgytest player try-sleep
            //
            // Fires a synthetic PlayerSleepInBedEvent at the player's
            // current BlockPos and reports the post-handler result
            // status. Used to pin PlanetEventHandler.sleepEvent's
            // vacuum-refuses-sleep guard without going through the
            // real bed-right-click code path (which would need a
            // placed bed block + the vanilla EntityPlayer.trySleep
            // pre-checks like night-time, no enemies, etc.).
            net.minecraftforge.event.entity.player.PlayerSleepInBedEvent ev =
                    new net.minecraftforge.event.entity.player.PlayerSleepInBedEvent(player, player.getPosition());
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(ev);
            net.minecraft.entity.player.EntityPlayer.SleepResult status = ev.getResultStatus();
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"dim\":" + player.world.provider.getDimension()
                    + ",\"resultStatus\":\""
                    + (status == null ? "null" : status.name()) + "\"}");
            return;
        }
        if ("try-ignite".equals(sub)) {
            // /stellurgytest player try-ignite
            //
            // Equips a flint-and-steel into the player's main hand,
            // posts a synthetic RightClickBlock event at the player's
            // position with EnumFacing.UP, and reports event.isCanceled().
            // Used to pin PlanetEventHandler.blockRightClicked's
            // vacuum-no-fire guard.
            net.minecraft.item.ItemStack flint = new net.minecraft.item.ItemStack(
                    net.minecraft.init.Items.FLINT_AND_STEEL);
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, flint);
            net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock ev =
                    new net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock(
                            player,
                            net.minecraft.util.EnumHand.MAIN_HAND,
                            player.getPosition(),
                            net.minecraft.util.EnumFacing.UP,
                            net.minecraft.util.math.Vec3d.ZERO);
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(ev);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"dim\":" + player.world.provider.getDimension()
                    + ",\"canceled\":" + ev.isCanceled() + "}");
            return;
        }
        if ("advancement-trigger-direct".equals(sub)) {
            // Debug verb: invoke WENT_TO_THE_MOON.trigger(player) directly and
            // report listener wiring — separates the handler-gate path from
            // the grant path when diagnosing fake-player advancement tests.
            dev.stannismod.stellurgy.advancements.StellurgyAdvancements.WENT_TO_THE_MOON.trigger(player);
            net.minecraft.advancements.Advancement adv = server.getAdvancementManager()
                    .getAdvancement(new net.minecraft.util.ResourceLocation("stellurgy:normal/wenttothemoon"));
            boolean done = adv != null && player.getAdvancements().getProgress(adv).isDone();
            ProbeShared.send(sender, "{\"ok\":true,\"isDone\":" + done + "}");
            return;
        }
        if ("advancement".equals(sub) && args.length >= 2) {
            // /stellurgytest player advancement <id>
            // /stellurgytest player advancement reset <id>
            //
            // <id> is a ResourceLocation accepted by AdvancementManager —
            // e.g. "stellurgy:moonlanding". Returns isDone() for the
            // root completion criterion. The reset path revokes ALL
            // criteria on the advancement (used by counter-tests that need
            // to re-run within a single workdir).
            String maybeReset = args[1].toLowerCase(java.util.Locale.ROOT);
            boolean reset = "reset".equals(maybeReset) && args.length >= 3;
            String idStr = reset ? args[2] : args[1];
            net.minecraft.util.ResourceLocation rl;
            try {
                rl = new net.minecraft.util.ResourceLocation(idStr);
            } catch (Exception ex) {
                ProbeShared.send(sender, "{\"error\":\"invalid advancement id\",\"value\":\""
                        + ProbeShared.escapeJson(idStr) + "\"}");
                return;
            }
            net.minecraft.advancements.Advancement adv = server.getAdvancementManager().getAdvancement(rl);
            if (adv == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown advancement\",\"id\":\""
                        + ProbeShared.escapeJson(idStr) + "\"}");
                return;
            }
            net.minecraft.advancements.AdvancementProgress progress = player.getAdvancements().getProgress(adv);
            if (reset) {
                for (String crit : progress.getCompletedCriteria()) {
                    player.getAdvancements().revokeCriterion(adv, crit);
                }
                progress = player.getAdvancements().getProgress(adv);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"advancement\":\"" + ProbeShared.escapeJson(idStr) + "\""
                    + ",\"isDone\":" + progress.isDone()
                    + ",\"reset\":" + reset + "}");
            return;
        }
        if ("last-chat".equals(sub)) {
            // /stellurgytest player last-chat
            //
            // Returns the most-recently observed outbound SPacketChat
            // translation key (or unformatted text) sent to this player,
            // captured by the Netty-pipeline chat-tap installed on first
            // use. Empty deque -> "key" reports null.
            installChatTap(player);
            String head = chatLog.peekFirst();
            int size = chatLog.size();
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"key\":" + (head == null ? "null" : "\"" + ProbeShared.escapeJson(head) + "\"")
                    + ",\"size\":" + size + "}");
            return;
        }
        if ("chat-clear".equals(sub)) {
            // /stellurgytest player chat-clear
            //
            // Drops every captured chat entry. Tests call this before the
            // operation under test to avoid cross-contamination from
            // prior chat traffic.
            installChatTap(player);
            chatLog.clear();
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"size\":0}");
            return;
        }
        if ("try-seal-detect".equals(sub) && args.length >= 5) {
            // /stellurgytest player try-seal-detect <dim> <x> <y> <z>
            //
            // Equips the player with ItemSealDetector and invokes
            // onItemUse(...) against the target block, then reports the
            // most-recent translation key the production code dispatched
            // via player.sendMessage(...). The chat-tap is installed and
            // drained synchronously by flushing the channel event-loop
            // before reading.
            //
            // Production: ItemSealDetector.onItemUse:34-50 sends one of
            // six msg.sealdetector.<branch> translation keys
            // (sealed | notsealmat | notsealblock | notfullblock | fluid
            // | other). This probe pins the player-visible side of the
            // dispatch — i.e. that the chat actually reaches the player
            // with the correct i18n key.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int x = ProbeShared.parseIntOr(args[2], 0);
            int y = ProbeShared.parseIntOr(args[3], 0);
            int z = ProbeShared.parseIntOr(args[4], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            installChatTap(player);
            chatLog.clear();
            net.minecraft.item.Item detector =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSealDetector;
            net.minecraft.item.ItemStack held = new net.minecraft.item.ItemStack(detector);
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);
            BlockPos pos = new BlockPos(x, y, z);
            net.minecraft.util.EnumActionResult res =
                    detector.onItemUse(player, world, pos,
                            net.minecraft.util.EnumHand.MAIN_HAND,
                            net.minecraft.util.EnumFacing.UP, 0.5F, 1.0F, 0.5F);
            flushPlayerChannel(player);
            String head = chatLog.peekFirst();
            String branch = stripBranchPrefix(head);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"pos\":[" + x + "," + y + "," + z + "]"
                    + ",\"result\":\"" + res.name() + "\""
                    + ",\"key\":" + (head == null ? "null" : "\"" + ProbeShared.escapeJson(head) + "\"")
                    + ",\"branch\":" + (branch == null ? "null" : "\"" + ProbeShared.escapeJson(branch) + "\"")
                    + "}");
            return;
        }
        if ("equip-orescanner".equals(sub)) {
            // /stellurgytest player equip-orescanner [register-satellite-on-dim|none]
            //
            // Arrange-only split of try-orescanner-rclick for honest client
            // e2e: registers the SatelliteOreMapping (when a dim is given),
            // seeds the held item's NBT, equips — and does NOT click. The
            // click comes from the real client (ClientBot.useItem).
            int satRegisterDim = (args.length >= 2 && !"none".equalsIgnoreCase(args[1]))
                    ? ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE) : Integer.MIN_VALUE;
            long satId = -1;
            if (satRegisterDim != Integer.MIN_VALUE) {
                net.minecraft.world.WorldServer satWorld = server.getWorld(satRegisterDim);
                dev.stannismod.stellurgy.dimension.DimensionProperties props = satWorld == null ? null
                        : dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                          .getDimensionProperties(satRegisterDim);
                if (satWorld != null && props != null) {
                    dev.stannismod.stellurgy.satellite.SatelliteOreMapping sat =
                            new dev.stannismod.stellurgy.satellite.SatelliteOreMapping();
                    // INT-SAFE id: ItemOreScanner.onItemRightClick casts the
                    // stored id to (int) before the registry lookup — a full
                    // nanoTime() long would never resolve and the GUI would
                    // silently not open (the bug the old try- probe couldn't
                    // see because it only pinned "no crash").
                    satId = System.nanoTime() & 0x7FFFFFFFL;
                    sat.getProperties().setId(satId);
                    props.addSatellite(sat, satWorld);
                }
            }
            net.minecraft.item.Item scanner =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemOreScanner;
            net.minecraft.item.ItemStack held = new net.minecraft.item.ItemStack(scanner);
            if (satId != -1) {
                ((dev.stannismod.stellurgy.item.ItemOreScanner) scanner)
                        .setSatelliteID(held, satId);
            }
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);
            ProbeShared.send(sender, "{\"ok\":true,\"hadSatelliteId\":" + (satId != -1)
                    + ",\"satelliteId\":" + satId
                    + ",\"registeredOnDim\":" + satRegisterDim + "}");
            return;
        }
        if ("equip-stationchip".equals(sub)) {
            // /stellurgytest player equip-stationchip — arrange-only for the C010 client
            // e2e: give the player an ItemSpaceStationChip, seed one landing
            // location for the player's current dim (so the modular GUI renders
            // content + buttons), and equip it to the main hand. No click — the
            // real client does the sneak-right-click (open) and the button press
            // (which triggers the broken re-open at ItemStationChip:210).
            net.minecraft.item.Item chip =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceStationChip;
            net.minecraft.item.ItemStack held = new net.minecraft.item.ItemStack(chip);
            int dimId = player.dimension;
            dev.stannismod.stellurgy.item.ItemStationChip chipItem =
                    (dev.stannismod.stellurgy.item.ItemStationChip) chip;
            java.util.List<dev.stannismod.stellurgy.item.ItemStationChip.LandingLocation> locs =
                    new java.util.LinkedList<>();
            locs.add(new dev.stannismod.stellurgy.item.ItemStationChip.LandingLocation(
                    "repro", 0f, 64f, 0f));
            chipItem.setLandingLocations(held, dimId, locs);
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dimId
                    + ",\"landingLocations\":" + locs.size() + "}");
            return;
        }
        if ("equip-biomechanger".equals(sub) && args.length >= 2) {
            // /stellurgytest player equip-biomechanger <dim>
            //
            // Arrange-only split of try-biomechanger-rclick: registers the
            // SatelliteBiomeChanger, equips the NBT-bound chip — no click.
            // Pair with `stellurgytest satellite poslist-size` as the post-click oracle.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            dev.stannismod.stellurgy.dimension.DimensionProperties props =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                            .getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"no DimensionProperties for dim\",\"dim\":" + dim + "}");
                return;
            }
            dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger sat =
                    new dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger();
            long satId = System.nanoTime();
            sat.getProperties().setId(satId);
            props.addSatellite(sat, world);

            net.minecraft.item.Item chip =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemBiomeChanger;
            net.minecraft.item.ItemStack held = new net.minecraft.item.ItemStack(chip);
            net.minecraft.nbt.NBTTagCompound chipNbt = new net.minecraft.nbt.NBTTagCompound();
            chipNbt.setString("satelliteName", sat.getName());
            chipNbt.setInteger("dimId", dim);
            chipNbt.setLong("satelliteId", satId);
            held.setTagCompound(chipNbt);
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + dim + ",\"satId\":" + satId + "}");
            return;
        }
        if ("try-orescanner-rclick".equals(sub)) {
            // /stellurgytest player try-orescanner-rclick [register-satellite-on-dim]
            //
            // Gap T3 #12 — equip the player with ItemOreScanner and
            // invoke onItemRightClick. The production path opens the
            // OreMapping GUI WHEN the stored satellite-ID resolves to a
            // SatelliteOreMapping on the current dim — otherwise the
            // right-click is a no-op. Pin "no crash" on the empty path
            // and the path-with-satellite.
            //
            // If args[1] is a dim id, register a fresh SatelliteOreMapping
            // on that dim and seed the held item's NBT to point at it.
            // Otherwise (no arg or "none"), the held item has no NBT —
            // production must early-out without NPE.
            int satRegisterDim = (args.length >= 2 && !"none".equalsIgnoreCase(args[1]))
                    ? ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE) : Integer.MIN_VALUE;
            long satId = -1;
            if (satRegisterDim != Integer.MIN_VALUE) {
                net.minecraft.world.WorldServer satWorld = server.getWorld(satRegisterDim);
                dev.stannismod.stellurgy.dimension.DimensionProperties props = satWorld == null ? null
                        : dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                          .getDimensionProperties(satRegisterDim);
                if (satWorld != null && props != null) {
                    dev.stannismod.stellurgy.satellite.SatelliteOreMapping sat =
                            new dev.stannismod.stellurgy.satellite.SatelliteOreMapping();
                    satId = System.nanoTime();
                    sat.getProperties().setId(satId);
                    props.addSatellite(sat, satWorld);
                }
            }

            net.minecraft.item.Item scanner =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemOreScanner;
            net.minecraft.item.ItemStack held = new net.minecraft.item.ItemStack(scanner);
            if (satId != -1) {
                ((dev.stannismod.stellurgy.item.ItemOreScanner) scanner)
                        .setSatelliteID(held, satId);
            }
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);

            String error = null;
            try {
                scanner.onItemRightClick(player.world, player, net.minecraft.util.EnumHand.MAIN_HAND);
            } catch (RuntimeException e) {
                error = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"hadSatelliteId\":" + (satId != -1)
                    + ",\"satelliteId\":" + satId
                    + ",\"registeredOnDim\":" + satRegisterDim
                    + ",\"error\":" + (error == null ? "null" : "\"" + ProbeShared.escapeJson(error) + "\"")
                    + "}");
            return;
        }
        if ("try-biomechanger-rclick".equals(sub) && args.length >= 2) {
            // /stellurgytest player try-biomechanger-rclick <dim>
            //
            // Constructs a SatelliteBiomeChanger, registers it on the
            // supplied dim, equips an ItemBiomeChanger with NBT pointing
            // to that satellite, then invokes onItemRightClick. The
            // contract pinned by callers: after the right-click, the
            // satellite's writeToNBT must emit a "posList" int-array
            // populated with positions to change (save-format contract).
            // An empty posList means production short-circuited
            // performAction or stopped queuing positions — both are
            // player-visible regressions (the BiomeChanger silently does
            // nothing after right-click).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger sat =
                    new dev.stannismod.stellurgy.satellite.SatelliteBiomeChanger();
            long satId = System.nanoTime();
            sat.getProperties().setId(satId);
            dev.stannismod.stellurgy.dimension.DimensionProperties props =
                    dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                            .getDimensionProperties(dim);
            if (props == null) {
                ProbeShared.send(sender, "{\"error\":\"no DimensionProperties for dim\",\"dim\":" + dim + "}");
                return;
            }
            props.addSatellite(sat, world);

            net.minecraft.item.Item chip =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemBiomeChanger;
            net.minecraft.item.ItemStack held = new net.minecraft.item.ItemStack(chip);
            net.minecraft.nbt.NBTTagCompound chipNbt = new net.minecraft.nbt.NBTTagCompound();
            chipNbt.setString("satelliteName", sat.getName());
            chipNbt.setInteger("dimId", dim);
            chipNbt.setLong("satelliteId", satId);
            held.setTagCompound(chipNbt);
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, held);

            int posListBefore;
            {
                net.minecraft.nbt.NBTTagCompound snap = new net.minecraft.nbt.NBTTagCompound();
                sat.writeToNBT(snap);
                posListBefore = snap.getIntArray("posList").length;
            }

            net.minecraft.util.ActionResult<net.minecraft.item.ItemStack> res =
                    chip.onItemRightClick(world, player, net.minecraft.util.EnumHand.MAIN_HAND);

            int posListAfter;
            {
                net.minecraft.nbt.NBTTagCompound snap = new net.minecraft.nbt.NBTTagCompound();
                sat.writeToNBT(snap);
                posListAfter = snap.getIntArray("posList").length;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"dim\":" + dim
                    + ",\"satId\":" + satId
                    + ",\"result\":\"" + res.getType().name() + "\""
                    + ",\"posListBefore\":" + posListBefore
                    + ",\"posListAfter\":" + posListAfter
                    + ",\"posListDelta\":" + (posListAfter - posListBefore)
                    + "}");
            return;
        }
        if ("try-hovercraft".equals(sub) && args.length >= 7) {
            // /stellurgytest player try-hovercraft <dim> <px> <py> <pz> <yaw> <pitch>
            //
            // Teleports the player to the given location/angles, equips
            // ItemHovercraft, and invokes onItemRightClick. The production
            // path ray-traces 5 blocks forward from the player's eye, and
            // spawns an EntityHoverCraft at the hit position. Returns
            // result code, EntityHoverCraft count delta (snapshot
            // before/after), and the held-stack count after — tests
            // confirm both the spawn and the consumption contract.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            double px = ProbeShared.parseDoubleOr(args[2], 0);
            double py = ProbeShared.parseDoubleOr(args[3], 0);
            double pz = ProbeShared.parseDoubleOr(args[4], 0);
            float yaw = (float) ProbeShared.parseDoubleOr(args[5], 0);
            float pitch = (float) ProbeShared.parseDoubleOr(args[6], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            // Force survival so the consumption branch fires.
            player.setGameType(net.minecraft.world.GameType.SURVIVAL);
            // setLocationAndAngles updates pos + prev{Pos,Rotation} so the
            // onItemRightClick lerp (prevPosX + (posX - prevPosX)) gives
            // exactly the target pos / angles instead of a tween from the
            // previous tick's frame.
            player.setLocationAndAngles(px, py, pz, yaw, pitch);
            player.prevPosX = px;
            player.prevPosY = py;
            player.prevPosZ = pz;
            player.lastTickPosX = px;
            player.lastTickPosY = py;
            player.lastTickPosZ = pz;
            player.prevRotationYaw = yaw;
            player.prevRotationPitch = pitch;

            net.minecraft.item.Item hover =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemHovercraft;
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND,
                    new net.minecraft.item.ItemStack(hover));

            com.google.common.base.Predicate<net.minecraft.entity.Entity> alwaysTrue =
                    com.google.common.base.Predicates.alwaysTrue();
            int before = world.getEntities(
                    dev.stannismod.stellurgy.entity.EntityHoverCraft.class, alwaysTrue).size();

            net.minecraft.util.ActionResult<net.minecraft.item.ItemStack> res =
                    hover.onItemRightClick(world, player, net.minecraft.util.EnumHand.MAIN_HAND);

            int after = world.getEntities(
                    dev.stannismod.stellurgy.entity.EntityHoverCraft.class, alwaysTrue).size();
            int heldAfter = player.getHeldItem(net.minecraft.util.EnumHand.MAIN_HAND).getCount();
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"dim\":" + dim
                    + ",\"result\":\"" + res.getType().name() + "\""
                    + ",\"entitiesBefore\":" + before
                    + ",\"entitiesAfter\":" + after
                    + ",\"entityDelta\":" + (after - before)
                    + ",\"heldAfter\":" + heldAfter
                    + ",\"creative\":" + player.capabilities.isCreativeMode
                    + "}");
            return;
        }
        if ("try-atm-analyze".equals(sub) && args.length >= 2) {
            // /stellurgytest player try-atm-analyze <dim>
            //
            // Equips ItemAtmosphereAnalzer and invokes its server-side
            // onItemRightClick against the supplied dim. Production sends
            // TWO messages: a "%s %s %s" wrapping (msg.atmanal.atmtype,
            // <atm-name>, pressure-string) followed by a "%s %s" wrapping
            // (msg.atmanal.canbreathe, msg.yes|msg.no). Both are captured
            // by the chat-tap and returned as a JSON array of joined
            // translation-key chains (newest first).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            installChatTap(player);
            chatLog.clear();
            net.minecraft.item.Item analyzer =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemAtmAnalyser;
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND,
                    new net.minecraft.item.ItemStack(analyzer));
            net.minecraft.util.ActionResult<net.minecraft.item.ItemStack> res =
                    analyzer.onItemRightClick(world, player, net.minecraft.util.EnumHand.MAIN_HAND);
            flushPlayerChannel(player);
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (String k : chatLog) {
                if (!first) sb.append(',');
                sb.append('"').append(ProbeShared.escapeJson(k)).append('"');
                first = false;
            }
            sb.append(']');
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"dim\":" + dim
                    + ",\"result\":\"" + res.getType().name() + "\""
                    + ",\"messageCount\":" + chatLog.size()
                    + ",\"messages\":" + sb.toString()
                    + "}");
            return;
        }
        if ("give-suit-chest".equals(sub)) {
            // Equip a fresh full-air space-suit chestplate into the
            // player's CHEST armor slot. The 6th-arg `air` (optional)
            // sets a specific air buffer for drain tests; defaults to
            // the configured max.
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceSuit_Chest);
            int air = args.length >= 2 ? ProbeShared.parseIntOr(args[1], -1) : -1;
            if (air >= 0) {
                dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE
                        .setAirRemaining(stack, air);
            } else {
                // Trigger getAirRemaining once to initialise the NBT to max.
                dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE
                        .getAirRemaining(stack);
            }
            player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.CHEST, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"chestSlot\":\""
                    + ProbeShared.escapeJson(stack.getItem().getRegistryName().toString()) + "\""
                    + ",\"chestAir\":"
                    + dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE.getAirRemaining(stack)
                    + "}");
            return;
        }
        if ("equip-airsuit".equals(sub)) {
            // /stellurgytest player equip-airsuit [initialChestAir]
            //
            // Equips four vanilla iron-armor pieces, each enchanted with
            // StellurgyAPI.enchantmentSpaceProtection — this is
            // the "Path 1" branch of AtmosphereNeedsSuit.protectsFrom
            // (ItemAirUtils.isStackValidAirContainer -> enchant-tag check
            // -> ItemAirWrapper.protectsFromSubstance), which drains the
            // chest's static "air" NBT key by 1 per AtmosphereVacuum
            // tick (every 10 game ticks). The held-air probe reads
            // that same "air" NBT.
            //
            // Why not itemSpaceSuit_Chest: ItemSpaceChest goes through
            // the capability branch and stores its O2 buffer as oxygen
            // fluid inside an embedded fluid-tank inventory — drain
            // setup would require also seeding the embedded inventory.
            // Enchanted vanilla armor is the cleanest fixture for
            // pinning the drain contract end-to-end.
            int initialChestAir = args.length >= 2 ? ProbeShared.parseIntOr(args[1], 1000) : 1000;
            net.minecraft.enchantment.Enchantment ench =
                    dev.stannismod.stellurgy.api.StellurgyAPI.enchantmentSpaceProtection;
            if (ench == null) {
                ProbeShared.send(sender, "{\"error\":\"enchantmentSpaceProtection is null — Stellurgy not initialised?\"}");
                return;
            }
            net.minecraft.item.ItemStack helm =
                    new net.minecraft.item.ItemStack(net.minecraft.init.Items.IRON_HELMET);
            helm.addEnchantment(ench, 1);
            net.minecraft.item.ItemStack chest =
                    new net.minecraft.item.ItemStack(net.minecraft.init.Items.IRON_CHESTPLATE);
            chest.addEnchantment(ench, 1);
            dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE
                    .setAirRemaining(chest, initialChestAir);
            net.minecraft.item.ItemStack legs =
                    new net.minecraft.item.ItemStack(net.minecraft.init.Items.IRON_LEGGINGS);
            legs.addEnchantment(ench, 1);
            net.minecraft.item.ItemStack feet =
                    new net.minecraft.item.ItemStack(net.minecraft.init.Items.IRON_BOOTS);
            feet.addEnchantment(ench, 1);
            player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.HEAD, helm);
            player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.CHEST, chest);
            player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.LEGS, legs);
            player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.FEET, feet);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"chestSlot\":\""
                    + ProbeShared.escapeJson(chest.getItem().getRegistryName().toString()) + "\""
                    + ",\"initialChestAir\":" + initialChestAir
                    + ",\"chestAir\":"
                    + dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE.getAirRemaining(chest)
                    + "}");
            return;
        }
        if ("held-air-component-route".equals(sub)) {
            // /stellurgytest player held-air-component-route
            //
            // Reads the player's chest stack's air via the IFillableArmor
            // surface of the chest's Item class — NOT via ItemAirUtils'
            // static "air" NBT key (which is only the enchanted-vanilla
            // path). For ItemSpaceChest this walks the embedded inventory
            // and sums each component's FluidStack amount.
            net.minecraft.item.ItemStack chest = player.getItemStackFromSlot(
                    net.minecraft.inventory.EntityEquipmentSlot.CHEST);
            int chestAir = -1;
            if (!chest.isEmpty()
                    && chest.getItem() instanceof dev.stannismod.stellurgy.api.armor.IFillableArmor) {
                chestAir = ((dev.stannismod.stellurgy.api.armor.IFillableArmor) chest.getItem())
                        .getAirRemaining(chest);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"chestSlot\":\""
                    + ProbeShared.escapeJson(chest.isEmpty() ? "" : chest.getItem().getRegistryName().toString())
                    + "\""
                    + ",\"chestAir\":" + chestAir + "}");
            return;
        }
        if ("pad-chest".equals(sub) && args.length == 5) {
            // Explicit wearable inputs for a real pad tick; this verb never runs the pad or its selector.
            String mode = args[1];
            int initialAir = Integer.parseInt(args[2]);
            int initialModule = Integer.parseInt(args[4]);
            if (players.isEmpty() || initialAir < 0 || initialModule < 0
                    || !("plain".equals(mode) || "vanilla-protection".equals(mode) || "space-protection".equals(mode)
                    || "vanilla-then-space-protection".equals(mode) || "space-then-vanilla-protection".equals(mode) || "modular".equals(mode))) {
                ProbeShared.send(sender, "{\"error\":\"a connected player, explicit wearable mode and nonnegative amounts are required\"}");
                return;
            }
            net.minecraft.item.ItemStack chest;
            if ("modular".equals(mode)) {
                net.minecraftforge.fluids.Fluid moduleFluid = net.minecraftforge.fluids.FluidRegistry.getFluid(args[3]);
                if (moduleFluid == null) {
                    ProbeShared.send(sender, "{\"error\":\"modular pad fixture requires a named component fluid\"}");
                    return;
                }
                chest = new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceSuit_Chest);
                dev.stannismod.stellurgy.armor.ItemSpaceArmor armor = (dev.stannismod.stellurgy.armor.ItemSpaceArmor) chest.getItem();
                for (int slot : new int[]{0, 2}) {
                    net.minecraft.item.ItemStack component = new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemPressureTank);
                    net.minecraftforge.fluids.capability.IFluidHandlerItem handler = component.getCapability(
                            net.minecraftforge.fluids.capability.CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY, net.minecraft.util.EnumFacing.UP);
                    int requested = slot == 0 ? initialAir : initialModule;
                    if (handler == null || handler.fill(new net.minecraftforge.fluids.FluidStack(
                            slot == 0 ? dev.stannismod.stellurgy.api.StellurgyFluids.fluidOxygen : moduleFluid, requested), true) != requested) {
                        ProbeShared.send(sender, "{\"error\":\"component tank could not hold the declared fixture amount\"}");
                        return;
                    }
                    armor.addArmorComponent(player.world, chest, component, slot);
                }
            } else {
                if (!"none".equals(args[3]) || initialModule != 0) {
                    ProbeShared.send(sender, "{\"error\":\"ordinary armour has no component tank; state none and zero\"}");
                    return;
                }
                chest = new net.minecraft.item.ItemStack(net.minecraft.init.Items.IRON_CHESTPLATE);
                dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE.setAirRemaining(chest, initialAir);
                if ("vanilla-protection".equals(mode) || "vanilla-then-space-protection".equals(mode)) chest.addEnchantment(net.minecraft.init.Enchantments.PROTECTION, 1);
                if ("space-protection".equals(mode) || "vanilla-then-space-protection".equals(mode) || "space-then-vanilla-protection".equals(mode)) chest.addEnchantment(dev.stannismod.stellurgy.api.StellurgyAPI.enchantmentSpaceProtection, 1);
                if ("space-then-vanilla-protection".equals(mode)) chest.addEnchantment(net.minecraft.init.Enchantments.PROTECTION, 1);
            }
            player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.CHEST, chest);
            player.inventoryContainer.detectAndSendChanges();
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\",\"mode\":\"" + mode
                    + "\",\"ordinaryAirCapacityUnits\":" + dev.stannismod.stellurgy.util.ItemAirUtils.INSTANCE.getMaxAir(chest) + "}");
            return;
        }
        if ("equip-space-chest".equals(sub)) {
            // /stellurgytest player equip-space-chest [pressureTankOxygenAmount]
            //
            // equip the player with the Stellurgy ItemSpaceChest carrying
            // an oxygen-filled ItemPressureTank component in slot 0. The
            // pressure tank's FluidStack is what drains in vacuum via
            // ItemSpaceChest.decrementAir (capability route), NOT the
            // chest's top-level "air" NBT (the enchanted-vanilla route
            // pinned by equip-airsuit).
            //
            // Differs from equip-airsuit:
            //   - This places itemSpaceSuit_Chest, not enchanted vanilla.
            //   - Air buffer lives inside the pressure-tank component's
            //     FluidStack, not on the chest's NBT.
            //   - readChestAir via ItemAirUtils still works because that
            //     method dispatches through IFillableArmor.getAirRemaining
            //     which ItemSpaceChest overrides to walk components.
            int initialOxygen = args.length >= 2 ? ProbeShared.parseIntOr(args[1], 1000) : 1000;
            net.minecraft.item.Item suitItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceSuit_Chest;
            net.minecraft.item.Item tankItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemPressureTank;
            if (suitItem == null || tankItem == null) {
                ProbeShared.send(sender, "{\"error\":\"Stellurgy space-suit items missing (chest="
                        + (suitItem != null) + ", tank=" + (tankItem != null) + ")\"}");
                return;
            }

            net.minecraft.item.ItemStack chest = new net.minecraft.item.ItemStack(suitItem);
            net.minecraft.item.ItemStack tank = new net.minecraft.item.ItemStack(tankItem);

            // Fill the tank with oxygen via its Forge IFluidHandlerItem capability.
            // The capability is created lazily by ItemPressureTank.initCapabilities.
            net.minecraftforge.fluids.capability.IFluidHandlerItem tankFluid =
                    tank.getCapability(net.minecraftforge.fluids.capability
                                    .CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY,
                            net.minecraft.util.EnumFacing.UP);
            if (tankFluid == null) {
                ProbeShared.send(sender, "{\"error\":\"pressure tank exposes no IFluidHandlerItem capability\"}");
                return;
            }
            int filled = tankFluid.fill(new net.minecraftforge.fluids.FluidStack(
                    dev.stannismod.stellurgy.api.StellurgyFluids.fluidOxygen,
                    initialOxygen), true);

            // Embed via the production addArmorComponent path so any future
            // validation in onComponentAdded fires as it would in-game.
            ((dev.stannismod.stellurgy.armor.ItemSpaceArmor) suitItem)
                    .addArmorComponent(player.world, chest, tank, 0);

            // Equip ALL 4 suit pieces so AtmosphereNeedsSuit.isImmune returns
            // true (the gate requires leg + feet + helm + chest all protect).
            // Without the other 3, vacuum damage fires before the chest drain
            // ever gets exercised.
            net.minecraft.item.Item helmItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceSuit_Helmet;
            net.minecraft.item.Item legItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceSuit_Leggings;
            net.minecraft.item.Item bootItem =
                    dev.stannismod.stellurgy.api.StellurgyItems.itemSpaceSuit_Boots;
            if (helmItem != null) {
                player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.HEAD,
                        new net.minecraft.item.ItemStack(helmItem));
            }
            if (legItem != null) {
                player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.LEGS,
                        new net.minecraft.item.ItemStack(legItem));
            }
            if (bootItem != null) {
                player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.FEET,
                        new net.minecraft.item.ItemStack(bootItem));
            }
            player.setItemStackToSlot(net.minecraft.inventory.EntityEquipmentSlot.CHEST, chest);

            int readBack = ((dev.stannismod.stellurgy.api.armor.IFillableArmor) suitItem)
                    .getAirRemaining(chest);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\""
                    + ",\"chestSlot\":\""
                    + ProbeShared.escapeJson(chest.getItem().getRegistryName().toString()) + "\""
                    + ",\"requestedOxygen\":" + initialOxygen
                    + ",\"tankFilled\":" + filled
                    + ",\"chestAir\":" + readBack + "}");
            return;
        }
        if ("mount-entity".equals(sub) && args.length >= 2) {
            // /stellurgytest player mount-entity <entityId>
            //
            // start the player riding the given entity.
            // Bridges the testClient bot's lack of "right-click on
            // entity" interaction by calling startRiding server-side.
            // Observable result identical: player.getRidingEntity()
            // == that entity.
            int entityId = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            net.minecraft.entity.Entity entity = player.world.getEntityByID(entityId);
            if (entity == null) {
                // WHICH absence, because they ask for opposite investigations: an entity that is
                // alive in a DIFFERENT world means the caller and the spawn disagree about where the
                // player is, while one that is in no world at all means it was removed after it was
                // spawned. "entity not found" plus an id answered neither, and a caller that retries
                // five times against the wrong world learns nothing five times.
                int foundInDim = Integer.MIN_VALUE;
                MinecraftServer srv = net.minecraftforge.fml.common.FMLCommonHandler.instance()
                        .getMinecraftServerInstance();
                if (srv != null) {
                    for (net.minecraft.world.WorldServer w : srv.worlds) {
                        if (w != null && w.getEntityByID(entityId) != null) {
                            foundInDim = w.provider.getDimension();
                            break;
                        }
                    }
                }
                ProbeShared.send(sender, "{\"error\":\"entity not found\",\"entityId\":" + entityId
                        + ",\"playerDim\":" + player.world.provider.getDimension()
                        + ",\"foundInDim\":" + foundInDim
                        + ",\"gone\":" + (foundInDim == Integer.MIN_VALUE) + "}");
                return;
            }
            boolean mounted = player.startRiding(entity);
            ProbeShared.send(sender, "{\"ok\":true,\"mounted\":" + mounted
                    + ",\"ridingEntityId\":" + (player.getRidingEntity() == null
                    ? -1 : player.getRidingEntity().getEntityId()) + "}");
            return;
        }
        if ("send-restore-seed".equals(sub) && args.length >= 5) {
            if (player.connection == null) {
                ProbeShared.send(sender, "{\"error\":\"a connected player is required\"}");
                return;
            }
            double subX = ProbeShared.parseDoubleOr(args[2], Double.NaN);
            double subY = ProbeShared.parseDoubleOr(args[3], Double.NaN);
            double subZ = ProbeShared.parseDoubleOr(args[4], Double.NaN);
            if (!Double.isFinite(subX) || !Double.isFinite(subY) || !Double.isFinite(subZ)) {
                ProbeShared.send(sender, "{\"error\":\"three finite subspace coordinates are required\"}");
                return;
            }
            long intent = args.length >= 6 ? Long.parseLong(args[5])
                    : ((dev.stannismod.stellurgy.integration.vs.DeckHeld) player).stellurgy$nextCaptureIntent();
            dev.stannismod.stellurgy.libvulpes.network.PacketHandler.sendToPlayer(
                    new dev.stannismod.stellurgy.network.PacketDeckCapture(player, intent,
                            args[1], subX, subY, subZ, true), player);
            ProbeShared.send(sender, "{\"ok\":true,\"intent\":" + intent + "}");
            return;
        }
        if ("resolved-hold-then-teleport".equals(sub) && args.length >= 8) {
            // A foreign result write may follow installation before the next player tick.
            // One server command preserves that ordering without freezing or deciding the tick.
            if (player.connection == null) {
                ProbeShared.send(sender, "{\"error\":\"a connected player is required\"}");
                return;
            }
            double[] coordinates = new double[6];
            for (int i = 0; i < coordinates.length; i++) {
                coordinates[i] = ProbeShared.parseDoubleOr(args[i + 2], Double.NaN);
                if (!Double.isFinite(coordinates[i])) {
                    ProbeShared.send(sender, "{\"error\":\"six finite coordinates are required\"}");
                    return;
                }
            }
            if (dev.stannismod.stellurgy.integration.vs.VSIntegration.toWorldFrameFor(player.world, args[1],
                    coordinates[0], coordinates[1], coordinates[2]) == null) {
                ProbeShared.send(sender, "{\"error\":\"the named target ship must resolve before installation\"}");
                return;
            }
            dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.holdOnDeck(player, args[1],
                    coordinates[0], coordinates[1], coordinates[2]);
            int before = ((dev.stannismod.stellurgy.integration.vs.DeckHeld) player).stellurgy$teleports();
            player.connection.setPlayerLocation(coordinates[3], coordinates[4], coordinates[5],
                    player.rotationYaw, player.rotationPitch);
            ProbeShared.send(sender, "{\"ok\":true,\"held\":"
                    + dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.isHeld(player)
                    + ",\"teleportsBefore\":" + before + ",\"teleportsAfter\":"
                    + ((dev.stannismod.stellurgy.integration.vs.DeckHeld) player).stellurgy$teleports() + "}");
            return;
        }
        if ("pin-in-place".equals(sub)) {
            // A crossing departure arms this intent before it has a destination craft.
            dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.pinInPlace(player);
            ProbeShared.send(sender, "{\"ok\":true,\"held\":"
                    + dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.isHeld(player) + "}");
            return;
        }
        if ("deck-hold".equals(sub)) {
            String heldFor = dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.heldShipId(player);
            ProbeShared.send(sender, "{\"held\":"
                    + dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.isHeld(player)
                    + ",\"heldFor\":" + (heldFor == null ? "null" : "\"" + ProbeShared.escapeJson(heldFor) + "\"")
                    + ",\"teleports\":" + ((dev.stannismod.stellurgy.integration.vs.DeckHeld) player).stellurgy$teleports()
                    + ",\"alive\":" + player.isEntityAlive() + ",\"dim\":" + player.dimension
                    + ",\"ridingEntityId\":" + (player.getRidingEntity() == null ? -1 : player.getRidingEntity().getEntityId())
                    + ",\"posX\":" + player.posX + ",\"posY\":" + player.posY + ",\"posZ\":" + player.posZ + "}");
            return;
        }
        if ("hold-on-deck".equals(sub) && args.length >= 5) {
            // /stellurgytest player hold-on-deck <shipUuid> <subX> <subY> <subZ> — arm the server's
            // declared deck hold for the player on that ship's SUBSPACE point, the one a crossing arms
            // at its arrival (DeckHold.Holds#holdOnDeck). An ARRANGEMENT verb: the hold's behaviour
            // from the next tick on is production's. The reply reads the hold back through production's
            // own answers.
            double hx = ProbeShared.parseDoubleOr(args[2], Double.NaN);
            double hy = ProbeShared.parseDoubleOr(args[3], Double.NaN);
            double hz = ProbeShared.parseDoubleOr(args[4], Double.NaN);
            if (Double.isNaN(hx) || Double.isNaN(hy) || Double.isNaN(hz)) {
                ProbeShared.send(sender, "{\"error\":\"subspace point must be three numbers\"}");
                return;
            }
            dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.holdOnDeck(player, args[1], hx, hy, hz);
            String heldFor = dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.heldShipId(player);
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"held\":" + dev.stannismod.stellurgy.Stellurgy.serverState().deckHolds.isHeld(player)
                    + ",\"heldFor\":" + (heldFor == null ? "null" : "\"" + heldFor + "\"") + "}");
            return;
        }
        if ("dismount".equals(sub)) {
            // /stellurgytest player dismount — dismount the player from any
            // ridden entity. Bridges the bot's lack of
            // "sneak input" by calling dismountRidingEntity server-side.
            net.minecraft.entity.Entity wasRiding = player.getRidingEntity();
            int wasRidingId = wasRiding == null ? -1 : wasRiding.getEntityId();
            // The headless test player has no connection, and a dismount ends in
            // setPositionAndUpdate, which writes to it: for that one call he is lent a connection
            // that goes nowhere, and it is taken away again.
            net.minecraft.network.NetHandlerPlayServer had = player.connection;
            try {
                if (had == null) {
                    new net.minecraft.network.NetHandlerPlayServer(server,
                            new net.minecraft.network.NetworkManager(
                                    net.minecraft.network.EnumPacketDirection.SERVERBOUND), player);
                }
                player.dismountRidingEntity();
            } finally {
                player.connection = had;
            }
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"wasRidingId\":" + wasRidingId
                    + ",\"ridingEntityIdNow\":" + (player.getRidingEntity() == null
                    ? -1 : player.getRidingEntity().getEntityId()) + "}");
            return;
        }
        if ("bindings".equals(sub)) {
            // /stellurgytest player bindings — ask production what this player is currently bound to.
            // Read-only: the reader and the releaser walk ONE list inside PlayerRelease, so this
            // cannot drift from what a release would report, and a witness with side effects would
            // be measuring its own footprint.
            ProbeShared.send(sender, "{\"ok\":true,\"bound\":" + ProbeShared.jsonStringArray(
                    dev.stannismod.stellurgy.Stellurgy.playerRelease().boundTo(player))
                    + "}");
            return;
        }
        if ("bind-aboard".equals(sub)) {
            // /stellurgytest player bind-aboard <shipUuid> — stamp a REAL aboard record, the same one the
            // boarding paths write. A ARRANGEMENT verb, deliberately separate from `space
            // aboard-tag`, which is the read-only witness and must stay one.
            //
            // Arranging the binding directly is honest for the release contract: that contract's
            // subject is "a bound player becomes unbound", not how he came to be bound — which is
            // another mechanic's contract, pinned by the boarding e2es.
            if (args.length < 2) {
                ProbeShared.send(sender, "{\"error\":\"usage: player bind-aboard <shipUuid> [spaceborne]\"}");
                return;
            }
            // `spaceborne` gives the record a cell, which is what makes a login treat him as having
            // been out in space — without one the login restore leaves the record alone.
            boolean spaceborne = args.length >= 3 && "spaceborne".equals(args[2]);
            dev.stannismod.stellurgy.space.ShipAboardTag.stamp(player,
                    dev.stannismod.stellurgy.space.ShipAboardTag.Aboard.standing(
                            java.util.UUID.fromString(args[1]),
                            spaceborne ? dev.stannismod.stellurgy.space.GalacticCoord
                                         .ofSectorLocal(0L, 0L, 0L, 0L, 0L, 0L) : null,
                            0.0, 0.0, 0.0));
            ProbeShared.send(sender, "{\"ok\":true,\"tagged\":" + (dev.stannismod.stellurgy.space.ShipAboardTag
                    .of(player) != null) + "}");
            return;
        }
        if ("load-from-file".equals(sub)) {
            // /stellurgytest player load-from-file — post the event a login fires once the player's save
            // has been read, for THIS player, so the login restore decides about him exactly as it
            // would on a real join. The headless tier has no join to make; the decision is the
            // subject, and it is made in the handler of this event.
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(
                    new net.minecraftforge.event.entity.player.PlayerEvent.LoadFromFile(player,
                            server.getDataDirectory(), player.getUniqueID().toString()));
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + player.dimension + "}");
            return;
        }
        if ("bind-grace".equals(sub)) {
            // /stellurgytest player bind-grace — open the post-transfer suit-check window, exactly as a
            // rocket dimension transfer does.
            dev.stannismod.stellurgy.atmosphere.RocketTransferGrace.stamp(
                    player, player.world.getTotalWorldTime());
            ProbeShared.send(sender, "{\"ok\":true,\"active\":"
                    + dev.stannismod.stellurgy.atmosphere.RocketTransferGrace.isActive(
                    player, player.world.getTotalWorldTime()) + "}");
            return;
        }
        if ("release".equals(sub)) {
            // /stellurgytest player release — call production's own PlayerRelease and report what every
            // subsystem let go of. The mod holds six independent per-player bindings and this is the
            // operation that undoes them; the probe adds nothing to it, which is the point — a reset
            // that cleared things only the probe knew about would be a second, private list.
            //
            // The dismount is separate and stays the caller's, exactly as PlayerRelease's javadoc
            // says: a mount is the player's own field rather than state a subsystem holds for him.
            java.util.List<String> released = dev.stannismod.stellurgy.Stellurgy
                    .playerRelease().toTheWorld(player);
            ProbeShared.send(sender, "{\"ok\":true,\"releasedCount\":" + released.size()
                    + ",\"released\":" + ProbeShared.jsonStringArray(released) + "}");
            return;
        }
        if ("riding-entity".equals(sub)) {
            // /stellurgytest player riding-entity — observability probe for
            // the player's current riding state.
            net.minecraft.entity.Entity riding = player.getRidingEntity();
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"ridingEntityId\":" + (riding == null ? -1 : riding.getEntityId())
                    + ",\"ridingEntityClass\":\""
                    + ProbeShared.escapeJson(riding == null ? "" : riding.getClass().getName())
                    + "\"}");
            return;
        }
        if ("exec-as-player".equals(sub) && args.length >= 1) {
            // /stellurgytest player exec-as-player <command-and-args...>
            //
            // runs a command via the server's command manager
            // with the bot's player as the sender. Used to drive /ar
            // player-equipped verbs (goto, giveStation, addTorch,
            // fillData, addSolidBlockOverride) which gate on "sender
            // instanceof Entity". The bot must already have op (use
            // op-self probe below).
            //
            // The whole rest of args[] is concatenated with spaces and
            // sent as a single command string (matching how chat-
            // command parsing works).
            StringBuilder cmd = new StringBuilder();
            for (int i = 1; i < args.length; i++) {
                if (i > 1) cmd.append(' ');
                cmd.append(args[i]);
            }
            int result = server.getCommandManager().executeCommand(player, cmd.toString());
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"command\":\"" + ProbeShared.escapeJson(cmd.toString()) + "\""
                    + ",\"result\":" + result
                    + ",\"playerDim\":" + player.world.provider.getDimension()
                    + ",\"playerPosX\":" + player.posX
                    + ",\"playerPosY\":" + player.posY
                    + ",\"playerPosZ\":" + player.posZ + "}");
            return;
        }
        if ("exec-as-named".equals(sub) && args.length >= 3) {
            // /stellurgytest player exec-as-named <playerName> <cmd...>
            //
            // Multi-client variant of exec-as-player — runs <cmd> with the
            // EntityPlayerMP named <playerName> as the command sender,
            // rather than the implicit players.get(0). Required for
            // moderator-fetch testing where the verb must be issued by a
            // specific connected player (the op moderator), not whoever
            // joined the server first.
            String targetName = args[1];
            net.minecraft.entity.player.EntityPlayerMP target =
                    server.getPlayerList().getPlayerByUsername(targetName);
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"no such player\",\"name\":\""
                        + ProbeShared.escapeJson(targetName) + "\"}");
                return;
            }
            StringBuilder cmd = new StringBuilder();
            for (int i = 2; i < args.length; i++) {
                if (i > 2) cmd.append(' ');
                cmd.append(args[i]);
            }
            int result = server.getCommandManager().executeCommand(target, cmd.toString());
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"player\":\"" + ProbeShared.escapeJson(targetName) + "\""
                    + ",\"command\":\"" + ProbeShared.escapeJson(cmd.toString()) + "\""
                    + ",\"result\":" + result
                    + ",\"playerDim\":" + target.world.provider.getDimension()
                    + ",\"playerPosX\":" + target.posX
                    + ",\"playerPosY\":" + target.posY
                    + ",\"playerPosZ\":" + target.posZ + "}");
            return;
        }
        if ("riding-of".equals(sub) && args.length >= 2) {
            // /stellurgytest player riding-of <playerName> — what the SERVER holds for this player's mount.
            //
            // The counterpart to the harness's `report_riding_entity`, which reads
            // `Minecraft.getMinecraft().player.getRidingEntity()` — the CLIENT's view, and the only
            // view any scenario here had. A client that says "not riding" is produced BOTH by a
            // server that dismounted him and by a server that still has him seated on a mount the
            // client never learned about, and those are different faults: one is a mechanic
            // releasing a rider, the other is entity tracking. Measured 2026-09-07: the mount
            // reports success, the client says not riding ten ticks later, and the dummy is alive on
            // the server — which rules out every Stellurgy dismount path (they all kill the dummy) and
            // leaves exactly this question unanswered.
            //
            // Reports the mount's own passenger list too, because "he is not riding it" and "it
            // carries nobody" can disagree, and a one-sided answer would hide a half-broken ride.
            String ridingName = args[1];
            net.minecraft.entity.player.EntityPlayerMP who =
                    server.getPlayerList().getPlayerByUsername(ridingName);
            if (who == null) {
                ProbeShared.send(sender, "{\"error\":\"no such player\",\"name\":\""
                        + ProbeShared.escapeJson(ridingName) + "\"}");
                return;
            }
            net.minecraft.entity.Entity ridden = who.getRidingEntity();
            StringBuilder r = new StringBuilder("{\"ok\":true,\"riding\":")
                    .append(ridden != null)
                    .append(",\"playerDim\":").append(who.world.provider.getDimension());
            if (ridden != null) {
                r.append(",\"entityId\":").append(ridden.getEntityId())
                        .append(",\"entityClass\":\"").append(ProbeShared.escapeJson(ridden.getClass().getName()))
                        .append("\",\"entityDead\":").append(ridden.isDead)
                        .append(",\"entityDim\":").append(ridden.world.provider.getDimension())
                        .append(",\"passengers\":").append(ridden.getPassengers().size());
            }
            ProbeShared.send(sender, r.append("}").toString());
            return;
        }
        if ("position-of".equals(sub) && args.length >= 2) {
            // /stellurgytest player position-of <playerName>
            //
            // Observability companion to exec-as-named — read a named
            // player's dim + coords without dispatching any command.
            // Used in moderator-fetch tests to verify the FETCH TARGET's
            // post-fetch position (the moderator's own position is
            // visible via exec-as-named's response payload).
            String targetName = args[1];
            net.minecraft.entity.player.EntityPlayerMP target =
                    server.getPlayerList().getPlayerByUsername(targetName);
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"no such player\",\"name\":\""
                        + ProbeShared.escapeJson(targetName) + "\"}");
                return;
            }
            // playerDim is the world the entity is actually ticking in; playerDimField is the
            // entity's own dimension field. They are set separately and CAN disagree, and it is the
            // FIELD that Entity.writeToNBT persists - so a mismatch here means the player is saved
            // into a different dimension than the one he is standing in.
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"player\":\"" + ProbeShared.escapeJson(targetName) + "\""
                    + ",\"playerDim\":" + target.world.provider.getDimension()
                    + ",\"playerDimField\":" + target.dimension
                    + ",\"playerPosX\":" + target.posX
                    + ",\"playerPosY\":" + target.posY
                    + ",\"playerPosZ\":" + target.posZ + "}");
            return;
        }
        if ("op-named".equals(sub) && args.length >= 2) {
            // /stellurgytest player op-named <playerName> — elevate a specific
            // connected player to op level 4 by name. Multi-client
            // sibling of op-self (which always ops players.get(0)).
            String targetName = args[1];
            net.minecraft.entity.player.EntityPlayerMP target =
                    server.getPlayerList().getPlayerByUsername(targetName);
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"no such player\",\"name\":\""
                        + ProbeShared.escapeJson(targetName) + "\"}");
                return;
            }
            server.getPlayerList().addOp(target.getGameProfile());
            ProbeShared.send(sender, "{\"ok\":true,\"opped\":true,\"playerName\":\""
                    + ProbeShared.escapeJson(target.getName()) + "\"}");
            return;
        }
        if ("op-self".equals(sub)) {
            // /stellurgytest player op-self — elevate the bot's player to op
            // level 4 in the server's PlayerList. Reset by removing
            // from ops after the test (via deop-self).
            server.getPlayerList().addOp(player.getGameProfile());
            ProbeShared.send(sender, "{\"ok\":true,\"opped\":true"
                    + ",\"playerName\":\"" + ProbeShared.escapeJson(player.getName()) + "\"}");
            return;
        }
        if ("deop-self".equals(sub)) {
            server.getPlayerList().removeOp(player.getGameProfile());
            ProbeShared.send(sender, "{\"ok\":true,\"opped\":false}");
            return;
        }
        if ("inventory-contains".equals(sub) && args.length >= 2) {
            // /stellurgytest player inventory-contains <item-registry-name>
            //
            // Returns true if the bot's main inventory has at least one
            // ItemStack of the given item. Used by /ar giveStation
            // positive test to verify the chip was added.
            String registryName = args[1];
            net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation(registryName));
            int count = 0;
            for (int i = 0; i < player.inventory.getSizeInventory(); i++) {
                net.minecraft.item.ItemStack stack = player.inventory.getStackInSlot(i);
                if (!stack.isEmpty() && stack.getItem().getRegistryName() != null
                        && stack.getItem().getRegistryName().toString().equals(registryName)) {
                    count += stack.getCount();
                }
            }
            ProbeShared.send(sender, "{\"ok\":true"
                    + ",\"item\":\"" + ProbeShared.escapeJson(registryName) + "\""
                    + ",\"count\":" + count + "}");
            return;
        }
        if ("give-held".equals(sub) && args.length >= 2) {
            // /stellurgytest player give-held <item-registry-name>
            //
            // Equip the named item in the player's main hand. Used to
            // set up the /ar addTorch / fillData positive paths which
            // require a specific held item.
            String registryName = args[1];
            net.minecraft.item.Item item =
                    net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS
                            .getValue(new ResourceLocation(registryName));
            if (item == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown item\",\"name\":\""
                        + ProbeShared.escapeJson(registryName) + "\"}");
                return;
            }
            player.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND,
                    new net.minecraft.item.ItemStack(item));
            ProbeShared.send(sender, "{\"ok\":true,\"held\":\"" + ProbeShared.escapeJson(registryName) + "\"}");
            return;
        }
        if ("drive-ridden-entity".equals(sub) && args.length >= 3) {
            // /stellurgytest player drive-ridden-entity <moveForward> <ticks>
            //
            // composite probe that re-applies
            // player.moveForward immediately before each entity.onUpdate
            // call. The standalone set-move-forward probe is racy in
            // testClient because the bot client's CPacketInput stream
            // resets the field between probe round-trips. This probe
            // keeps the field stable across the whole tick burst by
            // setting it inline.
            float forward = (float) ProbeShared.parseDoubleOr(args[1], 0.0);
            int ticks = Math.max(1, ProbeShared.parseIntOr(args[2], 1));
            net.minecraft.entity.Entity ridden = player.getRidingEntity();
            if (ridden == null) {
                ProbeShared.send(sender, "{\"error\":\"player not riding any entity\"}");
                return;
            }
            int ticked = 0;
            for (int i = 0; i < ticks; i++) {
                if (ridden.isDead) break;
                player.moveForward = forward;
                ridden.onUpdate();
                ticked++;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"ticked\":" + ticked
                    + ",\"moveForward\":" + player.moveForward
                    + ",\"riddenIsDead\":" + ridden.isDead
                    + ",\"riddenPosX\":" + ridden.posX
                    + ",\"riddenPosY\":" + ridden.posY
                    + ",\"riddenPosZ\":" + ridden.posZ + "}");
            return;
        }
        if ("set-move-forward".equals(sub) && args.length >= 2) {
            // /stellurgytest player set-move-forward <value>
            //
            // set the player's moveForward input field
            // server-side. EntityHoverCraft.onUpdate reads
            // player.moveForward via getPassengerMovingForward; setting
            // it directly drives the throttle without needing client-
            // side W-key simulation (which our testClient ClientBot
            // does not support).
            float value = (float) ProbeShared.parseDoubleOr(args[1], 0.0);
            player.moveForward = value;
            ProbeShared.send(sender, "{\"ok\":true,\"moveForward\":" + player.moveForward + "}");
            return;
        }
        if ("equip-slot".equals(sub) && args.length >= 3) {
            // /stellurgytest player equip-slot <head|chest|legs|feet> <itemId|empty>
            //
            // ARRANGE: one armour slot of the player this verb resolves holds a FRESH stack of that item
            // (count 1, no tag), or nothing. For a scenario that must be able to say exactly which slots
            // a protection predicate is shown — the suit verbs above fill all four at once.
            net.minecraft.inventory.EntityEquipmentSlot slot;
            switch (args[1].toLowerCase(java.util.Locale.ROOT)) {
                case "head":
                    slot = net.minecraft.inventory.EntityEquipmentSlot.HEAD;
                    break;
                case "chest":
                    slot = net.minecraft.inventory.EntityEquipmentSlot.CHEST;
                    break;
                case "legs":
                    slot = net.minecraft.inventory.EntityEquipmentSlot.LEGS;
                    break;
                case "feet":
                    slot = net.minecraft.inventory.EntityEquipmentSlot.FEET;
                    break;
                default:
                    ProbeShared.send(sender, "{\"error\":\"unknown armour slot — head|chest|legs|feet\",\"slot\":\""
                            + ProbeShared.escapeJson(args[1]) + "\"}");
                    return;
            }
            net.minecraft.item.ItemStack stack = net.minecraft.item.ItemStack.EMPTY;
            if (!"empty".equalsIgnoreCase(args[2])) {
                net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(args[2]));
                if (item == null) {
                    ProbeShared.send(sender, "{\"error\":\"unknown item\",\"item\":\"" + ProbeShared.escapeJson(args[2]) + "\"}");
                    return;
                }
                stack = new net.minecraft.item.ItemStack(item);
            }
            player.setItemStackToSlot(slot, stack);
            net.minecraft.item.ItemStack worn = player.getItemStackFromSlot(slot);
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + ProbeShared.escapeJson(player.getName()) + "\",\"slot\":\""
                    + slot.getName() + "\",\"item\":\"" + (worn.isEmpty() ? "empty"
                    : ProbeShared.escapeJson(String.valueOf(worn.getItem().getRegistryName()))) + "\"}");
            return;
        }
        if ("fake-gamemode".equals(sub) && args.length >= 2) {
            // /stellurgytest player fake-gamemode <survival|creative|adventure|spectator>
            //
            // ARRANGE: the headless test player's game mode, set through his own interaction manager —
            // the half of EntityPlayerMP#setGameType that does not write to a connection, which this
            // player does not have. Re-applies the invulnerability ensure-fake gives him, because the
            // mode's capabilities reset it and a hurt that lands ends in a packet to a connection
            // that is not there. So a mode's FLAGS are what changes: isCreativeMode, isSpectator.
            if (probe.fakePlayer == null) {
                ProbeShared.send(sender, "{\"error\":\"no fake player — run ensure-fake first\"}");
                return;
            }
            net.minecraft.world.GameType type = net.minecraft.world.GameType.parseGameTypeWithDefault(
                    args[1].toLowerCase(java.util.Locale.ROOT), net.minecraft.world.GameType.NOT_SET);
            if (type == net.minecraft.world.GameType.NOT_SET) {
                ProbeShared.send(sender, "{\"error\":\"unknown game mode\",\"mode\":\"" + ProbeShared.escapeJson(args[1]) + "\"}");
                return;
            }
            probe.fakePlayer.interactionManager.setGameType(type);
            probe.fakePlayer.capabilities.disableDamage = true;
            ProbeShared.send(sender, "{\"ok\":true,\"mode\":\"" + probe.fakePlayer.interactionManager.getGameType().getName()
                    + "\",\"creative\":" + probe.fakePlayer.capabilities.isCreativeMode
                    + ",\"spectator\":" + probe.fakePlayer.isSpectator() + "}");
            return;
        }
        if ("clear-poison-dose".equals(sub)) {
            String key = dev.stannismod.stellurgy.atmosphere.hazard.Poisoning.DOSE_KEY;
            double before = player.getEntityData().getDouble(key);
            player.getEntityData().removeTag(key);
            ProbeShared.send(sender, "{\"ok\":true,\"doseBefore\":" + before
                    + ",\"doseAfter\":" + player.getEntityData().getDouble(key) + "}");
            return;
        }
        if ("clear-effects".equals(sub)) {
            int effectsBefore = player.getActivePotionEffects().size();
            boolean burningBefore = player.isBurning();
            player.clearActivePotions();
            player.extinguish();
            ProbeShared.send(sender, "{\"ok\":true,\"effectsBefore\":" + effectsBefore
                    + ",\"effectsAfter\":" + player.getActivePotionEffects().size()
                    + ",\"burningBefore\":" + burningBefore + ",\"burningAfter\":" + player.isBurning() + "}");
            return;
        }
        if ("set-poison-dose".equals(sub) && args.length == 2) {
            double dose = Double.parseDouble(args[1]);
            if (!Double.isFinite(dose)) {
                ProbeShared.send(sender, "{\"error\":\"dose must be finite\"}");
                return;
            }
            player.getEntityData().setDouble(dev.stannismod.stellurgy.atmosphere.hazard.Poisoning.DOSE_KEY, dose);
            ProbeShared.send(sender, "{\"ok\":true,\"doseLimitSeconds\":" + dose + "}");
            return;
        }
        if ("clear-armor".equals(sub)) {
            // /stellurgytest player clear-armor — empty all four armor slots.
            // Used by drain counter-tests where the player must be
            // bare-skinned in vacuum to observe the no-suit branch.
            for (net.minecraft.inventory.EntityEquipmentSlot s : new net.minecraft.inventory.EntityEquipmentSlot[]{
                    net.minecraft.inventory.EntityEquipmentSlot.HEAD,
                    net.minecraft.inventory.EntityEquipmentSlot.CHEST,
                    net.minecraft.inventory.EntityEquipmentSlot.LEGS,
                    net.minecraft.inventory.EntityEquipmentSlot.FEET}) {
                player.setItemStackToSlot(s, net.minecraft.item.ItemStack.EMPTY);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"player\":\""
                    + ProbeShared.escapeJson(player.getName()) + "\"}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown player subcommand — try inv-bypass <add|remove|status> | open-container | health | set-health <hp> | held-air | suit-diag | give-suit-chest [air] | equip-airsuit [air] | clear-armor | advancement <id> | advancement reset <id> | last-chat | chat-clear | try-seal-detect <dim> <x> <y> <z> | try-atm-analyze <dim> | try-hovercraft <dim> <px> <py> <pz> <yaw> <pitch> | try-biomechanger-rclick <dim>\"}");
    }


    // ── chat-tap ──────────────────────────────────────
    //
    // Bounded deque of translation keys (or unformatted text) captured
    // from outbound SPacketChat packets sent to tapped players. Tests
    // observe a player-visible chat message by:
    //   1) /stellurgytest player chat-clear           (drain stale entries)
    //   2) trigger production code that fires player.sendMessage(...)
    //   3) /stellurgytest player last-chat            (read head of deque)
    //
    // Capture happens at the Netty pipeline level so any production
    // path that eventually calls EntityPlayerMP.sendMessage(ITextComponent)
    // is observed — there's no production-side instrumentation to
    // forget to add.
    private final java.util.concurrent.ConcurrentLinkedDeque<String> chatLog =
            new java.util.concurrent.ConcurrentLinkedDeque<>();

    private static final String CHAT_TAP_HANDLER_NAME = "ar-test-chat-tap";

    private static final int CHAT_LOG_MAX = 64;


    private static io.netty.channel.Channel playerChannel(net.minecraft.entity.player.EntityPlayerMP player) {
        net.minecraft.network.NetworkManager nm = player.connection.netManager;
        java.lang.reflect.Field f;
        try {
            f = net.minecraft.network.NetworkManager.class.getDeclaredField("channel");
        } catch (NoSuchFieldException ignored) {
            try {
                f = net.minecraft.network.NetworkManager.class.getDeclaredField("field_150746_c");
            } catch (NoSuchFieldException nested) {
                return null;
            }
        }
        f.setAccessible(true);
        try {
            return (io.netty.channel.Channel) f.get(nm);
        } catch (IllegalAccessException e) {
            return null;
        }
    }


    private void installChatTap(net.minecraft.entity.player.EntityPlayerMP player) {
        // Idempotency is keyed on the live channel's pipeline rather than
        // a per-UUID flag because the FG6 client harness may reconnect
        // mid-suite (new channel, same UUID); a UUID-set would then leave
        // the new channel untapped.
        io.netty.channel.Channel ch = playerChannel(player);
        if (ch == null) return;
        if (ch.pipeline().get(CHAT_TAP_HANDLER_NAME) != null) return;
        // addLast: in Netty, outbound events flow tail->head, so addLast
        // puts us at the very source of outbound writes — we see the
        // SPacketChat BEFORE the PacketEncoder serializes it to a ByteBuf.
        // (addFirst would put us last on outbound, after encoding, where
        // `msg instanceof SPacketChat` is always false.)
        ch.pipeline().addLast(CHAT_TAP_HANDLER_NAME,
                new io.netty.channel.ChannelOutboundHandlerAdapter() {
                    @Override
                    public void write(io.netty.channel.ChannelHandlerContext ctx,
                                      Object msg,
                                      io.netty.channel.ChannelPromise promise) throws Exception {
                        if (msg instanceof net.minecraft.network.play.server.SPacketChat) {
                            net.minecraft.util.text.ITextComponent comp =
                                    readSPacketChatComponent((net.minecraft.network.play.server.SPacketChat) msg);
                            if (comp != null) {
                                String key = componentKey(comp);
                                // Drop command-echo broadcasts ("Player issued
                                // server command: /stellurgytest …"). Every /stellurgytest
                                // call triggers one of these, which would
                                // otherwise drown the player-visible chat the
                                // tests want to observe. startsWith because
                                // componentKey now joins nested translation
                                // keys with "|" — the announcement carries the
                                // player name + raw command as nested args, so
                                // the captured key will be e.g.
                                // "chat.type.announcement|...".
                                if (key != null && !key.startsWith("chat.type.announcement")) {
                                    chatLog.offerFirst(key);
                                    while (chatLog.size() > CHAT_LOG_MAX) chatLog.pollLast();
                                }
                            }
                        }
                        super.write(ctx, msg, promise);
                    }
                });
    }


    // SPacketChat exposes its component as `getChatComponent()` in MCP
    // mappings, `func_148915_a()` in SRG. The deobf transformer is not
    // applied to the testClient runtime classpath, so calling the MCP
    // name compiles but throws NoSuchMethodError at run time. Resolve
    // the method reflectively, caching the lookup, and fall back to
    // direct field access if neither name is available.
    private volatile java.lang.reflect.Method spacketChatGetComponent;

    private volatile boolean spacketChatLookupDone;

    private volatile java.lang.reflect.Field spacketChatComponentField;


    private net.minecraft.util.text.ITextComponent readSPacketChatComponent(
            net.minecraft.network.play.server.SPacketChat pkt) {
        if (!spacketChatLookupDone) {
            synchronized (probe) {
                if (!spacketChatLookupDone) {
                    for (String name : new String[]{"getChatComponent", "func_148915_a"}) {
                        try {
                            java.lang.reflect.Method m =
                                    net.minecraft.network.play.server.SPacketChat.class.getMethod(name);
                            if (net.minecraft.util.text.ITextComponent.class.isAssignableFrom(m.getReturnType())) {
                                m.setAccessible(true);
                                spacketChatGetComponent = m;
                                break;
                            }
                        } catch (NoSuchMethodException ignored) { /* try next */ }
                    }
                    if (spacketChatGetComponent == null) {
                        for (String fname : new String[]{"chatComponent", "field_148919_a"}) {
                            try {
                                java.lang.reflect.Field f =
                                        net.minecraft.network.play.server.SPacketChat.class.getDeclaredField(fname);
                                f.setAccessible(true);
                                spacketChatComponentField = f;
                                break;
                            } catch (NoSuchFieldException ignored) { /* try next */ }
                        }
                    }
                    spacketChatLookupDone = true;
                }
            }
        }
        try {
            if (spacketChatGetComponent != null) {
                return (net.minecraft.util.text.ITextComponent) spacketChatGetComponent.invoke(pkt);
            }
            if (spacketChatComponentField != null) {
                return (net.minecraft.util.text.ITextComponent) spacketChatComponentField.get(pkt);
            }
        } catch (ReflectiveOperationException ignored) { /* fall through */ }
        return null;
    }


    /**
     * Returns a stable handle for a chat component without rendering it
     * through the i18n table. For a plain TextComponentTranslation we
     * emit just the key (e.g. {@code msg.sealdetector.sealed}). For a
     * composite translation whose key has %s placeholders filled by
     * child translations (e.g. AtmosphereAnalzer's
     * {@code "%s %s %s"} wrapping {@code msg.atmanal.atmtype} + atmType
     * name + pressure), we recursively walk the format args + siblings
     * and join every nested translation key with {@code |}. Result:
     * {@code "%s %s %s|msg.atmanal.atmtype|air"} — tests can pin on
     * presence of any inner key without depending on i18n output.
     * Falls back to unformatted text when no translations are found.
     */
    private static String componentKey(net.minecraft.util.text.ITextComponent comp) {
        StringBuilder sb = new StringBuilder();
        collectTranslationKeys(comp, sb);
        if (sb.length() > 0) return sb.toString();
        return comp.getUnformattedComponentText();
    }


    private static void collectTranslationKeys(net.minecraft.util.text.ITextComponent comp, StringBuilder sb) {
        if (comp == null) return;
        if (comp instanceof net.minecraft.util.text.TextComponentTranslation) {
            net.minecraft.util.text.TextComponentTranslation tct =
                    (net.minecraft.util.text.TextComponentTranslation) comp;
            if (sb.length() > 0) sb.append('|');
            sb.append(tct.getKey());
            for (Object arg : tct.getFormatArgs()) {
                if (arg instanceof net.minecraft.util.text.ITextComponent) {
                    collectTranslationKeys((net.minecraft.util.text.ITextComponent) arg, sb);
                }
            }
        }
        for (net.minecraft.util.text.ITextComponent sib : comp.getSiblings()) {
            collectTranslationKeys(sib, sb);
        }
    }


    /**
     * Submits a no-op to the player's Netty event-loop and blocks for
     * it to run, ensuring any prior queued packet writes (and the
     * chat-tap's deque mutation) have executed before we read.
     */
    private static void flushPlayerChannel(net.minecraft.entity.player.EntityPlayerMP player) {
        io.netty.channel.Channel ch = playerChannel(player);
        if (ch == null) return;
        try {
            ch.eventLoop().submit(() -> null)
                    .get(500, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
            // best-effort; tests have their own retry/wait loop
        }
    }


    /**
     * {@code msg.sealdetector.notsealmat} &rarr; {@code notsealmat}. Returns
     * null when the key doesn't carry the SealDetector prefix. Lets
     * tests assert on a clean branch name without re-parsing the key.
     */
    private static String stripBranchPrefix(String key) {
        if (key == null) return null;
        final String prefix = "msg.sealdetector.";
        if (key.startsWith(prefix)) return key.substring(prefix.length());
        return null;
    }

    // Generic block-state probe ---------------------------------------


    /**
     * Test-only cross-dim teleport: /stellurgytest tp &lt;dim&gt; [player-name].
     *
     * <p>Bypasses {@code /stellurgy goto} (which gates on
     * {@code sender instanceof Entity} and isn't reachable from a server
     * console driving the harness). Runs the same
     * {@code PlayerList.transferPlayerToDimension} path goto eventually uses,
     * so {@code PlayerChangedDimensionEvent} fires and downstream listeners
     * (e.g. {@code PlanetWeatherEventHandler.syncToPlayer}) are exercised
     * exactly as they would be in normal gameplay.</p>
     *
     * <p>Player defaults to the first connected player when omitted — handy
     * for client-E2E tests that run a single player whose name is generated
     * (FG6's legacydev assigns a random "Player###").</p>
     */
    void handleTp(net.minecraft.server.MinecraftServer server,
                          ICommandSender sender, String[] args) {
        if (args.length < 1) {
            ProbeShared.send(sender, "{\"error\":\"usage: /stellurgytest tp <dim> [player]\"}");
            return;
        }
        int dim = ProbeShared.parseIntOr(args[0], Integer.MIN_VALUE);
        if (dim == Integer.MIN_VALUE) {
            ProbeShared.send(sender, "{\"error\":\"invalid dim id\",\"value\":\"" + args[0] + "\"}");
            return;
        }
        net.minecraft.entity.player.EntityPlayerMP target = null;
        if (args.length >= 2) {
            target = server.getPlayerList().getPlayerByUsername(args[1]);
            if (target == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown player\",\"name\":\"" + args[1] + "\"}");
                return;
            }
        } else {
            java.util.List<net.minecraft.entity.player.EntityPlayerMP> players = server.getPlayerList().getPlayers();
            if (players.isEmpty()) {
                ProbeShared.send(sender, "{\"error\":\"no players online\"}");
                return;
            }
            target = players.get(0);
        }
        if (!net.minecraftforge.common.DimensionManager.isDimensionRegistered(dim)) {
            ProbeShared.send(sender, "{\"error\":\"dimension not registered\",\"dim\":" + dim + "}");
            return;
        }
        net.minecraftforge.common.DimensionManager.keepDimensionLoaded(dim, true);
        if (net.minecraftforge.common.DimensionManager.getWorld(dim) == null) {
            net.minecraftforge.common.DimensionManager.initDimension(dim);
        }
        net.minecraft.world.WorldServer destWorld = server.getWorld(dim);
        if (destWorld == null) {
            ProbeShared.send(sender, "{\"error\":\"destination world failed to load\",\"dim\":" + dim + "}");
            return;
        }
        int fromDim = target.world.provider.getDimension();
        server.getPlayerList().transferPlayerToDimension(target, dim,
                new dev.stannismod.stellurgy.world.util.TeleporterSeekBlock(destWorld.getSpawnPoint()));
        ProbeShared.send(sender, "{\"ok\":true,\"player\":\"" + target.getName() + "\",\"fromDim\":"
                + fromDim + ",\"toDim\":" + dim + "}");
    }

}