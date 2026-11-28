package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.util.*;

/** Immutable visual program. The host supplies age; sampling never advances combat or dispatches events. */
public final class ModelEffect {
    private final ModelEffectDocument document;
    private final ModelDocument model;
    private final PresentationDocument.Action action;
    private final AnimationDocument animation;
    private final MaterialProgramDocument materialProgram;
    private final MorphDocument morph;
    public ModelEffect(FolderPack pack,ContentId id){
        document=Objects.requireNonNull(pack.effects().get(id),"effect absent");document.bind(pack.presentations(),pack.animations(),pack.textures());
        var presentation=pack.presentations().get(document.presentation());model=pack.models().get(presentation.model());action=presentation.action(document.action());animation=pack.animations().get(action.animation());
        materialProgram=presentation.materialProgram()==null?null:pack.materialPrograms().get(presentation.materialProgram());
        morph=presentation.morph()==null?null:pack.morphs().get(presentation.morph());
    }
    public ModelEffectDocument document(){return document;}
    public ModelEffectDocument.Particle particle(){return document.particle();}
    public ContentId particleTexture(){return document.particle()==null?null:document.particle().texture();}
    public String attachment(){return document.attachment();}
    public ModelDocument model(){return model;}
    public MaterialProgramDocument materialProgram(){return materialProgram;}
    public MorphDocument morph(){return morph;}
    public record Sample(double ageSteps,PoseSampler.Pose pose,Set<String> hidden,List<Float> localMatrix,List<Float> morphWeights){public Sample{hidden=Set.copyOf(hidden);localMatrix=List.copyOf(localMatrix);morphWeights=morphWeights==null?List.of():List.copyOf(morphWeights);}}
    public Optional<Sample> sample(double ageSteps){
        if(!Double.isFinite(ageSteps))throw new IllegalArgumentException("finite effect age required");if(ageSteps<0||ageSteps>=document.durationSteps())return Optional.empty();
        double frame=Math.min(animation.sampleDuration(),ageSteps*document.secondsPerStep()*animation.ticksPerSecond());
        double phase=document.durationSteps()<=1?1:Math.clamp(ageSteps/(document.durationSteps()-1),0,1);
        return Optional.of(new Sample(ageSteps,PoseSampler.sample(model,animation,frame),Set.copyOf(action.hiddenMeshes()),document.localMatrix(),morph==null?List.of():morph.weights(phase)));
    }
}
