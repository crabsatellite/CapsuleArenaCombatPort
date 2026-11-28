package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import dev.combatcontent.bridge.ActionClockDocuments;
import dev.combatcontent.kernel.SampledActionClock;
import java.util.*;

/** One immutable definition generation: plain assembly or explicit directed forms. */
public final class ActorProgram {
    private final ContentId id;
    private final FormSetDocument graph;
    private final Map<String,ActorAssembly> forms;
    private final Map<String,SampledActionClock.Definition<ActionDocument.Control>> clocks;
    private final Map<String,ActorTrails.Resource> trailResources;
    private ActorProgram(ActorAssembly assembly){id=assembly.document().id();graph=null;forms=Map.of("",assembly);clocks=Map.of();checkModelBudget();trailResources=ActorTrails.resources(this);}
    public ActorProgram(FolderPack pack,ContentId id){
        this.id=Objects.requireNonNull(id);graph=Objects.requireNonNull(pack.formSets().get(id),"form set absent");var resolved=new TreeMap<String,ActorAssembly>();
        if(graph.forms().size()>16)throw new IllegalArgumentException("registered host supports at most sixteen forms");
        graph.forms().forEach((name,assembly)->resolved.put(name,ActorAssembly.standard(pack,assembly)));forms=Collections.unmodifiableMap(resolved);var definitions=new TreeMap<String,SampledActionClock.Definition<ActionDocument.Control>>();
        for(var edge:graph.edges()){
            var action=pack.actions().get(edge.clock());
            if(action.terminalFrame()<1||Float.floatToIntBits(action.timing().secondsPerStep())!=Float.floatToIntBits((float)(initial().actor().motion().secondsPerStep()/edge.clockAdvancesPerStep()))||action.controls().stream().anyMatch(c->!(c instanceof ActionDocument.Rate)))throw new IllegalArgumentException("unsupported form clock/time/consumer");
            var definition=ActionClockDocuments.definition(action);var probe=new SampledActionClock<>(definition,edge.initialRate());
            for(int step=0;step<12000&&!probe.terminal();step++)for(int sub=0;sub<edge.clockAdvancesPerStep()&&!probe.terminal();sub++)probe.advance();
            if(!probe.terminal())throw new IllegalArgumentException("form clock exceeds registered 12000-step budget");definitions.put(edge.id(),definition);
        }clocks=Collections.unmodifiableMap(definitions);
        Integer tail=null,cadence=null;for(var assembly:forms.values())if(assembly.reactionTail()!=null){if(tail!=null&&!tail.equals(assembly.reactionTail()))throw new IllegalArgumentException("forms must share the declared status duration");tail=assembly.reactionTail();cadence=assembly.document().locomotion().substeps();}
        if(cadence!=null)for(var assembly:forms.values())if(assembly.document().locomotion().substeps()!=cadence)throw new IllegalArgumentException("reactive program requires coherent motion/status cadence across forms");
        checkModelBudget();
        trailResources=ActorTrails.resources(this);
    }
    public static ActorProgram single(ActorAssembly assembly){return new ActorProgram(Objects.requireNonNull(assembly));}
    public ContentId id(){return id;}
    public boolean directed(){return graph!=null;}
    public String initialForm(){return graph==null?"":graph.initial();}
    public ActorAssembly initial(){return forms.get(initialForm());}
    public Map<String,ActorAssembly> forms(){return forms;}
    public boolean supportsCombat(){return forms.values().stream().anyMatch(a->a.document().combat()!=null);}
    public boolean supportsModelPoses(){return forms.values().stream().anyMatch(a->a.modelRig()!=null);}
    public Map<String,ActorTrails.Resource> trailResources(){return trailResources;}
    private void checkModelBudget(){long count=forms.values().stream().filter(a->a.modelRig()!=null).mapToLong(a->a.modelRig().nodes().size()).sum();if(count>4096)throw new IllegalArgumentException("actor model history exceeds 4096-node aggregate transport budget");}
    public boolean supportsRetainedStatus(){return forms.values().stream().filter(a->a.document().combat()!=null).flatMap(a->a.document().combat().reactions().values().stream()).anyMatch(b->b.retention()!=null);}
    public ActorAssembly assembly(String id){return forms.values().stream().filter(a->a.document().id().value().equals(id)).findFirst().orElseThrow(()->new IllegalArgumentException("latched assembly absent from program"));}
    public ActorAssembly form(String name){var found=forms.get(name);if(found==null)throw new IllegalArgumentException("form absent from this generation");return found;}
    public ActorAssembly active(ActorExecution.View view){if(directed()!=(view.forms()!=null))throw new IllegalArgumentException("view/program form domain differs");return form(view.forms()==null?initialForm():view.forms().form());}
    public FormSetDocument.Edge edge(String id){return graph==null?null:graph.edges().stream().filter(e->e.id().equals(id)).findFirst().orElse(null);}
    public FormSetDocument.Edge requested(String from,String trigger){return graph==null?null:graph.edges().stream().filter(e->e.from().equals(from)&&e.trigger().equals(trigger)).findFirst().orElse(null);}
    public SampledActionClock.Definition<ActionDocument.Control> clock(String edge){return Objects.requireNonNull(clocks.get(edge),"form clock absent");}
    public int clockAdvances(String edge){return Objects.requireNonNull(edge(edge),"edge absent").clockAdvancesPerStep();}
    public ActorAssembly visual(ActorExecution.View view){var state=view.forms();var edge=state==null||state.edge().isEmpty()?null:edge(state.edge());return edge==null?active(view):form(edge.visual());}
    String visualForm(ActorExecution.View view){var state=view.forms();var edge=state==null||state.edge().isEmpty()?null:edge(state.edge());return edge==null?(state==null?initialForm():state.form()):edge.visual();}
    ActorAssembly.LocalAppearance localAppearance(ActorExecution.View view,double partial,double stepOffset,double reactionPartial){
        validateAppearance(view,partial);var state=view.forms();if(state==null||state.edge().isEmpty())return active(view).localAppearance(view,partial,stepOffset,reactionPartial);
        var edge=Objects.requireNonNull(edge(state.edge()),"latched edge absent");double frame=SampledActionClock.project(clock(edge.id()),state.transition(),partial*edge.clockAdvancesPerStep()).frame();return visual(view).localTransitionAppearance(edge.pose(),frame/clock(edge.id()).timing().framesPerSecond());
    }
    private void validateAppearance(ActorExecution.View view,double partial){
        if(!Double.isFinite(partial)||partial<0||partial>1)throw new IllegalArgumentException("one-host-step render projection required");
        var r=view.combat()==null?null:view.combat().reaction();if(r!=null){var origin=assembly(r.assembly());var binding=origin.reactionBinding(r.role());if(binding.posePhases().contains(r.state().stage().name().toLowerCase(Locale.ROOT))&&!origin.document().id().equals(visual(view).document().id()))throw new IllegalArgumentException("reaction pose cannot bind a different visual assembly");}
    }
    public ActorAssembly.Appearance appearance(ActorExecution.View view,double partial){
        validateAppearance(view,partial);if(visual(view).modelRig()!=null)return ActorModelPoses.appearance(this,view,partial);
        var state=view.forms();if(state==null||state.edge().isEmpty())return active(view).appearance(view,partial);
        var edge=Objects.requireNonNull(edge(state.edge()),"latched edge absent");double frame=SampledActionClock.project(clock(edge.id()),state.transition(),partial*edge.clockAdvancesPerStep()).frame();
        return visual(view).transitionAppearance(edge.pose(),frame/clock(edge.id()).timing().framesPerSecond());
    }
}
