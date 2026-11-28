package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit timed world-space model presentation; no particle or gameplay inference. */
public record ModelEffectDocument(ContentId id,ContentId presentation,String action,double secondsPerStep,
                                  int durationSteps,List<Float> localMatrix,Particle particle,String attachment) {
    public ModelEffectDocument(ContentId id,ContentId presentation,String action,double secondsPerStep,int durationSteps,List<Float> localMatrix){this(id,presentation,action,secondsPerStep,durationSteps,localMatrix,null,null);}
    public ModelEffectDocument(ContentId id,ContentId presentation,String action,double secondsPerStep,int durationSteps,List<Float> localMatrix,Particle particle){this(id,presentation,action,secondsPerStep,durationSteps,localMatrix,particle,null);}
    public record Particle(int count,int lifetimeSteps,float size,List<Float> startColor,List<Float> endColor,List<Float> velocity,List<Float> acceleration,float spread,String blend,ContentId texture){
        public Particle(int count,int lifetimeSteps,float size,List<Float> startColor,List<Float> endColor,List<Float> velocity,List<Float> acceleration,float spread,String blend){this(count,lifetimeSteps,size,startColor,endColor,velocity,acceleration,spread,blend,null);}
        public Particle{startColor=ModelDocument.components(startColor,4);endColor=ModelDocument.components(endColor,4);velocity=ModelDocument.components(velocity,3);acceleration=ModelDocument.components(acceleration,3);if(count<1||count>128||lifetimeSteps<1||lifetimeSteps>1200||!Float.isFinite(size)||size<=0||size>16||!Float.isFinite(spread)||spread<0||spread>64||!Set.of("alpha_over","additive").contains(blend))throw bad("particle emitter bounds/policy");for(float value:startColor)if(value<0||value>1)throw bad("particle start color range");for(float value:endColor)if(value<0||value>1)throw bad("particle end color range");for(float value:velocity)if(!Float.isFinite(value)||Math.abs(value)>64)throw bad("particle velocity range");for(float value:acceleration)if(!Float.isFinite(value)||Math.abs(value)>64)throw bad("particle acceleration range");}
    }
    public ModelEffectDocument {
        Objects.requireNonNull(id);Objects.requireNonNull(presentation);ModelDocument.name(action);
        if(!Double.isFinite(secondsPerStep)||secondsPerStep<=0||durationSteps<1||durationSteps>1200||!Double.isFinite(secondsPerStep*durationSteps))throw bad("bounded explicit effect lifetime required");
        localMatrix=ModelDocument.matrix(localMatrix);if(attachment!=null)ModelDocument.name(attachment);
    }
    public void bind(Map<ContentId,PresentationDocument> presentations,Map<ContentId,AnimationDocument> animations){bind(presentations,animations,Map.of());}
    public void bind(Map<ContentId,PresentationDocument> presentations,Map<ContentId,AnimationDocument> animations,Map<ContentId,TextureDocument> textures){
        var p=presentations.get(presentation);if(p==null)throw bad("effect presentation absent");var a=p.action(action);var clip=animations.get(a.animation());
        if(clip==null||a.loop()||!clip.markers().isEmpty())throw bad("effect requires a nonlooping presentation without unhandled markers");
        if(particle!=null&&particle.texture()!=null&&!textures.containsKey(particle.texture()))throw bad("effect particle texture absent");
    }
    public static ModelEffectDocument decode(byte[] bytes){
        var r=parse(bytes);int version=integer(r.get("version"));if(version==1)fields(r,"format","version","id","presentation","action","secondsPerStep","durationSteps","localMatrix");else if(version==2)fields(r,"format","version","id","presentation","action","secondsPerStep","durationSteps","localMatrix","particle","attachment");else if(version==3)fields(r,"format","version","id","presentation","action","secondsPerStep","durationSteps","localMatrix","particle","attachment");else throw bad("unsupported model effect format/version");
        if(!string(r.get("format")).equals("combat-model-effect"))throw bad("unsupported model effect format/version");
        var matrix=new ArrayList<Float>();array(r.get("localMatrix")).forEach(v->matrix.add(number(v)));
        Particle particle=null;String attachment=null;if(version==2||version==3){var p=object(r.get("particle"));if(version==2)fields(p,"count","lifetimeSteps","size","startColor","endColor","velocity","acceleration","spread","blend");else fields(p,"count","lifetimeSteps","size","startColor","endColor","velocity","acceleration","spread","blend","texture");particle=new Particle(integer(p.get("count")),integer(p.get("lifetimeSteps")),number(p.get("size")),vector(p.get("startColor"),4),vector(p.get("endColor"),4),vector(p.get("velocity"),3),vector(p.get("acceleration"),3),number(p.get("spread")),string(p.get("blend")),version==3&&!p.get("texture").isJsonNull()?new ContentId(string(p.get("texture"))):null);attachment=r.get("attachment").isJsonNull()?null:string(r.get("attachment"));}
        return new ModelEffectDocument(new ContentId(string(r.get("id"))),new ContentId(string(r.get("presentation"))),string(r.get("action")),number64(r.get("secondsPerStep")),integer(r.get("durationSteps")),matrix,particle,attachment);
    }
    public byte[] encode(){
        var r=new JsonObject();r.addProperty("format","combat-model-effect");r.addProperty("version",particle==null&&attachment==null?1:particle!=null&&particle.texture()==null?2:3);r.addProperty("id",id.value());r.addProperty("presentation",presentation.value());r.addProperty("action",action);r.addProperty("secondsPerStep",secondsPerStep);r.addProperty("durationSteps",durationSteps);r.add("localMatrix",new Gson().toJsonTree(localMatrix));if(particle!=null){var g=new Gson();var p=new JsonObject();p.addProperty("count",particle.count());p.addProperty("lifetimeSteps",particle.lifetimeSteps());p.addProperty("size",particle.size());p.add("startColor",g.toJsonTree(particle.startColor()));p.add("endColor",g.toJsonTree(particle.endColor()));p.add("velocity",g.toJsonTree(particle.velocity()));p.add("acceleration",g.toJsonTree(particle.acceleration()));p.addProperty("spread",particle.spread());p.addProperty("blend",particle.blend());if(particle.texture()!=null)p.addProperty("texture",particle.texture().value());r.add("particle",p);}if(attachment!=null)r.addProperty("attachment",attachment);return ProtocolJson.encode(r);
    }
}
