package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.animation.SourceAniCurveInputs;
import dev.combatcontent.protocol.ContentId;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedDeque;

/** Explicit immutable fixed-source input domain. It never borrows client resource-pack state. */
public final class SourceFixedAnimationInputs {
    public static final String DIRECTORY_PROPERTY="capsulearena.animationInputs.directory";
    public static final String MAX_BYTES_PROPERTY="capsulearena.animationInputs.maxBytes";
    private static final long DEFAULT_MAX_BYTES=64L*1024*1024,ABSOLUTE_MAX_BYTES=256L*1024*1024;
    private static final String INDEX=(ContentIdentity.namespace()+":animation-curve-inputs.json");
    public record Load(String consumer,String source,SourceAniCurveInputs.Provenance provenance,long decoderCalls) { }
    private static final ConcurrentLinkedDeque<Load> LOADS=new ConcurrentLinkedDeque<>();
    public static final class Inputs {
        private final SourceAniCurveInputs.ByteResources resources;
        private final SourceAniCurveInputs.Session session=new SourceAniCurveInputs.Session();
        private final int bytes,sources;
        private Inputs(SourceAniCurveInputs.ByteResources resources,int bytes,int sources){this.resources=resources;this.bytes=bytes;this.sources=sources;}
        public int bytes(){return bytes;}public int sources(){return sources;}
        public synchronized SourceAniCurveInputs.Decoded decode(String resource,byte[] reference,String filename)throws IOException{return session.decode(resources,resource,reference,filename,0);}
    }
    private static final class Current {
        static final Inputs VALUE=load();
        private static Inputs load(){String path=System.getProperty(DIRECTORY_PROPERTY,"");if(path.isBlank())return empty();try{return fromDirectory(Path.of(path),dev.capsulearena.content.PrivateContentStreams::open,Long.parseLong(System.getProperty(MAX_BYTES_PROPERTY,Long.toString(DEFAULT_MAX_BYTES))));}catch(IOException|RuntimeException e){throw new IllegalStateException("configured fixed animation input snapshot refused",e);}}
    }
    private SourceFixedAnimationInputs() { }
    public static Inputs empty(){return new Inputs(SourceAniCurveInputs.ByteResources.EMPTY,0,0);}
    public static SourceAniCurveInputs.Decoded decode(String consumer,String resource,byte[] reference,String filename)throws IOException{
        var decoded=Current.VALUE.decode(resource,reference,filename);
        if(Boolean.getBoolean("capsulearena.tests.enabled")||Boolean.getBoolean("capsulearena.validation.recordAnimationInputs")){
            LOADS.addLast(new Load(consumer,resource,decoded.provenance(),decoded.decoderCalls()));while(LOADS.size()>256)LOADS.pollFirst();
        }
        return decoded;
    }
    public static List<Load> observations(){return List.copyOf(LOADS);}
    public static void clearObservations(){LOADS.clear();}
    /** Candidate reads stay within one explicit root, then freeze before any fixed consumer adopts it. */
    /** Source references by packaged path (`assets/<namespace>/...`); missing is {@code null}. */
    @FunctionalInterface public interface References {InputStream open(String path)throws IOException;}
    public static Inputs fromDirectory(Path directory,ClassLoader references)throws IOException{
        return fromDirectory(directory,references::getResourceAsStream,DEFAULT_MAX_BYTES);
    }
    public static Inputs fromDirectory(Path directory,ClassLoader references,long maxBytes)throws IOException{
        return fromDirectory(directory,references::getResourceAsStream,maxBytes);
    }
    public static Inputs fromDirectory(Path directory,References references,long maxBytes)throws IOException{
        if(maxBytes<1||maxBytes>ABSOLUTE_MAX_BYTES)throw new IllegalArgumentException("fixed animation snapshot budget must be1..256MiB");
        Path requested=directory.toAbsolutePath().normalize(),root=requested.toRealPath();if(!requested.equals(root)||!Files.isDirectory(root))throw new IOException("plain fixed-input directory required");
        SourceAniCurveInputs.ByteResources candidate=location->{
            new ContentId(location);Path path=root.resolve("assets/"+location.replace(':','/')).normalize();
            if(!path.startsWith(root))throw new IllegalArgumentException("fixed animation path escaped root");
            if(!Files.isRegularFile(path))return Optional.empty();
            Path real=path.toRealPath();if(!real.equals(path)||!real.startsWith(root))throw new IOException("linked fixed animation input refused");return Optional.of(Files.newInputStream(real));
        };
        // Explicit configuration never silently becomes an empty domain.
        try(var input=candidate.openOptional(INDEX).orElse(null)){if(input==null)throw new IOException("fixed animation index missing");}
        var discovery=new SourceAniCurveInputs.Session();var files=discovery.inputResources(candidate,0);var frozen=new LinkedHashMap<String,byte[]>();long total=0;
        for(var location:files){int max=location.equals(INDEX)?1024*1024:16*1024*1024;byte[] data;try(var in=candidate.open(location)){data=in.readNBytes(max+1);}if(data.length>max||((total+=data.length)>maxBytes))throw new IOException("fixed animation snapshot byte budget");frozen.put(location,data);}
        var stored=Map.copyOf(frozen);SourceAniCurveInputs.ByteResources provider=key->{var bytes=stored.get(key);return bytes==null?Optional.empty():Optional.of(new ByteArrayInputStream(bytes));};var validation=new SourceAniCurveInputs.Session();var sourceKeys=validation.sourceResources(provider,0);
        for(var source:sourceKeys){byte[] reference;try(var in=references.open("assets/"+source.replace(':','/'))){if(in==null)throw new IOException("fixed source reference missing: "+source);reference=in.readNBytes(8*1024*1024+1);if(reference.length>8*1024*1024)throw new IOException("fixed source reference byte budget");}
            var checked=validation.decode(provider,source.toString(),reference,leaf(source),0);if(checked.provenance()==null)throw new IOException("declared fixed input was not selected");}
        return new Inputs(provider,(int)total,sourceKeys.size());
    }
    private static String leaf(String resource){return resource.substring(resource.lastIndexOf('/')+1);}
}
