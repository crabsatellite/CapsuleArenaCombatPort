package dev.capsulearena.combat;

/** C464A0 keyboard states and 671100 / 6BA6D0 / 6B8810 / 6B3880 decisions. */
public final class SourceSniperControl {
    public enum Decision { NONE, ENTER, FIRE, EXIT, RETURN_TO_SCOPE }
    private SourceSniperControl() {}
    public static int sampleKey(int previous,boolean down) {
        if(previous<0 || previous>3)throw new IllegalArgumentException("invalid source keyboard state");
        if(!down)return previous==2 || previous==3?1:0;
        return previous==0 || previous==1?2:3;
    }
    public static boolean eligibleEdge(int keyState,int rangeType,int unitType) {
        return keyState==2 && rangeType!=1 && unitType==2;
    }
    /** MoveFSM +E8/+FC/+110: raw Hurt/Knockdown/KnockUp, not guard states. */
    public static boolean movementAllowsScope(int raw) {return raw!=11 && raw!=12 && raw!=13;}
    public static boolean blocksWeaponSelection(AttackState state) {
        return state==AttackState.SNIPING || state==AttackState.SNIPER_ATTACK;
    }
    public static Decision scopedUpdate(boolean keyEdge,boolean primaryHeld,boolean ready,boolean canFire) {
        if(primaryHeld && ready)return canFire?Decision.FIRE:Decision.NONE;
        return keyEdge?Decision.EXIT:Decision.NONE;
    }
    public static Decision attackUpdate(boolean animationComplete) {
        return animationComplete?Decision.RETURN_TO_SCOPE:Decision.NONE;
    }
}
