package dev.combatcontent.kernel;

import java.util.*;

/** One explicitly stepped, non-wrapping action. No host, renderer, asset reader or gameplay dispatch. */
public final class SampledActionClock<P> {
    public record Timing(float secondsPerStep,double framesPerSecond,int counterPeriod){
        public Timing{
            if(!Float.isFinite(secondsPerStep)||secondsPerStep<=0||!Double.isFinite(framesPerSecond)||framesPerSecond<=0||counterPeriod<2)
                throw new IllegalArgumentException("explicit positive timing/counter policy required");
            double quantum=(double)secondsPerStep*framesPerSecond;
            if(!Double.isFinite(quantum)||quantum<=0)throw new IllegalArgumentException("representable positive frame quantum required");
        }
    }
    public sealed interface Operation permits Rate,ResumeGate,Mark {}
    /** Changes following advances, not the frame advance already completed. */
    public record Rate(float value) implements Operation {
        public Rate{if(!Float.isFinite(value)||value<=0)throw new IllegalArgumentException("positive rate required");}
    }
    /** Arms a step-counted restore of the admission/external rate. Zero cancels
     * the gate without writing a rate; suspension must have a positive duration. */
    public record ResumeGate(int steps,boolean suspend) implements Operation {
        public ResumeGate{if(steps<0||suspend&&steps==0)throw new IllegalArgumentException("invalid resume gate");}
    }
    public record Mark() implements Operation {}
    public record Instruction<P>(int frame,int ordinal,Operation operation,P payload){
        public Instruction{
            if(frame<0||ordinal<0)throw new IllegalArgumentException("nonnegative instruction identity required");
            Objects.requireNonNull(operation);Objects.requireNonNull(payload);
        }
    }
    public record Definition<P>(int terminalFrame,Timing timing,List<Instruction<P>> instructions){
        public Definition{
            if(terminalFrame<0)throw new IllegalArgumentException("nonnegative terminal frame required");
            Objects.requireNonNull(timing);instructions=List.copyOf(instructions);int frame=-1,ordinal=-1;
            for(var i:instructions){
                if(i.frame()<frame||i.frame()==frame&&i.ordinal()<=ordinal)throw new IllegalArgumentException("ordered unique instruction identities required");
                if(i.operation() instanceof ResumeGate g&&g.steps()>=timing.counterPeriod())throw new IllegalArgumentException("gate outside counter domain");
                frame=i.frame();ordinal=i.ordinal();
            }
        }
    }
    public record State(int step,float frame,float rate,float resumeRate,int gateTarget,int gateCounter,int writerRevision){
        public State{
            if(step<0||!Float.isFinite(frame)||frame<0||!Float.isFinite(rate)||rate<0||!Float.isFinite(resumeRate)||resumeRate<=0
                    ||gateTarget<0||gateCounter<0||gateTarget==0&&gateCounter!=0||writerRevision<0)throw new IllegalArgumentException("invalid action state");
        }
    }
    public record Outcome<P>(int step,float previousFrame,float frame,float rate,List<Instruction<P>> applied,boolean terminal){
        public Outcome{applied=List.copyOf(applied);}
    }
    public record Projection(double steps,float frame,float rate){}
    private final Definition<P> definition;
    private int step,nextInstruction,previousEventFrame=-1,gateTarget,gateCounter,writerRevision;
    private float frame,rate,resumeRate;
    private boolean cancelled;
    public SampledActionClock(Definition<P> definition,float initialRate){
        this.definition=Objects.requireNonNull(definition);
        if(!Float.isFinite(initialRate)||initialRate<=0)throw new IllegalArgumentException("positive admission rate required");
        rate=resumeRate=initialRate;
    }
    public SampledActionClock(Definition<P> definition,State state){this(definition,state.resumeRate());restore(state);}
    /** Preserve the exact declared arithmetic grouping and final binary32 storage. */
    public static float advanceFrame(Timing timing,float previous,float rate){
        return (float)((double)timing.secondsPerStep()*timing.framesPerSecond()*rate+previous);
    }
    private void advanceState(List<Instruction<P>> applied){
        if(step==Integer.MAX_VALUE)throw new IllegalStateException("completed step counter exhausted");
        step++;float next=Math.min(definition.terminalFrame(),advanceFrame(definition.timing(),frame,rate));
        if(gateTarget>0&&(gateCounter=(gateCounter+1)%definition.timing().counterPeriod())>=gateTarget){gateTarget=gateCounter=0;rate=resumeRate;}
        int eventFrame=(int)next;
        while(nextInstruction<definition.instructions().size()&&definition.instructions().get(nextInstruction).frame()<=eventFrame){
            var instruction=definition.instructions().get(nextInstruction++);if(instruction.frame()<=previousEventFrame)continue;
            if(instruction.operation() instanceof Rate r)rate=r.value();
            else if(instruction.operation() instanceof ResumeGate g){gateTarget=g.steps();gateCounter=0;if(g.suspend())rate=0;}
            if(applied!=null)applied.add(instruction);
        }
        frame=next;previousEventFrame=eventFrame;
    }
    public Outcome<P> advance(){
        if(cancelled)return new Outcome<>(step,frame,frame,rate,List.of(),terminal());
        float previous=frame;var applied=new ArrayList<Instruction<P>>();advanceState(applied);
        return new Outcome<>(step,previous,frame,rate,applied,terminal());
    }
    public void writeRate(float next){
        if(!Float.isFinite(next)||next<=0)throw new IllegalArgumentException("positive external rate required");
        if(writerRevision==Integer.MAX_VALUE)throw new IllegalStateException("writer revision exhausted");
        rate=resumeRate=next;writerRevision++;
    }
    /** External lifecycle pause, with no invented countdown or resume deadline. */
    public void suspend(){
        if(writerRevision==Integer.MAX_VALUE)throw new IllegalStateException("writer revision exhausted");
        rate=0;writerRevision++;
    }
    public State snapshot(){return new State(step,frame,rate,resumeRate,gateTarget,gateCounter,writerRevision);}
    private void restore(State state){
        if(state.frame()>definition.terminalFrame()||state.gateTarget()>=definition.timing().counterPeriod()||state.gateCounter()>=definition.timing().counterPeriod())throw new IllegalArgumentException("state outside definition domain");
        step=state.step();frame=state.frame();rate=state.rate();resumeRate=state.resumeRate();gateTarget=state.gateTarget();gateCounter=state.gateCounter();writerRevision=state.writerRevision();
        previousEventFrame=step==0?-1:(int)frame;nextInstruction=0;
        while(nextInstruction<definition.instructions().size()&&definition.instructions().get(nextInstruction).frame()<=previousEventFrame)nextInstruction++;
        cancelled=false;
    }
    /** Authoritative replacement never replays crossed instructions. An ahead
     * local state adopts only a newer explicit rate writer, not historical time. */
    public void reconcile(State authoritative){
        Objects.requireNonNull(authoritative);
        if(authoritative.step()>=step)restore(authoritative);
        else if(authoritative.writerRevision()>writerRevision){rate=authoritative.rate();resumeRate=authoritative.resumeRate();writerRevision=authoritative.writerRevision();}
    }
    public void cancel(){cancelled=true;}
    public boolean cancelled(){return cancelled;}
    public boolean terminal(){return frame>=definition.terminalFrame();}
    /** Same transition on a private state copy; no instruction delivery and no owner mutation. */
    public static <P> Projection project(Definition<P> definition,State state,double additionalSteps){
        if(!Double.isFinite(additionalSteps)||additionalSteps<0||additionalSteps>1_000_000)throw new IllegalArgumentException("bounded finite projection interval required");
        var copy=new SampledActionClock<>(definition,state);int whole=(int)Math.floor(additionalSteps);double fraction=additionalSteps-whole;
        for(int i=0;i<whole;i++)copy.advanceState(null);
        float base=copy.frame,baseRate=copy.rate;
        if(fraction>0){copy.advanceState(null);base=(float)(base+(copy.frame-base)*fraction);}
        return new Projection(state.step()+additionalSteps,base,baseRate);
    }
}
