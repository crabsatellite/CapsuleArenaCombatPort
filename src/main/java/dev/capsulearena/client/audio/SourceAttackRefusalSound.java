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
    private record PredictedEntry(boolean empty, long gameTime) {}
    private static final Map<Integer, PredictedEntry> LAST_PREDICTED = new HashMap<>();
    private static long predictedCount, suppressedEchoCount;
    private SourceAttackRefusalSound() {}

    public static long predictedCount() { return predictedCount; }
    public static long suppressedEchoCount() { return suppressedEchoCount; }

    public static void playLocalPredicted(int unitId, boolean empty, boolean freshSample) {
        var mc = Minecraft.getInstance();
        SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        if (mc.level == null || mc.player == null || mc.player.getVehicle() == null
                || mc.player.getVehicle().getId() != unitId) return;
        PredictedEntry prev = LAST_PREDICTED.get(unitId);
        long now = mc.level.getGameTime();
        if (prev != null && prev.empty() == empty && now - prev.gameTime() < 2) return;
        playInternal(unitId, empty, freshSample);
        LAST_PREDICTED.put(unitId, new PredictedEntry(empty, now));
        predictedCount++;
    }

    public static void receive(AttackRefusalSoundPayload payload) {
        var mc = Minecraft.getInstance();
        SourceSharedSound2D.requireSourceThread(mc.isSameThread());
        if (mc.level == null || mc.player == null || mc.player.getVehicle() == null
                || mc.player.getVehicle().getId() != payload.unitId()) return;
        PredictedEntry predicted = LAST_PREDICTED.get(payload.unitId());
        if (predicted != null && predicted.empty() == payload.empty()
                && Math.abs(mc.level.getGameTime() - predicted.gameTime()) <= 8) {
            LAST_PREDICTED.remove(payload.unitId());
            suppressedEchoCount++;
            return;
        }
        playInternal(payload.unitId(), payload.empty(), payload.freshSample());
    }

    private static void playInternal(int unitId, boolean empty, boolean freshSample) {
        long[] keptPlayIds = KEPT_PLAY_IDS.computeIfAbsent(unitId, id -> new long[2]);
        int kindIndex = empty ? EMPTY_INDEX : COOLING_INDEX;
        String path = empty ? SourceAttackRefusal.emptyPath() : SourceAttackRefusal.coolingPath();
        float gain = empty ? SourceAttackRefusal.EMPTY_GAIN : SourceAttackRefusal.COOLING_GAIN;
        long previousPlayId = freshSample ? 0 : keptPlayIds[kindIndex];
        long playId = SourceAcquiredSoundInstance.playRefusal(unitId, path, gain, previousPlayId);
        if (!freshSample) keptPlayIds[kindIndex] = playId;
    }

    public static void clearScene() {
        KEPT_PLAY_IDS.clear();
        LAST_PREDICTED.clear();
    }
}
