package dev.capsulearena.client.renderer;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import com.mojang.math.Axis;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.ArenaTextureManager;
import dev.capsulearena.ModSounds;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationBindingCache;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.AnimationMixer;
import dev.capsulearena.client.animation.AnimationState;
import dev.capsulearena.client.animation.ArenaAnimationManager;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.render.ArenaVertexEmitter;
import dev.capsulearena.client.render.TextureResolver;
import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.animation.obs.ObsAnimationData;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.combat.SourceFunnelState;
import dev.capsulearena.combat.SourceProjectileVisualPlan;
import dev.capsulearena.combat.SourceRangedTracePlan;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectDef;
import dev.capsulearena.vfx.ArenaEffectManager;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/** Source projectile models, one-shot ranged-trace ZFX, and terrain decals. */
public final class ArenaProjectileRenderer extends EntityRenderer<ArenaProjectileEntity> {
    private static long renderedSourceModelDrawCount;
    private static int splitObsEffectCreates;
    private static int splitObsEffectReuses;
    private static int splitObsSoundEvents;
    private static int splitObsMaximumActiveEffects;
    private static final Map<Integer, FunnelAnimationState> FUNNEL_ANIMATIONS =
            new HashMap<>();
    private static final Map<Integer,Float> LAST_SUBMITTED_MODEL_SCALE=new HashMap<>();
    public record OptionalRibbonDraw(long sequence,int tick,String reason,String declaredTexture,int texturedQuads) { }
    private static final Map<Integer,OptionalRibbonDraw> OPTIONAL_RIBBON_DRAWS=new HashMap<>();
    private static long optionalRibbonSequence;
    public static OptionalRibbonDraw lastOptionalRibbonDraw(int entityId){return OPTIONAL_RIBBON_DRAWS.get(entityId);}
    private static void observeOptionalRibbon(ArenaProjectileEntity entity,String reason,String path,int quads){
        if(Boolean.getBoolean("capsulearena.tests.enabled"))OPTIONAL_RIBBON_DRAWS.put(entity.getId(),
                new OptionalRibbonDraw(++optionalRibbonSequence,entity.tickCount,reason,path,quads));
    }
    public record ModelScaleDraw(int entityId,int weaponId,float rawModelScale,float emittedEdgeScale,int tick) {}
    private static final Map<Integer,ModelScaleDraw> MODEL_SCALE_DRAWS=new HashMap<>();
    public static ModelScaleDraw lastModelScaleDraw(int entityId){return MODEL_SCALE_DRAWS.get(entityId);}
    public record ModelOrientationDraw(int entityId,int weaponId,float[] actualMatrix,float[] sourceMatrix,
                                       String action,float sourceFrame,int tick) {}
    private static final Map<Integer,ModelOrientationDraw> MODEL_ORIENTATION_DRAWS=new HashMap<>();
    public static ModelOrientationDraw lastModelOrientationDraw(int entityId){return MODEL_ORIENTATION_DRAWS.get(entityId);}
    public record GlobalEffectReference(int effectId,int resource,String path,String node,boolean bound) {}
    public static List<GlobalEffectReference> sourceGlobalEffects(int entityId) {
        var state=FUNNEL_ANIMATIONS.get(entityId);if(state==null)return List.of();
        return state.globalEffects.stream().map(e->new GlobalEffectReference(e.effectId(),e.resourceIndex(),e.path(),e.boneName(),
                state.binding!=null&&state.binding.getSourceNodeWorldTMExact(e.boneName())!=null)).toList();
    }
    public static int sourceConstructorEffectId(int entityId) {
        var state=FUNNEL_ANIMATIONS.get(entityId);
        return state==null||state.constructorEffect==null?-1:state.constructorEffect.effectId();
    }

    /** Message2/destroy releases the native independent 9F8 controller. */
    public static void releaseConstructorEffect(ArenaProjectileEntity entity) {
        var state=FUNNEL_ANIMATIONS.get(entity.getId());
        if(state!=null)state.releaseConstructorEffect(entity);
    }

    /** Same source model world boundary for ordinary missiles and actors. */
    public static float modelScaleFor(ArenaProjectileEntity entity){
        return dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftModelScale(entity.getProjectileScaleRaw());
    }
    private static dev.capsulearena.combat.SourceMissileModelProfile sourceModelProfile(ArenaProjectileEntity entity) {
        return entity.isSourceCombatItemProjectile()
                ?dev.capsulearena.combat.SourceMissileModelProfile.forCombatItemWeapon(entity.getSourceWeaponId())
                :dev.capsulearena.combat.SourceMissileModelProfile.forWeapon(entity.getSourceWeaponId());
    }
    public static float lastSubmittedModelScale(int entityId){return LAST_SUBMITTED_MODEL_SCALE.getOrDefault(entityId,Float.NaN);}

    public ArenaProjectileRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override public boolean shouldRender(ArenaProjectileEntity entity,net.minecraft.client.renderer.culling.Frustum frustum,
            double cameraX,double cameraY,double cameraZ) {
        boolean result=super.shouldRender(entity,frustum,cameraX,cameraY,cameraZ);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaCreateFangClientTest.observeCulling(entity,result);
        return result; // Diagnostic only: never force an offscreen model to pass.
    }

    @Override
    public void render(ArenaProjectileEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        entity.markClientRenderedFrame();
        dev.capsulearena.client.render.SourceCinematicMissiles.recordRendered(entity);
        updateSourceEffects(entity);
        Vec3 delta = entity.getBeamEnd().subtract(entity.position());
        // Zero-speed rays are drawn by their one-shot source type-3 ZFX.  The
        // projectile renderer only owns moving delivery geometry.
        boolean deliveryVisualVisible = entity.isMovingDelivery();
        if (!entity.isImpactOnly() && deliveryVisualVisible) {
            renderSourceProjectileModel(
                    entity, delta, partialTick, poseStack, buffer, packedLight);
        }
        SourceProjectileVisualPlan visualPlan = SourceProjectileVisualPlan.compile(
                entity.getTrailTexturePath(), entity.getProjectileTexturePath(),
                entity.getProjectileVisualScaleRaw(),
                entity.getProjectileVisualLifetimeMsRaw(),
                entity.getProjectileVisualFlag42Raw(),
                entity.getProjectileVisualFlag43Raw());
        Matrix4f matrix = poseStack.last().pose();
        // Type-6 terrain geometry is submitted only by the independent
        // SourceTerrainDecalRuntime world pass, never by this carrier.
        if (!deliveryVisualVisible) {
            observeOptionalRibbon(entity,"not-moving",visualPlan.ribbonTexturePath(),0);
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            return;
        }
        if (delta.lengthSqr() < 1.0E-8) {
            observeOptionalRibbon(entity,"empty-segment",visualPlan.ribbonTexturePath(),0);
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            return;
        }
        // Source optional visuals are resource producers, not permission to
        // invent a beam from the collision segment. Model/OBS/CSwordLight
        // rendering above remains independent when this field is empty.
        if (visualPlan.ribbonTexturePath().isBlank()) {
            observeOptionalRibbon(entity,"no-declared-ribbon",visualPlan.ribbonTexturePath(),0);
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            return;
        }
        Vector3f direction = new Vector3f((float) delta.x, (float) delta.y, (float) delta.z);
        Vector3f axisA = new Vector3f(direction).cross(0.0f, 1.0f, 0.0f);
        if (axisA.lengthSquared() < 1.0E-6f) axisA.set(1.0f, 0.0f, 0.0f);
        float sourceTrailWidth = visualPlan.minecraftRibbonHalfWidth(
                entity.getTrailSizeRaw(), entity.getBeamWidth());
        axisA.normalize().mul(sourceTrailWidth);
        Vector3f axisB = new Vector3f(direction).cross(axisA).normalize().mul(sourceTrailWidth);

        ResourceLocation trailTexture = TextureResolver.resolve(
                visualPlan.ribbonTexturePath());
        if (trailTexture != null && ArenaTextureManager.ensureRegisteredIfAvailable(trailTexture)) {
            VertexConsumer textured = buffer.getBuffer(RenderType.entityTranslucent(trailTexture));
            texturedRibbon(matrix, textured, direction, axisA);
            texturedRibbon(matrix, textured, direction, axisB);
            observeOptionalRibbon(entity,"declared-textured-ribbon",visualPlan.ribbonTexturePath(),2);
            super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
            return;
        }
        // A failed declared texture does not authorize vanilla lightning or
        // a hit-type-derived orange/blue substitute. Keep the source gap visible
        // in provenance; do not create a second, unrelated shooting effect.
        observeOptionalRibbon(entity,"declared-texture-unavailable",visualPlan.ribbonTexturePath(),0);
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    private static void renderSourceProjectileModel(
            ArenaProjectileEntity entity, Vec3 direction, float partialTick, PoseStack poseStack,
            MultiBufferSource buffer, int packedLight) {
        boolean funnel = entity.getDeliveryKind()
                == dev.capsulearena.combat.WeaponDeliveryKind.FUNNEL;
        boolean actorTail = funnel || entity.getDeliveryKind()
                == dev.capsulearena.combat.WeaponDeliveryKind.REMOTE_MELEE;
        String filename = normalizedModelName(entity.getProjectileModelPath());
        if (filename.isBlank()) {
            if (actorTail) dev.capsulearena.vfx.ArenaSwordLightRuntime.clear(entity.getId());
            return;
        }
        ResourceLocation modelLocation = ResourceLocation.fromNamespaceAndPath(
                ContentIdentity.namespace(), (ContentIdentity.root()+"/models/") + filename);
        BakedArenaModel model = ArenaModelManager.getModel(modelLocation);
        if (model == null) {
            if (actorTail) dev.capsulearena.vfx.ArenaSwordLightRuntime.clear(entity.getId());
            return;
        }
        AnimationBinding funnelBinding = animateSourceFunnelModel(
                entity, model, modelLocation, partialTick);
        if (actorTail && funnelBinding == null) {
            dev.capsulearena.vfx.ArenaSwordLightRuntime.clear(entity.getId());
        }

        Vec3 facing = direction.lengthSqr() > 1.0E-8
                ? direction : entity.getDeltaMovement();
        double horizontal = Math.sqrt(facing.x * facing.x + facing.z * facing.z);
        float yaw = (float) Math.toDegrees(Math.atan2(facing.x, facing.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(facing.y, horizontal));
        // 64FF20 ordinary model+198, Fang/0238 actor scale and source body
        // matrices share one source-world conversion. No independent .1
        // presentation factor or guessed min/max clamp.
        float scale = modelScaleFor(entity);
        if(scale==0)return; // Source zero-scale geometry contributes no pixels.
        Matrix4f actorModelTransform = new Matrix4f()
                .rotateY((float) Math.toRadians(yaw))
                .rotateX((float) Math.toRadians(pitch))
                .scale(scale);
        boolean sourceBasis = entity.hasSourceOrdinaryModelBasis() || entity.hasSourceFangModelBasis() || entity.hasSourceFunnelModelBasis();
        if(sourceBasis) {
            var forward=entity.getSourceModelForward();var secondary=entity.getSourceModelSecondary();
            actorModelTransform.set(dev.capsulearena.combat.SourceProjectileOrientation.ordinaryModelMatrix(
                    new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(forward.x,forward.y,forward.z),
                    new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(secondary.x,secondary.y,secondary.z),scale));
            if(entity.hasSourceFangModelBasis()) {
                var right=entity.getSourceFangModelRight();
                actorModelTransform.set(dev.capsulearena.combat.SourceProjectileOrientation.sceneModelMatrix(
                        new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(right.x,right.y,right.z),
                        new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(forward.x,forward.y,forward.z),
                        new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(secondary.x,secondary.y,secondary.z),scale));
            }
            if(entity.hasSourceFunnelModelBasis())actorModelTransform.set(entity.getSourceFunnelSceneBasis().modelMatrix(scale));
        }

        Matrix4f parentInverse=Boolean.getBoolean("capsulearena.tests.enabled")
                ?new Matrix4f(poseStack.last().pose()).invert():null;
        poseStack.pushPose();
        if(sourceBasis)poseStack.mulPose(actorModelTransform);
        else {
            poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
            poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
            poseStack.scale(scale, scale, scale);
        }
        if (entity.getDeliveryKind()
                == dev.capsulearena.combat.WeaponDeliveryKind.REMOTE_MELEE) {
            // BF52D0 is already in the synchronized independent CFang basis;
            // applying a second local-Z roll would double it. Historical
            // unversioned actors keep the explicit old adapter until rebound.
            if (!sourceBasis) {
                poseStack.mulPose(Axis.ZP.rotation(entity.getSourceFangRollRadians()));
                actorModelTransform.rotateZ(entity.getSourceFangRollRadians());
            }
            var state=FUNNEL_ANIMATIONS.get(entity.getId());
            if(state!=null&&funnelBinding!=null) {
                // Follow the ACTUAL emitted model root including pitch/roll.
                // Same root as the actual emitted mesh, including the literal
                // retained / rebuilt CFang secondary and held world-axis roll.
                state.fangRenderedRoot=new Matrix4f(actorModelTransform).scale(1/scale);
                state.refreshFangEffects(entity,funnelBinding);
            }
        }
        if (actorTail && funnelBinding != null) {
            dev.capsulearena.vfx.ArenaSwordLightRuntime.updateFunnelActor(
                    entity, entity.getSourceFunnelSwordLightProfile(),
                    model, funnelBinding, actorModelTransform,
                    entity.getPosition(partialTick),
                    !funnel || entity.isSourceFunnelModelVisible());
        }
        if (funnel && !entity.isSourceFunnelModelVisible()) {
            poseStack.popPose();
            return;
        }
        PoseStack.Pose pose = poseStack.last();
        boolean submitted = false;
        for (BakedArenaModel.BakedBone bone : model.getMeshBones()) {
            for (BakedArenaModel.BakedMeshGroup group : bone.meshGroups) {
                ResourceLocation texture = group.textureId != null && !group.textureId.isBlank()
                        ? ResourceLocation.fromNamespaceAndPath(
                        ContentIdentity.namespace(), ("textures/"+ContentIdentity.root()+"/") + group.textureId + ".png")
                        : TextureResolver.resolve(entity.getProjectileTexturePath());
                if (texture == null) continue;
                if (!ArenaTextureManager.ensureRegisteredIfAvailable(texture)) continue;
                VertexConsumer consumer = buffer.getBuffer(RenderType.entityTranslucent(texture));
                int light = group.emissive ? LightTexture.FULL_BRIGHT : packedLight;
                float[] worldTransform = funnelBinding != null
                        ? funnelBinding.getCorrectedWorldTM(bone.name) : null;
                float[] emittedTM=worldTransform != null ? worldTransform : bone.restWorldTM;
                ArenaVertexEmitter.emitGroup(consumer, pose, group,
                        emittedTM,
                        group.color, light, OverlayTexture.NO_OVERLAY);
                if(parentInverse!=null && sourceBasis
                        && (entity.hasSourceFangModelBasis() || !MODEL_ORIENTATION_DRAWS.containsKey(entity.getId()))) {
                    float[] actual=new Matrix4f(parentInverse).mul(pose.pose()).get(new float[16]);
                    var state=FUNNEL_ANIMATIONS.get(entity.getId());
                    MODEL_ORIENTATION_DRAWS.put(entity.getId(),new ModelOrientationDraw(entity.getId(),entity.getSourceWeaponId(),
                            actual,actorModelTransform.get(new float[16]),state==null?"":state.action,
                            state==null?-1:state.lastDirectSourceFrame,entity.tickCount));
                }
                if(Boolean.getBoolean("capsulearena.tests.enabled")&&!MODEL_SCALE_DRAWS.containsKey(entity.getId())) {
                    // Measure a real emitted source-mesh edge through the exact
                    // production pose, not modelScaleFor's intended parameter.
                    for(int edge=0;edge<Math.min(group.faceCount*3,12);edge+=3){
                        int a=(group.indices[edge]&0xffff)*3,b=(group.indices[edge+1]&0xffff)*3;
                        float x=group.positions[b]-group.positions[a],y=group.positions[b+1]-group.positions[a+1],z=group.positions[b+2]-group.positions[a+2];
                        var raw=new Vector3f(x*emittedTM[0]+y*emittedTM[4]+z*emittedTM[8],
                                x*emittedTM[1]+y*emittedTM[5]+z*emittedTM[9],-(x*emittedTM[2]+y*emittedTM[6]+z*emittedTM[10]));
                        float length=raw.length();if(length<1e-6f)continue;
                        float ratio=new Vector3f(raw).mulDirection(pose.pose()).length()/length;
                        MODEL_SCALE_DRAWS.put(entity.getId(),new ModelScaleDraw(entity.getId(),entity.getSourceWeaponId(),entity.getProjectileScaleRaw(),ratio,entity.tickCount));
                        break;
                    }
                }
                submitted = true;
            }
        }
        poseStack.popPose();
        if (submitted) {
            if(Boolean.getBoolean("capsulearena.tests.enabled"))LAST_SUBMITTED_MODEL_SCALE.put(entity.getId(),scale);
            renderedSourceModelDrawCount++;
            entity.markClientSourceModelDraw(scale);
            FunnelAnimationState animation = FUNNEL_ANIMATIONS.get(entity.getId());
            if (animation != null) {
                animation.lastModelDrawTick = entity.tickCount;
                animation.lastDrawnQuerySequence = animation.querySequence;
                animation.lastDrawnAction = animation.action;
                // OBS loop cleanup can reset the next-action cursor AFTER
                // this pose was sampled. Report the pose actually emitted,
                // not that invalidated bookkeeping value (-1 at loop wrap).
                animation.lastDrawnSourceFrame = animation.pose!=null
                        ?animation.pose.getSourceFrame():animation.lastDirectSourceFrame;
                if(Boolean.getBoolean("capsulearena.tests.enabled")) {
                    var primary=animation.mixer.getPrimary();var outgoing=animation.mixer.getOutgoing();
                    boolean blended=animation.mixer.isTransitioning()
                            &&!animation.frameQueries.isEmpty()
                            &&animation.frameQueries.getLast().clockOrigin().equals("model-advance");
                    animation.lastSubmission=new ActorModelSubmission(animation.querySequence,animation.action,
                            primary.getClip()==null?"":primary.getClip().getFilename(),animation.lastDirectSourceFrame,
                            animation.lastDrawnSourceFrame,blended,primary.getWeight(),
                            outgoing.getClip()==null?"":outgoing.getClip().getFilename(),outgoing.getCurrentFrame(),outgoing.getWeight());
                }
            }
        }
    }

    private static AnimationBinding animateSourceFunnelModel(
            ArenaProjectileEntity entity, BakedArenaModel model,
            ResourceLocation modelLocation, float partialTick) {
        boolean funnel = entity.getDeliveryKind()
                == dev.capsulearena.combat.WeaponDeliveryKind.FUNNEL;
        boolean splitDeployment = entity.getDeliveryKind()
                == dev.capsulearena.combat.WeaponDeliveryKind.SPLIT_MISSILE
                && entity.isSourceSplitDeploying();
        boolean ordinary=entity.hasSourceOrdinaryModelBasis()
                && sourceModelProfile(entity)!=null;
        // 48A500 requests this model's literal default (loop1, level2, speed1,
        // blend.1), independently of CFang steering. Do not leave animated
        // Fang geometry at its raw MOD pose or borrow a funnel_wait action.
        boolean fang=entity.getDeliveryKind()==dev.capsulearena.combat.WeaponDeliveryKind.REMOTE_MELEE
                &&entity.getSourceFangActorProfile()!=null;
        if (!funnel && !splitDeployment && !ordinary && !fang) {
            return null;
        }
        SourceFunnelState runtimeState = funnel
                ? entity.getSourceFunnelRuntimeState() : SourceFunnelState.READY;
        String action = (ordinary||fang)&&!splitDeployment ? "default" : splitDeployment
                ? entity.getSourceSplitDeployment().action()
                : runtimeState == SourceFunnelState.SHOOTING
                || runtimeState == SourceFunnelState.RANGED_SHOOTING
                ? "funnel_atk" : "funnel_wait";
        var obsAction = model.getObsDataStore().getAnimation(action);
        if (obsAction == null || obsAction.getAnimationPath().isBlank())
            return fang?staticFangModelPose(entity,model,modelLocation,partialTick):null;
        ResourceLocation animationLocation = sourceAnimationLocation(
                obsAction.getAnimationPath());
        if (animationLocation == null) return null;

        FunnelAnimationState state = FUNNEL_ANIMATIONS.computeIfAbsent(
                entity.getId(), ignored -> new FunnelAnimationState());
        state.frameQueries.clear();
        boolean authoritativeFunnel = funnel && !entity.isSourceFakeFunnelProxy();
        if (authoritativeFunnel && modelLocation.equals(state.modelLocation)
                && state.action.equals("funnel_atk") && !action.equals(state.action)
                && state.binding != null && state.mixer.getPrimary().getClip() != null) {
            // The final attack point and state exit can share one network tick.
            // Consume the old action's actual remaining OBS events before releasing
            // its binding; otherwise final SOUND/effect events disappear on clients.
            var previousAction = model.getObsDataStore().getAnimation(state.action);
            int finalFrame = (int) Math.min(state.mixer.getPrimary().getClip().getDurationFrames(),
                    entity.getSyncedFunnelShootingElapsedSourceUpdates() / 2.0f);
            if (previousAction != null && finalFrame > state.lastObsFrame)
                state.updateSourceEffects(entity, model, previousAction, state.binding, finalFrame,
                        state.lastObsFrame, "network-exit-catchup-adapter");
        }
        if (!modelLocation.equals(state.modelLocation)
                || !action.equals(state.action)
                || !animationLocation.equals(state.animationLocation)) {
            if (!modelLocation.equals(state.modelLocation)) {
                state.stopAllEffects();
            } else if (!action.equals(state.action)) {
                state.stopActionEffects();
            }
            AnimationClip clip = ArenaAnimationManager.getClip(animationLocation);
            if (clip == null) return null;
            state.mixer.play(clip,
                    dev.capsulearena.client.animation.SourceActorAnimationControl.looping(action,splitDeployment), 1.0f, 0.1f);
            state.modelLocation = modelLocation;
            state.animationLocation = animationLocation;
            state.action = action;
            state.lastTick = -1.0f;
            state.lastObsFrame = -1;
            state.lastDirectSourceFrame = -1.0f;
        }
        float previousObsFrame = state.mixer.getPrimary().getCurrentFrame();
        float consumedRate = state.mixer.getPrimary().getSpeed();
        float currentTick = entity.tickCount + partialTick;
        if (!splitDeployment) {
            float deltaTicks = state.lastTick < 0.0f ? 0.0f : currentTick - state.lastTick;
            state.lastTick = currentTick;
            if (deltaTicks < 0.0f) deltaTicks = 0.0f;
            if (deltaTicks > 5.0f) deltaTicks = 1.0f;
            state.mixer.update(deltaTicks);
        }
        AnimationClip clip = state.mixer.getPrimary().getClip();
        if (clip == null) return null;
        if (state.pose == null || state.pose.getBoneCount() < clip.getBoneCount()) {
            state.pose = new SkeletonPose(clip.getBoneCount());
        }
        float sourceObsFrame;
        String clockOrigin = "model-advance";
        if (splitDeployment || (authoritativeFunnel && action.equals("funnel_atk"))) {
            previousObsFrame = Math.max(0.0f,state.lastDirectSourceFrame);
            clockOrigin = "authoritative-source-clock";
            float requestedFrame = Math.min(clip.getDurationFrames(),
                    (splitDeployment ? entity.getSourceSplitDeploymentFrame()
                            : entity.getSyncedFunnelShootingElapsedSourceUpdates() / 2.0f)
                            + partialTick * AnimationState.FRAME_RATE_RATIO);
            float frame = Math.max(state.lastDirectSourceFrame, requestedFrame);
            state.lastDirectSourceFrame = frame;
            state.pose.computeFromClip(clip, frame);
            sourceObsFrame = frame;
        } else {
            state.mixer.sample(state.pose);
            sourceObsFrame = state.mixer.getPrimary().getCurrentFrame();
            state.lastDirectSourceFrame=state.mixer.getPrimary().getCurrentFrame();
        }
        if (state.binding == null || state.binding.getClip() != clip
                || state.binding.getModel() != model) {
            state.binding = new AnimationBinding(clip, model);
        }
        AnimationBinding binding = state.binding;
        binding.applyToModel(state.pose,
                state.previousPoseModel == model ? state.previousWorldPose : null);
        state.previousWorldPose = binding.copyCurrentWorldPose();
        state.previousPoseModel = model;
        state.renderedModelPosition=entity.getPosition(partialTick);
        state.ensureConstructorEffect(entity,binding);
        state.consumedPlaybackRate = consumedRate;
        state.updateSourceEffects(entity, model, obsAction, binding, sourceObsFrame, previousObsFrame, clockOrigin);
        return binding;
    }

    private static AnimationBinding staticFangModelPose(ArenaProjectileEntity entity,BakedArenaModel model,
            ResourceLocation location,float partialTick) {
        var state=FUNNEL_ANIMATIONS.computeIfAbsent(entity.getId(),ignored->new FunnelAnimationState());
        state.frameQueries.clear();
        if(!location.equals(state.modelLocation)||state.binding==null||state.binding.getModel()!=model) {
            state.stopAllEffects();state.binding=AnimationBinding.sourceModelLoadedPose(model);
            state.modelLocation=location;state.action="";state.lastDirectSourceFrame=0;
        }
        // LoadKudiz Global is independent of a successful ChangeAni(default).
        // Retain C133A0's serialized WorldTM: no synthetic idle and no extra
        // AnimateReal update before the original Global attachment lookup.
        state.renderedModelPosition=entity.getPosition(partialTick);
        state.initializeGlobalEffects(entity,model,state.binding);
        return state.binding;
    }

    private static ResourceLocation sourceAnimationLocation(String sourcePath) {
        if (sourcePath == null || sourcePath.isBlank()) return null;
        String normalized = sourcePath.replace('\\', '/').toLowerCase(Locale.ROOT);
        int slash = normalized.lastIndexOf('/');
        String filename = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        if (!filename.endsWith(".ani")) return null;
        return ResourceLocation.fromNamespaceAndPath(
                ContentIdentity.namespace(), (ContentIdentity.root()+"/animations/") + filename);
    }

    public static void clearAnimationState(int entityId) {
        // Drop actor-resource aliases on its actual EntityLeaveLevel fence.
        // Do not stop the detached channel's natural audio tail here.
        dev.capsulearena.client.audio.SourceObsSoundInstance.clearEntity(entityId);
        MODEL_ORIENTATION_DRAWS.remove(entityId);
        MODEL_SCALE_DRAWS.remove(entityId);
        LAST_SUBMITTED_MODEL_SCALE.remove(entityId);
        OPTIONAL_RIBBON_DRAWS.remove(entityId);
        FunnelAnimationState state = FUNNEL_ANIMATIONS.remove(entityId);
        if (state != null) state.stopAllEffects();
        dev.capsulearena.vfx.ArenaSwordLightRuntime.clear(entityId);
    }

    public static int sourceActorSoundEvents(int entityId) {
        FunnelAnimationState state = FUNNEL_ANIMATIONS.get(entityId);
        return state == null ? 0 : state.soundEvents;
    }

    public static List<Integer> sourceActorSoundFrames(int entityId) {
        FunnelAnimationState state = FUNNEL_ANIMATIONS.get(entityId);
        return state == null ? List.of() : List.copyOf(state.soundFrames);
    }

    public static int sourceActorModelDrawTick(int entityId) {
        var state = FUNNEL_ANIMATIONS.get(entityId);
        return state == null ? -1 : state.lastModelDrawTick;
    }
    public static String sourceActorDrawnAction(int entityId) {
        var state = FUNNEL_ANIMATIONS.get(entityId);
        return state == null ? "" : state.lastDrawnAction;
    }
    public static float sourceActorDrawnFrame(int entityId) {
        var state = FUNNEL_ANIMATIONS.get(entityId);
        return state == null ? -1 : state.lastDrawnSourceFrame;
    }
    public static long sourceActorDrawnQuerySequence(int entityId) {
        var state=FUNNEL_ANIMATIONS.get(entityId);return state==null?-1:state.lastDrawnQuerySequence;
    }
    /** A crossfaded pose has no single source frame. Keep the active clock,
     * opaque pose label and outgoing state distinct on the actual submission. */
    public record ActorModelSubmission(long querySequence,String action,String animation,float activeClockFrame,
            float poseFrameLabel,boolean blended,float activeWeight,String outgoingAnimation,float outgoingFrame,float outgoingWeight) { }
    public static ActorModelSubmission sourceActorModelSubmission(int entityId) {
        var state=FUNNEL_ANIMATIONS.get(entityId);return state==null?null:state.lastSubmission;
    }

    /** Exact dispatched rows on the actual actor renderer. The network-exit
     * catch-up adapter stays labelled separately; not an original scene receipt. */
    public record ActorObsFrameQuery(long sequence,String model,String action,String animation,String clockOrigin,
            float previousFrame,float currentFrame,int terminalFrame,boolean looping,float consumedRate,float nextRate,
            List<Integer> eventFrames,List<Integer> eventTypes,List<Integer> eventOrdinals,
            List<Integer> actionEffectIdsBefore,List<Integer> actionEffectIdsAfter) { }
    public static List<ActorObsFrameQuery> sourceActorObsFrameQueries(int entityId) {
        var state=FUNNEL_ANIMATIONS.get(entityId);
        return state==null?List.of():List.copyOf(state.frameQueries);
    }

    private static final class FunnelAnimationState {
        int lastModelDrawTick = -1;
        String lastDrawnAction = "";
        float lastDrawnSourceFrame = -1;
        long lastDrawnQuerySequence = -1;
        ActorModelSubmission lastSubmission;
        float[][] previousWorldPose;
        BakedArenaModel previousPoseModel;
        AnimationBinding binding;
        private final AnimationMixer mixer = new AnimationMixer();
        private SkeletonPose pose;
        private ResourceLocation modelLocation;
        private dev.capsulearena.animation.obs.ObsDataStore currentObsStore;
        private ResourceLocation animationLocation;
        private String action = "";
        private float lastTick = -1.0f;
        private float lastDirectSourceFrame = -1.0f;
        private final List<FunnelEffectEntry> globalEffects = new ArrayList<>();
        private boolean globalInitialized;
        private final List<FunnelEffectEntry> actionEffects = new ArrayList<>();
        // Lifetime ownership survives removal from current action tracking.
        // Bind object identity: numeric effect ids may be reused after reset.
        private final Map<Integer,ArenaEffect> ownedEffectResources = new HashMap<>();
        private final Map<Integer, FunnelResourceTransform> globalTransforms =
                new HashMap<>();
        private final Map<Integer, FunnelResourceTransform> actionTransforms =
                new HashMap<>();
        private float lastObsFrame = -1;
        private float dispatchPreviousFrame = -1;
        private float dispatchCurrentFrame = -1;
        private float consumedPlaybackRate = 1;
        private final List<ActorObsFrameQuery> frameQueries = new ArrayList<>();
        private long querySequence;
        private int soundEvents;
        private final List<Integer> soundFrames = new ArrayList<>();
        private FunnelEffectEntry constructorEffect;
        private ArenaEffect constructorEffectInstance;
        private boolean constructorEffectDetached;
        private Vec3 renderedModelPosition;
        private Matrix4f fangRenderedRoot;

        private void ensureConstructorEffect(ArenaProjectileEntity entity,AnimationBinding binding) {
            var profile=sourceModelProfile(entity);
            if(constructorEffect!=null||!entity.isMovingDelivery()||!entity.hasSourceOrdinaryModelBasis()
                    ||profile==null||profile.fallbackEffectPath().isEmpty()
                    ||!normalizedModelName(entity.getProjectileModelPath()).equals(normalizedModelName(
                            dev.capsulearena.content.SourceEngineResources.get().model("standardFallbackMissile"))))return;
            // Allocation precedes BEFAB0's exact lookup. The standard fallback model has
            // no tale_01 node, so its bind is a native no-op, not a root/alias.
            boolean bound=binding.getSourceNodeWorldTMExact(profile.fallbackEffectNode())!=null;
            var manager=ArenaEffectManager.getInstance();var def=manager.getOrLoadEffectDef(profile.fallbackEffectPath());
            if(def==null)return;
            // CMissile owns the constructor scene at its current world
            // position.  BEFAB0 may fail the exact tale_01 lookup without
            // making the allocated CEffect disappear; keep that free-scene
            // identity renderable until the natural stop/detach path.
            int id=manager.createEffect(def,entity.getId(),entity.position());
            var effect=manager.getEffect(id);
            effect.setSourceControllerPersistent(true);
            // Actual CEffect vtable+44 is BFE8A0: first-render TruthUpdate(.001),
            // not Reset/ForcedRestore. It precedes the parent's named attachment.
            effect.initializeSourceControllerIfNeeded();
            constructorEffect=new FunnelEffectEntry(id,profile.fallbackEffectPath(),-1,profile.fallbackEffectNode());
            constructorEffectInstance=effect;
            effect.setRenderEnabled(true); // Node bind is optional; free scene still renders.
            if(bound)attachEffect(entity,binding,constructorEffect);
        }

        private void releaseConstructorEffect(ArenaProjectileEntity entity) {
            if(constructorEffect==null||constructorEffectDetached)return;
            constructorEffectDetached=true;
            var effect=ArenaEffectManager.getInstance().getEffect(constructorEffect.effectId());
            if(effect==null||effect!=constructorEffectInstance)return;
            effect.detachFromBone();
            // Now a free CScene identity: global source coordinates reflect X,
            // unlike the mesh-local Z boundary used while parented to the MOD.
            effect.setWorldBasis(new Vec3(-1,0,0),new Vec3(0,1,0),new Vec3(0,0,1));
            effect.setPosition(entity.getImpactTargetId()>=0&&entity.getSourceTraceSequence()>0
                    ?entity.getSourceTraceEnd():entity.position());
            effect.stop();effect.setSourceControllerPersistent(false);
            effect.setRenderEnabled(true);
        }

        private void updateSourceEffects(
                ArenaProjectileEntity entity, BakedArenaModel model,
                ObsAnimationData currentAction, AnimationBinding binding,
                float currentFrame, float previousFrame, String clockOrigin) {
            initializeGlobalEffects(entity,model,binding);
            // C59700/C5CFC0 consume the actual float update receipt. A loop
            // boundary is not an action exit or an instruction to destroy the
            // current resource objects and replay a synthetic frame-zero head.
            var beforeIds=actionEffects.stream().map(FunnelEffectEntry::effectId).toList();
            dispatchPreviousFrame = previousFrame;
            dispatchCurrentFrame = currentFrame;
            int terminal=mixer.getPrimary().getClip().getNumFrames();
            var rows=currentAction.queryFrameEvents(previousFrame,currentFrame,terminal);
            for (var row : rows) {
                processActionEffectEvents(
                        entity, currentAction, List.of(row.event()), binding, row.sourceFrame(), row.ordinal());
            }
            lastObsFrame = currentFrame;
            if(Boolean.getBoolean("capsulearena.tests.enabled"))frameQueries.add(new ActorObsFrameQuery(
                    ++querySequence,modelLocation.toString(),currentAction.getAnimationName(),currentAction.getAnimationPath(),clockOrigin,
                    previousFrame,currentFrame,terminal,mixer.getPrimary().isLooping(),consumedPlaybackRate,mixer.getPrimary().getSpeed(),
                    rows.stream().map(ObsAnimationData.FrameEvent::sourceFrame).toList(),
                    rows.stream().map(row->row.event().rawEventType).toList(),
                    rows.stream().map(ObsAnimationData.FrameEvent::ordinal).toList(),beforeIds,
                    actionEffects.stream().map(FunnelEffectEntry::effectId).toList()));
            refreshEffects(entity, binding, globalEffects);
            refreshEffects(entity, binding, actionEffects);
            if(constructorEffect!=null&&!constructorEffectDetached)
                attachEffect(entity,binding,constructorEffect);
        }

        private void initializeGlobalEffects(ArenaProjectileEntity entity,BakedArenaModel model,AnimationBinding binding) {
            currentObsStore = model.getObsDataStore();
            if (!globalInitialized) {
                ObsAnimationData global = model.getObsDataStore().getGlobalScript();
                if (global != null) {
                    for (var group : global.getEvents().entrySet()) {
                        applyTransformEvents(group.getValue(), globalTransforms, globalEffects);
                        globalEffects.addAll(createAttachedEffects(entity, global, group.getValue(), binding, true,
                                globalTransforms));
                    }
                }
                globalInitialized = true;
            }
        }
        private void refreshFangEffects(ArenaProjectileEntity entity,AnimationBinding binding) {
            refreshEffects(entity,binding,globalEffects);refreshEffects(entity,binding,actionEffects);
        }

        private void processActionEffectEvents(
                ArenaProjectileEntity entity, ObsAnimationData action,
                List<dev.capsulearena.animation.obs.AnimEventDef> events,
                AnimationBinding binding, int sourceFrame, int firstOrdinal) {
            applyTransformEvents(events, actionTransforms, actionEffects);
            int ordinal = firstOrdinal;
            for (var event : events) {
                int eventOrdinal = ordinal++;
                AnimEventType type = event.resolvedType();
                if(event.resourceIndex==-1 && type==AnimEventType.PLAYRATE) {
                    // Native ThisEvent case17 -> BEAD70 is an absolute writer
                    // AFTER this advance, not a retroactive or multiplied rate.
                    mixer.getPrimary().setSpeed(event.paramX);
                    continue;
                }
                if (type == AnimEventType.SOUND) {
                    if (playSourceActionSound(entity, action,
                            event.resourceSlotIndex(), event.resourceIndex, sourceFrame, eventOrdinal)) {
                        soundEvents++;
                        soundFrames.add(sourceFrame);
                    }
                    if (entity.isSourceSplitDeploying()) splitObsSoundEvents++;
                    continue;
                }
                // 0x00C56400 cases 22/23: child records only; the sound is the action resource of the
                // truncated first float, which is also the volume or the minimum distance.
                if (type == AnimEventType.VOLUME) {
                    if (event.resourceIndex >= 0) dev.capsulearena.client.audio.SourceObsSoundInstance.setSoundVolume(
                            entity.getId(), "actor", currentObsStore, action, event.resourceSlotIndex(), event.paramX);
                    continue;
                }
                if (type == AnimEventType.VOLUME_DIST) {
                    if (event.resourceIndex >= 0) dev.capsulearena.client.audio.SourceObsSoundInstance.setSoundDistance(
                            entity.getId(), "actor", currentObsStore, action, event.resourceSlotIndex(), event.paramX, event.paramY);
                    continue;
                }
                if (type != AnimEventType.ATTACH_EFFECT
                        && type != AnimEventType.ATTACH_EFFECT_FORCED
                        && type != AnimEventType.DETACH_EFFECT
                        && type != AnimEventType.DETACH_EFFECT_ALT) continue;
                String path = action.getResourcePath(event.effectSlotIndex());
                if (path == null || path.isBlank()) continue;
                String bone = event.boneName == null ? "" : event.boneName;
                if (type == AnimEventType.DETACH_EFFECT
                        || type == AnimEventType.DETACH_EFFECT_ALT) {
                    stopMatchingActionEffects(event.effectSlotIndex(), path, bone);
                    continue;
                }
                if (reuseActionEffect(
                        entity, binding, event.effectSlotIndex(), path, bone,
                        type == AnimEventType.ATTACH_EFFECT_FORCED)) continue;
                actionEffects.addAll(createAttachedEffects(
                        entity, action, List.of(event), binding, false,
                        actionTransforms));
                if (entity.isSourceSplitDeploying()) {
                    splitObsMaximumActiveEffects = Math.max(
                            splitObsMaximumActiveEffects, actionEffects.size());
                }
            }
        }

        private boolean playSourceActionSound(
                ArenaProjectileEntity entity, ObsAnimationData action,
                int soundSlot, int childResourceIndex, int sourceFrame, int eventOrdinal) {
            String path = action.getResourcePath(soundSlot);
            if (path == null || path.isBlank()) return false;
            String normalized = path.replace('\\', '/').toLowerCase(Locale.ROOT);
            int slash = normalized.lastIndexOf('/');
            String filename = slash >= 0 ? normalized.substring(slash + 1) : normalized;
            int dot = filename.lastIndexOf('.');
            String base = dot > 0 ? filename.substring(0, dot) : filename;
            var holder = ModSounds.SOURCE_SOUNDS.get(
                    (ContentIdentity.root()+".sfx.") + base.replaceAll("[^a-z0-9._-]", "_"));
            if (holder == null) return false;
            try {
                // Independent actor CModelObs uses the same immediate crossed-event
                // dispatch as mech models. Do not add wall-clock gaps after markers.
                var sourceEvent = new dev.capsulearena.client.audio.SourceObsSoundInstance.SourceEvent(
                        entity.getId(), "actor", "actor-obs", action.getAnimationName(), action.getAnimationPath(),
                        sourceFrame, eventOrdinal, dispatchPreviousFrame, dispatchCurrentFrame,
                        entity.level().getGameTime(), System.nanoTime(), -1, -1,
                        entity.getX(), entity.getY(), entity.getZ());
                dev.capsulearena.client.audio.SourceObsSoundInstance.playResource(
                        holder.get(), entity.getX(), entity.getY(), entity.getZ(), sourceEvent,
                        currentObsStore, action, soundSlot);
                return true;
            } catch (IllegalStateException ignored) {
                // Resource reload may be between registry phases; no fallback sound.
                return false;
            }
        }


        private boolean reuseActionEffect(
                ArenaProjectileEntity entity, AnimationBinding binding,
                int resourceIndex, String path, String boneName, boolean forced) {
            for (int index = 0; index < actionEffects.size(); index++) {
                FunnelEffectEntry entry = actionEffects.get(index);
                if (entry.resourceIndex() != resourceIndex) continue;
                ArenaEffect effect = ArenaEffectManager.getInstance().getEffect(
                        entry.effectId());
                if (effect == null) {
                    actionEffects.remove(index);
                    return false;
                }
                if (forced) effect.forcedRestoreSourceController();
                FunnelResourceTransform transform = actionTransforms.getOrDefault(
                        resourceIndex, FunnelResourceTransform.IDENTITY);
                effect.setSourceAttachmentTransform(
                        transform.position(), transform.rotationDegrees(),
                        transform.scale());
                FunnelEffectEntry rebound = new FunnelEffectEntry(
                        entry.effectId(), path, resourceIndex, boneName);
                actionEffects.set(index, rebound);
                attachEffect(entity, binding, rebound,true);
                if (entity.isSourceSplitDeploying()) {
                    splitObsEffectReuses++;
                    splitObsMaximumActiveEffects = Math.max(
                            splitObsMaximumActiveEffects, actionEffects.size());
                }
                return true;
            }
            return false;
        }

        private static void applyTransformEvents(
                List<dev.capsulearena.animation.obs.AnimEventDef> events,
                Map<Integer, FunnelResourceTransform> transforms,
                List<FunnelEffectEntry> liveEffects) {
            for (var event : events) {
                AnimEventType type = event.resolvedType();
                if (event.resourceIndex < 0 || (type != AnimEventType.POSITION
                        && type != AnimEventType.ROTATION
                        && type != AnimEventType.SCALE)) continue;
                FunnelResourceTransform before = transforms.getOrDefault(
                        event.resourceIndex, FunnelResourceTransform.IDENTITY);
                Vec3 value = new Vec3(event.paramX, event.paramY, event.paramZ);
                FunnelResourceTransform after = switch (type) {
                    case POSITION -> before.withPosition(value);
                    case ROTATION -> before.withRotation(value);
                    case SCALE -> before.withScale(value);
                    default -> before;
                };
                transforms.put(event.resourceIndex, after);
                ArenaEffectManager manager = ArenaEffectManager.getInstance();
                for (FunnelEffectEntry entry : liveEffects) {
                    if (entry.resourceIndex() != event.resourceIndex) continue;
                    ArenaEffect effect = manager.getEffect(entry.effectId());
                    if (effect != null) effect.setSourceAttachmentTransform(
                            after.position(), after.rotationDegrees(), after.scale());
                }
            }
        }

        private List<FunnelEffectEntry> createAttachedEffects(
                ArenaProjectileEntity entity, ObsAnimationData action,
                List<dev.capsulearena.animation.obs.AnimEventDef> events,
                AnimationBinding binding, boolean persistent,
                Map<Integer, FunnelResourceTransform> transforms) {
            List<FunnelEffectEntry> created = new ArrayList<>();
            ArenaEffectManager manager = ArenaEffectManager.getInstance();
            for (var event : events) {
                AnimEventType type = event.resolvedType();
                if (type != AnimEventType.ATTACH_EFFECT
                        && type != AnimEventType.ATTACH_EFFECT_FORCED) continue;
                String path = action.getResourcePath(event.effectSlotIndex());
                if (path == null || path.isBlank()) continue;
                ArenaEffectDef definition = manager.getOrLoadEffectDef(path);
                if (definition == null) continue;
                int effectId = manager.createEffect(
                        definition, entity.getId(), entity.position());
                ArenaEffect effect = manager.getEffect(effectId);
                int resourceIndex = event.effectSlotIndex();
                FunnelResourceTransform transform = transforms.getOrDefault(
                        resourceIndex, FunnelResourceTransform.IDENTITY);
                if (effect != null) {
                    effect.setSourceControllerPersistent(persistent);
                    // An OBS resource is not the constructor-owned free scene.
                    // Keep it unsubmitted until its exact node lookup succeeds.
                    effect.setSourceModelResourceOwned(true);
                    ownedEffectResources.put(effectId,effect);
                    effect.setSourceModelParked(true);
                    effect.setRenderEnabled(false);
                    effect.setSourceAttachmentTransform(
                            transform.position(), transform.rotationDegrees(),
                            transform.scale());
                    if(entity.getDeliveryKind()==dev.capsulearena.combat.WeaponDeliveryKind.REMOTE_MELEE) {
                        effect.setSourceModelResourceOwned(true);
                        boolean bound=binding.getSourceNodeWorldTMExact(event.boneName)!=null;
                        effect.setSourceModelParked(!bound);effect.setRenderEnabled(bound);
                        if(type==AnimEventType.ATTACH_EFFECT_FORCED
                                &&dev.capsulearena.vfx.SourceEffectLifetime.requiresForcedRestore(
                                definition.detachOption,effect.isSourceLogicalActive()))effect.forcedRestoreSourceController();
                    }
                }
                FunnelEffectEntry entry = new FunnelEffectEntry(
                        effectId, path, resourceIndex,
                        event.boneName == null ? "" : event.boneName);
                created.add(entry);
                attachEffect(entity, binding, entry,true);
                if (!persistent && entity.isSourceSplitDeploying()) {
                    splitObsEffectCreates++;
                }
            }
            return created;
        }

        private static void refreshEffects(
                ArenaProjectileEntity entity, AnimationBinding binding,
                List<FunnelEffectEntry> effects) {
            for (FunnelEffectEntry effect : effects) {
                attachEffect(entity, binding, effect);
            }
        }

        private static void attachEffect(
                ArenaProjectileEntity entity, AnimationBinding binding,
                FunnelEffectEntry entry) {
            attachEffect(entity,binding,entry,false);
        }
        private static void attachEffect(ArenaProjectileEntity entity,AnimationBinding binding,
                FunnelEffectEntry entry,boolean sourceAttachRequest) {
            ArenaEffectManager manager = ArenaEffectManager.getInstance();
            var state=FUNNEL_ANIMATIONS.get(entity.getId());
            boolean fang=entity.getDeliveryKind()==dev.capsulearena.combat.WeaponDeliveryKind.REMOTE_MELEE;
            if(entry.resourceIndex()>=0) {
                var effect=manager.getEffect(entry.effectId());if(effect==null)return;
                if(!sourceAttachRequest&&!effect.isBoneAttached())return;
                boolean bound=binding.getSourceNodeWorldTMExact(entry.boneName())!=null;
                // Same explicit owned-resource MC scene adapter as MechVfx:
                // a failed original exact lookup retains the object, but
                // never invents a root/case alias or a flashing free child.
                if(!bound){
                    // A passive host refresh is not a new type2/6 event.
                    // Failed lookup alone must not detach the previous parent.
                    if(!sourceAttachRequest&&effect.isBoneAttached())return;
                    effect.setSourceModelParked(true);effect.setRenderEnabled(false);
                    effect.detachFromBone();return;
                }
                effect.setSourceModelParked(false);effect.setRenderEnabled(true);
            }
            if(entity.hasSourceOrdinaryModelBasis()||(fang&&state!=null&&state.fangRenderedRoot!=null)) {
                ArenaEffect effect=manager.getEffect(entry.effectId());if(effect==null)return;
                Vec3 origin=state!=null&&state.renderedModelPosition!=null?state.renderedModelPosition:entity.position();
                if(binding.getSourceNodeWorldTMExact(entry.boneName())==null)return;
                float scale=modelScaleFor(entity);
                manager.attachEffect(entry.effectId(),binding,entry.boneName(),scale,0,origin,0);
                var f=entity.getSourceModelForward();var u=entity.getSourceModelSecondary();
                var parent=fang?state.fangRenderedRoot:new Matrix4f().set(dev.capsulearena.combat.SourceProjectileOrientation.ordinaryModelMatrix(
                        new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(f.x,f.y,f.z),
                        new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(u.x,u.y,u.z),1));
                // Stage the extra rendered root, not a node/world snapshot.
                // TruthUpdate will read the then-current exact live node.
                effect.setSourceParentRenderRoot(new Matrix4f(parent).scale(scale)
                        .setTranslation((float)origin.x,(float)origin.y,(float)origin.z).get(new float[16]));
                return;
            }
            float scale = modelScaleFor(entity);
            manager.attachEffect(entry.effectId(), binding, entry.boneName(),
                    scale, 0.0f, entity.position(), entity.getYRot());
            manager.updateBoneTransform(
                    entry.effectId(), entity.position(), entity.getYRot());
        }

        private void stopMatchingActionEffects(
                int resourceIndex, String path, String boneName) {
            var iterator = actionEffects.iterator();
            while (iterator.hasNext()) {
                FunnelEffectEntry effect = iterator.next();
                if (effect.resourceIndex() == resourceIndex
                        || (effect.path().equalsIgnoreCase(path)
                        && (boneName.isBlank()
                        || effect.boneName().equalsIgnoreCase(boneName)))) {
                    stopOwnedEffect(effect);
                    iterator.remove();
                }
            }
        }

        private void stopActionEffects() {
            for (FunnelEffectEntry effect : actionEffects) {
                stopOwnedEffect(effect);
            }
            actionEffects.clear();
            actionTransforms.clear();
            lastObsFrame = -1;
            lastDirectSourceFrame = -1.0f;
        }

        private void stopAllEffects() {
            var manager=ArenaEffectManager.getInstance();
            if(constructorEffect!=null&&manager.getEffect(constructorEffect.effectId())==constructorEffectInstance)
                manager.stopEffect(constructorEffect.effectId());
            // Destroy the resources when the actor model itself leaves/reloads.
            // Merely stopping a model-owned controller cannot free its handle.
            ownedEffectResources.forEach((id,effect)->{
                if(manager.getEffect(id)==effect)manager.destroyEffect(id);
            });
            ownedEffectResources.clear();
            stopActionEffects();
            globalEffects.clear();
            globalInitialized = false;
            globalTransforms.clear();
            fangRenderedRoot=null;
        }

        private void stopOwnedEffect(FunnelEffectEntry entry){
            var effect=ownedEffectResources.get(entry.effectId());
            var manager=ArenaEffectManager.getInstance();
            if(effect!=null&&manager.getEffect(entry.effectId())==effect)manager.stopEffect(entry.effectId());
        }
    }

    private record FunnelEffectEntry(
            int effectId, String path, int resourceIndex, String boneName) {}

    private record FunnelResourceTransform(Vec3 position, Vec3 rotationDegrees, Vec3 scale) {
        private static final FunnelResourceTransform IDENTITY =
                new FunnelResourceTransform(
                        Vec3.ZERO, Vec3.ZERO, new Vec3(1.0, 1.0, 1.0));
        private FunnelResourceTransform withPosition(Vec3 value) {
            return new FunnelResourceTransform(value, rotationDegrees, scale);
        }
        private FunnelResourceTransform withRotation(Vec3 value) {
            return new FunnelResourceTransform(position, value, scale);
        }
        private FunnelResourceTransform withScale(Vec3 value) {
            return new FunnelResourceTransform(position, rotationDegrees, value);
        }
    }

    private static String normalizedModelName(String sourcePath) {
        if (sourcePath == null) return "";
        String normalized = sourcePath.replace('\\', '/').toLowerCase(Locale.ROOT);
        int slash = normalized.lastIndexOf('/');
        String filename = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        return filename.endsWith(".mod") ? filename : "";
    }

    public static long renderedSourceModelDrawCount() {
        return renderedSourceModelDrawCount;
    }

    /** Existing source trace geometry, now one immutable event per contact.
     * Does not read a surviving target/actor or infer a missed synced counter. */
    public static void receiveActorContactTrace(dev.capsulearena.network.ActorContactTracePayload p){
        if(net.minecraft.client.Minecraft.getInstance().level==null)return;
        if(!dev.capsulearena.client.ActorContactPresentation.admitShot(p.shotKey()))return;
        int id=-1;var plan=SourceRangedTracePlan.compile(p.path(),p.start(),p.end());
        if(plan.active()){
            var manager=ArenaEffectManager.getInstance();var def=manager.getOrLoadEffectDef(p.path());
            if(def!=null){id=manager.createEffect(def,plan.start());var trace=manager.getEffect(id);
                if(trace!=null){trace.setWorldBasis(plan.right(),plan.up(),plan.forward());trace.setSourceAttachmentTransform(Vec3.ZERO,Vec3.ZERO,plan.sourceScale());}}
        }
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaActorPacketClientTrace.receivedTrace(p,id);
    }
    /** 0x6C2370 moves the trace object to the slot-3 named node of the unit's
     * own model in every update, on the client that draws it. Use the node this
     * client renders for the owner when that sample is current. The synchronised
     * start arrives several ticks late, because the server takes it from a
     * client sample; it stays the fallback and the hit volume's origin. */
    private static Vec3 mapTraceStart(ArenaProjectileEntity trace) {
        if (trace.getOwner() instanceof dev.capsulearena.entity.UnitEntity owner
                && owner.getSourceMapTraceEntityId() == trace.getId()) {
            var node = dev.capsulearena.client.MechVfx.getWeaponSample(owner, 3);
            if (node != null) return node.worldPosition();
        }
        return trace.getSourceTraceStart();
    }

    public static void updateSourceEffects(ArenaProjectileEntity entity) {
        // Type22 terminal MSG2 is dispatched synchronously by its own source
        // distance clock, not an ordinary hit/trace/decal transport envelope.
        if(entity.isSourceCinematicVisualOnly())return;
        if (!entity.isMovingDelivery()) {
            releaseConstructorEffect(entity);
            // The contact and decal carrier can outlive the moving model. Its
            // independent impact effect must not keep model-owned OBS emitters alive.
            if (entity.wasSourceMovingConstructor()) {
                var flight = FUNNEL_ANIMATIONS.remove(entity.getId());
                if (flight != null) flight.stopAllEffects();
            }
        }
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        String muzzlePath = entity.getMuzzleEffectPath();
        int sourceTraceSequence = entity.getSourceTraceSequence();
        if (entity.isSourceMapTrace()) {
            var start=mapTraceStart(entity);var end=entity.getSourceTraceEnd();
            entity.setClientMapTraceSegment(start,end);
            var plan=dev.capsulearena.combat.SourceMapTracePlan.compile(muzzlePath,
                    new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(start.x,start.y,start.z),
                    new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(end.x,end.y,end.z));
            ArenaEffect trace=manager.getEffect(entity.getClientMuzzleEffectId());
            if(trace==null && entity.getClientMuzzleEffectId()<0 && plan.active()) {
                var def=manager.getOrLoadEffectDef(muzzlePath);
                if(def!=null) {
                    int id=manager.createEffect(def,entity.getId(),start);
                    entity.setClientMuzzleEffectId(id);entity.recordClientMapTraceCreated();
                    trace=manager.getEffect(id);trace.setSourceControllerPersistent(true);
                }
            }
            if(trace!=null) {
                trace.setRenderEnabled(plan.active());trace.setPosition(start);
                trace.setWorldBasis(new Vec3(plan.right().x(),plan.right().y(),plan.right().z()),
                        new Vec3(plan.up().x(),plan.up().y(),plan.up().z()),
                        new Vec3(plan.forward().x(),plan.forward().y(),plan.forward().z()));
                trace.setSourceAttachmentTransform(Vec3.ZERO,Vec3.ZERO,
                        new Vec3(plan.scale().x(),plan.scale().y(),plan.scale().z()));
            }
            entity.setClientTraceEffectSequence(sourceTraceSequence);
            return; // Persistent map objects are not ordinary length/215 shot events.
        }
        if (!entity.isImpactOnly()
                && sourceTraceSequence > entity.getClientTraceEffectSequence()) {
            if(entity.getActorShotKey()!=null){
                // Its immutable packet owns every trace, including multiple
                // ATTACK_POINT contacts in one MC tick. Never render it twice.
                entity.setClientTraceEffectSequence(sourceTraceSequence);
            } else {
            SourceRangedTracePlan tracePlan = SourceRangedTracePlan.compile(
                    muzzlePath, entity.getSourceTraceStart(),
                    entity.getSourceTraceEnd());
            if (tracePlan.active()) {
                ArenaEffectDef def = manager.getOrLoadEffectDef(muzzlePath);
                if (def != null) {
                    int effectId = manager.createEffect(def, tracePlan.start());
                    ArenaEffect trace = manager.getEffect(effectId);
                    if (trace != null) {
                        trace.setWorldBasis(
                                tracePlan.right(), tracePlan.up(), tracePlan.forward());
                        trace.setSourceAttachmentTransform(
                                Vec3.ZERO, Vec3.ZERO, tracePlan.sourceScale());
                    }
                    entity.setClientMuzzleEffectId(effectId);
                }
            }
            // The current source call clears its one-shot override after one
            // invocation.  Each later collision/attack publishes a new value.
            entity.setClientTraceEffectSequence(sourceTraceSequence);
            }
        }

        String impactPath = entity.getImpactEffectPath();
        // The ordinary ray's static contact passes hitFlag=1 to 0x6958E0.
        // Terrain has no victim ID; it still owns its endpoint effect.
        if ((entity.getImpactTargetId() != -1 || entity.isSourceMultiFactory()
                || entity.hasSourceRayTerrainContact()) && entity.getClientImpactEffectId() < 0
                && !impactPath.isBlank()) {
            ArenaEffectDef def = manager.getOrLoadEffectDef(impactPath);
            if (def != null) {
                if(!dev.capsulearena.client.ActorContactPresentation.admit(entity.getPresentationContactKey(),dev.capsulearena.combat.ActorContactPresentationLedger.Channel.IMPACT))return;
                Vec3 impactPosition = sourceTraceSequence > 0
                        ? entity.getSourceTraceEnd()
                        : entity.isMovingDelivery()
                                ? entity.position() : entity.getBeamEnd();
                // The ray consumer is 006958E0, not the un-oriented free
                // endpoint/CMissile consumer. Preserve native backoff/basis
                // and uniform +11C scale independently of the trace length.
                if (!entity.wasSourceMovingConstructor() && (!entity.isImpactOnly()||entity.isContinuingRayImpact()) && sourceTraceSequence > 0) {
                    var plan = dev.capsulearena.combat.SourceRangedImpactPlan.compile(
                            impactPath, impactVector(entity.getSourceTraceStart()), impactVector(entity.getSourceTraceEnd()),
                            entity.getImpactScaleRaw());
                    if (plan.active()) {
                        int id = manager.createEffect(def, minecraftVector(plan.position()));
                        var impact = manager.getEffect(id);
                        impact.setWorldBasis(minecraftVector(plan.right()), minecraftVector(plan.up()), minecraftVector(plan.forward()));
                        impact.setSourceAttachmentTransform(Vec3.ZERO, Vec3.ZERO, minecraftVector(plan.scale()));
                        entity.setClientImpactEffectId(id);
                    }
                } else {
                    int id=manager.createEffect(def,impactPosition);
                    var impact=manager.getEffect(id);
                    if(entity.isSourceMultiFactory()||((entity.wasSourceMovingConstructor()||entity.isImpactOnly())&&entity.hasSourceOrdinaryModelBasis())) {
                        var f=impactVector(entity.getSourceModelForward());var u=impactVector(entity.getSourceModelSecondary());
                        var axes=dev.capsulearena.combat.SourceProjectileOrientation.freeEffectBasis(f,u);
                        impact.setWorldBasis(minecraftVector(axes[0]),minecraftVector(axes[1]),minecraftVector(axes[2]));
                    }
                    impact.setSourceAttachmentTransform(Vec3.ZERO,Vec3.ZERO,
                            new Vec3(entity.getImpactScaleRaw(),entity.getImpactScaleRaw(),entity.getImpactScaleRaw()));
                    entity.setClientImpactEffectId(id);
                }
                if(Boolean.getBoolean("capsulearena.tests.enabled")&&(entity.getActorContactKey()!=null||entity.getActorShotKey()!=null))
                    dev.capsulearena.test.ArenaActorPacketClientTrace.createdImpact(entity,entity.getClientImpactEffectId());
            }
        }
        // Do not play CItem's 0196 here. Binary vtable E6C678+1C binds
        // 64C660 to CItem(type20); CMissile's E6C804+1C binds 6524E0 and
        // CHomingMissile delegates to it. Annotation names are not producers.
    }

    private static dev.capsulearena.combat.SourceRangedAimRuntime.Vec3 impactVector(Vec3 v) {
        return new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(v.x,v.y,v.z);
    }
    private static Vec3 minecraftVector(dev.capsulearena.combat.SourceRangedAimRuntime.Vec3 v) {
        return new Vec3(v.x(),v.y(),v.z());
    }
    private static void texturedRibbon(Matrix4f matrix, VertexConsumer consumer,
                                       Vector3f end, Vector3f axis) {
        texturedVertex(matrix, consumer, -axis.x, -axis.y, -axis.z, 0.0f, 1.0f, 0.9f);
        texturedVertex(matrix, consumer, end.x - axis.x, end.y - axis.y, end.z - axis.z, 0.0f, 0.0f, 0.9f);
        texturedVertex(matrix, consumer, end.x + axis.x, end.y + axis.y, end.z + axis.z, 1.0f, 0.0f, 0.9f);
        texturedVertex(matrix, consumer, axis.x, axis.y, axis.z, 1.0f, 1.0f, 0.9f);
    }

    private static void texturedVertex(Matrix4f matrix, VertexConsumer consumer,
                                       float x, float y, float z, float u, float v,
                                       float alpha) {
        consumer.addVertex(matrix, x, y, z)
                .setColor(1.0f, 1.0f, 1.0f, alpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0f, 1.0f, 0.0f);
    }

    @Override
    public ResourceLocation getTextureLocation(ArenaProjectileEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }

    public static void resetSourceSplitTelemetry() {
        splitObsEffectCreates = 0;
        splitObsEffectReuses = 0;
        splitObsSoundEvents = 0;
        splitObsMaximumActiveEffects = 0;
    }

    public static int sourceSplitEffectCreates() { return splitObsEffectCreates; }
    public static int sourceSplitEffectReuses() { return splitObsEffectReuses; }
    public static int sourceSplitSoundEvents() { return splitObsSoundEvents; }
    public static int sourceSplitMaximumActiveEffects() {
        return splitObsMaximumActiveEffects;
    }
}
