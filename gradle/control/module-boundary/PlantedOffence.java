// CONTROL FIXTURE for the checkModuleBoundary build task. Never compiled, never shipped.
// Every offence shape the gate must fire on, in one file; the task's manifest in build.gradle
// names this file and the kinds it must produce. If the rule stops seeing one of them, the
// task itself goes red with "planted offence NOT detected" - a silent checker is a broken one.
import net.minecraft.util.math.Vec3i;
import static net.minecraftforge.fml.common.FMLCommonHandler.instance;

public class PlantedOffence {
    Object a = StellurgyConfiguration.dummy;
    Object b = Stellurgy.instance;
    Object c = LibVulpes.instance;
}
