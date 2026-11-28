package dev.capsulearena.content;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Collections;

/** Explicit private namespace input, independent of the caller's named Java module.
 * With {@link ContentPacks} configured, everything comes from the packs: units, engine tables and media from
 * the protocol packs, the rest from the packs' resource folders.
 * Other resources come from the identified installed mod, a development class path or the configured
 * {@link OriginalContentRoot}; exactly one source may provide a path. */
public final class PrivateContentStreams {
    private PrivateContentStreams(){}
    public static InputStream open(String name)throws IOException{
        if(name==null)throw new IOException("private resource path required");String path=name.startsWith("/")?name.substring(1):name;
        if(!(path.startsWith(("assets/"+ContentIdentity.namespace()+"/"))||path.startsWith(("data/"+ContentIdentity.namespace()+"/")))||path.contains("\\")||java.util.Arrays.stream(path.split("/",-1)).anyMatch(p->p.isEmpty()||p.equals(".")||p.equals("..")))throw new IOException("explicit portable private namespace path required");
        var packs=ContentPacks.get();
        if(packs!=null){
            if(!ContentPacks.served(packs,path))return ContentPacks.resource(packs,path); // the packs' resource folders only
            byte[] bytes=ContentPacks.bytes(packs,path);
            return bytes==null?null:new java.io.ByteArrayInputStream(bytes); // missing is null, as below
        }
        var root=OriginalContentRoot.get();
        var mod=ContentIdentity.modInput();
        if(mod!=null){
            if(root!=null)throw new IOException("original content provided by both the folder and the installed mod: "+path);
            var resource=mod.findResource().apply(path);
            return Files.isRegularFile(resource)?Files.newInputStream(resource):null;
        }
        var sources=Collections.list(PrivateContentStreams.class.getClassLoader().getResources(path));
        if(root!=null){
            if(!sources.isEmpty())throw new IOException("original content provided by both the folder and the class path: "+path);
            return OriginalContentRoot.open(root,path); // missing is null, as below
        }
        if(sources.isEmpty())return null; // Existing readers retain their literal missing-source disposition.
        if(sources.size()!=1)throw new IOException("ambiguous private resource input: "+path);
        return sources.getFirst().openStream();
    }
}
