package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import dev.combatcontent.kernel.ReactionTimeline;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RetainedStatusTest {
    private FolderPack pack()throws Exception{return FolderPack.load(Path.of("../content-protocol/examples/workshop"));}
    private ActorExecution.Input idle(){return ActorExecution.Input.idle(0);}
    @Test void formReplacementKeepsIndependentStatusAndStrictDeadlineWithoutRearmingOrOverwritingTheForm()throws Exception{
        var definition=new ActorProgram(pack(),new ContentId("example:workshop_retained_forms"));var actor=new ActorExecution(definition);
        actor.applyImpact(new Impact("",3),true,()->ActorExecution.DamageResult.APPLIED);actor.advance(idle(),true);actor.advance(idle(),true);int since=actor.view().combat().status().since();
        assertTrue(actor.requestForm("toggle"));assertNull(actor.view().combat().reaction());assertEquals(ReactionTimeline.Stage.DETACHED,actor.view().combat().status().phase());assertEquals("siege",actor.view().forms().form());assertFalse(actor.damageAllowed(true));
        while(actor.view().step()<8)actor.advance(idle(),true);var point=actor.view();var copy=new ActorExecution(definition);copy.restore(point);assertEquals(point,copy.view());
        while(actor.view().step()<18){assertEquals(actor.advance(idle(),true),copy.advance(idle(),true));assertEquals(since,actor.view().combat().status().since());}
        assertNotNull(actor.view().combat().status());assertFalse(actor.damageAllowed(true));assertTrue(actor.transforming());
        assertEquals(actor.advance(idle(),true),copy.advance(idle(),true));assertNull(actor.view().combat().status());assertTrue(actor.damageAllowed(true));assertTrue(actor.transforming(),"NORMAL must not replace the current form animation");
        for(int i=0;i<100&&actor.transforming();i++)actor.advance(idle(),true);assertFalse(actor.transforming());assertEquals("siege",actor.view().forms().form());

        // Declaring a retained status in another form must not change the
        // complete pre-existing cancel-policy lifecycle of the active form.
        var input=PackInput.directory(Path.of("../content-protocol/examples/workshop"));var pack=input.load();var id=new ContentId("example:workshop_reactive_forms");var graph=pack.formSets().get(id);var forms=new TreeMap<>(graph.forms());forms.put("reserve",new ContentId("example:workshop_retained"));
        var mixed=new FormSetDocument(id,graph.initial(),forms,graph.edges(),graph.pools(),graph.vitals());var entries=pack.manifest().entries().stream().map(e->e.id().equals(id)?new PackManifest.Entry(e.id(),e.kind(),e.path(),FolderPack.sha256(mixed.encode())):e).toList();
        var selected=PackInput.of(new PackManifest(pack.manifest().id(),pack.manifest().license(),entries),(e,limit)->e.id().equals(id)?mixed.encode():input.read(e)).load();
        var original=new ActorExecution(ActorAssembly.standard(pack,new ContentId("example:workshop_reactive")));var withRetainedForm=new ActorExecution(new ActorProgram(selected,id));boolean sawTail=false;
        for(var owner:List.of(original,withRetainedForm))assertTrue(owner.applyImpact(new Impact("",3),true,()->ActorExecution.DamageResult.APPLIED).accepted());
        for(int i=0;i<100;i++){original.advance(idle(),true);withRetainedForm.advance(idle(),true);assertEquals(original.view().combat().reaction(),withRetainedForm.view().combat().reaction());assertEquals(original.damageAllowed(true),withRetainedForm.damageAllowed(true));if(original.view().combat().reaction()!=null&&original.view().combat().reaction().state().stage()==ReactionTimeline.Stage.TAIL)sawTail=true;}
        assertTrue(sawTail,"the comparison must exercise the protected cancel-policy tail");assertNull(withRetainedForm.view().combat().reaction());
    }
    @Test void externalClockAdmissionAndSharedSnapshotAreExplicitAndNormalNeverCancelsOwnedMovement()throws Exception{
        var definition=ActorProgram.single(ActorAssembly.standard(pack(),new ContentId("example:workshop_retained_epoch")));var actor=new ActorExecution(definition);var before=actor.view();
        assertFalse(actor.applyImpact(new Impact("",3),true,()->{fail("missing clock reached damage");return ActorExecution.DamageResult.APPLIED;}).accepted());assertEquals(before,actor.view());
        actor.applyImpact(new Impact("",3),true,new ActorExecution.Clocks(100),()->ActorExecution.DamageResult.APPLIED);actor.advance(idle(),true,new ActorExecution.Clocks(105),d->{},d->{});assertNotNull(actor.view().combat().status());
        var snapshot=actor.view();var copy=new ActorExecution(definition);copy.restore(snapshot);assertEquals(snapshot,copy.view());assertThrows(NullPointerException.class,()->actor.advance(idle(),true));assertEquals(snapshot,actor.view());
        var s=snapshot.combat().status();var badStatus=new ActorExecution.RetainedStatus(s.assembly(),s.role(),s.epoch(),s.since(),s.phase(),new ReactionTimeline.StatusState(s.clock().counter()+1,s.clock().tail(),s.clock().normalRequested()));
        var bad=new ActorExecution.View(snapshot.step(),snapshot.selected(),snapshot.actionEpoch(),snapshot.actionWeapon(),snapshot.action(),snapshot.locomotion(),snapshot.locomotionStart(),snapshot.gauge(),snapshot.magazines(),snapshot.velocity(),snapshot.stopped(),snapshot.forms(),new ActorExecution.CombatState(snapshot.combat().pressure(),snapshot.combat().epoch(),snapshot.combat().reaction(),badStatus));
        assertThrows(IllegalArgumentException.class,()->copy.restore(bad));assertEquals(snapshot,copy.view());
        actor.advance(idle(),true,new ActorExecution.Clocks(106),d->{},d->{});assertNull(actor.view().combat().status());assertNotNull(actor.view().combat().reaction());assertTrue(actor.movementLocked());assertTrue(actor.damageAllowed(true));actor.stop();assertNull(actor.view().combat().status());assertNull(actor.view().combat().reaction());
    }
}
