package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActorFormsTest {
    private FolderPack pack()throws Exception{return FolderPack.load(Path.of("../content-protocol/examples/workshop"));}
    private ActorProgram program()throws Exception{return new ActorProgram(pack(),new ContentId("example:workshop_morph"));}
    private ActorExecution.Input idle(){return ActorExecution.Input.idle(0);}
    private int complete(ActorExecution actor){int steps=0;while(!actor.view().forms().edge().isEmpty()){assertTrue(actor.advance(new ActorExecution.Input(1,1,0,true,true,true,1),true).deliveries().isEmpty());if(++steps>30)fail("authored transform did not finish");}return steps;}
    private void shot(ActorExecution actor){var events=new ArrayList<ActorExecution.Delivery>();events.addAll(actor.advance(new ActorExecution.Input(0,0,0,false,false,true,0),true).deliveries());for(int i=1;i<6;i++)events.addAll(actor.advance(idle(),true).deliveries());assertEquals(1,events.size());}
    @Test void entryReleaseAndLatchedVisualUseOneClockAndKeepBothResourceBanks()throws Exception{
        var program=program();var actor=new ActorExecution(program);shot(actor);assertEquals(7,actor.view().magazines().getFirst().ammo());
        assertTrue(actor.requestForm("toggle"));assertFalse(actor.requestForm("toggle"));assertEquals("siege",actor.view().forms().form());assertEquals(80,actor.view().gauge());assertEquals(3,actor.view().magazines().getFirst().ammo());
        var start=program.appearance(actor.view(),0);assertEquals("example:workshop_siege_model",program.visual(actor.view()).model().id().value());assertEquals(14,complete(actor));
        assertNotEquals(start.pose().nodes().get("panel_left"),program.appearance(actor.view(),0).pose().nodes().get("panel_left"));assertEquals(7,actor.view().forms().banks().get("scout").getFirst().ammo());assertEquals(18,actor.view().forms().banks().get("scout").getFirst().accumulator());
        var open=program.appearance(actor.view(),0).pose();var left=open.nodes().get("panel_left");var right=open.nodes().get("panel_right");
        assertTrue(left.get(12)-.65*left.get(4)<-.9&&right.get(12)-.65*right.get(4)>.9,"authored panels unfold outward, not into the chassis");
        shot(actor);assertEquals(2,actor.view().magazines().getFirst().ammo());assertTrue(actor.requestForm("toggle"));assertEquals("siege",actor.view().forms().form());assertEquals("example:workshop_siege_model",program.visual(actor.view()).model().id().value());
        var frozen=actor.view();for(int i=0;i<50;i++)program.appearance(frozen,.5);assertEquals(frozen,actor.view(),"render cannot advance/commit/refill");assertEquals(14,complete(actor));
        assertEquals("scout",actor.view().forms().form());assertEquals(8,actor.view().magazines().getFirst().ammo());assertEquals(2,actor.view().forms().banks().get("siege").getFirst().ammo());assertEquals(80,actor.view().gauge(),"return cannot refill gauge");assertEquals(0,actor.view().selected());
    }
    @Test void restoreResumesTheLatchedClockAndInterruptionCommitsWithoutReplay()throws Exception{
        var program=program();var actor=new ActorExecution(program);assertTrue(actor.requestForm("toggle"));complete(actor);assertTrue(actor.requestForm("toggle"));
        for(int i=0;i<5;i++)actor.advance(idle(),true);var snapshot=actor.view();var restored=new ActorExecution(program);restored.restore(snapshot);
        assertEquals(snapshot,restored.view());assertEquals(actor.advance(idle(),true),restored.advance(idle(),true));
        restored.stop();assertEquals("scout",restored.view().forms().form());assertTrue(restored.view().forms().edge().isEmpty());assertFalse(restored.requestForm("toggle"));
        var stopped=restored.view();for(int i=0;i<10;i++)assertTrue(restored.advance(new ActorExecution.Input(1,0,0,true,true,true,0),true).deliveries().isEmpty());assertEquals(stopped,restored.view());
        var badBanks=new TreeMap<>(snapshot.forms().banks());badBanks.put("scout",List.of());var invalid=new ActorExecution.Forms(snapshot.forms().form(),snapshot.forms().epoch(),snapshot.forms().edge(),snapshot.forms().transition(),badBanks);
        assertThrows(IllegalArgumentException.class,()->actor.restore(new ActorExecution.View(snapshot.step(),snapshot.selected(),snapshot.actionEpoch(),snapshot.actionWeapon(),snapshot.action(),snapshot.locomotion(),snapshot.locomotionStart(),snapshot.gauge(),snapshot.magazines(),snapshot.velocity(),false,invalid)));
    }
    @Test void oneWayTargetsAndUnsupportedClockConsumersHaveNoFallback()throws Exception{
        var pack=pack();var program=new ActorProgram(pack,new ContentId("example:workshop_oneway"));var actor=new ActorExecution(program);assertTrue(actor.requestForm("toggle"));
        var blocked=new ActorExecution(program);shot(blocked);var beforeRefusal=blocked.view();assertFalse(blocked.requestForm("toggle"));assertEquals(beforeRefusal,blocked.view(),"admission refusal cannot spend/refill/commit/advance");
        for(int i=0;i<24;i++)blocked.advance(idle(),true);assertTrue(blocked.requestForm("toggle"),"natural magazine recovery must open the declared condition");
        actor.advance(idle(),true);assertEquals(3,actor.view().forms().transition().step());
        for(int i=1;i<4;i++)actor.advance(idle(),true);var frozen=actor.view();assertEquals(12,frozen.forms().transition().step());
        var expected=program.visual(frozen).transitionAppearance("unfold",13.25/60.0);
        assertEquals(expected.pose().nodes().get("panel_left").get(0),program.appearance(frozen,.5).pose().nodes().get("panel_left").get(0),1e-6,"render projection must execute the mid-host-step rate change");
        assertEquals(frozen,actor.view(),"projection cannot advance the owner");
        assertThrows(IllegalArgumentException.class,()->program.appearance(frozen,1.01));
        var restored=new ActorExecution(program);restored.restore(frozen);assertEquals(actor.advance(idle(),true),restored.advance(idle(),true));
        assertEquals(15,actor.view().forms().transition().step());assertEquals(14,actor.view().forms().transition().frame(),1e-5);assertEquals(10,complete(actor));
        assertFalse(actor.requestForm("toggle"));assertEquals(1,actor.view().forms().epoch());
        var wrongTime=new HashMap<>(pack.actions());var subclock=wrongTime.get(new ContentId("example:workshop_form_substeps"));wrongTime.put(subclock.id(),new ActionDocument(subclock.id(),subclock.terminalFrame(),new ActionDocument.Timing(.05f,60,65536),subclock.controls()));
        var mismatched=new FolderPack(pack.manifest(),pack.models(),pack.animations(),pack.presentations(),pack.poses(),pack.textures(),wrongTime,pack.weapons(),pack.actors(),pack.assemblies(),pack.formSets(),pack.reactions(),pack.effects(),pack.audio(),pack.cues(),pack.rigs(),pack.modelRigs(),pack.huds(),pack.trails(),pack.materialPrograms());
        assertThrows(IllegalArgumentException.class,()->new ActorProgram(mismatched,new ContentId("example:workshop_oneway")));
        var actions=new HashMap<>(pack.actions());var clock=actions.get(new ContentId("example:workshop_form_clock"));actions.put(clock.id(),new ActionDocument(clock.id(),clock.terminalFrame(),clock.timing(),List.of(new ActionDocument.Gate(1,0,2,true))));
        var invalid=new FolderPack(pack.manifest(),pack.models(),pack.animations(),pack.presentations(),pack.poses(),pack.textures(),actions,pack.weapons(),pack.actors(),pack.assemblies(),pack.formSets(),pack.reactions(),pack.effects(),pack.audio(),pack.cues(),pack.rigs(),pack.modelRigs(),pack.huds(),pack.trails(),pack.materialPrograms());
        assertThrows(IllegalArgumentException.class,()->new ActorProgram(invalid,new ContentId("example:workshop_morph")));
    }
    @Test void declaredHealthGateUsesExplicitHostVitalsWithoutAnotherExecutionOwner()throws Exception{
        var pack=pack();var source=pack.formSets().get(new ContentId("example:workshop_oneway"));var old=source.edges().getFirst();
        var gated=new FormSetDocument.Edge(old.id(),old.from(),old.to(),old.trigger(),old.visual(),old.pose(),old.clock(),old.commit(),old.initialRate(),old.coastingRetention(),old.clockAdvancesPerStep(),new FormAdmission(List.of(new FormAdmission.HealthPercentBelow(50))));
        var forms=new HashMap<>(pack.formSets());forms.put(source.id(),new FormSetDocument(source.id(),source.initial(),source.forms(),List.of(gated),source.pools(),source.vitals()));
        var modified=new FolderPack(pack.manifest(),pack.models(),pack.animations(),pack.presentations(),pack.poses(),pack.textures(),pack.actions(),pack.weapons(),pack.actors(),pack.assemblies(),forms,pack.reactions(),pack.effects(),pack.audio(),pack.cues(),pack.rigs(),pack.modelRigs(),pack.huds(),pack.trails(),pack.materialPrograms());
        var actor=new ActorExecution(new ActorProgram(modified,source.id()));var before=actor.view();assertFalse(actor.requestForm("toggle"));assertFalse(actor.requestForm("toggle",new dev.combatcontent.bridge.FormAdmissions.Vitals(50,100)));assertEquals(before,actor.view());
        assertTrue(actor.requestForm("toggle",new dev.combatcontent.bridge.FormAdmissions.Vitals(Math.nextDown(50f),100)));assertEquals(0,actor.view().forms().transition().step());
    }
}
