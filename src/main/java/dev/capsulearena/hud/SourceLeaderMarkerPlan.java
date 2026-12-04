package dev.capsulearena.hud;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** CUnit 678CD3..679247. World billboards, not a HUD widget or MC particle.
 * Native dimensions from model-record68 are an explicitly open bounds bridge. */
public final class SourceLeaderMarkerPlan {
    public record Point(double x,double y,double z) {
        public Point add(Point b){return new Point(x+b.x,y+b.y,z+b.z);}
        public Point mul(double n){return new Point(x*n,y*n,z*n);}
    }
    public record Quad(String id,String texture,List<Point> corners,float u0,float v0,float u1,float v1,int argb) {}
    public record State(boolean marked,int statusRaw,boolean friendly,boolean observer,
                        boolean item19Or21,boolean customIdleHidden,boolean feature35,
                        float stealth388,boolean hasAttackNode,boolean disappeared2F4E,float modelEC) {}
    private final JsonObject data;
    private SourceLeaderMarkerPlan() { this.data = new JsonObject(); }
    public SourceLeaderMarkerPlan(JsonObject data){
        this.data=data.deepCopy();
        if(data.get("schemaVersion").getAsInt()!=1 || data.getAsJsonObject("textures").size()!=2)
            throw new IllegalArgumentException("leader marker schema");
    }
    private static final class Bundled {static final SourceLeaderMarkerPlan VALUE=load();}
    public static SourceLeaderMarkerPlan bundled(){return Bundled.VALUE;}
    private static SourceLeaderMarkerPlan load(){
        try(var in=dev.capsulearena.content.PrivateContentStreams.open(("/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/leader-markers.json"))){
            if(in==null)return new SourceLeaderMarkerPlan();
            return new SourceLeaderMarkerPlan(JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject());
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    public static boolean visible(State s){
        if(!s.marked || s.statusRaw==3 || s.statusRaw==4)return false;
        // observer has source local team0, so every target is foreign.
        if(!s.friendly || s.observer){
            if(s.item19Or21 || s.customIdleHidden || s.disappeared2F4E)return false;
            if(s.feature35 && (!(s.stealth388>.1f) || s.hasAttackNode))return false;
        }
        return true;
    }
    public List<Quad> quads(State state,Point origin,Point cameraRight,Point cameraUp,Point cameraForward,
                            Point rawModelSize,float nativeC88){
        if(!data.has("lower") || !visible(state) || !Float.isFinite(nativeC88) || nativeC88<=0)return List.of();
        float alpha=state.modelEC;
        if(!Float.isFinite(alpha) || alpha<=0)return List.of();
        int argb=((int)(Math.min(1,alpha)*255)<<24)|0xffffff;
        double units=data.get("sourceUnitsPerBlock").getAsDouble();
        double displayScale=data.get("displayScaleRaw").getAsDouble()/units;
        List<Quad> out=new ArrayList<>();
        // Native submission lower then upper. Sizes always .7, not C88-scaled.
        for(String id:List.of("lower","upper")){
            JsonObject d=data.getAsJsonObject(id),t=data.getAsJsonObject("textures").getAsJsonObject(d.get("path").getAsString());
            var rect=d.getAsJsonArray(state.friendly && !state.observer?"friendlyRect":"enemyRect");
            double width=d.get("width").getAsDouble()*displayScale,height=d.get("height").getAsDouble()*displayScale;
            double vertical=(rawModelSize.y*nativeC88+data.get(id+"VerticalOffsetRaw").getAsDouble())/units;
            double right=rawModelSize.x*nativeC88*data.get(id+"CameraRightExtentMultiplier").getAsDouble()/units;
            double forward=rawModelSize.z*nativeC88/units;
            Point anchor=origin.add(new Point(0,vertical,0)).add(cameraRight.mul(right)).add(cameraForward.mul(forward));
            // Passed pivot vector is ZERO: top-left, NOT width/height halves.
            List<Point> corners=List.of(anchor,anchor.add(cameraUp.mul(-height)),
                    anchor.add(cameraRight.mul(width)).add(cameraUp.mul(-height)),anchor.add(cameraRight.mul(width)));
            float tw=t.get("width").getAsFloat(),th=t.get("height").getAsFloat();
            out.add(new Quad(id,t.get("resource").getAsString(),corners,
                    rect.get(0).getAsFloat()/tw,rect.get(1).getAsFloat()/th,
                    (rect.get(0).getAsFloat()+rect.get(2).getAsFloat())/tw,
                    (rect.get(1).getAsFloat()+rect.get(3).getAsFloat())/th,argb));
        }
        return List.copyOf(out);
    }
}
