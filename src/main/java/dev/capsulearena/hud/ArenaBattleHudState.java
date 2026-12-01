package dev.capsulearena.hud;

import dev.capsulearena.combat.SourceSpSystem;
import dev.capsulearena.combat.SourceAmmoConsumption;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.data.UnitDefinition;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Server-authored state consumed by the source battle-HUD renderer. */
public record ArenaBattleHudState(
        String unitId,
        int sourceAffinityTypeRaw,
        double worldX,
        double worldZ,
        float ownerYawDegrees,
        boolean sourceRespawning,
        int sourceRespawnTotalTicks,
        int sourceRespawnRemainingTicks,
        int sourceRespawnSequence,
        float health,
        float maxHealth,
        float shield,
        float maxShield,
        float boost,
        float maxBoost,
        float meleeBoostDrainFactor,
        float rangeBoostDrainFactor,
        float specialBoostDrainFactor,
        int specialPoints,
        int maxSpecialPoints,
        int selectedWeaponSlot,
        int lockedTargetId,
        List<WeaponState> weapons,
        List<RadarContact> radarContacts
) {
    public ArenaBattleHudState {
        weapons = Collections.unmodifiableList(new ArrayList<>(weapons));
        if (weapons.size() < 4 || weapons.size() > 5) {
            throw new IllegalArgumentException("source HUD requires four weapon slots and an optional item slot");
        }
        radarContacts = Collections.unmodifiableList(new ArrayList<>(radarContacts));
    }

    public static ArenaBattleHudState capture(UnitEntity entity) {
        List<LivingEntity> nearby = entity.level().getEntitiesOfClass(
                LivingEntity.class,
                entity.getBoundingBox().inflate(ArenaRadarProjection.RANGE_BLOCKS),
                target -> target.distanceToSqr(entity)
                        <= ArenaRadarProjection.RANGE_BLOCKS
                        * ArenaRadarProjection.RANGE_BLOCKS);
        return capture(entity, nearby);
    }

    /** Uses the source client's visible battle roster, supplied by the caller. */
    public static ArenaBattleHudState capture(
            UnitEntity entity, Iterable<? extends Entity> radarCandidates) {
        List<WeaponState> weapons = new ArrayList<>(5);
        UnitDefinition definition = entity.getUnitDefinition();
        for (int slot = 0; slot < 4; slot++) {
            UnitDefinition.CombatWeapon combat = definition != null
                    ? definition.getCombatWeapon(slot) : null;
            String hudTexture = combat != null
                    ? combat.getSourceProfile().weaponHudTexturePath() : "";
            String selectedHudTexture = combat != null
                    ? combat.getSourceProfile().weaponHudSelectedTexturePath() : "";
            weapons.add(new WeaponState(
                    slot,
                    entity.isSyncedWeaponHudSlotEnabled(slot),
                    entity.getSyncedWeaponHudSourceWeaponId(slot),
                    hudTexture,
                    selectedHudTexture,
                    entity.getSyncedWeaponHudAmmoCurrent(slot),
                    entity.getSyncedWeaponHudAmmoMax(slot),
                    entity.getSyncedWeaponHudCooldownCurrent(slot),
                    entity.getSyncedWeaponHudCooldownMax(slot),
                    entity.getSyncedWeaponHudAmmoFill(slot)
            ));
        }
        int itemId = entity.getSourceCombatItemId();
        var item = itemId == 0 ? null : dev.capsulearena.combat.SourceCombatItemRegistry.get(itemId);
        int itemWeaponId = item == null ? 0 : item.useWeaponId();
        var icons = SourceCombatItemHud.icons(itemWeaponId);
        weapons.add(new WeaponState(dev.capsulearena.combat.SourceCombatItemRegistry.ITEM_ACTION_SLOT,
                item != null && entity.getSourceCombatItemRemain() > 0, itemWeaponId,
                icons.normal(), icons.selected(), Math.round(entity.getSourceCombatItemHudFraction() * 10_000),
                10_000, 0, 0, entity.getSourceCombatItemHudFraction()));
        List<RadarContact> radarContacts = new ArrayList<>();
        String matchAuthority = entity.getSourceMatchAuthority();
        boolean networkBattle = !matchAuthority.isEmpty();
        boolean radarDetection = networkBattle && entity.hasSourceStealthDetection();
        for (Entity candidate : radarCandidates) {
            if (!(candidate instanceof LivingEntity target)
                    || target == entity || !target.isAlive()
                    || target.getVehicle() == entity || entity.hasPassenger(target)) {
                continue;
            }
            // In the network scene 53A7C0 keeps allies, locked targets,
            // Feature41-marked targets and contacts admitted by Feature12.
            // Registered battle rosters own this scene in Minecraft.
            if (networkBattle && (!(target instanceof UnitEntity machine)
                    || !matchAuthority.equals(machine.getSourceMatchAuthority())
                    || (!entity.isSourceMatchAlly(machine) && !radarDetection
                        && target.getId() != entity.getLockedTargetId()
                        && (machine.getSourceAdmittedActiveFeatureMask()
                            & SourceAmmoConsumption.featureBit(41)) == 0))) continue;
            radarContacts.add(new RadarContact(
                        target.getId(),
                        target.getX() - entity.getX(),
                        target.getZ() - entity.getZ(),
                        entity.getYRot(), target.getYRot(),
                        sourceRadarContactType(entity, target)));
        }
        radarContacts.sort(java.util.Comparator.comparingInt(RadarContact::entityId));
        return new ArenaBattleHudState(
                entity.getUnitId(), entity.getSourceAffinityTypeRaw(),
                entity.getX(), entity.getZ(), entity.getYRot(),
                entity.isSourceRespawning(), entity.getSourceRespawnTotalTicks(),
                entity.getSourceRespawnRemainingTicks(),
                entity.getSourceRespawnSequence(),
                entity.getHealth(), entity.getMaxHealth(),
                entity.getSyncedSourceShieldCurrent(), entity.getSyncedSourceShieldMax(),
                entity.getBoostGauge(), entity.getBoostSystem().getMaxBoost(),
                entity.getAttackFSM().getMeleeDrainFactor(),
                entity.getAttackFSM().getRangeDrainFactor(),
                entity.getAttackFSM().getSpecialDrainFactor(),
                entity.getSourceSp(), SourceSpSystem.MAX_SP,
                entity.isSourceCombatItemSelected() ? dev.capsulearena.combat.SourceCombatItemRegistry.ITEM_ACTION_SLOT
                        : entity.getWeaponSlot(), entity.getLockedTargetId(), weapons,
                radarContacts);
    }

    private static ArenaRadarProjection.ContactType sourceRadarContactType(
            UnitEntity owner, LivingEntity target) {
        if (owner.isAlliedTo(target)) {
            return ArenaRadarProjection.ContactType.ALLY;
        }
        boolean stealth = target instanceof UnitEntity machine
                && machine.getSourceStealthState().alternateRadarMarker();
        if (target.getId() == owner.getLockedTargetId()) {
            return stealth
                    ? ArenaRadarProjection.ContactType.LOCKED_ALTERNATE
                    : ArenaRadarProjection.ContactType.LOCKED_DEFAULT;
        }
        return stealth
                ? ArenaRadarProjection.ContactType.ENEMY_ALTERNATE
                : ArenaRadarProjection.ContactType.ENEMY;
    }

    public float healthFraction() { return fraction(health, maxHealth); }
    public float shieldFraction() { return fraction(shield, maxShield); }
    public float boostFraction() { return fraction(boost, maxBoost); }
    public float specialFraction() { return fraction(specialPoints, maxSpecialPoints); }

    private static float fraction(float value, float maximum) {
        if (!Float.isFinite(value) || !Float.isFinite(maximum) || maximum <= 0.0f) return 0.0f;
        return Math.clamp(value / maximum, 0.0f, 1.0f);
    }

    public record WeaponState(int slot, boolean enabled, int sourceWeaponId,
                              String hudTexturePath,
                              String selectedHudTexturePath,
                              int ammoCurrent, int ammoMax,
                              int cooldownCurrent, int cooldownMax, float ammoFill) {
        public WeaponState {
            hudTexturePath = hudTexturePath != null ? hudTexturePath : "";
            selectedHudTexturePath = selectedHudTexturePath != null
                    ? selectedHudTexturePath : "";
        }

        public float ammoFraction() {
            if (!enabled) return 0.0f;
            return Math.clamp(ammoFill, 0.0f, 1.0f);
        }

        public float cooldownFraction() {
            if (!enabled || cooldownMax <= 0) return 0.0f;
            return Math.clamp(cooldownCurrent / (float) cooldownMax, 0.0f, 1.0f);
        }

        /** Copies primary weapon slot ammo counts (0..3) while ignoring auxiliary slots such as combat items. */
        public static void copyPrimarySlotAmmo(List<WeaponState> weapons, int[] current, int[] max) {
            int limit = Math.min(current.length, max.length);
            for (WeaponState weapon : weapons) {
                int slot = weapon.slot();
                if (slot >= 0 && slot < limit) {
                    current[slot] = weapon.ammoCurrent();
                    max[slot] = weapon.ammoMax();
                }
            }
        }
    }

    public record RadarContact(
            int entityId,
            double relativeX,
            double relativeZ,
            float ownerYawDegrees,
            float targetYawDegrees,
            ArenaRadarProjection.ContactType type
    ) {}
}
