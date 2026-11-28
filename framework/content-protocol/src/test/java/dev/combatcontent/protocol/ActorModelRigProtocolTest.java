package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ActorModelRigProtocolTest {
    @Test void declaredRigAssemblyClosesThroughAllTransportsAndRejectsMissingWrongOrUnsupportedBindings()throws Exception{
        var p=FolderPack.load(Path.of("examples/workshop"));var a=p.assemblies().get(new ContentId("example:workshop_ordered_scout"));assertEquals(a,AssemblyDocument.decode(a.encode()));assertEquals(6,com.google.gson.JsonParser.parseString(new String(a.encode())).getAsJsonObject().get("version").getAsInt());
        assertEquals(p,PackInput.canonical(p).load());var rig=p.modelRigs().get(a.modelEvaluation().rig());rig.bind(p.models().get(p.presentations().get(a.presentation()).model()));assertEquals("blade",rig.nodes().getFirst().id());
        assertThrows(IllegalArgumentException.class,()->new AssemblyDocument.ModelEvaluation(rig.id(),0,"post_motion_before_sampled_release","current_control_prediction"));assertThrows(IllegalArgumentException.class,()->new AssemblyDocument.ModelEvaluation(rig.id(),3,"render","current_control_prediction"));
        var missing=new AssemblyDocument(a.id(),a.actor(),a.presentation(),a.locomotion(),a.idle(),a.moving(),a.boost(),a.defaultWeapon(),a.weapons(),a.combat(),new AssemblyDocument.ModelEvaluation(new ContentId("author:missing"),3,"post_motion_before_sampled_release","current_control_prediction"));assertThrows(IllegalArgumentException.class,()->missing.bind(p));
    }
}
