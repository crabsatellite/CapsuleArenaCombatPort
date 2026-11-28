package dev.capsulearena.battle;

import dev.capsulearena.combat.SourceLoadedTerrainClip;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Native policy hook for observed support loss on a Minecraft collision surface. */
final class ScriptBotFallEscape {
    private static final double UNITS=ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    record Intent(int status,Vec3 steering) {}
    private static final Intent NONE=new Intent(0,null), CONTINUE=new Intent(1,null);
    private BlockPos supportedBy;
    private Vec3 footing;
    private long sampledAt=-50, escapeUntil;

    Intent plan(UnitEntity unit,SourceMapSupports supports,double reserve,long now,
                boolean controlsAvailable,boolean mayMove,boolean jumpEnabled) {
        if(!controlsAvailable || (supports==null && !mayMove)) {
            supportedBy=null;
            escapeUntil=0;
            return NONE;
        }
        boolean grounded=unit.onGround();
        if (escapeUntil!=0) {
            if (!grounded && mayMove && now<escapeUntil) return CONTINUE;
            escapeUntil=0;
        }
        if(grounded) {
            if(now-sampledAt>=50) {
                sampledAt=now;
                sampleSupport(unit,supports);
            }
            return NONE;
        }
        if(!mayMove || supportedBy==null || now-sampledAt>350 || unit.getY()>=footing.y-1/UNITS) return NONE;
        if (supports!=null) {
            // The former support ray must miss outright. A substitute collider
            // under the same point still provides support after the old platform goes.
            if (!unit.level().hasChunkAt(BlockPos.containing(footing))
                    || supportRay(unit,footing,footing.y+12/UNITS,footing.y-12/UNITS).getType()==HitResult.Type.BLOCK)
                return NONE;
        } else if(!unit.level().hasChunkAt(supportedBy)
                || !unit.level().getBlockState(supportedBy).getCollisionShape(unit.level(),supportedBy).isEmpty()) return NONE;
        supportedBy=null;
        if(!jumpEnabled || unit.getBoostGauge()<=reserve*unit.getBoostSystem().getMaxBoost())return NONE;
        var here=unit.position();
        double bottom=Math.max(unit.level().getMinBuildHeight(),here.y-4096/UNITS);
        var below=floor(unit,here,here.y+1/UNITS,bottom);
        var landingBody=below==null ? here.with(net.minecraft.core.Direction.Axis.Y,bottom) : below;
        // On a placed map, even a fall with solid ground beneath it can enter an authored death zone.
        boolean authored=supports!=null || unit.hasSourceMapHazards();
        if (authored ? !unit.blocksSourceMapHazard(here,landingBody) : below!=null) return NONE;
        if (below!=null) bottom=below.y;
        var sphere=authored ? unit.sourceAiSceneSphere() : null;
        if (authored && sphere==null) return NONE;
        double nearest=Math.clamp((sphere==null ? unit.getBbWidth() : sphere.radiusBlocks()*2)*UNITS,40,130);
        int[][] directions={{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
        for (double span : new double[]{nearest,210,390}) {
            for(var direction : directions) {
                Vec3 offset=new Vec3(direction[0],0,direction[1]).normalize().scale(span/UNITS);
                Vec3 probe=here.add(offset);
                Vec3 landing=floor(unit,probe,here.y+60/UNITS,bottom);
                if(landing==null)continue;
                double lift=Math.max(here.y,landing.y+16/UNITS);
                if (sphere!=null) {
                    double side=sphere.radiusBlocks()*.5;
                    Vec3 foot=new Vec3(offset.z,0,-offset.x).normalize().scale(side);
                    var left=floor(unit,landing.add(foot),landing.y+16/UNITS,landing.y-16/UNITS);
                    var right=floor(unit,landing.subtract(foot),landing.y+16/UNITS,landing.y-16/UNITS);
                    if (left==null || right==null) continue;
                    lift=Math.max(lift,Math.max(left.y,right.y)+8/UNITS);
                }
                Vec3 steering=new Vec3(probe.x,lift,probe.z);
                Vec3 atHeight=new Vec3(here.x,lift,here.z);
                if(clear(unit,here,atHeight) && clear(unit,atHeight,steering) && clear(unit,steering,landing)) {
                    escapeUntil=now+1000;
                    return new Intent(2,steering);
                }
            }
        }
        return NONE;
    }

    private void sampleSupport(UnitEntity unit,SourceMapSupports supports) {
        supportedBy=null;
        var origin=unit.position();
        if (supports!=null) {
            var contact=unit.mainSupportingBlockPos.orElse(null);
            if (contact==null || !(unit.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
            var platform=supports.at(level,contact);
            if (platform==null) return;
            var hit=supportRay(unit,origin,origin.y+16/UNITS,origin.y-24/UNITS);
            if (hit.getType()!=HitResult.Type.BLOCK || !platform.equals(supports.at(level,hit.getBlockPos()))) return;
            supportedBy=contact;
            footing=hit.getLocation();
            return;
        }
        var block=BlockPos.containing(origin.x,origin.y-.05,origin.z);
        if (unit.level().hasChunkAt(block)
                && !unit.level().getBlockState(block).getCollisionShape(unit.level(),block).isEmpty()) {
            supportedBy=block;
            footing=origin;
        }
    }

    private static BlockHitResult supportRay(UnitEntity unit,Vec3 point,double top,double bottom) {
        return SourceLoadedTerrainClip.clip(unit.level(),new ClipContext(
                new Vec3(point.x,top,point.z),new Vec3(point.x,bottom,point.z),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,unit));
    }

    private static Vec3 floor(UnitEntity unit,Vec3 point,double top,double bottom) {
        if(top<=bottom || !unit.level().hasChunkAt(BlockPos.containing(point)))return null;
        var result=supportRay(unit,point,top,bottom);
        return result.getType()==HitResult.Type.BLOCK
                && unit.level().getFluidState(result.getBlockPos().above()).isEmpty()
                && !unit.level().getBlockState(result.getBlockPos()).is(BlockTags.FIRE)?result.getLocation():null;
    }

    private static boolean clear(UnitEntity unit,Vec3 from,Vec3 to) {
        if (unit.blocksSourceMapHazard(from,to)) return false;
        var body=unit.getBoundingBox();
        int steps=Math.max(1,(int)Math.ceil(from.distanceTo(to)*2));
        for(int i=0;i<=steps;i++) {
            var sample=body.move(from.lerp(to,(double)i/steps).subtract(unit.position()));
            if(!unit.level().getWorldBorder().isWithinBounds(sample)
                    || !unit.level().hasChunksAt(BlockPos.containing(sample.minX,sample.minY,sample.minZ),
                     BlockPos.containing(sample.maxX,sample.maxY,sample.maxZ))
                    || !unit.level().noCollision(unit,sample))return false;
        }
        return true;
    }
}
