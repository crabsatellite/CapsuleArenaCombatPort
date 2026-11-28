package dev.capsulearena.combat;

import java.util.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;

/** One world-route-owned registry. Baseline sends use strictly increasing
 * connection epochs; one scalar epoch floor survives entity removal without
 * retaining unbounded actor tombstones or any historical event state. */
public final class SourceReactionJournalRegistry {
    public static final int MAX_PENDING_BASELINES=256;
    public enum Presence { ABSENT, MATCH, ID_REUSED }
    public enum Admission { BASELINE, LIVE, FAULT, DUPLICATE_BASELINE, STALE_BASELINE, CONFLICT, MISSING_BASELINE, FOREIGN, CAPACITY }
    private static final class Entry {
        final SourceReactionJournalCursor cursor;
        boolean present;
        Entry(Baseline baseline,boolean present){cursor=new SourceReactionJournalCursor(baseline);this.present=present;}
    }
    private final Map<UUID,Entry> entries=new HashMap<>();
    private long baselineEpochFloor;
    public long baselineEpochFloor(){return baselineEpochFloor;}
    public int size(){return entries.size();}
    public int pendingBaselines(){return (int)entries.values().stream().filter(e->!e.present).count();}
    public SourceReactionJournalCursor cursor(UUID actor){var entry=entries.get(actor);return entry==null?null:entry.cursor;}
    public Admission accept(SourceReactionWireEnvelope envelope,Presence presence){
        Objects.requireNonNull(envelope);Objects.requireNonNull(presence);var h=envelope.header();var existing=entries.get(h.actorUuid());
        if(envelope instanceof Baseline baseline){
            long epoch=h.trackingEpoch();
            if(epoch<=baselineEpochFloor){
                if(existing!=null&&existing.cursor.baseline().equals(baseline))return Admission.DUPLICATE_BASELINE;
                return epoch<baselineEpochFloor||existing==null?Admission.STALE_BASELINE:Admission.CONFLICT;
            }
            baselineEpochFloor=epoch;
            if(presence==Presence.ID_REUSED){entries.remove(h.actorUuid());return Admission.FOREIGN;}
            if(presence==Presence.ABSENT&&(existing==null||existing.present)&&pendingBaselines()>=MAX_PENDING_BASELINES){entries.remove(h.actorUuid());return Admission.CAPACITY;}
            entries.put(h.actorUuid(),new Entry(baseline,presence==Presence.MATCH));return Admission.BASELINE;
        }
        if(existing==null)return Admission.MISSING_BASELINE;
        if(!existing.cursor.snapshot().header().equals(h))return Admission.FOREIGN;
        if(presence==Presence.ID_REUSED){entries.remove(h.actorUuid());return Admission.FOREIGN;}
        existing.present=presence==Presence.MATCH;
        if(envelope instanceof Live live){existing.cursor.accept(live);return Admission.LIVE;}
        existing.cursor.accept((StreamFault)envelope);return Admission.FAULT;
    }
    public void entityJoined(int id,UUID uuid){
        entries.entrySet().removeIf(e->e.getValue().cursor.snapshot().header().actorId()==id&&!e.getKey().equals(uuid));
        var e=entries.get(uuid);if(e!=null){if(e.cursor.snapshot().header().actorId()==id)e.present=true;else entries.remove(uuid);}
    }
    public void entityLeft(int id,UUID uuid){var e=entries.get(uuid);if(e!=null&&e.cursor.snapshot().header().actorId()==id)entries.remove(uuid);}
    /** Only lifecycle teardown, never per-actor removal, resets the epoch floor. */
    public void close(){entries.clear();baselineEpochFloor=0;}
}
