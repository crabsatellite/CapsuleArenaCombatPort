package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.ArenaTextureManager;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.compat.ShaderPackCompat;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.render.TextureResolver;
import dev.capsulearena.data.SourceSwordLightProfile;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.combat.ArenaCombatSpatialAdapter;
import dev.capsulearena.vfx.SourceMeshParticleRenderState.BlendFactors;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Current-client CSwordLight Catmull-Rom triangle-strip runtime. */
public final class ArenaSwordLightRuntime {
    private static final Map<Integer, Map<String, Trail>> TRAILS = new HashMap<>();
    private static final Map<Integer, UnitOwner> UNIT_OWNERS = new HashMap<>();
    private static final Map<Integer,FunnelOwner> FUNNEL_OWNERS=new HashMap<>();
    private static final class FunnelOwner {
        final dev.capsulearena.entity.ArenaProjectileEntity actor;
        final Object world;final java.util.UUID uuid;final BakedArenaModel model;
        final long modelGeneration;
        FunnelOwner(dev.capsulearena.entity.ArenaProjectileEntity actor,BakedArenaModel model){
            this.actor=actor;world=actor.level();uuid=actor.getUUID();this.model=model;
            modelGeneration=dev.capsulearena.client.model.ArenaModelManager.cacheGeneration();
        }
        boolean current(Object expectedWorld){
            return world==expectedWorld&&!actor.isRemoved()&&actor.level().getEntity(actor.getId())==actor
                    &&uuid.equals(actor.getUUID())&&modelGeneration==dev.capsulearena.client.model.ArenaModelManager.cacheGeneration();
        }
    }
    /** CModel attached-object Update,independent of frustum/parent Push. */
    public static void beginFunnelLogicalFrame(dev.capsulearena.client.animation.SourceModelFrameClock.Frame frame){
        for(var entry:List.copyOf(FUNNEL_OWNERS.entrySet())){
            if(!entry.getValue().current(frame.world())){clear(entry.getKey());continue;}
            advanceFunnel(entry.getValue(),frame);
        }
    }
    private static void advanceFunnel(FunnelOwner owner,dev.capsulearena.client.animation.SourceModelFrameClock.Frame frame){
        if(frame==null)return;
        var logical=dev.capsulearena.client.SourceReactionClientRuntime.currentLogicalFrame(owner.actor);
        var trails=TRAILS.get(owner.actor.getId());if(trails==null)return;
        for(var trail:trails.values())if(trail.funnelLifecycle!=null){
            if(trail.funnelLifecycle.advance(frame,owner.actor.level().tickRateManager().isEntityFrozen(owner.actor),logical,
                    owner.actor.getSourceFunnelSwordLightControls()))trail.logicalUpdates++;
        }
    }
    private static final class UnitOwner {
        final Object world, actor;
        final java.util.UUID uuid;
        final long modelOwnerGeneration;
        dev.capsulearena.combat.SourceSwordLightSlots.View view = dev.capsulearena.combat.SourceSwordLightSlots.EMPTY;
        UnitOwner(dev.capsulearena.entity.UnitEntity actor, long modelOwnerGeneration) {
            this.world = actor.level(); this.actor = actor; this.uuid = actor.getUUID();
            this.modelOwnerGeneration = modelOwnerGeneration;
        }
        boolean matches(dev.capsulearena.entity.UnitEntity next, long generation) {
            return world == next.level() && actor == next && uuid.equals(next.getUUID()) && modelOwnerGeneration == generation;
        }
        boolean current() {
            var unit = (dev.capsulearena.entity.UnitEntity) actor;
            var level = net.minecraft.client.Minecraft.getInstance().level;
            if (world != level || level == null || level.getEntity(unit.getId()) != unit || !uuid.equals(unit.getUUID())) return false;
            var owner = dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect(unit);
            return owner != null && owner.ownerGeneration() == modelOwnerGeneration;
        }
    }
    private static final Map<Integer, Long> RENDERED_DRAWS_BY_ENTITY = new HashMap<>();
    private static final Map<Integer, Long> TEXTURED_DRAWS_BY_ENTITY = new HashMap<>();
    private static final Map<Integer, Long> PARTICLE_BLEND_DRAWS_BY_ENTITY = new HashMap<>();
    private static final Map<Integer, Integer> LAST_RENDERED_MAX_ALPHA = new HashMap<>();
    private static final Map<Integer, String> LAST_RENDERED_SHADER = new HashMap<>();
    private static final Map<Integer, Integer> LAST_RENDERED_SOURCE_UNDEFINED_UV_PAIRS = new HashMap<>();
    public static final String SOURCE_UNDEFINED_UV_ADAPTER =
            "minecraft-deterministic-zero-for-source-allocator-indeterminate-first-use";
    private static long renderedFrameCount;

    private ArenaSwordLightRuntime() {}

    /** Fresh Push admission for this actual world frame, including roots not
     * drawn due to culling/early return. Does not age, sample, Stop or delete. */
    public static void beginWorldRenderAdmission() {
        for (var trails : TRAILS.values()) for (var trail : trails.values()) trail.submissionVisible = false;
    }

    private static boolean modelMatches(dev.capsulearena.combat.SourceSwordLightSlots.Slot slot,
                                        UnitDefinition definition, BakedArenaModel model) {
        if (definition == null || model == null || !slot.form().equals(definition.getUnitId())
                || !slot.model().equals(definition.getModelId())) return false;
        var identity = model.loadedAssetIdentity();
        return identity != null && identity.sha256().equals(slot.modelSha256())
                && identity.resource().equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/") + slot.model() + ".mod");
    }

    public static void update(
            dev.capsulearena.entity.UnitEntity entity,
            UnitDefinition definition,
            BakedArenaModel model,
            AnimationBinding binding,
            float modelScale,
            float floorMinY,
            Vec3 entityPosition,
            float entityYaw, SourceWeaponVisibility.Mask visibility) {
        int entityId = entity.getId();
        var liveOwner = dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect(entity);
        if (liveOwner == null) return; // no authenticated world/model lifetime
        UnitOwner owner = UNIT_OWNERS.get(entityId);
        if (owner == null || !owner.matches(entity, liveOwner.ownerGeneration())) {
            clear(entityId);
            owner = new UnitOwner(entity, liveOwner.ownerGeneration()); UNIT_OWNERS.put(entityId, owner);
        }
        var incoming = entity.getSourceSwordLightControls();
        if (incoming.revision() > owner.view.revision()) owner.view = incoming;
        else if (incoming.revision() == owner.view.revision() && !incoming.equals(owner.view))
            throw new IllegalStateException("conflicting sword-light bank revision");
        var view = owner.view;
        long worldFrame = dev.capsulearena.client.camera.ArenaCameraController.appliedFrames();
        Map<String, Trail> entityTrails = TRAILS.computeIfAbsent(
                entityId, unused -> new LinkedHashMap<>());
        // Only an authoritative pointer deletion/reconstruction removes old
        // geometry. A shorter/disabled new list leaves higher slots intact.
        entityTrails.values().removeIf(trail -> view.slots().stream().noneMatch(slot -> slot.sameObject(trail.unitSlot)));
        entityTrails.values().forEach(trail -> trail.submissionVisible = false);
        for (var slot : view.slots()) {
            Trail trail = entityTrails.get(slot.key());
            if (trail != null) trail.unitControls.consume(slot.controls(), trail.geometry);
            boolean currentModel = definition != null && view.activeForm().equals(definition.getUnitId())
                    && modelMatches(slot, definition, model);
            if (!currentModel || model == null || binding == null || !model.hasSourceNodeExact(slot.node())) continue;
            // A first ready geometry takes a present-time baseline, never old
            // poses or controls from a formerly constructed model instance.
            if (trail == null) {
                trail = new Trail(slot.profile()); trail.unitSlot = slot;
                trail.unitControls.consume(slot.controls(), trail.geometry);
                entityTrails.put(slot.key(), trail);
            }
            String node = slot.node();
            boolean visible = model.isEffectAttachmentVisible(node, visibility);
            float[] worldTm = binding.getSourceNodeWorldTMExact(node);
            if (worldTm == null) {
                trail.updateGeometry(worldFrame, null, false);
                continue;
            }
            BoneSample sample = worldSample(
                    worldTm, modelScale, floorMinY, entityPosition, entityYaw,
                    slot.profile().widthBlocks());
            trail.updateGeometry(worldFrame, sample, visible);
        }
    }

    /** Per-Push admission only. This must also run on render-only model draws;
     * it never advances geometry, samples a pose, or changes the Play latch. */
    public static void updateRenderVisibility(int entityId,UnitDefinition definition,BakedArenaModel model,
            SourceWeaponVisibility.Mask visibility) {
        var trails=TRAILS.get(entityId);if(trails==null)return;
        trails.values().forEach(trail->trail.submissionVisible=false);
        if(definition==null||model==null)return;
        // Only the original attached model may submit a surviving slot. Same
        // node names in the new model do not transfer its parent ownership.
        for (var trail : trails.values()) if (trail.unitSlot != null) {
            var slot = trail.unitSlot;
            var owner = UNIT_OWNERS.get(entityId);
            if (owner != null && owner.view.activeForm().equals(definition.getUnitId())
                    && modelMatches(slot, definition, model))
                trail.submissionVisible = trail.sampleAvailable && model.hasSourceNodeExact(slot.node())
                        && model.isEffectAttachmentVisible(slot.node(), visibility);
        }
        // Standalone/funnel trails have their own constructor/control owner.
        var profile=definition.getSourceSwordLightProfile();
        for(var candidate:SourceSwordLightConstruction.resolve(profile.widthRaw(),definition.getSourceSwordLightConstructorNodes(),model::hasSourceNodeExact)){
            var trail=trails.get(candidate.identity());
            if(candidate.attachedToModel()&&trail!=null&&trail.unitSlot==null&&trail.profile.equals(profile))
                trail.submissionVisible=trail.sampleAvailable&&model.isEffectAttachmentVisible(candidate.nodeName(),visibility);
        }
    }

    /**
     * CFunnel/FakeFunnel setup 0x00640E90 constructs two CSwordLights on the
     * literal {@code tale_01}/{@code tale_02} actor nodes using the owning
     * CUnit's 0011 profile. The actor has a full yaw/pitch scene transform, so
     * this path consumes the same pure model matrix as the projectile mesh
     * renderer instead of the ground-unit yaw-only adapter above.
     */
    public static void updateFunnelActor(
            dev.capsulearena.entity.ArenaProjectileEntity entity,
            SourceSwordLightProfile profile,
            BakedArenaModel model,
            AnimationBinding binding,
            Matrix4f actorModelTransform,
            Vec3 actorPosition,
            boolean modelVisible) {
        int entityId=entity.getId();
        if (profile == null || !profile.enabled() || model == null
                || binding == null || actorModelTransform == null
                || actorPosition == null) {
            clear(entityId);
            return;
        }
        List<String> nodes = List.of("tale_01", "tale_02");
        var frame=dev.capsulearena.client.renderer.UnitMeshRenderer.currentWorldModelFrame();
        if(frame==null||frame.world()!=entity.level())return;
        var owner=FUNNEL_OWNERS.get(entityId);
        if(owner==null||owner.actor!=entity||owner.model!=model||!owner.current(frame.world())){
            clear(entityId);owner=new FunnelOwner(entity,model);FUNNEL_OWNERS.put(entityId,owner);
        }
        long worldFrame=frame.serial();
        Map<String, Trail> entityTrails = TRAILS.computeIfAbsent(
                entityId, unused -> new LinkedHashMap<>());
        var construction = SourceSwordLightConstruction.resolve(
                profile.widthRaw(), nodes,
                name -> model.getAllBones().stream().anyMatch(bone -> bone.name.equals(name)));
        var attached = construction.stream()
                .filter(SourceSwordLightConstruction.Candidate::attachedToModel).toList();
        entityTrails.keySet().removeIf(key -> attached.stream()
                .noneMatch(candidate -> candidate.identity().equals(key)));
        for(var candidate:attached){
            Trail trail=entityTrails.compute(candidate.identity(),(unused,existing)->
                    existing!=null&&existing.profile.equals(profile)?existing:new Trail(profile));
            if(trail.funnelLifecycle==null)trail.funnelLifecycle=new SourceFunnelTailLifecycle(trail.geometry,entity.getSourceFunnelSwordLightControls());
        }
        // First ready registration happens after the world hook. Consume this
        // exact admitted receipt now,before its first Push;duplicates are no-ops.
        advanceFunnel(owner,frame);
        for (var candidate : attached) {
            String key = candidate.identity();
            Trail trail = entityTrails.get(key);
            float[] worldTm = binding.getSourceNodeWorldTMExact(candidate.nodeName());
            BoneSample sample = worldTm != null
                    ? funnelWorldSample(worldTm, actorModelTransform,
                    actorPosition, profile.widthBlocks()) : null;
            trail.pushFunnel(worldFrame, sample, modelVisible && sample != null);
            // Queue admission is per real draw, even if the separate geometry
            // update was already consumed in this logical/frame clock.
            trail.submissionVisible = modelVisible && sample != null;
        }
    }

    public static void render(Camera camera) {
        render(camera, -1);
    }

    /** Test isolation entry point; {@code entityId < 0} renders every trail. */
    public static void render(Camera camera, int entityId) {
        for (Map.Entry<Integer, Map<String, Trail>> entity : TRAILS.entrySet()) {
            if (entityId >= 0 && entity.getKey() != entityId) continue;
            var owner = UNIT_OWNERS.get(entity.getKey());
            if (owner != null && !owner.current()) continue; // stale/unready replacement cannot submit old vertices
            int maximumSubmittedAlpha = 0;
            String submittedShader = "";
            int sourceUndefinedUvPairs = 0;
            for (Trail trail : entity.getValue().values()) {
                if (renderTrail(trail, camera)) {
                    dev.capsulearena.test.ArenaStreakSubmissionTrace.sword(entity.getKey(),trail.profile.texturePath(),trail.geometry);
                    for (int index = 0; index < trail.geometry.pairCount(); index++) {
                        var pair = trail.geometry.pair(index);
                        maximumSubmittedAlpha = Math.max(maximumSubmittedAlpha,
                                Math.max(pair.centerColor() >>> 24, pair.edgeColor() >>> 24));
                        if (!trail.profile.texturePath().isBlank()
                                && !trail.geometry.sourceDefinedUv(index)) {
                            sourceUndefinedUvPairs++;
                        }
                    }
                    var shader = RenderSystem.getShader();
                    submittedShader = shader != null ? shader.getName() : "";
                    RENDERED_DRAWS_BY_ENTITY.merge(entity.getKey(), 1L, Long::sum);
                    if (!trail.profile.texturePath().isBlank()) {
                        TEXTURED_DRAWS_BY_ENTITY.merge(entity.getKey(), 1L, Long::sum);
                    }
                    if (trail.profile.blendModeRaw() == 7) {
                        PARTICLE_BLEND_DRAWS_BY_ENTITY.merge(
                                entity.getKey(), 1L, Long::sum);
                    }
                }
            }
            LAST_RENDERED_MAX_ALPHA.put(entity.getKey(), maximumSubmittedAlpha);
            LAST_RENDERED_SHADER.put(entity.getKey(), submittedShader);
            LAST_RENDERED_SOURCE_UNDEFINED_UV_PAIRS.put(
                    entity.getKey(), sourceUndefinedUvPairs);
        }
    }

    /** Maximum alpha byte actually submitted during this entity's latest draw pass. */
    public static int lastRenderedMaximumAlphaByte(int entityId) {
        return LAST_RENDERED_MAX_ALPHA.getOrDefault(entityId, 0);
    }

    public static String lastRenderedShaderName(int entityId) {
        return LAST_RENDERED_SHADER.getOrDefault(entityId, "");
    }

    /**
     * Count of pairs submitted with the explicit deterministic-zero adapter
     * because the original fixed-buffer UV bytes were allocator-indeterminate.
     */
    public static int lastRenderedSourceUndefinedUvPairCount(int entityId) {
        return LAST_RENDERED_SOURCE_UNDEFINED_UV_PAIRS.getOrDefault(entityId, 0);
    }

    public static boolean hasRenderableTrail(int entityId) {
        Map<String, Trail> trails = TRAILS.get(entityId);
        return trails != null && trails.values().stream().anyMatch(Trail::renderable);
    }

    public static int constructedTrailCount(int entityId) {
        var trails = TRAILS.get(entityId);
        return trails == null ? 0 : trails.size();
    }

    public static boolean hasConstructedTrail(int entityId, int sourceSlot, String nodeName) {
        var trails = TRAILS.get(entityId);
        return trails != null && trails.containsKey(sourceSlot + ":" + nodeName);
    }

    /** Read-only evidence of the tuple actually consumed by real geometry;
     * authoritative metadata alone cannot prove client consumption. */
    public record UnitControlProbe(int ordinal, long generation, String attachedForm, String node,
            dev.capsulearena.combat.SourceSwordLightPlayback.Snapshot consumed, boolean playing, int pairs) {}
    public static List<UnitControlProbe> inspectUnitControls(int entityId) {
        var trails = TRAILS.get(entityId); if (trails == null) return List.of();
        return trails.values().stream().filter(trail -> trail.unitSlot != null).map(trail -> new UnitControlProbe(
                trail.unitSlot.ordinal(), trail.unitSlot.generation(), trail.unitSlot.form(), trail.unitSlot.node(),
                trail.unitControls.consumed(), trail.geometry.active(), trail.geometry.pairCount())).toList();
    }

    public static int renderablePairCount(int entityId) {
        Map<String, Trail> trails = TRAILS.get(entityId);
        return trails == null ? 0 : trails.values().stream()
                .mapToInt(Trail::renderablePairCount).sum();
    }

    public static int renderableTrailCount(int entityId) {
        Map<String, Trail> trails = TRAILS.get(entityId);
        return trails == null ? 0 : (int) trails.values().stream()
                .filter(Trail::renderable).count();
    }

    public static long renderedDrawCount(int entityId) {
        return RENDERED_DRAWS_BY_ENTITY.getOrDefault(entityId, 0L);
    }

    /** Read-only current trail state for actual-client lifecycle evidence. */
    public record TrailProbe(String node,boolean playing,boolean submissionVisible,boolean renderable,
            int pairs,int controls,int tailVertices,SourceSwordLightGeometry.Point firstCenter,long worldFrame,
            long logicalUpdates,int maximumAlphaByte) {}
    public static List<TrailProbe> inspectTrails(int entityId) {
        var result=new java.util.ArrayList<TrailProbe>();
        var trails=TRAILS.get(entityId);if(trails==null)return List.of();
        trails.forEach((node,trail)->{var g=trail.geometry;result.add(new TrailProbe(node,g.active(),trail.submissionVisible,
                trail.renderable(),g.pairCount(),g.controlCount(),g.tailVertexCount(),g.pairCount()==0?null:g.pair(0).center(),trail.lastWorldFrame,
                trail.logicalUpdates,maximumAlpha(g)));});
        return List.copyOf(result);
    }
    private static int maximumAlpha(SourceSwordLightGeometry geometry){
        int maximum=0;
        for(int i=0;i<geometry.pairCount();i++)maximum=Math.max(maximum,Math.max(geometry.pair(i).centerColor()>>>24,geometry.pair(i).edgeColor()>>>24));
        return maximum;
    }

    public static long texturedDrawCount(int entityId) {
        return TEXTURED_DRAWS_BY_ENTITY.getOrDefault(entityId, 0L);
    }

    public static long particleBlendDrawCount(int entityId) {
        return PARTICLE_BLEND_DRAWS_BY_ENTITY.getOrDefault(entityId, 0L);
    }

    public static long renderedFrameCount() {
        return renderedFrameCount;
    }

    public static void clear(int entityId) {
        UNIT_OWNERS.remove(entityId);
        FUNNEL_OWNERS.remove(entityId);
        TRAILS.remove(entityId);
        RENDERED_DRAWS_BY_ENTITY.remove(entityId);
        TEXTURED_DRAWS_BY_ENTITY.remove(entityId);
        PARTICLE_BLEND_DRAWS_BY_ENTITY.remove(entityId);
        LAST_RENDERED_MAX_ALPHA.remove(entityId);
        LAST_RENDERED_SHADER.remove(entityId);
        LAST_RENDERED_SOURCE_UNDEFINED_UV_PAIRS.remove(entityId);
    }

    public static void clearAll() {
        UNIT_OWNERS.clear();
        FUNNEL_OWNERS.clear();
        TRAILS.clear();
        RENDERED_DRAWS_BY_ENTITY.clear();
        TEXTURED_DRAWS_BY_ENTITY.clear();
        PARTICLE_BLEND_DRAWS_BY_ENTITY.clear();
        LAST_RENDERED_MAX_ALPHA.clear();
        LAST_RENDERED_SHADER.clear();
        LAST_RENDERED_SOURCE_UNDEFINED_UV_PAIRS.clear();
        renderedFrameCount = 0;
    }

    private static BoneSample worldSample(
            float[] worldTm, float modelScale, float floorMinY,
            Vec3 entityPosition, float entityYaw, float widthBlocks) {
        double yaw = Math.toRadians(-entityYaw);
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        double bx = worldTm[12] * modelScale;
        double by = (worldTm[13] - floorMinY) * modelScale;
        double bz = -worldTm[14] * modelScale;
        Vec3 center = entityPosition.add(
                bx * cos + bz * sin,
                by,
                -bx * sin + bz * cos);

        // CSwordLight::PushSceneManager uses row 1 (_21/_22/_23) of the
        // parent bone world matrix, normalizes it, then multiplies by +0xF42.
        double dx = worldTm[4];
        double dy = worldTm[5];
        double dz = -worldTm[6];
        double wx = dx * cos + dz * sin;
        double wz = -dx * sin + dz * cos;
        Vec3 direction = new Vec3(wx, dy, wz);
        if (direction.lengthSqr() < 1.0E-12) direction = new Vec3(0.0, 1.0, 0.0);
        direction = direction.normalize();
        return new BoneSample(center, center.add(direction.scale(widthBlocks)));
    }

    private static BoneSample funnelWorldSample(
            float[] worldTm, Matrix4f actorModelTransform,
            Vec3 actorPosition, float widthBlocks) {
        Vector3f centerLocal = new Vector3f(
                worldTm[12], worldTm[13], -worldTm[14]);
        actorModelTransform.transformPosition(centerLocal);
        Vec3 center = actorPosition.add(
                centerLocal.x, centerLocal.y, centerLocal.z);

        Vector3f directionLocal = new Vector3f(
                worldTm[4], worldTm[5], -worldTm[6]);
        actorModelTransform.transformDirection(directionLocal);
        Vec3 direction = new Vec3(
                directionLocal.x, directionLocal.y, directionLocal.z);
        if (direction.lengthSqr() < 1.0E-12) direction = new Vec3(0.0, 1.0, 0.0);
        direction = direction.normalize();
        return new BoneSample(center, center.add(direction.scale(widthBlocks)));
    }

    public record SwordLightBlendState(BlendFactors factors, int equation) {}

    /** Native CSwordLight::RenderCallback (0x100432F0) blend modes 0..7. */
    public static SwordLightBlendState resolveBlendState(int blendModeRaw) {
        return switch (blendModeRaw) {
            case 1 -> new SwordLightBlendState(new BlendFactors(GL11.GL_ONE_MINUS_DST_COLOR, GL11.GL_ONE, true), GL14.GL_FUNC_ADD);
            case 2 -> new SwordLightBlendState(new BlendFactors(GL11.GL_DST_COLOR, GL11.GL_ZERO, true), GL14.GL_FUNC_ADD);
            case 3 -> new SwordLightBlendState(new BlendFactors(GL11.GL_ONE, GL11.GL_ONE, true), GL14.GL_FUNC_ADD);
            case 4 -> new SwordLightBlendState(new BlendFactors(GL11.GL_ONE, GL11.GL_ONE, true), GL14.GL_FUNC_SUBTRACT);
            case 5 -> new SwordLightBlendState(new BlendFactors(GL11.GL_ONE, GL11.GL_ONE, true), GL14.GL_MAX);
            case 6 -> new SwordLightBlendState(new BlendFactors(GL11.GL_ONE, GL11.GL_ONE, true), GL14.GL_MIN);
            // CRenderer::SetParticleAlphaState: SRC_ALPHA / ONE.
            case 7 -> new SwordLightBlendState(new BlendFactors(GlConst.GL_SRC_ALPHA, GlConst.GL_ONE, true), GL14.GL_FUNC_ADD);
            default -> new SwordLightBlendState(new BlendFactors(GlConst.GL_SRC_ALPHA, GlConst.GL_ONE_MINUS_SRC_ALPHA, true), GL14.GL_FUNC_ADD);
        };
    }

    private static boolean renderTrail(Trail trail, Camera camera) {
        if (!trail.renderable()) return false;
        SourceSwordLightProfile profile = trail.profile;
        boolean textured = !profile.texturePath().isBlank();
        ResourceLocation texture = textured
                ? TextureResolver.resolve(profile.texturePath()) : null;
        if (textured && (texture == null
                || !ArenaTextureManager.ensureRegisteredIfAvailable(texture))) {
            return false;
        }
        ShaderInstance sourceShader = ArenaShaders.swordLightShader(textured);
        if (sourceShader == null) {
            throw new IllegalStateException("Source CSwordLight alpha-test shader is not registered");
        }

        SwordLightBlendState blendState = resolveBlendState(profile.blendModeRaw());
        float oldFogStart = RenderSystem.getShaderFogStart();
        float oldFogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.enableBlend();
        RenderSystem.blendEquation(blendState.equation());
        RenderSystem.blendFunc(blendState.factors().sourceFactor(), blendState.factors().destinationFactor());
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        // CSwordLight::RenderCallback 0x100432F0 calls SetAlphaTest(true, 0).
        // Keep the source alpha-test shader even under Iris so additive/screen
        // trails with AlphaRef=0 draw via ShaderPackCompat.drawEffect rather than
        // Iris's world entity program (which forces SRC_ALPHA/ONE_MINUS_SRC_ALPHA).
        RenderSystem.setShader(() -> sourceShader);
        sourceShader.safeGetUniform("AlphaRef").set(0.0f);
        if (textured) {
            RenderSystem.setShaderTexture(0, texture);
        }

        BufferBuilder builder = Tesselator.getInstance().begin(
                VertexFormat.Mode.TRIANGLE_STRIP,
                textured ? DefaultVertexFormat.POSITION_TEX_COLOR
                        : DefaultVertexFormat.POSITION_COLOR);
        Vec3 cameraPosition = camera.getPosition();
        int pairCount = trail.geometry.pairCount();
        for (int index = 0; index < pairCount; index++) {
            var pair = trail.geometry.pair(index);
            emit(builder, toMinecraft(pair.center()).subtract(cameraPosition), pair.centerColor(),
                    textured, pair.u(), pair.centerV());
            emit(builder, toMinecraft(pair.edge()).subtract(cameraPosition), pair.edgeColor(),
                    textured, pair.u(), pair.edgeV());
        }
        try (MeshData mesh = builder.buildOrThrow()) {
            RenderSystem.setShaderFogStart(Float.MAX_VALUE);
            RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
            ShaderPackCompat.drawEffect(mesh, blendState.factors(), blendState.equation());
        } finally {
            RenderSystem.setShaderFogStart(oldFogStart);
            RenderSystem.setShaderFogEnd(oldFogEnd);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.blendEquation(GlConst.GL_FUNC_ADD);
            RenderSystem.defaultBlendFunc();
        }
        renderedFrameCount++;
        return true;
    }

    private static void emit(BufferBuilder builder, Vec3 position, int argb,
                             boolean textured, float u, float v) {
        int red = argb >>> 16 & 0xFF;
        int green = argb >>> 8 & 0xFF;
        int blue = argb & 0xFF;
        int alphaByte = argb >>> 24;
        var vertex = builder.addVertex(
                (float) position.x, (float) position.y, (float) position.z);
        if (textured) vertex.setUv(u, v);
        vertex.setColor(red, green, blue, alphaByte);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static SourceSwordLightGeometry.Point toSource(Vec3 value) {
        double scale = ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        return new SourceSwordLightGeometry.Point(value.x * scale, value.y * scale, value.z * scale);
    }

    private static Vec3 toMinecraft(SourceSwordLightGeometry.Point value) {
        double scale = ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        return new Vec3(value.x() / scale, value.y() / scale, value.z() / scale);
    }

    private record BoneSample(Vec3 center, Vec3 edge) {}

    private static final class Trail {
        private final SourceSwordLightProfile profile;
        private final SourceSwordLightGeometry geometry;
        private final SourceSwordLightControlCursor unitControls = new SourceSwordLightControlCursor();
        private dev.capsulearena.combat.SourceSwordLightSlots.Slot unitSlot;
        private SourceFunnelTailLifecycle funnelLifecycle;
        private long lastWorldFrame = Long.MIN_VALUE;
        private long logicalUpdates;
        private boolean submissionVisible;
        private boolean sampleAvailable;

        private Trail(SourceSwordLightProfile profile) {
            this.profile = profile;
            geometry = new SourceSwordLightGeometry(profile.interpolationDistanceRaw(),
                    profile.alphaDecayPerRender(), profile.centerColorArgb(), profile.edgeColorArgb(),
                    !profile.texturePath().isBlank());
        }

        private void pushFunnel(long worldFrame,BoneSample sample,boolean visible){
            if (worldFrame == lastWorldFrame) return;
            lastWorldFrame=worldFrame;sampleAvailable=sample!=null;
            submissionVisible=visible&&sampleAvailable;
            if(submissionVisible)funnelLifecycle.push(worldFrame,toSource(sample.center()),toSource(sample.edge()));
        }

        private void updateGeometry(long worldFrame, BoneSample sample, boolean visible) {
            if (worldFrame == lastWorldFrame) return;
            lastWorldFrame = worldFrame;
            // Native hidden parents keep child Update/fade but skip child
            // PushSceneManager entirely. Hide/show is not a Play/Stop event.
            sampleAvailable = sample != null;
            submissionVisible = visible && sampleAvailable;
            geometry.update();
            logicalUpdates++;
            if (geometry.active() && submissionVisible) geometry.push(toSource(sample.center()), toSource(sample.edge()));
        }

        private boolean renderable() { return submissionVisible && geometry.renderable(); }
        private int renderablePairCount() { return renderable() ? geometry.pairCount() : 0; }
    }
}
