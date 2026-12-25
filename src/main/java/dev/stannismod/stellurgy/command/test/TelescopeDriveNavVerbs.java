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
import dev.stannismod.stellurgy.inventory.ContainerNavigationComputer;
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
 * TelescopeDriveNav verbs of the stellurgytest probe command, split out of
 * TestProbeCommand as a packaging-only move: bodies and signatures are
 * unchanged, and the dispatcher reaches this family through its field
 * on TestProbeCommand.
 */
final class TelescopeDriveNavVerbs {
    private final TestProbeCommand probe;

    TelescopeDriveNavVerbs(TestProbeCommand probe) {
        this.probe = probe;
    }

    /**
     * Navigation-computer probes: place a computer, stock it with crystals, drive its crystal
     * operations, and ask the jump gate what it would say. Everything here drives PRODUCTION code -
     * the probe only arranges the world and reports what production answered.
     *
     * <p>nav place &lt;dim&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt; ·
     * nav crystal &lt;dim&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt; &lt;slot&gt; &lt;addressCount&gt; [firstSector] [observedTick] ·
     * nav copy / nav status / nav link / nav target / nav gate / nav sync</p>
     */
    /**
     * The hyperdrive family, as a ship's own machines see it.
     *
     * <p>Every verb here drives PRODUCTION code and reports what production would answer — the same
     * scan, the same charge arithmetic, the same gate, the same helm press. Nothing computes a
     * parallel truth: a probe that re-derives what it is meant to observe can only ever agree with
     * itself.</p>
     *
     * <pre>
     *   /stellurgytest drive build   &lt;dim&gt; &lt;afcX&gt; &lt;afcY&gt; &lt;afcZ&gt; [coils] [cells] [sinks] [emitters] [dampeners]
     *   /stellurgytest drive info    &lt;dim&gt; &lt;afcX&gt; &lt;afcY&gt; &lt;afcZ&gt;
     *   /stellurgytest drive charge  &lt;dim&gt; &lt;afcX&gt; &lt;afcY&gt; &lt;afcZ&gt; full|empty
     *   /stellurgytest drive arm     &lt;dim&gt; &lt;afcX&gt; &lt;afcY&gt; &lt;afcZ&gt; on|off
     *   /stellurgytest drive press   &lt;dim&gt; &lt;afcX&gt; &lt;afcY&gt; &lt;afcZ&gt;
     *   /stellurgytest drive hull    &lt;dim&gt; &lt;afcX&gt; &lt;afcY&gt; &lt;afcZ&gt; &lt;dx-&gt; &lt;dy-&gt; &lt;dz-&gt; &lt;dx+&gt; &lt;dy+&gt; &lt;dz+&gt;
     * </pre>
     */
    /**
     * The observatory's region scan, as the machine itself sees it. Every verb drives PRODUCTION code
     * on the SERVER and reports what production answered; nothing here re-derives what it observes.
     *
     * <p>The subject is the observatory tile at an exact (dim, pos) — an identity by construction, not
     * a nearest-match. {@code system} has no tile subject and is dispatched before the lookup.</p>
     *
     * <pre>
     *   /stellurgytest telescope starter &lt;dim&gt;
     *   /stellurgytest telescope system  &lt;sectorX&gt; &lt;sectorY&gt; &lt;sectorZ&gt; [name]
     *   /stellurgytest telescope place   &lt;dim&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt;
     *   /stellurgytest telescope crystal &lt;dim&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt;
     *   /stellurgytest telescope scan    &lt;dim&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt; &lt;dx&gt; &lt;dy&gt; &lt;dz&gt; &lt;distance&gt;
     *   /stellurgytest telescope info    &lt;dim&gt; &lt;x&gt; &lt;y&gt; &lt;z&gt;
     * </pre>
     */
    void handleTelescope(MinecraftServer server, ICommandSender sender, String[] args) {
        // observable-distance <dim> <x> <y> <z>: the reach the observatory's screen shows
        // (TileObservatory#getMaxDistance) and whether the machine is formed, in one reply.
        if (args.length >= 5 && "observable-distance".equalsIgnoreCase(args[0])) {
            TileEntity tile = ProbeShared.tileAt(server, args, 1);
            if (!(tile instanceof dev.stannismod.stellurgy.tile.multiblock.TileObservatory)) {
                ProbeShared.send(sender, "{\"error\":\"no observatory there\",\"tile\":\""
                        + (tile == null ? "null" : tile.getClass().getName()) + "\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.multiblock.TileObservatory observatory =
                    (dev.stannismod.stellurgy.tile.multiblock.TileObservatory) tile;
            ProbeShared.send(sender, "{\"ok\":true,\"complete\":" + observatory.isComplete()
                    + ",\"observableDistance\":" + observatory.getMaxDistance() + "}");
            return;
        }
        // starter <dim>: what a brand-new crystal knows before any instrument has touched it, through
        // the one entry production seeds by (the navigation computer calls ensureSeeded on insert).
        // Here because it is the baseline every survey below is compared against.
        if (args.length >= 2 && "starter".equalsIgnoreCase(args[0])) {
            net.minecraft.world.WorldServer starterWorld = server.getWorld(ProbeShared.parseIntOr(args[1], 0));
            if (starterWorld == null) {
                ProbeShared.send(sender, "{\"error\":\"no such dim\"}");
                return;
            }
            net.minecraft.item.ItemStack fresh = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemMemoryCrystal);
            dev.stannismod.stellurgy.item.ItemMemoryCrystal.ensureSeeded(fresh, starterWorld);
            ProbeShared.send(sender, "{\"ok\":true,\"dim\":" + starterWorld.provider.getDimension()
                    + ",\"addresses\":"
                    + dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(fresh).size()
                    + ",\"crystalDims\":" + crystalDims(fresh) + "}");
            return;
        }
        if (args.length < 4) {
            ProbeShared.send(sender, "{\"error\":\"usage: telescope system|place|crystal|scan|info ...\"}");
            return;
        }
        String verb = args[0];

        if ("system".equalsIgnoreCase(verb)) {
            // Mint a star of our own and put a system at a cell, so a scan has something determinate
            // to find. A fresh star id never moves an existing system's placement.
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            if (reg == null) {
                ProbeShared.send(sender, "{\"error\":\"registry unavailable\"}");
                return;
            }
            int starId = dev.stannismod.stellurgy.dimension.DimensionManager.getInstance()
                    .getNextFreeStarId();
            dev.stannismod.stellurgy.api.dimension.solar.StellarBody star =
                    new dev.stannismod.stellurgy.api.dimension.solar.StellarBody();
            star.setId(starId);
            star.setName(args.length > 4 ? args[4] : ("probe-star-" + starId));
            // telescope system <sx> <sy> <sz> [name] [retinue] [size] [temperature]
            // [retinue]: how many worlds the system asks the generator in force to derive around the
            // star, the pack's own knob (StellarBody.setMaxRetinueBodies). Without it a minted system
            // is its star alone, and a look that named its bodies writes exactly what a look that
            // wrote only its address writes - one entry at the anchor - so the two are not tellable
            // apart. Derived worlds exist only under a generator that derives (an installed
            // procedural one); the reply's `retinue` is what was ASKED, not what was derived.
            if (args.length > 5) {
                star.setMaxRetinueBodies(ProbeShared.parseIntOr(args[5], 0));
            }
            // [size] [temperature]: the star's bulk, in Suns and in the mod's hundredths of Sol — the
            // two numbers its brightness is made of. Stated by a caller that places the star against
            // an aperture; left unstated, the star keeps what a fresh StellarBody holds.
            if (args.length > 7) {
                star.setSize((float) ProbeShared.parseDoubleOr(args[6], star.getSize()));
                star.setTemperature(ProbeShared.parseIntOr(args[7], star.getTemperature()));
            }
            dev.stannismod.stellurgy.dimension.DimensionManager.getInstance().addStar(star);
            dev.stannismod.stellurgy.space.GalacticCoord cell =
                    dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                            ProbeShared.parseIntOr(args[1], 0), ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                            0L, 0L, 0L);
            reg.place(cell, starId);
            // The star's own bulk ships with the reply, because it is what the star's brightness is
            // made of: a caller placing it at a distance chosen against an aperture needs the two
            // numbers the photometry reads, not an assumption about what a fresh star holds.
            ProbeShared.send(sender, "{\"ok\":true,\"starId\":" + starId + ",\"name\":\"" + star.getName()
                    + "\",\"cellKey\":\"" + cell.cellKey() + "\",\"size\":" + star.getSize()
                    + ",\"temperature\":" + star.getTemperature()
                    + ",\"retinue\":" + star.getMaxRetinueBodies() + "}");
            return;
        }

        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: telescope place|crystal|scan|info <dim> <x> <y> <z> [...]\"}");
            return;
        }
        net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], 0));
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"no such dim\"}");
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));
        world.getChunkProvider().provideChunk(pos.getX() >> 4, pos.getZ() >> 4);

        if ("place".equalsIgnoreCase(verb)) {
            world.setBlockState(pos, dev.stannismod.stellurgy.api.StellurgyBlocks
                    .blockObservatory.getDefaultState(), 3);
            ProbeShared.send(sender, "{\"ok\":" + (observatoryAt(world, pos) != null) + "}");
            return;
        }

        dev.stannismod.stellurgy.tile.multiblock.TileObservatory scope = observatoryAt(world, pos);
        if (scope == null) {
            ProbeShared.send(sender, "{\"error\":\"no observatory at that position\"}");
            return;
        }

        if ("whole-system".equalsIgnoreCase(verb) && args.length >= 6) {
            telescopeWholeSystem(sender, world, scope, args[5]);
            return;
        }

        if ("entries".equalsIgnoreCase(verb) && args.length >= 8) {
            telescopeEntries(server, sender, scope, args);
            return;
        }

        if ("sees".equalsIgnoreCase(verb) && args.length >= 8) {
            telescopeSees(server, sender, scope, args);
            return;
        }

        if ("crystal".equalsIgnoreCase(verb)) {
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemMemoryCrystal);
            // A deliberately BLANK crystal: the starter addresses would make every count a test
            // asserts depend on the world's planet list rather than on what the scan resolved.
            dev.stannismod.stellurgy.navigation.CrystalMemory seeded =
                    new dev.stannismod.stellurgy.navigation.CrystalMemory();
            // ...unless a caller names ONE world it must hold. A test that needs the deposit to be
            // the only possible source of a piece of knowledge cannot use a crystal the survey
            // filled, because the survey teaches this world as it goes.
            if (args.length >= 6) {
                int namedDim = ProbeShared.parseIntOr(args[5], dev.stannismod.stellurgy.api.Constants.INVALID_PLANET);
                if (namedDim != dev.stannismod.stellurgy.api.Constants.INVALID_PLANET) {
                    seeded.record(new dev.stannismod.stellurgy.navigation.CrystalEntry(
                            dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                    7000L, 0L, 0L, 0L, 0L, 0L),
                            "probe-named-" + namedDim,
                            dev.stannismod.stellurgy.universe.SystemBodyKind.PLANET,
                            dev.stannismod.stellurgy.universe.InfoTier.TELESCOPE, 1L, namedDim));
                }
            }
            dev.stannismod.stellurgy.item.ItemMemoryCrystal.writeMemory(stack, seeded);
            scope.setInventorySlotContents(
                    dev.stannismod.stellurgy.tile.multiblock.TileObservatory.SLOT_CRYSTAL, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"addresses\":" + crystalAddresses(scope) + "}");
            return;
        }

        if ("deposit".equalsIgnoreCase(verb)) {
            // The Deposit button's own path: read the crystal in the machine into what THIS world
            // knows. Reported as landed/total because an address of a world nobody has landed on has
            // nothing for tier-1 to fly to and is skipped.
            java.util.List<Integer> before = new java.util.ArrayList<>();
            for (dev.stannismod.stellurgy.navigation.CrystalEntry entry
                    : dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(
                    scope.getStackInSlot(
                            dev.stannismod.stellurgy.tile.multiblock.TileObservatory
                                    .SLOT_CRYSTAL)).list()) {
                if (entry.namesBody()) {
                    before.add(entry.dimId());
                }
            }
            int[] result = scope.uploadCrystalHere();
            StringBuilder dims = new StringBuilder("[");
            for (int i = 0; i < before.size(); i++) {
                if (i > 0) dims.append(',');
                dims.append(before.get(i));
            }
            dims.append(']');
            // The dims are reported, not just the count: a test that could only read "3 landed" would
            // have to guess WHICH worlds a pad here may now be aimed at.
            ProbeShared.send(sender, "{\"ok\":true,\"landed\":" + result[0] + ",\"total\":" + result[1]
                    + ",\"dims\":" + dims + "}");
            return;
        }

        if ("abort".equalsIgnoreCase(verb)) {
            boolean stopped = scope.abortRegionScan();
            ProbeShared.send(sender, "{\"ok\":" + stopped + telescopeScanFields(scope, scope.getActiveScan(), world) + "}");
            return;
        }

        if ("passive".equalsIgnoreCase(verb)) {
            boolean started = scope.beginPassiveSweep();
            ProbeShared.send(sender, "{\"ok\":" + started + telescopeScanFields(scope, scope.getActiveScan(), world) + "}");
            return;
        }

        if ("handover".equalsIgnoreCase(verb) && args.length >= 8) {
            // Carry the crystal from the observatory to a navigation computer — the physical act a
            // player performs, and the only way to ask whether what a telescope wrote is what a ship
            // can then be aimed by. The stack itself moves; nothing is copied or re-derived.
            net.minecraft.item.ItemStack written = scope.getStackInSlot(
                    dev.stannismod.stellurgy.tile.multiblock.TileObservatory.SLOT_CRYSTAL);
            if (!dev.stannismod.stellurgy.item.ItemMemoryCrystal.isCrystal(written)) {
                ProbeShared.send(sender, "{\"error\":\"no crystal in the observatory\"}");
                return;
            }
            BlockPos navPos = new BlockPos(ProbeShared.parseIntOr(args[5], 0), ProbeShared.parseIntOr(args[6], 0),
                    ProbeShared.parseIntOr(args[7], 0));
            world.getChunkProvider().provideChunk(navPos.getX() >> 4, navPos.getZ() >> 4);
            dev.stannismod.stellurgy.tile.TileNavigationComputer nav = navAt(world, navPos);
            if (nav == null) {
                ProbeShared.send(sender, "{\"error\":\"no navigation computer at that position\"}");
                return;
            }
            scope.setInventorySlotContents(
                    dev.stannismod.stellurgy.tile.multiblock.TileObservatory.SLOT_CRYSTAL,
                    net.minecraft.item.ItemStack.EMPTY);
            nav.setInventorySlotContents(dev.stannismod.stellurgy.tile.TileNavigationComputer.SLOT_SHIP,
                    written);
            ProbeShared.send(sender, "{\"ok\":true,\"addresses\":"
                    + dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(written).size() + "}");
            return;
        }

        if ("scan".equalsIgnoreCase(verb) && args.length >= 9) {
            if (scope.scanOrigin() == null) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"noOrigin\",\"dim\":"
                        + world.provider.getDimension() + "}");
                return;
            }
            boolean started = scope.beginRegionScan(ProbeShared.parseIntOr(args[5], 1), ProbeShared.parseIntOr(args[6], 0),
                    ProbeShared.parseIntOr(args[7], 0), ProbeShared.parseIntOr(args[8], 1));
            dev.stannismod.stellurgy.universe.RegionScan scan = scope.getActiveScan();
            ProbeShared.send(sender, "{\"ok\":" + started + telescopeScanFields(scope, scan, world) + "}");
            return;
        }

        if ("info".equalsIgnoreCase(verb)) {
            ProbeShared.send(sender, "{\"ok\":true" + telescopeScanFields(scope, scope.getActiveScan(), world) + "}");
            return;
        }

        ProbeShared.send(sender, "{\"error\":\"unknown telescope verb — try system|place|crystal|scan|info\"}");
    }


    /**
     * {@code telescope whole-system <dim> <x> <y> <z> <true|false>} — set the OPERATOR's choice of
     * whether a detection is followed to the system's bodies or written down as an address alone.
     *
     * <p>Pressed through the machine's own button handler ({@code useNetworkData} with the toggle's
     * packet id), the path a GUI click takes on the server, so the probe arranges the choice the way a
     * player makes it and never writes the field. The operator is a {@code FakePlayer}: the handler
     * reopens the GUI for whoever pressed, and Forge's {@code openGui} is a no-op for a fake player,
     * which is the one kind of player a headless server can supply. The button is a TOGGLE, so it is
     * pressed only when the machine's current choice differs from the one asked for.</p>
     *
     * <p>The packet id is read off the tile by the constant's NAME rather than restated here: a
     * renumbered button then still works, and a renamed one answers an error instead of pressing some
     * other button. Replies {@code wholeSystem} as the machine reports it AFTER the press, and
     * {@code pressed}.</p>
     */
    private void telescopeWholeSystem(ICommandSender sender, net.minecraft.world.WorldServer world,
                                      dev.stannismod.stellurgy.tile.multiblock.TileObservatory scope,
                                      String wantedArg) {
        boolean wanted = Boolean.parseBoolean(wantedArg);
        boolean pressed = false;
        if (scope.isCharacterisingWholeSystem() != wanted) {
            byte toggle;
            try {
                java.lang.reflect.Field id = dev.stannismod.stellurgy.tile.multiblock.TileObservatory.class
                        .getDeclaredField("TOGGLE_WHOLE_SYSTEM");
                id.setAccessible(true);
                toggle = id.getByte(null);
            } catch (ReflectiveOperationException e) {
                ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"no whole-system button on the observatory\","
                        + "\"msg\":\"" + ProbeShared.escapeJson(String.valueOf(e.getMessage())) + "\"}");
                return;
            }
            scope.useNetworkData(net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(world),
                    net.minecraftforge.fml.relauncher.Side.SERVER, toggle,
                    new net.minecraft.nbt.NBTTagCompound());
            pressed = true;
        }
        boolean now = scope.isCharacterisingWholeSystem();
        ProbeShared.send(sender, "{\"ok\":" + (now == wanted) + ",\"pressed\":" + pressed
                + ",\"wholeSystem\":" + now + "}");
    }


    /**
     * {@code telescope entries <dim> <x> <y> <z> <sx> <sy> <sz>} — what the crystal in this machine
     * holds about ONE system: the system whose neighbourhood owns cell {@code (sx,sy,sz)}.
     *
     * <p>Read-only. A survey writes every system it registered onto one crystal, so a count of the
     * crystal answers "did it find something" and never "what did it make of THIS system".</p>
     *
     * <p>{@code bodies} is how many DISTINCT records the system's bodies make — production's own body
     * list ({@code systemBodiesAt}) keyed by production's own record identity
     * ({@code TelescopeScan.entryFor(..).identityKey()}) — and {@code held} is how many of those exact
     * identities the crystal holds, so a reader compares the two without restating either rule. The
     * system's bare address is the record {@code TelescopeScan.entryForSystem} writes for its anchor;
     * {@code atAnchor} is whether the crystal holds that identity, and {@code beyondAddress} how many
     * of the system's body identities OTHER than it the crystal holds. So a look that made the bodies
     * out leaves {@code held == bodies}, one that wrote the address alone leaves {@code atAnchor} with
     * {@code beyondAddress == 0}, and one that never registered the system leaves neither.
     * {@code namedDims} is the dimensions among this system's records.</p>
     *
     * <p>{@code foreign} counts the crystal's OTHER records whose coordinate the registry attributes to
     * this system ({@code anchorForCell}) without being one of its bodies — an address the survey wrote
     * for a seat this system's neighbourhood shadows. They are listed in {@code foreignCells} and are
     * not part of {@code held}. {@code ok:false} with a {@code reason} when no system owns the cell or
     * there is no crystal, never an empty count.</p>
     */
    private void telescopeEntries(MinecraftServer server, ICommandSender sender,
                                  dev.stannismod.stellurgy.tile.multiblock.TileObservatory scope,
                                  String[] args) {
        dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
        if (reg == null) {
            ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"registry unavailable\"}");
            return;
        }
        dev.stannismod.stellurgy.space.GalacticCoord cell =
                dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(ProbeShared.parseLongOr(args[5], 0L),
                        ProbeShared.parseLongOr(args[6], 0L), ProbeShared.parseLongOr(args[7], 0L), 0L, 0L, 0L);
        java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> anchor = reg.anchorForCell(cell);
        if (!anchor.isPresent()) {
            ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"noSystem\",\"cell\":\"" + cell.cellKey() + "\"}");
            return;
        }
        net.minecraft.item.ItemStack stack = scope.getStackInSlot(
                dev.stannismod.stellurgy.tile.multiblock.TileObservatory.SLOT_CRYSTAL);
        if (!dev.stannismod.stellurgy.item.ItemMemoryCrystal.isCrystal(stack)) {
            ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"noCrystal\"}");
            return;
        }
        String anchorKey = anchor.get().cellKey();
        java.util.Set<String> bodyKeys = new java.util.LinkedHashSet<>();
        for (dev.stannismod.stellurgy.universe.SystemBody body : reg.systemBodiesAt(anchor.get())) {
            bodyKeys.add(dev.stannismod.stellurgy.universe.TelescopeScan.entryFor(body, 0L, null)
                    .identityKey());
        }
        // The identity of the system's bare address, as production writes one.
        String anchorIdentity = dev.stannismod.stellurgy.universe.TelescopeScan.entryForSystem(anchor.get(),
                reg.systemForCoord(anchor.get()).orElse(null), 0L).identityKey();
        int held = 0;
        int beyondAddress = 0;
        int listed = 0;
        boolean atAnchor = false;
        java.util.List<Integer> namedDims = new java.util.ArrayList<>();
        java.util.List<String> foreignCells = new java.util.ArrayList<>();
        StringBuilder records = new StringBuilder("[");
        for (dev.stannismod.stellurgy.navigation.CrystalEntry entry
                : dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(stack).list()) {
            String identity = entry.identityKey();
            boolean isAddress = anchorIdentity.equals(identity);
            boolean isBody = bodyKeys.contains(identity);
            if (isAddress || isBody) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("cell", entry.coord().cellKey());
                one.put("kind", entry.kind() == null ? null : entry.kind().name());
                one.put("dim", entry.dimId());
                one.put("identity", identity);
                records.append(listed++ > 0 ? "," : "").append(ProbeShared.jsonMap(one));
                atAnchor |= isAddress;
                if (isBody) {
                    held++;
                }
                if (isBody && !isAddress) {
                    beyondAddress++;
                }
                if (entry.namesBody()) {
                    namedDims.add(entry.dimId());
                }
                continue;
            }
            java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> owner =
                    reg.anchorForCell(entry.coord());
            if (owner.isPresent() && anchorKey.equals(owner.get().cellKey())) {
                foreignCells.add(entry.coord().cellKey());
            }
        }
        records.append(']');
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("anchor", anchorKey);
        out.put("bodies", bodyKeys.size());
        out.put("held", held);
        out.put("atAnchor", atAnchor);
        out.put("beyondAddress", beyondAddress);
        out.put("namedDims", namedDims);
        out.put("foreign", foreignCells.size());
        out.put("foreignCells", foreignCells);
        String json = ProbeShared.jsonMap(out);
        ProbeShared.send(sender, json.substring(0, json.length() - 1) + ",\"records\":" + records + "}");
    }


    /**
     * {@code telescope sees <dim> <x> <y> <z> <sx> <sy> <sz>} — how bright every system the look at
     * cell {@code (sx,sy,sz)} holds appears FROM THIS OBSERVATORY: production's own photometry,
     * read-only, for a caller ARRANGING a system on one side of an aperture.
     *
     * <p>The numbers are the detection stage's own ({@code TelescopeScan.detect}) asked with no
     * aperture at all, so nothing is filtered out and nothing is resolved or written: per system, its
     * {@code anchor}, {@code apparentMagnitude} (dust included), {@code distanceLy} and
     * {@code extinction}. Beside them, the aperture the game is configured with RIGHT NOW —
     * {@code limit} and {@code resolveLimit} ({@code TelescopeScan.limitMagnitude} /
     * {@code resolveLimitMagnitude}) and the concealment threshold {@code obscuredAt}. It does not say
     * whether anything registers: comparing a magnitude to a limit is the decision a survey makes,
     * and a caller that wants that verdict runs the survey. A magnitude that is not finite (a system
     * whose primary emits nothing) is written {@code null}.</p>
     */
    private void telescopeSees(MinecraftServer server, ICommandSender sender,
                               dev.stannismod.stellurgy.tile.multiblock.TileObservatory scope,
                               String[] args) {
        dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
        dev.stannismod.stellurgy.space.GalacticCoord origin = scope.scanOrigin();
        if (reg == null || origin == null) {
            ProbeShared.send(sender, "{\"ok\":false,\"reason\":\"" + (reg == null ? "noRegistry" : "noOrigin") + "\"}");
            return;
        }
        dev.stannismod.stellurgy.space.GalacticCoord look =
                dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(ProbeShared.parseLongOr(args[5], 0L),
                        ProbeShared.parseLongOr(args[6], 0L), ProbeShared.parseLongOr(args[7], 0L), 0L, 0L, 0L);
        StringBuilder seen = new StringBuilder("[");
        int n = 0;
        for (dev.stannismod.stellurgy.universe.TelescopeScan.Detection hit
                : dev.stannismod.stellurgy.universe.TelescopeScan.detect(reg, look, origin,
                Double.POSITIVE_INFINITY)) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("anchor", hit.anchor().cellKey());
            one.put("apparentMagnitude", ProbeShared.finiteOrNull(hit.apparentMagnitude()));
            one.put("distanceLy", ProbeShared.finiteOrNull(hit.distanceLightYears()));
            one.put("extinction", ProbeShared.finiteOrNull(hit.extinctionMagnitudes()));
            seen.append(n++ > 0 ? "," : "").append(ProbeShared.jsonMap(one));
        }
        seen.append(']');
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("origin", origin.cellKey());
        out.put("look", look.cellKey());
        out.put("limit", dev.stannismod.stellurgy.universe.TelescopeScan.limitMagnitude());
        out.put("resolveLimit", dev.stannismod.stellurgy.universe.TelescopeScan.resolveLimitMagnitude());
        out.put("obscuredAt", dev.stannismod.stellurgy.api.StellurgyConfiguration.getCurrentConfig()
                .telescopeObscuredAtMagnitudes);
        out.put("count", n);
        String json = ProbeShared.jsonMap(out);
        ProbeShared.send(sender, json.substring(0, json.length() - 1) + ",\"systems\":" + seen + "}");
    }


    /**
     * The scan half of a telescope reply. The cell COUNT ships with the corners it was computed
     * from, and the deadline with the clock it is measured against, so a stuck number says which
     * component is stuck. {@code side} is stated because every field here is the server's answer.
     *
     * <p>The instrument's HORIZON ships in both of its forms — the configured length and the number
     * of steps it buys at this world's star spacing — because a reach that means nothing is a defect
     * that reads as an empty sky, and no count alone can be checked against a telescope.</p>
     */
    private String telescopeScanFields(dev.stannismod.stellurgy.tile.multiblock.TileObservatory scope,
                                       dev.stannismod.stellurgy.universe.RegionScan scan,
                                       net.minecraft.world.WorldServer world) {
        long now = world.getTotalWorldTime();
        dev.stannismod.stellurgy.space.GalacticCoord origin = scope.scanOrigin();
        dev.stannismod.stellurgy.universe.RegionScan.Tuning tuning =
                dev.stannismod.stellurgy.universe.RegionScan.Tuning.fromConfig(
                        dev.stannismod.stellurgy.universe.UniverseRegistry.get(world).generator());
        StringBuilder out = new StringBuilder();
        out.append(",\"side\":\"server\",\"now\":").append(now)
                .append(",\"origin\":").append(origin == null ? "null" : "\"" + origin.cellKey() + "\"")
                .append(",\"scanning\":").append(scan != null)
                .append(",\"addresses\":").append(crystalAddresses(scope))
                // WHICH worlds the crystal holds, read without touching anything. A test that had to
                // call `deposit` to find out would have deposited them, and could no longer show
                // that pressing the button is what teaches this world.
                .append(",\"crystalDims\":").append(crystalDims(scope.getStackInSlot(
                        dev.stannismod.stellurgy.tile.multiblock.TileObservatory.SLOT_CRYSTAL)))
                .append(",\"lastDiscoveries\":").append(scope.getLastScanDiscoveries())
                // Where the OPERATOR has the instrument pointed — the tile's own pick, which is what
                // a GUI click changes and what the next scan will use. Distinct from the region a
                // running scan is already looking at, below.
                .append(",\"aim\":").append(scope.scanDirectionIndex())
                .append(",\"aimDistance\":").append(scope.getScanDistance())
                .append(",\"aimLy\":").append(scope.getAimLightYears())
                .append(",\"reachLy\":").append(tuning.maxRangeLightYears())
                .append(",\"reachSteps\":").append(tuning.maxRangeSteps())
                // What ONE step of that aim is worth in cells — the instrument's own stride, readable
                // while it is idle, so a fixture can be placed where the next look will actually land.
                .append(",\"stepCells\":").append(tuning.strideCells())
                .append(",\"passive\":").append(scope.isPassive())
                // The aperture and the opening: what the instrument can SEE, which is what its reach
                // above is derived from, and how wide a patch one pointing covers.
                .append(",\"limitMagnitude\":").append(tuning.limitMagnitude())
                .append(",\"halfAngleDeg\":").append(Math.toDegrees(tuning.halfAngleRadians()))
                .append(",\"wholeSystem\":").append(scope.isCharacterisingWholeSystem());
        if (scan != null) {
            // The cell counts ship beside the region they are counted over, and the next deadline
            // beside the clock it is measured against: a sweep that will not advance must be able to
            // say which of the three is stuck.
            out.append(",\"min\":\"").append(scan.min().cellKey())
                    .append("\",\"max\":\"").append(scan.max().cellKey())
                    .append("\",\"cells\":").append(scan.totalCells())
                    .append(",\"cellsDone\":").append(scan.cellsDone())
                    .append(",\"cellsPerStep\":").append(scan.cellsPerStep())
                    // The reach in BOTH forms, and the stride that relates them: a survey that
                    // resolves nothing must be able to say whether it is looking at the wrong scale.
                    .append(",\"distance\":").append(scan.distanceCells())
                    .append(",\"distanceLy\":").append(scan.distanceLightYears(tuning.laws()))
                    .append(",\"stride\":").append(scan.strideCells())
                    .append(",\"start\":").append(scan.startTick())
                    .append(",\"stepDeadline\":").append(scan.stepDeadline())
                    .append(",\"ticksPerStep\":").append(scan.ticksPerStep())
                    .append(",\"estimatedTicks\":").append(scan.estimatedTicks())
                    .append(",\"progress\":").append(scan.progress())
                    .append(",\"stepDue\":").append(scan.stepDue(now))
                    // Which SHAPE the survey is: a pointing has an apex and an opening, a local radar
                    // has neither, and a test that cannot tell them apart cannot tell why a sweep
                    // covered what it covered.
                    .append(",\"pointing\":").append(scan.isPointing())
                    .append(",\"shells\":").append(scan.cone() == null ? 0 : scan.cone().shells())
                    // WHERE it is aimed, which the corners no longer say: a cone's bounding box is
                    // the apex plus its reach on every axis, so re-aiming the same instrument leaves
                    // min/max untouched. The direction is the aim.
                    .append(",\"dir\":\"").append(scan.cone() == null ? ""
                            : String.format(java.util.Locale.ROOT, "%.4f_%.4f_%.4f",
                            scan.cone().dirX(), scan.cone().dirY(), scan.cone().dirZ()))
                    .append("\"");
        }
        return out.toString();
    }


    /**
     * How many addresses the crystal in the observatory's scan slot holds; -1 when there is none.
     */
    private int crystalAddresses(dev.stannismod.stellurgy.tile.multiblock.TileObservatory scope) {
        net.minecraft.item.ItemStack stack = scope.getStackInSlot(
                dev.stannismod.stellurgy.tile.multiblock.TileObservatory.SLOT_CRYSTAL);
        if (!dev.stannismod.stellurgy.item.ItemMemoryCrystal.isCrystal(stack)) {
            return -1;
        }
        return dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(stack).size();
    }


    /**
     * The dimensions {@code stack} names, as a JSON array. Reads nothing into anything.
     */
    private String crystalDims(net.minecraft.item.ItemStack stack) {
        if (!dev.stannismod.stellurgy.item.ItemMemoryCrystal.isCrystal(stack)) {
            return "[]";
        }
        StringBuilder out = new StringBuilder("[");
        boolean first = true;
        for (dev.stannismod.stellurgy.navigation.CrystalEntry entry
                : dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(stack).list()) {
            if (!entry.namesBody()) {
                continue;
            }
            if (!first) {
                out.append(',');
            }
            out.append(entry.dimId());
            first = false;
        }
        return out.append(']').toString();
    }


    private dev.stannismod.stellurgy.tile.multiblock.TileObservatory observatoryAt(
            net.minecraft.world.World world, BlockPos pos) {
        net.minecraft.tileentity.TileEntity te = world.getTileEntity(pos);
        if (te instanceof dev.stannismod.stellurgy.libvulpes.tile.multiblock.TilePlaceholder) {
            te = ((dev.stannismod.stellurgy.libvulpes.tile.multiblock.TilePlaceholder) te).getReplacedTileEntity();
        }
        return te instanceof dev.stannismod.stellurgy.tile.multiblock.TileObservatory
                ? (dev.stannismod.stellurgy.tile.multiblock.TileObservatory) te : null;
    }


    void handleDrive(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: drive build|extend|info|observe|charge|push|arm|press <dim> <afcX> <afcY> <afcZ> ...\"}");
            return;
        }
        // `observe` is `info` that writes nothing: `info` resolves the drive as production does, which
        // links an unlinked machine standing in the ship's claim and mints the computer's durable id;
        // `observe` reads the machines the ship already holds and the id it already carries.
        boolean observe = "observe".equalsIgnoreCase(args[0]);
        if ("extend".equalsIgnoreCase(args[0])) {
            // Dispatched before anything below reads the ship: every read there goes through
            // ShipDrive, and ShipDrive ADOPTS any unlinked machine standing in the claim — the very
            // rule a caller of this verb has come to observe.
            handleDriveExtend(server, sender, args);
            return;
        }
        String verb = args[0];
        net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], 0));
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"no such dim\"}");
            return;
        }
        BlockPos afc = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                ProbeShared.parseIntOr(args[4], 0));
        world.getChunkProvider().provideChunk(afc.getX() >> 4, afc.getZ() >> 4);
        java.util.UUID shipId = null;
        net.minecraft.tileentity.TileEntity afcTe = world.getTileEntity(afc);
        if (afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) {
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer computerTe =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) afcTe;
            shipId = observe ? computerTe.shipIdOrNull() : computerTe.getOrCreateShipId();
        }
        dev.stannismod.stellurgy.hyperdrive.ShipDrive drive = observe
                ? dev.stannismod.stellurgy.hyperdrive.ShipDrive.observedFrom(world, afc)
                : new dev.stannismod.stellurgy.hyperdrive.ShipDrive(world, afc);
        long now = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();

        if ("build".equalsIgnoreCase(verb)) {
            int coils = args.length > 5 ? ProbeShared.parseIntOr(args[5], 4) : 4;
            int cells = args.length > 6 ? ProbeShared.parseIntOr(args[6], 4) : 4;
            int sinks = args.length > 7 ? ProbeShared.parseIntOr(args[7], 2) : 2;
            int emitters = args.length > 8 ? ProbeShared.parseIntOr(args[8], 0) : 0;
            int dampeners = args.length > 9 ? ProbeShared.parseIntOr(args[9], 0) : 0;
            buildDriveFixture(world, afc, coils, cells, sinks, emitters, dampeners);
            drive = new dev.stannismod.stellurgy.hyperdrive.ShipDrive(world, afc);
            ProbeShared.send(sender, "{\"ok\":true,\"drivePower\":" + drive.stats().drivePower()
                    + ",\"capacitors\":" + drive.capacitors().size()
                    + ",\"emitters\":" + drive.emitters().size()
                    + ",\"dampeners\":" + drive.dampeners().size() + "}");
            return;
        }
        if ("charge".equalsIgnoreCase(verb)) {
            boolean full = args.length < 6 || !"empty".equalsIgnoreCase(args[5]);
            for (dev.stannismod.stellurgy.tile.hyperdrive.TileJumpCapacitor capacitor
                    : drive.capacitors()) {
                if (full) {
                    capacitor.fill();
                } else {
                    capacitor.discharge(capacitor.charge());
                }
            }
            ProbeShared.send(sender, "{\"ok\":true,\"charge\":" + drive.capacitorCharge() + "}");
            return;
        }
        if ("push".equalsIgnoreCase(verb)) {
            // Energy pushed in THROUGH THE FORGE ENERGY CAPABILITY, which is what an adjacent reactor,
            // solar array or cable does. Deliberately not `fill()`: that seam sets the level directly
            // and would leave a test unable to tell a wired bank from one that manufactures its own
            // charge — which is the exact defect this verb exists to be able to observe.
            //
            // push <dim> <afc> <amount> [capacitors|dampeners]: which of the ship's machines are
            // fed. A dampener's buffer takes energy through the same capability, and feeding it that
            // way rather than through its fixture seam is what lets "powered" mean a dampener the
            // ship's grid has charged.
            long amount = args.length > 5 ? ProbeShared.parseLongOr(args[5], 0L) : 0L;
            boolean toDampeners = args.length > 6 && "dampeners".equalsIgnoreCase(args[6]);
            if (args.length > 6 && !toDampeners && !"capacitors".equalsIgnoreCase(args[6])) {
                ProbeShared.send(sender, "{\"error\":\"push feeds capacitors or dampeners, not "
                        + ProbeShared.escapeJson(args[6]) + "\"}");
                return;
            }
            java.util.List<net.minecraft.tileentity.TileEntity> fed = new java.util.ArrayList<>();
            if (toDampeners) {
                fed.addAll(drive.dampeners());
            } else {
                fed.addAll(drive.capacitors());
            }
            long accepted = 0L;
            int ports = 0;
            for (net.minecraft.tileentity.TileEntity capacitor : fed) {
                net.minecraftforge.energy.IEnergyStorage port = capacitor.getCapability(
                        net.minecraftforge.energy.CapabilityEnergy.ENERGY, null);
                if (port == null) {
                    continue;
                }
                ports++;
                accepted += port.receiveEnergy(
                        (int) Math.min(Integer.MAX_VALUE, Math.max(0L, amount)), false);
            }
            ProbeShared.send(sender, "{\"ok\":true,\"ports\":" + ports + ",\"accepted\":" + accepted
                    + ",\"charge\":" + drive.capacitorCharge() + "}");
            return;
        }
        if ("arm".equalsIgnoreCase(verb)) {
            dev.stannismod.stellurgy.navigation.ShipNavigation nav =
                    new dev.stannismod.stellurgy.navigation.ShipNavigation(world, afc, shipId);
            dev.stannismod.stellurgy.tile.TileNavigationComputer computer = nav.findNavComputer();
            if (computer == null) {
                ProbeShared.send(sender, "{\"error\":\"no navigation computer on this ship\"}");
                return;
            }
            boolean on = args.length < 6 || !"off".equalsIgnoreCase(args[5]);
            if (on) {
                computer.arm();
            } else {
                computer.disarm();
            }
            ProbeShared.send(sender, "{\"ok\":true,\"armed\":" + computer.isArmed() + "}");
            return;
        }
        if ("press".equalsIgnoreCase(verb)) {
            if (!(afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"error\":\"no flight computer there\"}");
                return;
            }
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer computer =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) afcTe;
            // What the press MET, read on the same server tick as the press itself: whether a wind-up was
            // running and what the motion slot held then — so a caller can tell a press during the order's
            // wind-up from one that came after it ended, without a second round trip between them.
            boolean spoolingBefore = computer.isSpooling();
            dev.stannismod.stellurgy.ship.guidance.MotionSlot.Reading before = computer.motionReading();
            computer.onJumpKey();
            dev.stannismod.stellurgy.ship.guidance.MotionSlot.Reading after = computer.motionReading();
            ProbeShared.send(sender, "{\"ok\":true,\"spooling\":" + computer.isSpooling()
                    + ",\"spoolingBefore\":" + spoolingBefore
                    + ",\"stateBefore\":\"" + before.state().name() + "\""
                    + ",\"legBefore\":" + (before.leg() == null ? "null" : "\"" + before.leg().name() + "\"")
                    + ",\"state\":\"" + after.state().name() + "\"}");
            return;
        }
        if ("info".equalsIgnoreCase(verb) || observe) {
            dev.stannismod.stellurgy.navigation.ShipNavigation nav = observe
                    ? dev.stannismod.stellurgy.navigation.ShipNavigation.observedFrom(world, afc, shipId)
                    : new dev.stannismod.stellurgy.navigation.ShipNavigation(world, afc, shipId);
            dev.stannismod.stellurgy.hyperdrive.ShipDriveStats stats = drive.stats();
            dev.stannismod.stellurgy.hyperdrive.JumpWindow.Coverage coverage = drive.coverage();
            dev.stannismod.stellurgy.navigation.JumpGate.Verdict verdict =
                    dev.stannismod.stellurgy.navigation.JumpGate.check(nav);
            Map<String, Object> info = new LinkedHashMap<>();
            // Whether there is a SHIP at the position asked about at all. Without it every field
            // below answers a well-formed zero for an empty block — no drive, no bank, no cooldown,
            // nothing outside the window — which is indistinguishable from a real craft that has
            // been built badly, and is the stronger-looking of the two readings.
            info.put("afc", afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer);
            info.put("drivePower", stats.drivePower());
            info.put("inFlightDraw", stats.inFlightDraw());
            info.put("burstCost", stats.burstCost());
            info.put("capacitors", drive.capacitors().size());
            info.put("capacity", drive.capacitorCapacity());
            info.put("charge", drive.capacitorCharge());
            info.put("cooldownTicks", drive.cooldownTicks());
            info.put("emitters", drive.emitters().size());
            info.put("dampeners", drive.dampeners().size());
            info.put("poweredDampeners", drive.poweredDampenerPositions().size());
            info.put("hullMeasured", coverage != null);
            info.put("hullOutsideWindow", coverage == null ? 0L : coverage.uncoveredBlocks());
            info.put("storedEnergy", drive.storedEnergy());
            // What the thermal refusal actually READ, in thousandths of a kelvin. Reported beside the
            // verdict on purpose: "allowed:false" alone cannot tell a drive that is too hot from a
            // drive whose coolant the ship never found, and those are opposite bugs.
            info.put("driveCoolantMilliK", Math.round(nav.driveCoolantKelvin() * 1000.0D));
            info.put("speedBlocksPerTick", nav.plannedSpeed());
            info.put("transitTicks", nav.plannedTransitTicks());
            info.put("flightEnergyCost", nav.flightEnergyCost());
            info.put("allowed", verdict.allowed());
            info.put("confirm", verdict.needsConfirmation());
            info.put("message", verdict.firstMessage() == null ? "null" : verdict.firstMessage());
            info.put("spooling", afcTe instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer
                    && ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) afcTe).isSpooling());
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown drive verb\"}");
    }


    /**
     * Stand a working drive up beside a flight computer: a generator with {@code coils} coils, a
     * capacitor with {@code cells} cells and {@code sinks} sinks against it, and optional emitters
     * and dampeners. Everything is linked to the flight computer the way the assembler links it,
     * because an unlinked machine is invisible to its own ship - which is the production rule under
     * test, not a convenience of the fixture.
     */
    private void buildDriveFixture(net.minecraft.world.WorldServer world, BlockPos afc,
                                   int coils, int cells, int sinks, int emitters, int dampeners) {
        // Clear the fixture's own footprint first. Without this a build that follows a LARGER build
        // at the same site silently inherits the leftovers, and a test that means to compare a small
        // drive against a big one compares a big one against itself - and passes.
        for (int dx = -20; dx <= 20; dx++) {
            for (int dz = -20; dz <= 20; dz++) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockPos at = afc.add(dx, dy, dz);
                    if (!at.equals(afc)) {
                        world.setBlockToAir(at);
                    }
                }
            }
        }
        // A drive belongs to a ship, and a ship is its flight computer. Stand one up if the caller
        // has not: every ownership rule under test is expressed as a link back to this block.
        if (!(world.getTileEntity(afc) instanceof
                dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
            world.setBlockState(afc, dev.stannismod.stellurgy.api.StellurgyBlocks
                    .blockAdvancedFlightComputer.getDefaultState(), 3);
        }
        BlockPos generatorPos = afc.add(2, 0, 0);
        world.setBlockState(generatorPos, dev.stannismod.stellurgy.api.StellurgyBlocks
                .blockHyperdriveGenerator.getDefaultState(), 3);
        for (int i = 0; i < coils; i++) {
            world.setBlockState(generatorPos.add(0, 0, i + 1),
                    dev.stannismod.stellurgy.api.StellurgyBlocks
                            .blockHyperdriveCoil.getDefaultState(), 3);
        }
        BlockPos capacitorPos = generatorPos.add(1, 0, 0);
        world.setBlockState(capacitorPos, dev.stannismod.stellurgy.api.StellurgyBlocks
                .blockJumpCapacitor.getDefaultState(), 3);
        for (int i = 0; i < cells; i++) {
            world.setBlockState(capacitorPos.add(0, 0, i + 1),
                    dev.stannismod.stellurgy.api.StellurgyBlocks
                            .blockJumpCapacitorCell.getDefaultState(), 3);
        }
        for (int i = 0; i < sinks; i++) {
            world.setBlockState(capacitorPos.add(0, 1, i),
                    dev.stannismod.stellurgy.api.StellurgyBlocks
                            .blockJumpHeatSink.getDefaultState(), 3);
        }
        for (int i = 0; i < emitters; i++) {
            world.setBlockState(afc.add(-2 - i * 2, 0, 0),
                    dev.stannismod.stellurgy.api.StellurgyBlocks
                            .blockJumpFieldEmitter.getDefaultState(), 3);
        }
        for (int i = 0; i < dampeners; i++) {
            world.setBlockState(afc.add(0, 0, -2 - i * 2),
                    dev.stannismod.stellurgy.api.StellurgyBlocks
                            .blockGravityDampener.getDefaultState(), 3);
        }
        // Link every machine that was just placed, exactly as the assembler does on the pad.
        for (net.minecraft.tileentity.TileEntity te
                : world.loadedTileEntityList.toArray(new net.minecraft.tileentity.TileEntity[0])) {
            if (te instanceof dev.stannismod.stellurgy.tile.TileShipComponent
                    && te.getPos().distanceSq(afc) < 400) {
                ((dev.stannismod.stellurgy.tile.TileShipComponent) te).linkToFlightComputer(afc);
                if (te instanceof dev.stannismod.stellurgy.tile.hyperdrive.TileGravityDampener) {
                    ((dev.stannismod.stellurgy.tile.hyperdrive.TileGravityDampener) te)
                            .charge(Integer.MAX_VALUE);
                }
            }
        }
    }


    /**
     * {@code drive extend <dim> <afcX> <afcY> <afcZ> <coils> <cells> <sinks> <emitters> <dampeners>}
     * — build drive machines ONTO an assembled ship, the way a player adds blocks to a finished craft.
     * The address is the flight computer's SUBSPACE block.
     *
     * <p>It places and does nothing else. It links nothing, because whether a machine built onto a
     * finished ship becomes part of it is production's rule ({@code ShipDrive}'s adoption), and a
     * probe that linked would be answering the question for it. It clears nothing, because a ship is
     * not a site: every block is placed only into air, and a request that cannot be placed into air
     * inside this ship's own claim is refused whole, before anything is placed.</p>
     *
     * <p>Where: coils as one face-connected straight run off the generator the assembler bound to this
     * computer (or off a coil already welded to it); cells, then sinks, as straight runs off that
     * computer's capacitor or a cell or sink already on its walk; emitters, then dampeners, as straight
     * runs off the flight computer itself. A run takes the first face, in the order east, south, west,
     * north, up, whose cells are all air and inside the claim. The machines are found by their LINK
     * and not through {@code ShipDrive}, whose every read adopts.</p>
     *
     * <p>Answers every block it placed, by kind, as subspace positions.</p>
     */
    private void handleDriveExtend(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 10) {
            ProbeShared.send(sender, "{\"error\":\"usage: drive extend <dim> <afcX> <afcY> <afcZ> <coils> <cells>"
                    + " <sinks> <emitters> <dampeners>\"}");
            return;
        }
        net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], 0));
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"no such dim\"}");
            return;
        }
        BlockPos afc = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0),
                ProbeShared.parseIntOr(args[4], 0));
        int[] counts = new int[5];
        for (int i = 0; i < counts.length; i++) {
            counts[i] = ProbeShared.parseIntOr(args[5 + i], -1);
            if (counts[i] < 0) {
                ProbeShared.send(sender, "{\"error\":\"counts must be whole numbers, not " + ProbeShared.escapeJson(args[5 + i])
                        + "\"}");
                return;
            }
        }
        world.getChunkProvider().provideChunk(afc.getX() >> 4, afc.getZ() >> 4);
        String ship = dev.stannismod.stellurgy.integration.vs.VSIntegration
                .shipIdOfBlock(world, afc);
        if (!(world.getTileEntity(afc) instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)
                || ship == null) {
            ProbeShared.send(sender, "{\"error\":\"no assembled ship's flight computer at that position\"}");
            return;
        }
        net.minecraft.util.math.AxisAlignedBB claim = dev.stannismod.stellurgy.integration.vs.VSIntegration
                .shipyardBoundsOf(world, java.util.UUID.fromString(ship));
        if (claim == null) {
            ProbeShared.send(sender, "{\"error\":\"the ship managing that block has no claim\",\"ship\":\"" + ship + "\"}");
            return;
        }
        BlockPos generator = null;
        BlockPos capacitor = null;
        for (net.minecraft.tileentity.TileEntity te
                : world.loadedTileEntityList.toArray(new net.minecraft.tileentity.TileEntity[0])) {
            if (te.isInvalid() || !(te instanceof dev.stannismod.stellurgy.tile.TileShipComponent)
                    || !((dev.stannismod.stellurgy.tile.TileShipComponent) te).belongsTo(afc)) {
                continue;
            }
            if (te instanceof dev.stannismod.stellurgy.tile.hyperdrive.TileHyperdriveGenerator) {
                generator = te.getPos();
            } else if (te instanceof dev.stannismod.stellurgy.tile.hyperdrive.TileJumpCapacitor) {
                capacitor = te.getPos();
            }
        }
        if (counts[0] > 0 && generator == null) {
            ProbeShared.send(sender, "{\"error\":\"coils asked for, and no generator is bound to this computer\"}");
            return;
        }
        if ((counts[1] > 0 || counts[2] > 0) && capacitor == null) {
            ProbeShared.send(sender, "{\"error\":\"cells or sinks asked for, and no capacitor is bound to this computer\"}");
            return;
        }
        net.minecraft.block.Block coil = dev.stannismod.stellurgy.api.StellurgyBlocks.blockHyperdriveCoil;
        net.minecraft.block.Block cell = dev.stannismod.stellurgy.api.StellurgyBlocks.blockJumpCapacitorCell;
        net.minecraft.block.Block sink = dev.stannismod.stellurgy.api.StellurgyBlocks.blockJumpHeatSink;
        String[] kinds = {"coils", "cells", "sinks", "emitters", "dampeners"};
        net.minecraft.block.Block[] blocks = {coil, cell, sink,
                dev.stannismod.stellurgy.api.StellurgyBlocks.blockJumpFieldEmitter,
                dev.stannismod.stellurgy.api.StellurgyBlocks.blockGravityDampener};
        // Planned in full before anything is placed, so a refusal leaves the ship as it was. A plan
        // reserves its cells, so a later run of the same request never lands on an earlier one's.
        java.util.Map<BlockPos, net.minecraft.block.Block> reserved = new java.util.HashMap<>();
        java.util.List<java.util.List<BlockPos>> runs = new java.util.ArrayList<>();
        for (int k = 0; k < kinds.length; k++) {
            java.util.List<BlockPos> roots;
            if (k == 0) {
                roots = walkOf(world, generator, java.util.Collections.singleton(coil), reserved);
            } else if (k <= 2) {
                java.util.Set<net.minecraft.block.Block> bank = new java.util.HashSet<>();
                bank.add(cell);
                bank.add(sink);
                roots = walkOf(world, capacitor, bank, reserved);
            } else {
                roots = java.util.Collections.singletonList(afc);
            }
            java.util.List<BlockPos> run = counts[k] == 0 ? new java.util.ArrayList<BlockPos>()
                    : freeRun(world, claim, roots, counts[k], reserved);
            if (run == null) {
                ProbeShared.send(sender, "{\"error\":\"no straight run of " + counts[k] + " free cells inside the"
                        + " claim for the " + kinds[k] + "\"}");
                return;
            }
            for (BlockPos at : run) {
                reserved.put(at, blocks[k]);
            }
            runs.add(run);
        }
        StringBuilder reply = new StringBuilder("{\"ok\":true,\"ship\":\"").append(ship).append('"');
        for (int k = 0; k < kinds.length; k++) {
            reply.append(",\"").append(kinds[k]).append("\":[");
            java.util.List<BlockPos> run = runs.get(k);
            for (int i = 0; i < run.size(); i++) {
                BlockPos at = run.get(i);
                world.setBlockState(at, blocks[k].getDefaultState(), 3);
                if (world.getBlockState(at).getBlock() != blocks[k]) {
                    ProbeShared.send(sender, "{\"error\":\"a " + kinds[k] + " block did not take at " + at
                            + "\",\"partial\":true}");
                    return;
                }
                reply.append(i == 0 ? "" : ",").append('[').append(at.getX()).append(',')
                        .append(at.getY()).append(',').append(at.getZ()).append(']');
            }
            reply.append(']');
        }
        ProbeShared.send(sender, reply.append('}').toString());
    }


    /**
     * {@code origin} and every block face-connected to it through {@code members}, nearest first,
     * counting a block this request has planned but not yet placed as already standing.
     */
    private static java.util.List<BlockPos> walkOf(net.minecraft.world.WorldServer world, BlockPos origin,
                                                   java.util.Set<net.minecraft.block.Block> members,
                                                   java.util.Map<BlockPos, net.minecraft.block.Block> planned) {
        java.util.List<BlockPos> walk = new java.util.ArrayList<>();
        java.util.Set<BlockPos> seen = new java.util.HashSet<>();
        walk.add(origin);
        seen.add(origin);
        for (int i = 0; i < walk.size(); i++) {
            for (net.minecraft.util.EnumFacing face : net.minecraft.util.EnumFacing.VALUES) {
                BlockPos next = walk.get(i).offset(face);
                net.minecraft.block.Block there = planned.containsKey(next)
                        ? planned.get(next) : world.getBlockState(next).getBlock();
                if (seen.add(next) && members.contains(there)) {
                    walk.add(next);
                }
            }
        }
        return walk;
    }


    /**
     * The first straight run of {@code n} free cells inside {@code claim} off any of {@code roots}.
     */
    private static java.util.List<BlockPos> freeRun(net.minecraft.world.WorldServer world,
                                                    net.minecraft.util.math.AxisAlignedBB claim,
                                                    java.util.List<BlockPos> roots, int n,
                                                    java.util.Map<BlockPos, net.minecraft.block.Block> reserved) {
        net.minecraft.util.EnumFacing[] order = {net.minecraft.util.EnumFacing.EAST,
                net.minecraft.util.EnumFacing.SOUTH, net.minecraft.util.EnumFacing.WEST,
                net.minecraft.util.EnumFacing.NORTH, net.minecraft.util.EnumFacing.UP};
        for (BlockPos root : roots) {
            for (net.minecraft.util.EnumFacing face : order) {
                java.util.List<BlockPos> run = new java.util.ArrayList<>();
                for (int i = 1; i <= n; i++) {
                    BlockPos at = root.offset(face, i);
                    if (reserved.containsKey(at) || !world.isAirBlock(at)
                            || at.getX() < claim.minX || at.getX() > claim.maxX
                            || at.getZ() < claim.minZ || at.getZ() > claim.maxZ) {
                        break;
                    }
                    run.add(at);
                }
                if (run.size() == n) {
                    return run;
                }
            }
        }
        return null;
    }


    void handleNav(MinecraftServer server, ICommandSender sender, String[] args) {
        if (args.length < 5) {
            ProbeShared.send(sender, "{\"error\":\"usage: nav <verb> <dim> <x> <y> <z> [...]\"}");
            return;
        }
        String verb = args[0];
        net.minecraft.world.WorldServer world = server.getWorld(ProbeShared.parseIntOr(args[1], 0));
        if (world == null) {
            ProbeShared.send(sender, "{\"error\":\"no such dim\"}");
            return;
        }
        BlockPos pos = new BlockPos(ProbeShared.parseIntOr(args[2], 0), ProbeShared.parseIntOr(args[3], 0), ProbeShared.parseIntOr(args[4], 0));

        if ("place".equalsIgnoreCase(verb)) {
            world.getChunkProvider().provideChunk(pos.getX() >> 4, pos.getZ() >> 4);
            world.setBlockState(pos, dev.stannismod.stellurgy.api.StellurgyBlocks
                    .blockNavigationComputer.getDefaultState(), 3);
            ProbeShared.send(sender, "{\"ok\":" + (navAt(world, pos) != null) + "}");
            return;
        }

        if ("lookup".equalsIgnoreCase(verb)) {
            if (!(world.getTileEntity(pos) instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer)) {
                ProbeShared.send(sender, "{\"error\":\"no flight computer at that position\"}");
                return;
            }
            dev.stannismod.stellurgy.navigation.ShipNavigation observation =
                    dev.stannismod.stellurgy.navigation.ShipNavigation.observedFrom(world, pos, null);
            dev.stannismod.stellurgy.tile.TileNavigationComputer chosen = observation.findNavComputer();
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("ok", true);
            info.put("found", chosen != null);
            if (chosen != null) {
                BlockPos linkedTo = chosen.getFlightComputerPos();
                info.put("linkedTo", java.util.Arrays.asList(linkedTo.getX(), linkedTo.getY(), linkedTo.getZ()));
            }
            ProbeShared.send(sender, ProbeShared.jsonMap(info));
            return;
        }
        if ("gate".equalsIgnoreCase(verb)) {
            // Asked about the ship whose FLIGHT computer sits at the given position - exactly the
            // production path, including finding the nav computer from it. Deliberately answerable for
            // a ship that has no navigation computer at all: that is the refusal under test.
            BlockPos afc = pos;
            java.util.UUID shipId = null;
            net.minecraft.tileentity.TileEntity te = world.getTileEntity(afc);
            if (te instanceof dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) {
                shipId = ((dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) te).getOrCreateShipId();
            }
            dev.stannismod.stellurgy.navigation.ShipNavigation ship =
                    new dev.stannismod.stellurgy.navigation.ShipNavigation(world, afc, shipId);
            dev.stannismod.stellurgy.navigation.JumpGate.Verdict verdict =
                    dev.stannismod.stellurgy.navigation.JumpGate.check(ship);
            ProbeShared.send(sender, "{\"ok\":true,\"allowed\":" + verdict.allowed()
                    + ",\"confirm\":" + verdict.needsConfirmation()
                    + ",\"navComputer\":" + ship.hasNavComputer()
                    + ",\"message\":" + (verdict.firstMessage() == null
                    ? "null" : "\"" + verdict.firstMessage() + "\"") + "}");
            return;
        }

        dev.stannismod.stellurgy.tile.TileNavigationComputer nav = navAt(world, pos);
        if (nav == null) {
            ProbeShared.send(sender, "{\"error\":\"no navigation computer at that position\"}");
            return;
        }

        if ("evidence".equalsIgnoreCase(verb) && args.length >= 6) {
            int slot = ProbeShared.parseIntOr(args[5], 0);
            if (slot < 0 || slot >= nav.getSizeInventory()) {
                ProbeShared.send(sender, "{\"error\":\"no crystal slot " + slot + "\"}");
                return;
            }
            // fine: both couplings held at exactly the required precision — the satisfying crystal.
            // coarse: five times too imprecise — the refused one. The VALUES are the universe
            // calibration's own couplings and the precision is the requirement's own derived
            // number, so this probe states nothing a second time; it records through the carrier
            // API a real production object, never a hand-built NBT stand-in.
            boolean fine = args.length < 7 || "fine".equalsIgnoreCase(args[6]);
            double required = dev.stannismod.stellurgy.hyperdrive.DriveEvidenceRequirement
                    .requiredFractionalUncertainty();
            double factor = fine ? required : required * 5d;
            double tidal = dev.stannismod.stellurgy.environment.VacuumCalibration.UNIVERSE.aGM2S2();
            double electromagnetic = dev.stannismod.stellurgy.environment.VacuumCalibration.UNIVERSE.aEM2S2T2();
            long observed = world.getTotalWorldTime();
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemMemoryCrystal);
            dev.stannismod.stellurgy.item.IMeasurementCarrier carrier =
                    (dev.stannismod.stellurgy.item.IMeasurementCarrier) stack.getItem();
            carrier.recordMeasurement(stack, new dev.stannismod.stellurgy.measurement.MeasurementRecord(
                    dev.stannismod.stellurgy.measurement.HyperphysicsQuantities.RESPONSE_COUPLING_TIDAL,
                    dev.stannismod.stellurgy.measurement.MeasurementRecord.Kind.DERIVED_COEFFICIENT,
                    tidal, tidal * factor, observed, "probe-reduction",
                    java.util.Collections.<dev.stannismod.stellurgy.measurement.MeasurementCondition>emptyList()));
            carrier.recordMeasurement(stack, new dev.stannismod.stellurgy.measurement.MeasurementRecord(
                    dev.stannismod.stellurgy.measurement.HyperphysicsQuantities.RESPONSE_COUPLING_ELECTROMAGNETIC,
                    dev.stannismod.stellurgy.measurement.MeasurementRecord.Kind.DERIVED_COEFFICIENT,
                    electromagnetic, electromagnetic * factor, observed, "probe-reduction",
                    java.util.Collections.<dev.stannismod.stellurgy.measurement.MeasurementCondition>emptyList()));
            nav.setInventorySlotContents(slot, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"precision\":\""
                    + (fine ? "fine" : "coarse") + "\"}");
            return;
        }
        if ("evidence-clear".equalsIgnoreCase(verb) && args.length >= 6) {
            int slot = ProbeShared.parseIntOr(args[5], 0);
            if (slot < 0 || slot >= nav.getSizeInventory()) {
                ProbeShared.send(sender, "{\"error\":\"no crystal slot " + slot + "\"}");
                return;
            }
            nav.setInventorySlotContents(slot, net.minecraft.item.ItemStack.EMPTY);
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"cleared\":true}");
            return;
        }

        if ("flight-computer".equalsIgnoreCase(verb) && args.length == 8) {
            BlockPos afcPos = new BlockPos(Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
            world.getChunkProvider().provideChunk(afcPos.getX() >> 4, afcPos.getZ() >> 4);
            world.setBlockState(afcPos, dev.stannismod.stellurgy.api.StellurgyBlocks
                    .blockAdvancedFlightComputer.getDefaultState(), 3);
            dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer afc =
                    (dev.stannismod.stellurgy.tile.TileAdvancedFlightComputer) world.getTileEntity(afcPos);
            nav.linkToFlightComputer(afcPos);
            ProbeShared.send(sender, "{\"ok\":true,\"shipId\":\"" + afc.getOrCreateShipId() + "\"}");
            return;
        }
        if ("body-view".equalsIgnoreCase(verb) && args.length == 6) {
            int bodyDim = Integer.parseInt(args[5]);
            dev.stannismod.stellurgy.universe.UniverseRegistry registry =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> location =
                    registry.coordForPlanet(bodyDim);
            if (!location.isPresent()) {
                throw new IllegalArgumentException("body has no registered address: " + bodyDim);
            }
            dev.stannismod.stellurgy.universe.SystemBody body = null;
            for (dev.stannismod.stellurgy.universe.SystemBody candidate : registry.bodiesAt(location.get())) {
                if (candidate.dimId() == bodyDim) {
                    body = candidate;
                    break;
                }
            }
            if (body == null) {
                throw new IllegalStateException("registered address does not resolve body: " + bodyDim);
            }
            long now = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
            dev.stannismod.stellurgy.space.GalacticCoord address = body.addressAt(now);
            dev.stannismod.stellurgy.space.GalacticCoord ship = nav.shipCoord();
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("ok", true);
            info.put("cell", body.name().cellKey());
            info.put("coord", java.util.Arrays.asList(address.sectorX(), address.sectorY(), address.sectorZ(),
                    address.localX(), address.localY(), address.localZ()));
            // The body's durable NAME cell beside its moving address: a record seeded from this
            // coord has entry.coord() equal to body.name(), so a test can pin what the console will
            // look up without depending on where the body happens to orbit at seeding time.
            info.put("nameCoord", java.util.Arrays.asList(body.name().sectorX(), body.name().sectorY(),
                    body.name().sectorZ(), body.name().localX(), body.name().localY(), body.name().localZ()));
            info.put("shipCell", ship == null ? null : ship.cellKey());
            info.put("distance", ship == null ? null : registry.distanceBetween(ship, address, now));
            info.put("orbitZoneBlocks", dev.stannismod.stellurgy.navigation.NavInfoRedaction.ORBIT_ZONE_BLOCKS);
            info.put("full", dev.stannismod.stellurgy.navigation.NavBodyView.of(body, null));
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(info));
            return;
        }
        if ("crystal-records".equalsIgnoreCase(verb) && args.length >= 7) {
            int slot = Integer.parseInt(args[5]);
            if (slot < 0 || slot >= nav.getSizeInventory()) {
                throw new IllegalArgumentException("no crystal slot " + slot);
            }
            com.google.gson.JsonArray records = new com.google.gson.JsonParser().parse(
                    String.join(" ", java.util.Arrays.copyOfRange(args, 6, args.length))).getAsJsonArray();
            dev.stannismod.stellurgy.navigation.CrystalMemory memory =
                    new dev.stannismod.stellurgy.navigation.CrystalMemory();
            for (com.google.gson.JsonElement element : records) {
                com.google.gson.JsonObject record = element.getAsJsonObject();
                String identity = record.get("identity").getAsString();
                int bodyDim;
                if ("body".equals(identity)) {
                    bodyDim = record.get("dim").getAsInt();
                    if (DimensionManager.getInstance().getDimensionPropertiesOrNull(bodyDim) == null) {
                        throw new IllegalArgumentException("unknown body dimension " + bodyDim);
                    }
                } else if ("point".equals(identity)) {
                    bodyDim = dev.stannismod.stellurgy.api.Constants.INVALID_PLANET;
                } else {
                    throw new IllegalArgumentException("identity must be body or point");
                }
                com.google.gson.JsonArray coord = record.getAsJsonArray("coord");
                if (coord.size() != 6) {
                    throw new IllegalArgumentException("coord requires three sector and three local components");
                }
                memory.record(new dev.stannismod.stellurgy.navigation.CrystalEntry(
                        dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                coord.get(0).getAsLong(), coord.get(1).getAsLong(), coord.get(2).getAsLong(),
                                coord.get(3).getAsLong(), coord.get(4).getAsLong(), coord.get(5).getAsLong()),
                        record.get("name").getAsString(),
                        dev.stannismod.stellurgy.universe.SystemBodyKind.valueOf(record.get("kind").getAsString()),
                        dev.stannismod.stellurgy.universe.InfoTier.valueOf(record.get("detail").getAsString()),
                        record.get("tick").getAsLong(), bodyDim));
            }
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(dev.stannismod.stellurgy.api.StellurgyItems.itemMemoryCrystal);
            net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
            tag.setBoolean("navSeeded", true);
            stack.setTagCompound(tag);
            dev.stannismod.stellurgy.item.ItemMemoryCrystal.writeMemory(stack, memory);
            nav.setInventorySlotContents(slot, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + "}");
            return;
        }
        if ("memories".equalsIgnoreCase(verb)) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("sourceCrystal", dev.stannismod.stellurgy.item.ItemMemoryCrystal.isCrystal(nav.getStackInSlot(0)));
            out.put("shipCrystal", dev.stannismod.stellurgy.item.ItemMemoryCrystal.isCrystal(nav.getStackInSlot(1)));
            out.put("source", navigationRecords(nav.getStackInSlot(0)));
            out.put("ship", navigationRecords(nav.getStackInSlot(1)));
            ProbeShared.send(sender, new com.google.gson.Gson().toJson(out));
            return;
        }
        if ("crystal".equalsIgnoreCase(verb) && args.length >= 7) {
            int slot = ProbeShared.parseIntOr(args[5], 0);
            int count = ProbeShared.parseIntOr(args[6], 0);
            long firstSector = args.length >= 8 ? ProbeShared.parseIntOr(args[7], 100) : 100;
            long observed = args.length >= 9 ? ProbeShared.parseIntOr(args[8], 1) : 1;
            net.minecraft.item.ItemStack stack = new net.minecraft.item.ItemStack(
                    dev.stannismod.stellurgy.api.StellurgyItems.itemMemoryCrystal);
            // Mark it seeded FIRST: this probe stocks an exactly-known set, and the starter
            // addresses would make the counts a test asserts depend on the world's planet list.
            dev.stannismod.stellurgy.navigation.CrystalMemory memory =
                    new dev.stannismod.stellurgy.navigation.CrystalMemory();
            for (int i = 0; i < count; i++) {
                memory.record(new dev.stannismod.stellurgy.navigation.CrystalEntry(
                        dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                                firstSector + i, 0L, 0L, 0L, 0L, 0L),
                        "probe-" + (firstSector + i),
                        dev.stannismod.stellurgy.universe.SystemBodyKind.PLANET,
                        dev.stannismod.stellurgy.universe.InfoTier.TELESCOPE, observed));
            }
            net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
            tag.setBoolean("navSeeded", true);
            stack.setTagCompound(tag);
            dev.stannismod.stellurgy.item.ItemMemoryCrystal.writeMemory(stack, memory);
            nav.setInventorySlotContents(slot, stack);
            ProbeShared.send(sender, "{\"ok\":true,\"slot\":" + slot + ",\"addresses\":"
                    + dev.stannismod.stellurgy.item.ItemMemoryCrystal
                    .memoryOf(nav.getStackInSlot(slot)).size() + "}");
            return;
        }
        if ("copy".equalsIgnoreCase(verb)) {
            int changed = nav.copySourceIntoShipCrystal();
            ProbeShared.send(sender, "{\"ok\":true,\"changed\":" + changed + ",\"ship\":" + nav.shipCrystal().size()
                    + ",\"source\":" + dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(
                            nav.getStackInSlot(dev.stannismod.stellurgy.tile.TileNavigationComputer.SLOT_SOURCE))
                    .size() + "}");
            return;
        }
        if ("erase".equalsIgnoreCase(verb)) {
            nav.eraseSourceCrystal();
            ProbeShared.send(sender, "{\"ok\":true,\"source\":"
                    + dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(
                            nav.getStackInSlot(dev.stannismod.stellurgy.tile.TileNavigationComputer.SLOT_SOURCE))
                    .size() + "}");
            return;
        }
        if ("sync".equalsIgnoreCase(verb) && args.length >= 6) {
            nav.setSyncChannel(ProbeShared.parseIntOr(args[5], 0));
            int changed = nav.syncOnChannel();
            ProbeShared.send(sender, "{\"ok\":true,\"changed\":" + changed
                    + ",\"ship\":" + nav.shipCrystal().size() + "}");
            return;
        }
        if ("link".equalsIgnoreCase(verb) && args.length >= 8) {
            nav.linkToFlightComputer(new BlockPos(ProbeShared.parseIntOr(args[5], 0), ProbeShared.parseIntOr(args[6], 0),
                    ProbeShared.parseIntOr(args[7], 0)));
            ProbeShared.send(sender, "{\"ok\":true,\"linked\":" + nav.isLinked() + "}");
            return;
        }
        if ("target".equalsIgnoreCase(verb) && args.length >= 8) {
            nav.setTarget(dev.stannismod.stellurgy.space.GalacticCoord.ofSectorLocal(
                    ProbeShared.parseIntOr(args[5], 0), ProbeShared.parseIntOr(args[6], 0), ProbeShared.parseIntOr(args[7], 0), 0L, 0L, 0L));
            ProbeShared.send(sender, "{\"ok\":true,\"target\":\"" + nav.getTarget().cellKey() + "\"}");
            return;
        }
        // target-body <dim> <x> <y> <z> <bodyDim>: aim the console at a BODY the way the pick button
        // does, rather than at a raw coordinate. This is the path that predicts where the body will
        // be, so it is the one that reads a clock; `target` above sets a fixed point and reads none.
        if ("target-body".equalsIgnoreCase(verb) && args.length >= 6) {
            int bodyDim = ProbeShared.parseIntOr(args[5], dev.stannismod.stellurgy.api.Constants.INVALID_PLANET);
            dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                    dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
            java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> observed =
                    reg == null ? java.util.Optional.<dev.stannismod.stellurgy.space.GalacticCoord>empty()
                            : reg.coordForPlanet(bodyDim);
            if (!observed.isPresent()) {
                ProbeShared.send(sender, "{\"error\":\"no such body\",\"bodyDim\":" + bodyDim + "}");
                return;
            }
            nav.setTargetBody(bodyDim, observed.get());
            ProbeShared.send(sender, "{\"ok\":true,\"targetDim\":" + nav.getTargetDim()
                    + ",\"target\":" + (nav.getTarget() == null
                    ? "null" : "\"" + nav.getTarget().cellKey() + "\"") + "}");
            return;
        }
        // refresh <dim> <x> <y> <z>: re-run the console's own aim, now. The production method, the
        // one both the 20-tick console update and the jump trigger call; driving it directly keeps a
        // test off the tick cadence, which is timing it has no reason to depend on.
        if ("refresh".equalsIgnoreCase(verb)) {
            nav.refreshTarget();
            ProbeShared.send(sender, "{\"ok\":true,\"target\":" + (nav.getTarget() == null
                    ? "null" : "\"" + nav.getTarget().cellKey() + "\"") + "}");
            return;
        }
        if ("cleartarget".equalsIgnoreCase(verb)) {
            nav.setTarget(null);
            ProbeShared.send(sender, "{\"ok\":true,\"target\":null}");
            return;
        }
        // modules — build the console's container ON THIS (server) side, the way
        // GuiHandler.getServerGuiElement does when a player right-clicks it, and report what came
        // back. A GUI that fails to open leaves NO trace a test can read: the interaction returns
        // SUCCESS, the screen simply never appears, and the child JVM's log dies with the harness.
        // This turns that silence into an answer: "slots" counts the container's real slot list,
        // "modules" keeps the legacy key (the module grid is gone; the interface answers 0).
        if ("modules".equalsIgnoreCase(verb)) {
            try {
                // The container is built the way the handler builds it for the player who opens the
                // screen, and that player is the headless probe player: a command's console sender
                // is never the one a screen belongs to, and the constructor needs his hotbar.
                EntityPlayerMP player = probe.fakePlayer;
                ContainerNavigationComputer container = new ContainerNavigationComputer(player, nav);
                java.util.List<dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase> modules =
                        nav.getModules(0, player);
                ProbeShared.send(sender, "{\"ok\":true,\"built\":true,\"modules\":"
                        + (modules == null ? -1 : modules.size())
                        + ",\"slots\":" + container.inventorySlots.size() + "}");
            } catch (Throwable failure) {
                ProbeShared.send(sender, "{\"ok\":true,\"built\":false,\"error\":\""
                        + ProbeShared.escapeJson(failure.getClass().getName() + ": " + failure.getMessage()) + "\"}");
            }
            return;
        }
        if ("status".equalsIgnoreCase(verb)) {
            // The target is reported as the pair it actually is: WHICH BODY the ship is aimed at
            // (targetDim, the durable half) and WHERE the computer predicts that body will be when
            // the ship arrives (target, which moves while the body orbits). A caller that wants to
            // know whether the destination is somewhere a ship can put down must ask about the BODY
            // - the predicted cell holds it only at arrival, so reading `cell-info` on it now says
            // nothing. Everything below is read back out of production, never recomputed here.
            int targetDim = nav.getTargetDim();
            String targetKind = "null";
            String descend = "false";
            boolean slotWorld = false;
            // Where the aim points and where the aimed body actually is, at the space clock — as
            // ABSOLUTE positions, and that is the whole reading. The in-cell offsets beside them are
            // components, kept so a caller can see WHICH one moved rather than only that a magnitude
            // changed; they are not the miss and must never be differenced as though they were.
            //
            // They were, and it was right while a moon moved inside its parent's cell. A moon's cell
            // now RIDES the moon, so both offsets are identically zero at every tick and their
            // difference is zero on a broken build and a working one alike — an instrument that
            // cannot report the defect it exists for. The aim's absolute position still moves with
            // the clock, because its CELL does.
            String targetLocal = "null";
            String bodyNowLocal = "null";
            String targetAbs = "null";
            String bodyNowAbs = "null";
            String aimMissNow = "null";
            long navClock = dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock();
            dev.stannismod.stellurgy.space.AbsolutePos aimAt = null;
            if (nav.getTarget() != null) {
                targetLocal = "[" + nav.getTarget().localX() + "," + nav.getTarget().localY()
                        + "," + nav.getTarget().localZ() + "]";
                aimAt = dev.stannismod.stellurgy.space.SpaceSubsystem
                        .cellFrameOriginAt(nav.getTarget(), navClock)
                        .plus(nav.getTarget().localX(), nav.getTarget().localY(),
                                nav.getTarget().localZ());
                targetAbs = ProbeShared.absTriple(aimAt);
            }
            if (targetDim != dev.stannismod.stellurgy.api.Constants.INVALID_PLANET) {
                slotWorld = dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims().contains(targetDim);
                dev.stannismod.stellurgy.universe.UniverseRegistry reg =
                        dev.stannismod.stellurgy.universe.UniverseRegistry.get(server);
                java.util.Optional<dev.stannismod.stellurgy.space.GalacticCoord> where =
                        reg == null ? java.util.Optional.<dev.stannismod.stellurgy.space.GalacticCoord>empty()
                                : reg.coordForPlanet(targetDim);
                if (where.isPresent()) {
                    for (dev.stannismod.stellurgy.universe.SystemBody b : reg.bodiesAt(where.get())) {
                        if (b.dimId() == targetDim) {
                            targetKind = "\"" + b.kind() + "\"";
                            descend = Boolean.toString(b.isDescendTarget());
                            dev.stannismod.stellurgy.space.BlockDelta here =
                                    b.inCellOffsetAt(navClock);
                            bodyNowLocal = "[" + here.dx() + "," + here.dy() + "," + here.dz() + "]";
                            dev.stannismod.stellurgy.space.AbsolutePos bodyAt =
                                    b.absoluteAt(navClock);
                            bodyNowAbs = ProbeShared.absTriple(bodyAt);
                            if (aimAt != null) {
                                aimMissNow = Double.toString(aimAt.distanceTo(bodyAt));
                            }
                            break;
                        }
                    }
                }
            }
            BlockPos linkedComputer = nav.getFlightComputerPos();
            String linkedPosition = linkedComputer == null ? "null" : "[" + linkedComputer.getX()
                    + "," + linkedComputer.getY() + "," + linkedComputer.getZ() + "]";
            ProbeShared.send(sender, "{\"ok\":true,\"linked\":" + nav.isLinked()
                    + ",\"flightComputer\":" + linkedPosition
                    + ",\"target\":" + (nav.getTarget() == null ? "null" : "\"" + nav.getTarget().cellKey() + "\"")
                    + ",\"targetDim\":" + targetDim
                    + ",\"targetResolved\":" + nav.isTargetResolved()
                    + ",\"targetKind\":" + targetKind
                    + ",\"targetDescendTarget\":" + descend
                    + ",\"targetSlotWorld\":" + slotWorld
                    + ",\"ship\":" + nav.shipCrystal().size()
                    + ",\"source\":" + dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(
                    nav.getStackInSlot(
                            dev.stannismod.stellurgy.tile.TileNavigationComputer.SLOT_SOURCE)).size()
                    + ",\"armed\":" + nav.isArmed()
                    + ",\"targetLocal\":" + targetLocal
                    + ",\"bodyNowLocal\":" + bodyNowLocal
                    + ",\"targetAbs\":" + targetAbs
                    + ",\"bodyNowAbs\":" + bodyNowAbs
                    + ",\"aimMissNow\":" + aimMissNow
                    // Both clocks, so a caller measures the INPUT of an aim rather than only its
                    // outcome: an aim that agrees with the body proves nothing if the two clocks
                    // never diverged in the first place.
                    + ",\"spaceClock\":" + dev.stannismod.stellurgy.space.SpaceSubsystem.spaceClock()
                    + ",\"proxyClock\":"
                    + dev.stannismod.stellurgy.Stellurgy.proxy.getWorldTimeUniversal(0)
                    + ",\"channel\":" + nav.getSyncChannel() + "}");
            return;
        }
        ProbeShared.send(sender, "{\"error\":\"unknown nav verb\"}");
    }


    private static List<Map<String, Object>> navigationRecords(net.minecraft.item.ItemStack stack) {
        List<Map<String, Object>> records = new java.util.ArrayList<>();
        for (dev.stannismod.stellurgy.navigation.CrystalEntry entry
                : dev.stannismod.stellurgy.item.ItemMemoryCrystal.memoryOf(stack).list()) {
            Map<String, Object> record = new LinkedHashMap<>();
            dev.stannismod.stellurgy.space.GalacticCoord coord = entry.coord();
            record.put("dim", entry.dimId());
            record.put("cell", coord.cellKey());
            record.put("coord", java.util.Arrays.asList(coord.sectorX(), coord.sectorY(), coord.sectorZ(),
                    coord.localX(), coord.localY(), coord.localZ()));
            record.put("name", entry.name());
            record.put("kind", entry.kind().name());
            record.put("detail", entry.detail().name());
            record.put("tick", entry.observedTick());
            records.add(record);
        }
        return records;
    }


    /** One body of a {@code space cell-info} list. */
    static void appendCellInfoBody(StringBuilder out,
                                           dev.stannismod.stellurgy.universe.SystemBody b) {
        out.append("{\"dim\":").append(b.dimId()).append(",\"kind\":\"").append(b.kind())
                .append("\",\"cell\":\"").append(b.name().cellKey())
                .append("\",\"descendTarget\":").append(b.isDescendTarget())
                // Whether that dimension is one of the space subsystem's own SLOT worlds rather than
                // a real planet. Reported without loading the world, so it is safe to ask about a
                // body a caller has not decided to visit yet.
                .append(",\"slotWorld\":").append(
                        dev.stannismod.stellurgy.Stellurgy.serverState().slots.slotDims().contains(b.dimId()))
                .append('}');
    }


    /**
     * The navigation computer at {@code pos}, or {@code null}.
     */
    private static dev.stannismod.stellurgy.tile.TileNavigationComputer navAt(
            net.minecraft.world.World world, BlockPos pos) {
        net.minecraft.tileentity.TileEntity te = world.getTileEntity(pos);
        return te instanceof dev.stannismod.stellurgy.tile.TileNavigationComputer
                ? (dev.stannismod.stellurgy.tile.TileNavigationComputer) te : null;
    }

}