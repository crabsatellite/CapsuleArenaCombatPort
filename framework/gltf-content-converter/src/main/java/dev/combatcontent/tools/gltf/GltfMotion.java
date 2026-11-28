package dev.combatcontent.tools.gltf;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.*;
import java.util.*;
import static dev.combatcontent.tools.gltf.Json.*;

final class GltfMotion {
    static AnimationDocument decode(GltfSource source,GltfScene scene,ImportPlan.Clip selected)throws IOException{
        var animation=at(array(source.root,"animations"),selected.source());noExtensions(animation);var grouped=new TreeMap<Integer,List<ComponentPoseTrack.Channel>>();float duration=0;
        for(var value:arr(animation.get("channels"))){var channel=obj(value);noExtensions(channel);var target=obj(channel.get("target"));noExtensions(target);int index=integer(target.get("node"));var node=scene.nodes.get(index);if(node==null||node.source().has("matrix"))throw bad("animation targets unselected node or matrix node");String path=str(target.get("path"));if(!Set.of("translation","rotation","scale").contains(path))throw bad("morph/unknown animation target unsupported");
            var sampler=at(arr(animation.get("samplers")),integer(channel.get("sampler")));noExtensions(sampler);String interpolation=switch(str(sampler,"interpolation","LINEAR")){case "LINEAR"->"linear";case "STEP"->"step";case "CUBICSPLINE"->"cubic_hermite";default->throw bad("unknown interpolation");};
            int input=integer(sampler.get("input")),output=integer(sampler.get("output"));var times=source.accessor(input,"SCALAR",Set.of(5126),false);var inputDeclaration=at(array(source.root,"accessors"),input);if(!inputDeclaration.has("min")||!inputDeclaration.has("max")||number(arr(inputDeclaration.get("min")).get(0))!=(float)times[0][0]||number(arr(inputDeclaration.get("max")).get(0))!=(float)times[times.length-1][0])throw bad("animation input min/max differs");
            var outputDeclaration=at(array(source.root,"accessors"),output);if(integer(outputDeclaration.get("componentType"))!=5126&&!bool(outputDeclaration,"normalized",false))throw bad("integer rotation must be normalized");
            var values=source.accessor(output,path.equals("rotation")?"VEC4":"VEC3",path.equals("rotation")?Set.of(5120,5121,5122,5123,5126):Set.of(5126),false);int multiple=interpolation.equals("cubic_hermite")?3:1;if(values.length!=times.length*multiple)throw bad("animation input/output count differs");
            var keys=new ArrayList<ComponentPoseTrack.Key>();for(int i=0;i<times.length;i++){float time=(float)times[i][0];duration=Math.max(duration,time);keys.add(new ComponentPoseTrack.Key(time,GltfScene.floats(values[i*multiple+(multiple==3?1:0)]),multiple==3?GltfScene.floats(values[i*3]):List.of(),multiple==3?GltfScene.floats(values[i*3+2]):List.of()));}
            grouped.computeIfAbsent(index,k->new ArrayList<>()).add(new ComponentPoseTrack.Channel(path,interpolation,keys));
        }
        if(!(duration>0))throw bad("animation requires positive explicit duration");var tracks=new ArrayList<ComponentPoseTrack>();for(var e:grouped.entrySet()){var n=scene.nodes.get(e.getKey());tracks.add(new ComponentPoseTrack(n.id(),n.translation(),n.rotation(),n.scale(),e.getValue()));}
        var result=new AnimationDocument(selected.id(),scene.model.id(),1,(int)Math.ceil(duration),List.of(),List.of(),List.of(),tracks,duration);result.bind(scene.model);return result;
    }
}
