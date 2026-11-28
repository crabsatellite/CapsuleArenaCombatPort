package dev.combatcontent.runtime;

import java.util.UUID;

/** One chance per real tracking entry. Returns input directives, never damage or actor state. */
public final class QuickSwingAiControl {
    public record Rules(int chancePercent,float cueDegrees,int cueMs,int timeoutMs){
        public Rules {
            if(chancePercent<0||chancePercent>100||!Float.isFinite(cueDegrees)||cueDegrees<0
                    ||cueMs<0||timeoutMs<cueMs)throw new IllegalArgumentException("quick swing rules");
        }
    }
    public enum Pending { NONE, SWING, OTHER }
    public enum Directive { ORDINARY, HOLD, REQUEST_SWING }
    public record Entry(long generation,long sequence,int target,UUID targetIdentity){}
    private final Rules rules;
    private Entry observed,active;
    private long started;
    private float cue;
    private boolean restore;
    public QuickSwingAiControl(Rules rules){this.rules=rules;}
    /** The caller rolls only when needsRoll is true and applies the returned cue once. */
    public boolean needsRoll(Entry entry){return !entry.equals(observed);}
    public float entry(Entry entry,long now,boolean eligible,boolean selected,boolean positiveSide){
        if(entry.equals(observed))return 0;
        if(active!=null||restore)throw new IllegalStateException("retire the preceding tracking cue before another entry");
        observed=entry;
        if(!eligible||!selected)return 0;
        active=entry;started=now;cue=positiveSide?rules.cueDegrees():-rules.cueDegrees();
        return cue;
    }
    public Directive update(Entry entry,long now,boolean eligible,Pending pending){
        if(active==null)return Directive.ORDINARY;
        long elapsed=now-started;
        if(!active.equals(entry)||!eligible||elapsed<0||elapsed>rules.timeoutMs()){
            cancel();return Directive.ORDINARY;
        }
        if(pending==Pending.SWING)return Directive.HOLD;
        if(pending==Pending.OTHER){cancel();return Directive.ORDINARY;}
        return elapsed<rules.cueMs()?Directive.HOLD:Directive.REQUEST_SWING;
    }
    public void cancel(){if(active!=null){restore=true;active=null;}}
    /** Restore on actual swing entry or abort; repeating cleanup must not rotate twice. */
    public float consumeRestoration(){if(!restore)return 0;restore=false;float result=-cue;cue=0;return result;}
    public boolean active(){return active!=null;}
    public int chancePercent(){return rules.chancePercent();}
}
