package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import java.util.HashSet;
import java.util.Set;

/** Server-authoritative target, path, impact, and recovery ledger for RangeType=8. */
public final class RushRuntime {
    public static final String SOURCE_MOTION_STATUS =
            "current-client-rush-paired-actions-source-bound";
    public static final int SOURCE_PREPARE_FRAME_COUNT = 61;
    public static final int SOURCE_RUSH_FRAME_COUNT = 241;
    public static final int SOURCE_FORWARD_FIRST_FRAME = 4;
    public static final int SOURCE_FORWARD_LAST_FRAME = 204;
    public static final int SOURCE_FORWARD_EVENT_COUNT = 201;
    public static final double SOURCE_FORWARD_DISTANCE_RAW = 14.0;
    public static final double SOURCE_UNITS_PER_MINECRAFT_BLOCK = 40.0;
    public static final double SOURCE_FORWARD_DISTANCE_BLOCKS =
            SOURCE_FORWARD_DISTANCE_RAW / SOURCE_UNITS_PER_MINECRAFT_BLOCK;
    public static final double SOURCE_FORWARD_TOTAL_BLOCKS =
            SOURCE_FORWARD_EVENT_COUNT * SOURCE_FORWARD_DISTANCE_BLOCKS;
    public static final double PROVISIONAL_APPROACH_SPEED = 0.9;
    public static final double PROVISIONAL_IMPACT_DISTANCE = 2.0;

    private record Assignment(int weapon, String model, String prepareAction,
                              String prepareAnimation, String comboAction, String comboAnimation) { }
    private static final java.util.Map<Integer, Assignment> ASSIGNMENTS = loadAssignments();

    /** Generated literal current unit/key-4 joins; never a historical ID whitelist. */
    public static boolean hasAuthenticatedClientMotion(int unitId, int weaponId) {
        var assignment = ASSIGNMENTS.get(unitId);
        return assignment != null && assignment.weapon() == weaponId;
    }

    public static boolean hasAuthenticatedActionCarrier(int unitId, int weaponId, String token,
                                                       SourceActionTiming.Profile control) {
        var assignment = ASSIGNMENTS.get(unitId);
        if (assignment == null || assignment.weapon() != weaponId || control == null
                || !assignment.model().equals(control.model())) return false;
        return switch (token) {
            case "sp_rush" -> assignment.prepareAction().equals(control.action())
                    && assignment.prepareAnimation().equals(control.animation());
            case "sp_rush_combo" -> assignment.comboAction().equals(control.action())
                    && assignment.comboAnimation().equals(control.animation());
            default -> false;
        };
    }

    private static java.util.Map<Integer, Assignment> loadAssignments() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(
                ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/rush_assignments.json"))) {
            if (stream == null) throw new IllegalStateException("missing source rush assignments");
            var root = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(
                    stream, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 1) throw new IllegalStateException("rush assignment schema drift");
            var result = new java.util.HashMap<Integer, Assignment>();
            for (var element : root.getAsJsonArray("assignments")) {
                var row = element.getAsJsonArray();
                if (row.size() != 7) throw new IllegalStateException("rush assignment tuple width");
                var value = new Assignment(row.get(1).getAsInt(), row.get(2).getAsString(),
                        row.get(3).getAsString(), row.get(4).getAsString(), row.get(5).getAsString(), row.get(6).getAsString());
                if (result.put(row.get(0).getAsInt(), value) != null)
                    throw new IllegalStateException("duplicate source rush assignment");
            }
            return java.util.Map.copyOf(result);
        } catch (Exception error) {
            throw new IllegalStateException("source rush assignments unavailable", error);
        }
    }

    /** Sum literal owner FORWARD events crossed in the half-open frame interval. */
    public static double sourceForwardBlocks(int previousFrame, int currentFrame) {
        if (currentFrame <= previousFrame) return 0.0;
        int first = Math.max(previousFrame + 1, SOURCE_FORWARD_FIRST_FRAME);
        int last = Math.min(currentFrame, SOURCE_FORWARD_LAST_FRAME);
        return last < first ? 0.0 : (last - first + 1) * SOURCE_FORWARD_DISTANCE_BLOCKS;
    }

    public enum Phase { IDLE, ACQUIRE, APPROACH, IMPACT, RECOVERY }

    private Phase phase = Phase.IDLE;
    private int sourceWeaponId = -1;
    private int targetId = -1;
    private int beginTick = -1;
    private int impactTick = -1;
    private int sourceMotionBeginTick = -1;
    private int sourceMotionFrame = -1;
    private double sourceHeadingX;
    private double sourceHeadingZ;
    private boolean sourceHeadingLatched;
    private Position startPosition = new Position(0.0, 0.0, 0.0);
    private boolean damageApplied;
    private final Set<Integer> damagedTargetIds = new HashSet<>();
    private final Set<Integer> pulseTargetIds=new HashSet<>();
    private SourceRushActionCursor sourceCursor;
    private int damagePulseCount,finishQueryCount,damageHitCount;

    public void begin(int sourceWeaponId, int currentTick,
                      double startX, double startY, double startZ) {
        this.sourceWeaponId = sourceWeaponId;
        this.beginTick = currentTick;
        this.impactTick = -1;
        this.sourceMotionBeginTick = -1;
        this.sourceMotionFrame = -1;
        this.sourceHeadingX = 0.0;
        this.sourceHeadingZ = 0.0;
        this.sourceHeadingLatched = false;
        this.startPosition = new Position(startX, startY, startZ);
        this.targetId = -1;
        this.damageApplied = false;
        this.damagedTargetIds.clear();
        pulseTargetIds.clear();sourceCursor=null;damagePulseCount=finishQueryCount=damageHitCount=0;
        this.phase = Phase.ACQUIRE;
    }

    public void lockTarget(int targetId) {
        this.targetId = targetId;
        this.phase = targetId >= 0 ? Phase.APPROACH : Phase.ACQUIRE;
    }

    public void impact(int currentTick) {
        this.impactTick = currentTick;
        this.damageApplied = true;
        this.phase = Phase.IMPACT;
    }

    public boolean hasDamageForTarget(int targetId) {
        return damagedTargetIds.contains(targetId);
    }

    public boolean markDamageForTarget(int targetId) {
        if (targetId < 0) return false;
        boolean added = damagedTargetIds.add(targetId);
        damageApplied |= added;
        return added;
    }
    public void beginDamagePulse(){damagePulseCount++;pulseTargetIds.clear();}
    public void beginFinishQuery(){finishQueryCount++;pulseTargetIds.clear();}
    public boolean admitPulseTarget(int id){return id>=0&&pulseTargetIds.add(id);}
    public int getDamagePulseCount(){return damagePulseCount;}
    public int getFinishQueryCount(){return finishQueryCount;}
    public void recordDamageHit(){damageHitCount++;}
    public int getDamageHitCount(){return damageHitCount;}

    public Set<Integer> getDamagedTargetIds() {
        return Set.copyOf(damagedTargetIds);
    }

    public void recover() { this.phase = Phase.RECOVERY; }

    /** Enter the authenticated 30 fps third-party owner-motion action. */
    public void beginSourceMotion(int currentTick) {
        sourceMotionBeginTick = currentTick;
        sourceMotionFrame = -1;
    }
    public void beginSourceMotion(int currentTick,SourceActionTiming.Plan plan){
        beginSourceMotion(currentTick);sourceCursor=new SourceRushActionCursor(plan);
    }
    public java.util.List<SourceRushActionCursor.Step> advanceSourceClock(){
        if(sourceCursor==null)throw new IllegalStateException("rush source clock not entered");
        var result=sourceCursor.advanceMinecraftTick();
        if(!result.isEmpty())sourceMotionFrame=(int)result.getLast().frame();
        return result;
    }
    public int getSourceUpdate(){return sourceCursor==null?-1:sourceCursor.sourceUpdate();}

    /** Latch the pre-combo facing adapter used by local-axis OBS FORWARD events. */
    public boolean latchSourceHeading(double x, double z) {
        double length = Math.hypot(x, z);
        if (!Double.isFinite(length) || length <= 1.0E-12) return false;
        sourceHeadingX = x / length;
        sourceHeadingZ = z / length;
        sourceHeadingLatched = true;
        return true;
    }

    /** Advance the 30 fps source frame clock on a 20 TPS authoritative server. */
    public double advanceSourceMotion(int currentTick) {
        if (sourceMotionBeginTick < 0 || currentTick < sourceMotionBeginTick) return 0.0;
        int elapsedTicks = currentTick - sourceMotionBeginTick;
        int nextFrame = Math.min(SOURCE_FORWARD_LAST_FRAME, elapsedTicks * 3 / 2);
        double blocks = sourceForwardBlocks(sourceMotionFrame, nextFrame);
        sourceMotionFrame = Math.max(sourceMotionFrame, nextFrame);
        return blocks;
    }

    public void clear() {
        phase = Phase.IDLE;
        sourceWeaponId = -1;
        targetId = -1;
        beginTick = -1;
        impactTick = -1;
        sourceMotionBeginTick = -1;
        sourceMotionFrame = -1;
        sourceHeadingX = 0.0;
        sourceHeadingZ = 0.0;
        sourceHeadingLatched = false;
        startPosition = new Position(0.0, 0.0, 0.0);
        damageApplied = false;
        damagedTargetIds.clear();
        pulseTargetIds.clear();sourceCursor=null;
    }

    public Phase getPhase() { return phase; }
    public int getSourceWeaponId() { return sourceWeaponId; }
    public int getTargetId() { return targetId; }
    public int getBeginTick() { return beginTick; }
    public int getImpactTick() { return impactTick; }
    public int getSourceMotionBeginTick() { return sourceMotionBeginTick; }
    public int getSourceMotionFrame() { return sourceMotionFrame; }
    public boolean isSourceHeadingLatched() { return sourceHeadingLatched; }
    public double getSourceHeadingX() { return sourceHeadingX; }
    public double getSourceHeadingZ() { return sourceHeadingZ; }
    public Position getStartPosition() { return startPosition; }
    public boolean isDamageApplied() { return damageApplied; }

    public record Position(double x, double y, double z) {}
}
