package dev.capsulearena.client;

import dev.capsulearena.combat.SourceUnitDestruction;
import dev.capsulearena.network.UnitDestructionPayload;
import dev.capsulearena.vfx.ArenaEffectManager;

public final class SourceUnitDestructionVfx {
    private SourceUnitDestructionVfx() { }
    private static int lastEffectId = -1;
    private static long births;
    private record Binding(int actorId,dev.capsulearena.vfx.ArenaEffect effect) { }
    private static final java.util.Map<Integer,Binding> actors = new java.util.HashMap<>();
    private static void pruneBindings() {
        var manager=ArenaEffectManager.getInstance();
        // Test-session ids may be reused. A numeric effect id alone must never
        // adopt a different effect after a reset/reload.
        actors.entrySet().removeIf(entry -> manager.getEffect(entry.getKey())!=entry.getValue().effect());
    }
    public static void receive(UnitDestructionPayload payload) {
        if (!dev.capsulearena.client.audio.SourceUnitAudio.receiveDestruction(payload)) return;
        var manager = ArenaEffectManager.getInstance();
        pruneBindings();
        var definition = manager.getOrLoadEffectDef(SourceUnitDestruction.effect(payload.mapDefeat()));
        if (definition == null) throw new IllegalStateException("missing original unit explosion");
        // Free-standing, not indexed by entity id: EntityLeaveLevel must not
        // clean it up together with the dead model or its attached weapon ZFX.
        lastEffectId = manager.createEffect(definition, payload.position());
        manager.getEffect(lastEffectId).setScale(payload.scale());
        actors.put(lastEffectId,new Binding(payload.actorId(),manager.getEffect(lastEffectId)));
        births++;
    }
    public static int lastEffectId() { return lastEffectId; }
    public static long births() { return births; }
    public static java.util.Set<Integer> cinematicEffects(java.util.Set<Integer> participants) {
        pruneBindings();
        var result=new java.util.HashSet<Integer>();
        actors.forEach((effect,binding) -> {if(participants.contains(binding.actorId()))result.add(effect);});
        return result;
    }
    /** Only mutable ownership bindings; monotonic observation counters are retained. */
    public static void resetBindings() { actors.clear(); }
}
