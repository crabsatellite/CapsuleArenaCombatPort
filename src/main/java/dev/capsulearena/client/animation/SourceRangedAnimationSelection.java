package dev.capsulearena.client.animation;

import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.movement.MovementState;

import java.util.Objects;

/** Literal ordinary ranged presentation from current EXE 00694640 (3115 bytes). */
public record SourceRangedAnimationSelection(String action, ResourceLocation animation, int commandType) {
    public SourceRangedAnimationSelection(String action,ResourceLocation animation){this(action,animation,3);}

    /**
     * Complete ordinary non-item decision. D48 FLIGHT and D8C contact are
     * independent source inputs; UNKNOWN is rejected only where it changes the
     * selected action/command and B39 writer.
     */
    public static SourceRangedAnimationDecision decideOrdinary(UnitDefinition unit,
            UnitDefinition.CombatWeapon weapon, MovementState movement, int direction,
            int admittedJumpState, int admittedTerrainFlags,
            SourceRangedAnimationDecision.D8cContact d8cContact) {
        Objects.requireNonNull(d8cContact, "d8cContact");
        if (!ordinaryApplicable(unit, weapon) || movement == null)
            return SourceRangedAnimationDecision.notApplicable();
        boolean moving = weapon.getSourceProfile().movingShot() != 0;
        boolean flight = (admittedTerrainFlags
                & dev.capsulearena.movement.SourceTerrainFlags.FLIGHT) != 0;
        boolean run = movement == MovementState.RUN;
        boolean boostDash = movement == MovementState.BOOST_DASH;
        boolean jump = admittedJumpState
                == dev.capsulearena.movement.SourceJumpActionRuntime.JUMP;
        if (moving && flight && run && jump && !boostDash
                && d8cContact == SourceRangedAnimationDecision.D8cContact.UNKNOWN)
            return SourceRangedAnimationDecision.unsupportedD8c();
        boolean contact = d8cContact == SourceRangedAnimationDecision.D8cContact.CONTACT;
        var request = SourceRangedAnimationAction.select(
                weapon.getSourceAttackActionNames(),
                weapon.getSourceProfile().meleeTrackingStartAction(),
                moving, flight, contact, run, boostDash, jump, direction);
        var b39 = b39WriterPolicy(moving, flight && !contact, run, boostDash, jump);
        return resolveLiteral(unit, request.action(), request.commandType(), b39);
    }

    /**
     * Compatibility moving-overlay decision. It intentionally does not infer
     * the complete standing/Jump/D8C RangeInit branch.
     */
    public static SourceRangedAnimationDecision decideMovingOverlay(UnitDefinition unit,
            UnitDefinition.CombatWeapon weapon, MovementState movement, int direction) {
        if (!ordinaryApplicable(unit, weapon)
                || weapon.getSourceProfile().movingShot() == 0
                || movement != MovementState.RUN && movement != MovementState.BOOST_DASH)
            return SourceRangedAnimationDecision.notApplicable();
        String action = SourceRangedAnimationAction.resolve(
                weapon.getSourceAttackActionNames(), movement, direction);
        if (action == null)
            return SourceRangedAnimationDecision.notApplicable();
        var b39 = movement == MovementState.BOOST_DASH
                ? SourceRangedAnimationDecision.B39WriterPolicy.SET_ONE
                : SourceRangedAnimationDecision.B39WriterPolicy.PRESERVE_EXISTING;
        return resolveLiteral(unit, action, 3, b39);
    }

    /** Only a source-backed effective Jump member can select weapon+19C. The
     * flight-terrain RUN/contact branch is not guessed from vanilla onGround. */
    public static SourceRangedAnimationSelection resolve(UnitDefinition unit,
            UnitDefinition.CombatWeapon weapon,MovementState movement,int direction,
            int admittedJumpState,int admittedTerrainFlags){
        if(admittedJumpState!=dev.capsulearena.movement.SourceJumpActionRuntime.JUMP
                ||movement==MovementState.BOOST_DASH&&weapon!=null&&weapon.getSourceProfile().movingShot()!=0)
            return resolve(unit,weapon,movement,direction);
        return decideOrdinary(unit, weapon, movement, direction, admittedJumpState,
                admittedTerrainFlags, SourceRangedAnimationDecision.D8cContact.UNKNOWN)
                .selectionOrNull();
    }

    public static SourceRangedAnimationSelection resolve(UnitDefinition unit,
            UnitDefinition.CombatWeapon weapon, MovementState movement, int direction) {
        return decideMovingOverlay(unit, weapon, movement, direction).selectionOrNull();
    }

    private static boolean ordinaryApplicable(UnitDefinition unit,
            UnitDefinition.CombatWeapon weapon) {
        if (unit == null || weapon == null || !weapon.getType().isRanged())
            return false;
        var names=weapon.getSourceAttackActionNames();
        if(names.size()<3||!names.get(0).equals(weapon.getSourceObsAction("range_fire")))
            return false;
        var carrier=weapon.getSourceAnimationCarrierModel("range_fire");
        return (carrier == null || carrier.isBlank() || carrier.equals(unit.getModelId()))
                && weapon.getSourceProfile().rangedScriptFunction().isBlank();
    }

    private static SourceRangedAnimationDecision resolveLiteral(UnitDefinition unit,
            String action, int commandType,
            SourceRangedAnimationDecision.B39WriterPolicy b39WriterPolicy) {
        var animation = action.isEmpty()
                ? null : unit.getRuntimeResource("animation." + action);
        if(animation==null)
            return SourceRangedAnimationDecision.lookupMiss(action,commandType,b39WriterPolicy);
        var binding=dev.capsulearena.combat.SourceModelActionCatalog
                .packagedUnitModel(unit.getModelId()).action(action);
        if (binding != null && binding.profile() == null) {
            return SourceRangedAnimationDecision.unresolvedActionProfile(action, commandType, b39WriterPolicy);
        }
        if(binding==null || !binding.ownsProfile(binding.profile())
                || !SourceRangedAnimationDecision.matchesResource(binding,animation))
            throw new IllegalStateException("ordinary RangeInit unit projection differs from packaged Common/ANI binding: "
                    +unit.getUnitId()+":"+action+"/"+animation);
        return SourceRangedAnimationDecision.play(binding,animation,commandType,b39WriterPolicy);
    }

    private static SourceRangedAnimationDecision.B39WriterPolicy b39WriterPolicy(
            boolean moving, boolean flightWithoutContact, boolean run,
            boolean boostDash, boolean jump) {
        if (!moving)
            return SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO;
        if (boostDash)
            return SourceRangedAnimationDecision.B39WriterPolicy.SET_ONE;
        if (run && (flightWithoutContact || !jump))
            return SourceRangedAnimationDecision.B39WriterPolicy.PRESERVE_EXISTING;
        return jump
                ? SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO
                : SourceRangedAnimationDecision.B39WriterPolicy.PRESERVE_EXISTING;
    }
}
