package dev.combatcontent.protocol;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Explicit input transport. Every selected read is bounded, cloned and hash checked;
 * parsing/binding remains in FolderPack, not in a second directory decoder. */
public final class PackInput {
    @FunctionalInterface public interface Members {byte[] read(PackManifest.Entry entry,int limit)throws IOException;}
    private final PackManifest manifest;
    private final Members source;
    private PackInput(PackManifest manifest,Members source){this.manifest=Objects.requireNonNull(manifest);this.source=Objects.requireNonNull(source);}
    public static PackInput of(PackManifest manifest,Members source){return new PackInput(manifest,source);}
    public PackManifest manifest(){return manifest;}
    public String digest(){return FolderPack.sha256(manifest.encode());}
    public FolderPack load()throws IOException{return FolderPack.load(this);}
    public byte[] read(PackManifest.Entry entry)throws IOException{
        if(!manifest.entries().contains(entry))throw new IOException("undeclared input member");
        int limit=entry.kind().equals("texture")?TextureDocument.MAX_BYTES:entry.kind().equals("audio")?AudioDocument.MAX_BYTES:entry.kind().equals("mesh_data")?MeshDataDocument.MAX_BYTES:ProtocolJson.MAX_DOCUMENT_BYTES;
        byte[] supplied=source.read(entry,limit);if(supplied==null||supplied.length>limit)throw new IOException("input member absent/oversized: "+entry.path());
        String digest=FolderPack.sha256(supplied);byte[] bytes=supplied.clone();if(!digest.equals(entry.sha256()))throw new IOException("input member digest differs: "+entry.path());return bytes;
    }
    public static PackInput directory(Path selected)throws IOException{
        Path root=selected.toRealPath();if(!Files.isDirectory(root))throw new IOException("pack directory required");
        var manifest=PackManifest.decode(readDirectoryManifest(root));return of(manifest,(entry,limit)->inside(root,entry.path(),limit));
    }
    /** Read the bounded manifest snapshot that a caller can hash before constructing the input. */
    public static byte[] readDirectoryManifest(Path selected)throws IOException{
        return inside(selected.toRealPath(),"pack.json",256*1024);
    }
    /** A pack folder whose manifest the caller already holds (read earlier from its pack.json); members are
     * still read from the folder and hash-checked against that manifest. */
    public static PackInput directory(Path selected,PackManifest manifest)throws IOException{
        Path root=selected.toRealPath();if(!Files.isDirectory(root))throw new IOException("pack directory required");
        return of(Objects.requireNonNull(manifest),(entry,limit)->inside(root,entry.path(),limit));
    }
    public static PackInput selected(byte[] manifestBytes,Map<String,byte[]> members)throws IOException{
        if(manifestBytes.length>256*1024)throw new IOException("manifest byte budget exceeded");
        var manifest=PackManifest.decode(manifestBytes.clone());var selected=Collections.unmodifiableMap(new HashMap<>(members));return of(manifest,(entry,limit)->selected.get(entry.path()));
    }
    public static PackInput classpath(ClassLoader loader,String prefix)throws IOException{
        if(prefix==null||!prefix.startsWith("assets/")||!prefix.endsWith("/")||prefix.length()>256)throw new IOException("explicit asset prefix required");
        for(String part:prefix.split("/"))if(part.equals(".")||part.equals("..")||!ProtocolPatterns.PATH_PART.matcher(part).matches())throw new IOException("invalid asset prefix");
        var manifest=PackManifest.decode(resource(loader,prefix+"pack.json",256*1024));return of(manifest,(entry,limit)->resource(loader,prefix+entry.path(),limit));
    }
    /** Compatibility for trusted programmatic documents. Noncanonical source
     * bytes must use selected/directory, rather than invent a new source hash. */
    public static PackInput canonical(FolderPack pack)throws IOException{
        var members=new HashMap<String,byte[]>();
        for(var entry:pack.manifest().entries())members.put(entry.path(),switch(entry.kind()){
            case "model"->ModelCodec.encode(pack.models().get(entry.id()));
            case "animation"->pack.animations().get(entry.id()).encode();
            case "animation_rig"->pack.rigs().get(entry.id()).encode();
            case "model_rig"->pack.modelRigs().get(entry.id()).encode();
            case "presentation"->pack.presentations().get(entry.id()).encode();
            case "hud"->pack.huds().get(entry.id()).encode();
            case "ribbon_trail"->pack.trails().get(entry.id()).encode();
            case "material_program"->pack.materialPrograms().get(entry.id()).encode();
            case "skin"->pack.skins().get(entry.id()).encode();
            case "morph"->pack.morphs().get(entry.id()).encode();
            case "pose"->pack.poses().get(entry.id()).encode();
            case "texture"->pack.textures().get(entry.id()).encode();
            case "action"->pack.actions().get(entry.id()).encode();
            case "weapon"->pack.weapons().get(entry.id()).encode();
            case "actor"->pack.actors().get(entry.id()).encode();
            case "assembly"->pack.assemblies().get(entry.id()).encode();
            case "form_set"->pack.formSets().get(entry.id()).encode();
            case "reaction"->pack.reactions().get(entry.id()).encode();
            case "model_effect"->pack.effects().get(entry.id()).encode();
            case "audio"->pack.audio().get(entry.id()).encode();
            case "feedback_cue"->pack.cues().get(entry.id()).encode();
            default->throw new IOException("unregistered member kind");
        });return selected(pack.manifest().encode(),members);
    }
    private static byte[] resource(ClassLoader loader,String name,int limit)throws IOException{
        var urls=Collections.list(loader.getResources(name));if(urls.size()!=1)throw new IOException("content resource absent/ambiguous: "+name);
        try(var stream=urls.getFirst().openStream()){var bytes=stream.readNBytes(limit+1);if(bytes.length>limit)throw new IOException("content resource budget");return bytes;}
    }
    private static byte[] inside(Path root,String relative,int limit)throws IOException{
        Path path=root.resolve(relative).toRealPath();if(!path.startsWith(root)||!Files.isRegularFile(path))throw new IOException("pack member escaped selected directory");
        if(Files.size(path)>limit)throw new IOException("pack member size limit");
        try(var stream=Files.newInputStream(path)){var bytes=stream.readNBytes(limit+1);if(bytes.length>limit)throw new IOException("pack member grew past size limit");return bytes;}
    }
}
