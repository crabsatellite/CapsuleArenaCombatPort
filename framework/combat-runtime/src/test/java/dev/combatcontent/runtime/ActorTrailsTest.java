package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActorTrailsTest {
    private ActorProgram program()throws Exception{return new ActorProgram(FolderPack.load(Path.of("../content-protocol/examples/workshop")),new ContentId("example:workshop_swordtrail_forms"));}
    private ActorExecution.Input input(boolean fire){return new ActorExecution.Input(0,0,0,false,false,fire,1);}
    private ActorTrails.Control control(ActorExecution a){return a.view().trails().values().iterator().next();}
    @Test void actualActionMarkersCostAndDeliverOnlyOnceAndCheckpointDoesNotReplay()throws Exception{
        var p=program();var actor=new ActorExecution(p);var deliveries=new ArrayList<ActorExecution.Delivery>();ActorExecution resumed=null;
        for(int i=0;i<10;i++){
            var step=actor.advance(input(i==0),true);deliveries.addAll(step.deliveries());if(resumed!=null)assertEquals(step,resumed.advance(input(false),true));
            var copy=new ActorExecution(p);copy.restore(actor.checkpoint());assertEquals(actor.view(),copy.view());if(i==1)resumed=copy;
        }
        assertEquals(1,deliveries.size());assertEquals(1,control(actor).playback().lastPlaySerial());assertFalse(control(actor).playback().playing());assertEquals(2,control(actor).playback().commandSerial());
        assertEquals(0,actor.view().magazines().get(1).ammo());assertNull(new ActorExecution(p.form("siege")).view().trails());
    }
    @Test void formAndExplicitStopCancelVisualOwnershipWithoutDeliveringAndRejectForgedLiveRestore()throws Exception{
        var p=program();var actor=new ActorExecution(p);assertTrue(actor.advance(input(true),true).deliveries().isEmpty());assertTrue(control(actor).playback().playing());
        var before=actor.checkpoint();assertFalse(actor.requestForm("toggle"),"trail support must not change existing action admission");assertEquals(before,actor.checkpoint());
        for(int i=0;i<6;i++)actor.advance(input(false),true);assertTrue(actor.requestForm("toggle"));assertFalse(control(actor).playback().playing());assertEquals(2,control(actor).playback().commandSerial());new ActorExecution(p).restore(actor.checkpoint());
        var stopped=new ActorExecution(p);stopped.restore(before);stopped.stop();assertFalse(control(stopped).playback().playing());assertTrue(stopped.advance(input(true),true).deliveries().isEmpty());new ActorExecution(p).restore(stopped.checkpoint());
        var invalid=new ActorExecution.View(before.step(),before.selected(),before.actionEpoch(),before.actionWeapon(),before.action(),before.locomotion(),before.locomotionStart(),before.gauge(),before.magazines(),before.velocity(),before.stopped(),before.forms(),before.combat(),before.models(),Map.of());
        var target=new ActorExecution(p);var initial=target.checkpoint();assertThrows(IllegalArgumentException.class,()->target.restore(invalid));assertEquals(initial,target.checkpoint());
    }
    @Test void visualSignalsDoNotSpendFiniteAmmoAndCannotReplaceAnActualDeliverySignal()throws Exception{
        var p=program().initial().pack();var source=p.assemblies().get(new ContentId("example:workshop_swordtrail"));var weapons=new ArrayList<>(source.weapons());var gun=weapons.getFirst();var blade=weapons.get(1);
        weapons.set(0,new AssemblyDocument.Weapon(gun.role(),blade.action(),gun.pose(),gun.nodes(),gun.muzzle(),gun.signal(),gun.handler(),gun.damageRule(),gun.projectileModel(),gun.projectileSpeed(),gun.lifetimeSteps(),gun.hiddenMeshes(),gun.guidance(),gun.impact(),gun.feedback(),blade.trails()));
        var changed=new AssemblyDocument(source.id(),source.actor(),source.presentation(),source.locomotion(),source.idle(),source.moving(),source.boost(),source.defaultWeapon(),weapons,source.combat(),source.modelEvaluation());var assemblies=new HashMap<>(p.assemblies());assemblies.put(changed.id(),changed);
        var pack=copy(p,assemblies,p.actions());var actor=new ActorExecution(ActorAssembly.standard(pack,changed.id()));int deliveries=0;for(int i=0;i<10;i++)deliveries+=actor.advance(new ActorExecution.Input(0,0,0,false,false,i==0,0),true).deliveries().size();assertEquals(1,deliveries);assertEquals(7,actor.view().magazines().getFirst().ammo());
        var actions=new HashMap<>(p.actions());var action=actions.get(blade.action());actions.put(action.id(),new ActionDocument(action.id(),action.terminalFrame(),action.timing(),action.controls().stream().filter(c->!(c instanceof ActionDocument.Signal s&&s.event().equals(gun.signal()))).toList()));
        assertThrows(IllegalArgumentException.class,()->ActorAssembly.standard(copy(p,assemblies,actions),changed.id()),"FX-only signals cannot qualify a damaging action");
    }
    private FolderPack copy(FolderPack p,Map<ContentId,AssemblyDocument> assemblies,Map<ContentId,ActionDocument> actions){return new FolderPack(p.manifest(),p.models(),p.animations(),p.presentations(),p.poses(),p.textures(),actions,p.weapons(),p.actors(),assemblies,p.formSets(),p.reactions(),p.effects(),p.audio(),p.cues(),p.rigs(),p.modelRigs(),p.huds(),p.trails(),p.materialPrograms());}
}
