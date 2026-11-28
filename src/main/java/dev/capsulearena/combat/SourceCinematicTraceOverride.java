package dev.capsulearena.combat;

/**6C9B90 CF4 trace string, D10 trace size; independent from impact D1C/BC0.
 *6958E0 clears the string after a ray, not the persistent size vector. */
public record SourceCinematicTraceOverride(String path,SourceRangedAimRuntime.Vec3 scale) {
    public SourceCinematicTraceOverride(String path){this(path,SourceRangedAimRuntime.Vec3.ZERO);}
    public static SourceCinematicTraceOverride initial(){return new SourceCinematicTraceOverride("");}
    public SourceCinematicTraceOverride {
        if(path==null||scale==null)throw new IllegalArgumentException("literal trace state required");
    }
    public SourceCinematicTraceOverride apply(dev.capsulearena.client.camera.SourceSpecialCameraScriptSession.TargetEffectInvocation call){
        if(call.arguments().size()!=1)
            throw new IllegalArgumentException("original trace setter string signature required");
        if(call.api().equals("SetTraceEffect")&&call.arguments().getFirst() instanceof String text)
            return new SourceCinematicTraceOverride(text,scale);
        // The D10 consumer is known; no current native/Lua registration proves
        // that the script spelling SetTraceEffSize writes it. Never alias by name.
        if(call.api().equals("SetTraceEffSize"))throw new IllegalStateException("source SetTraceEffSize binding remains OPEN");
        throw new IllegalArgumentException("original trace setter type/API required");
    }
    /**6958E0 outer gate reads selected+A4 BEFORE consulting CF4. An empty
     * base is suppressed; a custom string cannot create a trace on its own. */
    public String effectivePath(String base){
        if(base==null||base.isEmpty())return "";
        return path.isEmpty()?base:path;
    }
    public SourceRangedAimRuntime.Vec3 effectiveScale(double sourceLength){
        return !path.isEmpty()&&scale.length()!=0?scale:new SourceRangedAimRuntime.Vec3(1,1,sourceLength/215.0);
    }
    public SourceCinematicTraceOverride afterRay(){return new SourceCinematicTraceOverride("",scale);}
}
