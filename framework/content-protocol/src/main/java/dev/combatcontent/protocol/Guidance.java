package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.Set;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit standard angular-flight declaration. Target policy and release
 * effects are named host capabilities, never guessed from a model/weapon name. */
public record Guidance(int substeps,Angles angles,Geometry geometry,float armDistanceBlocks,
                       Release release,Target target) {
    public record Angles(double incrementRadians,double maximumRadians,double releaseBelowRadians,double deadbandRadians){
        public Angles{for(double v:new double[]{incrementRadians,maximumRadians,releaseBelowRadians,deadbandRadians})if(!Double.isFinite(v)||v<0)throw bad("invalid explicit guidance angle");}
    }
    public record Geometry(double meaningfulSquared,double normalizationFloor,double verticalReference){
        public Geometry{if(!Double.isFinite(meaningfulSquared)||meaningfulSquared<0||!Double.isFinite(normalizationFloor)||normalizationFloor<0||!Double.isFinite(verticalReference)||verticalReference<0||verticalReference>1)throw bad("invalid explicit guidance geometry");}
    }
    public record Release(String mode,float remainingRangeBlocks){
        public Release{if(!Set.of("keep_range","fixed_range").contains(mode)||!Float.isFinite(remainingRangeBlocks)||remainingRangeBlocks<0||mode.equals("keep_range")&&remainingRangeBlocks!=0||mode.equals("fixed_range")&&remainingRangeBlocks<=0)throw bad("unsupported guidance release policy");}
    }
    public record Target(String mode,float acquisitionRangeBlocks){
        public Target{if(!"nearest_visible_living".equals(mode)||!Float.isFinite(acquisitionRangeBlocks)||acquisitionRangeBlocks<=0||acquisitionRangeBlocks>256)throw bad("unsupported guidance target policy");}
    }
    public Guidance{if(substeps<1||substeps>16||angles==null||geometry==null||release==null||target==null||!Float.isFinite(armDistanceBlocks)||armDistanceBlocks<0)throw bad("invalid guidance declaration");}
    static Guidance decode(JsonObject r){
        fields(r,"substeps","angles","geometry","armDistanceBlocks","release","target");var a=object(r.get("angles"));fields(a,"incrementRadians","maximumRadians","releaseBelowRadians","deadbandRadians");var g=object(r.get("geometry"));fields(g,"meaningfulSquared","normalizationFloor","verticalReference");var e=object(r.get("release"));fields(e,"mode","remainingRangeBlocks");var t=object(r.get("target"));fields(t,"mode","acquisitionRangeBlocks");
        return new Guidance(integer(r.get("substeps")),new Angles(number64(a.get("incrementRadians")),number64(a.get("maximumRadians")),number64(a.get("releaseBelowRadians")),number64(a.get("deadbandRadians"))),new Geometry(number64(g.get("meaningfulSquared")),number64(g.get("normalizationFloor")),number64(g.get("verticalReference"))),number(r.get("armDistanceBlocks")),new Release(string(e.get("mode")),number(e.get("remainingRangeBlocks"))),new Target(string(t.get("mode")),number(t.get("acquisitionRangeBlocks"))));
    }
    JsonObject encode(){
        var r=new JsonObject();r.addProperty("substeps",substeps);var a=new JsonObject();a.addProperty("incrementRadians",angles.incrementRadians());a.addProperty("maximumRadians",angles.maximumRadians());a.addProperty("releaseBelowRadians",angles.releaseBelowRadians());a.addProperty("deadbandRadians",angles.deadbandRadians());r.add("angles",a);var g=new JsonObject();g.addProperty("meaningfulSquared",geometry.meaningfulSquared());g.addProperty("normalizationFloor",geometry.normalizationFloor());g.addProperty("verticalReference",geometry.verticalReference());r.add("geometry",g);r.addProperty("armDistanceBlocks",armDistanceBlocks);var e=new JsonObject();e.addProperty("mode",release.mode());e.addProperty("remainingRangeBlocks",release.remainingRangeBlocks());r.add("release",e);var t=new JsonObject();t.addProperty("mode",target.mode());t.addProperty("acquisitionRangeBlocks",target.acquisitionRangeBlocks());r.add("target",t);return r;
    }
}
