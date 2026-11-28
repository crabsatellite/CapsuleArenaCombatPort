package dev.capsulearena.battle;

import dev.capsulearena.combat.SourceLoadedTerrainClip;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Incremental hide and peek sampling against loaded scene geometry. */
final class ScriptBotCover {
    private static final double UNITS=ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    record Result(boolean pending,Vec3 hide,Vec3 peek,int exposure) {}
    private int target, weapon, preferred, sample;
    private long started, lastSample=-1;
    private Vec3 hide, peek;
    private double score;

    Result observe(UnitEntity owner,int targetId,Vec3 targetPoint,int preferredSide,long now) {
        var slot=owner.getAttackFSM().getWeaponSlot(owner.getWeaponSlot());
        if(slot==null||!slot.isEnabled())return empty();
        if(lastSample==now)return new Result(true,null,null,0);
        var origin=owner.position();
        var center=owner.getSourceCombatOrigin();
        var toward=targetPoint.subtract(center).multiply(1,0,1);
        if(toward.length()*UNITS<100)return empty();
        var direction=toward.normalize();
        var side=new Vec3(-direction.z,0,direction.x);
        var muzzle=owner.aiMuzzleOrigin().subtract(origin);
        var half=owner.getBoundingBox();
        double width=Math.clamp(Math.max(half.getXsize(),half.getZsize())*.5,30/UNITS,160/UNITS);
        double height=Math.clamp(half.getYsize()*.4,30/UNITS,160/UNITS);
        var eyeOffset=center.subtract(origin);
        if(sample==0 || target!=targetId || weapon!=slot.getSourceWeaponId() || preferred!=preferredSide || now-started>500){
            target=targetId;weapon=slot.getSourceWeaponId();preferred=preferredSide;started=now;
            sample=0;hide=peek=null;score=Double.POSITIVE_INFINITY;
        }
        lastSample=now;
        int index=sample++, sign=index<3?-1:1, tucked=index%3;
        Vec3 candidateHide=origin.add(side.scale(sign*tucked*100/UNITS));
        if(BotNavigation.safeStep(owner,candidateHide,850/UNITS)
                && exposure(owner,targetPoint,candidateHide.add(eyeOffset),side,width,height)<=1) {
            for (int step=1;step<=5;step++) {
                Vec3 candidatePeek=candidateHide.add(side.scale(-sign*step*70/UNITS));
                if(!BotNavigation.safeStep(owner,candidatePeek,850/UNITS)
                        || !clear(owner,candidatePeek.add(muzzle),targetPoint))continue;
                int count=exposure(owner,targetPoint,candidatePeek.add(eyeOffset),side,width,height);
                if(count==0 || count>3)continue;
                double candidateScore=(candidateHide.distanceTo(origin)+candidatePeek.distanceTo(candidateHide))*UNITS*.05
                        +count*100+(preferred!=0&&preferred!=sign?15:0);
                if(candidateScore<score){score=candidateScore;hide=candidateHide;peek=candidatePeek;}
                break;
            }
        }
        if(sample<6)return new Result(true,null,null,0);
        sample=0;
        if(hide==null || hide.distanceTo(origin)*UNITS>500 || peek.distanceTo(origin)*UNITS>850
                || exposure(owner,targetPoint,hide.add(eyeOffset),side,width,height)>1
                || !clear(owner,peek.add(muzzle),targetPoint))return empty();
        int exposed=exposure(owner,targetPoint,peek.add(eyeOffset),side,width,height);
        return exposed>=1 && exposed<=3?new Result(false,hide,peek,exposed):empty();
    }

    private static Result empty(){ return new Result(false,null,null,0); }
    private static int exposure(UnitEntity owner,Vec3 threat,Vec3 center,Vec3 side,double width,double height){
        int seen=0;
        for(var offset:new Vec3[]{Vec3.ZERO,side.scale(width),side.scale(-width),new Vec3(0,height,0),new Vec3(0,-height,0)})
            if(clear(owner,threat,center.add(offset)))seen++;
        return seen;
    }
    private static boolean clear(UnitEntity owner,Vec3 from,Vec3 to) {
        var a=BlockPos.containing(Math.min(from.x,to.x),Math.min(from.y,to.y),Math.min(from.z,to.z));
        var b=BlockPos.containing(Math.max(from.x,to.x),Math.max(from.y,to.y),Math.max(from.z,to.z));
        return owner.level().hasChunksAt(a,b) && SourceLoadedTerrainClip.clip(owner.level(),
                new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,owner))
                .getType()==HitResult.Type.MISS;
    }
}
