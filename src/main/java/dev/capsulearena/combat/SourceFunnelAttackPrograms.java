package dev.capsulearena.combat;

import java.util.List;
import dev.capsulearena.combat.SourceRangedScriptSession.*;

/** CFunnelFSM640C00: empty Weapon+621 calls virtual+A8 once; nonempty
 * invokes the shipped Lua prototype. This layer executes bytecode only.
 * The caller must bind the proven Funnel scene axes, ray and native sink. */
public final class SourceFunnelAttackPrograms {
    private SourceFunnelAttackPrograms() { }
    public record Plan(String function, List<FactoryRequest> rays, int executedInstructions) {
        public Plan { rays=List.copyOf(rays); }
    }
    public static Plan compile(SourceFunnelActorProfile profile, Ray actorRay, Orientation creatorAim) {
        if(profile==null||actorRay==null)throw new IllegalArgumentException("literal Funnel ray binding required");
        String function=profile.rangedScriptFunction();
        if(function.isBlank())return new Plan("",List.of(new FactoryRequest(-1,"RangedAttackProc","FUNNEL",actorRay)),0);
        if(creatorAim==null)throw new IllegalArgumentException("Funnel callback needs original creator aim orientation");
        Scene scene=new Scene() {
            public Orientation actorAim(){return creatorAim;}
            public Ray attackRay(){return actorRay;}
            // Neither of the two current Funnel prototypes calls these APIs.
            // Do not borrow creator/player camera or invent unknown model nodes.
            public Orientation camera(){throw new IllegalStateException("unbound Funnel global camera API");}
            public Vector nodePosition(String name){throw new IllegalStateException("unbound Funnel node API "+name);}
            public Vector nodeDirection(String name){throw new IllegalStateException("unbound Funnel node API "+name);}
        };
        var plan=new SourceRangedScriptSession().invoke(function,scene);
        if(plan.comboBefore()!=0||plan.comboAfter()!=0)throw new IllegalStateException("Funnel callback needs a separately bound native combo carrier");
        for(var request:plan.requests())if(!request.api().equals("RangedAttackProc")||request.ray()==null)
            throw new IllegalStateException("unbound Funnel script sink "+request.api());
        return new Plan(function,plan.requests(),plan.executedInstructions());
    }
}
