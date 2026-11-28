package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** One event may own a visual, audio or both, without a second combat timer. */
public record FeedbackCueDocument(ContentId id,double secondsPerStep,int acceptForSteps,ContentId modelEffect,Sound sound){
    public record Sound(ContentId asset,ContentId bus,String spatial,String audience,float gain,float pitch,float nearBlocks,float farBlocks){
        public Sound{
            Objects.requireNonNull(asset);Objects.requireNonNull(bus);
            if(!Set.of("world_linear","listener").contains(spatial)||!Set.of("nearby","controller").contains(audience)||!Float.isFinite(gain)||gain<0||gain>4||!Float.isFinite(pitch)||pitch<.5f||pitch>2||!Float.isFinite(nearBlocks)||!Float.isFinite(farBlocks)||nearBlocks<0||spatial.equals("world_linear")&&farBlocks<=nearBlocks||spatial.equals("listener")&&(nearBlocks!=0||farBlocks!=0))throw bad("audio cue parameter domain");
        }
    }
    public FeedbackCueDocument{Objects.requireNonNull(id);if(!Double.isFinite(secondsPerStep)||secondsPerStep<=0||acceptForSteps<1||acceptForSteps>1200||!Double.isFinite(secondsPerStep*acceptForSteps)||modelEffect==null&&sound==null)throw bad("explicit feedback cue components/window required");}
    public void bind(Map<ContentId,ModelEffectDocument> effects,Map<ContentId,AudioDocument> audio){
        if(modelEffect!=null){var e=effects.get(modelEffect);if(e==null||e.secondsPerStep()!=secondsPerStep)throw bad("cue model/timebase absent or different");}
        if(sound!=null){var a=audio.get(sound.asset());if(a==null||sound.spatial().equals("world_linear")&&a.channels()!=1)throw bad("cue audio absent or nonmono world sound");}
    }
    public static FeedbackCueDocument decode(byte[] bytes){
        var r=parse(bytes);fields(r,"format","version","id","secondsPerStep","acceptForSteps","modelEffect","sound");if(!string(r.get("format")).equals("combat-feedback-cue")||integer(r.get("version"))!=1)throw bad("unsupported feedback cue format/version");Sound sound=null;
        if(!r.get("sound").isJsonNull()){var s=object(r.get("sound"));fields(s,"asset","bus","spatial","audience","gain","pitch","nearBlocks","farBlocks");sound=new Sound(new ContentId(string(s.get("asset"))),new ContentId(string(s.get("bus"))),string(s.get("spatial")),string(s.get("audience")),number(s.get("gain")),number(s.get("pitch")),number(s.get("nearBlocks")),number(s.get("farBlocks")));}
        return new FeedbackCueDocument(new ContentId(string(r.get("id"))),number64(r.get("secondsPerStep")),integer(r.get("acceptForSteps")),r.get("modelEffect").isJsonNull()?null:new ContentId(string(r.get("modelEffect"))),sound);
    }
    public byte[] encode(){
        var r=new JsonObject();r.addProperty("format","combat-feedback-cue");r.addProperty("version",1);r.addProperty("id",id.value());r.addProperty("secondsPerStep",secondsPerStep);r.addProperty("acceptForSteps",acceptForSteps);r.add("modelEffect",modelEffect==null?JsonNull.INSTANCE:new JsonPrimitive(modelEffect.value()));JsonElement a=JsonNull.INSTANCE;
        if(sound!=null){var s=new JsonObject();s.addProperty("asset",sound.asset().value());s.addProperty("bus",sound.bus().value());s.addProperty("spatial",sound.spatial());s.addProperty("audience",sound.audience());s.addProperty("gain",sound.gain());s.addProperty("pitch",sound.pitch());s.addProperty("nearBlocks",sound.nearBlocks());s.addProperty("farBlocks",sound.farBlocks());a=s;}r.add("sound",a);return ProtocolJson.encode(r);
    }
}
