package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceRetainedRangeClockTest {
    private static SourceRetainedRangeClock owner(String unit)throws Exception{
        var json=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+unit+".json"))).getAsJsonObject();
        return SourceRetainedRangeClock.newMcModel(unit,json.get("model").getAsString());
    }
    @Test void actualThreeThrowersConsumeOneRetainedModelClockAndPreserveItsAllocator()throws Exception{
        for(String unit:List.of("17026","17065","15040")){
            var json=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+unit+".json"))).getAsJsonObject();
            var weapon=json.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("2");
            String action=weapon.getAsJsonObject("sourceRuntimeFields").getAsJsonArray("attackActionNames").get(0).getAsString();
            float rate=weapon.getAsJsonObject("sourceRuntimeFields").get("attackSpeedRate").getAsFloat();
            var model=owner(unit);assertNotNull(model,unit);assertEquals("MC_NEW_MODEL_GENERATION",model.provenance());
            var loaded=SourceModelActionCatalog.packagedUnitModel(json.get("model").getAsString()).action(action);
            var binding=model.canonicalBinding(loaded);assertNotNull(binding,unit);assertTrue(binding.profile().hasStopDelays());
            for(int warm=0;warm<20;warm++)model.advanceModel();
            int allocated=model.snapshot().raw().nextHandle();
            for(int shot=0;shot<2;shot++){
                assertTrue(model.canAdmit(binding,2),unit);model.admit(binding,2,rate);
                int handle=model.snapshot().main().handle();assertTrue(handle>allocated,"must not reset to a fresh handle on another shot");allocated=handle;
                var cursor=model.cursor(binding,rate);assertTrue(cursor.retainedModelOwnsClock());
                var expected=SourceActionTiming.resolve(binding.profile(),binding.inclusiveFrames(),rate,true);
                var messages=new ArrayList<SourceActionTiming.Message>();
                for(int update=1;update<=expected.terminalSourceUpdate();update++){
                    assertEquals(update-1,cursor.sourceUpdate());model.advanceModel();
                    assertEquals(update-1,cursor.sourceUpdate(),"MODEL advancement cannot silently run a second action cursor");
                    var receipt=cursor.advanceSourceUpdateReceipt();messages.addAll(receipt.messages());
                    assertEquals(expected.delayedFrameAtSourceUpdates(update),receipt.frame(),.00001f,unit+":"+update);
                    assertEquals(expected.delayedRateAtSourceUpdates(update),receipt.rate(),.00001f,unit+":"+update);
                }
                assertTrue(cursor.finished());assertEquals(expected.messages(),messages,unit);
                cursor.cancel();model.adapterIdle();
            }
        }
    }
    /** No packaged unit has both a retained model and a sniper weapon, so 17026's own melee
     * stage actions stand in for a record's +0x391/+0x3F5 names. */
    @Test void theSniperInitsPlayTheirActionsAndLeaveTheDelayedShotAdmissible()throws Exception{
        var json=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+"17026.json"))).getAsJsonObject();
        var slots=json.getAsJsonObject("combat").getAsJsonObject("weaponSlots");
        var names=slots.getAsJsonObject("0").getAsJsonObject("sourceRuntimeFields").getAsJsonArray("attackActionNames");
        String scope=names.get(1).getAsString(),shot=names.get(2).getAsString();
        var catalog=SourceModelActionCatalog.packagedUnitModel(json.get("model").getAsString());
        assertNotNull(catalog.action(scope));assertNotNull(catalog.action(shot));
        var model=owner("17026");
        model.representSniperInit(scope,false);
        assertTrue(model.known());assertEquals(scope,model.snapshot().main().action());
        model.representSniperInit(shot,true);
        assertEquals(shot,model.snapshot().main().action());
        int handle=model.snapshot().main().handle();
        model.representSniperInit(shot,true);
        assertEquals(handle,model.snapshot().main().handle(),"a retained request keeps the playing action");
        model.adapterIdle();
        var delayedFields=slots.getAsJsonObject("2").getAsJsonObject("sourceRuntimeFields");
        var binding=model.canonicalBinding(catalog.action(delayedFields.getAsJsonArray("attackActionNames").get(0).getAsString()));
        assertTrue(model.known()&&model.canAdmit(binding,2),"the STOPDELAY shot stays admissible after a scope");
    }
    @Test void anOrdinaryRangeInitKeepsTheModelKnownForTheDelayedActionAfterIt()throws Exception{
        var json=JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+"15040.json"))).getAsJsonObject();
        var slots=json.getAsJsonObject("combat").getAsJsonObject("weaponSlots");
        var catalog=SourceModelActionCatalog.packagedUnitModel(json.get("model").getAsString());
        for(int command:new int[]{2,3}){
            var model=owner("15040");assertNotNull(model);
            var plainFields=slots.getAsJsonObject("1").getAsJsonObject("sourceRuntimeFields");
            var plain=model.canonicalBinding(catalog.action(plainFields.getAsJsonArray("attackActionNames").get(0).getAsString()));
            assertNotNull(plain);assertFalse(plain.profile().hasStopDelays(),"slot 1 is an ordinary undelayed action");
            model.representRangeInit(plain,command,plainFields.get("attackSpeedRate").getAsFloat());
            assertTrue(model.known(),"RangeInit's own request is represented");
            for(int i=0;i<plain.inclusiveFrames()*4+60&&(model.snapshot().overlay().handle()!=0||i<plain.inclusiveFrames()*2);i++)model.advanceModel();
            assertEquals(0,model.snapshot().overlay().handle(),"a command 3 overlay retires on its own terminal");
            model.adapterIdle();
            var delayedFields=slots.getAsJsonObject("2").getAsJsonObject("sourceRuntimeFields");
            var binding=model.canonicalBinding(catalog.action(delayedFields.getAsJsonArray("attackActionNames").get(0).getAsString()));
            float rate=delayedFields.get("attackSpeedRate").getAsFloat();
            assertTrue(model.canAdmit(binding,2),"the delayed action stays admissible after command "+command);
            model.admit(binding,2,rate);var cursor=model.cursor(binding,rate);
            var expected=SourceActionTiming.resolve(binding.profile(),binding.inclusiveFrames(),rate,true);
            for(int update=1;update<=expected.terminalSourceUpdate();update++){
                model.advanceModel();var receipt=cursor.advanceSourceUpdateReceipt();
                assertEquals(expected.delayedFrameAtSourceUpdates(update),receipt.frame(),.00001f,command+":"+update);
            }
            model.representRangeInit(plain,command,plainFields.get("attackSpeedRate").getAsFloat());
            assertFalse(model.known(),"a live selected action is not overwritten by another request");
        }
    }
    @Test void liveSwapMustRetireNaturallyAndAnUnknownWriterCannotBeReseeded()throws Exception{
        var model=owner("17026");assertNotNull(model);
        var binding=model.canonicalBinding(SourceModelActionCatalog.packagedUnitModel("2218").action("atk01_stay03"));
        model.adapterSwap();int overlay=model.snapshot().overlay().handle();assertTrue(overlay>0);
        assertFalse(model.canAdmit(binding,2),"command2 must not erase a distinct surviving overlay");
        for(int i=0;i<500&&model.snapshot().overlay().handle()!=0;i++)model.advanceModel();
        assertEquals(0,model.snapshot().overlay().handle());assertTrue(model.canAdmit(binding,2));
        // BF2980's part0 promotion inherits the still-live secondary WAIT
        // handle/frame and returns0: it must NOT fabricate another allocation.
        int allocator=model.snapshot().raw().nextHandle();assertEquals(overlay,allocator);
        assertEquals(model.snapshot().raw().primary().handle(),model.snapshot().raw().secondary().handle());
        model.invalidate("unrepresented foreign model writer");model.adapterIdle();
        assertFalse(model.canAdmit(binding,2));assertEquals(allocator,model.snapshot().raw().nextHandle());
    }
}
