package dev.capsulearena.combat;

import dev.capsulearena.animation.obs.AnimEventDef;
import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.animation.obs.ObsAnimationData;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.ContentPacks;
import dev.capsulearena.content.ModelInputs;
import dev.capsulearena.content.PrivateContentStreams;
import dev.capsulearena.data.SourceFixedAnimationInputs;
import dev.capsulearena.format.ZoaModFile;
import dev.capsulearena.format.ZoaModParser;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Side-independent packaged container-model loader for split projectiles.
 *
 * <p>Resolves container deploy schedules from packaged {@code atk1_stay} OBS
 * delay events when the referenced animation is present, and samples named
 * launch-slot node matrices ({@code missile_%02d}) for outward subweapon birth
 * offsets and directions.</p>
 */
public final class SourceSplitMissileRuntime {
    private static final int MAX_MODEL_BYTES = 16 * 1024 * 1024;
    private static final int MAX_ANIMATION_BYTES = 8 * 1024 * 1024;
    private static final String STAY_ACTION = "atk1_stay";
    private static final Map<String, ContainerModel> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    private static final int CACHE_LIMIT = 32;

    private SourceSplitMissileRuntime() {}

    public record NodePose(
            double localLeft,
            double localUp,
            double localForward,
            double tx,
            double ty,
            double tz) {}

    public record WorldLaunch(Vec3 position, Vec3 direction) {}

    private record ContainerModel(
            @Nullable BakedArenaModel model,
            @Nullable ObsAnimationData stayAction,
            @Nullable AnimationClip stayClip,
            Map<String, Integer> exactBones) {
        static final ContainerModel MISSING = new ContainerModel(null, null, null, Map.of());
    }

    public static synchronized void clearCache() {
        CACHE.clear();
    }

    public static SourceSplitMissileDeployment resolveDeployment(
            String modelPath, int subWeaponCount) {
        if (modelPath == null || modelPath.isBlank() || subWeaponCount <= 0) {
            return SourceSplitMissileDeployment.UNRESOLVED;
        }
        ContainerModel container = loadContainer(modelPath);
        if (container.stayAction() == null || container.stayClip() == null) {
            return SourceSplitMissileDeployment.UNRESOLVED;
        }
        List<SourceSplitMissileDeployment.Launch> launches = new ArrayList<>();
        List<Integer> frames = new ArrayList<>(container.stayAction().getEvents().keySet());
        Collections.sort(frames);
        for (int frame : frames) {
            if (frame < 0) continue;
            List<AnimEventDef> events = container.stayAction().getEvents().get(frame);
            if (events == null) continue;
            for (AnimEventDef event : events) {
                if (event.resourceIndex == -1
                        && event.resolvedType() == AnimEventType.DELAY
                        && Math.round(event.paramX) == 1) {
                    int slotIndex = launches.size();
                    if (slotIndex < subWeaponCount) {
                        launches.add(new SourceSplitMissileDeployment.Launch(
                                frame,
                                String.format(Locale.ROOT, "missile_%02d", slotIndex + 1),
                                slotIndex));
                    }
                }
            }
        }
        if (launches.isEmpty()) {
            return SourceSplitMissileDeployment.UNRESOLVED;
        }
        int fallback = Math.max(0, subWeaponCount - launches.size());
        return new SourceSplitMissileDeployment(
                modelPath,
                STAY_ACTION,
                container.stayAction().getAnimationPath(),
                container.stayClip().getFrameCount(),
                30,
                60,
                launches,
                fallback,
                "packaged-obs-atk1-stay-delay-schedule");
    }

    @Nullable
    public static NodePose sampleNodePose(String modelPath, String nodeName, int sourceFrame) {
        if (modelPath == null || modelPath.isBlank() || nodeName == null || nodeName.isBlank()) {
            return null;
        }
        ContainerModel container = loadContainer(modelPath);
        if (container.model() == null || !container.exactBones().containsKey(nodeName)) {
            return null;
        }
        float[] tm = null;
        if (container.stayClip() != null && sourceFrame > 0) {
            AnimationBinding binding = new AnimationBinding(container.stayClip(), container.model());
            SkeletonPose pose = new SkeletonPose(container.stayClip().getBoneCount());
            int targetFrame = Math.min(sourceFrame, Math.max(0, container.stayClip().getFrameCount() - 1));
            float[][] prev = null;
            for (int f = 1; f <= targetFrame; f++) {
                pose.computeFromClip(container.stayClip(), (float) f);
                binding.applyToModel(pose, prev);
                prev = binding.copyCurrentWorldPose();
            }
            tm = binding.getSourceNodeWorldTMExact(nodeName);
        }
        if (tm == null) {
            AnimationBinding loaded = AnimationBinding.sourceModelLoadedPose(container.model());
            tm = loaded.getSourceNodeWorldTMExact(nodeName);
        }
        if (tm == null) {
            int idx = container.exactBones().get(nodeName);
            tm = container.model().getAllBones().get(idx).restWorldTM;
        }
        if (tm == null || tm.length < 16) {
            return null;
        }
        for (float v : tm) {
            if (!Float.isFinite(v)) return null;
        }
        double dirX = tm[4];
        double dirY = tm[5];
        double dirZ = -tm[6];
        double len = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        if (len >= 1.0E-4) {
            dirX /= len;
            dirY /= len;
            dirZ /= len;
        } else {
            dirX = 0.0;
            dirY = 0.0;
            dirZ = 1.0;
        }
        return new NodePose(dirX, dirY, dirZ, tm[12], tm[13], -tm[14]);
    }

    public static WorldLaunch transformToWorld(
            NodePose pose,
            Vec3 containerPos,
            Vec3 containerForward,
            float projectileScaleRaw) {
        Vec3 forward = containerForward != null && containerForward.lengthSqr() > 1.0E-8
                ? containerForward.normalize()
                : new Vec3(0.0, 0.0, 1.0);
        Vec3 upRef = Math.abs(forward.y) > 0.99 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0);
        Vec3 left = upRef.cross(forward).normalize();
        Vec3 up = forward.cross(left).normalize();
        double scale = ArenaCombatSpatialAdapter.toMinecraftModelScale(
                Float.isFinite(projectileScaleRaw) && projectileScaleRaw > 0.0f
                        ? projectileScaleRaw : 1.0f);
        Vec3 pos = containerPos
                .add(left.scale(pose.tx() * scale))
                .add(up.scale(pose.ty() * scale))
                .add(forward.scale(pose.tz() * scale));
        Vec3 dir = left.scale(pose.localLeft())
                .add(up.scale(pose.localUp()))
                .add(forward.scale(pose.localForward()));
        Vec3 normalizedDir = dir.lengthSqr() > 1.0E-8 ? dir.normalize() : forward;
        return new WorldLaunch(pos, normalizedDir);
    }

    private static synchronized ContainerModel loadContainer(String modelPath) {
        String key = normalizeKey(modelPath);
        ContainerModel cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        ContainerModel loaded = readContainerModel(key);
        CACHE.put(key, loaded);
        while (CACHE.size() > CACHE_LIMIT) {
            CACHE.remove(CACHE.keySet().iterator().next());
        }
        return loaded;
    }

    private static ContainerModel readContainerModel(String filename) {
        if (filename.isEmpty()) return ContainerModel.MISSING;
        try {
            ContentPacks.MaterializedModel packed = ModelInputs.fromPacks("models/" + filename, filename);
            ZoaModFile parsed;
            ObsDataStore obs;
            if (packed != null) {
                parsed = packed.geometry();
                obs = packed.obs();
            } else {
                String assetPath = ("assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/models/") + filename;
                byte[] bytes = readPrivateAsset(assetPath, MAX_MODEL_BYTES);
                if (bytes == null) return ContainerModel.MISSING;
                parsed = ZoaModParser.parse(bytes, filename);
                obs = ObsDataStore.parse(bytes, parsed.getKudizOffset());
            }
            BakedArenaModel baked = new BakedArenaModel(parsed, obs);
            Map<String, Integer> exactBones = new LinkedHashMap<>();
            var bones = baked.getAllBones();
            for (int i = 0; i < bones.size(); i++) {
                exactBones.putIfAbsent(bones.get(i).name, i);
            }
            ObsAnimationData stayAction = obs != null ? obs.getAnimation(STAY_ACTION) : null;
            AnimationClip stayClip = null;
            if (stayAction != null && stayAction.getAnimationPath() != null && !stayAction.getAnimationPath().isBlank()) {
                String aniFile = normalizeKey(stayAction.getAnimationPath());
                String aniAssetPath = ("assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/animations/") + aniFile;
                byte[] aniBytes = readPrivateAsset(aniAssetPath, MAX_ANIMATION_BYTES);
                if (aniBytes != null) {
                    String logical = aniAssetPath.substring("assets/".length()).replaceFirst("/", ":");
                    var decoded = SourceFixedAnimationInputs.decode("split-missile", logical, aniBytes, aniFile);
                    stayClip = new AnimationClip(decoded.data());
                }
            }
            return new ContainerModel(baked, stayAction, stayClip, Collections.unmodifiableMap(exactBones));
        } catch (IOException | RuntimeException error) {
            return ContainerModel.MISSING;
        }
    }

    private static byte @Nullable [] readPrivateAsset(String assetPath, int maxBytes) throws IOException {
        try (InputStream input = PrivateContentStreams.open(assetPath)) {
            if (input == null) return null;
            byte[] bytes = input.readNBytes(maxBytes + 1);
            return bytes.length <= maxBytes ? bytes : null;
        }
    }

    private static String normalizeKey(String path) {
        String normalized = path.replace('\\', '/').trim().toLowerCase(Locale.ROOT);
        int slash = normalized.lastIndexOf('/');
        return slash >= 0 ? normalized.substring(slash + 1) : normalized;
    }
}
