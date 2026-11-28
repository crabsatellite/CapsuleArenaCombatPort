package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import java.nio.*;
import java.nio.file.*;
import java.util.*;
import com.google.gson.*;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.animation.SourceWorldLogicalClock;
import dev.capsulearena.client.audio.*;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.data.*;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Parsed real MOD/Common and unit data; supplied resource-allocation identities,
 * no Minecraft/world/GL/voice. Full live-handle preflight is a client gate. */
class SourcePreparedModelBankTest {
    private static final Path ROOT=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
    private static JsonObject json(String id)throws Exception{return JsonParser.parseString(Files.readString(ROOT.resolve("units/"+id+".json"))).getAsJsonObject();}
    @SuppressWarnings("unchecked") private static Map<String,UnitDefinition> registry()throws Exception{
        var f=UnitRegistry.class.getDeclaredField("UNITS");f.setAccessible(true);return (Map<String,UnitDefinition>)f.get(null);
    }
    private static java.lang.reflect.Field loaded()throws Exception{var f=UnitRegistry.class.getDeclaredField("loaded");f.setAccessible(true);return f;}
    private static SourcePreparedModelBank bank(UnitDefinition definition)throws Exception{
        byte[] bytes=Files.readAllBytes(ROOT.resolve("models/"+definition.getModelId()+".mod"));
        var parsed=ZoaModParser.parse(bytes,definition.getModelId()+".mod");var store=ObsDataStore.parse(bytes,parsed.getKudizOffset());
        var model=new BakedArenaModel(parsed,store);var entries=new SourceModelAppearanceBank();
        var entry=entries.resolve(definition.getUnitId(),model,model::getSourceMaterials);
        var effects=new LinkedHashMap<Integer,Integer>();var sounds=new ArrayList<SourceSoundResources.Identity>();
        for(var descriptor:store.getSourceResources().resources()){
            if(descriptor.type()==ObsDataStore.RES_TYPE_EFFECT)effects.put(descriptor.index(),descriptor.index()+1);
            else if(descriptor.isSound())sounds.add(new SourceSoundResources.Identity(descriptor.index()+1,2120001,
                    SourceSoundResources.unitFormKey(definition.getUnitId()),descriptor.index(),descriptor.path(),descriptor.global()));
        }
        var receipt=new SourceModelSoundInitialization.PreparedResources(2120001,new UUID(1,2),definition.getUnitId(),model,store,effects,sounds);
        entry.initialize(()->entry.prepareOrdinaryBank(receipt,definition),()->{});
        assertTrue(entry.initialized());assertSame(receipt,entry.ordinaryBank().resources());
        return entry.ordinaryBank();
    }
    private static AnimEventDef event(int type,int resource,float x){var bytes=ByteBuffer.allocate(AnimEventDef.STRUCT_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,resource);bytes.putInt(4,type);bytes.putFloat(8,x);return AnimEventDef.parse(bytes,0);}

    @Test void actualBanksExposeEligibilityAndValidateNativeSelfNoopAndUnresolvedShapes()throws Exception{
        var saved=new HashMap<>(registry());boolean wasLoaded=loaded().getBoolean(null);
        try{registry().clear();loaded().setBoolean(null,true);
            for(String id:List.of("10001","10002","15017")){
                var definition=UnitDefinition.fromJson(id,json(id).toString());assertNotNull(definition);registry().put(id,definition);
                var bank=bank(definition);System.out.println("PREPARED_MODEL_BANK unit="+id+" model="+definition.getModelId()+" eligible="+bank.eligible()+" rejection="+bank.rejection());
                assertEquals(bank.rejection().isEmpty(),bank.eligible());
                var action=bank.resources().store().getAnimations().values().stream().filter(a->!a.getAnimationName().equals("Global_Script")).findFirst().orElseThrow();
                assertEquals("invalid-native-self-index",bank.validateRow(action,event(6,-2,0)));
                assertEquals("child-attach-not-qualified",bank.validateRow(action,event(6,0,0)));
                assertEquals("unowned-source-action-control",bank.validateRow(action,event(18,-1,0)));
                assertEquals("other-child-handler-not-qualified",bank.validateRow(action,event(19,0,0)));
                assertEquals("unknown-self-opcode",bank.validateRow(action,event(999,-1,0)));
                for(int type:new int[]{0,4,5,14,25,26})assertEquals("",bank.validateRow(action,event(type,-1,0)));
                assertEquals("",bank.validateRow(action,event(22,-1,0)));assertEquals("",bank.validateRow(action,event(24,-1,0)));
                assertEquals("",bank.validateRow(action,event(12,-1,4)));assertEquals("",bank.validateRow(action,event(12,-1,1)));
                assertEquals("",bank.validateRow(action,event(12,-1,2)),"authoritative message, no extra client replay");
                if(bank.eligible()){
                    var world=new Object();var clock=new SourceWorldLogicalClock(world);var frame=clock.begin(world,1,1,false);
                    bank.beginPass(frame);assertEquals(1,bank.passes());assertThrows(IllegalStateException.class,()->bank.beginPass(frame));
                    var foreign=new Object();var other=new SourceWorldLogicalClock(foreign);var second=other.begin(foreign,2,1,false);
                    assertThrows(IllegalStateException.class,()->bank.beginPass(second));
                    bank.fault();var next=clock.begin(world,2,1,false);assertThrows(IllegalStateException.class,()->bank.beginPass(next));
                }
            }
        }finally{registry().clear();registry().putAll(saved);loaded().setBoolean(null,wasLoaded);}
    }
    @Test void foreignCarrierOnlyMetadataAndAnIncomingOneWayTransformCannotHideFromQualification()throws Exception{
        var saved=new HashMap<>(registry());boolean wasLoaded=loaded().getBoolean(null);
        try{registry().clear();loaded().setBoolean(null,true);
            var root=json("10001");root.remove("transformation");var timeline=root.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("1").getAsJsonObject("sourceActionTimeline");
            var foreign=new JsonObject();foreign.addProperty("animationCarrierModelId","unprepared-foreign");timeline.add("carrier-only-probe",foreign);
            var definition=UnitDefinition.fromJson("10001",root.toString());registry().put("10001",definition);
            assertEquals("foreign-action-carrier",bank(definition).rejection());
            var plain=json("10001");plain.remove("transformation");definition=UnitDefinition.fromJson("10001",plain.toString());registry().put("10001",definition);
            var source=plain.deepCopy();var transform=new JsonObject();transform.addProperty("targetUnitId","10001");source.add("transformation",transform);
            registry().put("99999998",UnitDefinition.fromJson("99999998",source.toString()));
            assertEquals("transform-target-or-carrier-bank",bank(definition).rejection());
        }finally{registry().clear();registry().putAll(saved);loaded().setBoolean(null,wasLoaded);}
    }
    @Test void sourceControlsRequireTheCompleteSerializedOrdinalVectorNotValueTupleAliases(){
        var profile=new dev.capsulearena.combat.SourceActionTiming.Profile("0209","atk01_stay1","0661",List.of(
                new dev.capsulearena.combat.SourceActionTiming.Control(3,7,15,8),
                new dev.capsulearena.combat.SourceActionTiming.Control(4,9,18,3)));
        var exact=List.of(new ObsDataStore.RawSelfControl(3,7,15,8),new ObsDataStore.RawSelfControl(4,9,18,3));
        assertTrue(SourcePreparedModelBank.matchesControlProfile(exact,profile));
        assertFalse(SourcePreparedModelBank.matchesControlProfile(List.of(new ObsDataStore.RawSelfControl(3,8,15,8),exact.get(1)),profile));
        assertFalse(SourcePreparedModelBank.matchesControlProfile(List.of(exact.getFirst(),exact.getFirst(),exact.get(1)),profile));
        assertFalse(SourcePreparedModelBank.matchesControlProfile(List.of(exact.get(1),exact.getFirst()),profile));
        assertFalse(SourcePreparedModelBank.matchesControlProfile(List.of(exact.getFirst()),profile));
    }
    @Test void faRangedCinematicProjectsItsOwnPauseClockWithoutBorrowingOrdinaryRawOwnership()throws Exception{
        var definition=UnitDefinition.fromJson("10002",json("10002").toString());
        var weapon=definition.getCombatWeapon(3);var timeline=weapon.getSourceCinematicTimeline(0);
        String token="sp_ranged_script3";var profile=weapon.getSourceActionControls().get(token);
        assertNotNull(profile);assertEquals("atk0_stay03",profile.action());assertTrue(profile.hasStopDelays());
        int index=java.util.stream.IntStream.range(0,timeline.gate().actions().size())
                .filter(i->timeline.gate().actions().get(i).token().equals(token)).findFirst().orElseThrow();
        int start=timeline.actions().stream().filter(a->a.index()==index).findFirst().orElseThrow().sourceUpdate();
        int frames=weapon.getSourceAnimationFrames().get(token);float rate=weapon.getSourceAnimationPlaybackRates().get(token);
        var plan=dev.capsulearena.combat.SourceActionTiming.resolveSampled(profile,frames,rate,true);int paused=0;
        for(int update=0;update<=plan.terminalSourceUpdate();update++){
            var clock=new dev.capsulearena.combat.SourceCinematicTimeline.ClockSnapshot(1,start+update,0);
            var sample=dev.capsulearena.client.animation.SourceCinematicActionDrawClock.sample(weapon,clock,token,
                    definition.getModelId(),profile.animation(),frames,0);
            assertNotNull(sample,"actual selected SCP action must own its pause: "+update);
            assertEquals(plan.delayedFrameAtSourceUpdates(update),sample.frame());
            assertEquals(plan.delayedRateAtSourceUpdates(update),sample.rate());if(sample.rate()==0)paused++;
        }
        assertEquals(15,paused,"literal FA frame77 STOPDELAY15 cannot be ignored or replayed as client motion");
        var clock=new dev.capsulearena.combat.SourceCinematicTimeline.ClockSnapshot(1,start+10,0);
        assertNull(dev.capsulearena.client.animation.SourceCinematicActionDrawClock.sample(weapon,clock,"sp_ranged_script2",definition.getModelId(),profile.animation(),frames,0));
        assertNull(dev.capsulearena.client.animation.SourceCinematicActionDrawClock.sample(weapon,clock,token,"foreign-model",profile.animation(),frames,0));
        assertNull(dev.capsulearena.client.animation.SourceCinematicActionDrawClock.sample(weapon,clock,token,definition.getModelId(),"other-ani",frames,0));
    }
}
