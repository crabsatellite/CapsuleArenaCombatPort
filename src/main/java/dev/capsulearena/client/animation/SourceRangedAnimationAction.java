package dev.capsulearena.client.animation;

import dev.capsulearena.movement.MovementState;
import java.util.List;

/** Pure action-name kernel from current EXE 00694640; no renderer/game startup. */
public final class SourceRangedAnimationAction {
    private SourceRangedAnimationAction() {}

    /** A literal wrapper request. An empty action is a real lookup request,
     * not permission to borrow the standing clip or invent a completion clock. */
    public record Request(String action, int commandType) { }

    /** Complete ordinary-weapon branch of 00694640. The caller must supply
     * actual JumpFSM+48 membership and D8C contact, NOT !onGround or hover.
     * D48&400 is a terrain bit. Item4 and attributed script/carrier routes
     * belong to their own callers and must not enter this kernel. */
    public static Request select(List<String> names, String jumpAction,
            boolean movingShot, boolean flightTerrain, boolean d8cContact,
            boolean runMember, boolean boostDashMember, boolean jumpMember,
            int direction) {
        if (names == null || names.size() < 3 || jumpAction == null)
            throw new IllegalArgumentException("literal ranged action fields required");
        String stay = names.get(0);
        if (!movingShot)
            return new Request(jumpMember && !jumpAction.isEmpty() ? jumpAction : stay, 2);
        boolean flightWithoutContact = flightTerrain && !d8cContact;
        if (boostDashMember || runMember && (flightWithoutContact || !jumpMember)) {
            String suffix = directionSuffix(direction);
            return new Request(suffix == null ? stay
                    : names.get(boostDashMember ? 2 : 1) + suffix, 3);
        }
        return jumpMember ? new Request(jumpAction, 2) : new Request(stay, 3);
    }

    public static String resolve(List<String> names,MovementState movement,int direction) {
        if(names.size()<3||direction==0)return null;
        int index=movement==MovementState.RUN?1:movement==MovementState.BOOST_DASH?2:-1;
        if(index<0||names.get(index).isBlank())return null;
        String suffix=directionSuffix(direction);
        return suffix==null?null:names.get(index)+suffix;
    }

    private static String directionSuffix(int direction) {
        return switch(direction) {
            case 1,5,7 -> "_forward";
            case 2,6,8 -> "_backward";
            case 3 -> "_right";
            case 4 -> "_left";
            default -> null;
        };
    }
}
