package dev.capsulearena.combat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;

/** One actor/stream/tracking epoch in one client world service. This is data
 * ordering, not a model bank or OBS implementation. Renderers/HUDs must never
 * own it. Final scalars do not create MODEL opportunities. */
public final class SourceReactionJournalCursor {
    public static final int MAX_BATCHES=32,MAX_PENDING_WINDOWS=96;
    public enum Result { ACCEPTED, SCALAR_ONLY, DUPLICATE, STALE, FOREIGN, GAP, CONFLICT, INVALID_LINEAGE, OVERFLOW, STREAM_FAULTED, CONSUMER_FAULT }
    public enum WindowOutcome { COMPLETE, WAITING_FOR_FULL_CONTEXT, FAULT }
    /** COMPLETE is permitted only after the complete authored OBS window has
     * a known outcome. A sound-only callback is not a valid implementation.
     * This interface alone is not proof that such a runtime exists. */
    @FunctionalInterface public interface FullWindowConsumer { WindowOutcome consume(Window window); }
    /** An entry intent must be applied to the same complete chronological
     * owner, not acknowledged as a synthetic frame-zero OBS window. */
    @FunctionalInterface public interface FullTimelineConsumer { WindowOutcome consume(TimelineItem item); }
    public record Snapshot(Header header,long lastSerial,long suppressedThroughGeneration,boolean streamFaulted,
            int pendingBatches,int pendingWindows,int pendingEntries,int pendingClears,FinalState committedFinal,Result lastResult){}
    /** The enclosing publication of the oldest undelivered MODEL window.
     * lastSerial in Snapshot is the newest ingress and must not label this head. */
    public record Head(Header header,long publicationSerial,long gameTick,int entityTick,Window window){}
    public record TimelineHead(Header header,long publicationSerial,long gameTick,int entityTick,TimelineItem item){}
    private record Identity(String unit,ProfileId profile,int presentationSequence,OrdinaryContactKey contact){
        static Identity of(Window w){return new Identity(w.unitAtAdmission(),w.profile(),w.presentationSequence(),w.contact());}
        static Identity of(Command e){return new Identity(e.unitAtAdmission(),e.profile(),e.presentationSequence(),e.contact());}
    }
    private static final class Pending {
        final SourceReactionWireEnvelope.Live source;
        final List<TimelineItem> items;
        int next;
        Pending(SourceReactionWireEnvelope.Live source,List<TimelineItem> items){this.source=source;this.items=List.copyOf(items);}
    }
    private final Header header;
    private final Baseline baseline;
    private final ArrayDeque<Pending> pending=new ArrayDeque<>();
    private long lastSerial,suppressedThrough,modelGeneration;
    private int modelUpdate,pendingWindows,pendingEntries,pendingClears;
    private long lastEntryGeneration,lastClearedGeneration;
    private Identity lastEntryIdentity;
    private Identity modelIdentity;
    private FinalState committedFinal,lastReceivedFinal;
    private Live lastLive;
    private boolean streamFaulted;
    private Result lastResult=Result.SCALAR_ONLY;
    public SourceReactionJournalCursor(Baseline baseline){
        this.baseline=Objects.requireNonNull(baseline);header=baseline.header();lastSerial=baseline.highWaterSerial();
        committedFinal=lastReceivedFinal=baseline.current();suppressedThrough=baseline.suppressedThroughGeneration();
        lastEntryGeneration=baseline.current().generation();
        if(!baseline.current().clockPresent())lastClearedGeneration=baseline.current().generation();
        streamFaulted=baseline.health()==Health.STREAM_FAULTED;
        if(baseline.current().clockPresent()&&baseline.current().sample().updates()>0)
            suppressedThrough=Math.max(suppressedThrough,baseline.current().generation());
    }
    public Baseline baseline(){return baseline;}
    public Snapshot snapshot(){return new Snapshot(header,lastSerial,suppressedThrough,streamFaulted,pending.size(),pendingWindows,pendingEntries,pendingClears,committedFinal,lastResult);}
    public List<Window> pendingWindows(){
        var out=new ArrayList<Window>();for(var p:pending)for(var item:p.items.subList(p.next,p.items.size()))if(item instanceof Window w)out.add(w);return List.copyOf(out);
    }
    public List<EntryIntent> pendingEntries(){
        var out=new ArrayList<EntryIntent>();for(var p:pending)for(var item:p.items.subList(p.next,p.items.size()))if(item instanceof EntryIntent e)out.add(e);return List.copyOf(out);
    }
    public List<ClearIntent> pendingClears(){
        var out=new ArrayList<ClearIntent>();for(var p:pending)for(var item:p.items.subList(p.next,p.items.size()))if(item instanceof ClearIntent c)out.add(c);return List.copyOf(out);
    }
    public TimelineHead firstPendingItem(){
        for(var p:pending)if(p.next<p.items.size())return new TimelineHead(header,p.source.batch().publicationSerial(),
                p.source.batch().gameTick(),p.source.batch().entityTick(),p.items.get(p.next));
        return null;
    }
    public Head firstPending(){
        // Window-only diagnostic projection; firstPendingItem is the actual
        // commit head and may be an unconsumed entry before this window.
        for(var p:pending)for(int i=p.next;i<p.items.size();i++)if(p.items.get(i) instanceof Window w)
            return new Head(header,p.source.batch().publicationSerial(),p.source.batch().gameTick(),p.source.batch().entityTick(),w);
        return null;
    }
    private Result result(Result value){lastResult=value;return value;}
    private boolean continuesFinal(FinalState next){
        if(next.generation()<lastReceivedFinal.generation())return false;
        if(next.generation()!=lastReceivedFinal.generation())return true;
        if(!lastReceivedFinal.clockPresent()&&next.clockPresent())return false;
        return !lastReceivedFinal.clockPresent()||!next.clockPresent()
                ||lastReceivedFinal.profile().equals(next.profile())&&next.sample().updates()>=lastReceivedFinal.sample().updates();
    }
    private Result suppress(Result reason,FinalState safeFinal){
        suppressedThrough=Math.max(suppressedThrough,Math.max(lastReceivedFinal.generation(),safeFinal.generation()));
        if(!continuesFinal(safeFinal))safeFinal=lastReceivedFinal;
        pending.clear();pendingWindows=pendingEntries=pendingClears=0;committedFinal=safeFinal;lastReceivedFinal=safeFinal;return result(reason);
    }
    public Result accept(StreamFault fault){
        if(!header.equals(fault.header()))return result(Result.FOREIGN);
        pending.clear();pendingWindows=pendingEntries=pendingClears=0;streamFaulted=true;return result(Result.STREAM_FAULTED);
    }
    public Result accept(Live live){
        if(!header.equals(live.header()))return result(Result.FOREIGN);
        if(streamFaulted)return result(Result.STREAM_FAULTED);
        var batch=live.batch();long serial=batch.publicationSerial();
        if(serial<lastSerial)return result(Result.STALE);
        if(serial==lastSerial){
            // A baseline high-water is pretracking history, not a live packet
            // whose body must be redispatched or accepted as a new baseline.
            if(lastLive==null)return result(Result.STALE);
            if(lastLive.equals(live))return result(Result.DUPLICATE);
            return suppress(Result.CONFLICT,batch.finalState());
        }
        boolean contiguous=lastSerial!=Long.MAX_VALUE&&serial==lastSerial+1;
        lastSerial=serial;lastLive=live;
        if(!contiguous)return suppress(Result.GAP,batch.finalState());
        if(!batch.complete())return suppress(Result.SCALAR_ONLY,batch.finalState());
        var finalState=batch.finalState();
        if(finalState.generation()<lastReceivedFinal.generation())return suppress(Result.INVALID_LINEAGE,lastReceivedFinal);
        if(finalState.generation()==lastReceivedFinal.generation()&&lastReceivedFinal.clockPresent()&&finalState.clockPresent()
                &&(!lastReceivedFinal.profile().equals(finalState.profile())||finalState.sample().updates()<lastReceivedFinal.sample().updates()))
            return suppress(Result.INVALID_LINEAGE,lastReceivedFinal);
        if(finalState.generation()==lastReceivedFinal.generation()&&!lastReceivedFinal.clockPresent()&&finalState.clockPresent())
            return suppress(Result.INVALID_LINEAGE,lastReceivedFinal);
        var deliver=new ArrayList<Window>(batch.windows().size());
        long nextEntryGeneration=lastEntryGeneration;
        Identity nextEntryIdentity=lastEntryIdentity;
        long nextClearedGeneration=lastClearedGeneration;
        var commands=new ArrayList<Command>();
        for(var command:batch.commands()){
            if(command instanceof EntryIntent entry){
                if(entry.generation()<=nextEntryGeneration||entry.generation()<lastReceivedFinal.generation())
                    return suppress(Result.INVALID_LINEAGE,finalState);
                nextEntryGeneration=entry.generation();nextEntryIdentity=Identity.of(entry);
            }else{
                var clear=(ClearIntent)command;var identity=Identity.of(clear);
                if(clear.generation()<=nextClearedGeneration||clear.generation()<lastReceivedFinal.generation()
                        ||clear.generation()==lastReceivedFinal.generation()&&!lastReceivedFinal.clockPresent()
                        ||clear.generation()==lastEntryGeneration&&lastEntryIdentity!=null&&!lastEntryIdentity.equals(identity)
                        ||clear.generation()==modelGeneration&&modelIdentity!=null&&!modelIdentity.equals(identity)
                        ||clear.generation()==lastReceivedFinal.generation()&&lastReceivedFinal.clockPresent()
                            &&!clear.profile().equals(lastReceivedFinal.profile()))
                    return suppress(Result.INVALID_LINEAGE,finalState);
                nextClearedGeneration=clear.generation();
            }
            if(command.generation()>suppressedThrough)commands.add(command);
        }
        // Validate the entire batch before admitting any part of it.
        long nextGeneration=modelGeneration;int nextUpdate=modelUpdate;Identity nextIdentity=modelIdentity;
        for(var w:batch.windows()){
            if(w.generation()<lastReceivedFinal.generation()||w.generation()<nextGeneration||w.generation()<=lastClearedGeneration)
                return suppress(Result.INVALID_LINEAGE,finalState);
            var identity=Identity.of(w);
            // A fault already withheld this entire generation. Its suffix is
            // scalar-only, not another attempt to reconstruct the lost prefix.
            if(w.generation()<=suppressedThrough){
                nextGeneration=w.generation();nextUpdate=w.modelUpdate();nextIdentity=identity;continue;
            }
            // A final-only entry can be in an earlier publication than W1.
            // Batch validates entries against windows in its own publication;
            // retain that same immutable owner attribution across publications.
            // An active baseline supplies no such authenticated entry identity.
            if(w.generation()==lastEntryGeneration&&lastEntryIdentity!=null&&!identity.equals(lastEntryIdentity))
                return suppress(Result.INVALID_LINEAGE,finalState);
            if(w.generation()==nextGeneration){
                if(w.modelUpdate()!=nextUpdate+1||!identity.equals(nextIdentity))return suppress(Result.INVALID_LINEAGE,finalState);
            }else{
                if(w.generation()>suppressedThrough&&w.modelUpdate()!=1)return suppress(Result.INVALID_LINEAGE,finalState);
                nextGeneration=w.generation();nextIdentity=identity;
            }
            nextUpdate=w.modelUpdate();
            if(w.generation()>suppressedThrough)deliver.add(w);
        }
        // Locked stages emit a receipt on each update. TAIL/DETACHED increment
        // the same sample counter without a MODEL receipt; those legitimate
        // scalar-only updates must NOT be mistaken for missing windows.
        if(finalState.clockPresent()&&finalState.sample().movementLocked()&&finalState.generation()>suppressedThrough
                &&finalState.sample().updates()!=(finalState.generation()==nextGeneration?nextUpdate:0))
            return suppress(Result.INVALID_LINEAGE,finalState);
        if(pending.size()>=MAX_BATCHES||deliver.size()>MAX_PENDING_WINDOWS-pendingWindows
                ||commands.size()>MAX_BATCHES*MAX_COMMANDS-pendingEntries-pendingClears)
            return suppress(Result.OVERFLOW,finalState);
        modelGeneration=nextGeneration;modelUpdate=nextUpdate;modelIdentity=nextIdentity;lastReceivedFinal=finalState;
        lastEntryGeneration=nextEntryGeneration;
        lastEntryIdentity=nextEntryIdentity;
        lastClearedGeneration=nextClearedGeneration;
        if(deliver.isEmpty()&&commands.isEmpty()&&pending.isEmpty()){committedFinal=finalState;return result(Result.SCALAR_ONLY);}
        var ordered=new ArrayList<TimelineItem>();
        for(var item:batch.timeline())if(item instanceof Window w?deliver.contains(w):commands.contains(item))ordered.add(item);
        pending.addLast(new Pending(live,ordered));pendingWindows+=deliver.size();
        pendingEntries+=(int)commands.stream().filter(EntryIntent.class::isInstance).count();
        pendingClears+=(int)commands.stream().filter(ClearIntent.class::isInstance).count();return result(Result.ACCEPTED);
    }
    /** Advance only after a complete model-window outcome. BLOCKED retains the
     * same window; a fault clears the undelivered suffix without replaying an
     * already completed window. The final scalar commits after its windows. */
    public int drain(FullWindowConsumer consumer){
        Objects.requireNonNull(consumer);
        // A pre-existing window-only caller cannot silently consume/discard a
        // command or jump over it to a later window/final scalar.
        return drainTimeline(item->item instanceof Window w?consumer.consume(w):WindowOutcome.WAITING_FOR_FULL_CONTEXT);
    }
    /** Return counts completed items (entry intents plus real MODEL windows).
     * It is not the number of sound plays, contacts or synthetic model steps. */
    public int drainTimeline(FullTimelineConsumer consumer){
        Objects.requireNonNull(consumer);if(streamFaulted)return 0;int completed=0;
        while(!pending.isEmpty()){
            var p=pending.getFirst();
            while(p.next<p.items.size()){
                WindowOutcome outcome;
                try{outcome=Objects.requireNonNull(consumer.consume(p.items.get(p.next)));}
                catch(RuntimeException|Error failure){suppress(Result.CONSUMER_FAULT,lastReceivedFinal);return completed;}
                if(outcome==WindowOutcome.WAITING_FOR_FULL_CONTEXT)return completed;
                if(outcome!=WindowOutcome.COMPLETE){suppress(Result.CONSUMER_FAULT,lastReceivedFinal);return completed;}
                if(p.items.get(p.next) instanceof Window)pendingWindows--;
                else if(p.items.get(p.next) instanceof EntryIntent)pendingEntries--;else pendingClears--;
                p.next++;completed++;
            }
            committedFinal=p.source.batch().finalState();pending.removeFirst();
        }
        return completed;
    }
}
