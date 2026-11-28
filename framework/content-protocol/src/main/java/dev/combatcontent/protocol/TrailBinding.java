package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Two explicit endpoints relative to a semantic socket; play/stop signals never imply damage. */
public record TrailBinding(String id,ContentId trail,String socket,List<Float> center,List<Float> edge,
                           ContentId playSignal,ContentId stopSignal,String exitPolicy){
    public TrailBinding{ModelDocument.name(id);Objects.requireNonNull(trail);ModelDocument.name(socket);center=ModelDocument.components(center,3);edge=ModelDocument.components(edge,3);for(float v:center)if(Math.abs(v)>64)throw bad("ribbon endpoint extent");for(float v:edge)if(Math.abs(v)>64)throw bad("ribbon endpoint extent");if(center.get(0).floatValue()==edge.get(0).floatValue()&&center.get(1).floatValue()==edge.get(1).floatValue()&&center.get(2).floatValue()==edge.get(2).floatValue())throw bad("ribbon requires two distinct endpoints");Objects.requireNonNull(playSignal);Objects.requireNonNull(stopSignal);if(playSignal.equals(stopSignal)||!exitPolicy.equals("STOP"))throw bad("ribbon controls/exit policy differ");}
    public JsonObject encode(){var r=new JsonObject();r.addProperty("id",id);r.addProperty("trail",trail.value());r.addProperty("socket",socket);var g=new Gson();r.add("center",g.toJsonTree(center));r.add("edge",g.toJsonTree(edge));r.addProperty("playSignal",playSignal.value());r.addProperty("stopSignal",stopSignal.value());r.addProperty("exitPolicy",exitPolicy);return r;}
    public static TrailBinding decode(JsonObject r){fields(r,"id","trail","socket","center","edge","playSignal","stopSignal","exitPolicy");return new TrailBinding(string(r.get("id")),new ContentId(string(r.get("trail"))),string(r.get("socket")),vector(r.get("center"),3),vector(r.get("edge"),3),new ContentId(string(r.get("playSignal"))),new ContentId(string(r.get("stopSignal"))),string(r.get("exitPolicy")));}
}
