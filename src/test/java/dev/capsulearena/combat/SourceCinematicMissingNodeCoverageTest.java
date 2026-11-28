package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.camera.SourceSpecialCameraRegistry;
import dev.capsulearena.format.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Source reachability only; not an all-mech GPU or original pixel claim. */
class SourceCinematicMissingNodeCoverageTest {
    private static final Path ASSETS=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
    private record Model(Set<String> exact,SourceModelCommonBounds.Bounds common,ObsDataStore obs) {}
    private static Model model(Map<String,Model> cache,String id)throws Exception {
        if(cache.containsKey(id))return cache.get(id);
        Path path=ASSETS.resolve("models/"+id+".mod");if(!Files.exists(path))path=ASSETS.resolve("obs-carriers/"+id+".mod");
        byte[] bytes=Files.readAllBytes(path);var file=ZoaModParser.parse(bytes,id+".mod");
        var result=new Model(file.getBones().stream().map(ZoaBone::getName).collect(java.util.stream.Collectors.toSet()),file.getSourceCommonBounds(),ObsDataStore.parse(bytes,file.getKudizOffset()));
        // Do not retain hundreds of meshes/OBS programs in the small JVM-test
        // heap just for a name census. Source model/ANI ownership is unchanged.
        if(cache.size()>=8)cache.remove(cache.keySet().iterator().next());cache.put(id,result);return result;
    }
    @Test void missingNamesAreCountedOnlyOnAdmittedSourceActionsWithActualAttackPointMessages()throws Exception {
        var cache=new LinkedHashMap<String,Model>();var missing=new JsonArray();var disposition=new JsonArray();
        int declared=0,admitted=0,reachableMembers=0,missingContacts=0;
        try(var files=Files.list(ASSETS.resolve("units"))) {
            for(var path:files.filter(p->p.toString().endsWith(".json")).sorted().toList()) {
                String form=path.getFileName().toString().replace(".json","");var unit=JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                if(!unit.has("combat"))continue;var slots=unit.getAsJsonObject("combat").getAsJsonObject("weaponSlots");if(slots==null||!slots.has("3"))continue;
                var w=slots.getAsJsonObject("3");var gate=SourceScriptAnimationGate.fromWeapon(w);if(!gate.declared())continue;declared++;
                if(SourceSpecialCameraRegistry.runtimeProgram(-1,gate)==null){disposition.add(form+":no-exact-admitted-program");continue;}
                var animations=new HashMap<String,String>();w.getAsJsonObject("animations").entrySet().forEach(e->animations.put(e.getKey(),e.getValue().getAsString()));
                var frames=new HashMap<String,Integer>();w.getAsJsonObject("sourceAnimationFrames").entrySet().forEach(e->frames.put(e.getKey(),e.getValue().getAsInt()));
                if(!SourceCinematicTimeline.hasPreparation(gate,animations,frames)){disposition.add(form+":compatibility-no-preparation-handle");continue;}
                admitted++;var durations=gate.actions().stream().map(a->ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(frames.get(a.token()),w.getAsJsonObject("sourceAnimationPlaybackRate").get(a.token()).getAsFloat())).toList();
                var t=SourceCinematicTimeline.compile(gate,durations,0,false);var current=model(cache,unit.get("model").getAsString());
                var exact=current.exact;
                for(int i=0;i<t.actions().size();i++) {
                    var start=t.actions().get(i);if(i+1<t.actions().size()&&t.actions().get(i+1).sourceUpdate()==start.sourceUpdate())continue;
                    int selected=SourceCinematicWeaponSource.selectedAt(form,w.get("sourceWeaponId").getAsInt(),t,start.sourceUpdate());
                    var data=slots.getAsJsonObject(""+selected);assertNotNull(data,form+" exact selected data");
                    if(data.getAsJsonObject("sourceRuntimeFields").get("rangeTypeRaw").getAsInt()==1)continue;
                    String token=gate.actions().get(start.index()).token();var control=w.getAsJsonObject("sourceActionTimeline").getAsJsonObject(token);
                    String carrier=control.has("animationCarrierModelId")?control.get("animationCarrierModelId").getAsString():unit.get("model").getAsString();
                    var action=model(cache,carrier).obs.getAnimation(control.get("bindingObsAction").getAsString());assertNotNull(action,form+" literal ANI owner");
                    int points=0;for(var frame:action.getEvents().entrySet())if(frame.getKey()>=0)for(var event:frame.getValue())
                        if(event.resourceIndex==-1&&event.rawEventType==12&&Math.round(event.paramX)==1)points++;
                    if(points==0)continue;
                    String raw=unit.getAsJsonObject("vfxRuntime").getAsJsonArray("sourceWeaponAttachmentNodes").get(selected).getAsString();
                    for(String node:raw.split(";",-1)) {
                        node=node.trim();if(node.isEmpty())continue;reachableMembers++;
                        if(exact.contains(node))continue;
                        var row=new JsonObject();row.addProperty("form",form);row.addProperty("model",unit.get("model").getAsString());row.addProperty("action",start.index());row.addProperty("slot",selected);row.addProperty("node",node);row.addProperty("points",points);row.add("nativeStaticCommonBounds",new Gson().toJsonTree(current.common));missing.add(row);missingContacts+=points;
                    }
                }
            }
        }
        var report=new JsonObject();report.addProperty("declaredTimelineForms",declared);report.addProperty("admittedPreparedForms",admitted);report.addProperty("reachableActionMembers",reachableMembers);report.addProperty("missingNodeActionBindings",missing.size());report.addProperty("missingNodePointContacts",missingContacts);report.add("bindings",missing);report.add("notAdmitted",disposition);report.addProperty("scope","production-admitted local source callback/action/selected-slot/OBS reachability, not actual rendering");
        Files.writeString(Path.of("build/native/cinematic-missing-node-census.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));
        assertTrue(admitted>800);assertTrue(missing.size()>0);assertEquals(0,missing.asList().stream().filter(e->e.getAsJsonObject().getAsJsonObject("nativeStaticCommonBounds").get("maxY").getAsFloat()==-1e6f).count(),"reachable missing names must have authenticated model bounds");
        System.out.printf("CINEMATIC_MISSING_NODES declared=%d admitted=%d reachableMembers=%d bindings=%d contacts=%d%n",declared,admitted,reachableMembers,missing.size(),missingContacts);
    }
}
