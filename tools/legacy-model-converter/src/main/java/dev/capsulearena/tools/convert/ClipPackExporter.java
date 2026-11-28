package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.capsulearena.format.SourceAniRigProjection;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Exports every original clip into shared clip packs: curves, rig metadata and the layout proof
 * per clip, plus one media index per pack that names the engine media each pack provides. Each
 * clip is accepted only if its documents project back to the exact original bytes; refusals are
 * reported, never silently dropped. Pack folders and the report must be new. */
public final class ClipPackExporter {
    static final String INDEX_PROFILE="capsulearena:media-index/1",LAYOUT_PROFILE="capsulearena:ani-layout/1";
    /** Clips whose keys lie outside the protocol's interval domain (non-finite values, unordered
     * intervals) travel as their exact source bytes until the protocol has a source-exact track mode. */
    static final String SOURCE_PROFILE="capsulearena:ani-source/1";
    static final String CLIP_ROOT=("assets/"+ToolContentIdentity.namespace()+"/"+ToolContentIdentity.root()+"/animations");
    private static final int CLIPS_PER_PACK=80;
    private ClipPackExporter(){}

    record Clip(String name,byte[] curves,byte[] rig,byte[] layout,ContentId clip,ContentId rigId,ContentId layoutId,byte[] source,ContentId sourceId){
        boolean exactSource(){return source!=null;}
    }

    public static int run(String[] args,PrintStream out)throws IOException{
        if(args.length!=3)throw new IllegalArgumentException("--clip-packs <content-root> <packs-root> <license-declaration>");
        Path root=Path.of(args[0]).toRealPath(),packs=Path.of(args[1]).toAbsolutePath().normalize();String license=args[2];
        Files.createDirectories(packs);Path reportPath=packs.resolve("clips-export-report.json");
        if(Files.exists(reportPath))throw new IOException("clip export report exists; choose a new packs root: "+reportPath);
        var files=new ArrayList<Path>();
        try(var list=Files.list(root.resolve(CLIP_ROOT))){list.filter(p->p.getFileName().toString().endsWith(".ani")).forEach(files::add);}
        files.sort(Comparator.comparing(p->p.getFileName().toString()));
        var stems=new HashMap<String,String>();var refused=new JsonObject();var remainders=new JsonObject();var batch=new ArrayList<Clip>();int packIndex=0,clips=0;
        for(Path file:files){
            String filename=file.getFileName().toString(),name=filename.substring(0,filename.length()-4);
            String stem=name.toLowerCase(Locale.ROOT);
            if(!stem.matches("[a-z0-9_.-]+")){refused.addProperty(name,"name outside the content id domain");continue;}
            var previous=stems.putIfAbsent(stem,name);if(previous!=null)throw new IOException("clip names differ only by case: "+previous+" "+name);
            byte[] original=Files.readAllBytes(file);
            try{batch.add(convert(name,stem,filename,original));}
            catch(RuntimeException error){
                // Outside the interval domain: carried exactly as source bytes, and reported.
                remainders.addProperty(name,String.valueOf(error.getMessage()));
                var sourceId=new ContentId((ToolContentIdentity.namespace()+":clip/")+stem+"/source");var data=new JsonObject();
                data.addProperty("sha256",FolderPack.sha256(original));data.addProperty("bytes",Base64.getEncoder().encodeToString(original));
                batch.add(new Clip(name,null,null,null,null,null,null,new HostDataDocument(sourceId,SOURCE_PROFILE,data).encode(),sourceId));
            }
            clips++;
            if(batch.size()==CLIPS_PER_PACK){write(packs,++packIndex,batch,license);batch.clear();}
        }
        if(!batch.isEmpty())write(packs,++packIndex,batch,license);
        var report=new JsonObject();report.addProperty("clips",clips);report.addProperty("packs",packIndex);report.add("refused",refused);
        report.add("sourceRemainders",remainders);
        Files.writeString(reportPath,new GsonBuilder().setPrettyPrinting().create().toJson(report)+"\n",StandardOpenOption.CREATE_NEW);
        out.println("CLIP_PACKS clips="+clips+" packs="+packIndex+" refused="+refused.size()+" sourceRemainders="+remainders.size());
        return 0;
    }

    /** Converts one clip and requires the exact projection of the original bytes. */
    static Clip convert(String name,String stem,String filename,byte[] original){
        var clipId=new ContentId((ToolContentIdentity.namespace()+":clip/")+stem);var rigId=new ContentId((ToolContentIdentity.namespace()+":clip/")+stem+"/rig");var layoutId=new ContentId((ToolContentIdentity.namespace()+":clip/")+stem+"/layout");
        var converted=AniCurveImporter.convert(original,filename,clipId,rigId,30);
        var metadata=SourceAniRigProjection.metadata(converted.source(),converted.document());
        var proof=JsonParser.parseString(new String(SourceAniRigProjection.proof(original),StandardCharsets.UTF_8)).getAsJsonObject();
        var layout=new HostDataDocument(layoutId,LAYOUT_PROFILE,proof);
        byte[] curves=converted.document().encodeBinary(),rig=metadata.encode(),layoutBytes=layout.encode();
        // Decode what will be stored and require the exact original bytes back.
        var projected=SourceAniRigProjection.materialize(AnimationRigDocument.decode(rig),AnimationDocument.decode(curves),
                HostDataDocument.decode(layoutBytes).data().toString().getBytes(StandardCharsets.UTF_8),filename);
        if(!Arrays.equals(original,projected.sourceProjection()))throw new IllegalArgumentException("clip documents do not project back to the original bytes");
        return new Clip(name,curves,rig,layoutBytes,clipId,rigId,layoutId,null,null);
    }

    private static void write(Path packs,int index,List<Clip> clips,String license)throws IOException{
        String folderName=String.format("clips-%04d",index);Path folder=packs.resolve(folderName);
        if(Files.exists(folder))throw new IOException("pack folder exists: "+folder);
        Files.createDirectories(folder.resolve("clips"));
        var entries=new ArrayList<PackManifest.Entry>();var media=new JsonObject();
        for(var clip:clips){
            if(clip.exactSource()){
                String base="clips/"+clip.sourceId().value().substring((ToolContentIdentity.namespace()+":clip/").length(),clip.sourceId().value().length()-"/source".length());
                entries.add(member(folder,clip.sourceId(),"host_data",base+".source.json",clip.source()));
                var row=new JsonObject();row.addProperty("source",clip.sourceId().value());media.add((ToolContentIdentity.root()+"/animations/")+clip.name()+".ani",row);
                continue;
            }
            String base="clips/"+clip.clip().value().substring((ToolContentIdentity.namespace()+":clip/").length());
            entries.add(member(folder,clip.clip(),"animation",base+".canim",clip.curves()));
            entries.add(member(folder,clip.rigId(),"animation_rig",base+".crig.json",clip.rig()));
            entries.add(member(folder,clip.layoutId(),"host_data",base+".layout.json",clip.layout()));
            var row=new JsonObject();row.addProperty("clip",clip.clip().value());row.addProperty("rig",clip.rigId().value());row.addProperty("layout",clip.layoutId().value());
            media.add((ToolContentIdentity.root()+"/animations/")+clip.name()+".ani",row);
        }
        var mediaIndex=new HostDataDocument(new ContentId((ToolContentIdentity.namespace()+":media-index/")+folderName),INDEX_PROFILE,media);
        entries.add(member(folder,mediaIndex.id(),"media_index","media-index.json",mediaIndex.encode()));
        Files.write(folder.resolve("pack.json"),new PackManifest(new ContentId((ToolContentIdentity.namespace()+":")+folderName),license,entries).encode(),StandardOpenOption.CREATE_NEW);
    }
    private static PackManifest.Entry member(Path folder,ContentId id,String kind,String path,byte[] bytes)throws IOException{
        Files.write(folder.resolve(path),bytes,StandardOpenOption.CREATE_NEW);return new PackManifest.Entry(id,kind,path,FolderPack.sha256(bytes));
    }
}
