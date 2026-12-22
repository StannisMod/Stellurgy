package dev.stannismod.stellurgy.integration.jei.precisionAssembler;

import dev.stannismod.stellurgy.hyperdrive.DriveEvidenceRequirement;
import dev.stannismod.stellurgy.integration.jei.MachineRecipe;
import dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe;
import dev.stannismod.stellurgy.tile.multiblock.machine.TilePrecisionAssembler;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

public class PrecisionAssemblerWrapper extends MachineRecipe {

    private final IRecipe recipe;

    PrecisionAssemblerWrapper(IRecipe rec) {
        super(rec);
        this.recipe = rec;
    }

    /**
     * A gated recipe still appears in the recipe view — known and blocked, never unknown and
     * blank — so the view carries what the gate asks: each row of the first drive's evidence
     * requirement, beside the recipe that making it is refused without. The same predicate the
     * gate asks ({@link TilePrecisionAssembler#isHyperdriveConstructionOutput}) decides whether
     * these lines belong on this recipe at all.
     */
    @Override
    public List<String> getTooltipStrings(int mouseX, int mouseY) {
        List<String> tooltip = new ArrayList<>();
        for (ItemStack output : recipe.getOutput()) {
            if (TilePrecisionAssembler.isHyperdriveConstructionOutput(output)) {
                tooltip.addAll(DriveEvidenceRequirement.FIRST_DRIVE.requirementStatements());
                break;
            }
        }
        return tooltip;
    }
}
