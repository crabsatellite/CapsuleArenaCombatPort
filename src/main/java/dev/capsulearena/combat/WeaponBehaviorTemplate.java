package dev.capsulearena.combat;

import java.util.Objects;

/**
 * Source-linked behavior shared by every weapon record with the same proven dispatch family.
 *
 * <p>The GDT secondary type is intentionally not converted by a default switch. Unknown values
 * remain {@link WeaponBehaviorKind#UNRESOLVED} until decompiled control flow and a runtime E2E
 * scenario establish the mapping.</p>
 */
public record WeaponBehaviorTemplate(
        int sourceWeaponType,
        WeaponBehaviorKind kind,
        String sourceEvidence,
        String actionTimelineId,
        String serverGameTestId,
        String bareMetalScenarioId,
        CombatEvidenceStatus status) {

    public WeaponBehaviorTemplate {
        kind = Objects.requireNonNull(kind, "kind");
        sourceEvidence = Objects.requireNonNullElse(sourceEvidence, "");
        actionTimelineId = Objects.requireNonNullElse(actionTimelineId, "");
        serverGameTestId = Objects.requireNonNullElse(serverGameTestId, "");
        bareMetalScenarioId = Objects.requireNonNullElse(bareMetalScenarioId, "");
        status = Objects.requireNonNull(status, "status");
        if (status == CombatEvidenceStatus.RUNTIME_VERIFIED
                && (kind == WeaponBehaviorKind.UNRESOLVED
                || sourceEvidence.isBlank()
                || actionTimelineId.isBlank()
                || serverGameTestId.isBlank()
                || bareMetalScenarioId.isBlank())) {
            throw new IllegalArgumentException("runtime-verified weapon templates require source, timeline, GameTest, and bare-metal evidence");
        }
    }

    public static WeaponBehaviorTemplate unresolved(int sourceWeaponType) {
        return new WeaponBehaviorTemplate(
                sourceWeaponType,
                WeaponBehaviorKind.UNRESOLVED,
                "0012.gdt offset 107; semantic dispatch pending",
                "",
                "",
                "",
                CombatEvidenceStatus.REVERSE_ENGINEERING_REQUIRED);
    }

    /**
     * Resolve the source weapon dispatch enum read by CUnitAttackFSM::AttackBranch.
     * This proves the high-level FSM family only; projectile delivery and timing
     * remain adaptation work, so the returned template is never runtime-verified.
     */
    public static WeaponBehaviorTemplate fromSourceWeaponType(int sourceWeaponType) {
        WeaponBehaviorKind resolved = switch (sourceWeaponType) {
            case 1 -> WeaponBehaviorKind.MELEE_COMBO;
            case 2, 5 -> WeaponBehaviorKind.RANGED_ATTACK;
            case 3 -> WeaponBehaviorKind.SNIPER;
            case 4, 6, 7 -> WeaponBehaviorKind.FUNNEL;
            case 8 -> WeaponBehaviorKind.RUSH;
            default -> WeaponBehaviorKind.UNRESOLVED;
        };
        if (resolved == WeaponBehaviorKind.UNRESOLVED) {
            return unresolved(sourceWeaponType);
        }
        return new WeaponBehaviorTemplate(
                sourceWeaponType,
                resolved,
                "client/chunk_013.c CUnitAttackFSM::AttackBranch reads UnitWeaponGridData+0x6A",
                "",
                "",
                "",
                CombatEvidenceStatus.SEMANTIC_DERIVED);
    }

    public boolean mayShipAsParity() {
        return status.mayShipAsParity();
    }
}
