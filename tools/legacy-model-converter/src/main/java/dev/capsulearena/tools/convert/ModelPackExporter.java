package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.animation.obs.SourcePresentationProjection;
import dev.capsulearena.format.SourceModelGeometryProjection;
import dev.capsulearena.format.ZoaModParser;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Exports every original model (and OBS action carrier) into shared model packs: rig, mesh data and
 * layout binding for the geometry, presentation program and its binding for the OBS section, plus a
 * media index with the original's SHA-256. A model is accepted only if the stored documents give
 * back the exact geometry bytes and the same OBS API identity; refusals are reported. */
public final class ModelPackExporter {
    static final String LAYOUT_PROFILE="capsulearena:mod-layout/1",OBS_PROFILE="capsulearena:obs-binding/1";
    private static final List<String> FOLDERS=List.of("models","obs-carriers");
    private static final int MODELS_PER_PACK=50;
    private ModelPackExporter(){}

    record Model(String name,String stem,String sha256,byte[] rig,byte[] mesh,byte[] layout,byte[] program,byte[] binding){}

    public static int run(String[] args,PrintStream out)throws IOException{
        if(args.length!=3)throw new IllegalArgumentException("--model-packs <content-root> <packs-root> <license-declaration>");
        Path root=Path.of(args[0]).toRealPath(),packs=Path.of(args[1]).toAbsolutePath().normalize();String license=args[2];
        Files.createDirectories(packs);Path reportPath=packs.resolve("models-export-report.json");
        if(Files.exists(reportPath))throw new IOException("model export report exists; choose a new packs root: "+reportPath);
        var stems=new HashMap<String,String>();var refused=new JsonObject();var batch=new ArrayList<Model>();int packIndex=0,models=0;
        for(String folder:FOLDERS){
            Path dir=root.resolve(("assets/"+ToolContentIdentity.namespace()+"/"+ToolContentIdentity.root()+"/")+folder);if(!Files.isDirectory(dir))continue;
            var files=new ArrayList<Path>();
            try(var list=Files.list(dir)){list.filter(p->p.getFileName().toString().endsWith(".mod")).forEach(files::add);}
            files.sort(Comparator.comparing(p->p.getFileName().toString()));
            for(Path file:files){
                String filename=file.getFileName().toString(),name=(ToolContentIdentity.root()+"/")+folder+"/"+filename;
                String stem=folder+"/"+filename.substring(0,filename.length()-4).toLowerCase(Locale.ROOT);
                if(!stem.matches("[a-z0-9_./-]+")){refused.addProperty(name,"name outside the content id domain");continue;}
                var previous=stems.putIfAbsent(stem,name);if(previous!=null)throw new IOException("model names differ only by case: "+previous+" "+name);
                try{batch.add(convert(name,stem,filename,Files.readAllBytes(file)));}
                catch(RuntimeException error){refused.addProperty(name,error.getClass().getSimpleName()+": "+error.getMessage());continue;}
                models++;
                if(batch.size()==MODELS_PER_PACK){write(packs,++packIndex,batch,license);batch.clear();}
            }
        }
        if(!batch.isEmpty())write(packs,++packIndex,batch,license);
        var report=new JsonObject();report.addProperty("models",models);report.addProperty("packs",packIndex);report.add("refused",refused);
        Files.writeString(reportPath,new GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n",StandardOpenOption.CREATE_NEW);
        out.println("MODEL_PACKS models="+models+" packs="+packIndex+" refused="+refused.size());
        return 0;
    }

    static Model convert(String name,String stem,String filename,byte[] original){
        var rigId=new ContentId((ToolContentIdentity.namespace()+":model/")+stem+"/rig");var modelId=new ContentId((ToolContentIdentity.namespace()+":model/")+stem);
        var parsed=ZoaModParser.parse(original,filename);
        var geometry=SourceModelGeometryProjection.inputs(original,parsed,rigId,modelId);
        var obs=ObsDataStore.parse(original,parsed.getKudizOffset());
        var presentation=SourcePresentationProjection.capture(obs,new ContentId((ToolContentIdentity.namespace()+":model/")+stem+"/program"),modelId);
        byte[] rig=geometry.rig().encode(),mesh=geometry.geometry().encode(),program=presentation.program().encode();
        byte[] layout=new HostDataDocument(new ContentId((ToolContentIdentity.namespace()+":model/")+stem+"/layout"),LAYOUT_PROFILE,json(geometry.binding())).encode();
        byte[] binding=new HostDataDocument(new ContentId((ToolContentIdentity.namespace()+":model/")+stem+"/obs"),OBS_PROFILE,json(presentation.binding())).encode();
        // Decode what will be stored: the exact geometry prefix and the same OBS API identity.
        var materialized=SourceModelGeometryProjection.materialize(ModelRigDocument.decode(rig),MeshDataDocument.decode(mesh),
                HostDataDocument.decode(layout).data().toString().getBytes(StandardCharsets.UTF_8),filename);
        SourceModelGeometryProjection.requirePrefix(original,materialized.sourcePrefix());
        if(materialized.sourcePrefix().length!=parsed.getKudizOffset())throw new IllegalArgumentException("geometry prefix does not end at the OBS section");
        var restored=SourcePresentationProjection.materialize(PresentationProgramDocument.decode(program),
                HostDataDocument.decode(binding).data().toString().getBytes(StandardCharsets.UTF_8));
        if(!SourcePresentationProjection.identity(restored).equals(SourcePresentationProjection.identity(obs)))throw new IllegalArgumentException("OBS API identity differs");
        return new Model(name,stem,FolderPack.sha256(original),rig,mesh,layout,program,binding);
    }
    private static JsonObject json(byte[] bytes){return JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();}

    private static void write(Path packs,int index,List<Model> models,String license)throws IOException{
        String folderName=String.format("models-%04d",index);Path folder=packs.resolve(folderName);
        if(Files.exists(folder))throw new IOException("pack folder exists: "+folder);
        var entries=new ArrayList<PackManifest.Entry>();var media=new JsonObject();
        for(var model:models){
            String base="models/"+model.stem();Files.createDirectories(folder.resolve(base).getParent());
            String id=(ToolContentIdentity.namespace()+":model/")+model.stem();
            entries.add(member(folder,new ContentId(id+"/rig"),"model_rig",base+".cmrig.json",model.rig()));
            entries.add(member(folder,new ContentId(id+"/mesh"),"mesh_data",base+".ccmd",model.mesh()));
            entries.add(member(folder,new ContentId(id+"/layout"),"host_data",base+".layout.json",model.layout()));
            entries.add(member(folder,new ContentId(id+"/program"),"presentation_program",base+".cprogram.json",model.program()));
            entries.add(member(folder,new ContentId(id+"/obs"),"host_data",base+".obs.json",model.binding()));
            var row=new JsonObject();
            for(String part:List.of("rig","mesh","layout","program","obs"))row.addProperty(part,id+"/"+part);
            row.addProperty("sourceSha256",model.sha256());media.add(model.name(),row);
        }
        var mediaIndex=new HostDataDocument(new ContentId((ToolContentIdentity.namespace()+":media-index/")+folderName),ClipPackExporter.INDEX_PROFILE,media);
        entries.add(member(folder,mediaIndex.id(),"media_index","media-index.json",mediaIndex.encode()));
        Files.write(folder.resolve("pack.json"),new PackManifest(new ContentId((ToolContentIdentity.namespace()+":")+folderName),license,entries).encode(),StandardOpenOption.CREATE_NEW);
    }
    private static PackManifest.Entry member(Path folder,ContentId id,String kind,String path,byte[] bytes)throws IOException{
        Files.write(folder.resolve(path),bytes,StandardOpenOption.CREATE_NEW);return new PackManifest.Entry(id,kind,path,FolderPack.sha256(bytes));
    }
}
