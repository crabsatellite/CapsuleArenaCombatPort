package dev.combatcontent.protocol;

import java.util.*;

/** Reference local-TRS sampling and hierarchical affine/socket composition. */
public final class PoseSampler{
    private PoseSampler(){}
    public record Pose(Map<String,List<Float>> nodes,Map<String,List<Float>> sockets){
        public Pose{nodes=immutableMatrices(nodes);sockets=immutableMatrices(sockets);}
    }
    /** Local matrices plus explicitly sampled S/Q/T only; affine tracks have no invented S/Q/T. */
    public record LocalPose(Map<String,List<Float>> nodes,Map<String,List<Float>> sqt,Set<String> affineOnly,boolean permitsDegenerate){
        public LocalPose{nodes=immutableMatrices(nodes);var values=new LinkedHashMap<String,List<Float>>();sqt.forEach((k,v)->values.put(k,ModelDocument.components(v,10)));sqt=Collections.unmodifiableMap(values);affineOnly=Set.copyOf(affineOnly);}
    }
    private static Map<String,List<Float>> immutableMatrices(Map<String,List<Float>> input){
        var result=new LinkedHashMap<String,List<Float>>();input.forEach((k,v)->result.put(k,ModelDocument.affine(v)));return Collections.unmodifiableMap(result);
    }
    public static Pose sample(ModelDocument model,AnimationDocument clip,double tick){
        if(!Double.isFinite(tick)||tick<0)throw ProtocolJson.bad("finite nonnegative animation time required");clip.bind(model);
        double at=Math.min(tick,clip.sampleDuration());var locals=new HashMap<String,List<Float>>();
        var parents=new HashMap<String,String>();
        for(var node:model.nodes()){locals.put(node.id(),node.localMatrix());parents.put(node.id(),node.parent());}
        for(var track:clip.tracks())locals.put(track.node(),sample(track,at).matrix());
        for(var track:clip.intervalTracks())locals.put(track.node(),track.sample(at));
        for(var track:clip.components())locals.put(track.node(),component(track,at).matrix());
        return resolve(model,locals,parents,!clip.components().isEmpty()||clip.intervalTracks().stream().anyMatch(IntervalPoseTrack::permitsDegenerate));
    }
    public static Pose bindPose(ModelDocument model){
        var locals=new LinkedHashMap<String,List<Float>>();var parents=new HashMap<String,String>();
        for(var node:model.nodes()){locals.put(node.id(),node.localMatrix());parents.put(node.id(),node.parent());}
        return resolve(model,locals,parents);
    }
    /** Ordered explicit local-node layers. One final hierarchy/socket resolution for every consumer. */
    public record Layer(AnimationDocument clip,double tick,Set<String> nodes) {
        public Layer{Objects.requireNonNull(clip);nodes=Set.copyOf(nodes);if(!Double.isFinite(tick)||tick<0)throw ProtocolJson.bad("finite layer time required");}
    }
    public static Pose sampleLayers(ModelDocument model,List<Layer> layers) {
        var local=localLayers(model,layers);var parents=new HashMap<String,String>();model.nodes().forEach(n->parents.put(n.id(),n.parent()));
        return resolve(model,local.nodes(),parents,local.permitsDegenerate());
    }
    public static LocalPose localLayers(ModelDocument model,List<Layer> layers) {
        if(layers.size()>16)throw ProtocolJson.bad("pose layer budget");
        boolean permitsDegenerate=false;
        var locals=new LinkedHashMap<String,List<Float>>();var sqt=new LinkedHashMap<String,List<Float>>();var affineOnly=new HashSet<String>();
        for(var node:model.nodes())locals.put(node.id(),node.localMatrix());
        for(var layer:layers){
            layer.clip().bind(model);if(!locals.keySet().containsAll(layer.nodes()))throw ProtocolJson.bad("layer node absent");
            double tick=Math.min(layer.tick(),layer.clip().sampleDuration());
            for(var track:layer.clip().tracks())if(layer.nodes().contains(track.node())){var sample=sample(track,tick);locals.put(track.node(),sample.matrix());sqt.put(track.node(),sample.sqt());affineOnly.remove(track.node());}
            for(var track:layer.clip().intervalTracks())if(layer.nodes().contains(track.node())){locals.put(track.node(),track.sample(tick));if(track.rawSqt()){sqt.put(track.node(),track.sampleSqt(tick));affineOnly.remove(track.node());}else {sqt.remove(track.node());affineOnly.add(track.node());}permitsDegenerate|=track.permitsDegenerate();}
            for(var track:layer.clip().components())if(layer.nodes().contains(track.node())){var sample=component(track,tick);locals.put(track.node(),sample.matrix());sqt.put(track.node(),sample.sqt());affineOnly.remove(track.node());permitsDegenerate=true;}
        }
        return new LocalPose(locals,sqt,affineOnly,permitsDegenerate);
    }
    /** The caller selects a pose explicitly. Model-space matrices do NOT inherit parent transforms again. */
    public static Pose sample(ModelDocument model,PoseDocument pose){
        pose.bind(model);var values=new LinkedHashMap<String,List<Float>>();pose.nodes().forEach(n->values.put(n.node(),n.matrix()));
        if(pose.space().equals("model"))return withSockets(model,values);
        var parents=new HashMap<String,String>();model.nodes().forEach(n->parents.put(n.id(),n.parent()));
        return resolve(model,values,parents);
    }
    private static Pose resolve(ModelDocument model,Map<String,List<Float>> locals,Map<String,String> parents){
        return resolve(model,locals,parents,false);
    }
    private static Pose resolve(ModelDocument model,Map<String,List<Float>> locals,Map<String,String> parents,boolean permitsDegenerate){
        var world=new LinkedHashMap<String,List<Float>>();
        for(var node:model.nodes()){
            var path=new ArrayList<String>();String key=node.id();
            while(key!=null&&!world.containsKey(key)){path.add(key);key=parents.get(key);}
            List<Float> parent=key==null?ModelDocument.IDENTITY:world.get(key);
            for(int i=path.size()-1;i>=0;i--){key=path.get(i);parent=permitsDegenerate?multiplyFinite(parent,locals.get(key)):multiply(parent,locals.get(key));world.put(key,parent);}
        }
        return withSockets(model,world,permitsDegenerate);
    }
    private static Pose withSockets(ModelDocument model,Map<String,List<Float>> world){
        return withSockets(model,world,false);
    }
    private static Pose withSockets(ModelDocument model,Map<String,List<Float>> world,boolean permitsDegenerate){
        var sockets=new LinkedHashMap<String,List<Float>>();
        for(var socket:model.sockets())sockets.put(socket.id(),permitsDegenerate?multiplyFinite(world.get(socket.node()),socket.localMatrix()):multiply(world.get(socket.node()),socket.localMatrix()));
        return new Pose(world,sockets);
    }
    private record LocalSample(List<Float> matrix,List<Float> sqt){}
    private static LocalSample localSample(List<Float> position,List<Float> rotation,List<Float> scale){var matrix=trs(position,rotation,scale);var words=new ArrayList<Float>(scale);words.addAll(rotation);words.addAll(position);return new LocalSample(matrix,List.copyOf(words));}
    private static LocalSample sample(AnimationDocument.Track track,double tick){
        var keys=track.keys();int low=0,high=keys.size()-1;
        while(low<high){int mid=(low+high+1)/2;if(keys.get(mid).tick()<=tick)low=mid;else high=mid-1;}
        var a=keys.get(low);if(track.interpolation().equals("step")||low==keys.size()-1)return localSample(a.translation(),a.rotation(),a.scale());
        var b=keys.get(low+1);double t=(tick-a.tick())/(b.tick()-a.tick());
        var p=new ArrayList<Float>();var scale=new ArrayList<Float>();
        for(int i=0;i<3;i++){p.add((float)(a.translation().get(i)+((double)b.translation().get(i)-a.translation().get(i))*t));scale.add((float)(a.scale().get(i)+((double)b.scale().get(i)-a.scale().get(i))*t));}
        return localSample(p,slerp(a.rotation(),b.rotation(),t),scale);
    }
    static List<Float> slerp(List<Float> from,List<Float> to,double t){
        double[] a=normalized(from),b=normalized(to);double dot=0;for(int i=0;i<4;i++)dot+=a[i]*b[i];
        if(dot<0){dot=-dot;for(int i=0;i<4;i++)b[i]=-b[i];}dot=Math.clamp(dot,-1,1);
        double wa=1-t,wb=t;
        if(dot<.9995){double angle=Math.acos(dot),sine=Math.sin(angle);wa=Math.sin((1-t)*angle)/sine;wb=Math.sin(t*angle)/sine;}
        var result=new ArrayList<Float>();double norm=0;for(int i=0;i<4;i++){double v=wa*a[i]+wb*b[i];result.add((float)v);norm+=v*v;}
        for(int i=0;i<4;i++)result.set(i,(float)(result.get(i)/Math.sqrt(norm)));return result;
    }
    private static double[] normalized(List<Float> q){double norm=0;for(float v:q)norm+=(double)v*v;double[] result=new double[4];for(int i=0;i<4;i++)result[i]=q.get(i)/Math.sqrt(norm);return result;}
    public static List<Float> trs(List<Float> position,List<Float> rotation,List<Float> scale){
        var validated=new AnimationDocument.Key(0,position,rotation,scale);
        position=validated.translation();rotation=validated.rotation();scale=validated.scale();
        return ModelDocument.matrix(compose(position,rotation,scale));
    }
    private static LocalSample component(ComponentPoseTrack track,double time){var sqt=track.sampleSqt(time);return new LocalSample(ModelDocument.affine(compose(sqt.subList(7,10),sqt.subList(3,7),sqt.subList(0,3))),sqt);}
    private static List<Float> compose(List<Float> position,List<Float> rotation,List<Float> scale){
        var q=normalized(rotation);double x=q[0],y=q[1],z=q[2],w=q[3];
        var result=new ArrayList<>(ModelDocument.IDENTITY);
        double[] r={1-2*(y*y+z*z),2*(x*y+w*z),2*(x*z-w*y),2*(x*y-w*z),1-2*(x*x+z*z),2*(y*z+w*x),2*(x*z+w*y),2*(y*z-w*x),1-2*(x*x+y*y)};
        for(int col=0;col<3;col++)for(int row=0;row<3;row++)result.set(col*4+row,(float)(r[col*3+row]*scale.get(col)));
        for(int i=0;i<3;i++)result.set(12+i,position.get(i));return ModelDocument.affine(result);
    }
    public static List<Float> multiply(List<Float> a,List<Float> b){
        return ModelDocument.matrix(multiplyFinite(a,b));
    }
    private static List<Float> multiplyFinite(List<Float> a,List<Float> b){
        var result=new ArrayList<Float>(16);
        for(int col=0;col<4;col++)for(int row=0;row<4;row++){double v=0;for(int k=0;k<4;k++)v+=(double)a.get(k*4+row)*b.get(col*4+k);result.add((float)v);}
        return ModelDocument.affine(result);
    }
}
