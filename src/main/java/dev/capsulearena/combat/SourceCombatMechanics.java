package dev.capsulearena.combat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.data.ArenaStatAdapter;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Generic data-driven runtime combat mechanics loaded from private content sidecars:
 * <ul>
 *   <li>Beam-absorbing mantles shared across form pairs with linked cloak-node visibility.</li>
 *   <li>Per-life low-HP form lockouts with automatic return from locked forms.</li>
 *   <li>Skill-conditioned per-slot weapon damage and magazine capacity scaling.</li>
 * </ul>
 * Zero source unit IDs, weapon IDs, skill IDs, or names live in framework code.
 */
public final class SourceCombatMechanics {

    public record BeamMantleRule(String groupId, List<String> unitIds, int maxPoolRaw, List<String> cloakNodes) {
        public float maxPoolMc() {
            return ArenaStatAdapter.toMinecraftHealth(maxPoolRaw);
        }
    }

    public record MantleStep(float poolRemainingMc, float overflowDamageMc, float absorbedMc, boolean depleted) {}

    public record HpFormLockRule(String normalFormUnitId, String lowHpFormUnitId, String returnFormUnitId,
                                 int thresholdPercent) {}

    public record SkillWeaponScaleRule(String unitId, int skillId, int slotIndex, int weaponId,
                                       int minHpPercent, int bonusDamageRaw, int bonusAmmo) {}

    public record Table(
            Map<String, BeamMantleRule> beamMantlesByUnit,
            Map<String, HpFormLockRule> hpFormLocksByUnit,
            Map<ScaleKey, SkillWeaponScaleRule> skillWeaponScalesByKey) {
        static final Table EMPTY = new Table(Map.of(), Map.of(), Map.of());
    }

    public record ScaleKey(String unitId, int slotIndex, int weaponId) {}

    private static final String PATH =
            "assets/" + ContentIdentity.namespace() + "/" + ContentIdentity.root() + "/runtime/combat_mechanics.json";
    private static volatile Table table;

    private SourceCombatMechanics() {}

    public static BeamMantleRule beamMantle(String unitId) {
        if (unitId == null || unitId.isBlank()) return null;
        return load().beamMantlesByUnit().get(unitId);
    }

    public static HpFormLockRule hpFormLock(String unitId) {
        if (unitId == null || unitId.isBlank()) return null;
        return load().hpFormLocksByUnit().get(unitId);
    }

    public static SkillWeaponScaleRule skillWeaponScale(String unitId, int slotIndex, int weaponId) {
        if (unitId == null || unitId.isBlank() || slotIndex < 0 || slotIndex > 2 || weaponId <= 0) return null;
        return load().skillWeaponScalesByKey().get(new ScaleKey(unitId, slotIndex, weaponId));
    }

    /** Original predicate: HitType == BEAM_ENERGY (3) and RangeType in {2, 3, 4}. */
    public static boolean isBeamAttack(WeaponHitType hitType, int rangeTypeRaw) {
        return hitType == WeaponHitType.BEAM_ENERGY
                && (rangeTypeRaw == 2 || rangeTypeRaw == 3 || rangeTypeRaw == 4);
    }

    /** Absorb post-shield beam damage from an active mantle pool without rounding distortion. */
    public static MantleStep absorbBeamDamage(float poolRemainingMc, float healthDamageMc,
                                              WeaponHitType hitType, int rangeTypeRaw) {
        float pool = Float.isFinite(poolRemainingMc) && poolRemainingMc > 0.0f ? poolRemainingMc : 0.0f;
        boolean depletedBefore = pool <= 0.0001f;
        if (depletedBefore || !Float.isFinite(healthDamageMc) || healthDamageMc <= 0.0f
                || !isBeamAttack(hitType, rangeTypeRaw)) {
            return new MantleStep(pool, Math.max(0.0f, healthDamageMc), 0.0f, depletedBefore);
        }
        float absorbed = Math.min(pool, healthDamageMc);
        float nextPool = Math.max(0.0f, pool - absorbed);
        if (nextPool <= 0.0001f) nextPool = 0.0f;
        float overflow = Math.max(0.0f, healthDamageMc - absorbed);
        if (overflow <= 0.0001f) overflow = 0.0f;
        return new MantleStep(nextPool, overflow, absorbed, nextPool <= 0.0001f);
    }

    /** Latch once in a life when integer HP falls at or below thresholdPercent of max HP (0 < hp <= maxHp). */
    public static boolean shouldLatch(boolean alreadyLatched, long hp, long maxHp, int thresholdPercent) {
        if (alreadyLatched) return true;
        return maxHp > 0 && hp > 0 && hp <= maxHp && thresholdPercent >= 1 && thresholdPercent <= 99
                && hp * 100L <= maxHp * thresholdPercent;
    }

    /** Block manual or automatic transitions into a locked low-HP form during the current life. */
    public static boolean blocksTransitionTo(HpFormLockRule rule, boolean latched, String targetUnitId) {
        return rule != null && latched && targetUnitId != null && rule.lowHpFormUnitId().equals(targetUnitId);
    }

    /** Return auto-return target when latched while currently inside lowHpFormUnitId; otherwise null. */
    public static String desiredAutoReturnTarget(HpFormLockRule rule, boolean latched, String currentUnitId) {
        if (rule != null && latched && currentUnitId != null && rule.lowHpFormUnitId().equals(currentUnitId)) {
            return rule.returnFormUnitId();
        }
        return null;
    }

    /** Evaluate whether a SkillWeaponScaleRule applies for the current unit, effective skills, and HP. */
    public static boolean isSkillWeaponScaleActive(SkillWeaponScaleRule rule, String currentUnitId,
                                                   Collection<Integer> activeSkillIds, long hp, long maxHp) {
        if (rule == null || currentUnitId == null || !rule.unitId().equals(currentUnitId)
                || activeSkillIds == null || !activeSkillIds.contains(rule.skillId())) {
            return false;
        }
        if (rule.minHpPercent() <= 0) return true;
        return maxHp > 0 && hp > 0 && hp * 100L >= maxHp * rule.minHpPercent();
    }

    static Table parse(JsonObject root) {
        if (root == null) return Table.EMPTY;
        if (!root.has("schemaVersion") || root.get("schemaVersion").getAsInt() != 1) {
            throw new IllegalStateException("combat mechanics schema mismatch");
        }
        Map<String, BeamMantleRule> mantles = new HashMap<>();
        Set<String> groupIds = new HashSet<>();
        if (root.has("beamMantles")) {
            for (var el : root.getAsJsonArray("beamMantles")) {
                var row = el.getAsJsonObject();
                String groupId = row.get("groupId").getAsString();
                int maxPoolRaw = row.get("maxPoolRaw").getAsInt();
                if (groupId.isBlank() || maxPoolRaw <= 0 || !groupIds.add(groupId)) {
                    throw new IllegalStateException("invalid beamMantle group: " + groupId);
                }
                List<String> unitIds = new ArrayList<>();
                for (var uidEl : row.getAsJsonArray("unitIds")) {
                    String uid = uidEl.getAsString();
                    if (uid.isBlank()) throw new IllegalStateException("blank unitId in beamMantle " + groupId);
                    unitIds.add(uid);
                }
                List<String> cloakNodes = new ArrayList<>();
                for (var nodeEl : row.getAsJsonArray("cloakNodes")) {
                    String node = nodeEl.getAsString();
                    if (node.isBlank()) throw new IllegalStateException("blank cloakNode in beamMantle " + groupId);
                    cloakNodes.add(node);
                }
                if (unitIds.isEmpty() || cloakNodes.isEmpty()) {
                    throw new IllegalStateException("beamMantle requires non-empty unitIds and cloakNodes: " + groupId);
                }
                var rule = new BeamMantleRule(groupId, List.copyOf(unitIds), maxPoolRaw, List.copyOf(cloakNodes));
                for (String uid : rule.unitIds()) {
                    if (mantles.put(uid, rule) != null) {
                        throw new IllegalStateException("overlapping beamMantle unitId: " + uid);
                    }
                }
            }
        }

        Map<String, HpFormLockRule> locks = new HashMap<>();
        if (root.has("hpFormLocks")) {
            for (var el : root.getAsJsonArray("hpFormLocks")) {
                var row = el.getAsJsonObject();
                var rule = new HpFormLockRule(
                        row.get("normalFormUnitId").getAsString(),
                        row.get("lowHpFormUnitId").getAsString(),
                        row.get("returnFormUnitId").getAsString(),
                        row.get("thresholdPercent").getAsInt());
                if (rule.normalFormUnitId().isBlank() || rule.lowHpFormUnitId().isBlank()
                        || rule.returnFormUnitId().isBlank()
                        || rule.lowHpFormUnitId().equals(rule.returnFormUnitId())
                        || rule.thresholdPercent() < 1 || rule.thresholdPercent() > 99) {
                    throw new IllegalStateException("invalid hpFormLock rule: " + rule);
                }
                Set<String> memberIds = new HashSet<>(List.of(
                        rule.normalFormUnitId(), rule.lowHpFormUnitId(), rule.returnFormUnitId()));
                for (String uid : memberIds) {
                    if (locks.put(uid, rule) != null) {
                        throw new IllegalStateException("overlapping hpFormLock unitId: " + uid);
                    }
                }
            }
        }

        Map<ScaleKey, SkillWeaponScaleRule> scales = new HashMap<>();
        if (root.has("skillWeaponScales")) {
            for (var el : root.getAsJsonArray("skillWeaponScales")) {
                var row = el.getAsJsonObject();
                var rule = new SkillWeaponScaleRule(
                        row.get("unitId").getAsString(),
                        row.get("skillId").getAsInt(),
                        row.get("slotIndex").getAsInt(),
                        row.get("weaponId").getAsInt(),
                        row.get("minHpPercent").getAsInt(),
                        row.get("bonusDamageRaw").getAsInt(),
                        row.get("bonusAmmo").getAsInt());
                if (rule.unitId().isBlank() || rule.skillId() <= 0
                        || rule.slotIndex() < 0 || rule.slotIndex() > 2 || rule.weaponId() <= 0
                        || rule.minHpPercent() < 0 || rule.minHpPercent() > 99
                        || rule.bonusDamageRaw() < 0 || rule.bonusAmmo() < 0
                        || (rule.bonusDamageRaw() == 0 && rule.bonusAmmo() == 0)) {
                    throw new IllegalStateException("invalid skillWeaponScale rule: " + rule);
                }
                ScaleKey key = new ScaleKey(rule.unitId(), rule.slotIndex(), rule.weaponId());
                if (scales.put(key, rule) != null) {
                    throw new IllegalStateException("duplicate skillWeaponScale key: " + key);
                }
            }
        }
        return new Table(Map.copyOf(mantles), Map.copyOf(locks), Map.copyOf(scales));
    }

    private static Table load() {
        Table current = table;
        if (current != null) return current;
        synchronized (SourceCombatMechanics.class) {
            if (table != null) return table;
            try (var stream = dev.capsulearena.content.PrivateContentStreams.open(PATH)) {
                if (stream == null) {
                    table = Table.EMPTY;
                } else {
                    var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                    table = parse(root);
                }
            } catch (IOException error) {
                throw new IllegalStateException("combat mechanics unreadable", error);
            }
            return table;
        }
    }
}
