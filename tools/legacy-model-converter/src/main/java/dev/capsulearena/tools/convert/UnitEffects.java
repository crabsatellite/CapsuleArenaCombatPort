package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** A new unit's effects in the layout the original effects use: each spec effect as a ZFX file
 * {@code assets/<namespace>/<root>/fxrs/<id>.zfx} ({@link ZfxWriter}), which an OBS {@code Fxrs\<id>.zfx} resource
 * attaches, and each effect texture as {@code assets/<namespace>/textures/<root>/<id>.png}, which an emitter names
 * as {@code <id>.txr}.
 * <p>Spec {@code effects}: numeric id to {@code {"emitters": [emitter, ...]}}; spec {@code effectTextures}:
 * numeric id to {@code {"texture": "<protocol texture id>"}}. */
final class UnitEffects {
    private UnitEffects(){}

    static void write(FolderPack pack,JsonObject effects,JsonObject textures,Path resources)throws IOException{
        Path fx=Files.createDirectories(resources.resolve(("assets/"+ToolContentIdentity.namespace()+"/"+ToolContentIdentity.root()+"/fxrs")));
        Path tx=Files.createDirectories(resources.resolve(("assets/"+ToolContentIdentity.namespace()+"/textures/"+ToolContentIdentity.root())));
        var named=new HashSet<String>();
        if(textures!=null)for(var t:textures.entrySet()){
            if(!t.getKey().matches("\\d+"))throw new IllegalArgumentException("numeric effect texture id required: "+t.getKey());
            var texture=pack.textures().get(new ContentId(t.getValue().getAsJsonObject().get("texture").getAsString()));
            if(texture==null)throw new IllegalArgumentException("texture absent: "+t.getValue());
            Path png=tx.resolve(t.getKey()+".png");if(Files.exists(png))throw new IOException("texture exists: "+png);
            ImageIO.write(UnitPackBuilder.image(texture),"png",png.toFile());named.add(t.getKey()+".txr");
        }
        for(var e:effects.entrySet()){
            if(!e.getKey().matches("\\d+"))throw new IllegalArgumentException("numeric effect id required: "+e.getKey());
            var emitters=new ArrayList<JsonObject>();
            for(var item:e.getValue().getAsJsonObject().getAsJsonArray("emitters")){
                var emitter=item.getAsJsonObject();
                if(emitter.has("texture")&&!named.contains(emitter.get("texture").getAsString()))
                    throw new IllegalArgumentException("effect "+e.getKey()+" names a texture the spec does not provide: "+emitter.get("texture"));
                emitters.add(emitter);
            }
            if(emitters.isEmpty())throw new IllegalArgumentException("effect without emitters: "+e.getKey());
            Files.write(fx.resolve(e.getKey()+".zfx"),ZfxWriter.write(emitters),StandardOpenOption.CREATE_NEW);
        }
    }
}
