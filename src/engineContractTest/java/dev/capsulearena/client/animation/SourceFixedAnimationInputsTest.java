package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.data.*;
import dev.capsulearena.format.*;
import dev.combatcontent.protocol.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceFixedAnimationInputsTest {
    @TempDir Path directory;
    private record Fixture(byte[] reference,SourceAssetIdentity identity,Map<String,byte[]> files,ClassLoader loader) { }
    private Fixture fixture()throws Exception{
        var source=SourceAniCurveInputsTest.source();var clip=SourceAniCurveInputsTest.document();byte[] reference=SourceAniLayout.encode(source,SourceAniCurveInputsTest.header(),SourceAniCurveInputsTest.aliases());
        var identity=SourceAssetIdentity.loadedBytes("source:animation.ani",reference,0);byte[] curves=clip.encode(),metadata=SourceAniRigProjection.metadata(source,clip).encode(),proof=SourceAniRigProjection.proof(reference);
        var index=SourceAniCurveInputsTest.rigIndex(identity,curves,metadata,proof);
        var files=Map.of((ContentIdentity.namespace()+":animation-curve-inputs.json"),index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),"author:clip.json",curves,"author:rig.json",metadata,"author:proof.json",proof);
        for(var file:files.entrySet()){var key=ResourceLocation.parse(file.getKey());Path path=directory.resolve("assets/"+key.getNamespace()+"/"+key.getPath());Files.createDirectories(path.getParent());Files.write(path,file.getValue());}
        ClassLoader loader=new ClassLoader(null){@Override public InputStream getResourceAsStream(String name){return name.equals("assets/source/animation.ani")?new ByteArrayInputStream(reference):null;}};
        return new Fixture(reference,identity,files,loader);
    }
    @Test void acceptedFixedSnapshotSurvivesDiskEditsWhileInvalidReplacementCannotPublish()throws Exception{
        var f=fixture();var fixed=SourceFixedAnimationInputs.fromDirectory(directory,f.loader());assertEquals(1,fixed.sources());assertTrue(fixed.bytes()>0);
        assertThrows(java.io.IOException.class,()->SourceFixedAnimationInputs.fromDirectory(directory,f.loader(),fixed.bytes()-1));
        assertEquals(fixed.bytes(),SourceFixedAnimationInputs.fromDirectory(directory,f.loader(),fixed.bytes()).bytes());
        assertThrows(IllegalArgumentException.class,()->SourceFixedAnimationInputs.fromDirectory(directory,f.loader(),256L*1024*1024+1));
        var before=fixed.decode(f.identity().resource(),f.reference(),"source.ani");assertNotNull(before.provenance());assertEquals(0,before.decoderCalls());
        Files.writeString(directory.resolve("assets/author/rig.json"),"broken");Files.delete(directory.resolve("assets/author/proof.json"));
        var after=fixed.decode(f.identity().resource(),f.reference(),"source.ani");assertEquals(before.provenance(),after.provenance());assertEquals(0,after.decoderCalls());
        assertThrows(Exception.class,()->SourceFixedAnimationInputs.fromDirectory(directory,f.loader()));
        assertEquals(0,fixed.decode(f.identity().resource(),f.reference(),"source.ani").decoderCalls());
    }
    @Test void fixedReferenceDomainAndEqualGenerationProviderSessionsNeverBorrowClientOrDiskOverrides()throws Exception{
        var f=fixture();Path fake=directory.resolve("assets/source/animation.ani");Files.createDirectories(fake.getParent());Files.write(fake,new byte[]{9,8,7});
        var fixed=SourceFixedAnimationInputs.fromDirectory(directory,f.loader());assertEquals(f.identity(),fixed.decode(f.identity().resource(),f.reference(),"source.ani").reference());
        var map=new HashMap<ResourceLocation,Resource>();f.files().forEach((k,v)->map.put(ResourceLocation.parse(k),new Resource(null,()->new ByteArrayInputStream(v))));
        var session=new SourceAniCurveInputs.Session();var client=ResourceProvider.fromMap(map);var empty=ResourceProvider.fromMap(Map.of());
        assertNotNull(session.selectRig(SourceMcAnimationInputs.adapt(client),f.identity(),f.reference(),"source.ani"));assertNull(session.selectRig(SourceMcAnimationInputs.adapt(empty),f.identity(),f.reference(),"source.ani"));
        assertEquals(1,session.decode(SourceMcAnimationInputs.adapt(empty),f.identity().resource(),f.reference(),"source.ani",0).decoderCalls());
        assertEquals(0,fixed.decode(f.identity().resource(),f.reference(),"source.ani").decoderCalls());
    }
}
