package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.animation.obs.ObsAnimationData;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.AnimationClip;
import dev.capsulearena.client.animation.SkeletonPose;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModFile;
import dev.capsulearena.format.ZoaModParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Side-independent CPU sampler for the normal Funnel ray's literal
 * {@code FUNNEL} model node.
 *
 * <p>The native source chain in {@code <research>funnel-ray-source.json} reads the
 * current named node matrix translation. Only a model that actually lacks that
 * exact node uses the actor scene position. Ray direction remains the actor
 * scene forward vector; this class intentionally does not derive a direction
 * from the node, animation, camera, or motion.</p>
 *
 * <p>The returned named-node matrix is model-space CNode state. Its translation
 * is not an actor/world coordinate. The caller must compose it with the exact
 * actor scene root used by its scene adapter.</p>
 */
public final class SourceFunnelRayPose {
    public static final String ANCHOR_NODE = "FUNNEL";

    private static final String MODEL_ROOT = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/");
    private static final String ANIMATION_ROOT = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/");
    private static final int MAX_MODEL_BYTES = 16 * 1024 * 1024;
    private static final int MAX_ANIMATION_BYTES = 8 * 1024 * 1024;
    private static final int MAX_CACHED_CLIPS = 4;

    public enum OriginSource {
        NAMED_FUNNEL_NODE_MODEL_TRANSLATION,
        ACTOR_SCENE_POSITION
    }

    public enum DirectionSource {
        ACTOR_SCENE_FORWARD
    }

    public enum PoseSource {
        MODEL_LOADED_WORLD,
        ACTION_FRAME,
        NOT_REQUIRED_NODE_ABSENT
    }

    public enum UnavailableReason {
        MODEL_ASSET_MISSING,
        MODEL_ASSET_TOO_LARGE,
        MODEL_ASSET_MALFORMED,
        ACTION_NOT_FOUND,
        ACTION_WITHOUT_ANIMATION,
        ANIMATION_ASSET_MISSING,
        ANIMATION_ASSET_TOO_LARGE,
        ANIMATION_ASSET_MALFORMED,
        SOURCE_FRAME_NOT_FINITE,
        POSE_NOT_FINITE,
        ASSET_IO_FAILURE
    }

    /**
     * Opens packaged bytes without depending on Minecraft's client resource
     * manager. A missing asset is represented by {@code null}.
     */
    @FunctionalInterface
    public interface PackagedAssets {
        InputStream open(String packagedPath) throws IOException;

        static PackagedAssets fromDirectory(Path resourceRoot) {
            Path root = Objects.requireNonNull(resourceRoot, "resourceRoot")
                    .toAbsolutePath().normalize();
            return packagedPath -> {
                String relative = validatePackagedPath(packagedPath);
                Path resolved = root.resolve(relative.replace('/', java.io.File.separatorChar))
                        .normalize();
                if (!resolved.startsWith(root)) {
                    throw new IOException("packaged asset escaped resource root: " + packagedPath);
                }
                return Files.isRegularFile(resolved) ? Files.newInputStream(resolved) : null;
            };
        }

        /** The private original-content input; the same boundary as every other packaged read. */
        static PackagedAssets privateContent() {
            return PRIVATE_CONTENT;
        }
        /** Whether this view takes models from configured content packs (only the private content input). */
        default boolean packsModels() { return false; }
    }

    private static final PackagedAssets PRIVATE_CONTENT = new PackagedAssets() {
        @Override public InputStream open(String packagedPath) throws IOException {
            return dev.capsulearena.content.PrivateContentStreams.open(validatePackagedPath(packagedPath));
        }
        @Override public boolean packsModels() { return true; }
    };

    public sealed interface Pose permits NamedAnchor, ActorSceneFallback {
        String modelAssetPath();

        OriginSource originSource();

        DirectionSource directionSource();

        PoseSource poseSource();
    }

    /**
     * Immutable DirectX row-vector 4x4 matrix. Translation is at indices 12..14.
     */
    public static final class Matrix4 {
        private final float[] values;

        private Matrix4(float[] values) {
            if (values == null || values.length != 16) {
                throw new IllegalArgumentException("a complete 4x4 matrix is required");
            }
            this.values = values.clone();
        }

        public float get(int index) {
            return values[index];
        }

        public float[] copy() {
            return values.clone();
        }

        public Point3 translation() {
            return new Point3(values[12], values[13], values[14]);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Matrix4 matrix
                    && java.util.Arrays.equals(values, matrix.values);
        }

        @Override
        public int hashCode() {
            return java.util.Arrays.hashCode(values);
        }
    }

    public record Point3(float x, float y, float z) { }

    /**
     * A real literal {@code FUNNEL} node. Empty action/animation strings and a
     * NaN source frame identify the pre-AnimateReal loaded model pose.
     */
    public record NamedAnchor(
            String modelAssetPath,
            PoseSource poseSource,
            String action,
            String animationAssetPath,
            float sourceFrame,
            int nodeIndex,
            int parentIndex,
            Matrix4 localMatrix,
            Matrix4 modelMatrix,
            Point3 modelPoint) implements Pose {

        public NamedAnchor {
            Objects.requireNonNull(modelAssetPath, "modelAssetPath");
            Objects.requireNonNull(poseSource, "poseSource");
            Objects.requireNonNull(action, "action");
            Objects.requireNonNull(animationAssetPath, "animationAssetPath");
            Objects.requireNonNull(localMatrix, "localMatrix");
            Objects.requireNonNull(modelMatrix, "modelMatrix");
            Objects.requireNonNull(modelPoint, "modelPoint");
            if (poseSource == PoseSource.NOT_REQUIRED_NODE_ABSENT) {
                throw new IllegalArgumentException("named node cannot have absent-node pose source");
            }
        }

        @Override
        public OriginSource originSource() {
            return OriginSource.NAMED_FUNNEL_NODE_MODEL_TRANSLATION;
        }

        @Override
        public DirectionSource directionSource() {
            return DirectionSource.ACTOR_SCENE_FORWARD;
        }
    }

    /**
     * The parsed model genuinely has no exact {@code FUNNEL} node. No position
     * is invented here; the parent must use its live actor scene position.
     */
    public record ActorSceneFallback(String modelAssetPath) implements Pose {
        public ActorSceneFallback {
            Objects.requireNonNull(modelAssetPath, "modelAssetPath");
        }

        @Override
        public OriginSource originSource() {
            return OriginSource.ACTOR_SCENE_POSITION;
        }

        @Override
        public DirectionSource directionSource() {
            return DirectionSource.ACTOR_SCENE_FORWARD;
        }

        @Override
        public PoseSource poseSource() {
            return PoseSource.NOT_REQUIRED_NODE_ABSENT;
        }
    }

    public static final class PoseUnavailableException extends Exception {
        private final UnavailableReason reason;
        private final String assetPath;

        private PoseUnavailableException(
                UnavailableReason reason, String assetPath, String message) {
            super(message);
            this.reason = reason;
            this.assetPath = assetPath;
        }

        private PoseUnavailableException(
                UnavailableReason reason, String assetPath, String message, Throwable cause) {
            super(message, cause);
            this.reason = reason;
            this.assetPath = assetPath;
        }

        public UnavailableReason reason() {
            return reason;
        }

        public String assetPath() {
            return assetPath;
        }
    }

    private final PackagedAssets assets;
    private final boolean fixedAnimationInputs;
    private final dev.capsulearena.client.animation.SourceAniCurveInputs.Session suppliedAnimationInputs=new dev.capsulearena.client.animation.SourceAniCurveInputs.Session();
    private static final dev.capsulearena.client.animation.SourceAniCurveInputs.ByteResources NO_TYPED_INPUTS=dev.capsulearena.client.animation.SourceAniCurveInputs.ByteResources.EMPTY;
    private final String modelAssetPath;
    private final BakedArenaModel model;
    private final ObsDataStore obs;
    private final int anchorIndex;
    private final int anchorParentIndex;
    private final Map<String, AnimationClip> clips =
            new LinkedHashMap<>(MAX_CACHED_CLIPS + 1, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, AnimationClip> eldest) {
                    return size() > MAX_CACHED_CLIPS;
                }
            };

    private float[][] currentWorldPose;
    private float[][] currentLocalPose;
    private float[][] currentSourceSqtPose;
    private Pose currentPose;
    private AnimationClip workClip;
    private AnimationBinding workBinding;
    private SkeletonPose workPose;

    private SourceFunnelRayPose(
            PackagedAssets assets,
            String modelAssetPath,
            BakedArenaModel model,
            ObsDataStore obs,boolean fixedAnimationInputs) throws PoseUnavailableException {
        this.assets = assets;
        this.fixedAnimationInputs=fixedAnimationInputs;
        this.modelAssetPath = modelAssetPath;
        this.model = model;
        this.obs = obs;

        BakedArenaModel.BakedBone anchor = model.getSourceNodeByExactName(ANCHOR_NODE);
        if (anchor == null) {
            anchorIndex = -1;
            anchorParentIndex = -1;
            currentPose = new ActorSceneFallback(modelAssetPath);
            return;
        }

        anchorIndex = model.sourceIndex(anchor);
        anchorParentIndex = anchor.parentIdx;
        AnimationBinding loaded = AnimationBinding.sourceModelLoadedPose(model);
        currentWorldPose = loaded.copyCurrentWorldPose();
        currentLocalPose = loaded.copyCurrentLocalPose();
        currentSourceSqtPose = loaded.copyCurrentSourceSqtPose();
        currentPose = namedSnapshot(
                PoseSource.MODEL_LOADED_WORLD, "", "", Float.NaN,
                currentLocalPose, currentWorldPose);
    }

    public static SourceFunnelRayPose openPackaged(
            String modelPath, PackagedAssets assets) throws PoseUnavailableException {
        return openPackaged(modelPath,assets,false);
    }
    private static SourceFunnelRayPose openPackaged(
            String modelPath, PackagedAssets assets,boolean fixedAnimationInputs) throws PoseUnavailableException {
        Objects.requireNonNull(assets, "assets");
        String packagedPath = modelAssetPath(modelPath);
        String packagedName = packagedPath.substring(packagedPath.lastIndexOf('/') + 1);
        dev.capsulearena.content.ContentPacks.MaterializedModel packed;
        try { packed = assets.packsModels() ? dev.capsulearena.content.ModelInputs.fromPacks("models/" + packagedName, packagedName) : null; }
        catch (java.io.IOException exception) {
            throw new PoseUnavailableException(UnavailableReason.MODEL_ASSET_MISSING, packagedPath,
                    "packaged model not provided by the content packs " + packagedPath, exception);
        }
        byte[] bytes = packed != null ? null : readAsset(
                assets, packagedPath, MAX_MODEL_BYTES,
                UnavailableReason.MODEL_ASSET_MISSING,
                UnavailableReason.MODEL_ASSET_TOO_LARGE);
        try {
            String filename = packagedName;
            ZoaModFile parsed = packed != null ? packed.geometry() : ZoaModParser.parse(bytes, filename);
            ObsDataStore obs = packed != null ? packed.obs() : ObsDataStore.parse(bytes, parsed.getKudizOffset());
            return new SourceFunnelRayPose(
                    assets, packagedPath, new BakedArenaModel(parsed, obs), obs,fixedAnimationInputs);
        } catch (PoseUnavailableException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new PoseUnavailableException(
                    UnavailableReason.MODEL_ASSET_MALFORMED,
                    packagedPath,
                    "could not establish Funnel pose from packaged model " + packagedPath,
                    exception);
        }
    }

    public static SourceFunnelRayPose openPackaged(String modelPath)
            throws PoseUnavailableException {
        return openPackaged(modelPath, PackagedAssets.privateContent(),true);
    }

    public String modelAssetPath() {
        return modelAssetPath;
    }

    public boolean hasNamedAnchor() {
        return anchorIndex >= 0;
    }

    public int anchorNodeIndex() {
        return anchorIndex;
    }

    public int anchorParentIndex() {
        return anchorParentIndex;
    }

    /**
     * Returns the current immutable disposition. Immediately after opening this
     * is the serialized loaded WorldTM, before any fabricated animation update.
     */
    public synchronized Pose currentPose() {
        return currentPose;
    }

    /** MC save memento of this instance's preceding CNode buffers; not native
     * wire/save fields. No resampling on load, since forward parent references
     * may depend on the actual preceding update. */
    public record State(String modelAssetPath, float[][] world, float[][] local, float[][] sqt) {
        public State {
            world = copy(world); local = copy(local); sqt = copy(sqt);
        }
        @Override public float[][] world() { return copy(world); }
        @Override public float[][] local() { return copy(local); }
        @Override public float[][] sqt() { return copy(sqt); }
        private static float[][] copy(float[][] source) {
            if (source == null) return null;
            float[][] result = new float[source.length][];
            for (int i=0;i<source.length;i++) result[i]=source[i]==null?null:source[i].clone();
            return result;
        }
    }

    public synchronized State snapshot() {
        return new State(modelAssetPath, currentWorldPose, currentLocalPose, currentSourceSqtPose);
    }

    public synchronized void restore(State state) throws PoseUnavailableException {
        if (state == null || !modelAssetPath.equals(state.modelAssetPath()))
            throw new IllegalArgumentException("Funnel pose memento belongs to another model");
        if (anchorIndex < 0) {
            if (state.world()!=null || state.local()!=null || state.sqt()!=null)
                throw new IllegalArgumentException("absent anchor has no pose buffers");
            return;
        }
        float[][] world=state.world(),local=state.local(),sqt=state.sqt();
        int count=model.getAllBones().size();
        if (!finiteRows(world,count,16) || !finiteRows(local,count,16) || !finiteRows(sqt,count,10))
            throw new IllegalArgumentException("complete finite Funnel pose memento required");
        NamedAnchor restored=namedSnapshot(PoseSource.MODEL_LOADED_WORLD,"","",Float.NaN,local,world);
        currentWorldPose=world;currentLocalPose=local;currentSourceSqtPose=sqt;currentPose=restored;
    }

    private static boolean finiteRows(float[][] rows,int count,int width) {
        if(rows==null || rows.length!=count)return false;
        for(var row:rows){if(row==null || row.length!=width)return false;
            for(float v:row)if(!Float.isFinite(v))return false;}
        return true;
    }

    public float terminalFrame(String action) throws PoseUnavailableException {
        var data=obs.getAnimation(action);
        if(data==null || data.getAnimationPath().isBlank())
            throw new PoseUnavailableException(UnavailableReason.ACTION_NOT_FOUND,modelAssetPath,"missing Funnel action "+action);
        return clip(animationAssetPath(data.getAnimationPath())).getDurationFrames();
    }

    /**
     * Samples one exact OBS action and source frame. Previous CNode world/SQT
     * state is carried by this model instance so serialized-order parent reads
     * follow the same {@link AnimationBinding} path as the current renderer.
     *
     * <p>If this model really lacks {@code FUNNEL}, no animation pose is needed
     * for the native fallback and the existing {@link ActorSceneFallback} is
     * returned. A named node never becomes a fallback because an action or ANI
     * asset is missing.</p>
     */
    public synchronized Pose sample(String action, float sourceFrame)
            throws PoseUnavailableException {
        if (!Float.isFinite(sourceFrame)) {
            throw new PoseUnavailableException(
                    UnavailableReason.SOURCE_FRAME_NOT_FINITE,
                    modelAssetPath,
                    "Funnel source frame must be finite");
        }
        if (anchorIndex < 0) {
            return currentPose;
        }

        ObsAnimationData actionData = action == null ? null : obs.getAnimation(action);
        if (actionData == null) {
            throw new PoseUnavailableException(
                    UnavailableReason.ACTION_NOT_FOUND,
                    modelAssetPath,
                    "packaged model has no exact OBS action: " + action);
        }
        if (actionData.getAnimationPath().isBlank()) {
            throw new PoseUnavailableException(
                    UnavailableReason.ACTION_WITHOUT_ANIMATION,
                    modelAssetPath,
                    "OBS action has no live ANI path: " + action);
        }

        String animationAssetPath = animationAssetPath(actionData.getAnimationPath());
        AnimationClip clip = clip(animationAssetPath);
        if(workClip!=clip) {
            workClip=clip;workBinding=new AnimationBinding(clip,model);
            workPose=new SkeletonPose(clip.getBoneCount());
        }
        workPose.computeFromClip(clip, sourceFrame);

        // Instance-owned transactional work buffer; do not rebuild/log the full
        // hierarchy 60 times per second. Restore preceding CNode state before
        // each use; commit only after complete finite anchor validation.
        AnimationBinding next = workBinding;
        next.restoreCurrentSourceSqtPose(currentSourceSqtPose);
        next.applyToModel(workPose, currentWorldPose);
        float[][] nextWorld = next.copyCurrentWorldPose();
        float[][] nextLocal = next.copyCurrentLocalPose();
        float[][] nextSqt = next.copyCurrentSourceSqtPose();
        NamedAnchor nextPose = namedSnapshot(
                PoseSource.ACTION_FRAME, action, animationAssetPath, sourceFrame,
                nextLocal, nextWorld);

        currentWorldPose = nextWorld;
        currentLocalPose = nextLocal;
        currentSourceSqtPose = nextSqt;
        currentPose = nextPose;
        return nextPose;
    }

    private AnimationClip clip(String animationAssetPath)
            throws PoseUnavailableException {
        AnimationClip cached = clips.get(animationAssetPath);
        if (cached != null) {
            return cached;
        }
        byte[] bytes = readAsset(
                assets, animationAssetPath, MAX_ANIMATION_BYTES,
                UnavailableReason.ANIMATION_ASSET_MISSING,
                UnavailableReason.ANIMATION_ASSET_TOO_LARGE);
        try {
            String filename = animationAssetPath.substring(
                    animationAssetPath.lastIndexOf('/') + 1);
            String logical=animationAssetPath.substring("assets/".length()).replaceFirst("/",":");
            var decoded=fixedAnimationInputs
                    ?dev.capsulearena.data.SourceFixedAnimationInputs.decode("funnel",logical,bytes,filename)
                    :suppliedAnimationInputs.decode(NO_TYPED_INPUTS,logical,bytes,filename,0);
            AnimationClip parsed = new AnimationClip(decoded.data());
            clips.put(animationAssetPath, parsed);
            return parsed;
        } catch (IOException exception) {
            throw new PoseUnavailableException(UnavailableReason.ASSET_IO_FAILURE,animationAssetPath,
                    "could not read declared Funnel animation inputs "+animationAssetPath,exception);
        } catch (RuntimeException exception) {
            throw new PoseUnavailableException(
                    UnavailableReason.ANIMATION_ASSET_MALFORMED,
                    animationAssetPath,
                    "could not establish live Funnel pose from packaged animation "
                            + animationAssetPath,
                    exception);
        }
    }

    private NamedAnchor namedSnapshot(
            PoseSource poseSource,
            String action,
            String animationAssetPath,
            float sourceFrame,
            float[][] localPose,
            float[][] worldPose) throws PoseUnavailableException {
        if (anchorIndex < 0
                || localPose == null || worldPose == null
                || anchorIndex >= localPose.length || anchorIndex >= worldPose.length
                || !finiteMatrix(localPose[anchorIndex])
                || !finiteMatrix(worldPose[anchorIndex])) {
            throw new PoseUnavailableException(
                    UnavailableReason.POSE_NOT_FINITE,
                    modelAssetPath,
                    "complete finite live FUNNEL matrices are required");
        }
        Matrix4 local = new Matrix4(localPose[anchorIndex]);
        Matrix4 modelMatrix = new Matrix4(worldPose[anchorIndex]);
        return new NamedAnchor(
                modelAssetPath, poseSource, action, animationAssetPath, sourceFrame,
                anchorIndex, anchorParentIndex, local, modelMatrix,
                modelMatrix.translation());
    }

    private static byte[] readAsset(
            PackagedAssets assets,
            String assetPath,
            int maximumBytes,
            UnavailableReason missingReason,
            UnavailableReason tooLargeReason) throws PoseUnavailableException {
        try (InputStream input = assets.open(assetPath)) {
            if (input == null) {
                throw new PoseUnavailableException(
                        missingReason, assetPath, "packaged asset is missing: " + assetPath);
            }
            byte[] bytes = input.readNBytes(maximumBytes + 1);
            if (bytes.length > maximumBytes) {
                throw new PoseUnavailableException(
                        tooLargeReason, assetPath,
                        "packaged asset exceeds bounded sampler limit: " + assetPath);
            }
            return bytes;
        } catch (PoseUnavailableException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new PoseUnavailableException(
                    UnavailableReason.ASSET_IO_FAILURE,
                    assetPath,
                    "failed to read packaged asset: " + assetPath,
                    exception);
        }
    }

    private static boolean finiteMatrix(float[] matrix) {
        if (matrix == null || matrix.length != 16) {
            return false;
        }
        for (float value : matrix) {
            if (!Float.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    private static String modelAssetPath(String modelPath) {
        return canonicalAssetPath(modelPath, MODEL_ROOT, ".mod");
    }

    private static String animationAssetPath(String animationPath) {
        return canonicalAssetPath(animationPath, ANIMATION_ROOT, ".ani");
    }

    private static String canonicalAssetPath(
            String sourcePath, String packagedRoot, String extension) {
        if (sourcePath == null || sourcePath.isBlank()) {
            throw new IllegalArgumentException("source asset path is required");
        }
        String normalized = sourcePath.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        String filename = normalized.substring(normalized.lastIndexOf('/') + 1);
        if (filename.isBlank()
                || filename.equals(".") || filename.equals("..")
                || !filename.toLowerCase(Locale.ROOT).endsWith(extension)) {
            throw new IllegalArgumentException(
                    "expected a source " + extension + " asset path: " + sourcePath);
        }
        return normalized.startsWith(packagedRoot)
                ? validatePackagedPath(normalized)
                : packagedRoot + filename;
    }

    private static String validatePackagedPath(String packagedPath) {
        if (packagedPath == null || packagedPath.isBlank()) {
            throw new IllegalArgumentException("packaged asset path is required");
        }
        String normalized = packagedPath.replace('\\', '/');
        if (normalized.startsWith("/")
                || normalized.equals("..")
                || normalized.startsWith("../")
                || normalized.contains("/../")
                || normalized.endsWith("/..")) {
            throw new IllegalArgumentException(
                    "packaged asset path must stay relative: " + packagedPath);
        }
        return normalized;
    }
}
