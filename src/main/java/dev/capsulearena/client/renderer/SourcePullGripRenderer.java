package dev.capsulearena.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.capsulearena.client.ArenaTextureManager;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.render.ArenaVertexEmitter;
import dev.capsulearena.combat.ArenaCombatSpatialAdapter;
import dev.capsulearena.combat.SourceProjectileOrientation;
import dev.capsulearena.combat.SourceRangedAimRuntime;
import dev.capsulearena.combat.SourceStatusPullTable;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The model that grips a unit during a drag: the striking weapon's grip model from the status
 * pull table, at the unit's collision sphere edge along the horizontal drag step, facing it
 * with up = (0, 1, 0), in its rest pose. It exists only while the unit is dragged. The sphere
 * is the one before the step's move, so the grip trails the unit by one step.
 */
public final class SourcePullGripRenderer {
    /** Test observation: where the grip was last drawn, relative to the unit position. */
    public record GripDraw(int weaponId, Vec3 offset, Vec3 facing, double tickStep, float scale, int tick) {}
    private static final Map<Integer, GripDraw> DRAWS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> SKIPS = new ConcurrentHashMap<>();

    private SourcePullGripRenderer() {}

    public static void render(UnitEntity unit, PoseStack poseStack, MultiBufferSource buffers, int light) {
        if (!unit.isClientPullPresented()) return;
        var grip = SourceStatusPullTable.get().grip(unit.getClientPullWeaponId());
        var definition = unit.getUnitDefinition();
        if (grip == null || definition == null || definition.getSourceMovementProfile() == null) { skip("no-grip"); return; }
        // The step is re-aimed at the attacker each update, so it faces it horizontally.
        if (!(unit.level().getEntity(unit.getClientPullAttackerId()) instanceof UnitEntity attacker)) { skip("no-attacker"); return; }
        Vec3 toward = attacker.position().subtract(unit.position());
        double reach = Math.hypot(toward.x, toward.z);
        if (reach < 1.0e-9) { skip("no-direction"); return; }
        Vec3 facing = new Vec3(toward.x / reach, 0.0, toward.z / reach);
        double horizontal = Math.hypot(unit.getX() - unit.xo, unit.getZ() - unit.zo);
        var profile = definition.getSourceMovementProfile();
        double unitScale = unit.getSourceModelBaseScaleRaw() / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        double radius = profile.unitExtentRaw31E() * unitScale;
        double edge = radius - horizontal / dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK;
        Vec3 offset = new Vec3(facing.x * edge, profile.unitCollisionCenterYRaw322() * unitScale, facing.z * edge);
        BakedArenaModel model = ArenaModelManager.getModel(ResourceLocation.fromNamespaceAndPath(
                ContentIdentity.namespace(), ContentIdentity.root() + "/models/" + modelFile(grip.modelPath())));
        if (model == null) { skip("no-model"); return; }
        float scale = ArenaCombatSpatialAdapter.toMinecraftModelScale(grip.scaleRaw());
        if (scale == 0) return;
        float[] matrix = SourceProjectileOrientation.ordinaryModelMatrix(
                new SourceRangedAimRuntime.Vec3(facing.x, facing.y, facing.z),
                new SourceRangedAimRuntime.Vec3(0, 1, 0), scale);
        poseStack.pushPose();
        poseStack.translate(offset.x, offset.y, offset.z);
        poseStack.mulPose(new Matrix4f().set(matrix));
        var pose = poseStack.last();
        boolean drawn = false;
        for (var bone : model.getMeshBones()) {
            for (var group : bone.meshGroups) {
                if (group.textureId == null || group.textureId.isBlank()) continue;
                ResourceLocation texture = ResourceLocation.fromNamespaceAndPath(
                        ContentIdentity.namespace(), "textures/" + ContentIdentity.root() + "/" + group.textureId + ".png");
                if (!ArenaTextureManager.ensureRegisteredIfAvailable(texture)) continue;
                ArenaVertexEmitter.emitGroup(buffers.getBuffer(RenderType.entityTranslucent(texture)), pose, group,
                        bone.restWorldTM, group.color, group.emissive ? LightTexture.FULL_BRIGHT : light,
                        OverlayTexture.NO_OVERLAY);
                drawn = true;
            }
        }
        poseStack.popPose();
        if (!drawn) skip("no-texture");
        if (drawn && Boolean.getBoolean("capsulearena.tests.enabled"))
            DRAWS.put(unit.getId(), new GripDraw(unit.getClientPullWeaponId(), offset, facing, horizontal, scale, unit.tickCount));
    }

    public static GripDraw lastDraw(int unitId) {
        return DRAWS.get(unitId);
    }

    public static void clearObservations() {
        DRAWS.clear();
        SKIPS.clear();
    }

    /** Test observation: how many frames of a running drag drew no grip, by reason. */
    public static Map<String, Integer> skippedFrames() {
        return Map.copyOf(SKIPS);
    }

    private static void skip(String reason) {
        if (Boolean.getBoolean("capsulearena.tests.enabled")) SKIPS.merge(reason, 1, Integer::sum);
    }

    private static String modelFile(String sourcePath) {
        String normalized = sourcePath.replace('\\', '/').toLowerCase(Locale.ROOT);
        return normalized.substring(normalized.lastIndexOf('/') + 1);
    }
}
