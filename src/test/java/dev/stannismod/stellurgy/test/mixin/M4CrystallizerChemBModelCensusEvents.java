package dev.stannismod.stellurgy.test.mixin;

import com.google.gson.JsonObject;
import dev.stannismod.stellurgy.backwardCompat.GroupObject;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererChemicalReactor;
import dev.stannismod.stellurgy.client.render.multiblocks.RendererCrystallizer;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiBlock;
import dev.stannismod.stellurgy.libvulpes.tile.multiblock.TileMultiblockMachine;
import dev.stannismod.stellurgy.test.trace.TestTrace;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Read-only observation of chemical reactor and crystalliser TESR calls: counts model part
 * submissions alongside the readiness snapshot, forwards and records the Y scale of the
 * liquid draw transform, and publishes the live model group census on every render return
 * (including early readiness-guard returns).
 */
@Mixin(value = {RendererChemicalReactor.class, RendererCrystallizer.class}, priority = 1001)
public abstract class M4CrystallizerChemBModelCensusEvents {

    @Shadow(remap = false)
    private WavefrontObject model;

    @Unique
    private int m4chemB$submissions;

    @Unique
    private boolean m4chemB$scaleYSeen;

    @Unique
    private double m4chemB$scaleY;

    @Unique
    private boolean m4chemB$sawCanRender;

    @Inject(method = "render", at = @At("HEAD"), require = 1)
    private void stellurgyTest$censusBegin(TileEntity tile, double x, double y, double z,
                                           float partial, int destroyStage, float alpha, CallbackInfo ci) {
        m4chemB$submissions = 0;
        m4chemB$scaleYSeen = false;
        m4chemB$scaleY = -1.0D;
        m4chemB$sawCanRender = ((TileMultiBlock) tile).canRender();
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/backwardCompat/WavefrontObject;renderOnly([Ljava/lang/String;)V"),
            require = 0)
    private void stellurgyTest$countRenderOnly(CallbackInfo ci) {
        m4chemB$submissions++;
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/stannismod/stellurgy/backwardCompat/WavefrontObject;renderPart(Ljava/lang/String;)V"),
            require = 0)
    private void stellurgyTest$countRenderPart(CallbackInfo ci) {
        m4chemB$submissions++;
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/opengl/GL11;glScaled(DDD)V"), require = 0)
    private void stellurgyTest$observeLiquidScale(double sx, double sy, double sz) {
        m4chemB$scaleYSeen = true;
        m4chemB$scaleY = sy;
        GL11.glScaled(sx, sy, sz);
    }

    @Inject(method = "render", at = @At("RETURN"), require = 1)
    private void stellurgyTest$censusEnd(TileEntity tile, double x, double y, double z,
                                         float partial, int destroyStage, float alpha, CallbackInfo ci) {
        JsonObject payload = new JsonObject();
        payload.addProperty("x", tile.getPos().getX());
        payload.addProperty("y", tile.getPos().getY());
        payload.addProperty("z", tile.getPos().getZ());
        payload.addProperty("sawCanRender", m4chemB$sawCanRender);
        payload.addProperty("submissions", m4chemB$submissions);
        payload.addProperty("scaleYSeen", m4chemB$scaleYSeen);
        payload.addProperty("scaleY", m4chemB$scaleY);

        TileMultiBlock blockTile = (TileMultiBlock) tile;
        payload.addProperty("complete", blockTile.isComplete());

        int groupCount = model == null ? 0 : model.groupObjects.size();
        int hullFaces = 0;
        int liquidFaces = 0;
        int untextured = 0;
        boolean hullPresent = false;
        boolean liquidPresent = false;
        boolean hullTextured = false;
        boolean liquidTextured = false;
        if (model != null) {
            for (GroupObject group : model.groupObjects) {
                boolean textured = group.drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL;
                if (!textured) {
                    untextured++;
                }
                if ("Hull".equals(group.name)) {
                    hullPresent = true;
                    hullFaces = group.faces.size();
                    hullTextured = textured;
                }
                if ("Liquid".equals(group.name)) {
                    liquidPresent = true;
                    liquidFaces = group.faces.size();
                    liquidTextured = textured;
                }
            }
        }
        payload.addProperty("groupCount", groupCount);
        payload.addProperty("hullPresent", hullPresent);
        payload.addProperty("liquidPresent", liquidPresent);
        payload.addProperty("hullFaces", hullFaces);
        payload.addProperty("liquidFaces", liquidFaces);
        payload.addProperty("hullTextured", hullTextured);
        payload.addProperty("liquidTextured", liquidTextured);
        payload.addProperty("untextured", untextured);

        if (tile instanceof TileMultiblockMachine) {
            TileMultiblockMachine machine = (TileMultiblockMachine) tile;
            payload.addProperty("clientRunning", machine.isRunning());
            payload.addProperty("progress", machine.getProgress(0));
            payload.addProperty("totalProgress", machine.getTotalProgress(0));
            payload.addProperty("outputsNonEmpty",
                    machine.getOutputs() != null && !machine.getOutputs().isEmpty());
        }

        TestTrace.instrumentHere("m4_chem_b_census_events");
        String text = payload.toString();
        TestTrace.recordHere("m4_chem_b_census", text.substring(1, text.length() - 1));
    }
}
