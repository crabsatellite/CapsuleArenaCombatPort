package dev.capsulearena.animation.obs;

/**
 * OBS animation event type enum.
 * <p>
 * Maps the {@code event_type} field (int32 at offset 0x04) of the {@code AnimEvent}
 * struct ({@code _event_info}, 0xAC bytes) serialized in the {@code .mod} Kudiz section.
 * <p>
 * Dispatched at runtime by:
 * <ul>
 *   <li>{@code CModelObs::ThisEvent()} — events targeting the model itself</li>
 *   <li>{@code CModelObs::ChildEvent()} — events targeting child resources</li>
 * </ul>
 * <p>
 * Source: {@code zoa_obs/chunk_001.c}, switch table at {@code 0x10003F00} (ThisEvent)
 * and {@code 0x10004A00} (ChildEvent).
 * <p>
 * Types 4, 5, 14 (0x0E), 25, and 26 are unused/no-op in both handlers.
 * Current C57A20/C56400 also map raw 14 to their default epilogues. All 20,115
 * reaction rows have negative keys (-1/-2), excluded by ordinary C5CFC0 queries.
 * Authoring/exporter intent is unknown; do not infer resource preloading from it.
 */
public enum AnimEventType {

    // ------------------------------------------------------------------
    // Type ID 1 — Material override
    // Handler: ThisEvent
    // param_w = specular power; extraFloats = RGBA override colour
    // CModelObs::ThisEvent case 1 → CMaterial::SetColor + CModel::RestoreMaterial
    // ------------------------------------------------------------------
    MATERIAL(1),

    // ------------------------------------------------------------------
    // Type ID 2 — Attach effect to bone
    // Handler: ThisEvent
    // param_x (float→int) = resource slot in CFrameEventSys resource table
    // boneName            = target bone/node name (e.g. "booster_01")
    // CModelObs::ThisEvent case 2 → CModel::AttachSceneObject(effect, bone)
    // ------------------------------------------------------------------
    ATTACH_EFFECT(2),

    // ------------------------------------------------------------------
    // Type ID 3 — Detach effect from bone
    // Handler: ThisEvent
    // param_x = resource slot; boneName = bone previously attached to
    // CModelObs::ThisEvent case 3 → CModel::DetachSceneObject(effect, bone)
    // ------------------------------------------------------------------
    DETACH_EFFECT(3),

    // IDs 4, 5 — unused / no-op (omitted from enum)

    // ------------------------------------------------------------------
    // Type ID 6 — Attach effect (forced restore)
    // Same as ATTACH_EFFECT but calls CEffect::ForcedRestore() first to
    // reset the particle system unless DetachOption==3 and still active.
    // Handler: ThisEvent case 6
    // ------------------------------------------------------------------
    ATTACH_EFFECT_FORCED(6),

    // ------------------------------------------------------------------
    // Type ID 7 — Detach effect (alternate path)
    // Same semantics as DETACH_EFFECT; separate code path in ThisEvent.
    // Handler: ThisEvent case 7
    // ------------------------------------------------------------------
    DETACH_EFFECT_ALT(7),

    // ------------------------------------------------------------------
    // Type ID 8 — Set rotation
    // param_xyz = yaw/pitch/roll in DEGREES
    // Handler: both ThisEvent and ChildEvent
    // CModelObs offset +0x380 (rotation angles, applied each frame)
    // ------------------------------------------------------------------
    ROTATION(8),

    // ------------------------------------------------------------------
    // Type ID 9 — Set world position
    // param_xyz = target world position (x, y, z)
    // Handler: both
    // ------------------------------------------------------------------
    POSITION(9),

    // ------------------------------------------------------------------
    // Type ID 10 — Set scale
    // param_xyz = scale (x, y, z) — non-uniform scale supported
    // Handler: both
    // ------------------------------------------------------------------
    SCALE(10),

    // ------------------------------------------------------------------
    // Type ID 11 — Play 3D sound
    // resourceIndex = sound resource slot (sdrs\*.zsd)
    // Played via CSoundSystem at the entity's world position
    // Handler: ThisEvent case 11
    // ------------------------------------------------------------------
    SOUND(11),

    // ------------------------------------------------------------------
    // Type ID 12 — Delay
    // param_x = delay value added to the event system's tracking list
    // Used to defer subsequent events; engine-internal timing mechanism
    // Handler: ThisEvent case 12
    // ------------------------------------------------------------------
    DELAY(12),

    // ------------------------------------------------------------------
    // Type ID 13 — Swap texture
    // resourceIndex = texture resource slot
    // Applies texture override to material via CMaterial::SetTexture
    // Handler: ThisEvent case 13
    // ------------------------------------------------------------------
    TEXTURE(13),

    // ------------------------------------------------------------------
    // Type ID 14 — Runtime no-op; authoring/exporter meaning is unknown.
    // Current C57A20/C56400 jump tables select their default return.
    // Reaction rows occur only at negative keys (-1/-2), outside ordinary queries.
    // Included for completeness when parsing raw event_type values.
    // ------------------------------------------------------------------
    UNKNOWN_0E(14),

    // ------------------------------------------------------------------
    // Type ID 15 — Move along forward vector
    // param_x = distance (ZOA units) along entity's forward direction
    // Handler: both ThisEvent and ChildEvent
    // ------------------------------------------------------------------
    FORWARD(15),

    // ------------------------------------------------------------------
    // Type ID 16 — Move along right vector
    // param_x = distance along entity's right direction
    // Handler: both
    // ------------------------------------------------------------------
    RIGHT(16),

    // ------------------------------------------------------------------
    // Type ID 17 — Set animation playback rate
    // param_x = playback speed multiplier (1.0 = normal)
    // Handler: ThisEvent
    // ------------------------------------------------------------------
    PLAYRATE(17),

    // ------------------------------------------------------------------
    // Type ID 18 — Stop after delay
    // param_x = number of frames to wait before animation stops
    // CModelObs +0x456 (ani_stop_delay u16) + +0x458 (ani_stop_counter u16)
    // Handler: ThisEvent
    // ------------------------------------------------------------------
    STOPDELAY(18),

    // ------------------------------------------------------------------
    // Type ID 19 — Reset child effect
    // Calls CEffect::Reset() on the child resource
    // Handler: ChildEvent only
    // ------------------------------------------------------------------
    RESET(19),

    // ------------------------------------------------------------------
    // Type ID 20 — Hide node
    // boneName = name of the skeleton node to hide (set invisible)
    // CModel::SetVisible(bone, false)
    // Handler: ThisEvent
    // ------------------------------------------------------------------
    HIDE(20),

    // ------------------------------------------------------------------
    // Type ID 21 — Show node
    // boneName = name of the skeleton node to make visible
    // CModel::SetVisible(bone, true)
    // Handler: ThisEvent
    // ------------------------------------------------------------------
    SHOW(21),

    // ------------------------------------------------------------------
    // Type ID 22 — Set sound volume
    // param_x = volume level (0.0–1.0)
    // Handler: ChildEvent only (targets sound child resource)
    // ------------------------------------------------------------------
    VOLUME(22),

    // ------------------------------------------------------------------
    // Type ID 23 — Set volume distance
    // param_x = max audible distance (ZOA units)
    // Handler: ChildEvent only
    // ------------------------------------------------------------------
    VOLUME_DIST(23),

    // ------------------------------------------------------------------
    // Type ID 24 — Fade alpha
    // param_x = current alpha; param_y = target alpha; param_z = speed
    // CModelObs +0x384 (fade_alpha_current), +0x388 (target), +0x38C (speed)
    // Handler: ThisEvent
    // ------------------------------------------------------------------
    FADE(24),

    // IDs 25, 26 — unused / no-op (omitted)

    // ------------------------------------------------------------------
    // Type ID 27 (0x1B) — Move along up vector
    // param_x = distance along entity's up direction
    // Handler: both ThisEvent and ChildEvent
    // ------------------------------------------------------------------
    UP(27);

    // =========================================================================

    /** Raw integer value as stored in the AnimEvent struct at offset 0x04. */
    public final int id;

    AnimEventType(int id) {
        this.id = id;
    }

    // =========================================================================
    // Category predicates
    // =========================================================================

    /**
     * Returns {@code true} for event types that attach or detach a CEffect particle
     * system to a skeleton bone: ATTACH_EFFECT (2), DETACH_EFFECT (3),
     * ATTACH_EFFECT_FORCED (6), DETACH_EFFECT_ALT (7).
     */
    public boolean isEffectEvent() {
        return this == ATTACH_EFFECT
                || this == DETACH_EFFECT
                || this == ATTACH_EFFECT_FORCED
                || this == DETACH_EFFECT_ALT;
    }

    /**
     * Returns {@code true} for the SOUND event (11), which triggers a 3D
     * positional sound via CSoundSystem using a {@code sdrs\*.zsd} resource.
     */
    public boolean isSoundEvent() {
        return this == SOUND;
    }

    /**
     * Returns {@code true} for events that modify position, rotation, scale,
     * or directional movement: ROTATION (8), POSITION (9), SCALE (10),
     * FORWARD (15), RIGHT (16), UP (27).
     */
    public boolean isTransformEvent() {
        return this == ROTATION
                || this == POSITION
                || this == SCALE
                || this == FORWARD
                || this == RIGHT
                || this == UP;
    }

    /**
     * Returns {@code true} for HIDE (20) and SHOW (21), which toggle the
     * visibility of named skeleton nodes.
     */
    public boolean isVisibilityEvent() {
        return this == HIDE || this == SHOW;
    }

    // =========================================================================
    // Lookup helper
    // =========================================================================

    /**
     * Resolve an {@code AnimEventType} from its raw integer ID.
     * Returns {@code null} for IDs that are unused (4, 5, 25, 26) or out of range.
     *
     * @param id raw event_type value from the AnimEvent struct
     * @return matching enum constant, or {@code null} if not recognized
     */
    public static AnimEventType fromId(int id) {
        for (AnimEventType t : VALUES) {
            if (t.id == id) return t;
        }
        return null;
    }

    /** Cached values() array — avoids repeated allocation in hot paths. */
    private static final AnimEventType[] VALUES = AnimEventType.values();
}
