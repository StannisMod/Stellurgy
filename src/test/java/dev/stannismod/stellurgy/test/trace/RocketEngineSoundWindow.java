package dev.stannismod.stellurgy.test.trace;

import dev.stannismod.stellurgy.client.SoundRocketEngine;
import dev.stannismod.stellurgy.entity.EntityRocket;
import dev.stannismod.stellurgy.util.AudioRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.util.SoundCategory;

/** Owns a sound and an unspawned rocket; only the real client owns the current world. */
public final class RocketEngineSoundWindow implements TraceWindow {
    private final EntityRocket rocket;
    private final SoundRocketEngine sound;
    private final float initialVolume;
    private int updates;

    private RocketEngineSoundWindow(EntityRocket rocket) {
        this.rocket = rocket;
        sound = new SoundRocketEngine(AudioRegistry.combustionRocket, SoundCategory.NEUTRAL, rocket);
        if (sound.createAccessor(Minecraft.getMinecraft().getSoundHandler()) == null) {
            throw new IllegalStateException("The registered rocket-engine sound has no client asset");
        }
        initialVolume = sound.getVolume();
    }

    public static int openLiveAtPlayer() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null) throw new IllegalStateException("No live client world");
        EntityRocket rocket = new EntityRocket(mc.world);
        rocket.setPosition(mc.player.posX, mc.player.posY, mc.player.posZ);
        rocket.setVelocity(0D, 1D, 0D);
        return SideTrace.client().open(new RocketEngineSoundWindow(rocket));
    }

    public static int openWithoutRocket() {
        return SideTrace.client().open(new RocketEngineSoundWindow(null));
    }

    public static int killOwnedRocket(int handle) {
        SideTrace.client().window(handle, RocketEngineSoundWindow.class).rocket.setDead();
        return 1;
    }

    /** A mechanics trigger on an owned sound, not a replacement sound-manager implementation. */
    public static int sample(int handle) {
        RocketEngineSoundWindow window = SideTrace.client().window(handle, RocketEngineSoundWindow.class);
        Minecraft mc = Minecraft.getMinecraft();
        boolean hasWorld = mc.world != null;
        boolean sameWorld = window.rocket != null && window.rocket.world == mc.world;
        String failure = "";
        try {
            window.sound.update();
        } catch (RuntimeException exception) {
            failure = exception.getClass().getName();
        }
        window.updates++;
        TestTrace.recordHere("rocket_engine_sound_sample", "\"handle\":" + handle
                + ",\"updates\":" + window.updates + ",\"hasRocket\":" + (window.rocket != null)
                + ",\"dead\":" + (window.rocket != null && window.rocket.isDead)
                + ",\"hasWorld\":" + hasWorld + ",\"sameWorld\":" + sameWorld
                + ",\"initialVolume\":" + window.initialVolume + ",\"repeats\":" + window.sound.canRepeat()
                + ",\"done\":" + window.sound.isDonePlaying() + ",\"volume\":" + window.sound.getVolume()
                + ",\"failure\":\"" + failure + "\"");
        return window.updates;
    }

    public static int close(int handle) {
        SideTrace.client().close(handle, RocketEngineSoundWindow.class);
        return 1;
    }
}
