// CONTROL FIXTURE for the checkModuleBoundary build task. Never compiled, never shipped.
// Every offence shape the gate must fire on, in one file; the task's manifest in build.gradle
// names this file and the kinds it must produce. If the rule stops seeing one of them, the
// task itself goes red with "planted offence NOT detected" - a silent checker is a broken one.
// The two import lines carry registration:init-import; the fully-qualified use carries
// registration:init-fqn.
import net.minecraft.init.Blocks;
import static net.minecraft.init.Items.AIR;

public class PlantedOffence {
    // Bootstrap statics - the three singletons that drag the Forge boot in.
    Object a = StellurgyConfiguration.dummy;
    Object b = Stellurgy.instance;
    Object c = LibVulpes.instance;

    // Registration: vanilla init-package statics, by the imports above and fully qualified here.
    Object d = net.minecraft.init.Blocks.TNT;
    Object e = Blocks.AIR;

    // Registration: the holders our RegistryEvent.Register handlers fill.
    Object f = StellurgyBlocks.dummy;
    Object g = StellurgyItems.dummy;
    Object h = LibVulpesBlocks.dummy;
    Object i = LibVulpesItems.dummy;
    Object j = AudioRegistry.laserDrill;
    Object k = AdvancedForceFieldSystem.dummy;

    // Registration: the registry API itself.
    Object l = GameRegistry.dummy(null);
    Object m = ForgeRegistries.BLOCKS;
    Object n = EntityRegistry.dummy();
    Object o = GameData.getBlockStateMap();
    Object p = dummy().setRegistryName("planted");
    Object q = registerTileEntity(null, "planted");

    // Registration: registry lookups by name - they read whatever the boot registered.
    Object r = Block.getBlockFromName("planted");
    Object s = Item.getItemFromName("planted");
    Object t = Item.getByNameOrId("planted");

    // Boot singletons.
    Object u = Minecraft.getMinecraft();
    Object v = FMLCommonHandler.instance;
    Object w = Stellurgy.proxy;
}
