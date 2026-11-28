package dev.capsulearena.animation.obs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Per-model OBS data parsed from the Kudiz section of a {@code .mod} file.
 * <p>
 * One {@code ObsDataStore} is created per model (i.e. per {@code CModelObsCommon}
 * instance in the engine) and shared across all entity instances that use the same
 * model asset. It contains:
 * <ul>
 *   <li>The resource table ({@code CFrameEventSys} resource descriptors) — effect
 *       particle paths, sound file paths, sub-model paths.</li>
 *   <li>The animation event map — one {@link ObsAnimationData} per named action,
 *       including the special {@code "Global_Script"} entry.</li>
 *   <li>The material count from the Kudiz material override table.</li>
 * </ul>
 *
 * <h2>Kudiz section location</h2>
 * <p>
 * The Kudiz section begins immediately after the {@code CModel} base section, which
 * has variable size. There is no offset directory in the file; the CModel loader
 * consumes exactly what it wrote, leaving the stream at the Kudiz start.
 * <p>
 * The {@link #parse(byte[])} method uses the {@code "Global_Script"} UTF-16LE
 * sentinel search strategy (as implemented in {@code mod_parser.py}) to locate the
 * Kudiz section without a full CModel geometry parser. Alternatively,
 * {@link #parse(byte[], int)} accepts a pre-computed Kudiz offset from
 * {@link dev.capsulearena.format.ZoaModFile#getKudizOffset()}.
 *
 * <h2>Binary layout of the Kudiz section</h2>
 * <pre>
 * [int32] material_count
 * [material_count × 0x144 bytes] material override records (4 texture slots + properties)
 *
 * [int32] animation_count
 * per animation entry (version > 0xC6E8):
 *   [int32]     entry_end_offset (absolute file position for skip-seek)
 *   [wchar[64]] action_name      (0x80 bytes, null-padded, trailing spaces trimmed)
 *   IF action_name == "Global_Script":
 *     [byte]    has_events       (0 or 1)
 *     IF has_events: [CFrameEventSys data]
 *   ELSE:
 *     [wchar[64]] anim_filename  (0x80 bytes, e.g. "anrs\NNNN.ani")
 *     [byte]    has_events
 *     IF has_events: [CFrameEventSys data]
 *
 * CFrameEventSys layout:
 *   [int32] resource_count
 *   per resource:
 *     [int32]     resource_type_id  (bits 0-15 = sub_type, bits 16-31 = type)
 *     [wchar[32]] resource_path     (0x40 bytes, e.g. "fxrs\NNNN.zfx")
 *   [int32] frame_group_count
 *   per frame group:
 *     [int32] frame_number  (-1 = global/always, 0+ = animation frame)
 *     [int32] event_count
 *     [event_count × 0xAC bytes] AnimEvent records
 * </pre>
 *
 * Source: {@code CModelObsCommon::LoadKudiz} at {@code 0x1000CA20} (2292 bytes),
 * {@code CFrameEventSys::Load} at {@code 0x10006E80}.
 * Validated on an original unit model: 15 materials, 69 animations, 1,044 events.
 */
public final class ObsDataStore {
    private static final ThreadLocal<Long> DECODER_CALLS=ThreadLocal.withInitial(()->0L);
    public static long decoderCallsOnThisThread(){return DECODER_CALLS.get();}

    /** Compiled typed data uses the existing immutable store; this adds no parser or scheduler. */
    public static ObsDataStore fromInputs(List<String> aggregate,Map<String,ObsAnimationData> animations,
            int materialCount,List<dev.capsulearena.format.ZoaMaterial> materials,List<List<String>> stages,
            ObsResourceTable resources,List<CommonAction> common,boolean complete,List<CommonEntryBoundary> boundaries){
        if(materialCount<0||materialCount>4096)throw new IllegalArgumentException("compiled material count");
        return new ObsDataStore(List.copyOf(aggregate),new java.util.LinkedHashMap<>(animations),materialCount,List.copyOf(materials),stages.stream().map(List::copyOf).toList(),resources,List.copyOf(common),complete,List.copyOf(boundaries));
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ObsDataStore.class);

    // =========================================================================
    // Layout constants
    // =========================================================================

    /** .mod file version that enables entry_end_offset in animation entries. */
    private static final int VERSION_WITH_SKIP_OFFSET = 0xC6E8;

    /** File version word at offset 0x00 in every observed .mod file. */
    private static final int EXPECTED_FILE_VERSION = 0xC6E9;

    /** Size of one material override record in the Kudiz material table (bytes). */
    private static final int KUDIZ_MATERIAL_ENTRY_SIZE = 0x144; // 324 bytes

    /** Size of one resource entry in CFrameEventSys resource table (bytes). */
    private static final int RESOURCE_ENTRY_SIZE = 0x44; // 68 bytes

    /** Width in bytes of an action_name or anim_filename wchar[64] field. */
    private static final int WCHAR64_SIZE = 0x80; // 128 bytes

    /** Width in bytes of a resource_path wchar[32] field. */
    private static final int WCHAR32_SIZE = 0x40; // 64 bytes

    /** Sentinel action name used by the engine for model-initialization events. */
    private static final String GLOBAL_SCRIPT_ACTION = "Global_Script";

    /** Engine placeholder animation filename stored for the pseudo Global_Script action. */
    private static final String GLOBAL_SCRIPT_NONE_ANIMATION = "Global_is_None_Anim";

    /**
     * UTF-16LE encoding of {@code "Global_Script"} -- used as the sentinel to
     * locate the Kudiz section when no full CModel parser is available.
     * See {@code mod_parser.py}: search for this pattern after the second
     * material table to find the animation entry table start.
     * <p>
     * Referenced by {@link #findKudizOffset(ByteBuffer, byte[])}.
     */
    private static final byte[] GLOBAL_SCRIPT_UTF16LE;

    static {
        GLOBAL_SCRIPT_UTF16LE = GLOBAL_SCRIPT_ACTION.getBytes(StandardCharsets.UTF_16LE);
    }

    // =========================================================================
    // Resource type constants (CFrameEventSys resource_type_id)
    // =========================================================================

    /** type=2, sub_type=3 → CEffect particle system (Fxrs\*.zfx) */
    public static final int RES_TYPE_EFFECT = 0x00020003;

    /** type=3, sub_type=0 → 3D Sound (sdrs\*.zsd) */
    public static final int RES_TYPE_SOUND  = 0x00030000;

    /** type=1, sub_type=0 → Sub-model (mdrs\*.mod) */
    public static final int RES_TYPE_MODEL  = 0x00010000;

    // =========================================================================
    // Fields
    // =========================================================================

    /**
     * Compatibility aggregate of resource paths seen across per-animation
     * {@code CFrameEventSys} blocks.
     * <p>
     * Runtime event dispatch resolves through {@link ObsAnimationData#getResourcePath(int)}
     * first. This aggregate preserves older callers that only receive an
     * {@code ObsDataStore}.
     * <p>
     * Paths are relative to the game's data root, e.g. {@code "fxrs\NNNN.zfx"},
     * {@code "sdrs\NNNN.zsd"}.
     */
    private final List<String> resourceTable;
    private final ObsResourceTable sourceResources;

    /**
     * Per-animation event data keyed by the action name used in
     * {@code CModelObs::ChangeAni()}. Includes the {@code "Global_Script"} entry
     * when present.
     */
    private final Map<String, ObsAnimationData> animations;
    /** C5BEE0's parallel action/filename vectors retain physical record order.
     * The event-name map above is not the BF0EA0 raw-index allocator. */
    public record RawSelfControl(int frame,int ordinal,int type,float value) { }
    public record CommonAction(int ordinal,String action,String filename,
                               List<RawSelfControl> selfControls) {
        public CommonAction { selfControls=List.copyOf(selfControls); }
    }
    private final List<CommonAction> commonActions;
    private final boolean commonActionTableComplete;
    /** Serialized skip-seek hints are observations, not ordinary unfiltered
     * decoder admission. C5BEE0 ignores them on ordinary accepted actions. */
    public record CommonEntryBoundary(int ordinal,String action,int declaredEnd,int decodedEnd,boolean globalSeek){}
    private final List<CommonEntryBoundary> commonEntryBoundaries;

    /**
     * Number of material override entries in the Kudiz material table.
     * Corresponds to {@code material_count} at the start of the Kudiz section.
     * Typical range: 0–20 (the validation model has 15).
     */
    private final int materialCount;
    /** Native D3DMATERIAL9 order: diffuse, ambient, specular, emissive, power.
     * Stage-zero empty/-1 texture means inherit the base CModel texture.
     * Higher texture stages are retained separately, not silently declared ported.
     */
    private final List<dev.capsulearena.format.ZoaMaterial> materialOverrides;
    private final List<List<String>> materialTextureStages;

    // =========================================================================
    // Constructor (private — use parse())
    // =========================================================================

    private ObsDataStore(List<String> resourceTable,
                         Map<String, ObsAnimationData> animations,
                         int materialCount) {
        this(resourceTable,animations,materialCount,List.of(),List.of());
    }

    private ObsDataStore(List<String> resourceTable, Map<String,ObsAnimationData> animations,
                         int materialCount,List<dev.capsulearena.format.ZoaMaterial> materialOverrides,
                         List<List<String>> materialTextureStages) {
        this(resourceTable, animations, materialCount, materialOverrides, materialTextureStages,
                new ObsResourceTable.Builder().build());
    }

    private ObsDataStore(List<String> resourceTable, Map<String,ObsAnimationData> animations,
                         int materialCount,List<dev.capsulearena.format.ZoaMaterial> materialOverrides,
                         List<List<String>> materialTextureStages, ObsResourceTable sourceResources) {
        this(resourceTable,animations,materialCount,materialOverrides,materialTextureStages,sourceResources,List.of(),false);
    }
    private ObsDataStore(List<String> resourceTable, Map<String,ObsAnimationData> animations,
                         int materialCount,List<dev.capsulearena.format.ZoaMaterial> materialOverrides,
                         List<List<String>> materialTextureStages, ObsResourceTable sourceResources,
                         List<CommonAction> commonActions,boolean commonActionTableComplete) {
        this(resourceTable,animations,materialCount,materialOverrides,materialTextureStages,sourceResources,
                commonActions,commonActionTableComplete,List.of());
    }
    private ObsDataStore(List<String> resourceTable, Map<String,ObsAnimationData> animations,
                         int materialCount,List<dev.capsulearena.format.ZoaMaterial> materialOverrides,
                         List<List<String>> materialTextureStages,ObsResourceTable sourceResources,
                         List<CommonAction> commonActions,boolean commonActionTableComplete,
                         List<CommonEntryBoundary> commonEntryBoundaries) {
        this.resourceTable = Collections.unmodifiableList(resourceTable);
        this.sourceResources = sourceResources;
        this.animations    = Collections.unmodifiableMap(animations);
        this.materialCount = materialCount;
        this.materialOverrides=List.copyOf(materialOverrides);
        this.materialTextureStages=List.copyOf(materialTextureStages);
        this.commonActions=List.copyOf(commonActions);
        this.commonActionTableComplete=commonActionTableComplete;
        this.commonEntryBoundaries=List.copyOf(commonEntryBoundaries);
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * The shared resource path table. Index 0..N matches
     * {@code AnimEventDef.resourceIndex} values ≥ 0.
     * <p>
     * To resolve an effect path: {@code resourceTable.get(event.resourceIndex)}.
     */
    public List<String> getResourceTable() {
        return resourceTable;
    }

    /** Native descriptor identity; a per-action integer alone is not a sound ID. */
    public ObsResourceTable.Resource getSourceResource(ObsAnimationData action, int localIndex) {
        return action == null ? null : sourceResources.resolve(action.getAnimationName(), localIndex);
    }

    public ObsResourceTable getSourceResources() { return sourceResources; }

    /**
     * Resolve the resource path for a given index.
     * Returns {@code null} if {@code index} is {@code -1} (self-event) or out of range.
     *
     * @param index resource index from {@link AnimEventDef#resourceIndex}
     * @return resource path string, or {@code null}
     */
    public String getResourcePath(int index) {
        if (index < 0 || index >= resourceTable.size()) return null;
        return resourceTable.get(index);
    }

    /**
     * Map of all parsed animations, keyed by action name.
     * Includes {@code "Global_Script"} if present.
     */
    public Map<String, ObsAnimationData> getAnimations() {
        return animations;
    }
    /** Unfiltered serialized Common vector, including Global/empty/duplicate
     * names. Successful ANI loading and BF0EA0 admission are a separate step. */
    public List<CommonAction> getCommonActions() { return commonActions; }
    public boolean hasCompleteCommonActionTable() { return commonActionTableComplete; }
    /** Raw carrier diagnostics. This does not certify a filtered load vector. */
    public List<CommonEntryBoundary> getCommonEntryBoundaries(){return commonEntryBoundaries;}

    /**
     * Look up OBS event data for a named animation action.
     * Returns {@code null} if the action has no events or is not present.
     *
     * @param actionName action name, e.g. {@code "atk01_dash01"}
     */
    public ObsAnimationData getAnimation(String actionName) {
        return animations.get(actionName);
    }

    /** Number of material override slots in this model's Kudiz material table. */
    public int getMaterialCount() {
        return materialCount;
    }

    /**
     * Returns the {@code "Global_Script"} pseudo-animation data, or {@code null}
     * if this model has no global initialization events.
     */
    public ObsAnimationData getGlobalScript() {
        return animations.get(GLOBAL_SCRIPT_ACTION);
    }

    public List<dev.capsulearena.format.ZoaMaterial> getMaterialOverrides() { return materialOverrides; }
    public List<List<String>> getMaterialTextureStages() { return materialTextureStages; }

    // =========================================================================
    // Parse
    // =========================================================================

    /**
     * Parse the Kudiz OBS section from the raw bytes of a {@code .mod} file,
     * using a sentinel search to locate the Kudiz section.
     * <p>
     * Prefer {@link #parse(byte[], int)} when the Kudiz offset is already known
     * (e.g., from {@link dev.capsulearena.format.ZoaModFile#getKudizOffset()}).
     *
     * @param modFileBytes full contents of a {@code .mod} file
     * @return parsed {@code ObsDataStore}, or an empty store if the Kudiz section
     *         cannot be located
     */
    public static ObsDataStore parse(byte[] modFileBytes) {
        DECODER_CALLS.set(DECODER_CALLS.get()+1);
        if (modFileBytes == null || modFileBytes.length < 8) {
            return empty();
        }

        ByteBuffer buf = ByteBuffer.wrap(modFileBytes).order(ByteOrder.LITTLE_ENDIAN);

        int fileVersion = buf.getInt(0);
        if (fileVersion != EXPECTED_FILE_VERSION) {
            LOGGER.warn("ObsDataStore.parse: unexpected file version 0x{} (expected 0x{})",
                    Integer.toHexString(fileVersion), Integer.toHexString(EXPECTED_FILE_VERSION));
        }

        int kudizOffset = findKudizOffset(buf, modFileBytes);
        if (kudizOffset < 0) {
            LOGGER.debug("ObsDataStore.parse: could not locate Kudiz section via sentinel search; returning empty store");
            return empty();
        }

        LOGGER.debug("ObsDataStore.parse: found Kudiz section at offset 0x{}", Integer.toHexString(kudizOffset));
        return parseKudizSection(buf, kudizOffset, fileVersion);
    }

    /**
     * Parse the Kudiz OBS section from a {@code .mod} file when the Kudiz offset
     * is already known (provided by {@link dev.capsulearena.format.ZoaModFile#getKudizOffset()}).
     * <p>
     * This is the preferred entry point when the geometry parser has already
     * determined where the Kudiz section begins, avoiding the sentinel search.
     *
     * @param modFileBytes full contents of a {@code .mod} file
     * @param kudizOffset  byte offset of the Kudiz {@code material_count} int32
     * @return parsed {@code ObsDataStore}, or an empty store if the offset is invalid
     */
    public static ObsDataStore parse(byte[] modFileBytes, int kudizOffset) {
        DECODER_CALLS.set(DECODER_CALLS.get()+1);
        if (modFileBytes == null || modFileBytes.length < 8) {
            return empty();
        }
        if (kudizOffset < 0 || kudizOffset + 4 > modFileBytes.length) {
            LOGGER.debug("ObsDataStore.parse: invalid kudizOffset={}, falling back to sentinel search", kudizOffset);
            return parse(modFileBytes);
        }

        ByteBuffer buf = ByteBuffer.wrap(modFileBytes).order(ByteOrder.LITTLE_ENDIAN);
        int fileVersion = buf.getInt(0);

        LOGGER.debug("ObsDataStore.parse: using provided Kudiz offset 0x{}", Integer.toHexString(kudizOffset));
        return parseKudizSection(buf, kudizOffset, fileVersion);
    }

    /**
     * Parse the Kudiz section at the given absolute offset within the buffer.
     * <p>
     * Called once {@link #findKudizOffset(ByteBuffer, byte[])} has established the
     * starting position of the {@code material_count} int32.
     *
     * @param buf         little-endian buffer wrapping the full .mod file
     * @param kudizOffset absolute offset of the {@code material_count} int32
     * @param fileVersion file version word from offset 0x00
     * @return fully populated {@code ObsDataStore}
     */
    static ObsDataStore parseKudizSection(ByteBuffer buf, int kudizOffset, int fileVersion) {
        int pos = kudizOffset;

        // ---- Material override table ----
        int materialCount = buf.getInt(pos);
        pos += 4;
        // LoadKudiz (zoa_obs 0x1000CA20) reads every entry the count names and
        // CModel::GetMaterial (zoa_graphics 0x100113E0) indexes without a bound:
        // only a count whose entries cannot fit in the file is refused here.
        boolean materialTableValid=materialCount>=0
                &&(long)pos+(long)materialCount*KUDIZ_MATERIAL_ENTRY_SIZE+4<=buf.capacity();
        if (!materialTableValid) {
            LOGGER.warn("ObsDataStore: suspicious material_count={} at offset 0x{} — clamping to 0",
                    materialCount, Integer.toHexString(kudizOffset));
            materialCount = 0;
        }
        // Original LoadKudiz copies all 17 fields to the COMMON material, then
        // RestoreMaterial seeds BOTH instance tables. This table is not padding.
        List<dev.capsulearena.format.ZoaMaterial> materialOverrides=new ArrayList<>();
        List<List<String>> materialTextureStages=new ArrayList<>();
        for(int index=0;index<materialCount;index++) {
            List<String> textures=new ArrayList<>();
            for(int stage=0;stage<4;stage++)textures.add(readUtf16LE(buf,pos+stage*WCHAR32_SIZE,WCHAR32_SIZE));
            float[][] colours=new float[4][4];
            for(int channel=0;channel<4;channel++)for(int component=0;component<4;component++)
                colours[channel][component]=buf.getFloat(pos+0x100+channel*16+component*4);
            materialOverrides.add(new dev.capsulearena.format.ZoaMaterial(index,colours[0],colours[1],
                    colours[2],colours[3],buf.getFloat(pos+0x140),textures.getFirst()));
            materialTextureStages.add(List.copyOf(textures));pos+=KUDIZ_MATERIAL_ENTRY_SIZE;
        }

        // ---- Animation entry table ----
        int animationCount = buf.getInt(pos);
        pos += 4;
        if (animationCount < 0 || animationCount > 4096) {
            LOGGER.warn("ObsDataStore: suspicious animation_count={} — returning partial store", animationCount);
            return new ObsDataStore(Collections.emptyList(), Collections.emptyMap(), materialCount);
        }

        boolean hasSkipOffset = fileVersion > VERSION_WITH_SKIP_OFFSET;
        Map<String, ObsAnimationData> animations = new HashMap<>(animationCount);

        // Compatibility aggregate for legacy model-level callers. Runtime event
        // dispatch resolves against each ObsAnimationData resource table first.
        List<String> sharedResourceTable = new ArrayList<>();
        ObsResourceTable.Builder sourceResourceBuilder = new ObsResourceTable.Builder();

        // Map of action name -> resolved .ani filename from the Kudiz animation table.
        Map<String, String> animFilenames = new HashMap<>(animationCount);
        List<CommonAction> commonActions=new ArrayList<>(animationCount);
        List<CommonEntryBoundary> commonEntryBoundaries=new ArrayList<>(animationCount);
        boolean commonComplete=materialTableValid&&fileVersion==EXPECTED_FILE_VERSION;

        for (int i = 0; i < animationCount; i++) {
            if (pos + 4 > buf.capacity()) break;

            // entry_end_offset (absolute file position, version > 0xC6E8)
            int entryEndOffset = -1;
            if (hasSkipOffset) {
                entryEndOffset = buf.getInt(pos);
                pos += 4;
            }

            // action_name: wchar[64] (0x80 bytes)
            if (pos + WCHAR64_SIZE > buf.capacity()) break;
            String actionName = trimSourceActionName(readUtf16LE(buf, pos, WCHAR64_SIZE));
            pos += WCHAR64_SIZE;

            boolean isGlobal = GLOBAL_SCRIPT_ACTION.equals(actionName);
            String animFilename;
            if (isGlobal) {
                // Engine stores a placeholder filename; Java exposes an empty
                // animation path for this pseudo-action.
                animFilename = GLOBAL_SCRIPT_NONE_ANIMATION;
            } else {
                // anim_filename: wchar[64] (0x80 bytes), e.g. "anrs\NNNN.ani"
                if (pos + WCHAR64_SIZE > buf.capacity()) break;
                animFilename = readUtf16LE(buf, pos, WCHAR64_SIZE);
                pos += WCHAR64_SIZE;
            }
            String resolvedAnimationPath = isGlobal ? "" : normalizeAnimationPath(animFilename);
            animFilenames.put(actionName, resolvedAnimationPath);

            // has_events: 1 byte
            if (pos >= buf.capacity()) break;
            int hasEvents = buf.get(pos) & 0xFF;
            pos += 1;

            Map<Integer, List<AnimEventDef>> frameEvents = new HashMap<>();
            List<String> entryResourcePaths = Collections.emptyList();
            List<Integer> entryResourceTypes = Collections.emptyList();
            List<RawSelfControl> selfControls=List.of();

            if (hasEvents != 0) {
                ParseResult result = parseCFrameEventSys(buf, pos);
                frameEvents        = result.frameEvents;
                entryResourcePaths = result.resourcePaths;
                entryResourceTypes = result.resourceTypes;
                pos                = result.nextPos;
                selfControls=result.selfControls;
                commonComplete&=result.complete;
                appendMissingResources(sharedResourceTable, entryResourcePaths);
            }
            sourceResourceBuilder.addAction(actionName, entryResourcePaths, entryResourceTypes);

            // Frame count remains 0 here; the source .ani path is now carried by
            // ObsAnimationData and can be joined with ZoaAniFile metadata by callers.
            int frameCount = 0;

            ObsAnimationData animData = new ObsAnimationData(
                    actionName, resolvedAnimationPath, frameCount, frameEvents, entryResourcePaths);
            animations.put(actionName, animData);
            commonActions.add(new CommonAction(i,actionName,animFilename,selfControls));
            commonEntryBoundaries.add(new CommonEntryBoundary(i,actionName,entryEndOffset,pos,hasSkipOffset&&isGlobal));
            // Current EXE C5BEE0: ordinary filter-null/accepted records decode
            // sequentially (C5C59D -> C5C643); EndOffset is unused there.
            // Global_Script unconditionally seeks after its special branch
            // (C5C585 -> BE93F0), unlike an ordinary unfiltered record.
            // Filter-rejected ordinary records are not this parser's mode.
            if(hasSkipOffset&&isGlobal){
                if(entryEndOffset<0||entryEndOffset>buf.capacity())commonComplete=false;
                else pos=entryEndOffset;
            }
        }

        LOGGER.debug("ObsDataStore: parsed {} animations, {} shared resources; animFilenames={}",
                animations.size(), sharedResourceTable.size(), animFilenames);

        return new ObsDataStore(sharedResourceTable, animations, materialCount,materialOverrides,materialTextureStages,
                sourceResourceBuilder.build(),commonActions,commonComplete&&commonActions.size()==animationCount,commonEntryBoundaries);
    }

    private static void appendMissingResources(List<String> target, List<String> source) {
        for (String path : source) {
            if (path != null && !path.isBlank() && !target.contains(path)) {
                target.add(path);
            }
        }
    }

    // =========================================================================
    // CFrameEventSys parser
    // =========================================================================

    /** Internal result holder for parseCFrameEventSys. */
    private static final class ParseResult {
        final List<String> resourcePaths;
        final List<Integer> resourceTypes;
        final Map<Integer, List<AnimEventDef>> frameEvents;
        final int nextPos;
        final List<RawSelfControl> selfControls;
        final boolean complete;

        ParseResult(List<String> resourcePaths, List<Integer> resourceTypes,
                    Map<Integer, List<AnimEventDef>> frameEvents,
                    int nextPos) {
            this(resourcePaths,resourceTypes,frameEvents,nextPos,List.of(),false);
        }
        ParseResult(List<String> resourcePaths,List<Integer> resourceTypes,
                    Map<Integer,List<AnimEventDef>> frameEvents,int nextPos,
                    List<RawSelfControl> selfControls,boolean complete) {
            this.resourcePaths = resourcePaths;
            this.resourceTypes = resourceTypes;
            this.frameEvents   = frameEvents;
            this.nextPos       = nextPos;
            this.selfControls=List.copyOf(selfControls);this.complete=complete;
        }
    }

    /**
     * Parse one {@code CFrameEventSys} block starting at {@code pos}.
     * <p>
     * Layout:
     * <pre>
     * [int32]                resource_count
     * [resource_count × 0x44] resource entries:
     *     [int32]    resource_type_id
     *     [wchar[32]] resource_path (0x40 bytes)
     * [int32]                frame_group_count
     * per frame group:
     *     [int32] frame_number  (−1 = global, 0+ = animation frame)
     *     [int32] event_count
     *     [event_count × 0xAC] AnimEvent records
     * </pre>
     *
     * @param buf little-endian buffer
     * @param pos start of the CFrameEventSys block
     * @return parse result with resource paths, frame events, and advanced position
     */
    private static ParseResult parseCFrameEventSys(ByteBuffer buf, int pos) {
        List<String> resourcePaths = new ArrayList<>();
        List<Integer> resourceTypes = new ArrayList<>();
        Map<Integer, List<AnimEventDef>> frameEvents = new HashMap<>();
        List<RawSelfControl> selfControls=new ArrayList<>();
        boolean complete=true;int ordinal=0;

        if (pos + 4 > buf.capacity()) {
            return new ParseResult(resourcePaths, resourceTypes, frameEvents, pos);
        }

        // ---- Resource table ----
        int resourceCount = buf.getInt(pos);
        pos += 4;

        if (resourceCount < 0 || resourceCount > 1024) {
            LOGGER.warn("ObsDataStore: suspicious resource_count={}, skipping CFrameEventSys", resourceCount);
            return new ParseResult(resourcePaths, resourceTypes, frameEvents, pos);
        }

        for (int r = 0; r < resourceCount; r++) {
            if (pos + RESOURCE_ENTRY_SIZE > buf.capacity()){complete=false;break;}
            // resource_type_id: int32
            resourceTypes.add(buf.getInt(pos));
            pos += 4;
            // resource_path: wchar[32] (0x40 bytes)
            String path = readUtf16LE(buf, pos, WCHAR32_SIZE);
            resourcePaths.add(path);
            pos += WCHAR32_SIZE;
        }

        // ---- Frame event map ----
        if (pos + 4 > buf.capacity()) {
            return new ParseResult(resourcePaths, resourceTypes, frameEvents, pos);
        }

        int frameGroupCount = buf.getInt(pos);
        pos += 4;

        if (frameGroupCount < 0 || frameGroupCount > 65536) {
            LOGGER.warn("ObsDataStore: suspicious frame_group_count={}", frameGroupCount);
            return new ParseResult(resourcePaths, resourceTypes, frameEvents, pos);
        }

        for (int g = 0; g < frameGroupCount; g++) {
            if (pos + 8 > buf.capacity()){complete=false;break;}

            int frameNumber = buf.getInt(pos);   // −1 = global/always
            pos += 4;
            int eventCount  = buf.getInt(pos);
            pos += 4;

            if (eventCount < 0 || eventCount > 4096) {
                LOGGER.warn("ObsDataStore: suspicious event_count={} at frame {}, stopping parse",
                        eventCount, frameNumber);
                complete=false;
                break;
            }

            List<AnimEventDef> events = new ArrayList<>(eventCount);
            for (int e = 0; e < eventCount; e++) {
                if (pos + AnimEventDef.STRUCT_SIZE > buf.capacity()){complete=false;break;}
                AnimEventDef event = AnimEventDef.parse(buf, pos);
                events.add(event);
                int kind=event.rawEventType;
                if(event.resourceIndex==-1&&(kind==12||kind==15||kind==16||kind==17||kind==18||kind==27))
                    selfControls.add(new RawSelfControl(frameNumber,ordinal,kind,event.paramX));
                ordinal++;
                pos += AnimEventDef.STRUCT_SIZE;
            }

            if (!events.isEmpty()) {
                frameEvents.put(frameNumber, events);
            }
        }

        return new ParseResult(resourcePaths, resourceTypes, frameEvents, pos,selfControls,complete);
    }

    // =========================================================================
    // Kudiz offset finder
    // =========================================================================

    /**
     * Locate the start of the Kudiz section by searching for the
     * {@code "Global_Script"} UTF-16LE sentinel.
     * <p>
     * Strategy:
     * <ol>
     *   <li>Scan {@code modFileBytes} for {@link #GLOBAL_SCRIPT_UTF16LE} starting
     *       at offset 0x04 (after the file version word).</li>
     *   <li>For each match at position P (the action_name field start):
     *       {@code entry_end_offset} int32 is at P-4 (version > 0xC6E8).
     *       {@code animation_count} int32 is at P-4-4,
     *       which works when Global_Script is the first (index 0) animation entry.</li>
     *   <li>Back up to find the Kudiz start:
     *       {@code kudizStart = P - 4 - 4 - materialCount*0x144 - 4}
     *       where materialCount = buf.getInt(kudizStart).</li>
     *   <li>Validate: the int32 at the candidate start equals the trial count,
     *       trying counts upward from 0 (the original loader has no upper bound).</li>
     * </ol>
     *
     * @param buf          little-endian buffer wrapping the .mod file
     * @param modFileBytes raw bytes (for byte-level sentinel scan)
     * @return absolute offset of the Kudiz {@code material_count} int32,
     *         or {@code -1} if not found
     */
    static int findKudizOffset(ByteBuffer buf, byte[] modFileBytes) {
        byte[] sentinel = GLOBAL_SCRIPT_UTF16LE; // 26 bytes: "Global_Script" in UTF-16LE
        int sentinelLen = sentinel.length;

        // Scan for the sentinel starting after the file version word (offset 4)
        outer:
        for (int i = 4; i <= modFileBytes.length - sentinelLen; i++) {
            for (int j = 0; j < sentinelLen; j++) {
                if (modFileBytes[i + j] != sentinel[j]) continue outer;
            }

            // Found "Global_Script" at position i. This is the action_name field
            // (wchar[64], 0x80 bytes) of an animation entry.
            //
            // Layout before this point (version > 0xC6E8):
            //   [entry_end_offset: int32] at i - 4
            //   [animation_count: int32]  at i - 4 - 4  (if Global_Script is entry 0)
            //   [material table: materialCount * 0x144 bytes]
            //   [material_count: int32]   at kudizStart
            //
            // So: kudizStart = i - 8 - materialCount * 0x144 - 4
            // But we don't know materialCount yet. Instead, we read the candidate
            // animation_count at i-8, then try materialCount values.

            int animCountPos = i - 8; // position of animation_count int32
            if (animCountPos < 4) continue; // too close to file start

            int animCount = buf.getInt(animCountPos);
            if (animCount < 1 || animCount > 4096) continue; // not plausible

            // Try to find materialCount by reading the int32 before the material table.
            // The material table ends at animCountPos, so:
            //   materialTableEnd = animCountPos
            //   materialTableStart = materialTableEnd - materialCount * 0x144
            //   materialCountPos = materialTableStart - 4
            //
            // We try materialCount upward from 0 and validate.
            for (int mc = 0; ; mc++) {
                int candidateKudizStart = animCountPos - mc * KUDIZ_MATERIAL_ENTRY_SIZE - 4;
                if (candidateKudizStart < 0) break;

                int readMc = buf.getInt(candidateKudizStart);
                if (readMc == mc) {
                    // Self-consistent: the int32 at this position equals our trial materialCount.
                    LOGGER.debug("findKudizOffset: sentinel at 0x{}, materialCount={}, kudizStart=0x{}",
                            Integer.toHexString(i), mc, Integer.toHexString(candidateKudizStart));
                    return candidateKudizStart;
                }
            }

            // If the loop above didn't find a match, this sentinel occurrence may be
            // a false positive (e.g., "Global_Script" appearing in texture data).
            // Continue scanning for the next occurrence.
        }

        return -1;
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private static String normalizeAnimationPath(String animationPath) {
        if (animationPath == null || animationPath.isBlank()) {
            return "";
        }
        return animationPath.replace('\\', '/').toLowerCase(Locale.ROOT);
    }
    /** C5BEE0 removes trailing U+0020 while length>1, not Java whitespace.
     * Leading whitespace/tabs survive, and a nonempty all-space name stays
     * one space rather than becoming the empty action. */
    private static String trimSourceActionName(String value) {
        int end=value.length();while(end>1&&value.charAt(end-1)==' ')end--;
        return value.substring(0,end);
    }

    /**
     * Read a null-terminated UTF-16LE string from the buffer at an absolute position.
     *
     * @param buf      little-endian ByteBuffer
     * @param offset   absolute start offset of the wchar string
     * @param maxBytes maximum bytes to read (e.g. 0x80 for wchar[64])
     * @return decoded string, never null
     */
    private static String readUtf16LE(ByteBuffer buf, int offset, int maxBytes) {
        int limit = Math.min(offset + maxBytes, buf.capacity());
        // Find null terminator
        int end = offset;
        while (end + 1 < limit) {
            if (buf.get(end) == 0 && buf.get(end + 1) == 0) break;
            end += 2;
        }
        int len = end - offset;
        if (len <= 0) return "";
        byte[] bytes = new byte[len];
        for (int i = 0; i < len; i++) {
            bytes[i] = buf.get(offset + i);
        }
        return new String(bytes, StandardCharsets.UTF_16LE);
    }

    /** Returns an empty, immutable {@code ObsDataStore} (for models with no OBS data). */
    public static ObsDataStore empty() {
        return new ObsDataStore(Collections.emptyList(), Collections.emptyMap(), 0);
    }

    // =========================================================================
    // Object overrides
    // =========================================================================

    @Override
    public String toString() {
        return String.format("ObsDataStore{materials=%d animations=%d resources=%d}",
                materialCount, animations.size(), resourceTable.size());
    }
}
