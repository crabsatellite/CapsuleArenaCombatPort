package dev.capsulearena.movement;

import java.util.Objects;
import java.util.UUID;
import java.util.List;
import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.combat.SourceOwnerAxisMotionCursor;
import dev.capsulearena.combat.SourceUnitAnimationReceipts;

/** Derived E748EC Start/Jump/Landing ownership on the MC 60 Hz adapter. Each
 * source update explicitly separates model advance, Attack observation, and Jump
 * dispatch. Tokens are MC-owned, not invented original numeric handles.
 * GROUND is state 1, reached only from LANDING; its next dispatch ends the epoch. */
public final class SourceJumpActionRuntime {
    public static final int UNKNOWN=0, GROUND=1, START=2, JUMP=3, LANDING=4;
    public record Terminal(long epoch, long handle, String unit, UUID driver,
                           String model, String animation, int status) { }
    /** What 6D5BB0 writes on the jump key's release (0x6288B0(6)) in this update:
     * nothing behind its gates, unknown gates, a lookup miss (the model has no
     * jump_04: handle 0 goes into B0 and no slot changes), or jump_04 (loop 0,
     * rate 1, blend 0.1, command 2, retain) into B0 with its own clock. */
    public record ReleaseWrite(Kind kind, SourceActionTiming.Profile profile, int inclusiveFrames) {
        public enum Kind { BLOCKED, UNKNOWN, MISSING, PLAY }
        public static final ReleaseWrite BLOCKED_WRITE = new ReleaseWrite(Kind.BLOCKED, null, 0);
        public static final ReleaseWrite UNKNOWN_WRITE = new ReleaseWrite(Kind.UNKNOWN, null, 0);
        public static final ReleaseWrite MISSING_WRITE = new ReleaseWrite(Kind.MISSING, null, 0);
        public ReleaseWrite {
            Objects.requireNonNull(kind);
            if ((kind == Kind.PLAY) != (profile != null))
                throw new IllegalArgumentException("only jump_04 carries a clock");
            if (kind == Kind.PLAY && (!"jump_04".equals(profile.action()) || profile.model().isBlank()
                    || profile.animation().isBlank() || inclusiveFrames <= 0
                    || profile.controls().stream().anyMatch(c -> c.type() != 17 && c.type() != 18)))
                throw new IllegalArgumentException("the release one-shot requires its exact jump_04 clock");
        }
        public static ReleaseWrite play(SourceActionTiming.Profile profile, int inclusiveFrames) {
            return new ReleaseWrite(Kind.PLAY, Objects.requireNonNull(profile), inclusiveFrames);
        }
    }
    public record Snapshot(long epoch, long handle, int current, int pending,
                           String unit, UUID driver, String model, String animation,
                           int sourceUpdate, float frame, float rate, boolean terminalObserved,
                           String disposition, int sourceStep, long dispatchHandle,
                           boolean rawStartRetained, int firstTerminalSourceStep) {
        /** BE38F0 queries pending when present, otherwise current. */
        public int effectiveState(){return pending!=0?pending:current;}
        public boolean available(){return effectiveState()!=UNKNOWN;}
    }
    private long epoch,handle;
    private int current,pending,sourceStep,lastExecutedState;
    private String unit="",model="",animation="",disposition="not-admitted";
    private UUID driver;
    private SourceOwnerAxisMotionCursor cursor;
    private boolean terminalObserved;
    private SourceUnitAnimationReceipts<Terminal> unitReceipts;
    private Terminal stagedReplacement;
    private boolean phaseOpen,rawStartRetained;
    // Separate from presentation availability: an unmodeled raw/model writer
    // can destroy membership provenance without stopping this derived clip.
    private boolean startMembershipObserved;
    private String membershipDisposition="not-admitted";
    private long dispatchHandle;
    private int firstTerminalSourceStep=-1;
    private int ordinaryContactStep=-1;
    private SourceActionTiming.Profile landingProfile;
    private int landingFrames;
    private float landingRate;
    // The model's raw action is the landing jump_03 this epoch started.
    private boolean rawLandingRetained;
    // The jump key as the previous source update saw it (Start is admitted held),
    // and the release write this update's dispatch applied, if any.
    private boolean previousJumpHeld;
    private ReleaseWrite.Kind lastReleaseWrite;
    private Snapshot cachedSnapshot;
    private int cachedSnapshotSourceUpdate;
    private int cachedSnapshotFrameBits;
    private int cachedSnapshotRateBits;

    public int effectiveState() {
        return pending != 0 ? pending : current;
    }

    public boolean available() {
        return effectiveState() != UNKNOWN;
    }

    /** Native Start init stores the returned jump_01 handle in B0. A missing
     * action cannot manufacture a clock or a zero-tick terminal receipt. */
    public void admit(String nextUnit, UUID nextDriver, SourceActionTiming.Profile profile,
                      int inclusiveFrames, float initialRate) {
        Objects.requireNonNull(nextUnit);Objects.requireNonNull(nextDriver);
        if(nextUnit.isBlank()||!Float.isFinite(initialRate)||initialRate<=0)
            throw new IllegalArgumentException("exact jump Start owner/rate required");
        if(profile!=null&&(!"jump_01".equals(profile.action())||profile.model().isBlank()
                ||profile.animation().isBlank()||inclusiveFrames<=0
                ||profile.controls().stream().anyMatch(c->c.type()!=17&&c.type()!=18)))
            throw new IllegalArgumentException("jump Start requires its supported exact source controls");
        epoch++;unit=nextUnit;driver=nextDriver;terminalObserved=false;pending=0;
        cachedSnapshot = null;
        previousJumpHeld=true;lastReleaseWrite=null;
        stagedReplacement=null;unitReceipts=null;phaseOpen=false;sourceStep=0;lastExecutedState=UNKNOWN;firstTerminalSourceStep=-1;
        ordinaryContactStep=-1;landingProfile=null;rawLandingRetained=false;
        startMembershipObserved=profile!=null;membershipDisposition=profile==null?"lookup-miss":"exact-START-epoch";
        if(profile==null){
            current=UNKNOWN;handle=dispatchHandle=0;model=animation="";cursor=null;rawStartRetained=false;
            disposition="lookup-miss-raw-slot-terminal-owner-unresolved";return;
        }
        model=profile.model();animation=profile.animation();handle=dispatchHandle=epoch;
        cursor=new SourceOwnerAxisMotionCursor(profile,inclusiveFrames,initialRate);
        // Explicit MC Start-epoch transport boundary, not an observation/reset
        // of an original CUnit's complete persistent receipt/model banks.
        unitReceipts=new SourceUnitAnimationReceipts<>(List.of(),List.of(),t->t);
        // BE3920 queues Start. Its first dispatcher invocation admits frame0
        // after that source update's model and Attack phases, not a whole MC tick later.
        current=UNKNOWN;pending=START;rawStartRetained=false;disposition="source-jump-Start-queued";
    }

    /** Direct air state entry from BoostDash (0x6D53F0 -> 0x6D68A0), skipping Start/jump_01. */
    public void admitAirState(String nextUnit, UUID nextDriver) {
        Objects.requireNonNull(nextUnit);
        Objects.requireNonNull(nextDriver);
        if (nextUnit.isBlank()) throw new IllegalArgumentException("exact jump Air unit required");
        epoch++;
        unit = nextUnit;
        driver = nextDriver;
        terminalObserved = false;
        pending = 0;
        cachedSnapshot = null;
        previousJumpHeld = true;
        lastReleaseWrite = null;
        stagedReplacement = null;
        unitReceipts = new SourceUnitAnimationReceipts<>(List.of(), List.of(), t -> t);
        phaseOpen = false;
        sourceStep = 0;
        lastExecutedState = UNKNOWN;
        firstTerminalSourceStep = -1;
        ordinaryContactStep = -1;
        landingProfile = null;
        rawLandingRetained = false;
        startMembershipObserved = false;
        membershipDisposition = "direct-air-state-entry";
        current = JUMP;
        handle = dispatchHandle = 0;
        model = animation = "";
        cursor = null;
        rawStartRetained = false;
        disposition = "source-jump-air-state-admitted";
    }

    /** 6899B0 model/receipt assembly, BEFORE this update's Attack query. */
    public void beginSourceUpdate(){
        if(!available())return;
        if(phaseOpen)throw new IllegalStateException("Jump source model phase already open");
        cachedSnapshot = null;
        phaseOpen=true;sourceStep++;lastExecutedState=UNKNOWN;
        Terminal naturalReceipt=null;
        if(current!=UNKNOWN&&(rawStartRetained||current==LANDING&&rawLandingRetained)){
            var advanced=cursor.advanceSourceUpdateReceipt();
            if(advanced.finished())naturalReceipt=terminal();
        }
        unitReceipts.begin(naturalReceipt==null?List.of():List.of(naturalReceipt));
        stagedReplacement=null;
    }

    /** BE38A0 dispatch followed by the derived Jump callback, AFTER Attack.
     * Natural receipts and last update's replacements can queue pending Jump;
     * a replacement generated by Attack THIS update cannot be consumed here. */
    public Terminal finishAfterAttack(boolean jumpHeld,boolean jumpLoopAllowed){
        return finishAfterAttack(jumpHeld,jumpLoopAllowed,ReleaseWrite.BLOCKED_WRITE);
    }

    /** As {@link #finishAfterAttack(boolean, boolean)}, with what 6D5BB0 would write
     * should the jump key be released in this update. */
    public Terminal finishAfterAttack(boolean jumpHeld,boolean jumpLoopAllowed,ReleaseWrite releaseWrite){
        if(!available())return null;
        if(!phaseOpen)throw new IllegalStateException("Jump dispatch lacks this source model phase");
        Objects.requireNonNull(releaseWrite);
        boolean released=previousJumpHeld&&!jumpHeld;
        previousJumpHeld=jumpHeld;lastReleaseWrite=null;
        boolean grounded=false,releaseUnknown=false;
        try{
            if(pending==LANDING)enterLanding();
            else if(pending!=0){current=pending;pending=0;if(current==START)rawStartRetained=true;}
            lastExecutedState=current;
            grounded=current==GROUND;
            if(current==LANDING){
                // 6D58A0: the first status-1 receipt of this update, whatever its handle.
                if(unitReceipts.current().stream().anyMatch(r->r.status()==1)){
                    pending=GROUND;disposition="source-jump-landing-receipt";
                }
            }else if(current==START){
                for(var receipt:unitReceipts.current())if(observeTerminal(receipt))return receipt;
            }else if(current==JUMP){
                // 6D6490 calls 6D5BB0 BEFORE clearing B0. Consequently the
                // first Jump update still retains jump_01. Idle B39 defaults1;
                // RangeInit Jump writes0, so firing must not request jump_02.
                if(dispatchHandle==0&&jumpLoopAllowed)rawStartRetained=false;
                // 6D5BB0 then writes on the key's release; 6D6490 clears B0 after it.
                if(released&&!applyReleaseWrite(releaseWrite)){releaseUnknown=true;return null;}
                if(dispatchHandle!=0&&(jumpHeld||unitReceipts.current().stream().anyMatch(this::matches)))
                    dispatchHandle=0;
            }
            return null;
        }finally{
            cachedSnapshot = null;
            unitReceipts.afterControllers(stagedReplacement==null?List.of():List.of(stagedReplacement));
            stagedReplacement=null;phaseOpen=false;
            // State 1 (6D6470/6D5900) is not modelled past its entry; the epoch ends.
            if(grounded)invalidate("source-jump-landing-complete");
            if(releaseUnknown)invalidate("unresolved-jump_04-writer");
        }
    }

    /** Returns false when the write leaves this epoch unknown (the caller invalidates it). */
    private boolean applyReleaseWrite(ReleaseWrite write){
        lastReleaseWrite=write.kind();
        switch(write.kind()){
            case BLOCKED -> {return true;}
            case UNKNOWN -> {return false;}
            case MISSING -> {dispatchHandle=0;disposition="source-jump-release-lookup-miss";return true;}
            default -> {
                // BF27B0 reports a replaced one-shot's old handle to the next update; a loop nothing.
                if(rawStartRetained&&stagedReplacement==null){cursor.cancel();stagedReplacement=terminal();}
                epoch++;handle=dispatchHandle=epoch;
                model=write.profile().model();animation=write.profile().animation();
                cursor=new SourceOwnerAxisMotionCursor(write.profile(),write.inclusiveFrames(),1f);
                rawStartRetained=true;disposition="source-jump-release-one-shot";
                return true;
            }
        }
    }

    /** The release write this update's dispatch applied, or null when the key was not released. */
    public ReleaseWrite.Kind lastReleaseWrite(){return lastReleaseWrite;}

    /** 6D44B0 requests state 4 from the airborne state's update (current JUMP,
     * nothing pending). A later request in the same update replaces it (BE3920);
     * the next dispatch runs its init and update. The Start terminal is history. */
    public void queueLanding(SourceActionTiming.Profile profile,int inclusiveFrames,float rate){
        if(!available()||current!=JUMP||pending!=0)
            throw new IllegalStateException("landing is requested only by the airborne state's update");
        cachedSnapshot = null;
        Objects.requireNonNull(profile);
        if(!"jump_03".equals(profile.action())||profile.model().isBlank()||profile.animation().isBlank()
                ||inclusiveFrames<=0||!Float.isFinite(rate)||rate<=0
                ||profile.controls().stream().anyMatch(c->c.type()!=17&&c.type()!=18))
            throw new IllegalArgumentException("landing requires its exact jump_03 clock");
        landingProfile=profile;landingFrames=inclusiveFrames;landingRate=rate;
        pending=LANDING;terminalObserved=false;firstTerminalSourceStep=-1;
        disposition="source-jump-landing-queued";
    }

    /** 6D6CD0/6D6AC0: jump_03 replaces the raw action (BF27B0). The jump_02 loop
     * reports nothing. A retained jump_01 has ended (Jump follows its terminal), so
     * BEFE50 has put its status-1 receipt in this update's list, which the landing's
     * first update reads at once; BF27B0 also reports the old one-shot to the next
     * update. A new epoch carries the new handle. */
    private void enterLanding(){
        if(rawStartRetained&&stagedReplacement==null){cursor.cancel();stagedReplacement=terminal();}
        rawStartRetained=false;
        epoch++;handle=dispatchHandle=epoch;
        model=landingProfile.model();animation=landingProfile.animation();
        cursor=new SourceOwnerAxisMotionCursor(landingProfile,landingFrames,landingRate);
        current=LANDING;pending=0;rawLandingRetained=true;landingProfile=null;
        disposition="source-jump-landing";
    }

    /** Convenience for a caller with an explicit complete source update. */
    public Terminal advanceSourceUpdate(){
        beginSourceUpdate();return finishAfterAttack(false,true);
    }

    /** BF27B0 appends OLD handle/status1 to model+310 during Attack. */
    public void replaceRawAction(String nextAnimation, boolean retainSame){
        // A writer between the landing request and its init leaves a one-shot
        // under jump_03, whose report ends the landing; that order is not modelled.
        if(pending==LANDING&&nextAnimation!=null){invalidate("raw-writer-before-landing-init");return;}
        if(!available()||!rawStartRetained&&!rawLandingRetained||stagedReplacement!=null||nextAnimation==null
                ||retainSame&&animation.equals(nextAnimation))return;
        if(!phaseOpen)throw new IllegalStateException("raw replacement must identify its current Attack source phase");
        cachedSnapshot = null;
        cursor.cancel();
        rawStartRetained=rawLandingRetained=false;stagedReplacement=terminal();
        disposition="source-jump-old-handle-replacement-staged";
    }
    public boolean sourceUpdateOpen(){return phaseOpen;}
    /** Derived presentation candidate only. It excludes neither the later
     * general-contact writer nor unobserved authoritative client events. */
    public SourceGaugeRuntime.Truth derivedJump48Candidate(){
        if(landed())return SourceGaugeRuntime.Truth.NO;
        if(!startMembershipObserved||!available())return SourceGaugeRuntime.Truth.UNKNOWN;
        if(current==START&&pending==JUMP&&terminalObserved)return SourceGaugeRuntime.Truth.YES;
        if(pending==START||current==START&&pending==0)return SourceGaugeRuntime.Truth.NO;
        return SourceGaugeRuntime.Truth.UNKNOWN;
    }
    /**6D0670 ->6D4730 may overwrite pending48 AFTER Jump. No post-Jump
     * contact receipt is currently owned here; a candidate YES is not rawYES.
     * Exact START can still prove NO while its event provenance is retained. */
    public SourceGaugeRuntime.Truth jump48MembershipBeforeMove(){
        var candidate=derivedJump48Candidate();
        if(landed())return candidate;
        if(!startMembershipObserved)return SourceGaugeRuntime.Truth.UNKNOWN;
        // The MC ordinary-jump adapter executes its real collision pass after
        // each Jump update. A previous outer-tick onGround value is not this
        // receipt. Pending-first48 survives model changes, not ground contact.
        int precedingStep=sourceStep-(phaseOpen?1:0);
        if(ordinaryContactStep==precedingStep&&(pending==JUMP||pending==0&&current==JUMP))
            return SourceGaugeRuntime.Truth.YES;
        return candidate==SourceGaugeRuntime.Truth.YES?SourceGaugeRuntime.Truth.UNKNOWN:candidate;
    }
    /** Target-engine counterpart of the post-Jump contact tail. Only a
     * completed ordinary source update can retain descriptor ownership; a
     * landing leaves this adapter and lets the existing landing lifecycle run. */
    public void finishOrdinaryContact(long expectedEpoch,int expectedStep,boolean landed){
        if(expectedEpoch!=epoch||expectedStep!=sourceStep||ordinaryContactStep>=sourceStep
                ||phaseOpen||sourceStep==0||!available())
            throw new IllegalStateException("ordinary contact must follow its completed Jump update");
        if(landed){invalidate("minecraft-ordinary-jump-ground-contact");return;}
        ordinaryContactStep=sourceStep;
    }
    public String jump48MembershipDisposition(){return membershipDisposition;}
    /** Do not infer a terminal or cancel playback from a writer whose raw
     * slot/retained-model outcome is not owned by this adapter. */
    public void loseStartMembershipProvenance(String reason){
        startMembershipObserved=false;membershipDisposition=Objects.requireNonNull(reason);
    }
    /** A boost ANI does not write a Jump descriptor (6DACD0/6DB1C0).
     * Model the old-handle receipt if START is still retained; once in JUMP,
     * changing the model cannot erase independently owned descriptor48. */
    public void replaceOrdinaryBoostAction(String animation){
        if(phaseOpen)replaceRawAction(animation,true);
        else if(landed())invalidate("boost-writer-outside-source-phase");
        else if(current==START||pending==START)loseStartMembershipProvenance("boost-writer-outside-source-phase");
    }
    public void loseStartAnimationProvenance(String reason){
        // During the landing a WAIT/RUN write is outside 6D5900/6DE800's own
        // blockers; an unresolved write leaves the landing receipt unknown. Once
        // state 1 is requested the next dispatch ends the epoch regardless.
        if(effectiveState()==LANDING){invalidate(reason);return;}
        if(landed())return;
        if(pending==START||pending==0&&current==START)loseStartMembershipProvenance(reason);
        // WAIT/RUN/boost model writes do not change a Jump descriptor that
        // has already entered48. Ground/external control still invalidates it.
    }
    /** This update's actual dispatcher body. A Start terminal may queue Jump
     * before leaving Start; effectiveState() cannot identify its gauge calls. */
    /** The state this update's dispatcher executed (UNKNOWN before the first). */
    public int lastExecutedState(){return lastExecutedState;}
    public Integer lastExecutedMember(){return switch(lastExecutedState){case GROUND->0x20;case START->0x34;case JUMP->0x48;case LANDING->0x5C;default->null;};}
    /** The effective state is the landing or the state 1 it requested. */
    public boolean landed(){int state=effectiveState();return state==LANDING||state==GROUND;}
    public SourceGaugeRuntime.Truth continuousGaugeCall(){
        return SourceJumpGaugeRuntime.continuousCall(lastExecutedMember(),null);
    }

    private Terminal terminal(){return new Terminal(epoch,handle,unit,driver,model,animation,1);}
    private boolean matches(Terminal receipt){
        return receipt!=null&&receipt.status()==1&&receipt.epoch()==epoch&&receipt.handle()==dispatchHandle
                &&unit.equals(receipt.unit())&&Objects.equals(driver,receipt.driver())
                &&model.equals(receipt.model())&&animation.equals(receipt.animation());
    }

    /** 6D5850: matching B0 AND terminal/status byte1. Epoch/form/driver are MC
     * transport ownership checks, not additional predicates invented for original. */
    public boolean observeTerminal(Terminal receipt){
        if(!phaseOpen||current!=START||pending!=0||dispatchHandle==0||!matches(receipt))return false;
        cachedSnapshot = null;
        terminalObserved=true;firstTerminalSourceStep=sourceStep;pending=JUMP;disposition="source-jump-matching-Start-terminal";return true;
    }

    public boolean boundTo(String expectedUnit,UUID expectedDriver){
        return available()&&unit.equals(expectedUnit)&&Objects.equals(driver,expectedDriver);
    }
    public void invalidate(String reason){
        cachedSnapshot = null;
        current=pending=lastExecutedState=0;handle=dispatchHandle=0;cursor=null;terminalObserved=false;rawStartRetained=false;firstTerminalSourceStep=-1;
        landingProfile=null;rawLandingRetained=false;lastReleaseWrite=null;
        stagedReplacement=null;unitReceipts=null;phaseOpen=false;
        startMembershipObserved=false;membershipDisposition=reason;
        ordinaryContactStep=-1;
        disposition=Objects.requireNonNull(reason);
    }
    public Snapshot snapshot(){
        int update = cursor == null ? 0 : cursor.sourceUpdate();
        float frame = cursor == null ? 0f : cursor.frame();
        float rate = cursor == null ? 0f : cursor.rate();
        int frameBits = Float.floatToRawIntBits(frame);
        int rateBits = Float.floatToRawIntBits(rate);
        Snapshot s = cachedSnapshot;
        if (s != null && cachedSnapshotSourceUpdate == update
                && cachedSnapshotFrameBits == frameBits && cachedSnapshotRateBits == rateBits) {
            return s;
        }
        s = new Snapshot(epoch, handle, current, pending, unit, driver, model, animation,
                update, frame, rate, terminalObserved, disposition, sourceStep, dispatchHandle,
                rawStartRetained, firstTerminalSourceStep);
        cachedSnapshot = s;
        cachedSnapshotSourceUpdate = update;
        cachedSnapshotFrameBits = frameBits;
        cachedSnapshotRateBits = rateBits;
        return s;
    }
}
