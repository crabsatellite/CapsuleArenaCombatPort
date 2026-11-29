package dev.capsulearena.combat;

/** Literal weapon-side fields carried into a concrete target hit event. */
public record SourceHitReactionProfile(
        int sourceWeaponId,
        WeaponHitType hitType,
        int hurtTypeRaw,
        int stunBaseRaw,
        int stunFinalRaw,
        int stunAppliedRaw,
        SourceUnitHurtState unitHurtState,
        int sourceComboIndex,
        boolean sourceFinalCombo,
        int knockbackRaw,
        String impactEffectPath,
        String claimStatus,
        int commandHurtTypeRaw,
        CommandSource commandSource) {

    public enum CommandSource { EXPLICIT, TARGET_AWARE_RAY, RAY_WITHOUT_TARGET, MOVING_PROJECTILE, IMMEDIATE_COMBO }

    public static CommandSource actorCommandSource(WeaponDeliveryKind delivery) {
        return switch(delivery) {
            case FUNNEL -> CommandSource.RAY_WITHOUT_TARGET;
            case REMOTE_MELEE -> CommandSource.TARGET_AWARE_RAY;
            default -> throw new IllegalArgumentException("not an actor command producer: "+delivery);
        };
    }

    /** Explicit reaction/fixture producers retain their supplied command.
     * Ordinary factories below supply command0C+18 independently of status+44. */
    public SourceHitReactionProfile(int sourceWeaponId, WeaponHitType hitType,
            int hurtTypeRaw, int stunBaseRaw, int stunFinalRaw, int stunAppliedRaw,
            SourceUnitHurtState unitHurtState, int sourceComboIndex,
            boolean sourceFinalCombo, int knockbackRaw, String impactEffectPath,
            String claimStatus) {
        this(sourceWeaponId, hitType, hurtTypeRaw, stunBaseRaw, stunFinalRaw,
                stunAppliedRaw, unitHurtState, sourceComboIndex, sourceFinalCombo,
                knockbackRaw, impactEffectPath, claimStatus,
                unitHurtState == null ? -1 : unitHurtState.getSourceRaw(), CommandSource.EXPLICIT);
    }

    public static final SourceHitReactionProfile UNRESOLVED =
            new SourceHitReactionProfile(-1, WeaponHitType.UNKNOWN, -1,
                    0, 0, 0, SourceUnitHurtState.UNKNOWN, -1, false,
                    0, "", "reverse-engineering-required");

    public static SourceHitReactionProfile fromMinecraftMobHit(String impactEffectPath) {
        return new SourceHitReactionProfile(-1, WeaponHitType.UNKNOWN, SourceUnitHurtState.NORMAL.getSourceRaw(),
                0, 0, 0, SourceUnitHurtState.NORMAL, -1, false, 0, impactEffectPath, "minecraft-mob-hit");
    }

    public SourceHitReactionProfile {
        hitType = hitType != null ? hitType : WeaponHitType.UNKNOWN;
        unitHurtState = unitHurtState != null ? unitHurtState : SourceUnitHurtState.UNKNOWN;
        impactEffectPath = impactEffectPath != null ? impactEffectPath : "";
        claimStatus = claimStatus != null ? claimStatus : "reverse-engineering-required";
        commandSource = commandSource != null ? commandSource : CommandSource.EXPLICIT;
    }

    public SourceHitReactionProfile withResolvedStun(int resolvedRaw, String resolutionStatus) {
        return new SourceHitReactionProfile(
                sourceWeaponId, hitType, hurtTypeRaw, stunBaseRaw, stunFinalRaw,
                resolvedRaw, unitHurtState, sourceComboIndex, sourceFinalCombo,
                knockbackRaw, impactEffectPath,
                claimStatus + "+" + resolutionStatus, commandHurtTypeRaw, commandSource);
    }

    /** Replace the target-side state after common victim-stun promotion. */
    public SourceHitReactionProfile withResolvedTargetState(
            int resolvedRaw, SourceUnitHurtState resolvedState, String resolutionStatus) {
        return new SourceHitReactionProfile(
                sourceWeaponId, hitType, hurtTypeRaw, stunBaseRaw, stunFinalRaw,
                resolvedRaw, resolvedState, sourceComboIndex, sourceFinalCombo,
                knockbackRaw, impactEffectPath,
                claimStatus + "+" + resolutionStatus, commandHurtTypeRaw, commandSource);
    }

    public SourceHitReactionProfile withCommandHurtType(int raw) {
        return new SourceHitReactionProfile(sourceWeaponId, hitType, hurtTypeRaw,
                stunBaseRaw, stunFinalRaw, stunAppliedRaw, unitHurtState,
                sourceComboIndex, sourceFinalCombo, knockbackRaw, impactEffectPath,
                claimStatus, raw, commandSource);
    }

    /** Compatibility alias for older callers and generated source maps. */
    public SourceHitReactionProfile withResolvedMeleeState(
            int resolvedRaw, SourceUnitHurtState resolvedState, String resolutionStatus) {
        return withResolvedTargetState(resolvedRaw, resolvedState, resolutionStatus);
    }

    /** Server state 1 and StunBase are separate from command0C's HurtType byte. */
    public static SourceHitReactionProfile fromSlot(WeaponSlot slot) {
        return fromRangedSlot(slot, false);
    }

    /** Source CUnit moving-projectile collision rule at 0x00643F0C and sibling paths. */
    public static SourceHitReactionProfile fromRangedSlot(WeaponSlot slot,
                                                           boolean sourceEndingFlag) {
        if (slot == null) return UNRESOLVED;
        CommandSource commandSource = slot.getSourceProfile().speedRateRaw() == 0
                ? CommandSource.TARGET_AWARE_RAY : CommandSource.MOVING_PROJECTILE;
        return fromRangedContact(slot, sourceEndingFlag, commandSource);
    }

    /** The resolved per-barrel ray owns the command, including scoped physical shots. */
    public static SourceHitReactionProfile fromRangedRay(WeaponSlot slot) {
        if (slot == null) return UNRESOLVED;
        return fromRangedContact(slot, false, CommandSource.TARGET_AWARE_RAY);
    }

    private static SourceHitReactionProfile fromRangedContact(WeaponSlot slot,
            boolean sourceEndingFlag, CommandSource commandSource) {
        WeaponSourceProfile source = slot.getSourceProfile();
        SourceUnitHurtState state = sourceEndingFlag && source.hurtTypeRaw() == 2
                ? SourceUnitHurtState.KNOCKDOWN : SourceUnitHurtState.NORMAL;
        return new SourceHitReactionProfile(
                slot.getSourceWeaponId(), slot.getHitType(), source.hurtTypeRaw(),
                source.stunBaseRaw(), source.stunFinalRaw(), source.stunBaseRaw(), state,
                0, false, source.knockbackRaw(), source.impactEffectPath(),
                "client-moving-projectile-state-1-raw2-ending-promotion-source-backed",
                source.hurtTypeRaw(), commandSource);
    }

    /**
     * Source immediate-contact combo rule used by the melee contact bridge
     * ({@code CUnitAttackFSM::RangedAttack}, {@code 0x006B1CF0}). Ordinary
     * ranged/hitscan delivery is a separate state-1 producer and must use
     * {@link #fromRangedSlot(WeaponSlot, boolean)}. Non-final melee contacts
     * use StunBase/state 1; the last zero-based contact uses StunFinal/state 2.
     */
    public static SourceHitReactionProfile fromComboContact(WeaponSlot slot, int comboIndex) {
        if (slot == null) return UNRESOLVED;
        WeaponSourceProfile source = slot.getSourceProfile();
        int normalizedCombo = Math.max(0, comboIndex);
        boolean finalCombo = normalizedCombo == Math.max(1, slot.comboMax) - 1;
        return new SourceHitReactionProfile(
                slot.getSourceWeaponId(), slot.getHitType(), source.hurtTypeRaw(),
                source.stunBaseRaw(), source.stunFinalRaw(),
                finalCombo ? source.stunFinalRaw() : source.stunBaseRaw(),
                finalCombo ? SourceUnitHurtState.KNOCKDOWN : SourceUnitHurtState.NORMAL,
                normalizedCombo, finalCombo, source.knockbackRaw(), source.impactEffectPath(),
                "client-immediate-combo-contact-state-and-stun-selection-source-backed",
                finalCombo ? 2 : 1, CommandSource.IMMEDIATE_COMBO);
    }

    public static SourceHitReactionProfile fromMeleeCombo(WeaponSlot slot, int comboIndex) {
        return fromComboContact(slot, comboIndex);
    }

    /** Special-state producer is not yet closed; preserve that boundary explicitly. */
    public static SourceHitReactionProfile fromSpecialSlot(WeaponSlot slot) {
        if (slot == null) return UNRESOLVED;
        WeaponSourceProfile source = slot.getSourceProfile();
        return new SourceHitReactionProfile(
                slot.getSourceWeaponId(), slot.getHitType(), source.hurtTypeRaw(),
                source.stunBaseRaw(), source.stunFinalRaw(), source.stunBaseRaw(),
                SourceUnitHurtState.UNKNOWN, 0, false, source.knockbackRaw(),
                source.impactEffectPath(), "special-unit-hurt-state-producer-reverse-engineering-required");
    }

    /**
     * Direct weapon-hurt-type packet carrier used by the current client at
     * {@code 0x00409F90} and by the special-map producer at
     * {@code 0x006C52B3}. Raw zero applies damage without a state transition;
     * one is ordinary hurt and two is knockdown. Moving-projectile and
     * immediate-combo paths remain separate because they author their own
     * state values.
     */
    public static SourceHitReactionProfile fromDirectHurtTypeSlot(
            WeaponSlot slot, String producerStatus) {
        if (slot == null) return UNRESOLVED;
        WeaponSourceProfile source = slot.getSourceProfile();
        SourceUnitHurtState state = SourceUnitHurtState.fromSourceRaw(source.hurtTypeRaw());
        return new SourceHitReactionProfile(
                slot.getSourceWeaponId(), slot.getHitType(), source.hurtTypeRaw(),
                source.stunBaseRaw(), source.stunFinalRaw(), source.stunBaseRaw(), state,
                0, false, source.knockbackRaw(), source.impactEffectPath(),
                producerStatus != null ? producerStatus
                        : "client-direct-hurt-type-packet-source-backed");
    }

    public static SourceHitReactionProfile fromMapWeaponSlot(WeaponSlot slot) {
        return fromDirectHurtTypeSlot(slot,
                "client-special-map-weapon-direct-hurt-type-0x006C52B3-source-backed");
    }

    public static SourceHitReactionProfile fromMapClearSlot(WeaponSlot slot) {
        var p=fromMapWeaponSlot(slot);
        return new SourceHitReactionProfile(p.sourceWeaponId(),p.hitType(),p.hurtTypeRaw(),
                p.stunBaseRaw(),p.stunFinalRaw(),0,SourceUnitHurtState.KNOCKDOWN,0,false,
                p.knockbackRaw(),"","client-map-clear-req0xA39-state2-no-hp-0x006C3E25");
    }

    /**
     * Alternate-snapshot Rush damage and hurt state are separate packets.
     * The terminal Rush path at {@code 0x006BDFA0} sends request {@code 0x056B}
     * with state 2 at {@code +0x0E}. The local protocol relay at
     * {@code 0x00626370} copies that byte into
     * {@code PT_NTF_SPECIAL_RUSH_HURT (0x095E) +0x0A}, which the notification
     * consumer at {@code 0x004CDE00} dispatches as unit command {@code 0x1C}.
     */
    public static SourceHitReactionProfile fromVersionedRushSlot(WeaponSlot slot) {
        if (slot == null) return UNRESOLVED;
        WeaponSourceProfile source = slot.getSourceProfile();
        return new SourceHitReactionProfile(
                slot.getSourceWeaponId(), slot.getHitType(), source.hurtTypeRaw(),
                source.stunBaseRaw(), source.stunFinalRaw(), source.stunBaseRaw(),
                SourceUnitHurtState.KNOCKDOWN, 0, true, source.knockbackRaw(),
                source.impactEffectPath(),
                "client-rush-terminal-req-0x056b-state-2-relay-0x095e-source-backed");
    }
    /** 4C4740 NTF_SPECIAL_RUSH_DAMAGE emits command1C with state1 at+1C;
     * final 056B/095E state2 is a separate no-HP notification. */
    public static SourceHitReactionProfile fromRushDamagePulse(WeaponSlot slot) {
        var source=slot.getSourceProfile();
        return new SourceHitReactionProfile(slot.getSourceWeaponId(),slot.getHitType(),source.hurtTypeRaw(),
                source.stunBaseRaw(),source.stunFinalRaw(),source.stunFinalRaw(),SourceUnitHurtState.NORMAL,
                0,false,0,source.impactEffectPath(),"client-NTF-rush-damage-4C4740-command1C-state1");
    }

    /**
     * Cinematic special victim state proven by current-client object-message
     * producers: SpecialMelee at 0x006C0C30 and the twelve-target
     * SpecialRanged handler at 0x006C1610 both send state 4 to controlled
     * targets. The attacker separately owns state 3.
     */
    public static SourceHitReactionProfile fromCinematicSpecialVictim(WeaponSlot slot) {
        if (slot == null) return UNRESOLVED;
        WeaponSourceProfile source = slot.getSourceProfile();
        return new SourceHitReactionProfile(
                slot.getSourceWeaponId(), slot.getHitType(), source.hurtTypeRaw(),
                source.stunBaseRaw(), source.stunFinalRaw(), source.stunBaseRaw(),
                SourceUnitHurtState.SPECIAL_HURT, 0, false, source.knockbackRaw(),
                source.impactEffectPath(),
                "client-special-melee-and-ranged-state-4-producer-source-backed");
    }
}
