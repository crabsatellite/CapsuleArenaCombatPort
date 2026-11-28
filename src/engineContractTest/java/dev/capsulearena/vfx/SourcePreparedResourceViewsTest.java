package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import java.nio.file.*;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.model.BakedArenaModel;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real manager/effect/baked Common API with supplied bank membership only.
 * No Minecraft/world/GL/audio launch; not constructor or full consumer parity. */
class SourcePreparedResourceViewsTest {
    private static BakedArenaModel model() throws Exception {
        var bytes=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0209.mod")));
        var parsed=dev.capsulearena.format.ZoaModParser.parse(bytes,"0209.mod");
        return new BakedArenaModel(parsed,ObsDataStore.parse(bytes,parsed.getKudizOffset()));
    }
    private record Selection(ObsAnimationData action,int local,ObsResourceTable.Resource descriptor){}
    private static Selection effect(BakedArenaModel model){
        var store=model.getObsDataStore();
        for(var action:store.getAnimations().values())for(int i=0;i<action.getResourceTable().size();i++){
            var descriptor=store.getSourceResource(action,i);
            if(descriptor.type()==ObsDataStore.RES_TYPE_EFFECT)return new Selection(action,i,descriptor);
        }
        throw new AssertionError("actual model lacks effect resource");
    }
    @SuppressWarnings("unchecked") private static Map<Integer,Map<String,Object>> banks() throws Exception{
        var field=MechVfx.class.getDeclaredField("loadedEffectTables");field.setAccessible(true);
        return (Map<Integer,Map<String,Object>>)field.get(null);
    }
    @Test void missingExactBankAndForeignActionNeverConstructFallbackEffect() throws Exception{
        var asset=model();var selected=effect(asset);int entity=2119001;
        var manager=ArenaEffectManager.getInstance();int before=manager.getEffectsForEntity(entity).size();
        var result=MechVfx.inspectPreparedObsEffect(entity,"10001",asset,asset.getObsDataStore(),selected.action(),selected.local());
        assertEquals(MechVfx.EffectLookupStatus.MISSING_BANK,result.status());assertNull(result.state());
        assertEquals(before,manager.getEffectsForEntity(entity).size());assertFalse(banks().containsKey(entity));
        var foreign=model();var foreignSelection=effect(foreign);
        assertEquals(MechVfx.EffectLookupStatus.FOREIGN_ACTION,MechVfx.inspectPreparedObsEffect(entity,"10001",asset,
                asset.getObsDataStore(),foreignSelection.action(),foreignSelection.local()).status());
        assertFalse(banks().containsKey(entity));
    }
    @Test void exactHandleReadIsStableAndRejectsMappingLifetimeAndStoreDrift() throws Exception{
        int entity=2119002;String owner="unit-form:10001";var asset=model();var selection=effect(asset);
        var manager=ArenaEffectManager.getInstance();assertFalse(banks().containsKey(entity));
        int id=manager.createEffect(ArenaEffectDef.builder().sourcePath(selection.descriptor().path()).build(),entity,Vec3.ZERO);
        var effect=manager.getEffect(id);effect.setSourceModelResourceOwned(true);effect.setSourceModelParked(true);
        Class<?> table=Class.forName("dev.capsulearena.client.MechVfx$LoadedEffectTable");
        var constructor=table.getDeclaredConstructor(BakedArenaModel.class,Map.class);constructor.setAccessible(true);
        var mappings=new HashMap<Integer,Integer>();mappings.put(selection.descriptor().index(),id);
        banks().put(entity,new HashMap<>(Map.of(owner,constructor.newInstance(asset,mappings))));
        try{
            var snapshot=effect.stateSnapshot();
            var read=MechVfx.inspectPreparedObsEffect(entity,"10001",asset,asset.getObsDataStore(),selection.action(),selection.local());
            assertEquals(MechVfx.EffectLookupStatus.EXACT_HANDLE,read.status());assertEquals(id,read.effectId());
            assertEquals(1,read.descriptorMappings());assertTrue(read.memberships().isEmpty(),"never-attached object has no child-list entry");
            for(int i=0;i<5;i++)assertEquals(read,MechVfx.inspectPreparedObsEffect(entity,"10001",asset,asset.getObsDataStore(),selection.action(),selection.local()));
            assertEquals(snapshot,effect.stateSnapshot());assertFalse(effect.isSourceInitialized());
            assertTrue(manager.isCurrentSnapshot(snapshot));
            // Supplying an impossible same-form duplicate child entry is not
            // permission to infer coherence from an otherwise exact handle.
            var entriesField=MechVfx.class.getDeclaredField("activeObsEffects");entriesField.setAccessible(true);
            var ownersField=MechVfx.class.getDeclaredField("activeObsModelOwners");ownersField.setAccessible(true);
            @SuppressWarnings("unchecked") var entries=(Map<Integer,List<Object>>)entriesField.get(null);
            @SuppressWarnings("unchecked") var owners=(Map<Integer,String>)ownersField.get(null);
            Class<?> entryClass=Class.forName("dev.capsulearena.client.MechVfx$ObsEffectEntry");
            var entryConstructor=entryClass.getDeclaredConstructor(int.class,String.class,String.class,int.class,boolean.class);entryConstructor.setAccessible(true);
            var child=entryConstructor.newInstance(id,selection.descriptor().path(),"NULL",selection.local(),false);
            assertFalse(entries.containsKey(entity));assertFalse(owners.containsKey(entity));
            entries.put(entity,new ArrayList<>(List.of(child,child)));owners.put(entity,"10001");
            try{assertEquals(MechVfx.EffectLookupStatus.INCOHERENT_MEMBERSHIP,MechVfx.inspectPreparedObsEffect(entity,"10001",asset,
                    asset.getObsDataStore(),selection.action(),selection.local()).status());assertEquals(snapshot,effect.stateSnapshot());}
            finally{entries.remove(entity);owners.remove(entity);}
            effect.setSourceModelParked(false);assertFalse(manager.isCurrentSnapshot(snapshot));effect.setSourceModelParked(true);
            var foreign=model();var foreignSelection=effect(foreign);
            assertEquals(MechVfx.EffectLookupStatus.WRONG_BANK,MechVfx.inspectPreparedObsEffect(entity,"10001",foreign,foreign.getObsDataStore(),foreignSelection.action(),foreignSelection.local()).status());
            manager.destroyEffect(id);
            assertEquals(MechVfx.EffectLookupStatus.MISSING_LIVE_EFFECT,MechVfx.inspectPreparedObsEffect(entity,"10001",asset,asset.getObsDataStore(),selection.action(),selection.local()).status());
            assertFalse(manager.isCurrentSnapshot(snapshot));assertTrue(manager.effectStateSnapshot(id).isEmpty());
        }finally{banks().remove(entity);manager.destroyEffect(id);}
        assertTrue(manager.getEffectsForEntity(entity).isEmpty());
    }
    @Test void failedFormRetirementKeepsSameAssetPairedBankAndRejectsForeignAssetCleanup() throws Exception {
        int entity=2119003;var asset=model();var foreign=model();var selected=effect(asset);
        var manager=ArenaEffectManager.getInstance();assertFalse(banks().containsKey(entity));
        int failed=manager.createEffect(ArenaEffectDef.builder().sourcePath(selected.descriptor().path()).build(),entity,Vec3.ZERO);
        int paired=manager.createEffect(ArenaEffectDef.builder().sourcePath(selected.descriptor().path()).build(),entity,Vec3.ZERO);
        Class<?> table=Class.forName("dev.capsulearena.client.MechVfx$LoadedEffectTable");
        var constructor=table.getDeclaredConstructor(BakedArenaModel.class,Map.class);constructor.setAccessible(true);
        var a=constructor.newInstance(asset,new HashMap<>(Map.of(selected.descriptor().index(),failed)));
        var b=constructor.newInstance(asset,new HashMap<>(Map.of(selected.descriptor().index(),paired)));
        banks().put(entity,new HashMap<>(Map.of("unit-form:a",a,"unit-form:b",b)));
        try {
            MechVfx.activateObsModelResources(entity,"a",asset);
            MechVfx.activateObsModelResources(entity,"b",asset);
            MechVfx.retireFailedObsModel(entity,"a",foreign);
            assertSame(a,banks().get(entity).get("unit-form:a"));assertNotNull(manager.getEffect(failed));
            MechVfx.retireFailedObsModel(entity,"a",asset);
            assertNull(manager.getEffect(failed));assertFalse(banks().get(entity).containsKey("unit-form:a"));
            assertNotNull(manager.getEffect(paired));assertSame(b,banks().get(entity).get("unit-form:b"));
            MechVfx.retireFailedObsModel(entity,"a",asset);
            assertNotNull(manager.getEffect(paired));
            MechVfx.retireFailedObsModel(entity,"b",asset);
            assertNull(manager.getEffect(paired));
        } finally { MechVfx.clearCache(entity);manager.cleanup(entity); }
        assertTrue(manager.getEffectsForEntity(entity).isEmpty());
    }
    @Test void retiringActiveFormMustNotDestroyAnotherFormsPreparedResourceAttachedToItsNode() throws Exception {
        int entity=2119004;var asset=model();var selected=effect(asset);var manager=ArenaEffectManager.getInstance();
        assertFalse(banks().containsKey(entity));
        int failed=manager.createEffect(ArenaEffectDef.builder().sourcePath(selected.descriptor().path()).build(),entity,Vec3.ZERO);
        int paired=manager.createEffect(ArenaEffectDef.builder().sourcePath(selected.descriptor().path()).build(),entity,Vec3.ZERO);
        Class<?> table=Class.forName("dev.capsulearena.client.MechVfx$LoadedEffectTable");
        var constructor=table.getDeclaredConstructor(BakedArenaModel.class,Map.class);constructor.setAccessible(true);
        var a=constructor.newInstance(asset,new HashMap<>(Map.of(selected.descriptor().index(),failed)));
        var b=constructor.newInstance(asset,new HashMap<>(Map.of(selected.descriptor().index(),paired)));
        banks().put(entity,new HashMap<>(Map.of("unit-form:a",a,"unit-form:b",b)));
        var entriesField=MechVfx.class.getDeclaredField("activeObsEffects");entriesField.setAccessible(true);
        @SuppressWarnings("unchecked") var entries=(Map<Integer,List<Object>>)entriesField.get(null);
        Class<?> child=Class.forName("dev.capsulearena.client.MechVfx$ObsEffectEntry");
        var childConstructor=child.getDeclaredConstructor(int.class,String.class,String.class,int.class,boolean.class);childConstructor.setAccessible(true);
        try {
            MechVfx.activateObsModelResources(entity,"a",asset);
            String node=asset.getAllBones().getFirst().name;
            manager.attachEffect(paired,dev.capsulearena.client.animation.AnimationBinding.sourceModelLoadedPose(asset),node,.15f,0,Vec3.ZERO,0);
            assertTrue(manager.getEffect(paired).isBoneAttached());
            entries.put(entity,new ArrayList<>(List.of(childConstructor.newInstance(paired,selected.descriptor().path(),node,selected.local(),false))));
            MechVfx.retireFailedObsModel(entity,"a",asset);
            assertNull(manager.getEffect(failed));
            assertNotNull(manager.getEffect(paired),"physical failed-model parent is not resource-table ownership");
            assertSame(b,banks().get(entity).get("unit-form:b"));
            assertFalse(manager.getEffect(paired).isBoneAttached(),"surviving resource cannot keep a failed parent");
            assertTrue(manager.getEffect(paired).isSourceModelParked());
        } finally {MechVfx.clearCache(entity);manager.cleanup(entity);}
    }
}
