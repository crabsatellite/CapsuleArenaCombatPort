package dev.capsulearena.combat;

import java.util.List;

/**
 * Literal source carrier for one unit form's shield/guard data.
 *
 * <p>The current client copies {@code 0011.gdt +0x145} into separate current
 * and maximum shield fields at unit construction.  The following byte fields
 * are consumed by the original hit-validity path. The percentage split is
 * recovered from the paired current BattleServer. Its independent unsigned
 * integer splits and the empty/selectable-custom-loadout ShieldType=3
 * beam/pierce branch are consumed. Custom option 3663042 reaches signed
 * SkillPart+0x34 in source order. Option 3663043 belongs to the independent
 * unit-SP path and must not be applied to shield capacity.
 */
public record SourceGuardProfile(
        int capacityRaw,
        float capacity,
        int shieldTypeRaw,
        int shieldRateRaw,
        List<Integer> shieldDirectionModesRaw,
        String shieldId,
        String damageRoutingStatus,
        String directionClassificationStatus,
        String activeGuardCapacityGateStatus,
        String regenerationMode,
        String claimStatus
) {
    public SourceGuardProfile {
        capacityRaw = Math.max(0, capacityRaw);
        capacity = Math.max(0.0f, capacity);
        shieldDirectionModesRaw = List.copyOf(shieldDirectionModesRaw);
        shieldId = shieldId == null ? "" : shieldId;
        damageRoutingStatus = requireStatus(
                "damageRoutingStatus", damageRoutingStatus);
        directionClassificationStatus = requireStatus(
                "directionClassificationStatus", directionClassificationStatus);
        activeGuardCapacityGateStatus = requireStatus(
                "activeGuardCapacityGateStatus", activeGuardCapacityGateStatus);
        regenerationMode = requireStatus("regenerationMode", regenerationMode);
        claimStatus = requireStatus("claimStatus", claimStatus);
    }

    private static String requireStatus(String field, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "source guard profile is missing provenance field " + field);
        }
        return value;
    }

    /** Legacy/non-source definitions keep their old provisional capacity. */
    public static SourceGuardProfile provisional(float capacity) {
        return new SourceGuardProfile(
                Math.round(Math.max(0.0f, capacity)),
                capacity,
                0,
                0,
                List.of(),
                "",
                "provisional-non-source-definition",
                "provisional-non-source-definition",
                "provisional-non-source-definition",
                "none",
                "provisional-non-source-definition"
        );
    }

    /**
     * original client reads the per-weapon byte at GDT {@code +0x14E + weaponSlot}.
     * The retained six-byte source array begins one byte earlier at +0x14D.
     */
    public int directionModeForWeaponSlot(int weaponSlot) {
        int sourceIndex = weaponSlot + 1;
        if (sourceIndex < 1 || sourceIndex >= shieldDirectionModesRaw.size()) {
            return 0;
        }
        return shieldDirectionModesRaw.get(sourceIndex);
    }
}
