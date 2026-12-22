package dev.stannismod.stellurgy.client.render;

import dev.stannismod.stellurgy.api.Constants;
import dev.stannismod.stellurgy.backwardCompat.ModelFormatException;
import dev.stannismod.stellurgy.backwardCompat.WavefrontObject;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Loads the OBJ models of tile-entity special renderers so no renderer carries its own
 * catch-and-continue loader. Holds no state: every call loads the named resource through the running
 * client's resource manager (honouring resource packs) or, before a client exists, from the
 * classpath's asset path.
 */
public final class ModelResourceLoader {

    private ModelResourceLoader() {
    }

    /**
     * The parsed model at {@code resource}. A missing, unreadable or malformed resource is reported
     * once on the mod's logger with {@code resource} and the cause and answered with an empty,
     * non-null model whose group selectors emit nothing, so neither construction nor drawing
     * dereferences null.
     */
    public static WavefrontObject load(ResourceLocation resource) {
        try {
            InputStream stream = open(resource);
            if (stream == null) {
                throw new FileNotFoundException(resource.toString());
            }
            return new WavefrontObject(resource.toString(), stream);
        } catch (ModelFormatException | IOException | RuntimeException e) {
            LogManager.getLogger(Constants.modId).error("Model resource " + resource + " failed to load; drawing no model for it", e);
            return emptyModel(resource);
        }
    }

    private static InputStream open(ResourceLocation resource) throws IOException {
        if (lwjglPresent()) {
            InputStream fromClient = ClientLookup.open(resource);
            if (fromClient != null) {
                return fromClient;
            }
        }
        return ModelResourceLoader.class.getClassLoader().getResourceAsStream(
                "assets/" + resource.getResourceDomain() + "/" + resource.getResourcePath());
    }

    private static boolean lwjglPresent() {
        try {
            Class.forName("org.lwjgl.opengl.GL11", false, ModelResourceLoader.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /**
     * Isolated in its own class so a headless JVM without LWJGL never loads, links or initialises
     * {@link Minecraft} (its client methods reference LWJGL types absent from a unit classpath).
     */
    private static final class ClientLookup {
        private static InputStream open(ResourceLocation resource) throws IOException {
            Minecraft minecraft = Minecraft.getMinecraft();
            if (minecraft != null && minecraft.getResourceManager() != null) {
                return minecraft.getResourceManager().getResource(resource).getInputStream();
            }
            return null;
        }
    }

    private static WavefrontObject emptyModel(ResourceLocation resource) {
        try {
            return new WavefrontObject(resource.toString(), new ByteArrayInputStream(new byte[0]));
        } catch (ModelFormatException e) {
            throw new IllegalStateException("empty OBJ stream failed to parse", e);
        }
    }
}
