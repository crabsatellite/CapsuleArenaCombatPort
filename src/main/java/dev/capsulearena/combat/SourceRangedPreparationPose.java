package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.animation.SourceModelFloorAnchor;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import java.io.InputStream;
import java.util.*;

/** CPU current-node producer for the literal 6C0FB0 preparation handle.
 * C55FF0 -> BEAC90 empties raw animation slots before ChangeAni: no blend
 * from the prior ANI. Serialized CNode order is retained. A named node is
 * sampled at message1's source update, not the later MC tick fence or a
 * packet's last draw. This is not a complete original CModel/scene runtime. */
public final class SourceRangedPreparationPose {
    private SourceRangedPreparationPose(){}
    public record Sample(String model,String animation,String node,int sourceUpdate,float sourceFrame,
                         int precedingWorldLag,boolean nodeAbsent,float[] modelWorld){
        public Sample{modelWorld=modelWorld==null?null:modelWorld.clone();}
        @Override public float[] modelWorld(){return modelWorld==null?null:modelWorld.clone();}
    }
    private record Assets(BakedArenaModel model,AnimationClip clip){}
    private static final Map<String,Assets> CACHE=new LinkedHashMap<>(16,.75f,true);
    private static final int CACHE_LIMIT=4;
    /** Resource reload/test lifecycle hook; no entity state is retained here. */
    public static synchronized void clearCachedAssets(){CACHE.clear();}
    private static synchronized Assets assets(String model,String animation){
        if(!model.matches("[A-Za-z0-9_]+")||!animation.isEmpty()&&!animation.matches("[A-Za-z0-9_-]+"))throw new IllegalArgumentException("nonliteral pose asset id");
        String key=model+":"+animation;var found=CACHE.get(key);if(found!=null)return found;
        try{
            var packed=dev.capsulearena.content.ModelInputs.fromPacks("models/"+model+".mod",model);
            var baked=new BakedArenaModel(packed!=null?packed.geometry():ZoaModParser.parse(read("models/"+model+".mod",16*1024*1024),model));
            var clip=animation.isEmpty()?null:new AnimationClip(dev.capsulearena.data.SourceFixedAnimationInputs.decode("preparation",
                    (ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/")+animation+".ani",read("animations/"+animation+".ani",8*1024*1024),animation).data());
            found=new Assets(baked,clip);CACHE.put(key,found);
            while(CACHE.size()>CACHE_LIMIT)CACHE.remove(CACHE.keySet().iterator().next());
            return found;
        }catch(Exception error){throw new IllegalStateException("literal preparation pose asset unavailable: "+key,error);}
    }
    private static byte[] read(String path,int bound)throws Exception{
        try(InputStream in=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/")+path)){
            if(in==null)throw new IllegalStateException("missing "+path);
            byte[] bytes=in.readNBytes(bound+1);if(bytes.length>bound)throw new IllegalStateException("pose asset exceeds bound");return bytes;
        }
    }

    /** The first release uses the frame already advanced by that source update. A delay
     * following the release in OBS order can affect later updates only. */
    static SourceActionTiming.Plan releasePlan(SourceActionTiming.Profile control, int frames) {
        if (control == null) return null;
        boolean releaseReached = false;
        for (var event : control.controls()) {
            if (event.type() == 18 && !releaseReached) return null;
            if (event.type() == 12 && event.message() == 1) releaseReached = true;
        }
        if (!releaseReached) return null;
        var sampled = control.hasStopDelays()
                ? new SourceActionTiming.Profile(control.model(), control.action(), control.animation(),
                        control.controls().stream().filter(event -> event.type() != 18).toList())
                : control;
        var plan = SourceActionTiming.resolveSampled(sampled, frames, 1);
        return plan != null && plan.motions().isEmpty() && plan.messages().stream().anyMatch(message -> message.value() == 1)
                ? plan : null;
    }

    public static boolean supportsReleaseClock(SourceActionTiming.Profile control, int frames) {
        return releasePlan(control, frames) != null;
    }

    public static Sample sample(SourceActionTiming.Profile control,int frames,String node){
        Objects.requireNonNull(control);Objects.requireNonNull(node);
        var plan = releasePlan(control, frames);
        if (plan == null) throw new IllegalStateException("preparation pose requires unsupported clock/motion context");
        var a=assets(control.model(),control.animation());
        if(a.clip().getFrameCount()!=frames)throw new IllegalStateException("preparation ANI frame identity mismatch");
        var point=plan.messages().stream().filter(m->m.value()==1).findFirst().orElseThrow();
        var nodes=a.model().getAllBones();int index=-1;
        for(int i=0;i<nodes.size();i++)if(nodes.get(i).name.equals(node)){index=i;break;}
        float frame=plan.delayedFrameAtSourceUpdates(point.sourceUpdate());
        if(index<0)return new Sample(control.model(),control.animation(),node,point.sourceUpdate(),frame,0,true,null);
        int lag=0,current=index;var visited=new HashSet<Integer>();
        while(current>=0){
            if(current>=nodes.size()||!visited.add(current))throw new IllegalStateException("cyclic/invalid source node parent context");
            int parent=nodes.get(current).parentIdx;if(parent>current)lag++;current=parent;
        }
        // Every forward edge consumes the preceding update. After this many
        // updates, this ancestor chain cannot depend on a parked prior world.
        if(point.sourceUpdate()<=lag)throw new IllegalStateException("release requires preceding-action CNode world history");
        var binding=new AnimationBinding(a.clip(),a.model());var pose=new SkeletonPose(a.clip().getBoneCount());
        float[][] previous=null;
        for(int update=1;update<=point.sourceUpdate();update++){
            pose.computeFromClip(a.clip(),plan.delayedFrameAtSourceUpdates(update));
            binding.applyToModel(pose,previous);previous=binding.copyCurrentWorldPose();
        }
        var matrix=binding.getSourceNodeWorldTMExact(node);
        if(matrix==null)throw new IllegalStateException("existing exact source node lost its pose");
        for(float value:matrix)if(!Float.isFinite(value))throw new IllegalStateException("nonfinite preparation node pose");
        return new Sample(control.model(),control.animation(),node,point.sourceUpdate(),frame,lag,false,matrix);
    }
    public static float originFloor(String model,String idleAnimation){
        var a=assets(model,idleAnimation==null?"":idleAnimation);return SourceModelFloorAnchor.resolve(a.model(),a.clip()).minimumY();
    }
}
