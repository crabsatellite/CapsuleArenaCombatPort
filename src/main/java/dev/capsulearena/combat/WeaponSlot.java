package dev.capsulearena.combat;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import dev.combatcontent.kernel.MagazineRecharge;
import dev.combatcontent.protocol.WeaponDocument;
import dev.combatcontent.bridge.WeaponDocuments;

/**
 * Per-slot weapon configuration — mirrors the weapon-state sub-object hanging off
 * CUnit+0x09D4 (m_pWeaponState) and the fields used by CUnitAttackFSM during
 * AttackBranch (0x006B11F0).
 *
 * <p>Each UnitEntity carries three WeaponSlots (indices 0-2: melee, range,
 * heavy), plus a fourth fatal/special slot selected by key 4. All
 * numeric values come from the unit's GridData (GDT) record and are loaded once
 * at entity-spawn time.
 *
 * <p>Animation names follow the original OBS convention: the {@code animations} map
 * keys are canonical state tokens (e.g., {@code "stay1"}, {@code "stay2"},
 * {@code "dash01"}) and values are 4-character animation IDs
 * (e.g., {@code "0100"}) that index into the unit's .mod file.  The combo suffix
 * is resolved by {@link ComboTracker#getAnimationSuffix()}.
 */
public class WeaponSlot {

    // -------------------------------------------------------------------------
    // Weapon identity
    // -------------------------------------------------------------------------

    /** Weapon type (melee/range/sniper/funnel/rush). */
    public final WeaponType weaponType;

    /** Weapon rank (C/B/A) — affects boost cost multipliers. */
    public final WeaponRank weaponRank;

    /** Source hit material/reaction family from UnitWeaponGridData.m_nHitType. */
    public final WeaponHitType hitType;
    public final WeaponDeliveryKind deliveryKind;
    public final SpecialAttackFamily specialAttackFamily;
    public final int sourceWeaponId;
    public final WeaponSourceProfile sourceProfile;

    // -------------------------------------------------------------------------
    // Combat stats
    // -------------------------------------------------------------------------

    /**
     * Base damage per hit before any type-advantage, rank, or buff modifiers.
     * Loaded from GridData; stored as a plain float (no XOR in Minecraft).
     */
    public final float baseDamage;

    /**
     * Effective range in Minecraft blocks.  For melee: lunge/hitbox reach.
     * For ranged: maximum projectile travel distance.
     *
     * <p>Common content uses explicit host-world blocks. Source coordinate/unit
     * conversion remains the private importer's responsibility, not this slot.
     */
    public final float range;

    // -------------------------------------------------------------------------
    // Ammo system
    // -------------------------------------------------------------------------

    /** Base maximum ammo capacity for this slot (0 = infinite / melee). */
    public final int ammoMax;

    /** Dynamic skill-conditioned bonus capacity added on top of {@link #ammoMax}. */
    private int bonusAmmoCapacity;

    /** Current ammo remaining. Mutable — consumed on each attack. */
    private int ammoCurrent;

    // -------------------------------------------------------------------------
    // Timing
    // -------------------------------------------------------------------------

    /**
     * Cooldown between attacks in ticks (20 ticks = 1 second).
     * Corresponds to the per-weapon cooldown timer tracked in CUnitAttackFSM.
     */
    public final int cooldownTicks;

    // -------------------------------------------------------------------------
    // Combo system
    // -------------------------------------------------------------------------

    /**
     * Maximum number of source-declared attack actions before the chain resets.
     * The current client stores values 1..5 at 0012.gdt +0x260 and the matching
     * action names in five wstring entries beginning at +0x261.
     */
    public final int comboMax;

    /**
     * Optional Minecraft-side per-combo base-damage overrides. Current generated
     * source slots leave this unset; source skill additions at CUnit+0xA59..0xA61
     * are resolved separately by {@link SourceAttackSkillModifier}.
     */
    private final float[] comboDamage;

    /**
     * Optional Minecraft-side per-combo base-range overrides. The old attribution
     * to CUnit+0xA95..0xA9D was wrong: those are playback multipliers. Literal
     * source range additions are int16 CUnit+0xA71..0xA75 and are resolved by
     * {@link SourceAttackSkillModifier}.
     */
    private final float[] comboRange;

    /**
     * Minecraft collision-target cap retained for compatibility. It is not backed
     * by CUnit+0xA71..0xA75; binary consumer 0x006A098C proves those fields extend
     * weapon RangeSize. Generated source slots therefore keep this adapter at one
     * target until original swept-volume/multi-target semantics are recovered.
     */
    private final int[] comboHitCount;

    /**
     * Reload time in ticks for ammo regeneration after depletion.
     * Sourced from GridData weapon layout offset 126 (ReloadTime).
     * 0 = no auto-reload (melee / manual only).
     */
    public final int reloadTimeTicks;

    /** Source 60Hz accumulator when profiled, otherwise the legacy fixture's 20TPS clock. */
    private float reloadProgress;
    private SourceWeaponReload.Definition sourceReload;
    private MagazineRecharge.Policy reloadPolicy;
    private WeaponDocument contentSpecification;

    // -------------------------------------------------------------------------
    // Animation mapping
    // -------------------------------------------------------------------------

    /**
     * Maps canonical state tokens to 4-character original animation IDs.
     *
     * <p>Example for a beam-saber melee slot:
     * <pre>
     *   "stay1" → "0100"   (atk01_stay1)
     *   "stay2" → "0101"   (atk01_stay2)
     *   "stay3" → "0102"   (atk01_stay3)
     *   "dash01" → "0110"  (atk01_dash01)
     * </pre>
     *
     * Key tokens follow the pattern used in the original's OBS animation name table
     * (CUnitAttackFSM+0x0248).
     */
    private final Map<String, String> animations;

    /** Source ANI duration converted from 30 fps into inclusive 20 TPS ticks. */
    private Map<String, Integer> sourceAnimationTicks = Map.of();
    /** Literal inclusive ANI frame count, retained for dynamic skill-rate timing. */
    private Map<String, Integer> sourceAnimationFrames = Map.of();
    /** Literal current-client playback rate used to derive each source action duration. */
    private Map<String, Float> sourceAnimationPlaybackRates = Map.of();
    private Map<String, SourceActionTiming.Profile> sourceActionControls = Map.of();
    private int sourceRushCarrierUnitId = -1;
    private String sourceRushCarrierModel = "";
    /** Literal five-entry 0012 weapon action-name array. This stays distinct
     * from resolved ANI bindings so an empty source action is not confused with
     * a non-empty action whose model binding is still missing. */
    private List<String> sourceAttackActionNames = List.of();
    private Map<String, Integer> sourceReleaseTicks = Map.of();
    /** Literal OBS release-candidate frame, retained for dynamic skill-rate timing. */
    private Map<String, Integer> sourceReleaseFrames = Map.of();
    /** Exact attributed SCP PlaySwordLight/StopSwordLight action timeline. */
    private SourceSwordLightTimeline sourceSwordLightTimeline =
            SourceSwordLightTimeline.NONE;
    /** Exact native millisecond tail after the final attributed SCP ChangeAnim. */
    private int sourceScriptPostSequenceHoldTicks20;
    private SourceScriptAnimationGate sourceScriptAnimationGate=SourceScriptAnimationGate.NONE;

    /** False for an explicitly empty source weapon slot; such a slot cannot attack. */
    private final boolean enabled;

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    public WeaponSlot(
            WeaponType weaponType,
            WeaponRank weaponRank,
            float baseDamage,
            float range,
            int ammoMax,
            int cooldownTicks,
            int comboMax,
            Map<String, String> animations) {
        this(weaponType, weaponRank, baseDamage, range, ammoMax, cooldownTicks,
                comboMax, animations, null, null, null, 0, WeaponHitType.UNKNOWN,
                WeaponDeliveryKind.UNRESOLVED, SpecialAttackFamily.NONE, -1,
                WeaponSourceProfile.UNRESOLVED, true);
    }

    public WeaponSlot(
            WeaponType weaponType,
            WeaponRank weaponRank,
            float baseDamage,
            float range,
            int ammoMax,
            int cooldownTicks,
            int comboMax,
            Map<String, String> animations,
            WeaponHitType hitType,
            WeaponDeliveryKind deliveryKind) {
        this(weaponType, weaponRank, baseDamage, range, ammoMax, cooldownTicks,
                comboMax, animations, null, null, null, 0, hitType, deliveryKind,
                SpecialAttackFamily.fromDeliveryKind(deliveryKind), -1,
                WeaponSourceProfile.UNRESOLVED, true);
    }

    public WeaponSlot(
            WeaponType weaponType,
            WeaponRank weaponRank,
            float baseDamage,
            float range,
            int ammoMax,
            int cooldownTicks,
            int comboMax,
            Map<String, String> animations,
            WeaponHitType hitType,
            WeaponDeliveryKind deliveryKind,
            SpecialAttackFamily specialAttackFamily) {
        this(weaponType, weaponRank, baseDamage, range, ammoMax, cooldownTicks,
                comboMax, animations, null, null, null, 0, hitType, deliveryKind,
                specialAttackFamily, -1, WeaponSourceProfile.UNRESOLVED, true);
    }

    public WeaponSlot(
            WeaponType weaponType,
            WeaponRank weaponRank,
            float baseDamage,
            float range,
            int ammoMax,
            int cooldownTicks,
            int comboMax,
            Map<String, String> animations,
            WeaponHitType hitType,
            WeaponDeliveryKind deliveryKind,
            SpecialAttackFamily specialAttackFamily,
            int sourceWeaponId,
            WeaponSourceProfile sourceProfile) {
        this(weaponType, weaponRank, baseDamage, range, ammoMax, cooldownTicks,
                comboMax, animations, hitType, deliveryKind, specialAttackFamily,
                sourceWeaponId, sourceProfile, 0);
    }

    public WeaponSlot(
            WeaponType weaponType,
            WeaponRank weaponRank,
            float baseDamage,
            float range,
            int ammoMax,
            int cooldownTicks,
            int comboMax,
            Map<String, String> animations,
            WeaponHitType hitType,
            WeaponDeliveryKind deliveryKind,
            SpecialAttackFamily specialAttackFamily,
            int sourceWeaponId,
            WeaponSourceProfile sourceProfile,
            int reloadTimeTicks) {
        this(weaponType, weaponRank, baseDamage, range, ammoMax, cooldownTicks,
                comboMax, animations, null, null, null, reloadTimeTicks, hitType, deliveryKind,
                specialAttackFamily, sourceWeaponId, sourceProfile, true);
    }

    /**
     * Full constructor with explicit per-combo damage, range, hit count, and reload time.
     *
     * @param comboDamage   per-combo-hit damage array (up to 3 entries); {@code null} defaults to baseDamage
     * @param comboRange    per-combo-hit range array (up to 3 entries); {@code null} defaults to range
     * @param comboHitCount per-combo-hit hit count array (up to 3 entries); {@code null} defaults to 1
     * @param reloadTimeTicks reload time in ticks after ammo depletion (0 = no auto-reload)
     */
    public WeaponSlot(
            WeaponType weaponType,
            WeaponRank weaponRank,
            float baseDamage,
            float range,
            int ammoMax,
            int cooldownTicks,
            int comboMax,
            Map<String, String> animations,
            float[] comboDamage,
            float[] comboRange,
            int[] comboHitCount,
            int reloadTimeTicks) {
        this(weaponType, weaponRank, baseDamage, range, ammoMax, cooldownTicks,
                comboMax, animations, comboDamage, comboRange, comboHitCount,
                reloadTimeTicks, WeaponHitType.UNKNOWN, WeaponDeliveryKind.UNRESOLVED,
                SpecialAttackFamily.NONE, -1, WeaponSourceProfile.UNRESOLVED, true);
    }

    private WeaponSlot(
            WeaponType weaponType,
            WeaponRank weaponRank,
            float baseDamage,
            float range,
            int ammoMax,
            int cooldownTicks,
            int comboMax,
            Map<String, String> animations,
            float[] comboDamage,
            float[] comboRange,
            int[] comboHitCount,
            int reloadTimeTicks,
            WeaponHitType hitType,
            WeaponDeliveryKind deliveryKind,
            SpecialAttackFamily specialAttackFamily,
            int sourceWeaponId,
            WeaponSourceProfile sourceProfile,
            boolean enabled) {
        this.weaponType    = weaponType;
        this.weaponRank    = weaponRank;
        this.hitType       = hitType != null ? hitType : WeaponHitType.UNKNOWN;
        this.deliveryKind  = deliveryKind != null ? deliveryKind : WeaponDeliveryKind.UNRESOLVED;
        this.specialAttackFamily = specialAttackFamily != null
                ? specialAttackFamily
                : SpecialAttackFamily.fromDeliveryKind(this.deliveryKind);
        this.sourceWeaponId = sourceWeaponId;
        this.sourceProfile = sourceProfile != null ? sourceProfile : WeaponSourceProfile.UNRESOLVED;
        this.baseDamage    = baseDamage;
        this.range         = range;
        this.ammoMax       = ammoMax;
        this.ammoCurrent   = ammoMax;
        this.cooldownTicks = cooldownTicks;
        // The source action array has five entries. Per-hit numeric helper tables
        // still expose three rows and intentionally clamp later entries below.
        this.comboMax      = Math.max(1, Math.min(comboMax, 5));
        this.animations    = Collections.unmodifiableMap(new HashMap<>(animations));
        this.enabled       = enabled;
        // Optional Minecraft per-combo base damage; source additions are dynamic.
        this.comboDamage   = new float[3];
        if (comboDamage != null && comboDamage.length > 0) {
            int copyLen = Math.min(comboDamage.length, 3);
            System.arraycopy(comboDamage, 0, this.comboDamage, 0, copyLen);
            // Fill remaining entries with the last provided value
            for (int i = copyLen; i < 3; i++) {
                this.comboDamage[i] = comboDamage[copyLen - 1];
            }
        } else {
            Arrays.fill(this.comboDamage, baseDamage);
        }
        // Optional Minecraft per-combo base range; source additions are dynamic.
        this.comboRange = new float[3];
        if (comboRange != null && comboRange.length > 0) {
            int copyLen = Math.min(comboRange.length, 3);
            System.arraycopy(comboRange, 0, this.comboRange, 0, copyLen);
            for (int i = copyLen; i < 3; i++) {
                this.comboRange[i] = comboRange[copyLen - 1];
            }
        } else {
            Arrays.fill(this.comboRange, range);
        }
        // Minecraft collision target cap; not a source CUnit field.
        this.comboHitCount = new int[3];
        if (comboHitCount != null && comboHitCount.length > 0) {
            int copyLen = Math.min(comboHitCount.length, 3);
            System.arraycopy(comboHitCount, 0, this.comboHitCount, 0, copyLen);
            for (int i = copyLen; i < 3; i++) {
                this.comboHitCount[i] = comboHitCount[copyLen - 1];
            }
        } else {
            Arrays.fill(this.comboHitCount, 1);
        }
        this.reloadTimeTicks = reloadTimeTicks;
        this.reloadProgress = 0.0f;
        this.reloadPolicy = reloadTimeTicks <= 0 ? MagazineRecharge.Policy.none()
                : new MagazineRecharge.Policy(MagazineRecharge.Mode.PER_ROUND,reloadTimeTicks,1,
                        MagazineRecharge.Overflow.CARRY,MagazineRecharge.Full.CLEAR);
    }

    /** Compile common externally authored inputs into the existing slot implementation.
     * Behavior is an explicit host binding, NOT inferred from content names. Called
     * before installation; it cannot mutate an active slot or create a second owner. */
    public static WeaponSlot fromContent(WeaponDocument document, WeaponSlot behavior) {
        java.util.Objects.requireNonNull(document);java.util.Objects.requireNonNull(behavior);
        if (!behavior.enabled || document.secondsPerStep() != .05 || document.chainLength() > 5)
            throw new IllegalArgumentException("unsupported host weapon binding/time quantum/chain length");
        for(int i=0;i<3;i++)if(behavior.comboDamage[i]!=behavior.baseDamage || behavior.comboRange[i]!=behavior.range || behavior.comboHitCount[i]!=1)
            throw new IllegalArgumentException("per-chain numeric overrides require an explicit content contract");
        var policy = WeaponDocuments.recovery(document);
        double thresholdSteps = Math.ceil((double)policy.threshold()/policy.updatesPerAdvance());
        if(thresholdSteps>Integer.MAX_VALUE)throw new IllegalArgumentException("host recovery threshold overflow");
        var slot = new WeaponSlot(behavior.weaponType,behavior.weaponRank,document.damage(),document.reachBlocks(),
                document.capacity(),document.cooldownSteps(),document.chainLength(),behavior.animations,
                behavior.hitType,behavior.deliveryKind,behavior.specialAttackFamily,behavior.sourceWeaponId,
                behavior.sourceProfile,(int)thresholdSteps);
        slot.sourceAnimationTicks=behavior.sourceAnimationTicks;slot.sourceAnimationFrames=behavior.sourceAnimationFrames;
        slot.sourceAnimationPlaybackRates=behavior.sourceAnimationPlaybackRates;slot.sourceActionControls=behavior.sourceActionControls;
        slot.sourceRushCarrierUnitId=behavior.sourceRushCarrierUnitId;slot.sourceRushCarrierModel=behavior.sourceRushCarrierModel;
        slot.sourceAttackActionNames=behavior.sourceAttackActionNames;slot.sourceReleaseTicks=behavior.sourceReleaseTicks;
        slot.sourceReleaseFrames=behavior.sourceReleaseFrames;slot.sourceSwordLightTimeline=behavior.sourceSwordLightTimeline;
        slot.sourceScriptPostSequenceHoldTicks20=behavior.sourceScriptPostSequenceHoldTicks20;slot.sourceScriptAnimationGate=behavior.sourceScriptAnimationGate;
        slot.sourceReload=policy.equals(behavior.reloadPolicy)?behavior.sourceReload:null;
        slot.reloadPolicy=policy;slot.contentSpecification=document;
        return slot;
    }
    public WeaponDocument contentSpecification() { return contentSpecification; }

    /** Explicit empty slot used when a source form has a zero weapon reference. */
    public static WeaponSlot disabled() {
        return new WeaponSlot(WeaponType.MELEE, WeaponRank.C, 0.0f, 0.0f,
                0, 1, 1, Map.of(), null, null, null, 0, WeaponHitType.UNKNOWN,
                WeaponDeliveryKind.UNRESOLVED, SpecialAttackFamily.NONE, -1,
                WeaponSourceProfile.UNRESOLVED, false);
    }

    // -------------------------------------------------------------------------
    // Ammo helpers
    // -------------------------------------------------------------------------

    /** The slot's own state when its weapon record is swapped (0x6B5B70 replaces
     * the record, not the slot): the ammo count and the reload progress. */
    public void adoptSlotState(WeaponSlot from) {
        ammoCurrent = from.ammoCurrent;
        reloadProgress = from.reloadProgress;
    }

    public int getAmmoCurrent() {
        return ammoCurrent;
    }

    public int getAmmoMax() {
        return ammoMax <= 0 ? 0 : Math.max(1, ammoMax + bonusAmmoCapacity);
    }

    public int getBaseAmmoMax() {
        return ammoMax;
    }

    /** Apply or remove dynamic capacity bonus while preserving expended rounds and active empty reload. */
    public boolean applyDynamicBonusAmmo(int nextBonus) {
        int clamped = Math.max(0, nextBonus);
        if (ammoMax <= 0 || clamped == bonusAmmoCapacity) {
            return false;
        }
        int oldMax = getAmmoMax();
        bonusAmmoCapacity = clamped;
        int newMax = getAmmoMax();
        if (reloadPolicy.mode() == MagazineRecharge.Mode.EMPTY_MAGAZINE && ammoCurrent == 0 && reloadProgress > 0.0f) {
            return true;
        }
        int expended = Math.max(0, oldMax - ammoCurrent);
        ammoCurrent = Math.max(0, Math.min(newMax, newMax - expended));
        return true;
    }

    /** A native special uses the player SP gate at 68D190/4C3820. */
    public boolean usesSourceSpecialPoints() {
        return getSourceProfile().attackStyleRaw() == 2
                && getSpecialAttackFamily() != SpecialAttackFamily.NONE;
    }

    /** Whether this enabled slot can pass ordinary magazine admission. */
    public boolean hasAmmo() {
        return enabled && (usesSourceSpecialPoints() || getAmmoMax() == 0 || ammoCurrent > 0);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public WeaponSlot withSourceAnimationTicks(Map<String, Integer> ticksByToken) {
        this.sourceAnimationTicks = ticksByToken == null
                ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(ticksByToken));
        return this;
    }

    public int getSourceAnimationTicks(String token) {
        if (token == null) return 0;
        return Math.max(0, sourceAnimationTicks.getOrDefault(token, 0));
    }

    public Map<String, Integer> getSourceAnimationTicks() {
        return sourceAnimationTicks;
    }

    public WeaponSlot withSourceAnimationFrames(Map<String, Integer> framesByToken) {
        this.sourceAnimationFrames = framesByToken == null
                ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(framesByToken));
        return this;
    }

    public int getSourceAnimationFrames(String token) {
        if (token == null) return 0;
        return Math.max(0, sourceAnimationFrames.getOrDefault(token, 0));
    }

    public Map<String, Integer> getSourceAnimationFrames() {
        return sourceAnimationFrames;
    }

    public WeaponSlot withSourceAnimationPlaybackRates(Map<String, Float> ratesByToken) {
        if (ratesByToken == null || ratesByToken.isEmpty()) {
            this.sourceAnimationPlaybackRates = Map.of();
            return this;
        }
        Map<String, Float> validated = new HashMap<>();
        for (Map.Entry<String, Float> entry : ratesByToken.entrySet()) {
            Float value = entry.getValue();
            if (entry.getKey() != null && value != null
                    && Float.isFinite(value) && value > 0.0f) {
                validated.put(entry.getKey(), value);
            }
        }
        this.sourceAnimationPlaybackRates = Collections.unmodifiableMap(validated);
        return this;
    }

    public float getSourceAnimationPlaybackRate(String token) {
        if (token == null) return 1.0f;
        return sourceAnimationPlaybackRates.getOrDefault(token, 1.0f);
    }

    public Map<String, Float> getSourceAnimationPlaybackRates() {
        return sourceAnimationPlaybackRates;
    }
    public WeaponSlot withSourceActionControls(Map<String, SourceActionTiming.Profile> profiles) {
        sourceActionControls = profiles == null ? Map.of() : Map.copyOf(profiles);
        return this;
    }
    public SourceActionTiming.Plan getSourceActionTiming(String token, float initialRate) {
        return SourceActionTiming.resolve(sourceActionControls.get(token), getSourceAnimationFrames(token), initialRate,
                supportsSingleActionDelay(token));
    }
    /** Render samples of the existing admitted single-action server plan.
     * This does not authorize rebuilding a complete native two-slot model. */
    public SourceActionTiming.Plan getSourceSingleActionDrawTiming(String token, float initialRate) {
        if (token == null) return null;
        var profile = sourceActionControls.get(token);
        if (profile == null) return null;
        // 697DC0 selects melee actions with command2 independently of the
        // ranged movingShot byte. Most actual melee rows have movingShot1.
        // Only consume an already supported server clock; this does not grant
        // a new STOPDELAY or complete native two-slot ownership contract.
        boolean meleeClock = weaponType.isMelee() && token.matches("stay[1-5]") && profile.supportedClock();
        if (!meleeClock && !supportsSingleActionDelay(token)) return null;
        return profile.hasStopDelays() ? getSourceActionTiming(token, initialRate)
                : SourceActionTiming.resolveSampled(profile, getSourceAnimationFrames(token), initialRate);
    }
    /** The MC ordinary one-shot lane retains one selected action cache.
     * 697DC0 loads ordinary melee with C571F0 command2, independently of the
     * ranged movingShot byte. Its selected cache receives C59700 STOPDELAY
     * expiry just like the other admitted ordinary clocks. This does not admit
     * Lua/special or an unrelated surviving lower/overlay slot. */
    public boolean supportsSingleActionDelay(String token) {
        if (token == null) return false;
        if (weaponType.isMelee() && deliveryKind == WeaponDeliveryKind.MELEE
                && sourceProfile.rangedScriptFunction().isBlank()
                && token.matches("stay[1-5]")) return true;
        return sourceProfile.movingShot()==0 && sourceProfile.rangedScriptFunction().isBlank()
                && ("range_fire".equals(token)||"snipe_fire".equals(token)||token.matches("stay[1-5]"));
    }
    /** A command number carries no raw-slot/cache ownership. Kept only so old
     * integrations fail closed instead of reintroducing command2==full. */
    @Deprecated
    public boolean supportsSelectedActionDelay(String token,int sourceCommandType) {
        return false;
    }
    public boolean supportsSourceActionClock(String token) {
        var profile=sourceActionControls.get(token);
        return profile!=null && (profile.supportedClock()||supportsSingleActionDelay(token));
    }
    public SourceActionTiming.Profile getSourceActionControl(String token) { return sourceActionControls.get(token); }
    public WeaponSlot withSourceAttackActionNames(List<String> actionNames) {
        sourceAttackActionNames = actionNames == null ? List.of() : List.copyOf(actionNames);
        return this;
    }
    public String getSourceAttackActionName(String token) {
        if (token == null || !token.matches("stay[1-5]")) return null;
        int index = token.charAt(token.length() - 1) - '1';
        return index < sourceAttackActionNames.size()
                ? sourceAttackActionNames.get(index) : null;
    }
    public boolean isLiteralBlankMeleeAction(String token) {
        String sourceName = getSourceAttackActionName(token);
        return sourceName != null && sourceName.isBlank();
    }
    /** Carry the owning unit/model identity, without replacing its loadout or stats. */
    public WeaponSlot withSourceRushIdentity(int unitId, String model) {
        sourceRushCarrierUnitId = unitId;
        sourceRushCarrierModel = model == null ? "" : model;
        return this;
    }
    public boolean hasAttributedSourceRushMotion() {
        if (deliveryKind != WeaponDeliveryKind.SPECIAL_RUSH
                || sourceProfile.attackStyleRaw() != 2 || sourceProfile.rangeTypeRaw() != 8
                || !RushRuntime.hasAuthenticatedClientMotion(sourceRushCarrierUnitId, sourceWeaponId)) return false;
        for (String token : List.of("sp_rush", "sp_rush_combo")) {
            var control = sourceActionControls.get(token);
            if (control == null || !sourceRushCarrierModel.equals(control.model())
                    || !RushRuntime.hasAuthenticatedActionCarrier(sourceRushCarrierUnitId, sourceWeaponId, token, control)
                    || !control.animation().equals(animations.get(token))
                    || !control.equals(SourceActionControlRegistry.get(
                            control.model(), control.action(), control.animation()))
                    || getSourceAnimationFrames(token) != SourceActionControlRegistry.inclusiveAnimationFrames(control.animation()))
                return false;
        }
        return true;
    }
    public SourceActionTiming.Plan getSourceRushActionTiming(String token,float initialRate) {
        if(!hasAttributedSourceRushMotion() || !("sp_rush".equals(token)||"sp_rush_combo".equals(token)))return null;
        return SourceActionTiming.resolveSampled(sourceActionControls.get(token),getSourceAnimationFrames(token),initialRate);
    }
    public SourceActionTiming.Plan getSourceRangedPreparationTiming(String token,float initialRate){
        if(getDeliveryKind()!=WeaponDeliveryKind.SPECIAL_RANGED||!"sp_ranged_combo".equals(token))return null;
        return SourceActionTiming.resolveSampled(sourceActionControls.get(token),getSourceAnimationFrames(token),initialRate);
    }

    /**
     * Returns an attributed SCP {@code ChangeAnim} sequence rooted at
     * {@code baseToken}.
     *
     * <p>When the literal weapon action is also present in the model, the
     * generator must preserve it as the ordinary base token while the script's
     * stronger runtime override is emitted as {@code _script1}.  Other units
     * already bind the first script action directly to the base token and start
     * their continuation at {@code _script2}.  Both layouts are source-authored;
     * an explicit {@code _script1} therefore takes precedence over the base
     * token instead of being skipped.</p>
     */
    public List<String> getSourceScriptAnimationTokens(String baseToken) {
        if (baseToken == null || !animations.containsKey(baseToken)) {
            return List.of();
        }
        ArrayList<String> result = new ArrayList<>();
        String explicitFirst = baseToken + "_script1";
        int continuationIndex;
        if (animations.containsKey(explicitFirst)) {
            result.add(explicitFirst);
            continuationIndex = 2;
        } else if (animations.containsKey(baseToken + "_script2")) {
            result.add(baseToken);
            continuationIndex = 2;
        } else {
            return List.of();
        }
        for (int index = continuationIndex; index <= 32; index++) {
            String token = baseToken + "_script" + index;
            if (!animations.containsKey(token)) break;
            result.add(token);
        }
        return Collections.unmodifiableList(result);
    }

    public WeaponSlot withSourceReleaseTicks(Map<String, Integer> ticksByToken) {
        this.sourceReleaseTicks = ticksByToken == null
                ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(ticksByToken));
        return this;
    }

    public int getSourceReleaseTicks(String token) {
        if (token == null) return 0;
        return Math.max(0, sourceReleaseTicks.getOrDefault(token, 0));
    }

    public Map<String, Integer> getSourceReleaseTicks() {
        return sourceReleaseTicks;
    }

    public WeaponSlot withSourceReleaseFrames(Map<String, Integer> framesByToken) {
        this.sourceReleaseFrames = framesByToken == null
                ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(framesByToken));
        return this;
    }

    public int getSourceReleaseFrame(String token) {
        if (token == null) return -1;
        return sourceReleaseFrames.getOrDefault(token, -1);
    }

    public Map<String, Integer> getSourceReleaseFrames() {
        return sourceReleaseFrames;
    }

    public WeaponSlot withSourceSwordLightTimeline(
            SourceSwordLightTimeline timeline) {
        this.sourceSwordLightTimeline = timeline != null
                ? timeline : SourceSwordLightTimeline.NONE;
        return this;
    }

    public SourceSwordLightTimeline getSourceSwordLightTimeline() {
        return sourceSwordLightTimeline;
    }

    public WeaponSlot withSourceScriptPostSequenceHoldTicks20(int ticks) {
        this.sourceScriptPostSequenceHoldTicks20 = Math.max(0, ticks);
        return this;
    }

    public int getSourceScriptPostSequenceHoldTicks20() {
        return sourceScriptPostSequenceHoldTicks20;
    }
    public WeaponSlot withSourceScriptAnimationGate(SourceScriptAnimationGate gate){
        sourceScriptAnimationGate=gate==null?SourceScriptAnimationGate.NONE:gate;
        return this;
    }
    /**
     * A declared special melee whose preparation action the model lacks. Its init 6C0A50 plays
     * the runtime weapon's stay action (+0x265) through 0xC571F0, and 0xBF2980 returns handle 0 for
     * a name missing from the model's action map (live handles count from 1).
     */
    public boolean isSourceSpecialMeleePreparationMissing(){
        return sourceScriptAnimationGate.declared()
                &&sourceScriptAnimationGate.actions().getFirst().token().startsWith("sp_melee")
                &&!SourceCinematicTimeline.hasPreparation(sourceScriptAnimationGate,animations,sourceAnimationFrames);
    }
    /** The profile the executed cinematic timeline uses for this token, including an exact
     * empty-control carrier action. */
    public SourceActionTiming.Profile getSourceCinematicActionProfile(String token){
        return SourceCinematicTimeline.selectedActionProfile(sourceScriptAnimationGate,animations,sourceActionControls,token);
    }
    public SourceCinematicTimeline getSourceCinematicTimeline(int initialRemainingTicks){
        return SourceCinematicTimeline.resolveMinecraftSelectedActionUpdates(
                sourceScriptAnimationGate,animations,sourceAnimationFrames,
                sourceAnimationPlaybackRates,sourceActionControls,
                initialRemainingTicks);
    }

    public WeaponHitType getHitType() {
        return hitType;
    }

    public WeaponDeliveryKind getDeliveryKind() {
        return deliveryKind;
    }

    public SpecialAttackFamily getSpecialAttackFamily() {
        return specialAttackFamily;
    }

    public int getSourceWeaponId() {
        return sourceWeaponId;
    }

    public WeaponSourceProfile getSourceProfile() {
        return sourceProfile;
    }

    /**
     * Consume one round.
     *
     * @throws IllegalStateException if the slot is out of ammo
     */
    public void consumeAmmo() {
        int effectiveMax = getAmmoMax();
        if (effectiveMax == 0) return; // infinite
        if (ammoCurrent <= 0) {
            throw new IllegalStateException("WeaponSlot.consumeAmmo called with 0 ammo");
        }
        ammoCurrent--;
    }
    /** An already-admitted native burst decrements at each message and clamps,
     * unlike the strict legacy request-time guard above. */
    public void consumeSourceMessageAmmo(int message, boolean inhibited) {
        int effectiveMax = getAmmoMax();
        if (effectiveMax == 0) return; // Explicit MC infinite-pool adapter (melee/debug).
        ammoCurrent = SourceAmmoConsumption.afterMessage(ammoCurrent, effectiveMax, message, inhibited);
    }

    /** Restore ammo to full. */
    public void reloadAmmo() {
        ammoCurrent = getAmmoMax();
    }

    /** Feature 26/27/28 sets current ammo to max and clears the reload accumulator. */
    public void refillFromSourceCombatItem() {
        ammoCurrent = getAmmoMax();
        reloadProgress = 0.0f;
    }

    /** Restore a specific number of rounds (clamped to effective ammoMax). */
    public void reloadAmmo(int amount) {
        ammoCurrent = Math.min(getAmmoMax(), ammoCurrent + amount);
    }

    // -------------------------------------------------------------------------
    // Combo damage helpers
    // -------------------------------------------------------------------------

    /**
     * Returns the per-combo damage value for the given combo index.
     * Generated source slots return the weapon base here; active skill additions
     * are applied by the owning runtime bridge.
     *
     * @param comboIndex combo hit index (0-2)
     * @return damage value for that combo hit
     */
    public float getDamageForCombo(int comboIndex) {
        return comboDamage[Math.max(0, Math.min(comboIndex, comboDamage.length - 1))];
    }

    /**
     * Returns a defensive copy of the full per-combo damage array.
     */
    public float[] getComboDamage() {
        return Arrays.copyOf(comboDamage, comboDamage.length);
    }

    /**
     * Returns the per-combo range value for the given combo index.
     * Generated source slots use the weapon-family base; active int16 range
     * additions are applied by the owning runtime bridge.
     *
     * @param comboIndex combo hit index (0-2)
     * @return range value for that combo hit
     */
    public float getRangeForCombo(int comboIndex) {
        return comboRange[Math.max(0, Math.min(comboIndex, comboRange.length - 1))];
    }

    /**
     * Returns the provisional Minecraft collision-target cap.
     *
     * @param comboIndex combo hit index (0-2)
     * @return number of hits for that combo step
     */
    public int getHitCountForCombo(int comboIndex) {
        return comboHitCount[Math.max(0, Math.min(comboIndex, comboHitCount.length - 1))];
    }

    // -------------------------------------------------------------------------
    // Reload helpers
    // -------------------------------------------------------------------------

    public WeaponSlot withSourceReloadDefinition(SourceWeaponReload.Definition definition) {
        if (definition == null || reloadTimeTicks != (definition.thresholdRaw() + 2) / 3)
            throw new IllegalArgumentException("source reload threshold and generated slot disagree");
        if (sourceReload != null || contentSpecification != null || reloadProgress != 0)
            throw new IllegalStateException("bind reload policy only during slot construction");
        sourceReload = definition;
        reloadPolicy = definition.policy();
        return this;
    }

    public SourceWeaponReload.Definition getSourceReloadDefinition() {
        return sourceReload;
    }

    /**
     * Call once per server tick for each normal slot in both banks. Source slots
     * execute three 60Hz policy steps; unprofiled JVM fixtures retain a 20TPS clock.
     */
    public void tickReload() {
        tickReload(1.0f);
    }
    /** Feature3 true branch at 6B6807/6B680E and 6B6CCC/6B6CD3. */
    public void clearFromSourceReloadInhibition() {
        ammoCurrent = 0;
        reloadProgress = 0.0f;
    }

    /**
     * Tick with the source reload/charge increment multiplier. Feature-1 manual
     * sniping uses 1.2 while the ordinary scoped paper-unit branch uses 1.1.
     */
    public void tickReload(float incrementMultiplier) {
        if (reloadPolicy.mode() == MagazineRecharge.Mode.NONE) return;
        int effectiveMax = getAmmoMax();
        // Preserve the old unprofiled API's early-return and HUD accumulator
        // semantics. Declared KEEP policies validate even a full magazine.
        if (reloadPolicy.full() == MagazineRecharge.Full.CLEAR && effectiveMax == 0) return;
        if (reloadPolicy.full() == MagazineRecharge.Full.CLEAR && ammoCurrent >= effectiveMax) {
            reloadProgress = 0.0f;
            return;
        }
        var state = MagazineRecharge.advance(reloadPolicy,ammoCurrent,effectiveMax,reloadProgress,incrementMultiplier);
        ammoCurrent = state.ammo();reloadProgress = state.accumulator();
    }

    /** The threshold this slot reloads against: the weapon's {@code +0x7E} for a source slot. */
    public float reloadThreshold() {
        return reloadPolicy.threshold();
    }

    /**
     * Source update {@code update} (0-based) of {@link #tickReload(float)}, against
     * {@code threshold}. Running updates 0..N-1 with the slot's own threshold equals
     * one {@code tickReload}: each policy step reads only this slot's state, and a
     * step past a full or held magazine changes nothing.
     */
    void advanceSourceReloadUpdate(int update, float increment, float threshold) {
        if (reloadPolicy.mode() == MagazineRecharge.Mode.NONE || update >= reloadPolicy.updatesPerAdvance()) return;
        int effectiveMax = getAmmoMax();
        if (reloadPolicy.full() == MagazineRecharge.Full.CLEAR && effectiveMax == 0) return;
        if (reloadPolicy.full() == MagazineRecharge.Full.CLEAR && ammoCurrent >= effectiveMax) {
            reloadProgress = 0.0f;
            return;
        }
        if (reloadPolicy.overflow() != MagazineRecharge.Overflow.DISCARD) threshold = reloadPolicy.threshold();
        var single = new MagazineRecharge.Policy(reloadPolicy.mode(), threshold, 1,
                reloadPolicy.overflow(), reloadPolicy.full());
        var state = MagazineRecharge.advance(single,ammoCurrent,effectiveMax,reloadProgress,increment);
        ammoCurrent = state.ammo();reloadProgress = state.accumulator();
    }

    /** 0x667218..0x66724F: the tag carry's count and accumulator, written as the original writes them. */
    boolean restoreTagCarry(int ammo, float sourceAccumulator) {
        if (ammo < 0 || ammo > getAmmoMax() || !Float.isFinite(sourceAccumulator) || sourceAccumulator < 0) return false;
        ammoCurrent = ammo;
        reloadProgress = sourceAccumulator;
        return true;
    }

    public float getReloadProgress() {
        // Preserve the existing HUD/NBT contract in equivalent Minecraft ticks.
        return reloadProgress / reloadPolicy.updatesPerAdvance();
    }

    /** 0xAAECDB/0xAAF0CD render the native accumulator along with the loaded rounds. */
    public float getAmmoHudFraction() {
        int effectiveMax = getAmmoMax();
        if (effectiveMax == 0) return 1.0f;
        float threshold = reloadPolicy.threshold();
        float charging = threshold > 0.0f ? (int) reloadProgress / threshold : 0.0f;
        if (reloadPolicy.mode() == MagazineRecharge.Mode.EMPTY_MAGAZINE && ammoCurrent == 0)
            return Math.clamp(charging, 0.0f, 1.0f);
        return Math.clamp((ammoCurrent + charging) / effectiveMax, 0.0f, 1.0f);
    }
    /** Validated by SourceWeaponBank.restore; never restores an action/input queue. */
    void restoreCapacityState(int ammo, float progress) {
        ammoCurrent = ammo;
        reloadProgress = progress * reloadPolicy.updatesPerAdvance();
    }
    /** 0x006BB150 on a populated slot: ammo to this record's maximum, the bank position's reload
     * accumulator left as it was (taken over from the slot that held this position). */
    void refillKeepingAccumulator(WeaponSlot position) {
        ammoCurrent = getAmmoMax();
        reloadProgress = position.reloadProgress;
    }

    // -------------------------------------------------------------------------
    // Animation helpers
    // -------------------------------------------------------------------------

    /**
     * Look up an animation ID for the given state token.
     *
     * @param stateToken e.g. {@code "stay1"}, {@code "dash01"}
     * @return 4-character animation ID, or {@code null} if not mapped
     */
    public String getAnimationId(String stateToken) {
        return animations.get(stateToken);
    }

    /** Returns an unmodifiable view of the full animation map. */
    public Map<String, String> getAnimations() {
        return animations;
    }

    // -------------------------------------------------------------------------
    // Object
    // -------------------------------------------------------------------------

    @Override
    public String toString() {
        return "WeaponSlot{" + weaponType + "/" + weaponRank
                + " hit=" + hitType
                + " delivery=" + deliveryKind
                + " enabled=" + enabled
                + " dmg=" + baseDamage
                + " rng=" + range
                + " ammo=" + ammoCurrent + "/" + ammoMax
                + " combo=" + comboMax + "}";
    }
}
