package dev.capsulearena.combat;

import java.util.*;

/** Ordinary one-shot animation control stream. A rate changes AFTER this
 * update's entire frame advance, not retroactively at a fractional crossing.
 * 60 updates/second is the declared MC simulation adapter, not a claim about
 * native render/caller wall clocks or every x87 arithmetic environment. */
public final class SourceActionTiming {
    public record Control(int frame, int ordinal, int type, float value) {
        public Control {
            if (frame < 0 || ordinal < 0 || !Float.isFinite(value)
                    || (type != 12 && type != 15 && type != 16 && type != 17 && type != 18 && type != 27)
                    || type == 17 && value <= 0) throw new IllegalArgumentException("invalid source action control");
        }
        public int message() { return (int) Math.rint(value); }
    }
    public record Profile(String model, String action, String animation, List<Control> controls) {
        public Profile {
            controls = List.copyOf(controls);
            int frame = -1, ordinal = -1;
            for (var c : controls) {
                if (c.frame() < frame || c.frame() == frame && c.ordinal() <= ordinal)
                    throw new IllegalArgumentException("source control order/identity differs");
                frame = c.frame();ordinal = c.ordinal();
            }
        }
        public boolean supportedClock() { return controls.stream().noneMatch(c -> c.type() == 18); }
        public boolean hasStopDelays() { return controls.stream().anyMatch(c -> c.type() == 18); }
        public boolean hasRateCommands() { return controls.stream().anyMatch(c -> c.type() == 17); }
        public int firstFactoryFrame() {
            return controls.stream().filter(c -> c.type() == 12 && (c.message() == 1 || c.message() == 7 || c.message() == 8))
                    .mapToInt(Control::frame).min().orElse(-1);
        }
    }
    public record Message(int sourceUpdate, int frame, int ordinal, int value) { }
    public record RateWrite(int sourceUpdate, int frame, int ordinal, float value) { }
    /** ThisEvent 15/16/27: position += orientation axis * literal distance,
     * then append message1000. Not velocity, ANI root keys, or a target lunge. */
    public record Motion(int sourceUpdate, int frame, int ordinal, int type, float distanceRaw) { }
    public record Plan(int terminalSourceUpdate, List<Message> messages, List<RateWrite> rates,
            List<Integer> frameSourceUpdates, List<Motion> motions,
            List<Float> delayedFrames, List<Float> delayedRates) {
        public Plan {
            messages = List.copyOf(messages);rates = List.copyOf(rates);
            frameSourceUpdates = List.copyOf(frameSourceUpdates);motions = List.copyOf(motions);
            delayedFrames=List.copyOf(delayedFrames);delayedRates=List.copyOf(delayedRates);
        }
        public Plan(int terminalSourceUpdate, List<Message> messages, List<RateWrite> rates,
                    List<Integer> frameSourceUpdates) {
            this(terminalSourceUpdate, messages, rates, frameSourceUpdates, List.of(),List.of(),List.of());
        }
        public int durationTicks20() { return ArenaTimebase.sourceTicksToMinecraftTicks(terminalSourceUpdate); }
        public int firstFactoryTick20() {
            return messages.stream().filter(m -> m.value() == 1 || m.value() == 7 || m.value() == 8)
                    .mapToInt(m -> ArenaTimebase.sourceTicksToMinecraftTicks(m.sourceUpdate())).min().orElse(-1);
        }
        public int tickAtFrame(int frame) {
            if (frame < 0 || frame >= frameSourceUpdates.size()) return -1;
            return ArenaTimebase.sourceTicksToMinecraftTicks(frameSourceUpdates.get(frame));
        }
        public int sourceUpdateAtFrame(int frame) {
            return frame < 0 || frame >= frameSourceUpdates.size()
                    ? -1 : frameSourceUpdates.get(frame);
        }
        public float delayedFrameAtSourceUpdates(double updates) {
            if(delayedFrames.isEmpty())throw new IllegalStateException("not a delayed single-action clock");
            double at=Math.clamp(updates,0,terminalSourceUpdate);int index=(int)at;
            float a=delayedFrames.get(index),b=delayedFrames.get(Math.min(index+1,terminalSourceUpdate));
            return (float)(a+(b-a)*(at-index));
        }
        public float delayedRateAtSourceUpdates(double updates) {
            if(delayedRates.isEmpty())throw new IllegalStateException("not a delayed single-action clock");
            return delayedRates.get((int)Math.clamp(updates,0,terminalSourceUpdate));
        }
    }
    private record Key(Profile profile, int inclusiveFrames, int rateBits,boolean singleActionDelay,boolean sampledClock) { }
    private static final Map<Key, Plan> CACHE = new LinkedHashMap<>(256, .75f, true);
    private static final int CACHE_LIMIT = 256;
    /** Only immutable derived plans are cached; active cursors own their plan
     * references independently, so eviction never resets an action. */
    public static void clearCachedPlans() { synchronized (CACHE) { CACHE.clear(); } SourceActionClockAdapter.clearDocuments(); }
    static int cachedPlanCount() { synchronized (CACHE) { return CACHE.size(); } }
    private SourceActionTiming() { }
    /** Preserve fractional draw time in double; int+float otherwise rounds
     * the whole accumulated source update before a fast PLAYRATE segment. */
    public static double clientDrawSourceUpdates(int sourceUpdate,float partialTick) {
        return Math.max(0,sourceUpdate)+(double)partialTick*3;
    }
    public static Plan resolve(Profile profile, int inclusiveFrames, float initialRate) {
        return resolve(profile,inclusiveFrames,initialRate,false);
    }
    public static Plan resolve(Profile profile, int inclusiveFrames, float initialRate,boolean singleActionDelay) {
        return resolve(profile,inclusiveFrames,initialRate,singleActionDelay,false);
    }
    public static Plan resolveSampled(Profile profile,int inclusiveFrames,float initialRate) {
        return resolve(profile,inclusiveFrames,initialRate,false,true);
    }
    /** Explicit single-action STOPDELAY admission, without changing callers
     * whose retained/multi-slot clock context is not recovered. */
    public static Plan resolveSampled(Profile profile,int inclusiveFrames,float initialRate,boolean singleActionDelay) {
        return resolve(profile,inclusiveFrames,initialRate,singleActionDelay,true);
    }
    private static Plan resolve(Profile profile,int inclusiveFrames,float initialRate,boolean singleActionDelay,boolean sampledClock) {
        if (profile == null || !profile.supportedClock()&&!singleActionDelay || inclusiveFrames <= 0) return null;
        if (!Float.isFinite(initialRate) || initialRate <= 0) throw new IllegalArgumentException("invalid initial action rate");
        var key = new Key(profile, inclusiveFrames, Float.floatToRawIntBits(initialRate), singleActionDelay, sampledClock);
        synchronized (CACHE) {
            var found = CACHE.get(key);
            if (found != null) return found;
        }
        var compiled = compile(profile, inclusiveFrames, initialRate, sampledClock);
        synchronized (CACHE) {
            var found = CACHE.get(key);
            if (found != null) return found;
            CACHE.put(key, compiled);
            while (CACHE.size() > CACHE_LIMIT) CACHE.remove(CACHE.keySet().iterator().next());
        }
        return compiled;
    }
    /** BEFE50 source expression rounds the stored frame at the end. No
     * float32 intermediate rate product or perfect within-step splitting. */
    public static float advanceFrame(float previous, float rate) {
        return dev.combatcontent.kernel.SampledActionClock.advanceFrame(SourceActionClockAdapter.TIMING,previous,rate);
    }
    private static Plan compile(Profile profile, int count, float rate,boolean sampledClock) {
        var clock=SourceActionClockAdapter.clock(profile,count,rate);
        List<Message> messages = new ArrayList<>();List<RateWrite> rates = new ArrayList<>();
        List<Motion> motions = new ArrayList<>();
        List<Float> delayedFrames=new ArrayList<>(),delayedRates=new ArrayList<>();
        boolean samples=sampledClock||profile.hasStopDelays();
        if(samples){delayedFrames.add(0f);delayedRates.add(rate);}
        List<Integer> frameUpdates = new ArrayList<>();
        for (int update = 1; update <= 1_000_000; update++) {
            float advanceRate=clock.snapshot().rate();
            var step=clock.advance();float next=step.frame();rate=step.rate();int current=(int)next;
            while (frameUpdates.size() <= current) frameUpdates.add(update);
            for(var applied:step.applied()){
                var event=applied.payload();
                if (event.type() == 17) {
                    rates.add(new RateWrite(update, event.frame(), event.ordinal(), event.value()));
                } else if (event.type() == 12) messages.add(new Message(update, event.frame(), event.ordinal(), event.message()));
                else if (event.type() == 15 || event.type() == 16 || event.type() == 27)
                    motions.add(new Motion(update, event.frame(), event.ordinal(), event.type(), event.value()));
            }
            if(samples){delayedFrames.add(next);delayedRates.add(rate);}
            if (step.terminal()) return new Plan(update, messages, rates, frameUpdates, motions,delayedFrames,delayedRates);
            if (next == step.previousFrame() && clock.snapshot().gateTarget()==0 && rate==0) throw new IllegalStateException("source action clock is externally paused without a resume producer");
            if (next == step.previousFrame() && clock.snapshot().gateTarget()==0 && advanceRate!=0) throw new IllegalStateException("source action clock cannot advance at this float precision");
        }
        throw new IllegalStateException("source action exceeds bounded MC timeline adapter");
    }
}
