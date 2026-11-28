package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;

/** One durable content owner. Immutable raw members/generations precede atomic
 * alias publication. It owns no actor state and knows no game loader or artwork. */
public final class ContentCatalog {
    public record Entry(String digest,ActorProgram program){}
    private record Generation(Map<ContentId,Entry> programs){}
    private final Path root,objects,generations,temporary,index,lock;
    private final int cacheLimit;
    private final LinkedHashMap<String,Generation> cache=new LinkedHashMap<>(16,.75f,true);
    public ContentCatalog(Path selected)throws IOException{this(selected,4);}
    public ContentCatalog(Path selected,int cacheLimit)throws IOException{
        if(cacheLimit<1||cacheLimit>1024)throw new IllegalArgumentException("invalid parsed-generation cache budget");this.cacheLimit=cacheLimit;
        Path absolute=selected.toAbsolutePath().normalize();if(absolute.getParent()==null||Files.isSymbolicLink(absolute))throw new IOException("explicit non-linked catalogue root required");
        Files.createDirectories(absolute);root=absolute.toRealPath();objects=directory("objects");generations=directory("generations");temporary=directory("temporary");index=root.resolve("catalog.json");lock=root.resolve("catalog.lock");
    }
    public Path root(){return root;}
    private Path directory(String name)throws IOException{
        Path path=root.resolve(name);if(Files.isSymbolicLink(path))throw new IOException("linked catalogue directory refused");Files.createDirectories(path);if(!path.toRealPath().startsWith(root))throw new IOException("catalogue directory escaped root");return path;
    }
    private byte[] bytes(Path path,int limit)throws IOException{
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||!path.getParent().toRealPath().startsWith(root))throw new IOException("missing/linked catalogue member: "+path.getFileName());
        try(var channel=Files.newByteChannel(path,Set.of(StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS));var stream=Channels.newInputStream(channel)){
            var value=stream.readNBytes(limit+1);if(value.length>limit)throw new IOException("catalogue member budget");return value;
        }
    }
    private CatalogIndex readIndex()throws IOException{
        return Files.exists(index,LinkOption.NOFOLLOW_LINKS)?CatalogIndex.decode(bytes(index,CatalogIndex.MAX_BYTES)):CatalogIndex.empty();
    }
    private static void hash(String value){if(value==null||!value.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("content SHA-256 required");}
    private FileChannel writer()throws IOException{return FileChannel.open(lock,Set.of(StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS));}
    private FileLock acquire(FileChannel channel)throws IOException{
        try{var held=channel.tryLock();if(held==null)throw new IOException("catalogue writer busy");return held;}
        catch(OverlappingFileLockException busy){throw new IOException("catalogue writer busy",busy);}
    }
    private void atomic(Path target,byte[] value,boolean replace)throws IOException{
        if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)&&!replace){if(!Arrays.equals(bytes(target,value.length),value))throw new IOException("immutable catalogue object differs");return;}
        Path staged=Files.createTempFile(temporary,"publish-",".tmp");
        try{
            try(var channel=FileChannel.open(staged,StandardOpenOption.WRITE)){var buffer=ByteBuffer.wrap(value);while(buffer.hasRemaining())channel.write(buffer);channel.force(true);}
            if(replace)Files.move(staged,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            else Files.move(staged,target,StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(staged);}
    }
    private Generation compile(FolderPack pack,String digest){
        var entries=new TreeMap<ContentId,Entry>(Comparator.comparing(ContentId::value));
        for(var id:pack.assemblies().keySet())entries.put(id,new Entry(digest,ActorProgram.single(ActorAssembly.standard(pack,id))));
        for(var id:pack.formSets().keySet())entries.put(id,new Entry(digest,new ActorProgram(pack,id)));return new Generation(Map.copyOf(entries));
    }
    private void remember(String digest,Generation generation){cache.put(digest,generation);while(cache.size()>cacheLimit)cache.remove(cache.keySet().iterator().next());}
    /** replace=false seeds only missing aliases; it never silently downgrades a
     * user's current generation when a bundled/default input is loaded again. */
    public synchronized List<ContentId> install(PackInput input,boolean replace)throws IOException{
        String digest=input.digest();var prepared=compile(input.load(),digest);var ids=prepared.programs().keySet().stream().sorted(Comparator.comparing(ContentId::value)).toList();
        try(var channel=writer();var held=acquire(channel)){
            var previous=readIndex();var next=new HashMap<>(previous.current());for(var id:ids)if(replace||!next.containsKey(id))next.put(id,digest);
            var published=new CatalogIndex(next,previous.defaultProgram());
            for(var member:input.manifest().entries())atomic(objects.resolve(member.sha256()+".bin"),input.read(member),false);
            atomic(generations.resolve(digest+".json"),input.manifest().encode(),false);
            atomic(index,published.encode(),true);remember(digest,prepared);return ids;
        }
    }
    public synchronized List<ContentId> ids()throws IOException{return readIndex().current().keySet().stream().sorted(Comparator.comparing(ContentId::value)).toList();}
    public synchronized Optional<ContentId> defaultProgram()throws IOException{return Optional.ofNullable(readIndex().defaultProgram());}
    public synchronized void defaultProgram(ContentId preferred,boolean onlyIfMissing)throws IOException{
        try(var channel=writer();var held=acquire(channel)){var previous=readIndex();if(onlyIfMissing&&previous.defaultProgram()!=null)return;atomic(index,new CatalogIndex(previous.current(),preferred).encode(),true);}
    }
    public synchronized Optional<Entry> current(ContentId id)throws IOException{
        String digest=readIndex().current().get(id);return digest==null?Optional.empty():exact(id,digest);
    }
    public synchronized Optional<Entry> exact(ContentId id,String digest)throws IOException{
        Objects.requireNonNull(id);hash(digest);var found=cache.get(digest);
        if(found==null){
            Path file=generations.resolve(digest+".json");if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return Optional.empty();
            var manifest=PackManifest.decode(bytes(file,256*1024));if(!FolderPack.sha256(manifest.encode()).equals(digest))throw new IOException("generation manifest identity differs");
            var input=PackInput.of(manifest,(entry,limit)->bytes(objects.resolve(entry.sha256()+".bin"),limit));found=compile(input.load(),digest);remember(digest,found);
        }return Optional.ofNullable(found.programs().get(id));
    }
    public synchronized int cachedGenerations(){return cache.size();}
}
