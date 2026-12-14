// CONTROL FIXTURE for the checkModuleBoundary build task. Never compiled, never shipped.
// Every LOOK-ALIKE the rule must stay silent on. A finding here means the gate is too broad
// and would refuse legitimate pure code. Prose may name the forbidden namespaces, because
// naming them is not importing them:
//   this root must not import net.minecraft or net.minecraftforge types, by compile error.

public class LegitimateLookAlikes {
    // A string literal naming an MC class is data, not a type use:
    String described = "net.minecraft.world.World";

    // 'instance' as a bare member, and inside other names - neither is one of the
    // two bootstrap singletons:
    Object instance = null;
    int stellurgyInstanceCount = 0;
    int libVulpesInstances = 0;

    // A longer name that merely starts like the bootstrap config class:
    Object helper = StellurgyConfigurationHolder.INSTANCE;

    // Namespaces that merely resemble Minecraft's:
    String a = "net.minecrafter.example";
    String b = "net.minecraftforgez.example";
}
