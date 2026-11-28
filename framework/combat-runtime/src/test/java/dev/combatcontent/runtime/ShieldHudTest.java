package dev.combatcontent.runtime;

import dev.combatcontent.protocol.ContentId;
import dev.combatcontent.protocol.FolderPack;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShieldHudTest {
    @Test void shieldInputsExposeTheAuthoritativeCapacityAndFraction() throws Exception {
        var pack=FolderPack.load(Path.of("../content-protocol/examples/workshop"));
        var program=ActorProgram.single(ActorAssembly.standard(pack,new ContentId("example:workshop_shielded")));
        var actor=new ActorExecution(program);
        var values=ActorHudInputs.from(program,actor.view(),120,120,List.of("1","2"),"Left Shift");
        assertEquals(40d,values.actor().numbers().get("shield.maximum"));
        assertEquals(40d,values.actor().numbers().get("shield.current"));
        assertEquals(1d,values.actor().numbers().get("shield.fraction"));
    }
}
