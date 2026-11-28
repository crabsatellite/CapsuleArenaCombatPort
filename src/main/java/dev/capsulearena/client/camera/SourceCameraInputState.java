package dev.capsulearena.client.camera;

import dev.capsulearena.combat.AttackState;

/** Event-latched unit+EAC/EB0 state; a hurt-status enum is not its producer. */
public final class SourceCameraInputState {
    public static final float DEFAULT_SCALE = 1.0f;
    public static final float SNIPER_SCALE = 18.0f;
    private boolean enabled=true;
    private float scale=DEFAULT_SCALE;
    private int disableSequence;
    private int scopeSequence;
    private boolean scoped;
    private boolean cursorVisible = true;
    public boolean enabled() {return enabled;}
    public float scale() {return scale;}
    public int disableSequence() {return disableSequence;}
    public int scopeSequence() {return scopeSequence;}
    public boolean scoped() {return scoped;}
    public boolean cursorVisible() {return cursorVisible;}
    /** 670350 changes only EAC; it does not reset EB0 or the existing rates. */
    public void enable() {enabled=true;}
    /** 670360 clears EAC, D98 and DA0, even if already disabled. */
    public void disable() {enabled=false;disableSequence++;}
    public void setScale(float value) {
        if(!Float.isFinite(value)||value<=0)throw new IllegalArgumentException("invalid native input scale");
        scale=value;
    }
    public void transition(AttackState previous,AttackState next) {
        if(previous==next)return; // in-place melee continuation is not a release callback
        // CGameInterface+9C5: map/rush COMBO entry 6C2160/6C5FA0,
        // release 6BDC00/6BDEA0. Not all specials and not a generic EAC mirror:
        // map's first attack point enables camera input while cursor stays hidden.
        if (previous == AttackState.SPECIAL_MAP_WEAPON_COMBO
                || previous == AttackState.SPECIAL_RUSH_COMBO) cursorVisible = true;
        if (next == AttackState.SPECIAL_MAP_WEAPON_COMBO
                || next == AttackState.SPECIAL_RUSH_COMBO) cursorVisible = false;
        // Player vtable E72824 routes the source release callbacks to these
        // explicit scale resets. No generic IDLE/Guard/Hurt enable is invented.
        if(previous==AttackState.SNIPING || previous==AttackState.SNIPER_ATTACK) {
            setScale(DEFAULT_SCALE);scoped=false;scopeSequence++;
        }
        // 699B20->698B90 and 699BE0->698D40 are both INIT paths.
        if(next==AttackState.SNIPING || next==AttackState.SNIPER_ATTACK) {
            setScale(SNIPER_SCALE);scoped=true;scopeSequence++;
        }
    }
    public void beginMapCombo() {disable();setScale(18);}
    public void firstMapAttackPoint() {enable();}
    public void endMapCombo() {enable();setScale(1);}
}
