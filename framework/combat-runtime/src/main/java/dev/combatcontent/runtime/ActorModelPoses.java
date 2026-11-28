package dev.combatcontent.runtime;

import java.util.*;

/** Actor-owned form-local histories. Complete batches publish once; draw projections use temporary copies. */
final class ActorModelPoses {
    private final ActorProgram program;
    private final Map<String,DeclaredModelPose> models=new TreeMap<>();
    private Map<String,DeclaredModelPose.Snapshot> snapshot;
    ActorModelPoses(ActorProgram program){this.program=program;program.forms().forEach((name,assembly)->{if(assembly.modelRig()!=null)models.put(name,new DeclaredModelPose(assembly.modelRig()));});}
    Map<String,DeclaredModelPose.Snapshot> snapshot(){if(snapshot==null){var values=new TreeMap<String,DeclaredModelPose.Snapshot>();models.forEach((name,pose)->values.put(name,pose.snapshot()));snapshot=Collections.unmodifiableMap(values);}return snapshot;}
    void restore(Map<String,DeclaredModelPose.Snapshot> saved,long actorStep){
        if(saved==null||!saved.keySet().equals(models.keySet()))throw new IllegalArgumentException("actor model checkpoint domain differs");var candidate=new TreeMap<String,DeclaredModelPose>();
        saved.forEach((name,state)->{var assembly=program.form(name);int updates=assembly.document().modelEvaluation().updatesPerStep();if((state.revision()-1)%updates!=0||(state.revision()-1)/updates>actorStep)throw new IllegalArgumentException("model checkpoint update count differs from actor time");var pose=new DeclaredModelPose(assembly.modelRig());pose.restore(state);candidate.put(name,pose);});models.clear();models.putAll(candidate);snapshot=null;
    }
    void advance(ActorExecution.View beforeAction,ActorExecution.View completed){
        String name=program.visualForm(completed);var assembly=program.form(name);if(assembly.modelRig()==null)return;
        var candidate=new DeclaredModelPose(assembly.modelRig());candidate.restore(models.get(name).snapshot());int updates=assembly.document().modelEvaluation().updatesPerStep();
        boolean retained=program.visualForm(beforeAction).equals(name);var input=retained?beforeAction:completed;
        for(int i=1;i<=updates;i++){double fraction=retained?(double)i/updates:0;var local=program.localAppearance(input,fraction,retained?-1:0,0);candidate.advance(candidate.revision(),this,local.pose());}
        candidate.snapshot();models.put(name,candidate);snapshot=null;
    }
    static ActorAssembly.Appearance appearance(ActorProgram program,ActorExecution.View view,double partial){
        String name=program.visualForm(view);var assembly=program.form(name);var saved=Objects.requireNonNull(view.models(),"actor model view absent").get(name);if(saved==null)throw new IllegalArgumentException("visual model checkpoint absent");
        var projected=new DeclaredModelPose(assembly.modelRig());projected.restore(saved);int updates=assembly.document().modelEvaluation().updatesPerStep();
        if(!view.stopped()&&partial>0){int whole=(int)Math.floor(partial*updates);for(int i=1;i<=whole;i++){double at=(double)i/updates;projected.advance(projected.revision(),program,program.localAppearance(view,at,0,at).pose());}if(partial*updates-whole>1e-9)projected.advance(projected.revision(),program,program.localAppearance(view,partial,0,partial).pose());}
        var local=program.localAppearance(view,partial,0,partial);return assembly.committedAppearance(projected.pose(assembly.model()),local.hidden(),assembly.morphWeights(view,partial));
    }
}
