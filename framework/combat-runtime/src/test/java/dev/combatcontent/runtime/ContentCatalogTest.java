package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ContentCatalogTest {
    @TempDir Path temporary;
    private PackInput original()throws IOException{return PackInput.directory(Path.of("../content-protocol/examples/workshop"));}
    private Map<String,byte[]> members(PackInput input)throws IOException{var data=new LinkedHashMap<String,byte[]>();for(var e:input.manifest().entries())data.put(e.path(),input.read(e));return data;}
    private PackInput changed(PackInput source,String path,byte[] value)throws IOException{
        var data=members(source);data.put(path,value);var entries=source.manifest().entries().stream().map(e->e.path().equals(path)?new PackManifest.Entry(e.id(),e.kind(),e.path(),FolderPack.sha256(value)):e).toList();
        return PackInput.selected(new PackManifest(source.manifest().id(),source.manifest().license(),entries).encode(),data);
    }
    private PackInput upgrade(PackInput source)throws IOException{
        var old=WeaponDocument.decode(members(source).get("gun.cweapon.json"));var replacement=new WeaponDocument(old.id(),22,old.reachBlocks(),old.capacity(),old.secondsPerStep(),old.cooldownSteps(),old.chainLength(),old.recovery());
        return changed(source,"gun.cweapon.json",replacement.encode());
    }
    private float damage(ContentCatalog.Entry entry){return entry.program().initial().weapons().getFirst().damage();}
    private ContentId scout(){return new ContentId("example:workshop_scout");}
    @Test void replacingCurrentRetainsExactGenerationsAndDeduplicatesRawMembers()throws Exception{
        var source=original();var first=source.digest();var catalog=new ContentCatalog(temporary,1);catalog.install(source,true);catalog.defaultProgram(scout(),false);var held=catalog.current(scout()).orElseThrow();
        long before;try(var files=Files.list(temporary.resolve("objects"))){before=files.count();}
        var next=upgrade(source);catalog.install(next,true);assertEquals(22,damage(catalog.current(scout()).orElseThrow()));assertEquals(12,damage(held));
        assertEquals(12,damage(catalog.exact(scout(),first).orElseThrow()));assertEquals(1,catalog.cachedGenerations());
        try(var files=Files.list(temporary.resolve("objects"))){assertEquals(before+1,files.count(),"unchanged art/documents must not be recopied per version");}
        var reopened=new ContentCatalog(temporary);assertEquals(scout(),reopened.defaultProgram().orElseThrow());assertEquals(next.digest(),reopened.current(scout()).orElseThrow().digest());assertEquals(12,damage(reopened.exact(scout(),first).orElseThrow()));
        reopened.install(source,false);assertEquals(next.digest(),reopened.current(scout()).orElseThrow().digest(),"bootstrap seed must not downgrade a selected generation");
    }
    @Test void moreThan64ProgramsAreCataloguedWithoutIncreasingParsedGenerationCache()throws Exception{
        var source=original();var data=members(source);var entries=new ArrayList<>(source.manifest().entries());var template=source.load().assemblies().get(scout());
        for(int i=0;i<80;i++){
            var id=new ContentId("original:machine_"+i);var assembly=new AssemblyDocument(id,template.actor(),template.presentation(),template.locomotion(),template.idle(),template.moving(),template.boost(),template.defaultWeapon(),template.weapons());
            byte[] bytes=assembly.encode();String path="additional/machine_"+i+".cassembly.json";data.put(path,bytes);entries.add(new PackManifest.Entry(id,"assembly",path,FolderPack.sha256(bytes)));
        }
        var input=PackInput.selected(new PackManifest(new ContentId("original:many"),source.manifest().license(),entries).encode(),data);var catalog=new ContentCatalog(temporary,1);catalog.install(input,true);
        int expected=source.load().assemblies().size()+source.load().formSets().size()+80;assertTrue(expected>64);assertEquals(expected,catalog.ids().size());assertEquals(1,catalog.cachedGenerations());var reopened=new ContentCatalog(temporary,1);assertEquals(expected,reopened.ids().size());assertEquals(0,reopened.cachedGenerations(),"listing metadata must not eagerly decode every model/program");assertTrue(reopened.current(new ContentId("original:machine_79")).isPresent());
    }
    @Test void interruptedInputCopyCannotPublishPartialAliasesOrOverwriteOldContent()throws Exception{
        var source=original();var catalog=new ContentCatalog(temporary);catalog.install(source,true);byte[] before=Files.readAllBytes(temporary.resolve("catalog.json"));var upgraded=upgrade(source);
        var entries=new ArrayList<>(upgraded.manifest().entries());entries.sort(Comparator.comparing(e->!e.path().equals("gun.cweapon.json")));var manifest=new PackManifest(upgraded.manifest().id(),upgraded.manifest().license(),entries);var reads=new AtomicInteger();
        var unstable=PackInput.of(manifest,(entry,limit)->{if(reads.incrementAndGet()>entries.size()+1)throw new IOException("source disappeared after validation");return upgraded.read(entry);});
        assertThrows(IOException.class,()->catalog.install(unstable,true));assertArrayEquals(before,Files.readAllBytes(temporary.resolve("catalog.json")));assertEquals(12,damage(new ContentCatalog(temporary).current(scout()).orElseThrow()));
        assertFalse(Files.exists(temporary.resolve("generations/"+unstable.digest()+".json")));try(var files=Files.list(temporary.resolve("temporary"))){assertEquals(0,files.count());}
    }
    @Test void corruptionAndConcurrentWritersRefuseRatherThanFallingBackToCurrent()throws Exception{
        var source=original();var catalog=new ContentCatalog(temporary);catalog.install(source,true);byte[] index=Files.readAllBytes(temporary.resolve("catalog.json"));
        try(var channel=FileChannel.open(temporary.resolve("catalog.lock"),StandardOpenOption.WRITE);var held=channel.lock()){
            assertThrows(IOException.class,()->new ContentCatalog(temporary).install(upgrade(source),true));assertArrayEquals(index,Files.readAllBytes(temporary.resolve("catalog.json")));
        }
        var manifest=temporary.resolve("generations/"+source.digest()+".json");byte[] original=Files.readAllBytes(manifest);Files.writeString(manifest,"{}");assertThrows(IllegalArgumentException.class,()->new ContentCatalog(temporary).exact(scout(),source.digest()));Files.write(manifest,original);
        var member=source.manifest().entries().getFirst();Files.writeString(temporary.resolve("objects/"+member.sha256()+".bin"),"tampered");assertThrows(IOException.class,()->new ContentCatalog(temporary).exact(scout(),source.digest()));
        assertThrows(IOException.class,()->new ContentCatalog(temporary).install(source,true));assertArrayEquals(index,Files.readAllBytes(temporary.resolve("catalog.json")));
    }
    @Test void exactNoncanonicalBytesAndSourceIndependenceSurviveReopening()throws Exception{
        var source=original();var raw=members(source).get("gun.cweapon.json");byte[] spaced=("\n  "+new String(raw,java.nio.charset.StandardCharsets.UTF_8)+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);var selected=changed(source,"gun.cweapon.json",spaced);
        var catalog=new ContentCatalog(temporary);catalog.install(selected,true);var gun=selected.manifest().entries().stream().filter(e->e.path().equals("gun.cweapon.json")).findFirst().orElseThrow();assertArrayEquals(spaced,Files.readAllBytes(temporary.resolve("objects/"+gun.sha256()+".bin")));
        assertThrows(IOException.class,()->PackInput.canonical(selected.load()).load(),"canonical reconstruction must not invent the original byte hash");assertEquals(12,damage(new ContentCatalog(temporary).current(scout()).orElseThrow()));
        assertThrows(IllegalArgumentException.class,()->catalog.defaultProgram(new ContentId("missing:default"),false));assertTrue(catalog.defaultProgram().isEmpty());
    }
    @Test void independentJvmReadsOldAndNewDefinitionsWithoutParentMemory()throws Exception{
        var source=original();var catalog=new ContentCatalog(temporary);catalog.install(source,true);var upgraded=upgrade(source);catalog.install(upgraded,true);
        var classes=List.of(ContentCatalogColdReader.class,ContentCatalog.class,PackInput.class,Class.forName("com.google.gson.Gson"),dev.combatcontent.kernel.SampledActionClock.class);var paths=new LinkedHashSet<String>();
        for(var type:classes)paths.add(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
        String executable=System.getProperty("os.name").startsWith("Windows")?"javaw.exe":"java";
        var process=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin",executable).toString(),"-Xmx128m","-XX:ActiveProcessorCount=2","-Djava.awt.headless=true","-cp",String.join(File.pathSeparator,paths),ContentCatalogColdReader.class.getName(),temporary.toString(),source.digest(),upgraded.digest()).redirectErrorStream(true).start();
        try{assertTrue(process.waitFor(15,TimeUnit.SECONDS),"independent reader deadline");String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);assertEquals(0,process.exitValue(),output);assertTrue(output.contains("COLD_CATALOG old=12.0 current=22.0"),output);}finally{if(process.isAlive())process.destroyForcibly().waitFor();}
    }
}
