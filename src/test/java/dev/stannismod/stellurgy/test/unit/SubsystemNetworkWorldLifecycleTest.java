package dev.stannismod.stellurgy.test.unit;

/**
 * Network ownership and world release need no terrain or Minecraft tick loop. The actual World
 * constructor supplies the provider and side flag; unexpected terrain requests fail. Everything
 * belongs to the test, with no registration in a running mod session and no constructor bypass.
 */
public class SubsystemNetworkWorldLifecycleTest {
    @org.junit.BeforeClass public static void bootstrap() {
        dev.stannismod.stellurgy.test.MinecraftBootstrap.ensure();
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-NET-05")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#of",
            at = "if (world == null)", replacedBy = "if (Boolean.FALSE)",
            fails = "a missing world is rejected as an invalid owner", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#requireServerSide",
            at = "if (world.isRemote)", replacedBy = "if (Boolean.FALSE)",
            fails = "client requests cannot reach server network tables even without a running session", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#of",
            at = "throw new IllegalStateException(\"no subsystem networks: the server holding dim \" + world.provider.getDimension() + \" has not started or has already stopped\");",
            replacedBy = "return new SubsystemNetworkManager();",
            fails = "a server world without its session cannot manufacture an empty manager", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#getState",
            at = "return current == null ? null : current.stateAt(domain, world, pos);",
            replacedBy = "return current == null ? new SubsystemNetworkState() : current.stateAt(domain, world, pos);",
            fails = "absent session and null arguments report absence rather than a fabricated network", on = "2026-12-08")
    @org.junit.Test public void sideAndLifetimeAreCheckedBeforeAnyServerTableCanBeUsed() {
        if (dev.stannismod.stellurgy.Stellurgy.subsystemNetworks() != null)
            throw new IllegalStateException("This fast fixture requires no running server session");
        WorldInput clientWorld = new WorldInput(31, true), serverWorld = new WorldInput(31, false);
        dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain domain = domain("authority");
        org.junit.Assert.assertEquals("a missing world is rejected as an invalid owner", IllegalArgumentException.class,
                failureOf(() -> dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.of(null)));
        java.util.List<Class<?>> failures = new java.util.ArrayList<>();
        failures.add(failureOf(() -> dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.of(clientWorld)));
        for (dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain requested :
                new dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain[]{domain, null})
            for (net.minecraft.util.math.BlockPos position : new net.minecraft.util.math.BlockPos[]{net.minecraft.util.math.BlockPos.ORIGIN, null})
                failures.add(failureOf(() -> dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.getState(requested, clientWorld, position)));
        org.junit.Assert.assertEquals("client requests cannot reach server network tables even without a running session",
                java.util.Collections.nCopies(failures.size(), dev.stannismod.stellurgy.util.WrongSideException.class), failures);
        org.junit.Assert.assertEquals("a server world without its session cannot manufacture an empty manager",
                IllegalStateException.class, failureOf(() -> dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.of(serverWorld)));
        java.util.List<dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState> absent = new java.util.ArrayList<>();
        for (dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain requested :
                new dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain[]{domain, null})
            for (net.minecraft.world.World world : new net.minecraft.world.World[]{serverWorld, null})
                for (net.minecraft.util.math.BlockPos position : new net.minecraft.util.math.BlockPos[]{net.minecraft.util.math.BlockPos.ORIGIN, null})
                    absent.add(dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager.getState(requested, world, position));
        org.junit.Assert.assertEquals("absent session and null arguments report absence rather than a fabricated network",
                java.util.Collections.nCopies(absent.size(), null), absent);
    }

    @dev.stannismod.stellurgy.test.contract.Pins("INV-NET-05")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "TileEntityShieldCable#onLoad",
            at = "if (world != null && !world.isRemote)", replacedBy = "if (world != null)",
            fails = "client tile lifecycle callbacks stay outside server network ownership", on = "2026-12-08")
    @org.junit.Test public void clientNodeCallbacksStayOutsideServerOwnership() {
        WorldInput world = new WorldInput(31, true);
        java.util.List<net.minecraft.tileentity.TileEntity> tiles = java.util.Arrays.asList(
                new dev.stannismod.stellurgy.affs.te.TileEntityShieldGenerator(),
                new dev.stannismod.stellurgy.affs.te.TileEntityShieldCable(),
                new dev.stannismod.stellurgy.affs.te.TileEntityShieldAccumulator(),
                new dev.stannismod.stellurgy.affs.te.TileEntityFieldGenerator(),
                new dev.stannismod.stellurgy.affs.te.TileEntityContourInjector(),
                new dev.stannismod.stellurgy.affs.te.TileEntityShieldConsole(),
                new dev.stannismod.stellurgy.tile.atmosphere.TileVentilationDuct(),
                new dev.stannismod.stellurgy.tile.atmosphere.TileVentilationPort(),
                new dev.stannismod.stellurgy.tile.atmosphere.TileLifeSupportPlant(),
                new dev.stannismod.stellurgy.tile.heat.TileHeatPipe(),
                new dev.stannismod.stellurgy.tile.weapon.TileWeaponConsole(),
                new dev.stannismod.stellurgy.tile.weapon.TileTurret(),
                new dev.stannismod.stellurgy.tile.sensor.TileFireControlSensor());
        java.util.List<String> failures = new java.util.ArrayList<>();
        for (net.minecraft.tileentity.TileEntity tile : tiles) {
            tile.setWorld(world); tile.setPos(net.minecraft.util.math.BlockPos.ORIGIN);
            java.util.List<Runnable> callbacks = new java.util.ArrayList<>();
            callbacks.add(tile::onLoad);
            if (tile instanceof net.minecraft.util.ITickable) callbacks.add(((net.minecraft.util.ITickable) tile)::update);
            callbacks.add(tile::onChunkUnload); callbacks.add(tile::invalidate);
            for (Runnable callback : callbacks) {
                Class<?> failure = failureOf(callback);
                if (failure != null) failures.add(tile.getClass().getName() + ":" + failure.getName());
            }
        }
        org.junit.Assert.assertEquals("client tile lifecycle callbacks stay outside server network ownership",
                java.util.Collections.emptyList(), failures);
    }

    @dev.stannismod.stellurgy.test.contract.Pins({"INV-NET-06", "INV-NET-05"})
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#stateAt",
            at = "if (domain == null || world == null || pos == null) { return null; }",
            replacedBy = "if (domain == null || world == null || pos == null) { return new SubsystemNetworkState(); }",
            fails = "null arguments remain absence when the manager already owns solved networks", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#releaseWorld",
            at = "byDim.remove(world.provider.getDimension());", replacedBy = "",
            fails = "unloading one world discards its solved states in every domain", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#releaseWorld",
            at = "registry.clearWorld(domain, world);", replacedBy = "",
            fails = "unloading one world discards its nodes in every domain", on = "2026-12-08")
    @dev.stannismod.stellurgy.test.contract.RedWitness(member = "SubsystemNetworkManager#releaseWorld",
            at = "byDim.remove(world.provider.getDimension());", replacedBy = "byDim.clear();",
            fails = "a different world's state and nodes survive the unload", on = "2026-12-08")
    @org.junit.Test public void releasingAWorldDropsAllItsDomainsAndPreservesTheOtherWorld() throws Exception {
        dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager manager =
                new dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkManager();
        WorldInput first = new WorldInput(-1, false), second = new WorldInput(47, false);
        java.util.List<ControllerInput> firstNodes = new java.util.ArrayList<>(), secondNodes = new java.util.ArrayList<>();
        java.lang.reflect.Method stateAt = manager.getClass().getDeclaredMethod("stateAt",
                dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain.class, net.minecraft.world.World.class,
                net.minecraft.util.math.BlockPos.class);
        java.lang.reflect.Method release = manager.getClass().getDeclaredMethod("releaseWorld", net.minecraft.world.World.class);
        stateAt.setAccessible(true); release.setAccessible(true);
        for (int i = 0; i < 3; i++) {
            dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain commodity = domain("commodity-" + i);
            ControllerInput a = new ControllerInput(commodity, first, new net.minecraft.util.math.BlockPos(i * 4, 64, 0));
            ControllerInput b = new ControllerInput(commodity, second, new net.minecraft.util.math.BlockPos(i * 4, 64, 0));
            manager.register(a); manager.register(b);
            manager.tick(commodity, first); manager.tick(commodity, second);
            if (a.received == null || b.received == null || manager.nodesIn(commodity, first, ControllerInput.class).size() != 1
                    || manager.nodesIn(commodity, second, ControllerInput.class).size() != 1)
                throw new IllegalStateException("The owned fixture did not produce both worlds' states and nodes");
            firstNodes.add(a); secondNodes.add(b);
        }
        java.util.List<Object> absent = new java.util.ArrayList<>();
        for (ControllerInput node : firstNodes)
            for (dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain requested :
                    new dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain[]{node.domain, null})
                for (net.minecraft.world.World world : new net.minecraft.world.World[]{first, null})
                    for (net.minecraft.util.math.BlockPos position : new net.minecraft.util.math.BlockPos[]{node.position, null})
                        if (requested == null || world == null || position == null)
                            absent.add(stateAt.invoke(manager, requested, world, position));
        org.junit.Assert.assertEquals("null arguments remain absence when the manager already owns solved networks",
                java.util.Collections.nCopies(absent.size(), null), absent);
        release.invoke(manager, first);
        boolean removedStates = true, removedNodes = true, preservedOther = true;
        for (int i = 0; i < firstNodes.size(); i++) {
            ControllerInput a = firstNodes.get(i), b = secondNodes.get(i);
            removedStates &= stateAt.invoke(manager, a.domain, first, a.position) == null;
            removedNodes &= manager.nodesIn(a.domain, first, ControllerInput.class).isEmpty();
            preservedOther &= stateAt.invoke(manager, b.domain, second, b.position) == b.received
                    && manager.nodesIn(b.domain, second, ControllerInput.class).equals(java.util.Collections.singletonList(b));
        }
        org.junit.Assert.assertTrue("unloading one world discards its solved states in every domain", removedStates);
        org.junit.Assert.assertTrue("unloading one world discards its nodes in every domain", removedNodes);
        org.junit.Assert.assertTrue("a different world's state and nodes survive the unload", preservedOther);
    }

    private static dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain domain(String name) {
        return new dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain(name) { };
    }

    private static Class<?> failureOf(Runnable call) {
        try { call.run(); return null; }
        catch (RuntimeException failure) { return failure.getClass(); }
    }

    private static final class WorldInput extends net.minecraft.world.World {
        private WorldInput(int dimension, boolean client) {
            super(null, new net.minecraft.world.storage.WorldInfo(new net.minecraft.world.WorldSettings(0L,
                    net.minecraft.world.GameType.CREATIVE, false, false, net.minecraft.world.WorldType.FLAT), "network-input"),
                    new net.minecraft.world.WorldProviderSurface(), new net.minecraft.profiler.Profiler(), client);
            provider.setDimension(dimension);
        }

        @Override protected net.minecraft.world.chunk.IChunkProvider createChunkProvider() {
            throw new UnsupportedOperationException("This input has no terrain");
        }

        @Override protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
            throw new UnsupportedOperationException("A network law must not request terrain");
        }
    }

    private static final class ControllerInput implements dev.stannismod.stellurgy.subsystem.network.ISubsystemNetworkController {
        private final dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain domain;
        private final WorldInput world;
        private final net.minecraft.util.math.BlockPos position;
        private dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState received;

        private ControllerInput(dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain domain,
                                WorldInput world, net.minecraft.util.math.BlockPos position) {
            this.domain = domain; this.world = world; this.position = position;
        }
        @Override public dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkDomain getNetworkDomain() { return domain; }
        @Override public net.minecraft.world.World getNodeWorld() { return world; }
        @Override public net.minecraft.util.math.BlockPos getNodePos() { return position; }
        @Override public void applyNetworkState(dev.stannismod.stellurgy.subsystem.network.SubsystemNetworkState state) { received = state; }
    }
}
