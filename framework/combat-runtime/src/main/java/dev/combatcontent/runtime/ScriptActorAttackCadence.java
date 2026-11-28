package dev.combatcontent.runtime;

import java.util.function.IntSupplier;

/** Resolves the actor script's request into a held input or one eligible pulse. */
public final class ScriptActorAttackCadence {
    private final int successionPause, pulsePause;
    private int remaining;
    private boolean succession, drive;

    public ScriptActorAttackCadence(int successionPause,int pulsePause) {
        if (successionPause<0 || pulsePause<0 || pulsePause>Integer.MAX_VALUE-9)
            throw new IllegalArgumentException("invalid script attack pauses");
        this.successionPause=successionPause;
        this.pulsePause=pulsePause;
    }

    public void setSuccession(boolean held) {
        succession=held;
    }

    public void release() {
        drive=false;
    }

    public boolean advance(boolean requested,boolean movementOwnsState,IntSupplier nextRandom) {
        if (!requested) {
            release();
        } else if (!movementOwnsState) {
            if (succession) {
                remaining=successionPause;
                drive=true;
            } else if (remaining>0) {
                remaining--;
                drive=false;
            } else {
                remaining=pulsePause+nextRandom.getAsInt()%10;
                drive=true;
            }
        }
        return drive;
    }
}
