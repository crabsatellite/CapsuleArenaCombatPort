package dev.capsulearena.combat;

import dev.capsulearena.data.ArenaStatAdapter;

/**
 * HP/Shield integer split recovered from the paired current BattleServer
 * (SHA-256
 * {@code f74d16037fc8f4fe49a8041488aabd1948df1b1a9f2d125de9dad4a2347b63a4}).
 *
 * <p>The current {@code CalcAttackDamage} at {@code 0x0047C240} dispatches via
 * {@code 0x004162E8} to the current router at {@code 0x004A2440}. Both the
 * shield share and HP share are computed with independent unsigned integer
 * divisions before shield capacity is compared. This deliberately preserves
 * the source's discarded split remainders instead of recomputing HP as a float
 * {@code incoming-absorbed} remainder.
 */
public final class SourceShieldDamageRouter {

    public record Context(
            int rangeTypeRaw,
            WeaponHitType hitType,
            int pierceRaw,
            int pierceRateRaw,
            boolean dynamicProducersResolved,
            int attackerRateModifierRaw,
            int targetRangeType2BonusRaw,
            int targetRangeType3BonusRaw,
            boolean attackerType3BypassFlag
    ) {
        public static final Context UNRESOLVED = new Context(
                0, WeaponHitType.UNKNOWN, 0, 0,
                false, 0, 0, 0, false);

        public int targetRangeBonusRaw() {
            return switch (rangeTypeRaw) {
                case 2 -> targetRangeType2BonusRaw;
                case 3 -> targetRangeType3BonusRaw;
                default -> 0;
            };
        }

        public boolean selectsSpecialType3BeamBranch(int shieldTypeRaw) {
            int rangeBonus = targetRangeBonusRaw();
            return dynamicProducersResolved
                    && (rangeTypeRaw == 2 || rangeTypeRaw == 3)
                    && (pierceRaw == 1 || rangeBonus != 0)
                    && hitType == WeaponHitType.BEAM_ENERGY
                    && shieldTypeRaw == 3
                    && !attackerType3BypassFlag;
        }
    }

    public record Result(
            float incomingDamage,
            float requestedShieldDamage,
            float absorbedShieldDamage,
            float healthDamage,
            float remainingShield,
            boolean shieldDepleted,
            int sourceIncomingDamage,
            int sourceRequestedShieldDamage,
            int sourceHealthDamage,
            int sourceRemainingShield,
            int effectiveShieldRateRaw,
            String sourceBranch
    ) {}

    public record SourceResult(
            int incomingDamage,
            int requestedShieldDamage,
            int absorbedShieldDamage,
            int healthDamage,
            int remainingShield,
            boolean shieldDepleted,
            int effectiveShieldRateRaw,
            String sourceBranch
    ) {}

    private SourceShieldDamageRouter() {}

    public static Result route(float incomingDamage, float currentShield,
                               int shieldRateRaw) {
        return routeCurrentServer(
                incomingDamage, currentShield, shieldRateRaw, 0,
                Context.UNRESOLVED);
    }

    public static Result routeCurrentServer(
            float incomingDamage, float currentShield, int shieldRateRaw,
            int shieldTypeRaw, Context context) {
        float incoming = Math.max(0.0f, incomingDamage);
        float shield = Math.max(0.0f, currentShield);
        int sourceIncoming = toSourceUnitsFloor(incoming);
        int sourceShield = toSourceUnitsNearest(shield);
        return routeCurrentServerPacket(sourceIncoming,sourceShield,shieldRateRaw,shieldTypeRaw,context);
    }
    /** Already validated source DWORD; no float divide/floor roundtrip. */
    public static Result routeCurrentServerPacket(int sourceIncoming,int sourceShield,int shieldRateRaw,int shieldTypeRaw,Context context) {
        requireNonNegative(sourceIncoming,"sourceIncoming");requireNonNegative(sourceShield,"sourceShield");
        if (shieldRateRaw < 0 || shieldRateRaw > 100) {
            return fromSource(new SourceResult(
                    sourceIncoming, 0, 0, sourceIncoming, sourceShield,
                    false, 0, "fail-closed-invalid-source-rate"));
        }
        Context resolved = context != null ? context : Context.UNRESOLVED;
        if (resolved.selectsSpecialType3BeamBranch(shieldTypeRaw)) {
            return fromSource(routeSpecialType3BeamSource(
                    sourceIncoming, sourceShield, shieldRateRaw,
                    resolved.attackerRateModifierRaw(),
                    resolved.targetRangeBonusRaw(), resolved.pierceRateRaw()));
        }
        return fromSource(routeNormalSource(
                sourceIncoming, sourceShield, shieldRateRaw,
                resolved.dynamicProducersResolved()
                        ? resolved.attackerRateModifierRaw() : 0));
    }

    /** Exact normal branch at BattleServer.exe 0x004A25D9..0x004A2656. */
    public static SourceResult routeNormalSource(
            int incomingDamage, int currentShield, int baseShieldRateRaw,
            int attackerSkillPartRateModifierRaw) {
        requireNonNegative(incomingDamage, "incomingDamage");
        requireNonNegative(currentShield, "currentShield");
        int effectiveRate = Math.clamp(
                baseShieldRateRaw + attackerSkillPartRateModifierRaw, 0, 100);
        int requested = unsignedMultiplyDivide100(incomingDamage, effectiveRate);
        int healthShare = unsignedMultiplyDivide100(
                incomingDamage, 100 - effectiveRate);
        return finishSourceRoute(
                incomingDamage, currentShield, requested, healthShare,
                effectiveRate, "current-server-normal-integer-split");
    }

    /**
     * Exact ShieldType=3/beam/pierce branch at 0x004A24A3..0x004A25D7.
     * The runtime does not call this until the three dynamic SkillPart producers
     * listed in <research>current-shield-routing.json are joined.
     */
    public static SourceResult routeSpecialType3BeamSource(
            int incomingDamage, int currentShield, int baseShieldRateRaw,
            int attackerSkillPartRateModifierRaw, int targetRangeBonusRaw,
            int weaponPierceRateRaw) {
        requireNonNegative(incomingDamage, "incomingDamage");
        requireNonNegative(currentShield, "currentShield");
        int effectiveRate = Math.clamp(
                baseShieldRateRaw + attackerSkillPartRateModifierRaw, 0, 100);
        int totalBonus = targetRangeBonusRaw + weaponPierceRateRaw;
        // BattleServer 0x004A2559 uses JBE, so this comparison is unsigned.
        // Negative signed SkillPart bonuses therefore do not produce a wrapped
        // residual byte; they leave it at the initialized zero.
        int residualRate = Integer.compareUnsigned(effectiveRate, totalBonus) > 0
                ? (effectiveRate - totalBonus) & 0xFF : 0;
        int requested = unsignedMultiplyDivide100(
                incomingDamage, 100 - totalBonus);
        int healthShare = unsignedMultiplyDivide100(
                incomingDamage, 100 - residualRate);
        return finishSourceRoute(
                incomingDamage, currentShield, requested, healthShare,
                effectiveRate, "current-server-type3-beam-pierce-split");
    }

    private static SourceResult finishSourceRoute(
            int incomingDamage, int currentShield, int requested,
            int healthShare, int effectiveRate, String branch) {
        if (Integer.compareUnsigned(currentShield, requested) > 0) {
            int remaining = currentShield - requested;
            return new SourceResult(
                    incomingDamage, requested, requested, healthShare, remaining,
                    false, effectiveRate, branch);
        }
        int absorbed = currentShield;
        int health = requested - currentShield + healthShare;
        return new SourceResult(
                incomingDamage, requested, absorbed, health, 0,
                currentShield > 0 && requested > 0,
                effectiveRate, branch);
    }

    /** x86 IMUL low-32 followed by unsigned DIV 100. */
    private static int unsignedMultiplyDivide100(int value, int factor) {
        int lowProduct = value * factor;
        long quotient = Integer.toUnsignedLong(lowProduct) / 100L;
        return (int) quotient;
    }

    private static void requireNonNegative(int value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative");
        }
    }

    private static int toSourceUnitsFloor(float minecraftValue) {
        double source = minecraftValue / ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC;
        return Math.max(0, (int) Math.floor(source + 1.0E-6));
    }

    private static int toSourceUnitsNearest(float minecraftValue) {
        return Math.max(0, Math.round(
                minecraftValue / ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC));
    }

    private static Result fromSource(SourceResult source) {
        return new Result(
                ArenaStatAdapter.toMinecraftDamage(source.incomingDamage()),
                ArenaStatAdapter.toMinecraftDamage(source.requestedShieldDamage()),
                ArenaStatAdapter.toMinecraftDamage(source.absorbedShieldDamage()),
                ArenaStatAdapter.toMinecraftDamage(source.healthDamage()),
                ArenaStatAdapter.toMinecraftDamage(source.remainingShield()),
                source.shieldDepleted(),
                source.incomingDamage(),
                source.requestedShieldDamage(),
                source.healthDamage(),
                source.remainingShield(),
                source.effectiveShieldRateRaw(),
                source.sourceBranch());
    }
}
