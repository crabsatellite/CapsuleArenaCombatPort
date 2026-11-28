package dev.capsulearena.combat;

import java.util.List;

/**
 * Source stealth producer shared by target acquisition and CRadar.
 *
 * <p>Current-client evidence:
 * <ul>
 *   <li>Feature 35: selected/latched unit skills 70084 and 70282,
 *       consumed during wait/idle. SP and the initial HP admission belong to
 *       CSkill, not a repeated HP test in the visual/radar consumer.</li>
 *   <li>Feature 18 custom option 3663063: dispatcher 0x004116A0 writes
 *       CUnit+0x2F88; WaitUpdate 0x006D7630 advances +0x2F8C and latches
 *       +0x2F90.</li>
 *   <li>CRadar classifiers 0x005153D0/0x00536DB0 select types 12/17 for
 *       the stealth branch, while target search rejects the same branch.</li>
 * </ul>
 */
public final class SourceStealthRuntime {
    public static final int FEATURE_STEALTH = 35;
    public static final int FEATURE_ORDINARY_LOCKOUT = 15;
    public static final int FEATURE_IDLE_CUSTOM = 18;
    public static final int SUPER_JAMMER_ECM_SKILL = 70084;
    public static final int MIRAGE_COLLOID_SKILL = 70282;
    public static final int CUSTOM_IDLE_STEALTH_SKILL = 30066;
    public static final int CUSTOM_IDLE_STEALTH_OPTION = 3663063;
    public static final int SOURCE_UPDATES_PER_MINECRAFT_TICK = 3;

    private SourceStealthRuntime() {}

    public static State resolveSelectedSkills(
            boolean sourceIdle,
            float health,
            float maxHealth,
            List<Integer> activeUnitSkillIds,
            boolean customIdleStealthEnabled,
            int customIdleThresholdSourceUpdates,
            int idleSourceUpdates) {
        boolean activeStealthFeature = activeUnitSkillIds.contains(SUPER_JAMMER_ECM_SKILL)
                || activeUnitSkillIds.contains(MIRAGE_COLLOID_SKILL);
        return resolveActiveFeatures(sourceIdle, health, maxHealth, activeStealthFeature,
                customIdleStealthEnabled, customIdleThresholdSourceUpdates, idleSourceUpdates);
    }

    public static State resolveActiveFeatures(
            boolean sourceIdle,
            float health,
            float maxHealth,
            boolean activeStealthFeature,
            boolean customIdleStealthEnabled,
            int customIdleThresholdSourceUpdates,
            int idleSourceUpdates) {
        int hpPercent = truncatedHealthPercent(health, maxHealth);
        // 6CA770 reads live feature masks; 66E290 checks the +3C active
        // latch before its HP admission switch. A reference is not activation,
        // and healing an admitted skill is not its release notification.
        boolean feature35 = sourceIdle && activeStealthFeature;
        int threshold = Math.max(0, customIdleThresholdSourceUpdates);
        boolean feature18 = customIdleLatched(sourceIdle,customIdleStealthEnabled,threshold,idleSourceUpdates);
        Producer producer = feature35 && feature18
                ? Producer.FEATURE_35_AND_CUSTOM_18
                : feature35 ? Producer.FEATURE_35_UNIT_SKILL
                : feature18 ? Producer.CUSTOM_FEATURE_18
                : Producer.NONE;
        boolean active = producer != Producer.NONE;
        return new State(active, active, active, producer, hpPercent,
                threshold, Math.max(0, idleSourceUpdates));
    }

    public static boolean customIdleLatched(boolean idle,boolean enabled,int threshold,int idleUpdates) {
        return idle && enabled && Math.max(0,idleUpdates)>=Math.max(0,threshold);
    }

    /** ItemGridData Feature 19/21/37 is an active timed producer, not idle-gated. */
    public static State resolveCombatItem(int featureRaw) {
        Producer producer = featureRaw == 19 ? Producer.ITEM_FEATURE_19
                : featureRaw == 21 ? Producer.ITEM_FEATURE_21
                : featureRaw == 37 ? Producer.ITEM_FEATURE_37_LEADER_JAMMING
                : Producer.NONE;
        boolean active = producer != Producer.NONE;
        return new State(active, active, active, producer, 100, 0, 0);
    }

    public static int minecraftTicksForSourceThreshold(int sourceUpdates) {
        if (sourceUpdates <= 0) return 0;
        return (sourceUpdates + SOURCE_UPDATES_PER_MINECRAFT_TICK - 1)
                / SOURCE_UPDATES_PER_MINECRAFT_TICK;
    }

    public static int truncatedHealthPercent(float health, float maxHealth) {
        if (!Float.isFinite(health) || !Float.isFinite(maxHealth)
                || maxHealth <= 0.0f) return 0;
        return Math.clamp((int) ((health / maxHealth) * 100.0f), 0, 100);
    }

    public enum Producer {
        NONE,
        FEATURE_35_UNIT_SKILL,
        CUSTOM_FEATURE_18,
        FEATURE_35_AND_CUSTOM_18,
        ITEM_FEATURE_19,
        ITEM_FEATURE_21,
        ITEM_FEATURE_37_LEADER_JAMMING
    }

    public record State(
            boolean active,
            boolean alternateRadarMarker,
            boolean blocksAutoLock,
            Producer producer,
            int truncatedHealthPercent,
            int customThresholdSourceUpdates,
            int idleSourceUpdates
    ) {}
}
