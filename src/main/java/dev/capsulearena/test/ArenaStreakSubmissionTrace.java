package dev.capsulearena.test;
import com.google.gson.*;
import java.util.*;
import dev.capsulearena.vfx.*;
import net.minecraft.world.phys.Vec3;

/** Diagnostic actual submitted geometry, never a render/collision mutation. */
public final class ArenaStreakSubmissionTrace {
    private static final List<JsonObject> DRAWS=new ArrayList<>();
    private static final Map<String,Integer> OBSERVED=new LinkedHashMap<>();
    private static final int MAX_RETAINED_DRAWS=48;
    private static int discarded;
    private ArenaStreakSubmissionTrace(){}
    public static void beginWorldFrame(){DRAWS.clear();OBSERVED.clear();discarded=0;}
    private static boolean admission(){return dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()
            &&ArenaSwordLightAdmissionClientTest.handles(dev.capsulearena.util.ArenaTestFlags.activeScenarios());}
    private static boolean mediaAttribution(){return dev.capsulearena.showcase.ArenaShowcaseRecorder.traceRenderSubmissions();}
    private static boolean exactAttribution(){return admission()||mediaAttribution();}
    public static boolean active(){
        boolean media=mediaAttribution();
        if(!dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()&&!media)return false;
        String scenario=dev.capsulearena.util.ArenaTestFlags.activeScenarios();
        return media||(ArenaCinematicSelectionClientTest.handles(scenario)
                ||ArenaRangedInitClientTest.handles(scenario)||admission());
    }
    private static void retain(JsonObject row){
        DRAWS.add(row);
        if(exactAttribution()){
            if(DRAWS.size()>4096){DRAWS.removeLast();discarded++;}
        }else if(DRAWS.size()>MAX_RETAINED_DRAWS){
            DRAWS.sort(Comparator.comparingDouble(r->-r.get("edgeBlocks").getAsDouble()));
            DRAWS.subList(MAX_RETAINED_DRAWS,DRAWS.size()).clear();
        }
    }
    public static void sprite(ArenaEffect effect,ArenaEmitter emitter,ArenaLiveParticle particle,SourceSpriteRenderAdapter.Prepared prepared,SourceSpriteRenderAdapter.Vertex[] vertices){
        if(!active())return;
        OBSERVED.merge("sprite",1,Integer::sum);
        double edge=0;for(var a:vertices)for(var b:vertices)edge=Math.max(edge,a.position().distanceTo(b.position()));
        if(!exactAttribution()&&edge<1)return; // legacy diagnostic only, never filter exact attribution
        var row=new JsonObject();var gson=new Gson();var def=emitter.def;
        row.addProperty("kind","sprite");row.addProperty("effect",effect.effectId);row.addProperty("owner",effect.entityId);row.addProperty("path",effect.def.sourcePath);row.addProperty("texture",def.textureName);
        row.addProperty("bone",effect.getBoneName());row.addProperty("attached",effect.isBoneAttached());
        row.addProperty("resourceOwned",effect.isSourceModelResourceOwned());
        row.addProperty("resolvedTexture",String.valueOf(dev.capsulearena.client.render.TextureResolver.resolveEffect(effect.def.sourcePath,def.textureName)));
        row.addProperty("facing",def.facingDirection.value);row.addProperty("coordinate",def.coordinateSystem.value);row.addProperty("edgeBlocks",edge);row.addProperty("effectScale",effect.getScale());
        row.add("sourceSize",gson.toJsonTree(new float[]{particle.sourceSizeX,particle.sourceSizeY,particle.sourceSizeZ}));row.add("sourcePosition",gson.toJsonTree(particle.sourceSpatial.position));row.add("sourcePrevious",gson.toJsonTree(particle.sourceSpatial.previous));
        row.add("world",gson.toJsonTree(prepared.world()));row.add("ownerPosition",gson.toJsonTree(prepared.context().ownerPosition()));row.add("vertices",gson.toJsonTree(vertices));
        retain(row);
    }
    public static JsonElement frame(){return new Gson().toJsonTree(DRAWS);}
    public static JsonElement retention(){
        var row=new JsonObject();row.add("observedByKind",new Gson().toJsonTree(OBSERVED));
        row.addProperty("retained",DRAWS.size());row.addProperty("maximumRetained",exactAttribution()?4096:MAX_RETAINED_DRAWS);
        row.addProperty("discarded",discarded);row.addProperty("minimumEdgeBlocks",exactAttribution()?0:1);
        row.addProperty("scope",exactAttribution()?"all actual callback geometry in this selected render frame, no size filter; overflow fails attribution":"read-only large-submission diagnostic, not a visibility/parity threshold");
        return row;
    }
    public static void model(int owner,String form,String node,String texture,
            dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup group,float[] world,
            com.mojang.blaze3d.vertex.PoseStack.Pose pose,int colour){
        if(!active())return;OBSERVED.merge("unit-mesh",1,Integer::sum);
        var points=new ArrayList<Vec3>();var seen=new HashSet<Integer>();
        for(short raw:group.indices){int i=raw&0xffff;if(!seen.add(i))continue;
            float x=group.positions[3*i],y=group.positions[3*i+1],z=group.positions[3*i+2];
            // Same float arithmetic/Z conversion as ArenaVertexEmitter, then
            // the exact current Pose supplied to its submitted VertexConsumer.
            float wx=x*world[0]+y*world[4]+z*world[8]+world[12];
            float wy=x*world[1]+y*world[5]+z*world[9]+world[13];
            float wz=x*world[2]+y*world[6]+z*world[10]+world[14];
            var v=pose.pose().transformPosition(wx,wy,-wz,new org.joml.Vector3f());
            points.add(new Vec3(v.x,v.y,v.z));
        }
        double edge=boundsDiagonal(points);if(!exactAttribution()&&edge<1)return;
        var row=new JsonObject();row.addProperty("kind","unit-mesh");row.addProperty("owner",owner);
        row.addProperty("form",form);row.addProperty("node",node);row.addProperty("texture",texture);
        row.addProperty("materialIndex",group.materialIndex);row.addProperty("colour",colour);
        row.addProperty("edgeBlocks",edge);row.addProperty("edgeMetric","pose-space bounding diagonal");
        row.addProperty("coordinate","VertexConsumer pose-space, before world view/projection");
        row.add("vertices",new Gson().toJsonTree(points));retain(row);
    }
    public static void meshParticle(ArenaEffect effect,ArenaEmitterDef def,ArenaLiveParticle particle,
            dev.capsulearena.client.model.BakedArenaModel.BakedBone bone,
            dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup group,
            SourceMeshParticleRenderAdapter.Prepared prepared){
        if(!active())return;OBSERVED.merge("mesh-particle",1,Integer::sum);
        var points=new ArrayList<Vec3>();var seen=new HashSet<Integer>();var m=bone.restWorldTM;
        for(short raw:group.indices){int i=raw&0xffff;if(!seen.add(i))continue;
            float x=group.positions[3*i],y=group.positions[3*i+1],z=group.positions[3*i+2];
            points.add(SourceMeshParticleRenderAdapter.transform(prepared,
                    x*m[0]+y*m[4]+z*m[8]+m[12],x*m[1]+y*m[5]+z*m[9]+m[13],x*m[2]+y*m[6]+z*m[10]+m[14]));
        }
        double edge=boundsDiagonal(points);if(!exactAttribution()&&edge<1)return;
        var row=new JsonObject();row.addProperty("kind","mesh-particle");row.addProperty("owner",effect.entityId);
        row.addProperty("effect",effect.effectId);row.addProperty("path",effect.def.sourcePath);
        row.addProperty("boneAttachment",effect.getBoneName());row.addProperty("attached",effect.isBoneAttached());
        row.addProperty("resourceOwned",effect.isSourceModelResourceOwned());
        row.addProperty("node",bone.name);row.addProperty("texture",group.textureId);
        row.addProperty("emitterTexture",def.textureName);row.addProperty("edgeBlocks",edge);
        row.addProperty("edgeMetric","world-space bounding diagonal");row.addProperty("coordinate","world blocks");
        if(mediaAttribution()){
            var gson=new Gson();
            row.addProperty("emitterIndex",effect.def.emitters.indexOf(def));
            row.addProperty("meshModel",def.meshModelName);
            row.addProperty("age",particle.age);row.addProperty("lifetime",particle.lifetime);
            row.addProperty("alpha",particle.colorA);row.addProperty("materialColour",group.color);
            row.addProperty("drawStyle",def.drawStyle.value);row.addProperty("zTest",def.zTest);
            row.addProperty("zWrite",def.zWrite);row.addProperty("meshFlag1",def.meshFlag1);
            row.add("sourceSize",gson.toJsonTree(new float[]{particle.sourceSizeX,particle.sourceSizeY,particle.sourceSizeZ}));
            row.add("attachmentScale",gson.toJsonTree(effect.getSourceAttachmentScale()));
            row.add("particleMatrix",gson.toJsonTree(prepared.matrix()));
            row.add("modelRestWorld",gson.toJsonTree(bone.restWorldTM));
        }
        row.add("vertices",new Gson().toJsonTree(points));retain(row);
    }
    private static double boundsDiagonal(List<Vec3> points){
        if(points.isEmpty())return 0;
        double x0=Double.POSITIVE_INFINITY,y0=x0,z0=x0,x1=Double.NEGATIVE_INFINITY,y1=x1,z1=x1;
        for(var p:points){x0=Math.min(x0,p.x);y0=Math.min(y0,p.y);z0=Math.min(z0,p.z);
            x1=Math.max(x1,p.x);y1=Math.max(y1,p.y);z1=Math.max(z1,p.z);}
        return Math.sqrt((x1-x0)*(x1-x0)+(y1-y0)*(y1-y0)+(z1-z0)*(z1-z0));
    }
    public static void sword(int owner,String path,SourceSwordLightGeometry geometry){
        if(!active())return;OBSERVED.merge("sword-light",1,Integer::sum);double length=0;
        if(mediaAttribution()){
            // This passive sample needs actual vertices,not an O(n^2) diameter
            // search on the render thread. Keep historical diagnostic metrics.
            var points=new ArrayList<Vec3>();
            double scale=dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
            for(int i=0;i<geometry.pairCount();i++){
                var p=geometry.pair(i).center();points.add(new Vec3(p.x()/scale,p.y()/scale,p.z()/scale));
            }
            length=boundsDiagonal(points);
        }else{
        for(int i=0;i<geometry.pairCount();i++)for(int j=0;j<geometry.pairCount();j++){
            var a=geometry.pair(i).center();var b=geometry.pair(j).center();
            length=Math.max(length,Math.sqrt(Math.pow(a.x()-b.x(),2)+Math.pow(a.y()-b.y(),2)+Math.pow(a.z()-b.z(),2))/40);
        }
        }
        if(!exactAttribution()&&length<1)return;var row=new JsonObject();row.addProperty("kind","sword-light");row.addProperty("owner",owner);row.addProperty("texture",path);row.addProperty("edgeBlocks",length);
        row.addProperty("edgeMetric",mediaAttribution()?"world-space center bounding diagonal":"maximum center-pair distance");
        row.addProperty("playing",geometry.active());
        var pairs=new ArrayList<SourceSwordLightGeometry.Pair>();for(int i=0;i<geometry.pairCount();i++)pairs.add(geometry.pair(i));row.add("pairs",new Gson().toJsonTree(pairs));retain(row);
    }
}
