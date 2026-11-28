package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Declarative ribbon profile. Units are blocks; no attachment, action, collision or playback owner. */
public record TrailDocument(ContentId id,float interpolationDistance,float decayPerUpdate,int capacityPairs,
                            int compactDeadVertices,int updatesPerStep,String centerArgb,String edgeArgb,
                            ContentId texture,String blend,String sampling,String aging,String uvPolicy){
    public TrailDocument{
        Objects.requireNonNull(id);if(!Float.isFinite(interpolationDistance)||interpolationDistance<.0001f||interpolationDistance>64||!Float.isFinite(decayPerUpdate)||decayPerUpdate<0||decayPerUpdate>1||capacityPairs<4||capacityPairs>2048||compactDeadVertices<2||compactDeadVertices>capacityPairs*2||compactDeadVertices%2!=0||updatesPerStep<1||updatesPerStep>16)throw bad("unsupported bounded ribbon profile");
        if(centerArgb==null||edgeArgb==null||!ProtocolPatterns.HEX_WORD.matcher(centerArgb).matches()||!ProtocolPatterns.HEX_WORD.matcher(edgeArgb).matches())throw bad("ribbon ARGB8 words required");
        if(!Set.of("alpha_over","alpha_add").contains(blend)||!sampling.equals("render_submission")||!aging.equals("all_forms")||!uvPolicy.equals("update_parameterization"))throw bad("unsupported ribbon execution policy");
    }
    public int centerColor(){return Integer.parseUnsignedInt(centerArgb,16);}
    public int edgeColor(){return Integer.parseUnsignedInt(edgeArgb,16);}
    public void bind(Map<ContentId,TextureDocument> textures){if(texture!=null&&!textures.containsKey(texture))throw bad("ribbon texture absent");}
    public byte[] encode(){var r=new JsonObject();r.addProperty("format","combat-ribbon-trail");r.addProperty("version",1);r.addProperty("id",id.value());r.addProperty("interpolationDistance",interpolationDistance);r.addProperty("decayPerUpdate",decayPerUpdate);r.addProperty("capacityPairs",capacityPairs);r.addProperty("compactDeadVertices",compactDeadVertices);r.addProperty("updatesPerStep",updatesPerStep);r.addProperty("centerArgb",centerArgb);r.addProperty("edgeArgb",edgeArgb);r.add("texture",texture==null?JsonNull.INSTANCE:new JsonPrimitive(texture.value()));r.addProperty("blend",blend);r.addProperty("sampling",sampling);r.addProperty("aging",aging);r.addProperty("uvPolicy",uvPolicy);return ProtocolJson.encode(r);}
    public static TrailDocument decode(byte[] bytes){var r=parse(bytes);fields(r,"format","version","id","interpolationDistance","decayPerUpdate","capacityPairs","compactDeadVertices","updatesPerStep","centerArgb","edgeArgb","texture","blend","sampling","aging","uvPolicy");if(!string(r.get("format")).equals("combat-ribbon-trail")||integer(r.get("version"))!=1)throw bad("ribbon format/version");return new TrailDocument(new ContentId(string(r.get("id"))),number(r.get("interpolationDistance")),number(r.get("decayPerUpdate")),integer(r.get("capacityPairs")),integer(r.get("compactDeadVertices")),integer(r.get("updatesPerStep")),string(r.get("centerArgb")),string(r.get("edgeArgb")),r.get("texture").isJsonNull()?null:new ContentId(string(r.get("texture"))),string(r.get("blend")),string(r.get("sampling")),string(r.get("aging")),string(r.get("uvPolicy")));}
}
