package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.animation.SourceModelAnimationPartition;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import dev.capsulearena.movement.MovementState;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * CPU release-pose producer for ordinary non-script RangeInit factories.
 *
 * <p>This is intentionally narrower than a whole CModel runtime. original client's
 * ordinary RangeInit retains the existing raw slots, so a new action cannot be
 * sampled from an empty history at update zero. The recovered .01 second blend
 * is complete by the first 60 Hz source update. After that boundary, replaying
 * the admitted ANI through serialized CNode order is sufficient for a named
 * upper/full-model node only when its forward-parent history lag has also been
 * consumed. Unsupported lower-layer or pre-history contexts fail closed; they
 * are never reclassified as a native GetNode miss.</p>
 */
public final class SourceOrdinaryRangedPose {
    private SourceOrdinaryRangedPose() {}

    @FunctionalInterface
    public interface TimingObserver {
        TimingObserver NOOP = (stage, started, finished) -> {};
        void observe(String stage, long startedNanos, long finishedNanos);
    }

    private static long startTiming(TimingObserver observer) {
        return observer == TimingObserver.NOOP ? 0 : System.nanoTime();
    }
    private static void endTiming(TimingObserver observer, String stage, long started) {
        if (started != 0) observer.observe(stage, started, System.nanoTime());
    }

    public record Member(int index, String node, int precedingWorldLag,
                         boolean nodeAbsent, SourceHardpointSnapshot pose) {
        public Member {
            Objects.requireNonNull(node);
            if (index < 0 || precedingWorldLag < 0 || nodeAbsent == (pose != null))
                throw new IllegalArgumentException("invalid ordinary ranged member pose");
        }
    }

    public record Sample(String form, String model, String animation,
                         int sourceUpdate, float sourceFrame,
                         boolean partitionedUpper, List<Member> members) {
        public Sample {
            members = List.copyOf(members);
        }

        public Member member(int index) {
            return index < 0 || index >= members.size() ? null : members.get(index);
        }
    }

    private record Assets(BakedArenaModel model, AnimationClip clip,
                          SourceModelAnimationPartition.Mask partition,
                          Map<String, Integer> exactNodeIndices) {}

    private static final Map<String, Assets> CACHE =
            new LinkedHashMap<>(128, .75f, true);
    private static final Map<String, Boolean> SPLIT_CACHE =
            new LinkedHashMap<>(128, .75f, true);
    private static final int CACHE_LIMIT = 96;

    /** Resource reload/test lifecycle hook; no entity state is retained. */
    public static synchronized void clearCachedAssets() {
        CACHE.clear();
        SPLIT_CACHE.clear();
    }

    private static boolean isWordAscii(String value) {
        int len = value.length();
        if (len == 0) return false;
        for (int i = 0; i < len; i++) {
            char c = value.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_')) {
                return false;
            }
        }
        return true;
    }

    /** Returns true when the unit partition is enabled and its upper/lower roots resolve on the model. */
    public static synchronized boolean isModelSplit(String form, String model) {
        if (form == null || model == null) return false;
        String key = form + ":" + model;
        Boolean cached = SPLIT_CACHE.get(key);
        if (cached != null) return cached;
        if (!isWordAscii(form) || !isWordAscii(model)) {
            return false;
        }
        boolean split = false;
        try {
            var def = SourceModelAnimationPartition.definitionForUnit(form);
            if (def.enabled()) {
                var packed = dev.capsulearena.content.ModelInputs.fromPacks("models/" + model + ".mod", model);
                var geometry = packed != null ? packed.geometry() : ZoaModParser.parse(
                        read("models/" + model + ".mod", 16 * 1024 * 1024), model);
                var nodes = geometry.getBones().stream()
                        .map(b -> new SourceModelAnimationPartition.Node(b.getName(), -1))
                        .toList();
                var mask = SourceModelAnimationPartition.resolve(
                        nodes, def.roots().get(0), def.roots().get(1), def.roots().get(2), false, def.additionalNode());
                split = mask.enabled();
            }
        } catch (Exception ignored) {
            split = false;
        }
        SPLIT_CACHE.put(key, split);
        return split;
    }

    public static Sample sample(String form,
                                String model,
                                String animation,
                                int sourceWeaponId,
                                int slot,
                                SourceActionTiming.Profile control,
                                int frames,
                                float entryRate,
                                SourceActionTiming.Message message,
                                boolean lowerSlotLive,
                                List<String> nodes,
                                int entityId,
                                int ammoIdentity,
                                float modelScale,
                                float entityYaw,
                                float floorMinimumY) {
        return sample(form, model, animation, sourceWeaponId, slot, control, frames, entryRate,
                message, lowerSlotLive, nodes, entityId, ammoIdentity, modelScale, entityYaw, floorMinimumY,
                TimingObserver.NOOP);
    }

    /** Optional read-only profiling; no action time, pose inputs or source
     * clock state is changed by enabling this observer. */
    public static Sample sample(String form, String model, String animation, int sourceWeaponId, int slot,
                                SourceActionTiming.Profile control, int frames, float entryRate,
                                SourceActionTiming.Message message, boolean lowerSlotLive, List<String> nodes,
                                int entityId, int ammoIdentity, float modelScale, float entityYaw,
                                float floorMinimumY, TimingObserver observer) {
        Objects.requireNonNull(observer);
        long started = startTiming(observer);
        Objects.requireNonNull(form);
        Objects.requireNonNull(model);
        Objects.requireNonNull(animation);
        Objects.requireNonNull(control);
        Objects.requireNonNull(message);
        nodes = List.copyOf(nodes);
        if (slot < 0 || slot >= 4 || nodes.size() > SourceWeaponMemberSnapshot.MAX_MEMBERS)
            throw new IllegalArgumentException("ordinary ranged member domain differs");
        if (!control.model().equals(model))
            throw new IllegalStateException("ordinary pose model identity differs");
        if (!control.animation().equals(animation))
            throw new IllegalStateException("ordinary pose action/ANI identity differs");
        if (!Float.isFinite(entryRate) || entryRate <= 0
                || !Float.isFinite(modelScale) || modelScale <= 0
                || !Float.isFinite(entityYaw) || !Float.isFinite(floorMinimumY))
            throw new IllegalArgumentException("ordinary pose transform/rate domain differs");

        // Ordinary RangeInit owns this one admitted raw program. Its existing
        // C59700 STOPDELAY clock is already consumed by the server cursor; the
        // CPU node replay must not reject that same literal program merely
        // because the no-delay convenience overload deliberately refuses it.
        var plan = SourceActionTiming.resolveSampled(control, frames, entryRate, true);
        if (plan == null || message.sourceUpdate() <= 0
                || message.sourceUpdate() > plan.terminalSourceUpdate())
            throw new IllegalStateException("ordinary release lacks a supported source clock");
        boolean authenticatedMessage = plan.messages().stream().anyMatch(candidate ->
                candidate.sourceUpdate() == message.sourceUpdate()
                        && candidate.frame() == message.frame()
                        && candidate.ordinal() == message.ordinal()
                        && candidate.value() == message.value());
        if (!authenticatedMessage)
            throw new IllegalStateException("ordinary release message is outside its source plan");
        endTiming(observer, "clock-authentication", started);

        started = startTiming(observer);
        var assets = assets(form, model, animation);
        endTiming(observer, "assets", started);
        if (assets.clip().getFrameCount() != frames)
            throw new IllegalStateException("ordinary selected ANI frame identity differs");

        started = startTiming(observer);
        lowerSlotLive = lowerSlotLive && assets.partition().enabled();
        int maximumLag = 0;
        var indices = new ArrayList<Integer>(nodes.size());
        for (String node : nodes) {
            Integer index = assets.exactNodeIndices().get(node);
            indices.add(index == null ? -1 : index);
            if (index == null) continue;
            if (lowerSlotLive) {
                int dependency = retainedMovementDependency(
                        assets.model(), assets.partition(), index);
                if (dependency >= 0)
                    throw new IllegalStateException(
                            "ordinary named node depends on the retained movement slot: "
                                    + node + " via "
                                    + assets.model().getAllBones().get(dependency).name);
            }
            maximumLag = Math.max(maximumLag,
                    precedingWorldLag(assets.model(), index));
        }
        if (message.sourceUpdate() <= maximumLag)
            throw new IllegalStateException(
                    "ordinary release precedes named-node world-history readiness");
        endTiming(observer, "node-context", started);

        started = startTiming(observer);
        var binding = new AnimationBinding(assets.clip(), assets.model());
        var pose = new SkeletonPose(assets.clip().getBoneCount());
        endTiming(observer, "binding", started);
        started = startTiming(observer);
        float[][] previous = null;
        for (int update = 1; update <= message.sourceUpdate(); update++) {
            pose.computeFromClip(assets.clip(),
                    plan.delayedFrameAtSourceUpdates(update));
            binding.applyToModel(pose, previous);
            previous = binding.copyCurrentWorldPose();
        }
        endTiming(observer, "world-pose-replay", started);
        started = startTiming(observer);
        float sourceFrame =
                plan.delayedFrameAtSourceUpdates(message.sourceUpdate());
        boolean directional =
                SourceRangedLaunchProfile.usesNodeDirection(sourceWeaponId);
        var result = new ArrayList<Member>(nodes.size());
        for (int member = 0; member < nodes.size(); member++) {
            String node = nodes.get(member);
            int index = indices.get(member);
            if (index < 0) {
                result.add(new Member(member, node, 0, true, null));
                continue;
            }
            float[] matrix = binding.getSourceNodeWorldTMExact(node);
            if (matrix == null)
                throw new IllegalStateException(
                        "existing ordinary source node lost its exact pose: " + node);
            for (float value : matrix)
                if (!Float.isFinite(value))
                    throw new IllegalStateException(
                            "nonfinite ordinary source node pose: " + node);
            var offset = worldPosition(
                    matrix, modelScale, entityYaw, floorMinimumY);
            var direction = directional
                    ? SourceRangedAimRuntime.namedNodeDirection(matrix, entityYaw)
                    : SourceRangedAimRuntime.Vec3.ZERO;
            var secondary = directional
                    ? SourceRangedAimRuntime.namedNodeSecondary(matrix, entityYaw)
                    : SourceRangedAimRuntime.Vec3.ZERO;
            var snapshot = new SourceHardpointSnapshot(
                    entityId, form, slot, ammoIdentity,
                    offset.x(), offset.y(), offset.z(),
                    directional, direction.x(), direction.y(), direction.z(),
                    directional, secondary.x(), secondary.y(), secondary.z());
            result.add(new Member(member, node,
                    precedingWorldLag(assets.model(), index), false, snapshot));
        }
        var sample = new Sample(form, model,
                animation, message.sourceUpdate(), sourceFrame,
                lowerSlotLive, result);
        endTiming(observer, "member-transforms", started);
        return sample;
    }

    private static synchronized Assets assets(String form, String model,
                                               String animation) {
        if (!form.matches("[A-Za-z0-9_]+")
                || !model.matches("[A-Za-z0-9_]+")
                || !animation.matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("nonliteral ordinary pose asset id");
        String key = form + ":" + model + ":" + animation;
        var found = CACHE.get(key);
        if (found != null) return found;
        try {
            var packed = dev.capsulearena.content.ModelInputs.fromPacks("models/" + model + ".mod", model);
            var baked = new BakedArenaModel(packed != null ? packed.geometry() : ZoaModParser.parse(
                    read("models/" + model + ".mod", 16 * 1024 * 1024), model));
            var clip = new AnimationClip(dev.capsulearena.data.SourceFixedAnimationInputs.decode("ordinary-release",
                    (ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/")+animation+".ani",read("animations/"+animation+".ani",8*1024*1024),animation).data());
            var partition = SourceModelAnimationPartition.forUnit(
                    form, baked.getAllBones().stream()
                            .map(node -> new SourceModelAnimationPartition.Node(
                                    node.name, node.parentIdx)).toList());
            var exact = new HashMap<String, Integer>();
            for (int i = 0; i < baked.getAllBones().size(); i++)
                exact.putIfAbsent(baked.getAllBones().get(i).name, i);
            found = new Assets(baked, clip, partition, Map.copyOf(exact));
            CACHE.put(key, found);
            while (CACHE.size() > CACHE_LIMIT)
                CACHE.remove(CACHE.keySet().iterator().next());
            return found;
        } catch (Exception error) {
            throw new IllegalStateException(
                    "literal ordinary pose asset unavailable: " + key, error);
        }
    }

    private static byte[] read(String path, int bound) throws Exception {
        try (InputStream input = dev.capsulearena.content.PrivateContentStreams.open(
                        ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/") + path)) {
            if (input == null) throw new IllegalStateException("missing " + path);
            byte[] bytes = input.readNBytes(bound + 1);
            if (bytes.length > bound)
                throw new IllegalStateException("ordinary pose asset exceeds bound");
            return bytes;
        }
    }

    private static int precedingWorldLag(BakedArenaModel model, int index) {
        int lag = 0;
        int current = index;
        var visited = new HashSet<Integer>();
        var nodes = model.getAllBones();
        while (current >= 0) {
            if (current >= nodes.size() || !visited.add(current))
                throw new IllegalStateException(
                        "cyclic/invalid ordinary source node parent context");
            int parent = nodes.get(current).parentIdx;
            if (parent > current) lag++;
            current = parent;
        }
        return lag;
    }

    private static int retainedMovementDependency(
            BakedArenaModel model,
            SourceModelAnimationPartition.Mask partition,
            int index) {
        int current = index;
        var visited = new HashSet<Integer>();
        var nodes = model.getAllBones();
        while (current >= 0) {
            if (current >= nodes.size() || !visited.add(current))
                throw new IllegalStateException(
                        "cyclic/invalid ordinary source node partition context");
            if (!partition.primary(current)) return current;
            current = nodes.get(current).parentIdx;
        }
        return -1;
    }

    public static boolean hasMovementHandle(MovementState state) {
        Objects.requireNonNull(state);
        return switch (state) {
            case RUN, BOOST_START, BOOST_DASH, BOOST_END,
                 THRUST_START, THRUST_DASH, THRUST_END -> true;
            default -> false;
        };
    }

    /** Same DirectX-row-major to Minecraft-relative conversion used by the
     * renderer, kept engine-independent for the server/JUnit pose producer. */
    static SourceRangedAimRuntime.Vec3 worldPosition(
            float[] matrix, float scale, float yaw, float floorMinimumY) {
        double radians = Math.toRadians(-yaw);
        double cosine = Math.cos(radians);
        double sine = Math.sin(radians);
        double x = matrix[12] * scale;
        double y = (matrix[13] - floorMinimumY) * scale;
        double z = -matrix[14] * scale;
        return new SourceRangedAimRuntime.Vec3(
                x * cosine + z * sine, y, -x * sine + z * cosine);
    }

}
