package dev.capsulearena;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deferred registration of all custom sound events for Capsule Arena.
 */
public final class ModSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, CapsuleArena.MODID);

    public static final Map<String, DeferredHolder<SoundEvent, SoundEvent>> SOURCE_SOUNDS = registerAll();

    /** The compiled original sound ids, then every further id a content pack declares (the original
     * packs declare exactly the compiled ids, so they add none). */
    private static Map<String, DeferredHolder<SoundEvent, SoundEvent>> registerAll() {
        var sounds = new LinkedHashMap<>(GeneratedArenaSounds.registerAll(SOUNDS));
        for (String id : dev.capsulearena.content.ContentPacks.soundIds())
            if (!sounds.containsKey(id))
                sounds.put(id, SOUNDS.register(id, () -> SoundEvent.createVariableRangeEvent(
                        ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), id))));
        return Collections.unmodifiableMap(sounds);
    }

    private ModSounds() {}
}
