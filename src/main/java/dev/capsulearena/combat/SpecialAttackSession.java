package dev.capsulearena.combat;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Mutable server-side ledger for one fatal/special action.
 *
 * <p>This deliberately stores entity IDs and anchor positions instead of
 * concrete entity references.  The owning runtime bridge resolves IDs in its
 * current level each tick, so removed entities cannot be retained accidentally.
 * The 12-target ceiling is literal control-flow evidence from the original
 * SpecialRangedAttack/Combo arrays; durations and Minecraft-space volumes remain
 * declared adapters until original-client differential traces close them.</p>
 */
public final class SpecialAttackSession {
    public static final int MAX_RANGED_TARGETS = SourceSpecialControlRuntime.MAX_TARGETS;

    public record Anchor(double x, double y, double z) {}

    private SpecialAttackFamily family = SpecialAttackFamily.NONE;
    private SpecialAttackPhase phase = SpecialAttackPhase.IDLE;
    private int sourceWeaponId = -1;
    private int startedTick = -1;
    private int phaseStartedTick = -1;
    private int primaryTargetId = -1;
    private Anchor rangedCapturePoint;
    private final LinkedHashMap<Integer, Anchor> controlledTargetAnchors = new LinkedHashMap<>();
    private final LinkedHashSet<Integer> affectedTargetIds = new LinkedHashSet<>();
    // Explicit MC damage-amount adapter. Capture is control-only; the source
    // message5 final packet submits these reports once, not at session end.
    private final LinkedHashMap<Integer, Float> pendingCinematicDamage = new LinkedHashMap<>();
    private boolean cinematicFinalSubmitted;
    private int cinematicFinalSourceUpdate = -1;
    private int cinematicFinalAcceptedTargets;

    public void begin(SpecialAttackFamily family, int sourceWeaponId, int currentTick,
                      SpecialAttackPhase initialPhase) {
        this.family = family != null ? family : SpecialAttackFamily.UNRESOLVED;
        this.sourceWeaponId = sourceWeaponId;
        this.startedTick = currentTick;
        this.primaryTargetId = -1;
        rangedCapturePoint=null;
        this.controlledTargetAnchors.clear();
        this.affectedTargetIds.clear();
        pendingCinematicDamage.clear();
        cinematicFinalSubmitted=false;
        cinematicFinalSourceUpdate=-1;
        cinematicFinalAcceptedTargets=0;
        transitionTo(initialPhase, currentTick);
    }

    public void end(int currentTick) {
        controlledTargetAnchors.clear();
        pendingCinematicDamage.clear();
        transitionTo(SpecialAttackPhase.RECOVERY, currentTick);
    }

    public void clear() {
        family = SpecialAttackFamily.NONE;
        phase = SpecialAttackPhase.IDLE;
        sourceWeaponId = -1;
        startedTick = -1;
        phaseStartedTick = -1;
        primaryTargetId = -1;
        rangedCapturePoint=null;
        controlledTargetAnchors.clear();
        affectedTargetIds.clear();
        pendingCinematicDamage.clear();
        // Last-submission telemetry survives recovery/cleanup; only begin()
        // opens a new epoch and resets it. This is not an active target lock.
    }

    public void transitionTo(SpecialAttackPhase next, int currentTick) {
        phase = next != null ? next : SpecialAttackPhase.IDLE;
        phaseStartedTick = currentTick;
    }

    public void setPrimaryTargetId(int entityId) {
        primaryTargetId = entityId;
    }
    /**6C1610 A54 is the admitted packet impact point, not a later victim bone. */
    public void setRangedCapturePoint(Anchor point){
        if(point==null||!Double.isFinite(point.x())||!Double.isFinite(point.y())||!Double.isFinite(point.z()))throw new IllegalArgumentException("finite capture point required");
        rangedCapturePoint=point;
    }
    public Anchor getRangedCapturePoint(){return rangedCapturePoint;}

    public boolean addControlledTarget(int entityId, Anchor anchor) {
        if (entityId < 0 || anchor == null) return false;
        if (!controlledTargetAnchors.containsKey(entityId)
                && controlledTargetAnchors.size() >= MAX_RANGED_TARGETS) {
            return false;
        }
        controlledTargetAnchors.put(entityId, anchor);
        return true;
    }

    public boolean addAffectedTarget(int entityId) {
        if (entityId < 0) return false;
        if (!affectedTargetIds.contains(entityId)
                && affectedTargetIds.size() >= MAX_RANGED_TARGETS) return false;
        return affectedTargetIds.add(entityId);
    }

    public void retainCinematicDamage(int entityId,float damage) {
        if(cinematicFinalSubmitted || !affectedTargetIds.contains(entityId)
                || !Float.isFinite(damage) || damage<0)
            throw new IllegalArgumentException("invalid cinematic damage report");
        if(pendingCinematicDamage.putIfAbsent(entityId,damage)!=null)
            throw new IllegalStateException("capture cannot overwrite an existing damage report");
    }

    /** Latch before calling damage consumers, which can re-enter on death. */
    public boolean submitCinematicFinal(int sourceUpdate) {
        if(sourceUpdate<0 || phase!=SpecialAttackPhase.CINEMATIC || cinematicFinalSubmitted)return false;
        cinematicFinalSubmitted=true;
        cinematicFinalSourceUpdate=sourceUpdate;
        return true;
    }
    public Map<Integer,Float> getPendingCinematicDamage(){return Collections.unmodifiableMap(pendingCinematicDamage);}
    public boolean isCinematicFinalSubmitted(){return cinematicFinalSubmitted;}
    public int getCinematicFinalSourceUpdate(){return cinematicFinalSourceUpdate;}
    public int getCinematicFinalAcceptedTargets(){return cinematicFinalAcceptedTargets;}
    public void recordCinematicFinalAcceptedTarget(){cinematicFinalAcceptedTargets++;}

    public SpecialAttackFamily getFamily() { return family; }
    public SpecialAttackPhase getPhase() { return phase; }
    public int getSourceWeaponId() { return sourceWeaponId; }
    public int getStartedTick() { return startedTick; }
    public int getPhaseStartedTick() { return phaseStartedTick; }
    public int getPrimaryTargetId() { return primaryTargetId; }
    public int getControlledTargetCount() { return controlledTargetAnchors.size(); }
    public int getAffectedTargetCount() { return affectedTargetIds.size(); }
    public boolean affectedTarget(int entityId) { return affectedTargetIds.contains(entityId); }
    public Set<Integer> getAffectedTargetIds() {
        return Collections.unmodifiableSet(affectedTargetIds);
    }
    public boolean controlsTarget(int entityId) { return controlledTargetAnchors.containsKey(entityId); }
    public void clearControlledTargets(){controlledTargetAnchors.clear();}
    public Map<Integer, Anchor> getControlledTargetAnchors() {
        return Collections.unmodifiableMap(controlledTargetAnchors);
    }
}
