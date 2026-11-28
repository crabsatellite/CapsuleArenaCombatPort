package dev.capsulearena.client.audio;

import dev.capsulearena.combat.SourceAttackRefusal;
import dev.capsulearena.network.AttackRefusalSoundPayload;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;

/** The local player's attack refusal sounds (SourceAttackRefusal): the play ids the attack FSM
 * keeps per kind ({@code +0xBAC} empty, {@code +0xBB4} cooling), one pair per controlled unit. */
public final class SourceAttackRefusalSound {
    private static final int EMPTY_INDEX = 0;
    private static final int COOLING_INDEX = 1;
    private static final Map<Integer, long[]> KEPT_PLAY_IDS = new HashMap<>();
    private SourceAttackRefusalSound() {}

    public static void receive(AttackRefusalSoundPayload payload) {
        var mc = Minecraft.getInstance();
        SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        if (mc.level == null || mc.player == null || mc.player.getVehicle() == null
                || mc.player.getVehicle().getId() != payload.unitId()) return;
        long[] keptPlayIds = KEPT_PLAY_IDS.computeIfAbsent(payload.unitId(), unitId -> new long[2]);
        int kindIndex = payload.empty() ? EMPTY_INDEX : COOLING_INDEX;
        String path = payload.empty() ? SourceAttackRefusal.emptyPath() : SourceAttackRefusal.coolingPath();
        float gain = payload.empty() ? SourceAttackRefusal.EMPTY_GAIN : SourceAttackRefusal.COOLING_GAIN;
        // A fresh sample plays with play id 0 and keeps nothing; otherwise the kept sample restarts.
        long previousPlayId = payload.freshSample() ? 0 : keptPlayIds[kindIndex];
        long playId = SourceAcquiredSoundInstance.playRefusal(payload.unitId(), path, gain, previousPlayId);
        if (!payload.freshSample()) keptPlayIds[kindIndex] = playId;
    }

    public static void clearScene() { KEPT_PLAY_IDS.clear(); }
}
