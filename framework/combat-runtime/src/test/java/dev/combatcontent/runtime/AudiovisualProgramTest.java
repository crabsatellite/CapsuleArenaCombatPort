package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AudiovisualProgramTest {
    @Test void cueCompositionDoesNotAdvanceOrChangeTheCombatOwner()throws Exception{
        var pack=FolderPack.load(Path.of("../content-protocol/examples/workshop"));var cue=new FeedbackProgram(pack,new ContentId("example:workshop_release_cue"));assertEquals(1,cue.audio().channels());assertEquals("world_linear",cue.sound().spatial());assertTrue(cue.model().sample(13.99).isPresent());assertTrue(cue.model().sample(14).isEmpty());
        var old=new ActorExecution(ActorAssembly.standard(pack,new ContentId("example:workshop_feedback")));var av=new ActorExecution(ActorAssembly.standard(pack,new ContentId("example:workshop_audiovisual")));
        for(int i=0;i<160;i++){var input=new ActorExecution.Input(i%8<4?1:-1,.5f,i*9,i%10<3,i%31==0,i%13<6,i%17==0?1:0);var a=old.advance(input,i%20<8);var b=av.advance(input,i%20<8);assertEquals(a.view(),b.view());assertEquals(a.displacement(),b.displacement());assertEquals(a.deliveries().size(),b.deliveries().size());}
    }
    @Test void oneSharedAdmissionPreservesFutureIdentityAndMasksNestedUnownedCalls(){
        var reasons=new ArrayList<String>();HostPlaybackAdmission.Voice owner=reasons::add;var future=new CompletableFuture<String>();
        HostPlaybackAdmission.play(owner,()->{
            assertSame(future,HostPlaybackAdmission.observeBuffer(future));HostPlaybackAdmission.play(null,()->{assertNull(HostPlaybackAdmission.current());assertSame(future,HostPlaybackAdmission.observeBuffer(future));},()->false);assertSame(owner,HostPlaybackAdmission.current());
        },()->true);
        future.completeExceptionally(new IllegalStateException("fixture"));assertEquals(List.of("host-buffer-failed"),reasons);assertNull(HostPlaybackAdmission.current());
    }
}
