package dev.capsulearena.client.hud;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.data.HudPersona;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.ArenaBattleHudLayout;
import dev.capsulearena.hud.ArenaBattleHudState;
import dev.capsulearena.hud.PersonaHudRuntime;
import dev.capsulearena.network.UnitKillNoticePayload;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Draws the piloted unit's {@link HudPersona}: its fixed elements, counters, special stage and popup/kill/ticker
 * shows on the battle HUD (inside its pass, so hidden with it during special cinematics), and its bubble over the
 * unit and stamps over held targets in the world pass. Every text is a sprite of the unit's persona atlas. Nothing
 * is drawn for a unit without a persona.
 */
public final class ArenaPersonaHudRenderer {
    /** World size of one atlas pixel of a bubble or stamp, in blocks. */
    private static final double WORLD_PER_PIXEL = 0.008;
    /** Gap between stacked lines, in source pixels (screen) or atlas pixels (world). */
    private static final int LINE_GAP = 2;

    private static PersonaHudRuntime runtime;
    private static List<String> lastScreenSprites = List.of(), lastWorldSprites = List.of(), lastCinematicSprites = List.of();
    private static long killNotices;

    private ArenaPersonaHudRenderer() {}

    /** Test telemetry: the sprites drawn on the battle HUD / in the world by the last pass. */
    public static List<String> lastScreenSprites() { return lastScreenSprites; }
    public static List<String> lastWorldSprites() { return lastWorldSprites; }
    public static List<String> lastCinematicSprites() { return lastCinematicSprites; }
    public static long killNotices() { return killNotices; }
    public static PersonaHudRuntime runtime() { return runtime; }

    /** Client tick: observe the piloted unit; a unit change starts a new runtime. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !(mc.player.getVehicle() instanceof UnitEntity unit)
                || !unit.hasAppliedUnitDefinition() || unit.getUnitDefinition().getHudPersona() == null) {
            runtime = null;
            return;
        }
        HudPersona persona = unit.getUnitDefinition().getHudPersona();
        if (runtime == null || runtime.persona() != persona || runtime.unitId() != -1 && runtime.unitId() != unit.getId())
            runtime = new PersonaHudRuntime(persona);
        runtime.observe(observation(unit, mc.level));
    }

    public static void receiveKill(UnitKillNoticePayload notice) {
        killNotices++;
        if (runtime != null && runtime.unitId() == notice.attackerId()) runtime.kill(notice.victimId());
    }

    static PersonaHudRuntime.Observation observation(UnitEntity unit, ClientLevel level) {
        ArenaBattleHudState state = ArenaBattleHudState.capture(unit);
        int[] current = new int[4], max = new int[4];
        for (ArenaBattleHudState.WeaponState weapon : state.weapons()) {
            current[weapon.slot()] = weapon.ammoCurrent();
            max[weapon.slot()] = weapon.ammoMax();
        }
        List<Integer> held = new ArrayList<>();
        for (Entity entity : level.entitiesForRendering())
            if (entity instanceof UnitEntity victim && victim != unit && victim.isAlive()
                    && victim.getSourceSpecialHurtOwnerId() == unit.getId()) held.add(victim.getId());
        AttackState fsm = unit.getSyncedAttackFsmState();
        boolean guarding = fsm != null && fsm.getCategory() == AttackState.Category.GUARD;
        boolean idle = unit.getMovementState() == UnitEntity.STATE_IDLE && fsm == AttackState.IDLE;
        return new PersonaHudRuntime.Observation(unit.getId(),
                !dev.capsulearena.client.camera.ArenaSpecialCameraController.active(), state.specialFraction(),
                unit.getSpecialSpConsumeSequence(), unit.getSpecialAffectedTargetCount(), held, current, max, guarding,
                state.boostFraction(), idle, unit.getSourceSpReportedPacketSequence(),
                unit.getSourceSpReportedDamageRaw(), state.healthFraction(), unit.getSourceAmmoResetsUsed());
    }

    static ResourceLocation texture(HudPersona persona) {
        return ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),
                ("textures/"+ContentIdentity.root()+"/hud/") + persona.atlas() + ".png");
    }

    // ---------------------------------------------------------------- battle HUD
    /** Called from the battle HUD pass with its viewport (blending already set up there). */
    public static void renderScreen(GuiGraphics graphics, ArenaBattleHudLayout.Viewport viewport, float partialTick) {
        if (runtime == null) {
            lastScreenSprites = List.of();
            return;
        }
        HudPersona persona = runtime.persona();
        List<PersonaHudRuntime.Show> shows = runtime.shows();
        List<String> drawn = new ArrayList<>();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        for (HudPersona.Element element : persona.elements()) {
            String sprite = runtime.elementSprite(element, shows);
            draw(graphics, viewport, persona, element.anchor(), x(persona, element.x(), element.center(), sprite),
                    element.y(), sprite, runtime.elementTurn(element, partialTick), 1f);
            drawn.add(sprite);
        }
        for (HudPersona.Counter counter : persona.counters()) {
            List<String> glyphs = new ArrayList<>();
            if (!counter.prefix().isEmpty()) glyphs.add(counter.prefix());
            glyphs.addAll(runtime.digits(runtime.counterValue(counter)));
            if (!counter.suffix().isEmpty()) glyphs.add(counter.suffix());
            float x = counter.x();
            for (String glyph : glyphs) {
                draw(graphics, viewport, persona, counter.anchor(), x, counter.y(), glyph, 0, 1f);
                x += persona.sprite(glyph)[2] * (float) persona.scale() + (float) counter.tracking();
                drawn.add(glyph);
            }
        }
        String stage = runtime.stageSprite();
        if (stage != null) {
            HudPersona.Stages stages = persona.stages();
            draw(graphics, viewport, persona, stages.anchor(), stages.x(), stages.y(), stage, 0, 1f);
            drawn.add(stage);
        }
        for (PersonaHudRuntime.Show show : shows) {
            HudPersona.Place place = persona.places().get(show.place());
            if (place == null) continue; // world shows, and tickers (drawn as their element)
            float y = place.y();
            for (String sprite : show.sprites()) {
                draw(graphics, viewport, persona, place.anchor(), x(persona, place.x(), place.center(), sprite), y, sprite, 0,
                        show.alpha());
                y += persona.sprite(sprite)[3] * (float) persona.scale() + LINE_GAP;
                drawn.add(sprite);
            }
        }
        graphics.setColor(1f, 1f, 1f, 1f);
        lastScreenSprites = List.copyOf(drawn);
    }

    /** A sprite's left edge for a left or centre position. */
    private static float x(HudPersona persona, int x, boolean center, String sprite) {
        return center ? x - persona.sprite(sprite)[2] * (float) persona.scale() / 2f : x;
    }

    private static void draw(GuiGraphics graphics, ArenaBattleHudLayout.Viewport viewport, HudPersona persona,
                             String anchorName, float x, float y, String sprite, double turnDegrees, float alpha) {
        int[] rect = persona.sprite(sprite);
        float w = rect[2] * (float) persona.scale(), h = rect[3] * (float) persona.scale();
        ArenaBattleHudLayout.Anchor anchor = ArenaBattleHudLayout.Anchor.valueOf(anchorName);
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(viewport.anchorOffsetX(anchor), viewport.anchorOffsetY(anchor), 0f);
            pose.scale(viewport.scale(), viewport.scale(), 1f);
            pose.translate(x + w / 2f, y + h / 2f, 0f);
            if (turnDegrees != 0) pose.mulPose(Axis.ZP.rotationDegrees((float) turnDegrees));
            pose.scale(w / rect[2], h / rect[3], 1f);
            pose.translate(-rect[2] / 2f, -rect[3] / 2f, 0f);
            graphics.setColor(1f, 1f, 1f, alpha);
            graphics.blit(texture(persona), 0, 0, rect[2], rect[3], rect[0], rect[1], rect[2], rect[3],
                    persona.width(), persona.height());
        } finally {
            pose.popPose();
        }
    }

    // ---------------------------------------------------------------- world
    /** The bubble over the piloted unit and a stamp over each target its special holds. */
    public static void renderWorld(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (runtime == null || mc.level == null) {
            lastWorldSprites = List.of();
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        List<Billboard> boards = new ArrayList<>();
        for (PersonaHudRuntime.Show show : runtime.shows()) {
            Entity anchor = show.place().equals("bubble") ? mc.level.getEntity(runtime.unitId())
                    : show.place().equals("stamp") ? mc.level.getEntity(show.targetId()) : null;
            if (anchor == null) continue;
            Vec3 top = anchor.getPosition(partial).add(0, anchor.getBbHeight() + 0.35, 0);
            boards.add(new Billboard(top, show.sprites(), show.alpha()));
        }
        if (boards.isEmpty()) {
            lastWorldSprites = List.of();
            return;
        }
        lastWorldSprites = draw(event.getCamera(), runtime.persona(), boards);
    }

    /** The special's cinematic stage: only the stamps over the targets it holds (on stage), which is when they are
     * held; the bubble and the battle HUD wait for the ordinary passes. */
    public static void renderCinematic(Camera camera, float partial, java.util.Set<Integer> participants) {
        Minecraft mc = Minecraft.getInstance();
        if (runtime == null || mc.level == null) {
            lastCinematicSprites = List.of();
            return;
        }
        List<Billboard> boards = new ArrayList<>();
        for (PersonaHudRuntime.Show show : runtime.shows()) {
            if (!show.place().equals("stamp") || !participants.contains(show.targetId())) continue;
            Entity target = mc.level.getEntity(show.targetId());
            if (target != null)
                boards.add(new Billboard(target.getPosition(partial).add(0, target.getBbHeight() + 0.35, 0), show.sprites(), show.alpha()));
        }
        lastCinematicSprites = boards.isEmpty() ? List.of() : draw(camera, runtime.persona(), boards);
    }

    private record Billboard(Vec3 bottomCenter, List<String> sprites, float alpha) {}

    private static List<String> draw(Camera camera, HudPersona persona, List<Billboard> boards) {
        var shader = ArenaShaders.sourceUiShader();
        if (shader == null) throw new IllegalStateException("persona world shader missing");
        Vec3 right = new Vec3(new org.joml.Vector3f(1, 0, 0).rotate(camera.rotation()));
        Vec3 up = new Vec3(new org.joml.Vector3f(0, 1, 0).rotate(camera.rotation()));
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), write = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int sr = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dr = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                sa = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), da = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var oldShader = RenderSystem.getShader();
        int oldTexture = RenderSystem.getShaderTexture(0);
        float[] oldColor = RenderSystem.getShaderColor().clone();
        float oldRef = Objects.requireNonNull(shader.getUniform("AlphaRef")).getFloatBuffer().get(0);
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE), program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        int boundTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        List<String> drawn = new ArrayList<>();
        try {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            RenderSystem.setShader(() -> dev.capsulearena.client.compat.ShaderPackCompat.world(
                    ArenaShaders.sourceUiShader(), DefaultVertexFormat.POSITION_TEX_COLOR));
            RenderSystem.setShaderColor(1, 1, 1, 1);
            shader.safeGetUniform("AlphaRef").set(0f);
            RenderSystem.setShaderTexture(0, texture(persona));
            for (Billboard board : boards) {
                // Lines stack upward from the anchor, the first line on top.
                double lift = 0;
                for (int i = board.sprites().size() - 1; i >= 0; i--) {
                    String sprite = board.sprites().get(i);
                    int[] rect = persona.sprite(sprite);
                    double halfW = rect[2] * WORLD_PER_PIXEL / 2, height = rect[3] * WORLD_PER_PIXEL;
                    Vec3 center = board.bottomCenter().add(0, lift + height / 2, 0).subtract(camera.getPosition());
                    Vec3 x = right.scale(halfW), y = up.scale(height / 2);
                    Vec3[] corners = {center.subtract(x).add(y), center.subtract(x).subtract(y),
                            center.add(x).subtract(y), center.add(x).add(y)};
                    float u0 = (float) rect[0] / persona.width(), u1 = (float) (rect[0] + rect[2]) / persona.width();
                    float v0 = (float) rect[1] / persona.height(), v1 = (float) (rect[1] + rect[3]) / persona.height();
                    var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                    int color = (Math.clamp(Math.round(board.alpha() * 255), 0, 255) << 24) | 0xFFFFFF;
                    for (int c = 0; c < 4; c++) {
                        Vec3 v = corners[c];
                        buffer.addVertex((float) v.x, (float) v.y, (float) v.z)
                                .setUv(c < 2 ? u0 : u1, c == 0 || c == 3 ? v0 : v1).setColor(color);
                    }
                    BufferUploader.drawWithShader(buffer.buildOrThrow());
                    drawn.add(sprite);
                    lift += height + LINE_GAP * WORLD_PER_PIXEL;
                }
            }
        } finally {
            shader.safeGetUniform("AlphaRef").set(oldRef);
            RenderSystem.setShader(() -> oldShader);
            RenderSystem.setShaderTexture(0, oldTexture);
            RenderSystem.setShaderColor(oldColor[0], oldColor[1], oldColor[2], oldColor[3]);
            RenderSystem.blendFuncSeparate(sr, dr, sa, da);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(write);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.bindTexture(boundTexture);
            RenderSystem.activeTexture(activeTexture);
            GL20.glUseProgram(program);
        }
        return List.copyOf(drawn);
    }
}
