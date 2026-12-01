package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.combat.WeaponRank;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.combat.SpecialAttackFamily;
import dev.capsulearena.combat.SourceGuardProfile;
import dev.capsulearena.combat.SourceSwordLightTimeline;
import dev.capsulearena.combat.SourceAttackSkillModifier;
import dev.capsulearena.combat.SourceUnitSkillModifier;
import dev.capsulearena.combat.ProjectileSubWeaponProfile;
import dev.capsulearena.combat.WeaponSourceProfile;
import dev.capsulearena.combat.WeaponType;
import dev.capsulearena.movement.SourceMovementProfile;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Immutable unit definition loaded from a JSON file in the resource pack.
 * <p>
 * JSON format (e.g., {@code assets/<namespace>/<root>/units/10001.json}):
 * <pre>{@code
 * {
 *   "name": "Unit 10001",
 *   "type": "rock",
 *   "rank": "A",
 *   "model": "0000",
 *   "textures": ["0445"],
 *   "scale": 0.15,
 *   "animations": {
 *     "idle": "0000",
 *     "walk": "0001",
 *     "dash": "0002",
 *     "hover": "0003",
 *     "attack_melee_1": "0100"
 *   },
 *   "stats": {
 *     "hp": 3200,
 *     "attack": 145,
 *     "defense": 105,
 *     "speed": 0.175,
 *     "boost_capacity": 280,
 *     "boost_regen": 15.0
 *   }
 * }
 * }</pre>
 * <p>
 * Asset resolution: model "{@code 0000}" resolves to
 * {@code <namespace>:<root>/models/NNNN.mod}, animations resolve to
 * {@code <namespace>:<root>/animations/XXXX.ani}, textures resolve to
 * {@code <namespace>:textures/<root>/XXXX.png}.
 */
public final class UnitDefinition {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String MODID = ContentIdentity.namespace();

    // --- Identity ---
    private final String unitId;
    private final String name;
    private final UnitType type;
    private final UnitRank rank;

    // --- Assets ---
    private final String modelId;
    private final String[] textureIds;
    private final float scale;
    private final Map<AnimationSlot, String> animationMap;
    private final Map<String, String> namedAnimationIds;
    private final Map<String, ResourceLocation> runtimeResources;
    private final Map<String, String> movementRuntime;
    private final Map<Integer, CombatWeapon> combatWeapons;
    private final float combatStaggerThreshold;
    private final SourceGuardProfile guardProfile;
    private final int stunScaleClassRaw;
    /** Literal 0011.gdt uint16 +0x23D sight/lock acquisition distance. */
    private final int sourceSightRaw;
    private final List<Integer> sourceSkillRefs;
    private final List<SourceUnitSkillModifier> sourceUnitSkillModifiers;
    private final List<SourceAttackSkillModifier> sourceAttackSkillModifiers;
    private final Transformation transformation;
    private final ServerRushProfile serverRushProfile;
    private final Map<String, ResourceLocation> effectResources;
    private final Map<String, ResourceLocation> soundEvents;
    /** Source unit-grid attachment nodes controlled by PlaySwordLight/StopSwordLight. */
    private final List<String> sourceSwordLightNodes;
    /** Exact Global_Script CEffect attachments on primary-melee weapon nodes. */
    private final Set<String> sourceGlobalWeaponLightNodes;
    /** Literal 0011.gdt / original client CSwordLight geometry and fade profile. */
    private final SourceSwordLightProfile sourceSwordLightProfile;
    /** Literal 0011.gdt weapon attachment node for source keys 1/2/3/4. */
    private final List<String> sourceWeaponAttachmentNodes;
    /** Model-resolved 0011 nodes or source OBS action-release fallback nodes. */
    private final List<String> runtimeWeaponAttachmentNodes;

    // --- Stats ---
    private final float hp;
    private final int attack;
    private final int defense;
    private final float speed;
    private final float boostCapacity;
    private final float boostRegen;
    private final float boostDrain;
    private final float boostSpeed;
    private final float quickStepSpeed;
    private final SourceMovementProfile sourceMovementProfile;

    private UnitDefinition(String unitId, String name, UnitType type, UnitRank rank,
                           String modelId, String[] textureIds, float scale,
                           Map<AnimationSlot, String> animationMap, Map<String, String> namedAnimationIds,
                            float hp, int attack, int defense, float speed,
                            float boostCapacity, float boostRegen, float boostDrain,
                            float boostSpeed, float quickStepSpeed,
                            SourceMovementProfile sourceMovementProfile,
                            Map<String, ResourceLocation> runtimeResources,
                             Map<String, String> movementRuntime,
                            Map<Integer, CombatWeapon> combatWeapons,
                             float combatStaggerThreshold,
                             SourceGuardProfile guardProfile,
                             int stunScaleClassRaw,
                             int sourceSightRaw,
                             List<Integer> sourceSkillRefs,
                             List<SourceUnitSkillModifier> sourceUnitSkillModifiers,
                             List<SourceAttackSkillModifier> sourceAttackSkillModifiers,
                             Transformation transformation,
                             ServerRushProfile serverRushProfile,
                            Map<String, ResourceLocation> effectResources,
                            Map<String, ResourceLocation> soundEvents,
                            List<String> sourceSwordLightNodes,
                            Set<String> sourceGlobalWeaponLightNodes,
                            SourceSwordLightProfile sourceSwordLightProfile,
                            List<String> sourceWeaponAttachmentNodes,
                            List<String> runtimeWeaponAttachmentNodes) {
        this.unitId = unitId;
        this.name = name;
        this.type = type;
        this.rank = rank;
        this.modelId = modelId;
        this.textureIds = textureIds;
        this.scale = scale;
        this.animationMap = Collections.unmodifiableMap(animationMap);
        this.namedAnimationIds = Map.copyOf(namedAnimationIds);
        this.hp = hp;
        this.attack = attack;
        this.defense = defense;
        this.speed = speed;
        this.boostCapacity = boostCapacity;
        this.boostRegen = boostRegen;
        this.boostDrain = boostDrain;
        this.boostSpeed = boostSpeed;
        this.quickStepSpeed = quickStepSpeed;
        this.sourceMovementProfile = sourceMovementProfile;
        this.runtimeResources = Collections.unmodifiableMap(runtimeResources);
        this.movementRuntime = Collections.unmodifiableMap(movementRuntime);
        this.combatWeapons = Collections.unmodifiableMap(combatWeapons);
        this.combatStaggerThreshold = combatStaggerThreshold;
        this.guardProfile = guardProfile;
        this.stunScaleClassRaw = stunScaleClassRaw;
        this.sourceSightRaw = sourceSightRaw;
        this.sourceSkillRefs = List.copyOf(sourceSkillRefs);
        this.sourceUnitSkillModifiers = List.copyOf(sourceUnitSkillModifiers);
        this.sourceAttackSkillModifiers = List.copyOf(sourceAttackSkillModifiers);
        this.transformation = transformation;
        this.serverRushProfile = serverRushProfile;
        this.effectResources = Collections.unmodifiableMap(effectResources);
        this.soundEvents = Collections.unmodifiableMap(soundEvents);
        this.sourceSwordLightNodes = List.copyOf(sourceSwordLightNodes);
        this.sourceGlobalWeaponLightNodes = Set.copyOf(sourceGlobalWeaponLightNodes);
        this.sourceSwordLightProfile = sourceSwordLightProfile;
        this.sourceWeaponAttachmentNodes = List.copyOf(sourceWeaponAttachmentNodes);
        this.runtimeWeaponAttachmentNodes = List.copyOf(runtimeWeaponAttachmentNodes);

    }

    public static final class CombatWeapon {
        private final WeaponType type;
        private final WeaponRank rank;
        private final float damage;
        private final float range;
        private final int ammo;
        private final int cooldownTicks;
        private final int reloadTimeTicks;
        private final int comboMax;
        private final Map<String, String> animations;
        private final Map<String, Integer> sourceAnimationTicks;
        private final Map<String, Integer> sourceAnimationFrames;
        private final Map<String, Float> sourceAnimationPlaybackRates;
        private final Map<String, dev.capsulearena.combat.SourceActionTiming.Profile> sourceActionControls;
        private final Map<String, Integer> sourceReleaseTicks;
        private final Map<String, Integer> sourceReleaseFrames;
        /** Tokens whose literal carrier action contains a source SOUND event. */
        private final List<String> sourceObsSoundTokens;
        private final Map<String,String> sourceObsActions;
        private final List<String> sourceAttackActionNames;
        private final Map<String,String> sourceAnimationCarrierModels;
        private final SourceSwordLightTimeline sourceSwordLightTimeline;
        private final int sourceScriptPostSequenceHoldTicks20;
        private final dev.capsulearena.combat.SourceScriptAnimationGate sourceScriptAnimationGate;
        private final int sourceWeaponId;
        private final String sourceDispatchStatus;
        private final String sourceDamageAdapter;
        private final WeaponHitType hitType;
        private final int sourceHitTypeRaw;
        private final WeaponDeliveryKind deliveryKind;
        private final SpecialAttackFamily specialAttackFamily;
        private final WeaponSourceProfile sourceProfile;
        private final String sourceDeliveryRefinementStatus;
        private final boolean sourceSniperScopeDeclared;

        private CombatWeapon(WeaponType type, WeaponRank rank, float damage, float range,
                             int ammo, int cooldownTicks, int reloadTimeTicks, int comboMax,
                             Map<String, String> animations,
                             Map<String, Integer> sourceAnimationTicks,
                             Map<String, Integer> sourceAnimationFrames,
                             Map<String, Float> sourceAnimationPlaybackRates,
                             Map<String, dev.capsulearena.combat.SourceActionTiming.Profile> sourceActionControls,
                             Map<String, Integer> sourceReleaseTicks,
                             Map<String, Integer> sourceReleaseFrames,
                             List<String> sourceObsSoundTokens,
                             Map<String,String> sourceObsActions,Map<String,String> sourceAnimationCarrierModels,
                             List<String> sourceAttackActionNames,
                             SourceSwordLightTimeline sourceSwordLightTimeline,
                             int sourceScriptPostSequenceHoldTicks20,
                             dev.capsulearena.combat.SourceScriptAnimationGate sourceScriptAnimationGate,
                             int sourceWeaponId,
                             String sourceDispatchStatus, String sourceDamageAdapter,
                             WeaponHitType hitType, int sourceHitTypeRaw,
                             WeaponDeliveryKind deliveryKind,
                             SpecialAttackFamily specialAttackFamily,
                             WeaponSourceProfile sourceProfile,
                             String sourceDeliveryRefinementStatus,boolean sourceSniperScopeDeclared) {
            this.type = type;
            this.rank = rank;
            this.damage = damage;
            this.range = range;
            this.ammo = ammo;
            this.cooldownTicks = cooldownTicks;
            this.reloadTimeTicks = reloadTimeTicks;
            this.comboMax = comboMax;
            this.animations = Collections.unmodifiableMap(new LinkedHashMap<>(animations));
            this.sourceAnimationTicks = Collections.unmodifiableMap(
                    new LinkedHashMap<>(sourceAnimationTicks));
            this.sourceAnimationFrames = Collections.unmodifiableMap(
                    new LinkedHashMap<>(sourceAnimationFrames));
            this.sourceAnimationPlaybackRates = Collections.unmodifiableMap(
                    new LinkedHashMap<>(sourceAnimationPlaybackRates));
            this.sourceActionControls = Map.copyOf(sourceActionControls);
            this.sourceReleaseTicks = Collections.unmodifiableMap(
                    new LinkedHashMap<>(sourceReleaseTicks));
            this.sourceReleaseFrames = Collections.unmodifiableMap(
                    new LinkedHashMap<>(sourceReleaseFrames));
            this.sourceObsSoundTokens = List.copyOf(sourceObsSoundTokens != null
                    ? sourceObsSoundTokens : List.of());
            this.sourceObsActions=Collections.unmodifiableMap(new LinkedHashMap<>(sourceObsActions));
            this.sourceAttackActionNames=List.copyOf(sourceAttackActionNames);
            this.sourceAnimationCarrierModels=Collections.unmodifiableMap(new LinkedHashMap<>(sourceAnimationCarrierModels));
            this.sourceSwordLightTimeline = sourceSwordLightTimeline != null
                    ? sourceSwordLightTimeline : SourceSwordLightTimeline.NONE;
            this.sourceScriptPostSequenceHoldTicks20 = Math.max(
                    0, sourceScriptPostSequenceHoldTicks20);
            this.sourceScriptAnimationGate = sourceScriptAnimationGate;
            this.sourceWeaponId = sourceWeaponId;
            this.sourceDispatchStatus = sourceDispatchStatus;
            this.sourceDamageAdapter = sourceDamageAdapter;
            this.sourceHitTypeRaw = sourceHitTypeRaw;
            this.hitType = hitType;
            this.deliveryKind = deliveryKind;
            this.specialAttackFamily = specialAttackFamily;
            this.sourceProfile = sourceProfile;
            this.sourceDeliveryRefinementStatus = sourceDeliveryRefinementStatus;
            this.sourceSniperScopeDeclared=sourceSniperScopeDeclared;
        }

        public WeaponType getType() { return type; }
        public boolean isSourceSniperScopeDeclared() {return sourceSniperScopeDeclared;}
        public WeaponRank getRank() { return rank; }
        public float getDamage() { return damage; }
        public float getRange() { return range; }
        public int getAmmo() { return ammo; }
        public int getCooldownTicks() { return cooldownTicks; }
        public int getReloadTimeTicks() { return reloadTimeTicks; }
        public int getComboMax() { return comboMax; }
        public Map<String, String> getAnimations() { return animations; }
        /** All potentially reachable carrier metadata, including timeline-only
         * keys. A bank qualifier must not infer subset membership from today's
         * generated data or silently omit a future foreign-only route. */
        public record SourceActionRoute(String token, String animationId,
                                        String obsAction, String carrierModelId) { }
        public List<SourceActionRoute> getSourceActionRoutes() {
            var keys = new java.util.LinkedHashSet<>(animations.keySet());
            keys.addAll(sourceObsActions.keySet());
            keys.addAll(sourceAnimationCarrierModels.keySet());
            return keys.stream().map(token -> new SourceActionRoute(token,
                    animations.get(token), sourceObsActions.get(token),
                    sourceAnimationCarrierModels.get(token))).toList();
        }
        public Map<String, Integer> getSourceAnimationTicks() { return sourceAnimationTicks; }
        public Map<String, Integer> getSourceAnimationFrames() { return sourceAnimationFrames; }
        public Map<String, Float> getSourceAnimationPlaybackRates() {
            return sourceAnimationPlaybackRates;
        }
        public Map<String, dev.capsulearena.combat.SourceActionTiming.Profile> getSourceActionControls() { return sourceActionControls; }
        public Map<String, Integer> getSourceReleaseTicks() { return sourceReleaseTicks; }
        public Map<String, Integer> getSourceReleaseFrames() { return sourceReleaseFrames; }
        public List<String> getSourceObsSoundTokens() { return sourceObsSoundTokens; }
        public String getSourceObsAction(String token) {return sourceObsActions.get(token);}
        public List<String> getSourceAttackActionNames() {return sourceAttackActionNames;}
        public String getSourceAnimationCarrierModel(String token) {return sourceAnimationCarrierModels.get(token);}
        public SourceSwordLightTimeline getSourceSwordLightTimeline() {
            return sourceSwordLightTimeline;
        }
        public int getSourceScriptPostSequenceHoldTicks20() {
            return sourceScriptPostSequenceHoldTicks20;
        }
        public dev.capsulearena.combat.SourceScriptAnimationGate getSourceScriptAnimationGate() {
            return sourceScriptAnimationGate;
        }
        public dev.capsulearena.combat.SourceCinematicTimeline getSourceCinematicTimeline(int initialRemainingTicks) {
            return dev.capsulearena.combat.SourceCinematicTimeline.resolveMinecraftSelectedActionUpdates(
                    sourceScriptAnimationGate,animations,sourceAnimationFrames,
                    sourceAnimationPlaybackRates,sourceActionControls,
                    initialRemainingTicks);
        }
        public int getSourceWeaponId() { return sourceWeaponId; }
        private final Map<Integer, CombatWeapon> chargeStageWeapons = new LinkedHashMap<>();
        /** A charging weapon's later stage, which fires its own weapon (0x6B5CE0), or null. */
        public CombatWeapon getChargeStageWeapon(int weaponId) { return chargeStageWeapons.get(weaponId); }
        public Map<Integer, CombatWeapon> getChargeStageWeapons() { return Collections.unmodifiableMap(chargeStageWeapons); }
        public String getSourceDispatchStatus() { return sourceDispatchStatus; }
        public String getSourceDamageAdapter() { return sourceDamageAdapter; }
        public WeaponHitType getHitType() { return hitType; }
        public int getSourceHitTypeRaw() { return sourceHitTypeRaw; }
        public WeaponDeliveryKind getDeliveryKind() { return deliveryKind; }
        public SpecialAttackFamily getSpecialAttackFamily() { return specialAttackFamily; }
        public WeaponSourceProfile getSourceProfile() { return sourceProfile; }
        public String getSourceDeliveryRefinementStatus() { return sourceDeliveryRefinementStatus; }
    }

    /**
     * Source-linked directed form transition from tbl_Units.UnitNumber_Transform.
     * The target is a complete independent {@link UnitDefinition}; therefore its
     * model, movement values, combat stats, and weapon slots replace the source
     * form when the transition commits.
     */
    public static final class Transformation {
        private final String targetUnitId;
        private final String directionality;
        private final boolean reciprocal;
        private final boolean targetPackaged;
        private final boolean weaponSetChanges;
        private final boolean hpPreserved;
        private final List<Integer> sourceWeaponRefs;
        private final List<Integer> targetWeaponRefs;
        private final String claimStatus;
        private final String runtimeStatus;
        private final String activationTimelineStatus;
        private final int sourceTransformIndexRaw;
        private final int targetTransformIndexRaw;
        private final String animationAction;
        private final String animationCarrierUnitId;
        private final String animationCarrierModelId;
        private final String animationId;
        private final int sourceAnimationTicks20;
        private final String commitMode;
        private final int commitTick20;
        private final String earlyExitPolicy;
        private final String activeInputPolicy;
        private final int fixedRecoveryTicks;
        private final String terminalMovementState;
        private final List<String> acceptedMovementConsumers;
        private final String reciprocalReentryPolicy;
        private final String oneWayReentryPolicy;
        private final int targetRequestConditionRaw;
        private final String requestConditionPolicy;
        private final String specialRequestGate;
        private final int localReadyThresholdSourceUpdates;
        private final int localReadyAfterSourceUpdates;
        private final int localReadyMinecraftTicks20;
        private final boolean resetsLocalReadyOnAccept;
        private final String animationResolutionStatus;
        private final String runtimePolicy;

        private Transformation(String targetUnitId, String directionality, boolean reciprocal,
                               boolean targetPackaged, boolean weaponSetChanges, boolean hpPreserved,
                               List<Integer> sourceWeaponRefs, List<Integer> targetWeaponRefs,
                               String claimStatus, String runtimeStatus,
                               String activationTimelineStatus,
                               int sourceTransformIndexRaw, int targetTransformIndexRaw,
                               String animationAction, String animationCarrierUnitId,
                               String animationCarrierModelId, String animationId,
                               int sourceAnimationTicks20,
                               String commitMode, int commitTick20,
                               String earlyExitPolicy, String activeInputPolicy,
                               int fixedRecoveryTicks, String terminalMovementState,
                               List<String> acceptedMovementConsumers,
                               String reciprocalReentryPolicy, String oneWayReentryPolicy,
                               int targetRequestConditionRaw, String requestConditionPolicy,
                               String specialRequestGate,
                               int localReadyThresholdSourceUpdates,
                               int localReadyAfterSourceUpdates,
                               int localReadyMinecraftTicks20,
                               boolean resetsLocalReadyOnAccept,
                               String animationResolutionStatus, String runtimePolicy) {
            this.targetUnitId = targetUnitId;
            this.directionality = directionality;
            this.reciprocal = reciprocal;
            this.targetPackaged = targetPackaged;
            this.weaponSetChanges = weaponSetChanges;
            this.hpPreserved = hpPreserved;
            this.sourceWeaponRefs = List.copyOf(sourceWeaponRefs);
            this.targetWeaponRefs = List.copyOf(targetWeaponRefs);
            this.claimStatus = claimStatus;
            this.runtimeStatus = runtimeStatus;
            this.activationTimelineStatus = activationTimelineStatus;
            this.sourceTransformIndexRaw = sourceTransformIndexRaw;
            this.targetTransformIndexRaw = targetTransformIndexRaw;
            this.animationAction = animationAction;
            this.animationCarrierUnitId = animationCarrierUnitId;
            this.animationCarrierModelId = animationCarrierModelId;
            this.animationId = animationId;
            this.sourceAnimationTicks20 = sourceAnimationTicks20;
            this.commitMode = commitMode;
            this.commitTick20 = commitTick20;
            this.earlyExitPolicy = earlyExitPolicy;
            this.activeInputPolicy = activeInputPolicy;
            this.fixedRecoveryTicks = fixedRecoveryTicks;
            this.terminalMovementState = terminalMovementState;
            this.acceptedMovementConsumers = List.copyOf(acceptedMovementConsumers);
            this.reciprocalReentryPolicy = reciprocalReentryPolicy;
            this.oneWayReentryPolicy = oneWayReentryPolicy;
            this.targetRequestConditionRaw = targetRequestConditionRaw;
            this.requestConditionPolicy = requestConditionPolicy;
            this.specialRequestGate = specialRequestGate;
            this.localReadyThresholdSourceUpdates = localReadyThresholdSourceUpdates;
            this.localReadyAfterSourceUpdates = localReadyAfterSourceUpdates;
            this.localReadyMinecraftTicks20 = localReadyMinecraftTicks20;
            this.resetsLocalReadyOnAccept = resetsLocalReadyOnAccept;
            this.animationResolutionStatus = animationResolutionStatus;
            this.runtimePolicy = runtimePolicy;
        }

        public String getTargetUnitId() { return targetUnitId; }
        public String getDirectionality() { return directionality; }
        public boolean isReciprocal() { return reciprocal; }
        public boolean isTargetPackaged() { return targetPackaged; }
        public boolean doesWeaponSetChange() { return weaponSetChanges; }
        public boolean isHpPreserved() { return hpPreserved; }
        public List<Integer> getSourceWeaponRefs() { return sourceWeaponRefs; }
        public List<Integer> getTargetWeaponRefs() { return targetWeaponRefs; }
        public String getClaimStatus() { return claimStatus; }
        public String getRuntimeStatus() { return runtimeStatus; }
        public String getActivationTimelineStatus() { return activationTimelineStatus; }
        public int getSourceTransformIndexRaw() { return sourceTransformIndexRaw; }
        public int getTargetTransformIndexRaw() { return targetTransformIndexRaw; }
        public String getAnimationAction() { return animationAction; }
        public String getAnimationCarrierUnitId() { return animationCarrierUnitId; }
        public String getAnimationCarrierModelId() { return animationCarrierModelId; }
        public String getAnimationId() { return animationId; }
        public int getSourceAnimationTicks20() { return sourceAnimationTicks20; }
        public String getCommitMode() { return commitMode; }
        public int getCommitTick20() { return commitTick20; }
        public String getEarlyExitPolicy() { return earlyExitPolicy; }
        public String getActiveInputPolicy() { return activeInputPolicy; }
        public int getFixedRecoveryTicks() { return fixedRecoveryTicks; }
        public String getTerminalMovementState() { return terminalMovementState; }
        public List<String> getAcceptedMovementConsumers() {
            return acceptedMovementConsumers;
        }
        public String getReciprocalReentryPolicy() { return reciprocalReentryPolicy; }
        public String getOneWayReentryPolicy() { return oneWayReentryPolicy; }
        public int getTargetRequestConditionRaw() { return targetRequestConditionRaw; }
        public String getRequestConditionPolicy() { return requestConditionPolicy; }
        public String getSpecialRequestGate() { return specialRequestGate; }
        public int getLocalReadyThresholdSourceUpdates() {
            return localReadyThresholdSourceUpdates;
        }
        public int getLocalReadyAfterSourceUpdates() { return localReadyAfterSourceUpdates; }
        public int getLocalReadyMinecraftTicks20() { return localReadyMinecraftTicks20; }
        public boolean resetsLocalReadyOnAccept() { return resetsLocalReadyOnAccept; }
        public String getAnimationResolutionStatus() { return animationResolutionStatus; }
        public String getRuntimePolicy() { return runtimePolicy; }
        public boolean hasResolvedSourceAnimation() {
            return "source-action-resolved".equals(animationResolutionStatus)
                    && "source-animation-only".equals(runtimePolicy)
                    && !animationId.isBlank() && sourceAnimationTicks20 > 0;
        }
        public boolean commitsBeforeAnimation() {
            return "immediate-before-animation".equals(commitMode);
        }
    }

    /** Literal OBS playback interval; frame bounds are half-open. */
    public record SourcePlaybackSegment(
            int firstFrame, int endFrameExclusive, float playRate) {
        public SourcePlaybackSegment {
            if (firstFrame < 0 || endFrameExclusive <= firstFrame
                    || !Float.isFinite(playRate) || playRate <= 0.0f) {
                throw new IllegalArgumentException("invalid source playback segment");
            }
        }
    }

    /** Client-side presentation/motion carrier for an exact historical unit/key-4 join. */
    public record ClientRushPresentation(
            String sourceSnapshot, boolean unitKey4AssignmentExact,
            boolean identityAliasVerified, int clientCarrierUnitId,
            String modelId, int weaponId, float attackSpeedRaw,
            List<String> actionNames, Map<String, String> animations,
            Map<String, Integer> sourceAnimationFrames,
            Map<String, Integer> sourceAnimationTicks20,
            Map<String, Float> sourceAnimationPlaybackRateEndpointAdapter,
            Map<String, List<SourcePlaybackSegment>> sourceDynamicPlayback,
            String muzzleEffectPath, String impactEffectPath, float effectScaleRaw,
            String soundPath, String secondarySoundPath,
            float collisionForwardRaw, float collisionVerticalRaw,
            float collisionRadiusRaw, String claimStatus) {
        public ClientRushPresentation {
            actionNames = actionNames != null ? List.copyOf(actionNames) : List.of();
            animations = animations != null ? Map.copyOf(animations) : Map.of();
            sourceAnimationFrames = sourceAnimationFrames != null
                    ? Map.copyOf(sourceAnimationFrames) : Map.of();
            sourceAnimationTicks20 = sourceAnimationTicks20 != null
                    ? Map.copyOf(sourceAnimationTicks20) : Map.of();
            sourceAnimationPlaybackRateEndpointAdapter =
                    sourceAnimationPlaybackRateEndpointAdapter != null
                            ? Map.copyOf(sourceAnimationPlaybackRateEndpointAdapter) : Map.of();
            if (sourceDynamicPlayback == null || sourceDynamicPlayback.isEmpty()) {
                sourceDynamicPlayback = Map.of();
            } else {
                Map<String, List<SourcePlaybackSegment>> copied = new LinkedHashMap<>();
                sourceDynamicPlayback.forEach((token, segments) ->
                        copied.put(token, segments != null
                                ? List.copyOf(segments) : List.of()));
                sourceDynamicPlayback = Map.copyOf(copied);
            }
        }

        public boolean isAttributedClientCarrier(int serverWeaponId) {
            return (unitKey4AssignmentExact || identityAliasVerified)
                    && weaponId == serverWeaponId
                    && animations.containsKey("sp_rush")
                    && animations.containsKey("sp_rush_combo");
        }
    }

    /** Explicit opt-in RangeType=8 profile from the different server snapshot. */
    public record ServerRushProfile(
            String profileId, int weaponId, String weaponName,
            int hitTypeRaw, int damageRaw, int rangeRaw, float attackSpeedRaw,
            int ammo, int cooldownRaw, int reloadRaw, int maxCombo, int pushTypeRaw,
            int pushDistanceRaw, int stunBaseRaw, int stunFinalRaw,
            int currentClientKey4WeaponId, String currentClientKey4DeliveryKind,
            ClientRushPresentation clientPresentation,
            String sourceSnapshot, String runtimePolicy, String claimStatus) {
        public boolean isExplicitAlternateSnapshot() {
            return "server-db-backup".equals(sourceSnapshot)
                    && "explicit-alternate-snapshot-only".equals(runtimePolicy);
        }
    }

    // --- Getters ---
    // Identity
    public String getUnitId() { return unitId; }
    public String getName() { return name; }
    /** Rock/paper/scissors unit type — affects damage multipliers in combat. */
    public UnitType getType() { return type; }
    /** Unit rank (S/A/B/C) — affects base stat scaling. */
    public UnitRank getRank() { return rank; }

    // Assets
    /** Numeric model ID (e.g., "0000") — resolved to a .mod file by {@link #getModelLocation()}. */
    public String getModelId() { return modelId; }

    /** A unit's own battle-HUD look: the SD HUD's elements drawn from this atlas
     * ({@code textures/<root>/hud/<atlas>.png}, width x height) at these source origins by element id; each
     * element keeps its SD source size and screen place, so the layout and HUD rules are the SD ones. */
    public record HudTheme(String atlas, int width, int height, Map<String, int[]> origins) {
        /** The theme picture for an SD element: one keyed by the element id and its SD source origin
         * ({@code id@x,y}), for elements whose SD picture changes with state (the weapon fills: inactive,
         * selected, selected without ammo), before one keyed by the id alone; {@code null} keeps the SD picture. */
        public int[] origin(String id, int sourceX, int sourceY) {
            int[] exact = origins.get(id + "@" + sourceX + "," + sourceY);
            return exact != null ? exact : origins.get(id);
        }
    }
    private HudTheme hudTheme;
    /** The unit's HUD theme, or {@code null} for the SD HUD atlases (every original unit). */
    public HudTheme getHudTheme() { return hudTheme; }
    private HudPersona hudPersona;
    /** The unit's persona HUD texts and rules, or {@code null} when it declares none (every original unit). */
    public HudPersona getHudPersona() { return hudPersona; }
    /** An ammo reset: idle with every ammo weapon of slots 0-2 empty, the unit gets the reload supply of an original
     * Feature 26/27/28 combat item ({@code featureRaw}; 0064.gdt), {@code perSortie} times per sortie. */
    public record AmmoReset(int featureRaw, int perSortie) {
        /** The definition's {@code ammoReset}, or {@code null} when it has none; a malformed one is refused. */
        public static AmmoReset parse(JsonObject root) {
            if (!root.has("ammoReset") || !root.get("ammoReset").isJsonObject()) return null;
            JsonObject reset = root.getAsJsonObject("ammoReset");
            int feature = reset.get("featureRaw").getAsInt(), perSortie = reset.get("perSortie").getAsInt();
            if (feature < 26 || feature > 28 || perSortie < 1)
                throw new IllegalArgumentException("ammo reset needs a reload-supply feature (26-28) and a positive count");
            return new AmmoReset(feature, perSortie);
        }
    }
    private AmmoReset ammoReset;
    /** The unit's ammo reset, or {@code null} when it declares none (every original unit). */
    public AmmoReset getAmmoReset() { return ammoReset; }

    /** Optional per-unit movement loop audio overrides ({@code thruster} and {@code spaceIdle}). */
    public record MovementSound(String path, float nearRaw, float farRaw) {
        public MovementSound {
            if (path == null || path.isBlank() || !Float.isFinite(nearRaw) || !Float.isFinite(farRaw)
                    || nearRaw < 0 || farRaw <= nearRaw)
                throw new IllegalArgumentException("invalid unit movement sound data");
        }
        static MovementSound parse(JsonObject row) {
            float near = row.has("nearRaw") ? row.get("nearRaw").getAsFloat() : 1000.0f;
            float far = row.has("farRaw") ? row.get("farRaw").getAsFloat() : 3000.0f;
            return new MovementSound(row.get("path").getAsString(), near, far);
        }
    }
    public record MovementAudio(MovementSound thruster, MovementSound spaceIdle) {
        public static MovementAudio parse(JsonObject root) {
            if (!root.has("movementAudio") || !root.get("movementAudio").isJsonObject()) return null;
            JsonObject obj = root.getAsJsonObject("movementAudio");
            MovementSound thruster = obj.has("thruster") && obj.get("thruster").isJsonObject()
                    ? MovementSound.parse(obj.getAsJsonObject("thruster")) : null;
            MovementSound spaceIdle = obj.has("spaceIdle") && obj.get("spaceIdle").isJsonObject()
                    ? MovementSound.parse(obj.getAsJsonObject("spaceIdle")) : null;
            return thruster == null && spaceIdle == null ? null : new MovementAudio(thruster, spaceIdle);
        }
    }
    private MovementAudio movementAudio;
    /** Per-unit movement audio override, or {@code null} to use the global runtime table. */
    public MovementAudio getMovementAudio() { return movementAudio; }

    private static HudTheme parseHudTheme(JsonObject root) {
        if (!root.has("hudTheme") || !root.get("hudTheme").isJsonObject()) return null;
        JsonObject theme = root.getAsJsonObject("hudTheme");
        String atlas = theme.get("atlas").getAsString();
        if (!atlas.matches("\\d+")) throw new IllegalArgumentException("numeric HUD theme atlas required: " + atlas);
        Map<String, int[]> origins = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : theme.getAsJsonObject("elements").entrySet()) {
            var origin = entry.getValue().getAsJsonArray();
            origins.put(entry.getKey(), new int[]{origin.get(0).getAsInt(), origin.get(1).getAsInt()});
        }
        return new HudTheme(atlas, theme.get("width").getAsInt(), theme.get("height").getAsInt(),
                Collections.unmodifiableMap(origins));
    }
    /** Animation bindings for movement, reactions, and other fixed host slots. */
    public Map<AnimationSlot,String> getAnimationIds(){return animationMap;}
    /** Imported action names, including actions selected dynamically from the model. */
    public Map<String, String> getNamedAnimationIds() { return namedAnimationIds; }
    /** Numeric texture IDs — first entry is the primary texture. */
    public String[] getTextureIds() { return textureIds; }
    /** World-space scale multiplier for the model (typically 0.10-0.20). */
    /**
     * Source CModel scale is Unit+0x25B, not a single legacy constant.  Keep
     * the JSON field as a stable authored-resource carrier (and therefore do
     * not churn all provenance hashes), but resolve the live render/hardpoint
     * scale through the same 40 source-units/block adapter used by movement
     * and combat origins.
     */
    public float getScale() {
        return sourceMovementProfile != null
                ? sourceMovementProfile.unitScaleRaw25B()
                / dev.capsulearena.movement.ArenaMovementSpatialAdapter
                .SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK
                : scale;
    }

    // Stats — these are applied to entity attributes by UnitEntity.applyUnitStats()
    /** Max hit points. Applied to MAX_HEALTH attribute. */
    public float getHp() { return hp; }
    /** Base attack power. Used by AttackFSM for damage calculation. */
    public int getAttack() { return attack; }
    /** Base defense. Used for damage reduction calculation. */
    public int getDefense() { return defense; }
    public int getStunScaleClassRaw() { return stunScaleClassRaw; }
    public int getSourceSightRaw() { return sourceSightRaw; }
    public List<Integer> getSourceSkillRefs() { return sourceSkillRefs; }
    public boolean hasSourceSkillRef(int skillId) { return sourceSkillRefs.contains(skillId); }
    public List<SourceUnitSkillModifier> getSourceUnitSkillModifiers() {
        return sourceUnitSkillModifiers;
    }
    public List<SourceAttackSkillModifier> getSourceAttackSkillModifiers() {
        return sourceAttackSkillModifiers;
    }
    /** Movement speed (blocks/tick). Applied to MOVEMENT_SPEED attribute. */
    public float getSpeed() { return speed; }
    /** Max boost gauge capacity. Applied to BoostSystem.setMaxBoost(). */
    public float getBoostCapacity() { return boostCapacity; }
    /** Boost regeneration rate (gauge units/second). Applied to BoostSystem.setRegenPerSecond(). */
    public float getBoostRegen() { return boostRegen; }
    /** Sustained source boost drain in gauge units/second. */
    public float getBoostDrain() { return boostDrain; }
    /** Source-derived boost velocity input after the declared spatial/time adapter. */
    public float getBoostSpeed() { return boostSpeed; }
    /** Source-derived quick-step velocity input after the declared spatial/time adapter. */
    public float getQuickStepSpeed() { return quickStepSpeed; }
    public SourceMovementProfile getSourceMovementProfile() { return sourceMovementProfile; }

    // --- Resource location resolution ---

    /** Resolves model ID to resource location: {@code <namespace>:<root>/models/XXXX.mod} */
    public ResourceLocation getModelLocation() {
        return ResourceLocation.fromNamespaceAndPath(MODID,
                ((ContentIdentity.root()+"/models/") + modelId + ".mod").toLowerCase(Locale.ROOT));
    }

    /** Resolves primary texture ID to resource location: {@code <namespace>:textures/<root>/XXXX.png} */
    public ResourceLocation getTextureLocation() {
        if (textureIds.length == 0) {
            return ResourceLocation.fromNamespaceAndPath(MODID, ("textures/"+ContentIdentity.root()+"/missing.png"));
        }
        return ResourceLocation.fromNamespaceAndPath(MODID,
                (("textures/"+ContentIdentity.root()+"/") + textureIds[0] + ".png").toLowerCase(Locale.ROOT));
    }

    /**
     * @deprecated Use {@link #getTextureLocation()} instead. MC does NOT auto-add textures/ prefix.
     */
    @Deprecated
    public ResourceLocation getTextureRenderLocation() {
        return getTextureLocation();
    }

    /** Resolves an animation slot to resource location, or null if not defined. */
    public ResourceLocation getAnimationLocation(AnimationSlot slot) {
        String animId = animationMap.get(slot);
        if (animId == null) return null;
        return ResourceLocation.fromNamespaceAndPath(MODID,
                ((ContentIdentity.root()+"/animations/") + animId + ".ani").toLowerCase(Locale.ROOT));
    }

    /** Generated runtime resource map: model, texture.N, texture.primary, and animation.<slot>. */
    public Map<String, ResourceLocation> getRuntimeResources() {
        return runtimeResources;
    }

    /** Generated runtime resource by key, e.g. {@code model} or {@code animation.run_forward}. */
    public ResourceLocation getRuntimeResource(String key) {
        return runtimeResources.get(key);
    }

    /** Generated movement runtime map flattened from the unit JSON movement object. */
    public Map<String, String> getMovementRuntime() {
        return movementRuntime;
    }

    /** Generated combat runtime slots sourced from the unit JSON combat object. */
    public Map<Integer, CombatWeapon> getCombatWeapons() {
        return combatWeapons;
    }
    public ServerRushProfile getServerRushProfile() { return serverRushProfile; }

    public CombatWeapon getCombatWeapon(int slot) {
        return combatWeapons.get(slot);
    }

    /** Damage threshold that turns a normal hurt reaction into knockdown. */
    public float getCombatStaggerThreshold() {
        return combatStaggerThreshold;
    }

    public SourceGuardProfile getGuardProfile() {
        return guardProfile;
    }

    /** Directed form transition for this exact form, or {@code null} when none exists. */
    public Transformation getTransformation() {
        return transformation;
    }

    public boolean canTransform() {
        return transformation != null && transformation.isTargetPackaged();
    }

    /** Generated source-backed effect resource map. */
    public Map<String, ResourceLocation> getEffectResources() {
        return effectResources;
    }

    public ResourceLocation getEffectResource(String key) {
        return effectResources.get(key);
    }

    /** Generated sound event map. */
    public Map<String, ResourceLocation> getSoundEvents() {
        return soundEvents;
    }


    public ResourceLocation getSoundEvent(String key) {
        return soundEvents.get(key);
    }

    /** Whether this attachment is controlled by source sword-light play/stop calls. */
    public boolean isSourceSwordLightNode(String boneName) {
        if (boneName == null) return false;
        return sourceSwordLightNodes.contains(boneName);
    }

    public Set<String> getSourceSwordLightNodes() {
        return Set.copyOf(sourceSwordLightNodes);
    }

    public List<String> getSourceSwordLightConstructorNodes() { return sourceSwordLightNodes; }

    public boolean isSourceGlobalWeaponLightNode(String boneName) {
        return boneName != null && sourceGlobalWeaponLightNodes.contains(
                boneName.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Global_Script weapon ZFX stays simulated, but its parent weapon node is
     * submitted only when the selected source slot names the same literal
     * 0011 attachment. This also preserves key-4 reuse of a key-1 saber node.
     */
    public boolean isSourceWeaponAttachmentActive(
            String boneName, int activeWeaponSlot) {
        if (boneName == null || activeWeaponSlot < 0
                || activeWeaponSlot >= sourceWeaponAttachmentNodes.size()) {
            return false;
        }
        String wanted = boneName.trim().toLowerCase(Locale.ROOT);
        return getSourceWeaponAttachmentNodesForSlot(activeWeaponSlot).stream()
                .map(value -> value.trim().toLowerCase(Locale.ROOT))
                .anyMatch(wanted::equals);
    }

    public SourceSwordLightProfile getSourceSwordLightProfile() {
        return sourceSwordLightProfile;
    }

    /** Literal form-local hardpoint name for the requested source weapon slot. */
    public String getSourceWeaponAttachmentNode(int slot) {
        if (slot < 0 || slot >= sourceWeaponAttachmentNodes.size()) return "";
        return sourceWeaponAttachmentNodes.get(slot);
    }

    public List<String> getSourceWeaponAttachmentNodes() {
        return sourceWeaponAttachmentNodes;
    }

    /**
     * One source slot may name several semicolon-separated barrels/hardpoints.
     * Preserve the raw carrier above, but expose each literal node to runtime
     * consumers instead of trying to bind the joined string as one bone name.
     */
    public List<String> getSourceWeaponAttachmentNodesForSlot(int slot) {
        String raw = getSourceWeaponAttachmentNode(slot);
        if (raw.isBlank()) return List.of();
        return java.util.Arrays.stream(raw.split(";", -1))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList();
    }

    /** Preserve ordinary +902 ordinals for ordinary dispatch; for Lua use its
     * own exact query bank, not an unrelated +902 list. The largest literal
     * scripted bank is34 nodes; an unused ordinary bank must not change that
     * bank's meaning or ordinals. The separately bounded MC transport admits64.
     * names. Unit 10007's script bazooka is not its GDT bazooca spelling. This
     * only samples poses; Lua branches still own every factory invocation. */
    public List<String> getSourceWeaponSampleNodesForSlot(int slot) {
        var base=getSourceWeaponAttachmentNodesForSlot(slot);
        var weapon=getCombatWeapon(slot);
        if(weapon==null || weapon.getDeliveryKind()==dev.capsulearena.combat.WeaponDeliveryKind.FUNNEL)return base;
        if(weapon.getSourceProfile().rangedScriptFunction().isBlank())return base;
        var program=dev.capsulearena.combat.SourceRangedScriptPrograms.get(weapon.getSourceProfile().rangedScriptFunction());
        if(program==null || !program.dispatchable())return base;
        var nodes=program.namedNodes();
        if(nodes.size()>dev.capsulearena.combat.SourceWeaponMemberSnapshot.MAX_MEMBERS)
            throw new IllegalStateException("script node transport needs a larger authenticated bank");
        return nodes;
    }

    public List<String> getRuntimeWeaponAttachmentNodesForSlot(int slot) {
        if (slot < 0 || slot >= runtimeWeaponAttachmentNodes.size()) return List.of();
        String raw = runtimeWeaponAttachmentNodes.get(slot);
        if (raw.isBlank()) return List.of();
        return java.util.Arrays.stream(raw.split(";", -1))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList();
    }

    /** Check if this unit has an animation for the given slot. */
    public boolean hasAnimation(AnimationSlot slot) {
        return animationMap.containsKey(slot);
    }

    // --- JSON parsing ---

    /**
     * Parse a unit definition from JSON string.
     *
     * @param unitId the unit ID (filename without extension)
     * @param json   the JSON content
     * @return parsed definition, or null on error
     */
    public static UnitDefinition fromJson(String unitId, String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();

            String name = getStringOr(root, "name", unitId);
            UnitType type = UnitType.fromId(getStringOr(root, "type", "rock"));
            UnitRank rank = UnitRank.fromId(getStringOr(root, "rank", "c"));
            // A unit document names its model; there is no default model to borrow.
            String modelId = requireString(root, "model");
            float scale = getFloatOr(root, "scale", 0.15f);

            // Parse texture IDs (filter out entries that are not resource names, like bone names)
            String[] textureIds;
            if (root.has("textures") && root.get("textures").isJsonArray()) {
                var arr = root.getAsJsonArray("textures");
                java.util.List<String> validIds = new java.util.ArrayList<>();
                for (int i = 0; i < arr.size(); i++) {
                    String id = arr.get(i).getAsString();
                    // Numeric texture IDs (e.g. "0487") and lower-case named TXRS leaves
                    // (e.g. "skin7"), as the material table names them; skip bone names like "Toe0Nub"
                    if (id.matches("[a-z0-9_-]+")) {
                        validIds.add(id);
                    }
                }
                textureIds = validIds.toArray(new String[0]);
            } else {
                textureIds = new String[0]; // a document without textures names none
            }

            // Parse animation map
            Map<AnimationSlot, String> animationMap = new EnumMap<>(AnimationSlot.class);
            Map<String, String> namedAnimationIds = new LinkedHashMap<>();
            if (root.has("animations") && root.get("animations").isJsonObject()) {
                JsonObject anims = root.getAsJsonObject("animations");
                for (Map.Entry<String, JsonElement> entry : anims.entrySet()) {
                    AnimationSlot slot = AnimationSlot.fromId(entry.getKey());
                    JsonElement value = entry.getValue();
                    if (slot == null && (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())) continue;
                    String animation = value.getAsString();
                    namedAnimationIds.put(entry.getKey(), animation);
                    if (slot != null) animationMap.put(slot, animation);
                }
            }

            // Legacy "weapons" arrays were name-based guesses. Rendering now
            // consumes literal unit-grid +326 display groups and model hierarchy.
            // Source-linked unit JSONs may provide Minecraft-adapted stats only after
            // the adapter is declared and verified. These values keep legacy or
            // hand-authored definitions loadable; they are not original parity evidence.
            float hp = 500.0f;
            int attack = 130;          // base damage multiplier
            int defense = 100;         // base defense value
            float speed = 0.15f;       // blocks/tick (MC default entity speed)
            float boostCapacity = 250f; // gauge units
            float boostRegen = 15.0f;  // gauge units per second
            float boostDrain = 20.0f;
            float boostSpeed = 0.6f;
            float quickStepSpeed = 0.6f;

            if (root.has("stats") && root.get("stats").isJsonObject()) {
                JsonObject stats = root.getAsJsonObject("stats");
                hp = getFloatOr(stats, "hp", hp);
                attack = getIntOr(stats, "attack", attack);
                defense = getIntOr(stats, "defense", defense);
                speed = getFloatOr(stats, "speed", speed);
                boostCapacity = getFloatOr(stats, "boost_capacity", boostCapacity);
                boostRegen = getFloatOr(stats, "boost_regen", boostRegen);
            }

            SourceMovementProfile sourceMovementProfile = parseSourceMovementProfile(root);
            if (root.has("movement") && root.get("movement").isJsonObject()) {
                JsonObject movement = root.getAsJsonObject("movement");
                boostDrain = getFloatOr(movement, "boost_drain", boostDrain);
                boostSpeed = getFloatOr(movement, "boost_speed", boostSpeed);
                quickStepSpeed = getFloatOr(movement, "quick_step_speed", quickStepSpeed);
            }

            Map<String, ResourceLocation> runtimeResources =
                    parseRuntimeResources(root, modelId, textureIds, animationMap);
            Map<String, String> movementRuntime = parseMovementRuntime(root);
            Map<Integer, CombatWeapon> combatWeapons = parseCombatWeapons(root);
            float combatStaggerThreshold = parseCombatStaggerThreshold(root);
            SourceGuardProfile guardProfile = parseGuardProfile(root);
            int stunScaleClassRaw = parseStunScaleClassRaw(root);
            int sourceSightRaw = parseSourceSightRaw(root);
            List<Integer> sourceSkillRefs = parseSourceSkillRefs(root);
            List<SourceUnitSkillModifier> sourceUnitSkillModifiers =
                    parseSourceUnitSkillModifiers(root);
            List<SourceAttackSkillModifier> sourceAttackSkillModifiers =
                    parseSourceAttackSkillModifiers(root);
            Transformation transformation = parseTransformation(root);
            ServerRushProfile serverRushProfile = parseServerRushProfile(root);
            Map<String, ResourceLocation> effectResources = parseResourceLocationMap(root, "effects");
            Map<String, ResourceLocation> soundEvents = parseResourceLocationMap(root, "sounds");
            List<String> sourceSwordLightNodes = parseSourceSwordLightNodes(root);
            Set<String> sourceGlobalWeaponLightNodes =
                    parseSourceGlobalWeaponLightNodes(root);
            SourceSwordLightProfile sourceSwordLightProfile =
                    parseSourceSwordLightProfile(root);
            List<String> sourceWeaponAttachmentNodes =
                    parseWeaponAttachmentNodes(root, "sourceWeaponAttachmentNodes");
            List<String> runtimeWeaponAttachmentNodes =
                    parseWeaponAttachmentNodes(root, "runtimeWeaponAttachmentNodes");
            if (runtimeWeaponAttachmentNodes.stream().allMatch(String::isBlank)) {
                runtimeWeaponAttachmentNodes = sourceWeaponAttachmentNodes;
            }

            LOGGER.info("Parsed unit definition '{}': {} ({} {}), model={}, {} animations, {} combat slots",
                    unitId, name, rank.getId().toUpperCase(), type.getId(), modelId,
                    animationMap.size(), combatWeapons.size());

            var definition = new UnitDefinition(unitId, name, type, rank,
                    modelId, textureIds, scale, animationMap, namedAnimationIds,
                    hp, attack, defense, speed, boostCapacity, boostRegen, boostDrain,
                    boostSpeed, quickStepSpeed, sourceMovementProfile,
                    runtimeResources, movementRuntime, combatWeapons, combatStaggerThreshold,
                    guardProfile, stunScaleClassRaw, sourceSightRaw,
                    sourceSkillRefs, sourceUnitSkillModifiers,
                    sourceAttackSkillModifiers,
                    transformation, serverRushProfile,
                    effectResources, soundEvents,
                    sourceSwordLightNodes, sourceGlobalWeaponLightNodes,
                    sourceSwordLightProfile,
                    sourceWeaponAttachmentNodes, runtimeWeaponAttachmentNodes);
            definition.hudTheme = parseHudTheme(root);
            definition.hudPersona = HudPersona.parse(root);
            definition.ammoReset = AmmoReset.parse(root);
            definition.movementAudio = MovementAudio.parse(root);
            return definition;

        } catch (Exception e) {
            LOGGER.error("Failed to parse unit definition '{}': {}", unitId, e.getMessage());
            return null;
        }
    }

    // --- JSON helpers ---

    private static String getStringOr(JsonObject obj, String key, String defaultValue) {
        return obj.has(key) && !obj.get(key).isJsonNull()
                ? obj.get(key).getAsString() : defaultValue;
    }

    private static int getIntOr(JsonObject obj, String key, int defaultValue) {
        return obj.has(key) && !obj.get(key).isJsonNull()
                ? obj.get(key).getAsInt() : defaultValue;
    }

    private static long getLongOr(JsonObject obj, String key, long defaultValue) {
        return obj.has(key) && !obj.get(key).isJsonNull()
                ? obj.get(key).getAsLong() : defaultValue;
    }

    private static float getFloatOr(JsonObject obj, String key, float defaultValue) {
        return obj.has(key) && !obj.get(key).isJsonNull()
                ? obj.get(key).getAsFloat() : defaultValue;
    }

    private static List<String> parseSourceSwordLightNodes(JsonObject root) {
        List<String> nodes = new ArrayList<>();
        if (!root.has("vfxRuntime") || !root.get("vfxRuntime").isJsonObject()) {
            return nodes;
        }
        JsonObject vfx = root.getAsJsonObject("vfxRuntime");
        if (!vfx.has("swordLightNodes") || !vfx.get("swordLightNodes").isJsonArray()) {
            return nodes;
        }
        for (JsonElement element : vfx.getAsJsonArray("swordLightNodes")) {
            String node = element.getAsString();
            if (!node.isEmpty()) nodes.add(node);
        }
        return nodes;
    }

    private static Set<String> parseSourceGlobalWeaponLightNodes(JsonObject root) {
        Set<String> nodes = new HashSet<>();
        if (!root.has("vfxRuntime") || !root.get("vfxRuntime").isJsonObject()) return nodes;
        JsonObject vfx = root.getAsJsonObject("vfxRuntime");
        if (!vfx.has("globalWeaponLightResources")) return nodes;
        JsonObject resources = vfx.getAsJsonObject("globalWeaponLightResources");
        if (!resources.has("entries") || !resources.get("entries").isJsonArray()) {
            return nodes;
        }
        for (JsonElement element : resources.getAsJsonArray("entries")) {
            if (!element.isJsonObject()) continue;
            String node = getStringOr(
                    element.getAsJsonObject(), "node", "")
                    .trim().toLowerCase(Locale.ROOT);
            if (!node.isBlank()) nodes.add(node);
        }
        return nodes;
    }

    private static SourceSwordLightProfile parseSourceSwordLightProfile(JsonObject root) {
        if (!root.has("vfxRuntime") || !root.get("vfxRuntime").isJsonObject()) {
            return SourceSwordLightProfile.NONE;
        }
        JsonObject vfx = root.getAsJsonObject("vfxRuntime");
        if (!vfx.has("swordLightProfile")
                || !vfx.get("swordLightProfile").isJsonObject()) {
            return SourceSwordLightProfile.NONE;
        }
        JsonObject profile = vfx.getAsJsonObject("swordLightProfile");
        int rawWidth = getIntOr(profile, "widthRaw", 0);
        float width = (short) rawWidth > 0 ? (float) (rawWidth & 0xFFFF) : 0.0f;
        return new SourceSwordLightProfile(
                width,
                getFloatOr(profile, "interpolationDistanceRaw", 10.0f),
                (int) getLongOr(profile, "centerColorArgb", 0L),
                (int) getLongOr(profile, "edgeColorArgb", 0L),
                getStringOr(profile, "texturePath", ""),
                getFloatOr(profile, "alphaDecayPerRender", 0.0f),
                getIntOr(profile, "blendModeRaw", 0));
    }

    private static List<String> parseWeaponAttachmentNodes(JsonObject root, String fieldName) {
        List<String> nodes = new ArrayList<>(List.of("", "", "", ""));
        if (!root.has("vfxRuntime") || !root.get("vfxRuntime").isJsonObject()) {
            return nodes;
        }
        JsonObject vfx = root.getAsJsonObject("vfxRuntime");
        if (!vfx.has(fieldName) || !vfx.get(fieldName).isJsonArray()) {
            return nodes;
        }
        var sourceNodes = vfx.getAsJsonArray(fieldName);
        for (int slot = 0; slot < Math.min(4, sourceNodes.size()); slot++) {
            nodes.set(slot, sourceNodes.get(slot).getAsString().trim());
        }
        return nodes;
    }

    private static Map<String, ResourceLocation> parseRuntimeResources(JsonObject root, String modelId,
                                                                       String[] textureIds,
                                                                       Map<AnimationSlot, String> animationMap) {
        Map<String, ResourceLocation> resources = new LinkedHashMap<>();
        if (root.has("runtimeResources") && root.get("runtimeResources").isJsonObject()) {
            JsonObject runtime = root.getAsJsonObject("runtimeResources");
            putResource(resources, "model", runtime, "model");
            if (runtime.has("textures") && runtime.get("textures").isJsonArray()) {
                int index = 0;
                for (JsonElement element : runtime.getAsJsonArray("textures")) {
                    if (!element.isJsonPrimitive()) continue;
                    ResourceLocation location = toLocation(element.getAsString());
                    resources.put("texture." + index, location);
                    if (index == 0) {
                        resources.put("texture.primary", location);
                    }
                    index++;
                }
            }
            if (runtime.has("animations") && runtime.get("animations").isJsonObject()) {
                JsonObject animations = runtime.getAsJsonObject("animations");
                for (Map.Entry<String, JsonElement> entry : animations.entrySet()) {
                    if (entry.getValue().isJsonPrimitive()) {
                        resources.put("animation." + entry.getKey(), toLocation(entry.getValue().getAsString()));
                    }
                }
            }
        }

        resources.putIfAbsent("model", ResourceLocation.fromNamespaceAndPath(MODID,
                ((ContentIdentity.root()+"/models/") + modelId + ".mod").toLowerCase(Locale.ROOT)));
        for (int i = 0; i < textureIds.length; i++) {
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(MODID,
                    (("textures/"+ContentIdentity.root()+"/") + textureIds[i] + ".png").toLowerCase(Locale.ROOT));
            resources.putIfAbsent("texture." + i, location);
            if (i == 0) {
                resources.putIfAbsent("texture.primary", location);
            }
        }
        for (Map.Entry<AnimationSlot, String> entry : animationMap.entrySet()) {
            resources.putIfAbsent("animation." + entry.getKey().getId(),
                    ResourceLocation.fromNamespaceAndPath(MODID,
                            ((ContentIdentity.root()+"/animations/") + entry.getValue() + ".ani").toLowerCase(Locale.ROOT)));
        }
        return resources;
    }

    private static Map<String, String> parseMovementRuntime(JsonObject root) {
        Map<String, String> movement = new LinkedHashMap<>();
        if (root.has("movement") && root.get("movement").isJsonObject()) {
            flattenJson("", root.getAsJsonObject("movement"), movement);
        }
        return movement;
    }

    private static SourceMovementProfile parseSourceMovementProfile(JsonObject root) {
        if (!root.has("movement") || !root.get("movement").isJsonObject()) return null;
        JsonObject movement = root.getAsJsonObject("movement");
        if (!movement.has("sourceProfile")
                || !movement.get("sourceProfile").isJsonObject()) return null;
        JsonObject profile = movement.getAsJsonObject("sourceProfile");
        String adapterId = "";
        if (profile.has("spatialAdapter")
                && profile.get("spatialAdapter").isJsonObject()) {
            adapterId = getStringOr(
                    profile.getAsJsonObject("spatialAdapter"), "id", "");
        }
        return new SourceMovementProfile(
                requiredSourceUnitSpecByte131(profile),
                getIntOr(profile, "moveLevelRaw", 0),
                getIntOr(profile, "dashTypeRaw", 0),
                getIntOr(profile, "dashLevelRaw", 0),
                getIntOr(profile, "quickStepLevelRaw", 0),
                getIntOr(profile, "motivePowerRaw", 0),
                getIntOr(profile, "runCoefficientRaw", 0),
                getIntOr(profile, "boostCoefficientRaw", 0),
                getIntOr(profile, "quickStepCoefficientRaw", 0),
                getFloatOr(profile, "motionRateRaw", 0.0f),
                getIntOr(profile, "boosterIncreaseRaw", 0),
                getIntOr(profile, "boosterDecreaseRaw", 0),
                getIntOr(profile, "boostGaugeMaximumRaw", 0),
                getFloatOr(profile, "unitScaleRaw25B", 0.0f),
                getFloatOr(profile, "unitExtentRaw31E", 0.0f),
                getFloatOr(profile, "unitCollisionCenterYRaw322", 0.0f),
                getFloatOr(profile, "leaderSpeedThresholdRawFb5", 0.0f),
                getFloatOr(profile, "fangDelayExtentRaw", 0.0f),
                getFloatOr(profile, "runSpeedBlocksPerTick", 0.0f),
                getFloatOr(profile, "boostSpeedBlocksPerTick", 0.0f),
                getFloatOr(profile, "quickStepSpeedBlocksPerTick", 0.0f),
                getFloatOr(profile, "boostGaugeMaximum", 0.0f),
                getFloatOr(profile, "boostIncreasePerSecond", 0.0f),
                getFloatOr(profile, "boostDecreasePerSecond", 0.0f),
                adapterId,
                getStringOr(profile, "claimStatus", "reverse-engineering-required")
        );
    }

    private static int requiredSourceUnitSpecByte131(JsonObject profile) {
        var value=profile.get("sourceTransformIndexRaw");
        if(value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("source movement profile lacks explicit numeric UnitSpec+0x131");
        try {
            int raw=value.getAsBigDecimal().intValueExact();
            if(raw<0 || raw>255)throw new ArithmeticException("outside uint8");
            return raw;
        } catch(ArithmeticException error) {
            throw new IllegalArgumentException("source UnitSpec+0x131 must be an exact uint8",error);
        }
    }

    private static Map<Integer, CombatWeapon> parseCombatWeapons(JsonObject root) {
        Map<Integer, CombatWeapon> weapons = new LinkedHashMap<>();
        boolean sourceLinked = false;
        if (root.has("combat") && root.get("combat").isJsonObject()) {
            JsonObject combat = root.getAsJsonObject("combat");
            sourceLinked = combat.has("sourceCombat") && combat.get("sourceCombat").isJsonObject();
            if (combat.has("weaponSlots") && combat.get("weaponSlots").isJsonObject()) {
                JsonObject slots = combat.getAsJsonObject("weaponSlots");
                for (Map.Entry<String, JsonElement> entry : slots.entrySet()) {
                    if (!entry.getValue().isJsonObject()) {
                        continue;
                    }
                    try {
                        int slot = Integer.parseInt(entry.getKey());
                        weapons.put(slot, parseCombatWeapon(entry.getValue().getAsJsonObject(), requireString(root, "model")));
                    } catch (NumberFormatException ignored) {
                        // skip invalid slot keys
                    }
                }
            }
        }
        if (!sourceLinked) {
            weapons.putIfAbsent(0, defaultCombatWeapon(WeaponType.MELEE, 12.0f, 5.0f, 0, 15, 3));
            weapons.putIfAbsent(1, defaultCombatWeapon(WeaponType.RANGE, 8.0f, 30.0f, 20, 10, 1));
            weapons.putIfAbsent(2, defaultCombatWeapon(WeaponType.RANGE, 16.0f, 30.0f, 5, 40, 1));
            weapons.putIfAbsent(3, defaultCombatWeapon(WeaponType.MELEE, 24.0f, 5.0f, 1, 60, 1));
        }
        return weapons;
    }

    private static float parseCombatStaggerThreshold(JsonObject root) {
        if (root.has("combat") && root.get("combat").isJsonObject()) {
            return getFloatOr(root.getAsJsonObject("combat"), "staggerThreshold", 20.0f);
        }
        return 20.0f;
    }

    private static SourceGuardProfile parseGuardProfile(JsonObject root) {
        if (!root.has("combat") || !root.get("combat").isJsonObject()) {
            return SourceGuardProfile.provisional(50.0f);
        }
        JsonObject combat = root.getAsJsonObject("combat");
        if (!combat.has("guardProfile") || !combat.get("guardProfile").isJsonObject()) {
            return SourceGuardProfile.provisional(50.0f);
        }
        JsonObject profile = combat.getAsJsonObject("guardProfile");
        return new SourceGuardProfile(
                getIntOr(profile, "capacityRaw", 0),
                getFloatOr(profile, "capacity", 0.0f),
                getIntOr(profile, "shieldTypeRaw", 0),
                getIntOr(profile, "shieldRateRaw", 0),
                parseIntList(profile, "shieldDirectionModesRaw"),
                getStringOr(profile, "shieldId", ""),
                requireString(profile, "damageRoutingStatus"),
                requireString(profile, "directionClassificationStatus"),
                requireString(profile, "activeGuardCapacityGateStatus"),
                requireString(profile, "regenerationMode"),
                requireString(profile, "claimStatus")
        );
    }

    private static String requireString(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
            throw new IllegalArgumentException("missing required source field: " + key);
        }
        String value = object.get(key).getAsString();
        if (value.isBlank()) {
            throw new IllegalArgumentException("blank required source field: " + key);
        }
        return value;
    }

    private static int parseStunScaleClassRaw(JsonObject root) {
        if (!root.has("combat") || !root.get("combat").isJsonObject()) return -1;
        JsonObject combat = root.getAsJsonObject("combat");
        if (!combat.has("sourceCombat") || !combat.get("sourceCombat").isJsonObject()) return -1;
        return getIntOr(combat.getAsJsonObject("sourceCombat"), "stunScaleClassRaw", -1);
    }

    private static int parseSourceSightRaw(JsonObject root) {
        if (!root.has("combat") || !root.get("combat").isJsonObject()) return 0;
        JsonObject combat = root.getAsJsonObject("combat");
        if (!combat.has("sourceCombat") || !combat.get("sourceCombat").isJsonObject()) {
            return 0;
        }
        return getIntOr(combat.getAsJsonObject("sourceCombat"), "sightRaw", 0);
    }

    private static List<Integer> parseSourceSkillRefs(JsonObject root) {
        if (!root.has("combat") || !root.get("combat").isJsonObject()) return List.of();
        JsonObject combat = root.getAsJsonObject("combat");
        if (!combat.has("sourceCombat") || !combat.get("sourceCombat").isJsonObject()) {
            return List.of();
        }
        JsonObject source = combat.getAsJsonObject("sourceCombat");
        if (!source.has("skillRefs") || !source.get("skillRefs").isJsonArray()) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>();
        for (JsonElement element : source.getAsJsonArray("skillRefs")) {
            result.add(element.getAsInt());
        }
        return List.copyOf(result);
    }

    private static List<SourceUnitSkillModifier> parseSourceUnitSkillModifiers(
            JsonObject root) {
        if (!root.has("combat") || !root.get("combat").isJsonObject()) {
            return List.of();
        }
        JsonObject combat = root.getAsJsonObject("combat");
        if (!combat.has("sourceUnitSkillModifiers")
                || !combat.get("sourceUnitSkillModifiers").isJsonArray()) {
            return List.of();
        }
        java.util.ArrayList<SourceUnitSkillModifier> result = new java.util.ArrayList<>();
        for (JsonElement element : combat.getAsJsonArray("sourceUnitSkillModifiers")) {
            if (!element.isJsonObject()) continue;
            JsonObject modifier = element.getAsJsonObject();
            result.add(new SourceUnitSkillModifier(
                    getIntOr(modifier, "skillId", -1),
                    getIntOr(modifier, "activationTypeRaw", -1),
                    getIntOr(modifier, "activationValueRaw", 0),
                    getFloatOr(modifier, "beamHitReduction", 0.0f),
                    getFloatOr(modifier, "projectileHitReduction", 0.0f),
                    getFloatOr(modifier, "meleeDeliveryReduction", 0.0f),
                    getFloatOr(modifier, "rangedDeliveryReduction", 0.0f),
                    getFloatOr(modifier, "sniperDeliveryReduction", 0.0f),
                    getFloatOr(modifier, "globalDamageReduction", 0.0f),
                    getFloatOr(modifier, "stunReduction", 0.0f)));
        }
        return List.copyOf(result);
    }

    private static List<SourceAttackSkillModifier> parseSourceAttackSkillModifiers(
            JsonObject root) {
        if (!root.has("combat") || !root.get("combat").isJsonObject()) {
            return List.of();
        }
        JsonObject combat = root.getAsJsonObject("combat");
        if (!combat.has("sourceAttackSkillModifiers")
                || !combat.get("sourceAttackSkillModifiers").isJsonArray()) {
            return List.of();
        }
        ArrayList<SourceAttackSkillModifier> result = new ArrayList<>();
        for (JsonElement element : combat.getAsJsonArray("sourceAttackSkillModifiers")) {
            if (!element.isJsonObject()) continue;
            result.add(parseSourceAttackSkillModifier(element.getAsJsonObject()));
        }
        return List.copyOf(result);
    }

    public static SourceAttackSkillModifier parseSourceAttackSkillModifier(JsonObject modifier) {
        return new SourceAttackSkillModifier(
                    getIntOr(modifier, "skillId", -1),
                    getIntOr(modifier, "activationTypeRaw", -1),
                    getIntOr(modifier, "activationValueRaw", 0),
                    getIntOr(modifier, "auxProfileId", 0),
                    getFloatOr(modifier, "globalPlaybackRateAdd", 0.0f),
                    parseIntTriplet(modifier, "standardDamageAddRaw"),
                    parseIntTriplet(modifier, "alternateDamageAddRaw"),
                    parseIntTriplet(modifier, "standardRangeAddRaw"),
                    parseIntTriplet(modifier, "alternateRangeAddRaw"),
                    parseFloatTriplet(modifier, "standardReloadRateAdd"),
                    parseFloatTriplet(modifier, "alternateReloadRateAdd"),
                    parseFloatTriplet(modifier, "standardPlaybackRateAdd"),
                    parseFloatTriplet(modifier, "alternatePlaybackRateAdd"));
    }

    private static int[] parseIntTriplet(JsonObject object, String key) {
        List<Integer> values = parseIntList(object, key);
        if (values.size() != 3) {
            throw new IllegalArgumentException(key + " must contain exactly three values");
        }
        return new int[]{values.get(0), values.get(1), values.get(2)};
    }

    private static float[] parseFloatTriplet(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonArray()
                || object.getAsJsonArray(key).size() != 3) {
            throw new IllegalArgumentException(key + " must contain exactly three values");
        }
        return new float[]{
                object.getAsJsonArray(key).get(0).getAsFloat(),
                object.getAsJsonArray(key).get(1).getAsFloat(),
                object.getAsJsonArray(key).get(2).getAsFloat()
        };
    }

    private static Transformation parseTransformation(JsonObject root) {
        if (!root.has("transformation") || !root.get("transformation").isJsonObject()) {
            return null;
        }
        JsonObject object = root.getAsJsonObject("transformation");
        return new Transformation(
                getStringOr(object, "targetUnitId", ""),
                getStringOr(object, "directionality", "unknown"),
                getBooleanOr(object, "reciprocal", false),
                getBooleanOr(object, "targetPackaged", false),
                getBooleanOr(object, "weaponSetChanges", false),
                getBooleanOr(object, "hpPreserved", false),
                parseIntList(object, "sourceWeaponRefs"),
                parseIntList(object, "targetWeaponRefs"),
                getStringOr(object, "claimStatus", "reverse-engineering-required"),
                getStringOr(object, "runtimeStatus", "adaptation-required"),
                getStringOr(object, "activationTimelineStatus", "reverse-engineering-required"),
                getIntOr(object, "sourceTransformIndexRaw", 0),
                getIntOr(object, "targetTransformIndexRaw", 0),
                getStringOr(object, "animationAction", "swap01"),
                getStringOr(object, "animationCarrierUnitId", ""),
                getStringOr(object, "animationCarrierModelId", ""),
                getStringOr(object, "animationId", ""),
                getIntOr(object, "sourceAnimationTicks20", 0),
                getStringOr(object, "commitMode", "animation-complete-event"),
                getIntOr(object, "commitTick20", 0),
                getStringOr(object, "earlyExitPolicy", "reverse-engineering-required"),
                getStringOr(object, "activeInputPolicy", "reverse-engineering-required"),
                getIntOr(object, "fixedRecoveryTicks", -1),
                getStringOr(object, "terminalMovementState", "reverse-engineering-required"),
                parseStringList(object, "acceptedMovementConsumers"),
                getStringOr(object, "reciprocalReentryPolicy",
                        "reverse-engineering-required"),
                getStringOr(object, "oneWayReentryPolicy",
                        "reverse-engineering-required"),
                getIntOr(object, "targetRequestConditionRaw", -1),
                getStringOr(object, "requestConditionPolicy",
                        "reverse-engineering-required"),
                getStringOr(object, "specialRequestGate",
                        "reverse-engineering-required"),
                getIntOr(object, "localReadyThresholdSourceUpdates", -1),
                getIntOr(object, "localReadyAfterSourceUpdates", -1),
                getIntOr(object, "localReadyMinecraftTicks20", -1),
                getBooleanOr(object, "resetsLocalReadyOnAccept", true),
                getStringOr(object, "animationResolutionStatus",
                        "source-action-missing-from-form-pair"),
                getStringOr(object, "runtimePolicy",
                        "fail-closed-source-animation-missing")
        );
    }

    private static ServerRushProfile parseServerRushProfile(JsonObject root) {
        if (!root.has("alternateCombatProfiles")
                || !root.get("alternateCombatProfiles").isJsonObject()) return null;
        JsonObject profiles = root.getAsJsonObject("alternateCombatProfiles");
        if (!profiles.has("serverRush") || !profiles.get("serverRush").isJsonObject()) {
            return null;
        }
        JsonObject profile = profiles.getAsJsonObject("serverRush");
        if (!profile.has("serverRushWeapon")
                || !profile.get("serverRushWeapon").isJsonObject()) return null;
        JsonObject weapon = profile.getAsJsonObject("serverRushWeapon");
        return new ServerRushProfile(
                getStringOr(profile, "profileId", ""),
                getIntOr(weapon, "weaponId", -1),
                getStringOr(weapon, "name", ""),
                getIntOr(weapon, "hitTypeRaw", -1),
                getIntOr(weapon, "damageRaw", 0),
                getIntOr(weapon, "rangeRaw", 0),
                getFloatOr(weapon, "attackSpeedRaw", 0.0f),
                getIntOr(weapon, "ammo", 0),
                getIntOr(weapon, "cooldownRaw", 0),
                getIntOr(weapon, "reloadRaw", 0),
                getIntOr(weapon, "maxCombo", 1),
                getIntOr(weapon, "pushTypeRaw", 0),
                getIntOr(weapon, "pushDistanceRaw", 0),
                getIntOr(weapon, "stunBaseRaw", 0),
                getIntOr(weapon, "stunFinalRaw", 0),
                getIntOr(profile, "currentClientKey4WeaponId", 0),
                getStringOr(profile, "currentClientKey4DeliveryKind", "unresolved"),
                parseClientRushPresentation(profile),
                getStringOr(profile, "sourceSnapshot", ""),
                getStringOr(profile, "runtimePolicy", ""),
                getStringOr(profile, "claimStatus", "reverse-engineering-required"));
    }

    private static ClientRushPresentation parseClientRushPresentation(JsonObject profile) {
        if (!profile.has("clientPresentation")
                || !profile.get("clientPresentation").isJsonObject()) return null;
        JsonObject presentation = profile.getAsJsonObject("clientPresentation");
        List<String> actionNames = new ArrayList<>();
        if (presentation.has("actionNames")
                && presentation.get("actionNames").isJsonArray()) {
            for (JsonElement value : presentation.getAsJsonArray("actionNames")) {
                actionNames.add(value.getAsString());
            }
        }
        Map<String, String> animations = new LinkedHashMap<>();
        if (presentation.has("animations")
                && presentation.get("animations").isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry
                    : presentation.getAsJsonObject("animations").entrySet()) {
                animations.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return new ClientRushPresentation(
                getStringOr(presentation, "sourceSnapshot", ""),
                getBooleanOr(presentation, "unitKey4AssignmentExact", false),
                getBooleanOr(presentation, "identityAliasVerified", false),
                getIntOr(presentation, "clientCarrierUnitId", -1),
                getStringOr(presentation, "modelId", ""),
                getIntOr(presentation, "weaponId", -1),
                getFloatOr(presentation, "attackSpeedRaw", 0.0f),
                actionNames,
                animations,
                parseIntMap(presentation, "sourceAnimationFrames"),
                parseIntMap(presentation, "sourceAnimationTicks20"),
                parseFloatMap(
                        presentation, "sourceAnimationPlaybackRateEndpointAdapter"),
                parseSourcePlaybackSegments(presentation, "sourceDynamicPlayback"),
                getStringOr(presentation, "muzzleEffectPath", ""),
                getStringOr(presentation, "impactEffectPath", ""),
                getFloatOr(presentation, "effectScaleRaw", 0.0f),
                getStringOr(presentation, "soundPath", ""),
                getStringOr(presentation, "secondarySoundPath", ""),
                getFloatOr(presentation, "collisionForwardRaw", 0.0f),
                getFloatOr(presentation, "collisionVerticalRaw", 0.0f),
                getFloatOr(presentation, "collisionRadiusRaw", 0.0f),
                getStringOr(presentation, "claimStatus", "reverse-engineering-required"));
    }

    private static Map<String, List<SourcePlaybackSegment>> parseSourcePlaybackSegments(
            JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonObject()) return Map.of();
        Map<String, List<SourcePlaybackSegment>> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : object.getAsJsonObject(key).entrySet()) {
            if (!entry.getValue().isJsonArray()) continue;
            List<SourcePlaybackSegment> segments = new ArrayList<>();
            for (JsonElement element : entry.getValue().getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                JsonObject segment = element.getAsJsonObject();
                segments.add(new SourcePlaybackSegment(
                        getIntOr(segment, "firstFrame", -1),
                        getIntOr(segment, "endFrameExclusive", -1),
                        getFloatOr(segment, "playRate", 0.0f)));
            }
            result.put(entry.getKey(), List.copyOf(segments));
        }
        return Map.copyOf(result);
    }

    private static boolean getBooleanOr(JsonObject obj, String key, boolean defaultValue) {
        return obj.has(key) && !obj.get(key).isJsonNull()
                ? obj.get(key).getAsBoolean() : defaultValue;
    }

    private static List<Integer> parseIntList(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonArray()) {
            return List.of();
        }
        java.util.ArrayList<Integer> result = new java.util.ArrayList<>();
        for (JsonElement element : object.getAsJsonArray(key)) {
            if (element.isJsonPrimitive()) {
                result.add(element.getAsInt());
            }
        }
        return result;
    }

    private static CombatWeapon parseCombatWeapon(JsonObject object, String modelId) {
        WeaponType type = WeaponType.fromId(getStringOr(object, "type", "melee"));
        WeaponRank rank = WeaponRank.fromId(getStringOr(object, "rank", "C"));
        float damage = getFloatOr(object, "damage", type.isMelee() ? 12.0f : 8.0f);
        float range = getFloatOr(object, "range", type.isMelee() ? 5.0f : 30.0f);
        int ammo = getIntOr(object, "ammo", type.isMelee() ? 0 : 10);
        int cooldownTicks = getIntOr(object, "cooldownTicks", type.isMelee() ? 15 : 10);
        int reloadTimeTicks = getIntOr(object, "reloadTimeTicks", 0);
        int comboMax = getIntOr(object, "comboMax", type.isMelee() ? 3 : 1);
        int sourceWeaponId = getIntOr(object, "sourceWeaponId", -1);
        String sourceDispatchStatus = getStringOr(object, "sourceDispatchStatus", "adaptation-open");
        String sourceDamageAdapter = getStringOr(object, "sourceDamageAdapter", "adaptation-open");
        int sourceHitTypeRaw = getIntOr(object, "sourceHitTypeRaw", -1);
        WeaponHitType hitType = WeaponHitType.fromId(getStringOr(object, "sourceHitType", "unknown"));
        WeaponDeliveryKind deliveryKind = WeaponDeliveryKind.fromId(
                getStringOr(object, "sourceDeliveryKind", "unresolved"));
        SpecialAttackFamily specialAttackFamily = SpecialAttackFamily.fromId(
                getStringOr(object, "sourceSpecialAttackFamily", "none"));
        WeaponSourceProfile sourceProfile = parseWeaponSourceProfile(object);
        if (object.has("sourceRuntimeFields") && object.get("sourceRuntimeFields").isJsonObject()
                && object.getAsJsonObject("sourceRuntimeFields").has("rangeRaw")) {
            // Native RangeSize drives rays and missile travel in the same world units as Sight.
            range = dev.capsulearena.combat.ArenaCombatSpatialAdapter.toMinecraftRange(sourceProfile.rangeRaw());
        }
        String sourceDeliveryRefinementStatus = getStringOr(
                object, "sourceDeliveryRefinementStatus", "reverse-engineering-required");
        Map<String, String> animations = new LinkedHashMap<>();
        if (object.has("animations") && object.get("animations").isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject("animations").entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    animations.put(entry.getKey(), entry.getValue().getAsString());
                }
            }
        }
        Map<String, Integer> sourceAnimationTicks = parseIntMap(
                object, "sourceAnimationTicks20");
        Map<String, Integer> sourceAnimationFrames = parseIntMap(
                object, "sourceAnimationFrames");
        Map<String, Float> sourceAnimationPlaybackRates = parseFloatMap(
                object, "sourceAnimationPlaybackRate");
        Map<String, Integer> sourceReleaseTicks = parseIntMap(
                object, "sourceReleaseTicks20");
        Map<String, Integer> sourceReleaseFrames = parseIntMap(
                object, "sourceReleaseFrames");
        List<String> sourceObsSoundTokens = parseStringList(
                object, "sourceObsSoundTokens");
        Map<String,String> sourceObsActions=parseTimelineStringMap(object,"bindingObsAction");
        Map<String,String> sourceAnimationCarrierModels=parseTimelineStringMap(object,"animationCarrierModelId");
        List<String> sourceAttackActionNames=new ArrayList<>();
        if(object.has("sourceAttackActionNames")&&object.get("sourceAttackActionNames").isJsonArray()) {
            for(var action:object.getAsJsonArray("sourceAttackActionNames"))sourceAttackActionNames.add(action.getAsString());
        }
        SourceSwordLightTimeline sourceSwordLightTimeline =
                parseSourceSwordLightTimeline(object);
        int sourceScriptPostSequenceHoldTicks20 =
                parseSourceScriptPostSequenceHoldTicks20(object);
        var weapon = new CombatWeapon(type, rank, damage, range, ammo, cooldownTicks,
                reloadTimeTicks, comboMax,
                animations, sourceAnimationTicks, sourceAnimationFrames,
                sourceAnimationPlaybackRates,
                dev.capsulearena.combat.SourceActionControlRegistry.bind(modelId, animations, sourceObsActions, sourceAnimationCarrierModels),
                sourceReleaseTicks, sourceReleaseFrames,
                sourceObsSoundTokens,
                sourceObsActions,sourceAnimationCarrierModels,sourceAttackActionNames,
                sourceSwordLightTimeline,
                sourceScriptPostSequenceHoldTicks20,
                dev.capsulearena.combat.SourceScriptAnimationGate.fromWeapon(object),
                sourceWeaponId,
                sourceDispatchStatus, sourceDamageAdapter,
                hitType, sourceHitTypeRaw, deliveryKind, specialAttackFamily,
                sourceProfile,
                sourceDeliveryRefinementStatus,getBooleanOr(object,"sourceSniperScopeDeclared",false));
        if (object.has("chargeStageWeaponSlots") && object.get("chargeStageWeaponSlots").isJsonObject()) {
            for (var entry : object.getAsJsonObject("chargeStageWeaponSlots").entrySet()) {
                var stage = parseCombatWeapon(entry.getValue().getAsJsonObject(), modelId);
                if (stage.getSourceWeaponId() != Integer.parseInt(entry.getKey()))
                    throw new IllegalArgumentException("charge stage slot " + entry.getKey() + " names another weapon");
                weapon.chargeStageWeapons.put(stage.getSourceWeaponId(), stage);
            }
        }
        return weapon;
    }

    private static CombatWeapon defaultCombatWeapon(WeaponType type, float damage, float range,
                                                    int ammo, int cooldownTicks, int comboMax) {
        return new CombatWeapon(type, WeaponRank.C, damage, range, ammo, cooldownTicks, 0, comboMax,
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),List.of(),Map.of(),Map.of(),List.of(),
                SourceSwordLightTimeline.NONE, 0, dev.capsulearena.combat.SourceScriptAnimationGate.NONE, -1,
                "adaptation-open", "adaptation-open",
                WeaponHitType.UNKNOWN, -1, WeaponDeliveryKind.UNRESOLVED,
                SpecialAttackFamily.NONE,
                WeaponSourceProfile.UNRESOLVED,
                "reverse-engineering-required",false);
    }

    private static SourceSwordLightTimeline parseSourceSwordLightTimeline(
            JsonObject weapon) {
        if (!weapon.has("sourceScriptSwordLightTimeline")
                || !weapon.get("sourceScriptSwordLightTimeline").isJsonObject()) {
            return SourceSwordLightTimeline.NONE;
        }
        JsonObject timeline = weapon.getAsJsonObject(
                "sourceScriptSwordLightTimeline");
        String runtimeStatus = getStringOr(timeline, "runtimeStatus", "");
        String claimStatus = getStringOr(timeline, "claimStatus", "");
        if (!"source-literal-script-controls-and-post-hold-consumed".equals(
                runtimeStatus)
                || !"literal-scp-control-flow-and-native-timer-runtime-ready".equals(
                claimStatus)) {
            throw new IllegalArgumentException(
                    "untrusted source sword-light timeline status");
        }
        List<SourceSwordLightTimeline.Event> events = new ArrayList<>();
        if (timeline.has("events") && timeline.get("events").isJsonArray()) {
            for (JsonElement element : timeline.getAsJsonArray("events")) {
                if (!element.isJsonObject()) {
                    throw new IllegalArgumentException(
                            "source sword-light event must be an object");
                }
                JsonObject event = element.getAsJsonObject();
                String operation = getStringOr(event, "operation", "");
                boolean playing = switch (operation) {
                    case "play" -> true;
                    case "stop" -> false;
                    default -> throw new IllegalArgumentException(
                            "unknown source sword-light operation: " + operation);
                };
                events.add(new SourceSwordLightTimeline.Event(
                        playing,
                        SourceSwordLightTimeline.Timing.fromSource(
                                getStringOr(event, "timing", "")),
                        getIntOr(event, "actionIndex", -1),
                        getIntOr(event, "delayTicks20", -1),
                        getIntOr(event, "delayMs", -1),
                        getIntOr(event, "actionCallPc", -1),
                        getIntOr(event, "controlCallPc", -1),
                        getStringOr(event, "sourceAction", "")));
            }
        }
        if (events.isEmpty()) {
            throw new IllegalArgumentException(
                    "declared source sword-light timeline has no events");
        }
        return new SourceSwordLightTimeline(
                events,
                getIntOr(timeline, "postSequenceHoldTicks20", 0),
                getIntOr(timeline, "postSequenceHoldMs", 0),
                claimStatus);
    }

    private static int parseSourceScriptPostSequenceHoldTicks20(
            JsonObject weapon) {
        if (!weapon.has("sourceScriptExecutionTimeline")
                || !weapon.get("sourceScriptExecutionTimeline").isJsonObject()) {
            return 0;
        }
        JsonObject timeline = weapon.getAsJsonObject(
                "sourceScriptExecutionTimeline");
        String runtimeStatus = getStringOr(timeline, "runtimeStatus", "");
        if ("source-native-null-actions-and-camera-vm-consumed".equals(
                runtimeStatus)) {
            if (!"literal-scp-post-animation-native-timer-runtime-ready".equals(
                    getStringOr(timeline, "claimStatus", ""))
                    || !weapon.has("sourceScriptNativeNullRuntime")
                    || !weapon.get("sourceScriptNativeNullRuntime").isJsonObject()) {
                throw new IllegalArgumentException(
                        "untrusted source native-null script timeline");
            }
            JsonObject nativeRuntime = weapon.getAsJsonObject(
                    "sourceScriptNativeNullRuntime");
            if (!"current-client-null-handle-load-proven-cinematic-caller-open".equals(
                    getStringOr(nativeRuntime, "claimStatus", ""))
                    || getIntOr(nativeRuntime, "luaReturnCount", -1) != 0
                    || !getBooleanOr(nativeRuntime,
                    "scriptContinuesAfterChangeAnim", false)
                    || getBooleanOr(nativeRuntime,
                    "waitsForMissingAnimationDuration", true)
                    || !"compatibility-script-and-camera-without-surrogate-animation-or-duration"
                    .equals(getStringOr(nativeRuntime, "minecraftPolicy", ""))) {
                throw new IllegalArgumentException(
                        "source native-null script runtime contract drift");
            }
            // Compatibility-only 60 Hz callback schedule; native map caller is open.
            // No absent ANI duration may be synthesized into the 20 TPS attack FSM.
            return 0;
        }
        if (!"source-literal-script-post-animation-hold-consumed".equals(
                runtimeStatus)
                || !"literal-scp-post-animation-native-timer-runtime-ready".equals(
                getStringOr(timeline, "claimStatus", ""))
                || getIntOr(timeline, "postSequenceHoldMs", -1) != 250
                || getIntOr(timeline, "postSequenceHoldTicks20", -1) != 5) {
            throw new IllegalArgumentException(
                    "untrusted source script post-animation timeline");
        }
        return 5;
    }

    private static WeaponSourceProfile parseWeaponSourceProfile(JsonObject weapon) {
        if (!weapon.has("sourceRuntimeFields")
                || !weapon.get("sourceRuntimeFields").isJsonObject()) {
            return WeaponSourceProfile.UNRESOLVED;
        }
        JsonObject source = weapon.getAsJsonObject("sourceRuntimeFields");
        return new WeaponSourceProfile(
                getIntOr(source, "attackStyleRaw", 0),
                getIntOr(source, "rangeTypeRaw", 0),
                getIntOr(source, "speedRateRaw", 0),
                getIntOr(source, "rangeRaw", 0),
                getIntOr(source, "extraAttackTypeRaw", 0),
                getIntOr(source, "specialFeatureId", 0),
                getStringOr(source, "meleeTrackingStartAction", ""),
                getStringOr(source, "meleeTrackingLoopAction", ""),
                getFloatOr(source, "meleeTrackingFactorRaw", 0.0f),
                getFloatOr(source, "attackSpeedRate", 0.0f),
                getIntOr(source, "reloadThresholdRaw", 0),
                getIntOr(source, "knockbackRaw", 0),
                getIntOr(source, "cooldownRaw", 0),
                getIntOr(source, "hurtTypeRaw", 0),
                getIntOr(source, "stunBaseRaw", 0),
                getIntOr(source, "stunFinalRaw", 0),
                getIntOr(source, "pierce", 0),
                getIntOr(source, "pierceRate", 0),
                getIntOr(source, "movingShot", 0),
                getFloatOr(source, "collisionWidthRaw", 0.0f),
                getFloatOr(source, "collisionHeightRaw", 0.0f),
                getFloatOr(source, "collisionRadiusRaw", 0.0f),
                getStringOr(source, "meleeCollisionNodeNames", ""),
                getStringOr(source, "muzzleEffectPath", ""),
                getStringOr(source, "impactEffectPath", ""),
                getStringOr(source, "soundPath", ""),
                getStringOr(source, "secondarySoundPath", ""),
                getStringOr(source, "rangedScriptFunction", ""),
                getStringOr(source, "specialRangedScriptFunction", ""),
                getIntOr(source, "projectileInitRaw", 0),
                getStringOr(source, "projectileInitFunction", ""),
                getStringOr(source, "projectileInitializerScript", ""),
                parseDoubleMap(source, "projectileInitializerParameters"),
                getStringOr(source, "projectileModelPath", ""),
                getFloatOr(source, "projectileScaleRaw", 1.0f),
                getStringOr(source, "weaponHudTexturePath", ""),
                getStringOr(source, "weaponHudSelectedTexturePath", ""),
                getStringOr(source, "projectileTexturePath", ""),
                getFloatOr(source, "projectileVisualScaleRaw", 0.0f),
                getIntOr(source, "projectileVisualLifetimeMsRaw", 0),
                getIntOr(source, "projectileVisualFlag42Raw", 0),
                getIntOr(source, "projectileVisualFlag43Raw", 0),
                getStringOr(source, "projectileTrailTexturePath", ""),
                getFloatOr(source, "projectileTrailSizeRaw", 0.0f),
                parseStringList(source, "actorNodes"),
                getStringOr(source, "actorNodeStatus", "not-applicable"),
                parseProjectileSubWeaponProfile(source),
                getStringOr(source, "claimStatus", "reverse-engineering-required"));
    }

    private static ProjectileSubWeaponProfile parseProjectileSubWeaponProfile(JsonObject source) {
        if (!source.has("projectileSubWeapon")
                || !source.get("projectileSubWeapon").isJsonObject()) {
            return ProjectileSubWeaponProfile.UNRESOLVED;
        }
        JsonObject sub = source.getAsJsonObject("projectileSubWeapon");
        return new ProjectileSubWeaponProfile(
                getIntOr(sub, "weaponId", -1),
                getIntOr(sub, "attackStyleRaw", 0),
                getIntOr(sub, "rangeTypeRaw", 0),
                getIntOr(sub, "damageRaw", 0),
                getIntOr(sub, "speedRateRaw", 0),
                getIntOr(sub, "rangeRaw", 0),
                getIntOr(sub, "knockbackRaw", 0),
                getIntOr(sub, "hurtTypeRaw", 0),
                getIntOr(sub, "stunBaseRaw", 0),
                getIntOr(sub, "stunFinalRaw", 0),
                WeaponHitType.fromId(getStringOr(sub, "hitType", "unknown")),
                WeaponDeliveryKind.fromId(getStringOr(sub, "deliveryKind", "unresolved")),
                getFloatOr(sub, "collisionWidthRaw", 0.0f),
                getFloatOr(sub, "collisionHeightRaw", 0.0f),
                getFloatOr(sub, "collisionRadiusRaw", 0.0f),
                getStringOr(sub, "muzzleEffectPath", ""),
                getStringOr(sub, "impactEffectPath", ""),
                getStringOr(sub, "projectileInitFunction", ""),
                getStringOr(sub, "projectileInitializerScript", ""),
                parseDoubleMap(sub, "projectileInitializerParameters"),
                getStringOr(sub, "projectileModelPath", ""),
                getFloatOr(sub, "projectileScaleRaw", 1.0f),
                getStringOr(sub, "projectileTexturePath", ""),
                getFloatOr(sub, "projectileVisualScaleRaw", 0.0f),
                getIntOr(sub, "projectileVisualLifetimeMsRaw", 0),
                getIntOr(sub, "projectileVisualFlag42Raw", 0),
                getIntOr(sub, "projectileVisualFlag43Raw", 0),
                getStringOr(sub, "projectileTrailTexturePath", ""),
                getFloatOr(sub, "projectileTrailSizeRaw", 0.0f),
                getStringOr(sub, "claimStatus", "reverse-engineering-required"));
    }

    private static Map<String, Double> parseDoubleMap(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonObject()) return Map.of();
        Map<String, Double> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject(key).entrySet()) {
            if (entry.getValue().isJsonPrimitive()) {
                var prim = entry.getValue().getAsJsonPrimitive();
                if (prim.isNumber()) {
                    result.put(entry.getKey(), prim.getAsDouble());
                } else if (prim.isBoolean()) {
                    result.put(entry.getKey(), prim.getAsBoolean() ? 1.0 : 0.0);
                }
            }
        }
        return result;
    }

    private static Map<String, Integer> parseIntMap(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonObject()) return Map.of();
        Map<String, Integer> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject(key).entrySet()) {
            if (entry.getValue().isJsonPrimitive()
                    && entry.getValue().getAsJsonPrimitive().isNumber()) {
                result.put(entry.getKey(), entry.getValue().getAsInt());
            }
        }
        return result;
    }

    private static Map<String, Float> parseFloatMap(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonObject()) return Map.of();
        Map<String, Float> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject(key).entrySet()) {
            if (entry.getValue().isJsonPrimitive()
                    && entry.getValue().getAsJsonPrimitive().isNumber()) {
                float value = entry.getValue().getAsFloat();
                if (Float.isFinite(value) && value > 0.0f) {
                    result.put(entry.getKey(), value);
                }
            }
        }
        return result;
    }

    private static Map<String,String> parseTimelineStringMap(JsonObject object,String member) {
        if(!object.has("sourceActionTimeline")||!object.get("sourceActionTimeline").isJsonObject())return Map.of();
        Map<String,String> result=new LinkedHashMap<>();
        for(var entry:object.getAsJsonObject("sourceActionTimeline").entrySet()) {
            if(!entry.getValue().isJsonObject())continue;
            JsonObject timeline=entry.getValue().getAsJsonObject();
            if(timeline.has(member)&&timeline.get(member).isJsonPrimitive()) {
                String value=timeline.get(member).getAsString();if(!value.isBlank())result.put(entry.getKey(),value);
            }
        }
        return result;
    }

    private static List<String> parseStringList(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonArray()) return List.of();
        java.util.ArrayList<String> result = new java.util.ArrayList<>();
        for (JsonElement element : object.getAsJsonArray(key)) {
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                result.add(element.getAsString());
            }
        }
        return result;
    }

    private static Map<String, ResourceLocation> parseResourceLocationMap(JsonObject root, String key) {
        Map<String, ResourceLocation> resources = new LinkedHashMap<>();
        if (root.has(key) && root.get(key).isJsonObject()) {
            JsonObject object = root.getAsJsonObject(key);
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    resources.put(entry.getKey(), toLocation(entry.getValue().getAsString()));
                }
            }
        }
        return resources;
    }

    private static void flattenJson(String prefix, JsonElement element, Map<String, String> output) {
        if (element == null || element.isJsonNull()) {
            return;
        }
        if (element.isJsonPrimitive()) {
            output.put(prefix, element.getAsString());
            return;
        }
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                String key = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
                flattenJson(key, entry.getValue(), output);
            }
            return;
        }
        if (element.isJsonArray()) {
            int index = 0;
            for (JsonElement child : element.getAsJsonArray()) {
                flattenJson(prefix + "." + index, child, output);
                index++;
            }
        }
    }

    private static void putResource(Map<String, ResourceLocation> resources, String outputKey,
                                    JsonObject object, String jsonKey) {
        if (object.has(jsonKey) && object.get(jsonKey).isJsonPrimitive()) {
            resources.put(outputKey, toLocation(object.get(jsonKey).getAsString()));
        }
    }

    private static ResourceLocation toLocation(String value) {
        String normalized = value.toLowerCase(Locale.ROOT);
        int separator = normalized.indexOf(':');
        if (separator > 0) {
            return ResourceLocation.fromNamespaceAndPath(
                    normalized.substring(0, separator),
                    normalized.substring(separator + 1));
        }
        return ResourceLocation.fromNamespaceAndPath(MODID, normalized);
    }
}
