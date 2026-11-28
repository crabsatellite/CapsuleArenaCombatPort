package dev.capsulearena.combat;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import dev.capsulearena.client.camera.*;

/**
 * One caller schedule derived from the literal Lua program and resolved ANI durations.
 * The server owns its elapsed update; client camera replays that same schedule, never
 * a separately started wall clock. Spatial predicates/global RNG remain explicit
 * source-adapter boundaries; every action PC/order must match the attributed carrier.
 */
public record SourceCinematicTimeline(SourceScriptAnimationGate gate, List<Integer> actionTicks20,
        List<Integer> actionSourceUpdates, int initialRemainingTicks20,
        List<ActionStart> actions, Set<Integer> invocationUpdates,
        int terminalUpdate, int finalAnimationEndUpdate,List<NodeCall> nodeCalls,List<TargetNodeCall> targetNodeCalls,
        List<SourceSpecialCameraScriptSession.TargetEffectInvocation> targetEffectCalls) {
    public record ActionStart(int index,int callPc,int sourceUpdate) {}
    public record NodeCall(int callPc,int sourceUpdate) {}
    public record TargetNodeCall(int callPc,int sourceUpdate,String api,String node) {}
    public record ClockSnapshot(long epoch,int sourceUpdate,int initialRemainingTicks20) {
        public String encode(){return epoch+":"+sourceUpdate+":"+initialRemainingTicks20;}
        public static ClockSnapshot decode(String value){
            if(value==null||value.isEmpty())return null;
            String[] parts=value.split(":",-1);
            if(parts.length!=3)throw new IllegalArgumentException("invalid cinematic clock");
            var s=new ClockSnapshot(Long.parseLong(parts[0]),Integer.parseInt(parts[1]),Integer.parseInt(parts[2]));
            if(s.epoch<=0||s.sourceUpdate<0||s.sourceUpdate>36000
                    ||s.initialRemainingTicks20<0||s.initialRemainingTicks20>1200)
                throw new IllegalArgumentException("cinematic clock outside bounds");
            return s;
        }
    }
    private record Key(SourceScriptAnimationGate gate,List<Integer> durations,int initial) {}
    private record ExactKey(SourceScriptAnimationGate gate,List<Integer> sourceUpdates,int initial) {}
    private static final Map<Key,SourceCinematicTimeline> CACHE=new ConcurrentHashMap<>();
    private static final Map<ExactKey,SourceCinematicTimeline> EXACT_CACHE=new ConcurrentHashMap<>();
    private static final SourceSpecialCameraStateMachine.NormalProfile NORMAL =
            new SourceSpecialCameraStateMachine.NormalProfile(100,300,40,1);

    /** Compatibility constructor for fixtures whose clock is explicitly in
     * Minecraft ticks. Exact runtime callers use the canonical constructor. */
    public SourceCinematicTimeline(SourceScriptAnimationGate gate,List<Integer> actionTicks20,
            int initialRemainingTicks20,List<ActionStart> actions,Set<Integer> invocationUpdates,
            int terminalUpdate,int finalAnimationEndUpdate,List<NodeCall> nodeCalls,
            List<TargetNodeCall> targetNodeCalls,
            List<SourceSpecialCameraScriptSession.TargetEffectInvocation> targetEffectCalls) {
        this(gate,actionTicks20,actionTicks20.stream().map(t->t*3).toList(),
                initialRemainingTicks20,actions,invocationUpdates,terminalUpdate,
                finalAnimationEndUpdate,nodeCalls,targetNodeCalls,targetEffectCalls);
    }

    public static boolean hasPreparation(SourceScriptAnimationGate gate,
            Map<String,String> animations,Map<String,Integer> frames) {
        if(gate==null||!gate.declared())return false;
        String first=gate.actions().getFirst().token();
        String base=first.startsWith("sp_melee")?"sp_melee":
                first.startsWith("sp_ranged")?"sp_ranged":"";
        String token=base+"_combo";
        return !base.isEmpty()&&animations.containsKey(token)&&frames.getOrDefault(token,0)>0;
    }

    public static SourceCinematicTimeline resolve(SourceScriptAnimationGate gate,
            Map<String,String> animations,Map<String,Integer> frames,Map<String,Integer> ticks,Map<String,Float> rates,
            int fallbackTicks,int initialRemainingTicks20) {
        // A missing native preparation handle has no proven completion-event
        // schedule. Retain the pre-existing compatibility path for those forms,
        // rather than crashing or inventing an ANI/timer/native-zero-handle rule.
        if(!hasPreparation(gate,animations,frames))return null;
        List<Integer> durations=gate.actions().stream().map(a->{
            int f=frames.getOrDefault(a.token(),0);
            float r=rates.getOrDefault(a.token(),1f);
            return f>0&&r>0&&Float.isFinite(r)?ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(f,r)
                    :Math.max(1,ticks.getOrDefault(a.token(),fallbackTicks));
        }).toList();
        return resolve(gate,durations,initialRemainingTicks20);
    }
    public static SourceCinematicTimeline resolve(SourceScriptAnimationGate gate,
            List<Integer> durations,int initialRemainingTicks20) {
        if(gate==null||!gate.declared()||SourceSpecialCameraRegistry.runtimeProgram(-1,gate)==null)return null;
        return CACHE.computeIfAbsent(new Key(gate,List.copyOf(durations),initialRemainingTicks20),
                key->compile(key.gate,key.durations,key.initial,false));
    }

    /**
     * Minecraft runtime adapter for one selected cinematic action at a time.
     * Every declared ChangeAnim receives an exact {@link SourceActionTiming}
     * source-update plan, including the selected-action STOPDELAY law. This is
     * not evidence for native whole-model or surviving multi-slot clock
     * ownership. Missing or ambiguous carrier identity fails closed instead of
     * mixing an exact message clock with a nominal callback clock.
     */
    public static SourceCinematicTimeline resolveMinecraftSelectedActionUpdates(
            SourceScriptAnimationGate gate,Map<String,String> animations,
            Map<String,Integer> frames,Map<String,Float> rates,
            Map<String,SourceActionTiming.Profile> actionControls,
            int initialRemainingTicks20) {
        if(!hasPreparation(gate,animations,frames))return null;
        if(SourceSpecialCameraRegistry.runtimeProgram(-1,gate)==null)return null;
        var profiles=resolveMinecraftSelectedActionProfiles(
                gate,animations,actionControls);
        List<Integer> sourceUpdates=new ArrayList<>(gate.actions().size());
        List<Integer> ticks20=new ArrayList<>(gate.actions().size());
        for(int i=0;i<gate.actions().size();i++) {
            var action=gate.actions().get(i);
            String animation=animations.get(action.token());
            int count=frames.getOrDefault(action.token(),0);
            if(count<=0)throw exactClockFailure(gate,action,animation,
                    "missing positive inclusive frame count");
            Float rate=rates.get(action.token());
            if(rate==null||!Float.isFinite(rate)||rate<=0)
                throw exactClockFailure(gate,action,animation,
                        "missing explicit positive playback rate");
            SourceActionTiming.Plan plan;
            try {
                plan=SourceActionTiming.resolve(
                        profiles.get(i),count,rate,true);
            } catch(RuntimeException error) {
                throw exactClockFailure(gate,action,animation,
                        "action plan failed: "+error.getClass().getSimpleName()
                                +": "+String.valueOf(error.getMessage()));
            }
            if(plan==null)throw exactClockFailure(gate,action,animation,
                    "selected-action plan did not resolve");
            sourceUpdates.add(plan.terminalSourceUpdate());
            ticks20.add(plan.durationTicks20());
        }
        var key=new ExactKey(gate,List.copyOf(sourceUpdates),
                initialRemainingTicks20);
        List<Integer> exactTicks=List.copyOf(ticks20);
        return EXACT_CACHE.computeIfAbsent(key,k->compileSourceUpdates(
                k.gate,exactTicks,k.sourceUpdates,k.initial,false,false));
    }

    /**
     * Package-visible so corpus tests can audit the exact carrier domain
     * without starting a game. Candidate models come only from already bound
     * exact profiles on this gate; no global name or ANI inference is allowed.
     */
    /**
     * The profile the executed timeline uses for one gate token: its bound profile when present,
     * otherwise the exact empty-control carrier action resolved among the gate's bound carriers
     * (as {@link #resolveMinecraftSelectedActionProfiles} does for the timeline itself). Null when
     * the gate does not resolve.
     */
    public static SourceActionTiming.Profile selectedActionProfile(SourceScriptAnimationGate gate,
            Map<String,String> animations,Map<String,SourceActionTiming.Profile> actionControls,String token) {
        if(token==null)return null;
        var bound=actionControls==null?null:actionControls.get(token);
        if(bound!=null||gate==null||!gate.declared())return bound;
        List<SourceActionTiming.Profile> profiles;
        try {
            profiles=resolveMinecraftSelectedActionProfiles(gate,animations==null?Map.of():animations,actionControls);
        } catch(IllegalStateException|IllegalArgumentException unresolved) {
            return null;
        }
        for(int i=0;i<gate.actions().size();i++)
            if(gate.actions().get(i).token().equals(token))return profiles.get(i);
        return null;
    }

    static List<SourceActionTiming.Profile> resolveMinecraftSelectedActionProfiles(
            SourceScriptAnimationGate gate,Map<String,String> animations,
            Map<String,SourceActionTiming.Profile> actionControls) {
        if(gate==null||!gate.declared())
            throw new IllegalArgumentException("undeclared cinematic action gate");
        Map<String,SourceActionTiming.Profile> controls=
                actionControls==null?Map.of():actionControls;
        Set<String> candidateModels=new TreeSet<>();
        for(var action:gate.actions()) {
            String animation=animations.get(action.token());
            var profile=controls.get(action.token());
            if(profile==null)continue;
            if(!action.name().equals(profile.action())
                    ||!Objects.equals(animation,profile.animation())
                    ||profile.model()==null||profile.model().isBlank())
                throw exactClockFailure(gate,action,animation,
                        "bound profile action, ANI, or model identity differs");
            candidateModels.add(profile.model());
        }
        List<SourceActionTiming.Profile> result=
                new ArrayList<>(gate.actions().size());
        for(var action:gate.actions()) {
            String animation=animations.get(action.token());
            if(animation==null||animation.isBlank())
                throw exactClockFailure(gate,action,animation,
                        "missing animation binding");
            var profile=controls.get(action.token());
            if(profile!=null) {
                result.add(profile);
                continue;
            }
            List<SourceActionTiming.Profile> matches=new ArrayList<>();
            for(String model:candidateModels) {
                var candidate=SourceActionControlRegistry.cinematicLiteral(
                        model,action.name(),animation);
                if(candidate!=null)matches.add(candidate);
            }
            if(matches.isEmpty())throw exactClockFailure(gate,action,animation,
                    "missing exact cinematic carrier; attributedModels="
                            +candidateModels);
            if(matches.size()!=1)throw exactClockFailure(gate,action,animation,
                    "ambiguous exact cinematic carrier; matchingModels="
                            +matches.stream().map(SourceActionTiming.Profile::model)
                                    .sorted().toList());
            result.add(matches.getFirst());
        }
        return List.copyOf(result);
    }

    private static IllegalStateException exactClockFailure(
            SourceScriptAnimationGate gate,SourceScriptAnimationGate.Action action,
            String animation,String detail) {
        return new IllegalStateException(
                "exact cinematic selected-action clock unavailable function="
                        +gate.function()+" token="+action.token()+" action="
                        +action.name()+" ANI="+String.valueOf(animation)
                        +" detail="+detail);
    }

    /** Public for corpus/oracle tests: validate both local branches against one schedule. */
    public static SourceCinematicTimeline compile(SourceScriptAnimationGate gate,
            List<Integer> durations,int initial,boolean targetLocal) {
        return compileRoles(gate,durations,initial,!targetLocal,targetLocal);
    }
    public static SourceCinematicTimeline compileRoles(SourceScriptAnimationGate gate,
            List<Integer> durations,int initial,boolean localPlayer,boolean targetLocal) {
        if(durations.size()!=gate.actions().size()||durations.stream().anyMatch(t->t<=0||t>1200)
                ||initial<0||initial>1200)throw new IllegalArgumentException("invalid cinematic ANI clock");
        return compileSourceUpdates(gate,List.copyOf(durations),
                durations.stream().map(t->t*3).toList(),initial,
                localPlayer,targetLocal);
    }
    private static SourceCinematicTimeline compileSourceUpdates(
            SourceScriptAnimationGate gate,List<Integer> ticks20,
            List<Integer> durationSourceUpdates,int initial,
            boolean localPlayer,boolean targetLocal) {
        if(ticks20.size()!=gate.actions().size()
                ||durationSourceUpdates.size()!=gate.actions().size()
                ||durationSourceUpdates.stream().anyMatch(t->t<=0||t>36000)
                ||initial<0||initial>1200)
            throw new IllegalArgumentException(
                    "invalid exact cinematic source-update clock");
        var program=SourceSpecialCameraRegistry.runtimeProgram(-1,gate);
        if(program==null)throw new IllegalArgumentException("missing exact cinematic program");
        var session=new SourceSpecialCameraScriptSession(program,NORMAL,localPlayer,targetLocal);
        List<ActionStart> actions=new ArrayList<>();
        List<NodeCall> nodeCalls=new ArrayList<>();
        List<TargetNodeCall> targetNodes=new ArrayList<>();
        List<SourceSpecialCameraScriptSession.TargetEffectInvocation> targetEffects=new ArrayList<>();
        Set<Integer> invokes=new LinkedHashSet<>();
        int remaining=initial*3;
        session.initializeNativeCallback((id,size)->0,0);
        invokes.add(0);
        remaining=recordActions(session,gate,durationSourceUpdates,
                actions,0,remaining);
        session.weaponNodeCallPcs().forEach(pc->nodeCalls.add(new NodeCall(pc,0)));
        recordTargetNodes(session,targetNodes,0);
        targetEffects.addAll(session.targetEffectInvocations());
        int update=0;
        while(session.callbackActive()&&update<36000) {
            update++;
            if(remaining>0)remaining--;
            var result=session.advanceNativeUpdate((id,size)->0,0,remaining==0);
            if(result!=null) {
                invokes.add(update);
                remaining=recordActions(session,gate,durationSourceUpdates,
                        actions,update,remaining);
                for(int pc:session.weaponNodeCallPcs())nodeCalls.add(new NodeCall(pc,update));
                recordTargetNodes(session,targetNodes,update);
                targetEffects.addAll(session.targetEffectInvocations());
            }
        }
        if(session.callbackActive()||actions.isEmpty())
            throw new IllegalStateException("cinematic caller did not terminate with attributed actions: "+gate.function());
        var last=actions.getLast();
        int end=last.sourceUpdate()+durationSourceUpdates.get(last.index());
        if(update-end!=15)
            throw new IllegalStateException("literal 250ms tail mismatch: "+gate.function()+" updates="+(update-end));
        return new SourceCinematicTimeline(gate,List.copyOf(ticks20),
                List.copyOf(durationSourceUpdates),initial,List.copyOf(actions),
                Collections.unmodifiableSet(invokes),update,end,
                List.copyOf(nodeCalls),List.copyOf(targetNodes),
                List.copyOf(targetEffects));
    }
    public List<SourceSpecialCameraScriptSession.TargetEffectInvocation> targetEffectsForRole(boolean local,boolean target){
        if(local&&!target)return targetEffectCalls;
        var session=new SourceSpecialCameraScriptSession(SourceSpecialCameraRegistry.runtimeProgram(-1,gate),NORMAL,local,target);
        var out=new ArrayList<SourceSpecialCameraScriptSession.TargetEffectInvocation>();
        session.initializeNativeCallback((id,size)->0,0);out.addAll(session.targetEffectInvocations());
        for(int update=1;update<=terminalUpdate;update++)if(session.advanceNativeUpdate((id,size)->0,0,admittedAt(update))!=null)out.addAll(session.targetEffectInvocations());
        return List.copyOf(out);
    }
    /** Separate B6C string owner; not CF4 trace override or D1C impact path. */
    public List<SourceSpecialCameraScriptSession.SpecialCallbackInvocation> specialCallbacksForRole(boolean local,boolean target){
        var session=new SourceSpecialCameraScriptSession(SourceSpecialCameraRegistry.runtimeProgram(-1,gate),NORMAL,local,target);
        var out=new ArrayList<SourceSpecialCameraScriptSession.SpecialCallbackInvocation>();
        session.initializeNativeCallback((id,size)->0,0);out.addAll(session.specialCallbackInvocations());
        for(int update=1;update<=terminalUpdate;update++)if(session.advanceNativeUpdate((id,size)->0,0,admittedAt(update))!=null)
            out.addAll(session.specialCallbackInvocations());
        return List.copyOf(out);
    }

    private static void recordTargetNodes(SourceSpecialCameraScriptSession session,List<TargetNodeCall> out,int update){
        for(var call:session.sceneInvocations())if(call.api().equals("AttachSpecialNode")||call.api().equals("DatachSpecialNode")){
            String node="";
            if(call.api().equals("AttachSpecialNode")){
                if(call.arguments().size()!=1||!(call.arguments().getFirst() instanceof String name))throw new IllegalStateException("nonliteral target node signature");
                node=name;
            }else if(!call.arguments().isEmpty())throw new IllegalStateException("target detach signature changed");
            out.add(new TargetNodeCall(call.pc(),update,call.api(),node));
        }
    }
    /** Last executed call, not an early prediction or synthetic special radius. */
    public TargetNodeCall targetNodeAt(int update){
        TargetNodeCall value=null;
        for(var call:targetNodeCalls){if(call.sourceUpdate()>update)break;value=call;}
        return value!=null&&value.api().equals("AttachSpecialNode")?value:null;
    }
    /** Scene-role calls on the same authoritative admission clock. A remote
     * viewport must not start its own ANI clock or replay local-only calls. */
    public List<TargetNodeCall> targetNodesForRole(boolean local,boolean target){
        if(local&&!target)return targetNodeCalls;
        var session=new SourceSpecialCameraScriptSession(SourceSpecialCameraRegistry.runtimeProgram(-1,gate),NORMAL,local,target);
        var out=new ArrayList<TargetNodeCall>();session.initializeNativeCallback((id,size)->0,0);recordTargetNodes(session,out,0);
        for(int update=1;update<=terminalUpdate;update++)if(session.advanceNativeUpdate((id,size)->0,0,admittedAt(update))!=null)recordTargetNodes(session,out,update);
        return List.copyOf(out);
    }

    private static int recordActions(SourceSpecialCameraScriptSession session,
            SourceScriptAnimationGate gate,List<Integer> durationSourceUpdates,
            List<ActionStart> actions,
            int update,int remaining) {
        for(int pc:session.actionCallPcs()) {
            int index=gate.actions().stream().filter(a->a.callPc()==pc).mapToInt(SourceScriptAnimationGate.Action::index)
                    .findFirst().orElse(-1);
            if(index<0||!actions.isEmpty()&&index<=actions.getLast().index())
                throw new IllegalStateException("cinematic ChangeAnim order/occurrence mismatch: "+gate.function()+" pc="+pc);
            actions.add(new ActionStart(index,pc,update));
            // Same-update ChangeAnim overwrites the handle without waiting.
            remaining=durationSourceUpdates.get(index);
        }
        return remaining;
    }

    public int firstActionUpdate(){return actions.getFirst().sourceUpdate();}
    public int durationTicks20(){return (terminalUpdate+2)/3;}
    public int actionIndexAt(int sourceUpdate){
        int index=-1;
        for(var a:actions){if(a.sourceUpdate()>sourceUpdate)break;index=a.index();}
        return index;
    }
    public int tailRemainingTicks20(int update){
        return update<finalAnimationEndUpdate?0:Math.max(0,(terminalUpdate-update+2)/3);
    }
    public boolean admittedAt(int update){return invocationUpdates.contains(update);}
}
