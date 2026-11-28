package dev.capsulearena.combat;

import dev.capsulearena.animation.obs.SourceObsFrameQuery;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.animation.SourceAnimationWrapperState;
import dev.capsulearena.client.animation.SourceModelAnimationPartition;
import dev.capsulearena.client.animation.SourceModelSlotPlayback;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.ModelInputs;
import dev.capsulearena.content.PrivateContentStreams;
import dev.capsulearena.data.SourceFixedAnimationInputs;
import dev.capsulearena.format.ZoaModParser;
import dev.combatcontent.protocol.FolderPack;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;

/** Server model pose for actors without a renderer. The retained clock supplies both raw slots. */
final class SourceRetainedRangedPose {
    private record Animation(AnimationClip clip, SkeletonPose pose, AnimationBinding binding) {}

    private final String form;
    private final SourceModelActionCatalog catalog;
    private final BakedArenaModel model;
    private final SourceModelAnimationPartition.Mask partition;
    private final LinkedHashMap<Integer,Animation> animations = new LinkedHashMap<>(8,.75f,true);
    private AnimationBinding evaluated;
    private float[][] world;
    private float[][] sqt;
    private SourceModelSlotPlayback.Model raw;
    private List<SourceModelSlotPlayback.Receipt> receipts = List.of();

    SourceRetainedRangedPose(String form, SourceModelActionCatalog catalog) {
        this.form=form;
        this.catalog=catalog;
        String modelId=catalog.bindings().getFirst().model();
        try {
            var packed=ModelInputs.fromPacks("models/"+modelId+".mod",modelId);
            model=new BakedArenaModel(packed!=null?packed.geometry():
                    ZoaModParser.parse(read(catalog.modelResourcePath(),16*1024*1024),modelId));
        } catch(IOException failure) {
            throw new IllegalStateException("Retained combat model is unavailable",failure);
        }
        partition=SourceModelAnimationPartition.forUnit(form,model.getAllBones().stream()
                .map(bone->new SourceModelAnimationPartition.Node(bone.name,bone.parentIdx)).toList());
        var initial=AnimationBinding.sourceModelLoadedPose(model);
        world=initial.copyCurrentWorldPose();
        sqt=initial.copyCurrentSourceSqtPose();
    }

    void advance(SourceAnimationWrapperState.State state) {
        raw=state.raw();
        receipts=state.lists().normal();
        if(receipts.isEmpty())return;
        var primary=raw.split()?raw.primary():raw.single();
        var secondary=raw.split()?raw.secondary():primary;
        if(primary.animation()<0 || secondary.animation()<0)
            throw new IllegalStateException("Retained combat pose lacks an admitted raw slot");
        var main=animation(primary.animation());
        main.pose().computeFromClip(main.clip(),primary.frame());
        var binding=main.binding();
        binding.restoreCurrentSourceSqtPose(sqt);
        float primaryWeight=blend(primary);
        if(raw.split() && partition.enabled()) {
            var lower=animation(secondary.animation());
            SkeletonPose lowerPose=main==lower && primary.frame()!=secondary.frame()
                    ? new SkeletonPose(lower.clip().getBoneCount()):lower.pose();
            lowerPose.computeFromClip(lower.clip(),secondary.frame());
            float secondaryWeight=blend(secondary);
            binding.applyPartitionToModel(main.pose(),lower.clip(),lowerPose,partition,world,
                    primaryWeight<1?sqt:null,primaryWeight,secondaryWeight<1?sqt:null,secondaryWeight);
        } else {
            binding.applyTransitionToModel(main.pose(),world,primaryWeight<1?sqt:null,primaryWeight);
        }
        evaluated=binding;
        world=binding.copyCurrentWorldPose();
        sqt=binding.copyCurrentSourceSqtPose();
    }

    SourceOrdinaryRangedPose.Sample release(SourceActionTiming.Profile profile, SourceActionTiming.Message message,
            int weapon, int slot, List<String> nodes, int entity, int ammo, float scale, float yaw, float floor) {
        if(evaluated==null || raw==null)return null;
        var action=catalog.action(profile.action());
        if(action==null || !action.profile().equals(profile))return null;
        var primary=raw.split()?raw.primary():raw.single();
        if(primary.animation()!=action.rawIndex() || receipts.stream().noneMatch(receipt->
                receipt.handle()==primary.handle() && receipt.action().equals(profile.action())
                        && SourceObsFrameQuery.includes(message.frame(),receipt.previousFrame(),receipt.frame(),receipt.terminalFrame())))
            return null;
        var members=new java.util.ArrayList<SourceOrdinaryRangedPose.Member>(nodes.size());
        boolean directional=SourceRangedLaunchProfile.usesNodeDirection(weapon);
        for(int member=0;member<nodes.size();member++) {
            String node=nodes.get(member);
            float[] matrix=evaluated.getSourceNodeWorldTMExact(node);
            if(matrix==null){
                if(catalog.hasSourceNodeExact(node))throw new IllegalStateException("Existing retained node has no pose: "+node);
                members.add(new SourceOrdinaryRangedPose.Member(member,node,0,true,null));
                continue;
            }
            var position=SourceOrdinaryRangedPose.worldPosition(matrix,scale,yaw,floor);
            var direction=directional?SourceRangedAimRuntime.namedNodeDirection(matrix,yaw):SourceRangedAimRuntime.Vec3.ZERO;
            var secondary=directional?SourceRangedAimRuntime.namedNodeSecondary(matrix,yaw):SourceRangedAimRuntime.Vec3.ZERO;
            var pose=new SourceHardpointSnapshot(entity,form,slot,ammo,position.x(),position.y(),position.z(),
                    directional,direction.x(),direction.y(),direction.z(),directional,secondary.x(),secondary.y(),secondary.z());
            members.add(new SourceOrdinaryRangedPose.Member(member,node,0,false,pose));
        }
        return new SourceOrdinaryRangedPose.Sample(form,action.model(),action.animation(),message.sourceUpdate(),
                primary.frame(),raw.split() && partition.enabled(),members);
    }

    SourceRangedAimRuntime.Vec3 currentNode(String node,float scale,float yaw,float floor) {
        if (evaluated!=null) {
            float[] matrix=evaluated.getSourceNodeWorldTMExact(node);
            return matrix==null?null:SourceOrdinaryRangedPose.worldPosition(matrix,scale,yaw,floor);
        }
        var bones=model.getAllBones();
        for (int index=0;index<bones.size();index++) {
            if (bones.get(index).name.equals(node))
                return SourceOrdinaryRangedPose.worldPosition(world[index],scale,yaw,floor);
        }
        return null;
    }

    private Animation animation(int index) {
        var cached=animations.get(index);
        if(cached!=null)return cached;
        var action=catalog.rawIndex(index);
        if(action==null)throw new IllegalStateException("Unknown retained animation index "+index);
        try {
            byte[] bytes=read(action.animationResourcePath(),8*1024*1024);
            if(!FolderPack.sha256(bytes).equals(action.animationSha256()))
                throw new IllegalStateException("Retained animation hash changed: "+action.animation());
            var clip=new AnimationClip(SourceFixedAnimationInputs.decode("retained-release",
                    ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/"+action.animation()+".ani",
                    bytes,action.animation()).data());
            if(clip.getFrameCount()!=action.inclusiveFrames())
                throw new IllegalStateException("Retained animation frame count differs: "+action.animation());
            var animation=new Animation(clip,new SkeletonPose(clip.getBoneCount()),new AnimationBinding(clip,model));
            animations.put(index,animation);
            if(animations.size()>8)animations.pollFirstEntry();
            return animation;
        }catch(IOException failure){
            throw new IllegalStateException("Retained animation is unavailable",failure);
        }
    }

    private static float blend(SourceModelSlotPlayback.Slot slot) {
        return slot.blendSeconds()<=0?1:Math.clamp(slot.blendElapsed()/slot.blendSeconds(),0,1);
    }

    private static byte[] read(String path,int limit)throws IOException {
        try(var stream=PrivateContentStreams.open(path)) {
            if(stream==null)throw new IOException("Missing retained pose resource "+path);
            byte[] result=stream.readNBytes(limit+1);
            if(result.length>limit)throw new IOException("Retained pose resource exceeds limit "+path);
            return result;
        }
    }
}
