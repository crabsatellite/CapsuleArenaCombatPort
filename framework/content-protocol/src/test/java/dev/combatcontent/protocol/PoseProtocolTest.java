package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PoseProtocolTest {
    @TempDir Path directory;
    private static Path example(){return Path.of("examples/articulated-probe");}
    private static ModelDocument model()throws Exception{return ModelCodec.decode(Files.readAllBytes(example().resolve("models/probe.cmodel.json")));}
    private static PoseDocument pose(String name)throws Exception{return PoseDocument.decode(Files.readAllBytes(example().resolve("poses/"+name+".cpose.json")));}
    @Test void explicitLocalAndModelAffinesHaveDifferentParentRulesAndDoNotAlterAnimation()throws Exception{
        var model=model();var before=ModelCodec.encode(model);var local=pose("local");var absolute=pose("model");
        assertEquals(local,PoseDocument.decode(local.encode()));assertEquals(absolute,PoseDocument.decode(absolute.encode()));
        var a=PoseSampler.sample(model,local);var b=PoseSampler.sample(model,absolute);
        assertEquals(.83,a.sockets().get("tip").get(12),1e-6);assertEquals(.7,a.sockets().get("tip").get(13),1e-6);
        assertEquals(1,b.sockets().get("tip").get(12),1e-6);assertEquals(.9,b.sockets().get("tip").get(13),1e-6);
        assertEquals(.25,b.nodes().get("arm").get(4),0); // full shear survives without decomposition
        var empty=new AnimationDocument(new ContentId("example:bind"),model.id(),1,1,List.of(),List.of());
        assertEquals(PoseSampler.bindPose(model),PoseSampler.sample(model,empty,0));
        var clip=AnimationDocument.decode(Files.readAllBytes(example().resolve("animations/swing.canim.json")));
        assertEquals(1.8,PoseSampler.sample(model,clip,60).sockets().get("tip").get(13),1e-6);
        assertArrayEquals(before,ModelCodec.encode(model));assertThrows(UnsupportedOperationException.class,()->a.nodes().clear());
    }
    @Test void missingExtraDuplicateWrongModelAndNonAffinePosesAreErrors()throws Exception{
        var model=model();var p=pose("model");
        assertThrows(IllegalArgumentException.class,()->new PoseDocument(p.id(),p.model(),"world",p.nodes()));
        assertThrows(IllegalArgumentException.class,()->new PoseDocument(p.id(),p.model(),"model",List.of(p.nodes().get(0),p.nodes().get(0))));
        assertThrows(IllegalArgumentException.class,()->new PoseDocument(p.id(),p.model(),"model",p.nodes().subList(0,2)).bind(model));
        assertThrows(IllegalArgumentException.class,()->new PoseDocument(p.id(),new ContentId("other:model"),"model",p.nodes()).bind(model));
        var wrong=new ArrayList<>(p.nodes());wrong.set(0,new PoseDocument.NodePose("missing",ModelDocument.IDENTITY));
        assertThrows(IllegalArgumentException.class,()->new PoseDocument(p.id(),p.model(),"model",wrong).bind(model));
        var matrix=new ArrayList<>(ModelDocument.IDENTITY);matrix.set(15,0f);
        assertThrows(IllegalArgumentException.class,()->new PoseDocument.NodePose("root",matrix));
    }
    @Test void folderLinksPoseBeforeModelAndKeepsOlderConstructorsWorking()throws Exception{
        var p=pose("model");var model=model();byte[] a=p.encode(),b=ModelCodec.encode(model);
        Files.write(directory.resolve("pose.json"),a);Files.write(directory.resolve("model.json"),b);
        var entries=List.of(new PackManifest.Entry(p.id(),"pose","pose.json",FolderPack.sha256(a)),new PackManifest.Entry(model.id(),"model","model.json",FolderPack.sha256(b)));
        var manifest=new PackManifest(new ContentId("example:poses"),"LicenseRef-Private-Original-Example",entries);
        Files.write(directory.resolve("pack.json"),manifest.encode());var loaded=FolderPack.load(directory);
        assertEquals(p,loaded.poses().get(p.id()));assertEquals(1,loaded.models().size());
        assertThrows(IllegalArgumentException.class,()->new FolderPack(manifest,Map.of(model.id(),model),Map.of(),Map.of()));
        var old=new PackManifest(manifest.id(),manifest.license(),List.of(entries.get(1)));
        assertTrue(new FolderPack(old,Map.of(model.id(),model)).poses().isEmpty());
        assertTrue(new FolderPack(old,Map.of(model.id(),model),Map.of(),Map.of()).poses().isEmpty());
    }
}
