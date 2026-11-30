package dev.capsulearena.entity;

import dev.capsulearena.network.PilotAutoLockPayload.Direction;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.PlayerRideableJumping;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.combat.AttackFSM;
import dev.capsulearena.combat.SourceWeaponBank;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.ModSounds;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.combat.SpecialAttackFamily;
import dev.capsulearena.combat.SpecialAttackPhase;
import dev.capsulearena.combat.SpecialAttackSession;
import dev.capsulearena.combat.SourceMapWeaponVolume;
import dev.capsulearena.combat.SourceHitReactionProfile;
import dev.capsulearena.combat.SourceMeleeCollision;
import dev.capsulearena.combat.SourceLoadedTerrainClip;
import dev.capsulearena.combat.SourceOwnerAxisMotionLedger;
import dev.capsulearena.combat.SourceMeleeTrackingRuntime;
import dev.capsulearena.combat.HitMaterialResistanceRuntime;
import dev.capsulearena.combat.SourceEquipmentSkillRegistry;
import dev.capsulearena.combat.SourceAttackRandom;
import dev.capsulearena.combat.SourceAttackSkillModifier;
import dev.capsulearena.combat.SourceCrtRandomStreams;
import dev.capsulearena.combat.SourceUnitSkillModifier;
import dev.capsulearena.combat.SourceUnitSkillActivation;
import dev.capsulearena.combat.SourceUnitSkillStats;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.combat.SourceShieldDamageRouter;
import dev.capsulearena.combat.SourceSpSystem;
import dev.capsulearena.combat.SourceStealthRuntime;
import dev.capsulearena.combat.SourceAmmoConsumption;
import dev.capsulearena.combat.SourceFunnelLinkedTargetRuntime;
import dev.capsulearena.combat.SourceCombatOriginRuntime;
import dev.capsulearena.combat.SourceCombatItemRegistry;
import dev.capsulearena.combat.SourceFatalAttackPower;
import dev.capsulearena.combat.SourceCombatItemMode;
import dev.capsulearena.combat.SourceCombatItemWeaponRuntime;
import dev.capsulearena.combat.SourceCombatItemHealthRuntime;
import dev.capsulearena.combat.SourceCombatItemWarpRuntime;
import dev.capsulearena.combat.SourceFakeFunnelSpecialRegistry;
import dev.capsulearena.combat.FunnelRuntime;
import dev.capsulearena.combat.RemoteMeleeRuntime;
import dev.capsulearena.combat.RushRuntime;
import dev.capsulearena.combat.ArenaCombatSpatialAdapter;
import dev.capsulearena.combat.ArenaTimebase;
import dev.capsulearena.combat.WeaponSourceProfile;
import dev.capsulearena.combat.ProjectileSubWeaponProfile;
import dev.capsulearena.data.ArenaStatAdapter;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.combat.SourceNamedMissileProfile;
import dev.capsulearena.combat.SourceRangedPreparationPose;
import dev.capsulearena.combat.WeaponRank;
import dev.capsulearena.combat.WeaponSlot;
import dev.capsulearena.combat.WeaponType;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.data.UnitType;
import dev.capsulearena.movement.InputState;
import dev.capsulearena.movement.KnockbackCalculator;
import dev.capsulearena.movement.MovementFSM;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpCurve;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.movement.SourceCustomMovementSkillRegistry;
import dev.capsulearena.movement.SourceCustomGaugeRegistry;
import dev.capsulearena.movement.SourceGaugeRuntime;
import dev.capsulearena.movement.SourceSpeedMultiplierRuntime;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Generic original unit entity — a rideable mech with boost/dash/hover/flight.
 * <p>
 * The unit type is determined by the {@link #UNIT_ID} synched data field, which
 * references a {@link UnitDefinition} loaded from the resource pack. All visual
 * assets (model, texture, animations) and gameplay stats are driven by the definition.
 * <p>
 * Implements {@link PlayerRideableJumping} so the client's space-bar input is
 * forwarded to the server via {@link #handleStartJump} / {@link #handleStopJump}.
 */
public class UnitEntity extends Mob implements PlayerRideableJumping {
    private static boolean clientCombatTestsEnabled() {
        // Integrated-server tests share the physical client's observers. A dedicated server cannot load them.
        return net.neoforged.fml.loading.FMLEnvironment.dist.isClient()
                && Boolean.getBoolean("capsulearena.tests.enabled");
    }

    // =========================================================================
    // Synched data keys
    // =========================================================================
    // These fields are automatically replicated server -> client by MC's
    // SynchedEntityData system. Each one is sent in the entity spawn packet
    // and again whenever its value changes on the server.
    //
    // BOOST_GAUGE:     client needs it for HUD rendering (BoostHudOverlay)
    // MOVEMENT_STATE:  client needs it for animation selection + VFX triggers
    // MOVEMENT_DIRECTION: client needs stable directional animation selection
    // WEAPON_SLOT:     client needs it for weapon mesh visibility toggling
    // UNIT_ID:         client needs it to resolve model/texture/animation assets
    // ATTACK_STATE:    client needs it for attack animation selection
    // =========================================================================

    private static final EntityDataAccessor<Float> BOOST_GAUGE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> SOURCE_SP_CURRENT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SOURCE_ACTIVE_UNIT_SKILLS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> SOURCE_ACTIVE_UNIT_SKILL_MASK =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** The charge record whose start effect and status are attached (0: none). */
    private static final EntityDataAccessor<Integer> SOURCE_CHARGE_ATTACHED_RECORD =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SP_REPORTED_DAMAGE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SP_REPORTED_GAIN_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SP_REPORTED_PACKET_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SP_RECEIVED_DAMAGE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SP_RECEIVED_BASE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SP_RECEIVED_GAIN_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SPECIAL_SP_BEFORE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SPECIAL_SP_AFTER =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SPECIAL_SP_CONSUME_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MAP_SP_CLEAR_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MAP_SP_CLEAR_BEFORE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MAP_SP_CLEAR_AFTER =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Integer> MOVEMENT_STATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Integer> MOVEMENT_DIRECTION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MOVEMENT_FSM_STATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MOVEMENT_BOOST_DIRECTION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> MOVEMENT_BOOST_END_NO_ANI =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> ORDINARY_JUMP_DISPLAY =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Source CUnit+0xDD7 DiveControl held flag, replicated for remote VFX. */
    private static final EntityDataAccessor<Boolean> SOURCE_DIVE_INPUT_HELD =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    // Adapter-owned boundaries, not guessed native UNIT/ship fields. Current
    // simplified MC world instantiates no type10 ship-config slots and exposes
    // no DD8 ship-trigger channel. Future providers must mark admission first.
    private static final EntityDataAccessor<Boolean> SOURCE_SHIP_CONFIG_ADMITTED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SOURCE_SHIP_TRIGGER_ADMITTED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SOURCE_NATIVE_CARRIER_ADMITTED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_REMAIN =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> SOURCE_COMBAT_ITEM_HUD_FRACTION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> SOURCE_COMBAT_ITEM_SELECTED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_ACTION_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_USE_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_APPLICATION_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> SOURCE_COMBAT_ITEM_ACTION_START_TICK =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_ACTION_UPDATES =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SOURCE_COMBAT_ITEM_TARGET =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> LAST_SOURCE_COMBAT_ITEM_EFFECT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> LAST_SOURCE_COMBAT_ITEM_WARP_SLOT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SOURCE_COMBAT_ITEM_WARP_RANDOM =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> LAST_SOURCE_COMBAT_ITEM_WARP_X_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> LAST_SOURCE_COMBAT_ITEM_WARP_Y_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> LAST_SOURCE_COMBAT_ITEM_WARP_Z_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_WARP_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_STATUS_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_COMBAT_ITEM_STATUS_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SOURCE_COMBAT_ITEM_STATUSES =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);

    private static final EntityDataAccessor<Integer> WEAPON_SLOT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> SOURCE_WEAPON_SELECTION_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.LONG);

    private static final EntityDataAccessor<String> UNIT_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    // Test-only acknowledgement, deliberately not persisted across world reloads.
    private static final EntityDataAccessor<Integer> TEST_FIXTURE_GENERATION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> CAMERA_INPUT_ENABLED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> CAMERA_INPUT_SCALE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> CAMERA_INPUT_DISABLE_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CAMERA_SCOPE_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> CAMERA_SCOPED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> MAP_ATTACK_POINT_COUNT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MAP_TRACE_ENTITY_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private ArenaProjectileEntity sourceMapTrace;
    private final List<Integer> sourceMapLastVictims=new ArrayList<>();
    private static final EntityDataAccessor<Integer> MAP_DAMAGE_PULSE_COUNT =
            SynchedEntityData.defineId(UnitEntity.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MAP_DAMAGE_HIT_COUNT =
            SynchedEntityData.defineId(UnitEntity.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MAP_CLEAR_QUERY_COUNT =
            SynchedEntityData.defineId(UnitEntity.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> MAP_STOP_SEEN =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private final dev.capsulearena.client.camera.SourceCameraInputState cameraInputState =
            new dev.capsulearena.client.camera.SourceCameraInputState();
    private static final EntityDataAccessor<String> SOURCE_CUSTOM_MOVEMENT_LOADOUT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Blank is not evidence of an empty loadout until the server declares it. */
    private static final EntityDataAccessor<Boolean> SOURCE_CUSTOM_LOADOUT_OBSERVED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SOURCE_SIDE_INPUTS_OBSERVED =
            SynchedEntityData.defineId(UnitEntity.class,EntityDataSerializers.BOOLEAN);
    /** Explicit pre-battle equipment skill carried by original CUnit+0xAC8. */
    private static final EntityDataAccessor<Integer> SOURCE_EQUIPMENT_SKILL_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** Server-authored OBJ_MSG_SET/CLEAR_LEADER state at CUnit+0x2F50. */
    private static final EntityDataAccessor<Boolean> SOURCE_LEADER =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    /** CUnit+0x2EEC and CUnitAttackFSM+0x990, synchronized as raw float bits. */
    private static final EntityDataAccessor<Integer> SOURCE_SPEED_MULTIPLIER_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** Ordered current-client Type-13 effects appended after the unit/equipment slots. */
    private static final EntityDataAccessor<String> SOURCE_ACTIVE_STATUS_SKILL_IDS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> TRANSFORM_VISUAL_UNIT_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Source form latched for the currently active transform edge.  This is
     * intentionally separate from UNIT_ID: immediate-before-animation edges
     * publish the target UNIT_ID before the animation starts, and deriving the
     * body from the target's reciprocal edge flips the visual back to the
     * source form for the whole window. */
    private static final EntityDataAccessor<String> TRANSFORM_SOURCE_UNIT_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Latches the target body form for this transform edge. */
    private static final EntityDataAccessor<String> TRANSFORM_TARGET_UNIT_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Uniform live CModel orientation scale, in source units. 6798F0 swaps
     * models then BF5540 copies old+94/+98/+9C into the new model; the target
     * unit-grid initializer is not a new scale writer on that transition.
     * This MC replica covers the packaged uniform form-swap branch, not the
     * still-open complete scene quaternion/OBS self-transform publication. */
    private static final EntityDataAccessor<Float> SOURCE_MODEL_BASE_SCALE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    /** Minecraft feet-to-source-root conversion reference. Not a native field:
     * BF5540 copies the world translation on R, so this adapter's reference
     * cannot be replaced by the target form's independently measured idle. */
    private static final EntityDataAccessor<String> MC_MODEL_ORIGIN_FORM =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> TRANSFORM_ANIMATION_ACTION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> TRANSFORM_DURATION_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> TRANSFORM_SOURCE_START_TICK =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.LONG);
    /** Authoritative source clock, independent of ClientLevel/ServerLevel epochs. */
    private static final EntityDataAccessor<Integer> TRANSFORM_SOURCE_UPDATES =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> TRANSFORM_SOURCE_INITIAL_RATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> TRANSFORM_COMMIT_TICK =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_TRANSFORM_LOCAL_READY_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Integer> ATTACK_STATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Boolean> ATTACK_MOVEMENT_LOCKED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    /** Selection shooting-out owns horizontal STOP; flying actors do not. */
    private static final EntityDataAccessor<Boolean> SOURCE_SELECTION_MOVE_STOP =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    /** The STOP an attack state holds (SourceAttackMoveStop), and a count of its
     * velocity-zeroing requests (6D6FB0(1)) for the rider's client. */
    private static final EntityDataAccessor<Boolean> SOURCE_ATTACK_MOVE_STOP =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SOURCE_ATTACK_STOP_ZEROING =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** Jump state 5 an attack state holds (SourceAttackJumpHold): one of the JUMP_HOLD_
     * values; and a count of its vertical-speed zeroing requests (0x6D4680's b). */
    private static final EntityDataAccessor<Integer> SOURCE_ATTACK_JUMP_HOLD =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_ATTACK_JUMP_ZEROING =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final int JUMP_HOLD_NONE = 0, JUMP_HOLD_PLAIN = 1, JUMP_HOLD_DAMPED = 2;
    /** The weapon selection's hold, 0x6D4680(0,0), on the rider's client. */
    private static final int SELECTION_JUMP_HOLD = -1;
    /** Knockdown's hold, 0x6D4680(0,0), on the rider's client. */
    private static final int KNOCKDOWN_JUMP_HOLD = -2;
    /** Server-authored SCP PlaySwordLight/StopSwordLight latch. */
    private static final EntityDataAccessor<String> SOURCE_SWORD_LIGHT_CONTROLS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> SOURCE_SCRIPT_POST_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SOURCE_CINEMATIC_CLOCK =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private long sourceCinematicEpoch;
    private static final EntityDataAccessor<String> SOURCE_WEAPON_NODE_SCRIPT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private final dev.capsulearena.combat.SourceWeaponNodeScripts.Playback weaponNodeScript =
            new dev.capsulearena.combat.SourceWeaponNodeScripts.Playback();

    /** Stable AttackState name; kept separate from the coarse legacy renderer state. */
    private static final EntityDataAccessor<String> ATTACK_FSM_STATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);

    /** Server-authored source Shield capacity for HUD and bare-metal parity traces. */
    private static final EntityDataAccessor<Float> SOURCE_SHIELD_CURRENT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SOURCE_SHIELD_MAX =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    /** Source client 0x006832F0 case 0x20 per-form shield-crashed flags (+0x5F8 / +0x5F9), synced via ATTACK_RUNTIME_FLAGS. */
    private boolean sourcePrimaryShieldCrashed;
    private boolean sourceAlternateShieldCrashed;
    private int sourceShieldCrashSequence;

    /** Current melee combo index selected by the server AttackFSM. */
    private static final EntityDataAccessor<Integer> ATTACK_COMBO_INDEX =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    /** Weapon slot that owns the current action, independent of later hotbar changes. */
    private static final EntityDataAccessor<Integer> ATTACK_ACTIVE_SLOT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Integer> MELEE_TARGET_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LOCKED_TARGET_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** Type-4 CFunnel target flag at current-client CUnit+0x2F75. */
    private static final EntityDataAccessor<Boolean> SOURCE_FUNNEL_LINKED_TARGET =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    /** CUnit+0x2F8C source-update counter for Feature-18 idle stealth. */
    private static final EntityDataAccessor<Integer> SOURCE_STEALTH_IDLE_UPDATES =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    /** Four-slot server HUD snapshot; comma-separated to keep the carrier bounded and ordered. */
    private static final EntityDataAccessor<String> HUD_WEAPON_ENABLED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> HUD_WEAPON_SOURCE_IDS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> HUD_WEAPON_AMMO_CURRENT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> HUD_WEAPON_AMMO_MAX =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> HUD_WEAPON_AMMO_FILL =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Form-tagged BOTH-bank snapshot; inactive render nodes must not read active HUD ammo. */
    private static final EntityDataAccessor<String> SOURCE_VISUAL_WEAPON_BANKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> HUD_WEAPON_COOLDOWN_CURRENT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> HUD_WEAPON_COOLDOWN_MAX =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);

    /** Monotonic action phase sequence used to restart equal animation clips and OBS events. */
    private static final EntityDataAccessor<Integer> ATTACK_ACTION_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** Raw primary-slot generation. Same-ANI control-1 combo requests do not advance it. */
    private static final EntityDataAccessor<Integer> ATTACK_PLAYBACK_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_MELEE_CONTINUATION_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> ATTACK_ANIMATION_TOKEN =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> ATTACK_ANIMATION_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> ATTACK_PLAYBACK_TOKEN =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> ATTACK_PLAYBACK_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Exact raw OBS identity. Token alone is insufficient because ordinary
     * RangeInit can bind a directional action with a different ANI/control
     * stream while retaining the logical range_fire token. */
    private static final EntityDataAccessor<String> ATTACK_PLAYBACK_SOURCE_MODEL =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> ATTACK_PLAYBACK_SOURCE_ACTION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> ATTACK_PLAYBACK_SOURCE_FRAMES =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** Live raw-slot playback state. Same-ANI control-1 writes can change rate
     * without advancing the raw generation or rebuilding prior frame history. */
    private static final EntityDataAccessor<Integer> ATTACK_PLAYBACK_RATE_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** Logical action admission rate is not the live raw-slot OBS rate. */
    private static final EntityDataAccessor<Integer> ATTACK_LOGICAL_RATE_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_PLAYBACK_ENTRY_RATE_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_PLAYBACK_CACHED_RATE_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_PLAYBACK_STOP_STATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_PLAYBACK_FRAME_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_PLAYBACK_WRITER_SERIAL =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_OWNER_AXIS_SOURCE_UPDATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Byte> ATTACK_RUNTIME_FLAGS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BYTE);
    private static final int ATTACK_RAW_CLOCK_OWNED = 1;
    private static final int SNIPER_PREPARED = 1 << 1;
    private static final int PRIMARY_SHIELD_CRASHED = 1 << 2;
    private static final int ALTERNATE_SHIELD_CRASHED = 1 << 3;
    private static final int SHIELD_CRASH_SEQ_SHIFT = 4;
    private static final int SHIELD_CRASH_SEQ_MASK = 0x0F;
    /** Entity-lifetime movement identity: survives FSM/profile reconstruction. */
    private static final EntityDataAccessor<Integer> OWNER_AXIS_MOTION_GENERATION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** 694640 copies MoveFSM+1A8 at ranged admission; subsequent live steering
     * is a movement command, not another ranged Init/animation restart. */
    private static final EntityDataAccessor<Integer> RANGED_INIT_MOVEMENT_STATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RANGED_INIT_DIRECTION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> RANGED_INIT_GROUNDED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> RANGED_INIT_JUMP_STATE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RANGED_INIT_TERRAIN_FLAGS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> RANGED_INIT_DISPOSITION =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> RANGED_INIT_COMMAND =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private dev.capsulearena.client.animation.SourceRangedAnimationDecision sourceRangedDecision=
            dev.capsulearena.client.animation.SourceRangedAnimationDecision.notApplicable();
    private String sourceRangedClockAdmissionFailure="";
    public String getSourceRangedClockAdmissionFailure(){return sourceRangedClockAdmissionFailure;}
    private dev.capsulearena.combat.SourceRetainedRangeClock sourceRetainedRangeClock;
    private Map<String, dev.capsulearena.combat.SourceRetainedRangeClock> sourceRetainedRangeClocks = Map.of();
    public java.util.List<dev.capsulearena.combat.SourceRetainedRangeClock.Trace> getSourceRetainedRangeClockTrace(){
        return sourceRetainedRangeClock==null?java.util.List.of():sourceRetainedRangeClock.trace();
    }
    public void enableSourceRetainedRangeClockTraceForGameTest(){if(sourceRetainedRangeClock!=null)sourceRetainedRangeClock.enableTrace();}
    /** GameTest probe: the source combat origin a server-side ray starts from without a muzzle snapshot. */
    public Vec3 getSourceCombatOriginForGameTest(){return combatOrigin();}
    /** GameTest probe: whether this unit owns a retained range clock (stop-delay clips run only there). */
    public boolean hasSourceRetainedRangeClockForGameTest(){return sourceRetainedRangeClock!=null;}
    /** The retained model's locomotion (command 1) action, or "" without a retained clock. */
    public String getSourceRetainedRangeClockLocomotionActionForGameTest(){
        return sourceRetainedRangeClock==null?"":sourceRetainedRangeClock.snapshot().locomotion().action();
    }
    /** The retained model's main action, or "" without a retained clock. */
    public String getSourceRetainedRangeClockMainActionForGameTest(){
        return sourceRetainedRangeClock==null?"":sourceRetainedRangeClock.snapshot().main().action();
    }
    /** "" while the retained clock is known, else the writer that left it unknown. */
    public String getSourceRetainedRangeClockInvalidationForGameTest(){
        return sourceRetainedRangeClock==null?"absent":sourceRetainedRangeClock.invalidation();
    }
    /** One atomic publication; state/epoch/frame must not come from different clocks. */
    private static final EntityDataAccessor<String> SOURCE_JUMP_AUTHORITY =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** CUnit+0xE34 bank bit toggled by each accepted source transformation. */
    private static final EntityDataAccessor<Boolean> SOURCE_ALTERNATE_COMBAT_MODE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    /** Server unit+60 is not the delayed client/model E34 bank above. */
    private static final EntityDataAccessor<Boolean> SOURCE_SERVER_FORM_BANK =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SOURCE_AUTO_FORM_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SOURCE_AUTO_FORM_TARGET =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** One immutable model-start tuple survives coalesced age0/3/end delivery. */
    private static final EntityDataAccessor<String> SOURCE_FORM_PRESENTATION_COMMAND =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> SOURCE_TRANSFORM_NOTIFY_MODE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> SOURCE_TRANSFORM_DEFERRED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SOURCE_TRANSFORM_JUMP_RESET =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_MODE1_PULSE_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<String> SPECIAL_ATTACK_FAMILY =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);

    private static final EntityDataAccessor<String> SPECIAL_ATTACK_PHASE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);

    private static final EntityDataAccessor<Integer> SPECIAL_PRIMARY_TARGET =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SPECIAL_CAPTURE_POINT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Native captured-victim attacker identity (unit+EB8), replicated as an
     * MC entity id; never infer ownership from proximity or status4 alone. */
    private static final EntityDataAccessor<Integer> SPECIAL_HURT_OWNER_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Integer> SPECIAL_CONTROLLED_TARGET_COUNT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Integer> SPECIAL_AFFECTED_TARGET_COUNT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SPECIAL_AFFECTED_TARGET_IDS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);

    private static final EntityDataAccessor<String> LAST_WEAPON_SOUND_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> LAST_HIT_SOUND_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> WEAPON_SOUND_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> HIT_SOUND_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_HIT_WEAPON_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_HIT_TYPE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_HURT_TYPE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_STUN_BASE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_STUN_FINAL_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_STUN_APPLIED_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** Target-side source melee stun accumulator; survives interrupted combos. */
    private static final EntityDataAccessor<Integer> SOURCE_MELEE_STUN_ACCUMULATED_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_UNIT_HURT_STATE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CURRENT_UNIT_STATUS_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> SOURCE_KNOCKDOWN_BACK_SELECTED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> REACTION_SOURCE_UNIT = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> REACTION_SOURCE_ACTION = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Long> REACTION_SOURCE_START_TICK = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> REACTION_SOURCE_SEQUENCE = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> MC_ORDINARY_REACTION_CONTACT = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> REACTION_SOURCE_RESUME_UPDATE = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> REACTION_SOURCE_UPDATES = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> REACTION_SOURCE_STAGE = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> REACTION_SOURCE_FRAME = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> REACTION_SOURCE_OPACITY_COUNTER = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> REACTION_SOURCE_DX = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> REACTION_SOURCE_DZ = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    /** Jump state 7 (0x6D4980) vertical step of a server-owned SuperBoost drag. */
    private static final EntityDataAccessor<Float> REACTION_SOURCE_DY = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.FLOAT);
    /** Feature 33 drag presentation: attacker and weapon of the running SuperBoost, -1/0 when none. */
    private static final EntityDataAccessor<Integer> SOURCE_PULL_ATTACKER_ID = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_PULL_WEAPON_ID = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    /** The environment level deltas the server's speeds use (move, dash, motive). */
    private static final EntityDataAccessor<org.joml.Vector3f> SOURCE_ENVIRONMENT_LEVELS = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.VECTOR3);
    /** The server's stopped-terrain effect code (attached bit and restart count, see SourceEnvironmentState). */
    private static final EntityDataAccessor<Integer> SOURCE_STOP_EFFECT = SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> LAST_IMPACT_EFFECT_PATH =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> HIT_REACTION_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> LAST_EQUIPMENT_CRITICAL =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> LAST_EQUIPMENT_PACKET_DAMAGE_BEFORE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_EQUIPMENT_PACKET_DAMAGE_AFTER =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> EQUIPMENT_CRITICAL_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_ATTACK_RANDOM_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_ATTACK_SCALAR_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_ATTACK_PACKET_DAMAGE_BEFORE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_ATTACK_PACKET_DAMAGE_AFTER =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_RANDOM_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> LAST_ATTACK_MAXIMIZED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> LAST_FATAL_ATTACK_AWAKENED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> LAST_FATAL_ATTACK_POWER_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_FATAL_ATTACK_MULTIPLIER_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_FATAL_ATTACK_PACKET_DAMAGE_BEFORE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_FATAL_ATTACK_PACKET_DAMAGE_AFTER =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FATAL_ATTACK_AWAKENING_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SNIPER_MANUAL_MODE_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SNIPER_MANUAL_MULTIPLIER_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SNIPER_PACKET_DAMAGE_BEFORE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SNIPER_PACKET_DAMAGE_AFTER =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_SNIPER_DIRECTION_CLASS_RAW =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> LAST_SNIPER_MANUAL_FEATURE_ACTIVE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SNIPER_MANUAL_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SNIPER_RELOAD_RATE_BITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> SOURCE_RESPAWNING =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SOURCE_RESPAWN_TOTAL_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_RESPAWN_REDUCTION_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_RESPAWN_REMAINING_TICKS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_RESPAWN_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private dev.capsulearena.battle.SourceBattleRespawnRuntime.RoomCarrier sourceBattleRespawnRoom;
    private static final EntityDataAccessor<Boolean> SOURCE_MATCH_COMBAT_ACTIVE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> SOURCE_MATCH_AUTHORITY =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> SOURCE_MATCH_TEAM =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SOURCE_MATCH_RECEIVED_UNIT_SKILLS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    // Legacy field/NBT names retained for old saved worlds; owner is now mode-independent.
    private dev.capsulearena.battle.SourceBattleMatchController sourceDeathMatchController;
    private boolean sourceDeathMatchOwned;
    private boolean sourceBattleRespawnCarrierInvalid;
    private long sourceBattleRespawnDeadlineGameTick = -1;
    // Admission is an authority event, not durable permission to respawn after reload.
    private int sourceBattleAuthorizedRespawnSequence = -1;
    /** One-shot server authority event queued by an owning room/controller. */
    private java.util.UUID sourcePendingRespawnAuthority;
    private int sourcePendingRespawnSequence = -1;
    private static final EntityDataAccessor<Integer> VACCINE_CLEANSE_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LAST_VACCINE_CLEANSED_COUNT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ACTIVE_FUNNEL_COUNT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ACTIVE_FAKE_FUNNEL_COUNT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> LAST_FAKE_FUNNEL_SCRIPT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> ACTIVE_REMOTE_MELEE_COUNT =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> LAST_REMOTE_MELEE_NODE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> ACTIVE_COMBAT_PROFILE_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> RUSH_PHASE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> RUSH_TARGET_ID =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RUSH_DAMAGE_PULSES =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RUSH_FINISH_QUERIES =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> RUSH_DAMAGE_HITS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);

    // ---- Movement state int constants (legacy encoding for synched data) ----
    // These map to the original OBS (Object Behavior Script) state machine labels
    // used by the animation system. The AnimationSlot enum contains the exact
    // OBS action names (wait_01, run_forward, boost_forward_01, jump_01, etc.)
    // that correspond to these int states. The renderer uses getMovementState()
    // to select which AnimationSlot to play.
    public static final int STATE_IDLE = 0;       // OBS: wait_01
    public static final int STATE_WALK = 1;       // OBS: run_forward/backward/left/right
    public static final int STATE_DASH = 2;       // OBS: boost_*_01/02/03
    public static final int STATE_HOVER = 3;      // OBS: jump_02 (floating in air, pre-flight)
    public static final int STATE_FLIGHT = 4;     // OBS: jump_02 (full flight after FLIGHT_ENTRY_TICKS)
    public static final int STATE_JUMP = 5;       // OBS: jump_01 — ascending phase after jump input
    public static final int STATE_AIRBORNE = 6;   // OBS: jump_02 — falling without hover
    public static final int STATE_LANDING = 7;    // OBS: jump_03 — brief landing recovery
    public static final int STATE_HURT = 8;       // OBS: hurt_melee / hurt_special — flinch/hitstun
    public static final int STATE_KNOCKDOWN = 9;  // OBS: knockdown / knockdown_back — full knockdown + recovery
    public static final int STATE_TRANSFORM = 10; // OBS: swap01 — mode change animation

    // ---- Attack state int constants (legacy encoding for synched data) ----
    // These correspond to the original weapon slot labels (atk01/02/03).
    // The AttackFSM manages detailed sub-states (tracking, attack, recovery);
    // these ints collapse them to the coarse level the renderer needs.
    public static final int ATTACK_NONE = 0;
    public static final int ATTACK_MELEE = 1;   // ATK01 — beam saber / melee weapon
    public static final int ATTACK_RANGED = 2;  // ATK02 — beam rifle / ranged weapon
    public static final int ATTACK_HEAVY = 3;   // ATK03 — bazooka / heavy weapon

    // =========================================================================
    // Instance fields
    // =========================================================================

    private final BoostSystem boostSystem = new BoostSystem();
    private final SourceSpSystem sourceSpSystem = new SourceSpSystem();
    private final SourceUnitSkillActivation sourceUnitSkillActivation = new SourceUnitSkillActivation();
    private final dev.capsulearena.combat.SourceType1SkillState sourceType1SkillState = new dev.capsulearena.combat.SourceType1SkillState();
    private final dev.capsulearena.combat.SourceTransformNotificationState sourceTransformNotifications = new dev.capsulearena.combat.SourceTransformNotificationState();
    private final dev.capsulearena.combat.SourceServerHurtRecord sourceServerHurtRecord = new dev.capsulearena.combat.SourceServerHurtRecord();
    private java.util.function.IntSupplier sourceServerHurtClock=()->dev.capsulearena.combat.SourceServerHurtWatchdog.gameSeconds(level().getGameTime());
    private int sourceServerHurtRecoverySequence;
    private final dev.capsulearena.combat.SourceAutoFormPresentation sourceAutoFormPresentation = new dev.capsulearena.combat.SourceAutoFormPresentation();
    private boolean sourceAutoFormClientBaseline;
    private long sourceFormPresentationCounter;
    private dev.capsulearena.combat.SourceFormPresentationCommand sourceFormVisualCommand;
    private String sourceServerBaseForm = "";
    /** MC persistent delivery outbox, not a replayed SP/skill activation. */
    private String sourceRestoredFormTarget = "";
    /** MC synchronous admission transaction, not a guess based on playing SPECIAL. */
    private boolean sourceSpecialAdmissionInFlight;
    /** Last unit/form identity whose generated definition reached this side. */
    private String appliedUnitDefinitionId = "";

    /** Optional source skill list and its exact 0234/0235 dispatcher result. */
    private SourceCustomMovementSkillRegistry.ResolvedLoadout sourceCustomMovementLoadout =
            SourceCustomMovementSkillRegistry.ResolvedLoadout.EMPTY;
    private SourceCustomGaugeRegistry.Resolved sourceCustomGaugeInputs =
            SourceCustomGaugeRegistry.Resolved.UNOBSERVED;
    /** Fresh Unit ctor owns D39=0. Duration rebuild cannot clear a live latch.
     * Positive/unknown D0 start events remain unsupported; legacy NBT without
     * observed latch/deadline is not relabelled as fresh construction. */
    private final dev.capsulearena.movement.SourceCustomGaugeLock sourceCustomGaugeLock =
            new dev.capsulearena.movement.SourceCustomGaugeLock();
    /** Closed ordinary-MC persistent EA0/EA4 owner. No native/import writer
     * is implicitly admitted; same-life absence remains unobserved. */
    private final dev.capsulearena.combat.SourcePersistentFeatureBank sourcePersistentFeatures;
    private SourceEquipmentSkillRegistry.ResolvedMovement sourceResolvedMovement;
    private boolean sourceEquipmentMovementActive;
    /** Water and terrain environment, as the original keeps it on the unit. */
    private final dev.capsulearena.movement.SourceEnvironmentState sourceEnvironment =
            new dev.capsulearena.movement.SourceEnvironmentState();
    private boolean sourceEnvironmentTransforming;
    private int clientPullTicks, clientPullWeaponId, clientPullAttackerId = -1;
    private List<Integer> sourceAppliedMovementUnitSkills = List.of();
    private int forcedEquipmentCriticalRoll = -1;
    /** Movement FSM — state authority for movement (client-side). */
    private MovementFSM movementFSM;

    /** Target form waiting for the source transform animation window to finish. */
    @Nullable
    private String pendingTransformUnitId;
    /** Attack FSM — state authority for combat (server-side). */
    private AttackFSM attackFSM;

    private double pendingCameraMoveY;

    /** Client-side: previous tick's space bar state for edge detection. */
    private boolean prevClientJump = false;
    private boolean clientSourceJumpInputHeld;

    /** Client-side: double-jump consumed (reset on ground). */
    private boolean doubleJumpUsedClient = false;

    /** Client-side: ticks spent hovering (for flight entry). */
    private int clientHoverTicks = 0;

    /** Client-side predicted movement state for local airborne animation response. */
    private int clientMovementState = STATE_IDLE;

    /** Last client-side input snapshot consumed by physics, state selection, and rendering. */
    private InputState clientMovementInput = InputState.NEUTRAL;
    private InputState clientFirstSourceMovementInput = InputState.NEUTRAL;
    /** One successfully completed physics sample, published atomically for C2S.
     * Raw Dive is not Jump +C8: STOP intentionally retains the latter. */
    public record ClientMovementFrame(InputState movement, InputState firstMovement,
            boolean diveHeld, dev.capsulearena.movement.SourceJumpGaugeFrame jumpGauge,
            dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot jumpDisplay,
            int entityTick, long gameTick, java.util.UUID driver, long pilotEpoch) {}
    private ClientMovementFrame clientMovementFrame;
    private long clientMovementPilotEpoch;
    /** No sample is preferable to a prior rider's command or a disabled tick. */
    public ClientMovementFrame getCompletedClientMovementFrame() {
        var frame=clientMovementFrame;
        var rider=getRiderPlayer();
        return frame!=null && isAlive() && isSourceMatchCombatActive() && isControlledByLocalInstance()
                && rider!=null && frame.driver().equals(rider.getUUID())
                && frame.pilotEpoch()==clientMovementPilotEpoch && frame.entityTick()==tickCount
                ?frame:null;
    }

    /** Last server-side input snapshot consumed by MovementFSM and animation sync. */
    private InputState serverMovementInput = InputState.NEUTRAL;
    // Opt-in owned MC practice actor. Never persisted or granted by client packets.
    private dev.capsulearena.battle.SourceAiMatchController practiceBotController;
    private final dev.combatcontent.runtime.AiCombatReceipts aiCombatReceipts=new dev.combatcontent.runtime.AiCombatReceipts();
    /** Ordered source-time observations only; these counters never grant an action. */
    public long sourceAiClockMillis(){
        return sourceAiClockUpdates()*1000L/60;
    }
    public long sourceAiClockUpdates(){
        return level().getGameTime()*3+(sourceWorldMovementTick?Math.max(0,sourceReactionPublicationStep-1):0);
    }
    private dev.combatcontent.runtime.AiCombatReceipts currentAiCombatReceipts(){
        aiCombatReceipts.life(getSourceRespawnSequence());return aiCombatReceipts;
    }
    public dev.combatcontent.runtime.AiCombatReceipts.Snapshot getAiCombatReceipts(){
        return currentAiCombatReceipts().snapshot(sourceAiClockMillis());
    }
    public boolean consumeSourceAiHurt() {
        return currentAiCombatReceipts().checkHurt(getCurrentSourceUnitStatus()==SourceUnitHurtState.SPECIAL_HURT);
    }
    public void resetSourceAiAccumulatedDamage() { currentAiCombatReceipts().resetAccumulatedDamage(); }
    public boolean sourceAiAccumulatedDamageExceeds(int threshold) {
        return currentAiCombatReceipts().accumulatedDamageExceeds(threshold);
    }
    private InputState practiceBotMovementInput = InputState.NEUTRAL;
    private final dev.capsulearena.battle.BotJumpControl practiceBotJump = new dev.capsulearena.battle.BotJumpControl();
    private InputState serverFirstSourceMovementInput = InputState.NEUTRAL;

    /** Client-side: ticks since last jump (for JUMP_01 ascent duration). */
    private int clientJumpTicks = 0;
    /** The ascent ticks belong to a Start (jump_01, 0x6D5AC0), not to a second jump, which writes none (0x6D6490). */
    private boolean clientJumpTicksFromStart;
    /** Attack +0xAE0 ({@link dev.capsulearena.movement.SourceAirAttackJumpClock}): air entries keep the clock. */
    private boolean clientAirAttackKeepsJumpClock;
    /** The synced Attack state the latch last saw, to catch the inits that set it. */
    private AttackState clientAirAttackLatchState = AttackState.IDLE;

    /** Completed 60 Hz source frames in the current Space vertical curve. */
    private int clientSourceJumpFrames = SourceJumpCurve.SOURCE_FRAME_COUNT;

    /** Whether the current Space press owns an active source vertical curve. */
    private boolean clientSourceJumpActive;

    /** Recovered ordinary B6 latch. Physical release is not undone merely by
     * holding Space again; only an admitted new jump resets this carrier. */
    private boolean clientSourceJumpReleased;
    // Ordinary free jump owns three actual MC collision steps, not three
    // copies of the outer travel's stale onGround flag.
    private boolean clientOrdinaryJumpContact,clientOrdinaryJumpTravelConsumed;
    private boolean clientOrdinaryJumpHeld, clientOrdinaryJumpDefersEntry;
    private int clientOrdinaryJumpFrame,clientOrdinaryJumpContactStep;
    private float clientOrdinaryJumpVertical;
    private Vec3 clientOrdinaryJumpPreviousMove=Vec3.ZERO;
    private long clientOrdinaryJumpEpoch;
    private int clientOrdinaryJumpFirstStep;
    private java.util.UUID ordinaryDisplayRider;
    private Player ordinaryDisplayConnection;
    private long ordinaryDisplayPilotEpoch,ordinaryDisplayJumpEpoch,ordinaryDisplaySample;
    private boolean ordinaryDisplayEpochOpen;
    private String ordinaryDisplayEncoded="";
    private long ordinaryDisplayLocalReceiptTick;
    private dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot ordinaryDisplayCache=dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot.unavailable();
    private long clientJumpGaugeSample;
    private dev.capsulearena.movement.SourceJumpGaugeFrame clientJumpGaugeFrame=
            dev.capsulearena.movement.SourceJumpGaugeFrame.unavailable(0);
    private final dev.capsulearena.movement.SourceJumpGaugeBridge serverJumpGaugeBridge=
            new dev.capsulearena.movement.SourceJumpGaugeBridge();
    private final dev.capsulearena.movement.SourceJumpActionRuntime sourceJumpAction=
            new dev.capsulearena.movement.SourceJumpActionRuntime();
    private boolean sourceJumpActionObservedAirborne;
    private dev.capsulearena.movement.SourceJumpAuthoritySnapshot sourceJumpAuthorityCache;
    private dev.capsulearena.movement.SourceJumpAuthorityBatch sourceJumpAuthorityBatch;
    private final dev.capsulearena.movement.SourceJumpPresentationCursor sourceJumpPresentationCursor=
            new dev.capsulearena.movement.SourceJumpPresentationCursor();
    private dev.capsulearena.movement.SourceJumpActionRuntime.Snapshot sourceJumpLastPublishedKernel;
    private dev.capsulearena.movement.SourceJumpAuthoritySnapshot sourceJumpTerminalHistory;
    private final java.util.ArrayList<dev.capsulearena.movement.SourceJumpAuthoritySnapshot> sourceJumpPublicationSamples=new java.util.ArrayList<>(3);
    private String sourceJumpAuthorityEncoded="";
    public dev.capsulearena.movement.SourceJumpActionRuntime.Snapshot getPredictedSourceJumpActionSnapshot(){return sourceJumpAction.snapshot();}
    /** Historical test API returns the local kernel; client callers must use the explicitly authoritative API. */
    public dev.capsulearena.movement.SourceJumpActionRuntime.Snapshot getSourceJumpActionSnapshot(){return sourceJumpAction.snapshot();}
    public dev.capsulearena.movement.SourceJumpAuthoritySnapshot getAuthoritativeSourceJumpSnapshot(){
        if(!level().isClientSide)return dev.capsulearena.movement.SourceJumpAuthoritySnapshot.fromRuntime(
                sourceJumpAction.snapshot(),level().getGameTime(),tickCount);
        var rider=getRiderPlayer();
        if(rider==null){sourceJumpAuthorityCache=null;sourceJumpAuthorityBatch=null;sourceJumpAuthorityEncoded="";return null;}
        if(sourceJumpAuthorityCache!=null&&!sourceJumpAuthorityCache.boundTo(getUnitId(),rider.getUUID())){
            sourceJumpAuthorityCache=null;sourceJumpAuthorityBatch=null;sourceJumpAuthorityEncoded="";
        }
        String encoded=entityData.get(SOURCE_JUMP_AUTHORITY);
        if(encoded.isBlank())return null;
        if(!encoded.equals(sourceJumpAuthorityEncoded)){
            var batch=dev.capsulearena.movement.SourceJumpAuthorityBatch.decode(encoded);
            var next=batch.latest();
            var decision=next.validateForCache(sourceJumpAuthorityCache,getUnitId(),rider.getUUID());
            if(decision.accepted())sourceJumpAuthorityEncoded=encoded;
            if(decision.replace()){
                sourceJumpAuthorityCache=next;sourceJumpAuthorityBatch=batch;
                var profile=dev.capsulearena.movement.SourceJumpActionTimeline.get(next.unit());
                if(next.available()&&profile==null)throw new IllegalStateException("Jump authority lacks its exact source profile");
                sourceJumpPresentationCursor.accept(batch,profile==null?-1:profile.frames()-1);
            }
        }
        return sourceJumpAuthorityCache;
    }
    public dev.capsulearena.movement.SourceJumpAuthoritySnapshot getSourceJumpPresentationSnapshot(float partialTick){
        var latest=getAuthoritativeSourceJumpSnapshot();
        if(latest==null||!level().isClientSide||sourceJumpAuthorityBatch==null)return latest;
        return sourceJumpPresentationCursor.sample(partialTick);
    }
    public void acknowledgeSourceJumpPresentation(dev.capsulearena.movement.SourceJumpAuthoritySnapshot drawn){
        if(level().isClientSide)sourceJumpPresentationCursor.acknowledge(drawn);
    }
    public void discardSourceJumpTerminalPresentation(){
        if(level().isClientSide)sourceJumpPresentationCursor.discardPendingTerminal();
    }
    /** Final replicated gameplay tuple owns presentation cancellation even
     * when this entity is offscreen and no renderer runs during interruption. */
    public boolean isSourceJumpPresentationInterrupted(){
        return !isAlive()||isSourceRespawning()||isSourceReactionMovementLocked()
                ||getMovementState()==STATE_TRANSFORM||isSourceCombatItemActionActive()
                ||getSyncedAttackFsmState()!=AttackState.IDLE&&!isSourceRangedRawRetained();
    }
    public int getSourceJumpActionState(){
        if(!level().isClientSide)return sourceJumpAction.snapshot().effectiveState();
        var authority=getAuthoritativeSourceJumpSnapshot();return authority==null?0:authority.effectiveState();
    }
    private float serverJumpAdmissionCost;
    private String serverJumpGaugeDisposition="no-control-receipt";
    public dev.capsulearena.movement.SourceJumpGaugeFrame getClientSourceJumpGaugeFrame(){return clientJumpGaugeFrame;}
    public dev.capsulearena.movement.SourceJumpGaugeFrame getServerSourceJumpGaugeFrame(){return serverJumpGaugeBridge.frame();}
    public record SourceJumpGaugeTick(int entityTick,long gameTick,String unit,int movementState,
            long inputSample,String phase,boolean known,boolean physicalHeld,boolean onGround,
            float beforeInput,float admissionCost,float beforeTick,float debitPerSourceUpdate,
            float regenPerSourceUpdate,boolean consumerActive,boolean regenerationAllowed,float after,String disposition){}
    private final java.util.ArrayDeque<SourceJumpGaugeTick> sourceJumpGaugeTicks=new java.util.ArrayDeque<>();
    public java.util.List<SourceJumpGaugeTick> getSourceJumpGaugeTicks(){return java.util.List.copyOf(sourceJumpGaugeTicks);}

    /** Last 60 Hz vertical position step, carried into source release decay. */
    private float clientSourceVerticalStep;

    /** Jump state 5 (the selection's or an attack state's) holds independently of held
     * Space; +C8 stays latched. */
    private boolean clientJumpStateHeld;
    /** The held kind (the selection's or JUMP_HOLD_) and 0x6D4680's +B5: the hold returns
     * Jump to its air state, not to Ground. */
    private int clientJumpHoldKind = JUMP_HOLD_NONE;
    private boolean clientJumpHoldReturnsToAir;
    /** Jump is in Ground off the ground: a hold without +B5 released there (0x6D46E0), or
     * the unit left the ground without a jump. */
    private boolean clientJumpGroundAirborne;
    /** Jump state 5 kind of the special victim: HurtInit 0x6DBD90 calls 0x6D4680(1,1) for hurt type 3. */
    private static final int SPECIAL_HURT_JUMP_HOLD = -3;
    /** Ground's update refused the held key on the previous tick (0x6D53F0's Move/Attack gate). */
    private boolean clientGroundPressRefused;
    /** How far below the unit a Ground-state fall must find nothing to stand on. */
    private static final double GROUND_FALL_PROBE = 0.05;
    private int clientAppliedAttackJumpZeroing;
    private boolean clientSourceDiveLatched;

    public boolean isClientJumpStateHeld() { return clientJumpStateHeld; }
    public int getClientSourceJumpFrames() { return clientSourceJumpFrames; }
    public float getClientSourceVerticalStep() { return clientSourceVerticalStep; }
    public boolean isClientSourceJumpActive() { return clientSourceJumpActive; }
    /** Inputs consumed by this actor's latest physics tick, not future keys
     * the test/input pump may change after physics but before a render. */
    public boolean getClientSourcePhysicalJumpHeld(){return prevClientJump;}
    public boolean getClientSourceDiveLatched(){return clientSourceDiveLatched;}
    // Provenance, not an inferred native B4 default. Ordinary START clears
    // B4/B5 (6D5AC0/6D4610). Other stop/script/attack lifecycles invalidate it.
    private boolean clientFreeJumpGravityAdmitted, clientCollectReleasedGravity;
    private String clientFreeJumpUnit="",clientReleasedGravityDisposition="no-ground-START-provenance";
    private int clientFreeJumpSequence=-1,clientFreeJumpSlot=-1;
    private float clientReleasedGravityInitialStep;
    private final List<SourceJumpCurve.ReleasedContext> clientReleasedGravityContexts=new java.util.ArrayList<>(3);
    private dev.capsulearena.movement.SourceReleasedJumpMotion.Tick clientReleasedGravityReceipt;
    public dev.capsulearena.movement.SourceReleasedJumpMotion.Tick getClientReleasedGravityReceipt(){return clientReleasedGravityReceipt;}
    public String getClientReleasedGravityDisposition(){return clientReleasedGravityDisposition;}

    /** Client-side: ticks remaining for landing animation (JUMP_03). */
    private int clientLandingTicks = 0;

    /** Client-side: was airborne last tick (for landing edge detection). */
    private boolean wasAirborneClient = false;

    /** Server: a special replaced a Move Hurt with Stop; its end releases that Stop. */
    private boolean sourceSpecialStopReplacedHurt;

    /** Server: the pilot's charge shot (sampler 0x672FD0, ChargingWeaponProc 0x6BA330). */
    private final dev.capsulearena.combat.SourceChargeShot sourceChargeShot = new dev.capsulearena.combat.SourceChargeShot();
    private final dev.capsulearena.combat.SourceChargePresentation sourceChargePresentation =
            new dev.capsulearena.combat.SourceChargePresentation();
    private long sourceChargeCueSequence;
    private int sourceChargeStageAtFire = -1;
    private int sourceChargeReleaseTick = -1;
    public int getSourceChargeReleaseTickForGameTest() { return sourceChargeReleaseTick; }

    /** Client-side: the local jump epoch was in its landing (or the state 1 it requested) last tick. */
    private boolean clientSourceLandingActive = false;

    /** Duration of jump ascent animation in ticks. */
    private static final int JUMP_ASCENT_TICKS = 8;

    /** Duration of landing animation in ticks (~0.15s, cancellable by any input). */
    private static final int LANDING_ANIM_TICKS = 3;

    // ---- Client-side dash system (original: double-tap hold + Q/E quick dash) ----
    //
    // 00670E10 uses one last-primary register and a strict <30 source-frame
    // clock, not independent tap timestamps or an ANY-key held boost latch.
    //
    // Q/E quick dash: instant sideways impulse (fixed QUICK_DASH_TICKS duration).
    // These use MC's drop/inventory key bindings, but their vanilla actions are
    // suppressed in ClientSetup.onClientTick() via consumeClick().

    private final dev.capsulearena.movement.SourceDirectionalInput clientDirectionalInput =
            new dev.capsulearena.movement.SourceDirectionalInput();

    /** Client-side: currently in continuous dash (double-tap activated, held active). */
    private boolean clientDashing = false;

    /** Client-side: Q/E quick lateral dash timer (ticks remaining in impulse window). */
    private int clientQuickDashTimer = 0;
    private int clientQuickDashDirection;

    /** Previous Q/E key state for rising-edge detection. */
    private boolean prevKeyQ, prevKeyE;

    /** Duration of Q/E quick lateral dash in ticks (~0.3s burst). */
    private static final int QUICK_DASH_TICKS = 6;

    /** Lateral impulse speed for Q/E quick dash (blocks/tick). */
    private static final double QUICK_DASH_IMPULSE = 1.2;

    /** Tick at which the current animation state started (server side, for frame reset). */
    private int animationStartTick = 0;
    private int lastSyncedHitReactionSequence = 0;
    private int lastSyncedSourceReactionSequence;
    private int lastSyncedOwnerAxisMotionGeneration;
    private dev.capsulearena.combat.OrdinaryContactKey pendingOrdinaryReactionContact;
    private long pendingOrdinaryReactionVersion;

    /** Client-side animation start tick (set via onSyncedDataUpdated). */
    private int clientAnimStartTick = 0;

    /** Client-side previous movement state for detecting state changes. */
    private int clientPrevMovementState = STATE_IDLE;

    // (Attack timer and cooldown fields removed — now managed by AttackFSM)
    private final java.util.Map<String, SourceWeaponBank> sourceWeaponBanks = new java.util.LinkedHashMap<>();
    /** Weapon-system carry, created with the unit (0x6BC020) and kept for its battle. */
    private final dev.capsulearena.combat.SourceTagCarryReload sourceTagCarry =
            new dev.capsulearena.combat.SourceTagCarryReload();
    /** {@code CUnit+0x2F14}: whether the last tag request named a marked deck entry (0x6639B8). */
    private boolean sourceTagCarryRequested;
    /** The combat item's weapon-system slot (+0x88C..+0x898): charge, recharge and cooldown. */
    private final dev.capsulearena.combat.SourceItemSlotClock sourceItemSlot =
            new dev.capsulearena.combat.SourceItemSlotClock();
    private final dev.capsulearena.combat.SourceSwordLightSlots sourceSwordLightSlots =
            new dev.capsulearena.combat.SourceSwordLightSlots();
    private String sourceSwordLightWireCache = "";
    private dev.capsulearena.combat.SourceSwordLightSlots.View sourceSwordLightClientView =
            dev.capsulearena.combat.SourceSwordLightSlots.EMPTY;
    private String sourceVisualBankCacheKey = "";
    private List<dev.capsulearena.vfx.SourceFunnelLinkVisibility.Bank> sourceVisualBankCache = List.of();

    /** Previous swing state for edge detection. */
    private boolean prevSwinging = false;

    /** Server/client synced movement lock from AttackFSM phase 8. */
    private boolean attackMovementLocked = false;

    /** Entities already hit during the current melee active window. */
    private final Set<Integer> meleeHitEntitiesThisAction = new HashSet<>();
    private SourceMeleeCollision.Dimensions lastSourceMeleeCollisionDimensions;
    private List<SourceMeleeCollision.Sphere> lastSourceMeleeCollisionSamples = List.of();
    private SourceMeleeCollision.Sphere lastSourceMeleeTargetSphere;
    private int lastSourceMeleeTargetSphereEntityId = -1;
    private float lastSourceLinkedBeamCollisionMultiplier;
    private int lastSourceLinkedBeamCollisionTargetId = -1;
    private int sourceLinkedBeamCollisionCheckCount;
    private AttackState sourceMeleeTrackingRuntimeState = AttackState.IDLE;
    private SourceMeleeTrackingRuntime.Horizontal sourceMeleeTrackingVelocity =
            SourceMeleeTrackingRuntime.Horizontal.ZERO;
    private double sourceMeleeTrackingTravelled;
    private double sourceMeleeTrackingHeightDifference;
    /** Move's tracking input (+0x1F0) the loop body wrote for Move's next update. */
    private double sourceMeleeTrackingPendingInput;
    private AttackState clientSourceMeleeTrackingRuntimeState = AttackState.IDLE;
    private SourceMeleeTrackingRuntime.Horizontal clientSourceMeleeTrackingVelocity =
            SourceMeleeTrackingRuntime.Horizontal.ZERO;
    private double clientSourceMeleeTrackingPendingInput;
    private double clientSourceMeleeTrackingHeightDifference;
    private int lastTrackingPilotId = -1;
    private int lastTrackingPilotTick = -1;
    private float lastTrackingPilotYaw;
    private final FunnelRuntime funnelRuntime = new FunnelRuntime();
    private int pendingFunnelTargetId = -1;
    private static final EntityDataAccessor<Boolean> WEAPON_CURSOR_VISIBLE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> FUNNEL_REQUEST_SEQUENCE =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> FUNNEL_REQUEST_ACCEPTED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.BOOLEAN);
    // Append after existing metadata IDs; never renumber the current save/network contract.
    private static final EntityDataAccessor<String> CONTENT_ACTOR_INPUTS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.STRING);
    /** Ammo resets ({@link UnitDefinition.AmmoReset}) used this sortie. */
    private static final EntityDataAccessor<Integer> SOURCE_AMMO_RESETS_USED =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.INT);
    private dev.capsulearena.data.ContentActorBindings contentActorInputs = dev.capsulearena.data.ContentActorBindings.EMPTY;
    private dev.combatcontent.protocol.ActorDocument.Motion resolvedActorMotion;
    private dev.combatcontent.bridge.ActorDocuments.Definition appliedCommonActorInputs;
    private boolean contentActorReconfigure;
    private final Set<Integer> activeFakeFunnelProxyIds = new HashSet<>();
    private final RemoteMeleeRuntime remoteMeleeRuntime = new RemoteMeleeRuntime();
    private final RushRuntime rushRuntime = new RushRuntime();

    private AttackState combatBridgeState = AttackState.IDLE;
    private int combatBridgeSlot = -1;
    private AttackState meleeHitCacheState = AttackState.IDLE;
    private int meleeHitCacheSlot = -1;
    private int meleeHitCacheCombo = -1;
    private String combatAnimationToken = "idle";
    private String combatAnimationId = null;
    private Vec3 snipingAimDirection = Vec3.ZERO;
    private boolean originalGuardInputHeld;
    private boolean originalSniperInputHeld;
    private boolean originalPrimaryAttackInputHeld;
    private boolean originalPrimaryAttackSelectionBound;
    private int originalPrimaryAttackSlot;
    @Nullable private Player originalCombatInputRider;
    private final dev.capsulearena.combat.SourceHardpointSnapshot[] sourceMuzzleSnapshots =
            new dev.capsulearena.combat.SourceHardpointSnapshot[AttackFSM.WEAPON_SLOT_COUNT];
    private record SourceMemberBank(String form, int tick, int pilot,
            Map<Integer, dev.capsulearena.combat.SourceWeaponMemberSnapshot> samples) { }
    private final Map<Integer, SourceMemberBank> sourceWeaponMemberBanks = new java.util.HashMap<>();
    private boolean sourceMemberDispatchActive;
    private WeaponSlot sourceMemberDispatchSlot;
    private Vec3 sourceMemberDispatchOrigin;
    private dev.capsulearena.combat.SourceHardpointSnapshot sourceMemberDispatchPose;
    private boolean sourceMemberDispatchVisualOnly;
    private boolean sourceMemberDispatchAlternating;
    private int sourceMemberDispatchIndex = -1;
    private dev.capsulearena.combat.SourceRangedScriptSession sourceRangedScriptSession = new dev.capsulearena.combat.SourceRangedScriptSession();
    private dev.capsulearena.combat.SourceRangedScriptSession.FactoryRequest sourceScriptDispatchRequest;
    private float sourceScriptDispatchFar;
    private boolean sourceScriptDispatchUsedCamera;
    private int sourceScriptInvocationCount,sourceScriptFactoryCount;
    private int sourceScriptSkippedMissileCount,sourceScriptUnappliedSelectionCount;
    private String sourceScriptDispatchTraceEffect = "";
    private int sourceMultiFactoryCount,sourceMultiVictimCount;
    private final List<Integer> sourceMultiLastTargets=new ArrayList<>();
    private final List<dev.capsulearena.combat.SourceRangedMultiPacket.Delivery> sourceMultiLastPackets=new ArrayList<>();
    private final int[] sourceMuzzleOffsetTicks = new int[AttackFSM.WEAPON_SLOT_COUNT];
    private final int[] sourceMuzzlePassengerIds = new int[AttackFSM.WEAPON_SLOT_COUNT];
    private int pendingWeaponSelectionSlot = -1;
    private static final int SOURCE_MUZZLE_SNAPSHOT_MAX_AGE_TICKS = 200;
    private Vec3 cameraAimPosition;
    private Vec3 cameraAimDirection;
    private Vec3 cameraAimRight,cameraAimUp;
    private float cameraAimFar;
    private int cameraAimTick;
    private int cameraAimPressLockTick = Integer.MIN_VALUE;
    private int cameraAimPassengerId = -1;
    private int cameraAimConvergenceCount;
    private boolean networkJumpInputHeld;
    private boolean networkBoostInputHeld;
    private boolean networkDashInputHeld;
    private boolean networkDiveInputHeld;
    private int networkMovementDirection;
    private int networkFirstMovementDirection;
    private final java.util.ArrayDeque<dev.capsulearena.network.MovementControlInputPayload>
            networkMovementFrames = new java.util.ArrayDeque<>();
    private java.util.UUID networkMovementFrameRider;
    private dev.capsulearena.combat.SourceItemActionTimeline.Cursor sourceCombatItemCursor;
    private String sourceCombatItemActionForm = "";
    private int sourceCombatItemActionId;
    private int sourceCombatItemFactoryAttempts;
    /** Ordered server truth mirroring the current client's active-item list. */
    private final LinkedHashMap<Integer, Integer> sourceCombatItemStatuses =
            new LinkedHashMap<>();
    private final SpecialAttackSession specialAttackSession = new SpecialAttackSession();

    // Provisional Minecraft-space adapters. The source family, 12-target ceiling,
    // and control-lock protocol are evidenced; these values remain differential-open.
    private static final double SPECIAL_TARGET_ACQUIRE_RANGE = 24.0;
    private static final double SPECIAL_APPROACH_SPEED = 0.9;

    // (MELEE_RANGE and RANGED_RANGE removed — now defined in WeaponSlot instances)

    // ---- Combat stats (wired from UnitDefinition in applyUnitStats) ----
    private int unitAttack = 130;           // default mid-tier
    private int unitDefense = 100;
    private UnitType unitType = UnitType.ROCK;

    public int getUnitAttack() {
        int resolved = unitAttack + SourceUnitSkillStats.resolve(getSourceEffectiveUnitSkillIds()).attack();
        for (SourceCombatItemRegistry.Profile itemStatus
                : activeSourceCombatItemStatuses()) {
            if (itemStatus.sourceScalarStatusConsumed()) {
                resolved += itemStatus.attackRaw();
            }
        }
        for (int skillId : getSourceActiveStatusSkillIds()) {
            SourceEquipmentSkillRegistry.VaccineRemovableEffect effect =
                    SourceEquipmentSkillRegistry.getVaccineRemovableEffect(skillId);
            if (effect != null) resolved += effect.attackDelta();
        }
        return resolved & 0xffff;
    }

    public int getUnitDefense() {
        int resolved = unitDefense + SourceUnitSkillStats.resolve(getSourceEffectiveUnitSkillIds()).defense();
        for (SourceCombatItemRegistry.Profile itemStatus
                : activeSourceCombatItemStatuses()) {
            if (itemStatus.sourceScalarStatusConsumed()) {
                resolved += itemStatus.defenseRaw();
            }
        }
        for (int skillId : getSourceActiveStatusSkillIds()) {
            SourceEquipmentSkillRegistry.VaccineRemovableEffect effect =
                    SourceEquipmentSkillRegistry.getVaccineRemovableEffect(skillId);
            if (effect != null) resolved += effect.defenseDelta();
        }
        return resolved & 0xffff;
    }
    public UnitType getUnitType() { return unitType; }

    /** Independent native CS type; nominal unit role is not a damage producer. */
    public int getSourceAffinityTypeRaw() {
        return dev.capsulearena.combat.SourceUnitAffinity.runtimeTypeForActiveLoadout(
                getSourceCustomMovementSkillIds());
    }

    public float getSourceDamageAffinity(UnitEntity defender) {
        return dev.capsulearena.combat.SourceUnitAffinity.damageMultiplier(
                getSourceAffinityTypeRaw(), defender.getSourceAffinityTypeRaw());
    }

    /** Default movement speed attribute value (blocks/tick). Overridden by UnitDefinition. */
    private static final float BASE_SPEED = 0.15f;
    /** Flight speed as a multiplier over the entity's MOVEMENT_SPEED attribute value. */
    private static final float FLIGHT_SPEED_MULT = 4.0f;

    // =========================================================================
    // Constructor
    // =========================================================================

    public UnitEntity(EntityType<? extends Mob> type, Level level) {
        super(type, level);
        sourcePersistentFeatures=level.isClientSide
                ?dev.capsulearena.combat.SourcePersistentFeatureBank.unobserved()
                :dev.capsulearena.combat.SourcePersistentFeatureBank.freshOrdinaryMc();
        // Explicit MC fresh-entity adapter: the server owns an observed empty
        // list. A client constructor has not received that authoritative fact.
        if (!level.isClientSide) {
            sourceCustomGaugeInputs = SourceCustomGaugeRegistry.Resolved.EMPTY;
            entityData.set(SOURCE_CUSTOM_LOADOUT_OBSERVED, true);
        }
        this.movementFSM = new MovementFSM();
        this.movementFSM.setRuntimeBridge(new UnitMovementRuntimeBridge());
        initAttackFSM();
        syncSourceSideInputKnowledge();
    }

    /**
     * Build the AttackFSM with the source 1/2/3/4 weapon layout.
     * Called from the constructor. Uses default template weapon stats until a
     * {@link UnitDefinition} supplies generated per-unit weapon slots.
     */
    private void initAttackFSM() {
        initAttackFSM(null);
    }

    private void initAttackFSM(@Nullable UnitDefinition def) {
        var outgoingController=this.attackFSM;
        sourceJumpAction.loseStartMembershipProvenance("attack-controller-replacement");
        sourceSpecialStopReplacedHurt=false;setSourceSelectionMoveStop(false);
        SourceWeaponBank bank = def == null ? createSourceWeaponBank(null, false)
                : sourceWeaponBanks.computeIfAbsent(def.getUnitId(),
                        ignored -> createSourceWeaponBank(def, isSourceAlternateCombatMode()));
        this.attackFSM = new AttackFSM(
                this, bank,
                def != null ? def.getGuardProfile()
                        : dev.capsulearena.combat.SourceGuardProfile.provisional(50.0f),
                0.5f, 0.3f, 0.8f, 10.0f, sourceSwordLightSlots);
        sourceAttackControllerGeneration++;
        configureAttackFsm(def);
        if(outgoingController!=null)outgoingController.retireForReplacement();
    }

    private SourceWeaponBank createSourceWeaponBank(@Nullable UnitDefinition def, boolean alternate) {
        WeaponSlot melee = createWeaponSlot(def, 0,
                WeaponType.MELEE, WeaponRank.C, 12.0f, 5.0f, 0, 15, 3);
        WeaponSlot range = createWeaponSlot(def, 1,
                WeaponType.RANGE, WeaponRank.C, 8.0f, 30.0f, 20, 10, 1);
        WeaponSlot heavy = createWeaponSlot(def, 2,
                WeaponType.RANGE, WeaponRank.C, 16.0f, 30.0f, 5, 40, 1);
        WeaponSlot special = createWeaponSlot(def, 3,
                WeaponType.MELEE, WeaponRank.C, 24.0f, 5.0f, 1, 60, 1);
        var bank = new SourceWeaponBank(def != null ? def.getUnitId() : "",
                alternate, melee, range, heavy, special);
        bank.guardState(def != null ? def.getGuardProfile()
                : dev.capsulearena.combat.SourceGuardProfile.provisional(50.0f));
        return bank;
    }

    private void configureAttackFsm(@Nullable UnitDefinition def) {
        attackFSM.setSourceStunProfile(
                def != null ? def.getStunScaleClassRaw() : -1,
                def != null ? getSourceUnitSkillResistance().stunMultiplier() : 1.0f);
        // Gauge calls belong to the source Move/Jump controllers. The former
        // AttackState/WeaponRank adapter misidentified 671D40's call carriers;
        // do not connect that compatibility arithmetic to this live gauge.
        attackFSM.setSpecialPointGate(() -> {
            int before = sourceSpSystem.getCurrentSp();
            boolean accepted = sourceSpSystem.tryConsumePlayerSpecial();
            if (accepted) {
                entityData.set(LAST_SPECIAL_SP_BEFORE, before);
                entityData.set(LAST_SPECIAL_SP_AFTER, sourceSpSystem.getCurrentSp());
                entityData.set(SPECIAL_SP_CONSUME_SEQUENCE,
                        entityData.get(SPECIAL_SP_CONSUME_SEQUENCE) + 1);
            }
            sourceSpecialAdmissionInFlight=true;
            try {if(accepted)syncSourceSp();else publishSourceSpSnapshot();}
            finally {sourceSpecialAdmissionInFlight=false;}
            return accepted;
        });
        attackFSM.setReloadRateResolver((slotIndex, scoped) -> {
            float rate = resolveSourceBankReloadRate(attackFSM.getWeaponBank(), slotIndex, scoped);
            if (!level().isClientSide && scoped && slotIndex == attackFSM.getActiveSlot()) {
                entityData.set(SNIPER_RELOAD_RATE_BITS, Float.floatToRawIntBits(rate));
            }
            return rate;
        });
        // Native admission requests MOVE; it does not call HurtInit immediately.
        // Shared impulse input and the one pending slot are consumed at MOVE.
        attackFSM.setKnockbackHandler((dir, speed, isKnockdown) -> {
            if (movementFSM != null) {
                sourceJumpAction.loseStartMembershipProvenance("accepted-movement-reaction");
                pendingOrdinaryReactionContact=null;
                movementFSM.requestHitReaction(dir,speed,isKnockdown);
            }
        });
        attackFSM.setRuntimeBridge(new UnitAttackRuntimeBridge(attackFSM));
    }

    private float resolveSourceBankReloadRate(SourceWeaponBank bank, int slot, boolean scoped) {
        boolean scopedStandard = scoped && !bank.alternate();
        boolean paper = unitType == UnitType.PAPER;
        boolean ranged = bank.slot(slot).weaponType != WeaponType.MELEE;
        var sniper = SourceEquipmentSkillRegistry.resolveSniperReloadRate(
                scopedStandard && paper && ranged && hasSourceSniperFeature(), scopedStandard, paper, ranged);
        return (1.0f + getSourceAttackSkillModifiers(slot, bank.alternate()).reloadRateAdd())
                * sniper.multiplier();
    }

    private boolean hasSourceSniperFeature() {
        // The native consumers query active E90 and persistent EA0 via 6CA770(1).
        return Boolean.TRUE.equals(getSourceGaugeFeature(1))
                || SourceEquipmentSkillRegistry.hasActiveSniperFeature(
                        getSourceEquipmentSkillId(), getHealth(), getMaxHealth());
    }

    @Nullable
    public SourceWeaponBank getSourceWeaponBank(String formId) {
        return sourceWeaponBanks.get(formId);
    }

    /** The stock NPC query addresses explicit indices in its standard bank.
     * Its -1 selector reads the currently bound magazine. */
    public boolean sourceAiHasMagazineRounds(int slot) {
        if(attackFSM==null || slot < -1 || slot >= AttackFSM.WEAPON_SLOT_COUNT)return false;
        if(slot==-1) {
            WeaponSlot bound=attackFSM.getWeaponSlot(getWeaponSlot());
            return bound!=null && bound.getAmmoCurrent()>0;
        }
        for(var bank:sourceWeaponBanks.values()){
            if(!bank.alternate())return bank.slot(slot).getAmmoCurrent()>0;
        }
        return false;
    }

    public SourceWeaponBank.ActorOrigin recoverLegacySourceActorOrigin(int weaponId) {
        return SourceWeaponBank.recoverLegacyActorOrigin(sourceWeaponBanks.values(), weaponId);
    }

    private WeaponSlot createWeaponSlot(@Nullable UnitDefinition def, int slot,
                                        WeaponType defaultType, WeaponRank defaultRank,
                                        float defaultDamage, float defaultRange,
                                        int defaultAmmo, int defaultCooldownTicks,
                                        int defaultComboMax) {
        var external = contentActorForm(def);
        if(external!=null&&!external.slots().containsKey(slot))return WeaponSlot.disabled();
        UnitDefinition.CombatWeapon combat = def != null ? def.getCombatWeapon(slot) : null;
        if (combat == null) {
            if (def != null) {
                return WeaponSlot.disabled();
            }
            return new WeaponSlot(defaultType, defaultRank, defaultDamage, defaultRange,
                    defaultAmmo, defaultCooldownTicks, defaultComboMax, Collections.emptyMap());
        }
        var behavior = sourceWeaponBehavior(def, combat);
        var common=commonActorDefinition(def);
        var specification=external!=null?external.definition().weapons().get(external.slots().get(slot))
                :common!=null?common.weapons().get("slot."+slot):dev.capsulearena.combat.SourceWeaponContentAdapter.document(combat);
        return WeaponSlot.fromContent(specification,behavior);
    }

    private static WeaponSlot sourceWeaponBehavior(UnitDefinition def, UnitDefinition.CombatWeapon combat) {
        return new WeaponSlot(combat.getType(), combat.getRank(), combat.getDamage(), combat.getRange(),
                combat.getAmmo(), combat.getCooldownTicks(), combat.getComboMax(), combat.getAnimations(),
                combat.getHitType(), combat.getDeliveryKind(), combat.getSpecialAttackFamily(),
                combat.getSourceWeaponId(), combat.getSourceProfile(), combat.getReloadTimeTicks())
                .withSourceReloadDefinition(dev.capsulearena.combat.SourceWeaponReload.definition(
                        combat.getSourceWeaponId()))
                .withSourceAnimationTicks(combat.getSourceAnimationTicks())
                .withSourceAnimationFrames(combat.getSourceAnimationFrames())
                .withSourceAnimationPlaybackRates(combat.getSourceAnimationPlaybackRates())
                .withSourceActionControls(combat.getSourceActionControls())
                .withSourceRushIdentity(Integer.parseInt(def.getUnitId()), def.getModelId())
                .withSourceAttackActionNames(combat.getSourceAttackActionNames())
                .withSourceReleaseTicks(combat.getSourceReleaseTicks())
                .withSourceReleaseFrames(combat.getSourceReleaseFrames())
                .withSourceSwordLightTimeline(
                        combat.getSourceSwordLightTimeline())
                .withSourceScriptPostSequenceHoldTicks20(
                        combat.getSourceScriptPostSequenceHoldTicks20())
                .withSourceScriptAnimationGate(combat.getSourceScriptAnimationGate());
    }

    /** The weapon a charging slot's reached stage fires: its own record, built like any
     * slot (0x6B5B70). A pack without the stage's weapon keeps the base record. */
    private WeaponSlot sourceChargeStageSlot(int slotIndex) {
        var charge = sourceChargeOf(slotIndex);
        int stage = sourceChargeStageAtFire;
        if (charge == null || stage <= 0 || stage >= charge.stages().size()) return null;
        var definition = getUnitDefinition();
        var base = definition == null ? null : definition.getCombatWeapon(slotIndex);
        var combat = base == null ? null : base.getChargeStageWeapon(charge.stages().get(stage).weapon());
        if (combat == null) return null;
        return WeaponSlot.fromContent(dev.capsulearena.combat.SourceWeaponContentAdapter.document(combat),
                sourceWeaponBehavior(definition, combat));
    }

    // =========================================================================
    // Attributes
    // =========================================================================

    /**
     * Default attribute template for all UnitEntity instances.
     * {@link #applyUnitStats()} overrides HP, speed, and boost from the
     * {@link UnitDefinition} when a unit ID is assigned.
     * No MC armor attribute (original uses defense stat). Knockback resistance is 0
     * because original knockback is handled entirely by AttackFSM.handleHit().
     */
    public static AttributeSupplier.Builder createAttributes() {
        // original does NOT use flat armor; damage scaling comes from attack/defense
        // stats through ArenaDamageFormula. MC's ARMOR attribute would cause a
        // double-reduction, so it is omitted.
        // Knockback resistance is 0.0 because original handles knockback entirely through
        // the HurtInit/KnockdownInit velocity formula in AttackFSM.handleHit().
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 500.0)         // 250 hearts (overridden per unit)
                .add(Attributes.MOVEMENT_SPEED, BASE_SPEED) // overridden per unit
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.0)  // original knockback handled by AttackFSM
                .add(Attributes.STEP_HEIGHT, 1.0);          // step up full blocks
    }

    // =========================================================================
    // Synched entity data
    // =========================================================================

    /**
     * Registers default values for all synched data fields.
     * Called once during entity construction. The values here are used until
     * the server first sets them (e.g., after setUnitId() applies stats).
     */
    private static final EntityDataAccessor<Long> SOURCE_MAP_TERRAIN_FLAGS =
            SynchedEntityData.defineId(UnitEntity.class, EntityDataSerializers.LONG);
    private static final long AUTHORED_TERRAIN_SAMPLE = 1L << 32;

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SOURCE_MAP_TERRAIN_FLAGS, 0L);
        builder.define(BOOST_GAUGE, BoostSystem.MAX_BOOST);
        builder.define(SOURCE_SP_CURRENT, 0);
        builder.define(SOURCE_ACTIVE_UNIT_SKILLS, "");
        builder.define(SOURCE_ACTIVE_UNIT_SKILL_MASK, 0);
        builder.define(SOURCE_CHARGE_ATTACHED_RECORD, 0);
        builder.define(SP_REPORTED_DAMAGE_RAW, 0);
        builder.define(SP_REPORTED_GAIN_RAW, 0);
        builder.define(SP_REPORTED_PACKET_SEQUENCE, 0);
        builder.define(SP_RECEIVED_DAMAGE_RAW, 0);
        builder.define(SP_RECEIVED_BASE_RAW, 0);
        builder.define(SP_RECEIVED_GAIN_RAW, 0);
        builder.define(LAST_SPECIAL_SP_BEFORE, 0);
        builder.define(LAST_SPECIAL_SP_AFTER, 0);
        builder.define(MAP_SP_CLEAR_SEQUENCE, 0);
        builder.define(MAP_SP_CLEAR_BEFORE, 0);
        builder.define(MAP_SP_CLEAR_AFTER, 0);
        builder.define(SPECIAL_SP_CONSUME_SEQUENCE, 0);
        builder.define(MOVEMENT_STATE, STATE_IDLE);
        builder.define(MOVEMENT_DIRECTION, 0);
        builder.define(MOVEMENT_FSM_STATE, MovementState.WAIT.getStateId());
        builder.define(MOVEMENT_BOOST_DIRECTION, 0);
        builder.define(MOVEMENT_BOOST_END_NO_ANI, false);
        builder.define(ORDINARY_JUMP_DISPLAY, "");
        builder.define(SOURCE_DIVE_INPUT_HELD, false);
        builder.define(SOURCE_SHIP_CONFIG_ADMITTED,false);
        builder.define(SOURCE_SHIP_TRIGGER_ADMITTED,false);
        builder.define(SOURCE_NATIVE_CARRIER_ADMITTED,false);
        builder.define(SOURCE_COMBAT_ITEM_ID, 0);
        builder.define(SOURCE_COMBAT_ITEM_REMAIN, 0);
        builder.define(SOURCE_COMBAT_ITEM_SELECTED, false);
        builder.define(SOURCE_COMBAT_ITEM_HUD_FRACTION, 0f);
        builder.define(SOURCE_COMBAT_ITEM_ACTION_TICKS, 0);
        builder.define(SOURCE_COMBAT_ITEM_USE_SEQUENCE, 0);
        builder.define(SOURCE_COMBAT_ITEM_APPLICATION_SEQUENCE, 0);
        builder.define(SOURCE_COMBAT_ITEM_ACTION_START_TICK, 0L);
        builder.define(SOURCE_COMBAT_ITEM_ACTION_UPDATES, 0);
        builder.define(LAST_SOURCE_COMBAT_ITEM_TARGET, -1);
        builder.define(LAST_SOURCE_COMBAT_ITEM_EFFECT, "");
        builder.define(LAST_SOURCE_COMBAT_ITEM_WARP_SLOT, -1);
        builder.define(LAST_SOURCE_COMBAT_ITEM_WARP_RANDOM, -1);
        builder.define(LAST_SOURCE_COMBAT_ITEM_WARP_X_BITS,
                Double.doubleToRawLongBits(0.0));
        builder.define(LAST_SOURCE_COMBAT_ITEM_WARP_Y_BITS,
                Double.doubleToRawLongBits(0.0));
        builder.define(LAST_SOURCE_COMBAT_ITEM_WARP_Z_BITS,
                Double.doubleToRawLongBits(0.0));
        builder.define(SOURCE_COMBAT_ITEM_WARP_SEQUENCE, 0);
        builder.define(SOURCE_COMBAT_ITEM_STATUS_ID, 0);
        builder.define(SOURCE_COMBAT_ITEM_STATUS_TICKS, 0);
        builder.define(SOURCE_COMBAT_ITEM_STATUSES, "");
        builder.define(WEAPON_SLOT, 0);                        // weapon slot 0 = melee
        builder.define(SOURCE_WEAPON_SELECTION_SEQUENCE, 0L);
        builder.define(ATTACK_STATE, ATTACK_NONE);
        builder.define(ATTACK_MOVEMENT_LOCKED, false);
        builder.define(SOURCE_SELECTION_MOVE_STOP, false);
        builder.define(SOURCE_ATTACK_MOVE_STOP, false);
        builder.define(SOURCE_ATTACK_STOP_ZEROING, 0);
        builder.define(SOURCE_ATTACK_JUMP_HOLD, JUMP_HOLD_NONE);
        builder.define(SOURCE_ATTACK_JUMP_ZEROING, 0);
        builder.define(SOURCE_SWORD_LIGHT_CONTROLS, "");
        builder.define(SOURCE_SCRIPT_POST_TICKS, 0);
        builder.define(SOURCE_CINEMATIC_CLOCK, "");
        builder.define(SOURCE_WEAPON_NODE_SCRIPT, "");
        builder.define(ATTACK_FSM_STATE, AttackState.IDLE.name());
        builder.define(SOURCE_SHIELD_CURRENT, 0.0f);
        builder.define(SOURCE_SHIELD_MAX, 0.0f);
        builder.define(ATTACK_COMBO_INDEX, 0);
        builder.define(ATTACK_ACTIVE_SLOT, 0);
        builder.define(MELEE_TARGET_ID, -1);
        builder.define(LOCKED_TARGET_ID, -1);
        builder.define(SOURCE_FUNNEL_LINKED_TARGET, false);
        builder.define(SOURCE_STEALTH_IDLE_UPDATES, 0);
        builder.define(HUD_WEAPON_ENABLED, "0,0,0,0");
        builder.define(HUD_WEAPON_SOURCE_IDS, "-1,-1,-1,-1");
        builder.define(HUD_WEAPON_AMMO_CURRENT, "0,0,0,0");
        builder.define(HUD_WEAPON_AMMO_MAX, "0,0,0,0");
        builder.define(HUD_WEAPON_AMMO_FILL, "0,0,0,0");
        builder.define(SOURCE_VISUAL_WEAPON_BANKS, "");
        builder.define(HUD_WEAPON_COOLDOWN_CURRENT, "0,0,0,0");
        builder.define(HUD_WEAPON_COOLDOWN_MAX, "0,0,0,0");
        builder.define(ATTACK_ACTION_SEQUENCE, 0);
        builder.define(ATTACK_PLAYBACK_SEQUENCE, 0);
        builder.define(ATTACK_MELEE_CONTINUATION_TICKS, 0);
        builder.define(ATTACK_ANIMATION_TOKEN, "idle");
        builder.define(ATTACK_ANIMATION_ID, "");
        builder.define(ATTACK_PLAYBACK_TOKEN, "idle");
        builder.define(ATTACK_PLAYBACK_ID, "");
        builder.define(ATTACK_PLAYBACK_SOURCE_MODEL, "");
        builder.define(ATTACK_PLAYBACK_SOURCE_ACTION, "");
        builder.define(ATTACK_PLAYBACK_SOURCE_FRAMES, 0);
        builder.define(ATTACK_PLAYBACK_RATE_BITS, Float.floatToRawIntBits(1.0f));
        builder.define(ATTACK_LOGICAL_RATE_BITS, Float.floatToRawIntBits(1.0f));
        builder.define(ATTACK_PLAYBACK_ENTRY_RATE_BITS, Float.floatToRawIntBits(1.0f));
        builder.define(ATTACK_PLAYBACK_CACHED_RATE_BITS, Float.floatToRawIntBits(1.0f));
        builder.define(ATTACK_PLAYBACK_STOP_STATE, 0);
        builder.define(ATTACK_PLAYBACK_FRAME_BITS, Float.floatToRawIntBits(0.0f));
        builder.define(ATTACK_PLAYBACK_WRITER_SERIAL, 0);
        builder.define(ATTACK_OWNER_AXIS_SOURCE_UPDATE,-1);
        builder.define(ATTACK_RUNTIME_FLAGS, (byte) 0);
        builder.define(OWNER_AXIS_MOTION_GENERATION, 0);
        builder.define(RANGED_INIT_MOVEMENT_STATE,MovementState.WAIT.getStateId());
        builder.define(RANGED_INIT_DIRECTION,0);
        builder.define(RANGED_INIT_GROUNDED,true);
        builder.define(RANGED_INIT_JUMP_STATE,0);
        builder.define(RANGED_INIT_TERRAIN_FLAGS,0);
        builder.define(RANGED_INIT_DISPOSITION,"NOT_APPLICABLE");
        builder.define(RANGED_INIT_COMMAND,0);
        builder.define(SOURCE_JUMP_AUTHORITY,"");
        builder.define(SOURCE_ALTERNATE_COMBAT_MODE, false);
        builder.define(SOURCE_SERVER_FORM_BANK, false);
        builder.define(SOURCE_AUTO_FORM_SEQUENCE, 0);
        builder.define(SOURCE_AUTO_FORM_TARGET, "");
        builder.define(SOURCE_FORM_PRESENTATION_COMMAND, "");
        builder.define(SOURCE_TRANSFORM_NOTIFY_MODE, 0);
        builder.define(SOURCE_TRANSFORM_DEFERRED, false);
        builder.define(SOURCE_TRANSFORM_JUMP_RESET, 0);
        builder.define(SPECIAL_ATTACK_FAMILY, SpecialAttackFamily.NONE.name());
        builder.define(SPECIAL_ATTACK_PHASE, SpecialAttackPhase.IDLE.name());
        builder.define(SPECIAL_PRIMARY_TARGET, -1);
        builder.define(SPECIAL_CAPTURE_POINT, "");
        builder.define(SPECIAL_HURT_OWNER_ID, -1);
        builder.define(SPECIAL_CONTROLLED_TARGET_COUNT, 0);
        builder.define(SPECIAL_AFFECTED_TARGET_COUNT, 0);
        builder.define(SPECIAL_AFFECTED_TARGET_IDS, "");
        builder.define(LAST_WEAPON_SOUND_ID, "");
        builder.define(LAST_HIT_SOUND_ID, "");
        builder.define(WEAPON_SOUND_SEQUENCE, 0);
        builder.define(HIT_SOUND_SEQUENCE, 0);
        builder.define(LAST_HIT_WEAPON_ID, -1);
        builder.define(LAST_HIT_TYPE_RAW, -1);
        builder.define(LAST_HURT_TYPE_RAW, -1);
        builder.define(LAST_STUN_BASE_RAW, 0);
        builder.define(LAST_STUN_FINAL_RAW, 0);
        builder.define(LAST_STUN_APPLIED_RAW, 0);
        builder.define(SOURCE_MELEE_STUN_ACCUMULATED_RAW, 0);
        builder.define(LAST_UNIT_HURT_STATE_RAW, SourceUnitHurtState.UNKNOWN.getSourceRaw());
        builder.define(CURRENT_UNIT_STATUS_RAW, SourceUnitHurtState.NORMAL.getSourceRaw());
        builder.define(SOURCE_KNOCKDOWN_BACK_SELECTED, false);
        builder.define(REACTION_SOURCE_UNIT, ""); builder.define(REACTION_SOURCE_ACTION, "");
        builder.define(REACTION_SOURCE_START_TICK, -1L); builder.define(REACTION_SOURCE_SEQUENCE, 0);
        builder.define(MC_ORDINARY_REACTION_CONTACT, "");
        builder.define(REACTION_SOURCE_RESUME_UPDATE, -1); builder.define(REACTION_SOURCE_UPDATES, 0);
        builder.define(REACTION_SOURCE_STAGE, "DONE"); builder.define(REACTION_SOURCE_FRAME, 0f);
        builder.define(REACTION_SOURCE_OPACITY_COUNTER, 0);
        builder.define(REACTION_SOURCE_DX, 0f); builder.define(REACTION_SOURCE_DZ, 0f); builder.define(REACTION_SOURCE_DY, 0f);
        builder.define(SOURCE_PULL_ATTACKER_ID, -1); builder.define(SOURCE_PULL_WEAPON_ID, 0);
        builder.define(SOURCE_ENVIRONMENT_LEVELS, new org.joml.Vector3f());
        builder.define(SOURCE_STOP_EFFECT, 0);
        builder.define(LAST_IMPACT_EFFECT_PATH, "");
        builder.define(HIT_REACTION_SEQUENCE, 0);
        builder.define(LAST_EQUIPMENT_CRITICAL, false);
        builder.define(LAST_EQUIPMENT_PACKET_DAMAGE_BEFORE, 0);
        builder.define(LAST_EQUIPMENT_PACKET_DAMAGE_AFTER, 0);
        builder.define(EQUIPMENT_CRITICAL_SEQUENCE, 0);
        builder.define(LAST_ATTACK_RANDOM_RAW, 0);
        builder.define(LAST_ATTACK_SCALAR_BITS, Float.floatToRawIntBits(1.0f));
        builder.define(LAST_ATTACK_PACKET_DAMAGE_BEFORE, 0);
        builder.define(LAST_ATTACK_PACKET_DAMAGE_AFTER, 0);
        builder.define(ATTACK_RANDOM_SEQUENCE, 0);
        builder.define(LAST_ATTACK_MAXIMIZED, false);
        builder.define(LAST_FATAL_ATTACK_AWAKENED, false);
        builder.define(LAST_FATAL_ATTACK_POWER_RAW, 0);
        builder.define(LAST_FATAL_ATTACK_MULTIPLIER_BITS,
                Float.floatToRawIntBits(1.0f));
        builder.define(LAST_FATAL_ATTACK_PACKET_DAMAGE_BEFORE, 0);
        builder.define(LAST_FATAL_ATTACK_PACKET_DAMAGE_AFTER, 0);
        builder.define(FATAL_ATTACK_AWAKENING_SEQUENCE, 0);
        builder.define(LAST_SNIPER_MANUAL_MODE_RAW, 0);
        builder.define(LAST_SNIPER_MANUAL_MULTIPLIER_BITS,
                Float.floatToRawIntBits(1.0f));
        builder.define(LAST_SNIPER_PACKET_DAMAGE_BEFORE, 0);
        builder.define(LAST_SNIPER_PACKET_DAMAGE_AFTER, 0);
        builder.define(LAST_SNIPER_DIRECTION_CLASS_RAW, 0);
        builder.define(LAST_SNIPER_MANUAL_FEATURE_ACTIVE, false);
        builder.define(SNIPER_MANUAL_SEQUENCE, 0);
        builder.define(SNIPER_RELOAD_RATE_BITS, Float.floatToRawIntBits(1.0f));
        builder.define(SOURCE_RESPAWNING, false);
        builder.define(SOURCE_MATCH_COMBAT_ACTIVE, true);
        builder.define(SOURCE_MATCH_AUTHORITY, "");
        builder.define(SOURCE_MATCH_TEAM, 0);
        builder.define(SOURCE_MATCH_RECEIVED_UNIT_SKILLS, "");
        builder.define(SOURCE_RESPAWN_TOTAL_TICKS, 0);
        builder.define(SOURCE_RESPAWN_REDUCTION_TICKS, 0);
        builder.define(SOURCE_RESPAWN_REMAINING_TICKS, 0);
        builder.define(SOURCE_RESPAWN_SEQUENCE, 0);
        builder.define(VACCINE_CLEANSE_SEQUENCE, 0);
        builder.define(LAST_VACCINE_CLEANSED_COUNT, 0);
        builder.define(ACTIVE_FUNNEL_COUNT, 0);
        builder.define(ACTIVE_FAKE_FUNNEL_COUNT, 0);
        builder.define(LAST_FAKE_FUNNEL_SCRIPT, "");
        builder.define(ACTIVE_REMOTE_MELEE_COUNT, 0);
        builder.define(LAST_REMOTE_MELEE_NODE, "");
        builder.define(ACTIVE_COMBAT_PROFILE_ID, "current-client");
        builder.define(RUSH_PHASE, RushRuntime.Phase.IDLE.name());
        builder.define(RUSH_TARGET_ID, -1);
        builder.define(RUSH_DAMAGE_PULSES,0);builder.define(RUSH_FINISH_QUERIES,0);builder.define(RUSH_DAMAGE_HITS,0);
        builder.define(UNIT_ID, UnitRegistry.DEFAULT_UNIT_ID);
        builder.define(TEST_FIXTURE_GENERATION, 0);
        builder.define(CAMERA_INPUT_ENABLED,true);
        builder.define(CAMERA_INPUT_SCALE,1.0f);
        builder.define(CAMERA_INPUT_DISABLE_SEQUENCE,0);
        builder.define(CAMERA_SCOPE_SEQUENCE,0);
        builder.define(CAMERA_SCOPED,false);
        builder.define(WEAPON_CURSOR_VISIBLE,true);
        builder.define(FUNNEL_REQUEST_SEQUENCE,0);
        builder.define(FUNNEL_REQUEST_ACCEPTED,true);
        builder.define(MAP_ATTACK_POINT_COUNT,0);
        builder.define(MAP_TRACE_ENTITY_ID,-1);
        builder.define(MAP_DAMAGE_PULSE_COUNT,0);builder.define(MAP_DAMAGE_HIT_COUNT,0);
        builder.define(MAP_CLEAR_QUERY_COUNT,0);
        builder.define(MAP_STOP_SEEN,false);
        builder.define(SOURCE_CUSTOM_MOVEMENT_LOADOUT, "");
        builder.define(SOURCE_CUSTOM_LOADOUT_OBSERVED, false);
        builder.define(SOURCE_SIDE_INPUTS_OBSERVED,false);
        builder.define(SOURCE_EQUIPMENT_SKILL_ID, 0);
        builder.define(SOURCE_LEADER, false);
        builder.define(SOURCE_SPEED_MULTIPLIER_BITS,
                Float.floatToRawIntBits(SourceSpeedMultiplierRuntime.DEFAULT));
        builder.define(SOURCE_ACTIVE_STATUS_SKILL_IDS, "");
        builder.define(TRANSFORM_VISUAL_UNIT_ID, "");
        builder.define(TRANSFORM_SOURCE_UNIT_ID, "");
        builder.define(TRANSFORM_TARGET_UNIT_ID, "");
        builder.define(SOURCE_MODEL_BASE_SCALE_RAW, 0.0f);
        builder.define(MC_MODEL_ORIGIN_FORM, "");
        builder.define(TRANSFORM_ANIMATION_ACTION, "");
        builder.define(TRANSFORM_DURATION_TICKS, 0);
        builder.define(TRANSFORM_SOURCE_START_TICK, 0L);
        builder.define(TRANSFORM_SOURCE_UPDATES, 0);
        builder.define(TRANSFORM_SOURCE_INITIAL_RATE, 1.0f);
        builder.define(TRANSFORM_COMMIT_TICK, 0);
        builder.define(SOURCE_TRANSFORM_LOCAL_READY_TICKS, 0);
        builder.define(CONTENT_ACTOR_INPUTS, "");
        builder.define(SOURCE_AMMO_RESETS_USED, 0);
        builder.define(SOURCE_MODE1_PULSE_SEQUENCE, 0);
    }

    /**
     * Called on the client when a synched data field changes (received from server).
     * <p>
     * We intercept MOVEMENT_STATE changes to reset the animation start tick,
     * so the renderer knows when to restart the current animation from frame 0.
     * This only applies to non-controlling clients (other players' mechs);
     * the controlling client tracks its own animation start tick in
     * {@link #clientTickMovement}.
     */
    @Override
    public void onSyncedDataUpdated(List<SynchedEntityData.DataValue<?>> values) {
        super.onSyncedDataUpdated(values);
        if(level().isClientSide){
            reconcileLocalMeleeStart();
            observeLocalMapCameraClock();
            observeLocalSpecialCameraWindow();
            boolean formCommandChanged=values.stream().anyMatch(value->value.id()==SOURCE_FORM_PRESENTATION_COMMAND.id());
            var command=sourceAutoFormClientBaseline&&!formCommandChanged?null
                    :dev.capsulearena.combat.SourceFormPresentationCommand.decode(entityData.get(SOURCE_FORM_PRESENTATION_COMMAND));
            if(!sourceAutoFormClientBaseline){
                sourceAutoFormPresentation.baselineNotification(command==null?0:command.sequence());sourceAutoFormClientBaseline=true;
            }else if(formCommandChanged){
                if(command==null){sourceAutoFormPresentation.cancel();sourceFormVisualCommand=null;}
                else{
                    sourceAutoFormPresentation.receive(command.envelope(),tickCount+(double)
                            net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true));
                    var accepted=sourceAutoFormPresentation.envelope();
                    if(accepted!=null&&accepted.notification()==command.sequence())sourceFormVisualCommand=command;
                }
            }
            String action=entityData.get(TRANSFORM_ANIMATION_ACTION);
            if(!isAlive()||isSourceRespawning()||isSourceReactionMovementLocked()
                    ||sourceFormVisualCommand!=null&&sourceFormVisualCommand.replacedBy(
                            getCombatActionSequence(),getSourceCombatItemUseSequence(),getSyncedAttackFsmState()!=AttackState.IDLE))sourceAutoFormPresentation.cancel();
            else if(action.isBlank())sourceAutoFormPresentation.serverReleased();
            var active=sourceAutoFormPresentation.envelope();
            if(active!=null&&!active.profile().source().equals(getUnitId())&&!active.profile().target().equals(getUnitId()))sourceAutoFormPresentation.cancel();
            // Ingest each complete S2C tuple, not only whichever tuple remains
            // at the next tick/draw. Several packets can arrive between draws.
            if(values.stream().anyMatch(value->value.id()==SOURCE_JUMP_AUTHORITY.id()))
                getAuthoritativeSourceJumpSnapshot();
            // Cancellation is a gameplay lifecycle decision, not a draw
            // observation. Offscreen/cull intervals must not retain an old
            // terminal through a complete attack/item/reaction/form cycle.
            if(isSourceJumpPresentationInterrupted())discardSourceJumpTerminalPresentation();
        }
        // Native assignValues invokes this only after every field in one S2C
        // batch is committed. Per-field callbacks expose intermediate tuples;
        // tick polling loses two valid admissions delivered in the same tick.
        // This test observer does not write gameplay, input or renderer state.
        if (Boolean.getBoolean("capsulearena.tests.enabled") && level().isClientSide)
            dev.capsulearena.test.ArenaSameAniMeleeClientTest.observeReplicatedAdmission(this, values);
        if (Boolean.getBoolean("capsulearena.tests.enabled") && level().isClientSide)
            dev.capsulearena.test.ArenaType1AutoFormClientTest.observeReplication(this);
        if(level().isClientSide&&dev.capsulearena.combat.SourceCombatEventObservation.watches(getUUID()))
            observeCombatEvent("client-metadata-applied",getOrdinaryReactionContact(),
                    java.util.Map.of("dataIds",values.stream().map(value->value.id()).toList()));
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if(SOURCE_PULL_ATTACKER_ID.equals(key)&&level().isClientSide&&entityData.get(SOURCE_PULL_ATTACKER_ID)>=0)
            dev.capsulearena.client.SourcePullPresentation.start(this);
        // The weapon id follows the attacker id in each update, so both are read here.
        if(SOURCE_PULL_WEAPON_ID.equals(key)&&level().isClientSide&&entityData.get(SOURCE_PULL_WEAPON_ID)!=0)
            startClientSourcePull();
        if(SOURCE_ENVIRONMENT_LEVELS.equals(key)&&level().isClientSide&&getUnitDefinition()!=null)
            applySourceMovementAndBoostStats(getUnitDefinition());
        if(SOURCE_TRANSFORM_JUMP_RESET.equals(key)&&level().isClientSide){
            invalidateClientFreeJumpGravity("source-transform-jump-reset");
            clientSourceJumpActive=false;clientSourceJumpReleased=false;clientSourceJumpFrames=0;
            doubleJumpUsedClient=false;clientJumpTicks=clientHoverTicks=clientLandingTicks=0;clientSourceLandingActive=false;
        }
        if (Boolean.getBoolean("capsulearena.tests.enabled") && level().isClientSide
                && (ATTACK_OWNER_AXIS_SOURCE_UPDATE.equals(key) || ATTACK_FSM_STATE.equals(key)))
            dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeSourceSnapshot(this,
                    ATTACK_OWNER_AXIS_SOURCE_UPDATE.equals(key) ? "client-age-notification" : "client-state-notification");
        if(CONTENT_ACTOR_INPUTS.equals(key)&&level().isClientSide){
            var decoded=dev.capsulearena.data.ContentActorBindings.decode(entityData.get(CONTENT_ACTOR_INPUTS));
            validateContentActorInputs(decoded);contentActorInputs=decoded;sourceWeaponBanks.clear();contentActorReconfigure=true;
            applyUnitStats(false);
        }
        if (UNIT_ID.equals(key) && this.level().isClientSide) {
            clearClientOwnerAxisCursor();
            clientOwnerAxisMotionLedger.retireThrough(getOwnerAxisMotionGeneration());
            // The server owns unit/form changes. Reload the complete form-local
            // profile when that identity arrives; otherwise the controlling
            // client keeps constructor movement/boost values after spawn or transform.
            applyUnitStats(false);
        }
        if ((SOURCE_CUSTOM_MOVEMENT_LOADOUT.equals(key)
                || SOURCE_CUSTOM_LOADOUT_OBSERVED.equals(key)) && this.level().isClientSide) {
            applySourceCustomMovementLoadoutFromSyncedData();
            applyUnitStats(false);
        }
        if ((SOURCE_EQUIPMENT_SKILL_ID.equals(key)
                || SOURCE_LEADER.equals(key)
                || SOURCE_SPEED_MULTIPLIER_BITS.equals(key))
                && this.level().isClientSide) {
            applySourceMovementAndBoostStats(getUnitDefinition());
        }
        if ((SOURCE_COMBAT_ITEM_STATUSES.equals(key) || SOURCE_ACTIVE_UNIT_SKILLS.equals(key)
                || SOURCE_MATCH_RECEIVED_UNIT_SKILLS.equals(key)
                || SOURCE_CHARGE_ATTACHED_RECORD.equals(key))
                && this.level().isClientSide) {
            // The ordered status payload is authoritative, but max boost and
            // regeneration are derived values on both logical sides. Rebuild
            // the client prediction/HUD source immediately when it changes.
            applySourceMovementAndBoostStats(getUnitDefinition());
        }
        if (SOURCE_COMBAT_ITEM_WARP_SEQUENCE.equals(key)
                && this.level().isClientSide
                && entityData.get(SOURCE_COMBAT_ITEM_WARP_SEQUENCE) > 0
                && getLastSourceCombatItemTargetId() == getId()) {
            Vec3 destination = new Vec3(
                    Double.longBitsToDouble(entityData.get(
                            LAST_SOURCE_COMBAT_ITEM_WARP_X_BITS)),
                    Double.longBitsToDouble(entityData.get(
                            LAST_SOURCE_COMBAT_ITEM_WARP_Y_BITS)),
                    Double.longBitsToDouble(entityData.get(
                            LAST_SOURCE_COMBAT_ITEM_WARP_Z_BITS)));
            setPos(destination);
            setDeltaMovement(Vec3.ZERO);
            if (movementFSM != null) {
                movementFSM.setPosition(destination);
                movementFSM.setVelocity(Vec3.ZERO);
            }
        }
        if (MOVEMENT_STATE.equals(key) && this.level().isClientSide) {
            int newState = this.entityData.get(MOVEMENT_STATE);
            if (newState != clientPrevMovementState) {
                clientAnimStartTick = this.tickCount;
                clientPrevMovementState = newState;
            }
        }
        if (ATTACK_MOVEMENT_LOCKED.equals(key)) {
            attackMovementLocked = this.entityData.get(ATTACK_MOVEMENT_LOCKED);
        }
        if ((ATTACK_FSM_STATE.equals(key)
                || ATTACK_COMBO_INDEX.equals(key)
                || ATTACK_ACTIVE_SLOT.equals(key)
                || ATTACK_ANIMATION_TOKEN.equals(key)
                || ATTACK_ANIMATION_ID.equals(key)
                || HIT_REACTION_SEQUENCE.equals(key)
                || ATTACK_ACTION_SEQUENCE.equals(key)
                || ATTACK_PLAYBACK_SEQUENCE.equals(key))
                && this.level().isClientSide) {
            clientAnimStartTick = this.tickCount;
            if (Boolean.getBoolean("capsulearena.tests.enabled")
                    && (HIT_REACTION_SEQUENCE.equals(key)
                        || ATTACK_FSM_STATE.equals(key)
                        || ATTACK_ACTION_SEQUENCE.equals(key)
                        || ATTACK_PLAYBACK_SEQUENCE.equals(key))) {
                CapsuleArena.LOGGER.info(
                        "[Arena client combat sync] entity={} gameTick={} entityTick={} key={} reactionSeq={} actionSeq={} playbackSeq={} fsm={} token={} anim={} rawToken={} rawAnim={}",
                        getId(), level().getGameTime(), tickCount,
                        HIT_REACTION_SEQUENCE.equals(key) ? "HIT_REACTION_SEQUENCE"
                                : ATTACK_FSM_STATE.equals(key) ? "ATTACK_FSM_STATE"
                                : ATTACK_PLAYBACK_SEQUENCE.equals(key)
                                ? "ATTACK_PLAYBACK_SEQUENCE" : "ATTACK_ACTION_SEQUENCE",
                        entityData.get(HIT_REACTION_SEQUENCE),
                        entityData.get(ATTACK_ACTION_SEQUENCE),
                        entityData.get(ATTACK_PLAYBACK_SEQUENCE),
                        entityData.get(ATTACK_FSM_STATE),
                        entityData.get(ATTACK_ANIMATION_TOKEN),
                        entityData.get(ATTACK_ANIMATION_ID),
                        entityData.get(ATTACK_PLAYBACK_TOKEN),
                        entityData.get(ATTACK_PLAYBACK_ID));
            }
        }
        if (ACTIVE_COMBAT_PROFILE_ID.equals(key) && this.level().isClientSide
                && getActiveCombatProfileId().startsWith("server-rush-")) {
            if (!installServerRushProfileSlot()) {
                CapsuleArena.LOGGER.warn(
                        "[Arena rush] client could not install synchronized profile={} unit={}",
                        getActiveCombatProfileId(), getUnitId());
            }
        }
    }

    // --- Unit ID accessors ---

    public String getUnitId() {
        return this.entityData.get(UNIT_ID);
    }
    /** Public admission adapters cannot replace a controller-owned or detached source-room unit. */
    public boolean hasSourceRoomBinding() { return sourceBattleRespawnRoom != null || sourceDeathMatchOwned; }

    public void setUnitId(String unitId) {
        contentActorInputs=dev.capsulearena.data.ContentActorBindings.EMPTY;
        entityData.set(CONTENT_ACTOR_INPUTS,"");resolvedActorMotion=null;appliedCommonActorInputs=null;contentActorReconfigure=false;
        boolean newMcModel = !level().isClientSide && !isAddedToLevel() && tickCount == 0
                && sourceRetainedRangeClock == null && sourceRetainedRangeClocks.isEmpty();
        invalidateSourceRetainedModels("explicit-unit-model-replacement");
        sourceUnitSkillActivation.clear();
        sourceAutoFormPresentation.clear();
        sourceAutoFormClientBaseline=false;
        sourceFormVisualCommand=null;
        entityData.set(SOURCE_FORM_PRESENTATION_COMMAND, "");
        sourceType1SkillState.clear();sourceTransformNotifications.clear();sourceServerBaseForm=unitId;
        sourceRestoredFormTarget="";
        entityData.set(SOURCE_SERVER_FORM_BANK,false);
        entityData.set(SOURCE_AUTO_FORM_SEQUENCE,0);entityData.set(SOURCE_AUTO_FORM_TARGET,"");
        entityData.set(SOURCE_MODE1_PULSE_SEQUENCE,0);
        publishSourceTransformNotificationState();
        entityData.set(SOURCE_ACTIVE_UNIT_SKILLS, "");
        entityData.set(SOURCE_ACTIVE_UNIT_SKILL_MASK, 0);
        sourceChargePresentation.stop();sourceChargePresentation.drainCues();
        entityData.set(SOURCE_CHARGE_ATTACHED_RECORD, 0);
        pendingTransformUnitId = null;
        entityData.set(SOURCE_ALTERNATE_COMBAT_MODE, false);
        sourcePrimaryShieldCrashed = false;
        sourceAlternateShieldCrashed = false;
        syncAttackRuntimeFlags();
        clearTransformVisual();
        this.entityData.set(UNIT_ID, unitId);
        resetSourceModelBaseScale();
        applyUnitStats(true);
        if (newMcModel) initializeSourceRetainedModels();
        // applyUnitStats() replaced the AttackFSM, but tracking clients still
        // hold the previous unit's published action (state, playback ANI/OBS).
        // UNIT_ID alone would go out with that snapshot, and the renderer would
        // play the old unit's clip on the new model. Publish the replacement in
        // the same batch, as installSourceTagSortie() does. A not-yet-added
        // entity has published nothing yet and keeps its first-tick publication.
        if(!level().isClientSide&&isAddedToLevel())syncAttackFsmSnapshot();
    }

    private void initializeSourceRetainedModels() {
        var models = new java.util.LinkedHashMap<String, dev.capsulearena.combat.SourceRetainedRangeClock>();
        for (var entry : sourceWeaponBanks.entrySet()) {
            var definition = UnitRegistry.getUnit(entry.getKey());
            if (definition == null || !needsRetainedRangeClock(definition, entry.getValue())) continue;
            var clock = dev.capsulearena.combat.SourceRetainedRangeClock.newMcModel(entry.getKey(), definition.getModelId());
            if (clock != null) models.put(entry.getKey(), clock);
        }
        sourceRetainedRangeClocks = Map.copyOf(models);
        sourceRetainedRangeClock = models.get(getUnitId());
    }

    private void invalidateSourceRetainedModels(String reason) {
        for (var clock : sourceRetainedRangeClocks.values()) {
            if (clock != sourceRetainedRangeClock) clock.invalidate(reason);
        }
        sourceRetainedRangeClocks = Map.of();
        if (sourceRetainedRangeClock != null) sourceRetainedRangeClock.invalidate(reason);
    }
    /** MC item deployment can select a form that the original reaches through
     * its paired bank. Arrange that initial form using the existing real bank
     * commit, not a fabricated R event or a nullable ChangeAni clock. This is
     * an explicit spawn adapter; live setUnitId and actual R keep their source
     * semantics. Only a newly created, unridden server entity may use it. */
    public boolean initializeDeployedForm(String selectedForm) {
        if(level().isClientSide||tickCount!=0||isVehicle()||UnitRegistry.getUnit(selectedForm)==null)return false;
        String constructor=dev.capsulearena.combat.SourceFormDeployment.constructorForm(selectedForm);
        setUnitId(constructor);
        if(!constructor.equals(selectedForm)){
            pendingTransformUnitId=selectedForm;
            commitPendingTransform();
            clearTransformVisual();
            movementFSM.waitInit();
        }
        entityData.set(SOURCE_SERVER_FORM_BANK,isSourceAlternateCombatMode());
        return getUnitId().equals(selectedForm)
                &&isSourceAlternateCombatMode()==dev.capsulearena.combat.SourceFormDeployment.alternateAtDeployment(selectedForm);
    }
    /** Native model-constructor baseline; missing source profiles retain the
     * pre-existing explicitly authored Minecraft compatibility scale. */
    private void resetSourceModelBaseScale() {
        if(level().isClientSide)return;
        var definition=getUnitDefinition();
        entityData.set(MC_MODEL_ORIGIN_FORM,getUnitId());
        entityData.set(SOURCE_MODEL_BASE_SCALE_RAW,definition==null?0f:
                definition.getScale()*dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
    }
    public float getSourceModelBaseScaleRaw() {
        float raw=entityData.get(SOURCE_MODEL_BASE_SCALE_RAW);
        if(raw>0&&Float.isFinite(raw))return raw;
        var definition=getUnitDefinition();
        if(definition==null)return 0f;
        return definition.getScale()*dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    }
    public float getSourceModelBaseScaleBlocks() {
        return getSourceModelBaseScaleRaw()/dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    }
    public String getModelOriginFormId() {
        String form=entityData.get(MC_MODEL_ORIGIN_FORM);
        return form.isBlank()?getUnitId():form;
    }
    private boolean acceptsSavedModelOrigin(String form) {
        if(form.equals(getUnitId()))return true;
        var origin=UnitRegistry.getUnit(form);
        var edge=origin==null?null:origin.getTransformation();
        return edge!=null&&edge.getTargetUnitId().equals(getUnitId());
    }
    /** Round-local deck capacity snapshot, NOT NBT or a permission to spawn.
     * Source 00666470 parks persistent controllers, first normalizing its
     * alternate model; duplicate roots must keep distinct sortie snapshots. */
    public record SourceTagSortieState(java.util.Map<String, java.util.List<SourceWeaponBank.SlotState>> banks,
                                      java.util.Map<String,Float> shields, int ammoResetsUsed) {
        public SourceTagSortieState {
            var copy = new java.util.LinkedHashMap<String, java.util.List<SourceWeaponBank.SlotState>>();
            banks.forEach((form,slots) -> copy.put(form,java.util.List.copyOf(slots)));
            banks = java.util.Map.copyOf(copy);
            shields = java.util.Map.copyOf(shields);
            if (!shields.keySet().equals(banks.keySet()) || shields.values().stream().anyMatch(v -> !Float.isFinite(v) || v < 0))
                throw new IllegalArgumentException("source form-local shields");
            if (ammoResetsUsed < 0) throw new IllegalArgumentException("ammo resets used");
        }
    }
    public SourceTagSortieState captureSourceTagSortie(dev.capsulearena.battle.SourceTagMatchController owner) {
        return captureSourceTagSortie(owner,0);
    }
    public SourceTagSortieState captureSourceTagSortie(dev.capsulearena.battle.SourceTagMatchController owner,int shieldRepairWord) {
        if(level().isClientSide || owner != sourceDeathMatchController) throw new IllegalStateException("foreign tag owner");
        var rows = new java.util.LinkedHashMap<String, java.util.List<SourceWeaponBank.SlotState>>();
        var shields = new java.util.LinkedHashMap<String,Float>();
        sourceWeaponBanks.forEach((form,bank) -> rows.put(form,bank.snapshot()));
        sourceWeaponBanks.forEach((form,bank) -> {
            var profile=UnitRegistry.getUnit(form).getGuardProfile();
            var guard=bank.guardState(profile);
            int raw=dev.capsulearena.data.ArenaStatAdapter.toSourceDamage(guard.getGuardHp());
            int repaired=(int)dev.capsulearena.battle.SourceTagSwitchRuntime.repairedShield(raw,profile.capacityRaw(),shieldRepairWord);
            shields.put(form,dev.capsulearena.data.ArenaStatAdapter.toMinecraftDamage(repaired));
        });
        return new SourceTagSortieState(rows,shields,getSourceAmmoResetsUsed());
    }
    /** Conservative MC admission until the entire local 0067CD90 gate and tag
     * animation are signed: do not interrupt attacks/controlled targets/actors. */
    public boolean canParkSourceTagSortie(dev.capsulearena.battle.SourceTagMatchController owner) {
        return !level().isClientSide && owner == sourceDeathMatchController && isAlive()
                && isSourceMatchCombatActive() && !isSourceRespawning()
                && pendingTransformUnitId == null && getTransformAnimationAction().isBlank()
                && attackFSM.getCurrentState() == AttackState.IDLE
                && funnelRuntime.getActiveActorCount(level()) == 0
                && remoteMeleeRuntime.getActiveActorCount(level()) == 0;
    }
    /** Server-only authority lookup; never recover ownership from saved NBT. */
    public dev.capsulearena.battle.SourceTagMatchController sourceTagController() {
        return !level().isClientSide && sourceDeathMatchController instanceof dev.capsulearena.battle.SourceTagMatchController tag ? tag:null;
    }
    public dev.capsulearena.battle.SourceGridMatchController sourceGridController() {
        return !level().isClientSide && sourceDeathMatchController instanceof dev.capsulearena.battle.SourceGridMatchController grid ? grid:null;
    }
    public boolean installSourceTagSortie(dev.capsulearena.battle.SourceTagMatchController owner,
                                          String root, @Nullable SourceTagSortieState state) {
        return installSourceTagSortie(owner, root, state, true);
    }
    /** Synchronous profile/capacity fence. Keeps entity, passenger, round,
     * death sequence and HP under the controller's authority. Null means a
     * previously unused sortie. Pilot+5 fatal SP is shared and unchanged by the
     * zero-delta native tag calls; it is NOT either shield.
     * <p>Weapons, on a deck change ({@code deckChange}: a tag, or a respawn onto
     * another sortie), follow ChangeUnitDeck (0x666470): the new entry's banks
     * are rebuilt over the outgoing unit's bank positions (0x6BB150: populated
     * slots refill to the record's ammo, reload and cooldown stay with the
     * position), then, because the client's {@code connect} setting
     * ({@code CGameApp+0x150}, read as 1 in the original client) makes
     * {@code 0x48D7D0} true in a battle scene, the standard bank's four reloads
     * are zeroed (0x6671A5); an entry without a transform model has no
     * alternate bank (0x667257). No weapon state is kept for a sortie's next
     * turn. A respawn of the same sortie keeps the banks CUnit::Add left. The
     * shields parked per sortie are the server's own persistence. */
    public boolean installSourceTagSortie(dev.capsulearena.battle.SourceTagMatchController owner,
                                          String root, @Nullable SourceTagSortieState state, boolean deckChange) {
        if(level().isClientSide || owner != sourceDeathMatchController || UnitRegistry.getUnit(root) == null) return false;
        var rootDefinition = SourceWeaponBank.definition(root);
        if(rootDefinition == null) return false;
        SourceWeaponBank outgoingStandard = null, outgoingAlternate = null;
        for(var bank : sourceWeaponBanks.values()) if(bank.alternate()) outgoingAlternate = bank; else outgoingStandard = bank;
        String partner = rootDefinition.alternateFormId();
        var partnerUnit = partner == null || partner.isBlank() ? null : UnitRegistry.getUnit(partner);
        var restored = new java.util.LinkedHashMap<String,SourceWeaponBank>();
        if(deckChange) {
            var standard = createSourceWeaponBank(UnitRegistry.getUnit(root), false);
            standard.rebuildOver(outgoingStandard);
            var zeroed = new java.util.ArrayList<SourceWeaponBank.SlotState>();
            for(var slot : standard.snapshot())
                zeroed.add(new SourceWeaponBank.SlotState(slot.weaponId(), slot.ammo(), 0f, slot.cooldown()));
            if(!standard.restore(zeroed)) return false;
            // 0x6671E0: the last tag request named a marked entry (+0x2F14, tag mode).
            if(sourceTagCarryRequested) {
                int carrySlot = sourceTagCarryDeckSlot(root);
                // An unmarked entry keeps +0x604 = -1 (0x664EE0), and the original then
                // writes far outside the weapon arrays; the port writes nothing.
                if(carrySlot < 0) CapsuleArena.LOGGER.warn("[Arena tag carry] request flag set for unmarked entry {}", root);
                else if(!standard.restoreTagCarry(carrySlot, sourceTagCarry)) return false;
            }
            restored.put(root, standard);
            if(partnerUnit != null) {
                var alternate = createSourceWeaponBank(partnerUnit, true);
                alternate.rebuildOver(outgoingAlternate);
                restored.put(partner, alternate);
            }
        } else {
            if(outgoingStandard != null && outgoingStandard.formId().equals(root)) restored.put(root, outgoingStandard);
            if(partnerUnit != null && outgoingAlternate != null && outgoingAlternate.formId().equals(partner))
                restored.put(partner, outgoingAlternate);
        }
        if(state != null) for(var entry : restored.entrySet()) {
            Float shield = state.shields().get(entry.getKey());
            if(shield == null) continue;
            var definition = UnitRegistry.getUnit(entry.getKey());
            if(!entry.getValue().guardState(definition.getGuardProfile()).restoreCapacity(shield)) return false;
        }
        releaseControlledSpecialTargets(); specialAttackSession.clear();
        pendingTransformUnitId = null; clearTransformVisual();
        originalGuardInputHeld = originalSniperInputHeld = originalPrimaryAttackInputHeld = false;
        networkJumpInputHeld = networkBoostInputHeld = networkDashInputHeld = networkDiveInputHeld = false;
        networkMovementFrames.clear(); networkMovementDirection = 0;
        cameraAimPosition = null; cameraAimDirection = null;
        cameraAimPressLockTick = Integer.MIN_VALUE;
        for(int slot=0;slot<sourceMuzzleSnapshots.length;slot++) clearSourceMuzzleSnapshot(slot);
        sourceWeaponBanks.clear(); sourceWeaponBanks.putAll(restored);
        entityData.set(SOURCE_AMMO_RESETS_USED, state == null ? 0 : state.ammoResetsUsed());
        entityData.set(SOURCE_ALTERNATE_COMBAT_MODE,false);
        entityData.set(MC_MODEL_ORIGIN_FORM,root);
        // Native ChangeUnitDeck clears all ten even when root ID is unchanged.
        sourceSwordLightSlots.reconstruct(UnitRegistry.getUnit(root), true);
        entityData.set(UNIT_ID,root); applyUnitStats(false);
        initAttackFSM(getUnitDefinition());
        setWeaponSlot(rootDefinition.defaultSlot()); restorePilotWeaponSelection();
        sourceType1SkillState.clear();sourceTransformNotifications.clear();sourceServerBaseForm=root;
        entityData.set(SOURCE_SERVER_FORM_BANK,false);publishSourceTransformNotificationState();
        publishSourceSpSnapshot();
        movementFSM.waitInit(); setDeltaMovement(Vec3.ZERO);
        var stdDef = UnitRegistry.getUnit(root);
        var stdGuard = stdDef != null && restored.containsKey(root)
                ? restored.get(root).guardState(stdDef.getGuardProfile()) : null;
        var altGuard = partnerUnit != null && partner != null && restored.containsKey(partner)
                ? restored.get(partner).guardState(partnerUnit.getGuardProfile()) : null;
        sourcePrimaryShieldCrashed = stdGuard != null && stdGuard.hasShieldPool() && stdGuard.isShieldDepleted();
        sourceAlternateShieldCrashed = altGuard != null && altGuard.hasShieldPool() && altGuard.isShieldDepleted();
        syncAttackFsmSnapshot(); return true;
    }
    public int getTestFixtureGeneration() { return entityData.get(TEST_FIXTURE_GENERATION); }
    public boolean isSourceCameraInputEnabled() {return entityData.get(CAMERA_INPUT_ENABLED);}

    private record LocalMapCameraResume(int rider, String form, int playback, int disableSequence, int resumeTick) {}
    private LocalMapCameraResume localMapCameraResume;
    private record LocalRangedCameraPoint(int rider, String form, int playback, int slot,
                                          int firstSourceUpdate, int observedClientTick, int attackPoint) {}
    private LocalRangedCameraPoint localRangedCameraPoint;
    private boolean localSpecialCameraWindowLatched;
    private int localSpecialCameraDisableSequence = -1;

    private boolean inLocalClosedSpecialOrHurtCameraWindow() {
        var pilot = getRiderPlayer();
        if (!level().isClientSide || !isControlledByLocalInstance() || pilot == null
                || !isAlive() || isSourceRespawning()) {
            return false;
        }
        if (getCurrentSourceUnitStatus() == SourceUnitHurtState.SPECIAL_HURT
                || getSyncedAttackFsmState() == AttackState.SPECIAL_HURT
                || getSourceSpecialHurtOwnerId() != -1) {
            return true;
        }
        if (!isSourceMatchCombatActive() || isSourceReactionMovementLocked()) {
            return false;
        }
        AttackState state = getSyncedAttackFsmState();
        if (state == AttackState.SPECIAL_MELEE_ATTACK) {
            return getSpecialAttackPhase() == SpecialAttackPhase.CINEMATIC;
        }
        if (state == AttackState.SPECIAL_RANGED_ATTACK) {
            return getSpecialAttackPhase() == SpecialAttackPhase.CINEMATIC || passedLocalRangedCameraPoint();
        }
        return false;
    }

    private void observeLocalSpecialCameraWindow() {
        if (!level().isClientSide || !isControlledByLocalInstance() || getRiderPlayer() == null || !isAlive()) {
            localSpecialCameraWindowLatched = false;
            localSpecialCameraDisableSequence = -1;
            return;
        }
        if (inLocalClosedSpecialOrHurtCameraWindow()) {
            localSpecialCameraWindowLatched = true;
            localSpecialCameraDisableSequence = getSourceCameraDisableSequence();
        }
    }

    /**
     * Map combo's first authored attack point re-enables input (6C73B0).
     * Project that local presentation event from the admitted playback.
     * The server still owns both the effect release and the synchronized flag.
     */
    private void observeLocalMapCameraClock() {
        var pilot = getRiderPlayer();
        if (!isControlledByLocalInstance() || pilot == null || attackFSM == null
                || getSyncedAttackFsmState() != AttackState.SPECIAL_MAP_WEAPON_COMBO) {
            localMapCameraResume = null;
            return;
        }
        int playback = getCombatPlaybackSequence();
        String form = getUnitId();
        if (localMapCameraResume != null && localMapCameraResume.playback() == playback
                && localMapCameraResume.rider() == pilot.getId() && localMapCameraResume.form().equals(form)) return;
        var weapon = attackFSM.getWeaponSlot(getCombatActiveSlot());
        var timing = dev.capsulearena.combat.SourceMapWeaponTiming.find(form, weapon.getSourceWeaponId());
        if (timing == null || !timing.comboAnimation().equals(getCombatAnimationId())) return;
        localMapCameraResume = new LocalMapCameraResume(pilot.getId(), form, playback, getSourceCameraDisableSequence(),
                tickCount + timing.firstAttackTick());
    }

    public boolean isPilotCameraInputEnabled() {
        var resume = localMapCameraResume;
        var pilot = getRiderPlayer();
        if (level().isClientSide && resume != null && isControlledByLocalInstance()
                && pilot != null && resume.rider() == pilot.getId() && resume.form().equals(getUnitId())
                && isAlive() && !isSourceRespawning() && isSourceMatchCombatActive()
                && !isSourceReactionMovementLocked()
                && getSyncedAttackFsmState() == AttackState.SPECIAL_MAP_WEAPON_COMBO
                && resume.playback() == getCombatPlaybackSequence()
                && resume.disableSequence() == getSourceCameraDisableSequence()) {
            // An admitted combo already owns the closed input window (6C2160);
            // its first attack point restores it (6C73B0).
            if (tickCount >= resume.resumeTick()) return true;
            if (getSourceMapAttackPointCount() == 0) {
                localSpecialCameraWindowLatched = true;
                localSpecialCameraDisableSequence = getSourceCameraDisableSequence();
                return false;
            }
        }
        if (!level().isClientSide || !isControlledByLocalInstance() || pilot == null || !isAlive()) {
            localSpecialCameraWindowLatched = false;
            localSpecialCameraDisableSequence = -1;
        } else if (inLocalClosedSpecialOrHurtCameraWindow()) {
            localSpecialCameraWindowLatched = true;
            localSpecialCameraDisableSequence = getSourceCameraDisableSequence();
            return false;
        } else if (localSpecialCameraWindowLatched) {
            if (isSourceCameraInputEnabled() || getSourceCameraDisableSequence() != localSpecialCameraDisableSequence) {
                localSpecialCameraWindowLatched = false;
                localSpecialCameraDisableSequence = -1;
            } else {
                return true;
            }
        }
        return isSourceCameraInputEnabled() && !passedLocalRangedCameraPoint();
    }

    /** The admitted ranged preparation's first ATTACK_POINT closes pilot view input (6BFC60). */
    private boolean passedLocalRangedCameraPoint() {
        var pilot = getRiderPlayer();
        if (!level().isClientSide || !isControlledByLocalInstance() || pilot == null || !isAlive()
                || !isSourceMatchCombatActive() || isSourceReactionMovementLocked() || isSourceRespawning()
                || getSyncedAttackFsmState() != AttackState.SPECIAL_RANGED_ATTACK
                || !"sp_ranged_combo".equals(getCombatAnimationToken()) || attackFSM == null) {
            localRangedCameraPoint = null;
            return false;
        }
        int observedUpdate = getReplicatedCombatAnimationSourceUpdates();
        if (observedUpdate < 0) return false;
        int slotIndex = getCombatActiveSlot();
        int playback = getCombatPlaybackSequence();
        String form = getUnitId();
        float partialTick = net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        double clientTick = tickCount + (double) partialTick;
        var point = localRangedCameraPoint;
        if (point == null || point.rider() != pilot.getId() || !point.form().equals(form)
                || point.playback() != playback || point.slot() != slotIndex) {
            var slot = attackFSM.getWeaponSlot(slotIndex);
            String token = getCombatAnimationToken();
            if (slot == null || getCombatAnimationId() == null
                    || !getCombatAnimationId().equals(slot.getAnimationId(token))) return false;
            var timing = slot.getSourceRangedPreparationTiming(token, getSourceCombatAnimationPlaybackRate());
            if (timing == null) return false;
            int attackPoint = timing.messages().stream().filter(message -> message.value() == 1)
                    .mapToInt(SourceActionTiming.Message::sourceUpdate).findFirst().orElse(-1);
            if (attackPoint < 0) return false;
            point = new LocalRangedCameraPoint(pilot.getId(), form, playback, slotIndex, observedUpdate, tickCount, attackPoint);
            localRangedCameraPoint = point;
        }
        double localUpdate = point.firstSourceUpdate()
                + (clientTick - point.observedClientTick()) * ArenaTimebase.SOURCE_UPDATES_PER_SECOND
                    / ArenaTimebase.MINECRAFT_TICKS_PER_SECOND;
        return Math.max(localUpdate, SourceActionTiming.clientDrawSourceUpdates(observedUpdate, partialTick))
                >= point.attackPoint();
    }

    public float getSourceCameraInputScale() {return entityData.get(CAMERA_INPUT_SCALE);}
    public float getPilotCameraInputScale() {
        float synced = getSourceCameraInputScale();
        if (level().isClientSide && getSyncedAttackFsmState() != AttackState.SPECIAL_MAP_WEAPON_COMBO
                && getSyncedAttackFsmState() != AttackState.SNIPING && !isSourceCameraScoped()
                && Float.compare(synced, dev.capsulearena.client.camera.SourceCameraInputState.SNIPER_SCALE) == 0) {
            return dev.capsulearena.client.camera.SourceCameraInputState.DEFAULT_SCALE;
        }
        return synced;
    }
    public int getSourceCameraDisableSequence() {return entityData.get(CAMERA_INPUT_DISABLE_SEQUENCE);}
    public int getSourceCameraScopeSequence() {return entityData.get(CAMERA_SCOPE_SEQUENCE);}
    public boolean isSourceCameraScoped() {return entityData.get(CAMERA_SCOPED);}
    public boolean isSourceWeaponCursorVisible() {return isAlive() && entityData.get(WEAPON_CURSOR_VISIBLE);}
    public int getSourceFunnelRequestSequence() {return entityData.get(FUNNEL_REQUEST_SEQUENCE);}
    public boolean wasSourceFunnelRequestAccepted() {return entityData.get(FUNNEL_REQUEST_ACCEPTED);}
    public int getSourceMapAttackPointCount() {return entityData.get(MAP_ATTACK_POINT_COUNT);}
    public int getSourceMapTraceEntityId() {return entityData.get(MAP_TRACE_ENTITY_ID);}
    public int getSourceMapDamagePulseCount() {return entityData.get(MAP_DAMAGE_PULSE_COUNT);}
    public int getSourceMapDamageHitCount() {return entityData.get(MAP_DAMAGE_HIT_COUNT);}
    public int getSourceMapClearQueryCount() {return entityData.get(MAP_CLEAR_QUERY_COUNT);}
    public boolean hasSourceMapStopMessage() {return entityData.get(MAP_STOP_SEEN);}
    private void syncCameraInputState() {
        if(level().isClientSide)return;
        entityData.set(CAMERA_INPUT_ENABLED,cameraInputState.enabled());
        entityData.set(CAMERA_INPUT_SCALE,cameraInputState.scale());
        entityData.set(CAMERA_INPUT_DISABLE_SEQUENCE,cameraInputState.disableSequence());
        entityData.set(CAMERA_SCOPE_SEQUENCE,cameraInputState.scopeSequence());
        entityData.set(CAMERA_SCOPED,cameraInputState.scoped());
        entityData.set(WEAPON_CURSOR_VISIBLE,cameraInputState.cursorVisible());
    }
    private void disableSourceCameraInput() {cameraInputState.disable();syncCameraInputState();}
    private void enableSourceCameraInput() {cameraInputState.enable();syncCameraInputState();}
    public void setTestFixtureGeneration(int generation) {
        if(Boolean.getBoolean("capsulearena.tests.enabled"))entityData.set(TEST_FIXTURE_GENERATION,generation);
    }

    public boolean setSourceCustomMovementLoadout(List<Integer> skillIds) {
        if (level().isClientSide) return false;
        SourceCustomMovementSkillRegistry.ResolvedLoadout resolved;
        SourceCustomGaugeRegistry.Resolved gauge;
        try {
            resolved = SourceCustomMovementSkillRegistry.resolve(skillIds);
            gauge = SourceCustomGaugeRegistry.resolve(skillIds);
        } catch (IllegalArgumentException exception) {
            return false;
        }
        sourceCustomMovementLoadout = resolved;
        sourceCustomGaugeInputs = gauge;
        sourceCustomGaugeLock.rebuild(gauge.durationMilliseconds());
        entityData.set(SOURCE_STEALTH_IDLE_UPDATES, 0);
        entityData.set(SOURCE_CUSTOM_MOVEMENT_LOADOUT,
                SourceCustomMovementSkillRegistry.serialize(resolved.skillIds()));
        entityData.set(SOURCE_CUSTOM_LOADOUT_OBSERVED, true);
        applyUnitStats(false);
        syncSourceSideInputKnowledge();
        return true;
    }

    public List<Integer> getSourceCustomMovementSkillIds() {
        return sourceCustomMovementLoadout.skillIds();
    }

    /** Custom E98 only, never the active E90/persistent EA0 banks. */
    public SourceCustomGaugeRegistry.Resolved getSourceCustomGaugeInputs() {
        return sourceCustomGaugeInputs;
    }

    public Integer getSourceCustomGaugeLatch(){return level().isClientSide?null:sourceCustomGaugeLock.latch();}
    public dev.capsulearena.combat.SourcePersistentFeatureBank.Snapshot getSourcePersistentFeatureSnapshot(){
        return sourcePersistentFeatures.snapshot();
    }
    /**6CA770 observes active E90 OR independent persistent EA0, never E98. */
    public Boolean getSourceGaugeFeature(int feature){
        if(level().isClientSide)return null;
        Boolean active=dev.capsulearena.combat.SourceUnitFeatureRegistry.selectedFeature(getSourceEffectiveUnitSkillIds(),feature);
        for(var profile:activeSourceCombatItemStatuses())if(profile.featureRaw()==feature)return true;
        Boolean persistent=sourcePersistentFeatures.query(feature);
        if(Boolean.TRUE.equals(active)||Boolean.TRUE.equals(persistent))return true;
        return active!=null&&persistent!=null?false:null;
    }

    /** Knowledge/adaptation support only, not whether native P2 writes a debit.
     * In particular D39=1 or BC8=1 is observed and may legitimately suppress cost. */
    public boolean areSourceSideInputsObserved(){
        if(level().isClientSide)return entityData.get(SOURCE_SIDE_INPUTS_OBSERVED);
        return sourceCustomGaugeInputs.payloadObserved()&&sourceCustomGaugeInputs.ba4()!=null
                &&sourceCustomGaugeInputs.durationMilliseconds()!=null&&sourceCustomGaugeInputs.durationMilliseconds()==0
                &&sourceCustomGaugeLock.latch()!=null&&attackFSM!=null
                &&getCurrentSourceUnitStatus()!=SourceUnitHurtState.UNKNOWN;
    }
    private void syncSourceSideInputKnowledge(){
        if(!level().isClientSide)entityData.set(SOURCE_SIDE_INPUTS_OBSERVED,areSourceSideInputsObserved());
    }

    /** Observed admitted skill/effect contribution to E90. This does not claim
     * that the independent persistent EA0 or every object-message writer is known. */
    public long getSourceAdmittedActiveFeatureMask() {
        long flags = dev.capsulearena.combat.SourceUnitFeatureRegistry.selectedMask(getSourceEffectiveUnitSkillIds());
        for (var profile : activeSourceCombatItemStatuses()) {
            flags |= dev.capsulearena.combat.SourceAmmoConsumption.featureBit(profile.featureRaw());
        }
        return flags;
    }

    /** Native observers consume the effect installed on the receiver. In a
     * match, group effect admission and release are delivered by its roster. */
    public boolean hasSourceStealthDetection() {
        int feature = dev.capsulearena.combat.SourceStealthVisualRuntime.DETECTION_FEATURE;
        return (getSourceAdmittedActiveFeatureMask()
                & dev.capsulearena.combat.SourceAmmoConsumption.featureBit(feature)) != 0;
    }

    public float getSourceJumpScale() {
        return sourceCustomMovementLoadout.jumpScale();
    }

    public float getSourceMovementAnimationRateBonus() {
        return sourceCustomMovementLoadout.animationRateBonus();
    }

    public float getSourceMovementMotionRate() {
        if(resolvedActorMotion!=null)return resolvedActorMotion.animationRate();
        if (sourceResolvedMovement != null) return sourceResolvedMovement.motionRateRaw();
        UnitDefinition definition = getUnitDefinition();
        return definition != null && definition.getSourceMovementProfile() != null
                ? definition.getSourceMovementProfile().motionRateRaw() : 1.0f;
    }

    public float getSourceQuickStepScale() {
        return sourceCustomMovementLoadout.quickStepScale();
    }

    public float getSourceGravityScale() {
        return sourceCustomMovementLoadout.gravityScale();
    }

    /** Current-client custom option 3663047 -> CUnit+0xD14. */
    public float getSourceDiveAccelerationScale() {
        return sourceCustomMovementLoadout.diveAccelerationScale();
    }

    /** Explicit per-profile UnitSpec+0x131 byte. Current active profiles are
     *0237-backed; versioned legacy data is not current-table parity. */
    public int getSourceTransformIndexRaw() {
        UnitDefinition definition = getUnitDefinition();
        if(definition==null || definition.getSourceMovementProfile()==null)
            throw new IllegalStateException("missing UnitSpec+0x131 movement profile for unit "+getUnitId());
        return definition.getSourceMovementProfile().sourceTransformIndexRaw();
    }

    /** Current-client custom option 3663030 -> CUnit+0xCFC. */
    public float getSourceMeleeSphereRadiusMultiplier() {
        return sourceCustomMovementLoadout.meleeSphereRadiusMultiplier();
    }

    public float getSourceSightRangeAdditionRaw() {
        int itemRadar = 0;
        for (SourceCombatItemRegistry.Profile itemStatus
                : activeSourceCombatItemStatuses()) {
            if (itemStatus.sourceScalarStatusConsumed()) {
                itemRadar += itemStatus.radarRadiusRaw();
            }
        }
        return sourceCustomMovementLoadout.sightRangeAdditionRaw()
                + Math.clamp(itemRadar + SourceUnitSkillStats.resolve(getSourceEffectiveUnitSkillIds()).radar(), 0, 6_000);
    }

    public boolean isSourceCustomIdleStealthEnabled() {
        return sourceCustomMovementLoadout.stealthIdleEnabled();
    }

    public int getSourceCustomIdleStealthThresholdSourceUpdates() {
        return sourceCustomMovementLoadout.stealthIdleThresholdSourceUpdates();
    }

    public int getSourceStealthIdleSourceUpdates() {
        return entityData.get(SOURCE_STEALTH_IDLE_UPDATES);
    }

    public SourceStealthRuntime.State getSourceStealthState() {
        SourceCombatItemRegistry.Profile stealthItem =
                activeSourceCombatItemStatus(
                        profile -> profile.sourceActiveStealthConsumed()
                                || profile.sourceLeaderJammingConsumed());
        if (stealthItem != null) {
            return SourceStealthRuntime.resolveCombatItem(stealthItem.featureRaw());
        }
        boolean activeStealthFeature = (getSourceAdmittedActiveFeatureMask()
                & SourceAmmoConsumption.featureBit(SourceStealthRuntime.FEATURE_STEALTH)) != 0;
        return SourceStealthRuntime.resolveActiveFeatures(
                isSourceStealthIdle(), getHealth(), getMaxHealth(),
                activeStealthFeature,
                sourceCustomMovementLoadout.stealthIdleEnabled(),
                sourceCustomMovementLoadout.stealthIdleThresholdSourceUpdates(),
                getSourceStealthIdleSourceUpdates());
    }

    public boolean isSourceCustomIdleStealthLatched() {
        return SourceStealthRuntime.customIdleLatched(isSourceStealthIdle(),isSourceCustomIdleStealthEnabled(),
                getSourceCustomIdleStealthThresholdSourceUpdates(),getSourceStealthIdleSourceUpdates());
    }

    private boolean isSourceStealthIdle() {
        return getMovementState() == STATE_IDLE && getSyncedAttackFsmState() == AttackState.IDLE;
    }

    public boolean isSourceStealthActive() {
        return getSourceStealthState().active();
    }

    /** Current-client CUnit+0xC94/+0xC98/+0xC9C RangeType multiplier. */
    public float getSourceCustomAttackPlaybackMultiplier(int rangeTypeRaw) {
        return switch (rangeTypeRaw) {
            case 1 -> sourceCustomMovementLoadout.closeRangePlaybackMultiplier();
            case 2 -> sourceCustomMovementLoadout.mediumRangePlaybackMultiplier();
            case 3 -> sourceCustomMovementLoadout.longRangePlaybackMultiplier();
            default -> 1.0f;
        };
    }

    /** Current-client CUnit+0xCEC/+0xCF0 signed CMissile SpeedRate addition. */
    public int getSourceProjectileSpeedAddRaw(
            int attackStyleRaw, int rangeTypeRaw) {
        if (attackStyleRaw == 2) return 0;
        return switch (rangeTypeRaw) {
            case 2 -> sourceCustomMovementLoadout.mediumRangeProjectileSpeedAddRaw();
            case 3 -> sourceCustomMovementLoadout.longRangeProjectileSpeedAddRaw();
            default -> 0;
        };
    }
    /**64DF20 consumes CA0/CA4 range additions, NOT CEC/CF0 speed additions. */
    public int getSourceProjectileRangeAddRaw(int attackStyleRaw,int rangeTypeRaw){
        if(attackStyleRaw==2)return 0;
        return switch(rangeTypeRaw){
            case 2->sourceCustomMovementLoadout.mediumRangeAttackRangeAddRaw();
            case 3->sourceCustomMovementLoadout.longRangeAttackRangeAddRaw();
            default->0;
        };
    }

    public boolean areSourceShieldRoutingInputsResolved() {
        return sourceCustomMovementLoadout.shieldRoutingInputsResolved();
    }

    public int getSourceTargetRangeType3BonusRaw() {
        return sourceCustomMovementLoadout.targetRangeType3BonusRaw();
    }

    public int getSourceUnitSpCase3BonusRaw() {
        return sourceCustomMovementLoadout.unitSpCase3BonusRaw();
    }

    public boolean isSourceUnitSpConsumerResolved() {
        return sourceCustomMovementLoadout.unitSpSourceConsumerResolved();
    }

    public boolean isSourceUnitSpRuntimeConsumed() {
        return sourceCustomMovementLoadout.unitSpRuntimeConsumed();
    }

    /**
     * Select the source equipment-skill slot. Zero clears the slot; unsupported
     * 0063 skills fail closed until their complete feature fields are ported.
     */
    public boolean setSourceEquipmentSkillId(int skillId) {
        if (level().isClientSide) return false;
        if (skillId != 0) {
            SourceEquipmentSkillRegistry.EquipmentProfile profile =
                    SourceEquipmentSkillRegistry.getProfile(skillId);
            if (profile == null || !profile.runtimeSupported()) return false;
        }
        entityData.set(SOURCE_EQUIPMENT_SKILL_ID, skillId);
        if (SourceEquipmentSkillRegistry.isVaccineActive(
                skillId, getHealth(), getMaxHealth())) {
            clearVaccineRemovableSourceStatusEffects();
        }
        applySourceMovementAndBoostStats(getUnitDefinition());
        return true;
    }

    public int getSourceEquipmentSkillId() {
        return entityData.get(SOURCE_EQUIPMENT_SKILL_ID);
    }

    /** Apply the network-authored original team-leader state and its literal speed branch. */
    public boolean setSourceLeader(boolean leader) {
        if (level().isClientSide) return false;
        UnitDefinition definition = getUnitDefinition();
        if (definition == null || definition.getSourceMovementProfile() == null) return false;
        float thresholdMetric = definition.getSourceMovementProfile()
                .leaderSpeedThresholdRawFb5();
        entityData.set(SOURCE_LEADER, leader);
        setSourceSpeedMultiplier(SourceSpeedMultiplierRuntime.resolve(
                leader, thresholdMetric));
        return true;
    }

    public boolean isSourceLeader() {
        return entityData.get(SOURCE_LEADER);
    }

    public float getSourceSpeedMultiplier() {
        return SourceSpeedMultiplierRuntime.clamp(Float.intBitsToFloat(
                entityData.get(SOURCE_SPEED_MULTIPLIER_BITS)));
    }

    private void setSourceSpeedMultiplier(float multiplier) {
        float resolved = SourceSpeedMultiplierRuntime.clamp(multiplier);
        entityData.set(SOURCE_SPEED_MULTIPLIER_BITS,
                Float.floatToRawIntBits(resolved));
        applySourceMovementAndBoostStats(getUnitDefinition());
    }

    public float getSourceBoostMaximum() {
        return boostSystem.getMaxBoost();
    }

    public float getSourceBoostRegenPerSecond() {
        return boostSystem.getRegenPerSecond();
    }

    public boolean setNextEquipmentCriticalRollForTest(int roll) {
        if (level().isClientSide || roll < 0 || roll >= 100) return false;
        forcedEquipmentCriticalRoll = roll;
        return true;
    }

    public boolean wasLastEquipmentAttackCritical() {
        return entityData.get(LAST_EQUIPMENT_CRITICAL);
    }

    public int getLastEquipmentPacketDamageBefore() {
        return entityData.get(LAST_EQUIPMENT_PACKET_DAMAGE_BEFORE);
    }

    public int getLastEquipmentPacketDamageAfter() {
        return entityData.get(LAST_EQUIPMENT_PACKET_DAMAGE_AFTER);
    }

    public int getEquipmentCriticalSequence() {
        return entityData.get(EQUIPMENT_CRITICAL_SEQUENCE);
    }

    public boolean setSourceAttackRandomSeedForTest(int seed) {
        if (level().isClientSide) return false;
        SourceCrtRandomStreams.seedSession(sourceCrtSessionId(), seed);
        return true;
    }

    public int getSourceAttackRandomSeed() {
        return SourceCrtRandomStreams.sessionSeed(sourceCrtSessionId());
    }

    /** CHomingMissile vtable +0x3C: rand()%1000 + 1000 source units. */
    public int nextSourceHomingMissRangeRaw() {
        if (level().isClientSide) return 0;
        int randomRaw = SourceCrtRandomStreams.next(
                sourceCrtSessionId(),
                SourceCrtRandomStreams.Consumer.HOMING_MISS_RANGE_RESET)
                .roll().rawValue();
        return randomRaw % 1000 + 1000;
    }

    /** CSplitMissile missing-node spread: rand()%diffuse - diffuse/2. */
    public int nextSourceSplitDiffuseRaw(int diffuseRaw, int halfOffset) {
        if (level().isClientSide || diffuseRaw <= 0) return 0;
        int randomRaw = SourceCrtRandomStreams.next(
                sourceCrtSessionId(),
                SourceCrtRandomStreams.Consumer.SPLIT_MISSILE_DIFFUSE)
                .roll().rawValue();
        return randomRaw % diffuseRaw + halfOffset;
    }

    /** CFangFSM First phase 0x00487095: rand()%1000 + 1000 source units. */
    public int nextSourceFangMissRangeRaw() {
        if (level().isClientSide) return 0;
        int randomRaw = SourceCrtRandomStreams.next(
                sourceCrtSessionId(),
                SourceCrtRandomStreams.Consumer.FANG_FIRST_MISS_RANGE_RESET)
                .roll().rawValue();
        return randomRaw % 1000 + 1000;
    }

    /** CFunnel type-2 target selection 0x00647BD1: rand()%candidateCount. */
    public int nextSourceFunnelTargetIndex(int candidateCount) {
        if (level().isClientSide || candidateCount <= 0) return 0;
        int randomRaw = SourceCrtRandomStreams.next(
                sourceCrtSessionId(),
                SourceCrtRandomStreams.Consumer.FUNNEL_TARGET_REACQUIRE)
                .roll().rawValue();
        return randomRaw % candidateCount;
    }

    /** CFunnel waypoint consumes four CRT calls: discarded, X, Y, Z. */
    public Vec3 nextSourceFunnelWaypointDirection() {
        if (level().isClientSide) return Vec3.ZERO;
        int[] values = new int[4];
        for (int i = 0; i < values.length; i++) {
            values[i] = SourceCrtRandomStreams.next(sourceCrtSessionId(),
                    SourceCrtRandomStreams.Consumer.FUNNEL_WAYPOINT).roll().rawValue();
        }
        Vec3 source = dev.capsulearena.combat.SourceFunnelMotion.randomDirection(
                values[1], values[2], values[3]);
        // Same source-world -> Minecraft handedness as camera/model origins.
        return new Vec3(-source.x, source.y, source.z);
    }

    /** CFakeFunnel RandomWait entry 0x00646710: rand()%30 source updates. */
    public int nextSourceFakeFunnelWaitUpdates() {
        if (level().isClientSide) return 0;
        int randomRaw = SourceCrtRandomStreams.next(
                sourceCrtSessionId(),
                SourceCrtRandomStreams.Consumer.FAKE_FUNNEL_RANDOM_WAIT)
                .roll().rawValue();
        return randomRaw % 30;
    }

    public int getLastAttackRandomRaw() {
        return entityData.get(LAST_ATTACK_RANDOM_RAW);
    }

    public float getLastAttackAppliedScalar() {
        return Float.intBitsToFloat(entityData.get(LAST_ATTACK_SCALAR_BITS));
    }

    public int getLastAttackPacketDamageBefore() {
        return entityData.get(LAST_ATTACK_PACKET_DAMAGE_BEFORE);
    }

    public int getLastAttackPacketDamageAfter() {
        return entityData.get(LAST_ATTACK_PACKET_DAMAGE_AFTER);
    }

    public int getAttackRandomSequence() {
        return entityData.get(ATTACK_RANDOM_SEQUENCE);
    }

    public boolean wasLastAttackMaximized() {
        return entityData.get(LAST_ATTACK_MAXIMIZED);
    }

    public boolean wasLastFatalAttackAwakened() {
        return entityData.get(LAST_FATAL_ATTACK_AWAKENED);
    }

    public int getLastFatalAttackPowerRaw() {
        return entityData.get(LAST_FATAL_ATTACK_POWER_RAW);
    }

    public float getLastFatalAttackMultiplier() {
        return Float.intBitsToFloat(entityData.get(LAST_FATAL_ATTACK_MULTIPLIER_BITS));
    }

    public int getLastFatalAttackPacketDamageBefore() {
        return entityData.get(LAST_FATAL_ATTACK_PACKET_DAMAGE_BEFORE);
    }

    public int getLastFatalAttackPacketDamageAfter() {
        return entityData.get(LAST_FATAL_ATTACK_PACKET_DAMAGE_AFTER);
    }

    public int getFatalAttackAwakeningSequence() {
        return entityData.get(FATAL_ATTACK_AWAKENING_SEQUENCE);
    }

    public int getLastSniperManualModeRaw() {
        return entityData.get(LAST_SNIPER_MANUAL_MODE_RAW);
    }

    public float getLastSniperManualMultiplier() {
        return Float.intBitsToFloat(entityData.get(LAST_SNIPER_MANUAL_MULTIPLIER_BITS));
    }

    public int getLastSniperPacketDamageBefore() {
        return entityData.get(LAST_SNIPER_PACKET_DAMAGE_BEFORE);
    }

    public int getLastSniperPacketDamageAfter() {
        return entityData.get(LAST_SNIPER_PACKET_DAMAGE_AFTER);
    }

    public int getLastSniperDirectionClassRaw() {
        return entityData.get(LAST_SNIPER_DIRECTION_CLASS_RAW);
    }

    public boolean wasLastSniperManualFeatureActive() {
        return entityData.get(LAST_SNIPER_MANUAL_FEATURE_ACTIVE);
    }

    public int getSniperManualSequence() {
        return entityData.get(SNIPER_MANUAL_SEQUENCE);
    }

    public float getSniperReloadRate() {
        return Float.intBitsToFloat(entityData.get(SNIPER_RELOAD_RATE_BITS));
    }

    public boolean isSourceRespawning() {
        return entityData.get(SOURCE_RESPAWNING);
    }

    public int getSourceRespawnTotalTicks() {
        return entityData.get(SOURCE_RESPAWN_TOTAL_TICKS);
    }

    public int getSourceRespawnReductionTicks() {
        return entityData.get(SOURCE_RESPAWN_REDUCTION_TICKS);
    }

    public int getSourceRespawnRemainingTicks() {
        return entityData.get(SOURCE_RESPAWN_REMAINING_TICKS);
    }

    public int getSourceRespawnSequence() {
        return entityData.get(SOURCE_RESPAWN_SEQUENCE);
    }

    /**
     * Bind a source room's explicit death profile. This is the match-controller
     * seam, not a public claim that this mode's scoring/lives/AI are implemented.
     * Source unit +0A/+0B values must be supplied, never inferred from MC rank.
     */
    public boolean bindSourceBattleRespawnCarrier(
            dev.capsulearena.battle.SourceBattleRespawnRuntime.RoomCarrier room) {
        if (room == null || level().isClientSide || !isAlive() || isSourceRespawning()
                || sourceBattleRespawnRoom != null || sourceBattleRespawnCarrierInvalid) return false;
        try {
            dev.capsulearena.battle.SourceBattleRespawnRuntime.resolve(room, 0, 0)
                    .minecraftDeadlineTick(level().getGameTime());
        } catch (IllegalArgumentException | IllegalStateException exception) {
            return false;
        }
        sourceBattleRespawnRoom = room;
        return true;
    }

    public boolean authorizeSourceBattleRespawn(java.util.UUID authorityId, int sequence) {
        if (level().isClientSide || sourceBattleRespawnRoom == null
                || sourceBattleRespawnCarrierInvalid || !isSourceRespawning()
                || !sourceBattleRespawnRoom.authorityId().equals(authorityId)
                || sequence != getSourceRespawnSequence()) return false;
        sourceBattleAuthorizedRespawnSequence = sequence;
        return true;
    }

    /** Queue an explicit owner admission for the next server death tick. */
    public boolean queueSourceBattleRespawnAdmission(java.util.UUID authorityId, int sequence) {
        if (level().isClientSide || authorityId == null || sequence < 1) return false;
        sourcePendingRespawnAuthority = authorityId;
        sourcePendingRespawnSequence = sequence;
        return true;
    }

    /** Owner-only raw6 899 dead selection; no client-selected deadline change.
     * Controller already installed its allocation before this synchronous reset. */
    public boolean completeSourceGridSelection(dev.capsulearena.battle.SourceGridMatchController owner,
                                               java.util.UUID round,int sequence) {
        if(owner==null || owner!=sourceGridController() || !isSourceMatchCombatActive()
                || sourceBattleRespawnRoom==null || sourceBattleRespawnRoom.roomModeByteRaw()!=6
                || !authorizeSourceBattleRespawn(round,sequence))return false;
        completeSourceRespawn();return true;
    }

    public boolean isSourceBattleRespawnAwaitingAdmission() {
        return isSourceRespawning() && (sourceBattleRespawnRoom != null || sourceBattleRespawnCarrierInvalid)
                && (sourceBattleRespawnCarrierInvalid
                    || sourceBattleAuthorizedRespawnSequence != getSourceRespawnSequence());
    }

    public long getSourceBattleRespawnDeadlineGameTick() {
        return sourceBattleRespawnDeadlineGameTick;
    }

    public void publishSourceBattleRespawnAnchor(dev.capsulearena.battle.SourceBattleMatchController owner) {
        clearSourceBattleRespawnVehicleAnchor();
        if (level().isClientSide || owner == null || owner != sourceDeathMatchController
                || !(getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer rider)
                || rider.getRootVehicle() != this) return;
        sourceBattleRespawnVehiclePilot = rider.getUUID();
        sourceBattleRespawnVehicleAnchor = position();
        rider.connection.send(new net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket(this));
    }

    /** Match the vanilla acknowledgement sent after the client applies the move. */
    public boolean acceptsSourceBattleRespawnVehicleMove(net.minecraft.server.level.ServerPlayer rider,
                                                          double x, double y, double z) {
        if (sourceBattleRespawnVehicleAnchor == null) return true;
        if (getControllingPassenger() != rider || !rider.getUUID().equals(sourceBattleRespawnVehiclePilot)) {
            clearSourceBattleRespawnVehicleAnchor();
            return true;
        }
        if (sourceBattleRespawnVehicleAnchor.distanceToSqr(x, y, z) > 1e-12) return false;
        clearSourceBattleRespawnVehicleAnchor();
        return true;
    }

    private void clearSourceBattleRespawnVehicleAnchor() {
        sourceBattleRespawnVehicleAnchor = null;
        sourceBattleRespawnVehiclePilot = null;
    }

    public void bindSourceDeathMatchController(dev.capsulearena.battle.SourceDeathMatchController controller) {
        bindSourceBattleMatchController(controller);
    }

    public void bindSourceBattleMatchController(dev.capsulearena.battle.SourceBattleMatchController controller) {
        if (level().isClientSide || controller == null || sourceDeathMatchOwned || sourceBattleRespawnRoom == null
                || !sourceBattleRespawnRoom.authorityId().equals(controller.session().authorityId())) {
            throw new IllegalStateException("source match ownership cannot be replaced");
        }
        sourceDeathMatchController = controller;
        sourceDeathMatchOwned = true;
        entityData.set(SOURCE_MATCH_COMBAT_ACTIVE, false);
    }

    public boolean isSourceMatchCombatActive() { return entityData.get(SOURCE_MATCH_COMBAT_ACTIVE); }

    /** Presentation identity is round-scoped and server-owned, never restored from NBT. */
    public void bindSourceMatchPresentation(dev.capsulearena.battle.SourceBattleMatchController owner,int teamRaw) {
        if(level().isClientSide || owner==null || owner!=sourceDeathMatchController
                || (owner.session().roomTypeRaw()==1 ? teamRaw!=0 : teamRaw<1 || teamRaw>2))
            throw new IllegalStateException("foreign match presentation identity");
        entityData.set(SOURCE_MATCH_AUTHORITY,owner.session().authorityId().toString());
        entityData.set(SOURCE_MATCH_TEAM,teamRaw);
    }
    public int getSourceMatchTeamRaw(){return entityData.get(SOURCE_MATCH_TEAM);}
    public String getSourceMatchAuthority(){return entityData.get(SOURCE_MATCH_AUTHORITY);}
    public boolean isSourceMatchAlly(UnitEntity other){
        return other!=null && getSourceMatchTeamRaw()>0 && getSourceMatchTeamRaw()==other.getSourceMatchTeamRaw()
                && !getSourceMatchAuthority().isEmpty() && getSourceMatchAuthority().equals(other.getSourceMatchAuthority());
    }

    /**
     * Server scene admission BEFORE source HP/SP, reaction, lock and freeze.
     * AttackFSM's generic HP damage no longer carries the attacker, so the
     * DamageSource guard alone cannot enforce this boundary. Sandbox contacts
     * remain unchanged; either endpoint belonging to a match requires its
     * live controller and an enemy seat in that same running round.
     */
    public boolean acceptsSourceCombatTarget(@Nullable Entity target) {
        if (target == null || target.level() != level()) return false;
        if (sourceDeathMatchOwned) {
            return isSourceMatchCombatActive() && sourceDeathMatchController != null
                    && sourceDeathMatchController.acceptsCombatTarget(this, target);
        }
        if (target instanceof UnitEntity unit && unit.sourceDeathMatchOwned) {
            return unit.isSourceMatchCombatActive() && unit.sourceDeathMatchController != null
                    && unit.sourceDeathMatchController.acceptsCombatTarget(this, unit);
        }
        return true;
    }

    public void setSourceMatchCombatActive(dev.capsulearena.battle.SourceBattleMatchController owner, boolean active) {
        if (level().isClientSide || owner == null || owner != sourceDeathMatchController) {
            throw new IllegalStateException("foreign match phase update");
        }
        entityData.set(SOURCE_MATCH_COMBAT_ACTIVE, active);
        syncSourceMapTerrainFlags(owner);
        if (!active) {
            sourceMapDefeatAt = -1;
            clearSourceBattleRespawnVehicleAnchor();
            setSourceMatchReceivedUnitSkills(owner, List.of());
            sourceBattleAuthorizedRespawnSequence = -1;
            releaseControlledSpecialTargets();
            setDeltaMovement(Vec3.ZERO);
            practiceBotMovementInput = InputState.NEUTRAL;
            if (practiceBotController != null && attackFSM != null) attackFSM.releasePilotInputs();
        }
    }

    public void setSourceMatchReceivedUnitSkills(
            dev.capsulearena.battle.SourceBattleMatchController owner, List<Integer> effects) {
        setSourceMatchSkillEffects(owner, effects.stream()
                .map(id -> new dev.capsulearena.battle.SourceBattleMatchController.ReceivedSkill(id, false)).toList());
    }

    public void setSourceMatchSkillEffects(dev.capsulearena.battle.SourceBattleMatchController owner,
            List<dev.capsulearena.battle.SourceBattleMatchController.ReceivedSkill> effects) {
        if (level().isClientSide || owner == null || owner != sourceDeathMatchController) {
            throw new IllegalStateException("foreign match skill effect");
        }
        String encoded = String.join(",", effects.stream()
                .map(effect -> effect.linkedToCaster() ? "linked:" + effect.id() : Integer.toString(effect.id())).toList());
        if (!encoded.equals(entityData.get(SOURCE_MATCH_RECEIVED_UNIT_SKILLS))) {
            entityData.set(SOURCE_MATCH_RECEIVED_UNIT_SKILLS, encoded);
            syncSourceUnitSkillActivation();
        }
    }

    @Override public boolean isAlliedTo(Entity other) {
        return level().isClientSide && other instanceof UnitEntity g && isSourceMatchAlly(g)
                || sourceDeathMatchController != null && sourceDeathMatchController.areAllied(this, other)
                || super.isAlliedTo(other);
    }

    public dev.capsulearena.battle.SourceMapSpace sourceMapSpace() {
        return isSourceMatchCombatActive() && sourceDeathMatchController != null
                ? sourceDeathMatchController.mapSpace() : null;
    }

    public int sourceTerrainFlags() {
        if (level().isClientSide) {
            long sample = entityData.get(SOURCE_MAP_TERRAIN_FLAGS);
            if ((sample & AUTHORED_TERRAIN_SAMPLE) != 0) return (int)sample;
        }
        return sourceTerrainFlagsAt(position());
    }

    public int sourceTerrainFlagsAt(Vec3 point) {
        var space = sourceMapSpace();
        return space != null ? space.terrainFlags(point) : SourceTerrainFlags.at(level(), BlockPos.containing(point));
    }

    public void syncSourceMapTerrainFlags(dev.capsulearena.battle.SourceBattleMatchController owner) {
        if (level().isClientSide || owner != sourceDeathMatchController)
            throw new IllegalStateException("foreign map terrain sample");
        var space = sourceMapSpace();
        entityData.set(SOURCE_MAP_TERRAIN_FLAGS, space == null ? 0L
                : AUTHORED_TERRAIN_SAMPLE | Integer.toUnsignedLong(space.terrainFlags(position())));
    }

    public boolean hasSourceMapHazards() {
        return sourceDeathMatchController != null && sourceDeathMatchController.hasMapHazards();
    }

    public boolean blocksSourceMapHazard(Vec3 from, Vec3 to) {
        return sourceDeathMatchController != null && sourceDeathMatchController.blocksMapHazard(
                to.subtract(from), getBoundingBox().move(from.subtract(position())));
    }

    /** Admit one map-defeat notice for the current sortie. */
    public boolean applySourceMapDefeat(dev.capsulearena.battle.SourceBattleMatchController owner) {
        if (level().isClientSide || owner == null || owner != sourceDeathMatchController
                || !isAlive() || isSourceRespawning() || sourceMapDefeatAt >= 0
                || !isSourceMatchCombatActive() || !owner.acceptsDamage(this, null)) return false;
        sourceMapDefeatAt = level().getGameTime();
        if (blocksSourceMapDefeatPresentation()) {
            // Move 15 clears the horizontal carrier and requests Jump hold (1, 0).
            // Keep the current vertical step and the committed cinematic action.
            movementFSM.mapDefeatInit();
            requestSourceAttackJumpHold(new dev.capsulearena.combat.SourceAttackJumpHold.Request(true, false));
            setDeltaMovement(0, getDeltaMovement().y, 0);
            attackFSM.releasePilotInputs();
            return true;
        }
        try {
            sourceMapDefeat = true;
            hurt(damageSources().fellOutOfWorld(), Float.MAX_VALUE);
            return !isAlive();
        } finally {
            if (isAlive()) {
                sourceMapDefeat = false;
                sourceMapDefeatAt = -1;
            }
        }
    }

    private boolean blocksSourceMapDefeatPresentation() {
        if (specialAttackSession.getPhase() != SpecialAttackPhase.CINEMATIC) return false;
        var family = specialAttackSession.getFamily();
        return family == SpecialAttackFamily.SPECIAL_MELEE || family == SpecialAttackFamily.SPECIAL_RANGED;
    }

    public boolean isSourceMapDefeatDeferred() {
        return sourceMapDefeatAt >= 0 && isAlive();
    }

    /** The pending unit message retries with the ordinary defeat byte. */
    public void retryDeferredSourceMapDefeat(dev.capsulearena.battle.SourceBattleMatchController owner) {
        if (level().isClientSide || owner == null || owner != sourceDeathMatchController
                || !isSourceMapDefeatDeferred() || blocksSourceMapDefeatPresentation()) return;
        hurt(damageSources().fellOutOfWorld(), Float.MAX_VALUE);
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        if (sourceDeathMatchOwned && (!isSourceMatchCombatActive() || sourceDeathMatchController == null
                || !sourceDeathMatchController.acceptsDamage(this, source.getEntity()))) return false;
        // Minecraft attributed combat uses the same independent victim record
        // as source HP admission. Keep null-attacker environment/void damage
        // and already-admitted source generic/cinematic HP writes separate.
        if (!level().isClientSide && source.getEntity() != null
                && getSourceServerHurtStateRaw() != 1) return false;
        float beforeHealth = getHealth();
        boolean admitted = super.hurt(source, amount);
        if (admitted && !level().isClientSide && getHealth() < beforeHealth
                && source.getEntity() instanceof Mob attacker && !(attacker instanceof UnitEntity)) {
            presentMobHit(attacker);
        }
        return admitted;
    }

    private void presentMobHit(Mob attacker) {
        var effect = dev.capsulearena.content.SourceEngineResources.mobContactEffect();
        var reaction = SourceHitReactionProfile.fromMinecraftMobHit(effect == null ? "" : effect.impactEffectPath());
        if (attackFSM != null && movementFSM != null && isAlive()) {
            var clock = dev.capsulearena.combat.SourceReactionTimeline.get(getUnitId(), "hurt_melee");
            if (clock != null && clock.supportedClock()
                    && attackFSM.requestMobHitReaction(position().subtract(attacker.position()))) {
                recordSourceHitReaction(reaction);
            }
        }
        if (effect != null) {
            spawnCombatImpact(attacker, this, reaction, getBoundingBox().getCenter(),
                    effect.impactScaleRaw(), null, true);
        }
    }

    /**
     * Append one source Type-13 status effect in insertion order. The original
     * {@code original client 0x006CCBB0} cleanup runs synchronously after insertion,
     * so an active Feature-14 V Vaccine rejects the same four literal
     * {@code +0x210 == 1} records immediately.
     */
    public boolean applySourceStatusEffect(int skillId) {
        if (level().isClientSide) return false;
        SourceEquipmentSkillRegistry.VaccineRemovableEffect effect =
                SourceEquipmentSkillRegistry.getVaccineRemovableEffect(skillId);
        if (effect == null) return false;
        List<Integer> active = new ArrayList<>(getSourceActiveStatusSkillIds());
        if (active.contains(skillId)) return false;
        if (hasSourceVaccine()) {
            recordVaccineCleanse(1);
            return false;
        }
        active.add(skillId);
        entityData.set(SOURCE_ACTIVE_STATUS_SKILL_IDS, serializeStatusSkillIds(active));
        return true;
    }

    public List<Integer> getSourceActiveStatusSkillIds() {
        return parseStatusSkillIds(entityData.get(SOURCE_ACTIVE_STATUS_SKILL_IDS));
    }

    public int getVaccineCleanseSequence() {
        return entityData.get(VACCINE_CLEANSE_SEQUENCE);
    }

    public int getLastVaccineCleansedCount() {
        return entityData.get(LAST_VACCINE_CLEANSED_COUNT);
    }

    private boolean hasSourceVaccine() {
        return SourceEquipmentSkillRegistry.isVaccineActive(getSourceEquipmentSkillId(), getHealth(), getMaxHealth())
                || SourceUnitSkillStats.hasFeature(sourceUnitSkillActivation.activeIds(), 14);
    }

    private int clearVaccineRemovableSourceStatusEffects() {
        if (level().isClientSide) return 0;
        List<Integer> active = new ArrayList<>(getSourceActiveStatusSkillIds());
        int before = active.size();
        active.removeIf(skillId ->
                SourceEquipmentSkillRegistry.getVaccineRemovableEffect(skillId) != null);
        int removed = before - active.size();
        int timedBefore = sourceCombatItemStatuses.size();
        sourceCombatItemStatuses.keySet().removeIf(dev.capsulearena.combat.SourceWeaponContactStatus::vaccineRemovable);
        int timedRemoved = timedBefore - sourceCombatItemStatuses.size();
        if (timedRemoved > 0) {
            syncSourceCombatItemStatuses();
            applySourceMovementAndBoostStats(getUnitDefinition());
        }
        removed += timedRemoved;
        if (removed > 0) {
            entityData.set(SOURCE_ACTIVE_STATUS_SKILL_IDS, serializeStatusSkillIds(active));
            recordVaccineCleanse(removed);
        }
        return removed;
    }

    private void recordVaccineCleanse(int removed) {
        entityData.set(LAST_VACCINE_CLEANSED_COUNT, removed);
        entityData.set(VACCINE_CLEANSE_SEQUENCE,
                entityData.get(VACCINE_CLEANSE_SEQUENCE) + 1);
    }

    private static String serializeStatusSkillIds(List<Integer> skillIds) {
        return skillIds.stream().map(String::valueOf)
                .collect(java.util.stream.Collectors.joining(","));
    }

    private static List<Integer> parseStatusSkillIds(String encoded) {
        if (encoded == null || encoded.isBlank()) return List.of();
        List<Integer> parsed = new ArrayList<>();
        for (String token : encoded.split(",")) {
            try {
                int skillId = Integer.parseInt(token);
                if (SourceEquipmentSkillRegistry.getVaccineRemovableEffect(skillId) != null
                        && !parsed.contains(skillId)) {
                    parsed.add(skillId);
                }
            } catch (NumberFormatException ignored) {
                // Synched/NBT state is fail-closed: malformed or unknown IDs are discarded.
            }
        }
        return List.copyOf(parsed);
    }

    /** Current target-side CUnit+0xCC4 value assembled from active source skills. */
    public float getSourceDynamicStunMultiplier() {
        return getSourceUnitSkillResistance().stunMultiplier();
    }

    public SourceUnitSkillModifier.Resolved getSourceUnitSkillResistance() {
        UnitDefinition definition = getUnitDefinition();
        List<SourceUnitSkillModifier> modifiers = new ArrayList<>();
        for(int id:getSourceEffectiveUnitSkillIds()) {
            if(definition!=null)definition.getSourceUnitSkillModifiers().stream()
                    .filter(m->m.skillId()==id).findFirst().ifPresent(modifiers::add);
        }
        SourceUnitSkillModifier equipment = SourceEquipmentSkillRegistry.getModifier(
                getSourceEquipmentSkillId());
        if (equipment != null && equipment.isActive(getHealth(),getMaxHealth())) {
            // original client 0x006899B0 updates unit slots +0xABC/+0xAC0/+0xAC4
            // before the equipment slot +0xAC8, preserving active-effect order.
            modifiers.add(equipment);
        }
        for (int skillId : getSourceActiveStatusSkillIds()) {
            SourceEquipmentSkillRegistry.VaccineRemovableEffect effect =
                    SourceEquipmentSkillRegistry.getVaccineRemovableEffect(skillId);
            if (effect != null && effect.resistanceModifier() != null) {
                modifiers.add(effect.resistanceModifier());
            }
        }
        return SourceUnitSkillModifier.resolveSelected(modifiers);
    }

    public boolean isSourceAlternateCombatMode() {
        return entityData.get(SOURCE_ALTERNATE_COMBAT_MODE);
    }

    /** Ordered CUnit active-effect projection for one normal weapon slot. */
    public SourceAttackSkillModifier.Resolved getSourceAttackSkillModifiers(
            int weaponSlotIndex) {
        return getSourceAttackSkillModifiers(weaponSlotIndex, isSourceAlternateCombatMode());
    }

    private SourceAttackSkillModifier.Resolved getSourceAttackSkillModifiers(
            int weaponSlotIndex, boolean alternate) {
        if (weaponSlotIndex < 0 || weaponSlotIndex > 2) {
            return SourceAttackSkillModifier.resolve(
                    List.of(), getHealth(), getMaxHealth(), false, 0);
        }
        UnitDefinition definition = getUnitDefinition();
        List<SourceAttackSkillModifier> modifiers = new ArrayList<>();
        for(int id:getSourceEffectiveUnitSkillIds()) {
            var profile=definition==null?null:definition.getSourceAttackSkillModifiers().stream()
                    .filter(m->m.skillId()==id).findFirst().orElse(null);
            var effect = SourceUnitSkillStats.profile(id);
            if (profile == null && effect != null && SourceUnitSkillStats.isBattleDriven(id))
                profile = effect.attackModifier();
            // Special70072 carries zero attack fields but participates in the
            // per-effect clamp, just like an inert ordinary Type13 skill.
            if(profile!=null)modifiers.add(profile);
            else if(id==70072)modifiers.add(SourceAttackSkillModifier.inert(id,0,0));
        }
        SourceEquipmentSkillRegistry.EquipmentProfile equipment =
                SourceEquipmentSkillRegistry.getProfile(getSourceEquipmentSkillId());
        if (equipment != null && equipment.isActive(getHealth(),getMaxHealth())) {
            // The equipment slot follows the unit skill slots in 0x006899B0.
            modifiers.add(SourceAttackSkillModifier.inert(
                    equipment.skillId(), equipment.activationTypeRaw(),
                    equipment.activationValueRaw()));
        }
        // 6CB2B0 adds the active Type-12 reload fields to the same
        // accumulator as the unit effects, then applies the native cap.
        for (var status : activeSourceCombatItemStatuses()) {
            float[] rates = {status.weaponRateRaw(0), status.weaponRateRaw(1), status.weaponRateRaw(2)};
            if (status.sourceScalarStatusConsumed() && (rates[0] != 0 || rates[1] != 0 || rates[2] != 0)) {
                modifiers.add(SourceAttackSkillModifier.reloadEffect(status.itemId(), rates));
            }
        }
        // The currently accepted status-effect corpus has zero attack-aux and
        // +0x130 fields, but each active effect still participates in clamp order.
        for (int skillId : getSourceActiveStatusSkillIds()) {
            modifiers.add(SourceAttackSkillModifier.inert(skillId, 6, 0));
        }
        return SourceAttackSkillModifier.resolveSelected(modifiers,alternate,weaponSlotIndex);
    }

    private boolean hasSourceSpecialSkill(UnitDefinition definition) {
        return definition!=null && definition.getCombatWeapon(3)!=null
                && definition.getCombatWeapon(3).getSourceWeaponId()>0;
    }
    private void syncSourceUnitSkillActivation() {
        if(level().isClientSide)return;
        var definition=getUnitDefinition();
        var active=sourceUnitSkillActivation.update(getUnitId(),
                definition==null?List.of():definition.getSourceSkillRefs(),
                hasSourceSpecialSkill(definition),getSourceSp(),getHealth(),getMaxHealth(),
                () -> sourceDeathMatchController != null && sourceDeathMatchController.admitDisadvantageSkill(this));
        entityData.set(SOURCE_ACTIVE_UNIT_SKILLS,String.join(",",active.stream().map(String::valueOf).toList()));
        entityData.set(SOURCE_ACTIVE_UNIT_SKILL_MASK,sourceUnitSkillActivation.mask());
        for(var admission:sourceUnitSkillActivation.drainAdmissions()){
            // Normal local-world SP producer supplies notify1. Saved latches
            // and AddEntity active snapshots are deliberately not replayed.
            if(definition!=null&&hasAppliedUnitDefinition())net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntityAndSelf(this,
                new dev.capsulearena.network.SkillActivationFlashPayload(getId(),getUUID(),getUnitId(),admission.slot(),admission.skillId(),++sourceSkillFlashSequence,level().getGameTime()));
        }
        var effective = effectiveUnitSkills(active);
        if(!effective.equals(sourceAppliedMovementUnitSkills) && movementFSM!=null && definition!=null) {
            // Set the cache before projection: its activation getter also calls
            // this producer. A stat change must not recursively re-enter itself.
            sourceAppliedMovementUnitSkills=effective;
            if (SourceUnitSkillStats.hasFeature(effective, 14)) {
                clearVaccineRemovableSourceStatusEffects();
            }
            applySourceMovementAndBoostStats(definition);
        }
    }
    private long sourceSkillFlashSequence;
    /** S2C activation identity, not merely a skill reference or current HP. */
    public List<Integer> getSourceActiveUnitSkillIds() {
        if(!level().isClientSide) { syncSourceUnitSkillActivation();return sourceUnitSkillActivation.activeIds(); }
        var result=new ArrayList<Integer>();
        for(String token:entityData.get(SOURCE_ACTIVE_UNIT_SKILLS).split(",")) {
            try {int id=Integer.parseInt(token);if(SourceUnitSkillActivation.profile(id)!=null && !result.contains(id))result.add(id);}
            catch(NumberFormatException ignored) { }
        }
        return List.copyOf(result);
    }

    /** Battle effects are distinct from the recipient's three selected slots. */
    public List<Integer> getSourceEffectiveUnitSkillIds() {
        return effectiveUnitSkills(getSourceActiveUnitSkillIds());
    }

    private List<Integer> effectiveUnitSkills(List<Integer> own) {
        boolean match = !getSourceMatchAuthority().isEmpty();
        var installed = new java.util.LinkedHashSet<Integer>();
        for (int id : own) {
            var effect = SourceUnitSkillStats.profile(id);
            boolean group = SourceUnitSkillStats.isMatchDispatched(id);
            if (group && (match || effect.recipient() == 2)) continue;
            installed.add(id);
            // The sandbox admits the caster's own team effect without a
            // roster. A running match supplies the actual admitted effects.
            if (effect != null && effect.linkedSkillId() != 0
                    && (effect.recipient() == 0 || SourceUnitSkillStats.isBattleDriven(id)
                    || !match && effect.recipient() == 1 && group))
                installed.add(effect.linkedSkillId());
        }
        if (!match) return List.copyOf(installed);
        for (String token : entityData.get(SOURCE_MATCH_RECEIVED_UNIT_SKILLS).split(",")) {
            if (token.isEmpty()) continue;
            try {
                boolean linked = token.startsWith("linked:");
                int id = Integer.parseInt(linked ? token.substring("linked:".length()) : token);
                if (linked ? SourceUnitSkillStats.profile(id) != null : SourceUnitSkillStats.isMatchDispatched(id)) installed.add(id);
            } catch (NumberFormatException ignored) { }
        }
        return List.copyOf(installed);
    }
    public boolean isSourceUnitSkillActive(int skillId) { return getSourceActiveUnitSkillIds().contains(skillId); }
    public int getSourceActiveUnitSkillMask() {
        if(!level().isClientSide)syncSourceUnitSkillActivation();
        return entityData.get(SOURCE_ACTIVE_UNIT_SKILL_MASK);
    }
    public boolean isSourceUnitSkillSlotActive(int slot) {
        return slot>=0 && slot<3 && (getSourceActiveUnitSkillMask()&(1<<slot))!=0;
    }

    /** Form-local RangeSize plus the native custom and active skill modifiers. */
    public float getSourceEffectiveWeaponRange(WeaponSlot slot) {
        if (slot == null) return 0.0f;
        int sourceSlotIndex = sourceNormalWeaponSlotIndex(slot);
        float range = slot.range;
        if (sourceSlotIndex >= 0) {
            var source = slot.getSourceProfile();
            // 0x6A9B00 (muzzle ray) and 0x64DF20 (moving missile) both
            // consume signed CA0/CA4 by RangeType, except AttackStyle 2.
            range += getSourceProjectileRangeAddRaw(source.attackStyleRaw(), source.rangeTypeRaw())
                    * ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS;
            range += getSourceAttackSkillModifiers(sourceSlotIndex).minecraftRangeAdd();
        }
        return Math.max(0.0f, range);
    }

    public float getSourceDamageResistanceMultiplier(
            WeaponHitType hitType, WeaponType weaponType, int beamPierceRateRaw) {
        return HitMaterialResistanceRuntime.resolveMultiplier(
                getSourceUnitSkillResistance(), hitType, weaponType, beamPierceRateRaw);
    }

    /** Resolve a source stun value against this live entity's class, guard, and skills. */
    public int resolveSourceTargetStun(int rawStun) {
        if (attackFSM == null) return rawStun & 0xFFFF;
        UnitDefinition definition = getUnitDefinition();
        attackFSM.setSourceStunProfile(
                definition != null ? definition.getStunScaleClassRaw() : -1,
                getSourceDynamicStunMultiplier());
        return attackFSM.resolveSourceStun(rawStun);
    }

    private void applySourceCustomMovementLoadoutFromSyncedData() {
        if (!entityData.get(SOURCE_CUSTOM_LOADOUT_OBSERVED)) {
            sourceCustomGaugeInputs = SourceCustomGaugeRegistry.Resolved.UNOBSERVED;
            return;
        }
        var ids = SourceCustomMovementSkillRegistry.parseLoadout(entityData.get(SOURCE_CUSTOM_MOVEMENT_LOADOUT));
        var movement = SourceCustomMovementSkillRegistry.resolve(ids);
        var gauge = SourceCustomGaugeRegistry.resolve(ids);
        sourceCustomMovementLoadout = movement;
        sourceCustomGaugeInputs = gauge;
        sourceCustomGaugeLock.rebuild(gauge.durationMilliseconds());
    }

    /**
     * Apply stats from the unit definition to entity attributes.
     * Called when the unit ID changes.
     */
    private dev.capsulearena.data.ContentActorBindings.Form contentActorForm(@Nullable UnitDefinition definition) {
        return definition==null||contentActorInputs==null?null:contentActorInputs.forms().get(definition.getUnitId());
    }
    private dev.combatcontent.bridge.ActorDocuments.Definition commonActorDefinition(@Nullable UnitDefinition definition) {
        var external=contentActorForm(definition);if(external!=null)return external.definition();
        // Historical unprofiled synthetic definitions keep their existing path;
        // they are not advertised as successfully converted actor documents.
        return definition==null||definition.getSourceMovementProfile()==null?null:
                dev.capsulearena.data.SourceActorContentAdapter.definition(definition);
    }
    public dev.combatcontent.protocol.ActorDocument getCommonActorInputs() {
        return appliedCommonActorInputs==null?null:appliedCommonActorInputs.actor();
    }
    public dev.combatcontent.protocol.ActorDocument.Motion getResolvedActorMotion() {return resolvedActorMotion;}
    public dev.capsulearena.data.ContentActorBindings getContentActorBindings() {return contentActorInputs;}
    /** Explicit private behavior binding at birth only. No live controller/resource replacement. */
    public boolean initializeContentActorInputs(dev.capsulearena.data.ContentActorBindings inputs) {
        if(level().isClientSide||isAddedToLevel()||tickCount!=0||isVehicle()||hasSourceRoomBinding()||!contentActorInputs.forms().isEmpty())return false;
        validateContentActorInputs(inputs);String encoded=inputs.encode();
        contentActorInputs=inputs;sourceWeaponBanks.clear();contentActorReconfigure=true;
        entityData.set(CONTENT_ACTOR_INPUTS,encoded);applyUnitStats(false);return true;
    }
    private void validateContentActorInputs(dev.capsulearena.data.ContentActorBindings inputs) {
        inputs.encode();
        for(var form:inputs.forms().values()){
            var actor=form.definition().actor();
            if(Attributes.MAX_HEALTH.value().sanitizeValue(actor.maximumHealth())!=actor.maximumHealth()
                    ||Attributes.MOVEMENT_SPEED.value().sanitizeValue(actor.motion().runBlocksPerStep())!=actor.motion().runBlocksPerStep())
                throw new IllegalArgumentException("authored actor outside host attribute domain; implicit clamping refused");
            var definition=UnitRegistry.getUnit(form.hostForm());if(definition==null)throw new IllegalArgumentException("private actor behavior form absent");
            for(var e:form.slots().entrySet()){
                var behavior=definition.getCombatWeapon(e.getKey());if(behavior==null)throw new IllegalArgumentException("private actor behavior slot absent");
                var weapon=form.definition().weapons().get(e.getValue());
                if(weapon.secondsPerStep()!=.05||weapon.chainLength()>5)throw new IllegalArgumentException("unsupported private actor weapon time/chain");
                var prototype=createWeaponSlot(definition,e.getKey(),WeaponType.MELEE,WeaponRank.C,0,0,0,0,1);
                WeaponSlot.fromContent(weapon,prototype); // validate the actual host compiler BEFORE any installation mutation
            }
        }
    }
    private void applyUnitStats(boolean refillHealth) {
        applySourceCustomMovementLoadoutFromSyncedData();
        UnitDefinition def = getUnitDefinition();
        if (def != null) {
            var common=commonActorDefinition(def);var actor=common==null?null:common.actor();
            appliedCommonActorInputs=common;
            boolean changedForm = !def.getUnitId().equals(appliedUnitDefinitionId);
            if (!level().isClientSide && (refillHealth
                    || !def.getUnitId().equals(sourceSwordLightSlots.snapshot().activeForm()))) {
                // Full MC spawn/deck/respawn is an explicit fresh-resource
                // adapter. An actual form swap reconstructs only its visited
                // prefix. Rebuilding AttackFSM alone does neither.
                sourceSwordLightSlots.reconstruct(def, refillHealth);
                entityData.set(SOURCE_SWORD_LIGHT_CONTROLS, sourceSwordLightSlots.encoded());
            }
            if (refillHealth) {
                sourceWeaponBanks.clear();
                pendingWeaponSelectionSlot = -1;
                if (!level().isClientSide) entityData.set(SOURCE_AMMO_RESETS_USED, 0);
            }
            if (!def.getUnitId().equals(appliedUnitDefinitionId)) {
                cameraAimPosition = null;
                cameraAimPressLockTick = Integer.MIN_VALUE;
                sourceWeaponMemberBanks.clear();
                for (int slot = 0; slot < sourceMuzzleSnapshots.length; slot++) {
                    sourceMuzzleSnapshots[slot] = null;
                    sourceMuzzleOffsetTicks[slot] = Integer.MIN_VALUE;
                }
            }
            // Health and its maximum belong to the authoritative server. Initial
            // UNIT_ID metadata can arrive after HEALTH/attribute packets; a client
            // refill here overwrote those values until the next hit (e.g.1024->480).
            // The same rule protects injured late joins and form transitions.
            if (!level().isClientSide) {
                float previousHealth = this.getHealth();
                this.getAttribute(Attributes.MAX_HEALTH).setBaseValue(actor==null?def.getHp():actor.maximumHealth());
                this.setHealth(refillHealth ? this.getMaxHealth() : Math.min(previousHealth, this.getMaxHealth()));
                if (changedForm && !appliedUnitDefinitionId.isBlank() && def.getSourceMovementProfile() != null)
                    sourceEnvironmentUnitChanged(def, sourceEnvironmentTransforming);
            }
            applySourceMovementAndBoostStats(def);

            // Wire attack/defense/type for combat system
            this.unitAttack = actor==null?def.getAttack():actor.attack();
            this.unitDefense = actor==null?def.getDefense():actor.defense();
            this.unitType = def.getType();
            if (refillHealth || changedForm || contentActorReconfigure) {
                if (changedForm && originalPrimaryAttackSelectionBound) originalPrimaryAttackInputHeld = false;
                sourceRangedScriptSession=new dev.capsulearena.combat.SourceRangedScriptSession();
                sourceScriptInvocationCount=sourceScriptFactoryCount=0;
                initAttackFSM(def);
                pendingWeaponSelectionSlot = -1;
                var bankDefinition = SourceWeaponBank.definition(def.getUnitId());
                // Two native banks: once they hold this form and another, the other is whatever
                // form is parked (a unit-catalogue chain rebuild may park a non-partner form).
                boolean pairHeld = sourceWeaponBanks.size() >= 2 && sourceWeaponBanks.containsKey(def.getUnitId());
                if (bankDefinition != null && !bankDefinition.alternateFormId().isBlank() && !pairHeld) {
                    var alternate = UnitRegistry.getUnit(bankDefinition.alternateFormId());
                    if (alternate != null) sourceWeaponBanks.computeIfAbsent(alternate.getUnitId(),
                            ignored -> createSourceWeaponBank(alternate, !isSourceAlternateCombatMode()));
                }
            }
            if (level().isClientSide
                    && getActiveCombatProfileId().startsWith("server-rush-")) {
                installServerRushProfileSlot();
            }
            appliedUnitDefinitionId = def.getUnitId();
            contentActorReconfigure=false;
        }
    }

    private void applySourceMovementAndBoostStats(@Nullable UnitDefinition definition) {
        var external=contentActorForm(definition);
        if(external!=null&&movementFSM!=null){
            sourceAppliedMovementUnitSkills=getSourceEffectiveUnitSkillIds();sourceResolvedMovement=null;
            applyCommonActorMotion(external.definition().actor().motion());
            var equipment=SourceEquipmentSkillRegistry.getProfile(getSourceEquipmentSkillId());
            sourceEquipmentMovementActive=equipment!=null&&equipment.hasMovementAndBoost()&&equipment.isActive(getHealth(),getMaxHealth());
            return;
        }
        if (definition == null || definition.getSourceMovementProfile() == null
                || movementFSM == null) return;
        var activeUnitSkills=getSourceEffectiveUnitSkillIds();
        sourceAppliedMovementUnitSkills=activeUnitSkills;
        var unitStats=SourceUnitSkillStats.resolve(activeUnitSkills);
        int itemMoveLevel = 0;
        int itemDashLevel = 0;
        int itemQuickStepLevel = 0;
        int itemMotiveLevel = 0;
        int itemBoostPowerRaw = 0;
        float itemBoostIncreaseRaw = 0.0f;
        for (SourceCombatItemRegistry.Profile itemStatus
                : activeSourceCombatItemStatuses()) {
            if (!itemStatus.sourceScalarStatusConsumed()
                    && !itemStatus.sourceBoosterUpConsumed()) continue;
            itemMoveLevel += itemStatus.moveLevelDelta();
            itemDashLevel += itemStatus.dashLevelDelta();
            itemQuickStepLevel += itemStatus.quickStepLevelDelta();
            itemMotiveLevel += itemStatus.motiveLevelDelta();
            itemBoostPowerRaw += itemStatus.boostPowerRaw();
            itemBoostIncreaseRaw += itemStatus.boostIncreaseRateRaw();
        }
        // 0x693BD0: the attached charge stage's status adds its four level deltas.
        var chargeStatus = sourceChargeAttachedStatus();
        if (chargeStatus != null) {
            itemMoveLevel += chargeStatus.moveLevelDelta();
            itemDashLevel += chargeStatus.dashLevelDelta();
            itemQuickStepLevel += chargeStatus.quickStepLevelDelta();
            itemMotiveLevel += chargeStatus.motiveLevelDelta();
        }
        // The environment deltas join the move, dash and motive levels; quick step keeps its own.
        int[] environment = sourceEnvironmentSpeedDeltas();
        sourceResolvedMovement = SourceEquipmentSkillRegistry.resolveMovement(
                getSourceEquipmentSkillId(), definition.getSourceMovementProfile(),
                sourceCustomMovementLoadout.quickStepScale(), getHealth(), getMaxHealth(),
                (short)(itemMoveLevel+unitStats.move()+environment[0]), (short)(itemDashLevel+unitStats.dash()+environment[1]),
                (short)(itemQuickStepLevel+unitStats.quick()), (short)(itemMotiveLevel+unitStats.motive()+environment[2]),
                itemBoostIncreaseRaw+unitStats.regenAdd(), itemBoostPowerRaw+unitStats.boost());
        // CUnit B2C/B38/B44 are independent of the 2EEC spatial scalar.
        // The latter still owns camera/origin/effect and melee geometry.
        applyCommonActorMotion(dev.capsulearena.data.SourceActorContentAdapter.resolvedMotion(sourceResolvedMovement));
        SourceEquipmentSkillRegistry.EquipmentProfile profile =
                SourceEquipmentSkillRegistry.getProfile(getSourceEquipmentSkillId());
        sourceEquipmentMovementActive = profile != null && profile.hasMovementAndBoost()
                && profile.isActive(getHealth(), getMaxHealth());
    }

    private void applyCommonActorMotion(dev.combatcontent.protocol.ActorDocument.Motion motion) {
        if(motion.secondsPerStep()!=.05)throw new IllegalArgumentException("unsupported private actor movement quantum");
        resolvedActorMotion=motion;
        this.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(motion.runBlocksPerStep());
        movementFSM.setMaxRunSpeed(motion.runBlocksPerStep());movementFSM.setBoostDashSpeed(motion.boostBlocksPerStep());
        movementFSM.setQuickStepSpeed(motion.sideStepBlocksPerStep());boostSystem.setMaxBoost(motion.boostCapacity());
        boostSystem.setRegenPerSecond(motion.boostRegenerationPerSecond());boostSystem.setDrainPerSecond(motion.boostDrainPerSecond());
        if(!level().isClientSide)setBoostGauge(boostSystem.getBoostGauge());
    }

    private int[] sourceEnvironmentSpeedDeltas() {
        if (level().isClientSide) {
            var synced = entityData.get(SOURCE_ENVIRONMENT_LEVELS);
            return new int[]{Math.round(synced.x()), Math.round(synced.y()), Math.round(synced.z())};
        }
        int[] deltas = sourceEnvironment.speedDeltas();
        entityData.set(SOURCE_ENVIRONMENT_LEVELS, new org.joml.Vector3f(deltas[0], deltas[1], deltas[2]));
        return deltas;
    }

    /** The form's move, dash and motive levels plus every active non-environment delta: statuses,
     * the charge stage, unit skills and the equipment skill. */
    private int[] sourceLevelsWithoutEnvironment(UnitDefinition definition) {
        var profile = definition.getSourceMovementProfile();
        var unitStats = SourceUnitSkillStats.resolve(getSourceEffectiveUnitSkillIds());
        int[] levels = {profile.moveLevelRaw() + unitStats.move(), profile.dashLevelRaw() + unitStats.dash(),
                profile.motivePowerRaw() + unitStats.motive()};
        for (SourceCombatItemRegistry.Profile itemStatus : activeSourceCombatItemStatuses()) {
            if (!itemStatus.sourceScalarStatusConsumed() && !itemStatus.sourceBoosterUpConsumed()) continue;
            levels[0] += itemStatus.moveLevelDelta();
            levels[1] += itemStatus.dashLevelDelta();
            levels[2] += itemStatus.motiveLevelDelta();
        }
        var chargeStatus = sourceChargeAttachedStatus();
        if (chargeStatus != null) {
            levels[0] += chargeStatus.moveLevelDelta();
            levels[1] += chargeStatus.dashLevelDelta();
            levels[2] += chargeStatus.motiveLevelDelta();
        }
        var equipment = SourceEquipmentSkillRegistry.getProfile(getSourceEquipmentSkillId());
        if (equipment != null && equipment.runtimeSupported() && equipment.hasMovementAndBoost()
                && equipment.isActive(getHealth(), getMaxHealth())) {
            levels[0] += equipment.moveLevelDelta();
            levels[1] += equipment.dashLevelDelta();
            levels[2] += equipment.motiveLevelDelta();
        }
        return levels;
    }

    private @Nullable dev.capsulearena.movement.SourceUnitEnvironment.Profile sourceEnvironmentProfile(
            UnitDefinition definition) {
        try {
            return dev.capsulearena.movement.SourceUnitEnvironment.get().profile(Integer.parseInt(definition.getUnitId()));
        } catch (NumberFormatException authoredActor) {
            return null;
        }
    }

    private void sourceEnvironmentUnitChanged(UnitDefinition definition, boolean transform) {
        sourceEnvironment.unitChanged(transform, definition.getSourceMovementProfile().dashTypeRaw() == 1,
                sourceEnvironmentProfile(definition), dev.capsulearena.movement.SourceUnitEnvironment.get().terrain(),
                sourceLevelsWithoutEnvironment(definition));
        syncSourceStopEffect();
    }

    private void syncSourceStopEffect() {
        if (!level().isClientSide) entityData.set(SOURCE_STOP_EFFECT, sourceEnvironment.stopEffect());
    }

    /** The stopped-terrain effect code the server keeps: bit 0 while attached, the higher bits
     * counting its restarts. Clients present the effect from it. */
    public int getSourceStopEffect() {
        return entityData.get(SOURCE_STOP_EFFECT);
    }

    /** One update's water block, then (on the server, which owns the levels) its terrain-cell
     * block; a level change recomputes the speeds. Clients track the water for the movement and
     * the splashes. */
    private void refreshSourceEnvironment() {
        var definition = getUnitDefinition();
        var movement = definition == null ? null : definition.getSourceMovementProfile();
        if (movement == null) return;
        int cell = level().isClientSide ? sourceEnvironment.terrainCell() : sourceTerrainFlags();
        var probe = dev.capsulearena.movement.SourceWaterVolumes.sample(level(), getBoundingBox(), Double.POSITIVE_INFINITY);
        if (!probe.inside() && !sourceEnvironment.inWater() && cell == sourceEnvironment.terrainCell()) return;
        var table = dev.capsulearena.movement.SourceUnitEnvironment.get();
        var profile = sourceEnvironmentProfile(definition);
        var sample = dev.capsulearena.movement.SourceWaterVolumes.sample(level(), getBoundingBox(), table.water().deepDepthRaw());
        int water = sourceEnvironment.waterLevel();
        var event = sourceEnvironment.updateWater(sample, movement.dashTypeRaw() == 1, profile);
        if (level().isClientSide) {
            if (event != dev.capsulearena.movement.SourceEnvironmentState.WaterEvent.NONE)
                dev.capsulearena.client.SourceWaterPresentation.play(this, event, profile, table.water());
            return;
        }
        boolean terrain = sourceEnvironment.updateTerrain(cell,
                sourceChargeShot.charging() || attackFSM.sourceBc8() != 0, profile, table.terrain(),
                new int[]{movement.moveLevelRaw(), movement.dashLevelRaw(), movement.motivePowerRaw()},
                sourceLevelsWithoutEnvironment(definition));
        if (terrain) syncSourceStopEffect();
        if (terrain || water != sourceEnvironment.waterLevel()) applySourceMovementAndBoostStats(definition);
    }

    /** Deep water as the water block stores it (inside water, state deep). */
    private boolean sourceDeepWater() {
        return sourceEnvironment.inWater() && sourceEnvironment.waterState() == dev.capsulearena.movement.SourceWaterVolumes.DEEP;
    }

    /** Vanilla fluid travel and currents do not move units; water acts through its source rules. */
    @Override
    public boolean isAffectedByFluids() {
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    /** Whether the unit's collision sphere lies wholly under the surface of the water it is in. */
    public boolean isSourceSubmerged() {
        var definition = getUnitDefinition();
        var profile = definition == null ? null : definition.getSourceMovementProfile();
        if (!sourceEnvironment.inWater() || profile == null) return false;
        double scale = getSourceModelBaseScaleRaw() / dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        return sourceEnvironment.surfaceY() > getY() + (profile.unitCollisionCenterYRaw322() + profile.unitExtentRaw31E()) * scale;
    }

    /** The unit's water and terrain environment. */
    public dev.capsulearena.movement.SourceEnvironmentState getSourceEnvironment() {
        return sourceEnvironment;
    }

    public @Nullable SourceEquipmentSkillRegistry.ResolvedMovement getSourceResolvedMovement() {
        return sourceResolvedMovement;
    }

    private void refreshSourceEquipmentActivation() {
        SourceEquipmentSkillRegistry.EquipmentProfile profile =
                SourceEquipmentSkillRegistry.getProfile(getSourceEquipmentSkillId());
        boolean active = profile != null && profile.hasMovementAndBoost()
                && profile.isActive(getHealth(), getMaxHealth());
        if (active != sourceEquipmentMovementActive || !getSourceEffectiveUnitSkillIds().equals(sourceAppliedMovementUnitSkills)) {
            applySourceMovementAndBoostStats(getUnitDefinition());
        }
    }

    /**
     * Begin the source-authored directed transformation for the current form.
     *
     * <p>The target is not inferred from names or model IDs: it comes only from
     * {@code tbl_Units.UnitNumber_Transform}. A bidirectional form works because
     * its target definition has a reciprocal edge; a one-way target simply has
     * no outgoing transformation and a second request is rejected.
     *
     * @return true when a valid transform animation was started
     */
    /** The player's transform request. On a form a stage rule names, the unit catalogue's
     * gate refuses it unless that form's rule is eligible (a final stage never transforms). */
    public boolean requestTransform() {
        if (!level().isClientSide && getControllingPassenger() instanceof Player
                && dev.capsulearena.combat.SourceStageRules.managed(getUnitId()) && !sourceStageRuleEligible()) {
            return false;
        }
        return requestTransformAdmission();
    }

    /** The catalogue's stage runtime after the skill update: the player's own unit asks for
     * its rule's transform through the ordinary admission once the rule is eligible. */
    private void advanceSourceStageRule() {
        if (level().isClientSide || pendingTransformUnitId != null || !(getControllingPassenger() instanceof Player)
                || !sourceStageRuleEligible()) return;
        String source = getUnitId();
        if (requestTransformAdmission())
            CapsuleArena.LOGGER.info("[Arena stage rule] {} -> {} admitted hp={}/{}", source,
                    pendingTransformUnitId != null ? pendingTransformUnitId : getUnitId(),
                    sourceHpForFormSkill(getHealth()), sourceHpForFormSkill(getMaxHealth()));
    }

    private boolean sourceStageRuleEligible() {
        var rule = dev.capsulearena.combat.SourceStageRules.rule(getUnitId());
        var definition = getUnitDefinition();
        if (rule == null || definition == null || definition.getTransformation() == null) return false;
        return rule.eligible(definition.getTransformation().getTargetUnitId(),
                sourceUnitSkillActivation.activeIds().contains(rule.skill()),
                sourceHpForFormSkill(getHealth()), sourceHpForFormSkill(getMaxHealth()));
    }

    private boolean requestTransformAdmission() {
        if (this.level().isClientSide || pendingTransformUnitId != null || movementFSM == null) {
            return false;
        }
        if (attackFSM != null && attackFSM.getCurrentState() != AttackState.IDLE) {
            return false;
        }
        if (!movementFSM.getCurrentState().canTransitionTo(MovementState.TRANSFORM)) {
            return false;
        }
        // 0x6D8B90, reached once a Move state accepts the transform key, removes the
        // charge's start effect and status before any of its own checks.
        stopSourceChargePresentation();
        UnitDefinition current = getUnitDefinition();
        if (current == null || !current.canTransform() || current.getTransformation() == null) {
            return false;
        }
        String targetUnitId = current.getTransformation().getTargetUnitId();
        if (targetUnitId.isBlank() || UnitRegistry.getUnit(targetUnitId) == null) {
            return false;
        }
        UnitDefinition.Transformation transformation = current.getTransformation();
        if (!"target-form-commit-not-rollback".equals(
                transformation.getEarlyExitPolicy())
                || transformation.getFixedRecoveryTicks() != 0
                || !transformation.getActiveInputPolicy().contains(
                "repeated R has no effect")
                || transformation.getLocalReadyThresholdSourceUpdates() != 25
                || transformation.getLocalReadyAfterSourceUpdates() != 26
                || transformation.getLocalReadyMinecraftTicks20() != 9
                || !transformation.getSpecialRequestGate().contains("CUnitAttackFSM+0x9B2")) {
            CapsuleArena.LOGGER.warn(
                    "[Arena transform] rejected unresolved release/reentry contract unit={} "
                            + "target={} earlyExit={} recovery={} activeInput={}",
                    getUnitId(), targetUnitId, transformation.getEarlyExitPolicy(),
                    transformation.getFixedRecoveryTicks(),
                    transformation.getActiveInputPolicy());
            return false;
        }
        if (getControllingPassenger() instanceof Player
                && getSourceTransformLocalReadyTicks()
                < transformation.getLocalReadyMinecraftTicks20()) {
            return false;
        }
        if (!passesSourceTransformRequestCondition(transformation)) {
            return false;
        }
        // The server's accepted bank is recorded before the request runs: a commit-first
        // edge commits inside it, and a unit-catalogue chain commit then rebases this bank.
        boolean requestedBank=!isSourceAlternateCombatMode();
        boolean previousServerBank=isSourceServerAlternateForm();
        entityData.set(SOURCE_SERVER_FORM_BANK,requestedBank);
        boolean accepted=beginSourceTransform(targetUnitId,transformation.resetsLocalReadyOnAccept(),false);
        if(!accepted)entityData.set(SOURCE_SERVER_FORM_BANK,previousServerBank);
        return accepted;
    }

    /** Shared exact model/action clock; no manual input or attack-IDLE gate here.
     * 6892A0 automatic1 and deferred replay have distinct admission BEFORE this. */
    private boolean beginSourceTransform(String targetUnitId,boolean resetLocalReady,boolean automatic) {
        if(level().isClientSide||movementFSM==null)return false;
        boolean alternateBank = isSourceAlternateCombatMode();
        String animationAction = alternateBank ? "change_ms" : "change_ma";
        boolean commitBeforeAnimation = !alternateBank;
        String visualUnitId = alternateBank ? getUnitId() : targetUnitId;
        var transformProfile = dev.capsulearena.combat.SourceTransformActionTimeline.get(
                getUnitId(), alternateBank);
        if (transformProfile == null) {
            if (!alternateBank && !automatic
                    && dev.capsulearena.data.SourceUnitCount.overlayUnitIds().contains(getUnitId())
                    && dev.capsulearena.data.SourceUnitCount.overlayUnitIds().contains(targetUnitId))
                return completeUnitCatalogueHopWithoutAnimation(targetUnitId, resetLocalReady);
            // MC fail-closed admission adapter, NOT a recovered native gate:
            // 6DBB90 may retain a null ChangeAni handle, but the producer of
            // that handle's completion event is still unproved. Do not invent
            // a one-tick completion or borrow the opposite bank's animation.
            CapsuleArena.LOGGER.warn("[Arena transform] adapter-blocked unresolved null-handle completion unit={} liveBank={} action={}",
                    getUnitId(), alternateBank ? 1 : 0, animationAction);
            return false;
        }
        if (!transformProfile.target().equals(targetUnitId)
                || !transformProfile.carrier().equals(visualUnitId)
                || !transformProfile.action().equals(animationAction)
                || transformProfile.commitBeforeAnimation() != commitBeforeAnimation) {
            throw new IllegalStateException("live-bank transform profile identity mismatch "
                    + getUnitId() + " bank=" + (alternateBank ? 1 : 0));
        }
        pendingTransformUnitId = targetUnitId;
        sourceJumpAction.loseStartMembershipProvenance("accepted-transform");
        if (resetLocalReady) {
            entityData.set(SOURCE_TRANSFORM_LOCAL_READY_TICKS, 0);
        }
        int durationTicks = transformProfile.durationTicks20(1.0f);
        // Keep the edge target independent from the target form's reciprocal
        // transformation.  Renderer code must not derive it a second time.
        entityData.set(TRANSFORM_TARGET_UNIT_ID, targetUnitId);
        entityData.set(TRANSFORM_SOURCE_UNIT_ID, getUnitId());
        entityData.set(TRANSFORM_VISUAL_UNIT_ID, visualUnitId);
        entityData.set(TRANSFORM_ANIMATION_ACTION, animationAction);
        entityData.set(TRANSFORM_DURATION_TICKS, durationTicks);
        entityData.set(TRANSFORM_COMMIT_TICK, commitBeforeAnimation ? 0 : durationTicks);
        movementFSM.transformInit(
                !alternateBank, durationTicks, commitBeforeAnimation);
        sourceTransformNotifications.started();publishSourceTransformNotificationState();
        setMovementState(STATE_TRANSFORM);
        sourceFormPresentationCounter=Math.incrementExact(sourceFormPresentationCounter);
        var command=dev.capsulearena.combat.SourceFormPresentationCommand.create(
                sourceFormPresentationCounter,entityData.get(TRANSFORM_SOURCE_START_TICK),
                transformProfile,entityData.get(TRANSFORM_SOURCE_INITIAL_RATE),getWeaponSlot(),
                getCombatActionSequence(),getSourceCombatItemUseSequence(),automatic);
        entityData.set(SOURCE_FORM_PRESENTATION_COMMAND,command.encode());
        return true;
    }

    public boolean isSourceServerAlternateForm() {return entityData.get(SOURCE_SERVER_FORM_BANK);}

    /** A unit-catalogue hop whose target has no change_ma: the swap commits first, and
     * TransformUpdate meeting no animation queues WAIT in its first update (native empty-event
     * path 0x6D9B22..0x6D9B39; the catalogue's transform recovery extends it to a cached model's
     * stale events for committed catalogue hops), and TransformRelease ends the transform. That
     * completes within one Minecraft tick. */
    private boolean completeUnitCatalogueHopWithoutAnimation(String target, boolean resetLocalReady) {
        String source = getUnitId();
        pendingTransformUnitId = target;
        sourceJumpAction.loseStartMembershipProvenance("accepted-transform");
        if (resetLocalReady) entityData.set(SOURCE_TRANSFORM_LOCAL_READY_TICKS, 0);
        commitPendingTransform();
        movementFSM.waitInit();
        clearTransformVisual();
        CapsuleArena.LOGGER.info("[Arena transform] unit-catalogue hop without change_ma completed through WAIT: {} -> {}",
                source, target);
        return true;
    }
    public int getSourceAutoFormSequence() {return entityData.get(SOURCE_AUTO_FORM_SEQUENCE);}
    public String getSourceAutoFormTarget() {return entityData.get(SOURCE_AUTO_FORM_TARGET);}
    public int getSourceMode1PulseSequence() {return entityData.get(SOURCE_MODE1_PULSE_SEQUENCE);}
    public int getSourceTransformNotifyMode() {return entityData.get(SOURCE_TRANSFORM_NOTIFY_MODE);}
    public boolean isSourceTransformDeferred() {return entityData.get(SOURCE_TRANSFORM_DEFERRED);}
    public int getSourceTransformJumpResetSequence() {return entityData.get(SOURCE_TRANSFORM_JUMP_RESET);}
    private boolean hasSourceMode1TransformPulse() {
        var def = getUnitDefinition();
        var refs = def == null ? List.<Integer>of() : def.getSourceSkillRefs();
        int visual = 0;
        for (int slot = 0; slot < Math.min(2, refs.size()); slot++) {
            int v = dev.capsulearena.combat.SourceSkillVisualTypes.visualTypeRaw(refs.get(slot));
            if (v > 0) {
                visual = v;
                break;
            }
        }
        return visual == 1 && !SourceUnitSkillStats.hasFeature(getSourceEffectiveUnitSkillIds(), 23);
    }
    private void triggerSourceMode1TransformPulse() {
        if (level().isClientSide) {
            return;
        }
        entityData.set(SOURCE_MODE1_PULSE_SEQUENCE, getSourceMode1PulseSequence() + 1);
        Vec3 center = position().add(0.0, 50.0 / 40.0, 0.0);
        double radius = 100.0 / 40.0;
        var pulseSphere = new dev.capsulearena.combat.SourceMeleeCollision.Sphere(center, (float) radius);
        for (LivingEntity target : level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(4.0))) {
            if (target == this || !isValidCombatTarget(target) || target.isInvulnerable()) continue;
            if (target instanceof UnitEntity enemyUnit) {
                if (enemyUnit.isSourceRespawning() || enemyUnit.isSourceStealthActive()
                        || enemyUnit.getCurrentSourceUnitStatus() != SourceUnitHurtState.NORMAL
                        || enemyUnit.getAttackFSM() == null) continue;
                var targetSphere = sourceMeleeTargetSphere(enemyUnit);
                boolean hit = targetSphere != null
                        ? pulseSphere.intersects(targetSphere)
                        : enemyUnit.getBoundingBox().distanceToSqr(center) <= radius * radius;
                if (!hit) continue;
                Vec3 dir = knockbackDirectionTo(enemyUnit);
                if (!hasSourceRoomBinding() && !enemyUnit.hasSourceRoomBinding()) {
                    float nextHp = Math.max(0.0f, enemyUnit.getHealth() - ArenaStatAdapter.toMinecraftDamage(4));
                    enemyUnit.setHealth(nextHp);
                }
                if (enemyUnit.isAlive()) {
                    enemyUnit.writeSourceServerHurtState(SourceUnitHurtState.KNOCKDOWN,
                            dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,
                            sourceServerHurtClock.getAsInt());
                    enemyUnit.getAttackFSM().applySourceNoDamageKnockdown(dir);
                    enemyUnit.setCurrentSourceUnitStatus(SourceUnitHurtState.KNOCKDOWN);
                    enemyUnit.getAttackFSM().publishCommittedState();
                    enemyUnit.setAttackState(mapAttackFsmStateToLegacy(enemyUnit.getAttackFSM().getCurrentState()));
                    enemyUnit.syncAttackFsmSnapshot();
                    enemyUnit.setDeltaMovement(dir.x * 0.2, enemyUnit.getDeltaMovement().y, dir.z * 0.2);
                    enemyUnit.hasImpulse = true;
                }
            } else if (target.getBoundingBox().distanceToSqr(center) <= radius * radius) {
                Vec3 dir = knockbackDirectionTo(target);
                target.setDeltaMovement(dir.x * 0.2, target.getDeltaMovement().y, dir.z * 0.2);
                target.hasImpulse = true;
            }
        }
    }
    private void publishSourceTransformNotificationState() {
        if(level().isClientSide)return;
        entityData.set(SOURCE_TRANSFORM_NOTIFY_MODE,sourceTransformNotifications.mode());
        entityData.set(SOURCE_TRANSFORM_DEFERRED,sourceTransformNotifications.deferred());
    }
    private String sourcePairedTransformTarget() {
        var definition=SourceWeaponBank.definition(getUnitId());
        return definition==null?"":definition.alternateFormId();
    }
    private void receiveSourceAutomaticForm(String target) {
        var message=dev.capsulearena.combat.SourceTransformNotificationState.Message.network(sourcePairedTransformTarget(),target,true);
        var intent=sourceTransformNotifications.receive(message,!sourcePairedTransformTarget().isBlank(),getCurrentSourceUnitStatus());
        executeSourceTransformNotification(intent);
    }
    private void executeSourceTransformNotification(dev.capsulearena.combat.SourceTransformNotificationState.Intent intent) {
        if(intent==dev.capsulearena.combat.SourceTransformNotificationState.Intent.NONE){publishSourceTransformNotificationState();return;}
        String paired=sourcePairedTransformTarget();
        if(intent==dev.capsulearena.combat.SourceTransformNotificationState.Intent.DIRECT_SWAP){
            pendingTransformUnitId=paired;commitPendingTransform();movementFSM.waitInit();clearTransformVisual();
            entityData.set(SOURCE_FORM_PRESENTATION_COMMAND, "");
        }else{
            boolean queue=true;
            boolean resetReady=false;
            if(intent==dev.capsulearena.combat.SourceTransformNotificationState.Intent.REPLAY_REQUEST){
                var definition=getUnitDefinition();var transformation=definition==null?null:definition.getTransformation();
                queue=transformation!=null&&!sourceSpecialAdmissionInFlight&&passesSourceTransformRequestCondition(transformation)
                        &&(!(getControllingPassenger() instanceof Player)||getSourceTransformLocalReadyTicks()>=transformation.getLocalReadyMinecraftTicks20());
                resetReady=queue&&transformation.resetsLocalReadyOnAccept();
            }
            // 6DD900 consumes mode1 even on an already-active Transform record.
            if((queue||movementFSM.getCurrentState()==MovementState.TRANSFORM)&&sourceTransformNotifications.mode()==1) {
                boolean pulseEligible = !entityData.get(SOURCE_ALTERNATE_COMBAT_MODE) && hasSourceMode1TransformPulse();
                if (beginSourceTransform(paired,resetReady,true) && pulseEligible) {
                    triggerSourceMode1TransformPulse();
                }
            }
            resetSourceTransformJump();
        }
        publishSourceTransformNotificationState();
    }
    private void resetSourceTransformJump() {
        // Preserve raw physical key latches and monotonic network samples.
        serverJumpGaugeBridge.invalidate();
        entityData.set(SOURCE_TRANSFORM_JUMP_RESET,getSourceTransformJumpResetSequence()+1);
    }

    private boolean passesSourceTransformRequestCondition(
            UnitDefinition.Transformation transformation) {
        var admission=dev.capsulearena.combat.SourceFormAdmissionAdapter.declaration(transformation.getTargetRequestConditionRaw());
        return dev.combatcontent.bridge.FormAdmissions.allows(admission,new dev.combatcontent.bridge.FormAdmissions.Facts(){
            public dev.combatcontent.bridge.FormAdmissions.Vitals vitals(){return new dev.combatcontent.bridge.FormAdmissions.Vitals(getHealth(),getMaxHealth());}
            public dev.combatcontent.bridge.FormAdmissions.Magazine magazine(dev.combatcontent.protocol.FormAdmission.MagazineRef resource){
                WeaponSlot third;
                if(resource.equals(dev.capsulearena.combat.SourceFormAdmissionAdapter.ACTIVE))third=attackFSM==null?null:attackFSM.getWeaponSlot(2);
                else if(resource.equals(dev.capsulearena.combat.SourceFormAdmissionAdapter.PAIRED)){
                    var definition=SourceWeaponBank.definition(getUnitId());var bank=definition==null?null:sourceWeaponBanks.get(definition.alternateFormId());third=bank==null?null:bank.slot(2);
                }else throw new IllegalArgumentException("unbound private admission resource");
                return third==null?null:new dev.combatcontent.bridge.FormAdmissions.Magazine(third.isEnabled(),third.getAmmoCurrent(),third.getAmmoMax());
            }
        });
    }

    public int getSourceTransformLocalReadyTicks() {
        return entityData.get(SOURCE_TRANSFORM_LOCAL_READY_TICKS);
    }

    /** Local-player input gate precedes transport; server admission is separate. */
    public boolean isSourceTransformInputReady() {
        UnitDefinition definition = getUnitDefinition();
        UnitDefinition.Transformation transform = definition != null ? definition.getTransformation() : null;
        return transform != null && getTransformAnimationAction().isBlank()
                && getSourceTransformLocalReadyTicks() >= transform.getLocalReadyMinecraftTicks20();
    }

    private void commitPendingTransform() {
        if (level().isClientSide || pendingTransformUnitId == null) {
            return;
        }
        String targetUnitId = pendingTransformUnitId;
        pendingTransformUnitId = null;
        UnitDefinition target = UnitRegistry.getUnit(targetUnitId);
        if (target == null) {
            return;
        }
        // 6798F0 suspends statuses head-to-tail before swapping model/grid.
        // Non-neutral Scale removal resets the one shared 2EEC carrier;
        // never recompute it as leader * latest-live-item.
        var retainedStatuses = activeSourceCombatItemStatuses();
        for (var status : retainedStatuses) applySourceItemScaleEvent(status, false);
        var previous = getUnitDefinition();
        if (isSourceLeader() && previous != null && previous.canTransform()
                && !target.canTransform() && previous.getSourceMovementProfile() != null
                && previous.getSourceMovementProfile().leaderSpeedThresholdRawFb5()
                < SourceSpeedMultiplierRuntime.LEADER_THRESHOLD_RAW) {
            setSourceSpeedMultiplier(SourceSpeedMultiplierRuntime.SMALL_UNIT_LEADER_MULTIPLIER);
        }
        // original client 0x006798F0 swaps the two form controllers and toggles
        // CUnit+0xE34 before rebuilding active skill aggregates.
        String left = previous == null ? "" : previous.getUnitId();
        boolean bankBefore = entityData.get(SOURCE_ALTERNATE_COMBAT_MODE);
        String parked = sourceParkedForm(left);
        if (!bankBefore && !left.isBlank() && !parked.isBlank() && !targetUnitId.equals(parked)
                && dev.capsulearena.data.SourceUnitCount.overlayUnitIds().contains(targetUnitId)) {
            // The catalogue's swap hook rebases the parked slot to a catalogue target and
            // rebuilds both weapon tables (0x006BB150) before the native swap: the current form
            // stays in the standard bank, the target takes the alternate bank's position, and
            // the parked form's state is gone.
            rebuildSourceWeaponBanks(left, left, targetUnitId, parked);
            invalidateSourceRetainedModels("catalogue-model-bank-replacement");
        }
        boolean alternateAfterSwap = !bankBefore;
        if (alternateAfterSwap && previous != null && entersUnitCatalogueChainForm(previous.getUnitId(), target)) {
            // Unit-catalogue form chains (the catalogue's swap hook after 0x006798F0): a
            // catalogue form whose own edge leads neither back to the form just left nor to
            // itself becomes the base form, with +0xE34 cleared and the weapon tables rebuilt.
            // Its next hop plays change_ma on the target and commits first. The rebuild puts the
            // entered form in the standard bank (taking that position's state, the left form's)
            // and the left form in the alternate bank (taking the entered form's position).
            alternateAfterSwap = false;
            entityData.set(SOURCE_SERVER_FORM_BANK, false);
            sourceServerBaseForm = targetUnitId;
            rebuildSourceWeaponBanks(targetUnitId, left, left, targetUnitId);
            invalidateSourceRetainedModels("catalogue-model-bank-rebase");
        }
        entityData.set(SOURCE_ALTERNATE_COMBAT_MODE, alternateAfterSwap);
        // Preserve the live source model scale BEFORE publishing target UNIT_ID.
        // The first client draw may already be the committed target; this
        // replicated carrier must not depend on a previous local render.
        entityData.set(SOURCE_MODEL_BASE_SCALE_RAW,getSourceModelBaseScaleRaw());
        entityData.set(UNIT_ID, targetUnitId);
        if (!sourceRetainedRangeClocks.isEmpty()) {
            sourceRetainedRangeClock = sourceRetainedRangeClocks.get(targetUnitId);
            sourceRetainedFollowsJump = false;
            // 6798F0 swaps the retained models and updates the newly active model once.
            if (isAddedToLevel() && sourceRetainedRangeClock != null) sourceRetainedRangeClock.advanceModel();
        }
        sourceEnvironmentTransforming = true;
        try { applyUnitStats(false); } finally { sourceEnvironmentTransforming = false; }
        // Re-add the retained list in its original order; the final small
        // leader write is later than those item events in native 6798F0.
        for (var status : retainedStatuses) applySourceItemScaleEvent(status, true);
        if (isSourceLeader() && target.getSourceMovementProfile() != null
                && target.getSourceMovementProfile().leaderSpeedThresholdRawFb5()
                < SourceSpeedMultiplierRuntime.LEADER_THRESHOLD_RAW) {
            setSourceSpeedMultiplier(SourceSpeedMultiplierRuntime.SMALL_UNIT_LEADER_MULTIPLIER);
        }
        var bankDefinition = SourceWeaponBank.definition(targetUnitId);
        if (bankDefinition == null)
            throw new IllegalStateException("missing source transform weapon default: " + targetUnitId);
        setWeaponSlot(bankDefinition.defaultSlot());
        // A button snapshot belongs to the form that admitted it. The new
        // bank waits for its rider's next packet, including held-fire input.
        if (originalPrimaryAttackSelectionBound) {
            originalGuardInputHeld = originalSniperInputHeld = originalPrimaryAttackInputHeld = false;
            originalPrimaryAttackSlot = getWeaponSlot();
        }
        restorePilotWeaponSelection();
    }

    /** The form in the other native bank: the unit's second bank once a rebuild left two, else
     * the form's recorded partner. */
    private String sourceParkedForm(String current) {
        if (sourceWeaponBanks.size() == 2 && sourceWeaponBanks.containsKey(current))
            for (var form : sourceWeaponBanks.keySet()) if (!form.equals(current)) return form;
        var definition = SourceWeaponBank.definition(current);
        return definition == null ? "" : definition.alternateFormId();
    }

    /** 0x006BB150 for the two native banks: {@code standard} takes the state of the bank that held
     * {@code standardPosition}, {@code alternate} that of {@code alternatePosition}; each populated
     * slot refills to its record's maximum and keeps the position's reload and cooldown. */
    private void rebuildSourceWeaponBanks(String standard, String standardPosition,
                                          String alternate, String alternatePosition) {
        var standardBefore = sourceWeaponBanks.get(standardPosition);
        var alternateBefore = sourceWeaponBanks.get(alternatePosition);
        var rebuiltStandard = createSourceWeaponBank(UnitRegistry.getUnit(standard), false);
        rebuiltStandard.rebuildOver(standardBefore);
        var rebuiltAlternate = createSourceWeaponBank(UnitRegistry.getUnit(alternate), true);
        rebuiltAlternate.rebuildOver(alternateBefore);
        sourceWeaponBanks.clear();
        sourceWeaponBanks.put(standard, rebuiltStandard);
        sourceWeaponBanks.put(alternate, rebuiltAlternate);
    }

    /** A unit-catalogue form entered from {@code left} whose own transform edge is set and
     * leads neither back to {@code left} nor to itself (an entry or a chain stage). Original
     * forms keep the native swap unchanged. */
    static boolean entersUnitCatalogueChainForm(String left, UnitDefinition entered) {
        var transformation = entered.getTransformation();
        String next = transformation == null ? "" : transformation.getTargetUnitId();
        if (next == null || next.isBlank() || next.equals(left) || next.equals(entered.getUnitId())) return false;
        return dev.capsulearena.data.SourceUnitCount.overlayUnitIds().contains(entered.getUnitId());
    }

    @Nullable
    public String getPendingTransformUnitId() {
        return pendingTransformUnitId;
    }

    public String getTransformVisualUnitId() {
        var client=level().isClientSide?sourceAutoFormPresentation.envelope():null;if(client!=null)return client.profile().carrier();
        return entityData.get(TRANSFORM_VISUAL_UNIT_ID);
    }

    public String getTransformTargetUnitId() {
        var client=level().isClientSide?sourceAutoFormPresentation.envelope():null;if(client!=null)return client.profile().target();
        return entityData.get(TRANSFORM_TARGET_UNIT_ID);
    }

    public String getTransformSourceUnitId() {
        var client=level().isClientSide?sourceAutoFormPresentation.envelope():null;if(client!=null)return client.profile().source();
        return entityData.get(TRANSFORM_SOURCE_UNIT_ID);
    }

    public String getTransformAnimationAction() {
        var client=level().isClientSide?sourceAutoFormPresentation.envelope():null;if(client!=null)return client.profile().action();
        return entityData.get(TRANSFORM_ANIMATION_ACTION);
    }

    public int getTransformDurationTicks() {
        var client=level().isClientSide?sourceAutoFormPresentation.envelope():null;if(client!=null)return client.profile().durationTicks20(client.rate());
        return entityData.get(TRANSFORM_DURATION_TICKS);
    }
    public long getTransformSourceStartTick() {var client=level().isClientSide?sourceAutoFormPresentation.envelope():null;return client==null?entityData.get(TRANSFORM_SOURCE_START_TICK):client.sourceStart();}
    public int getTransformSourceUpdates() {return entityData.get(TRANSFORM_SOURCE_UPDATES);}
    public float getTransformSourceInitialRate() {var client=level().isClientSide?sourceAutoFormPresentation.envelope():null;return client==null?entityData.get(TRANSFORM_SOURCE_INITIAL_RATE):client.rate();}

    public int getTransformCommitTick() {
        var client=level().isClientSide?sourceAutoFormPresentation.envelope():null;if(client!=null)return client.profile().commitBeforeAnimation()?0:client.profile().durationTicks20(client.rate());
        return entityData.get(TRANSFORM_COMMIT_TICK);
    }
    public void beforeSourceAutoFormDraw(float partialTick,boolean consecutiveWorldRender){
        if(!level().isClientSide)return;
        if(!isAlive()||isSourceRespawning()||isSourceReactionMovementLocked()
                ||sourceFormVisualCommand!=null&&sourceFormVisualCommand.replacedBy(
                        getCombatActionSequence(),getSourceCombatItemUseSequence(),getSyncedAttackFsmState()!=AttackState.IDLE))sourceAutoFormPresentation.cancel();
        sourceAutoFormPresentation.beforeDraw(tickCount+(double)partialTick,consecutiveWorldRender);
    }
    public dev.capsulearena.combat.SourceFormPresentationCommand getSourceFormPresentationCommand(){
        return dev.capsulearena.combat.SourceFormPresentationCommand.decode(entityData.get(SOURCE_FORM_PRESENTATION_COMMAND));
    }
    public long getActiveSourceFormPresentationSequence(){
        var active=level().isClientSide?sourceAutoFormPresentation.envelope():null;return active==null?0:active.notification();
    }
    public int getSourceFormVisualWeaponSlot(){
        var active=level().isClientSide?sourceAutoFormPresentation.envelope():null;
        return active!=null&&sourceFormVisualCommand!=null&&!sourceFormVisualCommand.automatic()
                &&active.notification()==sourceFormVisualCommand.sequence()?sourceFormVisualCommand.visualSlot():getWeaponSlot();
    }
    public String getSourceAutoFormVisualBody(){var p=level().isClientSide?sourceAutoFormPresentation.envelope():null;return p==null?"":p.body();}
    public dev.capsulearena.combat.SourceAutoFormPresentation.Sample sampleSourceAutoFormDraw(float partialTick,boolean worldRender){
        return !level().isClientSide?null:worldRender?sourceAutoFormPresentation.draw(tickCount+(double)partialTick)
                :sourceAutoFormPresentation.nonWorldSample();
    }
    public dev.capsulearena.combat.SourceAutoFormPresentation.Sample getLastSourceAutoFormDraw(){return sourceAutoFormPresentation.sample();}

    private void clearTransformVisual() {
        entityData.set(TRANSFORM_VISUAL_UNIT_ID, "");
        entityData.set(TRANSFORM_SOURCE_UNIT_ID, "");
        entityData.set(TRANSFORM_TARGET_UNIT_ID, "");
        entityData.set(TRANSFORM_ANIMATION_ACTION, "");
        entityData.set(TRANSFORM_DURATION_TICKS, 0);
        entityData.set(TRANSFORM_SOURCE_START_TICK, 0L);
        entityData.set(TRANSFORM_SOURCE_UPDATES, 0);
        entityData.set(TRANSFORM_SOURCE_INITIAL_RATE, 1.0f);
        entityData.set(TRANSFORM_COMMIT_TICK, 0);
    }

    /** Get the UnitDefinition for this entity's current unit ID. May be null if registry is empty. */
    @Nullable
    public UnitDefinition getUnitDefinition() {
        return UnitRegistry.getUnit(getUnitId());
    }

    @Override
    protected Component getTypeName() {
        UnitDefinition definition = getUnitDefinition();
        String name = definition == null ? null : definition.getName();
        return name == null || name.isBlank() ? super.getTypeName() : Component.literal(name);
    }

    // --- Boost gauge accessors ---

    /** Returns the current boost gauge value from synched data (server-authoritative). */
    public float getBoostGauge() {
        return this.entityData.get(BOOST_GAUGE);
    }

    public int getSourceSp() {
        return level().isClientSide
                ? entityData.get(SOURCE_SP_CURRENT) : sourceSpSystem.getCurrentSp();
    }

    public float getSourceSpFraction() {
        return getSourceSp() / (float) SourceSpSystem.MAX_SP;
    }

    public int getLastSpecialSpBefore() { return entityData.get(LAST_SPECIAL_SP_BEFORE); }
    public int getLastSpecialSpAfter() { return entityData.get(LAST_SPECIAL_SP_AFTER); }
    public int getMapSpClearSequence() { return entityData.get(MAP_SP_CLEAR_SEQUENCE); }
    public int getMapSpClearBefore() { return entityData.get(MAP_SP_CLEAR_BEFORE); }
    public int getMapSpClearAfter() { return entityData.get(MAP_SP_CLEAR_AFTER); }
    public int getSpecialSpConsumeSequence() {
        return entityData.get(SPECIAL_SP_CONSUME_SEQUENCE);
    }

    public int getSourceCombatItemId() { return entityData.get(SOURCE_COMBAT_ITEM_ID); }
    public int getSourceCombatItemRemain() { return entityData.get(SOURCE_COMBAT_ITEM_REMAIN); }
    public float getSourceCombatItemHudFraction() { return entityData.get(SOURCE_COMBAT_ITEM_HUD_FRACTION); }
    public boolean isSourceCombatItemSelected() {
        return entityData.get(SOURCE_COMBAT_ITEM_SELECTED);
    }
    public boolean isSourceCombatItemActionActive() {
        return entityData.get(SOURCE_COMBAT_ITEM_ACTION_TICKS) > 0;
    }
    public int getSourceCombatItemActionTicks() {
        return entityData.get(SOURCE_COMBAT_ITEM_ACTION_TICKS);
    }
    public int getSourceCombatItemUseSequence() {
        return entityData.get(SOURCE_COMBAT_ITEM_USE_SEQUENCE);
    }
    public int getSourceCombatItemApplicationSequence() {return entityData.get(SOURCE_COMBAT_ITEM_APPLICATION_SEQUENCE);}
    public int getSourceCombatItemFactoryAttempts() {return sourceCombatItemFactoryAttempts;}
    public long getSourceCombatItemActionStartTick() {return entityData.get(SOURCE_COMBAT_ITEM_ACTION_START_TICK);}
    public int getSourceCombatItemActionUpdates() {return entityData.get(SOURCE_COMBAT_ITEM_ACTION_UPDATES);}
    public dev.capsulearena.combat.SourceItemActionTimeline.Profile getSourceCombatItemActionProfile() {
        return sourceCombatItemCursor==null?null:sourceCombatItemCursor.profile();
    }
    public int getLastSourceCombatItemTargetId() {
        return entityData.get(LAST_SOURCE_COMBAT_ITEM_TARGET);
    }
    public String getLastSourceCombatItemEffectPath() {
        return entityData.get(LAST_SOURCE_COMBAT_ITEM_EFFECT);
    }
    public int getLastSourceCombatItemWarpSlot() {
        return entityData.get(LAST_SOURCE_COMBAT_ITEM_WARP_SLOT);
    }
    public int getLastSourceCombatItemWarpRandomRaw() {
        return entityData.get(LAST_SOURCE_COMBAT_ITEM_WARP_RANDOM);
    }
    public int getSourceCombatItemStatusId() {
        return entityData.get(SOURCE_COMBAT_ITEM_STATUS_ID);
    }
    public int getSourceCombatItemStatusTicks() {
        return entityData.get(SOURCE_COMBAT_ITEM_STATUS_TICKS);
    }

    public List<Integer> getSourceCombatItemStatusIds() {
        return List.copyOf(activeSourceCombatItemStatusMap().keySet());
    }

    public boolean isSourceBoostZeroStatusActive() {
        return activeSourceCombatItemStatus(
                p -> p.sourceBoostZeroConsumed() || dev.capsulearena.combat.SourceWeaponContactStatus.boostZero(p.itemId())) != null;
    }
    /** Feature2 is input confusion, not a guessed prohibition on firing. */
    public int getSourceCameraFeatureFlags() {
        return activeSourceCombatItemStatus(p -> dev.capsulearena.combat.SourceWeaponContactStatus.feature(p.itemId(), 2)) != null ? 2 : 0;
    }
    public boolean isSourceGuardInputBlocked() { return (getSourceCameraFeatureFlags() & 2) != 0; }
    public boolean isSourceWeaponReloadInhibited() {
        return activeSourceCombatItemStatus(p -> dev.capsulearena.combat.SourceWeaponContactStatus.feature(p.itemId(), 3)) != null;
    }

    public boolean isSourceBoosterUpStatusActive() {
        return activeSourceCombatItemStatus(
                SourceCombatItemRegistry.Profile::sourceBoosterUpConsumed) != null;
    }

    public boolean isSourceCombatItemFlashStatusActive() {
        return activeSourceCombatItemStatus(
                SourceCombatItemRegistry.Profile::sourceFlashConsumed) != null;
    }

    /** Active Feature-8 item state queried by original client 0x00693F00. */
    public boolean isSourceCombatItemAttackMaximizerActive() {
        return activeSourceCombatItemStatus(
                SourceCombatItemRegistry.Profile::sourceUseWeaponContactConsumed) != null;
    }

    private boolean isSourceAttackMaximizerActive() {
        // 693F00 reads the active bank, including a sourced linked effect
        // installed for the owner by 6D0470, independently of the skill slot.
        return isSourceCombatItemAttackMaximizerActive()
                || SourceUnitSkillStats.hasFeature(getSourceEffectiveUnitSkillIds(), 8);
    }

    @Nullable
    private SourceCombatItemRegistry.Profile activeSourceCombatItemStatus() {
        List<SourceCombatItemRegistry.Profile> active =
                activeSourceCombatItemStatuses();
        return active.isEmpty() ? null : active.getLast();
    }

    @Nullable
    private SourceCombatItemRegistry.Profile activeSourceCombatItemStatus(
            java.util.function.Predicate<SourceCombatItemRegistry.Profile> predicate) {
        List<SourceCombatItemRegistry.Profile> active =
                activeSourceCombatItemStatuses();
        for (int index = active.size() - 1; index >= 0; index--) {
            SourceCombatItemRegistry.Profile profile = active.get(index);
            if (predicate.test(profile)) return profile;
        }
        return null;
    }

    private List<SourceCombatItemRegistry.Profile> activeSourceCombatItemStatuses() {
        List<SourceCombatItemRegistry.Profile> profiles = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry
                : activeSourceCombatItemStatusMap().entrySet()) {
            if (entry.getValue() <= 0) continue;
            SourceCombatItemRegistry.Profile profile =
                    sourceCombatStatusProfile(entry.getKey());
            if (profile != null) profiles.add(profile);
        }
        return profiles;
    }

    private LinkedHashMap<Integer, Integer> activeSourceCombatItemStatusMap() {
        if (!level().isClientSide) {
            return new LinkedHashMap<>(sourceCombatItemStatuses);
        }
        return parseSourceCombatItemStatuses(
                entityData.get(SOURCE_COMBAT_ITEM_STATUSES));
    }

    private static LinkedHashMap<Integer, Integer> parseSourceCombatItemStatuses(
            String serialized) {
        LinkedHashMap<Integer, Integer> parsed = new LinkedHashMap<>();
        if (serialized == null || serialized.isBlank()) return parsed;
        for (String token : serialized.split(",")) {
            String[] values = token.split(":", -1);
            if (values.length != 2) continue;
            try {
                int itemId = Integer.parseInt(values[0]);
                int ticks = Integer.parseInt(values[1]);
                SourceCombatItemRegistry.Profile profile =
                        sourceCombatStatusProfile(itemId);
                if (itemId > 0 && ticks > 0 && profile != null
                        && isTimedSourceCombatItemStatus(profile)) {
                    parsed.put(itemId, ticks);
                }
            } catch (NumberFormatException ignored) {
                // Malformed network/NBT status entry fails closed.
            }
        }
        return parsed;
    }

    @Nullable
    private static SourceCombatItemRegistry.Profile sourceCombatStatusProfile(
            int itemId) {
        SourceCombatItemRegistry.Profile profile =
                SourceCombatItemRegistry.get(itemId);
        return profile != null
                ? profile : SourceCombatItemRegistry.getStatusProfile(itemId);
    }

    private void syncSourceCombatItemStatuses() {
        if (level().isClientSide) return;
        String serialized = sourceCombatItemStatuses.entrySet().stream()
                .filter(entry -> entry.getValue() > 0)
                .map(entry -> entry.getKey() + ":" + entry.getValue())
                .collect(java.util.stream.Collectors.joining(","));
        entityData.set(SOURCE_COMBAT_ITEM_STATUSES, serialized);
        Map.Entry<Integer, Integer> latest = null;
        for (Map.Entry<Integer, Integer> entry : sourceCombatItemStatuses.entrySet()) {
            if (entry.getValue() > 0) latest = entry;
        }
        entityData.set(SOURCE_COMBAT_ITEM_STATUS_ID,
                latest != null ? latest.getKey() : 0);
        entityData.set(SOURCE_COMBAT_ITEM_STATUS_TICKS,
                latest != null ? latest.getValue() : 0);
    }

    private boolean addSourceCombatItemStatus(
            SourceCombatItemRegistry.Profile profile) {
        return addSourceCombatItemStatus(profile, null, 0);
    }

    /** 0x6CD800 order: an active ID is not refreshed, the vaccine gate runs,
     * then Feature 33 posts its drag (0x6CDDCC) before the timed record. */
    private boolean addSourceCombatItemStatus(
            SourceCombatItemRegistry.Profile profile, @Nullable UnitEntity attacker, int weaponId) {
        if (level().isClientSide || profile == null
                || profile.durationTicks20() <= 0
                || !isTimedSourceCombatItemStatus(profile)
                || sourceCombatItemStatuses.containsKey(profile.itemId())) {
            return false;
        }
        if (dev.capsulearena.combat.SourceWeaponContactStatus.vaccineRemovable(profile.itemId())
                && hasSourceVaccine()) {
            recordVaccineCleanse(1);
            return false;
        }
        if (attacker != null && dev.capsulearena.combat.SourceWeaponContactStatus.pullsTowardAttacker(profile.itemId()))
            requestSourcePullToward(attacker, weaponId);
        if (attacker != null && Boolean.getBoolean("capsulearena.tests.enabled"))
            CapsuleArena.LOGGER.info("[Arena pull] status unit={} tick={} status={} pending={} current={}", getId(), tickCount,
                    profile.itemId(), movementFSM == null ? null : movementFSM.getPendingSourceState(),
                    movementFSM == null ? null : movementFSM.getCurrentState());
        sourceCombatItemStatuses.put(profile.itemId(), profile.durationTicks20());
        applySourceItemScaleEvent(profile, true);
        syncSourceCombatItemStatuses();
        return true;
    }

    /** The drag toward the attacker: step 30 (15 for a collision sphere of radius 54 or more,
     * with a fixed 50 units), stopping 50 units short of the attacker. The sphere radius is the
     * unit extent times its model scale. Only turrets are exempt in the original, and no
     * Minecraft unit is a turret. */
    private void requestSourcePullToward(UnitEntity attacker, int weaponId) {
        var command = sourcePullCommand(attacker, weaponId);
        if (command != null) movementFSM.requestSourcePull(command);
    }

    private @Nullable dev.capsulearena.combat.SourceStatusPull.Command sourcePullCommand(UnitEntity attacker, int weaponId) {
        if (movementFSM == null) return null;
        var definition = getUnitDefinition();
        var profile = definition == null ? null : definition.getSourceMovementProfile();
        double radiusRaw = profile == null ? 0.0 : profile.unitExtentRaw31E() * getSourceModelBaseScaleRaw();
        return dev.capsulearena.combat.SourceStatusPull.compute(attacker.position(), position(), radiusRaw, attacker.getId(), weaponId);
    }

    /** Feature 33 drag presentation for clients: attacker id, or -1 when no drag runs. */
    public int getSourcePullAttackerId() { return entityData.get(SOURCE_PULL_ATTACKER_ID); }
    public int getSourcePullWeaponId() { return entityData.get(SOURCE_PULL_WEAPON_ID); }
    /** The dragged pilot's client runs the drag from the synced command, as the victim's
     * client runs SuperBoost from message 0x1E; other clients only see the result. */
    /** Every client receives the contact and computes the drag from the two units' positions
     * in the original; the dragged pilot's client also runs it, other clients present it. */
    private void startClientSourcePull() {
        int attackerId = entityData.get(SOURCE_PULL_ATTACKER_ID);
        if (attackerId < 0 || !(level().getEntity(attackerId) instanceof UnitEntity attacker)) return;
        var command = sourcePullCommand(attacker, entityData.get(SOURCE_PULL_WEAPON_ID));
        if (command == null) return;
        clientPullAttackerId = attackerId;
        clientPullWeaponId = command.weaponId();
        clientPullTicks = (int) Math.ceil((Math.ceil(command.count()) + 1.0)
                / dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK);
        if (movementFSM != null && isVehicle() && isControlledByLocalInstance()) movementFSM.requestSourcePull(command);
    }

    /** Client: a drag this client presents, from its command until its updates have run. */
    public boolean isClientPullPresented() { return clientPullTicks > 0; }
    public int getClientPullAttackerId() { return clientPullAttackerId; }
    public int getClientPullWeaponId() { return clientPullWeaponId; }


    /** CItem UseTarget0 recipient. The caller owns the contact/terminal clock;
     * this does not fire at selection, admission, or projectile construction. */
    boolean applySourceProjectileOwnerStealthStatus(int weaponId,int statusId) {
        if (weaponId <= 0 || weaponId >= 48000 && weaponId <= 48999) return false;
        var profile=SourceCombatItemRegistry.getStatusProfile(statusId);
        if (profile==null || !profile.sourceProjectileOwnerStealthConsumed()
                || !addSourceCombatItemStatus(profile)) return false;
        applySourceMovementAndBoostStats(getUnitDefinition());
        return true;
    }

    /** A literal source Ranged point, after the action has reached its
     * message or compatibility release. Owner status creates no hit lane. */
    private boolean routeSourceRangedReleaseOwnerStatus(WeaponSlot weapon, boolean primaryRelease) {
        var source = weapon.getSourceProfile();
        if (source.rangeRaw() != 0 || source.specialFeatureId() <= 0) return false;
        var status = SourceCombatItemRegistry.getStatusProfile(source.specialFeatureId());
        if (status == null || !status.sourceRangedReleaseOwnerStatusConsumed()) return false;
        if (primaryRelease && addSourceCombatItemStatus(status))
            applySourceMovementAndBoostStats(getUnitDefinition());
        return true;
    }

    private void sendContactStatusEffects(int status) {
        if (dev.capsulearena.combat.SourceContactStatusEffects.find(status) == null) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntityAndSelf(this,
                new dev.capsulearena.network.ContactStatusEffectPayload(
                        getId(), getUUID(), getUnitId(), status, level().getGameTime()));
    }

    boolean applySourceProjectileTerminalOwnerStatus(int weaponId) {
        // Retained owned banks also resolve a missile after the creator's R.
        var slot=findWeaponSlotBySourceId(weaponId);
        return slot!=null && applySourceProjectileOwnerStealthStatus(weaponId,
                slot.getSourceProfile().specialFeatureId());
    }

    private static boolean isTimedSourceCombatItemStatus(
            SourceCombatItemRegistry.Profile profile) {
        return profile.sourceBoostZeroConsumed()
                || dev.capsulearena.combat.SourceWeaponContactStatus.supported(profile.itemId())
                || profile.sourceBoosterUpConsumed()
                || profile.sourceUseWeaponContactConsumed()
                || profile.sourceLeaderJammingConsumed()
                || profile.sourceCurrentPairStatusVfxOnlyConsumed()
                || profile.sourceScalarStatusConsumed()
                || profile.sourceWeaponSpecialFeatureConsumed()
                || profile.sourceRangedReleaseOwnerStatusConsumed()
                || profile.sourceActiveStealthConsumed()
                || profile.sourceFlashConsumed();
    }

    /** Item grid Scale is 2EEC, not CModel orientation or C8C.
     * The current C8C baseline is one; do not fabricate an independent
     * body multiplier from the item row. Constructor/OBS/R own model scale. */
    public float getSourceCombatItemModelScale() { return 1.0f; }

    private void applySourceItemScaleEvent(SourceCombatItemRegistry.Profile profile, boolean admitted) {
        if (profile.scaleRaw() != SourceSpeedMultiplierRuntime.DEFAULT) {
            setSourceSpeedMultiplier(SourceSpeedMultiplierRuntime.itemEvent(
                    getSourceSpeedMultiplier(), profile.scaleRaw(), admitted));
        }
    }

    /** Explicit player/loadout carrier; a normal source spawn has no equipped item. */
    public boolean setSourceCombatItem(int itemId, int remain) {
        if (level().isClientSide || isSourceCombatItemActionActive() || remain < 0
                || (itemId != 0 && SourceCombatItemRegistry.get(itemId) == null)) return false;
        int resolvedId = remain == 0 ? 0 : itemId;
        entityData.set(SOURCE_COMBAT_ITEM_ID, resolvedId);
        entityData.set(SOURCE_COMBAT_ITEM_REMAIN, resolvedId == 0 ? 0 : remain);
        if (resolvedId == 0) entityData.set(SOURCE_COMBAT_ITEM_SELECTED, false);
        // 0x692FD0: equipping an item with a use weapon resets its slot clock.
        if (sourceItemUseWeapon(resolvedId) != null) sourceItemSlot.equip();
        publishCombatItemHudFraction();
        return true;
    }
    @Nullable
    private static SourceCombatItemRegistry.UseWeaponProfile sourceItemUseWeapon(int itemId) {
        var profile = itemId == 0 ? null : SourceCombatItemRegistry.get(itemId);
        return profile == null || profile.useWeaponId() <= 0 ? null
                : SourceCombatItemRegistry.getUseWeapon(profile.useWeaponId());
    }
    /** 6B6570's item block, three source updates per tick (not called while Move is in Transform). */
    /** One source update of the item slot's recharge (0x6B6570). */
    private void advanceSourceItemSlotClock() {
        var weapon = sourceItemUseWeapon(getSourceCombatItemId());
        if (weapon == null) return;
        sourceItemSlot.update(weapon.reloadTimeRaw());
        publishCombatItemHudFraction();
    }

    private void publishCombatItemHudFraction() {
        var weapon = sourceItemUseWeapon(getSourceCombatItemId());
        int threshold = weapon == null ? 0 : (short) weapon.reloadTimeRaw();
        float progress = weapon == null || getSourceCombatItemRemain() <= 0 ? 0f
                : sourceItemSlot.charge() >= 1 || threshold <= 0 ? 1f
                : Math.clamp((int) sourceItemSlot.recharge() / (float) threshold, 0f, 1f);
        entityData.set(SOURCE_COMBAT_ITEM_HUD_FRACTION, progress);
    }
    public dev.capsulearena.combat.SourceItemSlotClock getSourceItemSlotClock() { return sourceItemSlot; }

    /** Whether a standing or jump clip that the ordinary range path can select for this slot
     * (SourceRangedAnimationAction: attack style 1, range type 2/3/5) carries stop-delay
     * controls, which only the retained range clock can run. A model whose action catalog
     * cannot load has no retained clock either. */
    private static boolean needsRetainedRangeClock(UnitDefinition definition, SourceWeaponBank bank) {
        for (int slot = 0; slot < 3; slot++) {
            var weapon = bank.slot(slot);
            if (weapon == null || weapon.getSpecialAttackFamily() != SpecialAttackFamily.NONE) continue;
            var controls = weapon.getSourceActionControl("range_fire");
            if ((weapon.weaponType.isRanged() && controls != null && controls.hasStopDelays())
                    || ordinaryRangeClipHasStopDelays(definition, slot)) return true;
        }
        return false;
    }

    private static boolean ordinaryRangeClipHasStopDelays(UnitDefinition definition, int slotIndex) {
        var weapon = definition.getCombatWeapon(slotIndex);
        if (weapon == null || weapon.getSourceProfile() == null) return false;
        var source = weapon.getSourceProfile();
        int rangeType = source.rangeTypeRaw();
        if (source.attackStyleRaw() != 1 || (rangeType != 2 && rangeType != 3 && rangeType != 5)) return false;
        var clips = new ArrayList<String>();
        if (!weapon.getSourceAttackActionNames().isEmpty()) clips.add(weapon.getSourceAttackActionNames().get(0));
        clips.add(source.meleeTrackingStartAction());
        dev.capsulearena.combat.SourceModelActionCatalog catalog;
        try {
            catalog = dev.capsulearena.combat.SourceModelActionCatalog.packagedUnitModel(definition.getModelId());
        } catch (IllegalStateException | IllegalArgumentException unavailable) {
            return false;
        }
        for (String clip : clips) {
            var binding = clip == null || clip.isBlank() ? null : catalog.action(clip);
            if (binding != null && binding.hasStopDelays()) return true;
        }
        return false;
    }

    /** Unit {@code +0xCF4} (range type 2) or {@code +0xCF6} (type 3): the admitted custom options
     * 3663026 / 3663027 in their source order, as 0x4116A0 sums and clamps them. */
    private short sourceRangedCooldownReduction(int rangeTypeRaw) {
        int optionId = rangeTypeRaw == 2 ? dev.capsulearena.combat.SourceRangedCooldown.TYPE2_REDUCTION_OPTION
                : rangeTypeRaw == 3 ? dev.capsulearena.combat.SourceRangedCooldown.TYPE3_REDUCTION_OPTION : 0;
        if (optionId == 0 || sourceCustomGaugeInputs == null) return 0;
        var definition = SourceCustomGaugeRegistry.definition(optionId);
        if (definition == null) return 0;
        var options = new ArrayList<dev.capsulearena.combat.SourceRangedCooldown.Option>();
        for (var option : sourceCustomGaugeInputs.admitted()) {
            if (option.optionId() == optionId)
                options.add(new dev.capsulearena.combat.SourceRangedCooldown.Option(optionId, option.rawValue(),
                        definition.minimumRaw(), definition.maximumRaw()));
        }
        return dev.capsulearena.combat.SourceRangedCooldown.reduction(options, optionId);
    }
    /** The local player's refusal sound: only the client controlling this unit hears it. */
    private void sendAttackRefusal(boolean empty, boolean freshSample) {
        if (level().isClientSide || !(getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer pilot)) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(pilot,
                new dev.capsulearena.network.AttackRefusalSoundPayload(getId(), empty, freshSample));
    }

    /** Source action 8 shortcut or selected-slot-4 primary press. */
    public boolean tryUseSourceCombatItem() {
        if (sourceDeathMatchController instanceof dev.capsulearena.battle.SourceLeaderMatchController)
            return tryUseSourceCombatItem(SourceCombatItemMode.LEADER_MATCH);
        return tryUseSourceCombatItem(SourceCombatItemMode.NORMAL);
    }

    /** Mode-explicit entry used by source mission/death/grid fixtures. */
    public boolean tryUseSourceCombatItem(SourceCombatItemMode mode) {
        if (sourceDeathMatchController instanceof dev.capsulearena.battle.SourceLeaderMatchController
                && (mode != SourceCombatItemMode.LEADER_MATCH || !isSourceMatchCombatActive() || !isAlive())) return false;
        if (level().isClientSide || isSourceRespawning()
                || isSourceCombatItemActionActive() || attackFSM == null
                || attackFSM.getCurrentState() != AttackState.IDLE) return false;
        SourceCombatItemRegistry.Profile profile =
                SourceCombatItemRegistry.get(getSourceCombatItemId());
        // 0x6BA6D0 handles a self-use item (+0x6E 0) at the press and refuses it
        // while the slot's cooldown (+0x894) runs.
        boolean pressPath = profile != null && profile.useTargetRaw() == 0;
        if (profile == null || getSourceCombatItemRemain() <= 0 || (pressPath && !sourceItemSlot.ready())
                || !profile.allowedIn(mode) || !profile.runtimeConsumed()) {
            return false;
        }
        // Any other item is selected as slot 4 (0x6B9600: +0x954 = the item
        // slot +0x88C, +0x248 = its use weapon) and attacks through the type
        // routine's admission: for a ranged type (+0x6A 2..7) vtable +0xAC
        // (0x6903B0) refuses unless the slot's charge is at least 1 and its
        // cooldown below 1; a type-1 use weapon's +0xB0 (0x6904F0) exempts
        // slot 4.
        if (!pressPath) {
            if (isSourceKnockdownAttackBlocked()) return false;
            var useWeapon = sourceItemUseWeapon(profile.itemId());
            if (useWeapon != null && useWeapon.rangeTypeRaw() >= 2 && useWeapon.rangeTypeRaw() <= 7
                    && (sourceItemSlot.charge() < 1 || !sourceItemSlot.ready())) {
                // The same admission's refusal sound, with the item slot's charge as its ammo.
                boolean magazine = true;
                boolean cooling = !sourceItemSlot.ready();
                boolean itemSlot = true;
                var refusal = dev.capsulearena.combat.SourceAttackRefusal.decide(useWeapon.attackStyleRaw(),
                        useWeapon.rangeTypeRaw(), magazine, sourceItemSlot.charge(), cooling, itemSlot);
                if (refusal != dev.capsulearena.combat.SourceAttackRefusal.Kind.NONE)
                    sendAttackRefusal(refusal == dev.capsulearena.combat.SourceAttackRefusal.Kind.EMPTY,
                            dev.capsulearena.combat.SourceAttackRefusal.freshSample(useWeapon.hitTypeRaw()));
                return false;
            }
        }
        LivingEntity target = sourceCombatItemTarget(profile);
        if (target == null && profile.sourceUseWeaponContactConsumed()) {
            // 0x006B1CF0 sends a valid item request even when its collision
            // record count is zero. Feature-8 area use therefore consumes on
            // a miss; the owner remains the presentation/effect anchor.
            target = this;
        }
        if (target == null) return false;
        UnitDefinition definition = getUnitDefinition();
        if (definition == null || !definition.getMovementRuntime()
                .containsKey("itemUse.claimStatus")) return false;
        var itemClock=dev.capsulearena.combat.SourceItemActionTimeline.get(definition);
        if(itemClock==null)return false; // Unknown identity cannot borrow a14/20 candidate or another body.
        sourceCombatItemCursor=new dev.capsulearena.combat.SourceItemActionTimeline.Cursor(itemClock);
        sourceJumpAction.loseStartMembershipProvenance("successful-item-admission");
        sourceCombatItemActionForm=getUnitId();sourceCombatItemActionId=profile.itemId();
        sourceCombatItemFactoryAttempts=0;entityData.set(SOURCE_COMBAT_ITEM_ACTION_START_TICK,level().getGameTime());
        entityData.set(SOURCE_COMBAT_ITEM_ACTION_UPDATES,0);
        // 6B41A0 does not decrement slot4 at admission. Its factory owns
        // item+88C alongside the actual request; no-message/hurt consumes none.
        // A self-use item's press (0x6BA6D0) spends the charge and starts the
        // cooldown itself; its later factory messages do not spend it again.
        var pressWeapon = pressPath ? sourceItemUseWeapon(profile.itemId()) : null;
        if (pressWeapon != null) sourceItemSlot.consume(pressWeapon.bulletRemain(), pressWeapon.cooldownRaw());
        if (!pressPath) requestSourceItemThrowStop(sourceItemUseWeapon(profile.itemId()));
        entityData.set(SOURCE_COMBAT_ITEM_ACTION_TICKS, itemClock.durationTicks20());
        entityData.set(SOURCE_COMBAT_ITEM_USE_SEQUENCE,
                getSourceCombatItemUseSequence() + 1);
        entityData.set(LAST_SOURCE_COMBAT_ITEM_TARGET, target.getId());
        entityData.set(LAST_SOURCE_COMBAT_ITEM_EFFECT, "");
        entityData.set(LAST_SOURCE_COMBAT_ITEM_WARP_SLOT, -1);
        entityData.set(LAST_SOURCE_COMBAT_ITEM_WARP_RANDOM, -1);
        return true;
    }

    @Nullable
    private LivingEntity sourceCombatItemTarget(SourceCombatItemRegistry.Profile profile) {
        if (profile.useTargetRaw() == 0 || profile.useTargetRaw() == 2) return this;
        LivingEntity target = resolveLockedTarget(SPECIAL_TARGET_ACQUIRE_RANGE);
        if (target == null) target = acquireSpecialTarget(SPECIAL_TARGET_ACQUIRE_RANGE);
        if (target == null) return null;
        if (profile.useTargetRaw() == 3 && target.isAlliedTo(this)) return null;
        if (profile.useTargetRaw() == 1 && !target.isAlliedTo(this)) return null;
        return target;
    }

    private int sourceMovementRuntimeInt(String key, int fallback) {
        UnitDefinition definition = getUnitDefinition();
        if (definition == null) return fallback;
        try {
            return Integer.parseInt(definition.getMovementRuntime()
                    .getOrDefault(key, Integer.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private void tickSourceCombatItemAction() {
        tickSourceCombatItemAction(false);
    }

    /** Ammo resets ({@link UnitDefinition.AmmoReset}) used this sortie; synchronised for the persona HUD. */
    public int getSourceAmmoResetsUsed() { return entityData.get(SOURCE_AMMO_RESETS_USED); }

    /** The unit's ammo reset: idle (the combat item action's admission) with every ammo weapon of slots 0-2 empty, its
     * reload supply refills them as the item's release does, until the sortie's count is used. */
    private void tickSourceAmmoReset() {
        UnitDefinition definition = getUnitDefinition();
        UnitDefinition.AmmoReset reset = definition == null ? null : definition.getAmmoReset();
        if (reset == null || attackFSM == null || !isAlive() || getSourceAmmoResetsUsed() >= reset.perSortie()
                || attackFSM.getCurrentState() != AttackState.IDLE) return;
        boolean any = false;
        for (int slot = 0; slot < 3; slot++) {
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            if (weapon == null || weapon.getAmmoMax() <= 0) continue;
            if (weapon.getAmmoCurrent() > 0) return;
            any = true;
        }
        if (!any) return;
        for (int slot = SourceCombatItemRegistry.firstReloadSupplySlot(reset.featureRaw());
             slot <= SourceCombatItemRegistry.lastReloadSupplySlot(reset.featureRaw()); slot++) {
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            if (weapon != null) weapon.refillFromSourceCombatItem();
        }
        entityData.set(SOURCE_AMMO_RESETS_USED, getSourceAmmoResetsUsed() + 1);
    }

    /** Programmatic GameTest entry for the same reset check serverTick runs. */
    public void tickSourceAmmoResetForGameTest() {
        tickSourceAmmoReset();
    }

    private void tickSourceCombatItemAction(boolean explicitFixtureUpdate) {
        if(!isSourceCombatItemActionActive()||sourceCombatItemCursor==null)return;
        if(!isAlive()||!getUnitId().equals(sourceCombatItemActionForm)||getSourceCombatItemId()!=sourceCombatItemActionId
                ||attackFSM==null||attackFSM.getCurrentState()!=AttackState.IDLE) {
            sourceCombatItemCursor.cancel();entityData.set(SOURCE_COMBAT_ITEM_ACTION_TICKS,0);
            entityData.set(SOURCE_COMBAT_ITEM_ACTION_UPDATES,0);
            releaseSourceItemThrowStop();
            return;
        }
        // A received press/ChangeAni is frame-zero admission, not already the
        // first model update. Keep the world clock and source cursor aligned.
        if(!explicitFixtureUpdate&&sourceCombatItemCursor.elapsedTicks()==0
                &&level().getGameTime()<=getSourceCombatItemActionStartTick())return;
        for(var message:sourceCombatItemCursor.advance()) {
            sourceCombatItemFactoryAttempts++;
            // The MC authoritative item-inventory admission rejects an already
            // exhausted request, rather than granting its SP/damage twice.
            if(getSourceCombatItemRemain()<=0)continue;
            entityData.set(SOURCE_COMBAT_ITEM_REMAIN,getSourceCombatItemRemain()-1);
            // Other items' factories spend the slot's charge and start its cooldown
            // (0x644F6C, 0x6A3BE1); a self-use item spent it at the press.
            var itemProfile=SourceCombatItemRegistry.get(getSourceCombatItemId());
            var useWeapon=sourceItemUseWeapon(getSourceCombatItemId());
            if(useWeapon!=null&&itemProfile!=null&&itemProfile.useTargetRaw()!=0)
                sourceItemSlot.consume(useWeapon.bulletRemain(),useWeapon.cooldownRaw());
            entityData.set(SOURCE_COMBAT_ITEM_APPLICATION_SEQUENCE,getSourceCombatItemApplicationSequence()+1);
            applySourceCombatItemAtRelease();
        }
        entityData.set(SOURCE_COMBAT_ITEM_ACTION_TICKS,sourceCombatItemCursor.remainingTicks());
        entityData.set(SOURCE_COMBAT_ITEM_ACTION_UPDATES,sourceCombatItemCursor.elapsedTicks()*3);
        if(!isSourceCombatItemActionActive())releaseSourceItemThrowStop();
    }

    /** Programmatic GameTest entry for the same release-tick path used by serverTick. */
    public void tickSourceCombatItemActionForGameTest() {
        tickSourceCombatItemAction(true);
    }

    private void applySourceCombatItemAtRelease() {
        SourceCombatItemRegistry.Profile profile =
                SourceCombatItemRegistry.get(getSourceCombatItemId());
        LivingEntity target = resolveLivingEntity(getLastSourceCombatItemTargetId());
        if (profile == null || target == null || !profile.runtimeConsumed()) return;
        if (profile.sourceHpRecoveryConsumed()) {
            applySourceCombatItemHealthRecovery(profile, target);
        }
        if (profile.sourceSpDeltaConsumed()
                && target instanceof UnitEntity targetMachine) {
            targetMachine.sourceSpSystem.addUnitSp(profile.spDeltaRaw());
            targetMachine.syncSourceSp();
        }
        if (profile.sourceReloadSupplyConsumed() && target == this) {
            int first = SourceCombatItemRegistry.firstReloadSupplySlot(profile.featureRaw());
            int last = SourceCombatItemRegistry.lastReloadSupplySlot(profile.featureRaw());
            for (int slot = first; slot <= last; slot++) {
                WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
                if (weapon != null) weapon.refillFromSourceCombatItem();
            }
        }
        if (profile.sourceBoostZeroConsumed()
                && target instanceof UnitEntity targetMachine) {
            if (targetMachine.addSourceCombatItemStatus(profile)) {
                targetMachine.boostSystem.setBoostGauge(0.0f);
                targetMachine.setBoostGauge(0.0f);
            }
        }
        // The server routes Feature-8 contact packets before the client adds
        // the new active-item aggregate. In particular, diagnostic item 51043
        // must not defend against its own just-arrived weapon packet.
        if (profile.sourceUseWeaponContactConsumed()) {
            applySourceCombatItemWeaponContacts(profile);
        }
        if (profile.sourceScalarStatusConsumed()
                && target instanceof UnitEntity targetMachine) {
            if (targetMachine.addSourceCombatItemStatus(profile)) {
                targetMachine.applySourceMovementAndBoostStats(
                        targetMachine.getUnitDefinition());
            }
        }
        if (profile.sourceBoosterUpConsumed()
                && target instanceof UnitEntity targetMachine) {
            if (targetMachine.addSourceCombatItemStatus(profile)) {
                targetMachine.applySourceMovementAndBoostStats(
                        targetMachine.getUnitDefinition());
            }
        }
        if (profile.sourceForceWarpConsumed()) {
            applySourceCombatItemWarp(target);
        }
        if (profile.sourceLeaderRoleSwapConsumed()) {
            applySourceLeaderRoleSwap();
        }
        if (profile.sourceLeaderJammingConsumed() && isSourceLeader()
                && target instanceof UnitEntity targetMachine) {
            targetMachine.addSourceCombatItemStatus(profile);
        }
        if (profile.sourceServerItemProjectileAdapter()) {
            spawnSourceCombatItemProjectile(profile, target);
        }
        if (profile.sourceCurrentPairStatusVfxOnlyConsumed()
                && target instanceof UnitEntity targetMachine) {
            targetMachine.addSourceCombatItemStatus(profile);
        }
        if (profile.sourceActiveStealthConsumed()
                && target instanceof UnitEntity targetMachine) {
            targetMachine.addSourceCombatItemStatus(profile);
        }
        if (profile.sourceFlashConsumed()
                && target instanceof UnitEntity targetMachine) {
            targetMachine.addSourceCombatItemStatus(profile);
        }
        String effect = !profile.appliedEffectPath().isBlank()
                ? profile.appliedEffectPath() : profile.activationEffectPath();
        entityData.set(LAST_SOURCE_COMBAT_ITEM_EFFECT, effect);
        playSourceCombatItemSound(profile);
    }

    private void applySourceLeaderRoleSwap() {
        if (sourceDeathMatchController instanceof dev.capsulearena.battle.SourceLeaderMatchController leader) {
            leader.tryTakeMark(this);
            return;
        }
        if (isSourceLeader()) return;
        if (level() instanceof ServerLevel serverLevel) {
            for (Entity entity : serverLevel.getAllEntities()) {
                if (entity instanceof UnitEntity other && other != this
                        && isAlliedTo(other)) {
                    other.setSourceLeader(false);
                }
            }
        }
        SourceCombatItemHealthRuntime.Recovery recovery =
                SourceCombatItemHealthRuntime.resolve(getMaxHealth(), 50);
        heal(recovery.minecraftRecovery());
        setSourceLeader(true);
    }

    public boolean isSourceLeaderRole() {
        return isSourceLeader();
    }

    private void spawnSourceCombatItemProjectile(
            SourceCombatItemRegistry.Profile profile, LivingEntity target) {
        if (level().isClientSide || !isValidCombatTarget(target)) return;
        SourceCombatItemRegistry.UseWeaponProfile weapon =
                SourceCombatItemRegistry.getUseWeapon(profile.useWeaponId());
        if (weapon == null || weapon.rangeTypeRaw() != 2
                || weapon.speedRateRaw() <= 0) return;
        SourceAttackRandom.Roll attackRoll = SourceCrtRandomStreams.next(
                sourceCrtSessionId(),
                SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
        SourceCombatItemWeaponRuntime.PacketDamage packet =
                SourceCombatItemWeaponRuntime.resolvePacketDamage(
                        weapon, attackRoll.rawValue(),
                        isSourceAttackMaximizerActive());
        recordAttackPacketTelemetry(packet);
        Vec3 start = sourceMuzzleOrigin(null);
        Vec3 direction = target.getBoundingBox().getCenter().subtract(start);
        ArenaProjectileEntity projectile = ModEntities.PROJECTILE.get().create(level());
        if (projectile == null) return;
        projectile.configureCombatItemProjectile(
                this, profile, weapon, start, direction, target.getId(),
                packet.minecraftPacketDamage());
        level().addFreshEntity(projectile);
    }

    private void applySourceCombatItemHealthRecovery(
            SourceCombatItemRegistry.Profile profile, LivingEntity selectedTarget) {
        List<LivingEntity> targets = new ArrayList<>();
        if (profile.useTargetRaw() == 2 && level() instanceof ServerLevel serverLevel) {
            // BattleServer iterates the owning room's participant array, where
            // the item owner is itself a participant. Minecraft has one shared
            // ServerLevel rather than isolated battle rooms, so entity-id order
            // must never let unrelated distant GameTest/world mechs evict the
            // owner from the source twelve-participant ceiling.
            if (isAlive()) targets.add(this);
            List<UnitEntity> otherParticipants = new ArrayList<>();
            for (Entity entity : serverLevel.getAllEntities()) {
                if (entity instanceof UnitEntity machine && machine != this
                        && machine.isAlive()) {
                    otherParticipants.add(machine);
                }
            }
            otherParticipants.sort(Comparator
                    .comparingDouble((UnitEntity machine) ->
                            machine.distanceToSqr(this))
                    .thenComparingInt(Entity::getId));
            int remaining = Math.max(0,
                    SourceCombatItemHealthRuntime.MAX_SERVER_PARTICIPANTS
                            - targets.size());
            for (int index = 0; index < Math.min(
                    remaining, otherParticipants.size()); index++) {
                targets.add(otherParticipants.get(index));
            }
        } else if (selectedTarget != this || profile.useTargetRaw() == 0) {
            targets.add(selectedTarget);
        }
        for (LivingEntity target : targets) {
            SourceCombatItemHealthRuntime.Recovery recovery =
                    SourceCombatItemHealthRuntime.resolve(
                            target.getMaxHealth(), profile.hpRecoveryRaw());
            target.heal(recovery.minecraftRecovery());
        }
    }

    private void applySourceCombatItemWeaponContacts(
            SourceCombatItemRegistry.Profile profile) {
        if (level().isClientSide) return;
        SourceCombatItemRegistry.UseWeaponProfile weapon =
                SourceCombatItemRegistry.getUseWeapon(profile.useWeaponId());
        if (weapon == null) return;
        double radius = SourceCombatItemWeaponRuntime.rangeBlocks(weapon);
        Vec3 origin = getSourceCombatOrigin();
        List<LivingEntity> targets = level().getEntitiesOfClass(
                LivingEntity.class, new AABB(origin, origin).inflate(radius),
                candidate -> isValidCombatTarget(candidate)
                        && !candidate.isAlliedTo(this)
                        && origin.distanceTo(candidate.getBoundingBox().getCenter())
                        <= radius + candidate.getBbWidth() * 0.5);
        targets.sort(Comparator.comparingInt(Entity::getId));
        if (targets.size() > 12) targets = targets.subList(0, 12);
        for (LivingEntity target : targets) {
            SourceAttackRandom.Roll attackRoll = SourceCrtRandomStreams.next(
                    sourceCrtSessionId(),
                    SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
            SourceCombatItemWeaponRuntime.PacketDamage packet =
                    SourceCombatItemWeaponRuntime.resolvePacketDamage(
                            weapon, attackRoll.rawValue(),
                            isSourceAttackMaximizerActive());
            recordAttackPacketTelemetry(packet);

            int defense = 0;
            float typeMultiplier = 1.0f;
            if (target instanceof UnitEntity targetMachine) {
                defense = targetMachine.getUnitDefense();
                typeMultiplier = getSourceDamageAffinity(targetMachine);
            }
            float finalDamage = dev.capsulearena.combat.ArenaDamageFormula.compute(
                    packet.minecraftPacketDamage(), getUnitAttack(), defense,
                    typeMultiplier);
            SourceHitReactionProfile reaction =
                    SourceCombatItemWeaponRuntime.freshTargetReaction(
                            weapon, profile.impactEffectPath());
            boolean admitted = applyCombatHit(target, finalDamage, knockbackDirectionTo(target),
                    Math.clamp(weapon.pushDistanceRaw() * 0.001f, 0.0f, 1.5f),
                    reaction, true, weapon);
            if (admitted && target.isAlive() && target instanceof UnitEntity targetMachine) {
                if (targetMachine.addSourceCombatItemStatus(profile)
                        && profile.sourceScalarStatusConsumed()) {
                    targetMachine.applySourceMovementAndBoostStats(
                            targetMachine.getUnitDefinition());
                }
            }
        }
    }

    private void applySourceCombatItemWarp(LivingEntity target) {
        if (level().isClientSide || target == null) return;
        if (target instanceof UnitEntity recipient && recipient.sourceDeathMatchController != null) {
            var match = recipient.sourceDeathMatchController;
            var placement = match.mapStartsFor(recipient);
            if (placement != null) {
                var raw = SourceCombatItemWarpRuntime.nextSlot(sourceCrtSessionId(),
                        match.session().roomModeRaw(), recipient.getSourceMatchTeamRaw());
                var destination = placement.destination(raw.sourceSlot());
                var pos = destination.position();
                var box = target.getBoundingBox().move(pos.subtract(target.position()));
                if (!level().hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ),
                        BlockPos.containing(box.maxX, box.maxY, box.maxZ))
                        || !level().getWorldBorder().isWithinBounds(box) || !level().noCollision(target, box)) return;
                var pilot = recipient.getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer rider ? rider : null;
                var payload = new dev.capsulearena.network.MapWarpPosePayload(recipient.getId(), recipient.getUUID(),
                        pos, destination.yaw(), destination.pitch());
                recipient.snapSourceMapWarpPose(pos, destination.yaw(), destination.pitch());
                if (pilot != null) {
                    pilot.setYRot(destination.yaw());
                    pilot.setXRot(destination.pitch());
                    if (net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(pilot.connection, payload.type().id()))
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(pilot, payload);
                }
                recordSourceCombatItemWarp(raw, raw.sourceSlot(), pos);
                return;
            }
        }
        SourceCombatItemWarpRuntime.Sample sample =
                SourceCombatItemWarpRuntime.nextNormalSlot(sourceCrtSessionId());
        Vec3 origin = target.position();
        for (int attempt = 0;
                attempt < SourceCombatItemWarpRuntime.NORMAL_SLOT_COUNT; attempt++) {
            int slot = (sample.sourceSlot() + attempt)
                    % SourceCombatItemWarpRuntime.NORMAL_SLOT_COUNT;
            SourceCombatItemWarpRuntime.HorizontalOffset offset =
                    SourceCombatItemWarpRuntime.minecraftOffset(slot);
            Vec3 horizontal = origin.add(offset.x(), 0.0, offset.z());
            for (int yOffset : new int[]{0, 1, -1, 2, -2, 3, -3}) {
                Vec3 destination = horizontal.add(0.0, yOffset, 0.0);
                AABB destinationBox = target.getBoundingBox().move(
                        destination.subtract(target.position()));
                if (!level().getWorldBorder().isWithinBounds(destinationBox)
                        || !level().noCollision(target, destinationBox)) continue;
                target.teleportTo(destination.x, destination.y, destination.z);
                target.setDeltaMovement(Vec3.ZERO);
                target.hasImpulse = true;
                if (target instanceof UnitEntity targetMachine
                        && targetMachine.movementFSM != null) {
                    targetMachine.movementFSM.setPosition(destination);
                    targetMachine.movementFSM.setVelocity(Vec3.ZERO);
                }
                recordSourceCombatItemWarp(sample, slot, destination);
                return;
            }
        }
    }

    private void recordSourceCombatItemWarp(SourceCombatItemWarpRuntime.Sample sample, int slot, Vec3 destination) {
        entityData.set(LAST_SOURCE_COMBAT_ITEM_WARP_SLOT, slot);
        entityData.set(LAST_SOURCE_COMBAT_ITEM_WARP_RANDOM, sample.rawRand());
        entityData.set(LAST_SOURCE_COMBAT_ITEM_WARP_X_BITS, Double.doubleToRawLongBits(destination.x));
        entityData.set(LAST_SOURCE_COMBAT_ITEM_WARP_Y_BITS, Double.doubleToRawLongBits(destination.y));
        entityData.set(LAST_SOURCE_COMBAT_ITEM_WARP_Z_BITS, Double.doubleToRawLongBits(destination.z));
        entityData.set(SOURCE_COMBAT_ITEM_WARP_SEQUENCE, entityData.get(SOURCE_COMBAT_ITEM_WARP_SEQUENCE) + 1);
    }

    public void snapSourceMapWarpPose(Vec3 destination, float yaw, float pitch) {
        moveTo(destination.x, destination.y, destination.z, yaw, pitch);
        yBodyRot = yHeadRot = yaw;
        yBodyRotO = yHeadRotO = yaw;
        setOldPosAndRot();
        setDeltaMovement(Vec3.ZERO);
        hasImpulse = true;
        if (movementFSM != null) {
            movementFSM.setPosition(destination);
            movementFSM.setVelocity(Vec3.ZERO);
            movementFSM.setFacingDirection(Vec3.directionFromRotation(0, yaw));
        }
    }

    private void playSourceCombatItemSound(SourceCombatItemRegistry.Profile profile) {
        String soundId = ObsEventProcessor.soundEventIdFromPath(profile.soundPath());
        if (soundId.isBlank()) return;
        var holder = ModSounds.SOURCE_SOUNDS.get(soundId);
        if (holder == null) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntityAndSelf(this,
                new dev.capsulearena.network.CombatItemActivationSoundPayload(getId(), getUUID(), profile.itemId(),
                        getSourceCombatItemApplicationSequence(), level().getGameTime(), position()));
        entityData.set(LAST_WEAPON_SOUND_ID, soundId);
        entityData.set(WEAPON_SOUND_SEQUENCE,
                entityData.get(WEAPON_SOUND_SEQUENCE) + 1);
    }

    private void tickSourceCombatItemStatus() {
        if (sourceCombatItemStatuses.isEmpty()) return;
        if (isSourceBoostZeroStatusActive()) {
            boostSystem.setBoostGauge(0.0f);
            setBoostGauge(0.0f);
        }
        boolean movementStatsExpired = false;
        var iterator = sourceCombatItemStatuses.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, Integer> entry = iterator.next();
            int remaining = entry.getValue() - 1;
            if (remaining <= 0) {
                SourceCombatItemRegistry.Profile profile =
                        sourceCombatStatusProfile(entry.getKey());
                movementStatsExpired |= profile != null
                        && (profile.sourceScalarStatusConsumed()
                        || profile.sourceBoosterUpConsumed());
                iterator.remove();
                if (profile != null) applySourceItemScaleEvent(profile, false);
            } else {
                entry.setValue(remaining);
            }
        }
        syncSourceCombatItemStatuses();
        if (movementStatsExpired) {
            applySourceMovementAndBoostStats(getUnitDefinition());
        }
    }

    public void tickSourceCombatItemStatusForGameTest() {
        tickSourceCombatItemStatus();
    }

    public boolean setSourceSpForTest(int value) {
        if (level().isClientSide) return false;
        sourceSpSystem.restore(value);
        syncSourceSp();
        return true;
    }

    public int getLastSourceSpActualDamageRaw() {
        return sourceSpSystem.getLastActualHpDamageRaw();
    }
    public int getSourceSpReportedDamageRaw() { return entityData.get(SP_REPORTED_DAMAGE_RAW); }
    public int getSourceSpReportedGainRaw() { return entityData.get(SP_REPORTED_GAIN_RAW); }
    public int getSourceSpReportedPacketSequence() { return entityData.get(SP_REPORTED_PACKET_SEQUENCE); }
    public int getSourceSpReceivedDamageRaw() { return entityData.get(SP_RECEIVED_DAMAGE_RAW); }
    public int getSourceSpReceivedBaseRaw() { return entityData.get(SP_RECEIVED_BASE_RAW); }
    public int getSourceSpReceivedGainRaw() { return entityData.get(SP_RECEIVED_GAIN_RAW); }

    public int getLastSourceSpBaseGainRaw() {
        return sourceSpSystem.getLastBaseGainRaw();
    }

    public int getLastSourceSpAppliedGainRaw() {
        return sourceSpSystem.getLastAppliedGainRaw();
    }

    public int getLastSourceSpMode3BonusRaw() {
        return sourceSpSystem.getLastMode3BonusRaw();
    }

    public int getLastSourceSpMode3AppliedRaw() {
        return sourceSpSystem.getLastMode3AppliedRaw();
    }

    public boolean wasLastSourceSpSkill70011Active() {
        return sourceSpSystem.wasLastSkill70011Active();
    }

    /** Sets the boost gauge synched data, clamping to [0, maxBoost]. Server-side only. */
    public void setBoostGauge(float value) {
        this.entityData.set(BOOST_GAUGE, Math.max(0f, Math.min(boostSystem.getMaxBoost(), value)));
    }

    // --- Movement state accessors ---

    /**
     * Returns the current movement state as a legacy STATE_* int constant.
     * <p>
     * On the <b>client</b> (controlling player only): returns the local
     * physics+FSM prediction from clientTickMovement(). This includes airborne
     * states (HOVER, FLIGHT, JUMP, AIRBORNE, LANDING) for responsive local
     * animation while the server continues publishing the replicated state.
     * <p>
     * On the <b>server</b> or for non-controlling clients: returns the synched data
     * value set by {@link #updateMovementState()}.
     */
    public int getMovementState() {
        // A transform is accepted and completed on the server. The controlling
        // client's ordinary movement predictor never receives that R request
        // as a local FSM entry; its WAIT/RUN must not hide the synchronized
        // transform envelope (and skip its model/ANI entirely).
        if (level().isClientSide && !getTransformAnimationAction().isBlank()) {
            return STATE_TRANSFORM;
        }
        // On client, only the local controlling player should read from
        // clientMovementState, which is the physics+FSM merged result computed
        // in clientTickMovement(). This correctly includes airborne states
        // (HOVER, FLIGHT, JUMP, AIRBORNE, LANDING) that the FSM doesn't model.
        // Remote clients (multiplayer) use synched data from the server.
        if (this.level().isClientSide && this.isControlledByLocalInstance()) {
            return clientMovementState;
        }
        if(level().isClientSide){var display=getOrdinaryJumpDisplaySnapshot();if(display.available())return display.movement();}
        return this.entityData.get(MOVEMENT_STATE);
    }

    /**
     * Jump's air state on flight terrain: on terrain 0x400 with no scene object below, Ground's
     * update 0x6D53F0 queues the air state and nothing there lands it, so Jump stays in it. Its
     * model writers are closed there: 0x6D5BB0 writes neither jump_02 nor jump_04 on 0x400, a
     * second jump (0x6D6490) writes nothing, and no Start or landing runs. Only Move's writers
     * change the model.
     */
    public boolean isSourceFlightTerrainAirState() {
        return SourceTerrainFlags.has(sourceTerrainFlags(), SourceTerrainFlags.FLIGHT)
                && !dev.capsulearena.movement.SourceObjectContact.at(level(), getBoundingBox());
    }

    // Flight Jump has no Start animation epoch. Advance its +0x48 membership in the
    // server Jump phase, independently of the model clock and of Minecraft altitude.
    private boolean sourceFlightJumpAir;

    private boolean sourceFlightJumpSupported(int terrain) {
        return SourceTerrainFlags.has(terrain, SourceTerrainFlags.FLIGHT)
                && isAlive() && isSourceMatchCombatActive() && !isSourceRespawning()
                && !isInLava() && getVehicle() == null
                && !isSourceShipConfigurationAdmitted() && !isSourceShipTriggerAdmitted()
                && !isSourceNativeCarrierAdmitted() && !isSourceReactionMovementLocked()
                && getTransformAnimationAction().isBlank() && !isSourceCombatItemActionActive();
    }

    private void advanceSourceFlightJump() {
        int terrain = sourceTerrainFlags();
        if (!sourceFlightJumpSupported(terrain) || isSourceSelectionMoveStopped()) {
            sourceFlightJumpAir = false;
            return;
        }
        // 0x6D4680/0x6D46E0 preserve the underlying air member only for a damped hold.
        int hold = getSourceAttackJumpHold();
        if (hold != JUMP_HOLD_NONE) {
            sourceFlightJumpAir &= hold == JUMP_HOLD_DAMPED;
            return;
        }
        boolean contact = dev.capsulearena.movement.SourceObjectContact.at(level(), getBoundingBox());
        var keyHeld = isEffectiveNetworkSourceJumpInputHeld();
        sourceFlightJumpAir = sourceFlightJumpAir
                ? !dev.capsulearena.movement.SourceJumpTerrainRules.airStateReturnsToGround(terrain, contact, keyHeld)
                : dev.capsulearena.movement.SourceJumpTerrainRules.groundEntersAirState(terrain, onGround(), contact,
                        sourceDeepWater());
    }

    private int sourceRangedJumpMember(int terrain) {
        if (sourceFlightJumpAir && sourceFlightJumpSupported(terrain)
                && !isSourceSelectionMoveStopped() && getSourceAttackJumpHold() == JUMP_HOLD_NONE)
            return dev.capsulearena.movement.SourceJumpActionRuntime.JUMP;
        return getSourceJumpActionState();
    }

    private dev.capsulearena.client.animation.SourceRangedAnimationDecision.D8cContact sourceRangeInitContact(int terrain) {
        if (!sourceFlightJumpSupported(terrain))
            return dev.capsulearena.client.animation.SourceRangedAnimationDecision.D8cContact.UNKNOWN;
        return dev.capsulearena.movement.SourceObjectContact.at(level(), getBoundingBox())
                ? dev.capsulearena.client.animation.SourceRangedAnimationDecision.D8cContact.CONTACT
                : dev.capsulearena.client.animation.SourceRangedAnimationDecision.D8cContact.NO_CONTACT;
    }

    /** Raw server-published state, bypassing local prediction for E2E assertions. */
    public int getServerSyncedMovementState() { return this.entityData.get(MOVEMENT_STATE); }

    /** Preserve start/loop/end for both the controlling and remote renderer. */
    public MovementState getVisualMovementFsmState() {
        if (level().isClientSide && !getTransformAnimationAction().isBlank()) return MovementState.TRANSFORM;
        if (isSourceReactionMovementLocked()) return MovementState.fromId(entityData.get(MOVEMENT_FSM_STATE));
        // The server owns a Feature 33 drag; the rider's local FSM never enters it.
        if (entityData.get(MOVEMENT_FSM_STATE) == MovementState.SUPER_BOOST.getStateId()) return MovementState.SUPER_BOOST;
        if (level().isClientSide && isControlledByLocalInstance()) return movementFSM.getCurrentState();
        if(level().isClientSide){var display=getOrdinaryJumpDisplaySnapshot();if(display.available())return MovementState.fromId(display.phase());}
        return MovementState.fromId(entityData.get(MOVEMENT_FSM_STATE));
    }

    public int getVisualBoostDirection() {
        if (level().isClientSide && isControlledByLocalInstance()) return movementFSM.getBoostDirection();
        if(level().isClientSide){var display=getOrdinaryJumpDisplaySnapshot();if(display.available())return display.direction();}
        return entityData.get(MOVEMENT_BOOST_DIRECTION);
    }

    public boolean isSourceBoostEndNoNewAnimation(){
        if(getVisualMovementFsmState()!=MovementState.BOOST_END)return false;
        if(level().isClientSide&&!isControlledByLocalInstance()){
            var display=getOrdinaryJumpDisplaySnapshot();if(display.available())return display.noNewAnimation();
        }
        return level().isClientSide&&isControlledByLocalInstance()?movementFSM.isBoostEndNoNewAnimation()
                :entityData.get(MOVEMENT_BOOST_END_NO_ANI);
    }

    public MovementState getServerSyncedMovementFsmState() {
        return MovementState.fromId(entityData.get(MOVEMENT_FSM_STATE));
    }

    public float getSourceBoostAnimationPlaybackRate(String action) {
        int phase = action.endsWith("_01") ? 1 : action.endsWith("_02") ? 2 : 3;
        MovementState state = getVisualMovementFsmState();
        boolean sideThrust = (action.contains("_left_") || action.contains("_right_"))
                && (state == MovementState.THRUST_START || state == MovementState.THRUST_DASH
                || state == MovementState.THRUST_END);
        return dev.capsulearena.movement.SourceMovementAnimationRate.boostRate(
                getSourceMovementMotionRate(), getSourceMovementAnimationRateBonus(), phase, sideThrust);
    }

    /** Sets the movement state synched data. Server-side only. */
    public void setMovementState(int state) {
        this.entityData.set(MOVEMENT_STATE, state);
    }

    /**
     * Returns the stable movement input snapshot for this side of the entity.
     * Local clients expose the input captured in {@link #clientTickMovement};
     * the server exposes the input captured in {@link #serverTick}.
     */
    public InputState getMovementInputSnapshot() {
        if (this.level().isClientSide && this.isControlledByLocalInstance()) {
            return clientMovementInput;
        }
        return serverMovementInput;
    }

    /**
     * Returns the original movement direction enum used by directional animations.
     * The local controlling client reads its current-tick input snapshot; remote
     * clients read the server-synced direction rather than sampling passenger axes.
     */
    public int getMovementDirection() {
        if (this.level().isClientSide && this.isControlledByLocalInstance()) {
            return clientMovementInput.dashDirection;
        }
        return this.entityData.get(MOVEMENT_DIRECTION);
    }

    /** Raw server-published direction, bypassing local input sampling. */
    public int getServerSyncedMovementDirection() { return this.entityData.get(MOVEMENT_DIRECTION); }

    private void setMovementDirection(int direction) {
        this.entityData.set(MOVEMENT_DIRECTION, Math.max(0, Math.min(8, direction)));
    }

    // --- Weapon slot accessors ---

    /** Returns the active source weapon slot (0/1/2 = keys 1/2/3, 3 = special key 4). */
    public int getWeaponSlot() {
        return this.entityData.get(WEAPON_SLOT);
    }

    public long getSourceWeaponSelectionSequence() {
        return entityData.get(SOURCE_WEAPON_SELECTION_SEQUENCE);
    }

    /**
     * Sets an available weapon slot. Source-linked zero references are absent and
     * cannot be selected, which matters for transformed forms with sparse normal slots.
     */
    public void setWeaponSlot(int slot) {
        int clamped = Math.max(0, Math.min(3, slot));
        UnitDefinition definition = getUnitDefinition();
        if (definition != null && definition.getCombatWeapon(clamped) == null) {
            return;
        }
        int previous = getWeaponSlot();
        this.entityData.set(WEAPON_SLOT, clamped);
        if (!level().isClientSide && previous != clamped)
            entityData.set(SOURCE_WEAPON_SELECTION_SEQUENCE, getSourceWeaponSelectionSequence() + 1);
    }

    private void restorePilotWeaponSelection() {
        if (getRiderPlayer() instanceof net.minecraft.server.level.ServerPlayer pilot) {
            pilot.getInventory().selected = getWeaponSlot();
            pilot.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(getWeaponSlot()));
        }
    }

    private void commitSourceWeaponSelection(int slot, boolean waitedForSwap, int tick) {
        setWeaponSlot(slot);
        sourceChargeShot.resetUnlessInFlight();
        // Ordinary selections already arrived through the carried-item packet.
        // Echoing every accepted key can overwrite the next local key before its
        // packet reaches us. Only forced/corrective selections need an echo.
        if (getRiderPlayer() instanceof net.minecraft.server.level.ServerPlayer pilot) {
            int hotbar = pilot.getInventory().selected;
            boolean newerSelection = waitedForSwap && hotbar >= 0
                    && hotbar <= SourceCombatItemRegistry.ITEM_ACTION_SLOT;
            if (hotbar != getWeaponSlot() && !newerSelection) restorePilotWeaponSelection();
        }
        WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
        boolean funnel = weapon != null && slot < 3 && weapon.getDeliveryKind() == WeaponDeliveryKind.FUNNEL;
        if (!dev.capsulearena.combat.SourceWeaponSelection.playFunnelOut(
                funnel, waitedForSwap, movementFSM.getCurrentState().getStateId(),
                getCurrentSourceUnitStatus().getSourceRaw())) return;
        String animation = weapon.getAnimationId("funnel_out");
        int frames = weapon.getSourceAnimationFrames("funnel_out");
        // Native null LoadAnimation returns to neutral; no synthetic pose or timer.
        if (animation == null || animation.isBlank() || frames <= 0) return;
        attackFSM.startWeaponSelectionAnimation(slot, AttackState.FUNNEL_DEPLOY,
                "funnel_out", animation, frames, 1.0f,
                dev.capsulearena.combat.SourceWeaponSelection.immediatelyNeutral(getUnitId()), tick);
    }

    // --- Attack state accessors ---

    /**
     * Returns the current attack state as a legacy ATTACK_* int constant.
     * When the AttackFSM is active, its detailed state (e.g., MELEE_TRACKING,
     * MELEE_ATTACK, MELEE_RECOVERY) is collapsed to the coarse ATTACK_MELEE
     * constant that the animation system understands.
     */
    public int getAttackState() {
        // On client side, always read from synched entity data — the server writes
        // authoritative state via setAttackState(). Prevents remote clients from
        // seeing IDLE (their local attackFSM is never ticked).
        if (this.level().isClientSide()) {
            return this.entityData.get(ATTACK_STATE);
        }
        if (attackFSM != null) {
            return mapAttackFsmStateToLegacy(attackFSM.getCurrentState());
        }
        return this.entityData.get(ATTACK_STATE);
    }

    /** Sets the attack state synched data. Called from serverTick() to replicate FSM state. */
    public void setAttackState(int state) {
        this.entityData.set(ATTACK_STATE, state);
    }

    public boolean isAttackMovementLocked() {
        if (!isSourceMatchCombatActive()) return true;
        if (isSourceCombatItemActionActive()) return true;
        if (this.level().isClientSide()) {
            return this.entityData.get(ATTACK_MOVEMENT_LOCKED);
        }
        return attackMovementLocked || (attackFSM != null && attackFSM.isMovementLocked());
    }

    private void setAttackMovementLocked(boolean locked) {
        attackMovementLocked = locked;
        this.entityData.set(ATTACK_MOVEMENT_LOCKED, locked);
    }

    public boolean isSourceSelectionMoveStopped() {
        return this.entityData.get(SOURCE_SELECTION_MOVE_STOP);
    }

    public boolean isSourceAttackMoveStopped() {
        return this.entityData.get(SOURCE_ATTACK_MOVE_STOP);
    }

    private int clientAppliedAttackStopZeroing;

    /** Applies the attack STOP to Move; on the client a new zeroing request also zeroes
     * the rider's own velocity, which the client authors. */
    private void applySourceAttackStop() {
        if (movementFSM == null) return;
        if (level().isClientSide) {
            int zeroing = entityData.get(SOURCE_ATTACK_STOP_ZEROING);
            if (zeroing != clientAppliedAttackStopZeroing) {
                clientAppliedAttackStopZeroing = zeroing;
                movementFSM.setVelocity(Vec3.ZERO);
            }
        }
        movementFSM.setSourceAttackStop(isSourceAttackMoveStopped());
    }

    /** Server: an attack transition's STOP change (SourceAttackMoveStop). */
    private void changeSourceAttackStop(AttackState previous, AttackState next) {
        if (movementFSM == null || attackFSM == null) return;
        var slot = attackFSM.getWeaponSlot(attackFSM.getActiveSlot());
        int movingShot = slot == null ? 0 : slot.getSourceProfile().movingShot();
        int move = sourceEffectiveMoveStateId();
        boolean superBoost = move == MovementState.SUPER_BOOST.getStateId();
        boolean reacting = move == MovementState.HURT.getStateId() || move == MovementState.KNOCKDOWN.getStateId()
                || move == MovementState.KNOCK_UP.getStateId();
        var change = dev.capsulearena.combat.SourceAttackMoveStop.onTransition(previous, next, movingShot, superBoost, reacting);
        switch (change) {
            case NONE -> { }
            case RELEASE -> {
                entityData.set(SOURCE_ATTACK_MOVE_STOP, false);
                movementFSM.setSourceAttackStop(false);
            }
            default -> requestSourceAttackStop(
                    change == dev.capsulearena.combat.SourceAttackMoveStop.Change.REQUEST_ZEROING_VELOCITY);
        }
    }

    /** Server: an attack transition's Jump state 5 change (SourceAttackJumpHold). */
    private void changeSourceAttackJumpHold(AttackState previous, AttackState next) {
        if (attackFSM == null) return;
        var slot = attackFSM.getWeaponSlot(attackFSM.getActiveSlot());
        int movingShot = slot == null ? 0 : slot.getSourceProfile().movingShot();
        boolean superBoost = sourceEffectiveMoveStateId() == MovementState.SUPER_BOOST.getStateId();
        var change = dev.capsulearena.combat.SourceAttackJumpHold.onTransition(previous, next, movingShot, superBoost);
        switch (change.kind()) {
            case NONE -> { }
            case RELEASE -> entityData.set(SOURCE_ATTACK_JUMP_HOLD, JUMP_HOLD_NONE);
            case REQUEST -> requestSourceAttackJumpHold(change.request());
        }
    }

    private void requestSourceAttackJumpHold(dev.capsulearena.combat.SourceAttackJumpHold.Request request) {
        entityData.set(SOURCE_ATTACK_JUMP_HOLD, request.damping() ? JUMP_HOLD_DAMPED : JUMP_HOLD_PLAIN);
        if (request.zeroing())
            entityData.set(SOURCE_ATTACK_JUMP_ZEROING, entityData.get(SOURCE_ATTACK_JUMP_ZEROING) + 1);
    }

    public int getSourceAttackJumpHold() {
        return entityData.get(SOURCE_ATTACK_JUMP_HOLD);
    }

    public int getSourceAttackJumpZeroingRequests() {
        return entityData.get(SOURCE_ATTACK_JUMP_ZEROING);
    }

    private void requestSourceAttackStop(boolean zeroingVelocity) {
        entityData.set(SOURCE_ATTACK_MOVE_STOP, true);
        if (zeroingVelocity) {
            entityData.set(SOURCE_ATTACK_STOP_ZEROING, entityData.get(SOURCE_ATTACK_STOP_ZEROING) + 1);
            movementFSM.setVelocity(Vec3.ZERO);
        }
        // Each init's 6D6FB0 is a fresh entry: a Move that left STOP (a Hurt) enters it again.
        if (movementFSM.getCurrentState() != MovementState.TRANSFORM_RECOVERY)
            movementFSM.setSourceAttackStop(false);
        movementFSM.setSourceAttackStop(true);
    }

    /** Server: the item action stands for the native RangedAttack its item entered; it holds
     * STOP from admission (RangeInit's item branch) until it ends (the Ranged exit). */
    private boolean sourceItemThrowMoveStop;

    private void requestSourceItemThrowStop(SourceCombatItemRegistry.UseWeaponProfile useWeapon) {
        if (movementFSM == null || useWeapon == null) return;
        boolean superBoost = sourceEffectiveMoveStateId() == MovementState.SUPER_BOOST.getStateId();
        if (!dev.capsulearena.combat.SourceAttackMoveStop.itemThrowStops(useWeapon.rangeTypeRaw(), superBoost)) return;
        sourceItemThrowMoveStop = true;
        requestSourceAttackStop(false);
        requestSourceAttackJumpHold(dev.capsulearena.combat.SourceAttackJumpHold.itemThrow());
    }

    private void releaseSourceItemThrowStop() {
        if (!sourceItemThrowMoveStop) return;
        sourceItemThrowMoveStop = false;
        if (attackFSM == null || !dev.capsulearena.combat.SourceAttackJumpHold.holds(attackFSM.getCurrentState()))
            entityData.set(SOURCE_ATTACK_JUMP_HOLD, JUMP_HOLD_NONE);
        if (attackFSM != null && dev.capsulearena.combat.SourceAttackMoveStop.holds(attackFSM.getCurrentState())) return;
        entityData.set(SOURCE_ATTACK_MOVE_STOP, false);
        if (movementFSM != null) movementFSM.setSourceAttackStop(false);
    }

    private void setSourceSelectionMoveStop(boolean stopped) {
        if(stopped)sourceJumpAction.loseStartMembershipProvenance("selection-STOP-writer");
        this.entityData.set(SOURCE_SELECTION_MOVE_STOP, stopped);
        if (movementFSM != null) movementFSM.setSourceActionStop(stopped);
    }

    public SpecialAttackFamily getActiveSpecialAttackFamily() {
        if (level().isClientSide) {
            try {
                return SpecialAttackFamily.valueOf(entityData.get(SPECIAL_ATTACK_FAMILY));
            } catch (IllegalArgumentException ignored) {
                return SpecialAttackFamily.UNRESOLVED;
            }
        }
        return specialAttackSession.getFamily();
    }

    public SpecialAttackPhase getSpecialAttackPhase() {
        if (level().isClientSide) {
            try {
                return SpecialAttackPhase.valueOf(entityData.get(SPECIAL_ATTACK_PHASE));
            } catch (IllegalArgumentException ignored) {
                return SpecialAttackPhase.IDLE;
            }
        }
        return specialAttackSession.getPhase();
    }

    public int getSpecialPrimaryTargetId() {
        return level().isClientSide
                ? entityData.get(SPECIAL_PRIMARY_TARGET)
                : specialAttackSession.getPrimaryTargetId();
    }
    /** Source A54 packet point. Atomic double text is the explicit MC world
     * transport adapter; do not lose far-world precision to three float fields. */
    @Nullable public Vec3 getSourceRangedCinematicCapturePoint(){
        if(!level().isClientSide){var p=specialAttackSession.getRangedCapturePoint();return p==null?null:new Vec3(p.x(),p.y(),p.z());}
        String encoded=entityData.get(SPECIAL_CAPTURE_POINT);if(encoded.isEmpty())return null;
        String[] parts=encoded.split(",",-1);if(parts.length!=3)throw new IllegalStateException("invalid captured source point transport");
        double x=Double.parseDouble(parts[0]),y=Double.parseDouble(parts[1]),z=Double.parseDouble(parts[2]);
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))throw new IllegalStateException("nonfinite captured source point transport");
        return new Vec3(x,y,z);
    }

    public int getSpecialControlledTargetCount() {
        return level().isClientSide
                ? entityData.get(SPECIAL_CONTROLLED_TARGET_COUNT)
                : specialAttackSession.getControlledTargetCount();
    }

    public boolean isSpecialTargetControlled(int entityId) {
        return !level().isClientSide && specialAttackSession.controlsTarget(entityId);
    }

    /** Exact source-control anchor retained for GameTest and sync diagnostics. */
    @Nullable
    public Vec3 getSpecialControlledTargetAnchor(int entityId) {
        if (level().isClientSide) return null;
        SpecialAttackSession.Anchor anchor = specialAttackSession
                .getControlledTargetAnchors().get(entityId);
        return anchor != null ? new Vec3(anchor.x(), anchor.y(), anchor.z()) : null;
    }

    public int getSpecialAffectedTargetCount() {
        return level().isClientSide
                ? entityData.get(SPECIAL_AFFECTED_TARGET_COUNT)
                : specialAttackSession.getAffectedTargetCount();
    }

    public int getMeleeTargetId() {
        return level().isClientSide
                ? entityData.get(MELEE_TARGET_ID)
                : (attackFSM != null ? attackFSM.getMeleeTargetId() : -1);
    }

    public int getLockedTargetId() { return entityData.get(LOCKED_TARGET_ID); }

    /** Script-room lock requests use the same qualified target carrier as a pilot. */
    public void requestAiTarget(dev.capsulearena.battle.SourceAiMatchController match, @Nullable UnitEntity target) {
        if (level().isClientSide || practiceBotController != match || !match.ownsPracticeBot(this)) return;
        if (target == null) {
            entityData.set(LOCKED_TARGET_ID, -1);
        } else if (isSourceOrdinaryAutoLockTarget(target) && hasSourceCombatLineOfSight(target)) {
            entityData.set(LOCKED_TARGET_ID, target.getId());
        }
    }

    public boolean canAiObserveTarget(UnitEntity target) {
        return hasSourceCombatLineOfSight(target);
    }

    public boolean isSourceFunnelLinkedTarget() {
        return entityData.get(SOURCE_FUNNEL_LINKED_TARGET);
    }

    public void setSourceFunnelLinkedTarget(boolean linked) {
        if (!level().isClientSide) {
            entityData.set(SOURCE_FUNNEL_LINKED_TARGET, linked);
        }
    }

    public boolean isSyncedWeaponHudSlotEnabled(int slot) {
        if (!level().isClientSide && attackFSM != null) {
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            return weapon != null && weapon.isEnabled();
        }
        return readWeaponHudValue(HUD_WEAPON_ENABLED, slot, 0) != 0;
    }

    public int getSyncedWeaponHudSourceWeaponId(int slot) {
        if (!level().isClientSide && attackFSM != null) {
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            return weapon != null && weapon.isEnabled() ? weapon.getSourceWeaponId() : -1;
        }
        return readWeaponHudValue(HUD_WEAPON_SOURCE_IDS, slot, -1);
    }

    public int getSyncedWeaponHudAmmoCurrent(int slot) {
        if (!level().isClientSide && attackFSM != null) {
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            return weapon != null && weapon.isEnabled() ? weapon.getAmmoCurrent() : 0;
        }
        return readWeaponHudValue(HUD_WEAPON_AMMO_CURRENT, slot, 0);
    }

    public int getSyncedWeaponHudAmmoMax(int slot) {
        if (!level().isClientSide && attackFSM != null) {
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            return weapon != null && weapon.isEnabled() ? weapon.getAmmoMax() : 0;
        }
        return readWeaponHudValue(HUD_WEAPON_AMMO_MAX, slot, 0);
    }

    public float getSyncedWeaponHudAmmoFill(int slot) {
        if (!level().isClientSide && attackFSM != null) {
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            return weapon != null && weapon.isEnabled() ? weapon.getAmmoHudFraction() : 0.0f;
        }
        return Float.intBitsToFloat(readWeaponHudValue(HUD_WEAPON_AMMO_FILL, slot, 0));
    }

    public List<dev.capsulearena.vfx.SourceFunnelLinkVisibility.Bank> getSourceVisualWeaponBanks() {
        String raw = entityData.get(SOURCE_VISUAL_WEAPON_BANKS);
        if (!raw.equals(sourceVisualBankCacheKey)) {
            sourceVisualBankCache = dev.capsulearena.vfx.SourceFunnelLinkVisibility.decode(raw);
            sourceVisualBankCacheKey = raw;
        }
        return sourceVisualBankCache;
    }

    public int getSyncedWeaponHudCooldownCurrent(int slot) {
        if (!level().isClientSide && attackFSM != null) {
            return attackFSM.getCooldownTimer(slot);
        }
        return readWeaponHudValue(HUD_WEAPON_COOLDOWN_CURRENT, slot, 0);
    }

    public int getSyncedWeaponHudCooldownMax(int slot) {
        if (!level().isClientSide && attackFSM != null) {
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            return weapon != null && weapon.isEnabled()
                    ? Math.max(0, weapon.cooldownTicks) : 0;
        }
        return readWeaponHudValue(HUD_WEAPON_COOLDOWN_MAX, slot, 0);
    }

    private int readWeaponHudValue(EntityDataAccessor<String> key, int slot,
                                   int fallback) {
        if (slot < 0 || slot >= 4) return fallback;
        String[] values = entityData.get(key).split(",", -1);
        if (slot >= values.length) return fallback;
        try {
            return Integer.parseInt(values[slot]);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public String getLastWeaponSoundId() { return entityData.get(LAST_WEAPON_SOUND_ID); }
    public int getWeaponSoundSequence() { return entityData.get(WEAPON_SOUND_SEQUENCE); }
    public String getLastHitSoundId(){return entityData.get(LAST_HIT_SOUND_ID);}
    public int getHitSoundSequence(){return entityData.get(HIT_SOUND_SEQUENCE);}
    public int getLastHitWeaponId() { return entityData.get(LAST_HIT_WEAPON_ID); }
    public WeaponHitType getLastHitType() {
        return WeaponHitType.fromSourceRaw(entityData.get(LAST_HIT_TYPE_RAW));
    }
    public int getLastHurtTypeRaw() { return entityData.get(LAST_HURT_TYPE_RAW); }
    public int getLastStunBaseRaw() { return entityData.get(LAST_STUN_BASE_RAW); }
    public int getLastStunFinalRaw() { return entityData.get(LAST_STUN_FINAL_RAW); }
    public int getLastStunAppliedRaw() { return entityData.get(LAST_STUN_APPLIED_RAW); }
    public int getSourceMeleeStunAccumulatedRaw() {
        return entityData.get(SOURCE_MELEE_STUN_ACCUMULATED_RAW);
    }
    public dev.capsulearena.combat.SourceMeleeStunAccumulator.Resolution
    applySourceMeleeStun(int resolvedStunRaw) {
        if (level().isClientSide) {
            return dev.capsulearena.combat.SourceMeleeStunAccumulator.apply(
                    getSourceMeleeStunAccumulatedRaw(), resolvedStunRaw);
        }
        var result = dev.capsulearena.combat.SourceMeleeStunAccumulator.apply(
                getSourceMeleeStunAccumulatedRaw(), resolvedStunRaw);
        entityData.set(SOURCE_MELEE_STUN_ACCUMULATED_RAW, result.nextRaw());
        return result;
    }
    public void resetSourceMeleeStunAccumulator() {
        if (!level().isClientSide) entityData.set(SOURCE_MELEE_STUN_ACCUMULATED_RAW, 0);
    }
    /** Commit the candidate only after source target admission and survival. */
    private void restoreSourceMeleeStunAccumulator(int previousRaw) {
        if (!level().isClientSide) {
            entityData.set(SOURCE_MELEE_STUN_ACCUMULATED_RAW, Math.max(0, previousRaw));
        }
    }
    public SourceUnitHurtState getLastUnitHurtState() {
        return SourceUnitHurtState.fromSourceRaw(entityData.get(LAST_UNIT_HURT_STATE_RAW));
    }
    public SourceUnitHurtState getCurrentSourceUnitStatus() {
        return SourceUnitHurtState.fromSourceRaw(entityData.get(CURRENT_UNIT_STATUS_RAW));
    }
    public int getSourceSpecialHurtOwnerId(){return entityData.get(SPECIAL_HURT_OWNER_ID);}
    public boolean isSourceKnockdownBackSelected() {
        return entityData.get(SOURCE_KNOCKDOWN_BACK_SELECTED);
    }
    public String getSourceReactionUnit() { return entityData.get(REACTION_SOURCE_UNIT); }
    public String getSourceReactionAction() { return entityData.get(REACTION_SOURCE_ACTION); }
    public long getSourceReactionStartTick() { return entityData.get(REACTION_SOURCE_START_TICK); }
    public int getSourceReactionSequence() { return entityData.get(REACTION_SOURCE_SEQUENCE); }
    /** Attribution of the current entered reaction, not a command to replay it.
     * Requests coalesced before MOVE have no discarded action to publish.
     * Multiple actual entries in one publication still need an ordered journal;
     * this last-value metadata does not claim to supply that missing history. */
    public dev.capsulearena.combat.OrdinaryContactKey getOrdinaryReactionContact() {
        String value=entityData.get(MC_ORDINARY_REACTION_CONTACT);
        if(value.isEmpty())return null;
        String[] parts=value.split("\\|",2);
        if(parts.length!=2||Integer.parseInt(parts[0])!=getSourceReactionSequence())return null;
        return dev.capsulearena.combat.OrdinaryContactKey.decode(parts[1]);
    }
    private void bindOrdinaryReactionContact(dev.capsulearena.combat.OrdinaryContactKey key) {
        if(!getUUID().equals(key.targetUuid()))throw new IllegalArgumentException("ordinary reaction target differs");
        entityData.set(MC_ORDINARY_REACTION_CONTACT,getSourceReactionSequence()+"|"+key.encode());
    }
    /** Passive complete-tuple/source-phase observation, not a gameplay writer. */
    private void observeCombatEvent(String stage,dev.capsulearena.combat.OrdinaryContactKey contact,
                                    java.util.Map<String,Object> details){
        if(!dev.capsulearena.combat.SourceCombatEventObservation.watches(getUUID()))return;
        var values=new java.util.LinkedHashMap<String,Object>(details);
        values.put("entityId",getId());values.put("unit",getUnitId());values.put("hp",getHealth());
        values.put("hitSequence",getHitReactionSequence());values.put("reactionSequence",getSourceReactionSequence());
        values.put("reactionAction",getSourceReactionAction());values.put("reactionUpdates",getSourceReactionUpdates());
        values.put("reactionFrame",getSourceReactionFrame());values.put("reactionStage",getSourceReactionStage().name());
        values.put("attackState",getSyncedAttackFsmState().name());values.put("pendingReaction",movementFSM!=null&&movementFSM.hasPendingReaction());
        values.put("requestVersion",movementFSM==null?-1:movementFSM.getReactionRequestVersion());
        values.put("enteredRequestVersion",movementFSM==null?-1:movementFSM.getEnteredReactionRequestVersion());
        dev.capsulearena.combat.SourceCombatEventObservation.entity(level().isClientSide?"client":"server",stage,getUUID(),contact,null,
                level().getGameTime(),tickCount,sourceWorldMovementTick?observedSourceStep:0,values);
    }
    public int getSourceReactionResumeUpdate() { return entityData.get(REACTION_SOURCE_RESUME_UPDATE); }
    public int getSourceReactionUpdates() { return entityData.get(REACTION_SOURCE_UPDATES); }
    public float getSourceReactionFrame() { return entityData.get(REACTION_SOURCE_FRAME); }
    public int getSourceReactionOpacityCounter() { return entityData.get(REACTION_SOURCE_OPACITY_COUNTER); }
    public boolean isSourceReactionKnockdown() { return getSourceReactionAction().startsWith("knockdown"); }
    public dev.capsulearena.combat.SourceReactionTimeline.Profile getSourceReactionProfile() {
        return getSourceReactionUnit().isBlank() ? null : dev.capsulearena.combat.SourceReactionTimeline.get(
                getSourceReactionUnit(), getSourceReactionAction());
    }
    public dev.capsulearena.combat.SourceReactionTimeline.Stage getSourceReactionStage() {
        return dev.capsulearena.combat.SourceReactionTimeline.Stage.valueOf(entityData.get(REACTION_SOURCE_STAGE));
    }
    /** Pending Move state is visible to the attack head before the Move body runs. */
    public boolean isSourceKnockdownAttackBlocked() {
        MovementState move = MovementState.fromId(entityData.get(MOVEMENT_FSM_STATE));
        if (!level().isClientSide && movementFSM != null) {
            var pending = movementFSM.getPendingSourceState();
            move = pending == null ? movementFSM.getCurrentState() : pending;
        }
        return dev.capsulearena.combat.SourceAttackInputGate.knockdownBlocksAttack(move);
    }

    public boolean isSourceReactionMovementLocked() {
        if (!isAlive()) return false;
        if(!level().isClientSide&&movementFSM!=null&&movementFSM.hasPendingReaction())return true;
        var stage = getSourceReactionStage();
        return dev.capsulearena.combat.SourceReactionTimeline.ownsMovement(stage);
    }
    public String getLastImpactEffectPath() { return entityData.get(LAST_IMPACT_EFFECT_PATH); }
    public int getHitReactionSequence() { return entityData.get(HIT_REACTION_SEQUENCE); }
    public int getActiveFunnelCount() { return entityData.get(ACTIVE_FUNNEL_COUNT); }
    public int getActiveFakeFunnelCount() {
        return entityData.get(ACTIVE_FAKE_FUNNEL_COUNT);
    }
    public String getLastFakeFunnelScript() {
        return entityData.get(LAST_FAKE_FUNNEL_SCRIPT);
    }
    public int getActiveRemoteMeleeCount() { return entityData.get(ACTIVE_REMOTE_MELEE_COUNT); }
    public String getLastRemoteMeleeNode() { return entityData.get(LAST_REMOTE_MELEE_NODE); }
    public String getActiveCombatProfileId() { return entityData.get(ACTIVE_COMBAT_PROFILE_ID); }
    public RushRuntime.Phase getRushPhase() {
        try { return RushRuntime.Phase.valueOf(entityData.get(RUSH_PHASE)); }
        catch (IllegalArgumentException ignored) { return RushRuntime.Phase.IDLE; }
    }
    public int getRushTargetId() { return entityData.get(RUSH_TARGET_ID); }
    public int getRushSourceMotionFrame() { return rushRuntime.getSourceMotionFrame(); }
    /** Read-only local cursor observations; the ridden client owns a separate predictor. */
    public int getObservedRushSourceMotionFrame() {
        return (level().isClientSide ? clientRushMotion : rushRuntime).getSourceMotionFrame();
    }
    public int getObservedRushSourceUpdate() {
        return (level().isClientSide ? clientRushMotion : rushRuntime).getSourceUpdate();
    }
    public int getRushDamagePulseCount(){return level().isClientSide?entityData.get(RUSH_DAMAGE_PULSES):rushRuntime.getDamagePulseCount();}
    public int getRushFinishQueryCount(){return level().isClientSide?entityData.get(RUSH_FINISH_QUERIES):rushRuntime.getFinishQueryCount();}
    public int getRushDamageHitCount(){return level().isClientSide?entityData.get(RUSH_DAMAGE_HITS):rushRuntime.getDamageHitCount();}
    public int getRushBeginTick() { return rushRuntime.getBeginTick(); }
    public int getRushImpactTick() { return rushRuntime.getImpactTick(); }

    public SourceMeleeCollision.Dimensions getLastSourceMeleeCollisionDimensions() {
        return lastSourceMeleeCollisionDimensions;
    }

    public List<SourceMeleeCollision.Sphere> getLastSourceMeleeCollisionSamples() {
        return lastSourceMeleeCollisionSamples;
    }

    @Nullable
    public SourceMeleeCollision.Sphere getLastSourceMeleeTargetSphere() {
        return lastSourceMeleeTargetSphere;
    }

    public int getLastSourceMeleeTargetSphereEntityId() {
        return lastSourceMeleeTargetSphereEntityId;
    }

    public float getLastSourceLinkedBeamCollisionMultiplier() {
        return lastSourceLinkedBeamCollisionMultiplier;
    }

    public int getLastSourceLinkedBeamCollisionTargetId() {
        return lastSourceLinkedBeamCollisionTargetId;
    }

    public int getSourceLinkedBeamCollisionCheckCount() {
        return sourceLinkedBeamCollisionCheckCount;
    }

    /** Install the explicitly requested server-snapshot RangeType=8 key-4 profile. */
    public boolean enableServerRushProfile() {
        if (level().isClientSide || !installServerRushProfileSlot()) return false;
        UnitDefinition definition = getUnitDefinition();
        UnitDefinition.ServerRushProfile profile = definition.getServerRushProfile();
        UnitDefinition.ClientRushPresentation client = profile.clientPresentation();
        boolean attributedClientCarrier = client != null
                && client.isAttributedClientCarrier(profile.weaponId());
        entityData.set(ACTIVE_COMBAT_PROFILE_ID, profile.profileId());
        setWeaponSlot(3);
        CapsuleArena.LOGGER.info(
                "[Arena rush] installed alternate profile={} unit={} serverWeapon={} currentClientWeapon={} exactThirdPartyCarrier={}",
                profile.profileId(), getUnitId(), profile.weaponId(),
                profile.currentClientKey4WeaponId(), attributedClientCarrier);
        return true;
    }

    /** Rebuild the alternate slot on either logical side from the synchronized profile id. */
    private boolean installServerRushProfileSlot() {
        UnitDefinition definition = getUnitDefinition();
        if (definition == null || attackFSM == null) return false;
        UnitDefinition.ServerRushProfile profile = definition.getServerRushProfile();
        if (profile == null || !profile.isExplicitAlternateSnapshot()) return false;
        UnitDefinition.CombatWeapon currentKey4 = definition.getCombatWeapon(3);
        UnitDefinition.ClientRushPresentation client = profile.clientPresentation();
        boolean attributedClientCarrier = client != null
                && client.isAttributedClientCarrier(profile.weaponId());
        Map<String, String> animations = attributedClientCarrier
                ? client.animations()
                : currentKey4 != null
                        ? rushPresentationMap(currentKey4.getAnimations(),
                                currentKey4.getSpecialAttackFamily()) : Map.of();
        int cooldownTicks = ArenaTimebase.sourceTicksToMinecraftTicks(profile.cooldownRaw());
        int reloadTimeTicks = ArenaTimebase.sourceTicksToMinecraftTicks(profile.reloadRaw());
        WeaponSourceProfile source = new WeaponSourceProfile(
                2, 8, 0, profile.rangeRaw(), 0, 0, "", "", 0.0f,
                profile.attackSpeedRaw(), 0,
                0, profile.cooldownRaw(), -1,
                profile.stunBaseRaw(), profile.stunFinalRaw(),
                0, 0, 0,
                attributedClientCarrier ? client.collisionForwardRaw() : 0.0f,
                attributedClientCarrier ? client.collisionVerticalRaw() : 0.0f,
                attributedClientCarrier ? client.collisionRadiusRaw() : 0.0f, "",
                attributedClientCarrier ? client.muzzleEffectPath() : "",
                attributedClientCarrier ? client.impactEffectPath() : "",
                attributedClientCarrier ? client.soundPath() : "",
                attributedClientCarrier ? client.secondarySoundPath() : "",
                "", "", 0, "", "", Map.of(), "",
                attributedClientCarrier ? client.effectScaleRaw() : 1.0f,
                "", "", "", 0.0f, 0, 0, 0, "", 0.0f,
                List.of(), "not-applicable", ProjectileSubWeaponProfile.UNRESOLVED,
                attributedClientCarrier
                        ? "server-snapshot-with-attributed-union-client-rush-presentation"
                        : "server-snapshot-literal-current-client-key4-presentation-carrier-"
                                + "adapter-not-server-attribution");
        WeaponSlot rushSlot = new WeaponSlot(
                WeaponType.RUSH, WeaponRank.C,
                ArenaStatAdapter.toMinecraftDamage(profile.damageRaw()),
                Math.max(1.0f, profile.rangeRaw() * 0.01f),
                profile.ammo(), cooldownTicks, Math.max(1, profile.maxCombo()),
                animations, WeaponHitType.fromSourceRaw(profile.hitTypeRaw()),
                dev.capsulearena.combat.WeaponDeliveryKind.SPECIAL_RUSH,
                SpecialAttackFamily.SPECIAL_RUSH, profile.weaponId(), source, reloadTimeTicks)
                .withSourceAnimationTicks(attributedClientCarrier
                        ? client.sourceAnimationTicks20()
                        : currentKey4 != null
                        ? rushPresentationMap(currentKey4.getSourceAnimationTicks(),
                                currentKey4.getSpecialAttackFamily()) : Map.of())
                .withSourceAnimationFrames(attributedClientCarrier
                        ? client.sourceAnimationFrames()
                        : currentKey4 != null
                        ? rushPresentationMap(currentKey4.getSourceAnimationFrames(),
                                currentKey4.getSpecialAttackFamily()) : Map.of())
                .withSourceAnimationPlaybackRates(attributedClientCarrier
                        ? Map.of("sp_rush",client.attackSpeedRaw(),"sp_rush_combo",client.attackSpeedRaw())
                        : currentKey4 != null
                        ? rushPresentationMap(currentKey4.getSourceAnimationPlaybackRates(),
                                currentKey4.getSpecialAttackFamily()) : Map.of())
                .withSourceActionControls(attributedClientCarrier
                        ? Map.of("sp_rush",java.util.Objects.requireNonNull(dev.capsulearena.combat.SourceActionControlRegistry.get(
                                client.modelId(),client.actionNames().get(0),client.animations().get("sp_rush"))),
                                "sp_rush_combo",java.util.Objects.requireNonNull(dev.capsulearena.combat.SourceActionControlRegistry.get(
                                        client.modelId(),client.actionNames().get(1),client.animations().get("sp_rush_combo")))) : Map.of())
                .withSourceRushIdentity(Integer.parseInt(definition.getUnitId()),
                        attributedClientCarrier ? client.modelId() : definition.getModelId())
                .withSourceReleaseTicks(currentKey4 != null
                        ? rushPresentationMap(currentKey4.getSourceReleaseTicks(),
                                currentKey4.getSpecialAttackFamily()) : Map.of())
                .withSourceReleaseFrames(currentKey4 != null
                        ? rushPresentationMap(currentKey4.getSourceReleaseFrames(),
                                currentKey4.getSpecialAttackFamily()) : Map.of())
                .withSourceSwordLightTimeline(currentKey4 != null
                        ? currentKey4.getSourceSwordLightTimeline()
                        : dev.capsulearena.combat.SourceSwordLightTimeline.NONE)
                .withSourceScriptPostSequenceHoldTicks20(currentKey4 != null
                        ? currentKey4.getSourceScriptPostSequenceHoldTicks20()
                        : 0);
        return attackFSM.replaceWeaponSlotForExplicitProfile(3, rushSlot);
    }

    /**
     * Carry the packaged current-client key-4 presentation into an explicitly
     * selected server-snapshot Rush profile without attributing those ANI/OBS
     * resources to the server weapon row, which contains none.
     */
    private static <T> Map<String, T> rushPresentationMap(
            Map<String, T> source, SpecialAttackFamily carrierFamily) {
        if (source == null || source.isEmpty()) return Map.of();
        LinkedHashMap<String, T> result = new LinkedHashMap<>(source);
        String carrierBase = switch (carrierFamily) {
            case SPECIAL_MELEE -> "sp_melee";
            case SPECIAL_RANGED -> "sp_ranged";
            case SPECIAL_MAP_WEAPON -> "sp_map";
            case SPECIAL_RUSH -> "sp_rush";
            case NONE, UNRESOLVED -> "";
        };
        if (carrierBase.isBlank()) return Collections.unmodifiableMap(result);

        T explicitFirst = source.get(carrierBase + "_script1");
        T first = explicitFirst != null ? explicitFirst : source.get(carrierBase);
        if (first != null) {
            result.put("sp_rush", first);
            T combo = carrierFamily == SpecialAttackFamily.SPECIAL_RUSH
                    ? source.get("sp_rush_combo") : first;
            result.put("sp_rush_combo", combo != null ? combo : first);
        }
        if (explicitFirst != null) {
            result.put("sp_rush_script1", explicitFirst);
        }
        for (int index = 2; index <= 32; index++) {
            T step = source.get(carrierBase + "_script" + index);
            if (step == null) break;
            result.put("sp_rush_script" + index, step);
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Start an attack based on current weapon slot.
     * Called server-side when rider swing is detected.
     * Delegates to the AttackFSM which handles cooldowns, ammo, and state transitions.
     */
    private void startAttack() {
        if (isSourceCombatItemSelected()) {
            tryUseSourceCombatItem();
        } else if (attackFSM != null) {
            attackFSM.tryAttack(getWeaponSlot());
        }
    }

    // =========================================================================
    // NBT persistence
    // =========================================================================

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("UnitId", getUnitId());
        if(!contentActorInputs.forms().isEmpty())tag.putString("ContentActorInputs",contentActorInputs.encode());
        tag.putFloat("SourceModelBaseScaleRaw",getSourceModelBaseScaleRaw());
        tag.putString("MinecraftModelOriginForm",getModelOriginFormId());
        tag.putInt("SourceSelectedWeaponSlot",getWeaponSlot());
        tag.putBoolean("SourceShipConfigurationAdmitted",isSourceShipConfigurationAdmitted());
        tag.putBoolean("SourceShipTriggerAdmitted",isSourceShipTriggerAdmitted());
        tag.putBoolean("SourceNativeCarrierAdmitted",isSourceNativeCarrierAdmitted());
        tag.putString("SourceCustomMovementLoadout",
                SourceCustomMovementSkillRegistry.serialize(getSourceCustomMovementSkillIds()));
        tag.putInt("SourceCustomGaugeStateVersion",1);
        tag.putBoolean("SourceCustomGaugeLatchKnown",sourceCustomGaugeLock.latch()!=null);
        if(sourceCustomGaugeLock.latch()!=null)tag.putInt("SourceCustomGaugeLatch",sourceCustomGaugeLock.latch());
        tag.putBoolean("SourceCustomGaugeDeadlineKnown",sourceCustomGaugeLock.deadline()!=null);
        if(sourceCustomGaugeLock.deadline()!=null)tag.putInt("SourceCustomGaugeDeadline",sourceCustomGaugeLock.deadline());
        tag.putInt("SourcePersistentFeatureVersion",1);
        var persistent=sourcePersistentFeatures.snapshot();
        tag.putLong("SourcePersistentFeatureValue",persistent.value());
        tag.putLong("SourcePersistentFeatureKnownMask",persistent.knownMask());
        tag.putInt("SourceEquipmentSkillId", getSourceEquipmentSkillId());
        tag.putBoolean("SourceLeader", isSourceLeader());
        tag.putFloat("SourceSpeedMultiplier", getSourceSpeedMultiplier());
        tag.putBoolean("SourceDestructionEmitted", sourceDestructionEmitted);
        tag.putString("SourceActiveStatusSkillIds",
                serializeStatusSkillIds(getSourceActiveStatusSkillIds()));
        tag.putFloat("BoostGauge", boostSystem.getBoostGauge());
        tag.putInt("SourceSp", sourceSpSystem.getCurrentSp());
        tag.putInt("SourceType1SkillMask",sourceType1SkillState.mask());
        tag.putString("SourceServerBaseForm",sourceServerBaseForm);
        tag.putBoolean("SourceServerFormBank",isSourceServerAlternateForm());
        tag.putInt("SourceAutoFormSequence",getSourceAutoFormSequence());
        tag.putLong("SourceFormPresentationCounter",sourceFormPresentationCounter);
        tag.putString("SourceAutoFormTarget",getSourceAutoFormTarget());
        tag.putInt("SourceMeleeStunAccumulated", getSourceMeleeStunAccumulatedRaw());
        tag.putIntArray("SourceActiveUnitSkillIds",getSourceActiveUnitSkillIds().stream().mapToInt(Integer::intValue).toArray());
        tag.putIntArray("SourceActiveUnitSkillSlots",sourceUnitSkillActivation.snapshotSlotPairs());
        // Numeric entity IDs are session-local. Never persist a combat lock
        // that could bind to an unrelated actor after world/chunk reload.
        tag.putString("CombatProfileId", getActiveCombatProfileId());
        tag.putBoolean("SourceRespawning", isSourceRespawning());
        tag.putBoolean("SourceDeathMatchOwned", sourceDeathMatchOwned);
        tag.putInt("SourceRespawnTotalTicks", getSourceRespawnTotalTicks());
        tag.putInt("SourceRespawnReductionTicks", getSourceRespawnReductionTicks());
        tag.putInt("SourceRespawnRemainingTicks", getSourceRespawnRemainingTicks());
        tag.putInt("SourceRespawnSequence", getSourceRespawnSequence());
        if (sourceBattleRespawnRoom != null || sourceBattleRespawnCarrierInvalid) {
            var room = new CompoundTag();
            room.putBoolean("Invalid", sourceBattleRespawnCarrierInvalid);
            room.putLong("DeadlineGameTick", sourceBattleRespawnDeadlineGameTick);
            if (sourceBattleRespawnRoom != null) {
                room.putUUID("Authority", sourceBattleRespawnRoom.authorityId());
                room.putInt("ModeByte", sourceBattleRespawnRoom.roomModeByteRaw());
                room.putInt("UnitByteA", sourceBattleRespawnRoom.activeUnitByteARaw());
                room.putInt("UnitByteB", sourceBattleRespawnRoom.activeUnitByteBRaw());
                room.putInt("Mode67Reduction", sourceBattleRespawnRoom.mode67ReductionByteRaw());
            }
            tag.put("SourceBattleRespawnRoom", room);
        }
        tag.putBoolean("SourceAlternateCombatMode", isSourceAlternateCombatMode());
        tag.putBoolean("SourcePrimaryShieldCrashed", isSourcePrimaryShieldCrashed());
        tag.putBoolean("SourceAlternateShieldCrashed", isSourceAlternateShieldCrashed());
        var banks = new net.minecraft.nbt.ListTag();
        for (var bank : sourceWeaponBanks.values()) {
            var saved = new CompoundTag();
            saved.putString("Form", bank.formId());
            var bankDefinition=UnitRegistry.getUnit(bank.formId());
            if(bankDefinition!=null) {
                var guard=bank.guardState(bankDefinition.getGuardProfile());
                saved.putFloat("ShieldHp",guard.getGuardHp());
                saved.putInt("ShieldCapacityRaw",guard.getSourceProfile().capacityRaw());
            }
            var slots = new net.minecraft.nbt.ListTag();
            for (var state : bank.snapshot()) {
                var slot = new CompoundTag();
                slot.putInt("WeaponId", state.weaponId());
                slot.putInt("Ammo", state.ammo());
                slot.putFloat("Reload", state.reloadProgress());
                slot.putInt("Cooldown", state.cooldown());
                slots.add(slot);
            }
            saved.put("Slots", slots);
            banks.add(saved);
        }
        tag.put("SourceWeaponBanks", banks);
        tag.putInt("SourceAmmoResetsUsed", getSourceAmmoResetsUsed());
        tag.putInt("SourceCombatItemId", getSourceCombatItemId());
        tag.putInt("SourceCombatItemRemain", getSourceCombatItemRemain());
        tag.putShort("SourceItemSlotCharge", sourceItemSlot.charge());
        tag.putFloat("SourceItemSlotRecharge", sourceItemSlot.recharge());
        tag.putShort("SourceItemSlotCooldown", sourceItemSlot.cooldown());
        tag.putInt("SourceCombatItemApplicationSequence", getSourceCombatItemApplicationSequence());
        tag.putInt("SourceCombatItemStatusId", getSourceCombatItemStatusId());
        tag.putInt("SourceCombatItemStatusTicks", getSourceCombatItemStatusTicks());
        tag.putString("SourceCombatItemStatuses",
                entityData.get(SOURCE_COMBAT_ITEM_STATUSES));
    }

    private void restoreSourceWeaponBanks(CompoundTag tag) {
        UnitDefinition current = getUnitDefinition();
        if (current == null) return;
        sourceWeaponBanks.clear();
        var currentProfile = SourceWeaponBank.definition(current.getUnitId());
        var savedBanks = tag.getList("SourceWeaponBanks", net.minecraft.nbt.Tag.TAG_COMPOUND);
        // Only the current form and its literal paired source form may be saved.
        // A one-way target has no outgoing transform, so accept the reverse join.
        for (int i = 0; i < savedBanks.size() && sourceWeaponBanks.size() < 2; i++) {
            var saved = savedBanks.getCompound(i);
            String form = saved.getString("Form");
            var profile = SourceWeaponBank.definition(form);
            var definition = UnitRegistry.getUnit(form);
            boolean active = form.equals(current.getUnitId());
            boolean paired = profile != null && (profile.alternateFormId().equals(current.getUnitId())
                    || (currentProfile != null && currentProfile.alternateFormId().equals(form)));
            if (definition == null || (!active && !paired) || sourceWeaponBanks.containsKey(form)) continue;
            var bank = createSourceWeaponBank(definition,
                    active ? isSourceAlternateCombatMode() : !isSourceAlternateCombatMode());
            var rows = saved.getList("Slots", net.minecraft.nbt.Tag.TAG_COMPOUND);
            var states = new java.util.ArrayList<SourceWeaponBank.SlotState>();
            for (int slot = 0; slot < rows.size(); slot++) {
                var row = rows.getCompound(slot);
                states.add(new SourceWeaponBank.SlotState(row.getInt("WeaponId"),
                        row.getInt("Ammo"), row.getFloat("Reload"), row.getInt("Cooldown")));
            }
            var guard=bank.guardState(definition.getGuardProfile());
            if(saved.contains("ShieldHp")) {
                    // Known damage cannot become a refill through a malformed
                    // value or a changed source profile. Older saves without
                    // this field have no recoverable shield observation.
                    if(!saved.contains("ShieldHp",net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)
                            ||!saved.contains("ShieldCapacityRaw",net.minecraft.nbt.Tag.TAG_INT)
                            ||saved.getInt("ShieldCapacityRaw")!=guard.getSourceProfile().capacityRaw()
                            ||!guard.restoreCapacity(saved.getFloat("ShieldHp"))) {
                        guard.restoreCapacity(0);
                        CapsuleArena.LOGGER.warn("[Arena world persistence] rejected invalid saved shield capacity for {}",form);
                    }
            }
            if(!bank.restore(states))CapsuleArena.LOGGER.warn("[Arena weapon bank] rejected invalid or changed saved capacity state: {}", form);
            // Invalid ammunition data must not discard independently valid
            // saved shield damage. Each capacity carrier has its own validator.
            sourceWeaponBanks.put(form, bank);
        }
        initAttackFSM(current);
        if (currentProfile != null && !currentProfile.alternateFormId().isBlank()) {
            var paired = UnitRegistry.getUnit(currentProfile.alternateFormId());
            if (paired != null) sourceWeaponBanks.computeIfAbsent(paired.getUnitId(),
                    ignored -> createSourceWeaponBank(paired, !isSourceAlternateCombatMode()));
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("UnitId")) {
            setUnitId(tag.getString("UnitId"));
        }
        if(tag.contains("ContentActorInputs",net.minecraft.nbt.Tag.TAG_STRING)){
            var inputs=dev.capsulearena.data.ContentActorBindings.decode(tag.getString("ContentActorInputs"));
            if(!initializeContentActorInputs(inputs))throw new IllegalArgumentException("content actor restore needs a fresh unbound host");
        }
        if(tag.contains("SourceModelBaseScaleRaw",net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)){
            float savedScale=tag.getFloat("SourceModelBaseScaleRaw");
            if(savedScale>0&&Float.isFinite(savedScale))entityData.set(SOURCE_MODEL_BASE_SCALE_RAW,savedScale);
        }
        if(tag.contains("MinecraftModelOriginForm",net.minecraft.nbt.Tag.TAG_STRING)) {
            String savedOrigin=tag.getString("MinecraftModelOriginForm");
            if(acceptsSavedModelOrigin(savedOrigin))entityData.set(MC_MODEL_ORIGIN_FORM,savedOrigin);
        }
        if (tag.contains("Health", net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)) {
            // setUnitId initializes a NEW profile at full HP. Loading is not a
            // new spawn or a free repair: restore vanilla's saved absolute HP.
            float savedHealth = tag.getFloat("Health");
            setHealth(Float.isFinite(savedHealth) ? Math.max(0, Math.min(savedHealth, getMaxHealth())) : 0);
        }
        markSourceShipControllerAdmission(tag.getBoolean("SourceShipConfigurationAdmitted"),tag.getBoolean("SourceShipTriggerAdmitted"));
        if(tag.getBoolean("SourceNativeCarrierAdmitted"))markSourceNativeCarrierAdmission();
        if (tag.contains("SourceCustomMovementLoadout")) {
            try {
                setSourceCustomMovementLoadout(SourceCustomMovementSkillRegistry.parseLoadout(
                        tag.getString("SourceCustomMovementLoadout")));
            } catch (IllegalArgumentException exception) {
                // A corrupted/unrecognized saved list is not observed empty.
                throw new IllegalArgumentException("invalid saved source custom loadout", exception);
            }
        }
        if (tag.contains("SourceEquipmentSkillId")
                && !setSourceEquipmentSkillId(tag.getInt("SourceEquipmentSkillId"))) {
            setSourceEquipmentSkillId(0);
        }
        // Restoring an existing life is not a new native ctor. Missing state
        // remains unknown rather than deriving D39 from the aggregate duration.
        sourceCustomGaugeLock.restoreState(
                tag.getInt("SourceCustomGaugeStateVersion")==1&&tag.getBoolean("SourceCustomGaugeLatchKnown")
                        &&tag.contains("SourceCustomGaugeLatch",net.minecraft.nbt.Tag.TAG_INT)?tag.getInt("SourceCustomGaugeLatch"):null,
                tag.getInt("SourceCustomGaugeStateVersion")==1&&tag.getBoolean("SourceCustomGaugeDeadlineKnown")
                        &&tag.contains("SourceCustomGaugeDeadline",net.minecraft.nbt.Tag.TAG_INT)?tag.getInt("SourceCustomGaugeDeadline"):null);
        var persistentUnknown=new dev.capsulearena.combat.SourcePersistentFeatureBank.Snapshot(0,0);
        if(tag.contains("SourcePersistentFeatureVersion",net.minecraft.nbt.Tag.TAG_INT)
                &&tag.getInt("SourcePersistentFeatureVersion")==1
                &&tag.contains("SourcePersistentFeatureValue",net.minecraft.nbt.Tag.TAG_LONG)
                &&tag.contains("SourcePersistentFeatureKnownMask",net.minecraft.nbt.Tag.TAG_LONG)){
            try{sourcePersistentFeatures.restore(new dev.capsulearena.combat.SourcePersistentFeatureBank.Snapshot(
                    tag.getLong("SourcePersistentFeatureValue"),tag.getLong("SourcePersistentFeatureKnownMask")));}
            catch(IllegalArgumentException invalid){sourcePersistentFeatures.restore(persistentUnknown);}
        }else sourcePersistentFeatures.restore(persistentUnknown);
        syncSourceSideInputKnowledge();
        if (tag.contains("SourceMeleeStunAccumulated", net.minecraft.nbt.Tag.TAG_ANY_NUMERIC)) {
            entityData.set(SOURCE_MELEE_STUN_ACCUMULATED_RAW,
                    Math.max(0, Math.min(
                            dev.capsulearena.combat.SourceMeleeStunAccumulator.KNOCKDOWN_THRESHOLD_RAW - 1,
                            tag.getInt("SourceMeleeStunAccumulated"))));
        }
        if (tag.contains("SourceLeader")) {
            boolean leader = tag.getBoolean("SourceLeader");
            entityData.set(SOURCE_LEADER, leader);
            UnitDefinition leaderDefinition = getUnitDefinition();
            float thresholdMetric = leaderDefinition != null
                    && leaderDefinition.getSourceMovementProfile() != null
                    ? leaderDefinition.getSourceMovementProfile()
                            .leaderSpeedThresholdRawFb5()
                    : Float.NaN;
            float restored = tag.contains("SourceSpeedMultiplier")
                    ? tag.getFloat("SourceSpeedMultiplier")
                    : SourceSpeedMultiplierRuntime.resolve(
                            leader, thresholdMetric);
            setSourceSpeedMultiplier(restored);
        }
        if (tag.contains("SourceAlternateCombatMode")) {
            entityData.set(SOURCE_ALTERNATE_COMBAT_MODE,
                    tag.getBoolean("SourceAlternateCombatMode"));
        }
        restoreSourceWeaponBanks(tag);
        if (tag.contains("SourcePrimaryShieldCrashed")) {
            sourcePrimaryShieldCrashed = tag.getBoolean("SourcePrimaryShieldCrashed");
        }
        if (tag.contains("SourceAlternateShieldCrashed")) {
            sourceAlternateShieldCrashed = tag.getBoolean("SourceAlternateShieldCrashed");
        }
        syncAttackRuntimeFlags();
        entityData.set(SOURCE_AMMO_RESETS_USED, Math.max(0, tag.getInt("SourceAmmoResetsUsed")));
        if(tag.contains("SourceSelectedWeaponSlot",net.minecraft.nbt.Tag.TAG_INT)) {
            int savedSlot=tag.getInt("SourceSelectedWeaponSlot");
            UnitDefinition definition=getUnitDefinition();
            if(savedSlot>=0&&savedSlot<4&&definition!=null&&definition.getCombatWeapon(savedSlot)!=null
                    &&attackFSM!=null&&attackFSM.getWeaponSlot(savedSlot).isEnabled())setWeaponSlot(savedSlot);
        }
        if (tag.contains("SourceCombatItemId")) {
            setSourceCombatItem(tag.getInt("SourceCombatItemId"),
                    Math.max(0, tag.getInt("SourceCombatItemRemain")));
            if (tag.contains("SourceItemSlotCooldown"))
                sourceItemSlot.restore(tag.getShort("SourceItemSlotCharge"),
                        tag.getFloat("SourceItemSlotRecharge"), tag.getShort("SourceItemSlotCooldown"));
        }
        entityData.set(SOURCE_COMBAT_ITEM_APPLICATION_SEQUENCE,Math.max(0,tag.getInt("SourceCombatItemApplicationSequence")));
        sourceCombatItemStatuses.clear();
        if (tag.contains("SourceCombatItemStatuses")) {
            sourceCombatItemStatuses.putAll(parseSourceCombatItemStatuses(
                    tag.getString("SourceCombatItemStatuses")));
            syncSourceCombatItemStatuses();
            applySourceMovementAndBoostStats(getUnitDefinition());
        } else if (tag.contains("SourceCombatItemStatusId")) {
            int statusId = tag.getInt("SourceCombatItemStatusId");
            SourceCombatItemRegistry.Profile status = sourceCombatStatusProfile(statusId);
            if (status != null && (status.sourceBoostZeroConsumed()
                    || status.sourceBoosterUpConsumed()
                    || status.sourceUseWeaponContactConsumed()
                    || status.sourceLeaderJammingConsumed()
                    || status.sourceCurrentPairStatusVfxOnlyConsumed()
                    || status.sourceScalarStatusConsumed()
                    || status.sourceActiveStealthConsumed()
                    || status.sourceFlashConsumed())) {
                int ticks = Math.max(0, tag.getInt("SourceCombatItemStatusTicks"));
                if (ticks > 0) sourceCombatItemStatuses.put(statusId, ticks);
                syncSourceCombatItemStatuses();
                applySourceMovementAndBoostStats(getUnitDefinition());
            }
        }
        if (tag.contains("SourceActiveStatusSkillIds")) {
            for (int skillId : parseStatusSkillIds(
                    tag.getString("SourceActiveStatusSkillIds"))) {
                applySourceStatusEffect(skillId);
            }
        }
        if (tag.contains("SourceSp")) {
            sourceSpSystem.restore(tag.getInt("SourceSp"));
            // Restore is not a notify1 SP operation. Restore client latches
            // below before publishing them; do not briefly admit/flash here.
            entityData.set(SOURCE_SP_CURRENT,sourceSpSystem.getCurrentSp());
        }
        var restoredType1Definition=getUnitDefinition();
        sourceType1SkillState.restore(restoredType1Definition==null?List.of():restoredType1Definition.getSourceSkillRefs(),tag.getInt("SourceType1SkillMask"));
        String savedBase=tag.contains("SourceServerBaseForm")?tag.getString("SourceServerBaseForm"):getModelOriginFormId();
        var savedPair=SourceWeaponBank.definition(savedBase);
        if(savedPair!=null&&(savedBase.equals(getUnitId())||savedPair.alternateFormId().equals(getUnitId())))sourceServerBaseForm=savedBase;
        entityData.set(SOURCE_SERVER_FORM_BANK,tag.contains("SourceServerFormBank")?tag.getBoolean("SourceServerFormBank"):isSourceAlternateCombatMode());
        entityData.set(SOURCE_AUTO_FORM_SEQUENCE,Math.max(0,tag.getInt("SourceAutoFormSequence")));
        sourceFormPresentationCounter=Math.max(sourceFormPresentationCounter,Math.max(0,tag.getLong("SourceFormPresentationCounter")));
        entityData.set(SOURCE_AUTO_FORM_TARGET,tag.getString("SourceAutoFormTarget"));
        if(isSourceServerAlternateForm()!=isSourceAlternateCombatMode()){
            var pair=SourceWeaponBank.definition(sourceServerBaseForm);
            sourceRestoredFormTarget=isSourceServerAlternateForm()?(pair==null?"":pair.alternateFormId()):sourceServerBaseForm;
        }
        if(tag.contains("SourceActiveUnitSkillSlots")) {
            var definition=getUnitDefinition();
            sourceUnitSkillActivation.restoreSlotPairs(getUnitId(),definition==null?List.of():definition.getSourceSkillRefs(),
                    hasSourceSpecialSkill(definition),getSourceSp(),getHealth(),getMaxHealth(),tag.getIntArray("SourceActiveUnitSkillSlots"));
            syncSourceUnitSkillActivation();
        }else if(tag.contains("SourceActiveUnitSkillIds")) {
            var definition=getUnitDefinition();
            sourceUnitSkillActivation.restore(getUnitId(),definition==null?List.of():definition.getSourceSkillRefs(),
                    hasSourceSpecialSkill(definition),getSourceSp(),getHealth(),getMaxHealth(),
                    java.util.Arrays.stream(tag.getIntArray("SourceActiveUnitSkillIds")).boxed().toList());
            syncSourceUnitSkillActivation();
        }
        if (!level().isClientSide && hasSourceVaccine()) {
            clearVaccineRemovableSourceStatusEffects();
        }
        // Capacity is derived from the restored activation state. Restoring the
        // gauge earlier would truncate a saved140/150 to the unbuffed100.
        if (tag.contains("BoostGauge")) {
            boostSystem.setBoostGauge(tag.getFloat("BoostGauge"));
            if(!level().isClientSide)setBoostGauge(boostSystem.getBoostGauge());
        }
        entityData.set(LOCKED_TARGET_ID,-1);
        if (tag.contains("CombatProfileId")
                && tag.getString("CombatProfileId").startsWith("server-rush-")) {
            enableServerRushProfile();
        }
        sourceBattleRespawnRoom = null;
        sourceDeathMatchController = null;
        sourceDeathMatchOwned = tag.getBoolean("SourceDeathMatchOwned");
        // A saved entity is not authority to resurrect an abandoned match.
        // Match persistence/reconnect must restore its controller before play.
        entityData.set(SOURCE_MATCH_COMBAT_ACTIVE, !sourceDeathMatchOwned);
        sourceBattleRespawnCarrierInvalid = false;
        sourceBattleAuthorizedRespawnSequence = -1;
        sourceBattleRespawnDeadlineGameTick = -1;
        if (tag.contains("SourceBattleRespawnRoom")) {
            var room = tag.getCompound("SourceBattleRespawnRoom");
            sourceBattleRespawnCarrierInvalid = true;
            if (!room.getBoolean("Invalid") && room.hasUUID("Authority")
                    && room.contains("ModeByte", net.minecraft.nbt.Tag.TAG_INT)
                    && room.contains("UnitByteA", net.minecraft.nbt.Tag.TAG_INT)
                    && room.contains("UnitByteB", net.minecraft.nbt.Tag.TAG_INT)
                    && room.contains("Mode67Reduction", net.minecraft.nbt.Tag.TAG_INT)
                    && room.contains("DeadlineGameTick", net.minecraft.nbt.Tag.TAG_LONG)) {
                try {
                    var carrier = new dev.capsulearena.battle.SourceBattleRespawnRuntime.RoomCarrier(
                            room.getUUID("Authority"), room.getInt("ModeByte"),
                            room.getInt("UnitByteA"), room.getInt("UnitByteB"),
                            room.getInt("Mode67Reduction"));
                    dev.capsulearena.battle.SourceBattleRespawnRuntime.resolve(carrier, 0, 0)
                            .minecraftDeadlineTick(level().getGameTime());
                    sourceBattleRespawnRoom = carrier;
                    sourceBattleRespawnDeadlineGameTick = room.getLong("DeadlineGameTick");
                    sourceBattleRespawnCarrierInvalid = tag.getBoolean("SourceRespawning")
                            && sourceBattleRespawnDeadlineGameTick < 0;
                } catch (IllegalArgumentException | IllegalStateException exception) {
                    // Corrupt/unknown source carrier stays fail-closed, not engine-test fallback.
                }
            }
        }
        if (tag.contains("SourceRespawning")) {
            sourceDestructionEmitted = tag.getBoolean("SourceDestructionEmitted");
            entityData.set(SOURCE_RESPAWNING, tag.getBoolean("SourceRespawning"));
            entityData.set(SOURCE_RESPAWN_TOTAL_TICKS,
                    Math.max(0, tag.getInt("SourceRespawnTotalTicks")));
            entityData.set(SOURCE_RESPAWN_REDUCTION_TICKS,
                    Math.max(0, tag.getInt("SourceRespawnReductionTicks")));
            entityData.set(SOURCE_RESPAWN_REMAINING_TICKS,
                    Math.max(0, tag.getInt("SourceRespawnRemainingTicks")));
            entityData.set(SOURCE_RESPAWN_SEQUENCE,
                    Math.max(0, tag.getInt("SourceRespawnSequence")));
            if (tag.getBoolean("SourceRespawning")
                    && (entityData.get(SOURCE_RESPAWN_REMAINING_TICKS) > 0
                        || sourceBattleRespawnRoom != null || sourceBattleRespawnCarrierInvalid)) {
                // setUnitId() legitimately refills a newly loaded unit profile.
                // A mid-repair NBT record is not a new spawn: restore the
                // destroyed state so LivingEntity continues tickDeath() from
                // the persisted remaining deadline instead of hanging alive.
                setHealth(0.0f);
                setPose(Pose.DYING);
            }
        }
    }

    // =========================================================================
    // Riding mechanics
    // =========================================================================

    @Override
    public boolean isControlledByLocalInstance() {
        // NoAi disables vanilla goals, but also makes Mob.isEffectiveAi false.
        // Explicit owned bots still need LivingEntity.travel on the SERVER;
        // remote clients must only interpolate authoritative position packets.
        if (!level().isClientSide && ((practiceBotController != null && isSourceMatchCombatActive())
                || isServerPullTravelActive())) return true;
        Entity passenger = this.getControllingPassenger();
        if (passenger instanceof Player player) {
            return player.isLocalPlayer();
        }
        return super.isControlledByLocalInstance();
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (player.getItemInHand(hand).is(net.minecraft.world.item.Items.IRON_INGOT)) {
            if (dev.capsulearena.battle.WorldMechService.repair(this, player, hand)) return InteractionResult.CONSUME;
            return InteractionResult.CONSUME;
        }
        if (!isAlive() || isSourceRespawning()) return InteractionResult.FAIL;
        if (!this.level().isClientSide && !this.isVehicle()) {
            player.startRiding(this);
            // An interaction swing after mounting is not a combat command.
            return InteractionResult.CONSUME;
        }
        return InteractionResult.CONSUME;
    }

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        if (this.getFirstPassenger() instanceof LivingEntity living) {
            return living;
        }
        return null;
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return practiceBotController == null && this.getPassengers().isEmpty();
    }

    @Override
    protected boolean couldAcceptPassenger() {
        // Entity.startRiding(...,true) bypasses canAddPassenger, but never this
        // early gate. Protect bot authority without dismounting the old vehicle.
        return practiceBotController == null && super.couldAcceptPassenger();
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        if (this.hasPassenger(passenger)) {
            // Position rider at entity center — hidden inside the mech model.
            // The player "becomes" the mech rather than sitting on top.
            callback.accept(passenger, this.getX(), this.getY(), this.getZ());
        }
    }

    @Override
    public boolean shouldRiderSit() {
        return false;
    }

    /**
     * Translates the rider's WASD input into the entity's local movement vector.
     * MC calls this during the travel path for ridden entities.
     * zza = forward/backward (W positive, S negative), xxa = strafe (A positive, D negative).
     */
    @Override
    protected Vec3 getRiddenInput(Player player, Vec3 travelVector) {
        InputState input = movementInputFromRider(player, false, false, false);
        return new Vec3(input.strafe, 0.0, input.forward);
    }

    /**
     * Returns the movement speed used by MC's travel() for this ridden entity.
     * <p>
     * Client-side uses the local dash/flight prediction because ridden movement
     * packets carry the resulting vehicle position. Server-side derives the same
     * speed class from the authoritative FSM/BoostSystem snapshot for correction.
     */
    @Override
    protected float getRiddenSpeed(Player player) {
        float baseSpeed = (float) this.getAttributeValue(Attributes.MOVEMENT_SPEED);
        UnitDefinition def = getUnitDefinition();
        float boostSpeed = def != null ? def.getBoostSpeed() : baseSpeed * 3.0f;
        float quickStepSpeed = movementFSM != null
                ? movementFSM.getQuickStepSpeed()
                : def != null ? def.getQuickStepSpeed() * getSourceQuickStepScale() : boostSpeed;
        if (this.level().isClientSide) {
            if (clientQuickDashTimer > 0) return quickStepSpeed;
            if (clientDashing) return boostSpeed;
            if (clientHoverTicks >= BoostSystem.FLIGHT_ENTRY_TICKS) return baseSpeed * FLIGHT_SPEED_MULT;
            return baseSpeed;
        }
        if (movementFSM != null && (movementFSM.getCurrentState() == MovementState.DASH
                ||movementFSM.getCurrentState()==MovementState.THRUST_START
                ||movementFSM.getCurrentState()==MovementState.THRUST_DASH
                ||movementFSM.getCurrentState()==MovementState.THRUST_END)) {
            return quickStepSpeed;
        }
        if (movementFSM != null && isSustainedBoostState(movementFSM.getCurrentState())) {
            return boostSpeed;
        }
        if (boostSystem.isInFlight()) return baseSpeed * FLIGHT_SPEED_MULT;
        return baseSpeed;
    }

    @Override
    protected void tickRidden(Player player, Vec3 travelVector) {
        super.tickRidden(player, travelVector);
        if (level().isClientSide && isControlledByLocalInstance()) realignClientCombatHeading();
        float pilotYaw = player.getYRot();
        if (!sourceMeleeOwnsFacing()) {
            this.setYRot(pilotYaw);
        } else if (isControlledByLocalInstance()) {
            // 673787 rotates the active model. 67F5B1 / 679BA9 also install that
            // object in +8, whose forward vector 6B7312 reads during the swing.
            // The server receives this absolute heading in the vehicle packet.
            this.setYRot(this.getYRot() + pendingMeleePilotYaw(player));
        }
        lastTrackingPilotId = player.getId();
        lastTrackingPilotTick = tickCount;
        lastTrackingPilotYaw = pilotYaw;
        // Entity.tick retains the previous heading for the actual mesh/camera
        // interpolation. Overwriting it here made turns snap at 20 Hz even
        // while the native mouse camera was updating smoothly every frame.
        this.setXRot(player.getXRot() * 0.5f);
        this.yBodyRot = this.getYRot();
        this.yHeadRot = this.getYRot();

        // Client-side jump/hover/flight — directly read key state
        if (this.level().isClientSide) {
            pendingCameraMoveY = 0;
            clientCombatTravelOrigin = position();
            clientTickMovement(player);
            clientTickMeleeTracking();
            lastTrackingPilotYaw = player.getYRot();
            clientTickOrdinaryOwnerMotion();
            clientTickSpecialApproach();
            clientTickRushApproach();
        }
    }

    private SpecialAttackPhase clientObservedSpecialPhase = SpecialAttackPhase.IDLE;
    private SourceUnitHurtState clientObservedSpecialHurt = SourceUnitHurtState.NORMAL;

    private void realignClientCombatHeading() {
        SpecialAttackPhase phase = getSpecialAttackPhase();
        SourceUnitHurtState hurt = getCurrentSourceUnitStatus();
        boolean struck = getActiveSpecialAttackFamily() == SpecialAttackFamily.SPECIAL_MELEE
                && phase == SpecialAttackPhase.CINEMATIC && phase != clientObservedSpecialPhase;
        boolean captured = hurt == SourceUnitHurtState.SPECIAL_HURT && hurt != clientObservedSpecialHurt;
        clientObservedSpecialPhase = phase;
        clientObservedSpecialHurt = hurt;
        if (struck || captured)
            dev.capsulearena.client.camera.ArenaMouseInputController.adoptCombatHeading(this, true);
    }

    /** Shared facing ownership for physics and the local render-time mouse bridge. */
    public boolean sourceMeleeOwnsFacing() {
        AttackState state = getSyncedAttackFsmState();
        if (state == AttackState.LOCK_ON || state == AttackState.MELEE_TRACKING) return true;
        if (state != AttackState.MELEE_ATTACK || getMeleeTargetId() < 0) return false;
        UnitDefinition definition = getUnitDefinition();
        UnitDefinition.CombatWeapon weapon = definition != null
                ? definition.getCombatWeapon(getCombatActiveSlot()) : null;
        return weapon != null && SourceMeleeTrackingRuntime.usesTracking(weapon.getSourceProfile());
    }

    /** Presentation only until the server admits this same action and target. */
    public record LocalMeleeStart(Player pilot, String form, int slot, int actionSequence,
                                  LivingEntity target, String animation, float playbackRate, int startTick,
                                  float startYaw, float targetYaw) {
        public float heading(int tick) {
            return SourceMeleeTrackingRuntime.turnToward(startYaw, targetYaw,
                    (tick - startTick) * SourceMeleeTrackingRuntime.SOURCE_UPDATES_PER_MINECRAFT_TICK + 1);
        }

        private boolean matchesTrackingTarget(UnitEntity unit) {
            return actionSequence != unit.getCombatActionSequence()
                    && unit.getCombatActiveSlot() == slot && unit.getMeleeTargetId() == target.getId();
        }

        public boolean confirmedBy(UnitEntity unit) {
            return matchesTrackingTarget(unit) && unit.getSyncedAttackFsmState() == AttackState.LOCK_ON
                    && animation.equals(unit.getCombatAnimationId());
        }
    }

    @Nullable private LocalMeleeStart localMeleeStart;
    // Protect against a missing transport response. This is not a native action timer.
    private static final int LOCAL_MELEE_RESPONSE_LIMIT_TICKS = 40;

    public void predictLocalMeleeStart(Player pilot, int slot, boolean lockHeld, Vec3 eye, Vec3 direction) {
        if (!level().isClientSide || getRiderPlayer() != pilot || !isControlledByLocalInstance()
                || getLocalMeleeStart() != null || !isAlive() || !isSourceMatchCombatActive()
                || isSourceRespawning() || isSourceKnockdownAttackBlocked() || isSourceReactionMovementLocked()
                || getSyncedAttackFsmState() != AttackState.IDLE || !getTransformAnimationAction().isBlank()
                || isSourceCombatItemActionActive() || slot != getWeaponSlot() || attackFSM == null
                || movementFSM == null || movementFSM.getCurrentState() == MovementState.BOOST_DASH
                && movementFSM.getBoostDirection() == 1
                || !isSyncedWeaponHudSlotEnabled(slot) || getSyncedWeaponHudCooldownCurrent(slot) > 0
                || getSyncedWeaponHudAmmoMax(slot) > 0 && getSyncedWeaponHudAmmoCurrent(slot) < 1) return;

        WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
        if (weapon == null || weapon.deliveryKind != WeaponDeliveryKind.MELEE
                || !SourceMeleeTrackingRuntime.usesTracking(weapon.getSourceProfile())) return;
        String animation = weapon.getAnimationId("lock_on");
        if (animation == null || animation.isBlank()) return;

        double range = lockHeld ? meleeAcquisitionRange() : unlockedMeleeAcquisitionRange(weapon);
        if (!(range > 0)) return;
        LivingEntity target = heldForwardMeleeTarget(lockHeld);
        if (target == null) target = bestCameraTarget(
                cameraAttackCandidates(range), eye, direction, MIN_CAMERA_ACQUISITION_DOT);
        if (target == null || !allowsOrdinaryMeleeTracking(target)) return;
        Vec3 offset = target.position().subtract(position());
        if (offset.horizontalDistanceSqr() < 1.0E-12) return;
        float heading = SourceMeleeTrackingRuntime.yawToward(
                new SourceMeleeTrackingRuntime.Horizontal(offset.x, offset.z));
        localMeleeStart = new LocalMeleeStart(pilot, getUnitId(), slot, getCombatActionSequence(), target,
                animation, weapon.getSourceAnimationPlaybackRate("lock_on"), tickCount, getYRot(), heading);
    }

    private boolean allowsOrdinaryMeleeTracking(@Nullable LivingEntity target) {
        if (effectiveMovementState() == MovementState.SUPER_BOOST) return false;
        if (!(target instanceof UnitEntity unit) || !SourceTerrainFlags.has(unit.sourceTerrainFlags(),
                SourceTerrainFlags.GROUNDED_MELEE_TRACKING_RESTRICTION)) return true;
        // The pilot waits for authority in this cell because remote jump and contact members
        // do not necessarily arrive together.
        return !level().isClientSide && unit.sourceGroundContact() != SourceGaugeRuntime.Truth.YES;
    }

    private MovementState effectiveMovementState() {
        if (movementFSM == null) return MovementState.UNKNOWN;
        var pending = movementFSM.getPendingSourceState();
        return pending != null ? pending : movementFSM.getCurrentState();
    }

    private SourceGaugeRuntime.Truth sourceGroundContact() {
        if (movementFSM == null || attackFSM == null) return SourceGaugeRuntime.Truth.UNKNOWN;
        var move = effectiveMovementState();
        boolean objectContact = dev.capsulearena.movement.SourceObjectContact.at(level(), getBoundingBox());
        var membership = new SourceGaugeRuntime.Membership(move.sourceMemberOffset(), sourceRegenerationJumpMember(move),
                dev.capsulearena.movement.SourceJumpAttackGates.attackMember(attackFSM.getCurrentState()));
        return SourceGaugeRuntime.regenerationPredicate(new SourceGaugeRuntime.RegenerationContext(
                null, null, sourceRegenerationGrounded && !objectContact, objectContact,
                sourceFloorSnapContact(), membership, null));
    }

    @Nullable public LocalMeleeStart getLocalMeleeStart() {
        var start = localMeleeStart;
        if (start == null) return null;
        if (!ownsLocalMeleeStart(start) || getSyncedAttackFsmState() != AttackState.IDLE
                || start.actionSequence() != getCombatActionSequence() || start.slot() != getWeaponSlot()
                || !isSyncedWeaponHudSlotEnabled(start.slot()) || getSyncedWeaponHudCooldownCurrent(start.slot()) > 0
                || !start.target().isAlive() || start.target().isRemoved()) {
            localMeleeStart = null;
            return null;
        }
        return start;
    }

    private boolean ownsLocalMeleeStart(LocalMeleeStart start) {
        return isControlledByLocalInstance() && getRiderPlayer() == start.pilot()
                && start.form().equals(getUnitId()) && isAlive() && isSourceMatchCombatActive()
                && !isSourceRespawning() && !isSourceReactionMovementLocked()
                && getTransformAnimationAction().isBlank() && !isSourceCombatItemActionActive()
                && tickCount - start.startTick() <= LOCAL_MELEE_RESPONSE_LIMIT_TICKS;
    }

    private void reconcileLocalMeleeStart() {
        var start = localMeleeStart;
        if (start == null || !ownsLocalMeleeStart(start) || start.target().isRemoved()) return;
        if (!start.confirmedBy(this) && !(getSyncedAttackFsmState() == AttackState.MELEE_TRACKING
                && start.matchesTrackingTarget(this))) return;
        // Commit the already displayed turn only at matching authority. The
        // ride, displacement, hit processing and vehicle packets stay real.
        setYRot(start.heading(tickCount));
        yRotO = getYRot();
        dev.capsulearena.client.camera.ArenaMouseInputController.adoptCombatHeading(this, false);
        // The hand-off is already reflected in this body yaw. The next ride
        // update must not accumulate it again as fresh pilot mouse motion.
        lastTrackingPilotYaw = start.pilot().getYRot();
        dev.capsulearena.client.camera.ArenaCameraController.enterMeleeLockMode(this);
        localMeleeStart = null;
    }

    /** New input since the last ridden update, relative to the current target turn. */
    public float pendingMeleePilotYaw(Player pilot) {
        var state = getSyncedAttackFsmState();
        if (pilot == null || pilot.getId() != lastTrackingPilotId || tickCount - lastTrackingPilotTick > 1
                || !isSourceCameraInputEnabled()
                || state != AttackState.MELEE_TRACKING && state != AttackState.MELEE_ATTACK) return 0;
        return Mth.wrapDegrees(pilot.getYRot() - lastTrackingPilotYaw);
    }

    private void clientTickMeleeTracking() {
        AttackState state = getSyncedAttackFsmState();
        if (state != AttackState.LOCK_ON && state != AttackState.MELEE_TRACKING) {
            clientSourceMeleeTrackingRuntimeState = AttackState.IDLE;
            clientSourceMeleeTrackingVelocity = SourceMeleeTrackingRuntime.Horizontal.ZERO;
            clientSourceMeleeTrackingPendingInput = 0.0;
            clientSourceMeleeTrackingHeightDifference = 0.0;
            return;
        }
        Entity targetEntity = level().getEntity(getMeleeTargetId());
        LivingEntity target = targetEntity instanceof LivingEntity living && living.isAlive() ? living : null;
        UnitDefinition definition = getUnitDefinition();
        UnitDefinition.CombatWeapon weapon = definition != null
                ? definition.getCombatWeapon(getCombatActiveSlot()) : null;
        double input = definition != null && weapon != null
                ? SourceMeleeTrackingRuntime.sourceInputPerUpdate(
                        definition.getSourceMovementProfile(), weapon.getSourceProfile())
                : 0.0;
        if (clientSourceMeleeTrackingRuntimeState != state) {
            AttackState previousTracking = clientSourceMeleeTrackingRuntimeState;
            clientSourceMeleeTrackingRuntimeState = state;
            if (previousTracking != AttackState.LOCK_ON) {
                clientSourceMeleeTrackingVelocity =
                        SourceMeleeTrackingRuntime.sourceVelocityFromMinecraft(
                                getDeltaMovement().x, getDeltaMovement().z);
                // A direct loop entry writes the input in its entry update; a start phase writes none.
                clientSourceMeleeTrackingPendingInput = state == AttackState.MELEE_TRACKING ? input : 0.0;
                clientSourceMeleeTrackingHeightDifference = 0.0;
            }
        }
        // The client sees the state once per tick and predicts its three source updates.
        Vec3 displacement = Vec3.ZERO;
        double coast = SourceMeleeTrackingRuntime.coastFactor(sourceTerrainCoast());
        for (int update = 0; update < SourceMeleeTrackingRuntime.SOURCE_UPDATES_PER_MINECRAFT_TICK; update++) {
            Vec3 facing = movementFacingFromYaw();
            clientSourceMeleeTrackingVelocity = SourceMeleeTrackingRuntime.stepVelocity(
                    clientSourceMeleeTrackingVelocity,
                    new SourceMeleeTrackingRuntime.Horizontal(facing.x, facing.z),
                    clientSourceMeleeTrackingPendingInput, coast);
            SourceMeleeTrackingRuntime.Horizontal step =
                    SourceMeleeTrackingRuntime.displacementBlocks(clientSourceMeleeTrackingVelocity);
            displacement = displacement.add(step.x(), 0.0, step.z());
            if (state == AttackState.LOCK_ON && target != null) {
                Vec3 offset = target.position().subtract(position().add(displacement));
                setYRot(SourceMeleeTrackingRuntime.turnToward(getYRot(),
                        SourceMeleeTrackingRuntime.yawToward(
                                new SourceMeleeTrackingRuntime.Horizontal(offset.x, offset.z)), 1));
                dev.capsulearena.client.camera.ArenaMouseInputController.adoptCombatHeading(this, false);
                dev.capsulearena.client.camera.ArenaCameraController.enterMeleeLockMode(this);
            } else if (state == AttackState.MELEE_TRACKING) {
                clientSourceMeleeTrackingPendingInput = input;
                if (target != null)
                    clientSourceMeleeTrackingHeightDifference = target.getY() - (getY() + displacement.y);
                displacement = displacement.add(0.0, SourceMeleeTrackingRuntime.verticalStepBlocksForDifference(
                        clientSourceMeleeTrackingHeightDifference), 0.0);
            }
        }
        boolean targetContact = false;
        if (state == AttackState.MELEE_TRACKING && target != null) {
            MeleeTrackingSweep sweep = sweepMeleeTrackingContact(target, displacement);
            displacement = sweep.displacement();
            targetContact = sweep.targetContact();
        }
        queueClientCombatTravel(displacement);
        if (Boolean.getBoolean("capsulearena.tests.enabled")) {
            CapsuleArena.LOGGER.info("[Arena melee motion] client-plan owner={} tick={} state={} before={} planned={} target={} targetPos={} contact={}",
                    getId(), tickCount, state, position(), displacement, getMeleeTargetId(),
                    target == null ? null : target.position(), targetContact);
        }
    }

    /**
     * Client prediction for the server-synchronized special-melee approach.
     * Ridden vehicle movement is authored client-side in Minecraft, so the
     * client must advance the same lunge that the server validates; otherwise
     * ordinary vehicle packets overwrite every server-only movement step.
     */
    private void clientTickSpecialApproach() {
        if (getSpecialAttackPhase() != SpecialAttackPhase.APPROACH) return;
        moveClientTowardCombatTarget(getSpecialPrimaryTargetId(), 3);
    }

    /** Locally ridden MC vehicles author their own position packets. The
     * server observes that motion; applying these same writes on both sides
     * would double them or have the next vehicle packet erase the server move. */
    private void clientTickOrdinaryOwnerMotion() {
        if (!isControlledByLocalInstance()) return;
        AttackState state = getSyncedAttackFsmState();
        boolean ordinary = state == AttackState.MELEE_ATTACK || state == AttackState.RANGE_ATTACK
                || state == AttackState.SNIPER_ATTACK;
        int generation = getOwnerAxisMotionGeneration();
        if (!ordinary || attackFSM == null || generation <= 0) {
            clearClientOwnerAxisCursor();
            // Completed raw actions can still have a reliable final write in
            // flight. Reactions/specials/transform invalidate that history.
            if (state != AttackState.IDLE) {
                clientOwnerAxisMotionLedger.retireThrough(generation);
                return;
            }
        }
        var accepted = new java.util.ArrayList<>(clientOwnerAxisMotionLedger.drain(generation, getUnitId()));
        sourceOwnerAxisRecoveredEventCount += accepted.size();
        if (ordinary && attackFSM != null && generation > 0
                && clientMeleeOwnerMotionSequence != generation) {
            if (clientMeleeOwnerMotionCursor != null) clientMeleeOwnerMotionCursor.cancel();
            clientMeleeOwnerMotionSequence = generation;
            var profile = dev.capsulearena.combat.SourceActionControlRegistry.get(
                    getCombatPlaybackSourceModel(),
                    getCombatPlaybackSourceAction(),
                    getCombatPlaybackAnimationId());
            int frames = getCombatPlaybackSourceFrames();
            var snapshot = getReplicatedSourcePlaybackSnapshot();
            clientMeleeOwnerMotionCursor = profile == null || frames <= 0 ? null
                    : new dev.capsulearena.combat.SourceOwnerAxisMotionCursor(
                            profile, frames, snapshot != null ? snapshot
                            : new dev.capsulearena.combat.SourceOwnerAxisMotionCursor.Snapshot(
                                    0, 0.0f, getSourceCombatPlaybackEntryRate(),
                                    getSourceCombatPlaybackEntryRate(), 0, 0, 0));
            clientMeleeOwnerMotionWriterSerial = getSourceCombatPlaybackWriterSerial();
        } else if (ordinary && clientMeleeOwnerMotionCursor != null) {
            var snapshot = getReplicatedSourcePlaybackSnapshot();
            if (snapshot != null) {
                clientMeleeOwnerMotionCursor.reconcile(snapshot);
                clientMeleeOwnerMotionWriterSerial = snapshot.writerSerial();
            }
        }
        if (ordinary && clientMeleeOwnerMotionCursor != null) {
            for (var motion : clientMeleeOwnerMotionCursor.advanceMinecraftTick()) {
                var event = clientOwnerAxisMotionLedger.predict(sourceOwnerAxisMotionEvent(
                        motion, state, getMeleeTargetId()));
                if (event != null) accepted.add(event);
            }
        }
        Vec3 permitted = Vec3.ZERO;
        for (var event : accepted) {
            var d = event.displacement();
            Vec3 step = new Vec3(d.x(), d.y(), d.z());
            Entity target = level().getEntity(event.targetId());
            int targetId = target != null && target.getUUID().equals(event.targetUuid()) ? target.getId() : -1;
            Vec3 swept = event.melee() ? sweepMeleeOwnerMotion(targetId, step, permitted) : step;
            permitted = permitted.add(swept);
            sourceMeleeOwnerMotionEventCount++;
            sourceMeleeOwnerMotionRequestedRaw += event.motion().distanceRaw();
            if (Boolean.getBoolean("capsulearena.tests.enabled"))
                CapsuleArena.LOGGER.info("[Arena owner-axis] client owner={} tick={} sequence={} token={} update={} events={} planned={} permitted={}",
                        getId(), tickCount, event.generation(), event.context().token(),
                        event.motion().sourceUpdate(), List.of(event.motion()), step, swept);
        }
        // queueClientCombatTravel replaces rather than adds to the plan. All
        // accepted recovery/prediction writes share exactly one vehicle travel.
        if (!accepted.isEmpty()) queueClientCombatTravel(permitted);
    }

    private void clearClientOwnerAxisCursor() {
        if (clientMeleeOwnerMotionCursor != null) clientMeleeOwnerMotionCursor.cancel();
        clientMeleeOwnerMotionCursor = null;
        clientMeleeOwnerMotionSequence = -1;
        clientMeleeOwnerMotionWriterSerial = -1;
    }

    public int getOwnerAxisMotionGeneration() { return entityData.get(OWNER_AXIS_MOTION_GENERATION); }
    public int getSourceOwnerAxisRecoveredEventCount() { return sourceOwnerAxisRecoveredEventCount; }

    /** Main-thread network callback only enqueues; vehicle travel owns physics. */
    public void receiveSourceOwnerAxisMotion(dev.capsulearena.network.OwnerAxisMotionPayload payload) {
        Player rider = getRiderPlayer();
        if (!level().isClientSide || !isControlledByLocalInstance() || rider == null
                || payload.actorId() != getId() || !payload.actorUuid().equals(getUUID())
                || !payload.pilotUuid().equals(rider.getUUID())) return;
        clientOwnerAxisMotionLedger.offer(payload.event());
    }

    private SourceOwnerAxisMotionLedger.Event sourceOwnerAxisMotionEvent(
            dev.capsulearena.combat.SourceActionTiming.Motion motion, AttackState state, int targetId) {
        Vec3 world = sourceOwnerAxisDisplacement(List.of(motion));
        Entity target = level().getEntity(targetId);
        return new SourceOwnerAxisMotionLedger.Event(getOwnerAxisMotionGeneration(),
                new SourceOwnerAxisMotionLedger.Context(getUnitId(), getCombatActiveSlot(),
                        level().isClientSide ? getCombatPlaybackToken() : attackFSM.getPlaybackAnimationToken()),
                motion, new SourceOwnerAxisMotionLedger.Displacement(world.x, world.y, world.z),
                state == AttackState.MELEE_ATTACK, target == null ? -1 : targetId,
                target == null ? null : target.getUUID());
    }

    private Vec3 sourceOwnerAxisDisplacement(
            List<dev.capsulearena.combat.SourceActionTiming.Motion> motions) {
        Vec3 forward = movementFacingFromYaw();
        // Native model right is mirrored with the existing source-world to MC
        // heading adapter. Mouse pitch is not a root-model forward/up axis.
        Vec3 right = new Vec3(-forward.z, 0.0, forward.x);
        Vec3 displacement = Vec3.ZERO;
        for (var motion : motions) {
            Vec3 axis = switch (motion.type()) {
                case 15 -> forward;
                case 16 -> right;
                case 27 -> new Vec3(0.0, 1.0, 0.0);
                default -> throw new IllegalArgumentException("not a self-model motion event");
            };
            displacement = displacement.add(axis.scale(motion.distanceRaw()
                    / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK));
        }
        return displacement;
    }

    private Vec3 sweepMeleeOwnerMotion(int targetId, Vec3 displacement) {
        return sweepMeleeOwnerMotion(targetId, displacement, Vec3.ZERO);
    }

    private Vec3 sweepMeleeOwnerMotion(int targetId, Vec3 displacement, Vec3 originOffset) {
        LivingEntity target = resolveLivingEntity(targetId);
        if (target == null || displacement.lengthSqr() < 1.0E-12) return displacement;
        var ownerSphere = sourceMeleeTargetSphere(this);
        if (ownerSphere != null) ownerSphere = new SourceMeleeCollision.Sphere(
                ownerSphere.center().add(originOffset), ownerSphere.radiusBlocks());
        var targetSphere = sourceMeleeTargetSphere(target);
        if (ownerSphere != null && targetSphere != null) {
            Vec3 relative = ownerSphere.center().subtract(targetSphere.center());
            // Contact does not prohibit a literal backwards/sideways retreat.
            if (ownerSphere.intersects(targetSphere) && relative.dot(displacement) >= 0.0)
                return displacement;
        }
        return sweepMeleeTrackingContact(target, displacement, originOffset).displacement();
    }

    private final RushRuntime clientRushMotion = new RushRuntime();

    private void clientTickRushApproach() {
        if (getRushPhase() != RushRuntime.Phase.APPROACH && getRushPhase()!=RushRuntime.Phase.IMPACT) {
            clientRushMotion.clear();
            return;
        }
        if (hasAttributedClientRushMotion()) {
            // Locally controlled vehicles author position packets. Predict the
            // same literal 30 fps FORWARD steps, not a generic lunge or a
            // server velocity accidentally damped by the walking FSM.
            int weaponId = attackFSM.getWeaponSlot(3).getSourceWeaponId();
            if (clientRushMotion.getSourceWeaponId() != weaponId) {
                clientRushMotion.begin(weaponId, tickCount, getX(), getY(), getZ());
                Vec3 facing = movementFacingFromYaw();
                clientRushMotion.latchSourceHeading(facing.x, facing.z);
                clientRushMotion.lockTarget(getRushTargetId());
            }
            if (getSyncedAttackFsmState() != AttackState.SPECIAL_RUSH_COMBO) {
                queueClientCombatTravel(Vec3.ZERO);
                return;
            }
            if (clientRushMotion.getSourceMotionBeginTick() < 0) {
                var slot=attackFSM.getWeaponSlot(3);
                clientRushMotion.beginSourceMotion(tickCount,java.util.Objects.requireNonNull(
                        slot.getSourceRushActionTiming("sp_rush_combo",slot.getSourceAnimationPlaybackRate("sp_rush_combo"))));
            }
            Vec3 heading = new Vec3(clientRushMotion.getSourceHeadingX(), 0.0,
                    clientRushMotion.getSourceHeadingZ());
            Vec3 displacement = Vec3.ZERO;
            for(var step:clientRushMotion.advanceSourceClock()){
                Vec3 part=heading.scale(step.forwardRaw()/40.0);
                part=sweepRushSceneBodies(position().add(displacement),part);
                displacement=displacement.add(part);
            }
            queueClientCombatTravel(displacement);
            return;
        }
        moveClientTowardCombatTarget(
                getRushTargetId(), RushRuntime.PROVISIONAL_IMPACT_DISTANCE,
                RushRuntime.PROVISIONAL_APPROACH_SPEED);
    }

    private boolean hasAttributedClientRushMotion() {
        var slot = attackFSM == null ? null : attackFSM.getWeaponSlot(3);
        return slot != null && slot.hasAttributedSourceRushMotion();
    }

    private void moveClientTowardCombatTarget(int targetId, int slotIndex) {
        Entity targetEntity = level().getEntity(targetId);
        if (!(targetEntity instanceof LivingEntity target) || !target.isAlive()) return;

        Vec3 offset = target.position().subtract(position());
        Vec3 horizontal = new Vec3(offset.x, 0.0, offset.z);
        UnitDefinition definition = getUnitDefinition();
        UnitDefinition.CombatWeapon weapon = definition != null
                ? definition.getCombatWeapon(slotIndex) : null;
        double sourceAdapterRange = weapon != null ? weapon.getRange() : 5.0;
        double stopRange = Math.max(1.0, sourceAdapterRange + target.getBbWidth() * 0.5);
        if (getActiveSpecialAttackFamily() == SpecialAttackFamily.SPECIAL_MELEE
                && definition != null && definition.getSourceMovementProfile() != null) {
            // Mirror the authoritative approach adapter, NOT the weapon's
            // acquisition range. Otherwise vanilla vehicle updates move the
            // server back to the distant client on every tick and it can never
            // enter the newly corrected source contact sphere. The server owns
            // contact admission and sends the endpoint correction at cinematic.
            stopRange = dev.capsulearena.combat.SourceSpecialMeleeContact.dimensions(
                    definition.getSourceMovementProfile().unitScaleRaw25B()).forwardBlocks();
        }
        moveClientTowardCombatTarget(targetId, stopRange, SPECIAL_APPROACH_SPEED);
    }

    private void moveClientTowardCombatTarget(int targetId, double stopRange,
                                              double approachSpeed) {
        Entity targetEntity = level().getEntity(targetId);
        if (!(targetEntity instanceof LivingEntity target) || !target.isAlive()) return;
        Vec3 offset = target.position().subtract(position());
        Vec3 horizontal = new Vec3(offset.x, 0.0, offset.z);
        if (horizontal.length() <= stopRange || horizontal.lengthSqr() < 1.0E-6) {
            queueClientCombatTravel(Vec3.ZERO);
            return;
        }

        Vec3 direction = horizontal.normalize();
        double stepLength = Math.min(approachSpeed,
                Math.max(0.0, horizontal.length() - stopRange));
        Vec3 step = direction.scale(stepLength);
        queueClientCombatTravel(step);
    }

    private boolean clientCombatTravelQueued;
    private Vec3 clientCombatTravelPlan = Vec3.ZERO;
    private Vec3 clientCombatTravelOrigin = Vec3.ZERO;
    private int clientCombatTravelCount;
    private int clientCombatOvertravelCount;
    private int clientCombatVerticalExcessCount;
    private int clientMeleeOwnerMotionSequence = -1;
    private int clientMeleeOwnerMotionWriterSerial = -1;
    private dev.capsulearena.combat.SourceOwnerAxisMotionCursor clientMeleeOwnerMotionCursor;
    private final SourceOwnerAxisMotionLedger clientOwnerAxisMotionLedger = new SourceOwnerAxisMotionLedger();
    private int sourceOwnerAxisRecoveredEventCount;
    private int sourceMeleeOwnerMotionEventCount;
    private double sourceMeleeOwnerMotionRequestedRaw;

    private int sourceWeaponActionMotionWeaponId = -1;
    private float sourceWeaponActionMotionAppliedRaw;

    /** One-shot displacement: vanilla travel applies it once, without carrying it into walking inertia. */
    private void queueClientCombatTravel(Vec3 displacement) {
        clientCombatTravelQueued = true;
        clientCombatTravelPlan = displacement;
        setDeltaMovement(displacement);
        hasImpulse = true;
    }

    public int getClientCombatTravelCount() { return clientCombatTravelCount; }
    public int getSourceMeleeOwnerMotionEventCount() { return sourceMeleeOwnerMotionEventCount; }
    public double getSourceMeleeOwnerMotionRequestedRaw() { return sourceMeleeOwnerMotionRequestedRaw; }
    public int getSourceOwnerAxisMotionEventCount() { return sourceMeleeOwnerMotionEventCount; }
    public double getSourceOwnerAxisMotionRequestedRaw() { return sourceMeleeOwnerMotionRequestedRaw; }
    public int getClientOwnerAxisMotionSourceUpdate() {
        return clientMeleeOwnerMotionCursor == null ? -1 : clientMeleeOwnerMotionCursor.sourceUpdate();
    }
    /** Visual age from the admitted server action, not the client vehicle's
     * independently started displacement cursor. Reading it cannot move the owner. */
    public int getReplicatedCombatAnimationSourceUpdates() {
        return !level().isClientSide && attackFSM != null ? attackFSM.getOwnerAxisActionSourceUpdate()
                : entityData.get(ATTACK_OWNER_AXIS_SOURCE_UPDATE);
    }
    public int getOwnerAxisActionSourceUpdate() {
        if(level().isClientSide&&getSyncedAttackFsmState()==AttackState.SPECIAL_RANGED_ATTACK
                &&"sp_ranged_combo".equals(getCombatAnimationToken()))return entityData.get(ATTACK_OWNER_AXIS_SOURCE_UPDATE);
        if(level().isClientSide&&getSyncedAttackFsmState()==AttackState.SPECIAL_RUSH_COMBO&&isVehicle()&&isControlledByLocalInstance())
            return Math.max(0,clientRushMotion.getSourceUpdate());
        if(level().isClientSide&&getSyncedAttackFsmState()==AttackState.SPECIAL_RUSH_ATTACK)
            return entityData.get(ATTACK_OWNER_AXIS_SOURCE_UPDATE);
        if(level().isClientSide && isVehicle() && isControlledByLocalInstance())
            return Math.max(0,getClientOwnerAxisMotionSourceUpdate());
        return !level().isClientSide&&attackFSM!=null?attackFSM.getOwnerAxisActionSourceUpdate()
                :entityData.get(ATTACK_OWNER_AXIS_SOURCE_UPDATE);
    }
    public int getClientCombatOvertravelCount() { return clientCombatOvertravelCount; }
    public int getClientCombatVerticalExcessCount() { return clientCombatVerticalExcessCount; }
    public int getSourceWeaponActionMotionWeaponId() {
        return sourceWeaponActionMotionWeaponId;
    }
    public float getSourceWeaponActionMotionAppliedRaw() {
        return sourceWeaponActionMotionAppliedRaw;
    }
    public boolean hasAppliedUnitDefinition() { return getUnitId().equals(appliedUnitDefinitionId); }

    /**
     * Client-side jump, hover, and flight physics.
     * Runs inside {@link #tickRidden} which is part of the client's travel path
     * (only called when {@link #isControlledByLocalInstance()} returns true).
     * The resulting position is synced to the server via vehicle movement packets.
     */
    private void clientTickMovement(Player rider) {
        boolean physicalJumpHeld = isJumpKeyDown();
        boolean diveHeld = isDiveKeyDown();
        updateClientMovement(rider, physicalJumpHeld, diveHeld);
        // Post may inject/read keys again. Never combine those newer keys with
        // the movement, first source direction or gauge from this physics tick.
        clientMovementFrame = !isSourceMatchCombatActive() ? null : new ClientMovementFrame(clientMovementInput,
                clientFirstSourceMovementInput, diveHeld, clientJumpGaugeFrame,
                clientOrdinaryJumpTravelConsumed&&clientOrdinaryJumpContactStep==3&&sourceJumpAction.snapshot().available()
                        ?new dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot(rider.getUUID(),clientMovementPilotEpoch,
                        clientOrdinaryJumpEpoch,clientJumpGaugeSample,level().getGameTime(),getUnitId(),getCombatActionSequence(),
                        clientMovementState,movementFSM.getCurrentState().getStateId(),movementFSM.getBoostDirection(),
                        movementFSM.isBoostEndNoNewAnimation(),0)
                        :dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot.unavailable(),
                tickCount, level().getGameTime(), rider.getUUID(), clientMovementPilotEpoch);
    }

    private void updateClientMovement(Player rider, boolean physicalJumpHeld, boolean diveHeld) {
        clientOrdinaryJumpContact=false;clientOrdinaryJumpTravelConsumed=false;
        clientJumpGaugeFrame=dev.capsulearena.movement.SourceJumpGaugeFrame.unavailable(++clientJumpGaugeSample);
        boolean groundJumpAdmitted=false,secondJumpAdmitted=false;
        clientCollectReleasedGravity=false;clientReleasedGravityContexts.clear();clientReleasedGravityReceipt=null;
        if (!isSourceMatchCombatActive()) {
            sourceJumpAction.invalidate("inactive-match");
            invalidateClientFreeJumpGravity("inactive-match");
            clientSourceJumpInputHeld = false;
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        // The reaction owns horizontal movement; Jump keeps its own state below:
        // an ordinary flinch leaves it alone (HurtInit 0x6DBD90 holds it only for
        // hurt type 3) and Knockdown holds it (0x6DC0E0).
        boolean reactionLock = isSourceReactionMovementLocked();
        if (reactionLock) {
            sourceJumpAction.invalidate("reaction-owner");
            invalidateClientFreeJumpGravity("reaction-lifecycle");
            // Preserve source direction polls for the server's get-up request,
            // while forbidding player translation during the reaction.
            // tickRidden already updated yaw: turning remains available.
            detectDoubleTapDash(rider);
            clientMovementInput = movementInputFromRider(rider, false, false, false);
            clientFirstSourceMovementInput = movementInputFromRider(rider, false, false, false, true);
            clientHoverTicks = clientJumpTicks = clientLandingTicks = 0; clientSourceLandingActive = false;
            clientQuickDashTimer = 0;
            movementFSM.zeroVelocity();
        }
        // DiveControl is a separate held action; the form/TRN gate below
        // selects its recovered native decrement instead of held Space.
        boolean wasJumpInputHeld = clientSourceJumpInputHeld;
        boolean rushSpace = getRushPhase() != RushRuntime.Phase.IDLE;
        clientSourceJumpInputHeld = rushSpace ? physicalJumpHeld
                : dev.capsulearena.movement.SourceJumpPressGate.sampleOrdinarySpace(
                        physicalJumpHeld, !prevClientJump, wasJumpInputHeld, getBoostGauge());
        boolean jumpHeld = clientSourceJumpInputHeld && !diveHeld;
        // Standing on the water surface (+0xD8D, the last move's) lands and counts as ground like an
        // object contact; terrain contact (+BC) stays the block floor.
        boolean onGround = this.onGround() || sourcePlatformLifted;
        int sourceTerrainFlags = sourceTerrainFlags();
        boolean sourceFlightTerrain = SourceTerrainFlags.has(
                sourceTerrainFlags, SourceTerrainFlags.FLIGHT);
        boolean selectionStop = isSourceSelectionMoveStopped();
        int attackJumpHold = getSourceAttackJumpHold();
        // Knockdown's init 0x6DC0E0 holds Jump with 0x6D4680(0,0) until KnockdownRecovery
        // 0x6DA420 queues Ground at its end.
        boolean reactionJumpHold = reactionLock && isSourceReactionKnockdown();
        // The hurt_special victim hovers: HurtInit 0x6DBD90 holds Jump with 0x6D4680(1,1) for
        // hurt type 3, and the completed special's knockdown (SyncUnitHurtState mode 2)
        // replaces it with Knockdown's (0,0).
        boolean specialHurtJumpHold = !reactionJumpHold && getSyncedAttackFsmState() == AttackState.SPECIAL_HURT;
        // Jump state 5: the weapon selection's (0,0), an attack state's (SourceAttackJumpHold),
        // the special victim's (1,1) or the knockdown's (0,0).
        boolean jumpHold = selectionStop || attackJumpHold != JUMP_HOLD_NONE || reactionJumpHold || specialHurtJumpHold;
        if(clientFreeJumpGravityAdmitted&&(!clientFreeJumpUnit.equals(getUnitId())
                ||clientFreeJumpSequence!=getCombatActionSequence()||clientFreeJumpSlot!=getWeaponSlot()
                ||!clientFreeJumpContextEligible()))invalidateClientFreeJumpGravity("intervening-nonfree-lifecycle");
        boolean jumpHoldReleased = clientJumpStateHeld && !jumpHold;
        if (jumpHold) {
            // 0x6D4680: +B5 = a while Jump is (pending or) in its air state. A request
            // that replaces a running hold sees the Ground or air state the
            // replaced hold's exit queued (0x6D46E0), so it inherits that +B5.
            int kind = reactionJumpHold ? KNOCKDOWN_JUMP_HOLD : specialHurtJumpHold ? SPECIAL_HURT_JUMP_HOLD
                    : selectionStop ? SELECTION_JUMP_HOLD : attackJumpHold;
            boolean damped = kind == JUMP_HOLD_DAMPED || kind == SPECIAL_HURT_JUMP_HOLD;
            // 0x6D4680(1,1) zeroes the vertical speed when the special victim's hold begins.
            if (kind == SPECIAL_HURT_JUMP_HOLD && (!clientJumpStateHeld || clientJumpHoldKind != kind))
                clientSourceVerticalStep = 0.0f;
            if (!clientJumpStateHeld) {
                // The air state is Jump state 3; outside a tracked jump action the
                // airborne compatibility jump stands for it.
                var jumpAction = sourceJumpAction.snapshot();
                boolean inAirState = jumpAction.available()
                        ? jumpAction.effectiveState() == dev.capsulearena.movement.SourceJumpActionRuntime.JUMP
                        : clientSourceJumpActive && !onGround;
                clientJumpHoldReturnsToAir = damped && inAirState;
            } else if (kind != clientJumpHoldKind) {
                clientJumpHoldReturnsToAir = damped && clientJumpHoldReturnsToAir;
            }
            clientJumpHoldKind = kind;
        } else if (jumpHoldReleased) {
            // 0x6D46E0 without +B5 queues Ground (+0x20); the vertical speed carries. Ground's
            // init 0x6D5900 clears Attack +AE0.
            if (!clientJumpHoldReturnsToAir) {
                clientAirAttackKeepsJumpClock = false;
                clientSourceJumpActive = false;
                clientJumpGroundAirborne = !onGround;
            } else if (dev.capsulearena.combat.SourceAttackJumpHold.locksJumpKeyOnAirReturn(sourceTerrainFlags)) {
                // With +B5 the air state's init 0x6D68A0 sets +B6 and +B7: the unit falls and
                // Space starts nothing until Jump leaves the air state.
                clientSourceJumpReleased = true;
                doubleJumpUsedClient = true;
            } else {
                // On terrain 0x1500 it clears both, and restarts the clock unless Attack +AE0 is set.
                clientSourceJumpReleased = false;
                doubleJumpUsedClient = false;
                if (!clientAirAttackKeepsJumpClock) clientSourceJumpFrames = 0;
            }
            clientJumpHoldKind = JUMP_HOLD_NONE;
            clientJumpHoldReturnsToAir = false;
        }
        clientJumpStateHeld = jumpHold;
        // 6D5670 never resamples Dive: retain prior WAIT/JUMP +C8 during STOP.
        if (!jumpHold) clientSourceDiveLatched = diveHeld;
        // The landing's update has no key handling (6D58A0). State 1's update
        // starts the jump while the key is held (6D53F0), so a key held through
        // the landing starts it once the landing has ended.
        boolean sourceLanding = sourceJumpAction.landed();
        boolean sourceLandingEnded = clientSourceLandingActive && !sourceLanding;
        clientSourceLandingActive = sourceLanding;
        // Ground's update 0x6D53F0 starts a jump while the key is held, off the ground too.
        // Terrain contact (+BC) is ground contact on a block that is not a scene object (+D8C).
        boolean objectContact = dev.capsulearena.movement.SourceObjectContact.at(level(), getBoundingBox());
        boolean terrainContact = this.onGround() && !objectContact;
        // Attack +AE0: the scope, guard start and funnel inits set it in the air; terrain
        // contact (0x6D5240) clears it.
        AttackState latchAttack = getSyncedAttackFsmState();
        if (latchAttack != clientAirAttackLatchState && dev.capsulearena.movement.SourceAirAttackJumpClock
                .latches(latchAttack, terrainContact, objectContact))
            clientAirAttackKeepsJumpClock = true;
        clientAirAttackLatchState = latchAttack;
        if (terrainContact) clientAirAttackKeepsJumpClock = false;
        boolean groundTerrainAir = !isInLava()
                && dev.capsulearena.movement.SourceJumpTerrainRules.groundEntersAirState(
                        sourceTerrainFlags, terrainContact, objectContact, sourceDeepWater());
        if (onGround || jumpHold) clientJumpGroundAirborne = false;
        // Leaving the ground without a jump keeps Jump in Ground, unless 0x6D53F0 queues the
        // air state for the terrain (below). A tick without ground contact while still
        // standing on a block is not a fall.
        else if (!clientSourceJumpActive && !isInLava() && !groundTerrainAir
                && level().noCollision(this, getBoundingBox().move(0.0, -GROUND_FALL_PROBE, 0.0)))
            clientJumpGroundAirborne = true;
        if (!clientSourceJumpActive && !jumpHold && groundTerrainAir) {
            // Ground queues the air state on terrain 0x100 off the terrain and on 0x400 without
            // an object below (0x6D53F0), whatever the key. Its init (0x6D68A0, +B5 clear in
            // Ground) clears +B6/+B7 and, unless Attack +AE0 is set, the clock; no Start or jump_01.
            clientJumpGroundAirborne = false;
            invalidateClientFreeJumpGravity("terrain-air-entry");
            clientSourceJumpActive = true;
            clientSourceJumpReleased = false;
            doubleJumpUsedClient = false;
            if (!clientAirAttackKeepsJumpClock) clientSourceJumpFrames = 0;
        } else if (clientSourceJumpActive && !jumpHold && dev.capsulearena.movement.SourceJumpTerrainRules
                .airStateReturnsToGround(sourceTerrainFlags, objectContact, jumpHeld)) {
            // On flight terrain the air state queues Ground over an object with the key up (6D6490);
            // Ground's init clears Attack +AE0.
            clientAirAttackKeepsJumpClock = false;
            clientSourceJumpActive = false;
            clientJumpGroundAirborne = !onGround;
        }
        // Ground's update reads the held key on every update (0x6D53F0): a key held through a
        // refusing Move or Attack state starts the jump once that state ends.
        var groundPress = dev.capsulearena.movement.SourceJumpAttackGates.groundPress(
                movementFSM != null ? movementFSM.getCurrentState().getStateId() : MovementState.WAIT.getStateId(),
                getSyncedAttackFsmState());
        boolean inGroundState = onGround || clientJumpGroundAirborne;
        boolean groundPressReopened = clientGroundPressRefused && inGroundState
                && groundPress != dev.capsulearena.movement.SourceJumpAttackGates.GroundPress.NONE;
        clientGroundPressRefused = inGroundState && jumpHeld
                && groundPress == dev.capsulearena.movement.SourceJumpAttackGates.GroundPress.NONE;
        boolean jumpEdge = !jumpHold && jumpHeld && !sourceLanding
                && (!wasJumpInputHeld || (jumpHoldReleased && !clientSourceJumpActive)
                || (sourceLandingEnded && onGround) || groundPressReopened);
        // 6D6490's key gate (+B6 key released, +B7 second jump used) in every air state: an
        // air entry from Start or Ground clears both (Start 0x6D5AC0 clears +B5, Ground
        // 0x6D5900 +AE0), an unheld update sets +B6, a second jump sets +B7 (cleared again on
        // terrain 0x1500), and a hold that returns to the air with +B5 sets both off 0x1500.
        boolean sourcePressGateAdmitted=true;
        boolean attackBlocksSecondJump=dev.capsulearena.movement.SourceJumpAttackGates.reducedAirBranch(getSyncedAttackFsmState());
        if(sourcePressGateAdmitted&&clientSourceJumpActive&&!jumpHold&&!clientSourceJumpInputHeld)
            clientSourceJumpReleased=true;
        var sourcePressDecision=dev.capsulearena.movement.SourceJumpPressGate.decide(
                jumpHeld,clientSourceJumpReleased,doubleJumpUsedClient,getBoostGauge()>=25.0f,attackBlocksSecondJump);
        // 6D6490 polls the gauge on every held update, not only the key edge.
        boolean retryHeldSecond=sourcePressGateAdmitted&&clientSourceJumpActive&&!onGround&&!jumpHold
                &&sourcePressDecision==dev.capsulearena.movement.SourceJumpPressGate.Decision.SECOND_ADMISSION;

        // ---- Source Space vertical curve ----
        // original client 0x006D6490 advances t by 0.05 at 60 Hz and applies
        // t*16 + t^3 - 8*t^2. Minecraft consumes three original substeps/tick.
        boolean billableJumpEdge = jumpEdge;
        boolean deferHeldEntryUpdate = false;
        if (jumpEdge || retryHeldSecond) {
            if ((onGround || clientJumpGroundAirborne) && (reactionLock
                    || groundPress == dev.capsulearena.movement.SourceJumpAttackGates.GroundPress.NONE)) {
                // Ground starts nothing in the refusing Move and Attack states (0x6D53F0).
            } else if ((onGround || clientJumpGroundAirborne)
                    && groundPress == dev.capsulearena.movement.SourceJumpAttackGates.GroundPress.AIR_STATE) {
                // BoostDash: Ground queues the air state directly, without Start or jump_01. Its
                // init clears +B6/+B7 (+B5 is clear in Ground) and, unless Attack +AE0 is set, the clock.
                if (!onGround) billableJumpEdge = false;
                clientJumpGroundAirborne = false;
                invalidateClientFreeJumpGravity("boost-dash-air-entry");
                deferHeldEntryUpdate = true;
                if (!clientAirAttackKeepsJumpClock) clientSourceJumpFrames = 0;
                clientSourceJumpActive = true;
                clientSourceJumpReleased = false;
                doubleJumpUsedClient = false;
                clientSourceVerticalStep = 0.0f;
                clientJumpTicks = 0;
            } else if (onGround || clientJumpGroundAirborne) {
                // Jump is in Ground: a start, without the second jump's gauge. The
                // recovered free-START domain begins only on the ground. The server
                // bills an airborne press as a second jump, so this one is not sent.
                if (!onGround) billableJumpEdge = false;
                clientJumpGroundAirborne = false;
                clientFreeJumpGravityAdmitted=onGround&&clientFreeJumpContextEligible();
                clientFreeJumpUnit=getUnitId();clientFreeJumpSequence=getCombatActionSequence();clientFreeJumpSlot=getWeaponSlot();
                clientReleasedGravityDisposition=clientFreeJumpGravityAdmitted?"ordinary-START-B4-zero":"START-outside-free-context";
                // The Start's air entry (0x6D68A0, +B5 clear) zeroes the clock unless Attack
                // +AE0 is set; Start itself leaves it (0x6D5AC0).
                if (!clientAirAttackKeepsJumpClock) clientSourceJumpFrames = 0;
                clientSourceJumpActive = true;
                clientSourceJumpReleased = false;
                // The Start's air entry also clears +B7.
                doubleJumpUsedClient = false;
                groundJumpAdmitted=true;
                if(clientFreeJumpGravityAdmitted&&(sourceTerrainFlags&0x1500)==0)
                    beginSourceJumpAction(rider);
                clientSourceVerticalStep = 0.0f;
                clientJumpTicks = JUMP_ASCENT_TICKS;
                clientJumpTicksFromStart = true;
            } else if (!doubleJumpUsedClient && getBoostGauge() >= 25.0f && !attackBlocksSecondJump) {
                doubleJumpUsedClient = dev.capsulearena.movement.SourceJumpTerrainRules.secondJumpStaysUsed(sourceTerrainFlags);
                clientSourceJumpFrames = 0;
                clientSourceJumpActive = true;
                clientSourceJumpReleased = false;
                secondJumpAdmitted=true;
                deferHeldEntryUpdate = true;
                clientSourceVerticalStep = 0.0f;
                clientJumpTicks = JUMP_ASCENT_TICKS;
                clientJumpTicksFromStart = false;
                boostSystem.consumeDoubleJump(sourceSecondJumpGaugeCost());
            }
        }

        // The server bills an airborne edge as a second jump; send one only for a second jump
        // this client admitted (a held update's admission included).
        if (!onGround) billableJumpEdge = secondJumpAdmitted;
        int ordinaryJumpFirstFrame=clientSourceJumpFrames;
        float ordinaryJumpInitialVertical=clientSourceVerticalStep;
        int attackJumpZeroing = entityData.get(SOURCE_ATTACK_JUMP_ZEROING);
        if (attackJumpZeroing != clientAppliedAttackJumpZeroing) {
            // 6D4680(a,1) zeroes the vertical speed (+AC).
            clientAppliedAttackJumpZeroing = attackJumpZeroing;
            clientSourceVerticalStep = 0.0f;
        }
        if (jumpHold) {
            // Jump state 5: Space cannot run the polynomial or consume a second
            // jump here (6D5670). A hold with +B4 (6D4680(1,b)) moves the speed
            // 0.06 toward zero instead of applying gravity (6D4CC0). +BC8's
            // exception belongs to Rush, whose client motion returns earlier.
            int sourceUnitId;
            try { sourceUnitId = Integer.parseInt(getUnitId()); }
            catch (NumberFormatException ignored) { sourceUnitId = 0; }
            boolean damped = !reactionJumpHold && (specialHurtJumpHold
                    || !selectionStop && attackJumpHold == JUMP_HOLD_DAMPED);
            // 0x6D4CC0 reads Move's state only for the boosts; attack and selection holds come with STOP.
            int moveState = reactionJumpHold ? movementFSM.getCurrentState().getStateId() : 9;
            var context = new SourceJumpCurve.ReleasedContext(sourceUnitId,
                    getSourceTransformIndexRaw(), moveState, sourceEnvironment.inWater(), isSourceSubmerged(), false, damped,
                    clientSourceDiveLatched, getSourceGravityScale(),
                    getSourceDiveAccelerationScale(), sourceTerrainFlags);
            var stopped = SourceJumpCurve.minecraftStoppedTick(clientSourceVerticalStep, context);
            Vec3 motion = getDeltaMovement();
            boolean floorClamp = onGround && stopped.minecraftDelta() <= 0;
            clientSourceVerticalStep = floorClamp ? 0 : stopped.finalSourceStep();
            setDeltaMovement(motion.x, floorClamp ? 0 : stopped.minecraftDelta(), motion.z);
            clientSourceJumpActive |= !onGround;
            clientHoverTicks = 0;
            setNoGravity(true);
            hasImpulse = true;
        } else if (clientSourceJumpActive && jumpHeld
                && (!sourcePressGateAdmitted || !clientSourceJumpReleased)) {
            // 6D6490 clamps +B8 to4 but does NOT enter the released branch at
            // update80. Ordinary terrain holds zero vertical step at that cap;
            // flight terrain keeps its literal8raw step. Only the actual
            // Space/reaction/STOP lifecycle selects the other branch.
            clientHoverTicks++;
            this.setNoGravity(true);
            Vec3 motion = this.getDeltaMovement();
            // The reduced branch (attackBlocksSecondJump) runs the ordinary curve unscaled.
            boolean curveFlight = sourceFlightTerrain && !attackBlocksSecondJump;
            float curveScale = attackBlocksSecondJump ? 1.0f : getSourceJumpScale();
            int heldUpdates = SourceJumpCurve.SOURCE_STEPS_PER_MINECRAFT_TICK
                    - (deferHeldEntryUpdate ? 1 : 0);
            double sourceVertical = SourceJumpCurve.minecraftTickDelta(
                    clientSourceJumpFrames, curveFlight, curveScale, heldUpdates);
            clientSourceJumpFrames = Math.min(SourceJumpCurve.SOURCE_FRAME_COUNT,
                    clientSourceJumpFrames + heldUpdates);
            clientSourceVerticalStep = SourceJumpCurve.sourceVerticalStep(
                    Math.min(clientSourceJumpFrames, SourceJumpCurve.SOURCE_FRAME_COUNT),
                    curveFlight, curveScale);
            this.setDeltaMovement(motion.x, sourceVertical, motion.z);
            this.hasImpulse = true;
        } else if (clientSourceJumpActive && (!onGround
                || !dev.capsulearena.movement.SourceJumpTerrainRules.releasedContactLands(sourceTerrainFlags))) {
            // A flight-terrain contact can retain the Air state after Space is released.
            clientReleasedGravityInitialStep = clientSourceVerticalStep;
            clientCollectReleasedGravity = canSampleClientReleasedGravity();
            clientHoverTicks = 0;
            setNoGravity(true);
            if (clientCollectReleasedGravity) {
                var initialContext = clientReleasedGravityContext(sourceEffectiveMoveStateId(), sourceTerrainFlags);
                var initialPlan = dev.capsulearena.movement.SourceReleasedJumpMotion.resolve(
                        clientReleasedGravityInitialStep, Collections.nCopies(3, initialContext));
                applyClientReleasedGravity(initialPlan.finalSourceStep(), initialPlan.minecraftDelta(), onGround);
            } else {
                var fallback = clientCompatibilityReleasedTick(sourceTerrainFlags, true);
                applyClientReleasedGravity(fallback.finalSourceStep(), fallback.minecraftDelta(), onGround);
            }
        } else if (!onGround && clientJumpGroundAirborne) {
            // Ground off the ground: 0x6D53F0 integrates 0x6D5240 with the same 0x6D4CC0
            // gravity as the air state; only a held key (a new start) or the floor ends it.
            clientSourceJumpActive = false;
            clientHoverTicks = 0;
            this.setNoGravity(true);
            Vec3 motion = this.getDeltaMovement();
            // Ground uses 6D5240's terrain integration with the full released acceleration.
            var falling = canSampleClientReleasedGravity()
                    ? SourceJumpCurve.minecraftReleasedTick(clientSourceVerticalStep,
                            clientReleasedGravityContext(sourceEffectiveMoveStateId(), sourceTerrainFlags))
                    : clientCompatibilityReleasedTick(sourceTerrainFlags, false);
            clientSourceVerticalStep = falling.finalSourceStep();
            this.setDeltaMovement(motion.x, falling.minecraftDelta(), motion.z);
            this.hasImpulse = true;
        } else {
            // The air state's contact lands it (on an object too); Ground's init after the
            // landing clears Attack +AE0.
            if (clientSourceJumpActive) clientAirAttackKeepsJumpClock = false;
            clientSourceJumpActive = false;
            clientSourceVerticalStep = 0.0f;
            this.setNoGravity(false);
            clientHoverTicks = 0;
            // Ground and the landing leave the clock (+B8) where the air state left it.
            if (onGround) {
                doubleJumpUsedClient = false;
                clientSourceJumpReleased = false;
            }
        }

        if (movementFSM.getCurrentState() == MovementState.SUPER_BOOST
                || movementFSM.getPendingSourceState() == MovementState.SUPER_BOOST) {
            // This client runs the drag (see startClientSourcePull); SuperBoost reads no
            // input and its jump state carries the vertical step, so no jump or gravity here.
            prevClientJump = physicalJumpHeld;
            tickMovementFsm(InputState.NEUTRAL, InputState.NEUTRAL, true);
            hasImpulse = true;
            return;
        }
        if (reactionLock) {
            prevClientJump = physicalJumpHeld;
            setDeltaMovement(entityData.get(REACTION_SOURCE_DX), getDeltaMovement().y, entityData.get(REACTION_SOURCE_DZ));
            clientMovementState = isSourceReactionKnockdown() ? STATE_KNOCKDOWN : STATE_HURT;
            hasImpulse = true;
            return;
        }

        // ---- Dash: double-tap hold WASD + Q/E quick lateral dash ----
        // Only an actual source mobility lock suppresses boost. Ordinary moving
        // shots retain their native double-tap command instead of losing it on
        // every repeated RANGE_ATTACK update.
        detectDoubleTapDash(rider);
        if (isInAttackAction()) {
            clientDashing = false;
            clientQuickDashTimer = 0;
        }
        if (clientQuickDashTimer > 0) clientQuickDashTimer--;

        InputState input = movementInputFromRider(rider, jumpHeld, billableJumpEdge,
                clientQuickDashTimer == QUICK_DASH_TICKS - 1);
        clientMovementInput = input;
        clientFirstSourceMovementInput = movementInputFromRider(rider, jumpHeld, billableJumpEdge,
                clientQuickDashTimer == QUICK_DASH_TICKS - 1, true);

        // Ground and air share the source velocity carrier. Resetting it to
        // directional input every airborne tick destroys boost acceleration.

        // ---- Tick down timers ----
        if (clientJumpTicks > 0) clientJumpTicks--;
        if (clientLandingTicks > 0) clientLandingTicks--;

        // ---- Landing edge detection ----
        boolean isAirborne = !onGround;
        if (wasAirborneClient && onGround) {
            // Just landed — trigger landing animation
            clientLandingTicks = LANDING_ANIM_TICKS;
            clientJumpTicks = 0;
        }
        wasAirborneClient = isAirborne;

        prevClientJump = physicalJumpHeld;

        // ============================================================
        // Client-side movement state machine (replicates original OBS FSM)
        //
        // Priority order (highest first):
        //   1. DASH     — active double-tap dash + directional input
        //   2. JUMP     — initial ascent phase (first JUMP_ASCENT_TICKS after jump)
        //   3. FLIGHT   — hover held past FLIGHT_ENTRY_TICKS threshold
        //   4. HOVER    — hover held after the initial jump phase
        //   5. AIRBORNE — falling without hover/flight
        //   6. LANDING  — ground recovery until the bound animation's receipt
        //   7. WALK     — grounded + directional input
        //   8. IDLE     — grounded + no input
        // ============================================================
        if (!sourceJumpAction.snapshot().available() && (input.isMoving() || input.jump))
            clientLandingTicks = 0;

        // Dash requires both the dash flag AND active directional input.
        // Releasing all direction keys while clientDashing is true will show
        // IDLE/HOVER instead of DASH (the dash ends in detectDoubleTapDash).
        boolean isDashing = (clientDashing || clientQuickDashTimer > 0)
                && input.isMoving();

        MovementState fsmState = null;

        // ---- Tick MovementFSM as the ridden horizontal movement integrator ----
        if (movementFSM != null) {
            try {
                clientOrdinaryJumpContact=clientFreeJumpGravityAdmitted&&clientFreeJumpContextEligible()
                        &&sourceJumpAction.boundTo(getUnitId(),rider.getUUID())&&!sourceJumpAction.landed()&&isNoGravity()
                        &&(sourceTerrainFlags&0x1500)==0&&!sourceEnvironment.inWater()&&!isInLava();
                clientOrdinaryJumpHeld=jumpHeld&&(!sourcePressGateAdmitted||!clientSourceJumpReleased);
                clientOrdinaryJumpDefersEntry = deferHeldEntryUpdate;
                clientOrdinaryJumpFrame=ordinaryJumpFirstFrame;
                clientOrdinaryJumpVertical=ordinaryJumpInitialVertical;
                clientOrdinaryJumpContactStep=0;clientOrdinaryJumpPreviousMove=Vec3.ZERO;
                clientOrdinaryJumpEpoch=sourceJumpAction.snapshot().epoch();
                clientOrdinaryJumpFirstStep=sourceJumpAction.snapshot().sourceStep()+1;
                tickMovementFsm(clientFirstSourceMovementInput, input, true);
                if (clientCollectReleasedGravity && clientReleasedGravityContexts.size() == 3) {
                    var receipt = dev.capsulearena.movement.SourceReleasedJumpMotion.resolve(
                            clientReleasedGravityInitialStep, clientReleasedGravityContexts);
                    if (!clientOrdinaryJumpTravelConsumed)
                        applyClientReleasedGravity(receipt.finalSourceStep(), receipt.minecraftDelta(), onGround);
                    clientReleasedGravityReceipt = receipt;
                    clientReleasedGravityDisposition = clientFreeJumpGravityAdmitted
                            ? "source-per-update-free-START" : "source-per-update";
                }
            } finally {clientCollectReleasedGravity=false;clientOrdinaryJumpContact=false;}

            fsmState = movementFSM.getCurrentState();
        }
        clientCollectReleasedGravity=false;
        clientMovementState = deriveMovementState(
                input.isMoving(),
                onGround,
                isDashing,
                clientHoverTicks > 0,
                clientHoverTicks >= BoostSystem.FLIGHT_ENTRY_TICKS,
                sourceJumpAction.snapshot().available()
                        ?getSourceJumpActionState()==dev.capsulearena.movement.SourceJumpActionRuntime.START
                        :clientJumpTicks > 0 && clientJumpTicksFromStart,
                // The landing state owns jump_03 until its receipt (6D58A0); the
                // tick counter remains only where no jump epoch is known.
                sourceJumpAction.snapshot().available()
                        ?sourceJumpAction.snapshot().effectiveState()==dev.capsulearena.movement.SourceJumpActionRuntime.LANDING
                        :clientLandingTicks > 0,
                fsmState
        );

        // Update animation start tick from local state changes (controlling player).
        // This keeps local JUMP, AIRBORNE, and LANDING transitions immediate.
        if (clientMovementState != clientPrevMovementState) {
            clientAnimStartTick = this.tickCount;
            clientPrevMovementState = clientMovementState;
        }
        if(clientFreeJumpGravityAdmitted&&clientFreeJumpContextEligible()&&!diveHeld
                &&(sourceTerrainFlags&0x1500)==0&&getUnitDefinition().getType()!=dev.capsulearena.data.UnitType.UNKNOWN){
            dev.capsulearena.movement.SourceJumpGaugeFrame.Phase phase=null;
            if(groundJumpAdmitted)phase=dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.GROUND_START;
            else if(secondJumpAdmitted)phase=dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.SECOND_START;
            else if(clientSourceJumpActive)phase=jumpHeld&&!clientSourceJumpReleased
                    ?dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.HELD:dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.RELEASED;
            else if(onGround&&!physicalJumpHeld)phase=dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.IDLE;
            if(phase!=null)clientJumpGaugeFrame=new dev.capsulearena.movement.SourceJumpGaugeFrame(
                    clientJumpGaugeSample,getUnitId(),getCombatActionSequence(),phase);
        }
    }

    /**
     * The boost and side-thrust inits' literal model requests (blend 0.1,
     * command 2, retain, force 0): start _01 at C1C+C18 (0x6DA9A0, 0x6DB630),
     * loop _02 at 1 or, for a side thrust, C18*5+C1C (0x6DB440, 0x6DB7C0), end
     * _03 at C1C+C18 or C18*6+C1C (0x6DB1C0, 0x6DBA20).
     */
    private void representSourceBoostModelRequest(MovementState state){
        int phase=switch(state){
            case BOOST_START,THRUST_START->1;
            case BOOST_DASH,THRUST_DASH->2;
            case BOOST_END,THRUST_END->3;
            default->0;
        };
        // The inits' switches write only for directions 1..8 (side thrust 3/4).
        int direction=movementFSM.getBoostDirection();
        if(phase==0||direction<1||direction>8){
            sourceRetainedRangeClock.invalidate("unrepresented-Move-boost-writer:"+state+":"+direction);return;
        }
        boolean sideThrust=state==MovementState.THRUST_START||state==MovementState.THRUST_DASH||state==MovementState.THRUST_END;
        float rate=dev.capsulearena.movement.SourceMovementAnimationRate.boostRate(getSourceMovementMotionRate(),
                getSourceMovementAnimationRateBonus(),phase,sideThrust);
        sourceRetainedRangeClock.represent("Move-"+state,movementFSM.getAnimationName(),phase==2?1:0,rate,.1f,2,true);
    }

    /** The retained model follows this exact jump epoch's native writes. */
    private boolean sourceRetainedFollowsJump;

    /**
     * The Jump states' model writes in the update the dispatcher just ran:
     * START's init plays jump_01 (0x6D5AC0: loop 0, C1C+C18); JUMP's update
     * 0x6D5BB0 plays jump_02 (loop 1, rate 1) while +0xB0 is 0 and jump_04
     * (loop 0, rate 1) on the jump key's release, both behind its gates;
     * LANDING's init plays jump_03 (0x6D6AC0: loop 0, C1C+C18); GROUND's init
     * plays wait_01 with command 1 (0x6D5900). All blend 0.1, retain, force 0.
     */
    private void representSourceJumpWrites(dev.capsulearena.movement.SourceJumpActionRuntime.Snapshot before,int executed,
                                           dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.Kind releaseWrite){
        if(sourceRetainedRangeClock==null||!sourceRetainedFollowsJump)return;
        var clock=sourceRetainedRangeClock;
        float rate=dev.capsulearena.movement.SourceMovementAnimationRate.jumpOrTransformRate(
                getSourceMovementMotionRate(),getSourceMovementAnimationRateBonus());
        switch(executed){
            case dev.capsulearena.movement.SourceJumpActionRuntime.START->{
                if(before.current()!=dev.capsulearena.movement.SourceJumpActionRuntime.START)
                    clock.represent("Jump-START","jump_01",0,rate,.1f,2,true);
            }
            case dev.capsulearena.movement.SourceJumpActionRuntime.JUMP->{
                int move=sourceEffectiveMoveStateId();
                if(move==MovementState.TAG_WAIT.getStateId())return;
                Boolean open=sourceJumpUpdateWritesOpen(move);
                if(open==null){clock.invalidate("unresolved-Jump-update-writer");return;}
                if(!open)return;
                if(before.dispatchHandle()==0)clock.represent("Jump-JUMP","jump_02",1,1f,.1f,2,true);
                // jump_04 on the key's release (0x6288B0(6)); a lookup miss changes no slot.
                if(releaseWrite==dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.Kind.PLAY)
                    clock.represent("Jump-JUMP","jump_04",0,1f,.1f,2,true);
            }
            case dev.capsulearena.movement.SourceJumpActionRuntime.LANDING->{
                if(before.current()!=dev.capsulearena.movement.SourceJumpActionRuntime.LANDING)
                    clock.represent("Jump-LANDING","jump_03",0,rate,.1f,2,true);
            }
            case dev.capsulearena.movement.SourceJumpActionRuntime.GROUND->{
                sourceRetainedFollowsJump=false;
                if(sourceJumpWriterMoveState(sourceEffectiveMoveStateId()))return;
                Boolean composite=sourceAttackComposite68d2d0();
                if(composite==null)clock.invalidate("unresolved-Jump-GROUND-writer");
                else if(!composite)clock.represent("Jump-GROUND","wait_01",1,1f,.1f,1,true);
            }
            default->{}
        }
    }

    /** Attack is known to be outside its states 13..15 (the item action and two more). */
    private boolean sourceHurtWriterOpen(){
        if(attackFSM==null||isSourceCombatItemActionActive())return false;
        return switch(attackFSM.getCurrentState()){
            case IDLE,RANGE_ATTACK,LOCK_ON,MELEE_TRACKING,MELEE_ATTACK,WEAPON_CHANGE,HURT_FLINCH,KNOCKDOWN->true;
            default->false;
        };
    }

    /** GuardStartInit 0x698E50 plays guard_01, GuardInit 0x699030 guard_01 again (guard_02
     * looping only for a tutorial player) unless Move is in Hurt, Knockdown or KnockUp
     * (+0xE8, +0xFC, +0x110), and GuardEndInit 0x699230 guard_03: loop 0, rate 1, blend 0.1,
     * command 2, retain. */
    private void representSourceGuardWriter(AttackState next){
        switch(next){
            case GUARD_START->sourceRetainedRangeClock.represent("Attack-GuardStart","guard_01",0,1f,.1f,2,true);
            case GUARDING->{
                int move=sourceEffectiveMoveStateId();
                if(move==MovementState.HURT.getStateId()||move==MovementState.KNOCKDOWN.getStateId()
                        ||move==MovementState.KNOCK_UP.getStateId())return;
                sourceRetainedRangeClock.represent("Attack-Guard","guard_01",0,1f,.1f,2,true);
            }
            case GUARD_END->sourceRetainedRangeClock.represent("Attack-GuardEnd","guard_03",0,1f,.1f,2,true);
            default->throw new IllegalArgumentException("not a guard init: "+next);
        }
    }

    /** The sniper inits play the active weapon record's fourth (+0x391) or fifth (+0x3F5)
     * action name; a weapon without those names leaves the model unknown. */
    private void representSourceSniperWriter(boolean sniperAttack){
        var slot=attackFSM.getWeaponSlot(attackFSM.getActiveSlot());
        String action=slot==null?null:slot.getSourceAttackActionName(sniperAttack?"stay5":"stay4");
        if(action==null){
            sourceRetainedRangeClock.invalidate("unresolved-Attack-writer:"+(sniperAttack?"SNIPER_ATTACK":"SNIPING"));
            return;
        }
        sourceRetainedRangeClock.representSniperInit(action,sniperAttack);
    }

    /** Attack +0xB38 from IdleInit, ordinary RangeInit and its observed message 3. */
    private int sourceAttackB38(){
        if(attackFSM==null)return -1;
        return switch(attackFSM.getCurrentState()){
            case IDLE, WEAPON_CHANGE -> 1;
            case RANGE_ATTACK -> attackFSM.sourceRangeMovementOpen()?1:0;
            case MELEE_ATTACK, SNIPER_ATTACK, GUARD_START, GUARDING, GUARD_REACT, GUARD_END,
                    SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                    SPECIAL_MAP_WEAPON_ATTACK,SPECIAL_MAP_WEAPON_COMBO,SPECIAL_RUSH_ATTACK,SPECIAL_RUSH_COMBO -> 0;
            default -> -1;
        };
    }

    // Jump membership outside an epoch. The constructor leaves Jump in GROUND; it leaves it
    // only through the jump key (an epoch), GROUND's other airborne requests (0x6D53F0:
    // terrain 0x100/0x400, or a carrier, which Minecraft worlds do not have) or an
    // airborne attack's hold. An epoch ending in GROUND brings it back.
    private boolean sourceJumpGroundKnownValue=true;
    private boolean sourceJumpEpochObserved;

    /** Jump is known to be in GROUND or Attack's state 5 hold on the ground. */
    private boolean sourceJumpGroundKnown(){
        var jump=sourceJumpAction.snapshot();
        boolean available=jump.available();
        if(sourceJumpEpochObserved&&!available)
            sourceJumpGroundKnownValue="source-jump-landing-complete".equals(jump.disposition())
                    ||"source-jump-contact-state-1".equals(jump.disposition());
        sourceJumpEpochObserved=available;
        if(!available){
            boolean terrainAir=(sourceTerrainFlags()&0x500)!=0;
            boolean jumpInitiatesAir=isEffectiveNetworkSourceJumpInputHeld()
                    &&(!onGround()||dev.capsulearena.movement.SourceJumpAttackGates.groundPress(
                            effectiveMovementState().getStateId(),
                            attackFSM!=null?attackFSM.getCurrentState():getSyncedAttackFsmState())
                    !=dev.capsulearena.movement.SourceJumpAttackGates.GroundPress.NONE);
            if(terrainAir||jumpInitiatesAir)sourceJumpGroundKnownValue=false;
        }
        return sourceJumpGroundKnownValue;
    }

    /** The pending, else current, Move state id (0xBE38F0). */
    private int sourceEffectiveMoveStateId(){
        var pending=movementFSM.getPendingSourceState();
        return (pending!=null?pending:movementFSM.getCurrentState()).getStateId();
    }

    /** Move states 3..8 and 10..13 (+0x48..+0xAC, +0xD4..+0x110) block the Jump writers. */
    private static boolean sourceJumpWriterMoveState(int id){
        return id>=0x03&&id<=0x08||id>=0x0A&&id<=0x0D;
    }

    /** 0x6D5BB0's gate: Move state, Attack +0x1EC, Attack +0xB39 and terrain +0xD48 bit 0x400. */
    @Nullable
    private Boolean sourceJumpUpdateWritesOpen(int move){
        if(move<0x01||move>0x13)return null;
        if(sourceJumpWriterMoveState(move))return false;
        if(level().isClientSide){
            // The client's prediction reads the replicated Attack tuple, as its Jump call does.
            if(getSyncedAttackFsmState()!=AttackState.IDLE)return false;
            return (sourceTerrainFlags()&0x400)==0;
        }
        if(attackFSM==null||!attackFSM.sourceJumpLoopAllowed())return false;
        if((sourceTerrainFlags()&0x400)!=0)return false;
        // Attack +0x1EC (rush) is one of 0x68D2D0's states; known absent only where that is.
        return sourceAttackComposite68d2d0()==Boolean.FALSE?Boolean.TRUE:null;
    }

    /**
     * 0x68D2D0: Attack is in the special melee or ranged attack or combo (+0x98, +0xAC,
     * +0xC0, +0xD4) or the rush attack or combo (+0x1D8, +0x1EC). Known false for the
     * port's Idle, ranged, melee and weapon-change states; unknown otherwise.
     */
    @Nullable
    private Boolean sourceAttackComposite68d2d0(){
        if(attackFSM==null)return null;
        return switch(attackFSM.getCurrentState()){
            case IDLE,RANGE_ATTACK,LOCK_ON,MELEE_TRACKING,MELEE_ATTACK,WEAPON_CHANGE->Boolean.FALSE;
            default->null;
        };
    }

    /** 6D5BB0's release write for this unit (TAG_WAIT returns before any write). */
    private dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite sourceJumpReleaseWrite(Boolean open){
        if(sourceEffectiveMoveStateId()==MovementState.TAG_WAIT.getStateId()||Boolean.FALSE.equals(open))
            return dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.BLOCKED_WRITE;
        if(open==null)return dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.UNKNOWN_WRITE;
        var definition=getUnitDefinition();
        if(definition==null)return dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.UNKNOWN_WRITE;
        dev.capsulearena.combat.SourceModelActionCatalog catalog;
        try{catalog=dev.capsulearena.combat.SourceModelActionCatalog.packagedUnitModel(definition.getModelId());}
        catch(IllegalStateException|IllegalArgumentException unavailable){
            return dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.UNKNOWN_WRITE;
        }
        var binding=catalog.action("jump_04");
        if(binding==null)return dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.MISSING_WRITE;
        if(!"jump_04".equals(binding.profile().action())
                ||binding.profile().controls().stream().anyMatch(c->c.type()!=17&&c.type()!=18))
            return dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.UNKNOWN_WRITE;
        return dev.capsulearena.movement.SourceJumpActionRuntime.ReleaseWrite.play(binding.profile(),binding.inclusiveFrames());
    }

    private boolean sourceModelCarriesAction(String action){
        var definition=getUnitDefinition();
        if(definition==null)return true;
        try{return dev.capsulearena.combat.SourceModelActionCatalog.packagedUnitModel(definition.getModelId()).action(action)!=null;}
        catch(IllegalStateException|IllegalArgumentException unavailable){return true;}
    }

    /** MeleeTrackingInit 0x697360 with the weapon's start (+0x19C) and loop (+0x200) actions. */
    private void representSourceMeleeTrackingInit(int slotIndex,boolean startsInLoop){
        String start=sourceWeaponActionName(slotIndex,"lock_on"),loop=sourceWeaponActionName(slotIndex,"dash02");
        if(start==null||loop==null){sourceRetainedRangeClock.invalidate("unbound-MeleeTracking-actions");return;}
        sourceRetainedRangeClock.representMeleeTrackingInit(start,loop,startsInLoop);
    }

    /** The weapon record's action name for this token (its exact binding), or null. */
    @Nullable
    private String sourceWeaponActionName(int slotIndex,String token){
        var definition=getUnitDefinition();
        var weapon=definition==null||token==null?null:definition.getCombatWeapon(slotIndex);
        var slot=attackFSM==null?null:attackFSM.getWeaponSlot(slotIndex);
        if(weapon==null||slot==null||weapon.getSourceWeaponId()!=slot.getSourceWeaponId())return null;
        String action=weapon.getSourceObsAction(token);
        return action==null||action.isBlank()?null:action;
    }

    private void beginSourceJumpAction(Player driver){
        if(driver==null)return;
        var profile=dev.capsulearena.movement.SourceJumpActionTimeline.get(getUnitId());
        var definition=getUnitDefinition();
        var location=definition==null?null:definition.getAnimationLocation(dev.capsulearena.data.AnimationSlot.JUMP_01);
        boolean exact=profile!=null&&profile.supportedClock()&&definition!=null&&location!=null
                &&profile.model().equals(definition.getModelId())
                &&location.getPath().equals((ContentIdentity.root()+"/animations/")+profile.animation()+".ani");
        sourceJumpAction.admit(getUnitId(),driver.getUUID(),exact?profile.sourceControls():null,
                exact?profile.frames():0,dev.capsulearena.movement.SourceMovementAnimationRate.jumpOrTransformRate(
                        getSourceMovementMotionRate(),getSourceMovementAnimationRateBonus()));
        // An exact epoch's writes are followed as it dispatches; any other jump's are not.
        sourceRetainedFollowsJump=exact&&sourceRetainedRangeClock!=null;
        if(!exact&&sourceRetainedRangeClock!=null)sourceRetainedRangeClock.invalidate("unrepresented-Jump-writer");
        sourceJumpTerminalHistory=null;
        sourceJumpActionObservedAirborne=!onGround();
        publishSourceJumpAction();
    }

    private boolean validateSourceJumpAction(Player driver){
        if(!sourceJumpAction.snapshot().available()){publishSourceJumpAction();return false;}
        // A transient external Jump STOP/control writer can outlive the
        // instantaneous gate. Do not regain raw membership merely on release.
        if(isSourceSelectionMoveStopped()||isSourceCombatItemActionActive()
                ||getSpecialAttackPhase()!=SpecialAttackPhase.IDLE||getRushPhase()!=RushRuntime.Phase.IDLE){
            // Their model writers replace the landing's jump_03 at an order this adapter does not own.
            if(sourceJumpAction.landed()){
                sourceJumpAction.invalidate("unmodeled-external-writer-during-landing");publishSourceJumpAction();return false;
            }
            sourceJumpAction.loseStartMembershipProvenance("unmodeled-external-Jump-control-history");
        }
        boolean lost=driver==null||!sourceJumpAction.boundTo(getUnitId(),driver.getUUID())
                ||!isAlive()||!isSourceMatchCombatActive()||getVehicle()!=null
                ||isSourceReactionMovementLocked()||!getTransformAnimationAction().isBlank()
                ||isSourceShipConfigurationAdmitted()||isSourceShipTriggerAdmitted()||isSourceNativeCarrierAdmitted()
                ||(sourceTerrainFlags()&0x1500)!=0;
        if(lost){sourceJumpAction.invalidate("source-jump-owner-or-unrecovered-domain");publishSourceJumpAction();return false;}
        // MC collision supplies the contact of the airborne state's update. It
        // never supplies original D8C or a positive JumpFSM+48 membership assertion.
        // Start continues on contact (6D5850 makes no contact request); the
        // landing and the state 1 it requests have already been decided.
        if(!onGround())sourceJumpActionObservedAirborne=true;
        else if(sourceJumpActionObservedAirborne){
            var jump=sourceJumpAction.snapshot();
            if(jump.current()==dev.capsulearena.movement.SourceJumpActionRuntime.JUMP&&jump.pending()==0){
                if(!applySourceJumpContact(sourceJumpKeyHeld(),"minecraft-landing-edge-end-fsm-unrecovered"))return false;
                if(sourceJumpAction.landed())sourceJumpActionObservedAirborne=false;
            }
        }
        return true;
    }

    /** The held jump key the airborne state's update reads (6D6490 param +0xC). */
    private boolean sourceJumpKeyHeld(){
        return level().isClientSide ? clientSourceJumpInputHeld : isEffectiveNetworkSourceJumpInputHeld();
    }

    /**
     * Ground contact in the airborne state (6D5BB0 -> 6D44B0). A held key or a
     * zero Move +0x29C / Attack +0xB38 leaves the state; the boost, thrust and
     * transform Move states end the epoch in state 1; otherwise the landing is
     * requested with this unit's jump_03 clock. Attack +0xB38 is known only while
     * Attack is Idle (Idle init 0x68D800 writes 1); other Attack states and a retained
     * ranged raw action (its receipts are not in this epoch's list) are not modelled
     * and end the epoch with {@code unknownReason},
     * as before. Returns false when the epoch ended.
     */
    private boolean applySourceJumpContact(boolean jumpHeld,String unknownReason){
        var outcome=dev.capsulearena.movement.SourceJumpLanding.Outcome.STAY;
        if(!jumpHeld){
            var executed=movementFSM.getCurrentState();
            var pending=movementFSM.getPendingSourceState();
            var attack=level().isClientSide?getSyncedAttackFsmState():attackFSM.getCurrentState();
            outcome=dev.capsulearena.movement.SourceJumpLanding.releasedContact(
                    dev.capsulearena.movement.SourceJumpLanding.moveContactFlag(executed.getStateId(),getSourceTransformIndexRaw()),
                    attack==AttackState.IDLE?Boolean.TRUE:null,
                    (pending!=null?pending:executed).getStateId(),sourceTerrainFlags());
        }
        var landing=outcome==dev.capsulearena.movement.SourceJumpLanding.Outcome.LANDING
                &&!isSourceRangedRawRetained()?sourceLandingBinding():null;
        switch(outcome){
            case STAY -> {return true;}
            case LANDING -> {
                if(landing!=null){
                    sourceJumpAction.queueLanding(landing.profile(),landing.inclusiveFrames(),
                            dev.capsulearena.movement.SourceMovementAnimationRate.jumpOrTransformRate(
                                    getSourceMovementMotionRate(),getSourceMovementAnimationRateBonus()));
                    publishSourceJumpAction();return true;
                }
                sourceJumpAction.invalidate(unknownReason);
            }
            case GROUND -> sourceJumpAction.invalidate("source-jump-contact-state-1");
            default -> sourceJumpAction.invalidate(unknownReason);
        }
        publishSourceJumpAction();return false;
    }

    /** This unit's packaged jump_03 (6D6AC0), or null when it is missing, its
     * declared animation differs or it carries an unclocked control. A jump_04
     * one-shot (6D5BB0, on release) still under the landing is reported by BF27B0
     * and ends it, as the runtime models for any retained one-shot. */
    private dev.capsulearena.combat.SourceModelActionCatalog.Binding sourceLandingBinding(){
        var definition=getUnitDefinition();
        var location=definition==null?null:definition.getAnimationLocation(dev.capsulearena.data.AnimationSlot.JUMP_03);
        if(location==null)return null;
        dev.capsulearena.combat.SourceModelActionCatalog catalog;
        try{catalog=dev.capsulearena.combat.SourceModelActionCatalog.packagedUnitModel(definition.getModelId());}
        catch(IllegalStateException|IllegalArgumentException unavailable){return null;}
        var binding=catalog.action("jump_03");
        if(binding==null
                ||!location.getPath().equals((ContentIdentity.root()+"/animations/")+binding.animation()+".ani")
                ||!"jump_03".equals(binding.profile().action())
                ||binding.profile().controls().stream().anyMatch(c->c.type()!=17&&c.type()!=18))return null;
        return binding;
    }

    private void publishSourceJumpAction(){
        if(level().isClientSide)return;
        var kernel=sourceJumpAction.snapshot();
        if(!kernel.available()||sourceJumpTerminalHistory!=null
                &&(sourceJumpTerminalHistory.epoch()!=kernel.epoch()||!sourceJumpTerminalHistory.unit().equals(kernel.unit())
                ||!java.util.Objects.equals(sourceJumpTerminalHistory.driver(),kernel.driver())))sourceJumpTerminalHistory=null;
        if(!kernel.available()&&kernel.equals(sourceJumpLastPublishedKernel))return;
        sourceJumpLastPublishedKernel=kernel;
        var latest=dev.capsulearena.movement.SourceJumpAuthoritySnapshot.fromRuntime(
                kernel,level().getGameTime(),tickCount);
        var samples=sourceJumpPublicationSamples.stream().filter(s->s.unit().equals(latest.unit())
                &&java.util.Objects.equals(s.driver(),latest.driver())&&s.epoch()==latest.epoch()
                &&s.publicationGameTick()==latest.publicationGameTick()).toList();
        entityData.set(SOURCE_JUMP_AUTHORITY,new dev.capsulearena.movement.SourceJumpAuthorityBatch(latest,samples,sourceJumpTerminalHistory).encode());
    }

    private boolean serverJumpGaugeContextEligible(){
        var d=getUnitDefinition();int move=movementFSM==null?0:movementFSM.getCurrentState().getStateId();
        return !level().isClientSide&&isAlive()&&isSourceMatchCombatActive()&&d!=null
                &&d.getSourceMovementProfile()!=null&&d.getType()!=dev.capsulearena.data.UnitType.UNKNOWN
                &&getVehicle()==null&&!isSourceShipConfigurationAdmitted()&&!isSourceShipTriggerAdmitted()
                &&!isSourceNativeCarrierAdmitted()&&getSyncedAttackFsmState()==AttackState.IDLE
                &&getSpecialAttackPhase()==SpecialAttackPhase.IDLE&&getRushPhase()==RushRuntime.Phase.IDLE
                &&!isSourceCombatItemActionActive()&&!isSourceSelectionMoveStopped()&&!isAttackMovementLocked()
                &&getTransformAnimationAction().isBlank()&&!originalGuardInputHeld&&!networkDiveInputHeld
                &&move>=1&&move<=8&&(sourceTerrainFlags()&0x1500)==0;
    }

    /**
     * Check if the jump key is currently held.
     * Only called client-side (guarded by isClientSide check in caller).
     */
    private boolean isJumpKeyDown() {
        return net.minecraft.client.Minecraft.getInstance().options.keyJump.isDown();
    }

    private void invalidateClientFreeJumpGravity(String reason){
        clientFreeJumpGravityAdmitted=false;clientReleasedGravityDisposition=reason;
    }

    /** Source START establishes B4=0; this admission is deliberately lost on
     * every potentially intervening stop/attack/guard/item/transform lifecycle.
     * A new airborne double-jump cannot manufacture that missing provenance.
     * Native carrier planes are not mapped from vanilla passenger semantics. */
    private boolean clientFreeJumpContextEligible(){
        var mc=net.minecraft.client.Minecraft.getInstance();var definition=getUnitDefinition();
        if(!isAlive()||definition==null||definition.getSourceMovementProfile()==null||getVehicle()!=null
                ||isSourceShipConfigurationAdmitted()||isSourceShipTriggerAdmitted()||isSourceNativeCarrierAdmitted()
                ||getSyncedAttackFsmState()!=AttackState.IDLE||getSpecialAttackPhase()!=SpecialAttackPhase.IDLE
                ||getRushPhase()!=RushRuntime.Phase.IDLE||isSourceCombatItemActionActive()||isSourceSelectionMoveStopped()
                ||isAttackMovementLocked()||!getTransformAnimationAction().isBlank()
                ||getMovementState()==STATE_TRANSFORM||mc.options.keyAttack.isDown()||mc.options.keyUse.isDown()
                ||dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.isDown()||dev.capsulearena.client.ClientSetup.SNIPER_SCOPE_KEY.isDown()
                ||dev.capsulearena.client.ClientSetup.ITEM_SHORTCUT_KEY.isDown())return false;
        try{Integer.parseInt(getUnitId());return true;}catch(NumberFormatException error){return false;}
    }

    public boolean isSourceShipConfigurationAdmitted(){return entityData.get(SOURCE_SHIP_CONFIG_ADMITTED);}
    public boolean isSourceShipTriggerAdmitted(){return entityData.get(SOURCE_SHIP_TRIGGER_ADMITTED);}
    public boolean isSourceNativeCarrierAdmitted(){return entityData.get(SOURCE_NATIVE_CARRIER_ADMITTED);}
    /** Current world has no native D88 carrier-plane provider. A future
     * provider must invalidate before attaching one; vanilla passenger status
     * is an additional rejection, never a proof about the original D88 field. */
    public void markSourceNativeCarrierAdmission(){
        entityData.set(SOURCE_NATIVE_CARRIER_ADMITTED,true);invalidateClientFreeJumpGravity("native-carrier-domain-not-admitted");
    }
    /** Monotonic invalidation for this entity lifetime. This is not ship
     * gameplay implementation. A bridge must call it before admitting native
     * type10 configuration or DD8 input; clearing requires a fresh owner. */
    public void markSourceShipControllerAdmission(boolean configuration,boolean trigger){
        if(configuration)entityData.set(SOURCE_SHIP_CONFIG_ADMITTED,true);
        if(trigger)entityData.set(SOURCE_SHIP_TRIGGER_ADMITTED,true);
        if(configuration||trigger)invalidateClientFreeJumpGravity("ship-controller-domain-not-admitted");
    }

    /** Original default physical V input, distinct from Space and Shift. */
    private boolean isDiveKeyDown() {
        return dev.capsulearena.client.ClientSetup.DIVE_KEY.isDown();
    }

    /**
     * Detect double-tap WASD for continuous dash and Q/E for quick lateral dash.
     * <p>
     * Double-tap: same last-primary direction within <30 source updates.
     * Holding another key does not preserve a released primary's boost.
     * <p>
     * Q/E: instant lateral impulse dash (short, fixed duration).
     */
    private void detectDoubleTapDash(Player rider) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        boolean keyForward = mc.options.keyUp.isDown();
        boolean keyBackward = mc.options.keyDown.isDown();
        boolean keyLeft = mc.options.keyLeft.isDown();
        boolean keyRight = mc.options.keyRight.isDown();
        clientDashing = clientDirectionalInput.minecraftPoll(tickCount,
                keyForward, keyBackward, keyRight, keyLeft).boosting();

        // ---- Q/E quick lateral dash ----
        // Q (keyDrop) = dash left, E (keyInventory) = dash right.
        // These are vanilla MC key bindings repurposed while piloting a mech.
        // Their vanilla actions (drop item, open inventory) are suppressed in
        // ClientSetup.onClientTick() via consumeClick(). We use isDown() here
        // which reads the physical key state, unaffected by consumeClick().
        boolean keyDashLeft = mc.options.keyDrop.isDown();
        boolean keyDashRight = mc.options.keyInventory.isDown();

        if (keyDashLeft && !prevKeyQ) {
            clientQuickDashTimer = QUICK_DASH_TICKS;
            clientQuickDashDirection = 4;
        }
        if (keyDashRight && !prevKeyE) {
            clientQuickDashTimer = QUICK_DASH_TICKS;
            clientQuickDashDirection = 3;
        }

        prevKeyQ = keyDashLeft;
        prevKeyE = keyDashRight;
    }

    public dev.capsulearena.movement.SourceDirectionalInput.Sample getClientDirectionalInputSample() {
        return clientDirectionalInput.snapshot();
    }

    // =========================================================================
    // PlayerRideableJumping -- disable charge bar, keep interface for compat
    // =========================================================================

    @Override
    public void onPlayerJump(int jumpPower) {
        // No-op: jump is handled directly via key state in clientTickMovement
    }

    @Override
    public boolean canJump() {
        return false; // Disable charge-jump bar
    }

    @Override
    public void handleStartJump(int jumpPower) {
        // No-op
    }

    @Override
    public void handleStopJump() {
        // No-op
    }

    // =========================================================================
    // Main tick logic
    // =========================================================================

    /**
     * Keep a destroyed unit present for the paired-server repair deadline.
     * The current engine-test profile selects the literal seven-second branch of
     * {@code BattlePilot::CalcRespawnTime}; Feature 17 skill 75008 reduces it by
     * two whole seconds. Explicit source-room carriers instead consume the native
     * per-mode deadline and wait for owner/sequence admission. Whole match rules,
     * source unit-byte producers and map spawn approval remain separate OPEN gates.
     */
    @Override
    protected void tickDeath() {
        if (level().isClientSide) {
            deathTime++;
            return;
        }
        emitSourceDestructionOnce();
        if (!hasSourceRoomBinding() && !sourceBattleRespawnCarrierInvalid) {
            // World survival is not an implicit seven-second practice match.
            // The original detached explosion was published before removal;
            // it never damages Minecraft terrain or ejectees.
            pendingTransformUnitId = null;
            releaseControlledSpecialTargets();
            if (attackFSM != null) attackFSM.releasePilotInputs();
            ejectPassengers();
            remove(RemovalReason.KILLED);
            return;
        }
        if (!isSourceRespawning() && sourceDeathMatchController != null) {
            var activeRoom = sourceDeathMatchController.respawnCarrierFor(this);
            if (activeRoom == null) {
                sourceBattleRespawnCarrierInvalid = true;
                sourceDeathMatchController.close();
                return;
            }
            sourceBattleRespawnRoom = activeRoom;
        }
        if (sourceBattleRespawnCarrierInvalid) {
            entityData.set(SOURCE_RESPAWNING, true);
            entityData.set(SOURCE_RESPAWN_REMAINING_TICKS, 0);
            deathTime++;
            return;
        }
        if (!isSourceRespawning()) {
            int baseSeconds = sourceBattleRespawnRoom == null
                    ? SourceEquipmentSkillRegistry.CURRENT_ENGINE_TEST_RESPAWN_BASE_SECONDS
                    : dev.capsulearena.battle.SourceBattleRespawnRuntime.baseSeconds(sourceBattleRespawnRoom);
            SourceEquipmentSkillRegistry.RespawnCountdownResult countdown =
                    SourceEquipmentSkillRegistry.resolveRespawnCountdown(
                            getSourceEquipmentSkillId(), getHealth(), getMaxHealth(),
                            baseSeconds,
                            sourceBattleRespawnRoom == null
                                    || sourceBattleRespawnRoom.equipmentReductionAllowed());
            int totalTicks = countdown.minecraftTicks();
            if (sourceBattleRespawnRoom != null) {
                long defeatedAt = sourceMapDefeatAt >= 0 ? sourceMapDefeatAt : level().getGameTime();
                var deadline = dev.capsulearena.battle.SourceBattleRespawnRuntime.resolve(
                        sourceBattleRespawnRoom, Math.floorDiv(defeatedAt, 20), countdown.reductionSeconds());
                sourceBattleRespawnDeadlineGameTick = deadline.minecraftDeadlineTick(defeatedAt);
                totalTicks = (int) Math.max(0, sourceBattleRespawnDeadlineGameTick - level().getGameTime());
                sourceBattleAuthorizedRespawnSequence = -1;
            }
            entityData.set(SOURCE_RESPAWNING, true);
            entityData.set(SOURCE_RESPAWN_TOTAL_TICKS, totalTicks);
            entityData.set(SOURCE_RESPAWN_REDUCTION_TICKS,
                    countdown.reductionSeconds()
                            * SourceEquipmentSkillRegistry.SOURCE_RESPAWN_TICKS_PER_SECOND);
            entityData.set(SOURCE_RESPAWN_REMAINING_TICKS, totalTicks);
            entityData.set(SOURCE_RESPAWN_SEQUENCE,
                    entityData.get(SOURCE_RESPAWN_SEQUENCE) + 1);
            pendingTransformUnitId = null;
            clearTransformVisual();
            releaseControlledSpecialTargets();
            setDeltaMovement(Vec3.ZERO);
            CapsuleArena.LOGGER.info(
                    "[Arena respawn] begin entity={} unit={} equipmentSkill={} baseSeconds={} "
                            + "reductionSeconds={} totalTicks={}",
                    getId(), getUnitId(), getSourceEquipmentSkillId(),
                    countdown.baseSeconds(), countdown.reductionSeconds(),
                    totalTicks);
        }
        int remaining = sourceBattleRespawnRoom == null
                ? Math.max(0, getSourceRespawnRemainingTicks() - 1)
                : (int) Math.max(0, sourceBattleRespawnDeadlineGameTick - level().getGameTime());
        if (sourcePendingRespawnAuthority != null && isSourceRespawning()
                && sourcePendingRespawnSequence == getSourceRespawnSequence()) {
            authorizeSourceBattleRespawn(sourcePendingRespawnAuthority,
                    sourcePendingRespawnSequence);
            sourcePendingRespawnAuthority = null;
            sourcePendingRespawnSequence = -1;
        }
        entityData.set(SOURCE_RESPAWN_REMAINING_TICKS, remaining);
        deathTime++;
        if (remaining == 0 && (sourceBattleRespawnRoom == null
                || sourceBattleAuthorizedRespawnSequence == getSourceRespawnSequence())) {
            completeSourceRespawn();
        }
    }

    /** Keep the existing clear -> Wait order, sealing an out-of-tick host
     * lifecycle operation only after both actual writes have completed. */
    private void clearSourceReactionForLifecycle(dev.capsulearena.combat.SourceReactionModelJournal.ClearReason reason){
        boolean standalone=!level().isClientSide&&!sourceWorldMovementTick&&movementFSM.getReactionClock()!=null;
        if(standalone){ensureReactionModelJournal();beginReactionModelPublication();}
        Throwable primary=null;
        try{
            movementFSM.clearReactionClock(reason);movementFSM.waitInit();
            if(standalone)finishReactionModelPublication();
        }catch(RuntimeException|Error failure){primary=failure;throw failure;}
        finally{if(standalone)abortReactionModelPublication(primary);}
    }
    private void completeSourceRespawn() {
        sourceDestructionEmitted = false;
        sourceMapDefeat = false;
        sourceMapDefeatAt = -1;
        sourceBattleAuthorizedRespawnSequence = -1;
        resetSourceModelBaseScale();
        if (!level().isClientSide && isSourceAlternateCombatMode()) {
            // CUnit::Add (0x67A520) refills and then swaps a transformed unit back (0x67ACD4 ->
            // 0x6798F0): a unit respawns in the form its standard bank holds.
            String standard = sourceParkedForm(getUnitId());
            if (!standard.isBlank() && UnitRegistry.getUnit(standard) != null) {
                entityData.set(UNIT_ID, standard);
                entityData.set(SOURCE_ALTERNATE_COMBAT_MODE, false);
                entityData.set(SOURCE_SERVER_FORM_BANK, false);
            }
        }
        // CUnit::Add keeps both weapon banks in place; the fresh banks below take back what it
        // leaves them (SourceWeaponBank.restoreForRespawn).
        SourceWeaponBank standardBefore = null, alternateBefore = null;
        if (!level().isClientSide && sourceWeaponBanks.size() <= 2)
            for (var bank : sourceWeaponBanks.values())
                if (bank.alternate()) alternateBefore = bank; else standardBefore = bank;
        var standardStates = standardBefore == null ? null : standardBefore.snapshot();
        var alternateStates = alternateBefore == null ? null : alternateBefore.snapshot();
        applyUnitStats(true);
        sourcePrimaryShieldCrashed = false;
        sourceAlternateShieldCrashed = false;
        syncAttackRuntimeFlags();
        if (standardBefore != null) restoreSourceWeaponBanksForRespawn(
                standardBefore.formId(), standardStates,
                alternateBefore == null ? null : alternateBefore.formId(), alternateStates);
        dead = false;
        deathTime = 0;
        hurtTime = 0;
        invulnerableTime = 20;
        setPose(Pose.STANDING);
        setDeltaMovement(Vec3.ZERO);
        if (movementFSM != null) clearSourceReactionForLifecycle(dev.capsulearena.combat.SourceReactionModelJournal.ClearReason.MC_RESPAWN);
        entityData.set(REACTION_SOURCE_STAGE, "DONE");
        boostSystem.setBoostGauge(boostSystem.getMaxBoost());
        setBoostGauge(boostSystem.getBoostGauge());
        // MC respawn starts a new action context; native in-place respawn's
        // +30 producer remains a separate source gap (full modes deferred).
        sourceServerHurtRecord.restore(new dev.capsulearena.combat.SourceServerHurtRecord.Snapshot(1,0));
        setCurrentSourceUnitStatus(SourceUnitHurtState.NORMAL);
        entityData.set(SOURCE_RESPAWNING, false);
        entityData.set(SOURCE_RESPAWN_REMAINING_TICKS, 0);
        if (sourceDeathMatchController != null) sourceDeathMatchController.onRespawnCompleted(this);
        CapsuleArena.LOGGER.info(
                "[Arena respawn] complete entity={} unit={} equipmentSkill={} totalTicks={}",
                getId(), getUnitId(), getSourceEquipmentSkillId(),
                getSourceRespawnTotalTicks());
    }

    /** The fresh banks of the forms the two native banks held take back what CUnit::Add leaves
     * them. The original keeps both banks in place, so when the alternate bank held a form other
     * than the standard form's recorded partner (a unit-catalogue chain parks the form it left),
     * that form stays in the alternate bank; its next hop rebuilds over it as any rebased hop. */
    private void restoreSourceWeaponBanksForRespawn(String standardForm,
            java.util.List<SourceWeaponBank.SlotState> standardStates,
            @Nullable String alternateForm, @Nullable java.util.List<SourceWeaponBank.SlotState> alternateStates) {
        SourceWeaponBank standard = null, alternate = null;
        for (var bank : sourceWeaponBanks.values())
            if (bank.alternate()) alternate = bank; else standard = bank;
        if (standard == null || !standard.formId().equals(standardForm)) {
            CapsuleArena.LOGGER.warn("[Arena respawn] standard bank form changed {} -> {}; fresh bank kept",
                    standardForm, standard == null ? "" : standard.formId());
            return;
        }
        if (alternateStates != null && alternateForm != null && !alternateForm.equals(standardForm)
                && (alternate == null || !alternate.formId().equals(alternateForm))) {
            var held = UnitRegistry.getUnit(alternateForm);
            if (held != null) {
                if (alternate != null) sourceWeaponBanks.remove(alternate.formId());
                alternate = createSourceWeaponBank(held, true);
                sourceWeaponBanks.put(alternateForm, alternate);
            }
        }
        boolean pair = alternate != null && alternateStates != null && alternate.formId().equals(alternateForm);
        if (alternateStates != null && !pair)
            CapsuleArena.LOGGER.warn("[Arena respawn] alternate bank form {} no longer registered; fresh bank kept",
                    alternateForm);
        if (!SourceWeaponBank.restoreForRespawn(standard, standardStates,
                pair ? alternate : null, pair ? alternateStates : null,
                weapon -> sourceRespawnLink(weapon.getSourceProfile().specialFeatureId())))
            CapsuleArena.LOGGER.warn("[Arena respawn] bank states did not match their weapons; fresh banks kept");
    }

    /** 0x62BA10 resolves the feature link as a type-0x0C record: the combat items and statuses. */
    static SourceWeaponBank.RespawnLink sourceRespawnLink(int featureId) {
        if (featureId == 0) return SourceWeaponBank.RespawnLink.NONE;
        return SourceWeaponBank.respawnLink(sourceFeatureKind(featureId), featureId);
    }
    /** Kind byte {@code +0xCA} of the type-0x0C record a special-feature id resolves to, or -1. */
    static int sourceFeatureKind(int featureId) {
        var profile = dev.capsulearena.combat.SourceCombatItemRegistry.get(featureId);
        if (profile == null) profile = dev.capsulearena.combat.SourceCombatItemRegistry.getStatusProfile(featureId);
        return profile == null ? -1 : profile.featureRaw();
    }
    /** 0x665CC0 → 0x663E10: the entry's {@code +0x604}, the first slot 0–3 of the base form,
     * else of the transform form, whose weapon marks the entry; -1 when none does. */
    static int sourceTagCarryDeckSlot(String root) {
        int slot = sourceTagCarryFormSlot(UnitRegistry.getUnit(root));
        if (slot >= 0) return slot;
        var definition = SourceWeaponBank.definition(root);
        String partner = definition == null ? null : definition.alternateFormId();
        return partner == null || partner.isBlank() ? -1 : sourceTagCarryFormSlot(UnitRegistry.getUnit(partner));
    }
    private static int sourceTagCarryFormSlot(@Nullable UnitDefinition form) {
        if (form == null) return -1;
        for (int slot = 0; slot < 4; slot++) {
            var weapon = form.getCombatWeapon(slot);
            int featureId = weapon == null ? 0 : weapon.getSourceProfile().specialFeatureId();
            if (featureId != 0 && dev.capsulearena.combat.SourceTagCarryReload.marksDeckEntry(sourceFeatureKind(featureId)))
                return slot;
        }
        return -1;
    }
    /** 0x663970, run by the controller when a tag request is made: {@code +0x2F14}. */
    public void noteSourceTagRequest(String requestedRoot) {
        if (!level().isClientSide) sourceTagCarryRequested = sourceTagCarryDeckSlot(requestedRoot) >= 0;
    }
    /** Read-only view of the weapon-system carry, for tests and diagnostics. */
    public dev.capsulearena.combat.SourceTagCarryReload getSourceTagCarry() { return sourceTagCarry; }
    public boolean isSourceTagCarryRequested() { return sourceTagCarryRequested; }

    private boolean sourceDestructionEmitted;
    private boolean sourceMapDefeat;
    private long sourceMapDefeatAt = -1;
    private Vec3 sourceBattleRespawnVehicleAnchor;
    private java.util.UUID sourceBattleRespawnVehiclePilot;
    private int sourceDestructionSequence;
    public int getSourceDestructionSequence() { return sourceDestructionSequence; }
    private void emitSourceDestructionOnce() {
        if (sourceDestructionEmitted) return;
        sourceDestructionEmitted = true;
        if (sourceMapDefeat && isPracticeBot()) return;
        var definition = getUnitDefinition();
        if (definition == null || definition.getSourceMovementProfile() == null)
            throw new IllegalStateException("destruction requires source unit scale");
        var visual = dev.capsulearena.combat.SourceUnitDestruction.resolve(
                new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(getX(),getY(),getZ()),
                definition.getSourceMovementProfile().unitScaleRaw25B() * getSourceCombatItemModelScale(),
                getSourceSpeedMultiplier());
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntityAndSelf(this,
                new dev.capsulearena.network.UnitDestructionPayload(
                        getId(), getUUID(), sourceDestructionSequence + 1,
                        new Vec3(visual.position().x(),visual.position().y(),visual.position().z()),
                        visual.effectScale(), position(), sourceMapDefeat));
        sourceDestructionSequence++;
    }

    @Override
    public void tick() {
        super.tick();
        if(!level().isClientSide&&!sourceRestoredFormTarget.isBlank()){
            // MC persistence resumes an already accepted delivery, once; it
            // does not recompute SP, emit a new activation or increment its id.
            String target=sourceRestoredFormTarget;sourceRestoredFormTarget="";
            receiveSourceAutomaticForm(target);
        }
        if (level().isClientSide && (!isVehicle() || !isControlledByLocalInstance() || !isAlive())) {
            clearClientOwnerAxisCursor();
            clientOwnerAxisMotionLedger.retireThrough(getOwnerAxisMotionGeneration());
        }
        syncSourceUnitSkillActivation();
        advanceSourceStageRule();
        if (level().isClientSide && !isSourceRespawning()
                && getHealth() > 0.0f && dead) {
            dead = false;
            deathTime = 0;
            setPose(Pose.STANDING);
        }
        if (isSourceRespawning()) return;
        if (!isSourceMatchCombatActive()) { setDeltaMovement(Vec3.ZERO); return; }
        refreshSourceEquipmentActivation();
        refreshSourceEnvironment();
        if (level().isClientSide && clientPullTicks > 0) clientPullTicks--;

        if (this.level().isClientSide) {
            // UNIT_ID defaults to 10001. Setting that same value server-side does
            // not emit a SynchedEntityData change, so load it once the client
            // registry is ready instead of retaining constructor templates.
            if (!getUnitId().equals(appliedUnitDefinitionId)
                    && UnitRegistry.getUnit(getUnitId()) != null) {
                applyUnitStats(false);
            }
        } else {
            serverTick();
        }
    }

    private InputState movementInputFromRider(Player rider, boolean jumpHeld,
                                             boolean jumpEdge, boolean quickDash) {
        return movementInputFromRider(rider, jumpHeld, jumpEdge, quickDash, false);
    }

    private InputState movementInputFromRider(Player rider, boolean jumpHeld,
                                             boolean jumpEdge, boolean quickDash,
                                             boolean firstSourceFrame) {
        if (rider == null) {
            return InputState.NEUTRAL;
        }
        boolean serverSide = !level().isClientSide;
        // Both consumers use the same 00670E10 command direction. MC's rider
        // axes cancel W+S/A+D and lose native held-loop/lateral priority; falling
        // back to them (even for direction 0) reintroduces split control truth.
        int dashDirection = serverSide
                ? (firstSourceFrame ? networkFirstMovementDirection : networkMovementDirection)
                : (firstSourceFrame ? clientDirectionalInput.frameSnapshot().first().direction()
                                    : clientDirectionalInput.snapshot().direction());
        if (!serverSide && quickDash) dashDirection = clientQuickDashDirection;
        boolean boostHeld = serverSide
                ? networkBoostInputHeld : clientDashing;
        boolean dashRequested = serverSide
                ? networkDashInputHeld : quickDash;
        if (isSourceBoostZeroStatusActive()) {
            boostHeld = false;
            dashRequested = false;
        }
        boolean effectiveJumpHeld = serverSide
                ? isEffectiveNetworkSourceJumpInputHeld() : jumpHeld;
        return InputState.fromSourceDirection(
                dashDirection,
                effectiveJumpHeld,
                boostHeld,
                dashRequested,
                originalGuardInputHeld,
                jumpEdge);
    }

    private void tickMovementFsm(InputState input, boolean applyVelocity) {
        tickMovementFsm(input, input, applyVelocity);
    }

    private void tickMovementFsm(InputState first, InputState input, boolean applyVelocity) {
        if(!prepareMovementFsmContext())return;
        float[] headings = level().isClientSide
                ? dev.capsulearena.client.camera.ArenaMouseInputController.consumeMovementHeadings(this) : null;
        Vec3[] stepFacings = headings == null ? null : new Vec3[]{
                movementFacingFromYaw(headings[0]), movementFacingFromYaw(headings[1]), movementFacingFromYaw(headings[2])};
        sourceWorldMovementTick=true;
        Throwable sourceFailure=null;
        try {beginReactionModelPublication();movementFSM.tick(first, input, getBoostGauge(), stepFacings);finishReactionModelPublication();}
        catch(RuntimeException|Error failure){
            sourceFailure=failure;
            try{if(level().isClientSide)sourceJumpAction.invalidate("failed-client-source-scheduler");}
            catch(RuntimeException|Error cleanup){if(cleanup!=failure)failure.addSuppressed(cleanup);}
            throw failure;
        }finally {try{abortReactionModelPublication(sourceFailure);}finally{sourceWorldMovementTick=false;}}
        if (applyVelocity) applyMovementFsmVelocity();
    }

    /** Move's coast on this unit's terrain (SourceTerrainCoast). */
    private dev.capsulearena.movement.FrictionModel.TerrainType sourceTerrainCoast() {
        var movementProfile = getUnitDefinition() == null ? null : getUnitDefinition().getSourceMovementProfile();
        return dev.capsulearena.movement.SourceTerrainCoast.type(sourceTerrainFlags(),
                onGround(), movementProfile == null ? 0 : movementProfile.dashTypeRaw());
    }

    private boolean prepareMovementFsmContext(){
        if(movementFSM==null)return false;
        if(!level().isClientSide&&movementFSM.getCurrentState()==MovementState.TRANSFORM&&sourceTransformNotifications.mode()==2){
            // 6DD900 cancellation dispatches WAIT; TransformRelease retains
            // its commit-on-release contract instead of rolling back a bank.
            movementFSM.waitInit();
        }
        movementFSM.setPosition(this.position());
        // Keep source endpoint velocity separate from Minecraft's drag and
        // displacement carrier. Collision feedback is applied in travel().
        movementFSM.setOnGround(this.onGround());
        movementFSM.setSourceTerrainCoast(sourceTerrainCoast());
        movementFSM.setFacingDirection(movementFacingFromYaw());
        Vec3 flightView = level().isClientSide && isControlledByLocalInstance() && getRiderPlayer() != null
                && SourceTerrainFlags.has(sourceTerrainFlags(), SourceTerrainFlags.FLIGHT)
                ? dev.capsulearena.client.camera.ArenaCameraController.movementView(this) : null;
        boolean runUsesView = flightView != null
                && !dev.capsulearena.movement.SourceObjectContact.at(level(), getBoundingBox());
        movementFSM.setFlightMovementView(flightView, runUsesView);
        movementFSM.setSourceActionStop(isSourceSelectionMoveStopped());
        applySourceAttackStop();
        return true;
    }

    /** Unit-owned source order. Controller replacement during Move cannot
     * continue an old Attack object or use its receipts for the new form. */
    private void tickSourceControllers(InputState first,InputState held,boolean applyVelocity,Runnable afterSourceStep){
        if(!prepareMovementFsmContext()||attackFSM==null)throw new IllegalStateException("missing unit controller");
        boolean[] reactionTravel={false};
        boolean projectileTargetSampled = false;
        sourceWorldMovementTick=true;
        Throwable sourceFailure=null;
        try{
            movementFSM.beginMinecraftTick(first,held,boostSystem.getBoostGauge());
            beginReactionModelPublication();
            for(int step=0;step<3;step++){
                sourceReactionPublicationStep=step+1;
                InputState scriptInput = null;
                if (!level().isClientSide && practiceBotController != null
                        && practiceBotController.usesScriptAi() && !isVehicle()) {
                    applyPracticeBotPlan(practiceBotController.planFor(this));
                    scriptInput = practiceBotMovementInput;
                    movementFSM.setFacingDirection(movementFacingFromYaw());
                }
                var stepInput=scriptInput!=null?scriptInput:step==0?first:held;
                if (!projectileTargetSampled && (attackFSM.getCurrentState() == AttackState.IDLE
                        || attackFSM.getCurrentState() == AttackState.SNIPING)) {
                    samplePilotProjectileTarget();
                    projectileTargetSampled = true;
                }
                sampleSourceChargeShot();
                if(originalPrimaryAttackInputHeld&&originalPrimaryAttackSlot!=SourceCombatItemRegistry.ITEM_ACTION_SLOT
                        &&(getRiderPlayer()!=null||practiceBotController!=null))queueOriginalPrimaryAttackInput();
                var admitted=attackFSM;
                var result=admitted.advanceSourceStep(tickCount,step,index->{
                    setMovementDirection(stepInput.dashDirection);
                    movementFSM.setSourceActionStop(isSourceSelectionMoveStopped());
                    applySourceAttackStop();
                    reactionTravel[0]|=movementFSM.isReactionMovementLocked()||movementFSM.hasPendingReaction()
                            ||movementFSM.getCurrentState()==MovementState.SUPER_BOOST;
                    movementFSM.advanceSourceStep(index,stepInput);
                    reactionTravel[0]|=movementFSM.isReactionMovementLocked()
                            ||movementFSM.getCurrentState()==MovementState.SUPER_BOOST;
                });
                if(result!=AttackFSM.SourceStepOutcome.COMPLETED){
                    var replacement=attackFSM;
                    if(replacement==admitted||replacement.isSourceControllerRetired())
                        throw new IllegalStateException("retired unit controller has no fresh replacement");
                    if(result==AttackFSM.SourceStepOutcome.RETIRED_AFTER_MOVE){
                        if(replacement.advanceReplacementAfterMove(tickCount,step)!=AttackFSM.SourceStepOutcome.COMPLETED)
                            throw new IllegalStateException("re-entrant controller replacement in one source phase");
                    }else replacement.completeReplacementAfterAttack(tickCount,step);
                    if(attackFSM!=replacement||replacement.isSourceControllerRetired())
                        throw new IllegalStateException("replacement tail changed its unit owner");
                }
                afterSourceStep.run();
            }
            movementFSM.endMinecraftTick();
        }catch(RuntimeException|Error failure){
            sourceFailure=failure;
            try{sourceJumpAction.invalidate("failed-unit-source-scheduler");}
            catch(RuntimeException|Error cleanup){if(cleanup!=failure)failure.addSuppressed(cleanup);}
            throw failure;
        }finally{
            try{if(sourceFailure!=null)abortReactionModelPublication(sourceFailure);}
            finally{try{movementFSM.abortMinecraftTick();}finally{sourceWorldMovementTick=false;sourceReactionPublicationStep=0;}}
        }
        try{
            if(applyVelocity||getRiderPlayer()==null&&reactionTravel[0])applyMovementFsmVelocity();
            entityData.set(REACTION_SOURCE_DX,(float)movementFSM.getTickDisplacement().x);
            entityData.set(REACTION_SOURCE_DZ,(float)movementFSM.getTickDisplacement().z);
            entityData.set(REACTION_SOURCE_DY,movementFSM.getCurrentState()==MovementState.SUPER_BOOST
                    ?(float)movementFSM.getTickDisplacement().y:0f);
            networkFirstMovementDirection = networkMovementDirection;
            entityData.set(MOVEMENT_FSM_STATE,movementFSM.getCurrentState().getStateId());
            entityData.set(MOVEMENT_BOOST_DIRECTION,movementFSM.getBoostDirection());
            entityData.set(MOVEMENT_BOOST_END_NO_ANI,movementFSM.isBoostEndNoNewAnimation());
            finishReactionModelPublication();
        }catch(RuntimeException|Error failure){abortReactionModelPublication(failure);throw failure;}
    }

    private void applyMovementFsmVelocity() {
        if (movementFSM == null) {
            return;
        }
        Vec3 fsmVelocity = clientOrdinaryJumpTravelConsumed&&level().isClientSide
                ?movementFSM.getVelocity():movementFSM.getTickDisplacement();
        Vec3 current = this.getDeltaMovement();
        // Jump state 7 (0x6D4980) owns the drag's vertical step.
        boolean drag = movementFSM.getCurrentState() == MovementState.SUPER_BOOST;
        if (!drag && movementFSM.hasFlightMovementView()) pendingCameraMoveY = fsmVelocity.y;
        this.setDeltaMovement(fsmVelocity.x, drag ? fsmVelocity.y : current.y, fsmVelocity.z);
        this.hasImpulse = true;
    }

    private boolean canSampleClientReleasedGravity() {
        return !isSourceShipConfigurationAdmitted() && !isSourceShipTriggerAdmitted()
                && !isSourceNativeCarrierAdmitted();
    }

    private SourceJumpCurve.ReleasedTick clientCompatibilityReleasedTick(int terrain, boolean air) {
        if (air && sourceEnvironment.inWater())
            return SourceJumpCurve.minecraftReleasedTick(clientSourceVerticalStep,
                    clientReleasedGravityContext(movementFSM.getCurrentState().getStateId(), terrain));
        if (clientSourceDiveLatched && (getSourceTransformIndexRaw() == 1
                || SourceTerrainFlags.has(terrain, SourceTerrainFlags.DIVE_ENVIRONMENT)))
            return SourceJumpCurve.minecraftDiveTick(clientSourceVerticalStep, getSourceDiveAccelerationScale(), terrain);
        return SourceJumpCurve.minecraftReleasedTick(clientSourceVerticalStep, getSourceGravityScale(), terrain);
    }

    private SourceJumpCurve.ReleasedContext clientReleasedGravityContext(int moveState, int terrain) {
        int unitId;
        try { unitId = Integer.parseInt(getUnitId()); }
        catch (NumberFormatException ignored) { unitId = 0; }
        return new SourceJumpCurve.ReleasedContext(unitId, getSourceTransformIndexRaw(), moveState,
                sourceEnvironment.inWater(), isSourceSubmerged(),
                getSyncedAttackFsmState() == AttackState.SPECIAL_RUSH_COMBO, false,
                clientSourceDiveLatched, getSourceGravityScale(), getSourceDiveAccelerationScale(), terrain);
    }

    private void applyClientReleasedGravity(float step, double displacement, boolean onGround) {
        clientSourceVerticalStep = onGround && displacement <= 0 ? 0 : step;
        Vec3 velocity = getDeltaMovement();
        setDeltaMovement(velocity.x, displacement, velocity.z);
        hasImpulse = true;
    }

    /** MC counterpart of Move -> Attack -> Jump -> ordinary scene contact.
     * The block/entity/world-border resolver runs on each step's REAL root.
     * Only this admitted free-jump lane consumes travel here; combat axes,
     * carriers, fluid physics and ordinary grounded travel keep their owners. */
    private void advanceClientOrdinaryJumpContact(int index){
        if(index!=++clientOrdinaryJumpContactStep)
            throw new IllegalStateException("ordinary Jump lost its ordered contact step");
        Vec3 total=movementFSM.getTickDisplacement();
        Vec3 horizontal=total.subtract(clientOrdinaryJumpPreviousMove);
        clientOrdinaryJumpPreviousMove=total;
        int terrain=sourceTerrainFlags();
        int dispatchedJump = sourceJumpAction.lastExecutedState();
        boolean startBody = dispatchedJump == dev.capsulearena.movement.SourceJumpActionRuntime.START;
        if (clientOrdinaryJumpHeld && !startBody) {
            if (!clientOrdinaryJumpDefersEntry || index > 1)
                clientOrdinaryJumpVertical = SourceJumpCurve.sourceVerticalStep(++clientOrdinaryJumpFrame,
                        false, getSourceJumpScale());
        } else {
            clientOrdinaryJumpVertical = SourceJumpCurve.sourceReleasedVerticalStep(clientOrdinaryJumpVertical,
                    clientReleasedGravityContext(sourceEffectiveMoveStateId(), terrain));
        }
        clientSourceJumpFrames = Math.min(clientOrdinaryJumpFrame, SourceJumpCurve.SOURCE_FRAME_COUNT);
        Vec3 requested=new Vec3(horizontal.x,
                (double) clientOrdinaryJumpVertical / SourceJumpCurve.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK,horizontal.z);
        var sweep=getBoundingBox().expandTowards(requested).inflate(1.0e-6);
        boolean complete=level().hasChunksAt(net.minecraft.core.BlockPos.containing(sweep.minX,sweep.minY,sweep.minZ),
                net.minecraft.core.BlockPos.containing(sweep.maxX,sweep.maxY,sweep.maxZ));
        Vec3 before=position();
        move(MoverType.SELF,requested);
        clientOrdinaryJumpTravelConsumed=true;
        Vec3 applied=position().subtract(before),endpoint=movementFSM.getVelocity();
        movementFSM.setVelocity(new Vec3(Math.abs(applied.x-requested.x)>1.0e-5?0:endpoint.x,
                endpoint.y,Math.abs(applied.z-requested.z)>1.0e-5?0:endpoint.z));
        movementFSM.setPosition(position());movementFSM.setOnGround(onGround());
        boolean floorContact=requested.y<0&&verticalCollision&&onGround();
        if(verticalCollision)clientOrdinaryJumpVertical=0;
        clientSourceVerticalStep=clientOrdinaryJumpVertical;
        if(sourceJumpAction.snapshot().available()&&!sourceJumpAction.landed()){
            var jump=sourceJumpAction.snapshot();
            if(!complete||(terrain&0x1500)!=0||sourceEnvironment.inWater()||isInLava())
                sourceJumpAction.loseStartMembershipProvenance("ordinary-contact-outside-loaded-free-jump-domain");
            else if(floorContact&&jump.current()==dev.capsulearena.movement.SourceJumpActionRuntime.JUMP&&jump.pending()==0){
                // The airborne state's contact: STAY keeps the ordinary tail; a landing request ends it.
                if(applySourceJumpContact(sourceJumpKeyHeld(),"minecraft-ordinary-jump-ground-contact")
                        &&!sourceJumpAction.landed())
                    sourceJumpAction.finishOrdinaryContact(clientOrdinaryJumpEpoch,clientOrdinaryJumpFirstStep+index-1,false);
            }
            else {
                // While Start plays, its gravity can press the unit against the
                // floor. Only the airborne member can turn contact into a landing.
                sourceJumpAction.finishOrdinaryContact(clientOrdinaryJumpEpoch,clientOrdinaryJumpFirstStep+index-1,false);
            }
        }
        recordSourceControllerPhase(index,"CLIENT_CONTACT");
    }

    private boolean ordinaryJumpDisplayEligible(){
        return isAlive()&&!isSourceRespawning()&&isSourceMatchCombatActive()&&!isSourceReactionMovementLocked()
                &&getVehicle()==null&&!isSourceShipConfigurationAdmitted()&&!isSourceShipTriggerAdmitted()
                &&!isSourceNativeCarrierAdmitted()&&getSyncedAttackFsmState()==AttackState.IDLE
                &&getSpecialAttackPhase()==SpecialAttackPhase.IDLE&&getRushPhase()==RushRuntime.Phase.IDLE
                &&!isSourceCombatItemActionActive()&&!isSourceSelectionMoveStopped()&&!isAttackMovementLocked()
                &&getTransformAnimationAction().isBlank()&&!sourceEnvironment.inWater()&&!isInLava()
                &&(sourceTerrainFlags()&0x1500)==0;
    }
    /** Latest presentation wins independently of the gameplay input queue.
     * This relay deliberately writes NO movement, Jump, gauge or combat state. */
    private void acceptOrdinaryJumpDisplay(dev.capsulearena.network.MovementControlInputPayload input,Player rider){
        var display=input.jumpDisplay();
        if(!display.available()){ordinaryDisplayEpochOpen=false;entityData.set(ORDINARY_JUMP_DISPLAY,"");return;}
        if(!display.driver().equals(rider.getUUID())||!ordinaryJumpDisplayEligible()
                ||!display.unit().equals(getUnitId())||display.actionSequence()!=getCombatActionSequence()
                ||Math.abs(level().getGameTime()-display.capturedTick())>20)return;
        boolean connection=rider==ordinaryDisplayConnection;
        if(connection&&display.pilotEpoch()<ordinaryDisplayPilotEpoch)return;
        boolean binding=connection&&display.driver().equals(ordinaryDisplayRider)&&display.pilotEpoch()==ordinaryDisplayPilotEpoch;
        if(binding&&display.sample()<=ordinaryDisplaySample)return;
        if(!binding||display.jumpEpoch()!=ordinaryDisplayJumpEpoch||!ordinaryDisplayEpochOpen){
            if(input.jumpGauge().phase()!=dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.GROUND_START
                    ||!input.jumpHeld()||!input.jumpEdge()||binding&&display.jumpEpoch()<=ordinaryDisplayJumpEpoch)return;
        }
        ordinaryDisplayRider=display.driver();ordinaryDisplayPilotEpoch=display.pilotEpoch();
        ordinaryDisplayConnection=rider;
        ordinaryDisplayJumpEpoch=display.jumpEpoch();ordinaryDisplaySample=display.sample();ordinaryDisplayEpochOpen=true;
        entityData.set(ORDINARY_JUMP_DISPLAY,display.received(level().getGameTime()).encode());
    }
    public dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot getOrdinaryJumpDisplaySnapshot(){
        String encoded=entityData.get(ORDINARY_JUMP_DISPLAY);
        if(!encoded.equals(ordinaryDisplayEncoded)){
            ordinaryDisplayEncoded=encoded;
            ordinaryDisplayLocalReceiptTick=level().getGameTime();
            try{ordinaryDisplayCache=dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot.decode(encoded);}
            catch(RuntimeException invalid){ordinaryDisplayCache=dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot.unavailable();}
        }
        var display=ordinaryDisplayCache;var rider=getRiderPlayer();
        long age=level().getGameTime()-(level().isClientSide?ordinaryDisplayLocalReceiptTick:display.receivedTick());
        return display.available()&&rider!=null&&display.driver().equals(rider.getUUID())
                &&display.unit().equals(getUnitId())&&display.actionSequence()==getCombatActionSequence()
                &&age>=0&&age<=8&&ordinaryJumpDisplayEligible()?display:
                dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot.unavailable();
    }

    private Vec3 movementFacingFromYaw() {
        return movementFacingFromYaw(this.getYRot());
    }

    private static Vec3 movementFacingFromYaw(float yaw) {
        double yawRadians = Math.toRadians(yaw);
        return new Vec3(-Math.sin(yawRadians), 0.0, Math.cos(yawRadians));
    }

    /**
     * Server-side per-tick logic. Runs every tick when the entity exists on the server.
     * <p>
     * Responsibilities:
     * <ul>
     *   <li>Read rider input (sprint key, hotbar selection, swing state)</li>
     *   <li>Tick the BoostSystem (drain/regen/cooldowns)</li>
     *   <li>Tick the AttackFSM and sync its state to synched data</li>
     *   <li>Push updated boost gauge + movement state to synched data (-> client)</li>
     *   <li>Play movement sounds (step, boost, land)</li>
     * </ul>
     * <p>
     * Note: the server does NOT drive movement physics for ridden entities.
     * The client computes position/velocity in clientTickMovement() and sends
     * it to the server via vehicle movement packets. The server's BoostSystem
     * tracks a parallel state for authoritative boost drain/regen.
     */
    private void serverTick() {
        if(!getOrdinaryJumpDisplaySnapshot().available()){
            entityData.set(ORDINARY_JUMP_DISPLAY,"");
            if(getRiderPlayer()==null||!ordinaryJumpDisplayEligible())ordinaryDisplayEpochOpen=false;
        }
        sourceJumpPublicationSamples.clear();
        if(isAlive()&&sourceServerHurtRecord.consumeWatchdog(sourceServerHurtClock.getAsInt())){
            sourceServerHurtRecoverySequence++;
            setCurrentSourceUnitStatus(SourceUnitHurtState.NORMAL);
        }
        float jumpGaugeBeforeInput=boostSystem.getBoostGauge();serverJumpAdmissionCost=0;
        entityData.set(SOURCE_TRANSFORM_LOCAL_READY_TICKS, Math.min(
                9, getSourceTransformLocalReadyTicks() + 1));
        Player rider = getRiderPlayer();
        refreshOriginalCombatInputOwner();
        if (rider != null) consumeNetworkMovementFrame(rider);
        boolean practiceBot = rider == null && practiceBotController != null
                && practiceBotController.ownsPracticeBot(this) && isSourceMatchCombatActive();
        if (practiceBot && !practiceBotController.usesScriptAi()) applyPracticeBotPlan(practiceBotController.planFor(this));
        else if (!practiceBot) practiceBotMovementInput = InputState.NEUTRAL;

        boolean onGround = this.onGround();
        sourceRegenerationGrounded = onGround;
        // The client sets NoGravity=true when hovering/flying (in clientTickMovement).
        // This flag is synched to the server, so we can detect hover/flight state here
        // without a dedicated synched data field.
        boolean hoverInput = !onGround
                && !networkDiveInputHeld
                && (this.isNoGravity() || isEffectiveNetworkSourceJumpInputHeld());

        if (rider != null) {
            // Original original keys 1/2/3/4 select normal slots and fatal/special.
            int hotbarSlot = rider.getInventory().selected;
            if (hotbarSlot == SourceCombatItemRegistry.ITEM_ACTION_SLOT) {
                entityData.set(SOURCE_COMBAT_ITEM_SELECTED,
                        getSourceCombatItemId() > 0 && getSourceCombatItemRemain() > 0);
            } else if (hotbarSlot >= 0 && hotbarSlot <= 3) {
                entityData.set(SOURCE_COMBAT_ITEM_SELECTED, false);
                if(dev.capsulearena.combat.SourceSniperControl.blocksWeaponSelection(attackFSM.getCurrentState())) {
                    if(hotbarSlot!=getWeaponSlot()) {
                        rider.getInventory().selected=getWeaponSlot();
                        if(rider instanceof net.minecraft.server.level.ServerPlayer player)
                            player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(getWeaponSlot()));
                    }
                } else if (getTransformAnimationAction().isBlank() && hotbarSlot != pendingWeaponSelectionSlot) {
                    attackFSM.trySelectWeapon(hotbarSlot);
                }
            }
        } else {
            serverJumpGaugeBridge.reset();
            networkJumpInputHeld = false;
            networkBoostInputHeld = false;
            networkDashInputHeld = false;
            networkDiveInputHeld = false;
            networkMovementDirection = 0;
            networkFirstMovementDirection = 0;
            networkMovementFrames.clear();
            networkMovementFrameRider = null;
            entityData.set(SOURCE_DIVE_INPUT_HELD, false);
            entityData.set(SOURCE_COMBAT_ITEM_SELECTED, false);
        }

        InputState serverInput = practiceBot ? practiceBotMovementInput : movementInputFromRider(rider, hoverInput, false, false);
        syncSourceSideInputKnowledge();
        serverMovementInput = serverInput;
        serverFirstSourceMovementInput = practiceBot ? serverInput : movementInputFromRider(rider, hoverInput, false, false, true);
        setMovementDirection(serverInput.dashDirection);
        float jumpGaugeBeforeTick=boostSystem.getBoostGauge();
        boostSystem.tickCompatibilityTimers(onGround,hoverInput,!onGround);

        updatePilotAutoLock(rider);
        // Source action 9 is a held input, not a one-shot Minecraft swing edge.
        // Queue it every server tick; Idle turns it into a new command only for
        // a hit-type-2 weapon (0x6BA6D0), the other states read it as before.
        if (rider != null) {
            boolean swinging = rider.swinging;
            if (originalPrimaryAttackInputHeld
                    && originalPrimaryAttackSlot
                    != SourceCombatItemRegistry.ITEM_ACTION_SLOT) {
                queueOriginalPrimaryAttackInput();
            } else if (!originalPrimaryAttackSelectionBound && swinging && !prevSwinging) {
                // Compatibility fallback for a client that has not yet sent the
                // held-control payload.
                startAttack();
            }
            prevSwinging = swinging;

            // Explicit guard is independent of the pilot's auto-lock input.
            if (originalGuardInputHeld && !isSourceGuardInputBlocked()) {
                attackFSM.tryGuard();
            } else {
                attackFSM.tryReleaseGuard();
            }
            // Scope is driven by accepted raw press-edge packets. Releasing
            // or continuing to hold Shift must not produce a transition.
        } else if (practiceBot) {
            if (!practiceBotController.usesScriptAi() && originalPrimaryAttackInputHeld) queueOriginalPrimaryAttackInput();
            attackFSM.tryReleaseGuard();
        }

        tickSourceCombatItemAction();
        tickSourceAmmoReset();
        // Tick the AttackFSM: handles cooldowns, combo chains, guard regen, state transitions.
        // Then write the collapsed attack state to synched data so the client can animate.
        if (attackFSM != null) {
            long ordinaryTimingStart = clientCombatTestsEnabled() ? System.nanoTime() : 0;
            tickSourceControllers(serverFirstSourceMovementInput,serverInput,practiceBot,
                    ()->advanceCompatibilityGaugeStep(onGround,hoverInput));
            if (practiceBot) practiceBotJump.tick(this, practiceBotMovementInput);
            // Phase7 may enter a new action after Phase4's animation sync.
            // Native Init has already issued ChangeAni; publish that committed
            // bridge now, without another timer/input/collision update.
            attackFSM.publishCommittedState();
            setAttackState(mapAttackFsmStateToLegacy(attackFSM.getCurrentState()));
            syncAttackFsmSnapshot();
            if (ordinaryTimingStart != 0)
                dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeTiming(this,
                        "server-attack-and-publish", ordinaryTimingStart, System.nanoTime());
            updateSourceMapTrace();
        }
        if(Boolean.getBoolean("capsulearena.tests.enabled")){
            var frame=serverJumpGaugeBridge.frame();var budget=lastCompatibilityJumpBudget;
            if(sourceJumpGaugeTicks.size()>=192)sourceJumpGaugeTicks.removeFirst();
            sourceJumpGaugeTicks.addLast(new SourceJumpGaugeTick(tickCount,level().getGameTime(),getUnitId(),movementFSM.getCurrentState().getStateId(),
                    frame.sample(),frame.phase().name(),budget!=null,networkJumpInputHeld,onGround,
                    jumpGaugeBeforeInput,serverJumpAdmissionCost,jumpGaugeBeforeTick,budget==null?0:budget.debitPerSourceUpdate(),
                    budget==null?0:budget.regenPerSourceUpdate(),budget!=null&&budget.consumerActive(),
                    budget!=null&&budget.regenerationAllowed(),boostSystem.getBoostGauge(),"compatibility-step-accounting-not-native-gauge"));
        }
        publishSourceJumpAction();
        sourceJumpGroundKnown();

        // Expire statuses after this tick's attack routing. A source duration
        // of one update (Feature 8) must remain queryable by 0x00693F00 for
        // one adapted Minecraft attack update rather than disappearing before
        // the target's FSM can consume it.
        tickSourceCombatItemStatus();

        // Push server-side boost gauge to synched data for client HUD rendering
        setBoostGauge(boostSystem.getBoostGauge());
        updateMovementState();
        updateSourceStealthState();
    }

    private dev.capsulearena.movement.SourceJumpGaugeBudget lastCompatibilityJumpBudget;
    /** Temporary, explicitly unqualified accounting during scheduler migration.
     * Do not call this a native Move/Jump gauge event: contact/B6/B7/feature
     * gates must replace it at their actual state-owned source sites. */
    private void advanceCompatibilityGaugeStep(boolean onGround,boolean hoverInput){
        boolean nativeMove=movementFSM!=null&&movementFSM.didHandleSourceBoostGauge();
        boolean freeStart=movementFSM!=null&&movementFSM.didExecuteSourceBoostStartBody();
        boolean freeEnd=movementFSM!=null&&movementFSM.didExecuteSourceBoostEndBody();
        // A completed Move call owns its budget even when depletion queued BoostEnd.
        boolean sustained=nativeMove||movementFSM!=null&&isSustainedBoostState(movementFSM.getCurrentState());
        boolean side=movementFSM!=null&&movementFSM.didExecuteSourceSideThrustBody();
        var frame=serverJumpGaugeBridge.frame();
        if(frame.available()&&(!serverJumpGaugeContextEligible()||!frame.unit().equals(getUnitId())
                ||frame.actionSequence()!=getCombatActionSequence())){
            serverJumpGaugeBridge.invalidate();frame=serverJumpGaugeBridge.frame();serverJumpGaugeDisposition="intervening-lifecycle";
        }
        boolean sourceOwnsRegeneration = movementFSM != null
                && movementFSM.takeSourceRegeneration() != MovementFSM.SourceRegeneration.UNRESOLVED;
        boolean canUseRegenerationFallback = !sourceOwnsRegeneration && !sustained && !side && !freeStart && !freeEnd;
        boolean flightRegeneration = canUseRegenerationFallback && (sourceTerrainFlags() & 0x1500) != 0;
        boolean contactRegeneration = canUseRegenerationFallback && onGround
                && !isEffectiveNetworkSourceJumpInputHeld()
                && sourceGroundContact() != SourceGaugeRuntime.Truth.NO;
        boolean eligibleHold = frame.available()
                ? frame.consumerActive()
                : hoverInput && isEffectiveNetworkSourceJumpInputHeld() && getRiderPlayer() != null
                    && getSourceAttackJumpHold() == JUMP_HOLD_NONE;
        boolean suppressBoostHover = eligibleHold && effectiveMovementState() == MovementState.BOOST_DASH
                && sourceCustomGaugeInputs.customFeatures().query(16) == SourceGaugeRuntime.Truth.YES;
        // A known START update, including the one that queues air entry, has no P3 call.
        boolean jumpDebit = eligibleHold && !suppressBoostHover
                && sourceJumpAction.continuousGaugeCall() != SourceGaugeRuntime.Truth.NO;
        lastCompatibilityJumpBudget=null;
        var unit = getUnitDefinition();
        Float discount = sourceCustomGaugeInputs.ba8();
        if (unit != null && discount != null && (frame.available() || eligibleHold || flightRegeneration || contactRegeneration)) {
            int mastered = switch (unit.getType()) {case SCISSORS->0;case ROCK->1;case PAPER->2;default->-1;};
            float debit = dev.capsulearena.movement.SourceJumpGaugeBudget.sourceDebit(
                    mastered, boostSystem.getDrainPerSecond() / 60f, discount);
            lastCompatibilityJumpBudget = new dev.capsulearena.movement.SourceJumpGaugeBudget(
                    debit, boostSystem.getRegenPerSecond() / 60f, jumpDebit,
                    !side && (flightRegeneration || contactRegeneration));
        }
        //6D98B0/6D9A70/6D8FE0/6D9910 own no continuous Move debit or regen.
        // P2 was already applied at entry; native P1 APPLIED/NO_WRITE was
        // consumed inside body4. Never replay a generic Move budget over either.
        // The existing, separately derived Jump budget stays unqualified.
        if(side||nativeMove||freeStart||freeEnd){
            if(lastCompatibilityJumpBudget!=null&&lastCompatibilityJumpBudget.consumerActive())
                boostSystem.consume(lastCompatibilityJumpBudget.debitPerSourceUpdate());
            return;
        }
        boostSystem.advanceCompatibilityGaugeStep(hoverInput,!onGround,sustained,lastCompatibilityJumpBudget,
                !flightRegeneration && !contactRegeneration);
    }

    /** Ground contact as the previous tick's move left it: the contact flags 0x6D9090 reads were
     * latched by the previous contact pass, not by a collision inside this tick's steps. */
    private boolean sourceRegenerationGrounded;

    /** 0x6D9090 at the tail of the Move update that just ran. Returns whether it resolved. */
    private boolean sourceMoveTailRegeneration(MovementState executed){
        Integer jump=sourceRegenerationJumpMember(executed);
        if(jump==null)return false;
        // 0x6DE800 leaves before its position step, and before 0x6D9090, while Jump is in
        // START (+0x34) or LANDING (+0x5C).
        if(executed==MovementState.RUN&&(jump==0x34||jump==0x5C))return true;
        Boolean floorContact=sourceFloorSnapContact();
        if(floorContact==null)return false;
        Boolean feature5=getSourceGaugeFeature(5);
        int terrain=sourceTerrainFlags();
        // 0x6D9F40 reaches 0x6D9090 only in its phases 0..2 and not after its status-0xB exit to
        // state 13, which the port does not model; the call writes nothing unless Feature5 clears
        // the gauge or terrain 0x1500 admits the add.
        if(executed==MovementState.KNOCKDOWN&&(!Boolean.FALSE.equals(feature5)||(terrain&0x1500)!=0))return false;
        var pending=movementFSM.getPendingSourceState();
        Integer move=(pending!=null?pending:movementFSM.getCurrentState()).sourceMemberOffset();
        boolean objectContact=dev.capsulearena.movement.SourceObjectContact.at(level(),getBoundingBox());
        var context=new dev.capsulearena.movement.SourceGaugeRuntime.RegenerationContext(
                feature5,terrain,
                sourceRegenerationGrounded&&!objectContact,objectContact,floorContact,
                new dev.capsulearena.movement.SourceGaugeRuntime.Membership(move,jump,
                        dev.capsulearena.movement.SourceJumpAttackGates.attackMember(attackFSM.getCurrentState())),
                // Unit +0xC0C = (float)(BoosterIncrease / 60.0), written by 0x675850.
                (float)(boostSystem.getRegenPerSecond()/60.0));
        var result=dev.capsulearena.movement.SourceGaugeRuntime.regenerate(boostSystem,context);
        if(Boolean.getBoolean("capsulearena.tests.enabled")||sourceControllerPhaseTraceEnabled){
            while(sourceRegenerationEvents.size()>=72)sourceRegenerationEvents.removeFirst();
            sourceRegenerationEvents.addLast(new SourceRegenerationEvent(tickCount,executed,result));
        }
        return result.disposition()!=dev.capsulearena.movement.SourceGaugeRuntime.Disposition.UNRESOLVED;
    }

    /** Effective (pending-first) Jump member offset at a Move tail, where the server knows it:
     * the reaction holds (state 5, +0x70) of a knockdown and of hurt type 3; inside an epoch
     * its own state (GROUND +0x20, START +0x34, JUMP +0x48, LANDING +0x5C); outside one,
     * GROUND or an attack's state-5 hold once the ground is known. Null where it is not known. */
    @Nullable
    private Integer sourceRegenerationJumpMember(MovementState executed){
        if(executed==MovementState.KNOCK_UP||executed==MovementState.KNOCKDOWN_RECOVERY){
            // State 13's update 0x6DA420 queues Move WAIT and Jump GROUND on completion, before
            // its 0x6D9090; until then KnockdownInit's 0x6D4680(0,0) holds Jump in state 5.
            var pending=movementFSM.getPendingSourceState();
            if((pending!=null?pending:movementFSM.getCurrentState())==MovementState.WAIT)return 0x20;
            return isSourceReactionKnockdown()?0x70:null;
        }
        if(executed==MovementState.KNOCKDOWN)return isSourceReactionKnockdown()?0x70:null;
        // HurtInit 0x6DBD90 holds Jump in state 5 for hurt type 3 (0x6D4680(1,1)); an ordinary
        // hurt leaves Jump as it was.
        if(executed==MovementState.HURT&&attackFSM.getCurrentState()==AttackState.SPECIAL_HURT)return 0x70;
        var jump=sourceJumpAction.snapshot();
        if(jump.available()){
            // The contact pass may queue LANDING after the Jump update; on terrain 0x1500 that
            // decides whether RUN reaches 0x6D9090, so the epoch's own state is not enough.
            if((sourceTerrainFlags()&0x1500)!=0)return null;
            return switch(jump.effectiveState()){
                case dev.capsulearena.movement.SourceJumpActionRuntime.GROUND->0x20;
                case dev.capsulearena.movement.SourceJumpActionRuntime.START->0x34;
                case dev.capsulearena.movement.SourceJumpActionRuntime.JUMP->0x48;
                case dev.capsulearena.movement.SourceJumpActionRuntime.LANDING->0x5C;
                default->null;
            };
        }
        if(!sourceJumpGroundKnown())return null;
        return getSourceAttackJumpHold()==JUMP_HOLD_NONE?0x20:0x70;
    }

    /** Unit +0xD8D. Each contact pass clears it with +0xD8C and sets it when it stands a
     * dashType-1 unit on shallow water; here, whether the latest move did. Null without a
     * movement record. */
    @Nullable
    private Boolean sourceFloorSnapContact(){
        var definition=getUnitDefinition();
        var profile=definition==null?null:definition.getSourceMovementProfile();
        if(profile==null)return null;
        if(profile.dashTypeRaw()!=1)return false;
        return sourcePlatformLifted;
    }

    /** Unit +0xD8D as the latest contact pass left it. */
    private boolean sourcePlatformLifted;
    private dev.capsulearena.movement.SourceMapFlight sourceMapFlight;
    private dev.capsulearena.movement.SourceMapFlight.Status sourceMapFlightStatus =
            dev.capsulearena.movement.SourceMapFlight.Status.IDLE;

    public boolean beginSourceMapFlight(dev.capsulearena.battle.SourceAiMatchController owner, Vec3 step, int updates,
                                         @Nullable dev.capsulearena.movement.SourceMapFlight.Arrival arrival) {
        if (level().isClientSide || owner == null || owner != practiceBotController
                || !owner.ownsPracticeBot(this) || !isAlive() || isVehicle() || !isSourceMatchCombatActive()
                || !onGround() || sourceMapFlight != null || isSourceRespawning() || isSourceReactionMovementLocked()
                || isSourceKnockdownAttackBlocked() || isSourceSelectionMoveStopped() || isSourceAttackMoveStopped()
                || getAttackFSM().getCurrentState() != AttackState.IDLE || getAttackFSM().hasPendingSourceOrdinaryRange()
                || isSourceCombatItemActionActive()
                || !getTransformAnimationAction().isBlank()) return false;
        sourceMapFlight = new dev.capsulearena.movement.SourceMapFlight(step, updates, arrival);
        sourceMapFlightStatus = dev.capsulearena.movement.SourceMapFlight.Status.ACTIVE;
        movementFSM.zeroVelocity();
        setDeltaMovement(Vec3.ZERO);
        return true;
    }

    public dev.capsulearena.movement.SourceMapFlight.Status sourceMapFlightStatus() {
        return sourceMapFlightStatus;
    }

    private void advanceSourceMapFlight() {
        for (int i = 0; i < 3; i++) {
            if (!isAlive() || !isSourceMatchCombatActive() || isSourceRespawning() || isSourceReactionMovementLocked()) {
                finishSourceMapFlight(dev.capsulearena.movement.SourceMapFlight.Status.INTERRUPTED);
                return;
            }
            boolean steering = !sourceMapFlight.forcing();
            if (steering && (sourceMapFlight.landingExpired() || (sourceTerrainFlags() & 0x1500) != 0)) {
                finishSourceMapFlight(dev.capsulearena.movement.SourceMapFlight.Status.INTERRUPTED);
                return;
            }
            Vec3 before = position();
            Vec3 step = sourceMapFlight.nextStep(before);
            var sweep = getBoundingBox().expandTowards(step);
            if (!level().hasChunksAt(BlockPos.containing(sweep.minX, sweep.minY, sweep.minZ),
                    BlockPos.containing(sweep.maxX, sweep.maxY, sweep.maxZ))
                    || !level().getWorldBorder().isWithinBounds(sweep)) {
                finishSourceMapFlight(dev.capsulearena.movement.SourceMapFlight.Status.INTERRUPTED);
                return;
            }
            move(MoverType.SELF, step);
            if (steering && step.y < 0 && onGround()) {
                finishSourceMapFlight(sourceMapFlight.arrival().acceptsContact(position())
                        ? dev.capsulearena.movement.SourceMapFlight.Status.COMPLETED
                        : dev.capsulearena.movement.SourceMapFlight.Status.INTERRUPTED);
                return;
            }
            if (position().subtract(before).distanceToSqr(step) > 1e-8) {
                finishSourceMapFlight(dev.capsulearena.movement.SourceMapFlight.Status.INTERRUPTED);
                return;
            }
            if (!sourceMapFlight.forcing()) {
                if (sourceMapFlight.arrival() == null) {
                    finishSourceMapFlight(dev.capsulearena.movement.SourceMapFlight.Status.COMPLETED);
                    return;
                }
                sourceMapFlightStatus = dev.capsulearena.movement.SourceMapFlight.Status.LANDING;
            }
        }
        setDeltaMovement(Vec3.ZERO);
        hasImpulse = true;
    }

    private void finishSourceMapFlight(dev.capsulearena.movement.SourceMapFlight.Status result) {
        sourceMapFlight = null;
        sourceMapFlightStatus = result;
        setDeltaMovement(Vec3.ZERO);
        movementFSM.setPosition(position());
        movementFSM.zeroVelocity();
        hasImpulse = true;
    }

    @Override
    public void move(MoverType type, Vec3 movement){
        if (type==MoverType.SELF && practiceBotController!=null && !level().isClientSide && isSourceMatchCombatActive()) {
            movement=practiceBotController.constrainScriptMotion(this,movement);
        }
        Vec3 before=position();
        super.move(type,movement);
        if(type==MoverType.SELF)sourcePlatformLifted=liftOntoSourcePlatform(before,movement);
    }

    /** The contact pass's water snap: a dashType-1 unit in shallow water is set onto the
     * surface, at its integrated horizontal position, and has surface contact. Unless the held
     * jump curve drives its ascent or Move is boost-dashing, its vertical speed stops there. */
    private boolean liftOntoSourcePlatform(Vec3 before,Vec3 movement){
        var definition=getUnitDefinition();
        var profile=definition==null?null:definition.getSourceMovementProfile();
        if(profile==null||profile.dashTypeRaw()!=1)return false;
        Vec3 after=position();
        Vec3 integrated=new Vec3(before.x+movement.x,after.y,before.z+movement.z);
        AABB box=getBoundingBox().move(integrated.subtract(after));
        if(!dev.capsulearena.movement.SourceWaterVolumes.sample(level(),box,Double.POSITIVE_INFINITY).inside())return false;
        var water=dev.capsulearena.movement.SourceWaterVolumes.sample(level(),box,
                dev.capsulearena.movement.SourceUnitEnvironment.get().water().deepDepthRaw());
        if(water.depthState()!=dev.capsulearena.movement.SourceWaterVolumes.SHALLOW)return false;
        if(!level().noCollision(this,box.move(0.0,water.surfaceY()-box.minY,0.0)))return false;
        setPos(integrated.x,water.surfaceY(),integrated.z);
        boolean heldAscent=level().isClientSide&&clientSourceJumpActive&&!clientSourceJumpReleased;
        if(!heldAscent&&(movementFSM==null||movementFSM.getCurrentState()!=MovementState.BOOST_DASH)){
            setDeltaMovement(getDeltaMovement().x,0.0,getDeltaMovement().z);
            clientSourceVerticalStep=0.0f;
        }
        return true;
    }

    private void updateSourceStealthState() {
        boolean sourceIdle = getMovementState() == STATE_IDLE
                && attackFSM != null && attackFSM.getCurrentState() == AttackState.IDLE;
        int updates = 0;
        if (sourceIdle && sourceCustomMovementLoadout.stealthIdleEnabled()) {
            updates = Math.min(Integer.MAX_VALUE - 3,
                    Math.max(0, entityData.get(SOURCE_STEALTH_IDLE_UPDATES)))
                    + SourceStealthRuntime.SOURCE_UPDATES_PER_MINECRAFT_TICK;
        }
        entityData.set(SOURCE_STEALTH_IDLE_UPDATES, updates);
    }

    /**
     * Server-side: writes the authoritative movement phase to synched data.
     * MovementFSM owns original movement phases; BoostSystem supplies hover, flight,
     * and gauge accounting for the shared movement-state resolver.
     */
    private void updateMovementState() {
        MovementState fsmState = movementFSM != null ? movementFSM.getCurrentState() : null;
        int newState = deriveMovementState(
                isMovingHorizontally(),
                this.onGround(),
                boostSystem.isDashing(),
                boostSystem.isHovering(),
                boostSystem.isInFlight(),
                getSourceJumpActionState()==dev.capsulearena.movement.SourceJumpActionRuntime.START,
                getSourceJumpActionState()==dev.capsulearena.movement.SourceJumpActionRuntime.LANDING,
                fsmState
        );

        if (newState != getMovementState()) {
            animationStartTick = this.tickCount;
        }
        setMovementState(newState);
    }

    /**
     * Checks whether the entity is moving horizontally (for WALK state detection).
     * <p>
     * Uses the stable server-side input snapshot captured in {@link #serverTick()}.
     */
    private boolean isMovingHorizontally() {
        return serverMovementInput.isMoving();
    }

    /** Returns the riding player, or null if no player is riding. Convenience helper. */
    @Nullable
    private Player getRiderPlayer() {
        if (this.getControllingPassenger() instanceof Player player) {
            return player;
        }
        return null;
    }

    // (performAttackDamage removed — damage is now handled by AttackFSM phase 2)

    // =========================================================================
    // Movement/transform runtime bridge
    // =========================================================================

    /** 6798F0 swaps the active +9C4 record with the alternate record. Resolve
     * its literal FC1/provenance from the current id, never the spawn-form id
     * or the renderer's successful node-mask resolution. */
    public dev.capsulearena.client.animation.SourceModelAnimationPartition.Definition getSourceAnimationPartitionDefinition(){
        return dev.capsulearena.client.animation.SourceModelAnimationPartition.definitionForUnit(getUnitId());
    }

    /** Narrow START/pending+48 gate binding only. Unsupported controller/
     * contact history stays UNKNOWN; this does not authorize STOPDELAY. */
    public dev.capsulearena.movement.SourceMovementAnimationWriter.Gates getSourceMovementAnimationGates(){
        var unknown=dev.capsulearena.movement.SourceMovementAnimationWriter.Gates.unknown();
        boolean releasedSpaceJump=!level().isClientSide && sourceWorldMovementTick && isPracticeBot()
                && practiceBotJump.ownsReleasedSpaceJump(this);
        if(!level().isClientSide&&!sourceJumpAction.snapshot().available()
                && (releasedSpaceJump || sourceJumpGroundKnown())){
            // The bound space bot owns the released +0x48 update (0x6D69C0 -> 0x6D4CC0).
            // Ground and its state-5 hold have none of +0x34, +0x48 or +0x5C.
            var no=dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.NO;
            Boolean composite=sourceAttackComposite68d2d0();
            return new dev.capsulearena.movement.SourceMovementAnimationWriter.Gates(no,no,
                    releasedSpaceJump?dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.YES:no,
                    composite==null?dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.UNKNOWN
                            :composite?dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.YES:no,
                    sourceAttackB38(),attackFSM==null?unknown.attack34():attackFSM.isEffectiveSourceOrdinaryRange()
                            ?dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.YES:no,
                    attackFSM!=null&&attackFSM.getCurrentState()==AttackState.RANGE_ATTACK?getSourceRangedInitDirection():-1,
                    getSourceAnimationPartitionDefinition().sourceFlag(),sourceTerrainFlags(),
                    releasedSpaceJump?no:unknown.contactD8c());
        }
        var membership=sourceJump48BeforeMove();
        var yes=dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.YES;
        var no=dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.NO;
        var missing=dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.UNKNOWN;
        // The landing epoch knows its own membership exactly: +0x5C, or +0x20 once requested.
        if(sourceJumpAction.landed()&&sourceJumpAction.sourceUpdateOpen())
            return new dev.capsulearena.movement.SourceMovementAnimationWriter.Gates(no,
                    sourceJumpAction.snapshot().effectiveState()==dev.capsulearena.movement.SourceJumpActionRuntime.LANDING?yes:no,
                    no,unknown.attackComposite68d2d0(),
                    unknown.attackB38(),unknown.attack34(),unknown.attack964Direction(),
                    getSourceAnimationPartitionDefinition().sourceFlag(),unknown.terrainD48(),unknown.contactD8c());
        return new dev.capsulearena.movement.SourceMovementAnimationWriter.Gates(
                membership==dev.capsulearena.movement.SourceGaugeRuntime.Truth.NO?yes:membership==dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES?no:missing,
                membership==dev.capsulearena.movement.SourceGaugeRuntime.Truth.UNKNOWN?missing:no,
                membership==dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES?yes:membership==dev.capsulearena.movement.SourceGaugeRuntime.Truth.NO?no:missing,
                unknown.attackComposite68d2d0(),
                unknown.attackB38(),unknown.attack34(),unknown.attack964Direction(),
                getSourceAnimationPartitionDefinition().sourceFlag(),unknown.terrainD48(),unknown.contactD8c());
    }

    /** Exact before-Move site only. No presentation tuple or MC onGround
     * supplies raw descriptor knowledge. STOP/special/item writers are outside
     * this derived START epoch and cannot inherit its positive membership. */
    private dev.capsulearena.movement.SourceGaugeRuntime.Truth sourceJump48BeforeMove(){
        var unknown=dev.capsulearena.movement.SourceGaugeRuntime.Truth.UNKNOWN;
        // A replicated final Attack tuple cannot prove that no transient
        // authoritative writer ran. Raw membership has no client epoch fence.
        if(level().isClientSide&&(!isControlledByLocalInstance()||!clientOrdinaryJumpContact))return unknown;
        if(!sourceWorldMovementTick||!sourceJumpAction.sourceUpdateOpen())return unknown;
        var rider=getRiderPlayer();
        if(rider==null||!sourceJumpAction.boundTo(getUnitId(),rider.getUUID())
                ||!isAlive()||!isSourceMatchCombatActive()||isSourceReactionMovementLocked()
                ||!getTransformAnimationAction().isBlank()||isSourceSelectionMoveStopped()
                ||attackFSM==null||(level().isClientSide?getSyncedAttackFsmState():attackFSM.getCurrentState())!=AttackState.IDLE
                ||isSourceCombatItemActionActive()||getSpecialAttackPhase()!=SpecialAttackPhase.IDLE
                ||getRushPhase()!=RushRuntime.Phase.IDLE||getVehicle()!=null
                ||isSourceShipConfigurationAdmitted()||isSourceShipTriggerAdmitted()||isSourceNativeCarrierAdmitted())return unknown;
        return sourceJumpAction.jump48MembershipBeforeMove();
    }

    private boolean sourceWorldMovementTick;
    /** Actual unit scheduler step, including Attack before/after MOVE. Not the
     * MovementFSM next step and not a stale diagnostic observation. */
    private int sourceReactionPublicationStep;
    private dev.capsulearena.combat.SourceReactionModelJournal.Producer sourceReactionModelJournal;
    private dev.capsulearena.network.SourceReactionServerPublisher sourceReactionModelPublisher;
    /** Real server MODEL records only. Not spawn/NBT history or client OBS
     * dispatch; transport/world-consumer integration remains a required step. */
    public dev.capsulearena.combat.SourceReactionModelJournal.Batch getLastSourceReactionModelBatch(){
        return sourceReactionModelJournal==null?null:sourceReactionModelJournal.lastBatch();
    }
    private void beginReactionModelPublication(){
        if(!level().isClientSide&&sourceReactionModelJournal!=null){
            sourceReactionModelPublisher.checkFailure();
            if(!sourceReactionModelPublisher.faulted())sourceReactionModelJournal.begin(level().getGameTime(),tickCount);
        }
    }
    private void finishReactionModelPublication(){
        if(level().isClientSide||sourceReactionModelJournal==null||!sourceReactionModelJournal.open())return;
        Throwable primary=null;
        try{sourceReactionModelPublisher.handoff(sourceReactionModelJournal.finish(currentReactionModelFinalState()));}
        catch(RuntimeException|Error failure){primary=failure;throw failure;}
        finally{checkReactionModelPublicationFailure(primary);}
    }
    private void ensureReactionModelJournal(){
        if(sourceReactionModelJournal!=null)return;
        sourceReactionModelJournal=new dev.capsulearena.combat.SourceReactionModelJournal.Producer(getUUID());
        sourceReactionModelPublisher=new dev.capsulearena.network.SourceReactionServerPublisher(this,sourceReactionModelJournal,this::currentReactionModelFinalState);
    }
    @Override public void startSeenByPlayer(net.minecraft.server.level.ServerPlayer player){
        super.startSeenByPlayer(player);ensureReactionModelJournal();sourceReactionModelPublisher.startTracking(player);
    }
    @Override public void stopSeenByPlayer(net.minecraft.server.level.ServerPlayer player){
        if(sourceReactionModelPublisher!=null)sourceReactionModelPublisher.stopTracking(player);super.stopSeenByPlayer(player);
    }
    public long getSourceReactionPublicationHighWater(){return sourceReactionModelPublisher==null?0:sourceReactionModelPublisher.highWater();}
    public boolean isSourceReactionPublicationFaulted(){return sourceReactionModelPublisher!=null&&sourceReactionModelPublisher.faulted();}
    private dev.capsulearena.combat.SourceReactionModelJournal.FinalState currentReactionModelFinalState(){
        var status=getCurrentSourceUnitStatus();
        return sourceReactionModelJournal.finalState(movementFSM.getReactionClock(),getUnitId(),
                status==SourceUnitHurtState.UNKNOWN?null:status.getSourceRaw(),movementFSM.getCurrentState().getStateId());
    }
    private void abortReactionModelPublication(Throwable primary){
        if(level().isClientSide||sourceReactionModelJournal==null)return;
        Throwable reported=primary;
        try{
            if(sourceReactionModelJournal.open())sourceReactionModelPublisher.handoff(sourceReactionModelJournal.abort(currentReactionModelFinalState()));
        }
        catch(RuntimeException|Error cleanup){
            sourceReactionModelJournal.rejectUnpublishable(cleanup);
            if(primary==null){reported=cleanup;throw cleanup;}
            if(cleanup!=primary)primary.addSuppressed(cleanup);
        }finally{checkReactionModelPublicationFailure(reported);}
    }
    private void checkReactionModelPublicationFailure(Throwable primary){
        try{sourceReactionModelPublisher.checkFailure();}
        catch(RuntimeException|Error cleanup){if(primary==null)throw cleanup;if(cleanup!=primary)primary.addSuppressed(cleanup);}
    }
    private int observedSourceStep;
    private long sourceAttackControllerGeneration;
    public long getSourceAttackControllerGeneration(){return sourceAttackControllerGeneration;}
    public record SourceControllerPhase(int minecraftTick,int sourceStep,String phase,long controllerGeneration,
            AttackState attackState,boolean pendingOrdinaryRange,int actionSourceUpdate,
            MovementState moveState,MovementState movePending,Vec3 moveVelocity,Vec3 moveDisplacement,
            double boostFrame,float boostGauge,boolean moveStartBody,boolean moveEndBody,
            dev.capsulearena.movement.SourceJumpActionRuntime.Snapshot jump,
            dev.capsulearena.movement.SourceGaugeRuntime.Truth jump48,
            dev.capsulearena.movement.SourceGaugeRuntime.Truth jump48Candidate,
            dev.capsulearena.movement.SourceGaugeRuntime.Truth endJump48){}
    private final java.util.ArrayDeque<SourceControllerPhase> sourceControllerPhases=new java.util.ArrayDeque<>();
    public record SourceMoveGaugeEvent(int minecraftTick,int sourceStep,String unit,long controllerGeneration,
            int moveMember,Float ba0,Float ba4,Integer d39,int attackBc8,dev.capsulearena.movement.SourceGaugeRuntime.DebitContext context,
            dev.capsulearena.movement.SourceGaugeRuntime.Result result){}
    private final java.util.ArrayDeque<SourceMoveGaugeEvent> sourceMoveGaugeEvents=new java.util.ArrayDeque<>();
    public java.util.List<SourceMoveGaugeEvent> getSourceMoveGaugeEvents(){return java.util.List.copyOf(sourceMoveGaugeEvents);}
    /** One native 0x6D9090 call at a Move tail (test and trace receipts only). */
    public record SourceRegenerationEvent(int minecraftTick,MovementState executed,
            dev.capsulearena.movement.SourceGaugeRuntime.Result result){}
    private final java.util.ArrayDeque<SourceRegenerationEvent> sourceRegenerationEvents=new java.util.ArrayDeque<>();
    public java.util.List<SourceRegenerationEvent> getSourceRegenerationEvents(){return java.util.List.copyOf(sourceRegenerationEvents);}
    private boolean sourceControllerPhaseTraceEnabled;
    /** Opt-in recording only; does not advance or change any controller. */
    public void enableSourceControllerPhaseTraceForGameTest(){sourceControllerPhaseTraceEnabled=true;}
    public void clearSourceControllerPhaseTraceForGameTest(){sourceControllerPhases.clear();}
    public java.util.List<SourceControllerPhase> getSourceControllerPhases(){return java.util.List.copyOf(sourceControllerPhases);}
    private void recordSourceControllerPhase(int sourceStep,String phase){
        recordSourceControllerPhase(sourceStep,phase,sourceAttackControllerGeneration,attackFSM);
    }
    private void recordSourceControllerPhase(int sourceStep,String phase,long generation,AttackFSM observedController){
        if(!sourceControllerPhaseTraceEnabled&&!Boolean.getBoolean("capsulearena.tests.enabled"))return;
        while(sourceControllerPhases.size()>=480)sourceControllerPhases.removeFirst();
        sourceControllerPhases.addLast(new SourceControllerPhase(tickCount,sourceStep,phase,generation,
                level().isClientSide?getSyncedAttackFsmState():observedController.getCurrentState(),observedController.hasPendingSourceOrdinaryRange(),
                observedController.getOwnerAxisActionSourceUpdate(),movementFSM.getCurrentState(),movementFSM.getPendingSourceState(),
                movementFSM.getVelocity(),movementFSM.getTickDisplacement(),movementFSM.getBoostAnimationFrame(),
                boostSystem.getBoostGauge(),movementFSM.didExecuteSourceBoostStartBody(),movementFSM.didExecuteSourceBoostEndBody(),
                sourceJumpAction.snapshot(),sourceJump48BeforeMove(),sourceJumpAction.derivedJump48Candidate(),movementFSM.getBoostEndJump48Membership()));
    }
    private final class UnitMovementRuntimeBridge implements MovementFSM.RuntimeBridge {
        @Override public Vec3 sourcePullAttackerPosition(int attackerId){
            return level().getEntity(attackerId) instanceof UnitEntity attacker && attacker.isAlive() ? attacker.position() : null;
        }
        @Override public void sourcePullStarted(Vec3 direction,int weaponId){
            if(level().isClientSide)return;
            if(Boolean.getBoolean("capsulearena.tests.enabled"))
                CapsuleArena.LOGGER.info("[Arena pull] start unit={} tick={} count={} weapon={}",getId(),tickCount,movementFSM.getPullCount(),weaponId);
            entityData.set(SOURCE_PULL_ATTACKER_ID,movementFSM.getPullAttackerId());
            entityData.set(SOURCE_PULL_WEAPON_ID,weaponId);
        }
        @Override public void sourcePullEnded(){
            if(level().isClientSide)return;
            if(Boolean.getBoolean("capsulearena.tests.enabled"))
                CapsuleArena.LOGGER.info("[Arena pull] end unit={} tick={} count={} next={}",getId(),tickCount,movementFSM.getPullCount(),movementFSM.getPendingSourceState());
            entityData.set(SOURCE_PULL_ATTACKER_ID,-1);
            entityData.set(SOURCE_PULL_WEAPON_ID,0);
        }
        @Override public void beforeSourceUpdate(int step){
            if(!level().isClientSide||!sourceWorldMovementTick)return;
            if(validateSourceJumpAction(getRiderPlayer()))sourceJumpAction.beginSourceUpdate();
            recordSourceControllerPhase(step,"CLIENT_MODEL");
        }
        @Override public dev.capsulearena.movement.SourceGaugeRuntime.Truth boostEndJump48Membership(int step){
            return step>=1&&step<=3?sourceJump48BeforeMove():dev.capsulearena.movement.SourceGaugeRuntime.Truth.UNKNOWN;
        }
        @Override public void sourceReactionModelRequest(String action,boolean knockdown){
            if(level().isClientSide)return;
            // Both inits block the charge at stage 0; Attack's queued Idle clears it in this update.
            sourceChargeShot.reactionInit();
            if(sourceRetainedRangeClock==null)return;
            if(knockdown){sourceRetainedRangeClock.representKnockdown("knockdown_back".equals(action));return;}
            // 0x6DBD90 writes nothing while Attack is in its state 13, 14 or 15.
            if(sourceHurtWriterOpen())sourceRetainedRangeClock.represent("Move-HURT",action,0,1f,.1f,2,false);
            else sourceRetainedRangeClock.invalidate("unresolved-Move-Hurt-writer");
        }
        @Override public void sourceReactionRelease(MovementState state){
            if(!level().isClientSide)sourceChargeShot.reactionRelease();
        }
        @Override public void sourceBoostAnimationRequest(MovementState state,int step){
            if(sourceRetainedRangeClock!=null)representSourceBoostModelRequest(state);
            var definition=getUnitDefinition();
            var location=definition==null?null:definition.getAnimationLocation(
                    dev.capsulearena.data.AnimationSlot.fromId(movementFSM.getAnimationName()));
            if(location!=null&&sourceJumpAction.sourceUpdateOpen()){
                String path=location.getPath();
                sourceJumpAction.replaceOrdinaryBoostAction(path.substring(path.lastIndexOf('/')+1).replace(".ani",""));
            }else sourceJumpAction.loseStartMembershipProvenance("unmodeled-Move-model-writer:"+state+":"+step);
        }
        @Override public void movementAnimationDecision(dev.capsulearena.movement.SourceMovementAnimationWriter.Site site,int step,
                dev.capsulearena.movement.SourceMovementAnimationWriter.Decision decision){
            // A resolved RUN write is replayed with its literal request; an unresolved one
            // leaves the retained model unknown. WAIT's writer is not yet followed: its
            // Jump/Attack/terrain/contact gates are not all known on this side.
            // WAIT init (0x6DA740) with known gates plays its literal request; an unresolved one,
            // or one over a running delayed action, stays unrepresented (the clock cannot recover).
            if(sourceRetainedRangeClock!=null&&!level().isClientSide
                    &&site==dev.capsulearena.movement.SourceMovementAnimationWriter.Site.WAIT_INIT
                    &&decision.request()!=null&&!sourceRetainedRangeClock.selectionLive()){
                var request=decision.request();
                sourceRetainedRangeClock.represent("Move-"+site,request.action(),request.loop(),
                        request.entryRate(),request.blend(),request.command(),request.retainSame());
            }
            if(sourceRetainedRangeClock!=null&&site==dev.capsulearena.movement.SourceMovementAnimationWriter.Site.RUN_UPDATE){
                var request=decision.request();
                if(request!=null)sourceRetainedRangeClock.represent("Move-"+site,request.action(),request.loop(),
                        request.entryRate(),request.blend(),request.command(),request.retainSame());
                else if(decision.disposition()==dev.capsulearena.movement.SourceMovementAnimationWriter.Disposition.UNRESOLVED)
                    sourceRetainedRangeClock.invalidate("unrepresented-Move-RUN-writer:"+decision.reason());
            }
            if(sourceWorldMovementTick&&decision.disposition()!=dev.capsulearena.movement.SourceMovementAnimationWriter.Disposition.NO_WRITE)
                sourceJumpAction.loseStartAnimationProvenance("unmodeled-Move-wrapper-outcome:"+site);
        }
        @Override public float liveBoostEnergy(float buffered){return level().isClientSide?buffered:boostSystem.getBoostGauge();}
        @Override public void onSustainedBoostDepleted() {
            if (level().isClientSide) {
                clientDirectionalInput.finishDepletedBoost();
                clientDashing = false;
            } else {
                boostSystem.setBoostGauge(0);
            }
        }
        @Override public void setTransformMode(boolean targetIsMA){
            if(level().isClientSide)return;
            // 0x6DBB90 (Transform's init) removes the charge's start effect; 0x6D8CE0 blocks the charge.
            stopSourceChargePresentation();sourceChargeShot.transformInit();
        }
        @Override public boolean sideThrustInputsObserved(){return areSourceSideInputsObserved();}
        @Override public boolean moveTailGaugeRegeneration(MovementState executed){
            if(level().isClientSide)return false;
            return sourceMoveTailRegeneration(executed);
        }
        @Override public boolean boostDashUpdateGauge(int sourceStep){
            if(level().isClientSide)return false;
            if(movementFSM.getCurrentState()!=MovementState.BOOST_DASH)
                throw new IllegalStateException("P1 is not owned by executing6DF560");
            var custom=sourceCustomGaugeInputs;
            Integer d39=custom.payloadObserved()&&custom.durationMilliseconds()!=null&&custom.durationMilliseconds()==0
                    ?sourceCustomGaugeLock.latch():null;
            var definition=getUnitDefinition();
            Integer mastered=definition==null?null:switch(definition.getType()){
                case SCISSORS->0;case ROCK->1;case PAPER->2;default->null;
            };
            var pending=movementFSM.getPendingSourceState();
            var membership=new dev.capsulearena.movement.SourceGaugeRuntime.Membership(
                    pending==null?MovementState.BOOST_DASH.sourceMemberOffset():pending.sourceMemberOffset(),null,null);
            var status=getCurrentSourceUnitStatus();
            var context=new dev.capsulearena.movement.SourceGaugeRuntime.DebitContext(
                    status==SourceUnitHurtState.UNKNOWN?null:status.getSourceRaw(),d39,attackFSM.sourceBc8(),getSourceGaugeFeature(6),null,
                    mastered,definition==null?null:boostSystem.getDrainPerSecond()/60f,
                    custom.ba0(),custom.ba4(),custom.ba8(),membership);
            var result=dev.capsulearena.movement.SourceGaugeRuntime.debit(boostSystem,context,true,false,false);
            if(Boolean.getBoolean("capsulearena.tests.enabled")||sourceControllerPhaseTraceEnabled){
                while(sourceMoveGaugeEvents.size()>=72)sourceMoveGaugeEvents.removeFirst();
                sourceMoveGaugeEvents.addLast(new SourceMoveGaugeEvent(tickCount,sourceStep,getUnitId(),
                        sourceAttackControllerGeneration,0x5c,custom.ba0(),custom.ba4(),d39,attackFSM.sourceBc8(),context,result));
            }
            // Explicit residual boundary, not a guessed native debit. Legacy
            // unknowns retain the pre-existing unqualified compatibility lane.
            return result.disposition()!=dev.capsulearena.movement.SourceGaugeRuntime.Disposition.UNRESOLVED;
        }
        @Override public void sideThrustEntryGauge(int sourceStep){
            if(level().isClientSide)return;
            if(movementFSM.getCurrentState()!=MovementState.THRUST_START)
                throw new IllegalStateException("P2 call is not owned by6DB630 entry");
            var custom=sourceCustomGaugeInputs;
            if(!custom.payloadObserved())throw new IllegalStateException("P2 custom payload unobserved");
            // D39 cold/current-zero domain is source-backed. A future positive
            // duration needs its actual start/event/clock adapter before admission.
            Integer d39=custom.durationMilliseconds()!=null&&custom.durationMilliseconds()==0
                    ?sourceCustomGaugeLock.latch():null;
            Boolean feature6=getSourceGaugeFeature(6);
            // Legacy EA0 may remain unobserved. Move+84 still proves theF6
            // cost tautology without manufacturing persistent-bank knowledge.
            var context=new dev.capsulearena.movement.SourceGaugeRuntime.DebitContext(
                    getCurrentSourceUnitStatus().getSourceRaw(),d39,attackFSM.sourceBc8(),feature6,null,
                    null,null,custom.ba0(),custom.ba4(),custom.ba8(),
                    new dev.capsulearena.movement.SourceGaugeRuntime.Membership(0x84,null,null));
            var result=dev.capsulearena.movement.SourceGaugeRuntime.debit(boostSystem,context,false,true,false);
            if(result.disposition()==dev.capsulearena.movement.SourceGaugeRuntime.Disposition.UNRESOLVED)
                throw new IllegalStateException("P2 live source gate unobserved: "+result.reason());
            if(Boolean.getBoolean("capsulearena.tests.enabled")||sourceControllerPhaseTraceEnabled){
                while(sourceMoveGaugeEvents.size()>=72)sourceMoveGaugeEvents.removeFirst();
                sourceMoveGaugeEvents.addLast(new SourceMoveGaugeEvent(tickCount,sourceStep,getUnitId(),
                        sourceAttackControllerGeneration,0x84,custom.ba0(),custom.ba4(),d39,attackFSM.sourceBc8(),context,result));
            }
        }
        @Override
        public int jumpMovementState() {
            var jump = sourceJumpAction.snapshot();
            if (sourceWorldMovementTick && sourceJumpAction.sourceUpdateOpen()) {
                if (jump.effectiveState() == dev.capsulearena.movement.SourceJumpActionRuntime.LANDING
                        && sourceJumpAction.landed())
                    return dev.capsulearena.movement.SourceJumpActionRuntime.LANDING;
                if (jump.effectiveState() == dev.capsulearena.movement.SourceJumpActionRuntime.START
                        && sourceJump48BeforeMove() == SourceGaugeRuntime.Truth.NO)
                    return dev.capsulearena.movement.SourceJumpActionRuntime.START;
            }
            return dev.capsulearena.movement.SourceJumpActionRuntime.UNKNOWN;
        }

        @Override public dev.capsulearena.movement.SourceMovementAnimationWriter.Gates movementAnimationGates(
                dev.capsulearena.movement.SourceMovementAnimationWriter.Site site){
            return getSourceMovementAnimationGates();
        }
        @Override public void afterSourceUpdate(int index,MovementState effectiveState){
            if(!level().isClientSide)recordSourceControllerPhase(index,"MOVE");
            if(level().isClientSide&&sourceWorldMovementTick){
                recordSourceControllerPhase(index,"CLIENT_MOVE");
                // Local prediction observes the replicated Attack tuple here;
                // this is not a second authoritative Attack update. Revalidate
                // after Move before consuming this epoch's Jump receipt.
                if(sourceJumpAction.sourceUpdateOpen()&&validateSourceJumpAction(getRiderPlayer()))
                    sourceJumpAction.finishAfterAttack(sourceJumpKeyHeld(),getSyncedAttackFsmState()==AttackState.IDLE,
                            sourceJumpReleaseWrite(sourceJumpUpdateWritesOpen(sourceEffectiveMoveStateId())));
                recordSourceControllerPhase(index,"CLIENT_JUMP");
                if(clientOrdinaryJumpContact)advanceClientOrdinaryJumpContact(index);
            }
            if(!level().isClientSide||!clientCollectReleasedGravity)return;
            if (index != clientReleasedGravityContexts.size() + 1)
                throw new IllegalStateException("released JUMP lost ordered MOVE receipts");
            clientReleasedGravityContexts.add(clientReleasedGravityContext(sourceEffectiveMoveStateId(), sourceTerrainFlags()));
        }
        @Override public dev.capsulearena.combat.SourceReactionTimeline.Profile reactionAnimationProfile(String action) {
            var profile = dev.capsulearena.combat.SourceReactionTimeline.get(getUnitId(), action);
            if (profile == null && action.equals("knockdown_back"))
                profile = dev.capsulearena.combat.SourceReactionTimeline.get(getUnitId(), "knockdown");
            if (profile == null || !profile.supportedClock())
                throw new IllegalStateException("source reaction has no admitted literal clock: " + getUnitId() + "/" + action);
            return profile;
        }
        @Override public void beginReactionSourceClock(dev.capsulearena.combat.SourceReactionTimeline.Clock clock,
                                                      String requestedAction,int sourceStep) {
            entityData.set(MC_ORDINARY_REACTION_CONTACT, "");
            entityData.set(REACTION_SOURCE_UNIT, getUnitId());
            entityData.set(REACTION_SOURCE_ACTION, clock.profile().action());
            entityData.set(REACTION_SOURCE_START_TICK, level().getGameTime());
            entityData.set(REACTION_SOURCE_SEQUENCE, getSourceReactionSequence() + 1);
            if(movementFSM.isConsumingPendingReaction()&&pendingOrdinaryReactionContact!=null
                    &&pendingOrdinaryReactionVersion==movementFSM.getEnteredReactionRequestVersion())
                bindOrdinaryReactionContact(pendingOrdinaryReactionContact);
            pendingOrdinaryReactionContact=null;
            entityData.set(REACTION_SOURCE_RESUME_UPDATE, -1);
            entityData.set(REACTION_SOURCE_DX, 0f); entityData.set(REACTION_SOURCE_DZ, 0f);
            // HurtInit is not a NORMAL sync: it must not clear an independent
            // status tail/latch or turn command-raw3 into unit-status NORMAL.
            if (clock.knockdown()) setCurrentSourceUnitStatus(SourceUnitHurtState.KNOCKDOWN);
            publishReactionSample(clock.sample());
            if(movementFSM.isConsumingPendingReaction()&&attackFSM!=null)
                attackFSM.commitSourceMovementReaction(clock.knockdown());
            if(dev.capsulearena.combat.SourceCombatEventObservation.watches(getUUID()))
                observeCombatEvent("server-reaction-move-entry",getOrdinaryReactionContact(),java.util.Map.of());
            if(!level().isClientSide){
                // UUID is established before first live activation (including
                // save load); a constructor-random UUID is not retained here.
                ensureReactionModelJournal();
                if(sourceWorldMovementTick&&!sourceReactionModelPublisher.faulted()){
                    if(!sourceReactionModelJournal.open())beginReactionModelPublication();
                    sourceReactionModelJournal.activateInTick(clock,getUnitId(),getSourceReactionSequence(),getOrdinaryReactionContact(),
                            requestedAction,sourceStep,dev.capsulearena.combat.SourceReactionModelJournal.HostAnchor.of(
                                    getX(),getY(),getZ(),getYRot(),getXRot(),getSourceModelBaseScaleRaw()));
                }else sourceReactionModelJournal.activate(clock,getUnitId(),getSourceReactionSequence(),getOrdinaryReactionContact());
            }
        }
        @Override public void reactionSourceClockCleared(dev.capsulearena.combat.SourceReactionTimeline.Clock oldClock,
                dev.capsulearena.combat.SourceReactionModelJournal.ClearReason reason){
            if(level().isClientSide)return;
            ensureReactionModelJournal();if(sourceReactionModelPublisher.faulted())return;
            // The unit scheduler or explicit lifecycle wrapper owns this
            // publication. Never stash an unowned clear into a later tick.
            if(!sourceReactionModelJournal.open())throw new IllegalStateException("host clear has no owning publication");
            sourceReactionModelJournal.clear(oldClock,sourceWorldMovementTick?sourceReactionPublicationStep:0,reason,
                    dev.capsulearena.combat.SourceReactionModelJournal.HostAnchor.of(
                            getX(),getY(),getZ(),getYRot(),getXRot(),getSourceModelBaseScaleRaw()));
        }
        @Override public void publishReactionModelWindow(int sourceStep,dev.capsulearena.combat.SourceReactionTimeline.ModelReceipt receipt){
            // Direct standalone FSM fixtures are not the owning entity's
            // three-substep tick and are deliberately outside this journal.
            if(level().isClientSide||!sourceWorldMovementTick)return;
            if(sourceReactionModelJournal==null)throw new IllegalStateException("reaction MODEL has no activated owner");
            if(sourceReactionModelPublisher.faulted())return;
            sourceReactionModelJournal.append(sourceStep,receipt,dev.capsulearena.combat.SourceReactionModelJournal.HostAnchor.of(
                    getX(),getY(),getZ(),getYRot(),getXRot(),getSourceModelBaseScaleRaw()));
        }
        @Override public boolean reactionStatusUsesTriangleWave() {
            return dev.capsulearena.combat.SourceModelRootOpacityRuntime.usesTriangleWave(getCurrentSourceUnitStatus());
        }
        @Override public void publishReactionSample(dev.capsulearena.combat.SourceReactionTimeline.Sample sample) {
            entityData.set(REACTION_SOURCE_STAGE, sample.stage().name());
            entityData.set(REACTION_SOURCE_UPDATES, sample.updates());
            entityData.set(REACTION_SOURCE_FRAME, sample.frame());
            entityData.set(REACTION_SOURCE_OPACITY_COUNTER, sample.opacityCounter());
            entityData.set(REACTION_SOURCE_RESUME_UPDATE, sample.resumeUpdate());
        }
        @Override public void publishReactionStatusCounter(int counter) {
            entityData.set(REACTION_SOURCE_OPACITY_COUNTER, counter);
        }
        @Override public void requestReactionNormalStatus() {
            // 6D8220 emits only after the independent pre-MOVE tail latch.
            // An action completing or being replaced is not this producer.
            sourceServerHurtRecord.clientNormalRequest();
            setCurrentSourceUnitStatus(SourceUnitHurtState.NORMAL);
        }
        @Override public dev.capsulearena.combat.SourceTransformActionTimeline.Profile transformAnimationProfile(String action) {
            var profile=dev.capsulearena.combat.SourceTransformActionTimeline.get(getTransformSourceUnitId(),action);
            if(profile!=null&&(!profile.action().equals(action)||!profile.target().equals(getTransformTargetUnitId())
                    ||!profile.carrier().equals(getTransformVisualUnitId())))
                throw new IllegalStateException("transform clock lacks exact latched source/target/carrier/action");
            return profile;
        }
        @Override public float transformAnimationInitialRate() {
            return dev.capsulearena.movement.SourceMovementAnimationRate.jumpOrTransformRate(
                    getSourceMovementMotionRate(),getSourceMovementAnimationRateBonus());
        }
        @Override public void beginTransformSourceClock(float rate,int duration,boolean early) {
            entityData.set(TRANSFORM_SOURCE_START_TICK,level().getGameTime());
            entityData.set(TRANSFORM_SOURCE_INITIAL_RATE,rate);
            entityData.set(TRANSFORM_DURATION_TICKS,duration);
            entityData.set(TRANSFORM_COMMIT_TICK,early?0:duration);
            if (!level().isClientSide && sourceRetainedRangeClock != null) {
                String action = getTransformAnimationAction();
                var profile = transformAnimationProfile(action);
                var definition = getUnitDefinition();
                if (profile != null && definition != null && profile.model().equals(definition.getModelId())) {
                    // 6DBB90 requests change_ma after the early swap and change_ms before the late swap.
                    sourceRetainedRangeClock.represent("Move-Transform", action, 0, rate, .1f, 2, false);
                } else {
                    sourceRetainedRangeClock.invalidate("unrepresented-Transform-model");
                }
            }
        }
        @Override public boolean advanceTransformSourceClock() {
            // Request/ChangeAni world tick is frame zero. Explicit in-process
            // FSM stepping denotes the next source update, as in other clocks.
            return !sourceWorldMovementTick || level().getGameTime()>getTransformSourceStartTick();
        }
        @Override public void publishTransformSourceUpdates(int sourceUpdates) {
            if (!level().isClientSide) entityData.set(TRANSFORM_SOURCE_UPDATES, sourceUpdates);
        }
        @Override
        public int movementAnimationTerminalFrame(String action) {
            UnitDefinition definition = getUnitDefinition();
            if (definition == null) throw new IllegalStateException("Boost has no unit definition");
            return dev.capsulearena.movement.SourceMovementAnimationTimeline.terminalFrame(
                    definition.getAnimationLocation(dev.capsulearena.data.AnimationSlot.fromId(action)));
        }

        @Override
        public float movementAnimationPlaybackRate(String action) {
            // The FSM is the producer here; the server sync publication occurs
            // later in this tick, so do not read yesterday's visual state.
            var state=movementFSM.getCurrentState();
            boolean side=state==MovementState.THRUST_START||state==MovementState.THRUST_DASH||state==MovementState.THRUST_END;
            int phase=action.endsWith("_01")?1:action.endsWith("_02")?2:3;
            return dev.capsulearena.movement.SourceMovementAnimationRate.boostRate(
                    getSourceMovementMotionRate(), getSourceMovementAnimationRateBonus(),
                    phase, side);
        }

        @Override
        public void consumeBoostEnergy(float amount) {
            boostSystem.consume(amount);
        }

        @Override
        public void commitTransformTarget() {
            commitPendingTransform();
        }

        @Override
        public void finishTransformVisual() {
            clearTransformVisual();
            sourceTransformNotifications.released();publishSourceTransformNotificationState();
        }
    }

    // =========================================================================
    // AttackFSM runtime bridge
    // =========================================================================

    private final class UnitAttackRuntimeBridge implements AttackFSM.RuntimeBridge {
        private final AttackFSM sourceController;
        private final long controllerGeneration;
        private UnitAttackRuntimeBridge(AttackFSM sourceController){this.sourceController=sourceController;controllerGeneration=sourceAttackControllerGeneration;}
        @Override public void retireAttackSourceUpdate(LivingEntity owner,int tick,int substep){
            if(owner==UnitEntity.this&&!level().isClientSide&&sourceJumpAction.sourceUpdateOpen())
                sourceJumpAction.invalidate("replaced-source-controller");
            if(owner==UnitEntity.this&&!level().isClientSide)recordSourceControllerPhase(substep+1,"RETIRED",controllerGeneration,sourceController);
        }
        @Override public void afterAttackModelSourceUpdate(LivingEntity owner,int tick,int substep){
            if(owner==UnitEntity.this&&!level().isClientSide)recordSourceControllerPhase(substep+1,"MODEL",controllerGeneration,sourceController);
            if(owner==UnitEntity.this&&!level().isClientSide&&dev.capsulearena.combat.SourceCombatEventObservation.watches(getUUID()))
                observeCombatEvent("server-model-phase",getOrdinaryReactionContact(),java.util.Map.of("controllerGeneration",controllerGeneration));
        }
        @Override public void beforeAttackControllerSourceUpdate(LivingEntity owner,int tick,int substep){
            if(owner==UnitEntity.this&&sourceRetainedRangeClock!=null&&!sourceRetainedRangeClock.known())
                sourceController.rejectUnrepresentedRetainedClock(tick);
            // MeleeTrackingUpdate 0x697600 runs in every Attack update of the tracking state.
            if(owner==UnitEntity.this&&!level().isClientSide&&sourceRetainedRangeClock!=null&&attackFSM!=null
                    &&(attackFSM.getCurrentState()==AttackState.LOCK_ON||attackFSM.getCurrentState()==AttackState.MELEE_TRACKING))
                sourceRetainedRangeClock.followMeleeTracking();
            if(owner==UnitEntity.this&&!level().isClientSide)recordSourceControllerPhase(substep+1,"ATTACK",controllerGeneration,sourceController);
        }
        @Override public boolean deferredMovementReactionEntry(){return true;}
        @Override public void requestStateOnlyKnockdown(LivingEntity owner){
            if(owner==UnitEntity.this&&movementFSM!=null){
                sourceJumpAction.loseStartMembershipProvenance("state-only-movement-reaction");
                pendingOrdinaryReactionContact=null;
                movementFSM.requestStateOnlyKnockdown();
            }
        }
        @Override public void admittedVictimCommandInput(LivingEntity owner,Vec3 direction,float speed,int commandHurtTypeRaw){
            if(owner==UnitEntity.this&&movementFSM!=null&&commandHurtTypeRaw>=0){
                sourceJumpAction.loseStartMembershipProvenance("admitted-victim-command");
                movementFSM.writeReactionInput(direction,speed,commandHurtTypeRaw);
            }
        }
        @Override public boolean sourceStepScheduling(){return true;}
        @Override public boolean observedSourceModelSplit(LivingEntity owner){
            return owner==UnitEntity.this && sourceRetainedRangeClock!=null && sourceRetainedRangeClock.known()
                    && sourceRetainedRangeClock.snapshot().raw().split();
        }
        @Override public void abortAttackSourceUpdate(LivingEntity owner,int tick,int substep){
            if(owner==UnitEntity.this&&!level().isClientSide) {
                sourceFlightJumpAir = false;
                sourceJumpAction.invalidate("incomplete-source-controller-phase");
            }
        }
        @Override public void beforeAttackSourceUpdate(LivingEntity owner,int tick,int substep){
            if(owner==UnitEntity.this&&!level().isClientSide&&sourceRetainedRangeClock!=null){
                // A Jump/model writer may invalidate BEFORE this MODEL phase,
                // not only during Move. Retire its cursor before it can consume
                // a stale previous-step receipt; never turn that into a crash.
                if(!sourceRetainedRangeClock.known())sourceController.rejectUnrepresentedRetainedClock(tick);
                sourceRetainedRangeClock.advanceModel();
            }
            if(owner==UnitEntity.this&&!level().isClientSide)observedSourceStep=substep+1;
            if(owner==UnitEntity.this&&!level().isClientSide&&validateSourceJumpAction(getRiderPlayer()))
                sourceJumpAction.beginSourceUpdate();
        }
        @Override public void afterAttackSourceUpdate(LivingEntity owner,int tick,int substep){
            if (owner == UnitEntity.this && !level().isClientSide) advanceSourceFlightJump();
            boolean jumpGrounded=false;
            if(owner==UnitEntity.this&&!level().isClientSide&&sourceJumpAction.sourceUpdateOpen()){
                var beforeJump=sourceJumpAction.snapshot();
                boolean jumpHeld=isEffectiveNetworkSourceJumpInputHeld();
                sourceJumpAction.finishAfterAttack(jumpHeld,sourceController.sourceJumpLoopAllowed(),
                        sourceJumpReleaseWrite(sourceJumpUpdateWritesOpen(sourceEffectiveMoveStateId())));
                // State 1's dispatch ends the epoch (its record is cleared): it ran when it was pending.
                jumpGrounded=beforeJump.pending()==dev.capsulearena.movement.SourceJumpActionRuntime.GROUND;
                representSourceJumpWrites(beforeJump,jumpGrounded?dev.capsulearena.movement.SourceJumpActionRuntime.GROUND
                        :sourceJumpAction.lastExecutedState(),sourceJumpAction.lastReleaseWrite());
                var sample=dev.capsulearena.movement.SourceJumpAuthoritySnapshot.fromRuntime(
                        sourceJumpAction.snapshot(),level().getGameTime(),tickCount);
                sourceJumpPublicationSamples.add(sample);
                if(sourceJumpTerminalHistory==null&&sample.terminalObserved()&&sample.rawStartRetained()
                        &&sample.sourceStep()==sample.firstTerminalSourceStep()){
                    var profile=dev.capsulearena.movement.SourceJumpActionTimeline.get(sample.unit());
                    if(profile!=null&&sample.frame()==profile.frames()-1)sourceJumpTerminalHistory=sample;
                }
                // The server tick publishes one immutable batch after all
                // three source phases. Intermediate samples stay in history.
            }
            // A followed epoch that ends other than through its state 1 leaves the
            // native Jump writes it no longer models unknown.
            if(owner==UnitEntity.this&&!level().isClientSide&&sourceRetainedFollowsJump
                    &&!sourceJumpAction.snapshot().available()&&!jumpGrounded){
                sourceRetainedFollowsJump=false;
                if(sourceRetainedRangeClock!=null)sourceRetainedRangeClock.invalidate("unrepresented-Jump-writer-after-epoch");
            }
            if(owner==UnitEntity.this&&!level().isClientSide)recordSourceControllerPhase(substep+1,"JUMP",controllerGeneration,sourceController);
        }
        @Override public boolean selectedKnockdownBack(LivingEntity owner, boolean suggested) {
            if (owner != UnitEntity.this || movementFSM.getReactionClock() == null) return suggested;
            // One selected ANI owns clock/rendering, including missing-back
            // fallback; camera pitch is not the body-forward selection.
            return movementFSM.getReactionClock().profile().action().equals("knockdown_back");
        }
        @Override public boolean movementReactionLocked(LivingEntity owner) {
            return owner == UnitEntity.this && movementFSM != null && movementFSM.isReactionMovementLocked();
        }
        @Override
        public dev.capsulearena.combat.SourceWeaponNodeScripts.Profile weaponNodeProfile(
                LivingEntity owner, int slot, int weapon) {
            return dev.capsulearena.combat.SourceWeaponNodeScripts.profile(getUnitId(), slot, weapon);
        }
        @Override
        public void beginWeaponNodeScript(LivingEntity owner,
                dev.capsulearena.combat.SourceWeaponNodeScripts.Profile profile) {
            weaponNodeScript.start(profile);
            entityData.set(SOURCE_WEAPON_NODE_SCRIPT,
                    dev.capsulearena.combat.SourceWeaponNodeScripts.encode(weaponNodeScript.snapshot()));
        }
        @Override
        public void weaponNodeScriptEvent(LivingEntity owner, int eventIndex, int slot) {
            var event = weaponNodeScript.event(eventIndex);
            int previous = getWeaponSlot();
            if (event.operation().equals("ChangeWeapon")) {
                // Lua A87310 passes three false flags for these one-argument
                // calls. In a special, native +240 may change while the already
                // executing cinematic keeps its own action/damage carrier.
                // No ordinary swap animation, ammo payment or attack restart.
                setWeaponSlot(event.targetSlot());
                if (previous != getWeaponSlot()) restorePilotWeaponSelection();
            }
            int selected = getWeaponSlot();
            var selectedWeapon = attackFSM.getWeaponSlot(selected);
            weaponNodeScript.append(eventIndex, selected, tickCount, previous != selected,
                    selectedWeapon.getAmmoCurrent(), selectedWeapon.getAmmoMax());
            entityData.set(SOURCE_WEAPON_NODE_SCRIPT,
                    dev.capsulearena.combat.SourceWeaponNodeScripts.encode(weaponNodeScript.snapshot()));
        }
        @Override
        public void advanceInactiveWeaponBanks(LivingEntity owner, int update) {
            if (level().isClientSide || owner != UnitEntity.this) return;
            for (SourceWeaponBank bank : sourceWeaponBanks.values()) {
                if (bank == attackFSM.getWeaponBank()) continue;
                java.util.function.IntToDoubleFunction rate = slot -> resolveSourceBankReloadRate(bank, slot,
                        attackFSM.getCurrentState() == AttackState.SNIPING
                                && attackFSM.getActiveSlot() == slot);
                var carry = bank.alternate() ? null : sourceTagCarry(owner);
                if (carry != null) bank.advanceInactiveStandardWithTagCarry(update, rate, isSourceWeaponReloadInhibited(), carry);
                else bank.advanceInactiveNormalWeapons(update, rate, isSourceWeaponReloadInhibited());
            }
        }
        @Override
        public void advanceSourceItemClock(LivingEntity owner) {
            if (!level().isClientSide && owner == UnitEntity.this) advanceSourceItemSlotClock();
        }
        @Override
        public boolean reloadRoutineSkipped(LivingEntity owner) {
            return owner == UnitEntity.this && movementFSM != null
                    && movementFSM.isEffectiveState(MovementState.TRANSFORM);
        }
        @Override
        public dev.capsulearena.combat.SourceTagCarryReload sourceTagCarry(LivingEntity owner) {
            return !level().isClientSide && owner == UnitEntity.this && sourceTagController() != null
                    ? UnitEntity.this.sourceTagCarry : null;
        }
        @Override
        public boolean knockdownBlocksAttack(LivingEntity owner) {
            return owner == UnitEntity.this && isSourceKnockdownAttackBlocked();
        }
        @Override
        public boolean attackInputReturnsBeforeAttackBranch(LivingEntity owner, int slot) {
            if (owner != UnitEntity.this) return false;
            var weapon = attackFSM.getWeaponSlot(slot);
            if (weapon == null || !weapon.isEnabled()) return false;
            var source = weapon.getSourceProfile();
            return dev.capsulearena.combat.SourceAttackInputGate.returnsBeforeAttackBranch(movementFSM,
                    getSourceJumpActionState(), source.attackStyleRaw(), source.rangeTypeRaw());
        }
        @Override
        public void attackRefused(LivingEntity owner, boolean empty, boolean freshSample) {
            if (owner == UnitEntity.this) sendAttackRefusal(empty, freshSample);
        }
        @Override
        public short rangedCooldownReduction(LivingEntity owner, int rangeTypeRaw) {
            return owner == UnitEntity.this ? sourceRangedCooldownReduction(rangeTypeRaw) : 0;
        }
        @Override
        public boolean unitFeatureActive(LivingEntity owner, int feature) {
            return owner == UnitEntity.this && Boolean.TRUE.equals(getSourceGaugeFeature(feature));
        }
        @Override
        public void afterAttackBranch(LivingEntity owner, int slot) {
            if (level().isClientSide || owner != UnitEntity.this || sourceTagController() == null) return;
            var weapon = attackFSM.getWeaponSlot(slot);
            if (weapon == null || !weapon.isEnabled()) return;
            var source = weapon.getSourceProfile();
            // 6B8DE0 reaches AttackBranch and the arm only for +0x69 != 2; its
            // movement checks already ran before AttackBranch.
            if (source.attackStyleRaw() == 2) return;
            UnitEntity.this.sourceTagCarry.arm(source.specialFeatureId(), weapon.reloadThreshold(),
                    weapon.getAmmoCurrent());
        }
        @Override public boolean guardInputAllowed(LivingEntity owner) { return !isSourceGuardInputBlocked(); }
        @Override public boolean reloadInhibited(LivingEntity owner) { return isSourceWeaponReloadInhibited(); }
        @Override public boolean sourceAmmoConsumptionInhibited(LivingEntity owner, int slotIndex) {
            long flags = getSourceAdmittedActiveFeatureMask();
            // Existing explicit ordinary-player adapter still has no EA0
            // immunity producer. Custom E98 cannot manufacture that immunity.
            return dev.capsulearena.combat.SourceAmmoConsumption.inhibited(flags, 0, slotIndex);
        }
        @Override
        public void destroyExpiredCombatObjects(LivingEntity owner, int currentTick) {
            if (level().isClientSide || owner != UnitEntity.this) return;
            entityData.set(ACTIVE_FUNNEL_COUNT, funnelRuntime.getActiveActorCount(level()));
            entityData.set(ACTIVE_REMOTE_MELEE_COUNT,
                    remoteMeleeRuntime.getActiveActorCount(level()));
            activeFakeFunnelProxyIds.removeIf(entityId -> {
                Entity entity = level().getEntity(entityId);
                return !(entity instanceof ArenaProjectileEntity projectile)
                        || projectile.isRemoved()
                        || !projectile.isSourceFakeFunnelProxy();
            });
            entityData.set(ACTIVE_FAKE_FUNNEL_COUNT,
                    activeFakeFunnelProxyIds.size());
        }

        @Override
        public float resolveMeleeRange(LivingEntity owner, WeaponSlot slot,
                                       int slotIndex, float baseRange) {
            if (owner != UnitEntity.this) return baseRange;
            return Math.max(0.0f,
                    baseRange + getSourceAttackSkillModifiers(slotIndex).minecraftRangeAdd());
        }

        @Override
        public float resolveAttackPlaybackRate(
                LivingEntity owner, WeaponSlot slot, AttackState state,
                int slotIndex, String token, float weaponAttackSpeed) {
            if (owner != UnitEntity.this || slot == null) return weaponAttackSpeed;
            float customRangeMultiplier = slot.getSourceProfile().attackStyleRaw() == 2
                    ? 1.0f
                    : getSourceCustomAttackPlaybackMultiplier(
                            slot.getSourceProfile().rangeTypeRaw());
            return getSourceAttackSkillModifiers(slotIndex)
                    .effectiveOrdinaryPlaybackRate(
                            weaponAttackSpeed, customRangeMultiplier);
        }

        @Override public boolean canAdmitOrdinaryRangeClock(LivingEntity owner,WeaponSlot slot,int slotIndex){
            if(owner!=UnitEntity.this)return true;
            if (slot.getDeliveryKind().requiresNamedMissileFactory()
                    && SourceNamedMissileProfile.forWeapon(slot.getSourceWeaponId()) == null) {
                return refuseRangedClock(getUnitId() + ":" + slot.getSourceWeaponId()
                        + ":missing-named-missile-factory");
            }
            var program=dev.capsulearena.combat.SourceRangedScriptPrograms.get(slot.getSourceProfile().rangedScriptFunction());
            if (program!=null && program.dispatchable() && (program.multiFactoryOnly() || program.mixedFactory())) {
                if (!dev.capsulearena.combat.SourceRangedMultiRuntime.hasProfile(slot.getSourceWeaponId())) {
                    return refuseRangedClock(getUnitId()+":"+slot.getSourceWeaponId()+":missing-multi-factory-profile");
                }
                if (program.mixedFactory()) {
                    for (int selected=0; selected<AttackFSM.WEAPON_SLOT_COUNT; selected++) {
                        var choice=attackFSM.getWeaponSlot(selected);
                        if (choice!=null && choice.isEnabled()
                                && !dev.capsulearena.combat.SourceRangedMultiRuntime.hasProfile(choice.getSourceWeaponId()))
                            return refuseRangedClock(getUnitId()+":"+choice.getSourceWeaponId()+":missing-multi-factory-profile");
                    }
                }
            }
            var definition=getUnitDefinition();
            int terrain = sourceTerrainFlags();
            var decision=dev.capsulearena.client.animation.SourceRangedAnimationSelection.decideOrdinary(
                    definition,definition==null?null:definition.getCombatWeapon(slotIndex),
                    movementFSM.getCurrentState(),getMovementDirection(),sourceRangedJumpMember(terrain),terrain,
                    sourceRangeInitContact(terrain));
            var binding=decision.binding();
            if (decision.disposition() == dev.capsulearena.client.animation.SourceRangedAnimationDecision.Disposition.UNRESOLVED_ACTION_PROFILE) {
                return refuseRangedClock(getUnitId() + ":" + decision.action() + ":unresolved-action-profile");
            }
            if(binding!=null&&binding.hasStopDelays()){
                var retained=sourceRetainedRangeClock==null?null:sourceRetainedRangeClock.canonicalBinding(binding);
                if(retained!=null&&sourceRetainedRangeClock.canAdmit(retained,decision.commandType())){
                    sourceRangedClockAdmissionFailure="";return true;
                }
                return refuseRangedClock(getUnitId()+":"+binding.action()+":unsupported-live-STOPDELAY-owner");
            }
            sourceRangedClockAdmissionFailure="";
            return true;
        }

        @Override public boolean canAdmitRangedSpecialPreparation(LivingEntity owner, WeaponSlot slot, int slotIndex) {
            if (owner != UnitEntity.this) return true;
            var definition = getUnitDefinition();
            if (definition != null && !definition.getSourceWeaponAttachmentNodesForSlot(slotIndex).isEmpty()
                    && !supportsRangedSpecialPreparation(slot, definition)) {
                return refuseRangedClock(getUnitId() + ":" + slot.getSourceWeaponId() + ":unsupported-preparation-clock");
            }
            sourceRangedClockAdmissionFailure = "";
            return true;
        }

        private boolean refuseRangedClock(String reason) {
            if (!reason.equals(sourceRangedClockAdmissionFailure)) {
                CapsuleArena.LOGGER.warn("[Arena action unavailable] {} (input rejected before action costs and state commit)", reason);
            }
            sourceRangedClockAdmissionFailure = reason;
            return false;
        }

        @Override public dev.capsulearena.client.animation.SourceRangedAnimationDecision resolveSourceRangedDecision(
                LivingEntity owner,WeaponSlot slot,int slotIndex){
            if(owner!=UnitEntity.this)return dev.capsulearena.client.animation.SourceRangedAnimationDecision.notApplicable();
            var definition=getUnitDefinition();
            sourceRangedDecision=dev.capsulearena.client.animation.SourceRangedAnimationSelection.decideOrdinary(
                    definition,definition==null?null:definition.getCombatWeapon(slotIndex),
                    getSourceRangedInitMovementState(),getSourceRangedInitDirection(),
                    getSourceRangedInitJumpState(),getSourceRangedInitTerrainFlags(),
                    sourceRangeInitContact(getSourceRangedInitTerrainFlags()));
            entityData.set(RANGED_INIT_DISPOSITION,sourceRangedDecision.disposition().name());
            if(sourceRetainedRangeClock!=null&&sourceRangedDecision.binding()!=null){
                var retained=sourceRetainedRangeClock.canonicalBinding(sourceRangedDecision.binding());
                if(retained!=null)sourceRangedDecision=dev.capsulearena.client.animation.SourceRangedAnimationDecision.play(
                        retained,sourceRangedDecision.animation(),sourceRangedDecision.commandType(),sourceRangedDecision.b39WriterPolicy());
            }
            entityData.set(RANGED_INIT_COMMAND,sourceRangedDecision.commandType());
            return sourceRangedDecision;
        }

        @Override
        public AttackFSM.SourceActionContext resolveSourceActionContext(
                LivingEntity owner, WeaponSlot slot, AttackState state,
                int slotIndex, String token) {
            if (owner != UnitEntity.this || slot == null
                    || state != AttackState.RANGE_ATTACK
                    || !"range_fire".equals(token)) return null;
            var definition = getUnitDefinition();
            var weapon = definition == null ? null
                    : definition.getCombatWeapon(slotIndex);
            if (weapon == null
                    || weapon.getSourceWeaponId() != slot.getSourceWeaponId())
                throw new IllegalStateException(
                        "ordinary RangeInit lost its unit weapon identity");
            var binding=sourceRangedDecision.binding();
            if(binding==null)return null;
            if(!binding.model().equals(definition.getModelId()) || !binding.ownsProfile(binding.profile()))
                throw new IllegalStateException("ordinary RangeInit lost its packaged model binding");
            var profile=binding.profile();
            // No actual wrapper/raw/cache writer ledger is wired here yet.
            // A PLAY/command2 decision is only a selection, not single-slot
            // ownership (ordinary swap01 itself creates an overlay). Do not
            // invent a fresh/reset model or infer retirement from RangeRelease.
            if(profile.hasStopDelays()){
                if(sourceRetainedRangeClock==null||!sourceRetainedRangeClock.canAdmit(binding,sourceRangedDecision.commandType()))
                    throw new IllegalStateException("ordinary RangeInit selected action lacks a tracked retained MODEL owner");
                float rate=resolveAttackPlaybackRate(owner,slot,state,slotIndex,token,slot.getSourceAnimationPlaybackRate(token));
                sourceRetainedRangeClock.admit(binding,sourceRangedDecision.commandType(),rate);
            }else if(sourceRetainedRangeClock!=null)sourceRetainedRangeClock.representRangeInit(binding,sourceRangedDecision.commandType(),
                    resolveAttackPlaybackRate(owner,slot,state,slotIndex,token,slot.getSourceAnimationPlaybackRate(token)));
            // BF27B0 replacement occurs only after all admission checks. A
            // lookup miss or rejected delayed action must not replace Jump.
            sourceJumpAction.replaceRawAction(binding.animation(),false);
            var releases =
                    dev.capsulearena.combat.SourceActionControlRegistry
                            .presentationReleaseFrames(
                                    definition.getModelId(),
                                    binding.action(), binding.animation());
            return new AttackFSM.SourceActionContext(binding,
                    releases.isEmpty() ? -1 : releases.getFirst());
        }

        @Override public boolean ownsSelectedActionDelay(AttackFSM.SourceActionContext context,float rate){
            return context!=null&&sourceRetainedRangeClock!=null&&sourceRetainedRangeClock.owns(context.binding(),rate);
        }
        @Override public dev.capsulearena.combat.SourceOwnerAxisMotionCursor createOwnerAxisMotionClock(
                LivingEntity owner,AttackFSM.SourceActionContext context,dev.capsulearena.combat.SourceActionTiming.Profile profile,
                int frames,float rate){
            if(context!=null&&profile.hasStopDelays()&&ownsSelectedActionDelay(context,rate))
                return sourceRetainedRangeClock.cursor(context.binding(),rate);
            return new dev.capsulearena.combat.SourceOwnerAxisMotionCursor(profile,frames,rate);
        }

        @Override
        public boolean runMeleeHitScan(LivingEntity owner, WeaponSlot slot, int comboIndex,
                                       float damage, float range, int hitCount,
                                       int preferredTargetId) {
            if (level().isClientSide || owner != UnitEntity.this || slot == null) {
                return false;
            }
            resetMeleeHitCacheIfActionChanged();
            boolean contacted = false;

            SourceMeleeCollision.Dimensions dimensions =
                    sourceMeleeCollisionDimensions(slot);
            List<SourceMeleeCollision.Sphere> samples =
                    SourceMeleeCollision.sampleMinecraftTick(
                            new Vec3(xo, yo, zo), position(),
                            movementFacingFromYaw(yRotO), movementFacingFromYaw(), dimensions);
            lastSourceMeleeCollisionDimensions = dimensions;
            lastSourceMeleeCollisionSamples = samples;
            AABB searchBox = SourceMeleeCollision.searchBounds(samples).inflate(
                    SourceMeleeCollision.MAX_CURRENT_TARGET_SPHERE_RADIUS_BLOCKS);

            List<LivingEntity> targets = level().getEntitiesOfClass(
                    LivingEntity.class,
                    searchBox,
                    UnitEntity.this::isValidCombatTarget);
            targets.sort(Comparator
                    .comparingInt((LivingEntity target) -> target.getId() == preferredTargetId ? 0 : 1)
                    .thenComparingDouble(target -> target.distanceToSqr(UnitEntity.this)));

            int remainingHits = Math.max(1, hitCount);
            List<CombatHit> contacts = new ArrayList<>();
            var release=ordinaryShot(slot,java.util.UUID.randomUUID(),dev.capsulearena.combat.OrdinaryShotKey.Origin.MELEE,-1);
            for (LivingEntity target : targets) {
                if (meleeHitEntitiesThisAction.contains(target.getId())) {
                    continue;
                }
                SourceMeleeCollision.Sphere sourceTargetSphere =
                        sourceMeleeTargetSphere(target);
                lastSourceMeleeTargetSphere = sourceTargetSphere;
                lastSourceMeleeTargetSphereEntityId = sourceTargetSphere != null
                        ? target.getId() : -1;
                SourceMeleeCollision.Sphere firstContact = samples.stream().filter(sample -> sourceTargetSphere != null
                        ? sample.intersects(sourceTargetSphere) : sample.intersects(target.getBoundingBox())).findFirst().orElse(null);
                boolean intersects = firstContact != null;
                if (Boolean.getBoolean("capsulearena.tests.enabled")) {
                    CapsuleArena.LOGGER.info("[Arena melee motion] server-hit owner={} tick={} combo={} pos={} target={} targetPos={} samples={} targetSphere={} intersects={}",
                            getId(), tickCount, comboIndex, position(), target.getId(), target.position(), samples, sourceTargetSphere, intersects);
                }
                if (!intersects) {
                    continue;
                }
                float finalDamage = calculateCombatDamage(slot, target, comboIndex);
                // 6B1CF0 copies body-forward and D480 PushDist, not a radial
                // direction or guessed .45 velocity. Shared boundary is 3/40.
                contacts.add(new CombatHit(target, finalDamage, movementFacingFromYaw(),
                        sourceHitPushVelocity(target, slot.getSourceProfile().knockbackRaw(), slot.getHitType()),
                        SourceHitReactionProfile.fromComboContact(slot, comboIndex), true, null,slot,sourceAttackFeedbackSnapshot(),
                        sourceNormalPacketSnapshot(target,slot),firstContact.center(),release==null?null:
                        new dev.capsulearena.combat.OrdinaryContactKey(release,contacts.size()+1L,target.getUUID())));
                meleeHitEntitiesThisAction.add(target.getId());
                contacted = true;
                remainingHits--;
                if (remainingHits <= 0) {
                    break;
                }
            }
            applyCombatHits(contacts);
            return contacted;
        }

        @Override
        public void beginOwnerAxisMotion(LivingEntity owner) {
            if (owner == UnitEntity.this && !level().isClientSide)
                entityData.set(OWNER_AXIS_MOTION_GENERATION, Math.incrementExact(getOwnerAxisMotionGeneration()));
        }

        @Override
        public void applyOwnerAxisMotion(LivingEntity owner, WeaponSlot slot, AttackState state,
                List<dev.capsulearena.combat.SourceActionTiming.Motion> motions,
                int preferredTargetId, int currentTick) {
            if (owner != UnitEntity.this || level().isClientSide || motions.isEmpty()) return;
            if (slot.getDeliveryKind() == WeaponDeliveryKind.WEAPON_ACTION_MOTION)
                sourceWeaponActionMotionAppliedRaw += motions.stream()
                        .mapToDouble(motion -> Math.abs(motion.distanceRaw())).sum();
            // The pilot predicts and authors genuine vehicle packets. Source
            // receipts repair late-snapshot holes without moving it twice.
            if (getRiderPlayer() instanceof net.minecraft.server.level.ServerPlayer pilot) {
                for (var motion : motions)
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(pilot,
                            new dev.capsulearena.network.OwnerAxisMotionPayload(getId(), getUUID(), pilot.getUUID(),
                                    sourceOwnerAxisMotionEvent(motion, state, preferredTargetId)));
                return;
            }
            Vec3 planned = sourceOwnerAxisDisplacement(motions);
            Vec3 permitted = state == AttackState.MELEE_ATTACK
                    ? sweepMeleeOwnerMotion(preferredTargetId, planned) : planned;
            Vec3 before = position();
            move(MoverType.SELF, permitted);
            sourceMeleeOwnerMotionEventCount += motions.size();
            sourceMeleeOwnerMotionRequestedRaw += motions.stream()
                    .mapToDouble(dev.capsulearena.combat.SourceActionTiming.Motion::distanceRaw).sum();
            // ThisEvent changes position, not the recurrence's velocity. Mob
            // travel must never replay a discrete write on the following tick.
            setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
            hasImpulse = true;
            if (Boolean.getBoolean("capsulearena.tests.enabled"))
                CapsuleArena.LOGGER.info("[Arena owner-axis] server owner={} tick={} token={} events={} before={} planned={} permitted={} after={}",
                        getId(), currentTick, attackFSM.getActiveAnimationToken(), motions,
                        before, planned, permitted, position());
        }

        @Override
        public int resolveMeleeTrackingTarget(LivingEntity owner, WeaponSlot slot,
                                              int currentTargetId) {
            if (level().isClientSide || owner != UnitEntity.this || slot == null) return -1;
            double acquisitionRange = meleeAcquisitionRange();
            if (!(acquisitionRange > 0.0)) return -1;
            var rider = getRiderPlayer();
            double effectiveRange;
            if (rider == null) {
                effectiveRange = acquisitionRange;
                LivingEntity unpilotedLock = resolveLockedTarget(effectiveRange);
                if (isSourceAcquisitionTarget(unpilotedLock)) return unpilotedLock.getId();
            } else {
                LivingEntity locked = heldForwardMeleeTarget(pilotAutoLockHeld);
                if (locked != null) return locked.getId();
                effectiveRange = unlockedMeleeAcquisitionRange(slot);
                if (!(effectiveRange > 0.0)) return -1;
            }
            LivingEntity current = resolveLivingEntity(currentTargetId);
            Vec3 bodyForward = movementFacingFromYaw();
            if (isSourceAcquisitionTarget(current)
                    && hasSourceCombatLineOfSight(current)
                    && current.position().subtract(position()).dot(bodyForward) >= 0
                    && distanceToSqr(current) <= effectiveRange * effectiveRange) {
                return currentTargetId;
            }
            LivingEntity acquired = acquireCameraAttackCandidate(effectiveRange, rider);
            return acquired != null ? acquired.getId() : -1;
        }

        @Override
        public boolean allowsOrdinaryMeleeTracking(LivingEntity owner, int targetId) {
            return owner == UnitEntity.this && UnitEntity.this.allowsOrdinaryMeleeTracking(resolveLivingEntity(targetId));
        }

        @Override
        public int resolveSpecialMeleeTrackingTarget(LivingEntity owner, WeaponSlot slot) {
            if (level().isClientSide || owner != UnitEntity.this) return -1;
            if (getRiderPlayer() != null) return resolveMeleeTrackingTarget(owner, slot, -1);
            // A scripted attack uses its explicit lock if one is present.
            // A request without a lock uses the existing direct strike entry.
            LivingEntity target = resolveLockedTarget(meleeAcquisitionRange());
            return isSourceAcquisitionTarget(target) ? target.getId() : -1;
        }

        @Override public void onOrdinaryAttackAccepted(LivingEntity owner,AttackState entry,int slot) {
            if(owner==UnitEntity.this && practiceBotController!=null)
                practiceBotController.onAiOrdinaryAttackAccepted(UnitEntity.this);
        }
        @Override public void onTrackingEntry(LivingEntity owner,WeaponSlot slot,long entry,int target) {
            if(owner==UnitEntity.this && practiceBotController!=null)
                practiceBotController.onAiTrackingEntry(UnitEntity.this,slot,entry,
                        resolveLivingEntity(target) instanceof UnitEntity unit?unit:null);
        }
        @Override public void onTrackingExit(LivingEntity owner,AttackState next) {
            if(owner==UnitEntity.this && practiceBotController!=null)
                practiceBotController.onAiTrackingExit(UnitEntity.this,next);
        }
        @Override public AttackFSM.TrackingInput trackingInput(LivingEntity owner,WeaponSlot slot,long entry,
                                                                int target,boolean conflictingSelection) {
            if(owner==UnitEntity.this && practiceBotController!=null)
                return practiceBotController.aiTrackingInput(UnitEntity.this,slot,entry,
                        resolveLivingEntity(target) instanceof UnitEntity unit?unit:null,conflictingSelection);
            return AttackFSM.TrackingInput.FOLLOW;
        }

        @Override
        public boolean updateMeleeTracking(LivingEntity owner, WeaponSlot slot,
                                           AttackState state, int targetEntityId,
                                           int currentTick, boolean moveStep,
                                           boolean startPhaseTurn) {
            if (level().isClientSide || owner != UnitEntity.this
                    || (state != AttackState.LOCK_ON
                    && state != AttackState.MELEE_TRACKING) || slot == null) return false;
            LivingEntity candidate = resolveLivingEntity(targetEntityId);
            LivingEntity target = isValidCombatTarget(candidate) ? candidate : null;
            if (sourceMeleeTrackingRuntimeState != state) {
                // Tracking keeps Move's velocity from LOCK_ON's start phase; a direct
                // loop entry (from a forward BoostDash) takes it from the dash.
                AttackState previousTracking = sourceMeleeTrackingRuntimeState;
                sourceMeleeTrackingRuntimeState = state;
                if (previousTracking != AttackState.LOCK_ON) {
                    // MeleeTrackingInit 0x697360 clears +0x214 and, through 0x6D6FB0(0),
                    // Move's input (+0x1F0); Move keeps its velocity.
                    sourceMeleeTrackingVelocity =
                            SourceMeleeTrackingRuntime.sourceVelocityFromMinecraft(
                                    getDeltaMovement().x, getDeltaMovement().z);
                    sourceMeleeTrackingTravelled = 0.0;
                    sourceMeleeTrackingPendingInput = 0.0;
                    sourceMeleeTrackingHeightDifference = 0.0;
                }
            }
            Vec3 planned = Vec3.ZERO;
            if (moveStep) {
                // Move updates (0x6D9280) before Attack, with the input written last update.
                Vec3 facing = movementFacingFromYaw();
                sourceMeleeTrackingVelocity = SourceMeleeTrackingRuntime.stepVelocity(
                        sourceMeleeTrackingVelocity,
                        new SourceMeleeTrackingRuntime.Horizontal(facing.x, facing.z),
                        sourceMeleeTrackingPendingInput,
                        SourceMeleeTrackingRuntime.coastFactor(sourceTerrainCoast()));
                SourceMeleeTrackingRuntime.Horizontal step =
                        SourceMeleeTrackingRuntime.displacementBlocks(sourceMeleeTrackingVelocity);
                planned = new Vec3(step.x(), 0.0, step.z());
            }
            if (startPhaseTurn && target != null) {
                // The start action's receipt turns the unit at most 15 degrees toward the target.
                Vec3 offset = target.position().subtract(position());
                setYRot(SourceMeleeTrackingRuntime.turnToward(getYRot(),
                        SourceMeleeTrackingRuntime.yawToward(
                                new SourceMeleeTrackingRuntime.Horizontal(offset.x, offset.z)), 1));
            }
            if (state == AttackState.MELEE_TRACKING) {
                // The loop body: the travel (+0x214, loop only) adds Move's speed, the input
                // for Move's next update is written, and the height closes by one step.
                UnitDefinition definition = getUnitDefinition();
                sourceMeleeTrackingTravelled += sourceMeleeTrackingVelocity.length();
                sourceMeleeTrackingPendingInput = definition != null
                        ? SourceMeleeTrackingRuntime.sourceInputPerUpdate(
                                definition.getSourceMovementProfile(), slot.getSourceProfile())
                        : 0.0;
                // 697A37 updates +0x960 only when the original target resolves.
                if (target != null) sourceMeleeTrackingHeightDifference = target.getY() - getY();
                planned = planned.add(0.0, SourceMeleeTrackingRuntime.verticalStepBlocksForDifference(
                        sourceMeleeTrackingHeightDifference), 0.0);
            }
            MeleeTrackingSweep targetSweep = state == AttackState.MELEE_TRACKING && target != null
                    ? sweepMeleeTrackingContact(target, planned)
                    : new MeleeTrackingSweep(planned, false);
            planned = targetSweep.displacement();
            Vec3 before = position();
            move(MoverType.SELF, planned);
            Vec3 actual = position().subtract(before);
            // OBS owner-axis events are discrete transforms. Carrying the last
            // displacement into Mob.travel integrates it a second time with
            // Minecraft friction (the observed -1.4698775 extra blocks).
            setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
            hasImpulse = true;
            boolean collided = actual.distanceToSqr(planned) > 1.0E-8;
            if (Boolean.getBoolean("capsulearena.tests.enabled")) {
                CapsuleArena.LOGGER.info("[Arena melee motion] server-track owner={} tick={} state={} before={} planned={} after={} target={} targetPos={} contact={} collided={}",
                        getId(), tickCount, state, before, planned, position(), targetEntityId,
                        target == null ? null : target.position(), targetSweep.targetContact(), collided);
            }
            float distanceLimit = slot.getSourceProfile().rangeRaw()
                    * sourceCustomMovementLoadout.meleeTrackingRangeMultiplier();
            return state == AttackState.MELEE_TRACKING
                    && (targetSweep.targetContact() || collided || sourceMeleeTrackingTravelled > distanceLimit);
        }

        @Override
        public void spawnProjectile(LivingEntity owner, WeaponSlot slot, AttackState state,
                                    int activeSlot, int currentTick) {
            if (level().isClientSide || owner != UnitEntity.this || slot == null) {
                return;
            }
            // Native event handlers require the current animation/state carrier;
            // an interrupted windup must not launch an orphaned shot later.
            if(attackFSM==null || attackFSM.getCurrentState()!=state)return;
            // SniperAttackInit 698D40 only loads action5. Its CModelObs SOUND
            // event owns audio; replaying the ordinary GDT sound doubles it.
            if(state!=AttackState.SNIPER_ATTACK)
                playSourceWeaponSound(slot, attackFSM.getActiveAnimationToken());
            if ((state == AttackState.RANGE_ATTACK || state == AttackState.SNIPER_ATTACK)
                    && routeSourceRangedReleaseOwnerStatus(slot, true)) return;
            if (state == AttackState.SPECIAL_RANGED_ATTACK) {
                runSpecialRangedImpact(slot, currentTick);
            } else if (state == AttackState.SPECIAL_MAP_WEAPON_ATTACK) {
                runSpecialMapWeaponImpact(slot, currentTick);
            } else if (slot.getDeliveryKind()
                    == dev.capsulearena.combat.WeaponDeliveryKind.REMOTE_MELEE) {
                deployRemoteMeleeActor(slot, currentTick);
            } else {
                runRangedHitScan(slot);
            }
        }

        @Override
        public void sourceAttackMessage(LivingEntity owner, WeaponSlot slot, AttackState state, int slotIndex,
                dev.capsulearena.combat.SourceActionTiming.Message message, int currentTick) {
            if (level().isClientSide || owner != UnitEntity.this || attackFSM == null
                    || attackFSM.getCurrentState() != state || slot != attackFSM.getWeaponSlot(slotIndex)) return;
            boolean primaryRelease = message.value() == 1;
            if ((state == AttackState.RANGE_ATTACK || state == AttackState.SNIPER_ATTACK)
                    && routeSourceRangedReleaseOwnerStatus(slot, primaryRelease)) {
                if (primaryRelease && state != AttackState.SNIPER_ATTACK)
                    playSourceWeaponSound(slot, attackFSM.getActiveAnimationToken());
                return;
            }
            var program=dev.capsulearena.combat.SourceRangedScriptPrograms.get(slot.getSourceProfile().rangedScriptFunction());
            if(state==AttackState.RANGE_ATTACK && program!=null
                    && program.dispatchable() && slot.getDeliveryKind()!=WeaponDeliveryKind.FUNNEL) {
                // The script's node queries and factories read the node's current WorldTM
                // (0x699810): sample the pose at this message for nodes no client transports.
                dev.capsulearena.combat.SourceOrdinaryRangedPose.Sample scriptPose;
                try{scriptPose=sampleSourceOrdinaryRangedPose(slot,slotIndex,message,true);}
                catch(RuntimeException unsupported){scriptPose=null;}
                int before=sourceScriptFactoryCount-sourceScriptSkippedMissileCount;
                runSourceRangedScript(slot,slotIndex,state,scriptPose);
                if(sourceScriptFactoryCount-sourceScriptSkippedMissileCount>before)recordAiPrimaryDispatch(state,message);
                return;
            }
            boolean scopedShot = state == AttackState.SNIPER_ATTACK;
            if (slot.getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE
                    || (!scopedShot && !slot.getSourceProfile().rangedScriptFunction().isBlank())) {
                // 6B1270's +621 script branch invokes 692F60/692EF0 rather
                // than splitting +902 into literal barrels. Keep its existing
                // explicit compatibility producer until that script factory
                // is independently recovered; never multiply it by node count.
                recordAiPrimaryDispatch(state,message);
                spawnProjectile(owner,slot,state,slotIndex,currentTick);return;
            }
            var definition = getUnitDefinition();
            var nodes = definition == null ? List.<String>of() : definition.getSourceWeaponAttachmentNodesForSlot(slotIndex);
            if (nodes.isEmpty()) {
                // Source script/nonstandard dispatch is not a fabricated barrel.
                // Retain the explicit old compatibility branch pending its own recovery.
                if (message.value() == 1) {
                    recordAiPrimaryDispatch(state,message);
                    spawnProjectile(owner,slot,state,slotIndex,currentTick);
                }
                return;
            }
            long soundTimingStart = clientCombatTestsEnabled() ? System.nanoTime() : 0;
            if (state != AttackState.SNIPER_ATTACK) playSourceWeaponSound(slot,attackFSM.getActiveAnimationToken());
            if (soundTimingStart != 0)
                dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeTiming(UnitEntity.this,
                        "release-sound-telemetry",soundTimingStart,System.nanoTime());
            dev.capsulearena.combat.SourceOrdinaryRangedPose.Sample cpuPose = null;
            RuntimeException cpuPoseFailure = null;
            // 699810 reads the node's current WorldTM during this factory
            // message. A still-admitted render packet may belong to an older
            // action/frame; its eight-tick transport lifetime is not a pose
            // clock. Prefer the exact message pose wherever its source context
            // is supported. Retained lower-slot contexts still need live data.
            if (state == AttackState.RANGE_ATTACK) {
                try {
                    cpuPose = sampleSourceOrdinaryRangedPose(slot, slotIndex, message);
                } catch (RuntimeException error) {
                    cpuPoseFailure = error;
                }
            }
            try {
                sourceMemberDispatchActive = true;sourceMemberDispatchSlot = slot;
                sourceMemberDispatchAlternating = message.value() == 8;
                for (int member = 0; member < nodes.size(); member++) {
                    sourceMemberDispatchPose = null;
                    boolean sourceNodeAbsent = false;
                    if (cpuPose != null) {
                        var sampled = cpuPose.member(member);
                        if (sampled == null || !sampled.node().equals(nodes.get(member)))
                            throw new IllegalStateException("ordinary CPU pose member identity differs");
                        sourceNodeAbsent = sampled.nodeAbsent();
                        sourceMemberDispatchPose = sampled.pose();
                    } else sourceMemberDispatchPose = getSourceWeaponMemberSnapshot(
                            slotIndex, member, SOURCE_MUZZLE_SNAPSHOT_MAX_AGE_TICKS);
                    if (sourceMemberDispatchPose == null
                            && state == AttackState.SNIPER_ATTACK) {
                        // Preserve the pre-existing scoped-shot compatibility
                        // path until SniperAttack's retained CModel history is
                        // recovered. Missing renderer transport is not relabeled
                        // as an original GetNode miss.
                        sourceNodeAbsent = true;
                        CapsuleArena.LOGGER.warn(
                                "[Arena sniper muzzle] compatibility-origin owner={} unit={} weapon={} slot={} member={} node={} message={} reason=no authenticated renderer pose",
                                getId(), getUnitId(), slot.getSourceWeaponId(),
                                slotIndex, member, nodes.get(member), message);
                    }
                    if (sourceMemberDispatchPose == null && !sourceNodeAbsent) {
                        CapsuleArena.LOGGER.error(
                                "[Arena ordinary muzzle] fail-closed owner={} unit={} weapon={} slot={} member={} node={} message={} reason={}",
                                getId(), getUnitId(), slot.getSourceWeaponId(), slotIndex, member,
                                nodes.get(member), message, cpuPoseFailure == null
                                        ? "no authenticated renderer or CPU pose"
                                        : cpuPoseFailure.getMessage());
                        continue;
                    }
                    sourceMemberDispatchOrigin = sourceMemberDispatchPose == null ? combatOrigin()
                            : position().add(sourceMemberDispatchPose.x(),sourceMemberDispatchPose.y(),sourceMemberDispatchPose.z());
                    sourceMemberDispatchVisualOnly = dev.capsulearena.combat.SourceAttackMemberPolicy.secondary(
                            message.value(), member, usesMovingRangedDelivery(slot, scopedShot));
                    sourceMemberDispatchIndex = member;
                    if (clientCombatTestsEnabled()) {
                        dev.capsulearena.test.ArenaActionTimingClientTest.observeOrdinaryReleaseSelection(
                                UnitEntity.this, slotIndex, member, nodes.get(member), message, cpuPose,
                                getSourceWeaponMemberSnapshot(slotIndex, member, SOURCE_MUZZLE_SNAPSHOT_MAX_AGE_TICKS),
                                sourceMemberDispatchOrigin);
                        dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeReleaseSelection(
                                UnitEntity.this,slotIndex,member,nodes.get(member),message,cpuPose,sourceMemberDispatchOrigin);
                    }
                    if(!sourceMemberDispatchVisualOnly) recordAiPrimaryDispatch(state,message);
                    runRangedHitScan(slot);
                }
            } finally {
                sourceMemberDispatchActive = false;sourceMemberDispatchSlot = null;sourceMemberDispatchOrigin = null;
                sourceMemberDispatchPose = null;sourceMemberDispatchVisualOnly = false;sourceMemberDispatchAlternating = false;sourceMemberDispatchIndex = -1;
            }
        }

        private void recordAiPrimaryDispatch(AttackState state,SourceActionTiming.Message message) {
            // One receipt per primary factory event, after its pose admission.
            if(state==AttackState.RANGE_ATTACK&&(message.value()==1||message.value()==8))
                currentAiCombatReceipts().primary(sourceAttackControllerGeneration+":"+getCombatActionSequence()+":"
                        +attackFSM.getSourcePrimaryMessageCount(),sourceAiClockMillis(),getLockedTargetId());
        }

        private dev.capsulearena.combat.SourceOrdinaryRangedPose.Sample sampleSourceOrdinaryRangedPose(
                WeaponSlot slot, int slotIndex,
                dev.capsulearena.combat.SourceActionTiming.Message message) {
            return sampleSourceOrdinaryRangedPose(slot, slotIndex, message, false);
        }

        /** {@code scriptedProgram}: a weapon script's factories read the same nodes of the same
         * range action at this message, so its pose is the same sample. */
        private dev.capsulearena.combat.SourceOrdinaryRangedPose.Sample sampleSourceOrdinaryRangedPose(
                WeaponSlot slot, int slotIndex,
                dev.capsulearena.combat.SourceActionTiming.Message message, boolean scriptedProgram) {
            var definition = getUnitDefinition();
            if (definition == null || attackFSM == null)
                throw new IllegalStateException("ordinary CPU pose lost unit/action state");
            String token = attackFSM.getPlaybackAnimationToken();
            var control = attackFSM.getPlaybackSourceActionProfile();
            if (control == null || !"range_fire".equals(token))
                throw new IllegalStateException("ordinary CPU pose requires the admitted range action");
            var origin = UnitRegistry.getUnit(getModelOriginFormId());
            if (origin == null)
                throw new IllegalStateException("ordinary CPU pose lost model-origin identity");
            var weapon = definition.getCombatWeapon(slotIndex);
            if (weapon == null || !weapon.getType().isRanged()
                    || !scriptedProgram && !weapon.getSourceProfile().rangedScriptFunction().isBlank())
                throw new IllegalStateException("ordinary CPU pose requires a non-script ranged weapon");
            String carrier = weapon.getSourceAnimationCarrierModel(token);
            if (carrier != null && !carrier.isBlank()
                    && !carrier.equals(definition.getModelId()))
                throw new IllegalStateException("ordinary CPU pose requires a different model carrier");
            if (!control.model().equals(definition.getModelId()))
                throw new IllegalStateException(
                        "ordinary CPU pose selected a different model context");
            boolean overlay = getSourceRangedInitCommandType()==3;
            String animation = attackFSM.getPlaybackAnimationId();
            int frames = attackFSM.getPlaybackSourceAnimationFrames();
            if (animation == null || !animation.equals(control.animation())
                    || frames <= 0)
                throw new IllegalStateException(
                        "ordinary CPU pose lost selected action identity");
            var idle = origin.getAnimationLocation(dev.capsulearena.data.AnimationSlot.WAIT_01);
            long floorTimingStart = clientCombatTestsEnabled() ? System.nanoTime() : 0;
            float floor = dev.capsulearena.combat.SourceRangedPreparationPose.originFloor(
                    origin.getModelId(), idle == null ? ""
                            : idle.getPath().replace((ContentIdentity.root()+"/animations/"), "")
                                    .replace(".ani", ""));
            if (floorTimingStart != 0)
                dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeTiming(UnitEntity.this,
                        "origin-floor", floorTimingStart, System.nanoTime());
            var nodes=definition.getSourceWeaponSampleNodesForSlot(slotIndex);
            float scale=getSourceModelBaseScaleBlocks()*getSourceCombatItemModelScale();
            if(overlay && sourceRetainedRangeClock!=null && practiceBotController!=null && practiceBotController.usesScriptAi()) {
                var retained=sourceRetainedRangeClock.sampleRetainedRelease(control,message,weapon.getSourceWeaponId(),slotIndex,
                        nodes,getId(),getSourceHardpointAmmoIdentity(slotIndex),scale,getYRot(),floor);
                if(retained!=null)return retained;
                var failure=sourceRetainedRangeClock.retainedPoseFailure();
                if(!failure.isEmpty())throw new IllegalStateException("Retained pose history unavailable: "+failure);
            }
            return dev.capsulearena.combat.SourceOrdinaryRangedPose.sample(
                    definition.getUnitId(), definition.getModelId(), animation,
                    weapon.getSourceWeaponId(), slotIndex, control,
                    frames,
                    attackFSM.getPlaybackEntryRate(), message,
                    overlay && dev.capsulearena.combat.SourceOrdinaryRangedPose
                            .hasMovementHandle(getSourceRangedInitMovementState()),
                    nodes,
                    getId(), getSourceHardpointAmmoIdentity(slotIndex),
                    scale,
                    getYRot(), floor, clientCombatTestsEnabled()
                            ? (stage, begin, end) -> dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest
                                    .observeTiming(UnitEntity.this, "cpu-" + stage, begin, end)
                            : dev.capsulearena.combat.SourceOrdinaryRangedPose.TimingObserver.NOOP);
        }
        @Override
        public void activateWeaponStatusFeature(
                LivingEntity owner, WeaponSlot slot, int activeSlot, int currentTick) {
            if (level().isClientSide || owner != UnitEntity.this || slot == null
                    || slot.getDeliveryKind() != WeaponDeliveryKind.WEAPON_STATUS_FEATURE) {
                return;
            }
            int statusId = slot.getSourceProfile().specialFeatureId();
            SourceCombatItemRegistry.Profile profile =
                    SourceCombatItemRegistry.getStatusProfile(statusId);
            if (profile == null || !profile.sourceWeaponSpecialFeatureConsumed()) {
                CapsuleArena.LOGGER.error(
                        "[Arena weapon status] unresolved owner={} weapon={} status={}",
                        getId(), slot.getSourceWeaponId(), statusId);
                return;
            }
            if (addSourceCombatItemStatus(profile)) {
                applySourceMovementAndBoostStats(getUnitDefinition());
                playSourceWeaponSound(slot, attackFSM.getActiveAnimationToken());
                CapsuleArena.LOGGER.info(
                        "[Arena weapon status] applied owner={} weapon={} status={} ticks={} tick={}",
                        getId(), slot.getSourceWeaponId(), statusId,
                        profile.durationTicks20(), currentTick);
            }
        }

        @Override
        public void beginWeaponActionMotion(
                LivingEntity owner, WeaponSlot slot, int activeSlot, int currentTick) {
            if (level().isClientSide || owner != UnitEntity.this || slot == null
                    || slot.getDeliveryKind() != WeaponDeliveryKind.WEAPON_ACTION_MOTION) {
                return;
            }
            var profile = dev.capsulearena.combat.SourceWeaponActionMotion.get(
                    slot.getSourceWeaponId());
            if (profile == null
                    || !profile.animationId().equals(slot.getAnimationId("range_fire"))
                    || Float.floatToRawIntBits(profile.playbackRate())
                    != Float.floatToRawIntBits(
                    slot.getSourceProfile().attackSpeedRate())) {
                CapsuleArena.LOGGER.error(
                        "[Arena weapon action motion] unresolved weapon={} animation={}",
                        slot.getSourceWeaponId(), slot.getAnimationId("range_fire"));
                sourceWeaponActionMotionWeaponId = -1;
                return;
            }
            sourceWeaponActionMotionWeaponId = slot.getSourceWeaponId();
            sourceWeaponActionMotionAppliedRaw = 0.0f;
        }

        /** The melee states' literal model requests, once their action is configured. */
        @Override public void onAttackActionEntered(LivingEntity owner,AttackState previous,AttackState state,
                int slotIndex,String token,float rate){
            if(level().isClientSide||owner!=UnitEntity.this||sourceRetainedRangeClock==null)return;
            switch(state){
                case LOCK_ON->representSourceMeleeTrackingInit(slotIndex,false);
                case MELEE_TRACKING->{if(previous!=AttackState.LOCK_ON)representSourceMeleeTrackingInit(slotIndex,true);}
                // 0x697DC0(n), from Melee's init 0x6A88D0 and its in-place continuation 0x6B71C0:
                // the stage action at the attack rate, loop 0, blend 0.1, command 2, retain.
                case MELEE_ATTACK->{
                    String action=sourceWeaponActionName(slotIndex,token);
                    if(action==null)sourceRetainedRangeClock.invalidate("unbound-Melee-stage-action:"+token);
                    else sourceRetainedRangeClock.represent("Attack-Melee",action,0,rate,.1f,2,true);
                }
                default->{}
            }
        }

        @Override public boolean meleeTrackingStartsInLoop(LivingEntity owner){
            return owner==UnitEntity.this&&movementFSM!=null&&movementFSM.getCurrentState()==MovementState.BOOST_DASH
                    &&movementFSM.getBoostDirection()==1;
        }

        @Override public WeaponSlot chargeStageSlot(LivingEntity owner, int slotIndex) {
            return owner == UnitEntity.this && !level().isClientSide ? sourceChargeStageSlot(slotIndex) : null;
        }

        @Override public void onAttackStateTransition(LivingEntity owner,AttackState previous,AttackState next) {
            if(level().isClientSide || owner!=UnitEntity.this)return;
            if(practiceBotController!=null)
                practiceBotController.onAiActionTransition(UnitEntity.this,previous,next);
            if(sourceRetainedRangeClock!=null){
                // GUARD_REACT is the port's own state, so its re-entry to GUARDING has no native init.
                if(next==AttackState.GUARD_START||next==AttackState.GUARD_END
                        ||next==AttackState.GUARDING&&previous==AttackState.GUARD_START)
                    representSourceGuardWriter(next);
                else if(next==AttackState.SNIPING||next==AttackState.SNIPER_ATTACK)
                    representSourceSniperWriter(next==AttackState.SNIPER_ATTACK);
                // Attack Idle's init (0x68D800) writes no model action (Move's Wait init does), and Hurt
                // and Knockdown queue that Idle (0x6DBD90, 0x6DC0E0).
                else if(next!=AttackState.IDLE&&next!=AttackState.RANGE_ATTACK&&next!=AttackState.WEAPON_CHANGE&&next!=AttackState.LOCK_ON
                        &&next!=AttackState.MELEE_TRACKING&&next!=AttackState.MELEE_ATTACK
                        &&next!=AttackState.HURT_FLINCH&&next!=AttackState.KNOCKDOWN)
                    sourceRetainedRangeClock.invalidate("unrepresented-Attack-writer:"+next);
            }
            if(next!=AttackState.IDLE)sourceJumpAction.loseStartMembershipProvenance("Attack-writer:"+next);
            // 0x694640 selects the animation and writes +0x998 before requesting Jump hold.
            if (next == AttackState.RANGE_ATTACK) {
                int terrain = sourceTerrainFlags();
                entityData.set(RANGED_INIT_JUMP_STATE, sourceRangedJumpMember(terrain));
                entityData.set(RANGED_INIT_TERRAIN_FLAGS, terrain);
                entityData.set(RANGED_INIT_COMMAND, 0);
            }
            changeSourceAttackStop(previous,next);
            changeSourceAttackJumpHold(previous,next);
            // SpecialAttackBranch 0x6B92A0 queues Move Stop with the special and
            // dispatches Move at once, so the special replaces a running Hurt; the
            // special's exit releases it (0x6D7010). Every special's init also
            // requests STOP (SourceAttackMoveStop).
            // 0x6B5D30 (Ranged exit) clears the charge; 0x6B5CE0 (Ranged init) fires the
            // reached stage; 0x68F130 (Idle init) clears it unless a shot is in flight.
            if(previous==AttackState.RANGE_ATTACK)sourceChargeShot.rangeExit();
            if(next==AttackState.RANGE_ATTACK)sourceChargeStageAtFire=sourceChargeShot.rangeInit(sourceChargeOf(attackFSM.getActiveSlot())!=null);
            // The flinch and knockdown mirror a native Attack that stayed Idle: leaving
            // them is no Idle init (0x68F130).
            if(next==AttackState.IDLE&&previous!=AttackState.HURT_FLINCH&&previous!=AttackState.KNOCKDOWN)
                sourceChargeShot.resetUnlessInFlight();
            boolean special=dev.capsulearena.combat.AttackFSM.isSpecialState(next);
            if(previous==AttackState.HURT_FLINCH&&special){
                sourceSpecialStopReplacedHurt=true;setSourceSelectionMoveStop(true);
            }else if(sourceSpecialStopReplacedHurt&&!special){
                sourceSpecialStopReplacedHurt=false;setSourceSelectionMoveStop(false);
            }
            if (next == AttackState.SPECIAL_HURT && (movementFSM.getReactionClock() != null||movementFSM.hasPendingReaction())) {
                // A special victim's new hurt_special handle supersedes the
                // ordinary reaction. Its attacking cinematic owns release;
                // the old Hurt/KO clock must not keep seeking this new ANI.
                clearSourceReactionForLifecycle(dev.capsulearena.combat.SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT);
                entityData.set(REACTION_SOURCE_STAGE, "DONE");
            }
            // 694640 resets FSM+968 on every ranged admission, including a
            // same-state repeat. Sniper 698D40 does not write that counter.
            if(next==AttackState.RANGE_ATTACK) {
                entityData.set(RANGED_INIT_MOVEMENT_STATE,movementFSM.getCurrentState().getStateId());
                entityData.set(RANGED_INIT_DIRECTION,getMovementDirection());
                entityData.set(RANGED_INIT_GROUNDED,movementFSM.getOnGround());
                sourceRangedScriptSession.beginAction();sourceScriptInvocationCount=sourceScriptFactoryCount=0;
                sourceMultiFactoryCount=sourceMultiVictimCount=0;sourceMultiLastTargets.clear();
            }
            if (previous==AttackState.SPECIAL_MAP_WEAPON_COMBO && next!=previous) clearSourceMapTrace();
            if (previous == AttackState.FUNNEL_DEPLOY && next != previous)
                setSourceSelectionMoveStop(false);
            if (next == AttackState.FUNNEL_DEPLOY && previous != next)
                setSourceSelectionMoveStop(dev.capsulearena.combat.SourceWeaponSelection.takesMovementControl(
                        movementFSM.getCurrentState().getStateId()));
            if (previous == AttackState.WEAPON_CHANGE && next != AttackState.IDLE) {
                pendingWeaponSelectionSlot = -1;
                restorePilotWeaponSelection();
            }
            cameraInputState.transition(previous,next);syncCameraInputState();
        }
        @Override public int selectedWeaponSlot(LivingEntity owner, int activeActionSlot) {
            return getWeaponSlot();
        }
        @Override public void selectWeapon(LivingEntity owner, int slot, int tick, boolean neutral) {
            if (level().isClientSide || owner != UnitEntity.this) return;
            if (!getTransformAnimationAction().isBlank()) return;
            if (!neutral) {
                restorePilotWeaponSelection();
                return;
            }
            WeaponSlot weapon = attackFSM.getWeaponSlot(slot);
            if (!dev.capsulearena.combat.SourceWeaponSelection.admitsDestination(weapon)) {
                restorePilotWeaponSelection();
                return;
            }
            if (slot == getWeaponSlot()) return;
            var swap = dev.capsulearena.combat.SourceWeaponSelection.swap(getUnitId());
            if (swap.present() && dev.capsulearena.combat.SourceWeaponSelection.playSwap(
                    getWeaponSlot(), slot, movementFSM.getCurrentState().getStateId())) {
                pendingWeaponSelectionSlot = slot;
                if(sourceRetainedRangeClock!=null)sourceRetainedRangeClock.adapterSwap();
                // The selected slot and its displayed group commit on the swap
                // action's end, not at key press (6B6130).
                attackFSM.startWeaponSelectionAnimation(getWeaponSlot(), AttackState.WEAPON_CHANGE,
                        "swap01", swap.animation(), swap.frames(), 3.0f, false, tick);
            } else commitSourceWeaponSelection(slot, false, tick);
        }
        @Override public void completeWeaponSelection(LivingEntity owner, int tick) {
            if (level().isClientSide || owner != UnitEntity.this || pendingWeaponSelectionSlot < 0) return;
            int slot = pendingWeaponSelectionSlot;
            pendingWeaponSelectionSlot = -1;
            commitSourceWeaponSelection(slot, true, tick);
        }
        @Override public dev.capsulearena.combat.SourceMapWeaponTiming.Profile resolveMapWeaponTiming(LivingEntity owner,WeaponSlot slot) {
            return dev.capsulearena.combat.SourceMapWeaponTiming.find(getUnitId(),slot);
        }
        @Override public void beginMapWeaponCombo(LivingEntity owner,WeaponSlot slot) {
            if(level().isClientSide || owner!=UnitEntity.this)return;
            cameraInputState.beginMapCombo();syncCameraInputState();
            specialAttackSession.transitionTo(SpecialAttackPhase.MAP_WEAPON_COMBO,tickCount);
            syncSpecialAttackSnapshot();
        }
        @Override public void mapWeaponMessage(LivingEntity owner,WeaponSlot slot,boolean first,int count,boolean stopped,int currentTick) {
            if(level().isClientSide || owner!=UnitEntity.this)return;
            if(entityData.get(MAP_STOP_SEEN))return;
            int previous=entityData.get(MAP_ATTACK_POINT_COUNT);
            entityData.set(MAP_ATTACK_POINT_COUNT,count);
            if(first) {
                // Source 6C73B0 creates the map carrier, then reenables EAC.
                playSourceWeaponSound(slot, "sp_map");runSpecialMapWeaponImpact(slot,currentTick);
                cameraInputState.firstMapAttackPoint();syncCameraInputState();
            }
            if(!stopped)for(int pulse=previous+(first?1:0);pulse<count;pulse++)
                applySourceMapWeaponPulse(slot,traceMapWeaponTerrain(slot),currentTick,true);
            if(stopped){
                boolean suppressed=finishSourceMapVictims(slot);
                applySourceMapWeaponPulse(slot,traceMapWeaponTerrain(slot),currentTick,true,true,suppressed);
                // All playable MC units currently use native player SP policy,
                // even when unmounted. Native high-bit NPC identities are not
                // inferred from the absence of a controlling player.
                entityData.set(MAP_SP_CLEAR_BEFORE, sourceSpSystem.getCurrentSp());
                sourceSpSystem.consumePlayerMapClear();
                entityData.set(MAP_SP_CLEAR_AFTER, sourceSpSystem.getCurrentSp());
                entityData.set(MAP_SP_CLEAR_SEQUENCE, getMapSpClearSequence()+1);
                syncSourceSp();
                entityData.set(MAP_STOP_SEEN,true);clearSourceMapTrace();
            }
        }

        @Override
        public boolean prepareFunnelRequest(LivingEntity owner, WeaponSlot slot) {
            if (level().isClientSide || owner != UnitEntity.this) return false;
            // 0x6A02D0 queries from unit body origin (0x699810 with null node)
            // against target scene OBB/spheres, not animated weapon binders.
            LivingEntity target = traceFunnelTarget(slot, getSourceEffectiveWeaponRange(slot)).target();
            // Do not replace the native form/slot/funnel-index duplicate key
            // with an over-broad "any actor exists" restriction.
            int slotIndex = -1;
            for (int i = 0; i < AttackFSM.WEAPON_SLOT_COUNT; i++)
                if (attackFSM.getWeaponSlot(i) == slot) slotIndex = i;
            int index = dev.capsulearena.combat.SourceFunnelDeployment.requestIndex(
                    slot.ammoMax, slot.getAmmoCurrent());
            funnelRuntime.prune(level());
            var key = new dev.capsulearena.combat.SourceFunnelDeployment.Key(getUnitId(), slotIndex, index);
            boolean accepted = target != null && slotIndex >= 0 && index >= 0 && !funnelRuntime.contains(key);
            pendingFunnelTargetId = accepted ? target.getId() : -1;
            entityData.set(FUNNEL_REQUEST_ACCEPTED, accepted);
            entityData.set(FUNNEL_REQUEST_SEQUENCE, entityData.get(FUNNEL_REQUEST_SEQUENCE) + 1);
            return accepted;
        }

        @Override
        public boolean commitFunnelRequest(LivingEntity owner, WeaponSlot slot, int slotIndex, int tick) {
            return owner == UnitEntity.this && deployFunnelActor(slot, slotIndex, tick);
        }

        @Override
        public void onFunnelAmmoCommitted(LivingEntity owner, WeaponSlot slot) {
            if (owner != UnitEntity.this || slot.hasAmmo()) return;
            int fallback = dev.capsulearena.combat.SourceFunnelDeployment.defaultSlot(getUnitId());
            if (fallback >= 0) {
                setWeaponSlot(fallback);
                // The source switches the selected weapon, not just its display.
                // Keep MC's transport hotbar in sync or serverTick restores the
                // stale key-3 selection on the very next tick.
                Player rider = getRiderPlayer();
                if (rider != null) {
                    rider.getInventory().selected = getWeaponSlot();
                    if (rider instanceof net.minecraft.server.level.ServerPlayer player)
                        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(getWeaponSlot()));
                }
            }
        }

        @Override
        public void syncAnimation(LivingEntity owner, AttackState state, int activeSlot,
                                  String token, String animationId, int comboIndex) {
            if (owner != UnitEntity.this) {
                return;
            }
            boolean actionChanged = state != combatBridgeState || activeSlot != combatBridgeSlot;
            if (actionChanged) {
                meleeHitEntitiesThisAction.clear();
                animationStartTick = tickCount;
                if (!level().isClientSide && isWeaponSoundTriggerState(state)
                        && !isDeferredWeaponSoundTriggerState(state)
                        && attackFSM != null) {
                    playSourceWeaponSound(attackFSM.getWeaponSlot(activeSlot), token);
                }
            }
            combatBridgeState = state;
            combatBridgeSlot = activeSlot;
            combatAnimationToken = token != null ? token : "idle";
            combatAnimationId = animationId;
        }

        @Override
        public void updateSnipingAim(LivingEntity owner, Vec3 lookDirection) {
            if (owner == UnitEntity.this && lookDirection != null) {
                snipingAimDirection = lookDirection.normalize();
            }
        }

        @Override public boolean canStartSniping(LivingEntity owner,WeaponSlot slot,int slotIndex) {
            return owner == UnitEntity.this && canStartSourceSniping(slot, slotIndex);
        }

        @Override
        public void syncMovementLock(LivingEntity owner, AttackState state, boolean movementLocked) {
            if (owner == UnitEntity.this) {
                setAttackMovementLocked(movementLocked);
            }
        }

        @Override
        public void beginSpecialAttack(LivingEntity owner, WeaponSlot slot,
                                       SpecialAttackFamily family, AttackState state,
                                       int activeSlot, int currentTick) {
            if (level().isClientSide || owner != UnitEntity.this || slot == null) {
                return;
            }
            SpecialAttackPhase initialPhase = switch (family) {
                case SPECIAL_MELEE -> SpecialAttackPhase.ACQUIRE_TARGET;
                case SPECIAL_RANGED -> SpecialAttackPhase.PROJECTILE_RELEASE;
                case SPECIAL_MAP_WEAPON -> dev.capsulearena.combat.SourceMapWeaponTiming.find(getUnitId(),slot)!=null
                        ? SpecialAttackPhase.MAP_WEAPON_WINDUP:SpecialAttackPhase.MAP_WEAPON_VOLUME;
                case SPECIAL_RUSH -> slot.hasAttributedSourceRushMotion()
                        ? SpecialAttackPhase.RUSH_PREPARE : SpecialAttackPhase.RUSHING;
                case NONE, UNRESOLVED -> SpecialAttackPhase.IDLE;
            };
            specialAttackSession.begin(family, slot.getSourceWeaponId(), currentTick, initialPhase);
            if(slot.getSourceProfile().attackStyleRaw()==2)
                writeSourceServerHurtState(SourceUnitHurtState.SPECIAL,
                        dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceServerHurtClock.getAsInt());
            entityData.set(SOURCE_CINEMATIC_CLOCK,"");
            entityData.set(MAP_ATTACK_POINT_COUNT,0);entityData.set(MAP_STOP_SEEN,false);
            entityData.set(MAP_DAMAGE_PULSE_COUNT,0);entityData.set(MAP_DAMAGE_HIT_COUNT,0);sourceMapLastVictims.clear();
            entityData.set(MAP_CLEAR_QUERY_COUNT,0);
            clearSourceFakeFunnelSpecial();
            if (family == SpecialAttackFamily.SPECIAL_RUSH) {
                rushRuntime.begin(slot.getSourceWeaponId(), currentTick, getX(), getY(), getZ());
                // The third-party request dispatch owns no target-dependent turn.
                // Freeze the already-established unit facing at request entry,
                // before the following combat tick can acquire/update a target.
                double yawRadians = Math.toRadians(getYRot());
                rushRuntime.latchSourceHeading(
                        -Math.sin(yawRadians), Math.cos(yawRadians));
                syncRushSnapshot();
            }
            meleeHitEntitiesThisAction.clear();
            syncSpecialAttackSnapshot();
        }

        @Override
        public void tickSpecialAttack(LivingEntity owner, WeaponSlot slot,
                                      SpecialAttackFamily family, AttackState state,
                                      int activeSlot, int currentTick) {
            if (level().isClientSide || owner != UnitEntity.this || slot == null) {
                return;
            }
            switch (family) {
                case SPECIAL_MELEE -> tickSpecialMelee(slot, currentTick);
                case SPECIAL_RANGED -> {
                    tickControlledSpecialTargets();
                    updateSourceFakeFunnelSpecial(slot);
                }
                case SPECIAL_MAP_WEAPON -> { /* one-shot volume is released in phase 3 */ }
                case SPECIAL_RUSH -> tickSpecialRush(slot, currentTick);
                case NONE, UNRESOLVED -> { /* fail closed until a source family is known */ }
            }
            syncSpecialAttackSnapshot();
        }

        @Override
        public void endSpecialAttack(LivingEntity owner, WeaponSlot slot,
                                     SpecialAttackFamily family, AttackState previousState,
                                     int activeSlot, int currentTick) {
            if (level().isClientSide || owner != UnitEntity.this) {
                return;
            }
            setDeltaMovement(Vec3.ZERO);
            if (family == SpecialAttackFamily.SPECIAL_RUSH) {
                rushRuntime.recover();
                syncRushSnapshot();
            }
            // OBS message5, not end-of-Lua +250ms, owns final damage/reaction.
            // Any remaining lock here is a cancellation/unresolved carrier.
            releaseControlledSpecialTargets(false);
            sourceRangedSpecialProjectileId=-1;
            if(family==SpecialAttackFamily.SPECIAL_RANGED
                    || (family==SpecialAttackFamily.SPECIAL_MELEE && specialAttackSession.getPhase()==SpecialAttackPhase.CINEMATIC))enableSourceCameraInput();
            if(family==SpecialAttackFamily.SPECIAL_MAP_WEAPON && previousState==AttackState.SPECIAL_MAP_WEAPON_COMBO) {
                cameraInputState.endMapCombo();syncCameraInputState();
            }
            clearSourceFakeFunnelSpecial();
            writeSourceServerHurtState(SourceUnitHurtState.NORMAL,
                    family==SpecialAttackFamily.SPECIAL_MAP_WEAPON||family==SpecialAttackFamily.SPECIAL_RUSH
                            ?dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.KEEP
                            :dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.CLEAR,0);
            setCurrentSourceUnitStatus(SourceUnitHurtState.NORMAL);
            specialAttackSession.end(currentTick);
            syncSpecialAttackSnapshot();
        }
        @Override public boolean sourceCinematicReady(LivingEntity owner){
            return owner==UnitEntity.this&&specialAttackSession.getPhase()==SpecialAttackPhase.CINEMATIC;
        }
        @Override public boolean sourceRangedSpecialFeedbackPending(LivingEntity owner){
            return owner==UnitEntity.this && sourceRangedSpecialProjectileId>=0
                    &&specialAttackSession.getPhase()==SpecialAttackPhase.PROJECTILE_RELEASE;
        }
        @Override public void sourceCinematicClock(LivingEntity owner,int update,int initialRemainingTicks){
            if(owner!=UnitEntity.this||level().isClientSide)return;
            if(update==0)sourceCinematicEpoch++;
            entityData.set(SOURCE_CINEMATIC_CLOCK,
                    new dev.capsulearena.combat.SourceCinematicTimeline.ClockSnapshot(
                            sourceCinematicEpoch,update,initialRemainingTicks).encode());
        }
        @Override public dev.capsulearena.combat.SourceCinematicTerminalMessage.Resolution sourceCinematicTerminalMessages(
                LivingEntity owner,WeaponSlot slot,dev.capsulearena.combat.SourceCinematicTimeline timeline){
            var def=getUnitDefinition();
            var result=def==null?dev.capsulearena.combat.SourceCinematicTerminalMessage.resolve(timeline,slot)
                    :dev.capsulearena.combat.SourceCinematicTerminalMessage.minecraftSingleActionAdapter(timeline,slot,def.getModelId());
            if(!result.supported())CapsuleArena.LOGGER.error("[Arena cinematic final] unresolved literal carrier unit={} reason={}; no session-end damage fallback",getUnitId(),result.unsupported());
            return result;
        }
        @Override public void sourceCinematicTerminalMessage(LivingEntity owner,WeaponSlot slot,
                dev.capsulearena.combat.SourceCinematicTerminalMessage.Event event){
            if(owner==UnitEntity.this)submitSourceCinematicFinal(slot,event.sourceUpdate());
        }
    }

    private static boolean isWeaponSoundTriggerState(AttackState state) {
        return state == AttackState.MELEE_ATTACK
                || state == AttackState.RANGE_ATTACK
                || state == AttackState.SNIPER_ATTACK
                || state == AttackState.FUNNEL_DEPLOY
                || state == AttackState.SPECIAL_MELEE_ATTACK
                || state == AttackState.SPECIAL_RANGED_ATTACK
                || state == AttackState.SPECIAL_MAP_WEAPON_ATTACK
                || state == AttackState.SPECIAL_RUSH_ATTACK;
    }

    private static boolean isDeferredWeaponSoundTriggerState(AttackState state) {
        return state == AttackState.RANGE_ATTACK
                || state == AttackState.SNIPER_ATTACK
                || state == AttackState.FUNNEL_DEPLOY
                || state == AttackState.SPECIAL_RANGED_ATTACK
                || state == AttackState.SPECIAL_MAP_WEAPON_ATTACK;
    }

    private void playSourceWeaponSound(@Nullable WeaponSlot slot) {
        playSourceWeaponSound(slot, null);
    }

    /** Release telemetry only. Weapon+120 is the C4B500 local contact-confirm
     * path, not a fallback firing sound. Actual firing audio belongs to its
     * ANI/OBS event even when this weapon table contains a different wave. */
    private void playSourceWeaponSound(@Nullable WeaponSlot slot, @Nullable String token) {
        if (slot == null) return;
        String soundId = ObsEventProcessor.soundEventIdFromPath(
                slot.getSourceProfile().soundPath());
        if (soundId.isBlank()) return;
        recordSourceWeaponSound(soundId);
    }

    private void recordSourceWeaponSound(String soundId) {
        entityData.set(LAST_WEAPON_SOUND_ID, soundId);
        entityData.set(WEAPON_SOUND_SEQUENCE, entityData.get(WEAPON_SOUND_SEQUENCE) + 1);
    }

    private void syncSpecialAttackSnapshot() {
        if (level().isClientSide) return;
        if(specialAttackSession.getPhase()!=SpecialAttackPhase.IDLE)
            sourceJumpAction.loseStartMembershipProvenance("accepted-special-phase");
        entityData.set(SPECIAL_ATTACK_FAMILY, specialAttackSession.getFamily().name());
        entityData.set(SPECIAL_ATTACK_PHASE, specialAttackSession.getPhase().name());
        entityData.set(SPECIAL_PRIMARY_TARGET, specialAttackSession.getPrimaryTargetId());
        var capture=specialAttackSession.getRangedCapturePoint();
        entityData.set(SPECIAL_CAPTURE_POINT,capture==null?"":capture.x()+","+capture.y()+","+capture.z());
        entityData.set(SPECIAL_CONTROLLED_TARGET_COUNT,
                specialAttackSession.getControlledTargetCount());
        entityData.set(SPECIAL_AFFECTED_TARGET_COUNT,
                specialAttackSession.getAffectedTargetCount());
        entityData.set(SPECIAL_AFFECTED_TARGET_IDS, String.join(",", specialAttackSession
                .getAffectedTargetIds().stream().map(String::valueOf).toList()));
    }

    /** Exact admitted victim roster, including vanilla mobs; never infer it by distance. */
    public java.util.Set<Integer> getSpecialAffectedTargetIds() {
        if (!level().isClientSide) return java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(specialAttackSession.getAffectedTargetIds()));
        var result = new java.util.LinkedHashSet<Integer>();
        for (String token : entityData.get(SPECIAL_AFFECTED_TARGET_IDS).split(",")) {
            try {
                int id = Integer.parseInt(token);
                if (id >= 0 && result.size() < SpecialAttackSession.MAX_RANGED_TARGETS) result.add(id);
            } catch (NumberFormatException ignored) { }
        }
        return java.util.Collections.unmodifiableSet(result);
    }

    private void tickSpecialMelee(WeaponSlot slot, int currentTick) {
        // Capture commits control, not HP. Removal by another producer must
        // not overwrite CINEMATIC with a fresh ACQUIRE_TARGET session.
        if (specialAttackSession.getPhase() == SpecialAttackPhase.CINEMATIC) {
            tickControlledSpecialTargets();
            return;
        }
        LivingEntity target = resolveLivingEntity(specialAttackSession.getPrimaryTargetId());
        if (!isValidCombatTarget(target)) {
            target = resolveLockedTarget(SPECIAL_TARGET_ACQUIRE_RANGE);
            if (target == null) target = acquireSpecialTarget(SPECIAL_TARGET_ACQUIRE_RANGE);
            if (target == null) {
                specialAttackSession.transitionTo(SpecialAttackPhase.ACQUIRE_TARGET, currentTick);
                return;
            }
            specialAttackSession.setPrimaryTargetId(target.getId());
            // 6C6B20 admits control only on actual contact; selecting a target
            // does not freeze a distant victim before the strike reaches it.
            specialAttackSession.transitionTo(SpecialAttackPhase.APPROACH, currentTick);
            CapsuleArena.LOGGER.info(
                    "[Arena special] melee lock owner={} target={} ownerPos={} targetPos={} sourceWeapon={}",
                    getId(), target.getId(), position(), target.position(), slot.getSourceWeaponId());
        }

        if (specialAttackSession.controlsTarget(target.getId())) {
            tickControlledSpecialTargets();
        }
        if (specialAttackSession.getPhase() == SpecialAttackPhase.CINEMATIC) {
            return;
        }

        Vec3 offset = target.position().subtract(position());
        Vec3 horizontal = new Vec3(offset.x, 0.0, offset.z);
        if (horizontal.lengthSqr() > 1.0E-6) {
            Vec3 direction = horizontal.normalize();
            setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
        }
        float unitScale = getUnitDefinition().getSourceMovementProfile().unitScaleRaw25B();
        var contact = dev.capsulearena.combat.SourceSpecialMeleeContact.sphere(
                position(), horizontalLookDirection(), unitScale);
        var targetSphere = sourceMeleeTargetSphere(target);
        boolean touching = targetSphere != null ? contact.intersects(targetSphere)
                : contact.intersects(target.getBoundingBox());
        // This is only the MC approach adapter's stop bound, not hit admission.
        double hitRange = unitScale * 10.0 / 40 + contact.radiusBlocks()
                + (targetSphere != null ? targetSphere.radiusBlocks() : target.getBbWidth() * .5);
        if (currentTick % 10 == 0) {
            CapsuleArena.LOGGER.info(
                    "[Arena special] melee approach owner={} target={} distance={} hitRange={} ownerPos={} targetPos={}",
                    getId(), target.getId(), horizontal.length(), hitRange, position(), target.position());
        }
        if (!touching) {
            if (horizontal.lengthSqr() > 1.0E-6) {
                Vec3 direction = horizontal.normalize();
                setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
                double stepLength = Math.min(SPECIAL_APPROACH_SPEED,
                        Math.max(0.0, horizontal.length() - unitScale * 10.0 / 40));
                Vec3 step = direction.scale(stepLength);
                // Special melee is server-authoritative even for ridden mechs. A
                // delta-only impulse is overwritten by ordinary vehicle packets,
                // so commit the collision-aware lunge step before publishing it.
                move(MoverType.SELF, step);
                setDeltaMovement(step.x, getDeltaMovement().y, step.z);
                hasImpulse = true;
            }
            specialAttackSession.transitionTo(SpecialAttackPhase.APPROACH, currentTick);
            return;
        }

        Vec3 anchor = target.position();
        if(target instanceof UnitEntity victim && !dev.capsulearena.combat.SourceSpecialControlRuntime.acceptsStrikeTarget(
                victim.isAlive(),victim.getSourceServerHurtStateRaw(),victim.isInvulnerable()))return;
        int sourceLockSeconds=sourceServerHurtClock.getAsInt();
        writeSourceServerHurtState(SourceUnitHurtState.SPECIAL,
                dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceLockSeconds);
        if(target instanceof UnitEntity victim)
            victim.writeSourceServerHurtState(SourceUnitHurtState.SPECIAL_HURT,
                    dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceLockSeconds);
        setCurrentSourceUnitStatus(SourceUnitHurtState.SPECIAL);
        disableSourceCameraInput();
        float damage = calculateSourceSpecialStrikeDamage(slot);
        specialAttackSession.addAffectedTarget(target.getId());
        specialAttackSession.retainCinematicDamage(target.getId(),damage);
        if (target.isAlive()) {
            controlSpecialTarget(target, anchor);
        }
        setDeltaMovement(Vec3.ZERO);
        // A short APPROACH may begin and end inside one entity tracking interval.
        // The rider then receives CINEMATIC without ever observing APPROACH, so
        // its prediction never moves. Ordinary entity position packets ignore
        // locally controlled vehicles. Publish the validated impact endpoint via
        // vanilla's explicit vehicle correction, just for this authoritative
        // transition; never depend on every intermediate phase being delivered.
        if(getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer pilot
                &&pilot.getRootVehicle()==this) {
            pilot.connection.send(new net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket(this));
        }
        specialAttackSession.transitionTo(SpecialAttackPhase.CINEMATIC, currentTick);
        CapsuleArena.LOGGER.info(
                "[Arena special] melee capture owner={} target={} pendingDamageAdapter={} position={}",
                getId(), target.getId(), damage, position());
    }

    /** The packet 0x6C6B20 forms when the special melee strike captures its target: the weapon's
     * integer damage times one ordinary packet scalar draw, then Feature 13, at 24-bit precision;
     * no attack/defence factor, affinity, item maximizer or Feature-16 critical (see
     * {@link dev.capsulearena.combat.SourceSpecialStrikePacket}). */
    private float calculateSourceSpecialStrikeDamage(WeaponSlot slot) {
        int weaponDamage = ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(0));
        var roll = SourceCrtRandomStreams.next(sourceCrtSessionId(),
                SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
        int sampled = dev.capsulearena.combat.SourceSpecialStrikePacket.sampled(weaponDamage, roll.scalar());
        recordAttackPacketTelemetry(new SourceCombatItemWeaponRuntime.PacketDamage(
                weaponDamage, sampled, roll.rawValue(), roll.scalar(), roll.scalar(), false));
        return ArenaStatAdapter.toMinecraftDamage(applySourceSpecialFeature13(slot, sampled));
    }

    /** The packets 0x6BC9C0 forms for a ranged special's accepted targets: an attenuated base
     * from the accepted count (custom Feature 12 holds it at one target), then per target its own
     * ordinary packet scalar draw and Feature 13, at 24-bit precision; no attack/defence factor,
     * affinity, item maximizer or Feature-16 critical. Returns Minecraft damage per target. */
    private float[] calculateSourceSpecialMissileDamage(WeaponSlot slot, int acceptedTargets) {
        int weaponDamage = ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(0));
        boolean customFeature12 = sourceCustomGaugeInputs.customFeatures().query(12)
                == dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES;
        float base = dev.capsulearena.combat.SourceSpecialStrikePacket.missileBase(weaponDamage, acceptedTargets, customFeature12);
        float[] damage = new float[acceptedTargets];
        for (int index = 0; index < acceptedTargets; index++) {
            var roll = SourceCrtRandomStreams.next(sourceCrtSessionId(),
                    SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
            int sampled = dev.capsulearena.combat.SourceSpecialStrikePacket.missilePacket(base, roll.scalar());
            recordAttackPacketTelemetry(new SourceCombatItemWeaponRuntime.PacketDamage(
                    weaponDamage, sampled, roll.rawValue(), roll.scalar(), roll.scalar(), false));
            damage[index] = ArenaStatAdapter.toMinecraftDamage(applySourceSpecialFeature13(slot, sampled));
        }
        return damage;
    }

    private SourceFatalAttackPower activeFatalAttackPower() {
        var power = SourceUnitSkillStats.resolveFatalAttackPower(getSourceEffectiveUnitSkillIds());
        var equipment = SourceEquipmentSkillRegistry.getProfile(getSourceEquipmentSkillId());
        if (equipment != null && equipment.runtimeSupported()
                && equipment.isActive(getHealth(), getMaxHealth())) {
            power = power.accumulate(equipment.featureRaw() == 13 && equipment.fatalAttackPowerRaw() > 0,
                    equipment.fatalAttackPowerRaw());
        }
        return power;
    }

    /** Feature 13 on a special's sampled packet, recording the fatal telemetry. */
    private int applySourceSpecialFeature13(WeaponSlot slot, int sampled) {
        var fatal = slot.getSpecialAttackFamily().isSpecial() ? activeFatalAttackPower() : SourceFatalAttackPower.NONE;
        int packet = fatal.active()
                ? dev.capsulearena.combat.SourceSpecialStrikePacket.awakened(sampled, fatal.multiplier()) : sampled;
        entityData.set(LAST_FATAL_ATTACK_AWAKENED, fatal.active());
        entityData.set(LAST_FATAL_ATTACK_POWER_RAW, fatal.effectivePercent());
        entityData.set(LAST_FATAL_ATTACK_MULTIPLIER_BITS, Float.floatToRawIntBits(fatal.multiplier()));
        entityData.set(LAST_FATAL_ATTACK_PACKET_DAMAGE_BEFORE, sampled);
        entityData.set(LAST_FATAL_ATTACK_PACKET_DAMAGE_AFTER, packet);
        if (fatal.active())
            entityData.set(FATAL_ATTACK_AWAKENING_SEQUENCE, entityData.get(FATAL_ATTACK_AWAKENING_SEQUENCE) + 1);
        return packet;
    }

    private int sourceRangedSpecialProjectileId=-1;
    private dev.capsulearena.combat.SourceRangedPreparationPose.Sample sourceRangedReleasePose;
    public dev.capsulearena.combat.SourceRangedPreparationPose.Sample getSourceRangedReleasePose(){return sourceRangedReleasePose;}
    private Vec3 sourceRangedReleaseStart;
    public Vec3 getSourceRangedReleaseStart(){return sourceRangedReleaseStart;}
    public int getSourceRangedSpecialProjectileId(){return sourceRangedSpecialProjectileId;}
    private boolean supportsRangedSpecialPreparation(WeaponSlot slot, UnitDefinition definition) {
        var control = slot.getSourceActionControl("sp_ranged_combo");
        return control != null && control.model().equals(definition.getModelId())
                && SourceRangedPreparationPose.supportsReleaseClock(control, slot.getSourceAnimationFrames("sp_ranged_combo"));
    }

    private void runSpecialRangedImpact(WeaponSlot slot, int currentTick) {
        // 6BFC60 disables input on ATTACK_POINT, before tracing, including a miss.
        disableSourceCameraInput();
        CombatRay ray = traceRangedTarget(slot, slot.range);
        // 6B1270 calls 6A7B30 for every literal +902 name, returns the last
        // ID, and 6BFC60 tags ONLY that ID with message29. BE3C50's empty
        // string produces no member: do not fabricate a head/origin missile.
        var definition=getUnitDefinition();
        var nodes=definition==null?List.<String>of():definition.getSourceWeaponAttachmentNodesForSlot(attackFSM.getActiveSlot());
        if (!nodes.isEmpty() && !supportsRangedSpecialPreparation(slot, definition)) {
            CapsuleArena.LOGGER.warn("[Arena special] Retiring ranged release with unsupported preparation clock: {}:{}",
                    getUnitId(), slot.getSourceWeaponId());
            finishSourceRangedMiss(currentTick);
            syncSpecialAttackSnapshot();
            return;
        }
        var control = slot.getSourceActionControl("sp_ranged_combo");
        for(int member=0;member<nodes.size();member++){
            var p=ModEntities.PROJECTILE.get().create(level());
            if(p==null)throw new IllegalStateException("ranged-special projectile construction failed");
            sourceRangedReleasePose=SourceRangedPreparationPose.sample(control,
                    slot.getSourceAnimationFrames("sp_ranged_combo"),nodes.get(member));
            Vec3 start;
            if(sourceRangedReleasePose.nodeAbsent())start=combatOrigin();
            else{
                var origin=UnitRegistry.getUnit(getModelOriginFormId());
                if(origin==null)throw new IllegalStateException("missing initial model origin identity");
                var idle=origin.getAnimationLocation(dev.capsulearena.data.AnimationSlot.WAIT_01);
                float floor=dev.capsulearena.combat.SourceRangedPreparationPose.originFloor(origin.getModelId(),idle==null?"":
                        idle.getPath().replace((ContentIdentity.root()+"/animations/"),"").replace(".ani",""));
                start=dev.capsulearena.client.animation.SourceHardpointTransform.worldPosition(sourceRangedReleasePose.modelWorld(),
                        getSourceModelBaseScaleBlocks()*getSourceCombatItemModelScale(),getYRot(),floor,position());
            }
            p.configureMoving(this,slot,start,ray.endpoint().subtract(start),
                    ray.target()==null?-1:ray.target().getId(),getSourceEffectiveWeaponRange(slot));
            sourceRangedReleaseStart=start;
            p.setSourceAttackMember(member,false);
            p.setSourceRangedSpecialControl(member==nodes.size()-1);
            sourceRangedSpecialProjectileId=p.getId();
            level().addFreshEntity(p);
        }
    }

    /** MC callback carrier for original OBJ_MSG28/BA0 identity join. Not an
     * ordinary damage packet. A removed/interrupted/older action cannot acquire
     * targets or enter a new cinematic through a stale missile. */
    public boolean resolveSourceRangedSpecialProjectile(ArenaProjectileEntity projectile,
            @Nullable LivingEntity primary,Vec3 point,boolean collision) {
        if(level().isClientSide||attackFSM==null||projectile==null||!isAlive()
                ||projectile.getOwner()!=this||projectile.getId()!=sourceRangedSpecialProjectileId
                ||projectile.getSourceWeaponId()!=specialAttackSession.getSourceWeaponId()
                ||attackFSM.getCurrentState()!=AttackState.SPECIAL_RANGED_ATTACK
                ||specialAttackSession.getPhase()!=SpecialAttackPhase.PROJECTILE_RELEASE)return false;
        sourceRangedSpecialProjectileId=-1;
        WeaponSlot slot=attackFSM.getWeaponSlot(attackFSM.getActiveSlot());
        if(!collision){finishSourceRangedMiss(tickCount);syncSpecialAttackSnapshot();return true;}
        resolveSpecialRangedImpact(slot,primary,point,tickCount);
        syncSpecialAttackSnapshot();return true;
    }

    private void resolveSpecialRangedImpact(WeaponSlot slot,@Nullable LivingEntity primary,Vec3 point,int currentTick) {
        specialAttackSession.setRangedCapturePoint(new SpecialAttackSession.Anchor(point.x,point.y,point.z));
        // CMissile::splash (0x0064F770) uses the missile contact position and
        // weapon +0x9C sphere radius. Its AttackStyle=2 branch skips ordinary
        // +0xD04/+0xD08 additions. Terrain contact can still supply area targets;
        // no living direct target is required for that source splash scan.
        float radius = dev.capsulearena.combat.SourceSpecialControlRuntime
                .splashRadiusBlocks(slot.getSourceProfile().collisionRadiusRaw());
        SourceMeleeCollision.Sphere splash = new SourceMeleeCollision.Sphere(point, radius);
        List<LivingEntity> targets = level().getEntitiesOfClass(
                LivingEntity.class, splash.bounds().inflate(
                        SourceMeleeCollision.MAX_CURRENT_TARGET_SPHERE_RADIUS_BLOCKS),
                this::isValidCombatTarget);
        // The source server preserves request order; it does not sort nearest.
        // Source quadtree order is not available in Minecraft. Keep direct
        // contact first, then stable entity order as the named spatial adapter.
        targets.sort(Comparator.comparingInt(Entity::getId));
        if(primary!=null&&isValidCombatTarget(primary)){targets.remove(primary);targets.addFirst(primary);}

        int remaining = SpecialAttackSession.MAX_RANGED_TARGETS;
        List<LivingEntity> acceptedTargets = new ArrayList<>();
        // 4C8310 copies the caster's OLD timestamp to every accepted target,
        // then refreshes the caster. Do not refresh once per target.
        int sourceCaptureSeconds=sourceServerHurtRecord.snapshot().sinceSeconds();
        for (LivingEntity target : targets) {
            int sourceStatus = target instanceof UnitEntity machine
                    ? machine.getSourceServerHurtStateRaw() : 1;
            if (!dev.capsulearena.combat.SourceSpecialControlRuntime.acceptsStrikeTarget(
                    target.isAlive(), sourceStatus, target.isInvulnerable())) continue;
            if (target != primary) {
                SourceMeleeCollision.Sphere sourceSphere = sourceMeleeTargetSphere(target);
                boolean intersects = radius > 0.0f && (sourceSphere != null
                        ? splash.intersects(sourceSphere) : splash.intersects(target.getBoundingBox()));
                if (!intersects) continue;
            }
            if (specialAttackSession.getPrimaryTargetId() < 0) {
                specialAttackSession.setPrimaryTargetId(target.getId());
                setCurrentSourceUnitStatus(SourceUnitHurtState.SPECIAL);
            }
            Vec3 anchor = target.position();
            if(target instanceof UnitEntity victim)
                victim.writeSourceServerHurtState(SourceUnitHurtState.SPECIAL_HURT,
                        dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceCaptureSeconds);
            acceptedTargets.add(target);
            specialAttackSession.addAffectedTarget(target.getId());
            if (target.isAlive()) {
                controlSpecialTarget(target, anchor);
            }
            if (--remaining <= 0) break;
        }
        // 0x6BC9C0 forms one packet per accepted target, in order, from the accepted count.
        var packets = calculateSourceSpecialMissileDamage(slot, acceptedTargets.size());
        for (int index = 0; index < acceptedTargets.size(); index++)
            specialAttackSession.retainCinematicDamage(acceptedTargets.get(index).getId(), packets[index]);
        // 6C1610 consumes the server-filtered count. A geometrical contact
        // whose entire list is rejected is also the zero-target branch.
        if (specialAttackSession.getAffectedTargetCount() == 0) {
            writeSourceServerHurtState(SourceUnitHurtState.NORMAL,
                    dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.CLEAR,0);
            finishSourceRangedMiss(currentTick);
            return;
        }
        writeSourceServerHurtState(SourceUnitHurtState.SPECIAL,
                dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceServerHurtClock.getAsInt());
        specialAttackSession.transitionTo(SpecialAttackPhase.IMPACT_CONTROL_LOCK, currentTick);
        tickControlledSpecialTargets();
        specialAttackSession.transitionTo(SpecialAttackPhase.CINEMATIC, currentTick);
    }

    private void finishSourceRangedMiss(int currentTick) {
        // 6BFC60 miss restores the unit-spec default slot; 6C1610 sends
        // UnitHurtState 1 and returns to +20. 6BCF90 release enables EAC.
        // The MC integrated authority still has no separate native reply delay.
        attackFSM.finishSourceRangedMiss(currentTick);
        var bank = dev.capsulearena.combat.SourceWeaponBank.definition(getUnitId());
        if (bank == null) throw new IllegalStateException("missing source ranged-miss default slot");
        setWeaponSlot(bank.defaultSlot());
        restorePilotWeaponSelection();
    }

    /** Current6C79C0/6C8BE0 OBS message5 -> REQ8DC/488. Damage amounts
     * retain the existing MC adapter; this does not claim native9AC arithmetic.
     * Capture has no HP/ordinary-hit sound/envelope producer. The final packet
     * requires server victim4, carries literal stun0, and must not manufacture
     * a second contact presentation. Local final KO is a separate consumer. */
    private void submitSourceCinematicFinal(WeaponSlot slot,int sourceUpdate){
        if(level().isClientSide||slot==null||!isAlive()
                ||getSourceServerHurtStateRaw()!=3
                ||!specialAttackSession.submitCinematicFinal(sourceUpdate))return;
        if (isSourceMapDefeatDeferred() && specialAttackSession.getFamily() == SpecialAttackFamily.SPECIAL_RANGED) {
            // The authoritative caster already has zero HP. Its ranged final
            // cannot reach the server damage consumer (0x4C8BEF).
            releaseControlledSpecialTargets(false);
            return;
        }
        // 4C4625/4C8BFE admit caster3, then restore caster1/time0 BEFORE
        // target HP calls. Later message5 requests therefore cannot settle the
        // same capture again even if the action corpus contains multiple5s.
        sourceSpSystem.consumePlayerCinematicCompletion(false);syncSourceSp();
        writeSourceServerHurtState(SourceUnitHurtState.NORMAL,
                dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.CLEAR,0);
        // The melee cinematic terminal sender uses zero damage while the
        // source unit's deferred-destruction latch is set.
        boolean mapDefeatedMelee = isSourceMapDefeatDeferred()
                && specialAttackSession.getFamily() == SpecialAttackFamily.SPECIAL_MELEE;
        for(var report:List.copyOf(specialAttackSession.getPendingCinematicDamage().entrySet())){
            if (mapDefeatedMelee) break;
            LivingEntity target=resolveLivingEntity(report.getKey());
            if(!isValidCombatTarget(target)||target.isInvulnerable()
                    ||target instanceof UnitEntity g&&g.getSourceServerHurtStateRaw()!=4)continue;
            var reaction=SourceHitReactionProfile.fromCinematicSpecialVictim(slot).withResolvedTargetState(
                    0,SourceUnitHurtState.NO_REACTION,"current-final8DC-488-literal-stun0-no-local-hurt");
            if(applyCombatHitNow(target,report.getValue(),knockbackDirectionTo(target),0,reaction,
                    false,null,slot,false,null,null,true,null,true))
                specialAttackSession.recordCinematicFinalAcceptedTarget();
        }
        // Client caster pose may stay SPECIAL during the separate Lua tail.
        releaseControlledSpecialTargets(true);
    }
    public boolean isSourceCinematicFinalSubmitted(){return specialAttackSession.isCinematicFinalSubmitted();}
    public int getSourceCinematicFinalSourceUpdate(){return specialAttackSession.getCinematicFinalSourceUpdate();}
    public int getSourceCinematicFinalAcceptedTargets(){return specialAttackSession.getCinematicFinalAcceptedTargets();}

    private void updateSourceFakeFunnelSpecial(WeaponSlot slot) {
        if (level().isClientSide || slot == null || attackFSM == null) return;
        SourceFakeFunnelSpecialRegistry.Profile profile =
                SourceFakeFunnelSpecialRegistry.forWeapon(slot.getSourceWeaponId());
        if (profile == null) {
            clearSourceFakeFunnelSpecial();
            return;
        }
        int unitId;
        try {
            unitId = Integer.parseInt(getUnitId());
        } catch (NumberFormatException ignored) {
            clearSourceFakeFunnelSpecial();
            return;
        }
        if (!profile.unitIds().contains(unitId)) {
            clearSourceFakeFunnelSpecial();
            return;
        }
        int scriptIndex = attackFSM.getActiveScriptAnimationIndex();
        LivingEntity target = resolveLivingEntity(
                specialAttackSession.getPrimaryTargetId());
        boolean active = profile.activeAtActionIndex(scriptIndex)
                && isValidCombatTarget(target);
        if (!active) {
            clearSourceFakeFunnelSpecial();
            return;
        }
        activeFakeFunnelProxyIds.removeIf(entityId -> {
            Entity entity = level().getEntity(entityId);
            return !(entity instanceof ArenaProjectileEntity projectile)
                    || projectile.isRemoved()
                    || !projectile.isSourceFakeFunnelProxy();
        });
        if (activeFakeFunnelProxyIds.isEmpty()) {
            double searchRadius = Math.max(16.0,
                    ArenaCombatSpatialAdapter.toMinecraftRange(profile.rangeRaw()) + 16.0);
            for (ArenaProjectileEntity existing : level().getEntitiesOfClass(
                    ArenaProjectileEntity.class,
                    getBoundingBox().inflate(searchRadius),
                    projectile -> projectile.getOwner() == this
                            && projectile.isSourceFakeFunnelProxy()
                            && projectile.getSourceWeaponId() == profile.weaponId())) {
                activeFakeFunnelProxyIds.add(existing.getId());
            }
        }
        if (!activeFakeFunnelProxyIds.isEmpty()) {
            entityData.set(ACTIVE_FAKE_FUNNEL_COUNT,
                    activeFakeFunnelProxyIds.size());
            return;
        }

        Vec3 start = sourceMuzzleOrigin(slot);
        Vec3 targetOrigin = target instanceof UnitEntity targetMachine
                ? targetMachine.getSourceCombatOrigin()
                : target.getBoundingBox().getCenter();
        Vec3 direction = targetOrigin.subtract(start);
        int spawned = 0;
        for (int fakeFunnelId : profile.fakeFunnelIds()) {
            ArenaProjectileEntity proxy = ModEntities.PROJECTILE.get().create(level());
            if (proxy == null) continue;
            proxy.configureFakeFunnelPresentation(
                    this, slot, start, direction, target.getId(),
                    fakeFunnelId, profile);
            if (level().addFreshEntity(proxy)) {
                activeFakeFunnelProxyIds.add(proxy.getId());
                proxy.completeSourceFunnelInitializationSound();
                spawned++;
            }
        }
        entityData.set(ACTIVE_FAKE_FUNNEL_COUNT, spawned);
        entityData.set(LAST_FAKE_FUNNEL_SCRIPT, profile.scriptFile());
        CapsuleArena.LOGGER.info(
                "[Arena fake-funnel] enable owner={} weapon={} script={} function={} window={}..{} index={} target={} spawned={}",
                getId(), slot.getSourceWeaponId(), profile.scriptFile(),
                profile.function(), profile.startActionIndex(),
                profile.endActionIndex(), scriptIndex, target.getId(), spawned);
    }

    private void clearSourceFakeFunnelSpecial() {
        if (level().isClientSide) return;
        for (int entityId : activeFakeFunnelProxyIds) {
            Entity entity = level().getEntity(entityId);
            if (entity instanceof ArenaProjectileEntity projectile
                    && projectile.isSourceFakeFunnelProxy()) {
                projectile.discard();
            }
        }
        activeFakeFunnelProxyIds.clear();
        entityData.set(ACTIVE_FAKE_FUNNEL_COUNT, 0);
    }

    private void moveServerTowardCombatTarget(LivingEntity target, float range) {
        Vec3 offset = target.position().subtract(position());
        Vec3 horizontal = new Vec3(offset.x, 0.0, offset.z);
        double stopRange = Math.max(1.0, range + target.getBbWidth() * 0.5);
        if (horizontal.length() <= stopRange || horizontal.lengthSqr() < 1.0E-6) return;
        Vec3 direction = horizontal.normalize();
        double stepLength = Math.min(SPECIAL_APPROACH_SPEED,
                Math.max(0.0, horizontal.length() - stopRange));
        Vec3 step = direction.scale(stepLength);
        setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
        move(MoverType.SELF, step);
        setDeltaMovement(step.x, getDeltaMovement().y, step.z);
        hasImpulse = true;
    }

    private SourceMeleeCollision.Dimensions sourceMeleeCollisionDimensions(
            WeaponSlot slot) {
        UnitDefinition definition = getUnitDefinition();
        float unitScaleRaw25B = definition != null
                && definition.getSourceMovementProfile() != null
                ? definition.getSourceMovementProfile().unitScaleRaw25B() : 0.0f;
        return SourceMeleeCollision.resolveDimensions(
                slot.getSourceProfile(), unitScaleRaw25B,
                getSourceSpeedMultiplier(),
                getSourceMeleeSphereRadiusMultiplier());
    }

    @Nullable
    private SourceMeleeCollision.Sphere sourceMeleeTargetSphere(LivingEntity target) {
        if (!(target instanceof UnitEntity machine)) return null;
        UnitDefinition definition = machine.getUnitDefinition();
        if (definition == null || definition.getSourceMovementProfile() == null) return null;
        var profile = definition.getSourceMovementProfile();
        return SourceMeleeCollision.resolveTargetUnitSphere(
                // R keeps this model's local sphere, but BF5540 copies the
                // outgoing model's live orientation scale into it. The new
                // form's spec scalar is not another scene-scale write.
                machine.position(), machine.getSourceModelBaseScaleRaw(),
                profile.unitExtentRaw31E(), profile.unitCollisionCenterYRaw322());
    }

    /**
     * Sweep the attacker's literal CUnit scene sphere through one adapted
     * tracking displacement. Packaged units use sphere-sphere contact;
     * vanilla LivingEntities retain the explicit AABB adapter.
     */
    private MeleeTrackingSweep sweepMeleeTrackingContact(
            LivingEntity target, Vec3 displacement) {
        return sweepMeleeTrackingContact(target, displacement, Vec3.ZERO);
    }

    private MeleeTrackingSweep sweepMeleeTrackingContact(
            LivingEntity target, Vec3 displacement, Vec3 originOffset) {
        if (target == null || displacement.lengthSqr() < 1.0E-12) {
            return new MeleeTrackingSweep(displacement, false);
        }
        SourceMeleeCollision.Sphere ownerSphere = sourceMeleeTargetSphere(this);
        if (ownerSphere == null) return new MeleeTrackingSweep(displacement, false);
        ownerSphere = new SourceMeleeCollision.Sphere(
                ownerSphere.center().add(originOffset), ownerSphere.radiusBlocks());
        SourceMeleeCollision.Sphere targetSphere = sourceMeleeTargetSphere(target);
        double hitFraction = Double.NaN;
        if (targetSphere != null) {
            Vec3 relative = ownerSphere.center().subtract(targetSphere.center());
            double radius = ownerSphere.radiusBlocks() + targetSphere.radiusBlocks();
            double a = displacement.lengthSqr();
            double b = relative.dot(displacement);
            double c = relative.lengthSqr() - radius * radius;
            if (c <= 0.0) {
                hitFraction = 0.0;
            } else {
                double discriminant = b * b - a * c;
                if (discriminant >= 0.0 && a > 1.0E-12) {
                    double entry = (-b - Math.sqrt(discriminant)) / a;
                    if (entry >= 0.0 && entry <= 1.0) hitFraction = entry;
                }
            }
        } else {
            AABB expanded = target.getBoundingBox().inflate(ownerSphere.radiusBlocks());
            Vec3 start = ownerSphere.center();
            if (expanded.contains(start)) {
                hitFraction = 0.0;
            } else {
                Optional<Vec3> hit = expanded.clip(start, start.add(displacement));
                if (hit.isPresent()) {
                    hitFraction = hit.get().distanceTo(start) / displacement.length();
                }
            }
        }
        if (!Double.isFinite(hitFraction)) {
            return new MeleeTrackingSweep(displacement, false);
        }
        // Retain a tiny separation so Minecraft's push/collision resolution
        // cannot move the carrier through the authenticated contact surface.
        double separationFraction = 1.0E-4 / Math.max(displacement.length(), 1.0E-12);
        double permitted = Math.clamp(hitFraction - separationFraction, 0.0, 1.0);
        return new MeleeTrackingSweep(displacement.scale(permitted), true);
    }

    private record MeleeTrackingSweep(Vec3 displacement, boolean targetContact) {}

    private void runSpecialMapWeaponImpact(WeaponSlot slot, int currentTick) {
        // 006C2370 queries terrain from camera and muzzle, then the entire
        // oriented volume. Ordinary victims never shorten the beam.
        CombatRay ray = traceMapWeaponTerrain(slot);
        if (dev.capsulearena.combat.SourceMapWeaponTiming.find(getUnitId(),slot)!=null) {
            clearSourceMapTrace();
            sourceMapTrace=ModEntities.PROJECTILE.get().create(level());
            if (sourceMapTrace!=null) {
                sourceMapTrace.configureMapWeaponTrace(this,slot,sourceMuzzleOrigin(slot),ray.endpoint());
                if (level().addFreshEntity(sourceMapTrace)) entityData.set(MAP_TRACE_ENTITY_ID,sourceMapTrace.getId());
                else sourceMapTrace=null;
            }
        } else spawnDeliveryEnvelope(slot, ray, false); // Explicitly unresolved nonstandard/script path.
        applySourceMapWeaponPulse(slot,ray,currentTick,
                dev.capsulearena.combat.SourceMapWeaponTiming.find(getUnitId(),slot)!=null);
    }

    private void applySourceMapWeaponPulse(WeaponSlot slot, CombatRay ray, int currentTick, boolean literal) {
        applySourceMapWeaponPulse(slot,ray,currentTick,literal,false,false);
    }

    private void applySourceMapWeaponPulse(WeaponSlot slot, CombatRay ray, int currentTick,
            boolean literal,boolean clear,boolean suppressed) {
        if(literal){
            if(clear)entityData.set(MAP_CLEAR_QUERY_COUNT,getSourceMapClearQueryCount()+1);
            else entityData.set(MAP_DAMAGE_PULSE_COUNT,getSourceMapDamagePulseCount()+1);
            sourceMapLastVictims.clear();
        }
        var volume = SourceMapWeaponVolume.create(
                sourceAimVector(sourceMuzzleOrigin(slot)), sourceAimVector(ray.endpoint()),
                slot.getSourceProfile().collisionWidthRaw(), slot.getSourceProfile().collisionHeightRaw());
        List<LivingEntity> targets = sourceVolumeTargets(volume);
        Vec3 muzzle = sourceMuzzleOrigin(slot);
        // Native scene enumeration order is not available in Minecraft. Keep
        // deterministic nearest-muzzle/id ordering as an explicit adapter.
        targets.sort(Comparator.<LivingEntity>comparingDouble(target -> target.distanceToSqr(muzzle))
                .thenComparingInt(LivingEntity::getId));
        int remaining = dev.capsulearena.combat.SourceMapWeaponVolume.MAX_TARGETS;
        for (LivingEntity target : targets) {
            if (remaining == dev.capsulearena.combat.SourceMapWeaponVolume.MAX_TARGETS)
                specialAttackSession.setPrimaryTargetId(target.getId());
            if(literal)sourceMapLastVictims.add(target.getId());
            float packet=literal?calculateSourceMapPacketDamage(slot,target):calculateCombatDamage(slot,target,0);
            // 6C2370 -> 6C5380 is a direct word producer, independent of
            // 6958E0's ordinary kind-4 exclusion and the A7E HP-packet gate.
            if(literal)publishSourceStatusOneHitWord(target,slot);
            if(suppressed) {
                // The native clear still computes local feedback/RNG, but A7E blocks the HP packet.
                spawnImpactEnvelope(target,SourceHitReactionProfile.fromMapWeaponSlot(slot));
                if(--remaining<=0)break;
                continue;
            }
            applyCombatHit(target, packet,
                    knockbackDirectionTo(target), literal?0.0f:0.25f,
                    SourceHitReactionProfile.fromMapWeaponSlot(slot), true);
            if(literal)entityData.set(MAP_DAMAGE_HIT_COUNT,getSourceMapDamageHitCount()+1);
            specialAttackSession.addAffectedTarget(target.getId());
            if (--remaining <= 0) break;
        }
        specialAttackSession.transitionTo(SpecialAttackPhase.MAP_WEAPON_VOLUME, currentTick);
    }

    private List<LivingEntity> sourceVolumeTargets(SourceMapWeaponVolume volume) {
        var center = volume.center();
        var extent = volume.extent();
        AABB bounds = new AABB(center.x() - extent.x(), center.y() - extent.y(), center.z() - extent.z(),
                center.x() + extent.x(), center.y() + extent.y(), center.z() + extent.z())
                .inflate(SourceMeleeCollision.MAX_CURRENT_TARGET_SPHERE_RADIUS_BLOCKS);
        Predicate<LivingEntity> intersectsVolume = target -> {
            if (!isValidCombatTarget(target)) return false;
            var sphere = sourceMeleeTargetSphere(target);
            if (sphere != null) {
                return volume.intersectsSphere(sourceAimVector(sphere.center()), sphere.radiusBlocks());
            }
            AABB box = target.getBoundingBox();
            return volume.intersectsBox(sourceAimVector(new Vec3(box.minX, box.minY, box.minZ)),
                    sourceAimVector(new Vec3(box.maxX, box.maxY, box.maxZ)));
        };
        if (level() instanceof ServerLevel server && sourceVolumeNeedsLoadedEntityScan(server, bounds)) {
            // Wide authored volumes can overflow vanilla's packed section keys or
            // make it traverse millions of empty columns. Use the same visible
            // entity index and collision predicates without querying by section.
            List<LivingEntity> targets = new ArrayList<>();
            for (Entity entity : server.getAllEntities()) {
                if (entity instanceof LivingEntity target && bounds.intersects(target.getBoundingBox())
                        && intersectsVolume.test(target)) {
                    targets.add(target);
                }
            }
            return targets;
        }
        return level().getEntitiesOfClass(LivingEntity.class, bounds, intersectsVolume);
    }

    private static boolean sourceVolumeNeedsLoadedEntityScan(ServerLevel level, AABB bounds) {
        double sectionSize = SectionPos.SECTION_SIZE;
        if (bounds.getXsize() > level.getChunkSource().getLoadedChunksCount() * sectionSize) {
            return true;
        }
        // Leave a section of headroom for vanilla's padded query and its exclusive end key.
        SectionPos min = SectionPos.of(BlockPos.containing(
                bounds.minX - sectionSize, bounds.minY - sectionSize, bounds.minZ - sectionSize));
        SectionPos max = SectionPos.of(BlockPos.containing(
                bounds.maxX + sectionSize, bounds.maxY + sectionSize, bounds.maxZ + sectionSize));
        return !min.equals(SectionPos.of(min.asLong())) || !max.equals(SectionPos.of(max.asLong()));
    }

    private float calculateSourceMapPacketDamage(WeaponSlot slot,LivingEntity target) {
        var targetRoll=SourceCrtRandomStreams.next(sourceCrtSessionId(),SourceCrtRandomStreams.Consumer.MAP_SPECIAL_TARGET_SCALAR).roll();
        var packetRoll=SourceCrtRandomStreams.next(sourceCrtSessionId(),SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
        float fatal=activeFatalAttackPower().multiplier();
        // The recipient predicate at 674AFB uses its separate custom feature bank (411170).
        boolean protectedTarget=target instanceof UnitEntity mech
                && mech.sourceCustomGaugeInputs.customFeatures().query(13)
                    == dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES;
        // Slot3 makes 68CD10 return zero. Style2 bypasses ordinary attack/defense/type affinity.
        var result=dev.capsulearena.combat.SourceMapDamagePacket.resolve(
                ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(0)),targetRoll.rawValue(),packetRoll.rawValue(),
                fatal,protectedTarget,isSourceAttackMaximizerActive(),getRiderPlayer()==null);
        recordAttackPacketTelemetry(new SourceCombatItemWeaponRuntime.PacketDamage(result.targetInteger(),result.packetInteger(),
                packetRoll.rawValue(),SourceAttackRandom.scalarFromRaw(packetRoll.rawValue()),result.packetScalar(),isSourceAttackMaximizerActive()));
        return ArenaStatAdapter.toMinecraftDamage(result.packetInteger());
    }

    private boolean finishSourceMapVictims(WeaponSlot slot) {
        // A7E is set INSIDE the nonzero-id loop, not unconditionally on clear.
        // MC living actors map to the ordinary local-unit branch; native NPC immunity modes remain open.
        boolean suppressed=!sourceMapLastVictims.isEmpty();
        for(int id:sourceMapLastVictims) {
            LivingEntity target=resolveLivingEntity(id);
            if(target instanceof UnitEntity mech&&mech.isAlive()&&mech.getAttackFSM()!=null) {
                // A39 has its own source-state1/protection gate and writes the
                // server timestamp before the client no-HP state2 notification.
                if(mech.getSourceServerHurtStateRaw()!=1||mech.isInvulnerable())continue;
                mech.writeSourceServerHurtState(SourceUnitHurtState.KNOCKDOWN,
                        dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceServerHurtClock.getAsInt());
                mech.recordSourceHitReaction(SourceHitReactionProfile.fromMapClearSlot(slot));
                mech.getAttackFSM().applySourceNoDamageKnockdown(knockbackDirectionTo(mech));
            }
            else if(target!=null&&target.isAlive()) {target.hurtTime=10;target.hurtDuration=10;}
        }
        sourceMapLastVictims.clear();
        return suppressed;
    }

    private CombatRay traceMapWeaponTerrain(WeaponSlot slot) {
        Vec3 muzzle = sourceMuzzleOrigin(slot);
        // The unit's scene facing (+0x6C): the non-local aim and the "in front" test below.
        Vec3 facing = movementFacingFromYaw();
        Vec3 origin, direction;
        int passenger = getControllingPassenger() != null ? getControllingPassenger().getId() : -1;
        if (cameraAimPosition != null && cameraAimPassengerId == passenger
                && tickCount-cameraAimTick <= dev.capsulearena.combat.SourceRangedAimRuntime.SNAPSHOT_MAX_AGE_TICKS) {
            // 0x6C75AB: the local player aims from the active camera's eye along its forward, unadjusted.
            origin = cameraAimPosition;
            direction = cameraAimDirection;
        } else {
            // 0x6C763A: another unit aims from its position along its facing. With a lock target
            // (+0x3130) it aims from the muzzle node and takes only the vertical part of the
            // normalized node-to-target vector (0x6C7755..0x6C776B); a unit target's point is the
            // centre of its collision sphere.
            origin = position();
            direction = facing;
            LivingEntity target = resolveLivingEntity(getLockedTargetId());
            if (target != null) {
                Vec3 point = target.position();
                if (target instanceof UnitEntity unit && unit.getUnitDefinition() != null
                        && unit.getUnitDefinition().getSourceMovementProfile() != null) {
                    var profile = unit.getUnitDefinition().getSourceMovementProfile();
                    point = SourceMeleeCollision.resolveTargetUnitSphere(unit.position(), profile.unitScaleRaw25B(),
                            profile.unitExtentRaw31E(), profile.unitCollisionCenterYRaw322()).center();
                }
                Vec3 toward = point.subtract(muzzle);
                if (toward.lengthSqr() > 1e-12) {
                    Vec3 pitched = new Vec3(facing.x, toward.normalize().y, facing.z);
                    if (pitched.lengthSqr() > 1e-12) { origin = muzzle; direction = pitched.normalize(); }
                }
            }
        }
        // 0x6C2370 first scan: terrain along the ray up to 6000; a hit counts only when the node-to-hit
        // vector points in front of the unit's facing (0x6C2F2B); otherwise the full 6000 point.
        Vec3 far = origin.add(direction.scale(dev.capsulearena.combat.SourceMapWeaponVolume.CAMERA_FAR_BLOCKS));
        BlockHitResult firstHit = SourceLoadedTerrainClip.clip(level(),new ClipContext(
                origin,far,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
        Vec3 selected = firstHit.getType() != HitResult.Type.MISS
                && firstHit.getLocation().subtract(muzzle).dot(facing) >= 0 ? firstHit.getLocation() : far;
        // Second scan: from the node toward that point, within the weapon range.
        if (selected.distanceToSqr(muzzle) > 1e-12) direction = selected.subtract(muzzle).normalize();
        Vec3 end = muzzle.add(direction.scale(slot.range));
        BlockHitResult hit = SourceLoadedTerrainClip.clip(level(),new ClipContext(
                muzzle,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
        return new CombatRay(null,hit.getType() == HitResult.Type.MISS ? end : hit.getLocation());
    }

    private void updateSourceMapTrace() {
        if(sourceMapTrace==null)return;
        if(sourceMapTrace.isRemoved() || !isAlive() || attackFSM==null
                || attackFSM.getCurrentState()!=AttackState.SPECIAL_MAP_WEAPON_COMBO
                || hasSourceMapStopMessage()) {clearSourceMapTrace();return;}
        WeaponSlot slot=attackFSM.getWeaponSlot(3);
        if(slot==null || slot.getSourceWeaponId()!=sourceMapTrace.getSourceWeaponId()) {clearSourceMapTrace();return;}
        sourceMapTrace.updateMapWeaponTrace(sourceMuzzleOrigin(slot),traceMapWeaponTerrain(slot).endpoint());
    }

    private void clearSourceMapTrace() {
        if(sourceMapTrace!=null)sourceMapTrace.discard();
        sourceMapTrace=null;entityData.set(MAP_TRACE_ENTITY_ID,-1);
    }

    private void tickSpecialRush(WeaponSlot slot, int currentTick) {
        boolean attributedClientMotion = slot.hasAttributedSourceRushMotion();
        LivingEntity target = resolveLivingEntity(rushRuntime.getTargetId());
        if (!isValidCombatTarget(target)) {
            boolean acquiring = rushRuntime.getPhase() == RushRuntime.Phase.IDLE
                    || rushRuntime.getPhase() == RushRuntime.Phase.ACQUIRE;
            if (!attributedClientMotion || acquiring) {
                target = resolveLockedTarget(Math.max(12.0, slot.range * 2.0));
                if (target == null) target = acquireSpecialTarget(Math.max(12.0, slot.range * 2.0));
            }
            if (target == null && (!attributedClientMotion || acquiring)) {
                syncRushSnapshot();
                return;
            }
            if (target != null) {
                rushRuntime.lockTarget(target.getId());
                specialAttackSession.setPrimaryTargetId(target.getId());
            }
        }
        if (!attributedClientMotion && rushRuntime.isDamageApplied()) {
            tickControlledSpecialTargets();
            syncRushSnapshot();
            return;
        }
        if (attributedClientMotion && attackFSM != null
                && attackFSM.getCurrentState() != AttackState.SPECIAL_RUSH_COMBO) {
            // The 61-frame prepare action owns presentation but no owner
            // FORWARD events. Motion starts only in the paired combo action.
            syncRushSnapshot();
            return;
        }
        if (attributedClientMotion && rushRuntime.getSourceMotionBeginTick() < 0) {
            rushRuntime.beginSourceMotion(currentTick,java.util.Objects.requireNonNull(attackFSM.getActiveSourceActionTiming()));
        }
        if(attributedClientMotion){tickAttributedRushMessages(slot,currentTick,target);return;}
        Vec3 offset = target != null
                ? target.getBoundingBox().getCenter().subtract(combatOrigin()) : Vec3.ZERO;
        Vec3 horizontal = new Vec3(offset.x, 0.0, offset.z);
        if (horizontal.length() > RushRuntime.PROVISIONAL_IMPACT_DISTANCE) {
            double sourceStep = RushRuntime.PROVISIONAL_APPROACH_SPEED;
            if (sourceStep <= 0.0) {
                syncRushSnapshot();
                return;
            }
            Vec3 direction = horizontal.normalize();
            Vec3 step = direction.scale(Math.min(
                    sourceStep,
                    horizontal.length() - RushRuntime.PROVISIONAL_IMPACT_DISTANCE));
            setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
            move(MoverType.SELF, step);
            setDeltaMovement(step.x, getDeltaMovement().y, step.z);
            hasImpulse = true;
            specialAttackSession.transitionTo(SpecialAttackPhase.RUSHING, currentTick);
            syncRushSnapshot();
            return;
        }
        float damage = calculateCombatDamage(slot, target, 0);
        float push = getUnitDefinition() != null && getUnitDefinition().getServerRushProfile() != null
                ? Math.clamp(getUnitDefinition().getServerRushProfile().pushDistanceRaw() * 0.1f,
                0.0f, 1.5f) : 0.0f;
        // Native Rush terminal/contact 6BDFA0 -> 6BE28D has its own mode0
        // word, before target HP/status changes. It is not ordinary kind4 feedback.
        publishSourceStatusOneHitWord(target,slot);
        boolean rushTargetAdmitted=!(target instanceof UnitEntity mech)
                ||mech.getSourceServerHurtStateRaw()==1&&!mech.isInvulnerable();
        boolean rushAccepted=rushTargetAdmitted&&applyCombatHit(target, damage, knockbackDirectionTo(target), push,
                SourceHitReactionProfile.fromVersionedRushSlot(slot), true);
        if(rushAccepted&&target instanceof UnitEntity victim&&victim.isAlive())
            victim.writeSourceServerHurtState(SourceUnitHurtState.KNOCKDOWN,
                    dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceServerHurtClock.getAsInt());
        rushRuntime.markDamageForTarget(target.getId());
        specialAttackSession.addAffectedTarget(target.getId());
        rushRuntime.impact(currentTick);
        specialAttackSession.transitionTo(SpecialAttackPhase.RUSH_IMPACT, currentTick);
        setDeltaMovement(Vec3.ZERO);
        CapsuleArena.LOGGER.info(
                "[Arena rush] impact owner={} weapon={} target={} damage={} start={} end={} exactContact={}",
                getId(), slot.getSourceWeaponId(), target.getId(), damage,
                rushRuntime.getStartPosition(), position(), attributedClientMotion);
        syncRushSnapshot();
    }

    /** Original ComboUpdate performs a fresh point query for each reached
     * message1, and a separate no-HP terminal query for message5. */
    private void tickAttributedRushMessages(WeaponSlot slot,int tick,@Nullable LivingEntity target) {
        var steps=rushRuntime.advanceSourceClock();
        Vec3 heading=new Vec3(rushRuntime.getSourceHeadingX(),0,rushRuntime.getSourceHeadingZ());
        for(var step:steps){
            Vec3 planned=heading.scale(step.forwardRaw()/40.0);
            if(getRiderPlayer()==null&&!planned.equals(Vec3.ZERO)){
                move(MoverType.SELF,sweepRushSceneBodies(position(),planned));
                setDeltaMovement(0,getDeltaMovement().y,0);hasImpulse=true;
            }
            for(var message:step.messages()){
                if(message.value()==1){rushRuntime.beginDamagePulse();applySourceRushPulse(slot,tick,false,step.sourceUpdate(),message.frame());}
                else if(message.value()==5&&rushRuntime.getFinishQueryCount()==0){rushRuntime.beginFinishQuery();applySourceRushPulse(slot,tick,true,step.sourceUpdate(),message.frame());}
            }
        }
        syncRushSnapshot();
    }

    private void applySourceRushPulse(WeaponSlot slot,int tick,boolean terminal,int update,int frame) {
        Vec3 heading=new Vec3(rushRuntime.getSourceHeadingX(),0,rushRuntime.getSourceHeadingZ());
        var dimensions=sourceMeleeCollisionDimensions(slot);
        var point=new SourceMeleeCollision.Sphere(position().add(heading.scale(dimensions.forwardOffsetBlocks()))
                .add(0,dimensions.verticalOffsetBlocks(),0),dimensions.radiusBlocks());
        var targets=level().getEntitiesOfClass(LivingEntity.class,point.bounds()
                .inflate(SourceMeleeCollision.MAX_CURRENT_TARGET_SPHERE_RADIUS_BLOCKS+dimensions.verticalOffsetBlocks()),this::isValidCombatTarget);
        targets.sort(Comparator.comparingInt(Entity::getId));int admitted=0;
        for(var candidate:targets){
            if(admitted>=SpecialAttackSession.MAX_RANGED_TARGETS)break;
            var sphere=sourceMeleeTargetSphere(candidate);
            // Named non-original short-mob adaptation, not a source lane/cone.
            AABB box=candidate.getBoundingBox().inflate(0,dimensions.verticalOffsetBlocks(),0);
            boolean inside=sphere!=null?point.intersects(sphere):point.intersects(box);
            // MoverType boundary projection at large MC coordinates can leave
            // a radius-zero point a few double ULPs outside the computed surface.
            // This is a coordinate-arithmetic envelope, not a gameplay radius/lane.
            if(!inside){
                Vec3 center=point.center();
                double ulp=16*Math.max(Math.ulp(center.x),Math.max(Math.ulp(center.y),Math.ulp(center.z)))
                        +.5*Math.ulp(candidate.getBbWidth()); // Float32 AABB extents mixed with double projected positions.
                if(sphere!=null)inside=center.distanceTo(sphere.center())<=sphere.radiusBlocks()+ulp;
                else inside=center.x>=box.minX-ulp&&center.x<=box.maxX+ulp&&center.y>=box.minY-ulp
                        &&center.y<=box.maxY+ulp&&center.z>=box.minZ-ulp&&center.z<=box.maxZ+ulp;
            }
            if(!inside||!rushRuntime.admitPulseTarget(candidate.getId()))continue;
            float damage=calculateSourceMapPacketDamage(slot,candidate); // style2/range8 also uses6749A0 /21 + two scalar calls.
            if(terminal){
                if(candidate instanceof UnitEntity mech&&mech.getAttackFSM()!=null){
                    if(mech.getSourceServerHurtStateRaw()!=1||mech.isInvulnerable())continue;
                    mech.writeSourceServerHurtState(SourceUnitHurtState.KNOCKDOWN,
                            dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceServerHurtClock.getAsInt());
                    mech.recordSourceHitReaction(SourceHitReactionProfile.fromVersionedRushSlot(slot));
                    mech.getAttackFSM().applySourceNoDamageKnockdown(heading);
                    mech.getAttackFSM().publishCommittedState();mech.syncAttackFsmSnapshot();
                }else{candidate.hurtTime=10;candidate.hurtDuration=10;}
                spawnImpactEnvelope(candidate,SourceHitReactionProfile.fromVersionedRushSlot(slot),point.center());
            }else{
                rushRuntime.recordDamageHit();
                rushRuntime.markDamageForTarget(candidate.getId());
                publishSourceStatusOneHitWord(candidate,slot);
                applyCombatHit(candidate,damage,heading,0,SourceHitReactionProfile.fromRushDamagePulse(slot),false);
                spawnImpactEnvelope(candidate,SourceHitReactionProfile.fromRushDamagePulse(slot),point.center());
                rushRuntime.impact(tick);specialAttackSession.transitionTo(SpecialAttackPhase.RUSH_IMPACT,tick);
                specialAttackSession.addAffectedTarget(candidate.getId());
            }
            admitted++;
            CapsuleArena.LOGGER.info("[Arena rush pulse] owner={} target={} tick={} sourceUpdate={} frame={} terminal={} packet={} hp={} nativePoint={}",
                    getId(),candidate.getId(),tick,update,frame,terminal,damage,candidate.getHealth(),point);
        }
        CapsuleArena.LOGGER.info("[Arena rush pulse query] owner={} tick={} update={} frame={} terminal={} admitted={} point={} candidates={}",
                getId(),tick,update,frame,terminal,admitted,point,targets.stream().map(e->e.getId()+":"+e.getBoundingBox()).toList());
    }

    /** OBS1000 calls6BEAB0 with no attack target/contact sphere. Reuse the
     * existing body-sphere sweep for all nearby living scene bodies, including
     * allies/non-selected units. World shapes still resolve in Minecraft move.
     * Sphere/AABB clipping is the declared MC adapter, not native OBB sliding. */
    private Vec3 sweepRushSceneBodies(Vec3 ownerBase, Vec3 displacement) {
        if (displacement.lengthSqr() < 1.0E-12) return displacement;
        var sphere=sourceMeleeTargetSphere(this);
        if(sphere==null)return displacement;
        Vec3 offset=ownerBase.subtract(position());
        var bounds=sphere.bounds().move(offset).expandTowards(displacement)
                .inflate(SourceMeleeCollision.MAX_CURRENT_TARGET_SPHERE_RADIUS_BLOCKS);
        Vec3 permitted=displacement;
        for(var body:level().getEntitiesOfClass(LivingEntity.class,bounds,
                candidate->candidate!=this&&candidate.isAlive()&&!candidate.isSpectator()
                        &&!hasPassenger(candidate)&&!candidate.hasPassenger(this))){
            var swept=sweepMeleeOwnerMotion(body.getId(),displacement,offset);
            if(swept.lengthSqr()<permitted.lengthSqr())permitted=swept;
        }
        return permitted;
    }

    private void syncRushSnapshot() {
        if(rushRuntime.getPhase()!=RushRuntime.Phase.IDLE)
            sourceJumpAction.loseStartMembershipProvenance("accepted-rush-phase");
        entityData.set(RUSH_PHASE, rushRuntime.getPhase().name());
        entityData.set(RUSH_TARGET_ID, rushRuntime.getTargetId());
        entityData.set(RUSH_DAMAGE_PULSES,rushRuntime.getDamagePulseCount());
        entityData.set(RUSH_FINISH_QUERIES,rushRuntime.getFinishQueryCount());
        entityData.set(RUSH_DAMAGE_HITS,rushRuntime.getDamageHitCount());
    }

    private void controlSpecialTarget(LivingEntity target, Vec3 anchor) {
        if (!specialAttackSession.addControlledTarget(target.getId(),
                new SpecialAttackSession.Anchor(anchor.x, anchor.y, anchor.z))) return;
        dev.capsulearena.combat.CinematicTargetMotionControl.acquire(this, target);
        if (target instanceof UnitEntity targetMachine && targetMachine.getAttackFSM() != null)
            targetMachine.enterSourceSpecialHurt(getId());
        freezeLivingTargetAt(target, anchor);
    }

    /** The victim side of a special's capture: current 6C0620/6C1160 disable the target
     * CUnit; the separately labelled alternate-server Rush retains its existing control
     * suppression. */
    public void enterSourceSpecialHurt(int ownerId) {
        if (level().isClientSide || attackFSM == null) return;
        disableSourceCameraInput();
        entityData.set(SPECIAL_HURT_OWNER_ID, ownerId);
        setCurrentSourceUnitStatus(SourceUnitHurtState.SPECIAL_HURT);
        attackFSM.applyExternalSpecialHurt();
    }

    /** The victim side of a special's release. A completed cinematic routes the local
     * state 2 of 6BC120 (melee) and 6BC300 (ranged): SyncUnitHurtState 0x6D84B0 queues
     * Knockdown, whose init 0x6DC0E0 replaces the hurt's Jump hold with (0,0). Their final
     * server packets carry stun 0, so server state 4 and its timestamp stay independently
     * owned. Otherwise MC owned-lock cancellation uses the self-authorized NORMAL
     * acknowledgement adapter, not terminal damage. */
    public void endSourceSpecialHurt(boolean cinematicCompleted, Vec3 incomingDirection) {
        if (level().isClientSide || attackFSM == null) return;
        entityData.set(SPECIAL_HURT_OWNER_ID,-1);
        enableSourceCameraInput();
        if (cinematicCompleted && isAlive()) {
            attackFSM.finishExternalSpecialHurt(incomingDirection);
            setCurrentSourceUnitStatus(SourceUnitHurtState.KNOCKDOWN);
            attackFSM.publishCommittedState();
            setAttackState(mapAttackFsmStateToLegacy(attackFSM.getCurrentState()));
            syncAttackFsmSnapshot();
        } else {
            attackFSM.releaseExternalSpecialHurt();
            sourceServerHurtRecord.clientNormalRequest();
            setCurrentSourceUnitStatus(SourceUnitHurtState.NORMAL);
        }
    }

    private void releaseControlledSpecialTargets() {
        releaseControlledSpecialTargets(false);
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level().isClientSide) dev.capsulearena.client.ClientSetup.onUnitAddedToClientLevel(this);
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        invalidateSourceRetainedModels("model-owner-removed:" + reason);
        if(!level().isClientSide)clearSourceMapTrace();
        if (!level().isClientSide) {
            if(sourceReactionModelPublisher!=null)sourceReactionModelPublisher.close();
            // Minecraft may remove a session owner without another FSM tick.
            // Release that adapter-owned lock; removal is not a source finish
            // packet and must not manufacture terminal damage or knockdown.
            releaseControlledSpecialTargets(false);
            clearSourceFakeFunnelSpecial();
            specialAttackSession.clear();
        }
        super.remove(reason);
    }

    private void releaseControlledSpecialTargets(boolean cinematicCompleted) {
        for (int entityId : List.copyOf(specialAttackSession.getControlledTargetAnchors().keySet())) {
            LivingEntity target = resolveLivingEntity(entityId);
            dev.capsulearena.combat.CinematicTargetMotionControl.release(this, target);
            if (target instanceof UnitEntity targetMachine
                    && targetMachine.getAttackFSM() != null) {
                if(targetMachine.getSourceSpecialHurtOwnerId()!=-1
                        &&targetMachine.getSourceSpecialHurtOwnerId()!=getId())continue;
                targetMachine.endSourceSpecialHurt(cinematicCompleted, knockbackDirectionTo(target));
            }
        }
        specialAttackSession.clearControlledTargets();
    }

    private void setCurrentSourceUnitStatus(SourceUnitHurtState status) {
        if (level().isClientSide || status == null || !status.synchronizesUnitStatus()) return;
        var previousStatus = getCurrentSourceUnitStatus();
        if(status!=SourceUnitHurtState.SPECIAL_HURT)entityData.set(SPECIAL_HURT_OWNER_ID,-1);
        if(status==SourceUnitHurtState.NORMAL&&getCurrentSourceUnitStatus()!=SourceUnitHurtState.NORMAL){
            var intent=sourceTransformNotifications.normalTransition(!sourcePairedTransformTarget().isBlank(),getCurrentSourceUnitStatus());
            executeSourceTransformNotification(intent);
        }
        entityData.set(CURRENT_UNIT_STATUS_RAW, status.getSourceRaw());
        if(status==SourceUnitHurtState.NORMAL&&previousStatus!=status&&movementFSM!=null)
            movementFSM.acceptNormalReactionStatus();
    }

    private void writeSourceServerHurtState(SourceUnitHurtState state,
            dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite timestampWrite,int value){
        if(level().isClientSide||state==null||!state.synchronizesUnitStatus())return;
        sourceServerHurtRecord.writeState(state.getSourceRaw(),timestampWrite,value);
    }
    /** Server-only source record, never infer it from the client-visible pose. */
    public int getSourceServerHurtStateRaw(){
        if(level().isClientSide)throw new IllegalStateException("server hurt record is not a replicated client status");
        return sourceServerHurtRecord.snapshot().stateRaw();
    }
    public int getSourceServerHurtSinceSeconds(){
        if(level().isClientSide)throw new IllegalStateException("server hurt timestamp is not replicated");
        return sourceServerHurtRecord.snapshot().sinceSeconds();
    }
    public int getSourceServerHurtNowSeconds(){return sourceServerHurtClock.getAsInt();}
    public int getSourceServerHurtRecoverySequence(){return sourceServerHurtRecoverySequence;}
    public void setSourceServerHurtClockForGameTest(java.util.function.IntSupplier clock){
        if(level().isClientSide||!(Boolean.getBoolean("capsulearena.tests.enabled")||Boolean.getBoolean("capsulearena.tests.isolatedWorld")))
            throw new IllegalStateException("per-entity clock fixture outside isolated test runtime");
        sourceServerHurtClock=java.util.Objects.requireNonNull(clock);
    }
    public void setSourceServerHurtRecordForGameTest(int state,int since){
        if(level().isClientSide||!(Boolean.getBoolean("capsulearena.tests.enabled")||Boolean.getBoolean("capsulearena.tests.isolatedWorld")))
            throw new IllegalStateException("server record fixture outside isolated test runtime");
        sourceServerHurtRecord.restore(new dev.capsulearena.combat.SourceServerHurtRecord.Snapshot(state,since));
    }

    private void tickControlledSpecialTargets() {
        for (var entry : specialAttackSession.getControlledTargetAnchors().entrySet()) {
            LivingEntity target = resolveLivingEntity(entry.getKey());
            if (target != null && target.isAlive()) {
                SpecialAttackSession.Anchor anchor = entry.getValue();
                freezeLivingTargetAt(target, new Vec3(anchor.x(), anchor.y(), anchor.z()));
            }
        }
    }

    private void freezeLivingTargetAt(LivingEntity target, Vec3 anchor) {
        target.setDeltaMovement(Vec3.ZERO);
        target.setPos(anchor.x, anchor.y, anchor.z);
        if (target instanceof Mob mob) {
            mob.getNavigation().stop();
        }
    }

    @Nullable
    private LivingEntity resolveLivingEntity(int entityId) {
        if (entityId < 0) return null;
        Entity entity = level().getEntity(entityId);
        return entity instanceof LivingEntity living ? living : null;
    }

    @Nullable
    private LivingEntity acquireSpecialTarget(double range) {
        Vec3 forward = horizontalLookDirection();
        return level().getEntitiesOfClass(
                        LivingEntity.class,
                        getBoundingBox().inflate(range, Math.max(4.0, range * 0.5), range),
                        target -> isSourceAutoLockTarget(target)
                                && hasSourceCombatLineOfSight(target)
                                && target.position().subtract(position()).normalize().dot(forward) >= 0.15)
                .stream()
                .min(Comparator.comparingDouble(this::distanceToSqr))
                .orElse(null);
    }

    /**
     * Initial ordinary-attack target selection from 0x00690E70.
     * Candidates are sight/LOS filtered and the greatest view-direction dot
     * wins among the targets admitted by the unit-facing test at 0x68D610.
     * Camera direction ranks candidates independently of the admission plane.
     */
    @Nullable
    private LivingEntity acquireSourceAttackTarget(double range) {
        Vec3 view = getViewVector(1.0f);
        if (view.lengthSqr() < 1.0E-12) view = movementFacingFromYaw();
        return acquireSourceAttackTarget(range, position(), view.normalize());
    }
    private boolean admitsSourceMeleeFacing(Entity target) {
        Vec3 forward=getLookAngle(),delta=target.position().subtract(position());
        return SourceMeleeTrackingRuntime.admitsForwardTarget(forward.x,forward.y,forward.z,delta.x,delta.y,delta.z);
    }
    @Nullable
    private LivingEntity acquireSourceAttackTarget(double range, Vec3 origin, Vec3 view) {
        if (!(range > 0.0)) return null;
        return bestCameraTarget(sourceLockCandidates(range), origin, view);
    }

    public static final double MIN_CAMERA_ACQUISITION_DOT = 0.78;

    @Nullable
    private static LivingEntity bestCameraTarget(List<LivingEntity> candidates, Vec3 origin, Vec3 view) {
        return bestCameraTarget(candidates, origin, view, -Double.MAX_VALUE);
    }

    @Nullable
    private static LivingEntity bestCameraTarget(
            List<LivingEntity> candidates, Vec3 origin, Vec3 view, double minDot) {
        LivingEntity best = null;
        double bestDot = -Double.MAX_VALUE;
        for (LivingEntity target : candidates) {
            Vec3 offset = target.position().subtract(origin);
            if (offset.lengthSqr() < 1.0E-12) continue;
            double dot = offset.normalize().dot(view);
            if (dot < minDot) continue;
            if (dot > bestDot) {
                bestDot = dot;
                best = target;
            }
        }
        return best;
    }

    private List<LivingEntity> sourceLockCandidates(double range) {
        var candidates = level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(range),
                target -> isSourceOrdinaryAutoLockTarget(target)
                        && admitsSourceMeleeFacing(target)
                        && distanceToSqr(target) <= range * range
                        && hasSourceCombatLineOfSight(target));
        candidates.sort(Comparator.comparingInt(Entity::getId));
        return candidates;
    }

    private boolean pilotAutoLockHeld;
    private Direction pendingAutoLockDirection = Direction.NONE;
    @Nullable private LivingEntity pilotProjectileTarget;

    /** Idle and Sniping choose the source target before attack admission. A moving shot
     * inherits that target separately from its camera-to-muzzle flight direction. */
    private void samplePilotProjectileTarget() {
        Player rider = getRiderPlayer();
        UnitDefinition definition = getUnitDefinition();
        if (rider == null || definition == null || !isAlive() || isSourceRespawning()
                || !isSourceMatchCombatActive() || isSourceKnockdownAttackBlocked()
                || isSourceCombatItemSelected()) {
            pilotProjectileTarget = null;
            return;
        }
        double range = SourceMeleeTrackingRuntime.acquisitionRangeBlocks(
                definition.getSourceSightRaw(), getSourceSightRangeAdditionRaw());
        if (!(range > 0)) {
            pilotProjectileTarget = null;
            return;
        }
        pilotProjectileTarget = acquireCameraAttackCandidate(range, rider);
    }

    /** 690E70 ranks from the camera after the horizontal 68D610 body test. */
    @Nullable
    private LivingEntity acquireCameraAttackCandidate(double range, @Nullable Player rider) {
        Vec3 unitOrigin = position();
        List<LivingEntity> candidates = cameraAttackCandidates(range);
        boolean freshCamera = rider != null && cameraAimPosition != null && cameraAimPassengerId == rider.getId()
                && tickCount - cameraAimTick <= dev.capsulearena.combat.SourceRangedAimRuntime.SNAPSHOT_MAX_AGE_TICKS;
        return bestCameraTarget(candidates, freshCamera ? cameraAimPosition : unitOrigin,
                freshCamera ? cameraAimDirection : getViewVector(1.0f),
                freshCamera ? MIN_CAMERA_ACQUISITION_DOT : -Double.MAX_VALUE);
    }

    private double meleeAcquisitionRange() {
        UnitDefinition definition = getUnitDefinition();
        return definition == null ? 0 : SourceMeleeTrackingRuntime.acquisitionRangeBlocks(
                definition.getSourceSightRaw(), getSourceSightRangeAdditionRaw());
    }

    private double unlockedMeleeAcquisitionRange(@Nullable WeaponSlot slot) {
        double sightRange = meleeAcquisitionRange();
        if (slot == null || !(sightRange > 0.0)) return 0.0;
        float rawLimit = slot.getSourceProfile().rangeRaw()
                * sourceCustomMovementLoadout.meleeTrackingRangeMultiplier();
        double trackingReach = rawLimit > 0.0f
                ? rawLimit / ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK
                : 20.0;
        return Math.min(sightRange, trackingReach);
    }

    public int resolveMeleeTrackingTargetForTest(@Nullable WeaponSlot slot, int currentTargetId) {
        return attackFSM == null ? -1 : new UnitAttackRuntimeBridge(attackFSM)
                .resolveMeleeTrackingTarget(this, slot, currentTargetId);
    }

    @Nullable private LivingEntity heldForwardMeleeTarget(boolean held) {
        if (!held) return null;
        LivingEntity locked = resolveLivingEntity(getLockedTargetId());
        return isForwardAcquisitionCandidate(locked) ? locked : null;
    }

    private List<LivingEntity> cameraAttackCandidates(double range) {
        Vec3 forward = movementFacingFromYaw();
        Vec3 origin = position();
        var candidates = level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(range),
                target -> isSourceAcquisitionTarget(target)
                        && target.position().subtract(origin).dot(forward) >= 0
                        && distanceToSqr(target) <= range * range
                        && hasSourceCombatLineOfSight(target));
        candidates.sort(Comparator.comparingInt(Entity::getId));
        return candidates;
    }

    private boolean isForwardAcquisitionCandidate(@Nullable LivingEntity target) {
        return isSourceAcquisitionTarget(target)
                && hasSourceCombatLineOfSight(target)
                && target.position().subtract(position()).dot(movementFacingFromYaw()) >= 0;
    }

    private boolean isSourceAcquisitionTarget(@Nullable LivingEntity target) {
        if (!isSourceAutoLockTarget(target)) return false;
        if (!(target instanceof UnitEntity unit)) return true;
        if (Boolean.TRUE.equals(unit.getSourceGaugeFeature(SourceStealthRuntime.FEATURE_ORDINARY_LOCKOUT))) return false;
        SourceUnitHurtState status = unit.getCurrentSourceUnitStatus();
        return status == SourceUnitHurtState.NORMAL
                || status == SourceUnitHurtState.SPECIAL_HURT && unit.getSourceSpecialHurtOwnerId() == getId();
    }

    public void setPilotAutoLockInput(boolean held, Direction direction) {
        refreshOriginalCombatInputOwner();
        if (getRiderPlayer() == null) return;
        if (pilotAutoLockHeld && !held) entityData.set(LOCKED_TARGET_ID, -1);
        pilotAutoLockHeld = held;
        if (!held || direction != Direction.NONE)
            pendingAutoLockDirection = held ? direction : Direction.NONE;
    }

    /** 0x690E70 retains the current target between fresh presses. 0x68F180
     * selects the nearest eligible actor in the pressed half-space from that target. */
    private void updatePilotAutoLock(@Nullable Player rider) {
        var direction = pendingAutoLockDirection;
        pendingAutoLockDirection = Direction.NONE;
        if (!pilotAutoLockHeld || rider == null) return;
        if (!isAlive() || isSourceRespawning() || !isSourceMatchCombatActive()
                || isSourceKnockdownAttackBlocked() || isSourceCombatItemSelected()) {
            entityData.set(LOCKED_TARGET_ID, -1);
            return;
        }
        var definition = getUnitDefinition();
        if (definition == null) return;
        double range = SourceMeleeTrackingRuntime.acquisitionRangeBlocks(
                definition.getSourceSightRaw(), getSourceSightRangeAdditionRaw());
        LivingEntity locked = resolveLivingEntity(getLockedTargetId());
        // 690E70's retained candidate uses 68D610; only the fresh scan checks Sight.
        if (isForwardAcquisitionCandidate(locked)) {
            if (direction != Direction.NONE) {
                LivingEntity next = acquireDirectionalAutoLock(range, locked, direction);
                // A direction with no candidate lets the next update acquire from the camera again.
                entityData.set(LOCKED_TARGET_ID, next == null ? -1 : next.getId());
            }
            return;
        }
        LivingEntity acquired = range > 0 ? acquireCameraAttackCandidate(range, rider) : null;
        entityData.set(LOCKED_TARGET_ID, acquired == null ? -1 : acquired.getId());
    }

    @Nullable
    private LivingEntity acquireDirectionalAutoLock(double range, LivingEntity locked, Direction direction) {
        Vec3 forward = movementFacingFromYaw();
        Vec3 axis = switch (direction) {
            case RIGHT -> new Vec3(-forward.z, 0, forward.x);
            case LEFT -> new Vec3(forward.z, 0, -forward.x);
            case FORWARD -> forward;
            case BACK -> forward.scale(-1);
            case NONE -> throw new IllegalArgumentException("Missing lock direction");
        };
        LivingEntity closest = null;
        double closestDistance = Double.POSITIVE_INFINITY;
        for (var candidate : cameraAttackCandidates(range)) {
            Vec3 offset = candidate.position().subtract(locked.position());
            double distance = offset.lengthSqr();
            if (offset.dot(axis) > 0 && distance < closestDistance) {
                closestDistance = distance;
                closest = candidate;
            }
        }
        return closest;
    }

    public boolean toggleSourceLockOn() {
        if (level().isClientSide) return false;
        LivingEntity current = resolveLivingEntity(getLockedTargetId());
        if (isSourceOrdinaryAutoLockTarget(current)) {
            entityData.set(LOCKED_TARGET_ID, -1);
            CapsuleArena.LOGGER.info("[Arena input] lock-on cleared owner={} target={}",
                    getId(), current.getId());
            return false;
        }
        UnitDefinition definition = getUnitDefinition();
        double range = definition != null
                ? SourceMeleeTrackingRuntime.acquisitionRangeBlocks(
                        definition.getSourceSightRaw(),
                        getSourceSightRangeAdditionRaw()) : 0.0;
        LivingEntity acquired = acquireSourceAttackTarget(range);
        entityData.set(LOCKED_TARGET_ID, acquired != null ? acquired.getId() : -1);
        CapsuleArena.LOGGER.info("[Arena input] lock-on toggle owner={} target={}",
                getId(), acquired != null ? acquired.getId() : -1);
        return acquired != null;
    }

    @Nullable
    private LivingEntity resolveLockedTarget(double range) {
        LivingEntity target = resolveLivingEntity(getLockedTargetId());
        // An attack can require a shorter distance than Sight. Its target lookup
        // must not clear a camera lock that is still within the unit's Sight.
        return isSourceOrdinaryAutoLockTarget(target) && distanceToSqr(target) <= range * range
                && hasSourceCombatLineOfSight(target) ? target : null;
    }

    /** Publish the detailed server combat phase used by animation and E2E observers. */
    private void syncAttackFsmSnapshot() {
        if (attackFSM == null || level().isClientSide) {
            return;
        }
        if (sourceItemThrowMoveStop && !isSourceCombatItemActionActive()) releaseSourceItemThrowStop();
        if (getSourceAttackJumpHold() != JUMP_HOLD_NONE && !sourceItemThrowMoveStop
                && !dev.capsulearena.combat.SourceAttackJumpHold.holds(attackFSM.getCurrentState()))
            entityData.set(SOURCE_ATTACK_JUMP_HOLD, JUMP_HOLD_NONE);
        if (isSourceAttackMoveStopped() && !sourceItemThrowMoveStop
                && !dev.capsulearena.combat.SourceAttackMoveStop.holds(attackFSM.getCurrentState())) {
            entityData.set(SOURCE_ATTACK_MOVE_STOP, false);
            if (movementFSM != null) movementFSM.setSourceAttackStop(false);
        }
        if (attackFSM.getCurrentState() != AttackState.LOCK_ON
                && attackFSM.getCurrentState() != AttackState.MELEE_TRACKING) {
            sourceMeleeTrackingRuntimeState = AttackState.IDLE;
            sourceMeleeTrackingVelocity = SourceMeleeTrackingRuntime.Horizontal.ZERO;
            sourceMeleeTrackingTravelled = 0.0;
            sourceMeleeTrackingPendingInput = 0.0;
            sourceMeleeTrackingHeightDifference = 0.0;
        }
        String stateName = attackFSM.getCurrentState().name();
        SourceUnitHurtState sourceStatus = getCurrentSourceUnitStatus();
        if ((sourceStatus == SourceUnitHurtState.SPECIAL_HURT
                    && attackFSM.getCurrentState() != AttackState.SPECIAL_HURT)
                || (sourceStatus == SourceUnitHurtState.SPECIAL
                    && !AttackFSM.isSpecialState(attackFSM.getCurrentState()))) {
            setCurrentSourceUnitStatus(SourceUnitHurtState.NORMAL);
        }
        if (attackFSM.getCurrentState() == AttackState.IDLE
                && specialAttackSession.getPhase() == SpecialAttackPhase.RECOVERY) {
            specialAttackSession.clear();
            syncSpecialAttackSnapshot();
            if (rushRuntime.getPhase() == RushRuntime.Phase.RECOVERY) {
                rushRuntime.clear();
                syncRushSnapshot();
            }
        }
        int comboIndex = attackFSM.getComboTracker().getCurrentCombo();
        int activeSlot = attackFSM.getActiveSlot();
        String animationToken = attackFSM.getActiveAnimationToken() != null
                ? attackFSM.getActiveAnimationToken() : "idle";
        String animationId = attackFSM.getActiveAnimationId() != null
                ? attackFSM.getActiveAnimationId() : "";
        String playbackToken = attackFSM.getPlaybackAnimationToken() != null
                ? attackFSM.getPlaybackAnimationToken() : "idle";
        String playbackId = attackFSM.getPlaybackAnimationId() != null
                ? attackFSM.getPlaybackAnimationId() : "";
        String playbackSourceModel = attackFSM.getPlaybackSourceActionModel();
        String playbackSourceAction = attackFSM.getPlaybackSourceActionName();
        int playbackSourceFrames = attackFSM.getPlaybackSourceAnimationFrames();
        int playbackRateBits = Float.floatToRawIntBits(
                attackFSM.getPlaybackRate());
        int hitSequence = entityData.get(HIT_REACTION_SEQUENCE);
        int sourceReactionSequence=getSourceReactionSequence();
        boolean reactionReentered = sourceReactionSequence!=lastSyncedSourceReactionSequence
                && (attackFSM.getCurrentState()==AttackState.HURT_FLINCH||attackFSM.getCurrentState()==AttackState.KNOCKDOWN)
                || hitSequence!=lastSyncedHitReactionSequence&&attackFSM.getCurrentState()==AttackState.GUARD_REACT;
        lastSyncedHitReactionSequence = hitSequence;
        lastSyncedSourceReactionSequence=sourceReactionSequence;
        boolean changed = dev.capsulearena.combat.SourceCombatEpoch.changes(
                new dev.capsulearena.combat.SourceCombatEpoch.Command(entityData.get(ATTACK_FSM_STATE),
                        entityData.get(ATTACK_COMBO_INDEX),entityData.get(ATTACK_ACTIVE_SLOT),
                        entityData.get(ATTACK_ANIMATION_TOKEN),entityData.get(ATTACK_ANIMATION_ID)),
                new dev.capsulearena.combat.SourceCombatEpoch.Command(stateName,comboIndex,activeSlot,animationToken,animationId),
                reactionReentered);
        boolean playbackChanged = dev.capsulearena.combat.SourceCombatPlaybackEpoch.changes(
                new dev.capsulearena.combat.SourceCombatPlaybackEpoch.Command(
                        entityData.get(ATTACK_FSM_STATE), entityData.get(ATTACK_ACTIVE_SLOT),
                        entityData.get(ATTACK_PLAYBACK_TOKEN), entityData.get(ATTACK_PLAYBACK_ID),
                        entityData.get(ATTACK_PLAYBACK_SOURCE_MODEL),
                        entityData.get(ATTACK_PLAYBACK_SOURCE_ACTION),
                        entityData.get(ATTACK_PLAYBACK_SOURCE_FRAMES)),
                new dev.capsulearena.combat.SourceCombatPlaybackEpoch.Command(
                        stateName, activeSlot, playbackToken, playbackId,
                        playbackSourceModel, playbackSourceAction,
                        playbackSourceFrames),
                reactionReentered);
        // Native RangeInit control0 replaces even the same raw ANI. Preserve
        // that already-owned generation when Idle -> same Range occurs inside
        // one MC tick;logical combo/rate writes alone still retain playback.
        int ownerMotionGeneration=getOwnerAxisMotionGeneration();
        playbackChanged|=dev.capsulearena.combat.SourceCombatPlaybackEpoch.freshOrdinaryRangePlay(
                attackFSM.getCurrentState(),attackFSM.ownsRawActionClock(),
                lastSyncedOwnerAxisMotionGeneration,ownerMotionGeneration);
        lastSyncedOwnerAxisMotionGeneration=ownerMotionGeneration;
        entityData.set(ATTACK_FSM_STATE, stateName);
        String swordLightControls = sourceSwordLightSlots.encoded();
        if (!swordLightControls.equals(entityData.get(SOURCE_SWORD_LIGHT_CONTROLS)))
            entityData.set(SOURCE_SWORD_LIGHT_CONTROLS, swordLightControls);
        entityData.set(SOURCE_SCRIPT_POST_TICKS,
                attackFSM.getActiveScriptPostSequenceTicksRemaining());
        entityData.set(SOURCE_KNOCKDOWN_BACK_SELECTED,
                attackFSM.isSourceKnockdownBackSelected());
        entityData.set(SOURCE_SHIELD_CURRENT,
                attackFSM.getGuardSystem().getGuardHp());
        entityData.set(SOURCE_SHIELD_MAX,
                attackFSM.getGuardSystem().getMaxGuardHp());
        if (attackFSM.getGuardSystem().hasShieldPool() && attackFSM.getGuardSystem().getGuardHp() > 0.0f) {
            if (isSourceAlternateCombatMode()) {
                sourceAlternateShieldCrashed = false;
            } else {
                sourcePrimaryShieldCrashed = false;
            }
        }
        entityData.set(ATTACK_COMBO_INDEX, comboIndex);
        entityData.set(ATTACK_ACTIVE_SLOT, activeSlot);
        entityData.set(ATTACK_ANIMATION_TOKEN, animationToken);
        entityData.set(ATTACK_ANIMATION_ID, animationId);
        entityData.set(ATTACK_PLAYBACK_TOKEN, playbackToken);
        entityData.set(ATTACK_PLAYBACK_ID, playbackId);
        entityData.set(ATTACK_PLAYBACK_SOURCE_MODEL, playbackSourceModel);
        entityData.set(ATTACK_PLAYBACK_SOURCE_ACTION, playbackSourceAction);
        entityData.set(ATTACK_PLAYBACK_SOURCE_FRAMES, playbackSourceFrames);
        entityData.set(ATTACK_PLAYBACK_RATE_BITS, playbackRateBits);
        entityData.set(ATTACK_LOGICAL_RATE_BITS,
                Float.floatToRawIntBits(attackFSM.getActivePlaybackRate()));
        entityData.set(ATTACK_PLAYBACK_ENTRY_RATE_BITS,
                Float.floatToRawIntBits(attackFSM.getPlaybackEntryRate()));
        entityData.set(ATTACK_PLAYBACK_CACHED_RATE_BITS,
                Float.floatToRawIntBits(attackFSM.getRawPlaybackCachedRate()));
        entityData.set(ATTACK_PLAYBACK_STOP_STATE,
                attackFSM.getRawPlaybackStopState());
        entityData.set(ATTACK_PLAYBACK_FRAME_BITS,
                Float.floatToRawIntBits(attackFSM.getRawPlaybackFrame()));
        entityData.set(ATTACK_PLAYBACK_WRITER_SERIAL,
                attackFSM.getRawPlaybackWriterSerial());
        entityData.set(ATTACK_OWNER_AXIS_SOURCE_UPDATE,attackFSM.getOwnerAxisActionSourceUpdate());
        entityData.set(ATTACK_RUNTIME_FLAGS, computeAttackRuntimeFlags());
        entityData.set(MELEE_TARGET_ID, attackFSM.getMeleeTargetId());
        syncWeaponHudSnapshot();
        entityData.set(ATTACK_MELEE_CONTINUATION_TICKS,
                attackFSM.getMeleeContinuationTicksRemaining());
        if (changed) {
            entityData.set(ATTACK_ACTION_SEQUENCE, entityData.get(ATTACK_ACTION_SEQUENCE) + 1);
            animationStartTick = tickCount;
        }
        if (playbackChanged)
            entityData.set(ATTACK_PLAYBACK_SEQUENCE,
                    entityData.get(ATTACK_PLAYBACK_SEQUENCE) + 1);
        if (clientCombatTestsEnabled())
            dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeSourceSnapshot(this, "server-published-snapshot");
    }

    private void syncWeaponHudSnapshot() {
        if (attackFSM == null || level().isClientSide) return;
        StringBuilder enabled = new StringBuilder();
        StringBuilder sourceIds = new StringBuilder();
        StringBuilder ammoCurrent = new StringBuilder();
        StringBuilder ammoMax = new StringBuilder();
        StringBuilder ammoFill = new StringBuilder();
        StringBuilder cooldownCurrent = new StringBuilder();
        StringBuilder cooldownMax = new StringBuilder();
        for (int slotIndex = 0; slotIndex < 4; slotIndex++) {
            if (slotIndex > 0) {
                enabled.append(',');
                sourceIds.append(',');
                ammoCurrent.append(',');
                ammoMax.append(',');
                ammoFill.append(',');
                cooldownCurrent.append(',');
                cooldownMax.append(',');
            }
            WeaponSlot slot = attackFSM.getWeaponSlot(slotIndex);
            boolean slotEnabled = slot != null && slot.isEnabled();
            enabled.append(slotEnabled ? 1 : 0);
            sourceIds.append(slotEnabled ? slot.getSourceWeaponId() : -1);
            ammoCurrent.append(slotEnabled ? slot.getAmmoCurrent() : 0);
            ammoMax.append(slotEnabled ? slot.getAmmoMax() : 0);
            ammoFill.append(slotEnabled ? Float.floatToRawIntBits(slot.getAmmoHudFraction()) : 0);
            cooldownCurrent.append(slotEnabled
                    ? attackFSM.getCooldownTimer(slotIndex) : 0);
            cooldownMax.append(slotEnabled ? Math.max(0, slot.cooldownTicks) : 0);
        }
        entityData.set(HUD_WEAPON_ENABLED, enabled.toString());
        entityData.set(HUD_WEAPON_SOURCE_IDS, sourceIds.toString());
        entityData.set(HUD_WEAPON_AMMO_CURRENT, ammoCurrent.toString());
        entityData.set(HUD_WEAPON_AMMO_MAX, ammoMax.toString());
        entityData.set(HUD_WEAPON_AMMO_FILL, ammoFill.toString());
        entityData.set(HUD_WEAPON_COOLDOWN_CURRENT, cooldownCurrent.toString());
        entityData.set(HUD_WEAPON_COOLDOWN_MAX, cooldownMax.toString());
        entityData.set(SOURCE_VISUAL_WEAPON_BANKS, sourceWeaponBanks.values().stream()
                .filter(bank -> !bank.formId().isEmpty())
                .map(bank -> new dev.capsulearena.vfx.SourceFunnelLinkVisibility.Bank(
                        bank.formId(), bank.alternate(),
                        bank.snapshot().stream().map(SourceWeaponBank.SlotState::ammo).toList()).encode())
                .collect(java.util.stream.Collectors.joining(";")));
    }

    private void resetMeleeHitCacheIfActionChanged() {
        if (attackFSM == null) {
            return;
        }
        AttackState state = attackFSM.getCurrentState();
        int slot = attackFSM.getActiveSlot();
        int combo = attackFSM.getComboTracker().getCurrentCombo();
        if (state != meleeHitCacheState || slot != meleeHitCacheSlot
                || combo != meleeHitCacheCombo) {
            meleeHitEntitiesThisAction.clear();
            lastSourceMeleeTargetSphere = null;
            lastSourceMeleeTargetSphereEntityId = -1;
            meleeHitCacheState = state;
            meleeHitCacheSlot = slot;
            meleeHitCacheCombo = combo;
        }
    }

    public int getSourceRangedScriptCombo() {return sourceRangedScriptSession.combo();}
    public int getSourceRangedScriptInvocationCount() {return sourceScriptInvocationCount;}
    public int getSourceRangedScriptFactoryCount() {return sourceScriptFactoryCount;}
    public int getSourceMultiFactoryCount(){return sourceMultiFactoryCount;}
    public int getSourceMultiVictimCount(){return sourceMultiVictimCount;}
    public List<Integer> getSourceMultiLastTargets(){return List.copyOf(sourceMultiLastTargets);}
    public List<dev.capsulearena.combat.SourceRangedMultiPacket.Delivery> getSourceMultiLastPackets(){return List.copyOf(sourceMultiLastPackets);}
    public dev.capsulearena.combat.SourceRangedScriptSession.FactoryRequest getSourceRangedScriptDispatchRequest() {return sourceScriptDispatchRequest;}
    public boolean sourceRangedScriptDispatchUsedCamera() {return sourceScriptDispatchUsedCamera;}
    /** Read-only MC transport observation, not a native scene receipt. */
    public record RangedScriptCameraSnapshot(Vec3 offset,Vec3 right,Vec3 up,Vec3 forward,int passenger,int capturedAtEntityTick) {}
    public RangedScriptCameraSnapshot getRangedScriptCameraSnapshot(){
        return new RangedScriptCameraSnapshot(cameraAimPosition == null ? null : cameraAimPosition.subtract(position()),cameraAimRight,cameraAimUp,cameraAimDirection,cameraAimPassengerId,cameraAimTick);
    }

    private void runSourceRangedScript(WeaponSlot slot,int slotIndex,AttackState state,
            @Nullable dev.capsulearena.combat.SourceOrdinaryRangedPose.Sample cpuPose) {
        final double scale=ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        int passenger=getControllingPassenger()==null?-1:getControllingPassenger().getId();
        boolean cameraAvailable=cameraAimPosition!=null && cameraAimPassengerId==passenger
                && dev.capsulearena.combat.SourceHardpointSnapshot.fresh(tickCount,cameraAimTick,
                dev.capsulearena.combat.SourceRangedAimRuntime.SNAPSHOT_MAX_AGE_TICKS);
        Vec3 cameraOffset=cameraAvailable ? cameraAimPosition.subtract(position()) : combatOrigin().subtract(position());
        Vec3 cameraForward=cameraAvailable?cameraAimDirection:getLookAngle().normalize();
        var names=getUnitDefinition().getSourceWeaponSampleNodesForSlot(slotIndex);
        // The client's transported node pose first; without a fresh one (no rider client, such
        // as an AI unit) the node's pose at the invoking message, not one shared combat origin.
        java.util.function.Function<String,dev.capsulearena.combat.SourceHardpointSnapshot> nodePose=name->{
            int index=names.indexOf(name);
            if(index<0)return null;
            var transported=getSourceWeaponMemberSnapshot(slotIndex,index,SOURCE_MUZZLE_SNAPSHOT_MAX_AGE_TICKS);
            if(transported!=null||cpuPose==null)return transported;
            var member=cpuPose.member(index);
            return member!=null&&member.node().equals(name)?member.pose():null;
        };
        var scene=new dev.capsulearena.combat.SourceRangedScriptSession.Scene() {
            private dev.capsulearena.combat.SourceHardpointSnapshot pose(String name) {
                return nodePose.apply(name);
            }
            private dev.capsulearena.combat.SourceRangedScriptSession.Vector point(Vec3 relative) {
                return dev.capsulearena.combat.SourceRangedScriptSceneAdapter.point(sourceAimVector(relative),scale);
            }
            private dev.capsulearena.combat.SourceRangedScriptSession.Vector direction(Vec3 v) {
                return dev.capsulearena.combat.SourceRangedScriptSceneAdapter.direction(sourceAimVector(v));
            }
            public dev.capsulearena.combat.SourceRangedScriptSession.Orientation camera() {
                if(cameraAvailable&&cameraAimRight!=null&&cameraAimUp!=null)
                    return dev.capsulearena.combat.SourceRangedScriptSceneAdapter.orientation(sourceAimVector(cameraOffset),
                            sourceAimVector(cameraAimRight),sourceAimVector(cameraAimUp),sourceAimVector(cameraForward),scale);
                if(getControllingPassenger() instanceof Player)
                    throw new dev.capsulearena.combat.SourceRangedScriptSceneAdapter.OrientationUnavailableException("piloted ordinary Lua requires fresh complete render-camera orientation");
                // No-camera/NPC remains an explicit MC adapter, not native camera evidence.
                return dev.capsulearena.combat.SourceRangedScriptSceneAdapter.orientation(sourceAimVector(cameraOffset),sourceAimVector(cameraForward),scale);
            }
            public dev.capsulearena.combat.SourceRangedScriptSession.Orientation actorAim() {
                return cameraAvailable?camera():dev.capsulearena.combat.SourceRangedScriptSceneAdapter.orientation(
                        sourceAimVector(Vec3.ZERO),sourceAimVector(movementFacingFromYaw()),scale);
            }
            public dev.capsulearena.combat.SourceRangedScriptSession.Ray attackRay() {
                if (!cameraAvailable && practiceBotController!=null) {
                    var attachments=getUnitDefinition().getSourceWeaponAttachmentNodesForSlot(slotIndex);
                    var last=attachments.isEmpty()?null:pose(attachments.getLast());
                    Vec3 origin=last==null?sourceAiRangedProbeAnchor():position().add(last.x(),last.y(),last.z());
                    if (origin!=null) {
                        Vec3 aim=practiceBotController.aiNpcAttackDirection(UnitEntity.this,slot,origin);
                        if (aim!=null) {
                            return new dev.capsulearena.combat.SourceRangedScriptSession.Ray(
                                    point(origin.subtract(position())),direction(aim));
                        }
                    }
                }
                return new dev.capsulearena.combat.SourceRangedScriptSession.Ray(point(cameraOffset),direction(cameraForward));
            }
            public dev.capsulearena.combat.SourceRangedScriptSession.Vector nodePosition(String name) {
                var p=pose(name);return point(p==null?combatOrigin().subtract(position()):new Vec3(p.x(),p.y(),p.z()));
            }
            public dev.capsulearena.combat.SourceRangedScriptSession.Vector nodeDirection(String name) {
                var p=pose(name);return direction(p!=null && p.hasDirection()?new Vec3(p.dx(),p.dy(),p.dz()):movementFacingFromYaw());
            }
            public dev.capsulearena.combat.SourceRangedScriptSession.WeaponBank weapons() {return sourceScriptWeaponBank(slotIndex);}
            // The server runs the owner client's script: its own pilot is CLocalPlayer; bots are CNPC.
            public boolean localPlayer() {return getControllingPassenger() instanceof Player;}
            public int luaRand() {
                return dev.capsulearena.combat.SourceCrtRandomStreams.next(sourceCrtSessionId(),
                        dev.capsulearena.combat.SourceCrtRandomStreams.Consumer.LUA_MATH_RANDOM).roll().rawValue();
            }
        };
        dev.capsulearena.combat.SourceRangedScriptSession.Plan plan;
        try{plan=sourceRangedScriptSession.invoke(slot.getSourceProfile().rangedScriptFunction(),scene);}
        catch(dev.capsulearena.combat.SourceRangedScriptSceneAdapter.OrientationUnavailableException unavailable){
            // This is a missing MC transport boundary, not permission to invent
            // camera roll or crash the world. The VM restores its combo cursor.
            CapsuleArena.LOGGER.warn("[Arena ranged Lua] camera unavailable owner={} weapon={} reason={}",getId(),slot.getSourceWeaponId(),unavailable.getMessage());
            return;
        }
        sourceScriptInvocationCount++;
        if(!plan.luaError().isEmpty()&&Boolean.getBoolean("capsulearena.tests.enabled"))CapsuleArena.LOGGER.info(
                "[Arena ranged Lua] owner={} function={} ended by a Lua error after {} factory calls: {}",
                getId(),slot.getSourceProfile().rangedScriptFunction(),plan.requests().size(),plan.luaError());
        if(state!=AttackState.SNIPER_ATTACK)playSourceWeaponSound(slot,attackFSM.getActiveAnimationToken());
        try {
            sourceMemberDispatchActive=true;sourceMemberDispatchSlot=slot;sourceMemberDispatchVisualOnly=false;
            sourceScriptDispatchUsedCamera=cameraAvailable;
            sourceScriptDispatchFar=cameraAvailable?cameraAimFar:getSourceEffectiveWeaponRange(slot);
            for(var request:plan.requests()) {
                if(!request.api().equals("RangedAttackProc") && !request.api().equals("MissileAttackProc") && !request.api().equals("CreateFang")
                        &&!request.api().equals("RangedMultiAttackProc"))
                    throw new IllegalStateException("specialized Lua factory cannot use the ordinary primary/missile sink");
                // Each factory reads the weapon current when it is called (+0x248 after ChangeWeapon);
                // the node pose is still sampled from the invoking program's node list.
                WeaponSlot requestSlot=request.selectedSlot()<0?slot:attackFSM.getWeaponSlot(request.selectedSlot());
                if(requestSlot==null)throw new IllegalStateException("ChangeWeapon selected an empty slot "+request.selectedSlot());
                sourceMemberDispatchSlot=requestSlot;sourceScriptDispatchTraceEffect=request.traceEffect();
                sourceScriptDispatchRequest=request;sourceMemberDispatchIndex=names.indexOf(request.node());
                if(sourceMemberDispatchIndex<0)throw new IllegalStateException("undeclared scripted node "+request.node());
                sourceMemberDispatchPose=nodePose.apply(request.node());
                sourceMemberDispatchOrigin=sourceMemberDispatchPose==null?combatOrigin()
                        :position().add(sourceMemberDispatchPose.x(),sourceMemberDispatchPose.y(),sourceMemberDispatchPose.z());
                sourceScriptFactoryCount++;
                boolean skipped=request.api().equals("MissileAttackProc")&&requestSlot.getSourceProfile().rangeTypeRaw()==1;
                if(skipped)sourceScriptSkippedMissileCount++; // 6A7B30 returns at once for a +0x6A==1 weapon.
                else if(request.api().equals("CreateFang"))spawnSourceScriptFang(requestSlot,slotIndex,request.node());
                else if(request.api().equals("RangedMultiAttackProc"))runSourceScriptMulti(requestSlot,request);
                else runRangedHitScan(requestSlot);
                if(Boolean.getBoolean("capsulearena.tests.enabled"))CapsuleArena.LOGGER.info(
                        "[Arena ranged Lua] owner={} weapon={} function={} tick={} message={} comboBefore={} comboAfter={} pc={} api={} node={} member={} camera={} sourceRay={} muzzle={} selectedSlot={} selectedWeapon={} trace={} skipped={}",
                        getId(),slot.getSourceWeaponId(),slot.getSourceProfile().rangedScriptFunction(),level().getGameTime(),sourceScriptInvocationCount,
                        plan.comboBefore(),plan.comboAfter(),request.pc(),request.api(),request.node(),sourceMemberDispatchIndex,
                        cameraAvailable,request.ray(),sourceMemberDispatchOrigin,request.selectedSlot(),requestSlot.getSourceWeaponId(),
                        request.traceEffect(),skipped);
            }
            if(plan.finalSelectedSlot()>=0&&plan.finalSelectedSlot()!=slotIndex) {
                // Native +0x240 keeps the borrowed slot until the next ChangeWeapon. No current
                // program ends switched (each branch selects its own slot back), and this port has
                // not recovered what a persistent switch does to the running action: kept open.
                sourceScriptUnappliedSelectionCount++;
                CapsuleArena.LOGGER.warn("[Arena ranged Lua] owner={} function={} left slot {} selected; persistent switch not applied",
                        getId(),slot.getSourceProfile().rangedScriptFunction(),plan.finalSelectedSlot());
            }
        } finally {
            sourceScriptDispatchRequest=null;sourceMemberDispatchActive=false;sourceMemberDispatchSlot=null;
            sourceScriptDispatchUsedCamera=false;sourceScriptDispatchTraceEffect="";
            sourceMemberDispatchOrigin=null;sourceMemberDispatchPose=null;sourceMemberDispatchIndex=-1;sourceMemberDispatchVisualOnly=false;
        }
    }

    /** The unit's weapon bank as 6B9600 reads it while ordinary Lua fires. */
    private dev.capsulearena.combat.SourceRangedScriptSession.WeaponBank sourceScriptWeaponBank(int invokingSlot) {
        return new dev.capsulearena.combat.SourceRangedScriptSession.WeaponBank() {
            private WeaponSlot at(int slot) {return attackFSM==null?null:attackFSM.getWeaponSlot(slot);}
            public int selectedSlot() {return invokingSlot;}
            /** Unit record +0x247. Over every original and imported unit record it equals the last
             * filled normal slot + 1, or exceeds it only over empty slots, where the weapon lookup
             * refuses the switch as well, so the selection result is the same. */
            public int normalWeaponCount() {
                int count=0;
                for(int index=0;index<3;index++)if(weaponId(index)!=0)count=index+1;
                return count;
            }
            public int weaponId(int slot) {var s=at(slot);return s==null?0:Math.max(0,s.getSourceWeaponId());}
            public int rangedType(int slot) {var s=at(slot);return s==null?0:s.getSourceProfile().rangeTypeRaw();}
            public int bullets(int slot) {var s=at(slot);return s==null?0:s.getAmmoCurrent();}
            /** Ordinary Lua fires only from RANGE_ATTACK (m_RangeAttack, +0x34), which 68D2D0 does not test. */
            public boolean selectionStateBypass() {return false;}
            /** The port plays hurt_melee for HURT_FLINCH and for the hurt movement state. */
            public boolean hurtMeleePlaying() {
                return attackFSM!=null&&attackFSM.getCurrentState()==AttackState.HURT_FLINCH||getMovementState()==STATE_HURT;
            }
            public int unitId() {
                try {return Integer.parseInt(getUnitId());} catch(NumberFormatException notNumeric) {return 0;}
            }
        };
    }

    /** The one-shot SetTraceEffect path the current scripted ray delivers with (empty: none). */
    public String sourceScriptTraceEffectFor(WeaponSlot slot) {
        return sourceMemberDispatchActive&&slot==sourceMemberDispatchSlot?sourceScriptDispatchTraceEffect:"";
    }
    public int getSourceScriptSkippedMissileCount() {return sourceScriptSkippedMissileCount;}
    public int getSourceScriptUnappliedSelectionCount() {return sourceScriptUnappliedSelectionCount;}

    /** 69FF90 ->097A ->4CAB00 ->OBJ69 ->6847E0: named-node birth,
     * original selected target handle and two orientation vectors. Not the
     * old guessed .9/.35 shoulder launch or target-center direction. */
    private void spawnSourceScriptFang(WeaponSlot slot,int slotIndex,String node) {
        var profile=dev.capsulearena.combat.SourceFangActorProfile.forWeapon(slot.getSourceWeaponId());
        if(slot.getDeliveryKind()!=WeaponDeliveryKind.REMOTE_MELEE||profile==null||!profile.hasRecoveredInitializer())
            throw new IllegalStateException("unattributed CreateFang actor "+slot.getSourceWeaponId());
        var snapshot=sourceMemberDispatchPose;
        Vec3 start=sourceMemberDispatchOrigin; // 699810 missing exact node ->703D0 combat origin.
        Vec3 direction,secondary;
        if(dev.capsulearena.combat.SourceRangedLaunchProfile.usesNodeDirection(slot.getSourceWeaponId())) {
            direction=snapshot!=null&&snapshot.hasDirection()?new Vec3(snapshot.dx(),snapshot.dy(),snapshot.dz()):movementFacingFromYaw();
            secondary=snapshot!=null&&snapshot.hasSecondary()?new Vec3(snapshot.ux(),snapshot.uy(),snapshot.uz()):new Vec3(0,1,0);
        }else{
            direction=sourceScriptDispatchUsedCamera?cameraAimDirection:movementFacingFromYaw();
            var axis=dev.capsulearena.combat.SourceProjectileOrientation.cameraSecondary(sourceAimVector(direction),getYRot());
            secondary=new Vec3(axis.x(),axis.y(),axis.z());
        }
        var target=resolveLockedTarget(getSourceEffectiveWeaponRange(slot));
        var actor=ModEntities.PROJECTILE.get().create(level());if(actor==null)return;
        int fangId=dev.capsulearena.combat.SourceFangLaunch.packetFangId(slot.ammoMax,slot.getAmmoCurrent());
        actor.configureMoving(this,slot,start,direction,target!=null?target.getId():-1,getSourceEffectiveWeaponRange(slot));
        actor.setSourceFangId(fangId);actor.recordSourceFangBirthBasis(direction,secondary);
        if(level().addFreshEntity(actor)){
            remoteMeleeRuntime.recordSourceLaunch(slot.getSourceWeaponId(),node,tickCount,actor);
            entityData.set(ACTIVE_REMOTE_MELEE_COUNT,remoteMeleeRuntime.getActiveActorCount(level()));
            entityData.set(LAST_REMOTE_MELEE_NODE,node);
        }
        if(Boolean.getBoolean("capsulearena.tests.enabled"))CapsuleArena.LOGGER.info(
                "[Arena CreateFang] owner={} weapon={} slot={} node={} fangId={} ammo={} maximum={} start={} forward={} secondary={} target={} sampled={}",
                getId(),slot.getSourceWeaponId(),slotIndex,node,fangId,slot.getAmmoCurrent(),slot.ammoMax,start,direction,secondary,
                target!=null?target.getId():-1,snapshot!=null);
    }

    /** Normal A7C9A0 / 006B1550 -> 6AD680 geometry/list/feedback, never a Missile factory. */
    private void runSourceScriptMulti(WeaponSlot slot,dev.capsulearena.combat.SourceRangedScriptSession.FactoryRequest request) {
        var profile=dev.capsulearena.combat.SourceRangedMultiRuntime.require(slot.getSourceWeaponId());
        double units=ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        var rayPosition=dev.capsulearena.combat.SourceRangedScriptSceneAdapter.point(request.ray().position(),units);
        var rayDirection=dev.capsulearena.combat.SourceRangedScriptSceneAdapter.direction(request.ray().direction());
        Vec3 camera=position().add(rayPosition.x(),rayPosition.y(),rayPosition.z());
        Vec3 forward=new Vec3(rayDirection.x(),rayDirection.y(),rayDirection.z()).normalize();
        if(forward.lengthSqr()<1e-12)return; // No invented direction for a singular original ray.
        Vec3 muzzle=sourceMuzzleOrigin(slot);
        var pick=traceCombatRay(slot,camera,forward,sourceScriptDispatchFar,muzzle,true);
        var selected=dev.capsulearena.combat.SourceRangedMultiRuntime.cameraPoint(sourceAimVector(muzzle),
                sourceAimVector(pick.endpoint()),sourceAimVector(camera),sourceAimVector(forward),sourceScriptDispatchFar);
        Vec3 direction=new Vec3(selected.x(),selected.y(),selected.z()).subtract(muzzle).normalize();
        executeSourceMultiVolume(slot,profile,muzzle,direction,false,false,request.node());
    }

    private boolean usesDirectVolumeBeam(WeaponSlot slot, boolean scopedManualShot) {
        var profile = slot.getSourceProfile();
        return slot.getSpecialAttackFamily() == SpecialAttackFamily.NONE
                && slot.getDeliveryKind() != WeaponDeliveryKind.FUNNEL
                && slot.getDeliveryKind() != WeaponDeliveryKind.MELEE
                && slot.getDeliveryKind() != WeaponDeliveryKind.REMOTE_MELEE
                && slot.getHitType().getSourceRaw() != 2
                && (profile.collisionWidthRaw() > 0.0f || profile.collisionHeightRaw() > 0.0f)
                && !(scopedManualShot && sourceMemberDispatchActive && sourceMemberDispatchAlternating);
    }

    private void runSourceDirectMulti(WeaponSlot slot, boolean scopedManualShot) {
        var src = slot.getSourceProfile();
        var profile = dev.capsulearena.combat.SourceRangedMultiRuntime.fromWeaponFields(
                slot.getSourceWeaponId(), src.collisionWidthRaw(), src.collisionHeightRaw(),
                src.pierce(), src.pierceRate(), src.projectileScaleRaw(), src.impactEffectPath());
        Vec3 muzzle = sourceMuzzleOrigin(slot);
        float sourceRange = getSourceEffectiveWeaponRange(slot);
        int passengerId = getControllingPassenger() != null ? getControllingPassenger().getId() : -1;
        boolean hasBotOverride = !level().isClientSide && practiceBotController != null && sourceScriptDispatchRequest == null;
        Vec3 direction = null;
        if (!hasBotOverride && cameraAimPosition != null && cameraAimPassengerId == passengerId
                && tickCount - cameraAimTick <= dev.capsulearena.combat.SourceRangedAimRuntime.SNAPSHOT_MAX_AGE_TICKS) {
            var pick = traceCombatRay(slot, cameraAimPosition, cameraAimDirection, cameraAimFar, muzzle, true);
            var selected = dev.capsulearena.combat.SourceRangedMultiRuntime.cameraPoint(
                    sourceAimVector(muzzle), sourceAimVector(pick.endpoint()),
                    sourceAimVector(cameraAimPosition), sourceAimVector(cameraAimDirection), cameraAimFar);
            Vec3 delta = new Vec3(selected.x(), selected.y(), selected.z()).subtract(muzzle);
            if (delta.lengthSqr() > 1.0e-12) {
                direction = delta.normalize();
                cameraAimConvergenceCount++;
                if (Boolean.getBoolean("capsulearena.tests.enabled")) {
                    CapsuleArena.LOGGER.info("[Arena camera aim] owner={} weapon={} camera={} forward={} selected={} muzzle={} direction={} range={}",
                            getId(), slot.getSourceWeaponId(), cameraAimPosition, cameraAimDirection,
                            new Vec3(selected.x(), selected.y(), selected.z()), muzzle, direction, sourceRange);
                }
            }
        }
        if (direction == null) {
            direction = sourceCameraMuzzleAimDirection(slot, muzzle, sourceRange);
        }
        boolean halveScopedBeam = scopedManualShot && slot.getHitType() == WeaponHitType.BEAM_ENERGY;
        executeSourceMultiVolume(slot, profile, muzzle, direction, scopedManualShot, halveScopedBeam, "");
    }

    private void executeSourceMultiVolume(WeaponSlot slot, dev.capsulearena.combat.SourceRangedMultiRuntime.Profile profile,
                                          Vec3 muzzle, Vec3 direction, boolean scopedManualShot,
                                          boolean halveScopedBeam, String debugNode) {
        double units=ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        float range=getSourceEffectiveWeaponRange(slot);
        sourceMultiFactoryCount++;sourceMultiLastTargets.clear();sourceMultiLastPackets.clear();
        if(direction.lengthSqr()<1e-12)return;
        direction=direction.normalize();
        Vec3 far=muzzle.add(direction.scale(range));
        var block=SourceLoadedTerrainClip.clip(level(),new ClipContext(muzzle,far,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
        Vec3 end=block.getType()==HitResult.Type.MISS?far:block.getLocation();
        var volume=dev.capsulearena.combat.SourceRangedMultiRuntime.volume(profile,sourceAimVector(muzzle),sourceAimVector(end),halveScopedBeam);
        var targets=sourceVolumeTargets(volume);
        // Native scene enumeration is unavailable. Declare deterministic MC
        // id order BEFORE the source12 cap/distance sort, never closest-first
        // before the cap or extra target padding to manufacture beam hits.
        targets.sort(Comparator.comparingInt(LivingEntity::getId));
        var byId=new java.util.HashMap<Integer,LivingEntity>();
        var candidates=new ArrayList<dev.capsulearena.combat.SourceRangedMultiRuntime.Candidate>();
        for(var target:targets) {byId.put(target.getId(),target);candidates.add(new dev.capsulearena.combat.SourceRangedMultiRuntime.Candidate(
                target.getId(),target.position().distanceTo(position())*units));}
        var selectedIds=dev.capsulearena.combat.SourceRangedMultiRuntime.select(candidates,profile.pierce()!=0);
        var hits=new ArrayList<CombatHit>();
        var multiRelease=ordinaryShot(slot,java.util.UUID.randomUUID(),dev.capsulearena.combat.OrdinaryShotKey.Origin.MULTI,sourceMemberDispatchIndex);
        long carry=0;
        for(int id:selectedIds) {
            var target=byId.get(id);sourceMultiLastTargets.add(id);sourceMultiVictimCount++;
            var reaction=SourceHitReactionProfile.fromRangedSlot(slot,scopedManualShot);
            var packet=calculateSourceMultiPacket(slot,target,carry,scopedManualShot);carry=packet.carryAfter();sourceMultiLastPackets.add(packet);
            rollSourceCustomCriticalRearm(target);
            var contact=multiRelease==null?null:new dev.capsulearena.combat.OrdinaryContactKey(multiRelease,hits.size()+1L,target.getUUID());
            hits.add(new CombatHit(target,ArenaStatAdapter.toMinecraftDamage(packet.reportedRaw()),direction,
                    sourceHitPushVelocity(target,slot.getSourceProfile().knockbackRaw(),slot.getHitType()),reaction,false,null,slot,sourceAttackFeedbackSnapshot(),packet,null,contact));
            if(profile.pierce()!=0&&!profile.impactPath().isBlank()) {
                Vec3 point=target instanceof UnitEntity victim?victim.getSourceCombatOrigin():target.getBoundingBox().getCenter();
                var impact=ModEntities.PROJECTILE.get().create(level());
                if(impact!=null){impact.configureSourceMultiImpact(this,slot,point,id,direction,
                        new Vec3(volume.up().x(),volume.up().y(),volume.up().z()),profile.impactScaleRaw());
                    impact.setOrdinaryContactKey(contact,target);level().addFreshEntity(impact);}
            }
        }
        if(profile.pierce()==0&&!selectedIds.isEmpty()) {
            var target=byId.get(selectedIds.getFirst());var sphere=sourceMeleeTargetSphere(target);
            double distance=sphere!=null?dev.capsulearena.combat.SourceRangedAimRuntime.sphereHitDistance(sourceAimVector(muzzle),sourceAimVector(direction),
                    sourceAimVector(sphere.center()),sphere.radiusBlocks()):Double.NaN;
            if(!Double.isFinite(distance)){var box=clipRangedTargetBox(target.getBoundingBox(),muzzle,end);if(box.isPresent())distance=box.get().distanceTo(muzzle);}
            if(Double.isFinite(distance)&&distance>=0&&distance<=muzzle.distanceTo(end))end=muzzle.add(direction.scale(distance));
        }
        // Each normal Multi call owns ONE report, a list of recipient hits and
        // words.6952F0 has no C4B500; final6958E0 has targetNULL, so do not
        // invent the generic per-victim confirmation sound. Hurt OBS is live.
        applyCombatHits(hits,false);
        var trace=ModEntities.PROJECTILE.get().create(level());
        if(trace!=null){trace.configureSourceMultiBeam(this,slot,muzzle,end,
                selectedIds.isEmpty()&&block.getType()!=HitResult.Type.MISS,profile.impactScaleRaw());
            trace.setSourceManualSniperShot(scopedManualShot);
            trace.setSourceAttackMember(sourceMemberDispatchIndex,false);trace.setOrdinaryShotKey(multiRelease);
            // Nonpiercing Multi owns its one living endpoint on the common
            // trace; piercing Multi has separate per-recipient impact carriers.
            if(profile.pierce()==0&&!hits.isEmpty())trace.setOrdinaryContactKey(hits.getFirst().ordinaryContact(),hits.getFirst().target());
            level().addFreshEntity(trace);}
        if(Boolean.getBoolean("capsulearena.tests.enabled"))CapsuleArena.LOGGER.info(
                "[Arena Multi] owner={} weapon={} factory={} message={} node={} start={} end={} victims={} pierce={} scale={} confirmation=false",
                getId(),slot.getSourceWeaponId(),sourceMultiFactoryCount,sourceScriptInvocationCount,debugNode,muzzle,end,
                sourceMultiLastTargets,profile.pierce(),profile.impactScaleRaw());
    }

    private dev.capsulearena.combat.SourceRangedMultiPacket.Delivery calculateSourceMultiPacket(WeaponSlot slot,LivingEntity target,long carry) {
        return calculateSourceMultiPacket(slot,target,carry,false);
    }

    private dev.capsulearena.combat.SourceRangedMultiPacket.Delivery calculateSourceMultiPacket(WeaponSlot slot,LivingEntity target,long carry,boolean scopedManualShot) {
        var own=dev.capsulearena.combat.SourceMultiDamageInputs.resolve(getSourceCustomMovementSkillIds());
        var victim=target instanceof UnitEntity g?g:null;
        var resistance=victim!=null?victim.getSourceUnitSkillResistance():SourceUnitSkillModifier.resolveSelected(List.of());
        int slotIndex=sourceNormalWeaponSlotIndex(slot);
        int bonus=slotIndex>=0?getSourceAttackSkillModifiers(slotIndex,isSourceAlternateCombatMode()).damageAddRaw():0;
        float basis=(float)(carry!=0?carry:ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(0)));
        basis=basis*own.power(slot.getSourceProfile().rangeTypeRaw())+bonus;
        int beamPierce=(slot.getSourceProfile().pierceRate()+own.pierce(slot.getSourceProfile().rangeTypeRaw()))&255;
        float targetValue=dev.capsulearena.combat.SourceRangedMultiPacket.targetFloat(basis,getUnitAttack(),victim!=null?victim.getUnitDefense():0,
                victim!=null?getSourceDamageAffinity(victim):1,resistance,slot.getHitType().getSourceRaw(),slot.getSourceProfile().rangeTypeRaw(),beamPierce);
        var roll=SourceCrtRandomStreams.next(sourceCrtSessionId(),SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
        var rand=SourceEquipmentSkillRegistry.resolveAttackBasePacketDamage(getSourceEquipmentSkillId(),getHealth(),getMaxHealth(),Math.max(0,(int)targetValue),roll.rawValue());
        float scalar=isSourceAttackMaximizerActive()?1.15f:rand.appliedScalar();
        int direction=victim!=null?sourceAttackDirectionClass(victim):0;
        var back=SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(scopedManualShot&&hasSourceSniperFeature(),0,scopedManualShot,victim!=null,direction);
        // The Multi chain (0x6AD680 -> 0x6952F0 -> 0x693F00) never reads the equipment Feature16
        // chance (+0xCC8/+0xCCC); only 6B2680's melee path does. 0x693F00's critical is the custom
        // feature 1 one-shot factor.
        float critical=sourceCustomCriticalFactor(slot,target);
        int targetInteger = Math.max(0, (int) targetValue);
        int predicted = scopedManualShot
                ? dev.capsulearena.combat.SourceNormalDamagePacket.finish(
                        targetInteger, scalar, 1, back.modeRaw(), critical, false,
                        dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24)
                : dev.capsulearena.combat.SourceRangedMultiPacket.finish(targetValue, scalar, back.multiplier(), critical);
        int sampled = scopedManualShot
                ? dev.capsulearena.combat.SourceNormalDamagePacket.finish(
                        targetInteger, scalar, 1, 0, 1, false,
                        dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24)
                : predicted;
        recordAttackPacketTelemetry(new SourceCombatItemWeaponRuntime.PacketDamage(targetInteger, sampled, roll.rawValue(), rand.ordinaryScalar(), scalar,
                isSourceAttackMaximizerActive() || rand.maximized()));
        entityData.set(LAST_SNIPER_MANUAL_MODE_RAW, back.modeRaw());
        entityData.set(LAST_SNIPER_MANUAL_MULTIPLIER_BITS, Float.floatToRawIntBits(back.multiplier()));
        entityData.set(LAST_SNIPER_PACKET_DAMAGE_BEFORE, targetInteger);
        entityData.set(LAST_SNIPER_PACKET_DAMAGE_AFTER, predicted);
        entityData.set(LAST_SNIPER_DIRECTION_CLASS_RAW, direction);
        entityData.set(LAST_SNIPER_MANUAL_FEATURE_ACTIVE, back.featureActive());
        if (back.modeRaw() != 0) entityData.set(SNIPER_MANUAL_SEQUENCE, entityData.get(SNIPER_MANUAL_SEQUENCE) + 1);
        boolean guard=false;int type=0,rate=0,modifier=0;
        if(victim!=null&&victim.getAttackFSM()!=null) {
            var g=victim.getAttackFSM().getGuardSystem();var p=g.getSourceProfile();type=p.shieldTypeRaw();rate=p.shieldRateRaw();
            guard=g.acceptsSourceShieldHit(victim.getWeaponSlot(),direction,slot.getHitType());
            modifier=dev.capsulearena.combat.SourceMultiDamageInputs.resolve(victim.getSourceCustomMovementSkillIds()).shieldModifier();
        }
        int reported=dev.capsulearena.combat.SourceRangedMultiPacket.reported(predicted,guard,type,rate,modifier,slot.getSourceProfile().pierceRate());
        boolean rewrite=slot.getSourceProfile().pierceRate()!=0&&guard&&type==3;
        long next=dev.capsulearena.combat.SourceRangedMultiPacket.carry(carry,predicted,resistance.beamHitMultiplier(),reported,rewrite);
        return new dev.capsulearena.combat.SourceRangedMultiPacket.Delivery(predicted,reported,guard,carry,next,basis,targetValue,type,rate,modifier,
                slot.getSourceProfile().pierceRate(),beamPierce);
    }

    private boolean usesMovingRangedDelivery(WeaponSlot slot, boolean scopedShot) {
        // 006B155F sends scoped attacks to the per-barrel ray path even when the weapon
        // definition supplies a positive speed for ordinary shots.
        if (scopedShot) return false;
        return sourceScriptDispatchRequest != null
                ? sourceScriptDispatchRequest.api().equals("MissileAttackProc")
                : slot.getSourceProfile().speedRateRaw() > 0;
    }

    private void runRangedHitScan(WeaponSlot slot) {
        long aimTimingStart = clientCombatTestsEnabled() ? System.nanoTime() : 0;
        float sourceRange = getSourceEffectiveWeaponRange(slot);
        boolean scopedManualShot = attackFSM != null
                && attackFSM.getCurrentState() == AttackState.SNIPER_ATTACK;
        boolean movingDelivery = usesMovingRangedDelivery(slot, scopedManualShot);
        if (!movingDelivery && sourceScriptDispatchRequest == null
                && !(sourceMemberDispatchActive && sourceMemberDispatchVisualOnly)
                && usesDirectVolumeBeam(slot, scopedManualShot)) {
            runSourceDirectMulti(slot, scopedManualShot);
            return;
        }
        // 006A7B30 computes camera point-minus-muzzle as the birth direction,
        // then passes the independent +200 target handle to SpawnProjectile.
        // A lock must not rotate that direction toward the actor's center.
        // Moving shots carry the independent Sight lock to longer-range children.
        // Flight and geometric contact still enforce the selected weapon range.
        UnitDefinition definition = getUnitDefinition();
        double aimRange = movingDelivery && definition != null
                ? SourceMeleeTrackingRuntime.acquisitionRangeBlocks(definition.getSourceSightRaw(),
                        getSourceSightRangeAdditionRaw()) : sourceRange;
        LivingEntity lockedTarget = movingDelivery ? resolveLockedTarget(aimRange) : null;
        if (movingDelivery && lockedTarget == null && slot.getDeliveryKind().seeksTarget()
                && pilotProjectileTarget != null && pilotProjectileTarget.level() == level()
                && !pilotProjectileTarget.isRemoved() && isValidCombatTarget(pilotProjectileTarget)) {
            lockedTarget = pilotProjectileTarget;
        }
        CombatRay ray;
        if (movingDelivery) {
            Vec3 start = sourceMuzzleOrigin(slot);
            Vec3 direction = sourceCameraMuzzleAimDirection(slot, start, sourceRange);
            if (dev.capsulearena.combat.SourceRangedLaunchProfile.usesNodeDirection(slot.getSourceWeaponId())) {
                int index = sourceNormalWeaponSlotIndex(slot);
                var snapshot = getSourceMuzzleSnapshot(index, SOURCE_MUZZLE_SNAPSHOT_MAX_AGE_TICKS);
                direction = snapshot != null && snapshot.hasDirection()
                        ? new Vec3(snapshot.dx(),snapshot.dy(),snapshot.dz()) : movementFacingFromYaw();
            }
            ray = new CombatRay(lockedTarget, start.add(direction.scale(sourceRange)));
        } else ray = traceRangedTarget(slot, sourceRange);
        if (aimTimingStart != 0)
            dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeTiming(this,"ranged-aim",aimTimingStart,System.nanoTime());
        if (Boolean.getBoolean("capsulearena.tests.enabled")) {
            CapsuleArena.LOGGER.info(
                    "[Arena test hitscan] owner={} weapon={} origin={} look={} end={} target={}",
                    getId(), slot.getSourceWeaponId(), sourceMuzzleOrigin(slot),
                    getLookAngle(), ray.endpoint(), ray.target() != null ? ray.target().getId() : -1);
        }
        if (movingDelivery && ray.target() == null && slot.getDeliveryKind().seeksTarget()) {
            // Without a lock, ranged fire (0x6B0BF0/0x6B11F0 -> 0x6A9380 -> 0x6A02D0) writes Attack
            // +0x200 from the first unit hit along the ray toward the camera aim point, within the
            // weapon range; the birth direction stays the camera-muzzle one, and homing steers later.
            // Unlike the original's unit pass, Minecraft terrain blocks this ray.
            CombatRay aimed = traceRangedTarget(slot, sourceRange);
            if (aimed != null && aimed.target() != null) ray = new CombatRay(aimed.target(), ray.endpoint());
        }
        long birthTimingStart = clientCombatTestsEnabled() ? System.nanoTime() : 0;
        var delivery=spawnDeliveryEnvelope(slot, ray, movingDelivery, scopedManualShot);
        if (birthTimingStart != 0)
            dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeTiming(this,"projectile-birth",birthTimingStart,System.nanoTime());
        if (sourceMemberDispatchActive && sourceMemberDispatchVisualOnly) return;
        if (movingDelivery) return;
        LivingEntity bestTarget = ray.target();
        if (bestTarget != null) {
            Vec3 look = getLookAngle();
            if (look.lengthSqr() < 1.0E-6) {
                look = movementFacingFromYaw();
            }
            look = look.normalize();
            float finalDamage = calculateCombatDamage(slot, bestTarget, 0, scopedManualShot);
            // The target-aware ray owns this command even if the weapon also has a moving mode.
            applyCombatHit(bestTarget, finalDamage, look,
                    sourceHitPushVelocity(bestTarget, slot.getSourceProfile().knockbackRaw(), slot.getHitType()),
                    SourceHitReactionProfile.fromRangedRay(slot), false,null,
                    delivery==null?null:delivery.getOrdinaryContactKey());
        }
    }

    /**
     * 006B1970 -> vtable+A8/006A9B00 preview: camera chooses a point, then a
     * separate range-limited muzzle ray tests it. No attack, ammo, lock mutation,
     * network message or damage is produced by the HUD query.
     * Minecraft volumes/team filtering remain explicit scene adapters.
     */
    public boolean previewSourceWeaponCursorTarget(Vec3 cameraOrigin, Vec3 cameraDirection, float far) {
        return previewSourceWeaponCursorTarget(cameraOrigin, cameraDirection, far, null);
    }

    /** Read-only renderer bridge. The caller validates the exact form/slot/ammo
     * sample and supplies its actual drawn world position, not a head/eye offset.
     * A missing named node retains the existing source-authored fallback. */
    public boolean previewSourceWeaponCursorTarget(Vec3 cameraOrigin, Vec3 cameraDirection, float far,
                                                   @Nullable Vec3 renderedMuzzle) {
        if (attackFSM == null || !Float.isFinite(far) || far <= 0
                || cameraOrigin == null || cameraDirection == null
                || !Double.isFinite(cameraOrigin.x) || !Double.isFinite(cameraOrigin.y) || !Double.isFinite(cameraOrigin.z)
                || !Double.isFinite(cameraDirection.x) || !Double.isFinite(cameraDirection.y) || !Double.isFinite(cameraDirection.z)
                || cameraDirection.lengthSqr() < 1e-12) return false;
        WeaponSlot slot = attackFSM.getWeaponSlot(getWeaponSlot());
        if (slot == null || !slot.isEnabled()) return false;
        Vec3 muzzle = renderedMuzzle != null ? renderedMuzzle : sourceMuzzleOrigin(slot);
        if (!Double.isFinite(muzzle.x) || !Double.isFinite(muzzle.y) || !Double.isFinite(muzzle.z)) return false;
        boolean funnel = slot.getDeliveryKind() == WeaponDeliveryKind.FUNNEL;
        Vec3 queryOrigin = funnel ? combatOrigin() : muzzle;
        if (!Double.isFinite(queryOrigin.x) || !Double.isFinite(queryOrigin.y) || !Double.isFinite(queryOrigin.z)) return false;
        CombatRay cameraPick = traceCombatRay(slot, cameraOrigin,
                cameraDirection.normalize(), far, queryOrigin, funnel);
        Vec3 delta = cameraPick.endpoint().subtract(queryOrigin);
        if (delta.lengthSqr() < 1e-12) return false;
        return traceCombatRay(slot, queryOrigin, delta.normalize(),
                getSourceEffectiveWeaponRange(slot), null, funnel).target() != null;
    }

    private CombatRay traceFunnelTarget(WeaponSlot slot, float range) {
        Vec3 start = combatOrigin();
        Vec3 look = sourceCameraMuzzleAimDirection(slot, start, range, true);
        return traceCombatRay(slot, start, look, range, null, true);
    }

    @Nullable
    private CombatRay traceRangedTarget(WeaponSlot slot, float range) {
        Vec3 start = sourceMuzzleOrigin(slot);
        Vec3 look = sourceCameraMuzzleAimDirection(slot, start, range, false);
        // 006A9B00 additionally queries collision/range from the muzzle.
        // Positive-speed 006A7B30 does not: the actor owns swept contact later.
        return traceCombatRay(slot, start, look, range, null);
    }

    private Vec3 sourceCameraMuzzleAimDirection(WeaponSlot slot, Vec3 start, float range) {
        return sourceCameraMuzzleAimDirection(slot, start, range, false);
    }

    private Vec3 sourceCameraMuzzleAimDirection(WeaponSlot slot, Vec3 start, float range, boolean sourceUnitSphere) {
        if(!level().isClientSide && practiceBotController!=null && sourceScriptDispatchRequest==null) {
            Vec3 aim=practiceBotController.aiShotAim(this,slot,start);
            if(aim!=null)return aim;
        }
        Vec3 look = getLookAngle();
        if (look.lengthSqr() < 1.0E-6) {
            look = movementFacingFromYaw();
        }
        look = look.normalize();
        if(sourceScriptDispatchRequest!=null) {
            var adapter=dev.capsulearena.combat.SourceRangedScriptSceneAdapter.point(sourceScriptDispatchRequest.ray().position(),
                    ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
            var vector=dev.capsulearena.combat.SourceRangedScriptSceneAdapter.direction(sourceScriptDispatchRequest.ray().direction());
            Vec3 rayOrigin=position().add(adapter.x(),adapter.y(),adapter.z());
            Vec3 rayDirection=new Vec3(vector.x(),vector.y(),vector.z());
            if(rayDirection.lengthSqr()<1e-12)return Vec3.ZERO;
            var pick=traceCombatRay(slot,rayOrigin,rayDirection.normalize(),sourceScriptDispatchFar,start);
            return pick.endpoint().subtract(start).normalize();
        }
        int passengerId = getControllingPassenger() != null ? getControllingPassenger().getId() : -1;
        if (cameraAimPosition != null && cameraAimPassengerId == passengerId
                && tickCount - cameraAimTick <= dev.capsulearena.combat.SourceRangedAimRuntime.SNAPSHOT_MAX_AGE_TICKS) {
            Vec3 cameraOrigin = cameraAimPosition;
            CombatRay cameraPick = traceCombatRay(slot, cameraOrigin,
                    cameraAimDirection, cameraAimFar, start, sourceUnitSphere);
            if (cameraPick.endpoint().distanceToSqr(start) > 1.0e-12) {
                var converged = dev.capsulearena.combat.SourceRangedAimRuntime.muzzleDirection(
                        sourceAimVector(start), sourceAimVector(cameraPick.endpoint()));
                look = new Vec3(converged.x(), converged.y(), converged.z());
                cameraAimConvergenceCount++;
                if (Boolean.getBoolean("capsulearena.tests.enabled")) {
                    CapsuleArena.LOGGER.info("[Arena camera aim] owner={} weapon={} camera={} forward={} selected={} muzzle={} direction={} range={}",
                            getId(), slot.getSourceWeaponId(), cameraOrigin, cameraAimDirection,
                            cameraPick.endpoint(), start, look, range);
                }
            }
        }
        // No camera exists for server-only/NPC tests. Their explicit legacy ray
        // remains a non-camera adapter and is not counted as client aim evidence.
        return look;
    }

    private CombatRay traceCombatRay(WeaponSlot slot, Vec3 start, Vec3 look,
                                    float range, @Nullable Vec3 cameraSelectionMuzzle) {
        return traceCombatRay(slot,start,look,range,cameraSelectionMuzzle,false);
    }
    private CombatRay traceCombatRay(WeaponSlot slot,Vec3 start,Vec3 look,float range,
            @Nullable Vec3 cameraSelectionMuzzle,boolean sourceUnitSphere) {
        Vec3 end = start.add(look.scale(range));
        long terrainTimingStart = clientCombatTestsEnabled() ? System.nanoTime() : 0;
        int chunksBefore = terrainTimingStart != 0 && level() instanceof net.minecraft.server.level.ServerLevel server
                ? server.getChunkSource().getLoadedChunksCount() : -1;
        BlockHitResult blockHit = SourceLoadedTerrainClip.clip(level(),new ClipContext(
                start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        if (terrainTimingStart != 0)
            dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.observeTerrainClip(this,start,end,
                    terrainTimingStart,System.nanoTime(),chunksBefore,
                    level() instanceof net.minecraft.server.level.ServerLevel server ? server.getChunkSource().getLoadedChunksCount() : -1);
        boolean validBlock = blockHit.getType() != HitResult.Type.MISS
                && (cameraSelectionMuzzle == null
                || dev.capsulearena.combat.SourceRangedAimRuntime.acceptsPoint(
                        sourceAimVector(movementFacingFromYaw()), sourceAimVector(look),
                        sourceAimVector(cameraSelectionMuzzle), sourceAimVector(blockHit.getLocation())));
        double blockDistance = !validBlock
                ? Double.MAX_VALUE
                : blockHit.getLocation().distanceToSqr(start);
        AABB searchBox = new AABB(start, end).inflate(Math.max(
                1.0,
                SourceMeleeCollision.MAX_CURRENT_TARGET_SPHERE_RADIUS_BLOCKS
                        * SourceFunnelLinkedTargetRuntime.LINKED_BEAM_RADIUS_MULTIPLIER));

        LivingEntity bestTarget = null;
        double bestDistance = Double.MAX_VALUE;
        Vec3 bestHitLocation = !validBlock
                ? end : blockHit.getLocation();
        for (LivingEntity target : level().getEntitiesOfClass(
                LivingEntity.class,
                searchBox,
                this::isValidCombatTarget)) {
            // Minecraft adapter: use the target's real collision volume. The
            // former .75-block padding manufactured hits outside the body and
            // placed the literal contact ZFX there. Camera/muzzle convergence
            // owns aiming at short actors; collision must not compensate for it.
            // The independently recovered linked-unit source sphere remains below.
            Optional<Vec3> hit;
            if(sourceUnitSphere&&target instanceof UnitEntity) {
                var sphere=sourceMeleeTargetSphere(target);
                double sphereDistance=sphere==null?Double.NaN:dev.capsulearena.combat.SourceRangedAimRuntime.sphereHitDistance(
                        sourceAimVector(start),sourceAimVector(look),sourceAimVector(sphere.center()),sphere.radiusBlocks());
                Optional<Vec3> boxHit = clipRangedTargetBox(target.getBoundingBox(), start, end);
                double boxDistance = boxHit.map(p -> p.distanceTo(start)).orElse(Double.NaN);
                if (Double.isFinite(sphereDistance) && sphereDistance >= 0 && sphereDistance < range
                        && (!Double.isFinite(boxDistance) || sphereDistance <= boxDistance)) {
                    hit = Optional.of(start.add(look.scale(sphereDistance)));
                } else {
                    hit = boxHit;
                }
            } else if (cameraSelectionMuzzle == null && slot.getHitType() == WeaponHitType.BEAM_ENERGY
                    && target instanceof UnitEntity targetMachine
                    && targetMachine.isSourceFunnelLinkedTarget()) {
                SourceMeleeCollision.Sphere sourceSphere =
                        sourceMeleeTargetSphere(targetMachine);
                boolean boostStart = targetMachine.getMovementFSM() != null
                        && targetMachine.getMovementFSM().getCurrentState()
                        == MovementState.BOOST_START;
                if (sourceSphere != null) {
                    lastSourceLinkedBeamCollisionMultiplier =
                            SourceFunnelLinkedTargetRuntime
                                    .linkedBeamCollisionRadiusMultiplier(boostStart);
                    lastSourceLinkedBeamCollisionTargetId = targetMachine.getId();
                    sourceLinkedBeamCollisionCheckCount++;
                    hit = SourceFunnelLinkedTargetRuntime.clipLinkedBeam(
                            start, end, sourceSphere.center(),
                            sourceSphere.radiusBlocks(), boostStart);
                } else {
                    hit = clipRangedTargetBox(target.getBoundingBox(), start, end);
                }
            } else {
                hit = clipRangedTargetBox(target.getBoundingBox(), start, end);
            }
            if (hit.isEmpty()) {
                continue;
            }
            if (cameraSelectionMuzzle != null
                    && !dev.capsulearena.combat.SourceRangedAimRuntime.acceptsPoint(
                            sourceAimVector(movementFacingFromYaw()), sourceAimVector(look),
                            sourceAimVector(cameraSelectionMuzzle), sourceAimVector(hit.get()))) continue;
            double distance = hit.get().distanceToSqr(start);
            if (distance >= blockDistance) {
                continue;
            }
            if (distance < bestDistance) {
                bestDistance = distance;
                bestTarget = target;
                bestHitLocation = hit.get();
            }
        }

        return new CombatRay(bestTarget, bestHitLocation, bestTarget == null && validBlock);
    }

    private static Optional<Vec3> clipRangedTargetBox(AABB box, Vec3 start, Vec3 end) {
        Vec3 delta = end.subtract(start);
        double length = delta.length();
        if (length <= 1e-12) return Optional.empty();
        Vec3 direction = delta.scale(1.0/length);
        double distance = dev.capsulearena.combat.SourceRangedAimRuntime.boxHitDistance(
                sourceAimVector(start), sourceAimVector(direction),
                new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(box.minX, box.minY, box.minZ),
                new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(box.maxX, box.maxY, box.maxZ));
        return Double.isFinite(distance) && distance >= 0 && distance < length
                ? Optional.of(start.add(direction.scale(distance))) : Optional.empty();
    }

    /** Source closest-hit ordering over the declared Minecraft collision
     * carrier. Not a claim that MC AABBs/voxels are native unit OBB/mesh data. */
    public record SourceActorRay(LivingEntity target,Vec3 endpoint,boolean terrainImpact){}
    public SourceActorRay traceSourceActorRay(UnitEntity originalCreator,SourceWeaponBank.ActorOrigin origin,
            Vec3 start,Vec3 forward,float sourceRangeRaw){
        if(level().isClientSide)throw new IllegalStateException("server owns actor scene collision");
        if(originalCreator==null||originalCreator.level()!=level())return null;
        var bank=SourceWeaponBank.resolveActorBank(originalCreator.sourceWeaponBanks.values(),origin);
        if(bank==null)return null; // retain existing invalid-origin-before-RNG/HP/SP rule
        float range=sourceRangeRaw/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        if(!Float.isFinite(range)||range<=0||forward.lengthSqr()<1e-12)return new SourceActorRay(null,start,false);
        var ray=traceCombatRay(bank.slot(origin.slot()),start,forward,range,null);
        return new SourceActorRay(ray.target(),ray.endpoint(),ray.terrainContact());
    }

    private ArenaProjectileEntity spawnDeliveryEnvelope(WeaponSlot slot, CombatRay ray, boolean movingDelivery) {
        return spawnDeliveryEnvelope(slot, ray, movingDelivery, false);
    }

    private ArenaProjectileEntity spawnDeliveryEnvelope(WeaponSlot slot, CombatRay ray, boolean movingDelivery,
                                       boolean scopedManualShot) {
        if (level().isClientSide || slot == null || ray == null) return null;
        ArenaProjectileEntity projectile = ModEntities.PROJECTILE.get().create(level());
        if (projectile == null) return null;
        Vec3 muzzleOrigin = sourceMuzzleOrigin(slot);
        if (movingDelivery) {
            Vec3 direction = ray.endpoint().subtract(muzzleOrigin);
            Vec3 secondary=null;
            if(dev.capsulearena.combat.SourceRangedLaunchProfile.usesNodeDirection(slot.getSourceWeaponId())) {
                var sample=getSourceMuzzleSnapshot(sourceNormalWeaponSlotIndex(slot),SOURCE_MUZZLE_SNAPSHOT_MAX_AGE_TICKS);
                // Native exact-node miss uses the unit scene up, not a guessed
                // perpendicular axis. The camera branch owns its own cross.
                secondary=sample!=null&&sample.hasDirection()&&sample.hasSecondary()
                        ?new Vec3(sample.ux(),sample.uy(),sample.uz()):new Vec3(0,1,0);
            }
            projectile.configureMoving(this, slot, muzzleOrigin, direction,
                    ray.target() != null ? ray.target().getId() : -1,
                    getSourceEffectiveWeaponRange(slot),secondary);
        } else {
            boolean secondary = sourceMemberDispatchActive && sourceMemberDispatchVisualOnly;
            projectile.configureBeam(this, slot, muzzleOrigin, ray.endpoint(),
                    !secondary && ray.target() != null ? ray.target().getId() : -1, !secondary && ray.terrainContact());
        }
        projectile.setSourceManualSniperShot(scopedManualShot);
        projectile.setSourceAttackMember(sourceMemberDispatchActive ? sourceMemberDispatchIndex : -1,
                sourceMemberDispatchActive && sourceMemberDispatchVisualOnly);
        var release=ordinaryShot(slot,projectile.getUUID(),dev.capsulearena.combat.OrdinaryShotKey.Origin.DELIVERY,
                projectile.getSourceAttackMember());
        projectile.setOrdinaryShotKey(release);
        if(!movingDelivery&&ray.target()!=null&&!projectile.isSourceVisualOnly()&&release!=null)
            projectile.setOrdinaryContactKey(new dev.capsulearena.combat.OrdinaryContactKey(release,1,ray.target().getUUID()),ray.target());
        level().addFreshEntity(projectile);
        return projectile;
    }

    private record CombatRay(@Nullable LivingEntity target, Vec3 endpoint, boolean terrainContact) {
        CombatRay(@Nullable LivingEntity target, Vec3 endpoint) { this(target, endpoint, false); }
    }

    private boolean isValidCombatTarget(@Nullable LivingEntity target) {
        if (target == null || target == this || !target.isAlive() || !acceptsSourceCombatTarget(target)) {
            return false;
        }
        if (target == getControllingPassenger() || target.getVehicle() == this) {
            return false;
        }
        // A Minecraft passenger is the pilot carrier, not a second original battle
        // target occupying the same screen-space ray. Route lock, item effects,
        // and weapon contact to the piloted CUnit/machine entity.
        if (target.getVehicle() instanceof UnitEntity) {
            return false;
        }
        if (target instanceof Player player && player.isSpectator()) {
            return false;
        }
        return true;
    }

    private boolean isDefaultAutoLockTarget(@Nullable LivingEntity target) {
        if (target == null) return false;
        if (target instanceof UnitEntity || target instanceof Player) return true;
        if (target instanceof Enemy || target.getType().getCategory() == MobCategory.MONSTER) return true;
        if (target instanceof NeutralMob neutral && neutral.isAngry()) return true;
        if (target instanceof Mob mob && mob.getTarget() != null) {
            LivingEntity angerTarget = mob.getTarget();
            return angerTarget == this || angerTarget == getControllingPassenger();
        }
        return false;
    }

    private boolean isSourceAutoLockTarget(@Nullable LivingEntity target) {
        return isValidCombatTarget(target)
                && isDefaultAutoLockTarget(target)
                && (!(target instanceof UnitEntity machine)
                        || !machine.getSourceStealthState().blocksAutoLock());
    }

    private boolean isServerPullTravelActive() {
        if (getControllingPassenger() != null || !isAlive() || !isSourceMatchCombatActive()) return false;
        if (getSourcePullAttackerId() >= 0) return true;
        return movementFSM != null && (movementFSM.getCurrentState() == MovementState.SUPER_BOOST
                || movementFSM.getPendingSourceState() == MovementState.SUPER_BOOST);
    }

    private boolean isSourceOrdinaryAutoLockTarget(@Nullable LivingEntity target) {
        if (!isSourceAutoLockTarget(target)) return false;
        if (!(target instanceof UnitEntity machine)) return true;
        // 68D7B9 rejects the candidate's local cinematic states 3 and 4.
        // Ordinary knockdown (2) is still trackable even when damage is refused.
        SourceUnitHurtState status = machine.getCurrentSourceUnitStatus();
        return status != SourceUnitHurtState.SPECIAL && status != SourceUnitHurtState.SPECIAL_HURT
                && !Boolean.TRUE.equals(machine.getSourceGaugeFeature(SourceStealthRuntime.FEATURE_ORDINARY_LOCKOUT));
    }

    /**
     * Voxel occlusion adapter for source combat queries. The caller owns the
     * authenticated Sight/RangeSize limit; LivingEntity.hasLineOfSight adds an
     * unrelated 128-block AI cap that truncates Sight plus CUnit+0xD54.
     * Keep the existing eye-to-eye geometry and solid-block/fluid policy here;
     * native CUnit scene-ray origins and triangle parity remain separate gaps.
     * Do not override vanilla visibility used by other Minecraft AI consumers.
     */
    private boolean hasSourceCombatLineOfSight(@Nullable Entity target) {
        return target != null && target.level() == level()
                && SourceLoadedTerrainClip.clip(level(),new ClipContext(
                        new Vec3(getX(), getEyeY(), getZ()),
                        new Vec3(target.getX(), target.getEyeY(), target.getZ()),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
                        .getType() == HitResult.Type.MISS;
    }

    public Vec3 getSourceCombatOrigin() {
        UnitDefinition definition = getUnitDefinition();
        if (definition == null || definition.getSourceMovementProfile() == null) {
            // Entity construction precedes UNIT_ID application. This bootstrap
            // branch is unreachable for a configured playable combat action.
            return position().add(0.0, getBbHeight() * 0.5, 0.0);
        }
        float yOffset = SourceCombatOriginRuntime.minecraftYOffset(
                definition.getModelId(),
                definition.getSourceMovementProfile().unitScaleRaw25B(),
                getSourceSpeedMultiplier(),
                ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
        return position().add(0.0, yOffset, 0.0);
    }

    private Vec3 combatOrigin() {
        return getSourceCombatOrigin();
    }

    private Vec3 sourceMuzzleOrigin(@Nullable WeaponSlot slot) {
        if (sourceMemberDispatchActive && slot == sourceMemberDispatchSlot) return sourceMemberDispatchOrigin;
        if (slot != null && attackFSM != null) {
            for (int index = 0; index < AttackFSM.WEAPON_SLOT_COUNT; index++) {
                if (attackFSM.getWeaponSlot(index) != slot) continue;
                var snapshot = getSourceMuzzleSnapshot(index, SOURCE_MUZZLE_SNAPSHOT_MAX_AGE_TICKS);
                if (snapshot != null) {
                    return position().add(snapshot.x(), snapshot.y(), snapshot.z());
                }
                break;
            }
        }
        // original client FUN_00699810 uses FUN_006703D0 when the named scene node is
        // null or absent: base position plus serialized common maxY/2 *C88.
        // This is source-authored and never a Minecraft eye/head fallback.
        return combatOrigin();
    }

    public Vec3 aiMuzzleOrigin() {
        return sourceMuzzleOrigin(attackFSM==null?null:attackFSM.getWeaponSlot(getWeaponSlot()));
    }

    @Nullable
    public SourceMeleeCollision.Sphere sourceAiSceneSphere() {
        return sourceMeleeTargetSphere(this);
    }

    /** Stock scene probe reads the final selected-slot attachment on the current model pose. */
    @Nullable
    public Vec3 sourceAiRangedProbeAnchor() {
        var definition=getUnitDefinition();
        if (definition==null) return null;
        var nodes=definition.getSourceWeaponAttachmentNodesForSlot(getWeaponSlot());
        if (nodes.isEmpty()) return combatOrigin();
        String node=nodes.getLast();
        if (!dev.capsulearena.combat.SourceModelActionCatalog.packagedUnitModel(definition.getModelId())
                .hasSourceNodeExact(node)) return combatOrigin();
        if (sourceRetainedRangeClock==null) return null;
        var origin=UnitRegistry.getUnit(getModelOriginFormId());
        if (origin==null) return null;
        var idle=origin.getAnimationLocation(dev.capsulearena.data.AnimationSlot.WAIT_01);
        float floor=dev.capsulearena.combat.SourceRangedPreparationPose.originFloor(origin.getModelId(),
                idle==null?"":idle.getPath().replace(ContentIdentity.root()+"/animations/","").replace(".ani",""));
        var offset=sourceRetainedRangeClock.sampleCurrentNode(node,
                getSourceModelBaseScaleBlocks()*getSourceCombatItemModelScale(),getYRot(),floor);
        return offset==null?null:position().add(offset.x(),offset.y(),offset.z());
    }

    private Vec3 horizontalLookDirection() {
        Vec3 look = getLookAngle();
        Vec3 horizontal = new Vec3(look.x, 0.0, look.z);
        if (horizontal.lengthSqr() < 1.0E-6) {
            horizontal = movementFacingFromYaw();
        }
        return horizontal.normalize();
    }

    private float calculateCombatDamage(WeaponSlot slot, LivingEntity target, int comboIndex) {
        return calculateCombatDamage(slot, target, comboIndex, false);
    }

    private float calculateCombatDamage(WeaponSlot slot, LivingEntity target, int comboIndex,
                                        boolean scopedManualShot) {
        return calculateCombatDamage(slot, target, comboIndex, scopedManualShot, null);
    }

    private float calculateCombatDamage(WeaponSlot slot, LivingEntity target, int comboIndex,
                                        boolean scopedManualShot, @Nullable SourceWeaponBank actorBank) {
        lastSourceNormalPacket=null;lastSourceNormalPacketTargetId=lastSourceNormalPacketWeaponId=-1;
        if(actorBank==null && supportsSourceNormalPacket(slot)) {
            var packet=calculateSourceNormalDamagePacket(slot,target,comboIndex,scopedManualShot);
            rollSourceCustomCriticalRearm(target);
            lastSourceNormalPacket=packet;lastSourceNormalPacketTargetId=target.getId();lastSourceNormalPacketWeaponId=slot.getSourceWeaponId();
            return ArenaStatAdapter.toMinecraftDamage(packet.reportedRaw());
        }
        int defense = 0;
        float typeMultiplier = 1.0f;
        if (target instanceof UnitEntity targetMachine) {
            defense = targetMachine.getUnitDefense();
            typeMultiplier = getSourceDamageAffinity(targetMachine);
        }
        float packetDamage = slot.getDamageForCombo(comboIndex);
        int sourceSlotIndex = actorBank != null ? actorBank.actorOrigin(slot).slot()
                : sourceNormalWeaponSlotIndex(slot);
        if (sourceSlotIndex >= 0) {
            packetDamage += getSourceAttackSkillModifiers(
                    sourceSlotIndex, actorBank != null ? actorBank.alternate()
                            : isSourceAlternateCombatMode()).minecraftDamageAdd();
        }
        SourceEquipmentSkillRegistry.EquipmentProfile equipment =
                SourceEquipmentSkillRegistry.getProfile(getSourceEquipmentSkillId());
        SourceAttackRandom.Roll attackRoll = SourceCrtRandomStreams.next(sourceCrtSessionId(),
                SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
        int sourceBasePacketDamage = ArenaStatAdapter.toSourceDamage(packetDamage);
        if (isSourceAttackMaximizerActive()) {
            SourceCombatItemWeaponRuntime.PacketDamage packetResult =
                    SourceCombatItemWeaponRuntime.resolvePacketDamage(
                            sourceBasePacketDamage, attackRoll.rawValue(), true);
            recordAttackPacketTelemetry(packetResult);
            packetDamage = packetResult.minecraftPacketDamage();
        } else {
            SourceEquipmentSkillRegistry.AttackPacketResult packetResult =
                    SourceEquipmentSkillRegistry.resolveAttackBasePacketDamage(
                            getSourceEquipmentSkillId(), getHealth(), getMaxHealth(),
                            sourceBasePacketDamage, attackRoll.rawValue());
            entityData.set(LAST_ATTACK_RANDOM_RAW, packetResult.sourceRandomRaw());
            entityData.set(LAST_ATTACK_SCALAR_BITS,
                    Float.floatToRawIntBits(packetResult.appliedScalar()));
            entityData.set(LAST_ATTACK_PACKET_DAMAGE_BEFORE,
                    packetResult.packetDamageBefore());
            entityData.set(LAST_ATTACK_PACKET_DAMAGE_AFTER,
                    packetResult.packetDamageAfter());
            entityData.set(LAST_ATTACK_MAXIMIZED, packetResult.maximized());
            entityData.set(ATTACK_RANDOM_SEQUENCE,
                    entityData.get(ATTACK_RANDOM_SEQUENCE) + 1);
            // 693F00's sampled integer packet is the actual damage carrier,
            // not just +99C/HIT/Smash telemetry. Feature 8 overrides its scalar;
            // it is not the condition for forwarding a packet to the victim.
            packetDamage = ArenaStatAdapter.toMinecraftDamage(
                    packetResult.packetDamageAfter());
        }
        int fatalPacketBefore = ArenaStatAdapter.toSourceDamage(packetDamage);
        int fatalPacketAfter = applySourceSpecialFeature13(slot, fatalPacketBefore);
        if (fatalPacketAfter != fatalPacketBefore) {
            packetDamage = ArenaStatAdapter.toMinecraftDamage(fatalPacketAfter);
        }
        int sniperPacketBefore = ArenaStatAdapter.toSourceDamage(packetDamage);
        boolean sourceMachineTarget = target instanceof UnitEntity;
        int directionClassRaw = sourceMachineTarget
                ? sourceAttackDirectionClass((UnitEntity) target) : 0;
        SourceEquipmentSkillRegistry.SniperPacketResult sniperPacket =
                SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(
                        scopedManualShot && hasSourceSniperFeature(),
                        sniperPacketBefore, scopedManualShot, sourceMachineTarget,
                        directionClassRaw);
        entityData.set(LAST_SNIPER_MANUAL_MODE_RAW, sniperPacket.modeRaw());
        entityData.set(LAST_SNIPER_MANUAL_MULTIPLIER_BITS,
                Float.floatToRawIntBits(sniperPacket.multiplier()));
        entityData.set(LAST_SNIPER_PACKET_DAMAGE_BEFORE,
                sniperPacket.packetDamageBefore());
        entityData.set(LAST_SNIPER_PACKET_DAMAGE_AFTER,
                sniperPacket.packetDamageAfter());
        entityData.set(LAST_SNIPER_DIRECTION_CLASS_RAW,
                sniperPacket.directionClassRaw());
        entityData.set(LAST_SNIPER_MANUAL_FEATURE_ACTIVE,
                sniperPacket.featureActive());
        if (sniperPacket.modeRaw() != 0) {
            entityData.set(SNIPER_MANUAL_SEQUENCE,
                    entityData.get(SNIPER_MANUAL_SEQUENCE) + 1);
            packetDamage = ArenaStatAdapter.toMinecraftDamage(sniperPacket.packetDamageAfter());
        }
        if (equipment != null && equipment.runtimeSupported()
                && equipment.featureRaw() == 16
                && equipment.isActive(getHealth(), getMaxHealth())) {
            int sourcePacketDamage = ArenaStatAdapter.toSourceDamage(packetDamage);
            SourceAttackRandom.Roll criticalRoll = SourceCrtRandomStreams.next(sourceCrtSessionId(),
                    SourceCrtRandomStreams.Consumer.FEATURE_16_CRITICAL_CHANCE).roll();
            int roll = forcedEquipmentCriticalRoll >= 0
                    ? forcedEquipmentCriticalRoll : criticalRoll.rawValue() % 100;
            forcedEquipmentCriticalRoll = -1;
            SourceEquipmentSkillRegistry.CriticalResult critical =
                    SourceEquipmentSkillRegistry.resolveAttackPacketDamage(
                            getSourceEquipmentSkillId(), getHealth(), getMaxHealth(),
                            sourcePacketDamage, roll);
            entityData.set(LAST_EQUIPMENT_CRITICAL, critical.critical());
            entityData.set(
                    LAST_EQUIPMENT_PACKET_DAMAGE_BEFORE, critical.packetDamageBefore());
            entityData.set(
                    LAST_EQUIPMENT_PACKET_DAMAGE_AFTER, critical.packetDamageAfter());
            entityData.set(
                    EQUIPMENT_CRITICAL_SEQUENCE,
                    entityData.get(EQUIPMENT_CRITICAL_SEQUENCE) + 1);
            packetDamage = ArenaStatAdapter.toMinecraftDamage(critical.packetDamageAfter());
        }
        return dev.capsulearena.combat.ArenaDamageFormula.compute(
                packetDamage, getUnitAttack(), defense, typeMultiplier);
    }

    /** CUnit+0xD30 cleared: the custom-option critical is ready. The CUnit constructor sets the
     * flag (0x681496), so a unit starts spent; only the server's 0x4CA re-arm clears it. */
    private boolean sourceCustomCriticalReady;
    private int sourceCustomCriticalCount;
    public boolean isSourceCustomCriticalReady(){return sourceCustomCriticalReady;}
    public int getSourceCustomCriticalCount(){return sourceCustomCriticalCount;}
    public boolean setSourceCustomCriticalServerSeedForTest(int seed){
        if(level().isClientSide)return false;
        dev.capsulearena.combat.SourceCustomCritical.seedServerSessionForTest(sourceCrtSessionId(),seed);return true;
    }
    /** 0x6942C4..0x694490: the packet's critical factor. Feature 1 present, flag clear, weapon
     * AttackStyle 1 and a unit victim: 1.3f, the flag set and the custom-critical effect at the victim, whose two
     * 0x4088B0 offsets follow the packet scalar's draw. */
    private float sourceCustomCriticalFactor(WeaponSlot slot,LivingEntity target){
        if(!sourceCustomCriticalReady||!(target instanceof UnitEntity victim)||slot.getSourceProfile().attackStyleRaw()!=1
                ||sourceCustomGaugeInputs.customFeatures().query(dev.capsulearena.combat.SourceCustomCritical.FEATURE)
                        !=dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES)return 1f;
        sourceCustomCriticalReady=false;sourceCustomCriticalCount++;
        int x=SourceCrtRandomStreams.next(sourceCrtSessionId(),SourceCrtRandomStreams.Consumer.CUSTOM_CRITICAL_EFFECT_OFFSET).roll().rawValue();
        int y=SourceCrtRandomStreams.next(sourceCrtSessionId(),SourceCrtRandomStreams.Consumer.CUSTOM_CRITICAL_EFFECT_OFFSET).roll().rawValue();
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntityAndSelf(victim,
                new dev.capsulearena.network.CustomCriticalEffectPayload(victim.getId(),getId(),
                        dev.capsulearena.combat.SourceCustomCritical.effectOffsetX(x),dev.capsulearena.combat.SourceCustomCritical.effectOffsetY(y)));
        return dev.capsulearena.combat.SourceCustomCritical.MULTIPLIER;
    }
    /** BattleServer, after applying this unit's ordinary (0xA4F) or actor (0xA2A) hit to another
     * unit (0x4A0300): every feature-1 option rolls rand()%1000 < value (0x466720) and a success
     * re-arms the critical through PT_NTF_CUSTOM_SKILL_INVOKE 0x4CA (0x4CA200 -> 0x4111E0). */
    private void rollSourceCustomCriticalRearm(LivingEntity target){
        if(level().isClientSide||!(target instanceof UnitEntity)||target==this)return;
        for(int value:dev.capsulearena.combat.SourceCustomCritical.chances(sourceCustomGaugeInputs))
            if(dev.capsulearena.combat.SourceCustomCritical.serverRearms(
                    dev.capsulearena.combat.SourceCustomCritical.nextServerRand(sourceCrtSessionId()),value))sourceCustomCriticalReady=true;
    }

    private dev.capsulearena.combat.SourceNormalDamagePacket.Delivery lastSourceNormalPacket;
    private int lastSourceNormalPacketTargetId=-1;
    private int lastSourceNormalPacketWeaponId=-1;
    public dev.capsulearena.combat.SourceNormalDamagePacket.Delivery getLastSourceNormalDamagePacket(){return lastSourceNormalPacket;}
    public int getLastSourceNormalDamagePacketTargetId(){return lastSourceNormalPacketTargetId;}
    private static boolean supportsSourceNormalPacket(WeaponSlot slot) {
        return slot!=null && slot.getSpecialAttackFamily()==SpecialAttackFamily.NONE
                &&slot.getDeliveryKind()!=WeaponDeliveryKind.FUNNEL &&slot.getDeliveryKind()!=WeaponDeliveryKind.REMOTE_MELEE
                &&slot.getDeliveryKind()!=WeaponDeliveryKind.UNRESOLVED;
    }
    private dev.capsulearena.combat.SourceIntegerDamagePacket sourceNormalPacketSnapshot(LivingEntity target,WeaponSlot slot) {
        return lastSourceNormalPacketTargetId==target.getId() && supportsSourceNormalPacket(slot)
                &&slot.getSourceWeaponId()==lastSourceNormalPacketWeaponId?lastSourceNormalPacket:null;
    }
    private dev.capsulearena.combat.SourceNormalDamagePacket.Delivery calculateSourceNormalDamagePacket(
            WeaponSlot slot,LivingEntity target,int comboIndex,boolean manualShot) {
        var precision=dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24;
        var input=dev.capsulearena.combat.SourceMultiDamageInputs.resolve(getSourceCustomMovementSkillIds());
        var victim=target instanceof UnitEntity g?g:null;
        var resistance=victim==null?SourceUnitSkillModifier.resolveSelected(List.of()):victim.getSourceUnitSkillResistance();
        int index=sourceNormalWeaponSlotIndex(slot),range=slot.getSourceProfile().rangeTypeRaw();
        int bonus=index<0?0:getSourceAttackSkillModifiers(index).damageAddRaw();
        float basis=ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(comboIndex));
        if(slot.getSourceProfile().attackStyleRaw()==1)basis=basis*input.power(range);
        basis=basis+bonus;int pierce=(slot.getSourceProfile().pierceRate()+input.pierce(range))&255;
        float calculated=dev.capsulearena.combat.SourceNormalDamagePacket.targetFloat(basis,getUnitAttack(),
                victim==null?0:victim.getUnitDefense(),victim==null?1:getSourceDamageAffinity(victim),resistance,
                slot.getHitType().getSourceRaw(),range,pierce,precision);
        int targetInteger=(int)calculated;
        var roll=SourceCrtRandomStreams.next(sourceCrtSessionId(),SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
        var base=SourceEquipmentSkillRegistry.resolveAttackBasePacketDamage(getSourceEquipmentSkillId(),getHealth(),getMaxHealth(),Math.max(0,targetInteger),roll.rawValue());
        boolean maximized=isSourceAttackMaximizerActive()||base.maximized();float scalar=maximized?1.15f:base.appliedScalar();
        int direction=victim==null?0:sourceAttackDirectionClass(victim);
        var manual = SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(
                manualShot && hasSourceSniperFeature(), 0, manualShot, victim != null, direction);
        // Custom feature 1 (not the equipment Feature16): the one-shot critical factor.
        float customCritical=sourceCustomCriticalFactor(slot,target);
        int predicted=dev.capsulearena.combat.SourceNormalDamagePacket.finish(targetInteger,scalar,1,manual.modeRaw(),customCritical,false,precision);
        int sampled=dev.capsulearena.combat.SourceNormalDamagePacket.finish(targetInteger,scalar,1,0,1,false,precision);
        recordAttackPacketTelemetry(new SourceCombatItemWeaponRuntime.PacketDamage(Math.max(0,targetInteger),sampled,roll.rawValue(),base.ordinaryScalar(),scalar,maximized));
        entityData.set(LAST_SNIPER_MANUAL_MODE_RAW,manual.modeRaw());entityData.set(LAST_SNIPER_MANUAL_MULTIPLIER_BITS,Float.floatToRawIntBits(manual.multiplier()));
        entityData.set(LAST_SNIPER_PACKET_DAMAGE_BEFORE,Math.max(0,targetInteger));entityData.set(LAST_SNIPER_PACKET_DAMAGE_AFTER,predicted);
        entityData.set(LAST_SNIPER_DIRECTION_CLASS_RAW,direction);entityData.set(LAST_SNIPER_MANUAL_FEATURE_ACTIVE,manual.featureActive());
        if(manual.modeRaw()!=0)entityData.set(SNIPER_MANUAL_SEQUENCE,entityData.get(SNIPER_MANUAL_SEQUENCE)+1);
        int reported=predicted;var equipment=SourceEquipmentSkillRegistry.getProfile(getSourceEquipmentSkillId());
        entityData.set(LAST_EQUIPMENT_CRITICAL,false);entityData.set(LAST_EQUIPMENT_PACKET_DAMAGE_BEFORE,predicted);
        entityData.set(LAST_EQUIPMENT_PACKET_DAMAGE_AFTER,predicted);
        // 6B2680 consumes melee Feature16 (CC8/CCC) AFTER target calculation.
        // Ranged projectile Feature20 (CD0/CD4) is a different producer; a
        // beam/rifle never reads the melee critical accumulator.
        SourceUnitSkillStats.MeleeCritical meleeCritical = null;
        if (slot.getDeliveryKind() == WeaponDeliveryKind.MELEE) {
            meleeCritical = SourceUnitSkillStats.resolveMeleeCritical(getSourceEffectiveUnitSkillIds());
            if (equipment != null && equipment.runtimeSupported() && equipment.featureRaw() == 16
                    && equipment.isActive(getHealth(), getMaxHealth())) {
                var equipmentContribution = new SourceUnitSkillStats.MeleeCritical(
                        equipment.activeRateRaw(), equipment.activeResultRaw());
                meleeCritical = meleeCritical == null ? equipmentContribution : meleeCritical.accumulate(equipmentContribution);
            }
        }
        SourceEquipmentSkillRegistry.CriticalResult critical = null;
        if (meleeCritical != null) {
            var criticalRoll=SourceCrtRandomStreams.next(sourceCrtSessionId(),SourceCrtRandomStreams.Consumer.FEATURE_16_CRITICAL_CHANCE).roll();
            int chance=forcedEquipmentCriticalRoll>=0?forcedEquipmentCriticalRoll:criticalRoll.rawValue()%100;forcedEquipmentCriticalRoll=-1;
            critical = SourceEquipmentSkillRegistry.applyMeleeCritical(
                    predicted, chance, meleeCritical.chance(), meleeCritical.bonusPercent());
        } else if (slot.getDeliveryKind() != WeaponDeliveryKind.MELEE && slot.getHitType() == WeaponHitType.PROJECTILE_PHYSICAL) {
            // 643F9E, 6937EF and 6A2869 test Weapon+6B: material 2.
            // The additional roll comes after the ordinary damage integer.
            var projectile = SourceUnitSkillStats.resolveProjectileCritical(getSourceEffectiveUnitSkillIds());
            int attachedId = slot.getSourceProfile().specialFeatureId();
            var attached = attachedId > 0 ? SourceCombatItemRegistry.getStatusProfile(attachedId) : null;
            if (projectile != null || attached != null && attached.featureRaw() == 20) {
                if (projectile == null) projectile = SourceUnitSkillStats.ProjectileCritical.ZERO;
                var roll20 = SourceCrtRandomStreams.next(sourceCrtSessionId(), SourceCrtRandomStreams.Consumer.FEATURE_20_CRITICAL_CHANCE).roll();
                critical = SourceEquipmentSkillRegistry.applyPostPacketCritical(
                        predicted, roll20.rawValue(), projectile.chance(), projectile.bonusPercent());
            }
        }
        if (critical != null) {
            reported=critical.packetDamageAfter();entityData.set(LAST_EQUIPMENT_CRITICAL,critical.critical());
            entityData.set(LAST_EQUIPMENT_PACKET_DAMAGE_BEFORE,predicted);entityData.set(LAST_EQUIPMENT_PACKET_DAMAGE_AFTER,reported);
            entityData.set(EQUIPMENT_CRITICAL_SEQUENCE,entityData.get(EQUIPMENT_CRITICAL_SEQUENCE)+1);
        }
        boolean guard=false;
        if(victim!=null&&victim.getAttackFSM()!=null){var g=victim.getAttackFSM().getGuardSystem();
            guard=g.acceptsSourceShieldHit(victim.getWeaponSlot(),direction,slot.getHitType());}
        return new dev.capsulearena.combat.SourceNormalDamagePacket.Delivery(predicted,reported,guard,basis,calculated,targetInteger,
                roll.rawValue(),scalar,manual.modeRaw(),slot.getSourceProfile().pierceRate(),pierce);
    }

    private void recordAttackPacketTelemetry(
            SourceCombatItemWeaponRuntime.PacketDamage packet) {
        entityData.set(LAST_ATTACK_RANDOM_RAW, packet.sourceRandomRaw());
        entityData.set(LAST_ATTACK_SCALAR_BITS,
                Float.floatToRawIntBits(packet.appliedScalar()));
        entityData.set(LAST_ATTACK_PACKET_DAMAGE_BEFORE,
                packet.packetDamageBefore());
        entityData.set(LAST_ATTACK_PACKET_DAMAGE_AFTER,
                packet.packetDamageAfter());
        entityData.set(LAST_ATTACK_MAXIMIZED, packet.maximized());
        entityData.set(ATTACK_RANDOM_SEQUENCE,
                entityData.get(ATTACK_RANDOM_SEQUENCE) + 1);
    }

    private int sourceNormalWeaponSlotIndex(WeaponSlot slot) {
        if (slot == null || attackFSM == null) return -1;
        for (int index = 0; index < 3; index++) {
            WeaponSlot candidate = attackFSM.getWeaponSlot(index);
            if (candidate == slot || (candidate != null
                    && candidate.getSourceWeaponId() > 0
                    && candidate.getSourceWeaponId() == slot.getSourceWeaponId())) {
                return index;
            }
        }
        return -1;
    }

    private int sourceAttackDirectionClass(UnitEntity target) {
        Vec3 attackerFacing = calculateViewVector(0.0f, getYRot());
        Vec3 targetFacing = target.calculateViewVector(0.0f, target.getYRot());
        return dev.capsulearena.combat.SourceShieldHitResolver.classify(
                sourceShieldVector(targetFacing), sourceShieldVector(attackerFacing),
                sourceShieldVector(target.position()), sourceShieldVector(position()));
    }

    private java.util.UUID sourceCrtSessionId() {
        LivingEntity pilot = getControllingPassenger();
        return pilot != null ? pilot.getUUID() : getUUID();
    }

    private Vec3 knockbackDirectionTo(LivingEntity target) {
        Vec3 direction = target.position().subtract(position());
        Vec3 horizontal = new Vec3(direction.x, 0.0, direction.z);
        if (horizontal.lengthSqr() < 1.0E-6) {
            horizontal = horizontalLookDirection();
        }
        return horizontal.normalize();
    }

    private void recordSourceHitReaction(SourceHitReactionProfile reaction) {
        if (level().isClientSide || reaction == null) return;
        entityData.set(LAST_HIT_WEAPON_ID, reaction.sourceWeaponId());
        entityData.set(LAST_HIT_TYPE_RAW, reaction.hitType().getSourceRaw());
        entityData.set(LAST_HURT_TYPE_RAW, reaction.hurtTypeRaw());
        entityData.set(LAST_STUN_BASE_RAW, reaction.stunBaseRaw());
        entityData.set(LAST_STUN_FINAL_RAW, reaction.stunFinalRaw());
        entityData.set(LAST_STUN_APPLIED_RAW, reaction.stunAppliedRaw());
        entityData.set(LAST_UNIT_HURT_STATE_RAW, reaction.unitHurtState().getSourceRaw());
        setCurrentSourceUnitStatus(reaction.unitHurtState());
        entityData.set(LAST_IMPACT_EFFECT_PATH, reaction.impactEffectPath());
        entityData.set(HIT_REACTION_SEQUENCE, entityData.get(HIT_REACTION_SEQUENCE) + 1);
    }

    private void spawnImpactEnvelope(LivingEntity target, SourceHitReactionProfile reaction) {
        spawnImpactEnvelope(target,reaction,target.getBoundingBox().getCenter());
    }

    private void spawnImpactEnvelope(LivingEntity target, SourceHitReactionProfile reaction, Vec3 contactPoint) {
        spawnImpactEnvelope(target,reaction,contactPoint,findWeaponSlotBySourceId(reaction.sourceWeaponId()));
    }
    private void spawnImpactEnvelope(LivingEntity target, SourceHitReactionProfile reaction, Vec3 contactPoint,
                                     @Nullable WeaponSlot sourceSlot) {
        spawnImpactEnvelope(target,reaction,contactPoint,sourceSlot,null);
    }
    private void spawnImpactEnvelope(LivingEntity target,SourceHitReactionProfile reaction,Vec3 contactPoint,
            @Nullable WeaponSlot sourceSlot,@Nullable dev.capsulearena.combat.OrdinaryContactKey contactKey) {
        if (level().isClientSide) return;
        // 698080 reads current weapon+11C literally, including zero. The old
        // name projectileScaleRaw also carries this independent effect field.
        float sourceScale = sourceSlot == null ? 1.0f : sourceSlot.getSourceProfile().projectileScaleRaw();
        var definition = getUnitDefinition();
        var rush = definition != null ? definition.getServerRushProfile() : null;
        // 6BDFA0 -> 698080 reads native weapon+11C for each fresh contact.
        // Do not apply an unattributed alternate client's scale to other families.
        if (rush != null && rush.weaponId() == reaction.sourceWeaponId()
                && rush.clientPresentation() != null
                && rush.clientPresentation().isAttributedClientCarrier(rush.weaponId())
                && (reaction.claimStatus().startsWith("client-NTF-rush-damage-")
                    || reaction.claimStatus().startsWith("client-rush-terminal-")))
            sourceScale = rush.clientPresentation().effectScaleRaw();
        boolean meleeBasis = sourceSlot != null && sourceSlot.weaponType.isMelee()
                && sourceSlot.getSpecialAttackFamily() == SpecialAttackFamily.NONE;
        spawnCombatImpact(this, target, reaction, contactPoint, sourceScale, contactKey, meleeBasis);
    }

    private static void spawnCombatImpact(LivingEntity attacker, LivingEntity target,
            SourceHitReactionProfile reaction, Vec3 contactPoint, float scale,
            @Nullable dev.capsulearena.combat.OrdinaryContactKey contactKey, boolean meleeBasis) {
        var level = attacker.level();
        ArenaProjectileEntity impact = ModEntities.PROJECTILE.get().create(level);
        if (impact == null) return;
        impact.configureImpact(attacker, reaction, contactPoint, target.getId(), scale);
        if(contactKey!=null)impact.setOrdinaryContactKey(contactKey,target);
        if (meleeBasis) impact.publishFixedSourceMeleeImpactBasis();
        level.addFreshEntity(impact);
    }

    private boolean deployFunnelActor(WeaponSlot slot, int slotIndex, int currentTick) {
        if (level().isClientSide || slot == null) return false;
        int index = dev.capsulearena.combat.SourceFunnelDeployment.requestIndex(slot.ammoMax, slot.getAmmoCurrent());
        var key = new dev.capsulearena.combat.SourceFunnelDeployment.Key(getUnitId(), slotIndex, index);
        if (index < 0 || funnelRuntime.contains(key)) return false;
        float range = getSourceEffectiveWeaponRange(slot);
        LivingEntity target = resolveLivingEntity(pendingFunnelTargetId);
        pendingFunnelTargetId = -1;
        if (target == null || !target.isAlive()) return false;
        var snapshot = getSourceMuzzleSnapshot(slotIndex, 8);
        // 6A7800 missing node -> owner's scene position, never an invented ring/head.
        Vec3 start = snapshot != null
                ? position().add(snapshot.x(), snapshot.y(), snapshot.z()) : position();
        ArenaProjectileEntity actor = ModEntities.PROJECTILE.get().create(level());
        if (actor == null) return false;
        actor.configureMoving(this, slot, start, target.getBoundingBox().getCenter().subtract(start),
                target.getId(), range);
        actor.setSourceFunnelId(index);
        if (!level().addFreshEntity(actor)) return false;
        if (!funnelRuntime.recordActor(key, actor.getId())) { actor.discard(); return false; }
        actor.completeSourceFunnelInitializationSound();
        entityData.set(ACTIVE_FUNNEL_COUNT, funnelRuntime.size());
        playSourceWeaponSound(slot, "funnel_out");
        CapsuleArena.LOGGER.info(
                "[Arena funnel] deploy-one owner={} form={} slot={} index={} weapon={} ammoBefore={} node={} start={} target={} sampledNode={}",
                getId(), getUnitId(), slotIndex, index, slot.getSourceWeaponId(), slot.getAmmoCurrent(),
                dev.capsulearena.combat.SourceFunnelDeployment.node(getUnitId(), slotIndex, slot.getAmmoCurrent()),
                start, target.getId(), snapshot != null);
        return true;
    }

    private void deployRemoteMeleeActor(WeaponSlot slot, int currentTick) {
        if (level().isClientSide || slot == null) return;
        String actorNode = remoteMeleeRuntime.beginLaunch(slot, currentTick);
        float range = getSourceEffectiveWeaponRange(slot);
        LivingEntity target = resolveLockedTarget(range);
        if (target == null) target = acquireSpecialTarget(range);
        Vec3 forward = getLookAngle().lengthSqr() > 1.0E-8
                ? getLookAngle().normalize() : movementFacingFromYaw();
        Vec3 start = combatOrigin().add(
                new Vec3(forward.z, 0.35, -forward.x).scale(0.9));
        Vec3 direction = target != null
                ? target.getBoundingBox().getCenter().subtract(start) : forward;
        ArenaProjectileEntity actor = ModEntities.PROJECTILE.get().create(level());
        if (actor == null) return;
        actor.configureMoving(this, slot, start, direction,
                target != null ? target.getId() : -1, range);
        actor.setSourceFangId(Math.max(0,
                slot.getSourceProfile().actorNodes().indexOf(actorNode)));
        if (level().addFreshEntity(actor)) {
            remoteMeleeRuntime.recordActor(actor);
            entityData.set(ACTIVE_REMOTE_MELEE_COUNT,
                    remoteMeleeRuntime.getActiveActorCount(level()));
            entityData.set(LAST_REMOTE_MELEE_NODE, actorNode);
        }
        CapsuleArena.LOGGER.info(
                "[Arena remote-melee] launch owner={} weapon={} node='{}' target={}",
                getId(), slot.getSourceWeaponId(), actorNode,
                target != null ? target.getId() : -1);
    }

    private boolean applyCombatHit(LivingEntity target, float damage, Vec3 knockbackDir,
                                float knockbackSpeed, SourceHitReactionProfile reaction,
                                boolean spawnImpactEnvelope) {
        return applyCombatHit(target, damage, knockbackDir, knockbackSpeed, reaction,
                spawnImpactEnvelope, null);
    }

    private boolean applyCombatHit(LivingEntity target, float damage, Vec3 knockbackDir,
                                float knockbackSpeed, SourceHitReactionProfile reaction,
                                boolean spawnImpactEnvelope,
                                @Nullable SourceCombatItemRegistry.UseWeaponProfile itemWeapon) {
        return applyCombatHit(target,damage,knockbackDir,knockbackSpeed,reaction,spawnImpactEnvelope,itemWeapon,null);
    }
    private boolean applyCombatHit(LivingEntity target,float damage,Vec3 knockbackDir,float knockbackSpeed,
            SourceHitReactionProfile reaction,boolean spawnImpactEnvelope,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile itemWeapon,
            @Nullable dev.capsulearena.combat.OrdinaryContactKey ordinaryContact) {
        var slot=itemWeapon==null&&reaction!=null?findWeaponSlotBySourceId(reaction.sourceWeaponId()):null;
        return applyCombatHits(List.of(new CombatHit(target,damage,knockbackDir,knockbackSpeed,
                reaction,spawnImpactEnvelope,itemWeapon,null,sourceAttackFeedbackSnapshot(),
                itemWeapon==null?sourceNormalPacketSnapshot(target,slot):null,null,ordinaryContact)));
    }

    private record CombatHit(LivingEntity target, float damage, Vec3 knockbackDir,
                             float knockbackSpeed, SourceHitReactionProfile reaction,
                             boolean spawnImpactEnvelope,
                             @Nullable SourceCombatItemRegistry.UseWeaponProfile itemWeapon,
                             @Nullable WeaponSlot resolvedActorSlot,@Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,
                             @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket multiPacket,@Nullable Vec3 impactPosition,
                             @Nullable dev.capsulearena.combat.OrdinaryContactKey ordinaryContact) {
        CombatHit(LivingEntity target,float damage,Vec3 direction,float speed,SourceHitReactionProfile reaction,
                boolean impact,@Nullable SourceCombatItemRegistry.UseWeaponProfile item,@Nullable WeaponSlot actorSlot,
                @Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,@Nullable dev.capsulearena.combat.SourceIntegerDamagePacket packet,@Nullable Vec3 point){
            this(target,damage,direction,speed,reaction,impact,item,actorSlot,feedback,packet,point,null);
        }
        CombatHit(LivingEntity target,float damage,Vec3 direction,float speed,SourceHitReactionProfile reaction,
                  boolean impact,@Nullable SourceCombatItemRegistry.UseWeaponProfile item,@Nullable WeaponSlot actorSlot,
                  @Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,@Nullable dev.capsulearena.combat.SourceIntegerDamagePacket packet){
            this(target,damage,direction,speed,reaction,impact,item,actorSlot,feedback,packet,null);
        }
        CombatHit(LivingEntity target, float damage, Vec3 knockbackDir, float knockbackSpeed,
                  SourceHitReactionProfile reaction, boolean spawnImpactEnvelope,
                  @Nullable SourceCombatItemRegistry.UseWeaponProfile itemWeapon) {
            this(target, damage, knockbackDir, knockbackSpeed, reaction, spawnImpactEnvelope, itemWeapon, null,null,null,null);
        }
        CombatHit(LivingEntity target,float damage,Vec3 direction,float speed,SourceHitReactionProfile reaction,
                boolean impact,@Nullable SourceCombatItemRegistry.UseWeaponProfile item,@Nullable WeaponSlot actorSlot) {
            this(target,damage,direction,speed,reaction,impact,item,actorSlot,null,null,null);
        }
        CombatHit(LivingEntity target,float damage,Vec3 direction,float speed,SourceHitReactionProfile reaction,
                boolean impact,@Nullable SourceCombatItemRegistry.UseWeaponProfile item,@Nullable WeaponSlot actorSlot,
                @Nullable dev.capsulearena.combat.SourceAttackFeedback feedback) {this(target,damage,direction,speed,reaction,impact,item,actorSlot,feedback,null,null);}
    }
    private dev.capsulearena.combat.SourceAttackFeedback sourceAttackFeedbackSnapshot() {
        return new dev.capsulearena.combat.SourceAttackFeedback(getLastAttackRandomRaw(),getLastAttackAppliedScalar());
    }

    private WeaponSlot resolveCombatHitSlot(CombatHit hit) {
        if (hit.resolvedActorSlot() != null) return hit.resolvedActorSlot();
        return hit.itemWeapon() == null && hit.reaction() != null
                ? findWeaponSlotBySourceId(hit.reaction().sourceWeaponId()) : null;
    }

    private boolean resistsSourceMeleeReaction(WeaponSlot sourceSlot) {
        if (attackFSM.getCurrentState().getCategory() == AttackState.Category.GUARD) return false;
        long activeFeatures = getSourceAdmittedActiveFeatureMask();
        if ((activeFeatures & SourceAmmoConsumption.featureBit(29)) == 0) return false;
        // The ordinary combo producer clears 0C+48 in 409320. Its +4A
        // starts at zero and is set in 6B25DA by the attached Type-12 C5.
        // 685140..68520C bypasses the immediate reaction unless that byte
        // is set without the receiver's admitted Vaccine (Feature 14).
        return !dev.capsulearena.combat.SourceWeaponContactStatus.hurtOverride(sourceSlot.getSourceProfile().specialFeatureId())
                || (activeFeatures & SourceAmmoConsumption.featureBit(14)) != 0 || hasSourceVaccine();
    }

    private boolean admitsSourceMeleeReactionResistance(WeaponSlot sourceSlot) {
        UnitDefinition definition = getUnitDefinition();
        if (definition == null || attackFSM == null) return false;
        var weapon = definition.getCombatWeapon(attackFSM.getActiveSlot());
        if (weapon == null || weapon.getSourceWeaponId() != sourceSlot.getSourceWeaponId()) return false;
        // Object0C+1A receives the literal material byte, including values
        // that the ordinary hit-material enum does not classify.
        int hitTypeRaw = weapon.getSourceHitTypeRaw();
        return hitTypeRaw >= 0 && hitTypeRaw != 4;
    }

    private static boolean isOrdinarySpSlot(@Nullable WeaponSlot slot) {
        return slot != null && slot.getSpecialAttackFamily()==SpecialAttackFamily.NONE
                && slot.getDeliveryKind()!=WeaponDeliveryKind.FUNNEL
                && slot.getDeliveryKind()!=WeaponDeliveryKind.REMOTE_MELEE;
    }
    private dev.capsulearena.combat.OrdinaryShotKey ordinaryShot(WeaponSlot slot,java.util.UUID release,
            dev.capsulearena.combat.OrdinaryShotKey.Origin origin,int member) {
        if(!isOrdinarySpSlot(slot))return null;
        return new dev.capsulearena.combat.OrdinaryShotKey(getUUID(),release,Math.max(0,getCombatActionSequence()),
                slot.getSourceWeaponId(),member,origin);
    }
    private dev.capsulearena.combat.OrdinaryContactKey ordinaryContactOnly(LivingEntity target,WeaponSlot slot) {
        var shot=ordinaryShot(slot,java.util.UUID.randomUUID(),dev.capsulearena.combat.OrdinaryShotKey.Origin.CONTACT_ONLY,-1);
        return shot==null?null:new dev.capsulearena.combat.OrdinaryContactKey(shot,1,target.getUUID());
    }

    private static boolean isActorDamageSpSlot(@Nullable WeaponSlot slot) {
        // Current A2A handler 4C1E40, emitted by CFunnel 641CF0 and
        // CFang 489140. Never infer this packet family from weapon range.
        return slot != null && slot.getSpecialAttackFamily() == SpecialAttackFamily.NONE
                && (slot.getDeliveryKind() == WeaponDeliveryKind.FUNNEL
                || slot.getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE);
    }

    private boolean admitsOrdinaryDamagePacket() {
        // This is BattleServer4C5110's record, not original client's pose/attack FSM.
        int status=getSourceServerHurtStateRaw();
        return status==1||status==2||status==5;
    }

    /** One authoritative MC contact packet; all reports precede recipient HP. */
    private boolean applyCombatHits(List<CombatHit> hits) {
        return applyCombatHits(hits,true);
    }
    private boolean applyCombatHits(List<CombatHit> hits,boolean confirmationSound) {
        if (level().isClientSide || hits.isEmpty()) return false;
        hits = hits.stream().filter(hit -> isValidCombatTarget(hit.target())).toList();
        if (hits.isEmpty()) return false;
        int sum=0;boolean reported=false;
        boolean anyAdmitted=false;
        java.util.List<dev.capsulearena.combat.OrdinaryContactKey> observedOrdinaryContacts=
                dev.capsulearena.combat.SourceCombatEventObservation.watches(getUUID())?new java.util.ArrayList<>():null;
        for (var hit:hits) {
            var slot=resolveCombatHitSlot(hit);
            if (isOrdinarySpSlot(slot) || isActorDamageSpSlot(slot)) {
                if (isOrdinarySpSlot(slot) && !admitsOrdinaryDamagePacket()) continue;
                sum+=reportedSourceDamage(hit.damage(),hit.multiPacket());
                reported=true;
                if(observedOrdinaryContacts!=null&&isOrdinarySpSlot(slot)&&hit.ordinaryContact()!=null)
                    observedOrdinaryContacts.add(hit.ordinaryContact());
            }
        }
        if (reported) {
            int observedSpBefore=sourceSpSystem.getCurrentSp();
            // Freeze contributing identities before SP can synchronously swap
            // form/controllers. Diagnostics never resolve a new active slot
            // afterward or alter damage/SP admission.
            var observedContacts=observedOrdinaryContacts==null?java.util.List.<dev.capsulearena.combat.OrdinaryContactKey>of():java.util.List.copyOf(observedOrdinaryContacts);
            for(var contact:observedContacts)
                    observeCombatEvent("server-ordinary-contact-before-sp",contact,java.util.Map.of(
                            "spBefore",observedSpBefore,"reportedDamageRaw",sum,"batchContacts",hits.size()));
            int gain=sourceSpSystem.gainFromReportedDamage(sum);
            entityData.set(SP_REPORTED_DAMAGE_RAW,sum);entityData.set(SP_REPORTED_GAIN_RAW,gain);
            entityData.set(SP_REPORTED_PACKET_SEQUENCE,getSourceSpReportedPacketSequence()+1);
            syncSourceSp();
            for(var contact:observedContacts)
                    observeCombatEvent("server-ordinary-contact-after-sp",contact,java.util.Map.of(
                            "spBefore",observedSpBefore,"spAfter",sourceSpSystem.getCurrentSp(),"reportedDamageRaw",sum,"batchContacts",hits.size()));
        }
        for (var hit:hits) {
            var slot=resolveCombatHitSlot(hit);
            // Local 698080/6958E0 contact presentation is independent of the
            // later BattleServer4C5110 sender-state gate. A pending ordinary
            // projectile can collide while its creator is casting a special.
            boolean senderAdmitted = !isOrdinarySpSlot(slot) || admitsOrdinaryDamagePacket();
            anyAdmitted |= applyCombatHitNow(hit.target(),hit.damage(),hit.knockbackDir(),
                    hit.knockbackSpeed(),hit.reaction(),hit.spawnImpactEnvelope(),hit.itemWeapon(),hit.resolvedActorSlot(),confirmationSound,hit.feedback(),hit.multiPacket(),senderAdmitted,hit.impactPosition(),false,hit.ordinaryContact());
        }
        return anyAdmitted;
    }

    private static int reportedSourceDamage(float damage,
            @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket packet) {
        return packet!=null?packet.reportedRaw():Math.max(0,Math.round(damage/ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC));
    }

    private boolean applyCombatHitNow(LivingEntity target, float damage, Vec3 knockbackDir,
                                  float knockbackSpeed, SourceHitReactionProfile reaction,
                                  boolean spawnImpactEnvelope,
                                  @Nullable SourceCombatItemRegistry.UseWeaponProfile itemWeapon,
                                  @Nullable WeaponSlot resolvedActorSlot,boolean confirmationSound,
                                  @Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,
                                  @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket multiPacket,
                                  boolean senderAdmitted,@Nullable Vec3 impactPosition) {
        return applyCombatHitNow(target,damage,knockbackDir,knockbackSpeed,reaction,spawnImpactEnvelope,
                itemWeapon,resolvedActorSlot,confirmationSound,feedback,multiPacket,senderAdmitted,impactPosition,false);
    }

    private boolean applyCombatHitNow(LivingEntity target,float damage,Vec3 knockbackDir,float knockbackSpeed,
            SourceHitReactionProfile reaction,boolean spawnImpactEnvelope,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile itemWeapon,@Nullable WeaponSlot resolvedActorSlot,
            boolean confirmationSound,@Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,
            @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket multiPacket,
            boolean senderAdmitted,@Nullable Vec3 impactPosition,boolean cinematicFinal) {
        return applyCombatHitNow(target,damage,knockbackDir,knockbackSpeed,reaction,spawnImpactEnvelope,itemWeapon,
                resolvedActorSlot,confirmationSound,feedback,multiPacket,senderAdmitted,impactPosition,cinematicFinal,null);
    }
    private boolean applyCombatHitNow(LivingEntity target,float damage,Vec3 knockbackDir,float knockbackSpeed,
            SourceHitReactionProfile reaction,boolean spawnImpactEnvelope,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile itemWeapon,@Nullable WeaponSlot resolvedActorSlot,
            boolean confirmationSound,@Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,
            @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket multiPacket,
            boolean senderAdmitted,@Nullable Vec3 impactPosition,boolean cinematicFinal,
            @Nullable dev.capsulearena.combat.OrdinaryContactKey suppliedOrdinaryContact) {
        if (!isValidCombatTarget(target)) return false;
        long aiLife=getSourceRespawnSequence(),aiAction=getCombatActionSequence();
        int aiCombo=attackFSM==null?-1:attackFSM.getComboTracker().getCurrentCombo();
        boolean aiSwing=attackFSM!=null&&attackFSM.getCurrentState()==AttackState.MELEE_ATTACK;
        float targetHealthBefore = target.getHealth();
        boolean damageAdmitted = senderAdmitted;
        boolean observeRejectedContact = clientCombatTestsEnabled()
                && dev.capsulearena.test.ArenaContactAudioClientTest.REJECTED_SCENARIO.equals(
                System.getProperty(dev.capsulearena.test.ArenaScenarioTests.SCENARIOS_PROP,""));
        int observedReactionBefore=observeRejectedContact&&target instanceof UnitEntity g?g.getHitReactionSequence():-1;
        int observedStunBefore=observeRejectedContact&&target instanceof UnitEntity g?g.getSourceMeleeStunAccumulatedRaw():-1;
        long observedConfirmBefore=observeRejectedContact?sourceHitConfirmationSoundSequence:-1;
        long observedWordBefore=observeRejectedContact?sourceHitWordSequence:-1;
        boolean observedSpecialState=observeRejectedContact&&attackFSM!=null&&AttackFSM.isSpecialState(attackFSM.getCurrentState());
        float packetShieldBefore=multiPacket!=null&&target instanceof UnitEntity g&&g.getAttackFSM()!=null?g.getAttackFSM().getGuardSystem().getGuardHp():0;
        SourceHitReactionProfile targetReaction = reaction;
        // Item and unit weapon ids belong to separate packet namespaces. An
        // equal numeric id must not import unit SP, material or shield policy.
        WeaponSlot sourceSlot = resolvedActorSlot != null ? resolvedActorSlot : itemWeapon == null && reaction != null
                ? findWeaponSlotBySourceId(reaction.sourceWeaponId()) : null;
        var ordinaryContact=suppliedOrdinaryContact;
        if(ordinaryContact==null&&itemWeapon==null&&isOrdinarySpSlot(sourceSlot))ordinaryContact=ordinaryContactOnly(target,sourceSlot);
        if(ordinaryContact!=null&&(itemWeapon!=null||!ordinaryContact.callerUuid().equals(getUUID())
                ||!ordinaryContact.targetUuid().equals(target.getUUID())||reaction==null||ordinaryContact.weaponId()!=reaction.sourceWeaponId()))
            throw new IllegalArgumentException("ordinary contact provenance differs from its producer");
        long reactionRequestBefore=target instanceof UnitEntity g&&g.movementFSM!=null?g.movementFSM.getReactionRequestVersion():-1;
        // Sample the local unit status before this contact can enter knockdown.
        // Native 6702C0 is a contact-target gate, not the later server HP verdict.
        var contactWordStatus = target instanceof UnitEntity victim ? victim.getCurrentSourceUnitStatus() : null;
        int contactWordCinematicOwner = target instanceof UnitEntity victim ? victim.getSourceSpecialHurtOwnerId() : -1;
        boolean contactGuard = !cinematicFinal&&sourceContactShieldFlag(target, sourceSlot, multiPacket);
        if (senderAdmitted && target instanceof UnitEntity targetMachine && targetMachine.getAttackFSM() != null) {
            float shieldBefore=targetMachine.getAttackFSM().getGuardSystem().getGuardHp();
            WeaponType sourceWeaponType = sourceSlot != null
                    ? sourceSlot.weaponType
                    : itemWeapon != null
                    ? WeaponType.fromId(itemWeapon.rangeTypeRaw()) : WeaponType.RANGE;
            int beamPierceRateRaw = sourceSlot != null
                    && sourceSlot.getSourceProfile().pierce() != 0
                    ? sourceSlot.getSourceProfile().pierceRate()
                    : itemWeapon != null && itemWeapon.pierce() != 0
                    ? itemWeapon.pierceRate() : 0;
            float resistanceMultiplier = multiPacket!=null?1f:sourceSlot!=null
                    &&sourceSlot.getSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_MAP_WEAPON
                    &&dev.capsulearena.combat.SourceMapWeaponTiming.find(getUnitId(),sourceSlot)!=null?1f:HitMaterialResistanceRuntime.resolveMultiplier(
                    targetMachine.getSourceUnitSkillResistance(),
                    reaction != null ? reaction.hitType() : WeaponHitType.UNKNOWN,
                    sourceWeaponType, beamPierceRateRaw);
            float resolvedDamage = damage * resistanceMultiplier;
            dev.capsulearena.combat.SourceMeleeStunAccumulator.Resolution commonStun = null;
            // The weapon bank can change while an authenticated delivery is still in flight.
            boolean commonDamageRoute = ordinaryContact != null || itemWeapon != null
                    || isOrdinarySpSlot(sourceSlot) || isActorDamageSpSlot(sourceSlot);
            boolean mapDamageRoute = sourceSlot != null
                    && sourceSlot.getSpecialAttackFamily() == SpecialAttackFamily.SPECIAL_MAP_WEAPON;
            // Ordinary and map4CE2F0/4A0300 callers require victim raw1 at47C240.
            // Reject before shield/HP/counter mutation, independently of the
            // already-observed local collision's sound/word/impact producer.
            boolean commonTargetAdmitted = !(commonDamageRoute || mapDamageRoute)
                    || targetMachine.getSourceServerHurtStateRaw() == 1;
            if (reaction != null) {
                int resolvedStun = targetMachine.resolveSourceTargetStun(
                        reaction.stunAppliedRaw());
                // BattleServer 47C240 is the shared target-side consumer for
                // ordinary unit, actor and equipped-item contacts. The client
                // producer family does not limit accumulation to melee.
                if (commonDamageRoute) {
                    commonStun = dev.capsulearena.combat.SourceMeleeStunAccumulator.apply(
                            targetMachine.getSourceMeleeStunAccumulatedRaw(), resolvedStun);
                    targetReaction = reaction.withResolvedTargetState(
                            commonStun.appliedRaw(),
                            commonStun.knockdown()
                                    ? SourceUnitHurtState.KNOCKDOWN
                                    : SourceUnitHurtState.NORMAL,
                            "server-common-victim-stun-0x0047C240");
                    if(sourceSlot!=null&&(reaction.commandSource()==SourceHitReactionProfile.CommandSource.TARGET_AWARE_RAY
                            ||reaction.commandSource()==SourceHitReactionProfile.CommandSource.RAY_WITHOUT_TARGET
                            ||reaction.commandSource()==SourceHitReactionProfile.CommandSource.MOVING_PROJECTILE))
                        targetReaction=targetReaction.withCommandHurtType(
                            dev.capsulearena.combat.SourceWeaponContactStatus.commandHurtType(sourceSlot,
                                    reaction.commandSource(),
                                    targetMachine.activeSourceCombatItemStatuses().stream().anyMatch(
                                            p->dev.capsulearena.combat.SourceWeaponContactStatus.hurtOverride(p.itemId()))));
                } else {
                    targetReaction = reaction.withResolvedStun(
                            resolvedStun,
                            "client-target-stun-modifier-0x0068D3B0");
                }
            }
            Vec3 attackerFacing = this.calculateViewVector(0.0f, this.getYRot());
            Vec3 targetFacing = targetMachine.calculateViewVector(
                    0.0f, targetMachine.getYRot());
            int sourceDirectionClass = dev.capsulearena.combat.SourceShieldHitResolver.classify(
                    sourceShieldVector(targetFacing), sourceShieldVector(attackerFacing),
                    sourceShieldVector(targetMachine.position()), sourceShieldVector(this.position()));
            if(multiPacket instanceof dev.capsulearena.combat.SourceActorDamagePacket.Delivery actor)sourceDirectionClass=actor.directionClass();
            sourceDirectionClass = SourceFunnelLinkedTargetRuntime.resolveDirectionClass(
                    sourceDirectionClass, targetMachine.isSourceFunnelLinkedTarget());
            SourceCustomMovementSkillRegistry.ResolvedLoadout attackerLoadout =
                    sourceCustomMovementLoadout;
            SourceCustomMovementSkillRegistry.ResolvedLoadout targetLoadout =
                    targetMachine.sourceCustomMovementLoadout;
            boolean shieldRoutingInputsResolved =
                    attackerLoadout.shieldRoutingInputsResolved()
                    && targetLoadout.shieldRoutingInputsResolved();
            SourceShieldDamageRouter.Context shieldRoutingContext =
                    sourceSlot != null || itemWeapon != null
                    ? new SourceShieldDamageRouter.Context(
                    sourceWeaponType.id,
                    targetReaction != null
                            ? targetReaction.hitType()
                            : sourceSlot != null ? sourceSlot.hitType
                            : WeaponHitType.fromSourceRaw(itemWeapon.hitTypeRaw()),
                    sourceSlot != null
                            ? sourceSlot.getSourceProfile().pierce()
                            : itemWeapon.pierce(),
                    sourceSlot != null
                            ? sourceSlot.getSourceProfile().pierceRate()
                            : itemWeapon.pierceRate(),
                    shieldRoutingInputsResolved,
                    attackerLoadout.attackerShieldRateModifierRaw(),
                    targetLoadout.targetRangeType2BonusRaw(),
                    targetLoadout.targetRangeType3BonusRaw(),
                    attackerLoadout.attackerType3BypassFlag())
                    : SourceShieldDamageRouter.Context.UNRESOLVED;
            // Object0C+18 controls the per-hit MOVE request. Server status+44
            // is a different field; ordinary state1 must never fabricate Hurt.
            int commandHurtRaw=targetReaction==null?-1:targetReaction.commandHurtTypeRaw();
            if (commandHurtRaw > 0 && commonDamageRoute && sourceSlot != null
                    && targetReaction.commandSource() == SourceHitReactionProfile.CommandSource.IMMEDIATE_COMBO
                    && sourceSlot.getSourceProfile().rangeTypeRaw() == 1
                    && admitsSourceMeleeReactionResistance(sourceSlot)
                    && targetMachine.resistsSourceMeleeReaction(sourceSlot)) {
                // 0C clears MOVE+1C4 on this branch. The admitted packet and
                // the later server knockdown remain independent.
                commandHurtRaw = 0;
            }
            SourceUnitHurtState immediateReaction=commonDamageRoute
                    ? commandHurtRaw<0?SourceUnitHurtState.UNKNOWN
                    :commandHurtRaw==0?SourceUnitHurtState.NO_REACTION:SourceUnitHurtState.NORMAL
                    :targetReaction==null?SourceUnitHurtState.UNKNOWN:targetReaction.unitHurtState();
            var hitResolution = !commonTargetAdmitted
                    ? new AttackFSM.HitResolution(false,false,false,0)
                    :cinematicFinal?targetMachine.getAttackFSM().applyCinematicFinalHealthDamage(resolvedDamage)
                    : targetMachine.getAttackFSM().handleHit(
                    resolvedDamage, knockbackDir, knockbackSpeed,
                    targetReaction != null ? targetReaction.hitType() : WeaponHitType.UNKNOWN,
                    sourceDirectionClass,
                    immediateReaction,shieldRoutingContext,multiPacket,commandHurtRaw);
            damageAdmitted = hitResolution.admitted();
            if (damageAdmitted && hitResolution.survived()) {
                if(commonStun!=null){
                    targetMachine.restoreSourceMeleeStunAccumulator(commonStun.nextRaw());
                    if(commonStun.knockdown()){
                        targetMachine.writeSourceServerHurtState(SourceUnitHurtState.KNOCKDOWN,
                                dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE,sourceServerHurtClock.getAsInt());
                        // The state2 reply requests KO separately, retaining
                        // the command's direction/speed/raw byte (6D84B0).
                        targetMachine.getAttackFSM().applySourceNoDamageKnockdown(knockbackDir);
                    }
                }
                targetMachine.recordSourceHitReaction(targetReaction);
                if(ordinaryContact!=null&&targetMachine.movementFSM.getReactionRequestVersion()!=reactionRequestBefore){
                    targetMachine.pendingOrdinaryReactionContact=ordinaryContact;
                    targetMachine.pendingOrdinaryReactionVersion=targetMachine.movementFSM.getReactionRequestVersion();
                    if(dev.capsulearena.combat.SourceCombatEventObservation.watches(targetMachine.getUUID()))
                        targetMachine.observeCombatEvent("server-reaction-request",ordinaryContact,java.util.Map.of(
                                "requestOwnerId",getId(),"requestOwnerTick",tickCount,"requestOwnerSourceStep",sourceWorldMovementTick?observedSourceStep:0));
                }
                // A pending request is not an action. Keep immediate contact/
                // damage feedback separate; MOVE will publish actual entry.
                targetMachine.getAttackFSM().publishCommittedState();
                targetMachine.setAttackState(mapAttackFsmStateToLegacy(
                        targetMachine.getAttackFSM().getCurrentState()));
                targetMachine.syncAttackFsmSnapshot();
            } else if (damageAdmitted && targetReaction != null) {
                // A lethal packet runs no reaction (death replaces the hurt request), but its
                // weapon still landed: keep the last-hit weapon telemetry current.
                targetMachine.entityData.set(LAST_HIT_WEAPON_ID, targetReaction.sourceWeaponId());
            }
            if(dev.capsulearena.combat.SourceHitWord.shieldCrashTransition(shieldBefore,
                    targetMachine.getAttackFSM().getGuardSystem().getGuardHp(),
                    targetMachine.getAttackFSM().getGuardSystem().hasShieldPool()))
                targetMachine.onSourceShieldCrash();
        } else if (senderAdmitted) {
            // Each accepted original packet is independent, including bursts and
            // multi-actor attacks against non-original mobs. Keep their armor and
            // explicit immunity rules, but not vanilla's prior-hit subtraction.
            if (damage > 0.0f) target.invulnerableTime = 0;
            damageAdmitted = target.hurt(level().damageSources().mobAttack(this), damage);
            if(damageAdmitted)target.knockback(knockbackSpeed, -knockbackDir.x, -knockbackDir.z);
        }
        // Receiver admission is the receipt. A geometric overlap or requested
        // attack cannot manufacture contact for knife/gun follow-ups.
        if (damageAdmitted && target instanceof UnitEntity victim
                && victim.practiceBotController!=null && victim.practiceBotController.usesScriptAi()) {
            victim.currentAiCombatReceipts().damagePacket(reportedSourceDamage(damage,multiPacket));
        }
        if(damageAdmitted&&sourceSlot!=null&&itemWeapon==null){
            observeAiHealthLoss(target, sourceSlot, targetHealthBefore);
            boolean melee=ordinaryContact!=null&&ordinaryContact.shot().origin()==dev.capsulearena.combat.OrdinaryShotKey.Origin.MELEE;
            if(melee&&aiSwing&&damage>0&&aiLife==getSourceRespawnSequence()
                    &&ordinaryContact.shot().actionSequence()==aiAction)
                currentAiCombatReceipts().contact(new dev.combatcontent.runtime.AiCombatReceipts.Contact(
                        target.getId(),target.getUUID(),aiAction,aiCombo,sourceAiClockMillis()));
            if(target instanceof UnitEntity victim)
                victim.currentAiCombatReceipts().incoming(new dev.combatcontent.runtime.AiCombatReceipts.Incoming(
                        getId(),getUUID(),new dev.combatcontent.runtime.DefensiveAiTactics.Vector(
                        (float)getX(),(float)getY(),(float)getZ()),melee,sourceSlot.getHitType().getSourceRaw(),
                        sourceSlot.getHitType()!=WeaponHitType.UNKNOWN,sourceAiClockMillis()));
        }
        // Persona HUD only: tell this unit's pilot which unit its hit destroyed. Combat reads nothing from it.
        if(targetHealthBefore>0 && target instanceof UnitEntity destroyed && !destroyed.isAlive()
                && getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer pilot)
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(pilot,
                    new dev.capsulearena.network.UnitKillNoticePayload(getId(), destroyed.getId()));
        if(targetHealthBefore>0 && target instanceof UnitEntity victim && !victim.isAlive()
                && victim.sourceDeathMatchController!=null) {
            victim.sourceDeathMatchController.onSourceContactDestroyed(victim, this);
        }
        // UseTarget0 is an independent owner attempt, not a victim debuff.
        // A later CMissile terminal attempt must not refresh this active ID.
        if (damageAdmitted && itemWeapon == null && sourceSlot != null) {
            applySourceProjectileOwnerStealthStatus(sourceSlot.getSourceWeaponId(),
                    sourceSlot.getSourceProfile().specialFeatureId());
        }
        // Normal contact receipt 004CF5C0 excludes the equipment-item weapon
        // namespace, then creates/applies/disposes a CItem on the struck unit.
        // This must not apply enemy debuffs to the shooter or refresh an active
        // non-Feature18 record. Profile metadata retains unsupported consumers.
        if (damageAdmitted && itemWeapon == null && sourceSlot != null && target instanceof UnitEntity victim && victim.isAlive()) {
            int status = dev.capsulearena.combat.SourceWeaponContactStatus.admittedVictimStatus(sourceSlot);
            if (status != 0) {
                var profile = SourceCombatItemRegistry.getStatusProfile(status);
                if (victim.addSourceCombatItemStatus(profile, this, sourceSlot.getSourceWeaponId())) {
                    victim.sendContactStatusEffects(status);
                    victim.applySourceMovementAndBoostStats(victim.getUnitDefinition());
                    if (dev.capsulearena.combat.SourceWeaponContactStatus.boostZero(status)) {
                        victim.boostSystem.setBoostGauge(0);
                        victim.setBoostGauge(0);
                    }
                }
            }
        }
        boolean standardMap = sourceSlot != null
                && sourceSlot.getSpecialAttackFamily() == SpecialAttackFamily.SPECIAL_MAP_WEAPON
                && dev.capsulearena.combat.SourceMapWeaponTiming.find(getUnitId(), sourceSlot) != null;
        boolean cinematicSpecial=sourceSlot!=null && (sourceSlot.getSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_MELEE
                || sourceSlot.getSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_RANGED);
        if (damageAdmitted && (standardMap || cinematicSpecial || isOrdinarySpSlot(sourceSlot)
                || isActorDamageSpSlot(sourceSlot) || itemWeapon != null)) {
            // A4F, A2A, A0E and the normal-actor item route 4BFC30 -> 4A0300
            // use common47C240's struck pilot. This is not an ordinary caster
            // reward: item origins never enter the reported1100/1000 loop.
            if (target instanceof UnitEntity victim) {
                int raw = Math.max(0, Math.round((targetHealthBefore-target.getHealth())
                        / ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC));
                var def = victim.getUnitDefinition();
                boolean feature8 = victim.isSourceUnitSkillActive(70011);
                int before=victim.sourceSpSystem.getCurrentSp();
                victim.sourceSpSystem.gainFromReceivedDamage(raw, victim.isAlive(), feature8);
                victim.entityData.set(SP_RECEIVED_DAMAGE_RAW,raw);
                victim.entityData.set(SP_RECEIVED_BASE_RAW,raw<=0?0:victim.isAlive()
                        ?victim.sourceSpSystem.getLastBaseGainRaw():SourceSpSystem.MAP_LETHAL_VICTIM_SP);
                victim.entityData.set(SP_RECEIVED_GAIN_RAW,victim.sourceSpSystem.getCurrentSp()-before);
                victim.syncSourceSp();
            }
        } else if(damageAdmitted) {
            // Other special and unresolved projectile packet policies remain separately
            // open. They must not borrow ordinary4C554B merely by weapon range.
            awardSourceSpForActualHealthDamage(targetHealthBefore, target.getHealth());
        }
        if(damageAdmitted && !(multiPacket instanceof dev.capsulearena.combat.SourceRangedMultiPacket.Delivery))awardTargetMode3SpForAcceptedAttackUnit(target, sourceSlot);
        else if(clientCombatTestsEnabled()&&multiPacket instanceof dev.capsulearena.combat.SourceRangedMultiPacket.Delivery ranged)dev.capsulearena.test.ArenaRangedMultiClientTest.observeReceiverPacket(
                getId(),target.getId(),ranged,targetHealthBefore,target.getHealth(),packetShieldBefore,
                target instanceof UnitEntity g&&g.getAttackFSM()!=null?g.getAttackFSM().getGuardSystem().getGuardHp():0,
                sourceSlot!=null?sourceSlot.getSourceProfile().rangeTypeRaw():0);
        if (spawnImpactEnvelope && targetReaction != null
                && targetReaction.sourceWeaponId() > 0 && !targetReaction.impactEffectPath().isBlank()) {
            spawnImpactEnvelope(target, targetReaction, impactPosition==null?target.getBoundingBox().getCenter():impactPosition,sourceSlot,ordinaryContact);
        }
        if(clientCombatTestsEnabled()&&multiPacket instanceof dev.capsulearena.combat.SourceNormalDamagePacket.Delivery normal &&sourceSlot!=null)
            dev.capsulearena.test.ArenaContactAudioClientTest.observeIntegerPacket(this,target,sourceSlot,normal,targetHealthBefore,target.getHealth(),packetShieldBefore,
                    target instanceof UnitEntity g&&g.getAttackFSM()!=null?g.getAttackFSM().getGuardSystem().getGuardHp():0);
        if(clientCombatTestsEnabled()&&multiPacket instanceof dev.capsulearena.combat.SourceActorDamagePacket.Delivery actor)
            dev.capsulearena.test.ArenaActorPacketClientTrace.received(this,target,actor,targetHealthBefore,target.getHealth(),packetShieldBefore,
                    target instanceof UnitEntity g&&g.getAttackFSM()!=null?g.getAttackFSM().getGuardSystem().getGuardHp():0);
        // Original CFunnel/CFang attack FSM+B2C remains the creator even after
        // OBJ_MSG5E changes server HP/SP ownership. Local sound and words must
        // not silently move to the thief's pilot. Each actor also retains its
        // own BB8 sound handle, not the creator's primary attack handle.
        UnitEntity presentationOwner=this;
        java.util.UUID soundCaller=getUUID();
        dev.capsulearena.combat.ContactIdentity contactKey=ordinaryContact;
        if(multiPacket instanceof dev.capsulearena.combat.SourceActorDamagePacket.Delivery actor) {
            var creator=level().getEntity(actor.originalCreatorId());
            if(!(creator instanceof UnitEntity original))return damageAdmitted;
            presentationOwner=original;
            var caller=level().getEntity(actor.actorId());
            if(caller instanceof ArenaProjectileEntity projectile)soundCaller=projectile.getUUID();
            contactKey=actor.contactKey();if(contactKey!=null)soundCaller=contactKey.callerUuid();
        }
        boolean confirmationBeforeWord=confirmationSound
                &&(isOrdinarySpSlot(sourceSlot)||isActorDamageSpSlot(sourceSlot));
        if(confirmationBeforeWord)presentationOwner.publishSourceHitConfirmationSound(target, sourceSlot, itemWeapon,soundCaller,contactKey);
        // 698080 and CFunnel6958E0/CFang696670 all call C4B500 before hit words.
        // Keep that producer order; the native .5 argument is pan, not delay.
        if (contactWordStatus == null || dev.capsulearena.combat.SourceHitWord.ordinaryContactWordAllowed(
                contactWordStatus, contactWordCinematicOwner == presentationOwner.getId())) {
            presentationOwner.publishOrdinarySourceHitWord(target,sourceSlot,itemWeapon,feedback,multiPacket,contactKey,contactGuard);
        }
        // Item/special direct producers retain their separate attribution.
        if(confirmationSound&&!confirmationBeforeWord)presentationOwner.publishSourceHitConfirmationSound(target, sourceSlot, itemWeapon,soundCaller,contactKey);
        if(observeRejectedContact)dev.capsulearena.test.ArenaContactAudioClientTest.observeAdmission(this,target,sourceSlot,
                senderAdmitted,damageAdmitted,observedSpecialState,targetHealthBefore,observedReactionBefore,observedStunBefore,
                observedConfirmBefore,observedWordBefore);
        if(ordinaryContact!=null&&dev.capsulearena.combat.SourceCombatEventObservation.watches(getUUID()))
            observeCombatEvent("server-contact-result",ordinaryContact,java.util.Map.of(
                    "targetId",target.getId(),"targetHpBefore",targetHealthBefore,"targetHpAfter",target.getHealth(),
                    "damageAdmitted",damageAdmitted,"targetRequestVersion",target instanceof UnitEntity g&&g.movementFSM!=null?g.movementFSM.getReactionRequestVersion():-1));
        return damageAdmitted;
    }

    private long sourceHitConfirmationSoundSequence;
    public long getSourceHitConfirmationSoundSequence() { return sourceHitConfirmationSoundSequence; }
    private long sourceHitWordSequence;
    private boolean lastSourceHitWordGuard;
    /** Server producer telemetry, not client delivery or framebuffer acceptance. */
    public long getSourceHitWordSequence() { return sourceHitWordSequence; }
    public boolean wasLastSourceHitWordGuard() { return lastSourceHitWordGuard; }

    private boolean sourceContactShieldFlag(LivingEntity target, @Nullable WeaponSlot slot,
            @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket packet) {
        if (packet != null) return packet.guard();
        if (slot == null || !(target instanceof UnitEntity victim) || victim.getAttackFSM() == null) return false;
        var guard = victim.getAttackFSM().getGuardSystem();
        int direction = SourceFunnelLinkedTargetRuntime.resolveDirectionClass(
                sourceAttackDirectionClass(victim), victim.isSourceFunnelLinkedTarget());
        return guard.acceptsSourceShieldHit(victim.getAttackFSM().getActiveSlot(), direction, slot.getHitType());
    }

    /** 6958E0/696BF0/698080: nonempty Weapon+120, local creator type9,
     * real target type7/20, then immediate C4B500(previousHandle,2,.5,0).
     * This MC authoritative contact adapter does not claim native prediction
     * latency; non-original living mobs are explicitly the world-combat extension.
     * Item namespaces and special direct producers need their own attribution. */
    private void publishSourceHitConfirmationSound(LivingEntity target, @Nullable WeaponSlot slot,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile item) {
        publishSourceHitConfirmationSound(target,slot,item,getUUID());
    }
    private void publishSourceHitConfirmationSound(LivingEntity target, @Nullable WeaponSlot slot,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile item,java.util.UUID callerUuid) {
        publishSourceHitConfirmationSound(target,slot,item,callerUuid,null);
    }
    private void publishSourceHitConfirmationSound(LivingEntity target,@Nullable WeaponSlot slot,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile item,java.util.UUID callerUuid,
            @Nullable dev.capsulearena.combat.ContactIdentity contactKey) {
        if (level().isClientSide || item != null || slot == null
                || slot.getSpecialAttackFamily() != SpecialAttackFamily.NONE
                || !(getRiderPlayer() instanceof net.minecraft.server.level.ServerPlayer pilot)) return;
        String sourcePath = slot.getSourceProfile().soundPath();
        if (sourcePath == null || sourcePath.isBlank()
                || !ModSounds.SOURCE_SOUNDS.containsKey(ObsEventProcessor.soundEventIdFromPath(sourcePath))) return;
        var payload = new dev.capsulearena.network.HitConfirmationSoundPayload(getId(), getUUID(), target.getId(),
                slot.getSourceWeaponId(), ++sourceHitConfirmationSoundSequence,
                level().getGameTime(), System.nanoTime(), sourcePath, !(target instanceof UnitEntity),callerUuid,contactKey);
        if(clientCombatTestsEnabled())dev.capsulearena.test.ArenaActorPacketClientTrace.serverConfirmation(payload);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(pilot,payload);
    }

    /** 0x6524E0 MSG2 uses the retained weapon's +0x120 cue for the local pilot.
     * Terrain has no victim, including when a scripted missile hits a wall. */
    void publishSourceProjectileTerrainSound(int weaponId, java.util.UUID projectileUuid) {
        WeaponSlot slot = findWeaponSlotBySourceId(weaponId);
        if (slot == null || slot.getSpecialAttackFamily() != SpecialAttackFamily.NONE
                || !(getRiderPlayer() instanceof net.minecraft.server.level.ServerPlayer pilot)) return;
        String path = slot.getSourceProfile().soundPath();
        if (path.isBlank() || !ModSounds.SOURCE_SOUNDS.containsKey(ObsEventProcessor.soundEventIdFromPath(path))) return;
        var sound = new dev.capsulearena.network.HitConfirmationSoundPayload(getId(), getUUID(),
                dev.capsulearena.network.HitConfirmationSoundPayload.TERRAIN_TARGET, weaponId,
                ++sourceHitConfirmationSoundSequence, level().getGameTime(), System.nanoTime(),
                path, false, projectileUuid);
        if (clientCombatTestsEnabled()) dev.capsulearena.test.ArenaActorPacketClientTrace.serverConfirmation(sound);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(pilot, sound);
    }

    private static boolean isImmediateMeleeContact(SourceHitReactionProfile reaction,
                                                    @Nullable WeaponSlot sourceSlot) {
        if (reaction.claimStatus() != null
                && reaction.claimStatus().startsWith("client-immediate-combo")) return true;
        return sourceSlot != null && (sourceSlot.getDeliveryKind() == WeaponDeliveryKind.MELEE
                || sourceSlot.getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE);
    }


    /** Source client 0x006832F0 case 0x20: latch active-form crash flag, trigger 0x0067BC70/0x0067BE90 client VFX+hide, and emit Crash word.
     * Exhaustive binary audit of 0x0067BC70/0x0067BE90 and 0801.mod confirmed no sound system call occurs here. */
    private void onSourceShieldCrash() {
        if (!level().isClientSide && isAlive()) {
            boolean alreadyCrashed = isSourceAlternateCombatMode()
                    ? sourceAlternateShieldCrashed : sourcePrimaryShieldCrashed;
            if (!alreadyCrashed) {
                if (isSourceAlternateCombatMode()) {
                    sourceAlternateShieldCrashed = true;
                } else {
                    sourcePrimaryShieldCrashed = true;
                }
                sourceShieldCrashSequence = (sourceShieldCrashSequence + 1) & SHIELD_CRASH_SEQ_MASK;
                syncAttackRuntimeFlags();
            }
        }
        publishSourceShieldCrashWord();
    }

    /** Native0x20 shield-part crash word; not the ordinary attacker guard word. */
    private void publishSourceShieldCrashWord(){
        if(level().isClientSide||attackFSM==null)return;
        var slot=attackFSM.getWeaponSlot(getWeaponSlot());int power=slot==null?0:ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(0));
        // 688876/688936: own position, target=NULL, mode0, param7=1,
        // multiplier1, scale0. Crash bypasses690A00's local-owner-only gate.
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntity(this,
                new dev.capsulearena.network.HitWordPayload(getId(),getId(),110008,power,getSourceCombatOrigin(),0,isSourceCameraScoped()));
    }

    /** Direct standard-map and Rush source status1 callers, not the shield Crash message. */
    private void publishSourceStatusOneHitWord(LivingEntity target,WeaponSlot slot) {
        if(level().isClientSide||!(getRiderPlayer() instanceof net.minecraft.server.level.ServerPlayer player))return;
        if(target instanceof UnitEntity victim&&!dev.capsulearena.combat.SourceHitWord.statusOneDirectWordAllowed(victim.getCurrentSourceUnitStatus().getSourceRaw()))return;
        // Literal call: mode0, guard/healing/Crash=false, multiplier1, scale0.
        // The living-mob extension is the same explicit MC world adapter used
        // for ordinary contacts, not a claim of native NPC type-0x12 parity.
        int word=dev.capsulearena.combat.SourceHitWord.select(0,false,false,false,getLastAttackAppliedScalar(),1f);
        Vec3 point=target instanceof UnitEntity victim?victim.getSourceCombatOrigin():target.getBoundingBox().getCenter();
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new dev.capsulearena.network.HitWordPayload(getId(),target.getId(),word,
                        ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(0)),point,0,isSourceCameraScoped()));
    }

    /** Ordinary 6952F0/6958E0 path; special direct producers are kept separate. */
    private void publishOrdinarySourceHitWord(LivingEntity target,@Nullable WeaponSlot slot,
                                             @Nullable SourceCombatItemRegistry.UseWeaponProfile item,
                                             @Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,
                                             @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket packet) {
        publishOrdinarySourceHitWord(target,slot,item,feedback,packet,null);
    }
    private void publishOrdinarySourceHitWord(LivingEntity target,@Nullable WeaponSlot slot,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile item,@Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,
            @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket packet,@Nullable dev.capsulearena.combat.ContactIdentity contactKey) {
        publishOrdinarySourceHitWord(target,slot,item,feedback,packet,contactKey,null);
    }
    private void publishOrdinarySourceHitWord(LivingEntity target,@Nullable WeaponSlot slot,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile item,@Nullable dev.capsulearena.combat.SourceAttackFeedback feedback,
            @Nullable dev.capsulearena.combat.SourceIntegerDamagePacket packet,@Nullable dev.capsulearena.combat.ContactIdentity contactKey,
            @Nullable Boolean contactGuard) {
        if(level().isClientSide||item!=null||slot==null||slot.getSpecialAttackFamily()!=SpecialAttackFamily.NONE
                ||!(getRiderPlayer() instanceof net.minecraft.server.level.ServerPlayer player))return;
        int direction=target instanceof UnitEntity victim?sourceAttackDirectionClass(victim):0;
        boolean manual=slot.weaponType==WeaponType.SNIPER&&originalSniperInputHeld;
        // Existing source mode producer: bit1 rear class2, bit0 manual Feature1.
        int mode;
        if (packet instanceof dev.capsulearena.combat.SourceActorDamagePacket.Delivery actor) {
            mode = actor.mode();
        } else if (packet instanceof dev.capsulearena.combat.SourceNormalDamagePacket.Delivery normal) {
            mode = normal.mode();
        } else {
            mode = SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(
                    manual && hasSourceSniperFeature(), 0, manual, target instanceof UnitEntity, direction).modeRaw();
        }
        // Native contact callers carry the collision's shield byte, not the
        // last accepted server hit. Capture it before HP/state mutation so
        // rejected packets and a KD transition cannot reuse stale guard data.
        boolean guard=contactGuard!=null?contactGuard:sourceContactShieldFlag(target,slot,packet);
        float weak=packet instanceof dev.capsulearena.combat.SourceActorDamagePacket.Delivery actor?actor.affinity():target instanceof UnitEntity victim?getSourceDamageAffinity(victim):1f;
        var owned=feedback!=null?feedback:sourceAttackFeedbackSnapshot();
        int word=owned.word(mode,guard,weak);
        sourceHitWordSequence++;
        lastSourceHitWordGuard=guard;
        if(clientCombatTestsEnabled())dev.capsulearena.test.ArenaRangedMultiClientTest.observeServerWord(
                getId(),target.getId(),owned,mode,guard,weak,word);
        if(clientCombatTestsEnabled())dev.capsulearena.test.ArenaActorPacketClientTrace.serverWord(
                getId(),target.getId(),owned,mode,guard,weak,word,sourceHitConfirmationSoundSequence,contactKey);
        Vec3 point=target instanceof UnitEntity victim?victim.getSourceCombatOrigin():target.getBoundingBox().getCenter();
        int power=ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(0));
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new dev.capsulearena.network.HitWordPayload(getId(),target.getId(),word,power,point,0,isSourceCameraScoped(),contactKey));
    }

    private void awardTargetMode3SpForAcceptedAttackUnit(
            LivingEntity target, @Nullable WeaponSlot sourceSlot) {
        if (level().isClientSide || sourceSlot == null
                || sourceSlot.getSpecialAttackFamily() != SpecialAttackFamily.NONE
                || sourceSlot.getDeliveryKind() == WeaponDeliveryKind.FUNNEL
                || sourceSlot.getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE
                || !(target instanceof UnitEntity targetMachine)) {
            return;
        }
        int bonusRaw = targetMachine.getSourceUnitSpCase3BonusRaw();
        targetMachine.sourceSpSystem.gainFromAcceptedAttackUnit(bonusRaw);
        targetMachine.syncSourceSp();
    }

    private void awardSourceSpForActualHealthDamage(float healthBefore, float healthAfter) {
        if (level().isClientSide) return;
        float actualMinecraftDamage = Math.max(0.0f, healthBefore - healthAfter);
        // The current server caps the already-integer packet to target current
        // integer HP before awarding SP. Minecraft LivingEntity health can be
        // slightly off the 0.04 lattice after prior float multipliers or when a
        // final hit consumes a vanilla mob's remainder, so this live-state
        // adapter must quantize to the nearest source HP instead of invoking
        // ArenaStatAdapter's strict source-asset lattice assertion.
        int actualSourceDamage = Math.max(0, Math.round(
                actualMinecraftDamage / ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC));
        if (actualSourceDamage <= 0) return;
        UnitDefinition definition = getUnitDefinition();
        boolean skill70011Active = isSourceUnitSkillActive(70011);
        sourceSpSystem.gainFromActualHpDamage(actualSourceDamage, skill70011Active);
        syncSourceSp();
    }

    public void onSourceBattleDisadvantageChanged(dev.capsulearena.battle.SourceBattleMatchController owner) {
        if (level().isClientSide || owner == null || owner != sourceDeathMatchController) return;
        syncSourceUnitSkillActivation();
        evaluateSourceFormSkills();
    }

    private void evaluateSourceFormSkills() {
        var definition = getUnitDefinition();
        var transitions = sourceType1SkillState.onSpOperation(
                definition == null ? List.of() : definition.getSourceSkillRefs(),
                sourceSpSystem.getCurrentSp(), sourceHpForFormSkill(getHealth()), sourceHpForFormSkill(getMaxHealth()),
                () -> sourceDeathMatchController != null && sourceDeathMatchController.admitDisadvantageSkill(this));
        // All server latches/actions are computed before any form dispatch.
        for (var edge : transitions) {
            String base = sourceServerBaseForm.isBlank() ? getModelOriginFormId() : sourceServerBaseForm;
            var pair = SourceWeaponBank.definition(base);
            String alternate = pair == null ? "" : pair.alternateFormId();
            int roomRaw = 0;
            if (hasSourceRoomBinding()) {
                if (sourceDeathMatchController == null
                        || !sourceDeathMatchController.supportsForm(this, base)
                        || !sourceDeathMatchController.supportsForm(this, alternate)) continue;
                roomRaw = sourceDeathMatchController.roomModeRaw();
            }
            var notification = dev.capsulearena.combat.SourceType1SkillState.route(edge, isSourceServerAlternateForm(),
                    roomRaw, sourceHpForFormSkill(getHealth()), base, alternate);
            if (notification == null) continue;
            entityData.set(SOURCE_SERVER_FORM_BANK, notification.alternateBank());
            entityData.set(SOURCE_AUTO_FORM_TARGET, notification.targetUnitId());
            entityData.set(SOURCE_AUTO_FORM_SEQUENCE, getSourceAutoFormSequence() + 1);
            receiveSourceAutomaticForm(notification.targetUnitId());
        }
    }

    private void syncSourceSp() {
        if (!level().isClientSide) {
            publishSourceSpSnapshot();
            if (practiceBotController != null) practiceBotController.onAiSpCommitted(this);
            evaluateSourceFormSkills();
        }
    }
    private static int sourceHpForFormSkill(float hp){
        // Minecraft world HP can be off-lattice after vanilla damage/repair.
        // Same nearest-source-HP adapter as actual damage awards, NOT a float
        // approximation of the native integer percentage predicate.
        return Float.isFinite(hp)?Math.max(0,Math.round(hp/ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC)):0;
    }
    private void publishSourceSpSnapshot(){
        if(level().isClientSide)return;
        entityData.set(SOURCE_SP_CURRENT,sourceSpSystem.getCurrentSp());
        syncSourceUnitSkillActivation();
    }

    @Nullable
    private WeaponSlot findWeaponSlotBySourceId(int sourceWeaponId) {
        if (attackFSM == null || sourceWeaponId <= 0) return null;
        for (int slotIndex = 0; slotIndex < AttackFSM.WEAPON_SLOT_COUNT; slotIndex++) {
            WeaponSlot slot = attackFSM.getWeaponSlot(slotIndex);
            // The source packet is emitted after ammo/cooldown mutation. A
            // one-round special (for example unit 10002's weapon 43005) is therefore
            // already disabled when the victim packet is consumed, but its
            // secondary contact sound / hit profile still belong to this slot.
            // Match the authenticated weapon identity first; do not lose the
            // hit sound merely because the magazine reached zero.
            if (slot != null && slot.getSourceWeaponId() == sourceWeaponId) return slot;
        }
        // CMissile+9C8 retains its type10 record through creator R. The active
        // form may no longer expose the missile's weapon, but the original
        // owned bank still exists (6798F0 swaps, not reconstructs, both banks).
        return SourceWeaponBank.findOwnedWeaponById(sourceWeaponBanks.values(),sourceWeaponId);
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if(level().isClientSide){
            clientMovementFrame=null;
            clientMovementPilotEpoch++;
            clientSourceJumpInputHeld=false;
            prevClientJump=false;
        }
        refreshOriginalCombatInputOwner();
        // The suit owns its selected source weapon. A mounting player's old
        // vanilla hotbar is not a new physical weapon-selection edge.
        if(!level().isClientSide&&passenger instanceof net.minecraft.server.level.ServerPlayer)
            restorePilotWeaponSelection();
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if(level().isClientSide){
            clientMovementFrame=null;
            clientMovementPilotEpoch++;
            clientSourceJumpInputHeld=false;
            prevClientJump=false;
        }
        refreshOriginalCombatInputOwner();
    }

    /** Fence same-tick dismount/remount as well as player-object replacement.
     * Never clear the autonomous/trusted FSM lane when no player ever owned it. */
    private void refreshOriginalCombatInputOwner() {
        if (level().isClientSide) return;
        Player rider = getRiderPlayer();
        if (rider == originalCombatInputRider) return;
        originalCombatInputRider = rider;
        pilotProjectileTarget = null;
        if (pilotAutoLockHeld) entityData.set(LOCKED_TARGET_ID, -1);
        pilotAutoLockHeld = false;
        pendingAutoLockDirection = Direction.NONE;
        originalGuardInputHeld = originalSniperInputHeld = originalPrimaryAttackInputHeld = false;
        originalPrimaryAttackSelectionBound = false;
        originalPrimaryAttackSlot = 0;
        prevSwinging = false;
        if (attackFSM != null) attackFSM.releasePilotInputs();
    }

    private static dev.capsulearena.combat.SourceShieldHitResolver.Vector3 sourceShieldVector(
            Vec3 vector) {
        return new dev.capsulearena.combat.SourceShieldHitResolver.Vector3(
                vector.x, vector.y, vector.z);
    }

    private void observeAiHealthLoss(LivingEntity target, WeaponSlot slot, float healthBefore) {
        if (target instanceof UnitEntity victim && victim.practiceBotController != null
                && victim.getHealth() < healthBefore)
            victim.practiceBotController.onAiHealthDamage(victim, this, slot.getSourceProfile().rangeTypeRaw());
    }

    public void applySourceProjectileHit(LivingEntity target, int sourceWeaponId) {
        if (level().isClientSide || attackFSM == null || !isValidCombatTarget(target)) return;
        for (int slotIndex = 0; slotIndex < AttackFSM.WEAPON_SLOT_COUNT; slotIndex++) {
            WeaponSlot slot = attackFSM.getWeaponSlot(slotIndex);
            if (slot != null && slot.isEnabled() && slot.getSourceWeaponId() == sourceWeaponId) {
                if(slot.getSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_MELEE
                        ||slot.getSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_RANGED)return;
                float damage = calculateCombatDamage(slot, target, 0);
                float knockback = sourceHitPushVelocity(target, slot.getSourceProfile().knockbackRaw(), slot.getHitType());
                applyCombatHit(target, damage, knockbackDirectionTo(target), knockback,
                        SourceHitReactionProfile.fromSlot(slot), false);
                return;
            }
        }
    }

    private dev.capsulearena.combat.SourceActorDamagePacket.Delivery lastSourceActorDamagePacket;
    public dev.capsulearena.combat.SourceActorDamagePacket.Delivery getLastSourceActorDamagePacket(){return lastSourceActorDamagePacket;}
    private dev.capsulearena.combat.SourceActorDamagePacket.Delivery calculateSourceActorDamagePacket(
            UnitEntity creditedOwner,SourceWeaponBank bank,SourceWeaponBank.ActorOrigin origin,
            LivingEntity target,int actorId,Vec3 actorPosition,Vec3 actorFacing,@Nullable dev.capsulearena.combat.ActorContactKey contactKey) {
        var liveActor=level().getEntity(actorId);
        // Identity is not a new native damage-admission gate. A loaded direct
        // consumer (or removed carrier) need not remain in the entity registry.
        if(contactKey!=null&&(contactKey.weaponId()!=origin.weaponId()||!contactKey.targetUuid().equals(target.getUUID())
                ||(liveActor!=null&&(!(liveActor instanceof ArenaProjectileEntity)||!contactKey.actorUuid().equals(liveActor.getUUID())))))
            throw new IllegalArgumentException("actor contact key does not match producer");
        var slot=bank.slot(origin.slot());var victim=target instanceof UnitEntity g?g:null;
        int direction=victim==null?0:dev.capsulearena.combat.SourceActorDamagePacket.direction(
                sourceShieldVector(victim.calculateViewVector(0,victim.getYRot())),sourceShieldVector(actorFacing),
                sourceShieldVector(victim.position()),sourceShieldVector(actorPosition));
        int mode=dev.capsulearena.combat.SourceActorDamagePacket.mode(direction);
        var input=dev.capsulearena.combat.SourceMultiDamageInputs.resolve(getSourceCustomMovementSkillIds());
        int range=slot.getSourceProfile().rangeTypeRaw();float basis=ArenaStatAdapter.toSourceDamage(slot.getDamageForCombo(0));
        if(slot.getSourceProfile().attackStyleRaw()==1)basis=basis*input.power(range);
        basis=basis+getSourceAttackSkillModifiers(origin.slot(),bank.alternate()).damageAddRaw();
        int pierce=(slot.getSourceProfile().pierceRate()+input.pierce(range))&255;
        var resistance=victim==null?SourceUnitSkillModifier.resolveSelected(List.of()):victim.getSourceUnitSkillResistance();
        float calculated=dev.capsulearena.combat.SourceNormalDamagePacket.targetFloat(basis,getUnitAttack(),
                victim==null?0:victim.getUnitDefense(),victim==null?1:getSourceDamageAffinity(victim),resistance,
                slot.getHitType().getSourceRaw(),range,pierce,dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24);
        int integer=(int)calculated;
        boolean observeActor=clientCombatTestsEnabled();
        int actorSeedBefore=observeActor?SourceCrtRandomStreams.sessionSeed(sourceCrtSessionId()):0;
        long actorSequenceBefore=observeActor?SourceCrtRandomStreams.sessionSequence(sourceCrtSessionId()):0;
        var roll=SourceCrtRandomStreams.next(sourceCrtSessionId(),SourceCrtRandomStreams.Consumer.ATTACK_PACKET_SCALAR).roll();
        var base=SourceEquipmentSkillRegistry.resolveAttackBasePacketDamage(getSourceEquipmentSkillId(),getHealth(),getMaxHealth(),Math.max(0,integer),roll.rawValue());
        boolean max=isSourceAttackMaximizerActive()||base.maximized();float scalar=max?1.15f:base.appliedScalar();
        float critical=sourceCustomCriticalFactor(slot,target);
        int raw=dev.capsulearena.combat.SourceNormalDamagePacket.finish(integer,scalar,1,mode,critical,false,
                dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24);
        recordAttackPacketTelemetry(new SourceCombatItemWeaponRuntime.PacketDamage(Math.max(0,integer),raw,roll.rawValue(),base.ordinaryScalar(),scalar,max));
        boolean guard=false;if(victim!=null&&victim.getAttackFSM()!=null){var g=victim.getAttackFSM().getGuardSystem();
            guard=g.acceptsSourceShieldHit(victim.getWeaponSlot(),direction,slot.getHitType());}
        var packet=new dev.capsulearena.combat.SourceActorDamagePacket.Delivery(raw,raw,guard,direction,mode,getId(),creditedOwner.getId(),
                actorId,origin.bankIndex(),origin.slot(),origin.weaponId(),basis,calculated,integer,roll.rawValue(),scalar,pierce,victim==null?1:getSourceDamageAffinity(victim),contactKey);
        if(observeActor)dev.capsulearena.test.ArenaActorPacketClientTrace.computed(this,target,slot,packet,actorPosition,actorFacing,
                actorSeedBefore,SourceCrtRandomStreams.sessionSeed(sourceCrtSessionId()),actorSequenceBefore,SourceCrtRandomStreams.sessionSequence(sourceCrtSessionId()));
        creditedOwner.lastSourceActorDamagePacket=packet;return packet;
    }

    /** Normal autonomous A2A: resolve the original bank before RNG, HP or SP. */
    public boolean applySourceActorProjectileHit(LivingEntity target,
            SourceWeaponBank.ActorOrigin origin, WeaponDeliveryKind delivery,
            int knockbackRaw, WeaponHitType hitType, int hurtTypeRaw,
            int stunBaseRaw, int stunFinalRaw, String impactEffectPath) {
        return applySourceActorProjectileHit(target,origin,delivery,knockbackRaw,hitType,hurtTypeRaw,stunBaseRaw,stunFinalRaw,
                impactEffectPath,-1,position(),movementFacingFromYaw()); // explicit direct-test/legacy scene adapter
    }
    public boolean applySourceActorProjectileHit(LivingEntity target,
            SourceWeaponBank.ActorOrigin origin, WeaponDeliveryKind delivery,
            int knockbackRaw, WeaponHitType hitType, int hurtTypeRaw,
            int stunBaseRaw, int stunFinalRaw, String impactEffectPath,
            int actorId,Vec3 actorPosition,Vec3 actorFacing) {
        return applySourceActorProjectileHit(target,origin,delivery,knockbackRaw,hitType,hurtTypeRaw,stunBaseRaw,stunFinalRaw,impactEffectPath,actorId,actorPosition,actorFacing,null);
    }
    public boolean applySourceActorProjectileHit(LivingEntity target,SourceWeaponBank.ActorOrigin origin,WeaponDeliveryKind delivery,
            int knockbackRaw,WeaponHitType hitType,int hurtTypeRaw,int stunBaseRaw,int stunFinalRaw,String impactEffectPath,
            int actorId,Vec3 actorPosition,Vec3 actorFacing,@Nullable dev.capsulearena.combat.ActorContactKey contactKey) {
        if (level().isClientSide || attackFSM == null || !isValidCombatTarget(target)) return false;
        var bank = SourceWeaponBank.resolveActorBank(sourceWeaponBanks.values(), origin);
        if (bank == null || bank.slot(origin.slot()).getDeliveryKind() != delivery) return false;
        var slot = bank.slot(origin.slot());
        var packet=calculateSourceActorDamagePacket(this,bank,origin,target,actorId,actorPosition,actorFacing,contactKey);
        rollSourceCustomCriticalRearm(target);
        float damage=ArenaStatAdapter.toMinecraftDamage(packet.reportedRaw());
        float knockback = sourceHitPushVelocity(target, knockbackRaw, hitType);
        var reaction = new SourceHitReactionProfile(origin.weaponId(), hitType, hurtTypeRaw,
                stunBaseRaw, stunFinalRaw, stunBaseRaw, SourceUnitHurtState.NORMAL, 0, false,
                knockbackRaw, impactEffectPath, "source-a2a-original-bank-root-actor",
                hurtTypeRaw,SourceHitReactionProfile.actorCommandSource(delivery));
        applyCombatHits(List.of(new CombatHit(target, damage, knockbackDirectionTo(target),
                knockback, reaction, false, null, slot,sourceAttackFeedbackSnapshot(),packet)));
        return true;
    }

    /** A2A retains the original weapon pointer while remapping its pilot at 4C268F. */
    public boolean applySourceStolenFunnelProjectileHit(LivingEntity target,
            UnitEntity originalOwner, SourceWeaponBank.ActorOrigin origin,
            float packetDamage, int knockbackRaw, WeaponHitType hitType, int hurtTypeRaw,
            int stunBaseRaw, int stunFinalRaw, String impactEffectPath) {
        return applySourceStolenFunnelProjectileHit(target,originalOwner,origin,packetDamage,knockbackRaw,hitType,hurtTypeRaw,
                stunBaseRaw,stunFinalRaw,impactEffectPath,-1,position(),movementFacingFromYaw());
    }
    public boolean applySourceStolenFunnelProjectileHit(LivingEntity target,
            UnitEntity originalOwner, SourceWeaponBank.ActorOrigin origin,
            float packetDamage, int knockbackRaw, WeaponHitType hitType, int hurtTypeRaw,
            int stunBaseRaw, int stunFinalRaw, String impactEffectPath,
            int actorId,Vec3 actorPosition,Vec3 actorFacing) {
        return applySourceStolenFunnelProjectileHit(target,originalOwner,origin,packetDamage,knockbackRaw,hitType,hurtTypeRaw,stunBaseRaw,stunFinalRaw,impactEffectPath,actorId,actorPosition,actorFacing,null);
    }
    public boolean applySourceStolenFunnelProjectileHit(LivingEntity target,UnitEntity originalOwner,SourceWeaponBank.ActorOrigin origin,
            float packetDamage,int knockbackRaw,WeaponHitType hitType,int hurtTypeRaw,int stunBaseRaw,int stunFinalRaw,String impactEffectPath,
            int actorId,Vec3 actorPosition,Vec3 actorFacing,@Nullable dev.capsulearena.combat.ActorContactKey contactKey) {
        if (level().isClientSide || attackFSM == null || originalOwner == this
                || originalOwner.level() != level() || !isAlive() || !isValidCombatTarget(target)) return false;
        var bank = SourceWeaponBank.resolveActorBank(originalOwner.sourceWeaponBanks.values(), origin);
        if (bank == null || bank.slot(origin.slot()).getDeliveryKind() != WeaponDeliveryKind.FUNNEL) return false;
        var slot = bank.slot(origin.slot());
        // CFunnelFSM keeps creator at +B2C (63FF76/63FF7C); 693F00 reads
        // its live attack/type/ID even after OBJ_MSG 5E retargets the actor.
        // The server remaps HP/SP attribution, not these packet inputs.
        var packet=originalOwner.calculateSourceActorDamagePacket(this,bank,origin,target,actorId,actorPosition,actorFacing,contactKey);
        originalOwner.rollSourceCustomCriticalRearm(target);
        float damage=ArenaStatAdapter.toMinecraftDamage(packet.reportedRaw());
        var reaction = new SourceHitReactionProfile(origin.weaponId(), hitType, hurtTypeRaw,
                stunBaseRaw, stunFinalRaw, stunBaseRaw, SourceUnitHurtState.NORMAL, 0, false,
                knockbackRaw, impactEffectPath, "source-a2a-stolen-original-weapon-remapped-pilot",
                hurtTypeRaw,SourceHitReactionProfile.actorCommandSource(WeaponDeliveryKind.FUNNEL));
        applyCombatHits(List.of(new CombatHit(target, damage, knockbackDirectionTo(target),
                sourceHitPushVelocity(target, knockbackRaw, hitType), reaction, false, null, slot,originalOwner.sourceAttackFeedbackSnapshot(),packet)));
        return true;
    }

    public void applySourceProjectileHit(LivingEntity target, int sourceWeaponId,
                                         float packetDamage, int knockbackRaw,
                                         WeaponHitType hitType, int hurtTypeRaw,
                                         int stunBaseRaw, int stunFinalRaw,
                                         String impactEffectPath) {
        applySourceProjectileHit(target, sourceWeaponId, packetDamage, knockbackRaw,
                hitType, hurtTypeRaw, stunBaseRaw, stunFinalRaw, impactEffectPath, false);
    }

    public void applySourceProjectileHit(LivingEntity target, int sourceWeaponId,
                                         float packetDamage, int knockbackRaw,
                                         WeaponHitType hitType, int hurtTypeRaw,
                                         int stunBaseRaw, int stunFinalRaw,
                                         String impactEffectPath,
                                         boolean scopedManualShot) {
        applySourceProjectileHit(target,sourceWeaponId,packetDamage,knockbackRaw,hitType,hurtTypeRaw,
                stunBaseRaw,stunFinalRaw,impactEffectPath,scopedManualShot,null);
    }

    public void applySourceProjectileHit(LivingEntity target,int sourceWeaponId,float packetDamage,int knockbackRaw,
            WeaponHitType hitType,int hurtTypeRaw,int stunBaseRaw,int stunFinalRaw,String impactEffectPath,
            boolean scopedManualShot,@Nullable dev.capsulearena.combat.OrdinaryContactKey contact) {
        applySourceProjectileHitWithProfile(target, sourceWeaponId, packetDamage, knockbackRaw,
                hitType, hurtTypeRaw, stunBaseRaw, stunFinalRaw, impactEffectPath, scopedManualShot, null,contact);
    }

    public void applySourceCombatItemProjectileHit(LivingEntity target,
            SourceCombatItemRegistry.UseWeaponProfile itemWeapon, float packetDamage, int knockbackRaw,
            WeaponHitType hitType, int hurtTypeRaw, int stunBaseRaw, int stunFinalRaw, String impactEffectPath) {
        if (itemWeapon == null) throw new IllegalArgumentException("item projectile needs its actual weapon profile");
        applySourceProjectileHitWithProfile(target, itemWeapon.weaponId(), packetDamage, knockbackRaw,
                hitType, hurtTypeRaw, stunBaseRaw, stunFinalRaw, impactEffectPath, false, itemWeapon,null);
    }

    private void applySourceProjectileHitWithProfile(LivingEntity target, int sourceWeaponId,
            float packetDamage, int knockbackRaw, WeaponHitType hitType, int hurtTypeRaw,
            int stunBaseRaw, int stunFinalRaw, String impactEffectPath, boolean scopedManualShot,
            @Nullable SourceCombatItemRegistry.UseWeaponProfile itemWeapon,@Nullable dev.capsulearena.combat.OrdinaryContactKey contact) {
        if (level().isClientSide || attackFSM == null || !isValidCombatTarget(target)) return;
        WeaponSlot sourceSlot = itemWeapon == null ? findWeaponSlotBySourceId(sourceWeaponId) : null;
        if (sourceSlot != null) {
            // Neither the capture missile (including untagged earlier source
            // members) nor an unsolicited ordinary-hit callback is REQ8DC/488.
            if(sourceSlot.getSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_MELEE
                    ||sourceSlot.getSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_RANGED)return;
            float damage = calculateCombatDamage(sourceSlot, target, 0, scopedManualShot);
            float knockback = sourceHitPushVelocity(target, knockbackRaw, hitType);
            applyCombatHit(target, damage, knockbackDirectionTo(target), knockback,
                    new SourceHitReactionProfile(
                            sourceWeaponId, hitType, hurtTypeRaw,
                            stunBaseRaw, stunFinalRaw, stunBaseRaw,
                            SourceUnitHurtState.NORMAL, 0, false,
                            knockbackRaw, impactEffectPath,
                            "source-moving-projectile-current-default-state-1",
                            hurtTypeRaw,SourceHitReactionProfile.CommandSource.MOVING_PROJECTILE),
                    false,null,contact);
            return;
        }
        int defense = 0;
        float typeMultiplier = 1.0f;
        if (target instanceof UnitEntity targetMachine) {
            defense = targetMachine.getUnitDefense();
            typeMultiplier = getSourceDamageAffinity(targetMachine);
        }
        float damage = dev.capsulearena.combat.ArenaDamageFormula.compute(
                packetDamage, getUnitAttack(), defense, typeMultiplier);
        float knockback = sourceHitPushVelocity(target, knockbackRaw, hitType);
        applyCombatHit(target, damage, knockbackDirectionTo(target), knockback,
                new SourceHitReactionProfile(
                        sourceWeaponId, hitType, hurtTypeRaw,
                        stunBaseRaw, stunFinalRaw, stunBaseRaw,
                        SourceUnitHurtState.NORMAL, 0, false,
                        knockbackRaw, impactEffectPath,
                        "source-moving-projectile-current-default-state-1",
                        hurtTypeRaw,SourceHitReactionProfile.CommandSource.MOVING_PROJECTILE),
                false, itemWeapon,contact);
        CapsuleArena.LOGGER.info(
                "[Arena projectile] source-hit owner={} weapon={} packetDamage={} finalDamage={} target={}",
                getId(), sourceWeaponId, packetDamage, damage, target.getId());
    }

    // =========================================================================
    // Travel override -- custom movement when ridden
    // =========================================================================

    @Override
    public void travel(Vec3 movementInput) {
        if (!level().isClientSide && sourceMapFlight != null) {
            advanceSourceMapFlight();
            return;
        }
        if(level().isClientSide&&clientOrdinaryJumpTravelConsumed){
            // Those three real move() calls already resolved collision. A
            // second super.travel would integrate the same displacement again.
            clientOrdinaryJumpTravelConsumed=false;
            var endpoint=movementFSM.getVelocity();
            setDeltaMovement(endpoint.x,0,endpoint.z);
            return;
        }
        Vec3 combatTravelBefore = level().isClientSide && isVehicle() ? position() : null;
        boolean sourceLocomotion = (isVehicle() && isControlledByLocalInstance()
                || !level().isClientSide && practiceBotController != null && isSourceMatchCombatActive())
                && movementFSM != null && !clientCombatTravelQueued;
        Vec3 sourceTravelStart = position();
        Vec3 sourceTravelPlan = getDeltaMovement();
        double cameraMoveY = pendingCameraMoveY;
        pendingCameraMoveY = 0;
        AttackState traceState = getSyncedAttackFsmState();
        boolean traceMelee = isVehicle() && Boolean.getBoolean("capsulearena.tests.enabled")
                && (traceState == AttackState.LOCK_ON || traceState == AttackState.MELEE_TRACKING
                || traceState == AttackState.MELEE_ATTACK);
        Vec3 traceBefore = traceMelee ? position() : Vec3.ZERO;
        // Ridden horizontal input has already been integrated by MovementFSM in
        // clientTickMovement. Passing the passenger axes to Mob.travel again
        // double-integrates acceleration and destroys the source per-form speed
        // relationship. Keep Minecraft collision/gravity application, but feed
        // it zero additional axes while a rider controls the mech.
        Vec3 flightMove = null;
        if (sourceLocomotion && cameraMoveY != 0) {
            // Consume Move's world displacement once. The host still applies Jump and
            // environmental vertical motion separately, without carrying Move Y into it.
            move(MoverType.SELF, new Vec3(sourceTravelPlan.x, cameraMoveY, sourceTravelPlan.z));
            flightMove = position().subtract(sourceTravelStart);
            setDeltaMovement(0, sourceTravelPlan.y, 0);
        }
        super.travel(isVehicle() || practiceBotController != null ? Vec3.ZERO : movementInput);
        if (sourceLocomotion) {
            Vec3 actual = flightMove != null ? flightMove : position().subtract(sourceTravelStart);
            Vec3 endpoint = movementFSM.getVelocity();
            // Keep collision and vertical gravity, not vanilla's extra
            // 0.546 ground / 0.91 air drag. Blocked axes lose momentum.
            endpoint = new Vec3(
                    Math.abs(actual.x - sourceTravelPlan.x) > 1.0e-5 ? 0.0 : endpoint.x,
                    flightMove != null && Math.abs(actual.y - cameraMoveY) > 1.0e-5 ? 0.0 : endpoint.y,
                    Math.abs(actual.z - sourceTravelPlan.z) > 1.0e-5 ? 0.0 : endpoint.z);
            movementFSM.setVelocity(endpoint);
            setDeltaMovement(endpoint.x, getDeltaMovement().y, endpoint.z);
        }
        if (clientCombatTravelQueued && combatTravelBefore != null) {
            Vec3 applied = position().subtract(clientCombatTravelOrigin);
            clientCombatTravelCount++;
            if (applied.horizontalDistance() > clientCombatTravelPlan.horizontalDistance() + 0.0001) {
                clientCombatOvertravelCount++;
            }
            if ((clientCombatTravelPlan.y > 0 && applied.y > clientCombatTravelPlan.y + 0.0001)
                    || (clientCombatTravelPlan.y < 0 && applied.y < clientCombatTravelPlan.y - 0.0001)) {
                clientCombatVerticalExcessCount++;
            }
            if (Boolean.getBoolean("capsulearena.tests.enabled")) {
                CapsuleArena.LOGGER.info("[Arena melee motion] client-consumed owner={} tick={} planned={} applied={} overtravel={}",
                        getId(), tickCount, clientCombatTravelPlan, applied, clientCombatOvertravelCount);
            }
            // The native recurrence has its own velocity carrier. Its already
            // consumed displacement must not seed another Minecraft travel step.
            setDeltaMovement(Vec3.ZERO);
            movementFSM.zeroVelocity();
            clientCombatTravelQueued = false;
        }
        if (traceMelee) {
            CapsuleArena.LOGGER.info("[Arena melee motion] travel side={} owner={} tick={} state={} before={} after={} delta={}",
                    level().isClientSide ? "client" : "server", getId(), tickCount, traceState, traceBefore, position(), getDeltaMovement());
        }
    }


    // =========================================================================
    // AI and despawn
    // =========================================================================

    @Override
    protected void registerGoals() {
        // Native player movement remains unchanged. Opt-in practice bots feed
        // the actual source FSMs from their owned controller, not vanilla goals.
    }

    public void bindPracticeBotController(dev.capsulearena.battle.SourceAiMatchController owner) {
        if (level().isClientSide || owner == null || owner != sourceDeathMatchController
                || !owner.ownsPracticeBot(this) || isVehicle() || practiceBotController != null)
            throw new IllegalStateException("practice bot requires a fresh owned raw11 seat");
        practiceBotController = owner;
        if(owner.usesScriptAi() && tickCount==0)initializeScriptBotModelPoses();
    }

    private void initializeScriptBotModelPoses() {
        var models=new java.util.LinkedHashMap<>(sourceRetainedRangeClocks);
        for(var entry:sourceWeaponBanks.entrySet()) {
            var definition=UnitRegistry.getUnit(entry.getKey());
            if(definition==null||definition.getModelId().isBlank())continue;
            boolean ranged=false;
            for(int slot=0;slot<3;slot++){
                var candidate=entry.getValue().slot(slot);
                if(candidate.isEnabled()&&candidate.weaponType.isRanged()){ranged=true;break;}
            }
            if(!ranged)continue;
            try {
                var clock=models.computeIfAbsent(entry.getKey(),form->
                        dev.capsulearena.combat.SourceRetainedRangeClock.newMcModel(form,definition.getModelId()));
                if(clock!=null)clock.enableRetainedPose();
            } catch(IllegalArgumentException|IllegalStateException failure){
                CapsuleArena.LOGGER.debug("Script actor lacks retained pose for form {}: {}",entry.getKey(),failure.getMessage());
            }
        }
        sourceRetainedRangeClocks=Map.copyOf(models);
        sourceRetainedRangeClock=models.get(getUnitId());
    }
    public void clearPracticeBotController(dev.capsulearena.battle.SourceAiMatchController owner) {
        if (owner == null || owner != practiceBotController) return;
        practiceBotController = null; practiceBotMovementInput = InputState.NEUTRAL;
        practiceBotJump.clear(this);
        originalGuardInputHeld = originalSniperInputHeld = originalPrimaryAttackInputHeld = false;
        if (attackFSM != null) attackFSM.releasePilotInputs();
        if (movementFSM != null) movementFSM.zeroVelocity();
        setDeltaMovement(Vec3.ZERO);
    }
    public boolean isPracticeBot() { return practiceBotController != null; }

    private void applyPracticeBotPlan(dev.capsulearena.battle.PracticeBotPlanner.Plan plan) {
        practiceBotMovementInput = practiceBotController.movement(plan);
        originalGuardInputHeld = originalSniperInputHeld = false;
        originalPrimaryAttackInputHeld = plan.fire() && plan.slot() == getWeaponSlot();
        originalPrimaryAttackSlot = plan.slot();
        if (practiceBotController.usesScriptAi()) {
            if (!originalPrimaryAttackInputHeld) attackFSM.releaseUnconsumedAttackInput();
        } else if (plan.slot() >= 0) {
            // A current-slot plan can cancel an older queued selection.
            attackFSM.trySelectWeapon(plan.slot());
        }
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    // =========================================================================
    // Boost gauge helper for client HUD
    // =========================================================================

    /**
     * Returns the boost gauge as a 0.0-1.0 fraction for HUD rendering.
     * Uses the synched BOOST_GAUGE value (server-authoritative) divided by
     * the BoostSystem's max capacity.
     */
    public float getBoostPercent() {
        float max = boostSystem.getMaxBoost();
        return max > 0f ? getBoostGauge() / max : 0f;
    }

    // =========================================================================
    // Sound overrides
    // =========================================================================

    private static float sourceHitPushVelocity(LivingEntity target, int pushDistRaw, WeaponHitType hitType) {
        boolean unit = target instanceof UnitEntity;
        boolean guard = unit && switch (((UnitEntity)target).getAttackFSM().getCurrentState()) {
            case GUARD_START, GUARDING, GUARD_END, GUARD_REACT -> true;
            default -> false;
        };
        // Playable mechs/autonomous pilots use CUnit/player hierarchy, not the
        // separate source CNPC/turret type. Non-original mobs remain explicit.
        return dev.capsulearena.combat.SourceHitPushRuntime.minecraftVelocity(pushDistRaw,
                hitType == null ? -1 : hitType.getSourceRaw(), unit, false, guard);
    }

    @Override
    protected void playStepSound(BlockPos position, net.minecraft.world.level.block.state.BlockState state) {
        // Source OBS run/landing actions own metal footsteps. Vanilla grass,
        // stone, etc. must not layer a second block-step sound over the mech.
    }

    @Override
    protected void playSwimSound(float volume) {
        // Entering and leaving water play the source splash sound; vanilla swim
        // sounds must not layer over a unit moving through water.
    }

    /** Game bus: the original has no breath or drowning, water only changes the movement
     * levels, so a unit and the pilot it holds below the surface always breathe. */
    public static void breatheUnderWater(net.neoforged.neoforge.event.entity.living.LivingBreatheEvent event) {
        if (event.getEntity() instanceof UnitEntity || event.getEntity().getVehicle() instanceof UnitEntity)
            event.setCanBreathe(true);
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return null;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return null;
    }

    // =========================================================================
    // Misc
    // =========================================================================

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false; // Mechs don't take fall damage (thruster-equipped machines)
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return isAlive() && !isSourceRespawning() && !noPhysics;
    }

    @Override
    public boolean canCollideWith(Entity other) {
        if (!(other instanceof UnitEntity) || !canBeCollidedWith()) return false;
        // Attack travel has its own source-space sweeps. A host AABB can stop a
        // lunge before the actual source contact volume is close enough to hit.
        AttackState state = getSyncedAttackFsmState();
        return !clientCombatTravelQueued
                && state != AttackState.LOCK_ON && state != AttackState.MELEE_TRACKING
                && state != AttackState.MELEE_ATTACK && !AttackFSM.isSpecialState(state)
                && super.canCollideWith(other);
    }

    /**
     * Whether the entity is in an active attack action (anything other than IDLE).
     * Used by the movement system to block dash/boost activation during attacks,
     * implementing the bidirectional AttackFSM-MovementFSM lock from original.
     */
    public boolean isInAttackAction() {
        if(getSyncedAttackFsmState()==AttackState.RANGE_ATTACK) {
            var definition=getUnitDefinition();
            var weapon=definition==null?null:definition.getCombatWeapon(getCombatActiveSlot());
            if(weapon!=null&&weapon.getSourceProfile().movingShot()!=0)
                return isAttackMovementLocked();
        }
        return isAttackMovementLocked()
                || getAttackState() != ATTACK_NONE
                || (attackFSM != null && attackFSM.getCurrentState() != AttackState.IDLE);
    }

    public BoostSystem getBoostSystem() {
        return boostSystem;
    }

    /** Returns the AttackFSM instance for external queries (e.g., HUD, networking). */
    public AttackFSM getAttackFSM() {
        return attackFSM;
    }

    /** Returns the MovementFSM instance for external queries. */
    public MovementFSM getMovementFSM() {
        return movementFSM;
    }

    /**
     * Returns the tick at which the current movement state animation started.
     * On the client, returns the client-side tracked value (set via
     * {@link #onSyncedDataUpdated}). On the server, returns the server-side value.
     */
    public int getAnimationStartTick() {
        if (this.level().isClientSide) {
            return clientAnimStartTick;
        }
        return animationStartTick;
    }

    public String getCombatAnimationToken() {
        return level().isClientSide
                ? entityData.get(ATTACK_ANIMATION_TOKEN) : combatAnimationToken;
    }
    public String getCombatPlaybackToken() {
        return !level().isClientSide && attackFSM != null
                ? attackFSM.getPlaybackAnimationToken()
                : entityData.get(ATTACK_PLAYBACK_TOKEN);
    }
    public MovementState getSourceRangedInitMovementState(){return MovementState.fromId(entityData.get(RANGED_INIT_MOVEMENT_STATE));}
    public int getSourceRangedInitDirection(){return entityData.get(RANGED_INIT_DIRECTION);}
    public boolean isSourceRangedInitGrounded(){return entityData.get(RANGED_INIT_GROUNDED);}
    public int getSourceRangedInitJumpState(){return entityData.get(RANGED_INIT_JUMP_STATE);}
    public int getSourceRangedInitTerrainFlags(){return entityData.get(RANGED_INIT_TERRAIN_FLAGS);}
    public int getSourceRangedInitCommandType(){return entityData.get(RANGED_INIT_COMMAND);}
    public String getSourceRangedInitDisposition(){return entityData.get(RANGED_INIT_DISPOSITION);}
    /** Special melee preparation with handle 0 (a stay action the model lacks): the model keeps its action. */
    public boolean isSourceSpecialMeleeRawRetained(){
        if(getSyncedAttackFsmState()!=AttackState.SPECIAL_MELEE_ATTACK)return false;
        var slot=attackFSM.getWeaponSlot(getCombatActiveSlot());
        return slot!=null&&slot.isSourceSpecialMeleePreparationMissing();
    }
    public boolean isSourceRangedRawRetained(){
        return getSyncedAttackFsmState()==AttackState.RANGE_ATTACK
                &&(getSourceRangedInitDisposition().equals("LOOKUP_MISS_RETAIN_RAW")
                ||getSourceRangedInitDisposition().equals("UNSUPPORTED_D8C"));
    }

    @Nullable
    public String getCombatAnimationId() {
        String value = level().isClientSide
                ? entityData.get(ATTACK_ANIMATION_ID) : combatAnimationId;
        return value == null || value.isBlank() ? null : value;
    }
    @Nullable
    public String getCombatPlaybackAnimationId() {
        String value = !level().isClientSide && attackFSM != null
                ? attackFSM.getPlaybackAnimationId()
                : entityData.get(ATTACK_PLAYBACK_ID);
        return value == null || value.isBlank() ? null : value;
    }
    public String getCombatPlaybackSourceModel() {
        return !level().isClientSide && attackFSM != null
                ? attackFSM.getPlaybackSourceActionModel()
                : entityData.get(ATTACK_PLAYBACK_SOURCE_MODEL);
    }
    public String getCombatPlaybackSourceAction() {
        return !level().isClientSide && attackFSM != null
                ? attackFSM.getPlaybackSourceActionName()
                : entityData.get(ATTACK_PLAYBACK_SOURCE_ACTION);
    }
    public int getCombatPlaybackSourceFrames() {
        return !level().isClientSide && attackFSM != null
                ? attackFSM.getPlaybackSourceAnimationFrames()
                : entityData.get(ATTACK_PLAYBACK_SOURCE_FRAMES);
    }

    public Vec3 getSnipingAimDirection() {
        return snipingAimDirection;
    }

    public void setOriginalCombatControlInputs(boolean guardHeld, boolean sniperHeld) {
        refreshOriginalCombatInputOwner();
        this.originalGuardInputHeld = guardHeld;
        this.originalSniperInputHeld = sniperHeld;
    }

    public void setOriginalCombatControlInputs(boolean guardHeld, boolean sniperHeld,
                                               boolean primaryAttackHeld,
                                               int primaryAttackSlot) {
        setOriginalCombatControlInputs(guardHeld, sniperHeld);
        this.originalPrimaryAttackInputHeld = primaryAttackHeld;
        this.originalPrimaryAttackSlot = primaryAttackSlot;
        this.originalPrimaryAttackSelectionBound = false;
    }

    /** The carried-item packet precedes this input on the same connection. */
    public void acceptPilotCombatButtons(int actorId, String form, boolean guard, boolean sniper,
                                         boolean held, boolean pressed, int slot) {
        if (!matchesPilotCombatFrame(actorId, form)) return;
        setOriginalCombatControlInputs(guard, sniper);
        Player rider = getRiderPlayer();
        if (rider == null || attackFSM == null) return;
        int expected = dev.capsulearena.combat.SourceWeaponSelection.pilotInputSlot(
                rider.getInventory().selected, getWeaponSlot(), attackFSM.getCurrentState());
        boolean matches = slot == expected;
        originalPrimaryAttackSelectionBound = true;
        originalPrimaryAttackInputHeld = matches && held;
        originalPrimaryAttackSlot = expected;
        if (!matches || !pressed) return;
        if (slot == SourceCombatItemRegistry.ITEM_ACTION_SLOT) tryUseSourceCombatItem();
        else if (sourceChargeOf(slot) == null) attackFSM.tryAttackSelected(slot, true);
    }

    public boolean matchesPilotCombatFrame(int actorId, String form) {
        return actorId == getId() && getUnitId().equals(form);
    }

    private static dev.capsulearena.combat.SourceRangedAimRuntime.Vec3 sourceAimVector(Vec3 v) {
        return new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(v.x, v.y, v.z);
    }

    /** Accept renderer-camera data; the server resolves hits rather than trusting a target ID. */
    public boolean updateCameraAimSnapshot(boolean available, Vec3 offset, Vec3 direction, float far) {
        return updateCameraAimSnapshot(available,offset,direction,far,false,null,null);
    }
    public boolean updateCameraAimSnapshot(boolean available,Vec3 offset,Vec3 direction,float far,
            boolean hasBasis,Vec3 right,Vec3 up) {
        return updateWorldCameraAimSnapshot(available, offset == null ? null : position().add(offset),
                direction, far, hasBasis, right, up);
    }

    /** 0x6902A0 supplies a world-space camera origin and direction in one read.
     * Retain that origin through weapon release, even as the unit keeps moving. */
    public boolean updateWorldCameraAimSnapshot(boolean available, Vec3 origin, Vec3 direction, float far,
            boolean hasBasis, Vec3 right, Vec3 up) {
        return updateWorldCameraAimSnapshot(available, origin, direction, far, hasBasis, right, up, false);
    }

    public boolean updateWorldCameraAimSnapshot(boolean available, Vec3 origin, Vec3 direction, float far,
            boolean hasBasis, Vec3 right, Vec3 up, boolean pressEdge) {
        if (!pressEdge && cameraAimPressLockTick == tickCount
                && attackFSM != null && attackFSM.hasPendingPrimaryAttackCommand()) {
            return cameraAimPosition != null;
        }
        cameraAimRight=null;cameraAimUp=null;
        if (!available || origin == null || direction == null
                || !dev.capsulearena.combat.SourceRangedAimRuntime.validSnapshot(
                        sourceAimVector(origin.subtract(position())), sourceAimVector(direction), far)) {
            cameraAimPosition = null;
            cameraAimPressLockTick = Integer.MIN_VALUE;
            return false;
        }
        cameraAimPosition = origin;
        cameraAimDirection = direction.normalize();
        cameraAimFar = far;
        cameraAimTick = tickCount;
        cameraAimPressLockTick = pressEdge ? tickCount : Integer.MIN_VALUE;
        cameraAimPassengerId = getControllingPassenger() != null ? getControllingPassenger().getId() : -1;
        if(hasBasis&&right!=null&&up!=null&&dev.capsulearena.combat.SourceFunnelCreatorAim.validCameraBasis(sourceAimVector(cameraAimDirection),sourceAimVector(right),sourceAimVector(up))) {
            cameraAimRight=right;cameraAimUp=up;
        }
        return true;
    }

    /** 690550's creator binding over the explicit MC server camera transport.
     * Unpiloted uses current creator scene yaw; a piloted actor with no complete
     * fresh camera basis does not silently borrow its Funnel/target axes. */
    public dev.capsulearena.combat.SourceRangedScriptSession.Orientation sourceFunnelCreatorAim(Vec3 actorAnchor) {
        if(level().isClientSide)throw new IllegalStateException("server owns Funnel creator camera binding");
        Vec3 position,right,up,forward;
        if(getControllingPassenger() instanceof Player) {
            if(cameraAimPosition==null||cameraAimRight==null||cameraAimUp==null
                    ||cameraAimPassengerId!=getControllingPassenger().getId()
                    ||!dev.capsulearena.combat.SourceHardpointSnapshot.fresh(tickCount,cameraAimTick,dev.capsulearena.combat.SourceRangedAimRuntime.SNAPSHOT_MAX_AGE_TICKS))return null;
            position=cameraAimPosition;right=cameraAimRight;up=cameraAimUp;forward=cameraAimDirection;
        } else {
            position=position();forward=movementFacingFromYaw();up=new Vec3(0,1,0);right=up.cross(forward).scale(-1);
        }
        return dev.capsulearena.combat.SourceFunnelCreatorAim.orientation(sourceAimVector(position.subtract(actorAnchor)),sourceAimVector(right),sourceAimVector(up),sourceAimVector(forward));
    }
    public boolean hasSourceFunnelCreatorCameraBasis(){return cameraAimPosition!=null&&cameraAimRight!=null&&cameraAimUp!=null;}

    public int getCameraAimConvergenceCount() { return cameraAimConvergenceCount; }

    /** Accept a render-derived, entity-relative source hardpoint after validation. */
    public boolean updateSourceMuzzleOffset(int slot, Vec3 offset) {
        // Trusted in-process fixtures; network input must carry the identity
        // sampled by the renderer and must NEVER be retagged with current ammo.
        return offset != null && updateSourceMuzzleSnapshot(
                new dev.capsulearena.combat.SourceHardpointSnapshot(getId(), getUnitId(), slot,
                        getSourceHardpointAmmoIdentity(slot), offset.x, offset.y, offset.z));
    }

    public int getSourceHardpointAmmoIdentity(int slot) {
        if (slot < 0 || slot >= AttackFSM.WEAPON_SLOT_COUNT) return -1;
        UnitDefinition definition = getUnitDefinition();
        var weapon = definition == null ? null : definition.getCombatWeapon(slot);
        if (weapon == null || weapon.getDeliveryKind() != WeaponDeliveryKind.FUNNEL) return -1;
        return level().isClientSide ? getSyncedWeaponHudAmmoCurrent(slot)
                : attackFSM == null || attackFSM.getWeaponSlot(slot) == null
                ? 0 : attackFSM.getWeaponSlot(slot).getAmmoCurrent();
    }

    public boolean updateSourceMuzzleSnapshot(dev.capsulearena.combat.SourceHardpointSnapshot snapshot) {
        if (snapshot == null || !snapshot.matches(getId(), getUnitId(), snapshot.slot(),
                getSourceHardpointAmmoIdentity(snapshot.slot()))) return false;
        int slot = snapshot.slot();
        UnitDefinition definition = getUnitDefinition();
        if (definition == null
                || (definition.getRuntimeWeaponAttachmentNodesForSlot(slot).isEmpty()
                && dev.capsulearena.combat.SourceFunnelDeployment.nodes(getUnitId(), slot).isEmpty())) {
            return false;
        }
        sourceMuzzleSnapshots[slot] = snapshot;
        sourceMuzzleOffsetTicks[slot] = tickCount;
        sourceMuzzlePassengerIds[slot] = getControllingPassenger() == null
                ? -1 : getControllingPassenger().getId();
        return true;
    }

    public void clearSourceMuzzleSnapshot(int slot) {
        if (slot >= 0 && slot < sourceMuzzleSnapshots.length) sourceMuzzleSnapshots[slot] = null;
        sourceWeaponMemberBanks.remove(slot);
    }

    public dev.capsulearena.combat.SourceHardpointSnapshot getSourceMuzzleSnapshot(int slot, int maximumAge) {
        if (sourceMemberDispatchActive && attackFSM != null && slot >= 0 && slot < 4
                && attackFSM.getWeaponSlot(slot) == sourceMemberDispatchSlot) return sourceMemberDispatchPose;
        if (slot < 0 || slot >= sourceMuzzleSnapshots.length) return null;
        var snapshot = sourceMuzzleSnapshots[slot];
        int pilot = getControllingPassenger() == null ? -1 : getControllingPassenger().getId();
        return snapshot != null && snapshot.matches(getId(), getUnitId(), slot,
                getSourceHardpointAmmoIdentity(slot)) && sourceMuzzlePassengerIds[slot] == pilot
                && dev.capsulearena.combat.SourceHardpointSnapshot.fresh(
                tickCount, sourceMuzzleOffsetTicks[slot], maximumAge) ? snapshot : null;
    }

    public boolean isOriginalGuardInputHeld() { return originalGuardInputHeld; }
    /** MC transport absence is not native GetNode lookup absence. Missing
     * samples preserve the last authenticated bank WITHOUT refreshing its age.
     * A fresh empty model bank explicitly clears it. The same eight-tick,
     * form/ammo/pilot fences remain authoritative on reads. */
    public boolean acceptSourceWeaponPoseTransport(boolean sampled,int slot,int entity,String form,int ammo,
            dev.capsulearena.combat.SourceHardpointSnapshot muzzle,List<dev.capsulearena.combat.SourceWeaponMemberSnapshot> members){
        boolean accepted=applySourceWeaponPoseTransport(sampled,slot,entity,form,ammo,muzzle,members);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))sourceWeaponPoseTransportObservation=new SourceWeaponPoseTransportObservation(
                tickCount,sampled,slot,entity,form,ammo,muzzle,members==null?null:
                java.util.Collections.unmodifiableList(new ArrayList<>(members)),accepted);
        return accepted;
    }
    /** Read-only MC transport diagnostics; neither a native field nor a pose producer. */
    public record SourceWeaponPoseTransportObservation(int tick,boolean sampled,int slot,int entity,String form,int ammo,
            dev.capsulearena.combat.SourceHardpointSnapshot muzzle,List<dev.capsulearena.combat.SourceWeaponMemberSnapshot> members,boolean accepted){}
    private SourceWeaponPoseTransportObservation sourceWeaponPoseTransportObservation;
    public SourceWeaponPoseTransportObservation getSourceWeaponPoseTransportObservation(){return sourceWeaponPoseTransportObservation;}
    public record SourceWeaponPoseBankObservation(int tick,int pilot,String form,List<dev.capsulearena.combat.SourceWeaponMemberSnapshot> members,
            int muzzleTick,int muzzlePilot,dev.capsulearena.combat.SourceHardpointSnapshot muzzle){}
    public SourceWeaponPoseBankObservation getSourceWeaponPoseBankObservation(int slot){
        if(slot<0||slot>=4)return null;
        var bank=sourceWeaponMemberBanks.get(slot);
        return new SourceWeaponPoseBankObservation(bank==null?-1:bank.tick(),bank==null?-1:bank.pilot(),bank==null?"":bank.form(),
                bank==null?List.of():List.copyOf(bank.samples().values()),sourceMuzzleOffsetTicks[slot],sourceMuzzlePassengerIds[slot],sourceMuzzleSnapshots[slot]);
    }
    private boolean applySourceWeaponPoseTransport(boolean sampled,int slot,int entity,String form,int ammo,
            dev.capsulearena.combat.SourceHardpointSnapshot muzzle,List<dev.capsulearena.combat.SourceWeaponMemberSnapshot> members){
        if(!sampled)return false;
        var definition=getUnitDefinition();
        if(slot<0||slot>=4||entity!=getId()||!getUnitId().equals(form)||ammo!=getSourceHardpointAmmoIdentity(slot)
                ||definition==null||!dev.capsulearena.combat.SourceWeaponMemberSnapshot.validBatch(members,entity,form,slot,ammo,definition.getSourceWeaponSampleNodesForSlot(slot))
                ||muzzle!=null&&!muzzle.matches(entity,form,slot,ammo))return false;
        if(muzzle==null)clearSourceMuzzleSnapshot(slot);else updateSourceMuzzleSnapshot(muzzle);
        return updateSourceWeaponMemberSnapshots(slot,members);
    }
    public boolean updateSourceWeaponMemberSnapshots(int slot, List<dev.capsulearena.combat.SourceWeaponMemberSnapshot> samples) {
        var definition = getUnitDefinition();
        if (slot < 0 || slot >= 4 || definition == null || !dev.capsulearena.combat.SourceWeaponMemberSnapshot.validBatch(
                samples,getId(),getUnitId(),slot,getSourceHardpointAmmoIdentity(slot),definition.getSourceWeaponSampleNodesForSlot(slot))) return false;
        var indexed = new java.util.HashMap<Integer, dev.capsulearena.combat.SourceWeaponMemberSnapshot>();
        samples.forEach(sample -> indexed.put(sample.memberIndex(),sample));
        sourceWeaponMemberBanks.put(slot,new SourceMemberBank(getUnitId(),tickCount,
                getControllingPassenger() == null ? -1 : getControllingPassenger().getId(),Map.copyOf(indexed)));
        return true;
    }
    public dev.capsulearena.combat.SourceHardpointSnapshot getSourceWeaponMemberSnapshot(int slot, int member, int maximumAge) {
        if (slot < 0 || slot >= AttackFSM.WEAPON_SLOT_COUNT || member < 0 || maximumAge < 0) return null;
        var bank = sourceWeaponMemberBanks.get(slot);var definition = getUnitDefinition();
        int pilot = getControllingPassenger() == null ? -1 : getControllingPassenger().getId();
        if (definition != null && bank == null && member == 0 && definition.getSourceWeaponSampleNodesForSlot(slot).size() == 1)
            return sourceMuzzleSnapshots[slot] != null && sourceMuzzleSnapshots[slot].matches(getId(),getUnitId(),slot,getSourceHardpointAmmoIdentity(slot))
                    && pilot == sourceMuzzlePassengerIds[slot] && dev.capsulearena.combat.SourceHardpointSnapshot.fresh(tickCount,sourceMuzzleOffsetTicks[slot],maximumAge)
                    ? sourceMuzzleSnapshots[slot] : null; // Legacy trusted single-node fixture; never another multi-member barrel.
        if (definition == null || bank == null || !getUnitId().equals(bank.form()) || pilot != bank.pilot()
                || !dev.capsulearena.combat.SourceHardpointSnapshot.fresh(tickCount,bank.tick(),Math.min(8,maximumAge))) return null;
        var sample = bank.samples().get(member);
        return sample != null && dev.capsulearena.combat.SourceWeaponMemberSnapshot.validBatch(List.of(sample),getId(),getUnitId(),slot,
                getSourceHardpointAmmoIdentity(slot),definition.getSourceWeaponSampleNodesForSlot(slot)) ? sample.pose() : null;
    }
    public boolean isOriginalSniperInputHeld() { return originalSniperInputHeld; }
    public boolean isOriginalPrimaryAttackInputHeld() {
        return originalPrimaryAttackInputHeld;
    }
    public int getOriginalPrimaryAttackSlot() { return originalPrimaryAttackSlot; }

    private void queueOriginalPrimaryAttackInput() {
        if (attackFSM != null && originalPrimaryAttackSlot >= 0
                && originalPrimaryAttackSlot < AttackFSM.WEAPON_SLOT_COUNT) {
            // A pilot's held key is the source +0xDCE; its press edge arrives separately
            // (queueOriginalPrimaryAttackPress). A practice bot's fire plan has no source key
            // schedule and stays a command.
            if (getRiderPlayer() == null && practiceBotController != null && practiceBotController.ownsPracticeBot(this))
                attackFSM.tryAttack(originalPrimaryAttackSlot);
            else if (originalPrimaryAttackSelectionBound)
                attackFSM.tryAttackSelected(originalPrimaryAttackSlot, false);
            else attackFSM.tryAttackHeld(originalPrimaryAttackSlot);
        }
    }

    /**
     * Queue the source press edge independently of the held snapshot. A one
     * client-tick press and release may both be delivered before the next
     * server tick; the release must not erase the already observed edge.
     */
    public void queueOriginalPrimaryAttackPress(int slot) {
        refreshOriginalCombatInputOwner();
        if (slot == SourceCombatItemRegistry.ITEM_ACTION_SLOT) {
            tryUseSourceCombatItem();
            return;
        }
        if (attackFSM != null && slot >= 0
                && slot < AttackFSM.WEAPON_SLOT_COUNT) {
            // 0x672FD0, the local pilot's key sampler, sets the press command
            // (+0xDCD) only for a weapon that does not charge; a charging weapon
            // fires on its release. Unpiloted commands keep the press.
            if (getRiderPlayer() != null && sourceChargeOf(slot) != null) return;
            attackFSM.tryAttack(slot);
        }
    }

    /** The charge of this slot's weapon, or null when it fires on the press. */
    private dev.capsulearena.combat.SourceChargeWeapons.Charge sourceChargeOf(int slot) {
        if (attackFSM == null || slot < 0 || slot >= AttackFSM.WEAPON_SLOT_COUNT) return null;
        var weapon = attackFSM.getWeaponSlot(slot);
        return weapon == null ? null : dev.capsulearena.combat.SourceChargeWeapons.of(weapon.getSourceWeaponId());
    }

    /** One update of the pilot's charge shot: the sampler's release command, then
     * ChargingWeaponProc while Attack is Idle (Idle's update runs it after its head,
     * which reads no charge field the release changes). The port's flinch and knockdown
     * states mirror a native Attack that stays Idle through Move's Hurt and Knockdown. */
    private void sampleSourceChargeShot() {
        int slot = originalPrimaryAttackSlot;
        if (originalPrimaryAttackSelectionBound && slot != getWeaponSlot()) return;
        var charge = sourceChargeOf(slot);
        if (charge == null || getRiderPlayer() == null) return;
        var input = sourceChargeShot.sample(originalPrimaryAttackInputHeld);
        if (input.releaseCommand()) {
            if (originalPrimaryAttackSelectionBound) attackFSM.tryAttackSelected(slot, true);
            else attackFSM.tryAttack(slot);
            sourceChargeReleaseTick = tickCount;
        }
        var attackState = attackFSM.getCurrentState();
        if (attackState == AttackState.IDLE || attackState == AttackState.HURT_FLINCH
                || attackState == AttackState.KNOCKDOWN) {
            sourceChargeShot.charge(input.chargeHeld(), charge, attackFSM.getWeaponSlot(slot).getAmmoCurrent() > 0,
                    sourceChargePresentation);
            publishSourceChargePresentation();
        }
    }

    private void stopSourceChargePresentation() {
        sourceChargePresentation.stop();
        publishSourceChargePresentation();
    }

    /** Publishes the attached start effect, its status and the queued cues of the charge. */
    private void publishSourceChargePresentation() {
        var attached = sourceChargePresentation.attached();
        int record = attached == null ? 0 : attached.record();
        if (entityData.get(SOURCE_CHARGE_ATTACHED_RECORD) != record) {
            entityData.set(SOURCE_CHARGE_ATTACHED_RECORD, record);
            applySourceMovementAndBoostStats(getUnitDefinition());
        }
        for (var cue : sourceChargePresentation.drainCues())
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntityAndSelf(this,
                    new dev.capsulearena.network.ChargeCuePayload(getId(), getUUID(), ++sourceChargeCueSequence,
                            cue.kind() == dev.capsulearena.combat.SourceChargePresentation.Kind.REACHED,
                            cue.stage().record()));
    }

    /** The charge record whose start effect and status are attached, 0 for none. */
    public int getSourceChargeAttachedRecord() { return entityData.get(SOURCE_CHARGE_ATTACHED_RECORD); }

    /** The status the attached charge stage applies, or null (0x693BD0 finds no status record). */
    @Nullable
    private SourceCombatItemRegistry.Profile sourceChargeAttachedStatus() {
        var stage = dev.capsulearena.combat.SourceChargeWeapons.stage(getSourceChargeAttachedRecord());
        return stage == null || stage.status() == 0 ? null : SourceCombatItemRegistry.getStatusProfile(stage.status());
    }

    public dev.capsulearena.combat.SourceChargeShot getSourceChargeShotForGameTest() { return sourceChargeShot; }
    /** The charge stage the last Ranged init fired, or -1 before any. */
    public int getSourceChargeStageAtFireForGameTest() { return sourceChargeStageAtFire; }

    /** Raw scope press must bind the fresh pilot before it queues an FSM edge. */
    public void queueOriginalSniperScopePress() {
        refreshOriginalCombatInputOwner();
        if (attackFSM != null) attackFSM.tryToggleSniping(getWeaponSlot());
    }

    public boolean canPreviewSourceSniperEntry() {
        int index = getWeaponSlot();
        return isControlledByLocalInstance() && hasAppliedUnitDefinition() && attackFSM != null
                && isSyncedWeaponHudSlotEnabled(index) && canStartSourceSniping(attackFSM.getWeaponSlot(index), index);
    }

    private boolean canStartSourceSniping(WeaponSlot slot, int slotIndex) {
        var definition = getUnitDefinition();
        if (definition == null || slot == null) return false;
        var weapon = definition.getCombatWeapon(slotIndex);
        if (weapon == null || !weapon.isSourceSniperScopeDeclared()) return false;
        if (movementFSM != null) {
            var move = movementFSM.getCurrentState();
            if (move == MovementState.HURT || move == MovementState.KNOCKDOWN || move == MovementState.KNOCK_UP)
                return false;
        }
        if (slot.getAnimationId("snipe_loop") == null || slot.getAnimationId("snipe_fire") == null) {
            if (!level().isClientSide) CapsuleArena.LOGGER.warn(
                    "[Arena unresolved sniper binding] unit={} slot={} weapon={} source=0012.actions4/5; missing model action is not a no-scope feature",
                    getUnitId(), slotIndex, slot.getSourceWeaponId());
            return false;
        }
        return definition.getType() == dev.capsulearena.data.UnitType.PAPER && slot.getSourceProfile().rangeTypeRaw() != 1;
    }

    /** GameTest probe: the action snapshot tracking clients hold (synchronized data, not this server's FSM):
     * state, playback token, playback ANI, playback source model, playback source action. */
    public List<String> getPublishedAttackSnapshotForGameTest() {
        return List.of(entityData.get(ATTACK_FSM_STATE), entityData.get(ATTACK_PLAYBACK_TOKEN),
                entityData.get(ATTACK_PLAYBACK_ID), entityData.get(ATTACK_PLAYBACK_SOURCE_MODEL),
                entityData.get(ATTACK_PLAYBACK_SOURCE_ACTION));
    }

    /** Programmatic GameTest entry for the same held-input queue used by serverTick. */
    public void tickOriginalPrimaryAttackInputForGameTest(int currentTick) {
        queueOriginalPrimaryAttackInput();
        if (attackFSM != null) {
            attackFSM.tick(currentTick);
            attackFSM.publishCommittedState();
            syncAttackFsmSnapshot();
        }
    }

    public void setNetworkMovementControlInputs(boolean jumpHeld, boolean jumpEdge, boolean boostHeld,
                                                boolean dashHeld, boolean diveHeld, int direction) {
        applyNetworkMovementControlInputs(jumpHeld,jumpEdge,boostHeld,dashHeld,diveHeld,direction,true);
    }
    private void applyNetworkMovementControlInputs(boolean jumpHeld,boolean jumpEdge,boolean boostHeld,
            boolean dashHeld,boolean diveHeld,int direction,boolean legacyJumpAdmission){
        if (jumpEdge&&legacyJumpAdmission) {
            // Vanilla vehicle packets do not carry our enhanced-jump edge. The
            // client sends it once, only for a second jump it admitted (its +B7
            // follows the Jump FSM's air entries). Ground Space is free in
            // 0x006D6490; the second airborne press gates at 25 and consumes 15.
            if (!onGround() && boostSystem.getBoostGauge() >= 25.0f)
                boostSystem.consumeDoubleJump(sourceSecondJumpGaugeCost());
        }
        this.networkJumpInputHeld = jumpHeld;
        this.networkBoostInputHeld = boostHeld;
        this.networkDashInputHeld = dashHeld;
        this.networkDiveInputHeld = diveHeld;
        this.entityData.set(SOURCE_DIVE_INPUT_HELD, diveHeld);
        this.networkMovementDirection = Math.clamp(direction, 0, 8);
        this.networkFirstMovementDirection = this.networkMovementDirection;
    }

    /** Ordered MC-sample adapter. Several change packets in one server interval
     * must not overwrite an unconsumed pressed poll. Native ACK/deltaTime and
     * intra-MC-tick hardware timing are still separate differential gaps. */
    public void queueNetworkMovementControlInput(dev.capsulearena.network.MovementControlInputPayload input) {
        Player rider = getRiderPlayer();
        if (rider == null) return;
        acceptOrdinaryJumpDisplay(input,rider);
        if (!rider.getUUID().equals(networkMovementFrameRider)) {
            networkMovementFrames.clear();
            serverJumpGaugeBridge.reset();
            networkMovementFrameRider = rider.getUUID();
        }
        if (networkMovementFrames.size() >= 32) {
            CapsuleArena.LOGGER.warn("Movement input sample queue full; rejecting excess input for entity={}", getId());
            return;
        }
        networkMovementFrames.addLast(input);
    }

    private void consumeNetworkMovementFrame(Player rider) {
        if (networkMovementFrameRider != null && !rider.getUUID().equals(networkMovementFrameRider)) {
            networkMovementFrames.clear();
            serverJumpGaugeBridge.reset();
            networkMovementFrameRider = rider.getUUID();
            setNetworkMovementControlInputs(false, false, false, false, false, 0);
        }
        var input = networkMovementFrames.pollFirst();
        if (input == null) return;
        applyNetworkMovementControlInputs(input.jumpHeld(), input.jumpEdge(), input.boostHeld(),
                input.dashHeld(), input.diveHeld(), input.direction(),!input.jumpGauge().available());
        var jumpResult=serverJumpGaugeBridge.apply(input.jumpGauge(),getUnitId(),getCombatActionSequence(),
                input.jumpHeld(),input.diveHeld(),serverJumpGaugeContextEligible(),boostSystem.getBoostGauge(),
                sourceSecondJumpGaugeCost() == 0);
        serverJumpGaugeDisposition=jumpResult.disposition();
        if(jumpResult.accepted()&&input.jumpGauge().phase()==dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.GROUND_START)
            beginSourceJumpAction(rider);
        if (jumpResult.accepted() && input.jumpGauge().phase()
                == dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.SECOND_START) {
            serverJumpAdmissionCost=jumpResult.admissionCost();boostSystem.consumeDoubleJump(serverJumpAdmissionCost);
        }
        networkFirstMovementDirection = input.firstDirection();
        if (Boolean.getBoolean("capsulearena.tests.enabled") && input.firstDirection() != input.direction())
            CapsuleArena.LOGGER.info("[Arena directional substep packet] entity={} tick={} first={} held={}",
                    getId(), tickCount, input.firstDirection(), input.direction());
    }

    public InputState getFirstSourceMovementInputSnapshot() {
        return level().isClientSide ? clientFirstSourceMovementInput : serverFirstSourceMovementInput;
    }

    /** Local pilot reads physical V immediately; remote clients consume server replication. */
    public boolean isSourceDiveInputHeld() {
        if (level().isClientSide && isControlledByLocalInstance()) {
            return isDiveKeyDown();
        }
        return entityData.get(SOURCE_DIVE_INPUT_HELD);
    }

    /** Raw synchronized carrier used by end-to-end tests without local-input substitution. */
    public boolean getServerSyncedSourceDiveInputHeld() {
        return entityData.get(SOURCE_DIVE_INPUT_HELD);
    }

    /** Server-side Space carrier after applying the independent DiveControl hold. */
    private float sourceSecondJumpGaugeCost() {
        boolean rush = level().isClientSide ? getSyncedAttackFsmState() == AttackState.SPECIAL_RUSH_COMBO
                : attackFSM != null && attackFSM.sourceBc8() != 0;
        return sourceCustomGaugeInputs.customFeatures().query(15) == SourceGaugeRuntime.Truth.YES || rush
                ? 0 : BoostSystem.DOUBLE_JUMP_COST;
    }

    public boolean isEffectiveNetworkSourceJumpInputHeld() {
        return networkJumpInputHeld && !networkDiveInputHeld;
    }

    /** Detailed server-authoritative combat phase replicated for animation and E2E checks. */
    public AttackState getSyncedAttackFsmState() {
        if (!level().isClientSide && attackFSM != null) {
            return attackFSM.getCurrentState();
        }
        try {
            return AttackState.valueOf(entityData.get(ATTACK_FSM_STATE));
        } catch (IllegalArgumentException ignored) {
            return AttackState.IDLE;
        }
    }

    public boolean isSourceSwordLightPlaying() {
        return getSourceSwordLightControls().anyPlaying();
    }

    public dev.capsulearena.combat.SourceSwordLightSlots.View getSourceSwordLightControls() {
        if (!level().isClientSide) return sourceSwordLightSlots.snapshot();
        String wire = entityData.get(SOURCE_SWORD_LIGHT_CONTROLS);
        if (!wire.equals(sourceSwordLightWireCache)) {
            sourceSwordLightClientView = dev.capsulearena.combat.SourceSwordLightSlots.View.decode(wire);
            sourceSwordLightWireCache = wire;
        }
        return sourceSwordLightClientView;
    }

    public int getSourceScriptPostSequenceTicksRemaining() {
        return !level().isClientSide && attackFSM != null
                ? attackFSM.getActiveScriptPostSequenceTicksRemaining()
                : entityData.get(SOURCE_SCRIPT_POST_TICKS);
    }
    public dev.capsulearena.combat.SourceCinematicTimeline.ClockSnapshot getSourceCinematicClock(){
        return dev.capsulearena.combat.SourceCinematicTimeline.ClockSnapshot.decode(entityData.get(SOURCE_CINEMATIC_CLOCK));
    }

    public String getSourceWeaponNodeScript() { return entityData.get(SOURCE_WEAPON_NODE_SCRIPT); }

    public float getSyncedSourceShieldCurrent() {
        return !level().isClientSide && attackFSM != null
                ? attackFSM.getGuardSystem().getGuardHp()
                : entityData.get(SOURCE_SHIELD_CURRENT);
    }

    public float getSyncedSourceShieldMax() {
        return !level().isClientSide && attackFSM != null
                ? attackFSM.getGuardSystem().getMaxGuardHp()
                : entityData.get(SOURCE_SHIELD_MAX);
    }

    private byte computeAttackRuntimeFlags() {
        int attackFlags = attackFSM != null && attackFSM.ownsRawActionClock() ? ATTACK_RAW_CLOCK_OWNED : 0;
        if (attackFSM != null && attackFSM.isSniperPrepared()) attackFlags |= SNIPER_PREPARED;
        if (sourcePrimaryShieldCrashed) attackFlags |= PRIMARY_SHIELD_CRASHED;
        if (sourceAlternateShieldCrashed) attackFlags |= ALTERNATE_SHIELD_CRASHED;
        attackFlags |= (sourceShieldCrashSequence & SHIELD_CRASH_SEQ_MASK) << SHIELD_CRASH_SEQ_SHIFT;
        return (byte) attackFlags;
    }

    private void syncAttackRuntimeFlags() {
        if (!level().isClientSide) {
            entityData.set(ATTACK_RUNTIME_FLAGS, computeAttackRuntimeFlags());
        }
    }

    public boolean isSourcePrimaryShieldCrashed() {
        return !level().isClientSide
                ? sourcePrimaryShieldCrashed
                : (entityData.get(ATTACK_RUNTIME_FLAGS) & PRIMARY_SHIELD_CRASHED) != 0;
    }
    public boolean isSourceAlternateShieldCrashed() {
        return !level().isClientSide
                ? sourceAlternateShieldCrashed
                : (entityData.get(ATTACK_RUNTIME_FLAGS) & ALTERNATE_SHIELD_CRASHED) != 0;
    }
    public boolean isActiveFormShieldCrashed() {
        return isSourceAlternateCombatMode() ? isSourceAlternateShieldCrashed() : isSourcePrimaryShieldCrashed();
    }
    public int getSourceShieldCrashSequence() {
        return !level().isClientSide
                ? (sourceShieldCrashSequence & SHIELD_CRASH_SEQ_MASK)
                : (((entityData.get(ATTACK_RUNTIME_FLAGS) & 0xFF) >>> SHIELD_CRASH_SEQ_SHIFT) & SHIELD_CRASH_SEQ_MASK);
    }

    public int getCombatComboIndex() {
        if (!level().isClientSide && attackFSM != null) {
            return attackFSM.getComboTracker().getCurrentCombo();
        }
        return entityData.get(ATTACK_COMBO_INDEX);
    }

    public int getCombatActiveSlot() {
        if (!level().isClientSide && attackFSM != null) {
            return attackFSM.getActiveSlot();
        }
        return entityData.get(ATTACK_ACTIVE_SLOT);
    }

    /** Current-client weapon animation rate for the synchronized combat action. */
    public float getSourceCombatAnimationPlaybackRate() {
        float rate = !level().isClientSide && attackFSM != null
                ? attackFSM.getActivePlaybackRate()
                : Float.intBitsToFloat(entityData.get(ATTACK_LOGICAL_RATE_BITS));
        return Float.isFinite(rate) && rate > 0.0f ? rate : 1.0f;
    }
    public float getSourceCombatPlaybackRate() {
        float rate = !level().isClientSide && attackFSM != null
                ? attackFSM.getPlaybackRate()
                : Float.intBitsToFloat(entityData.get(ATTACK_PLAYBACK_RATE_BITS));
        return Float.isFinite(rate) && rate >= 0.0f ? rate : 1.0f;
    }
    public float getSourceCombatPlaybackEntryRate() {
        float rate = !level().isClientSide && attackFSM != null
                ? attackFSM.getPlaybackEntryRate()
                : Float.intBitsToFloat(entityData.get(ATTACK_PLAYBACK_ENTRY_RATE_BITS));
        return Float.isFinite(rate) && rate > 0.0f ? rate : 1.0f;
    }
    public boolean isSourceRawActionClockOwned(){
        return !level().isClientSide && attackFSM != null ? attackFSM.ownsRawActionClock()
                : (entityData.get(ATTACK_RUNTIME_FLAGS) & ATTACK_RAW_CLOCK_OWNED) != 0;
    }

    public boolean isSyncedSniperPrepared() {
        return (entityData.get(ATTACK_RUNTIME_FLAGS) & SNIPER_PREPARED) != 0;
    }
    public float getSourceCombatPlaybackCachedRate() {
        float rate = !level().isClientSide && attackFSM != null
                ? attackFSM.getRawPlaybackCachedRate()
                : Float.intBitsToFloat(entityData.get(ATTACK_PLAYBACK_CACHED_RATE_BITS));
        return Float.isFinite(rate) && rate > 0.0f ? rate : getSourceCombatPlaybackEntryRate();
    }
    public float getSourceCombatPlaybackFrame() {
        float frame = !level().isClientSide && attackFSM != null
                ? attackFSM.getRawPlaybackFrame()
                : Float.intBitsToFloat(entityData.get(ATTACK_PLAYBACK_FRAME_BITS));
        return Float.isFinite(frame) && frame >= 0.0f ? frame : 0.0f;
    }
    public int getSourceCombatPlaybackWriterSerial() {
        return !level().isClientSide && attackFSM != null
                ? attackFSM.getRawPlaybackWriterSerial()
                : entityData.get(ATTACK_PLAYBACK_WRITER_SERIAL);
    }
    public dev.capsulearena.combat.SourceOwnerAxisMotionCursor.Snapshot
            getReplicatedSourcePlaybackSnapshot() {
        int sourceUpdate = getReplicatedCombatAnimationSourceUpdates();
        if (sourceUpdate < 0) return null;
        return dev.capsulearena.combat.SourceOwnerAxisMotionCursor.Snapshot.unpacked(
                sourceUpdate, getSourceCombatPlaybackFrame(),
                getSourceCombatPlaybackRate(), getSourceCombatPlaybackCachedRate(),
                !level().isClientSide && attackFSM != null
                        ? attackFSM.getRawPlaybackStopState()
                        : entityData.get(ATTACK_PLAYBACK_STOP_STATE),
                getSourceCombatPlaybackWriterSerial());
    }

    public int getCombatActionSequence() {
        return entityData.get(ATTACK_ACTION_SEQUENCE);
    }
    public int getCombatPlaybackSequence() {
        return entityData.get(ATTACK_PLAYBACK_SEQUENCE);
    }

    public int getSyncedMeleeContinuationTicks() {
        return entityData.get(ATTACK_MELEE_CONTINUATION_TICKS);
    }

    // =========================================================================
    // FSM ↔ legacy state mapping helpers
    // =========================================================================

    /**
     * Shared priority resolver for client-predicted and server-replicated movement states.
     * Non-WAIT/RUN FSM states win over physics-derived airborne and walking phases.
     */
    private int deriveMovementState(
            boolean movingHorizontally,
            boolean onGround,
            boolean dashActive,
            boolean hovering,
            boolean inFlight,
            boolean jumpActive,
            boolean landingActive,
            @Nullable MovementState fsmState
    ) {
        if (fsmState != null && fsmState != MovementState.WAIT && fsmState != MovementState.RUN) {
            return mapFsmStateToLegacy(fsmState);
        }
        if (dashActive && movingHorizontally) {
            return STATE_DASH;
        }
        if (jumpActive && !onGround) {
            return STATE_JUMP;
        }
        if (inFlight && !onGround) {
            return STATE_FLIGHT;
        }
        if (hovering && !onGround) {
            return STATE_HOVER;
        }
        if (!onGround) {
            return STATE_AIRBORNE;
        }
        if (landingActive) {
            return STATE_LANDING;
        }
        if (movingHorizontally) {
            return STATE_WALK;
        }
        return STATE_IDLE;
    }

    /**
     * Maps a {@link MovementState} enum value to the legacy STATE_* int constants
     * used by the animation/VFX system and synched data.
     */
    private int mapFsmStateToLegacy(MovementState state) {
        return switch (state) {
            case WAIT                -> STATE_IDLE;
            case RUN                 -> STATE_WALK;
            case BOOST_START, BOOST_DASH, BOOST_END, SUPER_BOOST -> STATE_DASH;
            case THRUST_START, THRUST_DASH, THRUST_END -> STATE_DASH;
            case DASH                -> STATE_DASH;
            case TRANSFORM          -> STATE_TRANSFORM;
            case TRANSFORM_RECOVERY -> STATE_IDLE;
            case HURT                -> STATE_HURT;
            case KNOCKDOWN, KNOCK_UP, KNOCKDOWN_RECOVERY -> STATE_KNOCKDOWN;
            case DEATH               -> STATE_IDLE;
            case TAG_WAIT, APPEAR, BURROW, HIDE -> STATE_IDLE;
            case UNKNOWN             -> STATE_IDLE;
        };
    }

    private static boolean isSustainedBoostState(MovementState state) {
        return state == MovementState.BOOST_START
                || state == MovementState.BOOST_DASH
                || state == MovementState.THRUST_START
                || state == MovementState.THRUST_DASH;
    }

    /**
     * Maps an {@link AttackState} enum value to the legacy ATTACK_* int constants
     * used by the synched data and animation system.
     */
    private int mapAttackFsmStateToLegacy(AttackState state) {
        return switch (state) {
            case LOCK_ON, MELEE_TRACKING, MELEE_ATTACK, MELEE_RECOVERY,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO       -> ATTACK_MELEE;
            case RANGE_ATTACK, RANGE_RECOVERY, SNIPING,
                 SNIPER_ATTACK, SPECIAL_RANGED_ATTACK,
                 SPECIAL_RANGED_COMBO                            -> ATTACK_RANGED;
            case SPECIAL_ATTACK, SPECIAL_RECOVERY,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO,
                 SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO        -> ATTACK_HEAVY;
            case FUNNEL_DEPLOY, FUNNEL_READY, FUNNEL_RECALL     -> ATTACK_RANGED;
            case GUARD_START, GUARDING, GUARD_END, GUARD_REACT  -> ATTACK_NONE;
            case HURT_FLINCH, KNOCKDOWN, STUNNED, SPECIAL_HURT  -> ATTACK_NONE;
            case WEAPON_CHANGE                                   -> ATTACK_NONE;
            case IDLE                                            -> ATTACK_NONE;
        };
    }
}
