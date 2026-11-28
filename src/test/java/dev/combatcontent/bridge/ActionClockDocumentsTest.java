package dev.combatcontent.bridge;

import dev.combatcontent.protocol.*;
import dev.combatcontent.kernel.SampledActionClock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ActionClockDocumentsTest {
    @TempDir Path directory;
    @Test void importedOriginalActionPackExecutesSignalsThroughTheActualSharedKernel()throws Exception{
        var bytes=Files.readAllBytes(Path.of("framework/content-protocol/examples/action-training/training.caction.json"));var action=ActionDocument.decode(bytes);
        Files.write(directory.resolve("training.caction.json"),bytes);
        Files.write(directory.resolve("pack.json"),new PackManifest(new ContentId("example:training_pack"),"LicenseRef-Private-Original-Example",List.of(new PackManifest.Entry(action.id(),"action","training.caction.json",FolderPack.sha256(bytes)))).encode());
        var imported=FolderPack.load(directory).actions().get(action.id());var clock=new SampledActionClock<>(ActionClockDocuments.definition(imported),1);
        var delivered=new ArrayList<ActionDocument.Signal>();
        for(int i=0;i<7;i++)for(var c:clock.advance().applied())if(c.payload() instanceof ActionDocument.Signal s)delivered.add(s);
        assertEquals(List.of(new ContentId("example:contact"),new ContentId("example:recover")),delivered.stream().map(ActionDocument.Signal::event).toList());
        assertEquals(12f,delivered.getFirst().parameters().get("damage"));assertEquals(.25f,delivered.getFirst().parameters().get("distance_blocks"));
        assertEquals(3f,clock.snapshot().frame());assertEquals(7,clock.snapshot().step());
    }
}
