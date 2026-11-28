package dev.capsulearena.client.render;

import java.util.*;
import net.minecraft.client.Minecraft;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.SpecialAttackPhase;

/** All-client replica of unconditional native target-model attachment calls.
 * Physics/AI anchors remain the server's separate cinematic-control contract. */
public final class SourceCinematicModelParenting {
    private SourceCinematicModelParenting() {}
    public record Binding(UnitEntity owner,int callPc,int sourceUpdate,String node) {}
    private static final Set<Integer> CHILD_RENDER=new HashSet<>();
    private static final Map<Integer,float[]> PARENT_MATRIX=new HashMap<>();
    private static final Map<Integer,Binding> FRAME_BINDINGS=new HashMap<>();
    private record RoleClock(dev.capsulearena.combat.SourceCinematicTimeline timeline,boolean local,boolean target){}
    private static final Map<RoleClock,List<dev.capsulearena.combat.SourceCinematicTimeline.TargetNodeCall>> ROLE_CACHE=new HashMap<>();
    public static void beginWorldFrame(){
        FRAME_BINDINGS.clear();var mc=Minecraft.getInstance();if(mc.level==null)return;
        for(var entity:mc.level.entitiesForRendering())if(entity instanceof UnitEntity owner&&!owner.isRemoved()&&owner.isAlive()
                &&owner.getSpecialAttackPhase()==SpecialAttackPhase.CINEMATIC&&mc.level.getEntity(owner.getSpecialPrimaryTargetId()) instanceof UnitEntity target){
            var clock=owner.getSourceCinematicClock();var def=owner.getUnitDefinition();if(clock==null||def==null)continue;
            var weapon=def.getCombatWeapon(3);if(weapon==null)continue;var base=weapon.getSourceCinematicTimeline(clock.initialRemainingTicks20());if(base==null)continue;
            boolean local=mc.player!=null&&mc.player.getVehicle()==owner,viewTarget=mc.player!=null&&mc.player.getVehicle()==target;
            var calls=ROLE_CACHE.computeIfAbsent(new RoleClock(base,local,viewTarget),key->key.timeline.targetNodesForRole(key.local,key.target));
            dev.capsulearena.combat.SourceCinematicTimeline.TargetNodeCall node=null;
            for(var call:calls){if(call.sourceUpdate()>clock.sourceUpdate())break;node=call;}
            if(node==null||!node.api().equals("AttachSpecialNode"))continue;
            var model=dev.capsulearena.client.model.ArenaModelManager.getModel(def.getModelLocation());if(model==null||!model.hasSourceNodeExact(node.node()))continue;
            FRAME_BINDINGS.put(target.getId(),new Binding(owner,node.callPc(),node.sourceUpdate(),node.node()));
        }
    }
    public static float[] parentMatrix(int id){return PARENT_MATRIX.get(id);}
    public static Binding binding(UnitEntity target){
        return FRAME_BINDINGS.get(target.getId());
    }
    public static List<UnitEntity> children(UnitEntity owner){
        var level=Minecraft.getInstance().level;if(level==null)return List.of();
        var out=new ArrayList<UnitEntity>();
        for(var entry:FRAME_BINDINGS.entrySet())if(entry.getValue().owner()==owner&&level.getEntity(entry.getKey()) instanceof UnitEntity target)out.add(target);
        return List.copyOf(out);
    }
    public static boolean inChildRender(int id){return CHILD_RENDER.contains(id);}
    public static AutoCloseable enter(int id,float[] matrix){if(!CHILD_RENDER.add(id))throw new IllegalStateException("cyclic cinematic model parenting");PARENT_MATRIX.put(id,matrix.clone());return ()->{CHILD_RENDER.remove(id);PARENT_MATRIX.remove(id);};}
}
