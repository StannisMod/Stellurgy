package dev.stannismod.stellurgy.command.sub;

import dev.stannismod.stellurgy.Stellurgy;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;

/** Operator entry for building an installed pack archetype through the ordinary assembly service. */
public final class CraftCommand extends StellurgyCommand {
    @Override public String getName() { return "craft"; }
    @Override public String getUsage(ICommandSender sender) { return "commands.stellurgy.craft.usage"; }
    @Override public int getRequiredPermissionLevel() { return 2; }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (args.length != 6 || !"assemble".equals(args[0])) throw wrongUsage(sender);
        int dimension = parseInt(args[2]);
        BlockPos origin = new BlockPos(parseInt(args[3]), parseInt(args[4]), parseInt(args[5]));
        // Never create a dimension as a side effect of a mistyped destination.
        WorldServer world = net.minecraftforge.common.DimensionManager.getWorld(dimension);
        if (world == null) throw new CommandException("commands.stellurgy.craft.worldUnavailable", dimension);
        try {
            java.util.UUID queued = Stellurgy.serverState().craftArchetypes.assemble(world, origin, args[1]);
            sender.sendMessage(new TextComponentTranslation("commands.stellurgy.craft.queued", args[1], queued));
        } catch (IllegalArgumentException refused) {
            throw new CommandException("commands.stellurgy.craft.refused", args[1], refused.getMessage());
        }
    }
}
