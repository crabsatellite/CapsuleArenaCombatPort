package dev.combatcontent.kernel;

/** Occurrence-preserving play/stop summary between visual samples. No pose replay or clock. */
public final class PlaybackLatch {
    private PlaybackLatch(){}
    public record State(long commandSerial,long lastPlaySerial,boolean playing){
        public State{if(commandSerial<0||lastPlaySerial<0||lastPlaySerial>commandSerial||playing&&(commandSerial==0||lastPlaySerial!=commandSerial)||!playing&&commandSerial>0&&lastPlaySerial==commandSerial)throw new IllegalArgumentException("incoherent playback summary");}
        public State command(boolean play){long next=Math.incrementExact(commandSerial);return new State(next,play?next:lastPlaySerial,play);}
        public static State initial(){return new State(0,0,false);}
    }
    public static final class Cursor {
        private State consumed;
        public State consumed(){return consumed;}
        public void consume(State next,RibbonTrail geometry){
            if(consumed==null){if(geometry.pairCount()!=0||geometry.controlCount()!=0||geometry.active())throw new IllegalStateException("fresh visual geometry required for baseline");if(next.playing())geometry.play();consumed=next;return;}
            if(next.commandSerial()<consumed.commandSerial())return;if(next.commandSerial()==consumed.commandSerial()){if(!next.equals(consumed))throw new IllegalStateException("conflicting playback identity");return;}
            if(next.lastPlaySerial()<consumed.lastPlaySerial())throw new IllegalStateException("play watermark regressed");if(next.lastPlaySerial()>consumed.commandSerial())geometry.play();if(!next.playing())geometry.stop();consumed=next;
        }
    }
}
