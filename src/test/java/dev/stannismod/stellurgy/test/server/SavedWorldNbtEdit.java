package dev.stannismod.stellurgy.test.server;

import com.github.stannismod.forge.testing.server.BetweenBootsBinaryEdit;
import com.github.stannismod.forge.testing.server.ServerRoot;
import dev.stannismod.stellurgy.ship.archetype.CraftLairData;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
import java.util.function.UnaryOperator;

/** Instrument: edit a real compressed world save between boots, retaining its outer NBT format. */
public final class SavedWorldNbtEdit implements BetweenBootsBinaryEdit {
    private final String file;
    private final UnaryOperator<NBTTagCompound> edit;

    private SavedWorldNbtEdit(String file, UnaryOperator<NBTTagCompound> edit) {
        this.file = file;
        this.edit = Objects.requireNonNull(edit);
    }

    public static SavedWorldNbtEdit craftLairs(UnaryOperator<NBTTagCompound> edit) {
        return new SavedWorldNbtEdit(ServerRoot.LEVEL_NAME + "/data/" + CraftLairData.STORAGE_KEY + ".dat", edit);
    }

    @Override
    public String file() { return file; }

    @Override
    public byte[] edit(byte[] saved) throws IOException {
        NBTTagCompound root;
        try (ByteArrayInputStream input = new ByteArrayInputStream(saved)) {
            root = CompressedStreamTools.readCompressed(input);
        }
        NBTTagCompound edited = Objects.requireNonNull(edit.apply(root), "the saved NBT edit returned no root");
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            CompressedStreamTools.writeCompressed(edited, output);
            return output.toByteArray();
        }
    }
}
