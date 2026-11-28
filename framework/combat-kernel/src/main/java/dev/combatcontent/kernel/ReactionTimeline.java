package dev.combatcontent.kernel;

import java.util.*;

/** One reaction's animation/lifecycle owner, with a separately shareable status
 * clock. The host orders model, status, dispatcher and movement opportunities.
 * No native opcode, model identity, duration or timebase is implicit here. */
public final class ReactionTimeline {
    public enum Stage { HURT,FALLING,HELD,GETUP,TAIL,DETACHED,DONE }
    public enum Request { NONE,COMPLETE,RESUME }
    public record Event<P>(P payload,boolean pause){public Event{Objects.requireNonNull(payload);}}
    public record Definition<P>(SampledActionClock.Definition<Event<P>> action,int holdSteps,int tailSteps,float resumeRate){
        public Definition{Objects.requireNonNull(action);if(holdSteps<1||holdSteps>1_000_000||tailSteps<0||tailSteps>1_000_000||!Float.isFinite(resumeRate)||resumeRate<=0)throw new IllegalArgumentException("explicit bounded reaction policy required");}
    }
    public record Sample(Stage stage,int updates,float frame,float rate,int holdUpdates,int resumeUpdate,int tailUpdates,int statusCounter){
        public boolean movementLocked(){return ownsMovement(stage);}
    }
    public record ModelReceipt<P>(Clock<P> owner,int update,float previousFrame,float frame,float terminal,float rate,boolean finished,List<Event<P>> events){
        public ModelReceipt{events=List.copyOf(events);}
    }
    public record StatusState(int counter,int tail,boolean normalRequested){
        public StatusState{if(counter<0||tail< -1)throw new IllegalArgumentException("invalid reaction status snapshot");}
    }
    public record State(boolean knockdown,Stage stage,int updates,int held,int resume,Request pending,boolean finished,SampledActionClock.State action,StatusState status){
        public State{Objects.requireNonNull(stage);Objects.requireNonNull(pending);Objects.requireNonNull(action);Objects.requireNonNull(status);if(updates<0||held<0||resume< -1||resume>updates||action.step()>updates)throw new IllegalArgumentException("invalid reaction clock snapshot");}
    }
    public static boolean ownsMovement(Stage stage){return stage==Stage.HURT||stage==Stage.FALLING||stage==Stage.HELD||stage==Stage.GETUP;}
    /** Status ownership survives replacement/retirement of an animation. */
    public static final class StatusClock {
        private final int duration;
        private int counter,tail=-1;
        private boolean normalRequested;
        public StatusClock(int tailSteps){if(tailSteps<0||tailSteps>1_000_000)throw new IllegalArgumentException("bounded status duration required");duration=tailSteps;}
        public StatusClock(int tailSteps,StatusState state){this(tailSteps);Objects.requireNonNull(state);if(state.tail()>duration)throw new IllegalArgumentException("status tail outside definition");counter=state.counter();tail=state.tail();normalRequested=state.normalRequested();}
        public StatusState state(){return new StatusState(counter,tail,normalRequested);}
        public int tailDuration(){return duration;}
        public int counter(){return counter;}
        public int tailUpdates(){return tail;}
        public boolean normalRequested(){return normalRequested;}
        public void beginTail(){tail=duration;}
        public void clearTail(){tail=-1;}
        public void knockdownInit(){counter=0;tail=-1;}
        public void reset(){counter=0;acceptNormal();}
        public void acceptNormal(){tail=-1;normalRequested=false;}
        public void beforeMove(boolean statusActive){if(statusActive&&tail!=-1&&!normalRequested&&--tail<=0)normalRequested=true;}
        public void afterMove(boolean statusActive){if(!statusActive)return;if(!normalRequested)counter++;else tail=-1;}
    }
    public static final class Clock<P> {
        private final Definition<P> definition;
        private final SampledActionClock<Event<P>> action;
        private final boolean knockdown;
        private final StatusClock status;
        private Stage stage;
        private int updates,held,resume=-1;
        private Request pending=Request.NONE;
        private boolean knockdownFinished;
        public Clock(Definition<P> definition,boolean knockdown){this(definition,knockdown,new StatusClock(definition.tailSteps()));}
        public Clock(Definition<P> definition,boolean knockdown,StatusClock status){
            this.definition=Objects.requireNonNull(definition);this.knockdown=knockdown;this.status=Objects.requireNonNull(status);
            if(status.tailDuration()!=definition.tailSteps())throw new IllegalArgumentException("reaction/status duration differs");
            action=new SampledActionClock<>(definition.action(),1);if(knockdown)status.knockdownInit();stage=knockdown?Stage.FALLING:Stage.HURT;
        }
        public Clock(Definition<P> definition,State state){
            this(definition,state,new StatusClock(definition.tailSteps(),state.status()));
        }
        public Clock(Definition<P> definition,State state,StatusClock sharedStatus){
            this.definition=Objects.requireNonNull(definition);Objects.requireNonNull(state);if(state.held()>definition.holdSteps())throw new IllegalArgumentException("reaction hold outside definition");
            status=Objects.requireNonNull(sharedStatus);if(status.tailDuration()!=definition.tailSteps()||!status.state().equals(state.status()))throw new IllegalArgumentException("shared status projection differs");
            action=new SampledActionClock<>(definition.action(),state.action());knockdown=state.knockdown();stage=state.stage();updates=state.updates();held=state.held();resume=state.resume();pending=state.pending();knockdownFinished=state.finished();
        }
        public State state(){return new State(knockdown,stage,updates,held,resume,pending,knockdownFinished,action.snapshot(),status.state());}
        public Definition<P> definition(){return definition;}
        public StatusClock statusClock(){return status;}
        public boolean knockdown(){return knockdown;}
        public Sample sample(){var state=action.snapshot();return new Sample(stage,updates,state.frame(),state.rate(),held,resume,status.tailUpdates(),status.counter());}
        public Sample acceptNormalStatus(){status.acceptNormal();if(!ownsMovement(stage))stage=Stage.DONE;return sample();}
        public Sample exitMovementOwner(){
            if(!ownsMovement(stage))return sample();
            if(stage==Stage.GETUP){status.beginTail();knockdownFinished=false;stage=Stage.TAIL;}else{held=0;stage=Stage.DETACHED;}
            action.suspend();return sample();
        }
        public ModelReceipt<P> advanceModelPhase(){
            if(stage==Stage.DONE)return null;updates++;if(!ownsMovement(stage))return null;
            var step=action.advance();return new ModelReceipt<>(this,updates,step.previousFrame(),step.frame(),definition.action().terminalFrame(),step.rate(),step.terminal(),step.applied().stream().map(SampledActionClock.Instruction::payload).toList());
        }
        /** A different installed owner cannot consume a prior model receipt.
         * Suppression is host admission context, not a native command number. */
        public Request advanceMovePhase(ModelReceipt<P> receipt,boolean recoveryInput,boolean suppressHurtCompletion){
            if(!ownsMovement(stage))return Request.NONE;boolean matching=receipt!=null&&receipt.owner()==this;boolean finished=matching&&receipt.finished();
            if(stage==Stage.HURT)return finished&&!suppressHurtCompletion?Request.COMPLETE:Request.NONE;
            if(stage==Stage.GETUP)return knockdownFinished||finished?Request.COMPLETE:Request.NONE;
            if(matching&&receipt.events().stream().anyMatch(Event::pause)){stage=Stage.HELD;action.suspend();}
            if(finished)knockdownFinished=true;
            if(stage==Stage.HELD&&(++held>=definition.holdSteps()||recoveryInput)){held=0;return Request.RESUME;}
            return finished?Request.RESUME:Request.NONE;
        }
        public void enterGetup(){held=0;status.clearTail();stage=Stage.GETUP;action.writeRate(definition.resumeRate());resume=updates;}
        public void completeMovementOwner(){exitMovementOwner();if(!knockdown)stage=Stage.DONE;}
        public void finishStatusPhase(){if(status.normalRequested()&&!ownsMovement(stage))stage=Stage.DONE;}
        /** Same queued dispatcher/movement owner as the standalone driver;
         * hosts with independent status owners place status phases around it. */
        public void advanceMoveDriver(ModelReceipt<P> receipt,boolean recoveryInput){
            var selected=pending;pending=Request.NONE;if(selected==Request.RESUME)enterGetup();else if(selected==Request.COMPLETE)completeMovementOwner();pending=advanceMovePhase(receipt,recoveryInput,false);
        }
        /** Replay/standalone caller. World integrations may supply these same
         * opportunities independently without creating another state owner. */
        public Sample advance(boolean recoveryInput,boolean statusActive){
            if(stage==Stage.DONE)return sample();var receipt=advanceModelPhase();status.beforeMove(statusActive);advanceMoveDriver(receipt,recoveryInput);status.afterMove(statusActive);finishStatusPhase();return sample();
        }
    }
    /** Advance only a private copy; no caller event callback or owner mutation.
     * A queued resume first takes effect after its next model opportunity. */
    public static <P> float projectFrame(Definition<P> definition,State state,double steps,boolean statusActive){
        if(!Double.isFinite(steps)||steps<0||steps>1_000_000)throw new IllegalArgumentException("bounded projection required");
        var copy=new Clock<>(definition,state);int whole=(int)Math.floor(steps);for(int i=0;i<whole&&copy.sample().stage()!=Stage.DONE;i++)copy.advance(false,statusActive);
        float frame=copy.sample().frame();double fraction=steps-whole;if(fraction>0){var next=copy.advance(false,statusActive);frame=(float)(frame+(next.frame()-frame)*fraction);}return frame;
    }
    private ReactionTimeline(){}
}
