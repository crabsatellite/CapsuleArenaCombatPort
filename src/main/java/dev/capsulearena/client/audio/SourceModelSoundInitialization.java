package dev.capsulearena.client.audio;

import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.combat.SourceWeaponBank;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;

import java.util.ArrayList;
import java.util.List;

/** Ordered native active/alternate sound and CEffect resource construction.
 * Child-model live instances and full shared CRT/Global first-pose order remain
 * OPEN; loading these tables is not a whole-model initialization claim. */
public final class SourceModelSoundInitialization {
    private SourceModelSoundInitialization() { }
    public static List<SourceSoundResources.Identity> prepare(UnitEntity unit) {
        var definition = unit.getUnitDefinition(); if (definition == null) return List.of();
        dev.capsulearena.client.renderer.UnitMeshRenderer.prepareModelAssetEpoch(unit);
        var result = new ArrayList<SourceSoundResources.Identity>();
        Throwable failure=null;
        try {
            load(unit, definition.getUnitId(), result);
            var bank = SourceWeaponBank.definition(definition.getUnitId());
            if (bank != null && !bank.alternateFormId().isBlank() && !bank.alternateFormId().equals(definition.getUnitId()))
                load(unit, bank.alternateFormId(), result);
            return List.copyOf(result);
        } catch (RuntimeException | Error error) { failure=error; throw error; }
        finally {
            // Alternate Global failure cannot strand a valid active model in
            // the parked bank. Never reactivate a failed/not-ready generation.
            try { dev.capsulearena.client.renderer.UnitMeshRenderer.restoreReadySourceFormModel(unit,definition.getUnitId()); }
            catch (RuntimeException | Error restore) { if(failure==null)throw restore; if(restore!=failure)failure.addSuppressed(restore); }
        }
    }
    private static void load(UnitEntity unit, String form, List<SourceSoundResources.Identity> result) {
        var definition = UnitRegistry.getUnit(form);
        if (definition == null) throw new IllegalStateException("missing declared form for model sound initialization: " + form);
        var model = ArenaModelManager.getModel(definition.getModelLocation());
        if (model == null) throw new IllegalStateException("missing source model for sound initialization: " + form);
        dev.capsulearena.client.renderer.UnitMeshRenderer.initializeSourceFormModel(unit, definition, model);
        result.addAll(SourceObsSoundInstance.loadedModelSoundTable(unit.getId(), SourceSoundResources.unitFormKey(form), model.getObsDataStore()));
    }
    /** Invoked inside the exact form entry's LOADING transaction, not before
     * its lifetime exists. Allocation order remains the literal Common vector. */
    public record PreparedResources(int actorId,java.util.UUID actorUuid,String form,
            dev.capsulearena.client.model.BakedArenaModel model,dev.capsulearena.animation.obs.ObsDataStore store,
            java.util.Map<Integer,Integer> effects,List<SourceSoundResources.Identity> sounds) {
        public PreparedResources {effects=java.util.Map.copyOf(effects);sounds=List.copyOf(sounds);}
    }
    public static PreparedResources prepareResources(UnitEntity unit, String form, dev.capsulearena.client.model.BakedArenaModel model) {
        String owner = SourceSoundResources.unitFormKey(form);
        var store = model.getObsDataStore();
        var effects=new java.util.LinkedHashMap<Integer,Integer>();var sounds=new ArrayList<SourceSoundResources.Identity>();
        // Interleave CEffect construction with sound descriptor allocation in
        // the common source vector, not a later ATTACH-selected subset.
        for (var resource : store.getSourceResources().resources()) {
            if (resource.type() == dev.capsulearena.animation.obs.ObsDataStore.RES_TYPE_EFFECT)
                effects.put(resource.index(),dev.capsulearena.client.MechVfx.prepareObsEffectResource(unit, owner, model, resource));
            else if (resource.isSound()) sounds.add(SourceObsSoundInstance.prepareModelSoundDescriptor(unit.getId(), owner, store, resource));
        }
        if (effects.isEmpty()) dev.capsulearena.client.MechVfx.ensureObsEffectTable(unit, owner, model);
        return new PreparedResources(unit.getId(),unit.getUUID(),form,model,store,effects,sounds);
    }
}
