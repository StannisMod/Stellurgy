package dev.stannismod.stellurgy.api.event;

import dev.stannismod.stellurgy.api.sensor.InstallationId;
import dev.stannismod.stellurgy.api.sensor.PictureContact;
import net.minecraftforge.fml.common.eventhandler.Event;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Provisional pre-release API. Posted on first acquisition and each attributed act, on the server
 * game thread. Contributions are observer knowledge, not permission to inspect a target's world.
 * Conflicting knowledge leaves the contact uncertain; credentials and damage always take precedence.
 */
public final class ContactKnowledgeEvent extends Event {
    public enum Knowledge {FRIENDLY, HOSTILE}

    public final InstallationId observer;
    public final PictureContact contact;
    private final Map<String, Knowledge> contributions = new LinkedHashMap<>();

    public ContactKnowledgeEvent(InstallationId observer, PictureContact contact) {
        this.observer = observer;
        this.contact = contact;
    }

    public void add(String source, Knowledge knowledge) {
        if (source == null || source.isEmpty() || knowledge == null) {
            throw new IllegalArgumentException("knowledge requires a source and a judgement");
        }
        if (contributions.putIfAbsent(source, knowledge) != null) {
            throw new IllegalArgumentException("knowledge source contributed twice: " + source);
        }
    }

    public Map<String, Knowledge> contributions() {
        return Collections.unmodifiableMap(contributions);
    }
}
