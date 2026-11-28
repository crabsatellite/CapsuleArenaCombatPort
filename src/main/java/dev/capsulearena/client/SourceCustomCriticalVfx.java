package dev.capsulearena.client;

import dev.capsulearena.combat.SourceCustomCritical;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.CustomCriticalEffectPayload;
import dev.capsulearena.vfx.ArenaEffectManager;
import net.minecraft.client.Minecraft;

/** The custom-critical effect at the victim's word anchor (0x670420), scale 0.8, its x and y moved by two
 * 0x4088B0 offsets (source x is Minecraft -x). The attacker's pilot uses the attacker's offsets
 * (0x694367..0x694479); any other viewer draws its own from its rand, y then x, as the peer
 * message 0x2763 handler does (0x4C2B20 -> unit message 0x70, 0x688DE0..0x688F07). */
public final class SourceCustomCriticalVfx {
    private SourceCustomCriticalVfx() { }
    private static int lastEffectId = -1;
    private static long births;

    public static void receive(CustomCriticalEffectPayload payload) {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(payload.victimId()) instanceof UnitEntity victim)) return;
        var anchor = MechVfx.sourceHitWordWorldPosition(victim);
        if (anchor == null) return;
        var player = Minecraft.getInstance().player;
        float offsetX = payload.sourceOffsetX(), offsetY = payload.sourceOffsetY();
        if (player != null && !(player.getVehicle() instanceof UnitEntity ridden && ridden.getId() == payload.attackerId())) {
            var consumer = dev.capsulearena.combat.SourceCrtRandomStreams.Consumer.CUSTOM_CRITICAL_VIEWER_EFFECT_OFFSET;
            offsetY = SourceCustomCritical.effectOffsetY(
                    dev.capsulearena.combat.SourceCrtRandomStreams.next(player.getUUID(), consumer).roll().rawValue());
            offsetX = SourceCustomCritical.effectOffsetX(
                    dev.capsulearena.combat.SourceCrtRandomStreams.next(player.getUUID(), consumer).roll().rawValue());
        }
        var manager = ArenaEffectManager.getInstance();
        var definition = manager.getOrLoadEffectDef(SourceCustomCritical.effect());
        if (definition == null) throw new IllegalStateException("missing original critical effect");
        lastEffectId = manager.createEffect(definition,
                anchor.add(-offsetX / 40.0, offsetY / 40.0, 0));
        manager.getEffect(lastEffectId).setScale(SourceCustomCritical.EFFECT_SCALE);
        births++;
    }

    public static int lastEffectId() { return lastEffectId; }
    public static long births() { return births; }
}
