package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ActorExecutionTest {
    private FolderPack pack()throws Exception{return FolderPack.load(Path.of("../content-protocol/examples/workshop"));}
    private ActorAssembly assembly()throws Exception{return ActorAssembly.standard(pack(),new ContentId("example:workshop_scout"));}
    private ActorExecution.Input input(boolean fire,int selected){return new ActorExecution.Input(1,0,0,false,false,fire,selected);}
    @Test void realFileAssemblyExecutesHeldSignalsOnceAndSharesReadOnlyLayeredPoseSockets()throws Exception {
        var definition=assembly();var actor=new ActorExecution(definition);var deliveries=new ArrayList<ActorExecution.Delivery>();
        for(int step=0;step<10;step++)deliveries.addAll(actor.advance(input(true,0),true).deliveries());
        assertEquals(2,deliveries.size());assertEquals(2,deliveries.stream().map(ActorExecution.Delivery::epoch).distinct().count());assertEquals(6,actor.view().magazines().get(0).ammo());
        var before=actor.view();for(int i=0;i<100;i++)definition.appearance(actor.view(),.5);assertEquals(before,actor.view(),"render projection cannot consume actions/ammo/owner time");
        var appearance=definition.appearance(actor.view(),0);assertTrue(appearance.hidden().contains("blade"));assertFalse(appearance.hidden().contains("blaster"));
        assertEquals(appearance.pose().sockets().get("gun_muzzle"),appearance.sockets().get("primary.muzzle"));
        assertNotEquals(PoseSampler.bindPose(definition.model()).nodes().get("left_leg"),appearance.pose().nodes().get("left_leg"),"moving lower body survives active upper-body shot");
    }
    @Test void selectionAndRestoreKeepTheActualClockAndNeverReplayAlreadyConsumedDamage()throws Exception {
        var definition=assembly();var actor=new ActorExecution(definition);actor.advance(input(true,0),true);var point=actor.advance(input(false,1),true);
        assertEquals(1,point.deliveries().size());assertEquals(0,actor.view().actionWeapon());assertEquals(0,actor.view().selected(),"active action keeps its equipment");
        var restored=new ActorExecution(definition);restored.restore(actor.view());assertTrue(restored.advance(input(false,1),true).deliveries().isEmpty());
        for(int i=0;i<4;i++)restored.advance(input(false,1),true);
        assertEquals(1,restored.view().selected());var visual=definition.appearance(restored.view(),0);assertTrue(visual.hidden().contains("blaster"));assertFalse(visual.hidden().contains("blade"));
        restored.stop();var frozen=restored.view();for(int i=0;i<10;i++)assertTrue(restored.advance(input(true,0),true).deliveries().isEmpty());assertEquals(frozen,restored.view());
    }
    @Test void repeatedActionSignalsProduceOrderedMultiHitDeliveriesInOneEpoch()throws Exception {
        var source=pack();
        var actions=new java.util.HashMap<>(source.actions());
        var timing=new ActionDocument.Timing(.05f,20.0,65536);
        java.util.List<ActionDocument.Control> controls=java.util.List.of(
                new ActionDocument.Signal(1,0,new ContentId("core:deliver"),java.util.Map.of()),
                new ActionDocument.Signal(3,0,new ContentId("core:deliver"),java.util.Map.of()),
                new ActionDocument.Signal(5,0,new ContentId("core:deliver"),java.util.Map.of()));
        actions.put(new ContentId("example:workshop_cut_clock"),new ActionDocument(new ContentId("example:workshop_cut_clock"),6,timing,controls));
        var repeated=new FolderPack(source.manifest(),source.models(),source.animations(),source.presentations(),source.poses(),source.textures(),actions,source.weapons(),source.actors(),source.assemblies(),source.formSets(),source.reactions(),source.effects(),source.audio(),source.cues(),source.rigs(),source.modelRigs(),source.huds(),source.trails(),source.materialPrograms(),source.skins(),source.morphs());
        var actor=new ActorExecution(ActorAssembly.standard(repeated,new ContentId("example:workshop_brawler")));
        var deliveries=new ArrayList<ActorExecution.Delivery>();
        deliveries.addAll(actor.advance(input(true,1),true).deliveries());
        for(int step=0;step<6;step++)deliveries.addAll(actor.advance(input(false,1),true).deliveries());
        assertEquals(3,deliveries.size());
        assertEquals(1,deliveries.stream().map(ActorExecution.Delivery::epoch).distinct().count());
        assertEquals(java.util.List.of(0,0,0),deliveries.stream().map(ActorExecution.Delivery::ordinal).toList());
        assertTrue(deliveries.get(0).frame()<deliveries.get(1).frame()&&deliveries.get(1).frame()<deliveries.get(2).frame());
        assertEquals(3,deliveries.stream().map(ActorExecution.Delivery::marker).distinct().count());
        assertNull(actor.view().action());
    }
    @Test void capabilityResolutionAndSnapshotDomainsRefuseUnsupportedOrInvalidBehavior()throws Exception {
        var pack=pack();assertThrows(IllegalArgumentException.class,()->new ActorAssembly(pack,new ContentId("example:workshop_scout"),Set.of(),Set.of(ActorAssembly.FLAT)));
        var definition=assembly();var actor=new ActorExecution(definition);var v=actor.view();
        assertThrows(IllegalArgumentException.class,()->actor.restore(new ActorExecution.View(v.step(),99,v.actionEpoch(),v.actionWeapon(),v.action(),v.locomotion(),v.locomotionStart(),v.gauge(),v.magazines(),v.velocity(),false)));
        var boosted=actor.advance(new ActorExecution.Input(1,0,0,true,false,false,0),true);assertEquals(2,boosted.view().locomotion());assertTrue(boosted.view().gauge()<100);assertTrue(boosted.displacement().z()>0);
    }
}
