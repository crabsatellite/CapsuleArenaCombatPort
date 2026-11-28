package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class SourceFormDeploymentTest {
    private record ReachableForm(String unitId, boolean alternateBank) {
        String branchKey() { return unitId + "#" + (alternateBank ? 1 : 0); }
    }

    @Test void all220AlternateOnlyItemsHaveOneExactReciprocalLiveBankRoute(){
        assertEquals(220,SourceFormDeployment.alternateOrigins().size());
        assertEquals("12027",SourceFormDeployment.alternateOrigins().get("12028"));
        for(var pair:SourceFormDeployment.alternateOrigins().entrySet()){
            String selected=pair.getKey(),origin=pair.getValue();
            assertNull(SourceTransformActionTimeline.get(selected,false));
            var forward=SourceTransformActionTimeline.get(origin,false);var reverse=SourceTransformActionTimeline.get(selected,true);
            assertEquals(selected,forward.target());assertEquals(origin,reverse.target());
            assertEquals(forward.carrier(),reverse.carrier());assertEquals(forward.model(),reverse.model());
            assertEquals(origin,SourceFormDeployment.constructorForm(selected));assertTrue(SourceFormDeployment.alternateAtDeployment(selected));
            assertEquals(origin,SourceFormDeployment.constructorForm(origin));assertFalse(SourceFormDeployment.alternateAtDeployment(origin));
        }
    }
    @Test void representativeFormSelectionPreservesItsBodyNotAnUnrelatedUnit(){
        assertEquals("10021",SourceFormDeployment.constructorForm("10043"));
        assertEquals("10082",SourceFormDeployment.constructorForm("10083"));
        assertEquals("17017",SourceFormDeployment.constructorForm("17018"));
        for(String unit:new String[]{"10001","24795","11126","11127"}){
            assertEquals(unit,SourceFormDeployment.constructorForm(unit));assertFalse(SourceFormDeployment.alternateAtDeployment(unit));
        }
    }

    @Test void allPublicItemsHaveAResolvedOrdinaryRReachabilityGraph() throws Exception {
        assertGraphMatchesPublicDeploymentAndCommitSemantics();

        JsonObject catalog=resource(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/world-catalog.json"));
        var entries=catalog.getAsJsonArray("entries");
        assertEquals(1111,catalog.get("entryCount").getAsInt());
        assertEquals(1111,entries.size());
        assertEquals(1111,dev.capsulearena.data.SourceUnitCount.declared());

        var queued=new ArrayDeque<ReachableForm>();
        var reachable=new LinkedHashSet<ReachableForm>();
        for(var element:entries){
            String selected=element.getAsJsonObject().get("unitId").getAsString();
            assertNotNull(SourceWeaponBank.definition(selected),"public item has no weapon bank "+selected);
            String constructor=SourceFormDeployment.constructorForm(selected);
            boolean alternate=SourceFormDeployment.alternateAtDeployment(selected);
            if(alternate){
                assertNotEquals(selected,constructor);
                assertEquals(selected,SourceWeaponBank.definition(constructor).alternateFormId());
                assertEquals(constructor,SourceWeaponBank.definition(selected).alternateFormId());
            }else assertEquals(selected,constructor);
            var deployed=new ReachableForm(selected,alternate);
            if(reachable.add(deployed))queued.add(deployed);
        }

        // Retain only graph targets, not1111 complete combat/animation JSON
        // trees. The full domain still executes under the normal test heap.
        var unitTargets=new HashMap<String,String>();
        var traversedBranches=new HashSet<String>();
        var missingBranches=new ArrayList<String>();
        while(!queued.isEmpty()){
            var state=queued.remove();
            String target=unitTargets.computeIfAbsent(state.unitId(),id->{
                JsonObject unit=unitResource(id);
                return unit.has("transformation")?unit.getAsJsonObject("transformation").get("targetUnitId").getAsString():"";
            });
            if(target.isEmpty())continue;
            var profile=SourceTransformActionTimeline.get(state.unitId(),state.alternateBank());
            if(profile==null){
                missingBranches.add(state.branchKey()+"->"+target);
                continue;
            }
            assertEquals(state.unitId(),profile.source());
            assertEquals(state.alternateBank()?1:0,profile.bank());
            assertEquals(target,profile.target());
            assertEquals(state.alternateBank()?state.unitId():target,profile.carrier());
            assertEquals(!state.alternateBank(),profile.commitBeforeAnimation());
            assertNotNull(SourceWeaponBank.definition(target),
                    "resolved R target has no persistent weapon bank "+target);
            traversedBranches.add(state.branchKey());
            var committed=new ReachableForm(target,!state.alternateBank());
            if(reachable.add(committed))queued.add(committed);
        }

        assertTrue(missingBranches.isEmpty(),"reachable ordinary R branch lacks an exact profile: "+missingBranches);
        assertEquals(1215,reachable.size());
        assertEquals(622,traversedBranches.size());
        var resolvedButUnreachable=new HashSet<>(SourceTransformActionTimeline.profiles().keySet());
        resolvedButUnreachable.removeAll(traversedBranches);
        assertEquals(Set.of("11063#1","20004#1"),resolvedButUnreachable);
    }
    @Test void bothSelectionServicesUseTheFreshSelectedFormAdapterBeforeWorldAdmission() throws Exception {
        for(String name:new String[]{"WorldMechService","CreativeHangarService"}){
            String source=Files.readString(Path.of("src/main/java/dev/capsulearena/battle/"+name+".java"));
            assertFalse(source.contains(".setUnitId("),"public service must not reset selected alternate to bank0: "+name);
            assertOrdered(source,"ModEntities.UNIT_ENTITY.get().create(level)",".initializeDeployedForm(Integer.toString(request.unitId()))","level.addFreshEntity(");
        }
    }

    private static JsonObject unitResource(String unitId) {
        return resource(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+unitId+".json");
    }

    private static JsonObject resource(String path) {
        try(var stream=SourceFormDeploymentTest.class.getClassLoader().getResourceAsStream(path)){
            assertNotNull(stream,"missing test resource "+path);
            return JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
        }catch(Exception error){
            throw new IllegalStateException("cannot load test resource "+path,error);
        }
    }

    private static void assertGraphMatchesPublicDeploymentAndCommitSemantics() throws Exception {
        String items=Files.readString(Path.of("src/main/java/dev/capsulearena/ModItems.java"));
        assertOrdered(items,
                "(\"/assets/\"+ContentIdentity.namespace()+\"/\"+ContentIdentity.root()+\"/world-catalog.json\")",
                "SourceRoomUnitBanks.roomOnlyUnitIds()",
                "if (roomOnly.contains(unitId)) throw new IllegalStateException(",
                "new MechSpawnItem(new Item.Properties(), unitId, displayName)",
                "result.size() != dev.capsulearena.data.SourceUnitCount.worldCatalogCount()");

        String spawn=section(Files.readString(Path.of(
                        "src/main/java/dev/capsulearena/item/MechSpawnItem.java")),
                "public InteractionResult useOn(UseOnContext context)",
                "\n    }\n}");
        assertOrdered(spawn,
                "ModEntities.UNIT_ENTITY.get().create(level)",
                "suit.initializeDeployedForm(unitId)",
                "level.addFreshEntity(suit)",
                "player.startRiding(suit, true)");

        String entity=Files.readString(Path.of(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String initialize=section(entity,
                "public boolean initializeDeployedForm(String selectedForm)",
                "/** Native model-constructor baseline");
        assertTrue(initialize.contains("level().isClientSide||tickCount!=0||isVehicle()"));
        assertOrdered(initialize,
                "SourceFormDeployment.constructorForm(selectedForm)",
                "setUnitId(constructor)",
                "pendingTransformUnitId=selectedForm",
                "commitPendingTransform()",
                "clearTransformVisual()",
                "movementFSM.waitInit()");
        assertTrue(initialize.contains("return getUnitId().equals(selectedForm)"));
        assertTrue(initialize.contains("SourceFormDeployment.alternateAtDeployment(selectedForm)"));

        String request=section(entity,
                "public boolean requestTransform()",
                "/** Shared exact model/action clock");
        assertOrdered(request,
                "current.getTransformation().getTargetUnitId()",
                "passesSourceTransformRequestCondition(transformation)",
                "beginSourceTransform(targetUnitId,transformation.resetsLocalReadyOnAccept(),false)");
        String begin=section(entity,
                "private boolean beginSourceTransform(String targetUnitId,boolean resetLocalReady,boolean automatic)",
                "public boolean isSourceServerAlternateForm()");
        assertOrdered(begin,
                "SourceTransformActionTimeline.get(",
                "if (transformProfile == null)",
                "pendingTransformUnitId = targetUnitId",
                "movementFSM.transformInit(",
                "SourceFormPresentationCommand.create(",
                "entityData.set(SOURCE_FORM_PRESENTATION_COMMAND,command.encode())");

        String commit=section(entity,
                "private void commitPendingTransform()",
                "public String getPendingTransformUnitId()");
        assertOrdered(commit,
                "String targetUnitId = pendingTransformUnitId",
                "SOURCE_ALTERNATE_COMBAT_MODE",
                "entityData.set(UNIT_ID, targetUnitId)",
                "applyUnitStats(false)",
                "SourceWeaponBank.definition(targetUnitId)",
                "setWeaponSlot(bankDefinition.defaultSlot())");
    }

    private static String section(String source,String start,String end) {
        source=source.replace("\r\n","\n");
        int from=source.indexOf(start);
        int to=from<0?-1:source.indexOf(end,from+start.length());
        assertTrue(from>=0,"missing source section "+start);
        assertTrue(to>from,"missing source section end "+end);
        return source.substring(from,to);
    }

    private static void assertOrdered(String source,String... needles) {
        int previous=-1;
        for(String needle:needles){
            int current=source.indexOf(needle);
            assertTrue(current>=0,"missing source operation "+needle);
            assertTrue(current>previous,"source operation out of order "+needle);
            previous=current;
        }
    }
}
