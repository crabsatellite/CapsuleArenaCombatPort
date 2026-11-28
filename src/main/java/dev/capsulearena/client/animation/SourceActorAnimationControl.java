package dev.capsulearena.client.animation;

/** Source model controls, not gameplay actor lifetimes. 48A500/64FF20 request
 * default loop1; the four native funnel_wait producers request loop0. Their
 * wrapper level2 argument is independent of this loop byte. */
public final class SourceActorAnimationControl {
    private SourceActorAnimationControl() { }
    public static boolean looping(String action, boolean splitDeployment) {
        return !splitDeployment && "default".equals(action);
    }
}
