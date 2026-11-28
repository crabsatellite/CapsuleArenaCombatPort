package dev.capsulearena.combat;

/** MC delivery/draw adapter for accepted manual/automatic form commands. The original
 * client owns ChangeAni/control0 and advances its model, not a replicated server
 * animation age. Preserve its start command when0/3 arrive before one render.
 * First drawable frame is0; subsequent advances use the exact native profile
 * and rate. This is explicit host scheduling, not original latency/pixel proof.
 * It never changes server SP, form, weapon storage, collision or admission.
 * The entity also exposes the retained local transform owner to its input
 * predictor; this is not a renderer-only or native network-latency claim. */
public final class SourceAutoFormPresentation {
    public record Envelope(long notification,long sourceStart,SourceTransformActionTimeline.Profile profile,float rate){
        public Envelope{
            if(notification<=0||profile==null||!Float.isFinite(rate)||rate<=0)throw new IllegalArgumentException("invalid automatic form admission");
        }
        public String body(){return profile.commitBeforeAnimation()?profile.target():profile.source();}
    }
    public record Sample(long notification,double sourceUpdates,float frame,boolean terminal,String body,String action){}
    private Envelope active;
    private long consumedNotification;
    private double firstDraw=Double.NaN,updates;
    private double admittedAt=Double.NaN;
    private boolean serverReleased,terminalDrawn;
    private Sample sample;
    public void clear(){active=null;consumedNotification=0;firstDraw=admittedAt=Double.NaN;updates=0;serverReleased=terminalDrawn=false;sample=null;}
    public Envelope envelope(){return active;}
    public Sample sample(){return sample;}
    /** GUI/diagnostic submissions cannot start, advance or consume a world
     * command. They may only display the most recent real world pose. */
    public Sample nonWorldSample(){
        return active==null?null:sample!=null?sample:new Sample(active.notification(),0,0,false,active.body(),active.profile().action());
    }
    /** AddEntity/current-state snapshots are not new A44 notifications. */
    public void baselineNotification(long notification){if(notification>consumedNotification)consumedNotification=notification;}
    public void receive(Envelope envelope){
        if(envelope.notification()<=consumedNotification)return;
        consumedNotification=envelope.notification();active=envelope;
        firstDraw=admittedAt=Double.NaN;updates=0;serverReleased=terminalDrawn=false;sample=null;
    }
    public void receive(Envelope envelope,double clientTickFraction){
        if(!Double.isFinite(clientTickFraction))throw new IllegalArgumentException("invalid admission epoch");
        if(envelope.notification()<=consumedNotification)return;
        receive(envelope);admittedAt=clientTickFraction;
    }
    /** Server's empty envelope does not erase an accepted, not-yet-drawn clock.
     * Failed/interrupting HP/status lifecycle is handled separately by cancel. */
    public void serverReleased(){serverReleased=true;}
    public void cancel(){active=null;sample=null;firstDraw=admittedAt=Double.NaN;updates=0;serverReleased=terminalDrawn=false;}
    /** Call before choosing the rendered body; terminal was submitted by the
     * preceding real draw, never by a missing file or fixed fallback timeout. */
    public void beforeDraw(){if(active!=null&&serverReleased&&terminalDrawn)cancel();}
    /** A real world-render gap is not a license to replay an old transform.
     * Use its exact source-program duration, not a guessed timeout. Continuous
     * visible rendering still gets its terminal frame even when FPS is low. */
    public void beforeDraw(double clientTickFraction,boolean consecutiveWorldRender){
        if(!Double.isFinite(clientTickFraction))throw new IllegalArgumentException("invalid draw epoch");
        double epoch=Double.isNaN(firstDraw)?admittedAt:firstDraw;
        if(active!=null&&serverReleased&&!consecutiveWorldRender&&Double.isFinite(epoch)
                &&(clientTickFraction-epoch)*3>=active.profile().plan(active.rate()).terminalSourceUpdate())cancel();
        beforeDraw();
    }
    public Sample draw(double clientTickFraction){
        if(active==null)return null;
        if(!Double.isFinite(clientTickFraction))throw new IllegalArgumentException("invalid client draw epoch");
        if(Double.isNaN(firstDraw))firstDraw=clientTickFraction;
        var plan=active.profile().plan(active.rate());
        updates=Math.max(updates,Math.min(plan.terminalSourceUpdate(),Math.max(0,(clientTickFraction-firstDraw)*3)));
        float frame=SourceTransformActionTimeline.frameAtSourceUpdates(active.profile(),active.rate(),updates);
        boolean terminal=updates>=plan.terminalSourceUpdate();
        sample=new Sample(active.notification(),updates,frame,terminal,active.body(),active.profile().action());
        terminalDrawn|=terminal;return sample;
    }
}
