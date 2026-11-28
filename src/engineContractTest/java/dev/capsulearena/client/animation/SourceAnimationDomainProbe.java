package dev.capsulearena.client.animation;

import com.google.gson.*;
import dev.capsulearena.format.*;
import java.nio.file.*;
import java.util.*;

/** Source decoder inventory of one explicit recipe; no conversion, filtering or replacement math. */
public final class SourceAnimationDomainProbe {
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]).toAbsolutePath().normalize(),recipe=root.resolve(args[1]),output=root.resolve(args[2]).toAbsolutePath().normalize();
        if(!output.startsWith(root.resolve("build")))throw new IllegalArgumentException("owned build output required");
        var rows=JsonParser.parseString(Files.readString(recipe)).getAsJsonObject().getAsJsonArray("inputs");var records=new JsonArray();int zero=0,sign=0,nonunit=0;
        for(var item:rows){var row=item.getAsJsonObject();Path path=Path.of(row.get("input").getAsString());byte[] bytes=Files.readAllBytes(path);
            if(!dev.combatcontent.protocol.FolderPack.sha256(bytes).equals(row.get("sha256").getAsString()))throw new IllegalStateException("recipe source drift");
            var source=ZoaAniParser.parse(bytes,path.getFileName().toString());var affected=new JsonArray();
            for(var node:source.getBones()){
                int z=0,s=0,q=0;float[] previous=null;
                for(var key:node.getScaleKeys()){var v=key.values();for(int axis=0;axis<3;axis++){if(v[axis]==0)z++;if(previous!=null&&Math.signum(v[axis])!=Math.signum(previous[axis]))s++;}previous=v;}
                for(var key:node.getRotKeys()){double norm=0;for(float value:key.values())norm+=(double)value*value;if(Math.abs(norm-1)>.001)q++;}
                if(z+s+q>0){var a=new JsonObject();a.addProperty("index",node.getIndex());a.addProperty("name",node.getName());a.addProperty("rotationKeyCount",node.getRotKeys().size());a.addProperty("zeroScaleComponents",z);a.addProperty("scaleSignChanges",s);a.addProperty("nonunitRotationKeys",q);affected.add(a);}
                zero+=z;sign+=s;nonunit+=q;
            }
            var record=row.getAsJsonObject().deepCopy();record.addProperty("nodes",source.getBoneCount());record.addProperty("lastFrame",source.getNumFrames());record.add("affectedNodes",affected);records.add(record);
        }
        var result=new JsonObject();result.addProperty("sourceCount",rows.size());result.addProperty("zeroScaleComponents",zero);result.addProperty("scaleSignChanges",sign);result.addProperty("nonunitRotationKeys",nonunit);result.add("inputs",records);
        Files.writeString(output,new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n",StandardOpenOption.CREATE_NEW);
        System.out.println("SOURCE_ANIMATION_DOMAIN sources="+rows.size()+" zeroScaleComponents="+zero+" scaleSignChanges="+sign+" nonunitRotationKeys="+nonunit);
    }
}
