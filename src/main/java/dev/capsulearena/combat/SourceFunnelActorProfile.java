package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

/** Current-client 0238 +0x61D -> 0240 join from the authenticated active-main corpus. */
public record SourceFunnelActorProfile(
        int weaponId, int requestedActorRecordId, int resolvedActorRecordId,
        boolean fallbackActorUsed, int speedRateRaw, int rangeRaw,
        String modelPath, float scaleRaw, int actorTypeRaw, int collisionFlag262Raw,
        int contactLimit, int readyDurationSecondsRaw, int moveDurationSecondsRaw,
        int attackLimit) {

    public static final int INITIAL_DURATION_SOURCE_UPDATES = 10;
    public static final int MISSION_COMPLETE_DURATION_SOURCE_UPDATES = 10;
    public static final int DELAYED_MOVE_DURATION_SOURCE_UPDATES = 30;
    public static final int DEFAULT_SPEED_RATE_RAW = 30;
    /** 00646F10 calls the bound scene model's Update ten times at +9D8 entry. */
    public static final int SPECIAL_OBJECT_ENTRY_ANIMATE_UPDATES = 10;
    public static final int WAYPOINT_SPLIT_DISTANCE_RAW = 300;

    /** Empty event lists are intentional (linked-only model 6110), never a frame-10 fallback. */
    public record ActorAction(List<Integer> attackFrames, List<Integer> attackTicks,
                              int animationTerminalFrame, String soundPath) {
        public ActorAction {
            attackFrames = List.copyOf(attackFrames);
            attackTicks = List.copyOf(attackTicks);
            if (attackFrames.size() != attackTicks.size() || animationTerminalFrame < 0 || soundPath == null)
                throw new IllegalArgumentException("invalid funnel action");
            int previous = -1;
            for (int index = 0; index < attackFrames.size(); index++) {
                int frame = attackFrames.get(index);
                if (frame < previous || frame < 0 || frame > animationTerminalFrame || attackTicks.get(index)
                        != ArenaTimebase.animationEventFrameToMinecraftTicks(frame, 1.0f))
                    throw new IllegalArgumentException("invalid funnel event clock");
                previous = frame;
            }
        }
        public int sourceUpdatesAt(int index) {
            // 00646F10 starts funnel_atk at float32 1.0; the entity already
            // interleaves three source steps per MC tick. Do not round twice.
            return ArenaTimebase.animationEventFrameToSourceUpdates(attackFrames.get(index), 1.0f);
        }
        public int terminalSourceUpdates() {
            return ArenaTimebase.animationEventFrameToSourceUpdates(animationTerminalFrame, 1.0f);
        }
        /** 00649080 consumes the preceding scene Animate receipt, then advances it. */
        public boolean shootingTailReceiptAvailable(int elapsedSourceUpdates) {
            return elapsedSourceUpdates > terminalSourceUpdates();
        }
    }

    private record Corpus(Map<Integer, SourceFunnelActorProfile> profiles,
                          Map<Integer, List<String>> slots,
                          Map<String, ActorAction> actions, Map<String,Integer> directionLocks,
                          Map<Integer,String> rangedCallbacks) {}
    private static final Corpus CORPUS = load();

    private static Corpus load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/funnel_actors.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) throw new IllegalStateException("missing " + path);
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 1)
                throw new IllegalStateException("unsupported funnel corpus");
            var profiles = new HashMap<Integer, SourceFunnelActorProfile>();
            var slots = new HashMap<Integer, List<String>>();
            var actions = new HashMap<String, ActorAction>();
            var directionLocks = new HashMap<String,Integer>();
            var rangedCallbacks = new HashMap<Integer,String>();
            for (var entry : root.getAsJsonArray("weapons")) {
                var row = entry.getAsJsonObject();
                var profile = new SourceFunnelActorProfile(
                        row.get("weaponId").getAsInt(), row.get("requestedActorRecordId").getAsInt(),
                        row.get("resolvedActorRecordId").getAsInt(), row.get("fallbackActorUsed").getAsBoolean(),
                        row.get("speedRateRaw").getAsInt(), row.get("rangeRaw").getAsInt(),
                        row.get("actorModelPath").getAsString(), row.get("actorScaleRaw").getAsFloat(),
                        row.get("actorTypeRaw").getAsInt(), row.get("collisionFlag262Raw").getAsInt(),
                        row.get("contactLimit").getAsInt(), row.get("readyDurationSecondsRaw").getAsInt(),
                        row.get("moveDurationSecondsRaw").getAsInt(), row.get("attackLimit").getAsInt());
                if (profiles.putIfAbsent(profile.weaponId, profile) != null)
                    throw new IllegalStateException("duplicate funnel weapon " + profile.weaponId);
                if(!row.has("rangedScriptFunction"))throw new IllegalStateException("missing literal Funnel weapon+621 disposition "+profile.weaponId);
                rangedCallbacks.put(profile.weaponId,row.get("rangedScriptFunction").getAsString());
                var modelSlots = StreamSupport.stream(row.getAsJsonArray("resolvedActorModelSlots").spliterator(), false)
                        .map(value -> value.getAsString()).toList();
                if (modelSlots.size() != 6 || !modelSlots.getFirst().equals(profile.modelPath))
                    throw new IllegalStateException("invalid funnel model slots");
                slots.put(profile.weaponId, modelSlots);
                var actionRows = row.getAsJsonObject("actorActionsByModel");
                for (String model : modelSlots) {
                    String id = model.replace('\\', '/');
                    id = id.substring(id.lastIndexOf('/') + 1, id.lastIndexOf('.'));
                    var actionRow = actionRows.getAsJsonObject(id);
                    if (actionRow == null || !actionRow.get("modelPath").getAsString().equals(model))
                        throw new IllegalStateException("missing funnel model action " + model);
                    var action = new ActorAction(integers(actionRow.getAsJsonArray("attackPointFrames")),
                            integers(actionRow.getAsJsonArray("attackPointTickSequence")),
                            actionRow.get("animationTerminalFrame").getAsInt(),
                            actionRow.get("attackSoundPath").getAsString());
                    var before = actions.putIfAbsent(model, action);
                    if (before != null && !before.equals(action))
                        throw new IllegalStateException("conflicting funnel model action " + model);
                    var raw=actionRow.get("preAttackDelayMessageFrame");
                    int lockFrame=raw==null||raw.isJsonNull()?-1:raw.getAsInt();
                    var oldLock=directionLocks.putIfAbsent(model,lockFrame);
                    if(oldLock!=null&&oldLock!=lockFrame)throw new IllegalStateException("conflicting Funnel direction lock "+model);
                }
            }
            if (profiles.isEmpty()) throw new IllegalStateException("empty funnel corpus");
            return new Corpus(Map.copyOf(profiles), Map.copyOf(slots), Map.copyOf(actions),Map.copyOf(directionLocks),Map.copyOf(rangedCallbacks));
        } catch (Exception error) { throw new IllegalStateException("source funnel corpus unavailable", error); }
    }

    private static List<Integer> integers(JsonArray array) {
        return StreamSupport.stream(array.spliterator(), false).map(value -> value.getAsInt()).toList();
    }

    public SourceFunnelActorProfile {
        if (weaponId <= 0 || requestedActorRecordId <= 0 || resolvedActorRecordId <= 0
                || speedRateRaw < 0 || rangeRaw <= 0 || modelPath == null || modelPath.isBlank()
                || !Float.isFinite(scaleRaw) || !(scaleRaw > 0) || contactLimit <= 0
                || readyDurationSecondsRaw <= 0 || moveDurationSecondsRaw <= 0 || attackLimit <= 0
                || (actorTypeRaw != 1 && actorTypeRaw != 2 && actorTypeRaw != 4))
            throw new IllegalArgumentException("invalid source funnel actor profile");
    }

    public int effectiveSpeedRateRaw() { return speedRateRaw == 0 ? DEFAULT_SPEED_RATE_RAW : speedRateRaw; }
    public int moveQuarterDurationSourceUpdates() {
        int quarter = moveDurationSecondsRaw * 60 / 4;
        return quarter == 0 ? 22 : quarter;
    }
    /** 0x006485EA multiplies +2D3 by 60; its quarter controls waypoint replans only. */
    public int moveDurationSourceUpdates() { return moveDurationSecondsRaw * 60; }
    /** Normal CFunnel vtable+40 -> 0063E550 loads actor+2CF, not +2D3. */
    public int shootingDurationSourceUpdates() { return readyDurationSecondsRaw * 60; }
    /** 00647A38..00647A84: gates run before target handles or CRT are changed.
     * replayOrEventScript is the original 006719C0 flag: the document's packet-replay byte
     * (+0x83A0) or the unit's event-script byte (+0x2B65), NOT MC server authority. */
    public boolean admitsNativeTargetAcquire(boolean stolen, boolean replayOrEventScript,
                                             SourceFunnelState state) {
        if (state == null) throw new IllegalArgumentException("missing funnel state");
        return actorTypeRaw == 2 && !stolen && !replayOrEventScript
                && state != SourceFunnelState.MISSION_COMPLETE;
    }
    public boolean movingDurationExpired(int elapsedSourceUpdates) {
        return actorTypeRaw != 4 && elapsedSourceUpdates > moveDurationSourceUpdates();
    }
    public boolean needsTimedWaypoint(int elapsedSourceUpdates, int waypointCount) {
        return (elapsedSourceUpdates + 10) / moveQuarterDurationSourceUpdates() > waypointCount;
    }
    /** Ready entry646130 writes shared+A14=-8*FunnelID and+A18=0. */
    public static int readyEntrySourceUpdates(int funnelId) { return -8*funnelId; }
    /** Ready6486E0 polls acquire on the quarter clock, before its final increment. */
    public boolean readyAcquireDue(int elapsedSourceUpdates,int acquireCount) {
        return (elapsedSourceUpdates+10)/moveQuarterDurationSourceUpdates()>acquireCount;
    }
    /** Compatibility accessor for the first slot-zero event; zero means there is no event. */
    public int attackPointMinecraftTicks() {
        var ticks = actionForFunnelId(0).attackTicks();
        return ticks.isEmpty() ? 0 : ticks.getFirst();
    }
    public int attackPointSourceUpdates() {
        var action = actionForFunnelId(0);
        return action.attackFrames().isEmpty() ? 0 : action.sourceUpdatesAt(0);
    }
    public String modelPathForFunnelId(int funnelId) {
        return CORPUS.slots.get(weaponId).get(funnelId >= 0 && funnelId < 6 ? funnelId : 0);
    }
    public ActorAction actionForFunnelId(int funnelId) {
        return CORPUS.actions.get(modelPathForFunnelId(funnelId));
    }
    /** OBS MESSAGE raw6, not an invented pre-fire delay. 647C90 first rebuilds
     * this update's basis; only subsequent updates lock, and +9D8 excludes it. */
    public int directionLockSourceUpdateForFunnelId(int funnelId) {
        int frame=CORPUS.directionLocks.get(modelPathForFunnelId(funnelId));
        return frame<0?-1:ArenaTimebase.animationEventFrameToSourceUpdates(frame,1);
    }
    public String rangedScriptFunction() { return CORPUS.rangedCallbacks.get(weaponId); }
    public static SourceFunnelActorProfile forWeapon(int weaponId) { return CORPUS.profiles.get(weaponId); }
    public static Map<Integer, SourceFunnelActorProfile> all() { return CORPUS.profiles; }
}
