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
 * Entity verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class EntityVerbs {
    private final TestProbeCommand probe;

    EntityVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * {@code /stellurgytest entity registry} — does every modded entity survive the trip a receiving
     * client makes?
     *
     * <p>A modded entity is not spawned to the client by its registry name. The server writes
     * {@code (modId, per-mod network id)} into the FML spawn message, and the client resolves that
     * pair back to a class by walking that mod's registration list and taking the FIRST entry
     * carrying the id. Two entities registered under the SAME mod container with the SAME network
     * id are therefore indistinguishable on the wire: the client builds whichever one registered
     * first — for BOTH of them — and then applies the sender's data-watcher entries to it by slot
     * index, with no type check anywhere on the path. Whoever reads that slot casts and dies.</p>
     *
     * <p>This reports every registered entity whose own id resolves back to a DIFFERENT
     * registration, so a collision surfaces as a listed mismatch instead of a class-cast crash in
     * play. {@code mismatchCount} is the assertion surface; {@code checked} is there so an empty
     * scan cannot read as a pass.</p>
     */
    private void handleEntityRegistry(ICommandSender sender) {
        StringBuilder out = new StringBuilder();
        int checked = 0;
        int mismatches = 0;
        for (net.minecraftforge.fml.common.registry.EntityEntry entry
                : net.minecraftforge.fml.common.registry.ForgeRegistries.ENTITIES) {
            Class<? extends net.minecraft.entity.Entity> clazz = entry.getEntityClass();
            if (clazz == null) {
                continue;
            }
            net.minecraftforge.fml.common.registry.EntityRegistry.EntityRegistration owned =
                    net.minecraftforge.fml.common.registry.EntityRegistry.instance()
                            .lookupModSpawn(clazz, false);
            if (owned == null) {
                continue; // vanilla spawning: never routed through the FML spawn message
            }
            checked++;
            net.minecraftforge.fml.common.registry.EntityRegistry.EntityRegistration resolved =
                    net.minecraftforge.fml.common.registry.EntityRegistry.instance()
                            .lookupModSpawn(owned.getContainer(), owned.getModEntityId());
            if (resolved != null
                    && resolved.getRegistryName().equals(owned.getRegistryName())) {
                continue;
            }
            if (mismatches > 0) {
                out.append(',');
            }
            mismatches++;
            out.append("{\"name\":\"")
                    .append(ProbeShared.escapeJson(String.valueOf(owned.getRegistryName())))
                    .append("\",\"modId\":\"")
                    .append(ProbeShared.escapeJson(owned.getContainer() == null
                            ? "?" : owned.getContainer().getModId()))
                    .append("\",\"networkId\":").append(owned.getModEntityId())
                    .append(",\"resolvesTo\":\"")
                    .append(ProbeShared.escapeJson(resolved == null
                            ? "<none>" : String.valueOf(resolved.getRegistryName())))
                    .append("\"}");
        }
        ProbeShared.send(sender, "{\"ok\":true,\"checked\":" + checked
                + ",\"mismatchCount\":" + mismatches
                + ",\"mismatches\":[" + out + "]}");
    }


    /**
     * {@code /stellurgytest entity spawn <dim> <x> <y> <z> <entityRegistryName>} —
     * spawns an entity by its registry name (e.g.
     * {@code stellurgy:hovercraft}). Returns the spawned entity id, or
     * an error if the entity class doesn't have a {@code (World,double,double,double)}
     * or {@code (World)} ctor.
     * <p>
     * {@code /stellurgytest entity info <dim> <entityId>} — reports the entity's
     * class + position + alive state.
     * <p>
     * {@code /stellurgytest entity near <dim> <x> <y> <z> <radius> [classContains]} — the server-side
     * twin of the client bot's entity report (id + class + position), for comparing the two
     * sides entity by entity.
     * <p>
     * {@code /stellurgytest entity interact <dim> <entityId>} — right-clicks the entity with an empty
     * main hand as a fake player, through {@code Entity#processInitialInteract}.
     * <p>
     * {@code /stellurgytest entity remove <dim> <entityIdOrUuid>} — marks one entity dead, addressed
     * by its current id or by the UUID that survives a chunk reload (see {@link #handleEntityRemove}).
     * <p>
     * {@code /stellurgytest entity registry} — round-trips every modded entity through the
     * resolution a receiving client performs, and reports the ones that come back as a
     * DIFFERENT entity (see {@link #handleEntityRegistry}).
     */
    void handleEntity(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length == 3 && "remove".equalsIgnoreCase(args[0])) {
            handleEntityRemove(server, sender, args);
            return;
        }
        if (args.length >= 1 && "registry".equalsIgnoreCase(args[0])) {
            handleEntityRegistry(sender);
            return;
        }
        if (args.length >= 6 && "spawn".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            double x = ProbeShared.parseDoubleOr(args[2], 0);
            double y = ProbeShared.parseDoubleOr(args[3], 0);
            double z = ProbeShared.parseDoubleOr(args[4], 0);
            String entityName = args[5];
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            Class<? extends net.minecraft.entity.Entity> clazz =
                    net.minecraft.entity.EntityList.getClass(new ResourceLocation(entityName));
            if (clazz == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown entity name\",\"name\":\""
                        + ProbeShared.escapeJson(entityName) + "\"}");
                return;
            }
            net.minecraft.entity.Entity entity;
            try {
                entity = spawnEntityReflectively(clazz, world, x, y, z, args);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"spawn failed: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage())
                        + "\"}");
                return;
            }
            // Pin tests: a freshly-spawned falling
            // block / TNT / minecart needs a force-loaded chunk under it,
            // otherwise the first onUpdate tick can early-out before any
            // mixin-injected gravity hook fires. We don't force-load here —
            // tests are expected to do so via the `chunk forceload` probe.
            boolean spawned = world.spawnEntity(entity);
            // Optional: drive N onUpdate ticks atomically in the same
            // probe call — used by mixin gravity pins that need to
            // observe motionY/posY accumulation BEFORE the natural
            // server tick gets a chance to setDead the entity (vanilla
            // EntityFallingBlock + co. have aggressive auto-setDead
            // logic on the very next worldTick). The 7th arg (after the
            // entity name) names the IBlockState for FallingBlock-style
            // ctors; an 8th arg requests that many immediate ticks.
            int extraTicks = args.length >= 8 ? Math.max(0, ProbeShared.parseIntOr(args[7], 0)) : 0;
            int ticked = 0;
            if (spawned && extraTicks > 0) {
                for (int i = 0; i < extraTicks; i++) {
                    if (entity.isDead) break;
                    entity.onUpdate();
                    ticked++;
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"spawned\":" + spawned
                    + ",\"entityId\":" + entity.getEntityId()
                    + ",\"entityClass\":\"" + ProbeShared.escapeJson(entity.getClass().getName()) + "\""
                    + ",\"ticked\":" + ticked
                    + ",\"isDead\":" + entity.isDead
                    + ",\"motionY\":" + entity.motionY
                    + ",\"posY\":" + entity.posY + "}");
            return;
        }
        if (args.length >= 4 && "ride".equalsIgnoreCase(args[0])) {
            // entity ride <dim> <riderId> <mountId> — put one entity on another as its rider, the state a
            // saddled pig or a boat leads to, for a mount no player can steer (a cow, a stand on it).
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            net.minecraft.entity.Entity rider = world == null ? null : world.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            net.minecraft.entity.Entity mount = world == null ? null : world.getEntityByID(ProbeShared.parseIntOr(args[3], -1));
            if (rider == null || mount == null) {
                ProbeShared.send(sender, "{\"error\":\"no such rider or mount\"}");
                return;
            }
            boolean riding = rider.startRiding(mount, true);
            ProbeShared.send(sender, "{\"ok\":true,\"riding\":" + riding + ",\"riderId\":" + rider.getEntityId()
                    + ",\"mountId\":" + mount.getEntityId() + "}");
            return;
        }
        if (args.length >= 3 && "interact".equalsIgnoreCase(args[0])) {
            // entity interact <dim> <entityId> — a right-click on the entity with an empty main hand,
            // by a fake player: the call vanilla makes for a player's right-click on an entity
            // (Entity#processInitialInteract). For ARRANGING a state an entity's interaction leads to
            // on a server with no real player; the reply says whether the entity consumed the click.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (entity == null) {
                ProbeShared.send(sender, "{\"error\":\"no such entity\",\"entityId\":" + id + "}");
                return;
            }
            net.minecraftforge.common.util.FakePlayer player =
                    net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world);
            boolean consumed = entity.processInitialInteract(player, net.minecraft.util.EnumHand.MAIN_HAND);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"entityClass\":\"" + ProbeShared.escapeJson(entity.getClass().getName()) + "\""
                    + ",\"consumed\":" + consumed + "}");
            return;
        }
        if (args.length >= 6 && "near".equalsIgnoreCase(args[0])) {
            // entity near <dim> <x> <y> <z> <radius> [classContains]
            // The SERVER-side twin of the client bot's entity report: same shape
            // (id + class + position), so a client e2e can compare the two sides
            // ENTITY BY ID and catch one that arrives at the client as another class.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            double x = ProbeShared.parseDoubleOr(args[2], 0);
            double y = ProbeShared.parseDoubleOr(args[3], 0);
            double z = ProbeShared.parseDoubleOr(args[4], 0);
            double radius = ProbeShared.parseDoubleOr(args[5], 64);
            String needle = args.length >= 7 ? args[6] : "";
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            StringBuilder list = new StringBuilder();
            int found = 0;
            for (net.minecraft.entity.Entity entity : world.loadedEntityList) {
                if (!needle.isEmpty() && !entity.getClass().getName().contains(needle)) {
                    continue;
                }
                double dx = entity.posX - x, dy = entity.posY - y, dz = entity.posZ - z;
                if (dx * dx + dy * dy + dz * dz > radius * radius) {
                    continue;
                }
                if (found > 0) {
                    list.append(',');
                }
                found++;
                list.append("{\"id\":").append(entity.getEntityId())
                        .append(",\"class\":\"").append(ProbeShared.escapeJson(entity.getClass().getName()))
                        .append("\",\"x\":").append(entity.posX)
                        .append(",\"y\":").append(entity.posY)
                        .append(",\"z\":").append(entity.posZ).append('}');
            }
            ProbeShared.send(sender, "{\"ok\":true,\"count\":" + found + ",\"entities\":[" + list + "]}");
            return;
        }
        if (args.length >= 3 && "info".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (entity == null) {
                ProbeShared.send(sender, "{\"isAlive\":false,\"entityId\":" + id + "}");
                return;
            }
            ProbeShared.send(sender, "{\"isAlive\":true,\"entityId\":" + id
                    + ",\"uuid\":\"" + entity.getUniqueID() + "\""
                    + ",\"entityClass\":\"" + ProbeShared.escapeJson(entity.getClass().getName()) + "\""
                    + ",\"posX\":" + entity.posX
                    + ",\"posY\":" + entity.posY
                    + ",\"posZ\":" + entity.posZ
                    + ",\"motionX\":" + entity.motionX
                    + ",\"motionY\":" + entity.motionY
                    + ",\"motionZ\":" + entity.motionZ
                    + ",\"hasNoGravity\":" + entity.hasNoGravity()
                    + ",\"fallDistance\":" + entity.fallDistance
                    // How many updates the entity has had: the only way to tell an entity that
                    // SURVIVED its updates from one whose world never updated it.
                    + ",\"ticksExisted\":" + entity.ticksExisted
                    // An item's stack size: two items that merged leave one alive carrying both.
                    + (entity instanceof net.minecraft.entity.item.EntityItem
                            ? ",\"itemCount\":" + ((net.minecraft.entity.item.EntityItem) entity).getItem().getCount()
                            : "")
                    + probe.celestial.livingFields(entity)
                    + ",\"isDead\":" + entity.isDead + "}");
            return;
        }
        if (args.length >= 4 && "set-fall-distance".equalsIgnoreCase(args[0])) {
            // entity set-fall-distance <dim> <entityId> <amount>
            // set ANY entity's fallDistance (sibling of the
            // player-only `player set-fall-distance`). Lets the gravity-
            // controller test seed a non-zero fallDistance on a no-gravity
            // entity so the controller's in-radius reset is observable.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            float amt = (float) ProbeShared.parseDoubleOr(args[3], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (entity == null) {
                ProbeShared.send(sender, "{\"error\":\"entity not found\",\"entityId\":" + id + "}");
                return;
            }
            entity.fallDistance = amt;
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"fallDistance\":" + entity.fallDistance + "}");
            return;
        }
        if (args.length >= 6 && "set-motion".equalsIgnoreCase(args[0])) {
            // entity set-motion <dim> <entityId> <mx> <my> <mz>
            // give an entity a velocity so a shield can see it moving inward and deflect it (the
            // absorb path keys on inward radial motion, so a stationary entity is never repelled).
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            double mx = ProbeShared.parseDoubleOr(args[3], 0);
            double my = ProbeShared.parseDoubleOr(args[4], 0);
            double mz = ProbeShared.parseDoubleOr(args[5], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (entity == null) {
                ProbeShared.send(sender, "{\"error\":\"entity not found\",\"entityId\":" + id + "}");
                return;
            }
            entity.motionX = mx;
            entity.motionY = my;
            entity.motionZ = mz;
            entity.velocityChanged = true;
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id + ",\"motionX\":" + entity.motionX
                    + ",\"motionY\":" + entity.motionY + ",\"motionZ\":" + entity.motionZ + "}");
            return;
        }
        if (args.length >= 4 && "ignite".equalsIgnoreCase(args[0])) {
            // entity ignite <dim> <entityId> <seconds> - set an entity on fire. A burning animal
            // PANICS (EntityAIPanic runs on isBurning alone), which is the one way to make a mob
            // move itself on the next tick without a player or another mob to react to.
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            net.minecraft.entity.Entity entity = world == null ? null : world.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            if (entity == null) {
                ProbeShared.send(sender, "{\"error\":\"entity not found\"}");
                return;
            }
            entity.setFire(ProbeShared.parseIntOr(args[3], 1));
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entity.getEntityId() + ",\"burning\":"
                    + entity.isBurning() + "}");
            return;
        }
        if (args.length >= 4 && "set-no-gravity".equalsIgnoreCase(args[0])) {
            // entity set-no-gravity <dim> <entityId> <true|false>
            // pin an entity in mid-air so neither vanilla
            // falling physics nor an onGround landing mutates its
            // fallDistance between probe calls; the only thing that can
            // zero it is the gravity controller's update() loop.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            boolean noGravity = Boolean.parseBoolean(args[3]);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (entity == null) {
                ProbeShared.send(sender, "{\"error\":\"entity not found\",\"entityId\":" + id + "}");
                return;
            }
            entity.setNoGravity(noGravity);
            entity.motionX = 0;
            entity.motionY = 0;
            entity.motionZ = 0;
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"hasNoGravity\":" + entity.hasNoGravity() + "}");
            return;
        }
        if (args.length >= 5 && "add-effect".equalsIgnoreCase(args[0])) {
            // entity add-effect <dim> <entityId> <effect> <ticks> — give THIS living entity a potion
            // effect, the way a brewed potion does (addPotionEffect). The vanilla /effect command names
            // its target by selector, which picks whichever entity matches, not the scenario's own.
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            net.minecraft.entity.Entity entity = world == null ? null : world.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            if (!(entity instanceof net.minecraft.entity.EntityLivingBase)) {
                ProbeShared.send(sender, "{\"error\":\"no living entity with that id\"}");
                return;
            }
            net.minecraft.potion.Potion potion = net.minecraft.potion.Potion.getPotionFromResourceLocation(args[3]);
            if (potion == null) {
                ProbeShared.send(sender, "{\"error\":\"unknown effect\",\"effect\":\"" + ProbeShared.escapeJson(args[3]) + "\"}");
                return;
            }
            net.minecraft.entity.EntityLivingBase living = (net.minecraft.entity.EntityLivingBase) entity;
            living.addPotionEffect(new net.minecraft.potion.PotionEffect(potion, ProbeShared.parseIntOr(args[4], 0)));
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entity.getEntityId()
                    + ",\"active\":" + living.isPotionActive(potion) + "}");
            return;
        }
        if (args.length >= 6 && "set-pos".equalsIgnoreCase(args[0])) {
            // entity set-pos <dim> <entityIdOrUuid> <x> <y> <z>
            // relocate ANY entity the way a teleport does: through
            // setPositionAndUpdate, which writes the position and the
            // previous-tick position without routing through move(). That
            // distinction is the point of the verb rather than an accident of
            // it — move() is where the physics mod re-evaluates which ship an
            // entity is standing on, so a relocation that goes around it
            // leaves the entity's ship association exactly as it was, which is
            // what a vanilla teleport does to a player too. Reports the
            // position it actually landed at, so a caller can tell a
            // relocation that took from one the world undid.
            // The target takes the id OR the durable uuid, for the same reason `entity remove`
            // does: an id is reassigned when its chunk reloads, and the churn around a
            // discarded craft's claim is exactly when a scenario must reach a body it
            // seated earlier.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            String target = args[2];
            double px = ProbeShared.parseDoubleOr(args[3], 0);
            double py = ProbeShared.parseDoubleOr(args[4], 0);
            double pz = ProbeShared.parseDoubleOr(args[5], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = null;
            if (target.matches("-?\\d+")) {
                entity = world.getEntityByID(Integer.parseInt(target));
            } else {
                java.util.UUID uuid;
                try {
                    uuid = java.util.UUID.fromString(target);
                } catch (IllegalArgumentException notAnIdOrUuid) {
                    ProbeShared.send(sender, "{\"error\":\"not an entity id or uuid\",\"target\":\""
                            + ProbeShared.escapeJson(target) + "\"}");
                    return;
                }
                for (net.minecraft.entity.Entity candidate : world.loadedEntityList) {
                    if (uuid.equals(candidate.getUniqueID())) {
                        entity = candidate;
                        break;
                    }
                }
            }
            if (entity == null) {
                ProbeShared.send(sender, "{\"error\":\"entity not found\",\"target\":\""
                        + ProbeShared.escapeJson(target) + "\"}");
                return;
            }
            entity.setPositionAndUpdate(px, py, pz);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + entity.getEntityId()
                    + ",\"posX\":" + entity.posX
                    + ",\"posY\":" + entity.posY
                    + ",\"posZ\":" + entity.posZ + "}");
            return;
        }
        if (args.length >= 3 && "tick".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            int count = args.length >= 4 ? Math.max(1, ProbeShared.parseIntOr(args[3], 1)) : 1;
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (entity == null) {
                ProbeShared.send(sender, "{\"error\":\"entity not found\",\"entityId\":" + id + "}");
                return;
            }
            int ticked = 0;
            for (int i = 0; i < count; i++) {
                if (entity.isDead) break;
                entity.onUpdate();
                ticked++;
            }
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"requested\":" + count
                    + ",\"ticked\":" + ticked
                    + ",\"isDead\":" + entity.isDead
                    + ",\"motionY\":" + entity.motionY
                    + ",\"posY\":" + entity.posY + "}");
            return;
        }
        // /stellurgytest entity stamp-fluid <dim> <entityId> <key> <fluid> <amount> — EDITS an item
        // entity's stack: writes a fluid stack under <key> of its NBT, replacing what was there. For
        // arranging a stack nobody's play produces (a hand-edited one), never for its normal contents.
        if (args.length >= 6 && "stamp-fluid".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE));
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + args[1] + "}");
                return;
            }
            net.minecraft.entity.Entity found = world.getEntityByID(ProbeShared.parseIntOr(args[2], -1));
            net.minecraftforge.fluids.Fluid fluid = net.minecraftforge.fluids.FluidRegistry.getFluid(args[4]);
            if (!(found instanceof net.minecraft.entity.item.EntityItem) || fluid == null) {
                ProbeShared.send(sender, "{\"error\":\"no item entity or no such fluid\",\"entityId\":" + args[2]
                        + ",\"fluid\":\"" + ProbeShared.escapeJson(args[4]) + "\"}");
                return;
            }
            net.minecraft.entity.item.EntityItem item = (net.minecraft.entity.item.EntityItem) found;
            net.minecraft.item.ItemStack stack = item.getItem().copy();
            net.minecraft.nbt.NBTTagCompound tag = stack.hasTagCompound() ? stack.getTagCompound()
                    : new net.minecraft.nbt.NBTTagCompound();
            tag.setTag(args[3], new net.minecraftforge.fluids.FluidStack(fluid, ProbeShared.parseIntOr(args[5], 0))
                    .writeToNBT(new net.minecraft.nbt.NBTTagCompound()));
            stack.setTagCompound(tag);
            item.setItem(stack);
            ProbeShared.send(sender, "{\"ok\":true,\"item\":" + ProbeShared.droppedItemJson(item) + "}");
            return;
        }
        // scan a box around (cx,cy,cz) for EntityItem instances
        // and emit each one's registry name + count + position. Used to
        // pin recipe outputs that spawn as world entities (e.g. PlatePress
        // drops its output as an EntityItem next to the press).
        if (args.length >= 6 && "scan-items".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            double cx = ProbeShared.parseDoubleOr(args[2], 0);
            double cy = ProbeShared.parseDoubleOr(args[3], 0);
            double cz = ProbeShared.parseDoubleOr(args[4], 0);
            double radius = ProbeShared.parseDoubleOr(args[5], 1);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.util.math.AxisAlignedBB bb = new net.minecraft.util.math.AxisAlignedBB(
                    cx - radius, cy - radius, cz - radius,
                    cx + radius, cy + radius, cz + radius);
            java.util.List<net.minecraft.entity.item.EntityItem> items =
                    world.getEntitiesWithinAABB(net.minecraft.entity.item.EntityItem.class, bb);
            StringBuilder b = new StringBuilder("{\"ok\":true,\"count\":")
                    .append(items.size()).append(",\"items\":[");
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) b.append(',');
                net.minecraft.entity.item.EntityItem ei = items.get(i);
                net.minecraft.item.ItemStack stack = ei.getItem();
                ResourceLocation rn = stack.getItem().getRegistryName();
                b.append("{\"entityId\":").append(ei.getEntityId())
                        .append(",\"item\":\"").append(rn == null ? "null" : rn.toString())
                        .append("\",\"count\":").append(stack.getCount())
                        .append(",\"meta\":").append(stack.getMetadata())
                        // Whether the stack carries an NBT compound at all: two stacks of one item and
                        // meta merge only when their tags agree, so "no tag" is what lets a drop stack
                        // with a fresh one.
                        .append(",\"tagged\":").append(stack.hasTagCompound())
                        .append(",\"posX\":").append(ei.posX)
                        .append(",\"posY\":").append(ei.posY)
                        .append(",\"posZ\":").append(ei.posZ)
                        .append('}');
            }
            b.append("]}");
            ProbeShared.send(sender, b.toString());
            return;
        }
        // ── EntityElevatorCapsule probes ─────────────────────────────────
        //
        // The elevator capsule exposes four motion-state methods used by
        // RenderElevatorCapsule (client) and TileSpaceElevator (controller):
        // isAscending / isDescending / isInMotion / getStandTime. These
        // probes let testServer pin the contract that setCapsuleMotion(N)
        // -> flags reflect, plus that NBT round-trip preserves motionDir +
        // dst/src tile coordinates. Bridges what entity spawn + tick +
        // info already provide.
        if (args.length >= 3 && "capsule-state".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (!(entity instanceof dev.stannismod.stellurgy.entity.EntityElevatorCapsule)) {
                ProbeShared.send(sender, "{\"error\":\"entity not an EntityElevatorCapsule\",\"entityId\":" + id + "}");
                return;
            }
            dev.stannismod.stellurgy.entity.EntityElevatorCapsule cap =
                    (dev.stannismod.stellurgy.entity.EntityElevatorCapsule) entity;
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"isAscending\":" + cap.isAscending()
                    + ",\"isDescending\":" + cap.isDescending()
                    + ",\"isInMotion\":" + cap.isInMotion()
                    + ",\"standTime\":" + cap.getStandTime() + "}");
            return;
        }
        if (args.length >= 4 && "capsule-set-motion".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            int motion = ProbeShared.parseIntOr(args[3], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (!(entity instanceof dev.stannismod.stellurgy.entity.EntityElevatorCapsule)) {
                ProbeShared.send(sender, "{\"error\":\"entity not an EntityElevatorCapsule\",\"entityId\":" + id + "}");
                return;
            }
            dev.stannismod.stellurgy.entity.EntityElevatorCapsule cap =
                    (dev.stannismod.stellurgy.entity.EntityElevatorCapsule) entity;
            cap.setCapsuleMotion(motion);
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"motion\":" + motion + "}");
            return;
        }
        if (args.length >= 7 && "capsule-set-dst".equalsIgnoreCase(args[0])) {
            // capsule-set-dst <dim> <entityId> <dstDim> <dstX> <dstY> <dstZ>
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            int dstDim = ProbeShared.parseIntOr(args[3], 0);
            int dstX = ProbeShared.parseIntOr(args[4], 0);
            int dstY = ProbeShared.parseIntOr(args[5], 0);
            int dstZ = ProbeShared.parseIntOr(args[6], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (!(entity instanceof dev.stannismod.stellurgy.entity.EntityElevatorCapsule)) {
                ProbeShared.send(sender, "{\"error\":\"entity not an EntityElevatorCapsule\",\"entityId\":" + id + "}");
                return;
            }
            dev.stannismod.stellurgy.entity.EntityElevatorCapsule cap =
                    (dev.stannismod.stellurgy.entity.EntityElevatorCapsule) entity;
            cap.setDst(new dev.stannismod.stellurgy.util.DimensionBlockPosition(
                    dstDim,
                    new dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition(dstX, dstY, dstZ)));
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"dstDim\":" + dstDim
                    + ",\"dstX\":" + dstX + ",\"dstY\":" + dstY + ",\"dstZ\":" + dstZ + "}");
            return;
        }
        if (args.length >= 7 && "capsule-set-src".equalsIgnoreCase(args[0])) {
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            int srcDim = ProbeShared.parseIntOr(args[3], 0);
            int srcX = ProbeShared.parseIntOr(args[4], 0);
            int srcY = ProbeShared.parseIntOr(args[5], 0);
            int srcZ = ProbeShared.parseIntOr(args[6], 0);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (!(entity instanceof dev.stannismod.stellurgy.entity.EntityElevatorCapsule)) {
                ProbeShared.send(sender, "{\"error\":\"entity not an EntityElevatorCapsule\",\"entityId\":" + id + "}");
                return;
            }
            dev.stannismod.stellurgy.entity.EntityElevatorCapsule cap =
                    (dev.stannismod.stellurgy.entity.EntityElevatorCapsule) entity;
            cap.setSourceTile(new dev.stannismod.stellurgy.util.DimensionBlockPosition(
                    srcDim,
                    new dev.stannismod.stellurgy.libvulpes.util.HashedBlockPosition(srcX, srcY, srcZ)));
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"srcDim\":" + srcDim
                    + ",\"srcX\":" + srcX + ",\"srcY\":" + srcY + ",\"srcZ\":" + srcZ + "}");
            return;
        }
        if (args.length >= 3 && "capsule-nbt-roundtrip".equalsIgnoreCase(args[0])) {
            // Writes the capsule's current state via writeEntityToNBT into a
            // fresh NBTTagCompound, then constructs a peer capsule and reads
            // the NBT back. Emits the readback state so a test can assert
            // motionDir + dst/src survive the save/load cycle.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (!(entity instanceof dev.stannismod.stellurgy.entity.EntityElevatorCapsule)) {
                ProbeShared.send(sender, "{\"error\":\"entity not an EntityElevatorCapsule\",\"entityId\":" + id + "}");
                return;
            }
            dev.stannismod.stellurgy.entity.EntityElevatorCapsule src =
                    (dev.stannismod.stellurgy.entity.EntityElevatorCapsule) entity;
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            // writeEntityToNBT / readEntityFromNBT are protected on
            // EntityElevatorCapsule (vanilla Entity contract) — invoke
            // via reflection so we can drive a save/load cycle from this
            // probe without leaking a public hook into production.
            dev.stannismod.stellurgy.entity.EntityElevatorCapsule peer =
                    new dev.stannismod.stellurgy.entity.EntityElevatorCapsule(world);
            try {
                java.lang.reflect.Method write = net.minecraft.entity.Entity.class
                        .getDeclaredMethod("writeEntityToNBT", net.minecraft.nbt.NBTTagCompound.class);
                write.setAccessible(true);
                write.invoke(src, nbt);
                java.lang.reflect.Method read = net.minecraft.entity.Entity.class
                        .getDeclaredMethod("readEntityFromNBT", net.minecraft.nbt.NBTTagCompound.class);
                read.setAccessible(true);
                read.invoke(peer, nbt);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflective NBT round-trip failed: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage())
                        + "\"}");
                return;
            }
            StringBuilder b = new StringBuilder("{\"ok\":true,\"entityId\":")
                    .append(id)
                    .append(",\"nbtKeys\":[");
            java.util.Set<String> keys = nbt.getKeySet();
            int ki = 0;
            for (String k : keys) {
                if (ki++ > 0) b.append(',');
                b.append('"').append(ProbeShared.escapeJson(k)).append('"');
            }
            b.append("]")
                    .append(",\"peerIsAscending\":").append(peer.isAscending())
                    .append(",\"peerIsDescending\":").append(peer.isDescending())
                    .append(",\"peerIsInMotion\":").append(peer.isInMotion())
                    .append(",\"hasDstKey\":").append(nbt.hasKey("dstDimid"))
                    .append(",\"hasSrcKey\":").append(nbt.hasKey("srcDimid"))
                    .append(",\"motionDirNbt\":").append(nbt.getByte("motionDir"));
            if (nbt.hasKey("dstDimid")) {
                int[] dstLoc = nbt.getIntArray("dstLoc");
                b.append(",\"dstDim\":").append(nbt.getInteger("dstDimid"))
                        .append(",\"dstX\":").append(dstLoc[0])
                        .append(",\"dstY\":").append(dstLoc[1])
                        .append(",\"dstZ\":").append(dstLoc[2]);
            }
            if (nbt.hasKey("srcDimid")) {
                int[] srcLoc = nbt.getIntArray("srcLoc");
                b.append(",\"srcDim\":").append(nbt.getInteger("srcDimid"))
                        .append(",\"srcX\":").append(srcLoc[0])
                        .append(",\"srcY\":").append(srcLoc[1])
                        .append(",\"srcZ\":").append(srcLoc[2]);
            }
            b.append('}');
            ProbeShared.send(sender, b.toString());
            return;
        }
        if (args.length >= 3 && "rocket-nbt-roundtrip".equalsIgnoreCase(args[0])) {
            // Sets a canonical NON-default Free Flight state on the rocket, then
            // drives the real save path (writeEntityToNBT -> readEntityFromNBT,
            // via reflection) into a fresh peer and emits the peer's FF state, so
            // a test can pin that FF attitude / mode / assist / setpoint survive a
            // save/load cycle. Also emits a "legacy" readback (FF keys stripped)
            // so the missing-key defaults (identity quat, flight-assist ON) are
            // pinned. Guards the "saves must survive" invariant against a
            // read/write asymmetry that no other test would catch.
            int dim = ProbeShared.parseIntOr(args[1], Integer.MIN_VALUE);
            int id = ProbeShared.parseIntOr(args[2], -1);
            net.minecraft.world.WorldServer world = server.getWorld(dim);
            if (world == null) {
                ProbeShared.send(sender, "{\"error\":\"world not loaded\",\"dim\":" + dim + "}");
                return;
            }
            net.minecraft.entity.Entity entity = world.getEntityByID(id);
            if (!(entity instanceof EntityRocket)) {
                ProbeShared.send(sender, "{\"error\":\"entity not an EntityRocket\",\"entityId\":" + id + "}");
                return;
            }
            EntityRocket src = (EntityRocket) entity;
            dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat q =
                    dev.stannismod.stellurgy.api.FreeFlightPhysics.integrateBodyRates(
                            dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat.IDENTITY, 30, 45, 15);
            try {
                src.setFlightMode(dev.stannismod.stellurgy.api.RocketFlightMode.FREE_FLIGHT);
                java.lang.reflect.Field fq = EntityRocket.class.getDeclaredField("ffQuat");
                fq.setAccessible(true);
                fq.set(src, q);
                java.lang.reflect.Field ffa = EntityRocket.class.getDeclaredField("flightAssistOn");
                ffa.setAccessible(true);
                ffa.setBoolean(src, true);
                java.lang.reflect.Method sfs = EntityRocket.class.getDeclaredMethod(
                        "setFaSetpoint", double.class, double.class, double.class);
                sfs.setAccessible(true);
                sfs.invoke(src, 0.3d, -0.2d, 0.5d);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"probe setup failed: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }
            net.minecraft.nbt.NBTTagCompound nbt = new net.minecraft.nbt.NBTTagCompound();
            EntityRocket peer = new EntityRocket(world);
            EntityRocket legacyPeer = new EntityRocket(world);
            try {
                java.lang.reflect.Method write = net.minecraft.entity.Entity.class
                        .getDeclaredMethod("writeEntityToNBT", net.minecraft.nbt.NBTTagCompound.class);
                write.setAccessible(true);
                write.invoke(src, nbt);
                java.lang.reflect.Method read = net.minecraft.entity.Entity.class
                        .getDeclaredMethod("readEntityFromNBT", net.minecraft.nbt.NBTTagCompound.class);
                read.setAccessible(true);
                read.invoke(peer, nbt);
                // Legacy save: strip the FF-specific keys, keep everything else,
                // to exercise the missing-key default branches.
                net.minecraft.nbt.NBTTagCompound legacy = nbt.copy();
                legacy.removeTag("ffQuatW");
                legacy.removeTag("ffQuatX");
                legacy.removeTag("ffQuatY");
                legacy.removeTag("ffQuatZ");
                legacy.removeTag("flightAssistOn");
                legacy.removeTag("ffHasLeftGround");
                read.invoke(legacyPeer, legacy);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"error\":\"reflective NBT round-trip failed: "
                        + ProbeShared.escapeJson(e.getClass().getSimpleName() + ": " + e.getMessage()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat sq = src.getFfQuat();
            dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat pq = peer.getFfQuat();
            dev.stannismod.stellurgy.api.FreeFlightPhysics.Quat lq = legacyPeer.getFfQuat();
            ProbeShared.send(sender, "{\"ok\":true,\"entityId\":" + id
                    + ",\"srcMode\":\"" + src.getFlightMode().name() + "\""
                    + ",\"peerMode\":\"" + peer.getFlightMode().name() + "\""
                    + ",\"srcQuatW\":" + sq.w + ",\"srcQuatX\":" + sq.x
                    + ",\"srcQuatY\":" + sq.y + ",\"srcQuatZ\":" + sq.z
                    + ",\"peerQuatW\":" + pq.w + ",\"peerQuatX\":" + pq.x
                    + ",\"peerQuatY\":" + pq.y + ",\"peerQuatZ\":" + pq.z
                    + ",\"peerFaOn\":" + peer.isFlightAssistOn()
                    + ",\"peerFaFwd\":" + peer.getFaSetpointForward()
                    + ",\"peerFaRight\":" + peer.getFaSetpointRight()
                    + ",\"peerFaUp\":" + peer.getFaSetpointUp()
                    + ",\"legacyQuatW\":" + lq.w + ",\"legacyQuatX\":" + lq.x
                    + ",\"legacyQuatY\":" + lq.y + ",\"legacyQuatZ\":" + lq.z
                    + ",\"legacyFaOn\":" + legacyPeer.isFlightAssistOn() + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown entity subcommand — try spawn <dim> <x> <y> <z> <name> [block-id] | info <dim> <entityId> | tick <dim> <entityId> [count] | set-motion <dim> <entityId> <mx> <my> <mz> | scan-items <dim> <cx> <cy> <cz> <radius> | capsule-state <dim> <id> | capsule-set-motion <dim> <id> <value> | capsule-set-dst <dim> <id> <dstDim> <x> <y> <z> | capsule-set-src <dim> <id> <srcDim> <x> <y> <z> | capsule-nbt-roundtrip <dim> <id> | rocket-nbt-roundtrip <dim> <id>\"}");
    }

    /**
     * {@code /stellurgytest entity remove <dim> <target>} — marks one entity dead. {@code target}
     * is the entity's current id, or its UUID: a token that is not an integer is read as a UUID.
     *
     * <p>The UUID form exists because an entity id is REASSIGNED when its chunk reloads, so a
     * caller holding an id across a chunk save/load cycle — a rider seated on a craft whose claim
     * churns — finds a stranger or nobody where the body stands, while the UUID is the identity
     * that survives it. The UUID is resolved by scanning {@code loadedEntityList} rather than the
     * world's uuid index, so {@code found} answers whether a pass over the loaded list (a
     * crew-mass read, a near scan) could still see the body — the question a cleanup caller asks —
     * and not merely whether the world remembers the uuid.</p>
     *
     * <p>Both forms only MARK the entity dead, as the id form always has; the world's own next
     * tick takes it out of the loaded list.</p>
     */
    private void handleEntityRemove(MinecraftServer server, ICommandSender sender, String[] args) {
        net.minecraft.world.WorldServer world = server.getWorld(Integer.parseInt(args[1]));
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"world not loaded\"}");
            return;
        }
        String target = args[2];
        net.minecraft.entity.Entity body = null;
        if (target.matches("-?\\d+")) {
            body = world.getEntityByID(Integer.parseInt(target));
        } else {
            java.util.UUID uuid;
            try {
                uuid = java.util.UUID.fromString(target);
            } catch (IllegalArgumentException notAnIdOrUuid) {
                ProbeShared.send(sender, "{\"error\":\"not an entity id or uuid\",\"target\":\""
                        + ProbeShared.escapeJson(target) + "\"}");
                return;
            }
            for (net.minecraft.entity.Entity candidate : world.loadedEntityList) {
                if (uuid.equals(candidate.getUniqueID())) {
                    body = candidate;
                    break;
                }
            }
        }
        if (body != null) {
            body.setDead();
        }
        ProbeShared.send(sender, "{\"ok\":true,\"found\":" + (body != null) + "}");
    }


    /**
     * Reflective entity spawn helper that knows about three constructor
     * shapes seen on vanilla 1.12.2 entities used by pin
     * tests:
     *
     * <ol>
     *   <li>{@code (World, double, double, double, IBlockState)} —
     *       {@link net.minecraft.entity.item.EntityFallingBlock}. The
     *       block-state is taken from a 6th probe arg ({@code block-id});
     *       defaults to {@code minecraft:sand} when omitted.</li>
     *   <li>{@code (World, double, double, double)} — most ticking
     *       entities ({@code EntityTNTPrimed},
     *       {@code EntityMinecartEmpty}, ...).</li>
     *   <li>{@code (World)} — fall-through; setPosition is applied
     *       manually.</li>
     * </ol>
     */
    private static net.minecraft.entity.Entity spawnEntityReflectively(
            Class<? extends net.minecraft.entity.Entity> clazz,
            net.minecraft.world.WorldServer world,
            double x, double y, double z,
            String[] args) throws ReflectiveOperationException {
        // 1) FallingBlock-style ctor — needs an IBlockState.
        try {
            java.lang.reflect.Constructor<? extends net.minecraft.entity.Entity> ctor =
                    clazz.getConstructor(net.minecraft.world.World.class,
                            double.class, double.class, double.class,
                            net.minecraft.block.state.IBlockState.class);
            String blockId = args.length >= 7 ? args[6] : "minecraft:sand";
            net.minecraft.block.Block block = ForgeRegistries.BLOCKS.getValue(
                    new ResourceLocation(blockId));
            if (block == null) {
                throw new IllegalArgumentException("unknown block-id for "
                        + clazz.getSimpleName() + " fall-state: " + blockId);
            }
            return ctor.newInstance(world, x, y, z, block.getDefaultState());
        } catch (NoSuchMethodException ignored) { /* fall through */ }

        // 2) Most ticking entities: (World, x, y, z).
        try {
            java.lang.reflect.Constructor<? extends net.minecraft.entity.Entity> ctor =
                    clazz.getConstructor(net.minecraft.world.World.class,
                            double.class, double.class, double.class);
            return ctor.newInstance(world, x, y, z);
        } catch (NoSuchMethodException ignored) { /* fall through */ }

        // 3) Bare (World) ctor; setPosition manually.
        java.lang.reflect.Constructor<? extends net.minecraft.entity.Entity> ctor =
                clazz.getConstructor(net.minecraft.world.World.class);
        net.minecraft.entity.Entity entity = ctor.newInstance(world);
        entity.setPosition(x, y, z);
        return entity;
    }

}