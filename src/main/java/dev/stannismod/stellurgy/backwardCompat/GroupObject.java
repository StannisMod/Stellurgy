package dev.stannismod.stellurgy.backwardCompat;

import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.ArrayList;

public class GroupObject {
    public String name;
    public ArrayList<Face> faces = new ArrayList<>();
    public int glDrawingMode;
    public VertexFormat drawMode;

    public GroupObject() {
        this("");
    }

    public GroupObject(String name) {
        this(name, -1);
    }

    public GroupObject(String name, int glDrawingMode) {
        this.name = name;
        this.glDrawingMode = glDrawingMode;
        // Default until the parser finalizes it from this group's faces; never null for a fresh group.
        this.drawMode = DefaultVertexFormats.POSITION_NORMAL;
    }

    @SideOnly(Side.CLIENT)
    public void render() {
        // A group that never received a face keeps glDrawingMode -1; never begin with it or a null format.
        if (faces.size() > 0 && glDrawingMode != -1 && drawMode != null) {
            BufferBuilder buffer = Tessellator.getInstance().getBuffer();
            buffer.begin(glDrawingMode, drawMode);
            render(buffer);
            Tessellator.getInstance().draw();
        }
    }

    @SideOnly(Side.CLIENT)
    public void render(BufferBuilder tessellator) {
        if (faces.size() > 0) {
            for (Face face : faces) {
                face.addFaceForRender(tessellator);
            }
        }
    }
}