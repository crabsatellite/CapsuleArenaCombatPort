package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalMaterialsTest {
    @Test void actorAndTimedEffectResolveSameImmutableProgramWithoutChangingCombatOrPose()throws Exception{
        var p=FolderPack.load(Path.of("../content-protocol/examples/workshop"));var original=ActorAssembly.standard(p,new ContentId("example:workshop_scout"));var styled=ActorAssembly.standard(p,new ContentId("example:workshop_surfaces"));assertNull(original.materialProgram());assertSame(p.materialPrograms().get(new ContentId("example:workshop_surface_layers")),styled.materialProgram());assertSame(styled.materialProgram(),new ModelEffect(p,new ContentId("example:workshop_surface_effect")).materialProgram());
        var a=new ActorExecution(original);var b=new ActorExecution(styled);for(int i=0;i<24;i++){var input=new ActorExecution.Input(1,.3f,i*7,i>8,false,i%8==0,i%16==0?1:0);var left=a.advance(input,true);var right=b.advance(input,true);assertEquals(left.view(),right.view());assertEquals(left.displacement(),right.displacement());assertEquals(left.deliveries().size(),right.deliveries().size());assertEquals(original.appearance(a.view(),.3),styled.appearance(b.view(),.3));}
    }
}
