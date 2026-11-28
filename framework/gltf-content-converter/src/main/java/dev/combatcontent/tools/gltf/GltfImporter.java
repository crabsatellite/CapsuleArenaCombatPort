package dev.combatcontent.tools.gltf;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static dev.combatcontent.tools.gltf.Json.*;

/** Offline source adapter. Only complete validated neutral documents leave this boundary. */
public final class GltfImporter {
    public record Result(PackInput input,JsonObject report){
        public void writeFresh(Path output)throws IOException{
            output=output.toAbsolutePath().normalize();Path parent=Objects.requireNonNull(output.getParent());if(Files.exists(output)||!Files.isDirectory(parent))throw new IOException("fresh output directory with existing parent required");Path staged=Files.createTempDirectory(parent,".combat-import-");
            try{
                for(var entry:input.manifest().entries()){var file=staged.resolve(entry.path());Files.createDirectories(file.getParent());Files.write(file,input.read(entry),StandardOpenOption.CREATE_NEW);}Files.write(staged.resolve("pack.json"),input.manifest().encode(),StandardOpenOption.CREATE_NEW);Files.writeString(staged.resolve("import-report.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n",StandardOpenOption.CREATE_NEW);FolderPack.load(staged);
                if(Files.exists(output))throw new IOException("output appeared during conversion");Files.move(staged,output);
            }finally{
                // Only this call's newly created staging directory can be retired; never follow a link.
                if(!staged.toAbsolutePath().normalize().startsWith(parent)||!staged.getFileName().toString().startsWith(".combat-import-"))throw new IOException("staging cleanup scope differs");
                if(Files.exists(staged)){try(var stream=Files.walk(staged)){for(var file:stream.sorted(Comparator.reverseOrder()).toList())Files.delete(file);}}
            }
        }
    }
    private final Map<String,byte[]> members=new LinkedHashMap<>();private final List<PackManifest.Entry> entries=new ArrayList<>();
    private void add(ContentId id,String kind,String path,byte[] bytes){if(members.putIfAbsent(path,bytes)!=null||entries.stream().anyMatch(e->e.id().equals(id)))throw bad("source/generated member collision: "+id);entries.add(new PackManifest.Entry(id,kind,path,FolderPack.sha256(bytes)));}
    public Result convert(Path selected,ImportPlan plan,Path bindings)throws IOException{
        if(!members.isEmpty())throw new IllegalStateException("one immutable conversion per importer instance");var source=new GltfSource(selected);var scene=new GltfScene(source,plan);var motion=new TreeMap<Integer,AnimationDocument>();
        for(var animation:plan.animations())motion.put(animation.source(),GltfMotion.decode(source,scene,animation));
        var materialId=new ContentId(plan.presentation().value()+"/surfaces");var program=new MaterialProgramDocument(materialId,plan.model(),"unlit_encoded_srgb","mesh_then_pass",scene.materials.surfaces);program.bind(scene.model,scene.materials.textures);
        var actions=new ArrayList<PresentationDocument.Action>();for(var action:plan.actions())actions.add(new PresentationDocument.Action(action.id(),motion.get(action.animation()).id(),action.loop(),action.hiddenMeshes()));
        var skinId=scene.skin==null?null:new ContentId(plan.presentation().value()+"/skin");var morphId=scene.morph==null?null:new ContentId(plan.presentation().value()+"/morph");var presentation=new PresentationDocument(plan.presentation(),plan.model(),plan.roles(),actions,null,materialId,skinId,morphId);var animations=new HashMap<ContentId,AnimationDocument>();motion.values().forEach(a->animations.put(a.id(),a));var skinMap=scene.skin==null?Map.<ContentId,SkinDocument>of():Map.of(skinId,scene.skin);var morphMap=scene.morph==null?Map.<ContentId,MorphDocument>of():Map.of(morphId,scene.morph);presentation.bind(scene.model,animations,Map.of(materialId,program),scene.materials.textures,skinMap,morphMap);
        PackInput bindingInput=null;if(bindings!=null){bindingInput=PackInput.directory(bindings);for(var e:bindingInput.manifest().entries())add(e.id(),e.kind(),e.path(),bindingInput.read(e));}
        add(scene.model.id(),"model","imports/model.cmodel.json",ModelCodec.encode(scene.model));add(presentation.id(),"presentation","imports/presentation.cpresentation.json",presentation.encode());add(program.id(),"material_program","imports/surfaces.cmaterials.json",program.encode());if(scene.skin!=null)add(scene.skin.id(),"skin","imports/skin.cskin.json",scene.skin.encode());if(scene.morph!=null)add(scene.morph.id(),"morph","imports/morph.cmorph.json",scene.morph.encode());
        for(var e:motion.entrySet())add(e.getValue().id(),"animation","imports/animation_"+e.getKey()+".canim",e.getValue().encodeBinary());int texture=0;for(var t:scene.materials.textures.values())add(t.id(),"texture","imports/texture_"+texture+++".ctex",t.encode());
        var input=PackInput.selected(new PackManifest(plan.pack(),plan.license(),entries).encode(),members);input.load();source.verifyUnchanged();
        var profile="selected_scene_rigid_unlit_png8_float_component_motion"+(scene.skin==null?"":"_skin")+(scene.morph==null?"":"_morph");var report=new JsonObject();report.addProperty("format","combat-source-import-report");report.addProperty("version",1);report.addProperty("tool","gltf-content-converter/0.1.0");report.addProperty("profile",profile);report.addProperty("sourcePath",selected.getFileName().toString());report.add("sourceFilesSha256",new Gson().toJsonTree(source.hashes));report.add("plan",new Gson().toJsonTree(plan));if(bindingInput!=null){report.addProperty("bindingPackId",bindingInput.manifest().id().value());report.addProperty("bindingPackDigest",bindingInput.digest());report.addProperty("bindingPackEntries",bindingInput.manifest().entries().size());}else report.addProperty("bindingPackDigest","");report.addProperty("outputPackDigest",input.digest());report.addProperty("sourceUnchanged",true);report.addProperty("runtimeSourceFormatReadersRequired",false);report.add("nodeIdentities",scene.identities);report.add("materialDispositions",scene.materials.dispositions);report.add("outputMembers",new Gson().toJsonTree(entries));report.addProperty("sceneScope","only the explicitly selected scene and animations; unselected content remains in the preserved source");report.addProperty("renderingBoundary","unlit mesh_then_pass backend with weighted skin and morph vertex deformation when selected; no PBR/reference-renderer pixel parity claim");return new Result(input,report);
    }
}
