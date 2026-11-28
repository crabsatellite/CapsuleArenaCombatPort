package dev.capsulearena.client.render;

import java.util.HashSet;
import java.util.Set;

/** Scene-object submission ownership, not a lifetime/visibility override.
 * A factory running after the entity-list snapshot can still submit during
 * the same frame's late scene pass; an earlier real render must not repeat. */
public final class SourceSceneFrameSubmission {
    private final Set<Integer> rendered=new HashSet<>();
    public void beginFrame(){rendered.clear();}
    public boolean needsSubmission(int id){return !rendered.contains(id);}
    public void recordRendererInvocation(int id){rendered.add(id);}
    public void clear(){rendered.clear();}
}
