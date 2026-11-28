package dev.capsulearena.battle;

/** A9B500 release-edge modal action D, then 67CD90 lowest 1..4 key priority.
 * Slot5 is a separate item path. Native movement predicates/animation remain
 * independent from this input kernel and the explicit quiescent MC adapter. */
public final class SourceTagInputState {
    private boolean down, modal;
    private int slots;
    public void toggleKey(boolean pressed, boolean release, boolean eligible) {
        if(pressed) down=true;
        if(release) {
            if(down && eligible) modal=!modal;
            down=false;
        }
        if(!eligible) { modal=false; slots=0; }
    }
    public boolean slot(int slot) {
        if(!modal || slot<0 || slot>4)return false;
        slots|=1<<slot;return true;
    }
    public int consumeSelection() {
        if(slots==0)return -1;
        int slot=Integer.numberOfTrailingZeros(slots);slots=0;modal=false;return slot;
    }
    public boolean modal(){return modal;}
    public void clear(){down=modal=false;slots=0;}
}
