package dev.capsulearena.animation.obs;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Parsed representation of one original {@code AnimEvent} struct ({@code _event_info}).
 * <p>
 * The struct is serialized as a flat 172-byte (0xAC) block inside the
 * {@code CFrameEventSys} frame-event map in the Kudiz OBS section of a {@code .mod} file.
 * The engine copies it as 0x2B (43) dwords during {@code CFrameEventSys::Load}.
 *
 * <h2>Binary layout (all little-endian)</h2>
 * <pre>
 * Offset  Size  Type        Field
 * ------  ----  ----------  ------------------------------------------------
 * 0x00    4     int32       resourceIndex   -1=self, >=0=child resource index
 * 0x04    4     int32       eventType       AnimEvent type ID (see AnimEventType)
 * 0x08    4     float       paramX          Primary parameter (context-dependent)
 * 0x0C    4     float       paramY          Secondary parameter
 * 0x10    4     float       paramZ          Tertiary parameter
 * 0x14    4     float       paramW          Quaternary (power, alpha speed, etc.)
 * 0x18    4     float       extraFloat0     MATERIAL alpha / extra data [0]
 * 0x1C    4     float       extraFloat1     MATERIAL red   / extra data [1]
 * 0x20    4     float       extraFloat2     MATERIAL green / extra data [2]
 * 0x24    4     float       extraFloat3     MATERIAL blue  / extra data [3]
 * 0x28    4     uint32      reserved        Always 0 (observed in all samples)
 * 0x2C    128   wchar[64]   boneName        Bone/node name, UTF-16LE, null-padded
 *                                           e.g. "booster_01", "beam sword", "fire1"
 * ------
 * Total: 0x2C + 0x80 = 0xAC (172 bytes)
 * </pre>
 *
 * <p>Source struct: {@code zoa_obs/chunk_001.c}, loaded by
 * {@code CFrameEventSys::Load} at {@code 0x10006E80}.
 * Validated against an original unit model: 1,044 events across 69 animations.
 */
public final class AnimEventDef {

    // =========================================================================
    // Layout constants (matching original binary struct offsets)
    // =========================================================================

    /** Size of one serialized AnimEvent record in bytes. */
    public static final int STRUCT_SIZE = 0xAC; // 172 bytes

    // Struct field offsets (relative to record start)
    private static final int OFF_RESOURCE_INDEX = 0x00;
    private static final int OFF_EVENT_TYPE     = 0x04;
    private static final int OFF_PARAM_X        = 0x08;
    private static final int OFF_PARAM_Y        = 0x0C;
    private static final int OFF_PARAM_Z        = 0x10;
    private static final int OFF_PARAM_W        = 0x14;
    private static final int OFF_EXTRA_FLOAT_0  = 0x18; // color_r
    private static final int OFF_EXTRA_FLOAT_1  = 0x1C; // color_g
    private static final int OFF_EXTRA_FLOAT_2  = 0x20; // color_b
    private static final int OFF_EXTRA_FLOAT_3  = 0x24; // color_a
    private static final int OFF_RESERVED       = 0x28;
    private static final int OFF_BONE_NAME      = 0x2C; // 128 bytes (64 wchars)
    private static final int BONE_NAME_MAX_BYTES = 0x80; // 128 bytes

    // =========================================================================
    // Fields
    // =========================================================================

    /**
     * Index into the {@code CFrameEventSys} resource table.
     * {@code -1} means the event targets the model itself (self-event via
     * {@code CModelObs::ThisEvent}).
     * {@code >= 0} is an index into the per-animation resource list
     * ({@code CEffect*}, {@code CModelObs*}, or sound handle).
     */
    public final int resourceIndex;

    /**
     * Raw event type integer as read from the binary.
     * Use {@link #resolvedType()} for the enum representation.
     */
    public final int rawEventType;

    /**
     * Primary float parameter. Meaning depends on event type:
     * <ul>
     *   <li>ATTACH/DETACH_EFFECT — float-cast resource slot index</li>
     *   <li>FORWARD, RIGHT, UP — movement distance (ZOA units)</li>
     *   <li>PLAYRATE — playback speed multiplier</li>
     *   <li>STOPDELAY — frames before stop</li>
     *   <li>VOLUME — volume level [0, 1]</li>
     *   <li>FADE — current alpha value</li>
     * </ul>
     */
    public final float paramX;

    /**
     * Secondary float parameter. Meaning depends on event type:
     * <ul>
     *   <li>ROTATION/POSITION/SCALE — Y component</li>
     *   <li>FADE — target alpha value</li>
     * </ul>
     */
    public final float paramY;

    /**
     * Tertiary float parameter. Meaning depends on event type:
     * <ul>
     *   <li>ROTATION/POSITION/SCALE — Z component</li>
     *   <li>FADE — alpha transition speed</li>
     * </ul>
     */
    public final float paramZ;

    /**
     * Quaternary float parameter. Meaning depends on event type:
     * <ul>
     *   <li>MATERIAL — specular power value (D3DMATERIAL9.Power)</li>
     *   <li>FADE — alpha speed (alternate path)</li>
     * </ul>
     */
    public final float paramW;

    /**
     * Extra float data [0..3], packed at offsets 0x18–0x24.
     * For MATERIAL events these are authored ARGB colour override values.
     * For other events these fields are context-dependent or unused.
     * <p>
     * MATERIAL mapping: [0]=A, [1]=R, [2]=G, [3]=B (ThisEvent 100095D0).
     */
    public final float[] extraFloats; // length 4

    /**
     * Reserved uint32 at offset 0x28. Always observed as 0 in all analyzed
     * .mod files. Kept for round-trip fidelity.
     */
    public final int reserved;

    /**
     * Bone or node name for attachment events (ATTACH_EFFECT, DETACH_EFFECT,
     * HIDE, SHOW). Stored as UTF-16LE, null-padded to 128 bytes (64 wchars).
     * Examples: {@code "booster_01"}, {@code "beam sword"}, {@code "fire1"},
     * {@code "Skj01"} (special skeleton root).
     * Empty string for events that do not reference a bone.
     */
    public final String boneName;

    // =========================================================================
    // Constructor (private — use parse())
    // =========================================================================

    private AnimEventDef(
            int resourceIndex,
            int rawEventType,
            float paramX, float paramY, float paramZ, float paramW,
            float[] extraFloats,
            int reserved,
            String boneName) {
        this.resourceIndex = resourceIndex;
        this.rawEventType  = rawEventType;
        this.paramX        = paramX;
        this.paramY        = paramY;
        this.paramZ        = paramZ;
        this.paramW        = paramW;
        this.extraFloats   = extraFloats;
        this.reserved      = reserved;
        this.boneName      = boneName;
    }

    // =========================================================================
    // Parse
    // =========================================================================

    /** Typed-input construction; no source event-record decoding or parameter normalization. */
    public static AnimEventDef fromInputs(int resourceIndex,int rawEventType,float[] parameters,int reserved,String boneName){
        if(parameters.length!=8||boneName==null)throw new IllegalArgumentException("complete presentation event inputs required");
        return new AnimEventDef(resourceIndex,rawEventType,parameters[0],parameters[1],parameters[2],parameters[3],java.util.Arrays.copyOfRange(parameters,4,8),reserved,boneName);
    }

    /**
     * Parse one {@code AnimEvent} record from a little-endian {@link ByteBuffer}.
     *
     * <p>The buffer's position is NOT modified; this method uses absolute
     * positional reads so callers can advance independently.
     *
     * @param buf    buffer wrapping the full .mod file data (little-endian)
     * @param offset absolute byte offset of the record within {@code buf}
     * @return parsed, immutable {@code AnimEventDef}
     * @throws IllegalArgumentException if {@code offset + STRUCT_SIZE} exceeds the buffer
     */
    public static AnimEventDef parse(ByteBuffer buf, int offset) {
        if (offset < 0 || offset + STRUCT_SIZE > buf.capacity()) {
            throw new IllegalArgumentException(String.format(
                    "AnimEventDef.parse: offset 0x%X + 0xAC exceeds buffer capacity 0x%X",
                    offset, buf.capacity()));
        }

        // Ensure little-endian — callers may pass any-order buffer, so we wrap
        // a slice with correct order. Using absolute reads avoids touching position.
        // (ZoaModParser always wraps with LITTLE_ENDIAN, but be defensive.)
        // We read directly using absolute get methods which honour the buffer's order.

        int resourceIndex = buf.getInt(offset + OFF_RESOURCE_INDEX);
        int rawEventType  = buf.getInt(offset + OFF_EVENT_TYPE);

        float paramX = buf.getFloat(offset + OFF_PARAM_X);
        float paramY = buf.getFloat(offset + OFF_PARAM_Y);
        float paramZ = buf.getFloat(offset + OFF_PARAM_Z);
        float paramW = buf.getFloat(offset + OFF_PARAM_W);

        float[] extraFloats = new float[4];
        extraFloats[0] = buf.getFloat(offset + OFF_EXTRA_FLOAT_0);
        extraFloats[1] = buf.getFloat(offset + OFF_EXTRA_FLOAT_1);
        extraFloats[2] = buf.getFloat(offset + OFF_EXTRA_FLOAT_2);
        extraFloats[3] = buf.getFloat(offset + OFF_EXTRA_FLOAT_3);

        int reserved = buf.getInt(offset + OFF_RESERVED);

        // Read bone name: 128 bytes of UTF-16LE at offset 0x2C
        byte[] nameBytes = new byte[BONE_NAME_MAX_BYTES];
        for (int i = 0; i < BONE_NAME_MAX_BYTES; i++) {
            nameBytes[i] = buf.get(offset + OFF_BONE_NAME + i);
        }
        // Find null terminator (two consecutive zero bytes on even boundary)
        int nameLen = 0;
        while (nameLen + 1 < BONE_NAME_MAX_BYTES) {
            if (nameBytes[nameLen] == 0 && nameBytes[nameLen + 1] == 0) break;
            nameLen += 2;
        }
        String boneName = nameLen > 0
                ? new String(nameBytes, 0, nameLen, StandardCharsets.UTF_16LE)
                : "";

        return new AnimEventDef(
                resourceIndex, rawEventType,
                paramX, paramY, paramZ, paramW,
                extraFloats,
                reserved,
                boneName);
    }

    // =========================================================================
    // Convenience accessors
    // =========================================================================

    /**
     * Resolve the enum representation of this event's type.
     * Returns {@code null} for unknown / unused IDs (4, 5, 25, 26) or IDs outside
     * the valid range — callers should handle {@code null} gracefully.
     */
    public AnimEventType resolvedType() {
        return AnimEventType.fromId(rawEventType);
    }

    /**
     * For ATTACH_EFFECT / ATTACH_EFFECT_FORCED events, {@code paramX} stores the
     * resource slot as a float (e.g., {@code 0.0f}, {@code 1.0f}, {@code 2.0f}).
     * This helper casts it to int for index lookup.
     *
     * <p>From original source: {@code int slot = (int)event.param_x;} used in
     * {@code CFrameEventSys::ThisEvent} at {@code 0x10003F00}.
     */
    public int resourceSlotIndex() {
        return (int) paramX;
    }
    public int effectSlotIndex() {return resourceSlotIndex();}

    /**
     * For MATERIAL events, returns the RGBA colour override as a float[4].
     * This is the same data as {@link #extraFloats} — provided for readability.
     */
    public float[] getMaterialColorRGBA() {
        return extraFloats.clone();
    }

    /**
     * Returns {@code true} if this event targets a child resource
     * ({@code resourceIndex >= 0}), meaning {@code CModelObs::ChildEvent} handles it.
     */
    public boolean isChildEvent() {
        return resourceIndex >= 0;
    }

    /**
     * Returns {@code true} if this event targets the model itself
     * ({@code resourceIndex == -1}), meaning {@code CModelObs::ThisEvent} handles it.
     */
    public boolean isSelfEvent() {
        return resourceIndex == -1;
    }

    // =========================================================================
    // Object overrides
    // =========================================================================

    @Override
    public String toString() {
        AnimEventType type = resolvedType();
        String typeName = type != null ? type.name() : ("UNKNOWN_" + rawEventType);
        return String.format("AnimEvent{type=%s res=%d px=%.3f py=%.3f pz=%.3f pw=%.3f bone='%s'}",
                typeName, resourceIndex, paramX, paramY, paramZ, paramW, boneName);
    }
}
