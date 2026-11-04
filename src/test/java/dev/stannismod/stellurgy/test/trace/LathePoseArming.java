package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.libvulpes.interfaces.IRecipe;
import dev.stannismod.stellurgy.libvulpes.recipe.RecipesMachine;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import dev.stannismod.stellurgy.tile.multiblock.machine.TileLathe;
import net.minecraft.item.ItemStack;
import java.util.ArrayList;
import java.util.List;

/** One client-owned progress snapshot, applied for one real lathe render and restored before it returns. */
public final class LathePoseArming implements TraceWindow {
    private final int dimension, x, y, z, elapsedWorkTicks, totalWorkTicks;
    private final List<ItemStack> recipeOutputs;
    private boolean pending = true;
    private int handle;
    private int oldElapsed, oldTotal;
    private List<ItemStack> oldOutputs;
    private float toolZModelBlocks = Float.NaN, shaftDegrees = Float.NaN, rodDegrees = Float.NaN;
    private int rotations;

    private LathePoseArming(int dimension, int x, int y, int z, int elapsedWorkTicks, int totalWorkTicks) {
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.elapsedWorkTicks = elapsedWorkTicks;
        this.totalWorkTicks = totalWorkTicks;
        this.recipeOutputs = outputOfAnExistingRecipe();
    }

    public static int open(int dimension, int x, int y, int z, int elapsedWorkTicks, int totalWorkTicks) {
        if (totalWorkTicks <= 0) {
            throw new IllegalArgumentException("a running render snapshot needs a positive duration");
        }
        LathePoseArming request = new LathePoseArming(dimension, x, y, z, elapsedWorkTicks, totalWorkTicks);
        request.handle = SideTrace.client().open(request);
        return request.handle;
    }

    public static int close(int handle) {
        return SideTrace.client().close(handle, LathePoseArming.class).pending ? 0 : 1;
    }

    private static List<ItemStack> outputOfAnExistingRecipe() {
        List<IRecipe> recipes = RecipesMachine.getInstance().getRecipes(TileLathe.class);
        if (recipes != null) {
            for (IRecipe recipe : recipes) {
                List<ItemStack> found = recipe.getOutput();
                if (found != null && !found.isEmpty() && !found.get(0).isEmpty()) {
                    List<ItemStack> copy = new ArrayList<>();
                    for (ItemStack stack : found) copy.add(stack.copy());
                    return copy;
                }
            }
        }
        throw new IllegalStateException("the lathe fixture needs an actual registered item-output recipe");
    }

    /** Applies only at the renderer's entry, before the subject reads its progress fields. */
    public static LathePoseArming take(TileMultiblockMachine tile) {
        for (LathePoseArming request : SideTrace.client().windows(LathePoseArming.class)) {
            if (request.pending && tile.getWorld().provider.getDimension() == request.dimension
                    && tile.getPos().getX() == request.x && tile.getPos().getY() == request.y && tile.getPos().getZ() == request.z) {
                request.pending = false;
                request.oldElapsed = tile.getProgress(0);
                request.oldTotal = tile.getTotalProgress(0);
                request.oldOutputs = tile.getOutputs();
                tile.setOutputs(request.recipeOutputs);
                tile.setTotalProgress(0, request.totalWorkTicks);
                tile.setProgress(0, request.elapsedWorkTicks);
                return request;
            }
        }
        return null;
    }

    public void translation(float x, float y, float z) {
        if (x == 0F && y == 0F) toolZModelBlocks = z;
    }

    public void rotation(float degrees, float x, float y, float z) {
        if (x == 0F && y == 0F && z == 1F) {
            if (rotations == 0) shaftDegrees = degrees;
            if (rotations == 1) rodDegrees = degrees;
            rotations++;
        }
    }

    public void finish(TileMultiblockMachine tile) {
        try {
            TestTrace.recordHere("lathe_pose", "\"handle\":" + handle + ",\"dim\":" + dimension
                    + ",\"x\":" + x + ",\"y\":" + y + ",\"z\":" + z
                    + ",\"elapsedWorkTicks\":" + tile.getProgress(0) + ",\"totalWorkTicks\":" + tile.getTotalProgress(0)
                    + ",\"complete\":" + tile.isComplete() + ",\"canRender\":" + tile.canRender()
                    + ",\"toolZModelBlocks\":" + numberOrNull(toolZModelBlocks)
                    + ",\"shaftDegrees\":" + numberOrNull(shaftDegrees) + ",\"rodDegrees\":" + numberOrNull(rodDegrees));
        } finally {
            tile.setProgress(0, oldElapsed);
            tile.setTotalProgress(0, oldTotal);
            tile.setOutputs(oldOutputs);
        }
    }

    private static String numberOrNull(float value) {
        return Float.isNaN(value) ? "null" : Float.toString(value);
    }
}
