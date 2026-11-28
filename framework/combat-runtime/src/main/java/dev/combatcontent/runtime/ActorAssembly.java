package dev.combatcontent.runtime;

import dev.combatcontent.bridge.*;
import dev.combatcontent.kernel.SampledActionClock;
import dev.combatcontent.kernel.ReactionTimeline;
import dev.combatcontent.protocol.*;
import java.util.*;

/** Immutable resolved assembly; capability resolution happens before any live owner is installed. */
public final class ActorAssembly {
    public static final ContentId LINEAR=new ContentId("core:linear_projectile"),GUIDED=new ContentId("core:angular_guided_projectile"),MELEE=new ContentId("core:melee_contact"),FLAT=new ContentId("core:flat_damage");
    private final FolderPack pack;
    private final AssemblyDocument assembly;
    private final ActorDocument actor;
    private final PresentationDocument presentation;
    private final ModelDocument model;
    private final ModelRigDocument modelRig;
    private final HudLayout hud;
    private final List<WeaponDocument> weapons;
    private final List<SampledActionClock.Definition<ActionDocument.Control>> clocks;
    private final Set<String> allNodes;
    private final Map<String,ReactionTimeline.Definition<ActionDocument.Control>> reactions;
    public ActorAssembly(FolderPack pack,ContentId id,Set<ContentId> handlers,Set<ContentId> damageRules) {
        this.pack=Objects.requireNonNull(pack);assembly=Objects.requireNonNull(pack.assemblies().get(id),"assembly absent");assembly.bind(pack);
        actor=pack.actors().get(assembly.actor());presentation=pack.presentations().get(assembly.presentation());model=pack.models().get(presentation.model());
        modelRig=assembly.modelEvaluation()==null?null:pack.modelRigs().get(assembly.modelEvaluation().rig());if(modelRig!=null)new DeclaredModelPose(modelRig);
        if(presentation.hud()!=null){var document=pack.huds().get(presentation.hud());ActorHudInputs.validate(document);if(document.world()!=null&&!presentation.sockets().containsKey(document.world().socket()))throw new IllegalArgumentException("world HUD socket absent");hud=new HudLayout(document,pack.textures());}else hud=null;
        if(actor.motion().secondsPerStep()!=.05||assembly.weapons().size()>9)throw new IllegalArgumentException("unsupported host step/slot domain");
        allNodes=new HashSet<>();model.nodes().forEach(n->allNodes.add(n.id()));
        var inputs=new ArrayList<WeaponDocument>();var definitions=new ArrayList<SampledActionClock.Definition<ActionDocument.Control>>();
        for(var binding:assembly.weapons()) {
            if(binding.feedback()!=null){var ids=new ArrayList<>(binding.feedback().release());ids.addAll(binding.feedback().admittedImpact());for(var effect:ids)if(new FeedbackProgram(pack,effect).secondsPerStep()!=actor.motion().secondsPerStep())throw new IllegalArgumentException("feedback clock differs from authoritative host step");}
            if(!handlers.contains(binding.handler())||!damageRules.contains(binding.damageRule()))throw new IllegalArgumentException("unregistered assembly capability");
            if((binding.handler().equals(LINEAR)||binding.handler().equals(GUIDED))&&(binding.projectileModel()==null||binding.projectileSpeed()<=0))throw new IllegalArgumentException("projectile delivery requires authored model/speed");
            if(binding.handler().equals(GUIDED)!=(binding.guidance()!=null))throw new IllegalArgumentException("guidance must bind exactly its registered handler");
            if(binding.guidance()!=null&&binding.guidance().target().acquisitionRangeBlocks()>96)throw new IllegalArgumentException("standard target acquisition supports at most96blocks");
            var weapon=pack.weapons().get(actor.weapons().get(binding.role()));var action=pack.actions().get(binding.action());
            if(weapon.secondsPerStep()!=actor.motion().secondsPerStep()||weapon.chainLength()!=1||Float.floatToIntBits(action.timing().secondsPerStep())!=Float.floatToIntBits((float)actor.motion().secondsPerStep()))throw new IllegalArgumentException("unsupported weapon/clock time or chain");
            var trailSignals=new HashSet<ContentId>();for(var trail:binding.trailBindings()){
                if(trail.playSignal().equals(binding.signal())||trail.stopSignal().equals(binding.signal()))throw new IllegalArgumentException("ribbon controls cannot be a delivery signal");trailSignals.add(trail.playSignal());trailSignals.add(trail.stopSignal());boolean play=false,started=false,stopped=false;
                for(var c:action.controls())if(c instanceof ActionDocument.Signal s&&c.frame()<=action.terminalFrame()){if(s.event().equals(trail.playSignal())){play=true;started=true;}else if(s.event().equals(trail.stopSignal())){play=false;stopped=true;}}
                if(!started||!stopped||play)throw new IllegalArgumentException("ribbon requires reachable play then final stop within its action");
            }
            for(var control:action.controls())if(control instanceof ActionDocument.Signal signal&&(!signal.event().equals(binding.signal())&&!trailSignals.contains(signal.event())||!signal.parameters().isEmpty()))throw new IllegalArgumentException("unbound action signal/parameters");
            if(action.controls().stream().noneMatch(c->c instanceof ActionDocument.Signal s&&s.event().equals(binding.signal())&&c.frame()<=action.terminalFrame()))throw new IllegalArgumentException("delivery action has no reachable declared signal");
            inputs.add(weapon);definitions.add(ActionClockDocuments.definition(action));
        }
        for(var action:presentation.actions())if(!pack.animations().get(action.animation()).markers().isEmpty())throw new IllegalArgumentException("animation markers require an explicit registered consumer");
        weapons=List.copyOf(inputs);clocks=List.copyOf(definitions);
        var resolved=new TreeMap<String,ReactionTimeline.Definition<ActionDocument.Control>>();Integer tail=null;
        if(assembly.combat()!=null)for(var entry:assembly.combat().reactions().entrySet()){
            var b=entry.getValue();var reaction=pack.reactions().get(b.reaction());var action=pack.actions().get(reaction.action());
            if(b.interruption().equals("retain_status")&&b.retention()==null||b.updatesPerStep()!=assembly.locomotion().substeps()||Float.floatToIntBits(action.timing().secondsPerStep())!=Float.floatToIntBits((float)(actor.motion().secondsPerStep()/b.updatesPerStep()))||presentation.action(b.pose()).loop()||!Set.of("hurt","falling","held","getup").containsAll(b.posePhases()))throw new IllegalArgumentException("unsupported reaction interruption/cadence/pose projection");
            for(var c:action.controls())if(!(c instanceof ActionDocument.Rate)&&!(c instanceof ActionDocument.Signal s&&s.event().equals(reaction.pauseSignal())&&s.parameters().isEmpty()))throw new IllegalArgumentException("unhandled reaction action instruction");
            if(tail!=null&&tail!=reaction.tailSteps())throw new IllegalArgumentException("one actor status clock requires one declared tail duration");tail=reaction.tailSteps();
            var definition=ReactionDocuments.definition(reaction,action);var probe=new ReactionTimeline.Clock<>(definition,b.knockdown());
            for(int step=0;step<12000&&probe.sample().stage()!=ReactionTimeline.Stage.DONE;step++)for(int sub=0;sub<b.updatesPerStep();sub++)probe.advance(false,b.knockdown());
            if(probe.sample().stage()!=ReactionTimeline.Stage.DONE)throw new IllegalArgumentException("reaction exceeds registered 12000-step budget");resolved.put(entry.getKey(),definition);
        }
        reactions=Collections.unmodifiableMap(resolved);
    }
    public static ActorAssembly standard(FolderPack pack,ContentId id){return new ActorAssembly(pack,id,Set.of(LINEAR,GUIDED,MELEE),Set.of(FLAT));}
    public FolderPack pack(){return pack;}
    public AssemblyDocument document(){return assembly;}
    public ActorDocument actor(){return actor;}
    public ModelDocument model(){return model;}
    public MaterialProgramDocument materialProgram(){return presentation.materialProgram()==null?null:pack.materialPrograms().get(presentation.materialProgram());}
    public SkinDocument skin(){return presentation.skin()==null?null:pack.skins().get(presentation.skin());}
    public MorphDocument morph(){return presentation.morph()==null?null:pack.morphs().get(presentation.morph());}
    public ModelRigDocument modelRig(){return modelRig;}
    public HudLayout hud(){return hud;}
    public List<WeaponDocument> weapons(){return weapons;}
    public SampledActionClock.Definition<ActionDocument.Control> clock(int slot){return clocks.get(slot);}
    public ReactionTimeline.Definition<ActionDocument.Control> reactionClock(String role){return Objects.requireNonNull(reactions.get(role),"reaction role absent");}
    public CombatProfile.Binding reactionBinding(String role){if(assembly.combat()==null)throw new IllegalArgumentException("actor has no reaction bindings");var b=assembly.combat().reactions().get(role);if(b==null)throw new IllegalArgumentException("target reaction role absent");return b;}
    public Integer reactionTail(){return reactions.isEmpty()?null:reactions.values().iterator().next().tailSteps();}
    public int initialWeapon(){for(int i=0;i<assembly.weapons().size();i++)if(assembly.weapons().get(i).role().equals(assembly.defaultWeapon()))return i;return -1;}
    public record Appearance(PoseSampler.Pose pose,Set<String> hidden,Map<String,List<Float>> sockets,List<Float> morphWeights) {
        public Appearance{hidden=Set.copyOf(hidden);sockets=Map.copyOf(sockets);morphWeights=morphWeights==null?List.of():List.copyOf(morphWeights);}
    }
    public record LocalAppearance(PoseSampler.LocalPose pose,Set<String> hidden){public LocalAppearance{hidden=Set.copyOf(hidden);}}
    private record Layers(List<PoseSampler.Layer> values,Set<String> hidden){}
    public LocalAppearance localTransitionAppearance(String action,double seconds){
        if(!Double.isFinite(seconds)||seconds<0)throw new IllegalArgumentException("invalid transition sample");var binding=presentation.action(action);var clip=pack.animations().get(binding.animation());
        return new LocalAppearance(PoseSampler.localLayers(model,List.of(new PoseSampler.Layer(clip,Math.min(seconds*clip.ticksPerSecond(),clip.sampleDuration()),allNodes))),Set.copyOf(binding.hiddenMeshes()));
    }
    public LocalAppearance localAppearance(ActorExecution.View view,double partialSteps,double stepOffset,double reactionPartial){var selected=layers(view,partialSteps,stepOffset,reactionPartial);return new LocalAppearance(PoseSampler.localLayers(model,selected.values()),selected.hidden());}
    public Appearance transitionAppearance(String action,double seconds){
        if(!Double.isFinite(seconds)||seconds<0)throw new IllegalArgumentException("invalid transition sample");
        var binding=presentation.action(action);var clip=pack.animations().get(binding.animation());var pose=PoseSampler.sample(model,clip,Math.min(seconds*clip.ticksPerSecond(),clip.sampleDuration()));
        var sockets=new TreeMap<String,List<Float>>();presentation.sockets().forEach((role,socket)->sockets.put(role,pose.sockets().get(socket)));return new Appearance(pose,Set.copyOf(binding.hiddenMeshes()),sockets,morphWeights(0));
    }
    public Appearance appearance(ActorExecution.View view,double partialSteps) {
        var selected=layers(view,partialSteps,0,partialSteps);var pose=PoseSampler.sampleLayers(model,selected.values());var sockets=new TreeMap<String,List<Float>>();presentation.sockets().forEach((role,socket)->sockets.put(role,pose.sockets().get(socket)));
        return new Appearance(pose,selected.hidden(),sockets,morphWeights(view,partialSteps));
    }
    Appearance committedAppearance(PoseSampler.Pose pose,Set<String> hidden,List<Float> morphWeights){var sockets=new TreeMap<String,List<Float>>();presentation.sockets().forEach((role,socket)->sockets.put(role,pose.sockets().get(socket)));return new Appearance(pose,hidden,sockets,morphWeights);}
    private List<Float> morphWeights(double phase){var value=morph();return value==null?List.of():value.weights(Math.clamp(phase,0,1));}
    List<Float> morphWeights(ActorExecution.View view,double partial){if(morph()==null)return List.of();double phase=0;if(view.action()!=null){phase=view.action().frame()/Math.max(1,clock(view.actionWeapon()).terminalFrame());}else{var clip=pack.animations().get(presentation.action(view.locomotion()==2?assembly.boost():view.locomotion()==1?assembly.moving():assembly.idle()).animation());phase=((view.step()-view.locomotionStart()+partial)*actor.motion().secondsPerStep()*clip.ticksPerSecond()*actor.motion().animationRate())/Math.max(1,clip.sampleDuration());}return morphWeights(phase-Math.floor(phase));}
    private Layers layers(ActorExecution.View view,double partialSteps,double stepOffset,double reactionPartial) {
        if(!Double.isFinite(partialSteps)||partialSteps<0||partialSteps>1)throw new IllegalArgumentException("one-step render projection required");
        String locomotion=view.locomotion()==2?assembly.boost():view.locomotion()==1?assembly.moving():assembly.idle();
        var loco=presentation.action(locomotion);var clip=pack.animations().get(loco.animation());
        double time=view.step()-view.locomotionStart()+partialSteps+stepOffset;if(stepOffset!=0)time=Math.max(0,time);
        double tick=time*actor.motion().secondsPerStep()*clip.ticksPerSecond()*actor.motion().animationRate();
        tick=loco.loop()?tick%clip.sampleDuration():Math.min(tick,clip.sampleDuration());
        var layers=new ArrayList<PoseSampler.Layer>();layers.add(new PoseSampler.Layer(clip,tick,allNodes));var hidden=new HashSet<>(loco.hiddenMeshes());
        int equipment=view.actionWeapon()>=0?view.actionWeapon():view.selected();
        if(equipment>=0)hidden.addAll(assembly.weapons().get(equipment).hiddenMeshes());
        if(view.actionWeapon()>=0&&view.action()!=null){
            var binding=assembly.weapons().get(view.actionWeapon());var visual=presentation.action(binding.pose());var overlay=pack.animations().get(visual.animation());
            double frame=SampledActionClock.project(clock(view.actionWeapon()),view.action(),partialSteps).frame();
            double at=frame/clock(view.actionWeapon()).timing().framesPerSecond()*overlay.ticksPerSecond();
            layers.add(new PoseSampler.Layer(overlay,Math.min(at,overlay.sampleDuration()),Set.copyOf(binding.nodes())));hidden.addAll(visual.hiddenMeshes());
        }
        var r=view.combat()==null?null:view.combat().reaction();
        if(r!=null&&r.assembly().equals(assembly.id().value())){
            var b=reactionBinding(r.role());String phase=r.state().stage().name().toLowerCase(Locale.ROOT);
            if(b.posePhases().contains(phase)){
                var visual=presentation.action(b.pose());var overlay=pack.animations().get(visual.animation());var definition=reactionClock(r.role());
                boolean statusActive=b.retention()==null?b.knockdown():view.combat().status()!=null;float frame=ReactionTimeline.projectFrame(definition,r.state(),reactionPartial*b.updatesPerStep(),statusActive);double at=frame/definition.action().timing().framesPerSecond()*overlay.ticksPerSecond();
                layers.add(new PoseSampler.Layer(overlay,Math.min(at,overlay.sampleDuration()),Set.copyOf(b.nodes())));hidden.addAll(visual.hiddenMeshes());
            }
        }
        return new Layers(List.copyOf(layers),Set.copyOf(hidden));
    }
}
