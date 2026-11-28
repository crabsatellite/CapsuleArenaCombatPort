package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HudLayoutTest {
    private static FolderPack pack()throws Exception{return FolderPack.load(Path.of("../content-protocol/examples/workshop"));}
    @Test void fourAspectsAndFractionBoundariesKeepSharedContainersGlyphsAndRepeatedSlotAlignmentWithoutAdvancingTheActor()throws Exception{
        var pack=pack();var program=ActorProgram.single(ActorAssembly.standard(pack,new ContentId("example:workshop_scout")));var actor=new ActorExecution(program);var owner=actor.view();var layout=program.initial().hud();assertNotNull(layout);
        for(int[] size:List.of(new int[]{960,540},new int[]{1024,640},new int[]{840,360},new int[]{640,480}))for(float health:new float[]{0,60,120}){
            var input=ActorHudInputs.from(program,owner,health,120,List.of("1","2"),"Left Shift");assertTrue(input.actor().flags().containsKey("actor.guarding"));assertFalse(input.actor().flags().get("actor.guarding"));assertEquals(0d,input.actor().numbers().get("guard.maximum"));var guarded=new ActorExecution.View(owner.step(),owner.selected(),owner.actionEpoch(),owner.actionWeapon(),owner.action(),owner.locomotion(),owner.locomotionStart(),owner.gauge(),owner.magazines(),owner.velocity(),owner.stopped(),owner.forms(),new ActorExecution.CombatState(0,1,null,null,true,4),owner.models(),owner.trails());assertTrue(ActorHudInputs.from(program,guarded,health,120,List.of("1","2"),"Left Shift").actor().flags().get("actor.guarding"));var frame=layout.compose(input,size[0],size[1]);assertEquals(frame,layout.compose(input,size[0],size[1]));assertEquals(owner,actor.view());
            assertEquals(Integer.toString((int)health),frame.text().get("vitals/0/current"));assertEquals("8",frame.text().get("weapons/0/ammo"));assertEquals("∞",frame.text().get("weapons/1/ammo"));assertEquals(1,frame.quads().stream().filter(q->q.element().equals("selected")).map(HudLayout.Quad::repeat).distinct().count());
            var fills=frame.quads().stream().filter(q->q.element().equals("health_fill")).toList();assertEquals(health==0?0:1,fills.size());var box=frame.panels().get("vitals/0");double x0=Math.round(box.x()+14*frame.scale()),x1=Math.round(box.x()+14*frame.scale()+292*frame.scale()*health/120);if(health>0){assertEquals(x0,fills.getFirst().x0());assertEquals(x1,fills.getFirst().x1());}
            for(var q:frame.quads()){var parent=frame.panels().get(q.panel()+"/"+q.repeat());assertTrue(q.x0()>=parent.x()&&q.x1()<=parent.x()+parent.width()&&q.y0()>=parent.y()&&q.y1()<=parent.y()+parent.height());assertTrue(q.u0()>=0&&q.u1()<=1&&q.v0()>=0&&q.v1()<=1);}
            var first=frame.panels().get("weapons/0");var second=frame.panels().get("weapons/1");assertEquals(size[0]/2d,(first.x()+second.x()+second.width())/2,1);
        }
    }
    @Test void actualMagazineRecoverySelectionAndUnregisteredChannelsRemainExplicitAndReadOnly()throws Exception{
        var pack=pack();var program=ActorProgram.single(ActorAssembly.standard(pack,new ContentId("example:workshop_scout")));var actor=new ActorExecution(program);boolean sawRecovery=false,sawCooldown=false;
        for(int step=0;step<12;step++){actor.advance(new ActorExecution.Input(0,0,0,false,false,step<2,0),true);var frozen=actor.checkpoint();var input=ActorHudInputs.from(program,frozen,73,120,List.of("1","2"),"Left Shift");var frame=program.initial().hud().compose(input,960,540);assertEquals(frozen,actor.view());sawRecovery|=input.weapons().getFirst().flags().get("weapon.recovering");sawCooldown|=input.weapons().getFirst().flags().get("weapon.cooling_down");assertEquals(Integer.toString(frozen.magazines().getFirst().ammo()),frame.text().get("weapons/0/ammo"));}
        assertTrue(sawRecovery);assertTrue(sawCooldown);var hud=program.initial().hud().document();var signals=new ArrayList<>(hud.signals());signals.add(new HudDocument.Signal("unknown.source_status",HudDocument.Type.NUMBER,HudDocument.Scope.ACTOR));var unsupported=new HudDocument(hud.id(),hud.canvas(),signals,hud.fonts(),hud.panels());assertThrows(IllegalArgumentException.class,()->ActorHudInputs.validate(unsupported));
        assertThrows(IllegalArgumentException.class,()->new HudLayout.Values(Map.of("bad",Double.NaN),Map.of(),Map.of()));assertThrows(IllegalArgumentException.class,()->program.initial().hud().compose(new HudLayout.Inputs(new HudLayout.Values(Map.of(),Map.of(),Map.of()),List.of()),960,540));
    }
    @Test void worldPanelUsesTheSameTypedHealthSignalAndProducesOnlyDeclaredSpriteQuads()throws Exception{
        var pack=pack();var program=ActorProgram.single(ActorAssembly.standard(pack,new ContentId("example:workshop_scout")));var hud=program.initial().hud().document();var vitals=hud.panels().stream().filter(p->p.id().equals("vitals")).findFirst().orElseThrow();var sprites=vitals.elements().stream().filter(e->e instanceof HudDocument.Sprite).toList();var worldPanel=new HudDocument.Panel("world_vitals",HudDocument.Scope.ACTOR,List.of(0d,0d),List.of(0d,0d),new HudDocument.Rect(0,0,320,70),List.of(0d,0d),false,sprites);var worldHud=new HudDocument(hud.id(),hud.canvas(),hud.signals(),hud.fonts(),List.of(worldPanel),new HudDocument.World("world_vitals","hud.health",0,3,0,.01,96,"camera"));var layout=new HudLayout(worldHud,pack.textures());var actor=new ActorExecution(program);var input=ActorHudInputs.from(program,actor.view(),60,120,List.of("1","2"),"Left Shift");var screen=layout.compose(input,960,540);assertTrue(screen.quads().stream().noneMatch(q->q.panel().equals("world_vitals")));var frame=layout.composeWorld(input);assertEquals("world_vitals",frame.world().panel());assertTrue(frame.quads().stream().allMatch(q->q.panel().equals("world_vitals")));assertTrue(frame.quads().stream().anyMatch(q->q.element().equals("health_fill")));assertEquals(actor.view(),actor.checkpoint());
    }
}
