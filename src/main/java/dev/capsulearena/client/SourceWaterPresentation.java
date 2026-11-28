package dev.capsulearena.client;

import dev.capsulearena.ModSounds;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.combat.SourceProjectileOrientation;
import dev.capsulearena.combat.SourceRangedAimRuntime;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceEnvironmentState.WaterEvent;
import dev.capsulearena.movement.SourceUnitEnvironment;
import dev.capsulearena.vfx.ArenaEffectManager;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The splashes and sound of entering and leaving water, on every client. Entering uses the new
 * water state and leaving the stored one; each splash sits at the unit's X/Z and that water's
 * surface with a fixed orientation (forward (0,0,1), up (0,1,0)), scaled by the unit's splash
 * scale. Deep water also plays its sound once at the unit's position, replacing the unit's
 * previous one. Shallow/deep changes and a hovering unit on the surface play nothing.
 */
public final class SourceWaterPresentation {
    /** The unit's sound handle slot the deep-water sound occupies. */
    private static final int SOUND_SLOT = 0xD90;
    /** Test observation: what each unit presented, in order. */
    public record Played(int unitId, WaterEvent event, String splash, Vec3 at, Vec3 size, boolean sound) {}
    private static final java.util.List<Played> PLAYED = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static java.util.List<Played> played() {
        return java.util.List.copyOf(PLAYED);
    }

    public static void clearObservations() {
        PLAYED.clear();
    }

    private SourceWaterPresentation() {}

    public static void play(UnitEntity unit, WaterEvent event, @Nullable SourceUnitEnvironment.Profile profile,
                            SourceUnitEnvironment.Water water) {
        if (profile == null || event == WaterEvent.NONE) return;
        float scale = profile.splashScaleRaw();
        Vec3 at = new Vec3(unit.getX(), unit.getSourceEnvironment().surfaceY(), unit.getZ());
        boolean deep = event == WaterEvent.ENTER_DEEP || event == WaterEvent.LEAVE_DEEP;
        Vec3 size;
        if (!deep) size = new Vec3(scale, scale, scale);
        else if (event == WaterEvent.ENTER_DEEP) {
            double deepScale = scale * water.deepSplashScale();
            size = new Vec3(deepScale, deepScale, deepScale);
        } else {
            double stored = (float) (scale * water.deepSplashScale());
            size = new Vec3(stored * water.deepLeaveSplashScale(), stored * water.deepLeaveSplashScale(),
                    scale * water.deepSplashScale());
        }
        splash(deep ? water.deepSplash() : water.shallowSplash(), at, size);
        if (deep) sound(unit, water, at);
        if (Boolean.getBoolean("capsulearena.tests.enabled"))
            PLAYED.add(new Played(unit.getId(), event, deep ? water.deepSplash() : water.shallowSplash(), at, size, deep));
    }

    private static void splash(String path, Vec3 at, Vec3 size) {
        if (path.isBlank()) return;
        var manager = ArenaEffectManager.getInstance();
        var definition = manager.getOrLoadEffectDef(path);
        if (definition == null) return;
        var effect = manager.getEffect(manager.createEffect(definition, at));
        if (effect == null) return;
        effect.setSourceAttachmentTransform(Vec3.ZERO, Vec3.ZERO, size);
        var basis = SourceProjectileOrientation.freeEffectBasis(new SourceRangedAimRuntime.Vec3(0, 0, 1),
                new SourceRangedAimRuntime.Vec3(0, 1, 0));
        effect.setWorldBasis(vector(basis[0]), vector(basis[1]), vector(basis[2]));
        effect.initializeSourceControllerIfNeeded();
    }

    private static Vec3 vector(SourceRangedAimRuntime.Vec3 value) {
        return new Vec3(value.x(), value.y(), value.z());
    }

    private static void sound(UnitEntity unit, SourceUnitEnvironment.Water water, Vec3 at) {
        if (water.deepSound().isBlank()) return;
        var registered = ModSounds.SOURCE_SOUNDS.get(ObsEventProcessor.soundEventIdFromPath(water.deepSound()));
        var level = Minecraft.getInstance().level;
        if (registered == null || level == null) return;
        String owner = "unit-water:" + unit.getUUID();
        SourceObsSoundInstance.releaseOwnedResources(unit.getId(), owner);
        SourceObsSoundInstance.prepareOwnedResource(unit.getId(), owner, SOUND_SLOT, water.deepSound());
        var source = new SourceObsSoundInstance.SourceEvent(unit.getId(), owner, "water-transition", "deep-water", "",
                -1, 0, -1, -1, level.getGameTime(), System.nanoTime(), 0, -1, at.x, at.y, at.z, null);
        SourceObsSoundInstance.playOwnedResource(registered.get(), at.x, at.y, at.z, source, SOUND_SLOT,
                water.deepSound(), (float) water.soundMinimumRange(), (float) water.soundMaximumRange());
    }
}
