package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModelEffectTest {
    @Test void explicitAgeProjectionExpiresExactlyAndFeedbackDoesNotChangeCombat()throws Exception{
        var pack=FolderPack.load(Path.of("../content-protocol/examples/workshop"));var fx=new ModelEffect(pack,new ContentId("example:workshop_impact_pulse"));
        assertTrue(fx.sample(-.1).isEmpty());assertEquals(fx.sample(3.25),fx.sample(3.25));assertNotEquals(fx.sample(1).orElseThrow().pose(),fx.sample(9).orElseThrow().pose());assertTrue(fx.sample(17.999).isPresent());assertTrue(fx.sample(18).isEmpty());assertThrows(IllegalArgumentException.class,()->fx.sample(Double.NaN));
        var before=new ActorExecution(ActorAssembly.standard(pack,new ContentId("example:workshop_scout")));var after=new ActorExecution(ActorAssembly.standard(pack,new ContentId("example:workshop_feedback")));
        int original=0,withFeedback=0;
        for(int i=0;i<160;i++){var input=new ActorExecution.Input(i%9<4?1:-1,.5f,i*11,i%7<3,i%31==0,i%13<5,i%17==0?1:0);var a=before.advance(input,i%20<8);var b=after.advance(input,i%20<8);original+=a.deliveries().size();withFeedback+=b.deliveries().size();assertEquals(a.view(),b.view());assertEquals(a.displacement(),b.displacement());assertEquals(a.deliveries().size(),b.deliveries().size());}
        assertTrue(original>0);assertEquals(original,withFeedback);
    }
}
