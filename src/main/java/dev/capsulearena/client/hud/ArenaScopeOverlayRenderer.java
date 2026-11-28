package dev.capsulearena.client.hud;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ArenaTextureManager;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationState;
import dev.capsulearena.client.animation.ArenaAnimationManager;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.ArenaSniperKeyInput;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.render.SourceNodeRenderPolicy;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.ScopeOverlayClock;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** Draws an optional content-authored camera model below the weapon cursor. */
public final class ArenaScopeOverlayRenderer {
    private static final ResourceLocation DESCRIPTOR =
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "hud/scope_overlay.json");
    private static final int UPDATES_PER_TICK = 3;
    private static final float[] SCALES = new float[UPDATES_PER_TICK + 1];

    private static Definition definition;
    private static Overlay loaded;
    private static boolean lookupComplete;
    private static boolean loadRejected;
    private static UnitEntity pilot;
    private static ScopeOverlayClock clock;
    private static long ticks;
    private static final Matrix4f VIEW_PROJECTION = new Matrix4f();

    private record Definition(ResourceLocation model, ResourceLocation clip, float distance,
                              float playbackRate, ScopeOverlayClock.Profile scale) {}
    private record Layer(int node, BakedArenaModel.BakedMeshGroup mesh,
                         ResourceLocation texture, SourceNodeRenderPolicy policy) {}
    private record Overlay(AnimationBinding binding, SkeletonPose pose, List<Layer> layers) {}

    private ArenaScopeOverlayRenderer() {}

    public static void reload() {
        lookupComplete = loadRejected = false;
        definition = null;
        loaded = null;
        reset();
    }

    public static void reset() {
        pilot = null;
        clock = null;
        ticks = 0;
    }

    public static void tick(UnitEntity unit) {
        if (unit == null) {
            reset();
            return;
        }
        if (!unit.hasAppliedUnitDefinition() || definition() == null || Minecraft.getInstance().isPaused()) return;
        if (pilot != unit) {
            reset();
            pilot = unit;
            clock = new ScopeOverlayClock(definition.scale());
        }
        boolean scoped = ArenaSniperKeyInput.cameraScoped(unit);
        SCALES[0] = clock.scale();
        for (int step = 1; step <= UPDATES_PER_TICK; step++) {
            SCALES[step] = clock.advance(scoped);
        }
        ticks++;
    }

    public static void render(GuiGraphics graphics, UnitEntity unit, float partialTick) {
        if (!unit.hasAppliedUnitDefinition() || !ArenaSniperKeyInput.cameraScoped(unit)
                || definition() == null || overlay() == null) return;
        var window = Minecraft.getInstance().getWindow();
        if (window.getWidth() <= 0 || window.getHeight() <= 0) return;
        float partial = Mth.clamp(partialTick, 0, 1);
        float substep = partial * UPDATES_PER_TICK;
        int step = Math.min(UPDATES_PER_TICK - 1, (int)substep);
        float scale = pilot == unit ? Mth.lerp(substep - step, SCALES[step], SCALES[step + 1])
                : definition.scale().initial();
        var clip = loaded.binding().getClip();
        double elapsed = (pilot == unit ? ticks : 0) + (double)partial;
        float frame = (float)(elapsed * AnimationState.FRAME_RATE_RATIO * definition.playbackRate()
                % Math.max(1, clip.getNumFrames()));
        loaded.pose().computeFromClip(clip, frame);
        loaded.binding().applyToModel(loaded.pose());
        draw(graphics, (float)window.getWidth() / window.getHeight(),
                ArenaCameraController.fov(partial), scale / definition.distance());
    }

    private static Definition definition() {
        if (lookupComplete) return definition;
        lookupComplete = true;
        var resource = Minecraft.getInstance().getResourceManager().getResource(DESCRIPTOR);
        if (resource.isEmpty()) return null;
        try (var reader = resource.get().openAsReader()) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (root.get("version").getAsInt() != 1) throw new IllegalArgumentException("unsupported version");
            JsonObject scale = root.getAsJsonObject("scale");
            definition = new Definition(ResourceLocation.parse(root.get("model").getAsString()),
                    ResourceLocation.parse(root.get("clip").getAsString()),
                    positive(root, "distance"), positive(root, "playbackRate"),
                    new ScopeOverlayClock.Profile(positive(scale, "initial"), positive(scale, "engageTarget"),
                            positive(scale, "settled"), positive(scale, "engageRate"),
                            positive(scale, "releaseRate"), positive(scale, "releaseThreshold")));
        } catch (IOException | RuntimeException e) {
            CapsuleArena.LOGGER.error("Invalid scope overlay definition {}", DESCRIPTOR, e);
        }
        return definition;
    }

    private static float positive(JsonObject object, String field) {
        float value = object.get(field).getAsFloat();
        if (!Float.isFinite(value) || value <= 0) throw new IllegalArgumentException("invalid " + field);
        return value;
    }

    private static Overlay overlay() {
        if (loaded != null || loadRejected) return loaded;
        var model = ArenaModelManager.getModel(definition.model());
        var clip = ArenaAnimationManager.getClip(definition.clip());
        if (model != null && clip != null) {
            var binding = ArenaAnimationManager.getBinding(definition.clip(), definition.model(), clip, model);
            if (binding.getUnresolvedMeshBoneCount() == 0) {
                var layers = new ArrayList<Layer>();
                for (var bone : model.getMeshBones()) {
                    for (var mesh : bone.meshGroups) {
                        if (mesh.indices.length == 0) continue;
                        var texture = mesh.textureId == null ? ArenaTextureManager.sourceUntexturedMaterialTexture()
                                : ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),
                                        "textures/" + ContentIdentity.root() + "/" + mesh.textureId + ".png");
                        if (mesh.textureId != null && !ArenaTextureManager.ensureRegisteredIfAvailable(texture)) {
                            CapsuleArena.LOGGER.error("Missing scope overlay texture {}", texture);
                            loadRejected = true;
                            return null;
                        }
                        layers.add(new Layer(model.sourceIndex(bone), mesh, texture,
                                SourceNodeRenderPolicy.fromProperties(bone.sourceProperties)));
                    }
                }
                if (!layers.isEmpty()) {
                    loaded = new Overlay(binding, new SkeletonPose(clip.getBoneCount()), List.copyOf(layers));
                    return loaded;
                }
            }
        }
        loadRejected = true;
        CapsuleArena.LOGGER.error("Unable to bind scope overlay model {} and clip {}",
                definition.model(), definition.clip());
        return null;
    }

    private static void draw(GuiGraphics graphics, float aspect, float fov, float scale) {
        graphics.flush();
        var projection = RenderSystem.getProjectionMatrix();
        var sorting = RenderSystem.getVertexSorting();
        var shader = RenderSystem.getShader();
        int texture = RenderSystem.getShaderTexture(0);
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        var modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix().identity();
        try {
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(VIEW_PROJECTION.setPerspective(fov, aspect, .01f, 100f),
                    VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            for (var layer : loaded.layers()) {
                if (layer.policy().cull()) RenderSystem.enableCull();
                else RenderSystem.disableCull();
                switch (layer.policy().blend()) {
                    case NORMAL -> RenderSystem.defaultBlendFunc();
                    case SCREEN -> RenderSystem.blendFunc(GL11.GL_ONE_MINUS_DST_COLOR, GL11.GL_ONE);
                    case ADDITIVE -> RenderSystem.blendFunc(GL11.GL_ONE, GL11.GL_ONE);
                }
                RenderSystem.setShaderTexture(0, layer.texture());
                drawLayer(layer, scale);
            }
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.setProjectionMatrix(projection, sorting);
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.depthMask(depthWrite);
            if (cull) RenderSystem.enableCull();
            else RenderSystem.disableCull();
            if (depthTest) RenderSystem.enableDepthTest();
            else RenderSystem.disableDepthTest();
        }
    }

    private static void drawLayer(Layer layer, float scale) {
        float[] pose = loaded.binding().getCorrectedWorldTM(layer.node());
        var mesh = layer.mesh();
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (short rawIndex : mesh.indices) {
            int vertex = Short.toUnsignedInt(rawIndex);
            int i = vertex * 3;
            float x = mesh.positions[i], y = mesh.positions[i + 1], z = mesh.positions[i + 2];
            // Camera space with the model origin one normalized unit in front of the eye.
            buffer.addVertex((pose[0]*x + pose[4]*y + pose[8]*z + pose[12]) * scale,
                            (pose[1]*x + pose[5]*y + pose[9]*z + pose[13]) * scale,
                            -1 - (pose[2]*x + pose[6]*y + pose[10]*z + pose[14]) * scale)
                    .setUv(mesh.uvs[vertex * 2], mesh.uvs[vertex * 2 + 1]).setColor(mesh.color);
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
    }
}
