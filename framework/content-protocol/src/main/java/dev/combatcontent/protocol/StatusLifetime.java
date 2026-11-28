package dev.combatcontent.protocol;

import com.google.gson.JsonObject;
import java.util.Set;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Explicit source of normal-status acknowledgement, independent of an ANI. */
public record StatusLifetime(String clock,int limit){
    public StatusLifetime{if(!Set.of("host_steps32","epoch_seconds32","explicit").contains(clock)||limit<0||limit>1_000_000||clock.equals("explicit")&&limit!=0)throw bad("invalid status lifetime");}
    static StatusLifetime decode(JsonObject r){fields(r,"clock","limit");return new StatusLifetime(string(r.get("clock")),integer(r.get("limit")));}
    JsonObject encode(){var r=new JsonObject();r.addProperty("clock",clock);r.addProperty("limit",limit);return r;}
}
