package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceHitReactionProfileTest {
    @Test
    void carriesLiteralReactionAndImpactFieldsFromWeaponSlot() {
        WeaponSourceProfile source = new WeaponSourceProfile(
                1, 1, 0, 2800, 0, 0, "", "", 0.0f,
                1.0f, 0, 2, 10, 1, 200, 1000,
                0, 0, 1, 40.0f, 50.0f, 0.0f, "",
                "Fxrs\\0044.zfx", "Fxrs\\0033.zfx", "sdrs\\0020.zsd", "sdrs\\0155.zsd",
                "", "", 0, "", "", java.util.Map.of(), "", 1.0f,
                "", "", "", 0.0f, 0, 0, 0, "", 0.0f,
                java.util.List.of(), "not-applicable",
                ProjectileSubWeaponProfile.UNRESOLVED,
                "source-literal-runtime-adapter-open");
        WeaponSlot slot = new WeaponSlot(
                WeaponType.MELEE, WeaponRank.C, 40.0f, 5.0f, 0, 15, 3,
                java.util.Map.of(), WeaponHitType.MELEE_PHYSICAL,
                WeaponDeliveryKind.MELEE, SpecialAttackFamily.NONE, 41001, source);

        SourceHitReactionProfile reaction = SourceHitReactionProfile.fromMeleeCombo(slot, 0);
        assertEquals(41001, reaction.sourceWeaponId());
        assertEquals(WeaponHitType.MELEE_PHYSICAL, reaction.hitType());
        assertEquals(1, reaction.hurtTypeRaw());
        assertEquals(200, reaction.stunBaseRaw());
        assertEquals(1000, reaction.stunFinalRaw());
        assertEquals(200, reaction.stunAppliedRaw());
        assertEquals(SourceUnitHurtState.NORMAL, reaction.unitHurtState());
        assertEquals(0, reaction.sourceComboIndex());
        assertEquals(false, reaction.sourceFinalCombo());
        assertEquals("Fxrs\\0033.zfx", reaction.impactEffectPath());
        assertEquals("sdrs\\0155.zsd", source.secondarySoundPath());
    }

    @Test
    void meleeFinalComboUsesSourceStunFinalAndKnockdownState() {
        WeaponSlot slot = reactionSlot(WeaponType.MELEE, WeaponDeliveryKind.MELEE, 3, 1);

        SourceHitReactionProfile reaction = SourceHitReactionProfile.fromMeleeCombo(slot, 2);
        assertEquals(1000, reaction.stunAppliedRaw());
        assertEquals(SourceUnitHurtState.KNOCKDOWN, reaction.unitHurtState());
        assertEquals(2, reaction.sourceComboIndex());
        assertEquals(true, reaction.sourceFinalCombo());
    }

    @Test
    void rangedCurrentProfileDoesNotInventDamageThresholdKnockdown() {
        WeaponSlot slot = reactionSlot(WeaponType.RANGE, WeaponDeliveryKind.BEAM, 1, 0);

        SourceHitReactionProfile reaction = SourceHitReactionProfile.fromRangedSlot(slot, true);
        assertEquals(SourceUnitHurtState.NORMAL, reaction.unitHurtState());
        assertEquals(200, reaction.stunAppliedRaw());
        assertEquals(0, reaction.commandHurtTypeRaw(), "command0C+18 is not server status+44");
        var promoted = reaction.withResolvedTargetState(200, SourceUnitHurtState.KNOCKDOWN, "server-test");
        assertEquals(0, promoted.commandHurtTypeRaw(), "a state2 reply must not replace the admitted command byte");
        assertEquals(SourceHitReactionProfile.CommandSource.TARGET_AWARE_RAY, promoted.commandSource());
    }

    @Test
    void singleContactMeleeComboUsesFinalStateAndStunFinal() {
        WeaponSlot slot = reactionSlot(WeaponType.MELEE, WeaponDeliveryKind.MELEE, 1, 0);

        SourceHitReactionProfile reaction = SourceHitReactionProfile.fromMeleeCombo(slot, 0);
        assertEquals(SourceUnitHurtState.KNOCKDOWN, reaction.unitHurtState());
        assertEquals(1000, reaction.stunAppliedRaw());
        assertEquals(2, reaction.commandHurtTypeRaw(), "immediate combo authors its own final command2");
    }

    @Test
    void dormantRangedRawTwoEndingRuleRemainsExplicit() {
        WeaponSlot slot = reactionSlot(WeaponType.RANGE, WeaponDeliveryKind.BEAM, 1, 2);

        SourceHitReactionProfile reaction = SourceHitReactionProfile.fromRangedSlot(slot, true);
        assertEquals(SourceUnitHurtState.KNOCKDOWN, reaction.unitHurtState());
    }

    @Test
    void specialProducerDoesNotMasqueradeAsClosedNormalState() {
        WeaponSlot slot = reactionSlot(WeaponType.MELEE, WeaponDeliveryKind.SPECIAL_MELEE, 1, 1);

        SourceHitReactionProfile reaction = SourceHitReactionProfile.fromSpecialSlot(slot);
        assertEquals(SourceUnitHurtState.UNKNOWN, reaction.unitHurtState());
        assertEquals("special-unit-hurt-state-producer-reverse-engineering-required",
                reaction.claimStatus());
    }

    @Test
    void directRawZeroDealsDamageWithoutAuthoringAHurtTransition() {
        WeaponSlot slot = reactionSlot(
                WeaponType.RANGE, WeaponDeliveryKind.SPECIAL_MAP_WEAPON, 1, 0);

        SourceHitReactionProfile reaction =
                SourceHitReactionProfile.fromDirectHurtTypeSlot(slot, "direct-test");

        assertEquals(SourceUnitHurtState.NO_REACTION, reaction.unitHurtState());
        assertEquals(0, reaction.unitHurtState().getSourceRaw());
    }

    @Test
    void mapWeaponRawOneAuthorsOrdinaryHurt() {
        WeaponSlot slot = reactionSlot(
                WeaponType.RANGE, WeaponDeliveryKind.SPECIAL_MAP_WEAPON, 1, 1);

        SourceHitReactionProfile reaction = SourceHitReactionProfile.fromMapWeaponSlot(slot);

        assertEquals(SourceUnitHurtState.NORMAL, reaction.unitHurtState());
        assertEquals(1, reaction.hurtTypeRaw());
        assertEquals(
                "client-special-map-weapon-direct-hurt-type-0x006C52B3-source-backed",
                reaction.claimStatus());
    }

    @Test
    void versionedRushUsesTerminalRequestStateTwoRelayedToHurtNotification() {
        WeaponSlot slot = reactionSlot(
                WeaponType.RUSH, WeaponDeliveryKind.SPECIAL_RUSH, 1, 0);

        SourceHitReactionProfile reaction =
                SourceHitReactionProfile.fromVersionedRushSlot(slot);

        assertEquals(SourceUnitHurtState.KNOCKDOWN, reaction.unitHurtState());
        assertEquals(2, reaction.unitHurtState().getSourceRaw());
        assertTrue(reaction.sourceFinalCombo());
        assertEquals(
                "client-rush-terminal-req-0x056b-state-2-relay-0x095e-source-backed",
                reaction.claimStatus());
    }

    @Test
    void cinematicSpecialVictimUsesSourceStateFour() {
        WeaponSlot slot = reactionSlot(
                WeaponType.MELEE, WeaponDeliveryKind.SPECIAL_MELEE, 1, 1);

        SourceHitReactionProfile reaction =
                SourceHitReactionProfile.fromCinematicSpecialVictim(slot);
        assertEquals(SourceUnitHurtState.SPECIAL_HURT, reaction.unitHurtState());
        assertEquals("client-special-melee-and-ranged-state-4-producer-source-backed",
                reaction.claimStatus());
    }

    private static WeaponSlot reactionSlot(WeaponType type, WeaponDeliveryKind delivery,
                                           int comboMax, int hurtTypeRaw) {
        return reactionSlot(type,delivery,comboMax,hurtTypeRaw,0);
    }

    @Test
    void actorCommandFamiliesDoNotSubstituteTheCollisionVictimForNativeZero() {
        assertEquals(SourceHitReactionProfile.CommandSource.TARGET_AWARE_RAY,
                SourceHitReactionProfile.actorCommandSource(WeaponDeliveryKind.REMOTE_MELEE));
        assertEquals(SourceHitReactionProfile.CommandSource.RAY_WITHOUT_TARGET,
                SourceHitReactionProfile.actorCommandSource(WeaponDeliveryKind.FUNNEL));
        // Explicit policy fixture: current84 packaged actor slots have no C5
        // override. Do not present this synthetic combination as a live asset.
        var slot=reactionSlot(WeaponType.RANGE,WeaponDeliveryKind.BEAM,1,0,59008);
        assertEquals(0,SourceWeaponContactStatus.commandHurtType(slot,
                SourceHitReactionProfile.CommandSource.TARGET_AWARE_RAY,true));
        assertEquals(1,SourceWeaponContactStatus.commandHurtType(slot,
                SourceHitReactionProfile.CommandSource.MOVING_PROJECTILE,true));
        for(boolean collisionVictimFlag:new boolean[]{false,true})
            org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                    ()->SourceWeaponContactStatus.commandHurtType(slot,
                            SourceHitReactionProfile.CommandSource.RAY_WITHOUT_TARGET,collisionVictimFlag),
                    "an unresolved native object0 lookup cannot borrow the collision victim flag");
    }

    @Test
    void effectiveRayUsesTargetAwareCommandWithThePhysicalWeaponReaction() {
        WeaponSlot slot = reactionSlot(WeaponType.RANGE, WeaponDeliveryKind.SNIPER_PHYSICAL, 1, 2, 59008, 100);
        var moving = SourceHitReactionProfile.fromRangedSlot(slot, false);
        var scoped = SourceHitReactionProfile.fromRangedRay(slot);
        assertEquals(SourceHitReactionProfile.CommandSource.MOVING_PROJECTILE, moving.commandSource());
        assertEquals(SourceHitReactionProfile.CommandSource.TARGET_AWARE_RAY, scoped.commandSource());
        assertEquals(moving.hurtTypeRaw(), scoped.hurtTypeRaw());
        assertEquals(moving.stunAppliedRaw(), scoped.stunAppliedRaw());
        assertEquals(moving.impactEffectPath(), scoped.impactEffectPath());
    }

    private static WeaponSlot reactionSlot(WeaponType type, WeaponDeliveryKind delivery,
                                           int comboMax, int hurtTypeRaw, int specialFeature) {
        return reactionSlot(type, delivery, comboMax, hurtTypeRaw, specialFeature, 0);
    }

    private static WeaponSlot reactionSlot(WeaponType type, WeaponDeliveryKind delivery,
            int comboMax, int hurtTypeRaw, int specialFeature, int speedRateRaw) {
        WeaponSourceProfile source = new WeaponSourceProfile(
                1, type == WeaponType.MELEE ? 1 : 2,
                speedRateRaw, 2800, 0, specialFeature, "", "", 0.0f,
                1.0f, 0, 2, 10, hurtTypeRaw, 200, 1000,
                0, 0, 1, 40.0f, 50.0f, 0.0f, "",
                "Fxrs\\0044.zfx", "Fxrs\\0033.zfx", "sdrs\\0020.zsd", "",
                "", "", 0, "", "", java.util.Map.of(), "", 1.0f,
                "", "", "", 0.0f, 0, 0, 0, "", 0.0f,
                java.util.List.of(), "not-applicable",
                ProjectileSubWeaponProfile.UNRESOLVED,
                "source-literal-runtime-adapter-open");
        return new WeaponSlot(
                type, WeaponRank.C, 9999.0f, 50.0f, 1, 15, comboMax,
                java.util.Map.of(), WeaponHitType.BEAM_ENERGY,
                delivery, SpecialAttackFamily.NONE, 41002, source);
    }
}
