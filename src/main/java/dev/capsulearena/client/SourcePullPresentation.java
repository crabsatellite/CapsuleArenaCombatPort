package dev.capsulearena.client;

import dev.capsulearena.client.audio.SourceAcquiredSoundInstance;
import dev.capsulearena.combat.SourceStatusPull;
import dev.capsulearena.combat.SourceStatusPullTable;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.vfx.ArenaEffectManager;
import net.minecraft.world.phys.Vec3;

/** Start of a {@link SourceStatusPull} drag, on every client that sees the unit enter it: the
 * table's start effect at the unit position, facing the drag with up = (0,1,0) at scale 1,
 * and its start sound. */
public final class SourcePullPresentation {
    private SourcePullPresentation() {}

    public static void start(UnitEntity victim) {
        if (!victim.level().isClientSide) return;
        var presentation = SourceStatusPullTable.get();
        Vec3 direction = victim.level().getEntity(victim.getSourcePullAttackerId()) instanceof UnitEntity attacker
                ? SourceStatusPull.direction(attacker.position(), victim.position()) : Vec3.ZERO;
        var manager = ArenaEffectManager.getInstance();
        var definition = presentation.startEffect().isBlank() ? null : manager.getOrLoadEffectDef(presentation.startEffect());
        if (definition != null && direction.lengthSqr() > 0) {
            int id = manager.createEffect(definition, victim.position());
            var effect = manager.getEffect(id);
            if (effect != null) {
                Vec3 up = new Vec3(0, 1, 0);
                Vec3 right = new Vec3(direction.z, 0, -direction.x);
                right = right.lengthSqr() > 1.0e-12 ? right.normalize() : new Vec3(1, 0, 0);
                effect.setWorldBasis(right, up, direction);
            }
        }
        if (!presentation.startSound().isBlank())
            SourceAcquiredSoundInstance.playCue(victim.getId(), "source-superboost-init-2D", presentation.startSound());
    }
}
