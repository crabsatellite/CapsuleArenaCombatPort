package dev.capsulearena.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.combat.ProjectileSubWeaponProfile;
import dev.capsulearena.combat.ArenaCombatSpatialAdapter;
import dev.capsulearena.combat.ArenaTimebase;
import dev.capsulearena.combat.SourceHomingSteering;
import dev.capsulearena.combat.SourceNamedMissileProfile;
import dev.capsulearena.combat.SourceBlockHitResult;
import dev.capsulearena.combat.SourceFangActorProfile;
import dev.capsulearena.combat.SourceFangSteering;
import dev.capsulearena.combat.SourceFangSurfaceContactRuntime;
import dev.capsulearena.combat.SourceFunnelActorProfile;
import dev.capsulearena.combat.SourceFunnelLinkedTargetRuntime;
import dev.capsulearena.combat.SourceFunnelStealRuntime;
import dev.capsulearena.combat.SourceFakeFunnelSpecialRegistry;
import org.jetbrains.annotations.Nullable;
import dev.capsulearena.combat.SourceFunnelMotion;
import dev.capsulearena.combat.SourceFunnelState;
import dev.capsulearena.combat.SourceHitReactionProfile;
import dev.capsulearena.combat.SourceMeleeCollision;
import dev.capsulearena.combat.SourceProjectileCollision;
import dev.capsulearena.combat.SourceProjectileVisualPlan;
import dev.capsulearena.combat.SourceSplitMissileDeployment;
import dev.capsulearena.combat.SourceTraceEffectOverrideRegistry;
import dev.capsulearena.combat.WeaponSlot;
import dev.capsulearena.combat.SourceWeaponBank;
import dev.capsulearena.data.ArenaStatAdapter;
import dev.capsulearena.data.SourceSwordLightProfile;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModSounds;
import dev.capsulearena.animation.obs.ObsEventProcessor;

import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;

/**
 * Server-authored original delivery envelope.
 *
 * <p>Zero-speed beam/hitscan weapons retain an immutable start/end pair for the
 * one-shot source trace ZFX and independent endpoint/decal effects; they do not
 * expose an invented persistent beam segment. Moving delivery is source-classified:
 * default factory-type {@code 0x15}
 * {@code CMissile} projectiles keep a fixed no-gravity direction, while explicit
 * source factory/actor families may steer or split. Lua names do not authorize
 * owner return. Exact timebase, lifetime, and width
 * conversion remain original-client differential items.</p>
 */
public final class ArenaProjectileEntity extends Projectile {
    /** CMissile+0x9F0 contact auto-destruct counter. */
    public static final int SOURCE_CONTACT_AUTO_DESTRUCT_UPDATES = 30;
    public static final int SOURCE_CONTACT_LINGER_TICKS =
            ArenaTimebase.sourceTicksToMinecraftTicks(
                    SOURCE_CONTACT_AUTO_DESTRUCT_UPDATES);
    /** Transport retention, not native ray duration. A one-tick entity can
     * spawn and disappear before tracking sends it. Free ZFX keep their own
     * authored lifetime after this carrier is removed. */
    public static final int RAY_TRANSPORT_RETENTION_TICKS = 10;
    private int clientRenderedFrames;
    private long clientSourceModelDrawCount;
    private float clientLastSubmittedModelScale=Float.NaN;
    private int clientMuzzleEffectId = -1;
    private int clientImpactEffectId = -1;
    private int clientTraceEffectSequence;
    private boolean sourceCinematicVisualOnly;
    public boolean isSourceCinematicVisualOnly(){return sourceCinematicVisualOnly;}
    /** Client-scene type22 object. No server spawn, ordinary collision,
     * hit packets, ray/decal producers or vanilla motion/lifetime tick. */
    public void configureSourceCinematicVisual(UnitEntity owner,WeaponSlot slot,Vec3 start,Vec3 forward,Vec3 up){
        if(!level().isClientSide)throw new IllegalStateException("source cinematic presentation is client scene owned");
        var raw=slot.getSourceProfile();var model=dev.capsulearena.combat.SourceMissileModelProfile.forWeapon(slot.getSourceWeaponId());
        if(model==null)throw new IllegalStateException("missing exact type22 constructor profile");
        sourceCinematicVisualOnly=true;setOwner(owner);setPos(start);noPhysics=true;
        configureSourceIdentity(slot.getSourceWeaponId(),slot.getHitType(),WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE,
                0,0,0,0,0,0,0,0,"","","",0,model.modelPath(),model.event3ScaleRaw(),raw.projectileTexturePath(),
                raw.projectileVisualScaleRaw(),raw.projectileVisualLifetimeMsRaw(),raw.projectileVisualFlag42Raw(),raw.projectileVisualFlag43Raw());
        entityData.set(MOVING,true);entityData.set(SOURCE_VISUAL_ONLY,true);entityData.set(IMPACT_SCALE_RAW,raw.projectileScaleRaw());
        publishSourceModelBasis(forward,up);setDeltaMovement(Vec3.ZERO);updateMovingEndpoint(forward);
    }
    public void advanceSourceCinematicVisual(Vec3 point){
        if(!sourceCinematicVisualOnly||!level().isClientSide)throw new IllegalStateException("unowned source cinematic visual");
        setPos(point); // ClientLevel owns old-position and20Hz entity tickCount.
        updateMovingEndpoint(getSourceModelForward());
    }
    private long mcActorContactOrdinal;
    private long mcActorShotOrdinal;
    private long mcOrdinaryContactOrdinal;
    // Server-side authority captured from the real recipient, independent of
    // numeric entity IDs and retained even while that entity is unloaded.
    private java.util.UUID mcOrdinaryRecipientUuid;
    private static final EntityDataAccessor<String> MC_ORDINARY_SHOT_KEY=SynchedEntityData.defineId(ArenaProjectileEntity.class,EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> MC_ORDINARY_CONTACT_KEY=SynchedEntityData.defineId(ArenaProjectileEntity.class,EntityDataSerializers.STRING);
    public dev.capsulearena.combat.OrdinaryShotKey getOrdinaryShotKey(){return dev.capsulearena.combat.OrdinaryShotKey.decode(entityData.get(MC_ORDINARY_SHOT_KEY));}
    public dev.capsulearena.combat.OrdinaryContactKey getOrdinaryContactKey(){return dev.capsulearena.combat.OrdinaryContactKey.decode(entityData.get(MC_ORDINARY_CONTACT_KEY));}
    public dev.capsulearena.combat.ContactIdentity getPresentationContactKey(){
        var ordinary=getOrdinaryContactKey();return ordinary!=null?ordinary:getActorContactKey();
    }
    public void setOrdinaryShotKey(dev.capsulearena.combat.OrdinaryShotKey key){
        if(level().isClientSide)throw new IllegalStateException("server owns ordinary release identity");
        if(key==null)return;
        var before=getOrdinaryShotKey();
        if(key.weaponId()!=getSourceWeaponId()||(before!=null&&!before.equals(key)))
            throw new IllegalArgumentException("ordinary release identity differs from factory");
        validateOrdinaryCarrier(key);
        entityData.set(MC_ORDINARY_SHOT_KEY,key.encode());
    }
    public void setOrdinaryContactKey(dev.capsulearena.combat.OrdinaryContactKey key,net.minecraft.world.entity.LivingEntity recipient){
        if(level().isClientSide)throw new IllegalStateException("server owns ordinary contact identity");
        if(key==null)return;
        var before=getOrdinaryContactKey();
        if(recipient==null||recipient.level()!=level()||!key.targetUuid().equals(recipient.getUUID())
                ||before!=null&&!before.equals(key)||mcOrdinaryRecipientUuid!=null&&!mcOrdinaryRecipientUuid.equals(recipient.getUUID()))
            throw new IllegalArgumentException("ordinary contact recipient is immutable");
        if(isSourceVisualOnly())throw new IllegalArgumentException("visual-only member cannot own a living contact");
        setOrdinaryShotKey(key.shot());
        mcOrdinaryRecipientUuid=recipient.getUUID();
        entityData.set(MC_ORDINARY_CONTACT_KEY,key.encode());
        mcOrdinaryContactOrdinal=Math.max(mcOrdinaryContactOrdinal,key.ordinal());
        observeImpactEvent("server-contact-carrier-bound");
    }
    private dev.capsulearena.combat.OrdinaryContactKey beginOrdinaryContact(net.minecraft.world.entity.LivingEntity target){
        var shot=getOrdinaryShotKey();
        if(level().isClientSide||shot==null||isSourceVisualOnly())return null;
        mcOrdinaryContactOrdinal=Math.incrementExact(mcOrdinaryContactOrdinal);
        return new dev.capsulearena.combat.OrdinaryContactKey(shot,mcOrdinaryContactOrdinal,target.getUUID());
    }
    private static boolean incompatibleOrdinaryFamily(WeaponDeliveryKind kind){
        return kind==WeaponDeliveryKind.FUNNEL||kind==WeaponDeliveryKind.REMOTE_MELEE
                ||kind==WeaponDeliveryKind.SPECIAL_MELEE||kind==WeaponDeliveryKind.SPECIAL_RANGED
                ||kind==WeaponDeliveryKind.SPECIAL_MAP_WEAPON||kind==WeaponDeliveryKind.SPECIAL_RUSH;
    }
    private void validateOrdinaryCarrier(dev.capsulearena.combat.OrdinaryShotKey shot){
        if(isSourceCombatItemProjectile()||getSourceActorOriginVersion()!=0||isSourceFakeFunnelProxy()
                ||getActorContactKey()!=null||getActorTraceContactKey()!=null||getActorShotKey()!=null
                ||sourceRangedSpecialControl||sourceCinematicVisualOnly||isSourceMapTrace()||incompatibleOrdinaryFamily(getDeliveryKind()))
            throw new IllegalArgumentException("ordinary identity cannot override another producer family");
        if(shot.weaponId()!=getSourceWeaponId()||(getOwner()!=null&&!shot.ownerUuid().equals(getOwner().getUUID())))
            throw new IllegalArgumentException("ordinary carrier owner/weapon differs");
        if(isSourceMultiFactory()!=(shot.origin()==dev.capsulearena.combat.OrdinaryShotKey.Origin.MULTI))
            throw new IllegalArgumentException("ordinary Multi factory origin differs");
        if(!isImpactOnly()&&shot.origin()!=dev.capsulearena.combat.OrdinaryShotKey.Origin.MULTI
                &&(shot.origin()!=dev.capsulearena.combat.OrdinaryShotKey.Origin.DELIVERY||!shot.releaseUuid().equals(getUUID())))
            throw new IllegalArgumentException("ordinary delivery UUID differs from its actual factory");
    }
    private static final EntityDataAccessor<String> MC_ACTOR_SHOT_KEY=SynchedEntityData.defineId(ArenaProjectileEntity.class,EntityDataSerializers.STRING);
    public dev.capsulearena.combat.ActorShotKey getActorShotKey(){return dev.capsulearena.combat.ActorShotKey.decode(entityData.get(MC_ACTOR_SHOT_KEY));}
    private dev.capsulearena.combat.ActorShotKey beginActorShot(){
        mcActorShotOrdinal=Math.incrementExact(mcActorShotOrdinal);
        return new dev.capsulearena.combat.ActorShotKey(getUUID(),mcActorShotOrdinal,getSourceWeaponId());
    }
    private static final EntityDataAccessor<String> MC_ACTOR_CONTACT_KEY=SynchedEntityData.defineId(ArenaProjectileEntity.class,EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> MC_ACTOR_TRACE_KEY=SynchedEntityData.defineId(ArenaProjectileEntity.class,EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> CONTINUING_RAY_IMPACT=SynchedEntityData.defineId(ArenaProjectileEntity.class,EntityDataSerializers.BOOLEAN);
    public boolean isContinuingRayImpact(){return entityData.get(CONTINUING_RAY_IMPACT);}
    private dev.capsulearena.combat.ActorContactKey beginActorContact(net.minecraft.world.entity.LivingEntity target){
        if(level().isClientSide||isSourceCombatItemProjectile()||entityData.get(FAKE_FUNNEL_PROXY)
                ||(getDeliveryKind()!=WeaponDeliveryKind.FUNNEL&&getDeliveryKind()!=WeaponDeliveryKind.REMOTE_MELEE))return null;
        mcActorContactOrdinal=Math.incrementExact(mcActorContactOrdinal);
        return new dev.capsulearena.combat.ActorContactKey(getUUID(),mcActorContactOrdinal,target.getUUID(),getSourceWeaponId());
    }
    public long getMcActorContactOrdinal(){return mcActorContactOrdinal;}
    public dev.capsulearena.combat.ActorContactKey getActorContactKey(){return dev.capsulearena.combat.ActorContactKey.decode(entityData.get(MC_ACTOR_CONTACT_KEY));}
    public dev.capsulearena.combat.ActorContactKey getActorTraceContactKey(){return dev.capsulearena.combat.ActorContactKey.decode(entityData.get(MC_ACTOR_TRACE_KEY));}
    public void setActorContactKey(dev.capsulearena.combat.ActorContactKey key){
        if(level().isClientSide)throw new IllegalStateException("server owns MC actor contact identity");
        if(key!=null&&getOrdinaryShotKey()!=null)throw new IllegalArgumentException("actor contact cannot override ordinary producer");
        entityData.set(MC_ACTOR_CONTACT_KEY,key==null?"":key.encode());
    }
    private int clientMapTraceCreateCount;
    /** Client only: the segment the renderer last drew this map trace along. */
    private Vec3 clientMapTraceStart, clientMapTraceEnd;
    private static final EntityDataAccessor<Boolean> MAP_TRACE_CARRIER =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> MULTI_FACTORY =
            SynchedEntityData.defineId(ArenaProjectileEntity.class,EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SOURCE_VISUAL_ONLY =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SOURCE_ATTACK_MEMBER =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);

    private static final EntityDataAccessor<Float> END_X =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    // AddEntity/SetEntityMotion encode each component as a short clamped to 3.9.
    // Source-world projectiles exceed that; use one atomic float vector instead.
    private static final EntityDataAccessor<Vector3f> SOURCE_MOTION =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Boolean> SOURCE_MOTION_READY =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Vector3f> SOURCE_MODEL_FORWARD =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3f> SOURCE_MODEL_SECONDARY =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3f> SOURCE_FANG_MODEL_RIGHT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Boolean> SOURCE_MODEL_BASIS_READY =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> END_Y =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> END_Z =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    /** Integer world anchor keeps sub-block trace offsets precise at large coordinates. */
    private static final EntityDataAccessor<Integer> TRACE_ANCHOR_X =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> TRACE_ANCHOR_Y =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> TRACE_ANCHOR_Z =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> TRACE_START_X =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TRACE_START_Y =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TRACE_START_Z =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TRACE_END_X =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TRACE_END_Y =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TRACE_END_Z =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    /** One-shot trace publication sequence; zero means no source trace event yet. */
    private static final EntityDataAccessor<Integer> TRACE_SEQUENCE =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    /** Real MC voxel contact adapter; ordinary 40B5F0 and Funnel's inline
     * 6444AF type6 producer have separate client admission gates. */
    private static final EntityDataAccessor<Boolean> RAY_TERRAIN_CONTACT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> LIFE_TICKS =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    /** Legacy save/sync field retained at zero; source visibility belongs to the trace ZFX. */
    private static final EntityDataAccessor<Integer> BEAM_SEGMENT_TICKS =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_WEAPON_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ACTOR_ORIGIN_VERSION =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ACTOR_BANK_INDEX =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ACTOR_WEAPON_SLOT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    // Packet namespaces survive flight, child creation, entity sync and saves.
    // Numeric SourceWeaponId alone is never evidence of an item origin.
    private static final EntityDataAccessor<Integer> COMBAT_ITEM_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMBAT_ITEM_ROOT_WEAPON_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMBAT_ITEM_CHILD_INDEX =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BASE_SPEED_RATE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DYNAMIC_SPEED_ADD_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> EFFECTIVE_SPEED_RATE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> HIT_TYPE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_ATTACK_STYLE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SOURCE_SPECIAL_FEATURE_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> DELIVERY_KIND =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> WIDTH =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SOURCE_COLLISION_WIDTH_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SOURCE_COLLISION_HEIGHT_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SOURCE_COLLISION_RADIUS_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> MOVING =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> SPLIT_DEPLOYING =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SPLIT_DEPLOY_SOURCE_UPDATES =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SPLIT_LAUNCHED_COUNT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> TARGET_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> MAX_TRAVEL =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> IMPACT_TARGET_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> RETURNING =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> PACKET_DAMAGE =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> KNOCKBACK_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> HURT_TYPE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STUN_BASE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STUN_FINAL_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> MUZZLE_EFFECT_PATH =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> IMPACT_EFFECT_PATH =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> TRAIL_TEXTURE_PATH =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> TRAIL_SIZE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<String> PROJECTILE_MODEL_PATH =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> PROJECTILE_SCALE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> IMPACT_SCALE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<String> PROJECTILE_TEXTURE_PATH =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> PROJECTILE_VISUAL_SCALE_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> PROJECTILE_VISUAL_LIFETIME_MS_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PROJECTILE_VISUAL_FLAG_42_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PROJECTILE_VISUAL_FLAG_43_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> IMPACT_ONLY =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> MANUAL_SNIPER_SHOT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> FANG_STATE =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FANG_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FANG_ATTACK_COUNT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FANG_CONTACT_COUNT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FANG_VISITED_STATE_MASK =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> FANG_ROLL_RADIANS =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> FANG_HOLD_POSITION =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> FUNNEL_STATE =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FUNNEL_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FUNNEL_ATTACK_COUNT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FUNNEL_CONTACT_COUNT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FUNNEL_VISITED_STATE_MASK =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    /** Current-client CFunnel+0x9FA inert/stolen bit after OBJ_MSG 0x5E. */
    private static final EntityDataAccessor<Boolean> FUNNEL_STOLEN =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> FUNNEL_ORIGINAL_OWNER_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FUNNEL_STEALING_OWNER_ID =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    /** Durable creator identity; entity ids are only presentation handles. */
    private java.util.UUID funnelOriginalOwnerUuid;
    /** CFunnel+0x9FB one-request latch, exposed as a count for deterministic tests. */
    private static final EntityDataAccessor<Integer> FUNNEL_STEAL_REQUEST_COUNT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> FAKE_FUNNEL_PROXY =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<String> FAKE_FUNNEL_SCRIPT_FILE =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> FAKE_FUNNEL_VISUAL_ATTACK_COUNT =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    /** CFunnel setup 0x00640E90 initially hides the actor model. */
    private static final EntityDataAccessor<Boolean> FUNNEL_MODEL_VISIBLE =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.BOOLEAN);
    /** CFunnel Ready entry/exit Stop/Play state for the two tale CSwordLights. */
    private static final EntityDataAccessor<String> FUNNEL_SWORD_LIGHT_CONTROLS =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> FUNNEL_SWORD_LIGHT_WIDTH_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> FUNNEL_SWORD_LIGHT_INTERPOLATION_RAW =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> FUNNEL_SWORD_LIGHT_CENTER_ARGB =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FUNNEL_SWORD_LIGHT_EDGE_ARGB =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> FUNNEL_SWORD_LIGHT_TEXTURE =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Float> FUNNEL_SWORD_LIGHT_ALPHA_DECAY =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> FUNNEL_SWORD_LIGHT_BLEND_MODE =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private float distanceTravelled;
    private float sourceRangeConsumed;
    private boolean sourceOwnerStealthTerminalProcessed;
    // Only configureMoving arms this fresh native factory operation. A saved
    // actor rejoining a level must not replay its initialization cue.
    private boolean sourceFunnelInitializationPending;
    private boolean sourceFunnelInitializationAttempted;
    private boolean damageApplied;
    private SourceHomingSteering.Profile homingProfile =
            SourceHomingSteering.fromInitializerParameters(java.util.Map.of());
    private double homingTurnRadians;
    private boolean homingMissArmed;
    private boolean homingDetached;
    private int lastHomingMissRangeRaw;
    private SourceFangSteering.Profile fangProfile =
            SourceFangSteering.fromInitializerParameters(java.util.Map.of());
    private double fangTurnRadians;
    private boolean fangMissArmed;
    private boolean fangDetached;
    private int lastFangMissRangeRaw;
    private SourceFangActorProfile fangActorProfile;
    private float fangDelayPrimaryRemainingRaw;
    private float fangDelaySecondaryRemainingRaw;
    private int fangTurnRemainingUpdates;
    private float fangForwardTravelRaw;
    private Vec3 fangWaypoint = Vec3.ZERO;
    private int fangWaypointIndex;
    private boolean fangTurnAtWaypoint;
    private boolean fangForwardGate;
    private double fangTurnOrbitRadians;
    private double fangTurnApproachRadians;
    /** Native First/Find move-before-steer bridge for the current source update. */
    private boolean fangPreMovedThisUpdate;
    private Vec3 fangPreMoveStart = Vec3.ZERO;
    private Vec3 fangPreMoveDelta = Vec3.ZERO;
    private Vec3 fangLastSteeredVelocity = Vec3.ZERO;
    private int fangPreMoveSampleCount;
    private boolean fangPreMoveUsesPreviousSteer = true;
    private Vec3 fangTelemetryPreMoveDelta = Vec3.ZERO;
    private Vec3 fangTelemetrySteeredVelocity = Vec3.ZERO;
    private Vec3 activeBlockContactUpdateStart;
    private Vec3 activeBlockContactMovement;
    private Vec3 pendingFangPostContactVelocity;
    private int movementSourceUpdates = ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK;
    private Vec3 lastSourceBlockContactNormal = Vec3.ZERO;
    private int lastSourceBlockContactFaceCount;
    private Vec3 sourceCornerContactNormal = Vec3.ZERO;
    private int maximumSourceBlockContactFaceCount;
    private SourceFunnelActorProfile funnelActorProfile;
    private dev.capsulearena.combat.SourceFunnelRayPose funnelRayPose;
    private CompoundTag pendingFunnelRayPose;
    private String funnelRayPoseFailure = "";
    private int funnelWaitPoseSourceUpdates;
    private boolean funnelDirectionLocked;
    private dev.capsulearena.combat.SourceFunnelAttackPrograms.Plan lastFunnelAttackPlan;
    private dev.capsulearena.combat.SourceRangedScriptSession.FactoryRequest currentFunnelRayFactory;
    private int funnelScriptInvocationCount,funnelRayFactoryCount;
    private boolean funnelCreatorAimCamera;
    private dev.capsulearena.combat.SourceRangedScriptSession.Vector funnelCreatorAimRight;
    private SourceFakeFunnelSpecialRegistry.Profile fakeFunnelProfile;
    private int fakeFunnelWaitRemainingSourceUpdates;
    private int fakeFunnelAttackPointRemainingSourceUpdates;
    private int funnelStateRemainingSourceUpdates;
    private int funnelShootingElapsedSourceUpdates;
    private int funnelNextAttackPoint;
    // Observation of the actual dispatch, not a second timer or a network clock.
    private int funnelLastAttackSourceUpdate = -1;
    private static final EntityDataAccessor<Integer> FUNNEL_SHOOTING_ELAPSED =
            SynchedEntityData.defineId(ArenaProjectileEntity.class, EntityDataSerializers.INT);
    private int funnelMoveElapsedSourceUpdates;
    private int funnelWaypointCount;
    private Vec3 funnelWaypoint = Vec3.ZERO;
    /** Ready preserves native+9F8 movement latch until the current berth is reached. */
    private boolean funnelReadyWaypointActive;
    /** CFunnel+9EC: setup snapshot, shared by waypoint and exclusion consumers. */
    private float funnelOrbitRadiusRaw;
    private boolean funnelOrbitRadiusInitialized;
    /** Missing birth handle, foreign entity geometry or pre-carrier NBT is an adapter. */
    private boolean funnelOrbitRadiusApproximate;
    /** CFunnel actor scene-object basis at +0x54/+0x58/+0x5C. */
    private Vec3 funnelSourceAxis = new Vec3(0.0, 0.0, 1.0);
    private int funnelAttackSoundSequence;
    private boolean funnelSecondaryTarget;
    private int funnelShootingEntryAnimateUpdates;
    /** Unversioned, missing-entry-clock saves must resolve their ORIGINAL target before migration. */
    private boolean funnelLegacyShootingTimerPending;
    private int funnelRetargetCount;
    private int funnelLinkedTargetId = -1;
    private boolean funnelLinkedTargetActive;
    private int funnelLinkActivationCount;
    private double funnelMinimumTargetDistanceRaw = Double.POSITIVE_INFINITY;
    private ProjectileSubWeaponProfile splitSubWeapon = ProjectileSubWeaponProfile.UNRESOLVED;
    private SourceSplitMissileDeployment splitDeployment =
            SourceSplitMissileDeployment.UNRESOLVED;
    private int splitSubWeaponCount;
    private int splitDiffuseRaw;
    private boolean splitMultiLockOn;
    private float splitAtTravel = Float.POSITIVE_INFINITY;
    private boolean splitSpawned;
    private final List<ClientDecalSample> clientDecalSamples = new ArrayList<>();
    /** Host contact/creation receipt, never the age of the missile in flight. */
    private int clientTerrainDecalBirthTick = -1;

    public ArenaProjectileEntity(EntityType<? extends ArenaProjectileEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    @Override
    protected boolean canHitEntity(Entity candidate) {
        // 6504A0 excludes the creator CUnit's scene-model handle for the whole
        // flight. Vanilla's leftOwner timeout would let detached homing shots
        // collide with their creator later; that is not the source gate.
        if(candidate==getOwner())return false;
        // A mounted player/mob is only Minecraft's input/session carrier.  The
        // source combat actor is the unit vehicle, so allowing the passenger
        // into the swept collision query can steal the hit before the mech.
        if (candidate.getVehicle() instanceof UnitEntity) {
            return false;
        }
        if (getOwner() instanceof UnitEntity owner) {
            if (isSourceRepairProjectile()) {
                return owner.acceptsSourceRepairContact(candidate) && super.canHitEntity(candidate);
            }
            if (!owner.acceptsSourceHitTarget(candidate)) {
                return false;
            }
        }
        return super.canHitEntity(candidate);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(MC_ACTOR_CONTACT_KEY,"");builder.define(MC_ACTOR_TRACE_KEY,"");
        builder.define(CONTINUING_RAY_IMPACT,false);
        builder.define(MC_ACTOR_SHOT_KEY,"");
        builder.define(MC_ORDINARY_SHOT_KEY,"");builder.define(MC_ORDINARY_CONTACT_KEY,"");
        builder.define(SOURCE_VISUAL_ONLY,false);builder.define(SOURCE_ATTACK_MEMBER,-1);
        builder.define(SOURCE_MOTION, new Vector3f());
        builder.define(SOURCE_MOTION_READY, false);
        builder.define(SOURCE_MODEL_FORWARD,new Vector3f());
        builder.define(SOURCE_MODEL_SECONDARY,new Vector3f());
        builder.define(SOURCE_FANG_MODEL_RIGHT,new Vector3f());
        builder.define(SOURCE_MODEL_BASIS_READY,false);
        builder.define(END_X, 0.0f);
        builder.define(END_Y, 0.0f);
        builder.define(END_Z, 0.0f);
        builder.define(TRACE_ANCHOR_X, 0);
        builder.define(TRACE_ANCHOR_Y, 0);
        builder.define(TRACE_ANCHOR_Z, 0);
        builder.define(TRACE_START_X, 0.0f);
        builder.define(TRACE_START_Y, 0.0f);
        builder.define(TRACE_START_Z, 0.0f);
        builder.define(TRACE_END_X, 0.0f);
        builder.define(TRACE_END_Y, 0.0f);
        builder.define(TRACE_END_Z, 0.0f);
        builder.define(TRACE_SEQUENCE, 0);
        builder.define(RAY_TERRAIN_CONTACT, false);
        builder.define(LIFE_TICKS, 0);
        builder.define(MAP_TRACE_CARRIER, false);
        builder.define(MULTI_FACTORY,false);
        builder.define(BEAM_SEGMENT_TICKS, 0);
        builder.define(SOURCE_WEAPON_ID, -1);
        builder.define(ACTOR_ORIGIN_VERSION, 0);
        builder.define(ACTOR_BANK_INDEX, -1);
        builder.define(ACTOR_WEAPON_SLOT, -1);
        builder.define(COMBAT_ITEM_ID, 0);
        builder.define(COMBAT_ITEM_ROOT_WEAPON_ID, 0);
        builder.define(COMBAT_ITEM_CHILD_INDEX, 0);
        builder.define(BASE_SPEED_RATE_RAW, 0);
        builder.define(DYNAMIC_SPEED_ADD_RAW, 0);
        builder.define(EFFECTIVE_SPEED_RATE_RAW, 0);
        builder.define(HIT_TYPE_RAW, -1);
        builder.define(SOURCE_ATTACK_STYLE_RAW, 0);
        builder.define(SOURCE_SPECIAL_FEATURE_ID, 0);
        builder.define(DELIVERY_KIND, WeaponDeliveryKind.UNRESOLVED.getId());
        builder.define(WIDTH, 0.08f);
        builder.define(SOURCE_COLLISION_WIDTH_RAW, 0.0f);
        builder.define(SOURCE_COLLISION_HEIGHT_RAW, 0.0f);
        builder.define(SOURCE_COLLISION_RADIUS_RAW, 0.0f);
        builder.define(MOVING, false);
        builder.define(SPLIT_DEPLOYING, false);
        builder.define(SPLIT_DEPLOY_SOURCE_UPDATES, 0);
        builder.define(SPLIT_LAUNCHED_COUNT, 0);
        builder.define(TARGET_ID, -1);
        builder.define(MAX_TRAVEL, 0.0f);
        builder.define(IMPACT_TARGET_ID, -1);
        builder.define(RETURNING, false);
        builder.define(PACKET_DAMAGE, 0.0f);
        builder.define(KNOCKBACK_RAW, 0);
        builder.define(HURT_TYPE_RAW, -1);
        builder.define(STUN_BASE_RAW, 0);
        builder.define(STUN_FINAL_RAW, 0);
        builder.define(MUZZLE_EFFECT_PATH, "");
        builder.define(IMPACT_EFFECT_PATH, "");
        builder.define(TRAIL_TEXTURE_PATH, "");
        builder.define(TRAIL_SIZE_RAW, 0.0f);
        builder.define(PROJECTILE_MODEL_PATH, "");
        builder.define(PROJECTILE_SCALE_RAW, 1.0f);
        builder.define(IMPACT_SCALE_RAW,1.0f);
        builder.define(PROJECTILE_TEXTURE_PATH, "");
        builder.define(PROJECTILE_VISUAL_SCALE_RAW, 0.0f);
        builder.define(PROJECTILE_VISUAL_LIFETIME_MS_RAW, 0);
        builder.define(PROJECTILE_VISUAL_FLAG_42_RAW, 0);
        builder.define(PROJECTILE_VISUAL_FLAG_43_RAW, 0);
        builder.define(IMPACT_ONLY, false);
        builder.define(MANUAL_SNIPER_SHOT, false);
        builder.define(FANG_STATE, SourceFangSteering.State.FIRST.sourceIndex());
        builder.define(FANG_ID, 0);
        builder.define(FANG_ATTACK_COUNT, 0);
        builder.define(FANG_CONTACT_COUNT, 0);
        builder.define(FANG_VISITED_STATE_MASK,
                1 << SourceFangSteering.State.FIRST.sourceIndex());
        builder.define(FANG_ROLL_RADIANS, 0.0f);
        builder.define(FANG_HOLD_POSITION, false);
        builder.define(FUNNEL_STATE, SourceFunnelState.INITIAL.sourceIndex());
        builder.define(FUNNEL_ID, 0);
        builder.define(FUNNEL_ATTACK_COUNT, 0);
        builder.define(FUNNEL_SHOOTING_ELAPSED, 0);
        builder.define(FUNNEL_CONTACT_COUNT, 0);
        builder.define(FUNNEL_VISITED_STATE_MASK,
                1 << SourceFunnelState.INITIAL.sourceIndex());
        builder.define(FUNNEL_STOLEN, false);
        builder.define(FUNNEL_ORIGINAL_OWNER_ID, -1);
        builder.define(FUNNEL_STEALING_OWNER_ID, -1);
        builder.define(FUNNEL_STEAL_REQUEST_COUNT, 0);
        builder.define(FAKE_FUNNEL_PROXY, false);
        builder.define(FAKE_FUNNEL_SCRIPT_FILE, "");
        builder.define(FAKE_FUNNEL_VISUAL_ATTACK_COUNT, 0);
        builder.define(FUNNEL_MODEL_VISIBLE, true);
        builder.define(FUNNEL_SWORD_LIGHT_CONTROLS,"0,0,0");
        builder.define(FUNNEL_SWORD_LIGHT_WIDTH_RAW, 0.0f);
        builder.define(FUNNEL_SWORD_LIGHT_INTERPOLATION_RAW, 10.0f);
        builder.define(FUNNEL_SWORD_LIGHT_CENTER_ARGB, 0);
        builder.define(FUNNEL_SWORD_LIGHT_EDGE_ARGB, 0);
        builder.define(FUNNEL_SWORD_LIGHT_TEXTURE, "");
        builder.define(FUNNEL_SWORD_LIGHT_ALPHA_DECAY, 0.0f);
        builder.define(FUNNEL_SWORD_LIGHT_BLEND_MODE, 0);
    }

    public void configureBeam(net.minecraft.world.entity.LivingEntity owner,
                              WeaponSlot slot, Vec3 start, Vec3 end, int targetId) {
        configureBeam(owner, slot, start, end, targetId, false);
    }

    public void configureBeam(net.minecraft.world.entity.LivingEntity owner,
                              WeaponSlot slot, Vec3 start, Vec3 end, int targetId, boolean terrainContact) {
        setOwner(owner);
        configureBeamInternal(slot, start, end);
        entityData.set(RAY_TERRAIN_CONTACT, terrainContact && targetId < 0);
        if (targetId >= 0) entityData.set(IMPACT_TARGET_ID, targetId);
    }

    public boolean hasSourceRayTerrainContact() { return entityData.get(RAY_TERRAIN_CONTACT); }
    public boolean isSourceMultiFactory(){return entityData.get(MULTI_FACTORY);}
    public void configureSourceMultiBeam(UnitEntity owner,WeaponSlot slot,Vec3 start,Vec3 end,boolean terrain,float impactScale) {
        configureBeam(owner,slot,start,end,-1,terrain);entityData.set(MULTI_FACTORY,true);entityData.set(IMPACT_SCALE_RAW,impactScale);
    }
    public void configureSourceMultiImpact(UnitEntity owner,WeaponSlot slot,Vec3 point,int target,
            Vec3 forward,Vec3 secondary,float impactScale) {
        configureImpact(owner,dev.capsulearena.combat.SourceHitReactionProfile.fromRangedSlot(slot,false),point,target,impactScale);
        entityData.set(MULTI_FACTORY,true);publishSourceModelBasis(forward,secondary);
    }

    public void configureImpact(net.minecraft.world.entity.LivingEntity owner,
                                SourceHitReactionProfile reaction, Vec3 position,
                                int targetId) {
        configureImpact(owner, reaction, position, targetId, 1.0f);
    }

    public void configureImpact(net.minecraft.world.entity.LivingEntity owner,
                                SourceHitReactionProfile reaction, Vec3 position,
                                int targetId, float sourceImpactScale) {
        if (!Float.isFinite(sourceImpactScale) || sourceImpactScale < 0)
            throw new IllegalArgumentException("invalid literal impact scale");
        setOwner(owner);
        setPos(position.x, position.y, position.z);
        configureSourceIdentity(
                reaction.sourceWeaponId(), reaction.hitType(), WeaponDeliveryKind.UNRESOLVED,
                0.0f, reaction.knockbackRaw(), reaction.hurtTypeRaw(),
                reaction.stunBaseRaw(), reaction.stunFinalRaw(), 0.0f, 0.0f, 0.0f,
                "", reaction.impactEffectPath(), "", 0.0f, "", sourceImpactScale, "",
                0.0f, 0, 0, 0);
        entityData.set(IMPACT_TARGET_ID, targetId);
        entityData.set(IMPACT_ONLY, true);
        entityData.set(LIFE_TICKS, SOURCE_CONTACT_LINGER_TICKS);
        entityData.set(END_X, (float) position.x);
        entityData.set(END_Y, (float) position.y);
        entityData.set(END_Z, (float) position.z);
        noPhysics = true;
    }

    /** 006C2370 first DELAY(1) creates one object; action clear owns destruction. */
    public void configureMapWeaponTrace(UnitEntity owner, WeaponSlot slot, Vec3 start, Vec3 end) {
        setOwner(owner);
        configureBeamInternal(slot,start,end);
        entityData.set(MAP_TRACE_CARRIER,true);
        entityData.set(MUZZLE_EFFECT_PATH,slot.getSourceProfile().muzzleEffectPath());
        entityData.set(LIFE_TICKS,1); // Not a timed ordinary shot; the owner state is the lifetime.
    }

    public void updateMapWeaponTrace(Vec3 start, Vec3 end) {
        if (level().isClientSide || !isSourceMapTrace()) return;
        setPos(start.x,start.y,start.z);
        entityData.set(END_X,(float)end.x);entityData.set(END_Y,(float)end.y);entityData.set(END_Z,(float)end.z);
        publishSourceTraceSegment(start,end);
    }

    public boolean isSourceMapTrace() {return entityData.get(MAP_TRACE_CARRIER);}
    public int getClientMapTraceCreateCount() {return clientMapTraceCreateCount;}
    public Vec3 getClientMapTraceStart() {return clientMapTraceStart;}
    public Vec3 getClientMapTraceEnd() {return clientMapTraceEnd;}
    public void setClientMapTraceSegment(Vec3 start, Vec3 end) {clientMapTraceStart = start; clientMapTraceEnd = end;}
    public void recordClientMapTraceCreated() {clientMapTraceCreateCount++;}

    private void configureBeamInternal(WeaponSlot slot, Vec3 start, Vec3 end) {
        setPos(start.x, start.y, start.z);
        entityData.set(END_X, (float) end.x);
        entityData.set(END_Y, (float) end.y);
        entityData.set(END_Z, (float) end.z);
        float sourceWidth = slot.getSourceProfile().collisionWidthRaw();
        float sourceHeight = slot.getSourceProfile().collisionHeightRaw();
        float sourceRadius = slot.getSourceProfile().collisionRadiusRaw();
        String tracePath = SourceTraceEffectOverrideRegistry.effectiveTraceEffectPath(
                slot.getSourceWeaponId(), slot.getSourceProfile().muzzleEffectPath());
        // 6958E0 uses a pending SetTraceEffect path (+0xCF4) only when the weapon's own +0xA4
        // trace path is non-empty; the effect level gate stays with the trace itself.
        String scriptedTrace = getOwner() instanceof UnitEntity unit ? unit.sourceScriptTraceEffectFor(slot) : "";
        if (!scriptedTrace.isBlank() && !slot.getSourceProfile().muzzleEffectPath().isBlank()) tracePath = scriptedTrace;
        configureSourceIdentity(
                slot.getSourceWeaponId(), slot.getHitType(), slot.getDeliveryKind(),
                slot.getDamageForCombo(0),
                slot.getSourceProfile().knockbackRaw(), slot.getSourceProfile().hurtTypeRaw(),
                slot.getSourceProfile().stunBaseRaw(), slot.getSourceProfile().stunFinalRaw(),
                sourceWidth, sourceHeight, sourceRadius,
                tracePath,
                slot.getSourceProfile().impactEffectPath(),
                slot.getSourceProfile().projectileTrailTexturePath(),
                slot.getSourceProfile().projectileTrailSizeRaw(),
                slot.getSourceProfile().projectileModelPath(),
                slot.getSourceProfile().projectileScaleRaw(),
                slot.getSourceProfile().projectileTexturePath(),
                slot.getSourceProfile().projectileVisualScaleRaw(),
                slot.getSourceProfile().projectileVisualLifetimeMsRaw(),
                slot.getSourceProfile().projectileVisualFlag42Raw(),
                slot.getSourceProfile().projectileVisualFlag43Raw());
        publishSourceTraceSegment(start, end);
        // original client 0x006958E0 creates a one-shot type-3 ZFX whose own particle
        // lifecycle controls visibility.  There is no action-window beam
        // carrier to keep alive.  This entity remains only for networking and
        // delivery only. The type-6 scene object owns its own fade tail.
        entityData.set(BEAM_SEGMENT_TICKS, 0);
        entityData.set(LIFE_TICKS, RAY_TRANSPORT_RETENTION_TICKS);
    }

    /** Publish one current-client FUN_006958E0 start/end trace event. */
    private void publishSourceTraceSegment(Vec3 start, Vec3 end) {
        publishSourceTraceSegment(start,end,null);
    }
    private void publishSourceTraceSegment(Vec3 start,Vec3 end,dev.capsulearena.combat.ActorContactKey contactKey) {
        publishSourceTraceSegment(start,end,contactKey,contactKey==null?null:new dev.capsulearena.combat.ActorShotKey(contactKey.actorUuid(),contactKey.ordinal(),contactKey.weaponId()));
    }
    private void publishSourceTraceSegment(Vec3 start,Vec3 end,dev.capsulearena.combat.ActorContactKey contactKey,dev.capsulearena.combat.ActorShotKey shotKey) {
        if (level().isClientSide || start == null || end == null
                // Funnel beams may be owned by actor OBS rather than the
                // weapon's trace-ZFX column. Still synchronize the shot segment;
                // the renderer independently skips a blank trace effect.
                || (getMuzzleEffectPath().isBlank() && getImpactEffectPath().isBlank()
                    && getDeliveryKind() != WeaponDeliveryKind.FUNNEL)
                || start.distanceToSqr(end) <= 1.0E-12) {
            return;
        }
        int anchorX = net.minecraft.util.Mth.floor(end.x);
        int anchorY = net.minecraft.util.Mth.floor(end.y);
        int anchorZ = net.minecraft.util.Mth.floor(end.z);
        entityData.set(TRACE_ANCHOR_X, anchorX);
        entityData.set(TRACE_ANCHOR_Y, anchorY);
        entityData.set(TRACE_ANCHOR_Z, anchorZ);
        entityData.set(TRACE_START_X, (float) (start.x - anchorX));
        entityData.set(TRACE_START_Y, (float) (start.y - anchorY));
        entityData.set(TRACE_START_Z, (float) (start.z - anchorZ));
        entityData.set(TRACE_END_X, (float) (end.x - anchorX));
        entityData.set(TRACE_END_Y, (float) (end.y - anchorY));
        entityData.set(TRACE_END_Z, (float) (end.z - anchorZ));
        entityData.set(TRACE_SEQUENCE, entityData.get(TRACE_SEQUENCE) + 1);
        entityData.set(MC_ACTOR_TRACE_KEY,contactKey==null?"":contactKey.encode());
        entityData.set(MC_ACTOR_SHOT_KEY,shotKey==null?"":shotKey.encode());
        if(shotKey!=null){
            var p=new dev.capsulearena.network.ActorContactTracePayload(shotKey,contactKey,getSourceTraceStart(),getSourceTraceEnd(),getMuzzleEffectPath());
            if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaActorPacketClientTrace.serverTrace(p,this);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntity(this,p);
        }
    }

    public void configureMoving(net.minecraft.world.entity.LivingEntity owner,
                                WeaponSlot slot, Vec3 start, Vec3 direction,
                                int targetId) {
        configureMoving(owner, slot, start, direction, targetId, slot.range);
    }

    public void configureMoving(net.minecraft.world.entity.LivingEntity owner,
                                WeaponSlot slot, Vec3 start, Vec3 direction,
                                int targetId, float maxTravel) {
        configureMoving(owner,slot,start,direction,targetId,maxTravel,null);
    }

    public void configureMoving(net.minecraft.world.entity.LivingEntity owner,
                                WeaponSlot slot,Vec3 start,Vec3 direction,
                                int targetId,float maxTravel,Vec3 secondary) {
        setOwner(owner);
        setPos(start.x, start.y, start.z);
        if (SourceWeaponBank.isNormalActor(slot)) {
            SourceWeaponBank.ActorOrigin origin = owner instanceof UnitEntity machine
                    && machine.getAttackFSM() != null
                    ? machine.getAttackFSM().getWeaponBank().actorOrigin(slot) : null;
            entityData.set(ACTOR_ORIGIN_VERSION, 1);
            entityData.set(ACTOR_BANK_INDEX, origin != null ? origin.bankIndex() : -1);
            entityData.set(ACTOR_WEAPON_SLOT, origin != null ? origin.slot() : -1);
        }
        float sourceWidth = slot.getSourceProfile().collisionWidthRaw();
        float sourceHeight = slot.getSourceProfile().collisionHeightRaw();
        float sourceRadius = slot.getSourceProfile().collisionRadiusRaw();
        configureSourceIdentity(
                slot.getSourceWeaponId(), slot.getHitType(), slot.getDeliveryKind(),
                slot.getDamageForCombo(0),
                slot.getSourceProfile().knockbackRaw(), slot.getSourceProfile().hurtTypeRaw(),
                slot.getSourceProfile().stunBaseRaw(), slot.getSourceProfile().stunFinalRaw(),
                sourceWidth, sourceHeight, sourceRadius,
                SourceTraceEffectOverrideRegistry.effectiveTraceEffectPath(
                        slot.getSourceWeaponId(),
                        slot.getSourceProfile().muzzleEffectPath()),
                slot.getSourceProfile().impactEffectPath(),
                slot.getSourceProfile().projectileTrailTexturePath(),
                slot.getSourceProfile().projectileTrailSizeRaw(),
                slot.getSourceProfile().projectileModelPath(),
                slot.getSourceProfile().projectileScaleRaw(),
                slot.getSourceProfile().projectileTexturePath(),
                slot.getSourceProfile().projectileVisualScaleRaw(),
                slot.getSourceProfile().projectileVisualLifetimeMsRaw(),
                slot.getSourceProfile().projectileVisualFlag42Raw(),
                slot.getSourceProfile().projectileVisualFlag43Raw());
        entityData.set(SOURCE_ATTACK_STYLE_RAW, slot.getSourceProfile().attackStyleRaw());
        entityData.set(SOURCE_SPECIAL_FEATURE_ID, slot.getSourceProfile().specialFeatureId());
        int speedAddRaw = sourceProjectileSpeedAddRaw(
                owner, slot.getSourceProfile().attackStyleRaw(),
                slot.getSourceProfile().rangeTypeRaw());
        if (!SourceWeaponBank.isNormalActor(slot)) {
            applySourceMissileModelProfile(slot.getSourceWeaponId());
        }
        configureMovingFlight(direction, targetId, maxTravel,
                slot.getSourceProfile().speedRateRaw(), speedAddRaw);
        if(secondary!=null && hasSourceOrdinaryModelBasis())
            publishSourceModelBasis(getSourceModelForward(),secondary);
        homingProfile = SourceHomingSteering.fromInitializerParameters(
                slot.getSourceProfile().projectileInitializerParameters());
        fangProfile = SourceFangSteering.fromInitializerParameters(
                slot.getSourceProfile().projectileInitializerParameters());
        if (slot.getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE) {
            configureSourceFangProfile(slot.getSourceWeaponId(), direction, targetId);
        }
        if (slot.getDeliveryKind() == WeaponDeliveryKind.FUNNEL) {
            configureSourceFunnelProfile(slot.getSourceWeaponId(), direction, targetId);
        }
        if (slot.getDeliveryKind() == WeaponDeliveryKind.SPLIT_MISSILE) {
            var splitParams = slot.getSourceProfile().projectileInitializerParameters();
            splitSubWeapon = slot.getSourceProfile().projectileSubWeapon();
            splitSubWeaponCount = initializerInt(slot, "SetSubWeaponNum");
            splitDiffuseRaw = initializerDiffuseRaw(splitParams);
            splitMultiLockOn = initializerInt(splitParams, "SetHomingMode") != 0
                    || initializerInt(splitParams, "SetMultLockOnFlag") != 0;
            splitDeployment = dev.capsulearena.combat.SourceSplitMissileRuntime.resolveDeployment(
                    slot.getSourceProfile().projectileModelPath(), splitSubWeaponCount);
            int maxLengthRaw = initializerInt(slot, "SetMaxLength");
            if (maxLengthRaw > 0) {
                splitAtTravel = ArenaCombatSpatialAdapter.toMinecraftRange(maxLengthRaw);
            } else {
                CapsuleArena.LOGGER.error(
                        "[Arena projectile] split source profile unresolved weapon={} sub={} count={} maxLengthRaw={}",
                        slot.getSourceWeaponId(), splitSubWeapon.weaponId(),
                        splitSubWeaponCount, maxLengthRaw);
            }
        }
        if (owner instanceof UnitEntity machine)
            dev.capsulearena.test.ArenaLaunchDirectionClientChecks.observe(machine,this);
        sourceFunnelInitializationPending=getDeliveryKind()==WeaponDeliveryKind.FUNNEL;
        CapsuleArena.LOGGER.info(
                "[Arena projectile] launch entity={} weapon={} delivery={} target={} start={} velocity={} life={}",
                getId(), getSourceWeaponId(), getDeliveryKind(), targetId, position(),
                getDeltaMovement(), getLifeTicks());
    }

    /** The owning factory calls this only after world and actor registration.
     * Level rejoin, retarget and renderer initialization are not this event. */
    public void completeSourceFunnelInitializationSound() {
        if(level().isClientSide||!sourceFunnelInitializationPending||level().getEntity(getId())!=this)return;
        sourceFunnelInitializationPending=false;
        if(sourceFunnelInitializationAttempted||isSourceVisualOnly()
                ||getDeliveryKind()!=WeaponDeliveryKind.FUNNEL
                ||!(getOwner() instanceof UnitEntity owner)
                ||!(level().getEntity(entityData.get(TARGET_ID)) instanceof net.minecraft.world.entity.LivingEntity target))return;
        // 6A929F / 6A9092 invoke shared vslot+38 only after normal/type29
        // factory world admission. Retarget/steal do not repeat this init.
        sourceFunnelInitializationAttempted=true;
        var payload=new dev.capsulearena.network.FunnelInitializationSoundPayload(
                owner.getId(),owner.getUUID(),target.getId(),target.getUUID(),getId(),getUUID(),
                getSourceWeaponId(),1,level().getGameTime(),System.nanoTime());
        var pilots=new java.util.LinkedHashSet<net.minecraft.server.level.ServerPlayer>();
        if(owner.getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer pilot)pilots.add(pilot);
        if(target.getControllingPassenger() instanceof net.minecraft.server.level.ServerPlayer pilot)pilots.add(pilot);
        for(var pilot:pilots)net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(pilot,payload);
        CapsuleArena.LOGGER.info("[Arena funnel] initialization-sound actor={} uuid={} weapon={} owner={} target={} recipients={} source=0117",
                getId(),getUUID(),getSourceWeaponId(),owner.getId(),target.getId(),pilots.size());
    }

    /** Transport/producer observation only; not a claim the host played it. */
    public boolean wasSourceFunnelInitializationAttempted(){return sourceFunnelInitializationAttempted;}

    /** Feature-51 carrier joined from active client 0068, SCP and server rows. */
    public void configureCombatItemProjectile(
            UnitEntity owner,
            dev.capsulearena.combat.SourceCombatItemRegistry.Profile item,
            dev.capsulearena.combat.SourceCombatItemRegistry.UseWeaponProfile weapon,
            Vec3 start, Vec3 direction, int targetId, float packetDamage) {
        if (owner == null || item == null || weapon == null
                || item.useWeaponId() != weapon.weaponId()) {
            throw new IllegalArgumentException("invalid combat-item projectile inputs");
        }
        ProjectileSubWeaponProfile client = weapon.clientProjectile();
        if (!client.isResolved() || client.weaponId() != weapon.weaponId()) {
            throw new IllegalArgumentException(
                    "missing active 0068 combat-item projectile profile");
        }
        setOwner(owner);
        setPos(start.x, start.y, start.z);
        configureSourceIdentity(
                weapon.weaponId(), client.hitType(), client.deliveryKind(),
                packetDamage, client.knockbackRaw(), client.hurtTypeRaw(),
                client.stunBaseRaw(), client.stunFinalRaw(),
                client.collisionWidthRaw(), client.collisionHeightRaw(),
                client.collisionRadiusRaw(),
                client.muzzleEffectPath(), client.impactEffectPath(),
                client.projectileTrailTexturePath(), client.projectileTrailSizeRaw(),
                client.projectileModelPath(), client.projectileScaleRaw(),
                client.projectileTexturePath(), client.projectileVisualScaleRaw(),
                client.projectileVisualLifetimeMsRaw(), client.projectileVisualFlag42Raw(),
                client.projectileVisualFlag43Raw());
        setSourceCombatItemOrigin(item.itemId(), weapon.weaponId(), 0);
        // Feature51's 6761E0/CMissile construction consumes the same current
        // grid model+198, not the exported trace/impact presentation scale.
        applySourceMissileModelProfile(weapon.weaponId(),true);
        configureMovingFlight(
                direction, targetId,
                dev.capsulearena.combat.SourceCombatItemWeaponRuntime.rangeBlocks(weapon),
                weapon.speedRateRaw(), 0);
        homingProfile = SourceHomingSteering.fromInitializerParameters(
                client.projectileInitializerParameters());
        if (client.deliveryKind() == WeaponDeliveryKind.SPLIT_MISSILE) {
            splitSubWeapon = weapon.projectileSubWeapon();
            splitDeployment = weapon.splitDeployment();
            splitSubWeaponCount = initializerInt(
                    client.projectileInitializerParameters(), "SetSubWeaponNum");
            splitDiffuseRaw = initializerInt(
                    client.projectileInitializerParameters(), "SetDiffuse");
            splitMultiLockOn = initializerInt(
                    client.projectileInitializerParameters(), "SetHomingMode") != 0
                    || initializerInt(client.projectileInitializerParameters(),
                    "SetMultLockOnFlag") != 0;
            int maxLengthRaw = initializerInt(
                    client.projectileInitializerParameters(), "SetMaxLength");
            if (!splitSubWeapon.isResolved() || splitSubWeaponCount <= 0
                    || maxLengthRaw <= 0) {
                throw new IllegalArgumentException(
                        "incomplete active 0068 split-projectile profile");
            }
            splitAtTravel = ArenaCombatSpatialAdapter.toMinecraftRange(maxLengthRaw);
        }
        damageApplied = false;
        CapsuleArena.LOGGER.info(
                "[Arena combat item] projectile entity={} item={} weapon={} delivery={} target={} model={} speedRaw={} sub={} count={} splitAt={}",
                getId(), item.itemId(), weapon.weaponId(), client.deliveryKind(),
                targetId, client.projectileModelPath(),
                weapon.speedRateRaw(), splitSubWeapon.weaponId(),
                splitSubWeaponCount, splitAtTravel);
    }

    private int initializerInt(WeaponSlot slot, String key) {
        Double value = slot.getSourceProfile().projectileInitializerParameters().get(key);
        return value != null ? (int) Math.round(value) : 0;
    }

    private static int initializerDiffuseRaw(java.util.Map<String, Double> parameters) {
        return parameters != null && parameters.containsKey("SetDiffuse")
                ? initializerInt(parameters, "SetDiffuse")
                : 10;
    }

    private static int initializerInt(java.util.Map<String, Double> parameters,
                                      String key) {
        Double value = parameters.get(key);
        return value != null ? (int) Math.round(value) : 0;
    }

    private void configureSourceFangProfile(
            int weaponId, Vec3 direction, int targetId) {
        fangActorProfile = SourceFangActorProfile.forWeapon(weaponId);
        if (fangActorProfile == null) {
            CapsuleArena.LOGGER.error(
                    "[Arena fang] missing current-client actor join weapon={}", weaponId);
            return;
        }
        if (!fangActorProfile.hasRecoveredInitializer()) {
            throw new IllegalArgumentException("unrecovered source Fang initializer: "
                    + fangActorProfile.initializerFunction());
        }
        configureMovingFlight(
                direction, targetId,
                ArenaCombatSpatialAdapter.toMinecraftRange(fangActorProfile.rangeRaw()),
                fangActorProfile.speedRateRaw(), 0);
        entityData.set(PROJECTILE_MODEL_PATH, fangActorProfile.modelPath());
        entityData.set(PROJECTILE_SCALE_RAW, fangActorProfile.scaleRaw());
        entityData.set(FANG_STATE, SourceFangSteering.State.FIRST.sourceIndex());
        entityData.set(FANG_ATTACK_COUNT, 0);
        entityData.set(FANG_CONTACT_COUNT, 0);
        entityData.set(FANG_VISITED_STATE_MASK,
                1 << SourceFangSteering.State.FIRST.sourceIndex());
        entityData.set(FANG_ROLL_RADIANS, 0.0f);
        entityData.set(FANG_HOLD_POSITION, false);
        fangPreMoveSampleCount = 0;
        fangPreMoveUsesPreviousSteer = true;
        fangTelemetryPreMoveDelta = Vec3.ZERO;
        fangTelemetrySteeredVelocity = Vec3.ZERO;
        entityData.set(LIFE_TICKS, Math.max(entityData.get(LIFE_TICKS), 1200));
        fangTurnRadians = 0.0;
        fangMissArmed = false;
        fangDetached = false;
        fangWaypointIndex = entityData.get(FANG_ID);
        fangTurnAtWaypoint = false;
        fangForwardGate = false;
        fangTurnOrbitRadians = 0.0;
        fangTurnApproachRadians = 0.0;
        damageApplied = false;
        publishSourceActorTailProfile(fangActorProfile.actorRecordId(), true);
    }

    private void configureSourceFunnelProfile(
            int weaponId, Vec3 direction, int targetId) {
        funnelActorProfile = SourceFunnelActorProfile.forWeapon(weaponId);
        if (funnelActorProfile == null) {
            CapsuleArena.LOGGER.error(
                    "[Arena funnel] missing current-client actor join weapon={}", weaponId);
            return;
        }
        configureMovingFlight(
                direction, targetId,
                ArenaCombatSpatialAdapter.toMinecraftRange(funnelActorProfile.rangeRaw()),
                funnelActorProfile.effectiveSpeedRateRaw(), 0);
        entityData.set(PROJECTILE_MODEL_PATH, funnelActorProfile.modelPath());
        entityData.set(PROJECTILE_SCALE_RAW, funnelActorProfile.scaleRaw());
        setSourceFunnelState(SourceFunnelState.INITIAL);
        entityData.set(FUNNEL_ATTACK_COUNT, 0);
        entityData.set(FUNNEL_CONTACT_COUNT, 0);
        funnelStateRemainingSourceUpdates =
                SourceFunnelActorProfile.INITIAL_DURATION_SOURCE_UPDATES;
        funnelMoveElapsedSourceUpdates = 0;
        funnelShootingElapsedSourceUpdates = 0;
        funnelRayPose=null;pendingFunnelRayPose=null;funnelRayPoseFailure="";
        funnelWaitPoseSourceUpdates=0;funnelDirectionLocked=false;
        funnelNextAttackPoint = 0;
        funnelLastAttackSourceUpdate = -1;
        funnelWaypointCount = 0;
        funnelWaypoint = position();
        funnelOrbitRadiusRaw = 0.0f;
        funnelOrbitRadiusInitialized = false;
        funnelOrbitRadiusApproximate = true;
        if (level().getEntity(targetId) instanceof net.minecraft.world.entity.LivingEntity birthTarget) {
            snapshotSourceFunnelOrbitRadius(birthTarget, true);
        }
        // Existing MC launch carries forward/secondary. BF51D0 retains their
        // inputs; Ready's +54 axis is right, not forward or velocity.
        funnelSourceAxis = getSourceFangModelRight();
        funnelSecondaryTarget = false;
        funnelShootingEntryAnimateUpdates = 0;
        funnelRetargetCount = 0;
        entityData.set(FUNNEL_STOLEN, false);
        entityData.set(FUNNEL_ORIGINAL_OWNER_ID, -1);
        entityData.set(FUNNEL_STEALING_OWNER_ID, -1);
        entityData.set(FUNNEL_STEAL_REQUEST_COUNT, 0);
        funnelOriginalOwnerUuid = null;
        funnelLinkedTargetId = -1;
        funnelLinkedTargetActive = false;
        funnelLinkActivationCount = 0;
        funnelMinimumTargetDistanceRaw = Double.POSITIVE_INFINITY;
        entityData.set(LIFE_TICKS, Math.max(entityData.get(LIFE_TICKS), 1200));
        setDeltaMovement(Vec3.ZERO);
        damageApplied = false;
        publishSourceActorTailProfile(funnelActorProfile.resolvedActorRecordId(), false);
    }

    public void setSourceFangId(int sourceFangId) {
        entityData.set(FANG_ID, Math.max(0, sourceFangId));
        fangWaypointIndex = Math.max(0, sourceFangId) % 6;
        restoreSourceFangProfileIfNeeded();
        if(fangActorProfile!=null)entityData.set(PROJECTILE_MODEL_PATH,
                dev.capsulearena.combat.SourceFangLaunch.modelPath(getSourceWeaponId(),Math.max(0,sourceFangId)));
    }

    public void setSourceFunnelId(int sourceFunnelId) {
        int resolvedId = Math.max(0, sourceFunnelId);
        entityData.set(FUNNEL_ID, resolvedId);
        restoreSourceFunnelProfileIfNeeded();
        if (funnelActorProfile != null) {
            String model=funnelActorProfile.modelPathForFunnelId(resolvedId);
            if(!model.equals(getProjectileModelPath())) {
                funnelRayPose=null;pendingFunnelRayPose=null;funnelRayPoseFailure="";funnelWaitPoseSourceUpdates=0;
            }
            entityData.set(PROJECTILE_MODEL_PATH,model);
        }
    }

    /**
     * Server-authored Minecraft carrier for source CFakeFunnel presentation.
     * It deliberately publishes no packet damage; the special attack owner
     * remains the only damage authority.
     */
    public void configureFakeFunnelPresentation(
            UnitEntity owner, WeaponSlot specialSlot, Vec3 start, Vec3 direction,
            int targetId, int fakeFunnelId,
            SourceFakeFunnelSpecialRegistry.Profile profile) {
        if (owner == null || specialSlot == null || profile == null
                || profile.weaponId() != specialSlot.getSourceWeaponId()) {
            throw new IllegalArgumentException("invalid fake-funnel presentation inputs");
        }
        setOwner(owner);
        setPos(start.x, start.y, start.z);
        configureSourceIdentity(
                profile.weaponId(), specialSlot.getHitType(), WeaponDeliveryKind.FUNNEL,
                0.0f, 0, specialSlot.getSourceProfile().hurtTypeRaw(),
                0, 0, 0.0f, 0.0f, 0.0f,
                "", "", "", 0.0f,
                profile.modelPathForFakeFunnelId(fakeFunnelId),
                profile.actorScaleRaw(), "", 0.0f, 0, 0, 0);
        fakeFunnelProfile = profile;
        entityData.set(FAKE_FUNNEL_PROXY, true);
        entityData.set(FAKE_FUNNEL_SCRIPT_FILE, profile.scriptFile());
        entityData.set(FAKE_FUNNEL_VISUAL_ATTACK_COUNT, 0);
        entityData.set(MOVING, true);
        entityData.set(TARGET_ID, targetId);
        entityData.set(MAX_TRAVEL,
                ArenaCombatSpatialAdapter.toMinecraftRange(profile.rangeRaw()));
        entityData.set(BASE_SPEED_RATE_RAW, profile.speedRateRaw());
        entityData.set(DYNAMIC_SPEED_ADD_RAW, 0);
        entityData.set(EFFECTIVE_SPEED_RATE_RAW, profile.speedRateRaw());
        setSourceFunnelId(fakeFunnelId);
        setSourceFunnelState(SourceFunnelState.RANDOM_WAIT);
        entityData.set(FUNNEL_VISITED_STATE_MASK,
                1 << SourceFunnelState.RANDOM_WAIT.sourceIndex());
        fakeFunnelWaitRemainingSourceUpdates = owner.nextSourceFakeFunnelWaitUpdates();
        fakeFunnelAttackPointRemainingSourceUpdates =
                profile.actorActionForFakeFunnelId(fakeFunnelId)
                        .attackPointMinecraftTicks().getFirst()
                        * ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK;
        funnelSourceAxis = direction.lengthSqr() > 1.0E-9
                ? direction.normalize() : new Vec3(0.0, 0.0, 1.0);
        entityData.set(LIFE_TICKS, 1200);
        setDeltaMovement(Vec3.ZERO);
        noPhysics = true;
        damageApplied = false;
        publishSourceActorTailProfile(profile.actorRecordId(), false);
        sourceFunnelInitializationPending=true;
    }

    private void publishSourceActorTailProfile(int actorRecordId, boolean modelVisible) {
        SourceSwordLightProfile profile = dev.capsulearena.combat.SourceActorTailRegistry
                .forActorRecord(actorRecordId);
        entityData.set(FUNNEL_SWORD_LIGHT_WIDTH_RAW, profile.widthRaw());
        entityData.set(FUNNEL_SWORD_LIGHT_INTERPOLATION_RAW,
                profile.interpolationDistanceRaw());
        entityData.set(FUNNEL_SWORD_LIGHT_CENTER_ARGB, profile.centerColorArgb());
        entityData.set(FUNNEL_SWORD_LIGHT_EDGE_ARGB, profile.edgeColorArgb());
        entityData.set(FUNNEL_SWORD_LIGHT_TEXTURE, profile.texturePath());
        entityData.set(FUNNEL_SWORD_LIGHT_ALPHA_DECAY,
                profile.alphaDecayPerRender());
        entityData.set(FUNNEL_SWORD_LIGHT_BLEND_MODE, profile.blendModeRaw());
        // Actor setup 0x00640E90 / 0x00652F10 constructs and immediately Plays both
        // tale lights from the projectile actor record's trail texture/width fields.
        // Remote melee keeps its model visible, while funnel actors start hidden.
        entityData.set(FUNNEL_MODEL_VISIBLE, modelVisible);
        if (profile.enabled()) publishSourceFunnelTailControl(true);
    }

    private void configureFromSubWeapon(net.minecraft.world.entity.LivingEntity owner,
                                        ProjectileSubWeaponProfile profile, Vec3 start,
                                        Vec3 direction, int targetId) {
        setOwner(owner);
        setPos(start.x, start.y, start.z);
        configureSourceIdentity(
                profile.weaponId(), profile.hitType(), profile.deliveryKind(),
                ArenaStatAdapter.toMinecraftDamage(profile.damageRaw()), profile.knockbackRaw(),
                profile.hurtTypeRaw(), profile.stunBaseRaw(), profile.stunFinalRaw(),
                profile.collisionWidthRaw(), profile.collisionHeightRaw(),
                profile.collisionRadiusRaw(),
                SourceTraceEffectOverrideRegistry.effectiveTraceEffectPath(
                        profile.weaponId(), profile.muzzleEffectPath()),
                profile.impactEffectPath(),
                profile.projectileTrailTexturePath(), profile.projectileTrailSizeRaw(),
                profile.projectileModelPath(), profile.projectileScaleRaw(),
                profile.projectileTexturePath(), profile.projectileVisualScaleRaw(),
                profile.projectileVisualLifetimeMsRaw(), profile.projectileVisualFlag42Raw(),
                profile.projectileVisualFlag43Raw());
        entityData.set(SOURCE_ATTACK_STYLE_RAW, profile.attackStyleRaw());
        entityData.set(SOURCE_SPECIAL_FEATURE_ID, 0);
        applySourceMissileModelProfile(profile.weaponId());
        float range = Math.max(1.0f,
                ArenaCombatSpatialAdapter.toMinecraftRange(profile.rangeRaw()));
        int speedAddRaw = sourceProjectileSpeedAddRaw(
                owner, profile.attackStyleRaw(), profile.rangeTypeRaw());
        configureMovingFlight(
                direction, targetId, range, profile.speedRateRaw(), speedAddRaw);
        homingProfile = SourceHomingSteering.fromInitializerParameters(
                profile.projectileInitializerParameters());
        fangProfile = SourceFangSteering.fromInitializerParameters(
                profile.projectileInitializerParameters());
    }

    private void applySourceMissileModelProfile(int weaponId) {
        applySourceMissileModelProfile(weaponId,false);
    }
    private void applySourceMissileModelProfile(int weaponId,boolean itemOrigin) {
        var model=itemOrigin?dev.capsulearena.combat.SourceMissileModelProfile.forCombatItemWeapon(weaponId)
                :dev.capsulearena.combat.SourceMissileModelProfile.forWeapon(weaponId);
        if(model!=null){entityData.set(PROJECTILE_MODEL_PATH,model.modelPath());entityData.set(PROJECTILE_SCALE_RAW,model.scaleRaw());
            entityData.set(IMPACT_SCALE_RAW,model.impactScaleRaw());}
    }

    private void configureSourceIdentity(int sourceWeaponId, WeaponHitType hitType,
                                         WeaponDeliveryKind deliveryKind, float packetDamage,
                                         int knockbackRaw, int hurtTypeRaw,
                                         int stunBaseRaw, int stunFinalRaw, float sourceWidth,
                                         float sourceHeight, float sourceRadius,
                                         String muzzleEffectPath, String impactEffectPath,
                                         String trailTexturePath, float trailSizeRaw,
                                         String projectileModelPath, float projectileScaleRaw,
                                         String projectileTexturePath,
                                         float projectileVisualScaleRaw,
                                         int projectileVisualLifetimeMsRaw,
                                         int projectileVisualFlag42Raw,
                                         int projectileVisualFlag43Raw) {
        entityData.set(SOURCE_WEAPON_ID, sourceWeaponId);
        setSourceCombatItemOrigin(0, 0, 0);
        entityData.set(HIT_TYPE_RAW, hitType.getSourceRaw());
        entityData.set(SOURCE_ATTACK_STYLE_RAW, 0);
        entityData.set(SOURCE_SPECIAL_FEATURE_ID, 0);
        entityData.set(DELIVERY_KIND, deliveryKind.getId());
        entityData.set(PACKET_DAMAGE, packetDamage);
        entityData.set(KNOCKBACK_RAW, knockbackRaw);
        entityData.set(HURT_TYPE_RAW, hurtTypeRaw);
        entityData.set(STUN_BASE_RAW, stunBaseRaw);
        entityData.set(STUN_FINAL_RAW, stunFinalRaw);
        entityData.set(MUZZLE_EFFECT_PATH, muzzleEffectPath != null ? muzzleEffectPath : "");
        entityData.set(IMPACT_EFFECT_PATH, impactEffectPath != null ? impactEffectPath : "");
        entityData.set(TRAIL_TEXTURE_PATH, trailTexturePath != null ? trailTexturePath : "");
        entityData.set(TRAIL_SIZE_RAW, trailSizeRaw);
        entityData.set(PROJECTILE_MODEL_PATH,
                projectileModelPath != null ? projectileModelPath : "");
        entityData.set(PROJECTILE_SCALE_RAW,
                Float.isFinite(projectileScaleRaw) ? projectileScaleRaw : 1.0f);
        entityData.set(IMPACT_SCALE_RAW,Float.isFinite(projectileScaleRaw)?projectileScaleRaw:1.0f);
        entityData.set(PROJECTILE_TEXTURE_PATH,
                projectileTexturePath != null ? projectileTexturePath : "");
        entityData.set(PROJECTILE_VISUAL_SCALE_RAW, projectileVisualScaleRaw);
        entityData.set(PROJECTILE_VISUAL_LIFETIME_MS_RAW,
                Math.max(0, projectileVisualLifetimeMsRaw));
        entityData.set(PROJECTILE_VISUAL_FLAG_42_RAW, projectileVisualFlag42Raw);
        entityData.set(PROJECTILE_VISUAL_FLAG_43_RAW, projectileVisualFlag43Raw);
        entityData.set(SOURCE_COLLISION_WIDTH_RAW, sourceWidth);
        entityData.set(SOURCE_COLLISION_HEIGHT_RAW, sourceHeight);
        entityData.set(SOURCE_COLLISION_RADIUS_RAW, sourceRadius);
        entityData.set(WIDTH, sourceWidth > 0.0f
                ? Math.clamp(sourceWidth * 0.001f, 0.04f, 0.35f)
                : 0.08f);
    }

    public void setSourceManualSniperShot(boolean manual) {
        entityData.set(MANUAL_SNIPER_SHOT, manual);
    }

    public boolean isSourceManualSniperShot() {
        return entityData.get(MANUAL_SNIPER_SHOT);
    }

    private static int sourceProjectileSpeedAddRaw(
            net.minecraft.world.entity.LivingEntity owner,
            int attackStyleRaw, int rangeTypeRaw) {
        return owner instanceof UnitEntity machine
                ? machine.getSourceProjectileSpeedAddRaw(
                        attackStyleRaw, rangeTypeRaw)
                : 0;
    }

    private void configureMovingFlight(Vec3 direction, int targetId, float maxTravel,
                                       int speedRateRaw, int speedAddRaw) {
        entityData.set(MOVING, true);
        entityData.set(TARGET_ID, targetId);
        entityData.set(MAX_TRAVEL, Math.max(1.0f, maxTravel));
        entityData.set(BASE_SPEED_RATE_RAW, speedRateRaw);
        entityData.set(DYNAMIC_SPEED_ADD_RAW, speedAddRaw);
        entityData.set(EFFECTIVE_SPEED_RATE_RAW, speedRateRaw + speedAddRaw);
        float speed = ArenaCombatSpatialAdapter.toMinecraftProjectileSpeedWithAddition(
                speedRateRaw, speedAddRaw);
        Vec3 normalized = direction.lengthSqr() > 1.0E-8 ? direction.normalize()
                : dev.capsulearena.combat.SourceRangedLaunchProfile.usesNodeDirection(getSourceWeaponId())
                ? Vec3.ZERO : new Vec3(0, 0, 1);
        Vec3 velocity = normalized.scale(speed);
        setDeltaMovement(velocity);
        var axis=dev.capsulearena.combat.SourceProjectileOrientation.cameraSecondary(
                new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(normalized.x,normalized.y,normalized.z),
                getOwner()!=null?getOwner().getYRot():0);
        publishSourceModelBasis(normalized,new Vec3(axis.x(),axis.y(),axis.z()));
        publishSourceMotion();
        updateMovingEndpoint(velocity);
        int travelTicks = speed > 0.0f
                ? ArenaCombatSpatialAdapter.projectileTravelTicks(maxTravel, speed)
                : Integer.MAX_VALUE;
        entityData.set(LIFE_TICKS, travelTicks);
        noPhysics = false;
    }

    /** Normal CFang/CFunnel have independently sourced orientation consumers. */
    public boolean hasSourceOrdinaryModelBasis() {
        return entityData.get(SOURCE_MODEL_BASIS_READY)
                && getDeliveryKind()!=WeaponDeliveryKind.REMOTE_MELEE
                && getDeliveryKind()!=WeaponDeliveryKind.FUNNEL;
    }
    /** Ordinary 698080 ->64B960 free effect: fixed source forward/up, not
     * victim facing or a model's extra-Y(pi) orientation. */
    public void publishFixedSourceMeleeImpactBasis() {
        if (!isImpactOnly()) throw new IllegalStateException("fixed melee basis requires a contact envelope");
        publishSourceModelBasis(new Vec3(0,0,1),new Vec3(0,1,0));
    }
    public boolean hasSourceFangModelBasis() {
        return entityData.get(SOURCE_MODEL_BASIS_READY) && getDeliveryKind()==WeaponDeliveryKind.REMOTE_MELEE;
    }
    public boolean hasSourceFunnelModelBasis() {
        return entityData.get(SOURCE_MODEL_BASIS_READY) && getDeliveryKind()==WeaponDeliveryKind.FUNNEL && !isSourceFakeFunnelProxy();
    }
    public dev.capsulearena.combat.SourceFunnelSceneBasis getSourceFunnelSceneBasis() {
        return new dev.capsulearena.combat.SourceFunnelSceneBasis(sourceFangVector(getSourceFangModelRight()),sourceFangVector(getSourceModelSecondary()),sourceFangVector(getSourceModelForward()));
    }
    private void writeSourceFunnelLook(Vec3 delta) {
        var basis=dev.capsulearena.combat.SourceFunnelSceneBasis.lookAlong(sourceFangVector(delta));
        publishSourceModelBasis(minecraftFangVector(basis.forward()),minecraftFangVector(basis.secondary()));
        funnelSourceAxis=minecraftFangVector(basis.right());
    }
    public Vec3 getSourceModelForward() {
        var v=entityData.get(SOURCE_MODEL_FORWARD);return new Vec3(v.x,v.y,v.z);
    }
    public Vec3 getSourceModelSecondary() {
        var v=entityData.get(SOURCE_MODEL_SECONDARY);return new Vec3(v.x,v.y,v.z);
    }
    public Vec3 getSourceFangModelRight() {
        var v=entityData.get(SOURCE_FANG_MODEL_RIGHT);return new Vec3(v.x,v.y,v.z);
    }
    /** Source097A birth vectors initialize the independent CFang scene basis. */
    public void recordSourceFangBirthBasis(Vec3 forward,Vec3 secondary) {
        if(getDeliveryKind()!=WeaponDeliveryKind.REMOTE_MELEE)throw new IllegalStateException("not a source Fang actor");
        publishSourceModelBasis(forward,secondary);
    }
    private void publishSourceModelBasis(Vec3 forward,Vec3 secondary) {
        entityData.set(SOURCE_MODEL_FORWARD,new Vector3f((float)forward.x,(float)forward.y,(float)forward.z));
        entityData.set(SOURCE_MODEL_SECONDARY,new Vector3f((float)secondary.x,(float)secondary.y,(float)secondary.z));
        var right=secondary.cross(forward).normalize().scale(-1);
        entityData.set(SOURCE_FANG_MODEL_RIGHT,new Vector3f((float)right.x,(float)right.y,(float)right.z));
        entityData.set(SOURCE_MODEL_BASIS_READY,true);
    }
    private void publishSourceFangBasis(dev.capsulearena.combat.SourceFangOrientation.Basis basis) {
        publishSourceModelBasis(minecraftFangVector(basis.forward()),minecraftFangVector(basis.secondary()));
        var r=basis.right();entityData.set(SOURCE_FANG_MODEL_RIGHT,new Vector3f((float)r.x(),(float)r.y(),(float)r.z()));
    }
    private static dev.capsulearena.combat.SourceRangedAimRuntime.Vec3 sourceFangVector(Vec3 v) {
        return new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(v.x,v.y,v.z);
    }
    private static Vec3 minecraftFangVector(dev.capsulearena.combat.SourceRangedAimRuntime.Vec3 v) {
        return new Vec3(v.x(),v.y(),v.z());
    }

    private float sourceBlockCollisionRadiusRaw() {
        return getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE
                ? getSourceCollisionRadiusRaw() : 0.0f;
    }

    @Override
    public void tick() {
        if(sourceCinematicVisualOnly)return;
        super.tick();
        if (isSourceMapTrace()) {
            if (!level().isClientSide && (!(getOwner() instanceof UnitEntity owner)
                    || !owner.isAlive() || owner.isRemoved()
                    || owner.getSourceMapTraceEntityId()!=getId())) discard();
            return; // No projectile flight, timer expiry, damage, or one-shot replay.
        }
        if (level().isClientSide) {
            applySourceMotion();
            clientDecalSamples.removeIf(sample -> sample.expireTick() <= tickCount);
        }
        if (entityData.get(MOVING)) {
            if (entityData.get(SPLIT_DEPLOYING)) {
                if (!level().isClientSide) tickSourceSplitDeployment();
            } else {
                WeaponDeliveryKind kind = getDeliveryKind();
                boolean sourceHoming = kind == WeaponDeliveryKind.HOMING_MISSILE;
                if (!level().isClientSide && kind.requiresNamedMissileFactory()) {
                    var profile = SourceNamedMissileProfile.forWeapon(getSourceWeaponId());
                    if (profile == null) {
                        CapsuleArena.LOGGER.warn("[Arena projectile] Discarding projectile {}: missing named missile factory for weapon {}",
                                getId(), getSourceWeaponId());
                        discard();
                        return;
                    }
                    sourceHoming = profile.homing();
                }
                tickMovingDelivery(kind, sourceHoming);
            }
        }
        if (!level().isClientSide) {
            // Publish the final per-Minecraft-tick velocity, never a temporary
            // one-third source substep. The client must not infer speed/direction
            // from the lossy vanilla packet or renormalize an already clipped ray.
            publishSourceMotion();
            int beamTicks = entityData.get(BEAM_SEGMENT_TICKS);
            if (beamTicks > 0) {
                entityData.set(BEAM_SEGMENT_TICKS, beamTicks - 1);
            }
            int remaining = entityData.get(LIFE_TICKS) - 1;
            entityData.set(LIFE_TICKS, remaining);
            if (remaining <= 0) {
                if(isMovingDelivery())attemptSourceTerminalOwnerStatus();
                reportSourceRangedSpecial(null,position(),false);
                CapsuleArena.LOGGER.info(
                        "[Arena projectile] {} entity={} weapon={} distance={} target={}",
                        getImpactTargetId() != -1 ? "impact-linger-expired" : "lifetime-expired",
                        getId(), getSourceWeaponId(), distanceTravelled, entityData.get(TARGET_ID));
                discard();
            }
        }
    }

    /** Explicit natural terminal transition only. Generic remove/unload/test
     * cleanup and the later retained-impact discard are not CMissile event2. */
    private void attemptSourceTerminalOwnerStatus() {
        if(level().isClientSide || isSourceVisualOnly() || sourceOwnerStealthTerminalProcessed)return;
        sourceOwnerStealthTerminalProcessed=true;
        if(getOwner() instanceof UnitEntity owner)
            owner.applySourceProjectileTerminalOwnerStatus(getSourceWeaponId());
    }

    private void publishSourceMotion() {
        if (level().isClientSide) return;
        Vec3 velocity = getDeltaMovement();
        entityData.set(SOURCE_MOTION, new Vector3f((float) velocity.x,
                (float) velocity.y, (float) velocity.z));
        entityData.set(SOURCE_MOTION_READY, true);
    }

    private void applySourceMotion() {
        if (!entityData.get(SOURCE_MOTION_READY)) return;
        Vector3f velocity = entityData.get(SOURCE_MOTION);
        setDeltaMovement(velocity.x(), velocity.y(), velocity.z());
    }

    public boolean hasSourceMotionSnapshot() {
        return entityData.get(SOURCE_MOTION_READY);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        // The 0.1-block carrier is not the visual model/trace extent. Vanilla's
        // size*64 rule hid these actors beyond ~6.4 blocks, including from a
        // large unit's source camera. Retain the registered tracking horizon;
        // ordinary frustum clipping still runs and collision boxes are unchanged.
        double horizon = getType().clientTrackingRange() * 16.0 * getViewScale();
        return distance < horizon * horizon;
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (level().isClientSide
                && (SOURCE_MOTION.equals(accessor) || SOURCE_MOTION_READY.equals(accessor))) {
            applySourceMotion();
        }
        if (level().isClientSide
                && (RAY_TERRAIN_CONTACT.equals(accessor) || MOVING.equals(accessor))
                && hasSourceRayTerrainContact() && !isMovingDelivery()
                && clientTerrainDecalBirthTick < 0) {
            // 63DEF0's expiry clock starts at the admitted decal creation, not
            // at the earlier projectile birth. This is the current MC contact
            // receipt; remote native deferred-OBJ_MSG2/independent lifetime
            // correspondence remains a separate admission gap.
            clientTerrainDecalBirthTick = tickCount;
        }
    }

    @Override
    public void onSyncedDataUpdated(java.util.List<SynchedEntityData.DataValue<?>> values){
        super.onSyncedDataUpdated(values);
        if(level().isClientSide)observeImpactEvent("client-impact-metadata-applied");
    }

    private void observeImpactEvent(String stage){
        if(!dev.capsulearena.combat.SourceCombatEventObservation.enabled()||!isImpactOnly())return;
        var key=getOrdinaryContactKey();var owner=getOwner();
        java.util.UUID subject=key!=null?key.targetUuid():owner==null?null:owner.getUUID();
        if(!dev.capsulearena.combat.SourceCombatEventObservation.watches(subject))return;
        Object effect=level().isClientSide&&clientImpactEffectId>=0
                ?dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(clientImpactEffectId):null;
        dev.capsulearena.combat.SourceCombatEventObservation.entity(level().isClientSide?"client":"server",stage,subject,key,effect,
                level().getGameTime(),tickCount,0,java.util.Map.of("carrierUuid",getUUID().toString(),"carrierId",getId(),
                        "effectId",clientImpactEffectId,"targetId",getImpactTargetId(),"weaponId",getSourceWeaponId()));
    }

    @Override
    public void lerpMotion(double x, double y, double z) {
        if (level().isClientSide && hasSourceMotionSnapshot()) applySourceMotion();
        else super.lerpMotion(x, y, z);
    }

    private void tickMovingDelivery(WeaponDeliveryKind kind, boolean sourceHoming) {
        fangPreMoveUsesPreviousSteer = true;
        fangLastSteeredVelocity = getDeltaMovement();
        if (!level().isClientSide && (kind != WeaponDeliveryKind.FUNNEL
                || !isSourceFakeFunnelProxy())) {
            // Native angular/state updates and translation are interleaved at
            // 60 Hz. Three rotations against one stale target vector followed
            // by one long move changes curved contact/return geometry.
            setDeltaMovement(getDeltaMovement().scale(1.0 / ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK));
            for (int update=0; update<ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK; update++) {
                tickMovingDeliveryStep(1, sourceHoming);
                if (isRemoved() || !isMovingDelivery()
                        || isSourceSplitDeploying()
                        || (getImpactTargetId()!=-1 && !isReturning())) break;
            }
            setDeltaMovement(getDeltaMovement().scale(ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK));
            movementSourceUpdates=ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK;
            return;
        }
        tickMovingDeliveryStep(ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK, sourceHoming);
    }

    private void tickMovingDeliveryStep(int sourceUpdates, boolean sourceHoming) {
        movementSourceUpdates=sourceUpdates;
        fangPreMovedThisUpdate = false;
        fangPreMoveStart = Vec3.ZERO;
        fangPreMoveDelta = Vec3.ZERO;
        if (entityData.get(IMPACT_TARGET_ID) != -1 && !isReturning()) return;
        if (!level().isClientSide && getDeliveryKind() == WeaponDeliveryKind.SPLIT_MISSILE
                && !splitSubWeapon.isResolved()) {
            restoreSplitProfileFromOwner();
        }
        Vec3 velocity = getDeltaMovement();
        if (!level().isClientSide) {
            if (getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE) {
                if (fangMovesBeforeSteering()) {
                    if (fangPreMoveSampleCount > 0
                            && fangLastSteeredVelocity.distanceTo(velocity) > 1.0E-6) {
                        fangPreMoveUsesPreviousSteer = false;
                    }
                    fangPreMoveSampleCount++;
                    fangPreMoveStart = SourceProjectileCollision.separateInitialBlockOverlap(
                            level(), this, position(),
                            SourceProjectileCollision.sphericalCrossSection(sourceBlockCollisionRadiusRaw()));
                    setPos(fangPreMoveStart);
                    fangPreMoveDelta = velocity;
                    setPos(position().add(velocity));
                    fangPreMovedThisUpdate = true;
                }
                velocity = updateSourceFangState(velocity);
                if (fangMovesBeforeSteering()) {
                    fangLastSteeredVelocity = velocity;
                    fangTelemetryPreMoveDelta = fangPreMoveDelta;
                    fangTelemetrySteeredVelocity = velocity;
                }
                if (isRemoved()) return;
                setDeltaMovement(velocity);
            }
            if (getDeliveryKind() == WeaponDeliveryKind.FUNNEL) {
                velocity = isSourceFakeFunnelProxy()
                        ? updateSourceFakeFunnelState()
                        : updateSourceFunnelState(velocity);
                if (isRemoved()) return;
                setDeltaMovement(velocity);
            }
            if (getDeliveryKind() != WeaponDeliveryKind.FUNNEL) {
                net.minecraft.world.entity.Entity target = level().getEntity(entityData.get(TARGET_ID));
                if (sourceHoming && !homingDetached
                        && target instanceof net.minecraft.world.entity.LivingEntity living
                        && living.isAlive()) {
                    SourceMeleeCollision.Sphere targetSphere = living instanceof UnitEntity unit
                            ? unit.getSourceSceneTargetSphere() : null;
                    Vec3 aimPoint = targetSphere != null
                            ? targetSphere.center() : living.getBoundingBox().getCenter();
                    velocity = integrateSourceHoming(
                            velocity, aimPoint.subtract(position()),
                            true);
                    setDeltaMovement(velocity);
                }
                boolean fangMayStrikeLiving = getDeliveryKind()
                        != WeaponDeliveryKind.REMOTE_MELEE || isSourceFangStrikeState();
                Vec3 collisionStart = fangPreMovedThisUpdate
                        ? fangPreMoveStart : position();
                Vec3 collisionVelocity = fangPreMovedThisUpdate
                        ? fangPreMoveDelta : velocity;
                Vec3 preMovedPosition = position();
                if (getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE) {
                    // Repair pre-existing voxel overlap without manufacturing a
                    // new collision or consuming CFang's source contact budget.
                    if (!fangPreMovedThisUpdate) {
                        collisionStart = SourceProjectileCollision.separateInitialBlockOverlap(
                                level(), this, collisionStart,
                                SourceProjectileCollision.sphericalCrossSection(sourceBlockCollisionRadiusRaw()));
                        setPos(collisionStart);
                    } else {
                        setPos(collisionStart);
                    }
                }
                java.util.function.Function<net.minecraft.world.entity.Entity, SourceMeleeCollision.Sphere> targetSphereProvider =
                        candidate -> candidate instanceof UnitEntity unit ? unit.getSourceSceneTargetSphere() : null;
                HitResult hit = getDeliveryKind()==WeaponDeliveryKind.REMOTE_MELEE ? SourceProjectileCollision.getHitResult(
                        level(), this, collisionVelocity,
                        getSourceCollisionWidthRaw(), getSourceCollisionHeightRaw(),
                        sourceBlockCollisionRadiusRaw(),
                        candidate -> canHitEntity(candidate)
                                && (fangMayStrikeLiving
                                || !(candidate instanceof net.minecraft.world.entity.LivingEntity)),
                        targetSphereProvider)
                        : SourceProjectileCollision.getMissileHitResult(level(),this,velocity,
                                getSourceCollisionWidthRaw(),getSourceCollisionHeightRaw(),this::canHitEntity,
                                targetSphereProvider);
                if (fangPreMovedThisUpdate && hit.getType() == HitResult.Type.MISS) {
                    setPos(preMovedPosition);
                }
                if (hit.getType() != HitResult.Type.MISS
                        && !net.neoforged.neoforge.event.EventHooks.onProjectileImpact(this, hit)) {
                    float partialTravel = (float) position().distanceTo(hit.getLocation());
                    distanceTravelled += partialTravel;
                    sourceRangeConsumed += Math.copySign(
                            partialTravel, getEffectiveSpeedRateRaw());
                    setPos(hit.getLocation().x, hit.getLocation().y, hit.getLocation().z);
                    // CFang696670 has only Weapon+E0 impact; no +A4 ray trace.
                    if(getDeliveryKind()!=WeaponDeliveryKind.REMOTE_MELEE)publishSourceTraceSegment(collisionStart, hit.getLocation());
                    if (getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE
                            && hit instanceof net.minecraft.world.phys.BlockHitResult) {
                        activeBlockContactUpdateStart = collisionStart;
                        activeBlockContactMovement = collisionVelocity;
                    }
                    try {
                        hitTargetOrDeflectSelf(hit);
                    } finally {
                        activeBlockContactUpdateStart = null;
                        activeBlockContactMovement = null;
                    }
                    if (isRemoved()) return;
                    velocity = getDeltaMovement();
                    if (entityData.get(IMPACT_TARGET_ID) != -1 || isReturning()) {
                        updateMovingEndpoint(velocity);
                        return;
                    }
                }
            } else if (!isSourceFakeFunnelProxy()
                    &&getSourceFunnelState()!=SourceFunnelState.MISSION_COMPLETE) {
                // 645F10 initializes the source ten-update tail on ENTRY;
                // 646070 only consumes that countdown. MC's expanded voxel
                // query can report overlap even for the terminal zero step.
                // That adapter overlap is not authority to re-enter/reset the
                // terminal delegate each source update and keep it immortal.
                // CFunnelFSM damage is emitted by the funnel_atk ATTACK_POINT,
                // not by treating the actor body as a one-shot projectile.
                HitResult hit = SourceProjectileCollision.getHitResult(
                        level(), this, velocity,
                        getSourceCollisionWidthRaw(), getSourceCollisionHeightRaw(),
                        0.0f,
                        candidate -> canHitEntity(candidate)
                                && !(candidate instanceof net.minecraft.world.entity.LivingEntity));
                if (hit.getType() != HitResult.Type.MISS
                        && !net.neoforged.neoforge.event.EventHooks.onProjectileImpact(this, hit)) {
                    float partialTravel = (float) position().distanceTo(hit.getLocation());
                    distanceTravelled += partialTravel;
                    setPos(hit.getLocation().x, hit.getLocation().y, hit.getLocation().z);
                    hitTargetOrDeflectSelf(hit);
                    if (isRemoved()) return;
                    velocity = getDeltaMovement();
                }
            }
        }
        if (getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE
                && entityData.get(FANG_HOLD_POSITION)) {
            updateRotation();
            updateMovingEndpoint(velocity);
            return;
        }
        boolean fangPreMoveWithoutBlockContact = fangPreMovedThisUpdate
                && !(getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE
                && entityData.get(FANG_CONTACT_COUNT) > 0
                && pendingFangPostContactVelocity != null);
        Vec3 next = fangPreMoveWithoutBlockContact
                ? position() : position().add(velocity);
        // Moving deliveries do not project their airborne path onto terrain.
        // A decal is created only by the authoritative block-impact boundary.
        float travelLength = fangPreMoveWithoutBlockContact
                ? (float) fangPreMoveDelta.length() : (float) velocity.length();
        distanceTravelled += travelLength;
        sourceRangeConsumed += Math.copySign(travelLength,
                getEffectiveSpeedRateRaw());
        setPos(next.x, next.y, next.z);
        if (pendingFangPostContactVelocity != null) {
            velocity = pendingFangPostContactVelocity;
            pendingFangPostContactVelocity = null;
            setDeltaMovement(velocity);
        }
        updateRotation();
        updateMovingEndpoint(velocity);
        if (!level().isClientSide && !isReturning()
                && getDeliveryKind() == WeaponDeliveryKind.SPLIT_MISSILE
                && !splitSpawned && distanceTravelled >= splitAtTravel) {
            if (splitDeployment.isResolved()) beginSourceSplitDeployment();
            else spawnSplitChildren();
            return;
        }
        if (!level().isClientSide && !isReturning()
                && sourceRangeConsumed >= entityData.get(MAX_TRAVEL)
                && getDeliveryKind() != WeaponDeliveryKind.FUNNEL
                && (getDeliveryKind() != WeaponDeliveryKind.REMOTE_MELEE
                || isSourceFangStrikeState())) {
            attemptSourceTerminalOwnerStatus();
            reportSourceRangedSpecial(null,position(),false);
            if (getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE) {
                CapsuleArena.LOGGER.info(
                        "[Arena fang] source-range-expired entity={} weapon={} state={} range={}",
                        getId(), getSourceWeaponId(), getSourceFangState(),
                        sourceRangeConsumed);
                discard();
            } else if (sourceVisualRetentionTicks() > 0) {
                entityData.set(MOVING, false);
                entityData.set(LIFE_TICKS, sourceVisualRetentionTicks());
                setDeltaMovement(Vec3.ZERO);
                noPhysics = true;
                CapsuleArena.LOGGER.info(
                        "[Arena projectile] range-visual-retention entity={} weapon={} ticks={}",
                        getId(), getSourceWeaponId(), sourceVisualRetentionTicks());
            } else {
                CapsuleArena.LOGGER.info(
                        "[Arena projectile] range-expired entity={} weapon={} distance={} target={}",
                        getId(), getSourceWeaponId(), distanceTravelled, entityData.get(TARGET_ID));
                discard();
            }
        }
    }

    private void restoreSplitProfileFromOwner() {
        dev.capsulearena.combat.SourceCombatItemRegistry.UseWeaponProfile combat =
                isSourceCombatItemProjectile() ? resolveSourceCombatItemWeapon() : null;
        if (isSourceCombatItemProjectile()) {
            if (combat == null || combat.clientProjectile().deliveryKind()
                    != WeaponDeliveryKind.SPLIT_MISSILE) return;
            splitSubWeapon = combat.projectileSubWeapon();
            splitDeployment = combat.splitDeployment();
            splitSubWeaponCount = initializerInt(
                    combat.clientProjectile().projectileInitializerParameters(),
                    "SetSubWeaponNum");
            splitDiffuseRaw = initializerInt(
                    combat.clientProjectile().projectileInitializerParameters(),
                    "SetDiffuse");
            splitMultiLockOn = initializerInt(
                    combat.clientProjectile().projectileInitializerParameters(),
                    "SetHomingMode") != 0
                    || initializerInt(
                    combat.clientProjectile().projectileInitializerParameters(),
                    "SetMultLockOnFlag") != 0;
            int maxLengthRaw = initializerInt(
                    combat.clientProjectile().projectileInitializerParameters(),
                    "SetMaxLength");
            if (maxLengthRaw > 0) {
                splitAtTravel = ArenaCombatSpatialAdapter.toMinecraftRange(maxLengthRaw);
            }
            return;
        }
        if (!(getOwner() instanceof UnitEntity owner) || owner.getAttackFSM() == null) return;
        for (int slotIndex = 0; slotIndex < dev.capsulearena.combat.AttackFSM.WEAPON_SLOT_COUNT;
             slotIndex++) {
            WeaponSlot slot = owner.getAttackFSM().getWeaponSlot(slotIndex);
            if (slot == null || slot.getSourceWeaponId() != getSourceWeaponId()) continue;
            var splitParams = slot.getSourceProfile().projectileInitializerParameters();
            splitSubWeapon = slot.getSourceProfile().projectileSubWeapon();
            if (splitSubWeaponCount <= 0) {
                splitSubWeaponCount = initializerInt(slot, "SetSubWeaponNum");
            }
            splitDiffuseRaw = initializerDiffuseRaw(splitParams);
            splitMultiLockOn = initializerInt(splitParams, "SetHomingMode") != 0
                    || initializerInt(splitParams, "SetMultLockOnFlag") != 0;
            splitDeployment = dev.capsulearena.combat.SourceSplitMissileRuntime.resolveDeployment(
                    slot.getSourceProfile().projectileModelPath(),
                    Math.max(1, splitSubWeaponCount));
            if (!Float.isFinite(splitAtTravel) || splitAtTravel <= 0.0f) {
                int maxLengthRaw = initializerInt(slot, "SetMaxLength");
                splitAtTravel = maxLengthRaw > 0
                        ? ArenaCombatSpatialAdapter.toMinecraftRange(maxLengthRaw)
                        : Float.POSITIVE_INFINITY;
            }
            return;
        }
    }

    private void spawnSplitChildren() {
        splitSpawned = true;
        if (!(getOwner() instanceof UnitEntity owner) || !splitSubWeapon.isResolved()
                || splitSubWeaponCount <= 0) {
            CapsuleArena.LOGGER.error(
                    "[Arena projectile] split aborted entity={} weapon={} resolved={} count={}",
                    getId(), getSourceWeaponId(), splitSubWeapon.isResolved(), splitSubWeaponCount);
            discard();
            return;
        }
        for (int index = 0; index < splitSubWeaponCount; index++) {
            spawnSplitChild(index, false);
        }
        CapsuleArena.LOGGER.info(
                "[Arena projectile] split entity={} weapon={} subWeapon={} requested={} launched={} mode=immediate",
                getId(), getSourceWeaponId(), splitSubWeapon.weaponId(),
                splitSubWeaponCount, entityData.get(SPLIT_LAUNCHED_COUNT));
        discard();
    }

    private void beginSourceSplitDeployment() {
        entityData.set(SPLIT_DEPLOYING, true);
        entityData.set(SPLIT_DEPLOY_SOURCE_UPDATES, 0);
        entityData.set(SPLIT_LAUNCHED_COUNT, 0);
        setDeltaMovement(Vec3.ZERO);
        publishSourceMotion();
        int deploymentTicks = ArenaTimebase.sourceTicksToMinecraftTicks(
                splitDeployment.terminalSourceUpdate());
        entityData.set(LIFE_TICKS, Math.max(entityData.get(LIFE_TICKS),
                deploymentTicks + 2));
        CapsuleArena.LOGGER.info(
                "[Arena projectile] split-deploy-start entity={} weapon={} action={} animation={} sourceFrames={} scheduled={} terminalFallback={}",
                getId(), getSourceWeaponId(), splitDeployment.action(),
                splitDeployment.animationPath(), splitDeployment.animationFrames(),
                splitDeployment.launches().size(),
                splitDeployment.terminalFallbackLaunchCount());
    }

    private void tickSourceSplitDeployment() {
        if (!splitDeployment.isResolved() || !splitSubWeapon.isResolved()) {
            restoreSplitProfileFromOwner();
        }
        if (!splitDeployment.isResolved() || !splitSubWeapon.isResolved()) {
            CapsuleArena.LOGGER.error(
                    "[Arena projectile] split deployment profile missing entity={} weapon={}",
                    getId(), getSourceWeaponId());
            discard();
            return;
        }
        int updates = entityData.get(SPLIT_DEPLOY_SOURCE_UPDATES);
        for (int step = 0;
             step < ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK;
             step++) {
            updates++;
            int launched = entityData.get(SPLIT_LAUNCHED_COUNT);
            while (launched < splitDeployment.launches().size()
                    && updates >= splitDeployment.launchSourceUpdate(launched)) {
                spawnSplitChild(launched, true);
                launched = entityData.get(SPLIT_LAUNCHED_COUNT);
            }
            if (updates >= splitDeployment.terminalSourceUpdate()) {
                while (entityData.get(SPLIT_LAUNCHED_COUNT) < splitSubWeaponCount) {
                    spawnSplitChild(entityData.get(SPLIT_LAUNCHED_COUNT), true);
                }
                entityData.set(SPLIT_DEPLOY_SOURCE_UPDATES, updates);
                splitSpawned = true;
                CapsuleArena.LOGGER.info(
                        "[Arena projectile] split-deploy-complete entity={} weapon={} updates={} launched={}",
                        getId(), getSourceWeaponId(), updates,
                        entityData.get(SPLIT_LAUNCHED_COUNT));
                discard();
                return;
            }
        }
        entityData.set(SPLIT_DEPLOY_SOURCE_UPDATES, updates);
    }

    private void spawnSplitChild(int index, boolean sourceDeployment) {
        List<net.minecraft.world.entity.LivingEntity> targets = new ArrayList<>();
        net.minecraft.world.entity.Entity locked = level().getEntity(entityData.get(TARGET_ID));
        boolean itemSplit = isSourceCombatItemProjectile();
        if (locked instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()
                && (itemSplit || !(getOwner() instanceof UnitEntity o) || o.acceptsSourceHitTarget(living))) {
            targets.add(living);
        }
        if (splitMultiLockOn && getOwner() instanceof UnitEntity owner) {
            double searchRange = Math.max(8.0,
                    ArenaCombatSpatialAdapter.toMinecraftRange(splitSubWeapon.rangeRaw()));
            for (net.minecraft.world.entity.LivingEntity candidate : level().getEntitiesOfClass(
                    net.minecraft.world.entity.LivingEntity.class,
                    getBoundingBox().inflate(searchRange),
                    candidate -> candidate != owner && candidate.isAlive()
                            && candidate != owner.getControllingPassenger()
                            && !targets.contains(candidate)
                            && (itemSplit || (owner.acceptsSourceHitTarget(candidate)
                                    && owner.isSourceSplitMultiLockCandidate(candidate))))) {
                targets.add(candidate);
            }
        }

        Vec3 modelForward = entityData.get(SOURCE_MODEL_BASIS_READY)
                ? getSourceModelForward() : Vec3.ZERO;
        Vec3 retainedDirection = position().subtract(getBeamEnd());
        Vec3 baseDirection = getDeltaMovement().lengthSqr() > 1.0E-8
                ? getDeltaMovement().normalize()
                : modelForward.lengthSqr() > 1.0E-8
                ? modelForward.normalize()
                : retainedDirection.lengthSqr() > 1.0E-8
                ? retainedDirection.normalize() : new Vec3(0, 0, 1);
        net.minecraft.world.entity.LivingEntity target = targets.isEmpty()
                ? null : targets.get(index % targets.size());
        Vec3 spawnPosition = position();
        Vec3 direction;
        boolean terminalFallback = sourceDeployment
                && index >= splitDeployment.launches().size();
        if (!itemSplit && sourceDeployment) {
            String nodeName = String.format(java.util.Locale.ROOT, "missile_%02d", index + 1);
            int launchFrame = sourceDeployment && index < splitDeployment.launches().size()
                    ? splitDeployment.launches().get(index).frame() : 0;
            var nodePose = dev.capsulearena.combat.SourceSplitMissileRuntime.sampleNodePose(
                    getProjectileModelPath(), nodeName, launchFrame);
            if (nodePose != null) {
                var worldLaunch = dev.capsulearena.combat.SourceSplitMissileRuntime.transformToWorld(
                        nodePose, position(), baseDirection, getProjectileScaleRaw());
                spawnPosition = worldLaunch.position();
                direction = worldLaunch.direction();
            } else if (splitDiffuseRaw > 0 && getOwner() instanceof UnitEntity owner) {
                int half = -(splitDiffuseRaw / 2);
                direction = new Vec3(
                        baseDirection.x + owner.nextSourceSplitDiffuseRaw(
                                splitDiffuseRaw, half) * 0.03,
                        baseDirection.y + owner.nextSourceSplitDiffuseRaw(
                                splitDiffuseRaw, half) * 0.03,
                        baseDirection.z + owner.nextSourceSplitDiffuseRaw(
                                splitDiffuseRaw, half) * 0.03).normalize();
            } else {
                direction = baseDirection;
            }
        } else {
            direction = target != null
                    ? target.getBoundingBox().getCenter().subtract(position())
                    : baseDirection;
            if (terminalFallback && splitDiffuseRaw > 0
                    && getOwner() instanceof UnitEntity owner) {
                int half = -(splitDiffuseRaw / 2);
                direction = new Vec3(
                        baseDirection.x + owner.nextSourceSplitDiffuseRaw(
                                splitDiffuseRaw, half) * 0.03,
                        baseDirection.y + owner.nextSourceSplitDiffuseRaw(
                                splitDiffuseRaw, half) * 0.03,
                        baseDirection.z + owner.nextSourceSplitDiffuseRaw(
                                splitDiffuseRaw, half) * 0.03).normalize();
            }
        }
        ArenaProjectileEntity child = dev.capsulearena.ModEntities.PROJECTILE.get().create(level());
        if (child == null || !(getOwner() instanceof net.minecraft.world.entity.LivingEntity owner)) {
            if (sourceDeployment) {
                entityData.set(SPLIT_LAUNCHED_COUNT,
                        Math.max(entityData.get(SPLIT_LAUNCHED_COUNT), index + 1));
            }
            return;
        }
        int childTargetId = target != null
                ? target.getId() : (itemSplit ? entityData.get(TARGET_ID) : -1);
        child.configureFromSubWeapon(owner, splitSubWeapon, spawnPosition, direction,
                childTargetId);
        if (isSourceCombatItemProjectile()) {
            child.setSourceCombatItemOrigin(getSourceCombatItemId(),
                    getSourceCombatItemRootWeaponId(), index + 1);
        } else if(getOrdinaryShotKey()!=null) {
            var birth=getOrdinaryShotKey();
            child.setOrdinaryShotKey(new dev.capsulearena.combat.OrdinaryShotKey(birth.ownerUuid(),child.getUUID(),
                    birth.actionSequence(),child.getSourceWeaponId(),index,dev.capsulearena.combat.OrdinaryShotKey.Origin.DELIVERY));
        }
        boolean added = level().addFreshEntity(child);
        if (added || sourceDeployment) {
            entityData.set(SPLIT_LAUNCHED_COUNT,
                    sourceDeployment
                            ? Math.max(entityData.get(SPLIT_LAUNCHED_COUNT), index + 1)
                            : entityData.get(SPLIT_LAUNCHED_COUNT) + 1);
        }
        CapsuleArena.LOGGER.info(
                "[Arena projectile] split-child parent={} weapon={} subWeapon={} index={} sourceNode={} fallbackSpread={} target={} launched={}",
                getId(), getSourceWeaponId(), splitSubWeapon.weaponId(), index,
                sourceDeployment && index < splitDeployment.launches().size()
                        ? splitDeployment.launches().get(index).node() : "",
                terminalFallback, childTargetId,
                entityData.get(SPLIT_LAUNCHED_COUNT));
    }

    private Vec3 integrateSourceHoming(Vec3 velocity, Vec3 targetDelta,
                                       boolean allowMissDetach) {
        if (allowMissDetach && targetDelta.length()
                < SourceHomingSteering.minecraftMissArmDistance()) {
            homingMissArmed = true;
        }
        SourceHomingSteering.Step step = new SourceHomingSteering.Step(
                velocity.lengthSqr() > 1.0E-8
                        ? velocity.normalize() : new Vec3(0.0, 0.0, 1.0),
                homingTurnRadians, 0.0);
        for (int sourceUpdate = 0;
             sourceUpdate < movementSourceUpdates;
             sourceUpdate++) {
            step = SourceHomingSteering.step(
                    step.direction(), targetDelta,
                    step.turnRadians(), homingProfile,
                    allowMissDetach && homingMissArmed);
            // 0064E3D0 calls BF51D0 only in its turn branch. Straight / below-
            // threshold updates retain the birth plane; never rebuild world-up.
            if(step.secondaryAxis()!=null && hasSourceOrdinaryModelBasis())
                publishSourceModelBasis(step.direction(),step.secondaryAxis());
            if (step.detachHoming()) {
                detachSourceHomingMiss(velocity.length()
                        * ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK / movementSourceUpdates);
                break;
            }
        }
        homingTurnRadians = step.turnRadians();
        return step.direction().scale(velocity.length());
    }

    private void detachSourceHomingMiss(double minecraftSpeedPerTick) {
        if (homingDetached) return;
        homingDetached = true;
        entityData.set(TARGET_ID, -1);
        int resetRangeRaw = getOwner() instanceof UnitEntity machine
                ? machine.nextSourceHomingMissRangeRaw() : 1000;
        lastHomingMissRangeRaw = resetRangeRaw;
        float remainingRange = ArenaCombatSpatialAdapter.toMinecraftRange(resetRangeRaw);
        entityData.set(MAX_TRAVEL, sourceRangeConsumed + remainingRange);
        if (minecraftSpeedPerTick > 0.0 && Double.isFinite(minecraftSpeedPerTick)) {
            entityData.set(LIFE_TICKS,
                    ArenaCombatSpatialAdapter.projectileTravelTicks(
                            remainingRange, (float) minecraftSpeedPerTick));
        }
        CapsuleArena.LOGGER.info(
                "[Arena projectile] homing-miss-detach entity={} weapon={} armed={} resetRangeRaw={}",
                getId(), getSourceWeaponId(), homingMissArmed, resetRangeRaw);
    }

    private Vec3 updateSourceFangState(Vec3 velocity) {
        restoreSourceFangProfileIfNeeded();
        if (fangActorProfile == null) return velocity;
        entityData.set(FANG_HOLD_POSITION, false);
        SourceFangSteering.State state = getSourceFangState();
        net.minecraft.world.entity.Entity targetEntity =
                level().getEntity(entityData.get(TARGET_ID));
        net.minecraft.world.entity.LivingEntity target =
                targetEntity instanceof net.minecraft.world.entity.LivingEntity living
                        && living.isAlive() ? living : null;
        if (fangActorProfile.feature39Hijackable()) {
            target = attemptSourceFangSteal(target);
        }
        Vec3 direction = velocity.lengthSqr() > 1.0E-8
                ? velocity.normalize() : new Vec3(0.0, 0.0, 1.0);
        int speedRateRaw = fangActorProfile.speedRateRaw();
        // A shortened scene-contact remainder cannot change the actor's
        // literal SpeedRate on the following source update.
        double speed = Math.max(1.0E-6,
                ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(speedRateRaw)
                        * movementSourceUpdates / ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK);

        switch (state) {
            case FIRST -> {
                if (!fangDetached && target != null) {
                    direction = integrateSourceFangFirst(
                            direction.scale(speed),
                            sourceFangTargetWaypoint(target).subtract(position())).normalize();
                }
            }
            case DELAY -> {
                if (entityData.get(FANG_ATTACK_COUNT) > fangActorProfile.attackLimit()) {
                    CapsuleArena.LOGGER.info(
                            "[Arena fang] attack-limit entity={} weapon={} attacks={} limit={}",
                            getId(), getSourceWeaponId(),
                            entityData.get(FANG_ATTACK_COUNT), fangActorProfile.attackLimit());
                    discard();
                    return Vec3.ZERO;
                }
                for (int update = 0;
                     update < movementSourceUpdates;
                     update++) {
                    if (fangDelayPrimaryRemainingRaw > 0.0f) {
                        fangDelayPrimaryRemainingRaw -= speedRateRaw;
                    } else {
                        var basis = dev.capsulearena.combat.SourceFangOrientation.delay(sourceFangVector(direction), entityData.get(FANG_ID));
                        direction = minecraftFangVector(basis.forward());
                        publishSourceFangBasis(basis);
                        entityData.set(FANG_ROLL_RADIANS, 0.0f);
                        fangDelaySecondaryRemainingRaw -= speedRateRaw;
                        if (fangDelaySecondaryRemainingRaw <= 0.0f) {
                            enterSourceFangTurn();
                            break;
                        }
                    }
                }
            }
            case TURN -> {
                for (int update = 0;
                     update < movementSourceUpdates;
                     update++) {
                    if (!fangTurnAtWaypoint) {
                        Vec3 toHighWaypoint = fangWaypoint.subtract(position());
                        var approach = SourceFangSteering.turnApproach(direction, toHighWaypoint,
                                fangTurnApproachRadians, fangProfile);
                        fangTurnApproachRadians = approach.accumulatedRadians();
                        direction = approach.direction();
                        if (approach.secondary() != null) {
                            publishSourceModelBasis(direction, approach.secondary());
                            entityData.set(FANG_ROLL_RADIANS, 0.0f);
                        }
                        double threshold = ArenaCombatSpatialAdapter.toMinecraftRange(
                                fangActorProfile.speedRateRaw() * 2);
                        if (toHighWaypoint.lengthSqr() <= threshold * threshold) {
                            fangTurnAtWaypoint = true;
                        }
                    } else {
                        if (target == null) {
                            CapsuleArena.LOGGER.info(
                                    "[Arena fang] turn-target-lost entity={} weapon={}",
                                    getId(), getSourceWeaponId());
                            discard();
                            return Vec3.ZERO;
                        }
                        Vec3 targetWaypointDelta =
                                sourceFangTargetWaypoint(target).subtract(position());
                        var basis = dev.capsulearena.combat.SourceFangOrientation.rolled(
                                dev.capsulearena.combat.SourceFangOrientation.target(sourceFangVector(targetWaypointDelta)), fangTurnOrbitRadians);
                        direction = minecraftFangVector(basis.forward());
                        publishSourceFangBasis(basis);
                        entityData.set(FANG_HOLD_POSITION, true);
                        entityData.set(FANG_ROLL_RADIANS, (float) fangTurnOrbitRadians);
                        fangTurnOrbitRadians += fangProfile.turnAddAngleRadians();
                        if (SourceFangSteering.turnTransitionDue(fangTurnRemainingUpdates)) {
                            boolean find = fangForwardGate;
                            // 0x004854E0 Turn exit clears CFangFSM+0xFB6.
                            fangForwardGate = false;
                            if (find) {
                                enterSourceFangFind(target);
                                direction = getSourceModelForward();
                            }
                            else enterSourceFangForward(direction);
                            break;
                        }
                        fangTurnRemainingUpdates--;
                    }
                }
            }
            case FIND -> {
                if (target == null) {
                    discard();
                    return Vec3.ZERO;
                } else {
                    SourceFangSteering.Step step = new SourceFangSteering.Step(
                            direction, fangTurnRadians, 0.0, false);
                    Vec3 targetDelta = sourceFangTargetWaypoint(target).subtract(position());
                    for (int update = 0;
                         update < movementSourceUpdates;
                         update++) {
                        step = SourceFangSteering.findStep(
                                step.direction(), targetDelta, step.turnRadians(), fangProfile);
                        if (step.writesBasis()) publishSourceModelBasis(step.direction(), getSourceModelSecondary());
                    }
                    fangTurnRadians = step.turnRadians();
                    direction = step.direction();
                }
            }
            case FORWARD -> {
                fangForwardTravelRaw += speedRateRaw
                        * movementSourceUpdates;
                int terrainY = level().getHeight(
                        net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        net.minecraft.util.Mth.floor(getX()),
                        net.minecraft.util.Mth.floor(getZ()));
                double terrainThreshold = terrainY
                        + ArenaCombatSpatialAdapter.toMinecraftRange(20);
                if (fangForwardTravelRaw >= SourceFangSteering.FORWARD_WAYPOINT_DISTANCE_RAW
                        || position().distanceToSqr(fangWaypoint)
                        <= Math.pow(speed * 2.0, 2.0)
                        || getY() <= terrainThreshold) {
                    fangForwardGate = true;
                    enterSourceFangTurn();
                }
            }
            case TERMINAL_NOOP -> {
                return Vec3.ZERO;
            }
        }
        return direction.scale(speed);
    }

    /**
     * Current-client 0048A2A0/0048A4A0 call order: CMissile movement at
     * 00485270 runs before the First/Find angular delegate. Delay/Turn/Forward
     * retain their own state-specific movement contract.
     */
    private boolean fangMovesBeforeSteering() {
        if (getDeliveryKind() != WeaponDeliveryKind.REMOTE_MELEE
                || entityData.get(FANG_HOLD_POSITION)) return false;
        SourceFangSteering.State state = getSourceFangState();
        return state == SourceFangSteering.State.FIRST
                || state == SourceFangSteering.State.FIND;
    }

    private Vec3 updateSourceFunnelState(Vec3 velocity) {
        restoreSourceFunnelProfileIfNeeded();
        if (funnelActorProfile == null) return velocity;
        // Rebind only a persisted original-target handle, never a later retarget.
        if (isSourceFunnelStolen()) {
            if (!level().isClientSide && super.getOwner() != null)
                entityData.set(FUNNEL_STEALING_OWNER_ID, super.getOwner().getId());
            var original = resolveSourceStolenFunnelOriginalOwner();
            if (original != null && entityData.get(TARGET_ID) == getSourceFunnelOriginalOwnerId()) {
                entityData.set(TARGET_ID, original.getId());
                entityData.set(FUNNEL_ORIGINAL_OWNER_ID, original.getId());
            }
        }
        net.minecraft.world.entity.Entity targetEntity =
                level().getEntity(entityData.get(TARGET_ID));
        net.minecraft.world.entity.LivingEntity target =
                targetEntity instanceof net.minecraft.world.entity.LivingEntity living
                        && living.isAlive()
                        && (!(living instanceof UnitEntity u) || !u.isSourcePhaseEvadeActive())
                        ? living : null;
        if (target != null) snapshotSourceFunnelOrbitRadius(target, false);
        // 00647A10's pilot-list fallback writes +9D0, not +9D8. This also
        // repairs old saves that mislabeled every reacquired unit as +9D8.
        if (target instanceof UnitEntity) {
            if (funnelLegacyShootingTimerPending) {
                // Historical pilot reacquisition incorrectly wrote +9D8. Its
                // stored countdown was the NEXT event, not ordinary actor+A14.
                // Resolve the saved handle BEFORE reacquiring another target:
                // a new pilot cannot establish the old action's target class.
                funnelStateRemainingSourceUpdates = funnelActorProfile.shootingDurationSourceUpdates()
                        + 1 - funnelShootingElapsedSourceUpdates;
                funnelShootingEntryAnimateUpdates = 0;
                funnelLegacyShootingTimerPending = false;
                CapsuleArena.LOGGER.info("[Arena funnel legacy timer] entity={} target={} elapsed={} cursor={} attacks={} ordinaryTimer={}",
                        getId(), target.getId(), funnelShootingElapsedSourceUpdates, funnelNextAttackPoint,
                        entityData.get(FUNNEL_ATTACK_COUNT), funnelStateRemainingSourceUpdates);
            }
            funnelSecondaryTarget = false;
        }
        if (target == null) {
            // 00649080 validates/clears a dead handle before its reacquire gate.
            // Retain the separate original-owner UUID for stolen NBT provenance.
            entityData.set(TARGET_ID, -1);
            funnelSecondaryTarget = false;
            // A replacement chosen below is not evidence for the saved action's
            // original target class, even if that replacement happens to be a pilot.
            funnelLegacyShootingTimerPending = false;
        }
        if (target == null && getSourceFunnelState()!=SourceFunnelState.READY
                && canAcquireSourceType2FunnelTarget()) {
            target = acquireSourceType2FunnelTarget();
        }
        // Target selection can change +9D0/+9D8 in this very substep.
        double speed = ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(
                funnelActorProfile.effectiveSpeedRateRaw()) * movementSourceUpdates
                / ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK;
        if (funnelSecondaryTarget) speed *= 2.0;
        updateSourceType4FunnelLink(target);

        SourceFunnelState state = getSourceFunnelState();
        if(state!=SourceFunnelState.SHOOTING&&state!=SourceFunnelState.RANGED_SHOOTING) {
            funnelWaitPoseSourceUpdates=Math.incrementExact(funnelWaitPoseSourceUpdates);
            sampleSourceFunnelPose("funnel_wait",funnelWaitPoseSourceUpdates/2.0f);
        }
        if (state == SourceFunnelState.SHOOTING
                || state == SourceFunnelState.RANGED_SHOOTING) {
            target = attemptSourceType2FunnelSteal(target);
            // OBJ_MSG 0x5E -> 0063FC50 changes the active action to Moving.
            // Never dispatch this update through the cached old Shooting case.
            state = getSourceFunnelState();
        }

        switch (state) {
            case INITIAL -> {
                if (funnelStateRemainingSourceUpdates <= 0) {
                    if (target != null) {
                        enterSourceFunnelMoving(target);
                    } else {
                        enterSourceFunnelMissionComplete();
                    }
                } else {
                    funnelStateRemainingSourceUpdates -=
                            movementSourceUpdates;
                }
                return Vec3.ZERO;
            }
            case READY -> {
                // UpdateProc649080 skips its generic acquire while Ready is
                // active. Ready6486E0 owns staggered quarter-clock attempts.
                if(target==null &&canAcquireSourceType2FunnelTarget()
                        &&funnelActorProfile.readyAcquireDue(funnelStateRemainingSourceUpdates,funnelWaypointCount)) {
                    funnelWaypointCount++;target=acquireSourceType2FunnelTarget();
                }
                if (target != null) {
                    enterSourceFunnelMoving(target);
                    // ReadyUpdate increments the shared timer after transition.
                    funnelMoveElapsedSourceUpdates+=movementSourceUpdates;
                    return directionTo(funnelWaypoint).scale(speed);
                }
                funnelStateRemainingSourceUpdates+=movementSourceUpdates;
                net.minecraft.world.entity.Entity owner = getOwner();
                if (owner == null || !owner.isAlive()) {
                    discard();
                    return Vec3.ZERO;
                }
                if (funnelActorProfile.actorTypeRaw() != 2) {
                    enterSourceFunnelMissionComplete();
                    return Vec3.ZERO;
                }
                if(!funnelReadyWaypointActive) {
                    Vec3 parentPosition = sourceCombatOrigin(owner);
                    funnelWaypoint = SourceFunnelMotion.readyBerth(parentPosition,funnelSourceAxis,
                            entityData.get(FUNNEL_ID),ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK);
                    funnelReadyWaypointActive=position().distanceToSqr(funnelWaypoint)>1e-12;
                }
                Vec3 step=stepToward(funnelWaypoint,speed);
                if(position().distanceTo(funnelWaypoint)<=speed)funnelReadyWaypointActive=false;
                return step;
            }
            case MOVING -> {
                if (target == null) {
                    if (funnelActorProfile.actorTypeRaw() == 2) {
                        enterSourceFunnelReady();
                    } else {
                        enterSourceFunnelMissionComplete();
                    }
                    return Vec3.ZERO;
                }
                // +2D3*60 is the shooting threshold. Its quarter is only the
                // waypoint cadence; conflating them removed most of the flight.
                if (funnelActorProfile.movingDurationExpired(funnelMoveElapsedSourceUpdates)
                        || (funnelSecondaryTarget && position().distanceTo(funnelWaypoint) <= 1.0E-6)) {
                    enterSourceFunnelShooting(target);
                    // Ordinary MovingUpdate still increments shared actor+A14
                    // after ShootingEntry has replaced it with actor+2CF*60.
                    // The +9D8 arrival branch returns before that increment.
                    if (funnelSecondaryTarget) return Vec3.ZERO;
                    funnelStateRemainingSourceUpdates += movementSourceUpdates;
                    // 00648500 falls through to 00648000 even after the action
                    // changed. Complete this one old-waypoint movement step.
                } else {
                    if (funnelActorProfile.needsTimedWaypoint(
                            funnelMoveElapsedSourceUpdates, funnelWaypointCount)) {
                        funnelWaypointCount++;
                        planSourceFunnelWaypoint(target);
                    }
                    funnelMoveElapsedSourceUpdates += movementSourceUpdates;
                }
                double distance = position().distanceTo(funnelWaypoint);
                Vec3 step = stepToward(funnelWaypoint, speed);
                // 648000 writes only on arrival, using the OLD scene position.
                if(distance<=speed)writeSourceFunnelLook(sourceCombatOrigin(target).subtract(position()));
                // The native integrator's final arrival branch restores the
                // literal waypoint after the exclusion-sphere calculation.
                if (distance > speed && funnelActorProfile.collisionFlag262Raw() == 1) {
                    step = SourceFunnelMotion.outsideTargetSphere(
                            position().add(step), sourceCombatOrigin(target),
                            funnelOrbitRadiusRaw
                                    / ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK)
                            .subtract(position());
                }
                if (distance <= speed && funnelActorProfile.actorTypeRaw() == 4) {
                    // A split waypoint is not the final target berth. In particular,
                    // stopping at half of a 2400-unit approach never reaches the
                    // literal strict 550-unit link gate. Native tail/packet completion
                    // remains open; this arrival adapter must first finish approaching.
                    Vec3 arriving = position().add(step);
                    Vec3 anchor = sourceCombatOrigin(target);
                    if (SourceFunnelLinkedTargetRuntime.isLinked(arriving.x, arriving.y, arriving.z,
                            anchor.x, anchor.y, anchor.z, ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK)) {
                        enterSourceFunnelShooting(target);
                        if (!funnelSecondaryTarget) funnelStateRemainingSourceUpdates += movementSourceUpdates;
                    } else {
                        funnelWaypointCount++;
                        planSourceFunnelWaypoint(target);
                    }
                } else if (distance <= speed && position().distanceTo(sourceCombatOrigin(target))
                        * ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK > 300) {
                    funnelWaypointCount++;
                    planSourceFunnelWaypoint(target);
                }
                return step;
            }
            case SHOOTING, RANGED_SHOOTING -> {
                if (target == null) {
                    enterSourceFunnelReady();
                    return Vec3.ZERO;
                }
                Vec3 endpoint = sourceCombatOrigin(target);
                // 647C90: current-update look is written BEFORE consuming OBS6;
                // the lock only affects later updates, and excludes +9D8.
                if(!funnelDirectionLocked)writeSourceFunnelLook(endpoint.subtract(position()));
                entityData.set(END_X, (float) endpoint.x);
                entityData.set(END_Y, (float) endpoint.y);
                entityData.set(END_Z, (float) endpoint.z);
                var action = funnelActorProfile.actionForFunnelId(entityData.get(FUNNEL_ID));
                if (funnelNextAttackPoint < 0 || funnelNextAttackPoint > action.attackTicks().size()
                        || funnelShootingElapsedSourceUpdates < 0) {
                    discard(); // Corrupt persisted progress must not replay damage.
                    return Vec3.ZERO;
                }
                // A linked-only action still advances its clock/tail, but the
                // empty event list must never synthesize a beam or damage.
                funnelShootingElapsedSourceUpdates += movementSourceUpdates;
                entityData.set(FUNNEL_SHOOTING_ELAPSED, funnelShootingElapsedSourceUpdates);
                sampleSourceFunnelPose("funnel_atk",funnelShootingElapsedSourceUpdates/2.0f);
                int lockUpdate=funnelActorProfile.directionLockSourceUpdateForFunnelId(getSourceFunnelId());
                if(!funnelSecondaryTarget&&lockUpdate>=0&&funnelShootingElapsedSourceUpdates>=lockUpdate)
                    funnelDirectionLocked=true;
                boolean objectAttackForcesTail = false;
                while (target != null && funnelNextAttackPoint < action.attackTicks().size()
                        && funnelShootingElapsedSourceUpdates >= action.sourceUpdatesAt(funnelNextAttackPoint)
                        && entityData.get(FUNNEL_ATTACK_COUNT) < funnelActorProfile.attackLimit()) {
                    // 00647C90 applies this receipt to the old target, snapshots
                    // +9D8, then calls 00647A10 for EVERY ATTACK_POINT. Selecting
                    // an object afterward cannot force the old pilot receipt's tail.
                    boolean attackWasSecondary = funnelSecondaryTarget;
                    int previousTarget = target.getId();
                    fireSourceFunnelAttack(target);
                    funnelNextAttackPoint++;
                    if (canAcquireSourceType2FunnelTarget()) {
                        target = acquireSourceType2FunnelTarget();
                        if (Boolean.getBoolean("capsulearena.tests.enabled"))
                            CapsuleArena.LOGGER.info("[Arena funnel post-hit] entity={} weapon={} previousTarget={} nextTarget={} oldSecondary={} nextSecondary={} sourceUpdate={} cursor={} timer={} attacks={}",
                                    getId(), getSourceWeaponId(), previousTarget,
                                    target == null ? -1 : target.getId(), attackWasSecondary, funnelSecondaryTarget,
                                    funnelShootingElapsedSourceUpdates, funnelNextAttackPoint,
                                    funnelStateRemainingSourceUpdates, entityData.get(FUNNEL_ATTACK_COUNT));
                    }
                    // 00647C90 snapshots +9D8 before 00647A10 reacquires. The
                    // old receipt forces tail even if the next target is a pilot.
                    if (attackWasSecondary) {
                        objectAttackForcesTail = true;
                        CapsuleArena.LOGGER.info("[Arena funnel] object-attack-release entity={} weapon={} previousTarget={} nextTarget={} entryAnimate={} sourceUpdate={} shootingStep={} attacks={}",
                                getId(), getSourceWeaponId(), previousTarget,
                                target == null ? -1 : target.getId(), funnelShootingEntryAnimateUpdates,
                                funnelShootingElapsedSourceUpdates,
                                funnelShootingElapsedSourceUpdates - funnelShootingEntryAnimateUpdates,
                                entityData.get(FUNNEL_ATTACK_COUNT));
                        break;
                    }
                }
                if (objectAttackForcesTail) {
                    // Local ATTACK_POINT forces tail and +A14=0 immediately;
                    // do not finish all later points of a multi-pulse action.
                    funnelStateRemainingSourceUpdates = 0;
                    if (entityData.get(FUNNEL_ATTACK_COUNT) >= funnelActorProfile.attackLimit())
                        enterSourceFunnelMissionComplete();
                    else if (target != null)
                        enterSourceFunnelMoving(target);
                    else enterSourceFunnelReady();
                    // Native ShootingUpdate decrements the shared timer even
                    // after MovingEntry reset, just like the ordinary branch.
                    funnelMoveElapsedSourceUpdates -= movementSourceUpdates;
                    funnelStateRemainingSourceUpdates -= movementSourceUpdates;
                } else {
                    // 00647C90 requires BOTH a matching action tail and +A14<1.
                    // Budget exhaustion is not an early animation-exit condition.
                    if (target == null) {
                        enterSourceFunnelReady();
                    } else if (action.shootingTailReceiptAvailable(funnelShootingElapsedSourceUpdates)
                            && funnelStateRemainingSourceUpdates < 1) {
                        CapsuleArena.LOGGER.info("[Arena funnel] shooting-tail entity={} weapon={} sourceUpdate={} timer={} attacks={}",
                                getId(), getSourceWeaponId(), funnelShootingElapsedSourceUpdates,
                                funnelStateRemainingSourceUpdates, entityData.get(FUNNEL_ATTACK_COUNT));
                        if (entityData.get(FUNNEL_ATTACK_COUNT) >= funnelActorProfile.attackLimit())
                            enterSourceFunnelMissionComplete();
                        else {
                            enterSourceFunnelMoving(target);
                            // MovingEntry clears shared +A14; ShootingUpdate's
                            // final decrement still runs after that transition.
                            funnelMoveElapsedSourceUpdates -= movementSourceUpdates;
                            funnelStateRemainingSourceUpdates = 0;
                        }
                    }
                    funnelStateRemainingSourceUpdates -= movementSourceUpdates;
                }
                return Vec3.ZERO;
            }
            case MISSION_COMPLETE -> {
                clearSourceType4FunnelLink();
                if (funnelStateRemainingSourceUpdates <= 0) {
                    CapsuleArena.LOGGER.info(
                            "[Arena funnel] mission-complete entity={} weapon={} attacks={}",
                            getId(), getSourceWeaponId(),
                            entityData.get(FUNNEL_ATTACK_COUNT));
                    discard();
                } else {
                    funnelStateRemainingSourceUpdates -=
                            movementSourceUpdates;
                }
                return Vec3.ZERO;
            }
            case RANDOM_WAIT -> {
                if (funnelStateRemainingSourceUpdates <= 0) {
                    if (target != null) enterSourceFunnelShooting(target);
                    else enterSourceFunnelReady();
                    return Vec3.ZERO;
                }
                funnelStateRemainingSourceUpdates -=
                        movementSourceUpdates;
                return target != null ? stepToward(funnelWaypoint, speed) : Vec3.ZERO;
            }
            case DELAYED_MOVE -> {
                if (funnelStateRemainingSourceUpdates <= 0) {
                    if (target != null) enterSourceFunnelMoving(target);
                    else enterSourceFunnelReady();
                } else {
                    funnelStateRemainingSourceUpdates -=
                            movementSourceUpdates;
                }
                return Vec3.ZERO;
            }
        }
        return Vec3.ZERO;
    }

    private Vec3 updateSourceFakeFunnelState() {
        if (fakeFunnelProfile == null) {
            fakeFunnelProfile = SourceFakeFunnelSpecialRegistry.forWeapon(
                    getSourceWeaponId());
        }
        if (fakeFunnelProfile == null) {
            discard();
            return Vec3.ZERO;
        }
        net.minecraft.world.entity.Entity targetEntity =
                level().getEntity(entityData.get(TARGET_ID));
        if (!(targetEntity instanceof net.minecraft.world.entity.LivingEntity target)
                || !target.isAlive()) {
            discard();
            return Vec3.ZERO;
        }
        Vec3 targetOrigin = sourceCombatOrigin(target);
        entityData.set(END_X, (float) targetOrigin.x);
        entityData.set(END_Y, (float) targetOrigin.y);
        entityData.set(END_Z, (float) targetOrigin.z);
        double speed = ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(
                fakeFunnelProfile.speedRateRaw());
        if (getSourceFunnelState() == SourceFunnelState.RANDOM_WAIT) {
            if (fakeFunnelWaitRemainingSourceUpdates < 1) {
                setSourceFunnelState(SourceFunnelState.SHOOTING);
                setSourceFunnelPresentationActive(true);
                setDeltaMovement(Vec3.ZERO);
                return Vec3.ZERO;
            }
            Vec3 step = stepToward(targetOrigin, speed);
            fakeFunnelWaitRemainingSourceUpdates -=
                    ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK;
            return step;
        }
        if (getSourceFunnelState() != SourceFunnelState.SHOOTING) {
            setSourceFunnelState(SourceFunnelState.SHOOTING);
            setSourceFunnelPresentationActive(true);
        }
        SourceFakeFunnelSpecialRegistry.ActorAction actorAction =
                fakeFunnelProfile.actorActionForFakeFunnelId(
                        getSourceFunnelId());
        int emittedAttackPoints = entityData.get(
                FAKE_FUNNEL_VISUAL_ATTACK_COUNT);
        if (emittedAttackPoints < actorAction.attackPointMinecraftTicks().size()) {
            fakeFunnelAttackPointRemainingSourceUpdates -=
                    ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK;
            while (fakeFunnelAttackPointRemainingSourceUpdates <= 0
                    && emittedAttackPoints < actorAction.attackPointMinecraftTicks().size()) {
                int nextCount = emittedAttackPoints + 1;
                entityData.set(FAKE_FUNNEL_VISUAL_ATTACK_COUNT, nextCount);
                // The client actor's OBS timeline owns SOUND occurrences.
                // Broadcasting another sound here doubles the first pulse.
                if (nextCount < actorAction.attackPointMinecraftTicks().size()) {
                    int nextTick = actorAction.attackPointMinecraftTicks().get(
                            nextCount);
                    int previousTick = actorAction.attackPointMinecraftTicks().get(
                            emittedAttackPoints);
                    fakeFunnelAttackPointRemainingSourceUpdates +=
                            (nextTick - previousTick)
                                    * ArenaCombatSpatialAdapter
                                    .SOURCE_UPDATES_PER_MINECRAFT_TICK;
                }
                emittedAttackPoints = nextCount;
            }
        }
        return Vec3.ZERO;
    }

    private void updateSourceType4FunnelLink(
            net.minecraft.world.entity.LivingEntity target) {
        if (level().isClientSide || funnelActorProfile == null
                || funnelActorProfile.actorTypeRaw()
                != SourceFunnelLinkedTargetRuntime.LINK_ACTOR_TYPE_RAW) {
            return;
        }
        if (target == null || target.getId() != funnelLinkedTargetId) {
            clearSourceType4FunnelLink();
        }
        if (!(target instanceof UnitEntity targetMachine)) return;

        Vec3 targetCombatOrigin = targetMachine.getSourceCombatOrigin();
        funnelMinimumTargetDistanceRaw = Math.min(
                funnelMinimumTargetDistanceRaw,
                SourceFunnelLinkedTargetRuntime.sourceDistanceRaw(
                        getX(), getY(), getZ(),
                        targetCombatOrigin.x, targetCombatOrigin.y, targetCombatOrigin.z,
                        ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK));
        boolean linked = SourceFunnelLinkedTargetRuntime.isLinked(
                getX(), getY(), getZ(),
                targetCombatOrigin.x, targetCombatOrigin.y, targetCombatOrigin.z,
                ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK);
        targetMachine.setSourceFunnelLinkedTarget(linked);
        funnelLinkedTargetId = target.getId();
        if (linked && !funnelLinkedTargetActive) {
            funnelLinkActivationCount++;
        }
        funnelLinkedTargetActive = linked;
    }

    private void clearSourceType4FunnelLink() {
        if (!level().isClientSide && funnelLinkedTargetId >= 0) {
            net.minecraft.world.entity.Entity previous = level().getEntity(funnelLinkedTargetId);
            if (previous instanceof UnitEntity targetMachine) {
                targetMachine.setSourceFunnelLinkedTarget(false);
            }
        }
        funnelLinkedTargetId = -1;
        funnelLinkedTargetActive = false;
    }

    private Vec3 stepToward(Vec3 destination, double speed) {
        Vec3 delta = destination.subtract(position());
        if (delta.lengthSqr() <= 1.0E-9) return Vec3.ZERO;
        return delta.normalize().scale(Math.min(speed, delta.length()));
    }

    private Vec3 directionTo(Vec3 destination) {
        Vec3 delta = destination.subtract(position());
        return delta.lengthSqr() > 1.0E-9
                ? delta.normalize() : new Vec3(0.0, 0.0, 1.0);
    }

    /**
     * Source CUnit target anchor. Foreign Minecraft entities have no MOD/
     * UnitSpec carrier and therefore retain the explicit bounding-center adapter.
     */
    private static Vec3 sourceCombatOrigin(
            net.minecraft.world.entity.Entity entity) {
        if (entity instanceof UnitEntity machine) {
            return machine.getSourceCombatOrigin();
        }
        return entity.position().add(0.0, entity.getBbHeight() * 0.5, 0.0);
    }

    private boolean canAcquireSourceType2FunnelTarget() {
        // The integrated/dedicated server replaces the source receiving-owner
        // decision path. Original IsLocalPlayer!=0 denies this function; it is
        // not equivalent to an MC pilot being mounted, and must not disable
        // ordinary player funnels. No client-side candidate/RNG authority.
        return !level().isClientSide && funnelActorProfile != null
                && funnelActorProfile.admitsNativeTargetAcquire(
                        isSourceFunnelStolen(), false, getSourceFunnelState());
    }

    private net.minecraft.world.entity.LivingEntity acquireSourceType2FunnelTarget() {
        if (!canAcquireSourceType2FunnelTarget()) return null;
        if (!(getOwner() instanceof UnitEntity owner)) return null;
        double radius = ArenaCombatSpatialAdapter.toMinecraftRange(1200);
        Vec3 ownerOrigin = sourceCombatOrigin(owner);
        List<net.minecraft.world.entity.LivingEntity> candidates =
                level().getEntitiesOfClass(
                        net.minecraft.world.entity.LivingEntity.class,
                        new net.minecraft.world.phys.AABB(ownerOrigin, ownerOrigin).inflate(radius),
                        candidate -> candidate != owner && candidate.isAlive()
                                && candidate != owner.getControllingPassenger()
                                && candidate.getVehicle() != owner
                                && (!(candidate instanceof net.minecraft.world.entity.player.Player player)
                                || !player.isSpectator())
                                && (!(candidate instanceof UnitEntity unitCandidate)
                                || !unitCandidate.isSourcePhaseEvadeActive())
                                && (candidate instanceof UnitEntity
                                    ? ownerOrigin.distanceToSqr(sourceCombatOrigin(candidate)) <= radius * radius
                                    : ownerOrigin.distanceToSqr(sourceCombatOrigin(candidate)) < radius * radius));
        candidates.sort(java.util.Comparator.comparingInt(
                net.minecraft.world.entity.Entity::getId));
        if (candidates.isEmpty()) {
            // 00647A10 clears both +A2C/+9D0 and +9D8 on an empty lookup.
            // A later action must not retain a killed target's secondary carrier.
            entityData.set(TARGET_ID, -1);
            funnelSecondaryTarget = false;
            return null;
        }
        // 00647A10 tries the object list first; only the fallback pilot list
        // consumes rand()%count. MC object iteration uses stable entity ids as
        // an explicit scene-list adapter, not a recovered native list ordering.
        var objects = candidates.stream().filter(candidate -> !(candidate instanceof UnitEntity)).toList();
        int index = objects.isEmpty() ? owner.nextSourceFunnelTargetIndex(candidates.size()) : 0;
        net.minecraft.world.entity.LivingEntity target = objects.isEmpty() ? candidates.get(index) : objects.getFirst();
        boolean changed = entityData.get(TARGET_ID) != target.getId();
        entityData.set(TARGET_ID, target.getId());
        // Native object-list 00647820 binds +9D8 (<1200), whereas the ordinary
        // pilot list binds +9D0 (<=1200). Foreign MC mobs have no native carrier
        // and explicitly use the object-target adapter, not the pilot branch.
        funnelSecondaryTarget = !(target instanceof UnitEntity);
        if (!changed) return target;
        funnelRetargetCount++;
        funnelWaypointCount = 0;
        CapsuleArena.LOGGER.info(
                "[Arena funnel] type2-retarget entity={} weapon={} target={} candidates={} index={} doubledSpeed={} targetCarrier={}",
                getId(), getSourceWeaponId(), target.getId(), candidates.size(), index,
                funnelSecondaryTarget, funnelSecondaryTarget ? "+9D8-minecraft-mob-adapter" : "+9D0-pilot");
        return target;
    }

    /**
     * Integrated-server consumption of the current-client 0x00646C50/0x00646F10
     * Feature-39 request and 0x004C8E60 -> OBJ_MSG 0x5E ownership transfer.
     */
    private net.minecraft.world.entity.LivingEntity attemptSourceType2FunnelSteal(
            net.minecraft.world.entity.LivingEntity currentTarget) {
        if (level().isClientSide || entityData.get(FAKE_FUNNEL_PROXY)
                || funnelActorProfile == null
                || funnelActorProfile.actorTypeRaw()
                != SourceFunnelStealRuntime.TYPE2_ACTOR_RAW
                || entityData.get(FUNNEL_STOLEN)
                || entityData.get(FUNNEL_STEAL_REQUEST_COUNT) > 0
                || !(getOwner() instanceof UnitEntity originalOwner)
                || !originalOwner.isAlive()) {
            return currentTarget;
        }
        UnitEntity candidate = findFeature39StealCandidate(originalOwner, true);
        if (candidate == null) {
            return currentTarget;
        }
        // Current BattleServer 0x004DBF10 validates the stealing pilot's
        // Feature-39-active/alive state, the original owner's live source
        // funnel record, index bounds, and non-inert record state before
        // broadcasting opcode 0x0547. The actor instance and Shooting-only
        // call site below are the Minecraft carriers for those record gates.
        entityData.set(FUNNEL_STEAL_REQUEST_COUNT, 1);
        entityData.set(FUNNEL_ORIGINAL_OWNER_ID, originalOwner.getId());
        funnelOriginalOwnerUuid = originalOwner.getUUID();
        entityData.set(FUNNEL_STOLEN, true);
        setOwner(candidate);
        entityData.set(FUNNEL_STEALING_OWNER_ID, candidate.getId());
        entityData.set(TARGET_ID, originalOwner.getId());
        funnelSecondaryTarget = false;
        // 0063FC50 replans against the new +9D0 target then enters Moving;
        // 00641940 clears +A14/+A18 and plays funnel_wait. Preserve spent
        // attack budget, but interrupt the previous action/event cursor.
        funnelShootingElapsedSourceUpdates = 0;
        funnelNextAttackPoint = 0;
        funnelStateRemainingSourceUpdates = 0;
        entityData.set(FUNNEL_SHOOTING_ELAPSED, 0);
        enterSourceFunnelMoving(originalOwner);
        CapsuleArena.LOGGER.info(
                "[Arena funnel] feature39-steal entity={} weapon={} originalOwner={} stealingOwner={} target={} request=0x{} size={} objectMessage=0x{} actionInterrupted=true nextState=MOVING attacksPreserved={}",
                getId(), getSourceWeaponId(), originalOwner.getId(), candidate.getId(),
                originalOwner.getId(),
                Integer.toHexString(SourceFunnelStealRuntime.REQUEST_OPCODE),
                SourceFunnelStealRuntime.REQUEST_SIZE,
                Integer.toHexString(
                        SourceFunnelStealRuntime.TARGET_CHANGE_OBJECT_MESSAGE),
                entityData.get(FUNNEL_ATTACK_COUNT));
        return originalOwner;
    }

    private net.minecraft.world.entity.LivingEntity attemptSourceFangSteal(
            net.minecraft.world.entity.LivingEntity currentTarget) {
        if (level().isClientSide || entityData.get(FAKE_FUNNEL_PROXY)
                || fangActorProfile == null || !fangActorProfile.feature39Hijackable()
                || entityData.get(FUNNEL_STOLEN)
                || entityData.get(FUNNEL_STEAL_REQUEST_COUNT) > 0
                || getSourceFangState() == SourceFangSteering.State.TERMINAL_NOOP
                || !(getOwner() instanceof UnitEntity originalOwner)
                || !originalOwner.isAlive()) {
            return currentTarget;
        }
        UnitEntity candidate = findFeature39StealCandidate(originalOwner, false);
        if (candidate == null) {
            return currentTarget;
        }
        entityData.set(FUNNEL_STEAL_REQUEST_COUNT, 1);
        entityData.set(FUNNEL_ORIGINAL_OWNER_ID, originalOwner.getId());
        funnelOriginalOwnerUuid = originalOwner.getUUID();
        entityData.set(FUNNEL_STOLEN, true);
        setOwner(candidate);
        entityData.set(FUNNEL_STEALING_OWNER_ID, candidate.getId());
        entityData.set(TARGET_ID, originalOwner.getId());
        fangTurnAtWaypoint = false;
        fangForwardGate = false;
        enterSourceFangFind(originalOwner);
        CapsuleArena.LOGGER.info(
                "[Arena fang] feature39-steal entity={} weapon={} originalOwner={} stealingOwner={} target={} request=0x{} size={} objectMessage=0x{} nextState=FIND attacksPreserved={}",
                getId(), getSourceWeaponId(), originalOwner.getId(), candidate.getId(),
                originalOwner.getId(),
                Integer.toHexString(SourceFunnelStealRuntime.REQUEST_OPCODE),
                SourceFunnelStealRuntime.REQUEST_SIZE,
                Integer.toHexString(SourceFunnelStealRuntime.TARGET_CHANGE_OBJECT_MESSAGE),
                entityData.get(FANG_ATTACK_COUNT));
        return originalOwner;
    }

    private @org.jetbrains.annotations.Nullable UnitEntity findFeature39StealCandidate(
            UnitEntity originalOwner, boolean requireType2Gate) {
        double radius = ArenaCombatSpatialAdapter.toMinecraftRange(
                SourceFunnelStealRuntime.STRICT_RADIUS_RAW);
        List<UnitEntity> candidates = level().getEntitiesOfClass(
                UnitEntity.class, getBoundingBox().inflate(radius),
                candidate -> candidate != originalOwner && candidate.isAlive());
        candidates.sort(java.util.Comparator.comparingInt(
                net.minecraft.world.entity.Entity::getId));
        for (UnitEntity candidate : candidates) {
            int candidateUnitId;
            try {
                candidateUnitId = Integer.parseInt(candidate.getUnitId());
            } catch (NumberFormatException exception) {
                continue;
            }
            boolean clientEligibleUnit =
                    SourceFunnelStealRuntime.isClientEligibleUnitId(candidateUnitId);
            boolean feature39Active = SourceFunnelStealRuntime.hasSelectedFeature39(candidate.getSourceActiveUnitSkillIds());
            Vec3 candidateOrigin = candidate.getSourceCombatOrigin();
            double sourceDistanceRaw = SourceFunnelLinkedTargetRuntime.sourceDistanceRaw(
                    getX(), getY(), getZ(),
                    candidateOrigin.x, candidateOrigin.y, candidateOrigin.z,
                    ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK);
            boolean admitted = requireType2Gate
                    ? SourceFunnelStealRuntime.canTransfer(
                            funnelActorProfile.actorTypeRaw(), false, false,
                            originalOwner.isAlive(), candidate.isAlive(),
                            clientEligibleUnit, feature39Active,
                            sourceDistanceRaw)
                    : SourceFunnelStealRuntime.canTransferFang(
                            fangActorProfile.feature39Hijackable(), false,
                            originalOwner.isAlive(), candidate.isAlive(),
                            clientEligibleUnit, feature39Active,
                            sourceDistanceRaw);
            if (admitted) {
                return candidate;
            }
        }
        return null;
    }

    private void enterSourceFunnelMoving(
            net.minecraft.world.entity.LivingEntity target) {
        setSourceFunnelState(SourceFunnelState.MOVING);
        setSourceFunnelPresentationActive(true);
        funnelMoveElapsedSourceUpdates = 0;
        funnelWaypointCount = 0;
        planSourceFunnelWaypoint(target);
        entityData.set(END_X, (float) position().x);
        entityData.set(END_Y, (float) position().y);
        entityData.set(END_Z, (float) position().z);
    }

    private void planSourceFunnelWaypoint(net.minecraft.world.entity.LivingEntity target) {
        // Deferred handles / old NBT have no recoverable birth geometry. Freeze
        // one explicitly approximate fallback, never resize every replan.
        snapshotSourceFunnelOrbitRadius(target, false);
        Vec3 targetCenter = sourceCombatOrigin(target);
        funnelWaypoint = SourceFunnelMotion.planWaypoint(
                position(), targetCenter, funnelWaypointCount,
                ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK,
                funnelOrbitRadiusRaw,
                getOwner() instanceof UnitEntity owner
                        ? owner.nextSourceFunnelWaypointDirection() : Vec3.ZERO);
        // 63F800 writes look at waypoint planning, not on every movement step.
        writeSourceFunnelLook(funnelWaypoint.subtract(position()));
    }

    private void snapshotSourceFunnelOrbitRadius(
            net.minecraft.world.entity.LivingEntity target, boolean atBirth) {
        if (funnelOrbitRadiusInitialized) return;
        if (target instanceof UnitEntity machine && machine.getUnitDefinition() != null) {
            var profile = machine.getUnitDefinition().getSourceMovementProfile();
            if (profile != null) {
                funnelOrbitRadiusRaw = SourceFunnelMotion.orbitRadiusRaw(
                        profile.unitExtentRaw31E(), profile.unitScaleRaw25B());
                funnelOrbitRadiusInitialized = true;
                funnelOrbitRadiusApproximate = !atBirth;
                return;
            }
        }
        // Foreign Minecraft entities have no original spec; use collision half-width.
        funnelOrbitRadiusRaw = (float) (100.0 + target.getBbWidth() * .5
                * ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK);
        funnelOrbitRadiusInitialized = true;
        funnelOrbitRadiusApproximate = true;
    }

    private void enterSourceFunnelShooting(
            net.minecraft.world.entity.LivingEntity target) {
        setSourceFunnelState(SourceFunnelState.SHOOTING);
        setSourceFunnelPresentationActive(true);
        // Consume the selected model's literal event sequence, not a frame-10 template.
        // Normal vtable+40 initializes shared +A14 from actor+2CF*60.
        var action = funnelActorProfile.actionForFunnelId(entityData.get(FUNNEL_ID));
        funnelNextAttackPoint = 0;
        funnelDirectionLocked=false;
        funnelShootingEntryAnimateUpdates = funnelSecondaryTarget
                ? SourceFunnelActorProfile.SPECIAL_OBJECT_ENTRY_ANIMATE_UPDATES : 0;
        funnelShootingElapsedSourceUpdates = funnelShootingEntryAnimateUpdates;
        entityData.set(FUNNEL_SHOOTING_ELAPSED, funnelShootingElapsedSourceUpdates);
        funnelStateRemainingSourceUpdates = funnelActorProfile.shootingDurationSourceUpdates();
        Vec3 endpoint = sourceCombatOrigin(target);
        entityData.set(END_X, (float) endpoint.x);
        entityData.set(END_Y, (float) endpoint.y);
        entityData.set(END_Z, (float) endpoint.z);
        setDeltaMovement(Vec3.ZERO);
    }

    private void enterSourceFunnelReady() {
        setSourceFunnelState(SourceFunnelState.READY);
        entityData.set(TARGET_ID,-1);funnelSecondaryTarget=false;
        funnelStateRemainingSourceUpdates=SourceFunnelActorProfile.readyEntrySourceUpdates(getSourceFunnelId());
        funnelWaypointCount=0;funnelReadyWaypointActive=false;
        funnelWaitPoseSourceUpdates=0;
        // CFunnelFSM Ready entry 0x00646130 stops both +9E0/+9E4 tale
        // CSwordLights and hides the actor; Ready release 0x0063E610
        // performs the exact inverse before the next active state.
        entityData.set(FUNNEL_MODEL_VISIBLE, false);
        if(getSourceFunnelSwordLightControls().commandSerial()>0)publishSourceFunnelTailControl(false);
        setDeltaMovement(Vec3.ZERO);
    }

    private void enterSourceFunnelMissionComplete() {
        setSourceFunnelState(SourceFunnelState.MISSION_COMPLETE);
        setSourceFunnelPresentationActive(true);
        funnelStateRemainingSourceUpdates = funnelActorProfile != null
                && funnelActorProfile.actorTypeRaw() == 4 ? 0
                : SourceFunnelActorProfile.MISSION_COMPLETE_DURATION_SOURCE_UPDATES;
        setDeltaMovement(Vec3.ZERO);
    }

    private void setSourceFunnelPresentationActive(boolean active) {
        entityData.set(FUNNEL_MODEL_VISIBLE, active);
        boolean playing=active&&getSourceFunnelSwordLightProfile().enabled();
        // Initial/Move/Shooting display transitions are not additional Plays.
        // A Ready release changes the stopped latch and publishes a real edge.
        if(playing!=isSourceFunnelSwordLightPlaying())publishSourceFunnelTailControl(playing);
    }
    private void publishSourceFunnelTailControl(boolean playing){
        if(level().isClientSide)throw new IllegalStateException("server owns funnel tail controls");
        entityData.set(FUNNEL_SWORD_LIGHT_CONTROLS,getSourceFunnelSwordLightControls().command(playing).encode());
    }

    private void fireSourceFunnelAttack(
            net.minecraft.world.entity.LivingEntity target) {
        if (getOwner() instanceof UnitEntity owner && target.isAlive()) {
            funnelLastAttackSourceUpdate = funnelShootingElapsedSourceUpdates;
            entityData.set(FUNNEL_ATTACK_COUNT,
                    entityData.get(FUNNEL_ATTACK_COUNT) + 1);
            Vec3 start=getSourceFunnelRayOrigin();
            var originalCreator=isSourceFunnelStolen()?resolveSourceStolenFunnelOriginalOwner():owner;
            if(getSourceActorOriginVersion()==0&&!isSourceFunnelStolen()) {
                var legacy=owner.recoverLegacySourceActorOrigin(getSourceWeaponId());
                entityData.set(ACTOR_ORIGIN_VERSION,1);
                entityData.set(ACTOR_BANK_INDEX,legacy==null?-1:legacy.bankIndex());
                entityData.set(ACTOR_WEAPON_SLOT,legacy==null?-1:legacy.slot());
            }
            if(start==null||originalCreator==null||getSourceActorOriginVersion()!=1)return;
            var ray=new dev.capsulearena.combat.SourceRangedScriptSession.Ray(
                    dev.capsulearena.combat.SourceFunnelCreatorAim.point(sourceFangVector(start.subtract(position()))),
                    dev.capsulearena.combat.SourceFunnelCreatorAim.direction(sourceFangVector(getSourceModelForward())));
            boolean custom=!funnelActorProfile.rangedScriptFunction().isBlank();
            var aim=custom?originalCreator.sourceFunnelCreatorAim(position()):null;
            if(custom&&aim==null) {
                CapsuleArena.LOGGER.error("[Arena Funnel Lua] missing fresh original-creator camera basis actor={} creator={}",getId(),originalCreator.getId());
                return;
            }
            lastFunnelAttackPlan=dev.capsulearena.combat.SourceFunnelAttackPrograms.compile(funnelActorProfile,ray,aim);
            funnelCreatorAimRight=aim==null?null:aim.right();
            funnelScriptInvocationCount++;
            funnelCreatorAimCamera=custom&&originalCreator.getControllingPassenger() instanceof net.minecraft.world.entity.player.Player;
            try {
                for(var request:lastFunnelAttackPlan.rays()) {
                    currentFunnelRayFactory=request;funnelRayFactoryCount++;
                    // 641CF0 never reads param2/node. Keep the callback label in
                    // provenance, but never invent a FUNNEL_01 muzzle rebinding.
                    var point=position().add(minecraftFangVector(dev.capsulearena.combat.SourceFunnelCreatorAim.point(request.ray().position())));
                    var forward=minecraftFangVector(dev.capsulearena.combat.SourceFunnelCreatorAim.direction(request.ray().direction()));
                    fireSourceFunnelRay(owner,originalCreator,point,forward);
                }
            } finally { currentFunnelRayFactory=null; }
            // Firing Sound3D belongs to the model OBS event, once per source
            // event, not once per Lua ray or a second server 0057 sound.
            CapsuleArena.LOGGER.info("[Arena Funnel Lua] actor={} weapon={} callback={} sourceUpdate={} factories={} attackBudget={}/{}",
                    getId(),getSourceWeaponId(),lastFunnelAttackPlan.function(),funnelLastAttackSourceUpdate,
                    lastFunnelAttackPlan.rays().size(),entityData.get(FUNNEL_ATTACK_COUNT),funnelActorProfile.attackLimit());
        }
    }
    private void fireSourceFunnelRay(UnitEntity owner,UnitEntity originalCreator,Vec3 start,Vec3 forward) {
            var ray=owner.traceSourceActorRay(originalCreator,getSourceActorOrigin(),start,forward,funnelActorProfile.rangeRaw());
            if(ray==null)return; // invalid source/pose cannot fabricate a hit
            var shotKey=beginActorShot();
            var victim=ray.target();
            var contactKey=victim==null?null:beginActorContact(victim);
            publishSourceTraceSegment(start,ray.endpoint(),contactKey,shotKey);
            if(victim!=null)applyOwnedSourceHit(owner,victim,contactKey);
            // 6958E0 param4==1 gates endpoint impact independently of living
            // damage. Empty range misses have trace only, not a fake victim.
            if(victim!=null||ray.terrainImpact())publishContinuingActorImpact(victim,ray.endpoint(),contactKey,shotKey,
                    ray.terrainImpact(),originalCreator);
    }
    public dev.capsulearena.combat.SourceRangedScriptSession.FactoryRequest getCurrentFunnelRayFactory(){return currentFunnelRayFactory;}
    public dev.capsulearena.combat.SourceFunnelAttackPrograms.Plan getLastFunnelAttackPlan(){return lastFunnelAttackPlan;}
    public int getSourceFunnelScriptInvocationCount(){return funnelScriptInvocationCount;}
    public int getSourceFunnelRayFactoryCount(){return funnelRayFactoryCount;}
    public boolean sourceFunnelCreatorAimUsedCamera(){return funnelCreatorAimCamera;}
    public dev.capsulearena.combat.SourceRangedScriptSession.Vector getFunnelCreatorAimRight(){return funnelCreatorAimRight;}

    /** A continuing actor needs a separate visual envelope; never apply damage here. */
    private void publishContinuingActorImpact(net.minecraft.world.entity.LivingEntity target,Vec3 contact,dev.capsulearena.combat.ActorContactKey contactKey) {
        publishContinuingActorImpact(target,contact,contactKey,null,false,null);
    }
    private void publishContinuingActorImpact(net.minecraft.world.entity.LivingEntity target,Vec3 contact,dev.capsulearena.combat.ActorContactKey contactKey,dev.capsulearena.combat.ActorShotKey shotKey,
            boolean terrainContact,UnitEntity originalCreator) {
        boolean funnelTerrain=getDeliveryKind()==WeaponDeliveryKind.FUNNEL&&terrainContact&&target==null;
        // 6444AF's type6 allocation does not require 6958E0's endpoint +E0 ZFX.
        if (getImpactEffectPath().isBlank()&&(!funnelTerrain||getProjectileTexturePath().isBlank()))return;
        if (!(getOwner() instanceof net.minecraft.world.entity.LivingEntity owner)) return;
        // Preserve original creator property9 for distant terrain admission,
        // independently of stolen-actor living damage credit/feedback.
        if(funnelTerrain){if(originalCreator==null)return;owner=originalCreator;}
        ArenaProjectileEntity impact = dev.capsulearena.ModEntities.PROJECTILE.get().create(level());
        if (impact == null) return;
        SourceHitReactionProfile reaction = new SourceHitReactionProfile(
                getSourceWeaponId(), getHitType(), entityData.get(HURT_TYPE_RAW),
                entityData.get(STUN_BASE_RAW), entityData.get(STUN_FINAL_RAW), entityData.get(STUN_BASE_RAW),
                dev.capsulearena.combat.SourceUnitHurtState.NORMAL, 0, false,
                entityData.get(KNOCKBACK_RAW), getImpactEffectPath(),
                "source-continuing-actor-contact-presentation-only",
                entityData.get(HURT_TYPE_RAW),
                SourceHitReactionProfile.actorCommandSource(getDeliveryKind()));
        // Native Weapon+11C is independent of the actor model's scale.
        impact.configureImpact(owner, reaction, contact, target==null?-1:target.getId(),getImpactScaleRaw());
        if(getDeliveryKind()==WeaponDeliveryKind.FUNNEL){
            // Retain the same ray snapshot for 6958E0's end-forward*5/basis.
            // MC closest AABB/voxel intersection; native OBB/mesh parity OPEN.
            impact.entityData.set(CONTINUING_RAY_IMPACT,true);
            impact.publishSourceTraceSegment(getSourceTraceStart(),getSourceTraceEnd());
            impact.entityData.set(MC_ACTOR_SHOT_KEY,shotKey==null?"":shotKey.encode());
            if(funnelTerrain){
                impact.entityData.set(PROJECTILE_TEXTURE_PATH,getProjectileTexturePath());
                impact.entityData.set(PROJECTILE_VISUAL_SCALE_RAW,getProjectileVisualScaleRaw());
                impact.entityData.set(PROJECTILE_VISUAL_LIFETIME_MS_RAW,getProjectileVisualLifetimeMsRaw());
                impact.entityData.set(PROJECTILE_VISUAL_FLAG_42_RAW,getProjectileVisualFlag42Raw());
                impact.entityData.set(PROJECTILE_VISUAL_FLAG_43_RAW,getProjectileVisualFlag43Raw());
                impact.entityData.set(RAY_TERRAIN_CONTACT,true);
            }
        }
        impact.setActorContactKey(contactKey);
        level().addFreshEntity(impact);
    }

    private void restoreSourceFunnelProfileIfNeeded() {
        if (funnelActorProfile == null && getDeliveryKind() == WeaponDeliveryKind.FUNNEL) {
            funnelActorProfile = SourceFunnelActorProfile.forWeapon(getSourceWeaponId());
        }
    }

    private void sampleSourceFunnelPose(String action,float sourceFrame) {
        if(level().isClientSide||isSourceFakeFunnelProxy()||!funnelRayPoseFailure.isEmpty())return;
        try {
            if(funnelRayPose==null) {
                funnelRayPose=dev.capsulearena.combat.SourceFunnelRayPose.openPackaged(getProjectileModelPath());
                if(pendingFunnelRayPose!=null) {
                    var tag=pendingFunnelRayPose;
                    funnelRayPose.restore(new dev.capsulearena.combat.SourceFunnelRayPose.State(tag.getString("Model"),
                            readFunnelPoseRows(tag,"World",16),readFunnelPoseRows(tag,"Local",16),readFunnelPoseRows(tag,"Sqt",10)));
                    pendingFunnelRayPose=null;
                }
            }
            if(funnelRayPose.hasNamedAnchor())funnelRayPose.sample(action,Math.min(sourceFrame,funnelRayPose.terminalFrame(action)));
        }catch(dev.capsulearena.combat.SourceFunnelRayPose.PoseUnavailableException|IllegalArgumentException error) {
            funnelRayPoseFailure=error.toString();
            CapsuleArena.LOGGER.error("[Arena Funnel ray] unavailable pose entity={} model={} reason={}",getId(),getProjectileModelPath(),funnelRayPoseFailure);
        }
    }
    /** Live source node -> declared MC scene adapter, never a camera/target-centre origin. */
    public Vec3 getSourceFunnelRayOrigin() {
        if(funnelRayPose==null||!funnelRayPoseFailure.isEmpty()||!hasSourceFunnelModelBasis())return null;
        var pose=funnelRayPose.currentPose();
        if(pose instanceof dev.capsulearena.combat.SourceFunnelRayPose.ActorSceneFallback)return position();
        var p=((dev.capsulearena.combat.SourceFunnelRayPose.NamedAnchor)pose).modelPoint();
        return minecraftFangVector(getSourceFunnelSceneBasis().modelPointToWorld(new dev.capsulearena.combat.SourceRangedAimRuntime.Vec3(p.x(),p.y(),p.z()),sourceFangVector(position()),getProjectileScaleRaw()));
    }
    public String getSourceFunnelRayPoseFailure(){return funnelRayPoseFailure;}
    public boolean isSourceFunnelDirectionLocked(){return funnelDirectionLocked;}
    private static float[][] readFunnelPoseRows(CompoundTag tag,String key,int width) {
        if(!tag.contains(key,11))return null;
        int[] bits=tag.getIntArray(key);
        if(bits.length%width!=0||bits.length/width>4096)throw new IllegalArgumentException("invalid Funnel pose buffer "+key);
        float[][] rows=new float[bits.length/width][width];
        for(int i=0;i<bits.length;i++)rows[i/width][i%width]=Float.intBitsToFloat(bits[i]);
        return rows;
    }
    private static void writeFunnelPoseRows(CompoundTag tag,String key,float[][] rows,int width) {
        if(rows==null)return;
        int[] bits=new int[rows.length*width];
        for(int i=0;i<bits.length;i++)bits[i]=Float.floatToRawIntBits(rows[i/width][i%width]);
        tag.putIntArray(key,bits);
    }

    private SourceFunnelState getSourceFunnelState() {
        return SourceFunnelState.fromSourceIndex(entityData.get(FUNNEL_STATE));
    }

    private void setSourceFunnelState(SourceFunnelState state) {
        // Pending legacy inference never crosses a new action or target-change entry.
        funnelLegacyShootingTimerPending = false;
        entityData.set(FUNNEL_STATE, state.sourceIndex());
        entityData.set(FUNNEL_VISITED_STATE_MASK,
                entityData.get(FUNNEL_VISITED_STATE_MASK) | (1 << state.sourceIndex()));
    }

    private void restoreSourceFangProfileIfNeeded() {
        if (fangActorProfile == null && getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE) {
            fangActorProfile = SourceFangActorProfile.forWeapon(getSourceWeaponId());
        }
    }

    private boolean isSourceFangStrikeState() {
        SourceFangSteering.State state = getSourceFangState();
        return state == SourceFangSteering.State.FIRST
                || state == SourceFangSteering.State.FIND;
    }

    private void setSourceFangState(SourceFangSteering.State state) {
        entityData.set(FANG_STATE, state.sourceIndex());
        entityData.set(FANG_VISITED_STATE_MASK,
                entityData.get(FANG_VISITED_STATE_MASK) | (1 << state.sourceIndex()));
    }

    private Vec3 sourceFangTargetWaypoint(
            net.minecraft.world.entity.LivingEntity target) {
        Vec3 center = sourceCombatOrigin(target);
        double offset = ArenaCombatSpatialAdapter.toMinecraftRange(
                SourceFangSteering.TARGET_WAYPOINT_OFFSET_RAW);
        return switch (Math.floorMod(fangWaypointIndex, 6)) {
            case 1 -> center.add(-offset, 0.0, 0.0);
            case 2 -> center.add(offset, 0.0, 0.0);
            case 3 -> center.add(0.0, offset, 0.0);
            case 4 -> center.add(-offset, -offset, 0.0);
            case 5 -> center.add(offset, -offset, 0.0);
            default -> center;
        };
    }

    private void enterSourceFangDelay(net.minecraft.world.entity.LivingEntity target) {
        restoreSourceFangProfileIfNeeded();
        setSourceFangState(SourceFangSteering.State.DELAY);
        // Source: target unit +0x31E * +0x25B + 20. Packaged original units carry
        // that exact value. Foreign Minecraft mobs necessarily use their
        // collision half-width because they have no original unit-spec record.
        if (target instanceof UnitEntity machine
                && machine.getUnitDefinition() != null
                && machine.getUnitDefinition().getSourceMovementProfile() != null) {
            fangDelayPrimaryRemainingRaw = machine.getUnitDefinition()
                    .getSourceMovementProfile().fangDelayExtentRaw();
        } else {
            fangDelayPrimaryRemainingRaw = target != null
                    ? (float) (target.getBbWidth() * 0.5 * ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK + 20.0) : 20.0f;
        }
        fangDelaySecondaryRemainingRaw = SourceFangSteering.DELAY_SECOND_DISTANCE_RAW;
    }

    private void enterSourceFangTurn() {
        setSourceFangState(SourceFangSteering.State.TURN);
        fangTurnRemainingUpdates = SourceFangSteering.TURN_DURATION_UPDATES;
        fangTurnAtWaypoint = false;
        fangTurnOrbitRadians = 0.0;
        fangTurnApproachRadians = 0.0;
        fangWaypoint = position().add(0.0,
                ArenaCombatSpatialAdapter.toMinecraftRange(
                        SourceFangSteering.TURN_WAYPOINT_HEIGHT_RAW), 0.0);
    }

    private void enterSourceFangFind(net.minecraft.world.entity.LivingEntity target) {
        restoreSourceFangProfileIfNeeded();
        setSourceFangState(SourceFangSteering.State.FIND);
        entityData.set(FANG_CONTACT_COUNT, 0);
        fangTurnRadians = 0.0;
        damageApplied = false;
        var basis = dev.capsulearena.combat.SourceFangOrientation.target(sourceFangVector(sourceFangTargetWaypoint(target).subtract(position())));
        publishSourceModelBasis(minecraftFangVector(basis.forward()), minecraftFangVector(basis.secondary()));
        entityData.set(FANG_ROLL_RADIANS, 0.0f);
        if (fangActorProfile != null) {
            entityData.set(MAX_TRAVEL, sourceRangeConsumed
                    + ArenaCombatSpatialAdapter.toMinecraftRange(fangActorProfile.rangeRaw()));
        }
    }

    private void enterSourceFangForward(Vec3 direction) {
        setSourceFangState(SourceFangSteering.State.FORWARD);
        fangForwardTravelRaw = 0.0f;
        Vec3 normalized = direction.lengthSqr() > 1.0E-8
                ? direction.normalize() : new Vec3(0.0, 0.0, 1.0);
        fangWaypoint = position().add(normalized.scale(
                ArenaCombatSpatialAdapter.toMinecraftRange(
                        SourceFangSteering.FORWARD_WAYPOINT_DISTANCE_RAW)));
    }

    private Vec3 integrateSourceFangFirst(Vec3 velocity, Vec3 targetDelta) {
        if (targetDelta.length() < SourceFangSteering.minecraftMissArmDistance()) {
            fangMissArmed = true;
        }
        SourceFangSteering.Step step = new SourceFangSteering.Step(
                velocity.lengthSqr() > 1.0E-8
                        ? velocity.normalize() : new Vec3(0.0, 0.0, 1.0),
                fangTurnRadians, 0.0, false);
        for (int sourceUpdate = 0;
             sourceUpdate < movementSourceUpdates;
             sourceUpdate++) {
            step = SourceFangSteering.firstStep(
                    step.direction(), targetDelta, step.turnRadians(),
                    fangProfile, fangMissArmed);
            if (step.writesBasis()) publishSourceModelBasis(step.direction(), getSourceModelSecondary());
            if (step.detachTarget()) {
                detachSourceFangFirst(velocity.length()
                        * ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK / movementSourceUpdates);
                break;
            }
        }
        fangTurnRadians = step.turnRadians();
        return step.direction().scale(velocity.length());
    }

    private void detachSourceFangFirst(double minecraftSpeedPerTick) {
        if (fangDetached) return;
        fangDetached = true;
        entityData.set(TARGET_ID, -1);
        int resetRangeRaw = getOwner() instanceof UnitEntity machine
                ? machine.nextSourceFangMissRangeRaw() : 1000;
        lastFangMissRangeRaw = resetRangeRaw;
        float remainingRange = ArenaCombatSpatialAdapter.toMinecraftRange(resetRangeRaw);
        entityData.set(MAX_TRAVEL, sourceRangeConsumed + remainingRange);
        if (minecraftSpeedPerTick > 0.0 && Double.isFinite(minecraftSpeedPerTick)) {
            entityData.set(LIFE_TICKS,
                    ArenaCombatSpatialAdapter.projectileTravelTicks(
                            remainingRange, (float) minecraftSpeedPerTick));
        }
        CapsuleArena.LOGGER.info(
                "[Arena projectile] fang-first-miss-detach entity={} weapon={} armed={} resetRangeRaw={}",
                getId(), getSourceWeaponId(), fangMissArmed, resetRangeRaw);
    }

    private int sourceVisualRetentionTicks() {
        return SourceProjectileVisualPlan.compile(
                getTrailTexturePath(), getProjectileTexturePath(),
                getProjectileVisualScaleRaw(), getProjectileVisualLifetimeMsRaw(),
                getProjectileVisualFlag42Raw(), getProjectileVisualFlag43Raw())
                .minecraftDecalRetentionTicks();
    }

    /**
     * Minecraft voxel adapter for source CTerrainDecal height-field projection.
     * The source ignores the projectile Y for geometry and samples terrain below
     * its X/Z footprint; Minecraft therefore clips downward to the first solid
     * collision surface and applies the literal one-source-unit lift.
     */
    public Vec3 projectSourceDecalOntoTerrain(Vec3 sourcePosition) {
        if (sourcePosition == null) return null;
        double minimumY = level().getMinBuildHeight() - 1.0;
        Vec3 from = new Vec3(sourcePosition.x,
                Math.max(sourcePosition.y + 0.01, minimumY + 1.0),
                sourcePosition.z);
        Vec3 to = new Vec3(sourcePosition.x, minimumY, sourcePosition.z);
        net.minecraft.world.phys.BlockHitResult hit = level().clip(
                new net.minecraft.world.level.ClipContext(
                        from, to,
                        net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE,
                        this));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        float lift = SourceProjectileVisualPlan.compile(
                getTrailTexturePath(), getProjectileTexturePath(),
                getProjectileVisualScaleRaw(), getProjectileVisualLifetimeMsRaw(),
                getProjectileVisualFlag42Raw(), getProjectileVisualFlag43Raw())
                .minecraftTerrainSurfaceLift();
        return hit.getLocation().add(0.0, lift, 0.0);
    }

    private void updateMovingEndpoint(Vec3 velocity) {
        Vec3 direction = velocity.lengthSqr() > 1.0E-8 ? velocity.normalize() : new Vec3(0, 0, 1);
        Vec3 end = position().subtract(direction.scale(0.75));
        entityData.set(END_X, (float) end.x);
        entityData.set(END_Y, (float) end.y);
        entityData.set(END_Z, (float) end.z);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if(!level().isClientSide&&sourceRangedSpecialControl) {
            reportSourceRangedSpecial(result.getEntity() instanceof net.minecraft.world.entity.LivingEntity living?living:null,
                    result.getLocation(),true);
            damageApplied=true;
        }
        if (!level().isClientSide && getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE
                && result.getEntity() instanceof net.minecraft.world.entity.LivingEntity target
                && isSourceFangStrikeState()) {
            if (getOwner() instanceof UnitEntity owner && !damageApplied) {
                var contactKey=beginActorContact(target);
                applyOwnedSourceHit(owner, target,contactKey);
                damageApplied = true;
                entityData.set(FANG_ATTACK_COUNT,
                        entityData.get(FANG_ATTACK_COUNT) + 1);
                publishContinuingActorImpact(target, result.getLocation(),contactKey);
                fangWaypointIndex = (fangWaypointIndex + 1) % 6;
            }
            entityData.set(TARGET_ID, target.getId());
            enterSourceFangDelay(target);
            Vec3 direction = getDeltaMovement().lengthSqr() > 1.0E-8
                    ? getDeltaMovement().normalize() : new Vec3(0.0, 0.0, 1.0);
            Vec3 separated = result.getLocation().add(direction.scale(0.01));
            setPos(separated.x, separated.y, separated.z);
            CapsuleArena.LOGGER.info(
                    "[Arena fang] target-contact entity={} weapon={} target={} attacks={} next={}",
                    getId(), getSourceWeaponId(), target.getId(),
                    entityData.get(FANG_ATTACK_COUNT), getSourceFangState());
            return;
        }
        if (!level().isClientSide && getOwner() instanceof UnitEntity owner
                && !damageApplied) {
            if (isSourceRepairProjectile()) {
                net.minecraft.world.entity.LivingEntity repairLiving =
                        result.getEntity() instanceof net.minecraft.world.entity.LivingEntity living
                                ? living : null;
                var repairContact = repairLiving != null ? beginOrdinaryContact(repairLiving) : null;
                owner.applySourceRepairProjectileContact(
                        result.getEntity(),
                        getSourceWeaponId(),
                        entityData.get(SOURCE_SPECIAL_FEATURE_ID),
                        repairContact);
                if (repairContact != null && repairLiving != null) {
                    setOrdinaryContactKey(repairContact, repairLiving);
                }
                damageApplied = true;
            } else if (result.getEntity() instanceof net.minecraft.world.entity.LivingEntity target) {
                boolean wasPhaseEvading = target instanceof UnitEntity victim && victim.isSourcePhaseEvadeActive();
                // Only the direct living collision owns this visual contact. Splash
                // recipients keep independent keys, not a terrain blast's last victim.
                var contactKey = applyOwnedSourceHit(owner, target);
                if (!wasPhaseEvading && target instanceof UnitEntity victim && victim.isSourcePhaseEvadeActive()) {
                    // Incoming non-special projectile triggered Feature 40 phase evade:
                    // pass straight through without stopping or lingering on this target.
                    return;
                }
                setOrdinaryContactKey(contactKey, target);
                damageApplied = true;
            }
        }
        CapsuleArena.LOGGER.info(
                "[Arena projectile] entity-impact entity={} weapon={} target={} position={}",
                getId(), getSourceWeaponId(), result.getEntity().getId(), position());
        // This server is the authoritative request-emitting simulation. Native
        // 6761E0 writes9EC=!P=1 here:64D840 dispatches event2 immediately.
        // Replicated clients consume the owner's S2C status, not another timer.
        attemptSourceTerminalOwnerStatus();
        entityData.set(IMPACT_TARGET_ID, result.getEntity().getId());
        entityData.set(MOVING, false);
        entityData.set(LIFE_TICKS, Math.max(
                SOURCE_CONTACT_LINGER_TICKS, sourceVisualRetentionTicks()));
        setDeltaMovement(Vec3.ZERO);
        noPhysics = true;
    }

    @Override
    protected void onHitBlock(net.minecraft.world.phys.BlockHitResult result) {
        if(!level().isClientSide&&sourceRangedSpecialControl)
            reportSourceRangedSpecial(null,result.getLocation(),true);
        if (!level().isClientSide && getDeliveryKind() == WeaponDeliveryKind.FUNNEL) {
            restoreSourceFunnelProfileIfNeeded();
            int contacts = entityData.get(FUNNEL_CONTACT_COUNT) + 1;
            entityData.set(FUNNEL_CONTACT_COUNT, contacts);
            if (funnelActorProfile != null && contacts >= funnelActorProfile.contactLimit()) {
                CapsuleArena.LOGGER.info(
                        "[Arena funnel] contact-limit entity={} weapon={} contacts={} limit={}",
                        getId(), getSourceWeaponId(), contacts,
                        funnelActorProfile.contactLimit());
                enterSourceFunnelMissionComplete();
                return;
            }
            Vec3 velocity = getDeltaMovement();
            Vec3 reflected = switch (result.getDirection().getAxis()) {
                case X -> new Vec3(-velocity.x, velocity.y, velocity.z);
                case Y -> new Vec3(velocity.x, -velocity.y, velocity.z);
                case Z -> new Vec3(velocity.x, velocity.y, -velocity.z);
            };
            setDeltaMovement(reflected);
            Vec3 normal = new Vec3(
                    result.getDirection().getStepX(),
                    result.getDirection().getStepY(),
                    result.getDirection().getStepZ());
            Vec3 separated = result.getLocation().add(normal.scale(0.01));
            setPos(separated.x, separated.y, separated.z);
            updateMovingEndpoint(reflected);
            return;
        }
        if (!level().isClientSide && getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE) {
            restoreSourceFangProfileIfNeeded();
            int contacts = entityData.get(FANG_CONTACT_COUNT) + 1;
            entityData.set(FANG_CONTACT_COUNT, contacts);
            if (fangActorProfile != null && contacts >= fangActorProfile.contactLimit()) {
                CapsuleArena.LOGGER.info(
                        "[Arena fang] contact-limit entity={} weapon={} contacts={} limit={}",
                        getId(), getSourceWeaponId(), contacts,
                        fangActorProfile.contactLimit());
                discard();
                return;
            }
            Vec3 normal = result instanceof SourceBlockHitResult sourceHit
                    ? sourceHit.sourceContactNormal()
                    : new Vec3(
                            result.getDirection().getStepX(),
                            result.getDirection().getStepY(),
                            result.getDirection().getStepZ());
            lastSourceBlockContactNormal = normal;
            lastSourceBlockContactFaceCount =
                    result instanceof SourceBlockHitResult sourceHit
                            ? sourceHit.sourceContactFaceCount() : 1;
            if (lastSourceBlockContactFaceCount
                    > maximumSourceBlockContactFaceCount) {
                maximumSourceBlockContactFaceCount =
                        lastSourceBlockContactFaceCount;
                if (lastSourceBlockContactFaceCount >= 2) {
                    sourceCornerContactNormal = normal;
                }
            }
            if (contacts <= 3) {
                CapsuleArena.LOGGER.debug(
                        "[Arena fang] block-contact entity={} weapon={} block={} contacts={} faces={} normal={} start={} hit={} movement={}",
                        getId(), getSourceWeaponId(), result.getBlockPos(), contacts,
                        lastSourceBlockContactFaceCount, normal,
                        activeBlockContactUpdateStart, result.getLocation(),
                        activeBlockContactMovement);
            }
            Vec3 movement = activeBlockContactMovement != null
                    ? activeBlockContactMovement : getDeltaMovement();
            Vec3 updateStart = activeBlockContactUpdateStart != null
                    ? activeBlockContactUpdateStart
                    : result.getLocation().subtract(movement);
            SourceFangSurfaceContactRuntime.Response response =
                    SourceFangSurfaceContactRuntime.projectRemainingMotion(
                            updateStart, movement, result.getLocation(), normal);
            // The rest of this Minecraft tick consumes only the projected
            // remainder. The next tick resumes the literal actor SpeedRate
            // along the source chord direction.
            setDeltaMovement(response.projectedRemainder());
            double sourceSpeed = fangActorProfile != null
                    ? ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(
                            fangActorProfile.speedRateRaw()) * movementSourceUpdates
                            / ArenaCombatSpatialAdapter.SOURCE_UPDATES_PER_MINECRAFT_TICK : movement.length();
            pendingFangPostContactVelocity =
                    response.nextDirection().scale(sourceSpeed);
            Vec3 separated = result.getLocation().add(normal.scale(0.01));
            setPos(separated.x, separated.y, separated.z);
            updateMovingEndpoint(response.projectedRemainder());
            return;
        }
        super.onHitBlock(result);
        if (!level().isClientSide) {
            CapsuleArena.LOGGER.info(
                    "[Arena projectile] block-impact entity={} weapon={} block={} position={}",
                    getId(), getSourceWeaponId(), result.getBlockPos(), position());
            if (getImpactTargetId() == -1 && isMovingDelivery() && wasSourceMovingConstructor()
                    && !isSourceVisualOnly() && getOrdinaryShotKey() != null
                    && getOwner() instanceof UnitEntity owner) {
                owner.publishSourceProjectileTerrainSound(getSourceWeaponId(), getUUID());
            }
            attemptSourceTerminalOwnerStatus();
            entityData.set(IMPACT_TARGET_ID, -2);
            // Renderer fallback may project exactly one decal at this real
            // terrain contact.  Never set this for an airborne sample.
            entityData.set(RAY_TERRAIN_CONTACT, true);
            entityData.set(MOVING, false);
            entityData.set(LIFE_TICKS, Math.max(
                    SOURCE_CONTACT_LINGER_TICKS, sourceVisualRetentionTicks()));
            setDeltaMovement(Vec3.ZERO);
            noPhysics = true;
        }
    }

    public Vec3 getBeamEnd() {
        return new Vec3(entityData.get(END_X), entityData.get(END_Y), entityData.get(END_Z));
    }
    private boolean sourceRangedSpecialReported;
    private boolean sourceRangedSpecialControl;
    public void setSourceRangedSpecialControl(boolean enabled){
        if(enabled&&getOrdinaryShotKey()!=null)throw new IllegalArgumentException("special control cannot override ordinary producer");
        sourceRangedSpecialControl=enabled;
    }
    private void reportSourceRangedSpecial(@Nullable net.minecraft.world.entity.LivingEntity primary,Vec3 point,boolean collision) {
        if(level().isClientSide||!sourceRangedSpecialControl||sourceRangedSpecialReported)return;
        sourceRangedSpecialReported=true;
        if(getOwner() instanceof UnitEntity owner)owner.resolveSourceRangedSpecialProjectile(this,primary,point,collision);
    }

    public Vec3 getSourceTraceStart() {
        return new Vec3(
                (double) entityData.get(TRACE_ANCHOR_X)
                        + entityData.get(TRACE_START_X),
                (double) entityData.get(TRACE_ANCHOR_Y)
                        + entityData.get(TRACE_START_Y),
                (double) entityData.get(TRACE_ANCHOR_Z)
                        + entityData.get(TRACE_START_Z));
    }

    public Vec3 getSourceTraceEnd() {
        return new Vec3(
                (double) entityData.get(TRACE_ANCHOR_X)
                        + entityData.get(TRACE_END_X),
                (double) entityData.get(TRACE_ANCHOR_Y)
                        + entityData.get(TRACE_END_Y),
                (double) entityData.get(TRACE_ANCHOR_Z)
                        + entityData.get(TRACE_END_Z));
    }

    public int getSourceTraceSequence() { return entityData.get(TRACE_SEQUENCE); }

    public int getLifeTicks() { return entityData.get(LIFE_TICKS); }
    public int getBeamSegmentTicks() { return entityData.get(BEAM_SEGMENT_TICKS); }
    public boolean isBeamSegmentVisible() {
        return !isImpactOnly() && !isMovingDelivery() && getBeamSegmentTicks() > 0;
    }
    public int getSourceWeaponId() { return entityData.get(SOURCE_WEAPON_ID); }
    public int getSourceActorOriginVersion() { return entityData.get(ACTOR_ORIGIN_VERSION); }
    public SourceWeaponBank.ActorOrigin getSourceActorOrigin() {
        return new SourceWeaponBank.ActorOrigin(entityData.get(ACTOR_BANK_INDEX),
                entityData.get(ACTOR_WEAPON_SLOT), getSourceWeaponId());
    }
    public int getSourceCombatItemId() { return entityData.get(COMBAT_ITEM_ID); }
    public int getSourceCombatItemRootWeaponId() { return entityData.get(COMBAT_ITEM_ROOT_WEAPON_ID); }
    public int getSourceCombatItemChildIndex() { return entityData.get(COMBAT_ITEM_CHILD_INDEX); }
    public boolean isSourceCombatItemProjectile() {
        return getSourceCombatItemId() != 0 || getSourceCombatItemRootWeaponId() != 0
                || getSourceCombatItemChildIndex() != 0;
    }
    private void setSourceCombatItemOrigin(int itemId, int rootWeaponId, int childIndex) {
        if(itemId!=0&&getOrdinaryShotKey()!=null)throw new IllegalArgumentException("item cannot override ordinary producer");
        entityData.set(COMBAT_ITEM_ID, itemId);
        entityData.set(COMBAT_ITEM_ROOT_WEAPON_ID, rootWeaponId);
        entityData.set(COMBAT_ITEM_CHILD_INDEX, childIndex);
        if(itemId>0)applySourceMissileModelProfile(getSourceWeaponId(),true);
    }
    /** Resolve the actual child material, not the parent's or a unit's row. */
    public dev.capsulearena.combat.SourceCombatItemRegistry.UseWeaponProfile resolveSourceCombatItemWeapon() {
        var item = dev.capsulearena.combat.SourceCombatItemRegistry.get(getSourceCombatItemId());
        var root = dev.capsulearena.combat.SourceCombatItemRegistry.getUseWeapon(getSourceCombatItemRootWeaponId());
        int childIndex = getSourceCombatItemChildIndex();
        if (item == null || root == null || item.useWeaponId() != root.weaponId() || childIndex < 0)
            return null;
        if (childIndex == 0) return getSourceWeaponId() == root.weaponId() ? root : null;
        if (root.projectileSubWeapon().weaponId() != getSourceWeaponId()
                || childIndex > initializerInt(root.clientProjectile().projectileInitializerParameters(), "SetSubWeaponNum"))
            return null;
        return dev.capsulearena.combat.SourceCombatItemRegistry.getUseWeapon(getSourceWeaponId());
    }
    private dev.capsulearena.combat.OrdinaryContactKey applyOwnedSourceHit(UnitEntity owner, net.minecraft.world.entity.LivingEntity target) {
        var ordinary=beginOrdinaryContact(target);
        applyOwnedSourceHit(owner,target,beginActorContact(target),ordinary);
        return ordinary;
    }
    private void applyOwnedSourceHit(UnitEntity owner,net.minecraft.world.entity.LivingEntity target,dev.capsulearena.combat.ActorContactKey contactKey) {
        applyOwnedSourceHit(owner,target,contactKey,null);
    }
    private void applyOwnedSourceHit(UnitEntity owner,net.minecraft.world.entity.LivingEntity target,dev.capsulearena.combat.ActorContactKey contactKey,
            dev.capsulearena.combat.OrdinaryContactKey ordinaryContact) {
        if (isSourceVisualOnly()) return;
        if (isSourceCombatItemProjectile()) {
            var weapon = resolveSourceCombatItemWeapon();
            if (weapon == null) {
                CapsuleArena.LOGGER.error("[Arena projectile] invalid item origin entity={} item={} root={} child={} weapon={}",
                        getId(), getSourceCombatItemId(), getSourceCombatItemRootWeaponId(),
                        getSourceCombatItemChildIndex(), getSourceWeaponId());
                return; // Never silently reinterpret malformed item data as a unit shot.
            }
            owner.applySourceCombatItemProjectileHit(target, weapon, entityData.get(PACKET_DAMAGE),
                    entityData.get(KNOCKBACK_RAW), getHitType(), entityData.get(HURT_TYPE_RAW),
                    entityData.get(STUN_BASE_RAW), entityData.get(STUN_FINAL_RAW), getImpactEffectPath());
        } else if (isSourceFunnelStolen()) {
            var originalOwner = resolveSourceStolenFunnelOriginalOwner();
            boolean featureActive = SourceFunnelStealRuntime.hasSelectedFeature39(owner.getSourceActiveUnitSkillIds());
            boolean admittedGate;
            if (getDeliveryKind() == WeaponDeliveryKind.FUNNEL) {
                boolean shootingRecord = getSourceFunnelState() == SourceFunnelState.SHOOTING
                        || getSourceFunnelState() == SourceFunnelState.RANGED_SHOOTING;
                admittedGate = SourceFunnelStealRuntime.admitsStolenHit(
                        funnelActorProfile != null ? funnelActorProfile.actorTypeRaw() : -1,
                        shootingRecord, getSourceFunnelStealRequestCount(), owner.isAlive(), featureActive);
            } else if (getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE) {
                admittedGate = SourceFunnelStealRuntime.admitsStolenFangHit(
                        fangActorProfile != null && fangActorProfile.feature39Hijackable(),
                        getSourceFangState() != SourceFangSteering.State.TERMINAL_NOOP,
                        getSourceFunnelStealRequestCount(), owner.isAlive(), featureActive);
            } else {
                admittedGate = false;
            }
            boolean accepted = !entityData.get(FAKE_FUNNEL_PROXY)
                    && getSourceActorOriginVersion() == 1 && originalOwner != null
                    && admittedGate
                    && owner.applySourceStolenFunnelProjectileHit(target, originalOwner, getSourceActorOrigin(),
                            entityData.get(PACKET_DAMAGE), entityData.get(KNOCKBACK_RAW), getHitType(),
                            entityData.get(HURT_TYPE_RAW), entityData.get(STUN_BASE_RAW),
                            entityData.get(STUN_FINAL_RAW), getImpactEffectPath(),getId(),position(),sourceActorDamageFacing(),contactKey);
            if (!accepted) CapsuleArena.LOGGER.warn(
                    "[Arena stolen actor] rejected entity={} originalUuid={} bank={} slot={} weapon={}",
                    getId(), funnelOriginalOwnerUuid, entityData.get(ACTOR_BANK_INDEX),
                    entityData.get(ACTOR_WEAPON_SLOT), getSourceWeaponId());
        } else if (getSourceActorOriginVersion() != 0
                || getDeliveryKind() == WeaponDeliveryKind.FUNNEL
                || getDeliveryKind() == WeaponDeliveryKind.REMOTE_MELEE) {
            // Old saves have no bank tuple; only one matching owned actor slot
            // can recover it. Explicit malformed new data must never be healed,
            // including a changed delivery family that could bypass this gate.
            if (getSourceActorOriginVersion() == 0) {
                var legacy = owner.recoverLegacySourceActorOrigin(getSourceWeaponId());
                entityData.set(ACTOR_ORIGIN_VERSION, 1);
                entityData.set(ACTOR_BANK_INDEX, legacy != null ? legacy.bankIndex() : -1);
                entityData.set(ACTOR_WEAPON_SLOT, legacy != null ? legacy.slot() : -1);
            }
            boolean accepted = getSourceActorOriginVersion() == 1
                    && owner.applySourceActorProjectileHit(target, getSourceActorOrigin(), getDeliveryKind(),
                    entityData.get(KNOCKBACK_RAW), getHitType(), entityData.get(HURT_TYPE_RAW),
                    entityData.get(STUN_BASE_RAW), entityData.get(STUN_FINAL_RAW), getImpactEffectPath(),getId(),position(),sourceActorDamageFacing(),contactKey);
            if (!accepted) CapsuleArena.LOGGER.warn("[Arena actor] rejected origin entity={} version={} bank={} slot={} weapon={}",
                    getId(), getSourceActorOriginVersion(), entityData.get(ACTOR_BANK_INDEX),
                    entityData.get(ACTOR_WEAPON_SLOT), getSourceWeaponId());
        } else {
            owner.applySourceProjectileHit(target, getSourceWeaponId(), entityData.get(PACKET_DAMAGE),
                    entityData.get(KNOCKBACK_RAW), getHitType(), entityData.get(HURT_TYPE_RAW),
                    entityData.get(STUN_BASE_RAW), entityData.get(STUN_FINAL_RAW), getImpactEffectPath(),
                    isSourceManualSniperShot(),ordinaryContact);
        }
    }
    private Vec3 sourceActorDamageFacing() {
        if(getDeliveryKind()==WeaponDeliveryKind.REMOTE_MELEE && hasSourceFangModelBasis())return getSourceModelForward();
        if(hasSourceFunnelModelBasis())return getSourceModelForward();
        Vec3 delta=getBeamEnd().subtract(position());
        return delta.lengthSqr()>1E-8?delta.normalize():getDeltaMovement().lengthSqr()>1E-8?getDeltaMovement().normalize():getLookAngle();
    }
    private UnitEntity resolveSourceStolenFunnelOriginalOwner() {
        if (funnelOriginalOwnerUuid == null || !(level() instanceof net.minecraft.server.level.ServerLevel server))
            return null; // Legacy numeric handles alone cannot establish cross-reload identity.
        var original = server.getEntity(funnelOriginalOwnerUuid);
        return original instanceof UnitEntity machine ? machine : null;
    }
    @Override
    public void setOwner(@org.jetbrains.annotations.Nullable Entity owner) {
        var shot=getOrdinaryShotKey();
        if(shot!=null&&owner!=null&&!owner.getUUID().equals(shot.ownerUuid()))
            throw new IllegalArgumentException("ordinary owner is immutable");
        super.setOwner(owner);
        // A test actor remains owned after its creator is removed, transformed
        // or stolen. Ordinary world owners never acquire this reserved tag.
        if (owner != null && owner.getTags().contains(dev.capsulearena.test.ArenaTestFixtures.TAG))
            addTag(dev.capsulearena.test.ArenaTestFixtures.TAG);
    }

    @Override
    public Entity getOwner() {
        // Vanilla's projectile owner is sent at spawn, not on a later setOwner.
        // Server identity remains its saved UUID; the synced handle is client-only.
        if (level().isClientSide && isSourceFunnelStolen())
            return level().getEntity(entityData.get(FUNNEL_STEALING_OWNER_ID));
        return super.getOwner();
    }
    public boolean isSourceRepairProjectile() {
        return !isSourceCombatItemProjectile() && entityData.get(SOURCE_ATTACK_STYLE_RAW) == 3;
    }

    public int getBaseSpeedRateRaw() { return entityData.get(BASE_SPEED_RATE_RAW); }
    public int getDynamicSpeedAddRaw() { return entityData.get(DYNAMIC_SPEED_ADD_RAW); }
    public int getEffectiveSpeedRateRaw() { return entityData.get(EFFECTIVE_SPEED_RATE_RAW); }
    public WeaponHitType getHitType() { return WeaponHitType.fromSourceRaw(entityData.get(HIT_TYPE_RAW)); }
    public WeaponDeliveryKind getDeliveryKind() {
        return WeaponDeliveryKind.fromId(entityData.get(DELIVERY_KIND));
    }
    public float getBeamWidth() { return entityData.get(WIDTH); }
    public float getSourceCollisionWidthRaw() {
        return entityData.get(SOURCE_COLLISION_WIDTH_RAW);
    }
    public float getSourceCollisionHeightRaw() {
        return entityData.get(SOURCE_COLLISION_HEIGHT_RAW);
    }
    public float getSourceCollisionRadiusRaw() {
        return entityData.get(SOURCE_COLLISION_RADIUS_RAW);
    }
    public float getCollisionHalfWidthBlocks() {
        return ArenaCombatSpatialAdapter.toMinecraftProjectileCollisionHalfExtent(
                getSourceCollisionWidthRaw());
    }
    public float getCollisionHalfHeightBlocks() {
        return ArenaCombatSpatialAdapter.toMinecraftProjectileCollisionHalfExtent(
                getSourceCollisionHeightRaw());
    }
    /** Runtime cache/contact marker, not persistent recipient identity. Ordinary
     * contacts retain that identity in getOrdinaryContactKey().targetUuid(). */
    public int getImpactTargetId() { return entityData.get(IMPACT_TARGET_ID); }
    public boolean isMovingDelivery() { return entityData.get(MOVING); }
    public boolean isReturning() { return entityData.get(RETURNING); }
    public String getMuzzleEffectPath() { return entityData.get(MUZZLE_EFFECT_PATH); }
    public String getImpactEffectPath() { return entityData.get(IMPACT_EFFECT_PATH); }
    public String getTrailTexturePath() { return entityData.get(TRAIL_TEXTURE_PATH); }
    public float getTrailSizeRaw() { return entityData.get(TRAIL_SIZE_RAW); }
    public String getProjectileModelPath() { return entityData.get(PROJECTILE_MODEL_PATH); }
    public float getProjectileScaleRaw() { return entityData.get(PROJECTILE_SCALE_RAW); }
    public float getImpactScaleRaw(){return entityData.get(IMPACT_SCALE_RAW);}
    /** Constructor identity survives contact; MOVING is only current flight state. */
    public boolean wasSourceMovingConstructor(){return entityData.get(SOURCE_MODEL_BASIS_READY)
            ||entityData.get(MOVING)||getBaseSpeedRateRaw()>0;}
    public String getProjectileTexturePath() { return entityData.get(PROJECTILE_TEXTURE_PATH); }
    public float getProjectileVisualScaleRaw() {
        return entityData.get(PROJECTILE_VISUAL_SCALE_RAW);
    }
    public int getProjectileVisualLifetimeMsRaw() {
        return entityData.get(PROJECTILE_VISUAL_LIFETIME_MS_RAW);
    }
    public int getProjectileVisualFlag42Raw() {
        return entityData.get(PROJECTILE_VISUAL_FLAG_42_RAW);
    }
    public int getProjectileVisualFlag43Raw() {
        return entityData.get(PROJECTILE_VISUAL_FLAG_43_RAW);
    }
    public boolean isImpactOnly() { return entityData.get(IMPACT_ONLY); }
    public int getHurtTypeRaw() { return entityData.get(HURT_TYPE_RAW); }
    public float getPacketDamage() { return entityData.get(PACKET_DAMAGE); }
    public int getStunBaseRaw() { return entityData.get(STUN_BASE_RAW); }
    public int getStunFinalRaw() { return entityData.get(STUN_FINAL_RAW); }
    public void markClientRenderedFrame() { clientRenderedFrames++; }
    public int getClientRenderedFrames() { return clientRenderedFrames; }
    public void setSourceAttackMember(int member, boolean visualOnly) {
        entityData.set(SOURCE_ATTACK_MEMBER,member);entityData.set(SOURCE_VISUAL_ONLY,visualOnly);
    }
    public int getSourceAttackMember() { return entityData.get(SOURCE_ATTACK_MEMBER); }
    public boolean isSourceVisualOnly() { return entityData.get(SOURCE_VISUAL_ONLY); }
    public void markClientSourceModelDraw() { clientSourceModelDrawCount++; }
    public void markClientSourceModelDraw(float scale) {
        markClientSourceModelDraw();clientLastSubmittedModelScale=scale;
    }
    public float getClientLastSubmittedModelScale(){return clientLastSubmittedModelScale;}
    public long getClientSourceModelDrawCount() { return clientSourceModelDrawCount; }
    public int getClientMuzzleEffectId() { return clientMuzzleEffectId; }
    public void setClientMuzzleEffectId(int effectId) { clientMuzzleEffectId = effectId; }
    public int getClientTraceEffectSequence() { return clientTraceEffectSequence; }
    public void setClientTraceEffectSequence(int sequence) {
        clientTraceEffectSequence = sequence;
    }
    public int getClientImpactEffectId() { return clientImpactEffectId; }
    public void setClientImpactEffectId(int effectId) {
        clientImpactEffectId = effectId;
        observeImpactEvent("client-impact-effect-created");
    }
    public List<ClientDecalSample> getClientDecalSamples() {
        return List.copyOf(clientDecalSamples);
    }
    public int getClientTerrainDecalBirthTick() { return clientTerrainDecalBirthTick; }
    public boolean isHomingMissArmed() { return homingMissArmed; }
    public boolean isHomingDetached() { return homingDetached; }
    public int getLastHomingMissRangeRaw() { return lastHomingMissRangeRaw; }
    public double getFangTurnRadians() { return fangTurnRadians; }
    public boolean isFangMissArmed() { return fangMissArmed; }
    public boolean isFangDetached() { return fangDetached; }
    public int getLastFangMissRangeRaw() { return lastFangMissRangeRaw; }
    public SourceFangSteering.State getSourceFangState() {
        return SourceFangSteering.State.fromSourceIndex(entityData.get(FANG_STATE));
    }
    public int getSourceFangId() { return entityData.get(FANG_ID); }
    public int getSourceFangAttackCount() { return entityData.get(FANG_ATTACK_COUNT); }
    public int getSourceFangContactCount() { return entityData.get(FANG_CONTACT_COUNT); }
    public Vec3 getLastSourceBlockContactNormal() {
        return lastSourceBlockContactNormal;
    }
    public int getLastSourceBlockContactFaceCount() {
        return lastSourceBlockContactFaceCount;
    }
    public int getMaximumSourceBlockContactFaceCount() {
        return maximumSourceBlockContactFaceCount;
    }
    public Vec3 getSourceCornerContactNormal() {
        return sourceCornerContactNormal;
    }
    public SourceFangActorProfile getSourceFangActorProfile() {
        restoreSourceFangProfileIfNeeded();
        return fangActorProfile;
    }
    public float getFangDelayPrimaryRemainingRaw() {
        return fangDelayPrimaryRemainingRaw;
    }
    public float getFangDelaySecondaryRemainingRaw() {
        return fangDelaySecondaryRemainingRaw;
    }
    public int getFangPreMoveSampleCount() { return fangPreMoveSampleCount; }
    public boolean isFangPreMoveUsesPreviousSteer() { return fangPreMoveUsesPreviousSteer; }
    public Vec3 getFangLastPreMoveDelta() { return fangTelemetryPreMoveDelta; }
    public Vec3 getFangLastSteeredVelocity() { return fangTelemetrySteeredVelocity; }
    public int getFangTurnRemainingUpdates() { return fangTurnRemainingUpdates; }
    public int getFangWaypointIndex() { return fangWaypointIndex; }
    public boolean isFangTurnAtWaypoint() { return fangTurnAtWaypoint; }
    public boolean isFangForwardGate() { return fangForwardGate; }
    public double getFangTurnOrbitRadians() { return fangTurnOrbitRadians; }
    public double getFangTurnApproachRadians() { return fangTurnApproachRadians; }
    public float getSourceFangRollRadians() { return entityData.get(FANG_ROLL_RADIANS); }
    public boolean isSourceFangHoldingPosition() {
        return entityData.get(FANG_HOLD_POSITION);
    }
    public boolean hasVisitedSourceFangState(SourceFangSteering.State state) {
        return (entityData.get(FANG_VISITED_STATE_MASK)
                & (1 << state.sourceIndex())) != 0;
    }
    public SourceFunnelState getSourceFunnelRuntimeState() {
        return getSourceFunnelState();
    }
    public int getSourceFunnelId() { return entityData.get(FUNNEL_ID); }
    public int getSourceFunnelAttackCount() {
        return entityData.get(FUNNEL_ATTACK_COUNT);
    }
    public int getSourceFunnelContactCount() {
        return entityData.get(FUNNEL_CONTACT_COUNT);
    }
    public int getFunnelStateRemainingSourceUpdates() {
        return funnelStateRemainingSourceUpdates;
    }
    public int getFunnelNextAttackPoint() { return funnelNextAttackPoint; }
    public int getLastFunnelAttackSourceUpdate() { return funnelLastAttackSourceUpdate; }
    public int getFunnelShootingElapsedSourceUpdates() { return funnelShootingElapsedSourceUpdates; }
    public int getSyncedFunnelShootingElapsedSourceUpdates() { return entityData.get(FUNNEL_SHOOTING_ELAPSED); }
    public int getFunnelMoveElapsedSourceUpdates() {
        return funnelMoveElapsedSourceUpdates;
    }
    public int getFunnelWaypointCount() { return funnelWaypointCount; }
    public float getSourceFunnelOrbitRadiusRaw() { return funnelOrbitRadiusRaw; }
    public boolean isSourceFunnelOrbitRadiusInitialized() { return funnelOrbitRadiusInitialized; }
    public boolean isSourceFunnelOrbitRadiusApproximate() { return funnelOrbitRadiusApproximate; }
    public Vec3 getSourceFunnelAxis() { return funnelSourceAxis; }
    public int getFunnelAttackSoundSequence() { return funnelAttackSoundSequence; }
    public int getSourceFunnelTargetId() { return entityData.get(TARGET_ID); }
    public boolean isSourceFunnelModelVisible() {
        return entityData.get(FUNNEL_MODEL_VISIBLE);
    }
    public boolean isSourceFunnelSwordLightPlaying() {
        return getSourceFunnelSwordLightControls().playing();
    }
    public dev.capsulearena.combat.SourceSwordLightPlayback.Snapshot getSourceFunnelSwordLightControls(){
        return dev.capsulearena.combat.SourceSwordLightPlayback.Snapshot.decode(entityData.get(FUNNEL_SWORD_LIGHT_CONTROLS));
    }
    public SourceSwordLightProfile getSourceFunnelSwordLightProfile() {
        try {
            return new SourceSwordLightProfile(
                    entityData.get(FUNNEL_SWORD_LIGHT_WIDTH_RAW),
                    entityData.get(FUNNEL_SWORD_LIGHT_INTERPOLATION_RAW),
                    entityData.get(FUNNEL_SWORD_LIGHT_CENTER_ARGB),
                    entityData.get(FUNNEL_SWORD_LIGHT_EDGE_ARGB),
                    entityData.get(FUNNEL_SWORD_LIGHT_TEXTURE),
                    entityData.get(FUNNEL_SWORD_LIGHT_ALPHA_DECAY),
                    entityData.get(FUNNEL_SWORD_LIGHT_BLEND_MODE));
        } catch (IllegalArgumentException invalidSyncedProfile) {
            return SourceSwordLightProfile.NONE;
        }
    }
    public boolean isSourceFunnelSecondaryTarget() { return funnelSecondaryTarget; }
    public int getSourceFunnelShootingEntryAnimateUpdates() { return funnelShootingEntryAnimateUpdates; }
    public int getSourceFunnelRetargetCount() { return funnelRetargetCount; }
    public boolean isSourceFunnelStolen() { return entityData.get(FUNNEL_STOLEN); }
    public int getSourceFunnelOriginalOwnerId() {
        return entityData.get(FUNNEL_ORIGINAL_OWNER_ID);
    }
    public int getSourceFunnelStealRequestCount() {
        return entityData.get(FUNNEL_STEAL_REQUEST_COUNT);
    }
    public boolean isSourceFakeFunnelProxy() {
        return entityData.get(FAKE_FUNNEL_PROXY);
    }
    public String getSourceFakeFunnelScriptFile() {
        return entityData.get(FAKE_FUNNEL_SCRIPT_FILE);
    }
    public int getSourceFakeFunnelVisualAttackCount() {
        return entityData.get(FAKE_FUNNEL_VISUAL_ATTACK_COUNT);
    }
    public int getSourceFakeFunnelWaitRemainingSourceUpdates() {
        return fakeFunnelWaitRemainingSourceUpdates;
    }
    public boolean isSourceFunnelLinkedTargetActive() {
        return funnelLinkedTargetActive;
    }
    public int getSourceFunnelLinkActivationCount() {
        return funnelLinkActivationCount;
    }
    public double getSourceFunnelMinimumTargetDistanceRaw() {
        return funnelMinimumTargetDistanceRaw;
    }
    public float getSourceFunnelCurrentSpeedBlocksPerTick() {
        restoreSourceFunnelProfileIfNeeded();
        if (funnelActorProfile == null) return 0.0f;
        float speed = ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(
                funnelActorProfile.effectiveSpeedRateRaw());
        return funnelSecondaryTarget ? speed * 2.0f : speed;
    }
    public SourceFunnelActorProfile getSourceFunnelActorProfile() {
        restoreSourceFunnelProfileIfNeeded();
        return funnelActorProfile;
    }
    public boolean hasVisitedSourceFunnelState(SourceFunnelState state) {
        return (entityData.get(FUNNEL_VISITED_STATE_MASK)
                & (1 << state.sourceIndex())) != 0;
    }

    public boolean isSourceSplitDeploying() {
        return entityData.get(SPLIT_DEPLOYING);
    }

    public int getSourceSplitDeploymentSourceUpdates() {
        return entityData.get(SPLIT_DEPLOY_SOURCE_UPDATES);
    }

    public float getSourceSplitDeploymentFrame() {
        restoreSplitProfileFromOwner();
        if (!splitDeployment.isResolved()) return 0.0f;
        return getSourceSplitDeploymentSourceUpdates()
                * (float) splitDeployment.sourceFramesPerSecond()
                / splitDeployment.sourceUpdatesPerSecond();
    }

    public int getSourceSplitLaunchedCount() {
        return entityData.get(SPLIT_LAUNCHED_COUNT);
    }

    public SourceSplitMissileDeployment getSourceSplitDeployment() {
        restoreSplitProfileFromOwner();
        return splitDeployment;
    }

    @Override
    public void remove(net.minecraft.world.entity.Entity.RemovalReason reason) {
        clearSourceType4FunnelLink();
        super.remove(reason);
    }

    public record ClientDecalSample(Vec3 position, int birthTick, int expireTick) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("SourceRangedSpecialControl",sourceRangedSpecialControl);
        tag.putBoolean("SourceRangedSpecialReported",sourceRangedSpecialReported);
        tag.putBoolean("SourceOwnerStealthTerminalProcessed",sourceOwnerStealthTerminalProcessed);
        tag.putLong("McActorContactOrdinal",mcActorContactOrdinal);tag.putString("McActorContactKey",entityData.get(MC_ACTOR_CONTACT_KEY));
        tag.putString("McActorTraceKey",entityData.get(MC_ACTOR_TRACE_KEY));
        tag.putBoolean("ContinuingRayImpact",isContinuingRayImpact());
        tag.putBoolean("SourceRayTerrainContact",hasSourceRayTerrainContact());
        tag.putLong("McActorShotOrdinal",mcActorShotOrdinal);tag.putString("McActorShotKey",entityData.get(MC_ACTOR_SHOT_KEY));
        tag.putLong("McOrdinaryContactOrdinal",mcOrdinaryContactOrdinal);
        tag.putString("McOrdinaryShotKey",entityData.get(MC_ORDINARY_SHOT_KEY));
        tag.putString("McOrdinaryContactKey",entityData.get(MC_ORDINARY_CONTACT_KEY));
        if(mcOrdinaryRecipientUuid!=null)tag.putUUID("McOrdinaryRecipient",mcOrdinaryRecipientUuid);
        tag.putBoolean("SourceVisualOnly",isSourceVisualOnly());tag.putInt("SourceAttackMember",getSourceAttackMember());
        // Entity.load also zeros vanilla Motion components above 10 blocks/tick.
        // Preserve the actual source carrier for fast missiles across unload/load.
        tag.putDouble("SourceMotionX", getDeltaMovement().x);
        tag.putDouble("SourceMotionY", getDeltaMovement().y);
        tag.putDouble("SourceMotionZ", getDeltaMovement().z);
        Vec3 end = getBeamEnd();
        tag.putDouble("EndX", end.x);
        tag.putDouble("EndY", end.y);
        tag.putDouble("EndZ", end.z);
        tag.putInt("SourceTraceSequence", getSourceTraceSequence());
        if (getSourceTraceSequence() > 0) {
            Vec3 traceStart = getSourceTraceStart();
            Vec3 traceEnd = getSourceTraceEnd();
            tag.putDouble("SourceTraceStartX", traceStart.x);
            tag.putDouble("SourceTraceStartY", traceStart.y);
            tag.putDouble("SourceTraceStartZ", traceStart.z);
            tag.putDouble("SourceTraceEndX", traceEnd.x);
            tag.putDouble("SourceTraceEndY", traceEnd.y);
            tag.putDouble("SourceTraceEndZ", traceEnd.z);
        }
        tag.putInt("LifeTicks", getLifeTicks());
        tag.putBoolean("SourceMapTrace",isSourceMapTrace());
        tag.putInt("BeamSegmentTicks", getBeamSegmentTicks());
        tag.putInt("SourceWeaponId", getSourceWeaponId());
        if (getSourceActorOriginVersion() != 0) {
            tag.putInt("SourceActorOriginVersion", getSourceActorOriginVersion());
            tag.putInt("SourceActorBankIndex", entityData.get(ACTOR_BANK_INDEX));
            tag.putInt("SourceActorWeaponSlot", entityData.get(ACTOR_WEAPON_SLOT));
        }
        tag.putInt("CombatItemId", getSourceCombatItemId());
        tag.putInt("CombatItemRootWeaponId", getSourceCombatItemRootWeaponId());
        tag.putInt("CombatItemChildIndex", getSourceCombatItemChildIndex());
        tag.putInt("BaseSpeedRateRaw", getBaseSpeedRateRaw());
        tag.putInt("DynamicSpeedAddRaw", getDynamicSpeedAddRaw());
        tag.putInt("EffectiveSpeedRateRaw", getEffectiveSpeedRateRaw());
        tag.putInt("HitTypeRaw", entityData.get(HIT_TYPE_RAW));
        tag.putInt("SourceAttackStyleRaw", entityData.get(SOURCE_ATTACK_STYLE_RAW));
        tag.putInt("SourceSpecialFeatureId", entityData.get(SOURCE_SPECIAL_FEATURE_ID));
        tag.putString("DeliveryKind", entityData.get(DELIVERY_KIND));
        tag.putFloat("Width", getBeamWidth());
        tag.putFloat("SourceCollisionWidthRaw", getSourceCollisionWidthRaw());
        tag.putFloat("SourceCollisionHeightRaw", getSourceCollisionHeightRaw());
        tag.putFloat("SourceCollisionRadiusRaw", getSourceCollisionRadiusRaw());
        tag.putBoolean("Moving", entityData.get(MOVING));
        tag.putInt("TargetId", entityData.get(TARGET_ID));
        tag.putFloat("MaxTravel", entityData.get(MAX_TRAVEL));
        tag.putFloat("DistanceTravelled", distanceTravelled);
        tag.putFloat("SourceRangeConsumed", sourceRangeConsumed);
        tag.putDouble("HomingTurnRadians", homingTurnRadians);
        if(entityData.get(SOURCE_MODEL_BASIS_READY)) {
            tag.putInt("SourceModelBasisVersion",1);
            Vec3 f=getSourceModelForward(),u=getSourceModelSecondary();
            tag.putDouble("SourceModelForwardX",f.x);tag.putDouble("SourceModelForwardY",f.y);tag.putDouble("SourceModelForwardZ",f.z);
            tag.putDouble("SourceModelSecondaryX",u.x);tag.putDouble("SourceModelSecondaryY",u.y);tag.putDouble("SourceModelSecondaryZ",u.z);
            if(hasSourceFangModelBasis()) {
                var r=getSourceFangModelRight();tag.putInt("SourceFangSceneBasisVersion",1);
                tag.putDouble("SourceFangSceneRightX",r.x);tag.putDouble("SourceFangSceneRightY",r.y);tag.putDouble("SourceFangSceneRightZ",r.z);
            }
        }
        tag.putDouble("HomingAddAngleRadians", homingProfile.addAngleRadians());
        tag.putDouble("HomingMaxAngleRadians", homingProfile.maxAngleRadians());
        tag.putDouble("HomingMissAngleRadians", homingProfile.missAngleRadians());
        tag.putDouble("HomingStartAngleRadians", homingProfile.homingStartAngleRadians());
        tag.putBoolean("HomingMissArmed", homingMissArmed);
        tag.putBoolean("HomingDetached", homingDetached);
        tag.putInt("LastHomingMissRangeRaw", lastHomingMissRangeRaw);
        tag.putDouble("FangTurnRadians", fangTurnRadians);
        tag.putBoolean("FangMissArmed", fangMissArmed);
        tag.putBoolean("FangDetached", fangDetached);
        tag.putInt("LastFangMissRangeRaw", lastFangMissRangeRaw);
        tag.putInt("FangState", entityData.get(FANG_STATE));
        tag.putInt("FangId", entityData.get(FANG_ID));
        tag.putInt("FangAttackCount", entityData.get(FANG_ATTACK_COUNT));
        tag.putInt("FangContactCount", entityData.get(FANG_CONTACT_COUNT));
        tag.putFloat("FangDelayPrimaryRemainingRaw", fangDelayPrimaryRemainingRaw);
        tag.putFloat("FangDelaySecondaryRemainingRaw", fangDelaySecondaryRemainingRaw);
        tag.putInt("FangTurnRemainingUpdates", fangTurnRemainingUpdates);
        tag.putFloat("FangForwardTravelRaw", fangForwardTravelRaw);
        tag.putDouble("FangWaypointX", fangWaypoint.x);
        tag.putDouble("FangWaypointY", fangWaypoint.y);
        tag.putDouble("FangWaypointZ", fangWaypoint.z);
        tag.putInt("FangWaypointIndex", fangWaypointIndex);
        tag.putBoolean("FangTurnAtWaypoint", fangTurnAtWaypoint);
        tag.putBoolean("FangForwardGate", fangForwardGate);
        tag.putDouble("FangTurnOrbitRadians", fangTurnOrbitRadians);
        tag.putDouble("FangTurnApproachRadians", fangTurnApproachRadians);
        tag.putFloat("FangRollRadians", entityData.get(FANG_ROLL_RADIANS));
        tag.putBoolean("FangHoldPosition", entityData.get(FANG_HOLD_POSITION));
        tag.putInt("FangVisitedStateMask", entityData.get(FANG_VISITED_STATE_MASK));
        tag.putDouble("FangFirstAddAngleRadians", fangProfile.firstAddAngleRadians());
        tag.putDouble("FangFirstMaxAngleRadians", fangProfile.firstMaxAngleRadians());
        tag.putDouble("FangFindAddAngleRadians", fangProfile.findAddAngleRadians());
        tag.putDouble("FangFindMaxAngleRadians", fangProfile.findMaxAngleRadians());
        tag.putDouble("FangMissAngleRadians", fangProfile.missAngleRadians());
        tag.putDouble("FangHomingStartAngleRadians", fangProfile.homingStartAngleRadians());
        tag.putDouble("FangTurnAddAngleRadians", fangProfile.turnAddAngleRadians());
        tag.putInt("FunnelState", entityData.get(FUNNEL_STATE));
        tag.putInt("FunnelId", entityData.get(FUNNEL_ID));
        tag.putInt("FunnelAttackCount", entityData.get(FUNNEL_ATTACK_COUNT));
        tag.putInt("FunnelContactCount", entityData.get(FUNNEL_CONTACT_COUNT));
        tag.putInt("FunnelVisitedStateMask", entityData.get(FUNNEL_VISITED_STATE_MASK));
        tag.putInt("FunnelStateRemainingSourceUpdates",
                funnelStateRemainingSourceUpdates);
        tag.putInt("FunnelShootingElapsedSourceUpdates", funnelShootingElapsedSourceUpdates);
        tag.putInt("McFunnelWaitPoseSourceUpdates",funnelWaitPoseSourceUpdates);
        tag.putBoolean("McFunnelDirectionLocked",funnelDirectionLocked);
        tag.putInt("McFunnelScriptInvocations",funnelScriptInvocationCount);tag.putInt("McFunnelRayFactories",funnelRayFactoryCount);
        if(funnelRayPose!=null&&funnelRayPoseFailure.isEmpty()) {
            var state=funnelRayPose.snapshot();var poseTag=new CompoundTag();
            poseTag.putInt("Version",1);poseTag.putString("Model",state.modelAssetPath());
            writeFunnelPoseRows(poseTag,"World",state.world(),16);writeFunnelPoseRows(poseTag,"Local",state.local(),16);writeFunnelPoseRows(poseTag,"Sqt",state.sqt(),10);
            tag.put("McFunnelRayPose",poseTag);
        } else if(pendingFunnelRayPose!=null)tag.put("McFunnelRayPose",pendingFunnelRayPose.copy());
        if (funnelLegacyShootingTimerPending) tag.remove("FunnelShootingTimerVersion");
        else tag.putInt("FunnelShootingTimerVersion", 1);
        tag.putInt("FunnelNextAttackPoint", funnelNextAttackPoint);
        tag.putInt("FunnelMoveElapsedSourceUpdates", funnelMoveElapsedSourceUpdates);
        tag.putInt("FunnelWaypointCount", funnelWaypointCount);
        tag.putBoolean("FunnelReadyWaypointActive",funnelReadyWaypointActive);
        if (funnelOrbitRadiusInitialized) {
            tag.putFloat("FunnelOrbitRadiusRaw", funnelOrbitRadiusRaw);
            tag.putBoolean("FunnelOrbitRadiusApproximate", funnelOrbitRadiusApproximate);
        } else {
            // A save before the deferred target resolves cannot invent birth data.
            tag.remove("FunnelOrbitRadiusRaw");
            tag.remove("FunnelOrbitRadiusApproximate");
        }
        tag.putDouble("FunnelWaypointX", funnelWaypoint.x);
        tag.putDouble("FunnelWaypointY", funnelWaypoint.y);
        tag.putDouble("FunnelWaypointZ", funnelWaypoint.z);
        tag.putDouble("FunnelSourceAxisX", funnelSourceAxis.x);
        tag.putDouble("FunnelSourceAxisY", funnelSourceAxis.y);
        tag.putDouble("FunnelSourceAxisZ", funnelSourceAxis.z);
        tag.putInt("FunnelAttackSoundSequence", funnelAttackSoundSequence);
        tag.putBoolean("FunnelSecondaryTarget", funnelSecondaryTarget);
        if (funnelLegacyShootingTimerPending) tag.remove("FunnelShootingEntryAnimateUpdates");
        else tag.putInt("FunnelShootingEntryAnimateUpdates", funnelShootingEntryAnimateUpdates);
        tag.putInt("FunnelRetargetCount", funnelRetargetCount);
        tag.putBoolean("FunnelStolen", entityData.get(FUNNEL_STOLEN));
        tag.putInt("FunnelOriginalOwnerId",
                entityData.get(FUNNEL_ORIGINAL_OWNER_ID));
        if (funnelOriginalOwnerUuid != null) tag.putUUID("FunnelOriginalOwnerUuid", funnelOriginalOwnerUuid);
        tag.putInt("FunnelStealingOwnerId", entityData.get(FUNNEL_STEALING_OWNER_ID));
        tag.putInt("FunnelStealRequestCount",
                entityData.get(FUNNEL_STEAL_REQUEST_COUNT));
        tag.putBoolean("FakeFunnelProxy", entityData.get(FAKE_FUNNEL_PROXY));
        tag.putString("FakeFunnelScriptFile", entityData.get(FAKE_FUNNEL_SCRIPT_FILE));
        tag.putInt("FakeFunnelVisualAttackCount",
                entityData.get(FAKE_FUNNEL_VISUAL_ATTACK_COUNT));
        SourceSwordLightProfile funnelSwordLight = getSourceFunnelSwordLightProfile();
        tag.putBoolean("FunnelModelVisible", isSourceFunnelModelVisible());
        tag.putBoolean("FunnelSwordLightPlaying", isSourceFunnelSwordLightPlaying());
        tag.putString("FunnelSwordLightControlView",getSourceFunnelSwordLightControls().encode());
        tag.putFloat("FunnelSwordLightWidthRaw", funnelSwordLight.widthRaw());
        tag.putFloat("FunnelSwordLightInterpolationRaw",
                funnelSwordLight.interpolationDistanceRaw());
        tag.putInt("FunnelSwordLightCenterArgb", funnelSwordLight.centerColorArgb());
        tag.putInt("FunnelSwordLightEdgeArgb", funnelSwordLight.edgeColorArgb());
        tag.putString("FunnelSwordLightTexture", funnelSwordLight.texturePath());
        tag.putFloat("FunnelSwordLightAlphaDecay",
                funnelSwordLight.alphaDecayPerRender());
        tag.putInt("FunnelSwordLightBlendMode", funnelSwordLight.blendModeRaw());
        tag.putInt("FakeFunnelWaitRemainingSourceUpdates",
                fakeFunnelWaitRemainingSourceUpdates);
        tag.putInt("FakeFunnelAttackPointRemainingSourceUpdates",
                fakeFunnelAttackPointRemainingSourceUpdates);
        tag.putInt("ImpactTargetId", getImpactTargetId());
        tag.putBoolean("Returning", isReturning());
        tag.putBoolean("DamageApplied", damageApplied);
        tag.putFloat("PacketDamage", entityData.get(PACKET_DAMAGE));
        tag.putInt("KnockbackRaw", entityData.get(KNOCKBACK_RAW));
        tag.putInt("HurtTypeRaw", entityData.get(HURT_TYPE_RAW));
        tag.putInt("StunBaseRaw", entityData.get(STUN_BASE_RAW));
        tag.putInt("StunFinalRaw", entityData.get(STUN_FINAL_RAW));
        tag.putString("MuzzleEffectPath", getMuzzleEffectPath());
        tag.putString("ImpactEffectPath", getImpactEffectPath());
        tag.putString("TrailTexturePath", getTrailTexturePath());
        tag.putFloat("TrailSizeRaw", getTrailSizeRaw());
        tag.putString("ProjectileModelPath", getProjectileModelPath());
        tag.putFloat("ProjectileScaleRaw", getProjectileScaleRaw());
        tag.putFloat("ImpactScaleRaw",getImpactScaleRaw());
        tag.putString("ProjectileTexturePath", getProjectileTexturePath());
        tag.putFloat("ProjectileVisualScaleRaw", getProjectileVisualScaleRaw());
        tag.putInt("ProjectileVisualLifetimeMsRaw", getProjectileVisualLifetimeMsRaw());
        tag.putInt("ProjectileVisualFlag42Raw", getProjectileVisualFlag42Raw());
        tag.putInt("ProjectileVisualFlag43Raw", getProjectileVisualFlag43Raw());
        tag.putBoolean("ImpactOnly", isImpactOnly());
        tag.putBoolean("SourceMultiFactory",isSourceMultiFactory());
        tag.putBoolean("ManualSniperShot", isSourceManualSniperShot());
        tag.putInt("SplitSubWeaponCount", splitSubWeaponCount);
        tag.putFloat("SplitAtTravel", splitAtTravel);
        tag.putBoolean("SplitSpawned", splitSpawned);
        tag.putBoolean("SplitDeploying", entityData.get(SPLIT_DEPLOYING));
        tag.putInt("SplitDeploySourceUpdates",
                entityData.get(SPLIT_DEPLOY_SOURCE_UPDATES));
        tag.putInt("SplitLaunchedCount", entityData.get(SPLIT_LAUNCHED_COUNT));
        tag.putInt("SplitDiffuseRaw", splitDiffuseRaw);
        tag.putBoolean("SplitMultiLockOn", splitMultiLockOn);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        var ordinaryShot=dev.capsulearena.combat.OrdinaryShotKey.decode(tag.getString("McOrdinaryShotKey"));
        var ordinaryContact=dev.capsulearena.combat.OrdinaryContactKey.decode(tag.getString("McOrdinaryContactKey"));
        mcOrdinaryRecipientUuid=tag.hasUUID("McOrdinaryRecipient")?tag.getUUID("McOrdinaryRecipient"):null;
        if((ordinaryContact==null)!=(mcOrdinaryRecipientUuid==null)
                ||ordinaryContact!=null&&!ordinaryContact.targetUuid().equals(mcOrdinaryRecipientUuid))
            throw new IllegalArgumentException("ordinary saved recipient binding differs");
        mcOrdinaryContactOrdinal=tag.getLong("McOrdinaryContactOrdinal");
        if(mcOrdinaryContactOrdinal<0||(ordinaryShot==null&&mcOrdinaryContactOrdinal!=0)||(ordinaryContact!=null&&(!ordinaryContact.shot().equals(ordinaryShot)
                ||ordinaryContact.ordinal()>mcOrdinaryContactOrdinal)))throw new IllegalArgumentException("inconsistent ordinary saved contact");
        // Reject explicit mixed-family data before actor/item restoration can
        // reinterpret it. Missing ordinary fields are still valid legacy data.
        if(ordinaryShot!=null&&(tag.getInt("CombatItemId")!=0||tag.contains("SourceActorOriginVersion")
                ||tag.contains("SourceActorBankIndex")||tag.contains("SourceActorWeaponSlot")||tag.getBoolean("FakeFunnelProxy")
                ||tag.getBoolean("SourceRangedSpecialControl")||tag.getBoolean("SourceMapTrace")
                ||!tag.getString("McActorContactKey").isEmpty()||!tag.getString("McActorTraceKey").isEmpty()||!tag.getString("McActorShotKey").isEmpty()
                ||incompatibleOrdinaryFamily(WeaponDeliveryKind.fromId(tag.getString("DeliveryKind")))
                ||ordinaryShot.weaponId()!=tag.getInt("SourceWeaponId")||!tag.hasUUID("Owner")||!ordinaryShot.ownerUuid().equals(tag.getUUID("Owner"))))
            throw new IllegalArgumentException("inconsistent ordinary saved producer");
        entityData.set(MC_ORDINARY_SHOT_KEY,ordinaryShot==null?"":ordinaryShot.encode());
        entityData.set(MC_ORDINARY_CONTACT_KEY,ordinaryContact==null?"":ordinaryContact.encode());
        sourceRangedSpecialControl=tag.getBoolean("SourceRangedSpecialControl");
        sourceRangedSpecialReported=tag.getBoolean("SourceRangedSpecialReported");
        sourceOwnerStealthTerminalProcessed=tag.getBoolean("SourceOwnerStealthTerminalProcessed");
        mcActorContactOrdinal=tag.getLong("McActorContactOrdinal");
        if(mcActorContactOrdinal<0)throw new IllegalArgumentException("invalid MC actor contact ordinal");
        String savedKey=tag.getString("McActorContactKey");dev.capsulearena.combat.ActorContactKey.decode(savedKey);entityData.set(MC_ACTOR_CONTACT_KEY,savedKey);
        String traceKey=tag.getString("McActorTraceKey");dev.capsulearena.combat.ActorContactKey.decode(traceKey);entityData.set(MC_ACTOR_TRACE_KEY,traceKey);
        entityData.set(CONTINUING_RAY_IMPACT,tag.getBoolean("ContinuingRayImpact"));
        entityData.set(RAY_TERRAIN_CONTACT,tag.getBoolean("SourceRayTerrainContact"));
        mcActorShotOrdinal=tag.getLong("McActorShotOrdinal");if(mcActorShotOrdinal<0)throw new IllegalArgumentException("invalid MC actor shot ordinal");
        String shotKey=tag.getString("McActorShotKey");dev.capsulearena.combat.ActorShotKey.decode(shotKey);entityData.set(MC_ACTOR_SHOT_KEY,shotKey);
        setSourceAttackMember(tag.contains("SourceAttackMember")?tag.getInt("SourceAttackMember"):-1,tag.getBoolean("SourceVisualOnly"));
        if (tag.contains("SourceMotionX") && tag.contains("SourceMotionY") && tag.contains("SourceMotionZ")) {
            Vec3 sourceMotion = new Vec3(tag.getDouble("SourceMotionX"),
                    tag.getDouble("SourceMotionY"), tag.getDouble("SourceMotionZ"));
            if (Double.isFinite(sourceMotion.x) && Double.isFinite(sourceMotion.y)
                    && Double.isFinite(sourceMotion.z)) setDeltaMovement(sourceMotion);
        }
        publishSourceMotion();
        boolean savedBasis=tag.getInt("SourceModelBasisVersion")==1
                &&tag.contains("SourceModelForwardX",6)&&tag.contains("SourceModelForwardY",6)&&tag.contains("SourceModelForwardZ",6)
                &&tag.contains("SourceModelSecondaryX",6)&&tag.contains("SourceModelSecondaryY",6)&&tag.contains("SourceModelSecondaryZ",6);
        Vec3 savedForward=new Vec3(tag.getDouble("SourceModelForwardX"),tag.getDouble("SourceModelForwardY"),tag.getDouble("SourceModelForwardZ"));
        Vec3 savedSecondary=new Vec3(tag.getDouble("SourceModelSecondaryX"),tag.getDouble("SourceModelSecondaryY"),tag.getDouble("SourceModelSecondaryZ"));
        boolean savedFangBasis=tag.getInt("SourceFangSceneBasisVersion")==1 && tag.getString("DeliveryKind").equals(WeaponDeliveryKind.REMOTE_MELEE.getId())
                &&tag.contains("SourceFangSceneRightX",6)&&tag.contains("SourceFangSceneRightY",6)&&tag.contains("SourceFangSceneRightZ",6);
        double basisBound=savedFangBasis?4.0:1.01; // BF52D0 may rebuild non-unit rows; ordinary transport unchanged.
        if(savedBasis && Double.isFinite(savedForward.lengthSqr()) && Double.isFinite(savedSecondary.lengthSqr())
                && savedForward.lengthSqr()<=basisBound && savedSecondary.lengthSqr()<=basisBound) {
            publishSourceModelBasis(savedForward,savedSecondary);
            if(savedFangBasis){var r=new Vec3(tag.getDouble("SourceFangSceneRightX"),tag.getDouble("SourceFangSceneRightY"),tag.getDouble("SourceFangSceneRightZ"));
                if(Double.isFinite(r.lengthSqr())&&r.lengthSqr()<=4)entityData.set(SOURCE_FANG_MODEL_RIGHT,new Vector3f((float)r.x,(float)r.y,(float)r.z));
                else entityData.set(SOURCE_MODEL_BASIS_READY,false);}
        }else entityData.set(SOURCE_MODEL_BASIS_READY,false); // Legacy saves do not prove their missing plane.
        entityData.set(END_X, (float) tag.getDouble("EndX"));
        entityData.set(END_Y, (float) tag.getDouble("EndY"));
        entityData.set(END_Z, (float) tag.getDouble("EndZ"));
        int traceSequence = tag.getInt("SourceTraceSequence");
        if (traceSequence > 0 && tag.contains("SourceTraceEndX")) {
            Vec3 traceStart = new Vec3(
                    tag.getDouble("SourceTraceStartX"),
                    tag.getDouble("SourceTraceStartY"),
                    tag.getDouble("SourceTraceStartZ"));
            Vec3 traceEnd = new Vec3(
                    tag.getDouble("SourceTraceEndX"),
                    tag.getDouble("SourceTraceEndY"),
                    tag.getDouble("SourceTraceEndZ"));
            int anchorX = net.minecraft.util.Mth.floor(traceEnd.x);
            int anchorY = net.minecraft.util.Mth.floor(traceEnd.y);
            int anchorZ = net.minecraft.util.Mth.floor(traceEnd.z);
            entityData.set(TRACE_ANCHOR_X, anchorX);
            entityData.set(TRACE_ANCHOR_Y, anchorY);
            entityData.set(TRACE_ANCHOR_Z, anchorZ);
            entityData.set(TRACE_START_X, (float) (traceStart.x - anchorX));
            entityData.set(TRACE_START_Y, (float) (traceStart.y - anchorY));
            entityData.set(TRACE_START_Z, (float) (traceStart.z - anchorZ));
            entityData.set(TRACE_END_X, (float) (traceEnd.x - anchorX));
            entityData.set(TRACE_END_Y, (float) (traceEnd.y - anchorY));
            entityData.set(TRACE_END_Z, (float) (traceEnd.z - anchorZ));
            entityData.set(TRACE_SEQUENCE, traceSequence);
        }
        entityData.set(LIFE_TICKS, tag.getInt("LifeTicks"));
        entityData.set(MAP_TRACE_CARRIER,tag.getBoolean("SourceMapTrace"));
        entityData.set(BEAM_SEGMENT_TICKS,
                tag.contains("BeamSegmentTicks")
                        ? tag.getInt("BeamSegmentTicks") : 0);
        entityData.set(SOURCE_WEAPON_ID, tag.getInt("SourceWeaponId"));
        boolean explicitActorOrigin = tag.contains("SourceActorOriginVersion")
                || tag.contains("SourceActorBankIndex") || tag.contains("SourceActorWeaponSlot");
        entityData.set(ACTOR_ORIGIN_VERSION, !explicitActorOrigin ? 0
                : tag.contains("SourceActorOriginVersion", net.minecraft.nbt.Tag.TAG_INT)
                    && tag.getInt("SourceActorOriginVersion") != 0
                    ? tag.getInt("SourceActorOriginVersion") : -1);
        entityData.set(ACTOR_BANK_INDEX, tag.contains("SourceActorBankIndex", net.minecraft.nbt.Tag.TAG_INT)
                ? tag.getInt("SourceActorBankIndex") : -1);
        entityData.set(ACTOR_WEAPON_SLOT, tag.contains("SourceActorWeaponSlot", net.minecraft.nbt.Tag.TAG_INT)
                ? tag.getInt("SourceActorWeaponSlot") : -1);
        setSourceCombatItemOrigin(tag.getInt("CombatItemId"),
                tag.getInt("CombatItemRootWeaponId"), tag.getInt("CombatItemChildIndex"));
        entityData.set(BASE_SPEED_RATE_RAW, tag.getInt("BaseSpeedRateRaw"));
        entityData.set(DYNAMIC_SPEED_ADD_RAW, tag.getInt("DynamicSpeedAddRaw"));
        entityData.set(EFFECTIVE_SPEED_RATE_RAW,
                tag.getInt("EffectiveSpeedRateRaw"));
        entityData.set(HIT_TYPE_RAW, tag.getInt("HitTypeRaw"));
        entityData.set(SOURCE_ATTACK_STYLE_RAW, tag.getInt("SourceAttackStyleRaw"));
        entityData.set(SOURCE_SPECIAL_FEATURE_ID, tag.getInt("SourceSpecialFeatureId"));
        entityData.set(DELIVERY_KIND, tag.getString("DeliveryKind"));
        entityData.set(WIDTH, tag.getFloat("Width"));
        entityData.set(SOURCE_COLLISION_WIDTH_RAW,
                tag.getFloat("SourceCollisionWidthRaw"));
        entityData.set(SOURCE_COLLISION_HEIGHT_RAW,
                tag.getFloat("SourceCollisionHeightRaw"));
        entityData.set(SOURCE_COLLISION_RADIUS_RAW,
                tag.getFloat("SourceCollisionRadiusRaw"));
        entityData.set(MOVING, tag.getBoolean("Moving"));
        entityData.set(TARGET_ID, tag.getInt("TargetId"));
        entityData.set(MAX_TRAVEL, tag.getFloat("MaxTravel"));
        distanceTravelled = tag.getFloat("DistanceTravelled");
        sourceRangeConsumed = tag.contains("SourceRangeConsumed")
                ? tag.getFloat("SourceRangeConsumed") : distanceTravelled;
        homingTurnRadians = tag.getDouble("HomingTurnRadians");
        if (tag.contains("HomingAddAngleRadians")) {
            homingProfile = new SourceHomingSteering.Profile(
                    tag.getDouble("HomingAddAngleRadians"),
                    tag.getDouble("HomingMaxAngleRadians"),
                    tag.getDouble("HomingMissAngleRadians"),
                    tag.getDouble("HomingStartAngleRadians"));
        }
        homingMissArmed = tag.getBoolean("HomingMissArmed");
        homingDetached = tag.getBoolean("HomingDetached");
        lastHomingMissRangeRaw = tag.getInt("LastHomingMissRangeRaw");
        fangTurnRadians = tag.getDouble("FangTurnRadians");
        fangMissArmed = tag.getBoolean("FangMissArmed");
        fangDetached = tag.getBoolean("FangDetached");
        lastFangMissRangeRaw = tag.getInt("LastFangMissRangeRaw");
        entityData.set(FANG_STATE, tag.getInt("FangState"));
        entityData.set(FANG_ID, tag.getInt("FangId"));
        entityData.set(FANG_ATTACK_COUNT, tag.getInt("FangAttackCount"));
        entityData.set(FANG_CONTACT_COUNT, tag.getInt("FangContactCount"));
        fangDelayPrimaryRemainingRaw = tag.getFloat("FangDelayPrimaryRemainingRaw");
        fangDelaySecondaryRemainingRaw = tag.getFloat("FangDelaySecondaryRemainingRaw");
        fangTurnRemainingUpdates = tag.getInt("FangTurnRemainingUpdates");
        fangForwardTravelRaw = tag.getFloat("FangForwardTravelRaw");
        fangWaypoint = new Vec3(
                tag.getDouble("FangWaypointX"),
                tag.getDouble("FangWaypointY"),
                tag.getDouble("FangWaypointZ"));
        fangWaypointIndex = tag.getInt("FangWaypointIndex");
        fangTurnAtWaypoint = tag.getBoolean("FangTurnAtWaypoint");
        fangForwardGate = tag.getBoolean("FangForwardGate");
        fangTurnOrbitRadians = tag.getDouble("FangTurnOrbitRadians");
        fangTurnApproachRadians = tag.getDouble("FangTurnApproachRadians");
        entityData.set(FANG_ROLL_RADIANS, tag.getFloat("FangRollRadians"));
        entityData.set(FANG_HOLD_POSITION, tag.getBoolean("FangHoldPosition"));
        entityData.set(FANG_VISITED_STATE_MASK,
                tag.contains("FangVisitedStateMask")
                        ? tag.getInt("FangVisitedStateMask")
                        : 1 << entityData.get(FANG_STATE));
        restoreSourceFangProfileIfNeeded();
        if (tag.contains("FangFirstAddAngleRadians")) {
            fangProfile = new SourceFangSteering.Profile(
                    tag.getDouble("FangFirstAddAngleRadians"),
                    tag.getDouble("FangFirstMaxAngleRadians"),
                    tag.getDouble("FangFindAddAngleRadians"),
                    tag.getDouble("FangFindMaxAngleRadians"),
                    tag.getDouble("FangMissAngleRadians"),
                    tag.getDouble("FangHomingStartAngleRadians"),
                    tag.getDouble("FangTurnAddAngleRadians"));
        }
        entityData.set(FUNNEL_STATE, tag.getInt("FunnelState"));
        entityData.set(FUNNEL_ID, tag.getInt("FunnelId"));
        entityData.set(FUNNEL_ATTACK_COUNT, tag.getInt("FunnelAttackCount"));
        entityData.set(FUNNEL_CONTACT_COUNT, tag.getInt("FunnelContactCount"));
        entityData.set(FUNNEL_VISITED_STATE_MASK,
                tag.contains("FunnelVisitedStateMask")
                        ? tag.getInt("FunnelVisitedStateMask")
                        : 1 << entityData.get(FUNNEL_STATE));
        funnelStateRemainingSourceUpdates =
                tag.getInt("FunnelStateRemainingSourceUpdates");
        if (tag.contains("FunnelShootingElapsedSourceUpdates") || tag.contains("FunnelNextAttackPoint")) {
            funnelShootingElapsedSourceUpdates = tag.getInt("FunnelShootingElapsedSourceUpdates");
            funnelNextAttackPoint = tag.contains("FunnelShootingElapsedSourceUpdates", 3)
                    && tag.contains("FunnelNextAttackPoint", 3) ? tag.getInt("FunnelNextAttackPoint") : -1;
        } else {
            // Old single-event saves had no progress cursor and resumed their remaining timer.
            restoreSourceFunnelProfileIfNeeded();
            funnelNextAttackPoint = 0;
            funnelShootingElapsedSourceUpdates = funnelActorProfile == null ? 0 : Math.max(0,
                    funnelActorProfile.attackPointSourceUpdates() - funnelStateRemainingSourceUpdates);
        }
        funnelMoveElapsedSourceUpdates =
                tag.getInt("FunnelMoveElapsedSourceUpdates");
        funnelWaitPoseSourceUpdates=tag.getInt("McFunnelWaitPoseSourceUpdates");
        funnelDirectionLocked=tag.getBoolean("McFunnelDirectionLocked");
        funnelScriptInvocationCount=tag.getInt("McFunnelScriptInvocations");funnelRayFactoryCount=tag.getInt("McFunnelRayFactories");
        lastFunnelAttackPlan=null;currentFunnelRayFactory=null;
        funnelRayPose=null;funnelRayPoseFailure="";
        pendingFunnelRayPose=tag.contains("McFunnelRayPose",10)?tag.getCompound("McFunnelRayPose").copy():null;
        if(pendingFunnelRayPose!=null&&pendingFunnelRayPose.getInt("Version")!=1)
            funnelRayPoseFailure="unsupported MC Funnel pose memento";
        entityData.set(FUNNEL_SHOOTING_ELAPSED, funnelShootingElapsedSourceUpdates);
        funnelWaypointCount = tag.getInt("FunnelWaypointCount");
        float savedOrbitRadius = tag.getFloat("FunnelOrbitRadiusRaw");
        funnelOrbitRadiusInitialized = tag.contains("FunnelOrbitRadiusRaw", 5)
                && Float.isFinite(savedOrbitRadius) && savedOrbitRadius >= 0.0f;
        funnelOrbitRadiusRaw = funnelOrbitRadiusInitialized ? savedOrbitRadius : 0.0f;
        funnelOrbitRadiusApproximate = !funnelOrbitRadiusInitialized
                || !tag.contains("FunnelOrbitRadiusApproximate", 1)
                || tag.getBoolean("FunnelOrbitRadiusApproximate");
        funnelWaypoint = new Vec3(
                tag.getDouble("FunnelWaypointX"),
                tag.getDouble("FunnelWaypointY"),
                tag.getDouble("FunnelWaypointZ"));
        funnelReadyWaypointActive=tag.getBoolean("FunnelReadyWaypointActive");
        if (tag.contains("FunnelSourceAxisX")) {
            funnelSourceAxis = new Vec3(
                    tag.getDouble("FunnelSourceAxisX"),
                    tag.getDouble("FunnelSourceAxisY"),
                    tag.getDouble("FunnelSourceAxisZ"));
        } else {
            Vec3 velocity = getDeltaMovement();
            funnelSourceAxis = velocity.lengthSqr() > 1.0E-9
                    ? velocity.normalize() : new Vec3(0.0, 0.0, 1.0);
        }
        funnelAttackSoundSequence = tag.getInt("FunnelAttackSoundSequence");
        funnelSecondaryTarget = tag.getBoolean("FunnelSecondaryTarget");
        // Unversioned historical secondary saves have no recoverable entry
        // clock. Do not invent elapsed progress or replay their spent cursor.
        funnelShootingEntryAnimateUpdates = tag.getInt("FunnelShootingEntryAnimateUpdates");
        restoreSourceFunnelProfileIfNeeded();
        funnelLegacyShootingTimerPending = !tag.contains("FunnelShootingTimerVersion")
                && funnelSecondaryTarget && !tag.contains("FunnelShootingEntryAnimateUpdates")
                // The historical false-secondary writer was type2 reacquisition.
                // Other actor families cannot establish that storage provenance.
                && funnelActorProfile != null && funnelActorProfile.actorTypeRaw() == 2
                && !tag.getBoolean("FakeFunnelProxy")
                && (getSourceFunnelState() == SourceFunnelState.SHOOTING
                    || getSourceFunnelState() == SourceFunnelState.RANGED_SHOOTING);
        if (!tag.contains("FunnelShootingTimerVersion", 3) && !funnelSecondaryTarget
                && !tag.getBoolean("FakeFunnelProxy")
                && (getSourceFunnelState() == SourceFunnelState.SHOOTING
                    || getSourceFunnelState() == SourceFunnelState.RANGED_SHOOTING)) {
            restoreSourceFunnelProfileIfNeeded();
            // Previous saves used this field for the next attack event, not +A14.
            // Migrate the known Moving-entry route using elapsed progress; the
            // older no-cursor format's inferred progress remains approximate.
            if (funnelActorProfile != null)
                funnelStateRemainingSourceUpdates = funnelActorProfile.shootingDurationSourceUpdates()
                        + 1 - funnelShootingElapsedSourceUpdates;
        }
        funnelRetargetCount = tag.getInt("FunnelRetargetCount");
        entityData.set(FUNNEL_STOLEN, tag.getBoolean("FunnelStolen"));
        entityData.set(FUNNEL_ORIGINAL_OWNER_ID,
                tag.contains("FunnelOriginalOwnerId")
                        ? tag.getInt("FunnelOriginalOwnerId") : -1);
        funnelOriginalOwnerUuid = tag.hasUUID("FunnelOriginalOwnerUuid")
                ? tag.getUUID("FunnelOriginalOwnerUuid") : null;
        entityData.set(FUNNEL_STEALING_OWNER_ID, tag.contains("FunnelStealingOwnerId", 3)
                ? tag.getInt("FunnelStealingOwnerId") : -1);
        entityData.set(FUNNEL_STEAL_REQUEST_COUNT,
                tag.getInt("FunnelStealRequestCount"));
        entityData.set(FAKE_FUNNEL_PROXY, tag.getBoolean("FakeFunnelProxy"));
        entityData.set(FAKE_FUNNEL_SCRIPT_FILE,
                tag.getString("FakeFunnelScriptFile"));
        entityData.set(FAKE_FUNNEL_VISUAL_ATTACK_COUNT,
                tag.getInt("FakeFunnelVisualAttackCount"));
        entityData.set(FUNNEL_MODEL_VISIBLE,
                !tag.contains("FunnelModelVisible")
                        || tag.getBoolean("FunnelModelVisible"));
        // Older saves have only a present-time boolean. Treat it explicitly as
        // a fresh loaded-geometry baseline,not historical Play/Stop evidence.
        var tailControls=tag.contains("FunnelSwordLightControlView",8)
                ?dev.capsulearena.combat.SourceSwordLightPlayback.Snapshot.decode(tag.getString("FunnelSwordLightControlView"))
                :tag.getBoolean("FunnelSwordLightPlaying")
                ?new dev.capsulearena.combat.SourceSwordLightPlayback.Snapshot(1,1,true)
                :new dev.capsulearena.combat.SourceSwordLightPlayback.Snapshot(0,0,false);
        entityData.set(FUNNEL_SWORD_LIGHT_CONTROLS,tailControls.encode());
        entityData.set(FUNNEL_SWORD_LIGHT_WIDTH_RAW,
                tag.getFloat("FunnelSwordLightWidthRaw"));
        entityData.set(FUNNEL_SWORD_LIGHT_INTERPOLATION_RAW,
                tag.contains("FunnelSwordLightInterpolationRaw")
                        ? tag.getFloat("FunnelSwordLightInterpolationRaw") : 10.0f);
        entityData.set(FUNNEL_SWORD_LIGHT_CENTER_ARGB,
                tag.getInt("FunnelSwordLightCenterArgb"));
        entityData.set(FUNNEL_SWORD_LIGHT_EDGE_ARGB,
                tag.getInt("FunnelSwordLightEdgeArgb"));
        entityData.set(FUNNEL_SWORD_LIGHT_TEXTURE,
                tag.getString("FunnelSwordLightTexture"));
        entityData.set(FUNNEL_SWORD_LIGHT_ALPHA_DECAY,
                tag.getFloat("FunnelSwordLightAlphaDecay"));
        entityData.set(FUNNEL_SWORD_LIGHT_BLEND_MODE,
                tag.getInt("FunnelSwordLightBlendMode"));
        fakeFunnelWaitRemainingSourceUpdates =
                tag.getInt("FakeFunnelWaitRemainingSourceUpdates");
        fakeFunnelAttackPointRemainingSourceUpdates =
                tag.getInt("FakeFunnelAttackPointRemainingSourceUpdates");
        if (entityData.get(FAKE_FUNNEL_PROXY)) {
            fakeFunnelProfile = SourceFakeFunnelSpecialRegistry.forWeapon(
                    getSourceWeaponId());
        }
        restoreSourceFunnelProfileIfNeeded();
        entityData.set(IMPACT_TARGET_ID, tag.getInt("ImpactTargetId"));
        // Retain the old tag/API for save compatibility, but never resume the
        // former name-derived return adapter. Native ordinary missiles do not
        // install that state (CFakeHoming uses a different vtable).
        entityData.set(RETURNING, false);
        damageApplied = tag.getBoolean("DamageApplied");
        entityData.set(PACKET_DAMAGE, tag.getFloat("PacketDamage"));
        entityData.set(KNOCKBACK_RAW, tag.getInt("KnockbackRaw"));
        entityData.set(HURT_TYPE_RAW, tag.getInt("HurtTypeRaw"));
        entityData.set(STUN_BASE_RAW, tag.getInt("StunBaseRaw"));
        entityData.set(STUN_FINAL_RAW, tag.getInt("StunFinalRaw"));
        entityData.set(MUZZLE_EFFECT_PATH, tag.getString("MuzzleEffectPath"));
        entityData.set(IMPACT_EFFECT_PATH, tag.getString("ImpactEffectPath"));
        entityData.set(TRAIL_TEXTURE_PATH, tag.getString("TrailTexturePath"));
        entityData.set(TRAIL_SIZE_RAW, tag.getFloat("TrailSizeRaw"));
        entityData.set(PROJECTILE_MODEL_PATH, tag.getString("ProjectileModelPath"));
        entityData.set(PROJECTILE_SCALE_RAW,
                tag.contains("ProjectileScaleRaw") ? tag.getFloat("ProjectileScaleRaw") : 1.0f);
        var savedProfile=isSourceCombatItemProjectile()
                ?dev.capsulearena.combat.SourceMissileModelProfile.forCombatItemWeapon(getSourceWeaponId())
                :dev.capsulearena.combat.SourceMissileModelProfile.forWeapon(getSourceWeaponId());
        entityData.set(IMPACT_SCALE_RAW,tag.contains("ImpactScaleRaw",5)?tag.getFloat("ImpactScaleRaw")
                :savedProfile!=null?savedProfile.impactScaleRaw():entityData.get(PROJECTILE_SCALE_RAW));
        entityData.set(PROJECTILE_TEXTURE_PATH, tag.getString("ProjectileTexturePath"));
        entityData.set(PROJECTILE_VISUAL_SCALE_RAW,
                tag.getFloat("ProjectileVisualScaleRaw"));
        entityData.set(PROJECTILE_VISUAL_LIFETIME_MS_RAW,
                tag.getInt("ProjectileVisualLifetimeMsRaw"));
        entityData.set(PROJECTILE_VISUAL_FLAG_42_RAW,
                tag.getInt("ProjectileVisualFlag42Raw"));
        entityData.set(PROJECTILE_VISUAL_FLAG_43_RAW,
                tag.getInt("ProjectileVisualFlag43Raw"));
        entityData.set(IMPACT_ONLY, tag.getBoolean("ImpactOnly"));
        entityData.set(MULTI_FACTORY,tag.getBoolean("SourceMultiFactory"));
        entityData.set(MANUAL_SNIPER_SHOT, tag.getBoolean("ManualSniperShot"));
        splitSubWeaponCount = tag.getInt("SplitSubWeaponCount");
        splitAtTravel = tag.getFloat("SplitAtTravel");
        splitSpawned = tag.getBoolean("SplitSpawned");
        entityData.set(SPLIT_DEPLOYING, tag.getBoolean("SplitDeploying"));
        entityData.set(SPLIT_DEPLOY_SOURCE_UPDATES,
                tag.getInt("SplitDeploySourceUpdates"));
        entityData.set(SPLIT_LAUNCHED_COUNT, tag.getInt("SplitLaunchedCount"));
        splitDiffuseRaw = tag.getInt("SplitDiffuseRaw");
        splitMultiLockOn = tag.getBoolean("SplitMultiLockOn");
        if (getDeliveryKind() == WeaponDeliveryKind.SPLIT_MISSILE) {
            restoreSplitProfileFromOwner();
        }
        if(tag.getBoolean("Returning")) {
            // Old saves also carried the invented owner target, motion and a
            // 100-tick tail. Clearing only the flag would keep steering at the
            // pilot. Finish the existing presentation without a second hit.
            entityData.set(TARGET_ID,-1);
            entityData.set(MOVING,false);
            entityData.set(SOURCE_MOTION,new Vector3f());
            setDeltaMovement(Vec3.ZERO);
            entityData.set(LIFE_TICKS,getImpactTargetId()==-1?1:SOURCE_CONTACT_LINGER_TICKS);
        }
        if(ordinaryShot!=null){
            validateOrdinaryCarrier(ordinaryShot);
            if(ordinaryContact!=null){
                if(isSourceVisualOnly())
                    throw new IllegalArgumentException("ordinary saved recipient differs");
                // Entity numeric IDs are session-local. The independent UUID
                // binding was validated above; an unrelated current occupant
                // of the old ID is not evidence that this contact is invalid.
                // Preserve native Multi targetNULL and terrain sentinels. If
                // the UUID is not loaded, keep the historical contact marker
                // for the spent visual branch; never route damage by that ID.
                if(getImpactTargetId()>=0&&level() instanceof net.minecraft.server.level.ServerLevel server){
                    var recipient=server.getEntity(mcOrdinaryRecipientUuid);
                    if(recipient!=null)entityData.set(IMPACT_TARGET_ID,recipient.getId());
                }
            }
        }
    }
}
