package dev.capsulearena.vfx;

/** Current EXE CEffect+EC: logical refresh, queue-entry gate, then post-particle refresh. */
public final class SourceEffectOpacityState {
    private float opacity=1;
    private boolean queueEntered=true;
    private Root root;
    private long logicalRevision=Long.MIN_VALUE;
    private long fadeRevision=Long.MIN_VALUE;
    public float opacity(){return opacity;}
    public boolean queueEntered(){return queueEntered;}
    public void setOpacity(float value){finite(value);opacity=value;}
    public void bind(Root value){if(root!=value){root=value;logicalRevision=Long.MIN_VALUE;fadeRevision=Long.MIN_VALUE;}}
    public void refresh(){if(root!=null)opacity=SourceEffectParentState.inheritedOpacity(root.model,opacity,root.factor368,root.factorEc,root.factor388);}
    public void refreshPublishedLogicalUpdate(){
        if(root!=null&&root.logicalRevision!=Long.MIN_VALUE&&(logicalRevision!=root.logicalRevision||fadeRevision!=root.fadeRevision)){
            refresh();logicalRevision=root.logicalRevision;fadeRevision=root.fadeRevision;}
    }
    public boolean enterQueue(){return queueEntered=opacity>0;}
    public static int pack(float r,float g,float b,float a){return channel(a)<<24|channel(r)<<16|channel(g)<<8|channel(b);}
    /** Native floor(float(channel*255)+0.5) low byte, not a saturating color clamp. */
    private static int channel(float value){finite(value);return (int)(long)Math.floor((double)(value*255f)+.5)&255;}
    private static void finite(float x){if(!Float.isFinite(x))throw new IllegalArgumentException("finite native opacity/colour required");}
    /** Already-resolved root model, not the immediate parent bone or emitter owner ID. */
    public static final class Root {
        private final boolean model;
        private float factor368=1,factorEc=1,factor388=1;
        private long logicalRevision=Long.MIN_VALUE;
        private long fadeRevision;
        public Root(boolean model){this.model=model;}
        public void set(float a,float b,float c){finite(a);finite(b);finite(c);factor368=a;factorEc=b;factor388=c;}
        public void publish(float a,float b,float c,long sourceUpdate){set(a,b,c);logicalRevision=sourceUpdate;}
        public void publishWithFade(float a,float b,float c,long sourceUpdate,long commands){publish(a,b,c,sourceUpdate);fadeRevision=commands;}
    }
}
