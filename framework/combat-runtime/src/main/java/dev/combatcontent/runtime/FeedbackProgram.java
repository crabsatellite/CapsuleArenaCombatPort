package dev.combatcontent.runtime;

import dev.combatcontent.protocol.*;
import java.util.*;

/** One immutable audiovisual cue, retaining direct model-effect compatibility. */
public final class FeedbackProgram {
    private final ContentId id;private final ModelEffect model;private final FeedbackCueDocument.Sound sound;
    private final AudioDocument audio;private final double secondsPerStep;private final int acceptance,retention;
    public FeedbackProgram(FolderPack pack,ContentId id){
        this.id=Objects.requireNonNull(id);var cue=pack.cues().get(id);
        if(cue==null){model=new ModelEffect(pack,id);sound=null;audio=null;secondsPerStep=model.document().secondsPerStep();acceptance=retention=model.document().durationSteps();}
        else{cue.bind(pack.effects(),pack.audio());model=cue.modelEffect()==null?null:new ModelEffect(pack,cue.modelEffect());sound=cue.sound();audio=sound==null?null:pack.audio().get(sound.asset());secondsPerStep=cue.secondsPerStep();acceptance=cue.acceptForSteps();retention=Math.max(acceptance,model==null?0:model.document().durationSteps());
            if(sound!=null&&(!sound.bus().equals(new ContentId("core:effects"))||sound.farBlocks()>128))throw new IllegalArgumentException("unregistered standard audio bus/range");}
    }
    public ContentId id(){return id;}public ModelEffect model(){return model;}public FeedbackCueDocument.Sound sound(){return sound;}public AudioDocument audio(){return audio;}
    public double secondsPerStep(){return secondsPerStep;}public int acceptForSteps(){return acceptance;}public int retainForSteps(){return retention;}
}
