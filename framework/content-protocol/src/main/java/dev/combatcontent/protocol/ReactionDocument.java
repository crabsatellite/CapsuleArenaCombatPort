package dev.combatcontent.protocol;

import java.util.*;
import com.google.gson.JsonObject;
import static dev.combatcontent.protocol.ProtocolJson.*;

/** Authored lifecycle around an action clock. This is not damage admission,
 * contact, root motion, a complete status effect or an implicit blink shader. */
public record ReactionDocument(ContentId id,ContentId action,ContentId pauseSignal,int holdSteps,int tailSteps,float resumeRate){
    public ReactionDocument{Objects.requireNonNull(id);Objects.requireNonNull(action);Objects.requireNonNull(pauseSignal);if(holdSteps<1||holdSteps>1_000_000||tailSteps<0||tailSteps>1_000_000||!Float.isFinite(resumeRate)||resumeRate<=0)throw bad("explicit bounded reaction policy required");}
    public void bind(Map<ContentId,ActionDocument> actions){if(!actions.containsKey(action))throw bad("reaction action absent: "+action);}
    public static ReactionDocument decode(byte[] bytes){var r=parse(bytes);fields(r,"format","version","id","action","pauseSignal","holdSteps","tailSteps","resumeRate");if(!string(r.get("format")).equals("combat-reaction")||integer(r.get("version"))!=1)throw bad("unsupported reaction format/version");return new ReactionDocument(new ContentId(string(r.get("id"))),new ContentId(string(r.get("action"))),new ContentId(string(r.get("pauseSignal"))),integer(r.get("holdSteps")),integer(r.get("tailSteps")),number(r.get("resumeRate")));}
    public byte[] encode(){var r=new JsonObject();r.addProperty("format","combat-reaction");r.addProperty("version",1);r.addProperty("id",id.value());r.addProperty("action",action.value());r.addProperty("pauseSignal",pauseSignal.value());r.addProperty("holdSteps",holdSteps);r.addProperty("tailSteps",tailSteps);r.addProperty("resumeRate",resumeRate);return ProtocolJson.encode(r);}
}
