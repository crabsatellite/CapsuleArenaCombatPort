package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import dev.combatcontent.protocol.FolderPack;
import dev.capsulearena.format.*;
import java.nio.file.*;
import java.util.*;

/** Actual fixed catalogue/weapon-pose APIs before/after input unification; no expected pose implementation. */
public final class FixedAnimationApiProbe {
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]),job=root.resolve("build/framework-p03j"),assets=root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));String phase=args[1];var json=new GsonBuilder().serializeSpecialFloatingPointValues().setPrettyPrinting().create();var outputs=new JsonArray();var sources=new TreeSet<String>();
        if(Boolean.getBoolean("capsulearena.validation.recordAnimationInputs"))dev.capsulearena.data.SourceFixedAnimationInputs.clearObservations();
        var catalogue=SourceModelActionCatalog.packagedUnitModel("2218");var cat=new JsonObject();cat.addProperty("kind","catalogue");cat.addProperty("model",catalogue.modelResourcePath());cat.addProperty("hash",catalogue.modelSha256());cat.add("loads",json.toJsonTree(catalogue.loads()));var bindings=new JsonArray();
        for(var b:catalogue.bindings()){var row=new JsonObject();row.addProperty("action",b.action());row.addProperty("index",b.rawIndex());row.addProperty("frames",b.inclusiveFrames());row.addProperty("resource",b.animationResourcePath());row.addProperty("hash",b.animationSha256());row.add("profile",json.toJsonTree(b.profile()));bindings.add(row);sources.add(b.animationResourcePath());}cat.add("bindings",bindings);outputs.add(cat);
        for(String unit:List.of("17026","17065","15040")){
            var d=JsonParser.parseString(Files.readString(assets.resolve("units/"+unit+".json"))).getAsJsonObject();var w=d.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("2");
            String model=d.get("model").getAsString(),ani=w.getAsJsonObject("animations").get("range_fire").getAsString(),action=w.getAsJsonObject("sourceActionTimeline").getAsJsonObject("range_fire").get("bindingObsAction").getAsString();
            int frames=w.getAsJsonObject("sourceAnimationFrames").get("range_fire").getAsInt();float rate=w.getAsJsonObject("sourceAnimationPlaybackRate").get("range_fire").getAsFloat();var control=SourceActionControlRegistry.get(model,action,ani);var plan=SourceActionTiming.resolveSampled(control,frames,rate,true);var message=plan.messages().stream().filter(m->m.value()==1).findFirst().orElseThrow();var nodes=Arrays.stream(d.getAsJsonObject("vfxRuntime").getAsJsonArray("sourceWeaponAttachmentNodes").get(2).getAsString().split(";")).map(String::trim).filter(s->!s.isEmpty()).toList();
            for(float yaw:new float[]{0,35,91})outputs.add(json.toJsonTree(SourceOrdinaryRangedPose.sample(unit,model,ani,w.get("sourceWeaponId").getAsInt(),2,control,frames,rate,message,false,nodes,17,-1,.1f,yaw,0)));sources.add(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/")+ani+".ani");
        }
        int prep=0;try(var files=Files.list(assets.resolve("units"))){for(var file:files.sorted().toList()){
            if(!file.toString().endsWith(".json"))continue;var d=JsonParser.parseString(Files.readString(file)).getAsJsonObject();var w=d.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject("3");if(!w.get("sourceDeliveryKind").getAsString().equals("special_ranged"))continue;
            var timeline=w.getAsJsonObject("sourceActionTimeline").getAsJsonObject("sp_ranged_combo");String model=d.get("model").getAsString(),ani=w.getAsJsonObject("animations").get("sp_ranged_combo").getAsString();var control=SourceActionControlRegistry.get(model,timeline.get("bindingObsAction").getAsString(),ani);int frames=w.getAsJsonObject("sourceAnimationFrames").get("sp_ranged_combo").getAsInt();
            for(String node:d.getAsJsonObject("vfxRuntime").getAsJsonArray("sourceWeaponAttachmentNodes").get(3).getAsString().split(";"))if(!node.isBlank())outputs.add(json.toJsonTree(SourceRangedPreparationPose.sample(control,frames,node)));
            sources.add(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/")+ani+".ani");if(++prep==2)break;
        }}if(prep!=2)throw new AssertionError("two actual preparation profiles required");
        for(String model:List.of("2193","2445")){
            var pose=SourceFunnelRayPose.openPackaged("mdrs\\"+model+".mod");outputs.add(json.toJsonTree(pose.currentPose()));
            for(float frame:new float[]{0,10,17.5f}){var sample=pose.sample("funnel_atk",frame);outputs.add(json.toJsonTree(sample));if(sample instanceof SourceFunnelRayPose.NamedAnchor anchor)sources.add(anchor.animationAssetPath());}
        }
        byte[] bytes=json.toJson(outputs).getBytes(java.nio.charset.StandardCharsets.UTF_8);Files.write(job.resolve(phase+"-fixed-api.json"),bytes,StandardOpenOption.CREATE_NEW);String hash=FolderPack.sha256(bytes);
        if(phase.equals("before")){var rows=new JsonArray();for(String source:sources){Path file=root.resolve("content/original/"+source);byte[] raw=Files.readAllBytes(file);var row=new JsonObject();row.addProperty("resource",source);row.addProperty("input",file.toString());row.addProperty("sha256",FolderPack.sha256(raw));rows.add(row);}Files.writeString(job.resolve("source-inputs.json"),new GsonBuilder().setPrettyPrinting().create().toJson(rows)+"\n",StandardOpenOption.CREATE_NEW);}
        if(Boolean.getBoolean("capsulearena.validation.recordAnimationInputs")){var observations=dev.capsulearena.data.SourceFixedAnimationInputs.observations();Files.writeString(job.resolve(phase+"-input-loads.json"),json.toJson(observations)+"\n",StandardOpenOption.CREATE_NEW);if(observations.isEmpty()||observations.stream().anyMatch(o->o.provenance()==null||o.provenance().originalDecoded()||o.decoderCalls()!=0))throw new AssertionError("fixed consumers did not use certified external inputs");}
        System.out.println("ACTUAL_FIXED_APIS phase="+phase+" records="+outputs.size()+" sourceFiles="+sources.size()+" sha256="+hash);
    }
}
