package dev.capsulearena.client.audio;

import net.minecraft.client.Minecraft;
import dev.capsulearena.ModSounds;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.combat.SourceUnitSoundPolicy;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceJumpActionRuntime;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.UnitDestructionPayload;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** CUnit-owned E50/E54 IDs share the OBS Sound3D allocator and24-slot pool.
 * Unit ownership survives R independently of both form models.
 * MC survival removes the actor immediately: its final one-shot retains a
 * bounded audio-only lease until actual completion/rejection, not a fake timer.
 * Original two-model first-load/CRT/buffer construction ordering remains OPEN. */
public final class SourceUnitAudio {
    private static final Map<UUID, Bank> BANKS = new HashMap<>();
    private static final Map<UUID, UnitEntity> PENDING = new HashMap<>();
    private static boolean reloadPending;
    public static String ownerKey(UUID uuid) { return "unit-owned:" + uuid; }
    private static final class Bank {
        final int entityId;
        final UUID uuid;
        final SourceSoundResources.Identity normal, alternate;
        boolean removed;
        int sequence;
        SourceObsSoundInstance lastVoice;
        SourceMovementAudio.Mode movementMode = SourceMovementAudio.Mode.SILENT;
        SourceObsSoundInstance movementVoice;
        String preparedUnitId = "";
        boolean preparedPilotWarmed;
        Bank(int entityId, UUID uuid) {
            this.entityId = entityId; this.uuid = uuid;
            normal = SourceObsSoundInstance.prepareOwnedResource(entityId, ownerKey(uuid), SourceUnitSoundPolicy.NORMAL_FIELD, SourceUnitSoundPolicy.normalPath());
            alternate = SourceObsSoundInstance.prepareOwnedResource(entityId, ownerKey(uuid), SourceUnitSoundPolicy.ALTERNATE_FIELD, SourceUnitSoundPolicy.alternatePath());
        }

        void clearMovement() {
            if (movementMode == SourceMovementAudio.Mode.SILENT) return;
            SourceObsSoundInstance.releaseOwnedResources(entityId, movementOwner());
            movementVoice = null;
            movementMode = SourceMovementAudio.Mode.SILENT;
        }

        String movementOwner() { return "unit-movement:" + uuid; }
    }
    public record Snapshot(int entityId, UUID uuid, SourceSoundResources.Identity normal,
                           SourceSoundResources.Identity alternate, boolean removed, int sequence, boolean pendingOrPlaying) { }
    private SourceUnitAudio() { }
    public static void prepare(UnitEntity entity) {
        if (!entity.level().isClientSide) return;
        if (!ready(entity)) { PENDING.put(entity.getUUID(), entity); return; }
        String unitId = entity.getUnitId();
        boolean pilot = entity.getControllingPassenger() instanceof net.minecraft.world.entity.player.Player;
        var bank = BANKS.get(entity.getUUID());
        if (!reloadPending && bank != null && bank.entityId == entity.getId()
                && unitId.equals(bank.preparedUnitId) && (!pilot || bank.preparedPilotWarmed)
                && !PENDING.containsKey(entity.getUUID())) {
            return;
        }
        // Native CUnitSetup loads both CModelObs sound tables before E50/E54.
        // This closes the sound-allocation ordering only, not CEffect warmup.
        SourceModelSoundInitialization.prepare(entity);
        if (pilot) {
            // Native unit setup retains the acquisition voice's bytes before acquisition.
            // This prepares host decoding only, not a pooled voice or delayed cue.
            SourceAudioBufferWarmup.prepare(SourceAcquiredSoundInstance.path());
            var definition = entity.getUnitDefinition();
            var paired = dev.capsulearena.combat.SourceWeaponBank.definition(definition.getUnitId());
            if (definition.getMovementAudio() != null) {
                if (definition.getMovementAudio().thruster() != null)
                    SourceAudioBufferWarmup.prepare(definition.getMovementAudio().thruster().path());
                if (definition.getMovementAudio().spaceIdle() != null)
                    SourceAudioBufferWarmup.prepare(definition.getMovementAudio().spaceIdle().path());
            }
            for (String form : paired == null || paired.alternateFormId().isBlank()
                    ? java.util.List.of(definition.getUnitId())
                    : java.util.List.of(definition.getUnitId(), paired.alternateFormId())) {
                var source = dev.capsulearena.data.UnitRegistry.getUnit(form);
                if (source == null) continue;
                for (int slot = 0; slot < 4; slot++) {
                    var weapon = source.getCombatWeapon(slot);
                    if (weapon != null) SourceAudioBufferWarmup.prepare(weapon.getSourceProfile().soundPath());
                }
            }
        }
        if (bank != null && bank.entityId != entity.getId()) {
            bank.clearMovement();
            SourceObsSoundInstance.releaseOwnedResources(bank.entityId, ownerKey(bank.uuid));
            BANKS.remove(bank.uuid);
            bank = null;
        }
        if (bank == null) {
            bank = new Bank(entity.getId(), entity.getUUID());
            BANKS.put(entity.getUUID(), bank);
        }
        bank.preparedUnitId = unitId;
        if (pilot) bank.preparedPilotWarmed = true;
        PENDING.remove(entity.getUUID());
    }
    public static boolean ready(UnitEntity entity) {
        if (!entity.hasAppliedUnitDefinition()) return false;
        for (int slot = 0; slot < 4; slot++) if (entity.getSyncedWeaponHudSourceWeaponId(slot) > 0) return true;
        return false; // AddEntity's constructor default is not an authenticated unit/form identity
    }
    public static Snapshot snapshot(UUID uuid) {
        var bank = BANKS.get(uuid);
        return bank == null ? null : new Snapshot(bank.entityId, bank.uuid, bank.normal, bank.alternate,
                bank.removed, bank.sequence, bank.lastVoice != null && bank.lastVoice.samplePendingOrPlaying());
    }
    public static boolean receiveDestruction(UnitDestructionPayload payload) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return false;
        var bank = BANKS.computeIfAbsent(payload.actorUuid(), uuid -> new Bank(payload.actorId(), uuid));
        if (bank.entityId != payload.actorId()) throw new IllegalStateException("unit audio epoch/id mismatch");
        if (payload.sequence() <= bank.sequence) return false;
        bank.sequence = payload.sequence();
        int flag = payload.mapDefeat() ? 1 : 0;
        var selection = SourceUnitSoundPolicy.resolve(flag, false);
        var sound = ModSounds.SOURCE_SOUNDS.get(ObsEventProcessor.soundEventIdFromPath(selection.path()));
        if (sound == null) throw new IllegalStateException("missing unit-owned destruction sound");
        var position = payload.soundPosition();
        var source = new SourceObsSoundInstance.SourceEvent(payload.actorId(), ownerKey(payload.actorUuid()),
                "unit-destruction", "CUnit.message2.flag" + flag, "", -1, 0, -1, -1,
                mc.level.getGameTime(), System.nanoTime(), payload.sequence(), -1, position.x, position.y, position.z);
        bank.lastVoice = SourceObsSoundInstance.playOwnedResource(sound.get(), position.x, position.y, position.z,
                source, selection.fieldOffset(), selection.path(), SourceUnitSoundPolicy.NEAR_RAW, SourceUnitSoundPolicy.FAR_RAW);
        var entity = mc.level.getEntity(payload.actorId());
        bank.removed = entity == null || !entity.getUUID().equals(payload.actorUuid());
        dev.capsulearena.client.camera.ArenaCameraController.onUnitDestructionExplosion(payload);
        return true;
    }
    public static void onRemoved(UnitEntity entity) {
        PENDING.remove(entity.getUUID());
        var bank = BANKS.get(entity.getUUID());
        if (bank != null) bank.removed = true;
        tick();
    }
    public static void tick() {
        var mc = Minecraft.getInstance();
        if (reloadPending && mc.level != null) {
            reloadPending = false;
            for (var entity : mc.level.entitiesForRendering()) if (entity instanceof UnitEntity unit) prepare(unit);
        }
        for (var entity : java.util.List.copyOf(PENDING.values())) {
            if (entity.isRemoved()) PENDING.remove(entity.getUUID());
            else if (ready(entity)) prepare(entity);
        }
        for (Iterator<Bank> iterator = BANKS.values().iterator(); iterator.hasNext();) {
            var bank = iterator.next();
            if (!bank.removed && mc.level != null && mc.level.getEntity(bank.entityId) instanceof UnitEntity unit
                    && unit.isAlive() && unit.getUUID().equals(bank.uuid)) {
                updateMovement(bank, unit);
            } else bank.clearMovement();
            if (!bank.removed || bank.lastVoice != null && bank.lastVoice.samplePendingOrPlaying()) continue;
            SourceObsSoundInstance.releaseOwnedResources(bank.entityId, ownerKey(bank.uuid)); iterator.remove();
        }
    }

    private static void updateMovement(Bank bank, UnitEntity unit) {
        int terrain = unit.sourceTerrainFlags();
        boolean space = SourceTerrainFlags.has(terrain, SourceTerrainFlags.FLIGHT);
        int jump = unit.isControlledByLocalInstance() && unit.getPredictedSourceJumpActionSnapshot().available()
                ? unit.getPredictedSourceJumpActionSnapshot().effectiveState()
                : unit.getSourceJumpActionState();
        if (jump == SourceJumpActionRuntime.UNKNOWN && space && unit.isSourceFlightTerrainAirState())
            jump = SourceJumpActionRuntime.JUMP;
        if (jump == SourceJumpActionRuntime.UNKNOWN && unit.isControlledByLocalInstance()) {
            int moveState = unit.getMovementState();
            if (moveState == UnitEntity.STATE_LANDING) {
                jump = SourceJumpActionRuntime.LANDING;
            } else if (!unit.isClientJumpStateHeld() && (unit.isClientSourceJumpActive()
                    || (!unit.onGround() && (moveState == UnitEntity.STATE_JUMP
                    || moveState == UnitEntity.STATE_HOVER
                    || moveState == UnitEntity.STATE_FLIGHT)))) {
                jump = SourceJumpActionRuntime.JUMP;
            }
        }
        if (jump == SourceJumpActionRuntime.UNKNOWN && !space && unit.getControllingPassenger() == null
                && !unit.onGround()
                && (unit.getMovementState() == UnitEntity.STATE_JUMP
                || unit.getMovementState() == UnitEntity.STATE_HOVER
                || unit.getMovementState() == UnitEntity.STATE_FLIGHT
                || unit.isNoGravity()
                || unit.getDeltaMovement().y > 0.01)) {
            jump = SourceJumpActionRuntime.JUMP;
        }
        if (jump == SourceJumpActionRuntime.UNKNOWN && !space && !unit.isControlledByLocalInstance()
                && unit.getControllingPassenger() != null) {
            int moveState = unit.getMovementState();
            if (moveState == UnitEntity.STATE_LANDING) {
                jump = SourceJumpActionRuntime.LANDING;
            } else if (!unit.onGround() && (moveState == UnitEntity.STATE_JUMP
                    || moveState == UnitEntity.STATE_HOVER
                    || moveState == UnitEntity.STATE_FLIGHT
                    || unit.isNoGravity())) {
                jump = SourceJumpActionRuntime.JUMP;
            }
        }
        var attack = unit.getSyncedAttackFsmState();
        boolean rangedJumpHold = attack == AttackState.RANGE_ATTACK && unit.getSourceAttackJumpHold() != 0;
        // In the ordinary decision, command 2 with admitted Jump +0x48 is the
        // 0x694640 airborne branch, even if lookup of weapon +0x19C falls back.
        boolean airborneRangeInit = unit.getSourceRangedInitJumpState() == SourceJumpActionRuntime.JUMP
                && unit.getSourceRangedInitCommandType() == 2;
        var mode = SourceMovementAudio.select(unit.getVisualMovementFsmState(), attack, jump, space,
                rangedJumpHold, airborneRangeInit);
        if (mode == bank.movementMode) {
            // E44 updates its source position every unit update; E40 is placed at birth.
            if (bank.movementVoice != null && mode == SourceMovementAudio.Mode.THRUSTER)
                bank.movementVoice.follow(unit.position());
            return;
        }
        bank.clearMovement();
        SourceMovementAudio.Sound profile = null;
        var customMovement = unit.getUnitDefinition() == null ? null : unit.getUnitDefinition().getMovementAudio();
        if (customMovement != null && mode != SourceMovementAudio.Mode.SILENT) {
            var override = mode == SourceMovementAudio.Mode.THRUSTER ? customMovement.thruster() : customMovement.spaceIdle();
            if (override != null)
                profile = new SourceMovementAudio.Sound(override.path(), override.nearRaw(), override.farRaw());
        }
        if (profile == null) profile = SourceMovementAudio.sound(mode);
        if (profile == null) return;
        bank.movementMode = mode;
        String eventId = ObsEventProcessor.soundEventIdFromPath(profile.path());
        var holder = ModSounds.SOURCE_SOUNDS.get(eventId);
        if (holder == null) throw new IllegalStateException("missing registered movement voice " + eventId);
        var position = unit.position();
        var event = new SourceObsSoundInstance.SourceEvent(unit.getId(), bank.movementOwner(),
                "unit-movement-loop", mode.name(), "", -1, -1, -1, -1,
                unit.level().getGameTime(), System.nanoTime(), unit.getCombatActionSequence(), -1,
                position.x, position.y, position.z);
        int field = mode == SourceMovementAudio.Mode.THRUSTER ? 0xe44 : 0xe40;
        bank.movementVoice = SourceObsSoundInstance.playOwnedLoop(holder.get(), position, event, field,
                profile.path(), profile.near(), profile.far());
    }
    public static int bankCount() { return BANKS.size(); }
    public static String activeMovementMode(java.util.UUID uuid) {
        var bank = BANKS.get(uuid);
        return bank == null || bank.movementMode == null ? "NONE" : bank.movementMode.name();
    }
    /** Read-only actual join/readiness observation; never installs a bank. */
    public static boolean pendingFor(UnitEntity actor){return PENDING.get(actor.getUUID())==actor;}
    public static void clearAll() {
        for (var bank : BANKS.values()) {
            bank.clearMovement();
            SourceObsSoundInstance.releaseOwnedResources(bank.entityId, ownerKey(bank.uuid));
        }
        BANKS.clear(); PENDING.clear(); reloadPending = false;
    }
    public static void onResourceReload() { clearAll(); SourceMovementAudio.reload(); reloadPending = true; }
}
