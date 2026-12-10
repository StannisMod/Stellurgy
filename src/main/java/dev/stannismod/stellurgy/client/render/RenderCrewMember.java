package dev.stannismod.stellurgy.client.render;

import dev.stannismod.stellurgy.entity.EntityCrewMember;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.entity.RenderBiped;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.layers.LayerBipedArmor;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.util.ResourceLocation;

/** Player-shaped physical crew, including equipment and the UUID-selected vanilla skin form. */
public class RenderCrewMember extends RenderBiped<EntityCrewMember> {
    private final ModelPlayer wide = new ModelPlayer(0, false);
    private final ModelPlayer slim = new ModelPlayer(0, true);

    public RenderCrewMember(RenderManager manager) {
        super(manager, new ModelPlayer(0, false), 0.5F);
        addLayer(new LayerBipedArmor(this));
    }

    @Override
    public void doRender(EntityCrewMember crew, double x, double y, double z, float yaw, float partialTicks) {
        mainModel = "slim".equals(DefaultPlayerSkin.getSkinType(crew.getUniqueID())) ? slim : wide;
        super.doRender(crew, x, y, z, yaw, partialTicks);
    }

    @Override
    protected ResourceLocation getEntityTexture(EntityCrewMember crew) {
        return DefaultPlayerSkin.getDefaultSkin(crew.getUniqueID());
    }
}
