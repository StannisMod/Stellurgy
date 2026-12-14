// CONTROL FIXTURE for the checkModuleBoundary build task. Never compiled, never shipped.
// Every LOOK-ALIKE the rule must stay silent on. A finding here means the gate is too broad
// and would refuse legitimate pure code. Minecraft and Forge imports are LEGAL in the pure
// root - the boundary runs along bootstrap necessity, not import purity - so long as no
// registration dependence or bootstrap read rides on them:
import net.minecraft.util.math.Vec3i;
import net.minecraft.nbt.NBTTagCompound;
import static net.minecraft.util.math.MathHelper.clamp;

public class LegitimateLookAlikes {
    // NBT is a data type: constructing one needs neither a boot nor a registry.
    Object tag = new NBTTagCompound();
    Object vec = new Vec3i(1, 2, 3);
    Object clamped = clamp(0.0F, 0.0F, 1.0F);

    // Prose may NAME the forbidden things, because naming is not using. The javadoc form is
    // the measured trap: a {@code StellurgyConfiguration} mention once filed a mechanically
    // clean file as coupled.
    /** Tuned by {@code StellurgyConfiguration} in production; see also GameRegistry notes. */
    // net.minecraft.init.Blocks.TNT in a comment is still prose.
    /* Block comments too: Stellurgy.instance and LibVulpes.instance and
       Minecraft.getMinecraft() named across lines. */

    // String and char literals are data, not type uses - and may carry //, /* or quotes.
    String a = "net.minecraft.init.Blocks.TNT";
    String b = "GameRegistry.register";
    String c = "Minecraft.getMinecraft()";
    String d = "// url: https://example.com/x";
    String e = "/* not a comment even though it looks like one */";
    String f = "escaped \" FMLCommonHandler.instance \" quote";
    char quote = '"';
    String g = "net.minecrafter.example";
    String h = "net.minecraftforgez.example";
    String i2 = "https://x"; Object afterUrl = null;

    // 'instance' as a bare member, and inside longer names - neither is a bootstrap singleton.
    Object instance = null;
    int stellurgyInstanceCount = 0;
    int libVulpesInstances = 0;

    // Longer names that merely START like a bootstrap, holder or registry name.
    Object helper = StellurgyConfigurationHolder.INSTANCE;
    Object helper2 = StellurgyBlocksHelper.dummy;
    Object helper3 = AudioRegistryHelper.dummy;
    Object helper4 = GameRegistryLike.dummy;
    Object helper5 = ForgeRegistriesLike.dummy;
    Object helper6 = GameDataLike.dummy;

    // Method and receiver names that merely START like a registry API call.
    Object x1 = setRegistryNames(null);
    Object x2 = registerTileEntities(null);
    Object x3 = BlockLike.getBlockFromName("x");
    Object x4 = ItemHelper.getItemFromName("x");
    Object x5 = ItemLike.getByNameOrId("x");

    // Singleton look-alikes.
    Object y1 = MinecraftLike.getMinecraft();
    Object y2 = FMLCommonHandlerLike.instance;
    Object y3 = Stellurgy.proxyHelper;

    // Code after a line comment stays dead.
    Object z = null; // GameRegistry.register(x) inside the comment
}
