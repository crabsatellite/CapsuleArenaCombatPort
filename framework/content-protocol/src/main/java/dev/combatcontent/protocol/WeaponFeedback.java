package dev.combatcontent.protocol;

import com.google.gson.*;
import java.util.*;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Ordered visual emissions; repeated IDs retain their separate emission identities. */
public record WeaponFeedback(List<ContentId> release,List<ContentId> admittedImpact){
    public WeaponFeedback{release=List.copyOf(release);admittedImpact=List.copyOf(admittedImpact);if(release.size()>8||admittedImpact.size()>8||release.isEmpty()&&admittedImpact.isEmpty())throw bad("weapon feedback emission budget");}
    static WeaponFeedback decode(JsonObject r){fields(r,"release","admittedImpact");var a=new ArrayList<ContentId>();var b=new ArrayList<ContentId>();array(r.get("release")).forEach(e->a.add(new ContentId(string(e))));array(r.get("admittedImpact")).forEach(e->b.add(new ContentId(string(e))));return new WeaponFeedback(a,b);}
    JsonObject encode(){var r=new JsonObject();var a=new JsonArray();release.forEach(e->a.add(e.value()));var b=new JsonArray();admittedImpact.forEach(e->b.add(e.value()));r.add("release",a);r.add("admittedImpact",b);return r;}
}
