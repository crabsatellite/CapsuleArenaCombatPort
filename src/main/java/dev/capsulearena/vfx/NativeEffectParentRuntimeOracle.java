package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeEffectParentOracle;
import java.nio.file.Path;

/** Actual effect accessors consumed by the renderer; root-alpha producer binding is not claimed. */
public final class NativeEffectParentRuntimeOracle {
    private NativeEffectParentRuntimeOracle(){}
    /** Actual model binding; calls are deliberately fenced before/after TruthUpdate.
     * Ordinary source world mapping is independent of production effect getters. */
    public static int verifyLiveNodeSampling()throws Exception{
        byte[] modelBytes=null,animationBytes;
        var packed=dev.capsulearena.content.ModelInputs.fromPacks("models/0209.mod","0209.mod");
        if(packed==null)try(var input=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0209.mod"))){modelBytes=input.readAllBytes();}
        try(var input=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/0645.ani"))){animationBytes=input.readAllBytes();}
        var model=new dev.capsulearena.client.model.BakedArenaModel(packed!=null?packed.geometry():dev.capsulearena.format.ZoaModParser.parse(modelBytes,"0209.mod"));
        var clip=new dev.capsulearena.client.animation.AnimationClip(dev.capsulearena.format.ZoaAniParser.parse(animationBytes,"0645.ani"));
        int cases=0;
        for(int mode=0;mode<3;mode++){
            var binding=new dev.capsulearena.client.animation.AnimationBinding(clip,model);
            var pose=new dev.capsulearena.client.animation.SkeletonPose(clip.getBoneCount());pose.computeFromClip(clip,0);binding.applyToModel(pose);
            var effect=new ArenaEffect(-9000-mode,-1,ArenaEffectDef.builder().sourcePath("explicit-live-node-world-cache").trailerFlag39(mode).build(),new Vec3(2,3,4));
            effect.tick(0);var first=effect.getFirstTruthUpdateSnapshot();
            float[] before=effect.sourceParticleFrame().world().clone();
            var ownerBefore=effect.sourceParticleFrame().owner();
            Vec3 local=new Vec3(1,2,3),rotation=new Vec3(17,29,-11),scale=new Vec3(.5,1.25,-.75),origin=new Vec3(20,4,30);
            effect.setSourceAttachmentTransform(local,rotation,scale);
            effect.attachToBone(binding,"booster_01",.15f,0,origin,35);
            effect.updateBoneTransform(origin,35);
            require(java.util.Arrays.equals(before,effect.sourceParticleFrame().world()),"attach/context/local setter sampled world before TruthUpdate mode="+mode);
            require(ownerBefore.equals(effect.sourceParticleFrame().owner()),"local particle owner changed before TruthUpdate mode="+mode);
            effect.forcedRestoreSourceController();
            require(java.util.Arrays.equals(before,effect.sourceParticleFrame().world()),"ForcedRestore cleared cached world before TruthUpdate mode="+mode);
            effect.tick(0);float[] a=effect.sourceParticleFrame().world().clone();
            var aOwner=effect.sourceParticleFrame().owner();
            compareWorld(a,liveWorld(binding,"booster_01",local,rotation,scale,origin,35),"initial attached sample mode="+mode);
            Vec3 nextLocal=new Vec3(-4,5,6),nextRotation=new Vec3(-13,7,41),nextScale=new Vec3(-.7,.3,1.5),nextOrigin=new Vec3(31,8,17);
            pose.computeFromClip(clip,7);binding.applyToModel(pose);
            effect.setSourceAttachmentTransform(nextLocal,nextRotation,nextScale);effect.updateBoneTransform(nextOrigin,91);
            require(java.util.Arrays.equals(a,effect.sourceParticleFrame().world()),"live node/local setters bypassed world cache mode="+mode);
            require(aOwner.equals(effect.sourceParticleFrame().owner()),"pending local setter bypassed committed owner mode="+mode);
            pose.computeFromClip(clip,9);binding.applyToModel(pose); // Later live pose, AFTER context publication.
            effect.tick(0);
            float[] b=effect.sourceParticleFrame().world().clone();
            if(mode==1){
                compareWorld(b,a,"Mode1 world lock");
                require(effect.sourceParticleFrame().owner().equals(new SourceParticleVelocityDirection.Vector(-4,5,6)),"Mode1 wrongly froze current LOCAL owner");
                effect.forcedRestoreSourceController();require(java.util.Arrays.equals(a,effect.sourceParticleFrame().world()),"restore eagerly resampled world");effect.tick(0);b=effect.sourceParticleFrame().world().clone();
                var committed=effect.sourceParticleFrame().owner();
                nextLocal=nextLocal.add(1,0,0);effect.setSourceAttachmentTransform(nextLocal,nextRotation,nextScale);
                effect.resetSourceController();
                compareWorld(effect.sourceParticleFrame().world(),b,"Reset retains committed world");
                require(effect.sourceParticleFrame().owner().equals(committed),"Reset erased committed owner");
                effect.tick(0);b=effect.sourceParticleFrame().world().clone();
            }
            compareWorld(b,liveWorld(binding,"booster_01",nextLocal,nextRotation,nextScale,nextOrigin,91),"updated attached sample mode="+mode);
            var expectedOwner=mode==2?new SourceParticleVelocityDirection.Vector(b[12],b[13],b[14]):new SourceParticleVelocityDirection.Vector((float)nextLocal.x,(float)nextLocal.y,(float)nextLocal.z);
            require(effect.sourceParticleFrame().owner().equals(expectedOwner),"post-Truth owner carrier differs mode="+mode);
            effect.detachFromBone();require(!effect.isBoneAttached(),"detach retained parent pointer");
            require(java.util.Arrays.equals(b,effect.sourceParticleFrame().world()),"detach copied local before TruthUpdate mode="+mode);
            effect.updateBoneTransform(new Vec3(500,600,700),170);effect.tick(0);
            if(mode==1){compareWorld(effect.sourceParticleFrame().world(),b,"latched world survives detach");effect.forcedRestoreSourceController();effect.tick(0);}
            float[] detached=effect.sourceParticleFrame().world().clone();
            compareWorld(detached,localMatrix(nextLocal,nextRotation,nextScale),"detached local sample mode="+mode);
            effect.attachToBone(binding,"booster_01",.15f,0,nextOrigin,91);effect.updateBoneTransform(nextOrigin,91);
            require(java.util.Arrays.equals(detached,effect.sourceParticleFrame().world()),"reattach sampled before TruthUpdate");
            effect.tick(0);
            if(mode==1){compareWorld(effect.sourceParticleFrame().world(),detached,"Mode1 survives ordinary reparent");effect.forcedRestoreSourceController();effect.tick(0);}
            compareWorld(effect.sourceParticleFrame().world(),liveWorld(binding,"booster_01",nextLocal,nextRotation,nextScale,nextOrigin,91),"reattached live sample mode="+mode);
            require(first==effect.getFirstTruthUpdateSnapshot(),"parent/restore transaction replayed first Init");cases++;
        }
        // Released constructor effects author a new free-scene matrix; an old
        // node offset/model scale must not be applied a second time.
        var binding=new dev.capsulearena.client.animation.AnimationBinding(clip,model);
        var pose=new dev.capsulearena.client.animation.SkeletonPose(clip.getBoneCount());pose.computeFromClip(clip,4);binding.applyToModel(pose);
        var released=new ArenaEffect(-9010,-1,ArenaEffectDef.builder().sourcePath("explicit-released-free-transform").build(),Vec3.ZERO);
        released.setSourceAttachmentTransform(new Vec3(1,2,3),new Vec3(17,29,-11),new Vec3(.5,1.25,-.75));
        released.attachToBone(binding,"booster_01",.15f,0,new Vec3(20,4,30),35);released.tick(0);
        float[] attached=released.sourceParticleFrame().world().clone();released.detachFromBone();
        released.setWorldBasis(new Vec3(-1,0,0),new Vec3(0,1,0),new Vec3(0,0,1));released.setPosition(new Vec3(10,11,12));released.setScale(1f/40);
        compareWorld(released.sourceParticleFrame().world(),attached,"free release must remain pending");
        released.tick(0);float[] free=SourceSpriteGeometry.identity();free[0]=-1;free[10]=-1;free[12]=400;free[13]=440;free[14]=-480;
        compareWorld(released.sourceParticleFrame().world(),free,"released explicit free scene, no double old parent");
        Vec3 reparentOrigin=new Vec3(31,8,17);
        released.attachToBone(binding,"booster_01",.15f,0,reparentOrigin,91);
        compareWorld(released.sourceParticleFrame().world(),free,"released free local reattach remains pending");
        pose.computeFromClip(clip,9);binding.applyToModel(pose);released.tick(0);
        compareWorld(released.sourceParticleFrame().world(),liveWorld(binding,"booster_01",free,reparentOrigin,91),
                "reattach retains the newly authored free local matrix, not stale OBS SQT");
        require(released.sourceParticleFrame().owner().equals(new SourceParticleVelocityDirection.Vector(400,440,-480)),
                "reattached free local owner must retain the last explicit native translation");
        Vec3 replacement=new Vec3(2,-3,4);
        released.setSourceAttachmentTransform(replacement,Vec3.ZERO,new Vec3(1,1,1));released.tick(0);
        compareWorld(released.sourceParticleFrame().world(),liveWorld(binding,"booster_01",replacement,Vec3.ZERO,new Vec3(1,1,1),reparentOrigin,91),
                "explicit OBS SQT replaces the released free local matrix");cases++;
        var extra=new ArenaEffect(-9011,-1,ArenaEffectDef.builder().sourcePath("explicit-live-node-extra-parent-root").build(),Vec3.ZERO);
        Vec3 p=new Vec3(1,2,3),r=new Vec3(17,29,-11),s=new Vec3(.5,1.25,-.75);
        extra.setSourceAttachmentTransform(p,r,s);extra.attachToBone(binding,"booster_01",.15f,0,Vec3.ZERO,0);
        float[] root=new org.joml.Matrix4f().rotateY(.4f).rotateX(-.2f).scale(.15f).setTranslation(20,4,30).get(new float[16]);
        extra.setSourceParentRenderRoot(root);pose.computeFromClip(clip,9);binding.applyToModel(pose);extra.tick(0);
        float[] nativeNode=SourceEffectParentState.multiply(localMatrix(p,r,s),binding.getSourceNodeWorldTMExact("booster_01"));
        float[] expected=SourceSpriteGeometry.identity();
        var matrix=new org.joml.Matrix4f().set(root);
        for(int axis=0;axis<4;axis++){
            var value=new org.joml.Vector3f(nativeNode[axis*4],nativeNode[axis*4+1],-nativeNode[axis*4+2]);
            if(axis==3)value.mulPosition(matrix);else value.mulDirection(matrix);
            expected[axis*4]=value.x*40;expected[axis*4+1]=value.y*40;expected[axis*4+2]=-value.z*40;
        }
        compareWorld(extra.sourceParticleFrame().world(),expected,"extra parent root with a late live node");cases++;
        return cases;
    }
    private static float[] localMatrix(Vec3 position,Vec3 rotation,Vec3 scale){
        float[] local=SourceSpriteGeometry.identity();
        for(int axis=0;axis<3;axis++){
            var v=SourceObsAttachmentTransform.transform(axis==0?(float)scale.x:0,axis==1?(float)scale.y:0,axis==2?(float)scale.z:0,(float)rotation.x,(float)rotation.y,(float)rotation.z);
            local[axis*4]=v.x();local[axis*4+1]=v.y();local[axis*4+2]=v.z();
        }
        local[12]=(float)position.x;local[13]=(float)position.y;local[14]=(float)position.z;return local;
    }
    private static float[] liveWorld(dev.capsulearena.client.animation.AnimationBinding binding,String node,Vec3 local,Vec3 rotation,Vec3 scale,Vec3 origin,float yaw){
        return liveWorld(binding,node,localMatrix(local,rotation,scale),origin,yaw);
    }
    private static float[] liveWorld(dev.capsulearena.client.animation.AnimationBinding binding,String node,float[] local,Vec3 origin,float yaw){
        float[] parent=binding.getSourceNodeWorldTMExact(node);require(parent!=null,"exact literal parent node missing");
        float[] source=SourceEffectParentState.multiply(local,parent),world=SourceSpriteGeometry.identity();
        // The host parent root and matrix operations are float32, not a
        // double analytic rotation rounded only at the end. Preserve those
        // independently specified operation boundaries; keep the strict
        // existing comparison threshold rather than loosening it for large
        // released-local translations.
        float c=(float)Math.cos(Math.toRadians(-yaw)),s=(float)Math.sin(Math.toRadians(-yaw));
        float[] root={.15f*c,0,-.15f*s,0,0,.15f,0,0,.15f*s,0,.15f*c,0,
                (float)origin.x,(float)origin.y,(float)origin.z,1};
        for(int row=0;row<4;row++)for(int col=0;col<4;col++){
            float sum=0;
            for(int k=0;k<4;k++){
                float value=source[row*4+k];
                if((row==2)!=(k==2))value=-value;
                sum+=value*root[k*4+col];
            }
            world[row*4+col]=col<3?sum*((row==2)!=(col==2)?-40:40):sum;
        }
        return world;
    }
    private static void compareWorld(float[] actual,float[] expected,String label){for(int n=0;n<16;n++)require(Float.isFinite(actual[n])&&Math.abs(actual[n]-expected[n])<.0003f,label+" matrix="+n+" actual="+actual[n]+" expected="+expected[n]);}
    private static void require(boolean value,String label){if(!value)throw new IllegalStateException(label);}
    public static Result verify(Path root)throws Exception{
        ArenaEffect effect=null;int count=0,points=0;double maximum=0;
        Vec3[] locals={Vec3.ZERO,new Vec3(1,0,0),new Vec3(0,1,0),new Vec3(0,0,1),new Vec3(.5,-1,2)};
        for(String[] r:NativeEffectParentOracle.rows(root)){
            int mode=Integer.parseInt(r[1]),chain=Integer.parseInt(r[2]),step=Integer.parseInt(r[6]);
            if(step==0) {
                effect=new ArenaEffect(1,-1,ArenaEffectDef.builder().sourcePath("supplied-native-parent").trailerFlag39(mode).build(),Vec3.ZERO);
                // Select the existing model-local owner carrier; the world
                // matrix is separately supplied below just like the POD's
                // parent callback. This is not a CModel lifetime/scene oracle.
                effect.supplyNativeLocalOwnerForOracle(Vec3.ZERO);
            }
            if(r[4].equals("1")&&step==3)effect.clearSourceWorldTransformSnapshot();
            // Supply the effect's LOCAL translation separately from its
            // composed world matrix, exactly as the original POD record does.
            effect.supplyNativeLocalOwnerForOracle(new Vec3(1+step,2-step,3+step*2));
            float[] live=NativeEffectParentOracle.candidateWorld(chain,step);
            effect.setPosition(new Vec3(live[12]/40.,live[13]/40.,-live[14]/40.));
            effect.setWorldBasis(new Vec3(live[0],live[1],-live[2]),new Vec3(live[4],live[5],-live[6]),new Vec3(live[8],live[9],-live[10]));
            effect.setScale(1f/40);effect.tick(.016f);
            var owner=effect.sourceParticleFrame().owner();
            double ownerError=Math.max(Math.abs(owner.x()-NativeEffectParentOracle.f(r[11])),
                    Math.max(Math.abs(owner.y()-NativeEffectParentOracle.f(r[12])),Math.abs(owner.z()-NativeEffectParentOracle.f(r[13]))))/40;
            maximum=Math.max(maximum,ownerError);
            if(!Double.isFinite(maximum)||maximum>1e-6)throw new IllegalStateException("actual particle owner producer mismatch mode="+mode+" chain="+chain+" step="+step+" owner="+owner+" errorBlocks="+ownerError);
            for(Vec3 local:locals){
                float x=(float)local.x/40,y=(float)local.y/40,z=(float)local.z/40;
                Vec3 actual=effect.getInterpolatedPosition(1).add(effect.transformLocalVectorX(x,y,z),effect.transformLocalVectorY(x,y,z),effect.transformLocalVectorZ(x,y,z));
                double[] expected=new double[3];
                for(int axis=0;axis<3;axis++)expected[axis]=(NativeEffectParentOracle.f(r[31+axis])+local.x*NativeEffectParentOracle.f(r[19+axis])
                        +local.y*NativeEffectParentOracle.f(r[23+axis])+local.z*NativeEffectParentOracle.f(r[27+axis]))/40.;
                expected[2]=-expected[2];
                maximum=Math.max(maximum,Math.max(Math.abs(actual.x-expected[0]),Math.max(Math.abs(actual.y-expected[1]),Math.abs(actual.z-expected[2]))));
                if(!Double.isFinite(maximum)||maximum>1e-6)throw new IllegalStateException("actual effect parent transform mismatch mode="+mode+" chain="+chain+" step="+step+" point="+local+" error="+maximum);
                points++;
            }
            count++;
        }
        return new Result(count,points,maximum);
    }
    public record Result(int samples,int points,double maximumErrorBlocks){}

    /** Packaged emitter plus supplied mode-1 parent: Reset is not destruction or ForcedRestore. */
    public static void verifyWeaponSelectionReset() throws Exception {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0020.zfx");
        try (var input = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (input == null) throw new IllegalStateException("missing reset fixture effect");
            var original = ZfxParser.parse(input, path);
            var definition = ArenaEffectDef.builder().sourcePath(original.sourcePath)
                    .addEmitter(original.emitters.getFirst()).trailerFlag39(1).build();
            var effect = new ArenaEffect(91, 7, definition, new Vec3(1, 2, 3));
            effect.setSourceControllerPersistent(true);
            for (int i = 0; i < 8; i++) effect.tick(.016f);
            var emitter = effect.getEmitters().getFirst();
            if (effect.activeParticleCount() <= 0) throw new IllegalStateException("reset fixture never emitted");
            effect.setPosition(new Vec3(10, 20, 30));
            effect.tick(.016f);
            if (!new Vec3(1, 2, 3).equals(effect.getInterpolatedPosition(1)))
                throw new IllegalStateException("fixture mode-1 matrix was not latched");
            int resets = emitter.getSourceResetCount();
            float fraction = emitter.getSpawnAccumulator(), autoTime = effect.getSourceEffectAutoResetTime();
            effect.resetSourceController();
            if(!new Vec3(1,2,3).equals(effect.getPosition()))
                throw new IllegalStateException("Reset erased cached world before next TruthUpdate");
            if (effect.getEmitters().getFirst() != emitter || effect.activeParticleCount() != 0
                    || emitter.getHighWaterMark() != 0 || emitter.getSourceResetCount() != resets + 1
                    || effect.getSourceExplicitResetCount() != 1 || emitter.getSpawnAccumulator() != fraction
                    || effect.getSourceEffectAutoResetTime() != autoTime
                    || !effect.isSourceControllerPersistent() || effect.isStopped())
                throw new IllegalStateException("native Reset identity/ring/fraction/flags drift");
            effect.tick(.016f);
            if (!new Vec3(10, 20, 30).equals(effect.getInterpolatedPosition(1)))
                throw new IllegalStateException("Reset did not re-latch on next source update");
            // Reset retains the fractional spawn remainder; it does NOT force
            // a new particle on the next frame. Bound waiting by this emitter's
            // actual initial delay and source initial birth rate.
            float rate = emitter.def.spawnRateForHighWater(0);
            if (!(rate > 0)) throw new IllegalStateException("fixture has no positive initial birth rate");
            int birthWindow = (int)Math.ceil(Math.max(0, emitter.getSourceInitialDelay()) / .016f)
                    + (int)Math.ceil(1 / (rate * .016f)) + 1;
            for (int i = 0; i < birthWindow && effect.activeParticleCount() == 0; i++) effect.tick(.016f);
            if (effect.activeParticleCount() == 0)
                throw new IllegalStateException("Reset failed to re-emit in source-rate birth window");
            effect.stop();
            effect.resetSourceController();
            if (!effect.isStopped()) throw new IllegalStateException("Reset wrongly restored forced-end flags");
        }
    }
}
