package dev.capsulearena.client.animation;

import java.util.Objects;

/** MC_RENDER_ADAPTER only. One host world frame, consumed by each actually
 * drawn live model. Not native timer+14, a raw-wrapper update or an offscreen
 * scheduler; parked gaps are never reconstructed as elapsed model time. */
public final class SourceModelFrameClock {
    private SourceModelFrameClock(){}
    public enum Status { SCHEDULED_BASELINE, SCHEDULED, SKIPPED_PAUSED, SKIPPED_FROZEN, SKIPPED_LOGICAL, DUPLICATE }
    public record Frame(Object world,long serial,float gameDeltaTicks,boolean paused,boolean frozen) {
        public Frame {
            Objects.requireNonNull(world,"actual world identity required");
            if(serial<=0||!Float.isFinite(gameDeltaTicks)||gameDeltaTicks<0)
                throw new IllegalArgumentException("ordered host serial and finite nonnegative game delta required");
        }
    }
    public record Receipt(Frame frame,long modelUpdateSerial,Status status,boolean entityFrozen,
                          SourceWorldLogicalClock.Frame logicalFrame) {
        public boolean scheduled(){return status==Status.SCHEDULED||status==Status.SCHEDULED_BASELINE;}
        public float deltaTicks(){return status==Status.SCHEDULED
                ?logicalFrame==null?frame.gameDeltaTicks():logicalFrame.logicalSeconds()*20f:0;}
        public float seconds(){return deltaTicks()/20f;}
    }
    /** Retained by the exact form/model entry, never by a renderer instance. */
    public static final class Cursor {
        private Frame lastFrame;
        private Receipt lastReceipt;
        private long updates,duplicateDraws;
        private long logicalScope;
        public Receipt consume(Frame frame){return consume(frame,frame.frozen());}
        /** The host must supply its actual actor freeze predicate; Minecraft
         * allows player-carrying vehicles to tick while the world is frozen. */
        public Receipt consume(Frame frame,boolean entityFrozen){
            return consume(frame,entityFrozen,null,false);
        }
        /** Narrow, explicitly MC game-time adapter: a certified model waits as
         * a WHOLE on a missing/non-admitted receipt. Baseline still preserves its
         * loaded frame zero; logical effect calls use the unmodified receipt. */
        public Receipt consumeLogical(Frame frame,boolean entityFrozen,SourceWorldLogicalClock.Frame logical){
            return consume(frame,entityFrozen,logical,true);
        }
        private Receipt consume(Frame frame,boolean entityFrozen,SourceWorldLogicalClock.Frame logical,boolean requireLogical){
            Objects.requireNonNull(frame);
            if(entityFrozen&&!frame.frozen())throw new IllegalStateException("actor freeze conflicts with captured world schedule");
            if(lastFrame!=null){
                if(frame.world()!=lastFrame.world())throw new IllegalStateException("model clock belongs to another world lifetime");
                if(frame==lastFrame){duplicateDraws++;return new Receipt(frame,updates,Status.DUPLICATE,entityFrozen,logical);}
                if(frame.serial()<=lastFrame.serial())throw new IllegalStateException("nonchronological or conflicting host frame");
            }
            boolean admitted=logical!=null&&logical.hostFrame()==frame.serial()
                    &&logical.status()==SourceWorldLogicalClock.Status.ADMITTED;
            if(requireLogical&&admitted&&logicalScope!=0&&logicalScope!=logical.scope())
                throw new IllegalStateException("logical model clock belongs to another world service");
            Status status=frame.paused()?Status.SKIPPED_PAUSED:entityFrozen?Status.SKIPPED_FROZEN
                    :requireLogical&&!admitted?Status.SKIPPED_LOGICAL
                    :updates==0?Status.SCHEDULED_BASELINE:Status.SCHEDULED;
            if(status==Status.SCHEDULED||status==Status.SCHEDULED_BASELINE)updates++;
            if(requireLogical&&admitted)logicalScope=logical.scope();
            var receipt=new Receipt(frame,updates,status,entityFrozen,requireLogical?logical:null);lastFrame=frame;lastReceipt=receipt;return receipt;
        }
        public Receipt lastReceipt(){return lastReceipt;}
        public long duplicateDraws(){return duplicateDraws;}
    }
}
