package dev.stannismod.stellurgy.test.mixin;

import dev.stannismod.stellurgy.libvulpes.inventory.modules.ModuleBase;
import dev.stannismod.stellurgy.tile.satellite.TerminalReadout;
import dev.stannismod.stellurgy.tile.satellite.TileSatelliteTerminal;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * The terminal's status as the CLIENT holds it, recorded where that copy becomes what the screen
 * shows, for {@code SatelliteClientGroupTest}: {@code satellite_terminal_status} —
 * {@code dim}/{@code x}/{@code y}/{@code z} (the terminal's place), {@code status} (the
 * {@link TileSatelliteTerminal.Outcome} of its last try, as an ordinal in the enum's declaration
 * order), {@code data} and {@code maxData} (the last contact's points still aboard, and the capacity
 * they sit in). Written at the copy's two moments: when the client applies the server's terminal
 * state (the chunk tag, and every settle push), and when the screen is built from that copy (the
 * GUI's opening) — so an await on a terminal's place and outcome is satisfied by whichever came
 * last, the opening or the push that carried the outcome.
 *
 * <p>An OBSERVATION: reads the tile's own accessors, changes nothing. The record fires for every
 * client application of THIS terminal's state, screen open or not; a reader selects a terminal by
 * its place fields and an outcome by {@code status}. Silent about: the server's applications of the
 * same reader (the server settles and pushes; its copy is the source this one mirrors), and the
 * render pass — the screen redraws every frame from the copy, and none of those frames is a
 * decision.</p>
 */
@Mixin(TileSatelliteTerminal.class)
public abstract class MixinSatelliteTerminalStatusEvents {

    @Inject(method = "getModules", at = @At("RETURN"), require = 1)
    private void stellurgyTest$statusShown(int ID, EntityPlayer player, CallbackInfoReturnable<List<ModuleBase>> cir) {
        stellurgyTest$record();
    }

    @Inject(method = "readTerminalData", at = @At("RETURN"), require = 1)
    private void stellurgyTest$statusApplied(NBTTagCompound nbt, CallbackInfo ci) {
        stellurgyTest$record();
    }

    private void stellurgyTest$record() {
        TileSatelliteTerminal self = (TileSatelliteTerminal) (Object) this;
        if (self.getWorld() == null || !self.getWorld().isRemote) {
            return;
        }
        TestTrace.instrumentHere("satellite_terminal_status");
        TerminalReadout.Contact last = self.readout().last();
        TestTrace.recordHere("satellite_terminal_status",
                "\"dim\":" + self.getWorld().provider.getDimension()
                        + ",\"x\":" + self.getPos().getX()
                        + ",\"y\":" + self.getPos().getY()
                        + ",\"z\":" + self.getPos().getZ()
                        + ",\"status\":" + self.outcome().ordinal()
                        + ",\"data\":" + last.aboard
                        + ",\"maxData\":" + last.capacity);
    }
}
