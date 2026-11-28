package dev.capsulearena.client.audio;

import net.minecraft.client.Minecraft;
import dev.capsulearena.ModSounds;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.combat.SourceCombatItemRegistry;
import dev.capsulearena.network.CombatItemActivationSoundPayload;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** CItem64CD30 -> C4BC00: each activation owns a fresh successful-load ID,
 * even for the same file. The global source pool preserves physical volume.
 * Like native by-filename IDs these remain loaded for the scene; they are not
 * CItem/model child voices deleted along with a temporary item presentation.
 * Scene/reload teardown is explicit; no wall-clock expiry or replay queue. */
public final class SourceCombatItemAudio {
    private record Allocation(int ownerId, String owner) { }
    private record Owner(int entityId, UUID uuid) { }
    private static final List<Allocation> ALLOCATIONS = new ArrayList<>();
    private static final Map<Owner, Integer> SEQUENCES = new HashMap<>();
    private static final Map<Long, CombatItemActivationSoundPayload> ORIGINS = new HashMap<>();
    private SourceCombatItemAudio() { }
    public static void receive(CombatItemActivationSoundPayload payload) {
        var mc = Minecraft.getInstance(); if (mc.level == null || mc.player == null) return;
        var key = new Owner(payload.ownerId(), payload.ownerUuid());
        if (payload.sequence() <= SEQUENCES.getOrDefault(key, 0)) return;
        SEQUENCES.put(key, payload.sequence());
        var profile = SourceCombatItemRegistry.get(payload.itemId());
        if (profile == null || profile.soundPath().isBlank()) return;
        var sound = ModSounds.SOURCE_SOUNDS.get(ObsEventProcessor.soundEventIdFromPath(profile.soundPath()));
        if (sound == null) return;
        String owner = "CItem-by-filename:" + payload.ownerUuid() + ":" + payload.ownerId() + ":" + payload.sequence();
        var position = payload.position();
        var source = new SourceObsSoundInstance.SourceEvent(payload.ownerId(), owner, "combat-item-activation",
                "CItem64CD30:" + payload.itemId(), "", -1, 0, -1, -1, mc.level.getGameTime(), System.nanoTime(),
                payload.sequence(), -1, position.x, position.y, position.z);
        var identity = SourceObsSoundInstance.prepareOwnedResource(payload.ownerId(), owner, 0x187, profile.soundPath());
        ORIGINS.put(identity.allocationId(), payload);
        SourceObsSoundInstance.playOwnedResource(sound.get(), position.x, position.y, position.z,
                source, 0x187, profile.soundPath(), 1000, 2000);
        ALLOCATIONS.add(new Allocation(payload.ownerId(), owner));
    }
    public static int allocationCount() { return ALLOCATIONS.size(); }
    public static CombatItemActivationSoundPayload origin(long allocationId) { return ORIGINS.get(allocationId); }
    public static void clearAll() {
        for (var allocation : ALLOCATIONS) SourceObsSoundInstance.releaseOwnedResources(allocation.ownerId(), allocation.owner());
        ALLOCATIONS.clear(); SEQUENCES.clear(); ORIGINS.clear();
    }
}
