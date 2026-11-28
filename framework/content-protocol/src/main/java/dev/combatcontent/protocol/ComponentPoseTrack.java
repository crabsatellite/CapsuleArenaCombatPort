package dev.combatcontent.protocol;

import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Independent binary32 key times/components. No resampling, host clock, event or source-format dependency. */
public record ComponentPoseTrack(String node,List<Float> translation,List<Float> rotation,List<Float> scale,List<Channel> channels){
    public record Key(float time,List<Float> value,List<Float> inTangent,List<Float> outTangent){
        public Key{if(!Float.isFinite(time)||time<0||time>10_000_000)throw bad("component key time");value=List.copyOf(value);inTangent=List.copyOf(inTangent);outTangent=List.copyOf(outTangent);for(var a:List.of(value,inTangent,outTangent))for(float v:a)if(!Float.isFinite(v))throw bad("finite component values required");}
    }
    public record Channel(String path,String interpolation,List<Key> keys){
        public Channel{
            if(!Set.of("translation","rotation","scale").contains(path)||!Set.of("step","linear","cubic_hermite").contains(interpolation))throw bad("component path/interpolation");keys=List.copyOf(keys);if(keys.isEmpty()||keys.size()>100_000)throw bad("component key budget");int width=path.equals("rotation")?4:3;float previous=-1;
            for(var k:keys){if(k.time()<=previous||k.value().size()!=width||k.inTangent().size()!=(interpolation.equals("cubic_hermite")?width:0)||k.outTangent().size()!=k.inTangent().size())throw bad("component key order/shape");previous=k.time();if(path.equals("rotation"))unit(k.value());}
        }
        public List<Float> sample(double time){
            if(!Double.isFinite(time)||time<0)throw bad("component sample time");if(time<=keys.getFirst().time())return keys.getFirst().value();int lo=0,hi=keys.size()-1;while(lo<hi){int mid=(lo+hi+1)/2;if(keys.get(mid).time()<=time)lo=mid;else hi=mid-1;}var a=keys.get(lo);if(lo==keys.size()-1||interpolation.equals("step"))return a.value();var b=keys.get(lo+1);double span=(double)b.time()-a.time(),t=(time-a.time())/span;
            if(path.equals("rotation")&&interpolation.equals("linear"))return PoseSampler.slerp(a.value(),b.value(),t);
            var out=new ArrayList<Float>();for(int i=0;i<a.value().size();i++){double v;if(interpolation.equals("linear"))v=a.value().get(i)+((double)b.value().get(i)-a.value().get(i))*t;else{double t2=t*t,t3=t2*t;v=(2*t3-3*t2+1)*a.value().get(i)+(t3-2*t2+t)*span*a.outTangent().get(i)+(-2*t3+3*t2)*b.value().get(i)+(t3-t2)*span*b.inTangent().get(i);}if(!Double.isFinite(v)||!Float.isFinite((float)v))throw bad("component interpolation overflow");out.add((float)v);}
            return path.equals("rotation")?normalize(out):List.copyOf(out);
        }
    }
    public ComponentPoseTrack{
        ModelDocument.name(node);translation=ModelDocument.components(translation,3);rotation=ModelDocument.components(rotation,4);scale=ModelDocument.components(scale,3);unit(rotation);channels=List.copyOf(channels);
        if(channels.isEmpty()||channels.size()>3||channels.stream().map(Channel::path).distinct().count()!=channels.size())throw bad("component channel domain");
    }
    private static void unit(List<Float> q){double length=0;for(float v:q)length+=(double)v*v;if(Math.abs(length-1)>.001)throw bad("unit component quaternion required");}
    private static List<Float> normalize(List<Float> q){double length=0;for(float v:q)length+=(double)v*v;if(!(length>0)||!Double.isFinite(length))throw bad("singular component quaternion");var result=new ArrayList<Float>();for(float v:q)result.add((float)(v/Math.sqrt(length)));return List.copyOf(result);}
    public int keyCount(){return channels.stream().mapToInt(c->c.keys().size()).sum();}
    public List<Float> sampleSqt(double time){var p=translation;var q=rotation;var s=scale;for(var channel:channels)switch(channel.path()){case "translation"->p=channel.sample(time);case "rotation"->q=channel.sample(time);case "scale"->s=channel.sample(time);}var out=new ArrayList<Float>(s);out.addAll(q);out.addAll(p);return List.copyOf(out);}
}
