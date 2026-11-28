package dev.capsulearena.client.animation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntToDoubleFunction;

/** Literal BF2980/BF27B0 raw-slot admission and BEFE50 frame boundary. No node,
 * scene or original CModel lifetime is instantiated here. The complete native
 * POD bodies and independent checker are bound by <research>model-slot-play.json. */
public final class SourceModelSlotPlayback {
    private SourceModelSlotPlayback() { }
    public record Slot(int animation, float frame, float rate, int loop,
                       float blendElapsed, float blendSeconds, int handle, int status, String action) {
        /** Old supplied-POD callers did not observe the raw string. Null is
         * unknown, NOT an invented empty string or wrapper cache action. */
        public Slot(int animation, float frame, float rate, int loop,
                    float blendElapsed, float blendSeconds, int handle, int status) {
            this(animation, frame, rate, loop, blendElapsed, blendSeconds, handle, status, null);
        }
    }
    public record Model(boolean split, int nextHandle, Slot single, Slot primary, Slot secondary) { }
    public record Result(Model model, int returnedHandle, List<Integer> endedHandles) { }
    private record Changed(Slot slot, boolean changed) { }
    /** +304 normal receipt. Raw +38 status is deliberately not included as
     * terminal: BEFE50 computes a separate terminal byte on every update. */
    public record Receipt(int handle, String action, boolean terminal,
                          float previousFrame, float frame, float terminalFrame) {
        public Receipt { Objects.requireNonNull(action); }
    }
    /** +304 and +310 are distinct native queues. A BF27B0 replacement end is
     * not a normal advance receipt and cannot retire a wrapper overlay. */
    public record Lists(List<Receipt> normal, List<Integer> replacementEnded) {
        public Lists { normal=List.copyOf(normal); replacementEnded=List.copyOf(replacementEnded); }
        public Lists appendReplacement(List<Integer> added) {
            if(added.isEmpty())return this;
            var all=new ArrayList<>(replacementEnded);all.addAll(added);return new Lists(normal,all);
        }
    }
    public record Advance(Model model, Lists lists) { }
    private record SlotAdvance(Slot slot, Receipt receipt) { }

    /** control1 retains a same-index slot, regardless of a loop-byte change. */
    public static boolean restartRequired(boolean explicitActionStart, boolean sameClip) {
        return explicitActionStart || !sameClip;
    }

    public static Result play(Model m, int animation, int loop, float rate, float blend,
                              boolean retainSame, int part) {
        return play(m,animation,null,loop,rate,blend,retainSame,part);
    }

    /** The named boundary corresponds to BF2980's original string argument.
     * Retained control keeps the OLD raw string, including unknown strings. */
    public static Result play(Model m, int animation, String action, int loop, float rate, float blend,
                              boolean retainSame, int part) {
        if (animation < 0 || action!=null&&action.isEmpty() || rate < 0 || part < 0 || part > 3) return new Result(m, 0, List.of());
        var ended = new ArrayList<Integer>();
        if (!m.split()) {
            var a = change(m.single(), animation, action, loop, rate, blend, retainSame, m.nextHandle()+1, 0, ended);
            int next = m.nextHandle() + (a.changed() ? 1 : 0);
            return new Result(new Model(false,next,a.slot(),m.primary(),m.secondary()),
                    a.changed()?next:a.slot().handle(),List.copyOf(ended));
        }
        Slot primary=m.primary(),secondary=m.secondary();int next=m.nextHandle();
        if (part==0 && animation==secondary.animation() && animation!=primary.animation()) {
            var a=change(primary,animation,action,loop,rate,blend,retainSame,secondary.handle(),secondary.frame(),ended);
            // This unusual native branch returns0 even though primary changes.
            // Do not infer "no change" from the wrapper's returned handle.
            if(a.changed())return new Result(new Model(true,next,m.single(),a.slot(),secondary),0,List.copyOf(ended));
            secondary=withRate(secondary,rate);
            return new Result(new Model(true,next,m.single(),a.slot(),secondary),secondary.handle(),List.copyOf(ended));
        }
        boolean changed=false;
        if(part==0||part==1||part==3){
            var a=change(primary,animation,action,loop,rate,blend,retainSame,next+1,0,ended);primary=a.slot();changed=a.changed();
        }
        if(part==0||part==2){
            var b=change(secondary,animation,action,loop,rate,blend,retainSame,next+1,0,ended);secondary=b.slot();changed|=b.changed();
        }
        if(changed)next++;
        int result=changed?next:(part==1||part==3?primary.handle():secondary.handle());
        return new Result(new Model(true,next,m.single(),primary,secondary),result,List.copyOf(ended));
    }
    private static Changed change(Slot before,int animation,String action,int loop,float rate,float blend,boolean retainSame,
                                  int handle,float frame,List<Integer> ended){
        if(before.animation()==animation&&retainSame){
            return new Changed(new Slot(animation,before.frame(),rate,loop&255,before.blendElapsed(),
                    before.blendSeconds(),before.handle(),before.status(),before.action()),false);
        }
        if(before.animation()!=-1&&(before.loop()&255)==0&&before.status()!=3)ended.add(before.handle());
        return new Changed(new Slot(animation,frame,rate,loop&255,0,before.animation()==-1?0:blend,handle,before.status(),action),true);
    }

    /** BF28F0 -> BF1F60 -> BEFE50. The caller supplies the last frame of the
     * ANI at EACH raw index, never one terminal/Profile for the whole model.
     * No selected active slot means BF1F60 is not called: both queues survive. */
    public static Advance advance(Model before, Lists prior, float seconds, IntToDoubleFunction lastFrame) {
        Objects.requireNonNull(before);Objects.requireNonNull(prior);Objects.requireNonNull(lastFrame);
        if(!Float.isFinite(seconds)||seconds<0)throw new IllegalArgumentException("finite nonnegative source delta required");
        boolean active=before.split()?before.primary().animation()!=-1||before.secondary().animation()!=-1
                :before.single().animation()!=-1;
        if(!active)return new Advance(before,prior);
        Slot single=before.single(),primary=before.primary(),secondary=before.secondary();
        var receipts=new ArrayList<Receipt>(2);
        if(!before.split()) {
            var step=advanceSlot(single,seconds,lastFrame);single=step.slot();receipts.add(step.receipt());
        } else {
            if(primary.animation()!=-1){var step=advanceSlot(primary,seconds,lastFrame);primary=step.slot();receipts.add(step.receipt());}
            if(secondary.animation()!=-1){
                var step=advanceSlot(secondary,seconds,lastFrame);secondary=step.slot();
                // Suppress ONLY publication. Secondary still advances using its
                // own frame/rate/loop/blend/handle, even for equal indices.
                if(before.primary().animation()!=before.secondary().animation())receipts.add(step.receipt());
            }
        }
        return new Advance(new Model(before.split(),before.nextHandle(),single,primary,secondary),new Lists(receipts,List.of()));
    }
    private static SlotAdvance advanceSlot(Slot before,float seconds,IntToDoubleFunction lastFrame) {
        if(before.action()==null)throw new IllegalStateException("raw action string was not observed/bound");
        double supplied=lastFrame.applyAsDouble(before.animation());float terminal=(float)supplied;
        if(!Double.isFinite(supplied)||terminal!=supplied||terminal<0||!Float.isFinite(before.frame())
                ||!Float.isFinite(before.rate())||!Float.isFinite(before.blendElapsed())||!Float.isFinite(before.blendSeconds()))
            throw new IllegalArgumentException("finite exact slot/ANI domain required; unsupported float payload");
        float next=(float)((double)seconds*30.0*before.rate()+before.frame());
        boolean ended=false;
        if(next>=terminal){if((before.loop()&255)==1)next=0;else{next=terminal;ended=true;}}
        float blend=before.blendElapsed()<before.blendSeconds()?before.blendElapsed()+seconds:before.blendElapsed();
        var slot=new Slot(before.animation(),next,before.rate(),before.loop(),blend,before.blendSeconds(),
                before.handle(),before.status(),before.action());
        return new SlotAdvance(slot,new Receipt(before.handle(),before.action(),ended,before.frame(),next,terminal));
    }
    /** Literal BEAD70: absolute raw-rate write, not play and not a cache write. */
    public static Model writeRate(Model before,float rate,boolean primaryOnly) {
        if(!Float.isFinite(rate))throw new IllegalArgumentException("unsupported nonfinite raw rate");
        return before.split()?new Model(true,before.nextHandle(),before.single(),withRate(before.primary(),rate),
                primaryOnly?before.secondary():withRate(before.secondary(),rate))
                :new Model(false,before.nextHandle(),withRate(before.single(),rate),before.primary(),before.secondary());
    }
    /** BEAD50 reads secondary on a split model, not primary or wrapper cache. */
    public static float liveRate(Model model) { return model.split()?model.secondary().rate():model.single().rate(); }
    private static Slot withRate(Slot slot,float rate) {
        return new Slot(slot.animation(),slot.frame(),rate,slot.loop(),slot.blendElapsed(),slot.blendSeconds(),
                slot.handle(),slot.status(),slot.action());
    }

    /** Source uses the ANI last-frame index, not its numFrames+1 storage count.
     * Every source update discards an overshoot at a loop boundary. */
    public static float normalizeFrame(float frame,int terminal,boolean loop){
        if(frame>=terminal)return loop?0f:terminal;
        return frame;
    }
    public static float advanceFrame(float frame,float seconds,float rate,int terminal,boolean loop){
        return normalizeFrame((float)((double)seconds*30.0*rate+frame),terminal,loop);
    }
}
