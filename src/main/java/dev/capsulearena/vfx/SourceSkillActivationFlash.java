package dev.capsulearena.vfx;
/** Literal 66E290 selection/transform; item-range admission is separately OPEN. */
public final class SourceSkillActivationFlash {
    private SourceSkillActivationFlash(){}
    /** The activation effect of a skill: engine resource effect {@code skillActivationAlternate} for a skill
     * in {@code skillActivationAlternateRange}, otherwise {@code skillActivation}. */
    public static String path(int id){return path(dev.capsulearena.content.SourceEngineResources.get(),id);}
    public static String path(dev.capsulearena.content.SourceEngineResources.Table resources,int id){
        return id>=resources.skillActivationAlternateFirst()&&id<=resources.skillActivationAlternateLast()
                ?resources.effect("skillActivationAlternate"):resources.effect("skillActivation");
    }
    public static final String NODE="NULL";
    public static final float SCALE=.1f,Y=10f;
}
