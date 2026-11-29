package dev.capsulearena.client.audio;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.client.animation.ArenaAnimationManager;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.combat.OrdinaryContactKey;
import dev.capsulearena.combat.SourceLoadedActionBinding;
import dev.capsulearena.combat.SourceCombatEventObservation;
import dev.capsulearena.combat.SourceModelActionCatalog;
import dev.capsulearena.combat.SourceReactionJournalCursor;
import dev.capsulearena.combat.SourceReactionModelJournal.Window;
import dev.capsulearena.combat.SourceReactionRenderCapture;
import dev.capsulearena.combat.SourceReactionTimeline;
import dev.capsulearena.data.AnimationSlot;
import dev.capsulearena.data.SourceAssetNamespace;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;

/** Local victim SOUND owns the original OBS row even when an ordered packet burst
 * advances the replicated reaction past every host model frame. */
public final class SourceReactionOnsetAudio {
    private record Cue(OrdinaryContactKey contact, String action, int ordinal) {}
    private record Play(Cue cue, SourceObsSoundInstance.PreparedSoundPlay sound) {}
    private final LinkedHashMap<OrdinaryContactKey, Window> pending = new LinkedHashMap<>();
    private final LinkedHashSet<Cue> dispatched = new LinkedHashSet<>();
    private UnitEntity owner;
    private long definitions, models, animations;

    private boolean bind(UnitEntity actor) {
        long definitionGeneration = UnitRegistry.contentGeneration();
        long modelGeneration = ArenaModelManager.cacheGeneration();
        long animationGeneration = ArenaAnimationManager.cacheGeneration();
        if (owner != actor || definitions != definitionGeneration || models != modelGeneration
                || animations != animationGeneration) {
            pending.clear();
            dispatched.clear();
            owner = actor;
            definitions = definitionGeneration;
            models = modelGeneration;
            animations = animationGeneration;
        }
        return actor != null && actor.isAlive() && !actor.isSourceRespawning();
    }

    public void accept(UnitEntity actor, Window window) {
        if (window.contact() == null || window.previousFrameBits() != 0
                || window.frameBits() == 0 || !bind(actor)) return;
        if (pending.putIfAbsent(window.contact(), window) == null)
            observe(actor, window, "frame-zero-admitted", 0);
        if (pending.size() > SourceReactionJournalCursor.MAX_PENDING_WINDOWS) pending.pollFirstEntry();
    }

    public boolean claim(UnitEntity actor, SourceObsSoundInstance.SourceEvent event) {
        return event.sourceFrame() != 0 || event.ordinaryContact() == null || !bind(actor)
                || claim(new Cue(event.ordinaryContact(), event.action(), event.eventOrdinal()));
    }

    private boolean claim(Cue cue) {
        if (!dispatched.add(cue)) return false;
        if (dispatched.size() > SourceReactionJournalCursor.MAX_PENDING_WINDOWS) dispatched.removeFirst();
        return true;
    }

    public void tick(UnitEntity actor) {
        if (!bind(actor)) {
            pending.clear();
            return;
        }
        for (var iter = pending.values().iterator(); iter.hasNext();) {
            var window = iter.next();
            int current = actor.getSourceReactionSequence();
            if (current < window.presentationSequence()) continue;
            if (current == window.presentationSequence()
                    && actor.getSourceReactionStage() != SourceReactionTimeline.Stage.DONE) continue;
            iter.remove();
            try {
                playMissedOnset(actor, window);
            } catch (IllegalArgumentException | IllegalStateException unowned) {
                observe(actor, window, "owner-rejected:" + unowned.getMessage(), 0);
            }
        }
    }

    /** Play the normal authored hurt onset for a Minecraft mob's damage notification. */
    public static void playMobHit(UnitEntity actor) {
        var unit = actor.getUnitDefinition();
        if (unit == null || !ArenaModelManager.isCached(unit.getModelLocation())) return;
        var model = ArenaModelManager.getModel(unit.getModelLocation());
        if (model == null) return;
        var store = model.getObsDataStore();
        String actionName = AnimationSlot.HURT_MELEE.getId();
        var action = store.getAnimations().get(actionName);
        if (action == null || !store.hasCompleteCommonActionTable()) return;

        String ownerKey = SourceSoundResources.unitFormKey(unit.getUnitId());
        var rows = action.getEventsAtFrame(0);
        for (int ordinal = 0; ordinal < rows.size(); ordinal++) {
            var row = rows.get(ordinal);
            if (row.resolvedType() != AnimEventType.SOUND) continue;
            SourceObsSoundInstance.PreparedSoundPlay prepared;
            try {
                prepared = ObsEventProcessor.preflightPreparedSound(actor.getId(), ownerKey, store, action,
                        row.resourceSlotIndex());
            } catch (IllegalArgumentException | IllegalStateException unavailable) {
                CapsuleArena.LOGGER.debug("Cannot play authored hurt cue for {}: {}", actor.getUnitId(), unavailable.getMessage());
                continue;
            }
            var event = new SourceObsSoundInstance.SourceEvent(actor.getId(), ownerKey, "mob-hurt-obs",
                    actionName, action.getAnimationPath(), 0, ordinal, 0, 0,
                    actor.level().getGameTime(), System.nanoTime(), actor.getCombatActionSequence(),
                    actor.getHitReactionSequence(), actor.getX(), actor.getY(), actor.getZ(), null);
            SourceObsSoundInstance.playPreparedResource(prepared, event.x(), event.y(), event.z(), event);
        }
    }

    private void playMissedOnset(UnitEntity actor, Window window) {
        if (!actor.getUnitId().equals(window.unitAtAdmission())) return;
        var profile = window.profile();
        var unit = actor.getUnitDefinition();
        if (unit == null || !unit.getModelId().equals(profile.model())) {
            observe(actor, window, "model-owner-mismatch", 0);
            return;
        }
        var catalog = SourceModelActionCatalog.packagedUnitModel(profile.model());
        var binding = catalog.action(profile.action());
        var location = unit.getRuntimeResource("animation." + profile.action());
        if (binding == null || location == null || !binding.animation().equals(profile.animation())
                || binding.inclusiveFrames() != profile.frames()) {
            observe(actor, window, "binding-mismatch", 0);
            return;
        }
        var model = ArenaModelManager.getModel(unit.getModelLocation());
        var clip = ArenaAnimationManager.getClip(location);
        if (model == null || clip == null || !SourceLoadedActionBinding.verify(catalog, binding,
                model.loadedAssetIdentity(), clip.loadedAssetIdentity(), clip.getFrameCount(), models, animations)
                .matched()) {
            observe(actor, window, "loaded-asset-mismatch", 0);
            return;
        }
        var store = model.getObsDataStore();
        var action = store.getAnimations().get(profile.action());
        if (!store.hasCompleteCommonActionTable() || action == null
                || !SourceAssetNamespace.animationKey(profile.model(), action.getAnimationPath())
                        .equals(binding.animation())) {
            observe(actor, window, "authored-action-mismatch", 0);
            return;
        }
        var ownerKey = SourceSoundResources.unitFormKey(unit.getUnitId());
        var plays = new ArrayList<Play>();
        try {
            for (var row : SourceReactionRenderCapture.rows(window, action)) {
                if (row.frame() != 0 || AnimEventType.fromId(row.type()) != AnimEventType.SOUND) continue;
                var cue = new Cue(window.contact(), profile.action(), row.frameOrdinal());
                if (dispatched.contains(cue)) continue;
                int slot = (int) Float.intBitsToFloat(row.parameterBits().getFirst());
                plays.add(new Play(cue, ObsEventProcessor.preflightPreparedSound(
                        actor.getId(), ownerKey, store, action, slot)));
            }
        } catch (IllegalArgumentException | IllegalStateException unowned) {
            observe(actor, window, "sound-rejected:" + unowned.getMessage(), 0);
            return;
        }
        observe(actor, window, "missed-frame-zero", plays.size());
        var anchor = window.hostAnchor();
        double x = Double.longBitsToDouble(anchor.xBits());
        double y = Double.longBitsToDouble(anchor.yBits());
        double z = Double.longBitsToDouble(anchor.zBits());
        for (var play : plays) {
            if (!claim(play.cue())) continue;
            var event = new SourceObsSoundInstance.SourceEvent(actor.getId(), ownerKey, "victim-hurt-obs",
                    profile.action(), action.getAnimationPath(), 0, play.cue().ordinal(),
                    Float.intBitsToFloat(window.previousFrameBits()), Float.intBitsToFloat(window.frameBits()),
                    actor.level().getGameTime(), System.nanoTime(), actor.getCombatActionSequence(),
                    actor.getSourceReactionSequence() == window.presentationSequence()
                            ? actor.getHitReactionSequence() : -1, x, y, z, window.contact());
            SourceObsSoundInstance.playPreparedResource(play.sound(), x, y, z, event);
        }
    }

    private static void observe(UnitEntity actor, Window window, String disposition, int cues) {
        if (SourceCombatEventObservation.watches(actor.getUUID()))
            SourceCombatEventObservation.entity("client", "reaction-onset-audio", actor.getUUID(),
                    window.contact(), null, actor.level().getGameTime(), actor.tickCount, 0,
                    java.util.Map.of("disposition", disposition, "action", window.profile().action(),
                            "modelUpdate", window.modelUpdate(), "sequence", window.presentationSequence(), "cues", cues));
    }
}
