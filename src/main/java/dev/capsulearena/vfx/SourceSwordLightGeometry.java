package dev.capsulearena.vfx;

/** Private CSwordLight profile over the shared ribbon owner. Original native
 * buffer/alpha/UV behavior remains characterized by NativeSwordLightOracle.
 * Source units, clocks and the deterministic undefined-first-use UV adapter
 * remain private caller policy, not source-game IDs in the shared kernel. */
public final class SourceSwordLightGeometry extends dev.combatcontent.kernel.RibbonTrail {
    public SourceSwordLightGeometry(float interpolationDistance,float decay,int centerColor,int edgeColor,boolean textured){
        super(new Profile(interpolationDistance,decay,centerColor,edgeColor,textured,500,100));
    }
    public boolean sourceDefinedUv(int index){return definedUv(index);}
    public int sourceUndefinedUvPairCount(){return undefinedUvPairCount();}
}
