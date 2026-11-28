package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ActionProtocolTest {
    @TempDir Path temporary;
    private byte[] example()throws Exception{return Files.readAllBytes(Path.of("examples/action-training/training.caction.json"));}
    @Test void authoredActionRoundTripsExplicitTimingControlsAndImmutableFloatParameters()throws Exception{
        var doc=ActionDocument.decode(example());assertEquals(doc,ActionDocument.decode(doc.encode()));assertEquals(24,doc.timing().framesPerSecond());
        assertEquals(List.of(0,1,2,3),doc.controls().stream().map(ActionDocument.Control::frame).toList());
        assertEquals(.25f,((ActionDocument.Signal)doc.controls().get(1)).parameters().get("distance_blocks"));
        assertThrows(UnsupportedOperationException.class,()->((ActionDocument.Signal)doc.controls().get(1)).parameters().clear());
        var values=new HashMap<String,Float>();values.put("zero",-0f);values.put("tiny",Float.MIN_VALUE);
        var special=new ActionDocument(new ContentId("example:special"),1,doc.timing(),List.of(new ActionDocument.Signal(0,0,new ContentId("example:mark"),values)));
        values.clear();assertEquals(special,ActionDocument.decode(special.encode()));assertEquals(2,((ActionDocument.Signal)special.controls().getFirst()).parameters().size());
    }
    @Test void actionOnlyPackIsHashedLinkedAndRequiresNoModelOrOriginalFiles()throws Exception{
        var data=example();var doc=ActionDocument.decode(data);Files.write(temporary.resolve("training.caction.json"),data);
        assertEquals(doc,FolderPack.load(Path.of("examples/action-training")).actions().get(doc.id()));
        var manifest=new PackManifest(new ContentId("example:training_pack"),"LicenseRef-Private-Original-Example",List.of(new PackManifest.Entry(doc.id(),"action","training.caction.json",FolderPack.sha256(data))));
        Files.write(temporary.resolve("pack.json"),manifest.encode());var pack=FolderPack.load(temporary);
        assertEquals(Map.of(doc.id(),doc),pack.actions());assertTrue(pack.models().isEmpty());assertThrows(UnsupportedOperationException.class,()->pack.actions().clear());
        Files.writeString(temporary.resolve("training.caction.json"),"{}",StandardCharsets.UTF_8);assertThrows(java.io.IOException.class,()->FolderPack.load(temporary));
    }
    @Test void unknownVersionsFieldsKindsDuplicatesAndUnrepresentableDomainsAreRefused()throws Exception{
        var text=new String(example(),StandardCharsets.UTF_8);
        for(var bad:List.of(text.replace("\"version\": 1","\"version\": 2"),text.replace("\"terminalFrame\": 8","\"terminalFrame\": 8, \"source_opcode\": 17"),text.replace("\"kind\": \"rate\"","\"kind\": \"script\""),text.replace("\"value\": 2","\"value\": 2, \"value\": 3"),text.replace("\"steps\": 3","\"steps\": 256"),text.replace("\"secondsPerStep\": 0.020833334","\"secondsPerStep\": 0"),text.replace("\"damage\": 12","\"damage\": \"12\"")))assertThrows(IllegalArgumentException.class,()->ActionDocument.decode(bad.getBytes(StandardCharsets.UTF_8)));
        var t=ActionDocument.decode(example()).timing();assertThrows(IllegalArgumentException.class,()->new ActionDocument(new ContentId("example:bad"),1,t,List.of(new ActionDocument.Rate(0,0,1),new ActionDocument.Rate(0,0,2))));
        assertThrows(IllegalArgumentException.class,()->new ActionDocument.Timing(Float.MAX_VALUE,Double.MAX_VALUE,256));
    }
}
