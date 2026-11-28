package dev.capsulearena.combat;

/** Deterministic latch consumer for one authenticated SCP sword-light timeline. */
public final class SourceSwordLightPlayback {
    private SourceSwordLightTimeline timeline = SourceSwordLightTimeline.NONE;
    private boolean playing;
    private long commandSerial,lastPlaySerial;
    private int lastAction=-1,lastPostTick=-1;

    /** Exact control occurrence summary. Between two client geometry samples,
     * any Play clears all vertices, Stop preserves them and clears controls.
     * This summary never carries/reconstructs a pose or historical sample. */
    public record Snapshot(long commandSerial,long lastPlaySerial,boolean playing) {
        public Snapshot {
            if(commandSerial<0||lastPlaySerial<0||lastPlaySerial>commandSerial
                    ||playing&&(commandSerial==0||lastPlaySerial!=commandSerial)
                    ||!playing&&commandSerial>0&&lastPlaySerial==commandSerial)
                throw new IllegalArgumentException("incoherent sword-light controls");
        }
        public Snapshot command(boolean play){
            long next=Math.incrementExact(commandSerial);
            return new Snapshot(next,play?next:lastPlaySerial,play);
        }
        public String encode(){return commandSerial+","+lastPlaySerial+","+(playing?"1":"0");}
        public static Snapshot decode(String encoded){
            if(encoded==null)throw new IllegalArgumentException("missing sword-light controls");
            String[] fields=encoded.split(",",-1);
            if(fields.length!=3||!fields[2].equals("0")&&!fields[2].equals("1"))
                throw new IllegalArgumentException("invalid sword-light control encoding");
            return new Snapshot(Long.parseLong(fields[0]),Long.parseLong(fields[1]),fields[2].equals("1"));
        }
    }
    public Snapshot snapshot(){return new Snapshot(commandSerial,lastPlaySerial,playing);}

    /** Ordinary selected-slot Init / literal Lua Play share the quality gate. */
    public void play(int sourceEffectQuality){if(sourceEffectQuality>=3)apply(true);}
    /** Ordinary melee Release / literal Lua Stop is unconditional. */
    public void stop(){apply(false);}
    private void apply(boolean value){
        if(commandSerial==Long.MAX_VALUE)throw new IllegalStateException("sword-light control identity exhausted");
        commandSerial++;playing=value;if(value)lastPlaySerial=commandSerial;
    }

    public void reset() {
        timeline = SourceSwordLightTimeline.NONE;
        playing = false;
        commandSerial=lastPlaySerial=0;lastAction=lastPostTick=-1;
    }

    public void start(SourceSwordLightTimeline sourceTimeline) {
        timeline = sourceTimeline != null
                ? sourceTimeline : SourceSwordLightTimeline.NONE;
        // Binding/unbinding a script is not a native light control. Preserve
        // the ordinary constructor / most recent explicit owner result.
        lastAction=lastPostTick=-1;
    }

    public void enterAction(int actionIndex) {
        enterAction(actionIndex, this::apply);
    }

    /** Timeline cursor only; the CUnit resource owner receives each literal
     * occurrence. Binding this replaceable cursor never owns that resource. */
    public void enterAction(int actionIndex, java.util.function.Consumer<Boolean> control) {
        if (!timeline.isDeclared()) return;
        if(actionIndex<lastAction)throw new IllegalStateException("script light action moved backwards");
        if(actionIndex==lastAction)return;
        lastAction=actionIndex;
        for (SourceSwordLightTimeline.Event event : timeline.events()) {
            if (event.timing() == SourceSwordLightTimeline.Timing.ACTION_ENTRY
                    && event.actionIndex() == actionIndex) {
                control.accept(event.playing());
            }
        }
    }

    public void advancePostSequence(int elapsedTicks) {
        advancePostSequence(elapsedTicks, this::apply);
    }

    public void advancePostSequence(int elapsedTicks, java.util.function.Consumer<Boolean> control) {
        if (!timeline.isDeclared()) return;
        if(elapsedTicks<lastPostTick)throw new IllegalStateException("script light tail moved backwards");
        if(elapsedTicks==lastPostTick)return;
        lastPostTick=elapsedTicks;
        for (SourceSwordLightTimeline.Event event : timeline.events()) {
            if (event.timing() == SourceSwordLightTimeline.Timing.POST_SEQUENCE
                    && event.delayTicks20() == elapsedTicks) {
                control.accept(event.playing());
            }
        }
    }

    public boolean isDeclared() {
        return timeline.isDeclared();
    }

    public boolean isPlaying() {
        return playing;
    }
}
